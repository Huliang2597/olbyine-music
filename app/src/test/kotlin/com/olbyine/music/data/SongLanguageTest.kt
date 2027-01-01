package com.olbyine.music.data

import com.olbyine.music.data.SongLanguage.Sure
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class SongLanguageTest {
    // 网易云真实返回的 mark
    private val chinese = 17179877376L
    private val japanese = 17717002240L
    private val foreign = 17180139520L
    private val piano = 17180008448L

    private fun name(title: String, artist: String, mark: Long = 0L, lyrics: String = "") =
        SongLanguage.guess(title, listOf(artist), lyrics, mark).name

    @Test
    fun `汉字歌名的日语歌不算国语`() {
        assertEquals("日语", name("打上花火", "米津玄師", japanese))
        assertEquals("日语", name("紅蓮華", "LiSA", japanese))
        assertEquals("日语", name("前前前世 (movie ver.)", "RADWIMPS", japanese))
        assertEquals("日语", name("春泥棒", "ヨルシカ"))
        assertEquals("日语", name("桜", "宇多田光"))
    }

    @Test
    fun `外语歌的歌手或括号里有汉字也不算国语`() {
        assertEquals("英语", name("Skyfall", "方敏雅", foreign))
        assertEquals("英语", name("Shape of You (抖音版)", "Ed Sheeran", foreign))
        assertEquals("韩语", name("너의 의미", "金昌万", foreign))
        assertEquals("俄语", name("Небо", "MiyaGi", foreign))
        assertEquals("纯音乐", name("夢桜", "Jusqu'à Grand-Père", piano))
    }

    @Test
    fun `中文歌仍算国语`() {
        assertEquals("国语", name("十年", "陈奕迅", chinese))
        assertEquals("国语", name("MOM", "蜡笔小心（灵柯）", chinese))
        assertEquals("国语", name("花の舞", "小明", chinese))
        assertEquals("国语", name("晴天", "周杰伦"))
    }

    @Test
    fun `歌名里写明的版本优先`() {
        assertEquals("粤语", name("一生所爱 (粤语版)", "卢冠廷", chinese))
        assertEquals("国语", name("Lemon（国语版）", "某某"))
        assertEquals("韩语", name("LOVE DIVE (Korean Ver.)", "IVE"))
        assertEquals("国语", name("打上花火（翻自日语版）", "小明", chinese))
    }

    @Test
    fun `按歌词判断`() {
        val credits = "[00:00.00] 作词 : 野田洋次郎\n[00:01.00] 作曲 : 野田洋次郎\n"
        assertEquals("日语", name("前前前世", "RADWIMPS", 0, credits + "[00:20.00]やっと眼を覚ましたかい それなのになぜ\n[00:30.09]「遅いよ」と怒る君"))
        assertEquals("粤语", name("海阔天空", "Beyond", 0, "[00:01.00]佢话唔知点解\n[00:02.00]我哋冇嘢讲"))
        // 同一时间的第二行是翻译
        val english = "[00:16.24]We were both young when I first saw you\n[00:16.24]当我第一次看见你的时候我们都还年轻\n[00:20.00]I close my eyes\n[00:20.00]我闭上眼睛"
        assertEquals("英语", name("Love Story", "Taylor Swift", 0, english))
        assertEquals("纯音乐", name("River Flows in You", "Yiruma", 0, "[00:05.00]纯音乐，请欣赏"))
        val written = SongLanguage.fromLyrics("[00:21.96]拦路雨偏似雪花 饮泣的你冻吗\n[00:26.46]这风褛我给你磨到有襟花")!!
        assertEquals(SongLanguage.Guess("国语", Sure.CHINESE), written)
        assertTrue(written.couldBe("粤语"))
        assertFalse(written.couldBe("英语"))
        assertNull(SongLanguage.fromLyrics("[00:00.00] 作词 : 无"))
    }

    @Test
    fun `只核对可能是所选语种的歌`() {
        assertFalse(SongLanguage.guess("Love Story", listOf("Taylor Swift"), mark = foreign).couldBe("国语"))
        assertTrue(SongLanguage.guess("Love Story", listOf("Taylor Swift"), mark = foreign).couldBe("法语"))
        assertTrue(SongLanguage.guess("海阔天空", listOf("Beyond"), mark = chinese).couldBe("粤语"))
        assertEquals(Sure.CERTAIN, SongLanguage.guess("ペガサス幻想", listOf("MAKE-UP"), mark = japanese).sure)
    }

    @Test
    fun `读百科里标的语种`() {
        fun page(text: String) = JSONObject(
            """{"blocks":[{"creatives":[{"creativeType":"songTag","uiElement":{"textLinks":[{"text":"流行"}]}},
               {"creativeType":"language","uiElement":{"mainTitle":{"title":"语种"},"textLinks":[{"tag":null,"text":"$text","url":null}]}}]}]}""",
        )
        assertEquals(listOf("粤语"), NeteaseWikiParser.languages(page("粤语")))
        assertEquals(listOf("韩语", "英语"), NeteaseWikiParser.languages(page("韩语、英语")))
        assertEquals(emptyList<String>(), NeteaseWikiParser.languages(JSONObject("""{"blocks":[{"creatives":[]}]}""")))
        assertEquals(emptyList<String>(), NeteaseWikiParser.languages(null))
        assertEquals("韩语", SongLanguage.pick(listOf("英语", "韩语")))
        assertEquals("国语", SongLanguage.pick(listOf("华语")))
        assertEquals("英语", SongLanguage.pick(listOf("英语")))
        assertEquals("法语", SongLanguage.pick(listOf("法语")))
        assertNull(SongLanguage.pick(emptyList()))
    }
}
