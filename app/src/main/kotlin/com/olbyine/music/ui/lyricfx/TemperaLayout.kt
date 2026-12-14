// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩：拼贴排版与逐字运动（对应 temperaLayout.ts、temperaMeasure.ts、temperaEnterStyles.ts、temperaMotion.ts、temperaMotionEasing.ts）。
// 分词只用来定字号层级：每行一个主词放大、其余压小，按种子参差成行，每字带独立入场向量，唱完后整块以中心缓缓拉开字距。
package com.olbyine.music.ui.lyricfx

import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 缓动

internal fun tc01(v: Double) = if (v < 0) 0.0 else if (v > 1) 1.0 else v

private fun cubicCoord(p1: Double, p2: Double, t: Double): Double {
    val u = 1 - t
    return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t
}

/** CSS cubic-bezier：先按 x 二分求参数再取 y。 */
internal fun cubicBezier(x1: Double, y1: Double, x2: Double, y2: Double, value: Double): Double {
    val target = tc01(value)
    if (target == 0.0 || target == 1.0) return target
    var lo = 0.0
    var hi = 1.0
    var p = target
    repeat(12) {
        if (cubicCoord(x1, x2, p) < target) lo = p else hi = p
        p = (lo + hi) / 2
    }
    return cubicCoord(y1, y2, p)
}

internal fun easeTEnter(v: Double) = cubicBezier(.22, 1.0, .36, 1.0, v)
internal fun easeTInOut(v: Double) = cubicBezier(.62, 0.0, .32, 1.0, v)
internal fun easeTSoftBack(v: Double): Double {
    val t = tc01(v)
    val c = 1.42
    return 1 + (c + 1) * (t - 1).pow(3) + c * (t - 1).pow(2)
}

internal fun pacedDuration(shotDuration: Double, fraction: Double, lo: Double, hi: Double) = min(hi, max(lo, shotDuration * fraction))

// ---------------------------------------------------------------------------------------------
// 入场方式

internal const val ENTER_SLIDE = 0
internal const val ENTER_LEFT = 1
internal const val ENTER_RIGHT = 2
internal const val ENTER_ABOVE = 3
internal const val ENTER_BELOW = 4
internal const val ENTER_SWING = 5
internal const val ENTER_STAMP = 6
private const val ENTER_STYLE_COUNT = 7

internal class TEnterFrame {
    var x = 0.0; var y = 0.0; var rotation = 0.0; var scaleX = 1.0; var scaleY = 1.0; var echo = 0.0
}

private fun directional(f: TEnterFrame, ex: Double, ey: Double, er: Double, travel: Double, uniform: Double, dx: Double, dy: Double, rs: Double) {
    val mag = hypot(ex, ey)
    val len = hypot(dx, dy).takeIf { it > 0 } ?: 1.0
    f.x = dx / len * mag * travel; f.y = dy / len * mag * travel
    f.rotation = er * rs * travel; f.scaleX = uniform; f.scaleY = uniform; f.echo = travel
}

