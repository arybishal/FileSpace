package com.arybishal.filespace

import android.content.ContentUris
import android.content.Context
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

data class VolumeInfo(val label: String, val path: String, val total: Long, val free: Long, val removable: Boolean) {
    val used: Long get() = (total - free).coerceAtLeast(0)
}

data class OpResult(val succeeded: Int, val failed: List<String>, val skipped: Int = 0)

object FileEngine {

    fun internalRoot(): File = Environment.getExternalStorageDirectory()

    fun isAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    fun volumes(context: Context): List<VolumeInfo> {
        val out = mutableListOf<VolumeInfo>()
        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            for (v in sm.storageVolumes) {
                val dir: File? = if (Build.VERSION.SDK_INT >= 30) v.directory else null
                val path = dir?.absolutePath ?: continue
                val stat = runCatching { StatFs(path) }.getOrNull() ?: continue
                val total = stat.totalBytes; val free = stat.availableBytes
                val label = v.getDescription(context) ?: if (v.isPrimary) "Internal storage" else "Removable storage"
                out.add(VolumeInfo(label, path, total, free, v.isRemovable))
            }
        } catch (_: Exception) { }
        if (out.isEmpty()) {
            val root = internalRoot()
            runCatching {
                val stat = StatFs(root.absolutePath)
                out.add(VolumeInfo("Internal storage", root.absolutePath, stat.totalBytes, stat.availableBytes, false))
            }
        }
        return out
    }

    fun places(context: Context, safPlaces: List<Pair<String, String>>): List<Place> {
        val out = mutableListOf<Place>()
        val vols = volumes(context)
        vols.forEachIndexed { i, v ->
            out.add(Place(
                id = if (i == 0 && !v.removable) "internal" else "volume:${v.path}",
                label = v.label,
                kind = if (i == 0 && !v.removable) PlaceKind.INTERNAL else PlaceKind.VOLUME,
                rootRef = v.path, removable = v.removable,
                available = File(v.path).exists(),
            ))
        }
        safPlaces.forEach { (uri, label) ->
            out.add(Place("saf:$uri", label, PlaceKind.SAF, uri,
                available = Saf.exists(context, Uri.parse(uri))))
        }
        return out
    }

    // ---------- Listing ----------

    fun listPath(placeId: String, path: String): ListResult {
        val dir = File(path)
        if (!dir.exists()) return ListResult.Error("This folder no longer exists.")
        if (!dir.isDirectory) return ListResult.Error("This is not a folder.")
        val children = try { dir.listFiles() } catch (e: SecurityException) { null }
            ?: return ListResult.PermissionDenied(
                if (isAndroidRestricted(path))
                    "Android protects other apps' folders inside Android/data and Android/obb. " +
                    "Even all-files access cannot open them. Add one app's folder with the system " +
                    "picker instead — FileSpace will save it as a place."
                else
                    "Android is blocking direct access to this folder. Grant all-files access in Settings, or add the folder with the system picker.")
        val items = children.map { f ->
            FsItem(
                id = f.absolutePath, name = f.name, isFolder = f.isDirectory,
                size = if (f.isDirectory) null else runCatching { f.length() }.getOrNull(),
                modifiedAt = runCatching { f.lastModified() }.getOrNull()?.takeIf { it > 0 },
                mimeType = if (f.isDirectory) null else mimeForName(f.name),
                placeId = placeId, parentId = path,
                isHidden = f.name.startsWith("."), canWrite = f.canWrite(),
                childCount = if (f.isDirectory && !isAndroidRestricted(f.absolutePath)) runCatching { f.list()?.size }.getOrNull() else null,
            )
        }
        return ListResult.Ok(items)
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

    fun categoryItems(context: Context, key: String, limit: Int = 500): List<FsItem> {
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

    fun categoryCount(context: Context, key: String): Int? {
        // Real count or null (omitted in UI) — never invented.
        return try {
            val uri = when (key) {
                "images" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                "videos" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else -> return null
            }
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count }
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
    fun recentFiles(context: Context, limit: Int = 50): List<FsItem> {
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

    fun folderSize(path: String, maxDepth: Int = 12): Pair<Long, Int> {
        var total = 0L; var count = 0
        fun walk(f: File, depth: Int) {
            if (depth > maxDepth || count > 200_000) return
            val kids = try { f.listFiles() } catch (_: Exception) { null } ?: return
            for (k in kids) {
                count++
                if (k.isDirectory) walk(k, depth + 1) else total += runCatching { k.length() }.getOrDefault(0)
            }
        }
        walk(File(path), 0)
        return total to count
    }

    fun sha256(context: Context, item: FsItem, onProgress: (Long) -> Unit): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            openInput(context, item)?.use { input ->
                val buf = ByteArray(64 * 1024); var done = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    digest.update(buf, 0, n); done += n; onProgress(done)
                }
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) { null }
    }

    // ---------- Operations (direct path + SAF destination) ----------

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
    }

    fun createFolder(dest: Dest, name: String): String? = try {
        when (dest) {
            is Dest.Path -> if (File(dest.dir, name).mkdir()) null else "Could not create folder. Check permission."
            is Dest.SafDest -> if (Saf.createFolder(dest.context, dest.uri, name) != null) null else "The provider refused to create this folder."
        }
    } catch (e: Exception) { e.message ?: "Could not create folder." }

    fun createTextFile(dest: Dest, name: String): String? = try {
        when (dest) {
            is Dest.Path -> if (File(dest.dir, name).createNewFile()) null else "Could not create file."
            is Dest.SafDest -> if (Saf.createFile(dest.context, dest.uri, "text/plain", name) != null) null else "The provider refused to create this file."
        }
    } catch (e: Exception) { e.message ?: "Could not create file." }

    fun rename(context: Context, item: FsItem, newName: String): String? = try {
        if (item.id.startsWith("content://")) {
            if (Saf.rename(context, Uri.parse(item.id), newName)) null
            else "Rename was refused by the provider."
        } else {
            val src = File(item.id)
            if (src.renameTo(File(src.parentFile, newName))) null
            else "Rename failed. The folder may be read-only without all-files access."
        }
    } catch (e: Exception) { e.message ?: "Rename failed." }

    fun delete(context: Context, items: List<FsItem>): OpResult {
        var ok = 0; val failed = mutableListOf<String>()
        for (item in items) {
            val done = try {
                if (item.id.startsWith("content://")) {
                    Saf.delete(context, Uri.parse(item.id))
                } else deleteRecursively(File(item.id))
            } catch (_: Exception) { false }
            if (done) ok++ else failed.add(item.name)
        }
        return OpResult(ok, failed)
    }

    private fun deleteRecursively(f: File): Boolean {
        if (f.isDirectory) {
            f.listFiles()?.forEach { deleteRecursively(it) }
        }
        return f.delete()
    }

    /**
     * Copy (or move) items into [dest]. Conflict policy is resolved by the
     * caller per item via [conflict] callback returning the action; the
     * callback may be invoked on a background thread.
     * Move safety: source deleted only after destination copy verified by size.
     */
    fun copyOrMove(
        context: Context,
        items: List<FsItem>,
        dest: Dest,
        move: Boolean,
        conflict: (FsItem, String) -> ConflictAction,
        onProgress: (doneBytes: Long, totalBytes: Long, currentName: String) -> Unit,
    ): OpResult {
        var ok = 0; var skipped = 0; val failed = mutableListOf<String>()
        val total = items.sumOf { it.size ?: 0 }
        var doneBytes = 0L
        for (item in items) {
            try {
                val existing = dest.existingNames()
                var targetName = item.name
                if (targetName in existing) {
                    when (conflict(item, targetName)) {
                        ConflictAction.SKIP -> { skipped++; continue }
                        ConflictAction.KEEP_BOTH -> targetName = keepBothName(targetName, existing)
                        ConflictAction.REPLACE -> deleteExisting(context, dest, targetName)
                    }
                }
                val copiedBytes = copyOne(context, item, dest, targetName) { n ->
                    onProgress(doneBytes + n, total, item.name)
                }
                if (copiedBytes == null) { failed.add(item.name); continue }
                doneBytes += copiedBytes
                onProgress(doneBytes, total, item.name)
                if (move) {
                    val del = delete(context, listOf(item))
                    if (del.succeeded == 0) failed.add("${item.name} (copied, but source could not be deleted)")
                    else ok++
                } else ok++
            } catch (e: Exception) {
                failed.add(item.name)
            }
        }
        return OpResult(ok, failed, skipped)
    }

    private fun deleteExisting(context: Context, dest: Dest, name: String) {
        when (dest) {
            is Dest.Path -> deleteRecursively(File(dest.dir, name))
            is Dest.SafDest -> Saf.children(dest.context, dest.uri)?.firstOrNull { it.name == name }?.let { Saf.delete(dest.context, it.uri) }
        }
    }

    /** Returns bytes copied, or null on failure. Folders copied recursively (direct-path sources). */
    private fun copyOne(
        context: Context, item: FsItem, dest: Dest, targetName: String,
        onBytes: (Long) -> Unit,
    ): Long? {
        if (item.isFolder) {
            if (item.id.startsWith("content://")) {
                // SAF folder copy: create dest folder, copy children one level via listing.
                val subDest: Dest = when (dest) {
                    is Dest.Path -> { val d = File(dest.dir, targetName); d.mkdirs(); Dest.Path(d) }
                    is Dest.SafDest -> Dest.SafDest(dest.context, Saf.createFolder(dest.context, dest.uri, targetName) ?: return null)
                }
                val kids = (listSaf(context, item.placeId, Uri.parse(item.id)) as? ListResult.Ok)?.items ?: return null
                var sum = 0L
                for (kid in kids) {
                    val n = copyOne(context, kid, subDest, kid.name, onBytes) ?: return null
                    sum += n
                }
                return sum
            }
            val srcDir = File(item.id)
            val subDest: Dest = when (dest) {
                is Dest.Path -> { val d = File(dest.dir, targetName); d.mkdirs(); Dest.Path(d) }
                is Dest.SafDest -> Dest.SafDest(dest.context, Saf.createFolder(dest.context, dest.uri, targetName) ?: return null)
            }
            var sum = 0L
            val kids = srcDir.listFiles() ?: return null
            for (kid in kids) {
                val kidItem = FsItem(kid.absolutePath, kid.name, kid.isDirectory,
                    if (kid.isDirectory) null else kid.length(), kid.lastModified(), mimeForName(kid.name), item.placeId)
                val n = copyOne(context, kidItem, subDest, kid.name, onBytes) ?: return null
                sum += n
            }
            return sum
        }
        val input = openInput(context, item) ?: return null
        val output: OutputStream = when (dest) {
            is Dest.Path -> File(dest.dir, targetName).outputStream()
            is Dest.SafDest -> {
                val created = Saf.createFile(dest.context, dest.uri,
                    item.mimeType ?: mimeForName(targetName), targetName) ?: return null
                context.contentResolver.openOutputStream(created) ?: return null
            }
        }
        var copied = 0L
        input.use { ins ->
            output.use { outs ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    outs.write(buf, 0, n); copied += n; onBytes(copied)
                }
                outs.flush()
            }
        }
        // Verify by size when source size is known.
        val expected = item.size
        if (expected != null && expected > 0 && copied != expected) return null
        return copied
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
