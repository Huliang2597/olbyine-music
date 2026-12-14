// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/lineart/recipes.ts + diagrams.ts
// 光学线稿：几何图元 → 折线 + 闪点。坐标一律高度单位（x 在 0..aspect）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal class LPt(@JvmField val x: Double, @JvmField val y: Double)

internal fun pt(x: Double, y: Double) = LPt(x, y)

internal class LinePath(
    val points: List<LPt>,
    val width: Double,
    val alpha: Double,
    val delay: Double,
    val span: Double,
    val dash: DoubleArray? = null,
)

internal class LineNode(val at: LPt, val size: Double, val delay: Double, val twinklePhase: Double)

internal class ArtSpec(val paths: List<LinePath>, val nodes: List<LineNode>) {
    companion object {
        val EMPTY = ArtSpec(emptyList(), emptyList())
    }
}

internal fun mergeArt(vararg specs: ArtSpec) = ArtSpec(specs.flatMap { it.paths }, specs.flatMap { it.nodes })

private const val TAU = PI * 2

// ---- recipes.ts ----

internal fun arcPoints(cx: Double, cy: Double, r: Double, from: Double, to: Double, steps: Int = 64): List<LPt> =
    List(steps + 1) { i ->
        val a = from + (to - from) * i / steps
        pt(cx + cos(a) * r, cy + sin(a) * r)
    }

internal fun cubicPoints(p0: LPt, p1: LPt, p2: LPt, p3: LPt, steps: Int = 40): List<LPt> =
    List(steps + 1) { i ->
        val t = i.toDouble() / steps
        val u = 1 - t
        val a = u * u * u
        val b = 3 * u * u * t
        val c = 3 * u * t * t
        val d = t * t * t
        pt(a * p0.x + b * p1.x + c * p2.x + d * p3.x, a * p0.y + b * p1.y + c * p2.y + d * p3.y)
    }

private fun line(a: LPt, b: LPt) = listOf(a, b)

internal fun protractorHalo(
    cx: Double, cy: Double, radius: Double, delay: Double = 0.0, alpha: Double = 0.5, spokeStep: Double = PI / 12,
): ArtSpec {
    val from = PI * 0.04
    val to = PI * 0.96
    val inner = radius * 0.62
    val paths = mutableListOf(
        LinePath(arcPoints(cx, cy, radius, to, from, 96), 0.0016, alpha, delay, 0.45),
        LinePath(arcPoints(cx, cy, inner, from, to, 72), 0.0013, alpha * 0.8, delay + 0.08, 0.4),
        LinePath(arcPoints(cx, cy, radius * 1.18, from + 0.1, to - 0.1, 80), 0.0011, alpha * 0.45, delay + 0.2, 0.4, doubleArrayOf(0.004, 0.009)),
    )
    val nodes = mutableListOf<LineNode>()
    var index = 0
    var a = PI / 2 - spokeStep * 5
    while (a <= PI / 2 + spokeStep * 5 + 1e-6) {
        val long = index % 2 == 0
        val r0 = inner * 0.2
        val r1 = radius * (if (long) 1.12 else 1.02)
        paths += LinePath(
            line(pt(cx + cos(a) * r0, cy + sin(a) * r0), pt(cx + cos(a) * r1, cy + sin(a) * r1)),
            if (long) 0.0013 else 0.0009, alpha * (if (long) 0.7 else 0.45), delay + 0.12 + abs(a - PI / 2) * 0.12, 0.3,
        )
        if (long) nodes += LineNode(pt(cx + cos(a) * radius, cy + sin(a) * radius), 0.022, delay + 0.45, index * 1.7)
        index++
        a += spokeStep
    }
    a = from
    while (a <= to) {
        paths += LinePath(
            line(pt(cx + cos(a) * radius, cy + sin(a) * radius), pt(cx + cos(a) * radius * 0.975, cy + sin(a) * radius * 0.975)),
            0.0008, alpha * 0.4, delay + 0.25 + (a - from) * 0.05, 0.15,
        )
        a += PI / 72
    }
    return ArtSpec(paths, nodes)
}

internal fun viewfinderFrame(
    aspect: Double, left0: Double, top: Double, right0: Double, bottom: Double, delay: Double = 0.0, alpha: Double = 0.3,
): ArtSpec {
    val left = left0 * aspect
    val right = right0 * aspect
    val corner = 0.03
    val paths = mutableListOf(
        LinePath(listOf(pt(left, top), pt(right, top), pt(right, bottom), pt(left, bottom), pt(left, top)), 0.0009, alpha * 0.55, delay, 0.6),
    )
    val corners = listOf(
        listOf(pt(left, top + corner), pt(left, top), pt(left + corner, top)),
        listOf(pt(right - corner, top), pt(right, top), pt(right, top + corner)),
        listOf(pt(right, bottom - corner), pt(right, bottom), pt(right - corner, bottom)),
        listOf(pt(left + corner, bottom), pt(left, bottom), pt(left, bottom - corner)),
    )
    corners.forEachIndexed { i, points -> paths += LinePath(points, 0.0018, alpha, delay + 0.1 + i * 0.05, 0.2) }
    val ticks = 12
    for (i in 1 until ticks) {
        val x = left + (right - left) * i / ticks
        val y = top + (bottom - top) * i / ticks
        val len = if (i % 3 == 0) 0.014 else 0.007
        val d = delay + 0.3 + i * 0.01
        paths += LinePath(line(pt(x, top), pt(x, top + len)), 0.0008, alpha * 0.6, d, 0.1)
        paths += LinePath(line(pt(x, bottom), pt(x, bottom - len)), 0.0008, alpha * 0.6, d, 0.1)
        paths += LinePath(line(pt(left, y), pt(left + len, y)), 0.0008, alpha * 0.6, d, 0.1)
        paths += LinePath(line(pt(right, y), pt(right - len, y)), 0.0008, alpha * 0.6, d, 0.1)
    }
    listOf(left + (right - left) * 0.14, right - (right - left) * 0.14).forEachIndexed { i, x ->
        paths += LinePath(line(pt(x, top + 0.06), pt(x, bottom - 0.06)), 0.001, alpha * 0.5, delay + 0.35 + i * 0.05, 0.4, doubleArrayOf(0.003, 0.012))
    }
    return ArtSpec(paths, emptyList())
}

