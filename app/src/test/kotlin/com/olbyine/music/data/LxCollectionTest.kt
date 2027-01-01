package com.olbyine.music.data

import com.olbyine.music.ui.OnlinePlaylistSort
import com.olbyine.music.ui.lxCollectionLink
import com.olbyine.music.ui.lxRows
import com.olbyine.music.ui.lxSongLink
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class LxCollectionTest {
    private fun song(id: Long, title: String, artist: String = "甲", ms: Long = 0L, source: String = "kw") =
        KuwoSong(id, title, artist, "专辑", ms, null, source = source)

    private val songs = listOf(song(1, "C", "甲", 300), song(2, "A", "乙、甲", 100), song(1, "C", "甲", 300), song(-9, "B", "丙", 200))

    @Test fun `排序筛选搜索后仍记得原来的位置`() {
        fun rows(query: String = "", filter: String? = null, sort: OnlinePlaylistSort = OnlinePlaylistSort.DEFAULT, desc: Boolean = false) =
            lxRows(songs, query, filter, sort, desc).map { it.index }
        assertEquals(listOf(0, 1, 2, 3), rows())
        assertEquals(listOf(3, 2, 1, 0), rows(desc = true))
        assertEquals(listOf(1, 3, 0, 2), rows(sort = OnlinePlaylistSort.TITLE))
        assertEquals(listOf(1, 3, 0, 2), rows(sort = OnlinePlaylistSort.DURATION))
        assertEquals(listOf(0, 1, 2), rows(filter = "artist:甲"))
        assertEquals(listOf(3), rows(query = "丙"))
    }

    private fun client() = KuwoClient(org.robolectric.RuntimeEnvironment.getApplication())

    private fun page(vararg ids: Long) = KuwoCollection("单", null, ids.map { song(it, "歌$it") }) to ids.size

    @Test fun `长歌单一页页读完并去重`() = runBlocking {
        val pages = listOf(page(1, 2), page(2, 3), page(4))
        val seen = client().pages(2) { pages[it] }.toList().map { c -> c.songs.map { it.id } }
        assertEquals(listOf(listOf(1L, 2L), listOf(1L, 2L, 3L), listOf(1L, 2L, 3L, 4L)), seen)
    }

    @Test fun `服务器每页都返回一样的内容时会停下`() = runBlocking {
        var calls = 0
        val seen = client().pages(2) { calls++; page(1, 2) }.toList()
        assertEquals(1, seen.size)
        assertEquals(2, calls)
    }

    @Test fun `后面的页读失败时保留前面的`() = runBlocking {
        val seen = client().pages(2) { if (it == 0) page(1, 2) else error("断网") }.toList()
        assertEquals(listOf(1L, 2L), seen.single().songs.map { it.id })
    }

    @Test fun `分享链接按来源区分`() {
        assertEquals("https://www.kuwo.cn/play_detail/5", lxSongLink(song(5, "x")))
        assertEquals("https://music.163.com/#/song?id=5", lxSongLink(song(5, "x", source = "wy")))
        assertNull(lxSongLink(song(-5, "x")))
        assertEquals("https://www.kuwo.cn/playlist_detail/77", lxCollectionLink("kw:PLAYLIST:77"))
        assertNull(lxCollectionLink("lx:abc"))
    }

    @Test
    fun downloadIdsNeverCollideAcrossPlatforms() {
        fun song(source: String) = KuwoSong(42L, "歌", "人", "专辑", 1_000L, null, source = source)
        assertEquals(42L, song("wy").downloadId)
        assertEquals(-42L, song("kw").downloadId)
    }

    @Test
    fun qualityNamesMapBothWays() {
        listOf("standard", "higher", "exhigh", "lossless", "hires").forEach {
            assertEquals(it, LxUrlResolver.toNeteaseLevel(LxUrlResolver.fromNeteaseLevel(it)))
        }
        assertEquals("flac24bit", LxUrlResolver.fromNeteaseLevel("jymaster"))
    }
}
