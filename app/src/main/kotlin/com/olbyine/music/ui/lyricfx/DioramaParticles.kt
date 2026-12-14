package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// 镜台点云：移植自 folia-major diorama/dioramaParticle*.ts、dioramaGeometry.ts（AGPL-3.0）。
// 节拍检测（beat_this）不可用，所以上游的回退路径——三段频带的起音检测——负责全部涟漪。

internal const val DIO_PARTICLE_DENSITY_MIN = 96
internal const val DIO_PARTICLE_DENSITY_MAX = 1536
internal const val DIO_PARTICLE_DENSITY_STEP = 24
internal const val DIO_CORRIDOR_RADIUS = 7.4f
internal const val DIO_CORRIDOR_LINES_AHEAD = 7
internal const val DIO_CORRIDOR_LINES_BEHIND = 6
internal const val DIO_CLUSTER_COLLISION_LINE_SPAN = 2
private const val DIO_MAX_CLOUD_POINTS_PER_CLUSTER = 1024
private const val DIO_MAX_CORRIDOR_POINTS_PER_SPAN = 2048
private const val TWO_PI_F = (PI * 2).toFloat()

internal class DioVisibility(val enabled: Boolean, val corridor: Boolean, val strands: Boolean, val blobs: Boolean, val ribbons: Boolean, val rings: Boolean)

internal class DioCluster(val shape: DioShapePlacement, val sourceLine: Int, val particleSeed: String)

private fun kindVisible(kind: DioShape, v: DioVisibility) = when (kind) {
    DioShape.BOX -> v.strands
    DioShape.SPHERE -> v.blobs
    DioShape.CONE -> v.ribbons
    else -> v.rings
}

private fun clusterRadius(s: DioShapePlacement): Float {
    val family = when (s.kind) { DioShape.BOX -> .5f; DioShape.SPHERE -> .74f; DioShape.CONE -> .68f; else -> .9f }
    return s.scale * max(family, s.stretchY * .55f) * DIO_PARTICLE_AUDIO_SCALE_MAX
}

/** 上游 buildDioramaParticleClusters + selectVisibleDioramaClusters：按行升序、碰撞剔除，再只留挂载行。 */
internal fun buildDioClusters(
    mounted: IntRange, frames: List<DioFrame>, lines: List<FxLine>, seed: String?, motion: DioMotion, vis: DioVisibility, particleScale: Float,
): List<DioCluster> {
    if (!vis.enabled || vis.corridor || frames.isEmpty()) return emptyList()
    val first = max(0, mounted.first - DIO_CLUSTER_COLLISION_LINE_SPAN)
    val all = ArrayList<DioCluster>()
    for (i in first..mounted.last) {
        if (i >= frames.size) break
        val frame = frames[i]
        val placement = dioTextPlacement(i, seed, motion.weaveScale)
        val shot = dioShot(i, lines, seed, motion.subMode)
        buildFormation(i, seed, shot, frame, placement, particleScale).forEachIndexed { slot, piece ->
            all += DioCluster(piece, i, "${seed ?: "seed"}:$i:$slot:${piece.kind.name.lowercase()}")
        }
    }
    val candidates = all.filter { kindVisible(it.shape.kind, vis) }
    val kept = ArrayList<DioCluster>()
    for ((index, c) in candidates.withIndex()) {
        val cr = clusterRadius(c.shape)
        var ok = true
        var r = index - 1
        while (r >= 0) {
            val rival = candidates[r]
            if (c.sourceLine - rival.sourceLine > DIO_CLUSTER_COLLISION_LINE_SPAN) break
            if (rival.sourceLine != c.sourceLine) {
                val clearance = max(1.8f, (clusterRadius(rival.shape) + cr) * 1.18f)
                if (c.shape.position.dist(rival.shape.position) < clearance) { ok = false; break }
            }
            r--
        }
        if (ok) kept += c
    }
    return kept.filter { it.sourceLine in mounted }
}

internal class DioSpan(val start: V3, val end: V3, val startRight: V3, val endRight: V3, val startUp: V3, val endUp: V3, val pathStart: Int)

private fun frameAtExtended(frames: List<DioFrame>, index: Int): DioFrame {
    val clamped = index.coerceIn(0, frames.size - 1)
    return extendFrame(frames[clamped], index - clamped)
}

