// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的排版：逐字序列（nebbiaChars.ts）、分词分块（nebbiaBlocks.ts）、构图（nebbiaCompositions.ts）、整首歌的落位（nebbiaLayout.ts）。
// 不带 lucide 图标：句尾随手画的小图标与 emoji 转图标都没做，emoji 照普通字描骨架。
package com.olbyine.music.ui.lyricfx

import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal open class NebbiaChar(val ch: String, val t: Float, val d: Float)

internal class NebbiaSourceLine(
    val chars: List<NebbiaChar>,
    /** 一个词一组字的下标，按顺序；空格不在任何一组里。 */
    val words: List<List<Int>>,
    val t: Float,
    val end: Float,
    /** 下一句开始的时间，最后一句是无穷大。 */
    val next: Float,
    /** 片尾的曲名、歌手："title" / "artist"，歌词是 null。 */
    val credits: String? = null,
)

private val JOINERS = Regex("[️‍]")

private fun wordStarts(text: String): List<IntArray> {
    val it = BreakIterator.getWordInstance()
    it.setText(text)
    val out = ArrayList<IntArray>()
    var s = it.first(); var e = it.next()
    while (e != BreakIterator.DONE) { out += intArrayOf(s, e); s = e; e = it.next() }
    return out
}

private fun groupWords(text: String, graphemes: List<String>, chars: List<NebbiaChar>): List<List<Int>> {
    val starts = IntArray(graphemes.size)
    run { var o = 0; for (i in graphemes.indices) { starts[i] = o; o += graphemes[i].length } }
    fun indexAt(unit: Int): Int { var k = 0; while (k + 1 < starts.size && starts[k + 1] <= unit) k++; return k }
    val words = ArrayList<List<Int>>()
    for (seg in wordStarts(text)) {
        if (text.substring(seg[0], seg[1]).isBlank()) continue
        val from = indexAt(seg[0]); val to = indexAt(seg[1] - 1)
        var run = ArrayList<Int>()
        for (k in from..to) {
            if (chars[k].ch.isBlank()) continue
            // 图标自成一个词。
            if (isNebbiaIcon(chars[k].ch)) { if (run.isNotEmpty()) words += run; words += listOf(k); run = ArrayList() } else run += k
        }
        if (run.isNotEmpty()) words += run
    }
    return words
}

/** 整首歌的逐字序列；emoji 换成图标，没有图标的句子按种子以 doodle 的概率在句尾补一个涂鸦。 */
internal fun buildNebbiaLines(lines: List<FxLine>, seed: String, doodle: Float, doodles: List<String> = NEBBIA_DEFAULT_DOODLES): List<NebbiaSourceLine> {
    val base = fxHash(seed)
    return lines.mapIndexed { index, line ->
        val timeline = lineGraphemes(line)
        val chars = timeline.map { g -> NebbiaChar(nebbiaIconChar(g.text.replace(JOINERS, "")), g.start.toFloat(), max(0.0, g.end - g.start).toFloat()) }.toMutableList()
        val words = groupWords(line.text, timeline.map { it.text }, chars).toMutableList()
        val end = max(line.start, line.renderEnd).toFloat()
        val next = lines.getOrNull(index + 1)?.start?.toFloat() ?: Float.POSITIVE_INFINITY
        val rng = FxRng(base + (index + 1) * 977 + 31)
        val last = chars.lastOrNull()
        if (last != null && doodles.isNotEmpty() && chars.none { isNebbiaIcon(it.ch) } && rng.next() < doodle) {
            val at = last.t + last.d
            chars += NebbiaChar(" ", at, 0f)
            chars += NebbiaChar(NEBBIA_ICON_PREFIX + doodles[(rng.next() * doodles.size).toInt().coerceIn(0, doodles.size - 1)], at + .08f, 1.1f)
            words += listOf(chars.size - 1)
        }
        NebbiaSourceLine(chars, words, line.start.toFloat(), end, next)
    }
}

