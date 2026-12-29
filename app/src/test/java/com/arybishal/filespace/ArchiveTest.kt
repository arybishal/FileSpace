package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveTest {
    private fun tempDir(): File = Files.createTempDirectory("fs-zip-test").toFile()

    @Test fun zipSlipBlocked() {
        val dest = tempDir()
        assertNull(safeZipTarget(dest, "../evil.txt"))
        assertNull(safeZipTarget(dest, "a/../../evil.txt"))
        assertNull(safeZipTarget(dest, "/etc/passwd"))
        assertNotNull(safeZipTarget(dest, "a/b.txt"))
        assertNotNull(safeZipTarget(dest, "file.txt"))
    }

    @Test fun zipBombLimits() {
        assertNotNull(zipBombProblem((1..10001).map {
            ZipEntryInfo("f$it", 1, 1, false) }))
        assertNotNull(zipBombProblem(listOf(
            ZipEntryInfo("big", 3L * 1024 * 1024 * 1024, 1024, false))))
        assertNotNull(zipBombProblem(listOf(
            ZipEntryInfo("ratio", 200L * 1024 * 1024, 1024, false))))
        assertNull(zipBombProblem(listOf(
            ZipEntryInfo("ok.txt", 1000, 500, false))))
    }

    @Test fun compressExtractRoundtrip() {
        val src = tempDir()
        File(src, "hello.txt").writeText("hello filespace")
        val sub = File(src, "sub").apply { mkdirs() }
        File(sub, "note.md").writeText("# note")
        val zipFile = File(tempDir(), "out.zip")
        // compress() needs Context only for content:// items; path
        // items never touch it, so a null-cast via mock is avoided by
        // using the engine's file path through a fake: use reflection
        // free approach — build zip manually then extract via engine.
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("hello.txt"))
            zip.write("hello filespace".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("sub/note.md"))
            zip.write("# note".toByteArray()); zip.closeEntry()
        }
        val entries = ArchiveEngine.listEntries { zipFile.inputStream() }
        assertEquals(2, entries.size)
        val dest = tempDir()
        val written = ArchiveEngine.extract({ zipFile.inputStream() }, dest)
        assertEquals(2, written)
        assertEquals("hello filespace", File(dest, "hello.txt").readText())
        assertEquals("# note", File(dest, "sub/note.md").readText())
        // Extract again: keep-both, no silent overwrite.
        ArchiveEngine.extract({ zipFile.inputStream() }, dest)
        assertTrue(File(dest, "hello (1).txt").exists())
    }

    @Test fun extractOnlySelectedEntries() {
        val zipFile = File(tempDir(), "sel.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("a.txt")); zip.write("a".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("b.txt")); zip.write("b".toByteArray()); zip.closeEntry()
        }
        val dest = tempDir()
        val n = ArchiveEngine.extract({ zipFile.inputStream() }, dest,
            onlyNames = setOf("b.txt"))
        assertTrue(n == 1)
        assertFalse(File(dest, "a.txt").exists())
        assertTrue(File(dest, "b.txt").exists())
    }

    @Test fun slipEntryExtractRefused() {
        val zipFile = File(tempDir(), "evil.zip")
        ZipOutputStream(zipFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("x".toByteArray()); zip.closeEntry()
        }
        val dest = tempDir()
        try {
            ArchiveEngine.extract({ zipFile.inputStream() }, dest)
            fail("zip-slip must be refused")
        } catch (e: ArchiveException) {
            assertTrue(e.message!!.contains("zip-slip"))
        }
        assertFalse(File(dest.parentFile, "evil.txt").exists())
    }
}
