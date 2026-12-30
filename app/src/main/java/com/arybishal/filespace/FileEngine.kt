package com.arybishal.filespace

import android.content.ContentUris
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

sealed class ListResult {
    data class Ok(val items: List<FsItem>) : ListResult()
    data class PermissionDenied(val reason: String) : ListResult()
    data class Error(val message: String) : ListResult()
}

/** Honest volume classification: SD vs USB-OTG is only claimed when
 *  Android's description/path says so; otherwise [REMOVABLE]. */
enum class VolumeKind { INTERNAL, SD_CARD, USB_OTG, REMOVABLE }

data class VolumeInfo(
    val label: String,               // custom app label if set, else system label
    val path: String,                // "" when Android reports no mount path
    val total: Long, val free: Long, val removable: Boolean,
    val systemLabel: String = label,
    val kind: VolumeKind = if (removable) VolumeKind.REMOVABLE else VolumeKind.INTERNAL,
    val state: String = Environment.MEDIA_MOUNTED, // Environment.MEDIA_* value
    val uuid: String? = null,
    val isPrimary: Boolean = false,
    val emulated: Boolean = false,
) {
    val used: Long get() = (total - free).coerceAtLeast(0)
    val mounted: Boolean get() = state == Environment.MEDIA_MOUNTED ||
        state == Environment.MEDIA_MOUNTED_READ_ONLY
    val readOnly: Boolean get() = state == Environment.MEDIA_MOUNTED_READ_ONLY
    val browseable: Boolean get() = mounted && path.isNotBlank()
    /** Stable identity for the persisted app label (survives remounts
     *  at a different path when Android reports a UUID). */
    val labelKey: String get() = uuid?.takeIf { it.isNotBlank() } ?: path
    val kindLabel: String get() = when (kind) {
        VolumeKind.INTERNAL -> "Internal storage"
        VolumeKind.SD_CARD -> "SD card"
        VolumeKind.USB_OTG -> "USB / OTG drive"
        VolumeKind.REMOVABLE -> "Removable storage (SD / USB)"
    }
    val stateLabel: String get() = when (state) {
        Environment.MEDIA_MOUNTED -> "Mounted"
        Environment.MEDIA_MOUNTED_READ_ONLY -> "Mounted read-only"
        Environment.MEDIA_UNMOUNTED -> "Not mounted"
        Environment.MEDIA_REMOVED -> "Removed"
        Environment.MEDIA_BAD_REMOVAL -> "Removed unsafely"
        Environment.MEDIA_CHECKING -> "Checking…"
        Environment.MEDIA_EJECTING -> "Ejecting…"
        Environment.MEDIA_UNMOUNTABLE -> "Cannot be mounted"
        Environment.MEDIA_NOFS -> "No supported file system"
        Environment.MEDIA_SHARED -> "Shared with a computer"
        else -> state.ifBlank { "Unknown state" }
    }
    fun toPlace(): Place = Place(
        id = if (isPrimary) "internal" else "volume:$path",
        label = label,
        kind = if (kind == VolumeKind.INTERNAL) PlaceKind.INTERNAL else PlaceKind.VOLUME,
        rootRef = path, removable = removable, available = browseable)
}

/**
 * User-chosen display labels for volumes, persisted in private
 * SharedPreferences. Android does not let apps rename a volume, so
 * this is honestly an in-FileSpace label only — the card's real
 * volume name (as other apps/computers see it) is unchanged.
 */
object VolumeLabels {
    private const val PREFS = "filespace_volume_labels"
    fun all(context: Context): Map<String, String> = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .mapNotNull { (k, v) -> (v as? String)?.takeIf { it.isNotBlank() }?.let { k to it } }
            .toMap()
    }.getOrDefault(emptyMap())

    /** Blank [label] clears the custom label (back to the system one). */
    fun set(context: Context, volume: VolumeInfo, label: String) {
        if (volume.labelKey.isBlank()) return
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (label.isBlank()) edit.remove(volume.labelKey)
        else edit.putString(volume.labelKey, label.trim().take(60))
        edit.apply()
    }
}

data class OpResult(val succeeded: Int, val failed: List<String>, val skipped: Int = 0,
                    val notes: List<String> = emptyList(),
                    val items: List<OpItemResult> = emptyList(),
                    val cancelled: Boolean = false) {
    /** Full per-item report for the summary dialog (Batch B). */
    fun report(title: String): OpReport = OpReport(
        title = title,
        items = items.ifEmpty {
            failed.map { OpItemResult(it.substringBefore(" ("), OpItemStatus.FAILED, it) }
        },
        notes = notes, cancelled = cancelled)
}

object FileEngine {

    fun internalRoot(): File = Environment.getExternalStorageDirectory()