/** 片尾曲名、歌手两句（nebbiaCredits.ts）：最后一句唱完 2.5 秒后写曲名，歌手写在曲名之后（由场景对齐）。 */
internal fun appendNebbiaCredits(source: List<NebbiaSourceLine>, title: String?, artist: String?): List<NebbiaSourceLine> {
    val name = title?.trim()
    if (source.isEmpty() || name.isNullOrEmpty()) return source
    val at = source.maxOf { it.end } + 2.5f
    val out = ArrayList(source)
    val l = out.last()
    out[out.lastIndex] = NebbiaSourceLine(l.chars, l.words, l.t, l.end, min(l.next, at), l.credits)
    fun creditLine(text: String, t: Float, kind: String): NebbiaSourceLine {
        val gs = splitGraphemes(text)
        val chars = gs.mapIndexed { i, g -> NebbiaChar(g, t + i * .1f, .5f) }
        return NebbiaSourceLine(chars, groupWords(text, gs, chars), t, chars.lastOrNull()?.let { it.t + it.d } ?: t, Float.POSITIVE_INFINITY, kind)
    }
    val titleLine = creditLine(name, at, "title")
    out += titleLine
    artist?.trim()?.takeIf { it.isNotEmpty() }?.let { out += creditLine(it, titleLine.end + .2f, "artist") }
    return out
}

// ---------------------------------------------------------------------------------------------
// 分词分块（nebbiaBlocks.ts）

private val CJK_RE = Regex("[぀-ヿ㐀-鿿豈-﫿가-힯]")
private val PUNCT_RE = Regex("^[，。、！？!?,.・…]$")
private val TURN_IN_VERTICAL = Regex("^[ー—～〜…-]$")
private val KATA = Regex("^[゠-ヿ]$")
private val PARTICLES = "的了着过吗呢吧啊呀嘛之与和是也都就还又被把给のがをにはへとでやもねよなかしてたっ".map { it.toString() }.toSet()

internal enum class NebbiaRole { HERO, SEMI, SUPPORT, PARTICLE }

private val ROLE_SCALE = floatArrayOf(2f, 1.35f, 1f, .78f)
private val ROLE_SCALE_FAST = floatArrayOf(1.55f, 1.18f, 1f, .85f)
private const val FLOW_GAP = .3f
private const val STACK_GAP = .32f

internal fun isWideChar(ch: String) = ch.isNotEmpty() && ch[0].code.let { it in 0x3000..0x9fff || it in 0xff00..0xffef }

private fun advanceOf(ch: String): Float = when {
    isNebbiaIcon(ch) -> 1.1f
    ch == " " -> .32f
    Regex("[，。、・．]").containsMatchIn(ch) -> .5f
    isWideChar(ch) -> 1f
    Regex("[il.,'!|:;]").containsMatchIn(ch) -> .3f
    Regex("[mwMW]").containsMatchIn(ch) -> .72f
    else -> .5f
}

private fun mergeWords(chars: List<NebbiaChar>, words: List<List<Int>>): List<MutableList<Int>> {
    val out = ArrayList<MutableList<Int>>()
    fun kata(w: List<Int>) = w.all { KATA.matches(chars[it].ch) }
    for (w in words) {
        val last = out.lastOrNull()
        if (last != null && (w.all { PUNCT_RE.matches(chars[it].ch) } || (kata(w) && kata(last) && w[0] == last.last() + 1))) last.addAll(w)
        else out += w.toMutableList()
    }
    return out
}

private fun scoreWord(chars: List<NebbiaChar>, w: List<Int>): Float {
    val len = w.count { chars[it].ch.isNotBlank() }
    val t0 = chars[w[0]].t; val last = chars[w.last()]
    return min(len, 8) * 14f + nClamp(last.t + last.d - t0, 0f, 2.5f) * 18
}

private fun assignRoles(chars: List<NebbiaChar>, words: List<List<Int>>): List<NebbiaRole> {
    val scores = words.map { scoreWord(chars, it) }
    var hero = 0
    scores.forEachIndexed { i, s -> if (s > scores[hero]) hero = i }
    var semi = -1
    if (words.size >= 4) words.forEachIndexed { i, w ->
        if (i == hero || abs(i - hero) < 2 || w.size < 2 || scores[i] < scores[hero] * .35f) return@forEachIndexed
        if (semi < 0 || scores[i] > scores[semi]) semi = i
    }
    return words.mapIndexed { i, w ->
        when {
            i == hero && words.size > 1 -> NebbiaRole.HERO
            i == semi -> NebbiaRole.SEMI
            w.size == 1 && chars[w[0]].ch in PARTICLES -> NebbiaRole.PARTICLE
            else -> NebbiaRole.SUPPORT
        }
    }
}

