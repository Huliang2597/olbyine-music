// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火的字排版：词的大小对比、按词分行（动态规划均分）、9 种版式（居中 / 左 / 右 / 错落 / 斜排 / 弧 / 竖排 / 竖排交错 / 散落），
// 最后缩放到文字区里。移植自 hanabi/text/layout.ts。
package com.olbyine.music.ui.hanabi

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

internal class LayoutGlyphInput(val char: String, val advance: Double, val blank: Boolean, val upright: Boolean, val word: Int)
internal class LayoutWordInput(val start: Int, val end: Int, val blank: Boolean, val space: Boolean, val scale: Double)

internal class LayoutParams(
    val layout: String,
    val regionWidth: Double,
    val regionHeight: Double,
    val fontPx: Double,
    val tilt: Double,
    val seed: String,
    val tracking: Double,
    val wordGap: Double,
    val lineHeight: Double,
    val minAdvance: Double,
    val stairStep: Double,
    val padding: Double,
)

internal class PlacedGlyph(
    val char: String,
    val x: Double,
    val y: Double,
    val size: Double,
    val advance: Double,
    val angle: Double,
    val rotation: Double,
    val boxW: Double,
    val boxH: Double,
    val row: Int,
    val word: Int,
    val blank: Boolean,
)

internal class TextPlacement(
    val glyphs: List<PlacedGlyph>,
    val rows: List<List<Int>>,
    val fontPx: Double,
    val fit: Double,
    val bounds: Bounds,
    val vertical: Boolean,
)

private val FUNCTION_WORDS = "的了在把是我你他她它们和与也就都着过吗呢吧啊呀哦被让给从向到这那之而又很のはがをにでともへやねよかな"
    .codePoints().toArray().map { String(Character.toChars(it)) }.toSet()
private val MINOR_LATIN = setOf("a", "an", "the", "of", "to", "in", "on", "at", "me", "my", "with", "and", "or", "is", "i", "you", "it", "by", "for")

internal class WordInfo(val text: String, val blank: Boolean, val space: Boolean)

internal fun wordScales(words: List<WordInfo>, emphasis: Double, seed: String): DoubleArray {
    val rng = Rng("$seed:word-scale")
    val e = clamp01(emphasis)
    fun len(t: String) = t.codePointCount(0, t.length)
    fun minor(w: WordInfo) = w.blank || (len(w.text) == 1 && w.text in FUNCTION_WORDS) || w.text.lowercase() in MINOR_LATIN
    var key = -1
    words.forEachIndexed { i, w ->
        if (minor(w)) return@forEachIndexed
        if (key < 0 || len(w.text) >= len(words[key].text)) key = i
    }
    val solid = words.count { !it.blank }
    return DoubleArray(words.size) { i ->
        val w = words[i]
        val jitter = rng()
        when {
            w.space -> 1.0
            w.blank -> 1 - 0.2 * e
            solid <= 1 -> 1.0
            i == key -> 1 + 0.8 * e
            minor(w) -> max(0.6, 1 - 0.32 * e)
            else -> 1 + (jitter - 0.5) * 0.45 * e
        }
    }
}

private val ROTATE_IN_VERTICAL = "ー—―─～〜…‥－-_=~".map { it.toString() }.toSet()
private val KANA_START = Regex("^[぀-ゟ゠-ヿー、。，．！？]")
private val KANA_ONLY = Regex("^[぀-ゟ゠-ヿー]$")

private class Unit(val glyphs: List<Int>, val space: Boolean, val length: Double, val thickness: Double)

private class Work(var x: Double, var y: Double, var size: Double, var advance: Double) {
    var angle = 0.0
    var rotation = 0.0
    var boxW = 0.0
    var boxH = 0.0
    var row = 0
}

private fun rot(x: Double, y: Double, a: Double): Pair<Double, Double> {
    val c = cos(a)
    val s = sin(a)
    return (x * c - y * s) to (x * s + y * c)
}

