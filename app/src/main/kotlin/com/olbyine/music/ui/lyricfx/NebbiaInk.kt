// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的笔迹（nebbiaInk.ts）与手指擦除（nebbiaWipe.ts）：字按笔顺一笔笔划开雾，笔画末端挂水珠、往下淌；
// 「抹去」时两根手指来回擦过整句。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// 擦除

internal class WipeStreak(val pts: List<FloatArray>, val w: Float, val a: Float, val b: Float, val box: FloatArray)
internal class WipeBead(val x: Float, val y: Float, val r: Float)
internal class NebbiaWipe(val streaks: List<WipeStreak>, val beads: List<WipeBead>, val dur: Float)

internal fun buildWipe(line: LaidLine, idx: Int): NebbiaWipe? {
    val rnd = FxRng(((idx * 4241 + 77).toLong() and 0xffffffffL).toInt())
    val rect = lineRect(line) ?: return null
    val x0 = rect[0]; val x1 = rect[1]; val y0 = rect[2]; val y1 = rect[3]; val s = rect[4]
    fun r() = rnd.next().toFloat()
    val fw = max(14f, s * .28f); val n = 2; val gap = fw * .8f
    val handW = gap + fw; val cy = (y0 + y1) / 2; val pad = s * .3f
    val fingerW = floatArrayOf(fw * (.92f + r() * .08f), 0f); val fingerL = floatArrayOf(.88f + r() * .04f, 1f)
    fingerW[1] = fw * (.97f + r() * .08f)
    val bowDir = if (r() < .5f) 1f else -1f
    val phase = r() * PI.toFloat() * 2
    val swing = .45f + r() * .15f
    val len = (y1 - y0) + pad * 2; val slant = sin(swing) * len * .5f; val xs = x0 - pad - slant; val xe = x1 + pad + slant
    val rubs = max(6, ceil((xe - xs) / (handW * .5f)).toInt())
    val streaks = ArrayList<WipeStreak>()
    for (k in 0 until rubs) {
        val hx = xs + (xe - xs) * (k + .5f) / rubs; val down = if (k % 2 == 0) 1f else -1f; val pair = k / 2
        val ang = swing * sin(phase + pair * .5f) + (r() - .5f) * .06f; val ca = cos(ang); val sa = sin(ang)
        val l = len * (.95f + r() * .1f); val bow = bowDir * s * (.08f + r() * .03f)
        val a = k / rubs.toFloat() * .96f; val b = min(1f, (k + 1) / rubs.toFloat() * .96f + .04f)
        for (f in 0 until n) {
            val off = (f - (n - 1) / 2f) * gap; val fwk = fingerW[f]; val lenK = fingerL[f]
            val pts = ArrayList<FloatArray>(13)
            for (i in 0..12) {
                val t = i / 12f; val u = 2 * t - 1; val v = down * (t - .5f) * l * lenK; val w = off + bow * (1 - u * u)
                pts += floatArrayOf(hx + sa * v + ca * w, cy + ca * v - sa * w)
            }
            val rr = fwk * .7f
            streaks += WipeStreak(pts, fwk, a, b, floatArrayOf(
                pts.minOf { it[0] } - rr, pts.minOf { it[1] } - rr, pts.maxOf { it[0] } + rr, pts.maxOf { it[1] } + rr,
            ))
        }
    }
    val beads = ArrayList<WipeBead>()
    for (st in streaks.takeLast(n)) {
        val e = st.pts.last()
        beads += WipeBead(e[0], e[1], st.w * .22f + 1.5f * r())
        if (r() < .6f) beads += WipeBead(e[0] - (st.pts[1][0] - st.pts[0][0]) * .6f + (r() - .5f) * st.w * .6f, e[1] - (st.pts[1][1] - st.pts[0][1]) * .6f, 1.5f + r() * 2.5f)
    }
    return NebbiaWipe(streaks, beads, min(.08f * rubs, 1.6f))
}

