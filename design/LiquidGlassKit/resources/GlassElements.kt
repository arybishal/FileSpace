// LiquidGlassKit resource — rename the package below to your app package.
// See ../LIQUID-GLASS.md (iPhone Liquid Glass System).
package com.bishalaryal.lumagallery.ui.elements

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bishalaryal.lumagallery.ui.theme.DesignTokens
import com.bishalaryal.lumagallery.ui.theme.LocalLumaColors
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

/**
 * ALL reusable UI elements live here (catalogued in DESIGN.md).
 * Screens compose these; they never build their own glass surfaces.
 *
 * GLASS TOPOLOGY (locked, see DESIGN.md): a screen records ONLY its
 * content layer with Modifier.layerBackdrop(backdrop). Glass elements
 * are siblings ABOVE that layer and drawBackdrop() it. A glass element
 * must never be inside the layer it records (self-referential recording
 * killed the process natively in a previous app). In-content cards and
 * sheets/dialogs (separate windows) use the translucent glass-look
 * fallback instead of drawBackdrop.
 */
data class GlassConfig(val enabled: Boolean = true, val intensity: Float = 1f)

val LocalGlassConfig = staticCompositionLocalOf { GlassConfig() }

/** Real liquid glass when supported + enabled, else plain translucent. */
@Composable
fun Modifier.glassSurface(
    backdrop: Backdrop?,
    shape: Shape,
    blurRadius: Dp = DesignTokens.Glass.BlurRadius,
    lensHeight: Dp = DesignTokens.Glass.LensHeight,
    lensAmount: Dp = DesignTokens.Glass.LensAmount,
    surfaceAlpha: Float = DesignTokens.Glass.SurfaceAlpha,
): Modifier {
    val colors = LocalLumaColors.current
    val config = LocalGlassConfig.current
    val useBackdrop = config.enabled && backdrop != null &&
        Build.VERSION.SDK_INT >= DesignTokens.Glass.MinBlurApi
    return if (useBackdrop) {
        val intensity = config.intensity.coerceIn(0.4f, 1.6f)
        val surface = colors.glassSurface.copy(alpha = surfaceAlpha)
        this.shadow(DesignTokens.Glass.BarShadow, shape, clip = false)
            .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur((blurRadius.value * intensity).dp.toPx())
                if (Build.VERSION.SDK_INT >= DesignTokens.Glass.MinLensApi) {
                    lens(
                        (lensHeight.value * intensity).dp.toPx(),
                        (lensAmount.value * intensity).dp.toPx(),
                    )
                }
            },
            onDrawSurface = { drawRect(surface) },
        ).border(1.dp, colors.glassBorder, shape)
    } else {
        this.shadow(DesignTokens.Glass.BarShadow, shape, clip = false)
            .clip(shape)
            .background(colors.glassSurface.copy(alpha = DesignTokens.Glass.FallbackAlpha), shape)
            .border(1.dp, colors.glassBorder, shape)
    }
}

/** Translucent glass-look card for use INSIDE recorded content. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(DesignTokens.Radius.Card),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalLumaColors.current
    val glassOn = LocalGlassConfig.current.enabled
    var m = modifier
        .shadow(DesignTokens.Glass.CardShadow, shape, clip = false)
        .clip(shape)
        .background(
            colors.glassSurface.copy(
                alpha = if (glassOn) DesignTokens.Glass.CardAlpha else 0.97f),
            shape)
        .border(1.dp, colors.glassBorder, shape)
    if (onClick != null) m = m.clickable(role = Role.Button, onClick = onClick)
    Box(m) { content() }
}

data class TabItem(val label: String, val icon: ImageVector)

@Composable
fun GlassBottomBar(
    backdrop: Backdrop?,
    tabs: List<TabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLumaColors.current
    Row(
        modifier
            .padding(
                start = DesignTokens.Size.BottomBarMarginH,
                end = DesignTokens.Size.BottomBarMarginH,
                bottom = DesignTokens.Size.BottomBarMarginBottom,
            )
            .fillMaxWidth()
            .height(DesignTokens.Size.BottomBarHeight)
            .glassSurface(backdrop, RoundedCornerShape(DesignTokens.Radius.Pill))
            .padding(horizontal = DesignTokens.Space.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = index == selectedIndex
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
                    .background(
                        if (selected) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
                        RoundedCornerShape(DesignTokens.Radius.Pill),
                    )
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .semantics { contentDescription = tab.label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    tab.icon, contentDescription = null,
                    tint = if (selected) colors.accent else colors.tabUnselected,
                    modifier = Modifier.size(DesignTokens.Size.TabIcon),
                )
                Text(
                    tab.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) colors.accent else colors.tabUnselected,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
fun GlassTopBar(
    backdrop: Backdrop?,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigation: @Composable (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val colors = LocalLumaColors.current
    Row(
        modifier
            .padding(horizontal = DesignTokens.Space.Md, vertical = DesignTokens.Space.Xs)
            .fillMaxWidth()
            .heightIn(min = DesignTokens.Size.TopBarHeight)
            .glassSurface(backdrop, RoundedCornerShape(DesignTokens.Radius.Pill))
            .padding(horizontal = DesignTokens.Space.Sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (navigation != null) navigation()
        Column(Modifier.weight(1f).padding(horizontal = DesignTokens.Space.Xs)) {
            Text(
                title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

@Composable
fun GlassIconButton(
    backdrop: Backdrop?,
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    selected: Boolean = false,
) {
    val colors = LocalLumaColors.current
    Box(
        modifier
            .size(DesignTokens.Size.GlassIconButton)
            .glassSurface(
                backdrop, CircleShape,
                blurRadius = DesignTokens.Glass.ButtonBlurRadius,
                lensHeight = DesignTokens.Glass.ButtonLensHeight,
                lensAmount = DesignTokens.Glass.ButtonLensAmount,
            )
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = tint ?: if (selected) colors.accent else colors.onSurface,
            modifier = Modifier.size(DesignTokens.Size.RowIcon),
        )
    }
}

/** Plain icon button for inside glass bars / cards (no own backdrop). */
@Composable
fun BarIconButton(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val colors = LocalLumaColors.current
    Box(
        modifier
            .size(DesignTokens.Size.IconButton)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: colors.onSurface,
            modifier = Modifier.size(DesignTokens.Size.RowIcon))
    }
}

