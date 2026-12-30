package com.arybishal.filespace

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * v0.4.0 part B (UI/navigation): app-lock gate, encrypted Vault,
 * batch-rename / hide dialogs, dual-pane browser, home-screen
 * shortcut, timeline grouping and retention-aware bin purge.
 *
 * Uses core (FeaturesCore.kt): AppSettings.language ("EN"/"NE"),
 * binRetentionDays (0 = keep until manually emptied), appLockEnabled,
 * dualPane, L10n.t, PinHash, VaultCrypto/VaultKeystore,
 * planBatchRenameItems and groupByDay.
 */

/** L10n with honest fallback: unknown key -> English label. */
fun tr(lang: String, key: String, fallback: String): String =
    runCatching { L10n.t(lang, key) }.getOrNull()
        ?.takeIf { it.isNotBlank() && it != key } ?: fallback

/** Retention-aware purge (Trash.kt keeps its fixed 7-day helper;
 *  callers that know the setting purge through here instead). */
fun purgeBinWithRetention(context: Context, retentionDays: Int): Int {
    if (retentionDays <= 0) return 0 // 0 = keep until manually emptied
    val days = retentionDays.coerceIn(1, 365)
    val cutoff = System.currentTimeMillis() - days * DAY_MS
    val expired = Trash.entries(context).filter { it.deletedAt < cutoff }
    if (expired.isEmpty()) return 0
    return Trash.deletePermanently(context, expired.map { it.id }.toSet())
}

fun binRetentionLabel(retentionDays: Int): String =
    if (retentionDays <= 0) "until you empty the bin" else "$retentionDays days"

fun binDaysRemaining(entry: TrashEntry, retentionDays: Int,
                     now: Long = System.currentTimeMillis()): Int {
    if (retentionDays <= 0) return Int.MAX_VALUE
    val expires = entry.deletedAt + retentionDays.coerceIn(1, 365) * DAY_MS
    return ((expires - now + DAY_MS - 1) / DAY_MS).toInt().coerceAtLeast(0)
}

// ---------------- PIN (app lock + vault gate) ----------------

/** Core [PinHash] (salted PBKDF2) in prefs "filespace_lock". The PIN itself
 *  is never stored. This is a casual-access lock, not encryption:
 *  the Vault's real protection is its Keystore AES-GCM key. */
object LockPin {
    private const val PREFS = "filespace_lock"
    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPin(context: Context): Boolean =
        !prefs(context).getString("pinHash", null).isNullOrEmpty()

    fun setPin(context: Context, pin: String) {
        prefs(context).edit().putString("pinHash", PinHash.encode(pin)).apply()
    }

    fun verify(context: Context, pin: String): Boolean =
        PinHash.verify(pin, prefs(context).getString("pinHash", null))
}

