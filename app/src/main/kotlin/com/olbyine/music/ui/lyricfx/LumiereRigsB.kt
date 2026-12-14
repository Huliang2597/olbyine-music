// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/rigs/{wave,botany,astral,stage,motes}.ts
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// ---- 衍射 wave ----

private val wave = LumiereFamily("wave", starfall = STARFALL.copy(rain = 40))

private fun waveSparks(c: RigCtx) = scatteredSparks(c.aspect, 12, c.random, delay = 0.3)

internal val WAVE_PROFILES = listOf(
    wave(
        "wave-slits", "双缝", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(spread = 0.05, width = 0.04, length = 0.6, intensity = 0.9)), FOG.copy(density = 0.9), GLARE,
            wave = WaveSpec(WAVE_SLITS, 0.5, 0.72, 0.3, 5.0, 0.4, 0.55)),
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                slitBarrier(c.aspect * 0.5, 0.3, c.aspect * 0.5, 0.012, 0.08),
                viewfinderFrame(c.aspect, 0.2, 0.52, 0.8, 0.92, delay = 0.2, alpha = 0.28),
                waveSparks(c),
            )
        },
        region = rg(0.5, 0.5, 0.72, 0.5),
    ),
    wave(
        "wave-newton", "牛顿环", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.06, width = 0.04, length = 0.6, intensity = 0.6)), FOG.copy(density = 0.7), GLARE.copy(intensity = 0.5),
            wave = WaveSpec(WAVE_RINGS, 0.5, 0.5, 0.4, 5.0, 0.3, 0.5, shield = 0.75)),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(ringsArt(c.aspect * 0.5, 0.5, 0.4, 6), waveSparks(c)) },
        region = rg(0.5, 0.5, 0.4, 0.62),
    ),
    wave(
        "wave-airy", "艾里斑", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.5, y = -0.05, spread = 0.02, width = 0.01, length = 0.6, intensity = 0.5, reach = 0.4)), FOG.copy(density = 0.6),
            GlareSpec(0.5, 0.4, 0.04, 1.0, 0.4), wave = WaveSpec(WAVE_AIRY, 0.5, 0.4, 0.3, 3.0, 0.0, 0.7)),
        TYPO_HORIZONTAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(ringsArt(c.aspect * 0.5, 0.4, 0.3, 4, LStyle(alpha = 0.3)), waveSparks(c)) },
        region = rg(0.5, 0.72, 0.72, 0.36),
    ),
    wave(
        "wave-grating", "光栅", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(spread = 0.01, width = 0.03, length = 2.0, intensity = 0.9, reach = 0.32, sway = null)) + listOf(-2, -1, 0, 1, 2).map { k ->
            SHAFT.copy(y = 0.3, angle = PI / 2 + k * 0.32, spread = 0.02, width = 0.02, length = 1.2, intensity = 0.8 - abs(k) * 0.15, streaks = 0.2, core = 0.6, spectrum = if (k == 0) 0.0 else 0.8, sway = null)
        }, FOG.copy(density = 0.9), GLARE.copy(y = 0.3, radius = 0.05, intensity = 0.9, streak = 0.6)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(grating(c.aspect * 0.5, 0.3, c.aspect * 0.4, 16), waveSparks(c)) },
        region = rg(0.5, 0.7, 0.72, 0.38),
    ),
    wave(
        "wave-sources", "波叠", MOOD_LOUD,
        rig(listOf(SHAFT.copy(spread = 0.15, intensity = 0.4)), FOG.copy(density = 0.8), GLARE.copy(intensity = 0.5),
            wave = WaveSpec(WAVE_SOURCES, 0.5, 0.5, 0.46, 4.0, 1.2, 0.6, separation = 0.14)),
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(twoSources(c.aspect * 0.5, 0.5, 0.14, 0.3), waveSparks(c)) },
        burst = BurstSpec(false, 0.3, 2, 0, 3.2, tint(0.85, 0.9, 1.0)),
    ),
    wave(
        "wave-moire", "莫尔", MOOD_NEUTRAL,
        rig(listOf(
            SHAFT.copy(spread = 0.2, width = 0.3, length = 1.3, softness = 0.6, intensity = 0.6, streaks = 0.0, core = 0.2, gobo = Gobo(GOBO_BLINDS, 22.0, 0.5, 0.02), sway = null),
            SHAFT.copy(angle = PI / 2 + 0.06, spread = 0.2, width = 0.3, length = 1.3, softness = 0.6, intensity = 0.6, streaks = 0.0, core = 0.2, gobo = Gobo(GOBO_BLINDS, 23.0, 0.5, -0.02), sway = osc(0.03, 14.0, 0.0)),
        ), FOG.copy(density = 0.8), GLARE.copy(intensity = 0.5)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(moire(c.aspect * 0.5, 0.32, 0.4, 24, 0.08), waveSparks(c)) },
    ),
    wave(
        "wave-film", "薄膜", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.4, width = 0.3, length = 1.2, softness = 0.95, intensity = 0.45, streaks = 0.6, streakFreq = 3.0, streakSpeed = 0.2, core = 0.2, spectrum = 1.0, sway = osc(0.15, 13.0, 0.0))),
            FOG.copy(density = 0.7), null, wave = WaveSpec(WAVE_RINGS, 0.5, 0.4, 0.3, 1.6, 0.6, 0.25)),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c ->
            mergeArt(
                ArtSpec(listOf(circlePath(c.aspect * 0.5, 0.4, 0.3, LStyle(0.0016, 0.45)), circlePath(c.aspect * 0.5 - 0.08, 0.3, 0.06, LStyle(0.001, 0.3, 0.2))), emptyList()),
                waveSparks(c),
            )
        },
        region = rg(0.5, 0.5, 0.4, 0.62),
    ),
    wave(
        "wave-polar", "偏振", MOOD_NEUTRAL,
        { c ->
            val second = c.aspect * 0.5 + 0.12
            rig(listOf(
                SHAFT.copy(x = -0.02, y = 0.36, angle = 0.0, spread = 0.02, width = 0.14, length = 3.0, intensity = 0.8, streaks = 0.2, core = 0.4, reach = second + 0.02 * c.aspect, sway = null),
                SHAFT.copy(x = second / c.aspect, y = 0.36, angle = 0.0, spread = 0.02, width = 0.14, length = 3.0, intensity = 0.7, streaks = 0.2, core = 0.4, sway = null, pulse = osc(0.9, 6.0, 0.0)),
            ), FOG.copy(density = 0.8), null)(c)
        },
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(polarizers(c.aspect * 0.5, 0.36, 0.1, 0.24, PI / 3), waveSparks(c)) },
        region = rg(0.5, 0.7, 0.72, 0.36),
    ),
    wave(
        "wave-standing", "驻波", MOOD_LOUD,
        rig(listOf(0.26, 0.34, 0.42).mapIndexed { i, y ->
            SHAFT.copy(x = -0.02, y = y, angle = 0.0, spread = 0.004, width = 0.01, length = 3.0, intensity = 0.7, streaks = 0.6, streakFreq = 4.0, core = 0.8, sway = null, pulse = osc(0.6, 1.2, i / 3.0))
        }, FOG.copy(density = 0.9), null),
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(standingWave(c.aspect * 0.08, c.aspect * 0.92, 0.34, 0.07, 6), waveSparks(c)) },
    ),
    wave(
        "wave-holo", "全息", MOOD_LOUD,
        rig(listOf(SHAFT.copy(spread = 0.3, width = 0.3, length = 1.3, softness = 0.8, intensity = 0.8, streaks = 0.3, core = 0.3, spectrum = 0.8, gobo = Gobo(GOBO_LATTICE, 24.0, 0.7, 0.15), sway = osc(0.1, 10.0, 0.0))),
            FOG.copy(density = 0.8), GLARE.copy(intensity = 0.6), wave = WaveSpec(WAVE_RINGS, 0.5, 0.5, 0.5, 8.0, 1.0, 0.15)),
        TYPO_VERTICAL, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(gridPanel(c.aspect * 0.3, 0.15, c.aspect * 0.4, 0.7, 6, 8, true, LStyle(alpha = 0.3)), waveSparks(c)) },
        region = rg(0.5, 0.5, 0.4, 0.62),
    ),
)

