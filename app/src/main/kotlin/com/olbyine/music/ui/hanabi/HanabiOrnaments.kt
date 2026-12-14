// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火的 MG 装饰件（21 种）：落点（静态 / 跟字）、取色、数量、入退场进度的公共底座 + 每种件的形状与动态。
// 移植自 hanabi/mg/ornaments.ts、ornamentKit.ts、ornamentShapes.ts、ornamentParticles.ts、ornamentLines.ts。
package com.olbyine.music.ui.hanabi

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class Tex { dot, glow, star4, streak, ring, square, triangle, petal }

/** 画笔：贴图精灵 + 原生 Canvas。 */
internal interface Pen {
    val canvas: Canvas
    val paint: Paint
    fun sprite(tex: Tex, x: Double, y: Double, w: Double, h: Double, rotation: Double, alpha: Double, color: Int, additive: Boolean = false)
    fun fill(color: Int, alpha: Double): Paint
    fun stroke(color: Int, alpha: Double, width: Double, cap: Paint.Cap = Paint.Cap.BUTT, join: Paint.Join = Paint.Join.MITER): Paint
}

internal fun beatSteps(beats: Double, snap: Double = 0.35): Double {
    val whole = floor(beats)
    return whole + easeOutBack(fract(beats) / snap, 2.2)
}

private class Site(val x: Double, val y: Double, val w: Double, val h: Double, val angle: Double, val glyph: Int = -1, val start: Double, val hollow: Boolean = false)

private class GlyphInfo(val index: Int, val char: String, val x: Double, val y: Double, val size: Double, val sungAt: Double, val sungEnd: Double)

private class SitePos(var x: Double = 0.0, var y: Double = 0.0, var alpha: Double = 1.0, var size: Double = 0.0)

private class Kit(
    val spec: OrnamentSpec,
    val width: Double,
    val height: Double,
    seed: String,
    val palette: HanabiPalette,
    bounds: Bounds,
    val anchorsAt: (Double) -> List<GlyphAnchor>,
    val enterAt: Double,
    val exitAt: Double,
    val exitDuration: Double,
    amount: Double,
) {
    val rng = Rng("$seed:ornament:${spec.kind}:${spec.placement}")
    val start = enterAt + spec.delay
    val end = exitAt + max(0.0, exitDuration)
    val cx = bounds.x + bounds.width / 2
    val cy = bounds.y + bounds.height / 2
    val hw = max(1.0, bounds.width / 2)
    val hh = max(1.0, bounds.height / 2)
    val glyphs: List<GlyphInfo>
    val base: Double
    val size: Double
    val vertical: Boolean
    private val sung: List<Double>
    private val factor = max(0.0, amount) * (0.35 + 0.9 * clamp01(spec.density))

    init {
        val initial = anchorsAt(enterAt)
        val landed = initial.fold(enterAt) { m, a -> max(m, a.landedAt) }
        val settle = min(exitAt - 1e-3, landed + 0.05)
        val settled = if (settle > enterAt) anchorsAt(settle) else initial
        glyphs = settled.mapIndexedNotNull { i, a -> if (a.blank) null else GlyphInfo(i, a.char, a.x, a.y, a.size, a.sungAt, a.sungEnd) }
        val sizes = glyphs.map { it.size }.sorted()
        base = if (sizes.isNotEmpty()) sizes[sizes.size / 2] else maxOf(12.0, min(hw, hh) * 0.8, min(width, height) * 0.06)
        size = base * max(0.1, spec.scale)
        vertical = if (glyphs.size > 1) {
            val xs = glyphs.map { it.x }; val ys = glyphs.map { it.y }
            ys.max() - ys.min() > (xs.max() - xs.min()) * 1.3
        } else false
        sung = glyphs.map { it.sungAt }.sorted()
    }

    fun count(baseCount: Double, min: Int = 1) = if (factor <= 0) 0 else max(min, (baseCount * factor).roundToInt())

    fun color(i: Int): Int {
        fun pick(list: List<Int>, fallback: Int) = if (list.isNotEmpty()) list[((i % list.size) + list.size) % list.size] else fallback
        return when (spec.color) {
            "spark" -> pick(palette.sparks, palette.accent)
            "block" -> pick(palette.blocks, palette.accent)
            "paper" -> palette.paper
            "glow" -> palette.glow
            else -> palette.accent
        }
    }

    private val pad = base * 0.35

    fun sites(scatterMode: Boolean, maxGlyphSites: Int): List<Site> = when (spec.placement) {
        "behind" -> listOf(Site(cx, cy, hw, hh, -PI / 2, start = start))
        "around" -> listOf(Site(cx, cy, hw + pad, hh + pad, -PI / 2, start = start, hollow = scatterMode))
        "corners" -> listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).mapIndexed { k, (sx, sy) ->
            Site(cx + sx * (hw + pad * 0.6), cy + sy * (hh + pad * 0.6), base * 0.6, base * 0.6, atan2(sy.toDouble(), sx.toDouble()), start = start + k * 0.07)
        }
        "line-start" -> listOf(if (vertical) Site(cx, cy - hh - pad, base * 0.7, base * 0.7, -PI / 2, start = start) else Site(cx - hw - pad, cy, base * 0.7, base * 0.7, PI, start = start))
        "line-end" -> listOf(if (vertical) Site(cx, cy + hh + pad, base * 0.7, base * 0.7, PI / 2, start = start) else Site(cx + hw + pad, cy, base * 0.7, base * 0.7, 0.0, start = start))
        "screen" -> listOf(Site(0.0, 0.0, width * 0.55, height * 0.55, -PI / 2, start = start))
        else -> if (glyphs.isEmpty()) listOf(Site(cx, cy, hw, hh, -PI / 2, start = start)) else {
            val limit = max(1, min(glyphs.size, maxGlyphSites))
            (0 until limit).map { i ->
                val g = glyphs[floor((i + 0.5) * glyphs.size / limit).toInt()]
                Site(g.x, g.y, g.size * 0.55, g.size * 0.55, -PI / 2, g.index, max(start, g.sungAt))
            }
        }
    }

    private var cachedTime = Double.NaN
    private var cached: List<GlyphAnchor> = emptyList()
    fun anchors(time: Double): List<GlyphAnchor> {
        if (time != cachedTime) { cachedTime = time; cached = anchorsAt(time) }
        return cached
    }

    fun pos(site: Site, list: List<GlyphAnchor>, out: SitePos): SitePos {
        val a = if (site.glyph >= 0) list.getOrNull(site.glyph) else null
        if (a != null) { out.x = a.x; out.y = a.y; out.alpha = a.alpha; out.size = a.size }
        else { out.x = site.x; out.y = site.y; out.alpha = 1.0; out.size = max(site.w, site.h) }
        return out
    }

    private val exitSpan = max(0.05, exitDuration)
    fun exit(time: Double, stagger: Double = 0.0) = clamp01((time - exitAt - stagger) / max(0.05, exitSpan - stagger))

    fun scatter(site: Site): DoubleArray {
        if (!site.hollow) return doubleArrayOf((rng() * 2 - 1) * site.w, (rng() * 2 - 1) * site.h)
        val ow = site.w + base * 1.3
        val oh = site.h + base * 1.0
        repeat(12) {
            val x = (rng() * 2 - 1) * ow
            val y = (rng() * 2 - 1) * oh
            if (abs(x) > site.w || abs(y) > site.h) return doubleArrayOf(x, y)
        }
        val a = rng() * TAU
        return doubleArrayOf(cos(a) * ow, sin(a) * oh)
    }

    fun lastSung(time: Double): Double {
        var r = Double.NEGATIVE_INFINITY
        for (at in sung) { if (at > time) break; r = at }
        return r
    }
}

private typealias Draw = (Pen, Double) -> kotlin.Unit

/** 一个装饰件：入场前、退场后整件不画。 */
internal class Ornament(
    spec: OrnamentSpec, width: Double, height: Double, seed: String, palette: HanabiPalette, bounds: Bounds,
    anchorsAt: (Double) -> List<GlyphAnchor>, enterAt: Double, exitAt: Double, exitDuration: Double, amount: Double,
) {
    private val kit = Kit(spec, width, height, seed, palette, bounds, anchorsAt, enterAt, exitAt, exitDuration, amount)
    private val draw: Draw? = if (amount <= 0) null else build(kit)
    private val from = min(kit.start, kit.glyphs.minOfOrNull { it.sungAt } ?: Double.POSITIVE_INFINITY) - 0.05
    val front = spec.layer == "front"

    fun draw(pen: Pen, time: Double) {
        if (draw != null && time >= from && time <= kit.end) draw.invoke(pen, time)
    }
}

