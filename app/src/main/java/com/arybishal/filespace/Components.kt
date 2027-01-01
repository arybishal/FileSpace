package com.arybishal.filespace

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.provider.Settings
import android.util.LruCache
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Bounded thumbnail memory cache (Batch D): ~1/8 of heap, capped
 *  4-32 MB, trimmed on onTrimMemory via [trim]. Key includes size +
 *  modified time so an edited file never shows a stale thumb. */
object ThumbCache {
    private val maxKb: Int = ((Runtime.getRuntime().maxMemory() / 1024) / 8)
        .toInt().coerceIn(4 * 1024, 32 * 1024)
    private val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }
    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bmp: Bitmap) { if (bmp.byteCount / 1024 < maxKb) cache.put(key, bmp) }
    fun trim(level: Int) {
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
                cache.evictAll()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                cache.trimToSize(maxKb / 2)
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ->
                cache.trimToSize(maxKb / 2)
        }
    }
}

/** Decode bounds first, then a sampled bitmap near [reqPx] — a
 *  50 MP photo thumbnail never decodes at full resolution. */
fun decodeSampledFile(path: String, reqPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight, reqPx, reqPx)
    }
    return BitmapFactory.decodeFile(path, opts)
}

@Composable
fun FileTile(item: FsItem, sizeDp: Int = 40, showThumb: Boolean = true) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reqPx = with(density) { (sizeDp * 2).dp.roundToPx() }.coerceIn(96, 512)
    val cacheKey = "${item.id}|${item.modifiedAt}|$reqPx"
    var bitmap by remember(cacheKey) { mutableStateOf(ThumbCache.get(cacheKey)) }
    val wantThumb = showThumb && (item.kind == FileKind.IMAGE || item.kind == FileKind.VIDEO)
    LaunchedEffect(cacheKey, wantThumb) {
        if (!wantThumb) { bitmap = null; return@LaunchedEffect }
        if (bitmap != null) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    item.id.startsWith("content://") && Build.VERSION.SDK_INT >= 29 ->
                        context.contentResolver.loadThumbnail(
                            Uri.parse(item.id), Size(reqPx, reqPx), null)
                    item.kind == FileKind.IMAGE -> decodeSampledFile(item.id, reqPx)
                    item.kind == FileKind.VIDEO && Build.VERSION.SDK_INT >= 29 ->
                        ThumbnailUtils.createVideoThumbnail(
                            File(item.id), Size(reqPx, reqPx), null)
                    else -> null
                }
            }.getOrNull()
        }
        if (decoded != null) ThumbCache.put(cacheKey, decoded)
        bitmap = decoded
    }
    val shape = RoundedCornerShape(12.dp)
    if (item.isFolder) {
        // Reference: large yellow Material folder, no tile background.
        Box(Modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
            Icon(FsIcons.Folder, contentDescription = null,
                tint = kindColor(FileKind.FOLDER),
                modifier = Modifier.size((sizeDp * 1.15).dp))
        }
        return
    }
    Box(
        Modifier.size(sizeDp.dp).clip(shape)
            .background(Brush.linearGradient(listOf(kindColor(item.kind), kindColor(item.kind))))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize().clip(shape), contentScale = ContentScale.Crop, alignment = Alignment.Center)
        } else {
            Icon(FsIcons.forKind(item.kind), contentDescription = null,
                tint = Color.White, modifier = Modifier.size((sizeDp * 0.58).dp))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FileListRow(
    item: FsItem,
    selected: Boolean,
    selectionMode: Boolean,
    compact: Boolean,
    showThumb: Boolean,
    locationLine: String? = null,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onOverflow: () -> Unit,
) {
    val meta = buildString {
        append(formatRefDate(item.addedAt ?: item.modifiedAt))
        append("  |  ")
        if (item.isFolder) append(item.childCount?.let { "$it items" } ?: "Folder")
        else append(formatSize(item.size))
        if (item.addedAt != null) append("  ·  ${formatRelative(item.addedAt)}")
    }
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else Color.Transparent)
            .combinedClickable(onClick = onTap, onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress()
            })
            .padding(horizontal = 16.dp, vertical = if (compact) 5.dp else 9.dp)
            .semantics {
                contentDescription = "${item.name}, ${if (item.isFolder) "folder" else item.kind.name.lowercase()}" +
                    (item.size?.let { ", ${formatSize(it)}" } ?: "") +
                    (if (selected) ", selected" else "")
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FileTile(item, if (compact) 32 else 40, showThumb)
            if (selectionMode) {
                Box(Modifier.align(Alignment.BottomEnd).size(20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.Center) {
                    if (selected) Icon(FsIcons.Check, null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(safeDisplayName(item.name), fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface)
            if (meta.isNotEmpty()) {
                Text(meta, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            if (locationLine != null) {
                Text(locationLine, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        // No lock icon in rows (v0.2.1): MediaStore recents are all
        // canWrite=false, so it appeared on every row and read as
        // "locked file". Read-only state lives in Details/Preview.
        IconButton(onClick = onOverflow, modifier = Modifier.size(48.dp)) {
            Icon(FsIcons.ChevronR, contentDescription = "More actions for ${item.name}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(19.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FileGridCell(
    item: FsItem, selected: Boolean, showThumb: Boolean,
    selectionMode: Boolean = false,
    onTap: () -> Unit, onLongPress: () -> Unit, onOverflow: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier.glassTint(RoundedCornerShape(18.dp), GlassTokens.CardAlpha)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer
                        else Color.Transparent, RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onTap, onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress()
            })
            .padding(12.dp)
            .semantics { contentDescription = item.name + if (selected) ", selected" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            FileTile(item, 56, showThumb)
            if (selectionMode || selected) {
                Box(Modifier.align(Alignment.TopEnd).size(22.dp).clip(RoundedCornerShape(50))
                    .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
                    if (selected) Icon(FsIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(safeDisplayName(item.name), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface)
        Text(
            if (item.isFolder) item.childCount?.let { "$it items" } ?: "Folder" else formatSize(item.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun SectionHeader(title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 13.sp, lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            Row(Modifier.clickable(onClick = onAction).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(actionLabel, fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(FsIcons.ArrowDropDown, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
fun EmptyState(title: String, message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).glassTint(RoundedCornerShape(22.dp), GlassTokens.CardAlpha),
            contentAlignment = Alignment.Center) {
            Icon(FsIcons.FolderOpen, null, tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(actionLabel) }
        }
    }
}

@Composable
fun PermissionState(title: String, message: String, primaryLabel: String, onPrimary: () -> Unit,
                    secondaryLabel: String? = null, onSecondary: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).glassTint(RoundedCornerShape(22.dp), GlassTokens.CardAlpha),
            contentAlignment = Alignment.Center) {
            Icon(FsIcons.Lock, null, tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onPrimary, modifier = Modifier.heightIn(min = 48.dp)) { Text(primaryLabel) }
        if (secondaryLabel != null && onSecondary != null) {
            TextButton(onClick = onSecondary) { Text(secondaryLabel) }
        }
    }
}

@Composable
fun SegmentedBar(segments: List<Pair<Float, Color>>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        segments.filter { it.first > 0.001f }.forEach { (frac, color) ->
            Box(Modifier.fillMaxHeight().weight(frac.coerceAtLeast(0.01f)).background(color))
        }
    }
}

@Composable
fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String, subtitle: String? = null, value: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).glassTint(RoundedCornerShape(12.dp), GlassTokens.ChipAlpha,
                shadow = 0.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (value != null) {
            Text(value, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
        }
        if (trailing != null) trailing()
        else if (onClick != null) Icon(FsIcons.ChevronR, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String,
              destructive: Boolean = false, enabled: Boolean = true, reason: String? = null,
              onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            destructive -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
            if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------- One-handed front actions (user request 2026-12-25) ----------

/** True unless the user turned system animations off
 *  (animator duration scale = 0). Read once per screen entry. */
@Composable
fun rememberAnimationsEnabled(): Boolean {
    if (LocalReduceMotion.current) return false
    val context = LocalContext.current
    return remember {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrNull()
        animationsEnabledForScale(scale)
    }
}

data class BottomAction(
    val icon: ImageVector,
    val label: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Compact thumb-reach action bar as a floating Liquid Glass pill:
 *  real recorded blur when a [backdrop] sibling is supplied (the bar
 *  must sit ABOVE the recorded content layer, never inside it),
 *  PanelAlpha tint otherwise. Icon + label, >=48dp targets,
 *  gesture/navigation insets honoured. Visible on first open. */
@Composable
fun BottomActionBar(actions: List<BottomAction>, leadingText: String? = null,
                    plain: Boolean = false, backdrop: GlassBackdrop? = null) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .glassSurface(backdrop, shape,
                surfaceAlpha = GlassTokens.PanelAlpha)
            .clip(shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (leadingText != null) {
                Text(leadingText, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp), maxLines = 1)
            }
            actions.forEach { action ->
                val tint = when {
                    !action.enabled ->
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    action.destructive -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Column(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(enabled = action.enabled) {
                            if (action.destructive) haptics.performHapticFeedback(
                                HapticFeedbackType.LongPress)
                            action.onClick()
                        }
                        .semantics { contentDescription = action.label }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(action.icon, contentDescription = null, tint = tint,
                        modifier = Modifier.size(21.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(action.label, fontSize = 10.sp, lineHeight = 12.sp,
                        color = tint, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Compact 38dp glass icon button for viewer control bars
 *  (v0.4.2): replaces huge oval/text buttons. */
@Composable
fun CompactGlassIconButton(
    icon: ImageVector, description: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 38.dp,
) {
    val tint = MaterialTheme.colorScheme.onSurface
        .copy(alpha = if (enabled) 1f else 0.35f)
    val interaction = remember { MutableInteractionSource() }
    // Visual stays compact; hitbox is always >=48dp (skills P1).
    Box(modifier.size(maxOf(size, 48.dp))
        .pressScale(interaction)
        .clickable(interactionSource = interaction, indication = null,
            enabled = enabled, onClick = onClick)
        .semantics { contentDescription = description },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(size)
            .glassTint(RoundedCornerShape(12.dp), GlassTokens.ChipAlpha, shadow = 0.dp)
            .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint,
                modifier = Modifier.size(19.dp))
        }
    }
}

/** Compact − 100% + zoom cluster; tap % resets to 100%. */
@Composable
fun ZoomControl(zoom: Float, onZoom: (Float) -> Unit,
                min: Float = 0.5f, max: Float = 2.5f, step: Float = 0.25f) {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        CompactGlassIconButton(FsIcons.Minus, "Zoom out",
            onClick = { onZoom((zoom - step).coerceAtLeast(min)) },
            enabled = zoom > min, size = 34.dp)
        Text("${(zoom * 100).toInt()}%", fontSize = 12.sp, maxLines = 1,
            softWrap = false, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.widthIn(min = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onZoom(1f) }
                .padding(horizontal = 2.dp, vertical = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        CompactGlassIconButton(FsIcons.Plus, "Zoom in",
            onClick = { onZoom((zoom + step).coerceAtMost(max)) },
            enabled = zoom < max, size = 34.dp)
    }
}

/** Bottom bar that slides in — instantly when system animations
 *  are off. */
@Composable
fun AnimatedBottomBar(visible: Boolean, content: @Composable () -> Unit) {
    val animate = rememberAnimationsEnabled()
    AnimatedVisibility(
        visible = visible,
        enter = if (animate) slideInVertically(MotionTokens.enter()) { it }
                else EnterTransition.None,
        exit = if (animate) slideOutVertically(MotionTokens.exit()) { it }
               else ExitTransition.None,
    ) { content() }
}
