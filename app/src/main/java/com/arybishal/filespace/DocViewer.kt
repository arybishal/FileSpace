package com.arybishal.filespace

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * In-app document viewer (v0.4.1). No document library exists in
 * the offline mirror (no Apache POI / PDFBox), so OOXML
 * (DOCX/XLSX/PPTX) is parsed here directly: ZIP + XML text
 * extraction, bounded sizes, no fake rendering — layout, fonts,
 * images and charts are NOT reproduced; text, tables, sheets
 * and slides are shown faithfully as text. Legacy binary
 * DOC/XLS/PPT (OLE) cannot be parsed honestly without a
 * library and says so, with Open with as the route.
 */

data class DocSection(val title: String, val lines: List<String>)
data class ParsedDoc(val sections: List<DocSection>, val note: String? = null)

private const val MAX_DOC_BYTES = 20 * 1024 * 1024
private const val MAX_XML_BYTES = 16 * 1024 * 1024
private const val MAX_LINES = 20000

fun decodeXmlEntities(s: String): String = s
    .replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&apos;", "'")
    .replace(Regex("&#x([0-9a-fA-F]+);")) {
        it.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: "" }
    .replace(Regex("&#(\\d+);")) {
        it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: "" }
    .replace("&amp;", "&")

/** All <tag ...>text</tag> contents in document order. */
fun xmlTagTexts(xml: String, tag: String): List<String> =
    Regex("<$tag(?:\\s[^>]*)?>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL)
        .findAll(xml).map { decodeXmlEntities(it.groupValues[1]) }.toList()

private fun readZipEntries(bytes: ByteArray, wanted: (String) -> Boolean):
    Map<String, String> {
    val out = LinkedHashMap<String, String>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entry = zip.nextEntry
        var count = 0
        while (entry != null && count < 2000) {
            count++
            if (!entry.isDirectory && wanted(entry.name)) {
                val data = readBounded(zip, MAX_XML_BYTES)
                out[entry.name] = data.bytes.toString(Charsets.UTF_8)
            }
            entry = zip.nextEntry
        }
    }
    return out
}

fun parseDocx(bytes: ByteArray): ParsedDoc {
    val parts = readZipEntries(bytes) { it == "word/document.xml" }
    val xml = parts["word/document.xml"]
        ?: return ParsedDoc(emptyList(), "No document body found in this DOCX.")
    val lines = mutableListOf<String>()
    // Sequential scan: paragraphs, table start/end and row ends
    // in document order; table rows become "cell | cell" lines.
    val rowCells = mutableListOf<String>()
    var inTable = false
    val events = Regex(
        "<w:tbl>|</w:tbl>|</w:tr>|<w:p(?:\\s[^>]*)?>(.*?)</w:p>",
        RegexOption.DOT_MATCHES_ALL).findAll(xml)
    for (e in events) {
        when {
            e.value == "<w:tbl>" -> inTable = true
            e.value == "</w:tbl>" -> {
                if (rowCells.isNotEmpty()) {
                    lines.add(rowCells.joinToString(" | ")); rowCells.clear() }
                inTable = false
            }
            e.value == "</w:tr>" -> {
                if (rowCells.isNotEmpty()) {
                    lines.add(rowCells.joinToString(" | ")); rowCells.clear() }
            }
            else -> {
                val pXml = e.groupValues[1]
                val text = buildString {
                    for (t in Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>|<w:tab\\s*/>|<w:br\\s*/>",
                        RegexOption.DOT_MATCHES_ALL).findAll(pXml)) {
                        when {
                            t.value.startsWith("<w:tab") -> append('\t')
                            t.value.startsWith("<w:br") -> append('\n')
                            else -> append(decodeXmlEntities(t.groupValues[1]))
                        }
                    }
                }
                val style = Regex("w:val=\"(Heading\\d|Title)\"").find(pXml)
                    ?.groupValues?.get(1)
                val line = if (style != null && text.isNotBlank())
                    "## $text" else text
                if (inTable) rowCells.add(line) else lines.add(line)
            }
        }
        if (lines.size >= MAX_LINES) break
    }
    if (rowCells.isNotEmpty()) lines.add(rowCells.joinToString(" | "))
    return ParsedDoc(listOf(DocSection("Document",
        lines.ifEmpty { listOf("(no text)") })),
        "Text view: layout, fonts and images are not reproduced.")
}

