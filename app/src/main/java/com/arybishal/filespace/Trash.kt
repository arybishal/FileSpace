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
        val raw = runCatching { indexFile(context).inputStream().use {
            readBounded(it, 4 * 1024 * 1024).bytes.toString(Charsets.UTF_8) } }.getOrNull()
        val dir = binDir(context)
        // Drop metadata whose stored file vanished (e.g. cleared externally).
        return trashEntriesFromJson(raw)
            // storedName comes from the index file: only ever resolve
            // it inside the bin (traversal entries are dropped).
            .filter { e -> safeChildFile(dir, e.storedName)?.exists() == true }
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
        // Item name is untrusted (SAF/server): sanitise before it
        // becomes a bin file name, capped so id prefix + name stay
        // within the 255-byte component limit.
        val safe = safeChildName(name, maxBytes = (240 - id.length).coerceAtLeast(32))
        var candidate = "${id}_$safe"
        var i = 1
        while (safeChildFile(dir, candidate)?.exists() == true)
            candidate = "${id}_${i++}_$safe"
        return candidate
    }

    /** Bin file for [entry], or null when its stored name would
     *  escape the bin. IO (binDir) — call off the main thread, or use
     *  [binDirPath] cached by the UI for row composition. */
    fun storedFile(context: Context, entry: TrashEntry): File? =
        safeChildFile(binDir(context), entry.storedName)

    private fun treeSize(f: File): Long =
        if (!f.isDirectory) runCatching { f.length() }.getOrDefault(0)
        else f.listFiles()?.sumOf { treeSize(it) } ?: 0

    /** Copy file/dir recursively (cancellable, progress, dates preserved);
     *  returns false leaving partial copy for caller to clean. */
    private fun copyTree(
        src: File, dest: File,
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): Boolean {
        var copied = 0L
        fun walk(s: File, d: File): Boolean {
            if (isCancelled()) return false
            return try {
                if (s.isDirectory) {
                    if (!d.mkdirs() && !d.isDirectory) return false
                    val kidsOk = s.listFiles()?.all { kid ->
                        val child = safeChildFile(d, kid.name)
                        child != null && walk(kid, child)
                    } ?: true
                    preserveModified(d, runCatching { s.lastModified() }.getOrNull())
                    kidsOk
                } else {
                    s.inputStream().use { input ->
                        d.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (isCancelled()) return false
                                val n = input.read(buf); if (n < 0) break
                                output.write(buf, 0, n); copied += n; onBytes(copied)
                            }
                            output.flush()
                        }
                    }
                    val ok = d.length() == s.length()
                    if (ok) preserveModified(d, runCatching { s.lastModified() }.getOrNull())
                    ok
                }
            } catch (_: Exception) { false }
        }
        return walk(src, dest)
    }

    private fun deleteTree(f: File): Boolean {
        if (f.isDirectory) f.listFiles()?.forEach { deleteTree(it) }
        return f.delete() || !f.exists()
    }

    /** Move [src] to [dest]: rename first (same volume, dates kept),
     *  verified copy+delete fallback (cross-volume: size-verified
     *  before the source is deleted; cancel cleans the partial). */
    private fun moveTree(
        src: File, dest: File,
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): Boolean {
        if (src.renameTo(dest)) return dest.exists()
        val expected = treeSizeOf(src).totalBytes
        if (!copyTree(src, dest, isCancelled, onBytes)) { deleteTree(dest); return false }
        if (moveVerifyError(expected, treeSizeOf(dest).totalBytes, dest.exists()) != null) {
            deleteTree(dest); return false
        }
        if (!deleteTree(src)) { deleteTree(dest); return false }
        return dest.exists()
    }

    private fun copySafTree(
        context: Context, uri: Uri, dest: File,
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): Boolean {
        var copied = 0L
        fun walk(u: Uri, d: File): Boolean {
            if (isCancelled()) return false
            val node = Saf.node(context, u) ?: return false
            return try {
                if (node.isFolder) {
                    if (!d.mkdirs() && !d.isDirectory) return false
                    val used = mutableSetOf<String>()
                    val kidsOk = Saf.children(context, u)
                        ?.all { kid ->
                            // Provider names are untrusted: sanitise +
                            // dedupe before joining onto the bin folder.
                            val child = safeChildFile(d, dedupeSafeName(kid.name, used))
                            child != null && walk(kid.uri, child)
                        } ?: false
                    preserveModified(d, node.modifiedAt)
                    kidsOk
                } else {
                    val input = context.contentResolver.openInputStream(u) ?: return false
                    input.use { i ->
                        d.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (isCancelled()) return false
                                val n = i.read(buf); if (n < 0) break
                                o.write(buf, 0, n); copied += n; onBytes(copied)
                            }
                            o.flush()
                        }
                    }
                    val ok = node.size == null || d.length() == node.size
                    if (ok) preserveModified(d, node.modifiedAt)
                    ok
                }
            } catch (_: Exception) { false }
        }
        return walk(uri, dest)
    }

    /**
     * Move [item] into the bin. Returns the entry on success, null on
     * failure — in which case the original is guaranteed untouched.
     */
    @Synchronized
    fun moveToTrash(
        context: Context, item: FsItem, now: Long = System.currentTimeMillis(),
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): TrashEntry? {
        if (!isTrashable(item)) return null
        val dir = binDir(context)
        val id = "${now}_${(item.id.hashCode().toUInt()).toString(36)}"
        val storedName = uniqueStoredName(dir, item.name, id)
        val dest = safeChildFile(dir, storedName) ?: return null
        val size = if (item.id.startsWith("content://")) item.size ?: 0L
            else treeSize(File(item.id))
        val entry = if (item.id.startsWith("content://")) {
            TrashEntry(id, item.name, storedName, null,
                item.parentId, item.parentId?.let { Saf.node(context, Uri.parse(it))?.name }
                    ?: "Added folder",
                size, item.isFolder, now)
        } else {
            TrashEntry(id, item.name, storedName, item.id, null,
                File(item.id).parentFile?.absolutePath ?: item.id, size, item.isFolder, now)
        }
        // Index BEFORE the move (Batch B): if the process dies after
        // the file lands in the bin, the entry already exists — no
        // orphan. If the move fails, the entry is rolled back. A
        // death before the move leaves an entry whose stored file is
        // missing, which entries() drops.
        val existing = entries(context)
        saveEntries(context, existing + entry)
        val moved = if (item.id.startsWith("content://")) {
            val uri = Uri.parse(item.id)
            copySafTree(context, uri, dest, isCancelled, onBytes) &&
                Saf.delete(context, uri)
        } else {
            val src = File(item.id)
            src.exists() && moveTree(src, dest, isCancelled, onBytes)
        }
        if (!moved) {
            deleteTree(dest)
            saveEntries(context, existing)
            return null
        }
        if (!item.id.startsWith("content://")) MediaScan.scan(context, item.id)
        // SAF folder size was unknown before the copy; record the real one.
        val realSize = treeSize(dest)
        if (realSize != entry.size) {
            val fixed = entry.copy(size = realSize)
            saveEntries(context, entries(context).map { if (it.id == entry.id) fixed else it })
            return fixed
        }
        return entry
    }

    /**
     * Launch/bin-open orphan recovery: bin files with no index entry
     * (older-version death between move and index save, lost index)
     * are adopted into the bin instead of sitting invisible forever.
     * Original location is unknown, so restore falls back to
     * Download. Returns adopted display names.
     */
    @Synchronized
    fun recoverOrphans(context: Context, now: Long = System.currentTimeMillis()): List<String> {
        val dir = binDir(context)
        val current = entries(context)
        val binNames = runCatching { dir.list()?.toList() }.getOrNull() ?: return emptyList()
        val orphans = trashOrphanStoredNames(current.map { it.storedName }.toSet(), binNames)
        if (orphans.isEmpty()) return emptyList()
        val adopted = orphans.mapNotNull { storedName ->
            val f = safeChildFile(dir, storedName) ?: return@mapNotNull null
            TrashEntry(
                id = "recovered_${now}_${storedName.hashCode().toUInt().toString(36)}",
                name = recoveredTrashName(storedName),
                storedName = storedName,
                originalPath = null, originalParentUri = null,
                originalLabel = "Recovered — original location unknown",
                size = treeSize(f), isFolder = f.isDirectory,
                deletedAt = runCatching { f.lastModified() }.getOrDefault(now)
                    .takeIf { it > 0 } ?: now,
            )
        }
        saveEntries(context, current + adopted)
        return adopted.map { it.name }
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
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): RestoreResult {
        val stored = storedFile(context, entry) ?: return RestoreResult.FAILED
        if (!stored.exists()) return RestoreResult.FAILED
        // Entry name is untrusted (index/SAF origin): sanitise before
        // it is joined onto any restore destination.
        val safeName = safeChildName(entry.name)
        val ok: Boolean
        if (entry.originalPath != null) {
            val orig = File(entry.originalPath)
            var parent = orig.parentFile
            if (parent == null || (!parent.exists() && !parent.mkdirs())) {
                parent = File(FileEngine.internalRoot(), "Download").apply { mkdirs() }
                onFallback(parent.absolutePath)
            }
            var target = safeChildFile(parent, safeName) ?: return RestoreResult.FAILED
            if (target.exists()) {
                when (conflict) {
                    ConflictAction.SKIP -> return RestoreResult.SKIPPED
                    ConflictAction.REPLACE -> if (!deleteTree(target)) return RestoreResult.FAILED
                    ConflictAction.KEEP_BOTH ->
                        target = safeChildFile(parent, keepBothName(safeName,
                            parent.list()?.toSet() ?: emptySet()))
                            ?: return RestoreResult.FAILED
                }
            }
            ok = moveTree(stored, target, isCancelled, onBytes)
            if (ok) MediaScan.scan(context, target.absolutePath)
        } else if (entry.originalParentUri != null) {
            val parentUri = Uri.parse(entry.originalParentUri)
            val siblings = Saf.children(context, parentUri)
            if (siblings == null) return RestoreResult.FAILED
            var name = safeName
            var replaceUri: Uri? = null
            val clash = siblings.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (clash != null) {
                when (conflict) {
                    ConflictAction.SKIP -> return RestoreResult.SKIPPED
                    // Old item is deleted only after the restored copy
                    // is complete in a temp document (Batch A leftover).
                    ConflictAction.REPLACE -> replaceUri = clash.uri
                    ConflictAction.KEEP_BOTH ->
                        name = keepBothName(name, siblings.map { it.name }.toSet())
                }
            }
            ok = copyFileTreeToSaf(context, stored, parentUri, name,
                replaceUri, isCancelled, onBytes)
            if (ok) deleteTree(stored)
        } else {
            // Recovered orphan: original location unknown -> Download.
            val parent = File(FileEngine.internalRoot(), "Download").apply { mkdirs() }
            onFallback(parent.absolutePath)
            var target = safeChildFile(parent, safeName) ?: return RestoreResult.FAILED
            if (target.exists()) {
                when (conflict) {
                    ConflictAction.SKIP -> return RestoreResult.SKIPPED
                    ConflictAction.REPLACE -> if (!deleteTree(target)) return RestoreResult.FAILED
                    ConflictAction.KEEP_BOTH ->
                        target = safeChildFile(parent, keepBothName(safeName,
                            parent.list()?.toSet() ?: emptySet()))
                            ?: return RestoreResult.FAILED
                }
            }
            ok = moveTree(stored, target, isCancelled, onBytes)
            if (ok) MediaScan.scan(context, target.absolutePath)
        }
        if (!ok) return RestoreResult.FAILED
        saveEntries(context, entries(context).filterNot { it.id == entry.id })
        return RestoreResult.RESTORED
    }

    /**
     * Restore a bin file/folder into an SAF folder via a temp
     * document/folder + rename (Batch A leftover, closed in Batch C):
     * the final name appears only when the copy is complete and
     * size-verified; a replace target is deleted only at that point;
     * partial temps are cleaned on failure/cancel and the bin copy
     * is kept by the caller. If the provider refuses the rename, a
     * file falls back to copy-into-final-name (partial final deleted
     * on failure); a folder restore then fails honestly with the
     * temp tree removed — the bin copy remains for another try.
     */
    private fun copyFileTreeToSaf(
        context: Context, src: File, parentUri: Uri, name: String,
        replaceUri: Uri? = null,
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): Boolean {
        var copied = 0L
        fun streamTo(srcFile: File, destUri: Uri): Boolean {
            val out = context.contentResolver.openOutputStream(destUri) ?: return false
            out.use { o ->
                srcFile.inputStream().use { i ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) return false
                        val read = i.read(buf); if (read < 0) break
                        o.write(buf, 0, read); copied += read; onBytes(copied)
                    }
                    o.flush()
                }
            }
            val reported = Saf.node(context, destUri)?.size
            return reported == null || reported == srcFile.length()
        }
        fun fillFolder(srcDir: File, dstUri: Uri): Boolean {
            val used = mutableSetOf<String>()
            val kids = srcDir.listFiles() ?: return false
            return kids.all { kid ->
                if (isCancelled()) return@all false
                val kidName = dedupeSafeName(kid.name, used)
                if (kid.isDirectory) {
                    val sub = Saf.createFolder(context, dstUri, kidName)
                        ?: return@all false
                    fillFolder(kid, sub)
                } else {
                    // Each file lands via its own temp + rename inside
                    // the temp folder, so no partial final names.
                    val tempUri = Saf.createFile(context, dstUri,
                        "application/octet-stream", TEMP_PREFIX +
                            java.util.UUID.randomUUID().toString() + ".tmp")
                        ?: return@all false
                    val ok = runCatching { streamTo(kid, tempUri) }.getOrDefault(false)
                    when {
                        !ok -> { Saf.delete(context, tempUri); false }
                        Saf.rename(context, tempUri, kidName) -> true
                        else -> {
                            val finalUri = Saf.createFile(context, dstUri,
                                mimeForName(kidName), kidName)
                            val copiedOk = finalUri != null && runCatching {
                                val input = context.contentResolver
                                    .openInputStream(tempUri)
                                val output = finalUri.let {
                                    context.contentResolver.openOutputStream(it) }
                                if (input == null || output == null) false else {
                                    input.use { i -> output.use { o ->
                                        i.copyTo(o, 64 * 1024) } }
                                    true
                                }
                            }.getOrDefault(false)
                            Saf.delete(context, tempUri)
                            if (!copiedOk && finalUri != null) Saf.delete(context, finalUri)
                            copiedOk
                        }
                    }
                }
            }
        }
        return try {
            if (src.isDirectory) {
                val tempUri = Saf.createFolder(context, parentUri,
                    TEMP_PREFIX + java.util.UUID.randomUUID().toString())
                    ?: return false
                if (!fillFolder(src, tempUri)) {
                    Saf.delete(context, tempUri); return false
                }
                if (replaceUri != null && !Saf.delete(context, replaceUri)) {
                    Saf.delete(context, tempUri); return false
                }
                if (Saf.rename(context, tempUri, name)) true
                else { Saf.delete(context, tempUri); false }
            } else {
                val tempUri = Saf.createFile(context, parentUri,
                    "application/octet-stream", TEMP_PREFIX +
                        java.util.UUID.randomUUID().toString() + ".tmp")
                    ?: return false
                val ok = runCatching { streamTo(src, tempUri) }.getOrDefault(false)
                if (!ok) { Saf.delete(context, tempUri); return false }
                if (replaceUri != null && !Saf.delete(context, replaceUri)) {
                    Saf.delete(context, tempUri); return false
                }
                if (Saf.rename(context, tempUri, name)) return true
                // Provider refuses rename: copy temp into the final
                // name, deleting a partial final on failure.
                val finalUri = Saf.createFile(context, parentUri,
                    mimeForName(name), name)
                if (finalUri == null) { Saf.delete(context, tempUri); return false }
                val copiedOk = runCatching {
                    val input = context.contentResolver.openInputStream(tempUri)
                    val output = context.contentResolver.openOutputStream(finalUri)
                    if (input == null || output == null) false else {
                        var n = 0L
                        input.use { i -> output.use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val read = i.read(buf); if (read < 0) break
                                o.write(buf, 0, read); n += read
                            }
                            o.flush()
                        } }
                        n == src.length()
                    }
                }.getOrDefault(false)
                Saf.delete(context, tempUri)
                if (!copiedOk) Saf.delete(context, finalUri)
                copiedOk
            }
        } catch (_: Exception) { false }
    }

    /** Permanently delete selected bin entries (only ever inside the bin). */
    @Synchronized
    fun deletePermanently(context: Context, ids: Set<String>): Int =
        deletePermanentlyOp(context, ids).succeeded

    /** Progress/cancel/report form (Batch B). Files are deleted first
     *  and the index saved after: death in between leaves an entry
     *  whose stored file is gone, which entries() drops — a deleted
     *  item never resurrects as an orphan. */
    @Synchronized
    fun deletePermanentlyOp(
        context: Context, ids: Set<String>,
        onProgress: (OpProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onItemStart: (TrashEntry) -> Unit = {},
        onItemResult: (OpItemResult) -> Unit = {},
    ): OpResult {
        val dir = binDir(context)
        val all = entries(context)
        val targets = all.filter { it.id in ids }
        val started = System.currentTimeMillis()
        val totalBytes = targets.sumOf { it.size }
        var doneBytes = 0L; var itemsDone = 0; var wasCancelled = false
        val results = mutableListOf<OpItemResult>()
        val removedIds = mutableSetOf<String>()
        fun emit(name: String) = onProgress(OpProgress(
            "Deleting permanently", doneBytes, totalBytes, name,
            itemsDone, targets.size, started, cancelling = isCancelled()))
        for (e in targets) {
            if (isCancelled()) {
                wasCancelled = true
                val r = OpItemResult(e.name, OpItemStatus.CANCELLED, "cancelled before it started")
                results.add(r); onItemResult(r); itemsDone++; continue
            }
            onItemStart(e); emit(e.name)
            val f = safeChildFile(dir, e.storedName)
            val base = doneBytes
            val r = if (f == null) {
                OpItemResult(e.name, OpItemStatus.FAILED, "refused — outside the Recycle Bin")
            } else {
                val outcome = deleteTreeCancellable(f, isCancelled, onBytes = { freed ->
                    doneBytes = base + freed; emit(e.name)
                })
                when {
                    outcome.deleted -> { removedIds.add(e.id)
                        OpItemResult(e.name, OpItemStatus.SUCCEEDED) }
                    outcome.cancelled -> { wasCancelled = true
                        OpItemResult(e.name, OpItemStatus.CANCELLED,
                            "cancelled part-way — remainder kept in the bin") }
                    else -> OpItemResult(e.name, OpItemStatus.FAILED, "could not delete from the bin")
                }
            }
            results.add(r); onItemResult(r); itemsDone++; emit(e.name)
        }
        saveEntries(context, all.filterNot { it.id in removedIds })
        return OpResult(
            succeeded = results.count { it.status == OpItemStatus.SUCCEEDED },
            failed = results.filter { it.status == OpItemStatus.FAILED }
                .map { "${it.name} (${it.reason})" },
            items = results, cancelled = wasCancelled)
    }

    /** Auto-purge entries past 7 days. Returns how many were purged. */
    @Synchronized
    fun purgeExpired(context: Context, now: Long = System.currentTimeMillis()): Int {
        val expired = expiredEntries(entries(context), now)
        if (expired.isEmpty()) return 0
        return deletePermanently(context, expired.map { it.id }.toSet())
    }
}
