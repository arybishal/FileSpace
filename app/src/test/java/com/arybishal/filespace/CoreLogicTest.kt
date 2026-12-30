package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Test

class CoreLogicTest {

    @Test fun naturalSortOrdersNumbers() {
        val names = listOf("file10.txt", "file2.txt", "file1.txt", "File3.txt")
        val sorted = names.sortedWith { a, b -> naturalCompare(a, b) }
        assertEquals(listOf("file1.txt", "file2.txt", "File3.txt", "file10.txt"), sorted)
    }

    @Test fun sortFoldersFirstAndBySize() {
        val items = listOf(
            FsItem("a", "small.txt", false, size = 10),
            FsItem("b", "Folder", true),
            FsItem("c", "big.txt", false, size = 999),
        )
        val byName = sortItems(items, FolderPrefs())
        assertEquals("Folder", byName[0].name)
        val bySizeDesc = sortItems(items, FolderPrefs(SortKey.SIZE, ascending = false, foldersFirst = false))
        assertEquals("big.txt", bySizeDesc[0].name)
        assertEquals("small.txt", bySizeDesc[1].name)
    }

    @Test fun validateNameRules() {
        assertNotNull(validateName("", emptySet()))
        assertNotNull(validateName("  ", emptySet()))
        assertNotNull(validateName("a/b", emptySet()))
        assertNotNull(validateName("..", emptySet()))
        assertNotNull(validateName("Report.pdf", setOf("report.pdf")))
        assertNull(validateName("Report.pdf", setOf("other.pdf")))
        assertNull(validateName("मेरो फाइल 📁.txt", emptySet()))
    }

    @Test fun keepBothNaming() {
        assertEquals("report (1).pdf", keepBothName("report.pdf", setOf("report.pdf")))
        assertEquals("report (2).pdf", keepBothName("report.pdf", setOf("report.pdf", "report (1).pdf")))
        assertEquals("README (1)", keepBothName("README", setOf("README")))
        assertEquals("new.txt", keepBothName("new.txt", setOf("other.txt")))
        assertEquals(".hidden (1)", keepBothName(".hidden", setOf(".hidden")))
    }

    @Test fun formatSizeUnits() {
        assertEquals("0 B", formatSize(0))
        assertEquals("512 B", formatSize(512))
        assertEquals("1.0 KB", formatSize(1024))
        assertEquals("1.5 MB", formatSize(1536 * 1024))
        assertEquals("Unknown size", formatSize(null))
    }

    @Test fun versionCompare() {
        assertTrue(compareVersions("0.2.0", "0.1.0") > 0)
        assertTrue(compareVersions("v1.0.0", "0.9.9") > 0)
        assertEquals(0, compareVersions("1.2", "1.2.0"))
        assertTrue(compareVersions("0.1.0", "0.2.0") < 0)
        assertEquals(0, compareVersions("v0.1.0", "0.1.0"))
    }

    @Test fun searchFilterMatches() {
        val pdf = FsItem("x", "Report.PDF", false, size = 5000, modifiedAt = 1000)
        assertTrue(SearchFilter(query = "report").matches(pdf))
        assertTrue(SearchFilter(query = ".pdf").matches(pdf))
        assertFalse(SearchFilter(query = "invoice").matches(pdf))
        assertTrue(SearchFilter(kind = FileKind.PDF).matches(pdf))
        assertFalse(SearchFilter(kind = FileKind.IMAGE).matches(pdf))
        assertFalse(SearchFilter(minSize = 6000).matches(pdf))
        assertTrue(SearchFilter(maxSize = 6000).matches(pdf))
    }

    @Test fun kindDetection() {
        assertEquals(FileKind.IMAGE, kindOf("photo.JPG", null, false))
        assertEquals(FileKind.VIDEO, kindOf("clip.mkv", null, false))
        assertEquals(FileKind.APK, kindOf("app.apk", null, false))
        assertEquals(FileKind.FOLDER, kindOf("anything", null, true))
        assertEquals(FileKind.UNKNOWN, kindOf("data.zzz", null, false))
        assertEquals(FileKind.PDF, kindOf("noext", "application/pdf", false))
    }