internal fun buildDioCorridorWindow(frames: List<DioFrame>, center: Int): List<DioSpan> {
    if (frames.isEmpty()) return emptyList()
    val out = ArrayList<DioSpan>()
    for (i in center - DIO_CORRIDOR_LINES_BEHIND..center + DIO_CORRIDOR_LINES_AHEAD) {
        val f = frameAtExtended(frames, i)
        val n = frameAtExtended(frames, i + 1)
        out += DioSpan(f.position.copy(), n.position.copy(), f.right, n.right, f.up, n.up, i)
    }
    return out
}

// ---- 结构化表面（dioramaParticleSurfaces.ts）----

internal class DioSurface(val positions: FloatArray, val normals: FloatArray, val radius: Float, val count: Int, val spacing: Float)

private class Lattice { val p = ArrayList<Float>(); val n = ArrayList<Float>(); var spacing = 0f }

private fun Lattice.push(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float) { p += px; p += py; p += pz; n += nx; n += ny; n += nz }

private fun Lattice.pushRadial(px: Float, py: Float, pz: Float, cx: Float = 0f, cy: Float = 0f, cz: Float = 0f) {
    val dx = px - cx; val dy = py - cy; val dz = pz - cz
    val l = sqrt(dx * dx + dy * dy + dz * dz).let { if (it == 0f) 1f else it }
    push(px, py, pz, dx / l, dy / l, dz / l)
}

private const val BOX_HALF = .55f
private const val CYL_R = .58f
private const val CYL_HALF_H = .75f
private const val TORUS_MAJOR = .68f
private const val TORUS_TUBE = .12f
private val TETRA_V = arrayOf(floatArrayOf(0f, .86f, 0f), floatArrayOf(-.81f, -.5f, .47f), floatArrayOf(.81f, -.5f, .47f), floatArrayOf(0f, -.5f, -.94f))
private val TETRA_F = arrayOf(intArrayOf(0, 1, 2), intArrayOf(0, 2, 3), intArrayOf(0, 3, 1), intArrayOf(1, 3, 2))

private fun countBoxShell(a: Int, t: Int) = 2 * (a * t + t * a + a * a) - 4 * (a + t + a) + 8

private fun buildBox(budget: Int, stretchY: Float, out: Lattice) {
    var across = 2; var tall = 2
    for (a in 2..96) {
        val t = max(2, (1 + (a - 1) * stretchY).roundToInt())
        if (countBoxShell(a, t) > budget) break
        across = a; tall = t
    }
    fun axis(i: Int, steps: Int) = (i.toFloat() / (steps - 1) - .5f) * 2 * BOX_HALF
    out.spacing = 2 * BOX_HALF / max(1, min(across, tall) - 1)
    for (iy in 0 until tall) for (iz in 0 until across) for (ix in 0 until across) {
        val interior = ix > 0 && ix < across - 1 && iy > 0 && iy < tall - 1 && iz > 0 && iz < across - 1
        if (interior) continue
        out.pushRadial(axis(ix, across), axis(iy, tall), axis(iz, across))
    }
}

private fun buildCylinder(budget: Int, stretchY: Float, out: Lattice) {
    val aspect = TWO_PI_F * CYL_R / (2 * CYL_HALF_H * max(.2f, stretchY))
    val rows = max(2, sqrt(budget / max(.1f, aspect)).roundToInt())
    val cols = max(3, budget / rows)
    out.spacing = max(2 * CYL_HALF_H / (rows - 1), TWO_PI_F * CYL_R / cols)
    for (row in 0 until rows) {
        val y = (row.toFloat() / (rows - 1) - .5f) * 2 * CYL_HALF_H
        for (c in 0 until cols) {
            val a = c.toFloat() / cols * TWO_PI_F
            val co = cos(a); val si = sin(a)
            out.push(co * CYL_R, y, si * CYL_R, co, 0f, si)
        }
    }
}

