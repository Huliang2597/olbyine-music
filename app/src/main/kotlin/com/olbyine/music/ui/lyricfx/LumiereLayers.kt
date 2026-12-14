// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/{light/motes.ts, light/starfall.ts, light/crossBurst.ts, lineart/lineArt.ts, overlay.ts}
// 图形组与前景的几层：浮尘（光束里亮）、星空与光雨（开场倾泻）、线稿（逐条描出）、十字爆闪、画框。
// 都只由 t 决定，输出成精灵四边形（LQuads）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun wrapInto(v: Double, lo: Double, hi: Double): Double {
    val span = hi - lo
    return lo + (((v - lo) % span) + span) % span
}

private fun easeOutCubicD(v: Double) = 1 - (1 - v.coerceIn(0.0, 1.0)).pow(3)

// ---------------------------------------------------------------------------------------------
// 浮尘

internal class LMotes(width: Double, private val height: Double, seed: String, private val spec: MotesSpec, count: Int, private val uv: FloatArray) {
    private val aspect = width / height
    private val margin = 0.08
    private val n = max(0, count)
    private val bx = DoubleArray(n); private val by = DoubleArray(n); private val depth = DoubleArray(n); private val size = DoubleArray(n)
    private val phaseA = DoubleArray(n); private val phaseB = DoubleArray(n); private val freqA = DoubleArray(n); private val freqB = DoubleArray(n)
    private val twPhase = DoubleArray(n); private val twFreq = DoubleArray(n)

    init {
        val rng = FxRng(fxHash(seed))
        for (i in 0 until n) {
            val d = rng.next()
            depth[i] = d
            bx[i] = rng.next() * (aspect + margin * 2) - margin
            by[i] = rng.next() * (1 + margin * 2) - margin
            size[i] = spec.sizeMin + (spec.sizeMax - spec.sizeMin) * d * d
            phaseA[i] = rng.next() * PI * 2
            phaseB[i] = rng.next() * PI * 2
            freqA[i] = 0.6 + rng.next() * 0.8
            freqB[i] = 0.5 + rng.next() * 0.9
            twPhase[i] = rng.next() * PI * 2
            twFreq[i] = 0.8 + rng.next() * 2.2
        }
    }

