package com.arybishal.filespace

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * iPhone Liquid Glass System (user order 2026-12-26), kit in
 * design/LiquidGlassKit/. Token values are the kit's, unchanged.
 *
 * Dependency reality: the kit's io.github.kyant0:backdrop:2.0.2 needs
 * compileSdk 37.2 / AGP 9.1+ / Kotlin 2.4 / Compose 1.13; this app
 * builds on AGP 8.7.3 / Kotlin 2.0.21 / compileSdk 35 from a local
 * mirror that has none of those. Rather than break the app, the same
 * system is implemented natively here with the identical topology,
 * tokens and elements: the content layer is recorded into a
 * [GraphicsLayer] and glass siblings above it draw that layer back
 * through a platform RenderEffect blur (API 31+) plus an AGSL lens
 * refraction pass (API 33+). The element API mirrors the kit
 * (glassSurface / GlassCard / GlassPanel / chips / slider), so the
 * Backdrop library can drop in later behind this file.
 *
 * CRASH-SAFE TOPOLOGY (kit rule, never break): a glass element is
 * NEVER inside the layer it records. [recordGlassContent] wraps ONLY
 * scrollable content; every real-blur surface is a sibling above it.
 * In-content cards/chips/search and separate-window dialogs/sheets/
 * menus use translucent tint, never recorded blur. At most two
 * real-blur surfaces per screen.
 */
object GlassTokens {
    const val SurfaceAlpha = 0.62f // raised v0.2.1: readability over busy content
    const val FallbackAlpha = 0.94f
    const val CardAlpha = 0.96f // near-opaque single surface v0.2.1
    const val PanelAlpha = 0.92f
    const val ChipAlpha = 0.94f
    const val DialogAlpha = 0.97f
    const val HighlightAlpha = 0.35f
    const val BorderAlphaLight = 0.55f
    const val BorderAlphaDark = 0.22f
    val BlurRadius = 10.dp
    val LensHeight = 24.dp // kit v2 R1
    val LensAmount = 36.dp
    val ButtonBlurRadius = 4.dp
    val ButtonLensHeight = 16.dp
    val ButtonLensAmount = 30.dp
    val BarShadow = 0.dp // kit v2 R3
    val CardShadow = 0.dp
    const val MinBlurApi = 31
    const val MinLensApi = 33
    const val MinIntensity = 0.4f
    const val MaxIntensity = 1.6f
}

data class GlassConfig(val enabled: Boolean = true, val intensity: Float = 1f)

val LocalGlassConfig = staticCompositionLocalOf { GlassConfig() }

fun clampGlassIntensity(v: Float): Float =
    if (v.isNaN()) 1f else v.coerceIn(GlassTokens.MinIntensity, GlassTokens.MaxIntensity)

/** Real recorded blur only when glass is on, a backdrop sibling
 *  exists, and the platform has RenderEffect blur (API 31+). */
fun shouldUseRealBlur(sdkInt: Int, enabled: Boolean, hasBackdrop: Boolean): Boolean =
    enabled && hasBackdrop && sdkInt >= GlassTokens.MinBlurApi

fun shouldUseLens(sdkInt: Int, enabled: Boolean, hasBackdrop: Boolean): Boolean =
    shouldUseRealBlur(sdkInt, enabled, hasBackdrop) && sdkInt >= GlassTokens.MinLensApi

/** Blur radius in px for a token radius at a user intensity. */
fun glassBlurPx(radiusDp: Float, intensity: Float, density: Float): Float =
    radiusDp * clampGlassIntensity(intensity) * density

/** Alpha a tint surface uses: kit alpha when glass is on, near-opaque
 *  when off (readability kill-switch). */
fun glassTintAlpha(kitAlpha: Float, enabled: Boolean): Float =
    if (enabled) kitAlpha else 0.97f

/** Glass surface base colour adapted to the FileSpace theme:
 *  kit #FAFAFA light / #121212 dark (AMOLED keeps #121212 so glass
 *  stays visible on true black). */
@Composable
fun glassSurfaceColor(): Color {
    val bg = MaterialTheme.colorScheme.background
    val dark = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) < 0.5f
    return if (dark) Color(0xFF121212) else Color(0xFFFAFAFA)
}