internal fun sprout(cx: Double, baseY: Double, size: Double, delay: Double = 0.0, alpha: Double = 0.55, open: Double = 1.0): ArtSpec {
    val paths = mutableListOf(
        LinePath(cubicPoints(pt(cx, 1.04), pt(cx + 0.01, 0.94), pt(cx - 0.008, baseY + 0.08), pt(cx, baseY)), 0.0016, alpha, delay, 0.3),
    )
    val nodes = mutableListOf<LineNode>()
    fun leaf(side: Int, index: Int) {
        val lean = (0.2 + 0.2 * open) * PI
        val dx = sin(lean) * side
        val dy = -cos(lean)
        val nx = -dy
        val ny = dx
        val tip = pt(cx + dx * size, baseY + dy * size - size * 0.12)
        val bulge = size * 0.34
        fun at(along: Double, across: Double) = pt(
            cx + dx * size * along + nx * across,
            baseY + dy * size * along + ny * across - size * 0.12 * along * along,
        )
        val base = pt(cx, baseY)
        val leafDelay = delay + 0.22 + index * 0.08
        paths += LinePath(cubicPoints(base, at(0.3, bulge), at(0.78, bulge * 0.9), tip, 48), 0.0026, alpha, leafDelay, 0.35)
        paths += LinePath(cubicPoints(base, at(0.3, -bulge * 0.95), at(0.8, -bulge * 0.6), tip, 48), 0.0026, alpha, leafDelay + 0.04, 0.35)
        paths += LinePath(cubicPoints(base, at(0.35, bulge * 0.08), at(0.7, bulge * 0.05), tip, 32), 0.0011, alpha * 0.7, leafDelay + 0.12, 0.3)
        for (v in 1..4) {
            val f = v / 5.2
            val start = at(f, bulge * 0.04)
            for (s in intArrayOf(1, -1)) {
                val end = at(f + 0.14, s * bulge * (0.72 - f * 0.35))
                paths += LinePath(cubicPoints(start, at(f + 0.04, s * bulge * 0.25), at(f + 0.1, s * bulge * 0.5), end, 16), 0.0008, alpha * 0.45, leafDelay + 0.2 + v * 0.03, 0.18)
            }
        }
        nodes += LineNode(tip, 0.03, leafDelay + 0.3, index * 2.1)
        nodes += LineNode(at(0.45, bulge * 0.86), 0.014, leafDelay + 0.33, index * 2.1 + 1)
        nodes += LineNode(at(0.6, -bulge * 0.8), 0.012, leafDelay + 0.36, index * 2.1 + 2)
    }
    leaf(-1, 0)
    leaf(1, 1)
    nodes += LineNode(pt(cx, baseY), 0.02, delay + 0.3, 0.5)
    return ArtSpec(paths, nodes)
}

internal fun scatteredSparks(
    aspect: Double, count: Int, random: () -> Double, delay: Double = 0.0,
    region: DoubleArray = doubleArrayOf(0.05, 0.08, 0.95, 0.92),
): ArtSpec {
    val (x0, y0, x1, y1) = region.toList()
    val nodes = List(count) { i ->
        val x = (x0 + (x1 - x0) * random()) * aspect
        val y = y0 + (y1 - y0) * random()
        val size = 0.006 + random() * 0.012
        val d = delay + random() * 0.5
        LineNode(pt(x, y), size, d, i * 2.399)
    }
    return ArtSpec(emptyList(), nodes)
}

internal fun blindsWindow(x: Double, y: Double, w: Double, h: Double, slats: Int, delay: Double = 0.0, alpha: Double = 0.5): ArtSpec {
    val paths = mutableListOf(LinePath(listOf(pt(x, y), pt(x + w, y), pt(x + w, y + h), pt(x, y + h), pt(x, y)), 0.0018, alpha, delay, 0.5))
    for (i in 1 until slats) {
        val sy = y + h * i / slats
        paths += LinePath(line(pt(x, sy), pt(x + w, sy)), 0.001, alpha * 0.6, delay + 0.1 + i * 0.03, 0.2)
    }
    return ArtSpec(paths, listOf(LineNode(pt(x + w, y + h), 0.018, delay + 0.4, 1.0)))
}

internal fun prismTriangle(cx: Double, cy: Double, size: Double, delay: Double = 0.0, alpha: Double = 0.7): ArtSpec {
    val h = size * sqrt(3.0) / 2
    val top = pt(cx, cy - h * 2 / 3)
    val left = pt(cx - size / 2, cy + h / 3)
    val right = pt(cx + size / 2, cy + h / 3)
    return ArtSpec(
        listOf(
            LinePath(listOf(top, right, left, top), 0.0022, alpha, delay, 0.5),
            LinePath(listOf(top, pt(cx, cy + h / 3)), 0.0008, alpha * 0.4, delay + 0.3, 0.3, doubleArrayOf(0.004, 0.008)),
        ),
        listOf(top, left, right).mapIndexed { i, at -> LineNode(at, 0.02, delay + 0.4 + i * 0.05, i * 1.3) },
    )
}

internal fun slitBarrier(cx: Double, y: Double, width: Double, gap: Double, separation: Double, delay: Double = 0.0, alpha: Double = 0.6): ArtSpec {
    val a = cx - separation / 2
    val b = cx + separation / 2
    val segments = listOf(cx - width / 2 to a - gap / 2, a + gap / 2 to b - gap / 2, b + gap / 2 to cx + width / 2)
    return ArtSpec(
        segments.mapIndexed { i, (from, to) -> LinePath(line(pt(from, y), pt(to, y)), 0.0026, alpha, delay + i * 0.08, 0.3) },
        listOf(a, b).mapIndexed { i, x -> LineNode(pt(x, y), 0.022, delay + 0.35 + i * 0.05, i * 2.0) },
    )
}

// ---- diagrams.ts ----

/** 线条样式：null 表示用默认值。under(...) = JS 的 `{ 默认值, ...style }`。 */
internal data class LStyle(
    val width: Double? = null, val alpha: Double? = null, val delay: Double? = null,
    val span: Double? = null, val dash: DoubleArray? = null,
) {
    val d: Double get() = delay ?: 0.0

    fun under(width: Double? = null, alpha: Double? = null, delay: Double? = null, span: Double? = null, dash: DoubleArray? = null) =
        LStyle(this.width ?: width, this.alpha ?: alpha, this.delay ?: delay, this.span ?: span, this.dash ?: dash)
}

private val S0 = LStyle()

private fun path(points: List<LPt>, s: LStyle = S0) =
    LinePath(points, s.width ?: 0.0016, s.alpha ?: 0.55, s.delay ?: 0.0, s.span ?: 0.4, s.dash)

private fun node(at: LPt, size: Double = 0.018, delay: Double = 0.4, twinklePhase: Double = 0.0) = LineNode(at, size, delay, twinklePhase)

internal fun segment(a: LPt, b: LPt, s: LStyle = S0) = path(listOf(a, b), s)

internal fun ellipsePath(
    cx: Double, cy: Double, rx: Double, ry: Double, rotation: Double = 0.0, from: Double = 0.0, to: Double = TAU, steps: Int = 96,
): List<LPt> {
    val c = cos(rotation)
    val s = sin(rotation)
    return arcPoints(0.0, 0.0, 1.0, from, to, steps).map { p -> pt(cx + p.x * rx * c - p.y * ry * s, cy + p.x * rx * s + p.y * ry * c) }
}