    fun update(time: Double, beams: List<ResolvedBeam>, color: Rgb, intensity: Double, out: LQuads) {
        val omega = PI * 2 / max(spec.swirlPeriod, 0.1)
        for (i in 0 until n) {
            val speed = 0.45 + depth[i] * 0.9
            val swirl = spec.swirl * (0.5 + depth[i])
            val x = wrapInto(bx[i] + spec.driftX * speed * time + swirl * sin(time * omega * freqA[i] + phaseA[i]), -margin, aspect + margin)
            val y = wrapInto(by[i] + spec.driftY * speed * time + swirl * cos(time * omega * freqB[i] + phaseB[i]), -margin, 1 + margin)
            val lit = compressLight(lightAt(beams, x, y)) * spec.gain
            val twinkle = 1 - spec.twinkle + spec.twinkle * (0.5 + 0.5 * sin(time * twFreq[i] * PI * 2 + twPhase[i]))
            val alpha = min(1.0, (lit + spec.ambient) * twinkle * intensity)
            if (alpha <= 0.004) continue
            val px = (size[i] * height).toFloat()
            out.quad((x * height).toFloat(), (y * height).toFloat(), px, px, .5f, .5f, 0f, uv, color[0].toFloat(), color[1].toFloat(), color[2].toFloat(), alpha.toFloat())
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 星空与光雨

/** 主光柱在开场的什么时刻点亮（相对单元开始，秒）。 */
internal fun starfallIgnition(spec: StarfallSpec) = spec.opening * 0.45

internal class LStarfall(width: Double, private val height: Double, seed: String, private val spec: StarfallSpec, private val css: Double) {
    private val aspect = width / height
    private val ns = spec.stars
    private val sx = DoubleArray(ns); private val sy = DoubleArray(ns); private val fromY = DoubleArray(ns); private val delay = DoubleArray(ns)
    private val fall = DoubleArray(ns); private val ssize = DoubleArray(ns); private val bright = BooleanArray(ns)
    private val twPhase = DoubleArray(ns); private val twFreq = DoubleArray(ns)
    private val nd = spec.rain
    private val dx = DoubleArray(nd); private val period = DoubleArray(nd); private val dphase = DoubleArray(nd); private val dsize = DoubleArray(nd); private val sway = DoubleArray(nd)

    init {
        val rng = FxRng(fxHash("$seed:starfall"))
        for (i in 0 until ns) {
            val b = rng.next() < 0.08
            bright[i] = b
            sx[i] = rng.next() * aspect
            sy[i] = 0.02 + rng.next().pow(1.7) * 0.9
            fromY[i] = -0.05 - rng.next() * 0.25
            delay[i] = spec.opening * (0.02 + 0.7 * rng.next().pow(1.4))
            fall[i] = 0.45 + rng.next() * 0.7
            ssize[i] = if (b) 0.018 + rng.next() * 0.02 else 0.003 + rng.next() * 0.006
            twPhase[i] = rng.next() * PI * 2
            twFreq[i] = 0.4 + rng.next() * 1.8
        }
        for (i in 0 until nd) {
            val spread = (rng.next() + rng.next() + rng.next() - 1.5) / 1.5
            dx[i] = aspect * (0.5 + spread * spec.rainSpread * 0.5)
            period[i] = 1.25 / max(spec.rainSpeed, 0.01) * (0.7 + rng.next() * 0.6)
            dphase[i] = rng.next()
            dsize[i] = 0.003 + rng.next() * 0.005
            sway[i] = (rng.next() - 0.5) * 0.02
        }
    }

    private fun place(x: Double, y: Double, size: Double, alpha: Double, speed: Double, uv: FloatArray, c: Rgb, trails: Boolean, out: LQuads) {
        if (alpha <= 0.004) return
        val r = c[0].toFloat(); val g = c[1].toFloat(); val b = c[2].toFloat()
        if (trails) {
            if (speed > 0.05) {
                out.quad(
                    (x * height).toFloat(), (y * height).toFloat(), (min(0.25, speed * 0.09) * height).toFloat(),
                    max(1.5 * css, size * height * 0.7).toFloat(), 1f, .5f, (PI / 2).toFloat(), LAtlas.STREAK, r, g, b, (alpha * 0.6).toFloat(),
                )
            }
        } else {
            val px = (size * height).toFloat()
            out.quad((x * height).toFloat(), (y * height).toFloat(), px, px, .5f, .5f, 0f, uv, r, g, b, alpha.toFloat())
        }
    }

    /** local：单元开始后的秒数（开场按它算）；time：绝对时刻（闪烁、光雨）。先画全部拖尾，再画星点。 */
    fun update(local: Double, time: Double, beams: List<ResolvedBeam>, color: Rgb, fade: Double, out: LQuads) {
        val rainIn = ((local - spec.opening * 0.6) / 1.5).coerceIn(0.0, 1.0)
        for (pass in 0..1) {
            val trails = pass == 0
            for (i in 0 until ns) {
                val progress = (local - delay[i]) / fall[i]
                if (progress <= 0) continue
                val y = fromY[i] + (sy[i] - fromY[i]) * easeOutCubicD(progress)
                val speed = if (progress < 1) (sy[i] - fromY[i]) * 3 * (1 - progress).pow(2) / fall[i] else 0.0
                val landed = delay[i] + fall[i]
                val flash = if (local >= landed) exp(-(local - landed) / 0.25) else 0.0
                val twinkle = 0.55 + 0.45 * sin(time * twFreq[i] * PI * 2 + twPhase[i])
                val lit = compressLight(lightAt(beams, sx[i], y))
                val base = if (progress < 1) 0.9 else (if (bright[i]) 0.7 else 0.45) * twinkle
                val alpha = ((base + lit * 0.8 + flash) * spec.brightness * fade).coerceIn(0.0, 1.0)
                place(sx[i], y, ssize[i] * (1 + flash * 1.5), alpha, speed, if (bright[i]) LAtlas.STAR else LAtlas.DOT, color, trails, out)
            }
            for (i in 0 until nd) {
                val cycle = ((time / period[i] + dphase[i]) % 1.0 + 1.0) % 1.0
                val y = -0.1 + cycle * 1.25
                val x = dx[i] + sin(time * 0.7 + dphase[i] * 6) * sway[i]
                val lit = compressLight(lightAt(beams, x, y))
                val edge = (cycle / 0.08).coerceIn(0.0, 1.0) * ((1 - cycle) / 0.15).coerceIn(0.0, 1.0)
                val alpha = ((0.18 + lit * 1.1) * edge * rainIn * fade * spec.brightness).coerceIn(0.0, 1.0)
                place(x, y, dsize[i], alpha, 1.25 / period[i], LAtlas.DOT, color, trails, out)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 线稿

internal class LLineArt(private val spec: ArtSpec, private val height: Double) {
    private val paths = spec.paths.filter { it.points.size > 1 }
    private val lengths: List<DoubleArray> = paths.map { p ->
        DoubleArray(p.points.size).also { l -> for (i in 1 until p.points.size) l[i] = l[i - 1] + hypot(p.points[i].x - p.points[i - 1].x, p.points[i].y - p.points[i - 1].y) }
    }

    fun update(time: Double, draw: Double, fade: Double, beams: List<ResolvedBeam>, color: Rgb, out: LQuads) {
        val r = color[0].toFloat(); val g = color[1].toFloat(); val b = color[2].toFloat()
        for ((k, path) in paths.withIndex()) {
            val local = ((draw - path.delay) / max(path.span, 1e-3)).coerceIn(0.0, 1.0)
            val eased = 1 - (1 - local).pow(3)
            val lens = lengths[k]
            val total = lens.last()
            val amount = eased * total
            if (amount <= 0) continue
            val mid = path.points[path.points.size / 2]
            val lit = compressLight(lightAt(beams, mid.x, mid.y))
            val alpha = min(1.0, path.alpha * fade * (0.55 + 0.9 * lit))
            if (alpha <= 0.003) continue
            val px = path.width * height
            // 先整条画外层柔光（3.2 倍宽、0.12），再画芯线。
            stroke(path, lens, amount, (px * 3.2).toFloat(), r, g, b, (alpha * 0.12).toFloat(), out)
            stroke(path, lens, amount, px.toFloat(), r, g, b, alpha.toFloat(), out)
        }
        for (node in spec.nodes) {
            val appear = ((draw - node.delay) / 0.08).coerceIn(0.0, 1.0)
            val lit = compressLight(lightAt(beams, node.at.x, node.at.y))
            val twinkle = 0.55 + 0.45 * sin(time * 2.3 + node.twinklePhase)
            val alpha = appear * fade * (0.25 + 0.75 * lit) * twinkle
            if (alpha <= 0.004) continue
            val pop = 1 + (1 - appear) * 1.5
            val px = (node.size * height * pop * (0.8 + 0.2 * twinkle)).toFloat()
            out.quad((node.at.x * height).toFloat(), (node.at.y * height).toFloat(), px, px, .5f, .5f, 0f, LAtlas.STAR, r, g, b, alpha.toFloat())
        }
    }

    /** 画出一条线的前 amount 长度（考虑虚线）。 */
    private fun stroke(path: LinePath, lens: DoubleArray, amount: Double, width: Float, r: Float, g: Float, b: Float, a: Float, out: LQuads) {
        if (a <= 0.002f) return
        val pts = path.points
        val limit = min(amount, lens.last())
        val dash = path.dash
        fun at(i: Int, d: Double, xy: Int): Double {
            val seg = lens[i] - lens[i - 1]
            val f = if (seg > 0) (d - lens[i - 1]) / seg else 0.0
            return if (xy == 0) (pts[i - 1].x + (pts[i].x - pts[i - 1].x) * f) * height else (pts[i - 1].y + (pts[i].y - pts[i - 1].y) * f) * height
        }
        for (i in 1 until pts.size) {
            val start = lens[i - 1]
            if (start >= limit) break
            val end = min(lens[i], limit)
            if (dash == null) {
                val x0 = (pts[i - 1].x * height).toFloat(); val y0 = (pts[i - 1].y * height).toFloat()
                val x1 = at(i, end, 0).toFloat(); val y1 = at(i, end, 1).toFloat()
                out.segment(x0, y0, x1, y1, width, r, g, b, a)
                // 圆头：整条线的起点、画到的末端（上游 Pixi stroke 的 cap: round）。
                if (i == 1) out.cap(x0, y0, width, r, g, b, a)
                if (end >= limit || i == pts.size - 1) out.cap(x1, y1, width, r, g, b, a)
                continue
            }
            val period = dash[0] + dash[1]
            var kk = floor(start / period).toInt()
            while (kk * period < end) {
                val from = max(start, kk * period)
                val to = min(end, kk * period + dash[0])
                if (to > from) {
                    val x0 = at(i, from, 0).toFloat(); val y0 = at(i, from, 1).toFloat()
                    val x1 = at(i, to, 0).toFloat(); val y1 = at(i, to, 1).toFloat()
                    out.segment(x0, y0, x1, y1, width, r, g, b, a)
                    out.cap(x0, y0, width, r, g, b, a)
                    out.cap(x1, y1, width, r, g, b, a)
                }
                kk++
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 十字爆闪

internal const val BURST_DURATION = 0.6
internal const val MAX_BURSTS = 14
private const val SWEEP_STEP = 0.07

internal class LBurstTrigger(val lineIndex: Int, val glyphIndex: Int, val time: Double, val size: Double, val dy: Double, var color: Rgb = L_WHITE)

/** 按光位的 burst 规则挑出引爆的字与时刻（按种子确定）。glyphs：每行可见字的（序号、点亮时刻）。 */
internal fun planBursts(spec: BurstSpec, glyphs: List<List<Pair<Int, Double>>>, seed: String): List<LBurstTrigger> {
    val out = ArrayList<LBurstTrigger>()
    glyphs.forEachIndexed { lineIndex, line ->
        if (lineIndex < spec.offset || (lineIndex - spec.offset) % max(1, spec.every) != 0) return@forEachIndexed
        val rng = FxRng(fxHash("$seed:burst:$lineIndex"))
        val chosen = line.filter { rng.next() < spec.density }.toMutableList()
        if (chosen.isEmpty() && line.isNotEmpty()) chosen += line[floor(rng.next() * line.size).toInt().coerceIn(0, line.size - 1)]
        val sweepStart = line.firstOrNull()?.second ?: 0.0
        chosen.forEachIndexed { order, g ->
            out += LBurstTrigger(lineIndex, g.first, if (spec.sweep) sweepStart + order * SWEEP_STEP else g.second, 0.7 + rng.next() * 0.6, (rng.next() - 0.5) * 0.9)
        }
    }
    return out.sortedBy { it.time }
}

/** 一个小十字给光场的提亮（多个叠加时由调用方封顶）。 */
internal fun burstLightBoost(age: Double) = if (age < 0) 0.0 else 0.18 * exp(-age / 0.1)

private fun easeOutExpo(v: Double): Double { val t = v.coerceIn(0.0, 1.0); return if (t >= 1) 1.0 else 1 - 2.0.pow(-10 * t) }

/** 画一个小十字：竖向光柱先冲出来，横向稍后，中心一闪，外面扩开一圈。 */
internal fun drawBurst(age: Double, x: Double, y: Double, len: Double, color: Rgb, out: LQuads) {
    if (age < 0 || age > BURST_DURATION) return
    val core = mixRgb(color, L_WHITE, 0.75)
    val envelope = (age / 0.03).coerceIn(0.0, 1.0) * exp(-max(0.0, age - 0.03) / 0.16)
    val spread = 1 + age * 2
    val fx = x.toFloat()
    val gr = color[0].toFloat(); val gg = color[1].toFloat(); val gb = color[2].toFloat()
    val cr = core[0].toFloat(); val cg = core[1].toFloat(); val cb = core[2].toFloat()
    // 叠放：光圈、竖柔光、横柔光、竖芯、横芯、闪点（与上游精灵的先后一致）。
    val ring = easeOutCubicD(age / 0.4)
    val ringSize = (len * 0.9 * ring).toFloat()
    val cy = (y - len * 0.42).toFloat()
    out.quad(fx, cy, ringSize, ringSize, .5f, .5f, 0f, LAtlas.BOKEH, gr, gg, gb, (0.35 * (1 - ring) * (age / 0.03).coerceIn(0.0, 1.0)).toFloat())
    val vLen = max(1.0, len * easeOutExpo(age / 0.08)).toFloat()
    val vy = (y - len * 0.2).toFloat()
    val hLen = max(1.0, len * 0.62 * easeOutExpo((age - 0.02) / 0.1)).toFloat()
    val hAlpha = envelope * ((age - 0.02) / 0.03).coerceIn(0.0, 1.0)
    out.quad(fx, vy, vLen, (len * 0.1 * spread).toFloat(), .5f, .5f, (PI / 2).toFloat(), LAtlas.STREAK, gr, gg, gb, (0.6 * envelope).toFloat())
    out.quad(fx, cy, hLen, (len * 0.09 * spread).toFloat(), .5f, .5f, 0f, LAtlas.STREAK, gr, gg, gb, (0.55 * hAlpha).toFloat())
    out.quad(fx, vy, vLen, (len * 0.02 * spread).toFloat(), .5f, .5f, (PI / 2).toFloat(), LAtlas.STREAK, cr, cg, cb, envelope.toFloat())
    out.quad(fx, cy, hLen, (len * 0.018 * spread).toFloat(), .5f, .5f, 0f, LAtlas.STREAK, cr, cg, cb, (0.95 * hAlpha).toFloat())
    val flashSize = (len * (0.35 + age * 0.8)).toFloat()
    out.quad(fx, cy, flashSize, flashSize, .5f, .5f, 0f, LAtlas.DOT, cr, cg, cb, exp(-age / 0.07).toFloat())
}

// ---------------------------------------------------------------------------------------------
// 画框：四角括号、两侧对位十字、上沿对焦虚线（不跟运镜）

internal fun drawLumiereOverlay(width: Double, height: Double, padX: Double, padTop: Double, padBottom: Double, dp: Double, color: Rgb, out: LQuads) {
    val unit = min(width, height)
    val arm = unit * 0.045
    val line = max(1.2 * dp, unit / 600).toFloat()
    val r = color[0].toFloat(); val g = color[1].toFloat(); val b = color[2].toFloat()
    fun seg(x0: Double, y0: Double, x1: Double, y1: Double, a: Double) = out.segment(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), line, r, g, b, a.toFloat())
    val alpha = 0.5
    for ((x, y, sx, sy) in listOf(
        doubleArrayOf(padX, padTop, 1.0, 1.0), doubleArrayOf(width - padX, padTop, -1.0, 1.0),
        doubleArrayOf(width - padX, height - padBottom, -1.0, -1.0), doubleArrayOf(padX, height - padBottom, 1.0, -1.0),
    )) {
        seg(x, y + sy * arm, x, y, alpha)
        seg(x, y, x + sx * arm, y, alpha)
    }
    val mark = unit * 0.012
    val midY = (padTop + height - padBottom) / 2
    for (x in doubleArrayOf(padX, width - padX)) {
        val steps = 24
        for (i in 0 until steps) {
            val a0 = PI * 2 * i / steps
            val a1 = PI * 2 * (i + 1) / steps
            seg(x + cos(a0) * mark * 0.6, midY + sin(a0) * mark * 0.6, x + cos(a1) * mark * 0.6, midY + sin(a1) * mark * 0.6, alpha * 0.8)
        }
        seg(x - mark, midY, x + mark, midY, alpha * 0.8)
        seg(x, midY - mark, x, midY + mark, alpha * 0.8)
    }
    for (side in intArrayOf(-1, 1)) for (k in 0 until 4) {
        val x = width / 2 + side * (unit * 0.1 + k * unit * 0.018)
        seg(x, padTop, x + side * unit * 0.009, padTop, alpha * 0.55)
    }
}
