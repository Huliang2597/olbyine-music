package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsMergeTest {
    @Test
    fun mergesDuplicateTimestampsIntoOneLine() {
        val first = LyricLine(startMs = 1_000L, endMs = 4_000L, text = "main")
        val second = LyricLine(startMs = 1_000L, endMs = 4_200L, text = "second")
        val result = mergeSimultaneousLines(listOf(first, second))
        assertEquals(1, result.size)
        assertTrue(result[0].text.contains("\n"))
        assertEquals(4_200L, result[0].endMs)
    }

    @Test
    fun keepsSeparateLinesWhenFarApart() {
        val first = LyricLine(startMs = 1_000L, endMs = 2_000L, text = "a")
        val second = LyricLine(startMs = 3_000L, endMs = 4_000L, text = "b")
        val result = mergeSimultaneousLines(listOf(first, second))
        assertEquals(2, result.size)
    }

    @Test
    fun mergesThreeRowsAtSameTime() {
        val lines = listOf(
            LyricLine(1_000L, 2_000L, "a"),
            LyricLine(1_010L, 2_100L, "b"),
            LyricLine(1_020L, 2_200L, "c"),
        )
        val result = mergeSimultaneousLines(lines)
        assertEquals(1, result.size)
        assertEquals(2_200L, result[0].endMs)
    }

    @Test
    fun keepsWordsWhenMerging() {
        val first = LyricLine(1_000L, 2_000L, "a", words = listOf(LyricWord("a", 1_000L, 1_500L)))
        val second = LyricLine(1_000L, 2_000L, "b", words = listOf(LyricWord("b", 1_500L, 2_000L)))
        val result = mergeSimultaneousLines(listOf(first, second))
        assertEquals(2, result[0].words.size)
    }
}
