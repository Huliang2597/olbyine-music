// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 隐喻的「图形」（metaphorFigures.ts）：间奏和留白处用线条、弧、点画出的物理示意图
// （轨道、星图、晶格、分子、探测器、费曼图……），连同斜体注记，一笔笔画进墨场。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal class MetaNote(val text: String, val x: Float, val y: Float, val size: Float, val rot: Float, val align: Float, val born: Double)
internal class MetaFigures(val shapes: List<MetaShape>, val notes: List<MetaNote>)

internal enum class MetaFigureKind {
    ORBIT, STARMAP, LATTICE, CELL, MOLECULE, DETECTOR, FEYNMAN, PATHS, DRAFT,
    SHOWER, DECAY, BUBBLE, SPECTRUM, PENGUIN, BOX, COLLIDER, POTENTIAL, RUNNING, CHERENKOV,
}

private const val FTAU = (PI * 2).toFloat()
private const val FPI = PI.toFloat()
private const val STROKE = .016f
private const val BLOB_CORE = .55f
private const val ARC_AT = .9f
private const val WAVE_AMP = .75f

private class Mix(val ink: Float = 1f, val tone: Float = 0f, val accent: Float = 0f)

private class Pen(
    private val cx: Float, private val cy: Float, private val scale: Float, private val rot: Float,
    private val delay: Double, private val mix: Mix = Mix(), private val heavy: Float = 1f,
) {
    val shapes = ArrayList<MetaShape>()
    val notes = ArrayList<MetaNote>()
    private val c = cos(rot)
    private val s = sin(rot)
    private var stroke = 0

    private fun atX(x: Float, y: Float) = cx + (x * c - y * s) * scale
    private fun atY(x: Float, y: Float) = cy + (x * s + y * c) * scale
    private fun born(): Double { val b = delay + (stroke / 3) * .2; stroke++; return b }

    private fun add(shape: Int, x: Float, y: Float, sx: Float, sy: Float, rot: Float = 0f, param: Float = 0f, tone: Float = mix.tone): MetaShape =
        MetaShape(shape, x = x, y = y, sx = sx, sy = sy, rot = rot, param = param, born = born(), ink = mix.ink, tone = tone, accent = mix.accent).also { shapes += it }

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, dashes: Float = 0f, weight: Float = 1f) {
        val ax = atX(x0, y0); val ay = atY(x0, y0); val bx = atX(x1, y1); val by = atY(x1, y1)
        add(META_BAR, (ax + bx) / 2, (ay + by) / 2, hypot(bx - ax, by - ay) / 2, STROKE * weight * heavy, atan2(by - ay, bx - ax), dashes)
    }
    fun line(a: FloatArray, b: FloatArray, dashes: Float = 0f, weight: Float = 1f) = line(a[0], a[1], b[0], b[1], dashes, weight)
    fun line(x0: Float, y0: Float, b: FloatArray, dashes: Float = 0f, weight: Float = 1f) = line(x0, y0, b[0], b[1], dashes, weight)

    fun wave(x0: Float, y0: Float, x1: Float, y1: Float, halfWaves: Float, amp: Float) {
        val ax = atX(x0, y0); val ay = atY(x0, y0); val bx = atX(x1, y1); val by = atY(x1, y1)
        add(META_WAVE, (ax + bx) / 2, (ay + by) / 2, hypot(bx - ax, by - ay) / 2, amp * scale / WAVE_AMP + STROKE * 3,
            atan2(by - ay, bx - ax), halfWaves, mix.tone + (if (heavy > 1f) .2f else 0f))
    }

    fun arc(x: Float, y: Float, radius: Float, mid: Float = 0f, half: Float = FPI, weight: Float = 1f) {
        add(META_ARC, atX(x, y), atY(x, y), radius * scale / ARC_AT, weight * heavy, mid + rot, min(1f, half / FPI))
    }

    fun dot(x: Float, y: Float, radius: Float) { val sz = radius * scale / BLOB_CORE; add(META_BLOB, atX(x, y), atY(x, y), sz, sz) }
    fun dot(p: FloatArray, radius: Float) = dot(p[0], p[1], radius)

    fun orbiter(x: Float, y: Float, orbit: Float, radius: Float, speed: Float, phase: Float) {
        val sz = radius * scale / BLOB_CORE
        add(META_BLOB, atX(x, y), atY(x, y), sz, sz).also { it.orbit = orbit * scale; it.orbitSpeed = speed; it.p1 = phase; it.steady = true }
    }

    fun arrow(x0: Float, y0: Float, x1: Float, y1: Float, at: Float = .55f) {
        line(x0, y0, x1, y1)
        val a = atan2(y1 - y0, x1 - x0)
        val hx = x0 + (x1 - x0) * at; val hy = y0 + (y1 - y0) * at
        for (side in floatArrayOf(.45f, -.45f)) line(hx, hy, hx - cos(a + side) * .11f, hy - sin(a + side) * .11f)
    }

    fun note(text: String, x: Float, y: Float, size: Float, align: Float = 0f, rot: Float = 0f) {
        notes += MetaNote(text, atX(x, y), atY(x, y), size * scale, rot + this.rot, align, born())
    }
    fun note(text: String, p: FloatArray, size: Float, align: Float = 0f) = note(text, p[0], p[1], size, align)
}

private typealias Rng = () -> Float

private fun span(rng: Rng, a: Float, b: Float) = a + rng() * (b - a)
private fun <T> choose(rng: Rng, items: List<T>): T = items[min(items.size - 1, floor(rng() * items.size).toInt())]
private fun <T> shuffle(rng: Rng, items: List<T>): List<T> {
    val list = items.toMutableList()
    for (i in list.size - 1 downTo 1) {
        val o = floor(rng() * (i + 1)).toInt()
        val t = list[i]; list[i] = list[o]; list[o] = t
    }
    return list
}
private fun pt(x: Float, y: Float) = floatArrayOf(x, y)

