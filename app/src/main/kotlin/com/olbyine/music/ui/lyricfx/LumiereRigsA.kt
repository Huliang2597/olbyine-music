// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/rigs/{zenith,lattice,prism,caustic,optics}.ts
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot

// ---- 天光 zenith ----

private val zenith = LumiereFamily("zenith")

private val zenithShaftLight = rig(listOf(SHAFT, FAN, FAN.copy(spread = 0.55, length = 0.42, softness = 1.0, intensity = 0.16, streaks = 0.9, streakFreq = 40.0, streakSpeed = -0.03, core = 0.2, sway = null)))

internal val ZENITH_PROFILES = listOf(
    zenith("zenith-shaft", "天井", MOOD_NEUTRAL, zenithShaftLight, TYPO_CROSSED, dk(1.0, 1.0), starfall = STARFALL),
    zenith(
        "zenith-fan", "扇光", MOOD_LOUD,
        rig(listOf(-2, -1, 0, 1, 2).map { k ->
            SHAFT.copy(angle = DOWN + k * 0.24, spread = 0.035, width = 0.012, length = 0.9, intensity = 0.7 - abs(k) * 0.08, streaks = 0.4, streakFreq = 5.0, sway = osc(0.05, 11.0, k * 0.1))
        }),
        TYPO_HORIZONTAL, dk(1.2, 0.8), starfall = STARFALL.copy(rain = 110, rainSpread = 0.6),
    ),
    zenith(
        "zenith-halo", "圣环", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(spread = 0.07), FAN.copy(spread = 0.42, intensity = 0.24)), FOG, GLARE.copy(radius = 0.2, intensity = 1.2, streak = 0.7)),
        TYPO_VERTICAL, dk(0.8, 1.2),
        lineArt = { c ->
            mergeArt(
                protractorHalo(c.aspect * 0.5, 0.03, 0.42, alpha = 0.7, spokeStep = PI / 18),
                protractorHalo(c.aspect * 0.5, 0.03, 0.24, alpha = 0.4, delay = 0.2),
                scatteredSparks(c.aspect, 20, c.random, delay = 0.3),
            )
        },
        region = rg(0.5, 0.5, 0.72, 0.62), starfall = STARFALL,
    ),
    zenith(
        "zenith-drift", "游光", MOOD_QUIET,
        rig(listOf(SHAFT.copy(sway = osc(0.2, 9.0, 0.0), intensity = 0.85), FAN.copy(intensity = 0.2, sway = osc(0.2, 9.0, 0.0))), FOG.copy(density = 0.9)),
        TYPO_HORIZONTAL, dk(0.7, 1.4), camera = CameraSpec(0.02, 0.01, 0.0),
    ),
    zenith(
        "zenith-twin", "双柱", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = 0.33, spread = 0.06, sway = osc(0.06, 12.0, 0.0)), SHAFT.copy(x = 0.67, spread = 0.06, sway = osc(0.06, 12.0, 0.5))), FOG, null),
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                viewfinderFrame(c.aspect, 0.07, 0.21, 0.93, 0.8, alpha = 0.32),
                scatteredSparks(c.aspect, 18, c.random, delay = 0.2),
            )
        },
    ),
    zenith(
        "zenith-rain", "光雨", MOOD_LOUD,
        rig(listOf(0.18, 0.34, 0.5, 0.66, 0.82, 0.42).mapIndexed { i, x ->
            SHAFT.copy(x = x, spread = 0.012, width = 0.01, length = 1.1, intensity = 0.45, streaks = 0.7, streakFreq = 3.0, pulse = osc(0.35, 1.7 + i * 0.37, i * 0.21), sway = null)
        }, FOG.copy(driftY = 0.05), GLARE.copy(intensity = 0.5)),
        TYPO_VERTICAL, dk(1.3, 0.6), starfall = STARFALL.copy(rain = 220, rainSpeed = 0.45, rainSpread = 1.4, brightness = 1.1),
    ),
    zenith(
        "zenith-well", "光井", MOOD_QUIET,
        rig(listOf(SHAFT.copy(spread = 0.05, width = 0.02, length = 1.4, intensity = 0.8, core = 0.9)), FOG.copy(density = 0.7, ambient = 0.015), GLARE.copy(intensity = 0.6)),
        TYPO_HORIZONTAL, dk(0.6, 1.6),
        lineArt = { c ->
            ArtSpec(
                listOf(
                    LinePath(ellipsePts(c.aspect * 0.5, 0.8, 0.26, 0.05), 0.0018, 0.7, 0.1, 0.5),
                    LinePath(ellipsePts(c.aspect * 0.5, 0.8, 0.17, 0.032), 0.0012, 0.45, 0.2, 0.4, doubleArrayOf(0.004, 0.008)),
                ),
                listOf(LineNode(pt(c.aspect * 0.5, 0.8), 0.03, 0.3, 0.0)),
            )
        },
        motes = MOTES.copy(count = 160),
    ),
    zenith(
        "zenith-crown", "冠冕", MOOD_LOUD,
        { c -> zenithShaftLight(c).let { LightRig(it.beams, it.fog, GlareSpec(0.5, 0.0, 0.18, 1.3, 0.8), it.caustic, it.wave) } },
        TYPO_HORIZONTAL, dk(1.25, 0.7),
        burst = BurstSpec(false, 0.4, 1, 0, 4.0, tint(1.0, 0.6, 0.4)),
        starfall = StarfallSpec(520, 2.6, 120, 0.32, 0.5, 1.1),
        camera = CameraSpec(0.05, 0.0, -0.01),
    ),
    zenith(
        "zenith-descent", "垂降", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(reveal = 3.0), FAN.copy(reveal = 3.5))),
        TYPO_CROSSED, dk(1.0, 1.0), starfall = STARFALL.copy(rain = 40),
    ),
    zenith(
        "zenith-ember", "余烬", MOOD_QUIET,
        rig(listOf(
            SHAFT.copy(intensity = 0.45, tint = tint(1.0, 0.7, 0.5), pulse = osc(0.2, 5.0, 0.0)),
            FAN.copy(intensity = 0.12, tint = tint(1.0, 0.6, 0.4)),
        ), FOG.copy(density = 1.2, ambient = 0.04, driftY = -0.05), GLARE.copy(intensity = 0.4)),
        TYPO_VERTICAL, dk(1.4, 0.8),
        motes = MOTES.copy(count = 320, driftY = -0.035, swirl = 0.03, gain = 1.6, ambient = 0.04),
        region = rg(0.5, 0.5, 0.72, 0.62), camera = CameraSpec(0.02, 0.0, -0.012),
    ),
)