@Composable
fun GlassButton(
    backdrop: Backdrop?,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = LocalLumaColors.current
    Row(
        modifier
            .heightIn(min = 44.dp)
            .glassSurface(
                backdrop, RoundedCornerShape(DesignTokens.Radius.Pill),
                blurRadius = DesignTokens.Glass.ButtonBlurRadius,
                lensHeight = DesignTokens.Glass.ButtonLensHeight,
                lensAmount = DesignTokens.Glass.ButtonLensAmount,
                surfaceAlpha = if (primary) 0.18f else DesignTokens.Glass.SurfaceAlpha,
            )
            .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
            .background(
                if (primary) colors.accent.copy(alpha = if (enabled) 0.72f else 0.30f)
                else Color.Transparent,
                RoundedCornerShape(DesignTokens.Radius.Pill),
            )
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = DesignTokens.Space.Lg, vertical = DesignTokens.Space.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null,
                tint = if (primary) Color.White else colors.onSurface,
                modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(DesignTokens.Space.Xs))
        }
        Text(
            text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            color = if (primary) Color.White else colors.onSurface,
        )
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val colors = LocalLumaColors.current
    Row(
        modifier.fillMaxWidth().padding(
            start = DesignTokens.Space.ScreenPadding, end = DesignTokens.Space.ScreenPadding,
            top = DesignTokens.Space.Md, bottom = DesignTokens.Space.Xs,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // v0.1.3 minimalist: small muted group label, not a huge heading.
        Text(title, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceMuted,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel, style = MaterialTheme.typography.bodyMedium, color = colors.accent,
                modifier = Modifier.clip(RoundedCornerShape(DesignTokens.Radius.Pill))
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = DesignTokens.Space.Sm, vertical = DesignTokens.Space.Xs),
            )
        }
    }
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = LocalLumaColors.current
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = DesignTokens.Size.SettingRowMinHeight)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = DesignTokens.Space.Md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(DesignTokens.Radius.Xs))
                .background(colors.accent.copy(alpha = 0.10f), RoundedCornerShape(DesignTokens.Radius.Xs)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(DesignTokens.Space.Sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceMuted)
            }
        }
        trailing()
    }
}

@Composable
fun LumaSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, description: String) {
    val colors = LocalLumaColors.current
    Switch(
        checked = checked, onCheckedChange = onCheckedChange,
        modifier = Modifier.scale(0.82f).semantics { contentDescription = description },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = colors.accent,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = colors.onSurfaceMuted.copy(alpha = 0.4f),
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

/**
 * iOS-style slider (v0.1.1: replaces Material3 Slider, whose new expressive
 * thumb rendered as an invisible white gap on light cards on Bishal's phone).
 * Continuous 6dp track, accent fill to the value, 26dp white thumb with
 * border+shadow centred on the value, 48dp touch target, tap + drag.
 */
@Composable
fun LumaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colors = LocalLumaColors.current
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
        modifier
            .fillMaxWidth()
            .height(DesignTokens.Size.IconButton)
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
        // Inactive track (full width, continuous)
        Box(
            Modifier.fillMaxWidth().height(6.dp)
                .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
                .background(colors.onSurfaceMuted.copy(alpha = 0.35f)),
        )
        // Active fill up to thumb centre
        val fillWidth = 13.dp + (trackWidth - 26.dp) * fraction
        Box(
            Modifier.width(fillWidth).height(6.dp)
                .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
                .background(colors.accent),
        )
        // Thumb centred on the value
        Box(
            Modifier
                .offset(x = (trackWidth - 26.dp) * fraction)
                .size(26.dp)
                .shadow(3.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White, CircleShape)
                .border(1.dp, colors.outline, CircleShape),
        )
    }
}

