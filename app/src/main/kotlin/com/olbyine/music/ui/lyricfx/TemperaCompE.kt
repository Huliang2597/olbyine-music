// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩构图：挖洞工具、镂空板族与仪表族（对应 compositions/temperaCutout.ts、temperaApertureCompositions.ts、temperaSignalCompositions.ts）。
// 洞是真的挖穿到底，露出底下的共享背景；字的排版区域贴着洞排，不压在洞上。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 挖洞工具

internal fun fieldPolygon(ctx: TCtx) = rectPolygon(-ctx.bleed, -ctx.bleed, ctx.width + ctx.bleed * 2, ctx.height + ctx.bleed * 2)

internal fun addCutField(ctx: TCtx, color: Int, holes: List<DoubleArray>, alpha: Double = .94, delay: Double = 0.0, span: Double = .5) {
    ctx.add(drawPolygonFillWithHoles(fieldPolygon(ctx), holes, color, alpha, ctx.gradient), TOpt(delay = delay, span = span))
}

internal fun addHoleLip(ctx: TCtx, hole: DoubleArray, width: Double = 2.4, alpha: Double = .85, delay: Double = .1) {
    ctx.add(drawPolygonOutline(hole, ctx.palette.ink, width, alpha), TOpt(delay = delay, span = .5))
}

internal fun axisRect(cx: Double, cy: Double, length: Double, width: Double, angle: Double) =
    rotatePolygon(rectPolygon(cx - length / 2, cy - width / 2, length, width), cx, cy, angle)

/** 通道角度取 flow 偏离垂直轴的一半：方向还在，横移减半。 */
internal fun channelAxis(ctx: TCtx): Double {
    val axis = (if (sin(ctx.flowAngle) >= 0) 1 else -1) * PI / 2
    return axis + (ctx.flowAngle - axis) * .5
}

/** 法向统一到 +x 半边。 */
internal fun acrossFlow(angle: Double): Pair<Double, Double> {
    val a = angle + PI / 2
    val s = if (cos(a) >= 0) 1 else -1
    return cos(a) * s to sin(a) * s
}

internal fun acrossPoint(ctx: TCtx, offset: Double): Pair<Double, Double> {
    val (ax, ay) = acrossFlow(channelAxis(ctx))
    return ctx.width / 2 + ax * offset to ctx.height / 2 + ay * offset
}

internal fun flowPoint(ctx: TCtx, distance: Double, offset: Double): Pair<Double, Double> {
    val (bx, by) = acrossPoint(ctx, offset)
    val a = channelAxis(ctx)
    return bx + cos(a) * distance to by + sin(a) * distance
}

internal fun flowSpan(ctx: TCtx) = hypot(ctx.width, ctx.height) * 1.6

// ---------------------------------------------------------------------------------------------
// 镂空板族

private val irisHole: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val cx = w * .68; val cy = h * .42; val r = unit * .3
    val hole = circlePolygon(cx, cy, r, 56)
    addCutField(ctx, p.tone3, listOf(hole))
    addHoleLip(ctx, hole, 3.0, .9, .08)
    ctx.add(drawPolygonFill(rectPolygon(-ctx.bleed, cy - unit * .035, cx - r * .7 + ctx.bleed, unit * .07), p.tone4, .9, ctx.gradient),
        TOpt(delay = .14, span = .55, enterDX = -w * .12))
    if (ctx.showDecor) ctx.add(drawRings(listOf(TDisc(cx, cy, r * 1.14)), p.tone4, 1.4, .6), TOpt(delay = .2, span = .5, drift = true))
}

private val slotRail: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val top = h * .22
    val slot = rectPolygon(-b, top, w + b * 2, h * .16)
    addCutField(ctx, p.tone4, listOf(slot))
    addHoleLip(ctx, slot, 2.4, .8, .1)
    ctx.add(drawPolygonFill(rectPolygon(w * .66, top - h * .06, w * .12, h * .28), p.tone2, .95, ctx.gradient), TOpt(delay = .16, span = .55, enterDY = -h * .1))
    ctx.add(drawLines(listOf(seg(-b, top + h * .22, w + b, top + h * .22)), p.tone2, 1.4, .55), TOpt(delay = .22, span = .5, enterDX = w * .14))
}

