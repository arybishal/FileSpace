package com.arybishal.filespace

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Reference design (user screenshot 2026-12-25, supersedes teal direction):
// white background, black text/icons, grey secondary, light-grey cards.
// No cream/yellowish backgrounds; yellow is folder-icon colour only.
private val LightColors = lightColorScheme(
    primary = Color(0xFF111111), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEEEEF0), onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFF5F6368), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0F0F3), onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = Color(0xFFD64F2A), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFBDCD2), onTertiaryContainer = Color(0xFF5C1E0C),
    background = Color(0xFFFFFFFF), onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFF0F0F3), onSurfaceVariant = Color(0xFF8E939E),
    surfaceContainerLow = Color(0xFFF5F5F7), surfaceContainer = Color(0xFFEEEEF0),
    surfaceContainerHigh = Color(0xFFE6E6EA),
    outline = Color(0xFFB9BDC7), outlineVariant = Color(0xFFE5E5EA),
    error = Color(0xFFB3261E), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFFFFF), onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF2C2C2E), onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFAEAEB2), onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF242426), onSecondaryContainer = Color(0xFFF2F2F7),
    tertiary = Color(0xFFFF9B78), onTertiary = Color(0xFF571E08),
    tertiaryContainer = Color(0xFF7A2E14), onTertiaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF0B0B0D), onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF141416), onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF242426), onSurfaceVariant = Color(0xFF98989F),
    surfaceContainerLow = Color(0xFF1C1C1F), surfaceContainer = Color(0xFF242428),
    surfaceContainerHigh = Color(0xFF2E2E33),
    outline = Color(0xFF636366), outlineVariant = Color(0xFF38383C),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
)

private val AmoledColors = DarkColors.copy(
    background = Color(0xFF000000), onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000), onSurface = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFF101012), surfaceContainer = Color(0xFF17171A),
    surfaceContainerHigh = Color(0xFF202024), outlineVariant = Color(0xFF26262A),
)

val SuccessColor = Color(0xFF1E7A34)
val WarningColor = Color(0xFFC2510F)

fun kindColor(kind: FileKind): Color = when (kind) {
    FileKind.FOLDER -> Color(0xFFFFC531) // reference yellow folder
    FileKind.IMAGE -> Color(0xFF6C4CF1) // reference purple
    FileKind.VIDEO -> Color(0xFF5B5BD6) // reference purple-blue
    FileKind.AUDIO -> Color(0xFFE8322A) // reference red (Music)
    FileKind.PDF -> Color(0xFFC62828)
    FileKind.DOCUMENT -> Color(0xFFF5A623) // reference amber (Docs)
    FileKind.SPREADSHEET -> Color(0xFF2E7D32)
    FileKind.PRESENTATION -> Color(0xFFAD4E00)
    FileKind.ARCHIVE -> Color(0xFF546E7A)
    FileKind.APK -> Color(0xFF1B7A43)
    FileKind.CODE -> Color(0xFF00838F)
    FileKind.TEXT -> Color(0xFFF5A623)
    FileKind.UNKNOWN -> Color(0xFF607D8B)
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
)

@Composable
fun FileSpaceTheme(mode: ThemeMode, amoled: Boolean, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors: ColorScheme = when {
        dark && amoled -> AmoledColors
        dynamicColor && Build.VERSION.SDK_INT >= 31 -> {
            // Dynamic colour replaces primary families only (DESIGN.md);
            // simplest safe approach: use dynamic scheme wholesale when opted in.
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
}
