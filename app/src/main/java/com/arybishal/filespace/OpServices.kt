package com.arybishal.filespace

import android.content.Context
import android.media.MediaScannerConnection
import java.io.File

/**
 * Batch B Android services for the operation engine: MediaStore
 * scanning after path mutations and the app-private operation
 * journal. No new permission: MediaScannerConnection needs none,
 * the journal lives in app-private filesDir (excluded from backup
 * in res/xml — it contains file names/paths).
 */
object MediaScan {
    private const val MAX_SCAN_FILES = 2000

    /**
     * Ask Android to (re)index [paths] so galleries/Recent stay
     * correct after copy/move/rename/delete/trash/restore/create.
     * Scanning a deleted/renamed-away path removes its stale entry;
     * scanning a folder walks it (bounded). Temp partials and the
     * Recycle Bin are never scanned. Best-effort: failures are
     * silent because the file operation itself already succeeded.
     */
    fun scan(context: Context, paths: Collection<String>) {
        val files = mutableListOf<String>()
        for (path in paths) {
            if (!isScannablePath(path)) continue
            val f = File(path)
            if (f.isDirectory) {
                var count = 0
                val stack = ArrayDeque<File>(); stack.add(f)
                while (stack.isNotEmpty() && count < MAX_SCAN_FILES) {
                    val cur = stack.removeLast()
                    if (cur.isDirectory) {
                        runCatching { cur.listFiles() }.getOrNull()?.forEach { stack.add(it) }
                    } else if (isScannablePath(cur.absolutePath)) {
                        files.add(cur.absolutePath); count++
                    }
                }
                if (files.isEmpty()) files.add(path)
            } else {
                // Existing file: index it. Missing file: scanning the
                // path still drops the stale MediaStore row.
                files.add(path)
            }
        }
        if (files.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(
                context.applicationContext, files.toTypedArray(), null, null)
        }
    }

    fun scan(context: Context, vararg paths: String) = scan(context, paths.toList())
}

/** App-private journal file: written before an operation starts,
 *  updated per item, deleted when it finishes. A journal found on
 *  launch means the previous process died mid-operation. */
object JournalStore {
    private fun journalFile(context: Context) =
        File(context.filesDir, "operation-journal.txt")

    @Synchronized
    fun write(context: Context, journal: OperationJournal) {
        runCatching {
            val target = journalFile(context)
            val tmp = File(context.filesDir, "operation-journal.tmp")
            tmp.writeText(journalEncode(journal))
            if (!tmp.renameTo(target)) {
                target.writeText(journalEncode(journal)); tmp.delete()
            }
        }
    }

    @Synchronized
    fun read(context: Context): OperationJournal? =
        journalDecode(runCatching { journalFile(context).inputStream().use {
            readBounded(it, 1024 * 1024).bytes.toString(Charsets.UTF_8) } }.getOrNull())

    @Synchronized
    fun clear(context: Context) {
        runCatching { journalFile(context).delete() }
    }
}

/** Finished-operation history for the Transfer files screen.
 *  App-private, backup-excluded (contains file names). */
object TransferHistoryStore {
    private fun file(context: Context) = File(context.filesDir, "transfer-history.txt")

    @Synchronized
    fun read(context: Context): List<TransferRecord> =
        transferHistoryDecode(runCatching {
            file(context).inputStream().use {
                readBounded(it, 512 * 1024).bytes.toString(Charsets.UTF_8)
            }
        }.getOrNull())

    @Synchronized
    fun write(context: Context, records: List<TransferRecord>) {
        runCatching {
            val target = file(context)
            val tmp = File(context.filesDir, "transfer-history.tmp")
            tmp.writeText(transferHistoryEncode(records))
            if (!tmp.renameTo(target)) {
                target.writeText(transferHistoryEncode(records)); tmp.delete()
            }
        }
    }
}
