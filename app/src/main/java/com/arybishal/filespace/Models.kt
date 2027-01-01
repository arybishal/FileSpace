package com.arybishal.filespace

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One file/folder as shown in UI. id = absolute path (direct) or content URI string (SAF/MediaStore). */
data class FsItem(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long? = null,
    val modifiedAt: Long? = null,
    val mimeType: String? = null,
    val placeId: String = "",
    val parentId: String? = null,
    val isHidden: Boolean = false,
    val canWrite: Boolean = true,
    val childCount: Int? = null,
    val addedAt: Long? = null, // MediaStore DATE_ADDED (device-recent sorting)
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val kind: FileKind get() = kindOf(name, mimeType, isFolder)
}

enum class FileKind { FOLDER, IMAGE, VIDEO, AUDIO, PDF, DOCUMENT, SPREADSHEET, PRESENTATION, ARCHIVE, APK, CODE, TEXT, UNKNOWN }

fun kindOf(name: String, mime: String?, isFolder: Boolean): FileKind {
    if (isFolder) return FileKind.FOLDER
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val m = mime?.lowercase(Locale.ROOT) ?: ""
    return when {
        m.startsWith("image/") || ext in setOf("jpg","jpeg","png","gif","webp","bmp","heic","heif","avif","svg") -> FileKind.IMAGE
        m.startsWith("video/") || ext in setOf("mp4","mkv","webm","mov","avi","3gp","m4v","ts") -> FileKind.VIDEO
        m.startsWith("audio/") || ext in setOf("mp3","m4a","aac","ogg","opus","wav","flac","amr") -> FileKind.AUDIO
        m == "application/pdf" || ext == "pdf" -> FileKind.PDF
        ext in setOf("doc","docx","odt","rtf","pages") || m.contains("word") -> FileKind.DOCUMENT
        ext in setOf("xls","xlsx","ods","csv","numbers") || m.contains("sheet") || m.contains("excel") -> FileKind.SPREADSHEET
        ext in setOf("ppt","pptx","odp","key") || m.contains("presentation") || m.contains("powerpoint") -> FileKind.PRESENTATION
        ext in setOf("zip","rar","7z","tar","gz","bz2","xz","tgz") -> FileKind.ARCHIVE
        ext == "apk" || ext == "xapk" || ext == "apks" -> FileKind.APK
        ext in setOf("kt","java","py","js","ts","html","css","json","xml","sh","c","cpp","h","rs","go","php") -> FileKind.CODE
        m.startsWith("text/") || ext in setOf("txt","md","log","ini","yaml","yml","toml") -> FileKind.TEXT
        else -> FileKind.UNKNOWN
    }
}

fun mimeForName(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return runCatching {
        android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }.getOrNull() ?: when (ext) {
            "md" -> "text/markdown"; "json" -> "application/json"; "apk" -> "application/vnd.android.package-archive"
            "mkv" -> "video/x-matroska"; "opus" -> "audio/opus"
            "txt" -> "text/plain"; "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"; "mp4" -> "video/mp4"; "mp3" -> "audio/mpeg"
            "pdf" -> "application/pdf"; "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
}

/** A browsable place: internal storage, a volume, an SAF tree, a category. */
data class Place(
    val id: String,            // internal | volume:<path> | saf:<uri> | category:<key>
    val label: String,
    val kind: PlaceKind,
    val rootRef: String,       // path or tree URI or category key
    val removable: Boolean = false,
    val available: Boolean = true,
)
enum class PlaceKind { INTERNAL, VOLUME, SAF, CATEGORY }

enum class SortKey { NAME, SIZE, DATE, TYPE }
enum class ViewMode { LIST, GRID, DETAILS }

data class FolderPrefs(
    val sortKey: SortKey = SortKey.NAME,
    val ascending: Boolean = true,
    val foldersFirst: Boolean = true,
    val viewMode: ViewMode = ViewMode.LIST,
    val showHidden: Boolean? = null, // null = follow global
)

enum class ConflictAction { SKIP, REPLACE, KEEP_BOTH }

/** True for MediaStore collection item URIs (Recent/Gallery/categories),
 *  which are NOT SAF documents — DocumentsContract.renameDocument on
 *  them is refused ("denied"); they rename via ContentResolver update
 *  of DISPLAY_NAME, with system write consent when not owned. */
fun isMediaStoreId(id: String): Boolean =
    id.startsWith("content://media/") || id.startsWith("content://media")

/** Extension changed (or dropped) by a rename — warn before applying. */
fun extensionChanged(oldName: String, newName: String): Boolean {
    fun ext(n: String) = n.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val o = ext(oldName); return o.isNotEmpty() && o != ext(newName)
}

/** Natural sort: file2 < file10, case-insensitive, numbers compared numerically. */
fun naturalCompare(a: String, b: String): Int {
    var i = 0; var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]; val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var i2 = i; while (i2 < a.length && a[i2].isDigit()) i2++
            var j2 = j; while (j2 < b.length && b[j2].isDigit()) j2++
            val na = a.substring(i, i2).trimStart('0')
            val nb = b.substring(j, j2).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb); if (c != 0) return c
            i = i2; j = j2
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++; j++
        }
    }
    return (a.length - i) - (b.length - j)
}

