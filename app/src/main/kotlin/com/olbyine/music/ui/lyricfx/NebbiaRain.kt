// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的雨窗每帧：雨点砸在玻璃上（nebbiaHits.ts）、擦痕遮罩（nebbiaMask.ts）、跟着笔尖走的路灯（nebbiaSpot.ts）。
// 没有人声轨包络与鼓点数据：大雨点砸在词开唱处，小雨点密度跟着播放器的人声频段，颠簸是随机的。
package com.olbyine.music.ui.lyricfx

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun mixSeed(seed: Int, salt: Int) = (seed xor salt) * 0x9E3779B1.toInt()
private fun rngF(seed: Int): () -> Float { val r = FxRng(seed); return { r.next().toFloat() } }

/** 人声频段的自适应归一：峰值慢慢回落、底慢慢抬升。raw 按 0..255 算。 */
internal class VocalEnergy {
    private var floor = 0f
    private var peak = 1f
    var value = 0f; private set
    fun update(raw: Float, dt: Float): Float {
        val k = 1 - exp(-dt / 3)
        peak = max(raw, peak + (raw - peak) * k * .5f)
        floor = min(raw, floor + (raw - floor) * k * .3f)
        value = nClamp((raw - floor) / max(peak - floor, 8f)).pow(1.2f)
        return value
    }
}

private class Hit(val t: Float, val x: Float, val y: Float, val r: Float, val big: Boolean, val sat: List<FloatArray>?, val seed: Float)

private const val HIT_BUCKET = .02f

internal class NebbiaHits(private val seed: Int) {
    private var big = ArrayList<Hit>()
    private val small = ArrayDeque<Hit>()
    private var lastBucket = -1

    fun buildBig(laid: List<LaidLine>, words: List<List<List<Int>>>, w: Float, h: Float) {
        big = ArrayList(); small.clear(); lastBucket = -1
        val rnd = rngF(mixSeed(seed, 911))
        val k = min(w, h) / 720
        fun add(t: Float, line: LaidLine?) {
            val rect = line?.let(::lineRect)
            var x = 0f; var y = 0f
            for (tries in 0 until 8) {
                x = w * (.03f + .94f * rnd()); y = h * (.03f + .94f * rnd())
                if (rect == null || x < rect[0] - 20 || x > rect[1] + 20 || y < rect[2] - 20 || y > rect[3] + 20) break
            }
            val r = (7 + rnd() * 6) * k
            val sat = List(4 + floor(rnd() * 5).toInt()) {
                val a = rnd() * 6.28f; val d = r * (1.5f + rnd() * 1.4f)
                floatArrayOf(cos(a) * d, sin(a) * d * .85f + r * .2f, (1 + rnd() * 1.6f) * k)
            }
            big += Hit(t, x, y, r, true, sat, rnd() * 100)
        }
        laid.forEachIndexed { li, line -> for (wd in words.getOrNull(li) ?: emptyList()) { val t = line.chars[wd[0]].t; if (rnd() < .6f) add(t, line) } }
        big.sortBy { it.t }
    }

    fun advance(t: Float, energy: Float, density: Float, life: Float, w: Float, h: Float) {
        val bucket = floor(t / HIT_BUCKET).toInt()
        if (bucket < lastBucket || bucket - lastBucket > life / HIT_BUCKET) {
            small.clear()
            lastBucket = bucket - ceil(life / HIT_BUCKET).toInt()
        }
        if (density > 0) {
            val k = min(w, h) / 720
            val live = (.15f + 7 * energy * energy) * density * HIT_BUCKET
            for (b in lastBucket + 1..bucket) {
                val rnd = rngF(mixSeed(seed + b, 0x5ad1))
                if (rnd() >= live) continue
                small += Hit((b + rnd()) * HIT_BUCKET, w * (.03f + .94f * rnd()), h * (.03f + .94f * rnd()), (2 + rnd() * 3.5f) * k, false, null, rnd() * 100)
            }
        }
        lastBucket = bucket
        while (small.isNotEmpty() && small.first().t < t - life) small.removeFirst()
    }

