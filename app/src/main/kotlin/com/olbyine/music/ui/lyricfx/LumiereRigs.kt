// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/{types,catalog}.ts, light/rig.ts（数据部分）, rigs/base.ts
// 光位：光束、烟雾、眩光、焦散、干涉，加上浮尘、线稿、文字区与镜头。坐标：x 为画面比例（× aspect 换成高度单位），y 为高度单位。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI

internal class Osc(val amplitude: Double, val period: Double, val phase: Double)

/** pattern：1 百叶，2 十字窗，3 菱格，4 叶隙。 */
internal class Gobo(val pattern: Int, val frequency: Double, val duty: Double, val drift: Double)

internal const val GOBO_BLINDS = 1
internal const val GOBO_CROSS = 2
internal const val GOBO_LATTICE = 3
internal const val GOBO_LEAVES = 4

internal data class BeamSpec(
    val x: Double = 0.5,
    val y: Double = -0.04,
    val angle: Double = PI / 2,
    val spread: Double = 0.09,
    val width: Double = 0.0,
    val length: Double = 0.8,
    val softness: Double = 0.6,
    val intensity: Double = 0.95,
    val streaks: Double = 0.6,
    val streakFreq: Double = 7.0,
    val streakSpeed: Double = 0.08,
    val core: Double = 0.5,
    val sway: Osc? = null,
    val pulse: Osc? = null,
    val tint: DoubleArray? = null,
    val reveal: Double = 0.0,
    val gobo: Gobo? = null,
    val spectrum: Double = 0.0,
    val reach: Double = 0.0,
)

internal data class FogSpec(
    val density: Double, val tyndallBase: Double, val scale: Double, val driftX: Double, val driftY: Double,
    val warp: Double, val ambient: Double,
)

internal data class GlareSpec(val x: Double, val y: Double, val radius: Double, val intensity: Double, val streak: Double)

internal class CausticFloor(val cx: Double, val cy: Double, val rx: Double, val ry: Double, val strength: Double)

internal data class CausticSpec(val scale: Double = 2.2, val speed: Double = 0.35, val inBeam: Double = 0.8, val floor: CausticFloor? = null)

/** mode：1 牛顿环，2 双缝，3 双点源，4 艾里斑。 */
internal class WaveSpec(
    val mode: Int, val cx: Double, val cy: Double, val radius: Double, val frequency: Double, val speed: Double,
    val strength: Double, val separation: Double = 0.0, val shield: Double = 0.45,
)

internal const val WAVE_RINGS = 1
internal const val WAVE_SLITS = 2
internal const val WAVE_SOURCES = 3
internal const val WAVE_AIRY = 4

internal class LightRig(
    val beams: List<BeamSpec>,
    val fog: FogSpec,
    val glare: GlareSpec?,
    val caustic: CausticSpec? = null,
    val wave: WaveSpec? = null,
)

internal data class MotesSpec(
    val count: Int, val sizeMin: Double, val sizeMax: Double, val driftX: Double, val driftY: Double,
    val swirl: Double, val swirlPeriod: Double, val twinkle: Double, val ambient: Double, val gain: Double,
)

internal data class StarfallSpec(
    val stars: Int, val opening: Double, val rain: Int, val rainSpeed: Double, val rainSpread: Double, val brightness: Double,
)

/** mode：sung（唱到的字各自引爆）/ sweep（行首沿整行连续炸开）。 */
internal class BurstSpec(val sweep: Boolean, val density: Double, val every: Int, val offset: Int, val size: Double, val tint: DoubleArray)

internal class DecaySpec(val strength: Double, val delay: Double)

internal class RegionSpec(val cx: Double, val cy: Double, val w: Double, val h: Double)

internal class CameraSpec(val push: Double, val driftX: Double, val driftY: Double)

internal class RigCtx(val aspect: Double, val random: () -> Double)

