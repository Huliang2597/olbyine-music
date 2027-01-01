package com.olbyine.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LxOtherSourcesTest {
    private fun song(source: String, name: String, singer: String, seconds: Int, album: String = "") =
        LxCandidate(source, name, singer, album, seconds, JSONObject())

    private val target = song("kw", "晴天", "周杰伦", 269, "叶惠美")

    @Test
    fun picksSameRecordingOnly() {
        val right = song("kg", "晴天", "周杰伦", 270)
        assertEquals(
            right,
            LxOtherSources.pick(
                target,
                listOf(
                    song("kg", "晴天 (Live)", "周杰伦", 269),
                    song("kg", "晴天", "刘瑞琦", 269),
                    song("kg", "晴天", "周杰伦", 300),
                    right,
                ),
            ),
        )
        assertNull(LxOtherSources.pick(target, listOf(song("kg", "晴天 (伴奏)", "周杰伦", 269), song("kg", "阴天", "周杰伦", 269))))
        // 有一边不知道时长时只看歌名和歌手
        assertEquals("晴天", LxOtherSources.pick(target.copy(seconds = 0), listOf(song("mg", "晴天", "周杰伦", 10)))?.name)
        assertEquals("mg", LxOtherSources.pick(song("kw", "A (feat. B)", "X&Y", 200), listOf(song("mg", "A", "Y", 201)))?.source)
    }

    @Test
    fun ranksClosestFirst() {
        val exact = song("tx", "晴天", "周杰伦", 269, "叶惠美")
        val loose = song("kg", "晴天", "周杰伦、蔡依林", 272)
        assertEquals(listOf(exact, loose), LxOtherSources.rank(target, listOf(loose, exact)))
    }

    @Test
    fun convertsIntervals() {
        assertEquals("04:29", LxOtherSources.interval(269))
        assertNull(LxOtherSources.interval(0))
        assertEquals(269, LxOtherSources.seconds("04:29"))
        assertEquals(3_661, LxOtherSources.seconds("1:01:01"))
        assertEquals(0, LxOtherSources.seconds(null))
        assertEquals(0, LxOtherSources.seconds("--"))
    }

    @Test
    fun buildsKugouInfoLikeLx() {
        val body = """{"data":{"lists":[{"OriSongName":"晴天","Suffix":"","Singers":[{"name":"周杰伦"}],"AlbumName":"叶惠美","AlbumID":"966846",
            "Audioid":20505418,"FileHash":"AA","FileSize":4317311,"HQFileHash":"BB","HQFileSize":10792943,"SQFileSize":0,"ResFileSize":0,"Duration":269,"Grp":[]}]}}"""
        val item = LxOtherSources.parseKugou(body).single()
        assertEquals("AA", item.info.getString("hash"))
        assertEquals("BB", item.info.getJSONObject("_types").getJSONObject("320k").getString("hash"))
        assertEquals("04:29", item.info.getString("interval"))
        assertEquals(20505418, item.info.get("songmid"))
        assertTrue(item.has("320k"))
        assertFalse(item.has("flac"))
    }

    @Test
    fun fallsBackToGithubAndMirrors() {
        val raw = "https://raw.githubusercontent.com/pdone/lx-music-source/main/fish/latest.js"
        val short = "https://ghproxy.net/raw.githubusercontent.com/pdone/lx-music-source/main/fish/latest.js"
        assertEquals(listOf(short, raw, "https://gh-proxy.org/$raw"), LxHttp.candidates(short).take(3))
        assertEquals(1, LxHttp.candidates(short).count { it.startsWith("https://ghproxy.net/") })
        assertEquals(raw, LxHttp.candidates("https://ghp.ci/$raw")[1])
        assertEquals(listOf(raw, "https://gh-proxy.org/$raw"), LxHttp.candidates(raw).take(2))
        assertEquals(listOf("https://example.com/a.js"), LxHttp.candidates("https://example.com/a.js"))
    }

    @Test
    fun rejectsWebPagesFromDeadMirrors() {
        LxHttp.requireNotPage("/*! @name 星海 */ const a = '<html>'".toByteArray())
        assertTrue(runCatching { LxHttp.requireNotPage("<!-- 630 --> <!DOCTYPE html>".toByteArray()) }.isFailure)
        assertTrue(runCatching { LxHttp.requireNotPage("<!doctype html> <html lang=\"en\">".toByteArray()) }.isFailure)
    }
}
