package com.arybishal.filespace

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class Route {
    data class Browser(val place: Place, val startId: String, val startLabel: String) : Route()
    data class Category(val category: FileEngine.Category) : Route()
    object Search : Route()
    object Transfers : Route()
    data class Preview(val item: FsItem, val siblings: List<FsItem>) : Route()
    data class Archive(val item: FsItem) : Route()
    object AllBookmarks : Route()
    object AllRecents : Route()
    object RecentAll : Route()
    object RecycleBin : Route()
    object Cloud : Route()
    object AddCloud : Route()
    data class RemoteBrowser(val accountId: String, val rootUrl: String, val title: String) : Route()
    object Storage : Route()
    object Ftp : Route()
    object Cleanup : Route()
    object Settings : Route()
    object Vault : Route()
}

// Reference bottom bar: exactly two tabs, Recent and Browse.
// Cloud / Storage / Settings / Recycle Bin / Transfers live in the
// header menu and as pushed routes — no feature removed.
enum class Tab(val label: String, val icon: ImageVector) {
    RECENT("Recent", FsIcons.Clock), BROWSE("Browse", FsIcons.Folder),
    GALLERY("Gallery", FsIcons.Image),
}

class AppState(
    val context: Context,
    val store: Store,
    val scope: CoroutineScope,
) {
    var settings by mutableStateOf(AppSettings())
    var bookmarks by mutableStateOf<List<Bookmark>>(emptyList())
    var recents by mutableStateOf<List<RecentItem>>(emptyList())
    var safPlaces by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var folderPrefs by mutableStateOf<Map<String, FolderPrefs>>(emptyMap())
    var recentSearches by mutableStateOf<List<String>>(emptyList())
    var clipboard by mutableStateOf<List<FsItem>>(emptyList())
    var clipboardMove by mutableStateOf(false)
    // Batch B operation engine state: one operation at a time,
    // real progress + working cancel + per-item report + journal.
    var opProgress by mutableStateOf<OpProgress?>(null)
    var transferHistory by mutableStateOf<List<TransferRecord>>(emptyList())
    var opReport by mutableStateOf<OpReport?>(null)
    @Volatile var opCancelRequested = false
    @Volatile private var currentJournal: OperationJournal? = null
    @Volatile private var lastProgressAtMs = 0L
    val operationRunning: Boolean get() = opProgress != null

    /** Call on Dispatchers.IO before the engine starts: writes the
     *  process-death journal and arms progress/cancel. */
    fun beginOperation(title: String, items: List<JournalItem>) {
        opCancelRequested = false
        val journal = OperationJournal(title, System.currentTimeMillis(), items)
        currentJournal = journal
        JournalStore.write(context, journal)
        opProgress = OpProgress(title, 0, 0, items.firstOrNull()?.name ?: "",
            0, items.size, journal.startedAtMs)
    }

    /** Engine progress callback (IO thread); throttled for Compose. */
    fun updateProgress(progress: OpProgress) {
        val now = System.currentTimeMillis()
        val complete = progress.itemsDone >= progress.itemsTotal
        if (!complete && now - lastProgressAtMs < 150) return
        lastProgressAtMs = now
        opProgress = progress.copy(cancelling = opCancelRequested)
    }

    fun journalItemStarted(name: String) = journalItem(name, JournalItemStatus.IN_PROGRESS)
    fun journalItemResult(result: OpItemResult) = journalItem(
        result.name,
        when (result.status) {
            OpItemStatus.SUCCEEDED -> JournalItemStatus.DONE
            OpItemStatus.SKIPPED -> JournalItemStatus.SKIPPED
            OpItemStatus.CANCELLED -> JournalItemStatus.CANCELLED
            else -> JournalItemStatus.FAILED
        }, result.reason)

    private fun journalItem(name: String, status: JournalItemStatus, detail: String? = null) {
        val journal = currentJournal ?: return
        val index = journal.indexOfActive(name)
        if (index < 0) return
        val updated = journal.withItem(index, status, detail)
        currentJournal = updated
        JournalStore.write(context, updated)
    }

    fun cancelOperation() {
        opCancelRequested = true
        opProgress = opProgress?.copy(cancelling = true)
    }

    /** Clears progress + journal; shows the full report when there
     *  is anything to explain, otherwise a one-line snackbar. */
    fun finishOperation(report: OpReport, successMessage: String? = null,
                        suppressSnackbar: Boolean = false) {
        // Transfer files screen: keep the real outcome (Batch B engine).
        val record = TransferRecord(report.title, System.currentTimeMillis(),
            report.summaryLine(), report.items, report.cancelled)
        transferHistory = (listOf(record) + transferHistory).take(50)
        val historySnapshot = transferHistory
        scope.launch {
            withContext(Dispatchers.IO) {
                TransferHistoryStore.write(context, historySnapshot)
            }
        }
        FileEngine.invalidateFolderSizes()
        opProgress = null
        currentJournal = null
        scope.launch { withContext(Dispatchers.IO) { JournalStore.clear(context) } }
        if (report.needsReport) opReport = report
        else if (!suppressSnackbar) snackbar(successMessage ?: report.summaryLine())
    }
    var snackbar: (String) -> Unit = {}
    /** Snackbar with one action (e.g. Undo delete). Set by root. */
    var snackbarWithAction: (String, String, () -> Unit) -> Unit =
        { msg, _, _ -> snackbar(msg) }
    var openRoute: (Route) -> Unit = {}
    var goBack: () -> Unit = {}
    var switchTab: (Tab) -> Unit = {}
    var resumeTick by mutableStateOf(0)
    var pendingInstallItem: FsItem? = null
    var cloudAccounts by mutableStateOf<List<CloudAccount>>(emptyList())
    fun refreshCloudAccounts() {
        scope.launch {
            cloudAccounts = withContext(Dispatchers.IO) { CloudStore(context).accounts() }
        }
    }
    // Retained per-destination scroll states: back navigation restores
    // the exact position instead of resetting to top (v0.1.2 fix).
    // Bounded (Batch D): evicting an old scroll state only loses a
    // remembered position, never data.
    val listScrollStates = BoundedCache<String, LazyListState>(maxEntries = 24)
    val gridScrollStates = BoundedCache<String, LazyGridState>(maxEntries = 12)
    fun listState(key: String): LazyListState =
        listScrollStates.getOrPut(scrollStateKey(key)) { LazyListState() }
    fun gridState(key: String): LazyGridState =
        gridScrollStates.getOrPut(scrollStateKey(key)) { LazyGridState() }

    // v0.1.3 scroll root-cause fix. v0.1.2 retained LazyListState but
    // Browse/Recent recomposed on return with data=null, so the list
    // held only a few placeholder items and Compose clamped the
    // retained index to near the top before data reloaded. Listings
    // are now cached in AppState (survives route disposal), screens
    // initialise from cache and refresh in place without nulling, and
    // an explicit anchor (item key + pixel offset) is recorded and
    // re-applied after load as a second guarantee.
    val scrollAnchors = BoundedCache<String, ScrollAnchor>(maxEntries = 64)
    val folderCache = BoundedCache<String, List<FsItem>>(
        maxEntries = 24, maxWeight = 30_000) { it.size.toLong() }
    val categoryCache = BoundedCache<String, List<FsItem>>(
        maxEntries = 16, maxWeight = 20_000) { it.size.toLong() }
    val remoteCache = BoundedCache<String, List<RemoteItem>>(
        maxEntries = 24, maxWeight = 20_000) { it.size.toLong() }
    val browserStacks = BoundedCache<String, List<Pair<String, String>>>(maxEntries = 32)
    val remoteStacks = BoundedCache<String, List<Pair<String, String>>>(maxEntries = 32)

    /** Remove a deleted/renamed item from every listing cache so
     *  returning to the list never flashes the stale row. Scroll
     *  anchors are untouched — exact position still restores. */
    fun invalidateItemCaches(itemId: String) {
        folderCache.updateAll { _, v -> v.filterNot { it.id == itemId } }
        categoryCache.updateAll { _, v -> v.filterNot { it.id == itemId } }
        browseCache = browseCache?.filterNot { it.id == itemId }
        recentCache = recentCache?.filterNot { it.id == itemId }
        recentAllCache = recentAllCache?.filterNot { it.id == itemId }
        searchCacheResults = searchCacheResults?.filterNot { it.id == itemId }
        FileEngine.invalidateFolderSizes()
    }

    /** onTrimMemory (Batch D): shed listing/thumbnail caches under
     *  pressure; keep scroll anchors + folder stacks (tiny, and they
     *  are the exact-restore guarantee) until critical. */
    fun trimCaches(level: Int) {
        ThumbCache.trim(level)
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                folderCache.clear(); categoryCache.clear(); remoteCache.clear()
                browseCache = null; recentCache = null; recentAllCache = null
                searchCacheResults = null
                listScrollStates.trimTo(4); gridScrollStates.trimTo(2)
            }
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                folderCache.trimTo(6); categoryCache.trimTo(4)
                remoteCache.trimTo(6); recentAllCache = null
            }
        }
    }
    var browseCache: List<FsItem>? = null
    var browseCountsCache: Map<String, Int?> = emptyMap()
    var recentCache: List<FsItem>? = null
    var recentAllCache: List<FsItem>? = null
    var searchCacheQuery: String = ""
    var searchCacheKind: FileKind? = null
    var searchCacheResults: List<FsItem>? = null

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val new = transform(settings)
        settings = new
        scope.launch { store.update({ new }, settings) }
    }

    fun addRecent(item: FsItem) {
        val entry = RecentItem(item.placeId, item.id, item.name, item.isFolder, System.currentTimeMillis())
        recents = (listOf(entry) + recents.filterNot { it.itemId == item.id }).take(200)
        scope.launch { store.saveRecents(recents) }
    }

    fun isBookmarked(item: FsItem) = bookmarks.any { it.itemId == item.id }

    fun toggleBookmark(item: FsItem) {
        bookmarks = if (isBookmarked(item)) bookmarks.filterNot { it.itemId == item.id }
        else bookmarks + Bookmark(item.placeId, item.id, item.name, item.isFolder, System.currentTimeMillis())
        scope.launch { store.saveBookmarks(bookmarks) }
        snackbar(if (isBookmarked(item)) "Bookmarked ${item.name}" else "Bookmark removed")
    }

    fun prefsFor(folderId: String): FolderPrefs =
        folderPrefs[folderId] ?: FolderPrefs(
            sortKey = settings.defaultSort, ascending = settings.sortAscending,
            foldersFirst = settings.foldersFirst, viewMode = settings.defaultView,
        )

    fun savePrefs(folderId: String, prefs: FolderPrefs) {
        folderPrefs = folderPrefs + (folderId to prefs)
        scope.launch { store.saveFolderPrefs(folderPrefs) }
    }

    // Places involve volume stats + SAF existence queries: computed
    // on IO and cached here, so composition never does that work
    // (Batch C main-thread fix). places() is a pure cache read.
    var placesCache by mutableStateOf<List<Place>>(emptyList())
    fun refreshPlaces() {
        val saf = safPlaces
        scope.launch {
            placesCache = withContext(Dispatchers.IO) {
                FileEngine.places(context, saf)
            }
        }
    }
    fun places(): List<Place> = placesCache

    /** APK tap = direct package installer (user 2026-12-27), never
     *  options/preview. Long-press/overflow still shows options. */
    fun installApk(item: FsItem) {
        if (!UpdateChecker.canInstall(context)) {
            pendingInstallItem = item
            snackbar("Allow FileSpace to install apps, then it opens the installer")
            runCatching { context.startActivity(UpdateChecker.unknownSourcesIntent(context)) }
                .onFailure { snackbar("Could not open install permission settings: ${it.message}") }
            return
        }
        runCatching {
            val uri = FileEngine.itemUri(context, item)
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }.onFailure { snackbar("Could not open installer for ${item.name}: ${it.message}") }
    }

    fun openItem(item: FsItem, siblings: List<FsItem>) {
        addRecent(item)
        if (!item.isFolder && (item.kind == FileKind.APK ||
                item.name.endsWith(".apk", ignoreCase = true))) {
            installApk(item)
        } else if (item.isFolder) {
            val place = places().firstOrNull { it.id == item.placeId }
                ?: Place(item.placeId, "Folder", PlaceKind.INTERNAL, item.id)
            openRoute(Route.Browser(place, item.id, item.name))
        } else if (isZipItem(item)) {
            openRoute(Route.Archive(item))
        } else {
            // Swipe pager must always contain the opened item, from
            // every entry (Favorites/Recent history included).
            val withItem = if (siblings.any { it.id == item.id }) siblings
                else listOf(item) + siblings
            openRoute(Route.Preview(item, withItem))
        }
    }
}

