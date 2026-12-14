// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/{light/rig.ts（解析与 CPU 镜像）, color.ts, scene.ts（调色盘、光位交接）,
// lumiereDarkField.ts, lumiereAudio.ts, lumiereUnitLayout.ts（运镜）}
// 光束在某一时刻的解析结果与 CPU 上的光场强度（字、浮尘、星、线稿都按它定明暗），与着色器同一套公式。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan

internal const val LUMIERE_MAX_BEAMS = 6

/** 解析到某一时刻、换算到高度单位的光束。 */
internal class ResolvedBeam(
    @JvmField val ox: Double, @JvmField val oy: Double, @JvmField val dx: Double, @JvmField val dy: Double,
    @JvmField val halfWidth: Double, @JvmField val tanSpread: Double, @JvmField val softness: Double, @JvmField val length: Double,
    @JvmField val intensity: Double, @JvmField val streaks: Double, @JvmField val streakFreq: Double, @JvmField val streakPhase: Double,
    @JvmField val core: Double, @JvmField val r: Double, @JvmField val g: Double, @JvmField val b: Double,
    @JvmField val goboPattern: Int, @JvmField val goboFreq: Double, @JvmField val goboDuty: Double, @JvmField val goboPhase: Double,
    @JvmField val spectrum: Double, @JvmField val reach: Double,
)

/** 低频把光束抬亮的上限（打满时亮 15%），取 1.5 次方：只有重拍才抬起来。 */
private fun audioLift(bass: Double) = 1 + 0.15 * max(0.0, bass).pow(1.5)

private fun oscillate(o: Osc?, time: Double) = if (o == null) 0.0 else o.amplitude * sin((time / max(o.period, 0.001) + o.phase) * PI * 2)

private fun sstep(e0: Double, e1: Double, x: Double): Double {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0)
    return t * t * (3 - 2 * t)
}

internal fun resolveBeams(
    rig: LightRig, time: Double, aspect: Double, intensity: Double, bass: Double, color: DoubleArray, local: Double?,
): List<ResolvedBeam> = rig.beams.take(LUMIERE_MAX_BEAMS).map { beam ->
    val angle = beam.angle + oscillate(beam.sway, time)
    val pulse = 1 + oscillate(beam.pulse, time)
    val tint = beam.tint ?: doubleArrayOf(1.0, 1.0, 1.0)
    val reveal = if (beam.reveal > 0 && local != null) 0.06 + 0.94 * sstep(0.0, 1.0, local / beam.reveal) else 1.0
    ResolvedBeam(
        ox = beam.x * aspect, oy = beam.y, dx = cos(angle), dy = sin(angle),
        halfWidth = beam.width / 2, tanSpread = tan(beam.spread), softness = beam.softness, length = beam.length * reveal,
        intensity = beam.intensity * pulse * intensity * audioLift(bass),
        streaks = beam.streaks, streakFreq = beam.streakFreq, streakPhase = time * beam.streakSpeed, core = beam.core,
        r = tint[0] * color[0], g = tint[1] * color[1], b = tint[2] * color[2],
        goboPattern = beam.gobo?.pattern ?: 0, goboFreq = beam.gobo?.frequency ?: 0.0, goboDuty = beam.gobo?.duty ?: 1.0,
        goboPhase = (beam.gobo?.drift ?: 0.0) * time, spectrum = beam.spectrum, reach = beam.reach,
    )
}

private fun fract(v: Double) = v - floor(v)

private fun hash11(input: Double): Double {
    var p = fract(input * 0.1031)
    p *= p + 33.33
    p *= p + p
    return fract(p)
}

private fun valueNoise1(x: Double): Double {
    val i = floor(x)
    val f = x - i
    val u = f * f * (3 - 2 * f)
    return hash11(i) * (1 - u) + hash11(i + 1) * u
}