internal fun circlePath(cx: Double, cy: Double, r: Double, s: LStyle = S0) = path(ellipsePath(cx, cy, r, r), s)

internal fun rays(
    cx: Double, cy: Double, r0: Double, r1: Double, count: Int, from: Double = 0.0, to: Double = TAU, style: LStyle = S0,
): ArtSpec = ArtSpec(
    List(count) { i ->
        val a = from + (to - from) * (i + (if (to - from >= TAU - 1e-6) 0.0 else 0.5)) / count
        segment(
            pt(cx + cos(a) * r0, cy + sin(a) * r0), pt(cx + cos(a) * r1, cy + sin(a) * r1),
            style.under(width = 0.001, alpha = 0.4).copy(delay = style.d + i.toDouble() / count * 0.3, span = style.span ?: 0.2),
        )
    },
    emptyList(),
)

private fun concentric(cx: Double, cy: Double, radii: List<Double>, style: LStyle = S0) = ArtSpec(
    radii.mapIndexed { i, r -> circlePath(cx, cy, r, style.under(width = 0.0011, alpha = 0.45).copy(delay = style.d + i * 0.06)) },
    emptyList(),
)

internal fun crossWindow(x: Double, y: Double, w: Double, h: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(listOf(pt(x, y), pt(x + w, y), pt(x + w, y + h), pt(x, y + h), pt(x, y)), style.under(width = 0.002, alpha = 0.55)),
        segment(pt(x + w / 2, y), pt(x + w / 2, y + h), LStyle(0.0014, 0.45, style.d + 0.15)),
        segment(pt(x, y + h / 2), pt(x + w, y + h / 2), LStyle(0.0014, 0.45, style.d + 0.2)),
    ),
    listOf(node(pt(x + w / 2, y + h / 2), 0.02, style.d + 0.4)),
)

internal fun archWindow(x: Double, y: Double, w: Double, h: Double, style: LStyle = S0): ArtSpec {
    val r = w / 2
    val top = y + r
    return ArtSpec(
        listOf(
            path(listOf(pt(x, y + h), pt(x, top)) + arcPoints(x + r, top, r, PI, TAU, 40) + listOf(pt(x + w, y + h), pt(x, y + h)), style.under(width = 0.0018, alpha = 0.55)),
            segment(pt(x + r, y), pt(x + r, y + h), LStyle(0.001, 0.35, style.d + 0.2)),
        ),
        listOf(node(pt(x + r, y + 0.01), 0.018, style.d + 0.4)),
    )
}

internal fun roseWindow(cx: Double, cy: Double, r: Double, style: LStyle = S0) = mergeArt(
    concentric(cx, cy, listOf(r, r * 0.62, r * 0.22), style.under(width = 0.0016, alpha = 0.55)),
    rays(cx, cy, r * 0.22, r, 12, 0.0, TAU, LStyle(delay = style.d + 0.2)),
    ArtSpec(
        List(12) { i ->
            val a = i / 12.0 * TAU
            circlePath(cx + cos(a) * r * 0.8, cy + sin(a) * r * 0.8, r * 0.14, LStyle(0.0009, 0.35, style.d + 0.35 + i * 0.02))
        },
        listOf(node(pt(cx, cy), 0.028, style.d + 0.5)),
    ),
)

internal fun doorSlit(cx: Double, top: Double, bottom: Double, gap: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        segment(pt(cx - gap / 2, top), pt(cx - gap / 2, bottom), style.under(width = 0.0018, alpha = 0.55)),
        segment(pt(cx + gap / 2, top), pt(cx + gap / 2, bottom), style.under(width = 0.0018, alpha = 0.55).copy(delay = style.d + 0.05)),
        segment(pt(cx - gap / 2 - 0.25, bottom), pt(cx + gap / 2 + 0.25, bottom), LStyle(0.001, 0.35, style.d + 0.2)),
    ),
    listOf(node(pt(cx, top + 0.02), 0.02, style.d + 0.4)),
)

internal fun gridPanel(x: Double, y: Double, w: Double, h: Double, cols: Int, rows: Int, diagonal: Boolean = false, style: LStyle = S0): ArtSpec {
    val paths = mutableListOf(path(listOf(pt(x, y), pt(x + w, y), pt(x + w, y + h), pt(x, y + h), pt(x, y)), style.under(width = 0.0018, alpha = 0.5)))
    val inner = LStyle(0.0009, 0.32, style.d + 0.15, 0.25)
    if (diagonal) {
        val n = cols + rows
        for (i in 1 until n) {
            val t = i.toDouble() / n
            paths += segment(pt(x + w * min(1.0, t * 2), y + h * max(0.0, t * 2 - 1)), pt(x + w * max(0.0, t * 2 - 1), y + h * min(1.0, t * 2)), inner)
            paths += segment(pt(x + w * (1 - min(1.0, t * 2)), y + h * max(0.0, t * 2 - 1)), pt(x + w * (1 - max(0.0, t * 2 - 1)), y + h * min(1.0, t * 2)), inner)
        }
    } else {
        for (i in 1 until cols) paths += segment(pt(x + w * i / cols, y), pt(x + w * i / cols, y + h), inner)
        for (j in 1 until rows) paths += segment(pt(x, y + h * j / rows), pt(x + w, y + h * j / rows), inner)
    }
    return ArtSpec(paths, emptyList())
}

internal fun tallWindows(x0: Double, x1: Double, y: Double, h: Double, count: Int, style: LStyle = S0) = mergeArt(
    *Array(count) { i ->
        val w = (x1 - x0) / count * 0.45
        val x = x0 + (x1 - x0) * (i + 0.5) / count - w / 2
        archWindow(x, y, w, h, style.under(alpha = 0.45).copy(delay = style.d + i * 0.07))
    },
)

internal fun shards(aspect: Double, random: () -> Double, count: Int, style: LStyle = S0) = ArtSpec(
    List(count) { i ->
        val cx = (0.1 + random() * 0.8) * aspect
        val cy = 0.12 + random() * 0.76
        val r = 0.025 + random() * 0.05
        val a = random() * TAU
        val points = intArrayOf(0, 1, 2, 0).map { k -> pt(cx + cos(a + k * TAU / 3) * r, cy + sin(a + k * TAU / 3) * r * (0.7 + random() * 0.6)) }
        path(points, style.under(width = 0.0014, alpha = 0.5).copy(delay = style.d + i * 0.04, span = 0.25))
    },
    emptyList(),
)

