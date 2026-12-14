// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景搭街角用的几何（engine/geometry/shapes.ts、plinth.ts 的对应物）：不用 three，直接往一条顶点流里写三角形。
// 每个顶点 8 个 float：位置 3、法线 3、颜色槽 1、明暗 1。颜色槽指向 MachiSlots 里的一项（卡通受光、自发光、湿地面），
// 着色器按槽取色，所以换时间 / 天气只改 uniform，不重建几何。透明玻璃的三角形单独收进另一条流（后画、混合）。
// 变换栈的写法对应 three 的 Group：位置、欧拉角（XYZ 顺序）、缩放。圆角盒的圆角（几厘米）省掉，按直角盒画。
package com.olbyine.music.ui.lyricfx

import android.opengl.Matrix
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal const val MACHI_STRIDE = 8

/** 颜色槽：名字 → 下标；mode 0 卡通受光、1 自发光（颜色 × level）、2 湿地面（卡通 + 水洼）、3 玻璃。 */
internal class MachiSlots {
    val names = ArrayList<String>()
    val modes = ArrayList<Int>()
    val keys = ArrayList<String>()
    val levels = ArrayList<Float>()
    private val index = HashMap<String, Int>()

    fun slot(name: String, key: String = name, mode: Int = 0, level: Float = 1f): Int = index.getOrPut(name) {
        names += name; keys += key; modes += mode; levels += level
        names.size - 1
    }

    fun toon(key: String) = slot(key)
    fun glow(role: String, key: String, level: Float) = slot("glow:$role", key, 1, level)
    val size get() = names.size
}

internal class MachiFloats(initial: Int = 4096) {
    var data = FloatArray(initial)
    var size = 0
    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }
    val vertexCount get() = size / MACHI_STRIDE
}

/** 写几何的地方：一条实体流、一条玻璃流，加一个变换栈。 */
internal class MachiGeo(val slots: MachiSlots) {
    val solid = MachiFloats()
    val glass = MachiFloats(1024)
    private val stack = ArrayList<FloatArray>()
    private var m = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var n = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    var shade = 1f
    private val tmp = FloatArray(16)