    fun draw(ctx: NebbiaSegments, motion: NebbiaGlassMotion, t: Float, refog: Float, beadHold: Float, size: Float) {
        val fogT = refog * .3f; val life = .4f + fogT + beadHold * .5f + refog
        var lo = 0; var hi = big.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (big[m].t < t - life) lo = m + 1 else hi = m }
        ctx.setTransform(NEBBIA_MASK_SCALE, 0f, 0f, NEBBIA_MASK_SCALE, 0f, 0f)
        fun one(hh: Hit, s: Float) {
            val r = hh.r * s
            val age = t - hh.t
            val v = 1 - nSmooth(nClamp((age - .4f) / fogT))
            val bv = 1 - nSmooth(nClamp((age - .4f - beadHold * .5f) / refog))
            if (hh.big && v > .002f) {
                for (j in 0 until 7) {
                    val a = hh.seed + j * .9f; val d = r * .3f
                    val x = hh.x + cos(a) * d; val y = hh.y + sin(a * 1.3f) * d
                    ctx.moveTo(x, y); ctx.lineTo(x + .1f, y)
                }
                ctx.stroke(r * 1.3f, v)
            }
            if (bv > .01f) {
                val sq = exp(-age / .05f)
                motion.put(hh.x, hh.y + r * .1f, r * .9f * (.6f + .4f * bv), bv, 1 + .5f * sq, 1 - .35f * sq)
                hh.sat?.forEach { p ->
                    val out = nClamp(age / .08f); val dx = p[0] * s; val dy = p[1] * s
                    motion.put(hh.x + dx * out, hh.y + dy * out, p[2] * (.55f + .45f * bv), bv * out)
                }
            }
        }
        if (size > 0) { var i = lo; while (i < big.size && big[i].t <= t) { if (big[i].r * size >= 1) one(big[i], size); i++ } }
        for (hh in small) if (hh.t <= t) one(hh, 1f)
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
    }

    companion object {
        fun lifeOf(refog: Float, beadHold: Float) = .4f + refog * .3f + beadHold * .5f + refog
    }
}

// ---------------------------------------------------------------------------------------------
// 擦痕遮罩（nebbiaMask.ts）

private const val SMEAR_HOLD = 8f
private const val SMEAR_REFOG = 2.5f

internal class NebbiaMask {
    val ctx = NebbiaSegments()
    val breath = NebbiaBreathMask()
    private var h = 1f
    /** 凝露 / 融雪才用：这一帧正在写的笔尖、抹字的手指（x0, y0, x1, y1, 宽 一组）。 */
    var sweeps: FloatList? = null
    /** 已经写过的笔画，每 0.05 秒才重记一次。 */
    var wet: FloatList? = null
    /** 融雪：写字留下的结冰水珠。 */
    var ice: FloatList? = null
    private var wetAt = Double.NEGATIVE_INFINITY

    fun resize(w: Int, h: Int) { this.h = h.toFloat(); breath.resize(w, h) }

    fun draw(laid: List<LaidLine>, t: Float, now: Double, tuning: NebbiaTuning, motion: NebbiaGlassMotion, hits: NebbiaHits, rainSize: Float) {
        ctx.clear()
        breath.begin()
        sweeps?.clear()
        ice?.clear()
        val wetDue = wet != null && now - wetAt >= .05
        if (wetDue) { wet?.clear(); wetAt = now }
        val ink = InkContext(ctx, motion, tuning.strokeWidth, tuning.writeSpeed, tuning.busSpeed, sweeps, if (wetDue) wet else null, ice, h / 1000f)
        laid.forEachIndexed { i, line ->
            if (line.breathAt < Float.POSITIVE_INFINITY) breath.drawLine(line, i, t, line.breathAt, line.breathUntil, line.breathDur, true)
            if (line.appearBreathAt < Float.POSITIVE_INFINITY) breath.drawLine(line, i, t, line.appearBreathAt, line.appearBreathUntil, NebbiaFixed.BREATH_SPREAD, false)
            if (t >= line.t - .5f) drawLine(ink, line, i, t, tuning)
        }
        breath.end()
        hits.draw(ctx, motion, t, tuning.refog, NebbiaFixed.BEAD_HOLD, rainSize)
        drawTrails(motion, now, tuning)
    }