private fun drawOrbit(pen: Pen, rng: Rng) {
    val rings = 3 + floor(rng() * 2).toInt()
    pen.dot(0f, 0f, .085f)
    for (i in 0 until rings) {
        val r = .3f + i * .7f / (rings - 1)
        pen.arc(0f, 0f, r)
        val size = span(rng, .03f, .055f)
        val dir = if (rng() < .85f) 1f else -1f
        pen.orbiter(0f, 0f, r, size, dir * .1f / r.pow(1.5f), rng() * FTAU)
    }
    val a = span(rng, .2f, 1.2f)
    pen.line(0f, 0f, cos(a), sin(a), 9f)
    pen.arc(0f, 0f, .16f, a / 2, a / 2)
    pen.note(choose(rng, listOf("T² ∝ a³", "a = 1.52 AU", "e = 0.0167", "v² = GM/r")), cos(a) * 1.08f, sin(a) * 1.08f, .15f)
    val ax = span(rng, -.4f, .4f)
    pen.arc(ax, span(rng, .9f, 1.3f), 1.5f, -FPI / 2, .55f)
}

private fun drawStarmap(pen: Pen, rng: Rng) {
    val stars = ArrayList<FloatArray>()
    var tries = 0
    while (stars.size < 7 && tries < 60) {
        val a = rng() * FTAU
        val r = sqrt(rng()) * .85f
        val x = cos(a) * r; val y = sin(a) * r
        if (stars.all { hypot(it[0] - x, it[1] - y) > .32f }) stars += pt(x, y)
        tries++
    }
    stars.sortBy { it[0] }
    stars.forEachIndexed { i, p ->
        pen.dot(p, span(rng, .03f, .07f))
        if (i > 0) pen.line(stars[i - 1], p)
    }
    val named = stars.getOrElse(1) { stars[0] }
    val crossed = stars.last()
    pen.arc(named[0], named[1], .14f)
    pen.note(choose(rng, listOf("α", "β", "γ", "δ")), named[0] + .18f, named[1] + .14f, .17f)
    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
        pen.line(crossed[0] + dx * .1f, crossed[1] + dy * .1f, crossed[0] + dx * .24f, crossed[1] + dy * .24f)
    }
    val mid = span(rng, .9f, 2.2f)
    pen.arc(0f, 0f, 1.08f, mid, .5f)
    for (tick in -2..2) {
        val a = mid + tick * .22f
        pen.line(cos(a) * 1.08f, sin(a) * 1.08f, cos(a) * 1.16f, sin(a) * 1.16f)
    }
    pen.note(choose(rng, listOf("δ −05° 23′", "RA 05h 35m", "z = 0.0073", "d = 4.2 ly")), -.95f, -1.05f, .14f)
}

private fun drawLattice(pen: Pen, rng: Rng) {
    val gamma = choose(rng, listOf(FPI / 3, FPI / 2, 1.3f))
    val pitch = .46f
    val bx = cos(gamma) * pitch; val by = sin(gamma) * pitch
    fun at(col: Int, row: Int) = pt((col - 1.5f) * pitch + (row - 1) * bx, (row - 1) * by)
    for (row in 0 until 3) for (col in 0 until 4) {
        val p = at(col, row)
        if (col < 3) pen.line(p, at(col + 1, row))
        if (row < 2) pen.line(p, at(col, row + 1))
        pen.dot(p, .045f)
    }
    val o = at(1, 0)
    pen.line(o, at(2, 0), 0f, 2.2f)
    pen.line(o, at(1, 1), 0f, 2.2f)
    pen.note("a", o[0] + pitch / 2, o[1] - .14f, .16f, .5f)
    pen.note("b", o[0] + bx / 2 - .14f, o[1] + by / 2, .16f, .5f)
    for (col in 0 until 3) { val p = at(col, 1); pen.arc(p[0] + (pitch + bx) / 2, p[1] + by / 2, .05f) }
    pen.note(choose(rng, listOf("nλ = 2d sinθ", "a = 5.43 Å", "(1 1 1)", "G · R = 2πn")), -.9f, -.82f, .15f)
}

private fun drawCell(pen: Pen, rng: Rng) {
    val half = .52f
    val front = listOf(pt(-half - .2f, -half - .14f), pt(half - .2f, -half - .14f), pt(half - .2f, half - .14f), pt(-half - .2f, half - .14f))
    val back = front.map { pt(it[0] + .44f, it[1] + .32f) }
    for (i in 0 until 4) {
        val n = (i + 1) % 4
        pen.line(front[i], front[n])
        pen.line(back[i], back[n], if (i == 0 || i == 3) 7f else 0f)
        pen.line(front[i], back[i], if (i == 0) 5f else 0f)
        pen.dot(front[i], .055f)
        pen.dot(back[i], .045f)
    }
    val fcc = rng() < .5f
    if (fcc) {
        for (face in listOf(front, back)) pen.arc((face[0][0] + face[2][0]) / 2, (face[0][1] + face[2][1]) / 2, .06f)
        for (i in 0..3) { val n = (i + 1) % 4; pen.arc((front[i][0] + back[n][0]) / 2, (front[i][1] + back[n][1]) / 2, .05f) }
    } else {
        pen.dot(.02f, .02f, .075f)
        pen.line(front[0], back[2], 9f)
    }
    pen.note(if (fcc) "fcc" else "bcc", -half - .2f, half + .38f, .18f)
    pen.note(choose(rng, listOf("a = 3.61 Å", "a = 2.87 Å", "[1 0 0]", "Z = 4")), -half - .2f, -half - .36f, .14f)
}