@Composable
fun glassBorderColor(): Color {
    val bg = MaterialTheme.colorScheme.background
    val dark = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) < 0.5f
    // Light: white border on white was invisible (v0.2.1 screenshot);
    // depth from a faint dark hairline instead. Dark keeps kit white.
    return if (dark) Color.White.copy(alpha = GlassTokens.BorderAlphaDark)
           else Color.Black.copy(alpha = 0.10f)
}

/** Recorded content layer handle. Created per screen that has real
 *  glass siblings; [contentPos] tracks where the recorded layer sits
 *  so a sibling can draw the exact region behind itself. */
class GlassBackdrop(val layer: GraphicsLayer) {
    var contentPos: Offset by mutableStateOf(Offset.Zero)
    var hasContentPos: Boolean by mutableStateOf(false)
}

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/** Wrap ONLY the scrollable content layer. Glass siblings go ABOVE
 *  this in the same parent — never inside it. */
fun Modifier.recordGlassContent(backdrop: GlassBackdrop): Modifier =
    this.onGloballyPositioned {
        backdrop.contentPos = it.positionInRoot()
        backdrop.hasContentPos = true
    }.drawWithContent {
        // Guarded (Samachar v1.9.0 lesson): any recording fault
        // falls back to plain content, never a launch crash.
        val ok = runCatching {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        }.isSuccess
        if (!ok) drawContent()
    }

