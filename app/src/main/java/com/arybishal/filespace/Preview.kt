package com.arybishal.filespace

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import android.widget.MediaController
import android.widget.VideoView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext
import java.io.File

/** Folder media in folder order (photo+video) for gallery swipe. */
fun mediaItems(siblings: List<FsItem>): List<FsItem> =
    siblings.filter { it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO }


/** Small dark-glass icon button for the immersive viewer chrome
 *  (v0.4.1): 38dp, translucent black, white icon — readable over
 *  any photo, never the huge white circles of v0.4.0. */
@Composable
fun ViewerGlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String, onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember {
        androidx.compose.foundation.interaction.MutableInteractionSource() }
    // Visual 38dp, hitbox 48dp, press scale (skills P1); dark scrim
    // keeps contrast over bright photos (glass stacking audit).
    Box(modifier.size(48.dp).pressScale(interaction)
        .clickable(interactionSource = interaction, indication = null,
            onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp)
            .background(Color.Black.copy(alpha = 0.38f),
                androidx.compose.foundation.shape.CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.18f),
                androidx.compose.foundation.shape.CircleShape)
            .clip(androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = Color.White,
                modifier = Modifier.size(19.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ImagePreview(item: FsItem, siblings: List<FsItem>,
                 chromeVisible: Boolean = true,
                 onToggleChrome: () -> Unit = {},
                 onCurrentChanged: (FsItem) -> Unit = {}) {
    // Gallery swipe (v0.2.1): photo+video pager in folder order.
    val media = remember(siblings) { mediaItems(siblings) }
    val start = media.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
    var showExif by remember { mutableStateOf(false) }
    if (media.size <= 1) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (item.kind == FileKind.VIDEO) MediaPreview(item)
            else ZoomableImage(item, onTap = onToggleChrome)
            if (item.kind == FileKind.IMAGE && chromeVisible) {
                ViewerGlassIconButton(FsIcons.Info, "Photo details (EXIF)",
                    onClick = { showExif = true },
                    modifier = Modifier.align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 56.dp, end = 10.dp))
            }
        }
        if (showExif) ExifDialog(item, onDismiss = { showExif = false })
        return
    }
    val pager = rememberPagerState(initialPage = start) { media.size }
    var zoomed by remember { mutableStateOf(false) }
    var slideshow by remember { mutableStateOf(false) }
    // Slideshow: auto-advance every 3 s; pauses while zoomed,
    // while the user is swiping (touch), and on video pages.
    LaunchedEffect(slideshow, pager.currentPage, zoomed) {
        if (!slideshow || zoomed) return@LaunchedEffect
        if (media.getOrNull(pager.currentPage)?.kind == FileKind.VIDEO)
            return@LaunchedEffect
        kotlinx.coroutines.delay(3000)
        if (slideshow && !zoomed && !pager.isScrollInProgress) {
            val next = if (pager.currentPage >= media.lastIndex) 0
                else pager.currentPage + 1
            pager.animateScrollToPage(next)
        }
    }
    // Bottom actions/date always act on the page actually shown.
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { page ->
            zoomed = false
            media.getOrNull(page)?.let(onCurrentChanged)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(),
            // Zoomed photo pans; unzoomed swipes to next media.
            userScrollEnabled = !zoomed,
            beyondViewportPageCount = 1) { page ->
            val pageItem = media[page]
            if (pageItem.kind == FileKind.VIDEO) {
                // Only the settled page owns a VideoView: neighbour
                // preload pages show a thumbnail, so videos never
                // autoplay off-screen or fight the swipe gesture
                // (Gallery video fix, v0.3.5).
                PagerVideoPage(pageItem,
                    isCurrent = page == pager.currentPage &&
                        !pager.isScrollInProgress,
                    chromeVisible = chromeVisible,
                    onToggleChrome = onToggleChrome)
            } else {
                ZoomableImage(pageItem, onTap = onToggleChrome) { scale -> zoomed = scale > 1f }
            }
        }
        // Compact chrome only (v0.4.1): no side chevrons (swipe
        // only), small counter pill + small slideshow/info glass
        // icons under the top overlay; tap photo toggles chrome.
        if (chromeVisible) {
            Surface(shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.38f),
                modifier = Modifier.align(Alignment.TopCenter)
                    .statusBarsPadding().padding(top = 60.dp)) {
                Text("${pager.currentPage + 1} / ${media.size}" +
                    if (slideshow) " · Slideshow 3s" else "",
                    fontSize = 11.sp, color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
            Row(Modifier.align(Alignment.TopEnd).statusBarsPadding()
                    .padding(top = 54.dp, end = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewerGlassIconButton(
                    if (slideshow) FsIcons.Pause else FsIcons.Play,
                    if (slideshow) "Stop slideshow" else "Start slideshow (3s)",
                    onClick = { slideshow = !slideshow })
                if (media.getOrNull(pager.currentPage)?.kind == FileKind.IMAGE) {
                    ViewerGlassIconButton(FsIcons.Info, "Photo details (EXIF)",
                        onClick = { showExif = true })
                }
            }
        }
    }
    if (showExif) {
        media.getOrNull(pager.currentPage)?.let { current ->
            ExifDialog(current, onDismiss = { showExif = false })
        }
    }
}

