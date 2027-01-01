package com.arybishal.filespace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Eject
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * v0.1.8 Browse-menu screens (user reference 2026-12-25):
 * FTP (real server, Ftp.kt), Transfer files (Batch B engine +
 * journal + history), Storage (real analyser, Analyzer.kt) and
 * Clean up (review-first, delete goes to the Recycle Bin).
 */

// Reference FTP blue (user screenshot): Wi-Fi glyph + Start button.
private val FtpBlue = Color(0xFF2E7CF6)

// ---------------- FTP settings store ----------------

/** FTP config in its own private prefs file, excluded from backup
 *  (it holds the password hash). The password itself is never stored. */
object FtpStore {
    fun load(context: Context): FtpConfig {
        val prefs = context.getSharedPreferences("filespace_ftp", Context.MODE_PRIVATE)
        return FtpConfig(
            port = prefs.getInt("port", 2121),
            username = prefs.getString("username", "filespace") ?: "filespace",
            passwordSalt = prefs.getString("salt", null),
            passwordHash = prefs.getString("hash", null),
            rootPath = prefs.getString("root", "") ?: "",
            readOnly = prefs.getBoolean("readOnly", false),
        )
    }

    fun save(context: Context, config: FtpConfig) {
        context.getSharedPreferences("filespace_ftp", Context.MODE_PRIVATE).edit()
            .putInt("port", config.port)
            .putString("username", config.username)
            .putString("salt", config.passwordSalt)
            .putString("hash", config.passwordHash)
            .putString("root", config.rootPath)
            .putBoolean("readOnly", config.readOnly)
            .apply()
    }
}

/** Wi-Fi transport + LAN IPv4, or nulls when Wi-Fi is off/absent.
 *  Needs ACCESS_NETWORK_STATE (normal permission, no prompt). */
fun wifiState(context: Context): Pair<Boolean, String?> {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
        as? ConnectivityManager ?: return false to null
    val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    if (!onWifi) return false to null
    var fallback: String? = null
    runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces()
        while (interfaces.hasMoreElements()) {
            val ni = interfaces.nextElement()
            if (!ni.isUp || ni.isLoopback) continue
            val addrs = ni.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && addr.isSiteLocalAddress) {
                    if (ni.name.startsWith("wlan")) return true to addr.hostAddress
                    if (fallback == null) fallback = addr.hostAddress
                }
            }
        }
    }
    return true to fallback
}

private fun ftpRootFile(config: FtpConfig): File {
    val internal = FileEngine.internalRoot()
    if (config.rootPath.isBlank()) return internal
    val chosen = File(config.rootPath)
    // Root must stay inside internal storage.
    val inside = runCatching {
        chosen.canonicalPath == internal.canonicalPath ||
            chosen.canonicalPath.startsWith(internal.canonicalPath + File.separator)
    }.getOrDefault(false)
    return if (inside && chosen.isDirectory) chosen else internal
}

// ---------------- FTP screen (reference layout) ----------------

