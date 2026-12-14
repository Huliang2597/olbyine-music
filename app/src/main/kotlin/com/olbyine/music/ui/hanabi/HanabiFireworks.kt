// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火的烟花：14 种烟花的闭式解粒子（位置、亮度、颜色只由时间决定）、升空尾迹、闪光。
// 移植自 hanabi/mg/burstPlan.ts 与 catalog.ts 的 BURST_PRESETS。
package com.olbyine.music.ui.hanabi

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private class Preset(val count: Int, val radius: Double, val duration: Double, val trail: Double, val twinkle: Double)

private val BURST_PRESETS = mapOf(
    "kiku" to Preset(96, 0.3, 1.9, 0.65, 0.2),
    "botan" to Preset(84, 0.26, 1.4, 0.1, 0.1),
    "yanagi" to Preset(64, 0.3, 3.2, 0.9, 0.3),
    "kamuro" to Preset(110, 0.36, 3.6, 0.95, 0.55),
    "senrin" to Preset(72, 0.22, 1.7, 0.3, 0.45),
    "ring" to Preset(60, 0.26, 1.4, 0.3, 0.1),
    "heart" to Preset(60, 0.2, 1.6, 0.2, 0.2),
    "star" to Preset(55, 0.2, 1.6, 0.2, 0.3),
    "palm" to Preset(36, 0.32, 2.3, 0.8, 0.1),
    "crossette" to Preset(40, 0.26, 1.9, 0.4, 0.2),
    "strobe" to Preset(72, 0.28, 2.3, 0.15, 1.0),
    "hachi" to Preset(50, 0.24, 1.6, 0.6, 0.5),
    "willow-ring" to Preset(100, 0.34, 2.8, 0.7, 0.3),
    "mine" to Preset(84, 0.5, 1.8, 0.7, 0.3),
)

internal fun burstPreset(kind: String, colors: IntArray = intArrayOf(0, 1, 2)): BurstSpec {
    val p = BURST_PRESETS[kind] ?: BURST_PRESETS.getValue("kiku")
    return BurstSpec(kind, p.count, p.radius, p.duration, colors, p.trail, p.twinkle)
}

internal class StarPlan(
    val x0: Double, val y0: Double, val vx: Double, val vy: Double, val drag: Double, val fall: Double,
    val start: Double, val life: Double, val size: Double, val color: Int, val endColor: Int, val shift: Double,
    val trailColor: Int, val trail: Double, val segments: Int, val fadeTail: Double, val strobe: Double,
    val strobeFrom: Double, val twinkle: Double, val glitter: Double, val spiral: Double, val spin: Double,
    val phase: Double, val depth: Double, val tex: Int,
) {
    var rank = 0.0
}

internal class FlashPlan(val x: Double, val y: Double, val at: Double, val size: Double, val color: Int, val life: Double)

internal class BurstPlan(val at: Double, val end: Double, val stars: List<StarPlan>, val flashes: List<FlashPlan>)

private const val GOLDEN = 0.6180339887498949
private const val GOLDEN_ANGLE = 2.399963229728653

private fun sparkColor(p: HanabiPalette, colors: IntArray, i: Int): Int {
    val sparks = p.sparks.ifEmpty { listOf(WHITE) }
    val n = sparks.size
    val index = if (colors.isNotEmpty()) colors[((i % colors.size) + colors.size) % colors.size] else i
    return sparks[((index % n) + n) % n]
}