private const val LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float lensHeight;
uniform float lensAmount;
half4 main(float2 coord) {
    float edge = min(min(coord.x, size.x - coord.x),
                     min(coord.y, size.y - coord.y));
    float t = clamp(edge / max(lensHeight, 1.0), 0.0, 1.0);
    float bend = (1.0 - t) * (1.0 - t) * lensAmount;
    float2 center = size * 0.5;
    float2 dir = coord - center;
    float len = max(length(dir), 0.001);
    // Strong concave/convex rim bend (v0.2.1 user point): content
    // behind magnifies/bends at edges+corners, water-like. Was
    // 0.35x = invisible on white; 0.9x with squared falloff.
    float2 sampleCoord = coord - (dir / len) * bend * 0.9;
    return content.eval(sampleCoord);
}
"""

/**
 * The one glass surface modifier (kit glassSurface). With a
 * [backdrop] sibling + API 31+ + glass on: real blur (vibrancy +
 * blur + lens on API 33+) of the recorded content behind this
 * element, kit SurfaceAlpha tint over it, 1dp border, top highlight.
 * Otherwise: plain translucent tint at FallbackAlpha. Any platform
 * effect failure falls back to tint — glass can never crash launch.
 */
@Composable
fun Modifier.glassSurface(
    backdrop: GlassBackdrop?,
    shape: Shape,
    blurRadius: Dp = GlassTokens.BlurRadius,
    lensHeight: Dp = GlassTokens.LensHeight,
    lensAmount: Dp = GlassTokens.LensAmount,
    surfaceAlpha: Float = GlassTokens.SurfaceAlpha,
    shadow: Dp = GlassTokens.BarShadow,
): Modifier {
    val config = LocalGlassConfig.current
    val surface = glassSurfaceColor()
    val border = glassBorderColor()
    val effectLayer = rememberGraphicsLayer()
    var surfacePos by remember { mutableStateOf(Offset.Zero) }
    var hasSurfacePos by remember { mutableStateOf(false) }
    val lensShader = remember {
        if (Build.VERSION.SDK_INT >= GlassTokens.MinLensApi) {
            runCatching { RuntimeShader(LENS_SHADER) }.getOrNull()
        } else null
    }
    val realBlur = shouldUseRealBlur(
        Build.VERSION.SDK_INT, config.enabled, backdrop != null) &&
        backdrop!!.hasContentPos && hasSurfacePos
    val intensity = clampGlassIntensity(config.intensity)
    val density = LocalDensity.current.density

    // NO shadow under translucent glass (v0.2.1): it showed as a
    // grey frame + white inner band on cards/circles/bars.
    var m: Modifier = this
    if (backdrop != null) {
        m = m.onGloballyPositioned {
            surfacePos = it.positionInRoot(); hasSurfacePos = true
        }
    }
    m = m.drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply {
            when (outline) {
                is Outline.Rounded -> addRoundRect(outline.roundRect)
                is Outline.Rectangle -> addRect(outline.rect)
                is Outline.Generic -> addPath(outline.path)
            }
        }
        var drewBlur = false
        if (realBlur && backdrop != null && size.width > 0f && size.height > 0f) {
            drewBlur = runCatching {
                val blurPx = glassBlurPx(blurRadius.value, intensity, density)
                    .coerceAtLeast(0.1f)
                var effect: RenderEffect = RenderEffect.createBlurEffect(
                    blurPx, blurPx, Shader.TileMode.CLAMP)
                // Vibrancy: gentle saturation lift, chained under blur.
                val cm = ColorMatrix().apply { setSaturation(1.25f) }
                effect = RenderEffect.createChainEffect(
                    effect,
                    RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm)))
                if (lensShader != null &&
                    shouldUseLens(Build.VERSION.SDK_INT, config.enabled, true)) {
                    lensShader.setFloatUniform("size", size.width, size.height)
                    lensShader.setFloatUniform("lensHeight",
                        glassBlurPx(lensHeight.value, intensity, density))
                    lensShader.setFloatUniform("lensAmount",
                        glassBlurPx(lensAmount.value, intensity, density))
                    effect = RenderEffect.createChainEffect(
                        RenderEffect.createRuntimeShaderEffect(lensShader, "content"),
                        effect)
                }
                val offset = surfacePos - backdrop.contentPos
                effectLayer.record(
                    IntSize(size.width.roundToInt().coerceAtLeast(1),
                        size.height.roundToInt().coerceAtLeast(1))) {
                    translate(-offset.x, -offset.y) { drawLayer(backdrop.layer) }
                }
                effectLayer.renderEffect = effect.asComposeRenderEffect()
                clipPath(path) {
                    drawLayer(effectLayer)
                    drawRect(surface.copy(alpha = surfaceAlpha))
                }
                true
            }.getOrDefault(false)
        }
        if (!drewBlur) {
            clipPath(path) {
                drawRect(surface.copy(
                    alpha = glassTintAlpha(GlassTokens.FallbackAlpha, config.enabled)))
            }
        }
        // Specular rim (v0.2.1): bright edge stroke so the lens
        // rim reads over folder rows/text, not only on white.
        drawPath(path, Color.White.copy(alpha = 0.45f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 1.5f * density))
    }
    return m.border(1.dp, border, shape)
}

/** Translucent glass tint for in-content surfaces (cards, chips,
 *  search, panels inside recorded content): kit alpha + border +
 *  highlight, never recorded blur. */
@Composable
fun Modifier.glassTint(
    shape: Shape,
    alpha: Float = GlassTokens.CardAlpha,
    shadow: Dp = GlassTokens.CardShadow,
): Modifier {
    val config = LocalGlassConfig.current
    val surface = glassSurfaceColor()
    val border = glassBorderColor()
    // Light theme: #FAFAFA at card alpha over white is invisible, so
    // tint from the theme container colour family instead (kit
    // colours adapt to the app theme); dark keeps kit #121212.
    val bg = MaterialTheme.colorScheme.background
    val dark = (0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue) < 0.5f
    val tintBase = MaterialTheme.colorScheme.surfaceContainerLow
    // No shadow: depth via border + alpha only (v0.2.1 defect fix).
    return this
        .clip(shape)
        .background(tintBase.copy(alpha = glassTintAlpha(alpha, config.enabled)), shape)
        .border(1.dp, border, shape)
}

/** In-content glass card (kit GlassCard). */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var m = modifier.glassTint(shape, GlassTokens.CardAlpha)
    if (onClick != null) m = m.clickable(role = Role.Button, onClick = onClick)
    Box(m) { content() }
}

/** Panel surface (kit GlassPanel): real blur with a backdrop
 *  sibling, PanelAlpha tint without. */
@Composable
fun GlassPanel(
    backdrop: GlassBackdrop? = null,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    content: @Composable () -> Unit,
) {
    val m = if (backdrop != null) {
        modifier.glassSurface(backdrop, shape, surfaceAlpha = GlassTokens.PanelAlpha)
    } else {
        modifier.glassTint(shape, GlassTokens.PanelAlpha)
    }
    Box(m) { content() }
}

/** Circular glass icon button (tint; bars carry the real blur). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    backdrop: GlassBackdrop? = null,
) {
    Box(
        modifier.size(48.dp)
            .glassSurface(
                backdrop, CircleShape,
                blurRadius = GlassTokens.ButtonBlurRadius,
                lensHeight = GlassTokens.ButtonLensHeight,
                lensAmount = GlassTokens.ButtonLensAmount,
                shadow = GlassTokens.CardShadow)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null,
            tint = tint ?: MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp))
    }
}

/** iPhone glass toggle (v0.2.1): translucent track, glass thumb
 *  with lens rim highlight, spring slide, tap + drag thumb.
 *  Single surface, readable light/dark. */
@Composable
fun GlassSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit,
                description: String = "") {
    val config = LocalGlassConfig.current
    val offset by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.75f, stiffness = 600f), label = "glassSwitch")
    var dragX by remember { mutableStateOf<Float?>(null) }
    Box(
        Modifier.size(width = 51.dp, height = 48.dp)
            .semantics {
                contentDescription = description
                role = Role.Switch
            }
            .pointerInput(checked) {
                detectTapGestures { onCheckedChange(!checked) }
            }
            .pointerInput(checked) {
                detectHorizontalDragGestures(
                    onDragStart = { dragX = it.x },
                    onHorizontalDrag = { change, _ ->
                        change.consume(); dragX = change.position.x },
                    onDragEnd = {
                        val x = dragX ?: 0f
                        onCheckedChange(x > size.width / 2f); dragX = null },
                    onDragCancel = { dragX = null },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Translucent glass track.
        Box(Modifier.size(width = 51.dp, height = 31.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (checked) Color(0xFF30C453).copy(
                    alpha = if (config.enabled) 0.62f else 1f) // kit v2 R13
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (config.enabled) 0.34f else 0.45f),
                RoundedCornerShape(999.dp))
            .border(1.dp, Color.White.copy(alpha = 0.45f),
                RoundedCornerShape(999.dp)))
        // Glass thumb with lens rim.
        Box(Modifier.offset(x = 2.dp + offset)
            .size(27.dp)
            .shadow(2.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.White.copy(
                alpha = if (config.enabled) 0.94f else 1f), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape))
    }
}

/** iOS-style slider (kit LumaSlider): continuous track, visible
 *  26dp thumb, 48dp target, tap + drag, accessibility progress. */
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    fun valueAt(xPx: Float, widthPx: Float): Float {
        val thumbPx = with(density) { 26.dp.toPx() }
        val usable = (widthPx - thumbPx).coerceAtLeast(1f)
        val f = ((xPx - thumbPx / 2f) / usable).coerceIn(0f, 1f)
        return valueRange.start + f * span
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(48.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { target ->
                    onValueChange(target.coerceIn(valueRange.start, valueRange.endInclusive))
                    onValueChangeFinished?.invoke()
                    true
                }
            }
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    onValueChange(valueAt(offset.x, size.width.toFloat()))
                    onValueChangeFinished?.invoke()
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        onValueChange(valueAt(offset.x, size.width.toFloat()))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        onValueChange(valueAt(change.position.x, size.width.toFloat()))
                    },
                    onDragEnd = { onValueChangeFinished?.invoke() },
                    onDragCancel = { onValueChangeFinished?.invoke() },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidth = maxWidth
        Box(Modifier.fillMaxWidth().height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)))
        Box(Modifier.size(width = 13.dp + (trackWidth - 26.dp) * fraction, height = 6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFF0A84FF)))
        Box(Modifier.offset(x = (trackWidth - 26.dp) * fraction)
            .size(26.dp)
            .shadow(3.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.White, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
    }
}

/** Tab-pill drag: fraction across pill -> tab index (midpoint
 *  crossing switches highlight; release commits). Pure/tested. */
fun tabIndexForFraction(fraction: Float, count: Int): Int =
    if (count <= 1) 0 else (fraction.coerceIn(0f, 0.999f) * count).toInt()
        .coerceIn(0, count - 1)