private class NlBlockWord(val idx: List<Int>, val scale: Float, val cjk: Boolean)
private class NlBlock(val role: NebbiaRole, val words: MutableList<NlBlockWord>)

private fun isCjkWord(chars: List<NebbiaChar>, w: List<Int>) = w.all { CJK_RE.containsMatchIn(chars[it].ch) || PUNCT_RE.matches(chars[it].ch) }

private fun makeBlocks(chars: List<NebbiaChar>, words: List<List<Int>>, roles: List<NebbiaRole>, scales: FloatArray, maxBlocks: Int): MutableList<NlBlock> {
    val blocks = ArrayList<NlBlock>()
    words.forEachIndexed { i, w ->
        val role = roles[i]; val word = NlBlockWord(w, scales[role.ordinal], isCjkWord(chars, w))
        val last = blocks.lastOrNull()
        if (role == NebbiaRole.PARTICLE && last != null && last.role != NebbiaRole.HERO && last.role != NebbiaRole.SEMI) last.words += word
        else blocks += NlBlock(role, mutableListOf(word))
    }
    fun len(b: NlBlock) = b.words.sumOf { it.idx.size }
    fun strong(b: NlBlock) = b.role == NebbiaRole.HERO || b.role == NebbiaRole.SEMI
    while (blocks.size > maxBlocks) {
        var bi = -1; var bl = Int.MAX_VALUE
        for (i in 0 until blocks.size - 1) {
            if (strong(blocks[i]) || strong(blocks[i + 1])) continue
            if (len(blocks[i]) + len(blocks[i + 1]) < bl) { bl = len(blocks[i]) + len(blocks[i + 1]); bi = i }
        }
        if (bi < 0) break
        blocks[bi] = NlBlock(NebbiaRole.SUPPORT, (blocks[bi].words + blocks[bi + 1].words).toMutableList())
        blocks.removeAt(bi + 1)
    }
    return blocks
}

private class NlMeasureItem(val k: Int, val off: Float, val s: Float, val rot: Float, val punct: Boolean)
private class NlMeasured(val vertical: Boolean, val items: List<NlMeasureItem>, val w: Float, val h: Float)
private class NlPlacedItem(val k: Int, val x: Float, val y: Float, val s: Float, val rot: Float)

private fun gapOf(a: NlBlockWord, b: NlBlockWord) = if (a.cjk && b.cjk) .04f else .24f

private fun measureBlock(block: NlBlock, chars: List<NebbiaChar>, vertical: Boolean): NlMeasured {
    val items = ArrayList<NlMeasureItem>()
    var pen = 0f; var thick = 0f
    block.words.forEachIndexed { wi, w ->
        if (wi > 0) pen += gapOf(block.words[wi - 1], w) * (if (vertical && w.cjk) 0 else 1)
        for (k in w.idx) {
            val ch = chars[k].ch
            val vertCjk = vertical && w.cjk
            val a = if (vertCjk) (if (PUNCT_RE.matches(ch)) .55f else 1.02f) else advanceOf(ch)
            val rot = if (vertical && (!w.cjk || TURN_IN_VERTICAL.matches(ch))) (PI / 2).toFloat() else 0f
            val s = w.scale
            items += NlMeasureItem(k, pen + a * s / 2, s, rot, vertCjk && PUNCT_RE.matches(ch))
            pen += a * s
            thick = max(thick, s)
        }
    }
    return if (!vertical) NlMeasured(false, items, pen, thick) else NlMeasured(true, items, thick, pen)
}

private fun emitBlock(m: NlMeasured, cx: Float, cy: Float, out: MutableList<NlPlacedItem>) {
    for (it in m.items) {
        if (!m.vertical) out += NlPlacedItem(it.k, cx - m.w / 2 + it.off, cy + m.h / 2 - it.s / 2, it.s, 0f)
        else out += NlPlacedItem(it.k, cx + (if (it.punct) it.s * .3f else 0f), cy - m.h / 2 + it.off - (if (it.punct) it.s * .2f else 0f), it.s, it.rot)
    }
}