/** Exact scroll anchor: first visible item key + pixel offset. */
data class ScrollAnchor(val itemKey: String?, val index: Int, val offsetPx: Int)

/** Resolve anchor to an absolute list index. Key wins (content may
 *  have changed); falls back to the recorded index, clamped. */
fun resolveAnchorIndex(anchor: ScrollAnchor, keys: List<String>, headerCount: Int): Int {
    if (keys.isEmpty()) return 0
    val byKey = anchor.itemKey?.let { keys.indexOf(it) } ?: -1
    val rel = if (byKey >= 0) byKey else (anchor.index - headerCount).coerceIn(0, keys.lastIndex)
    return headerCount + rel
}

/** Record + restore exact scroll position for a list. Restoration
 *  runs once when real items exist; recording only starts after
 *  restoration and only while real items are present, so a loading
 *  placeholder can never overwrite the anchor with a clamped value. */
@Composable
fun TrackScrollAnchor(state: AppState, key: String, listState: LazyListState,
                      keys: List<String>, headerCount: Int = 0, ready: Boolean = true) {
    val anchorKey = scrollStateKey(key)
    var restored by remember(anchorKey) { mutableStateOf(false) }
    // ready=false while a progressive listing is still streaming:
    // restoring against a partial list would clamp the anchor.
    LaunchedEffect(anchorKey, keys.isNotEmpty(), ready) {
        if (!restored && ready && keys.isNotEmpty()) {
            state.scrollAnchors[anchorKey]?.let { anchor ->
                val target = resolveAnchorIndex(anchor, keys, headerCount)
                if (listState.firstVisibleItemIndex != target ||
                    listState.firstVisibleItemScrollOffset != anchor.offsetPx) {
                    listState.scrollToItem(target, anchor.offsetPx)
                }
            }
            restored = true
        }
    }
    LaunchedEffect(anchorKey, restored, keys, ready) {
        if (!restored || !ready || keys.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            val rel = index - headerCount
            if (rel in keys.indices) {
                state.scrollAnchors[anchorKey] = ScrollAnchor(keys[rel], index, offset)
            }
        }
    }
}

@Composable
fun TrackGridAnchor(state: AppState, key: String, gridState: LazyGridState,
                    keys: List<String>, ready: Boolean = true) {
    val anchorKey = scrollStateKey(key)
    var restored by remember(anchorKey) { mutableStateOf(false) }
    LaunchedEffect(anchorKey, keys.isNotEmpty(), ready) {
        if (!restored && ready && keys.isNotEmpty()) {
            state.scrollAnchors[anchorKey]?.let { anchor ->
                val target = resolveAnchorIndex(anchor, keys, 0)
                if (gridState.firstVisibleItemIndex != target ||
                    gridState.firstVisibleItemScrollOffset != anchor.offsetPx) {
                    gridState.scrollToItem(target, anchor.offsetPx)
                }
            }
            restored = true
        }
    }
    LaunchedEffect(anchorKey, restored, keys, ready) {
        if (!restored || !ready || keys.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            if (index in keys.indices) {
                state.scrollAnchors[anchorKey] = ScrollAnchor(keys[index], index, offset)
            }
        }
    }
}

/** Smooth incoming-screen motion: 240ms slide+fade forward, reverse
 *  on back, gentle fade on tab switch, fade+scale for preview.
 *  Incoming only (no outgoing copy), opaque background behind, so
 *  no flash and the restored list is already in place underneath. */
@Composable
fun NavMotion(contentKey: String, depth: Int, preview: Boolean = false,
              tabIndex: Int = -1,
              content: @Composable () -> Unit) {
    var prevDepth by remember { mutableStateOf(depth) }
    var prevTab by remember { mutableStateOf(tabIndex) }
    // Tab switch slides in tab order (Recent<Browse<Gallery), pushed
    // screens slide forward, back slides reverse — incoming only,
    // opaque, no fade, so no ghost double-text.
    val direction = when {
        depth > prevDepth -> 1
        depth < prevDepth -> -1
        tabIndex >= 0 && prevTab >= 0 && tabIndex != prevTab ->
            if (tabIndex > prevTab) 1 else -1
        else -> 0
    }
    val progress = remember(contentKey) { Animatable(0f) }
    val animate = rememberAnimationsEnabled()
    LaunchedEffect(contentKey) {
        prevDepth = depth; prevTab = tabIndex
        if (animate) progress.animateTo(1f, MotionTokens.nav())
        else progress.snapTo(1f) // system animations off: instant
    }
    val density = LocalDensity.current
    val slidePx = with(density) { 44.dp.toPx() }
    Box(Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .graphicsLayer {
            val p = progress.value
            // No fade (v0.2.1 video): fading made both tabs' text
            // ghost/overlap mid-transition. Slide/scale only.
            alpha = 1f
            translationX = (1f - p) * direction * slidePx
            if (preview) {
                val sc = 0.97f + 0.03f * p
                scaleX = sc; scaleY = sc
            }
        }) { content() }
}

