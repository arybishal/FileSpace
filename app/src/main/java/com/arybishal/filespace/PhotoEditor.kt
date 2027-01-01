package com.arybishal.filespace

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.random.Random

/**
 * Professional in-app photo editor (redesigned v0.4.2).
 *
 * Dark-grey glass workspace (never pure black), photo large in the
 * centre with pinch zoom + double-tap zoom, hold-to-compare original,
 * one tool panel at a time above a front icon row (Crop / Filter /
 * Adjust / Text / BG / Auto / More). Adjust shows ONE slider at a
 * time with its value and per-parameter reset. Undo/redo commit on
 * slider release (not per drag tick). Save dialog: copy vs replace,
 * JPG/PNG/WebP, resize, quality.
 *
 * Background removal is a REAL offline plain-background flood-fill
 * remover (tolerance + feather, transparent PNG, replace with
 * white/black/colour/blur) and is labelled honestly as NOT AI: it
 * works on plain/solid backgrounds. No ML runtime/model ships in
 * this build — the researched AI routes are ML Kit Subject
 * Segmentation via Google Play Services (~5 MB one-time model
 * download, then offline) or U2Netp (4.57 MB, Apache-2.0) which
 * additionally needs an ONNX runtime that is not bundled. Until one
 * of those is approved/bundled, AI erase, AI upscale and perspective
 * correction stay honestly unavailable — nothing is faked.
 *
 * Bounded memory: preview downsampled, export capped at 6000 px on
 * the longest edge, background mask computed at <=1600 px and scaled.
 * EXIF orientation is baked upright on load (file and content URI).
 */
data class EditParams(
    val brightness: Float = 0f, val contrast: Float = 1f,
    val saturation: Float = 1f, val rotation: Int = 0,
    val flipH: Boolean = false, val cropRatio: Float? = null,
    val filter: Int = 0, val warmth: Float = 0f,
    val sharpness: Float = 0f, val blur: Float = 0f,
    val straighten: Float = 0f, val text: String = "",
    // v0.4.2 additions (all defaulted: old constructions keep working)
    val hue: Float = 0f,            // degrees, -180..180
    val tint: Float = 0f,           // -1 magenta .. 1 green
    val fade: Float = 0f,           // 0..1 lifted blacks + soft colour
    val vignette: Float = 0f,       // 0..1
    val grain: Float = 0f,          // 0..1
    val flipV: Boolean = false,
    val textSize: Float = 1f,       // multiplier 0.4..2.5
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val bgRemove: Boolean = false,
    val bgTolerance: Float = 0.18f, // 0..0.6 colour distance
    val bgFeather: Float = 0.06f,   // 0..0.3 soft-edge band
    val bgReplace: Int = BG_TRANSPARENT,
    val bgColor: Int = 0xFFFFFFFF.toInt(),
)

const val BG_TRANSPARENT = 0
const val BG_WHITE = 1
const val BG_BLACK = 2
const val BG_COLOR = 3
const val BG_BLUR = 4
val BG_REPLACE_NAMES = listOf("Transparent", "White", "Black", "Colour", "Blur")

// Existing indices 0..5 unchanged; new presets appended.
val FILTER_NAMES = listOf(
    "Original", "Vivid", "Warm", "Cool", "Mono", "Fade",
    "Sepia", "Noir", "Chrome", "Instant")
val CROP_NAMES = listOf<Pair<String, Float?>>(
    "Free" to null, "1:1" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f,
    "16:9" to 16f / 9f, "9:16" to 9f / 16f,
    "3:2" to 3f / 2f, "2:3" to 2f / 3f, "4:5" to 4f / 5f,
    "5:4" to 5f / 4f, "21:9" to 21f / 9f)

private fun hueMatrix(degrees: Float): ColorMatrix {
    val rad = Math.toRadians(degrees.toDouble())
    val c = cos(rad).toFloat(); val s = sin(rad).toFloat()
    // Standard hue-rotation matrix (luminance weights .213/.715/.072).
    return ColorMatrix(floatArrayOf(
        0.213f + c * 0.787f - s * 0.213f,
        0.715f - c * 0.715f - s * 0.715f,
        0.072f - c * 0.072f + s * 0.928f, 0f, 0f,
        0.213f - c * 0.213f + s * 0.143f,
        0.715f + c * 0.285f + s * 0.140f,
        0.072f - c * 0.072f - s * 0.283f, 0f, 0f,
        0.213f - c * 0.213f - s * 0.787f,
        0.715f - c * 0.715f + s * 0.715f,
        0.072f + c * 0.928f + s * 0.072f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f))
}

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
    // Rotate 90s / flip (exact, no resampling loss beyond the flip).
    if (p.rotation != 0 || p.flipH || p.flipV) {
        val m = Matrix().apply {
            postScale(if (p.flipH) -1f else 1f, if (p.flipV) -1f else 1f)
            postRotate(p.rotation.toFloat())
        }
        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }
    // Straighten: rotate, then crop the transparent corner triangles
    // away so exports never get black/empty corners.
    if (p.straighten != 0f) {
        val m = Matrix().apply { postRotate(p.straighten) }
        val rot = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        val t = abs(tan(Math.toRadians(p.straighten.toDouble()))).toFloat()
        val insetX = ceil(bmp.height / 2f * t).toInt()
            .coerceAtMost((rot.width * 0.45f).toInt())
        val insetY = ceil(bmp.width / 2f * t).toInt()
            .coerceAtMost((rot.height * 0.45f).toInt())
        val cw = rot.width - insetX * 2; val ch = rot.height - insetY * 2
        bmp = if (cw >= 8 && ch >= 8)
            Bitmap.createBitmap(rot, insetX, insetY, cw, ch) else rot
    }
    // Colour: brightness/contrast/saturation + preset + extras.
    // New params only join the matrix when non-default, so results
    // for pre-v0.4.2 parameter sets are unchanged.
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
        6 -> cm.postConcat(ColorMatrix(floatArrayOf( // Sepia
            0.393f,0.769f,0.189f,0f,0f, 0.349f,0.686f,0.168f,0f,0f,
            0.272f,0.534f,0.131f,0f,0f, 0f,0f,0f,1f,0f)))
        7 -> { // Noir: mono + hard contrast
            cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            cm.postConcat(ColorMatrix(floatArrayOf(
                1.35f,0f,0f,0f,-38f, 0f,1.35f,0f,0f,-38f,
                0f,0f,1.35f,0f,-38f, 0f,0f,0f,1f,0f)))
        }
        8 -> { // Chrome: punchy contrast + colour
            cm.postConcat(ColorMatrix().apply { setSaturation(1.25f) })
            cm.postConcat(ColorMatrix(floatArrayOf(
                1.18f,0f,0f,0f,-20f, 0f,1.18f,0f,0f,-20f,
                0f,0f,1.18f,0f,-20f, 0f,0f,0f,1f,0f)))
        }
        9 -> { // Instant: warm lifted print
            cm.postConcat(ColorMatrix().apply { setSaturation(0.85f) })
            cm.postConcat(ColorMatrix(floatArrayOf(
                1.02f,0f,0f,0f,22f, 0f,0.98f,0f,0f,14f,
                0f,0f,0.88f,0f,4f, 0f,0f,0f,1f,0f)))
        }
    }
    if (p.warmth != 0f) {
        val w = p.warmth * 30f
        cm.postConcat(ColorMatrix(floatArrayOf(
            1f,0f,0f,0f,w, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,-w, 0f,0f,0f,1f,0f)))
    }
    if (p.hue != 0f) cm.postConcat(hueMatrix(p.hue))
    if (p.tint != 0f) { // green <-> magenta
        val t = p.tint * 22f
        cm.postConcat(ColorMatrix(floatArrayOf(
            1f,0f,0f,0f,-t * 0.5f, 0f,1f,0f,0f,t,
            0f,0f,1f,0f,-t * 0.5f, 0f,0f,0f,1f,0f)))
    }
    if (p.fade > 0f) {
        cm.postConcat(ColorMatrix().apply {
            setSaturation(1f - 0.25f * p.fade) })
        val k = 1f - 0.32f * p.fade; val lift = 38f * p.fade
        cm.postConcat(ColorMatrix(floatArrayOf(
            k,0f,0f,0f,lift, 0f,k,0f,0f,lift, 0f,0f,k,0f,lift,
            0f,0f,0f,1f,0f)))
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
    if (p.sharpness > 0f && out.width.toLong() * out.height <= 9_000_000L) {
        out = sharpen(out, p.sharpness)
    }
    if (p.vignette > 0f) out = applyVignette(out, p.vignette)
    if (p.grain > 0f) out = applyGrain(out, p.grain)
    if (p.bgRemove) {
        out = removePlainBackground(out, p.bgTolerance, p.bgFeather,
            p.bgReplace, p.bgColor)
    }
    if (p.text.isNotBlank()) {
        out = ensureMutable(out)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.textColor
            textSize = out.width / 14f * p.textSize.coerceIn(0.4f, 2.5f)
            setShadowLayer(6f, 0f, 2f, 0x99000000.toInt())
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(p.text, out.width / 2f, out.height * 0.92f, paint)
    }
    return out
}

