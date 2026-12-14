// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺窗外的第二套场景「梦海流萤」（水族箱）的 CPU 部分：nebbiaAquarium.ts、nebbiaJellies.ts、nebbiaWeedSway.ts、
// nebbiaBeatCursor.ts。水、礁石水草、焦散、水母和气泡本身都在着色器里（NEBBIA_AQUA_*，NebbiaGlsl.kt）。
// 「舞潮踏拍」上游跟 beat_this 离线识别的节拍（带小节首拍）；这里没有离线节拍，用播放器的实时节拍起拍代替，
// 节拍特别重时当作小节首拍。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** 每帧交给着色器的水族箱参数。 */
internal class NebbiaAquaUniforms {
    val jelly = FloatArray(NEBBIA_MAX_JELLIES * 4)
    val jellyColor = FloatArray(NEBBIA_MAX_JELLIES * 4)
    var count = 0
    var bubbles = 0f
    val sway = FloatArray(4)
    var weedIdle = 1f
    val bursts = FloatArray(NEBBIA_MAX_BURSTS * 4)
    var burstCount = 0
    var beatRows = 0f
    var spotScale = 1f
}

internal class NebbiaBeatHit(val index: Int, val gain: Float, val down: Boolean)

/** 舞潮踏拍四项的强度（0 = 不跟拍）。 */
internal class NebbiaAquaBeats(val jelly: Float, val weed: Float, val bubble: Float, val spot: Float) {
    val on get() = jelly > 0 || weed > 0 || bubble > 0 || spot > 0
}

/** 实时节拍起拍（nebbiaBeatCursor 的替身）：节拍包络越过 0.55、离上一拍至少 0.25 秒算一拍；倒带 / 跳转后不补拍。 */
internal class NebbiaLiveBeats {
    private var lastRaw = 0f
    private var lastT = Double.NEGATIVE_INFINITY
    private var lastHit = Double.NEGATIVE_INFINITY
    private var index = 0
    private val hits = ArrayList<NebbiaBeatHit>(2)

    fun step(t: Double, beat: Float, paused: Boolean): List<NebbiaBeatHit> {
        hits.clear()
        val jumped = t < lastT || t - lastT > .5
        lastT = t
        if (jumped) lastHit = Double.NEGATIVE_INFINITY
        val raw = if (paused) 0f else beat
        if (!paused && !jumped && raw > .55f && lastRaw <= .55f && t - lastHit >= .25) {
            lastHit = t
            hits += NebbiaBeatHit(index++, max(.35f, min(1f, raw)), raw > .85f)
        }
        lastRaw = raw
        return hits
    }
}

private fun jellyRand(n: Float): Float { val x = sin(n * 127.1f + 311.7f) * 43758.5453f; return x - floor(x) }
private fun aquaRand(n: Float): Float { val x = sin(n * 91.7f + 47.3f) * 43758.5453f; return x - floor(x) }

private class Jelly(
    val xf: Float, var y: Float, val depth: Float, val rate: Float, var phase: Float, val rise: Float, val hue: Float,
    var kick: Float, var kickFrom: Float, var kickAge: Float, val seed: Int,
)

private val VIVID = arrayOf(floatArrayOf(1f, .35f, .72f), floatArrayOf(.35f, .8f, 1f), floatArrayOf(.72f, .5f, 1f), floatArrayOf(1f, .72f, .35f))
private const val JELLY_TOP = -.35f
private const val JELLY_BOTTOM = 1.35f
private const val OWN_WITH_BEATS = .4f
private const val WEAK_BEAT = .6f
private const val OWN_EASE = 1.5f

private fun kickLevel(j: Jelly) =
    if (j.kickAge < .07f) j.kickFrom + (j.kick - j.kickFrom) * j.kickAge / .07f else j.kick * exp(-(j.kickAge - .07f) / .3f)

private fun spawnJelly(i: Int, seed: Int, y: Float) = Jelly(
    xf = jellyRand(seed * 3.1f + i), y = y, depth = jellyRand(seed * 5.7f + i * 1.3f), rate = 1.6f + .9f * jellyRand(seed * 2.3f + i),
    phase = jellyRand(seed + i * 7.3f) * PI.toFloat() * 2, rise = .012f + .012f * jellyRand(seed * 9.1f + i),
    hue = jellyRand(seed * 4.4f + i * 11f), kick = 0f, kickFrom = 0f, kickAge = 10f, seed = seed,
)

/** 水母：一边一下一下收伞往上游，一边慢慢往上漂；游出顶上就从底下换一只。 */
private class NebbiaJellies {
    private val list = Array(NEBBIA_MAX_JELLIES) { i -> spawnJelly(i, i + 1, JELLY_TOP + jellyRand(i * 13.7f) * (JELLY_BOTTOM - JELLY_TOP)) }
    private var palette = arrayOf(floatArrayOf(1f, .81f, .54f), floatArrayOf(.54f, .8f, 1f), floatArrayOf(.8f, .54f, 1f))
    private var own = 1f

    fun setPalette(la: FloatArray, lb: FloatArray, lc: FloatArray) { palette = arrayOf(la, lb, lc) }