    fun isAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    /**
     * All volumes Android reports — internal, SD and USB-OTG —
     * including removable ones that are present but not mounted
     * (total/free are then 0, never guessed from the empty mount
     * point). Custom app labels ([VolumeLabels]) replace the system
     * label in [VolumeInfo.label]; the system one stays available.
     */
    fun volumes(context: Context): List<VolumeInfo> {
        val custom = VolumeLabels.all(context)
        val out = mutableListOf<VolumeInfo>()
        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            // Pre-Android-11 StorageVolume has no directory; derive
            // volume roots from the app-specific dirs instead
            // (<root>/Android/data/<pkg>/files -> <root>).
            val legacyRoots = if (Build.VERSION.SDK_INT >= 30) emptyList() else
                runCatching {
                    context.getExternalFilesDirs(null).filterNotNull().mapNotNull { dir ->
                        val p = dir.absolutePath
                        val marker = "/Android/data/"
                        val idx = p.indexOf(marker)
                        if (idx > 0) p.substring(0, idx) else null
                    }.distinct()
                }.getOrDefault(emptyList())
            val legacyExternal = legacyRoots.filter {
                it != internalRoot().absolutePath
            }.toMutableList()
            for (v in sm.storageVolumes) {
                val path = when {
                    Build.VERSION.SDK_INT >= 30 -> v.directory?.absolutePath ?: ""
                    v.isPrimary -> internalRoot().absolutePath
                    legacyExternal.isNotEmpty() -> legacyExternal.removeAt(0)
                    else -> ""
                }
                val state = if (path.isBlank()) Environment.MEDIA_REMOVED
                    else runCatching { Environment.getExternalStorageState(File(path)) }
                        .getOrDefault(Environment.MEDIA_UNKNOWN)
                val mounted = state == Environment.MEDIA_MOUNTED ||
                    state == Environment.MEDIA_MOUNTED_READ_ONLY
                // Only stat a mounted volume: StatFs on an unmounted
                // mount point would report the underlying internal fs.
                val stat = if (mounted && path.isNotBlank())
                    runCatching { StatFs(path) }.getOrNull() else null
                val systemLabel = v.getDescription(context)?.takeIf { it.isNotBlank() }
                    ?: if (v.isPrimary) "Internal storage" else "Removable storage"
                val uuid = runCatching { v.uuid }.getOrNull()?.takeIf { it.isNotBlank() }
                val kind = classifyVolume(v.isPrimary, v.isEmulated, v.isRemovable,
                    systemLabel, path)
                val key = uuid ?: path
                out.add(VolumeInfo(
                    label = custom[key] ?: systemLabel,
                    path = path,
                    total = stat?.totalBytes ?: 0L,
                    free = stat?.availableBytes ?: 0L,
                    removable = v.isRemovable,
                    systemLabel = systemLabel, kind = kind, state = state,
                    uuid = uuid, isPrimary = v.isPrimary, emulated = v.isEmulated))
            }
        } catch (_: Exception) { }
        if (out.none { it.kind == VolumeKind.INTERNAL }) {
            val root = internalRoot()
            runCatching {
                val stat = StatFs(root.absolutePath)
                val key = root.absolutePath
                out.add(0, VolumeInfo(
                    label = custom[key] ?: "Internal storage", path = key,
                    total = stat.totalBytes, free = stat.availableBytes,
                    removable = false, systemLabel = "Internal storage",
                    kind = VolumeKind.INTERNAL,
                    state = runCatching { Environment.getExternalStorageState(root) }
                        .getOrDefault(Environment.MEDIA_MOUNTED),
                    isPrimary = true, emulated = true))
            }
        }
        // Internal first, then mounted removable, then the rest.
        return out.distinctBy { it.uuid ?: it.path.ifBlank { it.systemLabel } }
            .sortedWith(compareBy(
                { if (it.kind == VolumeKind.INTERNAL) 0 else 1 },
                { if (it.mounted) 0 else 1 }))
    }

    /** SD vs USB-OTG only when Android's own description/path says
     *  so; a bare UUID mount point could be either, so it stays
     *  honestly generic ([VolumeKind.REMOVABLE]). */
    private fun classifyVolume(primary: Boolean, emulated: Boolean,
                               removable: Boolean, label: String,
                               path: String): VolumeKind {
        if (primary || emulated || !removable) return VolumeKind.INTERNAL
        val text = (label + " " + path).lowercase(java.util.Locale.ROOT)
        return when {
            "usb" in text || "otg" in text -> VolumeKind.USB_OTG
            "sdcard" in text || "sd card" in text || "microsd" in text ||
                "micro sd" in text -> VolumeKind.SD_CARD
            else -> VolumeKind.REMOVABLE
        }
    }

    fun places(context: Context, safPlaces: List<Pair<String, String>>): List<Place> {
        val out = mutableListOf<Place>()
        // Only mounted volumes are browsable places; unmounted /
        // removed ones are shown in Storage Manager, not as places.
        volumes(context).filter { it.browseable }.forEach { out.add(it.toPlace()) }
        safPlaces.forEach { (uri, label) ->
            out.add(Place("saf:$uri", label, PlaceKind.SAF, uri,
                available = Saf.exists(context, Uri.parse(uri))))
        }
        return out
    }

    // ---------- Listing ----------

    fun listPath(placeId: String, path: String): ListResult =
        listPathProgressive(placeId, path)

    /**
     * Progressive folder listing (Batch D): names first, then items
     * are stat-mapped in chunks and emitted via [onChunk] (partial
     * list + done flag) so a 10,000-item folder shows content
     * immediately instead of freezing on one giant map. Child counts
     * are NOT computed here (that was a list() call per subfolder);
     * see [fillChildCounts]. Cancellable between chunks.
     */
    fun listPathProgressive(
        placeId: String, path: String, chunkSize: Int = 400,
        isCancelled: () -> Boolean = { false },
        onChunk: ((List<FsItem>, Boolean) -> Unit)? = null,
    ): ListResult {
        val dir = File(path)
        if (!dir.exists()) return ListResult.Error("This folder no longer exists.")
        if (!dir.isDirectory) return ListResult.Error("This is not a folder.")
        val names = try { dir.list() } catch (e: SecurityException) { null }
            ?: return ListResult.PermissionDenied(
                if (isAndroidRestricted(path))
                    "Android protects other apps' folders inside Android/data and Android/obb. " +
                    "Even all-files access cannot open them. Add one app's folder with the system " +
                    "picker instead — FileSpace will save it as a place."
                else
                    "Android is blocking direct access to this folder. Grant all-files access in Settings, or add the folder with the system picker.")
        val items = ArrayList<FsItem>(names.size)
        for (range in listingChunks(names.size, chunkSize)) {
            if (isCancelled()) break
            for (i in range) {
                val f = File(dir, names[i])
                val isDir = f.isDirectory
                items.add(FsItem(
                    id = f.absolutePath, name = names[i], isFolder = isDir,
                    size = if (isDir) null else runCatching { f.length() }.getOrNull(),
                    modifiedAt = runCatching { f.lastModified() }.getOrNull()?.takeIf { it > 0 },
                    mimeType = if (isDir) null else mimeForName(names[i]),
                    placeId = placeId, parentId = path,
                    isHidden = names[i].startsWith("."), canWrite = f.canWrite(),
                    childCount = null,
                ))
            }
            onChunk?.invoke(items.toList(), items.size >= names.size)
        }
        if (names.isEmpty()) onChunk?.invoke(emptyList(), true)
        return ListResult.Ok(items)
    }

    /**
     * Lazy child counts (Batch D): filled in after the listing is on
     * screen, chunk by chunk, only when the folder count is sane
     * (<= 500 subfolders — beyond that rows keep the honest "Folder"
     * label instead of paying 10k list() calls). [onChunk] receives
     * id -> count updates. Cancellable.
     */
    fun fillChildCounts(
        items: List<FsItem>, chunkSize: Int = 100,
        isCancelled: () -> Boolean = { false },
        onChunk: (Map<String, Int>) -> Unit,
    ) {
        val folders = items.filter {
            it.isFolder && !it.id.startsWith("content://") &&
                !isAndroidRestricted(it.id)
        }
        if (folders.isEmpty() || folders.size > 500) return
        for (range in listingChunks(folders.size, chunkSize)) {
            if (isCancelled()) return
            val updates = mutableMapOf<String, Int>()
            for (i in range) {
                val f = folders[i]
                runCatching { File(f.id).list()?.size }.getOrNull()
                    ?.let { updates[f.id] = it }
            }
            if (updates.isNotEmpty()) onChunk(updates)
        }
    }

    fun listSaf(context: Context, placeId: String, docUri: Uri): ListResult {
        val node = Saf.node(context, docUri)
            ?: return ListResult.Error("This folder no longer exists or access was revoked. Remove it and add it again.")
        if (!node.isFolder) return ListResult.Error("This is not a folder.")
        val children = Saf.children(context, docUri)
            ?: return ListResult.PermissionDenied("Access to this folder was revoked. Add it again with the system picker.")
        val items = children.map { d ->
            FsItem(
                id = d.uri.toString(), name = d.name, isFolder = d.isFolder,
                size = if (d.isFolder) null else d.size,
                modifiedAt = d.modifiedAt,
                mimeType = d.mimeType, placeId = placeId, parentId = docUri.toString(),
                isHidden = d.name.startsWith("."), canWrite = d.canWrite,
            )
        }
        return ListResult.Ok(items)
    }

    // ---------- Categories (MediaStore) ----------

    data class Category(val key: String, val label: String, val kind: FileKind?)

    val categories = listOf(
        Category("images", "Images", FileKind.IMAGE),
        Category("videos", "Videos", FileKind.VIDEO),
        Category("audio", "Audio", FileKind.AUDIO),
        Category("documents", "Documents", FileKind.DOCUMENT),
        Category("downloads", "Downloads", null),
        Category("apks", "APKs", FileKind.APK),
        Category("archives", "Archives", FileKind.ARCHIVE),
        Category("large", "Large files", null),
    )

    fun categoryItems(context: Context, key: String, limit: Int = 500,
                      isCancelled: () -> Boolean = { false }): List<FsItem> {
        if (isCancelled()) return emptyList()
        val out = mutableListOf<FsItem>()
        try {
            when (key) {
                "images" -> queryMedia(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, out, limit)
                "videos" -> queryMedia(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, out, limit)
                "audio" -> queryMedia(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, out, limit)
                "downloads" -> {
                    if (Build.VERSION.SDK_INT >= 29) {
                        queryMedia(context, MediaStore.Downloads.EXTERNAL_CONTENT_URI, out, limit)
                    }
                    if (out.isEmpty()) {
                        val dl = File(internalRoot(), Environment.DIRECTORY_DOWNLOADS)
                        (listPath("category:downloads", dl.absolutePath) as? ListResult.Ok)?.items?.let { out.addAll(it) }
                    }
                }
                "documents", "apks", "archives", "large" -> {
                    val exts = when (key) {
                        "documents" -> setOf("pdf","doc","docx","odt","rtf","txt","md","xls","xlsx","ppt","pptx","csv")
                        "apks" -> setOf("apk","xapk","apks")
                        "archives" -> setOf("zip","rar","7z","tar","gz","bz2","xz")
                        else -> null
                    }
                    queryFiles(context, exts, if (key == "large") 100L * 1024 * 1024 else null, out, limit)
                }
            }
        } catch (_: SecurityException) { }
        return out
    }

    private fun extSelection(exts: Set<String>): Pair<String, Array<String>> =
        exts.joinToString(" OR ") { "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?" } to
            exts.map { "%.$it" }.toTypedArray()

    /** Gallery: photos+videos newest first, bucket (album) in parentId. */
    fun galleryItems(context: Context, limit: Int = 600): List<FsItem> {
        val out = mutableListOf<FsItem>()
        for (uri in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                           MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            try {
                val proj = arrayOf(MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.MIME_TYPE,
                    "bucket_display_name")
                context.contentResolver.query(uri, proj, null, null,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { c ->
                    val idI = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val dateI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                    val mimeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                    val bucketI = c.getColumnIndex("bucket_display_name")
                    while (c.moveToNext() && out.size < limit * 2) {
                        out.add(FsItem(
                            id = ContentUris.withAppendedId(uri, c.getLong(idI)).toString(),
                            name = c.getString(nameI) ?: "(unnamed)", isFolder = false,
                            size = c.getLong(sizeI), modifiedAt = c.getLong(dateI) * 1000,
                            mimeType = c.getString(mimeI), placeId = "gallery",
                            parentId = if (bucketI >= 0) c.getString(bucketI) else null,
                            canWrite = false))
                    }
                }
            } catch (_: Exception) { }
        }
        return out.sortedByDescending { it.modifiedAt ?: 0 }.take(limit)
    }

    fun categoryCount(context: Context, key: String): Int? {
        // Real count or null (omitted in UI) — never invented.
        return try {
            val uri = when (key) {
                "images" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                "videos" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                // Docs/APKs/archives/large: real Files-collection
                // count (v0.2.1 — Docs showed no count beside others).
                "documents", "apks", "archives", "large", "downloads" ->
                    if (Build.VERSION.SDK_INT >= 29)
                        MediaStore.Files.getContentUri("external") else return null
                else -> return null
            }
            val (sel, args) = when (key) {
                "documents" -> extSelection(setOf("pdf","doc","docx","odt","rtf","txt","md","xls","xlsx","ppt","pptx","csv"))
                "apks" -> extSelection(setOf("apk","xapk","apks"))
                "archives" -> extSelection(setOf("zip","rar","7z","tar","gz","bz2","xz"))
                "large" -> "${MediaStore.MediaColumns.SIZE} >= ?" to arrayOf((100L*1024*1024).toString())
                "downloads" -> "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf("Download%")
                else -> null to null
            }
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), sel, args, null)?.use { it.count }
        } catch (_: Exception) { null }
    }

    private fun queryMedia(context: Context, uri: Uri, out: MutableList<FsItem>, limit: Int) {
        val proj = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        val sort = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
            val idI = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val mimeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            while (c.moveToNext() && out.size < limit) {
                val itemUri = ContentUris.withAppendedId(uri, c.getLong(idI))
                out.add(FsItem(
                    id = itemUri.toString(), name = c.getString(nameI) ?: "(unnamed)",
                    isFolder = false, size = c.getLong(sizeI),
                    modifiedAt = c.getLong(dateI) * 1000, mimeType = c.getString(mimeI),
                    placeId = "category", canWrite = false,
                ))
            }
        }
    }


    /**
     * Newest files added to the device, across media + downloads +
     * documents, DATE_ADDED descending. Real MediaStore data only;
     * collections without permission are skipped, never faked.
     */
    fun recentFiles(context: Context, limit: Int = 50,
                    isCancelled: () -> Boolean = { false }): List<FsItem> {
        val out = mutableListOf<FsItem>()
        val collections = mutableListOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            collections.add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            collections.add(MediaStore.Files.getContentUri("external"))
        }
        for (uri in collections) {
            if (isCancelled()) break
            try { queryRecent(context, uri, out, limit) } catch (_: Exception) { }
        }
        return mergeRecent(out, limit)
    }

    private fun queryRecent(context: Context, uri: Uri, out: MutableList<FsItem>, limit: Int) {
        // DATE_ADDED exists from API 29; older devices sort by modified.
        val addedCol = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.MediaColumns.DATE_ADDED else MediaStore.MediaColumns.DATE_MODIFIED
        val proj = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED,
            addedCol, MediaStore.MediaColumns.MIME_TYPE,
        )
        val sort = "$addedCol DESC"
        context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
            val idI = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val modI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val addI = c.getColumnIndexOrThrow(addedCol)
            val mimeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            var taken = 0
            while (c.moveToNext() && taken < limit) {
                val name = c.getString(nameI) ?: continue
                val mime = c.getString(mimeI)
                // Files collection overlaps media collections; keep only
                // non-media there (documents, archives, APKs, downloads).
                if (uri.toString().contains("/file") &&
                    (mime?.startsWith("image/") == true || mime?.startsWith("video/") == true ||
                     mime?.startsWith("audio/") == true)) continue
                val added = c.getLong(addI) * 1000
                out.add(FsItem(
                    id = ContentUris.withAppendedId(uri, c.getLong(idI)).toString(),
                    name = name, isFolder = false, size = c.getLong(sizeI),
                    modifiedAt = c.getLong(modI) * 1000, mimeType = mime,
                    placeId = "recent", canWrite = false, addedAt = added,
                ))
                taken++
            }
        }
    }

    private fun queryFiles(context: Context, exts: Set<String>?, minSize: Long?, out: MutableList<FsItem>, limit: Int) {
        if (Build.VERSION.SDK_INT < 29) return
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        val sel = if (minSize != null) "${MediaStore.MediaColumns.SIZE} > ?" else null
        val args = if (minSize != null) arrayOf(minSize.toString()) else null
        val sort = "${MediaStore.MediaColumns.SIZE} DESC"
        context.contentResolver.query(uri, proj, sel, args, sort)?.use { c ->
            val idI = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dateI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val mimeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            while (c.moveToNext() && out.size < limit) {
                val name = c.getString(nameI) ?: continue
                if (exts != null && name.substringAfterLast('.', "").lowercase() !in exts) continue
                val itemUri = ContentUris.withAppendedId(uri, c.getLong(idI))
                out.add(FsItem(
                    id = itemUri.toString(), name = name, isFolder = false,
                    size = c.getLong(sizeI), modifiedAt = c.getLong(dateI) * 1000,
                    mimeType = c.getString(mimeI), placeId = "category", canWrite = false,
                ))
            }
        }
    }

    // ---------- Item helpers ----------

    fun itemUri(context: Context, item: FsItem): Uri {
        return if (item.id.startsWith("content://")) Uri.parse(item.id)
        else androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", File(item.id))
    }

    fun openInput(context: Context, item: FsItem): InputStream? =
        if (item.id.startsWith("content://")) context.contentResolver.openInputStream(Uri.parse(item.id))
        else File(item.id).inputStream()

    fun displayPath(item: FsItem): String =
        if (item.id.startsWith("content://")) "Shared via Android picker"
        else item.id

    private data class FolderSizeEntry(
        val bytes: Long, val count: Int, val mtime: Long, val atMs: Long)
    private val folderSizeCache =
        BoundedCache<String, FolderSizeEntry>(maxEntries = 64)

    /** Drop cached folder sizes (called after every mutation). */
    fun invalidateFolderSizes() = folderSizeCache.clear()

    fun folderSize(path: String, maxDepth: Int = 12,
                   isCancelled: () -> Boolean = { false }): Pair<Long, Int> {
        val dir = File(path)
        val mtime = runCatching { dir.lastModified() }.getOrDefault(0L)
        folderSizeCache[path]?.let { e ->
            if (folderSizeCacheValid(e.mtime, mtime, e.atMs,
                    System.currentTimeMillis())) return e.bytes to e.count
        }
        var total = 0L; var count = 0
        fun walk(f: File, depth: Int) {
            if (depth > maxDepth || count > 200_000 || isCancelled()) return
            val kids = try { f.listFiles() } catch (_: Exception) { null } ?: return
            for (k in kids) {
                if (isCancelled()) return
                count++
                if (k.isDirectory) walk(k, depth + 1)
                else total += runCatching { k.length() }.getOrDefault(0)
            }
        }
        walk(dir, 0)
        if (!isCancelled()) {
            folderSizeCache[path] = FolderSizeEntry(
                total, count, mtime, System.currentTimeMillis())
        }
        return total to count
    }

    fun sha256(context: Context, item: FsItem,
               isCancelled: () -> Boolean = { false },
               onProgress: (Long) -> Unit): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            openInput(context, item)?.use { input ->
                val buf = ByteArray(64 * 1024); var done = 0L
                while (true) {
                    if (isCancelled()) return null
                    val n = input.read(buf); if (n < 0) break
                    digest.update(buf, 0, n); done += n; onProgress(done)
                }
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) { null }
    }

    // ---------- Operations (direct path + SAF destination) ----------
    //
    // Batch A (v0.1.4) safety contract, enforced here for every caller:
    //  - folder into itself/descendant is blocked (canonical path check;
    //    SAF document-id check where ids are path-like);
    //  - move into the same folder is a no-op, copy into the same
    //    folder becomes keep-both — an item never replaces itself;
    //  - writes go to a temp name in the destination and rename into
    //    place only when complete + size-verified; replace swaps via
    //    a backup rename, the old destination is never deleted first;
    //  - SAF destinations: temp document + rename where the provider
    //    supports it; if rename is refused the completed temp copy is
    //    kept and named in the result instead of being deleted;
    //  - free space is checked before starting (StatFs for path
    //    destinations; SAF free space is unknown and reported as such);
    //  - a failed child inside a folder fails the whole item, the
    //    partial temp tree is removed and the child is named — no
    //    silent partial success.

    /** Destination abstraction: a File dir or an SAF document dir. */
    sealed class Dest {
        data class Path(val dir: File) : Dest()
        data class SafDest(val context: Context, val uri: Uri) : Dest()
        fun existingNames(): Set<String> = when (this) {
            is Path -> dir.list()?.toSet() ?: emptySet()
            is SafDest -> Saf.children(context, uri)?.map { it.name }?.toSet() ?: emptySet()
        }
        fun label(): String = when (this) {
            is Path -> dir.absolutePath
            is SafDest -> Saf.node(context, uri)?.name ?: "Selected folder"
        }
        /** Available bytes, or null when unknown (SAF providers do not
         *  reliably report free space — never invented). */
        fun freeBytes(): Long? = when (this) {
            is Path -> {
                var d: File? = dir
                while (d != null && !d.exists()) d = d.parentFile
                d?.let { runCatching { StatFs(it.absolutePath).availableBytes }.getOrNull() }
            }
            is SafDest -> null
        }
        /** Filesystem type where detectable (path destinations via
         *  /proc/mounts); null = unknown, no FAT32 claim is made. */
        fun fsType(): String? = when (this) {
            is Path -> runCatching {
                mountFsTypeFor(File("/proc/mounts").inputStream().use {
                        readBounded(it, 1024 * 1024).bytes.toString(Charsets.UTF_8)
                    }, canonicalPathOf(dir))
            }.getOrNull()
            is SafDest -> null
        }
        fun isFat32(): Boolean = this is Path && isFat32FsType(fsType())
        /** FAT-like naming rules apply: known FAT-family filesystem,
         *  any removable path volume, and SAF destinations (provider
         *  may be an FAT SD card — strict names fail safe). */
        fun isFatLike(): Boolean = when (this) {
            is SafDest -> true
            is Path -> isFatLikeFsType(fsType()) ||
                !canonicalPathOf(dir).startsWith(canonicalPathOf(FileEngine.internalRoot()))
        }
    }

    fun createFolder(dest: Dest, name: String): String? {
        fatNameProblem(name)?.let { return it }
        return try {
            when (dest) {
                is Dest.Path -> {
                    val target = safeChildFile(dest.dir, name)
                        ?: return "That name is not allowed here."
                    if (target.mkdir()) null else "Could not create folder. Check permission."
                }
                is Dest.SafDest -> if (Saf.createFolder(dest.context, dest.uri, name) != null) null else "The provider refused to create this folder."
            }
        } catch (e: Exception) { e.message ?: "Could not create folder." }
    }
    // MediaStore scan for a created path item happens in the caller
    // via scanCreated() because Dest.Path carries no Context.
    fun scanCreated(context: Context, dest: Dest, name: String) {
        if (dest is Dest.Path) safeChildFile(dest.dir, name)?.let {
            MediaScan.scan(context, it.absolutePath) }
    }

    fun createTextFile(dest: Dest, name: String): String? {
        fatNameProblem(name)?.let { return it }
        return try {
            when (dest) {
                is Dest.Path -> {
                    val target = safeChildFile(dest.dir, name)
                        ?: return "That name is not allowed here."
                    if (target.createNewFile()) null else "Could not create file."
                }
                is Dest.SafDest -> if (Saf.createFile(dest.context, dest.uri, "text/plain", name) != null) null else "The provider refused to create this file."
            }
        } catch (e: Exception) { e.message ?: "Could not create file." }
    }

    sealed class RenameOutcome {
        object Success : RenameOutcome()
        data class Error(val message: String) : RenameOutcome()
        /** Android needs the user's write consent first (API 30+
         *  createWriteRequest / RecoverableSecurityException). Launch
         *  [sender], then retry the same rename on RESULT_OK. */
        data class NeedsConsent(val sender: IntentSender) : RenameOutcome()
    }

    /** Shared rename for Browse/Recent/Gallery/Search/categories.
     *  MediaStore items (Recent etc.) rename via DISPLAY_NAME update —
     *  the old path sent them to DocumentsContract.renameDocument,
     *  which Android refuses for media URIs (user: "denied"). */
    fun renameOutcome(context: Context, item: FsItem, newName: String): RenameOutcome {
        fatNameProblem(newName)?.let { return RenameOutcome.Error(it) }
        if (isMediaStoreId(item.id)) return renameMediaStore(context, item, newName)
        val err = rename(context, item, newName)
        return if (err == null) RenameOutcome.Success else RenameOutcome.Error(err)
    }

    private fun renameMediaStore(context: Context, item: FsItem, newName: String): RenameOutcome {
        val uri = Uri.parse(item.id)
        // Conflict: same folder (RELATIVE_PATH) already has that name.
        runCatching {
            val rel = context.contentResolver.query(uri,
                arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null }
            if (rel != null && Build.VERSION.SDK_INT >= 29) {
                val clash = context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND " +
                        "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                        "${MediaStore.MediaColumns._ID}<>?",
                    arrayOf(rel, newName, ContentUris.parseId(uri).toString()),
                    null)?.use { it.count > 0 } == true
                if (clash) return RenameOutcome.Error(
                    "An item with this name already exists in the same folder")
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
            if (extensionChanged(item.name, newName))
                put(MediaStore.MediaColumns.MIME_TYPE, mimeForName(newName))
        }
        return try {
            val updated = context.contentResolver.update(uri, values, null, null)
            if (updated > 0) RenameOutcome.Success
            else consentOrError(context, uri,
                "Android would not rename this file. It may belong to another app — allow access when Android asks, or rename it from its folder in Browse.")
        } catch (e: RecoverableSecurityException) {
            if (Build.VERSION.SDK_INT >= 29)
                RenameOutcome.NeedsConsent(e.userAction.actionIntent.intentSender)
            else RenameOutcome.Error("Android denied renaming this file.")
        } catch (e: SecurityException) {
            consentOrError(context, uri,
                "Android denied renaming this file. Allow access when Android asks, or rename it from its folder in Browse.")
        } catch (e: Exception) {
            RenameOutcome.Error(e.message ?: "Rename failed.")
        }
    }

    private fun consentOrError(context: Context, uri: Uri, message: String): RenameOutcome {
        if (Build.VERSION.SDK_INT >= 30) {
            val pending = runCatching {
                MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
            }.getOrNull()
            if (pending != null) return RenameOutcome.NeedsConsent(pending.intentSender)
        }
        return RenameOutcome.Error(message)
    }

    fun rename(context: Context, item: FsItem, newName: String): String? {
        fatNameProblem(newName)?.let { return it }
        val result = try {
            if (item.id.startsWith("content://")) {
                val uri = Uri.parse(item.id)
                if (Saf.rename(context, uri, newName)) null
                else if (item.name.equals(newName, ignoreCase = true) && item.name != newName) {
                    // Case-only rename refused directly: go via a temp name.
                    val tempName = ".filespace-rename-" + java.util.UUID.randomUUID()
                    val tempUri = Saf.renameToUri(context, uri, tempName)
                    when {
                        tempUri == null -> "Rename was refused by the provider."
                        Saf.rename(context, tempUri, newName) -> null
                        else -> {
                            Saf.rename(context, tempUri, item.name) // roll back
                            "Rename was refused by the provider."
                        }
                    }
                } else "Rename was refused by the provider."
            } else {
                val src = File(item.id)
                val parent = src.parentFile
                    ?: return "Rename failed. The folder may be read-only without all-files access."
                val clash = parent.list()?.any {
                    it != src.name && it.equals(newName, ignoreCase = true)
                } == true
                when {
                    clash -> "An item with this name already exists here"
                    src.name.equals(newName, ignoreCase = true) && src.name != newName ->
                        if (renameCaseOnly(src, newName)) null
                        else "Rename failed. The folder may be read-only without all-files access."
                    safeChildFile(parent, newName)?.let { src.renameTo(it) } == true -> null
                    else -> "Rename failed. The folder may be read-only without all-files access."
                }
            }
        } catch (e: Exception) { e.message ?: "Rename failed." }
        if (result == null && !item.id.startsWith("content://")) {
            // Old path drops its stale MediaStore row, new path is indexed.
            val parent = File(item.id).parentFile
            if (parent != null) safeChildFile(parent, newName)?.let {
                MediaScan.scan(context, item.id, it.absolutePath) }
        }
        return result
    }

    /** Permanent delete with progress/cancel/per-item report (Batch B).
     *  Cancel stops between items and between entries inside a folder;
     *  a cancelled folder delete is reported as partial, never hidden. */
    fun delete(
        context: Context, items: List<FsItem>,
        onProgress: (OpProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        isPaused: () -> Boolean = { OpPause.paused },
        onItemStart: (FsItem) -> Unit = {},
        onItemResult: (OpItemResult) -> Unit = {},
    ): OpResult {
        var ok = 0; val failed = mutableListOf<String>()
        val results = mutableListOf<OpItemResult>()
        val started = System.currentTimeMillis()
        val totalBytes = items.sumOf { itemSizeInfo(context, it).first ?: 0L }
        var doneBytes = 0L; var itemsDone = 0
        var wasCancelled = false
        fun emit(name: String) = onProgress(OpProgress(
            "Deleting", doneBytes, totalBytes, name, itemsDone, items.size, started,
            cancelling = isCancelled()))
        for (item in items) {
            if (isCancelled()) {
                wasCancelled = true
                val r = OpItemResult(item.name, OpItemStatus.CANCELLED, "cancelled before it started")
                results.add(r); onItemResult(r); itemsDone++; continue
            }
            onItemStart(item); emit(item.name)
            val base = doneBytes
            val r = try {
                if (item.id.startsWith("content://")) {
                    if (Saf.delete(context, Uri.parse(item.id))) {
                        doneBytes += item.size ?: 0L
                        OpItemResult(item.name, OpItemStatus.SUCCEEDED)
                    } else OpItemResult(item.name, OpItemStatus.FAILED, "the provider refused to delete it")
                } else {
                    val outcome = deleteTreeCancellable(File(item.id), isCancelled,
                        { freed -> doneBytes = base + freed; emit(item.name) },
                        isPaused)
                    MediaScan.scan(context, item.id)
                    when {
                        outcome.deleted -> OpItemResult(item.name, OpItemStatus.SUCCEEDED)
                        outcome.cancelled -> {
                            wasCancelled = true
                            OpItemResult(item.name, OpItemStatus.CANCELLED,
                                "cancelled part-way — some contents may already be deleted")
                        }
                        else -> OpItemResult(item.name, OpItemStatus.FAILED,
                            "could not delete (permission or read-only)")
                    }
                }
            } catch (e: Exception) {
                OpItemResult(item.name, OpItemStatus.FAILED, e.message ?: "delete failed")
            }
            if (r.status == OpItemStatus.SUCCEEDED) ok++
            if (r.status == OpItemStatus.FAILED) failed.add("${item.name} (${r.reason})")
            results.add(r); onItemResult(r); itemsDone++; emit(item.name)
        }
        return OpResult(ok, failed, items = results, cancelled = wasCancelled)
    }

    /** Paste decision for [item] into [dest]; used by the paste UI to
     *  warn up front and re-checked inside [copyOrMove]. */
    fun pasteDecisionFor(item: FsItem, dest: Dest, move: Boolean): PasteDecision {
        var descendant = false
        var sameFolder = false
        when {
            !item.id.startsWith("content://") && dest is Dest.Path -> {
                val src = File(item.id)
                descendant = item.isFolder && isSameOrDescendantDir(src, dest.dir)
                sameFolder = isInSameFolder(src, dest.dir)
            }
            item.id.startsWith("content://") && dest is Dest.SafDest -> {
                descendant = item.isFolder &&
                    safIsSameOrDescendant(item.id, dest.uri.toString())
                sameFolder = safIsSameFolder(item.parentId, dest.uri.toString())
            }
            // Cross-namespace (path <-> SAF): ancestry cannot be proven
            // from ids; the copy itself is temp-based and verified.
        }
        return pasteDecision(item.isFolder, move, descendant, sameFolder)
    }

    /** Total bytes + largest single file for an item; total null when
     *  any size is unknown (SAF/MediaStore without sizes). */
    fun itemSizeInfo(context: Context, item: FsItem): Pair<Long?, Long> {
        if (!item.id.startsWith("content://")) {
            val f = File(item.id)
            val t = treeSizeOf(f)
            return t.totalBytes to t.largestFileBytes
        }
        if (!item.isFolder) return item.size to (item.size ?: 0L)
        var total: Long? = 0L; var largest = 0L
        val stack = ArrayDeque<Uri>(); val visited = HashSet<String>()
        stack.add(Uri.parse(item.id))
        while (stack.isNotEmpty()) {
            val uri = stack.removeLast()
            if (!visited.add(uri.toString())) continue
            val kids = Saf.children(context, uri)
            if (kids == null) { total = null; continue }
            for (kid in kids) {
                if (kid.isFolder) stack.add(kid.uri)
                else {
                    val s = kid.size
                    if (s == null) total = null else {
                        total = total?.plus(s)
                        if (s > largest) largest = s
                    }
                }
            }
        }
        return total to largest
    }

    private fun sameFileStore(a: File, b: File): Boolean = runCatching {
        val sa = java.nio.file.Files.getFileStore(a.toPath())
        val sb = java.nio.file.Files.getFileStore(b.toPath())
        sa.name() == sb.name()
    }.getOrDefault(false)

    /**
     * Copy (or move) items into [dest]. Conflict policy is resolved by
     * the caller per item via [conflict]; the callback may be invoked
     * on a background thread. Move safety: the source is deleted only
     * after the destination copy is complete and size-verified (or
     * renamed within the same filesystem).
     */
    fun copyOrMove(
        context: Context,
        items: List<FsItem>,
        dest: Dest,
        move: Boolean,
        conflict: (FsItem, String) -> ConflictAction,
        onProgress: (OpProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onItemStart: (FsItem) -> Unit = {},
        onItemResult: (OpItemResult) -> Unit = {},
        isPaused: () -> Boolean = { OpPause.paused },
    ): OpResult {
        var ok = 0; var skipped = 0
        val failed = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val results = mutableListOf<OpItemResult>()
        var wasCancelled = false
        val title = if (move) "Moving" else "Copying"
        val started = System.currentTimeMillis()
        fun record(r: OpItemResult) { results.add(r); onItemResult(r) }

        data class Prepared(
            val item: FsItem, val totalBytes: Long?, val largest: Long,
            val decision: PasteDecision, val renameMove: Boolean,
        )
        val prepared = items.map { item ->
            val (total, largest) = itemSizeInfo(context, item)
            val renameMove = move && !item.id.startsWith("content://") &&
                dest is Dest.Path && sameFileStore(File(item.id), dest.dir)
            Prepared(item, total, largest, pasteDecisionFor(item, dest, move), renameMove)
        }

        // Free-space pre-check over everything that will copy data.
        // Replace is charged the full new size (old + new coexist
        // until the swap); same-filesystem rename moves copy nothing.
        val copying = prepared.filter {
            it.decision == PasteDecision.PROCEED ||
                it.decision == PasteDecision.COPY_SAME_FOLDER_KEEP_BOTH
        }.filter { !it.renameMove }
        val required: Long? = if (copying.any { it.totalBytes == null }) null
            else copying.sumOf { it.totalBytes ?: 0L }
        when (val space = freeSpaceDecision(required, dest.freeBytes())) {
            is SpaceDecision.Insufficient -> {
                val reason = "Not enough free space: need ${formatSize(space.requiredBytes)}, " +
                    "only ${formatSize(space.availableBytes)} free — nothing was " +
                    if (move) "moved" else "copied"
                items.forEach { record(OpItemResult(it.name, OpItemStatus.FAILED, reason)) }
                return OpResult(0, listOf(reason), items = results)
            }
            SpaceDecision.Unknown -> if (copying.isNotEmpty()) notes.add(
                if (dest is Dest.SafDest)
                    "Free space on the destination could not be checked"
                else "Source size unknown — free-space check skipped")
            SpaceDecision.Ok -> Unit
        }
        if (dest is Dest.SafDest && copying.isNotEmpty()) notes.add(
            "Modified dates cannot be set through the Android folder picker — " +
            "copied items get today's date on this destination")
        val totalProgress = prepared.sumOf { it.totalBytes ?: 0L }
        var doneBytes = 0L; var itemsDone = 0
        fun emit(name: String) = onProgress(OpProgress(
            title, doneBytes, totalProgress, name, itemsDone, prepared.size, started,
            cancelling = isCancelled()))

        for (p in prepared) {
            val item = p.item
            try {
                if (isCancelled()) {
                    wasCancelled = true
                    record(OpItemResult(item.name, OpItemStatus.CANCELLED,
                        "cancelled before it started"))
                    itemsDone++; continue
                }
                onItemStart(item); emit(item.name)
                when (p.decision) {
                    PasteDecision.BLOCK_INTO_ITSELF -> {
                        val reason = "a folder cannot be " +
                            (if (move) "moved" else "copied") + " into itself"
                        failed.add("${item.name} ($reason)")
                        record(OpItemResult(item.name, OpItemStatus.FAILED, reason))
                        itemsDone++; continue
                    }
                    PasteDecision.MOVE_SAME_FOLDER_NOOP -> {
                        skipped++
                        record(OpItemResult(item.name, OpItemStatus.SKIPPED,
                            "already in this folder"))
                        itemsDone++; continue
                    }
                    else -> Unit
                }
                // Item names from SAF/MediaStore providers are
                // untrusted: sanitise once, use everywhere below.
                val safeName = safeChildName(item.name)
                if (dest.isFatLike()) {
                    val nameProblem = fatNameProblem(safeName)
                    if (nameProblem != null) {
                        failed.add("${item.name} ($nameProblem)")
                        record(OpItemResult(item.name, OpItemStatus.FAILED, nameProblem))
                        itemsDone++; continue
                    }
                }
                if (dest.isFat32() && exceedsFat32Limit(p.largest)) {
                    val reason = fat32Problem(p.largest, dest.fsType())
                        ?: "larger than the 4 GB FAT32 limit of the destination"
                    failed.add("${item.name} ($reason)")
                    record(OpItemResult(item.name, OpItemStatus.FAILED, reason))
                    itemsDone++; continue
                }

                val existing = dest.existingNames()
                var targetName = safeName
                var replace = false
                val clashName = existing.firstOrNull { it == targetName }
                    ?: if (dest.isFatLike()) existing.firstOrNull {
                        it.equals(targetName, ignoreCase = true) } else null
                if (p.decision == PasteDecision.COPY_SAME_FOLDER_KEEP_BOTH) {
                    targetName = keepBothName(targetName, existing)
                } else if (clashName != null) {
                    when (conflict(item, clashName)) {
                        ConflictAction.SKIP -> {
                            skipped++
                            record(OpItemResult(item.name, OpItemStatus.SKIPPED,
                                "skipped — \"$clashName\" already exists"))
                            itemsDone++; continue
                        }
                        ConflictAction.KEEP_BOTH ->
                            targetName = keepBothName(targetName, existing)
                        ConflictAction.REPLACE -> { replace = true; targetName = clashName }
                    }
                }

                val baseBytes = doneBytes
                val (outcome, movedViaRename) = copyOne(
                    context, item, dest, targetName, replace, move && p.renameMove,
                    onBytes = { n -> doneBytes = baseBytes + n; emit(item.name) },
                    isCancelled = isCancelled, isPaused = isPaused,
                )
                outcome.leftoverNote?.let { notes.add("${item.name}: $it") }
                if (!outcome.ok) {
                    val cancelledItem = isCancelled() ||
                        outcome.error?.startsWith("Cancelled") == true
                    if (cancelledItem) wasCancelled = true
                    val childDetail = when {
                        outcome.failedChildren.isEmpty() -> ""
                        outcome.failedChildren.size <= 5 ->
                            ": " + outcome.failedChildren.joinToString(", ")
                        else -> ": " + outcome.failedChildren.take(5).joinToString(", ") +
                            " and ${outcome.failedChildren.size - 5} more"
                    }
                    val reason = (outcome.error ?: "copy failed") + childDetail
                    if (!cancelledItem) failed.add("${item.name} ($reason)")
                    record(OpItemResult(item.name,
                        if (cancelledItem) OpItemStatus.CANCELLED else OpItemStatus.FAILED,
                        reason))
                    itemsDone++; emit(item.name); continue
                }
                doneBytes = baseBytes + outcome.bytes
                itemsDone++; emit(item.name)
                // MediaStore: index the new destination (path dests).
                if (dest is Dest.Path) {
                    safeChildFile(dest.dir, targetName)?.let {
                        MediaScan.scan(context, it.absolutePath) }
                }
                if (move && !movedViaRename) {
                    // Cross-volume / cross-provider move: verify the
                    // destination (exists + exact size) BEFORE the
                    // source is deleted. Mismatch keeps the source.
                    val verifyError = verifyDestination(context, dest, targetName, p.totalBytes)
                    if (verifyError != null) {
                        failed.add("${item.name} ($verifyError)")
                        record(OpItemResult(item.name, OpItemStatus.FAILED, verifyError))
                        continue
                    }
                    val del = delete(context, listOf(item))
                    if (del.succeeded == 0) {
                        val reason = "copied to the destination, but the source could not be deleted"
                        failed.add("${item.name} ($reason)")
                        record(OpItemResult(item.name, OpItemStatus.FAILED, reason))
                    } else {
                        ok++
                        if (!item.id.startsWith("content://")) MediaScan.scan(context, item.id)
                        record(OpItemResult(item.name, OpItemStatus.SUCCEEDED))
                    }
                } else {
                    ok++
                    if (move && !item.id.startsWith("content://")) MediaScan.scan(context, item.id)
                    record(OpItemResult(item.name, OpItemStatus.SUCCEEDED))
                }
            } catch (e: Exception) {
                val reason = e.message ?: "failed"
                failed.add("${item.name} ($reason)")
                record(OpItemResult(item.name, OpItemStatus.FAILED, reason))
                itemsDone++
            }
        }
        return OpResult(ok, failed, skipped, notes, results, wasCancelled)
    }

    /** Destination verification for copy-then-delete moves. */
    private fun verifyDestination(
        context: Context, dest: Dest, targetName: String, expectedBytes: Long?,
    ): String? = when (dest) {
        is Dest.Path -> {
            val f = safeChildFile(dest.dir, targetName)
            moveVerifyError(expectedBytes,
                if (f != null && f.exists()) treeSizeOf(f).totalBytes else null,
                f?.exists() == true)
        }
        is Dest.SafDest -> {
            val node = Saf.children(context, dest.uri)?.firstOrNull { it.name == targetName }
            if (node == null) moveVerifyError(expectedBytes, null, false)
            else if (node.isFolder) null // tree copy already verified per child
            else moveVerifyError(expectedBytes, node.size, true)
        }
    }

    /** Returns the outcome and whether a same-filesystem rename already
     *  moved the source (so the caller must not delete it). */
    private fun copyOne(
        context: Context, item: FsItem, dest: Dest, targetName: String,
        replace: Boolean, renameMove: Boolean,
        onBytes: (Long) -> Unit, isCancelled: () -> Boolean,
        isPaused: () -> Boolean = { OpPause.paused },
    ): Pair<CopyOutcome, Boolean> {
        val srcIsContent = item.id.startsWith("content://")
        if (renameMove && dest is Dest.Path && !srcIsContent) {
            movePathViaRename(File(item.id), dest.dir, targetName, replace)
                ?.let { return it to it.ok }
            // Rename route unavailable: fall through to verified copy.
        }
        val outcome = when {
            !srcIsContent && dest is Dest.Path -> {
                val src = File(item.id)
                if (item.isFolder) copyTreeViaTemp(
                    src, dest.dir, targetName, replace,
                    fatLikeDest = dest.isFatLike(),
                    maxFileBytes = if (dest.isFat32()) FAT32_MAX_FILE_BYTES else null,
                    onBytes = onBytes, isCancelled = isCancelled, isPaused = isPaused)
                else copyStreamViaTemp(
                    openInput = { runCatching { src.inputStream() }.getOrNull() },
                    destDir = dest.dir, targetName = targetName,
                    expectedBytes = runCatching { src.length() }.getOrNull(),
                    replace = replace, onBytes = onBytes, isCancelled = isCancelled,
                    isPaused = isPaused,
                    sourceModifiedAt = runCatching { src.lastModified() }.getOrNull())
            }
            !srcIsContent && dest is Dest.SafDest -> {
                val src = File(item.id)
                if (item.isFolder) safCopyFolder(
                    context, dest, targetName, replace, onBytes, isCancelled,
                    fill = { tempUri, failed, progress ->
                        fillSafTempFromPath(context, src, tempUri, failed, progress, isCancelled)
                    })
                else safCopyStream(
                    context, dest, targetName, replace,
                    openInput = { runCatching { src.inputStream() }.getOrNull() },
                    expectedBytes = runCatching { src.length() }.getOrNull(),
                    onBytes = onBytes, isCancelled = isCancelled, isPaused = isPaused)
            }
            srcIsContent && dest is Dest.Path -> {
                if (item.isFolder) pathCopySafFolder(
                    context, item, dest, targetName, replace, onBytes, isCancelled)
                else copyStreamViaTemp(
                    openInput = { runCatching { openInput(context, item) }.getOrNull() },
                    destDir = dest.dir, targetName = targetName,
                    expectedBytes = item.size,
                    replace = replace, onBytes = onBytes, isCancelled = isCancelled,
                    isPaused = isPaused,
                    sourceModifiedAt = item.modifiedAt)
            }
            else -> { // SAF source -> SAF destination
                dest as Dest.SafDest
                if (item.isFolder) safCopyFolder(
                    context, dest, targetName, replace, onBytes, isCancelled,
                    fill = { tempUri, failed, progress ->
                        fillSafTempFromSaf(context, Uri.parse(item.id), tempUri,
                            failed, progress, isCancelled)
                    })
                else safCopyStream(
                    context, dest, targetName, replace,
                    openInput = { runCatching { openInput(context, item) }.getOrNull() },
                    expectedBytes = item.size,
                    onBytes = onBytes, isCancelled = isCancelled, isPaused = isPaused)
            }
        }
        return outcome to false
    }

    // ----- SAF destination writes: temp document, verify, rename -----

    private fun safTempName(): String =
        TEMP_PREFIX + java.util.UUID.randomUUID().toString() + ".tmp"

    private fun safCopyStream(
        context: Context, dest: Dest.SafDest, targetName: String, replace: Boolean,
        openInput: () -> java.io.InputStream?, expectedBytes: Long?,
        onBytes: (Long) -> Unit, isCancelled: () -> Boolean,
        isPaused: () -> Boolean = { OpPause.paused },
    ): CopyOutcome {
        val tempName = safTempName()
        val tempUri = Saf.createFile(context, dest.uri, "application/octet-stream", tempName)
            ?: return CopyOutcome(0, "The provider refused to create a file here")
        var copied = 0L
        try {
            val input = openInput() ?: run {
                Saf.delete(context, tempUri)
                return CopyOutcome(0, "Could not open the source file")
            }
            val output = context.contentResolver.openOutputStream(tempUri) ?: run {
                Saf.delete(context, tempUri)
                return CopyOutcome(0, "The provider refused to write here")
            }
            input.use { ins ->
                output.use { outs ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        while (isPaused() && !isCancelled() &&
                            !OpPause.cancelRequested) Thread.sleep(100)
                        if (isCancelled() || OpPause.cancelRequested)
                            throw CopyCancelledException()
                        val n = ins.read(buf); if (n < 0) break
                        outs.write(buf, 0, n); copied += n; onBytes(copied)
                    }
                    outs.flush()
                }
            }
            val nodeSize = Saf.node(context, tempUri)?.size
            if ((expectedBytes != null && copied != expectedBytes) ||
                (nodeSize != null && nodeSize != copied)) {
                Saf.delete(context, tempUri)
                return CopyOutcome(copied,
                    "Copy incomplete — destination left unchanged")
            }
        } catch (e: CopyCancelledException) {
            Saf.delete(context, tempUri)
            return CopyOutcome(copied, "Cancelled — partial copy removed")
        } catch (e: Exception) {
            Saf.delete(context, tempUri)
            return CopyOutcome(copied, e.message ?: "Copy failed")
        }
        return safRenameTempIntoPlace(context, dest, tempUri, tempName,
            targetName, replace, copied, isFolder = false)
    }

    /**
     * Renames a completed SAF temp document/folder to [targetName].
     * Replace ordering: the old destination is deleted only now that
     * the new copy is complete and verified. If the provider refuses
     * the rename, a file falls back to copy-to-final-name (partial
     * final cleaned on failure); a folder's completed temp copy is
     * kept and named — the only complete copy is never deleted.
     */
    private fun safRenameTempIntoPlace(
        context: Context, dest: Dest.SafDest, tempUri: Uri, tempName: String,
        targetName: String, replace: Boolean, bytes: Long, isFolder: Boolean,
    ): CopyOutcome {
        val existing = Saf.children(context, dest.uri)
            ?.firstOrNull { it.name == targetName }
        if (existing != null && !replace) {
            Saf.delete(context, tempUri)
            return CopyOutcome(bytes, "\"$targetName\" already exists")
        }
        var oldDeleted = false
        if (existing != null) {
            if (!Saf.delete(context, existing.uri)) {
                Saf.delete(context, tempUri)
                return CopyOutcome(bytes,
                    "Could not remove the old \"$targetName\" — nothing was changed")
            }
            oldDeleted = true
        }
        if (Saf.rename(context, tempUri, targetName)) return CopyOutcome(bytes)
        // Provider does not support rename (or refused it).
        if (!isFolder) {
            val fallback = safCopyDocToFinalName(context, dest, tempUri, targetName, bytes)
            if (fallback.ok) {
                Saf.delete(context, tempUri)
                return CopyOutcome(bytes,
                    leftoverNote = "provider does not support rename; copied into place instead")
            }
        }
        return CopyOutcome(bytes,
            error = if (oldDeleted)
                "The provider refused to rename the completed copy into place"
            else "The provider refused to rename the completed copy into place — original kept",
            leftoverNote = "Completed copy kept as \"$tempName\" in the destination folder — rename it to \"$targetName\"")
    }

    /** Fallback for providers without rename: stream the temp document
     *  to a new final-name document; a partial final is deleted. */
    private fun safCopyDocToFinalName(
        context: Context, dest: Dest.SafDest, tempUri: Uri,
        targetName: String, expectedBytes: Long,
    ): CopyOutcome {
        val finalUri = Saf.createFile(context, dest.uri,
            mimeForName(targetName), targetName)
            ?: return CopyOutcome(0, "provider refused")
        var copied = 0L
        return try {
            val input = context.contentResolver.openInputStream(tempUri)
                ?: throw IllegalStateException("temp unreadable")
            val output = context.contentResolver.openOutputStream(finalUri)
                ?: throw IllegalStateException("final unwritable")
            input.use { ins ->
                output.use { outs ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf); if (n < 0) break
                        outs.write(buf, 0, n); copied += n
                    }
                    outs.flush()
                }
            }
            if (copied != expectedBytes) {
                Saf.delete(context, finalUri)
                CopyOutcome(copied, "incomplete")
            } else CopyOutcome(copied)
        } catch (e: Exception) {
            Saf.delete(context, finalUri)
            CopyOutcome(copied, e.message ?: "failed")
        }
    }

    /** Folder copy into an SAF destination via a temp folder. Any
     *  child failure deletes the temp tree and names the child. */
    private fun safCopyFolder(
        context: Context, dest: Dest.SafDest, targetName: String, replace: Boolean,
        onBytes: (Long) -> Unit, isCancelled: () -> Boolean,
        fill: (tempUri: Uri, failed: MutableList<String>, progress: (Long) -> Unit) -> Long,
    ): CopyOutcome {
        val tempName = TEMP_PREFIX + java.util.UUID.randomUUID().toString()
        val tempUri = Saf.createFolder(context, dest.uri, tempName)
            ?: return CopyOutcome(0, "The provider refused to create a folder here")
        val failed = mutableListOf<String>()
        var total = 0L
        try {
            total = fill(tempUri, failed) { n -> onBytes(n) }
        } catch (e: Exception) {
            failed.add(e.message ?: "copy failed")
        }
        if (failed.isNotEmpty()) {
            Saf.delete(context, tempUri)
            return CopyOutcome(total,
                error = if (failed.contains("cancelled"))
                    "Cancelled — partial copy removed"
                else "Some items inside could not be copied — destination left unchanged",
                failedChildren = failed.filter { it != "cancelled" })
        }
        return safRenameTempIntoPlace(context, dest, tempUri, tempName,
            targetName, replace, total, isFolder = true)
    }

    private fun fillSafTempFromPath(
        context: Context, srcDir: File, tempUri: Uri,
        failed: MutableList<String>, progress: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Long {
        var total = 0L
        val visited = HashSet<String>()
        fun walk(src: File, dstUri: Uri, rel: String) {
            if (!visited.add(canonicalPathOf(src))) {
                failed.add((rel.ifEmpty { src.name }) + " (folder loop)"); return
            }
            val kids = runCatching { src.listFiles() }.getOrNull()
            if (kids == null) { failed.add(rel.ifEmpty { src.name }); return }
            val dst = Dest.SafDest(context, dstUri)
            for (kid in kids) {
                if (isCancelled()) { failed.add("cancelled"); return }
                val kidRel = if (rel.isEmpty()) kid.name else "$rel/${kid.name}"
                val nameProblem = fatNameProblem(kid.name)
                if (nameProblem != null) { failed.add("$kidRel ($nameProblem)"); continue }
                if (kid.isDirectory) {
                    val sub = Saf.createFolder(context, dstUri, kid.name)
                    if (sub == null) { failed.add(kidRel); continue }
                    walk(kid, sub, kidRel)
                } else {
                    val base = total
                    val outcome = safCopyStream(context, dst, kid.name, replace = false,
                        openInput = { runCatching { kid.inputStream() }.getOrNull() },
                        expectedBytes = runCatching { kid.length() }.getOrNull(),
                        onBytes = { n -> progress(base + n) },
                        isCancelled = isCancelled)
                    if (outcome.ok) total += outcome.bytes
                    else failed.add("$kidRel (${outcome.error ?: "copy failed"})")
                }
            }
        }
        walk(srcDir, tempUri, "")
        return total
    }

    private fun fillSafTempFromSaf(
        context: Context, srcUri: Uri, tempUri: Uri,
        failed: MutableList<String>, progress: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Long {
        var total = 0L
        val visited = HashSet<String>()
        fun walk(src: Uri, dstUri: Uri, rel: String) {
            if (!visited.add(src.toString())) {
                failed.add((rel.ifEmpty { "folder" }) + " (folder loop)"); return
            }
            val kids = Saf.children(context, src)
            if (kids == null) { failed.add(rel.ifEmpty { "folder" }); return }
            val dst = Dest.SafDest(context, dstUri)
            val used = mutableSetOf<String>()
            for (kid in kids) {
                if (isCancelled()) { failed.add("cancelled"); return }
                val kidRel = if (rel.isEmpty()) kid.name else "$rel/${kid.name}"
                val kidName = dedupeSafeName(kid.name, used)
                if (kid.isFolder) {
                    val sub = Saf.createFolder(context, dstUri, kidName)
                    if (sub == null) { failed.add(kidRel); continue }
                    walk(kid.uri, sub, kidRel)
                } else {
                    val base = total
                    val outcome = safCopyStream(context, dst, kidName, replace = false,
                        openInput = {
                            runCatching {
                                context.contentResolver.openInputStream(kid.uri)
                            }.getOrNull()
                        },
                        expectedBytes = kid.size,
                        onBytes = { n -> progress(base + n) },
                        isCancelled = isCancelled)
                    if (outcome.ok) total += outcome.bytes
                    else failed.add("$kidRel (${outcome.error ?: "copy failed"})")
                }
            }
        }
        walk(srcUri, tempUri, "")
        return total
    }

    /** SAF folder -> path destination via a temp folder + swap. */
    private fun pathCopySafFolder(
        context: Context, item: FsItem, dest: Dest.Path, targetName: String,
        replace: Boolean, onBytes: (Long) -> Unit, isCancelled: () -> Boolean,
    ): CopyOutcome {
        if (!dest.dir.isDirectory) return CopyOutcome(0, "Destination folder is not available")
        val target = safeChildFile(dest.dir, targetName)
            ?: return CopyOutcome(0, "Refused unsafe destination name")
        if (target.exists() && !replace) return CopyOutcome(0, "\"$targetName\" already exists")
        val tempRoot = newTempFileIn(dest.dir)
        if (!tempRoot.mkdirs()) return CopyOutcome(0, "Could not create a temporary folder")
        val failed = mutableListOf<String>()
        var total = 0L
        val visited = HashSet<String>()
        fun walk(srcUri: Uri, dstDir: File, rel: String) {
            if (!visited.add(srcUri.toString())) {
                failed.add((rel.ifEmpty { item.name }) + " (folder loop)"); return
            }
            val kids = Saf.children(context, srcUri)
            if (kids == null) { failed.add(rel.ifEmpty { item.name }); return }
            val used = mutableSetOf<String>()
            for (kid in kids) {
                if (isCancelled()) { failed.add("cancelled"); return }
                val kidRel = if (rel.isEmpty()) kid.name else "$rel/${kid.name}"
                // Provider names are untrusted: sanitise + dedupe.
                val kidName = dedupeSafeName(kid.name, used)
                if (kid.isFolder) {
                    val sub = safeChildFile(dstDir, kidName)
                    if (sub == null || (!sub.mkdirs() && !sub.isDirectory)) {
                        failed.add(kidRel); continue
                    }
                    walk(kid.uri, sub, kidRel)
                } else {
                    if (dest.isFat32() && kid.size != null &&
                        exceedsFat32Limit(kid.size)) {
                        failed.add("$kidRel (larger than the 4 GB FAT32 limit)"); continue
                    }
                    val base = total
                    val outcome = copyStreamViaTemp(
                        openInput = {
                            runCatching {
                                context.contentResolver.openInputStream(kid.uri)
                            }.getOrNull()
                        },
                        destDir = dstDir, targetName = kidName,
                        expectedBytes = kid.size, replace = false,
                        onBytes = { n -> onBytes(base + n) },
                        isCancelled = isCancelled,
                        sourceModifiedAt = kid.modifiedAt)
                    if (outcome.ok) total += outcome.bytes
                    else failed.add("$kidRel (${outcome.error ?: "copy failed"})")
                }
            }
        }
        walk(Uri.parse(item.id), tempRoot, "")
        if (failed.isNotEmpty()) {
            deleteTreeQuietly(tempRoot)
            return CopyOutcome(total,
                error = if (failed.contains("cancelled"))
                    "Cancelled — partial copy removed"
                else "Some items inside could not be copied — destination left unchanged",
                failedChildren = failed.filter { it != "cancelled" })
        }
        return swapTempIntoPlace(tempRoot, target, replace, total)
    }

    // ---------- Search (bounded walk, direct path + SAF names) ----------

    fun searchLocal(
        roots: List<File>,
        filter: SearchFilter,
        showHidden: Boolean,
        maxResults: Int = 500,
        maxVisited: Int = 60_000,
        isCancelled: () -> Boolean = { false },
    ): Pair<List<FsItem>, Boolean> {
        val out = mutableListOf<FsItem>()
        var visited = 0
        var truncated = false
        val queue = ArrayDeque<File>()
        roots.forEach { if (it.exists()) queue.add(it) }
        while (queue.isNotEmpty()) {
            if (isCancelled()) break
            if (out.size >= maxResults || visited >= maxVisited) { truncated = true; break }
            val dir = queue.removeFirst()
            val kids = try { dir.listFiles() } catch (_: Exception) { null } ?: continue
            for (k in kids) {
                if (visited % 256 == 0 && isCancelled()) break
                visited++
                if (!showHidden && k.name.startsWith(".")) continue
                val item = FsItem(
                    id = k.absolutePath, name = k.name, isFolder = k.isDirectory,
                    size = if (k.isDirectory) null else runCatching { k.length() }.getOrNull(),
                    modifiedAt = runCatching { k.lastModified() }.getOrNull(),
                    mimeType = if (k.isDirectory) null else mimeForName(k.name),
                    placeId = "internal", parentId = dir.absolutePath,
                    isHidden = k.name.startsWith("."),
                )
                if (filter.matches(item)) out.add(item)
                if (k.isDirectory && !k.name.startsWith("Android")) queue.add(k)
            }
        }
        return out to truncated
    }

    fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) { null }
    }

    fun cacheSize(context: Context): Long {
        fun size(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { size(it) } ?: 0 else f.length()
        return size(context.cacheDir) + (context.externalCacheDir?.let { size(it) } ?: 0)
    }

    fun clearCache(context: Context): Long {
        val before = cacheSize(context)
        fun wipe(f: File) { if (f.isDirectory) f.listFiles()?.forEach { wipe(it) }; f.delete() }
        context.cacheDir.listFiles()?.forEach { wipe(it) }
        context.externalCacheDir?.listFiles()?.forEach { wipe(it) }
        return (before - cacheSize(context)).coerceAtLeast(0)
    }
}