    /** 进入一个子 Group：位置、欧拉角（弧度，XYZ 顺序）、缩放。 */
    fun push(x: Float = 0f, y: Float = 0f, z: Float = 0f, rx: Float = 0f, ry: Float = 0f, rz: Float = 0f, sx: Float = 1f, sy: Float = sx, sz: Float = sx) {
        stack += m.copyOf()
        Matrix.translateM(m, 0, x, y, z)
        if (rx != 0f) Matrix.rotateM(m, 0, Math.toDegrees(rx.toDouble()).toFloat(), 1f, 0f, 0f)
        if (ry != 0f) Matrix.rotateM(m, 0, Math.toDegrees(ry.toDouble()).toFloat(), 0f, 1f, 0f)
        if (rz != 0f) Matrix.rotateM(m, 0, Math.toDegrees(rz.toDouble()).toFloat(), 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(m, 0, sx, sy, sz)
        updateNormal()
    }

    /** 在当前变换后面再乘一个绕轴转（three 的 rotateX / rotateY）。 */
    fun rotate(angle: Float, ax: Float, ay: Float, az: Float) {
        Matrix.rotateM(m, 0, Math.toDegrees(angle.toDouble()).toFloat(), ax, ay, az)
        updateNormal()
    }

    fun pop() { m = stack.removeAt(stack.size - 1); updateNormal() }

    inline fun group(x: Float = 0f, y: Float = 0f, z: Float = 0f, rx: Float = 0f, ry: Float = 0f, rz: Float = 0f, sx: Float = 1f, sy: Float = sx, sz: Float = sx, body: () -> Unit) {
        push(x, y, z, rx, ry, rz, sx, sy, sz)
        body()
        pop()
    }

    fun current(): FloatArray = m.copyOf()

    private fun updateNormal() {
        Matrix.invertM(tmp, 0, m, 0)
        Matrix.transposeM(n, 0, tmp, 0)
    }

    private val pIn = FloatArray(4)
    private val pOut = FloatArray(4)

    private fun vertex(out: MachiFloats, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, slot: Int) {
        pIn[0] = x; pIn[1] = y; pIn[2] = z; pIn[3] = 1f
        Matrix.multiplyMV(pOut, 0, m, 0, pIn, 0)
        out.add(pOut[0]); out.add(pOut[1]); out.add(pOut[2])
        pIn[0] = nx; pIn[1] = ny; pIn[2] = nz; pIn[3] = 0f
        Matrix.multiplyMV(pOut, 0, n, 0, pIn, 0)
        val l = sqrt(pOut[0] * pOut[0] + pOut[1] * pOut[1] + pOut[2] * pOut[2]).coerceAtLeast(1e-6f)
        out.add(pOut[0] / l); out.add(pOut[1] / l); out.add(pOut[2] / l)
        out.add(slot.toFloat()); out.add(shade)
    }

    private fun sink(slot: Int) = if (slots.modes[slot] == 3) glass else solid

    /** 一个三角形，法线按顶点给。 */
    fun tri(slot: Int, a: FloatArray, b: FloatArray, c: FloatArray, na: FloatArray, nb: FloatArray = na, nc: FloatArray = na) {
        val out = sink(slot)
        vertex(out, a[0], a[1], a[2], na[0], na[1], na[2], slot)
        vertex(out, b[0], b[1], b[2], nb[0], nb[1], nb[2], slot)
        vertex(out, c[0], c[1], c[2], nc[0], nc[1], nc[2], slot)
    }

    /** 四边形 a b c d（逆时针看是正面），一个法线。 */
    fun quad(slot: Int, a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, nrm: FloatArray) {
        tri(slot, a, b, c, nrm); tri(slot, a, c, d, nrm)
    }

    // —— 基本形状（本地坐标） ————————————————————————————————————————————————

    /** 以 (cx, cy, cz) 为中心的盒子。 */
    fun box(slot: Int, w: Float, h: Float, d: Float, cx: Float = 0f, cy: Float = 0f, cz: Float = 0f) {
        val x0 = cx - w / 2; val x1 = cx + w / 2
        val y0 = cy - h / 2; val y1 = cy + h / 2
        val z0 = cz - d / 2; val z1 = cz + d / 2
        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        quad(slot, p(x0, y0, z1), p(x1, y0, z1), p(x1, y1, z1), p(x0, y1, z1), floatArrayOf(0f, 0f, 1f))
        quad(slot, p(x1, y0, z0), p(x0, y0, z0), p(x0, y1, z0), p(x1, y1, z0), floatArrayOf(0f, 0f, -1f))
        quad(slot, p(x1, y0, z1), p(x1, y0, z0), p(x1, y1, z0), p(x1, y1, z1), floatArrayOf(1f, 0f, 0f))
        quad(slot, p(x0, y0, z0), p(x0, y0, z1), p(x0, y1, z1), p(x0, y1, z0), floatArrayOf(-1f, 0f, 0f))
        quad(slot, p(x0, y1, z1), p(x1, y1, z1), p(x1, y1, z0), p(x0, y1, z0), floatArrayOf(0f, 1f, 0f))
        quad(slot, p(x0, y0, z0), p(x1, y0, z0), p(x1, y0, z1), p(x0, y0, z1), floatArrayOf(0f, -1f, 0f))
    }

    /** 按“底面中心”放一个盒子（shapes.ts 的 boxAt）。 */
    fun boxAt(slot: Int, w: Float, h: Float, d: Float, x: Float, y: Float, z: Float, rotY: Float = 0f) {
        if (rotY == 0f) box(slot, w, h, d, x, y + h / 2, z)
        else group(x, y + h / 2, z, ry = rotY) { box(slot, w, h, d) }
    }

    /** 两个角点围出的盒子（boxSpan）。 */
    fun boxSpan(slot: Int, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float) =
        box(slot, kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0), kotlin.math.abs(z1 - z0), (x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)

    /** 以原点为中心、沿 y 的圆柱 / 圆台 / 圆锥（three 的 CylinderGeometry）。open：不封两头；thetaStart / thetaLength：只画一段弧。 */
    fun cylinder(slot: Int, rTop: Float, rBottom: Float, h: Float, segments: Int = 12, open: Boolean = false,
                 thetaStart: Float = 0f, thetaLength: Float = 2 * Math.PI.toFloat()) {
        val y0 = -h / 2; val y1 = h / 2
        val slope = (rBottom - rTop) / h
        for (i in 0 until segments) {
            val a0 = thetaStart + (i.toFloat() / segments) * thetaLength
            val a1 = thetaStart + ((i + 1).toFloat() / segments) * thetaLength
            val s0 = sin(a0); val c0 = cos(a0); val s1 = sin(a1); val c1 = cos(a1)
            fun nrm(s: Float, c: Float): FloatArray { val l = sqrt(1 + slope * slope); return floatArrayOf(s / l, slope / l, c / l) }
            val n0 = nrm(s0, c0); val n1 = nrm(s1, c1)
            val b0 = floatArrayOf(rBottom * s0, y0, rBottom * c0); val b1 = floatArrayOf(rBottom * s1, y0, rBottom * c1)
            val t0 = floatArrayOf(rTop * s0, y1, rTop * c0); val t1 = floatArrayOf(rTop * s1, y1, rTop * c1)
            tri(slot, b0, b1, t1, n0, n1, n1)
            if (rTop > 0f) tri(slot, b0, t1, t0, n0, n1, n0)
            if (!open) {
                if (rTop > 0f) tri(slot, floatArrayOf(0f, y1, 0f), t0, t1, floatArrayOf(0f, 1f, 0f))
                if (rBottom > 0f) tri(slot, floatArrayOf(0f, y0, 0f), b1, b0, floatArrayOf(0f, -1f, 0f))
            }
        }
    }

    /** 竖直圆柱，底面在 y（cylinderAt）。 */
    fun cylinderAt(slot: Int, radius: Float, h: Float, x: Float, y: Float, z: Float, radiusTop: Float = radius, segments: Int = 12) =
        group(x, y + h / 2, z) { cylinder(slot, radiusTop, radius, h, segments) }

    /** 两点之间的一根管子（tubeBetween）。 */
    fun tube(slot: Int, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, radius: Float, segments: Int = 8) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-5f) return
        // 把 +y 转到 (dx, dy, dz)：转轴 = y × d，转角 = acos(d.y)。
        val ux = dx / len; val uy = dy / len; val uz = dz / len
        var axX = uz; var axZ = -ux
        val axLen = sqrt(axX * axX + axZ * axZ)
        push((ax + bx) / 2, (ay + by) / 2, (az + bz) / 2)
        if (axLen > 1e-6f) {
            axX /= axLen; axZ /= axLen
            rotate(kotlin.math.acos(uy.coerceIn(-1f, 1f)), axX, 0f, axZ)
        } else if (uy < 0f) rotate(Math.PI.toFloat(), 1f, 0f, 0f)
        cylinder(slot, radius, radius, len, segments)
        pop()
    }

    /** 下垂的电线：两点之间的抛物线（sagWire），按 16 段细管子画。 */
    fun sagWire(slot: Int, a: FloatArray, b: FloatArray, sag: Float, radius: Float = .012f) {
        val steps = 16
        var px = a[0]; var py = a[1]; var pz = a[2]
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            val x = a[0] + (b[0] - a[0]) * t
            val y = a[1] + (b[1] - a[1]) * t - sag * 4 * t * (1 - t)
            val z = a[2] + (b[2] - a[2]) * t
            tube(slot, px, py, pz, x, y, z, radius, 4)
            px = x; py = y; pz = z
        }
    }

    /** 圆环，躺在 XY 平面里、轴是 z（TorusGeometry）。 */
    fun torus(slot: Int, radius: Float, tubeR: Float, radial: Int, tubular: Int) {
        fun pt(i: Int, j: Int): Pair<FloatArray, FloatArray> {
            val u = j.toFloat() / tubular * 2 * Math.PI.toFloat()
            val v = i.toFloat() / radial * 2 * Math.PI.toFloat()
            val cx = radius * cos(u); val cy = radius * sin(u)
            val p = floatArrayOf((radius + tubeR * cos(v)) * cos(u), (radius + tubeR * cos(v)) * sin(u), tubeR * sin(v))
            val nn = floatArrayOf(p[0] - cx, p[1] - cy, p[2]).let { val l = sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2]); floatArrayOf(it[0] / l, it[1] / l, it[2] / l) }
            return p to nn
        }
        for (i in 0 until radial) for (j in 0 until tubular) {
            val (a, na) = pt(i, j); val (b, nb) = pt(i + 1, j); val (c, nc) = pt(i + 1, j + 1); val (d, nd) = pt(i, j + 1)
            tri(slot, a, b, d, na, nb, nd)
            tri(slot, b, c, d, nb, nc, nd)
        }
    }

    /** 以原点为中心、朝 +z 的矩形（PlaneGeometry）。 */
    fun plane(slot: Int, w: Float, h: Float) {
        val nrm = floatArrayOf(0f, 0f, 1f)
        quad(slot, floatArrayOf(-w / 2, -h / 2, 0f), floatArrayOf(w / 2, -h / 2, 0f), floatArrayOf(w / 2, h / 2, 0f), floatArrayOf(-w / 2, h / 2, 0f), nrm)
    }

    /** 朝上的水平矩形（PlaneGeometry 再 rotateX(-90°)）。 */
    fun planeUp(slot: Int, w: Float, d: Float, cx: Float, y: Float, cz: Float) {
        val nrm = floatArrayOf(0f, 1f, 0f)
        quad(slot, floatArrayOf(cx - w / 2, y, cz + d / 2), floatArrayOf(cx + w / 2, y, cz + d / 2),
            floatArrayOf(cx + w / 2, y, cz - d / 2), floatArrayOf(cx - w / 2, y, cz - d / 2), nrm)
    }

    /** 朝 +z 的圆片（CircleGeometry）。 */
    fun disc(slot: Int, r: Float, segments: Int) {
        val nrm = floatArrayOf(0f, 0f, 1f)
        for (i in 0 until segments) {
            val a0 = i.toFloat() / segments * 2 * Math.PI.toFloat()
            val a1 = (i + 1).toFloat() / segments * 2 * Math.PI.toFloat()
            tri(slot, floatArrayOf(0f, 0f, 0f), floatArrayOf(r * cos(a0), r * sin(a0), 0f), floatArrayOf(r * cos(a1), r * sin(a1), 0f), nrm)
        }
    }

    /** 平面多边形（凸，xy 平面、朝 +z）沿 z 拉出 depth 厚（ExtrudeGeometry，不带倒角）。 */
    fun prism(slot: Int, pts: List<FloatArray>, depth: Float) {
        val front = floatArrayOf(0f, 0f, 1f); val back = floatArrayOf(0f, 0f, -1f)
        for (i in 1 until pts.size - 1) {
            tri(slot, floatArrayOf(pts[0][0], pts[0][1], depth), floatArrayOf(pts[i][0], pts[i][1], depth), floatArrayOf(pts[i + 1][0], pts[i + 1][1], depth), front)
            tri(slot, floatArrayOf(pts[0][0], pts[0][1], 0f), floatArrayOf(pts[i + 1][0], pts[i + 1][1], 0f), floatArrayOf(pts[i][0], pts[i][1], 0f), back)
        }
        // 侧面：按多边形的绕向取外法线。
        var area = 0f
        for (i in pts.indices) { val a = pts[i]; val b = pts[(i + 1) % pts.size]; area += a[0] * b[1] - b[0] * a[1] }
        val sign = if (area >= 0f) 1f else -1f
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            val ex = b[0] - a[0]; val ey = b[1] - a[1]
            val l = sqrt(ex * ex + ey * ey).coerceAtLeast(1e-6f)
            val nrm = floatArrayOf(sign * ey / l, -sign * ex / l, 0f)
            val p0 = floatArrayOf(a[0], a[1], 0f); val p1 = floatArrayOf(b[0], b[1], 0f)
            val p2 = floatArrayOf(b[0], b[1], depth); val p3 = floatArrayOf(a[0], a[1], depth)
            if (sign > 0) quad(slot, p0, p1, p2, p3, nrm) else quad(slot, p1, p0, p3, p2, nrm)
        }
    }

    /** 球面（SphereGeometry）：phi 绕 y 一圈，theta 从顶（0）到底（π），可只画一段。 */
    fun sphere(slot: Int, r: Float, wSeg: Int = 10, hSeg: Int = 8, thetaStart: Float = 0f, thetaLength: Float = Math.PI.toFloat()) {
        fun p(i: Int, j: Int): FloatArray {
            val phi = i.toFloat() / wSeg * 2 * Math.PI.toFloat()
            val th = thetaStart + j.toFloat() / hSeg * thetaLength
            return floatArrayOf(-cos(phi) * sin(th), cos(th), sin(phi) * sin(th))
        }
        for (i in 0 until wSeg) for (j in 0 until hSeg) {
            val a = p(i, j); val b = p(i, j + 1); val c = p(i + 1, j + 1); val d = p(i + 1, j)
            fun s(v: FloatArray) = floatArrayOf(v[0] * r, v[1] * r, v[2] * r)
            tri(slot, s(a), s(b), s(c), a, b, c)
            tri(slot, s(a), s(c), s(d), a, c, d)
        }
    }

    /** 平面多边形（xy 平面、朝 +z，ShapeGeometry）。 */
    fun polygon(slot: Int, pts: List<FloatArray>) {
        val nrm = floatArrayOf(0f, 0f, 1f)
        for (i in 1 until pts.size - 1) tri(slot, floatArrayOf(pts[0][0], pts[0][1], 0f), floatArrayOf(pts[i][0], pts[i][1], 0f), floatArrayOf(pts[i + 1][0], pts[i + 1][1], 0f), nrm)
    }
}
