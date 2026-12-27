package com.arybishal.filespace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Liquid Glass config/token logic (v0.2.0). */
class GlassTest {
    @Test fun kitTokensUnchanged() {
        assertEquals(0.62f, GlassTokens.SurfaceAlpha, 0f)
        assertEquals(0.94f, GlassTokens.FallbackAlpha, 0f)
        assertEquals(0.96f, GlassTokens.CardAlpha, 0f)
        assertEquals(0.92f, GlassTokens.PanelAlpha, 0f)
        assertEquals(0.94f, GlassTokens.ChipAlpha, 0f)
        assertEquals(0.97f, GlassTokens.DialogAlpha, 0f)
        // v0.2.1: sheets/dialogs/cards/chips near-opaque, never see-through text.
        assertTrue(GlassTokens.DialogAlpha >= 0.95f)
        assertTrue(GlassTokens.CardAlpha >= 0.95f)
        assertTrue(GlassTokens.PanelAlpha >= 0.90f)
        assertTrue(GlassTokens.ChipAlpha >= 0.90f)
        assertTrue(GlassTokens.FallbackAlpha >= 0.90f)
        assertEquals(0.35f, GlassTokens.HighlightAlpha, 0f)
        assertEquals(0.55f, GlassTokens.BorderAlphaLight, 0f)
        assertEquals(0.22f, GlassTokens.BorderAlphaDark, 0f)
        assertEquals(10f, GlassTokens.BlurRadius.value, 0f)
        assertEquals(24f, GlassTokens.LensHeight.value, 0f)
        assertEquals(36f, GlassTokens.LensAmount.value, 0f)
        assertEquals(31, GlassTokens.MinBlurApi)
        assertEquals(33, GlassTokens.MinLensApi)
    }
    @Test fun intensityClamped() {
        assertEquals(0.4f, clampGlassIntensity(0.1f), 0f)
        assertEquals(1.6f, clampGlassIntensity(3f), 0f)
        assertEquals(1f, clampGlassIntensity(Float.NaN), 0f)
        assertEquals(1.2f, clampGlassIntensity(1.2f), 0f)
    }
    @Test fun realBlurGates() {
        assertTrue(shouldUseRealBlur(31, true, true))
        assertTrue(shouldUseRealBlur(35, true, true))
        assertFalse(shouldUseRealBlur(30, true, true))   // API < 31 tint
        assertFalse(shouldUseRealBlur(35, false, true))  // glass off
        assertFalse(shouldUseRealBlur(35, true, false))  // no backdrop sibling
    }
    @Test fun lensGates() {
        assertTrue(shouldUseLens(33, true, true))
        assertFalse(shouldUseLens(32, true, true))       // blur only
        assertFalse(shouldUseLens(35, false, true))
    }
    @Test fun blurScalesWithIntensity() {
        assertEquals(20f, glassBlurPx(10f, 1f, 2f), 0f)
        assertEquals(32f, glassBlurPx(10f, 1.6f, 2f), 0f)
        assertEquals(8f, glassBlurPx(10f, 0.4f, 2f), 0f)
        assertEquals(32f, glassBlurPx(10f, 99f, 2f), 0f) // clamped
    }
    @Test fun tintAlphaKillSwitch() {
        assertEquals(GlassTokens.CardAlpha, glassTintAlpha(GlassTokens.CardAlpha, true), 0f)
        assertEquals(0.97f, glassTintAlpha(GlassTokens.CardAlpha, false), 0f)
        assertEquals(0.97f, glassTintAlpha(GlassTokens.DialogAlpha, false), 0f)
    }
    @Test fun tabDragMidpoint() {
        assertEquals(0, tabIndexForFraction(0.1f, 2))
        assertEquals(0, tabIndexForFraction(0.49f, 2))
        assertEquals(1, tabIndexForFraction(0.5f, 2))
        assertEquals(1, tabIndexForFraction(1f, 2))
        assertEquals(0, tabIndexForFraction(-1f, 2))
    }
    @Test fun mediaPagerOrder() {
        val items = listOf(
            FsItem("a.jpg", "a.jpg", false), FsItem("b.txt", "b.txt", false),
            FsItem("c.mp4", "c.mp4", false), FsItem("d.png", "d.png", false))
        assertEquals(listOf("a.jpg", "c.mp4", "d.png"),
            mediaItems(items).map { it.name })
    }
}
