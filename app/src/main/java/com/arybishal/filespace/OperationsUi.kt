package com.arybishal.filespace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Batch B operation UI: compact progress dialog (bytes, %, speed,
 * remaining count, current item, working Cancel) and per-item
 * summary report. Compose haptic feedback only — no VIBRATE
 * permission, no sounds (locks).
 */
@Composable
fun OperationProgressDialog(progress: OpProgress, onCancel: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    var paused by remember(progress.startedAtMs) { mutableStateOf(false) }
    RequestNotificationPermissionOnce()
    // Foreground service for the life of this operation: start on
    // first composition, stop when the dialog leaves (operation
    // done). Pause/cancel flags reset per operation.
    LaunchedEffect(progress.startedAtMs) {
        OpPause.reset(); paused = false
        OpForegroundService.start(context, progress.title)
    }
    LaunchedEffect(progress) {
        OpForegroundService.update(context, progress)
        paused = OpPause.paused
    }
    DisposableEffect(progress.startedAtMs) {
        onDispose {
            OpPause.reset()
            OpForegroundService.stop(context)
        }
    }
    AlertDialog(
        onDismissRequest = { /* cancel is explicit; back does not kill silently */ },
        title = { Text(progress.title + "…") },
        text = {
            Column {
                Text(progress.currentName, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                val pct = progress.percent
                if (pct != null) {
                    LinearProgressIndicator(
                        progress = { pct / 100f },
                        modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Text(buildString {
                    if (pct != null) append("$pct% · ")
                    append(formatSize(progress.doneBytes))
                    if (progress.totalBytes > 0) append(" of ${formatSize(progress.totalBytes)}")
                    if (progress.speedBytesPerSec > 0)
                        append(" · ${formatSize(progress.speedBytesPerSec)}/s")
                    progress.etaSeconds?.let { append(" · about ${it}s left") }
                }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${progress.itemsDone} of ${progress.itemsTotal} item(s) done · " +
                    "${progress.remainingItems} remaining",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (paused && !progress.cancelling) {
                    Spacer(Modifier.height(6.dp))
                    Text("Paused — tap Resume to continue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                if (progress.cancelling) {
                    Spacer(Modifier.height(6.dp))
                    Text("Cancelling — finishing the current step and removing partial copies…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    OpPause.paused = !OpPause.paused
                    paused = OpPause.paused
                    OpForegroundService.update(context, progress)
                },
                enabled = !progress.cancelling,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (paused) "Resume" else "Pause") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    OpPause.paused = false; paused = false
                    onCancel()
                },
                enabled = !progress.cancelling,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (progress.cancelling) "Cancelling…" else "Cancel") }
        },
    )
}

@Composable
fun OperationReportDialog(report: OpReport, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(report.title) },
        text = {
            Column {
                Text(report.summaryLine(), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(report.items) { item ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(
                                when (item.status) {
                                    OpItemStatus.SUCCEEDED -> "Done"
                                    OpItemStatus.SKIPPED -> "Skipped"
                                    OpItemStatus.FAILED -> "Failed"
                                    OpItemStatus.CANCELLED -> "Cancelled"
                                    OpItemStatus.UNKNOWN -> "Unknown"
                                } + " · " + item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = when (item.status) {
                                    OpItemStatus.FAILED, OpItemStatus.UNKNOWN ->
                                        MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            item.reason?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(report.notes) { note ->
                        Text("Note: $note", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("OK")
            }
        },
    )
}