/** 一朵烟花的全部粒子（构建时算一次，之后每帧按时间取值）。 */
internal fun planBurst(event: BurstEvent, palette: HanabiPalette, unit: Double, amount: Double): BurstPlan {
    val spec = event.spec
    val kind = spec.kind
    val rng = Rng("${event.seed}:$kind")
    val R = max(4.0, spec.radius * unit * (if (event.scale == 0.0) 1.0 else event.scale))
    val D = max(0.2, spec.duration)
    val at = event.at
    val n = max(0, (spec.count * max(0.0, amount)).roundToInt())
    val trailK = clamp01(spec.trail)
    val twinkleK = clamp01(spec.twinkle)
    val squash = event.squash
    val cosR = cos(event.rotation)
    val sinR = sin(event.rotation)
    fun c(i: Int) = sparkColor(palette, spec.colors, i)
    val stars = ArrayList<StarPlan>()
    val flashes = ArrayList<FlashPlan>()
    val minSize = max(1.4, unit * 0.0022)

    fun add(
        vx: Double, vy: Double, drag: Double, life: Double, size: Double, color: Int,
        x0: Double = 0.0, y0: Double = 0.0, start: Double = 0.0, fall: Double = 0.0, endColor: Int = color,
        shift: Double = 1.0, trailColor: Int = mixColor(color, EMBER, 0.3), trail: Double = 0.0, segments: Int = 3,
        fadeTail: Double = 0.3, strobe: Double = 0.0, strobeFrom: Double = 0.0, twinkle: Double = 0.0,
        glitter: Double = 0.0, spiral: Double = 0.0, spin: Double = 0.0, depth: Double = 1.0, tex: Int = 0,
    ) {
        val l = min(life, D - start - 0.02)
        if (l <= 0.05) return
        val phase = rng() * TAU
        stars += StarPlan(
            event.x + x0, event.y + y0, vx, vy, drag, fall, at + start, l, max(minSize, size), color, endColor, shift,
            trailColor, trail, if (trail > 0) max(1, segments) else 0, fadeTail, strobe, strobeFrom, twinkle, glitter,
            spiral, spin, phase, depth, tex,
        )
    }
    fun flash(x: Double, y: Double, delay: Double, size: Double, color: Int, life: Double = 0.32) {
        if (delay >= D) return
        flashes += FlashPlan(event.x + x, event.y + y, at + delay, size, mixColor(color, WHITE, 0.7), min(life, D - delay))
    }
    val tiltA = rng() * TAU
    val tiltCos = cos(tiltA)
    val tiltSin = sin(tiltA)
    val v3 = DoubleArray(3)
    fun sphere(i: Int, count: Int, jitter: Double = 0.25): DoubleArray {
        val z = 1 - 2.0 * (i + 0.5) / count
        val r = sqrt(max(0.0, 1 - z * z))
        val phi = i * GOLDEN_ANGLE + (rng() - 0.5) * jitter
        val x = r * cos(phi)
        val y0 = r * sin(phi)
        v3[0] = x; v3[1] = y0 * tiltCos - z * tiltSin; v3[2] = y0 * tiltSin + z * tiltCos
        return v3
    }
    val v2 = DoubleArray(2)
    fun planar(x: Double, y: Double): DoubleArray {
        val sy = y * squash
        v2[0] = x * cosR - sy * sinR; v2[1] = x * sinR + sy * cosR
        return v2
    }
    fun depthOf(z: Double) = 0.62 + 0.38 * (z + 1) / 2
    fun life(lo: Double, hi: Double) = D * lerp(lo, hi, rng())
    val c0 = c(0)
    val c1 = c(1)
    val c2 = c(2)

    when (kind) {
        "kiku" -> {
            val core = (n * 0.2).roundToInt()
            val main = n - core
            val k = 3.2
            for (i in 0 until main) {
                val d = sphere(i, main)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * (0.94 + rng() * 0.12)
                add(dx * speed, dy * speed, k, life(0.78, 0.98), R * 0.02, c0, fall = R * 0.3, endColor = mixColor(c0, WHITE, 0.65),
                    shift = 0.7, trail = 0.1 + trailK * 0.38, segments = 3, trailColor = mixColor(c0, EMBER, 0.3), twinkle = twinkleK, depth = depthOf(dz))
            }
            for (i in 0 until core) {
                val d = sphere(i, core)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * 3.6 * 0.42 * (0.95 + rng() * 0.1)
                add(dx * speed, dy * speed, 3.6, life(0.4, 0.55), R * 0.017, c1, fall = R * 0.2, trail = 0.04 + trailK * 0.08, segments = 1,
                    fadeTail = 0.2, depth = depthOf(dz))
            }
            flash(0.0, 0.0, 0.0, R * 1.1, c0, 0.36)
        }
        "botan" -> {
            val core = (n * 0.22).roundToInt()
            val main = n - core
            val k = 3.6
            for (i in 0 until main) {
                val d = sphere(i, main, 0.12)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * (0.97 + rng() * 0.06)
                add(dx * speed, dy * speed, k, life(0.85, 0.97), R * 0.034, c0, fall = R * 0.24, endColor = c1, shift = 0.48,
                    fadeTail = 0.12, twinkle = twinkleK * 0.6, depth = depthOf(dz))
            }
            for (i in 0 until core) {
                val d = sphere(i, core, 0.12)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * 0.5
                add(dx * speed, dy * speed, k, life(0.6, 0.72), R * 0.03, c2, fall = R * 0.2, endColor = mixColor(c2, WHITE, 0.5),
                    shift = 0.55, fadeTail = 0.12, depth = depthOf(dz))
            }
            flash(0.0, 0.0, 0.0, R * 1.2, c0, 0.3)
        }
        "yanagi" -> {
            val k = 2.5
            val gold = mixColor(c0, GOLD, 0.6)
            for (i in 0 until n) {
                val d = sphere(i, n, 0.4)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * 0.72 * (0.9 + rng() * 0.2)
                add(dx * speed, dy * speed - R * 0.25, k, life(0.88, 0.99), R * 0.013, gold, fall = R * 0.95,
                    endColor = mixColor(gold, EMBER, 0.6), shift = 0.6, trail = 0.35 + trailK * 0.95, segments = 4,
                    trailColor = mixColor(gold, EMBER, 0.35), fadeTail = 0.45, glitter = 0.25 + twinkleK * 0.5, depth = depthOf(dz) * 0.9)
            }
            flash(0.0, 0.0, 0.0, R * 0.8, gold, 0.3)
        }
        "kamuro" -> {
            val k = 3.0
            val gold = mixColor(c0, GOLD, 0.78)
            for (i in 0 until n) {
                val d = sphere(i, n, 0.2)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * 1.05 * (0.95 + rng() * 0.1)
                add(dx * speed, dy * speed - R * 0.12, k, life(0.9, 0.99), R * 0.017, gold, fall = R * 0.55,
                    endColor = mixColor(gold, EMBER, 0.5), shift = 0.55, trail = 0.45 + trailK * 0.8, segments = 4,
                    trailColor = mixColor(gold, EMBER, 0.25), fadeTail = 0.5, glitter = 0.55 + twinkleK * 0.45, depth = depthOf(dz))
            }
            flash(0.0, 0.0, 0.0, R * 1.3, gold, 0.42)
        }
        "senrin" -> {
            val flowers = max(4, min(10, (n / 14.0).roundToInt()))
            val per = max(6, (n.toDouble() / flowers).roundToInt())
            val k = 4.4
            for (f in 0 until flowers) {
                val angle = f * GOLDEN_ANGLE + rng() * 0.6
                val dist = R * 0.78 * sqrt((f + 0.5) / flowers)
                val ox = cos(angle) * dist
                val oy = sin(angle) * dist
                val delay = 0.06 + f.toDouble() / flowers * D * 0.42 + rng() * 0.05
                val r = R * (0.2 + rng() * 0.08)
                val color = c(f)
                for (i in 0 until per) {
                    val d = sphere(i, per, 0.3)
                    val dx = d[0]; val dy = d[1]; val dz = d[2]
                    val speed = r * k * (0.92 + rng() * 0.16)
                    add(dx * speed, dy * speed, k, D * (0.32 + rng() * 0.12), R * 0.017, color, x0 = ox, y0 = oy, start = delay,
                        fall = R * 0.16, endColor = mixColor(color, WHITE, 0.6), shift = 0.65, trail = trailK * 0.08, segments = 1,
                        fadeTail = 0.25, twinkle = 0.3 + twinkleK * 0.7, depth = depthOf(dz))
                }
                flash(ox, oy, delay, r * 1.4, color, 0.22)
            }
        }
        "ring" -> {
            val k = 3.4
            val outer = (n * 0.7).roundToInt()
            val inner = (n * 0.2).roundToInt()
            val core = n - outer - inner
            fun ringOf(count: Int, reach: Double, color: Int, size: Double, lifeLow: Double) {
                for (i in 0 until count) {
                    val d = planar(cos(TAU * i / count), sin(TAU * i / count))
                    val dx = d[0]; val dy = d[1]
                    val speed = R * k * reach * (0.99 + rng() * 0.02)
                    add(dx * speed, dy * speed, k, life(lifeLow, lifeLow + 0.12), size, color, fall = R * 0.18,
                        endColor = mixColor(color, WHITE, 0.5), shift = 0.75, trail = 0.05 + trailK * 0.2, segments = 2, twinkle = twinkleK)
                }
            }
            ringOf(outer, 1.0, c0, R * 0.022, 0.85)
            ringOf(inner, 0.58, c1, R * 0.018, 0.7)
            for (i in 0 until core) {
                val d = sphere(i, max(1, core))
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * 0.18
                add(dx * speed, dy * speed, k, life(0.45, 0.6), R * 0.02, c2, fall = R * 0.15, depth = depthOf(dz))
            }
            flash(0.0, 0.0, 0.0, R * 0.9, c0, 0.3)
        }
        "heart", "star" -> {
            val k = 3.4
            val outline = max(12, (n * 0.88).roundToInt())
            for (i in 0 until outline) {
                val u = i.toDouble() / outline
                val x: Double
                val y: Double
                if (kind == "heart") {
                    val t = u * TAU
                    x = 16 * sin(t).pow(3) / 17
                    y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)) / 17
                } else {
                    val edge = u * 10
                    val e = floor(edge).toInt()
                    val f = edge - e
                    fun vx(index: Int) = (if (index % 2 == 0) 1.0 else 0.4) * cos(-PI / 2 + index * PI / 5)
                    fun vy(index: Int) = (if (index % 2 == 0) 1.0 else 0.4) * sin(-PI / 2 + index * PI / 5)
                    x = lerp(vx(e), vx(e + 1), f)
                    y = lerp(vy(e), vy(e + 1), f)
                }
                val d = planar(x, y)
                val dx = d[0]; val dy = d[1]
                val speed = R * k * (0.99 + rng() * 0.02)
                add(dx * speed, dy * speed, k, life(0.8, 0.92), R * 0.024, c0, fall = R * 0.1, endColor = mixColor(c0, WHITE, 0.55),
                    shift = 0.7, trail = 0.04 + trailK * 0.1, segments = 1, fadeTail = 0.25, twinkle = twinkleK)
            }
            val core = n - outline
            for (i in 0 until core) {
                val d = sphere(i, max(1, core))
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * 0.15
                add(dx * speed, dy * speed, k, life(0.4, 0.55), R * 0.018, c1, fall = R * 0.1, depth = depthOf(dz))
            }
            flash(0.0, 0.0, 0.0, R * 0.8, c0, 0.28)
        }
        "palm" -> {
            val branches = max(6, min(14, (n / 9.0).roundToInt()))
            val crumbs = max(0, min(6, (n - branches) / branches))
            val k = 2.3
            val gold = mixColor(c0, GOLD, 0.45)
            for (b in 0 until branches) {
                val angle = TAU * b / branches + (rng() - 0.5) * 0.35
                val up = -sin(angle)
                val reach = 1 + up * 0.15 + (rng() - 0.5) * 0.1
                val dx = cos(angle)
                val dy = sin(angle)
                val speed = R * k * reach
                add(dx * speed, dy * speed, k, life(0.88, 0.98), R * 0.05, gold, fall = R * 0.7, endColor = mixColor(gold, EMBER, 0.55),
                    shift = 0.55, trail = 0.4 + trailK * 0.55, segments = 5, trailColor = mixColor(gold, EMBER, 0.3), fadeTail = 0.4,
                    glitter = 0.3 + twinkleK * 0.4)
                for (j in 0 until crumbs) {
                    val f = 0.9 - j * 0.1
                    add(dx * speed * f + (rng() - 0.5) * R * 0.3, dy * speed * f + (rng() - 0.5) * R * 0.3, k, life(0.55, 0.85),
                        R * 0.014, mixColor(gold, WHITE, 0.3), fall = R * 0.75, trail = 0.08, segments = 1, fadeTail = 0.5, glitter = 0.8)
                }
            }
            flash(0.0, 0.0, 0.0, R * 1.0, gold, 0.4)
        }
        "crossette" -> {
            val parents = max(6, min(16, (n / 5.0).roundToInt()))
            val k = 2.8
            val kc = 3.4
            val fall = R * 0.32
            for (p in 0 until parents) {
                val angle = TAU * p / parents + (rng() - 0.5) * 0.4
                val speed = R * k * 0.72 * (0.9 + rng() * 0.2)
                val vx = cos(angle) * speed
                val vy = sin(angle) * speed
                val split = D * (0.28 + rng() * 0.08)
                add(vx, vy, k, split, R * 0.024, c0, fall = fall, trail = 0.08 + trailK * 0.2, segments = 2, fadeTail = 0.05)
                val e = exp(-k * split)
                val f = (1 - e) / k
                val sx = vx * f
                val sy = vy * f + fall * (split - f)
                val svx = vx * e
                val svy = (vy - fall) * e + fall
                val turn = angle + PI / 4 + (rng() - 0.5) * 0.3
                for (q in 0 until 4) {
                    val a = turn + q * PI / 2
                    val cs = R * kc * 0.36
                    add(svx * 0.35 + cos(a) * cs, svy * 0.35 + sin(a) * cs, kc, D * (0.45 + rng() * 0.12), R * 0.018, c1,
                        x0 = sx, y0 = sy, start = split, fall = R * 0.38, endColor = mixColor(c1, WHITE, 0.5), shift = 0.7,
                        trail = 0.06 + trailK * 0.18, segments = 2, twinkle = twinkleK)
                }
                flash(sx, sy, split, R * 0.2, c1, 0.16)
            }
            flash(0.0, 0.0, 0.0, R * 0.8, c0, 0.3)
        }
        "strobe" -> {
            val k = 4.0
            val white = mixColor(c0, WHITE, 0.55)
            for (i in 0 until n) {
                val d = sphere(i, n, 0.6)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * k * 0.88 * (0.8 + rng() * 0.3)
                val lf = life(0.85, 0.99)
                val strobe = 7 + rng() * 7
                val from = 0.3 + rng() * 0.25
                add(dx * speed, dy * speed, k, lf, R * 0.028, white, fall = R * 0.12, endColor = c(i), shift = 0.25,
                    strobe = strobe, strobeFrom = from, fadeTail = 0.15, depth = depthOf(dz), tex = if (rng() < 0.3) 1 else 0)
            }
            flash(0.0, 0.0, 0.0, R * 0.9, white, 0.3)
        }
        "hachi" -> {
            val k = 2.5
            val silver = mixColor(c0, WHITE, 0.7)
            for (i in 0 until n) {
                val angle = rng() * TAU
                val speed = R * k * (0.3 + rng() * 0.6)
                val lf = life(0.5, 0.98)
                val spiral = R * (0.05 + rng() * 0.11)
                val spin = (if (rng() < 0.5) -1 else 1) * (9 + rng() * 12)
                add(cos(angle) * speed, sin(angle) * speed, k, lf, R * 0.013, silver, fall = R * 0.25, endColor = c(i), shift = 0.6,
                    trail = 0.08 + trailK * 0.14, segments = 2, trailColor = mixColor(silver, EMBER, 0.3), spiral = spiral, spin = spin,
                    twinkle = 0.4 + twinkleK * 0.6, fadeTail = 0.3)
            }
            flash(0.0, 0.0, 0.0, R * 0.6, silver, 0.24)
        }
        "willow-ring" -> {
            val inner = (n * 0.35).roundToInt()
            val outer = n - inner
            val gold = mixColor(c1, GOLD, 0.7)
            for (i in 0 until inner) {
                val d = planar(cos(TAU * i / inner), sin(TAU * i / inner))
                val dx = d[0]; val dy = d[1]
                val speed = R * 3.6 * 0.46
                add(dx * speed, dy * speed, 3.6, life(0.45, 0.55), R * 0.03, c0, fall = R * 0.15, endColor = mixColor(c0, WHITE, 0.5),
                    shift = 0.6, fadeTail = 0.1)
            }
            for (i in 0 until outer) {
                val d = sphere(i, outer, 0.4)
                val dx = d[0]; val dy = d[1]; val dz = d[2]
                val speed = R * 2.6 * (0.92 + rng() * 0.12)
                add(dx * speed, dy * speed - R * 0.2, 2.6, life(0.88, 0.99), R * 0.013, gold, fall = R * 0.9,
                    endColor = mixColor(gold, EMBER, 0.6), shift = 0.6, trail = 0.35 + trailK * 0.9, segments = 4,
                    trailColor = mixColor(gold, EMBER, 0.3), fadeTail = 0.45, glitter = 0.3 + twinkleK * 0.4, depth = depthOf(dz) * 0.9)
            }
            flash(0.0, 0.0, 0.0, R * 1.0, c0, 0.34)
        }
        "mine" -> {
            val volleys = max(4, min(8, (D * 2.6).roundToInt()))
            val per = max(4, (n.toDouble() / volleys).roundToInt())
            val k = 1.7
            for (v in 0 until volleys) {
                val delay = v.toDouble() / volleys * D * 0.55
                val lean = (if (v % 2 == 0) -1 else 1) * (0.12 + rng() * 0.2)
                val color = c(v)
                val lifeV = min(0.9 + rng() * 0.5, D * 0.6)
                for (i in 0 until per) {
                    val angle = -PI / 2 + lean + ((i + 0.5) / per - 0.5) * 1.3 + (rng() - 0.5) * 0.12
                    val speed = R * k * (1.45 + rng() * 0.45)
                    add(cos(angle) * speed, sin(angle) * speed, k, lifeV * (0.8 + rng() * 0.2), R * 0.02, color, start = delay,
                        fall = R * 0.9, endColor = mixColor(color, WHITE, 0.6), shift = 0.7, trail = 0.1 + trailK * 0.3, segments = 3,
                        fadeTail = 0.3, twinkle = twinkleK)
                }
                flash(0.0, 0.0, delay, R * 0.35, color, 0.18)
            }
        }
    }
    for (i in stars.indices) stars[i].rank = ((i + 1) * GOLDEN) % 1
    var end = at
    for (s in stars) end = max(end, s.start + s.life)
    for (f in flashes) end = max(end, f.at + f.life)
    return BurstPlan(at, end, stars, flashes)
}

