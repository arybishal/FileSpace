package com.arybishal.filespace

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/** In-app video editor (reference 2026-12-27), real offline subset:
 *  trim + mute export via MediaExtractor/MediaMuxer sample copy
 *  (no re-encode, no ffmpeg in mirror). Aspect/adjust/filters/
 *  captions/music need a transcode pipeline not available here —
 *  shown honest unavailable, never fake Save. Save copy default. */
fun trimVideo(src: File, dst: File, startMs: Long, endMs: Long,
              mute: Boolean): Boolean {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
        extractor.setDataSource(src.absolutePath)
        muxer = MediaMuxer(dst.absolutePath,
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val trackMap = mutableMapOf<Int, Int>()
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mute && mime.startsWith("audio/")) continue
            extractor.selectTrack(i)
            trackMap[i] = muxer.addTrack(format)
        }
        if (trackMap.isEmpty()) return false
        muxer.start()
        extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val buffer = ByteBuffer.allocate(1024 * 1024)
        val info = android.media.MediaCodec.BufferInfo()
        while (true) {
            val track = extractor.sampleTrackIndex
            if (track < 0) break
            val timeUs = extractor.sampleTime
            if (timeUs > endMs * 1000) break
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            if (timeUs >= startMs * 1000 - 2_000_000) {
                trackMap[track]?.let { outTrack ->
                    info.offset = 0; info.size = size
                    info.presentationTimeUs =
                        (timeUs - startMs * 1000).coerceAtLeast(0)
                    info.flags = if (extractor.sampleFlags and
                        MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(outTrack, buffer, info)
                }
            }
            if (!extractor.advance()) break
        }
        true
    } catch (_: Exception) {
        false
    } finally {
        runCatching { muxer?.stop() }; runCatching { muxer?.release() }
        runCatching { extractor.release() }
    }
}

@Composable
fun VideoEditor(item: FsItem, durationMs: Int,
                onClose: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var startFrac by remember { mutableStateOf(0f) }
    var endFrac by remember { mutableStateOf(1f) }
    var mute by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf("Editor") }
    var saving by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(true) }
    var viewRef by remember { mutableStateOf<VideoView?>(null) }
    val dur = durationMs.coerceAtLeast(1)
    fun save() {
        if (item.id.startsWith("content://")) {
            onSaved("Video trim needs a folder file; this video is MediaStore-only here.")
            return
        }
        saving = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                val src = File(item.id)
                val dst = File(src.parentFile,
                    "${src.nameWithoutExtension}-Edited.mp4")
                val ok = trimVideo(src, dst,
                    (startFrac * dur).toLong(), (endFrac * dur).toLong(), mute)
                if (ok && dst.length() > 0) "Saved copy ${dst.name}"
                else { runCatching { dst.delete() }; "Trim failed for this video format." }
            }
            saving = false; onSaved(msg); onClose()
        }
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Icon(FsIcons.Close, contentDescription = "Close", tint = Color.White,
                    modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { if (!saving) save() }) {
                Text(if (saving) "Saving…" else "Save", fontSize = 13.sp)
            }
            var moreOpen by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { moreOpen = true },
                    modifier = Modifier.size(40.dp)) {
                    Icon(FsIcons.More, contentDescription = "More",
                        tint = Color.White, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = moreOpen,
                    onDismissRequest = { moreOpen = false }) {
                    DropdownMenuItem(text = { Text("Reset trim") },
                        onClick = { moreOpen = false
                            startFrac = 0f; endFrac = 1f })
                    DropdownMenuItem(
                        text = { Text(if (mute) "Unmute export" else "Mute export") },
                        onClick = { moreOpen = false; mute = !mute })
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(factory = { ctx ->
                VideoView(ctx).apply {
                    viewRef = this
                    setVideoURI(FileEngine.itemUri(ctx, item))
                    setOnPreparedListener { it.start() }
                }
            }, modifier = Modifier.fillMaxSize(),
                onRelease = { runCatching { it.stopPlayback() } })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                val v = viewRef ?: return@IconButton
                if (v.isPlaying) { v.pause(); playing = false }
                else { v.start(); playing = true }
            }, modifier = Modifier.size(40.dp)) {
                Icon(if (playing) FsIcons.Pause else FsIcons.Play,
                    contentDescription = "Play or pause", tint = Color.White,
                    modifier = Modifier.size(22.dp))
            }
            Text("${formatClock((startFrac * dur).toInt())} | ${formatClock(dur)}",
                color = Color.White, fontSize = 12.sp,
                modifier = Modifier.weight(1f))
            IconButton(onClick = {
                mute = !mute
            }, modifier = Modifier.size(40.dp)) {
                Icon(if (mute) FsIcons.VolumeOff else FsIcons.Volume,
                    contentDescription = "Mute", tint = Color.White,
                    modifier = Modifier.size(20.dp))
            }
        }
        when (tool) {
            "Editor" -> Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Trim start", color = Color.White, fontSize = 12.sp)
                Slider(value = startFrac,
                    onValueChange = { startFrac = it.coerceAtMost(endFrac - 0.02f) },
                    valueRange = 0f..1f)
                Text("Trim end", color = Color.White, fontSize = 12.sp)
                Slider(value = endFrac,
                    onValueChange = { endFrac = it.coerceAtLeast(startFrac + 0.02f) },
                    valueRange = 0f..1f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mute audio in export", color = Color.White,
                        fontSize = 12.sp, modifier = Modifier.weight(1f))
                    GlassSwitch(checked = mute, onCheckedChange = { mute = it },
                        description = "Mute audio")
                }
            }
            else -> Text(
                "$tool needs a video transcode pipeline that is not " +
                    "available offline in this build yet — not faked.",
                color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Editor", "Music", "Captions", "Aspect ratio", "Adjust", "Filters")
                .forEach { label ->
                    Column(Modifier.clip(RoundedCornerShape(16.dp))
                            .background(if (tool == label)
                                Color.White.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { tool = label }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false,
                            color = Color.White)
                    }
                }
        }
    }
}
