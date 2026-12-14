// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景（machi）的纯逻辑部分：调色板（engine/palette.ts + 便利店的 resolveArt）、时间与天气（engine/environment.ts）、
// 编排（engine/director.ts：牌面、副歌、闪烁、闪电、跑马灯、音频包络）、模拟节拍（engine/beatFx.ts 的 steady 部分）、
// 便利店按歌变的小东西（konbiniSeed.ts）与自动门（konbiniDoor.ts）。不碰 GL。
package com.olbyine.music.ui.lyricfx

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

// ---------------------------------------------------------------------------------------------
// 颜色运算（themeColorMath 里用到的几样）

internal object MachiColor {
    fun hex(s: String): Int = (0xff shl 24) or s.removePrefix("#").toInt(16)

    fun hsl(c: Int): FloatArray {
        val r = ((c shr 16) and 255) / 255f
        val g = ((c shr 8) and 255) / 255f
        val b = (c and 255) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2
        if (mx == mn) return floatArrayOf(0f, 0f, l)
        val d = mx - mn
        val s = if (l > .5f) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> (g - b) / d + (if (g < b) 6 else 0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        } * 60f
        return floatArrayOf(h, s, l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f / 360f
        fun f(t0: Float, p: Float, q: Float): Float {
            var t = t0
            if (t < 0) t += 1
            if (t > 1) t -= 1
            return when {
                t < 1f / 6 -> p + (q - p) * 6 * t
                t < .5f -> q
                t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6
                else -> p
            }
        }
        val (r, g, b) = if (s == 0f) Triple(l, l, l) else {
            val q = if (l < .5f) l * (1 + s) else l + s - l * s
            val p = 2 * l - q
            Triple(f(hh + 1f / 3, p, q), f(hh, p, q), f(hh - 1f / 3, p, q))
        }
        return (0xff shl 24) or (round(r.coerceIn(0f, 1f) * 255).toInt() shl 16) or
            (round(g.coerceIn(0f, 1f) * 255).toInt() shl 8) or round(b.coerceIn(0f, 1f) * 255).toInt()
    }

    fun normalizeHue(h: Float) = ((h % 360f) + 360f) % 360f
    fun hueDistance(a: Float, b: Float): Float { val d = abs(normalizeHue(a) - normalizeHue(b)); return min(d, 360f - d) }

    private fun channel(v: Int): Double { val c = v / 255.0; return if (c <= .03928) c / 12.92 else ((c + .055) / 1.055).pow(2.4) }
    fun luminance(c: Int): Double = .2126 * channel((c shr 16) and 255) + .7152 * channel((c shr 8) and 255) + .0722 * channel(c and 255)
    fun contrast(a: Int, b: Int): Double { val x = luminance(a); val y = luminance(b); return (max(x, y) + .05) / (min(x, y) + .05) }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = round((((a shr sh) and 255) * (1 - t) + ((b shr sh) and 255) * t)).toInt().coerceIn(0, 255)
        return (0xff shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 调亮度到与 base 的对比度够 min（往离 base 远的方向走）。 */
    fun adjustForContrast(color: Int, base: Int, minContrast: Double): Int {
        if (contrast(color, base) >= minContrast) return color
        val hsl = hsl(color)
        val lighter = luminance(base) < .4
        var l = hsl[2]
        var out = color
        repeat(60) {
            l = (l + if (lighter) .015f else -.015f).coerceIn(0f, 1f)
            out = fromHsl(hsl[0], hsl[1], l)
            if (contrast(out, base) >= minContrast || l <= 0f || l >= 1f) return out
        }
        return out
    }

    fun srgbToLinear(v: Float): Float = if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f)

    /** #rrggbb → 线性 RGB（three 的 Color 默认做的那一步）。 */
    fun linear(c: Int, out: FloatArray = FloatArray(3)): FloatArray {
        out[0] = srgbToLinear(((c shr 16) and 255) / 255f)
        out[1] = srgbToLinear(((c shr 8) and 255) / 255f)
        out[2] = srgbToLinear((c and 255) / 255f)
        return out
    }
}

// ---------------------------------------------------------------------------------------------
// 调色板

internal class MachiPalette(
    /** 摊平的颜色键（调色板单色键、brand0..2、product0..7、场景自己的颜色）。 */
    val colors: Map<String, Int>,
    val brand: List<Int>,
    val boardIsLight: Boolean,
) {
    operator fun get(key: String): Int = colors[key] ?: colors.getValue("concrete")
}

private const val MACHI_LIGHT_THEME_LUMINANCE = .4
private const val MACHI_BOARD_MIN_CONTRAST = 4.5
private const val CHROMATIC_SATURATION = .22f

private val CLASSIC_BRAND_TRIADS = listOf(
    listOf("#f0781e", "#f4f1ea", "#1f9a52"),
    listOf("#2f6fd6", "#f4f1ea", "#58b8ea"),
    listOf("#1d9a63", "#f4f1ea", "#2d6cc0"),
    listOf("#e2402f", "#f4f1ea", "#f2b520"),
    listOf("#7a4fd0", "#f4f1ea", "#f07fae"),
)
private val PRODUCT_FALLBACK = listOf("#e85d4a", "#f2c14e", "#4fa3d8", "#7ccf7a", "#f08cc0", "#f4f1ea", "#9b7be0", "#ff9d4d")

private val MACHI_ART = mapOf(
    "skyTop" to "#0e1524", "skyBottom" to "#26324a", "asphalt" to "#2a303c", "roadPaint" to "#c9d1dc",
    "concrete" to "#4b5363", "curb" to "#5f6878", "plinthTop" to "#20242c", "plinthMid" to "#3d3a36",
    "plinthLow" to "#2b2622", "plinthTrim" to "#15171c", "glass" to "#9cc3e6", "metal" to "#8a94a1",
    "darkMetal" to "#383e49", "pole" to "#979ca4", "rubber" to "#1c1f26", "wire" to "#11141a",
    "caution" to "#e7b42e", "stopRed" to "#c7302b", "hemiSky" to "#3a4b6c", "hemiGround" to "#141923",
    "moon" to "#9cb3dc", "skyTopDusk" to "#2c2f5c", "skyBottomDusk" to "#e58a62", "hemiSkyDusk" to "#8b79a6",
    "hemiGroundDusk" to "#30262a", "moonDusk" to "#ffae78", "skyTopDay" to "#4d8bd4", "skyBottomDay" to "#cde4f2",
    "hemiSkyDay" to "#bcd6ee", "hemiGroundDay" to "#5f5b52", "moonDay" to "#fff0da", "interiorLight" to "#ffc887",
    "streetLight" to "#ffe4b8", "vendingLight" to "#d4ebff", "gold" to "#ffc861",
).mapValues { MachiColor.hex(it.value) }

/** 便利店自己的颜色（konbiniScene.ts 的 KONBINI_ART）。 */
private val KONBINI_ART = mapOf(
    "wall" to "#cfc9bd", "trim" to "#7f8898", "roof" to "#3a404d", "frame" to "#272c35",
    "interiorFloor" to "#d6d0c3", "interiorWall" to "#ece6d9", "shelf" to "#c6ccd4", "counter" to "#e6dfcf",
    "fridgeBody" to "#d3d8de", "acUnit" to "#d4d6d0", "mirrorPole" to "#e5702a", "spillLight" to "#ffcf92",
).mapValues { MachiColor.hex(it.value) }
private val BIKE_COLORS = listOf("#c8423a", "#2f6db0", "#e7c64a", "#3f8f5a", "#e9e6dc", "#2a2d34")
private val UMBRELLA_COLORS = listOf("#e8ecf2", "#2f6db0", "#d24d6e", "#3e4655", "#f0b23e")

internal fun machiSeedIndex(seed: String, salt: String, length: Int): Int =
    ((fxHash("$seed:$salt").toLong() and 0xffffffffL) % length).toInt()

private fun isChromatic(color: Int?): Boolean {
    if (color == null) return false
    val hsl = MachiColor.hsl(color)
    return hsl[1] >= CHROMATIC_SATURATION && hsl[2] > .08f && hsl[2] < .94f
}

internal fun machiVivid(color: Int, minS: Float = .58f, minL: Float = .42f, maxL: Float = .62f): Int {
    val hsl = MachiColor.hsl(color)
    return MachiColor.fromHsl(hsl[0], max(minS, hsl[1]), hsl[2].coerceIn(minL, maxL))
}

private fun pullHue(base: Int, toward: Int, amount: Float): Int {
    if (amount <= 0f) return base
    val from = MachiColor.hsl(base)
    val to = MachiColor.hsl(toward)
    val distance = MachiColor.hueDistance(from[0], to[0])
    val forward = if (abs(MachiColor.normalizeHue(from[0] + distance) - MachiColor.normalizeHue(to[0])) < .01f) 1 else -1
    return MachiColor.fromHsl(MachiColor.normalizeHue(from[0] + forward * distance * amount), from[1], from[2])
}

private fun tintDark(base: Int, background: Int): Int {
    val bg = MachiColor.hsl(background)
    if (bg[1] < .08f) return base
    return pullHue(base, background, min(.25f, bg[1] * .45f))
}

private fun chromaticCandidates(theme: FxTheme) =
    (listOf(theme.accent) + theme.wordColors.values + listOf(theme.primary, theme.secondary)).filter { isChromatic(it) }

private fun resolveBrand(theme: FxTheme, seed: String): List<Int> {
    val candidates = chromaticCandidates(theme)
    if (candidates.isEmpty()) return CLASSIC_BRAND_TRIADS[machiSeedIndex(seed, "brand", CLASSIC_BRAND_TRIADS.size)].map(MachiColor::hex)
    val first = machiVivid(candidates[0])
    val firstHue = MachiColor.hsl(first)[0]
    val second = candidates.drop(1).firstOrNull { MachiColor.hueDistance(MachiColor.hsl(it)[0], firstHue) >= 40f }
    val third = if (second != null) machiVivid(second) else MachiColor.hsl(first).let { MachiColor.fromHsl(it[0] + 150f, it[1], it[2]) }
    return listOf(first, MachiColor.hex("#f4f1ea"), third)
}

internal fun resolveMachiPalette(theme: FxTheme, seed: String, scene: String = "konbini"): MachiPalette {
    val background = theme.background
    val isLight = MachiColor.luminance(background) > MACHI_LIGHT_THEME_LUMINANCE
    val brand = resolveBrand(theme, seed)
    val accent = if (isChromatic(theme.accent)) theme.accent else brand[0]
    val boardBase: Int
    val boardUnlit: Int
    val boardLit: Int
    if (isLight) {
        boardBase = MachiColor.hex("#f3eee4")
        boardUnlit = MachiColor.hex("#9aa0ab")
        boardLit = MachiColor.adjustForContrast(machiVivid(accent, .62f, .3f, .46f), boardBase, MACHI_BOARD_MIN_CONTRAST)
    } else {
        boardBase = MachiColor.mix(MachiColor.hex("#0f1420"), machiVivid(accent), .12f)
        val glow = if (isChromatic(theme.accent) || isChromatic(brand[0])) machiVivid(accent, .62f, .64f, .74f) else MACHI_ART.getValue("gold")
        boardLit = MachiColor.adjustForContrast(glow, boardBase, MACHI_BOARD_MIN_CONTRAST)
        boardUnlit = MachiColor.hex("#6c7384")
    }
    val interiorHsl = MachiColor.hsl(MachiColor.mix(MACHI_ART.getValue("interiorLight"), machiVivid(accent), .16f))
    val interiorLight = MachiColor.fromHsl(interiorHsl[0], interiorHsl[1], max(.72f, interiorHsl[2]))
    val signText = if (MachiColor.contrast(MachiColor.hex("#1b1f27"), brand[1]) >= MACHI_BOARD_MIN_CONTRAST) MachiColor.hex("#1b1f27") else -1
    val keywordColors = theme.wordColors.values.filter { isChromatic(it) }.map { machiVivid(it, .45f, .45f, .7f) }
    val pool = keywordColors + listOf(brand[0], brand[2]) + PRODUCT_FALLBACK.map(MachiColor::hex)
    val offset = machiSeedIndex(seed, "products", PRODUCT_FALLBACK.size)
    val products = List(8) { i -> pool[if (i < keywordColors.size + 2) i else keywordColors.size + 2 + ((i + offset) % PRODUCT_FALLBACK.size)] }
    val vb = MachiColor.hsl(brand[2])
    val a = MACHI_ART
    val c = HashMap<String, Int>()
    c["skyTop"] = tintDark(a.getValue("skyTop"), background)
    c["skyBottom"] = tintDark(a.getValue("skyBottom"), background)
    c["hemiSky"] = tintDark(a.getValue("hemiSky"), background)
    c["skyTopDusk"] = tintDark(a.getValue("skyTopDusk"), background)
    c["skyTopDay"] = tintDark(a.getValue("skyTopDay"), background)
    c["asphalt"] = tintDark(a.getValue("asphalt"), background)
    c["concrete"] = tintDark(a.getValue("concrete"), background)
    for (k in listOf("hemiGround", "moon", "skyBottomDusk", "hemiSkyDusk", "hemiGroundDusk", "moonDusk", "skyBottomDay", "hemiSkyDay",
        "hemiGroundDay", "moonDay", "roadPaint", "curb", "plinthTop", "plinthMid", "plinthLow", "plinthTrim", "glass", "metal",
        "darkMetal", "pole", "rubber", "wire", "caution", "stopRed", "streetLight", "vendingLight")) c[k] = a.getValue(k)
    c["interiorLight"] = interiorLight
    c["signBase"] = brand[1]
    c["signText"] = signText
    c["boardBase"] = boardBase
    c["boardUnlit"] = boardUnlit
    c["boardLit"] = boardLit
    c["led"] = machiVivid(accent, .85f, .58f, .66f)
    c["neon"] = machiVivid(accent, .75f, .6f, .7f)
    c["vendingBody"] = MachiColor.fromHsl(vb[0], vb[1].coerceIn(.35f, .62f), .42f)
    c["vendingAccent"] = machiVivid(brand[0], .6f, .48f, .6f)
    brand.forEachIndexed { i, v -> c["brand$i"] = v }
    products.forEachIndexed { i, v -> c["product$i"] = v }
    when (scene) {
        "station" -> c.putAll(stationArt(seed, brand))
        "kowloon" -> c.putAll(kowloonArt(brand, interiorLight, c.getValue("led")))
        else -> {
            c.putAll(KONBINI_ART)
            c["spillLight"] = MachiColor.mix(KONBINI_ART.getValue("spillLight"), interiorLight, .5f)
            c["bike"] = MachiColor.hex(BIKE_COLORS[machiSeedIndex(seed, "bike", BIKE_COLORS.size)])
            c["umbrella"] = MachiColor.hex(UMBRELLA_COLORS[machiSeedIndex(seed, "umbrella", UMBRELLA_COLORS.size)])
        }
    }
    c["white"] = -1
    return MachiPalette(c, brand, isLight)
}

// ---------------------------------------------------------------------------------------------
// 时间与天气

internal object MachiDaylight { const val NIGHT = 0f; const val DUSK = .45f; const val DAY = 1f }

private fun mss(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

/** 本地时钟 → 白天程度：05:00–06:30 天亮，16:30–17:30 落到黄昏，17:30–18:30 入夜。 */
internal fun machiDaylightAt(hour: Float): Float {
    val h = ((hour % 24f) + 24f) % 24f
    return when {
        h >= 5f && h < 6.5f -> mss(5f, 6.5f, h)
        h >= 6.5f && h < 16.5f -> 1f
        h >= 16.5f && h < 17.5f -> 1f - (1f - MachiDaylight.DUSK) * mss(16.5f, 17.5f, h)
        h >= 17.5f && h < 18.5f -> MachiDaylight.DUSK * (1f - mss(17.5f, 18.5f, h))
        else -> 0f
    }
}

internal fun machiDaylight(timeOfDay: String): Float = when (timeOfDay) {
    "day" -> MachiDaylight.DAY
    "dusk" -> MachiDaylight.DUSK
    "night" -> MachiDaylight.NIGHT
    else -> {
        val c = java.util.Calendar.getInstance()
        machiDaylightAt(c.get(java.util.Calendar.HOUR_OF_DAY) + c.get(java.util.Calendar.MINUTE) / 60f + c.get(java.util.Calendar.SECOND) / 3600f)
    }
}

/** “自动”天气按 seed 加权：雨 35%、晴 30%、雾 20%、雪 15%。 */
internal fun machiWeatherKind(weather: String, seed: String): String {
    if (weather != "auto" && weather.isNotEmpty()) return weather
    var roll = FxRng(fxHash("machi-weather:$seed")).next()
    for ((kind, w) in listOf("rain" to .35, "clear" to .3, "fog" to .2, "snow" to .15)) {
        if (roll < w) return kind
        roll -= w
    }
    return "rain"
}

internal class MachiEnv(
    var daylight: Float, var rain: Float, var snow: Float, var fog: Float,
    var wetness: Float = 0f, var snowCover: Float = 0f,
) {
    fun copyTarget(t: MachiEnv) { daylight = t.daylight; rain = t.rain; snow = t.snow; fog = t.fog }
    fun settled(t: MachiEnv) = daylight == t.daylight && rain == t.rain && snow == t.snow && fog == t.fog &&
        wetness == max(t.rain, t.fog * .35f) && snowCover == t.snow
}

internal fun machiEnvTarget(daylight: Float, kind: String) = MachiEnv(
    daylight, if (kind == "rain") 1f else 0f, if (kind == "snow") 1f else 0f, if (kind == "fog") 1f else 0f,
)

internal fun machiEnvState(target: MachiEnv) = MachiEnv(
    target.daylight, target.rain, target.snow, target.fog,
    wetness = if (target.rain > .5f) 1f else if (target.fog > .5f) .35f else 0f,
    snowCover = if (target.snow > .5f) 1f else 0f,
)

private fun approach(v: Float, t: Float, tau: Float, d: Float): Float {
    val n = v + (t - v) * (1 - exp(-d / tau))
    return if (abs(n - t) < 1e-3f) t else n
}

internal fun stepMachiEnv(s: MachiEnv, t: MachiEnv, delta: Float) {
    if (delta <= 0f) return
    s.rain = approach(s.rain, t.rain, 1.4f, delta)
    s.snow = approach(s.snow, t.snow, 1.4f, delta)
    s.fog = approach(s.fog, t.fog, 2.2f, delta)
    val wetTarget = max(s.rain, s.fog * .35f)
    s.wetness = approach(s.wetness, wetTarget, if (wetTarget > s.wetness) 3f else 20f, delta)
    s.snowCover = approach(s.snowCover, s.snow, if (s.snow > s.snowCover) 8f else 12f, delta)
    s.daylight = approach(s.daylight, t.daylight, 1.6f, delta)
}

internal class MachiLook {
    var warmth = 0f; var overcast = 0f; var artificial = 1f; var streetLamps = 1f
    var sunIntensity = 1.35f; var hemiIntensity = 2.1f; var clouds = .2f; var mist = .16f; var haze = 0f

    fun resolve(s: MachiEnv) {
        val d = s.daylight
        warmth = max(0f, 1 - abs(d - MachiDaylight.DUSK) / .38f)
        overcast = min(1f, max(s.rain, max(s.fog, s.snow * .8f)))
        artificial = .55f + .45f * mss(.85f, .2f, d)
        streetLamps = mss(.62f, .3f, d)
        sunIntensity = (1.35f + (3f - 1.35f) * d) * (1 - .55f * overcast * d) * (1 - .25f * s.fog)
        hemiIntensity = 2.1f + .35f * d + .25f * overcast * d
        clouds = .18f + .82f * overcast
        mist = .16f * (1 - .4f * d) + .1f * s.rain + .45f * s.fog + .06f * s.snow
        haze = .42f * s.fog + .08f * s.snow
    }
}

// ---------------------------------------------------------------------------------------------
// 编排

private const val BOARD_HOLD_SECONDS = 2.6
private const val BOARD_LEAD_SECONDS = .12

/** 牌面：第几行（-1 是曲名卡）。 */
internal fun machiBoardTarget(lines: List<FxLine>, time: Double): Int {
    var index = -1
    for (i in lines.indices) { if (lines[i].start <= time + BOARD_LEAD_SECONDS) index = i else break }
    if (index < 0) return -1
    val line = lines[index]
    if (line.text.isBlank()) return -1
    val next = lines.getOrNull(index + 1)
    val hold = line.end + BOARD_HOLD_SECONDS
    if (time > hold && (next == null || next.start - BOARD_LEAD_SECONDS > time)) return -1
    return index
}

/** 招牌闪烁：每 6.5 秒一个窗口，按哈希决定有没有一阵三下的明暗，返回亮度倍数 0.5..1。 */
internal fun machiFlicker(time: Float, seed: String, rate: Float = 1f): Float {
    val window = 6.5f / max(.3f, rate)
    val index = floor(time / window).toInt()
    val key = fxHash("flicker:$seed")
    if (FxRng(key xor (index * 0x51)).next() > .42) return 1f
    val offset = FxRng(key xor (index * 0x7a + 0x1234)).next().toFloat() * (window - .6f)
    val local = time - index * window - offset
    if (local < 0f || local > .46f) return 1f
    return when {
        local <= .07f -> .5f
        local in .15f..0.2f -> .68f
        local in .32f..0.36f -> .8f
        else -> 1f
    }
}

internal class MachiAudioFollower {
    var value = 0f
    fun step(raw: Float, dt: Float, attack: Float = .06f, release: Float = .25f): Float {
        val target = raw.coerceIn(0f, 1f)
        val tau = if (target > value) attack else release
        val k = if (dt <= 0f) 0f else 1 - exp(-dt / tau)
        value += (target - value) * k
        return value
    }
}

internal fun machiLightningTimes(lines: List<FxLine>): List<Double> =
    lines.filterIndexed { i, l -> l.isChorus && !(lines.getOrNull(i - 1)?.isChorus ?: false) }.map { it.start }

internal fun machiLightning(times: List<Double>, time: Double): Float {
    var since = Double.POSITIVE_INFINITY
    for (i in times.indices.reversed()) if (times[i] <= time) { since = time - times[i]; break }
    if (since > 1.2) return 0f
    fun flash(at: Double, w: Double, h: Double) = h * exp(-((since - at) * (since - at)) / (w * w))
    return min(1.0, flash(.04, .05, 1.0) + flash(.24, .06, .7) + .25 * exp(-since * 3.5)).toFloat()
}

internal fun machiTickerText(target: Int, lines: List<FxLine>, song: FxSong, fallback: String = "KONBINI"): String {
    val title = song.title?.takeIf { it.isNotBlank() } ?: fallback
    if (target < 0) return "♪ $title${song.artist?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""}   ◆   OPEN 24H   ◆"
    val next = lines.drop(target + 1).firstOrNull { it.text.isNotBlank() }
    val parts = listOfNotNull(next?.let { "NEXT ▸ ${it.text}" }, lines[target].translation?.takeIf { it.isNotBlank() }?.let { "◆ $it" })
    return if (parts.isNotEmpty()) parts.joinToString("   ") + "   " else "♪ $title   ◆   "
}

// ---------------------------------------------------------------------------------------------
// 模拟节拍（智能动感模式关着、开着「模拟节拍」时）：每拍轮到下一组霓虹，每小节第二、四拍在大屏上亮一处。

internal class MachiBeat {
    val neonGroups = FloatArray(3) { 1f }
    var warm = 1f
    /** 辉光强度的倍数（beatFx.ts：跟三组霓虹的平均涨）。 */
    var bloom = 1f
    val swellAt = FloatArray(4) { .5f }
    val swellAmp = FloatArray(4)

    fun reset() { neonGroups.fill(1f); warm = 1f; bloom = 1f; swellAt.fill(.5f); swellAmp.fill(0f) }
    fun neon(group: Int) = neonGroups[group % 3]
    /** 三组的平均（beatFx.ts 的 neon：整体霓虹的起伏）。 */
    val neonMean get() = (neonGroups[0] + neonGroups[1] + neonGroups[2]) / 3f
    fun lightbox(group: Int) = 1f + .3f * (neon(group) - 1f)
}

private fun machiSwell(age: Float, attack: Float, fall: Float): Float {
    if (age < 0f || age >= attack + fall) return 0f
    if (age < attack) { val u = age / attack; return u * u * (3 - 2 * u) }
    val u = (age - attack) / fall
    return 1 - u * u * (3 - 2 * u)
}

private const val STEADY_PERIOD = .75f
private val groupSwells = FloatArray(3)

internal fun machiSteadyBeat(time: Float, out: MachiBeat) {
    out.reset()
    if (time < 0f) return
    // 霓虹：第 k 拍在 k × period，轮到 k % 3 组；小节第一拍乘 1.2，并给店里的暖灯一下。
    val life = max(.4f + 1.5f, .6f + 2.2f)
    groupSwells.fill(0f)
    var bar = 0f
    var index = floor(time / STEADY_PERIOD).toInt()
    while (index >= 0) {
        val age = time - index * STEADY_PERIOD
        if (age >= life) break
        val down = index % 4 == 0
        val g = index % 3
        groupSwells[g] = max(groupSwells[g], (if (down) 1.2f else 1f) * machiSwell(age, .4f, 1.5f))
        if (down) bar = max(bar, machiSwell(age, .6f, 2.2f))
        index -= 1
    }
    val strength = .8f
    val mean = groupSwells.sum() / 3f
    for (g in 0 until 3) out.neonGroups[g] = max(0f, 1 + strength * (.2f * groupSwells[g] + .2f * (groupSwells[g] - mean)))
    out.warm = 1 + strength * .08f * bar
    out.bloom = 1 + strength * .1f * mean
    // 大屏：每小节第二、四拍（第 k 处在 (2k + 1) × period）亮一处。
    val every = STEADY_PERIOD * 2
    var slot = 0
    var k = floor((time - STEADY_PERIOD) / every).toInt()
    while (k >= 0 && slot < 4) {
        val age = time - (k * every + STEADY_PERIOD)
        if (age >= .25f + 1.15f) break
        out.swellAt[slot] = .15f + .7f * ((k * .618034f) % 1f)
        out.swellAmp[slot] = .6f * machiSwell(age, .25f, 1.15f)
        slot += 1
        k -= 1
    }
}

// ---------------------------------------------------------------------------------------------
// 便利店按歌变的小东西与自动门

internal class KonbiniVariation(seed: String) {
    private val r = FxRng(fxHash("machi:$seed"))
    private fun pick(a: Double, b: Double) = a + (b - a) * r.next()
    val bikeSlot = if (r.next() < .5) 0 else 1
    val secondBike = r.next() < .45
    val bikeYaw = pick(-.12, .12).toFloat()
    val umbrellaInStand = r.next() < .75
    val openUmbrella = r.next() < .35
    val posterLayout = (r.next() * 3).toInt()
    val windYaw = pick(-.6, .6).toFloat()
    val windSlant = pick(.06, .2).toFloat()
    val puddleOffset = floatArrayOf(pick(-40.0, 40.0).toFloat(), pick(-40.0, 40.0).toFloat())
    val puddleAmount = pick(.45, .75).toFloat()
    val doorPhase = pick(0.0, 1.0)
    val doorInterval = pick(22.0, 40.0)
    val fanSpeed = pick(1.6, 3.2).toFloat()
    val shelfSeed = (r.next() * 0xffffffffL).toLong().toInt()
}

private const val DOOR_OPEN = .75
private const val DOOR_HOLD = 2.6
private const val DOOR_CLOSE = 1.0
private const val DOOR_LEAD = .7
private const val DOOR_CYCLE = DOOR_OPEN + DOOR_HOLD + DOOR_CLOSE

/**
 * 开门时刻：每个段落开头（第一段除外）提前一点开门，长空隙里按这首歌的节奏再开几次。
 * 段落按行间空隙切（上游的 paragraphStructure：空隙大于中位数间隔的 2.2 倍、且至少 2.5 秒）。
 */
internal fun konbiniDoorEvents(lines: List<FxLine>, v: KonbiniVariation): List<Double> {
    val sung = lines.filter { it.text.isNotBlank() }
    if (sung.isEmpty()) return emptyList()
    val gaps = (1 until sung.size).map { sung[it].start - sung[it - 1].end }
    val median = gaps.sorted().getOrNull(gaps.size / 2) ?: 0.0
    val threshold = max(2.5, median * 2.2 + .8)
    val events = ArrayList<Double>()
    for (i in 1 until sung.size) if (gaps[i - 1] > threshold) events += max(0.0, sung[i].start - DOOR_LEAD)
    val spans = listOf(0.0 to sung[0].start) + (1 until sung.size).map { sung[it - 1].end to sung[it].start }
    for ((from, to) in spans) {
        if (to - from < v.doorInterval * .6) continue
        var t = from + v.doorInterval * (.35 + v.doorPhase * .4)
        while (t < to - DOOR_CYCLE) { events += t; t += v.doorInterval }
    }
    events.sort()
    val out = ArrayList<Double>()
    for (t in events) if (out.isEmpty() || t - out.last() >= DOOR_CYCLE) out += t
    return out
}

internal fun konbiniDoorOpenness(events: List<Double>, time: Double, v: KonbiniVariation, instrumental: Boolean): Float {
    var since = Double.POSITIVE_INFINITY
    if (instrumental || events.isEmpty()) {
        val phase = time / v.doorInterval + v.doorPhase
        since = (phase - floor(phase)) * v.doorInterval
    } else {
        for (i in events.indices.reversed()) if (events[i] <= time) { since = time - events[i]; break }
    }
    if (since < 0 || since >= DOOR_CYCLE) return 0f
    if (since < DOOR_OPEN) return easeOutCubic((since / DOOR_OPEN).toFloat())
    if (since < DOOR_OPEN + DOOR_HOLD) return 1f
    return 1f - easeInOut(((since - DOOR_OPEN - DOOR_HOLD) / DOOR_CLOSE).toFloat())
}

// ---------------------------------------------------------------------------------------------
// 跟着播放的节拍（上游「智能动感模式」读节拍表和鼓点表；这里没有离线的节拍表和鼓点，改用实时的节拍包络与低、高频的起音）

private class MachiLiveEvent(val t: Float, val index: Int, val down: Boolean, val low: Float, val mid: Float, val high: Float)
private class MachiHit(val t: Float, val strength: Float, val index: Int)

/** 低频起音当底鼓（地面涟漪、光斑一跳），中高频起音当军鼓（大屏闪拍），节拍包络过阈值当一拍（霓虹轮换，特别重的一拍当小节首拍）。 */
internal class MachiLiveBeat {
    private val events = ArrayList<MachiLiveEvent>()
    private val kicks = ArrayList<MachiHit>()
    private val snares = ArrayList<MachiHit>()
    private var beatIndex = 0
    private var snareIndex = 0
    private var lastRaw = 0f
    private var lastBeatAt = -9f
    private var lastKickAt = -9f
    private var lastSnareAt = -9f
    private var bassAvg = 0f
    private var highAvg = 0f
    private var lastTime = Float.NaN
    /** 地面涟漪：每个 (年龄, 幅度)，最多 4 圈，空的年龄 -1。 */
    val rings = FloatArray(8)

    fun reset() {
        events.clear(); kicks.clear(); snares.clear()
        lastRaw = 0f; lastBeatAt = -9f; lastKickAt = -9f; lastSnareAt = -9f
        rings.fill(0f); for (i in 0 until 4) rings[i * 2] = -1f
    }

    fun step(time: Float, dt: Float, beat: Float, bass: Float, mid: Float, treble: Float, out: MachiBeat): Float {
        // 往回拖或跳太远：从头记
        if (!lastTime.isNaN() && (time < lastTime - .05f || time > lastTime + 1f)) reset()
        lastTime = time
        val k = 1 - kotlin.math.exp(-dt / .45f)
        bassAvg += (bass - bassAvg) * k
        val high = (mid + treble) * .5f
        highAvg += (high - highAvg) * k
        if (beat > .55f && lastRaw <= .55f && time - lastBeatAt >= .25f) {
            lastBeatAt = time
            events += MachiLiveEvent(time, beatIndex++, beat > .85f, bass, mid, treble)
        }
        lastRaw = beat
        val kickRise = bass - bassAvg
        if (kickRise > .12f && bass > .3f && time - lastKickAt >= .33f) {
            lastKickAt = time
            kicks += MachiHit(time, min(1f, .4f + kickRise * 3f), kicks.size)
        }
        val snareRise = high - highAvg
        if (snareRise > .1f && high > .4f * .6f && time - lastSnareAt >= .35f) {
            lastSnareAt = time
            snares += MachiHit(time, min(1f, .45f + snareRise * 3f), snareIndex++)
        }
        // 只留还在亮的
        val life = max(.4f + 1.5f, .6f + 2.2f)
        events.removeAll { time - it.t >= life }
        kicks.removeAll { time - it.t >= 1.3f }
        snares.removeAll { time - it.t >= .25f + 1.15f }

        // 霓虹（resolveMachiNeonPulse）
        out.reset()
        val swells = FloatArray(3)
        var bar = 0f
        for (e in events) {
            val age = time - e.t
            val neonTone = max(0f, .4f + .9f * (e.mid + e.high))
            val g = e.index % 3
            swells[g] = max(swells[g], neonTone * (if (e.down) 1.2f else 1f) * liveSwell(age, .4f, 1.5f))
            if (e.down) bar = max(bar, max(0f, .4f + 1.8f * e.low) * liveSwell(age, .6f, 2.2f))
        }
        val mean = swells.sum() / 3f
        for (g in 0 until 3) out.neonGroups[g] = max(0f, 1 + .2f * swells[g] + .2f * (swells[g] - mean))
        out.warm = 1 + .08f * bar
        out.bloom = 1 + .1f * mean
        // 大屏闪拍（resolveMachiScreenFlash）：最新的在前
        var slot = 0
        for (i in snares.indices.reversed()) {
            if (slot >= 4) break
            val h = snares[i]
            out.swellAt[slot] = .15f + .7f * ((h.index * .618034f) % 1f)
            out.swellAmp[slot] = h.strength * liveSwell(time - h.t, .25f, 1.15f)
            slot++
        }
        // 地面涟漪与光斑一跳（resolveMachiDrumRipples）
        for (i in 0 until 4) { rings[i * 2] = -1f; rings[i * 2 + 1] = 0f }
        var pulse = 0f
        slot = 0
        for (i in kicks.indices.reversed()) {
            if (slot >= 4) break
            val h = kicks[i]
            val age = time - h.t
            rings[slot * 2] = age; rings[slot * 2 + 1] = h.strength
            pulse = max(pulse, .55f * h.strength * kotlin.math.exp(-age / .14f))
            slot++
        }
        return pulse
    }

    private fun liveSwell(age: Float, attack: Float, fall: Float): Float {
        if (age < 0f || age >= attack + fall) return 0f
        if (age < attack) { val u = age / attack; return u * u * (3 - 2 * u) }
        val u = (age - attack) / fall
        return 1 - u * u * (3 - 2 * u)
    }
}
