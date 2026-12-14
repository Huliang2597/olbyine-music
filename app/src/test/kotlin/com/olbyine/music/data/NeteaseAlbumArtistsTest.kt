package com.olbyine.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseAlbumArtistsTest {
    @Test
    fun keepsEveryArtistInProviderOrder() {
        val album = JSONObject("""{"artist":{"id":7,"name":"Main"},"artists":[{"id":7,"name":"Main"},{"id":8,"name":"Second"},{"id":9,"name":"Third"}]}""")
        assertEquals(listOf(7L to "Main", 8L to "Second", 9L to "Third"), NeteaseAlbumArtists.parse(album))
    }

    @Test
    fun keepsNamedArtistsWithoutProviderIdsAsSeparateChoices() {
        val album = JSONObject("""{"artists":[{"id":0,"name":"Label"},{"id":0,"name":"Guest"},{"id":7,"name":"Main"}]}""")
        assertEquals(listOf(0L to "Label", 0L to "Guest", 7L to "Main"), NeteaseAlbumArtists.parse(album))
    }

    @Test
    fun removesRepeatedIdentitiesWithoutCombiningDistinctArtists() {
        val album = JSONObject("""{"artists":[{"id":7,"name":"Main"},{"id":7,"name":"Alias"},{"id":8,"name":"Main"},{"id":0,"name":" Guest "},{"id":0,"name":"guest"}]}""")
        assertEquals(listOf(7L to "Main", 8L to "Main", 0L to "Guest"), NeteaseAlbumArtists.parse(album))
    }

    @Test
    fun usesPrimaryArtistWhenFullArrayIsMissingOrEmpty() {
        val album = JSONObject("""{"artist":{"id":7,"name":" Main "}}""")
        assertEquals(listOf(7L to "Main"), NeteaseAlbumArtists.parse(album))
        album.put("artists", org.json.JSONArray())
        assertEquals(listOf(7L to "Main"), NeteaseAlbumArtists.parse(album))
    }

    @Test
    fun rejectsEmptyNamesAndFallsBackToValidPrimaryArtist() {
        val album = JSONObject("""{"artist":{"id":7,"name":"Main"},"artists":[{"id":8,"name":" "},{"id":9,"name":null}]}""")
        assertEquals(listOf(7L to "Main"), NeteaseAlbumArtists.parse(album))
    }

    @Test
    fun absentArtistInformationProducesNoFabricatedChoices() {
        assertTrue(NeteaseAlbumArtists.parse(JSONObject()).isEmpty())
    }
}
