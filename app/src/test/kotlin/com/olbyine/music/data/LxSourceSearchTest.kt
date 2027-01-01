package com.olbyine.music.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [33], application = android.app.Application::class)
class LxSourceSearchTest {
    private val kugou = """{"status":1,"errcode":0,"data":{"total":1,"info":[{"hash":"b3a52a7a958bf0aed0ebfba2e9a818b7","filesize":4317292,
        "320hash":"1b56126a8a03924f1dd066259c095cbc","320filesize":10792943,"sqhash":"0a69169202de95aaf24a9944ccf0730d","sqfilesize":31633244,
        "songname":"晴天","singername":"周杰伦","album_name":"叶惠美","album_id":"966846","audio_id":20505418,"duration":269,
        "trans_param":{"union_cover":"http://imge.kugou.com/stdmusic/{size}/a.jpg"},
        "group":[{"hash":"c3a52a7a958bf0aed0ebfba2e9a818b7","filesize":1,"filename":"周杰伦 - 晴天 (Live)","audio_id":2,"duration":300}]}]}}"""
    private val details = """{"data":[[{"album_info":{"sizable_cover":"http://imge.kugou.com/x/{size}/b.jpg"},"audio_info":{
        "hash":"B3A52A7A958BF0AED0EBFBA2E9A818B7","filesize":"4317292","hash_320":"1B56126A8A03924F1DD066259C095CBC","filesize_320":"10792943",
        "hash_flac":"0A69169202DE95AAF24A9944CCF0730D","filesize_flac":"31633244","hash_high":"D667BC5EE93F201126697CB3BA745009","filesize_high":"55397039"}}],[]]}"""
    private val qq = """{"cdlist":[{"dissname":"歌单 &amp; 一","logo":"http://p.qpic.cn/a","desc":"说明<br>第二行","songlist":[{"id":97773,"mid":"0039MnYb0qxYhV",
        "title":"晴天","interval":269,"singer":[{"name":"周杰伦"}],"album":{"mid":"000MkMni19ClKG","name":"叶惠美"},
        "file":{"media_mid":"003Fmin53KPDhm","size_128mp3":1,"size_320mp3":2,"size_flac":3,"size_hires":0}}]}]}"""
    private val migu = """{"songResultData":{"resultList":[[{"songId":"3790007","copyrightId":"60054701923","name":"晴天","album":"叶惠美","albumId":"8592",
        "duration":270,"img3":"/data/oss/a.webp","singerList":[{"name":"周杰伦"}],"audioFormats":[{"formatType":"PQ","asize":"4317311"},{"formatType":"SQ","asize":"31529675"}]}]]}}"""

    private fun songs(): List<KuwoSong> = listOf(
        LxOtherSources.withKugouDetails(LxOtherSources.parseKugouMobile(kugou), details).first(),
        LxOtherSources.parseQqPlaylist(qq).songs.single(),
        LxOtherSources.parseMigu(migu).single(),
    ).map { LxSongRef.song(it)!! }

    @Test
    fun everyPlatformKeepsItsOwnIdentity() {
        val (kg, tx, mg) = songs()
        assertEquals(listOf("kg", "tx", "mg"), listOf(kg, tx, mg).map { LxSongRef.sourceOf(it.id) })
        // JSON 里的数字在有些实现里按双精度存，编号不能超过它能准确表示的范围
        listOf(kg, tx, mg).forEach { assertTrue(it.id in (1L shl 50) until (1L shl 53)) }
        assertEquals("kw", LxSongRef.sourceOf(228908))
        assertFalse(LxSongRef.isForeign(228908))
        assertFalse(LxSongRef.isForeign(-5))
        assertEquals(kg.id, LxSongRef.song(LxOtherSources.parseKugouMobile(kugou).first())!!.id)
        assertEquals(3, listOf(kg, tx, mg).map { it.downloadId }.distinct().size)
        assertEquals(LxSongRef.id("tx", "0039MnYb0qxYhV"), tx.id)
        assertNull(LxSongRef.song(LxCandidate("mg", "a", "b", "", 1, JSONObject().put("songmid", "1"))))
    }

    @Test
    fun scriptsGetEveryFieldTheyNeedAfterStorageAndPlayback() {
        songs().forEach { song ->
            val stored = LxSongCodec.decode(JSONObject(LxSongCodec.encode(song).toString()))!!
            assertEquals(song, stored)
            val track = stored.toTrack()
            assertEquals(song.id.toString(), track.uri.substringAfterLast('/'))
            // 换音质、重试会在地址后面加参数
            val restored = LxSongRef.songOf(track.copy(uri = track.uri + "?q=flac&r=1"))!!
            assertEquals(song.copy(albumId = 0L), restored)
            assertEquals(song.source, LxUrlResolver.scriptSource(restored))
            val info = LxSongRef.unpack(restored)!!
            assertEquals("晴天", info.getString("name"))
            assertEquals("周杰伦", info.getString("singer"))
            when (song.source) {
                "kg" -> {
                    assertEquals("B3A52A7A958BF0AED0EBFBA2E9A818B7", info.getString("hash"))
                    assertEquals("D667BC5EE93F201126697CB3BA745009", info.getJSONObject("_types").getJSONObject("flac24bit").getString("hash"))
                    assertEquals("20505418", info.get("songmid").toString())
                    assertEquals("https://imge.kugou.com/stdmusic/480/a.jpg", song.coverUrl)
                }
                "tx" -> {
                    assertEquals("0039MnYb0qxYhV", info.getString("songmid"))
                    assertEquals("003Fmin53KPDhm", info.getString("strMediaMid"))
                    assertEquals(97773L, info.getLong("songId"))
                    assertFalse(info.getJSONObject("_types").has("flac24bit"))
                }
                "mg" -> {
                    assertEquals("60054701923", info.getString("copyrightId"))
                    assertEquals("3790007", info.getString("songmid"))
                    assertEquals("https://d.musicapp.migu.cn/data/oss/a.webp", song.coverUrl)
                }
            }
        }
    }

