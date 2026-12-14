// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：分割族与色带族（对应 compositions/temperaSplitCompositions.ts、temperaBandCompositions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI

internal fun THatchSpec.copy(angle: Double = this.angle, spacing: Double = this.spacing) = THatchSpec(angle, spacing, width)

internal fun seg(x1: Double, y1: Double, x2: Double, y2: Double) = TSeg(x1, y1, x2, y2)

// ---------------------------------------------------------------------------------------------
// 分割族：画面切成平涂色板，字跨在色板边上翻色

private class TPanel(val polygon: DoubleArray, val tone: Int, val enterDX: Double, val enterDY: Double)

private fun addPanels(ctx: TCtx, panels: List<TPanel>, hatchIndex: Int) {
    val hatch = buildHatchSpec(ctx.seed, 5)
    panels.forEachIndexed { i, p ->
        ctx.add(drawPolygonFill(p.polygon, p.tone, .96, ctx.gradient), TOpt(delay = i * .05, span = .5, enterDX = p.enterDX, enterDY = p.enterDY))
        if (i != hatchIndex) return@forEachIndexed
        ctx.add(drawHatchFill(p.polygon, hatch, ctx.palette.tone4, .5), TOpt(delay = i * .05 + .06, span = .5, grow = true))
    }
}

private fun addSeam(ctx: TCtx, polygon: DoubleArray, delay: Double) {
    ctx.add(drawPolygonFill(polygon, ctx.palette.ink, .85, ctx.gradient), TOpt(delay = delay, span = .5))
}

private val duoSplit: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val horizontal = tHash01(ctx.seed, 1, 3) > .5
    addPanels(ctx, if (horizontal) listOf(
        TPanel(rectPolygon(-b, -b, w + b * 2, h * .52 + b), p.tone1, 0.0, -h * .55),
        TPanel(rectPolygon(-b, h * .52, w + b * 2, h * .48 + b), p.tone3, 0.0, h * .55),
    ) else listOf(
        TPanel(rectPolygon(-b, -b, w * .5 + b, h + b * 2), p.tone1, -w * .5, 0.0),
        TPanel(rectPolygon(w * .5, -b, w * .5 + b, h + b * 2), p.tone3, w * .5, 0.0),
    ), 0)
    addSeam(ctx, if (horizontal) rectPolygon(-b, h * .52 - 1.5, w + b * 2, 3.0) else rectPolygon(w * .5 - 1.5, -b, 3.0, h + b * 2), .16)
}

private val quadSplit: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val sx = w * (.42 + tHash01(ctx.seed, 2, 7) * .16)
    val sy = h * (.42 + tHash01(ctx.seed, 3, 11) * .16)
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, sx + b, sy + b), p.tone1, -w * .3, -h * .3),
        TPanel(rectPolygon(sx, -b, w - sx + b, sy + b), p.tone4, w * .3, -h * .3),
        TPanel(rectPolygon(-b, sy, sx + b, h - sy + b), p.tone3, -w * .3, h * .3),
        TPanel(rectPolygon(sx, sy, w - sx + b, h - sy + b), p.tone2, w * .3, h * .3),
    ), 3)
    addSeam(ctx, rectPolygon(sx - 1.5, -b, 3.0, h + b * 2), .2)
    addSeam(ctx, rectPolygon(-b, sy - 1.5, w + b * 2, 3.0), .24)
}

private val triColumn: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val e = w * (.26 + tHash01(ctx.seed, 4, 13) * .06)
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, e + b, h + b * 2), p.tone1, -w * .25, 0.0),
        TPanel(rectPolygon(e, -b, w - e * 2, h + b * 2), p.tone4, 0.0, -h * .3),
        TPanel(rectPolygon(w - e, -b, e + b, h + b * 2), p.tone1, w * .25, 0.0),
    ), 0)
}

private val thirdsStack: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val band = h * .34
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, w + b * 2, band + b), p.tone2, -w * .2, 0.0),
        TPanel(rectPolygon(-b, band, w + b * 2, band), p.tone4, w * .2, 0.0),
        TPanel(rectPolygon(-b, band * 2, w + b * 2, h - band * 2 + b), p.tone1, -w * .2, 0.0),
    ), 0)
}