// ---------------------------------------------------------------------------------------------
// 每帧取值

internal class Pt(var x: Double = 0.0, var y: Double = 0.0)

internal fun starPosition(s: StarPlan, tau: Double, out: Pt): Pt {
    val t = if (tau < 0) 0.0 else tau
    val e = exp(-s.drag * t)
    val f = (1 - e) / s.drag
    var x = s.x0 + s.vx * f
    var y = s.y0 + s.vy * f + s.fall * (t - f)
    if (s.spiral > 0) {
        val r = s.spiral * (1 - exp(-3 * t))
        val a = s.phase + s.spin * t
        x += r * cos(a)
        y += r * sin(a)
    }
    out.x = x
    out.y = y
    return out
}

private fun starBase(s: StarPlan, tau: Double): Double {
    if (tau < 0 || tau > s.life) return 0.0
    val u = tau / s.life
    var b = s.depth * clamp01(tau / 0.035)
    if (u > 1 - s.fadeTail) {
        val k = (1 - u) / s.fadeTail
        b *= k * k * (3 - 2 * k)
    }
    return b
}

private fun starBrightness(s: StarPlan, tau: Double): Double {
    var b = starBase(s, tau)
    if (b <= 0) return 0.0
    if (s.strobe > 0 && tau > s.strobeFrom) b *= if ((tau * s.strobe + s.phase) % 1 < 0.42) 1.0 else 0.05
    val u = tau / s.life
    if (s.twinkle > 0 && u > 0.5) {
        val n = hash01(floor(tau * 24), s.phase * 97)
        b *= 1 - s.twinkle * clamp01((u - 0.5) / 0.2) * (if (n < 0.45) 0.85 else 0.0)
    }
    return b
}

