package com.olbyine.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LxSongCodecTest {
    private val original = LxEntry("wy", "2721082429", "Oasis", "Wollu", "are you tired?", "02:14", "https://example.org/art.jpg", 276807035)

    @Test
    fun unresolvedEntrySurvivesStorageRoundTrip() {
        val song = original.unmatched("request_failed")
        assertEquals(song, LxSongCodec.decode(JSONObject(LxSongCodec.encode(song).toString())))
    }

    @Test
    fun nativeSourceAndKuwoIdentityDoNotCollide() {
        val native = original.asSong(42).copy(source = "wy")
        val kuwo = KuwoSong(42, "Song", "Artist", "Album", 180000, null)
        assertTrue(native.mediaId != kuwo.mediaId)
        assertTrue(native.storageId != kuwo.storageId)
        assertEquals("ncm:42", native.toTrack().id)
        assertEquals("ncm://song/42?lx=1", native.toTrack().uri)
        assertEquals(native, LxSongCodec.decode(LxSongCodec.encode(native)))
    }

    @Test
    fun resolvedEntryRetainsOriginalIdentity() {
        val song = KuwoSong(123, "Oasis", "Wollu", "Album", 134000, null, original = original)
        assertEquals(song, LxSongCodec.decode(LxSongCodec.encode(song)))
    }

    @Test
    fun oldPositiveSongWithoutOriginalStillLoads() {
        val row = JSONObject().put("id", 9).put("title", "Old").put("artist", "Singer")
        val song = LxSongCodec.decode(row)
        assertNotNull(song)
        assertTrue(song!!.isMatched)
        assertNull(song.original)
    }

    @Test
    fun invalidOldNegativeOrZeroIdsAreRejected() {
        assertNull(LxSongCodec.decode(JSONObject().put("id", -5)))
        assertNull(LxSongCodec.decode(JSONObject().put("id", 0)))
    }

    @Test
    fun exportRetainsSourceOrderAndAllPendingRows() {
        val second = original.copy(songmid = "2637439111", name = "我将追随", singer = "俏佳人乐团")
        val playlist = LxPlaylist("test", "Playlist", listOf(original.unmatched("no_match"), second.unmatched("request_failed")))
        val parsed = LxPlaylistParser.parse(LxCodec.exportJson(playlist).toString()).single()
        assertEquals(listOf(original, second), parsed.entries)
        assertEquals(2, parsed.entries.size)
    }

    @Test
    fun resolvedExportsAlsoUseTheOriginalSourceMetadata() {
        val song = KuwoSong(321, "Other metadata", "Someone", "Other", 130000, null, original = original)
        val playlist = LxPlaylist("test", "Playlist", listOf(song))
        assertEquals(original, LxPlaylistParser.parse(LxCodec.exportJson(playlist).toString()).single().entries.single())
    }
}
