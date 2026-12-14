package com.olbyine.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetZoomPanTest {
    @Test
    fun noPanWhenImageSmallerThanView() {
        assertEquals(0f, clampPanOffset(120f, 1080f, 1000f, 1f), 0.01f)
        assertEquals(0f, clampPanOffset(-800f, 1080f, 1000f, 1f), 0.01f)
    }

    @Test
    fun panLimitedToOverflowAtTwoTimes() {
        val view = 1080f
        val fitted = 1000f
        val limit = (fitted * 2f - view) / 2f
        assertEquals(limit, clampPanOffset(9999f, view, fitted, 2f), 0.01f)
        assertEquals(-limit, clampPanOffset(-9999f, view, fitted, 2f), 0.01f)
        assertEquals(100f, clampPanOffset(100f, view, fitted, 2f), 0.01f)
    }

    @Test
    fun verticalLimitUsesHeight() {
        val view = 1920f
        val fitted = 1080f
        val limit = (fitted * 3f - view) / 2f
        assertEquals(limit, clampPanOffset(5000f, view, fitted, 3f), 0.01f)
        assertEquals(-limit, clampPanOffset(-5000f, view, fitted, 3f), 0.01f)
    }

    @Test
    fun panKeptInsideOverflowWhenExactlyFitted() {
        assertEquals(50f, clampPanOffset(50f, 600f, 600f, 1.4f), 0.01f)
        assertEquals(120f, clampPanOffset(400f, 600f, 600f, 1.4f), 0.01f)
    }
}
