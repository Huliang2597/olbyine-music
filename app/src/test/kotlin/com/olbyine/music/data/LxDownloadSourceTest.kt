package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LxDownloadSourceTest {
    private fun entry(source: String, mid: String) = LxEntry(source, mid, "歌", "甲", "专辑", "03:20", null)

    @Test
    fun matchedSongsUseTheirOwnPlatform() {
        assertEquals("kw", LxUrlResolver.scriptSource(entry("kg", "1").asSong(42)))
        assertEquals("wy", LxUrlResolver.scriptSource(entry("wy", "42").asSong(42).copy(source = "wy")))
    }

    @Test
    fun unmatchedSongsOnlyUseIdsThatAreComplete() {
        assertEquals("tx", LxUrlResolver.scriptSource(entry("tx", "003abc").unmatched("no_match")))
        assertEquals("", LxUrlResolver.scriptSource(entry("tx", "").unmatched("no_match")))
        assertEquals("", LxUrlResolver.scriptSource(entry("kg", "1").unmatched("no_match")))
        assertEquals("", LxUrlResolver.scriptSource(entry("mg", "1").unmatched("no_match")))
    }

    @Test
    fun unmatchedSongsKeepSeparateDownloadIds() {
        val first = entry("kg", "1").unmatched("no_match")
        val second = entry("kg", "2").unmatched("no_match")
        assertNotEquals(first.downloadId, second.downloadId)
        assertEquals(first.downloadId, entry("kg", "1").unmatched("request_failed").downloadId)
        assertTrue(first.downloadId != 0L && first.downloadId != Long.MIN_VALUE)
    }
}
