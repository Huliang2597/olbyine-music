// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火的逐字动画：17 种入场、9 种被唱到、7 种退场的姿态函数，入场 / 退场排程与砸字震动。
// 移植自 hanabi/text/animations.ts。位移以字号为单位，旋转为弧度。
package com.olbyine.music.ui.hanabi

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin

internal class GlyphPose {
    var dx = 0.0; var dy = 0.0; var scaleX = 1.0; var scaleY = 1.0; var rotation = 0.0; var alpha = 1.0
    var skew = 0.0; var scramble = -1; var rgbSplit = 0.0; var blur = 0.0; var split = 0.0
    var backside = false; var reveal = 1.0

    fun reset(): GlyphPose {
        dx = 0.0; dy = 0.0; scaleX = 1.0; scaleY = 1.0; rotation = 0.0; alpha = 1.0
        skew = 0.0; scramble = -1; rgbSplit = 0.0; blur = 0.0; split = 0.0; backside = false; reveal = 1.0
        return this
    }
    fun scaled(s: Double) { scaleX = s; scaleY = s }
    fun copyFrom(o: GlyphPose) {
        dx = o.dx; dy = o.dy; scaleX = o.scaleX; scaleY = o.scaleY; rotation = o.rotation; alpha = o.alpha
        skew = o.skew; scramble = o.scramble; rgbSplit = o.rgbSplit; blur = o.blur; split = o.split; backside = o.backside; reveal = o.reveal
    }
}

internal class SingPose {
    var dx = 0.0; var dy = 0.0; var scale = 1.0; var scaleX = 1.0; var scaleY = 1.0; var rotation = 0.0
    var flash = 0.0; var glow = 0.0; var color = 0.0
    fun reset(): SingPose {
        dx = 0.0; dy = 0.0; scale = 1.0; scaleX = 1.0; scaleY = 1.0; rotation = 0.0; flash = 0.0; glow = 0.0; color = 0.0
        return this
    }
}

internal class FxContext(
    val index: Int,
    val count: Int,
    val rand: DoubleArray,
    val toCenterX: Double,
    val toCenterY: Double,
    val dirX: Double,
    val dirY: Double,
    val motion: Double,
    val slideDistance: Double,
) {
    var time = 0.0
}

internal val ENTER_DURATION = mapOf(
    "pop" to 0.45, "drop" to 0.62, "rise" to 0.6, "spin" to 0.62, "wipe" to 0.42, "type" to 0.12, "scramble" to 0.75,
    "stretch" to 0.55, "elastic" to 0.85, "split" to 0.5, "spiral" to 0.85, "flip" to 0.55, "glitch" to 0.6, "stamp" to 0.5,
    "wave" to 0.75, "zoom" to 0.6, "burst" to 0.75,
)
internal val ENTER_ARRIVAL = mapOf(
    "pop" to 0.0, "drop" to 0.4, "rise" to 0.3, "spin" to 0.2, "wipe" to 0.0, "type" to 0.0, "scramble" to 0.0,
    "stretch" to 0.1, "elastic" to 0.1, "split" to 0.3, "spiral" to 0.45, "flip" to 0.15, "glitch" to 0.0, "stamp" to 0.35,
    "wave" to 0.3, "zoom" to 0.25, "burst" to 0.3,
)
internal const val STAMP_IMPACT = 0.5

private fun eOutCubic(t: Double) = 1 - (1 - t).pow(3)
private fun eInCubic(t: Double) = t * t * t
private fun eInQuad(t: Double) = t * t
private fun eOutQuad(t: Double) = 1 - (1 - t) * (1 - t)
private fun eOutExpo(t: Double) = if (t >= 1) 1.0 else 1 - 2.0.pow(-10 * t)
private fun eOutBack(t: Double, s: Double = 1.70158) = 1 + (s + 1) * (t - 1).pow(3) + s * (t - 1).pow(2)
private fun eInBack(t: Double, s: Double = 1.70158) = (s + 1) * t * t * t - s * t * t
private fun dampedCos(q: Double, f: Double, d: Double) = exp(-d * q) * cos(f * q) * (1 - q)
private fun dampedSin(q: Double, f: Double, d: Double) = exp(-d * q) * sin(f * q) * (1 - q)

