package com.arybishal.filespace

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Viewer features (v0.4.0 part C): sidecar SRT subtitles (core
 * parseSrt/SrtSubtitles), video resume positions (core
 * videoResumeKey/clampResumePosition), animated GIF, EXIF viewer +
 * strip-location share (core stripExifJpeg), and APK package info.
 */

// ---------- Subtitles (.srt sidecar) ----------

fun srtCueAt(cues: List<SrtCue>, positionMs: Long): String? =
    SrtSubtitles(cues).textAt(positionMs)

/**
 * Sidecar subtitles for a path item: same folder, same basename,
 * .srt extension (case-insensitive). Content items have no known
 * sibling path, so they honestly get none. Bounded read (2 MB).
 */
fun loadSidecarSubtitles(item: FsItem): List<SrtCue> {
    if (item.id.startsWith("content://")) return emptyList()
    val video = File(item.id)
    val parent = video.parentFile ?: return emptyList()
    val base = video.name.substringBeforeLast('.')
    val candidates = listOf(File(parent, "$base.srt"), File(parent, "$base.SRT"))
    val srt = candidates.firstOrNull { it.isFile }
        ?: runCatching {
            parent.listFiles()?.firstOrNull {
                it.isFile && it.name.equals("$base.srt", ignoreCase = true)
            }
        }.getOrNull()
        ?: return emptyList()
    val text = runCatching {
        srt.inputStream().use { readBounded(it, 2 * 1024 * 1024).bytes }
            .toString(Charsets.UTF_8)
    }.getOrNull() ?: return emptyList()
    return parseSrt(text)
}

// ---------- Video resume ----------

/**
 * Resume position per item id, in app-private prefs. Only
 * positions worth resuming are kept (>5 s in, >10 s from the end);
 * completion clears the entry.
 */
object VideoResume {
    private const val PREFS = "video_resume"
    const val MIN_RESUME_MS = 5_000
    const val END_GUARD_MS = 10_000

    private fun key(itemId: String): String = videoResumeKey(itemId)

    fun save(context: Context, itemId: String, positionMs: Int, durationMs: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (resumeTarget(positionMs, durationMs) == null) {
            prefs.edit().remove(key(itemId)).apply()
        } else {
            prefs.edit().putInt(key(itemId),
                clampResumePosition(positionMs.toLong(), durationMs.toLong())
                    .toInt()).apply()
        }
    }

    fun load(context: Context, itemId: String): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(key(itemId), 0)

    fun clear(context: Context, itemId: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(key(itemId)).apply()
    }

    /** Saved position to seek to, or null when not worth resuming. */
    fun resumeTarget(savedMs: Int, durationMs: Int): Int? =
        if (savedMs > MIN_RESUME_MS && durationMs > 0 &&
            savedMs < durationMs - END_GUARD_MS) savedMs else null
}

// ---------- Animated GIF ----------

/**
 * Animated GIF via ImageDecoder/AnimatedImageDrawable (API 28+).
 * Calls [onFailed] for older APIs / decode errors so the caller
 * falls back to the static sampled bitmap — never a blank screen.
 */
@Composable
fun AnimatedGifImage(item: FsItem, modifier: Modifier = Modifier,
                     onFailed: () -> Unit) {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 28) {
        LaunchedEffect(item.id) { onFailed() }
        return
    }
    AndroidView(
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                runCatching {
                    val source = if (item.id.startsWith("content://")) {
                        ImageDecoder.createSource(
                            ctx.contentResolver, Uri.parse(item.id))
                    } else {
                        ImageDecoder.createSource(File(item.id))
                    }
                    val drawable = ImageDecoder.decodeDrawable(source)
                    setImageDrawable(drawable)
                    (drawable as? AnimatedImageDrawable)?.start()
                }.onFailure { onFailed() }
            }
        },
        modifier = modifier,
        onRelease = { view ->
            (view.drawable as? AnimatedImageDrawable)?.stop()
            view.setImageDrawable(null)
        },
    )
    // Keep context referenced for recomposition correctness.
    LaunchedEffect(context, item.id) { }
}

// ---------- EXIF ----------

data class ExifInfo(
    val rows: List<Pair<String, String>>,
    val hasGps: Boolean,
)

private fun exifOf(context: Context, item: FsItem): ExifInterface? =
    runCatching {
        if (item.id.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(item.id))
                ?.use { ExifInterface(it) }
        } else {
            ExifInterface(item.id)
        }
    }.getOrNull()