internal fun spectrumLines(x0: Double, x1: Double, y: Double, h: Double, random: () -> Double, count: Int, style: LStyle = S0) = ArtSpec(
    listOf(segment(pt(x0, y + h / 2), pt(x1, y + h / 2), style.under(width = 0.001, alpha = 0.35))) +
        List(count) { i ->
            val x = x0 + (x1 - x0) * (0.05 + 0.9 * random())
            val k = 0.3 + random() * 0.7
            segment(pt(x, y + h / 2), pt(x, y + h / 2 - h * k), LStyle(0.0012 + random() * 0.0012, 0.4 + k * 0.3, style.d + 0.1 + i * 0.03, 0.2))
        },
    emptyList(),
)

internal fun cubeSplitter(cx: Double, cy: Double, size: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(listOf(pt(cx - size / 2, cy - size / 2), pt(cx + size / 2, cy - size / 2), pt(cx + size / 2, cy + size / 2), pt(cx - size / 2, cy + size / 2), pt(cx - size / 2, cy - size / 2)), style.under(width = 0.002, alpha = 0.6)),
        segment(pt(cx - size / 2, cy + size / 2), pt(cx + size / 2, cy - size / 2), LStyle(0.0012, 0.45, style.d + 0.2)),
    ),
    listOf(node(pt(cx, cy), 0.022, style.d + 0.35)),
)

internal fun rainbowArcs(cx: Double, cy: Double, r: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(arcPoints(cx, cy, r, PI * 1.08, PI * 1.92, 72), style.under(width = 0.0018, alpha = 0.5)),
        path(arcPoints(cx, cy, r * 1.18, PI * 1.1, PI * 1.9, 72), LStyle(0.001, 0.3, style.d + 0.15, dash = doubleArrayOf(0.006, 0.01))),
        circlePath(cx, cy - r * 0.4, 0.03, LStyle(0.0012, 0.45, style.d + 0.3)),
    ),
    emptyList(),
)

internal fun glassCup(cx: Double, top: Double, w: Double, h: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(ellipsePath(cx, top, w / 2, w * 0.12), style.under(width = 0.0016, alpha = 0.5)),
        path(listOf(pt(cx - w / 2, top), pt(cx - w * 0.4, top + h), pt(cx + w * 0.4, top + h), pt(cx + w / 2, top)), LStyle(0.0016, 0.5, style.d + 0.1)),
        path(ellipsePath(cx, top + h, w * 0.4, w * 0.09, 0.0, 0.0, PI), LStyle(0.001, 0.35, style.d + 0.2)),
    ),
    listOf(node(pt(cx - w * 0.3, top + h * 0.3), 0.016, style.d + 0.35)),
)

internal fun ripples(cx: Double, cy: Double, r: Double, count: Int, style: LStyle = S0) = ArtSpec(
    List(count) { i ->
        path(ellipsePath(cx, cy, r * (i + 1) / count, r * 0.3 * (i + 1) / count), style.under(width = 0.0012, alpha = 0.5 - i * 0.07).copy(delay = style.d + i * 0.08))
    },
    listOf(node(pt(cx, cy), 0.02, style.d + 0.3)),
)

internal fun waterline(aspect: Double, y: Double, amplitude: Double, waves: Double, style: LStyle = S0) = ArtSpec(
    listOf(path(List(121) { i -> pt(i / 120.0 * aspect, y + sin(i / 120.0 * waves * TAU) * amplitude) }, style.under(width = 0.0014, alpha = 0.45).copy(span = 0.6))),
    emptyList(),
)

internal fun magnifier(cx: Double, cy: Double, r: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        circlePath(cx, cy, r, style.under(width = 0.0022, alpha = 0.6)),
        circlePath(cx, cy, r * 0.9, LStyle(0.0009, 0.3, style.d + 0.1)),
        segment(pt(cx + r * 0.7, cy + r * 0.7), pt(cx + r * 1.6, cy + r * 1.6), LStyle(0.004, 0.5, style.d + 0.2)),
    ),
    emptyList(),
)

internal fun crystal(cx: Double, cy: Double, r: Double, style: LStyle = S0): ArtSpec {
    val outer = List(7) { i -> pt(cx + cos(i * TAU / 6) * r, cy + sin(i * TAU / 6) * r * 1.3) }
    return ArtSpec(
        listOf(path(outer, style.under(width = 0.002, alpha = 0.55))) +
            (0..2).map { i -> segment(outer[i], outer[i + 3], LStyle(0.0009, 0.3, style.d + 0.15 + i * 0.05)) },
        outer.take(6).filterIndexed { i, _ -> i % 2 == 0 }.mapIndexed { i, at -> node(at, 0.016, style.d + 0.4, i.toDouble()) },
    )
}

internal fun lens(cx: Double, cy: Double, h: Double, convex: Boolean, aspect: Double, style: LStyle = S0): ArtSpec {
    val bulge = h * 0.18
    val top = pt(cx, cy - h / 2)
    val bottom = pt(cx, cy + h / 2)
    fun side(sign: Double): List<LPt> {
        val off = sign * (if (convex) bulge else -bulge * 0.2) + (if (convex) 0.0 else sign * bulge * 0.6)
        return cubicPoints(top, pt(cx + off, cy - h / 4), pt(cx + off, cy + h / 4), bottom, 32)
    }
    val outline = if (convex) side(1.0) + side(-1.0).reversed() else
        listOf(pt(cx - bulge * 0.7, cy - h / 2), pt(cx + bulge * 0.7, cy - h / 2)) +
            cubicPoints(pt(cx + bulge * 0.7, cy - h / 2), pt(cx + bulge * 0.1, cy - h / 4), pt(cx + bulge * 0.1, cy + h / 4), pt(cx + bulge * 0.7, cy + h / 2), 24) +
            listOf(pt(cx - bulge * 0.7, cy + h / 2)) +
            cubicPoints(pt(cx - bulge * 0.7, cy + h / 2), pt(cx - bulge * 0.1, cy + h / 4), pt(cx - bulge * 0.1, cy - h / 4), pt(cx - bulge * 0.7, cy - h / 2), 24)
    return ArtSpec(
        listOf(
            path(outline, style.under(width = 0.002, alpha = 0.6)),
            segment(pt(aspect * 0.05, cy), pt(aspect * 0.95, cy), LStyle(0.0009, 0.3, style.d + 0.1, 0.5, doubleArrayOf(0.008, 0.008))),
        ),
        emptyList(),
    )
}

internal fun rayPath(points: List<LPt>, style: LStyle = S0) = ArtSpec(
    listOf(path(points, LStyle(0.0014, 0.6, null, 0.5).let { LStyle(style.width ?: it.width, style.alpha ?: it.alpha, style.delay, style.span ?: it.span, style.dash) })),
    listOf(node(points.last(), 0.016, style.d + (style.span ?: 0.5), points.size.toDouble())),
)