/** 整数散列（逐帧抖动用）。 */
internal fun ihash01(a: Int, b: Int = 0): Double {
    var h = ((a xor 0x9e3779b9.toInt()) * 0x85ebca6b.toInt()) xor ((b + 0x632be5ab) * 0xc2b2ae35.toInt())
    h = h xor (h ushr 15)
    h *= 0x2c1b3c6d
    h = h xor (h ushr 12)
    h *= 0x297a2d39
    h = h xor (h ushr 15)
    return (h.toLong() and 0xffffffffL).toDouble() / 4294967296.0
}

private fun applyMotion(p: GlyphPose, m: Double): GlyphPose {
    if (m == 1.0) return p
    p.dx *= m; p.dy *= m; p.rotation *= m; p.skew *= m; p.rgbSplit *= m
    p.scaleX = 1 + (p.scaleX - 1) * m
    p.scaleY = 1 + (p.scaleY - 1) * m
    return p
}

internal fun enterPose(fx: String, p: Double, ctx: FxContext, pose: GlyphPose): GlyphPose {
    pose.reset()
    if (p >= 1) return pose
    val q = clamp01(p)
    val r0 = ctx.rand[0]; val r1 = ctx.rand[1]; val r2 = ctx.rand[2]
    when (fx) {
        "pop" -> {
            val s = eOutBack(q, 2.4)
            pose.scaleY = s * (1 + 0.14 * dampedSin(q, 14.0, 3.0))
            pose.scaleX = s * (1 - 0.1 * dampedSin(q, 14.0, 3.0))
            pose.rotation = (r0 - 0.5) * 0.7 * (1 - eOutCubic(q))
            pose.dy = 0.25 * (1 - eOutCubic(q))
            pose.alpha = clamp01(q * 6)
        }
        "drop" -> {
            if (q < 0.48) {
                val f = q / 0.48
                pose.dy = -2.4 * (1 - f * f); pose.scaleY = 1 + 0.3 * f; pose.scaleX = 1 - 0.12 * f
            } else {
                val f = (q - 0.48) / 0.52
                pose.dy = -0.32 * abs(sin(f * PI * 2)) * exp(-3 * f) * (1 - f)
                pose.scaleY = 1 - 0.3 * dampedCos(f, 16.0, 4.0)
                pose.scaleX = 1 + 0.22 * dampedCos(f, 16.0, 4.0)
            }
            pose.alpha = clamp01(q * 7)
        }
        "rise" -> {
            val e = eOutCubic(clamp01(q / 0.58))
            pose.dy = 1.7 * (1 - e)
            if (q < 0.58) {
                pose.scaleY = 1 + 0.55 * (1 - e); pose.scaleX = 1 - 0.28 * (1 - e)
            } else {
                val g = (q - 0.58) / 0.42
                pose.scaleY = 1 - 0.2 * dampedSin(g, 11.0, 2.5)
                pose.scaleX = 1 + 0.16 * dampedSin(g, 11.0, 2.5)
                pose.dy += 0.08 * dampedSin(g, 11.0, 2.5)
            }
            pose.alpha = clamp01(q * 4)
        }
        "spin" -> {
            val e = eOutBack(q, 1.9)
            pose.rotation = -2.6 * (1 - e) * (if (r0 < 0.5) 1 else -1)
            pose.scaled(0.15 + 0.85 * e)
            pose.dx = -0.7 * (1 - eOutCubic(q)) * ctx.dirX
            pose.dy = -0.7 * (1 - eOutCubic(q)) * ctx.dirY - 0.3 * sin(PI * q) * (1 - q)
            pose.alpha = clamp01(q * 4)
        }
        "wipe" -> {
            val e = eOutCubic(q)
            pose.reveal = eOutCubic(clamp01(q / 0.8))
            pose.dx = -0.35 * (1 - e) * ctx.dirX
            pose.dy = -0.35 * (1 - e) * ctx.dirY
            pose.skew = -0.3 * (1 - e)
            pose.alpha = clamp01(q * 8)
        }
        "type" -> {
            pose.alpha = if (q > 0) 1.0 else 0.0
            pose.scaled(1 + 0.3 * (1 - clamp01(q / 0.6)).pow(2))
        }
        "scramble" -> {
            pose.alpha = clamp01(q * 8)
            if (q < 0.72) {
                val frame = floor(ctx.time * 22).toInt()
                pose.scramble = floor(ihash01(frame, floor(r0 * 1e6).toInt()) * 1e6).toInt()
                pose.dy = (ihash01(frame + 7, floor(r1 * 1e6).toInt()) - 0.5) * 0.12
                pose.alpha *= 0.75 + 0.25 * ihash01(frame + 13, 1)
            } else pose.scaled(1 + 0.16 * (1 - (q - 0.72) / 0.28).pow(2))
        }
        "stretch" -> {
            val k = (1 - q).pow(3)
            pose.scaleX = 1 + 2 * k - 0.16 * dampedSin(q, 13.0, 3.0)
            pose.scaleY = 1 - 0.72 * k + 0.12 * dampedSin(q, 13.0, 3.0)
            pose.dx = -1.4 * k * ctx.dirX
            pose.dy = -1.4 * k * ctx.dirY
            pose.alpha = clamp01(q * 5)
        }
        "elastic" -> {
            val angle = r0 * PI * 2
            val s = exp(-4.2 * q) * cos(q * PI * 4.5) * (1 - q)
            pose.dx = cos(angle) * 1.6 * s
            pose.dy = sin(angle) * 1.6 * s
            pose.rotation = (r1 - 0.5) * 0.8 * s
            pose.scaleX = 1 + 0.18 * abs(s)
            pose.scaleY = 1 - 0.12 * abs(s)
            pose.alpha = clamp01(q * 5)
        }
        "split" -> {
            pose.split = 1 - eOutExpo(clamp01(q / 0.8))
            if (q > 0.8) {
                val g = (q - 0.8) / 0.2
                pose.scaleX = 1 + 0.1 * dampedSin(g, 10.0, 2.0)
                pose.scaleY = 1 - 0.08 * dampedSin(g, 10.0, 2.0)
            }
            pose.alpha = clamp01(q * 5)
        }
        "spiral" -> {
            val e = eOutCubic(q)
            val radius = 3.4 * (1 - e)
            val angle = r0 * PI * 2 + PI * 2.5 * (1 - e)
            pose.dx = cos(angle) * radius
            pose.dy = sin(angle) * radius * 0.8
            pose.rotation = -PI * 2 * (1 - e) * (if (r1 < 0.5) 1 else -1)
            pose.scaled(0.25 + 0.75 * eOutBack(q, 1.5))
            pose.alpha = clamp01(q * 3)
        }
        "flip" -> {
            val phi = PI * 2.5 * (1 - eOutCubic(q))
            pose.scaleX = cos(phi)
            pose.backside = pose.scaleX < 0
            pose.scaleY = 1 + 0.08 * sin(phi)
            pose.dy = -0.3 * sin(PI * q) * (1 - q)
            pose.alpha = clamp01(q * 6)
        }
        "glitch" -> if (q < 0.8) {
            val frame = floor(ctx.time * 24).toInt()
            val seed = floor(r0 * 1e6).toInt()
            val intensity = 1 - q / 0.8
            val h1 = ihash01(frame, seed); val h2 = ihash01(frame, seed + 1); val h3 = ihash01(frame, seed + 2); val h4 = ihash01(frame, seed + 3)
            pose.dx = if (h2 > 0.35) (h1 - 0.5) * 0.9 * intensity else 0.0
            pose.rgbSplit = (0.05 + 0.13 * h3) * intensity
            pose.skew = if (h4 > 0.7) (h1 - 0.5) * 0.9 * intensity else 0.0
            pose.scaleX = if (h2 > 0.82) 1 + 0.4 * intensity else 1.0
            pose.alpha = clamp01(q * 10) * (if (ihash01(frame, seed + 4) > 0.18) 1.0 else 0.25)
        }
        "stamp" -> if (q < STAMP_IMPACT) {
            val f = q / STAMP_IMPACT
            pose.scaled(2.6 - 1.6 * eInQuad(f))
            pose.rotation = (r0 - 0.5) * 0.35 * (1 - f)
            pose.alpha = clamp01(f * 2.2)
        } else {
            val f = (q - STAMP_IMPACT) / (1 - STAMP_IMPACT)
            pose.scaleX = 1 + 0.22 * dampedCos(f, 17.0, 4.0)
            pose.scaleY = 1 - 0.22 * dampedCos(f, 17.0, 4.0)
        }
        "wave" -> {
            val k = (1 - q).pow(1.5)
            pose.dy = 1.1 * k * cos(q * PI * 3)
            pose.rotation = 0.4 * k * sin(q * PI * 3)
            pose.scaleY = 1 + 0.18 * k * sin(q * PI * 3 + 0.6)
            pose.alpha = clamp01(q * 4)
        }
        "zoom" -> {
            val k = 1.8 * (1 - eOutExpo(q))
            pose.scaled(1 + k * 1.5)
            pose.dx = -ctx.toCenterX * k
            pose.dy = -ctx.toCenterY * k
            pose.blur = (1 - q).pow(1.4)
            pose.alpha = clamp01(q * 3.5)
        }
        "burst" -> {
            val e = eOutBack(q, 1.8)
            pose.dx = ctx.toCenterX * (1 - e)
            pose.dy = ctx.toCenterY * (1 - e)
            pose.scaled(0.2 + 0.8 * eOutBack(clamp01(q * 1.3), 1.6))
            pose.rotation = (r2 - 0.5) * 4 * (1 - eOutCubic(q))
            pose.alpha = clamp01(q * 6)
        }
    }
    return applyMotion(pose, ctx.motion)
}