private val punchRow: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val r = min(w, h) * .028
    val holes = ArrayList<DoubleArray>()
    for (i in 0 until 9) {
        val x = w * (.08 + i * .105)
        holes += circlePolygon(x, h * .14, r, 20)
        holes += circlePolygon(x, h * .86, r, 20)
    }
    addCutField(ctx, p.tone3, holes)
    listOf(.22, .78).forEachIndexed { i, y ->
        ctx.add(drawLines(listOf(seg(0.0, h * y, w, h * y)), p.tone4, 1.6, .6), TOpt(delay = .12 + i * .04, span = .5, enterDX = (if (i == 0) 1 else -1) * w * .12))
    }
}

private val filmGate: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val gate = rectPolygon(w * .2, h * .1, w * .6, h * .52)
    val holes = arrayListOf(gate)
    for (i in 0 until 4) {
        val y = h * (.14 + i * .13)
        holes += rectPolygon(w * .08, y, w * .05, h * .06)
        holes += rectPolygon(w * .87, y, w * .05, h * .06)
    }
    addCutField(ctx, p.tone4, holes)
    addHoleLip(ctx, gate, 3.0, .9, .08)
    ctx.add(drawHatchFill(rectPolygon(w * .2, h * .68, w * .6, h * .1), buildHatchSpec(ctx.seed, 131, 1.2), p.tone2, .5), TOpt(delay = .18, span = .6, grow = true))
}

private val crossVent: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val cx = w * .5; val cy = h * .38
    val arm = min(w, h) * .3; val bar = min(w, h) * .1
    val cross = doubleArrayOf(
        cx - bar, cy - arm, cx + bar, cy - arm, cx + bar, cy - bar,
        cx + arm, cy - bar, cx + arm, cy + bar, cx + bar, cy + bar,
        cx + bar, cy + arm, cx - bar, cy + arm, cx - bar, cy + bar,
        cx - arm, cy + bar, cx - arm, cy - bar, cx - bar, cy - bar,
    )
    addCutField(ctx, p.tone3, listOf(cross))
    addHoleLip(ctx, cross, 2.6, .85, .1)
    if (ctx.showDecor) ctx.add(drawRings(listOf(TDisc(cx, cy, arm * 1.24)), p.tone4, 1.2, .5), TOpt(delay = .2, span = .5))
}

private val louvre: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val holes = List(6) { i ->
        val y = h * (.08 + i * .1)
        val lean = h * .03
        val th = h * (.05 - i * .004)
        doubleArrayOf(-b, y, w + b, y - lean, w + b, y - lean + th, -b, y + th)
    }
    addCutField(ctx, p.tone4, holes)
    ctx.add(drawPolygonFill(rectPolygon(w * .1, h * .72, w * .08, h * .2), p.tone2, .9, ctx.gradient), TOpt(delay = .2, span = .55, enterDY = h * .1))
}

private val ringEye: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val cx = w * .5; val cy = h * .5
    val inner = unit * .31; val outer = unit * .44
    val n = 12; val gap = .03
    val holes = List(n) { i -> annularSectorPolygon(cx, cy, inner, outer, i.toDouble() / n * PI * 2 + gap, (i + 1.0) / n * PI * 2 - gap, 8) }
    addCutField(ctx, p.tone3, holes)
    ctx.add(drawRings(listOf(TDisc(cx, cy, inner), TDisc(cx, cy, outer)), p.ink, 2.4, .85), TOpt(delay = .12, span = .5))
}

private val notchStack: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val holes = List(4) { i ->
        val s = unit * (.26 - i * .05)
        rectPolygon(w * (.6 + i * .06), h * (.1 + i * .19), s, s)
    }
    addCutField(ctx, p.tone4, holes)
    holes.forEachIndexed { i, hole -> addHoleLip(ctx, hole, 2.0, .75, .1 + i * .04) }
}