private fun hash12(x: Double, y: Double): Double {
    var a = fract(x * 0.1031)
    var b = fract(y * 0.1031)
    var c = fract(x * 0.1031)
    val d = a * (b + 33.33) + b * (c + 33.33) + c * (a + 33.33)
    a += d; b += d; c += d
    return fract((a + b) * c)
}

private fun valueNoise2(x: Double, y: Double): Double {
    val ix = floor(x)
    val iy = floor(y)
    val fx = x - ix
    val fy = y - iy
    val ux = fx * fx * (3 - 2 * fx)
    val uy = fy * fy * (3 - 2 * fy)
    val a = hash12(ix, iy)
    val b = hash12(ix + 1, iy)
    val c = hash12(ix, iy + 1)
    val d = hash12(ix + 1, iy + 1)
    return (a * (1 - ux) + b * ux) * (1 - uy) + (c * (1 - ux) + d * ux) * uy
}

private fun band(x: Double, duty: Double): Double {
    val f = fract(x)
    return 1 - sstep(duty - 0.06, duty + 0.06, f) + sstep(1 - 0.06, 1.0, f)
}

private fun goboPattern(pattern: Int, frequency: Double, duty: Double, phase: Double, u: Double, v: Double): Double = when (pattern) {
    1 -> min(1.0, band(u * frequency * 0.5 + phase, duty))
    2 -> sstep(duty * 0.5, duty * 0.5 + 0.08, abs(u))
    3 -> min(1.0, band(u * frequency * 0.5 + v * frequency * 0.8 + phase, duty)) *
        min(1.0, band(u * frequency * 0.5 - v * frequency * 0.8 - phase, duty))
    4 -> sstep(duty - 0.12, duty + 0.12, valueNoise2(u * frequency, v * frequency * 0.6 + phase))
    else -> 1.0
}

/** 窗影的影子里仍透过的散射光。 */
private const val GOBO_LEAK = 0.12

/** 一束光在点 (x, y)（高度单位）处的强度（不含烟雾与颜色）。 */
internal fun beamMask(beam: ResolvedBeam, x: Double, y: Double): Double {
    val px = x - beam.ox
    val py = y - beam.oy
    val along = px * beam.dx + py * beam.dy
    if (along <= 0) return 0.0
    val signedPerp = px * -beam.dy + py * beam.dx
    val half = abs(beam.halfWidth + along * beam.tanSpread) + 1e-4
    val s = abs(signedPerp) / half
    val edge = sstep(1.0, 1 - max(beam.softness, 0.02), s)
    if (edge <= 0) return 0.0
    val signed = s * sign(signedPerp)
    val streak = 1 - beam.streaks + beam.streaks * valueNoise1(signed * beam.streakFreq + beam.streakPhase)
    val core = 1 - beam.core + beam.core * (1 - s * s)
    val falloff = exp(-along / max(beam.length, 0.001))
    val gobo = if (beam.goboPattern > 0) GOBO_LEAK + (1 - GOBO_LEAK) * goboPattern(beam.goboPattern, beam.goboFreq, beam.goboDuty, beam.goboPhase, signed, along) else 1.0
    val reach = if (beam.reach > 0) 1 - sstep(beam.reach - max(0.04, half * 2.5), beam.reach, along) else 1.0
    val start = sstep(0.0, abs(beam.halfWidth) * 2 + 0.01, along)
    return edge * streak * core * falloff * gobo * reach * start * beam.intensity
}

/** 所有光束在 (x, y)（高度单位）处的总强度。 */
internal fun lightAt(beams: List<ResolvedBeam>, x: Double, y: Double): Double {
    var sum = 0.0
    for (i in beams.indices) sum += beamMask(beams[i], x, y)
    return sum
}

/** 与着色器相同的柔和压缩，避免交叠处爆白。 */
internal fun compressLight(v: Double) = 1 - exp(-v)

// ---------------------------------------------------------------------------------------------
// 颜色

internal typealias Rgb = DoubleArray

