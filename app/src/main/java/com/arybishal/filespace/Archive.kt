package com.arybishal.filespace

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** ZIP limits (zip-bomb guard). */
object ZipLimits {
    const val MAX_ENTRIES = 10_000
    const val MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024 // 2 GB extracted
    const val MAX_RATIO = 100L // uncompressed / compressed warning+block
}

data class ZipEntryInfo(val name: String, val size: Long, val compressed: Long,
                        val isDir: Boolean)

class ArchiveException(message: String) : Exception(message)

/** Zip-slip: entry must stay inside [destDir] after normalisation. */
fun safeZipTarget(destDir: File, entryName: String): File? {
    if (entryName.isBlank() || entryName.startsWith("/") ||
        entryName.startsWith("\\") || Regex("^[A-Za-z]:").containsMatchIn(entryName)) return null
    val dest = destDir.canonicalFile
    val target = File(dest, entryName).canonicalFile
    return if (target.path == dest.path ||
        target.path.startsWith(dest.path + File.separator)) target else null
}

fun zipBombProblem(entries: List<ZipEntryInfo>): String? {
    if (entries.size > ZipLimits.MAX_ENTRIES)
        return "This ZIP has ${entries.size} entries (limit ${ZipLimits.MAX_ENTRIES}). Extracting it is blocked for safety."
    val total = entries.sumOf { it.size.coerceAtLeast(0) }
    if (total > ZipLimits.MAX_TOTAL_BYTES)
        return "This ZIP expands to ${formatSize(total)} (limit ${formatSize(ZipLimits.MAX_TOTAL_BYTES)}). Extracting it is blocked for safety (zip bomb protection)."
    val compressed = entries.sumOf { it.compressed.coerceAtLeast(0) }
    if (compressed > 0 && total / compressed > ZipLimits.MAX_RATIO && total > 100L * 1024 * 1024)
        return "This ZIP expands ${total / compressed}x its size — that looks like a zip bomb, so extracting is blocked."
    return null
}

object ArchiveEngine {
    fun listEntries(open: () -> InputStream?): List<ZipEntryInfo> {
        val input = open() ?: throw ArchiveException("Could not open this ZIP file.")
        val out = mutableListOf<ZipEntryInfo>()
        ZipInputStream(input.buffered()).use { zip ->
            var e: ZipEntry? = zip.nextEntry
            while (e != null) {
                out.add(ZipEntryInfo(e.name, e.size, e.compressedSize, e.isDirectory))
                if (out.size > ZipLimits.MAX_ENTRIES + 1) break
                e = zip.nextEntry
            }
        }
        if (out.isEmpty()) throw ArchiveException(
            "No entries found. This may not be a ZIP file, or it is password-protected (password ZIPs are not supported).")
        return out
    }