private fun build(kit: Kit): Draw = when (kit.spec.kind) {
    "ring" -> ring(kit)
    "spokes" -> spokes(kit)
    "sparkle" -> sparkle(kit)
    "orbit" -> orbit(kit)
    "chevrons" -> chevrons(kit)
    "brackets" -> brackets(kit)
    "cross" -> cross(kit)
    "zigzag" -> zigzag(kit)
    "wave" -> wave(kit)
    "halftone" -> halftone(kit)
    "confetti" -> confetti(kit)
    "shards" -> shards(kit)
    "dash-circle" -> dashCircle(kit)
    "squares" -> squares(kit)
    "streaks" -> streaks(kit)
    "petals" -> petals(kit)
    "stamp" -> stamp(kit)
    "rays" -> rays(kit)
    "underline" -> underline(kit)
    "dots-line" -> dotsLine(kit)
    "glints" -> glints(kit)
    else -> { _, _ -> }
}

private inline fun Pen.at(x: Double, y: Double, rotation: Double, scale: Double, block: Canvas.() -> kotlin.Unit) {
    canvas.save()
    canvas.translate(x.toFloat(), y.toFloat())
    if (rotation != 0.0) canvas.rotate(Math.toDegrees(rotation).toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    canvas.block()
    canvas.restore()
}

private fun siteRadius(placement: String, site: Site, fallback: Double) = when (placement) {
    "behind" -> hypot(site.w, site.h) * 0.8
    "around" -> hypot(site.w, site.h) * 0.95
    "screen" -> min(site.w, site.h) * 0.75
    else -> max(site.w, fallback) * 1.3
}

// ---------------------------------------------------------------------------------------------
// 形状类

private fun ring(kit: Kit): Draw {
    val oneShot = kit.spec.placement == "glyphs"
    val layers = if (oneShot) 1 else min(3, kit.count(2.4, 1))
    val line = max(1.5, kit.size * 0.055)
    class U(val site: Site, val radius: Double, val colors: List<Int>, val pulseColor: Int)
    val units = kit.sites(false, 8).mapIndexed { si, site ->
        U(site, siteRadius(kit.spec.placement, site, kit.size * 0.5) * (if (oneShot) 1.3 else 1.0), List(layers) { kit.color(si + it) }, kit.color(si + 1))
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val e = time - u.site.start
            for (j in 0 until layers) {
                val local = e - j * 0.09
                val x = kit.exit(time, j * 0.05)
                if (local < 0 || x >= 1) continue
                var scale: Double
                var alpha: Double
                if (oneShot) {
                    val k = clamp01(local / 0.8)
                    scale = 0.3 + 1.1 * easeOutExpo(k)
                    alpha = (1 - k).pow(1.5)
                } else {
                    scale = lerp(0.2, 1.0, easeOutBack(local / 0.55, 2.4)) * (1 + 0.025 * sin(TAU * (time * 0.5 + j / 3.0)))
                    alpha = clamp01(local / 0.08)
                    scale *= 1 - easeInBack(x, 2.0)
                    alpha *= 1 - x
                }
                if (alpha <= 0.005 || scale <= 0.001) continue
                val r = u.radius * (1 + 0.14 * j)
                pen.canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), (r * scale).toFloat(), pen.stroke(u.colors[j], alpha * p.alpha, line * (if (j == 0) 1.6 else 0.8) * scale))
            }
            if (!oneShot && e > 0.6) {
                val x = kit.exit(time)
                if (x < 1) {
                    val q = fract((e - 0.6) / 1.8)
                    val s = 1 + 0.55 * easeOutCubic(q)
                    pen.canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), (u.radius * s).toFloat(), pen.stroke(u.pulseColor, 0.55 * (1 - q).pow(2) * (1 - x) * p.alpha, line * 0.6 * s))
                }
            }
        }
    }
}

private fun spokes(kit: Kit): Draw {
    val oneShot = kit.spec.placement == "glyphs"
    val big = kit.spec.placement in setOf("behind", "around", "screen")
    val pad = kit.size * 0.45
    class S(val cos: Double, val sin: Double, val inner: Double, val length: Double, val thick: Double, val delay: Double, val salt: Int, val color: Int)
    val units = kit.sites(false, 6).mapIndexed { si, site ->
        val n = if (oneShot) 8 else kit.count(if (big) 28.0 else 10.0, 6)
        site to (0 until n).map { i ->
            val angle = TAU * i / n + (kit.rng() - 0.5) * (TAU / n) * 0.7
            val c = cos(angle); val s = sin(angle)
            val inner = if (big) 1 / sqrt((c / (site.w + pad)).pow(2) + (s / (site.h + pad)).pow(2)) else site.w * 1.1
            S(c, s, inner, kit.size * (if (oneShot) 0.5 + kit.rng() * 0.5 else 0.7 + kit.rng() * 1.7),
                max(1.2, kit.size * (0.035 + kit.rng() * 0.05)), (i % 6) * 0.015, si * 97 + i, kit.color(si + i))
        }
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val beat = floor(time * 12)
        val x = kit.exit(time)
        for ((site, list) in units) {
            kit.pos(site, anchors, p)
            val e = time - site.start
            for (s in list) {
                val local = e - s.delay
                if (local < 0 || x >= 1) continue
                val grow = easeOutExpo(local / 0.25)
                val jitter = 0.72 + 0.45 * hash01(beat, s.salt.toDouble())
                var length = s.length * grow * jitter * (1 - x)
                var push = kit.size * 2.5 * easeInCubic(x)
                var alpha = (0.55 + 0.45 * hash01(beat + 7, s.salt.toDouble())) * p.alpha
                if (oneShot) {
                    val k = clamp01((local - 0.3) / 0.35)
                    push += kit.size * 0.8 * easeOutCubic(k)
                    length *= 1 - k
                    alpha *= 1 - k
                }
                if (length <= 0.5 || alpha <= 0.01) continue
                val r = s.inner + push + length / 2
                pen.sprite(Tex.streak, p.x + s.cos * r, p.y + s.sin * r, s.thick * (1 - x * 0.5), length, atan2(s.sin, s.cos) + PI / 2, alpha, s.color)
            }
        }
    }
}

private fun orbit(kit: Kit): Draw {
    val big = kit.spec.placement in setOf("behind", "around", "screen")
    val tilt = -0.18
    class Dot(val leader: Boolean, val theta: Double, val omega: Double, val rx: Double, val ry: Double, val size: Double, val delay: Double, val color: Int)
    class PathE(val rx: Double, val ry: Double, val delay: Double, val color: Int)
    class U(val site: Site, val dots: List<Dot>, val paths: List<PathE>)
    val units = kit.sites(false, 4).mapIndexed { si, site ->
        val rx = if (big) site.w + kit.size * 0.5 else site.w * 1.5
        val ry = if (big) site.h + kit.size * 0.6 else site.h * 0.8
        val trains = if (big) max(2, min(6, kit.count(4.0, 2))) else 2
        val cars = if (big) 5 else 3
        val rings = listOf(Triple(0.55, 1.0, trains), Triple(-0.85, 1.2, max(1, trains - 1)))
        val paths = rings.mapIndexed { r, ring -> PathE(rx * ring.second, ry * ring.second, r * 0.12, kit.color(si + r)) }
        val dots = rings.flatMapIndexed { r, ring ->
            (0 until ring.third * cars).map { index ->
                val train = index / cars
                val car = index % cars
                val leader = car == 0
                Dot(leader, TAU * train / ring.third + r * 0.5 - sign(ring.first) * car * 0.11, ring.first, rx * ring.second, ry * ring.second,
                    kit.size * (if (leader) 0.34 else 0.14 * (1 - car.toDouble() / (cars + 1))), train * 0.06 + car * 0.03 + r * 0.12, kit.color(si + r + train))
            }
        }
        U(site, dots, paths)
    }
    val p = SitePos()
    val cosT = cos(tilt); val sinT = sin(tilt)
    val oval = RectF()
    return { pen, time ->
        val anchors = kit.anchors(time)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val e = time - u.site.start
            for (path in u.paths) {
                val local = e - path.delay
                val x = kit.exit(time)
                if (local < 0 || x >= 1) continue
                val s = max(0.001, easeOutBack(local / 0.5, 1.8) * (1 + 1.2 * easeInCubic(x)))
                pen.at(p.x, p.y, tilt, s) {
                    oval.set((-path.rx).toFloat(), (-path.ry).toFloat(), path.rx.toFloat(), path.ry.toFloat())
                    drawOval(oval, pen.stroke(path.color, 0.3 * clamp01(local / 0.1) * (1 - x) * p.alpha, max(1.0, kit.size * 0.02)))
                }
            }
            u.dots.forEachIndexed { i, d ->
                val local = e - d.delay
                val x = kit.exit(time, (i % 8) * 0.02)
                if (local < 0 || x >= 1) return@forEachIndexed
                val reach = spring(local, 1.6, 5.5) * (1 + 1.2 * easeInCubic(x))
                val theta = d.theta + d.omega * time - sign(d.omega) * 2.2 * (1 - easeOutCubic(local / 0.9))
                val ox = cos(theta) * d.rx * reach
                val oy = sin(theta) * d.ry * reach
                val near = 0.5 + 0.5 * sin(theta)
                val s = d.size * (0.65 + 0.35 * near)
                pen.sprite(if (d.leader) Tex.star4 else Tex.dot, p.x + ox * cosT - oy * sinT, p.y + ox * sinT + oy * cosT, s, s, theta,
                    clamp01(local / 0.05) * (0.45 + 0.55 * near) * (1 - x) * p.alpha, d.color)
            }
        }
    }
}

