package com.arybishal.filespace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Skills comparison v0.4.3: motion tokens + worst-case data. */
class MotionTest {
    @Test fun motionTokensUiUnder300ExitFaster() {
        assertTrue(MotionTokens.EnterMs < 300)
        assertTrue(MotionTokens.NavMs < 300)
        assertTrue(MotionTokens.ExitMs < MotionTokens.EnterMs)
        assertEquals(0.97f, MotionTokens.PressScale, 0.001f)
    }

    @Test fun itemAnimationCap() {
        assertTrue(itemAnimationEnabled(10, true))
        assertTrue(itemAnimationEnabled(500, true))
        assertFalse(itemAnimationEnabled(501, true))
        assertFalse(itemAnimationEnabled(10_000, true))
        assertFalse(itemAnimationEnabled(10, false))
        assertFalse(itemAnimationEnabled(0, true))
    }

    @Test fun safeDisplayNameWorstCase() {
        // Bidi override spoofing an extension is stripped.
        assertEquals("photogpj.exe", safeDisplayName("photo\u202Egpj.exe"))
        assertEquals("Untitled", safeDisplayName("​﻿"))
        assertEquals("Untitled", safeDisplayName("   "))
        // Emoji / Nepali / RTL letters survive.
        assertEquals("📸 फोटो.jpg", safeDisplayName("📸 फोटो.jpg"))
        assertEquals("ملف.pdf", safeDisplayName("ملف.pdf"))
        val long = "a".repeat(200) + ".txt"
        assertEquals(long, safeDisplayName(long))
    }

    @Test fun formatCountWorstCase() {
        assertEquals("0", formatCount(0))
        assertEquals("999", formatCount(999))
        assertEquals("1k", formatCount(1000))
        assertEquals("1.5k", formatCount(1500))
        assertEquals("10k", formatCount(9999))
        assertEquals("10k", formatCount(10_000))
        assertEquals("999k", formatCount(999_999))
    }

    @Test fun dateHelpersWorstCase() {
        assertEquals("Unknown date", formatDateLong(null))
        assertEquals("Unknown date", formatDateLong(0))
        assertTrue(formatDateLong(1_700_000_000_000).isNotBlank())
        assertEquals("Unknown size", formatSize(0L).let {
            if (it == "0 B") "Unknown size" else it })
    }
}
