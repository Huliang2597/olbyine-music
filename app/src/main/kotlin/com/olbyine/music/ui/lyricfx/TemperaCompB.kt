// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：框窗族与海报族（对应 compositions/temperaFrameCompositions.ts、temperaPosterCompositions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min

private fun fullBleed(ctx: TCtx, tone: Int, alpha: Double) {
    val b = ctx.bleed
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, ctx.width + b * 2, ctx.height + b * 2), tone, alpha, ctx.gradient), TOpt(span = .5))
}

// ---------------------------------------------------------------------------------------------
// 框窗族

private val frameWindow: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val cx = w / 2; val cy = h / 2; val rx = w * .42; val ry = h * .44
    ctx.add(drawHatchFill(diamondPolygon(cx, cy, rx * .78, ry * .78), buildHatchSpec(ctx.seed, 23, 1.4), p.tone2, .45), TOpt(grow = true, span = .6))
    ctx.add(drawConcentricDiamonds(cx, cy, rx, ry, 3, p.ink, .9), TOpt(delay = .08, enterDY = h * .06, span = .55))
    if (ctx.showDecor) {
        ctx.add(drawCrossMarks(buildCrossRow(ctx.seed, 29, w * .08, h * .14, 3, w * .045, 8.0), p.tone4, 1.8, .85), TOpt(delay = .22))
        ctx.add(drawSquareMarks(buildDotRow(ctx.seed, 37, w * .92, h * .62, 4, h * .06, 7.0), p.tone4, .8), TOpt(delay = .28))
    }
}

private val doubleFrame: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val off = w * .05
    val box = rectPolygon(w * .16, h * .2, w * .68, h * .6)
    val shifted = rectPolygon(w * .16 + off, h * .2 + off * .6, w * .68, h * .6)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(shifted, p.tone3, .8, ctx.gradient), TOpt(delay = .06, span = .55, enterDX = off * 3))
    ctx.add(drawHatchFill(shifted, buildHatchSpec(ctx.seed, 43), p.tone4, .4), TOpt(delay = .1, span = .55, grow = true))
    ctx.add(drawPolygonOutline(box, p.ink, 3.5, .9), TOpt(delay = .14, span = .5, enterDY = -h * .08))
}

private val circleWindow: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val r = min(w, h) * .34
    val circle = circlePolygon(w / 2, h / 2, r)
    fullBleed(ctx, p.tone3, .92)
    ctx.add(drawHatchFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), buildHatchSpec(ctx.seed, 47), p.tone4, .4), TOpt(delay = .04, span = .6, grow = true))
    ctx.add(drawPolygonFill(circle, p.paper, .95, ctx.gradient), TOpt(delay = .08, span = .55))
    ctx.add(drawPolygonOutline(circle, p.ink, 3.0, .9), TOpt(delay = .14, span = .5))
    if (ctx.showDecor) ctx.add(drawPolygonOutline(circlePolygon(w / 2, h / 2, r * 1.12), p.ink, 1.2, .55), TOpt(delay = .2, drift = true))
}

private val ladderFrame: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val left = w * .14
    fullBleed(ctx, p.tone1, .9)
    for (i in 0 until 5) {
        val y = h * (.18 + i * .14)
        val run = w * (.06 + i * .03)
        ctx.add(drawLines(listOf(seg(left, y, left + run, y), seg(left, y, left, y + h * .14)), p.tone4, if (i % 2 == 0) 3.0 else 1.4, .85),
            TOpt(delay = i * .05, span = .5, enterDX = -w * .1))
    }
    ctx.add(drawLines(listOf(seg(w * .9, -b, w * .9, h + b)), p.tone4, 1.4, .6), TOpt(delay = .28, span = .5, enterDY = h * .2))
}

