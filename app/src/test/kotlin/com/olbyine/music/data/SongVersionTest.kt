package com.olbyine.music.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongVersionTest {
    private fun same(a: String, b: String, first: Long = 0, second: Long = 0) = SongVersion.sameRecording(a, first, b, second)

    @Test fun instrumentalIsNotTheOriginal() {
        assertFalse(same("SETSUNA", "SETSUNA (Inst.Ver)"))
        assertFalse(same("SETSUNA", "SETSUNA (Inst.Ver)", 194_000, 194_090))
        assertFalse(same("晴天", "晴天（伴奏）"))
        assertTrue(same("SETSUNA (Instrumental)", "SETSUNA (Inst.Ver)"))
    }

    @Test fun otherVersionsAreKeptApart() {
        listOf("Live", "现场版", "DJ小明版", "A Remix", "Acoustic Version", "Sped Up", "Japanese Ver.", "TV Size", "粤语版").forEach {
            assertFalse(it, same("Song", "Song ($it)"))
        }
        assertFalse(same("Song (A Remix)", "Song (B Remix)"))
        assertTrue(same("Song (Live)", "Song（Live版）"))
        assertTrue(same("Song (Live at Wembley)", "Song (Live)"))
    }

    @Test fun harmlessNotesStillMatch() {
        listOf("feat. Someone", "with 유림", "电视剧《某某》主题曲", "Remastered 2011", "Album Version", "Original Mix", "Explicit").forEach {
            assertTrue(it, same("Song", "Song ($it)", 200_000, 201_500))
        }
        assertTrue(same("Song (feat. DJ Someone)", "Song"))
        assertTrue(SongVersion.of("Song (Alive)").isEmpty())
    }

    @Test fun farApartDurationsAreDifferentRecordings() {
        assertFalse(same("Song", "Song", 194_000, 301_000))
        assertTrue(same("Song", "Song", 194_000, 197_000))
        assertTrue(same("Song", "Song", 0, 197_000))
    }
}
