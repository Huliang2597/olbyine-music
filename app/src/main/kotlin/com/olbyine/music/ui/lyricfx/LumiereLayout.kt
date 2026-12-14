// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/text/{wordStyle.ts, lineWrap.ts, windowSlots.ts, windowTiming.ts, lineClearance.ts, keywordColors.ts}
// 歌词窗口的纯计算部分：分词与词字号、四种排版（横竖 × 单行 / 两行）、槽位、时间与缓动、让行。
// 与上游的差别：宽度用 Android Paint 量（上游用 pretext），断行是自己写的贪心（两行时按同样的均衡目标宽度）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// 缓动与时间常量（windowTiming.ts）

internal fun lsmooth(v: Double): Double { val t = v.coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
internal fun lcubic(v: Double): Double { val t = v.coerceIn(0.0, 1.0); return if (t < 0.5) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2 }
internal fun lsine(v: Double): Double = (1 - cos(PI * v.coerceIn(0.0, 1.0))) / 2
internal fun lclamp(v: Double) = v.coerceIn(0.0, 1.0)
internal fun llerp(a: Double, b: Double, k: Double) = a + (b - a) * k

internal const val W_LEAD = 1.2
internal const val W_SLIDE = 1.5
internal const val W_MAX_LAG = 0.6
internal const val TRACK_TIME = 0.45
internal const val TRACK_SAMPLES = 20
internal const val ORBIT = 0.03
internal const val LIGHT_UP = 0.3
internal const val GATHER_LEAD = 1.6
internal const val GATHER = 1.8
internal const val DISSOLVE_FROM = 1.0
internal const val DISSOLVE_SPAN = 2.0
internal val DRIFT_SPEED = doubleArrayOf(0.013, 0.022)
private const val SPOT_WINDOW = 0.3
private const val SPOT_SAMPLES = 8

internal fun slideLag(relative: Int) = when (relative.coerceIn(-2, 2)) { -2 -> 0.0; -1 -> 0.15; 0 -> 0.3; 1 -> 0.5; else -> 0.6 }

/** 0 = 还没唱到，1 = 已唱完（字至少给 80ms）。 */
internal fun glyphProgress(start: Double, end: Double, time: Double) = lclamp((time - start) / max(end - start, 0.08))

/** 点亮瞬间的闪点：attack 秒平滑升起，之后按 decay 秒指数衰减。 */
internal fun flashEnvelope(start: Double, time: Double, decay: Double = 0.5, attack: Double = 0.15): Double {
    val age = time - start
    if (age <= 0) return 0.0
    if (age < attack) { val t = age / attack; return t * t * (3 - 2 * t) }
    return exp(-(age - attack) / decay)
}

/** 崩解的漂离量（以字号为单位）：点亮 delay 秒之后按 age^1.5 加速。 */
internal fun decayAmount(strength: Double, delay: Double, litAt: Double, time: Double): Double {
    val age = time - litAt - delay
    return if (age > 0) strength * 0.08 * age.pow(1.5) else 0.0
}

// ---------------------------------------------------------------------------------------------
// 分词与词字号（wordStyle.ts）

internal class LWordSpan(val text: String, val start: Int, val end: Int, val blank: Boolean)

/** 把一行切成词（字素区间）：ICU 分词，标点、空白不算词。 */
internal fun segmentWords(text: String): List<LWordSpan> {
    if (text.isEmpty()) return emptyList()
    val bi = android.icu.text.BreakIterator.getWordInstance()
    bi.setText(text)
    val out = ArrayList<LWordSpan>()
    var cursor = 0
    var s = bi.first()
    var e = bi.next()
    while (e != android.icu.text.BreakIterator.DONE) {
        val segment = text.substring(s, e)
        val len = splitGraphemes(segment).size
        if (len > 0) {
            val wordLike = bi.ruleStatus >= android.icu.text.BreakIterator.WORD_NONE_LIMIT
            out += LWordSpan(segment, cursor, cursor + len, !wordLike)
            cursor += len
        }
        s = e
        e = bi.next()
    }
    return out
}

internal const val MAX_WORD_SCALE = 1.5

private val FUNCTION_WORDS = "的了在把是我你他她它们和与也就都着过吗呢吧啊呀哦被让给从向到这那之而又很".map { it.toString() }.toSet()
private val MINOR_LATIN = setOf("a", "an", "the", "of", "to", "in", "on", "at", "me", "my", "with", "and", "or", "is", "i", "you", "it", "by", "for")

internal fun wordScales(words: List<LWordSpan>, seed: String): DoubleArray {
    val rng = FxRng(fxHash("$seed:words"))
    fun len(w: LWordSpan) = w.end - w.start
    fun minor(w: LWordSpan) = w.blank || (len(w) == 1 && w.text in FUNCTION_WORDS) || w.text.lowercase() in MINOR_LATIN
    var key = -1
    words.forEachIndexed { i, w -> if (!minor(w) && (key < 0 || len(w) >= len(words[key]))) key = i }
    return DoubleArray(words.size) { i ->
        val w = words[i]
        val jitter = rng.next()
        when {
            w.blank && w.text.isBlank() -> 1.0
            i == key && words.size > 1 -> 1.45
            minor(w) -> 0.62
            else -> 0.85 + jitter * 0.35
        }
    }
}

internal fun wordJags(words: List<LWordSpan>, scales: DoubleArray, seed: String): DoubleArray {
    val rng = FxRng(fxHash("$seed:jags"))
    val keyScale = scales.maxOrNull() ?: 1.0
    return DoubleArray(words.size) { i ->
        val offset = (rng.next() - 0.5) * 2
        val scale = scales[i]
        if (scale == keyScale && words.size > 1) 0.0 else offset * (if (scale < 0.7) 0.32 else 0.2)
    }
}

private val UPRIGHT = Regex("[\\u1100-\\u11ff\\u2e80-\\u2fff\\u3000-\\u303f\\u3040-\\u30ff\\u3100-\\u31ff\\u3200-\\u9fff\\uac00-\\ud7af\\uf900-\\ufaff\\ufe30-\\ufe4f\\uff00-\\uffef]|[\\x{20000}-\\x{3134f}]")

/** 竖排时直立（中日韩字、全角符号），否则侧转 90°。 */
internal fun isUprightGlyph(char: String) = UPRIGHT.containsMatchIn(char)

// ---------------------------------------------------------------------------------------------
// 折行与四种排版（lineWrap.ts）

internal class LBand(val left: Double, val right: Double, val top: Double, val bottom: Double)

internal const val SINGLE_MIN_FIT = 0.8
internal const val MAX_WRAP_LINES = 2
internal const val ROW_PITCH = 1.6
internal const val COLUMN_PITCH = 1.6
internal const val LETTER_SPACING = 0.04

/** Paint 测宽：每个字后面都带字距（含最后一个字）。 */
internal class LMeasurer(private val paint: Paint) {
    private val cache = HashMap<String, Float>()
    fun natural(text: String, px: Double): Double {
        val key = "$px|$text"
        val w = cache.getOrPut(key) {
            paint.textSize = px.toFloat()
            paint.measureText(text) + splitGraphemes(text).size * LETTER_SPACING.toFloat() * px.toFloat()
        }
        return w.toDouble()
    }
}

internal class FlowGlyph(val char: String, val scale: Double, val advance: Double, val upright: Boolean, val jag: Double)

/** 一行在某种朝向、某种折法下的排版：每个字相对整块中心的位置（未缩放的逻辑像素）。 */
internal class LineVariant(
    val px: DoubleArray, val py: DoubleArray, val sx: DoubleArray, val sy: DoubleArray,
    val along: Double, val across: Double, val lines: Int, val inkWidth: Double, val inkHeight: Double,
)

private class Span(val start: Int, val end: Int, val kind: Int) // 0 word, 1 punct, 2 space
private class Unit(val start: Int, var end: Int)
private class Piece(val unit: Unit?, val space: Span?)

private val OPENING = Regex("^[(\\[{（【《「『〈〔［“‘]+$")
private val LETTER_OR_NUMBER = Regex("[\\p{L}\\p{N}]")

private fun spansOf(glyphs: List<FlowGlyph>, words: List<LWordSpan>): List<Span> {
    fun isSpace(i: Int) = glyphs[i].char.isBlank()
    class R(val start: Int, val end: Int, val word: Boolean)
    val ranges = ArrayList<R>()
    var cursor = 0
    for (w in words) {
        val start = max(cursor, min(glyphs.size, w.start))
        val end = min(glyphs.size, w.end)
        for (i in cursor until start) ranges += R(i, i + 1, false)
        if (end > start) ranges += R(start, end, !w.blank)
        cursor = max(cursor, end)
    }
    for (i in cursor until glyphs.size) ranges += R(i, i + 1, false)
    val spans = ArrayList<Span>()
    for (r in ranges) {
        var start = r.start
        var end = r.end
        val lead = ArrayList<Span>()
        val tail = ArrayList<Span>()
        while (start < end && isSpace(start)) { lead += Span(start, start + 1, 2); start++ }
        while (end > start && isSpace(end - 1)) { tail.add(0, Span(end - 1, end, 2)); end-- }
        spans += lead
        if (end > start) spans += Span(start, end, if (r.word) 0 else 1)
        spans += tail
    }
    return spans
}

private fun textOf(glyphs: List<FlowGlyph>, s: Int, e: Int) = buildString { for (i in s until e) append(glyphs[i].char) }

/** 断行单位：词黏上紧挨着的标点，前置标点黏后一个词。 */
private fun unitsOf(glyphs: List<FlowGlyph>, spans: List<Span>): List<Piece> {
    val pieces = ArrayList<Piece>()
    var pendingOpen: Unit? = null
    spans.forEachIndexed { index, span ->
        if (span.kind == 2) {
            pendingOpen?.let { pieces += Piece(it, null) }
            pendingOpen = null
            pieces += Piece(null, span)
            return@forEachIndexed
        }
        val previous = pieces.lastOrNull()
        val next = spans.getOrNull(index + 1)
        if (span.kind == 1) {
            val text = textOf(glyphs, span.start, span.end)
            if (OPENING.matches(text) && next != null && next.kind != 2) {
                val p = pendingOpen
                pendingOpen = if (p != null) Unit(p.start, span.end) else Unit(span.start, span.end)
                return@forEachIndexed
            }
            if (pendingOpen == null && previous?.unit != null && previous.unit.end == span.start) {
                previous.unit.end = span.end
                return@forEachIndexed
            }
        }
        val start = pendingOpen?.start ?: span.start
        pendingOpen = null
        pieces += Piece(Unit(start, span.end), null)
    }
    pendingOpen?.let { pieces += Piece(it, null) }
    return pieces
}

private fun splitLongUnits(glyphs: List<FlowGlyph>, pieces: List<Piece>, advances: DoubleArray, limit: Double): List<Piece> = pieces.flatMap { piece ->
    val unit = piece.unit ?: return@flatMap listOf(piece)
    var extent = 0.0
    for (i in unit.start until unit.end) extent += advances[i]
    if (extent <= limit || unit.end - unit.start < 2) return@flatMap listOf(piece)
    val out = ArrayList<Piece>()
    for (i in unit.start until unit.end) {
        val last = out.lastOrNull()
        if (last?.unit != null && !LETTER_OR_NUMBER.containsMatchIn(glyphs[i].char)) { last.unit.end = i + 1; continue }
        out += Piece(Unit(i, i + 1), null)
    }
    out
}

private class BreakResult(val row: IntArray, val offset: DoubleArray, val lengths: DoubleArray)

/** 断行：贪心填行；两行时目标行宽 = (总宽 + 最宽的单位) / 2 + 一个词间距（与上游同一个均衡目标）。 */
private fun breakLines(glyphs: List<FlowGlyph>, pieces: List<Piece>, advances: DoubleArray, gapOf: (Int) -> Double, lines: Int): BreakResult {
    class Item(val unit: Unit, val gap: Double, val gapStart: Int, val extent: Double)
    val items = ArrayList<Item>()
    var pendingGap = 0.0
    var gapGlyph = -1
    var widest = 0.0
    var widestGap = 0.0
    for (p in pieces) {
        val space = p.space
        if (space != null) {
            val g = gapOf(space.start)
            pendingGap = max(pendingGap, g)
            if (gapGlyph < 0) gapGlyph = space.start
            widestGap = max(widestGap, g)
            continue
        }
        val unit = p.unit!!
        var extent = 0.0
        for (i in unit.start until unit.end) extent += advances[i]
        items += Item(unit, pendingGap, gapGlyph, extent)
        widest = max(widest, extent)
        pendingGap = 0.0
        gapGlyph = -1
    }
    fun walk(maxWidth: Double): List<List<Item>> {
        val rows = ArrayList<MutableList<Item>>()
        var cur = ArrayList<Item>()
        var width = 0.0
        for (item in items) {
            val add = (if (cur.isEmpty()) 0.0 else item.gap) + item.extent
            if (cur.isNotEmpty() && width + add > maxWidth + 1e-6) {
                rows += cur
                cur = ArrayList()
                width = item.extent
                cur += item
            } else {
                width += add
                cur += item
            }
        }
        if (cur.isNotEmpty() || rows.isEmpty()) rows += cur
        return rows
    }
    fun widthOf(row: List<Item>) = row.foldIndexed(0.0) { k, s, it -> s + (if (k == 0) 0.0 else it.gap) + it.extent }
    var rows = walk(Double.POSITIVE_INFINITY)
    if (lines > 1 && rows.size == 1 && rows[0].size > 1) {
        val total = widthOf(rows[0])
        var target = (total + widest) / 2 + widestGap
        if (walk(target).size > lines) target = total / 2 + widest + widestGap
        rows = walk(target)
        if (rows.size > lines) rows = rows.take(lines - 1) + listOf(rows.drop(lines - 1).flatten())
    }
    val row = IntArray(glyphs.size) { -1 }
    val offset = DoubleArray(glyphs.size)
    val lengths = DoubleArray(max(1, rows.size)) { r -> if (r < rows.size) widthOf(rows[r]) else 0.0 }
    rows.forEachIndexed { r, items2 ->
        var cursor = 0.0
        items2.forEachIndexed { k, item ->
            val gap = if (k == 0) 0.0 else item.gap
            val gapStart = cursor
            cursor += gap
            // 词前面的空白字：落在词间距中间（行首则落在行首）。
            var i = item.unit.start - 1
            while (i >= 0 && row[i] == -1 && glyphs[i].char.isBlank()) { row[i] = r; offset[i] = gapStart + gap / 2; i-- }
            var inner = cursor
            for (g in item.unit.start until item.unit.end) {
                row[g] = r
                offset[g] = inner + advances[g] / 2
                inner += advances[g]
            }
            cursor += item.extent
        }
    }
    for (i in glyphs.indices) {
        if (row[i] != -1) continue
        if (i > 0 && row[i - 1] != -1) { row[i] = row[i - 1]; offset[i] = offset[i - 1] + advances[i - 1] / 2 }
    }
    for (i in glyphs.indices.reversed()) {
        if (row[i] != -1) continue
        row[i] = if (i + 1 < glyphs.size && row[i + 1] != -1) row[i + 1] else 0
        offset[i] = if (i + 1 < glyphs.size) max(0.0, offset[i + 1] - advances[i + 1] / 2) else 0.0
    }
    return BreakResult(row, offset, lengths)
}

/** 一行的四种排版：[朝向 0 横 / 1 竖][0 单行 / 1 两行]。横排每行居中、行从上往下；竖排列从右往左。 */
internal fun flowLine(
    measurer: LMeasurer, glyphs: List<FlowGlyph>, words: List<LWordSpan>, heroPx: Double, limitH: Double, limitV: Double,
): Array<Array<LineVariant>> {
    val spans = spansOf(glyphs, words)
    val base = unitsOf(glyphs, spans)
    val horizontal = DoubleArray(glyphs.size) { glyphs[it].advance }
    val vertical = DoubleArray(glyphs.size) { i -> if (glyphs[i].upright) heroPx * glyphs[i].scale * (1 + LETTER_SPACING) else horizontal[i] }
    val gapOf = { i: Int -> val px = heroPx * glyphs[i].scale; measurer.natural("a a", px) - measurer.natural("aa", px) }
    fun variant(orient: Int, lines: Int): LineVariant {
        val adv = if (orient == 0) horizontal else vertical
        val pieces = splitLongUnits(glyphs, base, adv, if (orient == 0) limitH else limitV)
        val b = breakLines(glyphs, pieces, adv, gapOf, lines)
        val count = b.lengths.size
        val along = b.lengths.maxOrNull() ?: 0.0
        val pitch = (if (orient == 0) ROW_PITCH else COLUMN_PITCH) * heroPx
        val n = glyphs.size
        val px = DoubleArray(n); val py = DoubleArray(n); val sx = DoubleArray(n); val sy = DoubleArray(n)
        var inkX = 0.0
        var inkY = 0.0
        for (i in 0 until n) {
            val g = glyphs[i]
            val r = b.row[i]
            val size = heroPx * g.scale
            if (orient == 0) {
                val x = b.offset[i] - b.lengths[r] / 2
                val rowY = (r - (count - 1) / 2.0) * pitch
                px[i] = x; py[i] = rowY + (1 - g.scale) * heroPx * 0.32 + g.jag
                sx[i] = x; sy[i] = rowY
                if (g.char.isNotBlank()) { inkX = max(inkX, abs(px[i]) + adv[i] / 2); inkY = max(inkY, abs(py[i]) + size / 2) }
            } else {
                val columnX = ((count - 1) / 2.0 - r) * pitch
                val y = b.offset[i] - b.lengths[r] / 2
                px[i] = columnX + g.jag * 0.8; py[i] = y
                sx[i] = columnX; sy[i] = y
                if (g.char.isNotBlank()) { inkX = max(inkX, abs(px[i]) + size / 2); inkY = max(inkY, abs(py[i]) + adv[i] / 2) }
            }
        }
        return LineVariant(px, py, sx, sy, along, (count - 1) * pitch + heroPx, count, inkX * 2, inkY * 2)
    }
    return arrayOf(arrayOf(variant(0, 1), variant(0, MAX_WRAP_LINES)), arrayOf(variant(1, 1), variant(1, MAX_WRAP_LINES)))
}

internal fun fitScale(along: Double, budget: Double, scale: Double = 1.0) = min(1.0, budget / max(scale * along, 1e-6))

internal fun shouldWrap(flow: Array<LineVariant>, budget: Double, scale: Double) = flow[1].lines > 1 && scale * flow[0].along * SINGLE_MIN_FIT > budget

internal fun clampInto(center: Double, extent: Double, lo: Double, hi: Double): Double {
    if (extent >= hi - lo) return (lo + hi) / 2
    return min(hi - extent / 2, max(lo + extent / 2, center))
}

// ---------------------------------------------------------------------------------------------
// 槽位（windowSlots.ts）

internal class LSlot(
    @JvmField val dx: Double, @JvmField val dy: Double, @JvmField val scale: Double, @JvmField val alpha: Double,
    @JvmField val orient: Double, @JvmField val rotation: Double, @JvmField val wrap: Double,
) {
    fun copy(dx: Double = this.dx, dy: Double = this.dy, scale: Double = this.scale, alpha: Double = this.alpha, wrap: Double = this.wrap) =
        LSlot(dx, dy, scale, alpha, orient, rotation, wrap)

    fun same(o: LSlot) = dx == o.dx && dy == o.dy && scale == o.scale && alpha == o.alpha && orient == o.orient && rotation == o.rotation && wrap == o.wrap
}

internal class LRegion(val cx: Double, val cy: Double, val w: Double, val h: Double)

/** 纵横交错时一行的自由落点：上一行在上半圈、下一行在下半圈，±2 沿同一方向再推出去、透明。 */
internal fun freePlacements(random: () -> Double, region: LRegion, nextAlpha: Double): Map<Int, LSlot> {
    fun placement(upper: Boolean, alpha: Double): LSlot {
        val angle = if (upper) PI * (1.12 + random() * 0.76) else PI * (0.12 + random() * 0.76)
        val rx = region.w * (0.24 + random() * 0.22)
        val ry = region.h * (0.3 + random() * 0.18)
        val vertical = random() < 0.5
        return LSlot(cos(angle) * rx, sin(angle) * ry, 0.5 + random() * 0.2, alpha, if (vertical) 1.0 else 0.0, (random() - 0.5) * (if (vertical) 0.3 else 0.7), 0.0)
    }
    fun farther(s: LSlot) = LSlot(s.dx * 1.45, s.dy * 1.45, s.scale * 0.85, 0.0, s.orient, s.rotation, s.wrap)
    val previous = placement(true, 0.9)
    val next = placement(false, nextAlpha)
    return mapOf(-1 to previous, 1 to next, -2 to farther(previous), 2 to farther(next))
}

/** 横排、竖排的固定槽位（相对文字区中心，高度单位）。across(offset, scale)：「当前行 + offset」那一行的厚度。 */
internal fun fixedSlot(vertical: Boolean, relative: Int, region: LRegion, fontH: Double, nextAlpha: Double, across: (Int, Double) -> Double): LSlot {
    val orient = if (vertical) 1.0 else 0.0
    if (relative == 0) return LSlot(0.0, 0.0, 1.0, 1.0, orient, 0.0, 0.0)
    val previous = relative < 0
    val far = abs(relative) > 1
    val nearScale = if (vertical) 0.58 else 0.52
    val scale = if (far) (if (vertical) 0.48 else 0.44) else nearScale
    val gPrev = if (vertical) 0.95 else 0.93
    val gNext = if (vertical) 0.88 else 0.735
    val gFarPrev = if (vertical) 0.78 else 0.56
    val gFarNext = if (vertical) 0.7 else 0.56
    val sign = if (previous) -1 else 1
    var offset = across(0, 1.0) / 2 + (if (previous) gPrev else gNext) * fontH
    if (far) offset += across(sign, nearScale) + (if (previous) gFarPrev else gFarNext) * fontH
    offset += across(relative, scale) / 2
    val alpha = if (previous) (if (far) 0.0 else 0.9) else (if (far) 0.0 else nextAlpha)
    return if (vertical) LSlot(-sign * offset, sign * (if (far) 0.07 else 0.03), scale, alpha, orient, 0.0, 0.0)
    else LSlot(sign * region.w * (if (far) 0.24 else 0.16), sign * offset, scale, alpha, orient, 0.0, 0.0)
}

internal const val CROSSED_CLEARANCE = 0.5

internal fun stackX(kind: Int) = if (kind == TYPO_VERTICAL) 1.0 else 0.0

internal fun awayOf(index: Int, c: Int, kind: Int): Double =
    (if (index == c) 0.0 else if (index < c) -1.0 else 1.0) * (if (kind == TYPO_VERTICAL) -1.0 else 1.0)

// ---------------------------------------------------------------------------------------------
// 让行（lineClearance.ts）

private const val AWAY_SOFTNESS = 0.005
internal const val HOLD = 0.018
internal const val PROTECT_FLOOR = 0.4
internal const val PROTECT_MARGIN = 0.5

private fun softAbs(a: Double) = sqrt(a * a + AWAY_SOFTNESS * AWAY_SOFTNESS) - AWAY_SOFTNESS

internal fun awayDrift(drift: Double, away: Double): Double {
    if (away == 0.0) return drift
    val sign = if (away > 0) 1.0 else -1.0
    val along = drift * sign
    return drift + abs(away) * (softAbs(along) - along) * sign
}

internal fun heldDrift(vx: Double, vy: Double, age: Double, axis: Int): Double {
    val speed = hypot(vx, vy)
    if (speed < 1e-9) return 0.0
    val phi = speed * age / HOLD
    val along = HOLD * sin(phi)
    val turn = HOLD * (1 - cos(phi))
    val ux = vx / speed
    val uy = vy / speed
    return if (axis == 0) along * ux - turn * uy else along * uy + turn * ux
}

internal class ProtectBox {
    var line = -1; var x = 0.0; var y = 0.0; var cos = 1.0; var sin = 0.0
    var halfW = 0.0; var halfH = 0.0; var margin = 1.0; var weight = 0.0
}

internal fun protectionAt(boxes: Array<ProtectBox>, count: Int, line: Int, x: Double, y: Double, half: Double): Double {
    var protect = 0.0
    for (i in 0 until count) {
        val b = boxes[i]
        if (b.line == line || b.weight <= 0) continue
        val dx = x - b.x
        val dy = y - b.y
        val u = abs(dx * b.cos + dy * b.sin) - b.halfW - half
        val v = abs(dy * b.cos - dx * b.sin) - b.halfH - half
        val outside = if (u > 0 && v > 0) hypot(u, v) else max(max(u, v), 0.0)
        protect += b.weight * (1 - lsmooth(outside / b.margin))
    }
    return min(1.0, protect)
}

internal fun protectedAlpha(protect: Double) = 1 - (1 - PROTECT_FLOOR) * protect

// ---------------------------------------------------------------------------------------------
// 追字光斑（windowTiming.ts resolveSpotX）

/** 行内的演唱位置 → 坐标：在相邻字心之间插值，对过去 0.3 秒取平均。 */
internal fun resolveSpot(starts: DoubleArray, ends: DoubleArray, centers: DoubleArray, time: Double): Double {
    val n = centers.size
    if (n == 0) return 0.0
    fun position(t: Double): Double { var p = 0.0; for (i in 0 until n) p += glyphProgress(starts[i], ends[i], t); return p }
    fun toX(p: Double): Double {
        val index = (p - 0.5).coerceIn(0.0, (n - 1).toDouble())
        val lower = index.toInt()
        val upper = min(n - 1, lower + 1)
        return centers[lower] + (centers[upper] - centers[lower]) * (index - lower)
    }
    var x = 0.0
    for (s in 0 until SPOT_SAMPLES) x += toX(position(time - SPOT_WINDOW * s / (SPOT_SAMPLES - 1)))
    return x / SPOT_SAMPLES
}

// ---------------------------------------------------------------------------------------------
// 关键字着色（keywordColors.ts）

internal fun keywordLight(light: Rgb, keyword: Rgb, amount: Double): Rgb {
    val kp = peakOf(keyword)
    val hue = if (kp > 1e-4) scaleRgb(keyword, 1 / kp) else L_WHITE
    val mixed = mixRgb(light, hue, amount)
    val peak = peakOf(mixed)
    return if (peak > 1e-4) scaleRgb(mixed, peakOf(light) / peak) else light
}

internal fun keywordBurstColor(burst: Rgb, light: Rgb, keyword: Rgb): Rgb = mixRgb(burst, keywordLight(light, keyword, 0.7), 0.8)

internal const val KEYWORD_HALO_GAIN = 1.25
