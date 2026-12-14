// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的场景：排一首歌（nebbiaScene.ts）、哈气白气（nebbiaBreath.ts）、写字留下的水珠（nebbiaInkIce.ts 的非结冰部分）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal class Bead(val s: Float, val x: Float, val y: Float, val nx: Float, val ny: Float, val r: Float, val j: Float)
internal class Drip(val delay: Float, val len: Float, val dur: Float, val r: Float, val seed: Float)
internal class StrokeEnd(val h: Float, val j: Float)

internal class LaidChar(
    src: NebbiaChar,
    val x: Float, val y: Float, val s: Float, val rot: Float,
) : NebbiaChar(src.ch, src.t, src.d) {
    /** 手写变形后的字形；空格、画不出来的字没有。 */
    var glyph: Glyph? = null
    var beads: List<List<Bead>> = emptyList()
    var drips: List<Drip?> = emptyList()
    var ends: List<StrokeEnd> = emptyList()
    /** 慢慢显现用几秒；0 = 手指书写。 */
    var appearDur = 0f
    /** 手指书写的开始时刻和用时。 */
    var wt = src.t
    var wd = 0f
}

internal class LaidLine(
    val chars: List<LaidChar>,
    val t: Float, val end: Float, val next: Float,
    /** "fog" 或 "fingers"。 */
    val mode: String,
    var fogAt: Float,
) {
    var yieldAt = Float.POSITIVE_INFINITY
    var wipeBuilt = false
    var wipe: NebbiaWipe? = null
    var breathAt = Float.POSITIVE_INFINITY
    var breathUntil = Float.POSITIVE_INFINITY
    var breathDur = NebbiaFixed.BREATH_SPREAD
    var appearBreathAt = Float.POSITIVE_INFINITY
    var appearBreathUntil = Float.POSITIVE_INFINITY
    var breathBuilt = false
    var breath: NebbiaBreath? = null
}

private fun rngOf(seed: Int): () -> Float { val r = FxRng(seed); return { r.next().toFloat() } }

private fun lineModeOf(fade: List<String>, idx: Int, seed: Int): String =
    if (fade.size == 1) fade[0] else if (FxRng(seed + idx * 977 + 3).next() < .5) "fog" else "fingers"

internal fun fogStartOf(end: Float, next: Float, hold: Float) = min(next, end + 6) + hold

private const val LINGER_MAX = 16f
private const val LINGER_LINES = 3

private fun decorate(c: LaidChar, base: Glyph, rnd: () -> Float, warp: Float) {
    val g = warpGlyph(base, rngOf(floor(rnd() * 1e9f).toInt()), warp)
    c.glyph = g
    val tmp = FloatArray(4)
    c.beads = g.strokes.map { st ->
        val out = ArrayList<Bead>(); val step = 7 / c.s
        var s = step * rnd()
        while (s < st.len) {
            if (rnd() <= NebbiaFixed.BEADS) {
                pointAt(st, s, tmp); val side = if (rnd() < .5f) -1 else 1
                out += Bead(s, tmp[0], tmp[1], tmp[2] * side, tmp[3] * side, 1.6f + rnd().pow(2.2f) * 3.6f, rnd())
            }
            s += step * (.5f + rnd())
        }
        out
    }
    c.drips = g.strokes.map {
        if (rnd() < NebbiaFixed.DRIP * .22f) Drip(.3f + rnd() * 1.6f, 30 + rnd() * 130, 2 + rnd() * 3.5f, 3.2f + rnd() * 2.6f, rnd() * 100) else null
    }
    c.ends = g.strokes.map { StrokeEnd(rnd(), rnd()) }
}

internal fun naturalWriteTime(g: Glyph, speed: Float) = (g.total * .28f + (g.strokes.size - 1) * .06f) / speed

private fun scheduleWrite(cs: List<LaidChar>, nat: FloatArray, k: Float, starts: FloatArray?): Float {
    var end = Float.NEGATIVE_INFINITY
    for (i in cs.indices) { val t0 = max(cs[i].t, end); end = t0 + nat[i] * k; starts?.set(i, t0) }
    return end
}

