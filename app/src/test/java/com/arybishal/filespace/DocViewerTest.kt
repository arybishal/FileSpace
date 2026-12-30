package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocViewerTest {
    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, body) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun docxParagraphsHeadingTable() {
        val bytes = zipOf("word/document.xml" to """
            <w:document><w:body>
            <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
              <w:r><w:t>Report &amp; Plan</w:t></w:r></w:p>
            <w:p><w:r><w:t>Hello </w:t></w:r><w:r><w:t>world</w:t></w:r></w:p>
            <w:tbl><w:tr>
              <w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc>
              <w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc>
            </w:tr></w:tbl>
            </w:body></w:document>""".trimIndent())
        val doc = parseDocument("a.docx", bytes)
        val lines = doc.sections.single().lines
        assertTrue(lines.contains("## Report & Plan"))
        assertTrue(lines.contains("Hello world"))
        assertTrue(lines.any { it.contains("A1") && it.contains("B1") })
    }

    @Test fun xlsxSharedStringsAndSheets() {
        val bytes = zipOf(
            "xl/workbook.xml" to
                """<workbook><sheets><sheet name="Sales" sheetId="1"/>
                   <sheet name="Costs" sheetId="2"/></sheets></workbook>""",
            "xl/sharedStrings.xml" to
                "<sst><si><t>Apple</t></si><si><t>Banana</t></si></sst>",
            "xl/worksheets/sheet1.xml" to
                """<worksheet><sheetData>
                   <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"><v>42</v></c></row>
                   <row r="2"><c r="A2" t="s"><v>1</v></c><c r="B2" t="b"><v>1</v></c></row>
                   </sheetData></worksheet>""",
            "xl/worksheets/sheet2.xml" to
                """<worksheet><sheetData>
                   <row r="1"><c r="A1" t="inlineStr"><is><t>Rent</t></is></c>
                   <c r="B1"><f>SUM(B2:B3)</f><v>900</v></c></row>
                   </sheetData></worksheet>""",
        )
        val doc = parseDocument("a.xlsx", bytes)
        assertEquals(listOf("Sales", "Costs"), doc.sections.map { it.title })
        assertTrue(doc.sections[0].lines.contains("Apple | 42"))
        assertTrue(doc.sections[0].lines.contains("Banana | TRUE"))
        assertTrue(doc.sections[1].lines.contains("Rent | 900"))
    }

    @Test fun pptxSlidesInOrder() {
        val bytes = zipOf(
            "ppt/slides/slide2.xml" to
                "<p:sld><a:p><a:r><a:t>Second</a:t></a:r></a:p></p:sld>",
            "ppt/slides/slide1.xml" to
                """<p:sld><a:p><a:r><a:t>Title</a:t></a:r></a:p>
                   <a:p><a:r><a:t>Bullet one</a:t></a:r></a:p></p:sld>""",
        )
        val doc = parseDocument("a.pptx", bytes)
        assertEquals(listOf("Slide 1", "Slide 2"), doc.sections.map { it.title })
        assertEquals(listOf("Title", "Bullet one"), doc.sections[0].lines)
        assertEquals(listOf("Second"), doc.sections[1].lines)
    }

    @Test fun csvQuotedFields() {
        val doc = parseDocument("a.csv",
            "name,note\n\"Ram, Bahadur\",\"said \"\"hi\"\"\"\n".toByteArray())
        val lines = doc.sections.single().lines
        assertTrue(lines.contains("name | note"))
        assertTrue(lines.contains("Ram, Bahadur | said \"hi\""))
    }

    @Test fun rtfAndHtmlText() {
        val rtf = parseDocument("a.rtf",
            """{\rtf1\ansi Hello\par World}""".toByteArray())
        assertTrue(rtf.sections.single().lines.any { it.contains("Hello") })
        assertTrue(rtf.sections.single().lines.any { it.contains("World") })
        val html = parseDocument("a.html",
            ("<html><body><h1>Hi &amp; bye</h1><p>One</p>" +
                "<script>evil()</script></body></html>").toByteArray())
        val lines = html.sections.single().lines
        assertTrue(lines.contains("Hi & bye"))
        assertTrue(lines.contains("One"))
        assertFalse(lines.any { it.contains("evil") })
    }

    @Test fun legacyOleHonestUnsupported() {
        val ole = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0, 0, 0, 0, 1, 2, 3)
        val doc = parseDocument("old.doc", ole)
        assertTrue(doc.sections.isEmpty())
        assertTrue(doc.note!!.contains("Legacy DOC"))
        assertTrue(doc.note!!.contains("DOCX"))
    }

    @Test fun plainTextAndMd() {
        val doc = parseDocument("a.md", "# Title\nline".toByteArray())
        assertEquals(listOf("# Title", "line"), doc.sections.single().lines)
    }
}