    @Test fun hiddenFilter() {
        val items = listOf(
            FsItem("a", ".secret", false, isHidden = true),
            FsItem("b", "visible.txt", false),
            FsItem("c", ".thumbnails", true),
        )
        assertEquals(1, filterItems(items, showHidden = false, typeFilter = null).size)
        assertEquals(3, filterItems(items, showHidden = true, typeFilter = null).size)
    }

    @Test fun parseReleaseAvailable() {
        val json = """
        {"tag_name":"v0.2.0","body":"Notes here","html_url":"https://github.com/arybishal/FileSpace/releases/tag/v0.2.0",
         "assets":[{"name":"FileSpace-v0.2.0.apk","browser_download_url":"https://github.com/arybishal/FileSpace/releases/download/v0.2.0/FileSpace-v0.2.0.apk","size":12345}]}
        """.trimIndent()
        val result = UpdateChecker.parseRelease(json, "0.1.0")
        assertTrue(result is UpdateCheck.Available)
        val info = (result as UpdateCheck.Available).info
        assertEquals("0.2.0", info.version)
        assertEquals(12345L, info.apkSize)
        assertTrue(info.apkUrl.endsWith(".apk"))
    }

    @Test fun parseReleaseUpToDateAndNoApk() {
        val same = """{"tag_name":"v0.1.0","assets":[]}"""
        assertTrue(UpdateChecker.parseRelease(same, "0.1.0") is UpdateCheck.UpToDate)
        val noApk = """{"tag_name":"v9.9.9","assets":[{"name":"notes.txt","browser_download_url":"x","size":1}]}"""
        assertTrue(UpdateChecker.parseRelease(noApk, "0.1.0") is UpdateCheck.Failed)
        assertTrue(UpdateChecker.parseRelease("not json", "0.1.0") is UpdateCheck.Failed)
        val evil = """{"tag_name":"v9.9.9","assets":[{"name":"x.apk","browser_download_url":"https://evil.example/x.apk","size":1}]}"""
        assertTrue(UpdateChecker.parseRelease(evil, "0.1.0") is UpdateCheck.Failed)
        assertTrue(!UpdateChecker.isTrustedApkUrl("http://github.com/x.apk"))
    }

    // ---- v0.1.1: back policy (one press = one step, never close) ----
    @Test fun backClosesDialogFirst() {
        assertEquals(BackAction.CLOSE_DIALOG, decideBack(BackState(
            dialogOpen = true, selectionActive = true, folderDepth = 4, routeDepth = 2)))
    }
    @Test fun backClearsSelectionBeforeFolder() {
        assertEquals(BackAction.CLEAR_SELECTION, decideBack(BackState(
            selectionActive = true, folderDepth = 4, routeDepth = 1)))
    }
    @Test fun backFromDeepFolderPopsOneFolder() {
        assertEquals(BackAction.POP_FOLDER, decideBack(BackState(folderDepth = 3, routeDepth = 1)))
    }
    @Test fun backFromBrowserRootPopsRoute() {
        assertEquals(BackAction.POP_ROUTE, decideBack(BackState(folderDepth = 1, routeDepth = 1)))
    }
    @Test fun backFromPreviewSearchCategoryPopsRoute() {
        assertEquals(BackAction.POP_ROUTE, decideBack(BackState(routeDepth = 2, isHomeTab = false)))
    }
    @Test fun backFromNonHomeTabGoesHome() {
        assertEquals(BackAction.GO_HOME_TAB, decideBack(BackState(isHomeTab = false)))
    }
    @Test fun backAtHomeRootPromptsThenExits() {
        assertEquals(BackAction.EXIT_PROMPT, decideBack(BackState()))
        assertEquals(BackAction.EXIT, decideBack(BackState(exitArmed = true)))
    }
    @Test fun backConsumedDuringOnboarding() {
        assertEquals(BackAction.CONSUME, decideBack(BackState(consume = true, exitArmed = true)))
    }

