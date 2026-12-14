// olbyine：绘光的精灵批。CPU 上把一层的四边形（位置、贴图坐标、预乘颜色）攒成一串，GL 线程一次传上去画。
// 贴图都是白色 + 透明度：点（光晕、浮尘、星）、散景、四芒星、拉丝，另有一条线的横截面给描线用；字各行一张。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 共用贴图集（R8，1024×512）里各块的贴图坐标 u0, v0, u1, v1。 */
internal object LAtlas {
    const val W = 1024
    const val H = 512
    private fun r(x: Int, y: Int, w: Int, h: Int) = floatArrayOf(x.toFloat() / W, y.toFloat() / H, (x + w).toFloat() / W, (y + h).toFloat() / H)
    val DOT = r(0, 0, 128, 128)
    val BOKEH = r(128, 0, 128, 128)
    val STAR = r(256, 0, 256, 256)
    val STREAK = r(512, 0, 512, 32)
    /** 描线的横截面：u 取中间一列，v 从一边到另一边。 */
    val LINE = floatArrayOf(4.5f / W, 160f / H, 4.5f / W, 224f / H)
    /** 描线圆头：中间一半实、外圈线性收掉的圆盘（与 LINE 的横截面一致）。 */
    val CAP = r(16, 160, 64, 64)

