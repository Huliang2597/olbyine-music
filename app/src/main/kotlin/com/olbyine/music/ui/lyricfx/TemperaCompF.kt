// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：通道族与巨石族（对应 temperaCorridorCompositions.ts、temperaMonolithKit.ts、temperaMonolithCompositions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 通道族

private fun channel(ctx: TCtx, offset: Double, width: Double): DoubleArray {
    val (cx, cy) = acrossPoint(ctx, offset)
    return axisRect(cx, cy, flowSpan(ctx), width, channelAxis(ctx))
}

private fun addRails(ctx: TCtx, offset: Double, width: Double, alpha: Double = .55) {
    val angle = channelAxis(ctx)
    val half = flowSpan(ctx) / 2
    listOf(-1.0, 1.0).forEachIndexed { index, side ->
        val (sx, sy) = flowPoint(ctx, -half, offset + side * width)
        val (ex, ey) = flowPoint(ctx, half, offset + side * width)
        ctx.add(drawLines(listOf(seg(sx, sy, ex, ey)), ctx.palette.tone4, 1.4, alpha),
            TOpt(delay = .18 + index * .03, span = .5, enterDX = cos(angle) * ctx.width * .08, enterDY = sin(angle) * ctx.height * .08))
    }
}

private val flowChannel: TDrawer = { ctx ->
    val w = ctx.width; val unit = min(w, ctx.height)
    val slot = channel(ctx, w * .26, unit * .3)
    addCutField(ctx, ctx.palette.tone3, listOf(slot))
    addHoleLip(ctx, slot, 2.6, .85, .08)
    addRails(ctx, w * .26, unit * .19)
}

private val twinChannel: TDrawer = { ctx ->
    val w = ctx.width; val unit = min(w, ctx.height)
    val slots = listOf(channel(ctx, -w * .34, unit * .16), channel(ctx, w * .34, unit * .16))
    addCutField(ctx, ctx.palette.tone4, slots)
    slots.forEachIndexed { i, s -> addHoleLip(ctx, s, 2.4, .8, .1 + i * .04) }
}

private val reedRun: TDrawer = { ctx ->
    val w = ctx.width; val unit = min(w, ctx.height)
    val slots = ArrayList<DoubleArray>()
    for (side in listOf(-1.0, 1.0)) for (i in 0 until 4) slots += channel(ctx, side * w * (.22 + i * .08), unit * .035)
    addCutField(ctx, ctx.palette.tone2, slots, alpha = .9)
    addRails(ctx, 0.0, w * .17, .4)
}

private val taperChannel: TDrawer = { ctx ->
    val w = ctx.width; val unit = min(w, ctx.height)
    val half = flowSpan(ctx) / 2
    val wide = unit * .24; val narrow = unit * .06; val offset = w * .24
    val pts = listOf(flowPoint(ctx, -half, offset - wide), flowPoint(ctx, -half, offset + wide), flowPoint(ctx, half, offset + narrow), flowPoint(ctx, half, offset - narrow))
    val slot = DoubleArray(8).also { a -> pts.forEachIndexed { i, (x, y) -> a[i * 2] = x; a[i * 2 + 1] = y } }
    addCutField(ctx, ctx.palette.tone3, listOf(slot))
    addHoleLip(ctx, slot, 2.6, .85, .08)
}

private val chainPorts: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val unit = min(w, h)
    val offset = w * .28; val spacing = h * .26
    val ports = listOf(-1.5, -.5, .5, 1.5).map { flowPoint(ctx, it * spacing, offset) }
    addCutField(ctx, p.tone4, ports.map { (x, y) -> circlePolygon(x, y, unit * .11, 40) })
    ctx.add(drawRings(ports.map { (x, y) -> TDisc(x, y, unit * .11) }, p.ink, 2.4, .85), TOpt(delay = .1, span = .55))
    val (hx, hy) = flowPoint(ctx, -spacing * 2.4, offset)
    val (tx, ty) = flowPoint(ctx, spacing * 2.4, offset)
    ctx.add(drawLines(listOf(seg(hx, hy, tx, ty)), p.tone2, 1.6, .6), TOpt(delay = .18, span = .5))
}

private val dashChannel: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val unit = min(w, h)
    val offset = w * .24; val step = h * .32; val angle = channelAxis(ctx)
    val slots = listOf(-1.5, -.5, .5, 1.5).map { i -> val (cx, cy) = flowPoint(ctx, i * step, offset); axisRect(cx, cy, step * .72, unit * .22, angle) }
    addCutField(ctx, ctx.palette.tone3, slots)
    slots.forEachIndexed { i, s -> addHoleLip(ctx, s, 2.2, .8, .08 + i * .03) }
}