internal fun streakProgress(st: WipeStreak, ue: Float) = nClamp((ue - st.a) / (st.b - st.a))

internal fun isSwept(wipe: NebbiaWipe, ue: Float, x: Float, y: Float): Boolean = wipe.streaks.any { st ->
    val lp = streakProgress(st, ue)
    if (lp <= 0f) return@any false
    val bx = st.box
    if (x < bx[0] || x > bx[2] || y < bx[1] || y > bx[3]) return@any false
    val pts = st.pts; val last = lp * (pts.size - 1); val rr = st.w * .7f; val r2 = rr * rr
    var i = 0
    while (i < last) {
        val ax = pts[i][0]; val ay = pts[i][1]; val b = pts[i + 1]; val f = min(1f, last - i)
        val dx = (b[0] - ax) * f; val dy = (b[1] - ay) * f
        val d2 = dx * dx + dy * dy
        val t = nClamp(((x - ax) * dx + (y - ay) * dy) / (if (d2 == 0f) 1f else d2))
        val ex = x - ax - dx * t; val ey = y - ay - dy * t
        if (ex * ex + ey * ey < r2) return@any true
        i++
    }
    false
}

// ---------------------------------------------------------------------------------------------
// 笔迹

internal class InkContext(
    val ctx: NebbiaSegments,
    val motion: NebbiaGlassMotion,
    val strokeWidth: Float,
    val writeSpeed: Float,
    val busSpeed: Float,
    val sweeps: FloatList?,
    /** 凝露 / 融雪：已经写过的笔画（每 0.05 秒记一次），把冷凝水珠、雪化的水吸掉。 */
    val wet: FloatList? = null,
    /** 融雪：写字留下的水珠慢慢结冰（每颗 6 个数：x, y, r, 冻了多少, 转角, 透明度），k = H / 1000。 */
    val ice: FloatList? = null,
    val iceK: Float = 1f,
)

/** 简单的可增长浮点表（上游的 number[]）。 */
internal class FloatList(cap: Int = 256) {
    var a = FloatArray(cap); private set
    var size = 0; private set
    fun clear() { size = 0 }
    fun add(v: Float) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
    fun add(vararg vs: Float) { for (v in vs) add(v) }
    operator fun get(i: Int) = a[i]
}

internal fun strokeTrail(ctx: NebbiaSegments, x: Float, y0: Float, y1: Float, width: Float, v: Float, seed: Float, wob: (Float) -> Float) {
    if (y1 - y0 < 2) return
    var y = y0
    while (y < y1) {
        val ye = min(y1, y + 5)
        val along = (y - y0) / max(1f, y1 - y0)
        val w = width * (.72f + .28f * along) * (.85f + .3f * (.5f + .5f * sin(y * .19f + seed * 3)))
        ctx.moveTo(x + wob(y), y)
        ctx.lineTo(x + wob(ye), ye)
        ctx.stroke(w, v)
        y += 4
    }
}

private fun partialPath(p: NebbiaSegments, st: GlyphStroke, l: Float) {
    val pts = st.pts; val cum = st.cum
    p.moveTo(pts[0][0], pts[0][1])
    for (i in 1 until pts.size) {
        if (cum[i] >= l) {
            val k = (l - cum[i - 1]) / max(1e-6f, cum[i] - cum[i - 1])
            p.lineTo(pts[i - 1][0] + (pts[i][0] - pts[i - 1][0]) * k, pts[i - 1][1] + (pts[i][1] - pts[i - 1][1]) * k)
            return
        }
        p.lineTo(pts[i][0], pts[i][1])
    }
}

private fun toScreen(c: LaidChar, u: Float, v: Float, out: FloatArray = FloatArray(2)): FloatArray {
    val cs = cos(c.rot); val sn = sin(c.rot); val lx = (u - .5f) * c.s; val ly = (v - .5f) * c.s
    out[0] = c.x + cs * lx - sn * ly; out[1] = c.y + sn * lx + cs * ly
    return out
}

private const val PEN_TAIL = 24f

