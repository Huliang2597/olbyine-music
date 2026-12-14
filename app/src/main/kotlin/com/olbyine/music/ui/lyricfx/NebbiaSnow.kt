// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的「融雪」玻璃：nebbiaSnow.ts、nebbiaSnowFall.ts、nebbiaSnowFlakes.ts、nebbiaSnowDraw.ts、nebbiaSnowWater.ts、
// nebbiaSnowGrid.ts、nebbiaSnowTrails.ts，以及写字水珠结冰的参数（nebbiaInkIce.ts 用的 iceParams）。
// 雪花从远处飘来粘在玻璃上，慢慢化成水珠挂着，并得够大才往下滑，滑过的地方抹开雾；水珠停久了会结冰，冰珠慢慢往下蹭，
// 身后留下一串冰屑。写字的手指经过时把雪抹掉、把水吸走。窗外（街景时）另有两层远近的落雪。
// 雪花贴图上游用 2D 画布画（径向渐变 + 圆头线 + CSS 模糊），这里用 android.graphics 画、自己做高斯模糊，再按上游公式合成 16 个融化阶段。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU_S = (PI * 2).toFloat()
private val snowRnd = java.util.Random()
private fun rnd() = snowRnd.nextFloat()
private fun rand(a: Float, b: Float) = a + rnd() * (b - a)

/** 结冰参数（iceParams）。 */
internal object NebbiaIce {
    const val FREEZE_AFTER = 1.5f
    const val FREEZE_DUR = 3f
    const val SLIDE = 3f
    const val MIN_R = 2.5f
    const val GROW = .75f
    const val SPIN_R = 7.5f
    const val SPIN = .35f
    const val MAX_ICE = 200
    const val OFF = false
}

internal fun nebbiaIceSizeScale(r: Float, k: Float) = 1 + ln(max(1f, r / (max(.5f, NebbiaIce.MIN_R) * k)))

// ---------------------------------------------------------------------------------------------
// 雪花贴图

internal const val FLAKE_SPRITE = 64
internal const val FLAKE_R = FLAKE_SPRITE * .42f
internal const val FLAKE_STAGES = 16
internal const val FLAKE_FILL = .84f
internal const val FLAKE_FLOATS = 10

private enum class FlakeType { CLUMP, STAR, BEAD }

private class Lump(val x: Float, val y: Float, var w: Float)
private class FlakeKind(val type: FlakeType, val row: Int, var stages: List<IntArray>?, val lumps: List<Lump>)

private class Disc(val x: Float, val y: Float, val r: Float, val a: Float)
private class Branch(val at: Float, val len: Float, val ang: Float, val side: Int)
private class Arm(val ang: Float, val len: Float, val w: Float, val branches: List<Branch>)
private class Shape(val arms: List<Arm>, val discs: List<Disc>, val specks: List<Disc>, val lumps: List<Lump>)

private fun sstep(a: Float, b: Float, v: Float): Float { val t = nClamp((v - a) / (b - a)); return t * t * (3 - 2 * t) }

private fun flakeShape(type: FlakeType): Shape {
    val arms = ArrayList<Arm>(); val discs = ArrayList<Disc>(); val specks = ArrayList<Disc>()
    val armWidth = rand(.13f, .18f)
    fun branchesFor(len: Float): List<Branch> {
        val out = ArrayList<Branch>()
        var at = rand(.2f, .4f)
        while (at < len - .08f) {
            if (rnd() >= .3f) out += Branch(at, rand(.1f, .3f) * (1 - at), rand(.85f, 1.2f), if (rnd() < .25f) (if (rnd() < .5f) 1 else -1) else 0)
            at += rand(.14f, .28f)
        }
        return out
    }
    when (type) {
        FlakeType.BEAD -> {
            discs += Disc(rand(-.05f, .05f), rand(-.05f, .05f), rand(.45f, .55f), .95f)
            repeat(4 + (rnd() * 3).toInt()) { val a = rnd() * TAU_S; val dd = rand(.15f, .32f); discs += Disc(cos(a) * dd, sin(a) * dd, rand(.18f, .3f), rand(.55f, .8f)) }
            repeat(5 + (rnd() * 3).toInt()) { arms += Arm(rnd() * TAU_S, rand(.45f, .75f), rand(.04f, .07f), emptyList()) }
        }
        FlakeType.CLUMP -> {
            var px = 0f; var py = 0f; var pa = rnd() * TAU_S
            repeat(7 + (rnd() * 10).toInt()) {
                discs += Disc(px, py, rand(.1f, .22f), rand(.6f, .95f))
                pa += rand(-1.6f, 1.6f)
                val step = rand(.07f, .15f)
                px = max(-.42f, min(.42f, px + cos(pa) * step)); py = max(-.42f, min(.42f, py + sin(pa) * step))
            }
        }
        FlakeType.STAR -> {
            discs += Disc(0f, 0f, rand(.1f, .22f), .9f)
            val base = rand(.7f, 1f)
            val chipped = HashSet<Int>()
            if (rnd() < .5f) chipped += (rnd() * 6).toInt()
            if (chipped.isNotEmpty() && rnd() < .3f) chipped += (rnd() * 6).toInt()
            for (i in 0 until 6) {
                if (i in chipped && rnd() < .4f) continue
                val len = base * rand(.86f, 1f) * (if (i in chipped) rand(.3f, .6f) else 1f)
                arms += Arm(i * TAU_S / 6 + rand(-.05f, .05f), len, armWidth * rand(.9f, 1.1f), branchesFor(len))
            }
            if (rnd() < .5f) discs += Disc(rand(-.2f, .2f), rand(-.2f, .2f), rand(.12f, .25f), .6f)
        }
    }
    repeat(6 + (rnd() * 14).toInt()) {
        if (arms.isNotEmpty() && rnd() < .6f) {
            val arm = arms[(rnd() * arms.size).toInt().coerceAtMost(arms.size - 1)]; val at = rnd() * arm.len
            specks += Disc(cos(arm.ang) * at + rand(-.04f, .04f), sin(arm.ang) * at + rand(-.04f, .04f), rand(.025f, .06f), .95f)
        } else {
            val d = discs[(rnd() * discs.size).toInt().coerceAtMost(discs.size - 1)]; val a = rnd() * TAU_S; val dd = rnd() * d.r
            specks += Disc(d.x + cos(a) * dd, d.y + sin(a) * dd, rand(.03f, .07f), .95f)
        }
    }
    val lumps = discs.sortedByDescending { it.r }.take(3).map { Lump(it.x, it.y, it.r * it.r) }
    val sw = lumps.sumOf { it.w.toDouble() }.toFloat()
    for (l in lumps) l.w /= sw
    return Shape(arms, discs, specks, lumps)
}

