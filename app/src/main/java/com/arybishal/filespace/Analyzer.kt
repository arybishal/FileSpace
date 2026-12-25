package com.arybishal.filespace

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Storage analyser + clean-up scan (v0.1.8). Pure java.io so the
 * duplicate pipeline (size -> partial hash -> full hash), empty
 * folders, old APKs and folder totals are unit-tested on temporary
 * folders (AnalyzerTest). Bounded + cancellable: a scan never walks
 * forever and never deletes anything — it only reports, the user
 * reviews and selects (RULES: never auto-delete).
 */

data class AnalyzedFile(
    val path: String,
    val name: String,
    val size: Long,
    val modifiedAt: Long,
    val isFolder: Boolean = false,
) {
    fun toFsItem(): FsItem = FsItem(
        id = path, name = name, isFolder = isFolder,
        size = if (isFolder) null else size, modifiedAt = modifiedAt,
        placeId = "internal")
}

data class DuplicateGroup(val sizeEach: Long, val files: List<AnalyzedFile>) {
    /** Space freed if all but one copy go to the Recycle Bin. */
    val reclaimable: Long get() = sizeEach * (files.size - 1).coerceAtLeast(0)
}

data class AnalyzerResult(
    val scannedFiles: Int = 0,
    val scannedFolders: Int = 0,
    val inaccessibleFolders: Int = 0,
    val truncated: Boolean = false,
    val cancelled: Boolean = false,
    val totalFileBytes: Long = 0,
    /** kind label -> bytes, measured from the walk (not guessed). */
    val byKind: List<Pair<String, Long>> = emptyList(),
    /** Top-level + second-level folders by measured size. */
    val topFolders: List<AnalyzedFile> = emptyList(),
    val largestFiles: List<AnalyzedFile> = emptyList(),
    val duplicates: List<DuplicateGroup> = emptyList(),
    val duplicatesTruncated: Boolean = false,
    val largeFiles: List<AnalyzedFile> = emptyList(),
    val oldApks: List<AnalyzedFile> = emptyList(),
    val emptyFolders: List<AnalyzedFile> = emptyList(),
)

const val LARGE_FILE_BYTES: Long = 100L * 1024 * 1024
const val OLD_APK_AGE_MS: Long = 30L * 24 * 60 * 60 * 1000

fun kindLabel(kind: FileKind): String = when (kind) {
    FileKind.IMAGE -> "Images"
    FileKind.VIDEO -> "Videos"
    FileKind.AUDIO -> "Audio"
    FileKind.PDF, FileKind.DOCUMENT, FileKind.SPREADSHEET,
    FileKind.PRESENTATION, FileKind.TEXT -> "Documents"
    FileKind.ARCHIVE -> "Archives"
    FileKind.APK -> "APKs"
    else -> "Other files"
}

/**
 * Walk [roots] once, collecting everything Storage + Clean up need.
 * [excludePaths] (e.g. the Recycle Bin) are skipped entirely.
 * Symlinks are not followed (loop safety); unreadable folders are
 * counted as inaccessible, never silently treated as empty.
 */
