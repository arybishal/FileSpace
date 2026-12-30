package com.arybishal.filespace

import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.util.UUID

/**
 * Batch A (v0.1.4) data-loss safety core. Pure java.io logic only —
 * no Android imports — so every destructive path here is unit-tested
 * against dedicated temporary folders (SafeCopyTest).
 *
 * Rules enforced here:
 *  - a folder is never copied/moved into itself or a descendant;
 *  - destination writes go to a temp name in the destination folder
 *    and are renamed into place only after the copy is complete and
 *    size-verified; partial temp files are cleaned on failure/cancel;
 *  - replace never deletes the old destination first: the new copy
 *    is completed beside it, then swapped in via a backup rename, so
 *    a failed copy leaves the old destination intact;
 *  - free-space and FAT32 decisions are explicit seams, never guesses.
 */

// ---------- Path ancestry ----------

fun canonicalPathOf(file: File): String =
    runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

/** True when [destDir] is [srcDir] itself or inside it. Canonical paths,
 *  separator-aware ("/a/bc" is not inside "/a/b"). */
fun isSameOrDescendantDir(srcDir: File, destDir: File): Boolean {
    val src = canonicalPathOf(srcDir)
    val dest = canonicalPathOf(destDir)
    return dest == src || dest.startsWith(src + File.separator)
}

/** True when [file]'s parent folder is [destDir] (same folder paste). */
fun isInSameFolder(file: File, destDir: File): Boolean {
    val parent = file.absoluteFile.parentFile ?: return false
    return canonicalPathOf(parent) == canonicalPathOf(destDir)
}

// ---------- SAF document-id ancestry (pure string parsing) ----------

/**
 * Extracts the document id from an SAF tree/document URI string.
 * "content://auth/tree/primary%3ADownload/document/primary%3ADownload%2FSub"
 *   -> "primary:Download/Sub"
 * Tree-root URIs (no /document/ part) yield the tree id.
 * Returns null when the string is not a documents URI we understand.
 */
fun safDocumentId(uriString: String): String? {
    val docMarker = "/document/"
    val treeMarker = "/tree/"
    val raw = when {
        uriString.contains(docMarker) -> uriString.substringAfter(docMarker)
        uriString.contains(treeMarker) -> uriString.substringAfter(treeMarker)
        else -> return null
    }.substringBefore('?').substringBefore('#')
    if (raw.isEmpty()) return null
    return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()
}

/** Authority part of a content URI string, for same-provider checks. */
fun safAuthority(uriString: String): String? =
    uriString.removePrefix("content://").takeIf { it != uriString }
        ?.substringBefore('/')

/**
 * True when SAF destination [destUri] is the source folder [srcUri]
 * itself or a descendant of it. Only path-like document ids
 * ("primary:Download/Sub", "1234-5678:Photos") can be compared this
 * way; opaque ids return false (unknown — engine still guards the
 * direct-path side and reports honestly).
 */
fun safIsSameOrDescendant(srcUri: String, destUri: String): Boolean {
    if (safAuthority(srcUri) != safAuthority(destUri)) return false
    val src = safDocumentId(srcUri) ?: return false
    val dest = safDocumentId(destUri) ?: return false
    if (!src.contains(':')) return src == dest
    return dest == src || dest.startsWith("$src/")
}

/** True when an SAF item whose parent is [parentUri] is pasted back
 *  into that same folder [destUri]. */
fun safIsSameFolder(parentUri: String?, destUri: String): Boolean {
    if (parentUri == null) return false
    if (safAuthority(parentUri) != safAuthority(destUri)) return false
    val parent = safDocumentId(parentUri) ?: return false
    val dest = safDocumentId(destUri) ?: return false
    return parent == dest
}

// ---------- Paste decision (shared by paste UI and engine) ----------

enum class PasteDecision { PROCEED, BLOCK_INTO_ITSELF, MOVE_SAME_FOLDER_NOOP, COPY_SAME_FOLDER_KEEP_BOTH }

/**
 * Decision for one item pasted into a destination, from already
 * resolved facts. The UI uses it to warn before the conflict dialog;
 * the engine re-checks it so no caller can bypass the block.
 */