private fun hasTurned(m: NlMeasured) = if (m.items.any { it.rot != 0f }) 1 else 0

// ---------------------------------------------------------------------------------------------
// 构图（nebbiaCompositions.ts）

private class NlCompCtx(val blocks: List<NlBlock>, val h: Int, val chars: List<NebbiaChar>)
private class NlCompResult(val items: List<NlPlacedItem>, val vRot: Int)

private fun NlCompCtx.m(i: Int, vertical: Boolean) = measureBlock(blocks[i], chars, vertical)

private fun flowRows(ctx: NlCompCtx, rows: List<List<Int>>, shifts: FloatArray): NlCompResult {
    val out = ArrayList<NlPlacedItem>()
    val rowMs = rows.map { r -> r.map { ctx.m(it, false) } }
    val rowW = rowMs.map { ms -> ms.sumOf { it.w.toDouble() }.toFloat() + FLOW_GAP * (ms.size - 1) }
    val widest = rowW.max()
    var y = 0f
    rowMs.forEachIndexed { ri, ms ->
        val rh = ms.maxOf { it.h }
        var x = -rowW[ri] / 2 + shifts[ri] * widest
        for (m in ms) { emitBlock(m, x + m.w / 2, y + rh - m.h / 2, out); x += m.w + FLOW_GAP }
        y += rh + STACK_GAP
    }
    return NlCompResult(out, 0)
}

private class NlRect(val x0: Float, val x1: Float, val y0: Float, val y1: Float)