    // ---- v0.1.1: Android folder access classification ----
    @Test fun androidRestrictedPaths() {
        assertEquals(AndroidAccess.RESTRICTED, androidAccessOf("/storage/emulated/0/Android/data"))
        assertEquals(AndroidAccess.RESTRICTED, androidAccessOf("/storage/emulated/0/Android/data/com.example/files"))
        assertEquals(AndroidAccess.RESTRICTED, androidAccessOf("/storage/emulated/0/Android/obb/com.example"))
        assertEquals(AndroidAccess.ANDROID_FOLDER, androidAccessOf("/storage/emulated/0/Android"))
        assertEquals(AndroidAccess.ANDROID_FOLDER, androidAccessOf("/storage/emulated/0/Android/media"))
        assertEquals(AndroidAccess.NORMAL, androidAccessOf("/storage/emulated/0/Download/report.pdf"))
        assertEquals(AndroidAccess.NORMAL, androidAccessOf("/storage/emulated/0/MyAndroid/data"))
    }

    // ---- v0.1.1: device-recent merge, newest first ----
    @Test fun recentMergeNewestFirstAndDedupes() {
        fun item(name: String, added: Long, size: Long = 10) =
            FsItem("content://x/$name$added", name, false, size = size, addedAt = added)
        val merged = mergeRecent(listOf(
            item("old.jpg", 100), item("new.mp4", 300), item("mid.pdf", 200),
            item("new.mp4", 300), // duplicate from another collection
        ), limit = 10)
        assertEquals(listOf("new.mp4", "mid.pdf", "old.jpg"), merged.map { it.name })
        assertEquals(2, mergeRecent(merged, limit = 2).size)
    }
    @Test fun relativeTimeLabels() {
        val now = 10_000_000_000L
        assertEquals("Just now", formatRelative(now - 5_000, now))
        assertEquals("5 min ago", formatRelative(now - 5 * 60_000, now))
        assertEquals("2 hours ago", formatRelative(now - 2 * 3_600_000, now))
        assertEquals("Yesterday", formatRelative(now - 30 * 3_600_000, now))
        assertEquals("3 days ago", formatRelative(now - 3 * 86_400_000, now))
    }

    // ---- v0.1.1: Recycle Bin expiry / purge / metadata ----
    private fun trashEntry(id: String, deletedAt: Long) = TrashEntry(
        id = id, name = "$id.txt", storedName = "${id}_$id.txt",
        originalPath = "/storage/emulated/0/Download/$id.txt",
        originalParentUri = null, originalLabel = "/storage/emulated/0/Download",
        size = 123, isFolder = false, deletedAt = deletedAt)