private val windowRun: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val unit = min(w, h)
    val offset = w * .27; val step = h * .36; val angle = channelAxis(ctx)
    val slots = listOf(-1.5, -.5, .5, 1.5).map { i ->
        val (cx, cy) = flowPoint(ctx, i * step, offset)
        val size = unit * .2
        rotatePolygon(roundedRectPolygon(cx - size, cy - size * .62, size * 2, size * 1.24, size * .3), cx, cy, angle + PI / 2)
    }
    addCutField(ctx, ctx.palette.tone4, slots)
    slots.forEachIndexed { i, s -> addHoleLip(ctx, s, 2.4, .85, .08 + i * .03) }
}

private val bridgeSpan: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val unit = min(w, h)
    val slot = channel(ctx, 0.0, unit * .62)
    addCutField(ctx, p.tone4, listOf(slot))
    addHoleLip(ctx, slot, 2.6, .8, .08)
    val band = axisRect(w / 2, h / 2, flowSpan(ctx), h * .46, channelAxis(ctx) + PI / 2)
    ctx.add(drawPolygonFill(band, p.tone3, .95, ctx.gradient), TOpt(delay = .12, span = .6, enterDX = -w * .16))
    ctx.add(drawPolygonOutline(band, p.ink, 2.0, .7), TOpt(delay = .2, span = .5, enterDX = w * .1))
}

private val braidChannel: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val unit = min(w, h)
    val angle = channelAxis(ctx); val pitch = h * .42
    val slots = ArrayList<DoubleArray>()
    for (side in listOf(-1.0, 1.0)) for (i in -1..1) {
        val (cx, cy) = flowPoint(ctx, i * pitch + side * pitch * .5, side * w * .32)
        slots += axisRect(cx, cy, pitch * .78, unit * .16, angle)
    }
    addCutField(ctx, ctx.palette.tone3, slots)
    slots.forEachIndexed { i, s -> addHoleLip(ctx, s, 2.2, .8, .08 + i * .025) }
}

private val portLadder: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val unit = min(w, h)
    val offset = w * .3
    val slot = channel(ctx, offset, unit * .14)
    addCutField(ctx, p.tone2, listOf(slot))
    addHoleLip(ctx, slot, 2.2, .8, .08)
    val rungs = List(9) { i ->
        val d = (i - 4) * h * .13
        val long = i % 3 == 0
        val (ix, iy) = flowPoint(ctx, d, offset - unit * .09)
        val (ox, oy) = flowPoint(ctx, d, offset - unit * if (long) .22 else .15)
        seg(ix, iy, ox, oy)
    }
    ctx.add(drawLines(rungs, p.tone4, 2.0, .7), TOpt(delay = .14, span = .6))
}

// ---------------------------------------------------------------------------------------------
// 巨石工具

internal fun addMass(
    ctx: TCtx, polygon: DoubleArray, color: Int, alpha: Double = .95, delay: Double = .04, span: Double = .6,
    enterDX: Double = 0.0, enterDY: Double = 0.0, edge: Boolean = true, edgeWidth: Double = 2.4,
) {
    ctx.add(drawPolygonFill(polygon, color, alpha, ctx.gradient), TOpt(delay = delay, span = span, enterDX = enterDX, enterDY = enterDY))
    if (!edge) return
    ctx.add(drawPolygonOutline(polygon, ctx.palette.ink, edgeWidth, .8), TOpt(delay = delay + .06, span = .5, enterDX = enterDX * .6, enterDY = enterDY * .6))
}

internal fun addGround(ctx: TCtx, color: Int, alpha: Double = .94) {
    ctx.add(drawPolygonFill(fieldPolygon(ctx), color, alpha, ctx.gradient), TOpt(span = .5))
}

internal fun addFaceRuling(ctx: TCtx, face: DoubleArray, salt: Int, color: Int = ctx.palette.tone4, alpha: Double = .5) {
    ctx.add(drawHatchFill(face, buildHatchSpec(ctx.seed, salt, .7), color, alpha), TOpt(delay = .16, span = .65, grow = true))
}

internal fun addSurveyLines(ctx: TCtx, count: Int = 3, salt: Int = 211) {
    val w = ctx.width; val h = ctx.height; val b = ctx.bleed
    val lines = List(max(1, count)) { i ->
        val anchor = h * (.16 + ((i * .31 + (ctx.seed % 7) * .04) % .7))
        val lean = h * if (i % 2 == 0) .22 else -.16
        seg(-b, anchor - lean, w + b, anchor + lean)
    }
    ctx.add(drawLines(lines, ctx.palette.paper, 1.0, .45), TOpt(delay = .2 + (salt % 3) * .02, span = .7, enterDX = w * .2))
}

