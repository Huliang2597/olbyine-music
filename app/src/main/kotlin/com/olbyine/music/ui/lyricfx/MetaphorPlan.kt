// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 隐喻（metaphor）的纯逻辑部分：配色（metaphorPalette.ts）、分词与版式（metaphorLayout.ts）、
// 镜头编排（metaphorProgram.ts）、运镜（metaphorCamera.ts）。渲染后端（GLES / Vulkan）共用这些。
package com.olbyine.music.ui.lyricfx

import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

// ---------------------------------------------------------------------------------------------
// 配色

internal class MetaRgb(val r: Float, val g: Float, val b: Float) {
    fun mix(to: MetaRgb, k: Float) = MetaRgb(r + (to.r - r) * k, g + (to.g - g) * k, b + (to.b - b) * k)
    fun dist(o: MetaRgb) = sqrt((r - o.r) * (r - o.r) + (g - o.g) * (g - o.g) + (b - o.b) * (b - o.b))
    val luma get() = .2126f * r + .7152f * g + .0722f * b
    companion object {
        fun of(c: Int) = MetaRgb(((c shr 16) and 0xff) / 255f, ((c shr 8) and 0xff) / 255f, (c and 0xff) / 255f)
    }
}

internal class MetaPalette(val paper: MetaRgb, val ink: MetaRgb, val accent: MetaRgb, val tone: MetaRgb)

private fun awayFromPaper(color: MetaRgb, paper: MetaRgb, ink: MetaRgb, minD: Float): MetaRgb {
    var out = color
    var k = .2f
    while (out.dist(paper) < minD && k <= .7f + 1e-4f) { out = color.mix(ink, k); k += .1f }
    return out
}

internal fun metaKeywordColor(color: Int, p: MetaPalette) = awayFromPaper(MetaRgb.of(color), p.paper, p.ink, .25f)

internal fun metaPalette(theme: FxTheme, flip: Boolean): MetaPalette {
    var paper = MetaRgb.of(theme.background)
    var ink = MetaRgb.of(theme.primary)
    if (abs(ink.luma - paper.luma) < .18f) ink = if (paper.luma > .5f) MetaRgb(.08f, .08f, .09f) else MetaRgb(.95f, .94f, .9f)
    if (flip) { val t = paper; paper = ink; ink = t }
    val tone = awayFromPaper(MetaRgb.of(theme.secondary), paper, ink, .22f)
    var accent = awayFromPaper(MetaRgb.of(theme.accent), paper, ink, .25f)
    if (accent.dist(ink) < .25f) accent = paper.mix(ink, .42f)
    return MetaPalette(paper, ink, accent, tone)
}

// ---------------------------------------------------------------------------------------------
// 分词与版式

internal class MetaChar(val char: String, val t0: Double, val t1: Double)
internal class MetaToken(val text: String, val chars: MutableList<MetaChar>, val wordLike: Boolean, val space: Boolean)

internal enum class MetaComposition { BLOCK, STAIR, HERO, COLUMN, SCATTER, JUSTIFY }

internal class MetaRect(var x0: Float, var y0: Float, var x1: Float, var y1: Float)

internal class MetaGlyph(
    val char: String, var x: Float, var y: Float, val size: Float, val rot: Float,
    val t0: Double, val t1: Double, val word: Int, val accent: Boolean, val tint: Int?, val seed: Float,
)

internal class MetaWord(var x0: Float, var y0: Float, var x1: Float, var y1: Float, var t0: Double, var t1: Double)

internal class MetaLayout(val composition: MetaComposition, val glyphs: List<MetaGlyph>, val words: List<MetaWord>, val bounds: MetaRect)

/** Intl.Segmenter(word) 的替代：ICU 分词，isWordLike = 含字母或数字。 */
internal fun metaSegments(text: String): List<Pair<String, Boolean>> {
    val out = ArrayList<Pair<String, Boolean>>()
    val bi = BreakIterator.getWordInstance(java.util.Locale.ROOT)
    bi.setText(text)
    var start = bi.first()
    var end = bi.next()
    while (end != BreakIterator.DONE) {
        val seg = text.substring(start, end)
        out += seg to seg.any { it.isLetterOrDigit() }
        start = end; end = bi.next()
    }
    return out
}

private val SPACE_ONLY = Regex("^\\s+$")

internal fun metaTokens(line: FxLine): List<MetaToken> {
    val timeline = lineGraphemes(line)
    val tokens = ArrayList<MetaToken>()
    var cursor = 0
    for ((seg, wordLike) in metaSegments(line.text)) {
        val count = splitGraphemes(seg).size
        val chars = timeline.subList(min(cursor, timeline.size), min(cursor + count, timeline.size)).map { MetaChar(it.text, it.start, it.end) }
        cursor += count
        if (chars.isEmpty()) continue
        tokens += MetaToken(seg, chars.toMutableList(), wordLike, SPACE_ONLY.matches(seg))
    }
    if (cursor < timeline.size) {
        val rest = timeline.subList(cursor, timeline.size).map { MetaChar(it.text, it.start, it.end) }
        val last = tokens.lastOrNull()
        if (last != null) last.chars += rest
        else tokens += MetaToken(rest.joinToString("") { it.char }, rest.toMutableList(), true, false)
    }
    return tokens
}

internal fun metaTextTokens(text: String, time: Double): List<MetaToken> =
    metaSegments(text).map { (seg, wl) ->
        MetaToken(seg, splitGraphemes(seg).map { MetaChar(it, time, time) }.toMutableList(), wl, SPACE_ONLY.matches(seg))
    }.filter { it.chars.isNotEmpty() }

private const val LINE_HEIGHT = 1.14f

private class Placed(val token: MetaToken, val index: Int, val x: Float, val y: Float, val size: Float, val rot: Float, val width: Float)

internal class MetaLayoutInput(
    val tokens: List<MetaToken>,
    val composition: MetaComposition,
    val measure: (String) -> Float,
    val rng: () -> Float,
    val isAccent: ((String) -> Boolean)? = null,
    val tints: List<Int?>? = null,
)

private fun wrapRows(tokens: List<MetaToken>, widths: FloatArray, maxWidth: Float, offset: Int = 0, count: Int = tokens.size): List<List<Int>> {
    val rows = ArrayList<List<Int>>()
    var row = ArrayList<Int>()
    var width = 0f
    for (k in 0 until count) {
        val index = offset + k
        val token = tokens[index]
        if (row.isEmpty() && token.space) continue
        if (row.isNotEmpty() && !token.space && width + widths[index] > maxWidth) { rows += row; row = ArrayList(); width = 0f }
        row += index
        width += widths[index]
    }
    if (row.isNotEmpty()) rows += row
    return rows.map { r -> r.toMutableList().also { t -> while (t.isNotEmpty() && tokens[t.last()].space) t.removeAt(t.lastIndex) } }.filter { it.isNotEmpty() }
}

private fun rowWidth(row: List<Int>, widths: FloatArray, sizes: FloatArray) = row.sumOf { (widths[it] * sizes[it]).toDouble() }.toFloat()

