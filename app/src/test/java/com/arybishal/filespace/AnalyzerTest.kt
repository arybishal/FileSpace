package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** v0.1.8 analyser/clean-up + transfer history codec. Temp folders only. */
class AnalyzerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun duplicatesLargeOldApkEmptyAndKinds() {
        val root = tmp.newFolder("storage")
        val pics = File(root, "Pictures").apply { mkdir() }
        val payload = ByteArray(5000) { (it % 251).toByte() }
        File(pics, "a.jpg").writeBytes(payload)
        File(root, "b.jpg").writeBytes(payload) // exact duplicate
        // Same size, different content: partial hash must separate.
        File(root, "c.jpg").writeBytes(ByteArray(5000) { 7 })
        File(root, "song.mp3").writeBytes(ByteArray(3000) { 3 })
        val oldApk = File(root, "old.apk").apply { writeBytes(ByteArray(2000) { 1 }) }
        val now = System.currentTimeMillis()
        oldApk.setLastModified(now - 40L * 24 * 60 * 60 * 1000)
        File(root, "new.apk").writeBytes(ByteArray(2100) { 2 })
        File(root, "EmptyDir").mkdir()
        File(root, "big.bin").writeBytes(ByteArray(1024) { 9 }) // not large

        val r = analyzeStorage(listOf(root), now = now)
        assertFalse(r.cancelled)
        assertEquals(1, r.duplicates.size)
        assertEquals(2, r.duplicates[0].files.size)
        assertEquals(5000L, r.duplicates[0].reclaimable)
        assertEquals(listOf("old.apk"), r.oldApks.map { it.name })
        assertEquals(listOf("EmptyDir"), r.emptyFolders.map { it.name })
        assertTrue(r.largeFiles.isEmpty())
        assertEquals(5000L, r.largestFiles.first().size)
        val kinds = r.byKind.toMap()
        assertEquals(15000L, kinds["Images"])
        assertEquals(3000L, kinds["Audio"])
        assertTrue(r.topFolders.any { it.name == "Pictures" && it.size == 5000L })
    }

    @Test fun excludedBinAndCancellation() {
        val root = tmp.newFolder("storage2")
        val bin = File(root, "RecycleBin").apply { mkdir() }
        File(bin, "trashed.jpg").writeBytes(ByteArray(4000) { 5 })
        File(root, "kept.jpg").writeBytes(ByteArray(4000) { 5 })
        val r = analyzeStorage(listOf(root), excludePaths = setOf(bin.path))
        assertEquals(1, r.scannedFiles)
        assertTrue(r.duplicates.isEmpty()) // bin copy never counted

        val cancelled = analyzeStorage(listOf(root), isCancelled = { true })
        assertTrue(cancelled.cancelled)
    }

    @Test fun partialHashSeparatesSameSize() {
        val a = tmp.newFile("a.bin").apply { writeBytes(ByteArray(200_000) { 1 }) }
        val b = tmp.newFile("b.bin").apply {
            writeBytes(ByteArray(200_000) { 1 }.also { it[199_999] = 2 })
        }
        assertNotEquals(partialHash(a), partialHash(b))
        assertEquals(fullHash(a), fullHash(a))
        assertNotEquals(fullHash(a), fullHash(b))
    }

    @Test fun transferHistoryRoundTrip() {
        val records = listOf(
            TransferRecord("Copying", 1234L, "Copying: 1 done",
                listOf(OpItemResult("a\tb.txt", OpItemStatus.SUCCEEDED, "ok"))),
            TransferRecord("Deleting", 999L, "Deleting: 0 done, 1 cancelled",
                listOf(OpItemResult("x", OpItemStatus.CANCELLED)), cancelled = true),
        )
        val decoded = transferHistoryDecode(transferHistoryEncode(records))
        assertEquals(2, decoded.size)
        assertEquals("a\tb.txt", decoded[0].items[0].name)
        assertTrue(decoded[1].cancelled)
        assertTrue(transferHistoryDecode(null).isEmpty())
        assertTrue(transferHistoryDecode("garbage").isEmpty())
    }
}