private val cornerBrackets: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val inset = min(w, h) * .12
    val arm = min(w, h) * .16
    fullBleed(ctx, p.tone2, .9)
    val corners = listOf(
        doubleArrayOf(inset, inset, 1.0, 1.0), doubleArrayOf(w - inset, inset, -1.0, 1.0),
        doubleArrayOf(inset, h - inset, 1.0, -1.0), doubleArrayOf(w - inset, h - inset, -1.0, -1.0),
    )
    corners.forEachIndexed { i, c ->
        val (x, y, sx, sy) = c.toList()
        ctx.add(drawLines(listOf(seg(x, y, x + sx * arm, y), seg(x, y, x, y + sy * arm)), p.ink, 3.5, .9),
            TOpt(delay = i * .05, span = .5, enterDX = sx * w * .06, enterDY = sy * h * .06))
    }
    if (ctx.showDecor) {
        val dotted = tHash01(ctx.seed, 2, 53) > .5
        ctx.add(
            if (dotted) drawSquareMarks(buildDotRow(ctx.seed, 59, w * .5, h * .16, 3, w * .03, 6.0, 0.0), p.tone4, .8)
            else drawCrossMarks(buildCrossRow(ctx.seed, 61, w * .44, h * .84, 3, w * .04, 7.0), p.tone4, 1.8, .8),
            TOpt(delay = .24, drift = true),
        )
    }
}

private val insetBox: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val box = rectPolygon(w * .14, h * .2, w * .72, h * .6)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(box, p.tone3, .55, ctx.gradient), TOpt(delay = .05, span = .55, enterDY = h * .06))
    ctx.add(drawPolygonOutline(box, p.ink, 2.4, .85), TOpt(delay = .1, span = .5))
}

private val bracketPair: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val inset = w * .16; val arm = w * .09; val top = h * .26; val bottom = h * .74
    fullBleed(ctx, p.tone2, .9)
    listOf(1.0, -1.0).forEachIndexed { i, side ->
        val x = if (side == 1.0) inset else w - inset
        ctx.add(drawLines(listOf(seg(x, top, x + side * arm, top), seg(x, top, x, bottom), seg(x, bottom, x + side * arm, bottom)), p.ink, 4.0, .9),
            TOpt(delay = i * .07, span = .5, enterDX = side * w * .08))
    }
}

private val archWindow: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val r = w * .24; val cx = w / 2; val shoulder = h * .42
    fullBleed(ctx, p.tone3, .92)
    val arch = circlePolygon(cx, shoulder, r, 48)
    val body = rectPolygon(cx - r, shoulder, r * 2, h * .4)
    ctx.add(drawPolygonFill(arch, p.paper, .95, ctx.gradient), TOpt(delay = .05, span = .55, enterDY = -h * .08))
    ctx.add(drawPolygonFill(body, p.paper, .95, ctx.gradient), TOpt(delay = .05, span = .55, enterDY = h * .08))
    ctx.add(drawPolygonOutline(arch, p.ink, 2.4, .8), TOpt(delay = .12, span = .5))
    ctx.add(drawPolygonOutline(body, p.ink, 2.4, .8), TOpt(delay = .12, span = .5))
}

private val gridCells: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    fullBleed(ctx, p.tone1, .9)
    val left = w * .12; val top = h * .18; val cw = w * .76 / 3; val ch = h * .64 / 3
    for (r in 0 until 3) for (c in 0 until 3) {
        val cell = rectPolygon(left + cw * c, top + ch * r, cw, ch)
        val i = r * 3 + c
        if (r == 1 && c == 1) ctx.add(drawPolygonFill(cell, p.tone4, .75, ctx.gradient), TOpt(delay = i * .03, span = .5))
        ctx.add(drawPolygonOutline(cell, p.tone4, 1.2, .6), TOpt(delay = i * .03, span = .5))
    }
}

private val keyhole: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val r = min(w, h) * .19; val cx = w / 2; val cy = h * .36
    fullBleed(ctx, p.tone4, .94)
    val head = circlePolygon(cx, cy, r, 48)
    val shaft = rectPolygon(cx - r * .55, cy, r * 1.1, h * .46)
    ctx.add(drawPolygonFill(head, p.paper, .96, ctx.gradient), TOpt(delay = .05, span = .55))
    ctx.add(drawPolygonFill(shaft, p.paper, .96, ctx.gradient), TOpt(delay = .08, span = .55, enterDY = h * .1))
    ctx.add(drawPolygonOutline(head, p.ink, 2.0, .7), TOpt(delay = .14, span = .5))
}