private fun applyAppear(line: LaidLine, tuning: NebbiaTuning, idx: Int, seed: Int) {
    val kinds = tuning.appear.filter { it != "fade" }
    val canFade = "fade" in tuning.appear
    val kind = if (kinds.isNotEmpty()) kinds[(FxRng(seed + idx * 613 + 11).next() * kinds.size).toInt().coerceIn(0, kinds.size - 1)] else null
    val cs = line.chars.filter { it.glyph != null }
    val nat = FloatArray(cs.size) { naturalWriteTime(cs[it].glyph!!, tuning.writeSpeed) }
    val until = max(line.next, line.end)
    var k = 1f
    if (scheduleWrite(cs, nat, 1f, null) > until) {
        var lo = .3f; var hi = 1f
        repeat(14) { val m = (lo + hi) / 2; if (scheduleWrite(cs, nat, m, null) > until) hi = m else lo = m }
        k = lo
    }
    val starts = FloatArray(cs.size)
    val planEnd = scheduleWrite(cs, nat, k, starts)
    val fade = kind == null || (canFade && cs.isNotEmpty() && planEnd > until + 1e-3f)
    cs.forEachIndexed { i, c -> c.wt = starts[i]; c.wd = nat[i] * k }
    if (kind == "breath" && !fade && cs.isNotEmpty()) {
        line.appearBreathAt = cs[0].wt - NebbiaFixed.BREATH_SPREAD - .3f
        line.appearBreathUntil = line.end + NebbiaFixed.BREATH_HOLD
    }
    for (c in line.chars) c.appearDur = if (fade) nClamp(c.d * 3, .35f, 1.2f) else 0f
}

private fun alignCredits(laid: List<LaidLine>, source: List<NebbiaSourceLine>) {
    val ti = source.indexOfFirst { it.credits == "title" }; val ai = source.indexOfFirst { it.credits == "artist" }
    if (ti < 0 || ai < 0) return
    val last = laid[ti].chars.lastOrNull { it.glyph != null } ?: return
    val first = laid[ai].chars.firstOrNull { it.glyph != null }
    val shift = if (first != null) max(0f, last.wt + last.wd + .4f - first.wt) else 0f
    for (c in laid[ai].chars) c.wt += shift
}

/** 一句的外框：[x0, x1, y0, y1, 最大字号]；没有画得出的字时 null。 */
internal fun lineRect(line: LaidLine): FloatArray? {
    var x0 = Float.POSITIVE_INFINITY; var x1 = Float.NEGATIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY; var s = 0f
    for (c in line.chars) if (c.glyph != null) {
        x0 = min(x0, c.x - c.s / 2); x1 = max(x1, c.x + c.s / 2); y0 = min(y0, c.y - c.s / 2); y1 = max(y1, c.y + c.s / 2); s = max(s, c.s)
    }
    return if (x0.isFinite()) floatArrayOf(x0, x1, y0, y1, s) else null
}

/** 排一首歌。 */
internal fun buildNebbiaScene(
    source: List<NebbiaSourceLine>, glyphs: NebbiaGlyphCache, tuning: NebbiaTuning,
    w: Float, h: Float, fontScale: Float, seed: String,
): List<LaidLine> {
    val seedHash = fxHash(seed)
    val modes = source.mapIndexed { i, l -> if (l.credits != null) "fog" else lineModeOf(tuning.fade, i, seedHash) }
    fun fadeOf(i: Int) = tuning.refog + (if (modes[i] == "fog") 0f else 2.5f)
    val creditsAt = source.firstOrNull { it.credits != null }?.t ?: Float.POSITIVE_INFINITY
    fun beforeCredits(i: Int) = max(source[i].end + .5f, creditsAt - fadeOf(i) * .6f)
    fun fogAt(i: Int) = if (source[i].credits != null) Float.POSITIVE_INFINITY else min(fogStartOf(source[i].end, source[i].next, tuning.hold), beforeCredits(i))
    fun lingerAt(i: Int) = max(fogAt(i), minOf(fogAt(i) + LINGER_MAX, (source.getOrNull(i + LINGER_LINES)?.t ?: Float.POSITIVE_INFINITY) + tuning.hold, beforeCredits(i)))
    fun goneAt(i: Int) = fogAt(i) + fadeOf(i)
    val pos = layoutNebbiaSong(source, w, h, tuning.jitter, tuning.layouts, fontScale, ::goneAt, ::fogAt) { lingerAt(it) + fadeOf(it) }
    val laid = source.mapIndexed { li, line ->
        LaidLine(line.chars.mapIndexed { i, c ->
            val p = pos[li][i]; val wide = isWideChar(c.ch) || isNebbiaIcon(c.ch)
            val out = LaidChar(c, p.x, p.y, p.s * (if (wide) 1f else 1.15f), p.rot)
            glyphs.get(c.ch)?.let { decorate(out, it, rngOf(li * 131 + i * 17 + 5), tuning.warp) }
            out
        }, line.t, line.end, line.next, modes[li], fogAt(li))
    }
    laid.forEachIndexed { li, line -> applyAppear(line, tuning, li, seedHash) }
    alignCredits(laid, source)
    val rects = laid.map(::lineRect)
    laid.forEachIndexed { i, line ->
        if (source[i].credits != null) return@forEachIndexed
        val gone = lingerAt(i) + fadeOf(i)
        var by = -1
        var j = i + 1
        while (j < laid.size && laid[j].t < gone) {
            val a = rects[i]; val b = rects[j]
            if (a != null && b != null && min(a[1], b[1]) > max(a[0], b[0]) && min(a[3], b[3]) > max(a[2], b[2])) { line.yieldAt = yieldMoment(laid[j].t, line); by = j; break }
            j++
        }
        line.fogAt = max(fogAt(i), min(lingerAt(i), line.yieldAt - fadeOf(i)))
        if (by >= 0 && source[by].credits == null && line.yieldAt < line.fogAt + fadeOf(i)) {
            val from = max(line.yieldAt - NebbiaFixed.BREATH_SPREAD - .3f, writtenAt(line) + YIELD_READ)
            line.breathAt = from
            line.breathDur = max(.3f, line.yieldAt - .3f - from)
            line.breathUntil = laid[by].end + NebbiaFixed.BREATH_HOLD
        } else if (by >= 0 && line.mode == "fingers") {
            laid[by].appearBreathAt = Float.POSITIVE_INFINITY
        }
    }
    return laid
}