fun sortItems(items: List<FsItem>, prefs: FolderPrefs): List<FsItem> {
    val cmp = Comparator<FsItem> { x, y ->
        if (prefs.foldersFirst && x.isFolder != y.isFolder) return@Comparator if (x.isFolder) -1 else 1
        val c = when (prefs.sortKey) {
            SortKey.NAME -> naturalCompare(x.name, y.name)
            SortKey.SIZE -> (x.size ?: -1L).compareTo(y.size ?: -1L)
            SortKey.DATE -> (x.modifiedAt ?: 0L).compareTo(y.modifiedAt ?: 0L)
            SortKey.TYPE -> {
                val t = x.extension.compareTo(y.extension)
                if (t != 0) t else naturalCompare(x.name, y.name)
            }
        }
        if (prefs.ascending) c else -c
    }
    return items.sortedWith(cmp)
}

fun filterItems(items: List<FsItem>, showHidden: Boolean, typeFilter: FileKind?): List<FsItem> =
    items.filter { (showHidden || (!it.isHidden && !it.name.startsWith("."))) && (typeFilter == null || it.kind == typeFilter || it.isFolder) }

/**
 * Returns error message or null if [name] is a valid new file/folder
 * name. Shared storage and removable volumes are FAT-like, so the
 * FAT rules (invalid characters : * ? " < > | \, trailing dot/space,
 * reserved names, 255-byte UTF-8 limit) apply to typed names
 * everywhere — a name Android would reject mid-operation is refused
 * up front with the reason. Case-only renames pass: callers exclude
 * the item's own current name from [existing].
 */
fun validateName(name: String, existing: Set<String>): String? {
    val n = name.trim()
    return when {
        n.isEmpty() -> "Name cannot be empty"
        n == "." || n == ".." -> "That name is reserved"
        n.contains('/') -> "Name cannot contain /"
        n.contains('\u0000') -> "Name contains an invalid character"
        else -> fatNameProblem(n)
            ?: if (existing.any { it.equals(n, ignoreCase = true) })
                "An item with this name already exists here" else null
    }
}

/** "report.pdf" -> "report (1).pdf", "archive.tar.gz" -> "archive.tar (1).gz", "README" -> "README (1)" */
fun keepBothName(name: String, existing: Set<String>): String {
    // Case-insensitive: FAT-like volumes cannot hold "A.txt" and "a.txt".
    fun taken(candidate: String) = existing.any { it.equals(candidate, ignoreCase = true) }
    if (!taken(name)) return name
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var i = 1
    while (true) {
        val candidate = "$base ($i)$ext"
        if (!taken(candidate)) return candidate
        i++
    }
}

fun formatSize(bytes: Long?): String {
    if (bytes == null) return "Unknown size"
    if (bytes < 0) return "Unknown size"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes.toDouble() / 1024
    var u = 0
    while (v >= 1024 && u < units.size - 1) { v /= 1024; u++ }
    return if (v >= 100) String.format(Locale.US, "%.0f %s", v, units[u])
           else String.format(Locale.US, "%.1f %s", v, units[u])
}

fun formatDate(millis: Long?): String {
    if (millis == null || millis <= 0) return "Unknown date"
    val now = System.currentTimeMillis()
    val day = 24L * 60 * 60 * 1000
    val fmt = when {
        now - millis < day && SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now)) ==
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(millis)) ->
            SimpleDateFormat("'Today' HH:mm", Locale.getDefault())
        now - millis < 2 * day -> SimpleDateFormat("'Yesterday' HH:mm", Locale.getDefault())
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault())
    }
    return fmt.format(Date(millis))
}