    private fun drawLine(ink: InkContext, line: LaidLine, idx: Int, t: Float, tuning: NebbiaTuning) {
        val refog = tuning.refog; val beadHold = NebbiaFixed.BEAD_HOLD
        val fogAt = line.fogAt
        val yf = yieldFactor(line, t); val ym = yieldMask(line, t)
        if (line.mode == "fog" || line.breathAt < Float.POSITIVE_INFINITY) {
            val v = (1 - nSmooth(nClamp((t - fogAt) / refog))) * ym
            val vb = (1 - nSmooth(nClamp((t - fogAt - beadHold) / (refog * 3)))) * yf
            if (vb > .002f || v > .002f) for (c in line.chars) drawChar(ink, c, t, v, vb)
            return
        }
        if (!line.wipeBuilt) { line.wipe = buildWipe(line, idx); line.wipeBuilt = true }
        val w = line.wipe ?: return
        val early = line.yieldAt - w.dur - .9f
        val t0 = if (fogAt > early && early >= line.end) early else fogAt
        val ue = nClamp((t - t0) / w.dur)
        val back = 1 - nSmooth(nClamp((t - t0 - w.dur - .5f) / refog)); val vw = back * ym
        val vs = back * yf
        val vbw = (1 - nSmooth(nClamp((t - t0 - w.dur - .5f - beadHold) / (refog * 3)))) * yf
        if (vbw <= .002f && vw <= .002f) return
        val alive: ((Float, Float) -> Float)? = if (ue <= 0) null else { x, y -> if (isSwept(w, ue, x, y)) 0f else 1f }
        for (c in line.chars) drawChar(ink, c, t, if (ue <= 0) ym else vw, if (ue <= 0) yf else vbw, alive)
        if (ue <= 0) return
        val ctx = ink.ctx
        ctx.setTransform(NEBBIA_MASK_SCALE, 0f, 0f, NEBBIA_MASK_SCALE, 0f, 0f)
        if (vs > .002f) for (st in w.streaks) {
            val lp = streakProgress(st, ue)
            if (lp <= 0) continue
            val pts = st.pts; val n = pts.size - 1; val f = lp * n; val i = floor(f).toInt()
            ctx.moveTo(pts[0][0], pts[0][1])
            for (k in 1..min(i, n)) ctx.lineTo(pts[k][0], pts[k][1])
            if (i < n) { val a = pts[i]; val b = pts[i + 1]; val r = f - i; ctx.lineTo(a[0] + (b[0] - a[0]) * r, a[1] + (b[1] - a[1]) * r) }
            ctx.stroke(st.w, vs)
            val sw = ink.sweeps
            if (sw != null && lp < 1) {
                val a = pts[max(0, i - 1)]; val b = pts[min(n, i + 1)]
                sw.add(a[0], a[1], b[0], b[1], st.w)
            }
        }
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
        if (ue >= 1 && vbw > .002f) for (b in w.beads) ink.motion.put(b.x, b.y, b.r * (.55f + .45f * vbw), vbw)
    }

    private fun drawTrails(motion: NebbiaGlassMotion, now: Double, tuning: NebbiaTuning) {
        ctx.setTransform(NEBBIA_MASK_SCALE, 0f, 0f, NEBBIA_MASK_SCALE, 0f, 0f)
        val smears = motion.smears
        for (i in smears.indices.reversed()) {
            val m = smears[i]
            val e = m.end
            val v = if (e == null) 1f else 1 - nSmooth(nClamp(((now - e).toFloat() - SMEAR_HOLD) / (tuning.refog * SMEAR_REFOG)))
            if (v <= .002f) { m.gone = true; smears.removeAt(i); continue }
            ctx.moveTo(m.x + m.ax, m.y + m.ay)
            ctx.lineTo(m.x + m.bx, m.y + m.by)
            ctx.stroke(m.w * .14f, v * .9f)
        }
        val trails = motion.trails
        for (i in trails.indices.reversed()) {
            val tr = trails[i]
            val e = tr.end
            val v = if (e == null) 1f else 1 - nSmooth(nClamp(((now - e).toFloat() - tuning.hold) / tuning.refog))
            if (v <= .002f) { trails.removeAt(i); continue }
            if (tr.y1 - tr.y0 < 2 || tr.y0 > h) continue
            ctx.setTransform(NEBBIA_MASK_SCALE, 0f, 0f, NEBBIA_MASK_SCALE, 0f, 0f)
            val wob = { y: Float -> sin(y * .07f + tr.seed) * 1.4f + sin(y * .021f + tr.seed * 2) * 2.2f + windDrift(y - tr.y0, tuning.busSpeed) }
            strokeTrail(ctx, tr.x, tr.y0, tr.y1, tr.w * .18f, v * .95f, tr.seed, wob)
            var y = tr.y0 + 10 + (tr.seed % 9)
            while (y < tr.y1 - tr.w * .25f) {
                motion.put(tr.x + wob(y), y, tr.w * (.03f + .03f * (((y + tr.seed) * .37f) % 1)), v)
                y += 16 + ((y * 7 + tr.seed * 13) % 13)
            }
        }
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
    }

