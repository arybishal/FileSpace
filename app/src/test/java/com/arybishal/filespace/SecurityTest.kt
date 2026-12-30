package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Batch C (v0.1.6) security tests: WebDAV href pinning, https-only
 * server URLs, untrusted-name sanitisation, destination containment
 * (temporary folders only), and backup/FileProvider XML content.
 */
class SecurityTest {

    @get:Rule val tmp = TemporaryFolder()

    // ---------- https-only server URLs ----------

    @Test fun httpServerUrlsRefused() {
        assertNotNull(webDavServerUrlProblem("http://cloud.example.com"))
        assertNotNull(webDavServerUrlProblem("HTTP://cloud.example.com"))
        assertNotNull(webDavServerUrlProblem("http://localhost:8080/dav"))
        assertNotNull(webDavServerUrlProblem("ftp://cloud.example.com"))
        assertNotNull(webDavServerUrlProblem(""))
        assertNotNull(webDavServerUrlProblem("https://user:pass@cloud.example.com"))
        assertNull(webDavServerUrlProblem("https://cloud.example.com"))
        assertNull(webDavServerUrlProblem("cloud.example.com"))
        assertNull(webDavServerUrlProblem("https://cloud.example.com:8443/dav"))
    }

    @Test fun webDavRootUrlThrowsForHttp() {
        try {
            webDavRootUrl(CloudProvider.WEBDAV, "http://dav.example.com/files", "u")
            fail("http root URL must be refused")
        } catch (e: CloudException) {
            assertTrue(e.message!!.contains("http"))
        }
        assertEquals("https://dav.example.com/files/",
            webDavRootUrl(CloudProvider.WEBDAV, "dav.example.com/files", "u"))
    }

    // ---------- href pinning ----------

    private val root = "https://cloud.example.com/remote.php/dav/files/u/"

    @Test fun pinnedHrefSameOriginOk() {
        assertEquals("https://cloud.example.com/remote.php/dav/files/u/Photos/",
            pinnedWebDavUrl(root, "/remote.php/dav/files/u/Photos/"))
        assertEquals("https://cloud.example.com/remote.php/dav/files/u/a%20b.txt",
            pinnedWebDavUrl(root,
                "https://cloud.example.com/remote.php/dav/files/u/a%20b.txt"))
        // Explicit default port is the same origin.
        assertNotNull(pinnedWebDavUrl(root,
            "https://cloud.example.com:443/remote.php/dav/files/u/x.txt"))
        // Host case does not matter.
        assertNotNull(pinnedWebDavUrl(root,
            "https://CLOUD.example.com/remote.php/dav/files/u/x.txt"))
        // Relative href resolves inside the root folder.
        assertEquals("https://cloud.example.com/remote.php/dav/files/u/notes.txt",
            pinnedWebDavUrl(root, "notes.txt"))
        // Dot segments normalise without leaving the origin.
        assertEquals("https://cloud.example.com/remote.php/dav/files/other.txt",
            pinnedWebDavUrl(root, "../other.txt"))
    }

    @Test fun pinnedHrefOtherHostRejected() {
        assertNull(pinnedWebDavUrl(root, "https://evil.example.net/steal"))
        assertNull(pinnedWebDavUrl(root, "//evil.example.net/steal"))
        assertNull(pinnedWebDavUrl(root,
            "https://cloud.example.com.evil.example.net/x"))
        assertNull(pinnedWebDavUrl(root,
            "https://user:pass@cloud.example.com/x"))
    }

    @Test fun pinnedHrefHttpDowngradeRejected() {
        assertNull(pinnedWebDavUrl(root,
            "http://cloud.example.com/remote.php/dav/files/u/x.txt"))
        assertNull(pinnedWebDavUrl(root, "http://evil.example.net/x"))
    }

    @Test fun pinnedHrefDifferentPortRejected() {
        assertNull(pinnedWebDavUrl(root,
            "https://cloud.example.com:8443/remote.php/dav/files/u/x.txt"))
        val portRoot = "https://cloud.example.com:8443/dav/"
        assertNotNull(pinnedWebDavUrl(portRoot, "https://cloud.example.com:8443/dav/x"))
        assertNull(pinnedWebDavUrl(portRoot, "https://cloud.example.com/dav/x"))
        assertNull(pinnedWebDavUrl(portRoot, "https://cloud.example.com:443/dav/x"))
    }

    @Test fun pinnedHrefMalformedRejected() {
        assertNull(pinnedWebDavUrl(root, ""))
        assertNull(pinnedWebDavUrl(root, "https://cloud.example.com/x y.txt"))
        assertNull(pinnedWebDavUrl("http://cloud.example.com/dav/", "/dav/x"))
        assertNull(pinnedWebDavUrl("not a url", "/dav/x"))
    }

    @Test fun remoteChildUrlSanitisesName() {
        assertEquals("https://dav.example.com/evil.txt",
            remoteChildUrl("https://dav.example.com/", "../../evil.txt"))
        assertEquals("https://dav.example.com/a%20b.txt",
            remoteChildUrl("https://dav.example.com/", "a b.txt"))
    }

    // ---------- name sanitisation ----------