/** Read EXIF tags with android.media.ExifInterface (no extra dep). */
fun readExif(context: Context, item: FsItem): ExifInfo? {
    val exif = exifOf(context, item) ?: return null
    val rows = mutableListOf<Pair<String, String>>()
    fun add(label: String, tag: String) {
        exif.getAttribute(tag)?.takeIf { it.isNotBlank() }
            ?.let { rows.add(label to it) }
    }
    add("Taken", ExifInterface.TAG_DATETIME_ORIGINAL)
    if (rows.none { it.first == "Taken" }) add("Date/time", ExifInterface.TAG_DATETIME)
    add("Camera make", ExifInterface.TAG_MAKE)
    add("Camera model", ExifInterface.TAG_MODEL)
    val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
    val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
    if (w > 0 && h > 0) rows.add("Dimensions" to "$w × $h")
    add("Exposure", ExifInterface.TAG_EXPOSURE_TIME)
    add("Aperture", ExifInterface.TAG_F_NUMBER)
    add("ISO", ExifInterface.TAG_ISO_SPEED_RATINGS)
    add("Focal length", ExifInterface.TAG_FOCAL_LENGTH)
    add("Software", ExifInterface.TAG_SOFTWARE)
    val latLong = FloatArray(2)
    val hasGps = runCatching { exif.getLatLong(latLong) }.getOrDefault(false) ||
        exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null
    rows.add("Location (GPS)" to if (hasGps) "Present in file" else "Not present")
    return ExifInfo(rows, hasGps)
}

/**
 * Copies the image into cache with every EXIF/XMP segment removed
 * (core [stripExifJpeg]; original untouched) and shares the
 * stripped copy. Returns an error message, or null when the share
 * sheet was launched. JPEG only — other formats are reported
 * honestly instead of sharing unstripped metadata.
 * NOTE for integration: cacheDir/shared must be covered by
 * res/xml/file_paths.xml (<cache-path name="shared" path="shared/"/>)
 * or FileProvider throws and the error below is shown.
 */
fun stripLocationAndShare(context: Context, item: FsItem): String? {
    val ext = item.extension
    if (ext != "jpg" && ext != "jpeg") {
        return "Location can only be stripped from JPEG photos here " +
            "(this is a ${ext.uppercase().ifBlank { "non-JPEG" }} file). " +
            "The original was not changed."
    }
    return runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val copy = File(dir, item.name)
        val input = FileEngine.openInput(context, item)
            ?: return "Could not open this photo."
        val result = input.use { ins ->
            copy.outputStream().use { out -> stripExifJpeg(ins, out) }
        }
        if (!result.wasJpeg) {
            copy.delete()
            return "This file is not a readable JPEG, so its location " +
                "could not be stripped. The original was not changed."
        }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", copy)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "Share photo without location")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    }.getOrElse { e ->
        "Could not prepare a location-free copy: ${e.message ?: "unknown error"}. " +
            "The original was not changed."
    }
}

