package com.olbyine.music.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlayerTransitionTest {
    private val mini = Rect(44f, 2130f, 182f, 2268f)
    private val full = Rect(82f, 604f, 998f, 1520f)

    @Test
    fun artworkUsesMeasuredEndpoints() {
        assertEquals(mini, playerArtworkRect(0f, mini, full))
        assertEquals(full, playerArtworkRect(1f, mini, full))
    }

    @Test
    fun artworkMatchesReferenceMotionSamples() {
        val samples = listOf(
            .096f to Rect(84f, 1984f, 364f, 2264f),
            .173f to Rect(108f, 1876f, 492f, 2260f),
            .277f to Rect(124f, 1732f, 632f, 2244f),
            .418f to Rect(132f, 1544f, 784f, 2196f),
            .603f to Rect(116f, 1288f, 912f, 2084f),
            .772f to Rect(98f, 1028f, 974f, 1904f),
        )
        samples.forEach { (progress, expected) ->
            val actual = playerArtworkRect(progress, mini, full)
            assertEquals(expected.left, actual.left, 6f)
            assertEquals(expected.top, actual.top, 6f)
            assertEquals(expected.right, actual.right, 6f)
            assertEquals(expected.bottom, actual.bottom, 6f)
        }
    }

    @Test
    fun artworkHasNoThresholdJumpOrOvershoot() {
        var previous = mini
        for (step in 1..1000) {
            val current = playerArtworkRect(step / 1000f, mini, full)
            assertTrue(current.width >= previous.width)
            assertTrue(current.width <= full.width)
            assertTrue(current.top <= previous.top)
            assertTrue(abs(current.left - previous.left) < 2f)
            assertTrue(abs(current.top - previous.top) < 4f)
            assertTrue(current.bottom <= previous.bottom)
            previous = current
        }
    }

    @Test
    fun fastDragKeepsTravelBeforeTheFirstDeliveredMove() {
        val travel = 1553f
        assertEquals(0f, playerSheetDragProgress(1f, 1640f, 18f, travel), 0f)
        assertEquals(1f - 300f / travel, playerSheetDragProgress(1f, 318f, 18f, travel), .00001f)
        assertEquals(1f, playerSheetDragProgress(1f, 0f, 18f, travel), 0f)
    }

    @Test
    fun miniContentIsOpaqueWhileHoldingAtCollapsedEndpoint() {
        assertEquals(1f, playerMiniAlpha(0f), 0f)
        assertEquals(0f, playerMiniAlpha(1f), 0f)
        assertTrue(playerMiniAlpha(.05f) > .8f)
        assertEquals(0f, playerMiniAlpha(.35f), 0f)
    }

    @Test
    fun fullContentAppearsAfterArtworkHasExpanded() {
        assertEquals(0f, playerContentAlpha(.4f), 0f)
        assertTrue(playerArtworkRect(.4f, mini, full).width > full.width * .6f)
        assertTrue(playerContentAlpha(.7f) > .5f)
        assertEquals(1f, playerContentAlpha(1f), 0f)
    }
}
