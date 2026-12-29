package com.arybishal.filespace

import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Step 3 first milestone (pulled into v0.1.2 at user request):
// WebDAV / Nextcloud / ownCloud connect + browse. Drive/Dropbox/
// OneDrive need OAuth app registration/review first — stated, not faked.

@Composable
fun CloudScreen(state: AppState) {
    val context = LocalContext.current
    LaunchedEffect(state.resumeTick) { state.refreshCloudAccounts() }
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Cloud", onBack = state.goBack)
        LazyColumn(state = state.listState("cloud"),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SectionHeader("Accounts") }
            if (state.cloudAccounts.isEmpty()) {
                item {
                    Text("No cloud accounts yet. Add your WebDAV, Nextcloud or ownCloud server below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
            items(state.cloudAccounts, key = { it.id }) { account ->
                SettingsRow(FsIcons.Cloud, account.label,
                    "${account.provider.label} · ${account.username}",
                    onClick = {
                        state.openRoute(Route.RemoteBrowser(
                            account.id, account.rootUrl, account.label))
                    })
            }
            item { SectionHeader("Coming after registration") }
            items(listOf(
                "OneDrive" to "Needs Microsoft app registration before it can connect",
                "Dropbox" to "Needs Dropbox app registration + production approval",
                "Google Drive" to "Needs Google OAuth verification for whole-Drive access",
            )) { (name, note) -> SettingsRow(FsIcons.Cloud, name, note) }
            item {
                Text("TeraBox has no official public API, so it is not promised. " +
                    "No fake logins: a provider appears as connectable only when it really connects.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
        // Add-account front, thumb reach.
        BottomActionBar(listOf(
            BottomAction(FsIcons.Plus, "Add cloud account") {
                state.openRoute(Route.AddCloud) },
        ))
    }
}

@Composable
fun AddCloudScreen(state: AppState) {
    val context = LocalContext.current
    var provider by remember { mutableStateOf(CloudProvider.NEXTCLOUD) }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Add cloud account", onBack = state.goBack)
        Column(Modifier.weight(1f).fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Provider", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudProvider.entries.forEach { p ->
                    FilterChip(selected = provider == p, onClick = { provider = p },
                        label = { Text(p.label, maxLines = 1, softWrap = false) },
                        colors = glassChipColors(),
                        border = glassChipBorder(provider == p))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("OneDrive, Dropbox and Google Drive need OAuth app registration/review " +
                "before they can connect, so they are not offered as fake logins.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(server, { server = it; error = null },
                label = { Text("Server URL") },
                placeholder = { Text("https://cloud.example.com") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(username, { username = it; error = null },
                label = { Text("Username") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(password, { password = it; error = null },
                label = { Text("Password / app password") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(label, { label = it },
                label = { Text("Account name (optional)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text("https only — plain http:// is refused so your password " +
                "never travels unencrypted. Stored encrypted on this phone only. " +
                if (provider == CloudProvider.NEXTCLOUD)
                    "Nextcloud: use an app password (Settings → Security). " +
                    "Login Flow v2 is not in this build yet."
                else "Use an app password where your server offers one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
        // Connect front, above keyboard/gesture bar.
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(
                        GlassTokens.PanelAlpha, LocalGlassConfig.current.enabled)),
            tonalElevation = 3.dp) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)) {
            Button(onClick = {
                if (server.isBlank() || username.isBlank() || password.isBlank()) {
                    error = "Server URL, username and password are all needed."
                    return@Button
                }
                webDavServerUrlProblem(server)?.let { error = it; return@Button }
                busy = true; error = null
                val root = try {
                    webDavRootUrl(provider, server, username)
                } catch (e: CloudException) {
                    busy = false; error = e.message; return@Button
                }
                val account = CloudAccount(
                    id = newAccountId(), provider = provider,
                    label = label.ifBlank { "${provider.label} (${username.trim()})" },
                    serverUrl = server.trim(), username = username.trim(), rootUrl = root)
                state.scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            WebDavClient(account, password).testConnection()
                        }
                    }
                    busy = false
                    result.onSuccess {
                        withContext(Dispatchers.IO) {
                            CloudStore(context).saveAccount(account, password)
                        }
                        password = ""
                        state.refreshCloudAccounts()
                        state.snackbar("Connected: ${account.label}")
                        state.goBack()
                    }.onFailure { e ->
                        error = e.message ?: "Connection failed."
                    }
                }
            }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp))
                else Text("Test & connect", maxLines = 1)
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RemoteBrowserScreen(state: AppState, accountId: String, rootUrl: String, title: String) {
    val context = LocalContext.current
    // Account + password are disk/Keystore work: loaded on IO, never
    // in composition (Batch C main-thread fix).
    var account by remember(accountId) { mutableStateOf<CloudAccount?>(null) }
    var accountLoaded by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(accountId) {
        account = withContext(Dispatchers.IO) {
            CloudStore(context).accounts().firstOrNull { it.id == accountId }
        }
        accountLoaded = true
    }
    var stack by remember {
        mutableStateOf(state.remoteStacks[accountId] ?: listOf(rootUrl to title))
    }
    LaunchedEffect(stack) { state.remoteStacks[accountId] = stack }
    val (currentUrl, currentLabel) = stack.last()
    var items by remember { mutableStateOf<List<RemoteItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var actionItem by remember { mutableStateOf<RemoteItem?>(null) }
    var renameItem by remember { mutableStateOf<RemoteItem?>(null) }
    var deleteItem by remember { mutableStateOf<RemoteItem?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var showRemoveAccount by remember { mutableStateOf(false) }
    val sel = rememberSelectionState()
    var confirmBatchDelete by remember { mutableStateOf(false) }

    suspend fun client(): WebDavClient? {
        val acc = account ?: return null
        val pw = withContext(Dispatchers.IO) {
            CloudStore(context).passwordFor(acc.id)
        } ?: return null
        return WebDavClient(acc, pw)
    }

    LaunchedEffect(currentUrl, refreshTick, accountLoaded) {
        if (!accountLoaded) return@LaunchedEffect
        items = state.remoteCache["$accountId:$currentUrl"]; error = null
        val c = client()
        if (c == null) { error = "Account or its saved password is missing. Remove and add it again."; return@LaunchedEffect }
        runCatching { withContext(Dispatchers.IO) { c.list(currentUrl) } }
            .onSuccess { items = it; state.remoteCache["$accountId:$currentUrl"] = it }
            .onFailure {
                error = it.message ?: "Could not list this folder."
                if (items == null) items = emptyList()
            }
    }

    BackHandler {
        when {
            sel.active -> sel.clear()
            stack.size > 1 -> stack = stack.dropLast(1)
            else -> state.goBack()
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            state.scope.launch {
                val result = runCatching {
                    val c = client() ?: throw CloudException("Account missing.")
                    withContext(Dispatchers.IO) {
                        var name = "upload"
                        var size: Long? = null
                        context.contentResolver.query(uri, null, null, null, null)?.use { cur ->
                            if (cur.moveToFirst()) {
                                val ni = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val si = cur.getColumnIndex(OpenableColumns.SIZE)
                                if (ni >= 0) name = cur.getString(ni) ?: name
                                if (si >= 0 && !cur.isNull(si)) size = cur.getLong(si)
                            }
                        }
                        // Picker display name is untrusted.
                        val safeName = safeChildName(name)
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            c.upload(currentUrl, safeName, input, size)
                        } ?: throw CloudException("Could not read the picked file.")
                        safeName
                    }
                }
                busy = false
                result.onSuccess { state.snackbar("Uploaded $it"); refreshTick++ }
                    .onFailure { state.snackbar(it.message ?: "Upload failed") }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        PushedTopBar(currentLabel,
            subtitle = account?.let { "${it.provider.label} · ${it.username}" },
            onBack = { if (stack.size > 1) stack = stack.dropLast(1) else state.goBack() },
            actions = {
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                        Icon(FsIcons.More, contentDescription = "More",
                            modifier = Modifier.size(22.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Remove account") },
                            onClick = { menuOpen = false; showRemoveAccount = true })
                    }
                }
            })
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        SelectionHeader(sel,
            (items ?: emptyList()).filter { sel.isSelected(it.href) }
                .map { FsItem(it.href, it.name, it.isFolder, it.size) },
            (items ?: emptyList()).map { it.href })
        Box(Modifier.weight(1f).fillMaxWidth()) {
        when {
            items == null -> Box(Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> EmptyState("Could not open this folder", error!!,
                actionLabel = "Retry", onAction = { refreshTick++ })
            items!!.isEmpty() -> EmptyState("This folder is empty",
                "Upload a file or create a folder with the buttons below.")
            else -> {
                val ls = state.listState("remote:$accountId:$currentUrl")
                TrackScrollAnchor(state, "remote:$accountId:$currentUrl", ls,
                    items!!.map { it.href })
                LazyColumn(
                state = ls,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)) {
                items(items!!, key = { it.href }) { item ->
                    Row(Modifier.fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (sel.active) sel.toggle(item.href)
                                else if (item.isFolder) {
                                    stack = stack + (item.href.trimEnd('/') + "/" to item.name)
                                } else actionItem = item
                            },
                            onLongClick = {
                                sel.longPress(item.href, items!!.map { it.href })
                            })
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                        .heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (sel.active) Checkbox(
                            checked = sel.isSelected(item.href),
                            onCheckedChange = { sel.toggle(item.href) },
                            modifier = Modifier.size(48.dp))
                        Icon(
                            if (item.isFolder) FsIcons.Folder else FsIcons.Doc,
                            contentDescription = null,
                            tint = if (item.isFolder) kindColor(FileKind.FOLDER)
                                   else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, fontSize = 15.sp, lineHeight = 19.sp,
                                fontWeight = FontWeight.Medium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                            Text(buildString {
                                item.modifiedAt?.let { append(formatRefDate(it)); append("  |  ") }
                                append(if (item.isFolder) "Folder" else formatSize(item.size))
                            }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1)
                        }
                        IconButton(onClick = { actionItem = item },
                            modifier = Modifier.size(48.dp)) {
                            Icon(FsIcons.ChevronR,
                                contentDescription = "Actions for ${item.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp))
                        }
                    }
                }
                }
            }
        }
        }
        // Front actions in thumb reach (upload/new/refresh), or
        // selection actions while selecting.
    if (sel.active) {
        val chosen = (items ?: emptyList()).filter { sel.isSelected(it.href) }
        BottomActionBar(leadingText = "${chosen.size}", actions = listOf(
            BottomAction(FsIcons.Download, "Download",
                enabled = chosen.any { !it.isFolder }) {
                busy = true
                state.scope.launch {
                    var ok = 0; var failed = 0
                    val c = client()
                    for (item in chosen.filter { !it.isFolder }) {
                        val r = runCatching {
                            if (c == null) throw CloudException("Account missing.")
                            withContext(Dispatchers.IO) {
                                val tmp = File(context.cacheDir,
                                    "dl_${System.currentTimeMillis()}_$ok")
                                try {
                                    c.download(item, tmp)
                                    saveToDownloads(context, tmp, item.name,
                                        item.modifiedAt)
                                } finally { tmp.delete() }
                            }
                        }
                        if (r.isSuccess) ok++ else failed++
                    }
                    busy = false; sel.clear()
                    state.snackbar("Downloaded $ok item(s)" +
                        if (failed > 0) ", $failed failed" else "")
                }
            },
            BottomAction(FsIcons.SelectAll, "Select all") {
                sel.selectAll((items ?: emptyList()).map { it.href })
            },
            BottomAction(FsIcons.Trash, "Delete", destructive = true) {
                confirmBatchDelete = true
            },
            BottomAction(FsIcons.Close, "Clear") { sel.clear() },
        ))
    } else BottomActionBar(listOf(
        BottomAction(FsIcons.Upload, "Upload") {
            uploadPicker.launch(arrayOf("*/*")) },
        BottomAction(FsIcons.CreateNewFolder, "New folder") {
            showNewFolder = true },
        BottomAction(FsIcons.Refresh, "Refresh") { refreshTick++ },
    ))
    }
    actionItem?.let { item ->
        ModalBottomSheet(onDismissRequest = { actionItem = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!item.isFolder) ActionRow(FsIcons.Download, "Download to Downloads") {
                    actionItem = null; busy = true
                    state.scope.launch {
                        val result = runCatching {
                            val c = client() ?: throw CloudException("Account missing.")
                            withContext(Dispatchers.IO) {
                                val tmp = File(context.cacheDir,
                                    "dl_${System.currentTimeMillis()}")
                                try {
                                    c.download(item, tmp)
                                    saveToDownloads(context, tmp, item.name,
                                        item.modifiedAt)
                                } finally {
                                    tmp.delete()
                                }
                            }
                        }
                        busy = false
                        result.onSuccess {
                            state.snackbar("Downloaded $it to Downloads") }
                            .onFailure { state.snackbar(it.message ?: "Download failed") }
                    }
                }
                ActionRow(FsIcons.Edit, "Rename") { renameItem = item; actionItem = null }
                ActionRow(FsIcons.Trash, "Delete", destructive = true) {
                    deleteItem = item; actionItem = null
                }
            }
        }
    }
    renameItem?.let { item ->
        var name by remember(item.href) { mutableStateOf(item.name) }
        AlertDialog(onDismissRequest = { renameItem = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(name, { name = it }, singleLine = true,
                    label = { Text("New name") }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    renameItem = null; busy = true
                    state.scope.launch {
                        val r = runCatching {
                            withContext(Dispatchers.IO) {
                                (client() ?: throw CloudException("Account missing."))
                                    .rename(item, name.trim())
                            }
                        }
                        busy = false
                        r.onSuccess { state.snackbar("Renamed"); refreshTick++ }
                            .onFailure { state.snackbar(it.message ?: "Rename failed") }
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Rename", maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = { renameItem = null }) { Text("Cancel", maxLines = 1) }
            })
    }
    deleteItem?.let { item ->
        AlertDialog(onDismissRequest = { deleteItem = null },
            title = { Text("Delete from server?") },
            text = { Text("\"${item.name}\" will be deleted on the server. " +
                "This does not go to the Recycle Bin.") },
            confirmButton = {
                Button(onClick = {
                    deleteItem = null; busy = true
                    state.scope.launch {
                        val r = runCatching {
                            withContext(Dispatchers.IO) {
                                (client() ?: throw CloudException("Account missing."))
                                    .delete(item)
                            }
                        }
                        busy = false
                        r.onSuccess { state.snackbar("Deleted ${item.name}"); refreshTick++ }
                            .onFailure { state.snackbar(it.message ?: "Delete failed") }
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Delete permanently", maxLines = 1)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteItem = null }) { Text("Cancel", maxLines = 1) }
            })
    }
    if (showNewFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showNewFolder = false },
            title = { Text("New folder") },
            text = {
                OutlinedTextField(name, { name = it }, singleLine = true,
                    label = { Text("Folder name") }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    showNewFolder = false; busy = true
                    state.scope.launch {
                        val r = runCatching {
                            withContext(Dispatchers.IO) {
                                (client() ?: throw CloudException("Account missing."))
                                    .createFolder(currentUrl, name.trim())
                            }
                        }
                        busy = false
                        r.onSuccess { state.snackbar("Folder created"); refreshTick++ }
                            .onFailure { state.snackbar(it.message ?: "Create failed") }
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Create", maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolder = false }) { Text("Cancel", maxLines = 1) }
            })
    }
    if (confirmBatchDelete) {
        val chosen = (items ?: emptyList()).filter { sel.isSelected(it.href) }
        AlertDialog(onDismissRequest = { confirmBatchDelete = false },
            title = { Text("Delete ${chosen.size} item(s) from server?") },
            text = { Text("They will be deleted on the server. " +
                "This does not go to the Recycle Bin.") },
            confirmButton = {
                Button(onClick = {
                    confirmBatchDelete = false; busy = true
                    state.scope.launch {
                        var ok = 0; var failed = 0
                        val c = client()
                        for (item in chosen) {
                            val r = runCatching {
                                withContext(Dispatchers.IO) {
                                    (c ?: throw CloudException("Account missing."))
                                        .delete(item)
                                }
                            }
                            if (r.isSuccess) ok++ else failed++
                        }
                        busy = false; sel.clear(); refreshTick++
                        state.snackbar("Deleted $ok of ${chosen.size} item(s)" +
                            if (failed > 0) ", $failed failed" else "")
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Delete permanently", maxLines = 1)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) {
                    Text("Cancel", maxLines = 1) }
            })
    }
    if (showRemoveAccount) {
        AlertDialog(onDismissRequest = { showRemoveAccount = false },
            title = { Text("Remove account?") },
            text = { Text("The account and its saved password will be removed from this phone. " +
                "Files on the server are untouched.") },
            confirmButton = {
                Button(onClick = {
                    showRemoveAccount = false
                    state.scope.launch {
                        withContext(Dispatchers.IO) { CloudStore(context).removeAccount(accountId) }
                        state.refreshCloudAccounts()
                        state.snackbar("Account removed")
                        state.goBack()
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove", maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveAccount = false }) { Text("Cancel", maxLines = 1) }
            })
    }
}

/**
 * Save a downloaded temp file into Downloads under a sanitised name
 * (server display names are untrusted). Returns the final name.
 * API 29+: MediaStore IS_PENDING row, deleted again if writing
 * fails — no partial file is ever published. Pre-29: temp-file +
 * rename via [copyStreamViaTemp], keep-both instead of the old
 * silent overwrite (Batch A leftover, closed in Batch C).
 */
private fun saveToDownloads(context: android.content.Context, tmp: File, name: String,
                            modifiedAt: Long? = null): String {
    val safeName = safeChildName(name)
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
            // Preserve the server modified date where MediaStore allows.
            if (modifiedAt != null && modifiedAt > 0)
                put(MediaStore.Downloads.DATE_MODIFIED, modifiedAt / 1000)
        }
        val uri = context.contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw CloudException("Could not create the file in Downloads.")
        try {
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw CloudException("Could not write to Downloads.")
            out.use { o -> tmp.inputStream().use { it.copyTo(o, 64 * 1024) } }
        } catch (e: Exception) {
            // Remove the pending partial row: nothing half-written
            // is left visible in Downloads.
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw e
        }
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
        return safeName
    } else {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        dir.mkdirs()
        val free = runCatching {
            android.os.StatFs(dir.absolutePath).availableBytes }.getOrNull()
        if (free != null && tmp.length() > free) throw CloudException(
            "Not enough free space in Downloads for this file.")
        val finalName = keepBothName(safeName, dir.list()?.toSet() ?: emptySet())
        val outcome = copyStreamViaTemp(
            openInput = { runCatching { tmp.inputStream() }.getOrNull() },
            destDir = dir, targetName = finalName,
            expectedBytes = tmp.length(), replace = false,
            sourceModifiedAt = modifiedAt)
        if (!outcome.ok) throw CloudException(
            outcome.error ?: "Could not save to Downloads.")
        safeChildFile(dir, finalName)?.let { MediaScan.scan(context, it.absolutePath) }
        return finalName
    }
}
