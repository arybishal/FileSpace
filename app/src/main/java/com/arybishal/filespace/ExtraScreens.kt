package com.arybishal.filespace

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.indication
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------- Reference-design shared pieces (user screenshot 2026-12-25) ----------

/**
 * Reference header: top-right black line icons (search, tune, more),
 * then a very large bold title on white. Menu carries Cloud / Storage /
 * Recycle Bin / Transfers / Settings so no feature is lost with the
 * two-tab (Recent / Browse) bottom bar.
 */
@Composable
fun ReferenceHeader(state: AppState, title: String, onTune: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(FsIcons.Search, "Search",
                onClick = { state.openRoute(Route.Search) })
            Spacer(Modifier.width(6.dp))
            GlassIconButton(FsIcons.Tune, "Sort and view options", onClick = onTune)
            Spacer(Modifier.width(6.dp))
            Box {
                GlassIconButton(FsIcons.More, "More", onClick = { menuOpen = true })
                // Reference menu (user screenshot 2026-12-25): rounded
                // card, plain compact rows, exact order FTP / Transfer
                // files / Storage / Clean up / Settings, then Cloud and
                // Recycle Bin kept reachable below a divider.
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(
                        GlassTokens.DialogAlpha, LocalGlassConfig.current.enabled)),
                    modifier = Modifier.widthIn(min = 220.dp),
                ) {
                    @Composable
                    fun menuRow(label: String, route: Route) {
                        DropdownMenuItem(
                            text = { Text(label, fontSize = 16.sp) },
                            contentPadding = PaddingValues(
                                horizontal = 20.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 52.dp),
                            onClick = { menuOpen = false; state.openRoute(route) })
                    }
                    menuRow("FTP", Route.Ftp)
                    menuRow("Transfer files", Route.Transfers)
                    menuRow("Storage", Route.Storage)
                    menuRow("Clean up", Route.Cleanup)
                    menuRow("Settings", Route.Settings)
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant)
                    menuRow("Cloud", Route.Cloud)
                    menuRow("Recycle Bin", Route.RecycleBin)
                    menuRow(tr(state.settings.language, "Vault", "Vault"),
                        Route.Vault)
                }
            }
        }
        Text(title, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 2.dp))
    }
}

/** Reference category tile (v0.1.3 equal compact grid): every tile
 *  fills its grid column and is exactly 64dp tall, so Docs (no count
 *  line) is the same size as Images/Videos/Music. Root cause of the
 *  uneven v0.1.2 tiles: the card sized to its content inside a
 *  weighted Box instead of filling it. */
