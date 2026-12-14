package com.olbyine.music.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LxPlaylistImportTest {
    private fun source(name: String = "Song", singer: String = "Artist", id: String = "42") =
        LxEntry("tx", id, name, singer, "Album", "03:00", null)

    @Test
    fun failedMatchesKeepEveryOccurrenceAndOrder() = runBlocking {
        val input = listOf(source("First"), source("Second"), source("First"))
        val result = LxPlaylistMatcher({ _, _ -> emptyList() }).match(input)
        assertEquals(input.size, result.size)
        assertEquals(input.map { it.name }, result.map { it.title })
        assertEquals(input, result.map { it.original })
        assertTrue(result.all { !it.isMatched })
    }

    @Test
    fun transientFailureIsRetried() = runBlocking {
        var calls = 0
        val result = LxPlaylistMatcher({ _, _ ->
            calls++
            if (calls == 1) throw java.io.IOException("temporary")
            listOf(KuwoSong(99, "Song", "Artist", "Album", 180000, null))
        }).match(listOf(source()))
        assertEquals(2, calls)
        assertEquals(99L, result.single().id)
    }

    @Test
    fun duplicateQueriesShareOneRequestButKeepBothRows() = runBlocking {
        var calls = 0
        val a = source(id = "1")
        val b = source(id = "2")
        val result = LxPlaylistMatcher({ _, _ ->
            calls++
            kotlinx.coroutines.delay(10)
            listOf(KuwoSong(99, "Song", "Artist", "Album", 180000, null))
        }).match(listOf(a, b, a))
        assertEquals(1, calls)
        assertEquals(listOf(a, b, a), result.map { it.original })
        assertEquals(listOf(99L, 99L, 99L), result.map { it.id })
    }

    @Test
    fun fallsBackToLeadArtistQuery() = runBlocking {
        val input = source(singer = "Artist、Guest")
        val queries = mutableListOf<String>()
        val result = LxPlaylistMatcher({ query, _ ->
            queries += query
            if (query == "Song Artist") listOf(KuwoSong(88, "Song", "Artist & Guest", "Album", 180000, null)) else emptyList()
        }).match(listOf(input))
        assertEquals(88L, result.single().id)
        assertTrue(queries.contains("Song Artist"))
    }

    @Test
    fun unrelatedFirstHitDoesNotBecomeAMatch() = runBlocking {
        val result = LxPlaylistMatcher({ _, _ -> listOf(KuwoSong(99, "Unrelated", "Someone", "Album", 180000, null)) })
            .match(listOf(source()))
        assertFalse(result.single().isMatched)
        assertEquals("no_match", result.single().matchFailure)
    }

    @Test
    fun prefersCorrectAlbumAndDuration() {
        val entry = source()
        val wrong = KuwoSong(1, "Song", "Artist", "Other", 240000, null)
        val right = KuwoSong(2, "Song", "Artist", "Album", 180000, null)
        assertEquals(2L, LxPlaylistMatcher.bestMatch(entry, listOf(wrong, right))?.id)
    }

    @Test
    fun workersStayBoundedWithoutWaitingForWholeChunks() = runBlocking {
        val active = java.util.concurrent.atomic.AtomicInteger()
        val maximum = java.util.concurrent.atomic.AtomicInteger()
        val finished = mutableListOf<String>()
        val progress = mutableListOf<Int>()
        val entries = (0 until 20).map { source(name = "Song$it", id = "$it") }
        val result = LxPlaylistMatcher({ query, _ ->
            val count = active.incrementAndGet()
            maximum.updateAndGet { old -> maxOf(old, count) }
            val name = query.substringBefore(' ')
            kotlinx.coroutines.delay(if (name == "Song0") 100 else 5)
            active.decrementAndGet()
            finished += name
            listOf(KuwoSong(name.removePrefix("Song").toLong() + 1, name, "Artist", "Album", 180000, null))
        }, parallelism = 4).match(entries) { completed, _ -> progress += completed }
        assertTrue(maximum.get() in 2..4)
        assertTrue(finished.indexOf("Song4") < finished.indexOf("Song0"))
        assertEquals(entries.map { it.name }, result.map { it.title })
        assertEquals((1..20).toList(), progress)
    }

    @Test
    fun knownMatchesAndNativeKuwoIdsNeedNoSearch() = runBlocking {
        val entry = source()
        val stored = KuwoSong(77, "Song", "Artist", "Album", 180000, null, original = entry)
        var calls = 0
        val result = LxPlaylistMatcher({ _, _ -> calls++; emptyList() }, cachedMatches = mapOf(entry to stored))
            .match(listOf(entry, entry.copy(source = "kw", songmid = "88")))
        assertEquals(0, calls)
        assertEquals(listOf(77L, 88L), result.map { it.id })
    }

    @Test
    fun cancellationIsNotSwallowedAsUnmatched() = runBlocking {
        var cancelled = false
        try {
            LxPlaylistMatcher({ _, _ -> throw kotlinx.coroutines.CancellationException("cancel") }).match(listOf(source()))
        } catch (error: kotlinx.coroutines.CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun nativeNeteaseIdsKeepEveryOriginalTrackWithoutNetwork() = runBlocking {
        val entries = (1..1668).map { source(name = "Song$it", id = it.toString()).copy(source = "wy") }
        var calls = 0
        val result = LxPlaylistMatcher({ _, _ -> calls++; emptyList() }).match(entries)
        assertEquals(0, calls)
        assertEquals(1668, result.size)
        assertEquals(entries, result.map { it.original })
        assertTrue(result.all { it.isMatched && it.source == "wy" })
        assertEquals(entries.map { it.songmid.toLong() }, result.map { it.id })
    }

    @Test
    fun rejectsDifferentVersionsAndLargeDurationGaps() {
        val entry = source()
        val live = KuwoSong(1, "Song (Live)", "Artist", "Album", 180000, null)
        val wrongDuration = KuwoSong(2, "Song", "Artist", "Album", 420000, null)
        assertEquals(null, LxPlaylistMatcher.bestMatch(entry, listOf(live, wrongDuration)))
    }

    @Test
    fun pendingIdentityIsStableAndDifferentFromPlayableIds() {
        val first = source().unmatched("no_match")
        val second = source().unmatched("request_failed")
        assertTrue(first.id < 0L)
        assertEquals(first.id, second.id)
        assertTrue(first.id != source(id = "43").unmatched("no_match").id)
    }

    @Test
    fun searchFailureIsNotACompletedMatch() = runBlocking {
        val result = LxPlaylistMatcher({ _, _ -> throw java.io.IOException("offline") }).match(listOf(source()))
        assertEquals(1, result.size)
        assertFalse(result.single().isMatched)
        assertEquals("request_failed", result.single().matchFailure)
    }
}
