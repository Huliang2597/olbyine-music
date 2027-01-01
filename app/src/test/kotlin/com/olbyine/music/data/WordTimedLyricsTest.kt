package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class WordTimedLyricsTest {
    private fun words(raw: String, line: Int = 0) =
        LyricsParser.parse(raw).lines[line].words.map { Triple(it.text, it.startMs, it.endMs) }

    @Test
    fun keepsWordTimesOfLastLineWithTranslation() {
        val raw = """
            [00:10.00]<00:10.00>Riding <00:12.00>high<00:13.00>
            [00:10.00]肆意徜徉
            [02:56.08]<02:56.08>Our <02:56.82>love<02:57.85>
            [02:56.08]我们的爱
        """.trimIndent()
        assertEquals(listOf(Triple("Our ", 176_080L, 176_820L), Triple("love", 176_820L, 177_850L)), words(raw, 1))
        assertEquals("我们的爱", LyricsParser.parse(raw).lines[1].translation)
    }

    @Test
    fun keepsWordTimesOfSingleLongLine() {
        assertEquals(
            listOf(Triple("a ", 1_000L, 5_000L), Triple("b", 5_000L, 9_000L)),
            words("[00:01.00]<00:01.00>a <00:05.00>b<00:09.00>"),
        )
    }

    @Test
    fun parsesRawQrc() {
        val expected = listOf(Triple("Riding ", 13_540L, 16_440L), Triple("(high)", 16_440L, 17_670L))
        val raw = "[ti:x]\n[13540,4130]Riding (13540,2900)(high)(16440,1230)\n[18250,900]When(18250,900)"
        assertEquals(expected, words(raw))
        assertEquals("When", LyricsParser.parse(raw).lines[1].text)
        val xml = "<?xml version=\"1.0\"?><QrcInfos><LyricInfo><Lyric_1 LyricType=\"1\" LyricContent=\"$raw\"/></LyricInfo></QrcInfos>"
        assertEquals(expected, words(xml))
    }

    @Test
    fun parsesKrcAndMixedLines() {
        assertEquals(listOf(Triple("夜", 1_000L, 1_200L), Triple("色", 1_200L, 1_500L)), words("[1000,900]<0,200,0>夜<200,300,0>色"))
        assertEquals(listOf(Triple("夜", 1_000L, 1_200L), Triple("色", 1_200L, 1_500L)), words("[00:01.00]夜(1000,200)色(1200,300)"))
        assertEquals(listOf(Triple("夜", 60_000L, 60_200L), Triple("色", 60_200L, 60_500L)), words("[01:00.00]夜(0,200)色(200,300)"))
    }

    @Test
    fun neverShowsRawTimeTags() {
        listOf(
            "[00:00:13.540]<00:00:13.540>Riding <00:00:16.440>high<00:00:17.670>",
            "[00:13,54]<00:13,54>Riding <00:16,44>high<00:17,67>",
            "[00:13.5400]<00:13.5400>Riding <00:16.4400>high<00:17.6700>",
            "[00:13.54]<0,2900>Riding <2900,1230>high",
            "[ti:x]\\n[00:13.54]<00:13.54>Riding <00:16.44>high<00:17.67>",
        ).forEach { raw ->
            val document = LyricsParser.parse(raw)
            assertEquals(raw, "Riding high", document.lines.single().text)
            assertTrue(raw, document.isSynchronized)
            assertEquals(raw, 13_540L, document.lines.single().startMs)
        }
    }

    @Test
    fun rebuildsLinesFromSyllableSylt() {
        val raw = EmbeddedLyrics.syltText(
            listOf(0L to "夜", 200L to "色", 900L to "\n星", 1_100L to "空", 1_500L to " ", 60_000L to "\n尾"),
        )
        val document = LyricsParser.parse(raw)
        assertEquals(listOf("夜色", "星空", "尾"), document.lines.map { it.text.trim() })
        assertEquals(listOf(0L, 900L, 60_000L), document.lines.map { it.startMs })
        assertEquals(3_100L, document.lines[1].words.last().endMs)
    }

    @Test
    fun keepsLineSyltAsLines() {
        val expected = "[00:01.000]第一句\n[00:05.000]第二句\n"
        assertEquals(expected, EmbeddedLyrics.syltText(listOf(1_000L to "第一句", 5_000L to "第二句")))
        assertEquals(expected, EmbeddedLyrics.syltText(listOf(1_000L to "第一句\n", 5_000L to "第二句\n")))
    }

    @Test
    fun picksRichestId3Lyrics() {
        val sylt = byteArrayOf(0) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            entry("A", 0) + entry("B", 100) + entry("\nC", 900)
        val timed = "[00:00.00]<00:00.00>A<00:00.10>B<00:00.50>\n[00:00.90]<00:00.90>C<00:01.00>"
        assertEquals(timed, read("USLT" to uslt(timed), "SYLT" to sylt))
        val plain = read("USLT" to uslt("AB\nC"), "SYLT" to sylt).orEmpty()
        assertEquals(listOf("AB", "C"), LyricsParser.parse(plain).lines.map { it.text })
        assertEquals("AB\nC", read("USLT" to uslt("AB\nC")))
        assertNull(read("TIT2" to byteArrayOf(0, 65)))
        assertFalse(plain.isEmpty())
    }

    private fun entry(text: String, ms: Int) =
        text.toByteArray(Charsets.ISO_8859_1) + 0 + ByteBuffer.allocate(4).putInt(ms).array()

    private fun uslt(text: String) = byteArrayOf(0) + "eng".toByteArray() + byteArrayOf(0) + text.toByteArray()

    private fun read(vararg frames: Pair<String, ByteArray>): String? {
        val body = ByteArrayOutputStream()
        frames.forEach { (id, data) ->
            body.write(id.toByteArray()); body.write(ByteBuffer.allocate(4).putInt(data.size).array()); body.write(byteArrayOf(0, 0)); body.write(data)
        }
        body.write(ByteArray(16))
        val n = body.size()
        val file = "ID3".toByteArray() + byteArrayOf(3, 0, 0, (n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte()) + body.toByteArray()
        return EmbeddedLyrics.read("a.mp3", { file.inputStream() })
    }
}
