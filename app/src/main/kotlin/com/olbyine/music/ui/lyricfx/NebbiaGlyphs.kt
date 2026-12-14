// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的字形：笔画骨架（nebbiaGlyphs.ts、nebbiaSkeleton.ts）。
// 上游有 AnimCJK 笔顺中线数据时优先用它，这里没带那份数据，一律按主题字体把字画到 96×96 小图上细化成骨架再描成折线；
// lucide 图标也没带，emoji 当普通字处理。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 一笔：折线点（em 坐标 0..1，y 向下）、累计长度、总长。 */
internal class GlyphStroke(val pts: List<FloatArray>, val cum: FloatArray, val len: Float)

internal class Glyph(val strokes: List<GlyphStroke>, val total: Float)

internal fun measureGlyph(polys: List<List<FloatArray>>): Glyph? {
    var total = 0f
    val strokes = polys.filter { it.size > 1 }.map { pts ->
        val cum = FloatArray(pts.size)
        for (i in 1 until pts.size) cum[i] = cum[i - 1] + hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1])
        GlyphStroke(pts, cum, cum.last())
    }.filter { it.len > .005f }
    for (s in strokes) total += s.len
    return if (strokes.isNotEmpty()) Glyph(strokes, total) else null
}

/** 笔画上弧长 s 处的点和法向：[x, y, nx, ny]。 */
internal fun pointAt(st: GlyphStroke, s: Float, out: FloatArray = FloatArray(4)): FloatArray {
    val pts = st.pts; val cum = st.cum
    var i = 1
    while (i < pts.size - 1 && cum[i] < s) i++
    val a = pts[i - 1]; val b = pts[i]
    val l = max(1e-6f, cum[i] - cum[i - 1]); val k = nClamp((s - cum[i - 1]) / l)
    val dx = (b[0] - a[0]) / l; val dy = (b[1] - a[1]) / l
    out[0] = a[0] + (b[0] - a[0]) * k; out[1] = a[1] + (b[1] - a[1]) * k; out[2] = -dy; out[3] = dx
    return out
}

/** 手写变形：整字轻微斜切、缩放、弯曲，每一笔再各自转一点、伸缩一点，加一点手抖。 */
internal fun warpGlyph(g: Glyph, rnd: () -> Float, j: Float): Glyph {
    if (j <= 0) return g
    fun r() = rnd() * 2 - 1
    val shear = r() * .16f * j; val sx = 1 + r() * .1f * j; val sy = 1 + r() * .1f * j
    val bx = r() * .035f * j; val by = r() * .035f * j; val px = rnd() * 6.28f; val py = rnd() * 6.28f
    fun whole(x: Float, y: Float): FloatArray {
        var u = (x - .5f) * sx; var v = (y - .5f) * sy
        u += v * shear
        u += bx * sin(v * PI.toFloat() * 1.6f + px)
        v += by * sin(u * PI.toFloat() * 1.6f + py)
        return floatArrayOf(u + .5f, v + .5f)
    }
    val sj = nClamp(8f / g.strokes.size, .35f, 1f)
    val polys = g.strokes.map { st ->
        val pts = st.pts; val n = pts.size
        val cx = pts.sumOf { it[0].toDouble() }.toFloat() / n; val cy = pts.sumOf { it[1].toDouble() }.toFloat() / n
        val rot = r() * .09f * j * sj; val len = 1 + r() * .1f * j * sj; val ox = r() * .022f * j * sj; val oy = r() * .022f * j * sj
        val cr = cos(rot); val sr = sin(rot); val x0 = pts[0][0]; val y0 = pts[0][1]
        val tremor = .006f * j; val tf = 18 + rnd() * 14; val tp = rnd() * 6.28f
        pts.mapIndexed { i, p ->
            var u = x0 + (p[0] - x0) * len; var v = y0 + (p[1] - y0) * len
            val du = u - cx; val dv = v - cy
            u = cx + du * cr - dv * sr + ox
            v = cy + du * sr + dv * cr + oy
            val a = pts[max(0, i - 1)]; val b = pts[min(n - 1, i + 1)]
            val tx = b[0] - a[0]; val ty = b[1] - a[1]; val tl = hypot(tx, ty).takeIf { it > 0 } ?: 1f
            val k = sin(st.cum[i] * tf + tp) * tremor
            whole(u - ty / tl * k, v + tx / tl * k)
        }
    }
    return measureGlyph(polys) ?: g
}

