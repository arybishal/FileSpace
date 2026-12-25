package com.arybishal.filespace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
                if (progress.cancelling) {
                    Spacer(Modifier.height(6.dp))
                    Text("Cancelling — finishing the current step and removing partial copies…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
