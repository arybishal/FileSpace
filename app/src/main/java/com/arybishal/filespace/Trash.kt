package com.arybishal.filespace

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * App Recycle Bin (user request 2026-12-25): deleted local files move
 * here and are permanently deleted after 7 days. Storage is app-managed
 * (external-files dir, same volume as internal storage so most moves are
 * instant renames; stream-copy fallback across volumes). A .nomedia file
 * keeps trashed media out of galleries. Uninstalling FileSpace removes
 * the bin with the app — stated in the bin UI.
 *
 * Safety: a file is only removed from its original location after the
 * bin copy is verified present; if trashing fails the original is left
 * untouched and the caller must say so (never silent permanent delete).
 * Purge only ever touches files inside the bin directory.
 */
data class TrashEntry(
    val id: String,
    val name: String,
    val storedName: String,          // file/dir name inside the bin
    val originalPath: String?,       // direct-path origin, null for SAF
    val originalParentUri: String?,  // SAF parent document URI, null for path
    val originalLabel: String,       // human-readable original location
    val size: Long,
    val isFolder: Boolean,
    val deletedAt: Long,
) {
    val expiresAt: Long get() = deletedAt + TRASH_RETENTION_MS
    fun daysRemaining(now: Long): Int =
        ((expiresAt - now + DAY_MS - 1) / DAY_MS).toInt().coerceAtLeast(0)
    fun isExpired(now: Long): Boolean = now >= expiresAt
}

const val DAY_MS: Long = 24L * 60 * 60 * 1000
const val TRASH_RETENTION_MS: Long = 7 * DAY_MS

/** Pure purge selection: only entries past their 7-day expiry. */
fun expiredEntries(entries: List<TrashEntry>, now: Long): List<TrashEntry> =
    entries.filter { it.isExpired(now) }

/** Metadata JSON round-trip (unit-tested). */
fun trashEntriesToJson(entries: List<TrashEntry>): String {
    val arr = JSONArray()
    entries.forEach { e ->
        arr.put(JSONObject()
            .put("id", e.id).put("name", e.name).put("stored", e.storedName)
            .put("origPath", e.originalPath ?: JSONObject.NULL)
            .put("origParentUri", e.originalParentUri ?: JSONObject.NULL)
            .put("origLabel", e.originalLabel)
            .put("size", e.size).put("folder", e.isFolder)
            .put("deletedAt", e.deletedAt))
    }
    return arr.toString()
}

fun trashEntriesFromJson(raw: String?): List<TrashEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            TrashEntry(
                id = o.optString("id"), name = o.optString("name"),
                storedName = o.optString("stored"),
                originalPath = if (o.isNull("origPath")) null else o.optString("origPath"),
                originalParentUri = if (o.isNull("origParentUri")) null else o.optString("origParentUri"),
                originalLabel = o.optString("origLabel"),
                size = o.optLong("size"), isFolder = o.optBoolean("folder"),
                deletedAt = o.optLong("deletedAt"),
            )
        }.filter { it.id.isNotEmpty() && it.storedName.isNotEmpty() }
    }.getOrDefault(emptyList())
}

/** Can this item go to the bin at all? (UI copy must match this.) */
fun isTrashable(item: FsItem): Boolean = when {
    item.id.startsWith("content://") ->
        // SAF documents with write/delete grant: yes. MediaStore-owned
        // items (categories/recents, canWrite=false): no — OS owns them.
        item.canWrite && item.placeId.startsWith("saf:")
    isAndroidRestricted(item.id) -> false
    else -> true // direct path; move may still fail, handled honestly
}

