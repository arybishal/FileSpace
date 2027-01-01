package com.arybishal.filespace

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * Motion system (skills comparison 2027-01-01, emil-design-eng /
 * apple-design principles): ONE token set for every duration/easing/
 * spring in the app. No duration literals outside this file (grep
 * check in APPFULLTEST). Entrances ease-out, exits same path faster,
 * UI motion < 300ms, press feedback on pointer-down.
 */
object MotionTokens {
    const val PressMs = 120
    const val ExitMs = 160
    const val EnterMs = 200
    const val NavMs = 240
    /** Long progress fills only (storage bars) — not UI motion. */
    const val ProgressMs = 700
    const val PressScale = 0.97f
    /** Above this many items, per-item entrance animation is off
     *  (frequent-action rule; 10k folders must not stagger). */
    const val ItemAnimationCap = 500

    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = FastOutSlowInEasing

    fun <T> press() = tween<T>(PressMs, easing = EaseOut)
    fun <T> enter() = tween<T>(EnterMs, easing = EaseOut)
    fun <T> exit() = tween<T>(ExitMs, easing = EaseOut)
    fun <T> nav() = tween<T>(NavMs, easing = EaseInOut)
    fun <T> progress() = tween<T>(ProgressMs, easing = EaseOut)
    /** Tab-pill / toggle spring (kit values, unchanged). */
    fun <T> pillSpring() = spring<T>(dampingRatio = 0.8f, stiffness = 500f)
    fun <T> snapSpring() = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
}

/** In-app reduced-motion setting (Settings). System animations-off
 *  still wins; this is the per-app override the skills ask for. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Item entrance animation only below the cap and motion allowed. */
fun itemAnimationEnabled(count: Int, animationsEnabled: Boolean): Boolean =
    animationsEnabled && count in 1..MotionTokens.ItemAnimationCap

/**
 * Press feedback: scale 0.97 on pointer-down, spring back on release.
 * Pair with the SAME interactionSource as the clickable so feedback
 * is continuous (apple-design: respond on pointer-down).
 */
@Composable
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val animate = rememberAnimationsEnabled()
    val scale by animateFloatAsState(
        targetValue = if (pressed && animate) MotionTokens.PressScale else 1f,
        animationSpec = if (animate) MotionTokens.press() else tween(0),
        label = "pressScale")
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Skeleton placeholder: reserved-size box so content arriving does
 *  not shift layout (fix-layout-shift). Shimmer stops under reduced
 *  motion; size is always the final content size. */
@Composable
fun SkeletonBox(modifier: Modifier = Modifier) {
    val animate = rememberAnimationsEnabled()
    val base = MaterialTheme.colorScheme.surfaceVariant
    val alpha = if (animate) {
        val transition = rememberInfiniteTransition(label = "skeleton")
        val a by transition.animateFloat(
            initialValue = 0.45f, targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                tween(700, easing = LinearEasing), RepeatMode.Reverse),
            label = "skeletonAlpha")
        a
    } else 0.65f
    Box(modifier.clip(RoundedCornerShape(10.dp))
        .background(base.copy(alpha = alpha)))
}

/** Skeleton file rows matching FileRow height (icon + two lines). */
@Composable
fun SkeletonFileRows(count: Int = 6) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        repeat(count) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                SkeletonBox(Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.55f).height(14.dp))
                    Spacer(Modifier.height(6.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.35f).height(11.dp))
                }
            }
        }
    }
}

/** Scroll-edge fade: content dissolves under a top/bottom bar instead
 *  of a hard divider (apple materials). Apply to the scrollable. */
fun Modifier.scrollEdgeFade(topDp: Float = 0f, bottomDp: Float = 24f): Modifier =
    this.drawWithContent {
        drawContent()
        if (bottomDp > 0f) {
            val h = bottomDp * density
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.10f)),
                    startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h),
                size = androidx.compose.ui.geometry.Size(size.width, h))
        }
        if (topDp > 0f) {
            val h = topDp * density
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.10f), Color.Transparent),
                    startY = 0f, endY = h),
                size = androidx.compose.ui.geometry.Size(size.width, h))
        }
    }

/**
 * Anchored menu (emil: popover origin = trigger): small ⋮ menus grow
 * from the trigger corner (scale 0.95→1 + fade, never scale 0),
 * instead of a centred sheet. Place inside the trigger's Box.
 */
@Composable
fun AnchoredMenu(expanded: Boolean, onDismiss: () -> Unit,
                 shape: androidx.compose.ui.graphics.Shape =
                     RoundedCornerShape(16.dp),
                 containerColor: Color = Color.Unspecified,
                 modifier: Modifier = Modifier,
                 content: @Composable () -> Unit) {
    val animate = rememberAnimationsEnabled()
    val scale by animateFloatAsState(
        targetValue = if (expanded) 1f else 0.95f,
        animationSpec = if (animate) MotionTokens.enter() else tween(0),
        label = "menuScale")
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismiss,
        offset = DpOffset(0.dp, 4.dp),
        shape = shape, containerColor = containerColor,
        modifier = modifier.graphicsLayer {
            scaleX = scale; scaleY = scale
            transformOrigin = TransformOrigin(1f, 0f)
        },
    ) { content() }
}

/** Worst-case display name: strip bidi-override / zero-width control
 *  characters that break row layout or spoof extensions; keep emoji,
 *  Nepali and RTL letters intact. Pure, unit-tested. */
fun safeDisplayName(name: String): String {
    val cleaned = name.filterNot { c ->
        c in '‪'..'‮' || c in '⁦'..'⁩' ||
            c == '​' || c == '﻿' || c.code < 0x20
    }.trim()
    return cleaned.ifBlank { "Untitled" }
}

/** Compact count for badges/meta: 9999 -> "10k", never widens rows. */
fun formatCount(count: Int): String = when {
    count < 0 -> "0"
    count < 1000 -> count.toString()
    count < 10_000 -> {
        val v = String.format(java.util.Locale.US, "%.1f", count / 1000f)
        (if (v.endsWith(".0")) v.dropLast(2) else v) + "k"
    }
    else -> "${count / 1000}k"
}