@Composable
fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalLumaColors.current
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
            .background(
                if (selected) colors.accent.copy(alpha = 0.88f) else colors.glassSurface.copy(alpha = DesignTokens.Glass.ChipAlpha),
                RoundedCornerShape(DesignTokens.Radius.Pill),
            )
            .border(1.dp, if (selected) colors.accent else colors.glassBorder,
                RoundedCornerShape(DesignTokens.Radius.Pill))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DesignTokens.Space.Md, vertical = DesignTokens.Space.Xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = if (selected) Color.White else colors.onSurface)
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = LocalLumaColors.current
    Column(
        modifier.fillMaxWidth().padding(DesignTokens.Space.Xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape)
                .background(colors.surface.copy(alpha = DesignTokens.Glass.CardAlpha), CircleShape)
                .border(1.dp, colors.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.onSurfaceMuted, modifier = Modifier.size(38.dp))
        }
        Spacer(Modifier.height(DesignTokens.Space.Md))
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(DesignTokens.Space.Xs))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceMuted,
            textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(DesignTokens.Space.Lg))
            GlassButton(null, actionLabel, onAction, primary = true)
        }
    }
}

/** Video duration pill overlaid on thumbnails. */
@Composable
fun DurationBadge(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .heightIn(min = DesignTokens.Size.DurationBadgeHeight)
            .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(DesignTokens.Radius.Pill))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

@Composable
fun SelectionBadge(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalLumaColors.current
    Box(
        modifier
            .size(DesignTokens.Size.SelectionBadge)
            .clip(CircleShape)
            .background(
                if (selected) colors.accent else Color.Black.copy(alpha = 0.35f), CircleShape,
            )
            .border(2.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Text("✓", color = Color.White, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Dropdown/collapsible section (v0.1.3, Bishal's rule: a section whose
 * options occupy too much space goes in a dropdown). Tap header to
 * expand/collapse; chevron rotates; summary shows current value when closed.
 */
@Composable
fun CollapsibleSection(
    title: String,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = LocalLumaColors.current
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = DesignTokens.Space.ScreenPadding, vertical = 3.dp)
                .clip(RoundedCornerShape(DesignTokens.Radius.Pill))
                .background(
                    colors.glassSurface.copy(alpha = DesignTokens.Glass.ChipAlpha),
                    RoundedCornerShape(DesignTokens.Radius.Pill))
                .border(1.dp, colors.glassBorder, RoundedCornerShape(DesignTokens.Radius.Pill))
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { contentDescription = "$title section, tap to ${if (expanded) "collapse" else "expand"}" }
                .padding(horizontal = DesignTokens.Space.Xs, vertical = DesignTokens.Space.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                modifier = Modifier.weight(1f))
            if (!expanded && summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceMuted, maxLines = 1)
                Spacer(Modifier.width(DesignTokens.Space.Xs))
            }
            Icon(
                Icons.Filled.ExpandMore, contentDescription = null,
                tint = colors.onSurfaceMuted, modifier = Modifier.size(20.dp)
                    .rotate(if (expanded) 180f else 0f),
            )
        }
        AnimatedVisibility(visible = expanded) { content() }
    }
}


/**
 * Editor tool panel / tab bar surface (v0.2.0 glass-everywhere).
 * Real backdrop blur when a backdrop sibling is supplied; otherwise the
 * consistent translucent PanelAlpha tint. Never inside the recorded layer.
 */
@Composable
fun GlassPanel(
    backdrop: Backdrop? = null,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(DesignTokens.Radius.Lg),
    content: @Composable () -> Unit,
) {
    val colors = LocalLumaColors.current
    val glassOn = LocalGlassConfig.current.enabled
    val m = if (backdrop != null) {
        modifier.glassSurface(backdrop, shape,
            surfaceAlpha = DesignTokens.Glass.PanelAlpha)
    } else {
        modifier
            .shadow(DesignTokens.Glass.CardShadow, shape, clip = false)
            .clip(shape)
            .background(
                colors.glassSurface.copy(
                    alpha = if (glassOn) DesignTokens.Glass.PanelAlpha else 0.97f),
                shape)
            .border(1.dp, colors.glassBorder, shape)
    }
    Box(m) { content() }
}