fun hasMediaPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= 33) {
        listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED } ||
            (Build.VERSION.SDK_INT >= 34 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
                PackageManager.PERMISSION_GRANTED)
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }
}

fun mediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 34) arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    else if (Build.VERSION.SDK_INT >= 33) arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_AUDIO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

@Composable
fun FileSpaceRoot(shortcut: ShortcutRequest? = null,
                  onShortcutConsumed: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Store(context.applicationContext) }
    val state = remember { AppState(context.applicationContext, store, scope) }
    DisposableEffect(state) {
        FileSpaceApp.trimHandler = { level -> state.trimCaches(level) }
        onDispose { FileSpaceApp.trimHandler = null }
    }
    val settings by store.settings.collectAsState(initial = store.initialSettings())
    val bookmarks by store.bookmarks.collectAsState(initial = emptyList())
    val recents by store.recents.collectAsState(initial = emptyList())
    val safPlaces by store.safPlaces.collectAsState(initial = emptyList())
    val folderPrefs by store.folderPrefs.collectAsState(initial = emptyMap())
    val recentSearches by store.recentSearches.collectAsState(initial = emptyList())
    LaunchedEffect(settings) { state.settings = settings }
    LaunchedEffect(bookmarks) { state.bookmarks = bookmarks }
    LaunchedEffect(recents) { state.recents = recents }
    LaunchedEffect(safPlaces) { state.safPlaces = safPlaces; state.refreshPlaces() }
    LaunchedEffect(state.resumeTick) {
        state.refreshPlaces()
        // Resume APK install after unknown-sources permission grant.
        state.pendingInstallItem?.let { pending ->
            if (UpdateChecker.canInstall(context)) {
                state.pendingInstallItem = null
                state.installApk(pending)
            }
        }
    }
    LaunchedEffect(folderPrefs) { state.folderPrefs = folderPrefs }
    LaunchedEffect(recentSearches) { state.recentSearches = recentSearches }

    FileSpaceTheme(settings.themeMode, settings.amoled, settings.dynamicColor,
            settings.glassEnabled, settings.glassIntensity,
            reduceMotion = settings.reduceMotion,
            reduceTransparency = settings.reduceTransparency) {
        var tab by remember { mutableStateOf(Tab.BROWSE) }
        var stack by remember { mutableStateOf<List<Route>>(emptyList()) }
        val snackbarHost = remember { SnackbarHostState() }
        state.snackbar = { msg -> scope.launch {
            snackbarHost.currentSnackbarData?.dismiss()
            snackbarHost.showSnackbar(msg) } }
        state.snackbarWithAction = { msg, label, action ->
            scope.launch {
                val result = snackbarHost.showSnackbar(
                    message = msg, actionLabel = label,
                    duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) action()
            }
        }
        state.openRoute = { route -> stack = stack + route }
        state.goBack = { if (stack.isNotEmpty()) stack = stack.dropLast(1) }
        state.switchTab = { t -> tab = t; stack = emptyList() }

        // Update check state
        var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
        var updateStatus by remember { mutableStateOf<String?>(null) }
        var downloading by remember { mutableStateOf<Pair<Long, Long>?>(null) }
        var pendingInstall by remember { mutableStateOf<File?>(null) }
        var showInstallGuide by remember { mutableStateOf(false) }

        fun runUpdateCheck(manual: Boolean) {
            scope.launch {
                if (manual) updateStatus = "Checking for updates…"
                val result = withContext(Dispatchers.IO) { UpdateChecker.check(BuildConfig.VERSION_NAME) }
                state.updateSettings { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
                when (result) {
                    is UpdateCheck.Available -> {
                        updateStatus = null
                        if (manual || result.info.version != settings.skippedUpdateVersion) {
                            updateInfo = result.info
                        }
                    }
                    is UpdateCheck.UpToDate -> if (manual) updateStatus = "FileSpace ${result.current} is the latest version."
                    is UpdateCheck.Failed -> if (manual) updateStatus = result.message
                }
            }
        }

        LaunchedEffect(Unit) {
            // Transfer history must be loaded before any operation
            // finishes, or the first finish would overwrite older records.
            if (state.transferHistory.isEmpty()) {
                state.transferHistory = withContext(Dispatchers.IO) {
                    TransferHistoryStore.read(context)
                }
            }
            // Batch B: process-death journal + trash orphans + purge.
            val recovery = withContext(Dispatchers.IO) {
                runCatching {
                    val adopted = Trash.recoverOrphans(context)
                    purgeBinWithRetention(context, settings.binRetentionDays)
                    val journal = JournalStore.read(context)
                    if (journal == null) {
                        if (adopted.isEmpty()) null else OpReport(
                            title = "Recycle Bin recovered",
                            items = adopted.map {
                                OpItemResult(it, OpItemStatus.SUCCEEDED,
                                    "found in the bin without an index entry — adopted; " +
                                    "restore will put it in Download")
                            })
                    } else {
                        val partialNotes = cleanJournalPartials(journalPartialDirs(journal))
                        JournalStore.clear(context)
                        journalRecoveryReport(journal, partialNotes +
                            adopted.map { "Recovered \"$it\" into the Recycle Bin" })
                    }
                }.getOrNull()
            }
            if (recovery != null) state.opReport = recovery
            // Quiet check at most every 6 hours; never blocks use.
            if (System.currentTimeMillis() - settings.lastUpdateCheck > 6 * 60 * 60 * 1000) {
                runUpdateCheck(manual = false)
            }
        }

        fun startDownload(info: UpdateInfo) {
            scope.launch {
                downloading = 0L to info.apkSize
                try {
                    val apk = withContext(Dispatchers.IO) {
                        UpdateChecker.download(context, info) { done, total ->
                            scope.launch { downloading = done to total }
                        }
                    }
                    downloading = null
                    updateInfo = null
                    if (UpdateChecker.canInstall(context)) {
                        context.startActivity(UpdateChecker.installIntent(context, apk))
                    } else {
                        pendingInstall = apk
                        showInstallGuide = true
                    }
                } catch (e: Exception) {
                    downloading = null
                    updateStatus = e.message ?: "Download failed. Try again."
                }
            }
        }

        // App lock (v0.4.0): locked on launch when enabled + PIN set,
        // and again on resume after >30s in background. Enabling it in
        // Settings does not lock the current session immediately.
        val hasLockPin = remember(settings.appLockEnabled, state.resumeTick) {
            LockPin.hasPin(context) }
        val lockRequired = settings.appLockEnabled && hasLockPin
        var locked by remember {
            mutableStateOf(settings.appLockEnabled && LockPin.hasPin(context)) }
        var backgroundedAt by remember { mutableStateOf(0L) }

        // Live mount/unmount (USB/OTG/SD): refresh places + lists.
        DisposableEffect(Unit) {
            if (Build.VERSION.SDK_INT < 30) return@DisposableEffect onDispose { }
            val sm = context.getSystemService(android.os.storage.StorageManager::class.java)
            val callback = object :
                android.os.storage.StorageManager.StorageVolumeCallback() {
                override fun onStateChanged(
                    volume: android.os.storage.StorageVolume) {
                    state.refreshPlaces()
                    state.resumeTick++
                    val label = runCatching { volume.getDescription(context) }
                        .getOrNull() ?: "Storage"
                    state.snackbar("Storage changed: $label (${volume.state})")
                }
            }
            runCatching {
                sm?.registerStorageVolumeCallback(
                    java.util.concurrent.Executors.newSingleThreadExecutor(), callback)
            }
            onDispose { runCatching { sm?.unregisterStorageVolumeCallback(callback) } }
        }

        // Home-screen shortcut: open folder in Browser / file in
        // Preview. Pushed behind the lock gate when locked.
        LaunchedEffect(shortcut?.at) {
            val req = shortcut ?: return@LaunchedEffect
            val item = FsItem(req.path, req.name, req.isFolder,
                placeId = req.placeId)
            if (req.isFolder) {
                val place = state.places().firstOrNull { it.id == req.placeId }
                    ?: Place(req.placeId, req.name, PlaceKind.INTERNAL, req.path)
                stack = stack + Route.Browser(place, req.path, req.name)
            } else {
                stack = stack + Route.Preview(item, listOf(item))
            }
            onShortcutConsumed()
        }

        // Resume install after user grants "install unknown apps".
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                    backgroundedAt = System.currentTimeMillis()
                }
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    if (lockRequired && backgroundedAt > 0 &&
                        System.currentTimeMillis() - backgroundedAt > 30_000) {
                        locked = true
                    }
                    backgroundedAt = 0L
                    state.resumeTick++ // refresh Recent/Browse/all-files state
                    val apk = pendingInstall
                    if (apk != null && UpdateChecker.canInstall(context)) {
                        pendingInstall = null
                        showInstallGuide = false
                        runCatching { context.startActivity(UpdateChecker.installIntent(context, apk)) }
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val current = stack.lastOrNull()
        // One-time file-access setup: asked once at the start, never again.
        val allFilesGranted = state.resumeTick.let { FileEngine.isAllFilesAccess() }
        LaunchedEffect(settings.accessSetupDone, allFilesGranted) {
            if (shouldSilentlyCompleteAccessSetup(settings.accessSetupDone, allFilesGranted)) {
                state.updateSettings { it.copy(accessSetupDone = true) }
            }
        }
        val showAccessSetup = shouldShowAccessSetup(
            settings.onboardingDone, settings.accessSetupDone, allFilesGranted)

        // Single root back policy (Navigation.kt decideBack): one press =
        // one step. Browser registers its own handler for selection /
        // folder levels / sheets and wins while it is on screen; dialogs
        // and sheets consume back in their own windows first.
        var exitArmedAt by remember { mutableStateOf(0L) }
        BackHandler {
            val action = decideBack(BackState(
                routeDepth = stack.size,
                isHomeTab = tab == Tab.RECENT,
                exitArmed = System.currentTimeMillis() - exitArmedAt < 2000,
                consume = !settings.onboardingDone || showAccessSetup,
            ))
            when (action) {
                BackAction.POP_ROUTE -> stack = stack.dropLast(1)
                BackAction.GO_HOME_TAB -> tab = Tab.RECENT
                BackAction.EXIT_PROMPT -> {
                    exitArmedAt = System.currentTimeMillis()
                    state.snackbar("Press back again to exit")
                }
                BackAction.EXIT -> (context as? Activity)?.finish()
                else -> { /* dialog/selection/folder handled by child screens */ }
            }
        }

        Scaffold(
            snackbarHost = {
                SnackbarHost(snackbarHost) { data ->
                    Box(Modifier.fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .glassTint(RoundedCornerShape(999.dp), GlassTokens.PanelAlpha)
                        .padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(data.visuals.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f))
                            data.visuals.actionLabel?.let { label ->
                                TextButton(onClick = { data.performAction() },
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(label, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)
                .background(MaterialTheme.colorScheme.background)) {
              // Liquid Glass topology: ONLY the screen content is
              // recorded; the floating nav pill is a sibling ABOVE
              // that layer and blurs what scrolls under it. Pushed
              // screens are not recorded at root (their own bars use
              // tint or their own backdrop) — max 2 real-blur
              // surfaces per screen.
              val rootBackdrop = rememberGlassBackdrop()
              Box(Modifier.fillMaxSize().then(
                  if (current == null) Modifier.recordGlassContent(rootBackdrop)
                  else Modifier)) {
              val motionKey = when (val r = current) {
                  null -> "tab:$tab"
                  is Route.Browser -> "browser:${r.place.id}:${r.startId}"
                  is Route.Preview -> "preview:${r.item.id}"
                  is Route.Archive -> "archive:${r.item.id}"
                  is Route.Category -> "category:${r.category.key}"
                  is Route.RemoteBrowser -> "remote:${r.accountId}:${r.rootUrl}"
                  else -> r.javaClass.simpleName
              }
              NavMotion(motionKey, stack.size, preview = current is Route.Preview,
                tabIndex = if (current == null) tab.ordinal else -1) {
                when (val route = current) {
                    null -> when (tab) {
                        Tab.RECENT -> RecentHomeScreen(state)
                        Tab.BROWSE -> BrowseScreen(state)
                        Tab.GALLERY -> GalleryScreen(state)
                    }
                    is Route.Browser -> BrowserScreen(state, route.place, route.startId, route.startLabel)
                    is Route.Category -> CategoryScreen(state, route.category)
                    is Route.Search -> SearchScreen(state)
                    is Route.Transfers -> TransfersScreen(state)
                    is Route.Preview -> PreviewScreen(state, route.item, route.siblings)
                    is Route.Archive -> ArchiveScreen(state, route.item)
                    is Route.AllBookmarks -> BookmarkListScreen(state)
                    is Route.AllRecents -> RecentListScreen(state)
                    is Route.RecentAll -> RecentAllScreen(state)
                    is Route.RecycleBin -> RecycleBinScreen(state)
                    is Route.Cloud -> CloudScreen(state)
                    is Route.AddCloud -> AddCloudScreen(state)
                    is Route.RemoteBrowser -> RemoteBrowserScreen(
                        state, route.accountId, route.rootUrl, route.title)
                    is Route.Storage -> StorageScreen(state)
                    is Route.Ftp -> FtpScreen(state)
                    is Route.Cleanup -> CleanupScreen(state)
                    is Route.Vault -> VaultScreen(state)
                    is Route.Settings -> SettingsScreen(state,
                        updateStatus = updateStatus,
                        onCheckUpdate = { runUpdateCheck(manual = true) })
                }
              }
              }
              if (current == null) {
                  // Floating Liquid Glass tab pill. iPhone-style
                  // press-drag (v0.2.1): indicator follows finger
                  // (spring), midpoint crossing highlights, release
                  // commits; tap still works; drag consumed here.
                  var pillWidthPx by remember { mutableStateOf(1) }
                  var dragFrac by remember { mutableStateOf<Float?>(null) }
                  val pillHaptics = LocalHapticFeedback.current
                  val dragTarget = dragFrac?.let {
                      Tab.entries[tabIndexForFraction(it, Tab.entries.size)] }
                  val indicatorPos by animateFloatAsState(
                      targetValue = dragFrac?.let {
                          (it * Tab.entries.size - 0.5f)
                              .coerceIn(0f, (Tab.entries.size - 1).toFloat())
                      } ?: tab.ordinal.toFloat(),
                      animationSpec = MotionTokens.pillSpring(),
                      label = "tabIndicator")
                  Box(
                      Modifier.align(Alignment.BottomCenter)
                          .navigationBarsPadding()
                          .padding(horizontal = 34.dp, vertical = 10.dp)
                          .fillMaxWidth()
                          .heightIn(min = 56.dp)
                          .glassSurface(rootBackdrop, RoundedCornerShape(999.dp))
                          .clip(RoundedCornerShape(999.dp))
                          .pointerInput(Unit) {
                              var lastDragTarget: Tab? = null
                              detectHorizontalDragGestures(
                                  onDragStart = { off ->
                                      dragFrac = off.x / size.width.toFloat() },
                                  onHorizontalDrag = { change, _ ->
                                      change.consume()
                                      val f = change.position.x / size.width.toFloat()
                                      val target = Tab.entries[
                                          tabIndexForFraction(f, Tab.entries.size)]
                                      if (lastDragTarget != null && target != lastDragTarget) {
                                          pillHaptics.performHapticFeedback(
                                              HapticFeedbackType.TextHandleMove)
                                      }
                                      lastDragTarget = target
                                      dragFrac = f
                                  },
                                  onDragEnd = {
                                      dragFrac?.let { f ->
                                          tab = Tab.entries[tabIndexForFraction(
                                              f, Tab.entries.size)] }
                                      dragFrac = null
                                  },
                                  onDragCancel = { dragFrac = null },
                              )
                          }
                          .padding(horizontal = 6.dp, vertical = 5.dp)
                          .onSizeChanged { pillWidthPx = it.width.coerceAtLeast(1) },
                  ) {
                      // Selected indicator following the finger.
                      Box(Modifier.align(Alignment.CenterStart)
                          .fillMaxWidth(1f / Tab.entries.size)
                          .height(46.dp)
                          .offset { IntOffset(
                              (indicatorPos * pillWidthPx / Tab.entries.size)
                                  .roundToInt(), 0) }
                          .clip(RoundedCornerShape(999.dp))
                          .background(MaterialTheme.colorScheme.surface
                              .copy(alpha = 0.92f), RoundedCornerShape(999.dp)))
                      Row(verticalAlignment = Alignment.CenterVertically) {
                      Tab.entries.forEach { t ->
                          val selected = (dragTarget ?: tab) == t
                          Column(
                              Modifier.weight(1f).heightIn(min = 46.dp)
                                  .clip(RoundedCornerShape(999.dp))
                                  .clickable { tab = t }
                                  .padding(vertical = 5.dp),
                              horizontalAlignment = Alignment.CenterHorizontally,
                              verticalArrangement = Arrangement.Center,
                          ) {
                              Icon(t.icon, contentDescription = tr(settings.language, t.label, t.label),
                                  tint = MaterialTheme.colorScheme.onSurface
                                      .copy(alpha = if (selected) 1f else 0.88f),
                                  modifier = Modifier.size(20.dp))
                              Text(tr(settings.language, t.label, t.label), fontSize = 11.sp,
                                  fontWeight = if (selected) FontWeight.SemiBold
                                               else FontWeight.Normal,
                                  color = MaterialTheme.colorScheme.onSurface
                                      .copy(alpha = if (selected) 1f else 0.88f))
                          }
                      }
                      }
                  }
              }
            }
        }

        if (!locked && !settings.onboardingDone) {
            FileAccessSetupDialog(state, freshInstall = true)
        } else if (!locked && showAccessSetup) {
            FileAccessSetupDialog(state, freshInstall = false)
        }

        (if (locked) null else updateInfo)?.let { info ->
            AlertDialog(
                onDismissRequest = { updateInfo = null },
                title = { Text("Update available: v${info.version}") },
                text = {
                    Column {
                        Text("FileSpace v${info.version} (${formatSize(info.apkSize)}) is ready. " +
                            "You are on v${BuildConfig.VERSION_NAME}.",
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                            Text(info.notes, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Google Play Protect may warn because FileSpace is installed " +
                            "outside Play Store and can install APKs / access all files " +
                            "(needed for file manager + APK tap). It cannot be bypassed. " +
                            "If blocked, tap More details, then Install anyway.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        downloading?.let { (done, total) ->
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { if (total > 0) done.toFloat() / total else 0f },
                                modifier = Modifier.fillMaxWidth())
                            Text("Downloading ${formatSize(done)} of ${formatSize(total)}",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { startDownload(info) }, enabled = downloading == null,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Update now") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            state.updateSettings { it.copy(skippedUpdateVersion = info.version) }
                            updateInfo = null
                        }) { Text("Skip this version") }
                        TextButton(onClick = { updateInfo = null }) { Text("Later") }
                    }
                },
            )
        }

        state.opProgress?.let { progress ->
            OperationProgressDialog(progress) { state.cancelOperation() }
        }
        (if (locked) null else state.opReport)?.let { report ->
            OperationReportDialog(report) { state.opReport = null }
        }
        if (locked && lockRequired) {
            // Above Scaffold + dialogs; FLAG_SECURE inside LockScreen.
            Box(Modifier.fillMaxSize()) {
                LockScreen(state, "FileSpace locked",
                    "Enter your PIN to continue.",
                    onUnlock = { locked = false })
            }
        }
        if (!locked && showInstallGuide) {
            AlertDialog(
                onDismissRequest = { showInstallGuide = false },
                title = { Text("Allow installing FileSpace updates") },
                text = { Text("Android needs your permission to install the downloaded update. " +
                    "Tap Open settings, turn on \"Allow from this source\" for FileSpace, then come back — " +
                    "the install will continue automatically. If Play Protect blocks it, tap More details, then Install anyway.") },
                confirmButton = {
                    Button(onClick = {
                        runCatching { context.startActivity(UpdateChecker.unknownSourcesIntent(context)) }
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open settings") }
                },
                dismissButton = {
                    TextButton(onClick = { showInstallGuide = false }) { Text("Not now") }
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RootTopBar(state: AppState, title: String, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1,
            overflow = TextOverflow.Ellipsis) },
        actions = {
            IconButton(onClick = { state.openRoute(Route.Search) }, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Search, contentDescription = "Search")
            }
            IconButton(onClick = { state.openRoute(Route.Transfers) }, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Swap, contentDescription = "Transfers")
            }
            actions()
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushedTopBar(title: String, subtitle: String? = null, onBack: () -> Unit,
                 actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Back, contentDescription = "Back")
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background),
    )
}

// Storage / Transfer files / FTP / Clean up live in MenuScreens.kt (v0.1.8).

// ---------------- Category / bookmarks / recents lists ----------------

@Composable
fun CategoryScreen(state: AppState, category: FileEngine.Category) {
    val context = LocalContext.current
    var items by remember(category.key) { mutableStateOf(state.categoryCache[category.key]) }
    var granted by remember { mutableStateOf(hasMediaPermission(context)) }
    var actionItem by remember { mutableStateOf<FsItem?>(null) }
    val sel = rememberSelectionState()
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasMediaPermission(context)
    }
    LaunchedEffect(category.key, granted) {
        val job = coroutineContext[Job]
        val fresh = withContext(Dispatchers.IO) {
            FileEngine.categoryItems(context, category.key,
                isCancelled = { job?.isActive != true })
        }
        ensureActive()
        state.categoryCache[category.key] = fresh; items = fresh
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PushedTopBar(category.label,
            subtitle = items?.let { "${it.size} items · from Android media index" },
            onBack = state.goBack)
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() && !granted && category.key in setOf("images", "videos", "audio") ->
                PermissionState(
                    "Media permission needed",
                    "Android hides other apps' ${category.label.lowercase()} until you allow media access. " +
                    "Folder browsing still works without it.",
                    primaryLabel = "Allow media access",
                    onPrimary = { permLauncher.launch(mediaPermissions()) },
                    secondaryLabel = "Continue without",
                    onSecondary = state.goBack,
                )
            list.isEmpty() -> EmptyState("Nothing here",
                "No ${category.label.lowercase()} found in Android's media index.")
            else -> {
                SelectionHeader(sel, list.filter { sel.isSelected(it.id) }, list.map { it.id })
                val ls = state.listState("category:${category.key}")
                TrackScrollAnchor(state, "category:${category.key}", ls, list.map { it.id })
                LazyColumn(state = ls, modifier = Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, list) },
                        onLongPress = { sel.longPress(item.id, list.map { it.id }) },
                        onOverflow = { actionItem = item })
                }
                }
            }
        }
    }
    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
        SelectionActions(state, sel,
            (items ?: emptyList()).filter { sel.isSelected(it.id) },
            (items ?: emptyList()).map { it.id },
            onChanged = { state.resumeTick++ })
    }
    }
    actionItem?.let { item ->
        ItemActionSheet(state, item, items ?: emptyList(),
            onDismiss = { actionItem = null },
            onChanged = { state.resumeTick++ })
    }
}

