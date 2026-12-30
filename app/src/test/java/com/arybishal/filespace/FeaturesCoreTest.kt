package com.arybishal.filespace

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException

class FeaturesCoreTest {

    // ---------- AppSettings defaults (persistence itself needs Android) ----------

    @Test fun appSettingsV040Defaults() {
        val s = AppSettings()
        assertEquals("EN", s.language)
        assertEquals(7, s.binRetentionDays)
        assertFalse(s.appLockEnabled)
        assertFalse(s.dualPane)
    }

    // ---------- Selection ----------

    @Test fun selectionInvert() {
        val sel = SelectionState()
        sel.toggle("b")
        sel.invert(listOf("a", "b", "c"))
        assertEquals(setOf("a", "c"), sel.ids)
        assertTrue(sel.active)
        sel.invert(listOf("a", "b", "c"))
        assertEquals(setOf("b"), sel.ids)
        // Inverting a full selection empties it but stays in mode.
        sel.selectAll(listOf("a", "b"))
        sel.invert(listOf("a", "b"))
        assertTrue(sel.ids.isEmpty())
        assertTrue(sel.active)
    }

    @Test fun selectionSaverRoundTrip() {
        val sel = SelectionState()
        sel.toggle("x"); sel.toggle("y")
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = with(SelectionStateSaver) { scope.save(sel) }
        val restored = SelectionStateSaver.restore(saved!!)!!
        assertEquals(setOf("x", "y"), restored.ids)
        assertTrue(restored.mode)
    }

    // ---------- Batch rename ----------

    @Test fun batchRenameNumberPadAndPreserveExt() {
        val plan = planBatchRename(
            listOf("a.jpg", "b.png"), "Trip-{n}", start = 1, pad = 3)
        assertTrue(plan.canApply)
        assertEquals(listOf("Trip-001.jpg", "Trip-002.png"),
            plan.entries.map { it.newName })
    }

