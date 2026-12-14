package com.olbyine.music.ui.headphone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** 立体模型的外形。PHOTO 是旧的「照片轮廓膨胀」，其余是按耳机类型程序生成的模型。 */
enum class HeadphoneShape(val label: String) {
    OVER_EAR("包耳头戴"),
    ON_EAR("压耳头戴"),
    IN_EAR("入耳式"),
    EARBUD("平头耳塞"),
    TWS("真无线"),
    PHOTO("照片立体"),
}

/**
 * 程序生成的耳机模型：头梁、滑轨、耳罩、耳垫、腔体、导管、耳套、线材都是参数化的旋转体 / 扫掠管。
 * 产品图的用法：
 * - 取色：对抠好的图做 3 类聚类，最多的颜色做外壳，第二种做金属件，最暗的做耳垫 / 线材；
 * - 贴图：图里「最胖」的部分（距离变换最大处，一般就是耳罩外壳或入耳腔体面板）裁成圆形，
 *   贴到耳罩外侧 / 入耳面板 / 耳塞后壳上。
 */
internal object HeadphoneModels {
    /** 每个顶点：位置 3、法线 3、贴图坐标 2、颜色 3、贴图权重 1、光泽 1。 */
    const val STRIDE = 13

    class Parts(val vertices: FloatBuffer, val indices: ShortBuffer, val decal: Bitmap?)

    data class Mat(val r: Float, val g: Float, val b: Float, val gloss: Float)

    class Palette(val shell: Mat, val accent: Mat, val metal: Mat, val pad: Mat, val grill: Mat, val cable: Mat)

    fun build(bitmap: Bitmap, shape: HeadphoneShape): Parts {
        val palette = palette(bitmap, shape)
        val builder = Builder()
        when (shape) {
            HeadphoneShape.ON_EAR -> headphones(builder, palette, onEar = true)
            HeadphoneShape.IN_EAR -> iem(builder, palette)
            HeadphoneShape.EARBUD -> earbud(builder, palette)
            HeadphoneShape.TWS -> tws(builder, palette)
            else -> headphones(builder, palette, onEar = false)
        }
        return Parts(builder.vertexBuffer(), builder.indexBuffer(), decal(bitmap))
    }

    // ---------------------------------------------------------------- 取色

    private fun palette(bitmap: Bitmap, shape: HeadphoneShape): Palette {
        val small = Bitmap.createScaledBitmap(bitmap, 64, max(1, 64 * bitmap.height / max(1, bitmap.width)), true)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        if (small !== bitmap) small.recycle()
        val samples = px.filter { Color.alpha(it) > 200 }.map { floatArrayOf(Color.red(it) / 255f, Color.green(it) / 255f, Color.blue(it) / 255f) }
        val clusters = if (samples.size < 12) {
            listOf(floatArrayOf(.16f, .16f, .17f) to 1, floatArrayOf(.72f, .72f, .74f) to 1, floatArrayOf(.06f, .06f, .07f) to 1)
        } else kmeans(samples, 3)
        val byCount = clusters.sortedByDescending { it.second }.map { it.first }
        val shell = byCount[0]
        val accent = byCount.getOrElse(1) { shell }
        val darkest = clusters.minBy { luma(it.first) }.first
        val pad = darkest.let { c ->
            val l = luma(c)
            val k = if (l > .16f) .16f / l else 1f
            floatArrayOf(c[0] * k + .02f, c[1] * k + .02f, c[2] * k + .025f)
        }
        // 金属件：偏向银色的强调色，太暗的话提亮一点
        val metal = floatArrayOf(
            accent[0] * .45f + .5f, accent[1] * .45f + .5f, accent[2] * .45f + .52f,
        )
        val resin = shape == HeadphoneShape.IN_EAR
        return Palette(
            shell = Mat(shell[0], shell[1], shell[2], if (resin) .92f else .62f),
            accent = Mat(accent[0], accent[1], accent[2], .7f),
            metal = Mat(metal[0], metal[1], metal[2], .96f),
            pad = Mat(pad[0], pad[1], pad[2], .22f),
            grill = Mat(pad[0] * .7f, pad[1] * .7f, pad[2] * .7f, .12f),
            cable = Mat(pad[0] * 1.4f + .04f, pad[1] * 1.4f + .04f, pad[2] * 1.4f + .05f, .55f),
        )
    }