@Composable
fun BookmarkListScreen(state: AppState) {
    val sel = rememberSelectionState()
    val favItems = state.bookmarks.map {
        FsItem(it.itemId, it.label, it.isFolder, placeId = it.placeId) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Bookmarks", onBack = state.goBack)
        if (state.bookmarks.isEmpty()) {
            EmptyState("No bookmarks", "Long-press any file or folder and choose Bookmark.")
        } else {
            SelectionHeader(sel, favItems.filter { sel.isSelected(it.id) },
                favItems.map { it.id })
            LazyColumn(state = state.listState("bookmarks"),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp)) {
                items(favItems, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows,
                        showThumb = state.settings.thumbnails,
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, favItems) },
                        onLongPress = { sel.longPress(item.id, favItems.map { it.id }) },
                        onOverflow = { sel.longPress(item.id, favItems.map { it.id }) })
                }
            }
        }
    }
    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
        SelectionActions(state, sel, favItems.filter { sel.isSelected(it.id) },
            favItems.map { it.id }, onChanged = { state.resumeTick++ })
    }
    }
}

@Composable
fun RecentListScreen(state: AppState) {
    val sel = rememberSelectionState()
    val recentItems = state.recents.map {
        FsItem(it.itemId, it.name, it.isFolder, placeId = it.placeId,
            modifiedAt = it.openedAt) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PushedTopBar("Recent files", onBack = state.goBack,
            actions = {
                if (state.recents.isNotEmpty()) {
                    TextButton(onClick = {
                        state.recents = emptyList()
                        state.scope.launch { state.store.saveRecents(emptyList()) }
                    }) { Text("Clear") }
                }
            })
        if (state.recents.isEmpty()) {
            EmptyState("No recents yet", "Files and folders you open will appear here.")
        } else {
            SelectionHeader(sel, recentItems.filter { sel.isSelected(it.id) },
                recentItems.map { it.id })
            LazyColumn(state = state.listState("recent-list"),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp)) {
                items(recentItems, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows,
                        showThumb = state.settings.thumbnails,
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, recentItems) },
                        onLongPress = { sel.longPress(item.id, recentItems.map { it.id }) },
                        onOverflow = { sel.longPress(item.id, recentItems.map { it.id }) })
                }
            }
        }
    }
    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
        SelectionActions(state, sel, recentItems.filter { sel.isSelected(it.id) },
            recentItems.map { it.id }, onChanged = { state.resumeTick++ })
    }
    }
}