private fun buildUnits(glyphs: List<LayoutGlyphInput>, words: List<LayoutWordInput>): List<Pair<List<Int>, Boolean>> {
    class U(val words: MutableList<Int>, var space: Boolean)
    val units = ArrayList<U>()
    words.forEachIndexed { i, w ->
        if (w.end <= w.start) return@forEachIndexed
        val last = units.lastOrNull()
        if (w.blank && !w.space && last != null && !last.space) {
            last.words += i
            return@forEachIndexed
        }
        units += U(mutableListOf(i), w.space)
    }
    if (units.size > 1 && !units[0].space && units[0].words.all { words[it].blank }) {
        val first = units.removeAt(0)
        units[0].words.addAll(0, first.words)
        units[0].space = false
    }
    return units.map { u ->
        val idx = ArrayList<Int>()
        u.words.forEach { wi -> for (g in words[wi].start until words[wi].end) if (g < glyphs.size) idx += g }
        idx to u.space
    }
}

/** 把一串单元按顺序分成至多 k 段，让最长的一段尽量短（加上断在假名、标点前的罚分）。 */
internal fun partitionRuns(lengths: DoubleArray, spaces: BooleanArray, gaps: DoubleArray, k: Int, penalty: DoubleArray? = null): List<List<Int>> {
    val n = lengths.size
    if (n == 0) return emptyList()
    val parts = max(1, min(k, spaces.count { !it }.takeIf { it > 0 } ?: 1))
    fun spanLength(from: Int, to: Int): Double {
        var a = from
        var b = to
        while (a <= b && spaces[a]) a++
        while (b >= a && spaces[b]) b--
        var total = 0.0
        for (i in a..b) total += lengths[i] + if (i > a) gaps[i] else 0.0
        return total
    }
    val inf = Double.POSITIVE_INFINITY
    val best = Array(parts + 1) { DoubleArray(n + 1) { inf } }
    val cut = Array(parts + 1) { IntArray(n + 1) }
    best[0][0] = 0.0
    for (p in 1..parts) for (j in 1..n) for (i in p - 1 until j) {
        if (best[p - 1][i] == inf) continue
        var solid = false
        for (u in i until j) if (!spaces[u]) solid = true
        if (!solid) continue
        val v = max(best[p - 1][i], spanLength(i, j - 1) + if (i > 0) penalty?.get(i) ?: 0.0 else 0.0)
        if (v < best[p][j] - 1e-9) {
            best[p][j] = v
            cut[p][j] = i
        }
    }
    var p = parts
    while (p > 1 && best[p][n] == inf) p--
    val runs = ArrayList<List<Int>>()
    var j = n
    for (q in p downTo 1) {
        val i = cut[q][j]
        runs.add(0, (i until j).toList())
        j = i
    }
    return runs
}

