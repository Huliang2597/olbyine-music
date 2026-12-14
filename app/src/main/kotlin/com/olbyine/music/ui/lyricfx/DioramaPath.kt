// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 镜台的路径与运镜（cameraPath.ts）：一只「乌龟」每句往前走一步、按种子轻轻偏航俯仰，走出一条蜿蜒的走廊；
// 每句有自己的局部坐标系（前/右/上），文字、镜头、几何体都在里面摆。每句挑一个镜头（推、拉、环绕、跟拍……）。
// 上游按 songPart / blockIndex 判断段落开头，这里歌词没有这两项，用副歌标记的切换代替。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

internal const val DIO_STEP_DISTANCE = 8f
internal const val DIO_MAX_YAW = .5f
internal const val DIO_MAX_PITCH = .32f
internal const val DIO_HERO_DISTANCE = 5.2f
internal const val DIO_CAMERA_LIFT = .5f
internal const val DIO_SAFE_FRAME_FRACTION = .92f
internal const val DIO_SWAY_AMP = .4f
internal const val DIO_LIFT_AMP = .4f
internal const val DIO_DIST_AMP = .5f
internal const val DIO_SNAP_DISTANCE = 24f
internal const val DIO_TEXT_OFFSET_R = 1.8f
internal const val DIO_TEXT_OFFSET_U = 1.2f
internal const val DIO_TEXT_ROLL = .2f
internal const val DIO_TEXT_YAW = .16f
internal const val DIO_TEXT_LOOK = 1.1f
internal const val DIO_SHAPE_FADE_IN_START = 20f
internal const val DIO_SHAPE_FADE_IN_END = 27f
internal const val DIO_SHAPE_DISSOLVE_START = 3f
internal const val DIO_SHAPE_DISSOLVE_END = 1.2f
internal const val DIO_PARTICLE_AUDIO_SCALE_MAX = 1.44f

internal fun dClamp01(v: Float) = min(1f, max(0f, v))

/** 三维向量（可变，避免每帧分配）。 */
internal class V3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun set(a: V3) = apply { x = a.x; y = a.y; z = a.z }
    fun set(ax: Float, ay: Float, az: Float) = apply { x = ax; y = ay; z = az }
    fun copy() = V3(x, y, z)
    fun len() = sqrt(x * x + y * y + z * z)
    fun normalize() = apply { val l = len().takeIf { it > 0 } ?: 1f; x /= l; y /= l; z /= l }
    fun dist(o: V3): Float { val dx = x - o.x; val dy = y - o.y; val dz = z - o.z; return sqrt(dx * dx + dy * dy + dz * dz) }
}

internal fun vSub(a: V3, b: V3) = V3(a.x - b.x, a.y - b.y, a.z - b.z)
internal fun vCross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)
internal fun vDot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z

internal fun dSeededUnit(seed: Float): Float {
    val x = sin(seed.toDouble() * 12.9898) * 43758.5453
    return (x - floor(x)).toFloat()
}

internal fun dHashSeed(seed: String?): Int {
    if (seed.isNullOrEmpty()) return 1
    var h = 0L
    for (c in seed) h = (h * 31 + c.code) % 100000
    return if (h == 0L) 1 else h.toInt()
}

/** SmoothDamp：返回新值，速度写回 vel[i]。 */
internal fun smoothDamp(current: Float, target: Float, vel: FloatArray, i: Int, smoothTime: Float, dt: Float): Float {
    val t = max(.0001f, smoothTime)
    val omega = 2 / t
    val x = omega * dt
    val e = 1 / (1 + x + .48f * x * x + .235f * x * x * x)
    val change = current - target
    val temp = (vel[i] + omega * change) * dt
    vel[i] = (vel[i] - omega * temp) * e
    return target + (change + temp) * e
}

internal fun frameHalfWidth(distance: Float, fovDeg: Float, aspect: Float) = distance * tan(fovDeg * PI.toFloat() / 180 / 2) * aspect

internal enum class DioSubMode { CALM, NORMAL, CHAOTIC }

internal class DioMotion(val moveScale: Float, val driftScale: Float, val smoothTime: Float, val audioLevel: Float, val weaveScale: Float, val subMode: DioSubMode)