// ---------------- Search ----------------

@Composable
fun SearchScreen(state: AppState) {
    val context = LocalContext.current
    var query by remember { mutableStateOf(state.searchCacheQuery) }
    var kindFilter by remember { mutableStateOf(state.searchCacheKind) }
    // v0.4.0 filters: size bucket, date bucket, hidden toggle.
    var sizeFilter by remember { mutableStateOf(0) } // 0 any,1 <1MB,2 1-10,3 10-100,4 >100MB
    var dateFilter by remember { mutableStateOf(0) } // 0 any,1 today,2 week,3 month,4 year
    var includeHidden by remember { mutableStateOf(state.settings.showHidden) }
    var results by remember { mutableStateOf(state.searchCacheResults) }
    var truncated by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val sel = rememberSelectionState()
    var actionItem by remember { mutableStateOf<FsItem?>(null) }

    fun runSearch() {
        job?.cancel()
        if (query.isBlank() && kindFilter == null && sizeFilter == 0 &&
            dateFilter == 0) { results = null; searching = false; return }
        searching = true
        val q = query; val kind = kindFilter
        val sizeSel = sizeFilter; val dateSel = dateFilter
        val hiddenSel = includeHidden
        job = state.scope.launch {
            kotlinx.coroutines.delay(300) // debounce typing
            val self = coroutineContext[Job]
            val cancelled = { self?.isActive != true }
            val mb = 1024L * 1024
            val (minSize, maxSize) = when (sizeSel) {
                1 -> null to mb
                2 -> mb to 10 * mb
                3 -> 10 * mb to 100 * mb
                4 -> 100 * mb to null
                else -> null to null
            }
            val nowMs = System.currentTimeMillis()
            val modifiedAfter = when (dateSel) {
                1 -> { // start of today, local
                    val cal = java.util.Calendar.getInstance()
                    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                    cal.set(java.util.Calendar.MINUTE, 0)
                    cal.set(java.util.Calendar.SECOND, 0)
                    cal.set(java.util.Calendar.MILLISECOND, 0)
                    cal.timeInMillis
                }
                2 -> nowMs - 7 * DAY_MS
                3 -> nowMs - 30 * DAY_MS
                4 -> nowMs - 365 * DAY_MS
                else -> null
            }
            val filter = SearchFilter(query = q, kind = kind,
                minSize = minSize, maxSize = maxSize,
                modifiedAfter = modifiedAfter,
                modifiedBefore = if (dateSel == 0) null else nowMs,
                includeHidden = hiddenSel)
            val roots = withContext(Dispatchers.IO) {
                FileEngine.volumes(context).map { File(it.path) } }
            // Cancellation is wired INTO the walk (Batch D): typing
            // again or leaving stops the IO scan, not just the UI job.
            val (found, trunc) = withContext(Dispatchers.IO) {
                FileEngine.searchLocal(roots, filter, hiddenSel,
                    isCancelled = cancelled)
            }
            if (cancelled()) return@launch
            val media = withContext(Dispatchers.IO) {
                val acc = mutableListOf<FsItem>()
                for (key in listOf("images", "videos", "audio", "documents")) {
                    if (cancelled()) break
                    acc += FileEngine.categoryItems(context, key, limit = 1000,
                        isCancelled = cancelled).filter { filter.matches(it) }
                }
                acc
            }
            if (cancelled()) return@launch
            results = (found + media).distinctBy { it.name + (it.size ?: 0) }
                .sortedBy { it.name.lowercase() }
            state.searchCacheQuery = q; state.searchCacheKind = kind
            state.searchCacheResults = results
            truncated = trunc
            searching = false
            if (q.isNotBlank()) {
                val newList = (listOf(q.trim()) + state.recentSearches).distinct().take(20)
                state.recentSearches = newList
                state.store.saveRecentSearches(newList)
            }
        }
    }

    // Leaving search cancels the scan for real.
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = state.goBack, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Back, contentDescription = "Back")
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; runSearch() },
                placeholder = { Text("Search files…") },
                leadingIcon = { Icon(FsIcons.Search, null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = ""; results = null }) {
                        Icon(FsIcons.Close, contentDescription = "Clear search") } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        .copy(alpha = glassTintAlpha(GlassTokens.ChipAlpha,
                            LocalGlassConfig.current.enabled)),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        .copy(alpha = glassTintAlpha(GlassTokens.PanelAlpha,
                            LocalGlassConfig.current.enabled)),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = listOf<Pair<String, FileKind?>>(
                "All" to null, "Images" to FileKind.IMAGE, "Videos" to FileKind.VIDEO,
                "Audio" to FileKind.AUDIO, "Docs" to FileKind.DOCUMENT, "APKs" to FileKind.APK)
            chips.forEach { (label, kind) ->
                FilterChip(
                    selected = kindFilter == kind,
                    onClick = { kindFilter = kind; runSearch() },
                    label = { Text(label, maxLines = 1, softWrap = false) },
                    colors = glassChipColors(),
                    border = glassChipBorder(kindFilter == kind),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Any size", "<1 MB", "1–10 MB", "10–100 MB", ">100 MB")
                .forEachIndexed { i, label ->
                    FilterChip(
                        selected = sizeFilter == i,
                        onClick = { sizeFilter = i; runSearch() },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                        colors = glassChipColors(),
                        border = glassChipBorder(sizeFilter == i))
                }
            Spacer(Modifier.width(8.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Any date", "Today", "This week", "This month", "This year")
                .forEachIndexed { i, label ->
                    FilterChip(
                        selected = dateFilter == i,
                        onClick = { dateFilter = i; runSearch() },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                        colors = glassChipColors(),
                        border = glassChipBorder(dateFilter == i))
                }
            FilterChip(
                selected = includeHidden,
                onClick = { includeHidden = !includeHidden; runSearch() },
                label = { Text("Hidden files", maxLines = 1, softWrap = false) },
                colors = glassChipColors(),
                border = glassChipBorder(includeHidden))
            Spacer(Modifier.width(8.dp))
        }
        when {
            searching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Searching this phone…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            results == null -> {
                if (state.recentSearches.isNotEmpty()) {
                    SectionHeader("Recent searches")
                    state.recentSearches.forEach { q ->
                        SettingsRow(FsIcons.Clock, q, onClick = { query = q; runSearch() })
                    }
                } else {
                    EmptyState("Search this phone",
                        "Search by name or extension, for example \"report\" or \".pdf\". " +
                        "Cloud files: open Cloud and search inside the account.")
                }
            }
            results!!.isEmpty() -> EmptyState("No results",
                "Nothing matched \"$query\". Try a shorter name or clear the type filter.")
            else -> {
                val ls = state.listState("search")
                TrackScrollAnchor(state, "search", ls, results!!.map { it.id }, headerCount = 1)
                LazyColumn(state = ls, modifier = Modifier.fillMaxSize()) {
                item {
                    Text("${results!!.size} results · live search on this phone" +
                        if (truncated) " · stopped early, results may be partial" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp))
                }
                item {
                    SelectionHeader(sel,
                        results!!.filter { sel.isSelected(it.id) },
                        results!!.map { it.id })
                }
                items(results!!, key = { it.id }) { item ->
                    FileListRow(item, selected = sel.isSelected(item.id),
                        selectionMode = sel.active,
                        compact = state.settings.compactRows, showThumb = state.settings.thumbnails,
                        locationLine = FileEngine.displayPath(item),
                        onTap = { if (sel.active) sel.toggle(item.id)
                            else state.openItem(item, results!!) },
                        onLongPress = { sel.longPress(item.id, results!!.map { it.id }) },
                        onOverflow = { actionItem = item })
                }
                }
            }
        }
        // Thumb-zone clear/cancel, lifted above the keyboard.
        if (!sel.active) Box(Modifier.imePadding()) {
            BottomActionBar(listOf(
                BottomAction(FsIcons.Close, "Clear",
                    enabled = query.isNotEmpty() || results != null ||
                        sizeFilter != 0 || dateFilter != 0) {
                    job?.cancel(); query = ""; results = null; searching = false
                    kindFilter = null; sizeFilter = 0; dateFilter = 0
                },
                BottomAction(FsIcons.Back, "Cancel search") {
                    job?.cancel(); state.goBack()
                },
            ))
        }
    }
    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
        SelectionActions(state, sel,
            (results ?: emptyList()).filter { sel.isSelected(it.id) },
            (results ?: emptyList()).map { it.id },
            onChanged = { state.resumeTick++ })
    }
    }
    actionItem?.let { item ->
        ItemActionSheet(state, item, results ?: emptyList(),
            onDismiss = { actionItem = null },
            onChanged = { state.resumeTick++ })
    }
}

