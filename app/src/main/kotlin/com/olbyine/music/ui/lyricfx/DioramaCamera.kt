// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 镜台的镜头（CameraRig.tsx）：每帧平滑追着读头（这句唱到的位置），按这句的镜头偏移、漂移摆位；
// 唱的时候慢慢转正对着字，唱完松开。切歌一镜到底的飞行没做（每首歌单独一条走廊）。
// 还有几样 three.js 替代品：四元数、4×4 矩阵、透视投影。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

internal class Quat(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f, var w: Float = 1f) {
    fun set(q: Quat) = apply { x = q.x; y = q.y; z = q.z; w = q.w }

    fun setAxisAngle(ax: Float, ay: Float, az: Float, angle: Float) = apply {
        val s = sin(angle / 2); x = ax * s; y = ay * s; z = az * s; w = kotlin.math.cos(angle / 2)
    }

    /** 由列为 (r, u, f) 的旋转矩阵（three.js setFromRotationMatrix）。 */
    fun setFromBasis(rx: Float, ry: Float, rz: Float, ux: Float, uy: Float, uz: Float, fx: Float, fy: Float, fz: Float) = apply {
        val m11 = rx; val m12 = ux; val m13 = fx
        val m21 = ry; val m22 = uy; val m23 = fy
        val m31 = rz; val m32 = uz; val m33 = fz
        val trace = m11 + m22 + m33
        if (trace > 0) {
            val s = .5f / sqrt(trace + 1); w = .25f / s; x = (m32 - m23) * s; y = (m13 - m31) * s; z = (m21 - m12) * s
        } else if (m11 > m22 && m11 > m33) {
            val s = 2 * sqrt(1 + m11 - m22 - m33); w = (m32 - m23) / s; x = .25f * s; y = (m12 + m21) / s; z = (m13 + m31) / s
        } else if (m22 > m33) {
            val s = 2 * sqrt(1 + m22 - m11 - m33); w = (m13 - m31) / s; x = (m12 + m21) / s; y = .25f * s; z = (m23 + m32) / s
        } else {
            val s = 2 * sqrt(1 + m33 - m11 - m22); w = (m21 - m12) / s; x = (m13 + m31) / s; y = (m23 + m32) / s; z = .25f * s
        }
    }

    /** this = this × q。 */
    fun multiply(q: Quat) = apply {
        val ax = x; val ay = y; val az = z; val aw = w
        x = ax * q.w + aw * q.x + ay * q.z - az * q.y
        y = ay * q.w + aw * q.y + az * q.x - ax * q.z
        z = az * q.w + aw * q.z + ax * q.y - ay * q.x
        w = aw * q.w - ax * q.x - ay * q.y - az * q.z
    }

    fun slerp(qb: Quat, t: Float) = apply {
        if (t == 0f) return@apply
        if (t == 1f) { set(qb); return@apply }
        val x0 = x; val y0 = y; val z0 = z; val w0 = w
        var cosHalf = w0 * qb.w + x0 * qb.x + y0 * qb.y + z0 * qb.z
        if (cosHalf < 0) { w = -qb.w; x = -qb.x; y = -qb.y; z = -qb.z; cosHalf = -cosHalf } else set(qb)
        if (cosHalf >= 1) { w = w0; x = x0; y = y0; z = z0; return@apply }
        val sqrSin = 1 - cosHalf * cosHalf
        if (sqrSin <= 1.1920929E-7f) {
            val s = 1 - t
            w = s * w0 + t * w; x = s * x0 + t * x; y = s * y0 + t * y; z = s * z0 + t * z
            normalize(); return@apply
        }
        val sinHalf = sqrt(sqrSin)
        val half = kotlin.math.atan2(sinHalf, cosHalf)
        val ra = sin((1 - t) * half) / sinHalf; val rb = sin(t * half) / sinHalf
        w = w0 * ra + w * rb; x = x0 * ra + x * rb; y = y0 * ra + y * rb; z = z0 * ra + z * rb
    }

