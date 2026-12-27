package com.arybishal.filespace

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun shareItemsPublic(context: android.content.Context, items: List<FsItem>) {
    try {
        val uris = items.map { FileEngine.itemUri(context, it) }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items[0].mimeType ?: mimeForName(items[0].name)
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        // Caller shows snackbar via state where available.
        throw e
    }
}

private fun openWith(context: android.content.Context, item: FsItem): String? {
    return try {
        val uri = FileEngine.itemUri(context, item)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType ?: mimeForName(item.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open with")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: android.content.ActivityNotFoundException) {
        "No app on this phone can open ${item.extension.uppercase()} files."
    } catch (e: Exception) {
        "Could not open this file: ${e.message}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(state: AppState, place: Place, startId: String, startLabel: String) {
    val context = LocalContext.current
    // Folder stack: (folderId, label). Back pops one level, then exits screen.
    val stackKey = "${place.id}:$startId"
    // Persist folder stack in AppState: preview -> back returns to the
    // exact deep folder, not the route start (v0.1.3).
    var stack by remember(place.id, startId) {
        mutableStateOf(state.browserStacks[stackKey] ?: listOf(startId to startLabel))
    }
    LaunchedEffect(stack) { state.browserStacks[stackKey] = stack }
    val currentId = stack.last().first
    val currentLabel = stack.last().second
    var items by remember { mutableStateOf<List<FsItem>?>(null) }
    var errorState by remember { mutableStateOf<String?>(null) }
    var permissionState by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var typeFilter by remember { mutableStateOf<FileKind?>(null) }
    val prefs = state.prefsFor(currentId)
    val showHidden = prefs.showHidden ?: state.settings.showHidden

    val cacheKey = "${place.id}:$currentId:${prefs.sortKey}:${prefs.ascending}:" +
        "${prefs.foldersFirst}:$showHidden:$typeFilter"
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var listingComplete by remember { mutableStateOf(true) }
    var loadingCount by remember { mutableStateOf(0) }
    fun load() {
        // Show cached listing instantly on return; refresh in place.
        // Never null a list we already have (that clamped scroll).
        items = state.folderCache[cacheKey]
        loadJob?.cancel()
        val hadCache = items != null
        listingComplete = hadCache
        loadJob = state.scope.launch {
            val self = coroutineContext[Job]
            val cancelled = { self?.isActive != true }
            errorState = null; permissionState = null
            // Progressive (Batch D): chunks stream in sorted; a cached
            // list stays untouched until the fresh one is complete so
            // exact scroll restore is never disturbed mid-refresh.
            var partial: List<FsItem> = emptyList()
            val result = withContext(Dispatchers.IO) {
                if (currentId.startsWith("content://")) {
                    FileEngine.listSaf(context, place.id, Uri.parse(currentId))
                } else {
                    FileEngine.listPathProgressive(place.id, currentId,
                        isCancelled = cancelled,
                        onChunk = { chunk, done ->
                            if (!hadCache && !cancelled()) {
                                partial = sortItems(
                                    filterItems(chunk, showHidden, typeFilter), prefs)
                                loadingCount = chunk.size
                                state.scope.launch {
                                    if (!cancelled()) {
                                        items = partial
                                        listingComplete = done
                                    }
                                }
                            }
                        })
                }
            }
            if (cancelled()) return@launch
            when (result) {
                is ListResult.Ok -> {
                    val sorted = sortItems(
                        filterItems(result.items, showHidden, typeFilter), prefs)
                    items = sorted
                    listingComplete = true
                    state.folderCache[cacheKey] = sorted
                    // Lazy child counts after the list is on screen.
                    withContext(Dispatchers.IO) {
                        FileEngine.fillChildCounts(sorted,
                            isCancelled = cancelled) { updates ->
                            state.scope.launch {
                                if (cancelled()) return@launch
                                val current = items ?: return@launch
                                val merged = current.map { item ->
                                    updates[item.id]?.let {
                                        item.copy(childCount = it) } ?: item
                                }
                                items = merged
                                state.folderCache[cacheKey] = merged
                            }
                        }
                    }
                }
                is ListResult.PermissionDenied -> {
                    permissionState = result.reason
                    listingComplete = true
                    if (items == null) items = emptyList()
                }
                is ListResult.Error -> {
                    errorState = result.message
                    listingComplete = true
                    if (items == null) items = emptyList()
                }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { loadJob?.cancel() } }
    LaunchedEffect(currentId, refreshTick, prefs, showHidden, typeFilter) { load() }

    // Dialog / sheet states
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    var renameItem by remember { mutableStateOf<FsItem?>(null) }
    var deleteItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var propertiesItem by remember { mutableStateOf<FsItem?>(null) }
    var showNewSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var destPickerFor by remember { mutableStateOf<Pair<List<FsItem>, Boolean>?>(null) } // items, move
    var conflictQueue by remember { mutableStateOf<List<FsItem>>(emptyList()) }
    var conflictDecisions by remember { mutableStateOf<Map<String, ConflictAction>>(emptyMap()) }
    var pendingPaste by remember { mutableStateOf<Pair<List<FsItem>, FileEngine.Dest>?>(null) }
    var pendingMove by remember { mutableStateOf(false) }

    // One back = one step: sheet/dialog first, then selection, then
    // parent folder, then leave the browser route. Never closes app.
    val anyDialogOpen = actionItem != null || renameItem != null ||
        deleteItems != null || propertiesItem != null || showNewSheet ||
        showSortSheet || showOverflow || destPickerFor != null ||
        conflictQueue.isNotEmpty()
    BackHandler {
        when (decideBack(BackState(
            dialogOpen = anyDialogOpen,
            selectionActive = selection.isNotEmpty(),
            folderDepth = stack.size,
            routeDepth = 1,
        ))) {
            BackAction.CLOSE_DIALOG -> {
                actionItem = null; renameItem = null; deleteItems = null
                propertiesItem = null; showNewSheet = false; showSortSheet = false
                showOverflow = false; destPickerFor = null
                if (conflictQueue.isNotEmpty()) {
                    conflictQueue = emptyList(); pendingPaste = null
                    state.snackbar("Paste cancelled — nothing was changed.")
                }
            }
            BackAction.CLEAR_SELECTION -> selection = emptySet()
            BackAction.POP_FOLDER -> stack = stack.dropLast(1)
            else -> state.goBack()
        }
    }
    val addAppFolder = rememberSafAdder(state)

    fun currentDest(): FileEngine.Dest? {
        return if (currentId.startsWith("content://")) {
            FileEngine.Dest.SafDest(context, Uri.parse(currentId))
        } else {
            FileEngine.Dest.Path(File(currentId))
        }
    }

    fun runPaste(sourceItems: List<FsItem>, dest: FileEngine.Dest, move: Boolean,
                 decisions: Map<String, ConflictAction>) {
        if (state.operationRunning) {
            state.snackbar("Another operation is already running — cancel it first.")
            return
        }
        val title = if (move) "Moving" else "Copying"
        state.scope.launch {
            val result = withContext(Dispatchers.IO) {
                state.beginOperation(title, sourceItems.map { item ->
                    JournalItem(item.name, item.id,
                        when (dest) {
                            is FileEngine.Dest.Path ->
                                safeChildFile(dest.dir, safeChildName(item.name))
                                    ?.absolutePath ?: dest.dir.absolutePath
                            is FileEngine.Dest.SafDest -> dest.uri.toString()
                        })
                })
                FileEngine.copyOrMove(context, sourceItems, dest, move,
                    conflict = { item, _ -> decisions[item.name] ?: ConflictAction.KEEP_BOTH },
                    onProgress = { state.updateProgress(it) },
                    isCancelled = { state.opCancelRequested },
                    onItemStart = { state.journalItemStarted(it.name) },
                    onItemResult = { state.journalItemResult(it) })
            }
            if (move && result.failed.isEmpty() && !result.cancelled) state.clipboard = emptyList()
            state.finishOperation(result.report(title),
                "${if (move) "Moved" else "Copied"} ${result.succeeded} item(s)")
            selection = emptySet()
            refreshTick++
        }
    }

    fun startPasteChecked(sourceItems: List<FsItem>, dest: FileEngine.Dest,
                          move: Boolean, decisions: Map<FsItem, PasteDecision>,
                          existing: Set<String>) {
        // Batch A safety pre-check, before any conflict dialog: a folder
        // can never be pasted into itself or its own subfolder, and a
        // move into the same folder is a no-op. The engine re-checks
        // both, so this is the friendly warning, not the only guard.
        val blocked = sourceItems.filter {
            decisions[it] == PasteDecision.BLOCK_INTO_ITSELF
        }
        val noop = sourceItems.filter {
            decisions[it] == PasteDecision.MOVE_SAME_FOLDER_NOOP
        }
        val actionable = sourceItems - blocked.toSet() - noop.toSet()
        if (blocked.isNotEmpty()) {
            state.snackbar(
                "Cannot ${if (move) "move" else "copy"} " +
                blocked.joinToString(", ") { "\"${it.name}\"" } +
                " into itself or its own subfolder.")
        }
        if (actionable.isEmpty()) {
            if (blocked.isEmpty() && noop.isNotEmpty()) {
                state.snackbar("Already in this folder — nothing to move.")
                if (move) state.clipboard = emptyList()
            }
            return
        }
        if (noop.isNotEmpty()) {
            state.snackbar(noop.joinToString(", ") { "\"${it.name}\"" } +
                " already in this folder — skipped.")
        }
        // Copy into the same folder auto keep-both in the engine; it is
        // never a replace conflict against itself. Conflict names are
        // the sanitised destination names the engine will use.
        val conflicts = actionable.filter {
            safeChildName(it.name) in existing &&
                decisions[it] != PasteDecision.COPY_SAME_FOLDER_KEEP_BOTH
        }
        if (conflicts.isEmpty()) {
            runPaste(actionable, dest, move, emptyMap())
        } else {
            pendingPaste = actionable to dest
            pendingMove = move
            conflictDecisions = emptyMap()
            conflictQueue = conflicts
        }
    }

    fun startPaste(sourceItems: List<FsItem>, dest: FileEngine.Dest, move: Boolean) {
        // Decisions + existing-names are filesystem/SAF queries: IO,
        // never the main thread (Batch C). Conflict dialog state is
        // set back on the main thread after the query returns.
        state.scope.launch {
            val (decisions, existing) = withContext(Dispatchers.IO) {
                sourceItems.associateWith {
                    FileEngine.pasteDecisionFor(it, dest, move)
                } to dest.existingNames()
            }
            startPasteChecked(sourceItems, dest, move, decisions, existing)
        }
    }

    val selectedItems = items?.filter { it.id in selection } ?: emptyList()
    // Liquid Glass: folder content recorded; selection/paste bars in
    // Scaffold's bottomBar slot are siblings ABOVE that layer.
    val browserBackdrop = rememberGlassBackdrop()

    Scaffold(
        topBar = {
            if (selection.isNotEmpty()) {
                // Count stays visible up top; every action lives in
                // the thumb-reach bottom bar (one-handed pass).
                TopAppBar(
                    title = {
                        Column {
                            Text("${selection.size} selected",
                                style = MaterialTheme.typography.titleMedium)
                            Text(formatSize(selectedItems.sumOf { it.size ?: 0 }),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { selection = emptySet() },
                            modifier = Modifier.size(48.dp)) {
                            Icon(FsIcons.Close, contentDescription = "Clear selection")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(GlassTokens.PanelAlpha, LocalGlassConfig.current.enabled))),
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(currentLabel, style = MaterialTheme.typography.titleLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(place.label, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (stack.size > 1) stack = stack.dropLast(1) else state.goBack()
                        }, modifier = Modifier.size(48.dp)) {
                            Icon(FsIcons.Back, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = { state.openRoute(Route.Search) },
                            modifier = Modifier.size(48.dp)) {
                            Icon(FsIcons.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { refreshTick++ }, modifier = Modifier.size(48.dp)) {
                            Icon(FsIcons.Refresh, contentDescription = "Refresh")
                        }
                        IconButton(onClick = { showOverflow = true },
                            modifier = Modifier.size(48.dp)) {
                            Icon(FsIcons.More, contentDescription = "Folder options")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        bottomBar = {
            AnimatedBottomBar(visible = selection.isNotEmpty()) {
                BottomActionBar(
                    backdrop = browserBackdrop,
                    leadingText = "${selection.size}",
                    actions = listOf(
                        BottomAction(FsIcons.Copy, "Copy") {
                            state.clipboard = selectedItems; state.clipboardMove = false
                            val n = selectedItems.size; selection = emptySet()
                            state.snackbar("Copied $n item(s) — open a folder and tap Paste")
                        },
                        BottomAction(FsIcons.Move, "Move") {
                            state.clipboard = selectedItems; state.clipboardMove = true
                            val n = selectedItems.size; selection = emptySet()
                            state.snackbar("Cut $n item(s) — open a folder and tap Paste")
                        },
                        BottomAction(FsIcons.Share, "Share") {
                            runCatching { shareItemsPublic(context, selectedItems) }
                                .onFailure { state.snackbar("Share failed: ${it.message}") }
                        },
                        BottomAction(FsIcons.Trash, "Delete", destructive = true) {
                            deleteItems = selectedItems
                        },
                        BottomAction(FsIcons.More, "More") { showOverflow = true },
                    ))
            }
            AnimatedBottomBar(
                visible = selection.isEmpty() && state.clipboard.isNotEmpty()) {
                // Paste bar: thumb-reach Paste/Cancel, count + mode.
                Box(Modifier.fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .glassSurface(browserBackdrop, RoundedCornerShape(28.dp),
                        surfaceAlpha = GlassTokens.PanelAlpha)
                    .clip(RoundedCornerShape(28.dp))) {
                    Column {
                        Row(Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${state.clipboard.size} item(s) " +
                                    if (state.clipboardMove) "cut" else "copied",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1)
                                Text(state.clipboard.firstOrNull()?.name ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { state.clipboard = emptyList() },
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Cancel")
                            }
                            Button(onClick = {
                                val dest = currentDest()
                                if (dest == null)
                                    state.snackbar("This folder cannot receive files.")
                                else startPaste(state.clipboard, dest,
                                    state.clipboardMove)
                            }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(FsIcons.Paste, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Paste here")
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (selection.isEmpty() && state.clipboard.isEmpty()) {
                FloatingActionButton(onClick = { showNewSheet = true },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(GlassTokens.PanelAlpha,
                            LocalGlassConfig.current.enabled)),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 0.dp, pressedElevation = 0.dp),
                    shape = RoundedCornerShape(20.dp)) {
                    Icon(FsIcons.Plus, contentDescription = "New")
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)
            .background(MaterialTheme.colorScheme.background)
            .recordGlassContent(browserBackdrop)) {
            // Breadcrumbs
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                stack.forEachIndexed { i, (id, label) ->
                    val isCurrent = i == stack.lastIndex
                    Box(
                        Modifier.glassTint(RoundedCornerShape(50),
                            if (isCurrent) GlassTokens.PanelAlpha else GlassTokens.ChipAlpha,
                            shadow = 0.dp)
                            .clickable {
                                if (!isCurrent) stack = stack.take(i + 1)
                            },
                    ) {
                        Text(label, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1)
                    }
                    if (!isCurrent) {
                        Icon(FsIcons.ChevronR, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (!listingComplete) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Loading folder… $loadingCount items so far",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Type filter chips
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val chips = listOf<Pair<String, FileKind?>>(
                    "All" to null, "Images" to FileKind.IMAGE, "Videos" to FileKind.VIDEO,
                    "Audio" to FileKind.AUDIO, "Docs" to FileKind.DOCUMENT,
                    "APKs" to FileKind.APK, "Archives" to FileKind.ARCHIVE)
                chips.forEach { (label, kind) ->
                    FilterChip(selected = typeFilter == kind,
                        onClick = { typeFilter = kind }, label = { Text(label, maxLines = 1, softWrap = false) },
                        colors = glassChipColors(), border = glassChipBorder(typeFilter == kind))
                }
            }

            if (isAndroidRestricted(currentId)) {
                Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(
                            alpha = glassTintAlpha(GlassTokens.CardAlpha,
                                LocalGlassConfig.current.enabled)))) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Restricted by Android", fontWeight = FontWeight.SemiBold)
                        Text("Other apps' folders inside Android/data and Android/obb " +
                            "cannot be opened directly, even with all-files access. " +
                            "Add one app's folder with the picker to browse it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { addAppFolder(true) },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Add an app folder")
                        }
                    }
                }
            }
            val list = items
            NavMotion("folder:$currentId", stack.size) {
            when {
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                permissionState != null -> if (isAndroidRestricted(currentId)) {
                    PermissionState(
                        "Android protects this folder",
                        permissionState!!,
                        primaryLabel = "Add an app folder with the picker",
                        onPrimary = { addAppFolder(true) },
                        secondaryLabel = "All-files access settings",
                        onSecondary = { openAllFilesSettings(context) },
                    )
                } else PermissionState(
                    "Access blocked by Android",
                    permissionState!!,
                    primaryLabel = "Open all-files access settings",
                    onPrimary = { openAllFilesSettings(context) },
                    secondaryLabel = "Add a folder with the picker instead",
                    onSecondary = { addAppFolder(false) },
                )
                errorState != null -> EmptyState("Could not open folder", errorState!!,
                    actionLabel = "Retry", onAction = { refreshTick++ })
                list.isEmpty() && isAndroidRestricted(currentId) -> EmptyState(
                    "Nothing Android will show here",
                    "This does not mean the folder is empty — Android hides other apps' " +
                    "data here. Add one app's folder with the picker above.",
                )
                list.isEmpty() -> EmptyState(
                    "This folder is empty",
                    if (showHidden) "No files here yet. Tap + to create a folder or text file."
                    else "No visible files. Hidden files may exist — turn on Show hidden in folder options.",
                    actionLabel = "New folder",
                    onAction = { showNewSheet = true },
                )
                prefs.viewMode == ViewMode.GRID -> {
                    val gs = state.gridState("browser-grid:${place.id}:$currentId")
                    TrackGridAnchor(state, "browser-grid:${place.id}:$currentId", gs,
                        list.map { it.id }, ready = listingComplete)
                    LazyVerticalGrid(
                        state = gs,
                        columns = GridCells.Adaptive(92.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(list, key = { it.id }) { item ->
                            FileGridCell(item, selected = item.id in selection,
                                showThumb = state.settings.thumbnails,
                                onTap = {
                                    if (selection.isNotEmpty()) {
                                        selection = if (item.id in selection) selection - item.id
                                                    else selection + item.id
                                    } else if (item.isFolder) {
                                        state.addRecent(item)
                                        stack = stack + (item.id to item.name)
                                    } else state.openItem(item, list)
                                },
                                onLongPress = { selection = selection + item.id },
                                onOverflow = { actionItem = item })
                        }
                    }
                }
                else -> {
                    val ls = state.listState("browser:${place.id}:$currentId")
                    TrackScrollAnchor(state, "browser:${place.id}:$currentId", ls,
                        list.map { it.id },
                        headerCount = if (prefs.viewMode == ViewMode.DETAILS) 1 else 0,
                        ready = listingComplete)
                    LazyColumn(state = ls,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 96.dp)) {
                        if (prefs.viewMode == ViewMode.DETAILS) {
                            item {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    Text("Name", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f))
                                    Text("Size", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(80.dp))
                                    Text("Modified", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(110.dp))
                                }
                            }
                        }
                        items(list, key = { it.id }) { item ->
                            if (prefs.viewMode == ViewMode.DETAILS) {
                                Row(Modifier.fillMaxWidth()
                                    .background(if (item.id in selection)
                                        MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.background)
                                    .clickable {
                                        if (selection.isNotEmpty()) {
                                            selection = if (item.id in selection) selection - item.id
                                                        else selection + item.id
                                        } else if (item.isFolder) {
                                            state.addRecent(item)
                                            stack = stack + (item.id to item.name)
                                        } else state.openItem(item, list)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    FileTile(item, 34, state.settings.thumbnails)
                                    Spacer(Modifier.width(12.dp))
                                    Text(item.name, modifier = Modifier.weight(1f),
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(if (item.isFolder) "—" else formatSize(item.size),
                                        modifier = Modifier.width(80.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatDate(item.modifiedAt),
                                        modifier = Modifier.width(110.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    IconButton(onClick = { actionItem = item },
                                        modifier = Modifier.size(48.dp)) {
                                        Icon(FsIcons.More, contentDescription = "More actions for ${item.name}")
                                    }
                                }
                            } else {
                                FileListRow(item, selected = item.id in selection,
                                    selectionMode = selection.isNotEmpty(),
                                    compact = state.settings.compactRows,
                                    showThumb = state.settings.thumbnails,
                                    onTap = {
                                        if (selection.isNotEmpty()) {
                                            selection = if (item.id in selection) selection - item.id
                                                        else selection + item.id
                                        } else if (item.isFolder) {
                                            state.addRecent(item)
                                            stack = stack + (item.id to item.name)
                                        } else state.openItem(item, list)
                                    },
                                    onLongPress = { selection = selection + item.id },
                                    onOverflow = { actionItem = item })
                            }
                        }
                    }
                }
            }
            }
        }
    }

    // ---- Overflow menu (folder / selection) ----
    if (showOverflow) {
        ModalBottomSheet(onDismissRequest = { showOverflow = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                if (selection.isNotEmpty()) {
                    if (selectedItems.size == 1) {
                        ActionRow(FsIcons.Edit, "Rename") {
                            renameItem = selectedItems.first()
                            showOverflow = false
                        }
                    }
                    ActionRow(FsIcons.SelectAll, "Select all") {
                        selection = items?.map { it.id }?.toSet() ?: emptySet()
                        showOverflow = false
                    }
                    ActionRow(FsIcons.Bookmark, "Bookmark selected") {
                        selectedItems.forEach { if (!state.isBookmarked(it)) state.toggleBookmark(it) }
                        showOverflow = false
                    }
                    ActionRow(FsIcons.Info, "Properties") {
                        propertiesItem = selectedItems.firstOrNull()
                        showOverflow = false
                    }
                } else {
                    ActionRow(FsIcons.Sort, "Sort & view") {
                        showOverflow = false; showSortSheet = true
                    }
                    ActionRow(FsIcons.Eye, if (showHidden) "Hide hidden files" else "Show hidden files") {
                        state.savePrefs(currentId, prefs.copy(showHidden = !showHidden))
                        showOverflow = false
                    }
                    ActionRow(FsIcons.SelectAll, "Select all") {
                        selection = items?.map { it.id }?.toSet() ?: emptySet()
                        showOverflow = false
                    }
                    ActionRow(FsIcons.Bookmark, "Bookmark this folder") {
                        state.toggleBookmark(FsItem(currentId, currentLabel, true, placeId = place.id))
                        showOverflow = false
                    }
                    ActionRow(FsIcons.Info, "Folder properties") {
                        propertiesItem = FsItem(currentId, currentLabel, true, placeId = place.id)
                        showOverflow = false
                    }
                }
            }
        }
    }

    // ---- New sheet ----
    if (showNewSheet) {
        var newName by remember { mutableStateOf("") }
        var newKind by remember { mutableStateOf("folder") }
        var nameError by remember { mutableStateOf<String?>(null) }
        ModalBottomSheet(onDismissRequest = { showNewSheet = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text("New", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = newKind == "folder",
                        onClick = { newKind = "folder" }, label = { Text("Folder", maxLines = 1, softWrap = false) },
                        colors = glassChipColors(), border = glassChipBorder(newKind == "folder"))
                    FilterChip(selected = newKind == "file",
                        onClick = { newKind = "file" }, label = { Text("Text file", maxLines = 1, softWrap = false) },
                        colors = glassChipColors(), border = glassChipBorder(newKind == "file"))
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it; nameError = null },
                    label = { Text(if (newKind == "folder") "Folder name" else "File name (e.g. notes.txt)") },
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    val existing = items?.map { it.name }?.toSet() ?: emptySet()
                    val err = validateName(newName, existing)
                    if (err != null) { nameError = err; return@Button }
                    val dest = currentDest()
                    if (dest == null) {
                        nameError = "This folder is read-only here."
                        return@Button
                    }
                    state.scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            val createdName = if (newKind == "folder") newName.trim()
                                else if (newName.contains('.')) newName.trim()
                                else newName.trim() + ".txt"
                            val r = if (newKind == "folder")
                                FileEngine.createFolder(dest, createdName)
                            else FileEngine.createTextFile(dest, createdName)
                            if (r == null) FileEngine.scanCreated(context, dest, createdName)
                            r
                        }
                        if (result == null) {
                            showNewSheet = false
                            state.snackbar("Created ${newName.trim()}")
                            refreshTick++
                        } else nameError = result
                    }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Create") }
            }
        }
    }

    // ---- Sort & view sheet ----
    if (showSortSheet) {
        ModalBottomSheet(onDismissRequest = { showSortSheet = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text("Sort & view", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                Text("VIEW", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ViewMode.entries.forEach { vm ->
                        FilterChip(selected = prefs.viewMode == vm,
                            onClick = { state.savePrefs(currentId, prefs.copy(viewMode = vm)) },
                            label = { Text(vm.name.lowercase().replaceFirstChar { it.uppercase() }, maxLines = 1, softWrap = false) })
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("SORT BY", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                SortKey.entries.forEach { key ->
                    Row(Modifier.fillMaxWidth().clickable {
                        state.savePrefs(currentId, prefs.copy(sortKey = key))
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = prefs.sortKey == key,
                            onClick = { state.savePrefs(currentId, prefs.copy(sortKey = key)) })
                        Text(key.name.lowercase().replaceFirstChar { it.uppercase() })
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ascending", modifier = Modifier.weight(1f))
                    GlassSwitch(checked = prefs.ascending,
                        onCheckedChange = { state.savePrefs(currentId, prefs.copy(ascending = it)) })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Folders first", modifier = Modifier.weight(1f))
                    GlassSwitch(checked = prefs.foldersFirst,
                        onCheckedChange = { state.savePrefs(currentId, prefs.copy(foldersFirst = it)) })
                }
            }
        }
    }

    // ---- Item action sheet ----
    actionItem?.let { item ->
        ModalBottomSheet(onDismissRequest = { actionItem = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FileTile(item, 44, state.settings.thumbnails)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(item.name, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (item.isFolder) "Folder" else "${formatSize(item.size)} · ${formatDate(item.modifiedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
                ActionRow(FsIcons.Play, "Open") {
                    actionItem = null
                    if (item.isFolder) {
                        state.addRecent(item); stack = stack + (item.id to item.name)
                    } else state.openItem(item, items ?: emptyList())
                }
                if (!item.isFolder) {
                    ActionRow(FsIcons.OpenWith, "Open with") {
                        actionItem = null
                        openWith(context, item)?.let { state.snackbar(it) }
                    }
                    ActionRow(FsIcons.Share, "Share") {
                        actionItem = null
                        runCatching { shareItemsPublic(context, listOf(item)) }
                            .onFailure { state.snackbar("Share failed: ${it.message}") }
                    }
                }
                ActionRow(FsIcons.Copy, "Copy") {
                    actionItem = null
                    state.clipboard = listOf(item); state.clipboardMove = false
                    state.snackbar("Copied — open a folder and tap Paste")
                }
                ActionRow(FsIcons.Move, "Move") {
                    actionItem = null
                    state.clipboard = listOf(item); state.clipboardMove = true
                    state.snackbar("Cut — open a folder and tap Paste")
                }
                ActionRow(FsIcons.FolderOpen, "Copy to…") {
                    actionItem = null; destPickerFor = listOf(item) to false
                }
                ActionRow(FsIcons.FolderOpen, "Move to…") {
                    actionItem = null; destPickerFor = listOf(item) to true
                }
                ActionRow(FsIcons.Edit, "Rename") {
                    actionItem = null; renameItem = item
                }
                ActionRow(FsIcons.Bookmark,
                    if (state.isBookmarked(item)) "Remove bookmark" else "Bookmark") {
                    actionItem = null; state.toggleBookmark(item)
                }
                ActionRow(FsIcons.Info, "Properties") {
                    actionItem = null; propertiesItem = item
                }
                HorizontalDivider()
                ActionRow(FsIcons.Trash,
                    if (isTrashable(item)) "Move to Recycle Bin" else "Delete permanently",
                    destructive = true) {
                    actionItem = null; deleteItems = listOf(item)
                }
            }
        }
    }

    // ---- Destination picker ----
    destPickerFor?.let { (sourceItems, move) ->
        LaunchedEffect(Unit) { state.refreshPlaces() }
        ModalBottomSheet(onDismissRequest = { destPickerFor = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(if (move) "Move to" else "Copy to",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                state.places().forEach { p ->
                    ActionRow(
                        when (p.kind) {
                            PlaceKind.INTERNAL -> FsIcons.Phone
                            PlaceKind.VOLUME -> FsIcons.SdCard
                            else -> FsIcons.FolderOpen
                        },
                        p.label,
                        reason = if (p.available) "Root folder" else "Not available",
                        enabled = p.available,
                    ) {
                        destPickerFor = null
                        val dest: FileEngine.Dest = if (p.kind == PlaceKind.SAF) {
                            FileEngine.Dest.SafDest(context, Uri.parse(p.rootRef))
                        } else FileEngine.Dest.Path(File(p.rootRef))
                        startPaste(sourceItems, dest, move)
                    }
                }
                Text("Tip: Copy/Cut then Paste lets you pick any subfolder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
    }

    // ---- Rename dialog ----
    renameItem?.let { item ->
        var newName by remember(item.id) { mutableStateOf(item.name) }
        var nameError by remember(item.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { renameItem = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it; nameError = null },
                    label = { Text("New name") }, singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    val existing = (items?.map { it.name }?.toSet() ?: emptySet()) - item.name
                    val err = validateName(newName, existing)
                    if (err != null) { nameError = err; return@Button }
                    state.scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            FileEngine.rename(context, item, newName.trim())
                        }
                        if (result == null) {
                            renameItem = null
                            state.snackbar("Renamed to ${newName.trim()}")
                            refreshTick++
                        } else nameError = result
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameItem = null }) { Text("Cancel") }
            },
        )
    }

    // ---- Delete confirm (Recycle Bin aware) ----
    deleteItems?.let { toDelete ->
        DeleteItemsDialog(state, toDelete,
            onDismiss = { deleteItems = null },
            onDone = {
                deleteItems = null
                selection = emptySet()
                refreshTick++
            })
    }

    // ---- Conflict dialog (one at a time, apply-to-all) ----
    conflictQueue.firstOrNull()?.let { conflictItem ->
        var applyAll by remember(conflictItem.id) { mutableStateOf(false) }
        fun decide(action: ConflictAction) {
            val newDecisions = if (applyAll) {
                conflictDecisions + conflictQueue.associate { it.name to action }
            } else {
                conflictDecisions + (conflictItem.name to action)
            }
            conflictDecisions = newDecisions
            val remaining = if (applyAll) emptyList() else conflictQueue.drop(1)
            conflictQueue = remaining
            if (remaining.isEmpty()) {
                pendingPaste?.let { (sourceItems, dest) ->
                    runPaste(sourceItems, dest, pendingMove, newDecisions)
                }
                pendingPaste = null
            }
        }
        AlertDialog(
            onDismissRequest = {
                conflictQueue = emptyList(); pendingPaste = null
                state.snackbar("Paste cancelled — nothing was changed.")
            },
            title = { Text("Already exists here") },
            text = {
                Column {
                    Text("\"${conflictItem.name}\" already exists in the destination" +
                        (conflictItem.size?.let { " (incoming ${formatSize(it)})" } ?: "") + ".",
                        style = MaterialTheme.typography.bodyMedium)
                    if (conflictQueue.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Text("${conflictQueue.size} conflicts in total.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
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

    // ---- Properties sheet ----
    propertiesItem?.let { item ->
        PropertiesSheet(state, item) { propertiesItem = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PropertiesSheet(state: AppState, item: FsItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var folderInfo by remember(item.id) { mutableStateOf<Pair<Long, Int>?>(null) }
    var dimensions by remember(item.id) { mutableStateOf<String?>(null) }
    var hash by remember(item.id) { mutableStateOf<String?>(null) }
    var hashing by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id) {
        val job = coroutineContext[Job]
        val cancelled = { job?.isActive != true }
        if (item.isFolder && !item.id.startsWith("content://")) {
            folderInfo = withContext(Dispatchers.IO) {
                FileEngine.folderSize(item.id, isCancelled = cancelled) }
        }
        if (item.kind == FileKind.IMAGE) {
            dimensions = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = android.graphics.BitmapFactory.Options()
                        .apply { inJustDecodeBounds = true }
                    val input = FileEngine.openInput(context, item)
                        ?: return@runCatching null
                    input.use {
                        android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                    if (bounds.outWidth > 0)
                        "${bounds.outWidth} × ${bounds.outHeight} px" else null
                }.getOrNull()
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTile(item, 48, state.settings.thumbnails)
                Spacer(Modifier.width(12.dp))
                Text(item.name, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
            val rows = mutableListOf<Pair<String, String>>()
            fun row(label: String, value: String) { rows.add(label to value) }
            row("Type", if (item.isFolder) "Folder" else
                "${item.kind.name.lowercase().replaceFirstChar { it.uppercase() }} (${item.mimeType ?: mimeForName(item.name)})")
            row("Size", when {
                item.isFolder -> folderInfo?.let { "${formatSize(it.first)} · ${it.second} items inside" }
                    ?: "Calculating…"
                else -> formatSize(item.size) + (item.size?.let { " ($it bytes)" } ?: "")
            })
            dimensions?.let { row("Dimensions", it) }
            row("Modified", formatDateTime(item.modifiedAt))
            row("Location", FileEngine.displayPath(item))
            row("Access", if (item.canWrite) "Read & write" else "Read only here")
            rows.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(120.dp))
                    Text(value, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f))
                }
            }
            if (!item.isFolder) {
                Spacer(Modifier.height(12.dp))
                if (hash != null) {
                    Text("SHA-256", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(hash!!, style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace))
                } else {
                    OutlinedButton(
                        onClick = {
                            hashing = true
                            state.scope.launch {
                                hash = withContext(Dispatchers.IO) {
                                    FileEngine.sha256(context, item) { }
                                }
                                hashing = false
                                if (hash == null) state.snackbar("Could not read file for hashing.")
                            }
                        },
                        enabled = !hashing, modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(if (hashing) "Computing hash…" else "Compute SHA-256") }
                }
            }
        }
    }
}

// ---------------- Preview screen ----------------

private fun editWith(context: android.content.Context, item: FsItem): String? {
    return try {
        val uri = FileEngine.itemUri(context, item)
        val intent = Intent(Intent.ACTION_EDIT).apply {
            setDataAndType(uri, item.mimeType ?: mimeForName(item.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Edit")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: android.content.ActivityNotFoundException) {
        "No editor app on this phone can edit this file."
    } catch (e: Exception) {
        "Could not open an editor: ${e.message}"
    }
}

private fun setWallpaper(context: android.content.Context, item: FsItem): String? {
    return try {
        val uri = FileEngine.itemUri(context, item)
        val crop = runCatching {
            android.app.WallpaperManager.getInstance(context)
                .getCropAndSetWallpaperIntent(uri)
        }.getOrNull()
        val intent = (crop ?: Intent(Intent.ACTION_ATTACH_DATA).apply {
            setDataAndType(uri, item.mimeType ?: "image/*")
            putExtra("mimeType", item.mimeType ?: "image/*")
        }).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Set as wallpaper")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: android.content.ActivityNotFoundException) {
        "No wallpaper app on this phone can set this image."
    } catch (e: Exception) {
        "Could not set wallpaper: ${e.message}"
    }
}

private fun viewInGallery(context: android.content.Context, item: FsItem): String? {
    return try {
        val uri = FileEngine.itemUri(context, item)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType ?: mimeForName(item.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        null
    } catch (e: android.content.ActivityNotFoundException) {
        "No gallery app on this phone can show this file."
    } catch (e: Exception) {
        "Could not open the gallery: ${e.message}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(state: AppState, item: FsItem, siblings: List<FsItem>) {
    val context = LocalContext.current
    var showActions by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    // The item actually shown (image pager page / after rename);
    // every bottom action acts on this one.
    var current by remember(item.id) { mutableStateOf(item) }
    var localSiblings by remember(item.id) { mutableStateOf(siblings) }
    val mediaPattern = current.kind == FileKind.IMAGE ||
        (current.kind == FileKind.VIDEO && mediaItems(localSiblings).size > 1)
    if (current.kind == FileKind.VIDEO && mediaItems(localSiblings).size <= 1) {
        VideoPreview(
            item = current,
            onBack = state.goBack,
            isFavorite = state.isBookmarked(current),
            onToggleFavorite = { state.toggleBookmark(current) },
            onSend = {
                runCatching { shareItemsPublic(context, listOf(current)) }
                    .onFailure { state.snackbar("Share failed: ${it.message}") }
            },
            onDelete = { confirmDelete = true },
            onDetails = { showProperties = true },
            onOpenOther = {
                openWith(context, current)?.let { state.snackbar(it) } },
            onCopy = {
                state.clipboard = listOf(current); state.clipboardMove = false
                state.snackbar("Copied — open a folder and tap Paste") },
            onMessage = { state.snackbar(it); state.resumeTick++ },
        )
    } else {
    val previewBackdrop = rememberGlassBackdrop()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .recordGlassContent(previewBackdrop)
        .padding(bottom = 92.dp)) {
        if (mediaPattern) {
            // Reference layout exactly: back top-left, centred
            // date with grey time under it, no filename crowding.
            val stamp = current.addedAt ?: current.modifiedAt
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = state.goBack, modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Back, contentDescription = "Back",
                        modifier = Modifier.size(26.dp))
                }
                Column(Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stamp?.let {
                            java.text.SimpleDateFormat("MMM d, yyyy",
                                java.util.Locale.getDefault()).format(java.util.Date(it))
                        } ?: current.name,
                        style = MaterialTheme.typography.titleLarge, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    stamp?.let {
                        Text(
                            java.text.SimpleDateFormat("HH:mm",
                                java.util.Locale.getDefault()).format(java.util.Date(it)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.size(48.dp))
            }
        } else {
            PushedTopBar(current.name,
                subtitle = "${formatSize(current.size)} · ${formatDate(current.modifiedAt)}",
                onBack = state.goBack,
                actions = {
                    IconButton(onClick = { showActions = true },
                        modifier = Modifier.size(48.dp)) {
                        Icon(FsIcons.More, contentDescription = "More actions")
                    }
                })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (current.kind) {
                FileKind.IMAGE, FileKind.VIDEO -> ImagePreview(current, localSiblings) { shown ->
                    if (shown.id != current.id) current = shown
                }
                FileKind.AUDIO -> MediaPreview(current)
                FileKind.PDF -> PdfPreview(current)
                FileKind.TEXT, FileKind.CODE, FileKind.SPREADSHEET ->
                    TextPreview(current) { newText ->
                        val targetItem = current
                        state.scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    // Safe save: write temp, then rename over original.
                                    val target = File(targetItem.id)
                                    val temp = File(target.parentFile,
                                        ".${target.name}.filespace-tmp")
                                    temp.writeText(newText)
                                    if (!temp.renameTo(target)) {
                                        temp.copyTo(target, overwrite = true); temp.delete()
                                    }
                                    true
                                }.getOrDefault(false)
                            }
                            state.snackbar(if (ok) "Saved ${targetItem.name}"
                                else "Save failed — file may be read-only.")
                        }
                    }
                else -> Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    FileTile(current, 88, showThumb = false)
                    Spacer(Modifier.height(16.dp))
                    Text(current.name, style = MaterialTheme.typography.titleMedium)
                    Text("${formatSize(current.size)} · ${current.extension.uppercase()} file",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("FileSpace has no built-in viewer for this type yet. " +
                        "Use Open with or Share below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        if (mediaPattern) {
            // Reference bottom exactly: Send / Edit / Delete / More,
            // as a floating Liquid Glass pill sibling above the
            // recorded preview layer (real blur over the photo edge).
            BottomActionBar(backdrop = previewBackdrop, actions = listOf(
                BottomAction(FsIcons.Send, "Send") {
                    runCatching { shareItemsPublic(context, listOf(current)) }
                        .onFailure { state.snackbar("Share failed: ${it.message}") }
                },
                BottomAction(FsIcons.EditNote, "Edit") {
                    // In-app editor for photos (v0.2.1); external for video.
                    if (current.kind == FileKind.IMAGE) showEditor = true
                    else editWith(context, current)?.let { state.snackbar(it) }
                },
                BottomAction(FsIcons.Trash, "Delete", destructive = true) {
                    confirmDelete = true
                },
                BottomAction(FsIcons.MoreH, "More") { showActions = true },
            ))
        } else {
            // Audio/PDF/text/unknown: front actions on first open.
            BottomActionBar(backdrop = previewBackdrop, actions = listOf(
                BottomAction(FsIcons.Info, "Info") { showProperties = true },
                BottomAction(FsIcons.Share, "Share") {
                    runCatching { shareItemsPublic(context, listOf(current)) }
                        .onFailure { state.snackbar("Share failed: ${it.message}") }
                },
                BottomAction(FsIcons.Edit, "Rename") { renameOpen = true },
                BottomAction(FsIcons.OpenWith, "Open with") {
                    openWith(context, current)?.let { state.snackbar(it) }
                },
                BottomAction(FsIcons.Trash, "Delete", destructive = true) {
                    confirmDelete = true
                },
            ))
        }
    }
    // More popup anchored bottom-right above More (reference):
    // dimmed screen, rounded theme-aware card, exact item order.
    if (showActions && mediaPattern) {
        Box(Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
            .clickable { showActions = false })
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(
                GlassTokens.DialogAlpha, LocalGlassConfig.current.enabled)),
            shadowElevation = 0.dp, // single surface, no grey frame
            modifier = Modifier.align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 12.dp, bottom = 84.dp)
                .widthIn(min = 260.dp, max = 320.dp),
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                @Composable
                fun MoreRow(label: String, onClick: () -> Unit) {
                    Text(label, style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { showActions = false; onClick() }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .heightIn(min = 28.dp))
                }
                MoreRow(
                    if (state.isBookmarked(current)) "Remove from favorites"
                    else "Add to favorites") { state.toggleBookmark(current) }
                if (current.kind == FileKind.IMAGE) {
                    MoreRow("Set as wallpaper") {
                        setWallpaper(context, current)?.let { state.snackbar(it) }
                    }
                    MoreRow("View in Gallery") {
                        viewInGallery(context, current)?.let { state.snackbar(it) }
                    }
                }
                MoreRow("Open in another app") {
                    openWith(context, current)?.let { state.snackbar(it) }
                }
                MoreRow("Details") { showProperties = true }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                MoreRow("Rename") { renameOpen = true }
                MoreRow("Copy") {
                    state.clipboard = listOf(current); state.clipboardMove = false
                    state.snackbar("Copied — open a folder and tap Paste")
                }
                MoreRow("Move") {
                    state.clipboard = listOf(current); state.clipboardMove = true
                    state.snackbar("Cut — open a folder and tap Paste")
                }
            }
        }
    }
    }
    }
    if (showActions && !mediaPattern) {
        ModalBottomSheet(onDismissRequest = { showActions = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                ActionRow(FsIcons.Copy, "Copy") {
                    showActions = false
                    state.clipboard = listOf(current); state.clipboardMove = false
                    state.snackbar("Copied — open a folder and tap Paste")
                }
                ActionRow(FsIcons.Move, "Move") {
                    showActions = false
                    state.clipboard = listOf(current); state.clipboardMove = true
                    state.snackbar("Cut — open a folder and tap Paste")
                }
                ActionRow(FsIcons.Bookmark,
                    if (state.isBookmarked(current)) "Remove bookmark" else "Bookmark") {
                    showActions = false; state.toggleBookmark(current)
                }
            }
        }
    }
    if (showEditor) {
        PhotoEditor(current, onClose = { showEditor = false },
            onSaved = { msg -> state.snackbar(msg); state.resumeTick++ })
    }
    if (renameOpen) {
        var newName by remember(current.id) { mutableStateOf(current.name) }
        var nameError by remember(current.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it; nameError = null },
                    label = { Text("New name") }, singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    val existing = (localSiblings.map { it.name }.toSet()) - current.name
                    val err = validateName(newName, existing)
                    if (err != null) { nameError = err; return@Button }
                    val old = current
                    state.scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            FileEngine.rename(context, old, newName.trim())
                        }
                        if (result == null) {
                            val renamed = old.copy(
                                name = newName.trim(),
                                id = if (old.id.startsWith("content://")) old.id
                                     else File(File(old.id).parentFile,
                                         newName.trim()).absolutePath)
                            state.invalidateItemCaches(old.id)
                            localSiblings = localSiblings.map {
                                if (it.id == old.id) renamed else it }
                            current = renamed
                            renameOpen = false
                            state.snackbar("Renamed to ${newName.trim()}")
                        } else nameError = result
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("Cancel") }
            },
        )
    }
    if (showProperties) PropertiesSheet(state, current) { showProperties = false }
    if (confirmDelete) {
        // Safe flow unchanged (Recycle Bin/confirmation/space shown
        // in the dialog); afterwards back to the list at its exact
        // scroll position — pager can never crash/jump on delete.
        DeleteItemsDialog(state, listOf(current),
            onDismiss = { confirmDelete = false },
            onDone = { confirmDelete = false; state.goBack() })
    }
}