private val checkerQuad: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val sx = w * .5; val sy = h * .5
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, sx + b, sy + b), p.tone4, 0.0, -h * .35),
        TPanel(rectPolygon(sx, -b, w - sx + b, sy + b), p.tone1, 0.0, -h * .35),
        TPanel(rectPolygon(-b, sy, sx + b, h - sy + b), p.tone1, 0.0, h * .35),
        TPanel(rectPolygon(sx, sy, w - sx + b, h - sy + b), p.tone4, 0.0, h * .35),
    ), 1)
}

private val cornerWedge: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val fromLeft = tHash01(ctx.seed, 5, 17) > .5
    val ax = if (fromLeft) w * .78 else w * .22
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, 0.0, 0.0),
        TPanel(
            if (fromLeft) doubleArrayOf(-b, -b, ax, -b, -b, h + b) else doubleArrayOf(w + b, -b, ax, -b, w + b, h + b),
            p.tone4, if (fromLeft) -w * .4 else w * .4, 0.0,
        ),
    ), 1)
}

private val diagonalHalves: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val lean = h * (.2 + tHash01(ctx.seed, 6, 19) * .3)
    addPanels(ctx, listOf(
        TPanel(doubleArrayOf(-b, -b, w + b, -b, w + b, lean, -b, h - lean), p.tone2, 0.0, -h * .4),
        TPanel(doubleArrayOf(-b, h - lean, w + b, lean, w + b, h + b, -b, h + b), p.tone4, 0.0, h * .4),
    ), 1)
}

private val crossAxis: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val bx = w * .11; val by = h * .13
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, .9, ctx.gradient), TOpt(span = .5))
    ctx.add(drawPolygonFill(rectPolygon((w - bx) / 2, -b, bx, h + b * 2), p.tone4, .95), TOpt(delay = .06, span = .5, enterDY = -h * .5))
    ctx.add(drawPolygonFill(rectPolygon(-b, (h - by) / 2, w + b * 2, by), p.tone3, .95), TOpt(delay = .12, span = .5, enterDX = w * .5))
}

private val offsetHalves: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val step = h * (.06 + tHash01(ctx.seed, 7, 23) * .06)
    val seam = w * .48
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, seam + b, h * .5 + step + b), p.tone1, -w * .3, 0.0),
        TPanel(rectPolygon(seam, -b, w - seam + b, h * .5 - step + b), p.tone3, w * .3, 0.0),
        TPanel(rectPolygon(-b, h * .5 + step, seam + b, h * .5 - step + b), p.tone4, -w * .2, 0.0),
        TPanel(rectPolygon(seam, h * .5 - step, w - seam + b, h * .5 + step + b), p.tone2, w * .2, 0.0),
    ), 2)
}

private val stairBlocks: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, .9, ctx.gradient), TOpt(span = .5))
    listOf(p.tone1, p.tone2, p.tone3, p.tone4).forEachIndexed { i, tone ->
        ctx.add(
            drawPolygonFill(rectPolygon(w * (.06 + i * .2), h * (.1 + i * .16), w * .3, h * .34), tone, .94, ctx.gradient),
            TOpt(delay = i * .06, span = .5, enterDX = -w * .2, enterDY = h * .12),
        )
    }
}

private val pillarGap: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val gap = w * (.26 + tHash01(ctx.seed, 8, 29) * .08)
    val side = (w - gap) / 2
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, side + b, h + b * 2), p.tone4, -w * .3, 0.0),
        TPanel(rectPolygon(w - side, -b, side + b, h + b * 2), p.tone4, w * .3, 0.0),
    ), 1)
}

private val cornerQuad: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val sx = w * (.6 + tHash01(ctx.seed, 9, 31) * .12)
    val sy = h * (.62 + tHash01(ctx.seed, 10, 37) * .1)
    addPanels(ctx, listOf(
        TPanel(rectPolygon(-b, -b, sx + b, sy + b), p.tone2, 0.0, -h * .25),
        TPanel(rectPolygon(sx, -b, w - sx + b, sy + b), p.tone4, w * .25, 0.0),
        TPanel(rectPolygon(-b, sy, sx + b, h - sy + b), p.tone1, -w * .25, 0.0),
        TPanel(rectPolygon(sx, sy, w - sx + b, h - sy + b), p.tone3, 0.0, h * .25),
    ), 0)
}