private fun placeRows(
    rows: List<List<Int>>, input: MetaLayoutInput, widths: FloatArray, sizes: FloatArray,
    rowLeft: (Float, Int) -> Float, tokenRot: (Int) -> Float,
): List<Placed> {
    val placed = ArrayList<Placed>()
    var top = 0f
    rows.forEachIndexed { ri, row ->
        val height = row.maxOf { sizes[it] } * LINE_HEIGHT
        var x = rowLeft(rowWidth(row, widths, sizes), ri)
        for (index in row) {
            val w = widths[index] * sizes[index]
            placed += Placed(input.tokens[index], index, x, top - height / 2, sizes[index], tokenRot(index), w)
            x += w
        }
        top -= height
    }
    return placed
}

private val FLAT: (Int) -> Float = { 0f }

private fun placeBlock(input: MetaLayoutInput, widths: FloatArray, total: Float): List<Placed> {
    val sizes = FloatArray(widths.size) { 1f }
    val rows = wrapRows(input.tokens, widths, sqrt(total * 2.2f).coerceIn(3.5f, 11f))
    return placeRows(rows, input, widths, sizes, { w, _ -> -w / 2 }, FLAT)
}

private fun placeStair(input: MetaLayoutInput, widths: FloatArray, total: Float): List<Placed> {
    val sizes = FloatArray(widths.size) { 1f }
    val rows = wrapRows(input.tokens, widths, sqrt(total * 1.4f).coerceIn(3f, 8f))
    val step = .7f + input.rng() * .6f
    return placeRows(rows, input, widths, sizes, { _, ri -> ri * step }, FLAT)
}

private fun placeHero(input: MetaLayoutInput, widths: FloatArray, total: Float): List<Placed> {
    val tokens = input.tokens
    var hero = -1
    tokens.forEachIndexed { i, t -> if (t.wordLike && (hero < 0 || widths[i] >= widths[hero])) hero = i }
    if (hero < 0) return placeBlock(input, widths, total)
    val heroSize = (7f / max(widths[hero], .5f)).coerceIn(1.6f, 3f)
    val heroWidth = widths[hero] * heroSize
    val sizes = FloatArray(widths.size) { if (it == hero) heroSize else 1f }
    val side = max(heroWidth, 4.5f)
    val before = wrapRows(tokens, widths, side, 0, hero)
    val after = wrapRows(tokens, widths, side, hero + 1, tokens.size - hero - 1)
    val rows = before + listOf(listOf(hero)) + after
    return placeRows(rows, input, widths, sizes, { w, ri -> if (ri <= before.size) 0f else heroWidth - w }, FLAT)
}

private fun placeScatter(input: MetaLayoutInput, widths: FloatArray, total: Float): List<Placed> {
    val sizes = FloatArray(widths.size) { if (input.tokens[it].wordLike) .8f + input.rng() * .8f else 1f }
    val scaled = FloatArray(widths.size) { widths[it] * sizes[it] }
    val rows = wrapRows(input.tokens, scaled, sqrt(total * 2f).coerceIn(3.5f, 9f))
    val rots = FloatArray(widths.size) { if (input.tokens[it].space) 0f else (input.rng() - .5f) * .18f }
    val shifts = FloatArray(rows.size) { (input.rng() - .5f) * 2.2f }
    return placeRows(rows, input, widths, sizes, { w, ri -> -w / 2 + shifts[ri] }, { rots[it] })
}

private fun placeJustify(input: MetaLayoutInput, widths: FloatArray, total: Float): List<Placed> {
    val rows = wrapRows(input.tokens, widths, sqrt(total * 1.5f).coerceIn(3f, 8f))
    val unit = FloatArray(widths.size) { 1f }
    val rowWidths = rows.map { rowWidth(it, widths, unit) }
    val target = rowWidths.maxOrNull() ?: 0f
    val sizes = unit.copyOf()
    rows.forEachIndexed { ri, row ->
        val s = (target / max(.5f, rowWidths[ri])).coerceIn(1f, 2.6f)
        for (i in row) sizes[i] = s
    }
    return placeRows(rows, input, widths, sizes, { w, ri -> if (ri % 2 == 0) -target / 2 else target / 2 - w }, FLAT)
}

private class Slot(val c: MetaChar, val x: Float, val y: Float, val size: Float, val rot: Float, val half: Float)

