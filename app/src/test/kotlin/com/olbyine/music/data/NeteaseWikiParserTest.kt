package com.olbyine.music.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeteaseWikiParserTest {
    private fun songResource(id: String, name: String, artist: String, cover: String) = JSONObject(
        """
        {"resourceType":"SONG","resourceId":"$id","action":{"clickAction":{"targetUrl":"orpheus://song/$id"}},
         "uiElement":{"mainTitle":{"title":"$name"},"subTitles":[{"title":"$artist"}],
         "images":[{"imageUrl":"$cover"}]}}
        """.trimIndent(),
    )

    private fun similarBlock(vararg resources: JSONObject) = JSONObject(
        """
        {"uiElement":{"mainTitle":{"title":"相似歌曲"}},
         "creatives":[{"uiElement":{},"resources":${org.json.JSONArray(resources.toList())}}]}
        """.trimIndent(),
    )

    @Test
    fun givesEverySimilarSongItsOwnCoverTitleAndTarget() {
        val section = NeteaseWikiParser.section(
            similarBlock(
                songResource("288820", "结尾曲", "宋祖英", "http://p2.music.126.net/a.jpg"),
                songResource("186016", "晴天", "周杰伦", "http://p1.music.126.net/b.jpg"),
                JSONObject("""{"resourceType":"SONG","resourceId":"347230","action":null,
                 "uiElement":{"mainTitle":{"title":"稻香"},"subTitles":[{"title":"周杰伦"}],
                 "images":[{"imageUrl":"http://p1.music.126.net/c.jpg"}]}}"""),
            ),
        )!!
        assertEquals("相似歌曲", section.title)
        assertEquals(listOf("结尾曲", "晴天", "稻香"), section.entries.map { it.title })
        assertEquals(
            listOf("https://p2.music.126.net/a.jpg", "https://p1.music.126.net/b.jpg", "https://p1.music.126.net/c.jpg"),
            section.entries.map { it.imageUrl },
        )
        assertEquals(listOf("宋祖英", "周杰伦", "周杰伦"), section.entries.map { it.text })
        assertEquals(
            listOf(288820L, 186016L, 347230L),
            section.entries.map { (it.target as NeteaseTarget.Song).id },
        )
    }

    @Test
    fun keepsSingleCreativeSectionsAsOneEntry() {
        val block = JSONObject(
            """
            {"uiElement":{"mainTitle":{"title":"曲风"}},
             "creatives":[{"uiElement":{"mainTitle":{"title":"曲风"},"images":[{"imageUrl":"http://x/y.jpg"}]},
             "resources":[{"uiElement":{"mainTitle":{"title":"流行-华语流行"}}}]}]}
            """.trimIndent(),
        )
        val section = NeteaseWikiParser.section(block)!!
        assertEquals(1, section.entries.size)
        assertEquals("曲风", section.entries.first().title)
        assertEquals("流行-华语流行", section.entries.first().text)
        assertEquals("https://x/y.jpg", section.entries.first().imageUrl)
        assertNull(section.entries.first().target)
    }

    @Test
    fun dropsBlankSections() {
        assertNull(NeteaseWikiParser.section(JSONObject("""{"creatives":[]}""")))
    }
}
