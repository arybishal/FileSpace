package com.arybishal.filespace

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Batch B (v0.1.5) operation-engine core. Pure java.io logic only —
 * no Android imports — so progress maths, report aggregation, the
 * process-death journal codec/recovery, trash-orphan reconciliation,
 * date preservation and move verification are unit-tested against
 * dedicated temporary folders (OperationsTest).
 *
 * Survival decision (documented in AUDIT Batch B): in-app engine +
 * app-private journal + clear stopped report on next launch. No
 * foreground service and no new permission: an FGS would need
 * FOREGROUND_SERVICE (+ dataSync type limits on Android 15) and a
 * persistent notification the user has not asked for. WorkManager
 * would need a new dependency. The journal guarantees process death
 * is reported honestly instead of silently leaving partials.
 */

// ---------- Per-item results / report ----------

enum class OpItemStatus { SUCCEEDED, SKIPPED, FAILED, CANCELLED, UNKNOWN }

data class OpItemResult(
    val name: String,
    val status: OpItemStatus,
    val reason: String? = null,
)

/** Aggregated outcome of one batch operation. One failure never
 *  aborts the batch; every item lands here with its reason. */
data class OpReport(
    val title: String,
    val items: List<OpItemResult> = emptyList(),
    val notes: List<String> = emptyList(),
    val cancelled: Boolean = false,
) {
    val succeeded: Int get() = items.count { it.status == OpItemStatus.SUCCEEDED }
    val skipped: Int get() = items.count { it.status == OpItemStatus.SKIPPED }
    val failed: Int get() = items.count { it.status == OpItemStatus.FAILED }
    val cancelledCount: Int get() = items.count { it.status == OpItemStatus.CANCELLED }
    val unknown: Int get() = items.count { it.status == OpItemStatus.UNKNOWN }
    /** Worth a full report dialog (vs a one-line snackbar). */
    val needsReport: Boolean
        get() = failed > 0 || skipped > 0 || cancelled || unknown > 0 || notes.isNotEmpty()

    fun summaryLine(): String = buildString {
        append(title).append(": ").append(succeeded).append(" done")
        if (skipped > 0) append(", ").append(skipped).append(" skipped")
        if (failed > 0) append(", ").append(failed).append(" failed")
        if (cancelledCount > 0) append(", ").append(cancelledCount).append(" cancelled")
        if (unknown > 0) append(", ").append(unknown).append(" unknown")
        if (cancelled) append(" (cancelled)")
    }
}

// ---------- Progress ----------

data class OpProgress(
    val title: String,
    val doneBytes: Long,
    val totalBytes: Long,
    val currentName: String,
    val itemsDone: Int,
    val itemsTotal: Int,
    val startedAtMs: Long,
    val nowMs: Long = System.currentTimeMillis(),
    val cancelling: Boolean = false,
) {
    val remainingItems: Int get() = (itemsTotal - itemsDone).coerceAtLeast(0)
    /** 0..100, or null when the total is unknown (never invented). */
    val percent: Int? get() = progressPercent(doneBytes, totalBytes)
    val speedBytesPerSec: Long get() = progressSpeed(doneBytes, startedAtMs, nowMs)
    val etaSeconds: Long? get() = progressEtaSeconds(doneBytes, totalBytes, speedBytesPerSec)
}

fun progressPercent(doneBytes: Long, totalBytes: Long): Int? =
    if (totalBytes <= 0) null
    else ((doneBytes.coerceIn(0, totalBytes) * 100) / totalBytes).toInt()

fun progressSpeed(doneBytes: Long, startedAtMs: Long, nowMs: Long): Long {
    val elapsed = nowMs - startedAtMs
    if (elapsed < 250 || doneBytes <= 0) return 0
    return doneBytes * 1000 / elapsed
}

fun progressEtaSeconds(doneBytes: Long, totalBytes: Long, speedBytesPerSec: Long): Long? {
    if (totalBytes <= 0 || speedBytesPerSec <= 0 || doneBytes >= totalBytes) return null
    return (totalBytes - doneBytes) / speedBytesPerSec
}

// ---------- Date preservation / move verification ----------

