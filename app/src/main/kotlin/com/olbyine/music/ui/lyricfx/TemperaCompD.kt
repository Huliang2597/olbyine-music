// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：圆滑族（对应 compositions/temperaCharmCompositions.ts）。底面整块平涂，圆形放在上面，每个形状都留墨线描边。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private fun addField(ctx: TCtx, color: Int, alpha: Double = .92) {
    val b = ctx.bleed
    ctx.add(drawPolygonFill(rectPolygon(-b, -b, ctx.width + b * 2, ctx.height + b * 2), color, alpha, ctx.gradient), TOpt(span = .5))
}

private val bubbleDrift: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    addField(ctx, p.tone1)
    val big = buildDiscField(ctx.seed, 11, w, h, 8, unit * .115)
    val small = buildDiscField(ctx.seed, 17, w, h, 13, unit * .042)
    ctx.add(drawDiscs(big, p.tone3, .88, ctx.gradient), TOpt(delay = .05, span = .6, enterDY = h * .16, drift = true))
    ctx.add(drawRings(big, p.ink, 2.0, .55), TOpt(delay = .12, span = .55, enterDY = h * .12))
    ctx.add(drawDiscs(small, p.tone4, .7), TOpt(delay = .18, span = .6, enterDY = h * .22, drift = true))
    if (ctx.showDecor) {
        ctx.add(drawDiscs(big.take(2).map { TDisc(it.x - it.radius * .36, it.y - it.radius * .36, it.radius * .16) }, p.paper, .85), TOpt(delay = .28, drift = true))
    }
}

private val cloudWindow: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val cx = w / 2; val cy = h * .52; val rx = w * .3; val ry = h * .3
    addField(ctx, p.tone3)
    val cloud = lobedPolygon(cx, cy, rx, ry, 9, .1)
    ctx.add(drawPolygonFill(lobedPolygon(cx, cy + h * .025, rx * 1.05, ry * 1.05, 9, .1), p.tone4, .5), TOpt(delay = .04, span = .6))
    ctx.add(drawPolygonFill(cloud, p.paper, .96, ctx.gradient), TOpt(delay = .08, span = .55))
    ctx.add(drawPolygonOutline(cloud, p.ink, 2.4, .85), TOpt(delay = .12, span = .5))
    if (ctx.showDecor) {
        ctx.add(drawDiscs(listOf(TDisc(cx - rx * 1.16, cy + ry * .66, unit * .035), TDisc(cx - rx * 1.32, cy + ry * .9, unit * .02)), p.paper, .92, ctx.gradient),
            TOpt(delay = .22, drift = true))
    }
}

private val heartBurst: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val lean = if (tHash01(ctx.seed, 3, 83) > .5) 1.0 else -1.0
    val cx = w * .5; val cy = h * .52; val rx = w * .32; val ry = h * .4
    addField(ctx, p.tone4, .94)
    val main = rotatePolygon(heartPolygon(cx, cy, rx, ry), cx, cy, lean * .06)
    ctx.add(drawPolygonFill(rotatePolygon(heartPolygon(cx + lean * w * .022, cy + h * .025, rx, ry), cx, cy, lean * .06), p.tone2, .6), TOpt(delay = .04, span = .6))
    ctx.add(drawPolygonFill(main, p.paper, .95, ctx.gradient), TOpt(delay = .08, span = .55, enterDY = h * .1))
    ctx.add(drawPolygonOutline(main, p.ink, 3.0, .9), TOpt(delay = .14, span = .5, enterDY = h * .08))
    listOf(.4, .24).forEachIndexed { i, s ->
        val x = if (lean > 0) w * (.88 + i * .08) else w * (.12 - i * .08)
        val y = h * (.24 + i * .42)
        val g = ctx.createGroup(0.0, x, y)
        ctx.add(drawPolygonFill(rotatePolygon(heartPolygon(0.0, 0.0, rx * s, ry * s), 0.0, 0.0, -lean * .22), p.tone2, .9, ctx.gradient),
            TOpt(delay = .2 + i * .06, span = .5, enterDX = lean * w * .12, drift = true), g)
    }
}

