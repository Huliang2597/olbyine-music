package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LxPlaylistUpdateTest {
    private val entry = LxEntry("tx", "fixture", "Song", "Artist", "Album", "03:00", null)

    @Test
    fun duplicateOccurrencesReceiveTheirOwnResult() {
        val pending = entry.unmatched("no_match")
        val first = pending.copy(id = 11, matchFailure = "")
        val second = pending.copy(id = 22, matchFailure = "")
        val result = LxPlaylistUpdates.applyMatches(listOf(pending, pending), listOf(pending, pending), listOf(first, second))
        assertEquals(listOf(11L, 22L), result.map { it.id })
    }

    @Test
    fun retryDoesNotResurrectDeletedRowsOrReplaceNewRows() {
        val pending = entry.unmatched("no_match")
        val other = entry.copy(songmid = "other", name = "Other").unmatched("no_match")
        val matched = pending.copy(id = 11, matchFailure = "")
        val result = LxPlaylistUpdates.applyMatches(listOf(other), listOf(pending), listOf(matched))
        assertEquals(listOf(other), result)
    }

    @Test
    fun retryDoesNotOverwriteAnAlreadyResolvedRow() {
        val pending = entry.unmatched("no_match")
        val existing = pending.copy(id = 22, matchFailure = "")
        val result = LxPlaylistUpdates.applyMatches(listOf(existing), listOf(pending), listOf(pending.copy(id = 11)))
        assertEquals(listOf(existing), result)
    }
}
