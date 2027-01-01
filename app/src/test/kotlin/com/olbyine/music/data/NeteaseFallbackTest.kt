package com.olbyine.music.data

import android.app.Application
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class NeteaseFallbackTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun clean() {
        context.deleteDatabase("olbyine_native.db")
    }

    private fun song(id: Long, unavailable: Boolean = false) = NeteaseSong(id, "歌$id", listOf("歌手"), "专辑", 200_000L, null, unavailable)
    private fun lx(id: Long) = KuwoSong(id, "歌$id", "歌手", "专辑", 200_000L, null, source = "wy")

    @Test
    fun customSourceOnlyStepsInWhenNeteaseRefuses() {
        assertEquals("official", LxTrackRouting.officialFirst({ "official" }) { error("不该问自定义源") })
        assertEquals("custom", LxTrackRouting.officialFirst({ error("需要会员") }) { "custom" })
        // 自定义源也没有：告诉用户网易云给的原因
        assertEquals("需要会员", assertThrows(IllegalStateException::class.java) { LxTrackRouting.officialFirst({ error("需要会员") }) { null } }.message)
        assertEquals("需要会员", assertThrows(IllegalStateException::class.java) { LxTrackRouting.officialFirst({ error("需要会员") }) { error("自定义源没有返回") } }.message)
        // 断网不换源；切歌打断要马上停
        assertThrows(IOException::class.java) { LxTrackRouting.officialFirst({ throw IOException("断网") }) { "custom" } }
        assertThrows(java.io.InterruptedIOException::class.java) { LxTrackRouting.officialFirst({ error("需要会员") }) { throw java.io.InterruptedIOException() } }
    }

    @Test
    fun recentSongsTakePlayabilityFromDetails() {
        val rows = listOf(1L, 2L, 3L, 1L).map { NeteaseRecentSong(song(it), it) }
        val checked = NeteaseSong.withPlayability(rows, listOf(song(1, unavailable = true), song(2)))
        assertEquals(listOf(true, false, false, true), checked.map { it.song.unavailable })
        assertEquals(rows.map { it.song.id to it.playedAt }, checked.map { it.song.id to it.playedAt })
    }

    @Test
    fun importingFromLxSwitchesTheSongToCustomSource() = runBlocking {
        val library = MusicLibraryRepository(context)
        val fromNetease = library.createPlaylist("网易云").id
        val fromLx = library.createPlaylist("洛雪").id
        library.addStreamedToPlaylist(fromNetease, listOf(song(1).toTrack(), song(2).toTrack()))
        assertEquals(2, library.addStreamedToPlaylist(fromLx, listOf(lx(1).toTrack(), lx(3).toTrack())))
        fun uris() = library.streamedTracks.value.associate { it.id to it.uri }
        val expected = mapOf("ncm:1" to "ncm://song/1?lx=1", "ncm:2" to "ncm://song/2", "ncm:3" to "ncm://song/3?lx=1")
        assertEquals(expected, uris())
        // 反过来再从网易云加一次，不能把自定义源的路线冲掉
        library.addStreamedToPlaylist(fromNetease, listOf(song(3).toTrack()))
        assertEquals(expected, uris())
    }
}