// ---- 窗隙 lattice ----

private val lattice = LumiereFamily("lattice", region = rg(0.56, 0.58, 0.66, 0.5), motes = MOTES.copy(driftX = 0.008, driftY = -0.006))

/** 从左上的窗斜射进来的宽光。 */
private val WINDOW_BEAM = SHAFT.copy(
    x = 0.1, y = 0.06, angle = 0.62, spread = 0.1, width = 0.34, length = 1.3, softness = 0.35,
    intensity = 1.0, streaks = 0.25, streakFreq = 4.0, core = 0.3, sway = osc(0.01, 17.0, 0.0),
)

private fun latticeSparks(c: RigCtx, region: DoubleArray = doubleArrayOf(0.3, 0.3, 0.95, 0.9)) =
    scatteredSparks(c.aspect, 14, c.random, delay = 0.3, region = region)

internal val LATTICE_PROFILES = listOf(
    lattice(
        "lattice-blinds", "百叶", MOOD_NEUTRAL,
        rig(listOf(WINDOW_BEAM.copy(gobo = Gobo(GOBO_BLINDS, 13.0, 0.52, 0.02))), FOG.copy(driftX = 0.012, driftY = -0.02), GLARE.copy(x = 0.1, y = 0.06, radius = 0.16, intensity = 0.8)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(blindsWindow(c.aspect * 0.03, 0.02, c.aspect * 0.16, 0.26, 9, alpha = 0.5), latticeSparks(c)) },
    ),
    lattice(
        "lattice-cross", "十字窗", MOOD_QUIET,
        rig(listOf(WINDOW_BEAM.copy(x = 0.9, angle = PI - 0.7, width = 0.3, intensity = 0.9, gobo = Gobo(GOBO_CROSS, 0.0, 0.16, 0.0))), FOG.copy(driftX = -0.008), GLARE.copy(x = 0.9, y = 0.06, radius = 0.14, intensity = 0.7)),
        TYPO_VERTICAL, dk(0.7, 1.4),
        lineArt = { c -> mergeArt(crossWindow(c.aspect * 0.8, 0.01, c.aspect * 0.16, 0.26), latticeSparks(c, doubleArrayOf(0.05, 0.3, 0.7, 0.9))) },
        region = rg(0.4, 0.52, 0.6, 0.62),
    ),
    lattice(
        "lattice-arch", "拱窗", MOOD_LOUD,
        rig(listOf(
            WINDOW_BEAM.copy(x = 0.14, y = -0.02, angle = 0.95, width = 0.14, spread = 0.06, length = 1.6, intensity = 1.3, streaks = 0.55, streakFreq = 8.0, core = 0.6),
            WINDOW_BEAM.copy(x = 0.14, y = -0.02, angle = 0.95, width = 0.3, spread = 0.2, length = 0.9, softness = 0.9, intensity = 0.3, streaks = 0.8, streakFreq = 22.0),
        ), FOG.copy(density = 1.1), GLARE.copy(x = 0.14, y = 0.0, radius = 0.18, intensity = 1.1, streak = 0.6)),
        TYPO_CROSSED, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(archWindow(c.aspect * 0.08, -0.06, c.aspect * 0.12, 0.32), latticeSparks(c)) },
        starfall = STARFALL.copy(rain = 90, rainSpread = 0.8),
    ),
    lattice(
        "lattice-rose", "玫瑰窗", MOOD_LOUD,
        rig(listOf(-2, -1, 0, 1, 2, 3).map { k ->
            SHAFT.copy(y = 0.08, angle = PI / 2 + (k - 0.5) * 0.2, spread = 0.035, width = 0.03, length = 1.0, intensity = 0.65 - abs(k - 0.5) * 0.06, streaks = 0.4, streakFreq = 5.0, sway = osc(0.015, 13.0, k * 0.1))
        }, FOG, GLARE.copy(y = 0.08, radius = 0.16, intensity = 1.1, streak = 0.5)),
        TYPO_HORIZONTAL, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(roseWindow(c.aspect * 0.5, 0.08, 0.12), scatteredSparks(c.aspect, 16, c.random, delay = 0.3)) },
        region = rg(0.5, 0.6, 0.72, 0.46), starfall = STARFALL,
    ),
    lattice(
        "lattice-slit", "门缝", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.1, y = 0.42, angle = 0.06, spread = 0.02, width = 0.012, length = 2.4, intensity = 1.0, streaks = 0.3, streakFreq = 3.0, core = 0.8, sway = osc(0.01, 15.0, 0.0))),
            FOG.copy(density = 0.8, ambient = 0.015), GLARE.copy(x = 0.1, y = 0.42, radius = 0.08, intensity = 0.8, streak = 0.9)),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(doorSlit(c.aspect * 0.1, 0.08, 0.86, 0.012), scatteredSparks(c.aspect, 10, c.random, delay = 0.3, region = doubleArrayOf(0.2, 0.2, 0.95, 0.9))) },
        region = rg(0.55, 0.5, 0.6, 0.64),
    ),
    lattice(
        "lattice-shoji", "障子", MOOD_QUIET,
        rig(listOf(WINDOW_BEAM.copy(x = 0.12, y = 0.1, angle = 0.4, width = 0.5, spread = 0.18, softness = 0.95, intensity = 0.7, streaks = 0.1, core = 0.2, gobo = Gobo(GOBO_BLINDS, 10.0, 0.86, 0.0))),
            FOG.copy(density = 0.7, tyndallBase = 0.25), null),
        TYPO_HORIZONTAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(gridPanel(c.aspect * 0.02, 0.06, c.aspect * 0.18, 0.4, 3, 5), scatteredSparks(c.aspect, 10, c.random, delay = 0.3)) },
    ),
    lattice(
        "lattice-grille", "格栅", MOOD_NEUTRAL,
        rig(listOf(WINDOW_BEAM.copy(width = 0.4, spread = 0.12, intensity = 1.0, gobo = Gobo(GOBO_LATTICE, 9.0, 0.62, 0.04))), FOG.copy(driftX = 0.01), GLARE.copy(x = 0.1, y = 0.06, radius = 0.14, intensity = 0.7)),
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(gridPanel(c.aspect * 0.02, 0.02, c.aspect * 0.16, 0.26, 4, 4, true), latticeSparks(c)) },
    ),
    lattice(
        "lattice-sweep", "扫窗", MOOD_NEUTRAL,
        rig(listOf(WINDOW_BEAM.copy(angle = 0.75, width = 0.3, intensity = 1.0, sway = osc(0.32, 10.0, 0.0), gobo = Gobo(GOBO_BLINDS, 11.0, 0.55, 0.05))), FOG.copy(driftX = 0.01), GLARE.copy(x = 0.1, y = 0.06, radius = 0.14, intensity = 0.7)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(blindsWindow(c.aspect * 0.03, 0.02, c.aspect * 0.16, 0.26, 8, alpha = 0.45), latticeSparks(c)) },
        camera = CameraSpec(0.02, 0.012, 0.0),
    ),
    lattice(
        "lattice-komorebi", "叶隙", MOOD_QUIET,
        rig(listOf(
            SHAFT.copy(x = 0.35, y = -0.05, angle = 1.35, spread = 0.2, width = 0.2, length = 1.3, softness = 0.7, intensity = 1.0, streaks = 0.2, core = 0.3, gobo = Gobo(GOBO_LEAVES, 7.0, 0.52, 0.12), sway = osc(0.03, 7.0, 0.0)),
            SHAFT.copy(x = 0.72, y = -0.05, angle = 1.8, spread = 0.14, width = 0.12, length = 1.1, softness = 0.7, intensity = 0.7, streaks = 0.2, core = 0.3, gobo = Gobo(GOBO_LEAVES, 8.0, 0.55, 0.1), sway = osc(0.03, 8.0, 0.4)),
        ), FOG.copy(density = 0.9, driftX = 0.01), null),
        TYPO_VERTICAL, dk(0.8, 1.2),
        lineArt = { c -> mergeArt(canopy(c.aspect, c.random), scatteredSparks(c.aspect, 12, c.random, delay = 0.3)) },
        motes = MOTES.copy(count = 220, driftX = 0.01, driftY = 0.004, swirl = 0.03),
        region = rg(0.5, 0.54, 0.72, 0.6),
    ),
    lattice(
        "lattice-nave", "殿堂", MOOD_LOUD,
        rig(listOf(0.12, 0.34, 0.56, 0.78).mapIndexed { i, x ->
            WINDOW_BEAM.copy(x = x, y = -0.02, angle = 1.1, width = 0.06, spread = 0.05, length = 1.5, softness = 0.5, intensity = 0.75, streaks = 0.5, streakFreq = 6.0, core = 0.5, sway = osc(0.008, 19.0, i * 0.2))
        }, FOG.copy(density = 1.2, driftX = 0.006, driftY = -0.03), GLARE.copy(x = 0.45, y = 0.0, radius = 0.25, intensity = 0.6, streak = 0.3)),
        TYPO_CROSSED, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(tallWindows(c.aspect * 0.05, c.aspect * 0.95, -0.08, 0.26, 4), scatteredSparks(c.aspect, 18, c.random, delay = 0.3)) },
        starfall = STARFALL.copy(rain = 80, rainSpread = 1.2),
    ),
)