// ---------------------------------------------------------------------------------------------
// 骨架（nebbiaSkeleton.ts）：Zhang-Suen 细化 → 沿像素走成折线 → RDP 简化 → Chaikin 平滑

private const val SK = 96

private fun thin(img: ByteArray) {
    fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= SK || y >= SK) 0 else img[y * SK + x].toInt()
    val n = IntArray(8)
    val del = IntArray(SK * SK)
    var changed = true
    while (changed) {
        changed = false
        for (pass in 0..1) {
            var dn = 0
            for (y in 0 until SK) for (x in 0 until SK) {
                if (img[y * SK + x].toInt() == 0) continue
                n[0] = at(x, y - 1); n[1] = at(x + 1, y - 1); n[2] = at(x + 1, y); n[3] = at(x + 1, y + 1)
                n[4] = at(x, y + 1); n[5] = at(x - 1, y + 1); n[6] = at(x - 1, y); n[7] = at(x - 1, y - 1)
                val b = n.sum()
                if (b < 2 || b > 6) continue
                var a = 0
                for (i in 0 until 8) if (n[i] == 0 && n[(i + 1) % 8] != 0) a++
                if (a != 1) continue
                val keep = if (pass == 0) (n[0] * n[2] * n[4] != 0 || n[2] * n[4] * n[6] != 0) else (n[0] * n[2] * n[6] != 0 || n[0] * n[4] * n[6] != 0)
                if (keep) continue
                del[dn++] = y * SK + x
            }
            for (i in 0 until dn) img[del[i]] = 0
            if (dn > 0) changed = true
        }
    }
}

private val NBR = arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(-1, 0), intArrayOf(0, -1), intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(-1, -1), intArrayOf(1, -1))

private fun trace(img: ByteArray): List<List<FloatArray>> {
    fun on(x: Int, y: Int) = x >= 0 && y >= 0 && x < SK && y < SK && img[y * SK + x].toInt() == 1
    fun deg(x: Int, y: Int) = NBR.count { on(x + it[0], y + it[1]) }
    val seen = BooleanArray(SK * SK)
    val polys = ArrayList<List<FloatArray>>()
    fun isolated(p: List<IntArray>) = p.all { q -> NBR.all { d -> !on(q[0] + d[0], q[1] + d[1]) || p.any { it[0] == q[0] + d[0] && it[1] == q[1] + d[1] } } }
    fun walk(sx: Int, sy: Int) {
        var x = sx; var y = sy
        val p = arrayListOf(intArrayOf(x, y))
        seen[y * SK + x] = true
        var dir: IntArray? = null
        while (true) {
            var best: IntArray? = null; var bestScore = -9f
            for (d in NBR) {
                val nx = x + d[0]; val ny = y + d[1]
                if (!on(nx, ny) || seen[ny * SK + nx]) continue
                val score = if (dir != null) (d[0] * dir[0] + d[1] * dir[1]) / hypot(d[0].toFloat(), d[1].toFloat()) else 0f
                if (score > bestScore) { bestScore = score; best = intArrayOf(nx, ny, d[0], d[1]) }
            }
            if (best == null) break
            x = best[0]; y = best[1]; dir = intArrayOf(best[2], best[3])
            seen[y * SK + x] = true
            p += intArrayOf(x, y)
        }
        val f = p.map { floatArrayOf(it[0].toFloat(), it[1].toFloat()) }
        if (p.size >= 4) polys += f
        else if (isolated(p)) polys += if (f.size > 1) f else listOf(f[0], floatArrayOf(f[0][0] + 1, f[0][1] + 1))
    }
    for (y in 0 until SK) for (x in 0 until SK) if (img[y * SK + x].toInt() == 1 && deg(x, y) == 1 && !seen[y * SK + x]) walk(x, y)
    for (y in 0 until SK) for (x in 0 until SK) if (img[y * SK + x].toInt() == 1 && !seen[y * SK + x]) walk(x, y)
    return polys
}