private fun drawMolecule(pen: Pen, rng: Rng) {
    if (rng() < .55f) {
        fun vertex(i: Int, r: Float) = pt(cos(FPI / 6 + i * FPI / 3) * r, sin(FPI / 6 + i * FPI / 3) * r)
        for (i in 0 until 6) {
            pen.line(vertex(i, .5f), vertex(i + 1, .5f))
            if (i % 2 == 0) {
                val a = vertex(i, .39f); val b = vertex(i + 1, .39f)
                pen.line(a[0] + (b[0] - a[0]) * .12f, a[1] + (b[1] - a[1]) * .12f, b[0] + (a[0] - b[0]) * .12f, b[1] + (a[1] - b[1]) * .12f)
            }
        }
        val groups = shuffle(rng, listOf("OH", "NH₂", "CH₃", "Cl", "COOH"))
        val picks = shuffle(rng, listOf(0, 1, 2, 3, 4, 5))
        picks.take(1 + floor(rng() * 2).toInt()).forEachIndexed { order, i ->
            pen.line(vertex(i, .5f), vertex(i, .86f))
            pen.note(groups[order], vertex(i, 1.02f), .16f, .5f)
        }
        pen.note(choose(rng, listOf("C₆H₆", "sp²", "π", "1.39 Å")), 0f, -1.05f, .15f, .5f)
        return
    }
    data class M(val arms: Int, val angle: Float, val label: String, val formula: String)
    val m = choose(rng, listOf(M(2, 104.5f, "104.5", "H₂O"), M(3, 120f, "120", "BF₃"), M(4, 109.5f, "109.5", "CH₄"), M(2, 180f, "180", "CO₂")))
    val spread = if (m.arms == 2) m.angle * FPI / 180 else FTAU / m.arms
    val start = FPI / 2 - (if (m.arms == 2) spread / 2 else 0f)
    pen.dot(0f, 0f, .13f)
    for (i in 0 until m.arms) {
        val d = start + i * spread
        pen.line(cos(d) * .14f, sin(d) * .14f, cos(d) * .62f, sin(d) * .62f, 0f, 1.6f)
        pen.dot(cos(d) * .7f, sin(d) * .7f, .08f)
    }
    if (m.angle < 180) {
        pen.arc(0f, 0f, .3f, start + spread / 2, spread / 2)
        pen.note("${m.label}°", cos(start + spread / 2) * .42f, sin(start + spread / 2) * .42f, .13f, .5f)
    }
    pen.note(m.formula, 0f, -.95f, .18f, .5f)
}

private fun drawDetector(pen: Pen, rng: Rng) {
    pen.arc(0f, 0f, .32f)
    pen.arc(0f, 0f, .62f)
    pen.arc(0f, 0f, 1f, 0f, FPI, 1.6f)
    pen.dot(0f, 0f, .035f)
    for (t in 5 + floor(rng() * 4).toInt() downTo 1) {
        val bend = span(rng, .55f, 2.4f)
        val dir = rng() * FTAU
        val side = if (rng() < .5f) 1f else -1f
        val reach = if (rng() < .3f) .62f else 1f
        val centre = dir + side * FPI / 2
        val half = kotlin.math.asin(min(1f, reach / (2 * bend)))
        pen.arc(cos(centre) * bend, sin(centre) * bend, bend, centre + FPI + side * half, half)
    }
    val jets = listOf(rng() * FTAU, rng() * FTAU)
    for (tw in 7 + floor(rng() * 4).toInt() downTo 1) {
        val a = choose(rng, jets) + span(rng, -.35f, .35f)
        val h = span(rng, .05f, .3f)
        pen.line(cos(a) * 1.04f, sin(a) * 1.04f, cos(a) * (1.04f + h), sin(a) * (1.04f + h), 0f, 2.4f)
    }
    pen.note(choose(rng, listOf("√s = 13 TeV", "pT > 20 GeV", "|η| < 2.5", "B = 3.8 T")), -1f, -1.3f, .14f)
}

private fun drawFeynman(pen: Pen, rng: Rng) {
    when (floor(rng() * 3).toInt()) {
        0 -> {
            val n = choose(rng, listOf(listOf("e⁻", "e⁺", "γ", "μ⁻", "μ⁺"), listOf("u", "d", "W", "e", "ν"), listOf("q", "q", "g", "t", "t")))
            pen.arrow(-1f, .6f, -.35f, 0f)
            pen.arrow(-.35f, 0f, -1f, -.6f)
            pen.wave(-.35f, 0f, .35f, 0f, 7f, .07f)
            pen.arrow(.35f, 0f, 1f, .6f)
            pen.arrow(1f, -.6f, .35f, 0f)
            pen.dot(-.35f, 0f, .04f)
            pen.dot(.35f, 0f, .04f)
            pen.note(n[0], -1.02f, .78f, .17f, .5f)
            pen.note(n[1], -1.02f, -.78f, .17f, .5f)
            pen.note(n[2], 0f, .22f, .17f, .5f)
            pen.note(n[3], 1.02f, .78f, .17f, .5f)
            pen.note(n[4], 1.02f, -.78f, .17f, .5f)
        }
        1 -> {
            for (y in floatArrayOf(.45f, -.45f)) { pen.arrow(-1f, y, 0f, y); pen.arrow(0f, y, 1f, y); pen.dot(0f, y, .04f) }
            pen.wave(0f, .45f, 0f, -.45f, 9f, .07f)
            pen.note("e⁻", -1.02f, .64f, .17f, .5f)
            pen.note("p", -1.02f, -.66f, .17f, .5f)
            pen.note("γ", .2f, 0f, .17f, .5f)
            pen.note("−ie γμ", .2f, .68f, .13f)
        }
        else -> {
            pen.wave(-1f, 0f, -.4f, 0f, 7f, .07f)
            pen.arc(0f, 0f, .4f)
            pen.wave(.4f, 0f, 1f, 0f, 7f, .07f)
            pen.dot(-.4f, 0f, .04f)
            pen.dot(.4f, 0f, .04f)
            pen.line(0f, .4f, -.1f, .46f)
            pen.line(0f, .4f, -.1f, .34f)
            pen.line(0f, -.4f, .1f, -.34f)
            pen.line(0f, -.4f, .1f, -.46f)
            pen.note("γ", -.72f, .2f, .17f, .5f)
            pen.note("k", 0f, .6f, .15f, .5f)
            pen.note("O(α²)", .5f, -.66f, .14f)
        }
    }
    pen.line(-.9f, -1f, .9f, -1f, 0f, .8f)
    pen.line(.9f, -1f, .8f, -.95f, 0f, .8f)
    pen.line(.9f, -1f, .8f, -1.05f, 0f, .8f)
    pen.note("t", 1f, -1f, .14f)
}