private val sparkleField: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    addField(ctx, p.tone1, .88)
    val seeds = buildDiscField(ctx.seed, 23, w, h, 9, unit * .07)
    seeds.take(5).forEachIndexed { i, d ->
        val star = starPolygon(0.0, 0.0, d.radius, d.radius * .16, 4, tHash01(ctx.seed, i, 29) * .9)
        val g = ctx.createGroup(0.0, d.x, d.y)
        ctx.add(drawPolygonFill(star, p.tone4, .9, ctx.gradient), TOpt(delay = .06 + i * .05, span = .5, drift = true), g)
    }
    ctx.add(drawDiscs(seeds.drop(5).map { TDisc(it.x, it.y, it.radius * .22) }, p.tone4, .7), TOpt(delay = .24, span = .55, drift = true))
    ctx.add(drawLines(listOf(seg(w * .08, h * .74, w * .92, h * .72)), p.tone4, 1.2, .5), TOpt(delay = .3, span = .5, enterDX = -w * .12))
}

private val petalArc: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val fromLeft = tHash01(ctx.seed, 5, 89) > .5
    val hubX = if (fromLeft) -w * .1 else w * 1.1
    val hubY = h * .12
    val rx = w * .26; val ry = h * .085
    addField(ctx, p.tone2)
    for (i in 0 until 5) {
        val base = ellipsePolygon(hubX + if (fromLeft) rx else -rx, hubY, rx, ry, 28)
        val petal = rotatePolygon(base, hubX, hubY, (if (fromLeft) 1 else -1) * (.18 + i * .3))
        ctx.add(drawPolygonFill(petal, if (i % 2 == 0) p.tone3 else p.tone1, .9, ctx.gradient), TOpt(delay = i * .05, span = .55, enterDY = -h * .1))
        ctx.add(drawPolygonOutline(petal, p.ink, 1.6, .5), TOpt(delay = .06 + i * .05, span = .5))
    }
    val hub = ctx.createGroup(0.0, hubX, hubY)
    ctx.add(drawPolygonFill(lobedPolygon(0.0, 0.0, w * .11, w * .11, 6, .34), p.tone4, .9, ctx.gradient), TOpt(delay = .28, span = .5, drift = true), hub)
    if (ctx.showDecor) {
        ctx.add(drawDiscs(List(3) { i ->
            TDisc(if (fromLeft) w * (.78 + i * .07) else w * (.22 - i * .07), h * (.7 + i * .1), h * (.03 - i * .006))
        }, p.tone4, .75, ctx.gradient), TOpt(delay = .32, span = .5, drift = true))
    }
}

private val scallopBand: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addField(ctx, p.tone1, .9)
    val top = scallopBandPolygon(-b, w + b, -b, h * .28, 9)
    val bottom = scallopBandPolygon(-b, w + b, h + b, h * .72, 9)
    ctx.add(drawPolygonFill(top, p.tone3, .92, ctx.gradient), TOpt(delay = .04, span = .55, enterDY = -h * .18))
    ctx.add(drawPolygonFill(bottom, p.tone4, .92, ctx.gradient), TOpt(delay = .1, span = .55, enterDY = h * .18))
    ctx.add(drawPolygonOutline(top, p.ink, 2.0, .75), TOpt(delay = .14, span = .5, enterDY = -h * .12))
    ctx.add(drawPolygonOutline(bottom, p.ink, 2.0, .75), TOpt(delay = .18, span = .5, enterDY = h * .12))
    if (ctx.showDecor) {
        val pitch = (w + b * 2) / 9
        ctx.add(drawDiscs(List(5) { i -> TDisc(-b + pitch * (i + 2), h * .28, min(w, h) * .018) }, p.ink, .7), TOpt(delay = .26, drift = true))
    }
}

