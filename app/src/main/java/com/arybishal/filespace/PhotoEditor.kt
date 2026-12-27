package com.arybishal.filespace

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** In-app photo editor (user 2026-12-27): crop ratios, rotate/flip,
 *  brightness/contrast/saturation, filter presets, undo/reset,
 *  Save copy (default) / Replace with confirmation. Bounded memory:
 *  preview downsampled, export capped 6000px longest edge. EXIF
 *  orientation baked upright on load. No fake tools. */
data class EditParams(
    val brightness: Float = 0f, val contrast: Float = 1f,
    val saturation: Float = 1f, val rotation: Int = 0,
    val flipH: Boolean = false, val cropRatio: Float? = null,
    val filter: Int = 0, val warmth: Float = 0f,
    val sharpness: Float = 0f, val blur: Float = 0f,
    val straighten: Float = 0f, val text: String = "",
)

val FILTER_NAMES = listOf("Original", "Vivid", "Warm", "Cool", "Mono", "Fade")
val CROP_NAMES = listOf<Pair<String, Float?>>(
    "Free" to null, "1:1" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f,
    "16:9" to 16f / 9f, "9:16" to 9f / 16f)

fun applyEdit(src: Bitmap, p: EditParams): Bitmap {
    var bmp = src
    // Center crop to ratio.
    p.cropRatio?.let { ratio ->
        val w = bmp.width; val h = bmp.height
        val cur = w.toFloat() / h
        val (cw, ch) = if (cur > ratio) (h * ratio).toInt() to h
                       else w to (w / ratio).toInt()
        if (cw in 1 until w || ch in 1 until h) {
            bmp = Bitmap.createBitmap(bmp, (w - cw) / 2, (h - ch) / 2,
                cw.coerceAtLeast(1), ch.coerceAtLeast(1))
        }
    }
    // Rotate/flip/straighten.
    if (p.rotation != 0 || p.flipH || p.straighten != 0f) {
        val m = Matrix().apply {
            if (p.flipH) postScale(-1f, 1f)
            postRotate(p.rotation + p.straighten)
        }
        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }
    // Colour: brightness/contrast/saturation + preset.
    val cm = ColorMatrix()
    val sat = ColorMatrix().apply { setSaturation(p.saturation) }
    cm.postConcat(sat)
    val c = p.contrast; val b = p.brightness * 255f
    val bc = ColorMatrix(floatArrayOf(
        c, 0f, 0f, 0f, b, 0f, c, 0f, 0f, b, 0f, 0f, c, 0f, b,
        0f, 0f, 0f, 1f, 0f))
    cm.postConcat(bc)
    when (p.filter) {
        1 -> cm.postConcat(ColorMatrix().apply { setSaturation(1.5f) }) // Vivid
        2 -> cm.postConcat(ColorMatrix(floatArrayOf( // Warm
            1.1f,0f,0f,0f,10f, 0f,1f,0f,0f,0f, 0f,0f,0.9f,0f,-10f, 0f,0f,0f,1f,0f)))
        3 -> cm.postConcat(ColorMatrix(floatArrayOf( // Cool
            0.9f,0f,0f,0f,-10f, 0f,1f,0f,0f,0f, 0f,0f,1.1f,0f,10f, 0f,0f,0f,1f,0f)))
        4 -> cm.postConcat(ColorMatrix().apply { setSaturation(0f) }) // Mono
        5 -> cm.postConcat(ColorMatrix(floatArrayOf( // Fade
            0.85f,0f,0f,0f,25f, 0f,0.85f,0f,0f,25f, 0f,0f,0.85f,0f,25f, 0f,0f,0f,1f,0f)))
    }
    if (p.warmth != 0f) {
        val w = p.warmth * 30f
        cm.postConcat(ColorMatrix(floatArrayOf(
            1f,0f,0f,0f,w, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,-w, 0f,0f,0f,1f,0f)))
    }
    var out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(bmp, 0f, 0f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) })
    if (p.blur > 0f) { // real blur via down/upscale
        val f = (1f - p.blur * 0.92f).coerceAtLeast(0.04f)
        val small = Bitmap.createScaledBitmap(out,
            (out.width * f).toInt().coerceAtLeast(1),
            (out.height * f).toInt().coerceAtLeast(1), true)
        out = Bitmap.createScaledBitmap(small, out.width, out.height, true)
    }
    if (p.sharpness > 0f && out.width * out.height <= 9_000_000) {
        out = sharpen(out, p.sharpness)
    }
    if (p.text.isNotBlank()) {
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = out.width / 14f
            setShadowLayer(6f, 0f, 2f, android.graphics.Color.BLACK)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(p.text, out.width / 2f, out.height * 0.92f, paint)
    }
    return out
}