private fun ensureMutable(bmp: Bitmap): Bitmap =
    if (bmp.isMutable) bmp else bmp.copy(Bitmap.Config.ARGB_8888, true)

private fun applyVignette(src: Bitmap, amount: Float): Bitmap {
    val out = ensureMutable(src)
    val cx = out.width / 2f; val cy = out.height / 2f
    val radius = sqrt(cx * cx + cy * cy)
    val edgeAlpha = (amount.coerceIn(0f, 1f) * 200).toInt()
    val paint = Paint().apply {
        shader = RadialGradient(cx, cy, radius,
            intArrayOf(0x00000000, 0x00000000,
                (edgeAlpha shl 24)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    Canvas(out).drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), paint)
    return out
}

private fun applyGrain(src: Bitmap, amount: Float): Bitmap {
    val out = ensureMutable(src)
    // Deterministic tiled noise: preview and export match, no flicker
    // while dragging the slider.
    val tile = 256
    val noise = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888)
    val rnd = Random(42)
    val px = IntArray(tile * tile)
    for (i in px.indices) {
        val g = rnd.nextInt(256)
        px[i] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }
    noise.setPixels(px, 0, tile, 0, 0, tile, tile)
    val paint = Paint().apply {
        shader = BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        alpha = (amount.coerceIn(0f, 1f) * 64).toInt()
        xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
    }
    Canvas(out).drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), paint)
    return out
}

/**
 * Offline plain-background remover (NOT AI): flood-fills from the
 * image borders through pixels whose colour is within [tolerance]
 * of the median border colour; pixels in the [feather] band beyond
 * tolerance get partial alpha for a soft edge. Enclosed background-
 * coloured areas inside the subject are kept (it is a flood fill).
 * Works well on solid/plain backgrounds; busy backgrounds need the
 * future ML model route noted at the top of this file.
 */