internal fun dioMotionParams(motionAmount: Float, cameraSpeed: Float, audioReactivity: Float, intensity: FxIntensity): DioMotion {
    val mode = when (intensity) { FxIntensity.CALM -> DioSubMode.CALM; FxIntensity.CHAOTIC -> DioSubMode.CHAOTIC; else -> DioSubMode.NORMAL }
    val (mv, dr, sm, au, wv) = when (mode) {
        DioSubMode.NORMAL -> floatArrayOf(1f, .62f, .42f, 1f, 1f)
        DioSubMode.CALM -> floatArrayOf(.6f, .4f, .56f, .5f, .5f)
        DioSubMode.CHAOTIC -> floatArrayOf(1.35f, .85f, .33f, 1.35f, 1.35f)
    }.let { listOf(it[0], it[1], it[2], it[3], it[4]) }
    val motion = motionAmount.coerceIn(.4f, 1.6f); val speed = cameraSpeed.coerceIn(.55f, 1.85f); val audio = audioReactivity.coerceIn(0f, 1.5f)
    return DioMotion(mv * motion, dr * motion, sm / speed, au * audio, wv * motion, mode)
}

/** 一句的局部坐标系。 */
internal class DioFrame(val position: V3, val forward: V3, val right: V3, val up: V3)

private val WORLD_UP = V3(0f, 1f, 0f)
private val DEFAULT_FRAME = DioFrame(V3(), V3(0f, 0f, -1f), V3(1f, 0f, 0f), V3(0f, 1f, 0f))

internal fun buildDioramaPath(count: Int, seed: String?): List<DioFrame> {
    val base = dHashSeed(seed).toFloat()
    val n = max(count, 1)
    val positions = ArrayList<V3>(n + 1)
    val pos = V3()
    for (i in 0..n) {
        positions += pos.copy()
        val yaw = DIO_MAX_YAW * (sin(i * .23f + base * .017f) * .62f + sin(i * .11f + base * .041f + 1.3f) * .38f)
        val pitch = DIO_MAX_PITCH * sin(i * .17f + base * .029f + .7f)
        val cp = cos(pitch)
        pos.x += sin(yaw) * cp * DIO_STEP_DISTANCE; pos.y += sin(pitch) * DIO_STEP_DISTANCE; pos.z += -cos(yaw) * cp * DIO_STEP_DISTANCE
    }
    return (0 until n).map { i ->
        val forward = vSub(positions[i + 1], positions[i]).normalize()
        val right = vCross(forward, WORLD_UP).normalize()
        val up = vCross(right, forward).normalize()
        DioFrame(positions[i], forward, right, up)
    }
}

internal fun dioFrame(frames: List<DioFrame>, index: Int): DioFrame =
    if (frames.isEmpty()) DEFAULT_FRAME else frames[index.coerceIn(0, frames.size - 1)]

internal fun composeLocal(f: DioFrame, right: Float, up: Float, depth: Float, out: V3 = V3()): V3 = out.set(
    f.position.x + f.right.x * right + f.up.x * up + f.forward.x * depth,
    f.position.y + f.right.y * right + f.up.y * up + f.forward.y * depth,
    f.position.z + f.right.z * right + f.up.z * up + f.forward.z * depth,
)

internal fun readHeadTruck(wordProgress: Float, trackWidth: Float, visibleHalfWidth: Float): Float {
    if (trackWidth <= 0) return 0f
    val wordOffset = (dClamp01(wordProgress) - .5f) * trackWidth
    val allowed = max(abs(visibleHalfWidth - trackWidth / 2), .001f)
    return allowed * tanh(wordOffset / allowed)
}

internal class DioPlacement(val offsetR: Float, val offsetU: Float, val scale: Float, val roll: Float, val yaw: Float, val lookR: Float)