private fun glittering(s: StarPlan, tau: Double) = s.glitter > 0 && hash01(floor(tau * 30), s.phase * 53) < s.glitter * 0.35

private fun starColor(s: StarPlan, tau: Double): Int {
    val u = tau / s.life
    var color = if (s.shift < 1) mixColor(s.color, s.endColor, (u - s.shift) / 0.1) else s.color
    if (glittering(s, tau)) color = mixColor(color, WHITE, 0.75)
    return color
}

private fun starSize(s: StarPlan, tau: Double): Double {
    var size = s.size * (1 - 0.45 * clamp01(tau / s.life))
    if (glittering(s, tau)) size *= 1.6
    return size
}

/** 火花的画法：glow 柔光点，star4 四角星，dot 实心点，streak 拖尾段，flash 叠加闪光。 */
internal enum class SparkTex { glow, dot, star4, streak, flash }

internal fun interface SparkSink {
    /** (x, y) 为中心；w、h 为宽高（streak：h 为长度、w 为粗细，rotation 为朝向）。返回 false 表示预算用完。 */
    fun emit(tex: SparkTex, x: Double, y: Double, w: Double, h: Double, rotation: Double, alpha: Double, tint: Int): Boolean
}

private val scratchA = Pt()
private val scratchB = Pt()