    fun normalize() = apply { val l = sqrt(x * x + y * y + z * z + w * w).takeIf { it > 0 } ?: 1f; x /= l; y /= l; z /= l; w /= l }

    /** 把向量 v 按这个旋转转过去（就地）。 */
    fun rotate(v: V3): V3 {
        val ix = w * v.x + y * v.z - z * v.y; val iy = w * v.y + z * v.x - x * v.z
        val iz = w * v.z + x * v.y - y * v.x; val iw = -x * v.x - y * v.y - z * v.z
        return v.set(ix * w + iw * -x + iy * -z - iz * -y, iy * w + iw * -y + iz * -x - ix * -z, iz * w + iw * -z + ix * -y - iy * -x)
    }

    /** 相机 lookAt（three.js Object3D.lookAt 对相机：-Z 朝向目标）。 */
    fun lookAt(eye: V3, target: V3, up: V3) = apply {
        var zx = eye.x - target.x; var zy = eye.y - target.y; var zz = eye.z - target.z
        var l = sqrt(zx * zx + zy * zy + zz * zz)
        if (l == 0f) { zz = 1f; l = 1f }
        zx /= l; zy /= l; zz /= l
        var xx = up.y * zz - up.z * zy; var xy = up.z * zx - up.x * zz; var xz = up.x * zy - up.y * zx
        var xl = sqrt(xx * xx + xy * xy + xz * xz)
        if (xl == 0f) { zz += .0001f; xx = up.y * zz - up.z * zy; xy = up.z * zx - up.x * zz; xz = up.x * zy - up.y * zx; xl = sqrt(xx * xx + xy * xy + xz * xz) }
        xx /= xl; xy /= xl; xz /= xl
        val yx = zy * xz - zz * xy; val yy = zz * xx - zx * xz; val yz = zx * xy - zy * xx
        setFromBasis(xx, xy, xz, yx, yy, yz, zx, zy, zz)
    }
}

/** 列主序 4×4（和 GL 一致）。 */
internal object M4 {
    fun perspective(out: FloatArray, fovDeg: Float, aspect: Float, near: Float, far: Float) {
        val f = 1 / tan(fovDeg * PI.toFloat() / 360)
        out.fill(0f)
        out[0] = f / aspect; out[5] = f; out[10] = (far + near) / (near - far); out[11] = -1f; out[14] = 2 * far * near / (near - far)
    }

    /** 由位置 + 四元数 + 缩放组成模型矩阵。 */
    fun compose(out: FloatArray, p: V3, q: Quat, sx: Float, sy: Float, sz: Float) {
        val x2 = q.x + q.x; val y2 = q.y + q.y; val z2 = q.z + q.z
        val xx = q.x * x2; val xy = q.x * y2; val xz = q.x * z2; val yy = q.y * y2; val yz = q.y * z2; val zz = q.z * z2
        val wx = q.w * x2; val wy = q.w * y2; val wz = q.w * z2
        out[0] = (1 - (yy + zz)) * sx; out[1] = (xy + wz) * sx; out[2] = (xz - wy) * sx; out[3] = 0f
        out[4] = (xy - wz) * sy; out[5] = (1 - (xx + zz)) * sy; out[6] = (yz + wx) * sy; out[7] = 0f
        out[8] = (xz + wy) * sz; out[9] = (yz - wx) * sz; out[10] = (1 - (xx + yy)) * sz; out[11] = 0f
        out[12] = p.x; out[13] = p.y; out[14] = p.z; out[15] = 1f
    }

    /** 相机（位置 + 朝向）的视图矩阵 = 相机世界矩阵的逆。 */
    fun view(out: FloatArray, p: V3, q: Quat) {
        val inv = Quat(-q.x, -q.y, -q.z, q.w)
        compose(out, V3(), inv, 1f, 1f, 1f)
        val t = inv.rotate(V3(-p.x, -p.y, -p.z))
        out[12] = t.x; out[13] = t.y; out[14] = t.z
    }