    @Test fun safeChildNameTraversal() {
        assertEquals("evil.txt", safeChildName("../../evil.txt"))
        assertEquals("evil.txt", safeChildName("/etc/evil.txt"))
        assertEquals("b.txt", safeChildName("a/b.txt"))
        assertEquals("b.txt", safeChildName("a\\b.txt"))
        assertEquals("passwd", safeChildName("..\\..\\passwd"))
        assertEquals("file", safeChildName(".."))
        assertEquals("file", safeChildName("."))
        assertEquals("file", safeChildName(""))
        assertEquals("file", safeChildName(null))
        assertEquals("file", safeChildName("///"))
        assertEquals("file", safeChildName("..."))
    }

    @Test fun safeChildNameInvalidCharsAndReserved() {
        assertEquals("a_b_c.txt", safeChildName("a:b*c.txt"))
        assertEquals("a_b.txt", safeChildName("a\u0000b.txt"))
        assertEquals("name", safeChildName("name."))
        assertEquals("name", safeChildName("name "))
        assertEquals("_CON.txt", safeChildName("CON.txt"))
        assertEquals("_nul", safeChildName("nul"))
        assertEquals("report final.pdf", safeChildName("  report final.pdf  "))
        assertEquals(".hidden", safeChildName(".hidden"))
        assertEquals("मेरो फाइल 📁.txt", safeChildName("मेरो फाइल 📁.txt"))
    }

    @Test fun safeChildNameLengthCap() {
        val long = "a".repeat(300) + ".txt"
        val capped = safeChildName(long)
        assertTrue(nameByteLength(capped) <= 255)
        assertTrue(capped.endsWith(".txt"))
        val emoji = "📁".repeat(100) + ".txt"
        assertTrue(nameByteLength(safeChildName(emoji)) <= 255)
    }

    @Test fun dedupeSafeNameCollisions() {
        val used = mutableSetOf<String>()
        assertEquals("evil.txt", dedupeSafeName("../../evil.txt", used))
        assertEquals("evil (1).txt", dedupeSafeName("/other/evil.txt", used))
        assertEquals("EVIL (2).txt", dedupeSafeName("EVIL.txt", used))
    }

    // ---------- containment (temp folders only) ----------

    @Test fun safeChildFileContainment() {
        val dir = tmp.newFolder("dest")
        val ok = safeChildFile(dir, "report.txt")
        assertNotNull(ok)
        assertEquals(dir.canonicalPath, ok!!.canonicalFile.parentFile!!.canonicalPath)
        assertNull(safeChildFile(dir, "../escape.txt"))
        assertNull(safeChildFile(dir, "sub/escape.txt"))
        assertNull(safeChildFile(dir, "..\\escape.txt"))
        assertNull(safeChildFile(dir, "/etc/passwd"))
        assertNull(safeChildFile(dir, ".."))
        assertNull(safeChildFile(dir, "."))
        assertNull(safeChildFile(dir, ""))
        // Sanitised traversal name lands inside, never outside.
        val landed = safeChildFile(dir, safeChildName("../../escape.txt"))
        assertNotNull(landed)
        assertTrue(landed!!.canonicalPath.startsWith(dir.canonicalPath + File.separator))
    }

    @Test fun copyStreamRefusesTraversalTarget() {
        val dir = tmp.newFolder("dest2")
        val outcome = copyStreamViaTemp(
            openInput = { "data".byteInputStream() },
            destDir = dir, targetName = "../escape.txt",
            expectedBytes = 4, replace = false)
        assertFalse(outcome.ok)
        assertFalse(File(dir.parentFile, "escape.txt").exists())
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    // ---------- backup / provider XML ----------

    private fun resXml(name: String): String {
        // Unit tests run with the module dir as working directory;
        // fall back to project-relative paths.
        val candidates = listOf(
            File("src/main/res/xml/$name"),
            File("app/src/main/res/xml/$name"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: fail("res xml not found: $name").let { candidates[0] }
        return file.readText()
    }

    @Test fun backupRulesExcludeCredentials() {
        val backup = resXml("backup_rules.xml")
        assertTrue(backup.contains(
            """<exclude domain="sharedpref" path="filespace_cloud.xml" />"""))
        assertTrue(backup.contains(
            """<exclude domain="sharedpref" path="filespace_settings.xml" />"""))
        assertTrue(backup.contains("operation-journal.txt"))
        assertTrue(backup.contains("RecycleBin/"))
        assertFalse(backup.contains("datastore/"))

        val extraction = resXml("data_extraction_rules.xml")
        // Both cloud-backup and device-transfer exclude credentials.
        assertEquals(2, extraction.split("filespace_cloud.xml").size - 1)
        assertEquals(2, extraction.split("filespace_settings.xml").size - 1)
        assertTrue(extraction.contains("<cloud-backup>"))
        assertTrue(extraction.contains("<device-transfer>"))
    }

    @Test fun fileProviderPathsNarrowed() {
        val paths = resXml("file_paths.xml")
        assertTrue(paths.contains("<cache-path name=\"shared\" path=\"shared/\" />"))
        assertFalse(paths.contains("<cache-path name=\"cache\" path=\".\""))
        assertFalse(paths.contains("""<files-path name="files" path="." />"""))
        assertFalse(paths.contains("""<external-files-path name="external_files" path="." />"""))
        assertTrue(paths.contains("""path="updates/" />"""))
        // Whole-filesystem root is never exposed.
        assertFalse(paths.contains("<root-path"))
    }
}