private fun drawPaths(pen: Pen, rng: Rng) {
    pen.dot(-.9f, 0f, .06f)
    pen.dot(.9f, 0f, .06f)
    pen.line(-.9f, 0f, .9f, 0f, 0f, 1.5f)
    for (hw in 1..6) pen.wave(-.9f, 0f, .9f, 0f, hw.toFloat(), span(rng, .12f, .6f) / sqrt(hw.toFloat()))
    pen.note("A", -1.08f, 0f, .17f, .5f)
    pen.note("B", 1.08f, 0f, .17f, .5f)
    pen.note(choose(rng, listOf("Z = ∫Dφ exp(iS/ħ)", "δS = 0", "S = ∫ L dt", "⟨B|A⟩ = Σ exp(iS/ħ)")), -.9f, -.85f, .15f)
}

private val FORMULAS = listOf(
    "E² = p²c² + m²c⁴", "S = ∫ L d⁴x", "∇·E = ρ/ε₀", "Δx Δp ≥ ħ/2", "r = 2GM/c²", "1/(p² − m² + iε)", "∫ d⁴k/(2π)⁴", "α ≈ 1/137",
    "Σ 1/n² = π²/6", "H ψ = E ψ", "∂μ Fμν = Jν", "T = 2.725 K", "F = G m₁m₂/r²", "dS ≥ 0", "β = −11 + 2n/3",
)

private fun drawDraft(pen: Pen, rng: Rng) {
    val lines = shuffle(rng, FORMULAS).take(4)
    val struck = floor(rng() * 2).toInt()
    lines.forEachIndexed { row, text ->
        val y = .85f - row * .3f
        val width = text.codePointCount(0, text.length) * .085f
        pen.note(text, -1f, y, .16f)
        if (row == struck) pen.line(-1.04f, y - .03f, -1 + width + .04f, y + .04f)
        if (row == 2) pen.line(-1f, y - .12f, -1 + width, y - .12f)
        if (row == 3) {
            val x0 = -1.08f; val x1 = -1 + width + .08f; val y0 = y - .14f; val y1 = y + .14f
            pen.line(x0, y0, x1, y0); pen.line(x1, y0, x1, y1); pen.line(x1, y1, x0, y1); pen.line(x0, y1, x0, y0)
        }
    }
    val ox = -.2f; val oy = -1.1f
    pen.line(ox, oy, ox + 1.2f, oy)
    pen.line(ox, oy, ox, oy + .62f)
    val peak = span(rng, .45f, .8f)
    for (i in 0 until 11) {
        val x = .08f + i * .1f
        val off = (x - peak) / .11f
        pen.dot(ox + x, oy + .06f + .5f / (1 + off * off) + span(rng, -.025f, .025f), .022f)
    }
    pen.line(ox + peak, oy, ox + peak, oy + .6f, 7f)
    pen.note(choose(rng, listOf("m = 125 GeV", "Γ", "m₀", "σ(E)")), ox + peak + .06f, oy + .64f, .13f)
    pen.note(choose(rng, listOf("∴", "= 0 ?", "→ ∞", "+ h.c.", "QED")), .55f, .55f, .2f)
}

private fun drawShower(pen: Pen, rng: Rng) {
    pen.arrow(-1.05f, 0f, -.6f, 0f)
    pen.note("e⁻", -1.05f, .16f, .16f)
    class Node(val x: Float, val y: Float, val photon: Boolean)
    var layer = listOf(Node(-.6f, 0f, false))
    for (gen in 0 until 4) {
        val spread = .42f / (1 shl gen)
        val next = ArrayList<Node>()
        if (gen > 0) pen.line(layer[0].x, -.95f, layer[0].x, .95f, 11f)
        for (n in layer) {
            pen.dot(n.x, n.y, .022f)
            for (side in intArrayOf(1, -1)) {
                val child = Node(n.x + .38f, n.y + side * spread * span(rng, .8f, 1.15f), if (n.photon) false else side > 0)
                if (child.photon) pen.wave(n.x, n.y, child.x, child.y, 5f, .028f) else pen.line(n.x, n.y, child.x, child.y)
                next += child
            }
        }
        layer = next
    }
    pen.note("X₀", -.22f, -1.08f, .15f, .5f)
    pen.note(choose(rng, listOf("N ≈ 2ⁿ", "E/2ⁿ < Ec", "tmax ∝ ln E")), .2f, 1.1f, .14f)
}

private fun drawDecay(pen: Pen, rng: Rng) {
    val n = choose(rng, listOf(
        listOf("H", "Z", "μ⁺", "μ⁻", "e⁺", "e⁻", "m = 125 GeV"),
        listOf("H", "W", "ℓ", "ν", "q", "q", "BR ≈ 21%"),
        listOf("t t", "W", "b", "ℓν", "b", "jj", "m = 173 GeV"),
    ))
    pen.dot(-.95f, 0f, .07f)
    pen.line(-.95f, 0f, -.4f, 0f, 5f)
    pen.dot(-.4f, 0f, .035f)
    pen.note(n[0], -.95f, .2f, .18f, .5f)
    val leaves = listOf(listOf(n[2], n[3]), listOf(n[4], n[5]))
    listOf(1f, -1f).forEachIndexed { branch, side ->
        val y = side * .52f
        pen.wave(-.4f, 0f, .2f, y, 7f, .045f)
        pen.dot(.2f, y, .035f)
        pen.note(n[1], -.16f, y * .5f + side * .2f, .16f, .5f)
        listOf(1f, -1f).forEachIndexed { leaf, fork ->
            val end = y + fork * .3f
            pen.arrow(.2f, y, .9f, end)
            pen.note(leaves[branch][leaf], 1.04f, end, .16f, .5f)
        }
    }
    pen.note(n[6], -1f, -1f, .14f)
}

private fun spiral(pen: Pen, x: Float, y: Float, radius: Float, shrink: Float, direction: Float, flip: Float) {
    var turn = 0
    while (turn < 5 && radius - turn * shrink > .03f) {
        val centre = x + direction * (radius - (if (turn % 2 == 0) 0f else shrink))
        pen.arc(centre, y, radius - turn * shrink, (if (turn % 2 == 0) 1f else -1f) * flip * (FPI / 2), FPI / 2)
        turn++
    }
}