internal fun focusMark(x: Double, y: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        segment(pt(x - 0.012, y), pt(x + 0.012, y), style.under(width = 0.0012, alpha = 0.55)),
        segment(pt(x, y - 0.012), pt(x, y + 0.012), style.under(width = 0.0012, alpha = 0.55)),
    ),
    listOf(node(pt(x, y), 0.024, style.d + 0.3)),
)

internal fun mirror(cx: Double, cy: Double, length: Double, angle: Double, style: LStyle = S0): ArtSpec {
    val dx = cos(angle) * length / 2
    val dy = sin(angle) * length / 2
    val nx = -sin(angle)
    val ny = cos(angle)
    val hatches = List(10) { i ->
        val t = -0.45 + i / 9.0 * 0.9
        val bx = cx + dx * 2 * t
        val by = cy + dy * 2 * t
        segment(pt(bx, by), pt(bx + nx * 0.015 - dx * 0.04, by + ny * 0.015 - dy * 0.04), LStyle(0.0008, 0.3, style.d + 0.2 + i * 0.01, 0.1))
    }
    val na = atan2(-ny, -nx)
    return ArtSpec(
        listOf(segment(pt(cx - dx, cy - dy), pt(cx + dx, cy + dy), style.under(width = 0.003, alpha = 0.6))) + hatches + listOf(
            segment(pt(cx, cy), pt(cx - nx * length * 0.5, cy - ny * length * 0.5), LStyle(0.0009, 0.35, style.d + 0.25, dash = doubleArrayOf(0.006, 0.006))),
            path(arcPoints(cx, cy, length * 0.12, na - 0.5, na + 0.5, 20), LStyle(0.0009, 0.4, style.d + 0.35)),
        ),
        emptyList(),
    )
}

internal fun interfaceLine(aspect: Double, y: Double, style: LStyle = S0) = ArtSpec(
    listOf(segment(pt(aspect * 0.06, y), pt(aspect * 0.94, y), style.under(width = 0.002, alpha = 0.55).copy(span = 0.5))) +
        List(24) { i ->
            val x = aspect * (0.08 + i / 23.0 * 0.84)
            segment(pt(x, y + 0.01), pt(x - 0.02, y + 0.04), LStyle(0.0008, 0.22, style.d + 0.2 + i * 0.01, 0.1))
        },
    emptyList(),
)

internal fun ruler(x0: Double, x1: Double, y: Double, ticks: Int, style: LStyle = S0) = ArtSpec(
    listOf(segment(pt(x0, y), pt(x1, y), style.under(width = 0.0016, alpha = 0.5).copy(span = 0.5))) +
        List(ticks + 1) { i ->
            val x = x0 + (x1 - x0) * i / ticks
            val long = i % 5 == 0
            segment(pt(x, y), pt(x, y + (if (long) 0.02 else 0.01)), LStyle(0.0008, 0.4, style.d + 0.2 + i * 0.005, 0.08))
        },
    emptyList(),
)

internal fun fiber(p0: LPt, p1: LPt, p2: LPt, p3: LPt, thickness: Double, style: LStyle = S0): ArtSpec {
    val center = cubicPoints(p0, p1, p2, p3, 60)
    fun offset(sign: Double) = center.mapIndexed { i, p ->
        val a = center[max(0, i - 1)]
        val b = center[min(center.size - 1, i + 1)]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy).takeIf { it != 0.0 } ?: 1.0
        pt(p.x - dy / len * thickness * sign, p.y + dx / len * thickness * sign)
    }
    return ArtSpec(
        listOf(
            path(offset(1.0), style.under(width = 0.0014, alpha = 0.5).copy(span = 0.6)),
            path(offset(-1.0), style.under(width = 0.0014, alpha = 0.5).copy(delay = style.d + 0.05, span = 0.6)),
        ),
        listOf(node(center.last(), 0.024, style.d + 0.6)),
    )
}

internal fun pinholeBox(cx: Double, cy: Double, w: Double, h: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(listOf(pt(cx - w / 2, cy - h / 2), pt(cx + w / 2, cy - h / 2), pt(cx + w / 2, cy + h / 2), pt(cx - w / 2, cy + h / 2), pt(cx - w / 2, cy - h / 2)), style.under(width = 0.0018, alpha = 0.5)),
        segment(pt(cx - w / 2 - 0.25, cy - h * 0.35), pt(cx - w / 2 - 0.25, cy + h * 0.35), LStyle(0.0016, 0.45, style.d + 0.1)),
        segment(pt(cx + w / 2 - 0.02, cy + h * 0.28), pt(cx + w / 2 - 0.02, cy - h * 0.28), LStyle(0.0014, 0.4, style.d + 0.3, dash = doubleArrayOf(0.005, 0.005))),
        segment(pt(cx - w / 2 - 0.25, cy - h * 0.35), pt(cx + w / 2 - 0.02, cy + h * 0.28), LStyle(0.0008, 0.3, style.d + 0.2)),
        segment(pt(cx - w / 2 - 0.25, cy + h * 0.35), pt(cx + w / 2 - 0.02, cy - h * 0.28), LStyle(0.0008, 0.3, style.d + 0.2)),
    ),
    listOf(node(pt(cx - w / 2, cy), 0.02, style.d + 0.3)),
)

internal fun ringsArt(cx: Double, cy: Double, r: Double, count: Int, style: LStyle = S0) =
    concentric(cx, cy, List(count) { i -> r * sqrt((i + 1).toDouble() / count) }, style)

internal fun grating(cx: Double, y: Double, width: Double, slits: Int, style: LStyle = S0) = ArtSpec(
    listOf(segment(pt(cx - width / 2, y), pt(cx + width / 2, y), style.under(width = 0.0022, alpha = 0.55))) +
        List(slits) { i ->
            val x = cx - width * 0.3 + width * 0.6 * i / max(1, slits - 1)
            segment(pt(x, y - 0.01), pt(x, y + 0.01), LStyle(0.0008, 0.4, style.d + 0.15 + i * 0.01, 0.1))
        },
    emptyList(),
)

internal fun twoSources(cx: Double, cy: Double, separation: Double, r: Double, style: LStyle = S0) = mergeArt(
    concentric(cx - separation / 2, cy, listOf(r * 0.25, r * 0.5, r * 0.75, r), style.under(alpha = 0.3)),
    concentric(cx + separation / 2, cy, listOf(r * 0.25, r * 0.5, r * 0.75, r), style.under(alpha = 0.3).copy(delay = style.d + 0.1)),
    ArtSpec(emptyList(), listOf(node(pt(cx - separation / 2, cy), 0.024, 0.3), node(pt(cx + separation / 2, cy), 0.024, 0.35, 1.0))),
)