internal fun exitPose(fx: String, p: Double, ctx: FxContext, pose: GlyphPose): GlyphPose {
    pose.reset()
    if (p <= 0) return pose
    val q = clamp01(p)
    val r0 = ctx.rand[0]; val r1 = ctx.rand[1]; val r2 = ctx.rand[2]
    when (fx) {
        "ascend" -> {
            val e = eInCubic(q)
            val dip = if (q < 0.22) sin(q / 0.22 * PI) * 0.12 else 0.0
            pose.dy = dip - 2.8 * e
            pose.dx = (r0 - 0.5) * 0.7 * e
            pose.rotation = (r1 - 0.5) * 0.5 * e
            pose.scaleY = 1 + 0.45 * e
            pose.scaleX = 1 - 0.22 * e
            pose.alpha = 1 - eInQuad(q)
        }
        "scatter" -> {
            var ox = -ctx.toCenterX + (r0 - 0.5) * 2
            var oy = -ctx.toCenterY + (r1 - 0.5) * 2
            val len = hypot(ox, oy).takeIf { it > 0 } ?: 1.0
            ox /= len; oy /= len
            val e = eOutCubic(q)
            val dist = 2.4 + r2 * 1.8
            pose.dx = ox * dist * e
            pose.dy = oy * dist * e
            pose.rotation = (r1 - 0.5) * 3.2 * e
            pose.scaled(1 - 0.65 * e)
            pose.alpha = 1 - q.pow(1.6)
        }
        "shrink" -> {
            val s = if (q < 0.2) 1 + 0.16 * sin(q / 0.2 * PI / 2) else 1.16 * (1 - eInBack((q - 0.2) / 0.8, 1.4))
            pose.scaled(max(0.0, s))
            pose.rotation = (r0 - 0.5) * 0.9 * q
            pose.alpha = if (q > 0.8) (1 - q) / 0.2 else 1.0
        }
        "slide" -> {
            val e = eInBack(q, 1.6)
            pose.dx = ctx.dirX * ctx.slideDistance * e
            pose.dy = ctx.dirY * ctx.slideDistance * e
            pose.scaleX = 1 + 0.45 * eInQuad(q) * abs(ctx.dirX)
            pose.scaleY = 1 + 0.45 * eInQuad(q) * abs(ctx.dirY)
            pose.skew = -0.45 * eInQuad(q) * sign(if (ctx.dirX == 0.0) 1.0 else ctx.dirX)
            pose.alpha = 1 - clamp01((q - 0.45) / 0.55).pow(1.5)
        }
        "dissolve" -> {
            val frame = floor(ctx.time * 20).toInt()
            val flicker = ihash01(frame, floor(r0 * 1e6).toInt())
            pose.alpha = (1 - q).pow(1.3) * (1 - 0.45 * q * flicker)
            pose.scaled(1 + 0.14 * eOutQuad(q))
            pose.dy = -0.35 * eOutQuad(q)
            pose.blur = q
        }
        "fall" -> {
            val e = eInQuad(q)
            pose.dy = 3 * e
            pose.dx = 0.28 * sin(q * PI * 2 + r0 * 6) * q
            pose.rotation = (r1 - 0.5) * 1.2 * e
            pose.scaleY = 1 + 0.4 * e
            pose.scaleX = 1 - 0.25 * e
            pose.alpha = 1 - q.pow(1.6)
        }
        "blink" -> {
            val on = q < 0.14 || (q >= 0.24 && q < 0.4) || (q >= 0.5 && q < 0.6) || (q >= 0.7 && q < 0.76) || (q >= 0.82 && q < 0.85)
            pose.alpha = if (on && q < 1) 1.0 else 0.0
            pose.scaled(1 + if (on) 0.05 * q else 0.0)
        }
    }
    if (q >= 1) pose.alpha = 0.0
    return applyMotion(pose, ctx.motion)
}

