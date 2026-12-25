package com.arybishal.filespace

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class CloudProvider(val label: String) {
    WEBDAV("WebDAV"), NEXTCLOUD("Nextcloud"), OWNCLOUD("ownCloud")
}

data class CloudAccount(
    val id: String,
    val provider: CloudProvider,
    val label: String,
    val serverUrl: String,
    val username: String,
    val rootUrl: String,
)

data class RemoteItem(
    val name: String,
    val href: String,
    val isFolder: Boolean,
    val size: Long?,
    val modifiedAt: Long?,
)

class CloudException(message: String) : Exception(message)

/** Root WebDAV URL for a provider. Nextcloud/ownCloud: server base +
 *  /remote.php/dav/files/<user>/ unless a DAV path was given directly. */
fun webDavRootUrl(provider: CloudProvider, serverUrl: String, username: String): String {
    var base = serverUrl.trim()
    if (!base.startsWith("http://") && !base.startsWith("https://")) base = "https://$base"
    base = base.trimEnd('/')
    if (provider == CloudProvider.WEBDAV) return "$base/"
    if (base.contains("/remote.php/dav") || base.contains("/remote.php/webdav")) return "$base/"
    val user = URLEncoder.encode(username.trim(), "UTF-8").replace("+", "%20")
    return "$base/remote.php/dav/files/$user/"
}

/** Join a remote child name onto a folder URL, encoding the segment. */
fun remoteChildUrl(folderUrl: String, name: String): String {
    val seg = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    return folderUrl.trimEnd('/') + "/" + seg
}

fun parseWebDavDate(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    val formats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    )
    for (f in formats) {
        runCatching {
            val sdf = SimpleDateFormat(f, Locale.US)
            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
            return sdf.parse(raw.trim())?.time
        }
    }
    return null
}