/** Long viewer date, one helper for every surface (skills P2):
 *  "Dec 28, 2026". Relative/Today rules live in formatDate. */
fun formatDateLong(millis: Long?): String =
    if (millis == null || millis <= 0) "Unknown date"
    else SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))

fun formatDateTime(millis: Long?): String =
    if (millis == null || millis <= 0) "Unknown"
    else SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(millis))

/** Compare dotted versions: returns >0 if a newer than b. "v1.2.0" == "1.2". */
fun compareVersions(a: String, b: String): Int {
    fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
        .substringBefore('-').split('.').map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    val pa = parts(a); val pb = parts(b)
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
        if (d != 0) return d
    }
    return 0
}

/**
 * Search filter used by local search (name/extension/type/size/date).
 * Date bounds are inclusive; an unknown modified date fails either
 * bound. [includeHidden] defaults true (the pre-v0.4.0 behaviour —
 * hidden filtering was the caller's job); set false to also exclude
 * hidden/dotfiles here.
 */
data class SearchFilter(
    val query: String = "",
    val kind: FileKind? = null,
    val minSize: Long? = null,
    val maxSize: Long? = null,
    val modifiedAfter: Long? = null,
    val modifiedBefore: Long? = null,
    val includeHidden: Boolean = true,
) {
    fun matches(item: FsItem): Boolean {
        if (!includeHidden && (item.isHidden || item.name.startsWith("."))) return false
        if (query.isNotBlank()) {
            val q = query.trim().lowercase(Locale.ROOT)
            val extQ = q.removePrefix(".")
            if (!item.name.lowercase(Locale.ROOT).contains(q) && item.extension != extQ) return false
        }
        if (kind != null && item.kind != kind) return false
        if (minSize != null && (item.size ?: 0) < minSize) return false
        if (maxSize != null && (item.size ?: Long.MAX_VALUE) > maxSize) return false
        if (modifiedAfter != null && (item.modifiedAt ?: 0) < modifiedAfter) return false
        if (modifiedBefore != null && (item.modifiedAt ?: Long.MAX_VALUE) > modifiedBefore) return false
        return true
    }
}

data class Bookmark(val placeId: String, val itemId: String, val label: String, val isFolder: Boolean, val addedAt: Long)
data class RecentItem(val placeId: String, val itemId: String, val name: String, val isFolder: Boolean, val openedAt: Long)

/** Device-recent merge: newest added first, duplicates across MediaStore
 *  collections (same name+size+added time) collapsed. Pure, unit-tested. */
fun mergeRecent(items: List<FsItem>, limit: Int): List<FsItem> =
    items.distinctBy { "${it.name}|${it.size}|${it.addedAt ?: it.modifiedAt}" }
        .sortedByDescending { it.addedAt ?: it.modifiedAt ?: 0L }
        .take(limit)

/** "Just now / 5 min ago / 2 hours ago / Yesterday / 3 days ago / date". */
fun formatRelative(millis: Long?, now: Long = System.currentTimeMillis()): String {
    if (millis == null || millis <= 0) return "Unknown time"
    val diff = now - millis
    val min = 60_000L; val hour = 60 * min; val day = 24 * hour
    return when {
        diff < min -> "Just now"
        diff < hour -> "${diff / min} min ago"
        diff < day -> "${diff / hour} hour${if (diff / hour == 1L) "" else "s"} ago"
        diff < 2 * day -> "Yesterday"
        diff < 7 * day -> "${diff / day} days ago"
        else -> formatDate(millis)
    }
}

/** Reference subtitle date: MM/DD/YYYY. */
fun formatRefDate(millis: Long?): String =
    if (millis == null || millis <= 0) "Unknown date"
    else SimpleDateFormat("MM/dd/yyyy", Locale.US).format(Date(millis))

/** Range select: ids between anchor and target inclusive (either
 *  direction); unknown anchor/target -> just target. Pure, tested. */
fun rangeSelectionIds(ids: List<String>, anchorId: String?, targetId: String): Set<String> {
    val a = ids.indexOf(anchorId); val b = ids.indexOf(targetId)
    if (a < 0 || b < 0) return setOf(targetId)
    return ids.subList(minOf(a, b), maxOf(a, b) + 1).toSet()
}

/** Album folder name from a bucket label: strip path separators and
 *  traversal so a bucket can never escape DCIM. Pure, tested. */
fun safeAlbumName(label: String): String =
    label.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().trim('.')
        .ifBlank { "FileSpace" }

