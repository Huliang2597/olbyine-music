package com.olbyine.music.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class HeadsetClicksTest {
    private var waiting: Runnable? = null
    private val heard = mutableListOf<Int>()
    private val clicks = HeadsetClicks({ task, _ -> waiting = task }, { if (waiting === it) waiting = null }, { heard += it })

    private fun pause() { waiting?.also { waiting = null; it.run() } }

    @Test
    fun `一下两下三下各算各的`() {
        clicks.press(); pause()
        clicks.press(); clicks.press(); pause()
        clicks.press(); clicks.press(); clicks.press(); pause()
        assertEquals(listOf(1, 2, 3), heard)
    }

    @Test
    fun `第三下立刻生效，第四下重新数`() {
        repeat(3) { clicks.press() }
        assertEquals(listOf(3), heard)
        clicks.press(); pause()
        assertEquals(listOf(3, 1), heard)
    }

    @Test
    fun `按了别的键时先结算，不会重复触发`() {
        clicks.press()
        clicks.flush()
        pause()
        clicks.flush()
        assertEquals(listOf(1), heard)
        clicks.press(); clicks.clear(); pause()
        assertEquals(listOf(1), heard)
    }
}