private val CORNERS = listOf(Triple(-1, -1, 0.0), Triple(1, -1, PI / 2), Triple(1, 1, PI), Triple(-1, 1, PI * 1.5))

private fun brackets(kit: Kit): Draw {
    val placement = kit.spec.placement
    val thick = max(2.0, kit.size * 0.08)
    val pad = kit.size * 0.4
    val path = Path()
    fun drawBracket(pen: Pen, x: Double, y: Double, rot: Double, a: Double, b: Double, color: Int, alpha: Double) {
        pen.at(x, y, rot, 1.0) {
            path.reset()
            path.moveTo(a.toFloat(), 0f); path.lineTo(0f, 0f); path.lineTo(0f, b.toFloat())
            drawPath(path, pen.stroke(color, alpha, thick, Paint.Cap.SQUARE))
        }
    }
    if (placement == "glyphs" && kit.glyphs.isNotEmpty()) {
        val arm = kit.size * 0.28
        val order = kit.glyphs.sortedBy { it.sungAt }
        return { pen, time ->
            val x = kit.exit(time)
            var current = -1
            for (i in order.indices) if (order[i].sungAt <= time) current = i
            if (current >= 0 && time >= kit.start && x < 1) {
                val anchors = kit.anchors(time)
                val cur = order[current]
                val prev = order[max(0, current - 1)]
                val a = anchors.getOrNull(cur.index)
                val b = anchors.getOrNull(prev.index)
                val k = if (current == 0) 1.0 else easeOutBack((time - cur.sungAt) / 0.2, 1.8)
                val px = lerp(b?.x ?: prev.x, a?.x ?: cur.x, k)
                val py = lerp(b?.y ?: prev.y, a?.y ?: cur.y, k)
                val half = lerp(b?.size ?: prev.size, a?.size ?: cur.size, k) * 0.62
                val snap = 1 + 0.35 * exp(-(time - cur.sungAt) / 0.08)
                CORNERS.forEachIndexed { ci, (sx, sy, rot) ->
                    drawBracket(pen, px + sx * half * snap * (1 + x), py + sy * half * snap * (1 + x), rot, arm, arm, kit.color(ci), (1 - x) * (a?.alpha ?: 1.0))
                }
            }
        }
    }
    var rw = kit.hw + pad
    var rh = kit.hh + pad * 0.7
    var cx = kit.cx
    var cy = kit.cy
    if (placement == "screen") { rw = kit.width * 0.42; rh = kit.height * 0.38; cx = 0.0; cy = 0.0 }
    var chosen = CORNERS
    var armA = min(rw * 0.35, kit.size * 0.9)
    var armB = armA
    if (placement in setOf("behind", "around", "line-start", "line-end")) {
        chosen = when (placement) { "line-start" -> listOf(CORNERS[0]); "line-end" -> listOf(CORNERS[2]); else -> listOf(CORNERS[0], CORNERS[2]) }
        armA = if (kit.vertical) rw * 1.2 else kit.size * 0.55
        armB = if (kit.vertical) kit.size * 0.55 else rh * 1.2
    }
    return { pen, time ->
        val beat = exp(-(time - kit.lastSung(time)) / 0.12)
        chosen.forEachIndexed { k, (sx, sy, rot) ->
            val local = time - kit.start - k * 0.06
            val x = kit.exit(time, k * 0.04)
            if (local < 0 || x >= 1) return@forEachIndexed
            var off = (1 - easeOutBack(local / 0.45, 2.6)) * kit.size * 1.4
            off += kit.size * 0.06 * sin(TAU * time * 0.7) - kit.size * 0.15 * beat
            off += easeInCubic(x) * kit.size * 2
            val flick = if (local < 0.12) (if (floor(local * 40).toInt() % 2 == 0) 1.0 else 0.25) else 1.0
            val swap = k % 2 == 1 && chosen.size == 4
            drawBracket(pen, cx + sx * (rw + off), cy + sy * (rh + off), rot, if (swap) armB else armA, if (swap) armA else armB, kit.color(k), flick * (1 - x))
        }
    }
}

private fun dashCircle(kit: Kit): Draw {
    val oneShot = kit.spec.placement == "glyphs"
    val line = max(1.5, kit.size * 0.05)
    class U(val site: Site, val r1: Double, val r2: Double, val dashes: Int, val c1: Int, val c2: Int)
    val units = kit.sites(false, 6).mapIndexed { si, site ->
        val r1 = if (oneShot) site.w * 1.35 else siteRadius(kit.spec.placement, site, kit.size * 0.6) * 1.05
        U(site, r1, r1 * 0.84, if (r1 > kit.size * 2) 36 else 18, kit.color(si), kit.color(si + 1))
    }
    val p = SitePos()
    val oval = RectF()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val local = time - u.site.start
            val fadeOut = if (oneShot) clamp01((local - 1) / 0.4) else 0.0
            if (local < 0 || x >= 1 || fadeOut >= 1) continue
            val scale = lerp(0.55, 1.0, easeOutBack(local / 0.5, 2.0)) * (1 + 0.3 * easeInCubic(x))
            val spinIn = (1 - easeOutCubic(local / 0.9)) * PI * 1.2
            val alpha = clamp01(local / 0.1) * (1 - x) * (1 - fadeOut) * p.alpha
            pen.at(p.x, p.y, 0.35 * time + spinIn + x * x * 3, scale) {
                val paint = pen.stroke(u.c1, alpha, line, Paint.Cap.ROUND)
                oval.set((-u.r1).toFloat(), (-u.r1).toFloat(), u.r1.toFloat(), u.r1.toFloat())
                val step = 360f / u.dashes
                for (k in 0 until u.dashes) drawArc(oval, k * step, step * 0.55f, false, paint)
            }
            pen.at(p.x, p.y, -beatSteps((time - u.site.start) / 0.5) * (PI / 18) - spinIn, scale) {
                val paint = pen.fill(u.c2, alpha * 0.85)
                val dots = u.dashes * 2
                for (k in 0 until dots) {
                    val a = k * TAU / dots
                    drawCircle((cos(a) * u.r2).toFloat(), (sin(a) * u.r2).toFloat(), (line * 0.7).toFloat(), paint)
                }
            }
        }
    }
}

private fun squares(kit: Kit): Draw {
    val big = kit.spec.placement in setOf("behind", "around", "screen")
    val oneShot = kit.spec.placement == "glyphs"
    val layers = min(4, max(2, kit.count(3.2, 2)))
    val line = max(1.5, kit.size * 0.05)
    val pad = kit.size * 0.35
    val units = kit.sites(false, 5).mapIndexed { si, site -> Triple(site, si, List(layers) { kit.color(si + it) }) }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        for ((site, _, colors) in units) {
            kit.pos(site, anchors, p)
            for (j in 0 until layers) {
                val dir = if (j % 2 == 0) 1 else -1
                val local = time - site.start - j * 0.07
                val x = max(kit.exit(time, (layers - 1 - j) * 0.05), if (oneShot) clamp01((local - 1.1) / 0.4) else 0.0)
                if (local < 0 || x >= 1) continue
                val beats = local / 1.0 + j * 0.25
                val rotation = if (big) {
                    val phase = if (floor(beats).toInt() % 2 == 0) 1.0 else -1.0
                    dir * 0.09 * lerp(-phase, phase, easeOutBack(fract(beats) / 0.35, 2.0))
                } else dir * beatSteps(beats) * (PI / 4)
                val scale = easeOutBack(local / 0.4, 2.2) * (1 - easeInBack(x, 2.0))
                if (abs(scale) <= 0.001) continue
                val w = if (big) site.w + pad * (j + 1) else site.w * (1.1 + 0.3 * j)
                val h = if (big) site.h + pad * (j + 1) else w
                pen.at(p.x, p.y, rotation, max(0.001, scale)) {
                    drawRect((-w).toFloat(), (-h).toFloat(), w.toFloat(), h.toFloat(), pen.stroke(colors[j], clamp01(local / 0.06) * (1 - x) * p.alpha, line * (if (j == 0) 1.5 else 1.0)))
                }
            }
        }
    }
}