// ---- 叶脉 botany ----

private val botany = LumiereFamily("botany", motes = MOTES.copy(count = 220, driftY = -0.012), artGain = 1.7, starfall = STARFALL.copy(rain = 40))

private fun botanySparks(c: RigCtx) = scatteredSparks(c.aspect, 12, c.random, delay = 0.3)

/** 萌芽：参考图本图，全部手写。 */
private val botanySprout = LumiereProfile(
    kind = "botany-sprout",
    label = "萌芽",
    family = "botany",
    mood = MOOD_QUIET,
    light = {
        LightRig(
            listOf(
                BeamSpec(x = 0.5, y = -0.05, angle = PI / 2, spread = 0.075, width = 0.07, length = 1.2, softness = 0.7, intensity = 0.95, streaks = 0.5, streakFreq = 6.0, streakSpeed = 0.06, core = 0.7, sway = osc(0.008, 15.0, 0.2)),
                BeamSpec(x = 0.5, y = -0.05, angle = PI / 2, spread = 0.26, length = 0.75, softness = 0.95, intensity = 0.42, streaks = 0.85, streakFreq = 30.0, streakSpeed = 0.04, core = 0.3),
            ),
            FogSpec(0.9, 0.14, 2.0, -0.006, -0.03, 1.1, 0.025),
            GlareSpec(0.5, -0.01, 0.1, 0.9, 0.35),
        )
    },
    motes = MotesSpec(200, 0.004, 0.011, -0.003, -0.012, 0.018, 11.0, 0.55, 0.012, 1.2),
    front = MotesSpec(6, 0.05, 0.12, -0.004, -0.002, 0.01, 16.0, 0.2, 0.015, 0.25),
    lineArt = { c ->
        mergeArt(
            sprout(c.aspect * 0.5, 0.78, 0.22, alpha = 1.0),
            protractorHalo(c.aspect * 0.5, 0.02, 0.22, alpha = 0.35, delay = 0.2),
            viewfinderFrame(c.aspect, 0.07, 0.22, 0.93, 0.8, delay = 0.25, alpha = 0.22),
            scatteredSparks(c.aspect, 12, c.random, delay = 0.35, region = doubleArrayOf(0.2, 0.3, 0.8, 0.9)),
        )
    },
    region = rg(0.5, 0.44, 0.72, 0.6),
    heroSize = 0.08,
    typography = TYPO_VERTICAL,
    decay = dk(0.75, 1.2),
    burst = null,
    starfall = StarfallSpec(300, 3.6, 50, 0.16, 0.25, 0.85),
    echoSize = 0.28,
    artGain = 1.0,
    camera = CameraSpec(0.03, 0.0, 0.004),
)

