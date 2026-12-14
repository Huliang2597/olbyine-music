package com.olbyine.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class NeteaseAlbumLayoutTest {
    private fun song(title: String, disc: String = "") = NeteaseSong(
        id = title.hashCode().toLong(),
        title = title,
        artists = listOf("Artist"),
        album = "Album",
        durationMs = 1000,
        coverUrl = null,
        unavailable = false,
        disc = disc,
    )

    private fun titles(entries: List<NeteaseAlbumEntry>) = entries.map { entry ->
        when (entry) {
            is NeteaseAlbumEntry.Header -> "H:${entry.title}"
            is NeteaseAlbumEntry.Track -> "${entry.number}:${entry.song.title}"
        }
    }

    @Test
    fun keepsProviderDiscNamesWithoutUsingUnreliableTrackNumbers() {
        assertEquals("以物喜", NeteaseAlbumLayout.disc(JSONObject("""{"cd":"以物喜","no":4}""")))
        assertEquals("非己悲", NeteaseAlbumLayout.disc(JSONObject("""{"cd":"非己悲","no":1}""")))
        assertEquals("", NeteaseAlbumLayout.disc(JSONObject("""{"cd":null}""")))
        assertEquals("", NeteaseAlbumLayout.disc(JSONObject("""{"cd":" null "}""")))
    }

    @Test
    fun startsEveryDiscWithItsOwnNumberAndHeader() {
        val entries = NeteaseAlbumLayout.entries(
            listOf(song("a", "以物喜"), song("b", "以物喜"), song("c", "非己悲"), song("d", "非己悲")),
        )
        assertEquals(listOf("H:Disc 以物喜", "1:a", "2:b", "H:Disc 非己悲", "1:c", "2:d"), titles(entries))
        assertEquals(listOf(0, 1, 2, 3), entries.filterIsInstance<NeteaseAlbumEntry.Track>().map { it.index })
    }

    @Test
    fun splitsWorksInAlbumOrderAndReopensAWorkThatReturnsLater() {
        val entries = NeteaseAlbumLayout.entries(
            listOf(
                song("18 Morceaux, Op.72, TH.151:5. Méditation"),
                song("6 Pieces, Op.51, TH.143:2. Polka peu dansante"),
                song("Aveu passionné in E Minor, TH.148"),
                song("18 Morceaux, Op.72, TH.151:3. Tendres reproches"),
                song("18 Morceaux, Op.72, TH.151:2. Berceuse"),
                song("The Seasons, Op.37b:1. January: By The Fireside"),
            ),
        )
        assertEquals(
            listOf(
                "H:18 Morceaux, Op.72, TH.151", "1:18 Morceaux, Op.72, TH.151:5. Méditation",
                "H:6 Pieces, Op.51, TH.143", "2:6 Pieces, Op.51, TH.143:2. Polka peu dansante",
                "3:Aveu passionné in E Minor, TH.148",
                "H:18 Morceaux, Op.72, TH.151", "4:18 Morceaux, Op.72, TH.151:3. Tendres reproches",
                "5:18 Morceaux, Op.72, TH.151:2. Berceuse",
                "H:The Seasons, Op.37b", "6:The Seasons, Op.37b:1. January: By The Fireside",
            ),
            titles(entries),
        )
    }

    @Test
    fun keepsPlainAlbumsUnchangedAndIgnoresDecimalVersions() {
        val entries = NeteaseAlbumLayout.entries(listOf(song("Song 2.0 Version"), song("Another"), song("Third")))
        assertEquals(listOf("1:Song 2.0 Version", "2:Another", "3:Third"), titles(entries))
    }

    @Test
    fun readsWorkNumbersWithoutInventingMissingOnes() {
        assertEquals(NeteaseAlbumWork("The Seasons, Op.37b", 1, "January: By The Fireside"), NeteaseAlbumLayout.work("The Seasons, Op.37b:1. January: By The Fireside"))
        assertEquals(null, NeteaseAlbumLayout.work("Aveu passionné in E Minor, TH.148"))
        assertEquals(null, NeteaseAlbumLayout.work("牯岭街六丶0柒分の日常（intro）"))
    }
}
