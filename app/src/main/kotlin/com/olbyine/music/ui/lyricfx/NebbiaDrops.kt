// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的玻璃水滴（nebbiaDrops.ts / nebbiaDropSpring.ts）：车窗上散着大大小小的水珠，车一颠就跟着晃，
// 大的会被震落，淌下一道水痕；水珠的晃动按大小分几档弹簧算。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val SPRING_RADII = floatArrayOf(1.5f, 3f, 5f, 8f)
private val SPRING_FREQ = floatArrayOf(11f, 8f, 5.5f, 3.6f)
private const val ZETA = .18f
private const val GLASS = .35f
private const val GAIN = 3f
private const val PIN_R = 2.5f
private const val FREE_R = 6f
private const val SPRING_STEP = 1.0 / 480

internal class NebbiaDropSpring {
    private val u = Array(SPRING_RADII.size) { FloatArray(2) }
    private val v = Array(SPRING_RADII.size) { FloatArray(2) }
    private var last = -1.0
    private val g0 = FloatArray(2); private val g1 = FloatArray(2); private val g2 = FloatArray(2)

    fun step(now: Double, frozen: Boolean, shakeAt: (Double, FloatArray) -> Unit) {
        val from = last
        last = now
        if (frozen || from < 0 || now <= from) return
        var t = max(from, now - .1)
        while (t < now) {
            val h = min(SPRING_STEP, now - t).toFloat()
            shakeAt(t - SPRING_STEP, g0); shakeAt(t, g1); shakeAt(t + SPRING_STEP, g2)
            for (axis in 0..1) {
                val acc = (-GAIN * GLASS * (g2[axis] - 2 * g1[axis] + g0[axis]) / (SPRING_STEP * SPRING_STEP)).toFloat()
                for (i in SPRING_RADII.indices) {
                    val w = SPRING_FREQ[i] * PI.toFloat() * 2
                    val a = acc - 2 * ZETA * w * v[i][axis] - w * w * u[i][axis]
                    v[i][axis] += a * h
                    u[i][axis] += v[i][axis] * h
                }
            }
            t += h
        }
    }

    /** 半径为 r 的水珠此刻的偏移和拉伸：[dx, dy, stretch]。 */
    fun offset(r: Float, out: FloatArray) {
        var i = 0
        while (i < SPRING_RADII.size - 2 && r > SPRING_RADII[i + 1]) i++
        val f = nClamp((r - SPRING_RADII[i]) / (SPRING_RADII[i + 1] - SPRING_RADII[i]))
        val free = nClamp((r - PIN_R) / (FREE_R - PIN_R))
        val dx = (u[i][0] + (u[i + 1][0] - u[i][0]) * f) * free
        val dy = (u[i][1] + (u[i + 1][1] - u[i][1]) * f) * free
        out[0] = dx; out[1] = dy
        out[2] = nClamp((abs(dy) - abs(dx) * .5f) / max(r, 1f) * .12f, -.25f, .35f)
    }
}

internal class NebbiaTrail(val x: Float, val y0: Float, var y1: Float, val w: Float, var end: Double?, val seed: Float)
internal class NebbiaSmear(val x: Float, val y: Float, val w: Float, var ax: Float, var ay: Float, var bx: Float, var by: Float, var end: Double?, var gone: Boolean = false)

private class Fall(val t0: Double, val y0: Float, val len: Float, val dur: Float, val trail: NebbiaTrail)
private class FieldDrop(var x: Float, var y: Float, val hx: Float, val hy: Float, val w: Float, val h: Float, val phase: Float, var fall: Fall? = null, var smear: NebbiaSmear? = null)

private const val SMEAR_MIN = .6f
private const val SMEAR_REST = .3f

internal fun windDrift(dy: Float, busSpeed: Float) = -dy * NebbiaFixed.WIND * busSpeed

internal class NebbiaGlassMotion {
    /** 每帧的水珠实例：x, y, w, h, size, alpha（6 个一组）。 */
    val drops = FloatList(1024)
    val trails = ArrayList<NebbiaTrail>()
    val smears = ArrayList<NebbiaSmear>()
    private var fieldDrops = ArrayList<FieldDrop>()
    private val bumps = ArrayDeque<DoubleArray>() // [t, a]
    private var nextBump = 0.0
    private val rng = FxRng(777)
    private var now = 0.0
    private var h = 0f
    private var lastTrigger = Double.NEGATIVE_INFINITY
    private val spring = NebbiaDropSpring()
    private val off = FloatArray(3)
    var bump = 1f

    fun buildField(w: Float, hh: Float) {
        val rnd = FxRng(4242)
        fun r() = rnd.next().toFloat()
        val n = (w * hh / 2200 * NebbiaFixed.FIELD_DROPS).roundToInt()
        fieldDrops = ArrayList(n)
        repeat(n) {
            val big = r() < .12f
            val dw = if (big) 40 + r() * 34 else 14 + r().pow(1.4f) * 22
            val sp = r() * .25f
            val x = r() * w; val y = hh * (1 - r().pow(1.25f))
            fieldDrops += FieldDrop(x, y, x, y, dw * (1 + sp * .5f), dw * (1 + sp), r() * 6.28f)
        }
        trails.clear(); smears.clear()
        h = hh
    }