fun pasteDecision(
    isFolder: Boolean,
    move: Boolean,
    destIsSelfOrDescendant: Boolean,
    destIsSameFolder: Boolean,
): PasteDecision = when {
    isFolder && destIsSelfOrDescendant -> PasteDecision.BLOCK_INTO_ITSELF
    destIsSameFolder && move -> PasteDecision.MOVE_SAME_FOLDER_NOOP
    destIsSameFolder && !move -> PasteDecision.COPY_SAME_FOLDER_KEEP_BOTH
    else -> PasteDecision.PROCEED
}

// ---------- Name safety (FAT/removable + long names) ----------

/** Characters FAT/exFAT/NTFS-style volumes (SD, USB, shared storage)
 *  reject in file names. */
val FAT_INVALID_CHARS = setOf(':', '*', '?', '"', '<', '>', '|', '\\')

private val DOS_RESERVED = setOf(
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
)

/**
 * Why [name] cannot be created on a FAT-like/removable volume, or
 * null if it can. Covers invalid characters, trailing dot/space,
 * DOS reserved names and the 255-**byte** (UTF-8) component limit —
 * emoji/CJK names hit the byte limit long before 255 characters.
 */
fun fatNameProblem(name: String): String? {
    val n = name.trim()
    val bad = n.firstOrNull { it in FAT_INVALID_CHARS || it.code < 0x20 }
    return when {
        bad != null -> "Name cannot contain \"$bad\" on this storage"
        n.endsWith('.') || n.endsWith(' ') -> "Name cannot end with a dot or space on this storage"
        n.substringBefore('.').uppercase() in DOS_RESERVED ->
            "\"${n.substringBefore('.')}\" is a reserved name on this storage"
        n.toByteArray(Charsets.UTF_8).size > 255 ->
            "Name is too long for this storage (max 255 bytes)"
        else -> null
    }
}

/** UTF-8 byte length of a name component (255-byte filesystem limit). */
fun nameByteLength(name: String): Int = name.toByteArray(Charsets.UTF_8).size

// ---------- Untrusted-name sanitisation (Batch C) ----------

/**
 * Single sanitiser for names that come from an untrusted source —
 * WebDAV server display names, SAF provider names, picker display
 * names, trash index entries — before they are joined onto a local
 * directory or created on a provider. Path components are stripped
 * ("../../evil.txt" -> "evil.txt", "a\\b.txt" -> "b.txt"), control
 * and FAT-invalid characters become "_", trailing dots/spaces are
 * trimmed, DOS reserved names are prefixed, and the result is capped
 * at [maxBytes] UTF-8 bytes (extension preserved where possible).
 * Blank / "." / ".." / separator-only names yield [fallback].
 * The result is always a single safe path component.
 */
fun safeChildName(raw: String?, fallback: String = "file", maxBytes: Int = 255): String {
    val lastSegment = (raw ?: "")
        .replace('\\', '/')
        .substringAfterLast('/')
        .trim()
    var name = lastSegment.map { c ->
        if (c.code < 0x20 || c.code == 0x7F || c in FAT_INVALID_CHARS) '_' else c
    }.joinToString("").trim().trimEnd('.', ' ').trim()
    if (name.isEmpty() || name == "." || name == "..") name = fallback
    if (name.substringBefore('.').uppercase() in DOS_RESERVED) name = "_$name"
    if (nameByteLength(name) > maxBytes) {
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0) name.substring(dot) else ""
        val extBytes = nameByteLength(ext)
        val baseBudget = if (extBytes in 1 until maxBytes) maxBytes - extBytes else maxBytes
        var base = if (ext.isNotEmpty() && extBytes < maxBytes) name.substring(0, dot) else name
        while (base.isNotEmpty() && nameByteLength(base) > baseBudget) {
            base = base.dropLast(1)
        }
        name = (base.trimEnd('.', ' ') + if (extBytes < maxBytes) ext else "")
            .trimEnd('.', ' ')
        if (name.isEmpty()) name = fallback
    }
    return name
}