private fun rays(kit: Kit): Draw {
    val oneShot = kit.spec.placement == "glyphs"
    val faint = kit.spec.placement == "behind" || kit.spec.placement == "screen"
    class U(val site: Site, val path: Path, val dir: Int, val color: Int)
    val units = kit.sites(false, 3).mapIndexed { si, site ->
        val radius = when (kit.spec.placement) {
            "screen" -> hypot(kit.width, kit.height) * 0.6
            "behind", "around" -> hypot(site.w, site.h) * 1.7
            else -> site.w * 2.4
        }
        val wedges = if (oneShot) 8 else max(6, kit.count(12.0, 6))
        val path = Path()
        for (k in 0 until wedges) {
            val a0 = k * TAU / wedges
            val a1 = a0 + TAU / wedges * 0.5
            path.moveTo(0f, 0f)
            path.lineTo((cos(a0) * radius).toFloat(), (sin(a0) * radius).toFloat())
            path.lineTo((cos(a1) * radius).toFloat(), (sin(a1) * radius).toFloat())
            path.close()
        }
        U(site, path, if (si % 2 == 0) 1 else -1, kit.color(si))
    }
    val p = SitePos()
    val baseAlpha = if (faint) 0.26 else 0.45
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        val tick = exp(-(time - kit.lastSung(time)) / 0.15)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val local = time - u.site.start
            if (local < 0 || x >= 1 || (oneShot && local > 1.2)) continue
            var scale = easeOutBack(local / 0.6, 1.6) * (1 + 0.03 * sin(TAU * time * 0.8) + 0.04 * tick) * (1 + 0.25 * x)
            var alpha = baseAlpha * clamp01(local / 0.1) * (1 - x)
            if (oneShot) {
                val k = clamp01((local - 0.5) / 0.7)
                alpha *= 1 - k
                scale *= 1 + 0.3 * k
            }
            pen.at(p.x, p.y, u.dir * (time * 0.12 - 0.8 * (1 - easeOutCubic(local / 0.8)) + x * x * 1.5), max(0.001, scale)) {
                drawPath(u.path, pen.fill(u.color, alpha * p.alpha))
            }
        }
    }
}

private val STAMP_CHARS = listOf("花", "火", "夏", "夜", "空", "光")
private val stampTypeface by lazy { android.graphics.Typeface.create(android.graphics.Typeface.SERIF, 900, false) }

private fun stamp(kit: Kit): Draw {
    val placement = kit.spec.placement
    val pad = kit.size * 0.6
    var radius = kit.size * 0.72
    val x0: Double
    val y0: Double
    var faint = false
    val corner = floor(kit.rng() * 4).toInt()
    val sx = if (corner == 0 || corner == 3) -1 else 1
    val sy = if (corner < 2) -1 else 1
    when (placement) {
        "behind" -> { radius = min(kit.hw, kit.hh) * 1.1 + kit.size * 0.3; x0 = kit.cx; y0 = kit.cy; faint = true }
        "screen" -> { x0 = sx * kit.width * 0.36; y0 = sy * kit.height * 0.32; radius = min(kit.width, kit.height) * 0.08 * kit.spec.scale }
        "line-start" -> {
            x0 = if (kit.vertical) kit.cx else kit.cx - kit.hw - pad - radius
            y0 = if (kit.vertical) kit.cy - kit.hh - pad - radius else kit.cy
        }
        "line-end", "glyphs" -> {
            x0 = if (kit.vertical) kit.cx else kit.cx + kit.hw + pad * 0.6 + radius
            y0 = if (kit.vertical) kit.cy + kit.hh + pad * 0.6 + radius else kit.cy + kit.hh * 0.4
        }
        else -> { x0 = kit.cx + sx * (kit.hw + radius * 0.6); y0 = kit.cy + sy * (kit.hh + radius * 0.5) }
    }
    val char = STAMP_CHARS[floor(kit.rng() * STAMP_CHARS.size).toInt() % STAMP_CHARS.size]
    val tilt = (kit.rng() - 0.5) * 0.3
    val slam = 0.18
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = stampTypeface
        textSize = max(8.0, radius * 1.02).toFloat()
        textAlign = Paint.Align.CENTER
    }
    val c0 = kit.color(0)
    val c1 = kit.color(1)
    return { pen, time ->
        val local = time - kit.start
        val x = kit.exit(time)
        if (local >= 0 && x < 1) {
            var scale: Double
            val rotation: Double
            if (local < slam) {
                val k = easeInCubic(local / slam)
                scale = lerp(2.4, 1.0, k)
                rotation = lerp(-0.5, tilt, k)
            } else {
                val after = local - slam
                scale = 1 + 0.14 * exp(-after * 9) * cos(after * 38)
                rotation = tilt + 0.02 * sin(time * 0.6)
            }
            scale *= 1 - easeInBack(x, 2.4)
            val alpha = clamp01(local / 0.06) * (if (faint) 0.3 else 1.0) * (if (x > 0.6) (if (floor(x * 20).toInt() % 2 == 0) 1.0 else 0.3) else 1.0)
            pen.at(x0, y0, rotation, max(0.001, scale)) {
                drawCircle(0f, 0f, radius.toFloat(), pen.stroke(c0, alpha, radius * 0.1))
                drawCircle(0f, 0f, (radius * 0.8).toFloat(), pen.stroke(c0, alpha, radius * 0.035))
                textPaint.color = 0xff000000.toInt() or c0
                textPaint.alpha = (255 * clamp01(alpha)).toInt()
                val fm = textPaint.fontMetrics
                drawText(char, 0f, -(fm.ascent + fm.descent) / 2f + (radius * 0.04).toFloat(), textPaint)
            }
            val impact = local - slam
            val k = clamp01(impact / 0.45)
            if (impact >= 0 && k < 1) {
                val size = radius * 2 * (1 + 0.9 * easeOutCubic(k))
                pen.sprite(Tex.ring, x0, y0, size, size, 0.0, (1 - k).pow(2) * (if (faint) 0.3 else 0.8), c1)
            }
        }
    }
}