fun analyzeStorage(
    roots: List<File>,
    excludePaths: Set<String> = emptySet(),
    now: Long = System.currentTimeMillis(),
    maxEntries: Int = 120_000,
    maxHashCandidates: Int = 4_000,
    isCancelled: () -> Boolean = { false },
    onProgress: (Int) -> Unit = {},
): AnalyzerResult {
    val excluded = excludePaths.mapNotNull {
        runCatching { File(it).canonicalPath }.getOrNull()
    }.toSet()
    var scannedFiles = 0
    var scannedFolders = 0
    var inaccessible = 0
    var truncated = false
    var totalBytes = 0L
    val byKind = mutableMapOf<String, Long>()
    val folderSizes = mutableMapOf<String, Long>() // path -> bytes (depth<=2)
    val folderNames = mutableMapOf<String, String>()
    val largest = mutableListOf<AnalyzedFile>()
    val large = mutableListOf<AnalyzedFile>()
    val oldApks = mutableListOf<AnalyzedFile>()
    val emptyFolders = mutableListOf<AnalyzedFile>()
    val bySize = mutableMapOf<Long, MutableList<AnalyzedFile>>()

    fun noteFolderChain(root: File, file: File, size: Long) {
        // Credit the top-level and second-level folder under root.
        val rel = runCatching {
            file.canonicalPath.removePrefix(root.canonicalPath + File.separator)
        }.getOrNull() ?: return
        val parts = rel.split(File.separator)
        if (parts.size < 2) return
        var path = root.path
        for (depth in 0 until minOf(2, parts.size - 1)) {
            path = File(path, parts[depth]).path
            folderSizes[path] = (folderSizes[path] ?: 0) + size
            folderNames[path] = parts[depth]
        }
    }

    for (root in roots) {
        if (!root.isDirectory) continue
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            if (isCancelled()) {
                return AnalyzerResult(scannedFiles, scannedFolders, inaccessible,
                    truncated, cancelled = true, totalFileBytes = totalBytes)
            }
            if (scannedFiles + scannedFolders >= maxEntries) { truncated = true; break }
            val dir = stack.removeLast()
            val kids = try {
                dir.listFiles()
            } catch (_: Exception) {
                null
            }
            if (kids == null) {
                if (dir != root) inaccessible++
                continue
            }
            if (kids.isEmpty() && dir != root && emptyFolders.size < 500) {
                emptyFolders.add(AnalyzedFile(
                    dir.path, dir.name, 0, dir.lastModified(), isFolder = true))
            }
            for (kid in kids) {
                if (isCancelled()) break
                // Never follow symlinks out of the tree.
                val canon = runCatching { kid.canonicalPath }.getOrNull() ?: continue
                if (canon in excluded || excluded.any { canon.startsWith(it + File.separator) }) {
                    continue
                }
                val isLink = runCatching {
                    java.nio.file.Files.isSymbolicLink(kid.toPath())
                }.getOrDefault(false)
                if (kid.isDirectory && !isLink) {
                    scannedFolders++
                    stack.add(kid)
                } else if (kid.isFile) {
                    scannedFiles++
                    if (scannedFiles % 500 == 0) onProgress(scannedFiles)
                    val size = runCatching { kid.length() }.getOrDefault(0)
                    val modified = runCatching { kid.lastModified() }.getOrDefault(0)
                    totalBytes += size
                    val item = AnalyzedFile(kid.path, kid.name, size, modified)
                    val label = kindLabel(kindOf(kid.name, null, false))
                    byKind[label] = (byKind[label] ?: 0) + size
                    noteFolderChain(root, kid, size)
                    if (size >= LARGE_FILE_BYTES) large.add(item)
                    if (item.name.endsWith(".apk", true) &&
                        modified > 0 && now - modified > OLD_APK_AGE_MS) {
                        oldApks.add(item)
                    }
                    largest.add(item)
                    if (largest.size > 400) {
                        largest.sortByDescending { it.size }
                        while (largest.size > 100) largest.removeAt(largest.lastIndex)
                    }
                    if (size >= 1024) {
                        bySize.getOrPut(size) { mutableListOf() }.add(item)
                    }
                }
            }
        }
    }
    onProgress(scannedFiles)

    // Duplicates: same size -> partial hash (head+tail) -> full hash.
    var duplicatesTruncated = false
    val groups = mutableListOf<DuplicateGroup>()
    var hashed = 0
    val sizeGroups = bySize.values.filter { it.size > 1 }
        .sortedByDescending { it.first().size * (it.size - 1) }
    for (candidates in sizeGroups) {
        if (isCancelled()) {
            return AnalyzerResult(scannedFiles, scannedFolders, inaccessible,
                truncated, cancelled = true, totalFileBytes = totalBytes)
        }
        if (hashed >= maxHashCandidates) { duplicatesTruncated = true; break }
        val partial = candidates.groupBy { partialHash(File(it.path), isCancelled) }
        for ((pHash, samePartial) in partial) {
            if (pHash == null || samePartial.size < 2) continue
            hashed += samePartial.size
            val full = samePartial.groupBy { fullHash(File(it.path), isCancelled) }
            for ((fHash, same) in full) {
                if (fHash == null || same.size < 2) continue
                groups.add(DuplicateGroup(
                    same.first().size,
                    same.sortedByDescending { it.modifiedAt }))
            }
        }
    }

    return AnalyzerResult(
        scannedFiles = scannedFiles,
        scannedFolders = scannedFolders,
        inaccessibleFolders = inaccessible,
        truncated = truncated,
        cancelled = false,
        totalFileBytes = totalBytes,
        byKind = byKind.entries.sortedByDescending { it.value }
            .map { it.key to it.value },
        topFolders = folderSizes.entries.sortedByDescending { it.value }
            .take(20).map { (path, size) ->
                AnalyzedFile(path, folderNames[path] ?: File(path).name,
                    size, File(path).lastModified(), isFolder = true)
            },
        largestFiles = largest.sortedByDescending { it.size }.take(50),
        duplicates = groups.sortedByDescending { it.reclaimable },
        duplicatesTruncated = duplicatesTruncated,
        largeFiles = large.sortedByDescending { it.size }.take(200),
        oldApks = oldApks.sortedBy { it.modifiedAt }.take(200),
        emptyFolders = emptyFolders.sortedBy { it.path.lowercase() },
    )
}

/** SHA-256 of first + last 64 KB (+ size). Null when unreadable/cancelled. */
fun partialHash(file: File, isCancelled: () -> Boolean = { false }): String? {
    return runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val size = file.length()
        digest.update(size.toString().toByteArray())
        FileInputStream(file).use { input ->
            val head = ByteArray(64 * 1024)
            var read = 0
            while (read < head.size) {
                if (isCancelled()) return null
                val n = input.read(head, read, head.size - read)
                if (n < 0) break
                read += n
            }
            digest.update(head, 0, read)
            if (size > 128 * 1024) {
                input.channel.position(size - 64 * 1024)
                val tail = ByteArray(64 * 1024)
                var tRead = 0
                while (tRead < tail.size) {
                    val n = input.read(tail, tRead, tail.size - tRead)
                    if (n < 0) break
                    tRead += n
                }
                digest.update(tail, 0, tRead)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}

fun fullHash(file: File, isCancelled: () -> Boolean = { false }): String? {
    return runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                if (isCancelled()) return null
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