private const val YIELD_LEAD = .6f
private const val YIELD_READ = .3f

internal fun yieldMoment(nextT: Float, line: LaidLine) = max(nextT, writtenAt(line) + YIELD_READ + YIELD_LEAD)

private fun writtenAt(line: LaidLine): Float {
    var done = line.t
    for (c in line.chars) if (c.glyph != null) done = max(done, if (c.wd > 0) c.wt + c.wd else c.t + min(c.appearDur, .5f))
    return done
}

internal fun yieldFactor(line: LaidLine, t: Float) = if (line.breathAt < Float.POSITIVE_INFINITY)
    1 - nSmooth(nClamp(((t - line.breathAt) / line.breathDur - .15f) / .7f))
else 1 - nSmooth(nClamp((t - line.yieldAt + YIELD_LEAD) / 1))

internal const val BREATH_GHOST = .08f

internal fun yieldMask(line: LaidLine, t: Float): Float {
    val yf = yieldFactor(line, t)
    return if (line.breathAt < Float.POSITIVE_INFINITY) max(yf, BREATH_GHOST) else yf
}

/**
 * 写字留下的一颗水珠（nebbiaInkIce.ts）。雨窗、凝露直接交给玻璃上的水珠；融雪时停够一会儿就从里往外结冰，
 * 冻住的部分长大一点、往下坠一点，同时记一颗冰核交给雪花那一层画。age < 0 表示笔画还没写完。
 */
internal fun putInkBead(ink: InkContext, x: Float, y: Float, r: Float, alpha: Float, age: Float, seed: Float, sx: Float = 1f, sy: Float = 1f) {
    val ice = ink.ice; val p = NebbiaIce
    val k = ink.iceK
    if (ice == null || p.OFF || age < 0 || r < p.MIN_R * k) { ink.motion.put(x, y, r, alpha, sx, sy); return }
    val h = sin(seed * 12.9898f + 78.233f) * 43758.5453f; val hh = h - floor(h)
    val scale = nebbiaIceSizeScale(r, k)
    val t = age - p.FREEZE_AFTER * scale * (.7f + .6f * hh)
    if (t <= 0) { ink.motion.put(x, y, r, alpha, sx, sy); return }
    val dur = max(1f, p.FREEZE_DUR * scale); val frozen = min(1f, t / dur)
    val rr = r * max(.25f, p.GROW).pow(frozen)
    val sag = min(2 * k, .5f * k * max(0f, rr / (p.MIN_R * k) - 1)) * frozen * frozen * (3 - 2 * frozen)
    ink.motion.put(x, y + sag, rr, alpha, sx, sy)
    ice.add(x, y + sag + rr * .42f, rr * 1.05f, frozen, hh * PI.toFloat() * 2, alpha)
}

