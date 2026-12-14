// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：稀疏族与电影遮幅族（对应 compositions/temperaSparseCompositions.ts、temperaCinemaCompositions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// 稀疏族：换气段落用，几乎没有色块

private val quietLine: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val gw = w * .7; val gx = (w - gw) / 2
    listOf(.38, .5, .62).forEachIndexed { i, r ->
        ctx.add(drawPolygonFill(rectPolygon(gx, h * r, gw, 1.0), p.line, 1.0, ctx.gradient),
            TOpt(delay = i * .08, span = .6, enterDX = (if (i % 2 == 0) -1 else 1) * w * .2))
    }
    if (ctx.showDecor) {
        ctx.add(drawPolyline(buildScribblePath(ctx.decor.scribbleSeed, 47, w * .2, h * .26, min(w, h) * .09, 2.0), p.tone4, 1.6, .7), TOpt(delay = .24, span = .6))
        val tx = w * .82; val ty = h * .74
        ctx.add(drawLines(List(6) { i ->
            val lean = (tHash01(ctx.decor.scribbleSeed, i, 59) - .5) * 34
            seg(tx + i * 7, ty, tx + i * 7 + lean, ty - 24 - i * 3)
        }, p.tone4, 1.4, .7), TOpt(delay = .3, span = .55))
    }
}

private val starfieldDots: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val spacing = max(24.0, sqrt(w * h / 900))
    val marks = buildDotGrid(w + b, h + b, spacing, 2.6)
    val dense = marks.filter { it.y > h * .45 }
    val sparse = marks.filter { it.y <= h * .45 && (it.x + it.y) % 3 < 1 }
    ctx.add(drawSquareMarks(dense, p.tone4, .45), TOpt(span = .6, enterDY = h * .2))
    ctx.add(drawSquareMarks(sparse, p.tone4, .25), TOpt(delay = .08, span = .6, enterDY = -h * .15))
    if (ctx.showDecor) ctx.add(drawLines(listOf(seg(-b, h * .45, w + b, h * .45)), p.tone4, 1.2, .5), TOpt(delay = .2, span = .5, enterDX = w * .2))
}

private val rippleLines: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    for (i in 0 until 7) {
        val y = h * (.16 + i * .11)
        val amp = h * (.006 + i * .004)
        ctx.add(drawPolyline(buildWavyPath(ctx.seed, 89 + i, -b, w + b, y, amp, 26), p.tone4, if (i % 3 == 0) 2.0 else 1.1, .55),
            TOpt(delay = i * .045, span = .6, enterDX = (if (i % 2 == 0) -1 else 1) * w * .15))
    }
}

private val hairGrid: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val cols = 6; val rows = 4
    val vertical = List(cols + 1) { i -> seg(w / cols * i, -b, w / cols * i, h + b) }
    val horizontal = List(rows + 1) { i -> seg(-b, h / rows * i, w + b, h / rows * i) }
    ctx.add(drawLines(vertical, p.line, 1.0, .8), TOpt(span = .6, enterDY = -h * .1))
    ctx.add(drawLines(horizontal, p.line, 1.0, .8), TOpt(delay = .08, span = .6, enterDX = w * .1))
}

private val marginRule: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val fromLeft = tHash01(ctx.seed, 121, 127) > .5
    val x = if (fromLeft) w * .12 else w * .88
    ctx.add(drawPolygonFill(rectPolygon(x - 3, -b, 6.0, h + b * 2), p.tone4, .9, ctx.gradient), TOpt(span = .6, enterDY = h * .15))
    if (ctx.showDecor) {
        ctx.add(drawSquareMarks(List(3) { i -> TMark(x + if (fromLeft) 22.0 else -22.0, h * (.32 + i * .18), 7.0, 0.0) }, p.tone4, .8), TOpt(delay = .22, drift = true))
    }
}

private val dotDrift: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val spacing = max(22.0, sqrt(w * h / 1200))
    val marks = buildDotGrid(w + b, h + b, spacing, 2.4)
    val span = w + h
    val near = marks.filter { it.x + it.y > span * .5 }
    val far = marks.filter { it.x + it.y <= span * .5 && (it.x + it.y) % 2 < 1 }
    ctx.add(drawSquareMarks(near, p.tone4, .5), TOpt(span = .6, enterDX = w * .12))
    ctx.add(drawSquareMarks(far, p.tone4, .24), TOpt(delay = .08, span = .6, enterDX = -w * .12))
}

private val arcSweep: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val cx = w * if (tHash01(ctx.seed, 131, 137) > .5) 1.15 else -.15
    val cy = h * 1.05
    val base = hypot(w, h) * .42
    for (i in 0 until 5) {
        ctx.add(drawPolygonOutline(circlePolygon(cx, cy, base + i * base * .22, 72), p.tone4, if (i % 2 == 0) 1.8 else 1.0, .55),
            TOpt(delay = i * .05, span = .6, enterDY = h * .08))
    }
}