private val wedgeGap: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val ax = w * (.4 + tHash01(ctx.seed, 3, 137) * .2)
    val wedge = doubleArrayOf(w * .1, -b, w * .92, -b, ax, h * .56)
    addCutField(ctx, p.tone3, listOf(wedge))
    addHoleLip(ctx, wedge, 3.0, .9, .08)
    ctx.add(drawLines(listOf(seg(ax, h * .58, ax, h + b)), p.tone4, 1.6, .6), TOpt(delay = .18, span = .5, enterDY = h * .12))
}

private val dotSieve: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val holes = ArrayList<DoubleArray>()
    for (r in 0 until 6) for (c in 0 until 5) {
        val density = 1 - c / 4.5
        if (tHash01(ctx.seed, r * 9 + c, 139) > density) continue
        val x = w * (.06 + c * .105) + if (r % 2 == 0) 0.0 else w * .05
        holes += circlePolygon(x, h * (.1 + r * .16), unit * .045 * density + unit * .012, 18)
    }
    addCutField(ctx, p.tone2, holes, alpha = .92)
}

// ---------------------------------------------------------------------------------------------
// 仪表族：规矩的装饰围着一个重心块

private fun addField(ctx: TCtx, color: Int, alpha: Double = .92) {
    ctx.add(drawPolygonFill(fieldPolygon(ctx), color, alpha, ctx.gradient), TOpt(span = .5))
}

private val CORNERS = listOf(
    doubleArrayOf(.2, .32, 1.0, 1.0), doubleArrayOf(.8, .32, -1.0, 1.0), doubleArrayOf(.2, .68, 1.0, -1.0), doubleArrayOf(.8, .68, -1.0, -1.0),
)

private val sightMark: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val cx = w * .5; val cy = h * .5
    addField(ctx, p.tone1)
    ctx.add(drawLines(listOf(seg(-b, cy, w + b, cy), seg(cx, -b, cx, h + b)), p.tone4, 1.4, .6), TOpt(delay = .04, span = .55, enterDX = w * .1))
    ctx.add(drawPolygonFill(rectPolygon(w * .24, h * .36, w * .52, h * .28), p.tone3, .94, ctx.gradient), TOpt(delay = .1, span = .55, enterDY = h * .06))
    ctx.add(drawPolygonOutline(rectPolygon(w * .2, h * .32, w * .6, h * .36), p.ink, 2.4, .85), TOpt(delay = .16, span = .5))
    if (ctx.showDecor) CORNERS.forEachIndexed { i, c ->
        val x = w * c[0]; val y = h * c[1]
        ctx.add(drawLines(listOf(seg(x, y, x + c[2] * w * .04, y), seg(x, y, x, y + c[3] * h * .05)), p.ink, 3.0, .8), TOpt(delay = .2 + i * .03, span = .5))
    }
}

private val dialScale: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val cx = w * .5; val cy = h * .5
    addField(ctx, p.tone2)
    ctx.add(drawPolygonFill(annularSectorPolygon(cx, cy, unit * .34, unit * .44, 0.0, PI * 2 - .006, 60), p.tone4, .92, ctx.gradient), TOpt(delay = .05, span = .6))
    val ticks = List(24) { i ->
        val a = i / 24.0 * PI * 2
        val inner = unit * if (i % 6 == 0) .46 else .475
        seg(cx + cos(a) * inner, cy + sin(a) * inner, cx + cos(a) * unit * .5, cy + sin(a) * unit * .5)
    }
    ctx.add(drawLines(ticks, p.ink, 1.6, .7), TOpt(delay = .14, span = .55))
    val pointer = .4 + tHash01(ctx.seed, 5, 149) * .5
    ctx.add(drawPolygonFill(axisRect(cx + cos(pointer * PI * 2) * unit * .2, cy + sin(pointer * PI * 2) * unit * .2, unit * .4, unit * .035, pointer * PI * 2), p.ink, .9),
        TOpt(delay = .2, span = .5))
}

