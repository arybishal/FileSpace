package com.arybishal.filespace

import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryParityTest {
    @Test fun rangeForwardAndBackward() {
        val ids = listOf("a", "b", "c", "d", "e")
        assertEquals(setOf("b", "c", "d"), rangeSelectionIds(ids, "b", "d"))
        assertEquals(setOf("b", "c", "d"), rangeSelectionIds(ids, "d", "b"))
        assertEquals(setOf("c"), rangeSelectionIds(ids, "c", "c"))
    }

    @Test fun rangeUnknownAnchorFallsBackToTarget() {
        assertEquals(setOf("x"), rangeSelectionIds(listOf("a"), null, "x"))
        assertEquals(setOf("a"), rangeSelectionIds(listOf("a"), "gone", "a"))
    }

    @Test fun albumNameCannotTraverse() {
        assertEquals("_.._etc", safeAlbumName("/../etc"))
        assertEquals("Camera", safeAlbumName("Camera"))
        assertEquals("FileSpace", safeAlbumName("..."))
        assertEquals("WhatsApp_Images", safeAlbumName("WhatsApp/Images"))
    }
}