internal fun addCornerTicks(ctx: TCtx) {
    val w = ctx.width; val h = ctx.height
    val inset = min(w, h) * .06; val arm = min(w, h) * .05
    listOf(1.0 to 1.0, -1.0 to -1.0).forEachIndexed { i, (sx, sy) ->
        val x = if (sx > 0) inset else w - inset
        val y = if (sy > 0) inset else h - inset
        ctx.add(drawLines(listOf(seg(x, y, x + sx * arm, y), seg(x, y, x, y + sy * arm)), ctx.palette.paper, 1.6, .6), TOpt(delay = .26 + i * .04, span = .5))
    }
}

internal fun addWireTrace(ctx: TCtx, cx: Double, cy: Double, radius: Double) {
    val group = ctx.createGroup(0.0, cx, cy)
    ctx.add(drawPolyline(buildScribblePath(ctx.decor.scribbleSeed, 199, 0.0, 0.0, radius, 1.0), ctx.palette.paper, 1.2, .4), TOpt(delay = .3, span = .6, drift = true), group)
}

// ---------------------------------------------------------------------------------------------
// 巨石族

private val apexMass: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val ax = w * (.46 + tHash01(ctx.seed, 3, 227) * .12); val ay = h * .38
    addGround(ctx, p.tone1)
    addMass(ctx, doubleArrayOf(-b, h + b, ax, ay, w + b, h + b), p.tone3, enterDY = h * .1)
    addFaceRuling(ctx, doubleArrayOf(ax, ay, w + b, h + b, ax + w * .24, h + b), 229)
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) {
        addCornerTicks(ctx)
        addWireTrace(ctx, w * .12, h * .84, min(w, h) * .09)
    }
}

private val ziggurat: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    val tones = listOf(p.tone4, p.tone3, p.tone3, p.tone2)
    for (course in 0 until 4) {
        val half = w * (.44 - course * .09)
        val top = h * (.9 - course * .13) - h * .13
        addMass(ctx, rectPolygon(w / 2 - half, top, half * 2, h * .13 + b), tones[course], delay = .04 + course * .05, enterDY = h * .08, edgeWidth = 2.0)
    }
    addSurveyLines(ctx, 2)
    if (ctx.showDecor) addCornerTicks(ctx)
}

private val slabWall: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val edge = w * .36
    addGround(ctx, p.tone1)
    addMass(ctx, rectPolygon(edge, -b, w - edge + b, h + b * 2), p.tone3, edge = false)
    ctx.add(drawLines(listOf(seg(edge, -b, edge, h + b)), p.ink, 3.5, .9), TOpt(delay = .1, span = .55, enterDX = w * .06))
    addFaceRuling(ctx, rectPolygon(w * .62, h * .1, w * .3, h * .8), 233)
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) addWireTrace(ctx, w * .16, h * .24, min(w, h) * .08)
}

private val cantilever: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    addMass(ctx, rectPolygon(.16 * w, h * .5, w * .1, h * .5 + b), p.tone4, delay = .02, enterDY = h * .1, edge = false)
    addMass(ctx, rectPolygon(-b, h * .34, w * .78 + b, h * .16), p.tone3, delay = .08, enterDX = -w * .14)
    addFaceRuling(ctx, rectPolygon(w * .3, h * .36, w * .44, h * .12), 239, p.paper, .35)
    addSurveyLines(ctx, 2)
    if (ctx.showDecor) addCornerTicks(ctx)
}

private val pylonPair: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val bay = rectPolygon(w * .26, h * .3, w * .48, h * .7 + b)
    addCutField(ctx, p.tone1, listOf(bay), alpha = .94)
    addHoleLip(ctx, bay, 2.0, .6, .12)
    listOf(.1, .74).forEachIndexed { i, x ->
        addMass(ctx, rectPolygon(w * x, h * .28, w * .16, h * .72 + b), p.tone4, delay = .04 + i * .05, enterDY = h * .08, edgeWidth = 2.0)
    }
    addMass(ctx, rectPolygon(w * .04, h * .14, w * .92, h * .16), p.tone3, delay = .14, enterDY = -h * .1)
    addSurveyLines(ctx, 2)
}