/**
 * Canonical containment check for a destination join: returns
 * File(dir, name) only when [name] is a single component whose
 * canonical parent is exactly [dir]. Traversal names ("../x",
 * "a/b", absolute paths, ".", "..") return null — callers that hold
 * an untrusted name must run it through [safeChildName] first, and
 * low-level writers refuse anything that still escapes.
 */
fun safeChildFile(dir: File, name: String): File? {
    if (name.isBlank() || name == "." || name == ".." ||
        name.contains('/') || name.contains('\\') || name.contains('\u0000')) return null
    val child = File(dir, name)
    val parent = child.canonicalFile.parentFile ?: return null
    return if (canonicalPathOf(parent) == canonicalPathOf(dir)) child else null
}

/** Sanitise [raw] and make it unique against [used] (case-insensitive,
 *  FAT-style), recording the result. Prevents two hostile names that
 *  sanitise to the same component from overwriting each other. */
fun dedupeSafeName(raw: String?, used: MutableSet<String>): String {
    val safe = safeChildName(raw)
    val unique = keepBothName(safe, used)
    used.add(unique)
    return unique
}

// ---------- FAT32 4 GB guard ----------

// FAT32_MAX_FILE_BYTES (4 GiB - 1) is defined in FeaturesCore.kt.

fun exceedsFat32Limit(fileBytes: Long): Boolean = fileBytes > FAT32_MAX_FILE_BYTES

/**
 * Filesystem type for [path] from /proc/mounts content, longest
 * mount-point match wins. Pure parser; the engine reads the file
 * best-effort (Android may hide it — then the type is unknown and
 * no FAT32 claim is made).
 */
fun mountFsTypeFor(mountsText: String, path: String): String? {
    var bestMount: String? = null
    var bestType: String? = null
    for (line in mountsText.lineSequence()) {
        val parts = line.split(' ')
        if (parts.size < 3) continue
        val mountPoint = parts[1].replace("\\040", " ")
        val matches = path == mountPoint ||
            path.startsWith(if (mountPoint.endsWith("/")) mountPoint else "$mountPoint/")
        if (matches && (bestMount == null || mountPoint.length > bestMount.length)) {
            bestMount = mountPoint
            bestType = parts[2]
        }
    }
    return bestType
}

/** True only for filesystem types known to be FAT32-family. */
fun isFat32FsType(fsType: String?): Boolean =
    fsType != null && fsType.lowercase() in setOf("vfat", "fat", "msdos", "sdfat")

/** FAT-like for naming rules: FAT32, exFAT, NTFS and Android's
 *  shared-storage FUSE layers all reject the same characters. */
fun isFatLikeFsType(fsType: String?): Boolean =
    fsType != null && fsType.lowercase() in
        setOf("vfat", "fat", "msdos", "sdfat", "exfat", "ntfs", "fuse", "sdcardfs")

// ---------- Free-space pre-check seam ----------

sealed class SpaceDecision {
    object Ok : SpaceDecision()
    /** Destination free space could not be determined (e.g. SAF). */
    object Unknown : SpaceDecision()
    data class Insufficient(val requiredBytes: Long, val availableBytes: Long) : SpaceDecision()
}

/**
 * [requiredBytes] null = source size unknown; [availableBytes] null =
 * destination free space unknown. Either unknown yields Unknown —
 * the caller warns/skips honestly instead of pretending a check ran.
 * Replace needs the full new size free: old and new coexist until
 * the swap, so nothing is credited back.
 */
fun freeSpaceDecision(requiredBytes: Long?, availableBytes: Long?): SpaceDecision = when {
    requiredBytes == null || availableBytes == null -> SpaceDecision.Unknown
    requiredBytes > availableBytes -> SpaceDecision.Insufficient(requiredBytes, availableBytes)
    else -> SpaceDecision.Ok
}

// ---------- Tree size computation ----------

data class TreeSize(val totalBytes: Long, val fileCount: Int, val largestFileBytes: Long)

/** Iterative (no recursion-depth limit) total size of a file or folder
 *  tree. Unreadable entries contribute 0; symlink cycles are cut by
 *  remembering canonical directory paths already visited. */