private val sliverStack: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val fromLeft = tHash01(ctx.seed, 11, 41) > .5
    val slab = w * .46
    val left = if (fromLeft) -b else w - slab
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, .9, ctx.gradient), TOpt(span = .5))
    val count = 9
    val sliver = (h + b * 2) / count
    for (i in 0 until count) {
        if (i % 2 == 1) continue
        ctx.add(drawPolygonFill(rectPolygon(left, -b + sliver * i, slab + b, sliver), p.tone4, .92, ctx.gradient),
            TOpt(delay = i * .02, span = .5, enterDX = (if (fromLeft) -1 else 1) * w * .2))
    }
}

// ---------------------------------------------------------------------------------------------
// 色带族：横向地层，配上纵向 flow 读作下潜

private val bandStrip: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val by = h * .37; val bh = h * .3
    ctx.add(drawPolygonFill(rectPolygon(-b, by, w + b * 2, bh), p.tone3, .96, ctx.gradient), TOpt(span = .55, enterDX = -w * .5))
    ctx.add(drawLines(listOf(seg(-b, by - 10, w + b, by - 22), seg(-b, by + bh + 22, w + b, by + bh + 10)), p.tone4, 1.4, .75),
        TOpt(delay = .12, enterDX = w * .25))
    if (ctx.showDecor) {
        ctx.add(drawCrossMarks(buildCrossRow(ctx.seed, 17, w * .06, by - h * .16, 4, w * .055, 9.0), p.ink, 2.0, .8), TOpt(delay = .2, span = .5))
        ctx.add(drawSquareMarks(buildDotRow(ctx.seed, 19, w * .94, by + bh + h * .06, 3, h * .05, 6.0), p.ink, .75), TOpt(delay = .26, drift = true))
    }
}

private val horizonBand: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val wl = h * (.5 + tHash01(ctx.seed, 1, 23) * .12)
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, wl + b), p.tone1, .94, ctx.gradient), TOpt(span = .55, enterDY = -h * .3))
    val water = rectPolygon(-b, wl, w + b * 2, h - wl + b)
    ctx.add(drawPolygonFill(water, p.tone3, .95, ctx.gradient), TOpt(delay = .05, span = .55, enterDY = h * .3))
    ctx.add(drawHatchFill(water, buildHatchSpec(ctx.seed, 29).copy(angle = 0.0), p.tone4, .55), TOpt(delay = .1, span = .55, grow = true))
    ctx.add(drawPolyline(buildWavyPath(ctx.seed, 31, -b, w + b, wl, h * .012, 30), p.ink, 2.2, .85), TOpt(delay = .16, span = .5))
}

private val deepDive: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val tones = listOf(p.tone1, p.tone2, p.tone3, p.tone4)
    val bh = (h + b * 2) / tones.size
    tones.forEachIndexed { i, tone ->
        val top = -b + bh * i
        ctx.add(drawPolygonFill(rectPolygon(-b, top, w + b * 2, bh + 1), tone, .95, ctx.gradient), TOpt(delay = i * .06, span = .55, enterDY = h * .3))
        if (i == 0) return@forEachIndexed
        ctx.add(drawPolyline(buildWavyPath(ctx.seed, 37 + i, -b, w + b, top, h * .008, 24), p.paper, 1.6, .5), TOpt(delay = i * .06 + .05, span = .5))
    }
}

private val toneRamp: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val spec = buildHatchSpec(ctx.seed, 41)
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, .92, ctx.gradient), TOpt(span = .5))
    val steps = 4
    for (i in 0 until steps) {
        val cw = (w + b * 2) / steps
        ctx.add(drawHatchFill(rectPolygon(-b + cw * i, -b, cw, h + b * 2), spec.copy(spacing = spec.spacing * (1.6 - i * .32)), p.tone4, .6),
            TOpt(delay = i * .06, span = .55, grow = true))
    }
}