// ---- 棱镜 prism ----

private val prism = LumiereFamily("prism", starfall = STARFALL.copy(rain = 50))

private fun prismSparks(c: RigCtx) = scatteredSparks(c.aspect, 16, c.random, delay = 0.3)

/** 一道光谱色的细光束（谱线、合光用）。 */
private fun tinted(t: DoubleArray) = SHAFT.copy(spread = 0.012, width = 0.012, length = 1.4, intensity = 0.7, streaks = 0.2, streakFreq = 3.0, core = 0.7, sway = null, tint = t)

internal val PRISM_PROFILES = listOf(
    prism(
        "prism-split", "分光", MOOD_LOUD,
        rig(listOf(
            SHAFT.copy(x = -0.02, y = 0.36, angle = 0.08, spread = 0.01, width = 0.02, length = 3.0, intensity = 0.9, streaks = 0.2, sway = null, reach = 0.78),
            SHAFT.copy(x = 0.42, y = 0.4, angle = 0.3, spread = 0.2, width = 0.02, length = 1.1, softness = 0.4, intensity = 1.1, streaks = 0.35, streakFreq = 9.0, core = 0.2, spectrum = 1.0, sway = osc(0.03, 11.0, 0.0)),
        ), FOG.copy(density = 0.9), GLARE.copy(x = 0.42, y = 0.4, radius = 0.06, intensity = 1.0, streak = 0.3)),
        TYPO_HORIZONTAL, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(prismTriangle(c.aspect * 0.42, 0.42, 0.2, alpha = 0.8), prismSparks(c)) },
        region = rg(0.62, 0.66, 0.6, 0.44),
        burst = BurstSpec(false, 0.3, 2, 1, 3.4, tint(0.8, 0.9, 1.0)),
    ),
    prism(
        "prism-band", "光谱带", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = -0.05, y = 0.4, angle = 0.12, spread = 0.05, width = 0.16, length = 2.5, softness = 0.4, intensity = 0.9, streaks = 0.25, streakFreq = 6.0, core = 0.3, spectrum = 1.0, sway = osc(0.02, 14.0, 0.0))), FOG.copy(density = 0.8), null),
        TYPO_HORIZONTAL, dk(1.0, 1.0), region = rg(0.5, 0.56, 0.72, 0.46),
    ),
    prism(
        "prism-fringe", "虹边", MOOD_QUIET,
        rig(listOf(
            SHAFT.copy(spread = 0.1, softness = 0.3, spectrum = 0.35, intensity = 0.9),
            SHAFT.copy(spread = 0.3, length = 0.6, softness = 0.9, intensity = 0.25, streaks = 0.8, streakFreq = 24.0, core = 0.4, spectrum = 0.5),
        )),
        TYPO_VERTICAL, dk(0.7, 1.4), lineArt = { standardArt(it) }, region = rg(0.5, 0.5, 0.72, 0.62),
    ),
    prism(
        "prism-shard", "碎晶", MOOD_LOUD,
        { c ->
            LightRig(
                List(5) { i ->
                    val x = 0.15 + c.random() * 0.7
                    val y = 0.15 + c.random() * 0.5
                    val angle = c.random() * PI * 2
                    val reach = 0.5 + c.random() * 0.3
                    val phase = c.random()
                    SHAFT.copy(x = x, y = y, angle = angle, spread = 0.12, width = 0.01, length = 0.5, softness = 0.5, intensity = 0.8, streaks = 0.3, streakFreq = 6.0, core = 0.3, spectrum = 1.0, reach = reach, sway = osc(0.1, 9.0 + i, phase))
                },
                FogSpec(0.9, 0.12, 2.4, 0.008, -0.03, 0.9, 0.03),
                null,
            )
        },
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(shards(c.aspect, c.random, 8), scatteredSparks(c.aspect, 18, c.random, delay = 0.3)) },
        burst = BurstSpec(true, 0.4, 3, 0, 3.0, tint(0.85, 0.9, 1.0)),
    ),
    prism(
        "prism-lines", "谱线", MOOD_QUIET,
        rig(listOf(
            tinted(tint(1.0, 0.35, 0.3)).copy(x = 0.22, y = -0.05, angle = PI / 2),
            tinted(tint(1.0, 0.8, 0.3)).copy(x = 0.36, y = -0.05, angle = PI / 2, intensity = 0.5),
            tinted(tint(0.5, 1.0, 0.5)).copy(x = 0.47, y = -0.05, angle = PI / 2, intensity = 0.8),
            tinted(tint(0.4, 0.8, 1.0)).copy(x = 0.61, y = -0.05, angle = PI / 2, intensity = 0.6),
            tinted(tint(0.6, 0.45, 1.0)).copy(x = 0.78, y = -0.05, angle = PI / 2, intensity = 0.45),
        ), FOG.copy(density = 0.7, ambient = 0.015), null),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(spectrumLines(c.aspect * 0.12, c.aspect * 0.88, 0.84, 0.16, c.random, 18), scatteredSparks(c.aspect, 10, c.random, delay = 0.3)) },
        region = rg(0.5, 0.48, 0.72, 0.6),
    ),
    prism(
        "prism-merge", "合光", MOOD_NEUTRAL,
        rig(listOf(
            tinted(tint(1.0, 0.35, 0.3)).copy(x = -0.02, y = 0.18, angle = 0.47, reach = 0.72, intensity = 0.8),
            tinted(tint(0.45, 1.0, 0.45)).copy(x = -0.02, y = 0.4, angle = 0.1, reach = 0.62, intensity = 0.8),
            tinted(tint(0.4, 0.6, 1.0)).copy(x = -0.02, y = 0.66, angle = -0.29, reach = 0.68, intensity = 0.8),
            SHAFT.copy(x = 0.36, y = 0.46, angle = 0.02, spread = 0.02, width = 0.02, length = 2.0, intensity = 1.1, streaks = 0.2, streakFreq = 3.0, core = 0.7, sway = null),
        ), FOG.copy(density = 0.9), GLARE.copy(x = 0.36, y = 0.46, radius = 0.06, intensity = 1.1, streak = 0.5)),
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(prismTriangle(c.aspect * 0.34, 0.46, 0.12, alpha = 0.6), prismSparks(c)) },
    ),
    prism(
        "prism-cube", "分束", MOOD_NEUTRAL,
        { c ->
            rig(listOf(
                SHAFT.copy(x = -0.02, y = 0.34, angle = 0.0, spread = 0.01, width = 0.03, length = 3.0, intensity = 0.9, streaks = 0.2, sway = null, reach = (0.42 + 0.02) * c.aspect),
                SHAFT.copy(x = 0.42, y = 0.34, angle = 0.0, spread = 0.01, width = 0.03, length = 3.0, intensity = 0.7, streaks = 0.2, sway = null, spectrum = 0.3),
                SHAFT.copy(x = 0.42, y = 0.34, angle = PI / 2, spread = 0.01, width = 0.03, length = 3.0, intensity = 0.6, streaks = 0.2, sway = null, spectrum = 0.3),
            ), FOG.copy(density = 0.9), GLARE.copy(x = 0.42, y = 0.34, radius = 0.05, intensity = 0.9, streak = 0.4))(c)
        },
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(cubeSplitter(c.aspect * 0.42, 0.34, 0.08), scatteredSparks(c.aspect, 12, c.random, delay = 0.3)) },
        region = rg(0.6, 0.62, 0.6, 0.44),
    ),
    prism(
        "prism-wheel", "虹扇", MOOD_LOUD,
        rig(listOf(0, 1, 2).map { k ->
            SHAFT.copy(x = 0.5, y = 0.08, angle = PI / 2 + (k - 1) * 0.7, spread = 0.18, width = 0.01, length = 1.1, softness = 0.4, intensity = 0.8, streaks = 0.3, streakFreq = 8.0, core = 0.2, spectrum = 1.0, sway = osc(0.5, 16.0, k / 3.0))
        }, FOG.copy(density = 0.9), GLARE.copy(y = 0.08, radius = 0.1, intensity = 1.1, streak = 0.4)),
        TYPO_CROSSED, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(prismTriangle(c.aspect * 0.5, 0.1, 0.1, alpha = 0.6), prismSparks(c)) },
    ),
    prism(
        "prism-droplet", "虹霓", MOOD_QUIET,
        rig(listOf(SHAFT.copy(x = 0.5, y = 1.2, angle = -PI / 2, spread = 0.55, width = 0.1, length = 1.1, softness = 0.25, intensity = 0.55, streaks = 0.1, core = 0.0, spectrum = 1.0, sway = null)), FOG.copy(density = 0.7, driftY = 0.02), null),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(rainbowArcs(c.aspect * 0.5, 1.02, 0.62), scatteredSparks(c.aspect, 12, c.random, delay = 0.3)) },
        starfall = STARFALL.copy(rain = 160, rainSpeed = 0.5, rainSpread = 1.6, brightness = 0.8),
        region = rg(0.5, 0.46, 0.72, 0.6),
    ),
    prism(
        "prism-sweep", "扫谱", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = 0.5, y = -0.1, angle = PI / 2, spread = 0.08, width = 0.1, length = 1.4, softness = 0.4, intensity = 0.95, streaks = 0.2, core = 0.3, spectrum = 1.0, sway = osc(0.35, 8.0, 0.0))), FOG.copy(density = 0.9), GLARE.copy(y = -0.05, intensity = 0.6)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
    ),
)