/** 画形状，取 alpha 再做 σ = blur 的高斯模糊（CSS 的 blur(px) 就是标准差）。 */
private fun flakeDensity(sh: Shape, blur: Float): FloatArray {
    val n = FLAKE_SPRITE
    val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val r = FLAKE_R
    c.translate(n / 2f, n / 2f)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    for (d in sh.discs) {
        val a = (d.a * 255).roundToInt().coerceIn(0, 255)
        p.shader = RadialGradient(d.x * r, d.y * r, max(1e-3f, d.r * r),
            intArrayOf(Color.argb(a, 255, 255, 255), Color.argb((a * .6f).roundToInt(), 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(d.x * r, d.y * r, d.r * r, p)
    }
    p.shader = null
    p.style = Paint.Style.STROKE
    p.strokeCap = Paint.Cap.ROUND
    for (a in sh.arms) {
        c.save(); c.rotate(Math.toDegrees(a.ang.toDouble()).toFloat())
        p.color = Color.argb((.55f * 255).roundToInt(), 255, 255, 255); p.strokeWidth = a.w * r
        c.drawLine(0f, 0f, a.len * r, 0f, p)
        p.color = Color.argb((.42f * 255).roundToInt(), 255, 255, 255); p.strokeWidth = a.w * r * .75f
        for (b in a.branches) for (s in intArrayOf(-1, 1)) {
            if (b.side != 0 && b.side != s) continue
            c.drawLine(b.at * r, 0f, (b.at + cos(b.ang) * b.len) * r, s * sin(b.ang) * b.len * r, p)
        }
        c.restore()
    }
    p.style = Paint.Style.FILL
    p.color = Color.argb((.95f * 255).roundToInt(), 255, 255, 255)
    for (s in sh.specks) c.drawCircle(s.x * r, s.y * r, s.r * r, p)
    val px = IntArray(n * n)
    bmp.getPixels(px, 0, n, 0, 0, n, n)
    bmp.recycle()
    val src = FloatArray(n * n) { (px[it] ushr 24) / 255f }
    return gaussBlur(src, n, blur)
}

private fun gaussBlur(a: FloatArray, n: Int, sigma: Float): FloatArray {
    if (sigma <= 0f) return a
    val rad = max(1, ceil(sigma * 3).toInt())
    val k = FloatArray(rad * 2 + 1) { exp(-((it - rad) * (it - rad)) / (2 * sigma * sigma)) }
    val sum = k.sum(); for (i in k.indices) k[i] /= sum
    val tmp = FloatArray(n * n); val out = FloatArray(n * n)
    for (y in 0 until n) for (x in 0 until n) {
        var v = 0f
        for (i in k.indices) { val xx = x + i - rad; if (xx in 0 until n) v += a[y * n + xx] * k[i] }
        tmp[y * n + x] = v
    }
    for (y in 0 until n) for (x in 0 until n) {
        var v = 0f
        for (i in k.indices) { val yy = y + i - rad; if (yy in 0 until n) v += tmp[yy * n + x] * k[i] }
        out[y * n + x] = v
    }
    return out
}

/** 一种雪花的 16 个融化阶段，每阶段 64×64 的预乘 RGBA（打包成 Int，R 在低位，直接按字节上传）。 */
private fun buildFlakeKind(type: FlakeType, row: Int): FlakeKind {
    val sh = flakeShape(type)
    val dd = flakeDensity(sh, .35f); val ss = flakeDensity(sh, 2f)
    val snow = floatArrayOf(228f, 236f, 250f); val wetCol = floatArrayOf(196f, 212f, 236f); val dark = floatArrayOf(16f, 20f, 30f)
    val stages = ArrayList<IntArray>(FLAKE_STAGES)
    for (s in 0 until FLAKE_STAGES) {
        val m = s / (FLAKE_STAGES - 1f); val t = m * .85f
        val img = IntArray(FLAKE_SPRITE * FLAKE_SPRITE)
        for (i in dd.indices) {
            // 上游是 Uint8 画布：先量化成 0..255 再算
            val d = (dd[i] * 255).roundToInt().coerceIn(0, 255) / 255f; val ds = (ss[i] * 255).roundToInt().coerceIn(0, 255) / 255f
            val keep = sstep(t, t + .3f, d); val ice = keep * (.88f - .45f * m)
            val wet = if (m > 0) sstep(t - .2f, t, d) * sstep(.04f, .12f, d) * (1 - keep) * .32f * min(1f, m * 2) else 0f
            val halo = min(1f, ds * 2) * (1 - keep) * .2f * (1 - m)
            val a2 = ice + wet
            if (a2 + halo < .004f) continue
            val spec = sstep(.8f, 1f, d) * (1 - m); val a = a2 + halo * (1 - a2)
            var packed = 0
            for (ch in 0 until 3) {
                val sc = snow[ch] + (255 - snow[ch]) * spec
                val c2 = if (a2 > 0) (sc * ice + wetCol[ch] * wet) / a2 else 0f
                val col = (c2 * a2 + dark[ch] * halo * (1 - a2)) / a
                packed = packed or ((col * a).roundToInt().coerceIn(0, 255) shl (ch * 8))
            }
            packed = packed or ((a * 255).roundToInt().coerceIn(0, 255) shl 24)
            img[i] = packed
        }
        stages += img
    }
    return FlakeKind(type, row, stages, sh.lumps)
}

/** 雪花图集：横向 16 个阶段，纵向每种一行；预乘过的 RGBA 字节。 */
private fun buildFlakeAtlas(kinds: List<FlakeKind>): ByteBuffer {
    val w = FLAKE_SPRITE * FLAKE_STAGES; val h = FLAKE_SPRITE * kinds.size
    val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
    for (row in kinds.indices) {
        val st = kinds[row].stages ?: continue
        for (y in 0 until FLAKE_SPRITE) for (col in 0 until FLAKE_STAGES) {
            val img = st[col]
            var o = ((row * FLAKE_SPRITE + y) * w + col * FLAKE_SPRITE) * 4
            for (x in 0 until FLAKE_SPRITE) {
                val v = img[y * FLAKE_SPRITE + x]
                buf.put(o, (v and 0xff).toByte()); buf.put(o + 1, ((v shr 8) and 0xff).toByte())
                buf.put(o + 2, ((v shr 16) and 0xff).toByte()); buf.put(o + 3, ((v ushr 24) and 0xff).toByte())
                o += 4
            }
        }
    }
    buf.position(0)
    return buf
}

// ---------------------------------------------------------------------------------------------
// 玻璃上的水

internal class FogWipe(val pts: FloatList, var w: Float, var end: Float?)

private class NebbiaSnowTrails {
    private val list = ArrayList<FogWipe>()
    fun clear() = list.clear()
    fun track(wipe: FogWipe?, x: Float, y: Float, w: Float): FogWipe {
        if (wipe == null) { val n = FogWipe(FloatList(16).also { it.add(x, y) }, w, null); list += n; return n }
        val p = wipe.pts
        wipe.w = max(wipe.w * .98f, w)
        if (hypot(x - p[p.size - 2], y - p[p.size - 1]) > 3) p.add(x, y)
        return wipe
    }
    fun draw(ctx: NebbiaSegments, time: Float, hold: Float, refog: Float) {
        ctx.setTransform(NEBBIA_MASK_SCALE, 0f, 0f, NEBBIA_MASK_SCALE, 0f, 0f)
        for (i in list.indices.reversed()) {
            val wp = list[i]
            val end = wp.end
            val v = if (end == null) 1f else 1 - nSmooth(nClamp((time - end - hold * .5f) / (refog * .6f)))
            if (v <= .002f) { list.removeAt(i); continue }
            val p = wp.pts
            if (p.size < 4) continue
            ctx.moveTo(p[0], p[1])
            var j = 2
            while (j < p.size) { ctx.lineTo(p[j], p[j + 1]); j += 2 }
            ctx.stroke(wp.w, v * .5f)
        }
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
    }
}

internal class WaterDrop(
    var x: Float, var y: Float, var mass: Float, var density: Float, var sx: Float, var sy: Float, var nextTrail: Float, var rot: Float,
) {
    var vx = 0f; var vy = 0f
    var resist = 0f; var shift = 0f; var nextMotion = 0f
    var lastTx = x; var lastTy = y
    var parent: WaterDrop? = null
    var dead = false
    var pinX = 0f; var pinY = 0f; var pinned = false
    var wipe: FogWipe? = null
    var awake = false
    var cell = -1
    var wokeMass = 0f; var wokeX = 0f; var wokeY = 0f
    var still = 0f; var ice = 0f; var iceV = 1f; var iceDur = 1f; var speck = false
    var slid = 0f; var tilt = 0f
}

private class NebbiaSnowGrid {
    var cells: Array<ArrayList<WaterDrop>> = emptyArray()
    var gw = 1; var gh = 1; var size = 30f
    fun reset(w: Float, h: Float, size: Float) {
        this.size = size
        gw = ceil(w / size).toInt() + 1; gh = ceil(h / size).toInt() + 1
        cells = Array(gw * gh) { ArrayList() }
    }
    private fun gx(x: Float) = min(gw - 1, max(0, floor(x / size).toInt()))
    private fun gy(y: Float) = min(gh - 1, max(0, floor(y / size).toInt()))
    fun place(d: WaterDrop) {
        if (cells.isEmpty()) return
        val c = gx(d.x) + gy(d.y) * gw
        if (c == d.cell) return
        unplace(d)
        cells[c].add(d); d.cell = c
    }
    fun unplace(d: WaterDrop) {
        if (d.cell < 0) return
        val a = cells[d.cell]; val j = a.indexOf(d)
        if (j >= 0) { a[j] = a[a.size - 1]; a.removeAt(a.size - 1) }
        d.cell = -1
    }
    fun alongSegments(segs: FloatList, pad: Float, reach: Float, radius: (WaterDrop) -> Float, hit: (WaterDrop) -> Unit) {
        if (cells.isEmpty()) return
        val s = segs.a
        var p = 0
        while (p + 4 < segs.size) {
            val hw = s[p + 4] / 2; val m = hw + pad + reach
            val x0 = gx(min(s[p], s[p + 2]) - m); val x1 = gx(max(s[p], s[p + 2]) + m)
            val y0 = gy(min(s[p + 1], s[p + 3]) - m); val y1 = gy(max(s[p + 1], s[p + 3]) + m)
            for (yy in y0..y1) for (xx in x0..x1) for (d in cells[xx + yy * gw]) {
                if (!d.dead && nebbiaSegDist(d.x, d.y, s, p) < hw + pad + radius(d)) hit(d)
            }
            p += 5
        }
    }
    fun at(x: Float, y: Float, extra: Float, radius: (WaterDrop) -> Float): WaterDrop? {
        if (cells.isEmpty()) return null
        val cx = gx(x); val cy = gy(y)
        for (yy in max(0, cy - 1)..min(gh - 1, cy + 1)) for (xx in max(0, cx - 1)..min(gw - 1, cx + 1)) {
            for (d in cells[xx + yy * gw]) if (!d.dead && hypot(d.x - x, d.y - y) < radius(d) + extra) return d
        }
        return null
    }
}

private const val SLIDE_AT = .3f
private const val SPECKS_PER_ICE = 1.5f
private const val FIELD_EVERY = .05f

private class NebbiaSnowWater {
    val drops = ArrayList<WaterDrop>()
    private val trails = NebbiaSnowTrails()
    private var woken = ArrayList<WaterDrop>()
    var changed = true
    private var urgent = true; private var fieldAt = Float.NEGATIVE_INFINITY; private var maxR = 40f
    private val grid = NebbiaSnowGrid()
    private var w = 1f; private var h = 1f
    private var k = 1f
    private var time = 0f
    private var specks = 0
    private var frozen = 0
    private val slip = 0f
    private val stick = 1600f
    private val evapTau = 150f
    private val evapEdge = 2.6f
    private val maxSize = 72f

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        w = width; h = height; k = height / 1000
        grid.reset(width, height, 70 * k * .3f)
        drops.clear(); trails.clear(); woken = ArrayList(); urgent = true; maxR = 40 * k
    }

    fun spawn(x: Float, y: Float, size: Float, density: Float = 1f, spread: Float = .5f): WaterDrop {
        val d = WaterDrop(x, y, (size * density) * (size * density), density, spread, spread, rand(20f, 30f) * k, rnd() * TAU_S)
        drops += d
        grid.place(d)
        wake(d)
        return d
    }

    fun wake(d: WaterDrop) { if (!d.awake && !d.dead) { d.awake = true; d.wokeMass = d.mass; d.wokeX = d.x; d.wokeY = d.y; woken += d } }
    fun grew(d: WaterDrop) { if (d.mass > d.wokeMass * 1.05f) wake(d) }
    fun kill(d: WaterDrop) { d.dead = true; urgent = true }
    fun sizeX(d: WaterDrop) = (d.sx + 1) * sqrt(max(0f, d.mass)) / d.density
    private fun sizeY(d: WaterDrop) = (d.sy + 1) * sqrt(max(0f, d.mass)) / d.density

    fun step(dt: Float) {
        if (dt <= 0) return
        time += dt
        val spread = .01f.pow(dt)
        for (i in drops.indices) if (!drops[i].dead) move(drops[i], dt, spread)
        collide()
        var sp = 0; var fr = 0
        for (d in drops) { if (d.speck) sp++ else if (d.ice > 0) fr++ }
        specks = sp; frozen = fr
        for (i in drops.indices.reversed()) {
            val d = drops[i]
            if (!d.dead) continue
            endWipe(d)
            grid.unplace(d)
            drops[i] = drops[drops.size - 1]
            drops.removeAt(drops.size - 1)
        }
    }

    private fun move(d: WaterDrop, dt: Float, spread: Float) {
        d.mass = min(d.mass, massCap(d))
        d.mass -= (evapEdge * k * sqrt(max(0f, d.mass)) + d.mass / evapTau) * dt * (1 - .85f * d.ice)
        if (d.mass <= 0) { d.dead = true; return }
        d.sx *= spread; d.sy *= spread
        if (d.pinned) { d.x = d.pinX; d.y = d.pinY; d.vx = 0f; d.vy = 0f; d.still = 0f; return }
        if (freeze(d, dt)) return
        if (d.vy == 0f && d.mass < stick * k * k) { if (d.wipe != null) endWipe(d); return }
        if (time >= d.nextMotion) {
            d.nextMotion = time + rand(.1f, .4f)
            val maxResist = (30 + 40 * (1 - slip)).let { it * it } * k * k * 4
            d.resist = rnd() * 2400 * k * maxResist
            d.shift = rnd() * rand(0f, .1f)
            if (d.mass < stick * k * k) d.resist = max(d.resist, 2 * 2400 * k * d.mass)
        }
        val acc = (2400 * k * d.mass - d.resist) / d.mass
        d.vy = max(0f, d.vy + acc * dt)
        d.vx = d.vy * d.shift
        d.x += d.vx * dt; d.y += d.vy * dt
        d.sy = max(d.sy, .3f * 2 * atan(d.vy * .005f) / PI.toFloat())
        if (d.y > h + 100) { d.dead = true; return }
        grid.place(d)
        if (d.vy > 8 * k) { d.wipe = trails.track(d.wipe, d.x, d.y, sizeX(d) * .3f); wake(d); urgent = true } else endWipe(d)
        if (hypot(d.x - d.lastTx, d.y - d.lastTy) > d.nextTrail) split(d)
    }

    private fun freeze(d: WaterDrop, dt: Float): Boolean {
        val p = NebbiaIce
        if (d.speck) { d.ice = 1f; return true }
        if (d.ice == 0f) {
            if (p.OFF || d.vy > 0 || sizeX(d) / 4 < p.MIN_R * k) { d.still = 0f; return false }
            d.still += dt
            val scale = nebbiaIceSizeScale(sizeX(d) / 4, k)
            if (d.still < p.FREEZE_AFTER * scale || frozen >= p.MAX_ICE) return false
            frozen++
            d.ice = 1e-3f; d.iceV = rand(.65f, 1.35f); d.iceDur = max(1f, p.FREEZE_DUR * scale)
        }
        if (d.ice < 1) d.mass = min(massCap(d), d.mass * max(.25f, p.GROW).pow(2 * dt / d.iceDur))
        d.ice = min(1f, d.ice + dt / d.iceDur)
        if (d.ice < SLIDE_AT) { d.vx = 0f; d.vy = 0f; return true }
        val v = p.SLIDE * k * d.iceV * min(1f, (d.ice - SLIDE_AT) / .15f)
        d.vy += (v - d.vy) * min(1f, dt * 2)
        d.vx = sin(time * .7f + d.rot * 5) * d.vy * .15f
        d.x += d.vx * dt; d.y += d.vy * dt
        if (d.y > h + 100) { d.dead = true; return true }
        d.slid += d.vy * dt
        val over = sizeX(d) / 4 / k - p.SPIN_R
        val amp = if (over > 0) p.SPIN * min(1f, over / 6) else 0f
        d.tilt += (amp * sin(d.slid / (14 * k) + d.rot * 3) - d.tilt) * min(1f, dt * 3)
        grid.place(d)
        if (abs(d.x - d.wokeX) + abs(d.y - d.wokeY) > k) wake(d) else grew(d)
        if (d.vy * FIELD_EVERY > .25f * k) urgent = true
        if (hypot(d.x - d.lastTx, d.y - d.lastTy) > d.nextTrail && d.mass > 300 * k * k && specks < p.MAX_ICE * SPECKS_PER_ICE) {
            val t = spawn(d.x + rand(-1.5f, 1.5f) * k, d.y - sizeX(d) / 4, sizeX(d) * rand(.18f, .3f), 1f, 0f)
            t.speck = true; t.ice = 1f; t.parent = d
            d.mass -= t.mass
            d.lastTx = d.x; d.lastTy = d.y
            d.nextTrail = rand(10f, 18f) * k
            specks++
        }
        return true
    }

    private fun split(d: WaterDrop) {
        if (d.mass < 1000 * k * k) return
        val wd = sizeX(d); val hd = sizeY(d)
        val t = spawn(d.x + rand(-5f, 5f) * k, d.y - hd / 4, wd * rand(.3f, .5f), .2f, 0f)
        t.sx = .1f; t.sy = d.vy * .01f * .6f
        t.parent = d
        d.mass -= t.mass
        d.lastTx = d.x; d.lastTy = d.y
        d.nextTrail = rand(20f, 30f) * k
    }

    private fun endWipe(d: WaterDrop) {
        val wp = d.wipe
        if (wp != null && wp.end == null) wp.end = time
        d.wipe = null
    }

    private fun collide() {
        val cells = grid.cells; val gw = grid.gw; val gh = grid.gh; val cell = grid.size
        val list = woken
        woken = ArrayList()
        for (d in list) {
            d.awake = false
            if (d.dead) continue
            val cx = floor(d.x / cell).toInt(); val cy = floor(d.y / cell).toInt(); val md = mergeDistance(d)
            loop@ for (gy in cy - 1..cy + 1) {
                for (gx in cx - 1..cx + 1) {
                    if (gx < 0 || gy < 0 || gx >= gw || gy >= gh) continue
                    val bucket = cells[gx + gy * gw]
                    var idx = 0
                    while (idx < bucket.size) {
                        val o = bucket[idx++]
                        if (o === d || o.dead || o.parent === d || d.parent === o || (d.parent != null && d.parent === o.parent)) continue
                        if (hypot(d.x - o.x, d.y - o.y) >= md + mergeDistance(o)) continue
                        val big = if (d.mass >= o.mass) d else o; val small = if (big === d) o else d
                        val m = big.mass + small.mass
                        big.vx = (big.vx * big.mass + small.vx * small.mass) / m
                        big.vy = (big.vy * big.mass + small.vy * small.mass) / m
                        big.density = (big.density * big.mass + small.density * small.mass) / m
                        big.mass = min(m, massCap(big))
                        big.ice = if (big.ice > 0) (big.ice * (m - small.mass) + small.ice * small.mass) / m else 0f
                        if (big.ice < 1e-3f) big.ice = 0f
                        big.speck = big.speck && small.speck
                        small.dead = true
                        urgent = true
                        wake(big)
                        if (small === d) break
                    }
                    if (d.dead) break@loop
                }
            }
        }
    }

    fun absorb(segs: FloatList, pad: Float) = grid.alongSegments(segs, pad, maxR, { sizeX(it) / 4 }) { kill(it) }
    fun near(x: Float, y: Float, extra: Float): WaterDrop? = grid.at(x, y, extra) { sizeX(it) / 4 }
    private fun massCap(d: WaterDrop) = (maxSize * k * d.density).let { it * it }
    private fun mergeDistance(d: WaterDrop) = sizeX(d) * (1 + d.sx) * .16f
    fun drawFog(ctx: NebbiaSegments, hold: Float, refog: Float) = trails.draw(ctx, time, hold, refog)

    fun instances(out: FloatList): FloatList {
        changed = urgent || time - fieldAt >= FIELD_EVERY
        if (!changed) return out
        urgent = false; fieldAt = time
        out.clear()
        var mr = 0f
        for (d in drops) {
            val s = sqrt(max(0f, d.mass)) / d.density; val wd = (d.sx + 1) * s; val hd = (d.sy + 1) * s
            if (wd < 2 || d.dead) continue
            out.add(d.x, d.y, wd * 2, hd * 2, wd / 50, 1f)
            mr = max(mr, wd / 4)
        }
        maxR = mr + 2 * k
        return out
    }
}

// ---------------------------------------------------------------------------------------------
// 窗外的落雪（两层远近）

private class Falling(var x: Float, var y: Float, var r: Float, var rot: Float, var spin: Float, var row: Int, var vy: Float, var sa: Float, var sf: Float, var sp: Float)
private class FallLayer(val n: Int, val r0: Float, val r1: Float, val vy0: Float, val vy1: Float, val alpha: Float, val p: Float, val sw0: Float, val sw1: Float)
private val FALL_LAYERS = listOf(
    FallLayer(240, .9f, 1.7f, 45f, 75f, .3f, .2f, 1f, 3f),
    FallLayer(70, 2f, 3.2f, 95f, 140f, .5f, .55f, 2f, 5f),
)
private fun gustOf(wind: Float) = wind * (1 + .5f * (wind - 1))
internal fun nebbiaSnowSlant(wind: Float) = -.45f * max(0f, gustOf(wind))

private class NebbiaSnowFall(private val rows: Int) {
    private val layers = FALL_LAYERS.map { ArrayList<Falling>() }
    private var w = 0f; private var h = 0f; private var k = 1f
    fun resize(width: Float, height: Float) { w = width; h = height; k = height / 1000; for (l in layers) l.clear() }
    val count get() = layers[0].size + layers[1].size
    fun step(dt: Float, amount: Float, wind: Float) {
        val slant = nebbiaSnowSlant(wind); val area = w * h / (1280 * 720)
        FALL_LAYERS.forEachIndexed { li, spec ->
            val list = layers[li]; val want = (spec.n * amount * area).roundToInt()
            while (list.size < want) list += make(li, rnd() * h)
            while (list.size > want) list.removeAt(list.size - 1)
            val m = 20 * k
            for (f in list) {
                f.y += f.vy * dt
                f.x += f.vy * slant * dt
                f.rot += f.spin * dt
                if (f.y > h + m) { val n = make(li, -m); f.x = n.x; f.y = n.y; f.r = n.r; f.rot = n.rot; f.spin = n.spin; f.row = n.row; f.vy = n.vy; f.sa = n.sa; f.sf = n.sf; f.sp = n.sp }
                if (f.x < -m) f.x += w + 2 * m else if (f.x > w + m) f.x -= w + 2 * m
            }
        }
    }
    private fun make(li: Int, y: Float): Falling {
        val spec = FALL_LAYERS[li]
        return Falling(rnd() * w, y, rand(spec.r0, spec.r1) * k, rnd() * TAU_S, rand(-.6f, .6f), (rnd() * rows).toInt().coerceAtMost(rows - 1),
            rand(spec.vy0, spec.vy1) * k, rand(spec.sw0, spec.sw1) * k, rand(.8f, 1.6f), rnd() * TAU_S)
    }
    fun pack(out: FloatArray, t: Float) {
        var o = 0
        FALL_LAYERS.forEachIndexed { li, spec ->
            for (f in layers[li]) {
                out[o] = f.x + sin(t * f.sf + f.sp) * f.sa; out[o + 1] = f.y; out[o + 2] = f.r; out[o + 3] = f.rot
                out[o + 4] = 0f; out[o + 5] = f.row.toFloat(); out[o + 6] = spec.alpha; out[o + 7] = spec.p
                out[o + 8] = 1f; out[o + 9] = 1f
                o += FLAKE_FLOATS
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 粘在玻璃上的雪花

private class Flake(
    var x: Float, var y: Float, val r: Float, var rot: Float, val spin: Float, val kind: FlakeKind,
    val app: Float, val ox: Float, val oy: Float, val curl: Float, val ff: Float, val fa: Float, val fp: Float,
    val hold: Float, val dur: Float,
) {
    var age = 0f; var melt = 0f; var water = 0f
    var drops: Array<WaterDrop?>? = null
    var quick = false
}

private const val APPROACH_Z = 5f
private const val QUICK_MELT = .25f
private const val PEN_FLOATS = 5
private val KIND_TYPES = List(7) { FlakeType.CLUMP } + List(5) { FlakeType.STAR }

private fun waterOf(r: Float, k: Float) = (4 * 4.5f * ln(1 + r / k / 2.5f) * k).let { it * it }

private fun packFlake(f: Flake, out: FloatArray, o: Int) {
    var x = f.x; var y = f.y; var r = f.r; var scx = 1f; var scy = 1f; var alpha = .92f; var focus = 1f
    val p = min(1f, f.age / f.app)
    if (p < 1) {
        val q = (1 - p).pow(1.2f); val bend = sin(PI.toFloat() * p) * f.curl; val fl = f.fa * q
        x += f.ox * q - f.oy * bend + sin(f.age * f.ff + f.fp) * fl
        y += f.oy * q + f.ox * bend + cos(f.age * f.ff * .7f + f.fp) * fl
        val s = 1 / (1 + (APPROACH_Z - 1) * (1 - p))
        r *= s; focus = (s - 1 / APPROACH_Z) / (1 - 1 / APPROACH_Z)
        alpha *= min(1f, p / .15f) * (.35f + .65f * focus)
    } else {
        val e = exp(-(f.age - f.app) * 14)
        scx = 1 + .07f * e; scy = 1 - .08f * e
        y -= f.r * .1f * f.melt
    }
    out[o] = x; out[o + 1] = y; out[o + 2] = r; out[o + 3] = f.rot
    out[o + 4] = min(f.melt * (FLAKE_STAGES - 1), FLAKE_STAGES - 1.001f); out[o + 5] = f.kind.row.toFloat(); out[o + 6] = alpha; out[o + 7] = focus
    out[o + 8] = scx; out[o + 9] = scy
}

internal class NebbiaSnow {
    private val kinds = KIND_TYPES.mapIndexed { i, t -> buildFlakeKind(t, i) }
    private val beads = List(3) { buildFlakeKind(FlakeType.BEAD, KIND_TYPES.size + it) }
    private val byType = mapOf(FlakeType.CLUMP to kinds.filter { it.type == FlakeType.CLUMP }, FlakeType.STAR to kinds.filter { it.type == FlakeType.STAR })
    var inst = FloatArray(0); private set
    private val water = NebbiaSnowWater()
    private val fall = NebbiaSnowFall(KIND_TYPES.size)
    private val flakes = ArrayList<Flake>()
    private var spawnAcc = 0f
    private var w = 0f; private var h = 0f; private var k = 1f
    private var clock = 0f; private var wetAt = Float.NEGATIVE_INFINITY
    private val sweepBox = FloatArray(4)
    val rows get() = kinds.size + beads.size

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        w = width; h = height; k = height / 1000
        water.resize(width, height)
        fall.resize(width, height)
        flakes.clear()
    }

    /** 图集只用一次：生成后把各阶段的像素丢掉。 */
    fun atlas(): ByteBuffer {
        val all = kinds + beads
        val buf = buildFlakeAtlas(all)
        for (kd in all) kd.stages = null
        return buf
    }

    fun step(dt: Float, t: NebbiaTuning, sweeps: FloatList, wet: FloatList, wind: Float, outside: Boolean) {
        fall.step(dt, if (outside) t.snow else 0f, wind)
        spawnAcc += dt * t.snow * 25 * w * h / (1280 * 720)
        while (spawnAcc >= 1) { flakes += newFlake(t, wind); spawnAcc -= 1 }
        boxOf(sweeps)
        for (i in flakes.indices.reversed()) {
            val f = flakes[i]
            val landing = f.age < f.app
            f.age += dt
            if (f.age < f.app) { f.rot += f.spin * (1 - f.age / f.app) * dt; continue }
            if (landing && landsInWater(f, sweeps, wet)) f.quick = true
            if (f.quick) f.melt = min(1f, f.melt + dt / QUICK_MELT)
            val gone = if (f.quick) f.melt >= 1 else wiped(f, sweeps) || (f.age >= f.app + f.hold && melt(f, dt * t.snowMelt))
            if (gone) { flakes[i] = flakes[flakes.size - 1]; flakes.removeAt(flakes.size - 1) }
        }
        water.step(dt)
        clock += dt
        if (sweeps.size > 0) water.absorb(sweeps, 0f)
        if (wet.size > 0 && clock - wetAt >= .05f) { wetAt = clock; water.absorb(wet, 3 * k) }
    }

    private fun newFlake(t: NebbiaTuning, wind: Float): Flake {
        val type = if (rnd() < .6f) FlakeType.CLUMP else FlakeType.STAR
        val pool = byType.getValue(type)
        val r = (if (rnd() < .3f) rand(4.5f, 6f) else rand(2.5f, 4.5f)) * k * t.snowSize
        val app = rand(2f, 3.2f) / (.75f + .25f * wind); val fallD = rand(45f, 75f) * k * app; val calm = 1 / (.6f + .4f * wind)
        return Flake(
            rnd() * w, rnd() * h, r, rnd() * TAU_S, rand(-1.33f, 1.33f) * (.7f + .3f * wind),
            pool[(rnd() * pool.size).toInt().coerceAtMost(pool.size - 1)],
            app, rand(-15f, 15f) * k - nebbiaSnowSlant(wind) * fallD, -fallD,
            rand(-.2f, .2f) * calm, rand(1.5f, 3.5f), rand(1f, 4f) * k * calm, rnd() * TAU_S,
            .3f + rnd().pow(2.5f) * 7, rand(2.5f, 4.5f) + r / k * .18f,
        )
    }

    private fun melt(f: Flake, amount: Float): Boolean {
        f.melt = min(1f, f.melt + amount / f.dur)
        val total = waterOf(f.r, k) * f.melt; val delta = total - f.water
        f.water = total
        val ds = f.drops
        if (ds == null && f.melt > .12f) {
            f.drops = Array(f.kind.lumps.size) { j ->
                val l = f.kind.lumps[j]
                val (x, y) = lumpAt(f, l)
                water.spawn(x, y, sqrt(max(1f, total * l.w)), 1f, 0f).also { it.pinned = true; it.pinX = x; it.pinY = y }
            }
        } else if (ds != null) {
            val lumps = f.kind.lumps
            var sw = 0f
            for (j in ds.indices) { val d = ds[j]; if (d != null && d.dead) ds[j] = null else if (d != null) sw += lumps[j].w }
            for (j in ds.indices) { val d = ds[j] ?: continue; d.mass += delta * lumps[j].w / (if (sw == 0f) 1f else sw); water.grew(d) }
        }
        if (f.melt < 1) return false
        f.drops?.forEach { it?.pinned = false }
        return true
    }

    private fun lumpAt(f: Flake, l: Lump): Pair<Float, Float> {
        val s = f.r * 2 / (FLAKE_SPRITE * FLAKE_FILL) * FLAKE_R; val c = cos(f.rot); val sn = sin(f.rot)
        return Pair(f.x + (l.x * c - l.y * sn) * s, f.y + (l.x * sn + l.y * c) * s + f.r * .25f)
    }

    private fun landsInWater(f: Flake, sweeps: FloatList, wet: FloatList): Boolean {
        if (touches(f, sweeps) || touches(f, wet)) return true
        val d = water.near(f.x, f.y, f.r * .6f)
        if (d != null) { d.mass += waterOf(f.r, k); water.wake(d) }
        return d != null
    }

    private fun touches(f: Flake, segs: FloatList): Boolean {
        var p = 0
        while (p + 4 < segs.size) { if (nebbiaSegDist(f.x, f.y, segs.a, p) < segs[p + 4] / 2 + f.r * .6f) return true; p += PEN_FLOATS }
        return false
    }

    private fun boxOf(segs: FloatList) {
        val b = sweepBox
        b[0] = Float.POSITIVE_INFINITY; b[1] = Float.POSITIVE_INFINITY; b[2] = Float.NEGATIVE_INFINITY; b[3] = Float.NEGATIVE_INFINITY
        val s = segs.a
        var p = 0
        while (p + 4 < segs.size) {
            val hw = s[p + 4] / 2
            b[0] = min(b[0], min(s[p] - hw, s[p + 2] - hw)); b[1] = min(b[1], min(s[p + 1] - hw, s[p + 3] - hw))
            b[2] = max(b[2], max(s[p] + hw, s[p + 2] + hw)); b[3] = max(b[3], max(s[p + 1] + hw, s[p + 3] + hw))
            p += PEN_FLOATS
        }
    }

    private fun wiped(f: Flake, sweeps: FloatList): Boolean {
        val b = sweepBox; val m = f.r * .6f
        if (f.x + m < b[0] || f.x - m > b[2] || f.y + m < b[1] || f.y - m > b[3]) return false
        var p = 0
        while (p + 4 < sweeps.size) {
            if (nebbiaSegDist(f.x, f.y, sweeps.a, p) <= sweeps[p + 4] / 2 + f.r * .6f) {
                f.drops?.forEach { if (it != null) water.kill(it) }
                return true
            }
            p += PEN_FLOATS
        }
        return false
    }

    fun drawFog(ctx: NebbiaSegments, t: NebbiaTuning) = water.drawFog(ctx, t.hold, t.refog)
    fun instances(out: FloatList) = water.instances(out)
    val changed get() = water.changed

    /** 打包雪花层：窗外落雪、粘着的雪花、结冰的水珠、写字留下的冰珠；返回个数（数据在 [inst]）。 */
    fun flakeInstances(inkIce: FloatList?): Int {
        val nFall = fall.count
        var nIce = 0
        for (d in water.drops) if (d.ice > 0 && !d.dead) nIce++
        val nInk = (inkIce?.size ?: 0) / 6
        val total = nFall + flakes.size + nIce + nInk
        if (inst.size < total * FLAKE_FLOATS) inst = FloatArray(((total * 1.5f).toInt() + 1) * FLAKE_FLOATS)
        val buf = inst
        fall.pack(buf, clock)
        var o = nFall * FLAKE_FLOATS
        for (f in flakes) { packFlake(f, buf, o); o += FLAKE_FLOATS }
        for (d in water.drops) {
            if (!(d.ice > 0) || d.dead) continue
            val kind = beads[floor(d.rot * 10).toInt().mod(beads.size)]
            val r = water.sizeX(d) / 4
            buf[o] = d.x; buf[o + 1] = d.y + r * (.42f + .2f * d.sy); buf[o + 2] = r * 1.05f; buf[o + 3] = d.rot + d.tilt
            buf[o + 4] = min((1 - d.ice) * (FLAKE_STAGES - 1), FLAKE_STAGES - 1.001f); buf[o + 5] = kind.row.toFloat()
            buf[o + 6] = .9f * min(1f, d.ice * 5); buf[o + 7] = 1f
            buf[o + 8] = 1 + d.sx * .5f; buf[o + 9] = 1 + d.sy * .5f
            o += FLAKE_FLOATS
        }
        if (inkIce != null) {
            val s = inkIce.a
            for (i in 0 until nInk) {
                val q = i * 6; val frozen = s[q + 3]
                buf[o] = s[q]; buf[o + 1] = s[q + 1]; buf[o + 2] = s[q + 2]; buf[o + 3] = s[q + 4]
                buf[o + 4] = min((1 - frozen) * (FLAKE_STAGES - 1), FLAKE_STAGES - 1.001f)
                buf[o + 5] = beads[floor(abs(s[q + 4]) * 10).toInt().mod(beads.size)].row.toFloat()
                buf[o + 6] = .9f * min(1f, frozen * 5) * s[q + 5]; buf[o + 7] = 1f
                buf[o + 8] = 1f; buf[o + 9] = 1f
                o += FLAKE_FLOATS
            }
        }
        return total
    }
}