internal fun layoutText(glyphIn: List<LayoutGlyphInput>, words: List<LayoutWordInput>, params: LayoutParams): TextPlacement {
    val layout = params.layout
    val W = params.regionWidth
    val H = params.regionHeight
    val fontPx = params.fontPx
    val rng = Rng("${params.seed}:layout")
    val vertical = layout == "vertical" || layout == "vertical-split"
    val count = glyphIn.size
    val sizes = DoubleArray(count) { fontPx * (words.getOrNull(glyphIn[it].word)?.scale ?: 1.0) }
    val turned = BooleanArray(count) { vertical && (!glyphIn[it].upright || glyphIn[it].char in ROTATE_IN_VERTICAL) }
    val along = DoubleArray(count) { i ->
        val g = glyphIn[i]
        val size = sizes[i]
        when {
            g.blank -> g.advance * size
            vertical && !turned[i] -> size * (1 + params.tracking * 0.6)
            else -> (max(g.advance, if (vertical) 0.0 else params.minAdvance) + params.tracking) * size
        }
    }
    val work = List(count) { Work(0.0, 0.0, sizes[it], along[it]) }
    val units = buildUnits(glyphIn, words).map { (g, space) ->
        Unit(g, space, g.sumOf { along[it] }, g.filter { !glyphIn[it].blank }.maxOfOrNull { sizes[it] }?.takeIf { it > 0 } ?: fontPx)
    }
    val gaps = DoubleArray(units.size) { i -> if (i > 0 && !units[i].space && !units[i - 1].space) params.wordGap * fontPx else 0.0 }
    val penalties = DoubleArray(units.size) { i ->
        val first = glyphIn.getOrNull(units[i].glyphs.firstOrNull() ?: 0)?.char ?: ""
        if (KANA_START.containsMatchIn(first)) fontPx * 1.2 else 0.0
    }
    val rows = HashMap<Int, List<Int>>()

    fun trimmed(u: List<Int>): IntRange {
        var a = 0
        var b = u.size - 1
        while (a <= b && units[u[a]].space) a++
        while (b >= a && units[u[b]].space) b--
        return a..b
    }
    fun runThickness(u: List<Int>) = u.maxOfOrNull { if (units[it].space) 0.0 else units[it].thickness }?.takeIf { it > 0 } ?: fontPx
    fun runLength(u: List<Int>): Double {
        val r = trimmed(u)
        var total = 0.0
        for (k in r) total += units[u[k]].length + if (k > r.first) gaps[u[k]] else 0.0
        return total
    }
    fun flow(u: List<Int>, rowIndex: Int, place: (Int, Double, Double) -> kotlin.Unit) {
        val r = trimmed(u)
        val thick = runThickness(u)
        var s = 0.0
        val members = ArrayList<Int>()
        for (k in u.indices) {
            val unit = units[u[k]]
            val outside = k < r.first || k > r.last
            if (k > r.first && k <= r.last) s += gaps[u[k]]
            var wordStart = -1
            var step = 0
            for (g in unit.glyphs) {
                val size = sizes[g]
                val advance = if (outside) 0.0 else along[g]
                val word = glyphIn[g].word
                if (word != wordStart) { wordStart = word; step = 0 }
                val settle = if (vertical) 0.0 else (thick - size) * 0.42
                val stair = if (glyphIn[g].blank) 0.0 else -params.stairStep * size * (step % 3)
                if (!glyphIn[g].blank) step++
                work[g].row = rowIndex
                work[g].advance = advance
                place(g, s + advance / 2, settle + stair)
                s += advance
                members += g
            }
        }
        rows[rowIndex] = members
    }
    val unitLengths = DoubleArray(units.size) { units[it].length }
    val unitSpaces = BooleanArray(units.size) { units[it].space }
    fun chooseRuns(kMin: Int, kMax: Int, main: Double, cross: Double, pitch: Double): List<List<Int>> {
        var bestRuns: List<List<Int>> = emptyList()
        var bestFit = -1.0
        for (k in kMin..kMax) {
            val runs = partitionRuns(unitLengths, unitSpaces, gaps, k, penalties)
            if (runs.size < min(k, kMin)) continue
            val longest = max(runs.maxOfOrNull { runLength(it) } ?: 1.0, 1.0)
            val across = runs.sumOf { runThickness(it) * pitch }
            val fit = minOf(1.0, main / longest, cross / across)
            if (fit > bestFit * 1.08 || bestRuns.isEmpty()) {
                bestFit = fit
                bestRuns = runs
            }
            if (fit >= 1) break
        }
        return bestRuns
    }
    val solidUnits = units.count { !it.space }
    fun chunkUnits(): List<List<Int>> {
        val chunks = ArrayList<MutableList<Int>>()
        units.forEachIndexed { i, unit ->
            if (unit.space) return@forEachIndexed
            val last = chunks.lastOrNull()
            val text = unit.glyphs.joinToString("") { glyphIn[it].char }
            val kana = unit.glyphs.size == 1 && KANA_ONLY.matches(text)
            val lastLength = last?.sumOf { units[it].glyphs.size } ?: 0
            if (last != null && kana && lastLength < 5) last += i else chunks += mutableListOf(i)
        }
        return chunks
    }

    when (layout) {
        "arc" -> {
            val runs = chooseRuns(1, 2, W * 0.95, H, params.lineHeight)
            val lengths = runs.map { runLength(it) }
            val longest = max(lengths.maxOrNull() ?: 1.0, 1.0)
            val radius0 = max(longest / 1.3, W * 0.62)
            var depth = 0.0
            runs.forEachIndexed { ri, run ->
                val thick = runThickness(run)
                if (ri > 0) depth += thick * params.lineHeight * 0.5
                val R = max(radius0 - depth, longest / 2.6)
                val L = lengths[ri]
                flow(run, ri) { g, s, n ->
                    val a = (s - L / 2) / R
                    val r = R - n
                    val w = work[g]
                    w.x = r * sin(a)
                    w.y = radius0 - r * cos(a)
                    w.angle = a
                    w.rotation = a
                }
                depth += thick * params.lineHeight * 0.5
            }
        }
        "vertical" -> {
            val runs = chooseRuns(1, 4, H, W, params.lineHeight)
            var cursorX = 0.0
            runs.forEachIndexed { ci, run ->
                val thick = runThickness(run)
                if (ci > 0) cursorX -= thick * params.lineHeight * 0.5
                val colX = cursorX
                flow(run, ci) { g, s, n ->
                    val w = work[g]
                    w.x = colX - n
                    w.y = s
                    w.angle = PI / 2
                    w.rotation = if (turned[g]) PI / 2 else 0.0
                }
                cursorX -= thick * params.lineHeight * 0.5
            }
        }
        "vertical-split" -> {
            val chunks = chunkUnits()
            val lengths = chunks.map { runLength(it) }
            fun estimate(groups: Int): Double {
                val per = ceil(chunks.size.toDouble() / groups).toInt()
                var m = 1.0
                for (g in 0 until groups) m = max(m, lengths.drop(g * per).take(per).sumOf { it * 0.6 })
                return m
            }
            var groups = 1
            while (groups < 3 && estimate(groups) > H && chunks.size > groups * 2) groups++
            val per = ceil(chunks.size.toDouble() / groups).toInt().takeIf { it > 0 } ?: 1
            var cursorX = 0.0
            var runIndex = 0
            for (g in 0 until groups) {
                val members = chunks.drop(g * per).take(per)
                val memberLengths = lengths.drop(g * per).take(per)
                if (members.isEmpty()) continue
                val thick = members.maxOf { runThickness(it) }
                val pitch = thick * params.lineHeight
                if (g > 0) cursorX -= pitch * 1.1
                val tops = ArrayList<Double>()
                val ends = ArrayList<Double>()
                members.forEachIndexed { k, chunk ->
                    val side = if (k % 2 == 0) 0.5 else -0.5
                    var top = 0.0
                    if (k >= 1) top = max(top, tops[k - 1] + memberLengths[k - 1] * 0.5)
                    if (k >= 2) top = max(top, ends[k - 2] + fontPx * 0.2)
                    tops += top
                    ends += top + memberLengths[k]
                    val colX = cursorX + side * pitch * (if (members.size > 1) 1 else 0) - pitch * 0.5
                    flow(chunk, runIndex) { gi, s, n ->
                        val w = work[gi]
                        w.x = colX - n
                        w.y = top + s
                        w.angle = PI / 2
                        w.rotation = if (turned[gi]) PI / 2 else 0.0
                    }
                    runIndex++
                }
                cursorX -= pitch
            }
        }
        "scatter" -> {
            val chunks = chunkUnits()
            val pad = params.padding * fontPx
            val extra = chunks.map { 0.8 + rng() * 0.5 }
            val rotations = chunks.map { (rng() - 0.5) * 0.16 }
            val gapsAfter = chunks.map { fontPx * (0.35 + rng() * 0.8) }
            val jitterRand = chunks.map { rng() * 2 - 1 }
            class Dim(val aabbW: Double, val aabbH: Double)
            val dims = chunks.mapIndexed { k, chunk ->
                val w = runLength(chunk) * extra[k] + pad * 2
                val h = runThickness(chunk) * extra[k] * (1.12 + params.stairStep * 4) + pad * 2
                val c = abs(cos(rotations[k]))
                val s = abs(sin(rotations[k]))
                Dim(w * c + h * s, w * s + h * c)
            }
            val n = chunks.size
            var bestRows: List<List<Int>> = emptyList()
            var bestScore = Double.NEGATIVE_INFINITY
            val dl = DoubleArray(n) { dims[it].aabbW }
            val ds = BooleanArray(n)
            val dg = DoubleArray(n) { if (it > 0) gapsAfter[it - 1] else 0.0 }
            for (r in 1..min(4, n)) {
                val rowsOf = partitionRuns(dl, ds, dg, r)
                val widths = rowsOf.map { row -> row.withIndex().sumOf { (i, k) -> dims[k].aabbW + if (i > 0) gapsAfter[k - 1] else 0.0 } }
                val heights = rowsOf.map { row -> row.maxOf { dims[it].aabbH } * 1.5 }
                val fit = minOf(1.0, W / widths.max(), H / heights.sum())
                val score = fit + (if (n >= 3 && rowsOf.size >= 2) 0.08 else 0.0) + (if (rowsOf.size == min(3, n)) 0.04 else 0.0)
                if (score > bestScore) { bestScore = score; bestRows = rowsOf }
            }
            val rowHeights = bestRows.map { row -> row.maxOf { dims[it].aabbH } }
            val widths = bestRows.map { row -> row.withIndex().sumOf { (i, k) -> dims[k].aabbW + if (i > 0) gapsAfter[k - 1] else 0.0 } }
            val widest = max(widths.maxOrNull() ?: 1.0, 1.0)
            var cursorY = 0.0
            bestRows.forEachIndexed { r, row ->
                val rowH = rowHeights[r]
                val jitter = rowH * 0.22
                if (r > 0) cursorY += rowHeights[r - 1] / 2 + rowH / 2 + (rowHeights[r - 1] * 0.22 + jitter) + fontPx * 0.1
                val slack = max(0.0, widest - widths[r])
                var cursorX = -widths[r] / 2 + (rng() - 0.5) * (slack + fontPx * 1.2) * (if (bestRows.size > 1) 1 else 0)
                row.forEachIndexed { i, k ->
                    if (i > 0) cursorX += gapsAfter[k - 1]
                    val d = dims[k]
                    val cx = cursorX + d.aabbW / 2
                    val cy = cursorY + jitterRand[k] * (jitter + (rowH - d.aabbH) * 0.5)
                    cursorX += d.aabbW
                    val chunk = chunks[k]
                    val L = runLength(chunk) * extra[k]
                    val angle = rotations[k]
                    flow(chunk, k) { g, s, nOff ->
                        val w = work[g]
                        val (lx, ly) = rot(s * extra[k] - L / 2, nOff * extra[k], angle)
                        w.x = cx + lx
                        w.y = cy + ly
                        w.angle = angle
                        w.rotation = angle
                        w.size = sizes[g] * extra[k]
                        w.advance *= extra[k]
                    }
                }
            }
        }
        else -> {
            // center / left / right / stagger / diagonal
            var kMin = 1
            var kMax = if (layout == "diagonal") 2 else 3
            if (layout == "stagger") {
                kMin = max(1, min(solidUnits, if (solidUnits >= 5) 3 else 2))
                kMax = max(kMin, min(solidUnits, 3))
            }
            val slope = if (layout == "diagonal") -min(0.42, max(0.2, atan2(H * 0.7, W))) else 0.0
            val runs = chooseRuns(kMin, kMax, if (layout == "diagonal") W * 0.95 else W, H, params.lineHeight)
            val pitchFactor = if (layout == "stagger") params.lineHeight * 0.94 else params.lineHeight
            var cursorY = 0.0
            val lengths = runs.map { runLength(it) }
            val longest = max(lengths.maxOrNull() ?: 1.0, 1.0)
            val staggerAmp = fontPx * (0.9 + rng() * 0.6)
            runs.forEachIndexed { ri, run ->
                val thick = runThickness(run)
                if (ri > 0) cursorY += thick * pitchFactor * 0.5
                val L = lengths[ri]
                val x0 = when (layout) {
                    "left" -> 0.0
                    "right" -> -L
                    "stagger" -> {
                        val room = max(0.0, (longest - L) / 2)
                        val side = if (ri % 2 == 0) -1 else 1
                        -L / 2 + side * max(staggerAmp, room * 0.9) * (if (runs.size == 1) 0 else 1)
                    }
                    else -> -L / 2
                }
                val rowY = cursorY
                flow(run, ri) { g, s, n ->
                    val w = work[g]
                    if (layout == "diagonal") {
                        val x = x0 + s
                        w.x = x
                        w.y = rowY + n + (x - (x0 + L / 2)) * tan(slope)
                        w.advance /= cos(slope)
                        w.angle = slope
                        w.rotation = slope * 0.3
                    } else {
                        w.x = x0 + s
                        w.y = rowY + n
                    }
                }
                cursorY += thick * pitchFactor * 0.5
            }
        }
    }
    if (layout == "scatter" || layout == "vertical-split") {
        units.forEach { unit ->
            if (!unit.space) return@forEach
            unit.glyphs.forEach { g ->
                val prev = work[max(0, g - 1)]
                val w = work[g]
                w.x = prev.x; w.y = prev.y; w.angle = prev.angle; w.rotation = prev.rotation; w.advance = 0.0; w.row = prev.row
            }
        }
    }
    work.forEachIndexed { i, w ->
        val upright = vertical && !turned[i]
        w.boxW = if (upright) w.size * 1.12 else max(w.advance, 0.01)
        w.boxH = if (upright) max(w.advance, 0.01) else w.size * 1.12
        if (layout == "diagonal") w.boxW = max(w.advance * cos(w.angle), 0.01)
    }
    if (params.tilt != 0.0) work.forEach { w ->
        val (x, y) = rot(w.x, w.y, params.tilt)
        w.x = x; w.y = y; w.angle += params.tilt; w.rotation += params.tilt
    }
    fun measure(): DoubleArray {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        work.forEachIndexed { i, w ->
            if (glyphIn[i].blank) return@forEachIndexed
            val pad = params.padding * w.size
            val hw = w.boxW / 2 + pad
            val hh = w.boxH / 2 + pad
            val c = abs(cos(w.rotation))
            val s = abs(sin(w.rotation))
            val ex = hw * c + hh * s
            val ey = hw * s + hh * c
            minX = min(minX, w.x - ex); maxX = max(maxX, w.x + ex)
            minY = min(minY, w.y - ey); maxY = max(maxY, w.y + ey)
        }
        if (!minX.isFinite()) return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        return doubleArrayOf(minX, minY, maxX, maxY)
    }
    var box = measure()
    val fit = minOf(1.0, W / max(1e-6, box[2] - box[0]), H / max(1e-6, box[3] - box[1]))
    if (fit < 1) {
        work.forEach { w -> w.x *= fit; w.y *= fit; w.size *= fit; w.advance *= fit; w.boxW *= fit; w.boxH *= fit }
        box = measure()
    }
    val shiftX = when (layout) {
        "left" -> -W / 2 - box[0]
        "right" -> W / 2 - box[2]
        else -> -(box[0] + box[2]) / 2
    }
    val shiftY = -(box[1] + box[3]) / 2
    val placed = work.mapIndexed { i, w ->
        PlacedGlyph(glyphIn[i].char, w.x + shiftX, w.y + shiftY, w.size, w.advance, w.angle, w.rotation, w.boxW, w.boxH, w.row, glyphIn[i].word, glyphIn[i].blank)
    }
    val rowList = rows.keys.sorted().map { k -> rows.getValue(k).filter { it < count } }
    return TextPlacement(placed, rowList, fontPx * fit, fit, Bounds(box[0] + shiftX, box[1] + shiftY, box[2] - box[0], box[3] - box[1]), vertical)
}
