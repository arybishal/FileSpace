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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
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
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { state.openRoute(Route.Search) }, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Search, contentDescription = "Search", modifier = Modifier.size(27.dp))
            }
            IconButton(onClick = onTune, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Tune, contentDescription = "Sort and view options", modifier = Modifier.size(26.dp))
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.More, contentDescription = "More", modifier = Modifier.size(26.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Cloud") },
                        leadingIcon = { Icon(FsIcons.Cloud, null) },
                        onClick = { menuOpen = false; state.openRoute(Route.Cloud) })
                    DropdownMenuItem(text = { Text("Storage") },
                        leadingIcon = { Icon(FsIcons.Storage, null) },
                        onClick = { menuOpen = false; state.openRoute(Route.Storage) })
                    DropdownMenuItem(text = { Text("Recycle Bin") },
                        leadingIcon = { Icon(FsIcons.Trash, null) },
                        onClick = { menuOpen = false; state.openRoute(Route.RecycleBin) })
                    DropdownMenuItem(text = { Text("Transfers") },
                        leadingIcon = { Icon(FsIcons.Swap, null) },
                        onClick = { menuOpen = false; state.openRoute(Route.Transfers) })
                    DropdownMenuItem(text = { Text("Settings") },
                        leadingIcon = { Icon(FsIcons.Settings, null) },
                        onClick = { menuOpen = false; state.openRoute(Route.Settings) })
                }
            }
        }
        Text(title, fontSize = 40.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp))
    }
}

