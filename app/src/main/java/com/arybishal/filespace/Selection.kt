package com.arybishal.filespace

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * ONE shared multi-select system for every list surface (v0.3.3,
 * user: select/select-all/delete still missing system-wide).
 * Browse, Recent, Gallery, Search, Categories, Favorites, Bin,
 * Cloud, Storage/Clean up and Archive all drive selection through
 * this state + header + bottom bar, so behaviour cannot drift:
 * long-press starts, tap toggles, second long-press range-selects,
 * Select all is front-visible in the header, back clears first.
 */
class SelectionState {
    var ids by mutableStateOf<Set<String>>(emptySet())
        private set
    private var anchorId: String? = null
    var mode by mutableStateOf(false)
        private set
    val active: Boolean get() = mode || ids.isNotEmpty()
    fun startMode() { mode = true }
    fun isSelected(id: String) = id in ids
    fun toggle(id: String) {
        ids = if (id in ids) ids - id else ids + id
        if (ids.isEmpty()) anchorId = null
        mode = true
    }
    /** First long-press starts + anchors; a later long-press on
     *  another row range-selects anchor..target in list order. */
    fun longPress(id: String, orderedIds: List<String>) {
        mode = true
        ids = if (ids.isEmpty() || anchorId == null) {
            anchorId = id; ids + id
        } else ids + rangeSelectionIds(orderedIds, anchorId, id)
    }
    fun selectAll(orderedIds: List<String>) { mode = true; ids = orderedIds.toSet() }
    /** Invert within the visible list: selected becomes unselected and
     *  vice versa. Stays in selection mode even when the result is
     *  empty, so the selection bar does not vanish under the user. */
    fun invert(orderedIds: List<String>) {
        mode = true
        ids = orderedIds.toSet() - ids
        anchorId = null
    }
    /** Restore saved state (rotation/process death via the saver). */
    fun restoreState(savedIds: Collection<String>, savedMode: Boolean) {
        ids = savedIds.toSet()
        mode = savedMode
        anchorId = null
    }
    fun clear() { ids = emptySet(); anchorId = null; mode = false }
    fun retain(validIds: Set<String>) {
        if (ids.any { it !in validIds }) ids = ids.intersect(validIds)
    }
}

/** Saver persisting selected ids + mode across rotation/process death. */
val SelectionStateSaver: Saver<SelectionState, Any> = listSaver(
    save = { listOf(ArrayList(it.ids), it.mode) },
    restore = { saved ->
        @Suppress("UNCHECKED_CAST")
        SelectionState().apply {
            restoreState(saved[0] as List<String>, saved[1] as Boolean)
        }
    },
)

@Composable
fun rememberSelectionState(): SelectionState =
    rememberSaveable(saver = SelectionStateSaver) { SelectionState() }

/** Compact selection header: count + total size, Select all front,
 *  clear. Shown on every surface while selecting. */