/** Current subtitle cue overlay (sidecar .srt). */
@Composable
private fun BoxScope.SubtitleOverlay(cues: List<SrtCue>, positionMs: Int,
                                     enabled: Boolean) {
    if (!enabled || cues.isEmpty()) return
    val text = srtCueAt(cues, positionMs.toLong()) ?: return
    Surface(color = Color.Black.copy(alpha = 0.65f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.align(Alignment.BottomCenter)
            .padding(horizontal = 24.dp, vertical = 64.dp)) {
        Text(text, color = Color.White, fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

/** Transient "Resumed at m:ss" chip. */
@Composable
private fun BoxScope.ResumedChip(resumedAtMs: Int?) {
    if (resumedAtMs == null) return
    Surface(color = Color.Black.copy(alpha = 0.65f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) {
        Text("Resumed at ${formatClock(resumedAtMs)}", color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

/** Compact bottom glass action bar (user final design
 *  2026-12-30, replaces the right rail): Edit, Share, Delete,
 *  Favorite, More above the bottom navigation / safe area.
 *  Dark translucent glass (kit v3 SurfaceAlpha over #121212),
 *  white icons, consistent colours, small labels. */
@Composable
fun MediaBottomActionBar(
    isFavorite: Boolean,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            .background(Color(0xFF121212).copy(alpha = GlassTokens.SurfaceAlpha),
                RoundedCornerShape(24.dp))
            .border(1.dp, Color.White.copy(alpha = GlassTokens.BorderAlphaDark),
                RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable fun barItem(
            icon: androidx.compose.ui.graphics.vector.ImageVector,
            label: String, tint: Color = Color.White, onClick: () -> Unit,
        ) {
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onClick)
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, contentDescription = label, tint = tint,
                    modifier = Modifier.size(21.dp))
                Text(label, fontSize = 10.sp, maxLines = 1, softWrap = false,
                    color = Color.White)
            }
        }
        barItem(FsIcons.Edit, "Edit", onClick = onEdit)
        barItem(FsIcons.Share, "Share", onClick = onShare)
        barItem(FsIcons.Trash, "Delete", onClick = onDelete)
        barItem(
            if (isFavorite) FsIcons.Heart else FsIcons.HeartBorder,
            "Favorite",
            tint = if (isFavorite) Color(0xFFFF6B61) else Color.White,
            onClick = onToggleFavorite)
        barItem(FsIcons.More, "More", onClick = onMore)
    }
}

/** One video page inside the gallery pager. Current page: real
 *  VideoView, autoplay, tap play/pause, own seek slider (no
 *  MediaController — it consumed horizontal swipes). Neighbour
 *  page: thumbnail + play badge only, nothing plays off-screen. */
@Composable
private fun PagerVideoPage(item: FsItem, isCurrent: Boolean,
                           chromeVisible: Boolean = true,
                           onToggleChrome: () -> Unit = {}) {
    val context = LocalContext.current
    if (!isCurrent) {
        Box(Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center) {
            FileTile(item, 320, showThumb = true)
            Surface(shape = androidx.compose.foundation.shape.CircleShape,
                color = Color.Black.copy(alpha = 0.5f)) {
                Icon(FsIcons.Play, contentDescription = "Video",
                    tint = Color.White,
                    modifier = Modifier.padding(14.dp).size(38.dp))
            }
        }
        return
    }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var playing by remember(item.id) { mutableStateOf(true) }
    var positionMs by remember(item.id) { mutableStateOf(0) }
    var durationMs by remember(item.id) { mutableStateOf(0) }
    var viewRef by remember(item.id) { mutableStateOf<VideoView?>(null) }
    var cues by remember(item.id) { mutableStateOf<List<SrtCue>>(emptyList()) }
    var subsOn by remember(item.id) { mutableStateOf(true) }
    var resumedAtMs by remember(item.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(item.id) {
        cues = withContext(Dispatchers.IO) { loadSidecarSubtitles(item) }
    }
    LaunchedEffect(resumedAtMs) {
        if (resumedAtMs != null) {
            kotlinx.coroutines.delay(2500); resumedAtMs = null
        }
    }
    // Save resume position on leave (throttled saves in the loop).
    DisposableEffect(item.id) {
        onDispose {
            viewRef?.let { v ->
                VideoResume.save(context, item.id,
                    runCatching { v.currentPosition }.getOrDefault(0),
                    runCatching { v.duration }.getOrDefault(0))
            }
        }
    }
    LaunchedEffect(item.id) {
        var ticks = 0
        while (true) {
            viewRef?.let { v ->
                positionMs = runCatching { v.currentPosition }.getOrDefault(0)
                if (durationMs <= 0) durationMs =
                    runCatching { v.duration }.getOrDefault(0).coerceAtLeast(0)
                playing = runCatching { v.isPlaying }.getOrDefault(playing)
                if (++ticks % 16 == 0 && playing) {
                    VideoResume.save(context, item.id, positionMs, durationMs)
                }
            }
            kotlinx.coroutines.delay(300)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    viewRef = this
                    setVideoURI(FileEngine.itemUri(ctx, item))
                    setOnPreparedListener { mp ->
                        durationMs = mp.duration.coerceAtLeast(0)
                        val target = VideoResume.resumeTarget(
                            VideoResume.load(context, item.id), durationMs)
                        if (target != null) {
                            seekTo(target); positionMs = target
                            resumedAtMs = target
                        }
                        mp.start(); playing = true
                    }
                    setOnCompletionListener {
                        playing = false
                        VideoResume.clear(context, item.id)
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
                viewRef = null
            },
        )
        // Tap layer above the VideoView; tap detector cancels on
        // drag so the pager still receives horizontal swipes.
        Box(Modifier.fillMaxSize().pointerInput(item.id) {
            detectTapGestures(onTap = { onToggleChrome() })
        })
        if (!playing && error == null) {
            Surface(shape = androidx.compose.foundation.shape.CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                modifier = Modifier.clickable {
                    viewRef?.start(); playing = true }) {
                Icon(FsIcons.Play, contentDescription = "Play",
                    tint = Color.White,
                    modifier = Modifier.padding(12.dp).size(32.dp))
            }
        }
        error?.let { ErrorBanner(it) }
        SubtitleOverlay(cues, positionMs, subsOn)
        ResumedChip(resumedAtMs)
        if (cues.isNotEmpty() && chromeVisible) {
            FilterChip(selected = subsOn, onClick = { subsOn = !subsOn },
                label = { Text("CC", maxLines = 1, softWrap = false) },
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 176.dp))
        }
        // Seek above the bottom action bar; tap video toggles chrome.
        if (chromeVisible) Column(Modifier.align(Alignment.BottomStart)
                .fillMaxWidth().navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, bottom = 92.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ViewerGlassIconButton(
                    if (playing) FsIcons.Pause else FsIcons.Play,
                    if (playing) "Pause" else "Play",
                    onClick = {
                        val v = viewRef ?: return@ViewerGlassIconButton
                        if (v.isPlaying) { v.pause(); playing = false }
                        else { v.start(); playing = true }
                    })
                Spacer(Modifier.width(10.dp))
                Text(formatClock(positionMs), color = Color.White,
                    fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(formatClock(durationMs), color = Color.White, fontSize = 11.sp)
            }
            Slider(
                value = if (durationMs > 0)
                    (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                onValueChange = { f ->
                    if (durationMs > 0) {
                        val target = (f * durationMs).toInt()
                        viewRef?.seekTo(target); positionMs = target
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ZoomableImage(item: FsItem, onTap: () -> Unit = {},
                          onZoomChanged: (Float) -> Unit = {}) {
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
    var gifFailed by remember(item.id) { mutableStateOf(false) }
    val isGif = item.extension == "gif" || item.mimeType == "image/gif"
    Box(Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center) {
        val bmp = bitmap
        when {
            isGif && !gifFailed -> AnimatedGifImage(
                item,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y)
                    .transformable(state, canPan = { scale > 1f })
                    .pointerInput(item.id) {
                        detectTapGestures(onTap = { onTap() }, onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                            onZoomChanged(scale)
                        })
                    },
                onFailed = { gifFailed = true },
            )
            bmp != null && !bmp.isRecycled -> Image(
                bmp.asImageBitmap(), contentDescription = item.name,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y)
                    .transformable(state, canPan = { scale > 1f })
                    .pointerInput(item.id) {
                        detectTapGestures(onTap = { onTap() }, onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                            onZoomChanged(scale)
                        })
                    },
                contentScale = ContentScale.Fit,
            )
            failed -> Text("This image could not be decoded. Try Open in another app.",
                color = Color.White,
                modifier = Modifier.padding(24.dp))
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
fun MediaPreview(item: FsItem) {
    val context = LocalContext.current
    var error by remember(item.id) { mutableStateOf<String?>(null) }

    if (item.kind == FileKind.VIDEO) {
        var positionMs by remember(item.id) { mutableStateOf(0) }
        var cues by remember(item.id) { mutableStateOf<List<SrtCue>>(emptyList()) }
        var subsOn by remember(item.id) { mutableStateOf(true) }
        var resumedAtMs by remember(item.id) { mutableStateOf<Int?>(null) }
        var viewRef by remember(item.id) { mutableStateOf<VideoView?>(null) }
        LaunchedEffect(item.id) {
            cues = withContext(Dispatchers.IO) { loadSidecarSubtitles(item) }
        }
        LaunchedEffect(resumedAtMs) {
            if (resumedAtMs != null) {
                kotlinx.coroutines.delay(2500); resumedAtMs = null
            }
        }
        DisposableEffect(item.id) {
            onDispose {
                viewRef?.let { v ->
                    VideoResume.save(context, item.id,
                        runCatching { v.currentPosition }.getOrDefault(0),
                        runCatching { v.duration }.getOrDefault(0))
                }
            }
        }
        LaunchedEffect(item.id) {
            var ticks = 0
            while (true) {
                viewRef?.let { v ->
                    positionMs = runCatching { v.currentPosition }.getOrDefault(0)
                    if (++ticks % 10 == 0 &&
                        runCatching { v.isPlaying }.getOrDefault(false)) {
                        VideoResume.save(context, item.id, positionMs,
                            runCatching { v.duration }.getOrDefault(0))
                    }
                }
                kotlinx.coroutines.delay(500)
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        viewRef = this
                        setVideoURI(FileEngine.itemUri(ctx, item))
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnPreparedListener { mp ->
                            val target = VideoResume.resumeTarget(
                                VideoResume.load(context, item.id),
                                mp.duration.coerceAtLeast(0))
                            if (target != null) {
                                seekTo(target); positionMs = target
                                resumedAtMs = target
                            }
                            mp.start()
                        }
                        setOnCompletionListener {
                            VideoResume.clear(context, item.id)
                        }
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
                    viewRef = null
                },
            )
            SubtitleOverlay(cues, positionMs, subsOn)
            ResumedChip(resumedAtMs)
            if (cues.isNotEmpty()) {
                FilterChip(selected = subsOn, onClick = { subsOn = !subsOn },
                    label = { Text("CC", maxLines = 1, softWrap = false) },
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 12.dp))
            }
            error?.let { ErrorBanner(it) }
        }
        return
    }

    // Audio: foreground service owns playback (AudioService.kt) so
    // leaving this screen keeps it playing; Stop ends it fully.
    RequestNotificationPermissionOnce()
    LaunchedEffect(item.id) {
        if (AudioPlayerState.itemId != item.id) AudioController.play(context, item)
    }
    val isCurrent = AudioPlayerState.itemId == item.id
    val playing = isCurrent && AudioPlayerState.playing
    val positionMs = if (isCurrent) AudioPlayerState.positionMs else 0
    val durationMs = if (isCurrent) AudioPlayerState.durationMs else 0
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)) {
            FileTile(item, 96, showThumb = false)
            Spacer(Modifier.height(16.dp))
            Text(item.name, color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text("Keeps playing in the background — control it from the notification.",
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            Slider(
                value = if (durationMs > 0)
                    (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                onValueChange = { frac ->
                    if (durationMs > 0)
                        AudioController.seekTo((frac * durationMs).toInt())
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
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(onClick = {
                    AudioController.toggle(context, item)
                }, modifier = Modifier.size(64.dp)) {
                    Icon(if (playing) FsIcons.Pause else FsIcons.Play,
                        contentDescription = if (playing) "Pause" else "Play",
                        modifier = Modifier.size(32.dp))
                }
                OutlinedButton(onClick = { AudioController.stop(context) },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Stop")
                }
            }
        }
        (error ?: AudioPlayerState.error?.takeIf { isCurrent })
            ?.let { ErrorBanner(it) }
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
                val w = widthPx.coerceIn(320, 2560)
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PdfPreview(item: FsItem, fullscreen: Boolean = false,
               onToggleFullscreen: () -> Unit = {}) {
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
    var zoom by remember(item.id) { mutableStateOf(1f) }
    var showJump by remember(item.id) { mutableStateOf(false) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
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
            s != null -> Column(Modifier.fillMaxSize()) {
                // Compact glass control bar (v0.4.2): page pill
                // (tap = jump), prev/next icons, - 100% +, fit
                // width, fullscreen. No huge ovals/plain text.
                val currentPage = (listState.firstVisibleItemIndex + 1)
                    .coerceIn(1, pageCount.coerceAtLeast(1))
                Row(Modifier.fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .glassTint(RoundedCornerShape(18.dp),
                            GlassTokens.PanelAlpha, shadow = 0.dp)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$currentPage / $pageCount", fontSize = 12.sp,
                        maxLines = 1, softWrap = false,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest
                                .copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .clickable { showJump = true }
                            .padding(horizontal = 10.dp, vertical = 10.dp))
                    CompactGlassIconButton(FsIcons.ChevronL, "Previous page",
                        onClick = { scope.launch {
                            listState.animateScrollToItem(
                                (listState.firstVisibleItemIndex - 1)
                                    .coerceAtLeast(0)) } },
                        enabled = currentPage > 1)
                    CompactGlassIconButton(FsIcons.ChevronR, "Next page",
                        onClick = { scope.launch {
                            listState.animateScrollToItem(
                                (listState.firstVisibleItemIndex + 1)
                                    .coerceAtMost((pageCount - 1)
                                        .coerceAtLeast(0))) } },
                        enabled = currentPage < pageCount)
                    Spacer(Modifier.weight(1f))
                    ZoomControl(zoom, onZoom = { zoom = it })
                    CompactGlassIconButton(FsIcons.FitWidth, "Fit width",
                        onClick = { zoom = 1f })
                    CompactGlassIconButton(
                        if (fullscreen) FsIcons.FullscreenExit
                        else FsIcons.Fullscreen,
                        if (fullscreen) "Exit fullscreen" else "Fullscreen",
                        onClick = onToggleFullscreen)
                }
              LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                items(pageCount, key = { it }) { index ->
                    var bmp by remember(index) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(index, widthPx, zoom) {
                        bmp = withContext(Dispatchers.IO) {
                            s.render(index, ((widthPx - with(density) { 24.dp.roundToPx() }) * zoom).toInt().coerceAtLeast(1))
                        }
                    }
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        shadowElevation = 2.dp) {
                        val b = bmp
                        if (b != null && !b.isRecycled) {
                            var pageScale by remember(index) { mutableStateOf(1f) }
                            var pageOffset by remember(index) {
                                mutableStateOf(Offset.Zero) }
                            val pageTransform = rememberTransformableState {
                                    zoomChange, pan, _ ->
                                pageScale = (pageScale * zoomChange)
                                    .coerceIn(1f, 4f)
                                pageOffset = if (pageScale > 1f)
                                    pageOffset + pan else Offset.Zero
                            }
                            Image(b.asImageBitmap(),
                                contentDescription = "PDF page ${index + 1} of $pageCount",
                                modifier = Modifier.fillMaxWidth()
                                    .graphicsLayer(scaleX = pageScale,
                                        scaleY = pageScale,
                                        translationX = pageOffset.x,
                                        translationY = pageOffset.y)
                                    .transformable(pageTransform,
                                        canPan = { pageScale > 1f }),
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
                    Text("$pageCount page(s) · pinch a page to zoom · text search is not available for PDF in this viewer",
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
              }
            }
        }
    }
    if (showJump && pageCount > 0) {
        var pageText by remember {
            mutableStateOf("${listState.firstVisibleItemIndex + 1}") }
        val target = pageText.toIntOrNull()
        AlertDialog(
            onDismissRequest = { showJump = false },
            title = { Text("Go to page") },
            text = {
                OutlinedTextField(
                    value = pageText,
                    onValueChange = { pageText = it.filter { c -> c.isDigit() } },
                    label = { Text("Page (1–$pageCount)") },
                    singleLine = true,
                    isError = target == null || target !in 1..pageCount,
                    modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    showJump = false
                    scope.launch { listState.scrollToItem((target ?: 1) - 1) }
                }, enabled = target != null && target in 1..pageCount,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showJump = false },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            })
    }
}

@Composable
fun TextPreview(item: FsItem, fullscreen: Boolean = false,
                onToggleFullscreen: () -> Unit = {},
                onSave: (String) -> Unit) {
    val context = LocalContext.current
    var text by remember(item.id) { mutableStateOf<String?>(null) }
    var original by remember(item.id) { mutableStateOf("") }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var encoding by remember(item.id) { mutableStateOf("UTF-8") }
    var textZoom by remember(item.id) { mutableStateOf(1f) }
    var textQuery by remember(item.id) { mutableStateOf("") }
    var pendingEncoding by remember(item.id) { mutableStateOf<String?>(null) }
    var showDiscard by remember(item.id) { mutableStateOf(false) }
    var allowBack by remember(item.id) { mutableStateOf(false) }
    val readOnly = (item.size ?: 0) > 2L * 1024 * 1024 || !item.canWrite || item.id.startsWith("content://")
    val dirty = text != null && text != original
    // Unsaved-changes warning on back (system back; the top-bar
    // back is the host screen's — see report integration note).
    androidx.activity.compose.BackHandler(enabled = dirty && !allowBack) {
        showDiscard = true
    }
    LaunchedEffect(item.id, encoding) {
        val charset = when (encoding) {
            "UTF-16" -> Charsets.UTF_16
            "ISO-8859-1" -> Charsets.ISO_8859_1
            else -> Charsets.UTF_8
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val input = FileEngine.openInput(context, item) ?: error("Cannot open file")
                // Stream only the first 2 MB — never the whole file.
                input.use {
                    readBounded(it, 2 * 1024 * 1024).bytes.toString(charset)
                }
            }
        }
        loaded.onSuccess { text = it; original = it; error = null }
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
        // Search (match count) + text zoom front controls.
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = textQuery,
                onValueChange = { textQuery = it },
                placeholder = { Text("Search") }, singleLine = true,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            val matchCount = if (textQuery.isBlank() || text == null) 0
                else text!!.lowercase().split(textQuery.lowercase()).size - 1
            if (textQuery.isNotBlank()) Text("$matchCount",
                style = MaterialTheme.typography.bodySmall)
            ZoomControl(textZoom, onZoom = { textZoom = it },
                min = 0.6f, max = 3f, step = 0.2f)
            CompactGlassIconButton(
                if (fullscreen) FsIcons.FullscreenExit else FsIcons.Fullscreen,
                if (fullscreen) "Exit fullscreen" else "Fullscreen",
                onClick = onToggleFullscreen)
        }
        // Encoding choice: reloads the file in that charset.
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Encoding", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf("UTF-8", "UTF-16", "ISO-8859-1").forEach { enc ->
                FilterChip(selected = encoding == enc, onClick = {
                    if (enc == encoding) return@FilterChip
                    if (dirty) pendingEncoding = enc else encoding = enc
                }, label = { Text(enc, maxLines = 1, softWrap = false) })
            }
        }
        if (encoding != "UTF-8" && !readOnly) {
            Text("Saving writes UTF-8 (converts from $encoding).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp))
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
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp * textZoom),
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
    if (pendingEncoding != null) {
        AlertDialog(
            onDismissRequest = { pendingEncoding = null },
            title = { Text("Unsaved changes") },
            text = { Text("Reloading as ${pendingEncoding} will discard your unsaved edits.") },
            confirmButton = {
                Button(onClick = {
                    encoding = pendingEncoding!!; pendingEncoding = null
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Discard & reload") }
            },
            dismissButton = {
                TextButton(onClick = { pendingEncoding = null },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep editing") }
            })
    }
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("Unsaved changes") },
            text = { Text("You have unsaved edits. Discard them and go back?") },
            confirmButton = {
                Button(onClick = {
                    showDiscard = false
                    allowBack = true
                    (context as? androidx.activity.ComponentActivity)
                        ?.onBackPressedDispatcher?.onBackPressed()
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep editing") }
            })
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
    var cues by remember(item.id) { mutableStateOf<List<SrtCue>>(emptyList()) }
    var subsOn by remember(item.id) { mutableStateOf(true) }
    LaunchedEffect(item.id) {
        cues = withContext(Dispatchers.IO) { loadSidecarSubtitles(item) }
    }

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
            viewRef?.let { v ->
                VideoResume.save(context, item.id,
                    runCatching { v.currentPosition }.getOrDefault(0),
                    runCatching { v.duration }.getOrDefault(0))
            }
            frames.forEach { runCatching { it.recycle() } }
            val activity = context as? android.app.Activity
            runCatching {
                activity?.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    LaunchedEffect(item.id) {
        var ticks = 0
        while (true) {
            viewRef?.let { v ->
                positionMs = runCatching { v.currentPosition }.getOrDefault(0)
                if (durationMs <= 0) {
                    durationMs = runCatching { v.duration }.getOrDefault(0)
                        .coerceAtLeast(0)
                }
                playing = runCatching { v.isPlaying }.getOrDefault(playing)
                if (++ticks % 20 == 0 && playing) {
                    VideoResume.save(context, item.id, positionMs, durationMs)
                }
            }
            kotlinx.coroutines.delay(250)
        }
    }

    var chromeVisible by remember(item.id) { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // Compact top overlay row on black (v0.4.1).
        if (chromeVisible) Row(Modifier.fillMaxWidth().statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ViewerGlassIconButton(FsIcons.Back, "Back", onClick = onBack)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val stamp = item.addedAt ?: item.modifiedAt
                Text(stamp?.let { formatDateLong(it) } ?: safeDisplayName(item.name), fontSize = 13.sp, color = Color.White,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatClock(durationMs), fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.75f))
            }
            ViewerGlassIconButton(FsIcons.More, "More actions",
                onClick = { showMore = true })
            ViewerGlassIconButton(FsIcons.Rotate, "Rotate screen", onClick = {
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
                detectTapGestures(onTap = { chromeVisible = !chromeVisible })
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
                            val target = VideoResume.resumeTarget(
                                VideoResume.load(context, item.id), durationMs)
                            if (target != null) {
                                seekTo(target); positionMs = target
                                onMessage("Resumed at ${formatClock(target)}")
                            }
                            mp.start(); playing = true
                        }
                        setOnCompletionListener {
                            if (!loop) {
                                playing = false
                                VideoResume.clear(context, item.id)
                            }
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
                    color = Color.Black.copy(alpha = 0.45f),
                    modifier = Modifier.clickable {
                        viewRef?.start(); playing = true }) {
                    Icon(FsIcons.Play, contentDescription = "Play",
                        tint = Color.White,
                        modifier = Modifier.padding(12.dp).size(32.dp))
                }
            }
            SubtitleOverlay(cues, positionMs, subsOn)
            error?.let { ErrorBanner(it) }
        }
        // Time + filmstrip scrubber (drag/tap to seek).
        if (chromeVisible) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp)) {
            Text(formatClock(positionMs),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f))
            Text(formatClock(durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f))
        }
        val fraction = if (durationMs > 0)
            (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        if (chromeVisible && frames.isNotEmpty()) {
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
        } else if (chromeVisible) {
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
        if (chromeVisible) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                val v = viewRef ?: return@IconButton
                if (v.isPlaying) { v.pause(); playing = false }
                else { v.start(); playing = true }
            }, modifier = Modifier.size(44.dp)) {
                Icon(if (playing) FsIcons.Pause else FsIcons.Play,
                    contentDescription = if (playing) "Pause" else "Play", tint = Color.White,
                    modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                muted = !muted; VideoSessionPrefs.muted = muted
                playerRef?.let { applyPlayerSettings(it) }
            }, modifier = Modifier.size(44.dp)) {
                Icon(if (muted) FsIcons.VolumeOff else FsIcons.Volume,
                    contentDescription = if (muted) "Unmute" else "Mute", tint = Color.White,
                    modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(84.dp))
    }
    // Bottom glass action bar (user final design), same as photo
    // viewer; seek/filmstrip/play/volume above it.
    if (chromeVisible) MediaBottomActionBar(
        isFavorite = isFavorite,
        onEdit = { showEditor = true },
        onShare = onSend,
        onDelete = onDelete,
        onToggleFavorite = onToggleFavorite,
        onMore = { showMore = true },
        modifier = Modifier.align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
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
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Subtitles", fontSize = 14.sp)
                        Text(if (cues.isEmpty())
                                "No .srt file next to this video"
                            else "Sidecar .srt · ${cues.size} cues",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    GlassSwitch(checked = subsOn && cues.isNotEmpty(),
                        onCheckedChange = { subsOn = it },
                        description = "Subtitles")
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