private fun emitSegment(sink: SparkSink, ax: Double, ay: Double, b: Pt, thickness: Double, alpha: Double, tint: Int): Boolean {
    val dx = ax - b.x
    val dy = ay - b.y
    val length = hypot(dx, dy)
    if (length < 0.6 || alpha < 0.01) return true
    return sink.emit(SparkTex.streak, (ax + b.x) / 2, (ay + b.y) / 2, thickness, length + thickness * 0.5, atan2(dy, dx) + PI / 2, alpha, tint)
}

private fun burstActive(p: BurstPlan, time: Double) = time >= p.at && time <= p.end

internal fun drawBursts(plans: List<BurstPlan>, time: Double, budget: Int, sink: SparkSink): Int {
    var demandStars = 0
    var demandFlashes = 0
    for (p in plans) {
        if (!burstActive(p, time)) continue
        for (f in p.flashes) if (time >= f.at && time < f.at + f.life) demandFlashes += 2
        for (s in p.stars) {
            val tau = time - s.start
            if (tau >= 0 && tau <= s.life) demandStars += 1 + s.segments
        }
    }
    if (demandStars + demandFlashes == 0 || budget <= 0) return 0
    val keep = if (demandStars + demandFlashes <= budget) 2.0 else max(0.0, (budget - demandFlashes) * 0.97) / max(1, demandStars)
    var used = 0
    val put = SparkSink { t, x, y, w, h, r, a, tint ->
        if (used >= budget) return@SparkSink false
        if (!sink.emit(t, x, y, w, h, r, a, tint)) return@SparkSink false
        used += 1
        true
    }
    for (p in plans) {
        if (!burstActive(p, time)) continue
        for (f in p.flashes) {
            val age = time - f.at
            if (age < 0 || age >= f.life) continue
            val k = age / f.life
            val alpha = clamp01(age / 0.02) * (1 - k).pow(2)
            val halo = f.size * (0.55 + 0.6 * sqrt(k))
            if (!put.emit(SparkTex.flash, f.x, f.y, halo, halo, 0.0, alpha * 0.55, f.color)) return used
            val core = f.size * 0.35 * (1 - k * 0.6)
            if (!put.emit(SparkTex.flash, f.x, f.y, core, core, 0.0, alpha, WHITE)) return used
        }
    }
    for (p in plans) {
        if (!burstActive(p, time)) continue
        for (s in p.stars) {
            val tau = time - s.start
            if (tau < 0 || tau > s.life || s.rank >= keep) continue
            val base = starBase(s, tau)
            if (base <= 0) continue
            val head = starPosition(s, tau, scratchA)
            val hx = head.x
            val hy = head.y
            val size = starSize(s, tau)
            if (s.segments > 0) {
                val step = s.trail / s.segments
                var px = hx
                var py = hy
                for (j in 1..s.segments) {
                    val back = max(0.0, tau - step * j)
                    val old = starPosition(s, back, scratchB)
                    val fade = (1 - (j - 1).toDouble() / s.segments).pow(1.3)
                    val thickness = max(1.2, size * 0.75 * (1 - 0.45 * (j.toDouble() / s.segments)))
                    if (!emitSegment(put, px, py, old, thickness, base * fade * 0.95, s.trailColor)) return used
                    px = old.x
                    py = old.y
                    if (back <= 0) break
                }
            }
            val alpha = starBrightness(s, tau)
            if (alpha < 0.01) continue
            val drawn = size * 3.4
            if (!put.emit(if (s.tex == 1) SparkTex.star4 else SparkTex.glow, hx, hy, drawn, drawn, s.phase, alpha, starColor(s, tau))) return used
        }
    }
    return used
}