@Composable
fun SelectionHeader(sel: SelectionState, items: List<FsItem>,
                    orderedIds: List<String>) {
    if (!sel.active) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { sel.clear() }, modifier = Modifier.size(48.dp)) {
            Icon(FsIcons.Close, contentDescription = "Clear selection")
        }
        Column(Modifier.weight(1f)) {
            Text("${sel.ids.size} selected", fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(formatSize(items.sumOf { it.size ?: 0 }),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        TextButton(onClick = { sel.selectAll(orderedIds) },
            modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(FsIcons.SelectAll, null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(5.dp)); Text("Select all", fontSize = 13.sp)
        }
    }
}

/**
 * Shared selection bottom bar + More sheet + dialogs. Front:
 * Share · Copy to · Move to · Delete · More. More: Select all,
 * Favorite, Rename (single), Compress, Info, Clear. Copy/Move open
 * the destination picker (Internal folders, Download, SD/USB/OTG
 * places, add OTG) and run the real engine with progress/cancel,
 * conflict dialog and truthful report — same from every surface,
 * including OTG -> internal and internal -> OTG.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionActions(state: AppState, sel: SelectionState,
                     selectedItems: List<FsItem>, orderedIds: List<String>,
                     onChanged: () -> Unit,
                     allowShare: Boolean = true,
                     allowDelete: Boolean = true) {
    val context = LocalContext.current
    var showMore by remember { mutableStateOf(false) }
    var deleteItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var renameItem by remember { mutableStateOf<FsItem?>(null) }
    var compressItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var propertiesItem by remember { mutableStateOf<FsItem?>(null) }
    var destFor by remember { mutableStateOf<Pair<List<FsItem>, Boolean>?>(null) }
    var batchItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var hideItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var apkItem by remember { mutableStateOf<FsItem?>(null) }
    BackHandler(enabled = sel.active && !showMore && deleteItems == null &&
        renameItem == null && compressItems == null && destFor == null) {
        sel.clear()
    }
    AnimatedBottomBar(visible = sel.active) {
        BottomActionBar(leadingText = "${sel.ids.size}", actions = listOf(
            BottomAction(FsIcons.Share, "Share", enabled = allowShare && selectedItems.isNotEmpty()) {
                runCatching { shareItemsPublic(context, selectedItems) }
                    .onFailure { state.snackbar("Share failed: ${it.message}") }
            },
            BottomAction(FsIcons.Copy, "Copy to", enabled = selectedItems.isNotEmpty()) {
                destFor = selectedItems to false
            },
            BottomAction(FsIcons.Move, "Move to", enabled = selectedItems.isNotEmpty()) {
                destFor = selectedItems to true
            },
            BottomAction(FsIcons.Trash, "Delete", destructive = true,
                enabled = allowDelete && selectedItems.isNotEmpty()) { deleteItems = selectedItems },
            BottomAction(FsIcons.MoreH, "More", enabled = selectedItems.isNotEmpty()) { showMore = true },
        ))
    }
    if (showMore && selectedItems.isNotEmpty()) {
        val single = selectedItems.singleOrNull()
        ModalBottomSheet(onDismissRequest = { showMore = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("${selectedItems.size} selected · " +
                    formatSize(selectedItems.sumOf { it.size ?: 0 }),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                ActionRow(FsIcons.SelectAll, "Select all") {
                    showMore = false; sel.selectAll(orderedIds)
                }
                ActionRow(FsIcons.SelectAll, "Invert selection") {
                    showMore = false; sel.invert(orderedIds)
                }
                if (selectedItems.size > 1) ActionRow(FsIcons.Edit, "Batch rename") {
                    showMore = false; batchItems = selectedItems
                }
                ActionRow(FsIcons.Eye, "Hide / unhide") {
                    showMore = false; hideItems = selectedItems
                }
                if (single != null && single.kind == FileKind.APK)
                    ActionRow(FsIcons.Android, "APK info") {
                        showMore = false; apkItem = single
                    }
                ActionRow(FsIcons.Copy, "Copy (then Paste in a folder)") {
                    showMore = false
                    state.clipboard = selectedItems; state.clipboardMove = false
                    sel.clear()
                    state.snackbar("${selectedItems.size} copied — open a folder and tap Paste")
                }
                ActionRow(FsIcons.Move, "Cut (then Paste in a folder)") {
                    showMore = false
                    state.clipboard = selectedItems; state.clipboardMove = true
                    sel.clear()
                    state.snackbar("${selectedItems.size} cut — open a folder and tap Paste")
                }
                val allFav = selectedItems.all { state.isBookmarked(it) }
                ActionRow(if (allFav) FsIcons.Heart else FsIcons.HeartBorder,
                    if (allFav) "Remove from favorites" else "Add to favorites") {
                    showMore = false
                    selectedItems.forEach {
                        if (state.isBookmarked(it) == allFav) state.toggleBookmark(it)
                    }
                }
                if (single != null) ActionRow(FsIcons.Edit, "Rename") {
                    showMore = false; renameItem = single
                }
                ActionRow(FsIcons.Archive, "Compress to ZIP") {
                    showMore = false; compressItems = selectedItems
                }
                ActionRow(FsIcons.Info, "Info") {
                    showMore = false
                    if (single != null) propertiesItem = single
                    else state.snackbar("${selectedItems.size} items · " +
                        formatSize(selectedItems.sumOf { it.size ?: 0 }) +
                        " · ${selectedItems.count { it.isFolder }} folder(s)")
                }
                HorizontalDivider()
                ActionRow(FsIcons.Close, "Clear selection") {
                    showMore = false; sel.clear()
                }
            }
        }
    }
    destFor?.let { (items, move) ->
        DestinationPickerSheet(state, items, move,
            onDismiss = { destFor = null },
            onDone = { destFor = null; sel.clear(); onChanged() })
    }
    deleteItems?.let { items ->
        DeleteItemsDialog(state, items,
            onDismiss = { deleteItems = null },
            onDone = { deleteItems = null; sel.clear(); onChanged() })
    }
    renameItem?.let { item ->
        RenameItemDialog(state, item, existingNames = emptySet(),
            onDismiss = { renameItem = null },
            onRenamed = { renameItem = null; sel.clear(); onChanged() })
    }
    compressItems?.let { items ->
        CompressDialog(state, items,
            destDir = items.firstOrNull()?.id
                ?.takeUnless { it.startsWith("content://") }
                ?.let { File(it).parentFile },
            onDismiss = { compressItems = null },
            onDone = { compressItems = null; sel.clear(); onChanged() })
    }
    propertiesItem?.let { PropertiesSheet(state, it) { propertiesItem = null } }
    batchItems?.let { items ->
        BatchRenameDialog(state, items,
            onDismiss = { batchItems = null },
            onDone = { batchItems = null; sel.clear(); onChanged() })
    }
    hideItems?.let { items ->
        HideUnhideDialog(state, items,
            onDismiss = { hideItems = null },
            onDone = { hideItems = null; sel.clear(); onChanged() })
    }
    apkItem?.let { item ->
        ApkInfoDialog(item, onDismiss = { apkItem = null },
            onInstall = { apkItem = null; state.installApk(item) })
    }
}

/**
 * Destination picker for Copy to / Move to: internal common folders
 * (Download first), every place (SD/USB volume, added SAF/OTG), an
 * explicit "Add USB / OTG storage" SAF grant, and subfolder browsing
 * inside the chosen destination before confirming. Removal of the
 * USB device surfaces as an honest unavailable/error, never a hang.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationPickerSheet(state: AppState, items: List<FsItem>, move: Boolean,
                           onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val addOtg = rememberSafAdder(state)
    // Current browsing destination (null = root list of places).
    var browseDest by remember { mutableStateOf<FileEngine.Dest?>(null) }
    var browseLabel by remember { mutableStateOf("") }
    var subFolders by remember { mutableStateOf<List<Pair<String, FileEngine.Dest>>>(emptyList()) }
    var conflictQueue by remember { mutableStateOf<List<FsItem>>(emptyList()) }
    var conflictDecisions by remember { mutableStateOf<Map<String, ConflictAction>>(emptyMap()) }
    var pending by remember { mutableStateOf<Pair<List<FsItem>, FileEngine.Dest>?>(null) }
    LaunchedEffect(Unit) { state.refreshPlaces() }
    LaunchedEffect(browseDest) {
        val dest = browseDest ?: return@LaunchedEffect
        subFolders = withContext(Dispatchers.IO) {
            when (dest) {
                is FileEngine.Dest.Path -> dest.dir.listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.sortedBy { it.name.lowercase() }
                    ?.map { it.name to FileEngine.Dest.Path(it) } ?: emptyList()
                is FileEngine.Dest.SafDest -> Saf.children(context, dest.uri)
                    ?.filter { it.isFolder }
                    ?.sortedBy { it.name.lowercase() }
                    ?.map { it.name to FileEngine.Dest.SafDest(context, it.uri) }
                    ?: emptyList()
            }
        }
    }
    fun runPaste(source: List<FsItem>, dest: FileEngine.Dest,
                 decisions: Map<String, ConflictAction>) {
        if (state.operationRunning) {
            state.snackbar("Another operation is already running — cancel it first.")
            return
        }
        val title = if (move) "Moving" else "Copying"
        state.scope.launch {
            val result = withContext(Dispatchers.IO) {
                state.beginOperation(title, source.map { item ->
                    JournalItem(item.name, item.id, when (dest) {
                        is FileEngine.Dest.Path ->
                            safeChildFile(dest.dir, safeChildName(item.name))
                                ?.absolutePath ?: dest.dir.absolutePath
                        is FileEngine.Dest.SafDest -> dest.uri.toString()
                    })
                })
                FileEngine.copyOrMove(context, source, dest, move,
                    conflict = { item, _ ->
                        decisions[item.name] ?: ConflictAction.KEEP_BOTH },
                    onProgress = { state.updateProgress(it) },
                    isCancelled = { state.opCancelRequested },
                    onItemStart = { state.journalItemStarted(it.name) },
                    onItemResult = { state.journalItemResult(it) })
            }
            state.finishOperation(result.report(title),
                "${if (move) "Moved" else "Copied"} ${result.succeeded} item(s)")
            onDone()
        }
    }
    fun startPaste(source: List<FsItem>, dest: FileEngine.Dest) {
        state.scope.launch {
            val (decisions, existing) = withContext(Dispatchers.IO) {
                source.associateWith { FileEngine.pasteDecisionFor(it, dest, move) } to
                    runCatching { dest.existingNames() }.getOrDefault(emptySet())
            }
            val blocked = source.filter {
                decisions[it] == PasteDecision.BLOCK_INTO_ITSELF }
            val noop = source.filter {
                decisions[it] == PasteDecision.MOVE_SAME_FOLDER_NOOP }
            val actionable = source - blocked.toSet() - noop.toSet()
            if (blocked.isNotEmpty()) state.snackbar(
                "Cannot ${if (move) "move" else "copy"} " +
                    blocked.joinToString(", ") { "\"${it.name}\"" } +
                    " into itself or its own subfolder.")
            if (actionable.isEmpty()) {
                if (blocked.isEmpty() && noop.isNotEmpty())
                    state.snackbar("Already in this folder — nothing to move.")
                return@launch
            }
            val conflicts = actionable.filter {
                safeChildName(it.name) in existing &&
                    decisions[it] != PasteDecision.COPY_SAME_FOLDER_KEEP_BOTH
            }
            if (conflicts.isEmpty()) runPaste(actionable, dest, emptyMap())
            else {
                pending = actionable to dest
                conflictDecisions = emptyMap()
                conflictQueue = conflicts
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text((if (move) "Move " else "Copy ") + "${items.size} item(s) to",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val dest = browseDest
            if (dest == null) {
                val internal = FileEngine.internalRoot()
                listOf("Download", "DCIM", "Documents", "Pictures", "Movies", "Music")
                    .forEach { name ->
                        ActionRow(FsIcons.Download, "Internal · $name") {
                            val dir = File(internal, name)
                            runCatching { dir.mkdirs() }
                            browseLabel = name
                            browseDest = FileEngine.Dest.Path(dir)
                        }
                    }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                state.places().forEach { p ->
                    ActionRow(
                        when (p.kind) {
                            PlaceKind.INTERNAL -> FsIcons.Phone
                            PlaceKind.VOLUME -> if (p.removable) FsIcons.Usb else FsIcons.Storage
                            else -> FsIcons.Usb
                        },
                        if (p.kind == PlaceKind.SAF) "${p.label} (USB / OTG / added)"
                        else p.label,
                        reason = if (p.available) "Tap to browse folders"
                            else "Not available — device removed?",
                        enabled = p.available,
                    ) {
                        browseLabel = p.label
                        browseDest = if (p.kind == PlaceKind.SAF)
                            FileEngine.Dest.SafDest(context, Uri.parse(p.rootRef))
                        else FileEngine.Dest.Path(File(p.rootRef))
                    }
                }
                ActionRow(FsIcons.Usb, "Add USB / OTG storage",
                    reason = "Grant once in the system picker, then it stays here") {
                    addOtg(false)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { browseDest = null },
                        modifier = Modifier.size(48.dp)) {
                        Icon(FsIcons.Back, contentDescription = "Back to places")
                    }
                    Text(browseLabel, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                }
                Button(onClick = { startPaste(items, dest) },
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .heightIn(min = 52.dp)) {
                    Text((if (move) "Move here · " else "Copy here · ") + browseLabel)
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(subFolders, key = { it.first }) { (name, sub) ->
                        ActionRow(FsIcons.Folder, name) {
                            browseLabel = name; browseDest = sub
                        }
                    }
                }
                if (subFolders.isEmpty()) Text("No subfolders here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
    }
    conflictQueue.firstOrNull()?.let { conflictItem ->
        var applyAll by remember(conflictItem.id) { mutableStateOf(false) }
        fun decide(action: ConflictAction) {
            val newDecisions = if (applyAll)
                conflictDecisions + conflictQueue.associate { it.name to action }
            else conflictDecisions + (conflictItem.name to action)
            conflictDecisions = newDecisions
            val remaining = if (applyAll) emptyList() else conflictQueue.drop(1)
            conflictQueue = remaining
            if (remaining.isEmpty()) {
                pending?.let { (source, d) -> runPaste(source, d, newDecisions) }
                pending = null
            }
        }
        AlertDialog(
            onDismissRequest = {
                conflictQueue = emptyList(); pending = null
                state.snackbar("Paste cancelled — nothing was changed.")
            },
            title = { Text("Already exists here") },
            text = {
                Column {
                    Text("\"${conflictItem.name}\" already exists in the destination" +
                        (conflictItem.size?.let { " (incoming ${formatSize(it)})" } ?: "") + ".")
                    if (conflictQueue.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Text("${conflictQueue.size} conflicts in total.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyAll,
                                onCheckedChange = { applyAll = it })
                            Text("Apply to all conflicts")
                        }
                    }
                }
            },
            confirmButton = {
                Column {
                    Button(onClick = { decide(ConflictAction.KEEP_BOTH) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep both") }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { decide(ConflictAction.REPLACE) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Replace") }
                }
            },
            dismissButton = {
                TextButton(onClick = { decide(ConflictAction.SKIP) }) { Text("Skip") }
            },
        )
    }
}
