// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火的一句歌词：排版 → 字底色块（12 种）→ 逐字精灵（硬阴影、描边、辉光、RGB 分色、残影、半字拼合、乱码、擦出、光标、下划线）。
// 移植自 hanabi/text/lyricText.ts、blocks.ts、glyphs.ts。字形先画成 ALPHA_8 位图，绘制时用画笔颜色着色。
package com.olbyine.music.ui.hanabi

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 字形

private val UPRIGHT = Regex("[ᄀ-ᇿ⺀-⿿　-〿぀-ヿ㄀-ㇿ㈀-鿿가-힯豈-﫿︰-﹏＀-￯]|[\ud840-\ud8bf][\udc00-\udfff]")
internal fun isUpright(c: String) = UPRIGHT.containsMatchIn(c)

internal object HanabiFont {
    val typeface: Typeface by lazy { Typeface.create(Typeface.DEFAULT, 800, false) }
    private val measurePaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = HanabiFont.typeface; textSize = 100f } }
    private val cache = HashMap<String, Double>()
    fun advance(c: String): Double = synchronized(cache) {
        cache.getOrPut(c) {
            val w = measurePaint.measureText(c) / 100.0
            if (w.isFinite() && w > 0) w else if (c.isBlank()) 0.3 else if (isUpright(c)) 1.0 else 0.6
        }
    }
}

internal class GlyphEntry(val px: Int, val side: Int, val fill: Bitmap?, val fat: Bitmap?, val glow: Bitmap?)

/** 一句歌词用到的字形位图：fill 实心、fat 加粗描边（描边 / 硬阴影用）、glow 柔光。 */
internal class GlyphAtlas(private val outline: Double, private val glow: Boolean) {
    private val entries = HashMap<String, GlyphEntry>()
    private val scrambleEntries = HashMap<String, GlyphEntry>()
    private val sizes = HashMap<String, Int>()
    private val blank = GlyphEntry(1, 1, null, null, null)

    fun want(c: String, px: Int) { sizes[c] = max(sizes[c] ?: 0, px) }

    fun entry(c: String): GlyphEntry {
        if (c.isBlank()) return blank
        return entries.getOrPut(c) { paint(c, max(4, sizes[c] ?: 32), true) }
    }

    fun scramble(c: String, px: Int): GlyphEntry = scrambleEntries.getOrPut(c) { paint(c, max(4, px), false) }

    private fun paint(c: String, px: Int, withGlow: Boolean): GlyphEntry {
        val side = ceil(px * 1.3 + 2 * max(outline * px, if (glow) px * 0.32 else 0.0) + 4).toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = HanabiFont.typeface
            textSize = px.toFloat()
            textAlign = Paint.Align.CENTER
            color = android.graphics.Color.WHITE
        }
        val fm = paint.fontMetrics
        val cx = side / 2f
        val cy = side / 2f - (fm.ascent + fm.descent) / 2f
        fun make(draw: (Canvas) -> kotlin.Unit): Bitmap {
            val b = Bitmap.createBitmap(side, side, Bitmap.Config.ALPHA_8)
            draw(Canvas(b))
            return b
        }
        val fill = make { it.drawText(c, cx, cy, paint) }
        val fat = if (outline > 0) make { canvas ->
            val stroke = Paint(paint).apply {
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = (outline * px * 2).toFloat()
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawText(c, cx, cy, stroke)
        } else null
        val glowBmp = if (glow && withGlow) make { canvas ->
            val g = Paint(paint).apply {
                maskFilter = BlurMaskFilter(max(1f, px * 0.22f), BlurMaskFilter.Blur.NORMAL)
                alpha = 217
            }
            canvas.drawText(c, cx, cy, g)
            canvas.drawText(c, cx, cy, g)
        } else null
        return GlyphEntry(px, side, fill, fat, glowBmp)
    }
}

private val SCRAMBLE_KANA = "アイウエオカキクケコサシスセソタチツテトナニヌネハヒフヘホマミムメモヤユヨラリルレロワヲン＃％＆＊？！◆※".map { it.toString() }
private val SCRAMBLE_LATIN = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789#%&*?!<>/+=".map { it.toString() }

private fun pickScrambleChars(text: String, count: Int, rng: Rng): List<String> {
    val pool = (if (UPRIGHT.containsMatchIn(text)) SCRAMBLE_KANA else SCRAMBLE_LATIN).toMutableList()
    val out = ArrayList<String>()
    while (out.size < count && pool.isNotEmpty()) out += pool.removeAt(floor(rng() * pool.size).toInt().coerceAtMost(pool.size - 1))
    return out
}

// ---------------------------------------------------------------------------------------------
// 逐字时间

private class GraphemeTime(val char: String, val start: Double, val end: Double)

private fun graphemeTimeline(line: HLine): List<GraphemeTime> {
    val chars = graphemes(line.text)
    if (chars.isEmpty()) return emptyList()
    val starts = DoubleArray(chars.size) { Double.NaN }
    val ends = DoubleArray(chars.size) { Double.NaN }
    // 字符偏移 → 字素序号
    val offsets = IntArray(chars.size + 1)
    for (i in chars.indices) offsets[i + 1] = offsets[i] + chars[i].length
    fun graphemeAt(off: Int): Int {
        var i = 0
        while (i < chars.size && offsets[i + 1] <= off) i++
        return i
    }
    var cursor = 0
    for (w in line.words) {
        if (w.text.isEmpty()) continue
        val at = line.text.indexOf(w.text, cursor)
        if (at < 0) continue
        cursor = at + w.text.length
        val g0 = graphemeAt(at)
        val g1 = max(g0 + 1, graphemeAt(at + w.text.length - 1) + 1)
        val n = g1 - g0
        for (k in g0 until min(g1, chars.size)) {
            starts[k] = w.start + (w.end - w.start) * (k - g0) / n
            ends[k] = w.start + (w.end - w.start) * (k - g0 + 1) / n
        }
    }
    val span = max(line.end - line.start, 0.01)
    var last = line.start
    return chars.mapIndexed { i, c ->
        val s = if (starts[i].isNaN()) (if (line.words.isEmpty()) line.start + span * i / chars.size else last) else starts[i]
        val e = if (ends[i].isNaN()) (if (line.words.isEmpty()) line.start + span * (i + 1) / chars.size else s) else ends[i]
        last = e
        GraphemeTime(c, s, e)
    }
}

private class LineWord(val text: String, val start: Int, val end: Int, val blank: Boolean, val space: Boolean, var scale: Double)

private fun lineWords(text: String, count: Int): List<LineWord> {
    val words = ArrayList<LineWord>()
    var cursor = 0
    for (seg in segmentText(text)) {
        val length = graphemes(seg.text).size
        if (length == 0) continue
        val space = seg.text.isBlank()
        words += LineWord(seg.text, cursor, cursor + length, space || !seg.wordLike, space, 1.0)
        cursor += length
    }
    if (cursor == count) return words
    return graphemes(text).mapIndexed { i, c ->
        val space = c.isBlank()
        LineWord(c, i, i + 1, space || c.none { it.isLetterOrDigit() }, space, 1.0)
    }
}

// ---------------------------------------------------------------------------------------------
// 色块

