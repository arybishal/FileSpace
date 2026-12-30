package com.arybishal.filespace

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val releaseUrl: String,
)

sealed class UpdateCheck {
    data class Available(val info: UpdateInfo) : UpdateCheck()
    data class UpToDate(val current: String) : UpdateCheck()
    data class Failed(val message: String) : UpdateCheck()
}

object UpdateChecker {
    const val REPO = "arybishal/FileSpace"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** Parse a GitHub "latest release" JSON payload. Pure, unit-tested. */
    fun parseRelease(json: String, currentVersion: String): UpdateCheck {
        return try {
            val o = JSONObject(json)
            val tag = o.optString("tag_name").trim()
            if (tag.isEmpty()) return UpdateCheck.Failed("The update server sent an unreadable reply.")
            val version = tag.removePrefix("v").removePrefix("V")
            if (compareVersions(version, currentVersion) <= 0) {
                return UpdateCheck.UpToDate(currentVersion)
            }
            val assets = o.optJSONArray("assets")
            var apkUrl = ""; var apkSize = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        apkSize = a.optLong("size")
                        break
                    }
                }
            }
            if (apkUrl.isNotEmpty() && !isTrustedApkUrl(apkUrl)) {
                return UpdateCheck.Failed("The update file link was not from GitHub, so it was refused.")
            }
            if (apkUrl.isEmpty()) {
                return UpdateCheck.Failed("Version $version exists but no installable file was attached to it.")
            }
            UpdateCheck.Available(
                UpdateInfo(
                    version = version,
                    notes = o.optString("body").ifBlank { "No release notes were provided." },
                    apkUrl = apkUrl,
                    apkSize = apkSize,
                    releaseUrl = o.optString("html_url", "https://github.com/$REPO/releases"),
                )
            )
        } catch (e: Exception) {
            UpdateCheck.Failed("Could not read update information. Check your connection and try again.")
        }
    }

    /** Only GitHub release-download hosts over https (appfulltest
     *  v0.3.4 R17: a tampered/malformed payload must not point the
     *  installer at an arbitrary server). Pure, unit-tested. */
    fun isTrustedApkUrl(url: String): Boolean = try {
        val u = java.net.URI(url)
        u.scheme == "https" && u.host in setOf(
            "github.com", "objects.githubusercontent.com",
            "release-assets.githubusercontent.com")
    } catch (_: Exception) { false }

    fun check(currentVersion: String): UpdateCheck {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000; readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "FileSpace-Android")
            }
            when (val code = conn.responseCode) {
                200 -> parseRelease(conn.inputStream.use {
                    readBounded(it, 2 * 1024 * 1024).bytes.toString(Charsets.UTF_8)
                }, currentVersion)
                404 -> UpdateCheck.UpToDate(currentVersion) // no release published yet
                403, 429 -> UpdateCheck.Failed("GitHub is rate-limiting update checks right now. Try again later.")
                else -> UpdateCheck.Failed("Update check failed (server replied $code). Try again later.")
            }
        } catch (e: Exception) {
            UpdateCheck.Failed("No connection to GitHub. Check internet and try again.")
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Download the APK into app-specific storage with progress.
     * Returns the file, or throws with a plain-language message.
     */
    fun download(context: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "updates")
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, "FileSpace-v${info.version}.apk")
        val partial = File(dir, "FileSpace-v${info.version}.apk.part")
        if (!isTrustedApkUrl(info.apkUrl)) {
            throw IllegalStateException("Update link was not from GitHub, so it was refused.")
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("User-Agent", "FileSpace-Android")
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download failed (server replied $code). Use the browser fallback below.")
            }
            val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else info.apkSize
            var done = 0L
            conn.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        output.write(buf, 0, n); done += n
                        onProgress(done, total)
                    }
                    output.flush()
                }
            }
            if (total > 0 && done != total) {
                partial.delete()
                throw IllegalStateException("Download was interrupted ($done of $total bytes). Tap Update now to retry.")
            }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true); partial.delete()
            }
            return target
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("Download failed: ${e.message ?: "connection problem"}. Check internet and retry, or use the browser fallback.")
        } finally {
            conn?.disconnect()
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun unknownSourcesIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