    /** Extract to a real folder. Returns files written. */
    fun extract(open: () -> InputStream?, destDir: File,
                onProgress: (Int, Int) -> Unit = { _, _ -> },
                isCancelled: () -> Boolean = { false },
                onlyNames: Set<String>? = null): Int {
        val entries = listEntries(open)
        zipBombProblem(entries)?.let { throw ArchiveException(it) }
        destDir.mkdirs()
        val input = open() ?: throw ArchiveException("Could not open this ZIP file.")
        var written = 0; var totalBytes = 0L
        ZipInputStream(input.buffered()).use { zip ->
            var e: ZipEntry? = zip.nextEntry
            var index = 0
            while (e != null) {
                if (isCancelled()) throw ArchiveException("Extract cancelled.")
                if (onlyNames != null && e.name !in onlyNames &&
                    onlyNames.none { e.name.startsWith(it.trimEnd('/') + "/") }) {
                    index++; onProgress(index, entries.size); e = zip.nextEntry; continue
                }
                val target = safeZipTarget(destDir, e.name)
                    ?: throw ArchiveException(
                        "Blocked unsafe entry \"${e.name}\" — it points outside the extract folder (zip-slip protection). Nothing more was extracted.")
                if (e.isDirectory) target.mkdirs() else {
                    target.parentFile?.mkdirs()
                    // Conflict: keep both, never overwrite silently.
                    var outFile = target
                    if (outFile.exists()) {
                        val existing = outFile.parentFile?.list()?.toSet() ?: emptySet()
                        outFile = File(outFile.parentFile, keepBothName(outFile.name, existing))
                    }
                    val tmp = File(outFile.parentFile, ".filespace-extract-${System.nanoTime()}")
                    try {
                        tmp.outputStream().buffered().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                OpPause.awaitWhilePaused(isCancelled)
                                if (isCancelled() || OpPause.cancelRequested)
                                    throw ArchiveException("Extract cancelled.")
                                val n = zip.read(buf); if (n < 0) break
                                totalBytes += n
                                if (totalBytes > ZipLimits.MAX_TOTAL_BYTES)
                                    throw ArchiveException("Extracted size passed the safety limit — stopped (zip bomb protection).")
                                out.write(buf, 0, n)
                            }
                        }
                        if (!tmp.renameTo(outFile)) {
                            tmp.copyTo(outFile, overwrite = false); tmp.delete()
                        }
                        written++
                    } catch (ex: Exception) {
                        tmp.delete()
                        if (ex is ArchiveException) throw ex
                        throw ArchiveException(
                            "Could not extract \"${e.name}\": ${ex.message ?: "read error"}. " +
                            "Password-protected ZIPs are not supported.")
                    }
                }
                index++; onProgress(index, entries.size)
                e = zip.nextEntry
            }
        }
        return written
    }

    /** Compress files/folders (path or content items) into [outFile]
     *  via temp + rename. Returns entries written. */
    fun compress(context: Context, items: List<FsItem>, outFile: File,
                 onProgress: (Int, Int) -> Unit = { _, _ -> },
                 isCancelled: () -> Boolean = { false }): Int {
        outFile.parentFile?.mkdirs()
        val tmp = File(outFile.parentFile, ".filespace-zip-${System.nanoTime()}.tmp")
        var count = 0
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                for (item in items) {
                    if (isCancelled()) throw ArchiveException("Compress cancelled.")
                    count += addItem(context, zip, item, item.name, isCancelled)
                    onProgress(count, items.size)
                }
            }
            if (count == 0) throw ArchiveException("Nothing to compress.")
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = false); tmp.delete()
            }
            return count
        } catch (e: Exception) {
            tmp.delete()
            if (e is ArchiveException) throw e
            throw ArchiveException(e.message ?: "Compress failed.")
        }
    }

    private fun addItem(context: Context, zip: ZipOutputStream, item: FsItem,
                        entryName: String, isCancelled: () -> Boolean): Int {
        if (isCancelled()) throw ArchiveException("Compress cancelled.")
        if (item.isFolder && !item.id.startsWith("content://")) {
            val dir = File(item.id)
            val kids = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: emptyList()
            if (kids.isEmpty()) {
                zip.putNextEntry(ZipEntry("$entryName/")); zip.closeEntry(); return 1
            }
            var n = 0
            for (kid in kids) {
                n += addItem(context, zip,
                    FsItem(kid.absolutePath, kid.name, kid.isDirectory, kid.length()),
                    "$entryName/${kid.name}", isCancelled)
            }
            return n
        }
        OpPause.awaitWhilePaused(isCancelled)
        val input: InputStream = if (item.id.startsWith("content://"))
            context.contentResolver.openInputStream(Uri.parse(item.id))
                ?: throw ArchiveException("Could not read \"${item.name}\".")
        else File(item.id).inputStream()
        zip.putNextEntry(ZipEntry(entryName))
        input.buffered().use { it.copyTo(zip, 64 * 1024) }
        zip.closeEntry()
        return 1
    }
}

enum class ArchiveKind { ZIP, TAR, TAR_GZ, GZ, RAR, SEVEN_ZIP, UNKNOWN }

fun archiveKindOf(name: String): ArchiveKind {
    val n = name.lowercase()
    return when {
        n.endsWith(".zip") -> ArchiveKind.ZIP
        n.endsWith(".tar.gz") || n.endsWith(".tgz") -> ArchiveKind.TAR_GZ
        n.endsWith(".tar") -> ArchiveKind.TAR
        n.endsWith(".gz") -> ArchiveKind.GZ
        n.endsWith(".rar") -> ArchiveKind.RAR
        n.endsWith(".7z") -> ArchiveKind.SEVEN_ZIP
        else -> ArchiveKind.UNKNOWN
    }
}

fun isArchiveItem(item: FsItem): Boolean =
    !item.isFolder && archiveKindOf(item.name) != ArchiveKind.UNKNOWN