private fun halftone(kit: Kit): Draw {
    val placement = kit.spec.placement
    val perSite = when (placement) { "glyphs" -> 25; "corners" -> 36; else -> kit.count(170.0, 40) }
    class D(val ox: Double, val oy: Double, val proj: Double)
    class U(val site: Site, val dots: List<D>, val spacing: Double, val color: Int)
    val units = kit.sites(false, 6).mapIndexed { si, site ->
        var w = site.w
        var h = site.h
        when (placement) {
            "around" -> { w = w * 1.2 + kit.size * 0.4; h = h * 1.35 + kit.size * 0.6 }
            "behind" -> { w = w * 1.15 + kit.size * 0.3; h = h * 1.6 + kit.size * 0.4 }
            "glyphs" -> { w *= 1.4; h *= 1.4 }
        }
        val spacing = max(kit.size * 0.18, sqrt(4 * w * h / min(260, perSite)))
        val cols = max(2, (2 * w / spacing).roundToInt())
        val rows = max(2, (2 * h / spacing).roundToInt())
        val dirA = floor(kit.rng() * 4) * PI / 2 + PI / 4
        val dx = cos(dirA); val dy = sin(dirA)
        val dots = ArrayList<D>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val ox = (c - (cols - 1) / 2.0) * spacing + (if (r % 2 == 0) 0.0 else spacing * 0.5)
            val oy = (r - (rows - 1) / 2.0) * spacing
            dots += D(ox, oy, clamp01(0.5 + (ox * dx + oy * dy) / (2 * hypot(w, h)) * 1.4))
        }
        U(site, dots, spacing, kit.color(si))
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val local = time - u.site.start
            val paint = pen.fill(u.color, 0.75 * p.alpha)
            for (d in u.dots) {
                val reveal = local - d.proj * 0.55
                if (reveal <= 0) continue
                val leave = x * 1.6 - (1 - d.proj) * 0.6
                val pop = easeOutBack(reveal / 0.22, 2.5) * (1 - clamp01(leave / 0.4))
                val wave = 0.22 * sin(TAU * (d.proj * 1.5 - time * 0.4))
                val size = u.spacing * 0.92 * clamp01(1 - d.proj * 0.9 + wave) * pop
                if (size <= 0.4) continue
                pen.canvas.drawCircle((p.x + d.ox).toFloat(), (p.y + d.oy).toFloat(), (size / 2).toFloat(), paint)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 粒子类

private class Trigger(val at: Double, val glyph: GlyphInfo?)

private fun triggers(kit: Kit, count: Int): List<Trigger> {
    if (kit.glyphs.isNotEmpty()) {
        val limit = max(1, min(kit.glyphs.size, count))
        return (0 until limit).map { i ->
            val g = kit.glyphs[floor((i + 0.5) * kit.glyphs.size / limit).toInt()]
            Trigger(max(kit.start, g.sungAt), g)
        }
    }
    val span = max(0.5, kit.exitAt - kit.start)
    return (0 until count).map { Trigger(kit.start + span * it / count, null) }
}

private fun sparkle(kit: Kit): Draw {
    val onGlyph = kit.spec.placement == "glyphs"
    val sites = kit.sites(true, 1)
    class It(val trigger: Trigger, val site: Site, val side: Int, val ox: Double, val oy: Double, val size: Double, val spin: Double, val c: IntArray)
    val items = triggers(kit, kit.count(14.0, 3)).mapIndexed { i, trigger ->
        val side = if (kit.rng() < 0.5) -1 else 1
        val site = sites[i % sites.size]
        val sc = kit.scatter(site)
        val oy = if (onGlyph) -0.45 - kit.rng() * 0.1 else sc[1]
        It(trigger, site, side, if (onGlyph) side * 0.48 else sc[0], oy, kit.size * (0.55 + kit.rng() * 0.35), (kit.rng() - 0.5) * 1.2,
            intArrayOf(kit.color(i), kit.color(i + 1), kit.color(i + 2)))
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        items.forEachIndexed { i, it ->
            val local = time - it.trigger.at
            val x = kit.exit(time, (i % 6) * 0.03)
            if (local < 0 || x >= 1) return@forEachIndexed
            val cx: Double
            val cy: Double
            var alpha = 1.0
            val g = it.trigger.glyph
            if (onGlyph && g != null) {
                val a = anchors.getOrNull(g.index)
                val size = a?.size ?: g.size
                cx = (a?.x ?: g.x) + it.ox * size
                cy = (a?.y ?: g.y) + it.oy * size
                alpha = a?.alpha ?: 1.0
            } else {
                kit.pos(it.site, anchors, p)
                cx = p.x + it.ox
                cy = p.y + it.oy
            }
            val pop = spring(local, 3.2, 8.0)
            val settle = clamp01((local - 0.45) / 0.35)
            val idle = 0.32 + 0.1 * sin(time * 5 + i * 1.7)
            val scale = lerp(1.25 * pop, idle, easeOutCubic(settle)) * (1 - easeInCubic(x))
            val s = it.size * max(0.0, scale)
            if (s > 0.5) pen.sprite(Tex.star4, cx, cy, s, s, -PI / 4 * (1 - easeOutCubic(local / 0.3)) + it.spin * local + x * 3, alpha * (1 - x), it.c[0])
            fun sat(tex: Tex, color: Int, delay: Double, dx: Double, dy: Double, sizeK: Double) {
                val l = local - delay
                val k = clamp01(l / 0.5)
                if (l < 0 || k >= 1) return
                val ss = it.size * sizeK * sin(PI * k)
                pen.sprite(tex, cx + dx * it.size, cy + dy * it.size, ss, ss, 0.0, alpha, color)
            }
            sat(Tex.star4, it.c[1], 0.08, it.side * 0.55, 0.35, 0.45)
            sat(Tex.dot, it.c[2], 0.15, -it.side * 0.4, -0.5, 0.16)
        }
    }
}

private fun cross(kit: Kit): Draw {
    val oneShot = kit.spec.placement == "glyphs"
    val sites = kit.sites(true, 8)
    val n = if (oneShot) sites.size * 2 else kit.count(12.0, 4)
    class It(val site: Site, val ox: Double, val oy: Double, val size: Double, val delay: Double, val offset: Double, val rise: Double, val color: Int)
    val items = (0 until n).map { i ->
        val site = sites[i % sites.size]
        val o = if (oneShot) doubleArrayOf((kit.rng() - 0.5) * site.w * 3, -site.h * (0.9 + kit.rng() * 0.6)) else kit.scatter(site)
        It(site, o[0], o[1], kit.size * (0.18 + kit.rng() * 0.22) / 10, if (oneShot) (if (i >= sites.size) 0.08 else 0.0) else i * 0.06,
            kit.rng(), kit.size * (0.1 + kit.rng() * 0.2), kit.color(i))
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        items.forEachIndexed { i, it ->
            val local = time - it.site.start - it.delay
            val x = kit.exit(time, (i % 8) * 0.03)
            if (local < 0 || x >= 1 || (oneShot && local > 1.4)) return@forEachIndexed
            kit.pos(it.site, anchors, p)
            var scale = easeOutBack(local / 0.3, 3.0) * (1 - easeInCubic(x))
            var alpha = p.alpha * (1 - x)
            if (oneShot) {
                val k = clamp01((local - 0.6) / 0.8)
                scale *= 1 - k
                alpha *= 1 - k
            }
            if (scale <= 0.01) return@forEachIndexed
            pen.at(p.x + it.ox, p.y + it.oy - it.rise * sin(time * 0.8 + it.offset * TAU), beatSteps(local / 1.2 + it.offset) * (PI / 2) + x * 4, max(0.001, it.size * scale)) {
                val paint = pen.fill(it.color, alpha)
                drawRect(-5f, -1.4f, 5f, 1.4f, paint)
                drawRect(-1.4f, -5f, 1.4f, -1.4f, paint)
                drawRect(-1.4f, 1.4f, 1.4f, 5f, paint)
            }
        }
    }
}

private class Faller(
    val site: Site, val tex: Tex, val color: Int, val x0: Double, val period: Double, val offset: Double, val sway: Double,
    val swayFreq: Double, val flip: Double, val spin: Double, val size: Double, val aspect: Double, val delay: Double, val vx: Double, val vy: Double,
)

private fun confetti(kit: Kit): Draw {
    val sites = kit.sites(true, 6)
    val n = kit.count(26.0, 8)
    val pieces = (0 until n).map { i ->
        val site = sites[i % sites.size]
        val angle = -PI / 2 + (kit.rng() - 0.5) * 2.4
        val speed = kit.size * (3 + kit.rng() * 4)
        Faller(site, if (i % 3 == 2) Tex.triangle else Tex.square, kit.color(i), (kit.rng() * 2 - 1) * (site.w + kit.size), 3 + kit.rng() * 2.5,
            kit.rng(), kit.size * (0.2 + kit.rng() * 0.35), 0.4 + kit.rng() * 0.5, 3 + kit.rng() * 6, (kit.rng() - 0.5) * 6,
            kit.size * (0.2 + kit.rng() * 0.14), if (i % 3 == 2) 1.0 else 0.5 + kit.rng() * 0.3, (i % 5) * 0.02, cos(angle) * speed, sin(angle) * speed)
    }
    val p = SitePos()
    val burstLife = 2.2
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (it in pieces) {
            val local = time - it.site.start - it.delay
            if (local < 0 || x >= 1) continue
            kit.pos(it.site, anchors, p)
            val top = -it.site.h - kit.size * 2
            val bottom = it.site.h + kit.size * 1.5
            var ox: Double
            var oy: Double
            val alpha: Double
            if (local < burstLife) {
                val drag = 2.6
                val fall = kit.size * 1.6
                val e = exp(-drag * local)
                val f = (1 - e) / drag
                ox = it.vx * f + sin(local * it.swayFreq * TAU) * it.sway * (1 - e)
                oy = it.vy * f + fall * (local - f)
                alpha = 1 - clamp01((local - burstLife + 0.4) / 0.4)
            } else {
                val cycle = fract((local - burstLife) / it.period + it.offset)
                ox = it.x0 + sin(local * it.swayFreq * TAU) * it.sway
                oy = lerp(top, bottom, cycle)
                alpha = clamp01(cycle / 0.1) * clamp01((1 - cycle) / 0.15)
            }
            oy += kit.size * 3 * x * x
            val flip = cos(local * it.flip)
            if (alpha <= 0.01) continue
            pen.sprite(it.tex, p.x + ox, p.y + oy, it.size * max(0.08, abs(flip)), it.size * it.aspect, local * it.spin,
                alpha * (1 - x) * p.alpha * (0.75 + 0.25 * abs(flip)), it.color)
        }
    }
}

private fun petals(kit: Kit): Draw {
    val sites = kit.sites(true, 4)
    val n = kit.count(16.0, 5)
    val petals = (0 until n).map { i ->
        val site = sites[i % sites.size]
        Faller(site, Tex.petal, kit.color(i), (kit.rng() * 2 - 1) * (site.w + kit.size * 1.5), 4.5 + kit.rng() * 3, kit.rng(),
            kit.size * (0.3 + kit.rng() * 0.4), 0.25 + kit.rng() * 0.3, 1.5 + kit.rng() * 2.5, (kit.rng() - 0.5) * 2,
            kit.size * (0.22 + kit.rng() * 0.16), 1.35, i * 0.05, 0.0, 0.0)
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (it in petals) {
            val local = time - it.site.start - it.delay
            if (local < 0 || x >= 1) continue
            kit.pos(it.site, anchors, p)
            val top = -it.site.h - kit.size * 2
            val bottom = it.site.h + kit.size * 1.5
            val cycle = fract(local / it.period + it.offset)
            val span = it.site.w + kit.size * 2
            val drift = wrap(it.x0 + span + cycle * kit.size * 2.5 + span, span * 2) - span
            val ox = drift + sin(local * it.swayFreq * TAU) * it.sway + kit.size * 6 * x * x
            val oy = lerp(top, bottom, cycle)
            val flip = cos(local * it.flip)
            val alpha = clamp01(cycle / 0.1) * clamp01((1 - cycle) / 0.15) * clamp01(local / 0.3)
            val pop = easeOutBack(local / 0.35, 2.0)
            if (alpha <= 0.01) continue
            pen.sprite(Tex.petal, p.x + ox, p.y + oy, it.size * max(0.1, abs(flip)) * pop, it.size * it.aspect * pop,
                0.6 + sin(local * 0.9 + it.offset * TAU) * 0.7 + local * it.spin * 0.2, alpha * (1 - x) * p.alpha * 0.9, it.color)
        }
    }
}

private fun shards(kit: Kit): Draw {
    val oneShot = kit.spec.placement == "glyphs"
    val big = kit.spec.placement in setOf("behind", "around", "screen")
    val sites = kit.sites(false, 8)
    val per = if (oneShot) 4 else max(3, (kit.count(18.0, 5).toDouble() / sites.size).roundToInt())
    class S(val site: Site, val cos: Double, val sin: Double, val edge: Double, val reach: Double, val size: Double, val rot: Double, val spin: Double, val stretch: Double, val color: Int)
    val list = sites.flatMapIndexed { si, site ->
        (0 until per).map { i ->
            val angle = TAU * (i + kit.rng() * 0.8) / per + si
            val c = cos(angle); val s = sin(angle)
            val edge = if (big) 1 / sqrt((c / (site.w + kit.size * 0.2)).pow(2) + (s / (site.h + kit.size * 0.2)).pow(2)) else site.w * 0.8
            S(site, c, s, edge, kit.size * (if (oneShot) 0.6 + kit.rng() * 0.6 else 0.8 + kit.rng() * 1.6),
                kit.size * (if (oneShot) 0.14 + kit.rng() * 0.1 else 0.18 + kit.rng() * 0.22), kit.rng() * TAU, (kit.rng() - 0.5) * 10,
                1.3 + kit.rng() * 0.8, kit.color(si + i))
        }
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (s in list) {
            val local = time - s.site.start
            if (local < 0 || x >= 1 || (oneShot && local > 1.1)) continue
            kit.pos(s.site, anchors, p)
            val out = s.reach * (1 - exp(-5 * local)) + kit.size * 0.08 * local + kit.size * 4 * easeInCubic(x)
            val r = s.edge + out
            var scale = easeOutBack(local / 0.2, 2.0) * lerp(1.0, 0.7, clamp01(local / 3)) * (1 - x)
            var alpha = p.alpha * (1 - x)
            if (oneShot) {
                val k = clamp01((local - 0.4) / 0.7)
                scale *= 1 - k
                alpha *= 1 - k
            }
            if (scale <= 0.01) continue
            pen.sprite(Tex.triangle, p.x + s.cos * r, p.y + s.sin * r, s.size * scale, s.size * scale * s.stretch,
                s.rot + s.spin * (1 - exp(-2 * local)) + 0.2 * local, alpha, s.color)
        }
    }
}

private fun streaks(kit: Kit): Draw {
    val sites = kit.sites(true, 6)
    val n = kit.count(if (kit.spec.placement == "screen") 30.0 else 20.0, 6)
    class L(val site: Site, val ox: Double, val y0: Double, val length: Double, val thick: Double, val speed: Double, val delay: Double, val salt: Int, val color: Int)
    val lines = (0 until n).map { i ->
        val site = sites[i % sites.size]
        val ox = kit.scatter(site)[0]
        L(site, ox, kit.rng(), kit.size * (1.4 + kit.rng() * 2.6), max(1.0, kit.size * (0.025 + kit.rng() * 0.05)), kit.size * (5 + kit.rng() * 7),
            kit.rng() * 0.3, i * 13 + 1, kit.color(i))
    }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (l in lines) {
            val local = time - l.site.start - l.delay
            if (local < 0 || x >= 1) continue
            kit.pos(l.site, anchors, p)
            val top = -l.site.h - kit.size * 2 - l.length
            val span = l.site.h * 2 + kit.size * 4 + l.length * 2
            val travel = l.speed * (local + 2 * x * x)
            val y = top + wrap(l.y0 * span + travel, span)
            val cycle = (y - top) / span
            val window = clamp01(cycle / 0.15) * clamp01((1 - cycle) / 0.15)
            val flicker = if (hash01(floor(time * 15), l.salt.toDouble()) < 0.2) 0.3 else 1.0
            if (window <= 0.01) continue
            pen.sprite(Tex.streak, p.x + l.ox, p.y + y, l.thick, l.length * (1 + x), PI, window * flicker * clamp01(local / 0.25) * (1 - x) * p.alpha * 0.85, l.color)
        }
    }
}

