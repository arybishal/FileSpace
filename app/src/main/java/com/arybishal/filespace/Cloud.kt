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

/**
 * Why [serverUrl] cannot be used, or null if it is an acceptable
 * https server URL (a bare host is accepted and upgraded to https).
 * Plain http is refused outright — no localhost exception — so Basic
 * credentials are never sent in cleartext (Batch C). Credentials
 * embedded in the URL are refused too.
 */
fun webDavServerUrlProblem(serverUrl: String): String? {
    val raw = serverUrl.trim()
    if (raw.isEmpty()) return "Server URL is needed."
    val lower = raw.lowercase()
    if (lower.startsWith("http://")) return "Plain http:// servers are refused: " +
        "your password would travel unencrypted. Use the https:// address of your server."
    val withScheme = if (lower.startsWith("https://")) raw
        else if ("://" in raw) return "Only https:// server URLs are supported."
        else "https://$raw"
    val url = runCatching { URL(withScheme) }.getOrNull()
        ?: return "That server URL could not be understood. Example: https://cloud.example.com"
    if (url.protocol != "https") return "Only https:// server URLs are supported."
    if (url.host.isNullOrBlank()) return "That server URL has no host. Example: https://cloud.example.com"
    if (!url.userInfo.isNullOrBlank())
        return "Remove the username/password from the server URL and use the fields below."
    return null
}

/** Root WebDAV URL for a provider. Nextcloud/ownCloud: server base +
 *  /remote.php/dav/files/<user>/ unless a DAV path was given directly.
 *  Throws [CloudException] for http / non-https / malformed URLs. */
fun webDavRootUrl(provider: CloudProvider, serverUrl: String, username: String): String {
    webDavServerUrlProblem(serverUrl)?.let { throw CloudException(it) }
    var base = serverUrl.trim()
    if (!base.lowercase().startsWith("https://")) base = "https://$base"
    base = base.trimEnd('/')
    if (provider == CloudProvider.WEBDAV) return "$base/"
    if (base.contains("/remote.php/dav") || base.contains("/remote.php/webdav")) return "$base/"
    val user = URLEncoder.encode(username.trim(), "UTF-8").replace("+", "%20")
    return "$base/remote.php/dav/files/$user/"
}

/** Join a remote child name onto a folder URL, encoding the segment.
 *  The name is sanitised first: a picker/server name can never add
 *  path components to the request URL. */
fun remoteChildUrl(folderUrl: String, name: String): String {
    val seg = URLEncoder.encode(safeChildName(name), "UTF-8").replace("+", "%20")
    return folderUrl.trimEnd('/') + "/" + seg
}

/**
 * Host/scheme/port pinning for server-supplied hrefs (Batch C).
 * Resolves [href] against the account [rootUrl] and returns the
 * absolute URL only when it stays on the exact same https origin
 * (scheme + host + effective port) as the account root. Absolute
 * hrefs to another host, http downgrades, different ports,
 * protocol-relative host changes, embedded credentials and malformed
 * hrefs return null — the caller must refuse them and never attach
 * the Authorization header. Relative hrefs resolve inside the root
 * path; dot segments are normalised and cannot escape above "/".
 */