private val COMPOSITIONS: Map<String, (NlCompCtx) -> NlCompResult?> = linkedMapOf(
    "ribbon" to { ctx -> flowRows(ctx, listOf(ctx.blocks.indices.toList()), floatArrayOf(0f)) },
    "lines2" to lines2@{ ctx ->
        val n = ctx.blocks.size
        if (n < 2) return@lines2 null
        val ms = ctx.blocks.indices.map { ctx.m(it, false) }; val total = ms.sumOf { it.w.toDouble() }.toFloat()
        var acc = 0f; var cut = 1; var best = Float.POSITIVE_INFINITY
        ms.forEachIndexed { i, m -> acc += m.w; if (i < n - 1 && abs(acc - total / 2) < best) { best = abs(acc - total / 2); cut = i + 1 } }
        flowRows(ctx, listOf((0 until cut).toList(), (cut until n).toList()), floatArrayOf(-.12f, .12f))
    },
    "lines3" to lines3@{ ctx ->
        val n = ctx.blocks.size
        if (n < 3) return@lines3 null
        val ms = ctx.blocks.indices.map { ctx.m(it, false) }; val total = ms.sumOf { it.w.toDouble() }.toFloat()
        val rows = arrayListOf(ArrayList<Int>())
        var acc = 0f
        ms.forEachIndexed { i, m ->
            if (rows.last().isNotEmpty() && rows.size < 3 && (acc + m.w / 2 > total / 3 * rows.size || n - i <= 3 - rows.size)) rows += ArrayList<Int>()
            rows.last() += i
            acc += m.w
        }
        if (rows.size == 3) flowRows(ctx, rows, floatArrayOf(-.14f, .1f, -.04f)) else null
    },
    "cross" to cross@{ ctx ->
        val h = ctx.h; val n = ctx.blocks.size
        if (n < 3 || n > 7) return@cross null
        val top = h / 2; val right = ceil((n - 1 - h) / 2.0).toInt()
        if (top == 0 && h + right + 1 >= n) return@cross null
        val out = ArrayList<NlPlacedItem>(); val hm = ctx.m(h, false)
        emitBlock(hm, 0f, 0f, out)
        var vRot = 0
        var x = -hm.w / 2 - STACK_GAP
        for (i in h - 1 downTo top) { val m = ctx.m(i, false); emitBlock(m, x - m.w / 2, (hm.h - m.h) / 2, out); x -= m.w + FLOW_GAP }
        var y = -hm.h / 2 - STACK_GAP
        for (i in top - 1 downTo 0) { val m = ctx.m(i, true); vRot += hasTurned(m); emitBlock(m, 0f, y - m.h / 2, out); y -= m.h + STACK_GAP }
        x = hm.w / 2 + STACK_GAP
        for (i in h + 1..h + right) { if (i >= n) break; val m = ctx.m(i, false); emitBlock(m, x + m.w / 2, (hm.h - m.h) / 2, out); x += m.w + FLOW_GAP }
        y = hm.h / 2 + STACK_GAP
        for (i in h + right + 1 until n) { val m = ctx.m(i, true); vRot += hasTurned(m); emitBlock(m, 0f, y + m.h / 2, out); y += m.h + STACK_GAP }
        NlCompResult(out, vRot)
    },
    "pillar" to pillar@{ ctx ->
        val h = ctx.h; val n = ctx.blocks.size
        if (n < 2 || n > 6) return@pillar null
        val out = ArrayList<NlPlacedItem>(); val hm = ctx.m(h, true)
        var vRot = hasTurned(hm)
        emitBlock(hm, 0f, 0f, out)
        val top = -hm.h / 2 + .15f
        fun side(from: Int, to: Int, dirX: Int) {
            val cols = arrayListOf(ArrayList<NlMeasured>())
            var y = top
            var i = from
            while (i != to) {
                val m = ctx.m(i, true)
                vRot += hasTurned(m)
                if (y + m.h > hm.h / 2 + .6f && cols.last().isNotEmpty()) { cols += ArrayList<NlMeasured>(); y = top }
                cols.last() += m
                y += m.h + STACK_GAP
                i++
            }
            var colX = dirX * (hm.w / 2 + FLOW_GAP)
            for (col in if (dirX > 0) cols else cols.reversed()) {
                y = top
                for (m in col) { emitBlock(m, colX + dirX * m.w / 2, y + m.h / 2, out); y += m.h + STACK_GAP }
                colX += dirX * ((col.maxOfOrNull { it.w } ?: 0f).coerceAtLeast(0f) + FLOW_GAP)
            }
        }
        side(0, h, -1)
        side(h + 1, n, 1)
        NlCompResult(out, vRot)
    },
    "header" to header@{ ctx ->
        val h = ctx.h; val n = ctx.blocks.size
        if (n < 3 || n - 1 - h < 2) return@header null
        val out = ArrayList<NlPlacedItem>(); val hm = ctx.m(h, false)
        emitBlock(hm, 0f, 0f, out)
        if (h > 0) {
            val ms = (0 until h).map { ctx.m(it, false) }
            val rowW = ms.sumOf { it.w.toDouble() }.toFloat() + FLOW_GAP * (h - 1); val rowH = ms.maxOf { it.h }
            var x = -rowW / 2
            val y = -hm.h / 2 - STACK_GAP - rowH / 2
            for (m in ms) { emitBlock(m, x + m.w / 2, y + (rowH - m.h) / 2, out); x += m.w + FLOW_GAP }
        }
        var y = hm.h / 2 + STACK_GAP
        val l = -hm.w * .22f - FLOW_GAP / 2; val r = hm.w * .22f + FLOW_GAP / 2
        var i = h + 1
        while (i < n) {
            val a = ctx.m(i, false); val b = if (i + 1 < n) ctx.m(i + 1, false) else null
            val rh = max(a.h, b?.h ?: 0f)
            emitBlock(a, l - a.w / 2, y + rh - a.h / 2, out)
            if (b != null) emitBlock(b, r + b.w / 2, y + rh - b.h / 2, out)
            y += rh + STACK_GAP
            i += 2
        }
        NlCompResult(out, 0)
    },
    "badge" to badge@{ ctx ->
        val n = ctx.blocks.size
        if (n < 3 || n > 7 || ctx.h != 0) return@badge null
        val out = ArrayList<NlPlacedItem>(); val hm = ctx.m(0, true)
        val ms = (1 until n).map { ctx.m(it, false) }
        val colW = max(ms.maxOf { it.w }, hm.h * .9f)
        emitBlock(hm, hm.w / 2, hm.h / 2, out)
        var x = hm.w + FLOW_GAP; var y = 0f; var rowH = 0f
        fun left() = if (y < hm.h) hm.w + FLOW_GAP else 0f
        for (m in ms) {
            if (x > left() && x + m.w > hm.w + FLOW_GAP + colW) { y += rowH + STACK_GAP; x = left(); rowH = 0f }
            emitBlock(m, x + m.w / 2, y + m.h / 2, out)
            x += m.w + FLOW_GAP
            rowH = max(rowH, m.h)
        }
        NlCompResult(out, hasTurned(hm))
    },
    "columns" to columns@{ ctx ->
        val n = ctx.blocks.size
        if (n < 2 || n > 5 || ctx.blocks.any { b -> b.words.any { !it.cjk } }) return@columns null
        val out = ArrayList<NlPlacedItem>()
        var x = 0f
        for (i in 0 until n) { val m = ctx.m(i, true); emitBlock(m, x + m.w / 2, m.h / 2 + (i % 2) * .5f, out); x += m.w + STACK_GAP }
        NlCompResult(out, 0)
    },
    "orbit" to orbit@{ ctx ->
        val h = ctx.h; val n = ctx.blocks.size
        if (n < 4 || n > 7) return@orbit null
        val out = ArrayList<NlPlacedItem>(); val hm = ctx.m(h, false)
        emitBlock(hm, 0f, 0f, out)
        val rects = arrayListOf(NlRect(-hm.w / 2, hm.w / 2, -hm.h / 2, hm.h / 2))
        fun sep(a: NlRect, b: NlRect) = maxOf(a.x0 - b.x1, b.x0 - a.x1, maxOf(a.y0 - b.y1, b.y0 - a.y1))
        var ang = (-PI * .75).toFloat(); var vRot = 0
        val base = hypot(hm.w, hm.h) / 2 + STACK_GAP
        for (i in 0 until n) {
            if (i == h) continue
            var r = base; var a = ang; var rect: NlRect? = null; var m = ctx.m(i, false)
            var tries = 0
            while (tries < 600 && rect == null) {
                m = ctx.m(i, abs(cos(a)) > .75f)
                val cx = cos(a) * r * 1.25f; val cy = sin(a) * r * .8f
                val c = NlRect(cx - m.w / 2, cx + m.w / 2, cy - m.h / 2, cy + m.h / 2)
                if (rects.all { sep(it, c) >= FLOW_GAP }) rect = c
                else { a += .08f; if (tries % 80 == 79) r += .5f }
                tries++
            }
            if (rect == null) return@orbit null
            rects += rect
            vRot += hasTurned(m)
            emitBlock(m, (rect.x0 + rect.x1) / 2, (rect.y0 + rect.y1) / 2, out)
            ang = a + .5f
        }
        NlCompResult(out, vRot)
    },
)

