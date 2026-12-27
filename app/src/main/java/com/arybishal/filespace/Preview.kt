package com.arybishal.filespace

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import android.media.MediaPlayer
import android.widget.MediaController
import android.widget.VideoView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext
import java.io.File

/** Folder media in folder order (photo+video) for gallery swipe. */
fun mediaItems(siblings: List<FsItem>): List<FsItem> =
    siblings.filter { it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO }

@Composable
fun ImagePreview(item: FsItem, siblings: List<FsItem>,
                 onCurrentChanged: (FsItem) -> Unit = {}) {
    // Gallery swipe (v0.2.1): photo+video pager in folder order.
    val media = remember(siblings) { mediaItems(siblings) }
    val start = media.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
    if (media.size <= 1) {
        if (item.kind == FileKind.VIDEO) MediaPreview(item) else ZoomableImage(item)
        return
    }
    val pager = rememberPagerState(initialPage = start) { media.size }
    var zoomed by remember { mutableStateOf(false) }
    // Bottom actions/date always act on the page actually shown.
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { page ->
            zoomed = false
            media.getOrNull(page)?.let(onCurrentChanged)
        }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(),
            // Zoomed photo pans; unzoomed swipes to next media.
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 0) { page ->
            val pageItem = media[page]
            if (pageItem.kind == FileKind.VIDEO) {
                // VideoView stops on page leave (onRelease).
                MediaPreview(pageItem)
            } else {
                ZoomableImage(pageItem) { scale -> zoomed = scale > 1f }
            }
        }
    }
}

@Composable
private fun ZoomableImage(item: FsItem, onZoomChanged: (Float) -> Unit = {}) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    // Decode near display size (2x headroom for pinch zoom, longest
    // edge capped) — never the full 50 MP original (Batch D).
    val (reqW, reqH) = remember(config.screenWidthDp, config.screenHeightDp) {
        with(density) {
            cappedDecodeRequest(
                (config.screenWidthDp * 2).dp.roundToPx(),
                (config.screenHeightDp * 2).dp.roundToPx())
        }
    }
    var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id, reqW, reqH) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                // Pass 1: bounds only. Pass 2: sampled decode.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val first = FileEngine.openInput(context, item) ?: return@runCatching null
                first.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = imageSampleSize(
                        bounds.outWidth, bounds.outHeight, reqW, reqH)
                }
                val second = FileEngine.openInput(context, item) ?: return@runCatching null
                second.use { BitmapFactory.decodeStream(it, null, opts) }
            }.getOrNull()
        }
        failed = bitmap == null
    }
    // Leaving the page/screen releases the bitmap promptly.
    DisposableEffect(item.id) {
        onDispose { bitmap?.recycle() }
    }
    var scale by remember(item.id) { mutableStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        onZoomChanged(scale)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center) {
        val bmp = bitmap
        when {
            bmp != null && !bmp.isRecycled -> Image(
                bmp.asImageBitmap(), contentDescription = item.name,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y)
                    .transformable(state)
                    .pointerInput(item.id) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                            onZoomChanged(scale)
                        })
                    },
                contentScale = ContentScale.Fit,
            )
            failed -> Text("This image could not be decoded. Try Open in another app.",
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(24.dp))
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
fun MediaPreview(item: FsItem) {
    val context = LocalContext.current
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var playing by remember(item.id) { mutableStateOf(true) }
    var positionMs by remember(item.id) { mutableStateOf(0) }
    var durationMs by remember(item.id) { mutableStateOf(0) }

    if (item.kind == FileKind.VIDEO) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(FileEngine.itemUri(ctx, item))
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener { it.start() }
                        setOnErrorListener { _, _, _ ->
                            error = "This video's codec is not supported by the built-in player. Try Open with."
                            true
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    runCatching { view.stopPlayback() }
                    runCatching { view.setMediaController(null) }
                },
            )
            error?.let { ErrorBanner(it) }
        }
        return
    }

    // Audio: platform MediaPlayer with our own controls.
    val player = remember(item.id) { MediaPlayer() }
    DisposableEffect(item.id) {
        runCatching {
            player.setDataSource(context, FileEngine.itemUri(context, item))
            player.setOnPreparedListener {
                durationMs = it.duration.coerceAtLeast(0)
                it.start(); playing = true
            }
            player.setOnErrorListener { _, _, _ ->
                error = "This audio file could not be played here. Try Open with."
                true
            }
            player.prepareAsync()
        }.onFailure { error = "This audio file could not be opened." }
        onDispose { runCatching { player.release() } }
    }
    LaunchedEffect(item.id) {
        while (true) {
            positionMs = runCatching { player.currentPosition }.getOrDefault(0)
            kotlinx.coroutines.delay(500)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)) {
            FileTile(item, 96, showThumb = false)
            Spacer(Modifier.height(16.dp))
            Text(item.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(24.dp))
            Slider(
                value = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
                onValueChange = { frac ->
                    if (durationMs > 0) player.seekTo((frac * durationMs).toInt())
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatClock(positionMs), color = Color.White,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text(formatClock(durationMs), color = Color.White,
                    style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(12.dp))
            FilledIconButton(onClick = {
                if (player.isPlaying) { player.pause(); playing = false }
                else { player.start(); playing = true }
            }, modifier = Modifier.size(64.dp)) {
                Icon(if (playing) FsIcons.Pause else FsIcons.Play,
                    contentDescription = if (playing) "Pause" else "Play",
                    modifier = Modifier.size(32.dp))
            }
        }
        error?.let { ErrorBanner(it) }
    }
}