private val blankPage: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    ctx.add(drawLines(listOf(seg(w * .18, h * .7, w * .36, h * .7)), p.line, 1.4, .8), TOpt(span = .6, enterDX = -w * .12))
    if (ctx.showDecor) {
        ctx.add(drawPolyline(buildScribblePath(ctx.decor.scribbleSeed, 139, w * .82, h * .26, min(w, h) * .06, 2.0), p.tone4, 1.4, .6), TOpt(delay = .28, span = .6))
    }
}

// ---------------------------------------------------------------------------------------------
// 电影遮幅族：实心画框中间按真实像素比例挖出窗口

private class TWin(val x: Double, val y: Double, val w: Double, val h: Double)

private fun fitWindow(width: Double, height: Double, aspect: Double, fill: Double): TWin {
    val ww = min(width * fill, height * fill * aspect)
    val wh = ww / aspect
    return TWin((width - ww) / 2, (height - wh) / 2, ww, wh)
}

private fun addMatte(ctx: TCtx, hole: TWin, tone: Int) {
    val w = ctx.width; val h = ctx.height; val b = ctx.bleed
    val bars = listOf(
        Triple(rectPolygon(-b, -b, w + b * 2, hole.y + b), 0.0, -h * .2),
        Triple(rectPolygon(-b, hole.y + hole.h, w + b * 2, h - hole.y - hole.h + b), 0.0, h * .2),
        Triple(rectPolygon(-b, hole.y, hole.x + b, hole.h), -w * .2, 0.0),
        Triple(rectPolygon(hole.x + hole.w, hole.y, w - hole.x - hole.w + b, hole.h), w * .2, 0.0),
    )
    bars.forEachIndexed { i, (poly, dx, dy) ->
        ctx.add(drawPolygonFill(poly, tone, .96, ctx.gradient), TOpt(delay = i * .04, span = .5, enterDX = dx, enterDY = dy))
    }
    ctx.add(drawPolygonOutline(rectPolygon(hole.x, hole.y, hole.w, hole.h), ctx.palette.ink, 1.6, .5), TOpt(delay = .2, span = .5))
}

private fun addWindowWash(ctx: TCtx, hole: TWin, alpha: Double) {
    val poly = rectPolygon(hole.x, hole.y, hole.w, hole.h)
    ctx.add(drawPolygonFill(poly, ctx.palette.tone1, alpha, ctx.gradient), TOpt(span = .55))
    ctx.add(drawHatchFill(poly, buildHatchSpec(ctx.seed, 149, 1.5), ctx.palette.tone4, .2), TOpt(delay = .1, span = .6, grow = true))
}

private fun matte(aspect: Double, base: Double): TDrawer = { ctx ->
    val fill = base + (tHash01(ctx.seed, 157, 163) - .5) * .06
    val hole = fitWindow(ctx.width, ctx.height, aspect, fill)
    addWindowWash(ctx, hole, .35)
    addMatte(ctx, hole, ctx.palette.tone4)
    if (ctx.showDecor) {
        ctx.add(drawLines(listOf(
            seg(hole.x, hole.y - ctx.height * .05, hole.x, hole.y - ctx.height * .02),
            seg(hole.x + hole.w, hole.y + hole.h + ctx.height * .02, hole.x + hole.w, hole.y + hole.h + ctx.height * .05),
        ), ctx.palette.paper, 2.0, .6), TOpt(delay = .26, span = .5))
    }
}

private val cinemaTwin: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val inset = h * .16; val gutter = w * .04
    val left = TWin(w * .08, inset, w * .5, h - inset * 2)
    val right = TWin(left.x + left.w + gutter, inset + h * .1, w * .28, h - inset * 2 - h * .2)
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, w + b * 2, h + b * 2), p.tone4, .96, ctx.gradient), TOpt(span = .5))
    listOf(left, right).forEachIndexed { i, hole ->
        val poly = rectPolygon(hole.x, hole.y, hole.w, hole.h)
        ctx.add(drawPolygonFill(poly, p.tone1, if (i == 0) .4 else .85, ctx.gradient), TOpt(delay = i * .08, span = .55, enterDX = (if (i == 0) -1 else 1) * w * .14))
        ctx.add(drawPolygonOutline(poly, p.ink, 1.6, .5), TOpt(delay = .16 + i * .05, span = .5))
    }
    if (ctx.showDecor) {
        ctx.add(drawHatchFill(rectPolygon(right.x, right.y, right.w, right.h), buildHatchSpec(ctx.seed, 151), p.tone4, .35), TOpt(delay = .24, span = .6, grow = true))
    }
}

internal val TEMPERA_COMP_C: Map<String, TDrawer> = mapOf(
    "quiet-line" to quietLine, "starfield-dots" to starfieldDots, "ripple-lines" to rippleLines, "hair-grid" to hairGrid,
    "margin-rule" to marginRule, "dot-drift" to dotDrift, "arc-sweep" to arcSweep, "blank-page" to blankPage,
    "cinema-scope" to matte(2.39, .88), "cinema-wide" to matte(1.85, .84), "cinema-academy" to matte(1.33, .78),
    "cinema-square" to matte(1.0, .72), "cinema-portrait" to matte(.75, .72), "cinema-tall" to matte(.5625, .72),
    "cinema-twin" to cinemaTwin,
)