    fun beginFrame(now: Double, paused: Boolean, randomBumps: Boolean = true) {
        this.now = now
        drops.clear()
        spring.step(now, paused, ::shakeAt)
        if (paused || !randomBumps || bump <= 0 || NebbiaFixed.BUMP_RATE <= 0) return
        if (now > nextBump) {
            if (nextBump > 0) trigger(now, .5f + rng.next().toFloat() * .7f)
            nextBump = now + (3 + rng.next() * 9) / NebbiaFixed.BUMP_RATE
        }
    }

    fun trigger(now: Double, a: Float) {
        bumps.addLast(doubleArrayOf(now, a.toDouble()))
        while (bumps.isNotEmpty() && now - bumps.first()[0] > 3) bumps.removeFirst()
        val fallShare = nClamp(((now - lastTrigger) / 7.5).toFloat())
        lastTrigger = now
        for (d in fieldDrops) {
            if (d.fall != null || d.w < 26) continue
            if (rng.next() < NebbiaFixed.BUMP_FALL * a * fallShare * (d.w - 24) / 45) {
                d.smear?.let { if (it.end == null) it.end = now }
                d.smear = null
                val trail = NebbiaTrail(d.x, d.y - d.h * .05f, d.y, d.w, null, rng.next().toFloat() * 100)
                d.fall = Fall(now + rng.next() * .12, d.y, (30 + rng.next().toFloat() * 150) * d.w / 50, 1 + rng.next().toFloat() * 2.2f, trail)
                trails += trail
            }
        }
    }

    fun shake(out: FloatArray) = shakeAt(now, out)

    private fun shakeAt(t: Double, out: FloatArray) {
        var x = 0.0; var y = 0.0
        for (b in bumps) {
            val dt = t - b[0]
            if (dt < 0) continue
            val k = b[1] * bump
            y += k * 7 * exp(-dt * 4.5) * sin(dt * PI * 2 * 3.8)
            x += k * 2 * exp(-dt * 5.5) * sin(dt * PI * 2 * 2.7 + 1.2) * (1 - exp(-dt * 60))
        }
        out[0] = x.toFloat(); out[1] = y.toFloat()
    }

    fun wobble(phase: Float): Float {
        var w = 0.0
        for (b in bumps) {
            val dt = now - b[0]
            if (dt >= 0) w += b[1] * bump * .07 * exp(-dt * 3.2) * sin(dt * PI * 2 * 7 + phase)
        }
        return w.toFloat()
    }

    fun put(x: Float, y: Float, r: Float, alpha: Float, sx: Float = 1f, sy: Float = 1f) {
        if (r < .5f || alpha <= .01f) return
        spring.offset(r, off)
        val wb = wobble(x * .05f + y * .03f) - off[2]
        val w = r * 8 * sx * (1 + wb); val hh = r * 8 * sy * (1 - wb)
        drops.add(x + off[0], y + off[1], w, hh, w / 100, min(1f, alpha))
    }

    fun fieldInstances(out: FloatList, busSpeed: Float): FloatList {
        out.clear()
        val pi6 = (6 * PI).toFloat()
        for (d in fieldDrops) {
            var x = d.x; var y = d.y; var stretch = 0f
            val f = d.fall
            if (f != null) {
                val tr = f.trail; val u = nClamp(((now - f.t0) / f.dur).toFloat())
                y = f.y0 + f.len * (u - sin(u * pi6) / pi6)
                x = tr.x + sin(y * .07f + tr.seed) * 1.4f + sin(y * .021f + tr.seed * 2) * 2.2f + windDrift(y - tr.y0, busSpeed)
                stretch = .4f * (1 - cos(u * pi6)) * (if (u < 1) 1 else 0)
                tr.y1 = y
                if (u >= 1) {
                    tr.end = now
                    d.fall = null
                    if (y - d.h / 8 > h) { d.x = d.hx; d.y = d.hy } else { d.x = x; d.y = y }
                }
            }
            spring.offset(d.w / 8, off)
            if (d.fall == null) trackSmear(d, off[0], off[1])
            val wb = wobble(d.phase) - off[2]
            out.add(x + off[0], y + off[1], d.w * (1 + wb), d.h * (1 - wb + stretch), d.w / 100, 1f)
        }
        return out
    }

    private fun trackSmear(d: FieldDrop, dx: Float, dy: Float) {
        val far = hypot(dx, dy)
        var m = d.smear
        if (far < SMEAR_REST) {
            if (m != null && m.end == null) m.end = now
            return
        }
        if (m?.gone == true) m = null
        if (m == null) {
            if (far < SMEAR_MIN) return
            m = NebbiaSmear(d.x, d.y, d.w, 0f, 0f, 0f, 0f, null)
            d.smear = m
            smears += m
        }
        m.end = null
        if (dy < m.ay) { m.ax = dx; m.ay = dy }
        if (dy > m.by) { m.bx = dx; m.by = dy }
    }
}