    fun step(out: NebbiaAquaUniforms, dt: Float, time: Float, aspect: Float, tuning: NebbiaTuning, fired: List<NebbiaBeatHit>, strength: Float) {
        val count = tuning.jellies.roundToInt().coerceIn(0, NEBBIA_MAX_JELLIES)
        val target = if (strength > 0) OWN_WITH_BEATS else 1f
        own += sign(target - own) * min(abs(target - own), dt * (1 - OWN_WITH_BEATS) / OWN_EASE)
        val jelly = out.jelly; val jellyColor = out.jellyColor
        for (i in 0 until count) {
            var j = list[i]
            j.phase += dt * j.rate
            val swim = max(sin(j.phase), 0f)
            for (beat in fired) {
                if (strength <= 0) break
                j.kickFrom = kickLevel(j)
                j.kick = max(j.kickFrom, beat.gain * strength * (if (beat.down) 1f else WEAK_BEAT))
                j.kickAge = 0f
            }
            j.kickAge += dt
            val kick = kickLevel(j)
            j.y -= dt * (j.rise * (1 + .9f * swim * own) + .06f * kick)
            if (j.y < JELLY_TOP) { j = spawnJelly(i, j.seed + NEBBIA_MAX_JELLIES, JELLY_BOTTOM); list[i] = j }
            val x = (j.xf + .02f * sin(time * .15f + j.hue * 10)) * (aspect + .2f) - .1f
            val o = i * 4
            jelly[o] = x; jelly[o + 1] = j.y; jelly[o + 2] = (.03f + .055f * j.depth) * tuning.jellySize
            jelly[o + 3] = min(1.3f, max(swim.pow(3) * own, kick))
            val vivid = VIVID[floor(j.hue * 4).toInt() % 4]; val theme = palette[floor((j.hue * 3.7f % 1) * 3).toInt().coerceIn(0, 2)]
            val shade = .45f + .55f * j.depth
            for (c in 0 until 3) jellyColor[o + c] = (vivid[c] * .65f + theme[c] * .35f) * shade
            jellyColor[o + 3] = j.phase
        }
        out.count = count
    }
}

/** 水草摆动：一个阻尼弹簧（2 Hz），每拍往另一边踢一下；着色器取四个时间延迟的位置，越往上的叶子跟得越晚。 */
private class NebbiaWeedSway {
    private val omega = (2 * PI * 2).toFloat()
    private val damp = 2 * .3f * omega
    private val kickV = omega * 1.25f
    private val step = 1 / 120f
    private val spacing = 6
    private val history = FloatArray(spacing * 3 + 1)
    private var x = 0f; private var v = 0f; private var side = 1f; private var carry = 0f; private var head = 0

    fun kick(amount: Float) { side = -side; v = side * amount * kickV }

    fun step(dt: Float, out: FloatArray) {
        carry += min(dt, .1f)
        while (carry >= step) {
            carry -= step
            v += (-omega * omega * x - damp * v) * step
            x += v * step
            head = (head + 1) % history.size
            history[head] = x
        }
        for (k in 0 until 4) out[k] = history[(head - k * spacing + history.size * 2) % history.size]
    }
}

private const val BURST_LIFE = 6f
private const val SPOT_GROW = .45f
private const val SPOT_ATTACK = .06f
private const val SPOT_DECAY = .25f

internal class NebbiaAquarium {
    private val jellies = NebbiaJellies()
    val out = NebbiaAquaUniforms()
    private var spotKick = 0f
    private var spotFrom = 0f
    private var spotAge = 10f
    private val weed = NebbiaWeedSway()
    private var nextBurst = 0

    fun setPalette(la: FloatArray, lb: FloatArray, lc: FloatArray) = jellies.setPalette(la, lb, lc)

    fun step(dt: Float, time: Float, aspect: Float, tuning: NebbiaTuning, hits: List<NebbiaBeatHit>, beats: NebbiaAquaBeats?): NebbiaAquaUniforms {
        jellies.step(out, dt, time, aspect, tuning, hits, beats?.jelly ?: 0f)
        out.bubbles = tuning.bubbles
        val bursts = out.bursts
        for (hit in hits) {
            val weedS = beats?.weed ?: 0f; val bubble = beats?.bubble ?: 0f
            if (weedS > 0) weed.kick(hit.gain * weedS * (if (hit.down) 1f else .7f))
            val spot = beats?.spot ?: 0f
            if (spot > 0) {
                spotFrom = spotLevel()
                spotKick = max(spotFrom, min(1.5f, hit.gain * spot * (if (hit.down) 1f else .7f)))
                spotAge = 0f
            }
            if (bubble > 0) {
                val o = nextBurst * 4
                bursts[o] = .17f + aquaRand(hit.index.toFloat()) * max(0f, aspect - .34f)
                bursts[o + 1] = time
                bursts[o + 2] = min(1f, hit.gain * bubble * (if (hit.down) 1f else .75f))
                bursts[o + 3] = aquaRand(hit.index * 3.3f + 1) * 100
                nextBurst = (nextBurst + 1) % NEBBIA_MAX_BURSTS
            }
        }
        out.beatRows = if (beats != null && beats.bubble > 0) 1f else 0f
        spotAge += dt
        out.spotScale = 1 + SPOT_GROW * spotLevel()
        weed.step(dt, out.sway)
        val idle = if (beats != null && beats.weed > 0) 0f else 1f
        out.weedIdle += (idle - out.weedIdle) * (1 - exp(-dt / .6f))
        var n = 0
        for (i in 0 until NEBBIA_MAX_BURSTS) {
            val age = time - bursts[i * 4 + 1]
            if (bursts[i * 4 + 2] > 0 && age >= 0 && age < BURST_LIFE) n = i + 1 else bursts[i * 4 + 2] = 0f
        }
        out.burstCount = n
        return out
    }

    private fun spotLevel(): Float {
        val a = spotAge
        return if (a < SPOT_ATTACK) spotFrom + (spotKick - spotFrom) * a / SPOT_ATTACK else spotKick * exp(-(a - SPOT_ATTACK) / SPOT_DECAY)
    }
}