    fun release() = breath.release()
}

// ---------------------------------------------------------------------------------------------
// 路灯光斑（nebbiaSpot.ts）：跟着正在写的字走

private fun startOf(c: LaidChar) = if (c.appearDur > 0) c.t else c.wt
private fun doneOf(c: LaidChar) = startOf(c) + (if (c.appearDur > 0) c.appearDur else c.wd)

internal class NebbiaSpot {
    var x = 0f; var y = 0f; var r = 0f; var i = 0f
    private var vx = 0f; private var vy = 0f; private var vr = 0f
    private var t = 0f
    private var init = false
    private val doneAt = HashMap<LaidLine, Float>()

    private fun lineDoneOf(line: LaidLine) = doneAt.getOrPut(line) {
        var end = line.end
        for (c in line.chars) if (c.glyph != null) end = max(end, doneOf(c))
        end
    }

    private fun current(laid: List<LaidLine>, tt: Float): Pair<LaidChar, LaidChar?>? {
        for (li in laid.indices.reversed()) {
            val line = laid[li]
            if (tt < line.t - .05f || tt > lineDoneOf(line) + .8f) continue
            var k = -1
            line.chars.forEachIndexed { i, c -> if (c.glyph != null && startOf(c) <= tt && (k < 0 || startOf(c) >= startOf(line.chars[k]))) k = i }
            if (k < 0) continue
            var next: LaidChar? = null
            var i = k + 1
            while (i < line.chars.size && next == null) { if (line.chars[i].glyph != null) next = line.chars[i]; i++ }
            return line.chars[k] to next
        }
        return null
    }

    fun update(laid: List<LaidLine>, tNow: Float, dt: Float) {
        t += dt
        if (abs(tNow - t) > .25f || dt == 0f) t = tNow else t += (tNow - t) * (1 - exp(-dt / .3f))
        val cur = current(laid, t)
        if (cur != null) {
            val (c, next) = cur
            val u = if (next != null) nSmooth(nClamp((t - startOf(c)) / max(.05f, startOf(next) - startOf(c)))) else 0f
            val gx = if (next != null) c.x + (next.x - c.x) * u else c.x
            val gy = if (next != null) c.y + (next.y - c.y) * u else c.y
            val gr = if (next != null) c.s + (next.s - c.s) * u else c.s
            if (!init || dt == 0f) { x = gx; y = gy; r = gr; vx = 0f; vy = 0f; vr = 0f; init = true }
            val w = 1 / .1f; val n = ceil(dt / .008f).toInt()
            for (j in 0 until n) {
                val hh = dt / n
                vx += (w * w * (gx - x) - 2 * w * vx) * hh; x += vx * hh
                vy += (w * w * (gy - y) - 2 * w * vy) * hh; y += vy * hh
                vr += (w * w * (gr - r) - 2 * w * vr) * hh; r += vr * hh
            }
        }
        if (dt == 0f) i = if (cur != null) 1f else 0f
        else i += ((if (cur != null) 1f else 0f) - i) * (1 - exp(-dt / (if (cur != null) .15f else .5f)))
    }

    fun reset() { init = false; i = 0f; doneAt.clear() }
}