private val COMPOSITION_BIAS = mapOf("ribbon" to 12f, "lines2" to 10f, "lines3" to 14f, "cross" to 0f, "pillar" to 1f, "header" to 1f, "badge" to 4f, "columns" to 2f, "orbit" to 4f)
private val SIMPLE_COMPOSITIONS = setOf("ribbon", "lines2", "lines3")

// ---------------------------------------------------------------------------------------------
// 落位（nebbiaLayout.ts）

internal class NebbiaCharPos(val x: Float, val y: Float, val s: Float, val rot: Float)

private const val LINGER_WEIGHT = .03f

private class NlBox(val x0: Float, val x1: Float, val y0: Float, val y1: Float)
private class NlBBox(val x0: Float, val x1: Float, val y0: Float, val y1: Float) { val w get() = x1 - x0; val h get() = y1 - y0 }
private class NlCandidate(val score: Float, val name: String, val items: List<NlPlacedItem>, val bb: NlBBox, val s: Float, val cx: Float, val cy: Float, val box: NlBox)
private class NlPlaced(val box: NlBox, val until: Float, val fogAt: Float, val linger: Float)

private fun bboxOf(items: List<NlPlacedItem>): NlBBox {
    var x0 = Float.POSITIVE_INFINITY; var x1 = Float.NEGATIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY
    for (it in items) { x0 = min(x0, it.x - it.s / 2); x1 = max(x1, it.x + it.s / 2); y0 = min(y0, it.y - it.s / 2); y1 = max(y1, it.y + it.s / 2) }
    return NlBBox(x0, x1, y0, y1)
}