private fun buildTetra(budget: Int, out: Lattice) {
    var steps = 1
    while (TETRA_F.size * ((steps + 2) * (steps + 3) / 2) <= budget) steps++
    val a0 = TETRA_V[0]; val a1 = TETRA_V[1]
    out.spacing = sqrt((a0[0] - a1[0]).let { it * it } + (a0[1] - a1[1]).let { it * it } + (a0[2] - a1[2]).let { it * it }) / steps
    for (face in TETRA_F) {
        val a = TETRA_V[face[0]]; val b = TETRA_V[face[1]]; val c = TETRA_V[face[2]]
        for (i in 0..steps) for (j in 0..steps - i) {
            val wa = i.toFloat() / steps; val wb = j.toFloat() / steps; val wc = 1 - wa - wb
            out.pushRadial(
                a[0] * wa + b[0] * wb + c[0] * wc, a[1] * wa + b[1] * wb + c[1] * wc, a[2] * wa + b[2] * wb + c[2] * wc,
                0f, -.16f, 0f,
            )
        }
    }
}

private fun buildTorus(budget: Int, out: Lattice) {
    val minor = max(4, sqrt(budget / 4f).roundToInt())
    val major = max(6, budget / minor)
    out.spacing = max(TWO_PI_F * (TORUS_MAJOR + TORUS_TUBE) / major, TWO_PI_F * TORUS_TUBE / minor)
    for (i in 0 until major) {
        val ma = i.toFloat() / major * TWO_PI_F
        val mc = cos(ma); val ms = sin(ma)
        for (j in 0 until minor) {
            val na = j.toFloat() / minor * TWO_PI_F
            val nc = cos(na); val ns = sin(na)
            val r = TORUS_MAJOR + TORUS_TUBE * nc
            out.push(r * mc, TORUS_TUBE * ns, r * ms, nc * mc, ns, nc * ms)
        }
    }
}

private val surfaceCache = HashMap<String, DioSurface>()

internal fun dioSurface(kind: DioShape, budget: Int, stretchY: Float): DioSurface {
    val stretchKey = (max(.2f, stretchY) * 4).roundToInt() / 4f
    val key = "$kind:$budget:$stretchKey"
    synchronized(surfaceCache) { surfaceCache[key]?.let { return it } }
    val out = Lattice()
    when (kind) {
        DioShape.BOX -> buildBox(budget, stretchKey, out)
        DioShape.SPHERE -> buildCylinder(budget, stretchKey, out)
        DioShape.CONE -> buildTetra(budget, out)
        else -> buildTorus(budget, out)
    }
    val positions = out.p.toFloatArray(); val normals = out.n.toFloatArray()
    val count = positions.size / 3
    var total = 0f
    for (i in 0 until count) total += sqrt(positions[i * 3].let { it * it } + positions[i * 3 + 1].let { it * it } + positions[i * 3 + 2].let { it * it })
    val radius = if (count > 0) total / count else 1f
    val s = DioSurface(positions, normals, radius, count, out.spacing / radius)
    synchronized(surfaceCache) { surfaceCache[key] = s }
    return s
}

// ---- 几何数据（dioramaParticleModel.ts）----

/** 每点 STRIDE 个 float：pos3 normal3 anchor3 scale3 phase1 style3 wave2。 */
internal const val DIO_PARTICLE_STRIDE = 18

internal class DioParticleData(val buffer: FloatArray, val pointCount: Int, val spacing: Float)

private fun normalizeDensity(density: Int): Int {
    val c = density.coerceIn(DIO_PARTICLE_DENSITY_MIN, DIO_PARTICLE_DENSITY_MAX)
    return max(DIO_PARTICLE_DENSITY_MIN, c / DIO_PARTICLE_DENSITY_STEP * DIO_PARTICLE_DENSITY_STEP)
}

internal fun dioWaveNumberMax(spacing: Float) = TWO_PI_F / max(1e-4f, spacing * 4)

private fun familyIndex(k: DioShape) = when (k) { DioShape.BOX -> 0f; DioShape.SPHERE -> 1f; DioShape.CONE -> 2f; else -> 3f }