internal fun enterFrame(f: TEnterFrame, style: Int, ex: Double, ey: Double, er: Double, es: Double, travel: Double, linear: Double) {
    val uniform = es + (1 - es) * easeTSoftBack(linear)
    when (style) {
        ENTER_LEFT -> directional(f, ex, ey, er, travel, uniform, -1.0, .12, .4)
        ENTER_RIGHT -> directional(f, ex, ey, er, travel, uniform, 1.0, -.12, .4)
        ENTER_ABOVE -> directional(f, ex, ey, er, travel, uniform, .12, -1.0, .4)
        ENTER_BELOW -> directional(f, ex, ey, er, travel, uniform, -.12, 1.0, .4)
        ENTER_SWING -> {
            f.x = ex * .6 * travel; f.y = ey * .6 * travel
            f.rotation = (er + (if (er == 0.0) 1.0 else sign(er)) * .95) * travel
            f.scaleX = uniform; f.scaleY = uniform; f.echo = travel * .8
        }
        ENTER_STAMP -> {
            f.x = 0.0; f.y = 0.0; f.rotation = er * .6 * travel
            f.scaleX = 1 + travel * .7; f.scaleY = 1 + travel * .7; f.echo = 0.0
        }
        else -> {
            f.x = ex * travel; f.y = ey * travel; f.rotation = er * travel
            f.scaleX = uniform; f.scaleY = uniform; f.echo = travel
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 测量

/** 用 Paint 量字宽（上游 pretext），按 字号|文字 缓存。 */
internal class TMeasurer(val paint: Paint) {
    private val cache = HashMap<String, Float>()

    fun text(text: String, size: Double): Double {
        val key = "${size.toFloat()}|$text"
        cache[key]?.let { return it.toDouble() }
        if (cache.size > 20000) cache.clear()
        paint.textSize = size.toFloat()
        val w = max(size * .08, paint.measureText(text).toDouble())
        cache[key] = w.toFloat()
        return w
    }

    fun grapheme(ch: String, size: Double) = if (ch.trim().isEmpty()) size * .3 else text(ch, size)
}

private class TWordGlyph(val char: String, val startTime: Double, val endTime: Double, val offset: Double, val width: Double)

private class TWordUnit(
    val lineIndex: Int,
    val segmentIndex: Int,
    var leadingGap: Double,
    val scale: Double,
    val width: Double,
    val glyphs: List<TWordGlyph>,
)

private fun buildWordUnit(m: TMeasurer, seg: TSegment, lineIndex: Int, segIndex: Int, fontSize: Double, scale: Double): TWordUnit? {
    val glyphs = seg.graphemes.filter { it.char.isNotEmpty() }
    if (glyphs.isEmpty()) return null
    val size = fontSize * scale
    val raw = glyphs.map { m.grapheme(it.char, size) }
    val total = raw.sum()
    val shaped = m.text(seg.text.trimEnd(), size)
    val k = if (total > 0) shaped / total else 1.0
    var offset = 0.0
    val placed = glyphs.mapIndexed { i, g ->
        val w = raw[i] * k
        TWordGlyph(g.char, g.startTime, g.endTime, offset, w).also { offset += w }
    }
    return TWordUnit(lineIndex, segIndex, 0.0, scale, offset, placed)
}

// ---------------------------------------------------------------------------------------------
// 排版

internal class TPlacement(
    val char: String,
    val lineIndex: Int,
    val segmentIndex: Int,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val startTime: Double,
    val endTime: Double,
    var settleTime: Double,
    val fontSize: Double,
    /** 关键词颜色（不参与反色）。 */
    val color: Int?,
    val enterX: Double,
    val enterY: Double,
    val enterRotation: Double,
    val enterScale: Double,
    val enterStyle: Int,
    var releaseTime: Double = 0.0,
    var trackingX: Double = 0.0,
    var trackingY: Double = 0.0,
)

private class TRow(val words: List<TWordUnit>, val width: Double) { var height = 0.0 }

private fun wordScales(segments: List<TSegment>, seed: Long, lineIndex: Int): DoubleArray {
    val lengths = segments.map { if (it.isWordLike) it.graphemes.size else 0 }
    val maxLen = max(0, lengths.maxOrNull() ?: 0)
    val heroes = lengths.indices.filter { lengths[it] > 0 && lengths[it] >= maxLen - 1 }
    val hero = if (heroes.isNotEmpty()) heroes[floor(tHash01(seed, lineIndex, 101) * heroes.size).toInt() % heroes.size] else -1
    return DoubleArray(segments.size) { i ->
        if (i == hero) 1.34 + tHash01(seed, lineIndex * 31 + i, 103) * .26
        else .7 + tHash01(seed, lineIndex * 31 + i, 107) * .16
    }
}

private fun packRows(words: List<TWordUnit>, maxWidth: Double, seed: Long): List<TRow> {
    val rows = ArrayList<TRow>()
    var cur = ArrayList<TWordUnit>()
    var curW = 0.0
    fun flush() { if (cur.isEmpty()) return; rows += TRow(cur, curW); cur = ArrayList(); curW = 0.0 }
    for (w in words) {
        val newLine = cur.isNotEmpty() && w.lineIndex != cur[0].lineIndex
        val advance = if (cur.isEmpty()) w.width else w.width + w.leadingGap
        val budget = maxWidth * (.72 + tHash01(seed, rows.size, 109) * .28)
        if (newLine || (cur.isNotEmpty() && curW + advance > budget)) flush()
        curW += if (cur.isEmpty()) w.width else advance
        cur += w
    }
    flush()
    return rows
}

private fun buildWordUnits(m: TMeasurer, lines: List<List<TSegment>>, fontSize: Double, seed: Long): List<TWordUnit> =
    lines.flatMapIndexed { li, segs ->
        val scales = wordScales(segs, seed, li)
        var prevEnd: Int? = null
        segs.mapIndexedNotNull { si, seg ->
            val unit = buildWordUnit(m, seg, li, si, fontSize, scales[si]) ?: return@mapIndexedNotNull null
            val spaced = prevEnd != null && seg.startOffset > prevEnd!!
            unit.leadingGap = if (prevEnd == null) 0.0 else fontSize * (if (spaced) .26 else .035)
            prevEnd = seg.endOffset
            unit
        }
    }

private const val MIN_SETTLE = .34

private fun applyGlyphTiming(ps: MutableList<TPlacement>, settleStretch: Double) {
    if (ps.isEmpty()) return
    val stretch = settleStretch.coerceIn(0.0, 1.0)
    val spans = HashMap<Int, Double>()
    val starts = HashMap<Int, Double>()
    for (p in ps) {
        spans[p.lineIndex] = max(spans[p.lineIndex] ?: 0.0, p.endTime)
        starts[p.lineIndex] = min(starts[p.lineIndex] ?: Double.POSITIVE_INFINITY, p.startTime)
    }
    val shotEnd = ps.maxOf { it.endTime }
    for (p in ps) p.settleTime = p.startTime + MIN_SETTLE + max(0.0, shotEnd - p.startTime - MIN_SETTLE) * stretch
    val cx = ps.sumOf { it.x } / ps.size
    val cy = ps.sumOf { it.y } / ps.size
    for (p in ps) {
        val span = max(.5, (spans[p.lineIndex] ?: p.endTime) - (starts[p.lineIndex] ?: p.startTime))
        p.releaseTime = max(p.endTime, p.settleTime) + span
        p.trackingX = p.x - cx
        p.trackingY = p.y - cy
    }
}

private fun rotX(x: Double, y: Double, cx: Double, cy: Double, a: Double) = if (a == 0.0) x else cx + (x - cx) * cos(a) - (y - cy) * sin(a)
private fun rotY(x: Double, y: Double, cx: Double, cy: Double, a: Double) = if (a == 0.0) y else cy + (x - cx) * sin(a) + (y - cy) * cos(a)

internal fun resolveTemperaLayout(
    m: TMeasurer,
    lines: List<List<TSegment>>,
    kind: String,
    width: Double,
    height: Double,
    baseFontSize: Double,
    seed: Long,
    colors: List<List<Int?>>?,
    settleStretch: Double,
): List<TPlacement> {
    val prof = temperaProfile(kind)
    val r = prof.region
    val rcx = r.cx * width
    val rcy = r.cy * height
    val rw = r.w * width
    val rh = r.h * height
    var fontSize = max(14.0, baseFontSize * r.fontScale)
    var rows: List<TRow> = emptyList()
    var blockH = 0.0
    for (attempt in 0 until 4) {
        rows = packRows(buildWordUnits(m, lines, fontSize, seed), rw, seed)
        rows.forEachIndexed { ri, row ->
            val tallest = row.words.maxOf { it.scale }
            row.height = fontSize * tallest * (1.02 + tHash01(seed, ri, 113) * .1)
        }
        blockH = rows.sumOf { it.height }
        val maxRow = max(1.0, rows.maxOfOrNull { it.width } ?: 1.0)
        val fit = minOf(1.0, if (blockH > rh) rh / blockH else 1.0, if (maxRow > rw) rw / maxRow else 1.0)
        if (fit >= .999) break
        fontSize *= fit
    }
    val bx = prof.enterX * fontSize
    val by = prof.enterY * fontSize
    val baseAngle = atan2(by, bx)
    val baseMag = hypot(bx, by)
    val out = ArrayList<TPlacement>()
    var cursorY = rcy - blockH / 2
    rows.forEachIndexed { ri, row ->
        val rowCY = cursorY + row.height / 2
        cursorY += row.height
        val drift = (tHash01(seed, ri, 127) - .5) * rw * .06
        val rowRot = (tHash01(seed, ri, 131) - .5) * .06
        val rowLeft = when (r.align) {
            T_LEFT -> rcx - rw / 2 + abs(drift) * .6
            T_RIGHT -> rcx + rw / 2 - row.width - abs(drift) * .6
            else -> rcx - row.width / 2 + drift
        }
        val rowCX = rowLeft + row.width / 2
        var cursorX = rowLeft
        row.words.forEachIndexed { wi, word ->
            val salt = ri * 37 + wi
            val style = floor(tHash01(seed, salt, 193) * ENTER_STYLE_COUNT).toInt() % ENTER_STYLE_COUNT
            val wordRot = (tHash01(seed, salt, 137) - .5) * .07
            val shiftY = (tHash01(seed, salt, 139) - .5) * fontSize * .09
            val wordLeft = cursorX + if (wi == 0) 0.0 else word.leadingGap
            cursorX = wordLeft + word.width
            val wcx = wordLeft + word.width / 2
            val wcy = rowCY + shiftY
            val size = fontSize * word.scale
            word.glyphs.forEachIndexed { gi, g ->
                if (g.char.trim().isEmpty()) return@forEachIndexed
                val lx = wordLeft + g.offset + g.width / 2
                val ax = rotX(lx, wcy, wcx, wcy, wordRot); val ay = rotY(lx, wcy, wcx, wcy, wordRot)
                val bx2 = rotX(ax, ay, rowCX, rowCY, rowRot); val by2 = rotY(ax, ay, rowCX, rowCY, rowRot)
                val fx = rotX(bx2, by2, rcx, rcy, r.rotation); val fy = rotY(bx2, by2, rcx, rcy, r.rotation)
                val gs = salt * 53 + gi
                val spread = (tHash01(seed, gs, 149) - .5) * 1.7
                val mag = baseMag * (.55 + tHash01(seed, gs, 151) * 1.05)
                val angle = baseAngle + spread
                out += TPlacement(
                    g.char, word.lineIndex, word.segmentIndex, fx, fy, r.rotation + rowRot + wordRot,
                    g.startTime, g.endTime, g.endTime, size, colors?.getOrNull(word.lineIndex)?.getOrNull(word.segmentIndex),
                    cos(angle) * mag, sin(angle) * mag, (tHash01(seed, gs, 157) - .5) * .7, .6 + tHash01(seed, gs, 163) * .3, style,
                )
            }
        }
    }
    applyGlyphTiming(out, settleStretch)
    return out
}

// ---------------------------------------------------------------------------------------------
// 逐字运动

internal class TGlyphFrame {
    var visible = false
    var alpha = 0.0
    var x = 0.0; var y = 0.0; var rotation = 0.0; var scaleX = 1.0; var scaleY = 1.0
    var echoX = 0.0; var echoY = 0.0; var echoAlpha = 0.0
    val enter = TEnterFrame()
}

private const val CURRENT_EMPHASIS = .05
private const val EMPHASIS_DECAY = .26
private const val ECHO_ALPHA = .5
private const val MAX_REVEAL_WINDOW = 1.35
private const val RELEASE_TRACKING = .055

/** 一个字在 time 时的入场、当前字微凸与唱完后的字距外扩。motion 为 0 时钉在排版位置。 */
internal fun glyphMotion(g: TPlacement, time: Double, motion: Double, out: TGlyphFrame) {
    val window = max(g.settleTime - g.startTime, .08)
    val linear = tc01((time - g.startTime) / window)
    val travel = 1 - easeTEnter(linear)
    val e = out.enter
    enterFrame(e, g.enterStyle, g.enterX, g.enterY, g.enterRotation, g.enterScale, travel, linear)
    val reveal = tc01((time - g.startTime) / min(window, MAX_REVEAL_WINDOW))
    val alpha = easeTInOut(tc01(reveal * 2.4))
    val sung = g.endTime - g.startTime
    val attack = min(.12, sung * .5)
    val emphasis = if (sung <= 0) 0.0 else
        easeTInOut(tc01((time - g.startTime) / max(attack, .02))) * (1 - easeTInOut(tc01((time - g.endTime) / EMPHASIS_DECAY)))
    val relStart = max(g.endTime, g.settleTime)
    val release = easeTInOut(tc01((time - relStart) / max(g.releaseTime - relStart, .001)))
    val amount = tc01(motion)
    val spread = release * amount * RELEASE_TRACKING
    val swell = emphasis * CURRENT_EMPHASIS * amount
    out.visible = time >= g.startTime
    out.alpha = alpha
    out.x = e.x * motion + g.trackingX * spread
    out.y = e.y * motion + g.trackingY * spread
    out.rotation = g.rotation + e.rotation * motion
    out.scaleX = e.scaleX + (1 - e.scaleX) * (1 - amount) + swell
    out.scaleY = e.scaleY + (1 - e.scaleY) * (1 - amount) + swell
    out.echoX = e.x * motion
    out.echoY = e.y * motion
    out.echoAlpha = e.echo * (1 - easeTEnter(reveal)) * ECHO_ALPHA * amount
}