internal fun dioTextPlacement(lineIndex: Int, seed: String?, weave: Float = 1f): DioPlacement {
    val base = dHashSeed(seed).toFloat()
    val i = max(lineIndex, 0).toFloat()
    val jr = (dSeededUnit(base + i * 11 + 2) - .5f) * .6f
    val ju = (dSeededUnit(base + i * 11 + 4) - .5f) * .6f
    val wr = sin(i * .47f + base * .019f) * .7f + jr
    val wu = sin(i * .29f + base * .027f + .9f) * .7f + ju
    return DioPlacement(
        wr * DIO_TEXT_OFFSET_R * weave, wu * DIO_TEXT_OFFSET_U * weave, .82f + dSeededUnit(base + i * 11 + 5) * .46f,
        (dSeededUnit(base + i * 11 + 6) - .5f) * 2 * DIO_TEXT_ROLL * weave,
        (dSeededUnit(base + i * 11 + 7) - .5f) * 2 * DIO_TEXT_YAW * weave,
        (dSeededUnit(base + i * 11 + 8) - .5f) * 2 * DIO_TEXT_LOOK * weave,
    )
}

// ---------------------------------------------------------------------------------------------
// 镜头

internal enum class DioShot { PUSH_IN, PULL_BACK, ORBIT, TRACK, CRANE, HOLD, SWELL, SPIRAL, PENDULUM, FLYBY, ARC, FLOAT, GLIDE }

private val SHOTS = DioShot.values()
private fun dEase(p: Float) = dClamp01(p).let { it * it * (3 - 2 * it) }
private fun shotDir(lineIndex: Int, seed: String?) = if (dSeededUnit(dHashSeed(seed) + lineIndex * 7f + 3) < .5f) -1f else 1f

private fun shotWeights(lineIndex: Int, lines: List<FxLine>, subMode: DioSubMode): FloatArray {
    val line = lines.getOrNull(lineIndex)
    val prev = lines.getOrNull(lineIndex - 1)
    val wordCount = line?.words?.size ?: 0
    val isChorus = line?.isChorus == true
    val sectionStart = line != null && prev != null && line.isChorus != prev.isChorus
    var maxNote = 0.0; var sum = 0.0; var noteCount = 0
    for (wd in line?.words ?: emptyList()) { val d = wd.end - wd.start; if (d > 0) { maxNote = max(maxNote, d); sum += d; noteCount++ } }
    val avgNote = if (noteCount > 0) sum / noteCount else 0.0
    val hasLongNote = maxNote >= 1.3
    val staccato = noteCount >= 4 && avgNote > 0 && avgNote <= .34
    val w = floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f, .85f, .9f, 1f, .9f, 1f, .9f, 1f)
    fun add(k: DioShot, v: Float) { w[k.ordinal] += v }
    fun mul(k: DioShot, v: Float) { w[k.ordinal] *= v }
    if (isChorus) {
        add(DioShot.ORBIT, 2.4f); add(DioShot.PUSH_IN, 1.8f); add(DioShot.SPIRAL, 1.2f); add(DioShot.CRANE, .8f); add(DioShot.FLYBY, .6f)
        add(DioShot.ARC, 1f); add(DioShot.GLIDE, .6f); add(DioShot.HOLD, -.6f); add(DioShot.TRACK, -.2f)
    } else {
        add(DioShot.TRACK, 1.1f); add(DioShot.CRANE, .9f); add(DioShot.HOLD, .9f); add(DioShot.PENDULUM, .8f); add(DioShot.FLOAT, .8f)
        add(DioShot.GLIDE, .6f); add(DioShot.ARC, .4f)
    }
    if (wordCount >= 8) { add(DioShot.TRACK, 1.6f); add(DioShot.PULL_BACK, 1f); add(DioShot.ORBIT, -.4f); add(DioShot.PUSH_IN, -.3f) }
    else if (wordCount <= 3) { add(DioShot.PUSH_IN, 1.4f); add(DioShot.ORBIT, .9f); add(DioShot.HOLD, .5f); add(DioShot.TRACK, -.8f) }
    if (sectionStart) { add(DioShot.PULL_BACK, 2.2f); add(DioShot.CRANE, 1.4f); add(DioShot.GLIDE, 1f); add(DioShot.PUSH_IN, -.4f) }
    if (hasLongNote) {
        add(DioShot.SWELL, 2.4f); add(DioShot.SPIRAL, 1f); add(DioShot.FLOAT, 1.2f); add(DioShot.PENDULUM, .6f); add(DioShot.ORBIT, .8f)
        add(DioShot.ARC, .6f); add(DioShot.HOLD, .3f); add(DioShot.TRACK, -.5f)
    }
    if (staccato) { add(DioShot.TRACK, 1.4f); add(DioShot.FLYBY, 1.5f); add(DioShot.PUSH_IN, .8f); add(DioShot.SWELL, -1.6f); add(DioShot.HOLD, -.8f); add(DioShot.CRANE, -.4f) }
    if (subMode == DioSubMode.CALM) {
        add(DioShot.HOLD, 1.4f); add(DioShot.FLOAT, 1.3f); add(DioShot.SWELL, .9f); add(DioShot.GLIDE, .8f); add(DioShot.ARC, .5f); add(DioShot.CRANE, .4f)
        mul(DioShot.ORBIT, .4f); mul(DioShot.SPIRAL, .35f); mul(DioShot.FLYBY, .3f); mul(DioShot.PENDULUM, .5f); mul(DioShot.PUSH_IN, .7f)
    } else if (subMode == DioSubMode.CHAOTIC) {
        add(DioShot.ORBIT, 1.3f); add(DioShot.SPIRAL, 1.3f); add(DioShot.FLYBY, 1.2f); add(DioShot.PENDULUM, 1f); add(DioShot.PUSH_IN, .8f)
        add(DioShot.ARC, .6f); add(DioShot.CRANE, .4f); mul(DioShot.HOLD, .35f); mul(DioShot.FLOAT, .55f); mul(DioShot.SWELL, .7f)
    }
    for (i in w.indices) w[i] = max(.05f, w[i])
    return w
}