private val ribbonLoop: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val sag = h * (.06 + tHash01(ctx.seed, 7, 97) * .05) * (if (tHash01(ctx.seed, 9, 97) > .5) 1 else -1)
    addField(ctx, p.tone2)
    val band = arcRibbonPolygon(-b, w + b, h * .5, h * .3, sag)
    val echo = arcRibbonPolygon(-b, w + b, h * .68, h * .06, -sag)
    ctx.add(drawPolygonFill(echo, p.tone4, .7, ctx.gradient), TOpt(delay = .04, span = .6, enterDX = -w * .16))
    ctx.add(drawPolygonFill(band, p.paper, .95, ctx.gradient), TOpt(delay = .08, span = .55, enterDX = w * .18))
    ctx.add(drawPolygonOutline(band, p.ink, 2.6, .85), TOpt(delay = .14, span = .5, enterDX = w * .14))
    val knotX = w * if (tHash01(ctx.seed, 11, 97) > .5) .24 else .76
    val knotY = h * .5 + sin((knotX + b) / (w + b * 2) * PI) * sag
    val bow = ctx.createGroup(0.0, knotX, knotY)
    listOf(-1.0, 1.0).forEachIndexed { i, side ->
        val loop = rotatePolygon(ellipsePolygon(side * w * .055, 0.0, w * .05, h * .07, 26), 0.0, 0.0, side * .3)
        ctx.add(drawPolygonFill(loop, p.tone4, .92, ctx.gradient), TOpt(delay = .2 + i * .04, span = .5, enterDX = side * w * .06), bow)
        ctx.add(drawPolygonOutline(loop, p.ink, 2.0, .8), TOpt(delay = .24 + i * .04, span = .5), bow)
    }
    val knot = roundedRectPolygon(-w * .018, -h * .035, w * .036, h * .07, h * .02)
    ctx.add(drawPolygonFill(knot, p.tone4, .95, ctx.gradient), TOpt(delay = .28, span = .5), bow)
    ctx.add(drawPolygonOutline(knot, p.ink, 2.0, .85), TOpt(delay = .3, span = .5), bow)
}

private val roundPlate: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    addField(ctx, p.tone3)
    val plate = roundedRectPolygon(w * .16, h * .24, w * .68, h * .52, unit * .11)
    val inner = roundedRectPolygon(w * .19, h * .29, w * .62, h * .42, unit * .08)
    ctx.add(drawPolygonFill(plate, p.paper, .95, ctx.gradient), TOpt(delay = .05, span = .55, enterDY = h * .06))
    ctx.add(drawHatchFill(inner, buildHatchSpec(ctx.seed, 101, 1.3), p.tone2, .35), TOpt(delay = .1, span = .6, grow = true))
    ctx.add(drawPolygonOutline(plate, p.ink, 3.0, .9), TOpt(delay = .12, span = .5))
    ctx.add(drawPolygonOutline(inner, p.tone4, 1.2, .55), TOpt(delay = .16, span = .5))
    if (ctx.showDecor) {
        val r = unit * .016
        ctx.add(drawDiscs(listOf(TDisc(w * .22, h * .3, r), TDisc(w * .78, h * .3, r), TDisc(w * .22, h * .7, r), TDisc(w * .78, h * .7, r)), p.ink, .75),
            TOpt(delay = .22, span = .5))
    }
}

private val haloBurst: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val cx = w * (.44 + tHash01(ctx.seed, 13, 103) * .12)
    val cy = h * .5
    val reach = hypot(w, h) * .7
    val wedges = 14
    addField(ctx, p.tone1)
    var i = 0
    while (i < wedges) {
        val a = i.toDouble() / wedges * PI * 2 + tHash01(ctx.seed, i, 107) * .09
        val s = .11
        ctx.add(drawPolygonFill(doubleArrayOf(cx, cy, cx + cos(a - s) * reach, cy + sin(a - s) * reach, cx + cos(a + s) * reach, cy + sin(a + s) * reach), p.tone3, .55, ctx.gradient),
            TOpt(delay = .04 + i * .012, span = .6))
        i += 2
    }
    ctx.add(drawPolygonFill(ellipsePolygon(cx, cy, unit * .34, unit * .34, 48), p.paper, .94, ctx.gradient), TOpt(delay = .14, span = .55))
    listOf(.34 to 3.0, .44 to 1.4).forEachIndexed { k, (sc, stroke) ->
        ctx.add(drawRings(listOf(TDisc(cx, cy, unit * sc)), p.ink, stroke, .75), TOpt(delay = .2 + k * .06, span = .5, drift = true))
    }
}

internal val TEMPERA_COMP_D: Map<String, TDrawer> = mapOf(
    "bubble-drift" to bubbleDrift, "cloud-window" to cloudWindow, "heart-burst" to heartBurst, "sparkle-field" to sparkleField,
    "petal-arc" to petalArc, "scallop-band" to scallopBand, "ribbon-loop" to ribbonLoop, "round-plate" to roundPlate, "halo-burst" to haloBurst,
)