internal fun singPose(fx: String, u: Double, duration: Double, rand: Double, motion: Double, pose: SingPose): SingPose {
    pose.reset()
    if (u < 0 || fx == "none") return pose
    val hold = max(duration, 0.12)
    val envelope = clamp01(u / 0.08) * (1 - clamp01((u - hold) / 0.35))
    when (fx) {
        "bounce" -> {
            val T = 0.3
            if (u < T) pose.dy = -0.26 * sin(u / T * PI)
            else if (u < T + 0.16) pose.dy = -0.06 * sin((u - T) / 0.16 * PI)
            val land = u - T
            if (land >= 0 && land < 0.3) {
                val f = land / 0.3
                pose.scaleY = 1 - 0.14 * dampedCos(f, 14.0, 3.0)
                pose.scaleX = 1 + 0.1 * dampedCos(f, 14.0, 3.0)
            } else if (u < T) pose.scaleY = 1 + 0.08 * sin(u / T * PI)
        }
        "flash" -> {
            pose.flash = exp(-u / 0.16)
            pose.scale = 1 + 0.2 * exp(-u / 0.1) * clamp01(u / 0.03)
        }
        "swell" -> pose.scale = 1 + 0.24 * eOutBack(clamp01(u / 0.18), 2.0) * (1 - clamp01((u - hold) / 0.35))
        "shake" -> {
            val decay = exp(-max(0.0, u - hold) / 0.08)
            val k = clamp01(u / 0.04) * decay * (if (u < hold + 0.4) 1 else 0)
            pose.dx = 0.06 * sin(u * 61 + rand * 9) * k
            pose.dy = 0.04 * sin(u * 47 + rand * 5) * k
            pose.rotation = 0.08 * sin(u * 53 + rand * 7) * k
        }
        "jump" -> {
            val T = 0.42
            if (u < T) {
                val f = u / T
                pose.dy = -0.5 * sin(f * PI)
                pose.rotation = (if (rand < 0.5) 1 else -1) * 0.22 * sin(f * PI * 2) * (1 - f)
                pose.scaleY = 1 + 0.2 * sin(f * PI) * (1 - f)
                pose.scaleX = 1 - 0.12 * sin(f * PI) * (1 - f)
            } else if (u < T + 0.35) {
                val f = (u - T) / 0.35
                pose.scaleY = 1 - 0.2 * dampedCos(f, 13.0, 3.0)
                pose.scaleX = 1 + 0.16 * dampedCos(f, 13.0, 3.0)
            }
        }
        "glow" -> {
            pose.glow = envelope
            pose.flash = 0.35 * envelope
            pose.scale = 1 + 0.07 * envelope
        }
        "underline" -> pose.dy = -0.05 * envelope
        "color" -> {
            pose.color = clamp01(u / 0.1)
            pose.scale = 1 + 0.14 * exp(-u / 0.12) * clamp01(u / 0.03)
        }
    }
    if (motion != 1.0) {
        pose.dx *= motion; pose.dy *= motion; pose.rotation *= motion
        pose.scale = 1 + (pose.scale - 1) * motion
        pose.scaleX = 1 + (pose.scaleX - 1) * motion
        pose.scaleY = 1 + (pose.scaleY - 1) * motion
    }
    return pose
}

