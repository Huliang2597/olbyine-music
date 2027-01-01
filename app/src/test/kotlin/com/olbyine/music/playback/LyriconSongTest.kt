package com.olbyine.music.playback

import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricWord
import com.olbyine.music.data.LyricsDocument
import io.github.proify.lyricon.lyric.model.Song
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyriconSongTest {
    private fun song(vararg lines: LyricLine, duration: Long = 60_000L, wordByWord: Boolean = true): Song =
        LyriconOutput.songOf("id", "歌名", "歌手", duration, LyricsDocument(lines.toList(), isSynchronized = true, trackId = "id"), wordByWord)

    private fun words(vararg parts: Triple<String, Long, Long>) = parts.map { LyricWord(it.first, it.second, it.third) }

    @Test
    fun keepsWordsTranslationAndRomanization() {
        val line = LyricLine(1_000, 3_000, "你好", translation = "hello", romanization = "ni hao",
            words = words(Triple("你", 1_000, 2_000), Triple("好", 2_000, 3_000)))
        val result = song(line).lyrics!!.single()
        assertEquals(1_000L, result.begin)
        assertEquals(3_000L, result.end)
        assertEquals("hello", result.translation)
        assertEquals("ni hao", result.roma)
        assertEquals(listOf("你" to 1_000L, "好" to 2_000L), result.words!!.map { it.text to it.begin })
    }

    @Test
    fun keepsSpacesBetweenWords() {
        val spaced = LyricLine(0, 2_000, "Hello big world", words = words(Triple("Hello", 0, 500), Triple("big", 500, 900), Triple("world", 900, 2_000)))
        // 词幕会把逐字拼起来当整行显示，所以用它自己的整理方法检查
        assertEquals("Hello big world", song(spaced).normalize().lyrics!!.single().text)
        val trailing = spaced.copy(words = words(Triple("Hello ", 0, 500), Triple("big ", 500, 900), Triple("world", 900, 2_000)))
        assertEquals("Hello big world", song(trailing).normalize().lyrics!!.single().text)
    }

    @Test
    fun fallsBackToWholeLineWhenWordsDoNotMatch() {
        val line = LyricLine(0, 2_000, "Hello", words = words(Triple("Bye", 0, 2_000)))
        assertNull(song(line).lyrics!!.single().words)
        assertNull(song(line.copy(words = words(Triple("Hello", 0, 2_000))), wordByWord = false).lyrics!!.single().words)
    }

    @Test
    fun everyLineSurvivesLyriconsOwnFilter() {
        // 普通 LRC 没有结束时间：用下一句的开头补；最后一句用歌曲时长补
        val result = song(LyricLine(1_000, 1_000, "一"), LyricLine(4_000, 0, "二"), LyricLine(6_000, 6_000, " "), LyricLine(8_000, 8_000, "三"))
            .normalize().lyrics!!
        assertEquals(listOf("一", "二", "三"), result.map { it.text })
        assertEquals(listOf(4_000L, 6_000L, 60_000L), result.map { it.end })
        val unknownLength = song(LyricLine(8_000, 8_000, "三"), duration = 0L).normalize().lyrics!!
        assertEquals(13_000L, unknownLength.single().end)
    }

    @Test
    fun songWithoutLyricsStillCarriesTitle() {
        val result = LyriconOutput.songOf("id", "歌名", "歌手", 1_000L, null, true)
        assertEquals("歌名", result.name)
        assertEquals("歌手", result.artist)
        assertTrue(result.lyrics!!.isEmpty())
    }

    @Test
    fun survivesTheTripToLyricon() {
        val original = song(LyricLine(0, 2_000, "你好", translation = "hello", words = words(Triple("你", 0, 900), Triple("好", 900, 2_000))))
        assertEquals(original, Json.decodeFromString(Song.serializer(), Json.encodeToString(Song.serializer(), original)))
    }
}
