// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火（Hanabi）MV 歌词：数学工具、确定性随机数、配色与公共数据类型。
// 移植自 folia-android src/components/visualizer/hanabi（mgMath / hanabiRandom / color / hanabiSky / types）。
package com.olbyine.music.ui.hanabi

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin

internal const val TAU = PI * 2

internal fun clamp01(v: Double) = if (v <= 0.0) 0.0 else if (v >= 1.0) 1.0 else v
internal fun clamp(v: Double, lo: Double, hi: Double) = if (v < lo) lo else if (v > hi) hi else v
internal fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
internal fun fract(v: Double) = v - floor(v)
internal fun wrap(v: Double, span: Double) = v - span * floor(v / span)
internal fun easeOutQuad(t: Double) = 1 - (1 - clamp01(t)).pow(2)
internal fun easeOutCubic(t: Double) = 1 - (1 - clamp01(t)).pow(3)
internal fun easeInCubic(t: Double) = clamp01(t).pow(3)
internal fun easeInQuad(t: Double) = clamp01(t).pow(2)
internal fun easeOutQuart(t: Double) = 1 - (1 - clamp01(t)).pow(4)
internal fun easeInOutCubic(t: Double): Double {
    val x = clamp01(t)
    return if (x < 0.5) 4 * x * x * x else 1 - (-2 * x + 2).pow(3) / 2
}
internal fun easeOutExpo(t: Double): Double {
    val x = clamp01(t)
    return if (x >= 1) 1.0 else 1 - 2.0.pow(-10 * x)
}
internal fun easeOutBack(t: Double, overshoot: Double = 1.70158): Double {
    val x = clamp01(t) - 1
    return 1 + x * x * ((overshoot + 1) * x + overshoot)
}
internal fun easeInBack(t: Double, overshoot: Double = 1.70158): Double {
    val x = clamp01(t)
    return x * x * ((overshoot + 1) * x - overshoot)
}
internal fun spring(seconds: Double, freq: Double = 2.6, decay: Double = 7.0) =
    if (seconds <= 0) 0.0 else 1 - kotlin.math.exp(-decay * seconds) * kotlin.math.cos(TAU * freq * seconds)
internal fun smooth01(t: Double): Double {
    val x = clamp01(t)
    return x * x * (3 - 2 * x)
}
internal fun hash01(n: Double, salt: Double = 0.0) = fract(sin(n * 127.1 + salt * 311.7) * 43758.5453123)

/** FNV-1a 32 位字符串散列（按 UTF-16 码元，与 JS charCodeAt 一致）。 */
internal fun hashString(key: String): Int {
    var hash = 0x811c9dc5.toInt()
    for (ch in key) {
        hash = hash xor ch.code
        hash *= 16777619
    }
    return hash
}

/** mulberry32 随机流：与 folia 的 createVisualizerRng 同一条序列。 */
internal class Rng(seed: Int) {
    constructor(key: String) : this(hashString(key))
    private var state = seed
    fun next(): Double {
        state += 0x6d2b79f5
        var t = (state xor (state ushr 15)) * (1 or state)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL).toDouble() / 4294967296.0
    }
    operator fun invoke() = next()
}

internal fun <T> List<T>.pickBy(rng: Rng): T = this[min(size - 1, floor(rng() * size).toInt())]

/** 0xRRGGBB 逐通道线性混合。 */
internal fun mixColor(a: Int, b: Int, t: Double): Int {
    val k = clamp01(t)
    if (k <= 0) return a
    if (k >= 1) return b
    fun ch(s: Int) = (a shr s and 255) + (((b shr s and 255) - (a shr s and 255)) * k)
    return (round(ch(16)).toInt() shl 16) or (round(ch(8)).toInt() shl 8) or round(ch(0)).toInt()
}

internal const val WHITE = 0xffffff
internal const val GOLD = 0xffc760
internal const val EMBER = 0xff9a3c

// ---------------------------------------------------------------------------------------------
// 颜色空间

private fun hsl(hex: Int): DoubleArray {
    val r = (hex shr 16 and 255) / 255.0
    val g = (hex shr 8 and 255) / 255.0
    val b = (hex and 255) / 255.0
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2
    if (mx == mn) return doubleArrayOf(0.0, 0.0, l)
    val d = mx - mn
    val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
    val h = when (mx) {
        r -> (g - b) / d + if (g < b) 6 else 0
        g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    }
    return doubleArrayOf(h / 6, s, l)
}

private fun hexOfHsl(h: Double, s: Double, l: Double): Int {
    fun c(v: Double) = round(clamp01(v) * 255).toInt()
    if (s == 0.0) return (c(l) shl 16) or (c(l) shl 8) or c(l)
    val q = if (l < 0.5) l * (1 + s) else l + s - l * s
    val p = 2 * l - q
    fun channel(t: Double): Double {
        val x = if (t < 0) t + 1 else if (t > 1) t - 1 else t
        return when {
            x < 1.0 / 6 -> p + (q - p) * 6 * x
            x < 0.5 -> q
            x < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - x) * 6
            else -> p
        }
    }
    return (c(channel(h + 1.0 / 3)) shl 16) or (c(channel(h)) shl 8) or c(channel(h - 1.0 / 3))
}

