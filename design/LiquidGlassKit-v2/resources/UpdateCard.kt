// LiquidGlassKit resource — rename the package below to your app package.
// See ../LIQUID-GLASS.md (iPhone Liquid Glass System).
package com.bishalaryal.lumagallery.ui.elements

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bishalaryal.lumagallery.data.UpdateInfo
import com.bishalaryal.lumagallery.data.Updater
import com.bishalaryal.lumagallery.ui.theme.DesignTokens
import com.bishalaryal.lumagallery.ui.theme.LocalLumaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class UpdatePhase {
    Idle, Downloading, Error, NeedsPermission, AwaitingPermission,
}

/**
 * Fixed-size translucent liquid-glass update card (DESIGN.md 6.25).
 * A Dialog is a separate window, so per the locked glass topology it uses
 * the translucent glass-look (glassSurface with no backdrop, FallbackAlpha)
 * and never drawBackdrop. Feature bullets from the release notes page
 * 4-per-page in a HorizontalPager with dots. Update now downloads the APK
 * in-app with progress, verifies its size, then opens the system installer.
 */
@Composable
fun UpdateCard(
    info: UpdateInfo,
    currentVersion: String,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalLumaColors.current
    val scope = rememberCoroutineScope()

    var phase by remember(info.version) { mutableStateOf(UpdatePhase.Idle) }
    var progress by remember(info.version) { mutableFloatStateOf(0f) }
    var progressText by remember(info.version) { mutableStateOf("") }
    var errorText by remember(info.version) { mutableStateOf("") }
    var downloadedApk by remember(info.version) { mutableStateOf<File?>(null) }

    val bullets = info.bullets.ifEmpty {
        listOf("A new version of Luma Gallery is ready to install.")
    }
    val pages = bullets.chunked(4)
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val hasApk = info.downloadUrl != null

    fun startInstall(apk: File) {
        if (Updater.installApk(context, apk)) {
            onClose()
        } else {
            phase = UpdatePhase.NeedsPermission
        }
    }

    fun startDownload() {
        phase = UpdatePhase.Downloading
        progress = 0f
        progressText = "Downloading…"
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.downloadApk(context, info) { done, total ->
                        if (total > 0) {
                            progress = (done.toFloat() / total).coerceIn(0f, 1f)
                            progressText = "Downloading… ${(progress * 100).toInt()}% " +
                                "(${formatMb(done)} of ${formatMb(total)})"
                        } else {
                            progressText = "Downloading… ${formatMb(done)}"
                        }
                    }
                }
                downloadedApk = apk
                progress = 1f
                progressText = "Download complete. Opening installer…"
                startInstall(apk)
            } catch (e: Exception) {
                errorText = e.message ?: "Download failed. Check your connection and retry."
                phase = UpdatePhase.Error
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (phase != UpdatePhase.Downloading) onLater()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = DesignTokens.Space.Md)
                .widthIn(max = DesignTokens.Size.UpdateCardWidth)
                .fillMaxWidth()
                .heightIn(max = DesignTokens.Size.UpdateCardHeight)
                .height(DesignTokens.Size.UpdateCardHeight)
                .glassSurface(null, RoundedCornerShape(DesignTokens.Radius.Sheet))
                .padding(DesignTokens.Space.Lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp)
                        .clip(RoundedCornerShape(DesignTokens.Radius.Xs))
                        .background(
                            colors.accent.copy(alpha = 0.14f),
                            RoundedCornerShape(DesignTokens.Radius.Xs),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Update, contentDescription = null,
                        tint = colors.accent, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(DesignTokens.Space.Sm))
                Column {
                    Text(
                        "Update available",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                    )
                    Text(
                        "Luma Gallery ${info.version} is ready " +
                            "(you have $currentVersion)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(DesignTokens.Space.Md))
            Text(
                "What's new",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(DesignTokens.Space.Xs))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().height(DesignTokens.Size.UpdatePagerHeight),
            ) { page ->
                Column(
                    Modifier.fillMaxWidth().padding(end = DesignTokens.Space.Xs),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space.Sm),
                ) {
                    pages[page].forEach { bullet ->
                        Row {
                            Icon(
                                Icons.Filled.Check, contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(DesignTokens.Space.Xs))
                            Text(
                                bullet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Page dots (fixed height so the card never resizes)
            Row(
                Modifier.fillMaxWidth().height(DesignTokens.Space.Lg),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (pages.size > 1) {
                    pages.indices.forEach { index ->
                        val selected = pagerState.currentPage == index
                        Box(
                            Modifier
                                .padding(horizontal = 3.dp)
                                .size(if (selected) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) colors.accent
                                    else colors.onSurfaceMuted.copy(alpha = 0.4f),
                                    CircleShape,
                                )
                                .border(0.dp, colors.outline, CircleShape),
                        )
                    }
                }
            }

            // Status area: fixed height, progress / error / permission message
            Column(Modifier.fillMaxWidth().height(64.dp)) {
                when {
                    !hasApk -> Text(
                        "This release has no APK file attached yet, " +
                            "so it cannot be installed from here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.danger,
                    )
                    phase == UpdatePhase.Downloading -> {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(DesignTokens.Radius.Pill)),
                            color = colors.accent,
                            trackColor = colors.onSurfaceMuted.copy(alpha = 0.35f),
                        )
                        Spacer(Modifier.height(DesignTokens.Space.Xs))
                        Text(
                            progressText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceMuted,
                        )
                    }
                    phase == UpdatePhase.Error -> Text(
                        errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.danger,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    phase == UpdatePhase.NeedsPermission ||
                        phase == UpdatePhase.AwaitingPermission -> Text(
                        "Android needs your permission to install updates " +
                            "from Luma Gallery. Allow it in Settings, then " +
                            "come back and tap Install update.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    info.apkSize > 0 -> Text(
                        "Download size: ${formatMb(info.apkSize)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceMuted,
                    )
                }
            }

            val primaryText = when (phase) {
                UpdatePhase.Downloading -> "Downloading…"
                UpdatePhase.Error -> "Retry"
                UpdatePhase.NeedsPermission -> "Open settings"
                UpdatePhase.AwaitingPermission -> "Install update"
                UpdatePhase.Idle -> "Update now"
            }
            GlassButton(
                backdrop = null,
                text = primaryText,
                onClick = {
                    when (phase) {
                        UpdatePhase.NeedsPermission -> {
                            Updater.openInstallPermissionSettings(context)
                            phase = UpdatePhase.AwaitingPermission
                        }
                        UpdatePhase.AwaitingPermission -> {
                            val apk = downloadedApk
                            if (apk != null && apk.exists()) startInstall(apk)
                            else startDownload()
                        }
                        else -> startDownload()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                primary = true,
                enabled = hasApk && phase != UpdatePhase.Downloading,
            )
            Spacer(Modifier.height(DesignTokens.Space.Sm))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space.Sm),
            ) {
                GlassButton(
                    backdrop = null,
                    text = if (phase == UpdatePhase.Error) "Close" else "Later",
                    onClick = { if (phase == UpdatePhase.Error) onClose() else onLater() },
                    modifier = Modifier.weight(1f),
                    enabled = phase != UpdatePhase.Downloading,
                )
                GlassButton(
                    backdrop = null,
                    text = "Skip this version",
                    onClick = onSkip,
                    modifier = Modifier.weight(1f),
                    enabled = phase != UpdatePhase.Downloading,
                )
            }
        }
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