private val chevronRun: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    val focus = 2
    addField(ctx, p.tone1)
    for (i in 0 until 5) {
        val y = h * (.02 + i * .24)
        val rise = h * .12; val th = h * .07
        val chevron = doubleArrayOf(-b, y, w * .5, y - rise, w + b, y, w + b, y + th, w * .5, y - rise + th, -b, y + th)
        ctx.add(drawPolygonFill(chevron, if (i == focus) p.tone4 else p.tone3, if (i == focus) .95 else .7, ctx.gradient), TOpt(delay = i * .04, span = .55, enterDY = -h * .12))
    }
}

private val tallyColumn: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val x = w * .82
    addField(ctx, p.tone1)
    val marks = List(11) { i -> seg(x, h * (.1 + i * .075), x + w * if (i % 4 == 0) .12 else .06, h * (.1 + i * .075)) }
    ctx.add(drawLines(marks, p.tone4, 2.4, .75), TOpt(delay = .06, span = .6, enterDX = w * .1))
    ctx.add(drawPolygonFill(rectPolygon(x - w * .02, h * .4, w * .16, h * .12), p.tone4, .95, ctx.gradient), TOpt(delay = .16, span = .55, enterDX = w * .14))
    ctx.add(drawLines(listOf(seg(x, h * .06, x, h * .92)), p.ink, 1.6, .6), TOpt(delay = .2, span = .5))
}

private val gridFocus: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val left = w * .08; val top = h * .12; val cw = w * .84 / 4; val ch = h * .76 / 3
    fun cell(c: Int, r: Int) = rectPolygon(left + cw * c, top + ch * r, cw, ch)
    addCutField(ctx, p.tone2, listOf(cell(0, 0), cell(3, 2)))
    addHoleLip(ctx, cell(0, 0), 2.0, .7, .1)
    addHoleLip(ctx, cell(3, 2), 2.0, .7, .14)
    ctx.add(drawPolygonFill(cell(3, 0), p.tone4, .95, ctx.gradient), TOpt(delay = .08, span = .55, enterDX = w * .08))
    val lines = ArrayList<TSeg>()
    for (c in 0..4) lines += seg(left + cw * c, top, left + cw * c, top + ch * 3)
    for (r in 0..3) lines += seg(left, top + ch * r, left + cw * 4, top + ch * r)
    ctx.add(drawLines(lines, p.tone4, 1.2, .6), TOpt(delay = .16, span = .55))
}

private val axisCaps: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val cx = w * .5; val cy = h * .42
    val bar = axisRect(cx, cy, flowSpan(ctx), unit * .22, ctx.flowAngle)
    val port = circlePolygon(cx, cy, unit * .08, 32)
    addCutField(ctx, p.tone1, listOf(port), alpha = .92)
    ctx.add(drawPolygonFillWithHoles(bar, listOf(port), p.tone4, .94, ctx.gradient), TOpt(delay = .05, span = .6))
    ctx.add(drawRings(listOf(TDisc(cx, cy, unit * .08)), p.ink, 2.4, .85), TOpt(delay = .12, span = .5))
    listOf(1.0, -1.0).forEachIndexed { i, side ->
        val d = unit * .46
        val capX = cx + cos(ctx.flowAngle) * d * side
        val capY = cy + sin(ctx.flowAngle) * d * side
        ctx.add(drawPolygonFill(axisRect(capX, capY, unit * .1, unit * .34, ctx.flowAngle), p.ink, .85), TOpt(delay = .16 + i * .04, span = .5))
    }
}

private val strobeSlats: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette; val b = ctx.bleed
    addField(ctx, p.tone1)
    var cursor = w * .03
    listOf(.06, .03, .09, .04, .34, .04, .08, .03, .06).forEachIndexed { i, f ->
        val wide = f > .2
        ctx.add(drawPolygonFill(rectPolygon(cursor, -b, w * f, h + b * 2), if (wide) p.tone2 else p.tone4, if (wide) .9 else .85, ctx.gradient),
            TOpt(delay = i * .03, span = .55, enterDY = (if (i % 2 == 0) 1 else -1) * h * .14))
        cursor += w * (f + .02)
    }
}