private fun rdp(pts: List<FloatArray>, eps: Float): List<FloatArray> {
    if (pts.size < 3) return pts
    val a = pts[0]; val b = pts.last()
    val l = hypot(b[0] - a[0], b[1] - a[1]).takeIf { it > 0 } ?: 1f
    var idx = 0; var dmax = 0f
    for (i in 1 until pts.size - 1) {
        val d = abs((b[0] - a[0]) * (a[1] - pts[i][1]) - (a[0] - pts[i][0]) * (b[1] - a[1])) / l
        if (d > dmax) { dmax = d; idx = i }
    }
    return if (dmax > eps) rdp(pts.subList(0, idx + 1), eps).dropLast(1) + rdp(pts.subList(idx, pts.size), eps) else listOf(a, b)
}

private fun chaikin(input: List<FloatArray>, iterations: Int): List<FloatArray> {
    var pts = input
    var k = 0
    while (k < iterations && pts.size > 2) {
        val o = ArrayList<FloatArray>(pts.size * 2)
        o += pts[0]
        for (i in 0 until pts.size - 1) {
            val p = pts[i]; val q = pts[i + 1]
            o += floatArrayOf(p[0] * .75f + q[0] * .25f, p[1] * .75f + q[1] * .25f)
            o += floatArrayOf(p[0] * .25f + q[0] * .75f, p[1] * .25f + q[1] * .75f)
        }
        o += pts.last()
        pts = o; k++
    }
    return pts
}

/** 一个字的骨架笔画；画不出来时 null。只在一个线程里用（场景构建在后台线程一次做完）。 */
internal class NebbiaSkeleton(private val typeface: Typeface) {
    private val bmp = Bitmap.createBitmap(SK, SK, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bmp)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = SK * .78f; typeface = this@NebbiaSkeleton.typeface
    }
    private val px = IntArray(SK * SK)

    fun polys(ch: String): List<List<FloatArray>>? {
        canvas.drawColor(Color.BLACK)
        canvas.drawText(ch, SK / 2f, SK * .8f, paint)
        bmp.getPixels(px, 0, SK, 0, 0, SK, SK)
        val img = ByteArray(SK * SK) { if (Color.red(px[it]) > 110) 1 else 0 }
        thin(img)
        val polys = trace(img).map { p -> chaikin(rdp(p, 1.2f), 2).map { floatArrayOf(it[0] / SK, it[1] / SK) }.toMutableList() }
        for (p in polys) if (p[0][1] + p[0][0] * .6f > p.last()[1] + p.last()[0] * .6f) p.reverse()
        fun minOf(p: List<FloatArray>, axis: Int) = p.minOf { it[axis] }
        val sorted = polys.sortedWith { a, b -> ((minOf(a, 1) - minOf(b, 1)) * .6f + (minOf(a, 0) - minOf(b, 0))).let { if (it < 0) -1 else if (it > 0) 1 else 0 } }
        return sorted.takeIf { it.isNotEmpty() }
    }

    fun release() = bmp.recycle()
}

internal class NebbiaGlyphCache(typeface: Typeface) {
    private val skeleton = NebbiaSkeleton(typeface)
    private val cache = HashMap<String, Glyph?>()
    fun get(ch: String): Glyph? = cache.getOrPut(ch) {
        when {
            ch.isBlank() -> null
            isNebbiaIcon(ch) -> nebbiaIconPolys(ch.removePrefix(NEBBIA_ICON_PREFIX))?.let(::measureGlyph)
            else -> skeleton.polys(ch)?.let(::measureGlyph)
        }
    }
    fun release() = skeleton.release()
}