fun pinnedWebDavUrl(rootUrl: String, href: String): String? {
    val root = runCatching { URL(rootUrl.trim()) }.getOrNull() ?: return null
    if (root.protocol != "https" || root.host.isNullOrBlank() ||
        !root.userInfo.isNullOrBlank()) return null
    fun effectivePort(u: URL): Int = if (u.port > 0) u.port else u.defaultPort
    val raw = href.trim()
    if (raw.isEmpty() || raw.any { it.code < 0x20 || it == ' ' }) return null
    val resolved: URL = when {
        raw.startsWith("//") ->
            runCatching { URL("https:$raw") }.getOrNull() ?: return null
        "://" in raw ->
            runCatching { URL(raw) }.getOrNull() ?: return null
        raw.startsWith("/") ->
            runCatching { URL(root, raw) }.getOrNull() ?: return null
        else -> {
            // Relative to the root folder path, dot segments normalised.
            val basePath = root.path.ifEmpty { "/" }
            val dir = if (basePath.endsWith("/")) basePath
                else basePath.substringBeforeLast('/') + "/"
            val segments = mutableListOf<String>()
            for (seg in (dir + raw.substringBefore('?').substringBefore('#')).split('/')) {
                when (seg) {
                    "", "." -> Unit
                    ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                    else -> segments.add(seg)
                }
            }
            val path = "/" + segments.joinToString("/") +
                if (raw.substringBefore('?').endsWith("/")) "/" else ""
            val query = raw.substringAfter('?', "").substringBefore('#')
            runCatching {
                URL(root.protocol, root.host, root.port,
                    path + if (query.isNotEmpty()) "?$query" else "")
            }.getOrNull() ?: return null
        }
    }
    if (resolved.protocol != "https") return null
    if (!resolved.host.equals(root.host, ignoreCase = true)) return null
    if (effectivePort(resolved) != effectivePort(root)) return null
    if (!resolved.userInfo.isNullOrBlank()) return null
    if (!resolved.ref.isNullOrBlank()) return null
    return resolved.toString()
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
        // Pinning gate: credentials are attached only after the URL
        // is proven to be the account's own https origin. A server
        // href pointing elsewhere (or an old http account) is refused
        // here, before any header is set.
        val pinned = pinnedWebDavUrl(account.rootUrl, url) ?: throw CloudException(
            "Refused: this address is not on your server's https origin " +
            "(${account.rootUrl}). Your password was not sent. " +
            "If this account uses http://, remove it and add the https:// address.")
        val conn = URL(pinned).openConnection() as HttpURLConnection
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
        // Bounded: a hostile/huge PROPFIND body cannot OOM the app.
        val read = conn.inputStream.use { readBounded(it, 8 * 1024 * 1024) }
        if (read.truncated) throw CloudException(
            "This folder listing is too large to load safely (over 8 MB). Open a subfolder instead.")
        val xml = read.bytes.toString(Charsets.UTF_8)
        val selfPath = runCatching { URL(folderUrl).path }.getOrDefault(folderUrl)
        val parsed = parsePropfind(xml, selfPath)
        val pinned = parsed.mapNotNull { item ->
            pinnedWebDavUrl(folderUrl, item.href)?.let { item.copy(href = it) }
        }
        if (pinned.size != parsed.size) throw CloudException(
            "The server returned ${parsed.size - pinned.size} link(s) pointing " +
            "outside its own https address. They were refused and your " +
            "password was not sent to them.")
        return pinned
    }

    /** Download to [dest] via a temp file in the same folder, renamed
     *  into place only when complete (and size-verified when the
     *  server reported a size). Partial temps are always cleaned. */
    fun download(item: RemoteItem, dest: File) {
        val conn = connect(item.href, "GET")
        check(conn, setOf(200))
        val parent = dest.absoluteFile.parentFile
            ?: throw CloudException("Download destination is not available.")
        parent.mkdirs()
        val temp = newTempFileIn(parent, ".filespace-dl-")
        try {
            var copied = 0L
            conn.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        output.write(buf, 0, n); copied += n
                    }
                    output.flush()
                }
            }
            if (item.size != null && copied != item.size) throw CloudException(
                "Download incomplete ($copied of ${item.size} bytes) — nothing was saved.")
            if (dest.exists()) dest.delete()
            if (!temp.renameTo(dest)) {
                temp.copyTo(dest, overwrite = true); temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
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
        val destination = pinnedWebDavUrl(
            account.rootUrl, remoteChildUrl(parent, newName))
            ?: throw CloudException("Refused: rename destination is outside your server.")
        val conn = connect(item.href, "MOVE")
        conn.setRequestProperty("Destination", destination)
        conn.setRequestProperty("Overwrite", "F")
        check(conn, setOf(200, 201, 204))
    }

    fun delete(item: RemoteItem) {
        val conn = connect(item.href, "DELETE")
        check(conn, setOf(200, 202, 204))
    }
}