/**
 * Historical name kept for App/Browser/Extra callers: true for any
 * archive FileSpace can open in ArchiveScreen (ZIP/TAR/TAR.GZ/GZ
 * browse+extract; RAR/7z land on an honest unsupported message —
 * no fake extraction). Prefer [isArchiveItem] in new code.
 */
fun isZipItem(item: FsItem): Boolean = isArchiveItem(item)

fun archiveKindLabel(kind: ArchiveKind): String = when (kind) {
    ArchiveKind.ZIP -> "ZIP archive"
    ArchiveKind.TAR -> "TAR archive"
    ArchiveKind.TAR_GZ -> "TAR.GZ archive"
    ArchiveKind.GZ -> "GZ file"
    ArchiveKind.RAR -> "RAR archive"
    ArchiveKind.SEVEN_ZIP -> "7z archive"
    ArchiveKind.UNKNOWN -> "Archive"
}

/** List entries for TAR/TAR.GZ (core parser, gzip auto-detected)
 *  or a single-entry view for plain .gz. */
fun listArchiveEntries(kind: ArchiveKind, item: FsItem,
                       open: () -> InputStream?): List<ZipEntryInfo> =
    when (kind) {
        ArchiveKind.ZIP -> ArchiveEngine.listEntries(open)
        ArchiveKind.TAR, ArchiveKind.TAR_GZ -> {
            val input = open() ?: throw ArchiveException("Could not open this archive.")
            val entries = try {
                listTarEntries(input)
            } catch (e: Exception) {
                throw ArchiveException(
                    "Could not read this TAR archive: ${e.message ?: "damaged or not a TAR file"}")
            }
            if (entries.isEmpty()) throw ArchiveException(
                "No entries found in this TAR archive.")
            entries.map { ZipEntryInfo(it.name, it.size, it.size, it.isDirectory) }
        }
        ArchiveKind.GZ -> listOf(ZipEntryInfo(
            item.name.removeSuffix(".gz").removeSuffix(".GZ")
                .ifBlank { "extracted" },
            -1, item.size ?: -1, false))
        else -> throw ArchiveException(unsupportedArchiveMessage(kind))
    }

fun unsupportedArchiveMessage(kind: ArchiveKind): String = when (kind) {
    ArchiveKind.RAR ->
        "RAR archives are not supported yet — FileSpace cannot list or " +
            "extract .rar files. Use Open with another app, or re-pack " +
            "the files as ZIP/TAR."
    ArchiveKind.SEVEN_ZIP ->
        "7z archives are not supported yet — FileSpace cannot list or " +
            "extract .7z files. Use Open with another app, or re-pack " +
            "the files as ZIP/TAR."
    else -> "This archive type is not supported."
}

/** Extract TAR/TAR.GZ via the core parser, or decompress a plain
 *  .gz to one file. Returns files written. Selected-entry extract
 *  is ZIP-only (core TAR extraction is whole-archive). */
fun extractArchive(kind: ArchiveKind, item: FsItem,
                   open: () -> InputStream?, destDir: File,
                   onProgress: (Int, Int) -> Unit = { _, _ -> },
                   isCancelled: () -> Boolean = { false },
                   onlyNames: Set<String>? = null): Int =
    when (kind) {
        ArchiveKind.ZIP -> ArchiveEngine.extract(
            open, destDir, onProgress, isCancelled, onlyNames)
        ArchiveKind.TAR, ArchiveKind.TAR_GZ -> {
            val input = open() ?: throw ArchiveException("Could not open this archive.")
            try {
                extractTar(input, destDir, onProgress) {
                    isCancelled() || OpPause.cancelRequested
                }.written
            } catch (e: ArchiveException) {
                throw e
            } catch (e: Exception) {
                throw ArchiveException(e.message ?: "Extract failed.")
            }
        }
        ArchiveKind.GZ -> extractGzip(item, open, destDir, isCancelled)
        else -> throw ArchiveException(unsupportedArchiveMessage(kind))
    }