internal val BOTANY_PROFILES = listOf(
    botanySprout,
    botany(
        "botany-veins", "叶脉", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = 0.15, y = -0.05, angle = 1.1, spread = 0.12, width = 0.12, length = 1.4, intensity = 0.9, streaks = 0.5, streakFreq = 6.0)),
            FOG.copy(density = 0.9), GLARE.copy(x = 0.15, y = -0.02, radius = 0.14, intensity = 0.8)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(bigLeaf(c.aspect * 0.52, 0.42, 0.62, -0.45), botanySparks(c)) },
        region = rg(0.5, 0.72, 0.72, 0.36),
    ),
    botany(
        "botany-canopy", "林冠", MOOD_LOUD,
        rig(listOf(0.25, 0.48, 0.7).mapIndexed { i, x ->
            SHAFT.copy(x = x, y = -0.05, angle = 1.45 + i * 0.1, spread = 0.08, width = 0.08, length = 1.3, softness = 0.6, intensity = 0.85, streaks = 0.5, streakFreq = 6.0, gobo = Gobo(GOBO_LEAVES, 9.0, 0.5, 0.14), sway = osc(0.03, 6.0 + i, i * 0.3))
        }, FOG.copy(density = 1.1, driftX = 0.008), null),
        TYPO_CROSSED, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(canopy(c.aspect, c.random), scatteredSparks(c.aspect, 16, c.random, delay = 0.3)) },
        motes = MOTES.copy(count = 300, driftX = 0.008, driftY = 0.006, swirl = 0.03),
        starfall = STARFALL.copy(rain = 90, rainSpread = 1.2),
    ),
    botany(
        "botany-fern", "蕨卷", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = 0.3, spread = 0.08, intensity = 0.85), FAN.copy(x = 0.3, intensity = 0.2))),
        TYPO_VERTICAL, dk(0.8, 1.2),
        lineArt = { c -> mergeArt(fernCurl(c.aspect * 0.28, 0.42, 0.16), botanySparks(c)) },
        region = rg(0.62, 0.5, 0.5, 0.62),
    ),
    botany(
        "botany-seed", "种子", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.04, width = 0.02, length = 1.2, intensity = 0.8, core = 0.9)), FOG.copy(density = 0.7, ambient = 0.02), GLARE.copy(intensity = 0.6)),
        TYPO_HORIZONTAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(seedRoots(c.aspect * 0.5, 0.7, c.random), scatteredSparks(c.aspect, 10, c.random, delay = 0.3)) },
        region = rg(0.5, 0.38, 0.72, 0.4),
    ),
    botany(
        "botany-bloom", "绽放", MOOD_LOUD,
        rig(List(6) { k ->
            SHAFT.copy(x = 0.5, y = 0.42, angle = k / 6.0 * PI * 2 + 0.26, spread = 0.12, width = 0.01, length = 0.6, softness = 0.7, intensity = 0.55, streaks = 0.5, streakFreq = 7.0, core = 0.4, reach = 0.45, sway = osc(0.05, 10.0, k / 6.0))
        }, FOG.copy(density = 0.9), GlareSpec(0.5, 0.42, 0.1, 1.2, 0.4)),
        TYPO_CROSSED, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(bloomArt(c.aspect * 0.5, 0.42, 0.2, 8), botanySparks(c)) },
        burst = BurstSpec(true, 0.5, 3, 1, 3.0, tint(1.0, 0.8, 0.7)),
    ),
    botany(
        "botany-vine", "藤旋", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = 0.72, spread = 0.07, intensity = 0.9), FAN.copy(x = 0.72, intensity = 0.2)), FOG, GLARE.copy(x = 0.72)),
        TYPO_VERTICAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(vine(c.aspect * 0.72, 1.02, 0.08, 0.05, 4.0), botanySparks(c)) },
        region = rg(0.36, 0.5, 0.5, 0.62),
    ),
    botany(
        "botany-chloro", "叶绿", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.2, width = 0.3, softness = 0.9, intensity = 0.6, core = 0.3)), FOG.copy(density = 0.7), null,
            CausticSpec(6.0, 0.12, 0.3, CausticFloor(0.5, 0.45, 0.2, 0.36, 0.35))),
        TYPO_CROSSED, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(cells(c.aspect * 0.5, 0.45, 0.36, c.random, 22), scatteredSparks(c.aspect, 8, c.random, delay = 0.3)) },
        region = rg(0.5, 0.5, 0.5, 0.5),
    ),
    botany(
        "botany-formula", "光合式", MOOD_NEUTRAL,
        rig(listOf(SHAFT, FAN)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                molecule(c.aspect * 0.24, 0.3, 0.06),
                molecule(c.aspect * 0.78, 0.74, 0.05, LStyle(delay = 0.2)),
                protractorHalo(c.aspect * 0.5, 0.03, 0.28, alpha = 0.5),
                botanySparks(c),
            )
        },
    ),
    botany(
        "botany-pollen", "花粉", MOOD_LOUD,
        rig(listOf(SHAFT.copy(x = 0.2, y = -0.05, angle = 1.15, spread = 0.14, width = 0.16, length = 1.5, intensity = 1.0, streaks = 0.5), FAN.copy(x = 0.2, angle = 1.15, intensity = 0.3)),
            FOG.copy(density = 1.0, driftX = 0.012, driftY = -0.01), GLARE.copy(x = 0.2, y = 0.0)),
        TYPO_HORIZONTAL, dk(1.2, 0.8),
        lineArt = { botanySparks(it) },
        motes = MotesSpec(360, 0.006, 0.022, 0.012, -0.006, 0.04, 10.0, 0.4, 0.02, 1.6),
    ),
)

