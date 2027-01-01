package com.olbyine.music.ui

import com.olbyine.music.ui.lyricfx.monetTextLeft
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class MonetLayoutTest {
    @Test
    fun lyricsStartExactlyAtTheContentEdge() {
        assertEquals(60f, monetTextLeft(60f, 1_020f, 960f, mirrored = false), 0f)
        assertEquals(60f, monetTextLeft(60f, 1_020f, 700f, mirrored = false), 0f)
    }

    @Test
    fun mirroredLyricsEndAtTheOtherEdge() {
        assertEquals(1_020f, monetTextLeft(60f, 1_020f, 700f, mirrored = true) + 700f, 0f)
    }
}