fun treeSizeOf(root: File): TreeSize {
    var total = 0L; var count = 0; var largest = 0L
    val stack = ArrayDeque<File>()
    val visitedDirs = HashSet<String>()
    stack.add(root)
    while (stack.isNotEmpty()) {
        val f = stack.removeLast()
        if (f.isDirectory) {
            if (!visitedDirs.add(canonicalPathOf(f))) continue
            runCatching { f.listFiles() }.getOrNull()?.forEach { stack.add(it) }
        } else if (f.exists()) {
            val len = runCatching { f.length() }.getOrDefault(0L)
            total += len; count++
            if (len > largest) largest = len
        }
    }
    return TreeSize(total, count, largest)
}

// ---------- Temp-file writes, swap, cleanup ----------

const val TEMP_PREFIX = ".filespace-part-"
const val BACKUP_PREFIX = ".filespace-old-"

/** A fresh, non-existing temp name inside [dir]. Hidden dot-name so a
 *  leftover (process death) is visibly not a real user file. */
fun newTempFileIn(dir: File, prefix: String = TEMP_PREFIX): File {
    while (true) {
        val candidate = File(dir, prefix + UUID.randomUUID().toString() + ".tmp")
        if (!candidate.exists()) return candidate
    }
}

fun deleteTreeQuietly(file: File): Boolean {
    if (!file.exists()) return true
    if (file.isDirectory) {
        runCatching { file.listFiles() }.getOrNull()?.forEach { deleteTreeQuietly(it) }
    }
    return runCatching { file.delete() }.getOrDefault(false)
}

data class CopyOutcome(
    val bytes: Long,
    val error: String? = null,
    /** Names of children that failed inside a folder copy. */
    val failedChildren: List<String> = emptyList(),
    /** A leftover temp/backup the user may need to know about. */
    val leftoverNote: String? = null,
) {
    val ok: Boolean get() = error == null && failedChildren.isEmpty()
}

/**
 * Streams [openInput] into a temp file in [destDir], verifies the
 * byte count when [expectedBytes] is known, then renames into place
 * as [targetName]. With [replace], an existing destination is moved
 * aside only after the new copy is complete and verified, and is
 * restored if the swap fails. On any failure/cancel the temp file
 * is deleted and a pre-existing destination is left untouched.
 */
fun copyStreamViaTemp(
    openInput: () -> InputStream?,
    destDir: File,
    targetName: String,
    expectedBytes: Long?,
    replace: Boolean,
    onBytes: (Long) -> Unit = {},
    isCancelled: () -> Boolean = { false },
    isPaused: () -> Boolean = { OpPause.paused },
    sourceModifiedAt: Long? = null,
): CopyOutcome {
    if (!destDir.isDirectory) return CopyOutcome(0, "Destination folder is not available")
    val target = safeChildFile(destDir, targetName)
        ?: return CopyOutcome(0, "Refused unsafe destination name")
    if (target.exists() && !replace) return CopyOutcome(0, "\"$targetName\" already exists")
    val temp = newTempFileIn(destDir)
    var copied = 0L
    try {
        val input = openInput() ?: return CopyOutcome(0, "Could not open the source file")
        input.use { ins ->
            temp.outputStream().use { outs ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    // Pause polling stays cancel-responsive (100 ms).
                    while (isPaused() && !isCancelled() &&
                        !OpPause.cancelRequested) Thread.sleep(100)
                    if (isCancelled() || OpPause.cancelRequested)
                        throw CopyCancelledException()
                    val n = ins.read(buf)
                    if (n < 0) break
                    outs.write(buf, 0, n)
                    copied += n
                    onBytes(copied)
                }
                outs.flush()
            }
        }
        if (expectedBytes != null && copied != expectedBytes) {
            deleteTreeQuietly(temp)
            return CopyOutcome(copied,
                "Copy incomplete ($copied of $expectedBytes bytes) — destination left unchanged")
        }
    } catch (e: CopyCancelledException) {
        deleteTreeQuietly(temp)
        return CopyOutcome(copied, "Cancelled — partial copy removed")
    } catch (e: Exception) {
        deleteTreeQuietly(temp)
        return CopyOutcome(copied, e.message ?: "Copy failed")
    }
    // Preserve the source modified date where the FS allows
    // (Batch B); rename into place keeps it.
    preserveModified(temp, sourceModifiedAt)
    return swapTempIntoPlace(temp, target, replace, copied)
}