internal fun buildDioCloudData(clusters: List<DioCluster>, density: Int): DioParticleData {
    val budget = normalizeDensity(min(density, DIO_MAX_CLOUD_POINTS_PER_CLUSTER))
    val surfaces = clusters.map { dioSurface(it.shape.kind, budget, it.shape.stretchY) }
    val count = surfaces.sumOf { it.count }
    val spacing = surfaces.fold(0f) { a, s -> max(a, s.spacing) }
    val b = FloatArray(count * DIO_PARTICLE_STRIDE)
    var t = 0
    clusters.forEachIndexed { ci, c ->
        val surf = surfaces[ci]
        val seed = dHashSeed("${c.particleSeed}|${c.shape.kind.name.lowercase()}")
        val phase = dSeededUnit(seed + 31f) * TWO_PI_F
        val fam = familyIndex(c.shape.kind)
        val far = if (c.shape.far) 1f else 0f
        for (p in 0 until surf.count) {
            val o = t * DIO_PARTICLE_STRIDE
            val px = surf.positions[p * 3]; val py = surf.positions[p * 3 + 1]; val pz = surf.positions[p * 3 + 2]
            b[o] = px; b[o + 1] = py; b[o + 2] = pz
            b[o + 3] = surf.normals[p * 3]; b[o + 4] = surf.normals[p * 3 + 1]; b[o + 5] = surf.normals[p * 3 + 2]
            b[o + 6] = c.shape.position.x; b[o + 7] = c.shape.position.y; b[o + 8] = c.shape.position.z
            b[o + 9] = c.shape.scale; b[o + 10] = c.shape.stretchY; b[o + 11] = surf.radius
            b[o + 12] = phase
            b[o + 13] = fam; b[o + 14] = c.shape.colorSlot.toFloat(); b[o + 15] = far
            b[o + 16] = phase + (px + pz * .6f) * 2.2f; b[o + 17] = phase * .7f + py * 2.6f
            t++
        }
    }
    return DioParticleData(b, count, spacing)
}

private fun nrm(x: Float, y: Float, z: Float, out: V3): V3 {
    val l = sqrt(x * x + y * y + z * z).let { if (it == 0f) 1f else it }
    return out.set(x / l, y / l, z / l)
}

internal fun buildDioCorridorData(spans: List<DioSpan>, density: Int, radius: Float = DIO_CORRIDOR_RADIUS): DioParticleData {
    val pointsPerSpan = normalizeDensity(min(density, DIO_MAX_CORRIDOR_POINTS_PER_SPAN))
    val ringSegments = max(12, min(256, sqrt(pointsPerSpan * 2.4f).roundToInt()))
    val rings = max(1, pointsPerSpan / ringSegments)
    val perSpan = ringSegments * rings
    val count = spans.size * perSpan
    val spanUnits = DIO_STEP_DISTANCE / radius
    val spacing = max(spanUnits / max(1, rings), TWO_PI_F / ringSegments)
    val b = FloatArray(count * DIO_PARTICLE_STRIDE)
    val right = V3(); val up = V3(); val radial = V3()
    var t = 0
    for (span in spans) for (ring in 0 until rings) {
        val k = if (rings > 1) ring.toFloat() / (rings - 1) else .5f
        val cx = span.start.x + (span.end.x - span.start.x) * k
        val cy = span.start.y + (span.end.y - span.start.y) * k
        val cz = span.start.z + (span.end.z - span.start.z) * k
        nrm(span.startRight.x + (span.endRight.x - span.startRight.x) * k, span.startRight.y + (span.endRight.y - span.startRight.y) * k, span.startRight.z + (span.endRight.z - span.startRight.z) * k, right)
        nrm(span.startUp.x + (span.endUp.x - span.startUp.x) * k, span.startUp.y + (span.endUp.y - span.startUp.y) * k, span.startUp.z + (span.endUp.z - span.startUp.z) * k, up)
        val longitudinal = span.pathStart + k
        val slot = (((span.pathStart + ring) % 2) + 2) % 2
        for (seg in 0 until ringSegments) {
            val angle = seg.toFloat() / ringSegments * TWO_PI_F
            val co = cos(angle); val si = sin(angle)
            nrm(right.x * co + up.x * si, right.y * co + up.y * si, right.z * co + up.z * si, radial)
            val o = t * DIO_PARTICLE_STRIDE
            b[o] = radial.x * radius; b[o + 1] = radial.y * radius; b[o + 2] = radial.z * radius
            b[o + 3] = radial.x; b[o + 4] = radial.y; b[o + 5] = radial.z
            b[o + 6] = cx; b[o + 7] = cy; b[o + 8] = cz
            b[o + 9] = 1f; b[o + 10] = 1f; b[o + 11] = radius
            b[o + 12] = longitudinal * 1.7f
            b[o + 13] = 3f; b[o + 14] = slot.toFloat(); b[o + 15] = 0f
            b[o + 16] = longitudinal * spanUnits; b[o + 17] = angle
            t++
        }
    }
    return DioParticleData(b, count, spacing)
}