/** Best-effort modified-date preservation. Returns true only when
 *  the filesystem accepted the timestamp (FAT rounds to 2 s, some
 *  providers refuse — callers report honestly, never claim). */
fun preserveModified(file: File, modifiedAtMs: Long?): Boolean {
    if (modifiedAtMs == null || modifiedAtMs <= 0 || !file.exists()) return false
    return runCatching { file.setLastModified(modifiedAtMs) }.getOrDefault(false)
}

/**
 * Cross-volume move verification: the destination must exist with
 * exactly the expected byte total before the source may be deleted.
 * Size verification is the spec level here (checksum is reserved
 * for the future vault). Returns an error string, or null if the
 * destination is verified.
 */
fun moveVerifyError(expectedBytes: Long?, actualBytes: Long?, destExists: Boolean): String? = when {
    !destExists -> "destination is missing after copy — source kept"
    expectedBytes != null && actualBytes != null && expectedBytes != actualBytes ->
        "destination size $actualBytes does not match source $expectedBytes — source kept"
    else -> null
}

// ---------- Cancellable tree delete (delete / empty bin) ----------

data class DeleteOutcome(val deleted: Boolean, val cancelled: Boolean, val bytesFreed: Long)

/** Deletes a file/tree, checking [isCancelled] between entries.
 *  A cancelled folder delete is partial by nature and says so via
 *  [DeleteOutcome.cancelled] — the caller reports it, never hides it. */
fun deleteTreeCancellable(
    file: File,
    isCancelled: () -> Boolean = { false },
    onBytes: (Long) -> Unit = {},
    isPaused: () -> Boolean = { OpPause.paused },
): DeleteOutcome {
    if (!file.exists()) return DeleteOutcome(true, false, 0)
    var freed = 0L
    var cancelled = false
    fun walk(f: File): Boolean {
        OpPause.awaitWhilePaused(isCancelled)
        if (isCancelled() || OpPause.cancelRequested) {
            cancelled = true; return false }
        if (f.isDirectory) {
            val kids = runCatching { f.listFiles() }.getOrNull() ?: emptyArray()
            var allGone = true
            for (kid in kids) {
                if (!walk(kid)) allGone = false
                if (cancelled) return false
            }
            if (!allGone) return false
        }
        val len = if (f.isDirectory) 0 else runCatching { f.length() }.getOrDefault(0)
        val gone = runCatching { f.delete() }.getOrDefault(false) || !f.exists()
        if (gone && len > 0) { freed += len; onBytes(freed) }
        return gone
    }
    val deleted = walk(file)
    return DeleteOutcome(deleted, cancelled, freed)
}

// ---------- MediaStore scan selection (pure) ----------

/** Paths that must never be handed to the media scanner: our temp
 *  partials, the Recycle Bin (has .nomedia), and index files. */
fun isScannablePath(path: String): Boolean {
    val name = path.substringAfterLast('/')
    if (name.startsWith(TEMP_PREFIX) || name.startsWith(BACKUP_PREFIX)) return false
    if (name == ".nomedia" || name.startsWith(".trash-index")) return false
    if (path.contains("/RecycleBin/") || path.endsWith("/RecycleBin")) return false
    return path.startsWith("/")
}

// ---------- Process-death journal ----------

enum class JournalItemStatus { PLANNED, IN_PROGRESS, DONE, FAILED, SKIPPED, CANCELLED }

data class JournalItem(
    val name: String,
    val sourceRef: String,
    val destRef: String,
    val status: JournalItemStatus = JournalItemStatus.PLANNED,
    val detail: String? = null,
)

data class OperationJournal(
    val title: String,
    val startedAtMs: Long,
    val items: List<JournalItem>,
) {
    fun withItem(index: Int, status: JournalItemStatus, detail: String? = null): OperationJournal =
        copy(items = items.mapIndexed { i, item ->
            if (i == index) item.copy(status = status, detail = detail ?: item.detail) else item
        })

    /** First item with this name still planned/in-progress (engine
     *  callbacks identify items by name). */
    fun indexOfActive(name: String): Int =
        items.indexOfFirst {
            it.name == name &&
                (it.status == JournalItemStatus.PLANNED || it.status == JournalItemStatus.IN_PROGRESS)
        }
}