// ---------------- Settings ----------------

@Composable
fun SettingsScreen(state: AppState, updateStatus: String?, onCheckUpdate: () -> Unit) {
    val context = LocalContext.current
    val s = state.settings
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var showTheme by remember { mutableStateOf(false) }
    var showView by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    var showLicences by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    var showRetention by remember { mutableStateOf(false) }
    var showSetPin by remember { mutableStateOf(false) }
    var pinTick by remember { mutableStateOf(0) }
    val hasPin = remember(pinTick) { LockPin.hasPin(context) }
    LaunchedEffect(Unit) {
        state.refreshCloudAccounts()
        cacheBytes = withContext(Dispatchers.IO) { FileEngine.cacheSize(context) }
    }
    Column(Modifier.fillMaxSize()) {
        PushedTopBar(tr(s.language, "Settings", "Settings"), onBack = state.goBack)
        LazyColumn(state = state.listState("settings"), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SectionHeader("Appearance") }
            item {
                SettingsRow(FsIcons.Palette, "Theme",
                    value = when (s.themeMode) {
                        ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark"
                    },
                    onClick = { showTheme = true })
                SettingsRow(FsIcons.Contrast, "AMOLED black", "True-black surfaces in dark theme",
                    trailing = {
                        GlassSwitch(checked = s.amoled,
                            onCheckedChange = { v -> state.updateSettings { it.copy(amoled = v) } })
                    })
                SettingsRow(FsIcons.Wallpaper, "Dynamic colour", "Use wallpaper colours (Android 12+)",
                    trailing = {
                        GlassSwitch(checked = s.dynamicColor,
                            onCheckedChange = { v -> state.updateSettings { it.copy(dynamicColor = v) } })
                    })
                SettingsRow(FsIcons.Compact, "Compact rows", "Denser file lists",
                    trailing = {
                        GlassSwitch(checked = s.compactRows,
                            onCheckedChange = { v -> state.updateSettings { it.copy(compactRows = v) } })
                    })
                SettingsRow(FsIcons.Wallpaper, "Liquid Glass",
                    "iPhone-style translucent bars and cards. Off = plain surfaces, no blur cost.",
                    trailing = {
                        GlassSwitch(checked = s.glassEnabled,
                            onCheckedChange = { v ->
                                state.updateSettings { it.copy(glassEnabled = v) } },
                            description = "Liquid Glass")
                    })
                if (s.glassEnabled) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Glass intensity",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f))
                            Text(String.format("%.1fx", s.glassIntensity),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        GlassSlider(
                            value = s.glassIntensity,
                            onValueChange = { v ->
                                state.updateSettings {
                                    it.copy(glassIntensity = clampGlassIntensity(v)) } },
                            valueRange = GlassTokens.MinIntensity..GlassTokens.MaxIntensity,
                        )
                    }
                }
            }
            item {
                SettingsRow(FsIcons.Compact, "Reduce motion",
                    "Less animation; screens change instantly",
                    trailing = {
                        GlassSwitch(checked = s.reduceMotion,
                            onCheckedChange = { v ->
                                state.updateSettings { it.copy(reduceMotion = v) } },
                            description = "Reduce motion")
                    })
                SettingsRow(FsIcons.Contrast, "Reduce transparency",
                    "Frostier, near-opaque surfaces; higher contrast",
                    trailing = {
                        GlassSwitch(checked = s.reduceTransparency,
                            onCheckedChange = { v ->
                                state.updateSettings { it.copy(reduceTransparency = v) } },
                            description = "Reduce transparency")
                    })
            }
            item { SectionHeader("Browsing") }
            item {
                SettingsRow(FsIcons.Grid, "Default view",
                    value = s.defaultView.name.lowercase().replaceFirstChar { it.uppercase() },
                    onClick = { showView = true })
                SettingsRow(FsIcons.Sort, "Default sort",
                    value = s.defaultSort.name.lowercase().replaceFirstChar { it.uppercase() } +
                        if (s.sortAscending) " ↑" else " ↓",
                    onClick = { showSort = true })
                SettingsRow(FsIcons.Folder, "Folders first",
                    trailing = {
                        GlassSwitch(checked = s.foldersFirst,
                            onCheckedChange = { v -> state.updateSettings { it.copy(foldersFirst = v) } })
                    })
                SettingsRow(FsIcons.Eye, "Show hidden files", "Files starting with a dot",
                    trailing = {
                        GlassSwitch(checked = s.showHidden,
                            onCheckedChange = { v -> state.updateSettings { it.copy(showHidden = v) } })
                    })
                SettingsRow(FsIcons.Image, "Thumbnails", "Image and video previews in lists",
                    trailing = {
                        GlassSwitch(checked = s.thumbnails,
                            onCheckedChange = { v -> state.updateSettings { it.copy(thumbnails = v) } })
                    })
                SettingsRow(FsIcons.Doc, tr(s.language, "Language", "Language"),
                    "Tab labels and main headings",
                    value = if (s.language == "NE") "नेपाली" else "English",
                    onClick = { showLanguage = true })
                SettingsRow(FsIcons.Grid, tr(s.language, "Dual pane", "Dual pane"),
                    "Open folders in two side-by-side panes (best in landscape)",
                    trailing = {
                        GlassSwitch(checked = s.dualPane,
                            onCheckedChange = { v ->
                                state.updateSettings { it.copy(dualPane = v) } },
                            description = "Dual pane")
                    })
            }
            item { SectionHeader("Permissions") }
            item {
                val mediaOk = hasMediaPermission(context)
                SettingsRow(FsIcons.Image, "Media access",
                    if (mediaOk) "Allowed — categories can see your media"
                    else "Not allowed — categories are limited",
                    value = if (mediaOk) "On" else "Off",
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    })
                val allFiles = state.resumeTick.let { FileEngine.isAllFilesAccess() }
                SettingsRow(FsIcons.Lock, "All-files access",
                    if (allFiles) "Allowed — direct folder browsing everywhere Android permits"
                    else "Off — FileSpace uses the picker + media index. Turn on for full folder browsing.",
                    value = if (allFiles) "On" else "Off",
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 30) {
                            runCatching {
                                context.startActivity(Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    })
                Text(
                    "Even with all-files access, Android blocks other apps' folders inside " +
                    "Android/data and Android/obb. Add one app's folder with the picker below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            item { SectionHeader("Places & accounts") }
            item {
                SettingsRow(FsIcons.FolderOpen, "Added folders",
                    if (state.safPlaces.isEmpty()) "None yet — add from the Files tab"
                    else "${state.safPlaces.size} added",
                    onClick = { state.goBack(); state.switchTab(Tab.BROWSE) })
                state.cloudAccounts.forEach { account ->
                    SettingsRow(FsIcons.Cloud, account.label,
                        "${account.provider.label} · ${account.username}",
                        onClick = {
                            state.openRoute(Route.RemoteBrowser(
                                account.id, account.rootUrl, account.label))
                        })
                }
                SettingsRow(FsIcons.Plus, "Add cloud account",
                    "WebDAV / Nextcloud / ownCloud",
                    onClick = { state.openRoute(Route.AddCloud) })
            }
            item { SectionHeader("Storage & cache") }
            item {
                SettingsRow(FsIcons.Storage, "Cache",
                    cacheBytes?.let { formatSize(it) } ?: "Calculating…",
                    value = "Clear",
                    onClick = {
                        state.scope.launch {
                            val freed = withContext(Dispatchers.IO) { FileEngine.clearCache(context) }
                            cacheBytes = withContext(Dispatchers.IO) { FileEngine.cacheSize(context) }
                            state.snackbar("Cache cleared, freed ${formatSize(freed)}")
                        }
                    })
            }
            item { SectionHeader(tr(s.language, "Recycle Bin", "Recycle Bin")) }
            item {
                SettingsRow(FsIcons.Trash, tr(s.language, "Recycle Bin", "Recycle Bin"),
                    if (s.binRetentionDays <= 0)
                        "Deleted files stay until you empty the bin"
                    else "Deleted files stay ${s.binRetentionDays} days, " +
                        "then are permanently deleted",
                    onClick = { state.openRoute(Route.RecycleBin) })
                SettingsRow(FsIcons.Clock, "Keep deleted files for",
                    "After this, bin items are permanently deleted automatically",
                    value = if (s.binRetentionDays <= 0) "Until emptied"
                        else "${s.binRetentionDays} days",
                    onClick = { showRetention = true })
            }
            item { SectionHeader("Android folder") }
            item {
                val addAppFolder = rememberSafAdder(state)
                SettingsRow(FsIcons.Android, "Add an app folder",
                    "Grant one Android/data app folder with the system picker",
                    onClick = { addAppFolder(true) })
                Text(
                    "Android blocks other apps' Android/data and Android/obb folders " +
                    "even with all-files access; a single granted app folder works.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            item { SectionHeader("Privacy") }
            item {
                SettingsRow(FsIcons.Lock, tr(s.language, "App lock", "App lock"),
                    if (hasPin) "PIN required on launch and after 30s in background"
                    else "Set a PIN, then FileSpace asks for it on launch",
                    trailing = {
                        GlassSwitch(checked = s.appLockEnabled,
                            onCheckedChange = { v ->
                                if (v && !hasPin) showSetPin = true
                                else state.updateSettings {
                                    it.copy(appLockEnabled = v) }
                            },
                            description = "App lock")
                    })
                if (hasPin) {
                    SettingsRow(FsIcons.Edit, "Change PIN",
                        "Same PIN opens the Vault",
                        onClick = { showSetPin = true })
                }
                SettingsRow(FsIcons.Lock, tr(s.language, "Vault", "Vault"),
                    "AES-GCM encrypted copies in FileSpace's private folder",
                    onClick = { state.openRoute(Route.Vault) })
                SettingsRow(FsIcons.Lock, "Telemetry & ads", "None. No analytics, no ads, no account.",
                    value = "Off")
                SettingsRow(FsIcons.Info, "What FileSpace can access",
                    "Only folders you open, media you allow, and accounts you add later. " +
                    "Nothing is uploaded without your action.")
            }
            item { SectionHeader("About") }
            item {
                SettingsRow(FsIcons.Info, "FileSpace", "Local-first file & cloud manager",
                    value = "v${BuildConfig.VERSION_NAME}")
                SettingsRow(FsIcons.Refresh, "Check for updates",
                    updateStatus ?: "Updates come from GitHub Releases (arybishal/FileSpace)",
                    onClick = onCheckUpdate)
                SettingsRow(FsIcons.Doc, "Open-source licences", onClick = { showLicences = true })
            }
        }
        // Front actions: the three things people open Settings for,
        // in thumb reach instead of buried down the list.
        BottomActionBar(listOf(
            BottomAction(FsIcons.Refresh, "Updates") { onCheckUpdate() },
            BottomAction(FsIcons.Cloud, "Add cloud") {
                state.openRoute(Route.AddCloud) },
            BottomAction(FsIcons.Trash, "Recycle Bin") {
                state.openRoute(Route.RecycleBin) },
        ))
    }

    if (showTheme) {
        ChoiceDialog("Theme", listOf("System", "Light", "Dark"),
            selected = when (s.themeMode) { ThemeMode.SYSTEM -> 0; ThemeMode.LIGHT -> 1; ThemeMode.DARK -> 2 },
            onDismiss = { showTheme = false },
            onPick = { i ->
                state.updateSettings { it.copy(themeMode = ThemeMode.entries[i]) }
                showTheme = false
            })
    }
    if (showView) {
        ChoiceDialog("Default view", listOf("List", "Grid", "Details"),
            selected = s.defaultView.ordinal,
            onDismiss = { showView = false },
            onPick = { i ->
                state.updateSettings { it.copy(defaultView = ViewMode.entries[i]) }
                showView = false
            })
    }
    if (showSort) {
        ChoiceDialog("Default sort",
            listOf("Name A→Z", "Name Z→A", "Size small→big", "Size big→small",
                "Date old→new", "Date new→old", "Type"),
            selected = when (s.defaultSort to s.sortAscending) {
                SortKey.NAME to true -> 0; SortKey.NAME to false -> 1
                SortKey.SIZE to true -> 2; SortKey.SIZE to false -> 3
                SortKey.DATE to true -> 4; SortKey.DATE to false -> 5
                else -> 6
            },
            onDismiss = { showSort = false },
            onPick = { i ->
                val (key, asc) = when (i) {
                    0 -> SortKey.NAME to true; 1 -> SortKey.NAME to false
                    2 -> SortKey.SIZE to true; 3 -> SortKey.SIZE to false
                    4 -> SortKey.DATE to true; 5 -> SortKey.DATE to false
                    else -> SortKey.TYPE to true
                }
                state.updateSettings { it.copy(defaultSort = key, sortAscending = asc) }
                showSort = false
            })
    }
    if (showLanguage) {
        ChoiceDialog(tr(s.language, "Language", "Language"),
            listOf("English", "नेपाली (Nepali)"),
            selected = if (s.language == "NE") 1 else 0,
            onDismiss = { showLanguage = false },
            onPick = { i ->
                state.updateSettings { it.copy(language = if (i == 1) "NE" else "EN") }
                showLanguage = false
            })
    }
    if (showRetention) {
        val options = listOf(7, 14, 30, 90, 0)
        ChoiceDialog("Keep deleted files for",
            listOf("7 days", "14 days", "30 days", "90 days",
                "Until I empty the bin"),
            selected = options.indexOf(s.binRetentionDays).coerceAtLeast(0),
            onDismiss = { showRetention = false },
            onPick = { i ->
                state.updateSettings { it.copy(binRetentionDays = options[i]) }
                showRetention = false
            })
    }
    if (showSetPin) {
        SetPinDialog(if (hasPin) "Change PIN" else "Set app-lock PIN",
            onDismiss = { showSetPin = false },
            onSet = { pin ->
                state.scope.launch {
                    withContext(Dispatchers.IO) { LockPin.setPin(context, pin) }
                    showSetPin = false; pinTick++
                    // First PIN comes from the App lock toggle: turn it
                    // on. Changing an existing PIN leaves the toggle as-is.
                    if (!hasPin) state.updateSettings {
                        it.copy(appLockEnabled = true) }
                    state.snackbar("PIN set")
                }
            })
    }
    if (showLicences) {
        AlertDialog(
            onDismissRequest = { showLicences = false },
            title = { Text("Open-source licences") },
            text = {
                Box(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        "FileSpace is built with:\n\n" +
                        "• Kotlin & Jetpack Compose / Material 3 (Apache License 2.0)\n" +
                        "• AndroidX Core, Activity, Lifecycle (Apache License 2.0)\n\n" +
                        "Full licence text: https://www.apache.org/licenses/LICENSE-2.0\n\n" +
                        "Icons: Google Material icons / Material Symbols (Apache License 2.0).",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showLicences = false }) { Text("Close") } },
        )
    }
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int,
                 onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, label ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(i) }
                        .padding(vertical = 4.dp).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = i == selected, onClick = { onPick(i) })
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------- First-run / one-time file-access setup ----------------