// ---------------------------------------------------------------------------------------------
// 升空

private const val LAUNCH_EMBER_LIFE = 0.6
private const val LAUNCH_EMBER_STEP = 0.032
private const val LAUNCH_TRAIL_SEGMENTS = 5

private fun launchHead(l: LaunchEvent, p: Double, salt: Double, out: Pt): Pt {
    val k = clamp01(p)
    val rise = 1 - (1 - k).pow(2)
    val span = hypot(l.toX - l.fromX, l.toY - l.fromY)
    val freq = 2.2 + hash01(1.0, salt) * 1.6
    val phase = hash01(2.0, salt) * TAU
    val sway = sin(k * freq * TAU + phase) * span * 0.018 * (1 - k * 0.7)
    out.x = lerp(l.fromX, l.toX, rise) + sway
    out.y = lerp(l.fromY, l.toY, rise)
    return out
}

internal fun launchEnd(l: LaunchEvent) = l.at + l.duration + LAUNCH_EMBER_LIFE

internal fun drawLaunch(l: LaunchEvent, time: Double, unit: Double, sink: SparkSink): Boolean {
    val age = time - l.at
    if (age < 0 || time > launchEnd(l)) return true
    val salt = ((hashString(l.seed).toLong() and 0xffffffffL) % 100000).toDouble()
    val duration = max(0.05, l.duration)
    val color = l.color
    val ember = mixColor(color, GOLD, 0.55)
    val size = unit * 0.009
    val firstJ = max(0, ceil((age - LAUNCH_EMBER_LIFE) / LAUNCH_EMBER_STEP).toInt())
    val lastJ = floor(min(age, duration) / LAUNCH_EMBER_STEP).toInt()
    for (j in firstJ..lastJ) {
        val born = j * LAUNCH_EMBER_STEP
        val tau = age - born
        if (tau < 0 || tau > LAUNCH_EMBER_LIFE) continue
        val from = launchHead(l, born / duration, salt, scratchB)
        val vx = (hash01(j * 3 + 1.0, salt) - 0.5) * unit * 0.12
        val vy = (hash01(j * 3 + 2.0, salt) - 0.2) * unit * 0.05
        val drag = 2.4
        val fall = unit * 0.09
        val e = exp(-drag * tau)
        val f = (1 - e) / drag
        val x = from.x + vx * f
        val y = from.y + vy * f + fall * (tau - f)
        val k = tau / LAUNCH_EMBER_LIFE
        val flicker = if (hash01(j * 7 + floor(tau * 20), salt) < 0.3) 0.4 else 1.0
        val alpha = (1 - k).pow(1.5) * flicker * 0.85
        val s = size * (0.35 + hash01(j * 5.0, salt) * 0.35) * (1 - k * 0.5)
        if (!sink.emit(SparkTex.glow, x, y, s * 2.6, s * 2.6, 0.0, alpha, ember)) return false
    }
    if (age > duration) return true
    val p = age / duration
    val head = launchHead(l, p, salt, scratchA)
    val hx = head.x
    val hy = head.y
    var px = hx
    var py = hy
    for (j in 1..LAUNCH_TRAIL_SEGMENTS) {
        val old = launchHead(l, max(0.0, p - 0.07 * j / duration), salt, scratchB)
        val fade = 1 - (j - 1).toDouble() / LAUNCH_TRAIL_SEGMENTS
        if (!emitSegment(sink, px, py, old, max(1.0, size * 0.9 * fade), 0.8 * fade, mixColor(color, EMBER, 0.3))) return false
        px = old.x
        py = old.y
    }
    val pulse = 0.85 + 0.15 * sin(age * 40 + salt)
    val dim = 1 - 0.35 * clamp01((p - 0.8) / 0.2)
    if (!sink.emit(SparkTex.glow, hx, hy, size * 4.2 * pulse, size * 4.2 * pulse, 0.0, 0.9 * dim, color)) return false
    return sink.emit(SparkTex.dot, hx, hy, size * 0.9, size * 0.9, 0.0, dim, mixColor(color, WHITE, 0.8))
}

internal fun roundD(v: Double) = round(v)
