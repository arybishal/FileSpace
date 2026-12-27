// LiquidGlassKit v2 resource (2026-12-27) — rename the package below to your app package.
// See ../LIQUID-GLASS.md (iPhone Liquid Glass System).
package com.bishalaryal.lumagallery.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * SINGLE SOURCE OF TRUTH for every design token in Luma Gallery.
 * Mirrored 1:1 in DESIGN.md at the project root. Screens must consume
 * these tokens and the elements in ui/elements — never hard-code
 * colors, sizes or glass values in a screen.
 * Change rule: only with Bishal's explicit approval; update DESIGN.md
 * and this file in the same change, with a dated DESIGN.md changelog entry.
 */
object DesignTokens {

    // ---- Accent choices (user-customizable, persisted) ----
    val AccentOptions: List<Pair<String, Color>> = listOf(
        "iOS Blue" to Color(0xFF0A84FF),
        "Teal" to Color(0xFF0FB5A8),
        "Violet" to Color(0xFF7D5CFF),
        "Rose" to Color(0xFFFF4D7E),
        "Amber" to Color(0xFFFF9F0A),
        "Green" to Color(0xFF30C453),
    )

    // ---- Semantic colors ----
    object Light {
        val Background = Color(0xFFF2F2F7)          // iOS grouped background
        val Surface = Color(0xFFFFFFFF)
        val SurfaceTranslucent = Color(0xFFFFFFFF)  // alpha applied per element
        val OnSurface = Color(0xFF111114)
        val OnSurfaceMuted = Color(0xFF6E6E76)
        val Outline = Color(0x1F000000)
        val GlassSurface = Color(0xFFFAFAFA)        // alpha = GlassSurfaceAlpha
        val GlassBorder = Color(0xFFFFFFFF)         // alpha 0.55
        val Danger = Color(0xFFFF3B30)
        val TabUnselected = Color(0xFF1C1C1E)  // v2: readable over bright/busy under glass, never washed grey  // readable over dark photos under glass (v0.1.1)
        val ViewerBackground = Color(0xFFFFFFFF)  // iPhone Photos clean white (Bishal reference)
        val Scrim = Color(0xFF000000)
    }
    object Dark {
        val Background = Color(0xFF000000)
        val Surface = Color(0xFF1C1C1E)
        val SurfaceTranslucent = Color(0xFF1C1C1E)
        val OnSurface = Color(0xFFFFFFFF)
        val OnSurfaceMuted = Color(0xFF98989F)
        val Outline = Color(0x29FFFFFF)
        val GlassSurface = Color(0xFF121212)        // alpha = GlassSurfaceAlpha
        val GlassBorder = Color(0xFFFFFFFF)         // alpha 0.22
        val Danger = Color(0xFFFF453A)
        val TabUnselected = Color(0xFFF2F2F7)  // v2: readable over dark/busy under glass
        val ViewerBackground = Color(0xFF000000)
        val Scrim = Color(0xFF000000)
    }

    // ---- Liquid glass v2 (2026-12-27) — see LIQUID-GLASS.md rules R1-R14 ----
    object Glass {
        const val KitVersion = "2.0.0"
        const val SurfaceAlpha = 0.42f        // onDrawSurface rect alpha (light/dark)
        const val FallbackAlpha = 0.82f       // plain translucent fallback (readable)
        const val CardAlpha = 0.88f           // v2 single-surface cards: near-opaque tint, NO inner white rect
        const val PanelAlpha = 0.86f          // panels/tab tint without backdrop
        const val ChipAlpha = 0.82f           // chips/headers/search: readable, single surface
        const val DialogAlpha = 0.94f         // v2 sheets/dialogs/menus/popups near-opaque (min 0.90)
        const val SheetAlpha = 0.94f
        const val ScrimAlpha = 0.32f          // sheet/dialog scrim; content behind never readable through sheet
        const val HighlightAlpha = 0.45f      // specular top/rim highlight (lens edge)
        const val RimAlphaLight = 0.65f       // water-lens rim, light
        const val RimAlphaDark = 0.35f        // water-lens rim, dark
        const val SelectedAlpha = 0.22f       // clean selected pill tint (never grey blob)
        // Depth = border + alpha + rim, NOT shadow (shadow = grey frame + white band defect).
        val BarShadow = 0.dp
        val CardShadow = 0.dp
        const val BorderAlphaLight = 0.55f
        const val BorderAlphaDark = 0.22f
        val BlurRadius = 10.dp
        // R1 visible water lens: bend must show at corners/edges over text/photo.
        val LensHeight = 24.dp                // refractionHeight (v2 stronger)
        val LensAmount = 36.dp                // refractionAmount (v2 stronger)
        val ButtonBlurRadius = 4.dp
        val ButtonLensHeight = 16.dp
        val ButtonLensAmount = 30.dp
        const val MinBlurApi = 31
        const val MinLensApi = 33
        // Drag-slide tab pill / segmented (R2)
        const val DragSpringDamping = 0.78f
        const val DragSpringStiffness = 420f
        // Translucent iPhone glass toggle (R13)
        val ToggleWidth = 56.dp
        val ToggleHeight = 34.dp
        val ToggleThumb = 30.dp
        const val ToggleOnAlpha = 0.62f       // translucent green/accent track
        const val ToggleOffAlpha = 0.34f      // translucent neutral track
        const val ToggleThumbAlpha = 0.94f    // glass thumb, specular rim
    }