    @Test fun trashExpiryIsSevenDays() {
        val e = trashEntry("a", deletedAt = 1_000_000L)
        assertEquals(1_000_000L + 7 * DAY_MS, e.expiresAt)
        assertEquals(7, e.daysRemaining(1_000_000L))
        assertEquals(1, e.daysRemaining(1_000_000L + 6 * DAY_MS))
        assertFalse(e.isExpired(1_000_000L + 7 * DAY_MS - 1))
        assertTrue(e.isExpired(1_000_000L + 7 * DAY_MS))
    }
    @Test fun purgeSelectsOnlyExpired() {
        val now = 100 * DAY_MS
        val entries = listOf(
            trashEntry("fresh", now - DAY_MS),
            trashEntry("edge", now - 7 * DAY_MS),
            trashEntry("old", now - 30 * DAY_MS),
        )
        assertEquals(listOf("edge", "old"), expiredEntries(entries, now).map { it.id })
    }
    @Test fun trashMetadataRoundTrip() {
        val entries = listOf(
            trashEntry("a", 111),
            TrashEntry("b", "Folder (1)", "b_Folder (1)", null,
                "content://com.android.externalstorage.documents/tree/primary%3ADownload",
                "Download", 9999, true, 222),
        )
        assertEquals(entries, trashEntriesFromJson(trashEntriesToJson(entries)))
        assertEquals(emptyList<TrashEntry>(), trashEntriesFromJson(null))
        assertEquals(emptyList<TrashEntry>(), trashEntriesFromJson("not json"))
    }
    @Test fun restoreConflictNamingUsesKeepBoth() {
        assertEquals("report (1).pdf",
            keepBothName("report.pdf", setOf("report.pdf", "other.txt")))
    }
    @Test fun trashableClassification() {
        assertTrue(isTrashable(FsItem("/storage/emulated/0/Download/a.txt", "a.txt", false)))
        assertFalse(isTrashable(FsItem(
            "/storage/emulated/0/Android/data/com.x/a.txt", "a.txt", false)))
        assertFalse(isTrashable(FsItem("content://media/external/images/media/1",
            "a.jpg", false, placeId = "recent", canWrite = false)))
        assertTrue(isTrashable(FsItem("content://docs/tree/x/document/y",
            "a.txt", false, placeId = "saf:content://docs/tree/x", canWrite = true)))
    }

    // One-time file-access setup (v0.1.2): ask once at start, never re-nag.
    @Test fun accessSetupShownOnceForExistingInstall() {
        // Existing install, never shown, not granted -> show once.
        assertTrue(shouldShowAccessSetup(
            onboardingDone = true, accessSetupDone = false, allFilesGranted = false))
        // Fresh install: setup lives inside onboarding, not standalone.
        assertFalse(shouldShowAccessSetup(
            onboardingDone = false, accessSetupDone = false, allFilesGranted = false))
    }

    @Test fun accessSetupGoneAfterGrantOrSkip() {
        // Granted: never shown again.
        assertFalse(shouldShowAccessSetup(
            onboardingDone = true, accessSetupDone = false, allFilesGranted = true))
        assertFalse(shouldShowAccessSetup(
            onboardingDone = true, accessSetupDone = true, allFilesGranted = true))
        // Skipped (setup done, not granted): never re-nagged.
        assertFalse(shouldShowAccessSetup(
            onboardingDone = true, accessSetupDone = true, allFilesGranted = false))
    }

    @Test fun accessSetupSilentlyCompletesWhenAlreadyGranted() {
        assertTrue(shouldSilentlyCompleteAccessSetup(
            accessSetupDone = false, allFilesGranted = true))
        assertFalse(shouldSilentlyCompleteAccessSetup(
            accessSetupDone = false, allFilesGranted = false))
        assertFalse(shouldSilentlyCompleteAccessSetup(
            accessSetupDone = true, allFilesGranted = true))
    }

    @Test fun browseNeverShowsAccessCard() {
        for (done in listOf(true, false)) for (granted in listOf(true, false)) {
            assertFalse(showBrowseAccessCard(done, granted))
        }
    }

    @Test fun scrollStateKeysStablePerDestination() {
        assertEquals(scrollStateKey("browser:internal:/storage/emulated/0/Download"),
            scrollStateKey("browser:internal:/storage/emulated/0/Download"))
        assertNotEquals(scrollStateKey("browser:internal:/a"),
            scrollStateKey("browser:internal:/b"))
        assertNotEquals(scrollStateKey("browse"), scrollStateKey("recent-home"))
        assertEquals("root", scrollStateKey("  "))
    }