fun removePlainBackground(
    src: Bitmap, tolerance: Float, feather: Float,
    replace: Int, bgColor: Int,
): Bitmap {
    // Mask at bounded resolution, scaled up for compositing.
    val maxEdge = 1600
    val scale = maxEdge.toFloat() / maxOf(src.width, src.height)
    val maskSrc = if (scale < 1f) Bitmap.createScaledBitmap(src,
        (src.width * scale).toInt().coerceAtLeast(1),
        (src.height * scale).toInt().coerceAtLeast(1), true) else src
    val w = maskSrc.width; val h = maskSrc.height; val n = w * h
    val px = IntArray(n); maskSrc.getPixels(px, 0, w, 0, 0, w, h)
    // Median border colour (robust if the subject touches an edge).
    val border = ArrayList<Int>(2 * (w + h))
    for (x in 0 until w) { border.add(px[x]); border.add(px[(h - 1) * w + x]) }
    for (y in 0 until h) { border.add(px[y * w]); border.add(px[y * w + w - 1]) }
    fun medianChannel(shift: Int): Int {
        val vals = IntArray(border.size) { (border[it] shr shift) and 0xFF }
        vals.sort(); return vals[vals.size / 2]
    }
    val br = medianChannel(16); val bg = medianChannel(8); val bb = medianChannel(0)
    fun dist(i: Int): Float {
        val dr = ((px[i] shr 16) and 0xFF) - br
        val dg = ((px[i] shr 8) and 0xFF) - bg
        val db = (px[i] and 0xFF) - bb
        return sqrt((dr * dr + dg * dg + db * db).toFloat() / (3f * 255f * 255f))
    }
    val tol = tolerance.coerceIn(0f, 0.9f)
    val fea = feather.coerceIn(0f, 0.5f)
    val limit = tol + fea
    val keepAlpha = IntArray(n) { 255 }
    val visited = BooleanArray(n)
    val stack = IntArray(n); var sp = 0
    fun seed(i: Int) {
        if (!visited[i] && dist(i) <= limit) { visited[i] = true; stack[sp++] = i }
    }
    for (x in 0 until w) { seed(x); seed((h - 1) * w + x) }
    for (y in 0 until h) { seed(y * w); seed(y * w + w - 1) }
    while (sp > 0) {
        val i = stack[--sp]
        val d = dist(i)
        keepAlpha[i] = when {
            d <= tol -> 0
            fea <= 0f -> 0
            else -> (((d - tol) / fea) * 255f).toInt().coerceIn(0, 255)
        }
        val x = i % w; val y = i / w
        if (x > 0) seed(i - 1)
        if (x < w - 1) seed(i + 1)
        if (y > 0) seed(i - w)
        if (y < h - 1) seed(i + w)
    }
    val maskPx = IntArray(n) { (keepAlpha[it] shl 24) or 0x00FFFFFF }
    var mask = Bitmap.createBitmap(maskPx, w, h, Bitmap.Config.ARGB_8888)
    if (mask.width != src.width || mask.height != src.height) {
        mask = Bitmap.createScaledBitmap(mask, src.width, src.height, true)
    }
    // Cut out the subject.
    val cutout = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    Canvas(cutout).apply {
        drawBitmap(src, 0f, 0f, null)
        drawBitmap(mask, 0f, 0f, Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
    }
    if (replace == BG_TRANSPARENT) return cutout
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    when (replace) {
        BG_WHITE -> canvas.drawColor(0xFFFFFFFF.toInt())
        BG_BLACK -> canvas.drawColor(0xFF000000.toInt())
        BG_COLOR -> canvas.drawColor(bgColor or 0xFF000000.toInt())
        BG_BLUR -> {
            val f = 0.04f
            val small = Bitmap.createScaledBitmap(src,
                (src.width * f).toInt().coerceAtLeast(1),
                (src.height * f).toInt().coerceAtLeast(1), true)
            val blurred = Bitmap.createScaledBitmap(small, src.width, src.height, true)
            canvas.drawBitmap(blurred, 0f, 0f, null)
            canvas.drawColor(0x40000000) // slight darken so subject pops
        }
        else -> canvas.drawColor(0xFFFFFFFF.toInt())
    }
    canvas.drawBitmap(cutout, 0f, 0f, null)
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
    val sd = sqrt((sumSq / n - mean * mean).coerceAtLeast(0.0))
    return EditParams(
        brightness = (0.5 - mean).toFloat().coerceIn(-0.25f, 0.25f),
        contrast = (0.22 / sd.coerceAtLeast(0.05)).toFloat().coerceIn(0.85f, 1.35f),
        saturation = 1.12f)
}

/** 64-bin luminance histogram of a (preview) bitmap. */
fun luminanceHistogram(src: Bitmap): IntArray {
    val small = if (maxOf(src.width, src.height) > 160)
        Bitmap.createScaledBitmap(src,
            (src.width * 160f / maxOf(src.width, src.height)).toInt().coerceAtLeast(1),
            (src.height * 160f / maxOf(src.width, src.height)).toInt().coerceAtLeast(1),
            true) else src
    val bins = IntArray(64)
    val px = IntArray(small.width * small.height)
    small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
    for (c in px) {
        if ((c ushr 24) < 16) continue // ignore transparent cut-out area
        val lum = (0.299f * ((c shr 16) and 0xFF) +
            0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)).toInt()
        bins[(lum / 4).coerceIn(0, 63)]++
    }
    return bins
}

private fun orientBitmap(bmp: Bitmap, orient: Int): Bitmap {
    val m = Matrix()
    when (orient) {
        ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
        else -> return bmp
    }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
}

private fun sampleFor(outW: Int, outH: Int, maxEdge: Int): Int {
    var sample = 1
    while (maxOf(outW, outH) / (sample * 2) >= maxEdge) sample *= 2
    return sample
}

private fun decodeUpright(path: String, maxEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
        inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, maxEdge)
    }) ?: return null
    val orient = runCatching {
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return orientBitmap(bmp, orient)
}

private fun decodeContentUpright(context: Context, item: FsItem, maxEdge: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    FileEngine.openInput(context, item)?.use {
        BitmapFactory.decodeStream(it, null, bounds) } ?: return null
    if (bounds.outWidth <= 0) return null
    val bmp = FileEngine.openInput(context, item)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
            inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, maxEdge)
        })
    } ?: return null
    val orient = runCatching {
        FileEngine.openInput(context, item)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return orientBitmap(bmp, orient)
}

private fun originalBounds(context: Context, item: FsItem, isFile: Boolean): Pair<Int, Int>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    if (isFile) BitmapFactory.decodeFile(item.id, bounds)
    else FileEngine.openInput(context, item)?.use {
        BitmapFactory.decodeStream(it, null, bounds) }
    return if (bounds.outWidth > 0) bounds.outWidth to bounds.outHeight else null
}

// ------------------------------------------------------------------
// Editor UI (v0.4.2): dark-grey glass, one tool at a time.
// ------------------------------------------------------------------

private val EditorAccent = Color(0xFF4FD1C5)
private val EditorOnAccent = Color(0xFF06231F)
private val EditorText = Color(0xFFF2F2F4)
private val EditorMuted = Color(0xFFB8B8C0)
private val EditorGlass = Color.White.copy(alpha = 0.07f)
private val EditorGlassBorder = Color.White.copy(alpha = 0.11f)

private enum class EditorTool(val label: String) {
    CROP("Crop"), FILTER("Filter"), ADJUST("Adjust"),
    TEXT("Text"), BG("BG"), MORE("More")
}

private enum class SaveFormat(val label: String, val ext: String, val mime: String) {
    JPG("JPG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp")
}

private data class AdjSpec(
    val key: String, val label: String,
    val range: ClosedFloatingPointRange<Float>, val default: Float,
    val get: (EditParams) -> Float,
    val set: (EditParams, Float) -> EditParams,
    val format: (Float) -> String,
)

private val TEXT_COLORS = listOf(
    "White" to 0xFFFFFFFF.toInt(), "Black" to 0xFF000000.toInt(),
    "Yellow" to 0xFFFACC15.toInt(), "Red" to 0xFFEF4444.toInt(),
    "Teal" to 0xFF2DD4BF.toInt(), "Blue" to 0xFF38BDF8.toInt(),
    "Pink" to 0xFFF472B6.toInt(), "Orange" to 0xFFFB923C.toInt())
private val EMOJIS = listOf("😀", "❤️", "⭐", "🔥", "👍", "🎉", "🌸", "✨", "😎", "🙏")

@Composable
private fun EditorChip(selected: Boolean, label: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) EditorAccent else EditorGlass)
            .border(1.dp, if (selected) EditorAccent else EditorGlassBorder,
                RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(label, maxLines = 1, softWrap = false, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) EditorOnAccent else EditorText)
    }
}

@Composable
private fun ActionPill(
    icon: ImageVector, label: String, selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) EditorAccent.copy(alpha = 0.22f) else EditorGlass)
            .border(1.dp, if (selected) EditorAccent else EditorGlassBorder,
                RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp),
            tint = if (selected) EditorAccent else EditorText)
        Text(label, maxLines = 1, softWrap = false, fontSize = 13.sp,
            color = EditorText)
    }
}

/** One compact slider with value + per-parameter reset. History is
 *  committed by the caller on release, not on every drag tick. */