private fun xmlTag(block: String, tag: String): String? {
    val regex = Regex(
        "<(?:[A-Za-z0-9_-]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_-]+:)?$tag>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    return regex.find(block)?.groupValues?.get(1)?.trim()
        ?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")
        ?.replace("&quot;", "\"")?.replace("&apos;", "'")
}

/** Parse a PROPFIND multistatus body. The first response is the folder
 *  itself and is dropped when its href matches [selfHrefPath]. */
fun parsePropfind(xml: String, selfHrefPath: String): List<RemoteItem> {
    val responses = Regex(
        "<(?:[A-Za-z0-9_-]+:)?response(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_-]+:)?response>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .findAll(xml).map { it.groupValues[1] }.toList()
    val out = mutableListOf<RemoteItem>()
    for (block in responses) {
        val hrefRaw = xmlTag(block, "href") ?: continue
        val hrefPath = runCatching { URL(hrefRaw).path }.getOrDefault(hrefRaw)
        if (hrefPath.trimEnd('/') == selfHrefPath.trimEnd('/')) continue
        val isFolder = Regex(
            "<(?:[A-Za-z0-9_-]+:)?collection\\s*/>",
            RegexOption.IGNORE_CASE).containsMatchIn(block) || hrefRaw.endsWith("/")
        val display = xmlTag(block, "displayname")?.takeIf { it.isNotBlank() }
        val decoded = runCatching {
            URLDecoder.decode(hrefPath.trimEnd('/').substringAfterLast('/'), "UTF-8")
        }.getOrDefault(hrefPath.trimEnd('/').substringAfterLast('/'))
        val name = display ?: decoded
        if (name.isBlank()) continue
        out.add(RemoteItem(
            name = name,
            href = hrefRaw,
            isFolder = isFolder,
            size = xmlTag(block, "getcontentlength")?.toLongOrNull(),
            modifiedAt = parseWebDavDate(xmlTag(block, "getlastmodified")),
        ))
    }
    return out.sortedWith(compareByDescending<RemoteItem> { it.isFolder }
        .thenBy { it.name.lowercase() })
}

/** Credentials: AES-GCM with an AndroidKeyStore key; only ciphertext
 *  (iv:ciphertext, base64) is persisted. Metadata holds no password. */
class CloudStore(context: Context) {
    private val prefs = context.getSharedPreferences("filespace_cloud", Context.MODE_PRIVATE)

    fun accounts(): List<CloudAccount> {
        val raw = prefs.getString("accounts", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                CloudAccount(
                    id = o.optString("id"),
                    provider = runCatching { CloudProvider.valueOf(o.optString("provider")) }
                        .getOrDefault(CloudProvider.WEBDAV),
                    label = o.optString("label"),
                    serverUrl = o.optString("server"),
                    username = o.optString("user"),
                    rootUrl = o.optString("root"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveAccount(account: CloudAccount, password: String) {
        val list = accounts().filterNot { it.id == account.id } + account
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().put("id", a.id).put("provider", a.provider.name)
                .put("label", a.label).put("server", a.serverUrl)
                .put("user", a.username).put("root", a.rootUrl))
        }
        prefs.edit().putString("accounts", arr.toString())
            .putString("cred_${account.id}", encrypt(password)).apply()
    }

    fun passwordFor(accountId: String): String? =
        prefs.getString("cred_$accountId", null)?.let { runCatching { decrypt(it) }.getOrNull() }

    fun removeAccount(accountId: String) {
        val list = accounts().filterNot { it.id == accountId }
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(JSONObject().put("id", a.id).put("provider", a.provider.name)
                .put("label", a.label).put("server", a.serverUrl)
                .put("user", a.username).put("root", a.rootUrl))
        }
        prefs.edit().putString("accounts", arr.toString())
            .remove("cred_$accountId").apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val (ivB64, ctB64) = stored.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(),
            GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
    }

    companion object { private const val KEY_ALIAS = "filespace_cloud_key" }
}

fun newAccountId(): String = UUID.randomUUID().toString()

/** Minimal WebDAV client over HttpURLConnection. TLS certificates are
 *  verified by the platform default; invalid certs fail honestly. */
class WebDavClient(private val account: CloudAccount, private val password: String) {

    private fun connect(url: String, method: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = false
        val auth = Base64.encodeToString(
            "${account.username}:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        conn.setRequestProperty("Authorization", "Basic $auth")
        conn.setRequestProperty("User-Agent", "FileSpace")
        return conn
    }

    private fun absolute(href: String): String =
        if (href.startsWith("http://") || href.startsWith("https://")) href
        else {
            val root = URL(account.rootUrl)
            "${root.protocol}://${root.host}" +
                (if (root.port > 0) ":${root.port}" else "") + href
        }

    private fun check(conn: HttpURLConnection, okCodes: Set<Int>) {
        val code = try {
            conn.responseCode
        } catch (e: javax.net.ssl.SSLException) {
            throw CloudException("TLS/certificate error — the server identity could not be verified. Connection refused.")
        } catch (e: java.net.UnknownHostException) {
            throw CloudException("Server not found. Check the server URL and your connection.")
        } catch (e: java.net.SocketTimeoutException) {
            throw CloudException("Server timed out. Check the URL and your connection.")
        } catch (e: java.io.IOException) {
            throw CloudException("Could not reach the server: ${e.message ?: "network error"}")
        }
        when {
            code in okCodes -> Unit
            code == 401 || code == 403 ->
                throw CloudException("Wrong username or password (server said $code). For Nextcloud, use an app password.")
            code == 404 -> throw CloudException("Not found on the server (404). Check the server URL.")
            code in 300..399 -> throw CloudException(
                "Server redirected ($code). Use the final server URL (https) directly.")
            else -> throw CloudException("Server error $code.")
        }
    }

    fun testConnection() { list(account.rootUrl) }

    fun list(folderUrl: String): List<RemoteItem> {
        val conn = connect(folderUrl, "PROPFIND")
        conn.setRequestProperty("Depth", "1")
        conn.setRequestProperty("Content-Type", "application/xml; charset=utf-8")
        conn.doOutput = true
        val body = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:"><d:prop><d:displayname/>
            <d:getcontentlength/><d:getlastmodified/><d:resourcetype/>
            </d:prop></d:propfind>""".toByteArray(Charsets.UTF_8)
        conn.outputStream.use { it.write(body) }
        check(conn, setOf(207, 200))
        val xml = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        val selfPath = runCatching { URL(folderUrl).path }.getOrDefault(folderUrl)
        return parsePropfind(xml, selfPath).map { it.copy(href = absolute(it.href)) }
    }

    fun download(item: RemoteItem, dest: File) {
        val conn = connect(item.href, "GET")
        check(conn, setOf(200))
        conn.inputStream.use { input ->
            dest.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
        }
    }

    fun upload(folderUrl: String, name: String, input: InputStream, size: Long?) {
        val conn = connect(remoteChildUrl(folderUrl, name), "PUT")
        conn.doOutput = true
        if (size != null && size >= 0) conn.setFixedLengthStreamingMode(size)
        else conn.setChunkedStreamingMode(64 * 1024)
        conn.outputStream.use { output -> input.copyTo(output, 64 * 1024) }
        check(conn, setOf(200, 201, 204))
    }

    fun createFolder(folderUrl: String, name: String) {
        val conn = connect(remoteChildUrl(folderUrl, name) + "/", "MKCOL")
        check(conn, setOf(200, 201, 204))
    }

    fun rename(item: RemoteItem, newName: String) {
        val parent = item.href.trimEnd('/').substringBeforeLast('/') + "/"
        val conn = connect(item.href, "MOVE")
        conn.setRequestProperty("Destination", remoteChildUrl(parent, newName))
        conn.setRequestProperty("Overwrite", "F")
        check(conn, setOf(200, 201, 204))
    }

    fun delete(item: RemoteItem) {
        val conn = connect(item.href, "DELETE")
        check(conn, setOf(200, 202, 204))
    }
}
