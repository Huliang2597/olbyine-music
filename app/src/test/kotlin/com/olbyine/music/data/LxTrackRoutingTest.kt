package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LxTrackRoutingTest {
    @Test
    fun sameNeteaseIdMustSwitchRoutesBothWays() {
        assertFalse(LxTrackRouting.sameRoute("ncm:42", "ncm://song/42?lx=1", "ncm:42", "ncm://song/42"))
        assertFalse(LxTrackRouting.sameRoute("ncm:42", "ncm://song/42", "ncm:42", "ncm://song/42?lx=1"))
        assertTrue(LxTrackRouting.sameRoute("ncm:42", "ncm://song/42?lx=1", "ncm:42", "ncm://song/42?lx=1&q=flac&r=12"))
    }

    @Test
    fun localFavoriteIdentitySeparatesWyAndKwWithSameNumber() {
        assertEquals(42L, LxTrackRouting.favoriteId("kw:42", "kw://song/42"))
        assertEquals(-42L, LxTrackRouting.favoriteId("ncm:42", "ncm://song/42?lx=1"))
        assertEquals(null, LxTrackRouting.favoriteId("ncm:42", "ncm://song/42"))
    }

    @Test
    fun playbackSourceModeFallsBackToAuto() {
        assertEquals(LxPlaybackSource.AUTO, LxPlaybackSource.normalize(null))
        assertEquals(LxPlaybackSource.AUTO, LxPlaybackSource.normalize(""))
        assertEquals(LxPlaybackSource.AUTO, LxPlaybackSource.normalize("unknown"))
        assertEquals(LxPlaybackSource.BUILTIN, LxPlaybackSource.normalize(LxPlaybackSource.BUILTIN))
        assertEquals(LxPlaybackSource.CUSTOM, LxPlaybackSource.normalize(LxPlaybackSource.CUSTOM))
    }

    @Test
    fun onlyAnExactQueryFlagSelectsLxNeteaseRoute() {
        assertTrue(LxTrackRouting.isImportedNetease("ncm:42", "ncm://song/42?q=flac&lx=1&r=12"))
        assertFalse(LxTrackRouting.isImportedNetease("ncm:42", "ncm://song/42?other=lx=1"))
        assertFalse(LxTrackRouting.isImportedNetease("ncm:42", "ncm://song/42?lx=10"))
        assertFalse(LxTrackRouting.isImportedNetease("kw:42", "kw://song/42?lx=1"))
    }
}
