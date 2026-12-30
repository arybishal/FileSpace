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

/**
 * Pause/cancel flags shared by the progress dialog, the
 * notification actions and the copy/delete/archive loops
 * (v0.4.0 part C). The dialog resets both when a new operation
 * starts; loops poll via [awaitWhilePaused] so cancel stays
 * responsive while paused.
 */
object OpPause {
    @Volatile var paused: Boolean = false
    @Volatile var cancelRequested: Boolean = false

    fun reset() { paused = false; cancelRequested = false }

    /** Blocks the calling (IO) thread while paused. Returns at
     *  once when cancelled so the loop can abort cleanly. */
    fun awaitWhilePaused(isCancelled: () -> Boolean = { false }) {
        while (paused && !cancelRequested && !isCancelled()) {
            try { Thread.sleep(100) } catch (e: InterruptedException) {
                Thread.currentThread().interrupt(); return
            }
        }
    }
}

/**
 * Foreground service (dataSync) keeping long copy/move/delete
 * operations alive with a progress notification + Pause/Resume
 * and Cancel actions. Wired from OperationProgressDialog:
 * start on first composition of an operation, update on progress,
 * stop on dispose (operation finished). API:
 *   OpForegroundService.start(context, title)
 *   OpForegroundService.update(context, progress)
 *   OpForegroundService.stop(context)
 */
class OpForegroundService : android.app.Service() {
    companion object {
        const val ACTION_START = "com.arybishal.filespace.OP_START"
        const val ACTION_UPDATE = "com.arybishal.filespace.OP_UPDATE"
        const val ACTION_PAUSE_TOGGLE = "com.arybishal.filespace.OP_PAUSE"
        const val ACTION_CANCEL = "com.arybishal.filespace.OP_CANCEL"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PERCENT = "percent"
        private const val CHANNEL_ID = "operations"
        private const val NOTIFICATION_ID = 4102

        @Volatile private var lastUpdateAtMs = 0L

        fun start(context: android.content.Context, title: String) {
            val intent = android.content.Intent(context, OpForegroundService::class.java)
                .setAction(ACTION_START).putExtra(EXTRA_TITLE, title)
            runCatching { context.startForegroundService(intent) }
        }

        fun update(context: android.content.Context, progress: OpProgress) {
            val now = System.currentTimeMillis()
            if (now - lastUpdateAtMs < 500 &&
                progress.itemsDone < progress.itemsTotal) return
            lastUpdateAtMs = now
            val intent = android.content.Intent(context, OpForegroundService::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(EXTRA_TITLE, progress.title)
                .putExtra(EXTRA_TEXT,
                    "${progress.currentName} · ${progress.itemsDone} of " +
                        "${progress.itemsTotal} item(s)" +
                        if (OpPause.paused) " · Paused" else "")
                .putExtra(EXTRA_PERCENT, progress.percent ?: -1)
            // Already foreground: plain startService is enough and
            // avoids foreground-start restrictions on updates.
            runCatching { context.startService(intent) }
        }

        fun stop(context: android.content.Context) {
            runCatching {
                context.stopService(
                    android.content.Intent(context, OpForegroundService::class.java))
            }
        }
    }

    override fun onBind(intent: android.content.Intent?): android.os.IBinder? = null

    override fun onStartCommand(
        intent: android.content.Intent?, flags: Int, startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_PAUSE_TOGGLE -> {
                OpPause.paused = !OpPause.paused
                notifyNow(lastTitle, lastText, lastPercent)
            }
            ACTION_CANCEL -> {
                OpPause.cancelRequested = true
                OpPause.paused = false // unblock loops so cancel lands
                notifyNow(lastTitle, "Cancelling…", lastPercent)
            }
            else -> {
                lastTitle = intent?.getStringExtra(EXTRA_TITLE) ?: lastTitle
                lastText = intent?.getStringExtra(EXTRA_TEXT) ?: lastText
                lastPercent = intent?.getIntExtra(EXTRA_PERCENT, lastPercent)
                    ?: lastPercent
                startForegroundWith(buildNotification())
            }
        }
        return START_NOT_STICKY
    }

    private var lastTitle = "Working"
    private var lastText = ""
    private var lastPercent = -1

    private fun startForegroundWith(notification: android.app.Notification) {
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun notifyNow(title: String, text: String, percent: Int) {
        lastTitle = title; lastText = text; lastPercent = percent
        val nm = getSystemService(android.app.NotificationManager::class.java)
        runCatching { nm?.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): android.app.Notification {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL_ID) == null) {
            nm?.createNotificationChannel(
                android.app.NotificationChannel(CHANNEL_ID, "File operations",
                    android.app.NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Copy, move and delete progress"
                    setShowBadge(false)
                })
        }
        fun actionIntent(action: String, requestCode: Int) =
            android.app.PendingIntent.getService(
                this, requestCode,
                android.content.Intent(this, OpForegroundService::class.java)
                    .setAction(action),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE)
        val openIntent = android.app.PendingIntent.getActivity(
            this, 0,
            android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE)
        val builder = android.app.Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(lastTitle + "…")
            .setContentText(lastText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.app.Notification.Action.Builder(
                if (OpPause.paused) android.R.drawable.ic_media_play
                else android.R.drawable.ic_media_pause,
                if (OpPause.paused) "Resume" else "Pause",
                actionIntent(ACTION_PAUSE_TOGGLE, 1)).build())
            .addAction(android.app.Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "Cancel",
                actionIntent(ACTION_CANCEL, 2)).build())
        if (lastPercent in 0..100) builder.setProgress(100, lastPercent, false)
        else builder.setProgress(0, 0, true)
        return builder.build()
    }
}