private fun basePickShot(lineIndex: Int, lines: List<FxLine>, seed: String?, subMode: DioSubMode): DioShot {
    if (lines.getOrNull(lineIndex) == null) return DioShot.HOLD
    val u = dSeededUnit(dHashSeed(seed) + lineIndex * 101f + 7)
    val w = shotWeights(lineIndex, lines, subMode)
    var acc = dClamp01(u) * w.sum()
    for (k in SHOTS) { acc -= w[k.ordinal]; if (acc <= 0) return k }
    return DioShot.HOLD
}

internal fun dioShot(lineIndex: Int, lines: List<FxLine>, seed: String?, subMode: DioSubMode): DioShot {
    val pick = basePickShot(lineIndex, lines, seed, subMode)
    val p1 = if (lineIndex > 0) basePickShot(lineIndex - 1, lines, seed, subMode) else null
    val p2 = if (lineIndex > 1) basePickShot(lineIndex - 2, lines, seed, subMode) else null
    if (pick == p1 || pick == p2) {
        val others = SHOTS.filter { it != pick && it != p1 && it != p2 }
        val pool = others.ifEmpty { SHOTS.filter { it != pick } }
        val alt = dSeededUnit(dHashSeed(seed) + lineIndex * 53f + 19)
        return pool[floor(dClamp01(alt) * pool.size).toInt() % pool.size]
    }
    return pick
}

