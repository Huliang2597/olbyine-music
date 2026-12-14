// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：地形族与物语族（对应 temperaTerrainCompositions.ts、temperaMonogatariCompositions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// ---------------------------------------------------------------------------------------------
// 地形族

private val ridgeLine: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val lift = tHash01(ctx.seed, 5, 251) * .06
    addGround(ctx, p.tone1)
    addMass(ctx, doubleArrayOf(
        -b, h * (.68 + lift), w * .34, h * (.4 + lift), w * .62, h * (.58 + lift),
        w + b, h * (.34 + lift), w + b, h + b, -b, h + b,
    ), p.tone3, enterDY = h * .08)
    addFaceRuling(ctx, doubleArrayOf(w * .34, h * (.42 + lift), w * .62, h * (.6 + lift), w * .62, h + b, w * .34, h + b), 253, p.tone4, .45)
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) {
        addCornerTicks(ctx)
        addWireTrace(ctx, w * .1, h * .86, min(w, h) * .08)
    }
}

private val chasm: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addCutField(ctx, p.tone1, listOf(rectPolygon(w * .46, -b, w * .1, h + b * 2)), alpha = .94)
    addMass(ctx, rectPolygon(-b, h * .3, w * .46 + b, h * .7 + b), p.tone3, enterDX = -w * .1, edgeWidth = 2.0)
    addMass(ctx, rectPolygon(w * .56, h * .2, w * .44 + b, h * .8 + b), p.tone4, delay = .08, enterDX = w * .1, edgeWidth = 2.0)
    addSurveyLines(ctx, 2)
}

private val overhang: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    addMass(ctx, rectPolygon(-b, -b, w + b * 2, h * .34 + b), p.tone4, enterDY = -h * .1, edgeWidth = 3.0)
    addMass(ctx, rectPolygon(w * .72, h * .34, w * .28 + b, h * .66 + b), p.tone3, delay = .08, enterDX = w * .1, edge = false)
    ctx.add(drawPolygonFill(rectPolygon(-b, h * .34, w + b * 2, h * .14), p.tone2, .5, ctx.gradient), TOpt(delay = .16, span = .6))
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) addCornerTicks(ctx)
}

private val stepWell: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val shaft = rectPolygon(w * .36, h * .6, w * .28, h * .4 + b)
    addCutField(ctx, p.tone2, listOf(shaft), alpha = .94)
    listOf(doubleArrayOf(.14, .3, .72), doubleArrayOf(.24, .44, .52)).forEachIndexed { i, (x, y, ww) ->
        ctx.add(drawPolygonFillWithHoles(rectPolygon(w * x, h * y, w * ww, h * (1 - y) + b), listOf(shaft), if (i == 0) p.tone3 else p.tone4, .95, ctx.gradient),
            TOpt(delay = .06 + i * .06, span = .6, enterDY = h * .06))
    }
    addHoleLip(ctx, shaft, 3.0, .85, .18)
    addSurveyLines(ctx, 2)
}

private val pierRow: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addCutField(ctx, p.tone1, listOf(rectPolygon(-b, h * .46, w + b * 2, h * .54 + b)), alpha = .94)
    listOf(.04, .28, .52, .76).forEachIndexed { i, x ->
        addMass(ctx, rectPolygon(w * x, h * .46, w * .14, h * .54 + b), p.tone4, delay = .06 + i * .04, enterDY = h * .1, edge = false)
    }
    addMass(ctx, rectPolygon(-b, h * .32, w + b * 2, h * .16), p.tone3, delay = .02, enterDX = -w * .12, edgeWidth = 2.0)
    addSurveyLines(ctx, 2)
}

private val revetment: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    addMass(ctx, doubleArrayOf(-b, h * .72, w * .62, h * .3, w + b, h * .34, w + b, h + b, -b, h + b), p.tone3, enterDY = h * .1)
    val ribs = List(9) { i ->
        val x = w * (.04 + i * .11)
        val top = h * (.72 - (x / (w * .62)) * .42)
        seg(x, max(top, h * .3) + h * .03, x - w * .03, h + b)
    }
    ctx.add(drawLines(ribs, p.tone4, 2.4, .5), TOpt(delay = .16, span = .65))
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) addCornerTicks(ctx)
}

private val towerCrop: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    addMass(ctx, rectPolygon(w * .58, h * .18, w * .42 + b, h * .82 + b), p.tone4, enterDX = w * .08, enterDY = h * .06, edgeWidth = 3.0)
    addFaceRuling(ctx, rectPolygon(w * .62, h * .26, w * .12, h * .6), 257, p.paper, .3)
    addSurveyLines(ctx, 2)
    if (ctx.showDecor) {
        addWireTrace(ctx, w * .2, h * .7, min(w, h) * .1)
        addCornerTicks(ctx)
    }
}

private val lintel: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    addMass(ctx, rectPolygon(-b, h * .4, w + b * 2, h * .2), p.tone3, enterDX = -w * .16, edgeWidth = 3.0)
    listOf(.18, .66).forEachIndexed { i, x ->
        addMass(ctx, rectPolygon(w * x, h * .6, w * .16, h * .12), p.tone4, delay = .12 + i * .04, enterDY = h * .06, edge = false)
    }
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) addCornerTicks(ctx)
}

