package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {
    @Test
    fun parsesMultipleLrcTimestampsAndTranslation() {
        val document = LyricsParser.parse(
            """
            [00:01.00][00:03.00]第一行
            [00:01.00]First line
            [00:05.25]第二行
            """.trimIndent(),
        )

        assertEquals(listOf(1_000L, 3_000L, 5_250L), document.lines.map { it.startMs })
        assertEquals("First line", document.lines.first().translation)
        assertEquals(1, document.lineIndexAt(4_000L))
    }

    @Test
    fun parsesYrcWordTiming() {
        val document = LyricsParser.parse("[1000,2400](1000,600,0)你(1600,800,0)好")
        val line = document.lines.single()

        assertEquals("你好", line.text)
        assertEquals(2, line.words.size)
        assertEquals(2_400L, line.words.last().endMs)
    }

    @Test
    fun parsesEnhancedLrcAndTtml() {
        val enhanced = LyricsParser.parse("[00:01.00]<00:01.00>Hello <00:01.50>world")
        assertEquals(2, enhanced.lines.single().words.size)
        assertEquals(1_500L, enhanced.lines.single().words.first().endMs)

        val ttml = LyricsParser.parse(
            """<tt><body><p begin="00:00:02.000" end="00:00:04.000"><span begin="2s" end="3s">Hi </span><span begin="3s" end="4s">there</span></p></body></tt>""",
        )
        assertEquals(2_000L, ttml.lines.single().startMs)
        assertEquals("Hi there", ttml.lines.single().text)
        assertTrue(ttml.lines.single().words.isNotEmpty())
    }

    @Test
    fun parsesAppleWordTtmlWithHeadTranslationAndInlineRomanization() {
        val document = LyricsParser.parse(
            """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                itunes:timing="Word">
              <head><metadata>
                <itunes:translations>
                  <itunes:translation xml:lang="zh-Hans">
                    <itunes:text for="L1">你好世界</itunes:text>
                  </itunes:translation>
                </itunes:translations>
              </metadata></head>
              <body><div>
                <p begin="1s" end="3s" itunes:key="L1">
                  <span begin="1s" end="2s">Hello </span><span begin="2s" dur="1s">world</span>
                  <span ttm:role="x-roman">Ni hao shi jie</span>
                </p>
              </div></body>
            </tt>
            """.trimIndent(),
        )

        val line = document.lines.single()
        assertEquals("Hello world", line.text)
        assertEquals("你好世界", line.translation)
        assertEquals("Ni hao shi jie", line.romanization)
        assertEquals(listOf(1_000L, 2_000L), line.words.map { it.startMs })
        assertEquals(listOf(2_000L, 3_000L), line.words.map { it.endMs })
    }

    @Test
    fun mergesSeparateWordTranslationAndRomanizationTimelines() {
        val document = LyricsParser.parseBundle(
            lineLyrics = "[00:01.00]你好",
            wordLyrics = "[00:01.00]<00:01.00>你<00:01.50>好",
            translationLyrics = "[00:01.00]Hello",
            romanLyrics = "[00:01.00]Ni hao",
        )

        assertEquals("你好", document.lines.single().text)
        assertEquals("Hello", document.lines.single().translation)
        assertEquals("Ni hao", document.lines.single().romanization)
        assertEquals(2, document.lines.single().words.size)
    }

    @Test
    fun keepsPlainLyricsVisibleWithoutInventingPlaybackTiming() {
        val document = LyricsParser.parse("第一行\n第二行")

        assertTrue(document.lines.isNotEmpty())
        assertTrue(!document.isSynchronized)
        assertEquals(-1, document.lineIndexAt(10_000L))
    }

    @Test
    fun fallsBackToTimedLineLyricsWhenWordPayloadIsPlain() {
        val document = LyricsParser.parseBundle(
            lineLyrics = "[00:01.00]有效歌词",
            wordLyrics = "不完整的逐字数据",
            translationLyrics = null,
            romanLyrics = null,
        )

        assertTrue(document.isSynchronized)
        assertEquals("有效歌词", document.lines.single().text)
    }

    @Test
    fun keepsLineTimelineWhenTtmlContainsNoTimedWords() {
        val document = LyricsParser.parseBundle(
            lineLyrics = "[00:01.00]正确版本",
            wordLyrics = "<tt><body><p begin=\"1s\" end=\"2s\">其他版本</p></body></tt>",
            translationLyrics = null,
            romanLyrics = null,
        )

        assertEquals("正确版本", document.lines.single().text)
        assertTrue(document.lines.single().words.isEmpty())
    }

    @Test
    fun derivesMissingTtmlWordEndsFromNextWordAndLine() {
        val document = LyricsParser.parse(
            """<tt xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word"><body><p begin="1s" end="4s"><span begin="1s">你</span><span begin="2s">好</span><span begin="3s">啊</span></p></body></tt>""",
        )

        val words = document.lines.single().words
        assertEquals(listOf(1_000L, 2_000L, 3_000L), words.map { it.startMs })
        assertEquals(listOf(2_000L, 3_000L, 4_000L), words.map { it.endMs })
    }

    @Test
    fun dropsJsonOnlyLyrics() {
        val document = LyricsParser.parse("""{"code":200,"msg":"ok","data":{"id":1}}""")
        assertTrue(document.lines.isEmpty())
        assertEquals("", LyricsParser.sanitize("""{"code":200,"msg":"ok","data":{"id":1}}"""))
    }

    @Test
    fun stripsJsonBlobButKeepsLyricsText() {
        val mixed = """{"code":200,"msg":"ok"}""" + "\n" + "[00:01.00]第一行\n[00:02.00]第二行"
        val cleaned = LyricsParser.sanitize(mixed)
        assertEquals("[00:01.00]第一行\n[00:02.00]第二行", cleaned)
        val document = LyricsParser.parse(mixed)
        assertEquals(listOf("第一行", "第二行"), document.lines.map { it.text })
    }

    @Test
    fun keepsTimedLyricsInsideNeteaseJson() {
        val payload = """{"code":200,"lyric":"[00:01.00]你好\n[00:02.00]世界","msg":"ok"}"""
        val document = LyricsParser.parse(payload)
        assertEquals(listOf("你好", "世界"), document.lines.map { it.text })
    }

    @Test
    fun dropsCreditJsonLyrics() {
        assertEquals("", LyricsParser.sanitize("""{"tx":"作词 : 张三"}"""))
        assertEquals("", LyricsParser.sanitize("""{"tx":"作词 : 张三","tx2":"作曲 : 李四"}"""))
        assertTrue(LyricsParser.parse("""{"tx":"作词 : 张三","tx2":"作曲 : 李四"}""").lines.isEmpty())
    }

    @Test
    fun keepsTimedLyricsWhenJsonAlsoCarriesCredits() {
        val payload = """{"credit":"作词 : 张三","lyric":"[00:01.00]你好\n[00:02.00]世界"}"""
        val document = LyricsParser.parse(payload)
        assertEquals(listOf("你好", "世界"), document.lines.map { it.text })
    }

    @Test
    fun keepsLyricsWhenJsonCarriesCreditsAndLyricField() {
        val payload = """{"tx":"作词 : 张三","tx":"作曲 : 李四","lyric":"[00:01.00]第一句\n[00:02.00]第二句"}"""
        assertEquals(listOf("第一句", "第二句"), LyricsParser.parse(payload).lines.map { it.text })
    }

    @Test
    fun keepsTimedLinesWhenCreditJsonIsInline() {
        val text = """{"tx":"作词 : 张三"}""" + "\n" + "[00:01.00]第一句\n[00:02.00]第二句"
        assertEquals(listOf("第一句", "第二句"), LyricsParser.parse(text).lines.map { it.text })
    }

    @Test
    fun mergesConsecutiveRepeatedLines() {
        val document = LyricsParser.parse(
            """
            [00:18.18]It's "zhongguo"
            [00:19.57]It's "zhongguo"
            [00:21.32]It's zhongguo no more "china"
            """.trimIndent(),
        )

        assertEquals(2, document.lines.size)
        assertEquals("It's \"zhongguo\"", document.lines[0].text)
        assertEquals(21_320L, document.lines[0].endMs)
    }

    @Test
    fun keepsSameLineWhenFarApart() {
        val document = LyricsParser.parse(
            """
            [00:05.00]副歌
            [00:40.00]副歌
            """.trimIndent(),
        )

        assertEquals(2, document.lines.size)
    }

    @Test
    fun clampsOverlappingLineDurations() {
        val document = LyricsParser.parse(
            """
            [1000,5000](1000,5000,0)第一句
            [2000,4000](2000,4000,0)第二句
            """.trimIndent(),
        )

        assertEquals(2, document.lines.size)
        assertEquals(2_000L, document.lines[0].endMs)
        assertEquals(6_000L, document.lines[1].endMs)
    }

    @Test
    fun clipsWordsToLineEnd() {
        val document = LyricsParser.parse(
            """
            [1000,1500](0,1,0)It's (9000,1,0)zhongguo
            [2500,1000](0,500,0)下一句
            """.trimIndent(),
        )

        val first = document.lines[0]
        assertEquals(2_500L, first.endMs)
        assertEquals(2, first.words.size)
        assertEquals("It's ", first.words[0].text)
        assertEquals("zhongguo", first.words[1].text)
        assertTrue(first.words.all { it.startMs >= 1_000L && it.endMs <= 2_500L })
    }

    @Test
    fun parsesSquareBracketWordTimestampsWithTranslationBlock() {
        val document = LyricsParser.parse(
            """
            [ti:Something Comforting]
            [00:13.860]If [00:14.370]I [00:14.550]send [00:15.510]this [00:16.260]void [00:17.670]away[00:18.960]
            [00:20.100]Have [00:21.060]I [00:21.210]lost [00:22.290]a [00:22.920]part [00:24.390]of [00:24.660]me[00:25.980]?[00:26.790]
            [00:26.790]When [00:27.630]you [00:27.960]wake [00:28.860]you[00:29.040]’[00:29.070]re [00:29.670]bargaining[00:32.070]

            [00:13.860]假使将空虚赶跑
            [00:20.100]我还会遗失自我吗？
            [00:26.790]你醒悟过来 开始祈求
            """.trimIndent(),
        )

        assertEquals(listOf(13_860L, 20_100L, 26_790L), document.lines.map { it.startMs })
        assertEquals("If I send this void away", document.lines[0].text)
        assertEquals("假使将空虚赶跑", document.lines[0].translation)
        assertEquals("Have I lost a part of me?", document.lines[1].text)
        assertEquals("When you wake you’re bargaining", document.lines[2].text)
        assertEquals("你醒悟过来 开始祈求", document.lines[2].translation)
        val words = document.lines[0].words
        assertEquals(13_860L, words.first().startMs)
        assertEquals(14_370L, words.first().endMs)
        assertEquals(18_960L, words.last().endMs)
    }

    @Test
    fun keepsRepeatedLeadingTimestamps() {
        val document = LyricsParser.parse("[00:01.00] [00:40.00]副歌")
        assertEquals(listOf(1_000L, 40_000L), document.lines.map { it.startMs })
        assertTrue(document.lines.all { it.text == "副歌" && it.words.isEmpty() })
    }
}
