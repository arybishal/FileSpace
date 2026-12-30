package com.arybishal.filespace

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * FileSpace v0.4.0 part A — pure/core feature logic.
 *
 * Everything here is UI-free and unit-testable on the JVM except
 * [VaultKeystore] (AndroidKeyStore). Screens integrate by calling these
 * functions; no Android UI, Activity or Context types leak into the
 * signatures (streams/files/keys only).
 */

// ---------------------------------------------------------------------
// Batch rename
// ---------------------------------------------------------------------

/** One row of a batch-rename preview. [problem] != null blocks applying. */
data class BatchRenameEntry(
    val oldName: String,
    val newName: String,
    val problem: String? = null,
) {
    val changed: Boolean get() = oldName != newName
}

/** A whole batch-rename preview; apply only when [canApply]. */
data class BatchRenamePlan(val entries: List<BatchRenameEntry>) {
    val canApply: Boolean get() = entries.isNotEmpty() && entries.none { it.problem != null }
    val problems: List<BatchRenameEntry> get() = entries.filter { it.problem != null }
    /** (oldName, newName) pairs that actually change, in preview order. */
    val renames: List<Pair<String, String>>
        get() = entries.filter { it.changed }.map { it.oldName to it.newName }
}

/**
 * Plan a batch rename. Pattern placeholders:
 *  - `{n}`    sequence number, from [start], zero-padded to [pad] digits
 *  - `{name}` original base name without extension
 *  - `{ext}`  original extension without the dot ("" when none; a dot
 *             directly before an empty `{ext}` is dropped)
 *  - `{date}` `yyyyMMdd` of [dateMillis] (per-item modified time for
 *             [planBatchRenameItems] when known)
 *
 * When [preserveExtension] is true the original extension is appended
 * unless the pattern already produced it (e.g. via `{ext}`), so
 * `photo-{n}` on `a.jpg` yields `photo-1.jpg`, never `photo-1.jpg.jpg`.
 *
 * Problems are reported per entry, never thrown: invalid names (via
 * [validateName]: FAT rules, reserved names, 255-byte limit), unknown
 * placeholders, duplicates inside the plan (case-insensitive, FAT-style)
 * and collisions with [existingNames] — pass the names in the folder
 * that are NOT part of this batch. A name that stays identical to its
 * own old name is not a collision.
 */
fun planBatchRename(
    names: List<String>,
    pattern: String,
    start: Int = 1,
    pad: Int = 0,
    preserveExtension: Boolean = true,
    dateMillis: Long = System.currentTimeMillis(),
    existingNames: Set<String> = emptySet(),
): BatchRenamePlan = buildBatchRenamePlan(
    names.map { it to dateMillis }, pattern, start, pad, preserveExtension, existingNames,
)

/** [planBatchRename] for items; `{date}` uses each item's modified time. */
fun planBatchRenameItems(
    items: List<FsItem>,
    pattern: String,
    start: Int = 1,
    pad: Int = 0,
    preserveExtension: Boolean = true,
    existingNames: Set<String> = emptySet(),
): BatchRenamePlan = buildBatchRenamePlan(
    items.map { it.name to (it.modifiedAt ?: System.currentTimeMillis()) },
    pattern, start, pad, preserveExtension, existingNames,
)

private fun buildBatchRenamePlan(
    inputs: List<Pair<String, Long>>,
    pattern: String,
    start: Int,
    pad: Int,
    preserveExtension: Boolean,
    existingNames: Set<String>,
): BatchRenamePlan {
    val unknown = Regex("\\{[^}]*\\}").findAll(pattern)
        .map { it.value }.filter { it !in setOf("{n}", "{name}", "{ext}", "{date}") }
        .distinct().toList()
    val raw = inputs.mapIndexed { index, (oldName, dateMillis) ->
        val dot = oldName.lastIndexOf('.')
        val base = if (dot > 0) oldName.substring(0, dot) else oldName
        val ext = if (dot > 0) oldName.substring(dot + 1) else ""
        val number = (start + index).toString().padStart(pad.coerceIn(0, 18), '0')
        val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(dateMillis))
        var newName = pattern
            .replace("{n}", number)
            .replace("{name}", base)
            .replace("{date}", date)
        newName = if (ext.isEmpty()) newName.replace(".{ext}", "").replace("{ext}", "")
                  else newName.replace("{ext}", ext)
        if (preserveExtension && ext.isNotEmpty() &&
            !newName.lowercase(Locale.ROOT).endsWith("." + ext.lowercase(Locale.ROOT))
        ) {
            newName = "$newName.$ext"
        }
        oldName to newName
    }
    val duplicateKeys = raw.groupingBy { it.second.lowercase(Locale.ROOT) }
        .eachCount().filterValues { it > 1 }.keys
    val entries = raw.map { (oldName, newName) ->
        val problem = when {
            unknown.isNotEmpty() ->
                "Unknown placeholder ${unknown.joinToString(", ")} — use {n}, {name}, {ext} or {date}"
            newName != newName.trim() -> "Name cannot start or end with a space"
            else -> validateName(newName, emptySet())
                ?: if (newName.lowercase(Locale.ROOT) in duplicateKeys)
                    "Two items would get this same name" else null
                ?: if (!newName.equals(oldName, ignoreCase = true) &&
                    existingNames.any { it.equals(newName, ignoreCase = true) })
                    "An item with this name already exists here" else null
        }
        BatchRenameEntry(oldName, newName, problem)
    }
    return BatchRenamePlan(entries)
}