    /** 画出贴图集（白色写在透明度里）。 */
    fun build(): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun radial(cx: Float, cy: Float, r: Float, stops: FloatArray, alphas: FloatArray) {
            p.shader = RadialGradient(cx, cy, r, IntArray(alphas.size) { (alphas[it] * 255).toInt() shl 24 or 0xffffff }, stops, Shader.TileMode.CLAMP)
        }
        // 点：128 的径向渐变。
        radial(64f, 64f, 64f, floatArrayOf(0f, .18f, .45f, 1f), floatArrayOf(1f, .72f, .2f, 0f))
        c.drawRect(0f, 0f, 128f, 128f, p)
        // 散景：边缘亮一圈的圆盘。
        radial(192f, 64f, 64f * .96f, floatArrayOf(0f, .78f, .9f, 1f), floatArrayOf(.35f, .42f, .75f, 0f))
        c.drawCircle(192f, 64f, 64f * .96f, p)
        // 四芒星：光晕 + 四条长芒 + 四条短斜芒（相加）。
        val sr = 128f
        c.save()
        c.clipRect(256f, 0f, 512f, 256f)
        radial(256f + sr, sr, sr * .5f, floatArrayOf(0f, .12f, .4f, 1f), floatArrayOf(1f, .8f, .14f, 0f))
        c.drawRect(256f, 0f, 512f, 256f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        fun ray(angle: Double, length: Float, thickness: Float, alpha: Float) {
            c.save()
            c.translate(256f + sr, sr)
            c.rotate((angle * 180 / PI).toFloat())
            p.shader = LinearGradient(0f, 0f, length, 0f, (alpha * 255).toInt() shl 24 or 0xffffff, 0x00ffffff, Shader.TileMode.CLAMP)
            val path = Path().apply { moveTo(0f, -thickness); lineTo(length, 0f); lineTo(0f, thickness); close() }
            c.drawPath(path, p)
            c.restore()
        }
        for (i in 0 until 4) ray(PI / 2 * i, sr * .98f, 256 * .018f, .95f)
        for (i in 0 until 4) ray(PI / 2 * i + PI / 4, sr * .42f, 256 * .01f, .45f)
        p.xfermode = null
        c.restore()
        // 拉丝：横竖两个三角渐变相乘。
        val streak = Bitmap.createBitmap(512, 32, Bitmap.Config.ARGB_8888)
        val sc = Canvas(streak)
        p.shader = LinearGradient(0f, 0f, 512f, 0f, intArrayOf(0x00ffffff, -1, 0x00ffffff), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        sc.drawRect(0f, 0f, 512f, 32f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        p.shader = LinearGradient(0f, 0f, 0f, 32f, intArrayOf(0x00ffffff, -1, 0x00ffffff), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        sc.drawRect(0f, 0f, 512f, 32f, p)
        p.xfermode = null
        p.shader = null
        c.drawBitmap(streak, 512f, 0f, p)
        streak.recycle()
        // 描线的横截面：中间一半实，两边各四分之一线性收掉（四边形按线宽的 1.33 倍外加一像素画）。
        for (y in 0 until 64) {
            val v = (y + .5f) / 64f
            val a = (minOf(v, 1 - v) / .25f).coerceIn(0f, 1f)
            p.color = ((a * 255).toInt() shl 24) or 0xffffff
            c.drawRect(0f, 160f + y, 9f, 161f + y, p)
        }
        radial(48f, 192f, 32f, floatArrayOf(0f, .5f, 1f), floatArrayOf(1f, 1f, 0f))
        c.drawRect(16f, 160f, 80f, 224f, p)
        p.shader = null
        return bmp
    }
}

/** 一层四边形：每个顶点 x, y, u, v, r·a, g·a, b·a, a（坐标是舞台像素）；按贴图分段。 */
internal class LQuads {
    var data = FloatArray(FLOATS_PER_QUAD * 512)
        private set
    var count = 0
        private set
    /** 每段的贴图与起始四边形序号。 */
    var runTex = IntArray(8); private set
    var runStart = IntArray(8); private set
    var runs = 0; private set

    fun clear() { count = 0; runs = 0 }

    fun texture(id: Int) {
        if (runs > 0 && runTex[runs - 1] == id) return
        if (runs == runTex.size) { runTex = runTex.copyOf(runs * 2); runStart = runStart.copyOf(runs * 2) }
        runTex[runs] = id
        runStart[runs] = count
        runs++
    }

    private fun ensure() {
        if ((count + 1) * FLOATS_PER_QUAD > data.size) data = data.copyOf(data.size * 2)
    }

    private fun vertex(o: Int, x: Float, y: Float, u: Float, v: Float, r: Float, g: Float, b: Float, a: Float) {
        val d = data
        d[o] = x; d[o + 1] = y; d[o + 2] = u; d[o + 3] = v
        d[o + 4] = r * a; d[o + 5] = g * a; d[o + 6] = b * a; d[o + 7] = a
    }

    /**
     * 一个精灵：锚点 (ax, ay)（0..1，相对宽高）落在 (x, y)，宽 w、高 h（贴图的横向是宽），绕锚点转 rot。
     */
    fun quad(x: Float, y: Float, w: Float, h: Float, ax: Float, ay: Float, rot: Float, uv: FloatArray, r: Float, g: Float, b: Float, a: Float) {
        if (a <= 0.002f || w == 0f || h == 0f) return
        ensure()
        val c = cos(rot)
        val s = sin(rot)
        val l = -ax * w
        val rr = (1 - ax) * w
        val t = -ay * h
        val bb = (1 - ay) * h
        val o = count * FLOATS_PER_QUAD
        vertex(o, x + l * c - t * s, y + l * s + t * c, uv[0], uv[1], r, g, b, a)
        vertex(o + 8, x + rr * c - t * s, y + rr * s + t * c, uv[2], uv[1], r, g, b, a)
        vertex(o + 16, x + rr * c - bb * s, y + rr * s + bb * c, uv[2], uv[3], r, g, b, a)
        vertex(o + 24, x + l * c - bb * s, y + l * s + bb * c, uv[0], uv[3], r, g, b, a)
        count++
    }

    /** 任意四边形（顺时针四个角：左上、右上、右下、左下）。 */
    fun quad4(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, uv: FloatArray, r: Float, g: Float, b: Float, a: Float) {
        if (a <= 0.002f) return
        ensure()
        val o = count * FLOATS_PER_QUAD
        vertex(o, x0, y0, uv[0], uv[1], r, g, b, a)
        vertex(o + 8, x1, y1, uv[2], uv[1], r, g, b, a)
        vertex(o + 16, x2, y2, uv[2], uv[3], r, g, b, a)
        vertex(o + 24, x3, y3, uv[0], uv[3], r, g, b, a)
        count++
    }

    /** 描线的圆头：与横截面同样收边的圆盘，直径同描线四边形的宽。 */
    fun cap(x: Float, y: Float, width: Float, r: Float, g: Float, b: Float, a: Float) {
        val d = width * 1.33f + 1f
        quad(x, y, d, d, .5f, .5f, 0f, LAtlas.CAP, r, g, b, a)
    }

    /** 一段描线（横截面贴图，两端不加帽）。 */
    fun segment(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, r: Float, g: Float, b: Float, a: Float) {
        val len = hypot(x1 - x0, y1 - y0)
        if (len < 1e-3f) return
        quad((x0 + x1) / 2, (y0 + y1) / 2, len, width * 1.33f + 1f, .5f, .5f, kotlin.math.atan2(y1 - y0, x1 - x0), LAtlas.LINE, r, g, b, a)
    }

    companion object {
        const val FLOATS_PER_QUAD = 32
    }
}