    fun mul(out: FloatArray, a: FloatArray, b: FloatArray) {
        val r = FloatArray(16)
        for (c in 0 until 4) for (rr in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += a[k * 4 + rr] * b[c * 4 + k]
            r[c * 4 + rr] = s
        }
        r.copyInto(out)
    }
}

internal const val DIO_FOV = 55f

private val ALIGN_CEILING = mapOf(
    DioShot.HOLD to .9f, DioShot.PUSH_IN to .85f, DioShot.TRACK to .85f, DioShot.SWELL to .8f, DioShot.FLOAT to .78f, DioShot.GLIDE to .72f,
    DioShot.CRANE to .7f, DioShot.PULL_BACK to .7f, DioShot.ARC to .62f, DioShot.PENDULUM to .6f, DioShot.ORBIT to .55f, DioShot.SPIRAL to .5f, DioShot.FLYBY to .5f,
)
private const val ALIGN_LEAD_IN = .6f
private const val ALIGN_SETTLE = .35f
private const val ALIGN_RELEASE = 1f
private const val ALIGN_RATE = 1.2f
private const val ALIGN_TURN_RATE = 2.6f
private const val FRAME_KEEP_FRACTION = .7f
private const val ORIENT_FOLLOW_RATE = 4.2f

private fun ss01(t: Float) = dClamp01(t).let { it * it * (3 - 2 * it) }

/** 一句在镜头眼里的样子：读头、镜头、对齐都按它算。 */
internal class DioCamLine(
    val frame: DioFrame, val placement: DioPlacement, val shot: DioShot, val localIndex: Int,
    val start: Float, val renderEnd: Float, val graphemes: List<FxGrapheme>, val rtl: Boolean,
)

internal class DioramaCamera(private val seed: String?) {
    val position = V3(0f, .6f, 9f)
    val orientation = Quat()
    private val posVel = FloatArray(3)
    private val look = V3(0f, 0f, -10f)
    private val lookVel = FloatArray(3)
    private var align = 0f
    private val alignQuat = Quat()
    private var alignInit = false
    private var orientInit = false
    private val shot = FloatArray(3)
    private val drift = FloatArray(4)
    private val tmpQ = Quat(); private val targetQ = Quat(); private val lookQ = Quat()
    private val up = V3(0f, 1f, 0f)

    fun wordProgress(l: DioCamLine, now: Float): Float {
        val tl = l.graphemes
        if (tl.isEmpty()) return 0f
        if (now >= l.renderEnd) return 1f
        if (now <= l.start) return 0f
        var revealed = 0f
        for (i in tl.indices) {
            val g = tl[i]
            if (now >= g.end) revealed = i + 1f
            else if (now >= g.start) { revealed = i + dClamp01(((now - g.start) / maxOf(g.end - g.start, .001)).toFloat()); break }
            else break
        }
        return revealed / tl.size
    }