fun formatClock(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

@Composable
private fun BoxScope.ErrorBanner(message: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) {
        Text(message, color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * PDF page-by-page (Batch D): the renderer stays open for the
 * screen's life, each visible page renders on demand at display
 * width into a small bounded bitmap cache (max 5 pages, evicted
 * pages recycled) — a 500-page PDF never holds 100 bitmaps.
 * PdfRenderer is not thread-safe: all access is serialised.
 */
private class PdfSession(val pfd: ParcelFileDescriptor, val renderer: PdfRenderer) {
    val lock = Any()
    val cache = LinkedHashMap<Int, Bitmap>(8, 0.75f, true)
    @Volatile var closed = false

    fun pageCount(): Int = synchronized(lock) { if (closed) 0 else renderer.pageCount }

    fun render(index: Int, widthPx: Int): Bitmap? = synchronized(lock) {
        if (closed) return null
        cache[index]?.let { if (!it.isRecycled) return it }
        val bmp = runCatching {
            renderer.openPage(index).use { page ->
                val w = widthPx.coerceIn(320, 1600)
                val h = (w.toFloat() * page.height / page.width).toInt()
                    .coerceIn(1, 3200)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                    b.eraseColor(android.graphics.Color.WHITE)
                    page.render(b, null, null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }.getOrNull() ?: return null
        cache[index] = bmp
        while (cache.size > 5) {
            val eldest = cache.entries.first()
            cache.remove(eldest.key)
            if (eldest.value !== bmp) eldest.value.recycle()
        }
        bmp
    }

    fun close() { synchronized(lock) {
        if (closed) return
        closed = true
        cache.values.forEach { runCatching { it.recycle() } }
        cache.clear()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    } }
}

@Composable
fun PdfPreview(item: FsItem) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val widthPx = remember(config.screenWidthDp) {
        with(density) { config.screenWidthDp.dp.roundToPx() }
    }
    var session by remember(item.id) { mutableStateOf<PdfSession?>(null) }
    var pageCount by remember(item.id) { mutableStateOf(0) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    LaunchedEffect(item.id) {
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                val pfd: ParcelFileDescriptor = if (item.id.startsWith("content://")) {
                    context.contentResolver.openFileDescriptor(Uri.parse(item.id), "r")
                        ?: error("Cannot open PDF")
                } else {
                    ParcelFileDescriptor.open(File(item.id), ParcelFileDescriptor.MODE_READ_ONLY)
                }
                try {
                    PdfSession(pfd, PdfRenderer(pfd))
                } catch (e: Exception) {
                    runCatching { pfd.close() }; throw e
                }
            }
        }
        loading = false
        opened.onSuccess { s ->
            session = s
            pageCount = withContext(Dispatchers.IO) { s.pageCount() }
        }.onFailure {
            error = "This PDF could not be opened here (it may be password-protected or damaged). Try Open with."
        }
    }
    DisposableEffect(item.id) {
        onDispose { session?.close(); session = null }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val s = session
        when {
            loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Opening PDF…", style = MaterialTheme.typography.bodyMedium)
            }
            error != null -> Text(error!!, modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium)
            s != null -> LazyColumn(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pageCount, key = { it }) { index ->
                    var bmp by remember(index) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(index, widthPx) {
                        bmp = withContext(Dispatchers.IO) { s.render(index, widthPx) }
                    }
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        shadowElevation = 2.dp) {
                        val b = bmp
                        if (b != null && !b.isRecycled) {
                            Image(b.asImageBitmap(),
                                contentDescription = "PDF page ${index + 1} of $pageCount",
                                modifier = Modifier.fillMaxWidth(),
                                contentScale = ContentScale.FillWidth)
                        } else {
                            Box(Modifier.fillMaxWidth().height(220.dp),
                                contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
                item {
                    Text("$pageCount page(s) · rendered as you scroll",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun TextPreview(item: FsItem, onSave: (String) -> Unit) {
    val context = LocalContext.current
    var text by remember(item.id) { mutableStateOf<String?>(null) }
    var original by remember(item.id) { mutableStateOf("") }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    val readOnly = (item.size ?: 0) > 2L * 1024 * 1024 || !item.canWrite || item.id.startsWith("content://")
    LaunchedEffect(item.id) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val input = FileEngine.openInput(context, item) ?: error("Cannot open file")
                // Stream only the first 2 MB — never the whole file.
                input.use {
                    readBounded(it, 2 * 1024 * 1024).bytes.toString(Charsets.UTF_8)
                }
            }
        }
        loaded.onSuccess { text = it; original = it }
            .onFailure { error = "This file could not be read as text." }
    }
    Column(Modifier.fillMaxSize()) {
        if (readOnly) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if ((item.size ?: 0) > 2L * 1024 * 1024) "Large file — showing the first 2 MB, read-only."
                    else "Read-only here. Use Open with to edit in another app.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        when {
            error != null -> Text(error!!, modifier = Modifier.padding(24.dp))
            text == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> {
                OutlinedTextField(
                    value = text!!, onValueChange = { text = it },
                    readOnly = readOnly,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
                if (!readOnly) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (text == original) "Saved" else "Unsaved changes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f))
                        Button(onClick = { onSave(text!!); original = text!! },
                            enabled = text != original, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}

// ---------- Video preview (reference layout, user 2026-12-25) ----------

/** Loop/speed remembered for the session (not persisted). */
private object VideoSessionPrefs {
    var loop: Boolean = false
    var speed: Float = 1f
    var muted: Boolean = false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPreview(
    item: FsItem,
    onBack: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSend: () -> Unit,
    onDelete: () -> Unit,
    onDetails: () -> Unit,
    onOpenOther: () -> Unit,
    onCopy: () -> Unit = {},
    onMessage: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var playing by remember(item.id) { mutableStateOf(true) }
    var positionMs by remember(item.id) { mutableStateOf(0) }
    var durationMs by remember(item.id) { mutableStateOf(0) }
    var loop by remember { mutableStateOf(VideoSessionPrefs.loop) }
    var speed by remember { mutableStateOf(VideoSessionPrefs.speed) }
    var muted by remember { mutableStateOf(VideoSessionPrefs.muted) }
    var showMore by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var speedExpanded by remember { mutableStateOf(false) }
    var playerRef by remember(item.id) {
        mutableStateOf<android.media.MediaPlayer?>(null) }
    var viewRef by remember(item.id) { mutableStateOf<VideoView?>(null) }
    var frames by remember(item.id) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var framesFailed by remember(item.id) { mutableStateOf(false) }

    fun applyPlayerSettings(mp: android.media.MediaPlayer) {
        runCatching { mp.isLooping = loop }
        runCatching {
            mp.playbackParams = mp.playbackParams.setSpeed(speed)
        }.onFailure {
            if (speed != 1f) error =
                "This video does not support playback speed here."
        }
        runCatching { if (muted) mp.setVolume(0f, 0f) else mp.setVolume(1f, 1f) }
    }

    // Filmstrip frames: bounded (12 frames, 160px), off main thread,
    // cached for this preview, recycled on leave. Failure falls
    // back to a clean seek bar — never a freeze.
    LaunchedEffect(item.id) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    if (item.id.startsWith("content://")) {
                        retriever.setDataSource(context, Uri.parse(item.id))
                    } else {
                        retriever.setDataSource(item.id)
                    }
                    val durUs = retriever.extractMetadata(
                        android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.times(1000) ?: 0L
                    if (durUs <= 0) return@runCatching emptyList<Bitmap>()
                    val out = mutableListOf<Bitmap>()
                    for (i in 0 until 12) {
                        ensureActive()
                        val atUs = durUs * i / 12
                        val frame = retriever.getFrameAtTime(atUs,
                            android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: continue
                        val scaled = if (frame.width > 160) {
                            Bitmap.createScaledBitmap(frame, 160,
                                (160f * frame.height / frame.width).toInt()
                                    .coerceAtLeast(1), true)
                        } else frame
                        if (scaled !== frame) frame.recycle()
                        out.add(scaled)
                    }
                    out
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
        }
        if (loaded.isNullOrEmpty()) framesFailed = true else frames = loaded
    }
    DisposableEffect(item.id) {
        onDispose {
            frames.forEach { runCatching { it.recycle() } }
            val activity = context as? android.app.Activity
            runCatching {
                activity?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    LaunchedEffect(item.id) {
        while (true) {
            viewRef?.let { v ->
                positionMs = runCatching { v.currentPosition }.getOrDefault(0)
                if (durationMs <= 0) {
                    durationMs = runCatching { v.duration }.getOrDefault(0)
                        .coerceAtLeast(0)
                }
                playing = runCatching { v.isPlaying }.getOrDefault(playing)
            }
            kotlinx.coroutines.delay(250)
        }
    }

    Column(Modifier.fillMaxSize()
        .background(MaterialTheme.colorScheme.background)) {
        // Top: back left, rotate/orientation right (reference).
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(FsIcons.Back, "Back", onClick = onBack)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val stamp = item.addedAt ?: item.modifiedAt
                Text(stamp?.let {
                    java.text.SimpleDateFormat("MMMM d, yyyy",
                        java.util.Locale.getDefault()).format(java.util.Date(it))
                } ?: item.name, fontSize = 14.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatClock(durationMs), fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            GlassIconButton(FsIcons.Rotate, "Rotate screen", onClick = {
                val activity = context as? android.app.Activity
                runCatching {
                    activity?.requestedOrientation =
                        if (config.orientation ==
                            android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                            android.content.pm.ActivityInfo
                                .SCREEN_ORIENTATION_PORTRAIT
                        else android.content.pm.ActivityInfo
                            .SCREEN_ORIENTATION_LANDSCAPE
                }
            })
        }
        // Video fills the middle; tap toggles play/pause.
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)
            .pointerInput(item.id) {
                detectTapGestures(onTap = {
                    val v = viewRef ?: return@detectTapGestures
                    if (v.isPlaying) { v.pause(); playing = false }
                    else { v.start(); playing = true }
                })
            }, contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        viewRef = this
                        setVideoURI(FileEngine.itemUri(ctx, item))
                        setOnPreparedListener { mp ->
                            playerRef = mp
                            durationMs = mp.duration.coerceAtLeast(0)
                            applyPlayerSettings(mp)
                            mp.start(); playing = true
                        }
                        setOnCompletionListener {
                            if (!loop) playing = false
                        }
                        setOnErrorListener { _, _, _ ->
                            error = "This video's codec is not supported by " +
                                "the built-in player. Try Open in another app."
                            true
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    runCatching { view.stopPlayback() }
                    viewRef = null; playerRef = null
                },
            )
            if (!playing && error == null) {
                Surface(shape = androidx.compose.foundation.shape.CircleShape,
                    color = Color.Black.copy(alpha = 0.45f)) {
                    Icon(FsIcons.Play, contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.padding(14.dp).size(40.dp))
                }
            }
            error?.let { ErrorBanner(it) }
        }
        // Time + filmstrip scrubber (drag/tap to seek).
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp)) {
            Text(formatClock(positionMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f))
            Text(formatClock(durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val fraction = if (durationMs > 0)
            (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        if (frames.isNotEmpty()) {
            var stripWidthPx by remember { mutableStateOf(1f) }
            fun seekToFraction(f: Float) {
                if (durationMs > 0) {
                    val target = (f.coerceIn(0f, 1f) * durationMs).toInt()
                    viewRef?.seekTo(target); positionMs = target
                }
            }
            Box(Modifier.fillMaxWidth().height(48.dp)
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .onSizeChanged { stripWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(item.id, durationMs) {
                    detectTapGestures { offset ->
                        seekToFraction(offset.x / stripWidthPx)
                    }
                }
                .pointerInput(item.id, durationMs) {
                    detectDragGestures { change, _ ->
                        seekToFraction(change.position.x / stripWidthPx)
                    }
                }) {
                Row(Modifier.fillMaxSize()) {
                    frames.forEach { frame ->
                        if (!frame.isRecycled) {
                            Image(frame.asImageBitmap(), contentDescription = null,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                contentScale = ContentScale.Crop)
                        }
                    }
                }
                // Position indicator.
                Box(Modifier.fillMaxHeight().width(3.dp)
                    .align(Alignment.CenterStart)
                    .offset(x = with(LocalDensity.current) {
                        (stripWidthPx * fraction).toDp() })
                    .background(MaterialTheme.colorScheme.primary))
            }
        } else {
            Slider(
                value = fraction,
                onValueChange = { f ->
                    if (durationMs > 0) {
                        val target = (f * durationMs).toInt()
                        viewRef?.seekTo(target); positionMs = target
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (framesFailed) {
                Text("Filmstrip unavailable for this video — seek bar shown.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        // Reference bottom: play left, volume right.
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                val v = viewRef ?: return@IconButton
                if (v.isPlaying) { v.pause(); playing = false }
                else { v.start(); playing = true }
            }, modifier = Modifier.size(44.dp)) {
                Icon(if (playing) FsIcons.Pause else FsIcons.Play,
                    contentDescription = if (playing) "Pause" else "Play",
                    modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                muted = !muted; VideoSessionPrefs.muted = muted
                playerRef?.let { applyPlayerSettings(it) }
            }, modifier = Modifier.size(44.dp)) {
                Icon(if (muted) FsIcons.VolumeOff else FsIcons.Volume,
                    contentDescription = if (muted) "Unmute" else "Mute",
                    modifier = Modifier.size(22.dp))
            }
        }
        // Action bar: share, scissors, heart, trash, more (compact).
        Row(Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .glassTint(RoundedCornerShape(24.dp), GlassTokens.PanelAlpha)
            .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable fun act(icon: androidx.compose.ui.graphics.vector.ImageVector,
                                label: String, tint: Color? = null,
                                onClick: () -> Unit) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = onClick).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, contentDescription = label,
                        tint = tint ?: MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(21.dp))
                    Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false)
                }
            }
            act(FsIcons.Share, "Share") { onSend() }
            act(FsIcons.Scissors, "Edit") { showEditor = true }
            act(if (isFavorite) FsIcons.Heart else FsIcons.HeartBorder,
                "Favorite",
                tint = if (isFavorite) Color(0xFFE8322A) else null) {
                onToggleFavorite() }
            act(FsIcons.Trash, "Delete",
                tint = MaterialTheme.colorScheme.error) { onDelete() }
            act(FsIcons.MoreH, "More") { showMore = true }
        }
    }
    if (showEditor) {
        VideoEditor(item, durationMs, onClose = { showEditor = false },
            onSaved = onMessage)
    }

    if (showMore) {
        // Reference order: Add to album, Details, Cast, Loop,
        // Playback speed, Convert to Live photo, Copy.
        ModalBottomSheet(onDismissRequest = { showMore = false }) {
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 20.dp)) {
                ActionRow(FsIcons.Gallery, "Add to album") {
                    showMore = false
                    // Real copy into DCIM/FileSpace album folder.
                    Thread {
                        val msg = runCatching {
                            val album = File(android.os.Environment
                                .getExternalStoragePublicDirectory(
                                    android.os.Environment.DIRECTORY_DCIM),
                                "FileSpace").apply { mkdirs() }
                            val dst = File(album, item.name)
                            if (item.id.startsWith("content://")) {
                                FileEngine.openInput(context, item)?.use { input ->
                                    dst.outputStream().use { input.copyTo(it) } }
                                    ?: error("cannot open")
                            } else File(item.id).copyTo(dst, overwrite = true)
                            "Added to album DCIM/FileSpace"
                        }.getOrElse { "Add to album failed: ${it.message}" }
                        android.os.Handler(android.os.Looper.getMainLooper())
                            .post { onMessage(msg) }
                    }.start()
                }
                ActionRow(FsIcons.Info, "Details") {
                    showMore = false; onDetails() }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                ActionRow(FsIcons.Cast, "Cast",
                    reason = "No Cast route in this build yet") {
                    onMessage("Cast is not available in this build yet.") }
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Loop one video", fontSize = 14.sp,
                        modifier = Modifier.weight(1f))
                    GlassSwitch(checked = loop, onCheckedChange = { v ->
                        loop = v; VideoSessionPrefs.loop = v
                        playerRef?.let { applyPlayerSettings(it) }
                    }, description = "Loop one video")
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp)
                        .clickable { speedExpanded = !speedExpanded }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Playback speed", fontSize = 14.sp,
                        modifier = Modifier.weight(1f))
                    Text("${speed}x  >", fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (speedExpanded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp)) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            FilterChip(selected = speed == s, onClick = {
                                speed = s; VideoSessionPrefs.speed = s
                                playerRef?.let { applyPlayerSettings(it) }
                            }, label = { Text("${s}x", maxLines = 1, softWrap = false) },
                                colors = glassChipColors(),
                                border = glassChipBorder(speed == s))
                        }
                    }
                }
                ActionRow(FsIcons.Image, "Convert to Live photo",
                    reason = "Saves current frame as a photo") {
                    showMore = false
                    Thread {
                        val msg = runCatching {
                            val retriever = android.media.MediaMetadataRetriever()
                            if (item.id.startsWith("content://"))
                                retriever.setDataSource(context, Uri.parse(item.id))
                            else retriever.setDataSource(item.id)
                            val frame = retriever.getFrameAtTime(
                                positionMs * 1000L,
                                android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                                ?: error("no frame")
                            retriever.release()
                            val dir = File(android.os.Environment
                                .getExternalStoragePublicDirectory(
                                    android.os.Environment.DIRECTORY_DCIM),
                                "FileSpace").apply { mkdirs() }
                            val dst = File(dir,
                                "${item.name.substringBeforeLast('.')}-frame.jpg")
                            dst.outputStream().use {
                                frame.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                            "Saved frame photo ${dst.name}"
                        }.getOrElse { "Frame save failed: ${it.message}" }
                        android.os.Handler(android.os.Looper.getMainLooper())
                            .post { onMessage(msg) }
                    }.start()
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                ActionRow(FsIcons.Copy, "Copy") {
                    showMore = false; onCopy() }
            }
        }
    }
}