/** 镜头相对读头的偏移：out = [right, up, back]。 */
internal fun shotOffset(kind: DioShot, progress: Float, wordProgress: Float, hero: Float, lift: Float, seed: String?, lineIndex: Int, moveScale: Float, out: FloatArray) {
    val e = dEase(progress)
    val dir = shotDir(lineIndex, seed)
    var right = 0f; var up = lift; var back = hero
    val pi = PI.toFloat()
    when (kind) {
        DioShot.PUSH_IN -> { back = hero * (1.5f - .8f * e); up = lift * (1.2f - .5f * e) + .15f }
        DioShot.PULL_BACK -> { back = hero * (.85f + 1.15f * e); up = lift + 1.7f * e }
        DioShot.ORBIT -> { val th = dir * .55f * (2 * e - 1); right = hero * sin(th); back = hero * cos(th); up = lift + .4f }
        DioShot.TRACK -> { right = dir * hero * .34f * sin(pi * dClamp01(wordProgress)); back = hero * 1.06f; up = lift + .12f }
        DioShot.CRANE -> { val from = if (dir > 0) -1.5f else 2.4f; val to = if (dir > 0) 2.4f else -1.4f; up = from + (to - from) * e; back = hero * 1.05f }
        DioShot.SWELL -> { val th = dir * .4f * e; right = hero * sin(th) * 1.1f; back = hero * (1f + .35f * e); up = lift + 1.2f * e + .3f }
        DioShot.SPIRAL -> { val th = dir * .7f * (2 * e - 1); right = hero * sin(th) * .85f; back = hero * (1.05f - .1f * e); up = lift - .8f + 2.4f * e }
        DioShot.PENDULUM -> { right = dir * hero * .45f * (2 * e - 1); up = lift + .9f - .9f * sin(pi * e); back = hero * 1.02f }
        DioShot.FLYBY -> { right = dir * hero * (.7f - 1.4f * e); back = hero * (.78f + .12f * sin(pi * e)); up = lift + .05f }
        DioShot.ARC -> { val th = dir * .5f * sin(pi * e); right = hero * sin(th) * 1.3f; back = hero * (1.05f + .12f * (1 - cos(th))); up = lift + .5f * sin(pi * e) }
        DioShot.FLOAT -> { right = dir * hero * .16f * sin(e * pi * 2); up = lift + .6f + .5f * sin(e * pi * 2 + 1); back = hero * (1.05f + .06f * sin(e * pi)) }
        DioShot.GLIDE -> { right = dir * hero * .22f * e; up = lift + 1.4f * e; back = hero * (1.15f - .25f * e) }
        DioShot.HOLD -> { up = lift + .3f * sin(progress * pi); back = hero }
    }
    out[0] = right * moveScale; out[1] = lift + (up - lift) * moveScale; out[2] = hero + (back - hero) * moveScale
}

internal fun holdSettle(secondsHeld: Float): Float {
    val t = dClamp01((secondsHeld - 3) / 5)
    return 1 - t * t * (3 - 2 * t)
}

/** 镜头漂移：out = [swayX, swayY, lift, dist]。 */
internal fun cameraDrift(time: Float, seed: String?, scale: Float, out: FloatArray) {
    val ph = dHashSeed(seed) * .017f
    out[0] = (sin(time * .11f + ph) * .6f + sin(time * .047f + ph * 1.7f) * .4f) * DIO_SWAY_AMP * scale
    out[1] = sin(time * .09f + ph * .7f) * DIO_SWAY_AMP * .5f * scale
    out[2] = (sin(time * .13f + ph * 1.3f) * .6f + sin(time * .061f + ph * 2.1f) * .4f) * DIO_LIFT_AMP * scale
    out[3] = sin(time * .05f + ph * 1.1f) * DIO_DIST_AMP * scale
}

// ---------------------------------------------------------------------------------------------
// 每句的几何体编队（点云模式用）

internal enum class DioShape { BOX, SPHERE, CONE, TORUS }

internal class DioShapePlacement(val kind: DioShape, val position: V3, val scale: Float, val stretchY: Float, val upright: Boolean, val spinSpeed: Float, val colorSlot: Int, val far: Boolean)

private class FormationSpec(val kind: DioShape, var r: Float, var u: Float, var d: Float, val scale: Float, val stretchY: Float, val colorSlot: Int?)

private fun clearanceRadius(s: FormationSpec): Float {
    val fam = when (s.kind) { DioShape.BOX -> .5f; DioShape.SPHERE -> .74f; DioShape.CONE -> .68f; DioShape.TORUS -> .9f }
    return s.scale * max(fam, s.stretchY * .55f)
}

private fun separateSpecs(specs: List<FormationSpec>) {
    repeat(6) {
        for (a in specs.indices) for (b in a + 1 until specs.size) {
            val sa = specs[a]; val sb = specs[b]
            val minDist = (clearanceRadius(sa) + clearanceRadius(sb)) * 1.3f
            var dr = sb.r - sa.r; var du = sb.u - sa.u; var dd = sb.d - sa.d
            var dist = sqrt(dr * dr + du * du + dd * dd)
            if (dist >= minDist) continue
            if (dist < .001f) { dr = 1f; du = .5f; dd = .25f; dist = sqrt(dr * dr + du * du + dd * dd) }
            val push = (minDist - dist) / 2 / dist
            sa.r -= dr * push; sa.u -= du * push; sa.d -= dd * push
            sb.r += dr * push; sb.u += du * push; sb.d += dd * push
        }
    }
    for (s in specs) s.d = max(s.d, 1f)
}