    private fun luma(c: FloatArray) = c[0] * .299f + c[1] * .587f + c[2] * .114f

    private fun kmeans(samples: List<FloatArray>, k: Int): List<Pair<FloatArray, Int>> {
        // 初始中心：按亮度取最暗、中位、最亮
        val sorted = samples.sortedBy(::luma)
        val centers = Array(k) { i -> sorted[(sorted.size - 1) * i / max(1, k - 1)].copyOf() }
        val owner = IntArray(samples.size)
        repeat(8) {
            samples.forEachIndexed { index, s ->
                var best = 0
                var bestD = Float.MAX_VALUE
                centers.forEachIndexed { c, center ->
                    val d = (s[0] - center[0]).let { it * it } + (s[1] - center[1]).let { it * it } + (s[2] - center[2]).let { it * it }
                    if (d < bestD) { bestD = d; best = c }
                }
                owner[index] = best
            }
            for (c in 0 until k) {
                var r = 0f; var g = 0f; var b = 0f; var n = 0
                samples.forEachIndexed { index, s -> if (owner[index] == c) { r += s[0]; g += s[1]; b += s[2]; n++ } }
                if (n > 0) centers[c] = floatArrayOf(r / n, g / n, b / n)
            }
        }
        return (0 until k).map { c -> centers[c] to owner.count { it == c } }.filter { it.second > 0 }
    }

    // ---------------------------------------------------------------- 贴图