private class BlockParams(val tracking: Double, val wordGap: Double, val lineHeight: Double, val minAdvance: Double, val stairStep: Double, val padding: Double)

private fun blockLayoutParams(style: String, hardShadow: Boolean): BlockParams {
    val p = when (style) {
        "tile" -> BlockParams(0.14, 0.12, 1.3, 0.86, 0.0, 0.1)
        "band" -> BlockParams(0.04, 0.14, 1.42, 0.0, 0.0, 0.3)
        "slant" -> BlockParams(0.04, 0.72, 1.42, 0.0, 0.0, 0.36)
        "double" -> BlockParams(0.04, 0.68, 1.5, 0.0, 0.0, 0.4)
        "pill" -> BlockParams(0.04, 0.6, 1.42, 0.0, 0.0, 0.4)
        "split" -> BlockParams(0.04, 0.58, 1.42, 0.0, 0.0, 0.3)
        "ticket" -> BlockParams(0.05, 0.72, 1.48, 0.0, 0.0, 0.45)
        "marker" -> BlockParams(0.03, 0.14, 1.3, 0.0, 0.0, 0.14)
        "outline" -> BlockParams(0.04, 0.3, 1.55, 0.0, 0.0, 0.32)
        "circle" -> BlockParams(0.24, 0.14, 1.4, 0.95, 0.0, 0.12)
        "stair" -> BlockParams(0.06, 0.12, 1.6, 0.82, 0.16, 0.3)
        else -> BlockParams(0.02, 0.12, 1.12, 0.0, 0.0, 0.1)
    }
    return if (hardShadow) BlockParams(p.tracking, p.wordGap, p.lineHeight, p.minAdvance, p.stairStep, p.padding + 0.08) else p
}

private fun blockTextRole(style: String) = if (style == "none" || style == "outline" || style == "marker") "paper" else "ink"