    // ---- Spacing (4dp rhythm) ----
    object Space {
        val Xxs = 4.dp; val Xs = 8.dp; val Sm = 12.dp; val Md = 16.dp
        val Lg = 20.dp; val Xl = 24.dp; val Xxl = 32.dp
        val ScreenPadding = 16.dp
        val GridGap = 3.dp
        val BottomBarClearance = 168.dp       // nav 64 + margin 14 + gesture inset + gap; v0.1.3: More Tools still hid behind nav on Bishal's phone at 128
        val TopBarClearance = 76.dp
    }

    // ---- Radius ----
    object Radius {
        val Xs = 10.dp; val Sm = 14.dp; val Md = 20.dp; val Lg = 26.dp
        val Card = 22.dp; val Sheet = 28.dp; val Pill = 999.dp
        val Thumb = 4.dp                      // timeline thumbnails (near-square, iOS-like)
        val AlbumCover = 20.dp
    }

    // ---- Element sizes ----
    object Size {
        val BottomBarHeight = 64.dp
        val BottomBarMarginH = 20.dp
        val BottomBarMarginBottom = 14.dp
        val TopBarHeight = 56.dp
        val IconButton = 48.dp                // min touch target
        val GlassIconButton = 48.dp
        val TabIcon = 24.dp
        val RowIcon = 24.dp
        val SettingRowMinHeight = 50.dp  // v0.1.3 minimalist compact rows
        val PinnedCardHeight = 76.dp
        val SelectionBadge = 26.dp
        val DurationBadgeHeight = 20.dp
        val UpdateCardWidth = 340.dp          // fixed-size update card (v0.1.2, DESIGN.md 6.25)
        val UpdateCardHeight = 480.dp
        val UpdatePagerHeight = 176.dp        // 4 feature bullets per page
    }

    // ---- Motion ----
    object Motion {
        const val FastMs = 160
        const val StandardMs = 260
        const val SlowMs = 380
    }
}

data class LumaColors(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color,
    val outline: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val danger: Color,
    val tabUnselected: Color,
    val viewerBackground: Color,
    val accent: Color,
)

val LocalLumaColors = staticCompositionLocalOf<LumaColors> {
    error("LumaColors not provided")
}

@Composable
fun lumaColors(dark: Boolean, accent: Color): LumaColors = if (dark) LumaColors(
    dark = true,
    background = DesignTokens.Dark.Background,
    surface = DesignTokens.Dark.Surface,
    onSurface = DesignTokens.Dark.OnSurface,
    onSurfaceMuted = DesignTokens.Dark.OnSurfaceMuted,
    outline = DesignTokens.Dark.Outline,
    glassSurface = DesignTokens.Dark.GlassSurface,
    glassBorder = DesignTokens.Dark.GlassBorder.copy(alpha = DesignTokens.Glass.BorderAlphaDark),
    danger = DesignTokens.Dark.Danger,
    tabUnselected = DesignTokens.Dark.TabUnselected,
    viewerBackground = DesignTokens.Dark.ViewerBackground,
    accent = accent,
) else LumaColors(
    dark = false,
    background = DesignTokens.Light.Background,
    surface = DesignTokens.Light.Surface,
    onSurface = DesignTokens.Light.OnSurface,
    onSurfaceMuted = DesignTokens.Light.OnSurfaceMuted,
    outline = DesignTokens.Light.Outline,
    glassSurface = DesignTokens.Light.GlassSurface,
    glassBorder = DesignTokens.Light.GlassBorder.copy(alpha = DesignTokens.Glass.BorderAlphaLight),
    danger = DesignTokens.Light.Danger,
    tabUnselected = DesignTokens.Light.TabUnselected,
    viewerBackground = DesignTokens.Light.ViewerBackground,
    accent = accent,
)

private val LumaTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),  // v0.1.3 lighter
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),  // v0.1.3 lighter
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),  // v0.1.3 lighter
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun LumaTheme(
    themeMode: String, // system | light | dark
    accent: Color,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val colors = lumaColors(dark, accent)
    val scheme = if (dark) darkColorScheme(
        primary = accent, background = colors.background,
        surface = colors.glassSurface.copy(alpha = DesignTokens.Glass.DialogAlpha),
        surfaceContainer = colors.glassSurface.copy(alpha = DesignTokens.Glass.DialogAlpha),
        surfaceContainerHigh = colors.glassSurface.copy(alpha = DesignTokens.Glass.DialogAlpha),
        onBackground = colors.onSurface, onSurface = colors.onSurface,
        onSurfaceVariant = colors.onSurfaceMuted, outline = colors.outline,
        error = colors.danger,
    ) else lightColorScheme(
        primary = accent, background = colors.background,
        surface = colors.glassSurface.copy(alpha = DesignTokens.Glass.DialogAlpha),
        surfaceContainer = colors.glassSurface.copy(alpha = DesignTokens.Glass.DialogAlpha),
        surfaceContainerHigh = colors.glassSurface.copy(alpha = DesignTokens.Glass.DialogAlpha),
        onBackground = colors.onSurface, onSurface = colors.onSurface,
        onSurfaceVariant = colors.onSurfaceMuted, outline = colors.outline,
        error = colors.danger,
    )
    CompositionLocalProvider(LocalLumaColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = LumaTypography, content = content)
    }
}