// ---- 星象 astral ----

private val astral = LumiereFamily(
    "astral",
    starfall = STARFALL.copy(stars = 620, rain = 20, brightness = 1.1),
    motes = MOTES.copy(count = 160),
    artGain = 2.0,
)

private fun astralSparks(c: RigCtx) = scatteredSparks(c.aspect, 20, c.random, delay = 0.3)

private fun radial(cx: Double, cy: Double, r: Double, aspect: Double, count: Int, length: Double = 0.35, intensity: Double = 0.7) =
    List(count) { k ->
        val angle = k.toDouble() / count * PI * 2 + 0.3
        SHAFT.copy(
            x = cx + cos(angle) * r / aspect, y = cy + sin(angle) * r, angle = angle, spread = 0.14, width = 0.04, length = length, softness = 0.8,
            intensity = intensity, streaks = 0.7, streakFreq = 12.0, core = 0.3, sway = osc(0.04, 9.0 + k, k.toDouble() / count),
        )
    }

internal val ASTRAL_PROFILES = listOf(
    astral(
        "astral-eclipse", "日食", MOOD_LOUD,
        { c ->
            LightRig(
                radial(0.5, 0.34, 0.13, c.aspect, 6),
                FogSpec(0.8, 0.2, 2.4, 0.004, -0.01, 0.9, 0.02),
                GlareSpec(0.5 + 0.13 * cos(-0.8) / c.aspect, 0.34 + 0.13 * sin(-0.8), 0.05, 1.3, 0.9),
            )
        },
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(corona(c.aspect * 0.5, 0.34, 0.13, c.random), astralSparks(c)) },
        region = rg(0.5, 0.7, 0.72, 0.4),
        burst = BurstSpec(false, 0.35, 1, 0, 3.6, tint(1.0, 0.6, 0.45)),
    ),
    astral(
        "astral-orbit", "轨道", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.05, intensity = 0.45, reach = 0.4)), FOG.copy(density = 0.6, ambient = 0.015), GlareSpec(0.5, 0.42, 0.05, 1.0, 0.5)),
        TYPO_HORIZONTAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(orbits(c.aspect * 0.5, 0.42, listOf(0.12, 0.2, 0.3, 0.42), -0.18, 0.34, c.random), astralSparks(c)) },
        region = rg(0.5, 0.74, 0.72, 0.32),
    ),
    astral(
        "astral-trail", "星轨", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.72, spread = 0.04, intensity = 0.35)), FOG.copy(density = 0.5, ambient = 0.01), null),
        TYPO_VERTICAL, dk(0.5, 1.8),
        lineArt = { c -> starTrails(c.aspect * 0.72, 0.12, c.random, 60, 0.9) },
        region = rg(0.36, 0.54, 0.44, 0.6),
    ),
    astral(
        "astral-sextant", "六分仪", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = 0.85, y = -0.05, angle = 2.2, spread = 0.05, width = 0.03, length = 1.4, intensity = 0.9)), FOG.copy(density = 0.8), GLARE.copy(x = 0.85, y = -0.02)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(sextant(c.aspect * 0.4, 0.14, 0.32), astralSparks(c)) },
        region = rg(0.52, 0.66, 0.72, 0.4),
    ),
    astral(
        "astral-constellation", "星座", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(spread = 0.06, intensity = 0.4)), FOG.copy(density = 0.6, ambient = 0.015), GLARE.copy(intensity = 0.4)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                constellation(c.aspect, c.random, 8, doubleArrayOf(0.1, 0.1, 0.9, 0.42)),
                constellation(c.aspect, c.random, 5, doubleArrayOf(0.6, 0.62, 0.95, 0.9), LStyle(delay = 0.3)),
            )
        },
        region = rg(0.42, 0.66, 0.6, 0.4),
    ),
    astral(
        "astral-corona", "日冕", MOOD_LOUD,
        { c ->
            LightRig(
                radial(0.5, 0.12, 0.1, c.aspect, 6, length = 0.6, intensity = 0.9),
                FogSpec(1.0, 0.15, 2.4, 0.004, -0.02, 0.9, 0.03),
                GlareSpec(0.5, 0.12, 0.16, 1.3, 0.7),
            )
        },
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(corona(c.aspect * 0.5, 0.12, 0.1, c.random), astralSparks(c)) },
        region = rg(0.5, 0.62, 0.72, 0.46),
        burst = BurstSpec(false, 0.3, 2, 0, 3.4, tint(1.0, 0.65, 0.4)),
    ),
    astral(
        "astral-moon", "月光", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.82, y = 0.12, angle = 2.1, spread = 0.12, width = 0.08, length = 1.4, softness = 0.8, intensity = 0.75, tint = tint(0.72, 0.82, 1.0))),
            FOG.copy(density = 1.2, driftX = -0.01, driftY = 0.0, ambient = 0.035, warp = 1.3), GlareSpec(0.82, 0.12, 0.1, 0.8, 0.2)),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(crescent(c.aspect * 0.82, 0.12, 0.07), astralSparks(c)) },
        region = rg(0.38, 0.54, 0.5, 0.62),
    ),
    astral(
        "astral-nebula", "星云", MOOD_NEUTRAL,
        rig(listOf(
            SHAFT.copy(x = 0.4, y = 0.45, angle = -0.6, spread = 0.6, width = 0.1, length = 0.8, softness = 1.0, intensity = 0.5, streaks = 0.6, streakFreq = 3.0, core = 0.2, spectrum = 0.7, sway = osc(0.2, 20.0, 0.0)),
            SHAFT.copy(x = 0.6, y = 0.45, angle = 2.4, spread = 0.6, width = 0.1, length = 0.8, softness = 1.0, intensity = 0.4, streaks = 0.6, streakFreq = 3.0, core = 0.2, spectrum = 0.7, sway = osc(0.2, 23.0, 0.5)),
        ), FOG.copy(density = 1.4, ambient = 0.06, warp = 1.6, scale = 1.6, driftX = 0.006, driftY = 0.002), GlareSpec(0.5, 0.45, 0.08, 0.7, 0.2)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { astralSparks(it) },
    ),
    astral(
        "astral-armillary", "浑天", MOOD_NEUTRAL,
        rig(listOf(SHAFT, FAN.copy(intensity = 0.2))),
        TYPO_VERTICAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(armillary(c.aspect * 0.5, 0.42, 0.26), astralSparks(c)) },
        region = rg(0.5, 0.5, 0.5, 0.62),
    ),
    astral(
        "astral-meteor", "流星", MOOD_LOUD,
        rig(listOf(0, 1, 2).map { i ->
            SHAFT.copy(x = 0.95 - i * 0.2, y = -0.02 + i * 0.05, angle = 2.5, spread = 0.01, width = 0.006, length = 0.6, intensity = 0.9, streaks = 0.2, core = 0.8, reach = 0.5 + i * 0.1, pulse = osc(0.7, 2.2 + i * 0.7, i * 0.3), sway = null)
        }, FOG.copy(density = 0.7, ambient = 0.015), null),
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(meteors(c.aspect, c.random, 6), astralSparks(c)) },
        starfall = STARFALL.copy(stars = 620, rain = 60, rainSpeed = 0.6, rainSpread = 1.8, brightness = 1.2),
    ),
)