@Composable
fun FtpScreen(state: AppState) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(FtpStore.load(context)) }
    var server by remember { mutableStateOf<FtpServer?>(null) }
    var running by remember { mutableStateOf(false) }
    var clientCount by remember { mutableStateOf(0) }
    var generatedPassword by remember { mutableStateOf<String?>(null) }
    var sessionPassword by remember { mutableStateOf<String?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var wifi by remember { mutableStateOf(wifiState(context)) }

    // Poll Wi-Fi + client count while on screen (cheap, 2s).
    LaunchedEffect(Unit) {
        while (isActive) {
            wifi = withContext(Dispatchers.IO) { wifiState(context) }
            clientCount = server?.clientCount ?: 0
            if (server != null && server?.isRunning != true && running) {
                running = false
                state.snackbar("FTP stopped (inactive for 15 minutes)")
            }
            delay(2000)
        }
    }
    DisposableEffect(Unit) {
        onDispose { server?.stop() } // leaving the screen stops the server
    }

    fun stopServer() {
        server?.stop()
        server = null
        running = false
        clientCount = 0
    }

    fun startServer() {
        val (onWifi, ip) = wifiState(context)
        wifi = onWifi to ip
        if (!onWifi || ip == null) {
            state.snackbar("Wi-Fi is off or not connected — connect to Wi-Fi first")
            return
        }
        val root = ftpRootFile(config)
        if (!root.isDirectory || root.list() == null && !FileEngine.isAllFilesAccess()) {
            state.snackbar("FileSpace cannot read internal storage yet — " +
                "allow all-files access in Settings, then try again")
            return
        }
        val generated = if (config.hasUserPassword) null else generateFtpPassword()
        val srv = FtpServer(
            config = config,
            root = root,
            generatedPassword = generated,
            onStateChanged = {
                running = srvRef[0]?.isRunning == true
                clientCount = srvRef[0]?.clientCount ?: 0
            },
            onMutated = { path -> MediaScan.scan(context, path) },
        )
        srvRef[0] = srv
        state.scope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching { srv.start() }.exceptionOrNull()
            }
            if (error != null) {
                srvRef[0] = null
                state.snackbar("Could not start FTP on port ${config.port}: " +
                    (error.message ?: "port may already be in use"))
            } else {
                server = srv
                generatedPassword = generated
                running = true
                clientCount = 0
            }
        }
    }

    BackHandler {
        if (running) confirmLeave = true else state.goBack()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { if (running) confirmLeave = true else state.goBack() },
                modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Back, contentDescription = "Back", modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { showSettings = true }, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Settings, contentDescription = "FTP settings",
                    modifier = Modifier.size(24.dp))
            }
        }
        Text("FTP", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 16.dp, top = 2.dp))

        Column(
            Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(FsIcons.Wifi, contentDescription = null, tint = FtpBlue,
                modifier = Modifier.size(84.dp))
            Spacer(Modifier.height(16.dp))
            Text("Wi-Fi status", fontSize = 19.sp, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(8.dp))
            Text("Manage files on this device using a computer",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            val (onWifi, ip) = wifi
            Text(
                when {
                    running -> "Running · $clientCount computer(s) connected"
                    onWifi && ip != null -> "Connected to Wi-Fi · $ip"
                    onWifi -> "Wi-Fi on, but no local address yet"
                    else -> "Wi-Fi is off or not connected"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (running || (onWifi && ip != null)) SuccessColor
                        else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(16.dp))
            if (running) {
                val address = "ftp://${ip ?: "?"}:${config.port}"
                Card(shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(
                        GlassTokens.CardAlpha, LocalGlassConfig.current.enabled))),
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        SelectionContainer {
                            Text(address, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Username: ${config.username}",
                            style = MaterialTheme.typography.bodyMedium)
                        val shownPassword = generatedPassword ?: sessionPassword
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Password: " + when {
                                    shownPassword == null -> "the password you set"
                                    showPassword -> shownPassword
                                    else -> "•".repeat(shownPassword.length)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f))
                            if (shownPassword != null) {
                                TextButton(onClick = { showPassword = !showPassword }) {
                                    Text(if (showPassword) "Hide" else "Show")
                                }
                            }
                        }
                        Text("Folder: ${ftpRootFile(config).path}" +
                            if (config.readOnly) " · read-only" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("On your computer, open this address in a file manager " +
                            "or FTP app and sign in with the username and password above. " +
                            "Both devices must be on the same Wi-Fi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(FsIcons.Warning, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Plain FTP is not encrypted. Anyone on the same Wi-Fi could " +
                    "see the password and files while it runs. Start it only on " +
                    "Wi-Fi you trust, and stop it when you are done. It also " +
                    "stops by itself after 15 minutes with no computer connected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }

        Button(
            onClick = { if (running) stopServer() else startServer() },
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) MaterialTheme.colorScheme.error else FtpBlue,
                contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .height(58.dp),
        ) {
            Text(if (running) "Stop" else "Start", fontSize = 17.sp,
                fontWeight = FontWeight.Medium)
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Stop FTP and leave?") },
            text = { Text("The FTP server stops when you leave this screen. " +
                "Connected computers will be disconnected.") },
            confirmButton = {
                Button(onClick = {
                    confirmLeave = false; stopServer(); state.goBack()
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop and leave") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text("Stay") }
            },
        )
    }

    if (showSettings) {
        FtpSettingsDialog(
            config = config,
            running = running,
            onDismiss = { showSettings = false },
            onSave = { newConfig, plainPassword ->
                config = newConfig
                FtpStore.save(context, newConfig)
                if (plainPassword != null) sessionPassword = plainPassword
                showSettings = false
                state.snackbar("FTP settings saved")
            },
        )
    }
}

// Holds the server being constructed so its state callback can see it.
private val srvRef = arrayOfNulls<FtpServer>(1)

@Composable
private fun FtpSettingsDialog(
    config: FtpConfig,
    running: Boolean,
    onDismiss: () -> Unit,
    onSave: (FtpConfig, String?) -> Unit,
) {
    val internal = FileEngine.internalRoot()
    val rootOptions = remember {
        listOf("Internal storage" to internal.path) +
            listOf("Download", "Documents", "DCIM", "Pictures")
                .map { it to File(internal, it).path }
                .filter { File(it.second).isDirectory }
    }
    var portText by remember { mutableStateOf(config.port.toString()) }
    var username by remember { mutableStateOf(config.username) }
    var password by remember { mutableStateOf("") }
    var clearPassword by remember { mutableStateOf(false) }
    var readOnly by remember { mutableStateOf(config.readOnly) }
    var rootPath by remember {
        mutableStateOf(config.rootPath.ifBlank { internal.path })
    }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("FTP settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (running) {
                    Text("FTP is running. Changes apply the next time you start it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(
                    value = portText, onValueChange = { portText = it.filter { c -> c.isDigit() } },
                    label = { Text("Port") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = username, onValueChange = { username = it },
                    label = { Text("Username") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = password, onValueChange = { password = it; clearPassword = false },
                    label = {
                        Text(if (config.hasUserPassword)
                            "New password (blank = keep current)"
                        else "Password (blank = generate each start)")
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
                if (config.hasUserPassword && !clearPassword) {
                    TextButton(onClick = { clearPassword = true; password = "" }) {
                        Text("Remove saved password (generate each start)")
                    }
                }
                if (clearPassword) {
                    Text("Saved password will be removed; a new one is generated " +
                        "and shown each time you start FTP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Read-only", style = MaterialTheme.typography.bodyLarge)
                        Text("Computers can download but not upload, rename or delete",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    GlassSwitch(checked = readOnly, onCheckedChange = { readOnly = it })
                }
                Spacer(Modifier.height(10.dp))
                Text("Shared folder", style = MaterialTheme.typography.bodyLarge)
                rootOptions.forEach { (label, path) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable { rootPath = path }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = rootPath == path,
                            onClick = { rootPath = path })
                        Column {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            Text(path, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val port = portText.toIntOrNull()
                val problem = when {
                    port == null -> "Port must be a number"
                    password.isNotEmpty() && password.length < 4 ->
                        "Password must be at least 4 characters"
                    else -> ftpConfigError(port, username.trim())
                }
                if (problem != null) {
                    error = problem
                } else {
                    val salt: String?
                    val hash: String?
                    when {
                        clearPassword -> { salt = null; hash = null }
                        password.isNotEmpty() -> {
                            salt = newFtpSalt()
                            hash = ftpPasswordHash(salt, password)
                        }
                        else -> { salt = config.passwordSalt; hash = config.passwordHash }
                    }
                    onSave(
                        config.copy(
                            port = port!!,
                            username = username.trim(),
                            passwordSalt = salt,
                            passwordHash = hash,
                            rootPath = if (rootPath == internal.path) "" else rootPath,
                            readOnly = readOnly,
                        ),
                        password.ifEmpty { null },
                    )
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

// ---------------- Transfer files ----------------

@Composable
fun TransfersScreen(state: AppState) {
    val context = LocalContext.current
    var journal by remember { mutableStateOf<OperationJournal?>(null) }
    LaunchedEffect(Unit) {
        journal = withContext(Dispatchers.IO) { JournalStore.read(context) }
        if (state.transferHistory.isEmpty()) {
            state.transferHistory = withContext(Dispatchers.IO) {
                TransferHistoryStore.read(context)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Transfer files", onBack = state.goBack)
        val progress = state.opProgress
        if (progress == null && state.transferHistory.isEmpty() && journal == null) {
            EmptyState(
                "No transfers yet",
                "Copy, move, delete and restore operations run from any folder " +
                "will appear here with their progress and results.",
                actionLabel = "Browse files",
                onAction = { state.goBack(); state.switchTab(Tab.BROWSE) },
            )
            return@Column
        }
        LazyColumn(state = state.listState("transfers"), modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            if (progress != null) {
                item { SectionHeader("In progress") }
                item {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = glassTintAlpha(
                        GlassTokens.CardAlpha, LocalGlassConfig.current.enabled)))) {
                        Column(Modifier.padding(16.dp)) {
                            Text(progress.title, style = MaterialTheme.typography.titleMedium)
                            Text(progress.currentName, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                append("${progress.itemsDone} of ${progress.itemsTotal} items")
                                if (progress.totalBytes > 0) {
                                    append(" · ${formatSize(progress.doneBytes)} of " +
                                        formatSize(progress.totalBytes))
                                }
                                if (progress.speedBytesPerSec > 0) {
                                    append(" · ${formatSize(progress.speedBytesPerSec)}/s")
                                }
                                progress.etaSeconds?.let { append(" · about ${it}s left") }
                                if (progress.cancelling) append(" · cancelling…")
                            }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { state.cancelOperation() },
                                enabled = !progress.cancelling,
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Cancel transfer")
                            }
                        }
                    }
                }
            }
            journal?.takeIf { progress == null }?.let { j ->
                item { SectionHeader("Stopped") }
                item {
                    SettingsRow(FsIcons.Warning, j.title,
                        "Started ${formatDateTime(j.startedAtMs)} · FileSpace stopped " +
                        "during this operation; nothing was resumed automatically")
                }
                items(j.items) { item ->
                    SettingsRow(FsIcons.Doc, item.name,
                        when (item.status) {
                            JournalItemStatus.DONE -> "Done"
                            JournalItemStatus.IN_PROGRESS ->
                                "Was in progress — check the destination"
                            JournalItemStatus.PLANNED -> "Never started"
                            JournalItemStatus.FAILED -> "Failed" +
                                (item.detail?.let { ": $it" } ?: "")
                            JournalItemStatus.SKIPPED -> "Skipped"
                            JournalItemStatus.CANCELLED -> "Cancelled"
                        })
                }
            }
            if (state.transferHistory.isNotEmpty()) {
                item { SectionHeader("Recent") }
                items(state.transferHistory) { record ->
                    var expanded by remember(record.finishedAtMs, record.title) {
                        mutableStateOf(false)
                    }
                    SettingsRow(
                        if (record.cancelled) FsIcons.Warning else FsIcons.Swap,
                        record.title,
                        "${formatRelative(record.finishedAtMs)} · ${record.summary}",
                        onClick = { expanded = !expanded },
                    )
                    if (expanded) {
                        record.items.forEach { item ->
                            Row(Modifier.fillMaxWidth()
                                .padding(start = 66.dp, end = 16.dp, top = 2.dp, bottom = 2.dp)) {
                                Text(
                                    when (item.status) {
                                        OpItemStatus.SUCCEEDED -> "Done"
                                        OpItemStatus.SKIPPED -> "Skipped"
                                        OpItemStatus.FAILED -> "Failed"
                                        OpItemStatus.CANCELLED -> "Cancelled"
                                        OpItemStatus.UNKNOWN -> "Unknown"
                                    } + " · " + item.name +
                                        (item.reason?.let { " — $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- shared scan state ----------------

private class ScanState {
    var result by mutableStateOf<AnalyzerResult?>(null)
    var scanning by mutableStateOf(false)
    var scannedCount by mutableStateOf(0)
    var job: Job? = null
    var runAgain: () -> Unit = {}
}

@Composable
private fun rememberStorageScan(state: AppState): ScanState {
    val context = LocalContext.current
    val scan = remember { ScanState() }
    fun run() {
        scan.job?.cancel()
        scan.scanning = true
        scan.scannedCount = 0
        scan.job = state.scope.launch {
            val self = coroutineContext[Job]
            val result = withContext(Dispatchers.IO) {
                analyzeStorage(
                    roots = listOf(FileEngine.internalRoot()),
                    excludePaths = setOf(Trash.binDir(context).path),
                    isCancelled = { self?.isActive != true },
                    onProgress = { n -> scan.scannedCount = n },
                )
            }
            if (self?.isActive == true) {
                scan.result = result
                scan.scanning = false
            }
        }
    }
    LaunchedEffect(Unit) { run() }
    DisposableEffect(Unit) { onDispose { scan.job?.cancel() } }
    scan.runAgain = { run() }
    return scan
}

// ---------------- Storage ----------------

/** Open Android's own storage settings (the only place a volume can
 *  really be formatted/ejected — apps get no such API). Falls back
 *  through the documented intents; returns false if none resolve. */
private fun openSystemStorageSettings(context: Context, removable: Boolean): Boolean {
    val actions = if (removable) listOf(
        Settings.ACTION_MEMORY_CARD_SETTINGS,
        Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
        Settings.ACTION_SETTINGS,
    ) else listOf(
        Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
        Settings.ACTION_SETTINGS,
    )
    for (action in actions) {
        val ok = runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (ok) return true
    }
    return false
}

@Composable
fun StorageScreen(state: AppState) {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf<List<VolumeInfo>>(emptyList()) }
    var volumesLoaded by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var renameTarget by remember { mutableStateOf<VolumeInfo?>(null) }
    var ejectTarget by remember { mutableStateOf<VolumeInfo?>(null) }
    var formatTarget by remember { mutableStateOf<VolumeInfo?>(null) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var binBytes by remember { mutableStateOf<Long?>(null) }
    val scan = rememberStorageScan(state)
    val animate = rememberAnimationsEnabled()
    val sel = rememberSelectionState()
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    // Reload on first show, on every foreground resume (returning
    // from system Settings after format/eject), and on manual /
    // broadcast refresh below.
    LaunchedEffect(state.resumeTick, refreshTick) {
        withContext(Dispatchers.IO) {
            volumes = FileEngine.volumes(context)
            volumesLoaded = true
            cacheBytes = FileEngine.cacheSize(context)
            binBytes = Trash.totalSize(context)
        }
    }
    // SD/USB inserted, ejected or removed while this screen is open.
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) { refreshTick++ }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addAction(Intent.ACTION_MEDIA_CHECKING)
            addAction(Intent.ACTION_MEDIA_NOFS)
            addDataScheme("file")
        }
        runCatching { context.registerReceiver(receiver, filter) }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    fun browse(v: VolumeInfo) {
        if (v.browseable) {
            state.openRoute(Route.Browser(v.toPlace(), v.path, v.label))
        } else {
            state.snackbar("${v.label} is ${v.stateLabel.lowercase()} — " +
                "mount it in Android Settings → Storage first")
        }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Storage", onBack = state.goBack,
            actions = {
                IconButton(onClick = { refreshTick++; scan.runAgain() },
                    modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Refresh, contentDescription = "Refresh volumes and rescan storage")
                }
            })
        LazyColumn(state = state.listState("storage"), modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SectionHeader("Storage manager") }
            if (!volumesLoaded) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Reading volumes…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (volumes.isEmpty()) {
                item {
                    SettingsRow(FsIcons.Storage, "No volumes reported",
                        "Android reported no storage volumes. Check Android " +
                            "Settings → Storage, then refresh.",
                        onClick = {
                            if (!openSystemStorageSettings(context, removable = false))
                                state.snackbar("Could not open system storage settings")
                        })
                }
            }
            items(volumes, key = { it.labelKey.ifBlank { it.systemLabel } }) { v ->
                VolumeCard(v, animate,
                    onBrowse = { browse(v) },
                    onRename = { renameTarget = v },
                    onEject = { ejectTarget = v },
                    onFormat = { formatTarget = v },
                    onSystemSettings = {
                        if (!openSystemStorageSettings(context, v.removable))
                            state.snackbar("Could not open system storage settings")
                    })
            }
            if (volumesLoaded && volumes.none { it.removable }) {
                item {
                    Text("No SD card or USB-OTG drive connected. Insert one " +
                        "and it will appear here automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                }
            }
            if (volumes.any { it.removable }) {
                item { RemovableGuidanceText() }
            }
            if (scan.scanning && scan.result == null) {
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Measuring storage… ${scan.scannedCount} files so far",
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { scan.job?.cancel(); scan.scanning = false }) {
                            Text("Cancel")
                        }
                    }
                }
            }
            scan.result?.let { r ->
                if (r.byKind.isNotEmpty()) {
                    item { SectionHeader("By type (measured)") }
                    items(r.byKind) { (label, size) ->
                        SettingsRow(
                            when (label) {
                                "Images" -> FsIcons.Image
                                "Videos" -> FsIcons.Video
                                "Audio" -> FsIcons.Audio
                                "Documents" -> FsIcons.Doc
                                "Archives" -> FsIcons.Archive
                                "APKs" -> FsIcons.Android
                                else -> FsIcons.Unknown
                            },
                            label, formatSize(size))
                    }
                }
                if (r.topFolders.isNotEmpty()) {
                    item { SectionHeader("Largest folders") }
                    items(r.topFolders) { folder ->
                        SettingsRow(FsIcons.Folder, folder.name,
                            "${formatSize(folder.size)} · ${folder.path}",
                            onClick = {
                                state.openItem(folder.toFsItem(), emptyList())
                            })
                    }
                }
                if (r.largestFiles.isNotEmpty()) {
                    item { SectionHeader("Largest files") }
                    item {
                        SelectionHeader(sel,
                            r.largestFiles.map { it.toFsItem() }
                                .filter { sel.isSelected(it.id) },
                            r.largestFiles.map { it.path })
                    }
                    items(r.largestFiles.take(20)) { file ->
                        val item = file.toFsItem()
                        FileListRow(item, selected = sel.isSelected(item.id),
                            selectionMode = sel.active,
                            compact = state.settings.compactRows,
                            showThumb = state.settings.thumbnails,
                            onTap = {
                                if (sel.active) sel.toggle(item.id)
                                else state.openItem(item, r.largestFiles.map { it.toFsItem() })
                            },
                            onLongPress = {
                                sel.longPress(item.id, r.largestFiles.map { it.path })
                            },
                            onOverflow = { actionItem = item })
                    }
                }
                item {
                    Text(
                        "Measured ${r.scannedFiles} files in ${r.scannedFolders} folders" +
                            (if (r.inaccessibleFolders > 0)
                                ". ${r.inaccessibleFolders} folder(s) could not be read " +
                                "(Android protects other apps' folders) — their space is " +
                                "in the used total above but not in the lists."
                            else ".") +
                            (if (r.truncated)
                                " Scan stopped at the safety limit, so lists may be partial."
                            else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
            item { SectionHeader("Free up space") }
            item {
                SettingsRow(FsIcons.Trash, "Recycle Bin",
                    binBytes?.let {
                        "${formatSize(it)} — still uses storage until the bin is emptied"
                    } ?: "Items still use storage until the bin is emptied",
                    onClick = { state.openRoute(Route.RecycleBin) })
            }
            item {
                SettingsRow(FsIcons.Storage, "Clean up",
                    "Duplicates, large files, old APKs and empty folders — review first",
                    onClick = { state.openRoute(Route.Cleanup) })
            }
        }
        if (!sel.active) BottomActionBar(listOf(
            BottomAction(FsIcons.Trash, "Recycle Bin") {
                state.openRoute(Route.RecycleBin)
            },
            BottomAction(FsIcons.Storage,
                cacheBytes?.let { "Clear cache ${formatSize(it)}" } ?: "Clear cache") {
                state.scope.launch {
                    val freed = withContext(Dispatchers.IO) {
                        FileEngine.clearCache(context) }
                    cacheBytes = withContext(Dispatchers.IO) {
                        FileEngine.cacheSize(context) }
                    state.snackbar("Cache cleared, freed ${formatSize(freed)}")
                }
            },
        ))
    }
    Box(Modifier.align(Alignment.BottomCenter)) {
        SelectionActions(state, sel,
            (scan.result?.largestFiles ?: emptyList()).map { it.toFsItem() }
                .filter { sel.isSelected(it.id) },
            (scan.result?.largestFiles ?: emptyList()).map { it.path },
            onChanged = { scan.runAgain() })
    }
    }
    renameTarget?.let { v ->
        VolumeRenameDialog(v,
            onDismiss = { renameTarget = null },
            onSave = { label ->
                VolumeLabels.set(context, v, label)
                renameTarget = null
                refreshTick++
                state.refreshPlaces()
                state.snackbar(if (label.isBlank())
                    "Label reset to \"${v.systemLabel}\""
                    else "Label saved in FileSpace: \"$label\"")
            })
    }
    ejectTarget?.let { v ->
        VolumeEjectDialog(v,
            onDismiss = { ejectTarget = null },
            onOpenSettings = {
                ejectTarget = null
                if (!openSystemStorageSettings(context, removable = true))
                    state.snackbar("Could not open system storage settings — " +
                        "open Android Settings → Storage manually")
            })
    }
    formatTarget?.let { v ->
        // External volumes only — never offered for internal storage.
        if (v.removable && v.kind != VolumeKind.INTERNAL) {
            VolumeFormatDialog(v,
                onDismiss = { formatTarget = null },
                onOpenSettings = {
                    formatTarget = null
                    if (!openSystemStorageSettings(context, removable = true))
                        state.snackbar("Could not open system storage settings — " +
                            "open Android Settings → Storage manually")
                })
        }
    }
    actionItem?.let { item ->
        ItemActionSheet(state, item,
            (scan.result?.largestFiles ?: emptyList()).map { it.toFsItem() },
            onDismiss = { actionItem = null },
            onChanged = { scan.runAgain() })
    }
}


/** Compact glass volume card: tap to browse, front action icons
 *  (Browse / Rename / Eject / Format) — no hidden overflow menu. */
@Composable
private fun VolumeCard(
    v: VolumeInfo, animate: Boolean,
    onBrowse: () -> Unit, onRename: () -> Unit,
    onEject: () -> Unit, onFormat: () -> Unit, onSystemSettings: () -> Unit,
) {
    val usedFrac = if (v.total > 0) v.used.toFloat() / v.total else 0f
    val animatedFrac by animateFloatAsState(
        targetValue = usedFrac,
        animationSpec = if (animate) MotionTokens.progress() else tween(0),
        label = "storageBar")
    val barColor = when {
        !v.mounted -> MaterialTheme.colorScheme.outline
        usedFrac >= 0.95f -> MaterialTheme.colorScheme.error
        usedFrac >= 0.85f -> Color(0xFFE08A00)
        else -> FtpBlue
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable { onBrowse() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(
                alpha = glassTintAlpha(
                    GlassTokens.CardAlpha, LocalGlassConfig.current.enabled)))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when (v.kind) {
                        VolumeKind.INTERNAL -> FsIcons.Phone
                        VolumeKind.SD_CARD -> FsIcons.SdCard
                        VolumeKind.USB_OTG -> FsIcons.Usb
                        VolumeKind.REMOVABLE -> FsIcons.Storage
                    },
                    contentDescription = null,
                    tint = if (v.mounted) FtpBlue
                           else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.label, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        v.kindLabel + " · " + v.stateLabel +
                            if (v.label != v.systemLabel)
                                " · system name \"${v.systemLabel}\"" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (v.mounted)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (v.mounted && v.total > 0) {
                    Text("${(usedFrac * 100).toInt()}%",
                        style = MaterialTheme.typography.titleMedium,
                        color = barColor)
                }
            }
            Spacer(Modifier.height(10.dp))
            SegmentedBar(listOf(
                animatedFrac to barColor,
                (1f - animatedFrac).coerceAtLeast(0f) to
                    MaterialTheme.colorScheme.surfaceVariant,
            ))
            Spacer(Modifier.height(8.dp))
            Text(
                if (v.mounted && v.total > 0)
                    "${formatSize(v.used)} used · ${formatSize(v.free)} free · " +
                        "${formatSize(v.total)} total"
                else if (v.mounted) "Size not reported by Android"
                else "Not mounted — size unavailable until Android mounts it",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val detail = listOfNotNull(
                v.path.takeIf { it.isNotBlank() },
                v.uuid?.let { "UUID $it" },
            ).joinToString(" · ")
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (v.kind == VolumeKind.INTERNAL) {
                Text("Internal storage cannot be formatted or ejected. " +
                    "Erasing the phone is a factory reset in system Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                VolumeAction(FsIcons.FolderOpen, "Browse", enabled = v.browseable,
                    onClick = onBrowse)
                VolumeAction(FsIcons.Edit, "Rename", enabled = true, onClick = onRename)
                if (v.removable && v.kind != VolumeKind.INTERNAL) {
                    VolumeAction(Icons.Rounded.Eject, "Eject", enabled = true,
                        onClick = onEject)
                    VolumeAction(FsIcons.Warning, "Format", enabled = true,
                        tint = MaterialTheme.colorScheme.error, onClick = onFormat)
                } else {
                    VolumeAction(FsIcons.Settings, "Settings", enabled = true,
                        onClick = onSystemSettings)
                }
            }
        }
    }
}

@Composable
private fun VolumeAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
    enabled: Boolean, tint: Color? = null, onClick: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .heightIn(min = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label,
            tint = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                tint != null -> tint
                else -> MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
    }
}

/** Rename = FileSpace-only display label (persisted). Android gives
 *  apps no way to rename the volume itself; say so plainly. */
@Composable
private fun VolumeRenameDialog(
    v: VolumeInfo, onDismiss: () -> Unit, onSave: (String) -> Unit,
) {
    var text by remember(v.labelKey) {
        mutableStateOf(if (v.label != v.systemLabel) v.label else "")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename in FileSpace") },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(60) },
                    label = { Text("Label shown in FileSpace") },
                    placeholder = { Text(v.systemLabel) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("Android does not let apps rename a storage volume, " +
                    "so this changes only the label inside FileSpace. " +
                    "Other apps and computers will still see " +
                    "\"${v.systemLabel}\". Leave blank to use the system name.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(text.trim()) },
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Save label") }
        },
        dismissButton = {
            Row {
                if (v.label != v.systemLabel) {
                    TextButton(onClick = { onSave("") }) { Text("Reset") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Safely-eject guidance. Apps cannot eject a volume themselves;
 *  the real Eject control lives in system Settings / notification. */
@Composable
private fun VolumeEjectDialog(
    v: VolumeInfo, onDismiss: () -> Unit, onOpenSettings: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Safely eject ${v.label}?") },
        text = {
            Text("FileSpace cannot eject a drive itself — Android " +
                "reserves that for system Settings.\n\n" +
                "1. Wait for any copy/move using this drive to finish.\n" +
                "2. Open system storage settings below, tap this drive, " +
                "then Eject (or use Eject in the drive's notification).\n" +
                "3. Wait until Android says it is safe, then unplug / " +
                "remove it.\n\n" +
                "Pulling it out while files are being written can " +
                "corrupt them.",
                style = MaterialTheme.typography.bodyMedium)
        },
        confirmButton = {
            Button(onClick = onOpenSettings,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Open system storage settings")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

/**
 * Format guard for EXTERNAL volumes only: type-to-confirm plus an
 * erase acknowledgement, then hand off to system Settings — the
 * only place Android actually formats. FileSpace never formats
 * (and never pretends to), and internal storage never reaches here.
 */
@Composable
private fun VolumeFormatDialog(
    v: VolumeInfo, onDismiss: () -> Unit, onOpenSettings: () -> Unit,
) {
    var typed by remember(v.labelKey) { mutableStateOf("") }
    var acknowledged by remember(v.labelKey) { mutableStateOf(false) }
    val ready = typed.trim() == "FORMAT" && acknowledged
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Format ${v.label}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Formatting erases EVERYTHING on this " +
                    "${v.kindLabel.lowercase()} (${formatSize(v.total)}" +
                    (v.uuid?.let { ", UUID $it" } ?: "") + "). " +
                    "Photos, videos and documents on it will be gone " +
                    "and cannot be recovered by FileSpace. Back up " +
                    "anything you need first.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(10.dp))
                Text("FileSpace cannot format a drive itself — Android " +
                    "only allows that in system Settings. After you " +
                    "confirm below, system storage settings will open; " +
                    "tap this drive, then Format / Erase, and confirm " +
                    "there. Nothing is erased until you confirm in " +
                    "system Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = acknowledged,
                        onCheckedChange = { acknowledged = it })
                    Text("I understand everything on ${v.label} will be erased",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.clickable { acknowledged = !acknowledged })
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = typed, onValueChange = { typed = it },
                    label = { Text("Type FORMAT to continue") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = onOpenSettings, enabled = ready,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Open system settings to format")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

// ---------------- Clean up ----------------

@Composable
fun CleanupScreen(state: AppState) {
    val context = LocalContext.current
    val scan = rememberStorageScan(state)
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var freedNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        cacheBytes = withContext(Dispatchers.IO) { FileEngine.cacheSize(context) }
    }
    val result = scan.result
    // path -> analyzed file for everything selectable
    val selectable = remember(result) {
        val map = mutableMapOf<String, AnalyzedFile>()
        result?.let { r ->
            r.duplicates.forEach { g -> g.files.forEach { map[it.path] = it } }
            r.largeFiles.forEach { map[it.path] = it }
            r.oldApks.forEach { map[it.path] = it }
            r.emptyFolders.forEach { map[it.path] = it }
        }
        map
    }
    val selectedFiles = selected.mapNotNull { selectable[it] }
    val selectedBytes = selectedFiles.sumOf { it.size }

    fun toggle(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Clean up", onBack = state.goBack,
            actions = {
                IconButton(onClick = { selected = emptySet(); scan.runAgain() },
                    modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Refresh, contentDescription = "Rescan")
                }
            })
        if (scan.scanning && result == null) {
            Column(Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text("Scanning for duplicates, large files, old APKs and empty folders…",
                    style = MaterialTheme.typography.bodyMedium)
                Text("${scan.scannedCount} files checked",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { scan.job?.cancel(); scan.scanning = false },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel scan") }
            }
            return@Column
        }
        if (result == null) {
            EmptyState("Scan cancelled",
                "Nothing was changed. Run the scan again when you are ready.",
                actionLabel = "Scan again", onAction = { scan.runAgain() })
            return@Column
        }
        LazyColumn(state = state.listState("cleanup"), modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Text("Nothing is deleted automatically. Tick what you no longer " +
                    "need, check the total, then move it to the Recycle Bin — " +
                    "space is freed when the bin is emptied, and items can be " +
                    "restored while kept in the bin (" +
                    binRetentionLabel(state.settings.binRetentionDays) + ").",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
            if (selectedFiles.isNotEmpty()) {
                item {
                    Text("${selectedFiles.size} selected · ${formatSize(selectedBytes)}",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
            freedNote?.let { note ->
                item {
                    Text(note, style = MaterialTheme.typography.bodyMedium,
                        color = SuccessColor,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            // Own cache only — never other apps' caches, no fake junk.
            item { SectionHeader("FileSpace cache") }
            item {
                SettingsRow(FsIcons.Storage, "App cache",
                    cacheBytes?.let { "${formatSize(it)} of temporary files" }
                        ?: "Measuring…",
                    trailing = {
                        TextButton(
                            enabled = (cacheBytes ?: 0) > 0,
                            onClick = {
                                state.scope.launch {
                                    val freed = withContext(Dispatchers.IO) {
                                        FileEngine.clearCache(context) }
                                    cacheBytes = withContext(Dispatchers.IO) {
                                        FileEngine.cacheSize(context) }
                                    freedNote = "Cache cleared — freed ${formatSize(freed)}."
                                }
                            }) { Text("Clear") }
                    })
            }
            if (result.duplicates.isNotEmpty()) {
                item {
                    SectionHeader(
                        "Duplicates · ${result.duplicates.size} groups · " +
                            "${formatSize(result.duplicates.sumOf { it.reclaimable })} reclaimable")
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp)) {
                        TextButton(onClick = {
                            // Keep the newest copy of each group.
                            selected = selected + result.duplicates
                                .flatMap { g -> g.files.drop(1).map { it.path } }
                        }) { Text("Select copies (keep newest)") }
                    }
                }
                items(result.duplicates.take(50)) { group ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("${group.files.size} copies · ${formatSize(group.sizeEach)} each",
                            style = MaterialTheme.typography.labelLarge)
                        group.files.forEachIndexed { index, file ->
                            CleanupRow(file, checked = file.path in selected,
                                note = if (index == 0) "newest" else null) {
                                toggle(file.path)
                            }
                        }
                    }
                }
                if (result.duplicatesTruncated) {
                    item {
                        Text("Duplicate check stopped at its safety limit — " +
                            "more duplicates may exist.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
            if (result.largeFiles.isNotEmpty()) {
                item { SectionHeader("Large files (100 MB+)") }
                items(result.largeFiles.take(50)) { file ->
                    CleanupRow(file, checked = file.path in selected,
                        modifier = Modifier.padding(horizontal = 16.dp)) {
                        toggle(file.path)
                    }
                }
            }
            if (result.oldApks.isNotEmpty()) {
                item { SectionHeader("Old APKs (30+ days)") }
                items(result.oldApks.take(50)) { file ->
                    CleanupRow(file, checked = file.path in selected,
                        modifier = Modifier.padding(horizontal = 16.dp)) {
                        toggle(file.path)
                    }
                }
            }
            if (result.emptyFolders.isNotEmpty()) {
                item { SectionHeader("Empty folders") }
                items(result.emptyFolders.take(50)) { folder ->
                    CleanupRow(folder, checked = folder.path in selected,
                        modifier = Modifier.padding(horizontal = 16.dp)) {
                        toggle(folder.path)
                    }
                }
            }
            if (result.duplicates.isEmpty() && result.largeFiles.isEmpty() &&
                result.oldApks.isEmpty() && result.emptyFolders.isEmpty()) {
                item {
                    EmptyState("Nothing to clean",
                        "No duplicates, large files, old APKs or empty folders " +
                        "were found in the folders FileSpace can read.")
                }
            }
            item {
                Text(
                    "Scanned ${result.scannedFiles} files" +
                        (if (result.inaccessibleFolders > 0)
                            " · ${result.inaccessibleFolders} folder(s) Android would " +
                            "not let FileSpace read were skipped" else "") +
                        (if (result.truncated) " · scan hit its safety limit" else "") +
                        ". Other apps' caches are not touched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        if (selectedFiles.isNotEmpty()) {
            BottomActionBar(
                actions = listOf(
                    BottomAction(FsIcons.SelectAll, "Select all") {
                        selected = selectable.keys.toSet() },
                    BottomAction(FsIcons.Close, "Clear") { selected = emptySet() },
                    BottomAction(FsIcons.Trash,
                        "Bin ${selectedFiles.size} · ${formatSize(selectedBytes)}",
                        destructive = true) { confirmDelete = true },
                ),
                leadingText = "To free after bin empties: ${formatSize(selectedBytes)}",
            )
        }
    }

    if (confirmDelete) {
        DeleteItemsDialog(
            state = state,
            items = selectedFiles.map { it.toFsItem() },
            onDismiss = { confirmDelete = false },
            onDone = {
                confirmDelete = false
                freedNote = "Moved ${selectedFiles.size} item(s) " +
                    "(${formatSize(selectedBytes)}) to the Recycle Bin. " +
                    "Space is freed when you empty the bin."
                selected = emptySet()
                scan.runAgain()
            },
        )
    }
}

@Composable
private fun CleanupRow(
    file: AnalyzedFile,
    checked: Boolean,
    note: String? = null,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Icon(
            if (file.isFolder) FsIcons.Folder
            else FsIcons.forKind(kindOf(file.name, null, false)),
            contentDescription = null,
            tint = kindColor(kindOf(file.name, null, file.isFolder)),
            modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name + (note?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (file.isFolder) "Empty folder" else formatSize(file.size)) +
                    " · " + file.path.substringBeforeLast('/'),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