@Composable
private fun EditorSliderRow(
    label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>,
    resetEnabled: Boolean, onReset: () -> Unit,
    onChange: (Float) -> Unit, onFinished: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = EditorText, fontSize = 13.sp, maxLines = 1,
            softWrap = false, modifier = Modifier.width(86.dp))
        Slider(value = value, onValueChange = onChange,
            onValueChangeFinished = onFinished, valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = EditorAccent, activeTrackColor = EditorAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
            modifier = Modifier.weight(1f))
        Text(valueText, color = EditorMuted, fontSize = 12.sp, maxLines = 1,
            softWrap = false, modifier = Modifier.width(48.dp))
        IconButton(onClick = onReset, enabled = resetEnabled,
            modifier = Modifier.size(36.dp)) {
            Icon(FsIcons.Reset, contentDescription = "Reset $label",
                modifier = Modifier.size(18.dp),
                tint = if (resetEnabled) EditorText
                       else EditorText.copy(alpha = 0.3f))
        }
    }
}

@Composable
private fun SwatchRow(colors: List<Pair<String, Int>>, selected: Int,
                      onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.forEach { (name, argb) ->
            Box(Modifier.size(30.dp).clip(CircleShape)
                    .background(Color(argb))
                    .border(if (selected == argb) 2.dp else 1.dp,
                        if (selected == argb) EditorAccent else EditorGlassBorder,
                        CircleShape)
                    .clickable { onPick(argb) },
                contentAlignment = Alignment.Center) {
                if (selected == argb) Icon(FsIcons.Check,
                    contentDescription = name, modifier = Modifier.size(16.dp),
                    tint = if (argb == 0xFFFFFFFF.toInt() ||
                               argb == 0xFFFACC15.toInt())
                        Color.Black else Color.White)
            }
        }
    }
}

@Composable
private fun HistogramView(bins: IntArray, modifier: Modifier = Modifier) {
    val maxBin = (bins.maxOrNull() ?: 1).coerceAtLeast(1)
    Canvas(modifier.clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.05f))) {
        val barW = size.width / bins.size
        bins.forEachIndexed { i, count ->
            if (count == 0) return@forEachIndexed
            // sqrt scale so shadow/highlight detail stays visible
            val h = (sqrt(count.toFloat() / maxBin) * size.height)
                .coerceAtLeast(1.5f)
            drawRect(color = EditorAccent.copy(alpha = 0.85f),
                topLeft = Offset(i * barW, size.height - h),
                size = androidx.compose.ui.geometry.Size(
                    (barW - 1f).coerceAtLeast(1f), h))
        }
    }
}

private fun resized(bmp: Bitmap, maxEdge: Int): Bitmap {
    if (maxEdge <= 0 || maxOf(bmp.width, bmp.height) <= maxEdge) return bmp
    val s = maxEdge.toFloat() / maxOf(bmp.width, bmp.height)
    return Bitmap.createScaledBitmap(bmp,
        (bmp.width * s).toInt().coerceAtLeast(1),
        (bmp.height * s).toInt().coerceAtLeast(1), true)
}

@Suppress("DEPRECATION")
private fun compressTo(out: OutputStream, bmp: Bitmap,
                       format: SaveFormat, quality: Int): Boolean {
    val toWrite = if (format == SaveFormat.JPG && bmp.hasAlpha()) {
        // JPEG has no transparency: flatten on white, never black.
        val flat = Bitmap.createBitmap(bmp.width, bmp.height,
            Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(0xFFFFFFFF.toInt()); drawBitmap(bmp, 0f, 0f, null) }
        flat
    } else bmp
    val cf = when (format) {
        SaveFormat.JPG -> Bitmap.CompressFormat.JPEG
        SaveFormat.PNG -> Bitmap.CompressFormat.PNG
        SaveFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30)
            Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    }
    return toWrite.compress(cf, quality.coerceIn(10, 100), out)
}

