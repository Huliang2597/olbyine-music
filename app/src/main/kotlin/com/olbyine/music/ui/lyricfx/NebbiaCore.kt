// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺的基础件：常量（nebbiaConstants.ts）、调色（nebbiaPalette.ts）、场景时钟（nebbiaSceneClock.ts）、每帧 uniform（nebbiaFrameUniforms.ts）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal object NebbiaFixed {
    const val EDGE = .6f
    const val BEADS = .35f
    const val DRIP = .25f
    const val REFRACT = 1f
    const val GLINT = 1f
    const val FIELD_DROPS = .5f
    const val WIND = 0f
    const val END_BEAD = 1f
    const val END_BEAD_MIN = 48f
    const val BEAD_HOLD = 4f
    const val BREATH_SPREAD = 1.2f
    const val BREATH_HOLD = 1f
    const val BREATH_FADE = 8f
    const val BREATH_THICK = .7f
    const val BUMP_RATE = 1f
    const val BUMP_FALL = .5f
}

internal const val NEBBIA_MASK_SCALE = .5f
internal const val NEBBIA_FOG_DIV = 4

internal fun nClamp(v: Float, lo: Float = 0f, hi: Float = 1f) = max(lo, min(hi, v))
internal fun nSmooth(t: Float) = t * t * (3 - 2 * t)

// ---------------------------------------------------------------------------------------------
// 调色：窗外天色两档 + 三种灯色，都从主题色推出来

internal class NebbiaPalette(val sky0: FloatArray, val sky1: FloatArray, val la: FloatArray, val lb: FloatArray, val lc: FloatArray)

private fun rgbOf(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)

private fun toHsl(c: FloatArray): FloatArray {
    val r = c[0]; val g = c[1]; val b = c[2]
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val l = (mx + mn) / 2; val d = mx - mn
    if (d == 0f) return floatArrayOf(0f, 0f, l)
    val s = d / (1 - abs(2 * l - 1))
    val h = when (mx) { r -> ((g - b) / d + 6) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 }
    return floatArrayOf(h / 6, s, l)
}

private fun fromHsl(hsl: FloatArray): FloatArray {
    val h = hsl[0]; val s = hsl[1]; val l = hsl[2]
    val a = s * min(l, 1 - l)
    fun k(n: Float) = (n + h * 12) % 12
    fun f(n: Float) = l - a * max(-1f, min(min(k(n) - 3, 9 - k(n)), 1f))
    return floatArrayOf(f(0f), f(8f), f(4f))
}

private fun asLight(c: FloatArray): FloatArray { val hsl = toHsl(c); return fromHsl(floatArrayOf(hsl[0], max(.55f, hsl[1]), min(.78f, max(.6f, hsl[2])))) }
private fun asSky(c: FloatArray, lightness: Float): FloatArray { val hsl = toHsl(c); return fromHsl(floatArrayOf(hsl[0], min(.55f, hsl[1]), lightness)) }

internal fun nebbiaPalette(theme: FxTheme): NebbiaPalette {
    val accent = rgbOf(theme.accent)
    val bg = rgbOf(theme.background)
    val vivid = (listOf(theme.secondary, theme.primary) + theme.wordColors.values).map(::rgbOf).filter {
        val hsl = toHsl(it); hsl[1] > .3f && hsl[2] > .25f && hsl[2] < .9f
    }
    val ah = toHsl(accent)
    val lb = vivid.getOrNull(0) ?: fromHsl(floatArrayOf((ah[0] + .55f) % 1, ah[1], ah[2]))
    val lc = vivid.getOrNull(1) ?: fromHsl(floatArrayOf((ah[0] + .9f) % 1, ah[1], ah[2]))
    return NebbiaPalette(
        sky0 = asSky(bg, .05f),
        sky1 = asSky(FloatArray(3) { bg[it] * .7f + accent[it] * .3f }, .14f),
        la = asLight(accent), lb = asLight(lb), lc = asLight(lc),
    )
}

// ---------------------------------------------------------------------------------------------
// 场景时钟：暂停时不走；换歌时若已走了很久就归零（浮点精度）

internal class NebbiaSceneClock {
    var time = 0.0; private set
    private var last = 0.0
    fun tick(now: Double, paused: Boolean): Double {
        val dt = if (paused) 0.0 else (now - last).coerceIn(0.0, .1)
        time = (time + dt) % 3600.0
        last = now
        return dt
    }
    fun songChanged() { if (time > 1000) time = 0.0 }
}

// ---------------------------------------------------------------------------------------------
// 每帧 uniform

internal class NebbiaUniforms {
    var time = 0f; var mist = 0f; var edge = 0f; var refract = 0f; var bus = 0f; var glint = 0f; var neon = 0f
    val glassShift = FloatArray(2); val sceneShift = FloatArray(2)
    val spotSrc = FloatArray(2); val spotSrc2 = FloatArray(2); val spotTgt = FloatArray(2)
    var spotR = 0f; var spotI = 0f
    var scenery = 0
    var dewGlint = 0f
    var aqua: NebbiaAquaUniforms? = null
}

internal const val NEBBIA_SCN_BUILDINGS = 1
private val SCENERY_BITS = mapOf("buildings" to 1, "lights" to 2, "cars" to 4, "road" to 8)
private val RAIN_BITS = mapOf("slant" to (16 or 32), "straight" to 16, "off" to 0)