internal fun moire(cx: Double, cy: Double, size: Double, count: Int, rotation: Double, style: LStyle = S0): ArtSpec {
    fun set(angle: Double, delay: Double) = List(count) { i ->
        val t = -0.5 + i.toDouble() / (count - 1)
        val ox = cos(angle + PI / 2) * t * size
        val oy = sin(angle + PI / 2) * t * size
        segment(
            pt(cx + ox - cos(angle) * size / 2, cy + oy - sin(angle) * size / 2),
            pt(cx + ox + cos(angle) * size / 2, cy + oy + sin(angle) * size / 2),
            style.under(width = 0.0008, alpha = 0.3).copy(delay = delay + i * 0.008, span = 0.15),
        )
    }
    return ArtSpec(set(0.0, style.d) + set(rotation, style.d + 0.2), emptyList())
}

internal fun standingWave(x0: Double, x1: Double, y: Double, amplitude: Double, loops: Int, style: LStyle = S0) = ArtSpec(
    doubleArrayOf(-1.0, -0.5, 0.5, 1.0).mapIndexed { j, k ->
        path(
            List(121) { i ->
                val t = i / 120.0
                pt(x0 + (x1 - x0) * t, y + sin(t * loops * PI) * amplitude * k)
            },
            style.under(width = 0.0012, alpha = 0.35 + abs(k) * 0.2).copy(delay = style.d + j * 0.06, span = 0.5),
        )
    },
    List(loops + 1) { i -> node(pt(x0 + (x1 - x0) * i / loops, y), 0.014, style.d + 0.5, i.toDouble()) },
)

internal fun polarizers(cx: Double, cy: Double, r: Double, gap: Double, rotation: Double, style: LStyle = S0): ArtSpec {
    fun disc(x: Double, angle: Double, delay: Double): List<LinePath> =
        listOf(circlePath(x, cy, r, style.under(width = 0.0016, alpha = 0.5).copy(delay = delay))) +
            List(7) { i ->
                val t = -0.75 + i / 6.0 * 1.5
                val half = sqrt(max(0.0, 1 - t * t)) * r
                val ox = -sin(angle) * t * r
                val oy = cos(angle) * t * r
                segment(pt(x + ox - cos(angle) * half, cy + oy - sin(angle) * half), pt(x + ox + cos(angle) * half, cy + oy + sin(angle) * half), LStyle(0.0008, 0.3, delay + 0.15 + i * 0.02, 0.15))
            }
    return ArtSpec(disc(cx - gap / 2, 0.0, style.d) + disc(cx + gap / 2, rotation, style.d + 0.2), emptyList())
}

internal fun bigLeaf(cx: Double, cy: Double, length: Double, angle: Double, style: LStyle = S0): ArtSpec {
    val dx = cos(angle)
    val dy = sin(angle)
    val nx = -dy
    val ny = dx
    fun at(along: Double, across: Double) = pt(cx + dx * length * (along - 0.5) + nx * across, cy + dy * length * (along - 0.5) + ny * across)
    val bulge = length * 0.3
    val paths = mutableListOf(
        path(cubicPoints(at(0.0, 0.0), at(0.3, bulge), at(0.75, bulge * 0.8), at(1.0, 0.0), 48), style.under(width = 0.002, alpha = 0.6).copy(span = 0.4)),
        path(cubicPoints(at(0.0, 0.0), at(0.3, -bulge), at(0.75, -bulge * 0.8), at(1.0, 0.0), 48), style.under(width = 0.002, alpha = 0.6).copy(delay = style.d + 0.05, span = 0.4)),
        path(listOf(at(-0.12, 0.0), at(1.0, 0.0)), LStyle(0.0014, 0.5, style.d + 0.15, 0.4)),
    )
    for (v in 1..6) {
        val f = v / 7.5
        for (s in doubleArrayOf(1.0, -1.0)) {
            paths += path(
                cubicPoints(at(f, 0.0), at(f + 0.05, s * bulge * 0.3), at(f + 0.1, s * bulge * 0.55), at(f + 0.15, s * bulge * (0.8 - f * 0.35)), 16),
                LStyle(0.0009, 0.4, style.d + 0.25 + v * 0.05, 0.18),
            )
        }
    }
    return ArtSpec(paths, listOf(node(at(1.0, 0.0), 0.026, style.d + 0.6)))
}

internal fun canopy(aspect: Double, random: () -> Double, style: LStyle = S0): ArtSpec {
    val paths = mutableListOf<LinePath>()
    fun grow(x: Double, y: Double, angle: Double, length: Double, depth: Int, delay: Double) {
        val x1 = x + cos(angle) * length
        val y1 = y + sin(angle) * length
        paths += segment(pt(x, y), pt(x1, y1), LStyle(0.0008 + depth * 0.0005, 0.3 + depth * 0.08, delay, 0.2))
        if (depth <= 0) return
        grow(x1, y1, angle - 0.35 - random() * 0.3, length * 0.72, depth - 1, delay + 0.08)
        grow(x1, y1, angle + 0.35 + random() * 0.3, length * 0.72, depth - 1, delay + 0.08)
    }
    doubleArrayOf(0.08, 0.35, 0.65, 0.92).forEachIndexed { i, fx -> grow(fx * aspect, -0.02, PI / 2 + (random() - 0.5) * 0.6, 0.14, 4, style.d + i * 0.05) }
    return ArtSpec(paths, emptyList())
}

internal fun fernCurl(cx: Double, cy: Double, r: Double, style: LStyle = S0): ArtSpec {
    val spiral = List(140) { i ->
        val t = i / 139.0
        val a = t * TAU * 2.2
        val rr = r * exp(-t * 2.4)
        pt(cx + cos(a) * rr, cy + sin(a) * rr)
    }
    val stem = listOf(pt(cx + r, cy), pt(cx + r, cy + r * 2.2))
    val leaflets = List(9) { i ->
        val p = spiral[floor(i / 9.0 * 90).toInt()]
        circlePath(p.x, p.y, 0.008 + (1 - i / 9.0) * 0.01, LStyle(0.0008, 0.35, style.d + 0.4 + i * 0.03, 0.1))
    }
    return ArtSpec(
        listOf(path(stem, style.under(width = 0.0016, alpha = 0.5)), path(spiral, style.under(width = 0.0016, alpha = 0.55).copy(delay = style.d + 0.1, span = 0.5))) + leaflets,
        emptyList(),
    )
}

internal fun seedRoots(cx: Double, cy: Double, random: () -> Double, style: LStyle = S0) = ArtSpec(
    listOf(path(ellipsePath(cx, cy, 0.025, 0.035, 0.3), style.under(width = 0.002, alpha = 0.6))) +
        List(6) { i ->
            val spread = (i - 2.5) * 0.05
            val ex = cx + spread * 1.4 + (random() - 0.5) * 0.04
            val ey = cy + 0.2 + random() * 0.06
            path(cubicPoints(pt(cx, cy + 0.03), pt(cx + spread * 0.4, cy + 0.08), pt(cx + spread, cy + 0.12), pt(ex, ey), 24), LStyle(0.0009, 0.4, style.d + 0.2 + i * 0.05, 0.35))
        },
    listOf(node(pt(cx, cy - 0.04), 0.03, style.d + 0.2)),
)