private fun drawBubble(pen: Pen, rng: Rng) {
    val vx = span(rng, -.15f, .15f); val vy = span(rng, -.25f, .05f)
    pen.line(-1.1f, vy - .25f, vx, vy, 9f)
    pen.dot(vx, vy, .03f)
    spiral(pen, vx, vy, span(rng, .3f, .42f), .07f, -1f, 1f)
    spiral(pen, vx, vy, span(rng, .36f, .5f), .085f, 1f, -1f)
    for (t in 2 + floor(rng() * 2).toInt() downTo 1) {
        val a = span(rng, -.5f, .5f)
        pen.line(vx, vy, vx + cos(a) * 1.1f, vy + sin(a) * 1.1f)
    }
    for (b in 0 until 7) pen.dot(-.95f + b * (.2f - b * .012f), .75f + b * .03f, .02f)
    for (c in listOf(pt(-.85f, -.85f), pt(.85f, .8f))) {
        pen.line(c[0] - .1f, c[1], c[0] + .1f, c[1])
        pen.line(c[0], c[1] - .1f, c[0], c[1] + .1f)
    }
    pen.note("γ → e⁺e⁻", vx - .5f, vy - .62f, .15f)
    pen.note(choose(rng, listOf("B = 2 T", "p = 0.3 B r", "Λ → p π⁻")), .3f, -1f, .14f)
}

private fun drawSpectrum(pen: Pen, rng: Rng) {
    val ox = -.9f; val oy = -.8f
    pen.line(ox, oy, 1f, oy)
    pen.line(ox, oy, ox, .85f)
    val peak = 6 + floor(rng() * 4).toInt()
    val bins = 14
    val width = 1.8f / bins
    for (bin in 0 until bins) {
        val off = (bin - peak) / .9f
        val h = 1.35f * exp(-bin * .2f) + .3f * exp(-off * off) + .05f
        val x = ox + .05f + bin * width
        pen.line(x, oy + h, x + width, oy + h)
        val p = oy + h + span(rng, -.06f, .06f)
        pen.dot(x + width / 2, p, .022f)
        pen.line(x + width / 2, p - .07f, x + width / 2, p + .07f)
    }
    val px = ox + .05f + (peak + .5f) * width
    pen.line(px, oy, px, oy + .95f, 7f)
    pen.note(choose(rng, listOf("125", "91.2", "3.1")), px, oy - .14f, .14f, .5f)
    pen.note(choose(rng, listOf("m(γγ)  GeV", "m(μμ)  GeV", "m(4ℓ)  GeV")), 1f, oy - .14f, .14f, 1f)
    pen.note("Events", ox - .14f, .85f, .14f, 1f, FPI / 2)
    pen.note(choose(rng, listOf("5σ", "S/√B", "χ²/ndf = 1.1")), px + .12f, oy + 1.02f, .16f)
}

private fun drawPenguin(pen: Pen, rng: Rng) {
    pen.arrow(-1.05f, .15f, -.45f, .15f)
    pen.arrow(-.45f, .15f, .45f, .15f, .3f)
    pen.arrow(.45f, .15f, 1.05f, .15f)
    pen.arc(0f, .15f, .45f, FPI / 2, FPI / 2)
    pen.dot(-.45f, .15f, .035f); pen.dot(.45f, .15f, .035f); pen.dot(0f, .15f, .035f)
    pen.wave(0f, .15f, 0f, -.5f, 9f, .05f)
    pen.dot(0f, -.5f, .035f)
    pen.arrow(0f, -.5f, .75f, -.3f)
    pen.arrow(.75f, -.8f, 0f, -.5f)
    pen.note("b", -1.05f, .33f, .17f, .5f)
    pen.note("s", 1.05f, .33f, .17f, .5f)
    pen.note("W", 0f, .76f, .17f, .5f)
    pen.note(choose(rng, listOf("t", "u, c, t")), -.22f, .02f, .14f, .5f)
    pen.note("g", .18f, -.2f, .16f, .5f)
    pen.note("q", .88f, -.28f, .15f, .5f)
    pen.note("q", .88f, -.84f, .15f, .5f)
    pen.note(choose(rng, listOf("b → s g", "Vtb V*ts", "O(GF αs)")), -1f, -.95f, .14f)
}

private fun drawBox(pen: Pen, rng: Rng) {
    val m = choose(rng, listOf(listOf("K⁰", "s", "d"), listOf("B⁰", "b", "d"), listOf("D⁰", "c", "u")))
    val meson = m[0]; val upper = m[1]; val lower = m[2]
    pen.arrow(-1.05f, .38f, -.42f, .38f)
    pen.arrow(-.42f, .38f, .42f, .38f)
    pen.arrow(.42f, .38f, 1.05f, .38f)
    pen.arrow(1.05f, -.38f, .42f, -.38f)
    pen.arrow(.42f, -.38f, -.42f, -.38f)
    pen.arrow(-.42f, -.38f, -1.05f, -.38f)
    pen.wave(-.42f, .38f, -.42f, -.38f, 7f, .05f)
    pen.wave(.42f, .38f, .42f, -.38f, 7f, .05f)
    for (x in floatArrayOf(-.42f, .42f)) { pen.dot(x, .38f, .035f); pen.dot(x, -.38f, .035f) }
    pen.note(upper, -.75f, .56f, .16f, .5f)
    pen.note(lower, -.75f, -.58f, .16f, .5f)
    pen.note(lower, .75f, .56f, .16f, .5f)
    pen.note(upper, .75f, -.58f, .16f, .5f)
    pen.note("u, c, t", 0f, .56f, .13f, .5f)
    pen.note("W", -.62f, 0f, .16f, .5f)
    pen.note("W", .62f, 0f, .16f, .5f)
    pen.note(meson, -1.25f, 0f, .18f, .5f)
    pen.note(choose(rng, listOf("Δm", "ΔF = 2", "ε ≈ 2.2×10⁻³")), -.3f, -1f, .15f)
}