    @Test fun scrollAnchorResolvesByKeyExactly() {
        val keys = (0 until 50).map { "item-$it" }
        // Entered folder from row 27 (header 3 => absolute 30), back
        // must land on the same row even if list reloaded.
        val anchor = ScrollAnchor("item-27", index = 30, offsetPx = 41)
        assertEquals(30, resolveAnchorIndex(anchor, keys, headerCount = 3))
        // Content changed above: key still wins over stale index.
        val shifted = listOf("new-a", "new-b") + keys
        assertEquals(32, resolveAnchorIndex(anchor, shifted, headerCount = 3))
        // Anchored item deleted: fall back to clamped recorded index.
        val gone = ScrollAnchor("deleted", index = 30, offsetPx = 0)
        assertEquals(30, resolveAnchorIndex(gone, keys, headerCount = 3))
        assertEquals(52, resolveAnchorIndex(
            ScrollAnchor("deleted", index = 999, offsetPx = 0), keys, headerCount = 3))
        assertEquals(0, resolveAnchorIndex(anchor, emptyList(), headerCount = 3))
        // No header (folder browser): index is the row itself.
        assertEquals(27, resolveAnchorIndex(
            ScrollAnchor("item-27", 27, 12), keys, headerCount = 0))
    }

    @Test fun webDavRootUrls() {
        assertEquals("https://cloud.example.com/remote.php/dav/files/bishal/",
            webDavRootUrl(CloudProvider.NEXTCLOUD, "cloud.example.com", "bishal"))
        assertEquals("https://cloud.example.com/remote.php/dav/files/bishal/",
            webDavRootUrl(CloudProvider.OWNCLOUD,
                "https://cloud.example.com/remote.php/dav/files/bishal/", "bishal"))
        assertEquals("https://dav.example.com/files/",
            webDavRootUrl(CloudProvider.WEBDAV, "https://dav.example.com/files", "u"))
        assertEquals("https://dav.example.com/a%20b.txt",
            remoteChildUrl("https://dav.example.com/", "a b.txt"))
    }

    @Test fun propfindParsing() {
        val xml = """<?xml version="1.0"?>
        <d:multistatus xmlns:d="DAV:">
          <d:response><d:href>/remote.php/dav/files/u/</d:href>
            <d:propstat><d:prop><d:displayname>u</d:displayname>
            <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
          </d:response>
          <d:response><d:href>/remote.php/dav/files/u/Photos/</d:href>
            <d:propstat><d:prop><d:displayname>Photos</d:displayname>
            <d:getlastmodified>Wed, 25 Dec 2026 10:00:00 GMT</d:getlastmodified>
            <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
          </d:response>
          <d:response><d:href>/remote.php/dav/files/u/report%20final.pdf</d:href>
            <d:propstat><d:prop><d:displayname>report final.pdf</d:displayname>
            <d:getcontentlength>12345</d:getcontentlength>
            <d:getlastmodified>2026-12-24T09:30:00Z</d:getlastmodified>
            <d:resourcetype/></d:prop></d:propstat>
          </d:response>
        </d:multistatus>"""
        val items = parsePropfind(xml, "/remote.php/dav/files/u/")
        assertEquals(2, items.size)
        assertEquals("Photos", items[0].name); assertTrue(items[0].isFolder)
        assertEquals("report final.pdf", items[1].name)
        assertFalse(items[1].isFolder); assertEquals(12345L, items[1].size)
        assertNotNull(items[0].modifiedAt); assertNotNull(items[1].modifiedAt)
    }
}

class RenameLogicTest {
    @org.junit.Test fun mediaStoreIdsDetected() {
        org.junit.Assert.assertTrue(isMediaStoreId("content://media/external/images/media/123"))
        org.junit.Assert.assertTrue(isMediaStoreId("content://media/external/file/9"))
        org.junit.Assert.assertFalse(isMediaStoreId("content://com.android.externalstorage.documents/tree/primary%3ADownload"))
        org.junit.Assert.assertFalse(isMediaStoreId("/storage/emulated/0/Download/a.jpg"))
    }
    @org.junit.Test fun extensionChangeWarns() {
        org.junit.Assert.assertTrue(extensionChanged("a.jpg", "a.png"))
        org.junit.Assert.assertTrue(extensionChanged("a.jpg", "a"))
        org.junit.Assert.assertFalse(extensionChanged("a.jpg", "b.JPG"))
        org.junit.Assert.assertFalse(extensionChanged("README", "notes"))
    }
}
