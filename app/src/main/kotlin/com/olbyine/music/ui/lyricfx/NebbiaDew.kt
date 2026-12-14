// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的「凝露」玻璃：nebbiaCondensation.ts（一层很密的细小冷凝水珠，一颗颗慢慢渗出来，手指擦过的地方过几秒再长回来）
// 和 nebbiaFireflies.ts（凝露玻璃上停着的萤火虫：飞过来落下、爬一爬、一闪一闪，再飞走）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private class Droplet(var x: Float, var y: Float, var r: Float, var sy: Float, var born: Float, var life: Float, var full: Boolean)

private const val AREA_PER_DROP = 81f
private const val MAX_DEW = 1.5f
private const val FIRST_FILL = 10f
private const val GROW = 6f
private const val FADE = 4f
private const val LIFE_MIN = 12.5f
private const val LIFE_SPAN = 25f
private const val UPDATE_EVERY = .05f
private const val CELL = 24f
private const val REGROW_MIN = 2f
private const val REGROW_SPAN = 4f

internal class NebbiaCondensation {
    private var list = ArrayList<Droplet>()
    private var inst = FloatArray(0)
    private val rng = FxRng(9191)
    private fun r() = rng.next().toFloat()
    private var w = 0f
    private var h = 0f
    var time = 0f; private set
    private var sinceUpdate = 0f
    private var lastSize = -1f
    private var lastCount = -1
    private var dirty = true
    var changed = true; private set
    private var cells: Array<MutableList<Int>> = emptyArray()
    private var cellOf = IntArray(0)
    private var gw = 1
    private var wetAt = Float.NEGATIVE_INFINITY
    /** 这一帧给精灵着色器的实例（x, y, w, h, size, alpha 一组），长度见 [count]。 */
    val out get() = inst
    var count = 0; private set

    fun build(width: Float, height: Float) {
        w = width; h = height
        time = 0f
        wetAt = Float.NEGATIVE_INFINITY
        val n = (width * height / AREA_PER_DROP * MAX_DEW).roundToInt()
        list = ArrayList(n)
        repeat(n) { list += spawn(r() * FIRST_FILL) }
        inst = FloatArray(n * 6)
        gw = kotlin.math.ceil(width / CELL).toInt() + 1
        cells = Array(gw * (kotlin.math.ceil(height / CELL).toInt() + 1)) { ArrayList() }
        cellOf = IntArray(n)
        list.forEachIndexed { i, d -> cellOf[i] = cellAt(d.x, d.y); cells[cellOf[i]].add(i) }
        dirty = true
    }

    private fun cellAt(x: Float, y: Float): Int {
        val gh = cells.size / gw
        return min(gw - 1, max(0, floor(x / CELL).toInt())) + min(gh - 1, max(0, floor(y / CELL).toInt())) * gw
    }

    fun touchInk(sweeps: FloatList?, wet: FloatList?, size: Float) {
        if (sweeps != null && sweeps.size > 0) wipe(sweeps, 0f, size)
        if (wet == null || wet.size == 0 || time - wetAt < UPDATE_EVERY) return
        wetAt = time
        wipe(wet, 2f, size)
    }

    private fun wipe(segs: FloatList, pad: Float, size: Float) {
        if (cells.isEmpty()) return
        val gh = cells.size / gw
        val a = segs.a
        var p = 0
        while (p + 4 < segs.size) {
            val m = a[p + 4] / 2 + pad + 5 * size
            val x0 = max(0, floor((min(a[p], a[p + 2]) - m) / CELL).toInt()); val x1 = min(gw - 1, floor((max(a[p], a[p + 2]) + m) / CELL).toInt())
            val y0 = max(0, floor((min(a[p + 1], a[p + 3]) - m) / CELL).toInt()); val y1 = min(gh - 1, floor((max(a[p + 1], a[p + 3]) + m) / CELL).toInt())
            for (gy in y0..y1) for (gx in x0..x1) for (i in cells[gx + gy * gw]) {
                val d = list[i]
                if (i >= lastCount || d.born > time + REGROW_MIN * .5f || nebbiaSegDist(d.x, d.y, a, p) >= a[p + 4] / 2 + pad + d.r * size) continue
                if (d.born <= time) d.full = false
                d.born = time + REGROW_MIN + r() * REGROW_SPAN
            }
            p += 5
        }
    }

    private fun spawn(born: Float): Droplet {
        val y = h * (1 - r().pow(1.4f)); val low = y / max(1f, h)
        val rad = if (r() < .06f + .08f * low) 3 + r() * (.55f + .7f * low) else 1.2f + r().pow(1.5f) * (1.35f + .4f * low)
        return Droplet(r() * w, y, rad, 1 + r() * .2f, born, LIFE_MIN + r() * LIFE_SPAN, false)
    }