    @Test
    fun songsWithoutPlatformFieldsAreFoundByName() {
        val bare = songs().first().copy(extra = "")
        assertEquals("kw://song/${bare.id}", bare.toTrack().uri)
        assertEquals("", LxUrlResolver.scriptSource(bare))
        assertEquals("", LxSongRef.extraOf("kw://song/123?q=flac"))
        assertEquals("", LxSongRef.extraOf(null))
    }

    @Test
    fun exportKeepsThePlatform() {
        val (kg, tx, mg) = songs()
        val wy = KuwoSong(42, "a", "b", "c", 1000, null, source = "wy")
        val list = LxCodec.exportJson(LxPlaylist("1", "x", listOf(kg, tx, mg, wy))).getJSONObject("data").getJSONArray("list")
        val rows = (0 until list.length()).map(list::getJSONObject)
        assertEquals(listOf("kg", "tx", "mg", "wy"), rows.map { it.getString("source") })
        assertEquals("20505418_B3A52A7A958BF0AED0EBFBA2E9A818B7", rows[0].getString("id"))
        assertEquals("tx_0039MnYb0qxYhV", rows[1].getString("id"))
        assertEquals("003Fmin53KPDhm", rows[1].getJSONObject("meta").getString("strMediaMid"))
        assertEquals("60054701923", rows[2].getJSONObject("meta").getString("copyrightId"))
        assertEquals("wy_42", rows[3].getString("id"))
    }

    @Test
    fun playlistRowsAreReadFromEveryPlatform() {
        val kg = LxOtherSources.parseKugouPlaylists("""{"data":{"info":[{"specialid":6409645,"specialname":"A","songcount":194,"playcount":5,"nickname":"n","imgurl":"http://x/{size}/1.jpg","intro":"i"},{"specialid":0}]}}""").single()
        assertEquals("kg:6409645", kg.key)
        assertEquals("https://x/480/1.jpg", kg.coverUrl)
        val tx = LxOtherSources.parseQqPlaylists("""{"data":{"list":[{"dissid":"3805603854","dissname":"A","song_count":223,"listennum":9,"creator":{"name":"n"},"imgurl":"http://p/6","introduction":"一&#10;二&amp;#46;"}]}}""").single()
        assertEquals("一 二.", tx.description)
        val mg = LxOtherSources.parseMiguPlaylists("""{"songListResultData":{"result":[{"id":"233754996","name":"A","musicNum":"100","playNum":"8","userName":"u"}]}}""").single()
        assertEquals(100, mg.songCount)
        val wy = LxOtherSources.parseNeteasePlaylists("""{"result":{"playlists":[{"id":6792103822,"name":"A","trackCount":145,"playCount":3,"creator":{"nickname":"n"},"description":null}]}}""").single()
        assertEquals("", wy.description)
        val page = LxOtherSources.parseQqPlaylist(qq)
        assertEquals("歌单 & 一", page.title)
        assertEquals("说明 第二行", page.description)
    }

    private suspend fun gather(load: suspend (String) -> List<String>) =
        LxSourceSearch.gather(listOf("a", "b", "c"), { it: String -> it.substringAfter(':') }, { it }, "晴天", 400L, load).toList()

    @Test
    fun gatheredResultsPutTheClosestFirst() = runBlocking<Unit> {
        val seen = gather { if (it == "b") listOf("b:晴天", "b:完全不同的歌") else listOf("$it:晴天娃娃") }
        assertEquals(1, seen.size)
        assertEquals("b:晴天", seen.single().first())
        assertEquals("b:完全不同的歌", seen.single().last())
    }

    @Test
    fun aSlowPlatformIsAddedBelowWithoutReordering() = runBlocking<Unit> {
        val seen = gather { if (it == "c") { delay(900); listOf("c:晴天") } else listOf("$it:晴天娃娃") }
        assertEquals(listOf(listOf("a:晴天娃娃", "b:晴天娃娃"), listOf("a:晴天娃娃", "b:晴天娃娃", "c:晴天")), seen)
    }

    @Test
    fun oneBrokenPlatformDoesNotSpoilTheRest() = runBlocking<Unit> {
        assertEquals(listOf(listOf("b:晴天")), gather { if (it == "b") { delay(700); listOf("b:晴天") } else throw IOException("断网") })
        assertEquals(listOf(emptyList<String>()), gather { if (it == "b") emptyList() else throw IOException("断网") })
        try {
            gather { throw IOException("断网") }
            fail("全部连不上要报错")
        } catch (error: IOException) {
            assertEquals("断网", error.message)
        }
    }

    @Test
    fun similarityMatchesLx() {
        assertEquals(1.0, LxSourceSearch.similarity("晴天", "晴天"), 0.0)
        assertEquals(0.5, LxSourceSearch.similarity("晴天", "晴天娃娃"), 1e-9)
        assertEquals(0.0, LxSourceSearch.similarity("", "晴天"), 0.0)
    }

    @Test
    fun unknownSearchSourceFallsBack() {
        assertEquals("kw", LxSearchSource.normalize("xx"))
        assertEquals("all", LxSearchSource.normalize("all"))
        assertEquals("小枸", LxSearchSource.shortName("kg"))
        assertEquals(listOf("小蜗音乐", "小枸音乐", "小秋音乐", "小芸音乐", "小蜜音乐", "聚合大会"), LxSearchSource.NAMES.values.toList())
    }
}
