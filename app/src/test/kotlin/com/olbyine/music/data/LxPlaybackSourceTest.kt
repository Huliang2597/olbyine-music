package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LxPlaybackSourceTest {
    @Test
    fun unknownValuesFallBackToAuto() {
        assertEquals("auto", LxPlaybackSource.normalize(null))
        assertEquals("auto", LxPlaybackSource.normalize("kugou"))
        LxPlaybackSource.OPTIONS.forEach { assertEquals(it.first, LxPlaybackSource.normalize(it.first)) }
    }

    @Test
    fun onlyCustomModeStopsBeforeTheBuiltInSource() {
        listOf(true, false).forEach { hasScript ->
            assertNull(LxPlaybackSource.failure(LxPlaybackSource.AUTO, hasScript))
            assertNull(LxPlaybackSource.failure(LxPlaybackSource.BUILTIN, hasScript))
            assertNotNull(LxPlaybackSource.failure(LxPlaybackSource.CUSTOM, hasScript))
        }
    }

    @Test
    fun missingScriptGetsItsOwnExplanation() {
        assertNotEquals(LxPlaybackSource.failure(LxPlaybackSource.CUSTOM, false), LxPlaybackSource.failure(LxPlaybackSource.CUSTOM, true))
    }
}