internal fun bloomArt(cx: Double, cy: Double, r: Double, petals: Int, style: LStyle = S0) = ArtSpec(
    List(petals) { i ->
        val a = i.toDouble() / petals * TAU
        val dx = cos(a)
        val dy = sin(a)
        val nx = -dy
        val ny = dx
        val tip = pt(cx + dx * r, cy + dy * r)
        val w = r * 0.35
        path(
            cubicPoints(pt(cx, cy), pt(cx + dx * r * 0.4 + nx * w, cy + dy * r * 0.4 + ny * w), pt(cx + dx * r * 0.9 + nx * w * 0.6, cy + dy * r * 0.9 + ny * w * 0.6), tip, 20) +
                cubicPoints(tip, pt(cx + dx * r * 0.9 - nx * w * 0.6, cy + dy * r * 0.9 - ny * w * 0.6), pt(cx + dx * r * 0.4 - nx * w, cy + dy * r * 0.4 - ny * w), pt(cx, cy), 20),
            style.under(width = 0.0016, alpha = 0.5).copy(delay = style.d + i * 0.05, span = 0.3),
        )
    } + circlePath(cx, cy, r * 0.12, LStyle(0.0012, 0.5, style.d + 0.4)),
    listOf(node(pt(cx, cy), 0.03, style.d + 0.5)),
)

internal fun vine(x: Double, bottom: Double, top: Double, amplitude: Double, turns: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(List(161) { i ->
            val t = i / 160.0
            pt(x + sin(t * turns * TAU) * amplitude * (1 - t * 0.4), bottom + (top - bottom) * t)
        }, style.under(width = 0.0016, alpha = 0.55).copy(span = 0.7)),
        segment(pt(x, bottom), pt(x, top), LStyle(0.0008, 0.25, style.d + 0.1, 0.5, doubleArrayOf(0.005, 0.008))),
    ),
    listOf(node(pt(x, top), 0.024, style.d + 0.7)),
)

internal fun cells(cx: Double, cy: Double, r: Double, random: () -> Double, count: Int, style: LStyle = S0) = ArtSpec(
    listOf(circlePath(cx, cy, r, style.under(width = 0.0022, alpha = 0.5))) +
        List(count) { i ->
            val a = random() * TAU
            val d = sqrt(random()) * r * 0.8
            val rx = 0.012 + random() * 0.012
            val ry = 0.008 + random() * 0.008
            val rot = random() * PI
            path(ellipsePath(cx + cos(a) * d, cy + sin(a) * d, rx, ry, rot), LStyle(0.0009, 0.4, style.d + 0.15 + i * 0.02, 0.15))
        },
    emptyList(),
)

internal fun molecule(cx: Double, cy: Double, r: Double, style: LStyle = S0): ArtSpec {
    val hex = List(7) { i -> pt(cx + cos(i * TAU / 6 + PI / 6) * r, cy + sin(i * TAU / 6 + PI / 6) * r) }
    return ArtSpec(
        listOf(
            path(hex, style.under(width = 0.0018, alpha = 0.55)),
            circlePath(cx, cy, r * 0.55, LStyle(0.001, 0.35, style.d + 0.2)),
        ) + intArrayOf(0, 2, 4).mapIndexed { i, k ->
            val p = hex[k]
            segment(p, pt(p.x + (p.x - cx) * 0.8, p.y + (p.y - cy) * 0.8), LStyle(0.0012, 0.45, style.d + 0.3 + i * 0.05))
        },
        intArrayOf(0, 2, 4).mapIndexed { i, k ->
            val p = hex[k]
            node(pt(p.x + (p.x - cx) * 0.8, p.y + (p.y - cy) * 0.8), 0.02, style.d + 0.45, i.toDouble())
        },
    )
}

internal fun orbits(cx: Double, cy: Double, radii: List<Double>, tilt: Double, flatten: Double, random: () -> Double, style: LStyle = S0) = ArtSpec(
    radii.mapIndexed { i, r -> path(ellipsePath(cx, cy, r, r * flatten, tilt), style.under(width = 0.0012, alpha = 0.45).copy(delay = style.d + i * 0.07, span = 0.5)) },
    listOf(node(pt(cx, cy), 0.04, style.d + 0.2)) + radii.mapIndexed { i, r ->
        val a = random() * TAU
        val p = ellipsePath(cx, cy, r, r * flatten, tilt, a, a, 1)[0]
        node(p, 0.018 + random() * 0.012, style.d + 0.5 + i * 0.05, i.toDouble())
    },
)

internal fun starTrails(cx: Double, cy: Double, random: () -> Double, count: Int, maxR: Double, style: LStyle = S0) = ArtSpec(
    List(count) { i ->
        val r = maxR * (0.1 + random() * 0.9)
        val a = random() * TAU
        val span = 0.4 + random() * 0.8
        val pts = arcPoints(cx, cy, r, a, a + span, 24)
        path(pts, style.under(width = 0.0008 + random() * 0.0008, alpha = 0.25 + random() * 0.3).copy(delay = style.d + i.toDouble() / count * 0.4, span = 0.3))
    },
    listOf(node(pt(cx, cy), 0.03, style.d + 0.1)),
)

internal fun sextant(cx: Double, cy: Double, r: Double, style: LStyle = S0) = mergeArt(
    ArtSpec(
        listOf(
            path(arcPoints(cx, cy, r, PI * 0.33, PI * 0.67, 48), style.under(width = 0.002, alpha = 0.6)),
            segment(pt(cx, cy), pt(cx + cos(PI * 0.33) * r, cy + sin(PI * 0.33) * r), LStyle(0.0014, 0.5, style.d + 0.1)),
            segment(pt(cx, cy), pt(cx + cos(PI * 0.67) * r, cy + sin(PI * 0.67) * r), LStyle(0.0014, 0.5, style.d + 0.12)),
            segment(pt(cx, cy), pt(cx + cos(PI * 0.45) * r * 1.1, cy + sin(PI * 0.45) * r * 1.1), LStyle(0.001, 0.45, style.d + 0.3, dash = doubleArrayOf(0.006, 0.006))),
            segment(pt(cx - r * 0.9, cy - r * 0.2), pt(cx + r * 0.2, cy - r * 0.05), LStyle(0.0009, 0.35, style.d + 0.35, dash = doubleArrayOf(0.004, 0.006))),
        ),
        listOf(node(pt(cx, cy), 0.022, style.d + 0.3)),
    ),
    rays(cx, cy, r * 0.94, r, 30, PI * 0.33, PI * 0.67, LStyle(alpha = 0.4, delay = style.d + 0.2)),
)