// ---------------------------------------------------------------------------------------------
// 海报族

private val posterPanel: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val poster = ctx.createGroup(-.06, w / 2, h / 2)
    val solid = diamondPolygon(-w * .12, 0.0, w * .42, h * .66)
    val hatched = diamondPolygon(w * .2, -h * .06, w * .3, h * .48)
    ctx.add(drawPolygonFill(solid, p.ink, .92, ctx.gradient), TOpt(enterDX = -w * .6, span = .55), poster)
    ctx.add(drawHatchFill(hatched, buildHatchSpec(ctx.seed, 41), p.tone4, .7), TOpt(delay = .08, grow = true, span = .55), poster)
    ctx.add(drawPolygonOutline(hatched, p.ink, 2.0, .8), TOpt(delay = .12, span = .55), poster)
    ctx.add(drawPolyline(buildWavyPath(ctx.seed, 43, -w * .6, w * .6, h * .42, h * .02), p.tone4, 2.0, .7), TOpt(delay = .2, enterDY = h * .1), poster)
}

private val diamondStack: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    fullBleed(ctx, p.tone1, .9)
    listOf(p.ink, p.tone4, p.tone3).forEachIndexed { i, tone ->
        val k = 1 - i * .28
        ctx.add(drawPolygonFill(diamondPolygon(w * (.34 + i * .24), h * (.52 - i * .14), w * .3 * k, h * .46 * k), tone, .93, ctx.gradient),
            TOpt(delay = i * .07, span = .55, enterDX = w * .25, enterDY = -h * .12))
    }
}

private val slashPoster: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val lean = h * .34
    val band = doubleArrayOf(-b, h * .24 + lean, w + b, h * .24 - lean, w + b, h * .72 - lean, -b, h * .72 + lean)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(band, p.tone4, .94, ctx.gradient), TOpt(delay = .05, span = .55, enterDX = -w * .4))
    ctx.add(drawHatchFill(band, buildHatchSpec(ctx.seed, 67).copy(angle = PI / 3), p.paper, .3), TOpt(delay = .1, span = .55, grow = true))
    ctx.add(drawPolygonOutline(band, p.ink, 2.2, .8), TOpt(delay = .14, span = .5))
}

private val arrowWedge: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val apex = h * (.24 + tHash01(ctx.seed, 3, 71) * .14)
    val th = h * .2
    val chevron = doubleArrayOf(-b, h + b, w * .5, apex, w + b, h + b, w + b, h + b, w * .5, apex + th, -b, h + b)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(doubleArrayOf(-b, h + b, w * .5, apex, w + b, h + b), p.tone4, .94, ctx.gradient), TOpt(delay = .05, span = .55, enterDY = h * .3))
    ctx.add(drawHatchFill(chevron, buildHatchSpec(ctx.seed, 73).copy(angle = -PI / 4), p.paper, .35), TOpt(delay = .1, span = .55, grow = true))
    ctx.add(drawPolyline(doubleArrayOf(-b, h * .9, w * .5, apex - th * .4, w + b, h * .9), p.ink, 2.0, .7), TOpt(delay = .16, span = .5, enterDY = -h * .1))
}

private val edgeBleed: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val fromLeft = tHash01(ctx.seed, 4, 79) > .5
    val cover = w * .42
    val mass = if (fromLeft) rectPolygon(-b, -b, cover + b, h + b * 2) else rectPolygon(w - cover, -b, cover + b, h + b * 2)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(mass, p.ink, .93, ctx.gradient), TOpt(delay = .05, span = .55, enterDX = (if (fromLeft) -1 else 1) * w * .4))
    ctx.add(drawHatchFill(mass, buildHatchSpec(ctx.seed, 83), p.paper, .22), TOpt(delay = .12, span = .55, grow = true))
}