internal fun nebbiaFrameUniforms(
    out: NebbiaUniforms, t: NebbiaTuning, sx: Float, sy: Float, spotX: Float, spotY: Float, spotRad: Float, spotInt: Float,
    w: Float, h: Float, time: Float, aqua: NebbiaAquaUniforms? = null,
) {
    val asp = w / h
    // 水族箱的聚光灯从水面上方打下来（光源放到画面上沿外）。
    val srcY = if (aqua != null) -.04f else .595f
    out.time = time
    out.mist = t.mist; out.edge = NebbiaFixed.EDGE; out.refract = NebbiaFixed.REFRACT; out.bus = t.busSpeed; out.glint = NebbiaFixed.GLINT; out.neon = t.neon
    out.glassShift[0] = -sx * .35f / w; out.glassShift[1] = -sy * .35f / h
    out.sceneShift[0] = -sx / w; out.sceneShift[1] = -sy / h
    out.spotSrc[0] = t.spotX * asp; out.spotSrc[1] = srcY
    out.spotSrc2[0] = (1 - t.spotX) * asp; out.spotSrc2[1] = srcY
    out.spotTgt[0] = spotX / w * asp; out.spotTgt[1] = spotY / h
    out.spotR = max(.02f, spotRad / h * .75f) * (aqua?.spotScale ?: 1f)
    out.spotI = if ("spot" in t.scenery) spotInt * t.spot else 0f
    // 融雪玻璃（窗外是街景时）窗外不下雨。
    val rainBits = if (t.glass == "snow" && aqua == null) 0 else RAIN_BITS[t.rain] ?: 0
    out.scenery = t.scenery.fold(rainBits) { bits, part -> bits or (SCENERY_BITS[part] ?: 0) }
    out.dewGlint = t.dewGlint
    out.aqua = aqua
}

// ---------------------------------------------------------------------------------------------
// 设置（types.ts 的 NebbiaTuning）

internal class NebbiaTuning(
    val appear: List<String>,
    val fade: List<String>,
    val layouts: List<String>,
    val scenery: Set<String>,
    val rain: String,
    val credits: Boolean,
    val jitter: Float,
    val warp: Float,
    val mist: Float,
    val hold: Float,
    val refog: Float,
    val strokeWidth: Float,
    val writeSpeed: Float,
    val busSpeed: Float,
    val neon: Float,
    val spot: Float,
    val spotX: Float,
    val rainHit: Float,
    val rainBig: Float,
    val bump: Float,
    /** 窗外：night 雨夜街景 / aquarium 梦海流萤（水族箱）/ backdrop 共用背景（雾变成半透明，透出背景）。 */
    val behind: String = "night",
    /** 玻璃上的水：rain 雨窗 / dew 凝露 / snow 融雪。 */
    val glass: String = "rain",
    val jellies: Float = 16f,
    val jellySize: Float = 1f,
    val bubbles: Float = .6f,
    val dew: Float = 1f,
    val dewSize: Float = 1f,
    val dewGlint: Float = 1f,
    val snow: Float = 1f,
    val snowSize: Float = 1f,
    val snowMelt: Float = 1f,
)

internal const val NEBBIA_MAX_JELLIES = 24
internal const val NEBBIA_MAX_BURSTS = 12

internal val NEBBIA_LAYOUTS = listOf("ribbon", "lines2", "lines3", "cross", "pillar", "header", "badge", "columns", "orbit")

// ---------------------------------------------------------------------------------------------
// 擦痕线段（nebbiaSegments.ts）：遮罩不再用 2D 画布，记成一段段带宽度、浓度的线段交给 GPU 画

internal const val NEBBIA_SEGMENT_FLOATS = 6

internal fun nebbiaSegDist(x: Float, y: Float, segs: FloatArray, p: Int): Float {
    val ax = segs[p]; val ay = segs[p + 1]; val dx = segs[p + 2] - ax; val dy = segs[p + 3] - ay; val l2 = dx * dx + dy * dy
    val u = if (l2 > 0) nClamp(((x - ax) * dx + (y - ay) * dy) / l2) else 0f
    return kotlin.math.hypot(x - ax - dx * u, y - ay - dy * u)
}

internal class NebbiaSegments {
    var data = FloatArray(NEBBIA_SEGMENT_FLOATS * 4096); private set
    var count = 0; private set
    private var a = 1f; private var b = 0f; private var c = 0f; private var d = 1f; private var e = 0f; private var f = 0f
    private var k = 1f
    private var path = FloatArray(256)
    private var pathLen = 0

    fun clear() { count = 0; pathLen = 0 }

    fun setTransform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        this.a = a; this.b = b; this.c = c; this.d = d; this.e = e; this.f = f
        k = kotlin.math.hypot(a, b)
    }

    private fun pushPath(x: Float, y: Float) {
        if (pathLen + 2 > path.size) path = path.copyOf(path.size * 2)
        path[pathLen++] = x; path[pathLen++] = y
    }

    fun moveTo(x: Float, y: Float) {
        if (pathLen > 0) { pushPath(Float.NaN, Float.NaN) }
        lineTo(x, y)
    }

    fun lineTo(x: Float, y: Float) = pushPath(a * x + c * y + e, b * x + d * y + f)

    fun stroke(width: Float, v: Float) {
        val p = path; val w = width * k
        var i = 2
        while (i < pathLen) {
            if (!p[i].isNaN() && !p[i - 2].isNaN()) push(p[i - 2], p[i - 1], p[i], p[i + 1], w, v)
            i += 2
        }
        pathLen = 0
    }

    private fun push(x0: Float, y0: Float, x1: Float, y1: Float, w: Float, v: Float) {
        if ((count + 1) * NEBBIA_SEGMENT_FLOATS > data.size) data = data.copyOf(data.size * 2)
        val o = count * NEBBIA_SEGMENT_FLOATS
        data[o] = x0; data[o + 1] = y0; data[o + 2] = x1; data[o + 3] = y1; data[o + 4] = w; data[o + 5] = v
        count++
    }
}