    fun update(l: DioCamLine, now: Float, dt: Float, aspect: Float, activeLineWidth: Float, motion: DioMotion) {
        val wp = wordProgress(l, now)
        val span = l.renderEnd - l.start
        val progress = if (span > 0) dClamp01((now - l.start) / span) else if (now >= l.start) 1f else 0f
        val visibleHalf = frameHalfWidth(DIO_HERO_DISTANCE, DIO_FOV, aspect) * DIO_SAFE_FRAME_FRACTION
        val f = l.frame; val r = f.right; val u = f.up; val fw = f.forward
        val settle = holdSettle(now - l.renderEnd)
        val truck = readHeadTruck(if (l.rtl) 1 - wp else wp, activeLineWidth, visibleHalf) * settle
        val pl = l.placement
        val headR = pl.offsetR + truck; val headU = pl.offsetU
        val bx = f.position.x + r.x * headR + u.x * headU
        val by = f.position.y + r.y * headR + u.y * headU
        val bz = f.position.z + r.z * headR + u.z * headU
        shotOffset(l.shot, progress, wp, DIO_HERO_DISTANCE, DIO_CAMERA_LIFT, seed, l.localIndex, motion.moveScale * settle, shot)
        cameraDrift(now, seed, motion.driftScale, drift)
        val oR = shot[0] + drift[0]; val oU = shot[1] + drift[1] + drift[2]; val oB = shot[2] + drift[3]
        val px = bx + r.x * oR + u.x * oU - fw.x * oB
        val py = by + r.y * oR + u.y * oU - fw.y * oB
        val pz = bz + r.z * oR + u.z * oU - fw.z * oB
        val smooth = motion.smoothTime
        val gap = hypot(hypot(px - position.x, py - position.y), pz - position.z)
        val snapped = gap > DIO_SNAP_DISTANCE
        if (snapped) { position.set(px, py, pz); posVel.fill(0f) }
        else position.set(smoothDamp(position.x, px, posVel, 0, smooth, dt), smoothDamp(position.y, py, posVel, 1, smooth, dt), smoothDamp(position.z, pz, posVel, 2, smooth, dt))

        val lookOff = pl.lookR * settle
        val lx = bx + r.x * lookOff; val ly = by + r.y * lookOff; val lz = bz + r.z * lookOff
        val lookGap = hypot(hypot(lx - look.x, ly - look.y), lz - look.z)
        if (lookGap > DIO_SNAP_DISTANCE) { look.set(lx, ly, lz); lookVel.fill(0f) }
        else look.set(smoothDamp(look.x, lx, lookVel, 0, smooth, dt), smoothDamp(look.y, ly, lookVel, 1, smooth, dt), smoothDamp(look.z, lz, lookVel, 2, smooth, dt))

        lookQ.lookAt(position, look, up)
        // 正对字的朝向：句子坐标系再加上这句的偏转
        tmpQ.setFromBasis(r.x, r.y, r.z, u.x, u.y, u.z, -fw.x, -fw.y, -fw.z)
        if (pl.yaw != 0f) tmpQ.multiply(Quat().setAxisAngle(0f, 1f, 0f, pl.yaw))
        if (pl.roll != 0f) tmpQ.multiply(Quat().setAxisAngle(0f, 0f, 1f, pl.roll))
        if (snapped || !alignInit) { alignQuat.set(tmpQ); alignInit = true } else alignQuat.slerp(tmpQ, 1 - exp(-ALIGN_TURN_RATE * dt))
        val rampIn = ss01((now - (l.start - ALIGN_LEAD_IN)) / (ALIGN_LEAD_IN + ALIGN_SETTLE))
        val rampOut = 1 - ss01((now - l.renderEnd) / ALIGN_RELEASE)
        val readTarget = min(rampIn, rampOut) * (ALIGN_CEILING[l.shot] ?: .7f)
        align += (readTarget - align) * (1 - exp(-ALIGN_RATE * dt))
        targetQ.set(lookQ).slerp(alignQuat, align)
        val viewDir = V3(look.x - position.x, look.y - position.y, look.z - position.z).normalize()
        val camF = targetQ.rotate(V3(0f, 0f, -1f))
        val offAxis = acos(vDot(camF, viewDir).coerceIn(-1f, 1f))
        val halfV = DIO_FOV * PI.toFloat() / 360
        val halfH = atan(tan(halfV) * aspect)
        val maxOff = min(halfV, halfH) * FRAME_KEEP_FRACTION
        if (offAxis > maxOff) targetQ.slerp(lookQ, 1 - maxOff / offAxis)
        if (snapped || !orientInit) { orientation.set(targetQ); orientInit = true } else orientation.slerp(targetQ, 1 - exp(-ORIENT_FOLLOW_RATE * dt))
    }
}
