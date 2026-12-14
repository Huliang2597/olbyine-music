package com.olbyine.music.data

import java.util.Locale

object KuwoLyrics {
    data class Split(val lyrics: String, val translation: String)

    private data class Row(val time: Long, val text: String)

    private val timestamp = Regex("^\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?](.*)$")
    private val metadata = Regex("^\\[[a-z][a-z0-9_-]*:.*]$", RegexOption.IGNORE_CASE)

    private val wordTag = Regex("<-?\\d+,-?\\d+(?:,-?\\d+)?>")
    private val kanaOrHangul = Regex("[\\u3040-\\u30ff\\u31f0-\\u31ff\\uac00-\\ud7af\\u1100-\\u11ff]")
    private val han = Regex("[\\u4e00-\\u9fff]")
    private val latin = Regex("[A-Za-z]")

    /** 纯中文（有汉字、无假名/谚文、几乎没有字母）→ 很可能是翻译行。 */
    private fun looksChinese(text: String): Boolean {
        val plain = text.replace(wordTag, "")
        return han.containsMatchIn(plain) && !kanaOrHangul.containsMatchIn(plain) && latin.findAll(plain).count() <= 2
    }

    private fun looksForeign(text: String): Boolean {
        val plain = text.replace(wordTag, "")
        return kanaOrHangul.containsMatchIn(plain) || (!han.containsMatchIn(plain) && latin.findAll(plain).count() >= 2)
    }

    fun split(raw: String): Split {
        val tags = ArrayList<String>()
        val rows = ArrayList<Row>()
        raw.lineSequence().forEach { original ->
            val line = original.trim()
            val match = timestamp.matchEntire(line)
            if (match == null) {
                if (metadata.matches(line)) tags += line
                return@forEach
            }
            val fraction = match.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            val time = match.groupValues[1].toLong() * 60_000L + match.groupValues[2].toLong() * 1_000L + fraction
            rows += Row(time, match.groupValues[4].trim())
        }
        // 两种排布：
        // A. 原文与译文同一时间戳、原文在前（洛雪脚本/新版接口常见）
        // B. 译文被打上「下一行」的时间戳，排在下一行原文之前（酷我 lrcx 旧格式，洛雪桌面版按这个处理）
        // 按同时间戳相邻两行里「哪一行像中文翻译」投票决定，避免把翻译当成主歌词。
        var translationFirst = 0
        var translationSecond = 0
        for (i in 1 until rows.size) {
            if (rows[i].time != rows[i - 1].time) continue
            val a = rows[i - 1].text
            val b = rows[i].text
            if (looksChinese(a) && looksForeign(b)) translationFirst++
            else if (looksChinese(b) && looksForeign(a)) translationSecond++
        }
        val lyrics = ArrayList<Row>()
        val translations = ArrayList<Row>()
        if (translationSecond > translationFirst) {
            var pairedTime: Long? = null
            rows.forEach { row ->
                val last = lyrics.lastOrNull()
                if (last != null && last.time == row.time && pairedTime != row.time) {
                    translations += row
                    pairedTime = row.time
                } else if (last == null || last.time != row.time) {
                    lyrics += row
                }
            }
        } else {
            val seen = HashSet<Long>()
            rows.forEach { row ->
                if (seen.add(row.time)) {
                    lyrics += row
                } else if (lyrics.size >= 2) {
                    val translated = lyrics.removeAt(lyrics.lastIndex)
                    translations += translated.copy(time = lyrics.last().time)
                    lyrics += row
                }
            }
        }
        fun format(rows: List<Row>): String {
            if (rows.isEmpty()) return ""
            return (tags + rows.map { row ->
                val stamp = String.format(Locale.ROOT, "%02d:%02d.%03d", row.time / 60_000L, row.time / 1_000L % 60L, row.time % 1_000L)
                "[$stamp]${row.text}"
            }).joinToString("\n")
        }
        return Split(format(lyrics), format(translations))
    }
}