    @Test fun batchRenameNameExtDateTokens() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.JANUARY, 15, 12, 0, 0); set(Calendar.MILLISECOND, 0)
        }
        val plan = planBatchRename(
            listOf("report.pdf"), "{name}-{date}.{ext}",
            dateMillis = cal.timeInMillis)
        assertEquals("report-20260115.pdf", plan.entries[0].newName)
        // Empty {ext} drops its dot; no double extension with preserve.
        val noExt = planBatchRename(listOf("README"), "{name}.{ext}",
            preserveExtension = false)
        assertEquals("README", noExt.entries[0].newName)
        val noDouble = planBatchRename(listOf("a.jpg"), "{name}-{n}.{ext}")
        assertEquals("a-1.jpg", noDouble.entries[0].newName)
    }

    @Test fun batchRenameCollisionsAndInvalid() {
        val dup = planBatchRename(listOf("a.txt", "b.txt"), "same",
            preserveExtension = false)
        assertFalse(dup.canApply)
        assertTrue(dup.entries.all { it.problem != null })

        val existing = planBatchRename(listOf("a.txt"), "taken",
            existingNames = setOf("taken.txt"))
        assertNotNull(existing.entries[0].problem)
        // Keeping its own name is not a collision.
        val own = planBatchRename(listOf("a.txt"), "{name}",
            existingNames = setOf("a.txt"))
        assertNull(own.entries[0].problem)

        assertNotNull(planBatchRename(listOf("a.txt"), "x/y-{n}")
            .entries[0].problem)
        assertNotNull(planBatchRename(listOf("a.txt"), "{bogus}-{n}")
            .entries[0].problem)
        assertNotNull(planBatchRename(listOf("a.txt"), "CON",
            preserveExtension = false).entries[0].problem)
    }

    // ---------- SearchFilter extension ----------

    @Test fun searchFilterModifiedBeforeAndHidden() {
        val old = FsItem("1", "old.txt", false, modifiedAt = 1_000)
        val new = FsItem("2", "new.txt", false, modifiedAt = 5_000)
        val unknown = FsItem("3", "mystery.txt", false, modifiedAt = null)
        val before = SearchFilter(modifiedBefore = 5_000)
        assertTrue(before.matches(old))
        assertTrue(before.matches(new)) // inclusive bound
        assertFalse(before.matches(unknown))
        assertFalse(SearchFilter(modifiedBefore = 4_999).matches(new))

        val hidden = FsItem("4", ".secret.txt", false, isHidden = true)
        assertTrue(SearchFilter().matches(hidden)) // back-compat default
        assertFalse(SearchFilter(includeHidden = false).matches(hidden))
        assertFalse(SearchFilter(includeHidden = false)
            .matches(FsItem("5", ".dotfile", false)))
        assertTrue(SearchFilter(includeHidden = false).matches(new))
    }

    // ---------- Timeline ----------

    @Test fun timelineGrouping() {
        val utc = TimeZone.getTimeZone("UTC")
        fun at(day: Int, hour: Int): Long = Calendar.getInstance(utc).apply {
            set(2026, Calendar.JANUARY, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val items = listOf(
            FsItem("a", "a.txt", false, modifiedAt = at(10, 9)),
            FsItem("b", "b.txt", false, modifiedAt = at(15, 8)),
            FsItem("c", "c.txt", false, modifiedAt = at(14, 23)),
            FsItem("d", "d.txt", false, modifiedAt = at(15, 10)),
            FsItem("e", "e.txt", false, modifiedAt = null),
        )
        val groups = groupByDay(items, nowMillis = at(15, 12), timeZone = utc)
        assertEquals(listOf("Today", "Yesterday", "10 Jan 2026", "Unknown date"),
            groups.map { it.label })
        assertEquals(listOf("d", "b"), groups[0].items.map { it.id })
        assertEquals(0L, groups.last().dayStartMillis)
    }

    // ---------- TAR ----------

    private fun tarHeader(name: String, size: Int, type: Char,
                          prefix: String = ""): ByteArray {
        val h = ByteArray(512)
        fun put(offset: Int, text: String) {
            text.toByteArray(Charsets.UTF_8)
                .copyInto(h, offset, 0, minOf(text.length, 100))
        }
        fun octal(offset: Int, length: Int, value: Long) {
            val s = value.toString(8).padStart(length - 1, '0')
            s.toByteArray(Charsets.US_ASCII).copyInto(h, offset)
        }
        put(0, name)
        octal(100, 8, 0b110100100) // mode 0644
        octal(124, 12, size.toLong())
        octal(136, 12, 1_700_000_000)
        h[156] = type.code.toByte()
        put(257, "ustar")
        if (prefix.isNotEmpty()) prefix.toByteArray(Charsets.UTF_8)
            .copyInto(h, 345)
        // Checksum: field counted as spaces.
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        val sum = h.sumOf { it.toInt() and 0xFF }
        val chk = sum.toString(8).padStart(6, '0')
        chk.toByteArray(Charsets.US_ASCII).copyInto(h, 148)
        h[154] = 0; h[155] = ' '.code.toByte()
        return h
    }

    private fun tarEntry(name: String, content: ByteArray, type: Char = '0',
                         prefix: String = ""): ByteArray {
        val pad = (512 - (content.size % 512)) % 512
        return tarHeader(name, content.size, type, prefix) + content + ByteArray(pad)
    }

    private fun sampleTar(): ByteArray =
        tarEntry("docs/", ByteArray(0), '5') +
        tarEntry("docs/a.txt", "hello tar".toByteArray()) +
        tarEntry("b.bin", ByteArray(600) { it.toByte() }) +
        tarEntry("link", ByteArray(0), '2') +
        ByteArray(1024)

    @Test fun tarListEntries() {
        val entries = listTarEntries(ByteArrayInputStream(sampleTar()))
        assertEquals(listOf("docs/", "docs/a.txt", "b.bin", "link"),
            entries.map { it.name })
        assertTrue(entries[0].isDirectory)
        assertEquals(9L, entries[1].size)
        assertEquals(1_700_000_000_000L, entries[1].modifiedAtMillis)
        assertTrue(entries[1].isRegularFile)
        assertFalse(entries[3].isRegularFile)
    }

    @Test fun tarPrefixAndLongName() {
        val prefixed = tarEntry("leaf.txt", "x".toByteArray(), prefix = "deep/dir") +
            ByteArray(1024)
        assertEquals("deep/dir/leaf.txt",
            listTarEntries(ByteArrayInputStream(prefixed))[0].name)

        val longName = "very/long/path/to/the/file.txt"
        val gnu = tarEntry("././@LongLink", (longName + "\u0000").toByteArray(), 'L') +
            tarEntry("file.txt", "y".toByteArray()) + ByteArray(1024)
        assertEquals(longName, listTarEntries(ByteArrayInputStream(gnu))[0].name)
    }

    @Test fun tarGzipDetectionAndList() {
        assertTrue(isGzipMagic(byteArrayOf(0x1F, 0x8B.toByte(), 8)))
        assertFalse(isGzipMagic(byteArrayOf(0x1F, 0x00)))
        assertFalse(isGzipMagic(byteArrayOf()))
        val gz = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(sampleTar()) }
        }.toByteArray()
        assertEquals(4, listTarEntries(ByteArrayInputStream(gz)).size)
    }

    @Test fun tarExtractSkipsLinksAndKeepsBoth() {
        val dir = Files.createTempDirectory("tar-test").toFile()
        try {
            File(dir, "docs").mkdirs()
            File(dir, "docs/a.txt").writeText("original")
            val result = extractTar(ByteArrayInputStream(sampleTar()), dir)
            assertEquals(2, result.written)
            assertEquals(1, result.skipped) // symlink never created
            assertFalse(File(dir, "link").exists())
            assertEquals("original", File(dir, "docs/a.txt").readText())
            assertEquals("hello tar", File(dir, "docs/a (1).txt").readText())
            assertEquals(600L, File(dir, "b.bin").length())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun tarExtractBlocksZipSlipAndBadInput() {
        val dir = Files.createTempDirectory("tar-slip").toFile()
        try {
            val evil = tarEntry("../evil.txt", "boom".toByteArray()) + ByteArray(1024)
            assertThrows(IOException::class.java) {
                extractTar(ByteArrayInputStream(evil), dir)
            }
            assertFalse(File(dir.parentFile, "evil.txt").exists())
        } finally {
            dir.deleteRecursively()
        }
        assertThrows(IOException::class.java) {
            listTarEntries(ByteArrayInputStream("not a tar at all".toByteArray()))
        }
    }

    @Test fun safeArchivePaths() {
        assertTrue(isSafeArchivePath("a/b/c.txt"))
        assertTrue(isSafeArchivePath("./a.txt"))
        assertFalse(isSafeArchivePath("../evil"))
        assertFalse(isSafeArchivePath("a/../../evil"))
        assertFalse(isSafeArchivePath("a\\..\\evil"))
        assertFalse(isSafeArchivePath("/etc/passwd"))
        assertFalse(isSafeArchivePath("C:\\evil"))
        assertFalse(isSafeArchivePath(""))
        assertFalse(isSafeArchivePath(".."))
    }

    // ---------- SRT ----------

    @Test fun srtParseAndTextAt() {
        val srt = "\uFEFF1\r\n00:00:01,000 --> 00:00:03,500\r\n" +
            "<i>Hello</i> world\r\n\r\n" +
            "2\n00:00:04.000 --> 00:00:06,000\nSecond line\nstill second\n\n" +
            "garbage block\n\n" +
            "3\n01:00:00,000 --> 01:00:02,000\nLater\n"
        val subs = SrtSubtitles.parse(srt)
        assertEquals(3, subs.cues.size)
        assertEquals(1, subs.cues[0].index)
        assertEquals("Hello world", subs.cues[0].text)
        assertEquals("Second line\nstill second", subs.cues[1].text)
        assertNull(subs.textAt(999))
        assertEquals("Hello world", subs.textAt(1_000)) // start inclusive
        assertNull(subs.textAt(3_500)) // end exclusive
        assertEquals("Later", subs.textAt(3_600_000))
        assertTrue(parseSrt("").isEmpty())
    }

    // ---------- FAT32 ----------

    @Test fun fat32Limit() {
        assertNull(fat32Problem(FAT32_MAX_FILE_BYTES, "vfat"))
        assertNotNull(fat32Problem(FAT32_MAX_FILE_BYTES + 1, "fat32"))
        assertNotNull(fat32Problem(FAT32_MAX_FILE_BYTES + 1, "VFAT"))
        assertNull(fat32Problem(FAT32_MAX_FILE_BYTES + 1, "exfat"))
        assertNull(fat32Problem(FAT32_MAX_FILE_BYTES + 1, "ext4"))
        assertNull(fat32Problem(FAT32_MAX_FILE_BYTES + 1, null))
        assertNull(fat32Problem(1024, "vfat"))
    }

    // ---------- L10n ----------

    @Test fun nepaliStringsAndFallback() {
        assertEquals("Recent", L10n.t("EN", "Recent"))
        assertEquals("भर्खरै", L10n.t("NE", "Recent"))
        assertEquals("सबै छान्नुहोस्", L10n.t("ne", "select_all"))
        assertEquals("रिसाइकल बिन", L10n.t("NE", "Recycle Bin"))
        assertEquals("Recent", L10n.t("XX", "Recent")) // unknown lang = EN
        assertEquals("No such key", L10n.t("NE", "No such key")) // fallback
        for (key in listOf("Browse", "Gallery", "Search", "Settings",
            "Delete", "Share", "Edit", "Favorite", "Copy", "Move",
            "Rename", "Storage", "Clean up", "Cloud", "Vault",
            "App lock", "Language")) {
            assertTrue(key, key in L10n.keys)
            assertNotEquals(key, L10n.t("NE", key), L10n.t("EN", key))
        }
    }

    // ---------- PIN hashing ----------

    @Test fun pinHashVerify() {
        val encoded = PinHash.encode("4821", iterations = 1_000)
        assertTrue(encoded.startsWith("pbkdf2-sha256\$1000\$"))
        assertEquals(4, encoded.split('$').size)
        assertTrue(PinHash.verify("4821", encoded))
        assertFalse(PinHash.verify("4822", encoded))
        assertFalse(PinHash.verify("", encoded))
        assertFalse(PinHash.verify("4821", null))
        assertFalse(PinHash.verify("4821", "garbage"))
        assertFalse(PinHash.verify("4821", "pbkdf2-sha256\$x\$!!\$!!"))
        // Random salt: same PIN encodes differently each time.
        assertNotEquals(encoded, PinHash.encode("4821", iterations = 1_000))
        assertThrows(IllegalArgumentException::class.java) { PinHash.encode("") }
    }

    // ---------- Vault crypto ----------

    @Test fun vaultRoundTripAndWrongKey() {
        val key = VaultCrypto.generateKey()
        val plain = "secret vault contents".toByteArray()
        val cipherText = VaultCrypto.encryptBytes(plain, key)
        assertEquals("FSV1", String(cipherText.copyOf(4), Charsets.US_ASCII))
        assertArrayEquals(plain, VaultCrypto.decryptBytes(cipherText, key))
        // Random IV: same plaintext encrypts differently.
        assertFalse(cipherText.contentEquals(VaultCrypto.encryptBytes(plain, key)))

        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptBytes(cipherText, VaultCrypto.generateKey())
        }
        val tampered = cipherText.copyOf().also {
            it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte()
        }
        assertThrows(AEADBadTagException::class.java) {
            VaultCrypto.decryptBytes(tampered, key)
        }
        assertThrows(IOException::class.java) {
            VaultCrypto.decryptBytes("not a vault file".toByteArray(), key)
        }
    }

    @Test fun vaultStreamLarge() {
        val key = VaultCrypto.generateKey()
        val plain = ByteArray(200_000) { (it % 251).toByte() }
        val encrypted = ByteArrayOutputStream()
        VaultCrypto.encrypt(ByteArrayInputStream(plain), encrypted, key)
        val decrypted = ByteArrayOutputStream()
        VaultCrypto.decrypt(
            ByteArrayInputStream(encrypted.toByteArray()), decrypted, key)
        assertArrayEquals(plain, decrypted.toByteArray())
    }

    // ---------- EXIF strip ----------

    private fun jpegSegment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(),
            (length shr 8).toByte(), length.toByte()) + payload
    }

    @Test fun stripExifRemovesApp1Only() {
        val jfif = jpegSegment(0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        val exif = jpegSegment(0xE1,
            "Exif\u0000\u0000GPS-DATA-HERE".toByteArray())
        val xmp = jpegSegment(0xE1,
            "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>".toByteArray())
        val dqt = jpegSegment(0xDB, ByteArray(64) { 16 })
        val sosAndData = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 8) +
            ByteArray(6) + byteArrayOf(0x11, 0xFF.toByte(), 0x00, 0x22,
                0xFF.toByte(), 0xD9.toByte())
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            jfif + exif + xmp + dqt + sosAndData

        assertTrue(jpegHasExif(jpeg))
        val (stripped, result) = stripExifJpegBytes(jpeg)
        assertTrue(result.wasJpeg)
        assertEquals(2, result.removedSegments)
        assertEquals(exif.size + xmp.size, result.removedBytes)
        val expected = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            jfif + dqt + sosAndData
        assertArrayEquals(expected, stripped)
        assertFalse(jpegHasExif(stripped))

        // Stream form agrees.
        val out = ByteArrayOutputStream()
        val streamResult = stripExifJpeg(ByteArrayInputStream(jpeg), out)
        assertEquals(2, streamResult.removedSegments)
        assertArrayEquals(expected, out.toByteArray())
    }

    @Test fun stripExifNonJpegUnchanged() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val (out, result) = stripExifJpegBytes(png)
        assertFalse(result.wasJpeg)
        assertArrayEquals(png, out)
        assertFalse(jpegHasExif(png))
    }

    // ---------- Video resume ----------

    @Test fun videoResumeKeyAndClamp() {
        val key = videoResumeKey("/storage/emulated/0/Movies/a.mp4")
        assertTrue(key.startsWith("video_resume:"))
        assertEquals(key, videoResumeKey("/storage/emulated/0/Movies/a.mp4"))
        assertNotEquals(key, videoResumeKey("/storage/emulated/0/Movies/b.mp4"))
        assertFalse(key.contains("Movies")) // path not leaked into the key

        assertEquals(0L, clampResumePosition(-5, 60_000))
        assertEquals(60_000L, clampResumePosition(90_000, 60_000))
        assertEquals(30_000L, clampResumePosition(30_000, 60_000))
        assertEquals(30_000L, clampResumePosition(30_000, 0))

        assertEquals(0L, resumeStartPosition(1_000, 60_000)) // barely started
        assertEquals(30_000L, resumeStartPosition(30_000, 60_000))
        assertEquals(0L, resumeStartPosition(57_000, 60_000)) // near end
        assertEquals(0L, resumeStartPosition(60_000, 60_000)) // finished
    }
}