// ---------------------------------------------------------------------------------------------
// 哈气（nebbiaBreath.ts）：画在 1/4 大小的位图上，R = 白气形状浓度，G = 头上浓度，B = 糊开旧字多少

internal const val NEBBIA_BREATH_SCALE = .25f

internal class NebbiaBreath(val lobes: List<FloatArray>, val cx: Float, val cy: Float, val ry: Float)

internal fun buildBreath(line: LaidLine, idx: Int): NebbiaBreath? {
    val rnd = rngOf(idx * 6151 + 29)
    val r = lineRect(line) ?: return null
    val cx = (r[0] + r[1]) / 2; val cy = (r[2] + r[3]) / 2; val rx = (r[1] - r[0]) / 2 + r[4] * .3f; val ry = (r[3] - r[2]) / 2 + r[4] * .3f
    val lobes = arrayListOf(floatArrayOf(cx, cy, rx * .95f, ry * .95f))
    val n = 5 + floor(rnd() * 2).toInt(); val r0 = min(rx, ry)
    for (k in 0 until n) {
        val a = (k + rnd() * .6f) / n * PI.toFloat() * 2; val rr = r0 * (.45f + rnd() * .25f)
        lobes += floatArrayOf(cx + cos(a) * rx * .6f, cy + sin(a) * ry * .6f, rr, rr)
    }
    return NebbiaBreath(lobes, cx, cy, ry)
}

private data class Puff(val b: NebbiaBreath, val c0: Int, val g0: Int, val b0: Int, val u: Float)

internal class NebbiaBreathMask {
    var bitmap: Bitmap? = null; private set
    private var canvas: Canvas? = null
    var active = false; private set
    var version = 0; private set
    private var puffs = ArrayList<Puff>()
    private var drawn: List<Puff> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.LIGHTEN) }

    fun resize(w: Int, h: Int) {
        bitmap?.recycle()
        val b = Bitmap.createBitmap(max(1, (w * NEBBIA_BREATH_SCALE).roundToInt()), max(1, (h * NEBBIA_BREATH_SCALE).roundToInt()), Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.BLACK)
        bitmap = b; canvas = Canvas(b)
        drawn = emptyList(); version++
    }

    fun begin() { puffs = ArrayList() }

    fun drawLine(line: LaidLine, idx: Int, t: Float, t0: Float, until: Float, spread: Float, melt: Boolean) {
        if (t < t0) return
        val s = 1 - nSmooth(nClamp((t - max(until, t0 + spread)) / NebbiaFixed.BREATH_FADE))
        if (s <= .002f) return
        if (!line.breathBuilt) { line.breath = buildBreath(line, idx); line.breathBuilt = true }
        val b = line.breath ?: return
        val u = nClamp((t - t0) / spread)
        val g0 = (255 * nSmooth(nClamp(u * 1.4f))).roundToInt()
        val b0 = if (melt) (255 * nSmooth(nClamp(u * 2.5f)) * (1 - nSmooth(nClamp((u - .8f) / .2f)))).roundToInt() else 0
        puffs += Puff(b, (255 * s).roundToInt(), g0, b0, u)
    }

    fun end() {
        active = puffs.isNotEmpty()
        if (puffs == drawn) return
        val c = canvas ?: return
        if (drawn.isNotEmpty()) c.drawColor(Color.BLACK)
        for (p in puffs) paint(c, p)
        drawn = puffs
        version++
    }

    private fun paint(c: Canvas, p: Puff) {
        val e = 1 - (1 - p.u).pow(3)
        val kx = .7f + .3f * e; val ky = .08f + .92f * e
        val s = NEBBIA_BREATH_SCALE
        for (lb in p.b.lobes) {
            val x = p.b.cx + (lb[0] - p.b.cx) * kx; val y = p.b.cy + (lb[1] - p.b.cy) * ky
            val sx = s * lb[2] * kx; val sy = s * max(lb[3] * ky, 4f)
            c.save()
            c.translate(s * x, s * y); c.scale(sx, sy)
            paint.shader = RadialGradient(0f, 0f, 1f,
                intArrayOf(Color.rgb(p.c0, p.g0, p.b0), Color.rgb((p.c0 * .7f).roundToInt(), p.g0, p.b0), Color.rgb(0, p.g0, p.b0), Color.BLACK),
                floatArrayOf(0f, .45f, .999f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(0f, 0f, 1f, paint)
            c.restore()
        }
    }

    fun release() { bitmap?.recycle(); bitmap = null; canvas = null }
}