/** Reference category card: light-grey rounded card, coloured icon square. */
@Composable
fun CategoryCard(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                 color: Color, count: Int?, locked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(color),
            contentAlignment = Alignment.Center) {
            Icon(if (locked) FsIcons.Lock else icon, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            if (count != null) Text("$count items", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else if (locked) Text("Locked", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** Honest Android-folder explanation card (Files/Browse + Settings). */
@Composable
fun AndroidAccessCard(state: AppState, onAddAppFolder: () -> Unit) {
    val context = LocalContext.current
    val allFiles = FileEngine.isAllFilesAccess()
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(FsIcons.Android, null, tint = Color(0xFF1B7A43),
                    modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text("Android folder access", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "With all-files access FileSpace can browse the Android folder and " +
                "everything Android permits (for example Android/media). Android itself " +
                "blocks other apps' folders inside Android/data and Android/obb — no file " +
                "manager can open those directly, even with all-files access.\n\n" +
                "Workaround: add one app's folder with the system picker. Android lets you " +
                "grant that single folder, and FileSpace saves it as a place.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { openAllFilesSettings(context) },
                    modifier = Modifier.height(48.dp)) {
                    Text(if (allFiles) "All-files access: On" else "Allow all-files access")
                }
                OutlinedButton(onClick = onAddAppFolder, modifier = Modifier.height(48.dp)) {
                    Text("Add app folder")
                }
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
    // MediaStore-owned items: system delete-consent flow (API 30+).
    var pendingMedia by remember { mutableStateOf<List<FsItem>>(emptyList()) }
    val deleteRequestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val done = result.resultCode == Activity.RESULT_OK
        state.snackbar(if (done) "Deleted ${pendingMedia.size} item(s) permanently"
                       else "Delete cancelled — nothing was deleted")
        pendingMedia = emptyList()
        onDone()
    }

    fun runDelete() {
        busy = true
        state.scope.launch {
            val messages = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                var trashed = 0; val trashFailed = mutableListOf<String>()
                for (item in trashable) {
                    if (Trash.moveToTrash(context, item) != null) trashed++
                    else trashFailed.add(item.name)
                }
                if (trashed > 0) messages.add(
                    "Moved $trashed item(s) to Recycle Bin — permanently deleted after 7 days")
                if (trashFailed.isNotEmpty()) messages.add(
                    "Could not move to Recycle Bin (left untouched): ${trashFailed.joinToString(", ")}")
                val pathPermanent = permanent.filterNot { it.id.startsWith("content://") }
                if (pathPermanent.isNotEmpty()) {
                    val r = FileEngine.delete(context, pathPermanent)
                    if (r.succeeded > 0) messages.add("Permanently deleted ${r.succeeded} item(s)")
                    if (r.failed.isNotEmpty()) messages.add(
                        "Could not delete: ${r.failed.joinToString(", ")}")
                }
            }
            val media = permanent.filter { it.id.startsWith("content://") }
            if (media.isNotEmpty() && Build.VERSION.SDK_INT >= 30) {
                pendingMedia = media
                val pending = runCatching {
                    MediaStore.createDeleteRequest(
                        context.contentResolver, media.map { Uri.parse(it.id) })
                }.getOrNull()
                if (pending != null) {
                    messages.forEach { state.snackbar(it) }
                    deleteRequestLauncher.launch(
                        IntentSenderRequest.Builder(pending.intentSender).build())
                    busy = false
                    return@launch
                }
            } else if (media.isNotEmpty()) {
                var ok = 0
                withContext(Dispatchers.IO) {
                    for (item in media) {
                        ok += runCatching {
                            context.contentResolver.delete(Uri.parse(item.id), null, null)
                        }.getOrDefault(0)
                    }
                }
                messages.add(if (ok > 0) "Permanently deleted $ok item(s)"
                             else "Android would not delete these items from here")
            }
            busy = false
            messages.forEach { state.snackbar(it) }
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
                    "permanently deleted after 7 days. You can restore them from the bin " +
                    "until then.",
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
                modifier = Modifier.height(48.dp)) {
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

/** Long-press / overflow action sheet shared by Recent + Category lists. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemActionSheet(state: AppState, item: FsItem, siblings: List<FsItem>,
                    onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var showProperties by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            ActionRow(FsIcons.OpenWith, "Open") {
                onDismiss(); state.openItem(item, siblings)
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
            ActionRow(FsIcons.Bookmark,
                if (state.isBookmarked(item)) "Remove bookmark" else "Bookmark") {
                onDismiss(); state.toggleBookmark(item)
            }
            ActionRow(FsIcons.Info, "Properties") { showProperties = true }
            HorizontalDivider()
            ActionRow(FsIcons.Trash,
                if (isTrashable(item)) "Move to Recycle Bin" else "Delete permanently",
                destructive = true) { confirmDelete = true }
        }
    }
    if (showProperties) PropertiesSheet(state, item) { showProperties = false }
    if (confirmDelete) {
        DeleteItemsDialog(state, listOf(item),
            onDismiss = { confirmDelete = false },
            onDone = { confirmDelete = false; onDismiss(); onChanged() })
    }
}

// ---------- Recent tab (Home): newest device files first ----------

@Composable
fun RecentHomeScreen(state: AppState) {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf<List<VolumeInfo>>(emptyList()) }
    var recent by remember { mutableStateOf<List<FsItem>?>(null) }
    var binCount by remember { mutableStateOf(0) }
    var binSize by remember { mutableStateOf(0L) }
    var mediaGranted by remember { mutableStateOf(hasMediaPermission(context)) }
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        mediaGranted = hasMediaPermission(context)
    }
    // Reload on first show and every foreground resume, so a file just
    // added to the device appears first without restarting the app.
    LaunchedEffect(state.resumeTick, mediaGranted) {
        withContext(Dispatchers.IO) {
            volumes = FileEngine.volumes(context)
            recent = FileEngine.recentFiles(context, limit = 10)
            val entries = Trash.entries(context)
            binCount = entries.size; binSize = entries.sumOf { it.size }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ReferenceHeader(state, "Recent") { state.openRoute(Route.Settings) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                val main = volumes.firstOrNull()
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
                        .clickable { state.openRoute(Route.Storage) },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        if (main == null) {
                            Text("Storage", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("Calculating…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(main.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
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
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(18.dp)) {
                            Text("See the newest files on this device",
                                fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("Allow media access and the latest photo, video, download " +
                                "or document you add will show here first.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { permLauncher.launch(mediaPermissions()) },
                                modifier = Modifier.height(48.dp)) { Text("Allow media access") }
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
                    FileListRow(item, selected = false, selectionMode = false,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { state.openItem(item, list) },
                        onLongPress = { actionItem = item },
                        onOverflow = { actionItem = item })
                }
            }
            item { SectionHeader("Recycle Bin") }
            item {
                SettingsRow(FsIcons.Trash, "Recycle Bin",
                    if (binCount == 0) "Empty — deleted files stay here for 7 days"
                    else "$binCount item(s) · ${formatSize(binSize)} · auto-deleted after 7 days",
                    onClick = { state.openRoute(Route.RecycleBin) })
            }
            if (state.bookmarks.isNotEmpty()) {
                item { SectionHeader("Bookmarks", "See all") { state.openRoute(Route.AllBookmarks) } }
                items(state.bookmarks.take(5)) { b ->
                    SettingsRow(FsIcons.Bookmark, b.label, if (b.isFolder) "Folder" else "File",
                        onClick = {
                            state.openItem(FsItem(b.itemId, b.label, b.isFolder, placeId = b.placeId),
                                emptyList())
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
                                emptyList())
                        })
                }
            }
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
    var recent by remember { mutableStateOf<List<FsItem>?>(null) }
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    LaunchedEffect(state.resumeTick) {
        recent = withContext(Dispatchers.IO) { FileEngine.recentFiles(context, limit = 300) }
    }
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
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = false, selectionMode = false,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { state.openItem(item, list) },
                        onLongPress = { actionItem = item },
                        onOverflow = { actionItem = item })
                }
            }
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
    var counts by remember { mutableStateOf<Map<String, Int?>>(emptyMap()) }
    var mediaGranted by remember { mutableStateOf(hasMediaPermission(context)) }
    var rootItems by remember { mutableStateOf<List<FsItem>?>(null) }
    var rootError by remember { mutableStateOf<String?>(null) }
    var binCount by remember { mutableStateOf(0) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var sortKey by remember { mutableStateOf(SortKey.NAME) }
    var ascending by remember { mutableStateOf(true) }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        mediaGranted = hasMediaPermission(context)
    }
    val internalRoot = remember { FileEngine.internalRoot() }
    LaunchedEffect(state.resumeTick, mediaGranted, sortKey, ascending) {
        withContext(Dispatchers.IO) {
            counts = FileEngine.categories.associate {
                it.key to FileEngine.categoryCount(context, it.key)
            }
            when (val r = FileEngine.listPath("internal", internalRoot.absolutePath)) {
                is ListResult.Ok -> {
                    rootItems = sortItems(
                        filterItems(r.items, state.settings.showHidden, null),
                        FolderPrefs(sortKey, ascending, foldersFirst = true))
                    rootError = null
                }
                is ListResult.PermissionDenied -> { rootItems = emptyList(); rootError = r.reason }
                is ListResult.Error -> { rootItems = emptyList(); rootError = r.message }
            }
            binCount = Trash.entries(context).size
        }
    }
    val firstKeys = listOf("documents", "images", "videos", "audio")
    val moreKeys = listOf("downloads", "apks", "archives", "large")
    val shownKeys = if (expanded) firstKeys + moreKeys else firstKeys

    Column(Modifier.fillMaxSize()) {
        ReferenceHeader(state, "Browse") { showSortSheet = true }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                SectionHeader("Type", if (expanded) "Less" else "More") { expanded = !expanded }
            }
            item {
                Column(
                    Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    shownKeys.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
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
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 26.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Internal storage", fontSize = 15.sp,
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
                    Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Folder access is off", fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold)
                            Text(rootError!!, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { openAllFilesSettings(context) },
                                    modifier = Modifier.height(48.dp)) {
                                    Text("Allow all-files access")
                                }
                                OutlinedButton(onClick = { addFolder(false) },
                                    modifier = Modifier.height(48.dp)) { Text("Add a folder") }
                            }
                        }
                    }
                }
                list.isEmpty() -> item {
                    Text("Internal storage is empty.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                else -> items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = false, selectionMode = false,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { state.openItem(item, list) },
                        onLongPress = {
                            state.openRoute(Route.Browser(
                                Place("internal", "Internal storage", PlaceKind.INTERNAL,
                                    internalRoot.absolutePath),
                                internalRoot.absolutePath, "Internal storage"))
                        },
                        onOverflow = {
                            state.openRoute(Route.Browser(
                                Place("internal", "Internal storage", PlaceKind.INTERNAL,
                                    internalRoot.absolutePath),
                                internalRoot.absolutePath, "Internal storage"))
                        })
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
                        !place.available -> "Not available right now"
                        place.kind == PlaceKind.SAF -> "Added via system picker"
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(52.dp)) {
                    Icon(FsIcons.Plus, null); Spacer(Modifier.width(8.dp))
                    Text("Add a folder (SD card, USB, other apps)")
                }
            }
            item { AndroidAccessCard(state) { addFolder(true) } }
            item { SectionHeader("Recycle Bin") }
            item {
                SettingsRow(FsIcons.Trash, "Recycle Bin",
                    if (binCount == 0) "Empty — deleted files stay here for 7 days"
                    else "$binCount item(s) · auto-deleted after 7 days",
                    onClick = { state.openRoute(Route.RecycleBin) })
            }
        }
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
                        sortKey = pair.first; ascending = pair.second; showSortSheet = false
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
                            FileEngine.createFolder(
                                FileEngine.Dest.Path(internalRoot), name.trim())
                        }
                        if (result == null) {
                            showNewFolder = false
                            state.snackbar("Created folder ${name.trim()}")
                            state.resumeTick++
                        } else error = result
                    }
                }, modifier = Modifier.height(48.dp)) { Text("Create") }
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
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmPermanent by remember { mutableStateOf<Set<String>?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var restoreConflict by remember { mutableStateOf<List<TrashEntry>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun reload() {
        state.scope.launch {
            entries = withContext(Dispatchers.IO) {
                Trash.purgeExpired(context) // purge on bin open
                Trash.entries(context)
            }
        }
    }
    LaunchedEffect(Unit) { reload() }

    fun restore(list: List<TrashEntry>, conflict: ConflictAction) {
        busy = true
        state.scope.launch {
            var restored = 0; var skipped = 0; var failed = 0
            var fallbackNote: String? = null
            withContext(Dispatchers.IO) {
                for (e in list) {
                    when (Trash.restore(context, e, conflict) { fallbackNote = it }) {
                        Trash.RestoreResult.RESTORED -> restored++
                        Trash.RestoreResult.SKIPPED -> skipped++
                        Trash.RestoreResult.FAILED -> failed++
                    }
                }
            }
            busy = false; selection = emptySet()
            state.snackbar(buildString {
                append("Restored $restored item(s)")
                if (skipped > 0) append(", skipped $skipped")
                if (failed > 0) append(", failed $failed")
                fallbackNote?.let { append(". Original folder was gone, restored to $it") }
            })
            reload()
        }
    }

    val list = entries
    val selectedEntries = list?.filter { it.id in selection } ?: emptyList()
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Recycle Bin",
            subtitle = list?.let {
                "${it.size} item(s) · ${formatSize(it.sumOf { e -> e.size })} · auto-delete after 7 days"
            },
            onBack = state.goBack,
            actions = {
                if (!list.isNullOrEmpty()) {
                    IconButton(onClick = { confirmEmpty = true }, modifier = Modifier.size(48.dp)) {
                        Icon(FsIcons.Trash, contentDescription = "Empty Recycle Bin")
                    }
                }
            })
        if (selection.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selection = emptySet() }, modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Close, contentDescription = "Clear selection")
                }
                Text("${selection.size} selected", fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { restoreConflict = selectedEntries }, enabled = !busy) {
                    Text("Restore")
                }
                TextButton(onClick = { confirmPermanent = selection }, enabled = !busy) {
                    Text("Delete permanently", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> EmptyState("Recycle Bin is empty",
                "Files you delete in FileSpace stay here for 7 days, then are " +
                "permanently deleted automatically. Uninstalling FileSpace also " +
                "removes the bin.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(list, key = { it.id }) { entry ->
                    val item = FsItem(
                        id = File(Trash.binDir(context), entry.storedName).absolutePath,
                        name = entry.name, isFolder = entry.isFolder, size = entry.size,
                        modifiedAt = entry.deletedAt, placeId = "trash")
                    Column {
                        FileListRow(item, selected = entry.id in selection,
                            selectionMode = selection.isNotEmpty(),
                            compact = state.settings.compactRows, showThumb = false,
                            locationLine = "From ${entry.originalLabel} · " +
                                "${entry.daysRemaining(System.currentTimeMillis())} day(s) left",
                            onTap = {
                                selection = if (selection.isEmpty()) setOf(entry.id)
                                    else if (entry.id in selection) selection - entry.id
                                    else selection + entry.id
                            },
                            onLongPress = { selection = selection + entry.id },
                            onOverflow = { selection = setOf(entry.id) })
                        if (selection.isEmpty()) {
                            Row(Modifier.padding(start = 84.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { restoreConflict = listOf(entry) },
                                    enabled = !busy, modifier = Modifier.height(40.dp)) {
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
                        modifier = Modifier.height(48.dp)) { Text("Keep both") }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { restoreConflict = null; restore(toRestore, ConflictAction.REPLACE) },
                        modifier = Modifier.height(48.dp)) { Text("Replace") }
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
                    state.scope.launch {
                        val done = withContext(Dispatchers.IO) {
                            Trash.deletePermanently(context, ids)
                        }
                        selection = emptySet()
                        state.snackbar("Permanently deleted $done item(s)")
                        reload()
                    }
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.height(48.dp)) { Text("Delete permanently") }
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
                    state.scope.launch {
                        val ids = (list ?: emptyList()).map { it.id }.toSet()
                        val done = withContext(Dispatchers.IO) {
                            Trash.deletePermanently(context, ids)
                        }
                        selection = emptySet()
                        state.snackbar("Recycle Bin emptied ($done item(s))")
                        reload()
                    }
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.height(48.dp)) { Text("Empty bin") }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") }
            },
        )
    }
}