private fun mixHue(from: Double, to: Double, amount: Double): Double {
    var d = to - from
    if (d > 0.5) d -= 1
    if (d < -0.5) d += 1
    return ((from + d * amount) % 1 + 1) % 1
}

private fun vivid(hex: Int, sat: Double, minL: Double, maxL: Double): Int {
    val (h, s, l) = hsl(hex)
    return hexOfHsl(h, if (s < 0.05) s else max(s, sat), min(maxL, max(minL, l)))
}

private fun linear(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
internal fun luminance(hex: Int) =
    0.2126 * linear((hex shr 16 and 255) / 255.0) + 0.7152 * linear((hex shr 8 and 255) / 255.0) + 0.0722 * linear((hex and 255) / 255.0)
internal fun contrastRatio(a: Int, b: Int): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

private const val DARK_INK = 0x2b1f3d
private const val LIGHT_INK = 0xffffff
private const val MIN_BLOCK_CONTRAST = 3.2

private fun separate(block: Int, ink: Int): Int {
    if (contrastRatio(block, ink) >= MIN_BLOCK_CONTRAST) return block
    val (h, s, l) = hsl(block)
    val darker = luminance(ink) > 0.5
    for (step in 1..20) {
        val next = hexOfHsl(h, s, clamp01(if (darker) l - step * 0.04 else l + step * 0.04))
        if (contrastRatio(next, ink) >= MIN_BLOCK_CONTRAST) return next
    }
    return if (darker) 0 else 0xffffff
}

internal fun ensureContrast(color: Int, against: Int, minRatio: Double): Int {
    if (contrastRatio(color, against) >= minRatio) return color
    val (h, s, l) = hsl(color)
    val dirs = if (luminance(against) > 0.18) intArrayOf(-1, 1) else intArrayOf(1, -1)
    for (step in 1..25) for (d in dirs) {
        val next = hexOfHsl(h, s, clamp01(l + d * step * 0.04))
        if (contrastRatio(next, against) >= minRatio) return next
    }
    return if (contrastRatio(0, against) >= contrastRatio(0xffffff, against)) 0 else 0xffffff
}

internal data class HanabiPalette(
    val ink: Int,
    val paper: Int,
    val blocks: List<Int>,
    val sparks: List<Int>,
    val accent: Int,
    val glow: Int,
)

internal class GlyphColors(val ink: Int, val sung: Int, val flash: Int, val back: Int)

internal fun backdropOf(p: HanabiPalette) = if (luminance(p.paper) > 0.5) 0x0b0d24 else 0xf3efe9

internal fun resolveGlyphColors(p: HanabiPalette, base: Int, under: Int): GlyphColors {
    val ink = ensureContrast(base, under, 3.0)
    val candidates = listOf(p.accent) + p.sparks + p.glow
    val sung = candidates.firstOrNull { contrastRatio(it, under) >= 3.0 && contrastRatio(it, ink) >= 1.3 }
        ?: ensureContrast(p.accent, under, 3.0)
    return GlyphColors(ink, sung, ensureContrast(p.glow, under, 2.0), ensureContrast(p.sparks.firstOrNull() ?: p.accent, under, 2.0))
}

private class RoleColors(val blocks: List<Int>, val sparks: List<Int>, val accent: Int, val glow: Int)

private val ROLES = mapOf(
    "night" to RoleColors(listOf(0x1d2b7a, 0xd62f74, 0x5b3cc4), listOf(0xffd166, 0xff6fa5, 0x7bdff2, 0xffffff, 0xb79cff), 0xffd166, 0xffe3a3),
    "festival" to RoleColors(listOf(0xe60033, 0x1e50a2, 0xd9480f), listOf(0xffcc1a, 0xff3355, 0x3cc8ff, 0x6dff9a, 0xffffff), 0xffc400, 0xffa24a),
    "pastel" to RoleColors(listOf(0xff9ec0, 0x8fd8ff, 0xfff08a), listOf(0xffc4e1, 0xa8e8ff, 0xfff5b0, 0xd4bfff), 0xff7fb2, 0xfff0f6),
    "mono" to RoleColors(listOf(0xf4f1ea, 0xc9c3b3), listOf(0xffffff, 0xe8e2d0, 0xfff3d6), 0xffffff, 0xfff7e6),
    "gold" to RoleColors(listOf(0xf2b01e, 0xffd970, 0xfff1c9), listOf(0xffd36e, 0xffae3b, 0xfff1c1, 0xff8a3d), 0xffc94a, 0xffcf70),
    "neon" to RoleColors(listOf(0xff2bd6, 0x00e5ff, 0x7a2cff), listOf(0xff2bd6, 0x00f0ff, 0xb8ff1f, 0xffffff, 0x8f6bff), 0x00f0ff, 0xff6bf0),
    "sakura" to RoleColors(listOf(0xff5f9e, 0xfff4f8, 0xffb8d2), listOf(0xffb7d5, 0xffffff, 0xff6fae, 0xffe0ec), 0xff4f93, 0xffd6e8),
    "kawaii" to RoleColors(listOf(0xff7eb6, 0x7fd8ff, 0xffe066), listOf(0xffb3d9, 0xa0f0ff, 0xfff3a0, 0xd9b8ff, 0xffffff), 0xff5fa2, 0xffd1e8),
    "ocean" to RoleColors(listOf(0x0a5cff, 0x00c2b8, 0xeaf6ff), listOf(0x5ce1ff, 0x2bffd5, 0xffffff, 0x4d86ff), 0x5ce1ff, 0xa8f0ff),
)

/** 「混合」配色：预设配色的色相往主题强调色转 40%，第一块色块 / 第一种火花直接用主题强调色。深色夜空背景。 */
internal fun resolvePalette(role: String, themeAccent: Int): HanabiPalette {
    val base = ROLES[role] ?: ROLES.getValue("night")
    val target = hsl(themeAccent)
    val colors = if (target[1] < 0.2) base else {
        fun spark(hex: Int) = vivid(hex, 0.6, 0.58, 0.8)
        fun lean(hex: Int): Int {
            val (h, s, l) = hsl(hex)
            return if (s < 0.05) hex else hexOfHsl(mixHue(h, target[0], 0.4), s, l)
        }
        RoleColors(
            listOf(vivid(themeAccent, 0.55, 0.3, 0.7)) + base.blocks.drop(1).map(::lean),
            listOf(spark(themeAccent)) + base.sparks.drop(1).map(::lean),
            spark(themeAccent),
            lean(base.glow),
        )
    }
    val paper = LIGHT_INK
    fun worst(ink: Int) = colors.blocks.minOf { contrastRatio(it, ink) }
    val ink = if (worst(DARK_INK) >= worst(LIGHT_INK)) DARK_INK else LIGHT_INK
    return HanabiPalette(ink, paper, colors.blocks.map { separate(it, ink) }, colors.sparks, colors.accent, colors.glow)
}

/** 夜空的四个色标（自上而下），色相往主题强调色偏 30%。返回 (位置, 0xRRGGBB)。 */
internal fun skyStops(themeAccent: Int): List<Pair<Float, Int>> {
    val (hue, sat) = hsl(themeAccent)
    fun lean(b: Double): Double {
        if (sat < 0.2) return b
        var d = hue - b
        if (d > 0.5) d -= 1
        if (d < -0.5) d += 1
        return ((b + d * 0.3) % 1 + 1) % 1
    }
    return listOf(
        0f to hexOfHsl(lean(0.66), 0.62, 0.06),
        0.45f to hexOfHsl(lean(0.7), 0.5, 0.11),
        0.82f to hexOfHsl(lean(0.8), 0.48, 0.19),
        1f to hexOfHsl(lean(0.9), 0.55, 0.27),
    )
}

// ---------------------------------------------------------------------------------------------
// 预设与事件类型

internal enum class Mood { quiet, neutral, loud }

internal class TextSpec(
    val layout: String,
    val heroSize: Double,
    val emphasis: Double,
    val tilt: Double,
    val block: String,
    val enter: String,
    val sing: String,
    val exit: String,
    val stagger: Double,
    val outline: Boolean,
    val hardShadow: Boolean,
)

internal class BurstSpec(
    val kind: String,
    val count: Int,
    val radius: Double,
    val duration: Double,
    val colors: IntArray,
    val trail: Double,
    val twinkle: Double,
)

internal class OrnamentSpec(
    val kind: String,
    val placement: String,
    val density: Double,
    val scale: Double,
    val color: String,
    val delay: Double,
    val layer: String,
)

internal class Region(val cx: Double, val cy: Double, val w: Double, val h: Double)
internal class CameraSpec(val rise: Double, val push: Double, val roll: Double, val punch: Double)

internal class HanabiProfile(
    val kind: String,
    val label: String,
    val family: String,
    val mood: Mood,
    val text: TextSpec,
    val region: Region,
    val burst: BurstSpec?,
    val burstAt: String,
    val sungBurst: BurstSpec?,
    val ornaments: List<OrnamentSpec>,
    val launch: Boolean,
    val palette: String,
    val camera: CameraSpec,
)

internal class BurstEvent(
    val x: Double,
    val y: Double,
    val at: Double,
    val spec: BurstSpec,
    val seed: String,
    val scale: Double,
    val squash: Double = 1.0,
    val rotation: Double = 0.0,
)

internal class LaunchEvent(
    val fromX: Double,
    val fromY: Double,
    val toX: Double,
    val toY: Double,
    val at: Double,
    val duration: Double,
    val color: Int,
    val seed: String,
)

internal class Bounds(val x: Double, val y: Double, val width: Double, val height: Double)

/** 一个字在某一时刻的位置（文字视图的本地坐标）。 */
internal class GlyphAnchor(
    val char: String,
    var x: Double,
    var y: Double,
    var size: Double,
    val sungAt: Double,
    val sungEnd: Double,
    val landedAt: Double,
    var alpha: Double,
    val blank: Boolean,
)

internal fun absd(v: Double) = abs(v)