// ---- 追光 stage ----

private val stage = LumiereFamily("stage", motes = MOTES.copy(count = 200))

private val HAZE = FOG.copy(density = 1.25, tyndallBase = 0.08, scale = 2.0, driftX = 0.01, driftY = -0.015, warp = 1.1, ambient = 0.035)

private fun lamp(aspect: Double, ax: Double, ay: Double, bx: Double, by: Double) = SHAFT.copy(
    x = ax, y = ay, angle = atan2(by - ay, (bx - ax) * aspect), spread = 0.08, width = 0.03, length = 1.3, softness = 0.55,
    intensity = 1.0, streaks = 0.4, streakFreq = 6.0, core = 0.6, sway = null,
)

private fun stageRig(beams: List<BeamSpec>, glare: GlareSpec? = null, fog: FogSpec = HAZE) = LightRig(beams, fog, glare)

private fun lampsArt(c: RigCtx, beams: List<BeamSpec>) = mergeArt(
    *beams.mapIndexed { i, b -> lampHead(b.x * c.aspect, b.y, b.angle, 0.035, LStyle(delay = i * 0.05)) }.toTypedArray(),
    scatteredSparks(c.aspect, 10, c.random, delay = 0.3),
)

/** 带灯头线稿的光位：线稿按光束的位置画灯头。 */
private fun withLamps(build: (RigCtx) -> LightRig): Pair<(RigCtx) -> LightRig, (RigCtx) -> ArtSpec> =
    build to { c -> lampsArt(c, build(c).beams) }