private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
private fun dec(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

/** Line-based journal codec (app-private storage). URL-encoding keeps
 *  names/paths with tabs, newlines or unicode intact. */
fun journalEncode(journal: OperationJournal): String = buildString {
    append("filespace-journal-v1\t").append(journal.startedAtMs)
        .append('\t').append(enc(journal.title)).append('\n')
    journal.items.forEach { item ->
        append(item.status.name).append('\t').append(enc(item.name))
            .append('\t').append(enc(item.sourceRef))
            .append('\t').append(enc(item.destRef))
            .append('\t').append(enc(item.detail ?: "")).append('\n')
    }
}

fun journalDecode(raw: String?): OperationJournal? {
    if (raw.isNullOrBlank()) return null
    val lines = raw.lines().filter { it.isNotEmpty() }
    val head = lines.firstOrNull()?.split('\t') ?: return null
    if (head.size < 3 || head[0] != "filespace-journal-v1") return null
    val started = head[1].toLongOrNull() ?: return null
    val items = lines.drop(1).mapNotNull { line ->
        val p = line.split('\t')
        if (p.size < 4) null else JournalItem(
            name = dec(p[1]), sourceRef = dec(p[2]), destRef = dec(p[3]),
            status = runCatching { JournalItemStatus.valueOf(p[0]) }
                .getOrDefault(JournalItemStatus.PLANNED),
            detail = p.getOrNull(4)?.let { dec(it) }?.ifEmpty { null },
        )
    }
    return OperationJournal(dec(head[2]), started, items)
}

/**
 * Recovery report for a journal found on launch: the previous
 * process died (or was force-stopped) mid-operation. DONE/FAILED/
 * SKIPPED are facts; IN_PROGRESS is honestly UNKNOWN (it may or may
 * not have completed — the user is told to check the destination);
 * PLANNED never started. [partialNotes] names temp partials that
 * were cleaned or could not be.
 */
fun journalRecoveryReport(
    journal: OperationJournal,
    partialNotes: List<String> = emptyList(),
): OpReport {
    val items = journal.items.map { item ->
        when (item.status) {
            JournalItemStatus.DONE ->
                OpItemResult(item.name, OpItemStatus.SUCCEEDED, item.detail)
            JournalItemStatus.FAILED ->
                OpItemResult(item.name, OpItemStatus.FAILED, item.detail ?: "failed before the app stopped")
            JournalItemStatus.SKIPPED ->
                OpItemResult(item.name, OpItemStatus.SKIPPED, item.detail)
            JournalItemStatus.CANCELLED ->
                OpItemResult(item.name, OpItemStatus.CANCELLED, item.detail)
            JournalItemStatus.IN_PROGRESS -> OpItemResult(
                item.name, OpItemStatus.UNKNOWN,
                "was in progress when FileSpace stopped — check ${item.destRef} " +
                    "before retrying; the source was not deleted unless the copy had finished")
            JournalItemStatus.PLANNED -> OpItemResult(
                item.name, OpItemStatus.SKIPPED, "never started — FileSpace stopped first")
        }
    }
    return OpReport(
        title = "Stopped: ${journal.title}",
        items = items,
        notes = listOf(
            "FileSpace stopped during this operation (app closed or system killed it). " +
                "Nothing was resumed automatically.") + partialNotes,
    )
}

/** Destination folders worth scanning for leftover temp partials
 *  after process death (path destinations only). */
fun journalPartialDirs(journal: OperationJournal): List<String> =
    journal.items.mapNotNull { item ->
        val dest = item.destRef
        when {
            !dest.startsWith("/") -> null
            // destRef is a folder for paste, a file path for trash/restore.
            item.status == JournalItemStatus.IN_PROGRESS ||
                item.status == JournalItemStatus.PLANNED ->
                dest.substringBeforeLast('/', "").ifEmpty { null }
            else -> null
        }
    }.distinct()

/** Deletes leftover `.filespace-part-*` / `.filespace-old-*` entries
 *  in [dirs]; returns human notes naming what was cleaned or kept.
 *  Backup leftovers (`.filespace-old-*`) are an old destination set
 *  aside during replace — those are NAMED, never auto-deleted. */
fun cleanJournalPartials(dirs: List<String>): List<String> {
    val notes = mutableListOf<String>()
    for (dirPath in dirs) {
        val dir = File(dirPath)
        val kids = runCatching { dir.listFiles() }.getOrNull() ?: continue
        for (kid in kids) {
            when {
                kid.name.startsWith(TEMP_PREFIX) ->
                    if (deleteTreeQuietly(kid)) notes.add("Removed incomplete partial \"${kid.name}\" in $dirPath")
                    else notes.add("Incomplete partial \"${kid.name}\" in $dirPath could not be removed")
                kid.name.startsWith(BACKUP_PREFIX) ->
                    notes.add("Kept \"${kid.name}\" in $dirPath — this is an old copy set aside " +
                        "during replace; check it before deleting")
            }
        }
    }
    return notes
}

// ---------- Trash orphan reconciliation (pure) ----------

/** Bin files with no index entry (process died between move and
 *  index save in older versions, or index was lost). Index/nomedia/
 *  temp files are not orphans. */
fun trashOrphanStoredNames(indexedStoredNames: Set<String>, binFileNames: List<String>): List<String> =
    binFileNames.filter { name ->
        name !in indexedStoredNames &&
            name != ".nomedia" &&
            !name.startsWith(".trash-index") &&
            !name.startsWith(TEMP_PREFIX) &&
            !name.startsWith(BACKUP_PREFIX)
    }

/** Display name for an adopted orphan: stored names are
 *  "<id>_<original name>"; strip the id prefix when it looks like one. */
fun recoveredTrashName(storedName: String): String {
    // Stored form: "<deletedAtMillis>_<hash36>_<original name>".
    val parts = storedName.split('_', limit = 3)
    return if (parts.size == 3 && parts[0].all { it.isDigit() } &&
        parts[1].isNotEmpty() && parts[1].all { it.isLetterOrDigit() } &&
        parts[2].isNotEmpty()) parts[2] else storedName
}

// ---------- Transfer history (v0.1.8 Transfer files screen) ----------

/** One finished operation, shown on the Transfer files screen.
 *  Real Batch B engine outcomes only — never simulated. */
data class TransferRecord(
    val title: String,
    val finishedAtMs: Long,
    val summary: String,
    val items: List<OpItemResult> = emptyList(),
    val cancelled: Boolean = false,
)

fun transferHistoryEncode(records: List<TransferRecord>): String = buildString {
    append("filespace-transfers-v1\n")
    records.take(50).forEach { r ->
        append(r.finishedAtMs).append('\t').append(enc(r.title)).append('\t')
            .append(enc(r.summary)).append('\t').append(if (r.cancelled) "1" else "0")
            .append('\n')
        r.items.take(100).forEach { item ->
            append(">\t").append(item.status.name).append('\t')
                .append(enc(item.name)).append('\t')
                .append(enc(item.reason ?: "")).append('\n')
        }
    }
}

fun transferHistoryDecode(raw: String?): List<TransferRecord> {
    if (raw.isNullOrBlank()) return emptyList()
    val lines = raw.lines().filter { it.isNotEmpty() }
    if (lines.firstOrNull() != "filespace-transfers-v1") return emptyList()
    val records = mutableListOf<TransferRecord>()
    var current: TransferRecord? = null
    var items = mutableListOf<OpItemResult>()
    fun flush() {
        current?.let { records.add(it.copy(items = items.toList())) }
        items = mutableListOf()
    }
    for (line in lines.drop(1)) {
        val p = line.split('\t')
        if (p.firstOrNull() == ">" && p.size >= 3) {
            items.add(OpItemResult(
                name = dec(p[2]),
                status = runCatching { OpItemStatus.valueOf(p[1]) }
                    .getOrDefault(OpItemStatus.UNKNOWN),
                reason = p.getOrNull(3)?.let { dec(it) }?.ifEmpty { null }))
        } else if (p.size >= 3) {
            flush()
            current = TransferRecord(
                title = dec(p[1]),
                finishedAtMs = p[0].toLongOrNull() ?: 0,
                summary = dec(p[2]),
                cancelled = p.getOrNull(3) == "1")
        }
    }
    flush()
    return records.take(50)
}