// ---- 焦散 caustic ----

private val caustic = LumiereFamily("caustic", motes = MOTES.copy(driftY = -0.004, swirl = 0.03, swirlPeriod = 12.0), region = rg(0.5, 0.46, 0.72, 0.46))

private fun causticSparks(c: RigCtx, count: Int = 10) = scatteredSparks(c.aspect, count, c.random, delay = 0.3)

private val SOFT_TOP = SHAFT.copy(spread = 0.22, width = 0.2, length = 1.4, softness = 0.8, intensity = 0.8, streaks = 0.3, core = 0.3)

private fun floor(cx: Double, cy: Double, rx: Double, ry: Double, strength: Double) = CausticFloor(cx, cy, rx, ry, strength)

internal val CAUSTIC_PROFILES = listOf(
    caustic(
        "caustic-pool", "池底", MOOD_QUIET,
        rig(listOf(SOFT_TOP), FOG.copy(density = 0.8, driftY = -0.015, ambient = 0.02), GLARE.copy(intensity = 0.6), CausticSpec(floor = floor(0.5, 0.82, 0.42, 0.14, 0.7))),
        TYPO_HORIZONTAL, dk(0.7, 1.4),
        lineArt = { c -> ArtSpec(listOf(LinePath(ellipsePts(c.aspect * 0.5, 0.82, c.aspect * 0.42, 0.14), 0.0014, 0.4, 0.1, 0.6)), causticSparks(c).nodes) },
    ),
    caustic(
        "caustic-cup", "杯影", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = -0.05, y = 0.3, angle = 0.35, spread = 0.08, width = 0.18, length = 1.6, softness = 0.5, intensity = 0.9, streaks = 0.3, core = 0.4, sway = null)),
            FOG.copy(density = 0.8), null, CausticSpec(3.2, 0.25, 0.3, floor(0.36, 0.8, 0.14, 0.07, 1.1))),
        TYPO_VERTICAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(glassCup(c.aspect * 0.24, 0.52, 0.1, 0.2), causticSparks(c)) },
        region = rg(0.62, 0.48, 0.56, 0.64),
    ),
    caustic(
        "caustic-ripple", "涟漪", MOOD_NEUTRAL,
        rig(listOf(SOFT_TOP.copy(intensity = 0.75)), FOG.copy(density = 0.8), GLARE.copy(intensity = 0.5), CausticSpec(3.0, 0.5, 0.6, floor(0.5, 0.8, 0.34, 0.1, 0.5))),
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(ripples(c.aspect * 0.5, 0.8, 0.34, 5), causticSparks(c)) },
    ),
    caustic(
        "caustic-surface", "水面", MOOD_LOUD,
        rig(listOf(0.2, 0.42, 0.6, 0.8).mapIndexed { i, x ->
            SHAFT.copy(x = x, y = 0.1, angle = 1.35 + i * 0.06, spread = 0.04, width = 0.05, length = 1.2, softness = 0.6, intensity = 0.7, streaks = 0.5, streakFreq = 6.0, core = 0.5, sway = osc(0.05, 6.0 + i, i * 0.2))
        }, FOG.copy(density = 1.1, driftY = -0.02), null, CausticSpec(2.6, 0.6, 0.9, floor(0.5, 0.06, 0.6, 0.07, 0.9))),
        TYPO_HORIZONTAL, dk(1.2, 0.8),
        lineArt = { c -> mergeArt(waterline(c.aspect, 0.1, 0.012, 7.0), causticSparks(c, 14)) },
        motes = MOTES.copy(count = 300, driftY = -0.02, swirl = 0.03),
        region = rg(0.5, 0.58, 0.72, 0.46),
    ),
    caustic(
        "caustic-ring", "戒光", MOOD_QUIET,
        rig(listOf(SOFT_TOP.copy(spread = 0.14, width = 0.1, intensity = 0.7)), FOG.copy(density = 0.7), GLARE.copy(intensity = 0.5), CausticSpec(4.0, 0.2, 0.2, floor(0.5, 0.5, 0.2, 0.36, 0.6))),
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c ->
            mergeArt(
                ArtSpec(listOf(circlePath(c.aspect * 0.5, 0.5, 0.36, LStyle(0.0024, 0.6)), circlePath(c.aspect * 0.5, 0.5, 0.32, LStyle(0.0009, 0.3, 0.1))), emptyList()),
                causticSparks(c),
            )
        },
        region = rg(0.5, 0.5, 0.4, 0.62),
    ),
    caustic(
        "caustic-burn", "聚点", MOOD_LOUD,
        rig(listOf(
            SHAFT.copy(x = 0.5, y = 0.2, angle = PI / 2, spread = -0.22, width = 0.2, length = 1.4, softness = 0.5, intensity = 1.2, streaks = 0.3, streakFreq = 5.0, core = 0.6, sway = osc(0.02, 9.0, 0.0)),
            SHAFT.copy(x = 0.5, y = -0.1, angle = PI / 2, spread = 0.03, width = 0.22, length = 1.0, intensity = 0.4, streaks = 0.4, reach = 0.3, sway = null),
        ), FOG.copy(density = 1.0), GlareSpec(0.5, 0.65, 0.05, 1.1, 0.8)),
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(magnifier(c.aspect * 0.5, 0.2, 0.1), causticSparks(c, 12)) },
        region = rg(0.5, 0.66, 0.72, 0.4),
        burst = BurstSpec(false, 0.35, 1, 0, 3.6, tint(1.0, 0.7, 0.45)),
    ),
    caustic(
        "caustic-shimmer", "粼粼", MOOD_NEUTRAL,
        rig(listOf(SHAFT.copy(x = -0.05, y = 0.5, angle = 0.02, spread = 0.06, width = 0.5, length = 2.4, softness = 0.4, intensity = 0.8, streaks = 0.2, core = 0.2, gobo = Gobo(GOBO_BLINDS, 18.0, 0.35, 0.3), sway = null)),
            FOG.copy(density = 0.8), null, CausticSpec(1.4, 0.8, 0.6)),
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(waterline(c.aspect, 0.86, 0.008, 9.0), causticSparks(c)) },
        region = rg(0.5, 0.5, 0.72, 0.5),
    ),
    caustic(
        "caustic-crystal", "晶影", MOOD_NEUTRAL,
        rig(listOf(0, 1, 2, 3, 4).map { k ->
            SHAFT.copy(x = 0.5, y = 0.26, angle = PI / 2 + (k - 2) * 0.45, spread = 0.05, width = 0.01, length = 0.8, softness = 0.5, intensity = 0.6, streaks = 0.3, core = 0.4, spectrum = 0.7, sway = osc(0.05, 12.0, k * 0.15))
        }, FOG.copy(density = 0.9), GLARE.copy(x = 0.5, y = 0.26, radius = 0.07, intensity = 1.0, streak = 0.5), CausticSpec(3.4, 0.2, 0.4, floor(0.5, 0.8, 0.3, 0.09, 0.5))),
        TYPO_CROSSED, dk(1.0, 1.0),
        lineArt = { c -> mergeArt(crystal(c.aspect * 0.5, 0.26, 0.05), causticSparks(c, 14)) },
        region = rg(0.5, 0.58, 0.72, 0.44),
    ),
    caustic(
        "caustic-drift", "漂流", MOOD_QUIET,
        rig(listOf(SOFT_TOP.copy(spread = 0.4, width = 0.4, intensity = 1.0, softness = 0.95)), FOG.copy(density = 0.8, driftX = 0.004, driftY = 0.0, ambient = 0.03), GLARE.copy(intensity = 0.5),
            CausticSpec(1.0, 0.08, 0.8, floor(0.5, 0.5, 0.5, 0.4, 0.4))),
        TYPO_VERTICAL, dk(0.5, 1.8),
        lineArt = { c -> causticSparks(c, 8) },
        region = rg(0.5, 0.5, 0.72, 0.62),
    ),
    caustic(
        "caustic-storm", "骤光", MOOD_LOUD,
        rig(listOf(SOFT_TOP.copy(intensity = 1.0, pulse = osc(0.35, 0.9, 0.0))), FOG.copy(density = 1.1), GLARE.copy(intensity = 0.8), CausticSpec(3.0, 1.3, 1.0, floor(0.5, 0.82, 0.5, 0.14, 0.8))),
        TYPO_HORIZONTAL, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(ripples(c.aspect * 0.5, 0.82, 0.5, 4), causticSparks(c, 14)) },
    ),
)