private const val CX = 0.5
private const val CY = 0.56

private fun staged(
    kind: String, label: String, mood: Int, lamps: Pair<(RigCtx) -> LightRig, (RigCtx) -> ArtSpec>, typography: Int, decay: DecaySpec,
    region: RegionSpec? = null, burst: BurstSpec? = null,
) = stage(kind, label, mood, lamps.first, typography, decay, lineArt = lamps.second, region = region, burst = burst)

internal val STAGE_PROFILES = listOf(
    staged(
        "stage-spot", "独光", MOOD_NEUTRAL,
        withLamps { c -> stageRig(listOf(lamp(c.aspect, 0.14, 0.02, CX, CY).copy(sway = osc(0.02, 12.0, 0.0))), GlareSpec(0.14, 0.02, 0.08, 0.9, 0.5)) },
        TYPO_HORIZONTAL, dk(1.0, 1.0),
    ),
    staged(
        "stage-cross", "交叉", MOOD_LOUD,
        withLamps { c ->
            stageRig(listOf(
                lamp(c.aspect, 0.06, 0.02, CX, CY).copy(sway = osc(0.03, 9.0, 0.0)),
                lamp(c.aspect, 0.94, 0.02, CX, CY).copy(sway = osc(0.03, 9.0, 0.5)),
            ), GlareSpec(0.5, 0.56, 0.06, 0.6, 0.6))
        },
        TYPO_CROSSED, dk(1.3, 0.7), burst = BurstSpec(false, 0.3, 2, 1, 3.4, tint(1.0, 0.75, 0.5)),
    ),
    staged(
        "stage-search", "探照", MOOD_LOUD,
        withLamps {
            stageRig(listOf(0.15, 0.38, 0.62, 0.85).mapIndexed { i, x ->
                SHAFT.copy(x = x, y = 1.02, angle = -PI / 2, spread = 0.035, width = 0.03, length = 1.4, softness = 0.5, intensity = 0.8, streaks = 0.3, streakFreq = 5.0, core = 0.6, sway = osc(0.45, 7.0 + i * 1.3, i * 0.27))
            })
        },
        TYPO_HORIZONTAL, dk(1.3, 0.7), region = rg(0.5, 0.44, 0.72, 0.46),
    ),
    staged(
        "stage-footlight", "脚光", MOOD_QUIET,
        withLamps {
            stageRig(listOf(0.25, 0.5, 0.75).map { x ->
                SHAFT.copy(x = x, y = 1.03, angle = -PI / 2, spread = 0.22, width = 0.08, length = 0.7, softness = 0.9, intensity = 0.6, streaks = 0.4, streakFreq = 10.0, core = 0.3, tint = tint(1.0, 0.8, 0.6), sway = null)
            }, null, HAZE.copy(driftY = -0.03))
        },
        TYPO_VERTICAL, dk(0.6, 1.6), region = rg(0.5, 0.46, 0.5, 0.62),
    ),
    stage(
        "stage-backlight", "逆光", MOOD_NEUTRAL,
        {
            stageRig(List(6) { k ->
                SHAFT.copy(x = 0.5, y = 0.5, angle = k / 6.0 * PI * 2 + 0.5, spread = 0.12, width = 0.02, length = 0.8, softness = 0.7, intensity = 0.6, streaks = 0.6, streakFreq = 10.0, core = 0.4, sway = osc(0.05, 11.0, k / 6.0))
            }, GlareSpec(0.5, 0.5, 0.22, 1.2, 0.8))
        },
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c -> scatteredSparks(c.aspect, 18, c.random, delay = 0.3) },
        region = rg(0.5, 0.5, 0.72, 0.5),
    ),
    staged(
        "stage-pinspot", "针光", MOOD_QUIET,
        withLamps { c -> stageRig(listOf(lamp(c.aspect, 0.5, 0.02, CX, CY).copy(spread = 0.03, width = 0.01, intensity = 0.9, core = 0.9)), null, HAZE.copy(ambient = 0.015)) },
        TYPO_HORIZONTAL, dk(0.6, 1.6),
    ),
    staged(
        "stage-strobe", "频闪", MOOD_LOUD,
        withLamps { c ->
            stageRig(listOf(0.1, 0.36, 0.64, 0.9).mapIndexed { i, x ->
                lamp(c.aspect, x, 0.02, 0.5, 0.6).copy(spread = 0.08, intensity = 0.55, pulse = osc(0.95, 0.5, i * 0.25))
            }, GlareSpec(0.5, 0.02, 0.2, 0.6, 0.4))
        },
        TYPO_CROSSED, dk(1.4, 0.6), burst = BurstSpec(true, 0.5, 2, 0, 3.0, tint(1.0, 0.9, 0.8)),
    ),
    stage(
        "stage-curtain", "幕缝", MOOD_QUIET,
        { stageRig(listOf(SHAFT.copy(spread = 0.01, width = 0.04, length = 1.6, softness = 0.5, intensity = 0.9, streaks = 0.3, core = 0.7, sway = null)), GlareSpec(0.5, -0.02, 0.08, 0.8, 0.5), HAZE.copy(ambient = 0.02)) },
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(curtains(c.aspect, 0.06), scatteredSparks(c.aspect, 8, c.random, delay = 0.3, region = doubleArrayOf(0.3, 0.2, 0.7, 0.9))) },
        region = rg(0.5, 0.5, 0.3, 0.66),
    ),
    staged(
        "stage-laser", "激光", MOOD_LOUD,
        withLamps {
            stageRig(List(6) { k ->
                SHAFT.copy(x = 0.5, y = 1.02, angle = -PI / 2 + (k - 2.5) * 0.22, spread = 0.002, width = 0.004, length = 2.0, softness = 0.3, intensity = 1.2, streaks = 0.0, core = 0.9, sway = osc(0.25, 4.5, k * 0.08))
            }, GlareSpec(0.5, 1.0, 0.06, 1.0, 0.6), HAZE.copy(density = 1.4))
        },
        TYPO_HORIZONTAL, dk(1.3, 0.7), region = rg(0.5, 0.4, 0.72, 0.46),
    ),
    stage(
        "stage-projector", "放映", MOOD_NEUTRAL,
        {
            stageRig(listOf(SHAFT.copy(x = 0.12, y = 0.4, angle = 0.05, spread = 0.2, width = 0.02, length = 1.8, softness = 0.4, intensity = 1.0, streaks = 0.5, streakFreq = 9.0, core = 0.4, sway = null, pulse = osc(0.05, 0.12, 0.0))), GlareSpec(0.12, 0.4, 0.05, 1.0, 0.4))
        },
        TYPO_VERTICAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(projector(c.aspect * 0.12, 0.4, 0.1), scatteredSparks(c.aspect, 10, c.random, delay = 0.3)) },
        motes = MOTES.copy(count = 380, driftX = 0.004, swirl = 0.03, gain = 1.8),
        region = rg(0.62, 0.5, 0.44, 0.58),
    ),
)