private val offsetPlate: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val unit = min(w, h)
    val step = unit * .06
    val hx = w * .72; val hy = h * .36
    val hole = circlePolygon(hx, hy, unit * .05, 28)
    addCutField(ctx, p.tone1, listOf(hole), alpha = .9)
    listOf(p.tone2, p.tone3, p.tone4).forEachIndexed { i, tone ->
        val plate = rectPolygon(w * .2 + step * i, h * .2 + step * i, w * .5, h * .5)
        ctx.add(drawPolygonFillWithHoles(plate, listOf(hole), tone, if (i == 2) .95 else .8, ctx.gradient), TOpt(delay = i * .06, span = .55, enterDX = -step * 2, enterDY = -step))
    }
    ctx.add(drawRings(listOf(TDisc(hx, hy, unit * .05)), p.ink, 2.0, .8), TOpt(delay = .22, span = .5))
}

private val radialComb: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val hx = w * 1.06; val hy = h * 1.1
    val reach = hypot(w, h) * 1.3
    addField(ctx, p.tone2)
    val rays = List(11) { i -> val a = PI + .16 + i * .062; seg(hx, hy, hx + cos(a) * reach, hy + sin(a) * reach) }
    ctx.add(drawLines(rays, p.tone4, 2.6, .8), TOpt(delay = .06, span = .6))
    val s = PI + .44; val e = PI + .56
    ctx.add(drawPolygonFill(doubleArrayOf(hx, hy, hx + cos(s) * reach, hy + sin(s) * reach, hx + cos(e) * reach, hy + sin(e) * reach), p.tone4, .95, ctx.gradient),
        TOpt(delay = .14, span = .6))
    if (ctx.showDecor) ctx.add(drawHatchFill(rectPolygon(w * .06, h * .08, w * .2, h * .14), buildHatchSpec(ctx.seed, 151), p.tone4, .4), TOpt(delay = .24, span = .6, grow = true))
}

private val bracketTarget: TDrawer = { ctx ->
    val w = ctx.width; val h = ctx.height; val p = ctx.palette
    val box = rectPolygon(w * .28, h * .54, w * .44, h * .34)
    addCutField(ctx, p.tone3, listOf(box))
    addHoleLip(ctx, box, 2.4, .85, .08)
    val arm = min(w, h) * .08
    listOf(doubleArrayOf(.28, .54, 1.0, 1.0), doubleArrayOf(.72, .54, -1.0, 1.0), doubleArrayOf(.28, .88, 1.0, -1.0), doubleArrayOf(.72, .88, -1.0, -1.0))
        .forEachIndexed { i, c ->
            val x = w * c[0] + c[2] * w * .03
            val y = h * c[1] + c[3] * h * .04
            ctx.add(drawLines(listOf(seg(x, y, x + c[2] * arm, y), seg(x, y, x, y + c[3] * arm)), p.ink, 3.5, .9), TOpt(delay = .12 + i * .04, span = .5, enterDX = c[2] * w * .05))
        }
    ctx.add(drawLines(listOf(seg(w * .1, h * .44, w * .9, h * .44)), p.tone4, 1.6, .6), TOpt(delay = .24, span = .5, enterDX = -w * .1))
}

internal val TEMPERA_COMP_E: Map<String, TDrawer> = mapOf(
    "iris-hole" to irisHole, "slot-rail" to slotRail, "punch-row" to punchRow, "film-gate" to filmGate, "cross-vent" to crossVent,
    "louvre-slats" to louvre, "ring-eye" to ringEye, "notch-stack" to notchStack, "wedge-gap" to wedgeGap, "dot-sieve" to dotSieve,
    "sight-mark" to sightMark, "dial-scale" to dialScale, "chevron-run" to chevronRun, "tally-column" to tallyColumn,
    "grid-focus" to gridFocus, "axis-caps" to axisCaps, "strobe-slats" to strobeSlats, "offset-plate" to offsetPlate,
    "radial-comb" to radialComb, "bracket-target" to bracketTarget,
)