internal val L_WHITE: Rgb = doubleArrayOf(1.0, 1.0, 1.0)
/** 参考图的香槟金。 */
internal val L_CHAMPAGNE: Rgb = doubleArrayOf(1.0, 0.86, 0.62)
private val UNLIT_COOL: Rgb = doubleArrayOf(0.62, 0.68, 0.8)

internal fun lrgbOf(color: Int): Rgb = doubleArrayOf(((color shr 16) and 255) / 255.0, ((color shr 8) and 255) / 255.0, (color and 255) / 255.0)
internal fun mixRgb(a: Rgb, b: Rgb, k: Double): Rgb = doubleArrayOf(a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k)
internal fun scaleRgb(a: Rgb, k: Double): Rgb = doubleArrayOf(a[0] * k, a[1] * k, a[2] * k)
internal fun peakOf(a: Rgb) = max(a[0], max(a[1], a[2]))
internal fun lumOf(a: Rgb) = 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]

/** 按最亮通道拉到 1：保留色相、去掉暗度；近黑时退回 fallback。 */
private fun glowOf(rgb: Rgb, fallback: Rgb): Rgb {
    val peak = peakOf(rgb)
    return if (peak < 0.04) fallback else scaleRgb(rgb, 1 / peak)
}

internal class LumierePalette(val light: Rgb, val lit: Rgb, val unlit: Rgb)

/** 光色与字色：themeMix 为 0 时是香槟金光（掺 18% 强调色），越高越跟随主题色。 */
internal fun resolveLumierePalette(theme: FxTheme, themeMix: Double): LumierePalette {
    val mix = themeMix.coerceIn(0.0, 1.0)
    val accent = lrgbOf(theme.accent)
    var light = mixRgb(mixRgb(L_CHAMPAGNE, accent, 0.18), glowOf(accent, L_CHAMPAGNE), mix)
    light = scaleRgb(light, 1 / max(peakOf(light), 1e-3))
    val warmLit = mixRgb(light, L_WHITE, 0.2)
    val primary = glowOf(lrgbOf(theme.primary), warmLit)
    val secondary = glowOf(lrgbOf(theme.secondary), primary)
    return LumierePalette(
        light = light,
        lit = mixRgb(warmLit, mixRgb(primary, L_WHITE, 0.2), mix),
        unlit = mixRgb(mixRgb(light, UNLIT_COOL, 0.55), mixRgb(secondary, UNLIT_COOL, 0.35), mix),
    )
}

/** 暗场底（铺在所有图层之下）：颜色 = 背景 × 0.06；浅色背景时至少 0.94 不透明。 */
internal fun resolveLumiereDarkField(theme: FxTheme, darkField: Double): Pair<Rgb, Double> {
    val bg = lrgbOf(theme.background)
    val strength = darkField.coerceIn(0.0, 1.0)
    val bright = lumOf(bg) > 0.18
    return scaleRgb(bg, 0.06) to (if (bright) max(strength, 0.94) else strength)
}

// ---------------------------------------------------------------------------------------------
// 两套光位之间的烟雾、眩光、焦散与干涉（光束另算：两套都进光场，按强度交叉渐变）