// ---- 萤尘 motes ----

private val motesFamily = LumiereFamily(
    "motes",
    starfall = STARFALL.copy(rain = 30),
    lineArt = { c -> scatteredSparks(c.aspect, 10, c.random, delay = 0.3) },
)

internal val MOTES_PROFILES = listOf(
    motesFamily(
        "motes-dust", "浮尘", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.15, y = -0.05, angle = 1.05, spread = 0.1, width = 0.1, length = 1.5, intensity = 0.8, streaks = 0.4)), FOG.copy(density = 0.8, ambient = 0.015), null),
        TYPO_HORIZONTAL, dk(0.7, 1.4),
        motes = MOTES.copy(count = 420, sizeMin = 0.003, sizeMax = 0.012, driftX = 0.002, driftY = -0.004, swirl = 0.035, swirlPeriod = 14.0, gain = 1.6),
    ),
    motesFamily(
        "motes-firefly", "萤火", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.05, intensity = 0.15)), FOG.copy(density = 0.6, ambient = 0.02), null),
        TYPO_VERTICAL, dk(0.6, 1.6),
        motes = MOTES.copy(count = 90, sizeMin = 0.008, sizeMax = 0.022, driftX = 0.003, driftY = -0.003, swirl = 0.06, swirlPeriod = 11.0, twinkle = 0.9, ambient = 0.55, gain = 0.8),
        front = FRONT.copy(count = 14, ambient = 0.12, twinkle = 0.7),
        region = rg(0.5, 0.5, 0.5, 0.62),
    ),
    motesFamily(
        "motes-smoke", "烟缕", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = -0.05, y = 0.55, angle = -0.08, spread = 0.18, width = 0.3, length = 1.6, softness = 0.7, intensity = 0.42, streaks = 0.2, core = 0.3, sway = null)),
            FOG.copy(density = 1.5, tyndallBase = 0.05, scale = 1.8, warp = 1.8, driftX = 0.004, driftY = -0.06, ambient = 0.05), null),
        TYPO_CROSSED, dk(1.0, 1.0),
        motes = MOTES.copy(count = 140),
    ),
    motesFamily(
        "motes-embers", "飞烬", MOOD_LOUD,
        rig(listOf(SHAFT.copy(x = 0.5, y = 1.05, angle = -PI / 2, spread = 0.35, width = 0.3, length = 0.6, softness = 0.9, intensity = 0.8, streaks = 0.6, streakFreq = 8.0, core = 0.3, tint = tint(1.0, 0.55, 0.3), pulse = osc(0.2, 1.3, 0.0), sway = null)),
            FOG.copy(density = 1.1, driftY = -0.05), null),
        TYPO_HORIZONTAL, dk(1.4, 0.6),
        motes = MOTES.copy(count = 380, sizeMin = 0.003, sizeMax = 0.01, driftX = 0.004, driftY = -0.07, swirl = 0.03, swirlPeriod = 5.0, twinkle = 0.8, ambient = 0.1, gain = 1.8),
        region = rg(0.5, 0.44, 0.72, 0.46),
    ),
    motesFamily(
        "motes-snow", "光雪", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.2, width = 0.2, softness = 0.9, intensity = 0.5, core = 0.3)), FOG.copy(density = 0.8, driftY = 0.01), null),
        TYPO_VERTICAL, dk(0.6, 1.6),
        motes = MOTES.copy(count = 460, sizeMin = 0.003, sizeMax = 0.012, driftX = 0.003, driftY = 0.035, swirl = 0.02, swirlPeriod = 8.0, twinkle = 0.3, ambient = 0.15, gain = 1.0),
        region = rg(0.5, 0.5, 0.5, 0.62),
        starfall = STARFALL.copy(rain = 60, rainSpeed = 0.12, rainSpread = 1.8, brightness = 0.7),
    ),
    motesFamily(
        "motes-bokeh", "散景", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(intensity = 0.6)), FOG.copy(density = 0.8), null),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        motes = MOTES.copy(count = 120),
        front = FRONT.copy(count = 34, sizeMin = 0.06, sizeMax = 0.2, ambient = 0.1, gain = 0.5, twinkle = 0.3, driftX = 0.008),
    ),
    motesFamily(
        "motes-mist", "晨雾", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.7, y = 0.62, angle = -2.8, spread = 0.5, width = 0.3, length = 1.2, softness = 1.0, intensity = 0.55, streaks = 0.3, core = 0.2, sway = null)),
            FOG.copy(density = 1.5, tyndallBase = 0.1, scale = 1.2, warp = 0.6, driftX = 0.02, driftY = 0.0, ambient = 0.05), GlareSpec(0.7, 0.62, 0.16, 0.5, 0.08)),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(horizon(c.aspect, 0.64), scatteredSparks(c.aspect, 8, c.random, delay = 0.3, region = doubleArrayOf(0.05, 0.05, 0.95, 0.55))) },
        motes = MOTES.copy(count = 120, driftX = 0.01),
        region = rg(0.36, 0.42, 0.44, 0.5),
    ),
    motesFamily(
        "motes-swarm", "光群", MOOD_LOUD,
        rig(listOf(SHAFT.copy(intensity = 0.8), SHAFT.copy(spread = 0.3, length = 0.6, softness = 0.9, intensity = 0.25, streaks = 0.8, streakFreq = 24.0))),
        TYPO_CROSSED, dk(1.3, 0.7),
        motes = MOTES.copy(count = 460, sizeMin = 0.003, sizeMax = 0.012, driftX = 0.0, driftY = 0.0, swirl = 0.14, swirlPeriod = 6.0, twinkle = 0.6, ambient = 0.08, gain = 1.6),
    ),
    motesFamily(
        "motes-dissolve", "化尘", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(intensity = 0.7))),
        TYPO_CROSSED, dk(2.2, 0.3),
        motes = MOTES.copy(count = 380, driftY = -0.02, swirl = 0.04, gain = 1.5),
    ),
    motesFamily(
        "motes-aurora", "极光", MOOD_LOUD,
        rig(listOf(0.2, 0.4, 0.6, 0.8).mapIndexed { i, x ->
            SHAFT.copy(x = x, y = -0.1, angle = PI / 2 + 0.1, spread = 0.06, width = 0.16, length = 0.7, softness = 0.8, intensity = 0.7, streaks = 0.9, streakFreq = 30.0, streakSpeed = 0.3, core = 0.2, spectrum = 0.5, tint = tint(0.6, 1.0, 0.8), sway = osc(0.12, 8.0 + i * 1.7, i * 0.2))
        }, FOG.copy(density = 0.9, ambient = 0.03), null),
        TYPO_HORIZONTAL, dk(1.2, 0.8),
        region = rg(0.5, 0.62, 0.72, 0.4),
        starfall = STARFALL.copy(stars = 560, rain = 20),
    ),
)