internal const val MOOD_QUIET = 0
internal const val MOOD_NEUTRAL = 1
internal const val MOOD_LOUD = 2

internal const val TYPO_HORIZONTAL = 0
internal const val TYPO_VERTICAL = 1
internal const val TYPO_CROSSED = 2

internal class LumiereProfile(
    val kind: String,
    val label: String,
    val family: String,
    val mood: Int,
    val light: (RigCtx) -> LightRig,
    val motes: MotesSpec,
    val front: MotesSpec?,
    val lineArt: (RigCtx) -> ArtSpec,
    val region: RegionSpec,
    val heroSize: Double,
    val typography: Int,
    val decay: DecaySpec,
    val burst: BurstSpec?,
    val starfall: StarfallSpec?,
    val echoSize: Double?,
    val artGain: Double,
    val camera: CameraSpec,
)

// ---- rigs/base.ts ----

internal const val DOWN = PI / 2

/** 主光柱：窄、亮、束内有一丝丝的亮纹。 */
internal val SHAFT = BeamSpec(
    x = 0.5, y = -0.04, angle = DOWN, spread = 0.09, width = 0.05, length = 0.8, softness = 0.6,
    intensity = 0.95, streaks = 0.6, streakFreq = 7.0, streakSpeed = 0.08, core = 0.75,
    sway = Osc(0.012, 13.0, 0.0),
)

/** 主光柱外的一圈放射光扇。 */
internal val FAN = BeamSpec(
    x = 0.5, y = -0.04, angle = DOWN, spread = 0.3, width = 0.0, length = 0.6, softness = 0.9,
    intensity = 0.32, streaks = 0.85, streakFreq = 26.0, streakSpeed = 0.05, core = 0.4,
    sway = Osc(0.02, 17.0, 0.3),
)

internal val FOG = FogSpec(density = 1.0, tyndallBase = 0.12, scale = 2.4, driftX = 0.008, driftY = -0.04, warp = 0.9, ambient = 0.03)
internal val GLARE = GlareSpec(x = 0.5, y = 0.0, radius = 0.12, intensity = 0.9, streak = 0.45)
internal val MOTES = MotesSpec(260, 0.004, 0.013, 0.004, -0.01, 0.02, 9.0, 0.5, 0.015, 1.3)
internal val FRONT = MotesSpec(9, 0.05, 0.15, 0.006, -0.002, 0.012, 14.0, 0.2, 0.02, 0.3)
internal val STARFALL = StarfallSpec(stars = 420, opening = 3.2, rain = 70, rainSpeed = 0.22, rainSpread = 0.35, brightness = 1.0)

/** 量角器光环 + 取景框 + 散落闪点。 */
internal fun standardArt(c: RigCtx, haloRadius: Double = 0.3) = mergeArt(
    protractorHalo(c.aspect * 0.5, 0.03, haloRadius, alpha = 0.55),
    viewfinderFrame(c.aspect, 0.07, 0.21, 0.93, 0.8, delay = 0.1, alpha = 0.32),
    scatteredSparks(c.aspect, 16, c.random, delay = 0.3),
)

/** 只有取景框与闪点（光路、干涉这类自己画图解的族用）。 */
internal fun frameArt(c: RigCtx) = mergeArt(
    viewfinderFrame(c.aspect, 0.07, 0.21, 0.93, 0.8, delay = 0.1, alpha = 0.28),
    scatteredSparks(c.aspect, 14, c.random, delay = 0.3),
)

internal fun ellipsePts(cx: Double, cy: Double, rx: Double, ry: Double, steps: Int = 96) =
    arcPoints(0.0, 0.0, 1.0, 0.0, PI * 2, steps).map { pt(cx + it.x * rx, cy + it.y * ry) }

internal fun rig(
    beams: List<BeamSpec>, fog: FogSpec = FOG, glare: GlareSpec? = GLARE, caustic: CausticSpec? = null, wave: WaveSpec? = null,
): (RigCtx) -> LightRig = { LightRig(beams, fog, glare, caustic, wave) }