@Composable
fun CategoryCard(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                 color: Color, count: Int?, locked: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val animate = rememberAnimationsEnabled()
    val scale by animateFloatAsState(
        if (pressed && animate) 0.98f else 1f,
        tween(if (animate) 120 else 0), label = "tilePress")
    Row(
        Modifier.fillMaxWidth().height(64.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .glassTint(RoundedCornerShape(18.dp), GlassTokens.CardAlpha)
            .clickable(interactionSource = interaction, indication = ripple(), onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(color),
            contentAlignment = Alignment.Center) {
            Icon(if (locked) FsIcons.Lock else icon, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            // Count line always reserved: identical height with/without.
            Text(
                when {
                    count != null -> "$count items"
                    locked -> "Locked"
                    else -> " "
                },
                fontSize = 12.sp, lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

fun categoryCardStyle(key: String): Triple<String, androidx.compose.ui.graphics.vector.ImageVector, Color> =
    when (key) {
        "documents" -> Triple("Docs", FsIcons.Doc, kindColor(FileKind.DOCUMENT))
        "images" -> Triple("Images", FsIcons.Image, kindColor(FileKind.IMAGE))
        "videos" -> Triple("Videos", FsIcons.Video, kindColor(FileKind.VIDEO))
        "audio" -> Triple("Music", FsIcons.Audio, kindColor(FileKind.AUDIO))
        "downloads" -> Triple("Downloads", FsIcons.Download, Color(0xFF0E9F6E))
        "apks" -> Triple("APKs", FsIcons.Android, Color(0xFF1B7A43))
        "archives" -> Triple("Archives", FsIcons.Archive, Color(0xFF546E7A))
        "large" -> Triple("Large files", FsIcons.Chart, Color(0xFF3949AB))
        else -> Triple(key, FsIcons.Folder, kindColor(FileKind.FOLDER))
    }

/** SAF folder adder; [androidData] aims the picker at Android/data. */
@Composable
fun rememberSafAdder(state: AppState): (Boolean) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            val label = FileEngine.queryDisplayName(context, uri)
                ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
                ?: "Added folder"
            if (state.safPlaces.none { it.first == uri.toString() }) {
                val newList = state.safPlaces + (uri.toString() to label)
                state.safPlaces = newList
                state.scope.launch { state.store.saveSafPlaces(newList) }
            }
            state.snackbar("Added folder: $label")
        }
    }
    return { androidData ->
        val initial = if (androidData) runCatching {
            DocumentsContract.buildTreeDocumentUri(
                "com.android.externalstorage.documents", "primary:Android/data")
        }.getOrNull() else null
        runCatching { launcher.launch(initial) }
            .onFailure { runCatching { launcher.launch(null) } }
    }
}

fun openAllFilesSettings(context: android.content.Context) {
    if (Build.VERSION.SDK_INT >= 30) {
        runCatching {
            context.startActivity(Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

// ---------- Delete dialog shared by browser / preview / recent / category ----------

/**
 * Delete confirmation that tells the truth per item: trashable items go
 * to the Recycle Bin (permanent after 7 days); non-trashable items are
 * permanently deleted only after this explicit confirmation, and the
 * copy says they will NOT go to the bin. A failed trash move leaves the
 * original file untouched.
 */
@Composable
fun DeleteItemsDialog(state: AppState, items: List<FsItem>, onDismiss: () -> Unit,
                      onDone: () -> Unit) {
    val context = LocalContext.current
    val trashable = items.filter { isTrashable(it) }
    val permanent = items.filterNot { isTrashable(it) }
    var busy by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // MediaStore-owned items: system delete-consent flow (API 30+).
    var pendingMedia by remember { mutableStateOf<List<FsItem>>(emptyList()) }
    var pendingResults by remember { mutableStateOf<List<OpItemResult>>(emptyList()) }
    var pendingTrashed by remember { mutableStateOf<List<TrashEntry>>(emptyList()) }
    fun offerUndo(entries: List<TrashEntry>) {
        if (entries.isEmpty()) return
        state.snackbarWithAction(
            "Moved ${entries.size} item(s) to Recycle Bin", "Undo") {
            state.scope.launch {
                val restored = withContext(Dispatchers.IO) {
                    entries.count {
                        Trash.restore(context, it, ConflictAction.KEEP_BOTH) ==
                            Trash.RestoreResult.RESTORED
                    }
                }
                state.snackbar(if (restored == entries.size)
                    "Restored $restored item(s)"
                else "Restored $restored of ${entries.size} item(s) — " +
                    "the rest are still in the Recycle Bin")
                state.resumeTick++
            }
        }
    }
    val deleteRequestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val done = result.resultCode == Activity.RESULT_OK
        val mediaResults = pendingMedia.map { item ->
            if (done) OpItemResult(item.name, OpItemStatus.SUCCEEDED, "deleted permanently")
            else OpItemResult(item.name, OpItemStatus.SKIPPED,
                "system delete consent was declined — nothing was deleted")
        }
        state.scope.launch {
            withContext(Dispatchers.IO) { mediaResults.forEach { state.journalItemResult(it) } }
            state.finishOperation(
                OpReport("Delete", pendingResults + mediaResults),
                "Deleted ${pendingMedia.size} item(s) permanently",
                suppressSnackbar = pendingTrashed.isNotEmpty())
            offerUndo(pendingTrashed)
        }
        pendingMedia = emptyList(); pendingResults = emptyList()
        pendingTrashed = emptyList()
        items.forEach { state.invalidateItemCaches(it.id) }
        onDone()
    }

    fun runDelete() {
        if (state.operationRunning) {
            state.snackbar("Another operation is already running — cancel it first.")
            return
        }
        haptics.performHapticFeedback(
            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        busy = true
        state.scope.launch {
            val results = mutableListOf<OpItemResult>()
            val trashedEntries = mutableListOf<TrashEntry>()
            val notes = mutableListOf<String>()
            var cancelled = false
            withContext(Dispatchers.IO) {
                state.beginOperation("Deleting", items.map {
                    JournalItem(it.name, it.id,
                        if (isTrashable(it)) "Recycle Bin" else "permanent delete")
                })
                val totalBytes = items.sumOf { FileEngine.itemSizeInfo(context, it).first ?: 0L }
                var doneBytes = 0L; var itemsDone = 0
                val started = System.currentTimeMillis()
                fun emit(name: String) = state.updateProgress(OpProgress(
                    "Deleting", doneBytes, totalBytes, name, itemsDone, items.size, started))
                for (item in trashable) {
                    if (state.opCancelRequested) {
                        cancelled = true
                        val r = OpItemResult(item.name, OpItemStatus.CANCELLED,
                            "cancelled before it started — left untouched")
                        results.add(r); state.journalItemResult(r); itemsDone++; continue
                    }
                    state.journalItemStarted(item.name); emit(item.name)
                    val base = doneBytes
                    val entry = Trash.moveToTrash(context, item,
                        isCancelled = { state.opCancelRequested },
                        onBytes = { n -> doneBytes = base + n; emit(item.name) })
                    val r = when {
                        entry != null -> OpItemResult(item.name, OpItemStatus.SUCCEEDED,
                            "in Recycle Bin — kept " +
                            binRetentionLabel(state.settings.binRetentionDays))
                        state.opCancelRequested -> {
                            cancelled = true
                            OpItemResult(item.name, OpItemStatus.CANCELLED,
                                "cancelled — original left untouched, partial bin copy removed")
                        }
                        else -> OpItemResult(item.name, OpItemStatus.FAILED,
                            "could not move to Recycle Bin — left untouched")
                    }
                    if (entry != null) {
                        doneBytes = base + entry.size
                        trashedEntries.add(entry)
                    }
                    results.add(r); state.journalItemResult(r); itemsDone++; emit(item.name)
                }
                val pathPermanent = permanent.filterNot { it.id.startsWith("content://") }
                if (pathPermanent.isNotEmpty()) {
                    val r = FileEngine.delete(context, pathPermanent,
                        onProgress = { state.updateProgress(it) },
                        isCancelled = { state.opCancelRequested },
                        onItemStart = { state.journalItemStarted(it.name) },
                        onItemResult = { state.journalItemResult(it) })
                    results.addAll(r.items)
                    if (r.cancelled) cancelled = true
                }
            }
            val media = permanent.filter { it.id.startsWith("content://") }
            if (media.isNotEmpty() && Build.VERSION.SDK_INT >= 30 && !state.opCancelRequested) {
                pendingMedia = media; pendingResults = results
                pendingTrashed = trashedEntries.toList()
                val pending = runCatching {
                    MediaStore.createDeleteRequest(
                        context.contentResolver, media.map { Uri.parse(it.id) })
                }.getOrNull()
                if (pending != null) {
                    // Progress dialog closes; system consent takes over.
                    state.opProgress = null
                    deleteRequestLauncher.launch(
                        IntentSenderRequest.Builder(pending.intentSender).build())
                    busy = false
                    return@launch
                }
            } else if (media.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    for (item in media) {
                        state.journalItemStarted(item.name)
                        val ok = !state.opCancelRequested && runCatching {
                            context.contentResolver.delete(Uri.parse(item.id), null, null)
                        }.getOrDefault(0) > 0
                        val r = when {
                            ok -> OpItemResult(item.name, OpItemStatus.SUCCEEDED,
                                "deleted permanently")
                            state.opCancelRequested -> OpItemResult(item.name,
                                OpItemStatus.CANCELLED, "cancelled before it started")
                            else -> OpItemResult(item.name, OpItemStatus.FAILED,
                                "Android would not delete this item from here")
                        }
                        results.add(r); state.journalItemResult(r)
                    }
                }
            }
            busy = false
            val trashed = results.count {
                it.status == OpItemStatus.SUCCEEDED && it.reason?.startsWith("in Recycle") == true }
            items.forEach { state.invalidateItemCaches(it.id) }
            val report = OpReport("Delete", results, notes, cancelled)
            state.finishOperation(
                report,
                if (trashed > 0 && trashed == results.size)
                    "Moved $trashed item(s) to Recycle Bin — kept " +
                        binRetentionLabel(state.settings.binRetentionDays)
                else "Deleted ${results.count { it.status == OpItemStatus.SUCCEEDED }} item(s)",
                suppressSnackbar = trashedEntries.isNotEmpty() &&
                    !report.needsReport)
            if (!report.needsReport) offerUndo(trashedEntries.toList())
            onDone()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(when {
                permanent.isEmpty() -> "Move to Recycle Bin?"
                trashable.isEmpty() -> "Delete permanently?"
                else -> "Delete ${items.size} item(s)?"
            })
        },
        text = {
            Column {
                if (trashable.isNotEmpty()) Text(
                    "${trashable.size} item(s) will move to the Recycle Bin and be " +
                    "kept ${binRetentionLabel(state.settings.binRetentionDays)}. " +
                    "You can restore them from the bin until then, or tap Undo " +
                    "right after deleting.",
                    style = MaterialTheme.typography.bodyMedium)
                if (permanent.isNotEmpty()) {
                    if (trashable.isNotEmpty()) Spacer(Modifier.height(10.dp))
                    Text(
                        "${permanent.size} item(s) cannot go to the Recycle Bin " +
                        "(Android protects them or another app owns them). Deleting them " +
                        "is permanent and cannot be undone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(10.dp))
                val knownBytes = items.mapNotNull { it.size }.sum()
                if (knownBytes > 0) Text(
                    "Total size: ${formatSize(knownBytes)}" +
                    if (items.any { it.size == null }) " (folders counted when moved)" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(items.take(5).joinToString("\n") { "• ${it.name}" } +
                    if (items.size > 5) "\n• …and ${items.size - 5} more" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(onClick = { runDelete() }, enabled = !busy,
                colors = if (permanent.isEmpty()) ButtonDefaults.buttonColors()
                    else ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(when {
                    permanent.isEmpty() -> "Move to Recycle Bin"
                    trashable.isEmpty() -> "Delete permanently"
                    else -> "Trash ${trashable.size}, delete ${permanent.size} permanently"
                })
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}


/** Real Add-to-album: copy bytes into DCIM/<album> keep-both naming,
 *  media-scan so Gallery/Albums sees it. Returns user message. */
fun addItemsToAlbum(context: android.content.Context, items: List<FsItem>,
                    albumLabel: String): String {
    val album = safeAlbumName(albumLabel)
    val dir = File(android.os.Environment.getExternalStoragePublicDirectory(
        android.os.Environment.DIRECTORY_DCIM), album).apply { mkdirs() }
    var ok = 0; val failed = mutableListOf<String>()
    for (item in items) {
        runCatching {
            var dst = File(dir, item.name)
            if (dst.exists()) {
                val base = item.name.substringBeforeLast('.', item.name)
                val ext = item.name.substringAfterLast('.', "")
                var n = 1
                do { dst = File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext"); n++ }
                while (dst.exists())
            }
            if (item.id.startsWith("content://")) {
                FileEngine.openInput(context, item)?.use { input ->
                    dst.outputStream().use { input.copyTo(it) } }
                    ?: error("cannot open")
            } else File(item.id).copyTo(dst)
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(dst.absolutePath), null, null)
            ok++
        }.onFailure { failed.add(item.name) }
    }
    return when {
        failed.isEmpty() -> "Added $ok item(s) to album $album"
        ok == 0 -> "Add to album failed for ${failed.size} item(s)"
        else -> "Added $ok to album $album; ${failed.size} failed"
    }
}

/** Long-press / overflow action sheet shared by Recent + Category + Gallery. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemActionSheet(state: AppState, item: FsItem, siblings: List<FsItem>,
                    onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var compressOpen by remember { mutableStateOf(false) }
    var hideOpen by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            ActionRow(FsIcons.Play, "Open") {
                onDismiss(); state.openItem(item, siblings)
            }
            ActionRow(FsIcons.OpenWith, "Open with") {
                onDismiss(); openWithPublic(context, item)?.let { state.snackbar(it) }
            }
            ActionRow(FsIcons.Share, "Share") {
                onDismiss()
                runCatching { shareItemsPublic(context, listOf(item)) }
                    .onFailure { state.snackbar("Share failed: ${it.message}") }
            }
            ActionRow(FsIcons.Copy, "Copy") {
                onDismiss()
                state.clipboard = listOf(item); state.clipboardMove = false
                state.snackbar("Copied — open a folder in Browse and tap Paste")
            }
            ActionRow(FsIcons.Move, "Move") {
                onDismiss()
                state.clipboard = listOf(item); state.clipboardMove = true
                state.snackbar("Cut — open a folder in Browse and tap Paste")
            }
            ActionRow(FsIcons.Gallery, "Add to album") {
                onDismiss()
                state.scope.launch {
                    val msg = withContext(Dispatchers.IO) {
                        addItemsToAlbum(context, listOf(item), "FileSpace") }
                    state.snackbar(msg); onChanged()
                }
            }
            ActionRow(if (state.isBookmarked(item)) FsIcons.Heart else FsIcons.HeartBorder,
                if (state.isBookmarked(item)) "Remove from favorites" else "Add to favorites") {
                onDismiss(); state.toggleBookmark(item)
            }
            if (isZipItem(item)) ActionRow(FsIcons.ArchiveBox, "Extract") {
                onDismiss(); state.openItem(item, siblings)
            }
            ActionRow(FsIcons.Archive, "Compress to ZIP") { compressOpen = true }
            ActionRow(FsIcons.Edit, "Rename") { renameOpen = true }
            ActionRow(FsIcons.Eye,
                if (item.name.startsWith(".")) "Unhide" else "Hide") {
                hideOpen = true
            }
            ActionRow(FsIcons.Plus, "Add to home screen") {
                onDismiss(); addHomeShortcut(state, item)
            }
            ActionRow(FsIcons.Info, "Properties") { showProperties = true }
            HorizontalDivider()
            ActionRow(FsIcons.Trash,
                if (isTrashable(item)) "Move to Recycle Bin" else "Delete permanently",
                destructive = true) { confirmDelete = true }
        }
    }
    if (renameOpen) {
        RenameItemDialog(state, item,
            existingNames = siblings.map { it.name }.toSet(),
            onDismiss = { renameOpen = false },
            onRenamed = { renameOpen = false; onDismiss(); onChanged() })
    }
    if (compressOpen) {
        CompressDialog(state, listOf(item),
            destDir = if (item.id.startsWith("content://")) null
                      else java.io.File(item.id).parentFile,
            onDismiss = { compressOpen = false },
            onDone = { compressOpen = false; onDismiss(); onChanged() })
    }
    if (hideOpen) {
        HideUnhideDialog(state, listOf(item),
            onDismiss = { hideOpen = false },
            onDone = { hideOpen = false; onDismiss(); onChanged() })
    }
    if (showProperties) PropertiesSheet(state, item) { showProperties = false }
    if (confirmDelete) {
        DeleteItemsDialog(state, listOf(item),
            onDismiss = { confirmDelete = false },
            onDone = { confirmDelete = false; onDismiss(); onChanged() })
    }
}

// ---------- Recent tab (Home): newest device files first ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentHomeScreen(state: AppState) {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf<List<VolumeInfo>>(emptyList()) }
    var recent by remember { mutableStateOf(state.recentCache) }
    var binCount by remember { mutableStateOf(0) }
    var binSize by remember { mutableStateOf(0L) }
    var mediaGranted by remember { mutableStateOf(hasMediaPermission(context)) }
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val sel = rememberSelectionState()
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        mediaGranted = hasMediaPermission(context)
    }
    // Reload on first show and every foreground resume, so a file just
    // added to the device appears first without restarting the app.
    LaunchedEffect(state.resumeTick, mediaGranted) {
        val job = coroutineContext[Job]
        val cancelled = { job?.isActive != true }
        withContext(Dispatchers.IO) {
            volumes = FileEngine.volumes(context)
            recent = FileEngine.recentFiles(context, limit = 10,
                isCancelled = cancelled)
            state.recentCache = recent
            val entries = Trash.entries(context)
            binCount = entries.size; binSize = entries.sumOf { it.size }
        }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        ReferenceHeader(state, tr(state.settings.language, "Recent", "Recent")) { state.openRoute(Route.Settings) }
        SelectionHeader(sel, (recent ?: emptyList()).filter { sel.isSelected(it.id) },
            (recent ?: emptyList()).map { it.id })
        val recentLs = state.listState("recent-home")
        TrackScrollAnchor(state, "recent-home", recentLs,
            (recent ?: emptyList()).map { it.id },
            headerCount = if (mediaGranted) 2 else 3)
        PullToRefreshBox(isRefreshing = refreshing,
            onRefresh = {
                refreshing = true; state.resumeTick++
                state.scope.launch {
                    kotlinx.coroutines.delay(700); refreshing = false
                }
            },
            modifier = Modifier.weight(1f)) {
        LazyColumn(state = recentLs, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 132.dp)) {
            item {
                val main = volumes.firstOrNull()
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
                        .clickable { state.openRoute(Route.Storage) },
                    shape = RoundedCornerShape(18.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(
                            alpha = glassTintAlpha(GlassTokens.CardAlpha,
                                LocalGlassConfig.current.enabled))),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        if (main == null) {
                            Text("Storage", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("Calculating…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(main.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text("${formatSize(main.used)} used of ${formatSize(main.total)}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(formatSize(main.free) + " free", fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(12.dp))
                            val usedFrac = if (main.total > 0) main.used.toFloat() / main.total else 0f
                            SegmentedBar(listOf(
                                usedFrac to MaterialTheme.colorScheme.onSurface,
                                (1f - usedFrac) to MaterialTheme.colorScheme.surfaceVariant,
                            ))
                        }
                    }
                }
            }
            item { SectionHeader("Recent files", "See all") { state.openRoute(Route.RecentAll) } }
            if (!mediaGranted) {
                item {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(GlassTokens.CardAlpha,
                                    LocalGlassConfig.current.enabled)))) {
                        Column(Modifier.padding(18.dp)) {
                            Text("See the newest files on this device",
                                fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("Allow media access and the latest photo, video, download " +
                                "or document you add will show here first.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { permLauncher.launch(mediaPermissions()) },
                                modifier = Modifier.heightIn(min = 48.dp)) { Text("Allow media access") }
                        }
                    }
                }
            }
            val list = recent
            when {
                list == null -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                list.isEmpty() -> item {
                    Text("No recent files found yet. Download or add a file and it will appear here first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                else -> items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, list) },
                        onLongPress = { sel.longPress(item.id, list.map { it.id }) },
                        onOverflow = { actionItem = item })
                }
            }
            item { SectionHeader("Recycle Bin") }
            item {
                SettingsRow(FsIcons.Trash, "Recycle Bin",
                    if (binCount == 0) "Empty — deleted files stay here " +
                        binRetentionLabel(state.settings.binRetentionDays)
                    else "$binCount item(s) · ${formatSize(binSize)} · kept " +
                        binRetentionLabel(state.settings.binRetentionDays),
                    onClick = { state.openRoute(Route.RecycleBin) })
            }
            if (state.bookmarks.isNotEmpty()) {
                item { SectionHeader("Bookmarks", "See all") { state.openRoute(Route.AllBookmarks) } }
                items(state.bookmarks.take(5)) { b ->
                    SettingsRow(FsIcons.Bookmark, b.label, if (b.isFolder) "Folder" else "File",
                        onClick = {
                            state.openItem(FsItem(b.itemId, b.label, b.isFolder, placeId = b.placeId),
                                state.bookmarks.map {
                                    FsItem(it.itemId, it.label, it.isFolder, placeId = it.placeId) })
                        })
                }
            }
            if (state.recents.isNotEmpty()) {
                item { SectionHeader("Opened in FileSpace", "See all") { state.openRoute(Route.AllRecents) } }
                items(state.recents.take(5)) { r ->
                    SettingsRow(
                        if (r.isFolder) FsIcons.Folder else FsIcons.forKind(kindOf(r.name, null, false)),
                        r.name, formatDate(r.openedAt),
                        onClick = {
                            state.openItem(FsItem(r.itemId, r.name, r.isFolder, placeId = r.placeId),
                                state.recents.map {
                                    FsItem(it.itemId, it.name, it.isFolder, placeId = it.placeId) })
                        })
                }
            }
        }
        }
    }
    Box(Modifier.align(Alignment.BottomCenter)) {
        SelectionActions(state, sel,
            (recent ?: emptyList()).filter { sel.isSelected(it.id) },
            (recent ?: emptyList()).map { it.id },
            onChanged = { state.resumeTick++ })
    }
    }
    actionItem?.let { item ->
        ItemActionSheet(state, item, recent ?: emptyList(),
            onDismiss = { actionItem = null },
            onChanged = { state.resumeTick++ })
    }
}

/** Full device-recent list, newest first (See all from Recent tab). */
@Composable
fun RecentAllScreen(state: AppState) {
    val context = LocalContext.current
    var recent by remember { mutableStateOf(state.recentAllCache) }
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    val sel = rememberSelectionState()
    LaunchedEffect(state.resumeTick) {
        val job = coroutineContext[Job]
        recent = withContext(Dispatchers.IO) {
            FileEngine.recentFiles(context, limit = 300,
                isCancelled = { job?.isActive != true }) }
        ensureActive()
        state.recentAllCache = recent
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Recent files", subtitle = "Newest added to this device first",
            onBack = state.goBack)
        val list = recent
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> EmptyState("No recent files",
                "Allow media access in Settings, then download or add a file — " +
                "it will appear here first.")
            else -> {
                SelectionHeader(sel, list.filter { sel.isSelected(it.id) }, list.map { it.id })
                val ls = state.listState("recent-all")
                TrackScrollAnchor(state, "recent-all", ls, list.map { it.id })
                LazyColumn(state = ls, modifier = Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, list) },
                        onLongPress = { sel.longPress(item.id, list.map { it.id }) },
                        onOverflow = { actionItem = item })
                }
                }
            }
        }
    }
    Box(Modifier.align(Alignment.BottomCenter)) {
        SelectionActions(state, sel,
            (recent ?: emptyList()).filter { sel.isSelected(it.id) },
            (recent ?: emptyList()).map { it.id },
            onChanged = { state.resumeTick++ })
    }
    }
    actionItem?.let { item ->
        ItemActionSheet(state, item, recent ?: emptyList(),
            onDismiss = { actionItem = null },
            onChanged = { state.resumeTick++ })
    }
}

// ---------- Browse tab: exact reference layout ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(state: AppState) {
    val context = LocalContext.current
    val addFolder = rememberSafAdder(state)
    var expanded by remember { mutableStateOf(false) }
    var counts by remember { mutableStateOf(state.browseCountsCache) }
    var mediaGranted by remember { mutableStateOf(hasMediaPermission(context)) }
    var rootItems by remember { mutableStateOf(state.browseCache) }
    var rootError by remember { mutableStateOf<String?>(null) }
    var binCount by remember { mutableStateOf(0) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    val sel = rememberSelectionState()
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        mediaGranted = hasMediaPermission(context)
    }
    val internalRoot = remember { FileEngine.internalRoot() }
    // Per-folder prefs for the internal root (same store Browser uses).
    val rootPrefs = state.prefsFor(internalRoot.absolutePath)
    val sortKey = rootPrefs.sortKey
    val ascending = rootPrefs.ascending
    LaunchedEffect(state.resumeTick, mediaGranted, sortKey, ascending) {
        withContext(Dispatchers.IO) {
            counts = FileEngine.categories.associate {
                it.key to FileEngine.categoryCount(context, it.key)
            }
            state.browseCountsCache = counts
            when (val r = FileEngine.listPath("internal", internalRoot.absolutePath)) {
                is ListResult.Ok -> {
                    rootItems = sortItems(
                        filterItems(r.items, state.settings.showHidden, null),
                        FolderPrefs(sortKey, ascending, foldersFirst = true))
                    state.browseCache = rootItems
                    rootError = null
                }
                is ListResult.PermissionDenied -> {
                    if (state.browseCache == null) rootItems = emptyList()
                    rootError = r.reason
                }
                is ListResult.Error -> {
                    if (state.browseCache == null) rootItems = emptyList()
                    rootError = r.message
                }
            }
            binCount = Trash.entries(context).size
            // Child counts lazily, after the list is shown (Batch D).
            val root = rootItems
            if (root != null) {
                FileEngine.fillChildCounts(root) { updates ->
                    state.scope.launch {
                        val current = rootItems ?: return@launch
                        val merged = current.map { item ->
                            updates[item.id]?.let {
                                item.copy(childCount = it) } ?: item
                        }
                        rootItems = merged
                        state.browseCache = merged
                    }
                }
            }
        }
    }
    val firstKeys = listOf("documents", "images", "videos", "audio")
    val moreKeys = listOf("downloads", "apks", "archives", "large")
    val shownKeys = if (expanded) firstKeys + moreKeys else firstKeys

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        ReferenceHeader(state, tr(state.settings.language, "Browse", "Browse")) { showSortSheet = true }
        SelectionHeader(sel, (rootItems ?: emptyList()).filter { sel.isSelected(it.id) },
            (rootItems ?: emptyList()).map { it.id })
        val browseLs = state.listState("browse")
        TrackScrollAnchor(state, "browse", browseLs,
            (rootItems ?: emptyList()).map { it.id }, headerCount = 3)
        PullToRefreshBox(isRefreshing = refreshing,
            onRefresh = {
                refreshing = true; state.resumeTick++
                state.scope.launch {
                    kotlinx.coroutines.delay(700); refreshing = false
                }
            },
            modifier = Modifier.weight(1f)) {
        LazyColumn(state = browseLs, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 132.dp)) {
            item {
                SectionHeader("Type", if (expanded) "Less" else "More") { expanded = !expanded }
            }
            item {
                Column(
                    Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    shownKeys.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { key ->
                                val (label, icon, color) = categoryCardStyle(key)
                                val locked = !mediaGranted && key in setOf("images", "videos", "audio")
                                Box(Modifier.weight(1f)) {
                                    CategoryCard(label, icon, color, counts[key], locked) {
                                        if (locked) permLauncher.launch(mediaPermissions())
                                        else FileEngine.categories.firstOrNull { it.key == key }
                                            ?.let { state.openRoute(Route.Category(it)) }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 18.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Internal storage", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { showNewFolder = true }, modifier = Modifier.size(48.dp)) {
                        Icon(FsIcons.CreateNewFolder, contentDescription = "New folder",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp))
                    }
                }
            }
            val list = rootItems
            when {
                list == null -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                rootError != null -> item {
                    Text(
                        "Folder access is off — turn on All-files access in " +
                        "Settings, or add a folder below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                list.isEmpty() -> item {
                    Text("Internal storage is empty.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                else -> items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, list) },
                        onLongPress = { sel.longPress(item.id, list.map { it.id }) },
                        onOverflow = { actionItem = item })
                }
            }
            item { SectionHeader("Places") }
            items(state.places().filterNot { it.id == "internal" }) { place ->
                SettingsRow(
                    icon = when (place.kind) {
                        PlaceKind.INTERNAL -> FsIcons.Phone
                        PlaceKind.VOLUME -> if (place.removable) FsIcons.SdCard else FsIcons.Storage
                        PlaceKind.SAF -> FsIcons.FolderOpen
                        PlaceKind.CATEGORY -> FsIcons.Folder
                    },
                    title = place.label,
                    subtitle = when {
                        !place.available -> "Not available — USB/OTG device removed?"
                        place.kind == PlaceKind.SAF -> "USB / OTG / added folder — copy/move to Internal inside"
                        place.removable -> "Removable storage (USB / OTG / SD)"
                        else -> place.rootRef
                    },
                    onClick = { state.openRoute(Route.Browser(place, place.rootRef, place.label)) },
                    trailing = if (place.kind == PlaceKind.SAF) {
                        {
                            IconButton(onClick = {
                                val newList = state.safPlaces.filterNot { it.first == place.rootRef }
                                state.safPlaces = newList
                                state.scope.launch { state.store.saveSafPlaces(newList) }
                                state.snackbar("Removed ${place.label} (files untouched)")
                            }, modifier = Modifier.size(48.dp)) {
                                Icon(FsIcons.Close, contentDescription = "Remove ${place.label}")
                            }
                        }
                    } else null,
                )
            }
            item {
                Spacer(Modifier.height(14.dp))
                Button(onClick = { addFolder(false) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 52.dp)) {
                    Icon(FsIcons.Plus, null); Spacer(Modifier.width(8.dp))
                    Text("Add USB / OTG / SD storage")
                }
            }
            if (state.places().any { it.removable || it.kind == PlaceKind.SAF }) {
                item { RemovableGuidanceText() }
            }
            item {
                // No access card here (asked once at setup; Settings shows
                // status). Only the compact SAF app-folder entry remains.
                TextButton(onClick = { addFolder(true) },
                    modifier = Modifier.padding(horizontal = 8.dp)
                        .heightIn(min = 48.dp)) {
                    Icon(FsIcons.Android, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add an app folder (Android/data)", maxLines = 1)
                }
            }
            item { SectionHeader("Recycle Bin") }
            item {
                SettingsRow(FsIcons.Trash, "Recycle Bin",
                    if (binCount == 0) "Empty — deleted files stay here " +
                        binRetentionLabel(state.settings.binRetentionDays)
                    else "$binCount item(s) · kept " +
                        binRetentionLabel(state.settings.binRetentionDays),
                    onClick = { state.openRoute(Route.RecycleBin) })
            }
            if (state.bookmarks.isNotEmpty()) {
                item { SectionHeader("Favorites", "See all") {
                    state.openRoute(Route.AllBookmarks) } }
                items(state.bookmarks.take(5), key = { "fav:" + it.itemId }) { b ->
                    SettingsRow(FsIcons.Star, b.label,
                        if (b.isFolder) "Folder" else "File",
                        onClick = {
                            state.openItem(
                                FsItem(b.itemId, b.label, b.isFolder,
                                    placeId = b.placeId),
                                state.bookmarks.map {
                                    FsItem(it.itemId, it.label, it.isFolder,
                                        placeId = it.placeId) })
                        })
                }
            }
        }
        }
    }
    Box(Modifier.align(Alignment.BottomCenter)) {
        SelectionActions(state, sel,
            (rootItems ?: emptyList()).filter { sel.isSelected(it.id) },
            (rootItems ?: emptyList()).map { it.id },
            onChanged = { state.resumeTick++ })
    }
    }
    actionItem?.let { item ->
        ItemActionSheet(state, item, rootItems ?: emptyList(),
            onDismiss = { actionItem = null },
            onChanged = { state.resumeTick++ })
    }
    if (showSortSheet) {
        ModalBottomSheet(onDismissRequest = { showSortSheet = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("Sort internal storage", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                listOf(
                    "Name A→Z" to (SortKey.NAME to true), "Name Z→A" to (SortKey.NAME to false),
                    "Size small→big" to (SortKey.SIZE to true), "Size big→small" to (SortKey.SIZE to false),
                    "Date old→new" to (SortKey.DATE to true), "Date new→old" to (SortKey.DATE to false),
                ).forEach { (label, pair) ->
                    ActionRow(
                        if (sortKey == pair.first && ascending == pair.second)
                            FsIcons.Check else FsIcons.Sort, label) {
                        state.savePrefs(internalRoot.absolutePath,
                            rootPrefs.copy(sortKey = pair.first,
                                ascending = pair.second))
                        showSortSheet = false
                    }
                }
                HorizontalDivider()
                ActionRow(FsIcons.Settings, "All settings") {
                    showSortSheet = false; state.openRoute(Route.Settings)
                }
            }
        }
    }
    if (showNewFolder) {
        var name by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("New folder") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it; error = null },
                    label = { Text("Folder name") }, singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    val existing = rootItems?.map { it.name }?.toSet() ?: emptySet()
                    val err = validateName(name, existing)
                    if (err != null) { error = err; return@Button }
                    state.scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            val dest = FileEngine.Dest.Path(internalRoot)
                            val r = FileEngine.createFolder(dest, name.trim())
                            if (r == null) FileEngine.scanCreated(context, dest, name.trim())
                            r
                        }
                        if (result == null) {
                            showNewFolder = false
                            state.snackbar("Created folder ${name.trim()}")
                            state.resumeTick++
                        } else error = result
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolder = false }) { Text("Cancel") }
            },
        )
    }
}

// ---------- Recycle Bin screen ----------

@Composable
fun RecycleBinScreen(state: AppState) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<TrashEntry>?>(null) }
    var binDirPath by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmPermanent by remember { mutableStateOf<Set<String>?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var restoreConflict by remember { mutableStateOf<List<TrashEntry>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun reload() {
        state.scope.launch {
            entries = withContext(Dispatchers.IO) {
                Trash.recoverOrphans(context)
                purgeBinWithRetention(context, state.settings.binRetentionDays)
                // binDir does mkdirs/.nomedia IO: resolved here once,
                // never per bin row in composition (Batch C).
                binDirPath = Trash.binDir(context).absolutePath
                Trash.entries(context)
            }
        }
    }
    LaunchedEffect(Unit) { reload() }

    fun restore(list: List<TrashEntry>, conflict: ConflictAction) {
        if (state.operationRunning) {
            state.snackbar("Another operation is already running — cancel it first.")
            return
        }
        busy = true
        state.scope.launch {
            val results = mutableListOf<OpItemResult>()
            val notes = mutableListOf<String>()
            var cancelled = false
            withContext(Dispatchers.IO) {
                state.beginOperation("Restoring", list.map {
                    JournalItem(it.name, "Recycle Bin",
                        it.originalPath ?: it.originalParentUri ?: "Download")
                })
                val totalBytes = list.sumOf { it.size }
                var doneBytes = 0L; var itemsDone = 0
                val started = System.currentTimeMillis()
                fun emit(name: String) = state.updateProgress(OpProgress(
                    "Restoring", doneBytes, totalBytes, name, itemsDone, list.size, started))
                for (e in list) {
                    if (state.opCancelRequested) {
                        cancelled = true
                        val r = OpItemResult(e.name, OpItemStatus.CANCELLED,
                            "cancelled before it started — still in the bin")
                        results.add(r); state.journalItemResult(r); itemsDone++; continue
                    }
                    state.journalItemStarted(e.name); emit(e.name)
                    var fallbackNote: String? = null
                    val base = doneBytes
                    val outcome = Trash.restore(context, e, conflict,
                        onFallback = { fallbackNote = it },
                        isCancelled = { state.opCancelRequested },
                        onBytes = { n -> doneBytes = base + n; emit(e.name) })
                    val r = when (outcome) {
                        Trash.RestoreResult.RESTORED -> {
                            doneBytes = base + e.size
                            OpItemResult(e.name, OpItemStatus.SUCCEEDED,
                                fallbackNote?.let { "original folder was gone — restored to $it" })
                        }
                        Trash.RestoreResult.SKIPPED ->
                            OpItemResult(e.name, OpItemStatus.SKIPPED,
                                "a file with this name is already there")
                        Trash.RestoreResult.FAILED -> if (state.opCancelRequested) {
                            cancelled = true
                            OpItemResult(e.name, OpItemStatus.CANCELLED,
                                "cancelled — still in the bin")
                        } else OpItemResult(e.name, OpItemStatus.FAILED,
                            "could not restore — still in the bin")
                    }
                    results.add(r); state.journalItemResult(r); itemsDone++; emit(e.name)
                }
            }
            busy = false; selection = emptySet()
            val restored = results.count { it.status == OpItemStatus.SUCCEEDED }
            state.finishOperation(OpReport("Restore", results, notes, cancelled),
                "Restored $restored item(s)")
            reload()
        }
    }

    fun deleteBinPermanently(ids: Set<String>, emptyBin: Boolean) {
        if (state.operationRunning) {
            state.snackbar("Another operation is already running — cancel it first.")
            return
        }
        val targets = (entries ?: emptyList()).filter { it.id in ids }
        state.scope.launch {
            val result = withContext(Dispatchers.IO) {
                state.beginOperation("Deleting permanently", targets.map {
                    JournalItem(it.name, "Recycle Bin", "permanent delete")
                })
                Trash.deletePermanentlyOp(context, ids,
                    onProgress = { state.updateProgress(it) },
                    isCancelled = { state.opCancelRequested },
                    onItemStart = { state.journalItemStarted(it.name) },
                    onItemResult = { state.journalItemResult(it) })
            }
            selection = emptySet()
            state.finishOperation(result.report("Delete permanently"),
                if (emptyBin) "Recycle Bin emptied (${result.succeeded} item(s))"
                else "Permanently deleted ${result.succeeded} item(s)")
            reload()
        }
    }

    val list = entries
    val selectedEntries = list?.filter { it.id in selection } ?: emptyList()
    var binAnchor by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = selection.isNotEmpty()) { selection = emptySet() }
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Recycle Bin",
            subtitle = list?.let {
                "${it.size} item(s) · ${formatSize(it.sumOf { e -> e.size })} · kept " +
                    binRetentionLabel(state.settings.binRetentionDays)
            },
            onBack = state.goBack)
        if (selection.isNotEmpty() && list != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selection = emptySet() },
                    modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Close, contentDescription = "Clear selection")
                }
                Column(Modifier.weight(1f)) {
                    Text("${selection.size} selected", fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text(formatSize(selectedEntries.sumOf { it.size }),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { selection = list.map { it.id }.toSet() },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(FsIcons.SelectAll, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(5.dp)); Text("Select all")
                }
            }
        }
        when {
            list == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> EmptyState("Recycle Bin is empty",
                "Files you delete in FileSpace stay here " +
                binRetentionLabel(state.settings.binRetentionDays) +
                ", then are permanently deleted automatically (unless kept " +
                "until emptied). Uninstalling FileSpace also " +
                "removes the bin.")
            else -> LazyColumn(state = state.listState("recycle-bin"), modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(list, key = { it.id }) { entry ->
                    val item = FsItem(
                        id = binDirPath?.let { dirPath ->
                            safeChildFile(File(dirPath), entry.storedName)
                                ?.absolutePath
                        } ?: entry.storedName,
                        name = entry.name, isFolder = entry.isFolder, size = entry.size,
                        modifiedAt = entry.deletedAt, placeId = "trash")
                    Column {
                        FileListRow(item, selected = entry.id in selection,
                            selectionMode = selection.isNotEmpty(),
                            compact = state.settings.compactRows, showThumb = false,
                            locationLine = "From ${entry.originalLabel} · " +
                                if (state.settings.binRetentionDays <= 0)
                                    "kept until bin is emptied"
                                else "${binDaysRemaining(entry, state.settings.binRetentionDays)} day(s) left",
                            onTap = {
                                selection = if (selection.isEmpty()) setOf(entry.id)
                                    else if (entry.id in selection) selection - entry.id
                                    else selection + entry.id
                            },
                            onLongPress = {
                                selection = if (selection.isEmpty() || binAnchor == null) {
                                    binAnchor = entry.id; selection + entry.id
                                } else selection + rangeSelectionIds(
                                    list.map { it.id }, binAnchor, entry.id)
                            },
                            onOverflow = { selection = setOf(entry.id) })
                        if (selection.isEmpty()) {
                            Row(Modifier.padding(start = 84.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { restoreConflict = listOf(entry) },
                                    enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Icon(FsIcons.RestoreFromTrash, null,
                                        modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp)); Text("Restore")
                                }
                                TextButton(onClick = { confirmPermanent = setOf(entry.id) },
                                    enabled = !busy) {
                                    Text("Delete permanently",
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    // Front actions in thumb reach: selection Restore/Delete, or
    // Empty bin when nothing is selected. Per-row Restore/Delete
    // stay on each row for single items.
    if (!list.isNullOrEmpty()) {
        Column {
            if (selection.isNotEmpty()) {
                AnimatedBottomBar(visible = true) {
                    BottomActionBar(
                        leadingText = "${selection.size}",
                        actions = listOf(
                            BottomAction(FsIcons.RestoreFromTrash, "Restore",
                                enabled = !busy) {
                                restoreConflict = selectedEntries },
                            BottomAction(FsIcons.SelectAll, "Select all") {
                                selection = list.map { it.id }.toSet() },
                            BottomAction(FsIcons.Close, "Clear") {
                                selection = emptySet() },
                            BottomAction(FsIcons.Trash, "Delete",
                                destructive = true, enabled = !busy) {
                                confirmPermanent = selection },
                        ))
                }
            } else {
                BottomActionBar(listOf(
                    BottomAction(FsIcons.SelectAll, "Select all") {
                        selection = list.map { it.id }.toSet() },
                    BottomAction(FsIcons.Trash,
                        "Empty bin (${formatSize(list.sumOf { it.size })})",
                        destructive = true, enabled = !busy) {
                        confirmEmpty = true },
                ))
            }
        }
    }
    }
    restoreConflict?.let { toRestore ->
        AlertDialog(
            onDismissRequest = { restoreConflict = null },
            title = { Text("Restore ${toRestore.size} item(s)?") },
            text = { Text("Items go back to their original location. If a file with " +
                "the same name is already there, what should happen?") },
            confirmButton = {
                Column {
                    Button(onClick = { restoreConflict = null; restore(toRestore, ConflictAction.KEEP_BOTH) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep both") }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { restoreConflict = null; restore(toRestore, ConflictAction.REPLACE) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Replace") }
                }
            },
            dismissButton = {
                TextButton(onClick = { restoreConflict = null; restore(toRestore, ConflictAction.SKIP) }) {
                    Text("Skip conflicts")
                }
            },
        )
    }
    confirmPermanent?.let { ids ->
        val targets = list?.filter { it.id in ids } ?: emptyList()
        AlertDialog(
            onDismissRequest = { confirmPermanent = null },
            title = { Text("Delete permanently now?") },
            text = { Text("${targets.size} item(s) (${formatSize(targets.sumOf { it.size })}) " +
                "will be permanently deleted from the Recycle Bin. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    confirmPermanent = null
                    deleteBinPermanently(ids, emptyBin = false)
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete permanently") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPermanent = null }) { Text("Cancel") }
            },
        )
    }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty Recycle Bin?") },
            text = { Text("All ${list?.size ?: 0} item(s) " +
                "(${formatSize(list?.sumOf { it.size } ?: 0)}) will be permanently " +
                "deleted now. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    confirmEmpty = false
                    deleteBinPermanently((list ?: emptyList()).map { it.id }.toSet(),
                        emptyBin = true)
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Empty bin") }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") }
            },
        )
    }
}

// ---------- Gallery tab (user 2026-12-27) ----------

/** Photos | Albums segmented glass pill (drag-slide + tap), grid
 *  newest first, album buckets with cover+count. Full file-manager
 *  parity (v0.3.2): long-press multi-select (+range, select all),
 *  front bottom bar Share/Favorite/Delete/More, More = Copy/Move/
 *  Add to album/Compress/Rename/Properties/Open with — same shared
 *  dialogs as Browse/Recent (consent delete, recycle bin, rename). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(state: AppState) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<FsItem>?>(null) }
    var album by remember { mutableStateOf<String?>(null) }
    var section by remember { mutableStateOf(0) } // 0 Photos, 1 Albums, 2 Timeline
    var refreshing by remember { mutableStateOf(false) }
    var showBatchRename by remember { mutableStateOf(false) }
    var showHide by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var anchorId by remember { mutableStateOf<String?>(null) }
    var showMore by remember { mutableStateOf(false) }
    var deleteItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var renameItem by remember { mutableStateOf<FsItem?>(null) }
    var propertiesItem by remember { mutableStateOf<FsItem?>(null) }
    var compressItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var albumPickerFor by remember { mutableStateOf<List<FsItem>?>(null) }
    var mediaGranted by remember { mutableStateOf(hasMediaPermission(context)) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        mediaGranted = hasMediaPermission(context)
    }
    // Hoisted grid states: exact scroll survives viewer return and
    // refresh (items never nulled once loaded).
    val photosGridState = rememberLazyGridState()
    val albumsGridState = rememberLazyGridState()
    LaunchedEffect(state.resumeTick, mediaGranted, refreshTick) {
        val fresh = withContext(Dispatchers.IO) { FileEngine.galleryItems(context) }
        items = fresh
        // Drop selection ids that no longer exist (deleted/renamed).
        val ids = fresh.map { it.id }.toSet()
        if (selection.any { it !in ids }) selection = selection.intersect(ids)
    }
    val list = items
    val shown = when {
        list == null -> emptyList()
        album != null -> list.filter { (it.parentId ?: "Other") == album }
        else -> list
    }
    val selectedItems = (list ?: emptyList()).filter { it.id in selection }
    fun toggleSelect(item: FsItem) {
        selection = if (item.id in selection) selection - item.id else selection + item.id
        anchorId = item.id
    }
    fun longPress(item: FsItem) {
        // First long-press starts selection; long-pressing another
        // item while selecting range-selects anchor..item.
        selection = if (selection.isEmpty() || anchorId == null) {
            anchorId = item.id; selection + item.id
        } else selection + rangeSelectionIds(shown.map { it.id }, anchorId, item.id)
    }
    BackHandler(enabled = selection.isNotEmpty() || album != null) {
        when {
            showMore -> showMore = false
            selection.isNotEmpty() -> { selection = emptySet(); anchorId = null }
            else -> album = null
        }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selection = emptySet(); anchorId = null },
                    modifier = Modifier.size(44.dp)) {
                    Icon(FsIcons.Close, contentDescription = "Clear selection")
                }
                Column(Modifier.weight(1f)) {
                    Text("${selection.size} selected", fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(formatSize(selectedItems.sumOf { it.size ?: 0 }),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { selection = shown.map { it.id }.toSet() },
                    modifier = Modifier.size(44.dp)) {
                    Icon(FsIcons.SelectAll, contentDescription = "Select all")
                }
            }
        } else {
            ReferenceHeader(state, album ?: tr(state.settings.language, "Gallery", "Gallery")) { state.openRoute(Route.Settings) }
        }
        if (album != null && selection.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { album = null }, modifier = Modifier.size(44.dp)) {
                    Icon(FsIcons.Back, contentDescription = "Back to albums")
                }
                Text(album!!, style = MaterialTheme.typography.titleMedium)
            }
        } else if (album == null) {
            var pillW by remember { mutableStateOf(1) }
            var dragFrac by remember { mutableStateOf<Float?>(null) }
            val indicator by animateFloatAsState(
                targetValue = dragFrac?.let {
                    (it * 3 - 0.5f).coerceIn(0f, 2f) } ?: section.toFloat(),
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.8f, stiffness = 500f), label = "gallerySeg")
            Box(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp)
                    .heightIn(min = 44.dp)
                    .glassTint(RoundedCornerShape(999.dp), GlassTokens.PanelAlpha)
                    .clip(RoundedCornerShape(999.dp))
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragFrac = it.x / size.width.toFloat() },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                dragFrac = change.position.x / size.width.toFloat() },
                            onDragEnd = {
                                dragFrac?.let { section = tabIndexForFraction(it, 3) }
                                dragFrac = null },
                            onDragCancel = { dragFrac = null })
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .onSizeChanged { pillW = it.width.coerceAtLeast(1) }) {
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(1f / 3f)
                        .height(36.dp)
                        .offset { IntOffset((indicator * pillW / 3).toInt(), 0) }
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            RoundedCornerShape(999.dp)))
                Row {
                    listOf("Photos", "Albums",
                        tr(state.settings.language, "Timeline", "Timeline"))
                        .forEachIndexed { i, label ->
                        Box(Modifier.weight(1f).heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { section = i },
                            contentAlignment = Alignment.Center) {
                            Text(label, fontSize = 13.sp, maxLines = 1, softWrap = false,
                                fontWeight = if (section == i) FontWeight.SemiBold
                                             else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (section == i) 1f else 0.88f))
                        }
                    }
                }
            }
        }
        PullToRefreshBox(isRefreshing = refreshing,
            onRefresh = {
                refreshing = true; refreshTick++
                state.scope.launch {
                    kotlinx.coroutines.delay(700); refreshing = false
                }
            },
            modifier = Modifier.weight(1f)) {
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() && !mediaGranted -> EmptyState(
                "Gallery needs media access",
                "Allow photo/video access and your gallery shows here, newest first.",
                actionLabel = "Allow media access",
                onAction = { permLauncher.launch(mediaPermissions()) })
            list.isEmpty() -> EmptyState("No photos or videos",
                "Nothing in Android's media index yet.")
            section == 1 && album == null -> {
                val albums = remember(list) {
                    list.groupBy { it.parentId ?: "Other" }
                        .entries.sortedByDescending { it.value.size } }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = albumsGridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp, 6.dp, 12.dp, 150.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(albums, key = { it.key }) { (name, albumItems) ->
                        val albumSelected = albumItems.isNotEmpty() &&
                            albumItems.all { it.id in selection }
                        Column(Modifier.animateItem()
                                .combinedClickable(
                                    onClick = {
                                        if (selection.isNotEmpty()) {
                                            selection = if (albumSelected)
                                                selection - albumItems.map { it.id }.toSet()
                                            else selection + albumItems.map { it.id }
                                        } else album = name
                                    },
                                    onLongClick = {
                                        // Long-press album selects all its items.
                                        selection = selection + albumItems.map { it.id }
                                        anchorId = albumItems.firstOrNull()?.id
                                    })) {
                            BoxWithConstraints(Modifier.aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp))) {
                                FileTile(albumItems.first(),
                                    maxWidth.value.toInt().coerceAtLeast(48), true)
                                if (albumSelected) {
                                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)
                                            .size(26.dp).clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center) {
                                        Icon(FsIcons.Check, contentDescription = "Album selected",
                                            tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp))
                            Text("${albumItems.size} items", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            section == 2 && album == null -> {
                val groups = remember(shown) { timelineGroups(shown) }
                LazyColumn(Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp, 6.dp, 8.dp, 150.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { (label, groupItems) ->
                        item(key = "tl:$label") {
                            Text(label, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(
                                    start = 8.dp, top = 12.dp, bottom = 2.dp))
                        }
                        items(groupItems.chunked(3),
                            key = { row -> "tlrow:" + row.first().id }) { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { item ->
                                    val selected = item.id in selection
                                    BoxWithConstraints(
                                        Modifier.weight(1f).aspectRatio(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .combinedClickable(
                                                onClick = {
                                                    if (selection.isNotEmpty())
                                                        toggleSelect(item)
                                                    else state.openItem(item, shown)
                                                },
                                                onLongClick = { longPress(item) })) {
                                        FileTile(item,
                                            maxWidth.value.toInt().coerceAtLeast(48),
                                            true)
                                        if (selected) {
                                            Box(Modifier.matchParentSize()
                                                .background(MaterialTheme
                                                    .colorScheme.primary
                                                    .copy(alpha = 0.28f)))
                                            Box(Modifier.align(Alignment.TopEnd)
                                                    .padding(6.dp).size(24.dp)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(MaterialTheme
                                                        .colorScheme.primary),
                                                contentAlignment = Alignment.Center) {
                                                Icon(FsIcons.Check,
                                                    contentDescription = "Selected",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(15.dp))
                                            }
                                        }
                                        if (item.kind == FileKind.VIDEO) {
                                            Box(Modifier.align(Alignment.BottomEnd)
                                                    .padding(6.dp)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black
                                                        .copy(alpha = 0.55f))
                                                    .padding(horizontal = 7.dp,
                                                        vertical = 3.dp)) {
                                                Text("▶", color = Color.White,
                                                    fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                                repeat(3 - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = photosGridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(8.dp, 6.dp, 8.dp, 150.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(shown, key = { it.id }) { item ->
                        val selected = item.id in selection
                        BoxWithConstraints(Modifier.animateItem().aspectRatio(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (selection.isNotEmpty()) toggleSelect(item)
                                        else state.openItem(item, shown)
                                    },
                                    onLongClick = { longPress(item) })) {
                            FileTile(item, maxWidth.value.toInt().coerceAtLeast(48), true)
                            if (selected) {
                                Box(Modifier.matchParentSize()
                                        .background(MaterialTheme.colorScheme.primary
                                            .copy(alpha = 0.28f)))
                                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)
                                        .size(24.dp).clip(RoundedCornerShape(50))
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center) {
                                    Icon(FsIcons.Check, contentDescription = "Selected",
                                        tint = Color.White, modifier = Modifier.size(15.dp))
                                }
                            }
                            if (state.isBookmarked(item)) {
                                Icon(FsIcons.Heart, contentDescription = "Favorite",
                                    tint = Color(0xFFE8322A),
                                    modifier = Modifier.align(Alignment.TopStart)
                                        .padding(6.dp).size(18.dp))
                            }
                            if (item.kind == FileKind.VIDEO) {
                                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .padding(horizontal = 7.dp, vertical = 3.dp)) {
                                    Text("▶", color = Color.White, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
    // Front bottom action bar (one-handed, compact, animated).
    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp)) {
        AnimatedBottomBar(visible = selection.isNotEmpty()) {
            val allFav = selectedItems.isNotEmpty() &&
                selectedItems.all { state.isBookmarked(it) }
            BottomActionBar(
                leadingText = "${selection.size}",
                actions = listOf(
                    BottomAction(FsIcons.Share, "Share") {
                        runCatching { shareItemsPublic(context, selectedItems) }
                            .onFailure { state.snackbar("Share failed: ${it.message}") }
                    },
                    BottomAction(if (allFav) FsIcons.Heart else FsIcons.HeartBorder,
                        "Favorite") {
                        selectedItems.forEach {
                            if (state.isBookmarked(it) == allFav) state.toggleBookmark(it) }
                        state.snackbar(if (allFav) "Removed from favorites"
                                       else "Added to favorites")
                    },
                    BottomAction(FsIcons.Trash, "Delete", destructive = true) {
                        deleteItems = selectedItems
                    },
                    BottomAction(FsIcons.More, "More") { showMore = true },
                ))
        }
    }
    }

    if (showMore && selectedItems.isNotEmpty()) {
        val single = selectedItems.singleOrNull()
        ModalBottomSheet(onDismissRequest = { showMore = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("${selectedItems.size} selected · " +
                        formatSize(selectedItems.sumOf { it.size ?: 0 }),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                if (single != null) {
                    ActionRow(FsIcons.OpenWith, "Open with") {
                        showMore = false
                        openWithPublic(context, single)?.let { state.snackbar(it) }
                    }
                }
                ActionRow(FsIcons.Copy, "Copy") {
                    showMore = false
                    state.clipboard = selectedItems; state.clipboardMove = false
                    val n = selectedItems.size; selection = emptySet()
                    state.snackbar("Copied $n item(s) — open a folder in Browse and tap Paste")
                }
                ActionRow(FsIcons.Move, "Move") {
                    showMore = false
                    state.clipboard = selectedItems; state.clipboardMove = true
                    val n = selectedItems.size; selection = emptySet()
                    state.snackbar("Cut $n item(s) — open a folder in Browse and tap Paste")
                }
                ActionRow(FsIcons.Gallery, "Add to album") {
                    showMore = false; albumPickerFor = selectedItems
                }
                ActionRow(FsIcons.Archive, "Compress to ZIP") {
                    showMore = false; compressItems = selectedItems
                }
                if (single != null) {
                    ActionRow(FsIcons.Edit, "Rename") {
                        showMore = false; renameItem = single
                    }
                    ActionRow(FsIcons.Info, "Properties") {
                        showMore = false; propertiesItem = single
                    }
                } else {
                    ActionRow(FsIcons.Info, "Properties",
                        reason = "Select one photo for full details") {
                        state.snackbar("${selectedItems.size} items · " +
                            formatSize(selectedItems.sumOf { it.size ?: 0 }) +
                            " — select one for full details")
                    }
                }
                ActionRow(FsIcons.Edit,
                    tr(state.settings.language, "Batch rename", "Batch rename")) {
                    showMore = false; showBatchRename = true
                }
                ActionRow(FsIcons.Eye, "Hide / unhide") {
                    showMore = false; showHide = true
                }
                if (single != null) {
                    ActionRow(FsIcons.Plus, "Add to home screen") {
                        showMore = false; addHomeShortcut(state, single)
                    }
                }
                ActionRow(FsIcons.SelectAll, "Select all") {
                    showMore = false; selection = shown.map { it.id }.toSet()
                }
                ActionRow(FsIcons.Refresh,
                    tr(state.settings.language, "Invert selection",
                        "Invert selection")) {
                    showMore = false
                    selection = shown.map { it.id }.toSet() - selection
                }
                ActionRow(FsIcons.Close, "Clear selection") {
                    showMore = false; selection = emptySet(); anchorId = null
                }
            }
        }
    }
    albumPickerFor?.let { toAdd ->
        val albumNames = ((list ?: emptyList()).map { it.parentId ?: "Other" }
            .distinct() + "FileSpace").distinct().sorted()
        ModalBottomSheet(onDismissRequest = { albumPickerFor = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("Add to album", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                albumNames.forEach { name ->
                    ActionRow(FsIcons.Gallery, name) {
                        albumPickerFor = null
                        state.scope.launch {
                            val msg = withContext(Dispatchers.IO) {
                                addItemsToAlbum(context, toAdd, name) }
                            state.snackbar(msg); selection = emptySet(); refreshTick++
                        }
                    }
                }
            }
        }
    }
    renameItem?.let { item ->
        RenameItemDialog(state, item,
            existingNames = shown.map { it.name }.toSet(),
            onDismiss = { renameItem = null },
            onRenamed = { renameItem = null; selection = emptySet(); refreshTick++ })
    }
    compressItems?.let { toCompress ->
        CompressDialog(state, toCompress, destDir = null,
            onDismiss = { compressItems = null },
            onDone = { compressItems = null; selection = emptySet(); refreshTick++ })
    }
    deleteItems?.let { toDelete ->
        DeleteItemsDialog(state, toDelete,
            onDismiss = { deleteItems = null },
            onDone = { deleteItems = null; selection = emptySet(); refreshTick++ })
    }
    propertiesItem?.let { item ->
        PropertiesSheet(state, item) { propertiesItem = null }
    }
    if (showBatchRename && selectedItems.isNotEmpty()) {
        BatchRenameDialog(state, selectedItems,
            existingNames = shown.map { it.name }.toSet() -
                selectedItems.map { it.name }.toSet(),
            onDismiss = { showBatchRename = false },
            onDone = {
                showBatchRename = false; selection = emptySet(); refreshTick++
            })
    }
    if (showHide && selectedItems.isNotEmpty()) {
        HideUnhideDialog(state, selectedItems,
            onDismiss = { showHide = false },
            onDone = { showHide = false; selection = emptySet(); refreshTick++ })
    }
}