private fun pushPen(pens: FloatList, c: LaidChar, st: GlyphStroke, drawn: Float, width: Float) {
    val u = pointAt(st, drawn); val v = pointAt(st, max(0f, drawn - PEN_TAIL / c.s))
    val p1 = toScreen(c, u[0], u[1]); val p0 = toScreen(c, v[0], v[1])
    pens.add(p0[0], p0[1], p1[0], p1[1], width * c.s)
}

private fun pushWet(wet: FloatList, c: LaidChar, st: GlyphStroke, drawn: Float, width: Float) {
    val pts = st.pts; val cum = st.cum
    val a = toScreen(c, pts[0][0], pts[0][1])
    var x0 = a[0]; var y0 = a[1]
    var i = 1
    while (i < pts.size && cum[i - 1] < drawn) {
        val q = if (cum[i] > drawn) pointAt(st, drawn) else pts[i]
        val b = toScreen(c, q[0], q[1])
        wet.add(x0, y0, b[0], b[1], width * c.s)
        x0 = b[0]; y0 = b[1]
        i++
    }
}

private fun drawDrip(ink: InkContext, c: LaidChar, st: GlyphStroke, d: Drip, age: Float, width: Float, clarity: Float, beadV: Float, alive: ((Float, Float) -> Float)?) {
    var bx = 0f; var by = -1e9f
    val tmp = FloatArray(2)
    for (q in st.pts) { toScreen(c, q[0], q[1], tmp); if (tmp[1] > by) { bx = tmp[0]; by = tmp[1] } }
    by += width * c.s * .35f
    val pi6 = (6 * PI).toFloat()
    val u = nClamp(age / d.dur); val f = u - sin(u * pi6) / pi6
    val dist = d.len * f; val r = d.r * (1 - .35f * u)
    val wob = { y: Float -> sin(y * .07f + d.seed) * 1.6f + sin(y * .023f + d.seed * 2) * 2.5f + windDrift(y, ink.busSpeed) }
    if (dist > 1 && clarity > .002f) strokeTrail(ink.ctx, bx, by, by + dist, r * 1.5f, clarity * .95f, d.seed) { y -> wob(y - by) }
    if (beadV <= .002f) return
    val speed = 1 - cos(u * pi6)
    var y = 14 + (d.seed % 7) * 2
    while (y < dist - r * 2) {
        val x = bx + wob(y); val v = if (alive != null) beadV * alive(x, by + y) else beadV
        if (v > .002f) ink.motion.put(x, by + y, r * (.3f + .2f * (((y + d.seed) * .37f) % 1)), v)
        y += 18 + ((y * 7 + d.seed * 13) % 11)
    }
    val ex = bx + wob(dist); val ey = by + dist + r * .3f; val ev = if (alive != null) beadV * alive(ex, ey) else beadV
    if (ev > .002f) putInkBead(ink, ex, ey, r, ev, if (u < 1) -1f else age - d.dur, d.seed + .5f, 1f, 1 + .35f * speed * (if (u < 1) 1 else 0))
    if (ink.sweeps != null && u < 1 && dist > 1 && beadV > .3f) {
        val ya = max(0f, dist - r * 3)
        ink.sweeps.add(bx + wob(ya), by + ya, bx + wob(dist), by + dist + r * .3f, r * 2.4f)
    }
}