private val bunkerSlit: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val slit = rectPolygon(-b, h * .62, w + b * 2, h * .06)
    addCutField(ctx, p.tone1, listOf(slit), alpha = .94)
    ctx.add(drawPolygonFill(rectPolygon(-b, h * .34, w + b * 2, h * .28), p.tone4, .95, ctx.gradient), TOpt(delay = .05, span = .6, enterDY = -h * .08))
    ctx.add(drawPolygonFill(rectPolygon(-b, h * .68, w + b * 2, h * .32 + b), p.tone4, .95, ctx.gradient), TOpt(delay = .08, span = .6, enterDY = h * .1))
    ctx.add(drawLines(listOf(seg(-b, h * .34, w + b, h * .34)), p.ink, 3.0, .85), TOpt(delay = .14, span = .5))
    addFaceRuling(ctx, rectPolygon(w * .08, h * .72, w * .36, h * .2), 241, p.paper, .3)
    addSurveyLines(ctx, 2)
}

private val plinthStack: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addGround(ctx, p.tone1)
    addMass(ctx, rectPolygon(w * .06, h * .72, w * .88, h * .28 + b), p.tone4, edgeWidth = 2.0)
    addMass(ctx, rectPolygon(w * .16, h * .52, w * .68, h * .2), p.tone3, delay = .08, edgeWidth = 2.0)
    addMass(ctx, rectPolygon(w * .28, h * .34, w * .44, h * .18), p.tone2, delay = .14, enterDY = h * .06)
    addFaceRuling(ctx, rectPolygon(w * .2, h * .76, w * .6, h * .16), 243)
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) addCornerTicks(ctx)
}

private val buttressRun: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val band = rectPolygon(-b, h * .42, w + b * 2, h * .58 + b)
    addCutField(ctx, p.tone1, listOf(band), alpha = .94)
    for (i in 0 until 5) {
        val left = w * (i * .2 + .01)
        addMass(ctx, doubleArrayOf(left, h + b, left + w * .09, h * .42, left + w * .17, h + b), if (i % 2 == 0) p.tone4 else p.tone3,
            delay = .04 + i * .04, enterDY = h * .12, edgeWidth = 2.0)
    }
    ctx.add(drawLines(listOf(seg(-b, h * .42, w + b, h * .42)), p.ink, 2.4, .8), TOpt(delay = .2, span = .5, enterDX = -w * .1))
    addSurveyLines(ctx, 2)
}

private val voidCore: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val core = rectPolygon(w * .22, h * .34, w * .56, h * .46)
    addCutField(ctx, p.tone3, listOf(core), alpha = .95)
    addHoleLip(ctx, core, 3.5, .9, .08)
    addFaceRuling(ctx, rectPolygon(w * .04, h * .36, w * .14, h * .42), 247, p.tone4, .45)
    addSurveyLines(ctx, 3)
    if (ctx.showDecor) {
        addCornerTicks(ctx)
        addWireTrace(ctx, w * .86, h * .86, min(w, h) * .08)
    }
}

private val shearBlock: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val left = w * .14; val right = w * .86; val top = h * .2; val bottom = h * .8
    val cutTop = w * .56; val cutBottom = w * .44
    addGround(ctx, p.tone1)
    addMass(ctx, doubleArrayOf(left, top, cutTop, top, cutBottom, bottom, left, bottom), p.tone3, enterDX = -w * .08, enterDY = -h * .03, edgeWidth = 2.0)
    addMass(ctx, doubleArrayOf(cutTop + w * .03, top + h * .04, right, top + h * .04, right, bottom + h * .04, cutBottom + w * .03, bottom + h * .04), p.tone4,
        delay = .1, enterDX = w * .08, enterDY = h * .03, edgeWidth = 2.0)
    addSurveyLines(ctx, 2)
    if (ctx.showDecor) ctx.add(drawPolygonOutline(rectPolygon(w * .1, h * .16, w * .8, h * .68), p.paper, 1.2, .35), TOpt(delay = .28, span = .55))
}

internal val TEMPERA_COMP_F: Map<String, TDrawer> = mapOf(
    "flow-channel" to flowChannel, "twin-channel" to twinChannel, "reed-run" to reedRun, "taper-channel" to taperChannel,
    "chain-ports" to chainPorts, "dash-channel" to dashChannel, "window-run" to windowRun, "bridge-span" to bridgeSpan,
    "braid-channel" to braidChannel, "port-ladder" to portLadder,
    "apex-mass" to apexMass, "ziggurat" to ziggurat, "slab-wall" to slabWall, "cantilever" to cantilever, "pylon-pair" to pylonPair,
    "bunker-slit" to bunkerSlit, "plinth-stack" to plinthStack, "buttress-run" to buttressRun, "void-core" to voidCore,
    "shear-block" to shearBlock,
)