// ---- 音频包络、涟漪池、弹性脉冲 ----

internal fun dioEnvelope(current: Float, target: Float, attack: Float, release: Float, dt: Float) =
    current + (target - current) * (1 - exp(-(if (target > current) attack else release) * dt))

internal class DioBandTracker { var fast = 0f; var floor = 0f; var peak = 0f; var armed = false; var primed = false }

internal class DioBandSignal(val transient: Float, val sustained: Float, val onset: Boolean)

internal fun stepDioBand(s: DioBandTracker, level: Float, dt: Float): DioBandSignal {
    val safe = level.coerceIn(0f, 1f)
    if (!s.primed) { s.fast = safe; s.floor = safe; s.peak = safe; s.primed = true } else {
        s.fast = dioEnvelope(s.fast, safe, 22f, 7f, dt)
        s.floor = dioEnvelope(s.floor, safe, 2.5f, 4f, dt)
        s.peak = dioEnvelope(s.peak, safe, 9f, .28f, dt)
    }
    val range = max(.12f, s.peak - s.floor)
    val transient = ((s.fast - s.floor) / range).coerceIn(0f, 1f)
    val sustained = (s.fast / max(.22f, s.peak)).coerceIn(0f, 1f)
    var onset = false
    if (!s.armed && transient >= .42f) { s.armed = true; onset = true } else if (s.armed && transient <= .2f) s.armed = false
    return DioBandSignal(transient, sustained, onset)
}

private class RippleBand(val strength: Float, val speed: Float, val width: Float, val wavenumber: Float)

private val RIPPLE_BANDS = arrayOf(RippleBand(1.45f, .9f, .66f, 3.4f), RippleBand(.9f, 1.6f, .36f, 5.5f), RippleBand(.5f, 2.5f, .22f, 9f))
internal const val DIO_RIPPLE_SLOTS_PER_BAND = 3
internal const val DIO_RIPPLE_COUNT = 9

internal class DioRipplePool {
    val sources = FloatArray(DIO_RIPPLE_COUNT * 4)
    val shapes = FloatArray(DIO_RIPPLE_COUNT * 4)
    private val cursor = IntArray(3)
    private var spawned = 0

    fun reset() { sources.fill(0f); shapes.fill(0f); cursor.fill(0); spawned = 0 }

    fun spawn(band: Int, strength: Float, now: Float, corridor: Boolean, readHeadAlong: Float) {
        val seed = dHashSeed("diorama-ripple:$spawned").toFloat()
        val preset = RIPPLE_BANDS[band]
        val height = dSeededUnit(seed + 1); val spread = dSeededUnit(seed + 2); val pace = dSeededUnit(seed + 3)
        val c = cursor[band]
        val o = (band * DIO_RIPPLE_SLOTS_PER_BAND + c) * 4
        if (corridor) {
            sources[o] = readHeadAlong + .4f + dSeededUnit(seed + 4) * 2.2f
            sources[o + 1] = dSeededUnit(seed + 5) * TWO_PI_F
            sources[o + 2] = 0f
        } else {
            val upv = dSeededUnit(seed + 4) * 2 - 1
            val around = dSeededUnit(seed + 5) * TWO_PI_F
            val ring = sqrt(max(0f, 1 - upv * upv))
            sources[o] = ring * cos(around); sources[o + 1] = upv; sources[o + 2] = ring * sin(around)
        }
        sources[o + 3] = now
        shapes[o] = preset.strength * strength * (.7f + height * .6f)
        shapes[o + 1] = preset.speed * (.8f + pace * .45f)
        shapes[o + 2] = preset.width * (.78f + spread * .5f)
        shapes[o + 3] = preset.wavenumber
        cursor[band] = (c + 1) % DIO_RIPPLE_SLOTS_PER_BAND
        spawned++
    }
}

