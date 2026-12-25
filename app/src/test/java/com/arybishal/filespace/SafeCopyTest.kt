package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Batch A (v0.1.4) file-operation safety tests. Every destructive
 * operation runs inside a JUnit TemporaryFolder dedicated test
 * directory — never real user files.
 */
class SafeCopyTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun dir(parent: File, name: String): File =
        File(parent, name).apply { mkdirs() }

    private fun file(parent: File, name: String, content: String): File =
        File(parent, name).apply { parentFile?.mkdirs(); writeText(content) }

    private fun tempLeftovers(dir: File): List<String> =
        dir.listFiles()?.filter { it.name.startsWith(TEMP_PREFIX) || it.name.startsWith(BACKUP_PREFIX) }
            ?.map { it.name } ?: emptyList()

    // ---- Folder into itself / descendant ----

    @Test fun descendantCheckIsSeparatorAware() {
        val a = dir(tmp.root, "a"); val b = dir(a, "b"); val bc = dir(tmp.root, "a-bc")
        assertTrue(isSameOrDescendantDir(a, a))
        assertTrue(isSameOrDescendantDir(a, b))
        assertTrue(isSameOrDescendantDir(a, dir(b, "deep")))
        assertFalse(isSameOrDescendantDir(a, bc))
        assertFalse(isSameOrDescendantDir(b, a))
        assertFalse(isSameOrDescendantDir(a, tmp.root))
    }

    @Test fun copyFolderIntoItselfBlockedAndSourceIntact() {
        val src = dir(tmp.root, "Photos")
        file(src, "one.txt", "one")
        val sub = dir(src, "2026")
        val outcome = copyTreeViaTemp(src, sub, "Photos", replace = false)
        assertFalse(outcome.ok)
        assertTrue(outcome.error!!.contains("into itself"))
        // No nested copy was created; source untouched.
        assertFalse(File(sub, "Photos").exists())
        assertEquals("one", File(src, "one.txt").readText())
        assertTrue(tempLeftovers(sub).isEmpty())
    }

    @Test fun safDescendantCheckFromDocumentIds() {
        val src = "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2FPhotos"
        val inside = "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2FPhotos%2F2026"
        val sibling = "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2FPhotos2"
        val treeRoot = "content://com.android.externalstorage.documents/tree/primary%3ADownload"
        assertTrue(safIsSameOrDescendant(src, src))
        assertTrue(safIsSameOrDescendant(src, inside))
        assertFalse(safIsSameOrDescendant(src, sibling))
        assertFalse(safIsSameOrDescendant(src, treeRoot))
        assertEquals("primary:Download", safDocumentId(treeRoot))
        // Different provider: ancestry unprovable, not claimed.
        assertFalse(safIsSameOrDescendant(src,
            "content://com.example.provider/tree/primary%3ADownload%2FPhotos%2F2026"))
        assertTrue(safIsSameFolder(treeRoot, treeRoot))
        assertFalse(safIsSameFolder(treeRoot, src))
    }

    @Test fun pasteDecisionsSameFolder() {
        assertEquals(PasteDecision.BLOCK_INTO_ITSELF,
            pasteDecision(isFolder = true, move = false, destIsSelfOrDescendant = true, destIsSameFolder = false))
        assertEquals(PasteDecision.BLOCK_INTO_ITSELF,
            pasteDecision(isFolder = true, move = true, destIsSelfOrDescendant = true, destIsSameFolder = true))
        assertEquals(PasteDecision.MOVE_SAME_FOLDER_NOOP,
            pasteDecision(isFolder = false, move = true, destIsSelfOrDescendant = false, destIsSameFolder = true))
        assertEquals(PasteDecision.COPY_SAME_FOLDER_KEEP_BOTH,
            pasteDecision(isFolder = true, move = false, destIsSelfOrDescendant = false, destIsSameFolder = true))
        assertEquals(PasteDecision.PROCEED,
            pasteDecision(isFolder = true, move = true, destIsSelfOrDescendant = false, destIsSameFolder = false))
        // A file's "descendant" flag is meaningless; same-folder rules apply.
        assertEquals(PasteDecision.MOVE_SAME_FOLDER_NOOP,
            pasteDecision(isFolder = false, move = true, destIsSelfOrDescendant = true, destIsSameFolder = true))
    }

    @Test fun sameFolderDetection() {
        val folder = dir(tmp.root, "Docs")
        val f = file(folder, "a.txt", "a")
        assertTrue(isInSameFolder(f, folder))
        assertFalse(isInSameFolder(f, tmp.root))
        assertTrue(isInSameFolder(folder, tmp.root))
    }

    // ---- Temp-file writes + replace ordering ----

    @Test fun copyViaTempSuccessLeavesNoTemp() {
        val dest = dir(tmp.root, "dest")
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream("hello".toByteArray()) },
            destDir = dest, targetName = "hello.txt",
            expectedBytes = 5, replace = false)
        assertTrue(outcome.ok)
        assertEquals(5L, outcome.bytes)
        assertEquals("hello", File(dest, "hello.txt").readText())
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    @Test fun replaceFailureKeepsOldDestinationAndCleansTemp() {
        val dest = dir(tmp.root, "dest")
        file(dest, "report.txt", "ORIGINAL")
        // Stream that dies mid-copy.
        val dying = object : InputStream() {
            private var sent = 0
            override fun read(): Int = throw IOException("boom")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent++ == 0) { b[off] = 'x'.code.toByte(); return 1 }
                throw IOException("source removed mid-copy")
            }
        }
        val outcome = copyStreamViaTemp(
            openInput = { dying }, destDir = dest, targetName = "report.txt",
            expectedBytes = 100, replace = true)
        assertFalse(outcome.ok)
        assertEquals("ORIGINAL", File(dest, "report.txt").readText())
        assertTrue("temp partial must be cleaned", tempLeftovers(dest).isEmpty())
    }

    @Test fun replaceSizeMismatchKeepsOldDestination() {
        val dest = dir(tmp.root, "dest")
        file(dest, "report.txt", "ORIGINAL")
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream("short".toByteArray()) },
            destDir = dest, targetName = "report.txt",
            expectedBytes = 999, replace = true)
        assertFalse(outcome.ok)
        assertEquals("ORIGINAL", File(dest, "report.txt").readText())
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    @Test fun replaceSuccessSwapsAndCleansBackup() {
        val dest = dir(tmp.root, "dest")
        file(dest, "report.txt", "OLD")
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream("NEW-CONTENT".toByteArray()) },
            destDir = dest, targetName = "report.txt",
            expectedBytes = 11, replace = true)
        assertTrue(outcome.ok)
        assertEquals("NEW-CONTENT", File(dest, "report.txt").readText())
        assertTrue(tempLeftovers(dest).isEmpty())
        assertNull(outcome.leftoverNote)
    }

    @Test fun copyWithoutReplaceRefusesExisting() {
        val dest = dir(tmp.root, "dest")
        file(dest, "a.txt", "keep")
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream("new".toByteArray()) },
            destDir = dest, targetName = "a.txt",
            expectedBytes = 3, replace = false)
        assertFalse(outcome.ok)
        assertEquals("keep", File(dest, "a.txt").readText())
    }

    @Test fun cancelledCopyCleansTempAndKeepsOld() {
        val dest = dir(tmp.root, "dest")
        file(dest, "big.bin", "ORIGINAL")
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream(ByteArray(200_000)) },
            destDir = dest, targetName = "big.bin",
            expectedBytes = 200_000, replace = true,
            isCancelled = { true })
        assertFalse(outcome.ok)
        assertTrue(outcome.error!!.contains("Cancelled"))
        assertEquals("ORIGINAL", File(dest, "big.bin").readText())
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    @Test fun zeroByteCopyWorks() {
        val dest = dir(tmp.root, "dest")
        val outcome = copyStreamViaTemp(
            openInput = { ByteArrayInputStream(ByteArray(0)) },
            destDir = dest, targetName = "empty.txt",
            expectedBytes = 0, replace = false)
        assertTrue(outcome.ok)
        assertEquals(0L, File(dest, "empty.txt").length())
    }

    // ---- Folder copy: child failure is reported, never partial success ----

    @Test fun folderCopyChildFailureKeepsOldDestAndNamesChild() {
        val src = dir(tmp.root, "src")
        file(src, "good.txt", "good")
        file(src, "bad.txt", "bad")
        file(dir(src, "sub"), "nested.txt", "nested")
        val dest = dir(tmp.root, "dest")
        val oldFolder = dir(dest, "src")
        file(oldFolder, "previous.txt", "PREVIOUS")

        val outcome = copyTreeViaTemp(src, dest, "src", replace = true,
            openFile = { f ->
                if (f.name == "bad.txt") throw IOException("unreadable")
                f.inputStream()
            })
        assertFalse(outcome.ok)
        assertTrue(outcome.failedChildren.any { it.contains("bad.txt") })
        // Old destination folder fully intact, no partial new tree.
        assertEquals("PREVIOUS", File(oldFolder, "previous.txt").readText())
        assertFalse(File(oldFolder, "good.txt").exists())
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    @Test fun folderCopySuccessRecursive() {
        val src = dir(tmp.root, "src")
        file(src, "a.txt", "aaa")
        file(dir(src, "sub"), "b.txt", "bb")
        dir(src, "empty-dir")
        val dest = dir(tmp.root, "dest")
        val outcome = copyTreeViaTemp(src, dest, "src-copy", replace = false)
        assertTrue(outcome.ok)
        assertEquals(5L, outcome.bytes)
        assertEquals("aaa", File(dest, "src-copy/a.txt").readText())
        assertEquals("bb", File(dest, "src-copy/sub/b.txt").readText())
        assertTrue(File(dest, "src-copy/empty-dir").isDirectory)
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    @Test fun folderReplaceSuccessSwapsWholeTree() {
        val src = dir(tmp.root, "new")
        file(src, "fresh.txt", "fresh")
        val dest = dir(tmp.root, "dest")
        val old = dir(dest, "new")
        file(old, "stale.txt", "stale")
        val outcome = copyTreeViaTemp(src, dest, "new", replace = true)
        assertTrue(outcome.ok)
        assertEquals("fresh", File(dest, "new/fresh.txt").readText())
        assertFalse(File(dest, "new/stale.txt").exists())
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    // ---- Move by rename (same filesystem) ----

    @Test fun moveViaRenameMovesAndReplaceSwaps() {
        val srcDir = dir(tmp.root, "from"); val dest = dir(tmp.root, "to")
        val f = file(srcDir, "a.txt", "data")
        val outcome = movePathViaRename(f, dest, "a.txt", replace = false)
        assertNotNull(outcome); assertTrue(outcome!!.ok)
        assertFalse(f.exists())
        assertEquals("data", File(dest, "a.txt").readText())

        val g = file(srcDir, "a.txt", "newer")
        val replaced = movePathViaRename(g, dest, "a.txt", replace = true)
        assertNotNull(replaced); assertTrue(replaced!!.ok)
        assertEquals("newer", File(dest, "a.txt").readText())
        assertTrue(tempLeftovers(dest).isEmpty())
    }

    @Test fun moveViaRenameSamePlaceIsNoop() {
        val folder = dir(tmp.root, "Docs")
        val f = file(folder, "a.txt", "data")
        val outcome = movePathViaRename(f, folder, "a.txt", replace = true)
        assertNotNull(outcome); assertTrue(outcome!!.ok)
        assertEquals("data", f.readText())
    }

    // ---- Free-space seam + folder totals ----

    @Test fun freeSpaceDecisions() {
        assertEquals(SpaceDecision.Ok, freeSpaceDecision(100, 100))
        assertEquals(SpaceDecision.Ok, freeSpaceDecision(0, 0))
        val no = freeSpaceDecision(101, 100)
        assertTrue(no is SpaceDecision.Insufficient)
        assertEquals(101L, (no as SpaceDecision.Insufficient).requiredBytes)
        assertEquals(SpaceDecision.Unknown, freeSpaceDecision(null, 100))
        assertEquals(SpaceDecision.Unknown, freeSpaceDecision(100, null))
        assertEquals(SpaceDecision.Unknown, freeSpaceDecision(null, null))
    }

    @Test fun treeSizeTotalsNested() {
        val src = dir(tmp.root, "tree")
        file(src, "a.bin", "12345")            // 5
        file(dir(src, "sub"), "b.bin", "123")  // 3
        file(dir(src, "sub/deep"), "c.bin", "12") // 2
        val size = treeSizeOf(src)
        assertEquals(10L, size.totalBytes)
        assertEquals(3, size.fileCount)
        assertEquals(5L, size.largestFileBytes)
        val single = treeSizeOf(File(src, "a.bin"))
        assertEquals(5L, single.totalBytes); assertEquals(1, single.fileCount)
    }

    // ---- FAT32 guard + mount parsing ----

    @Test fun fat32LimitBoundary() {
        assertFalse(exceedsFat32Limit(FAT32_MAX_FILE_BYTES))
        assertTrue(exceedsFat32Limit(FAT32_MAX_FILE_BYTES + 1))
        assertFalse(exceedsFat32Limit(0))
    }

    @Test fun mountFsTypeLongestMatch() {
        val mounts = """
            /dev/fuse /storage/emulated/0 fuse rw 0 0
            /dev/block/vold/public:179,1 /storage/1234-5678 vfat rw 0 0
            /dev/block/dm-1 /storage/1234-5678/Android exfat rw 0 0
            tmpfs /storage tmpfs rw 0 0
        """.trimIndent()
        assertEquals("vfat", mountFsTypeFor(mounts, "/storage/1234-5678/Photos"))
        assertEquals("exfat", mountFsTypeFor(mounts, "/storage/1234-5678/Android/data"))
        assertEquals("fuse", mountFsTypeFor(mounts, "/storage/emulated/0/Download"))
        assertNull(mountFsTypeFor(mounts, "/elsewhere"))
        assertTrue(isFat32FsType("vfat")); assertFalse(isFat32FsType("exfat"))
        assertFalse(isFat32FsType(null))
        assertTrue(isFatLikeFsType("exfat")); assertTrue(isFatLikeFsType("ntfs"))
        assertFalse(isFatLikeFsType("ext4")); assertFalse(isFatLikeFsType(null))
    }

    // ---- Name validation ----

    @Test fun fatNameProblems() {
        for (bad in listOf("a:b.txt", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b", "a\\b")) {
            assertNotNull("expected problem for $bad", fatNameProblem(bad))
            assertNotNull(validateName(bad, emptySet()))
        }
        assertNotNull(fatNameProblem("name."))
        assertNotNull(fatNameProblem("CON.txt"))
        assertNotNull(fatNameProblem("nul"))
        assertNull(fatNameProblem("normal name (1).txt"))
        assertNull(fatNameProblem("मेरो फाइल 📁.txt"))
        assertNull(validateName("Report (final).pdf", emptySet()))
    }

    @Test fun longNamesUseByteLimit() {
        // 64 emoji = 256 UTF-8 bytes but only 128 UTF-16 chars.
        val emojiName = "📁".repeat(64)
        assertTrue(nameByteLength(emojiName) > 255)
        assertNotNull(fatNameProblem(emojiName))
        assertNotNull(validateName(emojiName, emptySet()))
        assertNull(fatNameProblem("a".repeat(255)))
        assertNotNull(fatNameProblem("a".repeat(256)))
    }

    @Test fun caseOnlyRenamePassesValidationAndRenames() {
        // Rename UI excludes the item's own name from `existing`.
        assertNull(validateName("report.txt", setOf("other.txt")))
        val folder = dir(tmp.root, "Docs")
        val f = file(folder, "Report.txt", "data")
        assertTrue(renameCaseOnly(f, "report.txt"))
        assertEquals("data", File(folder, "report.txt").readText())
        assertEquals(listOf("report.txt"), folder.list()!!.toList())
    }

    @Test fun keepBothIsCaseInsensitive() {
        assertEquals("a (1).txt", keepBothName("a.txt", setOf("A.TXT")))
        assertEquals("new.txt", keepBothName("new.txt", setOf("other.txt")))
    }

    @Test fun fatLikeTreeCopyRejectsInvalidChildNames() {
        val src = dir(tmp.root, "src")
        file(src, "ok.txt", "ok")
        // Colon is legal on this test filesystem, illegal on FAT.
        file(src, "bad:name.txt", "bad")
        val dest = dir(tmp.root, "dest")
        val outcome = copyTreeViaTemp(src, dest, "src", replace = false, fatLikeDest = true)
        assertFalse(outcome.ok)
        assertTrue(outcome.failedChildren.any { it.contains("bad:name.txt") })
        assertFalse(File(dest, "src").exists())
        assertTrue(tempLeftovers(dest).isEmpty())
    }
}
