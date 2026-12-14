package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KuwoLyricsTest {
    @Test
    fun separatesTranslationBeforeOriginalAndAlignsItToPreviousLine() {
        val raw = """
            [00:00.000]Example title
            [00:01.000]<0,1>//
            [00:01.000]<0,1>Original alpha
            [00:03.000]<0,1>示例译文甲
            [00:03.000]<0,1>Original beta
            [00:05.000]<0,1>示例译文乙
            [00:05.000]<0,1>Original gamma
        """.trimIndent()
        val split = KuwoLyrics.split(raw)
        assertTrue(split.lyrics.contains("[00:01.000]<0,1>Original alpha"))
        assertTrue(split.lyrics.contains("[00:03.000]<0,1>Original beta"))
        assertFalse(split.lyrics.contains("示例译文"))
        assertTrue(split.translation.contains("[00:01.000]<0,1>示例译文甲"))
        assertTrue(split.translation.contains("[00:03.000]<0,1>示例译文乙"))
    }

    @Test
    fun sourceSpecificOrderDoesNotDependOnLanguage() {
        val raw = "[00:00.000]标题\n[00:01.000]//\n[00:01.000]原文甲\n[00:03.000]Translated alpha\n[00:03.000]原文乙"
        val split = KuwoLyrics.split(raw)
        assertTrue(split.lyrics.contains("[00:01.000]原文甲"))
        assertTrue(split.translation.contains("[00:01.000]Translated alpha"))
    }

    @Test
    fun monolingualRowsAndWordTagsStayIntact() {
        val raw = "[kuwo:100]\n[00:01.000]<10,20>A<30,40>B\n[00:03.000]<10,20>C"
        val split = KuwoLyrics.split(raw)
        assertEquals(raw, split.lyrics)
        assertEquals("", split.translation)
    }

    @Test
    fun equivalentFractionWidthsShareOneTimestamp() {
        val split = KuwoLyrics.split("[00:00.00]Title\n[00:01.00]translation\n[00:01.000]Original")
        assertEquals("[00:00.000]Title\n[00:01.000]Original", split.lyrics)
        assertEquals("[00:00.000]translation", split.translation)
    }

    @Test
    fun ambiguousInitialDuplicateIsHandledLikeReference() {
        val split = KuwoLyrics.split("[00:01.000]First\n[00:01.000]Second\n[00:03.000]Third")
        assertEquals("[00:01.000]First\n[00:03.000]Third", split.lyrics)
        assertEquals("", split.translation)
    }

    @Test
    fun wordConversionKeepsPositiveAndNegativeOffsetAlignedWithTranslation() {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val client = unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, KuwoClient::class.java)
        val convert = KuwoClient::class.java.getDeclaredMethod("convertToYrc", String::class.java).apply { isAccessible = true }
        for (offset in listOf(1600, -1600)) {
            val raw = "[offset:$offset]\n[00:01.000]<0,1>Title\n[00:03.000]<0,1>译文标题\n[00:03.000]<0,1>Original second\n[00:05.000]<0,1>译文第二行\n[00:05.000]<0,1>Original third"
            val split = KuwoLyrics.split(raw)
            val words = convert.invoke(client, split.lyrics) as String
            val strip = Regex("""<-?\d+,-?\d+>""")
            val document = LyricsParser.parseBundle(strip.replace(split.lyrics, ""), words, strip.replace(split.translation, ""), null)
            val second = document.lines.first { it.text == "Original second" }
            assertEquals(3000L + offset, second.startMs)
            assertEquals("译文第二行", second.translation)
            assertEquals(second.text, second.words.joinToString("") { it.text })
        }
    }

    @Test
    fun preservesMetadataAndOffsetOnBothTimelines() {
        val split = KuwoLyrics.split("[ti:Example]\n[offset:200]\n[00:00.000]Title\n[00:01.000]Translation\n[00:01.000]Original")
        assertTrue(split.lyrics.startsWith("[ti:Example]\n[offset:200]\n"))
        assertTrue(split.translation.startsWith("[ti:Example]\n[offset:200]\n"))
    }
}
