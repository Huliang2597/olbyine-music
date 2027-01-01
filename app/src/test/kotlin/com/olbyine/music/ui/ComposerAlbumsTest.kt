package com.olbyine.music.ui

import com.olbyine.music.data.Album
import com.olbyine.music.data.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerAlbumsTest {
    private fun track(id: String, album: String, composer: String?) = Track(
        id = id, uri = "content://t/$id", title = "歌$id", artist = "歌手", album = album, durationMs = 200_000L,
        displayName = "$id.flac", mimeType = "audio/flac", sizeBytes = 1L, coverPath = null, lyrics = null, wordLyrics = null,
        translationLyrics = null, romanLyrics = null, lyricsSource = null, lyricsFormat = null, lyricsConfidence = null,
        lyricsInstrumental = false, lyricsLookupAt = 0L, lyricsLookupStatus = null, favorite = false, addedAt = 0L, composer = composer,
    )

    private fun album(title: String, year: Int, vararg tracks: Track) = Album(title, title, "歌手", year, tracks.toList())

    @Test
    fun `只列出写过歌的专辑，新的在前，没专辑名的不算`() {
        val a = track("1", "旧专辑", "梶浦由记")
        val b = track("2", "新专辑", "梶浦由记")
        val other = track("3", "新专辑", "别人")
        val loose = track("4", "未知专辑", "梶浦由记")
        val unrelated = track("5", "别人的专辑", "别人")
        val composer = buildComposers(listOf(a, b, other, loose, unrelated)).single { it.name == "梶浦由记" }
        val albums = listOf(
            album("旧专辑", 2010, a), album("新专辑", 2021, b, other), album("未知专辑", 0, loose), album("别人的专辑", 2023, unrelated),
        )
        assertEquals(3, composer.tracks.size)
        assertEquals(listOf("新专辑", "旧专辑"), composerAlbumsOf(composer, albums).map { it.title })
    }
}
