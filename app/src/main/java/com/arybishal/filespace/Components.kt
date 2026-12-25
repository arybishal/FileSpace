package com.arybishal.filespace

import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun FileTile(item: FsItem, sizeDp: Int = 40, showThumb: Boolean = true) {
    val context = LocalContext.current
    var bitmap by remember(item.id, item.modifiedAt) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val wantThumb = showThumb && (item.kind == FileKind.IMAGE || item.kind == FileKind.VIDEO)
    LaunchedEffect(item.id, wantThumb) {
        if (!wantThumb) { bitmap = null; return@LaunchedEffect }
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    item.id.startsWith("content://") && Build.VERSION.SDK_INT >= 29 ->
                        context.contentResolver.loadThumbnail(Uri.parse(item.id), Size(160, 160), null)
                    item.kind == FileKind.IMAGE -> {
                        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                        BitmapFactory.decodeFile(item.id, opts)
                    }
                    item.kind == FileKind.VIDEO && Build.VERSION.SDK_INT >= 29 ->
                        ThumbnailUtils.createVideoThumbnail(File(item.id), Size(160, 160), null)
                    else -> null
                }
            }.getOrNull()
        }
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
            .background(Brush.linearGradient(listOf(kindColor(item.kind), kindColor(item.kind)))),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(horizontal = 16.dp, vertical = if (compact) 5.dp else 9.dp)
            .semantics {
                contentDescription = "${item.name}, ${if (item.isFolder) "folder" else item.kind.name.lowercase()}" +
                    (item.size?.let { ", ${formatSize(it)}" } ?: "") +
                    (if (selected) ", selected" else "")
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            Checkbox(checked = selected, onCheckedChange = { onTap() },
                modifier = Modifier.size(48.dp))
        } else {
            FileTile(item, if (compact) 32 else 40, showThumb)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(item.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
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
        if (!item.canWrite && !item.isFolder) {
            Icon(FsIcons.Lock, contentDescription = "Read only",
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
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
    onTap: () -> Unit, onLongPress: () -> Unit, onOverflow: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(12.dp)
            .semantics { contentDescription = item.name + if (selected) ", selected" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            FileTile(item, 56, showThumb)
            if (selected) {
                Box(Modifier.align(Alignment.TopEnd).size(22.dp).clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(FsIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.name, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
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
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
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
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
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
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow), contentAlignment = Alignment.Center) {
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