private fun sharpen(src: Bitmap, amount: Float): Bitmap {
    val w = src.width; val h = src.height
    val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
    val outPx = px.copyOf(); val k = amount
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        fun ch(shift: Int): Int {
            val c = (px[i] shr shift) and 0xFF
            val avg = (((px[i-1] shr shift) and 0xFF) + ((px[i+1] shr shift) and 0xFF) +
                ((px[i-w] shr shift) and 0xFF) + ((px[i+w] shr shift) and 0xFF)) / 4
            return (c + (c - avg) * k).toInt().coerceIn(0, 255)
        }
        outPx[i] = (px[i] and 0xFF000000.toInt()) or (ch(16) shl 16) or
            (ch(8) shl 8) or ch(0)
    }
    return Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888)
}

/** Histogram-based auto enhance (offline, no AI claim). */
fun autoEnhanceParams(src: Bitmap): EditParams {
    val small = Bitmap.createScaledBitmap(src, 64, 64, true)
    var sum = 0.0; var sumSq = 0.0; val n = 64 * 64
    for (y in 0 until 64) for (x in 0 until 64) {
        val c = small.getPixel(x, y)
        val lum = (0.299 * android.graphics.Color.red(c) +
            0.587 * android.graphics.Color.green(c) +
            0.114 * android.graphics.Color.blue(c)) / 255.0
        sum += lum; sumSq += lum * lum
    }
    val mean = sum / n
    val sd = kotlin.math.sqrt((sumSq / n - mean * mean).coerceAtLeast(0.0))
    return EditParams(
        brightness = (0.5 - mean).toFloat().coerceIn(-0.25f, 0.25f),
        contrast = (0.22 / sd.coerceAtLeast(0.05)).toFloat().coerceIn(0.85f, 1.35f),
        saturation = 1.12f)
}