/** 「不给」的哨兵：用族的默认值。 */
private val UNSET_MOTES = MotesSpec(-1, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0)
private val UNSET_STARFALL = StarfallSpec(-1, 0.0, 0, 0.0, 0.0, 0.0)

internal fun motesOf(spec: MotesSpec?) = spec?.takeIf { it !== UNSET_MOTES }

/** 按族填默认值的光位构造器：各光位只写不同的地方。 */
internal class LumiereFamily(
    val name: String,
    private val motes: MotesSpec = MOTES,
    private val front: MotesSpec? = FRONT,
    private val lineArt: (RigCtx) -> ArtSpec = { standardArt(it) },
    private val region: RegionSpec = RegionSpec(0.5, 0.54, 0.72, 0.5),
    private val heroSize: Double = 0.085,
    private val camera: CameraSpec = CameraSpec(0.035, 0.0, -0.006),
    private val starfall: StarfallSpec? = null,
    private val echoSize: Double? = null,
    private val artGain: Double = 1.0,
) {
    operator fun invoke(
        kind: String,
        label: String,
        mood: Int,
        light: (RigCtx) -> LightRig,
        typography: Int,
        decay: DecaySpec,
        lineArt: ((RigCtx) -> ArtSpec)? = null,
        motes: MotesSpec? = null,
        front: MotesSpec? = UNSET_MOTES,
        region: RegionSpec? = null,
        heroSize: Double? = null,
        camera: CameraSpec? = null,
        burst: BurstSpec? = null,
        starfall: StarfallSpec? = UNSET_STARFALL,
        echoSize: Double? = null,
        artGain: Double? = null,
    ) = LumiereProfile(
        kind = kind,
        label = label,
        family = name,
        mood = mood,
        light = light,
        motes = motes ?: this.motes,
        front = if (front === UNSET_MOTES) this.front else front,
        lineArt = lineArt ?: this.lineArt,
        region = region ?: this.region,
        heroSize = heroSize ?: this.heroSize,
        typography = typography,
        decay = decay,
        burst = burst,
        starfall = if (starfall === UNSET_STARFALL) this.starfall else starfall,
        echoSize = echoSize ?: this.echoSize,
        artGain = artGain ?: this.artGain,
        camera = camera ?: this.camera,
    )
}

internal fun dk(strength: Double, delay: Double) = DecaySpec(strength, delay)
internal fun rg(cx: Double, cy: Double, w: Double, h: Double) = RegionSpec(cx, cy, w, h)
internal fun osc(amplitude: Double, period: Double, phase: Double) = Osc(amplitude, period, phase)
internal fun tint(r: Double, g: Double, b: Double) = doubleArrayOf(r, g, b)

// ---- catalog.ts ----

internal val LUMIERE_FAMILY_LABELS = linkedMapOf(
    "zenith" to "天光",
    "lattice" to "窗隙",
    "prism" to "棱镜",
    "caustic" to "焦散",
    "optics" to "光路",
    "wave" to "衍射",
    "botany" to "叶脉",
    "astral" to "星象",
    "stage" to "追光",
    "motes" to "萤尘",
)

internal val LUMIERE_PROFILES: List<LumiereProfile> by lazy {
    ZENITH_PROFILES + LATTICE_PROFILES + PRISM_PROFILES + CAUSTIC_PROFILES + OPTICS_PROFILES +
        WAVE_PROFILES + BOTANY_PROFILES + ASTRAL_PROFILES + STAGE_PROFILES + MOTES_PROFILES
}

private val BY_KIND by lazy { LUMIERE_PROFILES.associateBy { it.kind } }

/** 未知的 kind 退回天井。 */
internal fun lumiereProfileOf(kind: String): LumiereProfile = BY_KIND[kind] ?: LUMIERE_PROFILES[0]