/**
 * Renames a completed [temp] (file or folder, same directory as
 * [target]) into place. Replace ordering: old destination is first
 * renamed to a backup name, temp renamed to the target name, backup
 * deleted last. If the middle rename fails the backup is renamed
 * back — the old destination is never simply deleted first.
 */
fun swapTempIntoPlace(temp: File, target: File, replace: Boolean, bytes: Long): CopyOutcome {
    if (!target.exists()) {
        return if (temp.renameTo(target)) CopyOutcome(bytes)
        else {
            deleteTreeQuietly(temp)
            CopyOutcome(bytes, "Could not move the completed copy into place")
        }
    }
    if (!replace) {
        deleteTreeQuietly(temp)
        return CopyOutcome(bytes, "\"${target.name}\" already exists")
    }
    val backup = newTempFileIn(target.parentFile ?: temp.parentFile!!, BACKUP_PREFIX)
    if (!target.renameTo(backup)) {
        deleteTreeQuietly(temp)
        return CopyOutcome(bytes, "Could not set the old \"${target.name}\" aside — nothing was changed")
    }
    if (!temp.renameTo(target)) {
        // Restore the old destination; drop the new copy.
        val restored = backup.renameTo(target)
        deleteTreeQuietly(temp)
        return if (restored) CopyOutcome(bytes,
            "Replace failed — the original \"${target.name}\" was kept")
        else CopyOutcome(bytes,
            "Replace failed and the original could not be renamed back",
            leftoverNote = "Original kept as \"${backup.name}\" in the same folder")
    }
    val backupGone = deleteTreeQuietly(backup)
    return CopyOutcome(bytes, leftoverNote = if (backupGone) null
        else "Old copy kept as \"${backup.name}\" — it could not be deleted")
}

/**
 * Copies a whole folder tree into a temp folder in [destDir], then
 * swaps it into place as [targetName] (same replace ordering as
 * files). Any child failure aborts the item: the temp tree is
 * deleted, a pre-existing destination stays intact, and the failed
 * child names are reported — never a silent partial success.
 * [openFile] is the read seam (tests inject failures through it).
 */