    /** 用距离变换找图里最「胖」的一块（耳罩 / 腔体），裁成正方形做贴图。 */
    private fun decal(bitmap: Bitmap): Bitmap? {
        val scale = 128f / max(bitmap.width, bitmap.height)
        val sw = max(8, (bitmap.width * scale).toInt())
        val sh = max(8, (bitmap.height * scale).toInt())
        val small = Bitmap.createScaledBitmap(bitmap, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        if (small !== bitmap) small.recycle()
        val inf = 1e9f
        val dist = FloatArray(sw * sh) { if (Color.alpha(px[it]) > 120) inf else 0f }
        for (j in 0 until sh) for (i in 0 until sw) {
            val k = j * sw + i
            if (dist[k] == 0f) continue
            var v = dist[k]
            if (i == 0 || j == 0 || i == sw - 1 || j == sh - 1) v = min(v, 1f)
            if (i > 0) v = min(v, dist[k - 1] + 1f)
            if (j > 0) v = min(v, dist[k - sw] + 1f)
            if (i > 0 && j > 0) v = min(v, dist[k - sw - 1] + 1.414f)
            if (i < sw - 1 && j > 0) v = min(v, dist[k - sw + 1] + 1.414f)
            dist[k] = v
        }
        var best = -1
        for (j in sh - 1 downTo 0) for (i in sw - 1 downTo 0) {
            val k = j * sw + i
            if (dist[k] == 0f) continue
            var v = dist[k]
            if (i < sw - 1) v = min(v, dist[k + 1] + 1f)
            if (j < sh - 1) v = min(v, dist[k + sw] + 1f)
            if (i < sw - 1 && j < sh - 1) v = min(v, dist[k + sw + 1] + 1.414f)
            if (i > 0 && j < sh - 1) v = min(v, dist[k + sw - 1] + 1.414f)
            dist[k] = v
            if (best < 0 || v > dist[best]) best = k
        }
        if (best < 0 || dist[best] < 3f) return null
        val cx = (best % sw + .5f) / scale
        val cy = (best / sw + .5f) / scale
        val radius = dist[best] / scale * 1.08f
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            bitmap,
            Rect((cx - radius).toInt(), (cy - radius).toInt(), (cx + radius).toInt(), (cy + radius).toInt()),
            Rect(0, 0, 512, 512),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
        return out
    }

    // ---------------------------------------------------------------- 各类型

    private fun headphones(b: Builder, p: Palette, onEar: Boolean) {
        val cupX = if (onEar) .70f else .80f
        val cupY = if (onEar) -.30f else -.36f
        val cupR = if (onEar) .36f else .44f
        val cupOval = if (onEar) 1.0f else 1.18f
        val depth = if (onEar) .17f else .23f
        val padT = if (onEar) .09f else .15f
        for (side in listOf(-1f, 1f)) {
            // 耳罩：局部 z 轴朝外（±x），z=0 是贴耳垫的一面
            val cup = place(floatArrayOf(side * cupX, cupY, 0f), yaw = side * 90f)
            val cupProfile = listOf(
                0f to depth + .02f, cupR * .55f to depth + .02f, cupR * .80f to depth + .01f, cupR * .90f to depth - .01f,
                cupR * .98f to depth * .72f, cupR * 1.02f to depth * .45f, cupR * 1.03f to depth * .15f, cupR * 1.0f to 0f, 0f to 0f,
            )
            b.revolve(cupProfile, 56, cup, scaleY = cupOval, mat = { p.shell }) { x, y, z ->
                floatArrayOf(.5f + side * x / (cupR * 1.62f), .5f - y / (cupR * 1.62f * cupOval), if (z >= depth - .005f) 1f else 0f)
            }
            // 外壳和面板之间一圈金属装饰环
            b.revolve(listOf(cupR * .80f to depth + .016f, cupR * .84f to depth + .03f, cupR * .90f to depth + .016f), 56, cup, scaleY = cupOval, mat = { p.metal })
            // 耳垫：一圈软垫，中间是深色的防尘布
            val padProfile = listOf(
                cupR * .97f to 0f, cupR * 1.02f to -padT * .30f, cupR * .98f to -padT * .78f, cupR * .86f to -padT,
                cupR * .66f to -padT * 1.02f, cupR * .52f to -padT * .85f, cupR * .48f to -padT * .45f, cupR * .50f to -.01f,
            )
            b.revolve(padProfile, 56, cup, scaleY = cupOval, mat = { p.pad })
            b.revolve(listOf(0f to -.012f, cupR * .52f to -.012f), 40, cup, scaleY = cupOval, mat = { p.grill })
            if (!onEar) {
                // 叉臂：绕在耳罩前后的 U 形金属臂
                val arm = (0..24).map { i ->
                    val t = PI.toFloat() * i / 24f
                    floatArrayOf(side * (cupX + depth * .45f), cupY + cos(t) * 0f + sin(t) * (cupR * cupOval + .06f), cos(t) * (cupR + .07f))
                }
                b.sweep(arm, 14, { .026f }, { .026f }, p.metal, side = floatArrayOf(1f, 0f, 0f))
            }
            // 滑轨：从耳罩上方到头梁两端
            val top = cupY + cupR * cupOval + if (onEar) .02f else .06f
            b.sweep(
                listOf(floatArrayOf(side * (cupX + depth * .45f), top, 0f), floatArrayOf(side * (cupX + depth * .45f + .03f), .56f, 0f)),
                12, { .022f }, { .022f }, p.metal, side = floatArrayOf(0f, 0f, 1f),
            )
            b.sweep(
                listOf(floatArrayOf(side * (cupX + depth * .45f + .03f), .50f, 0f), floatArrayOf(side * (cupX + depth * .45f + .03f), .62f, 0f)),
                14, { .05f }, { .045f }, p.accent, side = floatArrayOf(0f, 0f, 1f),
            )
        }
        // 头梁：外侧硬壳 + 内侧软垫
        val bandX = cupX + (if (onEar) .17f else .23f) * .45f + .03f
        val band = (0..40).map { i ->
            val t = PI.toFloat() * i / 40f
            floatArrayOf(cos(t) * bandX, .60f + sin(t) * (if (onEar) .50f else .56f), 0f)
        }
        b.sweep(band, 20, { if (onEar) .07f else .09f }, { .03f }, p.shell, side = floatArrayOf(0f, 0f, 1f))
        val pad = (0..32).map { i ->
            val t = PI.toFloat() * (.16f + .68f * i / 32f)
            floatArrayOf(cos(t) * (bandX - .05f), .60f + sin(t) * ((if (onEar) .50f else .56f) - .05f), 0f)
        }
        b.sweep(pad, 18, { if (onEar) .055f else .07f }, { .028f }, p.pad, side = floatArrayOf(0f, 0f, 1f))
    }

    private fun iem(b: Builder, p: Palette) {
        val R = .62f
        val shellShape: (Float) -> Float = { t -> 1f + .13f * cos(t - .7f) + .06f * cos(2f * t) }
        val shell = place(floatArrayOf(0f, .05f, .05f))
        val profile = listOf(
            0f to .25f, .78f to .25f, .90f to .238f, .97f to .21f, 1f to .16f, .99f to .08f, .95f to -.02f,
            .86f to -.13f, .70f to -.22f, .48f to -.28f, .22f to -.31f, 0f to -.32f,
        ).map { (r, z) -> r * R to z }
        b.revolve(profile, 64, shell, scaleY = .84f, shape = shellShape, mat = { p.shell }) { x, y, z ->
            floatArrayOf(.5f + x / (R * 1.55f), .5f - y / (R * 1.55f * .84f), if (z >= .245f) 1f else 0f)
        }
        // 面板金属描边
        b.revolve(listOf(.80f * R to .252f, .86f * R to .262f, .92f * R to .245f), 64, shell, scaleY = .84f, shape = shellShape, mat = { p.metal })
        // 导管 + 耳套：从腔体背面朝前下方伸出
        val nozzle = place(floatArrayOf(-.16f, -.08f, -.18f), yaw = -30f, pitch = 12f)
        b.revolve(listOf(0f to .10f, .12f to .10f, .12f to -.12f, .145f to -.13f, .145f to -.19f, .12f to -.20f, 0f to -.20f), 32, nozzle, mat = { p.metal })
        b.revolve(listOf(0f to -.205f, .11f to -.205f), 24, nozzle, mat = { p.grill })
        b.revolve(
            listOf(.13f to -.06f, .22f to -.12f, .27f to -.19f, .26f to -.25f, .19f to -.29f, .12f to -.27f, .13f to -.20f),
            40, nozzle, mat = { Mat(p.pad.r * 1.6f + .05f, p.pad.g * 1.6f + .05f, p.pad.b * 1.6f + .06f, .35f) },
        )
        // 2pin 插座 + 耳挂线
        val socket = floatArrayOf(.28f, .58f, -.02f)
        b.sweep(listOf(floatArrayOf(.26f, .50f, -.02f), socket.copyOf().also { it[1] += .08f }), 14, { .07f }, { .05f }, p.accent, side = floatArrayOf(0f, 0f, 1f))
        val cable = listOf(
            floatArrayOf(.28f, .66f, -.02f), floatArrayOf(.28f, .84f, -.10f), floatArrayOf(.25f, .95f, -.30f),
            floatArrayOf(.20f, .93f, -.52f), floatArrayOf(.14f, .72f, -.68f), floatArrayOf(.08f, .30f, -.72f),
            floatArrayOf(.02f, -.30f, -.62f), floatArrayOf(-.02f, -.95f, -.50f), floatArrayOf(-.04f, -1.35f, -.40f),
        )
        b.sweep(smooth(cable, 6), 12, { .024f }, { .024f }, p.cable, side = floatArrayOf(1f, 0f, 0f))
    }

    private fun earbud(b: Builder, p: Palette) {
        val head = place(floatArrayOf(0f, .28f, 0f))
        val profile = listOf(
            0f to .17f, .30f to .17f, .44f to .14f, .53f to .08f, .56f to .0f, .55f to -.05f, .50f to -.09f, .42f to -.11f, 0f to -.115f,
        )
        b.revolve(profile, 56, head, mat = { if (it >= 7) p.grill else p.shell }) { x, y, z ->
            floatArrayOf(.5f + x / .62f, .5f - y / .62f, if (z >= .165f) 1f else 0f)
        }
        b.revolve(listOf(.30f to .175f, .34f to .19f, .40f to .165f), 56, head, mat = { p.metal })
        // 颈部 + 线
        val neck = listOf(floatArrayOf(0f, .02f, -.02f), floatArrayOf(.02f, -.30f, .0f), floatArrayOf(.04f, -.62f, .02f))
        b.sweep(neck, 20, { t -> .12f - .05f * t }, { t -> .12f - .05f * t }, p.shell, side = floatArrayOf(0f, 0f, 1f))
        b.sweep(
            smooth(listOf(floatArrayOf(.04f, -.60f, .02f), floatArrayOf(.06f, -1.0f, .04f), floatArrayOf(.05f, -1.4f, .02f)), 4),
            12, { .026f }, { .026f }, p.cable, side = floatArrayOf(0f, 0f, 1f),
        )
    }

    private fun tws(b: Builder, p: Palette) {
        // 耳机头：轴向朝右前方，出音嘴朝左
        val head = place(floatArrayOf(0f, .40f, 0f), yaw = -20f, pitch = -8f)
        val profile = listOf(
            0f to .30f, .22f to .29f, .34f to .22f, .40f to .10f, .41f to -.02f, .37f to -.14f, .28f to -.24f, .15f to -.30f, 0f to -.31f,
        )
        b.revolve(profile, 56, head, mat = { p.shell }) { x, y, z ->
            floatArrayOf(.5f + x / .48f, .5f - y / .48f, if (z >= .27f) 1f else 0f)
        }
        val nozzle = place(floatArrayOf(-.30f, .46f, -.06f), yaw = 100f, pitch = 6f)
        b.revolve(listOf(0f to .06f, .17f to .06f, .17f to -.08f, .15f to -.11f, 0f to -.11f), 32, nozzle, mat = { if (it >= 3) p.grill else p.shell })
        b.revolve(listOf(0f to -.112f, .13f to -.112f), 24, nozzle, mat = { p.grill })
        // 柄
        val stem = listOf(floatArrayOf(.04f, .18f, .02f), floatArrayOf(.08f, -.30f, .03f), floatArrayOf(.11f, -.86f, .04f))
        b.sweep(stem, 24, { t -> .125f - .02f * t }, { t -> .105f - .015f * t }, p.shell, side = floatArrayOf(0f, 0f, 1f))
        b.revolve(listOf(0f to .0f, .07f to .0f), 20, place(floatArrayOf(.11f, -.93f, .04f), pitch = 90f), mat = { p.metal })
    }

    // ---------------------------------------------------------------- 几何工具

    private fun place(at: FloatArray, yaw: Float = 0f, pitch: Float = 0f): FloatArray {
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, at[0], at[1], at[2])
        Matrix.rotateM(m, 0, yaw, 0f, 1f, 0f)
        Matrix.rotateM(m, 0, pitch, 1f, 0f, 0f)
        return m
    }