    fun instances(dt: Float, dew: Float, size: Float) {
        time += min(dt, .1f)
        sinceUpdate += min(dt, .1f)
        val now = time
        val n = min(list.size, (list.size * dew / MAX_DEW).roundToInt())
        count = n
        val resized = size != lastSize
        var ch = dirty || resized || n != lastCount
        if (!ch && sinceUpdate < UPDATE_EVERY) { changed = false; return }
        sinceUpdate = 0f
        if (resized) for (d in list) d.full = false
        for (i in 0 until n) {
            var d = list[i]
            if (now - d.born > GROW + d.life + FADE) {
                d = spawn(now + r() * 3); list[i] = d
                val c = cellAt(d.x, d.y)
                cells[cellOf[i]].remove(i)
                cells[c].add(i)
                cellOf[i] = c
            }
            val age = now - d.born
            val full = age >= GROW && age <= GROW + d.life
            if (full && d.full) continue
            val grow = nClamp(age / GROW); val fade = nClamp((GROW + d.life + FADE - age) / FADE)
            val rr = d.r * size * sqrt(grow) * sqrt(fade)
            val wd = if (rr < .5f) 0f else rr * 8; val o = i * 6
            inst[o] = d.x; inst[o + 1] = d.y; inst[o + 2] = wd; inst[o + 3] = wd * d.sy; inst[o + 4] = wd / 100; inst[o + 5] = 1f
            d.full = full
            ch = true
        }
        lastSize = size
        lastCount = n
        dirty = false
        changed = ch
    }
}

// ---------------------------------------------------------------------------------------------
// 流萤

internal const val FIREFLY_FLOATS = 12
internal object NebbiaFireflyParams { const val COUNT = 100f; const val SIZE = 1f; const val HALO = 2f; const val SPEED = 1f; const val GLOW = 1f }

private class Fly(
    var x: Float, var y: Float, val r: Float,
    val app: Float, val ox: Float, val oy: Float, val zig: Float, val zf: Float, val fp: Float,
    val hold: Float, val leave: Float, val dir: Float, val far: Float, var age: Float,
    var crawl: Float, val blink: Float, val bp: Float, val tint: Int,
    var px: Float, var py: Float, var head: Float,
)

private const val TAU = (PI * 2).toFloat()
private const val GLOW_END = .4f
private const val HOLD_AVG = 4.5f * (7.5f - 1 + GLOW_END + .05f)

private fun fSmooth(t: Float) = t * t * (3 - 2 * t)
private fun turn(a: Float, b: Float, t: Float) = a + atan2(sin(b - a), cos(b - a)) * t

internal class NebbiaFireflies {
    private var flies = ArrayList<Fly>()
    var out = FloatArray(0); private set
    private var w = 0f; private var h = 0f; private var k = 1f
    private var spawnAcc = 0f
    private val rnd = java.util.Random()
    private fun rand(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    private var palette = arrayOf(
        floatArrayOf(1f, .81f, .54f), floatArrayOf(.54f, .8f, 1f), floatArrayOf(.8f, .54f, 1f), floatArrayOf(1f, .68f, .32f), floatArrayOf(1f, .95f, .85f),
    )

    fun setPalette(la: FloatArray, lb: FloatArray, lc: FloatArray) {
        val theme = arrayOf(la, lb, lc).map { c -> val m = max(max(c[0], c[1]), max(c[2], .05f)); FloatArray(3) { c[it] / m } }
        palette = arrayOf(theme[0], theme[1], theme[2], palette[3], palette[4])
    }

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        val first = w == 0f
        val sx = width / (if (w == 0f) width else w); val sy = height / (if (h == 0f) height else h)
        w = width; h = height; k = height / 1000
        if (first) {
            val want = (NebbiaFireflyParams.COUNT * width * height / (1280 * 720)).roundToInt()
            flies = ArrayList(want)
            repeat(want) {
                val f = spawn()
                f.age = rnd.nextFloat() * (f.app + f.hold + f.leave); f.px = Float.NaN; f.py = Float.NaN
                flies += f
            }
            return
        }
        for (f in flies) { f.x *= sx; f.y *= sy; f.px *= sx; f.py *= sy }
    }