private fun extractGzip(item: FsItem, open: () -> InputStream?, destDir: File,
                        isCancelled: () -> Boolean): Int {
    destDir.mkdirs()
    val outName = item.name.removeSuffix(".gz").removeSuffix(".GZ")
        .ifBlank { "extracted" }
    var outFile = File(destDir, outName)
    if (outFile.exists()) {
        val existing = destDir.list()?.toSet() ?: emptySet()
        outFile = File(destDir, keepBothName(outName, existing))
    }
    val input = open() ?: throw ArchiveException("Could not open this GZ file.")
    val tmp = File(destDir, ".filespace-extract-${System.nanoTime()}")
    var total = 0L
    try {
        java.util.zip.GZIPInputStream(input.buffered()).use { gz ->
            tmp.outputStream().buffered().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    OpPause.awaitWhilePaused(isCancelled)
                    if (isCancelled() || OpPause.cancelRequested)
                        throw ArchiveException("Extract cancelled.")
                    val n = gz.read(buf); if (n < 0) break
                    total += n
                    if (total > ZipLimits.MAX_TOTAL_BYTES) throw ArchiveException(
                        "Extracted size passed the safety limit — stopped (archive bomb protection).")
                    out.write(buf, 0, n)
                }
            }
        }
        if (!tmp.renameTo(outFile)) { tmp.copyTo(outFile, overwrite = false); tmp.delete() }
        return 1
    } catch (e: Exception) {
        tmp.delete()
        if (e is ArchiveException) throw e
        throw ArchiveException("Could not decompress this GZ file: ${e.message ?: "damaged"}")
    }
}