internal fun metaLayout(input: MetaLayoutInput): MetaLayout {
    val tokens = input.tokens
    val widths = FloatArray(tokens.size) { i -> tokens[i].chars.sumOf { input.measure(it.char).toDouble() }.toFloat() }
    val total = widths.sum()
    val glyphs = ArrayList<MetaGlyph>()
    val words = ArrayList<MetaWord>()
    val tints = tokens.mapIndexed { i, t -> if (t.space) null else input.tints?.getOrNull(i) }
    val accents = tokens.mapIndexed { i, t -> !t.space && (tints[i] != null || input.isAccent?.invoke(t.text.trim()) == true) }
    fun pushWord(slots: List<Slot>, accent: Boolean, tint: Int?) {
        if (slots.isEmpty()) return
        val word = words.size
        val r = MetaWord(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (s in slots) {
            r.x0 = min(r.x0, s.x - s.half); r.x1 = max(r.x1, s.x + s.half)
            r.y0 = min(r.y0, s.y - s.size * .55f); r.y1 = max(r.y1, s.y + s.size * .55f)
            r.t0 = min(r.t0, s.c.t0); r.t1 = max(r.t1, s.c.t1)
            glyphs += MetaGlyph(s.c.char, s.x, s.y, s.size, s.rot, s.c.t0, s.c.t1, word, accent, tint, input.rng())
        }
        words += r
    }
    if (input.composition == MetaComposition.COLUMN) {
        val cells = ArrayList<Pair<MetaChar, Int>>()
        tokens.forEachIndexed { i, t -> if (!t.space) t.chars.forEach { cells += it to i } }
        val columns = max(1, ceil(cells.size / 6.0).toInt())
        val perColumn = ceil(cells.size.toDouble() / columns).toInt()
        val byToken = LinkedHashMap<Int, MutableList<Slot>>()
        cells.forEachIndexed { order, (c, i) ->
            val column = order / perColumn
            byToken.getOrPut(i) { ArrayList() } += Slot(c, -column * 1.3f, -(order % perColumn) * 1.08f - column * .5f, 1f, 0f, .5f)
        }
        byToken.forEach { (i, slots) -> pushWord(slots, accents[i], tints[i]) }
    } else {
        val placed = when (input.composition) {
            MetaComposition.STAIR -> placeStair(input, widths, total)
            MetaComposition.HERO -> placeHero(input, widths, total)
            MetaComposition.SCATTER -> placeScatter(input, widths, total)
            MetaComposition.JUSTIFY -> placeJustify(input, widths, total)
            else -> placeBlock(input, widths, total)
        }
        for (p in placed) {
            if (p.token.space) continue
            val cx = p.x + p.width / 2
            val c = cos(p.rot); val s = sin(p.rot)
            var pen = p.x
            val slots = p.token.chars.map { item ->
                val adv = input.measure(item.char) * p.size
                val dx = pen + adv / 2 - cx
                pen += adv
                Slot(item, cx + dx * c, p.y + dx * s, p.size, p.rot, adv / 2)
            }
            pushWord(slots, accents[p.index], tints[p.index])
        }
    }
    if (words.isEmpty()) return MetaLayout(input.composition, glyphs, words, MetaRect(-1f, -.5f, 1f, .5f))
    val b = MetaRect(words.minOf { it.x0 }, words.minOf { it.y0 }, words.maxOf { it.x1 }, words.maxOf { it.y1 })
    val cx = (b.x0 + b.x1) / 2; val cy = (b.y0 + b.y1) / 2
    for (g in glyphs) { g.x -= cx; g.y -= cy }
    for (w in words) { w.x0 -= cx; w.x1 -= cx; w.y0 -= cy; w.y1 -= cy }
    return MetaLayout(input.composition, glyphs, words, MetaRect(b.x0 - cx, b.y0 - cy, b.x1 - cx, b.y1 - cy))
}

// ---------------------------------------------------------------------------------------------
// 镜头编排

internal enum class MetaShotKind { WIDE, CLOSE, FOLLOW, MACRO, DUTCH, VOID, PULLBACK, PUSHIN }
internal enum class MetaTransition { CUT, FLOOD, SMASH }

internal class MetaShot(
    val start: Double, val end: Double, val kind: MetaShotKind, val roll: Float, val offsetX: Float, val offsetY: Float,
    val invert: Boolean, val screenAngle: Float, val seed: Float,
)

internal class MetaCue(
    val lineIndex: Int, val start: Double, val end: Double, val singStart: Double, val singEnd: Double,
    val composition: MetaComposition, var shots: List<MetaShot>, val transition: MetaTransition,
    val chorus: Boolean, val text: String, val loop: Double,
)

internal const val META_PREROLL = .6
internal const val META_TAIL = 2.0
private const val INTERLUDE_MIN = 2.4
private const val MIN_SHOT = .6
private const val MIN_CUE = .15
private val SCREEN_ANGLES = floatArrayOf(.26f, .52f, .79f, 1.31f)
private val CJK_RE = Regex("[぀-ヿ㐀-鿿가-힯ｦ-ﾟ]")

internal fun metaRng(seed: String): () -> Float { val r = FxRng(fxHash(seed)); return { r.next().toFloat() } }

private fun <T> pick(rng: () -> Float, weights: List<Pair<T, Float>>, avoid: T? = null): T {
    val pos = weights.filter { it.second > 0f && it.first != avoid }
    val pool = pos.ifEmpty { weights }
    val total = pool.sumOf { it.second.toDouble() }.toFloat()
    var roll = rng() * total
    for ((k, w) in pool) { roll -= w; if (roll <= 0f) return k }
    return pool.last().first
}

private fun MutableList<Pair<MetaShotKind, Float>>.add(k: MetaShotKind, w: Float) {
    val i = indexOfFirst { it.first == k }
    if (i >= 0) this[i] = k to (this[i].second + w) else this += k to w
}
private fun MutableList<Pair<MetaShotKind, Float>>.set(k: MetaShotKind, w: Float) {
    val i = indexOfFirst { it.first == k }
    if (i >= 0) this[i] = k to w else this += k to w
}

private val FIRST_SHOT = listOf(MetaShotKind.WIDE to 3f, MetaShotKind.CLOSE to 2f, MetaShotKind.DUTCH to 1.5f, MetaShotKind.VOID to .8f, MetaShotKind.FOLLOW to 1.5f)
private val MIDDLE_SHOT = listOf(MetaShotKind.CLOSE to 3f, MetaShotKind.FOLLOW to 2f, MetaShotKind.MACRO to 2f, MetaShotKind.DUTCH to 1.5f, MetaShotKind.WIDE to 1f, MetaShotKind.VOID to .6f)
private val INTERLUDE_SHOT = listOf(MetaShotKind.VOID to 3f, MetaShotKind.MACRO to 2f, MetaShotKind.PULLBACK to 1.5f, MetaShotKind.WIDE to 1.5f, MetaShotKind.DUTCH to 1f)

private class ShotContext(val rng: () -> Float, val negative: Boolean) {
    var chorus = false
    var inverted = 0
    var lastKind: MetaShotKind? = null
    var lastAngle = -1f
}

private fun makeShot(c: ShotContext, start: Double, end: Double, kind: MetaShotKind): MetaShot {
    val rng = c.rng
    fun span(a: Float, b: Float) = a + rng() * (b - a)
    fun sign() = if (rng() < .5f) -1f else 1f
    val chance = if (c.negative) (if (c.chorus) .34f else .2f) else 0f
    val roll0 = rng()
    val invert = c.inverted < 2 && roll0 < chance
    c.inverted = if (invert) c.inverted + 1 else 0
    c.lastKind = kind
    var angle = SCREEN_ANGLES[floor(rng() * SCREEN_ANGLES.size).toInt().coerceIn(0, 3)]
    if (angle == c.lastAngle) angle = SCREEN_ANGLES[(SCREEN_ANGLES.indexOfFirst { it == angle } + 1) % SCREEN_ANGLES.size]
    c.lastAngle = angle
    // shotPose：和上游同样的取数顺序
    val (roll, ox, oy) = when (kind) {
        MetaShotKind.WIDE -> Triple(span(-.05f, .05f), 0f, 0f)
        MetaShotKind.CLOSE -> { val r = span(-.07f, .07f); val x = span(-.08f, .08f); Triple(r, x, span(-.05f, .05f)) }
        MetaShotKind.FOLLOW -> Triple(span(-.03f, .03f), 0f, 0f)
        MetaShotKind.MACRO -> { val s = sign(); val r = s * span(.25f, .6f); val x = span(-.12f, .12f); Triple(r, x, span(-.12f, .12f)) }
        MetaShotKind.DUTCH -> { val s = sign(); val r = s * span(.2f, .4f); Triple(r, span(-.1f, .1f), 0f) }
        MetaShotKind.VOID -> { val r = span(-.04f, .04f); val sx = sign(); val x = sx * span(.18f, .3f); val sy = sign(); Triple(r, x, sy * span(.1f, .22f)) }
        MetaShotKind.PULLBACK -> Triple(span(-.1f, .1f), 0f, 0f)
        MetaShotKind.PUSHIN -> Triple(span(-.12f, .12f), 0f, 0f)
    }
    return MetaShot(start, end, kind, roll, ox, oy, invert, angle, rng())
}

private fun planCuts(start: Double, end: Double, count: Int, onsets: List<Double>): List<Double> {
    val cuts = ArrayList<Double>()
    val spacing = (end - start) / count
    for (i in 1 until count) {
        val ideal = start + spacing * i
        val near = onsets.minByOrNull { abs(it - ideal) } ?: Double.POSITIVE_INFINITY
        val at = if (abs(near - ideal) <= spacing * .4) near else ideal
        val prev = cuts.lastOrNull() ?: start
        if (at - prev >= MIN_SHOT && end - at >= MIN_SHOT) cuts += at
    }
    return cuts
}

private fun lineShots(c: ShotContext, start: Double, end: Double, transition: MetaTransition, line: FxLine, pace: Float): List<MetaShot> {
    val duration = end - start
    val count = (duration * pace * (if (c.chorus) 1.25 else 1.0) / 2.6).roundToInt().coerceIn(1, 7)
    val onsets = line.words.map { it.start }.filter { it > start + MIN_SHOT && it < end - MIN_SHOT }
    val edges = listOf(start) + planCuts(start, end, count, onsets) + listOf(end)
    return (0 until edges.size - 1).map { i ->
        val s = edges[i]; val e = edges[i + 1]
        val last = i == edges.size - 2
        if (i == 0 && transition == MetaTransition.SMASH) return@map makeShot(c, s, e, MetaShotKind.PUSHIN)
        val w = (if (i == 0) FIRST_SHOT else MIDDLE_SHOT).toMutableList()
        if (last && i > 0 && e - s >= 1.4) w.set(MetaShotKind.PULLBACK, 5f)
        if (c.chorus) { w.add(MetaShotKind.MACRO, 1.5f); w.add(MetaShotKind.DUTCH, 1f) }
        makeShot(c, s, e, pick(c.rng, w, c.lastKind))
    }
}

private fun interludeShots(c: ShotContext, start: Double, end: Double, pace: Float): List<MetaShot> {
    val shots = ArrayList<MetaShot>()
    var at = start
    while (end - at > .01) {
        val length = (4.5 + c.rng() * 3.5) / pace
        val next = if (end - (at + length) < 2.5) end else at + length
        shots += makeShot(c, at, next, pick(c.rng, INTERLUDE_SHOT, c.lastKind))
        at = next
    }
    return shots
}

private fun pickComposition(rng: () -> Float, text: String, prev: MetaComposition?): MetaComposition {
    val chars = splitGraphemes(text.replace(Regex("\\s+"), ""))
    val cjk = chars.count { CJK_RE.containsMatchIn(it) }.toFloat() / max(1, chars.size)
    val words = if (cjk > .5f) chars.size / 2f else text.trim().split(Regex("\\s+")).size.toFloat()
    return pick(rng, listOf(
        MetaComposition.BLOCK to 2f,
        MetaComposition.JUSTIFY to (if (words >= 3) 3f else 0f),
        MetaComposition.STAIR to (if (chars.size >= 6) 2f else 0f),
        MetaComposition.HERO to (if (words >= 2) 2.5f else 0f),
        MetaComposition.COLUMN to (if (cjk > .7f && chars.size in 2..16) 2f else 0f),
        MetaComposition.SCATTER to (if (words >= 3) 1.5f else 0f),
    ), prev)
}

private fun pickTransition(rng: () -> Float, enabled: Boolean, intoChorus: Boolean): MetaTransition {
    if (!enabled) return MetaTransition.CUT
    return if (intoChorus) pick(rng, listOf(MetaTransition.FLOOD to 3f, MetaTransition.SMASH to 3f, MetaTransition.CUT to 1.5f))
    else pick(rng, listOf(MetaTransition.CUT to 5.5f, MetaTransition.FLOOD to 1.5f, MetaTransition.SMASH to 1.2f))
}

internal fun metaProgram(lines: List<FxLine>, seed: String, title: String?, cutPace: Float, negative: Boolean, transitions: Boolean, intensity: FxIntensity): List<MetaCue> {
    val rng = metaRng("metaphor:$seed")
    val composeRng = metaRng("metaphor:$seed:compose")
    val transitionRng = metaRng("metaphor:$seed:transition")
    val splitRng = metaRng("metaphor:$seed:split")
    val pace = cutPace * when (intensity) { FxIntensity.CALM -> .75f; FxIntensity.CHAOTIC -> 1.3f; else -> 1f }
    val ctx = ShotContext(rng, negative)
    val cues = ArrayList<MetaCue>()
    val t = title?.trim() ?: ""
    fun pushInterludeCue(start: Double, end: Double, text: String, loop: Double = 0.0) {
        ctx.chorus = false
        val shotsEnd = if (loop > 0) start + loop else end
        val tr = if (cues.isEmpty()) MetaTransition.CUT else pickTransition(transitionRng, transitions, false)
        cues += MetaCue(-1, start, end, start, end, MetaComposition.BLOCK, interludeShots(ctx, start, shotsEnd, pace), tr, false, text, loop)
    }
    fun pushInterlude(start: Double, end: Double, text: String) {
        val endless = end.isInfinite()
        val stop = if (endless) start + 720 else end
        val length = stop - start
        val count = if (length > 36) (length / 24).roundToInt() else 1
        var from = start
        for (i in 1..count) {
            val to = if (i == count) stop else start + length * i / count + (splitRng() - .5) * 6
            pushInterludeCue(from, to, if (i == 1) text else "")
            from = to
        }
        if (endless) pushInterludeCue(stop, Double.POSITIVE_INFINITY, "", 48.0)
    }
    // sungLines
    val sung = ArrayList<FxLine>()
    lines.filter { hasReadableText(it.text) && it.start.isFinite() }.sortedWith(compareBy<FxLine>({ it.start }, { it.index })).forEach {
        val prev = sung.lastOrNull()
        if (prev == null || it.start - prev.start >= .3) sung += it
    }
    if (sung.isEmpty()) { pushInterlude(0.0, Double.POSITIVE_INFINITY, t); return cues }
    var cursor = 0.0
    var composition: MetaComposition? = null
    sung.forEachIndexed { order, line ->
        val begin = max(cursor, line.start - META_PREROLL)
        if (begin - cursor >= INTERLUDE_MIN || (order == 0 && begin - cursor >= 1.2)) {
            pushInterlude(cursor, begin, if (order == 0) t else "")
            cursor = begin
        }
        val start = cursor
        val next = sung.getOrNull(order + 1)
        val singEnd = if (line.end.isFinite()) max(line.end, line.start + .2) else line.start + .2
        val hold = singEnd + META_TAIL
        val nextBegin = next?.let { it.start - META_PREROLL } ?: Double.POSITIVE_INFINITY
        val end = if (nextBegin - hold >= INTERLUDE_MIN) hold else max(nextBegin, start)
        if (end - start < MIN_CUE) return@forEachIndexed
        val chorus = line.isChorus
        val tr = if (cues.isEmpty()) MetaTransition.CUT else pickTransition(transitionRng, transitions, chorus && !ctx.chorus)
        ctx.chorus = chorus
        composition = pickComposition(composeRng, line.text, composition)
        val cue = MetaCue(line.index, start, end, line.start, singEnd, composition!!, emptyList(), tr, chorus, "", 0.0)
        cue.shots = lineShots(ctx, start, end, tr, line, pace)
        cues += cue
        cursor = end
    }
    pushInterlude(cursor, Double.POSITIVE_INFINITY, "")
    return cues
}

internal fun metaFindCue(cues: List<MetaCue>, time: Double): Int {
    var lo = 0; var hi = cues.size - 1
    while (lo < hi) { val mid = (lo + hi + 1) shr 1; if (cues[mid].start <= time) lo = mid else hi = mid - 1 }
    return lo
}

internal fun metaCueTime(cue: MetaCue, time: Double) =
    if (cue.loop > 0) cue.start + (((time - cue.start) % cue.loop) + cue.loop) % cue.loop else time

internal fun metaFindShot(cue: MetaCue, cueTime: Double): MetaShot {
    for (i in cue.shots.size - 1 downTo 1) if (cue.shots[i].start <= cueTime) return cue.shots[i]
    return cue.shots[0]
}

// ---------------------------------------------------------------------------------------------
// 运镜

internal class MetaPose(var x: Float, var y: Float, var distance: Float, var roll: Float, var fov: Float) {
    fun copy() = MetaPose(x, y, distance, roll, fov)
}

internal const val META_FOV = 30f
internal val META_EMPTY_STAGE = MetaRect(-4.5f, -2.6f, 4.5f, 2.6f)
private val HALF_FOV_TAN = tan(META_FOV * PI.toFloat() / 360f)

private class Focus(val x: Float, val y: Float, val width: Float, val height: Float)

private fun rectFocus(x0: Float, y0: Float, x1: Float, y1: Float) = Focus((x0 + x1) / 2, (y0 + y1) / 2, max(1.6f, x1 - x0), max(1.2f, y1 - y0))
private fun rectFocus(r: MetaRect) = rectFocus(r.x0, r.y0, r.x1, r.y1)
private fun rectFocus(r: MetaWord) = rectFocus(r.x0, r.y0, r.x1, r.y1)

private fun wordIndexAt(layout: MetaLayout, time: Double): Int {
    var found = 0
    var latest = Double.NEGATIVE_INFINITY
    layout.words.forEachIndexed { i, w -> if (w.t0 <= time && w.t0 >= latest) { latest = w.t0; found = i } }
    return found
}

private fun emptyFocus(b: MetaRect, seed: Float): Focus {
    val w = b.x1 - b.x0; val h = b.y1 - b.y0
    return Focus(b.x0 + w * (.2f + .6f * seed), b.y0 + h * (.2f + .6f * ((seed * 7.31f) % 1f)), w * .3f, h * .3f)
}

private fun wordFocus(layout: MetaLayout, time: Double, seed: Float) =
    if (layout.words.isEmpty()) emptyFocus(layout.bounds, seed) else rectFocus(layout.words[wordIndexAt(layout, time)])

private fun glyphAt(layout: MetaLayout, time: Double): MetaGlyph {
    var found = layout.glyphs[0]
    for (g in layout.glyphs) if (g.t0 <= time && g.t0 >= found.t0) found = g
    return found
}

private fun glyphFocus(layout: MetaLayout, time: Double, seed: Float): Focus {
    if (layout.glyphs.isEmpty()) return emptyFocus(layout.bounds, seed)
    val g = glyphAt(layout, time)
    return Focus(g.x, g.y, g.size * .9f, g.size * .9f)
}

private fun macroWord(layout: MetaLayout, shot: MetaShot) = if (layout.glyphs.isEmpty()) -1 else glyphAt(layout, shot.start).word

private fun macroFollowWord(layout: MetaLayout, shot: MetaShot, time: Double): Int {
    val anchor = macroWord(layout, shot)
    if (anchor < 0) return -1
    val cur = wordIndexAt(layout, time)
    return if (cur != anchor && layout.words[cur].t0 > layout.words[anchor].t0) cur else -1
}

private fun fitDistance(f: Focus, margin: Float, aspect: Float) = max(f.height / 2, f.width / (2 * max(.2f, aspect))) * margin / HALF_FOV_TAN

private fun stepAt(shot: MetaShot, layout: MetaLayout, time: Double, steps: Int): Int {
    val onsets = layout.words.map { it.t0 }.distinct().filter { it > shot.start + .3 && it < shot.end - .3 }.sorted()
    val times = ArrayList<Double>()
    if (onsets.size >= steps) for (i in 0 until steps) times += onsets[i * onsets.size / steps]
    else for (i in 1..steps) times += shot.start + (shot.end - shot.start) * i / (steps + 1)
    return times.count { it <= time }
}

private fun wobble(time: Double, phase: Float) = (sin(time * .23 + phase) * .6 + sin(time * .37 + phase * 2.3) * .4).toFloat()

internal fun metaPlannedPose(shot: MetaShot, layout: MetaLayout, time: Double, aspect: Float, motion: Float): MetaPose {
    val u = ((time - shot.start) / max(.001, shot.end - shot.start)).toFloat().coerceIn(0f, 1f)
    val creep = 1f - .035f * motion * u
    val whole = rectFocus(layout.bounds)
    var focus = whole
    var roll = shot.roll
    val distance: Float = when (shot.kind) {
        MetaShotKind.WIDE -> fitDistance(whole, 1.1f, aspect) * creep
        MetaShotKind.CLOSE -> { focus = wordFocus(layout, shot.start, shot.seed); fitDistance(focus, 1.3f, aspect) * creep }
        MetaShotKind.FOLLOW -> { focus = wordFocus(layout, time, shot.seed); fitDistance(focus, 1.45f, aspect) }
        MetaShotKind.MACRO -> {
            val following = macroFollowWord(layout, shot, time)
            if (following >= 0) {
                focus = rectFocus(layout.words[following]); roll *= .12f
                fitDistance(focus, 1.3f, aspect) * creep
            } else {
                focus = glyphFocus(layout, shot.start, shot.seed)
                roll += .03f * motion * (u - .5f)
                fitDistance(focus, .8f, aspect) * creep
            }
        }
        MetaShotKind.DUTCH -> fitDistance(whole, 1.1f, aspect) * creep
        MetaShotKind.VOID -> fitDistance(whole, 1.85f, aspect) * (2 - creep)
        MetaShotKind.PULLBACK -> {
            val near = wordFocus(layout, shot.start, shot.seed)
            val out = stepAt(shot, layout, time, 3) / 3f
            focus = Focus(lerp(near.x, whole.x, out), lerp(near.y, whole.y, out), whole.width, whole.height)
            lerp(fitDistance(near, 1.15f, aspect), fitDistance(whole, 1.4f, aspect), out)
        }
        MetaShotKind.PUSHIN -> {
            val near = wordFocus(layout, shot.start, shot.seed)
            val into = min(3, floor(max(0.0, time - shot.start) / .16).toInt()) / 3f
            focus = Focus(lerp(whole.x, near.x, into), lerp(whole.y, near.y, into), near.width, near.height)
            lerp(fitDistance(whole, 3.2f, aspect), fitDistance(near, 1.3f, aspect), into) * creep
        }
    }
    val visible = 2 * distance * HALF_FOV_TAN
    val phase = shot.seed * 40
    val drift = .008f * motion * visible
    return MetaPose(
        focus.x - shot.offsetX * visible + wobble(time, phase) * drift,
        focus.y - shot.offsetY * visible + wobble(time, phase + 11) * drift,
        distance,
        roll + wobble(time, phase + 23) * .004f * motion,
        META_FOV,
    )
}

// ---- 让唱到的字留在画里（keep-in-frame）----

private const val KEEP_OUT = .97f
private const val KEEP_IN = .9f

private class Framed(val half: FloatArray, val low: FloatArray, val high: FloatArray)

private fun frameOf(pose: MetaPose, x0: Float, y0: Float, x1: Float, y1: Float, aspect: Float, inner: Float): Framed {
    val hh = pose.distance * tan(pose.fov * PI.toFloat() / 360f)
    val half = floatArrayOf(hh * aspect * inner, hh * inner)
    val c = cos(pose.roll); val s = sin(pose.roll)
    val low = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    val high = floatArrayOf(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
    for (x in floatArrayOf(x0, x1)) for (y in floatArrayOf(y0, y1)) {
        val dx = x - pose.x; val dy = y - pose.y
        val a0 = dx * c + dy * s; val a1 = -dx * s + dy * c
        low[0] = min(low[0], a0); high[0] = max(high[0], a0)
        low[1] = min(low[1], a1); high[1] = max(high[1], a1)
    }
    return Framed(half, low, high)
}

private fun fits(pose: MetaPose, r: FloatArray, aspect: Float, inner: Float): Boolean {
    val f = frameOf(pose, r[0], r[1], r[2], r[3], aspect, inner)
    return f.high[0] - f.low[0] <= 2 * f.half[0] && f.high[1] - f.low[1] <= 2 * f.half[1]
}

private fun fitShift(pose: MetaPose, r: FloatArray, aspect: Float, inner: Float, out: FloatArray): FloatArray {
    val f = frameOf(pose, r[0], r[1], r[2], r[3], aspect, inner)
    for (axis in 0..1) {
        val size = f.high[axis] - f.low[axis]
        val full = f.half[axis] / inner
        out[axis] = if (size > 2 * full) {
            val room = f.half[axis] * .5f
            val center = (f.low[axis] + f.high[axis]) / 2
            if (center > room) center - room else if (center < -room) center + room else 0f
        } else {
            val limit = max(f.half[axis], size / 2)
            if (f.high[axis] > limit) f.high[axis] - limit else if (f.low[axis] < -limit) f.low[axis] + limit else 0f
        }
    }
    return out
}

private fun MetaWord.box() = floatArrayOf(x0, y0, x1, y1)

private fun shiftPose(p: MetaPose, sx: Float, sy: Float): MetaPose {
    if (sx == 0f && sy == 0f) return p
    val c = cos(p.roll); val s = sin(p.roll)
    return MetaPose(p.x + sx * c - sy * s, p.y + sx * s + sy * c, p.distance, p.roll, p.fov)
}

/** resolveMetaphorPose：计划好的机位，再按需平移，让正在唱的词不出画。每个版式各记一条轨迹。 */
internal class MetaCameraTracker {
    private class Track(
        val shot: MetaShot, val aspect: Float, val motion: Float, val skip: MetaWord?, val order: List<MetaWord>,
        val times: List<Double>, var next: Int = 0, var still: MetaPose? = null, var shiftX: Float = 0f, var shiftY: Float = 0f,
    )
    private val tracks = java.util.WeakHashMap<MetaLayout, Track>()
    private val need = FloatArray(2)
    private val scratch = FloatArray(2)

    private fun sungUnitAt(units: List<MetaWord>, at: Double): MetaWord? {
        var found: MetaWord? = null
        for (u in units) if (u.t0 <= at && (found == null || u.t0 >= found.t0)) found = u
        return if (found != null && at < max(found.t1, found.t0 + .3)) found else null
    }

    private fun checkpoints(shot: MetaShot, units: List<MetaWord>): List<Double> {
        val times = units.map { it.t0 }.toMutableList()
        if (shot.kind == MetaShotKind.PULLBACK) for (s in 1..3) times += shot.start + (shot.end - shot.start) * s / 4
        if (shot.kind == MetaShotKind.PUSHIN) times += shot.start + 3 * .16
        return listOf(shot.start) + times.distinct().filter { it > shot.start }.sorted()
    }

    private fun trackFor(shot: MetaShot, layout: MetaLayout, time: Double, aspect: Float, motion: Float): Track {
        val t = tracks[layout]
        if (t != null && t.shot === shot && t.aspect == aspect && t.motion == motion && time >= (if (t.next > 0) t.times[t.next - 1] else shot.start)) return t
        val anchor = if (shot.kind == MetaShotKind.MACRO) macroWord(layout, shot) else -1
        val fresh = Track(shot, aspect, motion, if (anchor >= 0) layout.words[anchor] else null, layout.words.sortedBy { it.t0 }, checkpoints(shot, layout.words))
        tracks[layout] = fresh
        return fresh
    }

    private fun outside(pose: MetaPose, unit: MetaWord, aspect: Float, out: FloatArray): Boolean {
        fitShift(pose, unit.box(), aspect, KEEP_OUT, out)
        return out[0] != 0f || out[1] != 0f
    }

    private fun placeTarget(shot: MetaShot, order: List<MetaWord>, unit: MetaWord, poses: List<MetaPose>, aspect: Float): FloatArray {
        if (shot.kind != MetaShotKind.CLOSE && shot.kind != MetaShotKind.PUSHIN) return unit.box()
        var target = unit.box()
        for (i in order.indexOf(unit) + 1 until order.size) {
            val n = order[i]
            val grown = floatArrayOf(min(target[0], n.x0), min(target[1], n.y0), max(target[2], n.x1), max(target[3], n.y1))
            if (!poses.all { fits(it, grown, aspect, KEEP_IN) }) break
            target = grown
        }
        return target
    }

    private fun advance(track: Track, shot: MetaShot, layout: MetaLayout, aspect: Float, motion: Float) {
        val at = track.times[track.next]
        track.next++
        val still = metaPlannedPose(shot, layout, at, aspect, 0f)
        val prev = track.still
        track.still = still
        if (prev != null && (still.x != prev.x || still.y != prev.y || still.distance != prev.distance)) { track.shiftX = 0f; track.shiftY = 0f }
        val unit = sungUnitAt(layout.words, at) ?: return
        if (unit === track.skip) return
        val planned = metaPlannedPose(shot, layout, at, aspect, motion)
        val until = minOf(track.times.getOrNull(track.next) ?: shot.end, max(unit.t1, unit.t0 + .3), shot.end) - 1e-3
        val later = if (until > at) metaPlannedPose(shot, layout, until, aspect, motion) else planned
        if (!outside(shiftPose(planned, track.shiftX, track.shiftY), unit, aspect, need) &&
            !outside(shiftPose(later, track.shiftX, track.shiftY), unit, aspect, need)) return
        fitShift(planned, placeTarget(shot, track.order, unit, listOf(planned, later), aspect), aspect, KEEP_IN, need)
        if (outside(shiftPose(later, need[0], need[1]), unit, aspect, scratch)) fitShift(later, unit.box(), aspect, KEEP_IN, need)
        val visible = 2 * planned.distance * tan(planned.fov * PI.toFloat() / 360f) * min(1f, aspect)
        if (hypot(need[0] - track.shiftX, need[1] - track.shiftY) < .06f * visible) return
        track.shiftX = need[0]; track.shiftY = need[1]
    }

    fun pose(shot: MetaShot, layout: MetaLayout, time: Double, aspect: Float, motion: Float): MetaPose {
        val pose = metaPlannedPose(shot, layout, time, aspect, motion)
        if (time < shot.start || (layout.words.isEmpty() && layout.glyphs.isEmpty())) return pose
        val track = trackFor(shot, layout, time, aspect, motion)
        while (track.next < track.times.size && track.times[track.next] <= time) advance(track, shot, layout, aspect, motion)
        return shiftPose(pose, track.shiftX, track.shiftY)
    }
}

internal fun metaStillPose(layout: MetaLayout, aspect: Float): MetaPose {
    val whole = rectFocus(layout.bounds)
    return MetaPose(whole.x, whole.y, fitDistance(whole, 1.1f, aspect), 0f, META_FOV)
}

/** 漫墨转场：进入时从 1.15 回落，下一句是漫墨时提前 0.7 秒涨起。 */
internal fun metaFlood(cues: List<MetaCue>, index: Int, time: Double): Float {
    var flood = 0f
    val cue = cues[index]
    val since = time - cue.start
    if (since >= 0 && cue.transition == MetaTransition.FLOOD && since < .9) flood = 1.15f * (1 - easeOutCubic((since / .9).toFloat()))
    if (index + 1 < cues.size) {
        val next = cues[index + 1]
        val until = next.start - time
        if (next.transition == MetaTransition.FLOOD && until < .7) flood = max(flood, 1.15f * (1 - (until / .7).toFloat()).pow(2))
    }
    return flood
}

internal fun metaReveal(cue: MetaCue, time: Double) = ((time - cue.start) / .5 + (if (cue.lineIndex < 0) 1 else 0)).toFloat().coerceIn(0f, 1f)

internal fun metaMelt(cue: MetaCue, time: Double): Float {
    if (cue.lineIndex < 0 || cue.end - cue.singEnd < META_TAIL * .6) return 0f
    val from = max(cue.singEnd + .3, cue.end - 1.5)
    return ((time - from) / max(.05, cue.end - from)).toFloat().coerceIn(0f, 1f)
}

// ---------------------------------------------------------------------------------------------
// 形状（metaphorShapes.ts）：融球、环、条、弧、波；每个实例 10 个浮点，交给着色器画进墨场。

internal const val META_STRIDE = 10
internal const val META_CAPACITY = 1024
internal const val META_DYNAMIC_RESERVE = 384
internal const val META_BLOB = 0
internal const val META_RING = 1
internal const val META_BAR = 2
internal const val META_ARC = 3
internal const val META_WAVE = 4
private const val TAU = (PI * 2).toFloat()

internal class MetaShape(
    val shape: Int,
    var x: Float = 0f, var y: Float = 0f, var sx: Float = 1f, var sy: Float = 1f, var param: Float = 0f,
    var born: Double = 0.0, var rot: Float = 0f, var ink: Float = 0f, var tone: Float = 0f, var accent: Float = 0f,
    var ampX: Float = 0f, var ampY: Float = 0f, var w1: Float = 0f, var w2: Float = 0f, var p1: Float = 0f, var p2: Float = 0f,
    var parent: Int = -1, var orbit: Float = 0f, var orbitSpeed: Float = 0f, var steady: Boolean = false, var pulse: Float = 0f,
) {
    fun copy() = MetaShape(shape, x, y, sx, sy, param, born, rot, ink, tone, accent, ampX, ampY, w1, w2, p1, p2, parent, orbit, orbitSpeed, steady, pulse)
}

/** make()：上游先算好调用处的字段，再取 w1 w2 p1 p2 四个随机数。 */
private fun MetaShape.wobbled(rng: () -> Float): MetaShape {
    w1 = .06f + rng() * .1f; w2 = .06f + rng() * .1f; p1 = rng() * TAU; p2 = rng() * TAU
    return this
}

private class Stage(val halfW: Float, val halfH: Float, val reach: Float)
private fun stageOf(b: MetaRect): Stage { val hw = (b.x1 - b.x0) / 2; val hh = (b.y1 - b.y0) / 2; return Stage(hw, hh, maxOf(hw, hh, 2f)) }

private fun outsidePoint(s: Stage, rng: () -> Float, pad: Float, far: Float): FloatArray {
    val a = rng() * TAU
    val c = cos(a); val sn = sin(a)
    val edge = min((s.halfW + pad) / max(.001f, abs(c)), (s.halfH + pad) / max(.001f, abs(sn)))
    val r = edge + rng() * far
    return floatArrayOf(c * r, sn * r)
}

internal fun metaPlanShapes(bounds: MetaRect, rng: () -> Float, amount: Float, interlude: Boolean): List<MetaShape> {
    val shapes = ArrayList<MetaShape>()
    val st = stageOf(bounds)
    val halfW = st.halfW; val halfH = st.halfH; val reach = st.reach
    val scale = amount * (if (interlude) 1.5f else 1f)
    fun count(base: Float) = (base * scale + rng() * .6f * min(1f, scale)).roundToInt()
    fun span(a: Float, b: Float) = a + rng() * (b - a)
    fun around(a: Float, b: Float): FloatArray {
        val ang = rng() * TAU
        val r = span(a, b)
        return floatArrayOf(cos(ang) * r * (halfW / reach + .6f), sin(ang) * r * (halfH / reach + .6f))
    }
    for (i in count(4f) downTo 1) {
        val r = span(.5f, 1.4f) * reach
        val p = around(reach * .5f, reach * 2.4f)
        val tone = span(.5f, 1f); val ax = span(.3f, 1.2f); val ay = span(.3f, 1f)
        shapes += MetaShape(META_BLOB, x = p[0], y = p[1], sx = r, sy = r, tone = tone, ampX = ax, ampY = ay, pulse = .5f).wobbled(rng)
    }
    val inkCount = if (interlude) min(2, count(1.2f)) else count(3f)
    for (i in inkCount downTo 1) {
        val r = (if (interlude) span(.1f, .24f) else span(.25f, .7f)) * reach
        val ax = span(.2f, .9f); val ay = span(.2f, .8f)
        val p = if (interlude) around(reach * .2f, reach * 1.6f) else outsidePoint(st, rng, r * 1.4f + .2f + max(ax, ay) * 2f, reach)
        val parent = shapes.size
        shapes += MetaShape(META_BLOB, x = p[0], y = p[1], sx = r, sy = r, ink = 1f, tone = .6f, ampX = ax, ampY = ay, pulse = 1f).wobbled(rng)
        for (d in 2 + floor(rng() * 2).toInt() downTo 1) {
            val small = r * span(.12f, .3f)
            val orbit = r * span(.55f, .85f)
            val sp = (if (rng() < .5f) -1f else 1f) * span(.08f, .22f)
            shapes += MetaShape(META_BLOB, sx = small, sy = small, ink = 1f, parent = parent, orbit = orbit, orbitSpeed = sp, pulse = .4f).wobbled(rng)
        }
    }
    if (!interlude) {
        for (i in count(4f) downTo 1) {
            val r = span(.18f, .45f)
            val side = floor(rng() * 4).toInt()
            val along = span(-1f, 1f)
            val out = span(.35f, .9f)
            val x = if (side < 2) along * halfW else (if (side == 2) -1f else 1f) * (halfW + out)
            val y = if (side < 2) (if (side == 0) -1f else 1f) * (halfH + out) else along * halfH
            val ax = span(.1f, .45f); val ay = span(.1f, .45f)
            shapes += MetaShape(META_BLOB, x = x, y = y, sx = r, sy = r, ink = 1f, ampX = ax, ampY = ay, pulse = .8f).wobbled(rng)
        }
    }
    for (i in count(1.6f) downTo 1) {
        val r = span(.9f, 1.5f) * min(1.6f, max(.45f, min(halfW, halfH) * .9f))
        val x = span(-.9f, .9f) * halfW; val y = span(-.9f, .9f) * halfH
        val ax = span(.3f, .9f) * min(1.5f, halfW); val ay = span(.2f, .6f) * min(1.5f, halfH)
        shapes += MetaShape(META_BLOB, x = x, y = y, sx = r, sy = r, accent = 1f, tone = .4f, ampX = ax, ampY = ay, pulse = 1f).wobbled(rng)
    }
    for (i in count(.8f) downTo 1) {
        val r = span(.5f, 1.5f) * reach
        val acc = rng() < .35f
        val p = around(0f, reach * 2)
        val ax = span(0f, .4f); val ay = span(0f, .4f)
        shapes += MetaShape(META_RING, x = p[0], y = p[1], sx = r, sy = r, ink = if (acc) 0f else 1f, accent = if (acc) 1f else 0f, ampX = ax, ampY = ay).wobbled(rng)
    }
    return shapes.take(80)
}

internal fun metaJoinShapes(vararg groups: List<MetaShape>): List<MetaShape> {
    val out = ArrayList<MetaShape>()
    for (g in groups) {
        val base = out.size
        for (s in g) out += if (s.parent >= 0 && base > 0) s.copy().also { it.parent += base } else s
    }
    return out
}

internal fun metaPut(out: FloatArray, count: Int, shape: Int, x: Float, y: Float, sx: Float, sy: Float, rot: Float, ink: Float, tone: Float, accent: Float, param: Float = 0f): Int {
    if (count >= META_CAPACITY) return count
    val at = count * META_STRIDE
    out[at] = x; out[at + 1] = y; out[at + 2] = sx; out[at + 3] = sy; out[at + 4] = rot
    out[at + 5] = ink; out[at + 6] = tone; out[at + 7] = accent; out[at + 8] = shape.toFloat(); out[at + 9] = param
    return count + 1
}

internal fun metaWriteShapes(shapes: List<MetaShape>, time: Double, audio: Float, flow: Float, out: FloatArray, since: Double = Double.POSITIVE_INFINITY, limit: Int = META_CAPACITY - META_DYNAMIC_RESERVE): Int {
    var count = 0
    val xs = FloatArray(shapes.size); val ys = FloatArray(shapes.size)
    val t = time.toFloat()
    for ((i, s) in shapes.withIndex()) {
        if (count >= limit) break
        var x = s.x + s.ampX * flow * sin(t * s.w1 + s.p1)
        var y = s.y + s.ampY * flow * cos(t * s.w2 + s.p2)
        if (s.orbit > 0f) {
            val a = t * s.orbitSpeed + s.p1
            val r = if (s.steady) s.orbit else s.orbit * (.8f + .35f * sin(t * .3f + s.p2))
            x = (if (s.parent >= 0) xs[s.parent] else x) + cos(a) * r
            y = (if (s.parent >= 0) ys[s.parent] else y) + sin(a) * r
        }
        xs[i] = x; ys[i] = y
        if (s.born > since) continue
        val swell = 1 + s.pulse * (.06f * sin(t * .4f + s.p2) + .14f * audio)
        count = metaPut(out, count, s.shape, x, y, s.sx * swell, s.sy * swell, s.rot, s.ink, s.tone, s.accent, s.param)
    }
    return count
}

internal class MetaFragment(val dir: Float, val curl: Float, val range: Float, val size: Float, val life: Float)
internal class MetaCollision(val time: Double, val x: Float, val y: Float, val angle: Float, val unit: Float, val fragments: List<MetaFragment>)

internal const val META_COLLISION_APPROACH = 2.6
internal const val META_COLLISION_LIFE = 6.5

internal fun metaPlanCollisions(bounds: MetaRect, rng: () -> Float, times: List<Double>, amount: Float, interlude: Boolean): List<MetaCollision> {
    if (amount <= 0f) return emptyList()
    val st = stageOf(bounds)
    fun span(a: Float, b: Float) = a + rng() * (b - a)
    return times.map { time ->
        val unit = max(1f, st.reach * .32f) * span(.8f, 1.2f)
        val p = if (interlude) { val x = span(-.5f, .5f) * st.halfW; floatArrayOf(x, span(-.5f, .5f) * st.halfH) } else outsidePoint(st, rng, unit * .9f, st.reach * .5f)
        val total = max(3, (span(5f, 9f) * min(1.5f, amount)).roundToInt())
        val frags = List(total) {
            val size = span(.05f, .15f)
            val dir = rng() * TAU
            val curl = (if (rng() < .5f) -1f else 1f) * span(.5f, 1.2f) * (.16f / (size + .04f))
            val range = unit * span(1.2f, 3.2f)
            MetaFragment(dir, curl, range, unit * size, span(3.5f, META_COLLISION_LIFE.toFloat()))
        }
        MetaCollision(time, p[0], p[1], rng() * TAU, unit, frags)
    }
}

internal fun metaWriteCollisions(hits: List<MetaCollision>, time: Double, out: FloatArray, offset: Int): Int {
    var count = offset
    for (hit in hits) {
        val since = (time - hit.time).toFloat()
        if (since < -META_COLLISION_APPROACH || since >= META_COLLISION_LIFE) continue
        val c = cos(hit.angle); val s = sin(hit.angle)
        if (since < 0f) {
            for (dot in 0..3) {
                val u = 1 + since / META_COLLISION_APPROACH.toFloat() - dot * .035f
                if (u < 0f) continue
                val left = hit.unit * 5 * (1 - u * u * u)
                val r = hit.unit * (if (dot == 0) .22f else .13f - dot * .025f)
                count = metaPut(out, count, META_BLOB, hit.x + c * left, hit.y + s * left, r, r, 0f, 1f, .3f, 0f)
                count = metaPut(out, count, META_BLOB, hit.x - c * left, hit.y - s * left, r, r, 0f, 1f, .3f, 0f)
            }
            continue
        }
        val burst = hit.unit * .95f * kotlin.math.exp(-since * 1.6f)
        if (burst > hit.unit * .04f) count = metaPut(out, count, META_BLOB, hit.x, hit.y, burst, burst, 0f, 1f, .8f, 0f)
        if (since < 4f) {
            val ring = hit.unit * (.35f + 2.6f * (1 - kotlin.math.exp(-since * .55f)))
            count = metaPut(out, count, META_RING, hit.x, hit.y, ring, ring, 0f, if (since < 2.2f) 1f else 0f, 1f, 0f)
        }
        for (f in hit.fragments) for (dot in 0..5) {
            val age = since - dot * .3f
            if (age < 0f || age >= f.life) continue
            val travelled = f.range * (1 - kotlin.math.exp(-age * .6f))
            val a = f.dir + f.curl * travelled / hit.unit
            val fade = 1 - age / f.life
            val r = f.size * fade * (if (dot == 0) 1f else .6f - dot * .07f)
            count = metaPut(out, count, META_BLOB, hit.x + cos(a) * travelled, hit.y + sin(a) * travelled, r, r, 0f, 1f, .25f, 0f)
        }
    }
    return count
}

internal fun metaWritePairs(glyphs: List<MetaGlyph>, time: Double, out: FloatArray, offset: Int): Int {
    var count = offset
    for (g in glyphs) {
        val age = (time - g.t0).toFloat()
        if (age < 0f || age >= 3.6f) continue
        val life = age / 3.6f
        val travelled = g.size * (.4f + 1.5f * (1 - kotlin.math.exp(-age * .7f)))
        val r = g.size * (.07f + g.seed * .05f) * (1 - life * life)
        val curl = .9f + g.seed * 1.4f
        val ink = if (g.accent) 0f else 1f
        val acc = if (g.accent) 1f else 0f
        for (side in intArrayOf(1, -1)) {
            val a = g.seed * TAU + (if (side > 0) 0f else PI.toFloat()) + side * curl * travelled / g.size
            count = metaPut(out, count, META_BLOB, g.x + cos(a) * travelled, g.y + sin(a) * travelled, r, r, 0f, ink, .3f, acc)
        }
    }
    return count
}