private fun chevrons(kit: Kit): Draw {
    val placement = kit.spec.placement
    class Col(val site: Site, val dx: Double, val scale: Double, val alpha: Double)
    val sites = kit.sites(false, 6)
    val columns = when (placement) {
        "around" -> listOf(-1, 1).map { Col(sites[0], it * (sites[0].w + kit.size * 0.8), 1.0, 1.0) }
        "screen" -> listOf(-0.4, -0.2, 0.2, 0.4).map { Col(sites[0], it * kit.width, 1.2, 0.7) }
        "behind" -> listOf(Col(sites[0], 0.0, 2.2, 0.35))
        else -> sites.map { Col(it, 0.0, if (placement == "glyphs") 0.6 else 1.0, 1.0) }
    }
    val perColumn = max(2, min(6, kit.count(4.0, 2)))
    val oneShot = placement == "glyphs"
    val spacing = kit.size * 0.42
    val path = Path().apply { moveTo(-5f, 3f); lineTo(0f, -2f); lineTo(5f, 3f) }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        columns.forEachIndexed { ci, col ->
            for (j in 0 until perColumn) {
                val local = time - col.site.start - j * 0.05
                if (local < 0 || x >= 1 || (oneShot && local > 1.6)) continue
                kit.pos(col.site, anchors, p)
                val s = spacing * col.scale
                val total = perColumn * s
                val travel = beatSteps(local * 3.2, 0.4) * s * 0.5 + x * x * s * 6
                val y = wrap(j * s - travel, total)
                val fade = sin(PI * clamp01(y / total))
                val pop = easeOutBack(local / 0.3, 2.4)
                val baseY = if (oneShot) p.y - p.size * 0.8 - total * 0.5 else p.y - total / 2
                var alpha = fade * col.alpha * (1 - x) * p.alpha
                if (oneShot) alpha *= 1 - clamp01((local - 1) / 0.6)
                pen.at(p.x + col.dx, baseY + y, 0.0, max(0.001, kit.size * 0.06 * col.scale * pop)) {
                    drawPath(path, pen.stroke(kit.color(ci + j), alpha, 2.4, Paint.Cap.SQUARE))
                }
            }
        }
    }
}

private fun aroundBox(u: Double, halfW: Double, halfH: Double, out: DoubleArray): DoubleArray {
    val perimeter = 4 * (halfW + halfH)
    var d = fract(u) * perimeter
    if (d < 2 * halfW) { out[0] = -halfW + d; out[1] = -halfH; return out }
    d -= 2 * halfW
    if (d < 2 * halfH) { out[0] = halfW; out[1] = -halfH + d; return out }
    d -= 2 * halfH
    if (d < 2 * halfW) { out[0] = halfW - d; out[1] = halfH; return out }
    d -= 2 * halfW
    out[0] = -halfW; out[1] = halfH - d
    return out
}