    private fun spawn(): Fly {
        val s = NebbiaFireflyParams.SPEED
        val a = rnd.nextFloat() * TAU; val dd = rand(80f, 220f) * k
        val x = rnd.nextFloat() * w; val y = rnd.nextFloat() * h; val ox = cos(a) * dd; val oy = sin(a) * dd - rand(0f, 50f) * k
        val app = rand(1.5f, 3f) / s; val blink = rand(3f, 6f); val flashes = 5 + rnd.nextInt(6)
        return Fly(
            x, y, (if (rnd.nextFloat() < .3f) rand(4.5f, 6f) else rand(2.5f, 4.5f)) * k * NebbiaFireflyParams.SIZE,
            app, ox, oy, rand(12f, 30f) * k, rand(1.2f, 2.2f), rnd.nextFloat() * TAU,
            blink * (flashes - 1 + GLOW_END + .05f), rand(.8f, 1.4f) / s, rnd.nextFloat() * TAU, rand(120f, 260f) * k, 0f,
            rnd.nextFloat() * TAU, blink, (1 - (app / blink) % 1) % 1, rnd.nextInt(5),
            x + ox, y + oy, atan2(-oy, -ox),
        )
    }

    /** 走一步，返回这一帧要画几只（数据在 [out]）。 */
    fun step(dt: Float): Int {
        if (w == 0f || h == 0f) return 0
        val want = NebbiaFireflyParams.COUNT * w * h / (1280 * 720)
        val life = 3.35f / NebbiaFireflyParams.SPEED + HOLD_AVG
        spawnAcc += dt * want / life
        while (spawnAcc >= 1) { flies += spawn(); spawnAcc -= 1 }
        var n = 0
        for (f in flies) { f.age += dt; if (f.age < f.app + f.hold + f.leave) flies[n++] = f }
        while (flies.size > n) flies.removeAt(flies.size - 1)
        if (out.size < n * FIREFLY_FLOATS) out = FloatArray(((n * 1.5f).toInt() + 1) * FIREFLY_FLOATS)
        for (i in 0 until n) pack(flies[i], i * FIREFLY_FLOATS, dt)
        return n
    }

    private fun pack(f: Fly, o: Int, dt: Float) {
        var x = f.x; var y = f.y; var sc = 1f; var alpha = .92f; var focus = 1f; var flap: Float
        val p = min(1f, f.age / f.app); val lt = (f.age - f.app - f.hold) / f.leave
        if (p < 1) {
            val c = TAU * 2.5f
            val pe = nClamp(p + .85f * (sin(c * p + f.fp) - sin(f.fp) * (1 - p) - sin(c + f.fp) * p) / c); val q = (1 - pe) * (1 - pe)
            val l = hypot(f.ox, f.oy).let { if (it == 0f) 1f else it }; val nx = -f.oy / l; val ny = f.ox / l
            val z = f.zig * (1 - pe) * (sin(f.age * f.zf * TAU + f.fp) + .5f * sin(f.age * f.zf * 2.7f * TAU + f.fp * 2))
            x += f.ox * q + nx * z; y += f.oy * q + ny * z
            sc = .7f + .3f * p; alpha *= .45f + .55f * p; focus = p
            flap = (.6f + .4f * abs(sin(f.age * 47 + f.fp))) * (1 - p.pow(4))
        } else if (lt < 0) {
            val st = f.age - f.app; val go = fSmooth(nClamp((sin(st * .9f + f.fp) - .2f) / .4f))
            f.crawl += (rnd.nextFloat() - .5f) * .78f * sqrt(dt)
            f.x += cos(f.crawl) * 7 * k * go * dt; f.y += sin(f.crawl) * 7 * k * go * dt
            x = f.x; y = f.y
            flap = .35f * max(0f, sin(st * 1.7f + f.fp * 3) - .94f) / .06f * abs(sin(st * 40))
        } else {
            val d = lt * lt * f.far; val wv = f.zig * .6f * lt * sin(f.age * f.zf * TAU + f.fp)
            x += cos(f.dir) * d - sin(f.dir) * wv
            y += sin(f.dir) * d + cos(f.dir) * wv
            sc = 1 - .3f * lt; focus = 1 - lt; alpha *= 1 - lt.pow(1.5f)
            flap = .6f + .4f * abs(sin(f.age * 47 + f.fp))
        }
        val mx = x - f.px; val my = y - f.py
        if (mx * mx + my * my > .0025f * k * k) f.head = turn(f.head, atan2(my, mx), min(1f, dt * 10))
        f.px = x; f.py = y
        val u = (f.age / f.blink + f.bp) % 1
        val glow = if (u < .15f) fSmooth(u / .15f) else if (u < GLOW_END) 1 - fSmooth((u - .15f) / (GLOW_END - .15f)) else 0f
        out[o] = x; out[o + 1] = y; out[o + 2] = f.r * sc; out[o + 3] = alpha
        out[o + 4] = focus; out[o + 5] = if (lt < 0) 1f else 1 - lt; out[o + 6] = f.head; out[o + 7] = flap
        out[o + 8] = glow * NebbiaFireflyParams.GLOW * (if (lt < 0) 1f else 1 - lt)
        val c = palette[f.tint]
        out[o + 9] = c[0]; out[o + 10] = c[1]; out[o + 11] = c[2]
    }
}