// ---- 光路 optics ----

private val optics = LumiereFamily("optics", region = rg(0.5, 0.74, 0.72, 0.3), heroSize = 0.075, motes = MOTES.copy(count = 180))

/** 从 a 射向 b 的一道光线（画面比例坐标）；open 时不收住。 */
private fun ray(aspect: Double, ax: Double, ay: Double, bx: Double, by: Double, open: Boolean = false): BeamSpec {
    val dx = (bx - ax) * aspect
    val dy = by - ay
    return BeamSpec(
        x = ax, y = ay, angle = atan2(dy, dx), spread = 0.004, width = 0.008, length = 3.0, softness = 0.6,
        intensity = 0.9, streaks = 0.1, streakFreq = 3.0, streakSpeed = 0.05, core = 0.8,
        reach = if (open) 0.0 else hypot(dx, dy) + 0.02,
    )
}

private fun rayArt(aspect: Double, points: List<Pair<Double, Double>>, delay: Double = 0.2) =
    rayPath(points.map { (x, y) -> pt(x * aspect, y) }, LStyle(delay = delay))

private fun opticsRig(beams: List<BeamSpec>, glare: GlareSpec? = null) =
    LightRig(beams, FOG.copy(density = 0.9, tyndallBase = 0.2, ambient = 0.02), glare)