private fun enforceTextClearance(specs: List<FormationSpec>) = specs.forEachIndexed { i, s ->
    val radius = clearanceRadius(s) * DIO_PARTICLE_AUDIO_SCALE_MAX
    if (abs(s.u) - radius < 1.4f && abs(s.r) - radius < 5.2f) {
        val side = if (s.r == 0f) (if (i % 2 == 0) 1f else -1f) else kotlin.math.sign(s.r)
        s.r = side * (5.2f + radius + .35f)
    }
}

private fun enforceRailClearance(specs: List<FormationSpec>) = specs.forEachIndexed { i, s ->
    val radius = clearanceRadius(s) * DIO_PARTICLE_AUDIO_SCALE_MAX
    val minimum = 2.8f + radius
    val distance = kotlin.math.hypot(s.r, s.u)
    if (distance >= minimum) return@forEachIndexed
    val fa = (if (i % 2 == 0) 1 else -1) * PI.toFloat() * .16f
    val dr = if (distance > .001f) s.r / distance else cos(fa)
    val du = if (distance > .001f) s.u / distance else sin(fa)
    s.r = dr * minimum; s.u = du * minimum
}

internal fun buildFormation(lineIndex: Int, seed: String?, shot: DioShot, frame: DioFrame, pl: DioPlacement, volumeScale: Float = 1f): List<DioShapePlacement> {
    val salt = dHashSeed(seed) + lineIndex * 97f
    fun rnd(k: Int) = dSeededUnit(salt + k)
    val dir = shotDir(lineIndex, seed)
    val specs = ArrayList<FormationSpec>()
    val vs = volumeScale.coerceIn(.65f, 1.6f)
    fun add(kind: DioShape, r: Float, u: Float, d: Float, scale: Float, stretchY: Float = 1f, slot: Int? = null) { specs += FormationSpec(kind, r, u, d, scale * vs, stretchY, slot) }
    fun addPair(kind: DioShape, lat: Float, u: Float, d: Float, scale: Float, stretchY: Float = 1f, slot: Int = 0) {
        add(kind, -abs(lat), u, d, scale, stretchY, slot); add(kind, abs(lat), u, d, scale, stretchY, slot)
    }
    val pi = PI.toFloat()
    when (shot) {
        DioShot.ORBIT -> { val radius = 4.4f + rnd(1) * .6f; for (j in 0 until 6) { val a = j / 6f * pi * 2 + rnd(2) * .6f; add(if (j == 0) DioShape.TORUS else DioShape.SPHERE, cos(a) * radius, sin(a) * radius, .6f + rnd(10 + j) * 1.4f, .42f + rnd(20 + j) * .32f) } }
        DioShot.PUSH_IN -> { val gate = 4.3f + rnd(1) * .5f; listOf(-1f, 1f).forEachIndexed { idx, side ->
            add(DioShape.BOX, side * gate, -.6f, .5f + rnd(idx) * .5f, .55f + rnd(2 + idx) * .2f, 2.8f + rnd(6 + idx) * .8f)
            add(DioShape.BOX, side * (gate + 1.6f), .6f, 4.5f + rnd(3 + idx) * 2, .7f + rnd(4 + idx) * .3f, 3.4f) } }
        DioShot.TRACK -> for (si in 0 until 2) { val side = if (si == 0) -1f else 1f; for (j in 0 until 3) add(DioShape.BOX, side * (4.2f + rnd(si * 5 + j) * .4f), -.4f + (rnd(si * 7 + j) - .5f) * .6f, .5f + j * 2.4f, .5f + rnd(si * 3 + j) * .15f, 2.6f + rnd(si + j) * .6f) }
        DioShot.CRANE -> { val radius = 3.6f + rnd(1) * .5f; for (j in 0 until 5) { val a = pi * (.15f + .7f * (j / 4f)); add(DioShape.BOX, cos(a) * radius, abs(sin(a)) * radius + 1.2f, .6f + rnd(30 + j) * .8f, .45f + rnd(40 + j) * .25f, 1.4f) } }
        DioShot.SWELL -> { val lat = 4.2f + rnd(2) * .5f; for (j in 0 until 2) addPair(DioShape.BOX, lat, -1.5f + j * 2.1f, 1 + j * 1.2f, .48f - j * .06f, 1.45f, j % 2); addPair(DioShape.SPHERE, lat, 2.65f, 3.4f, .5f, 1f, 0) }
        DioShot.SPIRAL -> for (j in 0 until 7) { val frac = j / 6f; val a = dir * frac * pi * 2.2f + rnd(1) * .5f; add(DioShape.SPHERE, cos(a) * 4.3f, -2.2f + frac * 5.2f, .5f + frac * 2.2f, .32f + rnd(20 + j) * .2f) }
        DioShot.PENDULUM -> for (j in 0 until 4) add(DioShape.BOX, -3.9f + j * 2.6f + (rnd(j) - .5f) * .5f, 3f + rnd(j * 2) * 1.2f, .5f + rnd(j * 3) * 1.2f, .3f + rnd(j * 4) * .12f, 2.2f + rnd(j * 5) * .8f)
        DioShot.FLYBY -> for (j in 0 until 3) addPair(DioShape.BOX, 4.25f + rnd(j) * .25f, -.45f + j * .45f, 1 + j * 2.1f, .42f + rnd(j * 3) * .1f, 2.2f, j % 2)
        DioShot.PULL_BACK -> { addPair(DioShape.SPHERE, 5.8f + rnd(9) * .5f, 1.25f, 6.8f + rnd(11), 1.25f + rnd(12) * .25f, 1f, 0)
            for (j in 0 until 2) addPair(if (j == 0) DioShape.BOX else DioShape.CONE, 4.4f + j * 1.15f, -1.4f + j * 2.2f, 2.2f + j * 2.1f, .58f + rnd(j * 4) * .18f, if (j == 0) 1.5f else 1f, 1) }
        DioShot.ARC -> { val radius = 5.2f + rnd(1) * .6f; for (j in 0 until 5) { val a = (-.5f + j / 4f) * 1.5f * dir; add(if (j == 2) DioShape.TORUS else DioShape.SPHERE, sin(a) * radius, .3f + cos(a) * .7f, 1f + rnd(20 + j) * 1.6f, .45f + rnd(30 + j) * .32f) } }
        DioShot.FLOAT -> for (j in 0 until 3) addPair(DioShape.SPHERE, 4.1f + j * .85f, -1.2f + j * 1.35f, 1.2f + j * 1.55f, .42f + rnd(j * 4) * .22f, 1f, j % 2)
        DioShot.GLIDE -> for (j in 0 until 3) addPair(DioShape.BOX, 4.25f + rnd(j) * .3f, -1.5f + j * 1.7f, 1 + j * 1.7f, .46f + rnd(j * 2) * .12f, 1.85f, j % 2)
        DioShot.HOLD -> { addPair(DioShape.TORUS, 5.6f, 1.55f, 7.2f + rnd(1), 1.05f + rnd(2) * .2f, 1f, 0); addPair(DioShape.SPHERE, 4.45f, -1.1f, 2.1f + rnd(4), .58f + rnd(5) * .16f, 1f, 1) }
    }
    enforceRailClearance(specs); enforceTextClearance(specs); separateSpecs(specs); enforceRailClearance(specs); enforceTextClearance(specs)
    return specs.mapIndexed { j, s ->
        DioShapePlacement(s.kind, composeLocal(frame, pl.offsetR + s.r, pl.offsetU + s.u, s.d), s.scale, s.stretchY, s.stretchY > 1.2f,
            .04f + rnd(j * 13 + 5) * .1f, s.colorSlot ?: (j % 2), s.d > 3.5f)
    }
}

internal fun shapeLifeOpacity(distanceToCamera: Float): Float {
    val farT = dClamp01((DIO_SHAPE_FADE_IN_END - distanceToCamera) / (DIO_SHAPE_FADE_IN_END - DIO_SHAPE_FADE_IN_START))
    val nearT = dClamp01((distanceToCamera - DIO_SHAPE_DISSOLVE_END) / (DIO_SHAPE_DISSOLVE_START - DIO_SHAPE_DISSOLVE_END))
    return farT * farT * (3 - 2 * farT) * (nearT * nearT * (3 - 2 * nearT))
}
