package com.olbyine.music.playback

import com.olbyine.music.data.LyricLine
import kotlin.math.abs

/** 一句歌词里的一段：[start] 是它在整句里的起点，[left]、[right] 分别放在摄像头两侧 */
internal class IslandPiece(val start: Int, val left: String, val right: String)

/**
 * 把一句歌词切成胶囊放得下的几段，每段再分到摄像头左右两侧。宽度单位：汉字 2，字母和数字 1。
 * 不拆英文单词；各段长度尽量接近，免得最后一段只剩一个字。
 */
internal object IslandText {
    private class Token(val start: Int, val end: Int, val width: Int)

    /** [left] 为 0 时只有右侧能放字 */
    fun pieces(text: String, left: Int, right: Int): List<IslandPiece> {
        if (text.isBlank()) return emptyList()
        val limit = if (left > 0) minOf(left, right) else right
        val tokens = tokens(text, limit)
        var best = fill(text, tokens, left, right) ?: return listOf(IslandPiece(0, "", text))
        // 段数不变的前提下把每段收窄，长短就匀了
        var cut = 1
        while (right - cut >= 2) {
            val tighter = fill(text, tokens, if (left > 0) (left - cut).coerceAtLeast(2) else 0, right - cut) ?: break
            if (tighter.size > best.size) break
            best = tighter
            cut++
        }
        return best.map { (from, to) -> split(text, tokens, from, to, left, right) }
    }

    fun width(text: String): Int = text.sumOf(::charWidth)

    /** 从哪个词元到哪个词元算一段；有词元比一侧还宽时返回空 */
    private fun fill(text: String, tokens: List<Token>, left: Int, right: Int): List<Pair<Int, Int>>? {
        val out = ArrayList<Pair<Int, Int>>()
        var from = 0
        while (from < tokens.size) {
            var to = from
            for (room in if (left > 0) intArrayOf(left, right) else intArrayOf(right)) {
                val begin = to
                while (to < tokens.size && span(text, tokens, begin, to + 1) <= room) to++
            }
            if (to == from) return null
            out += from to to
            from = to
        }
        return out
    }

    private fun split(text: String, tokens: List<Token>, from: Int, to: Int, left: Int, right: Int): IslandPiece {
        val start = tokens[from].start
        fun part(a: Int, b: Int) = if (a >= b) "" else text.substring(tokens[a].start, tokens[b - 1].end).trim()
        if (left <= 0 || to - from < 2) return IslandPiece(start, "", part(from, to))
        var at = -1
        var gap = Int.MAX_VALUE
        for (k in from + 1 until to) {
            val a = span(text, tokens, from, k)
            val b = span(text, tokens, k, to)
            if (a > left || b > right) continue
            if (abs(a - b) < gap) { gap = abs(a - b); at = k }
        }
        return if (at < 0) IslandPiece(start, "", part(from, to)) else IslandPiece(start, part(from, at), part(at, to))
    }

    private fun span(text: String, tokens: List<Token>, from: Int, to: Int): Int =
        if (from >= to) 0 else width(text.substring(tokens[from].start, tokens[to - 1].end).trimEnd())

    private fun tokens(text: String, limit: Int): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < text.length) {
            val start = i
            if (text[i].isWhitespace()) {
                while (i < text.length && text[i].isWhitespace()) i++
                // 空白跟着前一个词走；开头的空白直接略过
                out.removeLastOrNull()?.let { out += Token(it.start, i, it.width) }
                continue
            }
            if (charWidth(text[i]) == 2) {
                i++
                // 收尾标点不放到下一段、下一侧的开头
                while (i < text.length && text[i] in CLOSING) i++
            } else {
                while (i < text.length && !text[i].isWhitespace() && charWidth(text[i]) == 1) i++
            }
            if (i < text.length && text[i - 1].isHighSurrogate() && text[i].isLowSurrogate()) i++
            var cut = start
            while (width(text.substring(cut, i)) > limit) {
                var stop = cut
                var used = 0
                while (stop < i && used + charWidth(text[stop]) <= limit) used += charWidth(text[stop++])
                if (stop > cut + 1 && text[stop - 1].isHighSurrogate()) stop--
                if (stop == cut) stop++
                out += Token(cut, stop, width(text.substring(cut, stop)))
                cut = stop
            }
            if (cut < i) out += Token(cut, i, width(text.substring(cut, i)))
        }
        return out
    }

    private const val CLOSING = "，。！？、；：”’）》」』】…～,.!?;:)]}"

    private fun charWidth(c: Char): Int = when (c.code) {
        in 0x1100..0x115F, in 0x2E80..0xA4CF, in 0xAC00..0xD7A3, in 0xF900..0xFAFF,
        in 0xFE30..0xFE4F, in 0xFF00..0xFF60, in 0xFFE0..0xFFE6 -> 2
        else -> 1
    }

    /** 唱到整句的第几个字。没有逐字时间的按这一句的时长平均算 */
    fun sungCharacters(line: LyricLine, text: String, position: Long): Int {
        if (line.words.isEmpty()) {
            val end = if (line.endMs > line.startMs) line.endMs else line.startMs + 4_000L
            return ((position - line.startMs).toFloat() / (end - line.startMs) * text.length).toInt().coerceIn(0, text.length)
        }
        var cursor = 0
        var sung = 0
        for (word in line.words) {
            val token = word.text.trim()
            val start = if (token.isEmpty()) cursor else text.indexOf(token, cursor).takeIf { it >= 0 } ?: cursor
            val end = (start + token.length).coerceAtMost(text.length)
            cursor = end
            if (position >= word.endMs) sung = end
            else if (position >= word.startMs) {
                val fraction = (position - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1)
                return (start + ((end - start) * fraction).toInt()).coerceIn(0, text.length)
            } else break
        }
        return sung.coerceIn(0, text.length)
    }
}