/** Archive viewer: entries + Extract here / Extract to folder. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(state: AppState, item: FsItem) {
    val context = LocalContext.current
    var entries by remember(item.id) { mutableStateOf<List<ZipEntryInfo>?>(null) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var cancelled by remember { mutableStateOf(false) }
    var showFolderDialog by remember { mutableStateOf(false) }
    val sel = rememberSelectionState()
    val kind = archiveKindOf(item.name)
    val unsupported = kind == ArchiveKind.RAR || kind == ArchiveKind.SEVEN_ZIP

    fun openStream(): InputStream? = if (item.id.startsWith("content://"))
        context.contentResolver.openInputStream(Uri.parse(item.id))
    else runCatching { File(item.id).inputStream() }.getOrNull()

    LaunchedEffect(item.id) {
        if (unsupported) {
            error = unsupportedArchiveMessage(kind)
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            runCatching { listArchiveEntries(kind, item) { openStream() } }
                .onSuccess { entries = it }
                .onFailure { error = it.message ?: "Could not read this archive." }
        }
    }

    fun archiveBaseName(): String {
        var base = item.name
        for (suffix in listOf(".tar.gz", ".tgz", ".tar", ".zip", ".gz",
                ".TAR.GZ", ".TGZ", ".TAR", ".ZIP", ".GZ")) {
            if (base.endsWith(suffix)) { base = base.removeSuffix(suffix); break }
        }
        return base.ifBlank { "Extracted" }
    }

    fun defaultDest(): File {
        val base = archiveBaseName()
        return if (!item.id.startsWith("content://"))
            File(File(item.id).parentFile, base)
        else File(Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS), base)
    }

    fun runExtract(dest: File, only: Set<String>? = null) {
        busy = true; cancelled = false; progress = "Extracting…"
        state.scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    extractArchive(kind, item, { openStream() }, dest,
                        onProgress = { done, total ->
                            progress = if (total > 0)
                                "Extracting $done of $total…"
                            else "Extracting $done…" },
                        isCancelled = { cancelled }, onlyNames = only)
                }
            }
            busy = false
            result.onSuccess { n ->
                state.resumeTick++
                state.snackbar("Extracted $n file(s) to ${dest.name}")
            }.onFailure { state.snackbar(it.message ?: "Extract failed") }
        }
    }

    val treePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // Extract to a temp real folder, then copy into picked tree
            // is heavy; instead extract under Download/<zip> and tell
            // the user — honest, no fake SAF write. (SAF direct write
            // per entry is a later step.)
            val dest = defaultDest()
            state.snackbar("Extracting to Download/${dest.name} (picked-folder write coming later)")
            runExtract(dest)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PushedTopBar(item.name, subtitle = entries?.let {
            "${it.size} entries · ${formatSize(it.sumOf { e -> e.size.coerceAtLeast(0) })}"
        } ?: archiveKindLabel(kind), onBack = state.goBack)
        when {
            error != null -> EmptyState(
                if (unsupported) "Not supported yet" else "Cannot open archive",
                error!!)
            entries == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> {
                val list = entries!!
                if (kind == ArchiveKind.ZIP) zipBombProblem(list)?.let { problem ->
                    Text(problem, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                SelectionHeader(sel,
                    list.filter { sel.isSelected(it.name) }
                        .map { FsItem(it.name, it.name, it.isDir, it.size) },
                    list.map { it.name })
                LazyColumn(Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(list, key = { it.name }) { e ->
                        Row(Modifier.then(if (itemAnimationEnabled(list.size, !LocalReduceMotion.current)) Modifier.animateItem() else Modifier).fillMaxWidth()
                            .combinedClickable(
                                onClick = { if (sel.active) sel.toggle(e.name) },
                                onLongClick = {
                                    sel.longPress(e.name, list.map { it.name }) })
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (sel.active) Checkbox(
                                checked = sel.isSelected(e.name),
                                onCheckedChange = { sel.toggle(e.name) },
                                modifier = Modifier.size(48.dp))
                            Icon(if (e.isDir) FsIcons.Folder else FsIcons.Doc,
                                contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(safeDisplayName(e.name), fontSize = 14.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                            Text(if (e.isDir || e.size < 0) "" else formatSize(e.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (busy) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(progress, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { cancelled = true }) { Text("Cancel") }
            }
        }
        // Front actions, thumb reachable. Hidden for RAR/7z —
        // honest unsupported, no fake extract button.
        if (!unsupported) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                if (sel.active && kind != ArchiveKind.ZIP) {
                    state.snackbar(
                        "Selected-entry extract is ZIP-only — extracting the whole archive")
                }
                runExtract(defaultDest(),
                    if (sel.active) sel.ids else null)
            }, enabled = !busy && entries != null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(FsIcons.ArchiveBox, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (sel.active) "Extract ${sel.ids.size} selected" else "Extract here")
            }
            OutlinedButton(onClick = { showFolderDialog = true },
                enabled = !busy && entries != null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(FsIcons.FolderOpen, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Extract to folder")
            }
        }
    }

    if (showFolderDialog) {
        var folderName by remember { mutableStateOf(archiveBaseName()) }
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            title = { Text("Extract to folder") },
            text = {
                Column {
                    Text("New folder in Download:", fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = folderName,
                        onValueChange = { folderName = it },
                        label = { Text("Folder name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        showFolderDialog = false
                        runCatching { treePicker.launch(null) }
                    }) { Text("Pick a folder instead…") }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showFolderDialog = false
                    val dest = File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS),
                        folderName.trim().ifBlank { "Extracted" })
                    runExtract(dest)
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Extract") }
            },
            dismissButton = {
                TextButton(onClick = { showFolderDialog = false }) { Text("Cancel") }
            })
    }
}

/** Compress dialog shared by selection / item / folder menus. */
@Composable
fun CompressDialog(state: AppState, items: List<FsItem>, destDir: File?,
                   onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val defaultName = (if (items.size == 1)
        items[0].name.substringBeforeLast('.') else "Archive") + ".zip"
    var name by remember { mutableStateOf(defaultName) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    val dir = destDir ?: Environment.getExternalStoragePublicDirectory(
        Environment.DIRECTORY_DOWNLOADS)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Compress to ZIP") },
        text = {
            Column {
                Text("${items.size} item(s) → ${dir.name}/", fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = name, onValueChange = {
                    name = it; nameError = null },
                    label = { Text("ZIP name") }, singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth())
                if (busy) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(progress, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (busy) { cancelled = true; return@Button }
                var zipName = name.trim()
                if (!zipName.lowercase().endsWith(".zip")) zipName += ".zip"
                val err = validateName(zipName, emptySet())
                if (err != null) { nameError = err; return@Button }
                val outFile = File(dir, zipName)
                if (outFile.exists()) {
                    nameError = "\"$zipName\" already exists here — pick another name."
                    return@Button
                }
                busy = true; cancelled = false; progress = "Compressing…"
                state.scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            ArchiveEngine.compress(context, items, outFile,
                                onProgress = { done, _ ->
                                    progress = "Compressing… $done entries" },
                                isCancelled = { cancelled })
                        }
                    }
                    busy = false
                    result.onSuccess {
                        state.resumeTick++
                        state.snackbar("Created $zipName")
                        onDone(); onDismiss()
                    }.onFailure { nameError = it.message ?: "Compress failed" }
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (busy) "Cancel" else "Compress")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Close") }
        })
}