private fun drawCollider(pen: Pen, rng: Rng) {
    pen.arc(.15f, .1f, .85f, 0f, FPI, 1.4f)
    pen.arc(.15f, .1f, .79f)
    pen.arc(-.52f, -.68f, .27f)
    pen.arc(-.92f, -.9f, .1f)
    pen.line(-1.3f, -1.02f, -1f, -.96f, 0f, 2.2f)
    pen.line(-.84f, -.84f, -.72f, -.86f)
    pen.line(-.33f, -.49f, -.42f, -.52f)
    val turn = rng() * .6f
    val ips = intArrayOf(1, 2, 5, 8)
    for (p in 0 until 4) {
        val a = turn + p * FPI / 2
        val c = cos(a); val s = sin(a)
        pen.dot(.15f + c * .82f, .1f + s * .82f, .05f)
        pen.line(.15f + c * .7f, .1f + s * .7f, .15f + c * .95f, .1f + s * .95f, 0f, 1.6f)
        pen.note("IP${ips[p]}", .15f + c * 1.12f, .1f + s * 1.12f, .13f, .5f)
    }
    for ((a, radius, way) in listOf(Triple(turn + .8f, .85f, 1f), Triple(turn + .8f + FPI, .79f, -1f))) {
        val x = .15f + cos(a) * radius; val y = .1f + sin(a) * radius
        val along = a + way * FPI / 2
        for (side in floatArrayOf(.5f, -.5f)) pen.line(x, y, x - cos(along + side) * .12f, y - sin(along + side) * .12f)
    }
    pen.note(choose(rng, listOf("27 km", "C = 26.7 km", "2808 bunches")), .15f, .1f, .16f, .5f)
    pen.note(choose(rng, listOf("√s = 13.6 TeV", "L = 2×10³⁴", "B = 8.3 T")), .15f, -.14f, .13f, .5f)
    pen.note("LINAC", -1.3f, -1.18f, .12f)
}

private fun drawPotential(pen: Pen, rng: Rng) {
    fun curve(x: Float) = 3.2f * (x * x - .5f).pow(2) - .6f
    pen.line(-1.15f, -.78f, 1.15f, -.78f)
    pen.line(0f, -.9f, 0f, .9f)
    val steps = 22
    for (s in 0 until steps) {
        val x0 = -1.05f + s * 2.1f / steps
        val x1 = -1.05f + (s + 1) * 2.1f / steps
        pen.line(x0, curve(x0), x1, curve(x1), 0f, 1.3f)
    }
    val side = if (rng() < .5f) 1f else -1f
    val valley = side * sqrt(.5f)
    pen.arc(0f, curve(0f) + .07f, .06f)
    pen.dot(valley, curve(valley) + .07f, .065f)
    pen.line(side * .1f, curve(0f) + .02f, valley - side * .12f, curve(valley) + .24f, 6f)
    pen.line(valley, -.78f, valley, curve(valley), 5f)
    pen.note("V(φ)", .08f, .92f, .16f)
    pen.note("φ", 1.2f, -.92f, .16f, .5f)
    pen.note("v", valley, -.92f, .15f, .5f)
    pen.note(choose(rng, listOf("v = 246 GeV", "μ² < 0", "V = μ²φ² + λφ⁴", "mH² = 2λv²")), -1.1f, -1.12f, .14f)
}

private fun drawRunning(pen: Pen, rng: Rng) {
    val ox = -.9f; val oy = -.8f
    pen.line(ox, oy, 1.05f, oy)
    pen.line(ox, oy, ox, .85f)
    for (t in 1..6) pen.line(ox + t * .28f, oy, ox + t * .28f, oy + (if (t % 2 == 0) .08f else .05f))
    val meet = span(rng, .5f, .7f)
    val gap = if (rng() < .5f) .09f else .02f
    val subs = listOf("₁", "₂", "₃")
    floatArrayOf(.62f, .05f, -.5f).forEachIndexed { i, start ->
        val end = -.02f + (i - 1) * -gap
        val slope = (end - start) / (meet - ox)
        pen.line(ox, start, 1f, start + slope * (1 - ox), 0f, if (i == 2) 1.6f else 1f)
        pen.note("α${subs[i]}⁻¹", ox + .08f, start + .13f, .15f)
    }
    pen.line(meet, oy, meet, .6f, 9f)
    pen.note(choose(rng, listOf("10¹⁶ GeV", "MGUT", "Λ")), meet, oy - .14f, .14f, .5f)
    pen.note("log Q", 1.05f, oy - .14f, .14f, 1f)
    pen.note(choose(rng, listOf("β₀ = 11 − 2n/3", "dα/d ln Q = β(α)", "SUSY ?")), 0f, .92f, .14f)
}

private fun drawCherenkov(pen: Pen, rng: Rng) {
    val sine = span(rng, .42f, .6f)
    val angle = kotlin.math.asin(sine)
    pen.arrow(-1.1f, 0f, 1.05f, 0f, .92f)
    for (w in 0 until 6) {
        val x = -.85f + w * .3f
        pen.arc(x, 0f, (.9f - x) * sine)
        pen.dot(x, 0f, .02f)
    }
    val reach = 1.75f * cos(angle)
    for (side in floatArrayOf(1f, -1f)) {
        pen.line(.9f, 0f, .9f - cos(angle) * reach, side * sin(angle) * reach, 0f, 1.5f)
        val fx = .9f - cos(angle) * reach * .55f; val fy = side * sin(angle) * reach * .55f
        pen.wave(fx, fy, fx + sin(angle) * .5f, fy + side * cos(angle) * .5f, 6f, .035f)
    }
    pen.arc(.9f, 0f, .3f, FPI - angle / 2, angle / 2)
    pen.note("θ", .5f, .1f, .15f, .5f)
    pen.note("cos θ = 1/nβ", -1.1f, -1.12f, .15f)
    pen.note(choose(rng, listOf("β > 1/n", "n = 1.33", "v > c/n")), .35f, 1.02f, .14f)
}