object Trash {
    fun binDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, "RecycleBin")
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir
    }

    private fun indexFile(context: Context) = File(binDir(context), ".trash-index.json")

    @Synchronized
    fun entries(context: Context): List<TrashEntry> {
        val raw = runCatching { indexFile(context).readText() }.getOrNull()
        val dir = binDir(context)
        // Drop metadata whose stored file vanished (e.g. cleared externally).
        return trashEntriesFromJson(raw)
            .filter { File(dir, it.storedName).exists() }
            .sortedByDescending { it.deletedAt }
    }

    @Synchronized
    private fun saveEntries(context: Context, entries: List<TrashEntry>) {
        val tmp = File(binDir(context), ".trash-index.tmp")
        tmp.writeText(trashEntriesToJson(entries))
        if (!tmp.renameTo(indexFile(context))) {
            indexFile(context).writeText(trashEntriesToJson(entries)); tmp.delete()
        }
    }

    fun totalSize(context: Context): Long = entries(context).sumOf { it.size }

    private fun uniqueStoredName(dir: File, name: String, id: String): String {
        var candidate = "${id}_$name"
        var i = 1
        while (File(dir, candidate).exists()) candidate = "${id}_${i++}_$name"
        return candidate
    }

    private fun treeSize(f: File): Long =
        if (!f.isDirectory) runCatching { f.length() }.getOrDefault(0)
        else f.listFiles()?.sumOf { treeSize(it) } ?: 0

    /** Copy file/dir recursively; returns false leaving partial copy for caller to clean. */
    private fun copyTree(src: File, dest: File): Boolean {
        return try {
            if (src.isDirectory) {
                if (!dest.mkdirs() && !dest.isDirectory) return false
                src.listFiles()?.all { copyTree(it, File(dest, it.name)) } ?: true
            } else {
                src.inputStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output, 256 * 1024) }
                }
                dest.length() == src.length()
            }
        } catch (_: Exception) { false }
    }

    private fun deleteTree(f: File): Boolean {
        if (f.isDirectory) f.listFiles()?.forEach { deleteTree(it) }
        return f.delete() || !f.exists()
    }

    /** Move [src] to [dest]: rename first (same volume), verified copy+delete fallback. */
    private fun moveTree(src: File, dest: File): Boolean {
        if (src.renameTo(dest)) return dest.exists()
        if (!copyTree(src, dest)) { deleteTree(dest); return false }
        if (!deleteTree(src)) { deleteTree(dest); return false }
        return dest.exists()
    }

    private fun copySafTree(context: Context, uri: Uri, dest: File): Boolean {
        val node = Saf.node(context, uri) ?: return false
        return try {
            if (node.isFolder) {
                if (!dest.mkdirs() && !dest.isDirectory) return false
                Saf.children(context, uri)?.all { copySafTree(context, it.uri, File(dest, it.name)) } ?: false
            } else {
                val input = context.contentResolver.openInputStream(uri) ?: return false
                input.use { i -> dest.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
                node.size == null || dest.length() == node.size
            }
        } catch (_: Exception) { false }
    }

    /**
     * Move [item] into the bin. Returns the entry on success, null on
     * failure — in which case the original is guaranteed untouched.
     */
    @Synchronized
    fun moveToTrash(context: Context, item: FsItem, now: Long = System.currentTimeMillis()): TrashEntry? {
        if (!isTrashable(item)) return null
        val dir = binDir(context)
        val id = "${now}_${(item.id.hashCode().toUInt()).toString(36)}"
        val storedName = uniqueStoredName(dir, item.name, id)
        val dest = File(dir, storedName)
        val entry: TrashEntry
        if (item.id.startsWith("content://")) {
            val uri = Uri.parse(item.id)
            if (!copySafTree(context, uri, dest)) { deleteTree(dest); return null }
            if (!Saf.delete(context, uri)) { deleteTree(dest); return null }
            entry = TrashEntry(id, item.name, storedName, null,
                item.parentId, item.parentId?.let { Saf.node(context, Uri.parse(it))?.name }
                    ?: "Added folder",
                treeSize(dest), item.isFolder, now)
        } else {
            val src = File(item.id)
            if (!src.exists()) return null
            val size = treeSize(src)
            if (!moveTree(src, dest)) return null
            entry = TrashEntry(id, item.name, storedName, item.id, null,
                src.parentFile?.absolutePath ?: item.id, size, item.isFolder, now)
        }
        saveEntries(context, entries(context) + entry)
        return entry
    }

    enum class RestoreResult { RESTORED, SKIPPED, FAILED }

    /**
     * Restore [entry] to its original location. [conflict] decides when
     * the name is taken again (skip / replace / keep-both). If the
     * original folder is gone, restores into Download instead and
     * [onFallback] is told where it landed.
     */
    @Synchronized
    fun restore(
        context: Context, entry: TrashEntry,
        conflict: ConflictAction = ConflictAction.KEEP_BOTH,
        onFallback: (String) -> Unit = {},
    ): RestoreResult {
        val stored = File(binDir(context), entry.storedName)
        if (!stored.exists()) return RestoreResult.FAILED
        val ok: Boolean
        if (entry.originalPath != null) {
            val orig = File(entry.originalPath)
            var parent = orig.parentFile
            if (parent == null || (!parent.exists() && !parent.mkdirs())) {
                parent = File(FileEngine.internalRoot(), "Download").apply { mkdirs() }
                onFallback(parent.absolutePath)
            }
            var target = File(parent, entry.name)
            if (target.exists()) {
                when (conflict) {
                    ConflictAction.SKIP -> return RestoreResult.SKIPPED
                    ConflictAction.REPLACE -> if (!deleteTree(target)) return RestoreResult.FAILED
                    ConflictAction.KEEP_BOTH ->
                        target = File(parent, keepBothName(entry.name,
                            parent.list()?.toSet() ?: emptySet()))
                }
            }
            ok = moveTree(stored, target)
        } else if (entry.originalParentUri != null) {
            val parentUri = Uri.parse(entry.originalParentUri)
            val siblings = Saf.children(context, parentUri)
            if (siblings == null) return RestoreResult.FAILED
            var name = entry.name
            val clash = siblings.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (clash != null) {
                when (conflict) {
                    ConflictAction.SKIP -> return RestoreResult.SKIPPED
                    ConflictAction.REPLACE -> if (!Saf.delete(context, clash.uri))
                        return RestoreResult.FAILED
                    ConflictAction.KEEP_BOTH ->
                        name = keepBothName(name, siblings.map { it.name }.toSet())
                }
            }
            ok = copyFileTreeToSaf(context, stored, parentUri, name)
            if (ok) deleteTree(stored)
        } else return RestoreResult.FAILED
        if (!ok) return RestoreResult.FAILED
        saveEntries(context, entries(context).filterNot { it.id == entry.id })
        return RestoreResult.RESTORED
    }

    private fun copyFileTreeToSaf(context: Context, src: File, parentUri: Uri, name: String): Boolean {
        return try {
            if (src.isDirectory) {
                val dirUri = Saf.createFolder(context, parentUri, name) ?: return false
                src.listFiles()?.all { copyFileTreeToSaf(context, it, dirUri, it.name) } ?: true
            } else {
                val fileUri = Saf.createFile(context, parentUri,
                    mimeForName(name), name) ?: return false
                val out = context.contentResolver.openOutputStream(fileUri) ?: return false
                out.use { o -> src.inputStream().use { i -> i.copyTo(o, 256 * 1024) } }
                true
            }
        } catch (_: Exception) { false }
    }

    /** Permanently delete selected bin entries (only ever inside the bin). */
    @Synchronized
    fun deletePermanently(context: Context, ids: Set<String>): Int {
        val dir = binDir(context)
        var done = 0
        val remaining = entries(context).filter { e ->
            if (e.id in ids) {
                val f = File(dir, e.storedName)
                // Belt and braces: never delete outside the bin dir.
                if (f.canonicalPath.startsWith(dir.canonicalPath) && deleteTree(f)) done++
                false
            } else true
        }
        saveEntries(context, remaining)
        return done
    }

    /** Auto-purge entries past 7 days. Returns how many were purged. */
    @Synchronized
    fun purgeExpired(context: Context, now: Long = System.currentTimeMillis()): Int {
        val expired = expiredEntries(entries(context), now)
        if (expired.isEmpty()) return 0
        return deletePermanently(context, expired.map { it.id }.toSet())
    }
}