fun parseXlsx(bytes: ByteArray): ParsedDoc {
    val parts = readZipEntries(bytes) {
        it == "xl/sharedStrings.xml" || it == "xl/workbook.xml" ||
            Regex("xl/worksheets/sheet\\d+\\.xml").matches(it)
    }
    val shared = parts["xl/sharedStrings.xml"]?.let { xml ->
        Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .map { si -> xmlTagTexts(si.groupValues[1], "t").joinToString("") }
            .toList()
    } ?: emptyList()
    val sheetNames = parts["xl/workbook.xml"]?.let { xml ->
        Regex("<sheet[^>]*name=\"([^\"]*)\"").findAll(xml)
            .map { decodeXmlEntities(it.groupValues[1]) }.toList()
    } ?: emptyList()
    val sheetFiles = parts.keys
        .filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }
        .sortedBy { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    if (sheetFiles.isEmpty())
        return ParsedDoc(emptyList(), "No sheets found in this XLSX.")
    val sections = sheetFiles.mapIndexed { idx, path ->
        val xml = parts[path] ?: ""
        val lines = mutableListOf<String>()
        for (row in Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)) {
            val cells = mutableListOf<String>()
            for (c in Regex("<c\\s([^>]*)>(.*?)</c>|<c\\s([^>]*)/>",
                RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1])) {
                val attrs = c.groupValues[1].ifEmpty { c.groupValues[3] }
                val inner = c.groupValues[2]
                val type = Regex("t=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1)
                val v = xmlTagTexts(inner, "v").firstOrNull()
                val value = when (type) {
                    "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                    "inlineStr" -> xmlTagTexts(inner, "t").joinToString("")
                    "str" -> v ?: ""
                    "b" -> if (v == "1") "TRUE" else "FALSE"
                    else -> v ?: xmlTagTexts(inner, "t").joinToString("")
                }
                cells.add(value)
            }
            lines.add(cells.joinToString(" | "))
            if (lines.size >= MAX_LINES) break
        }
        DocSection(sheetNames.getOrNull(idx) ?: "Sheet ${idx + 1}",
            lines.ifEmpty { listOf("(empty sheet)") })
    }
    return ParsedDoc(sections,
        "Values view: formatting and charts are not reproduced.")
}