private fun drawKind(kind: MetaFigureKind, pen: Pen, rng: Rng) = when (kind) {
    MetaFigureKind.ORBIT -> drawOrbit(pen, rng)
    MetaFigureKind.STARMAP -> drawStarmap(pen, rng)
    MetaFigureKind.LATTICE -> drawLattice(pen, rng)
    MetaFigureKind.CELL -> drawCell(pen, rng)
    MetaFigureKind.MOLECULE -> drawMolecule(pen, rng)
    MetaFigureKind.DETECTOR -> drawDetector(pen, rng)
    MetaFigureKind.FEYNMAN -> drawFeynman(pen, rng)
    MetaFigureKind.PATHS -> drawPaths(pen, rng)
    MetaFigureKind.DRAFT -> drawDraft(pen, rng)
    MetaFigureKind.SHOWER -> drawShower(pen, rng)
    MetaFigureKind.DECAY -> drawDecay(pen, rng)
    MetaFigureKind.BUBBLE -> drawBubble(pen, rng)
    MetaFigureKind.SPECTRUM -> drawSpectrum(pen, rng)
    MetaFigureKind.PENGUIN -> drawPenguin(pen, rng)
    MetaFigureKind.BOX -> drawBox(pen, rng)
    MetaFigureKind.COLLIDER -> drawCollider(pen, rng)
    MetaFigureKind.POTENTIAL -> drawPotential(pen, rng)
    MetaFigureKind.RUNNING -> drawRunning(pen, rng)
    MetaFigureKind.CHERENKOV -> drawCherenkov(pen, rng)
}

private val TONE_MIX = Mix(ink = 0f, tone = .75f, accent = 0f)
private const val TONE_HEAVY = 2.6f
private const val FIGURE_LIMIT = 240
private const val BACKDROP_LIMIT = 48

internal fun metaDrawFigure(kind: MetaFigureKind, rng: Rng, x: Float = 0f, y: Float = 0f, scale: Float = 1f, rot: Float = 0f, delay: Double = 0.0, toned: Boolean = false): MetaFigures {
    val pen = if (toned) Pen(x, y, scale, rot, delay, TONE_MIX, TONE_HEAVY) else Pen(x, y, scale, rot, delay)
    drawKind(kind, pen, rng)
    return MetaFigures(pen.shapes, if (toned) emptyList() else pen.notes)
}

private val STAGE_SLOTS = listOf(pt(-.72f, .3f), pt(.72f, -.3f), pt(0f, -.1f))
private const val FIGURE_REACH = 1.35f
private const val WIDE_MARGIN = 1.1f
private const val FRAME_SPILL = 1.15f

private class Cell(val x: Float, val y: Float, val scale: Float)

private fun freeCells(halfW: Float, halfH: Float, aspect: Float, rng: Rng): List<Cell> {
    val frameH = maxOf(halfH, .6f, max(halfW, .8f) / aspect) * WIDE_MARGIN * FRAME_SPILL
    val frameW = frameH * aspect
    val cell = min(5f, max(2.4f, min(frameW, frameH) / 1.1f))
    val columns = max(1, Math.round(frameW * 2 / cell))
    val rows = max(1, Math.round(frameH * 2 / cell))
    val cellW = frameW * 2 / columns
    val cellH = frameH * 2 / rows
    val cells = ArrayList<Cell>()
    for (row in 0 until rows) for (column in 0 until columns) {
        val x0 = -frameW + column * cellW
        val y0 = -frameH + row * cellH
        if (x0 < halfW + .15f && x0 + cellW > -halfW - .15f && y0 < halfH + .15f && y0 + cellH > -halfH - .15f) continue
        cells += Cell(x0 + cellW / 2, y0 + cellH / 2, min(2.4f, min(cellW, cellH) / (2 * FIGURE_REACH)))
    }
    return shuffle(rng, cells)
}

internal fun metaPlanFigures(bounds: MetaRect, rng: Rng, amount: Float, interlude: Boolean, aspect: Float = 1.6f): MetaFigures {
    val shapes = ArrayList<MetaShape>()
    val notes = ArrayList<MetaNote>()
    if (amount <= 0f) return MetaFigures(shapes, notes)
    val halfW = (bounds.x1 - bounds.x0) / 2
    val halfH = (bounds.y1 - bounds.y0) / 2
    val reach = maxOf(halfW, halfH, 2f)
    val cells = if (interlude) emptyList() else freeCells(halfW, halfH, min(4f, max(.25f, aspect)), rng)
    val wanted = if (cells.isNotEmpty()) cells.size * .5f * min(1.5f, amount) + rng() * .6f else 1.6f * amount + rng() * .9f
    val total = if (interlude) min(STAGE_SLOTS.size, 1 + Math.round(amount)) else min(4, max(1, Math.round(wanted)))
    val kinds = shuffle(rng, MetaFigureKind.values().toList())
    val sides = shuffle(rng, listOf(0, 1, 2, 3))
    val under = metaDrawFigure(
        kinds[total], rng, span(rng, -.35f, .35f) * halfW, span(rng, -.35f, .35f) * halfH,
        reach * (if (interlude) .6f else .85f) * span(rng, .85f, 1.2f), span(rng, -.3f, .3f), 0.0, true,
    )
    shapes += under.shapes
    for (index in 0 until total) {
        var scale = (if (interlude) 1.2f else min(2f, max(1f, reach * .36f))) * span(rng, .85f, 1.15f)
        val x: Float; val y: Float
        if (interlude) {
            val slot = STAGE_SLOTS[index % STAGE_SLOTS.size]
            x = slot[0] * halfW + span(rng, -.25f, .25f)
            y = slot[1] * halfH + span(rng, -.3f, .3f)
        } else if (index < cells.size) {
            val c = cells[index]
            val fit = span(rng, .7f, .95f)
            scale = max(.8f, c.scale * fit)
            x = c.x + span(rng, -1f, 1f) * c.scale * (1 - fit) * FIGURE_REACH
            y = c.y + span(rng, -1f, 1f) * c.scale * (1 - fit) * FIGURE_REACH
        } else {
            val out = scale * FIGURE_REACH + .2f
            val side = sides[index]
            val along = span(rng, -.7f, .7f)
            x = if (side < 2) along * halfW else (if (side == 2) -1f else 1f) * (halfW + out)
            y = if (side < 2) (if (side == 0) 1f else -1f) * (halfH + out) else along * halfH
        }
        val f = metaDrawFigure(kinds[index % kinds.size], rng, x, y, scale, span(rng, -.12f, .12f), .3 + index * .7)
        shapes += f.shapes
        notes += f.notes
    }
    return MetaFigures(if (shapes.size > FIGURE_LIMIT) shapes.subList(0, FIGURE_LIMIT).toList() else shapes, notes)
}