private val doubleBand: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val slot = h * (.2 + tHash01(ctx.seed, 51, 43) * .08)
    val rail = h * .3
    val top = (h - slot) / 2 - rail
    ctx.add(drawPolygonFill(rectPolygon(-b, top, w + b * 2, rail), p.tone3, .95, ctx.gradient), TOpt(span = .55, enterDX = -w * .4))
    ctx.add(drawPolygonFill(rectPolygon(-b, top + rail + slot, w + b * 2, rail), p.tone4, .95, ctx.gradient), TOpt(delay = .07, span = .55, enterDX = w * .4))
}

private val tiltBand: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val lean = h * (.14 + tHash01(ctx.seed, 53, 47) * .14)
    val half = h * .17
    val band = doubleArrayOf(-b, h / 2 + lean - half, w + b, h / 2 - lean - half, w + b, h / 2 - lean + half, -b, h / 2 + lean + half)
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, .9, ctx.gradient), TOpt(span = .5))
    ctx.add(drawPolygonFill(band, p.tone4, .95, ctx.gradient), TOpt(delay = .06, span = .55, enterDX = -w * .35))
    ctx.add(drawHatchFill(band, buildHatchSpec(ctx.seed, 59).copy(angle = PI / 2), p.paper, .3), TOpt(delay = .12, span = .55, grow = true))
}

private val edgeRails: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val rail = h * (.16 + tHash01(ctx.seed, 61, 53) * .06)
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, rail + b), p.tone3, .94, ctx.gradient), TOpt(span = .55, enterDY = -h * .2))
    ctx.add(drawPolygonFill(rectPolygon(-b, h - rail, w + b * 2, rail + b), p.tone3, .94, ctx.gradient), TOpt(delay = .06, span = .55, enterDY = h * .2))
    if (ctx.showDecor) {
        ctx.add(drawLines(listOf(seg(-b, rail + 8, w + b, rail + 8), seg(-b, h - rail - 8, w + b, h - rail - 8)), p.tone4, 1.2, .6),
            TOpt(delay = .16, span = .5, enterDX = w * .2))
    }
}

private val gradientWall: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val spec = buildHatchSpec(ctx.seed, 67)
    val downward = tHash01(ctx.seed, 71, 59) > .5
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone2, .94, ctx.gradient), TOpt(span = .5))
    val steps = 5
    val bh = h / steps
    for (i in 0 until steps) {
        val rank = if (downward) i else steps - 1 - i
        val top = bh * i - if (i == 0) b else 0.0
        val bottom = bh * (i + 1) + if (i == steps - 1) b else 0.0
        ctx.add(drawHatchFill(rectPolygon(-b, top, w + b * 2, bottom - top), spec.copy(spacing = spec.spacing * (1.9 - rank * .34)), p.tone4, .55),
            TOpt(delay = i * .05, span = .55, grow = true))
    }
}

private val terrace: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val tones = listOf(p.tone1, p.tone2, p.tone3, p.tone4)
    val bh = h / tones.size
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone1, .9, ctx.gradient), TOpt(span = .5))
    tones.forEachIndexed { i, tone ->
        val left = w * i * .14 - b
        val top = bh * i - if (i == 0) b else 0.0
        val bottom = bh * (i + 1) + if (i == tones.size - 1) b else 1.0
        ctx.add(drawPolygonFill(rectPolygon(left, top, w + b * 2 - left - b, bottom - top), tone, .94, ctx.gradient),
            TOpt(delay = i * .06, span = .55, enterDX = -w * .25))
    }
}

internal val TEMPERA_COMP_A: Map<String, TDrawer> = mapOf(
    "duo-split" to duoSplit, "quad-split" to quadSplit, "tri-column" to triColumn, "thirds-stack" to thirdsStack,
    "checker-quad" to checkerQuad, "corner-wedge" to cornerWedge, "diagonal-halves" to diagonalHalves, "cross-axis" to crossAxis,
    "offset-halves" to offsetHalves, "stair-blocks" to stairBlocks, "pillar-gap" to pillarGap, "corner-quad" to cornerQuad,
    "sliver-stack" to sliverStack,
    "band-strip" to bandStrip, "horizon-band" to horizonBand, "deep-dive" to deepDive, "tone-ramp" to toneRamp,
    "double-band" to doubleBand, "tilt-band" to tiltBand, "edge-rails" to edgeRails, "gradient-wall" to gradientWall, "terrace" to terrace,
)
