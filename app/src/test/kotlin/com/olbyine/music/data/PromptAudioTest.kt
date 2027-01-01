package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptAudioTest {
    @Test
    fun tinyFileForAFullSongIsThePrompt() {
        assertTrue(PromptAudio.matches(181_521, 269_000))
        assertTrue(PromptAudio.matches(181_521, 0))
    }

    @Test
    fun realSongsPass() {
        assertFalse(PromptAudio.matches(269L * 128_000 / 8, 269_000))
        assertFalse(PromptAudio.matches(269L * 48_000 / 8, 269_000))
        assertFalse(PromptAudio.matches(40_000_000, 269_000))
        assertFalse(PromptAudio.matches(181_521, 11_000))
        assertFalse(PromptAudio.matches(0, 269_000))
    }

    @Test
    fun readsTheWholeFileSizeFromEitherKindOfReply() {
        assertEquals(181_521L, PromptAudio.totalBytes(206, "bytes 0-1/181521", "2"))
        assertEquals(181_521L, PromptAudio.totalBytes(200, null, "181521"))
        assertEquals(0L, PromptAudio.totalBytes(206, "bytes 0-1/*", "2"))
        assertEquals(0L, PromptAudio.totalBytes(200, null, null))
    }
}