private fun opticsSparks(c: RigCtx) = scatteredSparks(c.aspect, 10, c.random, delay = 0.3, region = doubleArrayOf(0.05, 0.05, 0.95, 0.6))

private const val AXIS = 0.4

internal val OPTICS_PROFILES = listOf(
    optics(
        "optics-convex", "会聚", MOOD_NEUTRAL,
        { c ->
            opticsRig(listOf(0.3, 0.4, 0.5).flatMap { y -> listOf(ray(c.aspect, -0.02, y, 0.42, y), ray(c.aspect, 0.42, y, 0.7, AXIS, true)) }, GlareSpec(0.7, AXIS, 0.05, 0.9, 0.6))
        },
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                lens(c.aspect * 0.42, AXIS, 0.3, true, c.aspect),
                *listOf(0.3, 0.4, 0.5).mapIndexed { i, y -> rayArt(c.aspect, listOf(0.02 to y, 0.42 to y, 0.7 to AXIS, 0.92 to AXIS + (AXIS - y) * 0.8), 0.2 + i * 0.08) }.toTypedArray(),
                focusMark(c.aspect * 0.7, AXIS, LStyle(delay = 0.5)),
                opticsSparks(c),
            )
        },
    ),
    optics(
        "optics-concave", "发散", MOOD_QUIET,
        { c ->
            opticsRig(listOf(0.32, 0.4, 0.48).flatMap { y ->
                listOf(
                    ray(c.aspect, -0.02, y, 0.42, y).copy(intensity = 0.7),
                    ray(c.aspect, 0.42, y, 0.42 + (0.42 - 0.26), y + (y - AXIS) * 1.6, true).copy(intensity = 0.7, spread = 0.01),
                )
            })
        },
        TYPO_VERTICAL, dk(0.7, 1.4),
        lineArt = { c ->
            mergeArt(
                lens(c.aspect * 0.42, AXIS, 0.28, false, c.aspect),
                *listOf(0.32, 0.48).mapIndexed { i, y ->
                    mergeArt(
                        rayArt(c.aspect, listOf(0.02 to y, 0.42 to y, 0.62 to y + (y - AXIS) * 2.2), 0.2 + i * 0.1),
                        ArtSpec(listOf(segment(pt(c.aspect * 0.42, y), pt(c.aspect * 0.26, AXIS), LStyle(0.0009, 0.35, 0.5, dash = doubleArrayOf(0.005, 0.006)))), emptyList()),
                    )
                }.toTypedArray(),
                focusMark(c.aspect * 0.26, AXIS, LStyle(delay = 0.6)),
                opticsSparks(c),
            )
        },
        region = rg(0.72, 0.56, 0.4, 0.72),
    ),
    optics(
        "optics-mirror", "反射", MOOD_QUIET,
        { c ->
            opticsRig(listOf(
                ray(c.aspect, 0.12, 0.08, 0.5, 0.6).copy(width = 0.02, intensity = 1.0),
                ray(c.aspect, 0.5, 0.6, 0.88, 0.08, true).copy(width = 0.02, intensity = 0.8),
            ), GlareSpec(0.5, 0.6, 0.05, 0.8, 0.7))
        },
        TYPO_CROSSED, dk(0.7, 1.4),
        lineArt = { c -> mergeArt(mirror(c.aspect * 0.5, 0.6, 0.6, 0.0), rayArt(c.aspect, listOf(0.12 to 0.08, 0.5 to 0.6, 0.88 to 0.08)), opticsSparks(c)) },
        region = rg(0.5, 0.34, 0.5, 0.36), heroSize = 0.07,
    ),
    optics(
        "optics-refract", "折射", MOOD_NEUTRAL,
        { c ->
            opticsRig(listOf(
                ray(c.aspect, 0.18, 0.05, 0.46, 0.5).copy(width = 0.02, intensity = 1.0),
                ray(c.aspect, 0.46, 0.5, 0.58, 1.05, true).copy(width = 0.02, intensity = 0.8),
                ray(c.aspect, 0.46, 0.5, 0.74, 0.05, true).copy(width = 0.01, intensity = 0.3),
            ), GlareSpec(0.46, 0.5, 0.05, 0.8, 0.8))
        },
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                interfaceLine(c.aspect, 0.5),
                rayArt(c.aspect, listOf(0.18 to 0.05, 0.46 to 0.5, 0.58 to 0.98)),
                ArtSpec(listOf(segment(pt(c.aspect * 0.46, 0.18), pt(c.aspect * 0.46, 0.82), LStyle(0.0009, 0.35, 0.4, dash = doubleArrayOf(0.006, 0.006)))), emptyList()),
                opticsSparks(c),
            )
        },
        region = rg(0.72, 0.3, 0.44, 0.3), heroSize = 0.07,
    ),
    optics(
        "optics-bench", "光具座", MOOD_NEUTRAL,
        { c ->
            opticsRig(listOf(
                ray(c.aspect, -0.02, AXIS, 0.3, AXIS).copy(width = 0.05, spread = 0.01, intensity = 0.8),
                ray(c.aspect, 0.3, AXIS, 0.5, AXIS).copy(width = 0.05, intensity = 0.9, spread = -0.06),
                ray(c.aspect, 0.5, AXIS, 0.7, AXIS).copy(width = 0.02, intensity = 0.9, spread = 0.06),
                ray(c.aspect, 0.7, AXIS, 1.02, AXIS, true).copy(width = 0.05, intensity = 0.7),
            ), GlareSpec(0.5, AXIS, 0.04, 0.7, 0.6))
        },
        TYPO_HORIZONTAL, dk(1.0, 1.0),
        lineArt = { c ->
            mergeArt(
                *listOf(0.3, 0.5, 0.7).mapIndexed { i, x -> lens(c.aspect * x, AXIS, 0.16 + (i % 2) * 0.04, i != 1, c.aspect, LStyle(delay = i * 0.1)) }.toTypedArray(),
                ruler(c.aspect * 0.06, c.aspect * 0.94, 0.58, 40, LStyle(delay = 0.3)),
                opticsSparks(c),
            )
        },
    ),
    optics(
        "optics-periscope", "潜望", MOOD_NEUTRAL,
        { c ->
            opticsRig(listOf(
                ray(c.aspect, 1.02, 0.14, 0.3, 0.14).copy(width = 0.02),
                ray(c.aspect, 0.3, 0.14, 0.3, 0.84).copy(width = 0.02),
                ray(c.aspect, 0.3, 0.84, 1.02, 0.84, true).copy(width = 0.02, intensity = 0.8),
            ), GlareSpec(0.3, 0.14, 0.04, 0.7, 0.4))
        },
        TYPO_VERTICAL, dk(0.8, 1.2),
        lineArt = { c ->
            mergeArt(
                mirror(c.aspect * 0.3, 0.14, 0.14, PI / 4),
                mirror(c.aspect * 0.3, 0.84, 0.14, PI / 4, LStyle(delay = 0.1)),
                rayArt(c.aspect, listOf(0.98 to 0.14, 0.3 to 0.14, 0.3 to 0.84, 0.98 to 0.84)),
                opticsSparks(c),
            )
        },
        region = rg(0.62, 0.49, 0.4, 0.5),
    ),
    optics(
        "optics-fiber", "光纤", MOOD_LOUD,
        {
            opticsRig(listOf(
                BeamSpec(x = 0.84, y = 0.2, angle = -0.5, spread = 0.3, width = 0.02, length = 0.9, softness = 0.6, intensity = 1.2, streaks = 0.5, streakFreq = 9.0, streakSpeed = 0.1, core = 0.6, pulse = osc(0.2, 2.3, 0.0)),
                BeamSpec(x = 0.84, y = 0.2, angle = -0.5, spread = 0.08, width = 0.02, length = 1.2, softness = 0.5, intensity = 0.9, streaks = 0.2, streakFreq = 3.0, streakSpeed = 0.0, core = 0.8),
            ), GlareSpec(0.84, 0.2, 0.07, 1.2, 0.8))
        },
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c -> mergeArt(fiber(pt(c.aspect * 0.04, 0.86), pt(c.aspect * 0.4, 0.95), pt(c.aspect * 0.5, 0.1), pt(c.aspect * 0.84, 0.2), 0.012), opticsSparks(c)) },
        region = rg(0.46, 0.52, 0.6, 0.5),
        burst = BurstSpec(false, 0.3, 2, 0, 3.2, tint(0.8, 0.9, 1.0)),
        starfall = StarfallSpec(380, 3.0, 60, 0.3, 0.8, 1.0),
    ),
    optics(
        "optics-pinhole", "暗箱", MOOD_QUIET,
        { c ->
            val distance = (0.45 + 0.02) * c.aspect
            opticsRig(listOf(
                BeamSpec(x = -0.02, y = AXIS, angle = 0.0, spread = -atan(0.15 / distance), width = 0.3, length = 3.0, softness = 0.4, intensity = 0.8, streaks = 0.3, streakFreq = 6.0, streakSpeed = 0.05, core = 0.3, reach = distance + 0.3),
            ), GlareSpec(0.45, AXIS, 0.03, 1.0, 0.3))
        },
        TYPO_VERTICAL, dk(0.6, 1.6),
        lineArt = { c -> mergeArt(pinholeBox(c.aspect * 0.45 + 0.15, AXIS, 0.3, 0.3), opticsSparks(c)) },
        region = rg(0.2, 0.52, 0.3, 0.7), heroSize = 0.07,
    ),
    optics(
        "optics-telescope", "望远", MOOD_LOUD,
        { c ->
            opticsRig(listOf(0.3, 0.5).flatMap { y ->
                listOf(
                    ray(c.aspect, -0.02, y, 0.28, y).copy(width = 0.02),
                    ray(c.aspect, 0.28, y, 0.62, AXIS),
                    ray(c.aspect, 0.72, AXIS + (y - AXIS) * 0.3, 1.02, AXIS + (y - AXIS) * 0.3, true).copy(width = 0.02, intensity = 1.1),
                )
            }, GlareSpec(0.62, AXIS, 0.05, 1.0, 0.8))
        },
        TYPO_HORIZONTAL, dk(1.2, 0.8),
        lineArt = { c ->
            mergeArt(
                lens(c.aspect * 0.28, AXIS, 0.36, true, c.aspect),
                lens(c.aspect * 0.72, AXIS, 0.12, true, c.aspect, LStyle(delay = 0.1)),
                *listOf(0.3, 0.5).mapIndexed { i, y ->
                    rayArt(c.aspect, listOf(0.02 to y, 0.28 to y, 0.62 to AXIS, 0.72 to AXIS - (y - AXIS) * 0.3, 0.98 to AXIS - (y - AXIS) * 0.3), 0.2 + i * 0.1)
                }.toTypedArray(),
                focusMark(c.aspect * 0.62, AXIS, LStyle(delay = 0.5)),
                opticsSparks(c),
            )
        },
        burst = BurstSpec(false, 0.25, 2, 1, 3.2, tint(1.0, 0.8, 0.55)),
    ),
    optics(
        "optics-raytrace", "追迹", MOOD_LOUD,
        { c ->
            val points = List(7) { i -> (0.05 + i / 6.0 * 0.9) to (0.1 + c.random() * 0.55) }
            opticsRig(
                points.take(6).mapIndexed { i, p -> ray(c.aspect, p.first, p.second, points[i + 1].first, points[i + 1].second).copy(intensity = 0.8, width = 0.012) },
                GlareSpec(points[0].first, points[0].second, 0.05, 0.9, 0.6),
            )
        },
        TYPO_CROSSED, dk(1.3, 0.7),
        lineArt = { c ->
            val art = (0 until 4).map { k ->
                val points = List(6) { i -> (0.05 + i / 5.0 * 0.9) to (0.08 + c.random() * 0.6) }
                rayArt(c.aspect, points, 0.1 + k * 0.1)
            }
            mergeArt(*art.toTypedArray(), scatteredSparks(c.aspect, 16, c.random, delay = 0.3))
        },
    ),
)