// ---------------------------------------------------------------------
// Timeline grouping
// ---------------------------------------------------------------------

/** Items sharing one calendar day. [dayStartMillis] = local midnight. */
data class TimelineGroup(
    val label: String,
    val dayStartMillis: Long,
    val items: List<FsItem>,
)

/**
 * Group items by calendar day, newest day first, newest item first
 * inside a day. Labels: "Today", "Yesterday", else `d MMM yyyy`.
 * Day = [FsItem.modifiedAt] falling back to [FsItem.addedAt]; items
 * with no usable date land in a final "Unknown date" group
 * ([TimelineGroup.dayStartMillis] = 0).
 */
fun groupByDay(
    items: List<FsItem>,
    nowMillis: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
): List<TimelineGroup> {
    fun dayStart(millis: Long): Long {
        val cal = Calendar.getInstance(timeZone)
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
    val today = dayStart(nowMillis)
    val yesterday = dayStart(today - 12L * 60 * 60 * 1000) // DST-safe step back
    val dated = items.map { it to (it.modifiedAt ?: it.addedAt ?: 0L) }
    val (known, unknown) = dated.partition { it.second > 0 }
    val groups = known.groupBy { dayStart(it.second) }
        .entries.sortedByDescending { it.key }
        .map { (day, pairs) ->
            val label = when (day) {
                today -> "Today"
                yesterday -> "Yesterday"
                else -> SimpleDateFormat("d MMM yyyy", Locale.US)
                    .apply { this.timeZone = timeZone }.format(Date(day))
            }
            TimelineGroup(label, day,
                pairs.sortedByDescending { it.second }.map { it.first })
        }
    return if (unknown.isEmpty()) groups
           else groups + TimelineGroup("Unknown date", 0L, unknown.map { it.first })
}

// ---------------------------------------------------------------------
// Archive path safety (zip-slip style, shared by TAR/ZIP callers)
// ---------------------------------------------------------------------

/**
 * Pure string check: is [entryName] a relative archive path that cannot
 * escape its extract folder? Rejects blank, absolute (`/x`, `\x`,
 * `C:\x`), NUL and any `..` segment (either separator). `.` segments
 * and nested `a/b/c.txt` are fine.
 */
fun isSafeArchivePath(entryName: String): Boolean {
    if (entryName.isBlank() || entryName.contains('\u0000')) return false
    if (entryName.startsWith("/") || entryName.startsWith("\\")) return false
    if (Regex("^[A-Za-z]:").containsMatchIn(entryName)) return false
    val segments = entryName.replace('\\', '/').split('/')
    if (segments.any { it == ".." }) return false
    return segments.any { it.isNotEmpty() && it != "." }
}

/**
 * Canonical containment: the [File] [entryName] would extract to inside
 * [destDir], or null when it would escape (zip-slip). Defence in depth
 * on top of [isSafeArchivePath] — also catches symlinked parents.
 */
fun safeArchiveTarget(destDir: File, entryName: String): File? {
    if (!isSafeArchivePath(entryName)) return null
    val dest = destDir.canonicalFile
    val target = File(dest, entryName.replace('\\', '/')).canonicalFile
    return if (target.path == dest.path ||
        target.path.startsWith(dest.path + File.separator)) target else null
}

// ---------------------------------------------------------------------
// TAR (ustar) + gzip
// ---------------------------------------------------------------------

object TarLimits {
    const val MAX_ENTRIES = 10_000
    const val MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024 // 2 GB extracted
}

data class TarEntryInfo(
    val name: String,
    val size: Long,
    val modifiedAtMillis: Long,
    val isDirectory: Boolean,
    /** Raw ustar typeflag: '0'/'\u0000' file, '5' dir, '2' symlink, … */
    val typeFlag: Char,
) {
    val isRegularFile: Boolean get() = typeFlag == '0' || typeFlag == '\u0000' || typeFlag == '7'
}

data class TarExtractResult(val written: Int, val skipped: Int)

/** True when [firstBytes] starts with the gzip magic 1F 8B. */
fun isGzipMagic(firstBytes: ByteArray): Boolean =
    firstBytes.size >= 2 &&
        firstBytes[0] == 0x1F.toByte() && firstBytes[1] == 0x8B.toByte()

/**
 * Wrap [input] so gzip-compressed data (`.tar.gz` / `.tgz`) is
 * transparently decompressed; plain TAR passes through untouched.
 * Caller owns and closes the returned stream.
 */
fun openMaybeGzip(input: InputStream): InputStream {
    val pushback = PushbackInputStream(input.buffered(), 2)
    val magic = ByteArray(2)
    val read = pushback.read(magic)
    if (read > 0) pushback.unread(magic, 0, read)
    return if (read == 2 && isGzipMagic(magic)) GZIPInputStream(pushback) else pushback
}

/**
 * List TAR entries (ustar + GNU longname `L` + pax `path=` headers).
 * Gzip input is auto-detected. Throws [IOException] on a truncated or
 * non-TAR stream (header checksum verified) and past [TarLimits].
 */
fun listTarEntries(input: InputStream): List<TarEntryInfo> {
    val out = mutableListOf<TarEntryInfo>()
    openMaybeGzip(input).use { tar ->
        forEachTarEntry(tar) { entry, _ -> out.add(entry) }
    }
    return out
}

/**
 * Extract a TAR (or .tar.gz) stream into [destDir]. Regular files and
 * directories only — symlinks/hardlinks/devices are skipped, never
 * created. Unsafe paths abort with [IOException] (zip-slip guard);
 * existing files are kept-both, never overwritten. Writes go through a
 * temp file renamed into place, so a cancelled/failed entry never
 * leaves a half file under its real name.
 */
fun extractTar(
    input: InputStream,
    destDir: File,
    onProgress: (Int, Int) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
): TarExtractResult {
    destDir.mkdirs()
    var written = 0; var skipped = 0; var index = 0; var totalBytes = 0L
    openMaybeGzip(input).use { tar ->
        forEachTarEntry(tar) { entry, data ->
            index++; onProgress(index, -1) // total unknown while streaming
            if (isCancelled()) throw IOException("Extract cancelled.")
            val target = safeArchiveTarget(destDir, entry.name)
                ?: throw IOException(
                    "Blocked unsafe entry \"${entry.name}\" — it points outside " +
                    "the extract folder (zip-slip protection). Nothing more was extracted.")
            when {
                entry.isDirectory -> target.mkdirs()
                entry.isRegularFile -> {
                    target.parentFile?.mkdirs()
                    var outFile = target
                    if (outFile.exists()) {
                        val existing = outFile.parentFile?.list()?.toSet() ?: emptySet()
                        outFile = File(outFile.parentFile, keepBothName(outFile.name, existing))
                    }
                    totalBytes += entry.size.coerceAtLeast(0)
                    if (totalBytes > TarLimits.MAX_TOTAL_BYTES) throw IOException(
                        "Extracted size passed the safety limit — stopped (archive bomb protection).")
                    val tmp = File(outFile.parentFile, ".filespace-extract-${System.nanoTime()}")
                    try {
                        val copied = tmp.outputStream().buffered().use { out ->
                            data.copyTo(out)
                        }
                        if (copied != entry.size) throw IOException(
                            "Truncated TAR archive (\"${entry.name}\").")
                        if (!tmp.renameTo(outFile)) {
                            tmp.copyTo(outFile, overwrite = false); tmp.delete()
                        }
                        written++
                    } catch (ex: Exception) {
                        tmp.delete()
                        throw if (ex is IOException) ex
                              else IOException("Could not extract \"${entry.name}\": ${ex.message}")
                    }
                }
                else -> skipped++ // links/devices/fifos: never materialised
            }
        }
    }
    return TarExtractResult(written, skipped)
}

/**
 * Streaming TAR walk. [action] receives each entry and a stream of
 * exactly its data bytes; unread data is skipped before the next entry.
 * GNU longname (`L`) and pax extended headers (`x`, `path=` key) set
 * the next entry's name and are not reported themselves.
 */
private fun forEachTarEntry(
    tar: InputStream,
    action: (TarEntryInfo, InputStream) -> Unit,
) {
    val header = ByteArray(512)
    var pendingName: String? = null
    var count = 0
    while (true) {
        val got = readFully(tar, header)
        if (got == 0) return // clean EOF without zero blocks
        if (got < 512) throw IOException("Truncated TAR archive.")
        if (header.all { it == 0.toByte() }) return // end-of-archive blocks
        verifyTarChecksum(header)
        val name = pendingName ?: tarString(header, 345, 155).let { prefix ->
            val leaf = tarString(header, 0, 100)
            if (prefix.isEmpty()) leaf else "$prefix/$leaf"
        }
        pendingName = null
        val size = tarNumber(header, 124, 12)
        val mtimeSec = tarNumber(header, 136, 12)
        val typeFlag = header[156].toInt().toChar()
        val data = BoundedInputStream(tar, size)
        when (typeFlag) {
            'L' -> pendingName = data.readBytes().toString(Charsets.UTF_8)
                .trimEnd('\u0000').trim() // GNU longname for next entry
            'x', 'g' -> { // pax extended / global header
                val text = data.readBytes().toString(Charsets.UTF_8)
                if (typeFlag == 'x') pendingName = parsePaxPath(text)
            }
            'K' -> data.skipFully() // GNU long link target: links are skipped anyway
            else -> {
                count++
                if (count > TarLimits.MAX_ENTRIES) throw IOException(
                    "This TAR has more than ${TarLimits.MAX_ENTRIES} entries. " +
                    "Extracting it is blocked for safety.")
                val isDir = typeFlag == '5' || name.endsWith("/")
                action(
                    TarEntryInfo(name, size, mtimeSec * 1000, isDir, typeFlag),
                    data,
                )
            }
        }
        data.skipFully()
        skipFully(tar, (512 - (size % 512)) % 512) // data padding to 512
    }
}

private fun parsePaxPath(text: String): String? {
    // Records: "<len> <key>=<value>\n"
    var i = 0
    while (i < text.length) {
        val space = text.indexOf(' ', i); if (space < 0) return null
        val len = text.substring(i, space).toIntOrNull() ?: return null
        if (len <= 0 || i + len > text.length) return null
        val record = text.substring(space + 1, i + len).trimEnd('\n')
        if (record.startsWith("path=")) return record.removePrefix("path=")
        i += len
    }
    return null
}

private fun tarString(header: ByteArray, offset: Int, length: Int): String {
    val end = (offset until offset + length).firstOrNull { header[it] == 0.toByte() }
        ?: (offset + length)
    return String(header, offset, end - offset, Charsets.UTF_8).trim()
}

/** Octal field, or GNU base-256 binary when the high bit is set. */
private fun tarNumber(header: ByteArray, offset: Int, length: Int): Long {
    if (header[offset].toInt() and 0x80 != 0) {
        var value = (header[offset].toInt() and 0x7F).toLong()
        for (i in offset + 1 until offset + length) {
            value = (value shl 8) or (header[i].toInt() and 0xFF).toLong()
        }
        return value
    }
    val text = String(header, offset, length, Charsets.US_ASCII)
        .trim('\u0000', ' ')
    if (text.isEmpty()) return 0
    return text.toLongOrNull(8)
        ?: throw IOException("Not a valid TAR file (bad numeric header field).")
}

private fun verifyTarChecksum(header: ByteArray) {
    val stored = runCatching { tarNumber(header, 148, 8) }.getOrNull() ?: return
    var unsigned = 0L; var signed = 0L
    header.forEachIndexed { i, b ->
        val v = if (i in 148 until 156) ' '.code else b.toInt() and 0xFF
        unsigned += v
        signed += if (i in 148 until 156) ' '.code else b.toInt()
    }
    if (stored != unsigned && stored != signed) {
        throw IOException("Not a valid TAR file (header checksum mismatch).")
    }
}

private fun readFully(input: InputStream, buf: ByteArray): Int {
    var total = 0
    while (total < buf.size) {
        val n = input.read(buf, total, buf.size - total)
        if (n < 0) break
        total += n
    }
    return total
}

private fun skipFully(input: InputStream, bytes: Long) {
    var left = bytes
    val buf = ByteArray(8192)
    while (left > 0) {
        val skipped = input.skip(left)
        if (skipped > 0) { left -= skipped; continue }
        val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
        if (n < 0) throw IOException("Truncated TAR archive.")
        left -= n
    }
}

/** InputStream view limited to [limit] bytes of the underlying stream. */
private class BoundedInputStream(
    private val source: InputStream,
    private var remaining: Long,
) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0) return -1
        val b = source.read()
        if (b >= 0) remaining--
        return b
    }
    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val n = source.read(buf, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) remaining -= n
        return n
    }
    fun skipFully() {
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val n = read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw IOException("Truncated TAR archive.")
        }
    }
}