fun copyTreeViaTemp(
    srcDir: File,
    destDir: File,
    targetName: String,
    replace: Boolean,
    fatLikeDest: Boolean = false,
    maxFileBytes: Long? = null,
    openFile: (File) -> InputStream? = { runCatching { it.inputStream() }.getOrNull() },
    onBytes: (Long) -> Unit = {},
    isCancelled: () -> Boolean = { false },
    isPaused: () -> Boolean = { OpPause.paused },
): CopyOutcome {
    if (!srcDir.isDirectory) return CopyOutcome(0, "Source folder is not available")
    if (!destDir.isDirectory) return CopyOutcome(0, "Destination folder is not available")
    if (isSameOrDescendantDir(srcDir, destDir)) {
        return CopyOutcome(0, "A folder cannot be copied into itself")
    }
    val target = safeChildFile(destDir, targetName)
        ?: return CopyOutcome(0, "Refused unsafe destination name")
    if (target.exists() && !replace) return CopyOutcome(0, "\"$targetName\" already exists")

    val tempRoot = newTempFileIn(destDir)
    if (!tempRoot.mkdirs()) return CopyOutcome(0, "Could not create a temporary folder")

    var total = 0L
    val failed = mutableListOf<String>()
    val visitedDirs = HashSet<String>()
    val dirDates = mutableListOf<Pair<File, Long>>()

    fun copyDir(src: File, dst: File, rel: String) {
        if (!visitedDirs.add(canonicalPathOf(src))) {
            failed.add(rel.ifEmpty { src.name } + " (folder loop)")
            return
        }
        dirDates.add(dst to runCatching { src.lastModified() }.getOrDefault(0L))
        val kids = runCatching { src.listFiles() }.getOrNull()
        if (kids == null) { failed.add(rel.ifEmpty { src.name }); return }
        for (kid in kids) {
            if (isCancelled()) { failed.add("cancelled"); return }
            val kidRel = if (rel.isEmpty()) kid.name else "$rel/${kid.name}"
            if (fatLikeDest) {
                val nameProblem = fatNameProblem(kid.name)
                if (nameProblem != null) { failed.add("$kidRel ($nameProblem)"); continue }
            }
            if (kid.isDirectory) {
                val sub = File(dst, kid.name)
                if (!sub.mkdirs() && !sub.isDirectory) { failed.add(kidRel); continue }
                copyDir(kid, sub, kidRel)
            } else {
                val len = runCatching { kid.length() }.getOrNull()
                if (maxFileBytes != null && len != null && len > maxFileBytes) {
                    failed.add("$kidRel (larger than the 4 GB FAT32 limit)")
                    continue
                }
                // Children land directly inside the temp tree: the temp
                // tree itself is the atomic unit, swapped or deleted whole.
                val outcome = copyStreamViaTemp(
                    openInput = { openFile(kid) },
                    destDir = dst, targetName = kid.name,
                    expectedBytes = len, replace = false,
                    onBytes = { n -> onBytes(total + n) },
                    isCancelled = isCancelled, isPaused = isPaused,
                    sourceModifiedAt = runCatching { kid.lastModified() }.getOrNull(),
                )
                if (outcome.ok) total += outcome.bytes
                else failed.add("$kidRel (${outcome.error ?: "copy failed"})")
            }
        }
    }

    copyDir(srcDir, tempRoot, "")
    // Folder dates last, deepest first (writing children bumps the
    // parent date, so parents are stamped after their contents).
    dirDates.asReversed().forEach { (dir, date) -> preserveModified(dir, date) }
    if (failed.isNotEmpty()) {
        deleteTreeQuietly(tempRoot)
        return CopyOutcome(total,
            error = if (failed.contains("cancelled")) "Cancelled — partial copy removed"
                    else "Some items inside could not be copied — destination left unchanged",
            failedChildren = failed.filter { it != "cancelled" })
    }
    return swapTempIntoPlace(tempRoot, target, replace, total)
}

/**
 * Same-filesystem move by rename (no data copied, dates preserved).
 * Replace uses the same backup-swap ordering. Returns false when the
 * rename route is unavailable so the caller can fall back to
 * copy-then-delete; the source is never deleted here on failure.
 */
fun movePathViaRename(src: File, destDir: File, targetName: String, replace: Boolean): CopyOutcome? {
    if (!src.exists() || !destDir.isDirectory) return null
    val target = safeChildFile(destDir, targetName) ?: return null
    if (canonicalPathOf(src) == canonicalPathOf(target)) {
        return CopyOutcome(treeSizeOf(src).totalBytes) // already there
    }
    if (target.exists() && !replace) return CopyOutcome(0, "\"$targetName\" already exists")
    if (!target.exists()) {
        return if (src.renameTo(target)) CopyOutcome(treeSizeOf(target).totalBytes) else null
    }
    val backup = newTempFileIn(destDir, BACKUP_PREFIX)
    if (!target.renameTo(backup)) return null
    if (!src.renameTo(target)) {
        val restored = backup.renameTo(target)
        return if (restored) null // caller falls back to copy+delete, old dest intact
        else CopyOutcome(0, "Move failed and the original could not be renamed back",
            leftoverNote = "Original kept as \"${backup.name}\" in the same folder")
    }
    val backupGone = deleteTreeQuietly(backup)
    return CopyOutcome(treeSizeOf(target).totalBytes,
        leftoverNote = if (backupGone) null
            else "Old copy kept as \"${backup.name}\" — it could not be deleted")
}

/**
 * Case-only rename ("Report.txt" -> "report.txt") via a temp name:
 * case-insensitive filesystems treat the direct rename as a no-op or
 * a collision. Rolls back if the second step fails.
 */
fun renameCaseOnly(src: File, newName: String): Boolean {
    val parent = src.parentFile ?: return false
    val target = safeChildFile(parent, newName) ?: return false
    val temp = newTempFileIn(parent, ".filespace-rename-")
    if (!src.renameTo(temp)) return false
    if (temp.renameTo(target)) return true
    temp.renameTo(src) // roll back
    return false
}

class CopyCancelledException : Exception("cancelled")