internal fun combinePoses(a: GlyphPose, b: GlyphPose, out: GlyphPose): GlyphPose {
    out.dx = a.dx + b.dx; out.dy = a.dy + b.dy
    out.scaleX = a.scaleX * b.scaleX; out.scaleY = a.scaleY * b.scaleY
    out.rotation = a.rotation + b.rotation; out.alpha = a.alpha * b.alpha; out.skew = a.skew + b.skew
    out.scramble = if (a.scramble >= 0) a.scramble else b.scramble
    out.rgbSplit = a.rgbSplit + b.rgbSplit; out.blur = max(a.blur, b.blur); out.split = max(a.split, b.split)
    out.backside = a.backside || b.backside; out.reveal = min(a.reveal, b.reveal)
    return out
}

internal fun enterOrder(fx: String, count: Int, rng: Rng): DoubleArray {
    if (fx == "scramble" || fx == "glitch") {
        val order = IntArray(count) { it }
        for (i in count - 1 downTo 1) {
            val j = floor(rng() * (i + 1)).toInt()
            val t = order[i]; order[i] = order[j]; order[j] = t
        }
        val rank = DoubleArray(count)
        order.forEachIndexed { k, g -> rank[g] = k.toDouble() }
        return rank
    }
    if (fx == "zoom" || fx == "burst") {
        val mid = (count - 1) / 2.0
        return DoubleArray(count) { round(abs(it - mid) * 2) / 2 }
    }
    return DoubleArray(count) { it.toDouble() }
}