private fun glints(kit: Kit): Draw {
    val onGlyph = kit.spec.placement == "glyphs" || kit.glyphs.isEmpty()
    val run = 0.55
    val h = DoubleArray(2)
    val t = DoubleArray(2)
    if (onGlyph) {
        class It(val trigger: Trigger, val corner: Double, val color: Int)
        val items = triggers(kit, kit.count(16.0, 4)).mapIndexed { i, tr -> It(tr, floor(kit.rng() * 4) / 4, kit.color(i)) }
        val site = kit.sites(false, 1)[0]
        val p = SitePos()
        return { pen, time ->
            val anchors = kit.anchors(time)
            val x = kit.exit(time)
            for (it in items) {
                val local = time - it.trigger.at
                if (local < 0 || x >= 1) continue
                val gx: Double
                val gy: Double
                val size: Double
                var alpha = 1.0
                val g = it.trigger.glyph
                if (g != null) {
                    val a = anchors.getOrNull(g.index)
                    gx = a?.x ?: g.x; gy = a?.y ?: g.y; size = a?.size ?: g.size; alpha = a?.alpha ?: 1.0
                } else {
                    kit.pos(site, anchors, p)
                    gx = p.x; gy = p.y; size = kit.size
                }
                val half = size * 0.56
                val k = clamp01(local / run)
                val u = easeOutCubic(k)
                val hs = kit.size * 0.35
                if (k < 1) {
                    aroundBox(u, half, half, h)
                    aroundBox(max(0.0, u - 0.08), half, half, t)
                    pen.sprite(Tex.glow, gx + h[0], gy + h[1], hs, hs, 0.0, alpha, it.color)
                    pen.sprite(Tex.dot, gx + t[0], gy + t[1], hs * 0.25, hs * 0.25, 0.0, alpha * 0.7, it.color)
                }
                aroundBox(it.corner, half, half, h)
                val after = local - run
                val twinkle = if (after < 0) 0.0 else spring(after, 2.5, 6.0) * (0.55 + 0.45 * sin(time * 7 + it.corner * 20))
                val ss = kit.size * 0.4 * twinkle * (1 - easeInCubic(x))
                if (ss > 0.5) pen.sprite(Tex.star4, gx + h[0], gy + h[1], ss, ss, 0.0, alpha * (1 - x), it.color)
            }
        }
    }
    class R(val site: Site, val phase: Double, val color: Int)
    val runners = kit.sites(false, 1).flatMapIndexed { si, site -> listOf(0.0, 0.5).mapIndexed { r, phase -> R(site, phase, kit.color(si + r)) } }
    val p = SitePos()
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        val boost = exp(-(time - kit.lastSung(time)) / 0.2)
        for (r in runners) {
            val local = time - r.site.start
            if (local < 0 || x >= 1) continue
            kit.pos(r.site, anchors, p)
            val halfW = r.site.w + kit.size * 0.15
            val halfH = r.site.h + kit.size * 0.15
            val u = r.phase + local / 2.8 + 0.1 * beatSteps(local * 1.2, 0.3) / 1.2
            val alpha = clamp01(local / 0.2) * (1 - x) * p.alpha
            aroundBox(u, halfW, halfH, h)
            val hs = kit.size * (0.3 + 0.25 * boost)
            pen.sprite(Tex.glow, p.x + h[0], p.y + h[1], hs, hs, 0.0, alpha, r.color)
            for (k in 0 until 3) {
                aroundBox(u - 0.012 * (k + 1), halfW, halfH, t)
                val ts = hs * 0.3 * (1 - k * 0.25)
                pen.sprite(Tex.dot, p.x + t[0], p.y + t[1], ts, ts, 0.0, alpha * (0.7 - k * 0.2), r.color)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 线条类

private class Track(val x: Double, val y: Double, val dx: Double, val dy: Double, val length: Double, val start: Double)

private fun tracksFor(kit: Kit, reach: Double, across: Boolean): List<Track> {
    val pad = kit.size * 0.35
    val cx = kit.cx; val cy = kit.cy; val hw = kit.hw; val hh = kit.hh; val start = kit.start
    fun along(s: Int) = if (kit.vertical) Track(cx, cy + s * (hh + pad), 0.0, s.toDouble(), reach, start)
    else Track(cx + s * (hw + pad), cy, s.toDouble(), 0.0, reach, start)
    return when (kit.spec.placement) {
        "line-start" -> listOf(along(-1))
        "line-end" -> listOf(along(1))
        "corners" -> listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).mapIndexed { k, (sx, sy) ->
            Track(cx + sx * (hw + pad * 0.5), cy + sy * (hh + pad * 0.5), sx * sqrt(0.5), sy * sqrt(0.5), reach * 0.6, start + k * 0.06)
        }
        "screen" -> {
            val w = kit.width * 0.55; val h = kit.height * 0.55
            if (kit.vertical) listOf(Track(cx - hw - pad * 2, -h, 0.0, 1.0, h * 2, start), Track(cx + hw + pad * 2, h, 0.0, -1.0, h * 2, start + 0.1))
            else listOf(Track(-w, cy - hh - pad * 2, 1.0, 0.0, w * 2, start), Track(w, cy + hh + pad * 2, -1.0, 0.0, w * 2, start + 0.1))
        }
        else -> if (across) {
            if (kit.vertical) listOf(Track(cx + hw + pad, cy - hh - reach * 0.5, 0.0, 1.0, hh * 2 + reach, start))
            else listOf(Track(cx - hw - reach * 0.5, cy + hh + pad, 1.0, 0.0, hw * 2 + reach, start))
        } else listOf(along(-1), along(1))
    }
}

private fun strokeTrack(path: Path, t: Track, from: Double, to: Double, steps: Int, ox: Double = 0.0, oy: Double = 0.0, offset: (Double) -> Double): Boolean {
    if (to - from <= 1e-4) return false
    val nx = -t.dy; val ny = t.dx
    for (i in 0..steps) {
        val s = lerp(from, to, i.toDouble() / steps)
        val d = s * t.length
        val o = offset(s)
        val x = (t.x + ox + t.dx * d + nx * o).toFloat()
        val y = (t.y + oy + t.dy * d + ny * o).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return true
}

private fun zigzag(kit: Kit): Draw {
    val reach = kit.size * (2.6 + kit.rng() * 1.4)
    val tracks = tracksFor(kit, reach, false)
    val amp = kit.size * 0.18
    val width = max(1.5, kit.size * 0.06)
    val g = Path()
    val echo = Path()
    val c0 = kit.color(0); val c1 = kit.color(1)
    return { pen, time ->
        g.reset(); echo.reset()
        val x = kit.exit(time)
        var any = false
        val flip = if (floor(time * 6).toInt() % 2 == 0) 0.0 else 0.5
        val pump = 1 + 0.3 * (if (floor(time * 3).toInt() % 3 == 0) 1 else 0)
        for (track in tracks) {
            val local = time - track.start
            if (local < 0 || x >= 1) continue
            val teeth = max(3, (track.length / (kit.size * 0.34)).roundToInt())
            val to = easeOutCubic(local / 0.5)
            val from = easeInCubic(x)
            val steps = teeth * 2
            val zig = { s: Double ->
                val k = kotlin.math.round((s * teeth + flip) * 2).toInt()
                (if (k % 2 == 0) 1 else -1) * amp * pump * min(1.0, s * 6)
            }
            any = strokeTrack(g, track, from, to, steps, offset = zig) || any
            strokeTrack(echo, track, from, to * 0.8, steps, -track.dy * amp * 1.8, track.dx * amp * 1.8) { zig(it) * 0.6 }
        }
        if (any) {
            pen.canvas.drawPath(g, pen.stroke(c0, 1 - x, width, Paint.Cap.SQUARE))
            pen.canvas.drawPath(echo, pen.stroke(c1, 0.6 * (1 - x), width * 0.5))
        }
    }
}

private fun wave(kit: Kit): Draw {
    val reach = kit.size * 4
    val tracks = tracksFor(kit, reach, true)
    val layers = min(3, max(2, kit.count(2.4, 2)))
    val wavelength = kit.size * 1.6
    val path = Path()
    return { pen, time ->
        val x = kit.exit(time)
        val bump = 1 + 0.6 * exp(-(time - kit.lastSung(time)) / 0.25)
        for (j in 0 until layers) {
            val phase = j * 1.9
            val amp = kit.size * (0.22 - j * 0.05)
            val speed = 0.6 + j * 0.25
            val width = max(1.2, kit.size * (0.06 - j * 0.015))
            path.reset()
            var any = false
            for (track in tracks) {
                val local = time - track.start - j * 0.08
                if (local < 0 || x >= 1) continue
                val to = easeOutCubic(local / 0.7)
                val from = easeInCubic(x)
                val steps = min(140, max(16, (track.length / (kit.size * 0.12)).roundToInt()))
                val cycles = track.length / wavelength
                any = strokeTrack(path, track, from, to, steps) { s -> sin((s * cycles - time * speed) * TAU + phase) * amp * bump * sin(PI * s) } || any
            }
            if (any) pen.canvas.drawPath(path, pen.stroke(kit.color(j), (1 - x) * (if (j == 0) 1.0 else 0.65), width, Paint.Cap.ROUND, Paint.Join.ROUND))
        }
    }
}

private fun underline(kit: Kit): Draw {
    val placement = kit.spec.placement
    fun thick(size: Double) = max(2.0, size * 0.09 * kit.spec.scale)
    val vertical = kit.vertical
    fun bar(pen: Pen, color: Int, x: Double, y: Double, length: Double, from: Double, to: Double, height: Double, alpha: Double) {
        if (to - from <= 0.002 || alpha <= 0.01) return
        val mid = (from + to) / 2 * length
        val len = (to - from) * length
        val paint = pen.fill(color, alpha)
        if (vertical) pen.canvas.drawRect((x - height / 2).toFloat(), (y + mid - len / 2).toFloat(), (x + height / 2).toFloat(), (y + mid + len / 2).toFloat(), paint)
        else pen.canvas.drawRect((x + mid - len / 2).toFloat(), (y - height / 2).toFloat(), (x + mid + len / 2).toFloat(), (y + height / 2).toFloat(), paint)
    }
    if (placement == "glyphs" || placement == "corners" || kit.glyphs.isEmpty()) {
        return { pen, time ->
            val anchors = kit.anchors(time)
            val x = kit.exit(time)
            kit.glyphs.forEachIndexed { i, g ->
                val a = anchors.getOrNull(g.index)
                val size = a?.size ?: g.size
                val gx = a?.x ?: g.x
                val gy = a?.y ?: g.y
                val alpha = (a?.alpha ?: 1.0) * (1 - x)
                val local = time - g.sungAt
                val retract = easeInCubic((time - g.sungEnd - 0.1) / 0.25)
                val grow = easeOutExpo(local / 0.18)
                val length = size * 1.04
                val ox = if (vertical) gx + size * 0.6 else gx - length / 2
                val oy = if (vertical) gy - length / 2 else gy + size * 0.6
                bar(pen, kit.color(i), ox, oy, length, retract, if (local < 0) 0.0 else grow, thick(size), alpha)
                val growEcho = easeOutExpo((local - 0.06) / 0.2)
                val retractEcho = easeInCubic((time - g.sungEnd - 0.16) / 0.25)
                bar(pen, kit.color(i + 1), ox + (if (vertical) thick(size) * 1.6 else 0.0), oy + (if (vertical) 0.0 else thick(size) * 1.6), length,
                    retractEcho, if (local < 0.06) 0.0 else growEcho, thick(size) * 0.35, alpha * 0.9)
            }
        }
    }
    val order = kit.glyphs.sortedBy { it.sungAt }
    val first = order.first()
    val last = order.last()
    val pad = kit.size * 0.3
    val lineStart = placement == "line-start"
    val lineEnd = placement == "line-end"
    val length = if (vertical) kit.hh * 2 else kit.hw * 2
    val short = kit.size * 1.2
    return { pen, time ->
        val x = kit.exit(time)
        var progress = 0.0
        for (g in order) if (time >= g.sungAt) progress += clamp01((time - g.sungAt) / max(0.08, g.sungEnd - g.sungAt))
        val k = easeOutCubic(progress / order.size)
        val retract = easeInCubic((time - last.sungEnd - 0.15) / 0.35)
        val pulse = 1 + 0.5 * exp(-(time - kit.lastSung(time)) / 0.15)
        val height = thick(kit.size / kit.spec.scale) * (if (lineStart || lineEnd) pulse else 1.2)
        val alpha = (1 - x) * (if (time >= first.sungAt) 1 else 0)
        if (lineStart || lineEnd) {
            val bx = if (vertical) kit.cx - short / 2 else if (lineStart) kit.cx - kit.hw - pad - short else kit.cx + kit.hw + pad
            val by = if (vertical) (if (lineStart) kit.cy - kit.hh - pad - short else kit.cy + kit.hh + pad) else kit.cy - short / 2
            bar(pen, kit.color(0), if (vertical) kit.cx else bx, if (vertical) by else kit.cy, short, retract, easeOutBack((time - first.sungAt) / 0.3, 2.0), height, alpha)
        } else {
            val bx = if (vertical) kit.cx + kit.hw + pad else kit.cx - kit.hw
            val by = if (vertical) kit.cy - kit.hh else kit.cy + kit.hh + pad
            bar(pen, kit.color(0), bx, by, length, retract, k, height, alpha)
            bar(pen, kit.color(1), bx + (if (vertical) height * 1.6 else 0.0), by + (if (vertical) 0.0 else height * 1.6), length, retract, max(0.0, k - 0.04), height * 0.35, alpha * 0.9)
        }
    }
}

private fun dotsLine(kit: Kit): Draw {
    val placement = kit.spec.placement
    val vertical = kit.vertical
    val spacing = kit.size * 0.3
    class D(val x: Double, val y: Double, val glyph: GlyphInfo?, val order: Double, val litAt: Double, val size: Double, val color: Int)
    val dots = ArrayList<D>()
    fun litOf(along: Double): Double {
        var best = Double.POSITIVE_INFINITY
        var at = kit.start + 0.6
        for (g in kit.glyphs) {
            val d = abs((if (vertical) g.y else g.x) - along)
            if (d < best) { best = d; at = g.sungAt }
        }
        return at
    }
    fun push(x: Double, y: Double, order: Double, litAt: Double, size: Double, glyph: GlyphInfo? = null) {
        dots += D(x, y, glyph, order, litAt, size, kit.color(dots.size))
    }
    val pad = kit.size * 0.45
    fun lineAlong(fx: Double, fy: Double, dx: Double, dy: Double, length: Double, fade: Boolean) {
        val n = max(3, min(kit.count(48.0, 8), (length / spacing).roundToInt()))
        for (i in 0 until n) {
            val s = if (n == 1) 0.0 else i.toDouble() / (n - 1)
            val x = fx + dx * s * length
            val y = fy + dy * s * length
            push(x, y, s, litOf(if (vertical) y else x), kit.size * (if (fade) 0.14 * (1 - s * 0.7) else 0.12))
        }
    }
    when (placement) {
        "glyphs" -> kit.glyphs.forEachIndexed { i, g ->
            push(if (vertical) g.size * 0.62 else 0.0, if (vertical) 0.0 else g.size * 0.62, i.toDouble() / max(1, kit.glyphs.size - 1), g.sungAt, kit.size * 0.16, g)
        }
        "line-start", "line-end" -> {
            val s = if (placement == "line-start") -1.0 else 1.0
            if (vertical) lineAlong(kit.cx, kit.cy + s * (kit.hh + pad), 0.0, s, kit.size * 3, true)
            else lineAlong(kit.cx + s * (kit.hw + pad), kit.cy, s, 0.0, kit.size * 3, true)
        }
        "screen" -> {
            val w = kit.width * 0.5
            if (vertical) lineAlong(kit.cx + kit.hw + pad * 2, -kit.height * 0.5, 0.0, 1.0, kit.height, false)
            else lineAlong(-w, kit.cy + kit.hh + pad * 1.8, 1.0, 0.0, w * 2, false)
        }
        "corners" -> {
            val arm = kit.size * 1.5
            for ((sx, sy) in listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)) {
                val x0 = kit.cx + sx * (kit.hw + pad)
                val y0 = kit.cy + sy * (kit.hh + pad)
                lineAlong(x0, y0, -sx, 0.0, arm, true)
                lineAlong(x0, y0, 0.0, -sy, arm * 0.7, true)
            }
        }
        else -> {
            if (vertical) lineAlong(kit.cx + kit.hw + pad, kit.cy - kit.hh, 0.0, 1.0, kit.hh * 2, false)
            else lineAlong(kit.cx - kit.hw, kit.cy + kit.hh + pad, 1.0, 0.0, kit.hw * 2, false)
            if (placement == "around") {
                if (vertical) lineAlong(kit.cx - kit.hw - pad, kit.cy + kit.hh, 0.0, -1.0, kit.hh * 2, false)
                else lineAlong(kit.cx + kit.hw, kit.cy - kit.hh - pad, -1.0, 0.0, kit.hw * 2, false)
            }
        }
    }
    return { pen, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        val runner = fract((time - kit.start) / 2.4)
        for (d in dots) {
            val appear = time - kit.start - d.order * 0.5
            if (appear < 0 || x * 1.4 - d.order * 0.4 >= 0.5) continue
            var px = d.x
            var py = d.y
            var alpha = 1.0
            if (d.glyph != null) {
                val a = anchors.getOrNull(d.glyph.index)
                px += a?.x ?: d.glyph.x
                py += a?.y ?: d.glyph.y
                alpha = a?.alpha ?: 1.0
            }
            val lit = time >= d.litAt
            val pop = if (lit) 1 + 0.8 * exp(-(time - d.litAt) / 0.12) else 1.0
            val run = max(0.0, 1 - abs(runner - d.order) * 12)
            val size = d.size * (if (lit) 1.0 else 0.6) * pop * easeOutBack(appear / 0.2, 2.5) * (1 + run * 0.6)
            if (size <= 0.3) continue
            pen.canvas.drawCircle(px.toFloat(), py.toFloat(), (size / 2).toFloat(), pen.fill(d.color, alpha * (if (lit) 1.0 else 0.35 + run * 0.5)))
        }
    }
}
