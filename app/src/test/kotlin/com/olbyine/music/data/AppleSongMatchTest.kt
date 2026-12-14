package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleSongMatchTest {
    @Test
    fun requiresArtistForExactTitle() {
        val wrong = appleMatchScore(
            candidateTitle = "怪物",
            candidateArtist = "Sakanaction",
            candidateAlbum = "834.194",
            candidateDuration = 260_000,
            title = "怪物",
            artist = "YOASOBI",
            album = "THE BOOK",
            durationMs = 219_000,
        )
        val right = appleMatchScore(
            candidateTitle = "怪物",
            candidateArtist = "YOASOBI",
            candidateAlbum = "THE BOOK",
            candidateDuration = 219_000,
            title = "怪物",
            artist = "YOASOBI",
            album = "THE BOOK",
            durationMs = 219_000,
        )
        assertTrue(right >= 4.5)
        assertFalse(wrong >= 4.5)
        assertFalse(appleArtistMatches("YOASOBI", "Sakanaction"))
    }

    @Test
    fun artistMatchIsSymmetricOnContains() {
        assertTrue(appleArtistMatches("YOASOBI", "YOASOBI feat. someone"))
        assertTrue(appleArtistMatches("Taylor Swift", "Taylor Swift"))
        assertFalse(appleArtistMatches("", "YOASOBI"))
        assertFalse(appleArtistMatches("AB", "ABCD"))
    }

    @Test
    fun durationGateRejectsFarOffCandidates() {
        assertTrue(appleDurationClose(219_000, 221_000))
        assertFalse(appleDurationClose(219_000, 300_000))
        assertTrue(appleDurationClose(0, 300_000))
    }

    @Test
    fun partiallyMatchingTitleIsNotEnough() {
        val score = appleMatchScore(
            candidateTitle = "怪物 (feat. 初音ミク)",
            candidateArtist = "Somebody",
            candidateAlbum = "Other",
            candidateDuration = 219_000,
            title = "怪物",
            artist = "YOASOBI",
            album = "THE BOOK",
            durationMs = 219_000,
        )
        assertTrue(score < 4.5)
    }

    @Test
    fun normalizedExactTitleAwardsFullCredit() {
        val score = appleMatchScore(
            candidateTitle = "Love Story",
            candidateArtist = "Taylor Swift",
            candidateAlbum = "Fearless",
            candidateDuration = 235_000,
            title = "Love Story",
            artist = "Taylor Swift",
            album = "Fearless",
            durationMs = 235_000,
        )
        assertEquals(7.0, score, 0.001)
    }
}