@Composable
fun ExifDialog(item: FsItem, onDismiss: () -> Unit,
               onMessage: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember(item.id) { mutableStateOf<ExifInfo?>(null) }
    var loaded by remember(item.id) { mutableStateOf(false) }
    var stripping by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id) {
        info = withContext(Dispatchers.IO) { readExif(context, item) }
        loaded = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Photo details (EXIF)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    !loaded -> CircularProgressIndicator()
                    info == null -> Text(
                        "No EXIF data could be read from this image.",
                        style = MaterialTheme.typography.bodyMedium)
                    else -> info!!.rows.forEach { (label, value) ->
                        Text(label, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (info?.hasGps == true) {
                Button(
                    onClick = {
                        stripping = true
                        scope.launch {
                            val error = withContext(Dispatchers.IO) {
                                stripLocationAndShare(context, item)
                            }
                            stripping = false
                            if (error != null) onMessage(error) else onDismiss()
                        }
                    },
                    enabled = !stripping,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(if (stripping) "Preparing…" else "Strip location & share") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
        },
    )
}

// ---------- APK info ----------

data class ApkInfo(
    val label: String?,
    val versionName: String?,
    val versionCode: Long,
    val packageName: String,
    val permissions: List<String>,
    val minSdk: Int?,
    val targetSdk: Int?,
    val sizeBytes: Long?,
)

/**
 * Parses an APK's PackageInfo without installing it. Path items
 * parse in place; content items are copied to cache first
 * (getPackageArchiveInfo needs a real path).
 */
fun apkInfo(context: Context, item: FsItem): ApkInfo? {
    val path: String = if (item.id.startsWith("content://")) {
        val tmp = File(context.cacheDir, "apk-info-${System.nanoTime()}.apk")
        val copied = runCatching {
            val input = FileEngine.openInput(context, item) ?: return null
            input.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
            tmp.absolutePath
        }.getOrNull() ?: return null
        copied
    } else item.id
    return try {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(
            path, PackageManager.GET_PERMISSIONS) ?: return null
        val appInfo = info.applicationInfo
        var label: String? = null
        if (appInfo != null) {
            // Required so loadLabel can read resources from the archive.
            appInfo.sourceDir = path
            appInfo.publicSourceDir = path
            label = runCatching {
                appInfo.loadLabel(context.packageManager).toString()
            }.getOrNull()
        }
        ApkInfo(
            label = label,
            versionName = info.versionName,
            versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
                else @Suppress("DEPRECATION") info.versionCode.toLong(),
            packageName = info.packageName ?: "",
            permissions = info.requestedPermissions?.toList() ?: emptyList(),
            minSdk = appInfo?.minSdkVersion?.takeIf { it > 0 },
            targetSdk = appInfo?.targetSdkVersion?.takeIf { it > 0 },
            sizeBytes = item.size ?: runCatching { File(path).length() }.getOrNull(),
        )
    } catch (e: Exception) {
        null
    } finally {
        if (item.id.startsWith("content://")) runCatching { File(path).delete() }
    }
}

/**
 * APK details dialog. Integration point (parent/sibling): show
 * this from Preview ⋮ / Properties for FileKind.APK items, or
 * before install in AppState.openItem — App.kt/Browser.kt are not
 * owned by part C, so it is provided ready to wire:
 *   var showApk by remember { mutableStateOf(false) }
 *   if (showApk) ApkInfoDialog(item, onDismiss = { showApk = false },
 *       onInstall = { state.installApk(item) })
 */
@Composable
fun ApkInfoDialog(item: FsItem, onDismiss: () -> Unit,
                  onInstall: (() -> Unit)? = null) {
    val context = LocalContext.current
    var info by remember(item.id) { mutableStateOf<ApkInfo?>(null) }
    var loaded by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id) {
        info = withContext(Dispatchers.IO) { apkInfo(context, item) }
        loaded = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(info?.label ?: item.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())
                    .fillMaxWidth()) {
                when {
                    !loaded -> CircularProgressIndicator()
                    info == null -> Text(
                        "This APK could not be read. It may be damaged " +
                            "or not a real Android package.",
                        style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        val apk = info!!
                        @Composable fun row(label: String, value: String) {
                            Text(label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(6.dp))
                        }
                        row("Package", apk.packageName)
                        row("Version",
                            "${apk.versionName ?: "unknown"} (${apk.versionCode})")
                        apk.minSdk?.let { row("Minimum Android", "API $it") }
                        apk.targetSdk?.let { row("Target Android", "API $it") }
                        row("Size", formatSize(apk.sizeBytes))
                        Text("Permissions (${apk.permissions.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold)
                        if (apk.permissions.isEmpty()) {
                            Text("None requested",
                                style = MaterialTheme.typography.bodyMedium)
                        } else {
                            apk.permissions.sorted().forEach { permission ->
                                Text("• " + permission.removePrefix(
                                    "android.permission."),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(vertical = 1.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (onInstall != null && info != null) {
                Button(onClick = { onInstall(); onDismiss() },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Install") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
        },
    )
}

/**
 * Asks POST_NOTIFICATIONS once (API 33+) so the audio/operation
 * foreground-service notifications are visible. Asked in context
 * (first audio play / first long operation), never again after.
 */
@Composable
fun RequestNotificationPermissionOnce() {
    val context = LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts
            .RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < 33) return@LaunchedEffect
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return@LaunchedEffect
        val prefs = context.getSharedPreferences(
            "filespace_perms", Context.MODE_PRIVATE)
        if (prefs.getBoolean("notif_asked", false)) return@LaunchedEffect
        prefs.edit().putBoolean("notif_asked", true).apply()
        runCatching {
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
