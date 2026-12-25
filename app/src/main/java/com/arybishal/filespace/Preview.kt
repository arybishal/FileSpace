package com.arybishal.filespace

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.media.MediaPlayer
import android.widget.MediaController
import android.widget.VideoView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ImagePreview(item: FsItem, siblings: List<FsItem>) {
    val images = remember(siblings) { siblings.filter { it.kind == FileKind.IMAGE } }
    val start = images.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
    if (images.size <= 1) {
        ZoomableImage(item)
        return
    }
    val pager = rememberPagerState(initialPage = start) { images.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            ZoomableImage(images[page])
        }
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        ) {
            Text("${pager.currentPage + 1} / ${images.size}  ·  ${images[pager.currentPage].name}",
                color = Color.White, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
private fun ZoomableImage(item: FsItem) {
    val context = LocalContext.current
    var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val input = FileEngine.openInput(context, item) ?: return@runCatching null
                input.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        failed = bitmap == null
    }
    var scale by remember(item.id) { mutableStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        when {
            bitmap != null -> Image(
                bitmap!!.asImageBitmap(), contentDescription = item.name,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y)
                    .transformable(state)
                    .pointerInput(item.id) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        })
                    },
                contentScale = ContentScale.Fit,
            )
            failed -> Text("This image could not be decoded. Try Open with.",
                color = Color.White, modifier = Modifier.padding(24.dp))
            else -> CircularProgressIndicator(color = Color.White)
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

private fun formatClock(ms: Int): String {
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

@Composable
fun PdfPreview(item: FsItem) {
    val context = LocalContext.current
    var pages by remember(item.id) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }
    LaunchedEffect(item.id) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val pfd: ParcelFileDescriptor = if (item.id.startsWith("content://")) {
                    context.contentResolver.openFileDescriptor(Uri.parse(item.id), "r")
                        ?: error("Cannot open PDF")
                } else {
                    ParcelFileDescriptor.open(File(item.id), ParcelFileDescriptor.MODE_READ_ONLY)
                }
                pfd.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        val count = minOf(renderer.pageCount, 100)
                        List(count) { i ->
                            renderer.openPage(i).use { page ->
                                val w = 900
                                val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bmp
                            }
                        }
                    }
                }
            }
        }
        loading = false
        result.onSuccess { pages = it }
            .onFailure { error = "This PDF could not be opened here (it may be password-protected or damaged). Try Open with." }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Opening PDF…", style = MaterialTheme.typography.bodyMedium)
            }
            error != null -> Text(error!!, modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium)
            else -> LazyColumn(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pages) { bmp ->
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        shadowElevation = 2.dp) {
                        Image(bmp.asImageBitmap(), contentDescription = "PDF page",
                            modifier = Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    }
                }
                if (pages.size >= 100) {
                    item { Text("Showing first 100 pages. Open with a PDF app for the rest.",
                        modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall) }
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
                input.use { it.readBytes().take(2 * 1024 * 1024).toByteArray().toString(Charsets.UTF_8) }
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