private fun decodeUpright(path: String, maxEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
    val bmp = BitmapFactory.decodeFile(path,
        BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val orient = runCatching {
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val m = Matrix()
    when (orient) {
        ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
        else -> return bmp
    }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
}

@Composable
fun PhotoEditor(item: FsItem, onClose: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var params by remember(item.id) { mutableStateOf(EditParams()) }
    var undo by remember(item.id) { mutableStateOf<List<EditParams>>(emptyList()) }
    var tool by remember { mutableStateOf("Adjust") }
    var confirmReplace by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val isFile = !item.id.startsWith("content://")
    LaunchedEffect(item.id) {
        source = withContext(Dispatchers.IO) {
            if (isFile) decodeUpright(item.id, 1024)
            else runCatching {
                FileEngine.openInput(context, item)?.use {
                    BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    fun update(p: EditParams) { undo = undo + params; params = p }
    fun save(replace: Boolean) {
        if (!isFile) { onSaved("Save copy needs a folder file; use Open with for this photo."); return }
        saving = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val full = decodeUpright(item.id, 6000) ?: error("decode failed")
                    val edited = applyEdit(full, params)
                    val orig = File(item.id)
                    val ext = orig.extension.lowercase()
                    val target = if (replace) File(orig.parentFile, ".${orig.name}.edit-tmp")
                        else File(orig.parentFile,
                            "${orig.nameWithoutExtension}-Edited.${if (ext == "png") "png" else "jpg"}")
                    FileOutputStream(target).use { out ->
                        edited.compress(
                            if (ext == "png") Bitmap.CompressFormat.PNG
                            else Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    if (replace) {
                        if (!target.renameTo(orig)) {
                            target.copyTo(orig, overwrite = true); target.delete()
                        }
                        "Replaced ${orig.name}"
                    } else "Saved copy ${target.name}"
                }.getOrElse { "Save failed: ${it.message}" }
            }
            saving = false; onSaved(msg); onClose()
        }
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Cancel", color = Color.White) }
            Text("Edit photo", color = Color.White, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                undo.lastOrNull()?.let { params = it; undo = undo.dropLast(1) }
            }, enabled = undo.isNotEmpty()) { Text("Undo") }
            TextButton(onClick = { update(EditParams()) }) { Text("Reset") }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val src = source
            if (src == null) CircularProgressIndicator()
            else {
                val preview = remember(src, params) { applyEdit(src, params) }
                Image(preview.asImageBitmap(), contentDescription = item.name,
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    contentScale = ContentScale.Fit)
            }
        }
        // Tool panels (front, thumb reach), animated switch 200ms,
        // instant when system animations are off.
        val editorAnimate = rememberAnimationsEnabled()
        AnimatedContent(targetState = tool, label = "editorTool",
            transitionSpec = {
                if (editorAnimate)
                    (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 4 })
                        .togetherWith(fadeOut(tween(120)))
                else fadeIn(tween(0)).togetherWith(fadeOut(tween(0)))
            }) { currentTool ->
        when (currentTool) {
            "Crop" -> Row(Modifier.horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CROP_NAMES.forEach { (name, ratio) ->
                    FilterChip(selected = params.cropRatio == ratio,
                        onClick = { update(params.copy(cropRatio = ratio)) },
                        label = { Text(name, maxLines = 1, softWrap = false) })
                }
            }
            "Filter" -> Row(Modifier.horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FILTER_NAMES.forEachIndexed { i, name ->
                    FilterChip(selected = params.filter == i,
                        onClick = { update(params.copy(filter = i)) },
                        label = { Text(name, maxLines = 1, softWrap = false) })
                }
            }
            "AI" -> Text(
                "AI background remove/blur, object erase and upscale " +
                    "need a one-time model download (internet first " +
                    "use, then offline). Not included in this build " +
                    "yet — nothing here is faked.",
                color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            "Text" -> Column(Modifier.padding(horizontal = 20.dp)) {
                OutlinedTextField(value = params.text,
                    onValueChange = { params = params.copy(text = it) },
                    label = { Text("Text / sticker emoji") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            else -> Column(Modifier.padding(horizontal = 20.dp)
                    .verticalScroll(rememberScrollState())) {
                @Composable fun adj(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
                                    onChange: (Float) -> Unit) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.width(92.dp))
                        Slider(value = value, onValueChange = onChange,
                            valueRange = range, modifier = Modifier.weight(1f))
                    }
                }
                adj("Brightness", params.brightness, -0.5f..0.5f) {
                    params = params.copy(brightness = it) }
                adj("Contrast", params.contrast, 0.5f..1.5f) {
                    params = params.copy(contrast = it) }
                adj("Saturation", params.saturation, 0f..2f) {
                    params = params.copy(saturation = it) }
                adj("Warmth", params.warmth, -1f..1f) {
                    params = params.copy(warmth = it) }
                adj("Sharpness", params.sharpness, 0f..1.5f) {
                    params = params.copy(sharpness = it) }
                adj("Blur", params.blur, 0f..1f) {
                    params = params.copy(blur = it) }
                adj("Straighten", params.straighten, -15f..15f) {
                    params = params.copy(straighten = it) }
            }
        }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow
                    .copy(alpha = 0.96f), RoundedCornerShape(28.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            @Composable fun toolBtn(label: String, onClick: () -> Unit) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onClick).padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, fontSize = 12.sp,
                        color = if (tool == label) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                }
            }
            toolBtn("Crop") { tool = "Crop" }
            toolBtn("Rotate") { update(params.copy(rotation = (params.rotation + 90) % 360)) }
            toolBtn("Flip") { update(params.copy(flipH = !params.flipH)) }
            toolBtn("Filter") { tool = "Filter" }
            toolBtn("Adjust") { tool = "Adjust" }
            toolBtn("Auto") {
                source?.let { update(autoEnhanceParams(it)) } }
            toolBtn("Text") { tool = "Text" }
            toolBtn("AI") { tool = "AI" }
            toolBtn(if (saving) "Saving" else "Save") { if (!saving) save(false) }
        }
        TextButton(onClick = { confirmReplace = true },
            modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Replace original instead", color = Color.White.copy(alpha = 0.8f))
        }
    }
    if (confirmReplace) {
        AlertDialog(onDismissRequest = { confirmReplace = false },
            title = { Text("Replace original?") },
            text = { Text("The original photo will be overwritten with the edited version. This cannot be undone.") },
            confirmButton = {
                Button(onClick = { confirmReplace = false; save(true) }) {
                    Text("Replace") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) { Text("Cancel") }
            })
    }
}