private fun pad2(v: Float) = max(0, floor(v).toInt()).toString().padStart(2, '0')
private fun timecode(sec: Float) = "${pad2(sec / 60)}:${pad2(sec % 60)}"

internal fun metaPlanBackdrop(bounds: MetaRect, rng: Rng, amount: Float, interlude: Boolean, cueIndex: Int, cueTime: Float): MetaFigures {
    val halfW = (bounds.x1 - bounds.x0) / 2
    val halfH = (bounds.y1 - bounds.y0) / 2
    val reach = maxOf(halfW, halfH, 2f)
    val shapes = ArrayList<MetaShape>()
    fun tone(shape: Int, x: Float = 0f, y: Float = 0f, sx: Float = 1f, sy: Float = 1f, rot: Float = 0f, param: Float = 0f, tone: Float = 0f) {
        shapes += MetaShape(shape, x = x, y = y, sx = sx, sy = sy, rot = rot, param = param, tone = tone)
    }
    if (amount > 0f) {
        when (choose(rng, listOf("band", "band", "grid", "arcs", "dots", "plain"))) {
            "band" -> {
                val upright = rng() < .3f
                val half = (if (upright) halfW else halfH) * span(rng, .3f, .75f)
                val shift = (if (upright) halfW else halfH) * span(rng, -.7f, .7f)
                val t = span(rng, .3f, .5f)
                val r = (if (upright) FPI / 2 else 0f) + (if (rng() < .4f) span(rng, -.2f, .2f) else 0f)
                tone(META_BAR, x = if (upright) shift else 0f, y = if (upright) 0f else shift, sx = reach * 9, sy = half, tone = t, rot = r)
            }
            "grid" -> {
                val pitch = max(1f, reach / 3.5f)
                val columns = min(7, kotlin.math.ceil((halfW + pitch * 2) / pitch).toInt())
                val rows = min(5, kotlin.math.ceil((halfH + pitch * 2) / pitch).toInt())
                for (c in -columns..columns) tone(META_BAR, x = c * pitch, sx = rows * pitch, sy = .022f, rot = FPI / 2, tone = if (c == 0) .8f else .4f)
                for (r in -rows..rows) tone(META_BAR, y = r * pitch, sx = columns * pitch, sy = .022f, tone = if (r == 0) .8f else .4f)
            }
            "arcs" -> {
                val cx = (if (rng() < .5f) -1f else 1f) * (halfW + reach * .6f)
                val cy = (if (rng() < .5f) -1f else 1f) * (halfH + reach * .4f)
                for (ring in 1..5) tone(META_ARC, x = cx, y = cy, sx = reach * .7f * ring / ARC_AT, sy = 2.5f, param = 1f, tone = .55f)
            }
            "dots" -> {
                val pitch = max(.9f, reach / 3)
                val skew = if (rng() < .5f) .5f else 0f
                for (row in -2..2) for (column in -3..3) {
                    tone(META_BLOB, x = (column + (if (row % 2 == 0) 0f else skew)) * pitch, y = row * pitch * .87f, sx = .2f, sy = .2f, tone = 1f)
                }
            }
        }
    }
    val base = if (shapes.size > BACKDROP_LIMIT) shapes.subList(0, BACKDROP_LIMIT).toList() else shapes
    if (interlude) return MetaFigures(base, emptyList())
    val pen = Pen(0f, 0f, 1f, 0f, 0.0)
    val furniture = choose(rng, listOf("rules", "rules", "crop", "margin", "none"))
    val left = -halfW - .1f
    val right = halfW + .1f
    val size = min(.34f, max(.2f, reach * .07f))
    when (furniture) {
        "rules" -> {
            pen.line(left, halfH + .3f, right, halfH + .3f, 0f, 2.6f)
            pen.line(left, -halfH - .3f, right, -halfH - .3f)
            pen.note(pad2(cueIndex.toFloat()), left, halfH + .3f + size * .95f, size)
            pen.note(timecode(cueTime), right, -halfH - .3f - size * .95f, size, 1f)
        }
        "crop" -> {
            for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
                val x = sx * (halfW + .3f); val y = sy * (halfH + .3f)
                pen.line(x + sx * .12f, y, x + sx * .5f, y)
                pen.line(x, y + sy * .12f, x, y + sy * .5f)
            }
            pen.note("${pad2(cueIndex.toFloat())} — ${timecode(cueTime)}", 0f, -halfH - .3f - size * 1.1f, size, .5f)
        }
        "margin" -> {
            val x = left - .3f
            pen.line(x, -halfH, x, halfH, 0f, 1.8f)
            for (t in 0..4) {
                val y = -halfH + t * halfH / 2
                pen.line(x, y, x + (if (t % 2 == 0) .22f else .12f), y)
            }
            pen.note("${pad2(cueIndex.toFloat())} / ${timecode(cueTime)}", x - size * .9f, halfH, size, 1f, FPI / 2)
        }
    }
    return MetaFigures(base + pen.shapes, pen.notes)
}

internal class MetaNoteGlyph(val char: String, val x: Float, val y: Float, val size: Float, val rot: Float, val born: Double)

internal fun metaLayoutNotes(notes: List<MetaNote>, measure: (String) -> Float): List<MetaNoteGlyph> {
    val out = ArrayList<MetaNoteGlyph>()
    for (note in notes) {
        val chars = splitGraphemes(note.text)
        val adv = FloatArray(chars.size) { measure(chars[it]) * note.size }
        val total = adv.sum()
        val c = cos(note.rot); val s = sin(note.rot)
        var p = -total * note.align
        chars.forEachIndexed { i, ch ->
            val along = p + adv[i] / 2
            p += adv[i]
            if (ch.isBlank()) return@forEachIndexed
            out += MetaNoteGlyph(ch, note.x + along * c, note.y + along * s, note.size, note.rot, note.born)
        }
    }
    return out
}