internal class EnterSchedule(val start: DoubleArray, val duration: Double, val landed: DoubleArray)

private fun staggerFactor(fx: String) = when (fx) { "burst" -> 0.35; "zoom" -> 0.6; "stamp" -> 1.35; else -> 1.0 }

internal fun scheduleEnter(fx: String, ranks: DoubleArray, enterAt: Double, stagger: Double, deadline: Double): EnterSchedule {
    val maxRank = max(0.0, ranks.maxOrNull() ?: 0.0)
    var step = max(0.0, stagger) * staggerFactor(fx)
    var duration = ENTER_DURATION[fx] ?: 0.5
    val available = deadline - enterAt
    if (step * maxRank + duration > available) {
        step = if (maxRank > 0) max(0.0, min(step, (available - duration) / maxRank)) else 0.0
        if (step * maxRank + duration > available) {
            val ratio = max(0.0, available) / (step * maxRank + duration)
            step *= ratio
            duration = max(0.1, duration * ratio)
            if (step * maxRank + duration > available) step = if (maxRank > 0) max(0.0, (available - duration) / maxRank) else 0.0
        }
    }
    val start = DoubleArray(ranks.size) { if (ranks[it] < 0) Double.NaN else enterAt + ranks[it] * step }
    return EnterSchedule(start, duration, DoubleArray(ranks.size) { start[it] + duration })
}

internal class ExitSchedule(val start: DoubleArray, val end: DoubleArray)

internal fun scheduleExit(ranks: DoubleArray, exitAt: Double, exitDuration: Double): ExitSchedule {
    val maxRank = max(0.0, ranks.maxOrNull() ?: 0.0)
    val total = max(0.001, exitDuration)
    val step = if (maxRank > 0) min(0.05, total * 0.4 / maxRank) else 0.0
    val each = total - step * maxRank
    val start = DoubleArray(ranks.size) { if (ranks[it] < 0) Double.NaN else exitAt + ranks[it] * step }
    return ExitSchedule(start, DoubleArray(ranks.size) { start[it] + each })
}

internal fun stampShake(time: Double, impacts: DoubleArray, amplitude: Double, out: Pt): Pt {
    var x = 0.0
    var y = 0.0
    for (i in impacts.indices) {
        val tau = time - impacts[i]
        if (tau < 0 || tau > 0.45) continue
        val k = amplitude * exp(-tau / 0.085)
        x += k * sin(tau * 96 + i * 1.7)
        y += k * 0.8 * sin(tau * 77 + i * 2.3 + 1)
    }
    out.x = x
    out.y = y
    return out
}