internal fun constellation(aspect: Double, random: () -> Double, count: Int, region: DoubleArray, style: LStyle = S0): ArtSpec {
    val (x0, y0, x1, y1) = region.toList()
    val stars = List(count) {
        val x = (x0 + random() * (x1 - x0)) * aspect
        val y = y0 + random() * (y1 - y0)
        pt(x, y)
    }.sortedBy { it.x }
    return ArtSpec(
        stars.drop(1).mapIndexed { i, star -> segment(stars[i], star, style.under(width = 0.001, alpha = 0.4).copy(delay = style.d + 0.2 + i * 0.06, span = 0.2)) },
        stars.mapIndexed { i, at -> node(at, 0.018 + random() * 0.016, style.d + i * 0.05, i.toDouble()) },
    )
}

internal fun corona(cx: Double, cy: Double, r: Double, random: () -> Double, style: LStyle = S0) = ArtSpec(
    listOf(circlePath(cx, cy, r, style.under(width = 0.0024, alpha = 0.65))) +
        List(40) { i ->
            val a = i / 40.0 * TAU + random() * 0.05
            val len = r * (0.25 + random() * 0.9)
            segment(pt(cx + cos(a) * r * 1.05, cy + sin(a) * r * 1.05), pt(cx + cos(a) * (r + len), cy + sin(a) * (r + len)), LStyle(0.0008, 0.25 + random() * 0.3, style.d + 0.2 + i / 40.0 * 0.3, 0.15))
        },
    listOf(node(pt(cx + r * 0.7, cy - r * 0.7), 0.03, style.d + 0.5)),
)

internal fun crescent(cx: Double, cy: Double, r: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(arcPoints(cx, cy, r, PI * 0.35, PI * 1.65, 60), style.under(width = 0.002, alpha = 0.6)),
        path(arcPoints(cx + r * 0.45, cy, r * 0.85, PI * 0.58, PI * 1.42, 60), LStyle(0.0012, 0.4, style.d + 0.15)),
    ),
    emptyList(),
)

internal fun armillary(cx: Double, cy: Double, r: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        circlePath(cx, cy, r, style.under(width = 0.002, alpha = 0.55)),
        path(ellipsePath(cx, cy, r, r * 0.3, 0.0), LStyle(0.0014, 0.45, style.d + 0.1)),
        path(ellipsePath(cx, cy, r, r * 0.3, 0.41), LStyle(0.0014, 0.45, style.d + 0.15)),
        path(ellipsePath(cx, cy, r * 0.3, r, 0.0), LStyle(0.0012, 0.4, style.d + 0.2)),
        segment(pt(cx - sin(0.41) * r * 1.25, cy - cos(0.41) * r * 1.25), pt(cx + sin(0.41) * r * 1.25, cy + cos(0.41) * r * 1.25), LStyle(0.0012, 0.45, style.d + 0.3)),
    ),
    listOf(node(pt(cx, cy), 0.03, style.d + 0.3)),
)

internal fun meteors(aspect: Double, random: () -> Double, count: Int, style: LStyle = S0): ArtSpec {
    val paths = mutableListOf<LinePath>()
    val nodes = mutableListOf<LineNode>()
    for (i in 0 until count) {
        val x = (0.2 + random() * 0.8) * aspect
        val y = random() * 0.5
        val len = 0.12 + random() * 0.25
        val head = pt(x - len * 0.8, y + len * 0.6)
        paths += segment(pt(x, y), head, style.under(width = 0.0012 + random() * 0.001, alpha = 0.45).copy(delay = style.d + i * 0.08, span = 0.2))
        nodes += node(head, 0.02, style.d + i * 0.08 + 0.2, i.toDouble())
    }
    return ArtSpec(paths, nodes)
}

internal fun lampHead(x: Double, y: Double, angle: Double, size: Double, style: LStyle = S0): ArtSpec {
    val dx = cos(angle)
    val dy = sin(angle)
    val nx = -dy
    val ny = dx
    val bx = x - dx * size
    val by = y - dy * size
    val corners = listOf(
        pt(bx + nx * size * 0.35, by + ny * size * 0.35),
        pt(x + nx * size * 0.6, y + ny * size * 0.6),
        pt(x - nx * size * 0.6, y - ny * size * 0.6),
        pt(bx - nx * size * 0.35, by - ny * size * 0.35),
    )
    return ArtSpec(listOf(path(corners + corners[0], style.under(width = 0.0018, alpha = 0.55, span = 0.3))), emptyList())
}

internal fun curtains(aspect: Double, gap: Double, style: LStyle = S0) = ArtSpec(
    intArrayOf(-1, 1).flatMap { side ->
        List(6) { i ->
            val base = aspect / 2 + side * (gap / 2 + i * 0.05)
            path(
                List(41) { k ->
                    val t = k / 40.0
                    pt(base + sin(t * 5 + i) * 0.008 * side, -0.02 + t * 1.04)
                },
                style.under(width = 0.001 + (5 - i) * 0.0002, alpha = 0.2 + (5 - i) * 0.05).copy(delay = style.d + i * 0.05, span = 0.5),
            )
        }
    },
    emptyList(),
)

internal fun projector(x: Double, y: Double, size: Double, style: LStyle = S0) = ArtSpec(
    listOf(
        path(listOf(pt(x - size, y - size * 0.3), pt(x, y - size * 0.3), pt(x, y + size * 0.3), pt(x - size, y + size * 0.3), pt(x - size, y - size * 0.3)), style.under(width = 0.0018, alpha = 0.55)),
        circlePath(x - size * 0.75, y - size * 0.65, size * 0.33, LStyle(0.0014, 0.5, style.d + 0.1)),
        circlePath(x - size * 0.25, y - size * 0.65, size * 0.33, LStyle(0.0014, 0.5, style.d + 0.15)),
        path(listOf(pt(x, y - size * 0.12), pt(x + size * 0.18, y - size * 0.18), pt(x + size * 0.18, y + size * 0.18), pt(x, y + size * 0.12)), LStyle(0.0014, 0.5, style.d + 0.2)),
    ),
    listOf(node(pt(x + size * 0.18, y), 0.024, style.d + 0.3)),
)

internal fun horizon(aspect: Double, y: Double, style: LStyle = S0) = ArtSpec(
    listOf(segment(pt(0.0, y), pt(aspect, y), style.under(width = 0.0014, alpha = 0.4).copy(span = 0.6))) +
        List(16) { i -> segment(pt(aspect * (i + 0.5) / 16, y), pt(aspect * (i + 0.5) / 16, y + 0.012), LStyle(0.0008, 0.3, style.d + 0.3 + i * 0.01, 0.08)) },
    emptyList(),
)