// ---------------------------------------------------------------------
// SRT subtitles
// ---------------------------------------------------------------------

data class SrtCue(
    val index: Int?,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/** Parsed SRT subtitles with time lookup for the video player. */
class SrtSubtitles(val cues: List<SrtCue>) {
    /** Cue text active at [positionMs] (start inclusive, end exclusive). */
    fun textAt(positionMs: Long): String? =
        cues.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }?.text

    companion object {
        fun parse(content: String): SrtSubtitles = SrtSubtitles(parseSrt(content))
        fun parse(input: InputStream): SrtSubtitles =
            parse(input.readBytes().toString(Charsets.UTF_8))
    }
}

/**
 * Parse SRT text: optional numeric index, `HH:MM:SS,mmm --> HH:MM:SS,mmm`
 * (`.` millis and `MM:SS` also accepted), text lines until a blank line.
 * BOM/CRLF tolerated; simple HTML tags and `{\...}` overrides stripped.
 * Malformed blocks are skipped; cues come back sorted by start time.
 */
fun parseSrt(content: String): List<SrtCue> {
    val timeRe = Regex(
        """(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
    fun toMs(h: String?, m: String, s: String, ms: String): Long =
        ((h?.toLongOrNull() ?: 0) * 3600 + m.toLong() * 60 + s.toLong()) * 1000 +
            ms.padEnd(3, '0').toLong()
    val cues = mutableListOf<SrtCue>()
    val blocks = content.removePrefix("\uFEFF")
        .replace("\r\n", "\n").replace('\r', '\n')
        .split(Regex("\n\\s*\n"))
    for (block in blocks) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) continue
        val timeLine = lines.indexOfFirst { timeRe.containsMatchIn(it) }
        if (timeLine < 0) continue
        val match = timeRe.find(lines[timeLine]) ?: continue
        val g = match.groupValues
        val text = lines.drop(timeLine + 1).joinToString("\n")
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\{\\\\[^}]*\\}"), "")
            .trim()
        if (text.isEmpty()) continue
        cues.add(SrtCue(
            index = lines.getOrNull(timeLine - 1)?.toIntOrNull(),
            startMs = toMs(g[1].ifEmpty { null }, g[2], g[3], g[4]),
            endMs = toMs(g[5].ifEmpty { null }, g[6], g[7], g[8]),
            text = text,
        ))
    }
    return cues.sortedBy { it.startMs }
}

// ---------------------------------------------------------------------
// FAT32 file-size limit
// ---------------------------------------------------------------------

/** Largest single file on FAT32: 4 GiB − 1 byte. */
const val FAT32_MAX_FILE_BYTES: Long = 4L * 1024 * 1024 * 1024 - 1

/**
 * Why copying a [sizeBytes] file to a volume of type [fsType] would
 * fail, or null when it fits / the filesystem is not FAT32-family
 * (`fat32`, `vfat`, `msdos`, `fat` — exFAT/NTFS/ext4 have no 4 GiB cap).
 */
fun fat32Problem(sizeBytes: Long, fsType: String?): String? {
    val fs = fsType?.trim()?.lowercase(Locale.ROOT) ?: return null
    if (fs !in setOf("fat32", "vfat", "msdos", "fat")) return null
    if (sizeBytes <= FAT32_MAX_FILE_BYTES) return null
    return "This file is ${formatSize(sizeBytes)}, but FAT32 storage cannot hold " +
        "a single file larger than 4 GB. Use exFAT/NTFS storage or split the file."
}

// ---------------------------------------------------------------------
// Nepali / English strings
// ---------------------------------------------------------------------

/**
 * UI strings, English + Nepali. [t] takes the language setting
 * (`"EN"`/`"NE"`, case-insensitive; anything else = English) and a key
 * — the English label itself, e.g. `L10n.t(lang, "Select all")`
 * (`select_all`/`select-all` spellings also resolve). Unknown keys
 * return the key unchanged; missing Nepali falls back to English.
 */
object L10n {
    private val strings: Map<String, Pair<String, String>> = mapOf(
        // key (lowercase English) to (English, Nepali)
        "recent" to ("Recent" to "भर्खरै"),
        "browse" to ("Browse" to "ब्राउज गर्नुहोस्"),
        "gallery" to ("Gallery" to "ग्यालरी"),
        "search" to ("Search" to "खोज्नुहोस्"),
        "settings" to ("Settings" to "सेटिङहरू"),
        "delete" to ("Delete" to "मेटाउनुहोस्"),
        "share" to ("Share" to "सेयर गर्नुहोस्"),
        "edit" to ("Edit" to "सम्पादन गर्नुहोस्"),
        "favorite" to ("Favorite" to "मनपर्ने"),
        "favorites" to ("Favorites" to "मनपर्नेहरू"),
        "select all" to ("Select all" to "सबै छान्नुहोस्"),
        "copy" to ("Copy" to "प्रतिलिपि गर्नुहोस्"),
        "move" to ("Move" to "सार्नुहोस्"),
        "rename" to ("Rename" to "नाम परिवर्तन गर्नुहोस्"),
        "batch rename" to ("Batch rename" to "समूहमा नाम परिवर्तन"),
        "recycle bin" to ("Recycle Bin" to "रिसाइकल बिन"),
        "storage" to ("Storage" to "भण्डारण"),
        "clean up" to ("Clean up" to "सफा गर्नुहोस्"),
        "cloud" to ("Cloud" to "क्लाउड"),
        "vault" to ("Vault" to "सुरक्षित भल्ट"),
        "app lock" to ("App lock" to "एप लक"),
        "language" to ("Language" to "भाषा"),
        "english" to ("English" to "English"),
        "nepali" to ("Nepali" to "नेपाली"),
        "home" to ("Home" to "गृहपृष्ठ"),
        "files" to ("Files" to "फाइलहरू"),
        "folders" to ("Folders" to "फोल्डरहरू"),
        "downloads" to ("Downloads" to "डाउनलोडहरू"),
        "images" to ("Images" to "तस्बिरहरू"),
        "videos" to ("Videos" to "भिडियोहरू"),
        "audio" to ("Audio" to "अडियो"),
        "documents" to ("Documents" to "कागजातहरू"),
        "cancel" to ("Cancel" to "रद्द गर्नुहोस्"),
        "ok" to ("OK" to "ठीक छ"),
        "save" to ("Save" to "बचत गर्नुहोस्"),
        "back" to ("Back" to "पछाडि"),
        "more" to ("More" to "थप"),
        "info" to ("Info" to "जानकारी"),
        "compress" to ("Compress" to "सङ्कुचन गर्नुहोस्"),
        "extract" to ("Extract" to "निकाल्नुहोस्"),
        "paste" to ("Paste" to "टाँस्नुहोस्"),
        "cut" to ("Cut" to "काट्नुहोस्"),
        "sort" to ("Sort" to "क्रम मिलाउनुहोस्"),
        "view" to ("View" to "दृश्य"),
        "hidden files" to ("Hidden files" to "लुकेका फाइलहरू"),
        "empty bin" to ("Empty bin" to "बिन खाली गर्नुहोस्"),
        "restore" to ("Restore" to "पुनर्स्थापना गर्नुहोस्"),
        "pin" to ("PIN" to "पिन"),
        "enter pin" to ("Enter PIN" to "पिन हाल्नुहोस्"),
        "dual pane" to ("Dual pane" to "दुई प्यानल"),
        "invert selection" to ("Invert selection" to "छनोट उल्टाउनुहोस्"),
        "timeline" to ("Timeline" to "समयरेखा"),
        "subtitles" to ("Subtitles" to "उपशीर्षक"),
        "resume" to ("Resume" to "फेरि सुरु गर्नुहोस्"),
        "today" to ("Today" to "आज"),
        "yesterday" to ("Yesterday" to "हिजो"),
        "selected" to ("Selected" to "छानिएको"),
        "internal storage" to ("Internal storage" to "आन्तरिक भण्डारण"),
        "categories" to ("Categories" to "वर्गहरू"),
        "large files" to ("Large files" to "ठूला फाइलहरू"),
        "duplicates" to ("Duplicates" to "दोहोरिएका फाइलहरू"),
    )

    /** All known keys, as English labels. */
    val keys: Set<String> get() = strings.values.map { it.first }.toSet()

    fun isNepali(lang: String?): Boolean =
        lang?.trim()?.lowercase(Locale.ROOT) in setOf("ne", "nepali", "नेपाली")

    fun t(lang: String?, key: String): String {
        val normalized = key.trim().lowercase(Locale.ROOT)
            .replace('_', ' ').replace('-', ' ')
        val entry = strings[normalized] ?: return key
        return if (isNepali(lang)) entry.second else entry.first
    }
}

// ---------------------------------------------------------------------
// App-lock PIN hashing (PBKDF2, pure java.security)
// ---------------------------------------------------------------------

/**
 * PIN storage hash: PBKDF2WithHmacSHA256, 16-byte random salt, 32-byte
 * derived key. Encoded form (safe to keep in SharedPreferences):
 * `pbkdf2-sha256$<iterations>$<base64 salt>$<base64 hash>`.
 * The raw PIN is never stored. Verification is constant-time.
 */
object PinHash {
    const val DEFAULT_ITERATIONS = 120_000
    private const val PREFIX = "pbkdf2-sha256"
    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256

    fun encode(pin: String, iterations: Int = DEFAULT_ITERATIONS): String {
        require(pin.isNotEmpty()) { "PIN cannot be empty" }
        require(iterations > 0) { "iterations must be positive" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt, iterations)
        val enc = Base64.getEncoder()
        return "$PREFIX\$$iterations\$${enc.encodeToString(salt)}\$${enc.encodeToString(hash)}"
    }

    /** True only when [pin] matches [encoded]; malformed input = false. */
    fun verify(pin: String, encoded: String?): Boolean {
        if (pin.isEmpty() || encoded.isNullOrBlank()) return false
        val parts = encoded.split('$')
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { dec.decode(parts[3]) }.getOrNull() ?: return false
        if (salt.isEmpty() || expected.isEmpty()) return false
        val actual = derive(pin, salt, iterations)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

// ---------------------------------------------------------------------
// Vault crypto (AES-GCM streams) + AndroidKeyStore key
// ---------------------------------------------------------------------

/**
 * Vault file format: `"FSV1"` magic + 1-byte IV length + IV (12 bytes)
 * + AES-GCM ciphertext (128-bit tag appended by the cipher).
 * Encryption lets the cipher generate the IV (required for
 * AndroidKeyStore keys with randomised encryption) and stores it in
 * the header. Decrypting with the wrong key or tampered data throws
 * [javax.crypto.AEADBadTagException] — never partial plaintext success.
 */
object VaultCrypto {
    private val MAGIC = "FSV1".toByteArray(Charsets.US_ASCII)
    private const val TAG_BITS = 128
    private const val BUFFER = 64 * 1024

    /** Fresh random AES-256 key (tests / non-Keystore use). */
    fun generateKey(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()

    fun encrypt(input: InputStream, output: OutputStream, key: SecretKey) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key) // cipher picks the IV
        val iv = cipher.iv ?: throw IOException("Cipher did not provide an IV")
        output.write(MAGIC)
        output.write(iv.size)
        output.write(iv)
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            cipher.update(buf, 0, n)?.let { output.write(it) }
        }
        output.write(cipher.doFinal())
        output.flush()
    }

    fun decrypt(input: InputStream, output: OutputStream, key: SecretKey) {
        val header = ByteArray(MAGIC.size + 1)
        if (readFully(input, header) < header.size ||
            !header.copyOf(MAGIC.size).contentEquals(MAGIC)
        ) throw IOException("Not a FileSpace vault file.")
        val ivLength = header[MAGIC.size].toInt() and 0xFF
        if (ivLength !in 8..64) throw IOException("Corrupt vault file header.")
        val iv = ByteArray(ivLength)
        if (readFully(input, iv) < ivLength) throw IOException("Truncated vault file.")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            cipher.update(buf, 0, n)?.let { output.write(it) }
        }
        output.write(cipher.doFinal()) // throws AEADBadTagException on wrong key
        output.flush()
    }

    fun encryptBytes(plain: ByteArray, key: SecretKey): ByteArray =
        ByteArrayOutputStream().also { encrypt(ByteArrayInputStream(plain), it, key) }
            .toByteArray()

    fun decryptBytes(cipherText: ByteArray, key: SecretKey): ByteArray =
        ByteArrayOutputStream().also { decrypt(ByteArrayInputStream(cipherText), it, key) }
            .toByteArray()
}

/**
 * AndroidKeyStore-backed vault key (alias `filespace_vault`, AES-256
 * GCM, no padding). The key material never leaves the Keystore;
 * deleting it makes existing vault files permanently unreadable.
 * Android-only — not exercised by JVM unit tests.
 */
object VaultKeystore {
    const val ALIAS = "filespace_vault"

    fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun deleteKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
    }
}

// ---------------------------------------------------------------------
// EXIF stripping (JPEG APP1 removal, image data untouched)
// ---------------------------------------------------------------------

data class ExifStripResult(
    val wasJpeg: Boolean,
    val removedSegments: Int,
    val removedBytes: Int,
)

/**
 * Copy a JPEG from [input] to [output] with every APP1 segment removed
 * (EXIF and XMP — GPS/camera metadata), keeping all other segments and
 * the compressed image data byte-for-byte. Non-JPEG input is copied
 * unchanged with [ExifStripResult.wasJpeg] = false. A JPEG whose
 * segment structure is truncated/malformed throws [IOException] so a
 * caller sharing a "stripped" copy fails closed instead of silently
 * sharing the original metadata.
 */
fun stripExifJpeg(input: InputStream, output: OutputStream): ExifStripResult {
    val data = input.readBytes()
    val (stripped, result) = stripExifJpegBytes(data)
    output.write(stripped)
    output.flush()
    return result
}

/** ByteArray form of [stripExifJpeg]: returns (bytes, result). */
fun stripExifJpegBytes(data: ByteArray): Pair<ByteArray, ExifStripResult> {
    fun u8(i: Int) = data[i].toInt() and 0xFF
    if (data.size < 2 || u8(0) != 0xFF || u8(1) != 0xD8) {
        return data to ExifStripResult(wasJpeg = false, removedSegments = 0, removedBytes = 0)
    }
    val out = ByteArrayOutputStream(data.size)
    out.write(data, 0, 2) // SOI
    var removedSegments = 0; var removedBytes = 0
    var i = 2
    while (i < data.size) {
        // Markers may be preceded by 0xFF fill bytes.
        if (u8(i) != 0xFF) throw IOException("Malformed JPEG (expected marker at $i).")
        var markerAt = i
        while (markerAt < data.size && u8(markerAt) == 0xFF) markerAt++
        if (markerAt >= data.size) throw IOException("Truncated JPEG.")
        val marker = u8(markerAt)
        val segmentStart = i
        i = markerAt + 1
        when {
            marker == 0xD9 -> { // EOI: copy it and any trailing bytes
                out.write(data, segmentStart, data.size - segmentStart)
                i = data.size
            }
            marker == 0xDA -> { // SOS: header + entropy data copied verbatim
                out.write(data, segmentStart, data.size - segmentStart)
                i = data.size
            }
            marker == 0x01 || marker in 0xD0..0xD8 -> {
                out.write(data, segmentStart, i - segmentStart) // standalone, no payload
            }
            else -> {
                if (i + 2 > data.size) throw IOException("Truncated JPEG segment.")
                val length = (u8(i) shl 8) or u8(i + 1) // includes its own 2 bytes
                if (length < 2 || i + length > data.size) {
                    throw IOException("Truncated JPEG segment.")
                }
                if (marker == 0xE1) { // APP1 = EXIF / XMP
                    removedSegments++
                    removedBytes += (i + length) - segmentStart
                } else {
                    out.write(data, segmentStart, (i + length) - segmentStart)
                }
                i += length
            }
        }
    }
    return out.toByteArray() to
        ExifStripResult(wasJpeg = true, removedSegments, removedBytes)
}

/** True when [data] is a JPEG carrying at least one APP1 (EXIF/XMP) segment. */
fun jpegHasExif(data: ByteArray): Boolean =
    runCatching { stripExifJpegBytes(data).second.removedSegments > 0 }
        .getOrDefault(false)

// ---------------------------------------------------------------------
// Video resume position
// ---------------------------------------------------------------------

/** Positions before this restart from the beginning. */
const val RESUME_MIN_MS: Long = 3_000

/** Within this of the end, the video counts as finished. */
const val RESUME_END_MARGIN_MS: Long = 5_000

/**
 * Stable SharedPreferences key for a video's resume position. The id
 * (path/URI) is SHA-256 hashed so keys stay short and path-free.
 */
fun videoResumeKey(itemId: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(itemId.toByteArray(Charsets.UTF_8))
    return "video_resume:" + digest.joinToString("") { "%02x".format(it) }
}

/** Clamp [positionMs] into `[0, durationMs]` (unknown duration: only ≥ 0). */
fun clampResumePosition(positionMs: Long, durationMs: Long): Long =
    if (durationMs > 0) positionMs.coerceIn(0, durationMs)
    else positionMs.coerceAtLeast(0)

/**
 * Where playback should actually start: 0 when barely started
 * (< [RESUME_MIN_MS]) or effectively finished (within
 * [RESUME_END_MARGIN_MS] of the end / past 95%), else the clamped
 * saved position.
 */
fun resumeStartPosition(positionMs: Long, durationMs: Long): Long {
    val clamped = clampResumePosition(positionMs, durationMs)
    if (clamped < RESUME_MIN_MS) return 0
    if (durationMs > 0 &&
        (durationMs - clamped <= RESUME_END_MARGIN_MS || clamped >= durationMs * 95 / 100)
    ) return 0
    return clamped
}
