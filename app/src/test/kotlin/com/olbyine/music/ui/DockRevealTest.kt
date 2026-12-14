package com.olbyine.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DockRevealTest {
    @Test
    fun expandedDockRetainsItsMeasuredHeight() {
        assertEquals(240, dockVisibleHeight(240, 48, 1f))
    }

    @Test
    fun collapsedDockOnlyReservesItsBottomSafeArea() {
        assertEquals(48, dockVisibleHeight(240, 48, 0f))
    }

    @Test
    fun intermediateRevealReleasesSpaceForTheMiniPlayer() {
        assertEquals(144, dockVisibleHeight(240, 48, .5f))
    }

    @Test
    fun interruptedAnimationCannotExceedItsEndpoints() {
        assertEquals(48, dockVisibleHeight(240, 48, -.5f))
        assertEquals(240, dockVisibleHeight(240, 48, 1.5f))
    }

    @Test
    fun bottomSafeAreaDoesNotEnlargeAShortDock() {
        assertEquals(24, dockVisibleHeight(24, 48, 0f))
        assertEquals(0, dockVisibleHeight(0, 48, .5f))
    }
}
