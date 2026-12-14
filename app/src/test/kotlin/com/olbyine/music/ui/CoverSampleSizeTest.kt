package com.olbyine.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverSampleSizeTest {
    @Test
    fun keepsSourceWhenAlreadyCloseToTarget() {
        assertEquals(1, coverSampleSize(800, 800, 768))
    }

    @Test
    fun neverDecodesBelowTarget() {
        val sample = coverSampleSize(1600, 1080, 1280)
        assertEquals(1, sample)
    }

    @Test
    fun halvesWhenFarLargerThanTarget() {
        assertEquals(2, coverSampleSize(3000, 3000, 1024))
    }

    @Test
    fun keepsSampleWhenSecondHalfWouldUndershoot() {
        assertEquals(1, coverSampleSize(1000, 1000, 1024))
    }

    @Test
    fun guardsInvalidInput() {
        assertEquals(1, coverSampleSize(0, 800, 768))
        assertEquals(1, coverSampleSize(800, 800, 0))
    }
}