/**
 * Asked once, right at the start (user feedback 2026-12-25): media +
 * all-files access in one clear step with Skip. Granted or skipped,
 * [AppSettings.accessSetupDone] is persisted and no access card or
 * prompt ever appears again; Settings keeps only the status row.
 * Returning from the system all-files screen is detected on resume:
 * if granted, setup completes by itself and the dialog disappears.
 */
@Composable
fun FileAccessSetupDialog(state: AppState, freshInstall: Boolean) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(if (freshInstall) 0 else 1) }
    var awaitingAllFiles by remember { mutableStateOf(false) }
    var chainToAllFiles by remember { mutableStateOf(false) }
    val allFiles = state.resumeTick.let { FileEngine.isAllFilesAccess() }
    val mediaOk = state.resumeTick.let { hasMediaPermission(context) }

    fun finish() {
        state.updateSettings { it.copy(onboardingDone = true, accessSetupDone = true) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        if (chainToAllFiles) {
            chainToAllFiles = false
            if (!FileEngine.isAllFilesAccess()) {
                awaitingAllFiles = true
                openAllFilesSettings(context)
            }
        }
    }

    // Back from system settings with access granted: done, no more asking.
    LaunchedEffect(allFiles, awaitingAllFiles) {
        if (awaitingAllFiles && allFiles) finish()
    }

    AlertDialog(
        onDismissRequest = { },
        title = {
            Text(if (page == 0) "Welcome to FileSpace" else "Allow file access")
        },
        text = {
            Column {
                Text(
                    if (page == 0)
                        "A local-first file manager for internal storage, SD card, USB " +
                        "and (soon) your cloud drives. No account, no ads, no telemetry."
                    else
                        "FileSpace needs file access to browse your folders and show " +
                        "recent files. This is asked once, now — never again. " +
                        "You can change it anytime in Settings.",
                    style = MaterialTheme.typography.bodyMedium)
                if (page == 1) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (allFiles) "All-files access: On ✓"
                        else "All-files access: Off",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        if (mediaOk) "Media access: On ✓" else "Media access: Off",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Android still blocks other apps' Android/data folders; " +
                        "those can be added one by one later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (freshInstall) {
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(2) { i ->
                            Box(Modifier.size(if (i == page) 22.dp else 8.dp, 8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (i == page) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                when {
                    page == 0 -> page = 1
                    allFiles -> finish()
                    !mediaOk -> {
                        chainToAllFiles = true
                        permLauncher.launch(mediaPermissions())
                    }
                    else -> {
                        awaitingAllFiles = true
                        openAllFilesSettings(context)
                    }
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(when {
                    page == 0 -> "Next"
                    allFiles -> "Start browsing"
                    else -> "Allow file access"
                }, maxLines = 1)
            }
        },
        dismissButton = {
            TextButton(onClick = { finish() },
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (page == 0) "Skip" else "Not now", maxLines = 1)
            }
        },
    )
}


/** Liquid Glass filter-chip colours (kit ChipAlpha; selected =
 *  accent at 0.88). Used by search / browser / cloud / video chips. */
@Composable
fun glassChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(
        alpha = glassTintAlpha(GlassTokens.ChipAlpha, LocalGlassConfig.current.enabled)),
    labelColor = MaterialTheme.colorScheme.onSurface,
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

@Composable
fun glassChipBorder(selected: Boolean) = FilterChipDefaults.filterChipBorder(
    enabled = true, selected = selected,
    borderColor = glassBorderColor(),
    selectedBorderColor = MaterialTheme.colorScheme.primary,
)