fun parsePptx(bytes: ByteArray): ParsedDoc {
    val parts = readZipEntries(bytes) {
        Regex("ppt/slides/slide\\d+\\.xml").matches(it)
    }
    val slides = parts.keys.sortedBy {
        it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    if (slides.isEmpty())
        return ParsedDoc(emptyList(), "No slides found in this PPTX.")
    val sections = slides.mapIndexed { idx, path ->
        val xml = parts[path] ?: ""
        val lines = Regex("<a:p>(.*?)</a:p>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)
            .map { p -> xmlTagTexts(p.groupValues[1], "a:t").joinToString("") }
            .filter { it.isNotBlank() }.toList()
        DocSection("Slide ${idx + 1}", lines.ifEmpty { listOf("(no text)") })
    }
    return ParsedDoc(sections,
        "Text view: slide design and images are not reproduced.")
}

fun parseCsv(text: String): ParsedDoc {
    val rows = mutableListOf<List<String>>()
    var field = StringBuilder(); var row = mutableListOf<String>()
    var inQuotes = false; var i = 0
    val delim = if (text.lineSequence().firstOrNull()?.contains('\t') == true)
        '\t' else ','
    while (i < text.length && rows.size < MAX_LINES) {
        val c = text[i]
        when {
            inQuotes && c == '"' && text.getOrNull(i + 1) == '"' -> {
                field.append('"'); i++ }
            c == '"' -> inQuotes = !inQuotes
            !inQuotes && c == delim -> { row.add(field.toString()); field = StringBuilder() }
            !inQuotes && (c == '\n' || c == '\r') -> {
                if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                row.add(field.toString()); field = StringBuilder()
                rows.add(row); row = mutableListOf()
            }
            else -> field.append(c)
        }
        i++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) {
        row.add(field.toString()); rows.add(row)
    }
    return ParsedDoc(listOf(DocSection("Table",
        rows.map { it.joinToString(" | ") }.ifEmpty { listOf("(empty)") })))
}

fun parseRtf(text: String): ParsedDoc {
    var s = text
    s = s.replace(Regex("\\\\'([0-9a-fA-F]{2})")) {
        it.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: "" }
    s = s.replace(Regex("\\\\par\\b"), "\n")
        .replace(Regex("\\\\tab\\b"), "\t")
        .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "")
        .replace(Regex("[{}]"), "")
        .replace(Regex("\\\\[^a-zA-Z]"), "")
    val lines = s.lines().map { it.trim() }.filter { it.isNotEmpty() }
    return ParsedDoc(listOf(DocSection("Document",
        lines.ifEmpty { listOf("(no text)") })),
        "Text view: RTF formatting is not reproduced.")
}

fun parseHtml(text: String): ParsedDoc {
    var s = text
        .replace(Regex("(?is)<script.*?</script>"), "")
        .replace(Regex("(?is)<style.*?</style>"), "")
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("(?i)</(p|div|h[1-6]|li|tr)>"), "\n")
        .replace(Regex("(?i)</t[dh]>"), " | ")
        .replace(Regex("<[^>]+>"), "")
    s = decodeXmlEntities(s).replace("&nbsp;", " ")
    val lines = s.lines().map { it.trim() }.filter { it.isNotEmpty() }
    return ParsedDoc(listOf(DocSection("Page",
        lines.ifEmpty { listOf("(no text)") })),
        "Text view: page layout is not reproduced.")
}

fun parsePlainText(text: String): ParsedDoc =
    ParsedDoc(listOf(DocSection("Text",
        text.lines().take(MAX_LINES).ifEmpty { listOf("(empty)") })))

fun isOleBinary(bytes: ByteArray): Boolean =
    bytes.size >= 8 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
        bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()

fun parseDocument(name: String, bytes: ByteArray): ParsedDoc {
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext in setOf("doc", "xls", "ppt") || isOleBinary(bytes)) {
        return ParsedDoc(emptyList(),
            "Legacy ${ext.uppercase()} (old binary Office format) cannot be " +
            "rendered in FileSpace yet — no parser library is available " +
            "offline. Use Open with, or save it as " +
            when (ext) { "doc" -> "DOCX"; "xls" -> "XLSX"; else -> "PPTX" } +
            " to view it here.")
    }
    return try {
        when (ext) {
            "docx", "odt" -> parseDocx(bytes)
            "xlsx", "ods" -> parseXlsx(bytes)
            "pptx", "odp" -> parsePptx(bytes)
            "csv", "tsv" -> parseCsv(bytes.toString(Charsets.UTF_8))
            "rtf" -> parseRtf(bytes.toString(Charsets.UTF_8))
            "html", "htm" -> parseHtml(bytes.toString(Charsets.UTF_8))
            else -> parsePlainText(bytes.toString(Charsets.UTF_8))
        }
    } catch (e: Exception) {
        ParsedDoc(emptyList(),
            "This document could not be parsed here (${e.message}). Try Open with.")
    }
}

