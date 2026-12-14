// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩：调色板与网点生成器（对应 temperaPalette.ts、temperaHatch.ts）。
// 调色板从主题派生 paper→ink 的四档明暗阶梯；mono 压成灰阶，gradient 用封面取色拉到阶梯上。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

// ---------------------------------------------------------------------------------------------
// 颜色

internal fun tRgb(r: Int, g: Int, b: Int, a: Int = 255) = (a shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

/** colorMix.mixColors：按 sRGB 线性混合，结果不透明。 */
internal fun tMixColor(from: Int, to: Int, amount: Double): Int {
    val t = amount.coerceIn(0.0, 1.0)
    fun ch(s: Int) = ((from ushr s and 0xff) + ((to ushr s and 0xff) - (from ushr s and 0xff)) * t).roundToInt()
    return tRgb(ch(16), ch(8), ch(0))
}

internal fun tLum(c: Int): Double = (c ushr 16 and 0xff) * .2126 + (c ushr 8 and 0xff) * .7152 + (c and 0xff) * .0722

internal fun tWithAlpha(c: Int, a: Double) = (c and 0xffffff) or ((a.coerceIn(0.0, 1.0) * 255).roundToInt() shl 24)

private fun toGray(c: Int): Int { val l = tLum(c).roundToInt(); return tRgb(l, l, l) }

internal val TONE_STOPS = doubleArrayOf(.12, .3, .52, .72)

internal class TPalette(
    val paper: Int,
    val ink: Int,
    val blockA: Int,
    val blockB: Int,
    val blockC: Int,
    val accent: Int,
    val line: Int,
    val shadow: Int,
    val tone1: Int,
    val tone2: Int,
    val tone3: Int,
    val tone4: Int,
    /** gradient 模式下的四色 ramp（paper→ink），平涂模式为 null。 */
    val gradient: IntArray?,
    /** gradient 模式下文字的 ramp：保留彩度，只保证与 paper 亮度差 ≥88。 */
    val textGradient: IntArray?,
) {
    fun tone(i: Int) = when (i) { 1 -> tone1; 2 -> tone2; 3 -> tone3; else -> tone4 }
}

private const val MIN_INK_CONTRAST = 96

private fun ensureInkContrast(paper: Int, ink: Int): Int {
    if (abs(tLum(ink) - tLum(paper)) >= MIN_INK_CONTRAST) return ink
    val target = if (tLum(paper) < 128) 0xfff4f4f2.toInt() else 0xff141414.toInt()
    val tinted = tMixColor(target, ink, .14)
    return if (abs(tLum(tinted) - tLum(paper)) >= MIN_INK_CONTRAST) tinted else target
}

private fun matchLuminance(color: Int, target: Int): Int {
    val cur = tLum(color)
    val want = tLum(target)
    if (cur <= .5) return target
    val g = want / cur
    val r = min(255.0, (color ushr 16 and 0xff) * g).roundToInt()
    val gg = min(255.0, (color ushr 8 and 0xff) * g).roundToInt()
    val b = min(255.0, (color and 0xff) * g).roundToInt()
    val scaled = tRgb(r, gg, b)
    return if (abs(tLum(scaled) - want) > 1.5) target else scaled
}

private fun toneLadder(paper: Int, ink: Int, tintA: Int?, tintB: Int?): IntArray {
    fun step(i: Int, tint: Int?): Int {
        val base = tMixColor(paper, ink, TONE_STOPS[i])
        return if (tint != null) matchLuminance(tMixColor(base, tint, .3), base) else base
    }
    return intArrayOf(step(0, tintA), step(1, tintB), step(2, tintA), step(3, null))
}

private fun gradientRamp(paper: Int, ink: Int, sources: List<Int>): IntArray {
    val ranked = sources.sortedBy { tLum(it) }
    val ordered = if (tLum(ink) < tLum(paper)) ranked.reversed() else ranked
    return IntArray(4) { i ->
        val rung = tMixColor(paper, ink, TONE_STOPS[i])
        val hue = ordered.getOrNull(i % max(ordered.size, 1))
        if (hue != null) matchLuminance(tMixColor(rung, hue, .78), rung) else rung
    }
}

private fun enforceReadable(paper: Int, color: Int): Int {
    val pl = tLum(paper)
    if (abs(tLum(color) - pl) >= 88) return color
    val away = if (pl < 128) 0xffffffff.toInt() else 0xff101010.toInt()
    for (s in 1..5) {
        val pushed = tMixColor(color, away, s * .16)
        if (abs(tLum(pushed) - pl) >= 88) return pushed
    }
    return tMixColor(color, away, .8)
}

private const val THEME_HUE_MIX = .32

internal fun resolveTemperaPalette(theme: FxTheme, mode: String, cover: List<Int>): TPalette {
    if (mode == "mono") {
        val paper = toGray(theme.background)
        var ink = toGray(theme.primary)
        val pg = paper ushr 16 and 0xff
        if (abs((ink ushr 16 and 0xff) - pg) < 96) ink = if (pg < 128) 0xfff2f2f2.toInt() else 0xff141414.toInt()
        val t = toneLadder(paper, ink, null, null)
        return TPalette(
            paper, ink, tMixColor(paper, ink, .08), tMixColor(paper, ink, .18), tMixColor(paper, ink, .34), tMixColor(paper, ink, .85),
            tWithAlpha(tMixColor(paper, ink, .55), .55), tWithAlpha(tMixColor(paper, ink, .75), .35), t[0], t[1], t[2], t[3], null, null,
        )
    }
    val paper = theme.background or 0xff000000.toInt()
    val ink = ensureInkContrast(paper, theme.primary or 0xff000000.toInt())
    if (mode == "gradient") {
        val themeHues = listOf(theme.accent, theme.secondary, theme.primary, ink).map { it or 0xff000000.toInt() }
        val hues = if (cover.size >= 2) cover.take(4).mapIndexed { i, c -> tMixColor(c, themeHues[i % themeHues.size], THEME_HUE_MIX) } else themeHues
        val ramp = gradientRamp(paper, ink, hues)
        return TPalette(
            paper, ink, ramp[0], ramp[1], ramp[2], theme.accent or 0xff000000.toInt(),
            tWithAlpha(tMixColor(paper, ink, .6), .5), tWithAlpha(tMixColor(paper, ink, .8), .32),
            ramp[0], ramp[1], ramp[2], ramp[3], ramp, IntArray(4) { enforceReadable(paper, hues[it % hues.size]) },
        )
    }
    val t = toneLadder(paper, ink, theme.accent or 0xff000000.toInt(), theme.secondary or 0xff000000.toInt())
    return TPalette(
        paper, ink, tMixColor(paper, theme.accent, .55), tMixColor(paper, theme.secondary, .6), tMixColor(paper, ink, .78),
        theme.accent or 0xff000000.toInt(), tWithAlpha(tMixColor(paper, ink, .6), .5), tWithAlpha(tMixColor(paper, ink, .8), .32),
        t[0], t[1], t[2], t[3], null, null,
    )
}

// ---------------------------------------------------------------------------------------------
// 网点生成器（纯函数，多边形为扁平 DoubleArray）

internal class THatchSpec(val angle: Double, val spacing: Double, val width: Double)

internal class TSeg(val x1: Double, val y1: Double, val x2: Double, val y2: Double)

internal class TMark(val x: Double, val y: Double, val size: Double, val rotation: Double)

private const val TAU = PI * 2
private const val MAX_HATCH_LINES = 320

internal fun buildHatchSpec(seed: Long, salt: Int, scale: Double = 1.0): THatchSpec {
    val ai = floor(tHash01(seed, 1, salt) * 4).toInt()
    val angle = doubleArrayOf(-PI / 4, PI / 4, -PI / 3, PI / 6).getOrElse(ai) { PI / 4 }
    val di = floor(tHash01(seed, 2, salt) * 3).toInt()
    val spacing = doubleArrayOf(9.0, 13.0, 18.0).getOrElse(di) { 13.0 } * scale
    return THatchSpec(angle, spacing, max(.8, spacing * (.16 + tHash01(seed, 3, salt) * .14)))
}

internal fun rectPolygon(x: Double, y: Double, w: Double, h: Double) = doubleArrayOf(x, y, x + w, y, x + w, y + h, x, y + h)

internal fun circlePolygon(cx: Double, cy: Double, r: Double, segments: Int = 28): DoubleArray {
    val n = max(6, segments)
    return DoubleArray(n * 2) { k -> val a = (k / 2).toDouble() / n * TAU; if (k % 2 == 0) cx + cos(a) * r else cy + sin(a) * r }
}

internal fun diamondPolygon(cx: Double, cy: Double, rx: Double, ry: Double) = doubleArrayOf(cx, cy - ry, cx + rx, cy, cx, cy + ry, cx - rx, cy)

private fun clipToConvex(poly: DoubleArray, ax: Double, ay: Double, dx: Double, dy: Double, span: Double): TSeg? {
    val n = poly.size / 2
    var cx = 0.0; var cy = 0.0
    for (i in 0 until n) { cx += poly[i * 2]; cy += poly[i * 2 + 1] }
    cx /= n; cy /= n
    var tMin = -span; var tMax = span
    for (i in 0 until n) {
        val x0 = poly[i * 2]; val y0 = poly[i * 2 + 1]
        val x1 = poly[(i + 1) % n * 2]; val y1 = poly[(i + 1) % n * 2 + 1]
        var nx = y1 - y0; var ny = -(x1 - x0)
        if (nx * (cx - x0) + ny * (cy - y0) > 0) { nx = -nx; ny = -ny }
        val den = nx * dx + ny * dy
        val num = nx * (ax - x0) + ny * (ay - y0)
        if (abs(den) < 1e-9) { if (num > 0) return null; continue }
        val t = -num / den
        if (den > 0) tMax = min(tMax, t) else tMin = max(tMin, t)
        if (tMin > tMax) return null
    }
    if (tMax - tMin < .5) return null
    return TSeg(ax + dx * tMin, ay + dy * tMin, ax + dx * tMax, ay + dy * tMax)
}

/** 用平行线填满凸多边形；coverage 从中点往两端收短。 */
internal fun buildHatchLines(poly: DoubleArray, spec: THatchSpec, coverage: Double = 1.0): List<TSeg> {
    if (poly.size < 6 || spec.spacing <= 0) return emptyList()
    var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
    for (i in poly.indices step 2) { minX = min(minX, poly[i]); maxX = max(maxX, poly[i]); minY = min(minY, poly[i + 1]); maxY = max(maxY, poly[i + 1]) }
    val cx = (minX + maxX) / 2; val cy = (minY + maxY) / 2
    val diag = hypot(maxX - minX, maxY - minY)
    if (diag <= 0) return emptyList()
    val dx = cos(spec.angle); val dy = sin(spec.angle)
    val px = -dy; val py = dx
    val steps = min(MAX_HATCH_LINES / 2, ceil(diag / (spec.spacing * 2)).toInt() + 2)
    val cov = coverage.coerceIn(0.0, 1.0)
    val out = ArrayList<TSeg>()
    for (s in -steps..steps) {
        val off = s * spec.spacing
        val c = clipToConvex(poly, cx + px * off, cy + py * off, dx, dy, diag) ?: continue
        if (cov >= 1) { out += c; continue }
        val mx = (c.x1 + c.x2) / 2; val my = (c.y1 + c.y2) / 2
        out += TSeg(mx + (c.x1 - mx) * cov, my + (c.y1 - my) * cov, mx + (c.x2 - mx) * cov, my + (c.y2 - my) * cov)
    }
    return out
}

internal fun buildScribblePath(seed: Long, salt: Int, cx: Double, cy: Double, r: Double, turns: Double = 2.0): DoubleArray {
    val per = 13
    val total = max(per, (per * max(1.0, turns)).roundToInt())
    val out = DoubleArray((total + 1) * 2)
    for (i in 0..total) {
        val p = i.toDouble() / total
        val a = p * TAU * max(1.0, turns)
        val jr = (tHash01(seed, i, salt) - .5) * r * .26
        val ja = (tHash01(seed, i, salt + 7) - .5) * .22
        val cr = r * (.52 + .48 * p) + jr
        out[i * 2] = cx + cos(a + ja) * cr
        out[i * 2 + 1] = cy + sin(a + ja) * cr * .82
    }
    return out
}

internal fun buildWavyPath(seed: Long, salt: Int, x0: Double, x1: Double, y: Double, amp: Double, steps: Int = 24): DoubleArray {
    val n = max(2, steps)
    val out = DoubleArray((n + 1) * 2)
    for (i in 0..n) {
        val p = i.toDouble() / n
        val wave = sin(p * TAU * 1.5 + tHash01(seed, 0, salt) * TAU)
        val j = (tHash01(seed, i, salt) - .5) * amp * .5
        out[i * 2] = x0 + (x1 - x0) * p
        out[i * 2 + 1] = y + wave * amp + j
    }
    return out
}

private fun markRow(seed: Long, salt: Int, x: Double, y: Double, count: Int, spacing: Double, size: Double, angle: Double): List<TMark> {
    val dx = cos(angle); val dy = sin(angle)
    return List(max(0, count)) { i ->
        val d = i * spacing + (tHash01(seed, i, salt) - .5) * spacing * .16
        TMark(x + dx * d, y + dy * d, size * (.82 + tHash01(seed, i, salt + 3) * .36), (tHash01(seed, i, salt + 11) - .5) * .3)
    }
}

internal fun buildCrossRow(seed: Long, salt: Int, x: Double, y: Double, count: Int, spacing: Double, size: Double = 9.0, angle: Double = 0.0) =
    markRow(seed, salt, x, y, count, spacing, size, angle)

internal fun buildDotRow(seed: Long, salt: Int, x: Double, y: Double, count: Int, spacing: Double, size: Double = 4.0, angle: Double = PI / 2) =
    markRow(seed, salt, x, y, count, spacing, size, angle)

internal fun buildDotGrid(width: Double, height: Double, spacing: Double, size: Double = 1.6): List<TMark> {
    if (spacing <= 0 || width <= 0 || height <= 0) return emptyList()
    val cols = min(200, ceil(width / spacing).toInt() + 1)
    val rows = min(200, ceil(height / spacing).toInt() + 1)
    val out = ArrayList<TMark>(cols * rows)
    for (r in 0 until rows) for (c in 0 until cols) out += TMark(c * spacing + if (r % 2 == 0) 0.0 else spacing / 2, r * spacing, size, 0.0)
    return out
}

internal fun buildCrossingLines(seed: Long, salt: Int, width: Double, height: Double, count: Int): List<TSeg> =
    List(min(3, max(0, count))) { i ->
        val ay = height * (.18 + tHash01(seed, i, salt) * .64)
        val sign = if (tHash01(seed, i, salt + 5) > .5) 1 else -1
        val a = sign * (.07 + tHash01(seed, i, salt + 9) * .11)
        val reach = width * .9
        TSeg(-width * .3, ay - tan(a) * reach, width * 1.3, ay + tan(a) * reach)
    }