    /** Catmull-Rom 插值，把几个控制点变成平滑的线。 */
    private fun smooth(points: List<FloatArray>, steps: Int): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for (i in 0 until points.size - 1) {
            val p0 = points[max(0, i - 1)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[min(points.size - 1, i + 2)]
            for (s in 0 until steps) {
                val t = s / steps.toFloat()
                val t2 = t * t
                val t3 = t2 * t
                out += FloatArray(3) { k ->
                    .5f * (2f * p1[k] + (-p0[k] + p2[k]) * t + (2f * p0[k] - 5f * p1[k] + 4f * p2[k] - p3[k]) * t2 + (-p0[k] + 3f * p1[k] - 3f * p2[k] + p3[k]) * t3)
                }
            }
        }
        out += points.last()
        return out
    }

    private class Builder {
        private var data = FloatArray(4096)
        private var size = 0
        private val tris = ArrayList<Int>()
        private var count = 0

        private fun put(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        private fun vertex(pos: FloatArray, nor: FloatArray, uv: FloatArray?, mat: Mat) {
            put(pos[0]); put(pos[1]); put(pos[2])
            put(nor[0]); put(nor[1]); put(nor[2])
            put(uv?.get(0) ?: 0f); put(uv?.get(1) ?: 0f)
            put(mat.r.coerceIn(0f, 1f)); put(mat.g.coerceIn(0f, 1f)); put(mat.b.coerceIn(0f, 1f))
            put(uv?.get(2) ?: 0f)
            put(mat.gloss)
            count++
        }

        private fun grid(rows: Int, cols: Int, base: Int) {
            for (i in 0 until rows - 1) for (j in 0 until cols) {
                val j2 = (j + 1) % cols
                val a = base + i * cols + j
                val b = base + i * cols + j2
                val c = base + (i + 1) * cols + j
                val d = base + (i + 1) * cols + j2
                tris += a; tris += c; tris += b
                tris += b; tris += c; tris += d
            }
        }

        /**
         * 旋转体：profile 是 (半径, z) 的折线，绕局部 z 轴转一圈；shape 按角度缩放半径（做非圆截面），
         * xform 把局部坐标放到模型里。decal 返回 (u, v, 权重) 时这个点贴图。
         */
        fun revolve(
            profile: List<Pair<Float, Float>>,
            seg: Int,
            xform: FloatArray,
            scaleY: Float = 1f,
            shape: (Float) -> Float = { 1f },
            mat: (Int) -> Mat,
            decal: ((Float, Float, Float) -> FloatArray?)? = null,
        ) {
            val rows = profile.size
            val world = Array(rows) { Array(seg) { FloatArray(3) } }
            val analytic = Array(rows) { Array(seg) { FloatArray(3) } }
            val local = Array(rows) { Array(seg) { FloatArray(3) } }
            val tmp = FloatArray(4)
            val out = FloatArray(4)
            for (i in 0 until rows) {
                val prev = profile[max(0, i - 1)]
                val next = profile[min(rows - 1, i + 1)]
                val dr = next.first - prev.first
                val dz = next.second - prev.second
                for (j in 0 until seg) {
                    val t = 2f * PI.toFloat() * j / seg
                    val f = shape(t)
                    val r = profile[i].first * f
                    local[i][j] = floatArrayOf(r * cos(t), r * sin(t) * scaleY, profile[i].second)
                    tmp[0] = local[i][j][0]; tmp[1] = local[i][j][1]; tmp[2] = local[i][j][2]; tmp[3] = 1f
                    Matrix.multiplyMV(out, 0, xform, 0, tmp, 0)
                    world[i][j] = floatArrayOf(out[0], out[1], out[2])
                    tmp[0] = -dz * cos(t); tmp[1] = -dz * sin(t) / scaleY; tmp[2] = dr; tmp[3] = 0f
                    Matrix.multiplyMV(out, 0, xform, 0, tmp, 0)
                    analytic[i][j] = normalize(floatArrayOf(out[0], out[1], out[2]))
                }
            }
            val base = count
            for (i in 0 until rows) for (j in 0 until seg) {
                val du = sub(world[i][(j + 1) % seg], world[i][(j - 1 + seg) % seg])
                val dv = sub(world[min(rows - 1, i + 1)][j], world[max(0, i - 1)][j])
                var n = cross(du, dv)
                val len = length(n)
                n = if (len < 1e-6f) analytic[i][j] else floatArrayOf(n[0] / len, n[1] / len, n[2] / len)
                if (dot(n, analytic[i][j]) < 0f) n = floatArrayOf(-n[0], -n[1], -n[2])
                val l = local[i][j]
                vertex(world[i][j], n, decal?.invoke(l[0], l[1], l[2]), mat(i))
            }
            grid(rows, seg, base)
        }

        /** 扫掠管：沿折线走一个椭圆截面（a 沿 side 方向，b 沿法向），两端做半球封口。 */
        fun sweep(path: List<FloatArray>, seg: Int, a: (Float) -> Float, bR: (Float) -> Float, mat: Mat, side: FloatArray) {
            data class Ring(val c: FloatArray, val n: FloatArray, val s: FloatArray, val ra: Float, val rb: Float, val t: FloatArray, val cap: Float)
            val rings = ArrayList<Ring>()
            val total = path.size
            val frames = path.indices.map { i ->
                val t = normalize(sub(path[min(total - 1, i + 1)], path[max(0, i - 1)]))
                var n = cross(t, side)
                if (length(n) < 1e-4f) n = cross(t, floatArrayOf(0f, 1f, 0f))
                n = normalize(n)
                val s = normalize(cross(n, t))
                Triple(t, n, s)
            }
            fun ring(i: Int, cap: Float, push: Float) {
                val (t, n, s) = frames[i]
                val u = i / max(1f, total - 1f)
                val k = cos(cap * PI.toFloat() / 2f)
                val c = floatArrayOf(path[i][0] + t[0] * push, path[i][1] + t[1] * push, path[i][2] + t[2] * push)
                rings += Ring(c, n, s, a(u) * k, bR(u) * k, t, cap)
            }
            for (c in 3 downTo 1) ring(0, c / 3f, -sin(c / 3f * PI.toFloat() / 2f) * min(a(0f), bR(0f)))
            for (i in 0 until total) ring(i, 0f, 0f)
            for (c in 1..3) ring(total - 1, c / 3f, sin(c / 3f * PI.toFloat() / 2f) * min(a(1f), bR(1f)))
            val base = count
            rings.forEachIndexed { index, r ->
                val end = if (index < rings.size / 2) -1f else 1f
                for (j in 0 until seg) {
                    val th = 2f * PI.toFloat() * j / seg
                    val cs = cos(th)
                    val sn = sin(th)
                    val pos = FloatArray(3) { k -> r.c[k] + r.n[k] * cs * r.rb + r.s[k] * sn * r.ra }
                    val radial = normalize(FloatArray(3) { k -> r.n[k] * cs / max(r.rb, 1e-4f) + r.s[k] * sn / max(r.ra, 1e-4f) })
                    val w = sin(r.cap * PI.toFloat() / 2f)
                    val nor = normalize(FloatArray(3) { k -> radial[k] * (1f - w) + r.t[k] * end * w })
                    vertex(pos, nor, null, mat)
                }
            }
            grid(rings.size, seg, base)
        }

        fun vertexBuffer(): FloatBuffer {
            val buffer = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buffer.put(data, 0, size)
            buffer.position(0)
            return buffer
        }

        fun indexBuffer(): ShortBuffer {
            val buffer = ByteBuffer.allocateDirect(tris.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            tris.forEach { buffer.put(it.toShort()) }
            buffer.position(0)
            return buffer
        }
    }

    private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun length(a: FloatArray) = sqrt(dot(a, a))
    private fun normalize(a: FloatArray): FloatArray {
        val l = length(a)
        return if (l < 1e-8f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }
}