internal fun darken(color: Int, amount: Double): Int {
    val k = 1 - amount
    fun ch(s: Int) = kotlin.math.round((color shr s and 0xff) * k).toInt()
    return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

private class SpinePoint(val x: Double, val y: Double, val nx: Double, val ny: Double, val s: Double)

private class RunFrame(val cx: Double, val cy: Double, val angle: Double, val length: Double, val thickness: Double, val curved: Boolean, val points: List<SpinePoint>)

private fun runFrame(glyphs: List<PlacedGlyph>, indices: List<Int>, padL: Double, padT: Double): RunFrame? {
    val members = indices.map { glyphs[it] }.filter { !it.blank }
    if (members.isEmpty()) return null
    var sn = 0.0
    var cs = 0.0
    members.forEach { sn += sin(it.angle); cs += cos(it.angle) }
    val angle = atan2(sn, cs)
    val tx = cos(angle); val ty = sin(angle)
    val nx = -ty; val ny = tx
    val o = members[0]
    var minT = Double.POSITIVE_INFINITY; var maxT = Double.NEGATIVE_INFINITY
    var minN = Double.POSITIVE_INFINITY; var maxN = Double.NEGATIVE_INFINITY
    var curved = false
    members.forEach { g ->
        if (abs(atan2(sin(g.angle - angle), cos(g.angle - angle))) > 0.08) curved = true
        val px = g.x - o.x; val py = g.y - o.y
        val pt = px * tx + py * ty
        val pn = px * nx + py * ny
        minT = min(minT, pt - g.advance / 2); maxT = max(maxT, pt + g.advance / 2)
        minN = min(minN, pn - g.size * 0.56); maxN = max(maxN, pn + g.size * 0.56)
    }
    val midT = (minT + maxT) / 2
    val midN = (minN + maxN) / 2
    var points = emptyList<SpinePoint>()
    if (curved) {
        class E(val x: Double, val y: Double, val nx: Double, val ny: Double)
        fun edge(g: PlacedGlyph, side: Int, extra: Double) = E(
            g.x + cos(g.angle) * (g.advance / 2 + extra) * side, g.y + sin(g.angle) * (g.advance / 2 + extra) * side, -sin(g.angle), cos(g.angle),
        )
        val raw = ArrayList<E>()
        raw += edge(members[0], -1, padL)
        for (k in 1 until members.size) {
            val a = edge(members[k - 1], 1, 0.0); val b = edge(members[k], -1, 0.0)
            raw += E((a.x + b.x) / 2, (a.y + b.y) / 2, (a.nx + b.nx) / 2, (a.ny + b.ny) / 2)
        }
        raw += edge(members.last(), 1, padL)
        var s = 0.0
        points = raw.mapIndexed { i, p ->
            if (i > 0) s += hypot(p.x - raw[i - 1].x, p.y - raw[i - 1].y)
            val len = hypot(p.nx, p.ny).takeIf { it > 0 } ?: 1.0
            SpinePoint(p.x, p.y, p.nx / len, p.ny / len, s)
        }
    }
    return RunFrame(o.x + tx * midT + nx * midN, o.y + ty * midT + ny * midN, angle, maxT - minT + padL * 2, maxN - minN + padT * 2 + 0.0, curved, points)
}

private enum class Anchor { center, start, bottom }

private class Part(val color: Int, val lag: Double = 0.0, val ox: Double = 0.0, val oy: Double = 0.0, val slide: Double = 0.0, val back: Boolean = false)

private class Piece(
    val parts: List<Part>,
    val anchor: Anchor,
    val x: Double,
    val y: Double,
    val angle: Double,
    val length: Double,
    val thickness: Double,
    val unit: Double,
    val enterStart: Double,
    val enterDur: Double,
    val exitStart: Double,
    val exitEnd: Double,
    val rand: DoubleArray,
    var toCenterX: Double,
    var toCenterY: Double,
    /** 在本地坐标里画出形状（part 序号，扫出区间 a..b，厚度系数）。 */
    val shape: (Canvas, Paint, Int, Double, Double, Double) -> kotlin.Unit,
    /** 形状自己处理扫出（弧形色带、描框）：位置不做 start 锚点的缩放。 */
    val selfSweep: Boolean = false,
)

private val SWEEP = setOf("band", "slant", "double", "marker", "outline")

private class Blocks(
    private val style: String,
    placement: TextPlacement,
    words: List<LineWord>,
    palette: HanabiPalette,
    private val opacity: Double,
    private val motion: Double,
    private val exit: String,
    seed: String,
    enterStart: DoubleArray,
    exitStart: DoubleArray,
    exitEnd: DoubleArray,
    centerX: Double,
    centerY: Double,
) {
    private val pieces = ArrayList<Piece>()
    private val glyphColor = HashMap<Int, Int>()
    private val perGlyph = style == "tile" || style == "circle" || style == "stair" || style == "marker"
    fun colorOf(i: Int): Int? = glyphColor[i]

    init {
        val colors = palette.blocks.ifEmpty { listOf(palette.accent) }
        fun colorAt(i: Int) = colors[((i % colors.size) + colors.size) % colors.size]
        fun second(i: Int) = if (colors.size > 1) colorAt(i + 1) else darken(colorAt(i), 0.35)
        val rng = Rng("$seed:blocks")
        val glyphs = placement.glyphs
        val fontPx = placement.fontPx
        fun times(indices: List<Int>): DoubleArray {
            var first = Double.POSITIVE_INFINITY; var last = Double.NEGATIVE_INFINITY
            var xs = Double.POSITIVE_INFINITY; var xe = Double.NEGATIVE_INFINITY
            indices.forEach { i ->
                val s = enterStart[i]
                if (!s.isFinite()) return@forEach
                first = min(first, s); last = max(last, s)
                xs = min(xs, exitStart[i]); xe = max(xe, exitEnd[i])
            }
            return doubleArrayOf(first, last, xs, xe)
        }
        fun add(
            parts: List<Part>, anchor: Anchor, x: Double, y: Double, angle: Double, length: Double, thickness: Double, unit: Double,
            es: Double, ed: Double, xs: Double, xe: Double, selfSweep: Boolean = false,
            shape: (Canvas, Paint, Int, Double, Double, Double) -> kotlin.Unit,
        ): Piece {
            val p = Piece(parts, anchor, x, y, angle, length, thickness, unit, es, ed, xs, xe, doubleArrayOf(rng(), rng(), rng(), rng()),
                (centerX - x) / max(1.0, unit), (centerY - y) / max(1.0, unit), shape, selfSweep)
            pieces += p
            return p
        }
        val rect = RectF()
        val stairDrop = HashMap<Int, Double>()
        if (style == "stair") {
            val groups = LinkedHashMap<String, MutableList<Int>>()
            glyphs.forEachIndexed { i, g -> if (!g.blank) groups.getOrPut("${g.row}:${g.word}") { ArrayList() } += i }
            groups.values.forEach { idx ->
                val f = glyphs[idx[0]]
                val nx = -sin(f.angle); val ny = cos(f.angle)
                val bottoms = idx.map { val g = glyphs[it]; (g.x - f.x) * nx + (g.y - f.y) * ny + g.size * 0.56 }
                val lowest = bottoms.max()
                idx.forEachIndexed { k, i -> stairDrop[i] = lowest - bottoms[k] }
            }
        }
        if (perGlyph) {
            var ordinal = 0
            glyphs.forEachIndexed { index, g ->
                if (g.blank || !enterStart[index].isFinite()) return@forEachIndexed
                val color = if (style == "marker") colorAt(g.word) else colorAt(ordinal)
                ordinal++
                val es = enterStart[index] - if (style == "marker") 0.0 else 0.05
                val ed = if (style == "marker") 0.28 else 0.34
                val size = g.size
                glyphColor[index] = color
                when (style) {
                    "tile", "circle" -> {
                        val bw = g.boxW; val bh = g.boxH
                        add(listOf(Part(color)), Anchor.center, g.x, g.y, g.rotation, bw, bh, size, es, ed, exitStart[index], exitEnd[index]) { c, p, _, _, _, _ ->
                            if (style == "tile") {
                                val inset = size * 0.035
                                rect.set((-bw / 2 + inset).toFloat(), (-bh / 2).toFloat(), (bw / 2 - inset).toFloat(), (bh / 2).toFloat())
                                c.drawRoundRect(rect, (size * 0.06).toFloat(), (size * 0.06).toFloat(), p)
                            } else c.drawCircle(0f, 0f, max(size * 0.64, max(bw, bh) * 0.5).toFloat(), p)
                        }
                    }
                    "stair" -> {
                        val tx = cos(g.angle); val ty = sin(g.angle)
                        val nx = -ty; val ny = tx
                        val h = size * 1.12
                        val depth = size * 0.3 + (stairDrop[index] ?: 0.0)
                        val adv = g.advance
                        add(listOf(Part(color)), Anchor.bottom, g.x + nx * (h / 2 + depth), g.y + ny * (h / 2 + depth), g.angle, adv, h + depth, size,
                            es, ed, exitStart[index], exitEnd[index]) { c, p, _, _, _, _ ->
                            c.drawRect((-adv / 2).toFloat(), (-(h + depth)).toFloat(), (adv / 2).toFloat(), 0f, p)
                            val a = p.alpha
                            p.color = android.graphics.Color.WHITE
                            p.alpha = (a * 0.45).toInt()
                            c.drawRect((-adv / 2).toFloat(), (-(h + depth)).toFloat(), (adv / 2).toFloat(), (-(h + depth) + size * 0.07).toFloat(), p)
                        }
                    }
                    else -> { // marker
                        val tx = cos(g.angle); val ty = sin(g.angle)
                        val L = g.advance + size * 0.08
                        val top = size * 0.06; val bottom = size * 0.58; val wob = size * 0.06
                        val path = Path().apply {
                            moveTo(wob.toFloat(), (top + wob * 0.5).toFloat()); lineTo(L.toFloat(), top.toFloat())
                            lineTo((L - wob).toFloat(), bottom.toFloat()); lineTo(0f, (bottom - wob * 0.4).toFloat()); close()
                        }
                        add(listOf(Part(color)), Anchor.start, g.x - tx * L / 2, g.y - ty * L / 2, g.angle, L, size * 0.5, size,
                            es, ed, exitStart[index], exitEnd[index]) { c, p, _, _, _, _ ->
                            p.alpha = (p.alpha * 0.92).toInt()
                            c.drawPath(path, p)
                        }
                    }
                }
            }
        }
        val perWord = style == "slant" || style == "double" || style == "pill" || style == "split" || style == "ticket"
        if (perWord) {
            class G(val indices: MutableList<Int>, val word: Int)
            val groups = ArrayList<G>()
            glyphs.forEachIndexed { i, g ->
                if (g.blank) return@forEachIndexed
                val punct = words.getOrNull(g.word)?.blank ?: false
                val last = groups.lastOrNull()
                val lastG = last?.let { glyphs[it.indices.last()] }
                if (last != null && lastG != null && lastG.row == g.row && (last.word == g.word || punct)) last.indices += i
                else groups += G(mutableListOf(i), g.word)
            }
            groups.forEachIndexed { ordinal, group ->
                val frame = runFrame(glyphs, group.indices, fontPx * (if (style == "pill") 0.26 else 0.2), fontPx * 0.1) ?: return@forEachIndexed
                val t = times(group.indices)
                if (!t[0].isFinite()) return@forEachIndexed
                val color = colorAt(ordinal)
                val color2 = second(ordinal)
                val L = frame.length
                val T = frame.thickness
                val tx = cos(frame.angle); val ty = sin(frame.angle)
                val sweep = style == "slant" || style == "double"
                val es = t[0] - 0.08
                val ed = if (sweep) t[1] - t[0] + 0.42 else 0.44
                val bx = if (sweep) frame.cx - tx * L / 2 else frame.cx
                val by = if (sweep) frame.cy - ty * L / 2 else frame.cy
                group.indices.forEach { glyphColor[it] = color }
                when (style) {
                    "slant" -> {
                        val sk = T * 0.36
                        val path = Path().apply {
                            moveTo((sk / 2).toFloat(), (-T / 2).toFloat()); lineTo((L + sk / 2).toFloat(), (-T / 2).toFloat())
                            lineTo((L - sk / 2).toFloat(), (T / 2).toFloat()); lineTo((-sk / 2).toFloat(), (T / 2).toFloat()); close()
                        }
                        add(listOf(Part(color)), Anchor.start, bx, by, frame.angle, L, T, T / 1.3, es, ed, t[2], t[3]) { c, p, _, _, _, _ -> c.drawPath(path, p) }
                    }
                    "double" -> {
                        val off = T * 0.13
                        add(listOf(Part(color2, lag = 0.09, ox = off, oy = off * 1.1, back = true), Part(color)), Anchor.start, bx, by, frame.angle, L, T, T / 1.3,
                            es, ed, t[2], t[3]) { c, p, _, _, _, _ -> c.drawRect(0f, (-T / 2).toFloat(), L.toFloat(), (T / 2).toFloat(), p) }
                    }
                    "pill" -> add(listOf(Part(color)), Anchor.center, bx, by, frame.angle, L, T, T / 1.3, es, ed, t[2], t[3]) { c, p, _, _, _, _ ->
                        rect.set((-L / 2).toFloat(), (-T / 2).toFloat(), (L / 2).toFloat(), (T / 2).toFloat())
                        c.drawRoundRect(rect, (T / 2).toFloat(), (T / 2).toFloat(), p)
                    }
                    "split" -> add(listOf(Part(color, slide = -1.0), Part(color2, slide = 1.0)), Anchor.center, bx, by, frame.angle, L, T, T / 1.3,
                        es, ed, t[2], t[3]) { c, p, k, _, _, _ ->
                        if (k == 0) c.drawRect((-L / 2).toFloat(), (-T / 2).toFloat(), (L / 2).toFloat(), 0.5f, p)
                        else c.drawRect((-L / 2).toFloat(), 0f, (L / 2).toFloat(), (T / 2).toFloat(), p)
                    }
                    else -> { // ticket
                        val r = T * 0.2
                        val path = Path().apply {
                            moveTo((-L / 2).toFloat(), (-T / 2).toFloat()); lineTo((L / 2).toFloat(), (-T / 2).toFloat()); lineTo((L / 2).toFloat(), (-r).toFloat())
                            arcTo(RectF((L / 2 - r).toFloat(), (-r).toFloat(), (L / 2 + r).toFloat(), r.toFloat()), -90f, -180f)
                            lineTo((L / 2).toFloat(), (T / 2).toFloat()); lineTo((-L / 2).toFloat(), (T / 2).toFloat()); lineTo((-L / 2).toFloat(), r.toFloat())
                            arcTo(RectF((-L / 2 - r).toFloat(), (-r).toFloat(), (-L / 2 + r).toFloat(), r.toFloat()), 90f, -180f)
                            close()
                        }
                        val stubX = L / 2 - min(T * 0.62, L * 0.2)
                        add(listOf(Part(color)), Anchor.center, bx, by, frame.angle, L, T, T / 1.3, es, ed, t[2], t[3]) { c, p, _, _, _, _ ->
                            c.drawPath(path, p)
                            val a = p.alpha
                            p.color = android.graphics.Color.BLACK
                            p.alpha = (a * 0.28).toInt()
                            var y = -T / 2 + T * 0.14
                            while (y < T / 2 - T * 0.1) {
                                c.drawCircle(stubX.toFloat(), y.toFloat(), max(0.8, T * 0.028).toFloat(), p)
                                y += T * 0.16
                            }
                        }
                    }
                }
            }
        }
        if (style == "band" || style == "outline") {
            placement.rows.forEachIndexed { rowIndex, row ->
                val padL = fontPx * (if (style == "band") 0.32 else 0.26)
                val padT = fontPx * (if (style == "band") 0.12 else 0.16)
                val frame = runFrame(glyphs, row, padL, padT) ?: return@forEachIndexed
                val t = times(row)
                if (!t[0].isFinite()) return@forEachIndexed
                val color = colorAt(rowIndex)
                row.forEach { if (!glyphs[it].blank) glyphColor[it] = color }
                val L = frame.length
                val T = frame.thickness
                val tx = cos(frame.angle); val ty = sin(frame.angle)
                val es = t[0] - 0.1
                val ed = t[1] - t[0] + 0.45
                if (style == "band" && frame.curved) {
                    val pts = frame.points
                    val total = pts.last().s.takeIf { it > 0 } ?: 1.0
                    val path = Path()
                    val piece = add(listOf(Part(color)), Anchor.center, 0.0, 0.0, 0.0, L, T, T / 1.3, es, ed, t[2], t[3], selfSweep = true) { c, p, _, a, b, thick ->
                        if (b <= a) return@add
                        val sa = a * total; val sb = b * total
                        fun at(s: Double): SpinePoint {
                            var k = 1
                            while (k < pts.size - 1 && pts[k].s < s) k++
                            val p0 = pts[k - 1]; val p1 = pts[k]
                            val f = if (p1.s > p0.s) clamp01((s - p0.s) / (p1.s - p0.s)) else 0.0
                            return SpinePoint(p0.x + (p1.x - p0.x) * f, p0.y + (p1.y - p0.y) * f, p0.nx + (p1.nx - p0.nx) * f, p0.ny + (p1.ny - p0.ny) * f, s)
                        }
                        val spine = listOf(at(sa)) + pts.filter { it.s > sa && it.s < sb } + at(sb)
                        val half = T / 2 * thick
                        path.reset()
                        spine.forEachIndexed { i, q ->
                            val x = (q.x - q.nx * half).toFloat(); val y = (q.y - q.ny * half).toFloat()
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        for (k in spine.indices.reversed()) path.lineTo((spine[k].x + spine[k].nx * half).toFloat(), (spine[k].y + spine[k].ny * half).toFloat())
                        path.close()
                        c.drawPath(path, p)
                    }
                    piece.toCenterX = 0.0
                    piece.toCenterY = 0.0
                    return@forEachIndexed
                }
                if (style == "band") {
                    val stripe = if (colors.size > 1) second(rowIndex) else null
                    add(listOf(Part(color)), Anchor.start, frame.cx - tx * L / 2, frame.cy - ty * L / 2, frame.angle, L, T, T / 1.3, es, ed, t[2], t[3]) { c, p, _, _, _, _ ->
                        c.drawRect(0f, (-T / 2).toFloat(), L.toFloat(), (T / 2).toFloat(), p)
                        if (stripe != null) {
                            val a = p.alpha
                            p.color = 0xff000000.toInt() or stripe
                            p.alpha = a
                            c.drawRect(0f, (T / 2 - T * 0.1).toFloat(), L.toFloat(), (T / 2).toFloat(), p)
                        }
                    }
                    return@forEachIndexed
                }
                val stroke = max(1.5, T * 0.07)
                val perimeter = 2 * (L + T)
                val corners = arrayOf(doubleArrayOf(-L / 2, -T / 2), doubleArrayOf(L / 2, -T / 2), doubleArrayOf(L / 2, T / 2), doubleArrayOf(-L / 2, T / 2))
                val path = Path()
                fun trace(startCorner: Int, from: Double, to: Double) {
                    var travelled = 0.0
                    var started = false
                    var k = 0
                    while (k < 4 && travelled < to * perimeter) {
                        val a = corners[(startCorner + k) % 4]; val b = corners[(startCorner + k + 1) % 4]
                        val seg = hypot(b[0] - a[0], b[1] - a[1])
                        val s0 = max(from * perimeter, travelled); val s1 = min(to * perimeter, travelled + seg)
                        if (s1 > s0) {
                            val f0 = (s0 - travelled) / seg; val f1 = (s1 - travelled) / seg
                            if (!started) { path.moveTo((a[0] + (b[0] - a[0]) * f0).toFloat(), (a[1] + (b[1] - a[1]) * f0).toFloat()); started = true }
                            path.lineTo((a[0] + (b[0] - a[0]) * f1).toFloat(), (a[1] + (b[1] - a[1]) * f1).toFloat())
                        }
                        travelled += seg
                        k++
                    }
                }
                add(listOf(Part(color)), Anchor.center, frame.cx, frame.cy, frame.angle, L, T, T / 1.3, es, ed, t[2], t[3], selfSweep = true) { c, p, _, a, b, _ ->
                    if (b <= a) return@add
                    path.reset()
                    trace(0, a / 2, b / 2)
                    trace(2, a / 2, b / 2)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = stroke.toFloat()
                    p.strokeJoin = Paint.Join.MITER
                    p.strokeCap = Paint.Cap.SQUARE
                    c.drawPath(path, p)
                    p.style = Paint.Style.FILL
                }
            }
        }
    }

    private val pose = GlyphPose()

    fun draw(canvas: Canvas, paint: Paint, time: Double) {
        for (pass in 0..1) for (piece in pieces) piece.parts.forEachIndexed { k, part ->
            if (part.back != (pass == 0)) return@forEachIndexed
            val t = time - part.lag
            if (t < piece.enterStart || t >= piece.exitEnd) return@forEachIndexed
            val q = clamp01((t - piece.enterStart) / max(1e-3, piece.enterDur))
            val xq = if (piece.exitEnd > piece.exitStart) clamp01((t - piece.exitStart) / (piece.exitEnd - piece.exitStart)) else 0.0
            val tx = cos(piece.angle); val ty = sin(piece.angle)
            var sx = 1.0; var sy = 1.0; var rot = 0.0; var alpha = 1.0; var dx = 0.0; var dy = 0.0
            var a = 0.0; var b = 1.0
            when (style) {
                "tile" -> { val s = easeOutBack(q, 2.2); sx = s; sy = s; rot = (piece.rand[0] - 0.5) * 0.6 * (1 - easeOutCubic(q)); alpha = clamp01(q * 5) }
                "circle" -> { val s = if (q >= 1) 1.0 else 1 - cos(q * PI * 3.5) * exp(-5 * q) * (1 - q); sx = s; sy = s; alpha = clamp01(q * 5) }
                "stair" -> { sy = max(0.0, easeOutBack(q, 1.8)); alpha = clamp01(q * 6) }
                "marker" -> b = easeOutCubic(q)
                "band" -> { b = easeOutQuart(q); sy = if (q < 0.22) 0.14 else 0.14 + 0.86 * easeOutBack((q - 0.22) / 0.78, 1.8) }
                "slant", "double" -> b = easeOutExpo(q)
                "outline" -> b = easeInOutCubic(q)
                "pill" -> { sx = 0.2 + 0.8 * easeOutBack(q, 1.4); sy = max(0.0, easeOutBack(clamp01(q * 1.5), 2.2)); alpha = clamp01(q * 4) }
                "split" -> {
                    val e = easeOutExpo(q)
                    dx = tx * part.slide * (1 - e) * piece.length * 0.7
                    dy = ty * part.slide * (1 - e) * piece.length * 0.7
                    alpha = clamp01(q * 4)
                }
                "ticket" -> { sy = max(0.0, easeOutBack(q, 2.5)); sx = 0.7 + 0.3 * easeOutCubic(q); rot = -0.25 * (1 - easeOutCubic(q)); alpha = clamp01(q * 4) }
            }
            if (xq > 0) {
                val ctx = FxContext(0, 1, piece.rand, piece.toCenterX, piece.toCenterY, tx, ty, motion, 7.0).also { it.time = t - piece.exitStart }
                if (style in SWEEP) {
                    a = max(a, easeInOutCubic(xq))
                    alpha *= if (exit == "blink" || exit == "dissolve") exitPose(exit, xq, ctx, pose).alpha else 1 - clamp01((xq - 0.85) / 0.15)
                } else {
                    exitPose(exit, xq, ctx, pose)
                    dx += pose.dx * piece.unit
                    dy += pose.dy * piece.unit
                    rot += pose.rotation * (if (perGlyph) 1.0 else 0.4)
                    sx *= pose.scaleX
                    sy *= pose.scaleY
                    alpha *= pose.alpha
                }
            }
            if (b <= a || alpha <= 0.001) return@forEachIndexed
            paint.style = Paint.Style.FILL
            paint.color = 0xff000000.toInt() or part.color
            paint.alpha = (255 * clamp01(alpha * opacity)).toInt()
            canvas.save()
            if (piece.selfSweep) {
                canvas.translate((piece.x + dx).toFloat(), (piece.y + dy).toFloat())
                canvas.rotate(Math.toDegrees(piece.angle + rot).toFloat())
                canvas.scale(sx.toFloat(), if (style == "outline") sy.toFloat() else 1f)
                piece.shape(canvas, paint, k, a, b, sy)
            } else {
                var px = piece.x + dx + part.ox
                var py = piece.y + dy + part.oy
                if (piece.anchor == Anchor.start) {
                    px += tx * piece.length * a
                    py += ty * piece.length * a
                    sx *= b - a
                }
                canvas.translate(px.toFloat(), py.toFloat())
                canvas.rotate(Math.toDegrees(piece.angle + rot).toFloat())
                canvas.scale(sx.toFloat(), sy.toFloat())
                piece.shape(canvas, paint, k, a, b, sy)
            }
            canvas.restore()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 文字视图

private const val OUTLINE_WIDTH = 0.085
private const val SHADOW_OFFSET_X = 0.07
private const val SHADOW_OFFSET_Y = 0.085
private const val SHADOW_LAG = 0.045

private class Rig(
    val index: Int,
    val char: String,
    val x: Double,
    val y: Double,
    val size: Double,
    val rotation: Double,
    val angle: Double,
    val tint: Int,
    val sungTint: Int,
    val flashTint: Int,
    val backTint: Int,
    val shadowTint: Int,
    val outlineTint: Int,
    val enterStart: Double,
    val landed: Double,
    val exitStart: Double,
    val exitEnd: Double,
    val sungAt: Double,
    val sungEnd: Double,
    val ctx: FxContext,
) {
    val pose = GlyphPose()
    val sing = SingPose()
    var visible = false
}

private class Underline(val members: List<Rig>, val x: Double, val y: Double, val angle: Double, val length: Double, val thick: Double, val from: Double, val to: Double, val color: Int)

internal class HanabiText(
    width: Double,
    height: Double,
    line: HLine,
    regionWidth: Double,
    regionHeight: Double,
    private val spec: TextSpec,
    private val palette: HanabiPalette,
    seed: String,
    private val enterAt: Double,
    exitAt: Double,
    exitDuration: Double,
    motion: Double,
    blockOpacity: Double,
) {
    private val motion = max(0.0, motion)
    private val glyphs: List<PlacedGlyph>
    private val timeline: List<GraphemeTime>
    private val placement: TextPlacement
    private val blocks: Blocks
    private val atlas: GlyphAtlas
    private val rigs: List<Rig>
    private val rigOf = HashMap<Int, Rig>()
    private val impacts: DoubleArray
    private val shakeAmplitude: Double
    private val underlines = ArrayList<Underline>()
    private val firstStart: Double
    private val lastLanded: Double
    private val enterDuration: Double
    private val enterLanded: DoubleArray
    private val scrambleChars: List<String>
    private val scramblePx: Int
    private val halvesLr: Boolean
    val bounds: Bounds

    init {
        val rng = Rng("$seed:text")
        timeline = graphemeTimeline(line)
        val chars = timeline.map { it.char }
        val words = lineWords(line.text, chars.size)
        val scales = wordScales(words.map { WordInfo(it.text, it.blank, it.space) }, spec.emphasis, seed)
        words.forEachIndexed { i, w -> w.scale = scales[i] }
        val glyphWord = IntArray(chars.size)
        words.forEachIndexed { i, w -> for (g in w.start until w.end) if (g < chars.size) glyphWord[g] = i }
        val inputs = chars.mapIndexed { i, c -> LayoutGlyphInput(c, HanabiFont.advance(c), c.isBlank(), isUpright(c), glyphWord[i]) }
        val bp = blockLayoutParams(spec.block, spec.hardShadow)
        placement = layoutText(
            inputs, words.map { LayoutWordInput(it.start, it.end, it.blank, it.space, it.scale) },
            LayoutParams(spec.layout, regionWidth, regionHeight, spec.heroSize * min(width, height), spec.tilt, seed,
                bp.tracking, bp.wordGap, bp.lineHeight, bp.minAdvance, bp.stairStep, bp.padding),
        )
        glyphs = placement.glyphs
        bounds = placement.bounds
        val centerX = bounds.x + bounds.width / 2
        val centerY = bounds.y + bounds.height / 2
        val visible = glyphs.indices.filter { !glyphs[it].blank }
        val visibleCount = visible.size
        val orderRanks = enterOrder(spec.enter, visibleCount, rng)
        val enterRanks = DoubleArray(chars.size) { -1.0 }
        visible.forEachIndexed { o, i -> enterRanks[i] = orderRanks[o] }
        val firstSung = visible.minOfOrNull { timeline[it].start } ?: Double.POSITIVE_INFINITY
        val deadline = if (firstSung.isFinite()) firstSung else line.start
        val enter = scheduleEnter(spec.enter, enterRanks, enterAt, spec.stagger, deadline)
        enterDuration = enter.duration
        enterLanded = enter.landed
        val exitRanks = DoubleArray(chars.size) { -1.0 }
        val exitShuffle = if (spec.exit == "scatter" || spec.exit == "dissolve") enterOrder("scramble", visibleCount, Rng("$seed:exit-order"))
        else DoubleArray(visibleCount) { it.toDouble() }
        visible.forEachIndexed { o, i -> exitRanks[i] = exitShuffle[o] }
        val exit = scheduleExit(exitRanks, exitAt, exitDuration)
        val arrival = ENTER_ARRIVAL[spec.enter] ?: 0.0
        blocks = Blocks(
            spec.block, placement, words, palette, clamp01(blockOpacity), this.motion, spec.exit, seed,
            DoubleArray(chars.size) { enter.start[it] + enter.duration * arrival }, exit.start, exit.end, centerX, centerY,
        )
        halvesLr = !placement.vertical
        atlas = GlyphAtlas(if (spec.outline) OUTLINE_WIDTH else 0.0, spec.sing == "glow")
        var maxSize = 0
        visible.forEach { i ->
            val px = ceil(glyphs[i].size * 1.12).toInt()
            atlas.want(glyphs[i].char, px)
            maxSize = max(maxSize, px)
        }
        scramblePx = maxSize
        scrambleChars = if (spec.enter == "scramble") pickScrambleChars(line.text, 14, Rng("$seed:scramble")) else emptyList()
        val role = blockTextRole(spec.block)
        val baseInk = if (role == "ink") palette.ink else palette.paper
        val firstBlock = palette.blocks.firstOrNull() ?: palette.accent
        val backdrop = backdropOf(palette)
        val slideDistance = max(regionWidth, regionHeight) * 0.8 / max(1.0, placement.fontPx) + 3
        rigs = visible.mapIndexed { ordinal, index ->
            val g = glyphs[index]
            val under = blocks.colorOf(index)
            val colors = resolveGlyphColors(palette, baseInk, under ?: backdrop)
            val tint = colors.ink
            val outlineTint = if (tint == palette.paper || under == palette.paper) firstBlock else palette.paper
            val shadowTint = when {
                under != null -> darken(under, 0.42)
                spec.outline && outlineTint == firstBlock -> palette.blocks.getOrNull(1) ?: darken(firstBlock, 0.45)
                else -> firstBlock
            }
            Rig(
                index, g.char, g.x, g.y, g.size, g.rotation, g.angle, tint, colors.sung, colors.flash, colors.back, shadowTint, outlineTint,
                enter.start[index], enter.landed[index], exit.start[index], exit.end[index], timeline[index].start, timeline[index].end,
                FxContext(ordinal, visibleCount, doubleArrayOf(rng(), rng(), rng(), rng()), (centerX - g.x) / max(1.0, g.size),
                    (centerY - g.y) / max(1.0, g.size), cos(g.angle), sin(g.angle), this.motion, slideDistance),
            )
        }
        rigs.forEach { rigOf[it.index] = it }
        impacts = if (spec.enter == "stamp") {
            val seen = HashSet<Int>()
            rigs.filter { seen.add(glyphs[it.index].word) }.map { it.enterStart + enter.duration * STAMP_IMPACT }.toDoubleArray()
        } else DoubleArray(0)
        // 不要任何震动：落字震屏关掉
        shakeAmplitude = 0.0
        if (spec.sing == "underline") {
            val groups = LinkedHashMap<Int, MutableList<Int>>()
            rigs.forEach { r ->
                val g = glyphs[r.index]
                val list = groups.getOrPut(g.word) { ArrayList() }
                if (list.isEmpty() || glyphs[list[0]].row == g.row) list += r.index
            }
            groups.values.forEach { indices ->
                val frame = runFrame(glyphs, indices, 0.0, 0.0) ?: return@forEach
                val members = indices.map { rigOf.getValue(it) }
                val tx = cos(frame.angle); val ty = sin(frame.angle)
                val nx = -ty; val ny = tx
                val avg = members.sumOf { it.size } / members.size
                val thick = max(3.0, avg * 0.15)
                val offset = frame.thickness / 2 + thick * 0.4
                underlines += Underline(
                    members, frame.cx - tx * frame.length / 2 + nx * offset, frame.cy - ty * frame.length / 2 + ny * offset,
                    frame.angle, frame.length, thick, members.minOf { it.sungAt }, members.maxOf { it.sungEnd }, members[0].sungTint,
                )
            }
        }
        firstStart = rigs.minOfOrNull { it.enterStart } ?: Double.POSITIVE_INFINITY
        lastLanded = rigs.maxOfOrNull { it.landed } ?: Double.NEGATIVE_INFINITY
    }

    private val scratchEnter = GlyphPose()
    private val scratchExit = GlyphPose()
    private val scratchShadow = GlyphPose()
    private val shake = Pt()
    private var evaluatedAt = Double.NaN

    private fun evaluate(r: Rig, time: Double, lag: Double, out: GlyphPose, singOut: SingPose?): Boolean {
        val t = time - lag
        if (!(t >= r.enterStart) || t >= r.exitEnd) {
            out.reset(); out.alpha = 0.0
            singOut?.reset()
            return false
        }
        r.ctx.time = t - r.enterStart
        enterPose(spec.enter, (t - r.enterStart) / max(1e-3, enterDuration), r.ctx, scratchEnter)
        r.ctx.time = t - r.exitStart
        val span = r.exitEnd - r.exitStart
        exitPose(spec.exit, if (span > 0) (t - r.exitStart) / span else 0.0, r.ctx, scratchExit)
        combinePoses(scratchEnter, scratchExit, out)
        if (singOut != null) {
            if (t >= r.landed) singPose(spec.sing, t - r.sungAt, r.sungEnd - r.sungAt, r.ctx.rand[3], motion, singOut) else singOut.reset()
        }
        return out.alpha > 0.002
    }

    private fun evaluateAll(time: Double) {
        if (time == evaluatedAt) return
        evaluatedAt = time
        if (impacts.isNotEmpty()) stampShake(time, impacts, shakeAmplitude, shake) else { shake.x = 0.0; shake.y = 0.0 }
        rigs.forEach { it.visible = evaluate(it, time, 0.0, it.pose, it.sing) }
    }

    /** 每个字此刻的位置（含空白字）。 */
    fun anchors(time: Double): List<GlyphAnchor> {
        evaluateAll(time)
        return glyphs.mapIndexed { index, g ->
            val r = rigOf[index]
            val tm = timeline[index]
            if (r == null) {
                GlyphAnchor(g.char, g.x + shake.x, g.y + shake.y, g.size, tm.start, tm.end,
                    if (enterLanded[index].isFinite()) enterLanded[index] else enterAt, 0.0, true)
            } else {
                val p = r.pose
                val s = r.sing
                val scale = (abs(p.scaleX * s.scaleX) + abs(p.scaleY * s.scaleY)) / 2 * s.scale
                GlyphAnchor(g.char, r.x + (p.dx + s.dx) * r.size + shake.x, r.y + (p.dy + s.dy) * r.size + shake.y, r.size * scale,
                    r.sungAt, r.sungEnd, r.landed, if (r.visible) clamp01(p.alpha) else 0.0, false)
            }
        }
    }

    fun drawBlocks(canvas: Canvas, paint: Paint, time: Double) {
        evaluateAll(time)
        canvas.save()
        canvas.translate(shake.x.toFloat(), shake.y.toFloat())
        blocks.draw(canvas, paint, time)
        canvas.restore()
    }

    // ---- 字形绘制

    private val matrix = Matrix()
    private val mv = FloatArray(9)
    private val dst = RectF()
    private val src = Rect()
    private val wipePath = Path()

    private fun sprite(
        canvas: Canvas, paint: Paint, bmp: Bitmap?, side: Int, x: Double, y: Double, rotation: Double, sx: Double, sy: Double,
        skew: Double, alpha: Double, color: Int, half: Int = 0, additive: Boolean = false,
    ) {
        if (bmp == null || alpha <= 0.002) return
        val a = cos(rotation) * sx
        val b = sin(rotation) * sx
        val c = -sin(rotation - skew) * sy
        val d = cos(rotation - skew) * sy
        mv[0] = a.toFloat(); mv[1] = c.toFloat(); mv[2] = x.toFloat()
        mv[3] = b.toFloat(); mv[4] = d.toFloat(); mv[5] = y.toFloat()
        mv[6] = 0f; mv[7] = 0f; mv[8] = 1f
        matrix.setValues(mv)
        canvas.save()
        canvas.concat(matrix)
        paint.color = 0xff000000.toInt() or color
        paint.alpha = (255 * clamp01(alpha)).toInt()
        paint.blendMode = if (additive) android.graphics.BlendMode.PLUS else null
        com.olbyine.music.ui.HdrInk.prepare(paint)
        val h = side / 2f
        when (half) {
            0 -> { dst.set(-h, -h, h, h); canvas.drawBitmap(bmp, null, dst, paint) }
            // 左右半（锚在拼缝：左半的右缘 / 右半的左缘在原点）
            1 -> if (halvesLr) { src.set(0, 0, side / 2, side); dst.set(-h, -h, 0f, h); canvas.drawBitmap(bmp, src, dst, paint) }
                else { src.set(0, 0, side, side / 2); dst.set(-h, -h, h, 0f); canvas.drawBitmap(bmp, src, dst, paint) }
            2 -> if (halvesLr) { src.set(side / 2, 0, side, side); dst.set(0f, -h, h, h); canvas.drawBitmap(bmp, src, dst, paint) }
                else { src.set(0, side / 2, side, side); dst.set(-h, 0f, h, h); canvas.drawBitmap(bmp, src, dst, paint) }
        }
        paint.blendMode = null
        canvas.restore()
    }

    fun drawGlyphs(canvas: Canvas, paint: Paint, time: Double) {
        evaluateAll(time)
        canvas.save()
        canvas.translate(shake.x.toFloat(), shake.y.toFloat())
        paint.style = Paint.Style.FILL
        paint.isFilterBitmap = true
        // 擦出：只露出每个字已擦过的部分。
        val wiping = spec.enter == "wipe" && time >= firstStart && time < lastLanded
        if (wiping) {
            wipePath.reset()
            rigs.forEach { r ->
                if (!r.visible) return@forEach
                val p = r.pose
                val g = glyphs[r.index]
                val tx = cos(r.angle); val ty = sin(r.angle)
                val nx = -ty; val ny = tx
                val along = g.advance + r.size * 0.4
                val t0 = -along / 2
                val t1 = t0 + along * p.reveal
                if (t1 <= t0) return@forEach
                val n0 = -r.size * 0.85; val n1 = r.size * 0.85
                val cx = r.x + p.dx * r.size; val cy = r.y + p.dy * r.size
                wipePath.moveTo((cx + tx * t0 + nx * n0).toFloat(), (cy + ty * t0 + ny * n0).toFloat())
                wipePath.lineTo((cx + tx * t1 + nx * n0).toFloat(), (cy + ty * t1 + ny * n0).toFloat())
                wipePath.lineTo((cx + tx * t1 + nx * n1).toFloat(), (cy + ty * t1 + ny * n1).toFloat())
                wipePath.lineTo((cx + tx * t0 + nx * n1).toFloat(), (cy + ty * t0 + ny * n1).toFloat())
                wipePath.close()
            }
            canvas.save()
            canvas.clipPath(wipePath)
        }
        // 层序与原版一致：硬阴影 → 描边 → 辉光 → 特效层 → 本体。
        for (layer in 0..4) for (r in rigs) {
            if (!r.visible) continue
            val p = r.pose
            val s = r.sing
            val size = r.size
            val scrambled = if (p.scramble >= 0 && scrambleChars.isNotEmpty()) atlas.scramble(scrambleChars[p.scramble % scrambleChars.size], scramblePx) else null
            val base0 = atlas.entry(r.char)
            val entry = scrambled ?: base0
            val base = size / base0.px
            val scrambleScale = if (scrambled != null) base0.px.toDouble() / scrambled.px else 1.0
            val x = r.x + (p.dx + s.dx) * size
            val y = r.y + (p.dy + s.dy) * size
            val rotation = r.rotation + p.rotation + s.rotation
            val sx = base * p.scaleX * s.scale * s.scaleX
            val sy = base * p.scaleY * s.scale * s.scaleY
            val splitting = p.split > 0.001 && spec.enter == "split"
            val attach = if (splitting) 1 - clamp01(p.split * 3) else 1.0
            when (layer) {
                0 -> if (spec.hardShadow) {
                    val lagged = if (evaluate(r, time, SHADOW_LAG, scratchShadow, null)) scratchShadow else p
                    val lx = r.x + (lagged.dx + s.dx) * size + SHADOW_OFFSET_X * size
                    val ly = r.y + (lagged.dy + s.dy) * size + SHADOW_OFFSET_Y * size
                    sprite(canvas, paint, entry.fat ?: entry.fill, entry.side, lx, ly, r.rotation + lagged.rotation + s.rotation,
                        base * lagged.scaleX * s.scale * s.scaleX * scrambleScale, base * lagged.scaleY * s.scale * s.scaleY * scrambleScale,
                        lagged.skew, min(p.alpha, lagged.alpha) * attach, r.shadowTint)
                }
                1 -> if (spec.outline && entry.fat != null) {
                    sprite(canvas, paint, entry.fat, entry.side, x, y, rotation, sx * scrambleScale, sy * scrambleScale, p.skew, p.alpha * attach, r.outlineTint)
                }
                2 -> if (spec.sing == "glow" && s.glow > 0 && entry.glow != null) {
                    val k = 1 + 0.14 * s.glow
                    sprite(canvas, paint, entry.glow, entry.side, x, y, rotation, sx * k, sy * k, 0.0, p.alpha * s.glow * 0.95, palette.glow, additive = true)
                }
                3 -> {
                    var tint = mixColor(r.tint, r.sungTint, s.color)
                    tint = mixColor(tint, r.flashTint, s.flash)
                    if (p.backside) tint = r.backTint
                    if (splitting) {
                        val sep = p.split
                        val c = cos(rotation); val sn = sin(rotation)
                        val ax = if (halvesLr) -1.3 * sep else -0.45 * sep
                        val ay = if (halvesLr) -0.45 * sep else -1.3 * sep
                        val ox = (ax * c - ay * sn) * size; val oy = (ax * sn + ay * c) * size
                        sprite(canvas, paint, base0.fill, base0.side, x + ox, y + oy, rotation, sx, sy, p.skew, p.alpha, r.tint, half = 1)
                        sprite(canvas, paint, base0.fill, base0.side, x - ox, y - oy, rotation, sx, sy, p.skew, p.alpha, r.tint, half = 2)
                    } else if (p.rgbSplit > 0.001) {
                        val d = p.rgbSplit * size
                        sprite(canvas, paint, entry.fill, entry.side, x - d, y, rotation, sx * scrambleScale, sy * scrambleScale, p.skew, p.alpha * 0.9, 0xff2850, additive = true)
                        sprite(canvas, paint, entry.fill, entry.side, x + d, y + d * 0.2, rotation, sx * scrambleScale, sy * scrambleScale, p.skew, p.alpha * 0.9, 0x20e8ff, additive = true)
                    } else if (p.blur > 0.01) {
                        val k1 = 1 + 0.16 * p.blur; val k2 = 1 + 0.38 * p.blur
                        sprite(canvas, paint, entry.fill, entry.side, x, y, rotation, sx * k1, sy * k1, p.skew, p.alpha * 0.4 * p.blur, tint)
                        sprite(canvas, paint, entry.fill, entry.side, x, y, rotation, sx * k2, sy * k2, p.skew, p.alpha * 0.22 * p.blur, tint)
                    }
                }
                4 -> if (!splitting) {
                    var tint = mixColor(r.tint, r.sungTint, s.color)
                    tint = mixColor(tint, r.flashTint, s.flash)
                    if (p.backside) tint = r.backTint
                    sprite(canvas, paint, entry.fill, entry.side, x, y, rotation, sx * scrambleScale, sy * scrambleScale, p.skew, p.alpha, tint)
                }
            }
        }
        if (wiping) canvas.restore()
        drawCursor(canvas, paint, time)
        drawUnderlines(canvas, paint, time)
        canvas.restore()
    }

    private fun drawCursor(canvas: Canvas, paint: Paint, time: Double) {
        if (spec.enter != "type" || rigs.isEmpty()) return
        var current: Rig? = null
        for (r in rigs) if (time >= r.enterStart && (current == null || r.enterStart >= current.enterStart)) current = r
        val typing = time < lastLanded
        val exitFrom = rigs.minOf { it.exitStart }
        val hideAt = min(lastLanded + 1.2, exitFrom)
        val blinkOn = typing || floor((time - lastLanded) / 0.28).toInt() % 2 == 0
        val target = current ?: rigs[0]
        if (time < enterAt - 0.25 || time >= hideAt || !blinkOn) return
        val g = glyphs[target.index]
        val tx = cos(target.angle); val ty = sin(target.angle)
        val off = (g.advance / 2 + target.size * 0.1) * (if (current != null) 1 else -1)
        val w = max(2.0, target.size * 0.09)
        val h = target.size * 0.95
        canvas.save()
        canvas.translate((target.x + tx * off).toFloat(), (target.y + ty * off).toFloat())
        canvas.rotate(Math.toDegrees(target.angle).toFloat())
        paint.color = 0xff000000.toInt() or palette.accent
        canvas.drawRect((-w / 2).toFloat(), (-h / 2).toFloat(), (w / 2).toFloat(), (h / 2).toFloat(), paint)
        canvas.restore()
    }

    private fun drawUnderlines(canvas: Canvas, paint: Paint, time: Double) {
        for (u in underlines) {
            val landed = u.members.all { time >= it.landed }
            val grow = clamp01((time - u.from) / max(0.12, u.to - u.from))
            val retract = clamp01((time - u.to - 0.12) / 0.28)
            val head = 1 - (1 - grow).pow(3)
            val tail = retract.pow(3)
            val alpha = u.members.minOf { if (it.visible) it.pose.alpha else 0.0 }
            if (!landed || time < u.from || head <= tail || alpha <= 0.002) continue
            val tx = cos(u.angle); val ty = sin(u.angle)
            val len = u.length * (head - tail)
            val th = u.thick * (1 + 0.5 * (1 - clamp01((time - u.from) / 0.12)))
            canvas.save()
            canvas.translate((u.x + tx * u.length * tail).toFloat(), (u.y + ty * u.length * tail).toFloat())
            canvas.rotate(Math.toDegrees(u.angle).toFloat())
            paint.color = 0xff000000.toInt() or u.color
            paint.alpha = (255 * clamp01(alpha)).toInt()
            canvas.drawRect(0f, (-th / 2).toFloat(), len.toFloat(), (th / 2).toFloat(), paint)
            canvas.restore()
        }
    }
}