private fun dSmoothstep(e0: Float, e1: Float, v: Float): Float {
    val a = ((v - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return a * a * (3 - 2 * a)
}

internal fun dioFlowSpeed(bass: DioBandSignal) = min(1.55f, .3f + bass.sustained.coerceIn(0f, 1f) * 1.25f)

internal fun dioClusterPulse(bass: DioBandSignal, mid: DioBandSignal) = min(
    DIO_PARTICLE_AUDIO_SCALE_MAX,
    1 + dSmoothstep(.1f, .9f, bass.transient) * .14f + dSmoothstep(.15f, .95f, mid.transient) * .05f,
)

internal fun dioPulseTarget(pulse: Float, gain: Float, corridor: Boolean) = 1 + (pulse - 1) * gain * (if (corridor) .12f else 1f)

internal class DioElastic { var value = 1f; var velocity = 0f }

internal fun stepDioElastic(s: DioElastic, target: Float, dt: Float): Float {
    var remaining = dt.coerceIn(0f, .1f)
    val safe = target.coerceIn(.9f, DIO_PARTICLE_AUDIO_SCALE_MAX)
    while (remaining > 0) {
        val step = min(1f / 240f, remaining)
        val acc = (safe - s.value) * 150 - s.velocity * 15
        s.velocity += acc * step
        s.value += s.velocity * step
        remaining -= step
    }
    s.value = s.value.coerceIn(.9f, DIO_PARTICLE_AUDIO_SCALE_MAX)
    return s.value
}

// ---- 颜色：sRGB↔线性与对比度适配（dioramaParticleMaterials.ts）----

internal fun srgbToLinear(c: Float) = if (c <= .04045f) c / 12.92f else Math.pow(((c + .055f) / 1.055f).toDouble(), 2.4).toFloat()
internal fun linearToSrgb(c: Float) = if (c <= .0031308f) c * 12.92f else 1.055f * Math.pow(c.toDouble(), 1 / 2.4).toFloat() - .055f

/** 线性 RGB。 */
internal fun argbToLinear(c: Int, out: FloatArray = FloatArray(3)): FloatArray {
    out[0] = srgbToLinear(((c shr 16) and 255) / 255f)
    out[1] = srgbToLinear(((c shr 8) and 255) / 255f)
    out[2] = srgbToLinear((c and 255) / 255f)
    return out
}

private fun lum(c: FloatArray) = .2126f * c[0] + .7152f * c[1] + .0722f * c[2]

private fun contrast(a: FloatArray, b: FloatArray): Float {
    val la = lum(a); val lb = lum(b)
    return (max(la, lb) + .05f) / (min(la, lb) + .05f)
}

private fun displayedContrast(color: FloatArray, bg: FloatArray): Float {
    val shown = FloatArray(3) { i ->
        val src = linearToSrgb(color[i] * .92f * .95f); val dst = linearToSrgb(bg[i])
        srgbToLinear(src * .72f + dst * .28f)
    }
    return contrast(shown, bg)
}

private fun lerp3(a: FloatArray, b: FloatArray, t: Float) = FloatArray(3) { a[it] + (b[it] - a[it]) * t }

internal fun adaptDioColor(color: FloatArray, bg: FloatArray, minimum: Float): FloatArray {
    if (displayedContrast(color, bg) >= minimum) return color.copyOf()
    val light = floatArrayOf(1f, 1f, 1f)
    val darkS = srgbToLinear(5f / 255f)
    val dark = floatArrayOf(darkS, darkS, darkS)
    val target = if (displayedContrast(light, bg) >= displayedContrast(dark, bg)) light else dark
    var lo = 0f; var hi = 1f
    repeat(10) {
        val m = (lo + hi) * .5f
        if (displayedContrast(lerp3(color, target, m), bg) >= minimum) hi = m else lo = m
    }
    return lerp3(color, target, hi)
}

// ---- 着色器（dioramaParticleShaders.ts，GLSL ES 1.00）----

internal const val DIO_PARTICLE_VS = """
#define RIPPLE_COUNT 9
attribute vec3 aPos;
attribute vec3 aNormal;
attribute vec3 aAnchor;
attribute vec3 aScale;
attribute float aPhase;
attribute vec3 aStyle;
attribute vec2 aWave;
uniform mat4 uView;
uniform mat4 uProj;
uniform vec3 uCamPos;
uniform float uTime;
uniform float uCorridor;
uniform float uAmplitude;
uniform float uMaxSwell;
uniform float uWaveNumberMax;
uniform float uDetail;
uniform vec4 uRippleSource[RIPPLE_COUNT];
uniform vec4 uRippleShape[RIPPLE_COUNT];
uniform float uOffsetGain;
uniform float uFlow;
uniform float uPulse;
uniform float uSpectralCentroid;
uniform float uViewportHeight;
uniform float uSizeBase;
uniform float uSizeGain;
uniform float uGlow;
uniform float uGlowPass;
uniform vec3 uPrimaryColor;
uniform vec3 uAccentColor;
uniform vec3 uSecondaryColor;
varying vec3 vColor;
varying float vAlpha;
varying float vReaction;
float hermite(float v) { return v * v * (3.0 - 2.0 * v); }
float resolveLife(float d) {
    float farT = clamp((27.0 - d) / 7.0, 0.0, 1.0);
    float nearT = clamp((d - 1.2) / 1.8, 0.0, 1.0);
    return hermite(farT) * hermite(nearT);
}
float ripplePacket(float r, float age, vec4 shape) {
    float dr = r - age * shape.y;
    float k = min(shape.w, uWaveNumberMax);
    float packet = exp(-(dr * dr) / (shape.z * shape.z)) * sin(dr * k);
    return shape.x * packet * exp(-age * 1.15) * exp(-r * 0.35);
}
float cloudRipples(vec3 unitPos, float phase) {
    float spin = cos(phase);
    float spun = sin(phase);
    float total = 0.0;
    for (int i = 0; i < RIPPLE_COUNT; i += 1) {
        vec4 source = uRippleSource[i];
        vec4 shape = uRippleShape[i];
        float age = uTime - source.w;
        if (shape.x <= 0.0 || age < 0.0) continue;
        vec3 origin = vec3(source.x * spin - source.z * spun, source.y, source.x * spun + source.z * spin);
        total += ripplePacket(distance(unitPos, origin), age, shape);
    }
    return total;
}
float corridorRipples(vec2 w) {
    float total = 0.0;
    for (int i = 0; i < RIPPLE_COUNT; i += 1) {
        vec4 source = uRippleSource[i];
        vec4 shape = uRippleShape[i];
        float age = uTime - source.w;
        if (shape.x <= 0.0 || age < 0.0) continue;
        float dAngle = w.y - source.y;
        vec2 delta = vec2(w.x - source.x, atan(sin(dAngle), cos(dAngle)));
        total += ripplePacket(length(delta), age, shape);
    }
    return total;
}
float cloudIdle(vec3 p) {
    return 0.11 * sin(p.x * 1.7 + uTime * 0.5) * cos(p.z * 1.4 - uTime * 0.37) + 0.06 * sin(p.y * 2.1 - uTime * 0.66);
}
float corridorIdle(vec2 w) {
    float t = uTime * uFlow;
    float region = 0.6 + 0.4 * sin(w.x * 0.42 - t * 0.33);
    float ripple = 0.62 * sin(w.x * 1.25 - t * 1.15) + 0.30 * sin(w.x * 0.8 + w.y * 2.0 - t * 0.8) + 0.08 * sin(w.y * 3.0 + t * 0.5);
    return region * ripple;
}
float cloudDetail(vec3 p) {
    float k = uWaveNumberMax * 0.7;
    return sin(p.x * k + uTime * 3.1) * sin(p.y * k - uTime * 2.6) * sin(p.z * k + uTime * 2.2);
}
float corridorDetail(vec2 w) {
    float k = uWaveNumberMax * 0.7;
    float n = max(1.0, floor(k));
    return sin(w.x * k + uTime * 3.1) * sin(w.y * n - uTime * 2.4);
}
void main() {
    float colorSlot = aStyle.y;
    float isFar = aStyle.z;
    vec3 normalDir = normalize(aNormal);
    float localRadius = aScale.z;
    vec3 basePos = aPos;
    basePos.y *= aScale.y;
    vec3 unitPos = aPos / localRadius;
    bool corridor = uCorridor > 0.5;
    float audio = corridor ? corridorRipples(aWave) : cloudRipples(unitPos, aPhase);
    float idle = corridor ? corridorIdle(aWave) : cloudIdle(unitPos);
    float detail = uDetail * smoothstep(0.06, 0.45, abs(audio));
    audio += (corridor ? corridorDetail(aWave) : cloudDetail(unitPos)) * detail * 0.3;
    float swell = clamp(audio + idle, -1.6, 1.6) * uAmplitude;
    vec3 displaced = basePos + normalDir * (swell * localRadius);
    float d = clamp(abs(clamp(audio, -1.6, 1.6) * uAmplitude) / max(uMaxSwell, 0.0001), 0.0, 1.0);
    displaced.z += sin(uTime * 0.6 + aPhase) * 0.12 * uOffsetGain * localRadius;
    displaced *= aScale.x * uPulse;
    vec3 worldPosition = aAnchor + displaced;
    float life = resolveLife(distance(worldPosition, uCamPos));
    vec4 mvPosition = uView * vec4(worldPosition, 1.0);
    float glowScale = mix(1.0, 1.9 + uGlow * 1.3, uGlowPass);
    float sizeWorld = (uSizeBase + (pow(d, 3.0) + detail * 0.35) * uSizeGain) * glowScale;
    float projected = sizeWorld * uViewportHeight * uProj[1][1] * 0.5 / max(-mvPosition.z, 0.1);
    gl_PointSize = clamp(projected, mix(1.4, 2.0, uGlowPass), mix(26.0, 64.0, uGlowPass));
    gl_Position = uProj * mvPosition;
    float gradientPhase = (dot(basePos, vec3(0.2, 0.16, 0.13)) + aPhase * 0.05 + colorSlot * 0.5 + uTime * 0.02 + uSpectralCentroid * 0.3) * 6.283;
    vec3 wgt = max(vec3(0.0), 0.5 + 0.5 * cos(gradientPhase - vec3(0.0, 2.094, 4.188)));
    wgt *= wgt; wgt /= max(wgt.x + wgt.y + wgt.z, 0.001);
    vec3 baseColor = uPrimaryColor * wgt.x + uAccentColor * wgt.y + uSecondaryColor * wgt.z;
    vec3 hotColor = mix(uAccentColor, uSecondaryColor, smoothstep(0.2, 0.9, uSpectralCentroid));
    float hot = min(1.0, smoothstep(0.1, 0.75, d) * 0.75 + detail * 0.3);
    vColor = mix(baseColor, hotColor, hot) * (0.92 + d * 0.5);
    float layerBase = mix(0.72, 0.5, isFar);
    vAlpha = uGlowPass > 0.5 ? life * smoothstep(0.1, 0.8, d) * 1.15 : life * min(1.0, layerBase + d * 0.28);
    vReaction = d;
}
"""

internal const val DIO_PARTICLE_FS = """
precision highp float;
uniform float uGlow;
uniform float uGlowPass;
varying vec3 vColor;
varying float vAlpha;
varying float vReaction;
vec3 toSrgb(vec3 c) {
    vec3 s = max(c, vec3(0.0));
    return mix(pow(s, vec3(0.41666)) * 1.055 - vec3(0.055), s * 12.92, vec3(lessThanEqual(s, vec3(0.0031308))));
}
void main() {
    vec2 point = gl_PointCoord - vec2(0.5);
    float radius = length(point);
    if (uGlowPass > 0.5) {
        float halo = pow(clamp(1.0 - radius * 2.0, 0.0, 1.0), 1.7);
        float alpha = min(0.5, halo * vAlpha * uGlow * 0.4);
        if (alpha < 0.003) discard;
        gl_FragColor = vec4(toSrgb(vColor * (1.0 + uGlow * 0.25)) * alpha, alpha);
        return;
    }
    float core = 1.0 - smoothstep(0.14, 0.48, radius);
    float alpha = core * vAlpha;
    if (alpha < 0.01) discard;
    gl_FragColor = vec4(toSrgb(vColor * (0.95 + vReaction * 0.22)) * alpha, alpha);
}
"""