/** Fullscreen document viewer: pinch-zoom text size, pan by
 *  scrolling, section (sheet/slide) navigation, search with
 *  match count + highlight. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DocumentPreview(item: FsItem) {
    val context = LocalContext.current
    var doc by remember(item.id) { mutableStateOf<ParsedDoc?>(null) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var section by remember(item.id) { mutableStateOf(0) }
    var zoom by remember(item.id) { mutableStateOf(1f) }
    var query by remember(item.id) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.id) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val input: InputStream = FileEngine.openInput(context, item)
                    ?: error("Cannot open file")
                val read = input.use { readBounded(it, MAX_DOC_BYTES) }
                if (read.truncated) error("File is larger than 20 MB — " +
                    "too large to view here. Use Open with.")
                parseDocument(item.name, read.bytes)
            }
        }
        result.onSuccess { doc = it }
            .onFailure { error = it.message ?: "Could not open this document." }
    }
    val transform = rememberTransformableState { zoomChange, _, _ ->
        zoom = (zoom * zoomChange).coerceIn(0.6f, 3f)
    }
    Column(Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)) {
        val d = doc
        when {
            error != null -> Text(error!!, modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium)
            d == null -> Box(Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center) {
                CircularProgressIndicator() }
            d.sections.isEmpty() -> Text(d.note ?: "Nothing to show.",
                modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium)
            else -> {
                val current = d.sections[section.coerceIn(0, d.sections.lastIndex)]
                val matches = if (query.isBlank()) 0 else current.lines.sumOf {
                    it.lowercase().split(query.lowercase()).size - 1 }
                // Search + zoom front controls.
                Row(Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text("Search in document") },
                        leadingIcon = { Icon(FsIcons.Search, null) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    OutlinedButton(onClick = { zoom = (zoom - 0.2f).coerceAtLeast(0.6f) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("−") }
                    Text("${(zoom * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { zoom = (zoom + 0.2f).coerceAtMost(3f) },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("+") }
                }
                if (query.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("$matches match(es) in ${current.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val idx = current.lines.indexOfFirst {
                                it.contains(query, ignoreCase = true) }
                            if (idx >= 0) scope.launch {
                                listState.animateScrollToItem(idx) }
                        }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("First match") }
                    }
                }
                if (d.sections.size > 1) {
                    Row(Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        d.sections.forEachIndexed { idx, sec ->
                            FilterChip(selected = idx == section,
                                onClick = { section = idx },
                                label = { Text(sec.title, maxLines = 1,
                                    softWrap = false) })
                        }
                    }
                }
                d.note?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                }
                val hScroll = rememberScrollState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .transformable(transform, canPan = { false })
                        .horizontalScroll(hScroll)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    itemsIndexed(current.lines) { _, line ->
                        val heading = line.startsWith("## ")
                        val shown = if (heading) line.drop(3) else line
                        Text(
                            text = if (query.isBlank()) buildAnnotatedString {
                                append(shown) }
                            else buildAnnotatedString {
                                var rest = shown
                                while (true) {
                                    val at = rest.indexOf(query, ignoreCase = true)
                                    if (at < 0) { append(rest); break }
                                    append(rest.substring(0, at))
                                    withStyle(SpanStyle(
                                        background = Color(0xFFFFE082),
                                        fontWeight = FontWeight.Bold)) {
                                        append(rest.substring(at, at + query.length)) }
                                    rest = rest.substring(at + query.length)
                                }
                            },
                            fontSize = (if (heading) 18 else 14).sp * zoom,
                            fontWeight = if (heading) FontWeight.Bold
                                else FontWeight.Normal,
                            fontFamily = if (shown.contains(" | "))
                                FontFamily.Monospace else FontFamily.Default,
                            modifier = Modifier.padding(vertical = 2.dp)
                                .widthIn(min = 320.dp),
                        )
                    }
                }
                // Section navigation.
                if (d.sections.size > 1) {
                    Row(Modifier.fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { section = (section - 1).coerceAtLeast(0) },
                            enabled = section > 0,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Previous") }
                        Text("${current.title} · ${section + 1} / ${d.sections.size}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        TextButton(
                            onClick = { section = (section + 1)
                                .coerceAtMost(d.sections.lastIndex) },
                            enabled = section < d.sections.lastIndex,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Next") }
                    }
                }
            }
        }
    }
}
