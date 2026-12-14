// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图总表与共享装饰（对应 temperaCompositions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.min

private val COMPOSITIONS: Map<String, TDrawer> by lazy {
    HashMap<String, TDrawer>().apply {
        putAll(TEMPERA_COMP_A); putAll(TEMPERA_COMP_B); putAll(TEMPERA_COMP_C); putAll(TEMPERA_COMP_D)
        putAll(TEMPERA_COMP_E); putAll(TEMPERA_COMP_F); putAll(TEMPERA_COMP_G)
    }
}

internal fun resolveTemperaComposition(kind: String): TDrawer = COMPOSITIONS[kind] ?: COMPOSITIONS.getValue("duo-split")

private fun addCrossingLines(ctx: TCtx) {
    val lines = buildCrossingLines(ctx.seed, 31, ctx.width, ctx.height, ctx.decor.crossCount)
    if (lines.isEmpty()) return
    ctx.add(drawLines(lines, ctx.palette.tone4, 1.3, .6), TOpt(delay = .14, span = .6, enterDX = ctx.width * .25))
}

private fun addMotif(ctx: TCtx) {
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val d = ctx.decor
    val cornerX = if (tHash01(ctx.seed, 61, 7) > .5) w * .14 else w * .86
    val cornerY = if (tHash01(ctx.seed, 63, 7) > .5) h * .18 else h * .82
    when (d.motif) {
        "diamonds" -> ctx.add(drawConcentricDiamonds(cornerX, cornerY, 34.0, 34.0, 3, p.tone4, .8), TOpt(delay = .34, drift = true))
        "hatch-twin" -> {
            val spec = buildHatchSpec(ctx.seed, 67).copy(angle = d.hatchAngle)
            for (i in 0..1) {
                val box = rectPolygon(cornerX - 34 + i * 46, cornerY - 26, 38.0, 38.0)
                ctx.add(drawHatchFill(box, if (i == 0) spec else spec.copy(spacing = spec.spacing * .55), p.tone4, .75), TOpt(delay = .34 + i * .05, grow = true))
                ctx.add(drawPolygonOutline(box, p.tone4, 1.2, .6), TOpt(delay = .38 + i * .05))
            }
        }
        "band-cross" -> ctx.add(drawCrossMarks(buildCrossRow(ctx.seed, 71, cornerX - w * .1, cornerY, 5, w * .05, 8.0, d.hatchAngle * .4), p.tone4, 2.0, .8),
            TOpt(delay = .34, span = .5))
        "poster-diamond" -> ctx.add(drawPolygonFill(diamondPolygon(if (cornerX < w / 2) -w * .04 else w * 1.04, cornerY, w * .14, h * .2), p.tone3, .85),
            TOpt(delay = .32, span = .55, enterDX = (if (cornerX < w / 2) -1 else 1) * w * .1))
        else -> ctx.add(drawPolyline(buildScribblePath(d.scribbleSeed, 73, cornerX, cornerY, min(w, h) * .08, 3.0), p.tone4, 1.5, .72), TOpt(delay = .34, span = .6))
    }
}

internal fun drawTemperaComposition(ctx: TCtx) {
    resolveTemperaComposition(ctx.kind)(ctx)
    if (!temperaProfile(ctx.kind).sharedDecor) return
    addCrossingLines(ctx)
    if (ctx.showDecor) addMotif(ctx)
}