@Composable
fun PhotoEditor(item: FsItem, onClose: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(item.id) { mutableStateOf(false) }
    var origSize by remember(item.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var params by remember(item.id) { mutableStateOf(EditParams()) }
    var undo by remember(item.id) { mutableStateOf<List<EditParams>>(emptyList()) }
    var redo by remember(item.id) { mutableStateOf<List<EditParams>>(emptyList()) }
    var pendingSnapshot by remember(item.id) { mutableStateOf<EditParams?>(null) }
    var tool by remember { mutableStateOf(EditorTool.ADJUST) }
    var adjustKey by remember { mutableStateOf("brightness") }
    var bgKey by remember { mutableStateOf("tolerance") }
    var comparing by remember { mutableStateOf(false) }
    var zoomScale by remember(item.id) { mutableFloatStateOf(1f) }
    var zoomOffset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var saving by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val isFile = !item.id.startsWith("content://")
    val origFormat = when (item.extension) {
        "png" -> SaveFormat.PNG; "webp" -> SaveFormat.WEBP; else -> SaveFormat.JPG
    }
    var saveReplace by remember(item.id) { mutableStateOf(false) }
    var saveFormat by remember(item.id) { mutableStateOf(origFormat) }
    var saveMaxEdge by remember { mutableIntStateOf(0) }
    var saveQuality by remember { mutableFloatStateOf(92f) }

    LaunchedEffect(item.id) {
        val loaded = withContext(Dispatchers.IO) {
            origSize = runCatching { originalBounds(context, item, isFile) }
                .getOrNull()
            if (isFile) decodeUpright(item.id, 1024)
            else decodeContentUpright(context, item, 1024)
        }
        source = loaded; loadFailed = loaded == null
    }

    // --- History: discrete actions push immediately; sliders/text
    // capture a snapshot on first change and commit on release. ---
    fun commitPending() {
        pendingSnapshot?.let { snap ->
            if (snap != params) {
                undo = (undo + snap).takeLast(50); redo = emptyList()
            }
        }
        pendingSnapshot = null
    }
    fun beginPending() { if (pendingSnapshot == null) pendingSnapshot = params }
    fun update(p: EditParams) {
        commitPending()
        if (p == params) return
        undo = (undo + params).takeLast(50); redo = emptyList(); params = p
    }
    fun doUndo() {
        commitPending()
        undo.lastOrNull()?.let {
            redo = redo + params; params = it; undo = undo.dropLast(1)
        }
    }
    fun doRedo() {
        commitPending()
        redo.lastOrNull()?.let {
            undo = undo + params; params = it; redo = redo.dropLast(1)
        }
    }
    fun switchTool(t: EditorTool) { commitPending(); tool = t }

    val transparentOut = params.bgRemove && params.bgReplace == BG_TRANSPARENT
    val effectiveFormat = when {
        saveReplace -> origFormat
        transparentOut && saveFormat == SaveFormat.JPG -> SaveFormat.PNG
        else -> saveFormat
    }
    val baseName = File(item.name).nameWithoutExtension.ifBlank { "Photo" }
    val copyName = "$baseName-Edited.${effectiveFormat.ext}"

    fun save() {
        commitPending()
        saving = true
        val replace = saveReplace; val format = effectiveFormat
        val maxEdge = saveMaxEdge; val quality = saveQuality.toInt()
        val editParams = params
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) {
                runCatching {
                    val full = (if (isFile) decodeUpright(item.id, 6000)
                        else decodeContentUpright(context, item, 6000))
                        ?: error("could not decode this photo")
                    val edited = resized(applyEdit(full, editParams), maxEdge)
                    when {
                        isFile && replace -> {
                            val orig = File(item.id)
                            val tmp = File(orig.parentFile,
                                ".${orig.name}.edit-tmp")
                            FileOutputStream(tmp).use {
                                check(compressTo(it, edited, format, quality)) {
                                    "encode failed" } }
                            if (!tmp.renameTo(orig)) {
                                tmp.copyTo(orig, overwrite = true); tmp.delete()
                            }
                            "Replaced ${orig.name}"
                        }
                        isFile -> {
                            val dir = File(item.id).parentFile
                            var target = File(dir, copyName); var n = 2
                            while (target.exists()) {
                                target = File(dir,
                                    "$baseName-Edited-$n.${format.ext}"); n++
                            }
                            FileOutputStream(target).use {
                                check(compressTo(it, edited, format, quality)) {
                                    "encode failed" } }
                            "Saved copy ${target.name}"
                        }
                        replace -> {
                            val tmp = File(context.cacheDir, "edit-replace.tmp")
                            FileOutputStream(tmp).use {
                                check(compressTo(it, edited, format, quality)) {
                                    "encode failed" } }
                            val out = context.contentResolver
                                .openOutputStream(Uri.parse(item.id), "wt")
                                ?: error("this photo is read-only here")
                            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                            tmp.delete()
                            "Replaced ${item.name}"
                        }
                        else -> {
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, copyName)
                                put(MediaStore.Images.Media.MIME_TYPE, format.mime)
                                if (Build.VERSION.SDK_INT >= 29) {
                                    put(MediaStore.Images.Media.RELATIVE_PATH,
                                        "Pictures/FileSpace")
                                    put(MediaStore.Images.Media.IS_PENDING, 1)
                                }
                            }
                            val uri = context.contentResolver.insert(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                ?: error("could not create the copy")
                            try {
                                val out = context.contentResolver
                                    .openOutputStream(uri, "wt")
                                    ?: error("could not write the copy")
                                out.use {
                                    check(compressTo(it, edited, format, quality)) {
                                        "encode failed" } }
                                if (Build.VERSION.SDK_INT >= 29) {
                                    values.clear()
                                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                                    context.contentResolver.update(uri, values,
                                        null, null)
                                }
                            } catch (e: Exception) {
                                runCatching {
                                    context.contentResolver.delete(uri, null, null) }
                                throw e
                            }
                            "Saved copy $copyName to Pictures/FileSpace"
                        }
                    }
                }.fold({ true to it }, { false to "Save failed: ${it.message}" })
            }
            saving = false; onSaved(msg)
            if (ok) onClose() // stay in the editor on failure
        }
    }

    val adjustSpecs = listOf(
        AdjSpec("brightness", "Brightness", -0.5f..0.5f, 0f,
            { it.brightness }, { p, v -> p.copy(brightness = v) },
            { "${if (it > 0) "+" else ""}${(it * 100).toInt()}" }),
        AdjSpec("contrast", "Contrast", 0.5f..1.5f, 1f,
            { it.contrast }, { p, v -> p.copy(contrast = v) },
            { "${(it * 100).toInt()}%" }),
        AdjSpec("saturation", "Saturation", 0f..2f, 1f,
            { it.saturation }, { p, v -> p.copy(saturation = v) },
            { "${(it * 100).toInt()}%" }),
        AdjSpec("warmth", "Warmth", -1f..1f, 0f,
            { it.warmth }, { p, v -> p.copy(warmth = v) },
            { "${if (it > 0) "+" else ""}${(it * 100).toInt()}" }),
        AdjSpec("tint", "Tint", -1f..1f, 0f,
            { it.tint }, { p, v -> p.copy(tint = v) },
            { "${if (it > 0) "+" else ""}${(it * 100).toInt()}" }),
        AdjSpec("hue", "Hue", -180f..180f, 0f,
            { it.hue }, { p, v -> p.copy(hue = v) }, { "${it.toInt()}°" }),
        AdjSpec("fade", "Fade", 0f..1f, 0f,
            { it.fade }, { p, v -> p.copy(fade = v) },
            { "${(it * 100).toInt()}%" }),
        AdjSpec("vignette", "Vignette", 0f..1f, 0f,
            { it.vignette }, { p, v -> p.copy(vignette = v) },
            { "${(it * 100).toInt()}%" }),
        AdjSpec("grain", "Grain", 0f..1f, 0f,
            { it.grain }, { p, v -> p.copy(grain = v) },
            { "${(it * 100).toInt()}%" }),
        AdjSpec("sharpness", "Sharpness", 0f..1.5f, 0f,
            { it.sharpness }, { p, v -> p.copy(sharpness = v) },
            { "${(it * 100).toInt()}%" }),
        AdjSpec("blur", "Blur", 0f..1f, 0f,
            { it.blur }, { p, v -> p.copy(blur = v) },
            { "${(it * 100).toInt()}%" }),
    )
    val selectedAdj = adjustSpecs.first { it.key == adjustKey }
    val preview = remember(source, params) {
        source?.let { applyEdit(it, params) } }
    val histogram = remember(preview) {
        preview?.let { luminanceHistogram(it) } }
    // Real filter preview thumbnails (current adjustments, each preset).
    val filterThumbs = remember(source,
        params.copy(filter = 0, text = "", bgRemove = false)) {
        source?.let { src ->
            val tw = 96
            val th = (96f * src.height / src.width).toInt().coerceIn(48, 160)
            val thumb = Bitmap.createScaledBitmap(src, tw, th, true)
            FILTER_NAMES.indices.map { i ->
                applyEdit(thumb, params.copy(filter = i, text = "",
                    bgRemove = false))
            }
        }
    }

    Column(Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(
                Color(0xFF2E2E33), Color(0xFF1B1B1F), Color(0xFF242428))))
            .statusBarsPadding()) {
        // ---- Top bar: close / title / undo / redo / reset / Save ----
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (params != EditParams()) confirmDiscard = true else onClose()
            }, modifier = Modifier.size(48.dp)) {
                Icon(FsIcons.Close, contentDescription = "Close editor",
                    tint = EditorText)
            }
            Column(Modifier.weight(1f)) {
                Text("Edit photo", color = EditorText, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(buildString {
                        append(item.name)
                        origSize?.let { append("  ·  ${it.first} × ${it.second}") }
                    }, color = EditorMuted, fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { doUndo() }, modifier = Modifier.size(48.dp), enabled = undo.isNotEmpty() ||
                    pendingSnapshot != null) {
                Icon(FsIcons.Undo, contentDescription = "Undo",
                    tint = if (undo.isNotEmpty() || pendingSnapshot != null)
                        EditorText else EditorText.copy(alpha = 0.3f))
            }
            IconButton(onClick = { doRedo() }, modifier = Modifier.size(48.dp), enabled = redo.isNotEmpty()) {
                Icon(FsIcons.Redo, contentDescription = "Redo",
                    tint = if (redo.isNotEmpty()) EditorText
                           else EditorText.copy(alpha = 0.3f))
            }
            IconButton(onClick = { update(EditParams()) },
                modifier = Modifier.size(48.dp),
                enabled = params != EditParams()) {
                Icon(FsIcons.Reset, contentDescription = "Reset all edits",
                    tint = if (params != EditParams()) EditorText
                           else EditorText.copy(alpha = 0.3f))
            }
            Button(onClick = { commitPending(); showSave = true },
                enabled = !saving && source != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EditorAccent, contentColor = EditorOnAccent,
                    disabledContainerColor = EditorAccent.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                if (saving) {
                    CircularProgressIndicator(Modifier.size(16.dp),
                        color = EditorOnAccent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp)); Text("Saving")
                } else {
                    Icon(FsIcons.Save, contentDescription = null,
                        modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Save",
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // ---- Photo: large, centred, pinch zoom, hold-to-compare ----
        Box(Modifier.weight(1f).fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp)).clipToBounds(),
            contentAlignment = Alignment.Center) {
            if (transparentOut && !comparing) {
                // Checkerboard so real transparency is visible.
                Canvas(Modifier.matchParentSize()) {
                    val cell = 28f
                    var row = 0; var y = 0f
                    while (y < size.height) {
                        var col = 0; var x = 0f
                        while (x < size.width) {
                            drawRect(
                                color = if ((row + col) % 2 == 0)
                                    Color.White.copy(alpha = 0.14f)
                                else Color.White.copy(alpha = 0.05f),
                                topLeft = Offset(x, y),
                                size = androidx.compose.ui.geometry.Size(cell, cell))
                            x += cell; col++
                        }
                        y += cell; row++
                    }
                }
            }
            val display = if (comparing) source else preview
            when {
                display != null -> {
                    val transformState = rememberTransformableState {
                            zoomChange, panChange, _ ->
                        zoomScale = (zoomScale * zoomChange).coerceIn(1f, 5f)
                        zoomOffset = if (zoomScale <= 1.01f) Offset.Zero
                            else Offset(
                                (zoomOffset.x + panChange.x)
                                    .coerceIn(-800f, 800f),
                                (zoomOffset.y + panChange.y)
                                    .coerceIn(-800f, 800f))
                    }
                    Image(display.asImageBitmap(), contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale; scaleY = zoomScale
                                translationX = zoomOffset.x
                                translationY = zoomOffset.y
                            }
                            .pointerInput(item.id) {
                                detectTapGestures(onDoubleTap = {
                                    if (zoomScale > 1.01f) {
                                        zoomScale = 1f; zoomOffset = Offset.Zero
                                    } else zoomScale = 2.5f
                                })
                            }
                            .transformable(transformState))
                }
                loadFailed -> Column(horizontalAlignment =
                        Alignment.CenterHorizontally) {
                    Icon(FsIcons.Warning, contentDescription = null,
                        tint = EditorMuted, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Could not open this photo for editing.",
                        color = EditorMuted, fontSize = 13.sp)
                }
                else -> CircularProgressIndicator(color = EditorAccent)
            }
            if (comparing) {
                Box(Modifier.align(Alignment.TopStart).padding(10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text("ORIGINAL", color = Color.White, fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        softWrap = false)
                }
            }
            if (source != null) {
                Row(Modifier.align(Alignment.BottomStart).padding(10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .border(1.dp, EditorGlassBorder, RoundedCornerShape(18.dp))
                        .pointerInput(item.id) {
                            detectTapGestures(onPress = {
                                comparing = true
                                tryAwaitRelease()
                                comparing = false
                            })
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(FsIcons.Compare, contentDescription = null,
                        modifier = Modifier.size(17.dp), tint = Color.White)
                    Text("Hold to compare", color = Color.White,
                        fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                if (zoomScale > 1.01f) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.5f))
                            .clickable {
                                zoomScale = 1f; zoomOffset = Offset.Zero }
                            .padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("${(zoomScale * 100).toInt()}% · Reset zoom",
                            color = Color.White, fontSize = 12.sp,
                            maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // ---- One tool panel at a time (stable height, glass) ----
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(EditorGlass)
                .border(1.dp, EditorGlassBorder, RoundedCornerShape(24.dp))
                .height(214.dp).padding(12.dp)) {
            val editorAnimate = rememberAnimationsEnabled()
            AnimatedContent(targetState = tool, label = "editorTool",
                transitionSpec = {
                    if (editorAnimate)
                        (fadeIn(MotionTokens.enter()) +
                            slideInVertically(MotionTokens.enter()) { it / 4 })
                            .togetherWith(fadeOut(MotionTokens.exit()))
                    else fadeIn(tween(0)).togetherWith(fadeOut(tween(0)))
                }) { currentTool ->
                when (currentTool) {
                    EditorTool.CROP -> Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CROP_NAMES.forEach { (name, ratio) ->
                                EditorChip(params.cropRatio == ratio, name) {
                                    update(params.copy(cropRatio = ratio)) }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPill(FsIcons.RotateLeft, "Rotate left") {
                                update(params.copy(
                                    rotation = (params.rotation + 270) % 360)) }
                            ActionPill(FsIcons.RotateRight, "Rotate right") {
                                update(params.copy(
                                    rotation = (params.rotation + 90) % 360)) }
                            ActionPill(FsIcons.Flip, "Flip H", params.flipH) {
                                update(params.copy(flipH = !params.flipH)) }
                            ActionPill(FsIcons.Flip, "Flip V", params.flipV) {
                                update(params.copy(flipV = !params.flipV)) }
                        }
                        EditorSliderRow("Straighten",
                            "${params.straighten.toInt()}°",
                            params.straighten, -15f..15f,
                            resetEnabled = params.straighten != 0f,
                            onReset = { update(params.copy(straighten = 0f)) },
                            onChange = { beginPending()
                                params = params.copy(straighten = it) },
                            onFinished = { commitPending() })
                        Text("Crop is centred. Perspective correction is " +
                            "not available in this build (see More).",
                            color = EditorMuted, fontSize = 11.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    EditorTool.FILTER -> Row(
                        Modifier.horizontalScroll(rememberScrollState())
                            .fillMaxHeight(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        FILTER_NAMES.forEachIndexed { i, name ->
                            Column(horizontalAlignment =
                                    Alignment.CenterHorizontally,
                                modifier = Modifier.clickable {
                                    update(params.copy(filter = i)) }) {
                                val thumb = filterThumbs?.getOrNull(i)
                                Box(Modifier.size(76.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(EditorGlass)
                                        .border(
                                            if (params.filter == i) 2.dp else 1.dp,
                                            if (params.filter == i) EditorAccent
                                            else EditorGlassBorder,
                                            RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center) {
                                    if (thumb != null) Image(
                                        thumb.asImageBitmap(),
                                        contentDescription = "$name filter preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize())
                                    else Icon(FsIcons.PhotoFilter,
                                        contentDescription = null,
                                        tint = EditorMuted)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(name, fontSize = 12.sp, maxLines = 1,
                                    softWrap = false,
                                    fontWeight = if (params.filter == i)
                                        FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (params.filter == i) EditorAccent
                                            else EditorText)
                            }
                        }
                    }
                    EditorTool.ADJUST -> Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            adjustSpecs.forEach { spec ->
                                val changed = spec.get(params) != spec.default
                                EditorChip(adjustKey == spec.key,
                                    if (changed) "${spec.label} •" else spec.label) {
                                    commitPending(); adjustKey = spec.key }
                            }
                        }
                        EditorSliderRow(selectedAdj.label,
                            selectedAdj.format(selectedAdj.get(params)),
                            selectedAdj.get(params), selectedAdj.range,
                            resetEnabled =
                                selectedAdj.get(params) != selectedAdj.default,
                            onReset = { update(selectedAdj.set(
                                params, selectedAdj.default)) },
                            onChange = { beginPending()
                                params = selectedAdj.set(params, it) },
                            onFinished = { commitPending() })
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (histogram != null) HistogramView(histogram,
                                Modifier.width(150.dp).height(46.dp))
                            Column {
                                Text("Histogram", color = EditorText,
                                    fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                val total = histogram?.sum()?.coerceAtLeast(1) ?: 1
                                val shadows = (histogram?.get(0) ?: 0) * 100 / total
                                val highlights =
                                    (histogram?.get(63) ?: 0) * 100 / total
                                Text("Clipped shadows $shadows% · " +
                                    "highlights $highlights%",
                                    color = EditorMuted, fontSize = 11.sp)
                                Text("Pinch to zoom · double-tap to reset",
                                    color = EditorMuted, fontSize = 11.sp)
                            }
                        }
                    }
                    EditorTool.TEXT -> Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = params.text,
                            onValueChange = { beginPending()
                                params = params.copy(text = it.take(80)) },
                            placeholder = { Text("Type text or add an emoji",
                                color = EditorMuted) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = EditorText,
                                unfocusedTextColor = EditorText,
                                focusedBorderColor = EditorAccent,
                                unfocusedBorderColor = EditorGlassBorder,
                                cursorColor = EditorAccent),
                            modifier = Modifier.fillMaxWidth())
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EMOJIS.forEach { emoji ->
                                Box(Modifier.clip(RoundedCornerShape(14.dp))
                                        .background(EditorGlass)
                                        .clickable { beginPending()
                                            params = params.copy(
                                                text = (params.text + emoji)
                                                    .take(80)) }
                                        .padding(horizontal = 10.dp,
                                            vertical = 6.dp)) {
                                    Text(emoji, fontSize = 18.sp)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SwatchRow(TEXT_COLORS, params.textColor) { argb ->
                                update(params.copy(textColor = argb)) }
                        }
                        EditorSliderRow("Text size",
                            "${(params.textSize * 100).toInt()}%",
                            params.textSize, 0.4f..2.5f,
                            resetEnabled = params.textSize != 1f,
                            onReset = { update(params.copy(textSize = 1f)) },
                            onChange = { beginPending()
                                params = params.copy(textSize = it) },
                            onFinished = { commitPending() })
                    }
                    EditorTool.BG -> Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Remove plain background",
                                    color = EditorText, fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("Offline flood-fill, not AI — best on " +
                                    "solid/plain backgrounds.",
                                    color = EditorMuted, fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                            Switch(checked = params.bgRemove,
                                onCheckedChange = {
                                    update(params.copy(bgRemove = it)) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = EditorOnAccent,
                                    checkedTrackColor = EditorAccent))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            EditorChip(bgKey == "tolerance", "Tolerance") {
                                commitPending(); bgKey = "tolerance" }
                            EditorChip(bgKey == "feather", "Feather") {
                                commitPending(); bgKey = "feather" }
                            Text(if (bgKey == "tolerance")
                                    "How much colour counts as background"
                                else "Softness of the cut-out edge",
                                color = EditorMuted, fontSize = 11.sp,
                                maxLines = 2)
                        }
                        if (bgKey == "tolerance") EditorSliderRow("Tolerance",
                            "${(params.bgTolerance * 100).toInt()}%",
                            params.bgTolerance, 0f..0.6f,
                            resetEnabled = params.bgTolerance != 0.18f,
                            onReset = { update(params.copy(bgTolerance = 0.18f)) },
                            onChange = { beginPending()
                                params = params.copy(bgRemove = true,
                                    bgTolerance = it) },
                            onFinished = { commitPending() })
                        else EditorSliderRow("Feather",
                            "${(params.bgFeather * 100).toInt()}%",
                            params.bgFeather, 0f..0.3f,
                            resetEnabled = params.bgFeather != 0.06f,
                            onReset = { update(params.copy(bgFeather = 0.06f)) },
                            onChange = { beginPending()
                                params = params.copy(bgRemove = true,
                                    bgFeather = it) },
                            onFinished = { commitPending() })
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            BG_REPLACE_NAMES.forEachIndexed { i, name ->
                                EditorChip(params.bgReplace == i, name) {
                                    update(params.copy(bgRemove = true,
                                        bgReplace = i)) }
                            }
                            if (params.bgReplace == BG_COLOR)
                                SwatchRow(TEXT_COLORS, params.bgColor) { argb ->
                                    update(params.copy(bgColor = argb)) }
                        }
                        Text(if (transparentOut)
                                "Transparent result saves as PNG/WebP " +
                                    "(checkerboard = transparent)."
                            else "AI background removal needs a model " +
                                "download — see More. This tool is offline.",
                            color = EditorMuted, fontSize = 11.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    EditorTool.MORE -> Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionPill(FsIcons.AutoFix,
                            "Auto enhance (offline histogram)") {
                            source?.let { src ->
                                val a = autoEnhanceParams(src)
                                update(params.copy(
                                    brightness = a.brightness,
                                    contrast = a.contrast,
                                    saturation = a.saturation))
                            }
                        }
                        @Composable fun unavailable(title: String, desc: String) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(FsIcons.Info, contentDescription = null,
                                    tint = EditorMuted,
                                    modifier = Modifier.size(18.dp)
                                        .padding(top = 2.dp))
                                Column {
                                    Text(title, color = EditorText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium)
                                    Text(desc, color = EditorMuted,
                                        fontSize = 11.sp)
                                }
                            }
                        }
                        unavailable("Perspective correction — unavailable",
                            "Not in this build yet; straighten + crop in " +
                                "the Crop tool cover tilted photos.")
                        unavailable("AI object erase — unavailable",
                            "Needs an inpainting model that is not bundled. " +
                                "Nothing here is faked.")
                        unavailable("AI upscale — unavailable",
                            "Needs a super-resolution model that is not " +
                                "bundled. Resize on save only downscales.")
                        unavailable("AI background removal — model route",
                            "Researched options: ML Kit Subject " +
                                "Segmentation via Play Services (~5 MB " +
                                "one-time download, then offline) or " +
                                "U2Netp (4.57 MB, Apache-2.0) + an ONNX " +
                                "runtime that is not bundled. Until then " +
                                "the BG tool's offline plain-background " +
                                "remover is the real, honest option.")
                    }
                }
            }
        }

        // ---- Front tool icon row ----
        Row(Modifier.fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .navigationBarsPadding()
                .clip(RoundedCornerShape(26.dp))
                .background(EditorGlass)
                .border(1.dp, EditorGlassBorder, RoundedCornerShape(26.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            @Composable fun RowScope.toolBtn(
                icon: ImageVector, label: String, selected: Boolean,
                onClick: () -> Unit,
            ) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                        .background(if (selected)
                            EditorAccent.copy(alpha = 0.20f) else Color.Transparent)
                        .clickable(onClick = onClick)
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, contentDescription = label,
                        modifier = Modifier.size(23.dp),
                        tint = if (selected) EditorAccent else EditorText)
                    Spacer(Modifier.height(3.dp))
                    Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false,
                        fontWeight = if (selected) FontWeight.SemiBold
                                     else FontWeight.Normal,
                        color = if (selected) EditorAccent else EditorMuted)
                }
            }
            toolBtn(FsIcons.Crop, "Crop", tool == EditorTool.CROP) {
                switchTool(EditorTool.CROP) }
            toolBtn(FsIcons.PhotoFilter, "Filter", tool == EditorTool.FILTER) {
                switchTool(EditorTool.FILTER) }
            toolBtn(FsIcons.Tune, "Adjust", tool == EditorTool.ADJUST) {
                switchTool(EditorTool.ADJUST) }
            toolBtn(FsIcons.TextFields, "Text", tool == EditorTool.TEXT) {
                switchTool(EditorTool.TEXT) }
            toolBtn(FsIcons.Scissors, "BG", tool == EditorTool.BG) {
                switchTool(EditorTool.BG) }
            toolBtn(FsIcons.AutoFix, "Auto", false) {
                source?.let { src ->
                    val a = autoEnhanceParams(src)
                    update(params.copy(brightness = a.brightness,
                        contrast = a.contrast, saturation = a.saturation))
                }
            }
            toolBtn(FsIcons.MoreH, "More", tool == EditorTool.MORE) {
                switchTool(EditorTool.MORE) }
        }
    }

    if (confirmDiscard) {
        AlertDialog(onDismissRequest = { confirmDiscard = false },
            containerColor = Color(0xFF26262B), shape = RoundedCornerShape(24.dp),
            title = { Text("Discard edits?", color = EditorText) },
            text = { Text("Your edits have not been saved yet.",
                color = EditorMuted) },
            confirmButton = {
                Button(onClick = { confirmDiscard = false; onClose() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White)) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text("Keep editing", color = EditorAccent) }
            })
    }

    if (showSave) {
        AlertDialog(onDismissRequest = { showSave = false },
            containerColor = Color(0xFF26262B), shape = RoundedCornerShape(24.dp),
            title = { Text("Save photo", color = EditorText) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditorChip(!saveReplace, "Save a copy") {
                            saveReplace = false }
                        EditorChip(saveReplace, "Replace original") {
                            saveReplace = true }
                    }
                    Text(if (saveReplace)
                            "⚠ The original photo will be overwritten. " +
                                "This cannot be undone."
                        else "Original stays untouched. Copy goes next " +
                            "to the photo" +
                            if (isFile) "." else " in Pictures/FileSpace.",
                        color = if (saveReplace) Color(0xFFFBBF24)
                                else EditorMuted, fontSize = 12.sp)
                    Text("Format", color = EditorText, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SaveFormat.values().forEach { f ->
                            EditorChip(effectiveFormat == f, f.label) {
                                if (!saveReplace) saveFormat = f }
                        }
                    }
                    if (saveReplace) Text(
                        "Replace keeps the original ${origFormat.label} format" +
                            if (transparentOut && origFormat == SaveFormat.JPG)
                                " — transparency will be flattened on white. " +
                                    "Save a PNG copy to keep transparency."
                            else ".",
                        color = EditorMuted, fontSize = 11.sp)
                    else if (transparentOut && saveFormat == SaveFormat.JPG)
                        Text("Transparent background: JPG can't store " +
                            "transparency, so this will save as PNG.",
                            color = EditorMuted, fontSize = 11.sp)
                    Text("Resize (longest edge)", color = EditorText,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Original" to 0, "2048" to 2048,
                            "1920" to 1920, "1280" to 1280,
                            "1080" to 1080, "800" to 800).forEach { (label, edge) ->
                            EditorChip(saveMaxEdge == edge, label) {
                                saveMaxEdge = edge }
                        }
                    }
                    if (effectiveFormat != SaveFormat.PNG) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Quality", color = EditorText, fontSize = 13.sp,
                                modifier = Modifier.width(64.dp))
                            Slider(value = saveQuality,
                                onValueChange = { saveQuality = it },
                                valueRange = 50f..100f,
                                colors = SliderDefaults.colors(
                                    thumbColor = EditorAccent,
                                    activeTrackColor = EditorAccent,
                                    inactiveTrackColor =
                                        Color.White.copy(alpha = 0.25f)),
                                modifier = Modifier.weight(1f))
                            Text("${saveQuality.toInt()}%",
                                color = EditorMuted, fontSize = 12.sp,
                                modifier = Modifier.width(40.dp))
                        }
                    }
                    Text(if (saveReplace) "File: ${item.name}"
                         else "File: $copyName",
                        color = EditorMuted, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            },
            confirmButton = {
                Button(onClick = { showSave = false; save() },
                    enabled = !saving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (saveReplace)
                            Color(0xFFF59E0B) else EditorAccent,
                        contentColor = EditorOnAccent)) {
                    Text(if (saveReplace) "Replace original" else "Save copy",
                        fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSave = false }) {
                    Text("Cancel", color = EditorAccent) }
            })
    }
}