internal fun drawChar(ink: InkContext, c: LaidChar, t: Float, clarityIn: Float, beadIn: Float = clarityIn, alive: ((Float, Float) -> Float)? = null) {
    val g = c.glyph ?: return
    val fadeIn = c.appearDur > 0
    if (t < (if (fadeIn) c.t else c.wt)) return
    val ctx = ink.ctx
    var clarity = clarityIn; var beadV = beadIn
    if (fadeIn) { val a = nSmooth(nClamp((t - c.t) / c.appearDur)); clarity *= a; beadV *= a }
    val wd = c.wd
    val gap = min(.06f / ink.writeSpeed, wd * .08f)
    val inkTime = wd - gap * (g.strokes.size - 1)
    var local = t - (if (fadeIn) c.t else c.wt)
    val k = NEBBIA_MASK_SCALE; val cs = cos(c.rot); val sn = sin(c.rot)
    ctx.setTransform(cs * c.s * k, sn * c.s * k, -sn * c.s * k, cs * c.s * k, (c.x - c.s / 2 * (cs - sn)) * k, (c.y - c.s / 2 * (sn + cs)) * k)
    val thin = nClamp(sqrt(9f / g.strokes.size), .55f, 1f)
    val width = max(ink.strokeWidth * thin, .6f / (NEBBIA_MASK_SCALE * c.s))
    val drips = ArrayList<Triple<GlyphStroke, Drip, Float>>()
    val tmp = FloatArray(2)
    g.strokes.forEachIndexed { si, st ->
        val dur = if (fadeIn) 0f else inkTime * st.len / g.total
        if (local <= 0) return@forEachIndexed
        val p = if (dur > 0) nClamp(local / dur) else 1f
        val drawn = (p * .4f + nSmooth(p) * .6f) * st.len
        if (clarity > .002f) { partialPath(ctx, st, drawn); ctx.stroke(width, clarity) }
        if (ink.sweeps != null && !fadeIn && p > 0 && p < 1) pushPen(ink.sweeps, c, st, drawn, width)
        if (ink.wet != null && !fadeIn && drawn > 0 && beadV > .3f) pushWet(ink.wet, c, st, drawn, width)
        if (!fadeIn) {
            for (b in c.beads[si]) {
                if (b.s > drawn) break
                val off = width / 2 + (b.r * .7f + b.j * 1.5f) / c.s
                toScreen(c, b.x + b.nx * off, b.y + b.ny * off, tmp)
                val bv = if (alive != null && beadV > .002f) beadV * alive(tmp[0], tmp[1]) else beadV
                if (bv <= .002f) continue
                putInkBead(ink, tmp[0], tmp[1], b.r * (.55f + .45f * bv), bv, if (p >= 1) local - dur else -1f, b.x * 131.7f + b.y * 71.3f + si, 1 + b.j * .25f, 1 + (1 - b.j) * .3f)
            }
            if (NebbiaFixed.END_BEAD > 0 && drawn > 0 && c.s >= NebbiaFixed.END_BEAD_MIN) {
                val e = c.ends[si]
                val u = pointAt(st, drawn); val v = pointAt(st, max(0f, drawn - 2 / c.s))
                var dx = u[0] - v[0]; var dy = u[1] - v[1]
                val dl = hypot(dx, dy).let { if (it == 0f) 1f else it }
                dx /= dl; dy /= dl
                val r = c.s * (.031f + .018f * e.h) * NebbiaFixed.END_BEAD * (.5f + .5f * nSmooth(p))
                toScreen(c, u[0] + (dx * r * .35f) / c.s, u[1] + (dy * r * .35f + r * .15f) / c.s, tmp)
                val ev = if (alive != null && beadV > .002f) beadV * alive(tmp[0], tmp[1]) else beadV
                if (ev > .002f) putInkBead(ink, tmp[0], tmp[1], r * (.6f + .4f * ev), ev, if (p >= 1) local - dur else -1f, c.x * 3.1f + c.y * 5.7f + si * 11, 1f, 1.12f + e.j * .12f)
            }
            val d = c.drips[si]
            if (d != null && p >= 1 && local - dur > d.delay) drips += Triple(st, d, local - dur - d.delay)
        }
        local -= dur + (if (fadeIn) 0f else gap)
    }
    ctx.setTransform(NEBBIA_MASK_SCALE, 0f, 0f, NEBBIA_MASK_SCALE, 0f, 0f)
    for ((st, d, age) in drips) drawDrip(ink, c, st, d, age, width, clarity, beadV, alive)
    ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
}

@Suppress("unused")
private fun unusedFloor(v: Float) = floor(v)