internal fun blendRig(from: LightRig, to: LightRig, k: Double, glareK: Double): LightRig {
    fun l(a: Double, b: Double, t: Double) = a + (b - a) * t
    val fog = FogSpec(
        density = l(from.fog.density, to.fog.density, k), tyndallBase = l(from.fog.tyndallBase, to.fog.tyndallBase, k),
        scale = l(from.fog.scale, to.fog.scale, k), driftX = l(from.fog.driftX, to.fog.driftX, k),
        driftY = l(from.fog.driftY, to.fog.driftY, k), warp = l(from.fog.warp, to.fog.warp, k), ambient = l(from.fog.ambient, to.fog.ambient, k),
    )
    val fg = from.glare
    val tg = to.glare
    val glare = if (fg != null && tg != null) {
        GlareSpec(l(fg.x, tg.x, glareK), l(fg.y, tg.y, glareK), l(fg.radius, tg.radius, glareK), l(fg.intensity, tg.intensity, glareK), l(fg.streak, tg.streak, glareK))
    } else if (k < 0.5) fg?.copy(intensity = fg.intensity * (1 - k * 2)) else tg?.copy(intensity = tg.intensity * (k * 2 - 1))
    val half = if (k < 0.5) 1 - k * 2 else k * 2 - 1
    val c = if (k < 0.5) from.caustic else to.caustic
    val caustic = c?.copy(inBeam = c.inBeam * half, floor = c.floor?.let { CausticFloor(it.cx, it.cy, it.rx, it.ry, it.strength * half) })
    val w = if (k < 0.5) from.wave else to.wave
    val wave = w?.let { WaveSpec(it.mode, it.cx, it.cy, it.radius, it.frequency, it.speed, it.strength * half, it.separation, it.shield) }
    return LightRig(emptyList(), fog, glare, caustic, wave)
}

// ---------------------------------------------------------------------------------------------
// 运镜：缓慢推近 + 平移（按段落往返），叠持续的手持感浮动。只由 time 决定。

internal class LCamera {
    var x = 0.0; var y = 0.0; var pivotX = 0.0; var pivotY = 0.0; var scale = 1.0; var rotation = 0.0

    fun set(x: Double, y: Double, px: Double, py: Double, s: Double, r: Double) {
        this.x = x; this.y = y; pivotX = px; pivotY = py; scale = s; rotation = r
    }
}

internal class LSection(val startTime: Double, val endTime: Double)

internal fun lumiereCamera(
    out: LCamera, time: Double, width: Double, height: Double, camera: CameraSpec,
    startTime: Double, endTime: Double, sections: List<LSection>?, motion: Double,
) {
    fun eased(s: Double, e: Double): Double {
        val linear = ((time - s) / max(e - s, 0.001)).coerceIn(0.0, 1.0)
        return (1 - cos(linear * PI)) / 2
    }
    val progress = if (sections.isNullOrEmpty()) eased(startTime, endTime) else {
        var index = 0
        for (i in sections.indices) if (sections[i].startTime <= time) index = i
        val p = eased(sections[index].startTime, sections[index].endTime)
        if (index % 2 == 0) p else 1 - p
    }
    val floatX = (sin(time * 0.21 + 0.4) * 0.6 + sin(time * 0.53 + 1.9) * 0.4) * 0.006 * motion
    val floatY = (cos(time * 0.17 + 1.1) * 0.6 + sin(time * 0.47 + 0.3) * 0.4) * 0.006 * motion
    out.set(
        width / 2 + (camera.driftX * progress + floatX) * width,
        height / 2 + (camera.driftY * progress + floatY) * height,
        width / 2, height / 2,
        (1 + camera.push * progress) * (1 + 0.008 * motion * sin(time * 0.31 + 0.7)),
        0.004 * motion * sin(time * 0.13 + 2.1),
    )
}

// ---------------------------------------------------------------------------------------------
// 音频：一阶低通，起音 0.06 秒、释放 0.25 秒。

internal class LumiereAudio {
    var bass = 0.0; var treble = 0.0; var power = 0.0
    private var last = Double.NaN

    fun sample(wall: Double, paused: Boolean, b: Float, t: Float, p: Float) {
        val dt = if (last.isNaN()) 1.0 else (wall - last).coerceIn(0.0, 0.1)
        last = wall
        if (paused) { bass = 0.0; treble = 0.0; power = 0.0; return }
        fun smooth(cur: Double, target: Double): Double {
            val tau = if (target > cur) 0.06 else 0.25
            return cur + (target - cur) * (1 - exp(-dt / tau))
        }
        bass = smooth(bass, b.toDouble().coerceIn(0.0, 1.0))
        treble = smooth(treble, t.toDouble().coerceIn(0.0, 1.0))
        power = smooth(power, p.toDouble().coerceIn(0.0, 1.0))
    }
}