private val rubbleFan: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val hubX = -w * .12; val hubY = h * 1.12
    addGround(ctx, p.tone1)
    for (i in 0 until 5) {
        val angle = -1.24 + i * .19 + tHash01(ctx.seed, i, 259) * .05
        val reach = hypot(w, h) * (.5 + i * .09)
        val slab = rectPolygon(hubX + reach * .34, hubY - h * .06, reach * .5, h * .12 + i * 8)
        addMass(ctx, rotatePolygon(slab, hubX, hubY, angle), if (i % 2 == 0) p.tone3 else p.tone4,
            delay = .04 + i * .05, enterDX = -w * .06, enterDY = h * .06, edgeWidth = 2.0)
    }
    addSurveyLines(ctx, 2)
}

private val gnomon: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    ctx.add(drawPolygonFill(doubleArrayOf(w * .42, h * .86, w + b, h * .6, w + b, h * .78, w * .46, h * .94), p.tone2, .6, ctx.gradient),
        TOpt(delay = .1, span = .65, enterDX = w * .1))
    addMass(ctx, doubleArrayOf(w * .3, h + b, w * .36, h * .16, w * .42, h * .16, w * .46, h + b), p.tone4, delay = .04, enterDY = h * .08, edgeWidth = 2.0)
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) {
        addCornerTicks(ctx)
        addWireTrace(ctx, w * .8, h * .82, min(w, h) * .08)
    }
}

// ---------------------------------------------------------------------------------------------
// 物语族：整屏一色，几乎不放装饰，字是主角

private fun addField(ctx: TCtx, tone: Int) {
    ctx.add(drawPolygonFill(fieldPolygon(ctx), tone, 1.0, ctx.gradient), TOpt(span = .45))
}

private fun pickField(ctx: TCtx) = if (tHash01(ctx.seed, 167, 173) > .5) ctx.palette.tone4 else ctx.palette.tone1

private val monogatariCard: TDrawer = { ctx ->
    addField(ctx, pickField(ctx))
    if (ctx.showDecor) ctx.add(drawLines(listOf(seg(ctx.width * .12, ctx.height * .9, ctx.width * .88, ctx.height * .9)), ctx.palette.paper, 1.2, .45),
        TOpt(delay = .22, span = .6, enterDX = ctx.width * .15))
}

private val monogatariRule: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addField(ctx, pickField(ctx))
    val y = h * (.62 + tHash01(ctx.seed, 179, 181) * .08)
    ctx.add(drawPolygonFill(rectPolygon(-b, y, w + b * 2, h * .012), p.paper, .85, ctx.gradient), TOpt(delay = .12, span = .55, enterDX = -w * .3))
    if (ctx.showDecor) ctx.add(drawLines(listOf(seg(-b, y + h * .05, w + b, y + h * .05)), p.paper, 1.0, .35), TOpt(delay = .2, span = .6, enterDX = w * .2))
}

private val monogatariEdge: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val field = pickField(ctx)
    addField(ctx, field)
    val band = w * (.1 + tHash01(ctx.seed, 191, 193) * .05)
    val fromLeft = tHash01(ctx.seed, 197, 199) > .5
    val spine = rectPolygon(if (fromLeft) -b else w - band, -b, band + b, h + b * 2)
    ctx.add(drawPolygonFill(spine, if (field == p.tone4) p.tone1 else p.tone4, .95, ctx.gradient),
        TOpt(delay = .1, span = .55, enterDX = (if (fromLeft) -1 else 1) * w * .2))
    if (ctx.showDecor) ctx.add(drawHatchFill(spine, buildHatchSpec(ctx.seed, 211), p.paper, .2), TOpt(delay = .18, span = .6, grow = true))
}

private val monogatariStack: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val b = ctx.bleed
    addField(ctx, pickField(ctx))
    val column = w * .5
    ctx.add(drawLines(listOf(seg((w - column) / 2, -b, (w - column) / 2, h + b), seg((w + column) / 2, -b, (w + column) / 2, h + b)), ctx.palette.paper, 1.1, .4),
        TOpt(delay = .14, span = .6, enterDY = h * .12))
}

private val monogatariFlash: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    addField(ctx, p.tone4)
    if (ctx.showDecor) ctx.add(drawCrossMarks(buildCrossRow(ctx.seed, 223, w * .1, h * .18, 4, w * .05, 10.0), p.paper, 2.4, .6),
        TOpt(delay = .2, span = .5, enterDX = -w * .1))
}

internal val TEMPERA_COMP_G: Map<String, TDrawer> = mapOf(
    "ridge-line" to ridgeLine, "chasm" to chasm, "overhang" to overhang, "step-well" to stepWell, "pier-row" to pierRow,
    "revetment" to revetment, "tower-crop" to towerCrop, "lintel" to lintel, "rubble-fan" to rubbleFan, "gnomon" to gnomon,
    "monogatari-card" to monogatariCard, "monogatari-rule" to monogatariRule, "monogatari-edge" to monogatariEdge,
    "monogatari-stack" to monogatariStack, "monogatari-flash" to monogatariFlash,
)