@Composable
fun SetPinDialog(title: String, onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text("Choose a 4–8 digit PIN. It is stored only as a salted " +
                    "hash on this phone. If you forget it, the Vault cannot " +
                    "be opened from inside FileSpace.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(8); error = null },
                    label = { Text("PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it.filter(Char::isDigit).take(8); error = null },
                    label = { Text("Confirm PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                when {
                    pin.length < 4 -> error = "PIN must be at least 4 digits"
                    pin != confirm -> error = "PINs do not match"
                    else -> onSet(pin)
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Set PIN") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Full-screen lock gate. FLAG_SECURE while shown so recents /
 * screenshots cannot leak file names. Device-credential fallback
 * only when the phone itself has a secure lock screen.
 */
@Composable
fun LockScreen(state: AppState, title: String, subtitle: String,
               onUnlock: () -> Unit, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    BackHandler { onBack?.invoke() /* app lock: back does not bypass */ }

    val keyguard = remember {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    val deviceSecure = remember { keyguard?.isDeviceSecure == true }
    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onUnlock()
        else error = "Device unlock was cancelled"
    }

    fun tryUnlock() {
        if (checking || pin.isEmpty()) return
        checking = true
        val entered = pin
        state.scope.launch {
            val ok = withContext(Dispatchers.IO) { LockPin.verify(context, entered) }
            checking = false
            if (ok) { pin = ""; onUnlock() }
            else { error = "Wrong PIN"; pin = "" }
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(FsIcons.Lock, contentDescription = null,
            modifier = Modifier.size(52.dp),
            tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.filter(Char::isDigit).take(8); error = null },
            label = { Text("PIN") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth().widthIn(max = 320.dp))
        Spacer(Modifier.height(14.dp))
        Button(onClick = { tryUnlock() }, enabled = !checking && pin.length >= 4,
            modifier = Modifier.fillMaxWidth().widthIn(max = 320.dp)
                .heightIn(min = 52.dp)) {
            Text(if (checking) "Checking…" else "Unlock")
        }
        if (deviceSecure) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = {
                @Suppress("DEPRECATION")
                val intent = keyguard?.createConfirmDeviceCredentialIntent(
                    "Unlock FileSpace", "Use your phone lock to open FileSpace")
                if (intent != null) runCatching { credentialLauncher.launch(intent) }
                    .onFailure { error = "Device unlock is not available" }
                else error = "Device unlock is not available"
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Use phone lock instead")
            }
        }
        if (onBack != null) {
            TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Back")
            }
        }
    }
}

// ---------------- Vault (AES-GCM, Android Keystore) ----------------

data class VaultEntry(
    val id: String, val name: String, val size: Long,
    val addedAt: Long, val storedName: String,
)

/**
 * Vault storage: app-private filesDir/vault, each file encrypted
 * with core [VaultCrypto] (AES-256-GCM, "FSV1" header) under the
 * non-exportable Android Keystore key from [VaultKeystore].
 * Metadata (name/size/date) in index.json inside the same private
 * dir. Uninstalling FileSpace deletes the vault and its key.
 */
object VaultStore {
    private const val KEY_ALIAS = "filespace_vault"

    fun vaultDir(context: Context): File =
        File(context.filesDir, "vault").apply { mkdirs() }

    private fun indexFile(context: Context) = File(vaultDir(context), "index.json")

    @Synchronized
    fun entries(context: Context): List<VaultEntry> {
        val raw = runCatching { indexFile(context).readText() }.getOrNull()
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                VaultEntry(o.optString("id"), o.optString("name"),
                    o.optLong("size"), o.optLong("addedAt"),
                    o.optString("stored"))
            }.filter {
                it.id.isNotEmpty() && it.storedName.isNotEmpty() &&
                    File(vaultDir(context), it.storedName).exists()
            }.sortedByDescending { it.addedAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun saveEntries(context: Context, entries: List<VaultEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(JSONObject().put("id", e.id).put("name", e.name)
                .put("size", e.size).put("addedAt", e.addedAt)
                .put("stored", e.storedName))
        }
        val tmp = File(vaultDir(context), "index.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(indexFile(context))) {
            indexFile(context).writeText(arr.toString()); tmp.delete()
        }
    }

    /** Encrypt [input] into the vault. Returns entry or null on failure
     *  (partial file removed; the source is never touched). */
    @Synchronized
    fun add(context: Context, name: String, input: InputStream): VaultEntry? {
        val id = UUID.randomUUID().toString()
        val storedName = "$id.vault"
        val dest = File(vaultDir(context), storedName)
        return try {
            var plainBytes = 0L
            val counting = object : InputStream() {
                override fun read(): Int = input.read().also { if (it >= 0) plainBytes++ }
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    input.read(b, off, len).also { if (it > 0) plainBytes += it }
            }
            dest.outputStream().buffered().use { out ->
                VaultCrypto.encrypt(counting, out, VaultKeystore.getOrCreateKey())
            }
            val entry = VaultEntry(id, name.ifBlank { "file" }, plainBytes,
                System.currentTimeMillis(), storedName)
            saveEntries(context, entries(context) + entry)
            entry
        } catch (_: Exception) {
            dest.delete(); null
        }
    }

    /** Decrypt [entry] into [out]. False on any failure (wrong key,
     *  tampered file); caller removes the partial output. */
    fun exportTo(context: Context, entry: VaultEntry, out: OutputStream): Boolean =
        try {
            File(vaultDir(context), entry.storedName).inputStream().buffered().use { input ->
                VaultCrypto.decrypt(input, out, VaultKeystore.getOrCreateKey())
            }
            true
        } catch (_: Exception) { false }

    @Synchronized
    fun delete(context: Context, entry: VaultEntry): Boolean {
        val ok = File(vaultDir(context), entry.storedName).delete()
        saveEntries(context, entries(context).filterNot { it.id == entry.id })
        return ok
    }
}

@Composable
fun VaultScreen(state: AppState) {
    val context = LocalContext.current
    var pinTick by remember { mutableStateOf(0) }
    val hasPin = remember(pinTick) { LockPin.hasPin(context) }
    var unlocked by remember { mutableStateOf(false) }
    var showSetPin by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleteEntry by remember { mutableStateOf<VaultEntry?>(null) }

    fun reload() {
        state.scope.launch {
            entries = withContext(Dispatchers.IO) { VaultStore.entries(context) }
        }
    }
    LaunchedEffect(unlocked) { if (unlocked) reload() }

    val addLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        state.scope.launch {
            var ok = 0; var failed = 0
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    val name = queryOpenableName(context, uri) ?: "file"
                    val entry = runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            VaultStore.add(context, name, input)
                        }
                    }.getOrNull()
                    if (entry != null) ok++ else failed++
                }
            }
            busy = false; reload()
            state.snackbar(when {
                failed == 0 -> "Added $ok file(s) to Vault (originals untouched)"
                ok == 0 -> "Could not add to Vault — files unchanged"
                else -> "Added $ok to Vault; $failed failed"
            })
        }
    }

    fun export(entry: VaultEntry) {
        busy = true
        state.scope.launch {
            val message = withContext(Dispatchers.IO) {
                val dir = File(FileEngine.internalRoot(), "Download").apply { mkdirs() }
                val safe = safeChildName(entry.name)
                val target = safeChildFile(dir,
                    keepBothName(safe, dir.list()?.toSet() ?: emptySet()))
                if (target == null) "Export failed — bad file name"
                else {
                    val ok = runCatching {
                        target.outputStream().buffered().use { out ->
                            VaultStore.exportTo(context, entry, out)
                        }
                    }.getOrDefault(false)
                    if (ok) {
                        MediaScan.scan(context, target.absolutePath)
                        "Exported to Download/${target.name}"
                    } else {
                        target.delete()
                        "Export failed — vault copy kept"
                    }
                }
            }
            busy = false
            state.snackbar(message)
        }
    }

    when {
        !hasPin -> {
            Column(Modifier.fillMaxSize()) {
                PushedTopBar("Vault", onBack = state.goBack)
                EmptyState("Set a PIN for the Vault",
                    "Vault files are encrypted with AES-GCM using a key in " +
                    "the Android Keystore and stored in FileSpace's private " +
                    "folder. The PIN gates opening the Vault in the app. " +
                    "Uninstalling FileSpace deletes the vault.",
                    actionLabel = "Set PIN", onAction = { showSetPin = true })
            }
        }
        !unlocked -> LockScreen(state, "Vault locked",
            "Enter your FileSpace PIN to open the Vault.",
            onUnlock = { unlocked = true }, onBack = state.goBack)
        else -> Column(Modifier.fillMaxSize()) {
            PushedTopBar("Vault",
                subtitle = entries?.let {
                    "${it.size} file(s) · ${formatSize(it.sumOf { e -> e.size })} · AES-GCM (Keystore)"
                },
                onBack = state.goBack,
                actions = {
                    IconButton(onClick = { unlocked = false },
                        modifier = Modifier.size(48.dp)) {
                        Icon(FsIcons.Lock, contentDescription = "Lock vault")
                    }
                })
            Text("Encrypted copies live in FileSpace's private folder. " +
                "Adding a file copies it in — the original stays where it " +
                "is; delete the original yourself if you want only the " +
                "vault copy. Export decrypts into Download.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            val list = entries
            when {
                list == null -> Box(Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Box(Modifier.weight(1f)) {
                    EmptyState("Vault is empty",
                        "Tap Add files to encrypt copies of documents or photos here.")
                }
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(list, key = { it.id }) { entry ->
                        Column {
                            Row(Modifier.fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .heightIn(min = 52.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(FsIcons.Lock, null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.name, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyLarge)
                                    Text("${formatSize(entry.size)} · added " +
                                        formatDate(entry.addedAt),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(Modifier.padding(start = 50.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { export(entry) },
                                    enabled = !busy,
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Icon(FsIcons.Download, null,
                                        modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp)); Text("Export")
                                }
                                TextButton(onClick = { deleteEntry = entry },
                                    enabled = !busy) {
                                    Text("Delete",
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            BottomActionBar(listOf(
                BottomAction(FsIcons.Plus, "Add files") {
                    runCatching { addLauncher.launch(arrayOf("*/*")) }
                        .onFailure { state.snackbar("No file picker available") }
                },
                BottomAction(FsIcons.Lock, "Lock") { unlocked = false },
            ))
        }
    }

    if (showSetPin) {
        SetPinDialog("Set Vault PIN",
            onDismiss = { showSetPin = false },
            onSet = { pin ->
                state.scope.launch {
                    withContext(Dispatchers.IO) { LockPin.setPin(context, pin) }
                    showSetPin = false; pinTick++; unlocked = true
                }
            })
    }
    deleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteEntry = null },
            title = { Text("Delete from Vault?") },
            text = { Text("\"${entry.name}\" will be permanently deleted " +
                "from the Vault. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    deleteEntry = null
                    state.scope.launch {
                        withContext(Dispatchers.IO) { VaultStore.delete(context, entry) }
                        reload()
                        state.snackbar("Deleted ${entry.name} from Vault")
                    }
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteEntry = null }) { Text("Cancel") }
            },
        )
    }
}

fun queryOpenableName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri,
        arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()

// ---------------- Batch rename / hide ----------------

data class BatchRenamePreview(
    val item: FsItem, val newName: String, val error: String?,
)

/** Preview via core [planBatchRenameItems] ({n}/{name}/{ext}/{date}).
 *  [existingNames] must be folder names NOT in this batch. */
fun batchRenamePreview(
    items: List<FsItem>, pattern: String, start: Int, pad: Int,
    preserveExt: Boolean, existingNames: Set<String>,
): List<BatchRenamePreview> {
    val plan = planBatchRenameItems(items, pattern, start, pad,
        preserveExt, existingNames)
    return items.zip(plan.entries).map { (item, entry) ->
        BatchRenamePreview(item, entry.newName,
            entry.problem ?: if (!entry.changed) "Unchanged" else null)
    }
}

@Composable
fun BatchRenameDialog(state: AppState, items: List<FsItem>,
                      existingNames: Set<String> = emptySet(),
                      onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var pattern by remember { mutableStateOf("{name} {n}") }
    var startText by remember { mutableStateOf("1") }
    var pad by remember { mutableStateOf(0) }
    var preserveExt by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val previews = remember(pattern, startText, pad, preserveExt, items) {
        batchRenamePreview(items, pattern, startText.toIntOrNull() ?: 1,
            pad, preserveExt, existingNames)
    }
    val renameable = previews.filter { it.error == null }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Batch rename ${items.size} item(s)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = pattern, onValueChange = { pattern = it },
                    label = { Text("Pattern — {n} {name} {ext} {date}") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Start") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f))
                    Column {
                        Text("Pad zeros: $pad",
                            style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { pad = (pad - 1).coerceAtLeast(0) }) {
                                Text("−")
                            }
                            TextButton(onClick = { pad = (pad + 1).coerceAtMost(6) }) {
                                Text("+")
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Keep file extension", modifier = Modifier.weight(1f))
                    GlassSwitch(checked = preserveExt,
                        onCheckedChange = { preserveExt = it },
                        description = "Keep file extension")
                }
                Spacer(Modifier.height(8.dp))
                previews.take(30).forEach { p ->
                    Text("${p.item.name}  →  ${p.newName}" +
                        (p.error?.let { "  ($it)" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (p.error == null)
                            MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.error,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (previews.size > 30) Text("…and ${previews.size - 30} more",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                busy = true
                state.scope.launch {
                    var ok = 0; val failed = mutableListOf<String>()
                    withContext(Dispatchers.IO) {
                        for (p in renameable) {
                            when (val r = FileEngine.renameOutcome(
                                context, p.item, p.newName)) {
                                is FileEngine.RenameOutcome.Success -> ok++
                                is FileEngine.RenameOutcome.Error ->
                                    failed.add("${p.item.name}: ${r.message}")
                                is FileEngine.RenameOutcome.NeedsConsent ->
                                    failed.add("${p.item.name}: Android needs " +
                                        "write consent — rename it individually")
                            }
                        }
                    }
                    busy = false
                    state.snackbar(when {
                        failed.isEmpty() -> "Renamed $ok item(s)"
                        ok == 0 -> "Batch rename failed: ${failed.first()}"
                        else -> "Renamed $ok; ${failed.size} failed (${failed.first()})"
                    })
                    onDone()
                }
            }, enabled = !busy && renameable.isNotEmpty(),
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Rename ${renameable.size}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}

/** Hide = dot-prefix rename, unhide = strip the dot. Warning first:
 *  some apps/media indexers stop seeing hidden files. */
@Composable
fun HideUnhideDialog(state: AppState, items: List<FsItem>,
                     onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val toHide = items.filterNot { it.name.startsWith(".") }
    val toUnhide = items.filter { it.name.startsWith(".") && it.name.length > 1 }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(when {
            toUnhide.isEmpty() -> "Hide ${toHide.size} item(s)?"
            toHide.isEmpty() -> "Unhide ${toUnhide.size} item(s)?"
            else -> "Hide / unhide ${items.size} item(s)?"
        }) },
        text = {
            Text("Hiding renames a file to start with a dot (for example " +
                "\".photo.jpg\"). Hidden files disappear from most apps and " +
                "galleries, and from FileSpace unless \"Show hidden files\" " +
                "is on. Nothing is encrypted — anyone who shows hidden " +
                "files can see them. Use the Vault for real protection.",
                style = MaterialTheme.typography.bodyMedium)
        },
        confirmButton = {
            Button(onClick = {
                busy = true
                state.scope.launch {
                    var ok = 0; var failed = 0
                    withContext(Dispatchers.IO) {
                        for (item in toHide) {
                            if (FileEngine.renameOutcome(context, item,
                                    "." + item.name)
                                is FileEngine.RenameOutcome.Success) ok++ else failed++
                        }
                        for (item in toUnhide) {
                            if (FileEngine.renameOutcome(context, item,
                                    item.name.removePrefix("."))
                                is FileEngine.RenameOutcome.Success) ok++ else failed++
                        }
                    }
                    busy = false
                    state.snackbar(if (failed == 0) "Done — $ok item(s) updated"
                        else "Updated $ok; $failed failed")
                    onDone()
                }
            }, enabled = !busy && (toHide.isNotEmpty() || toUnhide.isNotEmpty()),
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Continue") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}

// ---------------- Home-screen shortcut ----------------

const val EXTRA_SHORTCUT_PATH = "filespace_shortcut_path"
const val EXTRA_SHORTCUT_NAME = "filespace_shortcut_name"
const val EXTRA_SHORTCUT_FOLDER = "filespace_shortcut_folder"
const val EXTRA_SHORTCUT_PLACE = "filespace_shortcut_place"

data class ShortcutRequest(
    val path: String, val name: String, val isFolder: Boolean,
    val placeId: String, val at: Long,
)

fun shortcutRequestFrom(intent: Intent?): ShortcutRequest? {
    val path = intent?.getStringExtra(EXTRA_SHORTCUT_PATH) ?: return null
    return ShortcutRequest(
        path = path,
        name = intent.getStringExtra(EXTRA_SHORTCUT_NAME)
            ?: path.substringAfterLast('/').ifBlank { "Shortcut" },
        isFolder = intent.getBooleanExtra(EXTRA_SHORTCUT_FOLDER, false),
        placeId = intent.getStringExtra(EXTRA_SHORTCUT_PLACE) ?: "internal",
        at = System.currentTimeMillis(),
    )
}

/** Pin a launcher shortcut to a file/folder. Honest snackbar when the
 *  launcher does not support pinned shortcuts. */
fun addHomeShortcut(state: AppState, item: FsItem) {
    val context = state.context
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
        state.snackbar("This launcher does not support pinned shortcuts")
        return
    }
    val intent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        putExtra(EXTRA_SHORTCUT_PATH, item.id)
        putExtra(EXTRA_SHORTCUT_NAME, item.name)
        putExtra(EXTRA_SHORTCUT_FOLDER, item.isFolder)
        putExtra(EXTRA_SHORTCUT_PLACE, item.placeId)
    }
    val info = ShortcutInfoCompat.Builder(
        context, "fs_" + item.id.hashCode().toUInt().toString(36))
        .setShortLabel(item.name.take(24).ifBlank { "FileSpace" })
        .setLongLabel(item.name)
        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(intent)
        .build()
    val requested = runCatching {
        ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }.getOrDefault(false)
    state.snackbar(if (requested)
        "Shortcut requested — confirm on your home screen"
    else "Could not create shortcut on this launcher")
}

// ---------------- Gallery timeline grouping ----------------

/** Day groups from core [groupByDay]: Today / Yesterday / date,
 *  newest first, undated last. */
fun timelineGroups(items: List<FsItem>,
                   now: Long = System.currentTimeMillis()):
        List<Pair<String, List<FsItem>>> =
    groupByDay(items, now).map { it.label to it.items }

// ---------------- Dual pane ----------------

/**
 * Two independent folder panes side by side (Row halves; works in
 * portrait, best in landscape/tablet). Path folders only — an SAF
 * start falls back to internal storage with a note. Tap folder =
 * navigate that pane, tap file = open, long-press = select, then
 * Copy/Move to the other pane (real engine, keep-both conflicts).
 */
@Composable
fun DualPaneBrowser(state: AppState, place: Place, startId: String,
                    startLabel: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val internal = remember { FileEngine.internalRoot().absolutePath }
    var leftPath by remember(place.id, startId) {
        mutableStateOf(if (startId.startsWith("content://")) internal else startId)
    }
    var rightPath by remember(place.id, startId) { mutableStateOf(internal) }
    var refreshTick by remember { mutableStateOf(0) }
    BackHandler { onClose() }

    fun copyToOther(items: List<FsItem>, destPath: String, move: Boolean) {
        if (items.isEmpty()) return
        if (state.operationRunning) {
            state.snackbar("Another operation is already running — cancel it first.")
            return
        }
        val title = if (move) "Moving" else "Copying"
        state.scope.launch {
            val result = withContext(Dispatchers.IO) {
                state.beginOperation(title, items.map {
                    JournalItem(it.name, it.id, destPath)
                })
                FileEngine.copyOrMove(context, items,
                    FileEngine.Dest.Path(File(destPath)), move,
                    conflict = { _, _ -> ConflictAction.KEEP_BOTH },
                    onProgress = { state.updateProgress(it) },
                    isCancelled = { state.opCancelRequested },
                    onItemStart = { state.journalItemStarted(it.name) },
                    onItemResult = { state.journalItemResult(it) })
            }
            state.finishOperation(result.report(title),
                "${if (move) "Moved" else "Copied"} ${result.succeeded} item(s) to other pane")
            refreshTick++
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PushedTopBar("Dual pane",
            subtitle = if (startId.startsWith("content://"))
                "Added (picker) folders open in single view; panes show storage folders"
            else startLabel,
            onBack = onClose,
            actions = {
                IconButton(onClick = { refreshTick++ }, modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Refresh, contentDescription = "Refresh both panes")
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(FsIcons.Close, contentDescription = "Close dual pane")
                }
            })
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                DualPane(state, leftPath, refreshTick,
                    onNavigate = { leftPath = it },
                    onCopyToOther = { copyToOther(it, rightPath, move = false) },
                    onMoveToOther = { copyToOther(it, rightPath, move = true) })
            }
            VerticalDivider()
            Box(Modifier.weight(1f).fillMaxHeight()) {
                DualPane(state, rightPath, refreshTick,
                    onNavigate = { rightPath = it },
                    onCopyToOther = { copyToOther(it, leftPath, move = false) },
                    onMoveToOther = { copyToOther(it, leftPath, move = true) })
            }
        }
    }
}

@Composable
private fun DualPane(state: AppState, path: String, refreshTick: Int,
                     onNavigate: (String) -> Unit,
                     onCopyToOther: (List<FsItem>) -> Unit,
                     onMoveToOther: (List<FsItem>) -> Unit) {
    var items by remember(path) { mutableStateOf<List<FsItem>?>(null) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var selection by remember(path) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(path, refreshTick, state.resumeTick) {
        val result = withContext(Dispatchers.IO) {
            FileEngine.listPath("internal", path)
        }
        when (result) {
            is ListResult.Ok -> {
                items = sortItems(
                    filterItems(result.items, state.settings.showHidden, null),
                    FolderPrefs())
                error = null
            }
            is ListResult.PermissionDenied -> { items = emptyList(); error = result.reason }
            is ListResult.Error -> { items = emptyList(); error = result.message }
        }
        val ids = items?.map { it.id }?.toSet() ?: emptySet()
        if (selection.any { it !in ids }) selection = selection.intersect(ids)
    }
    val list = items
    val selectedItems = list?.filter { it.id in selection } ?: emptyList()
    val parent = File(path).parentFile
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { parent?.let { onNavigate(it.absolutePath) } },
                enabled = parent != null, modifier = Modifier.size(44.dp)) {
                Icon(FsIcons.Back, contentDescription = "Up one folder")
            }
            Column(Modifier.weight(1f)) {
                Text(File(path).name.ifBlank { path }, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(path, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider()
        when {
            list == null -> Box(Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Box(Modifier.weight(1f).padding(16.dp)) {
                Text(error!!, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list.isEmpty() -> Box(Modifier.weight(1f).padding(16.dp)) {
                Text("Empty folder", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = item.id in selection,
                        selectionMode = selection.isNotEmpty(),
                        compact = true, showThumb = state.settings.thumbnails,
                        onTap = {
                            when {
                                selection.isNotEmpty() ->
                                    selection = if (item.id in selection)
                                        selection - item.id else selection + item.id
                                item.isFolder -> onNavigate(item.id)
                                else -> state.openItem(item, list)
                            }
                        },
                        onLongPress = {
                            selection = if (item.id in selection)
                                selection - item.id else selection + item.id
                        },
                        onOverflow = {
                            selection = if (item.id in selection)
                                selection - item.id else selection + item.id
                        })
                }
            }
        }
        if (selection.isNotEmpty()) {
            Column(Modifier.padding(8.dp)) {
                Text("${selection.size} selected", fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        onCopyToOther(selectedItems); selection = emptySet()
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("Copy →", maxLines = 1, softWrap = false, fontSize = 13.sp)
                    }
                    OutlinedButton(onClick = {
                        onMoveToOther(selectedItems); selection = emptySet()
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("Move →", maxLines = 1, softWrap = false, fontSize = 13.sp)
                    }
                    TextButton(onClick = { selection = emptySet() },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear") }
                }
            }
        }
    }
}

// ---------------- Removable-storage guidance ----------------

/** Honest NTFS/exFAT + safely-remove copy for places/storage rows. */
const val REMOVABLE_GUIDANCE =
    "USB/SD drives formatted NTFS may be read-only or not mount on " +
    "many phones; exFAT and FAT32 work best. Before unplugging, use " +
    "Android Settings → Storage → Eject (or the notification's Eject) " +
    "so writes finish — pulling a drive mid-copy can corrupt files."

@Composable
fun RemovableGuidanceText() {
    Text(REMOVABLE_GUIDANCE,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}

val IS_ANDROID_11_PLUS: Boolean get() = Build.VERSION.SDK_INT >= 30