private fun overlapArea(a: NlBox, b: NlBox) = max(0f, min(a.x1, b.x1) - max(a.x0, b.x0)) * max(0f, min(a.y1, b.y1) - max(a.y0, b.y0))

internal fun layoutNebbiaSong(
    lines: List<NebbiaSourceLine>, w: Float, h: Float, jitter: Float, layouts: List<String>, fontScale: Float,
    visibleUntil: (Int) -> Float, fogAt: (Int) -> Float, lingerUntil: (Int) -> Float,
): List<List<NebbiaCharPos>> {
    val mx = w * .05f; val my = h * .07f
    val smin = max(26f, h * .065f) * fontScale; val smax = h * .14f * fontScale
    val placed = ArrayList<NlPlaced>()
    val recent = ArrayList<String>()
    var prev: NlCandidate? = null
    var titleBox: NlBox? = null

    fun pickWide(ctx: NlCompCtx): NlCompResult {
        val one = COMPOSITIONS.getValue("ribbon")(ctx)!!; val bb = bboxOf(one.items)
        val fits = min(smax * 1.15f, (w - mx * 2) * .8f / bb.w) >= smin
        return (if (fits) null else COMPOSITIONS.getValue("lines2")(ctx)) ?: one
    }
    fun creditsCandidate(ctx: NlCompCtx, kind: String): NlCandidate {
        val res = (if (kind == "title") null else COMPOSITIONS.getValue("ribbon")(ctx)) ?: pickWide(ctx)
        val bb = bboxOf(res.items)
        val cap = if (kind == "title") smax * 1.15f else smax * .55f
        val s = minOf(cap, (w - mx * 2) * .8f / bb.w, h * .32f / bb.h)
        val bw = bb.w * s; val bh = bb.h * s
        val tb = titleBox
        val cy = if (kind == "title" || tb == null) h * .42f else tb.y1 + bh / 2 + s * .6f
        val box = NlBox(w / 2 - bw / 2, w / 2 + bw / 2, cy - bh / 2, cy + bh / 2)
        if (kind == "title") titleBox = box
        return NlCandidate(0f, "ribbon", res.items, bb, s, w / 2, cy, box)
    }

    return lines.mapIndexed { li, line ->
        val chars = line.chars
        val rng = FxRng(fxHash(chars.joinToString("") { it.ch }) + li * 7919)
        val rnd = { rng.next().toFloat() }
        val visible = chars.count { it.ch.isNotBlank() }
        val fast = visible > 0 && (line.end - line.t) / visible < .22f
        val words = mergeWords(chars, line.words)
        if (words.isEmpty()) return@mapIndexed chars.map { NebbiaCharPos(w / 2, h / 2, smin, 0f) }
        val roles = assignRoles(chars, words)
        val rs = if (fast) ROLE_SCALE_FAST else ROLE_SCALE
        val busy = placed.filter { it.linger > line.t - .3f }.map { p ->
            p.box to (if (p.until <= line.t - .3f) LINGER_WEIGHT
            else if (line.t <= p.fogAt) 1f else .6f + .4f * nClamp((p.until - line.t) / max(1e-3f, p.until - p.fogAt)))
        }
        var best: NlCandidate? = line.credits?.let {
            creditsCandidate(NlCompCtx(makeBlocks(chars, words, words.map { NebbiaRole.SUPPORT }, ROLE_SCALE, 9), 0, chars), it)
        }
        if (best == null) for (maxBlocks in intArrayOf(5, 7)) {
            val blocks = makeBlocks(chars, words, roles, rs, maxBlocks)
            val ctx = NlCompCtx(blocks, max(0, blocks.indexOfFirst { it.role == NebbiaRole.HERO }), chars)
            for ((name, comp) in COMPOSITIONS) {
                if (name !in layouts) continue
                val res = comp(ctx)
                if (res == null || res.items.isEmpty()) continue
                val bb = bboxOf(res.items)
                val maxH = h * (if (name == "ribbon") .28f else .5f); val maxW = (w - mx * 2) * (if (name in SIMPLE_COMPOSITIONS) .94f else .68f)
                val sfit = minOf(maxW / bb.w, maxH / bb.h, smax)
                if (sfit < smin * .75f) continue
                val sizes = floatArrayOf(sfit, sfit * .8f, sfit * .64f, sfit * .5f).filterIndexed { i, v -> i == 0 || v >= smin * .75f }
                for (s in sizes) {
                    val bw = bb.w * s; val bh = bb.h * s
                    for (fx in floatArrayOf(.5f, .3f, .7f)) for (fy in floatArrayOf(.25f, .42f, .58f, .75f)) {
                        val cx = (fx * w).coerceIn(mx + bw / 2, max(mx + bw / 2, w - mx - bw / 2)); val cy = (fy * h).coerceIn(my + bh / 2, max(my + bh / 2, h - my - bh / 2))
                        val box = NlBox(cx - bw / 2, cx + bw / 2, cy - bh / 2, cy + bh / 2)
                        val pad = s * .3f; val padBox = NlBox(box.x0 - pad, box.x1 + pad, box.y0 - pad, box.y1 + pad)
                        var score = 0f
                        for ((b, bw8) in busy) score += overlapArea(padBox, b) / (bw * bh) * 1000 * bw8
                        score -= s / h * 100
                        if (s < smin) score += 40 + (smin - s) / smin * 200
                        score += COMPOSITION_BIAS.getValue(name)
                        score += res.vRot * (if (fast) 10 else 4)
                        if (fast && name !in SIMPLE_COMPOSITIONS) score += 6
                        if (maxBlocks == 7 && blocks.size <= 5) score += 100
                        val rep = recent.lastIndexOf(name)
                        if (rep >= 0) score += floatArrayOf(18f, 9f, 4f)[recent.size - 1 - rep]
                        val pv = prev
                        if (pv != null && abs(pv.cx - cx) < w * .08f && abs(pv.cy - cy) < h * .08f) score += 8
                        score += abs(cy - h * .5f) / h * 8
                        score += rnd() * 8
                        val b0 = best
                        if (b0 == null || score < b0.score) best = NlCandidate(score, name, res.items, bb, s, cx, cy, box)
                    }
                }
            }
        }
        if (best == null) {
            val blocks = makeBlocks(chars, words, roles, ROLE_SCALE_FAST, 9)
            val ctx = NlCompCtx(blocks, 0, chars)
            val res = COMPOSITIONS.getValue("lines3")(ctx) ?: COMPOSITIONS.getValue("lines2")(ctx) ?: COMPOSITIONS.getValue("ribbon")(ctx)!!
            val bb = bboxOf(res.items)
            val s = minOf(smax, (w - mx * 2) / bb.w, (h - my * 2) / bb.h)
            best = NlCandidate(0f, "lines3", res.items, bb, s, w / 2, h / 2, NlBox(w / 2 - bb.w * s / 2, w / 2 + bb.w * s / 2, h / 2 - bb.h * s / 2, h / 2 + bb.h * s / 2))
        }
        val chosen = best!!
        placed += NlPlaced(chosen.box, visibleUntil(li), fogAt(li), max(visibleUntil(li), lingerUntil(li)))
        recent += chosen.name
        if (recent.size > 3) recent.removeAt(0)
        prev = chosen
        val bb = chosen.bb; val s0 = chosen.s; val cx = chosen.cx; val cy = chosen.cy
        val tilt = (rnd() - .5f) * .04f * jitter
        val byK = chosen.items.associateBy { it.k }
        var lastPos = NebbiaCharPos(cx, cy, s0, 0f)
        chars.indices.map { k ->
            val it = byK[k] ?: return@map NebbiaCharPos(lastPos.x, lastPos.y, lastPos.s, 0f)
            val x = cx + (it.x - (bb.x0 + bb.x1) / 2) * s0; val y0 = cy + (it.y - (bb.y0 + bb.y1) / 2) * s0
            val s = it.s * s0 * (1 + (rnd() - .5f) * .08f * jitter)
            val px = x + (rnd() - .5f) * s0 * .04f * jitter
            val py = y0 + (x - cx) * tilt + (rnd() - .5f) * s0 * .05f * jitter
            lastPos = NebbiaCharPos(px, py, s, it.rot + (rnd() - .5f) * .08f * jitter + tilt)
            lastPos
        }
    }
}