private val triangleMass: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val fromLeft = tHash01(ctx.seed, 91, 89) > .5
    val ax = if (fromLeft) w * 1.02 else -w * .02
    val sx = if (fromLeft) -b else w + b
    val tri = doubleArrayOf(sx, -b, sx, h + b, ax, h * (.3 + tHash01(ctx.seed, 93, 97) * .3))
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(tri, p.tone4, .94, ctx.gradient), TOpt(delay = .05, span = .55, enterDX = (if (fromLeft) -1 else 1) * w * .35))
    ctx.add(drawHatchFill(tri, buildHatchSpec(ctx.seed, 101), p.paper, .24), TOpt(delay = .12, span = .55, grow = true))
}

private val ribbonCross: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val half = h * .14; val lean = h * .3
    fun ribbon(s: Double) = doubleArrayOf(-b, h / 2 + s * lean - half, w + b, h / 2 - s * lean - half, w + b, h / 2 - s * lean + half, -b, h / 2 + s * lean + half)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(ribbon(1.0), p.tone3, .8, ctx.gradient), TOpt(delay = .05, span = .55, enterDX = -w * .3))
    ctx.add(drawPolygonFill(ribbon(-1.0), p.tone4, .8, ctx.gradient), TOpt(delay = .11, span = .55, enterDX = w * .3))
}

private val halfDisc: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val fromRight = tHash01(ctx.seed, 103, 107) > .5
    val r = hypot(w, h) * .62
    val disc = circlePolygon(if (fromRight) w + r * .55 else -r * .55, h * .5, r, 64)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(disc, p.tone4, .94, ctx.gradient), TOpt(delay = .05, span = .55, enterDX = (if (fromRight) 1 else -1) * w * .3))
    ctx.add(drawPolygonOutline(disc, p.ink, 2.0, .6), TOpt(delay = .12, span = .5))
}

private val stackedSlabs: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    fullBleed(ctx, p.tone1, .9)
    listOf(p.tone2, p.tone3, p.tone4).forEachIndexed { i, tone ->
        val g = ctx.createGroup(-.09 + i * .08, w / 2, h / 2)
        val slab = rectPolygon(-w * (.42 - i * .05), -h * (.3 - i * .03), w * (.84 - i * .1), h * (.6 - i * .06))
        ctx.add(drawPolygonFill(slab, tone, .93, ctx.gradient), TOpt(delay = i * .07, span = .55, enterDX = w * .2, enterDY = h * .12), g)
    }
}

private val wedgePair: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val waist = w * (.2 + tHash01(ctx.seed, 109, 113) * .1)
    fullBleed(ctx, p.tone1, .9)
    ctx.add(drawPolygonFill(doubleArrayOf(-b, -b, (w - waist) / 2, h / 2, -b, h + b), p.tone4, .94, ctx.gradient), TOpt(delay = .05, span = .55, enterDX = -w * .25))
    ctx.add(drawPolygonFill(doubleArrayOf(w + b, -b, (w + waist) / 2, h / 2, w + b, h + b), p.tone4, .94, ctx.gradient), TOpt(delay = .11, span = .55, enterDX = w * .25))
}

internal val TEMPERA_COMP_B: Map<String, TDrawer> = mapOf(
    "frame-window" to frameWindow, "double-frame" to doubleFrame, "circle-window" to circleWindow, "ladder-frame" to ladderFrame,
    "corner-brackets" to cornerBrackets, "inset-box" to insetBox, "bracket-pair" to bracketPair, "arch-window" to archWindow,
    "grid-cells" to gridCells, "keyhole" to keyhole,
    "poster-panel" to posterPanel, "diamond-stack" to diamondStack, "slash-poster" to slashPoster, "arrow-wedge" to arrowWedge,
    "edge-bleed" to edgeBleed, "triangle-mass" to triangleMass, "ribbon-cross" to ribbonCross, "half-disc" to halfDisc,
    "stacked-slabs" to stackedSlabs, "wedge-pair" to wedgePair,
)
