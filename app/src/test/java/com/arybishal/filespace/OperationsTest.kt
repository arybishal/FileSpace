package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Batch B (v0.1.5) operation-engine tests. Destructive cases run
 * only inside JUnit TemporaryFolder — never real user folders.
 */
class OperationsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(dir: File, name: String, bytes: Int = 100, modified: Long? = null): File {
        val f = File(dir, name)
        f.parentFile?.mkdirs()
        f.writeBytes(ByteArray(bytes) { (it % 251).toByte() })
        if (modified != null) assertTrue(f.setLastModified(modified))
        return f
    }

    // ----- Progress maths -----

    @Test fun percentAndSpeedAndEta() {
        assertEquals(25, progressPercent(250, 1000))
        assertEquals(100, progressPercent(2000, 1000))
        assertNull(progressPercent(10, 0))
        assertEquals(0L, progressSpeed(1000, 0, 100)) // too early to claim
        assertEquals(1000L, progressSpeed(2000, 0, 2000))
        assertEquals(3L, progressEtaSeconds(1000, 4000, 1000))
        assertNull(progressEtaSeconds(4000, 4000, 1000))
        val p = OpProgress("Copying", 500, 1000, "a.bin", 1, 4, 0, 1000)
        assertEquals(50, p.percent)
        assertEquals(3, p.remainingItems)
    }

    // ----- Report aggregation: one failure does not abort -----

    @Test fun reportAggregatesPerItem() {
        val report = OpReport("Copying", listOf(
            OpItemResult("a", OpItemStatus.SUCCEEDED),
            OpItemResult("b", OpItemStatus.FAILED, "permission denied"),
            OpItemResult("c", OpItemStatus.SKIPPED, "already exists"),
            OpItemResult("d", OpItemStatus.CANCELLED, "cancelled"),
        ), cancelled = true)
        assertEquals(1, report.succeeded)
        assertEquals(1, report.failed)
        assertEquals(1, report.skipped)
        assertEquals(1, report.cancelledCount)
        assertTrue(report.needsReport)
        assertTrue(report.summaryLine().contains("1 failed"))
        assertFalse(OpReport("Copying",
            listOf(OpItemResult("a", OpItemStatus.SUCCEEDED))).needsReport)
    }

    // ----- Cancel mid-copy cleans partial, keeps old destination -----

    @Test fun cancelMidCopyCleansPartial() {
        val dest = tmp.newFolder("dest")
        var checks = 0
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream(ByteArray(500_000)) },
            destDir = dest, targetName = "big.bin", expectedBytes = 500_000,
            replace = false, isCancelled = { ++checks > 3 })
        assertFalse(outcome.ok)
        assertTrue(outcome.error!!.startsWith("Cancelled"))
        assertFalse(File(dest, "big.bin").exists())
        assertEquals(0, dest.listFiles()!!.size) // no temp partial left
    }

    @Test fun cancelBetweenItemsAndInsideTree() {
        val src = tmp.newFolder("src")
        file(src, "a.txt", 10); file(src, "sub/b.txt", 10)
        val dest = tmp.newFolder("dest2")
        var n = 0
        val outcome = copyTreeViaTemp(src, dest, "copy", replace = false,
            isCancelled = { ++n > 2 })
        assertFalse(outcome.ok)
        assertFalse(File(dest, "copy").exists())
        assertEquals(0, dest.listFiles()!!.size)
        assertTrue(File(src, "a.txt").exists()) // source untouched
    }

    @Test fun cancelDeleteTreeReportsPartial() {
        val dir = tmp.newFolder("del")
        repeat(5) { file(dir, "f$it.txt", 10) }
        var n = 0
        val outcome = deleteTreeCancellable(dir, isCancelled = { ++n > 3 })
        assertTrue(outcome.cancelled)
        assertFalse(outcome.deleted)
        assertTrue(dir.exists()) // remainder kept, reported partial
    }

    // ----- Date preservation -----

    @Test fun copyPreservesModifiedDate() {
        val srcDir = tmp.newFolder("dates-src")
        val whenMs = 1_600_000_000_000L
        val src = file(srcDir, "old.txt", 50, whenMs)
        val dest = tmp.newFolder("dates-dest")
        val outcome = copyStreamViaTemp(
            openInput = { src.inputStream() }, destDir = dest,
            targetName = "old.txt", expectedBytes = 50, replace = false,
            sourceModifiedAt = src.lastModified())
        assertTrue(outcome.ok)
        assertEquals(whenMs, File(dest, "old.txt").lastModified())
    }

    @Test fun treeCopyPreservesFileAndFolderDates() {
        val src = tmp.newFolder("tree-src")
        val fileWhen = 1_500_000_000_000L
        val dirWhen = 1_550_000_000_000L
        file(src, "sub/inner.txt", 20, fileWhen)
        assertTrue(File(src, "sub").setLastModified(dirWhen))
        assertTrue(src.setLastModified(dirWhen))
        val dest = tmp.newFolder("tree-dest")
        val outcome = copyTreeViaTemp(src, dest, "tree", replace = false)
        assertTrue(outcome.ok)
        assertEquals(fileWhen, File(dest, "tree/sub/inner.txt").lastModified())
        assertEquals(dirWhen, File(dest, "tree/sub").lastModified())
        assertEquals(dirWhen, File(dest, "tree").lastModified())
    }

    @Test fun preserveModifiedRejectsBadInput() {
        val f = file(tmp.root, "x.txt", 1)
        assertFalse(preserveModified(f, null))
        assertFalse(preserveModified(f, 0))
        assertFalse(preserveModified(File(tmp.root, "missing"), 1234))
    }

    // ----- Cross-volume move: copy, verify size, then delete -----

    @Test fun crossVolumeMoveVerifyThenDelete() {
        val srcDir = tmp.newFolder("vol-a")
        val destDir = tmp.newFolder("vol-b")
        val src = file(srcDir, "movie.bin", 4096, 1_600_000_000_000L)
        val expected = treeSizeOf(src).totalBytes
        val outcome = copyStreamViaTemp(
            openInput = { src.inputStream() }, destDir = destDir,
            targetName = "movie.bin", expectedBytes = expected, replace = false,
            sourceModifiedAt = src.lastModified())
        assertTrue(outcome.ok)
        val destFile = File(destDir, "movie.bin")
        assertNull(moveVerifyError(expected, treeSizeOf(destFile).totalBytes, destFile.exists()))
        assertTrue(src.delete()) // only after verification
        assertEquals(1_600_000_000_000L, destFile.lastModified())
    }

    @Test fun moveVerifyRejectsMismatchAndMissing() {
        assertNotNull(moveVerifyError(100, 90, true))
        assertNotNull(moveVerifyError(100, null, false))
        assertNull(moveVerifyError(100, 100, true))
        assertNull(moveVerifyError(null, 100, true))
    }

    @Test fun failedCrossVolumeCopyKeepsSource() {
        val srcDir = tmp.newFolder("vol-c")
        val destDir = tmp.newFolder("vol-d")
        val src = file(srcDir, "keep.bin", 1000)
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream(ByteArray(10)) }, // truncated
            destDir = destDir, targetName = "keep.bin",
            expectedBytes = 1000, replace = false)
        assertFalse(outcome.ok)
        assertTrue(src.exists())
        assertFalse(File(destDir, "keep.bin").exists())
    }

    // ----- Journal codec + recovery -----

    @Test fun journalRoundTripWithHostileNames() {
        val journal = OperationJournal("Copying\tweird", 12345, listOf(
            JournalItem("a\tb\nc.txt", "/src/a\tb", "/dest/a b", JournalItemStatus.DONE),
            JournalItem("emoji-🎬.mp4", "content://x/1", "/dest/e", JournalItemStatus.IN_PROGRESS),
            JournalItem("later.txt", "/src/later", "/dest/later"),
        ))
        val decoded = journalDecode(journalEncode(journal))
        assertEquals(journal, decoded)
        assertNull(journalDecode(null))
        assertNull(journalDecode("garbage"))
        assertNull(journalDecode(""))
    }

    @Test fun journalRecoveryReportStates() {
        val journal = OperationJournal("Moving", 1000, listOf(
            JournalItem("done.txt", "/a/done", "/b/done", JournalItemStatus.DONE),
            JournalItem("bad.txt", "/a/bad", "/b/bad", JournalItemStatus.FAILED, "denied"),
            JournalItem("mid.txt", "/a/mid", "/b/mid", JournalItemStatus.IN_PROGRESS),
            JournalItem("never.txt", "/a/never", "/b/never", JournalItemStatus.PLANNED),
        ))
        val report = journalRecoveryReport(journal, listOf("Removed partial x"))
        assertEquals(1, report.succeeded)
        assertEquals(1, report.failed)
        assertEquals(1, report.unknown)
        assertEquals(1, report.skipped)
        assertTrue(report.title.startsWith("Stopped:"))
        assertTrue(report.items[2].reason!!.contains("/b/mid"))
        assertTrue(report.notes.any { it.contains("Removed partial") })
        assertTrue(report.needsReport)
    }

    @Test fun journalItemUpdatesByActiveName() {
        var journal = OperationJournal("Copying", 0, listOf(
            JournalItem("a", "/s/a", "/d/a"),
            JournalItem("a", "/s2/a", "/d2/a"),
        ))
        journal = journal.withItem(journal.indexOfActive("a"), JournalItemStatus.DONE)
        assertEquals(JournalItemStatus.DONE, journal.items[0].status)
        assertEquals(1, journal.indexOfActive("a")) // second same-name item next
    }

    @Test fun cleanJournalPartialsRemovesTempKeepsBackup() {
        val dest = tmp.newFolder("partial-dest")
        file(dest, TEMP_PREFIX + "abc.tmp", 10)
        file(dest, BACKUP_PREFIX + "old.tmp", 10)
        file(dest, "real.txt", 10)
        val journal = OperationJournal("Copying", 0, listOf(
            JournalItem("x.txt", "/s/x.txt", File(dest, "x.txt").absolutePath,
                JournalItemStatus.IN_PROGRESS)))
        val notes = cleanJournalPartials(journalPartialDirs(journal))
        assertFalse(File(dest, TEMP_PREFIX + "abc.tmp").exists())
        assertTrue(File(dest, BACKUP_PREFIX + "old.tmp").exists()) // named, not deleted
        assertTrue(File(dest, "real.txt").exists())
        assertEquals(2, notes.size)
    }

    // ----- Trash orphan reconciliation -----

    @Test fun trashOrphansExcludeIndexAndTemp() {
        val orphans = trashOrphanStoredNames(
            indexedStoredNames = setOf("111_abc_known.txt"),
            binFileNames = listOf(".nomedia", ".trash-index.json", ".trash-index.tmp",
                "111_abc_known.txt", "222_def_lost photo.jpg",
                TEMP_PREFIX + "x.tmp"))
        assertEquals(listOf("222_def_lost photo.jpg"), orphans)
        assertEquals("lost photo.jpg", recoveredTrashName("222_def_lost photo.jpg"))
        assertEquals("plain.txt", recoveredTrashName("plain.txt"))
        assertEquals("a_b.txt", recoveredTrashName("123_xy_a_b.txt"))
    }

    // ----- MediaStore scan selection -----

    @Test fun scannablePathRules() {
        assertTrue(isScannablePath("/storage/emulated/0/DCIM/photo.jpg"))
        assertFalse(isScannablePath("/storage/emulated/0/DCIM/" + TEMP_PREFIX + "x.tmp"))
        assertFalse(isScannablePath("/data/app/RecycleBin/123_x_photo.jpg"))
        assertFalse(isScannablePath("content://media/1"))
    }
}
