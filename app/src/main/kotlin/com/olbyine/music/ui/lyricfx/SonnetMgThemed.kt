// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁主图形 24–47（对应 sonnetThemedShotMg.ts、sonnetThemedShotMgPrimitives.ts、sonnetShotMgFlora.ts、
// sonnetShotMgBotanical.ts、sonnetShotMgArchitecture.ts、sonnetShotMgLandscape.ts、sonnetOpenFrameShotMg.ts）：
// 24–35 主题图形（山茶、郁金香田、野花、蕨、银杏、攀藤、温室、塔、街景立面、梯田、山湖、海崖），
// 36–47 开放框（角弧、虚线轨道、碎片、地平线束、半花环、侧标尺、斜流、角落花枝、点阵窗、开口雷达、笔刷、缝线角）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 主图形绘制参数（AdditionalSonnetMgOptions）。seed 用 Double，和上游 JS 的数值运算一致。 */
internal class SMgOpts(
    val t: SAnimG,
    val variant: Int,
    val radius: Double,
    val width: Double,
    val height: Double,
    val seed: Double,
    val primary: Int,
    val secondary: Int,
)

internal const val SONNET_THEMED_GEO_START = 24
internal const val SONNET_OPEN_GEO_START = 36

/** JS 里数字当条件用：非 0 为真。 */
internal fun jsTrue(v: Double) = v != 0.0

internal class SMgBleed(val x: Double, val y: Double)
internal fun sonnetMgBleed(width: Double, height: Double, radius: Double) = SMgBleed(max(radius * .92, width * .64), max(radius * .92, height * .64))

private fun tracePolygon(t: SAnimG, pts: List<DoubleArray>): SAnimG {
    pts.forEachIndexed { i, p -> if (i == 0) t.moveTo(p[0], p[1]) else t.lineTo(p[0], p[1]) }
    return t.lineTo(pts[0][0], pts[0][1])
}

internal fun sFillPolygon(t: SAnimG, pts: List<DoubleArray>, color: Int, alpha: Double) = tracePolygon(t, pts).fill(color, alpha)
internal fun sStrokePolygon(t: SAnimG, pts: List<DoubleArray>, color: Int, alpha: Double, width: Double = 1.5) = tracePolygon(t, pts).stroke(color, width, alpha)

private fun sPt(x: Double, y: Double) = doubleArrayOf(x, y)

internal fun sDrawLeaf(t: SAnimG, x: Double, y: Double, length: Double, width: Double, angle: Double, color: Int, fillAlpha: Double) {
    val dx = cos(angle)
    val dy = sin(angle)
    val nx = -dy
    val ny = dx
    val tipX = x + dx * length
    val tipY = y + dy * length
    t.moveTo(x, y)
        .quadraticCurveTo(x + dx * length * .45 + nx * width, y + dy * length * .45 + ny * width, tipX, tipY)
        .quadraticCurveTo(x + dx * length * .45 - nx * width, y + dy * length * .45 - ny * width, x, y)
        .fill(color, fillAlpha)
    t.moveTo(x, y)
        .quadraticCurveTo(x + dx * length * .45 + nx * width, y + dy * length * .45 + ny * width, tipX, tipY)
        .quadraticCurveTo(x + dx * length * .45 - nx * width, y + dy * length * .45 - ny * width, x, y)
        .stroke(color, 1.5, min(.8, fillAlpha * 3.2))
    t.moveTo(x, y).lineTo(tipX, tipY).stroke(color, 1.0, .32)
}

internal fun sDrawPetal(t: SAnimG, cx: Double, cy: Double, length: Double, width: Double, angle: Double, color: Int, fillAlpha: Double) =
    sDrawLeaf(t, cx, cy, length, width, angle, color, fillAlpha)

// ---------------------------------------------------------------------------------------------
// 花卉

private fun camellia(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val turn = (o.seed % 12) * PI / 72
    for (ring in 0 until 3) {
        val count = 7 + ring * 4
        for (index in 0 until count) {
            val angle = turn + (index.toDouble() / count) * PI * 2 + ring * .12
            sDrawPetal(t, 0.0, 0.0, r * (.28 + ring * .15), r * (.075 + ring * .018), angle, if (ring == 1) o.secondary else o.primary, .07 + ring * .045)
        }
    }
    t.circle(0.0, 0.0, r * .1).fill(o.secondary, .22)
    t.circle(0.0, 0.0, r * .13).stroke(o.primary, 3.0, .68)
}

private fun tulipField(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val direction = if (o.seed % 2 == 0.0) 1.0 else -1.0
    for (index in 0 until 7) {
        val x = (-.66 + index * .22) * r
        val top = (-.3 + ((o.seed + index * 5) % 5) * .085) * r
        val bottom = r * .68
        t.moveTo(x, bottom).bezierCurveTo(x + r * .04 * direction, r * .28, x - r * .05 * direction, top + r * .12, x, top)
            .stroke(if (index % 2 != 0) o.secondary else o.primary, 2.0, .5)
        sDrawLeaf(t, x, r * .24, r * .26, r * .055, if (index % 2 != 0) -2.7 else -.45, o.primary, .1)
        val bloom = if (index % 3 == 0) o.secondary else o.primary
        t.moveTo(x, top + r * .14)
            .quadraticCurveTo(x - r * .18, top - r * .04, x - r * .11, top - r * .2)
            .lineTo(x, top - r * .1)
            .lineTo(x + r * .11, top - r * .2)
            .quadraticCurveTo(x + r * .18, top - r * .04, x, top + r * .14)
            .fill(bloom, .12 + (index % 3) * .045)
        t.moveTo(x, top + r * .14)
            .quadraticCurveTo(x - r * .18, top - r * .04, x - r * .11, top - r * .2)
            .lineTo(x, top - r * .1).lineTo(x + r * .11, top - r * .2)
            .quadraticCurveTo(x + r * .18, top - r * .04, x, top + r * .14)
            .stroke(bloom, 2.0, .65)
    }
}

private fun wildflower(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (stem in 0 until 9) {
        val x = (-.72 + stem * .18) * r
        val lean = (((o.seed + stem * 7) % 9) - 4) * r * .018
        val flowerY = (-.45 + ((o.seed + stem * 3) % 6) * .08) * r
        t.moveTo(x, r * .72).quadraticCurveTo(x - lean, r * .12, x + lean, flowerY)
            .stroke(if (stem % 2 != 0) o.secondary else o.primary, 1.5, .42)
        for (petal in 0 until 5) {
            val angle = (petal / 5.0) * PI * 2 - PI / 2
            sDrawPetal(t, x + lean, flowerY, r * .105, r * .032, angle, if (stem % 3 != 0) o.primary else o.secondary, .1)
        }
        t.circle(x + lean, flowerY, r * .025).fill(o.secondary, .48)
    }
}

// ---------------------------------------------------------------------------------------------
// 植物

private fun fern(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val tilt = (if (jsTrue(o.seed % 2)) 1.0 else -1.0) * .18
    t.moveTo(-r * .12, r * .72)
        .bezierCurveTo(-r * .04, r * .2, r * .12, -r * .24, r * .02, -r * .72)
        .stroke(o.primary, 3.0, .62)
    for (index in 0 until 13) {
        val ratio = index / 13.0
        val x = -r * .12 + r * .14 * ratio
        val y = r * (.63 - ratio * 1.23)
        val length = r * (.3 - abs(ratio - .5) * .18)
        sDrawLeaf(t, x, y, length, length * .22, PI + tilt - ratio * .25, if (index % 3 != 0) o.primary else o.secondary, .09 + ratio * .05)
        sDrawLeaf(t, x, y, length, length * .22, -tilt + ratio * .25, if (index % 3 != 0) o.secondary else o.primary, .07 + ratio * .04)
    }
}

private fun ginkgo(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val direction = if (o.seed % 2 == 0.0) 1.0 else -1.0
    t.moveTo(-r * .72 * direction, r * .55)
        .bezierCurveTo(-r * .25 * direction, r * .16, r * .08 * direction, -r * .12, r * .65 * direction, -r * .5)
        .stroke(o.primary, 5.0, .38)
    for (index in 0 until 8) {
        val ratio = index / 7.0
        val x = (-.58 + ratio * 1.12) * r * direction
        val y = (.4 - ratio * .78 + sin(index * 1.8) * .08) * r
        val angle = -1.1 + (index % 3) * .7
        val size = r * (.13 + (index % 4) * .018)
        t.moveTo(x, y).lineTo(x + cos(angle) * size * .7, y + sin(angle) * size * .7).stroke(o.secondary, 1.5, .42)
        val cx = x + cos(angle) * size
        val cy = y + sin(angle) * size
        t.moveTo(cx, cy).arc(cx, cy, size, angle + PI * .1, angle + PI * .9).lineTo(cx, cy)
            .fill(if (index % 2 != 0) o.primary else o.secondary, .09 + (index % 3) * .04)
        t.moveTo(cx, cy).arc(cx, cy, size, angle + PI * .1, angle + PI * .9).lineTo(cx, cy).stroke(o.primary, 1.5, .58)
    }
}

private fun climbingVine(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val mirror = if (o.seed % 2 == 0.0) 1.0 else -1.0
    for (vine in 0 until 3) {
        val offset = (vine - 1) * r * .3
        t.moveTo(offset, r * .76)
            .bezierCurveTo(offset + r * .5 * mirror, r * .38, offset - r * .48 * mirror, -r * .1, offset + r * .22 * mirror, -r * .76)
            .stroke(if (vine == 1) o.secondary else o.primary, if (vine == 1) 3.0 else 1.5, .46)
        for (leaf in 0 until 5) {
            val ratio = (leaf + 1) / 6.0
            val x = offset + sin(ratio * PI * 4 + vine) * r * .16
            val y = r * (.7 - ratio * 1.36)
            sDrawLeaf(t, x, y, r * .2, r * .055, if (leaf % 2 != 0) -.25 else PI + .25, if (leaf % 2 != 0) o.secondary else o.primary, .08 + vine * .035)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 建筑

private fun greenhouse(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val direction = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val shell = listOf(sPt(-r * .7, r * .58), sPt(-r * .7, -r * .12), sPt(0.0, -r * .62), sPt(r * .7, -r * .12), sPt(r * .7, r * .58))
    sFillPolygon(t, shell, o.primary, .055)
    sStrokePolygon(t, shell, o.primary, .68, 3.0)
    t.moveTo(0.0, -r * .62).lineTo(0.0, r * .58).stroke(o.secondary, 2.0, .5)
    for (pane in -3..3) {
        val x = pane * r * .18
        t.moveTo(x, r * .58).lineTo(x * .38, -r * (.58 - abs(pane) * .04)).stroke(if (pane % 2 != 0) o.secondary else o.primary, 1.0, .32)
    }
    val doorX = r * .2 * direction
    t.rect(doorX - r * .13, r * .08, r * .26, r * .5).fill(o.secondary, .1)
    t.rect(doorX - r * .13, r * .08, r * .26, r * .5).stroke(o.secondary, 2.0, .62)
    t.moveTo(-bleed.x, r * .58).lineTo(-r * .7, r * .58).stroke(o.primary, 1.0, .3)
    t.moveTo(r * .7, r * .58).lineTo(bleed.x, r * .58).stroke(o.primary, 1.0, .3)
}

private fun pagoda(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val lean = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val bleed = sonnetMgBleed(o.width, o.height, r)
    for (floor in 0 until 4) {
        val y = r * (.47 - floor * .27)
        val hw = r * (.5 - floor * .075)
        val roof = listOf(sPt(-hw * 1.18, y), sPt(-hw, y - r * .11), sPt(0.0, y - r * .19), sPt(hw, y - r * .11), sPt(hw * 1.18, y))
        val c = if (floor % 2 != 0) o.secondary else o.primary
        sFillPolygon(t, roof, c, .07 + floor * .025)
        sStrokePolygon(t, roof, c, .58, 2.0)
        t.rect(-hw * .68, y, hw * 1.36, r * .17).fill(o.primary, .035 + floor * .018)
        t.rect(-hw * .68, y, hw * 1.36, r * .17).stroke(o.primary, 1.0, .36)
    }
    t.moveTo(0.0, -r * .62).lineTo(r * .035 * lean, -r * .78).stroke(o.secondary, 3.0, .65)
    t.moveTo(-bleed.x, r * .64).lineTo(-r * .52, r * .64).stroke(o.secondary, 1.0, .22)
    t.moveTo(r * .52, r * .64).lineTo(bleed.x, r * .64).stroke(o.secondary, 1.0, .22)
}

private fun cityFacade(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val heights = doubleArrayOf(.52, .88, .66, 1.08, .74, .94, .58)
    val bw = r * .205
    heights.forEachIndexed { index, ratio ->
        val x = r * (-.73 + index * .24)
        val h = r * ratio
        val color = if (index % 3 == 1) o.secondary else o.primary
        t.rect(x, r * .62 - h, bw, h).fill(color, .045 + (index % 3) * .035)
        t.rect(x, r * .62 - h, bw, h).stroke(color, if (index == 3) 3.0 else 1.5, .5)
        for (row in 0 until floor(ratio * 6).toInt()) {
            for (column in 0 until 2) {
                if ((row + column + index + o.seed) % 3 == 0.0) {
                    t.rect(x + r * (.035 + column * .085), r * .53 - h + row * r * .13, r * .045, r * .055)
                        .fill(if (column != 0) o.secondary else o.primary, .2)
                }
            }
        }
    }
    t.moveTo(-bleed.x, r * .63).lineTo(bleed.x, r * .63).stroke(o.primary, 4.0, .48)
}

// ---------------------------------------------------------------------------------------------
// 风景

private fun terraces(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val direction = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val bleed = sonnetMgBleed(o.width, o.height, r)
    for (band in 0 until 7) {
        val y = r * (-.5 + band * .16)
        val amp = r * (.09 + band * .012)
        val c = if (band % 2 != 0) o.secondary else o.primary
        t.moveTo(-bleed.x, y)
            .bezierCurveTo(-r * .35, y + amp * direction, r * .08, y - amp * direction, bleed.x, y + amp * .35)
            .lineTo(bleed.x, y + r * .12)
            .bezierCurveTo(r * .12, y + r * .04, -r * .3, y + r * .2, -bleed.x, y + r * .12)
            .fill(c, .025 + band * .018)
        t.moveTo(-bleed.x, y)
            .bezierCurveTo(-r * .35, y + amp * direction, r * .08, y - amp * direction, bleed.x, y + amp * .35)
            .stroke(c, if (band % 3 == 0) 2.5 else 1.0, .34 + band * .04)
    }
}

private fun mountainLake(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val shift = (((o.seed % 7) - 3) / 3) * r * .04
    val back = listOf(sPt(-bleed.x, r * .1), sPt(-r * .42, -r * .46), sPt(-r * .14, -r * .16), sPt(r * .22, -r * .62), sPt(bleed.x, r * .1))
    val front = listOf(sPt(-bleed.x, r * .22), sPt(-r * .28 + shift, -r * .2), sPt(r * .06, r * .05), sPt(r * .48 + shift, -r * .28), sPt(bleed.x, r * .22))
    sFillPolygon(t, back, o.secondary, .07)
    sStrokePolygon(t, back, o.secondary, .46, 1.5)
    sFillPolygon(t, front, o.primary, .12)
    sStrokePolygon(t, front, o.primary, .66, 2.5)
    for (line in 0 until 7) {
        val y = r * (.28 + line * .07)
        val inset = r * (.08 + (line % 3) * .08)
        t.moveTo(-bleed.x + inset, y).lineTo(bleed.x - inset, y).stroke(if (line % 2 != 0) o.secondary else o.primary, 1.0, .2 + line * .035)
    }
    t.circle(-r * .48, -r * .48, r * .1).fill(o.secondary, .14)
    t.circle(-r * .48, -r * .48, r * .13).stroke(o.secondary, 2.0, .5)
}

private fun coastalCliff(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val d = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val cliff = listOf(sPt(-bleed.x * d, bleed.y), sPt(-r * .78 * d, -r * .1), sPt(-r * .5 * d, -r * .34), sPt(-r * .18 * d, r * .08), sPt(r * .08 * d, r * .58))
    sFillPolygon(t, cliff, o.primary, .11)
    sStrokePolygon(t, cliff, o.primary, .62, 2.5)
    val towerX = -r * .5 * d
    t.rect(towerX - r * .09, -r * .42, r * .18, r * .45).fill(o.secondary, .12)
    t.rect(towerX - r * .09, -r * .42, r * .18, r * .45).stroke(o.secondary, 2.0, .7)
    t.moveTo(towerX - r * .14, -r * .42).lineTo(towerX, -r * .56).lineTo(towerX + r * .14, -r * .42).fill(o.secondary, .2)
    t.moveTo(towerX - r * .14, -r * .42).lineTo(towerX, -r * .56).lineTo(towerX + r * .14, -r * .42).lineTo(towerX - r * .14, -r * .42)
        .stroke(o.secondary, 2.0, .72)
    for (wave in 0 until 6) {
        val y = r * (.14 + wave * .1)
        t.moveTo(-r * .05 * d, y).quadraticCurveTo(r * .35 * d, y - r * .08, bleed.x * d, y)
            .stroke(if (wave % 2 != 0) o.secondary else o.primary, if (wave % 3 == 0) 2.0 else 1.0, .26 + wave * .045)
    }
}

private val THEMED: List<(SMgOpts) -> Unit> = listOf(
    ::camellia, ::tulipField, ::wildflower, ::fern, ::ginkgo, ::climbingVine,
    ::greenhouse, ::pagoda, ::cityFacade, ::terraces, ::mountainLake, ::coastalCliff,
)

internal fun drawThemedSonnetMg(o: SMgOpts): Boolean {
    val f = THEMED.getOrNull(o.variant - SONNET_THEMED_GEO_START) ?: return false
    f(o)
    return true
}

// ---------------------------------------------------------------------------------------------
// 开放框

private const val TAU = PI * 2

private fun rot(x: Double, y: Double, a: Double) = doubleArrayOf(x * cos(a) - y * sin(a), x * sin(a) + y * cos(a))

private fun openArcBrackets(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bx = o.width * .34
    val by = o.height * .34
    val arcR = r * .17
    val corners = listOf(
        doubleArrayOf(-bx, -by, PI, PI * 1.5), doubleArrayOf(bx, -by, -PI / 2, 0.0),
        doubleArrayOf(bx, by, 0.0, PI / 2), doubleArrayOf(-bx, by, PI / 2, PI),
    )
    corners.forEachIndexed { index, c ->
        t.arc(c[0], c[1], arcR, c[2], c[3]).stroke(if (index % 2 != 0) o.secondary else o.primary, 3.0, .6)
        t.arc(c[0], c[1], arcR * .72, c[2], c[3]).stroke(o.primary, 1.0, .3)
        t.moveTo(c[0] - 5, c[1]).lineTo(c[0] + 5, c[1]).stroke(o.primary, 1.0, .5)
        t.moveTo(c[0], c[1] - 5).lineTo(c[0], c[1] + 5).stroke(o.primary, 1.0, .5)
    }
    val dot = (o.seed % 8) * TAU / 8
    t.circle(cos(dot) * r * .5, sin(dot) * r * .5, r * .02).fill(o.secondary, .7)
}

private fun dashedOrbits(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (ring in 0 until 3) {
        val rr = r * (.32 + ring * .18)
        val dashes = 12 + ring * 4
        val offset = o.seed * .13 + ring * .7
        val span = (TAU / dashes) * .55
        for (dash in 0 until dashes) {
            val start = offset + (dash.toDouble() / dashes) * TAU
            t.arc(0.0, 0.0, rr, start, start + span).stroke(if (ring == 1) o.secondary else o.primary, if (ring == 1) 1.0 else 2.0, .28 + ring * .06)
        }
    }
    val m = o.seed * .31
    t.circle(cos(m) * r * .68, sin(m) * r * .68, r * .022).fill(o.primary, .75)
    t.circle(cos(m + PI) * r * .5, sin(m + PI) * r * .5, r * .016).fill(o.secondary, .6)
    t.circle(0.0, 0.0, r * .05).stroke(o.primary, 1.5, .5)
}

private fun openFragments(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (index in 0 until 5) {
        val angle = (index / 5.0) * TAU + o.seed * .05
        val distance = r * (.42 + ((o.seed + index * 7) % 30) / 100)
        val cx = cos(angle) * distance
        val cy = sin(angle) * distance * .8
        val size = r * (.07 + ((o.seed + index * 13) % 20) / 200)
        val rotation = o.seed * .11 + index * .9
        val p = listOf(rot(-size, -size, rotation), rot(size, -size, rotation), rot(size, size, rotation), rot(-size, size, rotation))
        t.moveTo(cx + p[0][0], cy + p[0][1])
        for (k in 1 until p.size) t.lineTo(cx + p[k][0], cy + p[k][1])
        t.stroke(if (index % 2 != 0) o.secondary else o.primary, 2.0, .5)
        if (index.toDouble() == o.seed % 5) t.circle(cx, cy, size * .28).fill(o.primary, .35)
    }
}

private fun horizonBundles(o: SMgOpts) {
    val t = o.t
    val w = o.width; val h = o.height
    val bundles = listOf(doubleArrayOf(-h * .28, 1.0), doubleArrayOf(h * .3, -1.0))
    bundles.forEachIndexed { bi, b ->
        for (line in 0 until 3) {
            val y = b[0] + line * 10 * b[1]
            val breakAt = w * ((((o.seed + line * 17 + bi * 31) % 40) + 30) / 100 - .5)
            val gap = w * .045
            val c = if (line == 1) o.secondary else o.primary
            val lw = if (line == 1) 2.0 else 1.0
            t.moveTo(-w * .4, y).lineTo(breakAt - gap, y).stroke(c, lw, .42 - line * .08)
            t.moveTo(breakAt + gap, y).lineTo(w * .4, y).stroke(c, lw, .42 - line * .08)
        }
        t.moveTo(-w * .42, b[0]).lineTo(-w * .42 + 6, b[0]).stroke(o.primary, 1.0, .4)
    }
    t.rect(w * .36, -h * .28 - 3, w * .04, 6.0).fill(o.secondary, .5)
}

private fun semiWreath(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val opening = (o.seed % 4) * (PI / 2) + PI / 8
    val span = TAU * .75
    val outer = r * .58
    val inner = r * .5
    t.arc(0.0, 0.0, outer, opening, opening + span).stroke(o.primary, 2.5, .55)
    t.arc(0.0, 0.0, inner, opening, opening + span).stroke(o.secondary, 1.0, .3)
    val ticks = 18
    for (index in 0 until ticks) {
        val a = opening + (index.toDouble() / ticks) * span
        t.moveTo(cos(a) * outer, sin(a) * outer).lineTo(cos(a) * (outer + r * .05), sin(a) * (outer + r * .05)).stroke(o.primary, 1.0, .4)
        if (index % 6 == 0) t.circle(cos(a) * inner, sin(a) * inner, r * .016).fill(o.secondary, .6)
    }
}

private fun sideRulers(o: SMgOpts) {
    val t = o.t
    val w = o.width; val h = o.height
    for (side in intArrayOf(-1, 1)) {
        val x = side * w * .36
        t.moveTo(x, -h * .3).lineTo(x, h * .3).stroke(o.primary, 1.0, .35)
        for (tick in 0 until 12) {
            val y = -h * .3 + (tick / 11.0) * h * .6
            val length = if (tick % 4 == 0) 18.0 else 9.0
            t.moveTo(x, y).lineTo(x - side * length, y).stroke(if (tick % 4 == 0) o.secondary else o.primary, 1.0, .45)
        }
        val accentY = -h * .3 + (((o.seed + (if (side > 0) 5 else 0)) % 11) / 11) * h * .6
        t.rect(if (side > 0) x else x - 4, accentY - 4, 4.0, 8.0).fill(o.secondary, .6)
    }
}

private fun diagonalStream(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val angle = PI / 4 + (o.seed % 3) * (PI / 12)
    val dx = cos(angle); val dy = sin(angle)
    val nx = -dy; val ny = dx
    for (line in 0 until 7) {
        val offset = (line - 3) * r * .16
        val length = r * (.55 + ((o.seed + line * 29) % 40) / 100)
        val cx = nx * offset; val cy = ny * offset
        t.moveTo(cx - dx * length, cy - dy * length).lineTo(cx + dx * length * .6, cy + dy * length * .6)
            .stroke(if (line == 3) o.secondary else o.primary, if (line == 3) 2.0 else 1.0, .22 + line * .03)
    }
    doubleArrayOf(-r * .16, r * .16).forEachIndexed { index, offset ->
        val cx = nx * offset + dx * r * .1
        val cy = ny * offset + dy * r * .1
        val size = r * .07
        val p = listOf(rot(0.0, -size, angle), rot(size, 0.0, angle), rot(0.0, size, angle), rot(-size, 0.0, angle))
        t.moveTo(cx + p[0][0], cy + p[0][1])
        for (k in 1 until p.size) t.lineTo(cx + p[k][0], cy + p[k][1])
        t.stroke(o.primary, 1.5, .55)
        if (index == 0) t.circle(cx, cy, size * .22).fill(o.secondary, .55)
    }
}

private fun cornerPetalSpray(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val sign = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val corners = listOf(
        doubleArrayOf(-sign * o.width * .28, -o.height * .26, atan2(1.0, sign)),
        doubleArrayOf(sign * o.width * .28, o.height * .26, atan2(-1.0, -sign)),
    )
    corners.forEachIndexed { ci, c ->
        for (petal in 0 until 5) {
            val angle = c[2] + (petal - 2) * .3
            val length = r * (.3 - abs(petal - 2) * .045)
            val ex = c[0] + cos(angle) * length
            val ey = c[1] + sin(angle) * length
            val qx = c[0] + cos(angle + .35) * length * .55
            val qy = c[1] + sin(angle + .35) * length * .55
            t.moveTo(c[0], c[1]).quadraticCurveTo(qx, qy, ex, ey).stroke(if (petal == 2) o.secondary else o.primary, if (petal == 2) 2.0 else 1.0, .4)
        }
        if (ci == 0) t.circle(c[0], c[1], r * .02).fill(o.primary, .6)
    }
}

private fun dottedWindows(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val columns = 7
    val rows = 5
    for (row in 0 until rows) {
        for (column in 0 until columns) {
            if ((row * columns + column + o.seed) % 5 == 0.0) continue
            val x = (column - (columns - 1) / 2.0) * o.width * .11
            val y = (row - (rows - 1) / 2.0) * o.height * .14
            t.circle(x, y, 1.5).fill(o.primary, .35)
        }
    }
    val arm = r * .1
    for (window in 0 until 3) {
        val cellX = (((o.seed + window * 2) % columns) - (columns - 1) / 2.0) * o.width * .11
        val cellY = (((o.seed + window * 3 + 1) % rows) - (rows - 1) / 2.0) * o.height * .14
        val fx = if ((o.seed + window) % 2 == 0.0) 1.0 else -1.0
        val fy = if ((o.seed + window * 2) % 2 == 0.0) 1.0 else -1.0
        t.moveTo(cellX + fx * arm, cellY).lineTo(cellX, cellY).lineTo(cellX, cellY + fy * arm).stroke(o.secondary, 2.0, .6)
    }
}

private fun openRadar(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val span = TAU * .56
    for (ring in 0 until 3) {
        val rr = r * (.3 + ring * .18)
        val start = o.seed * .1 + ring * .9
        t.arc(0.0, 0.0, rr, start, start + span).stroke(if (ring == 1) o.secondary else o.primary, if (ring == 1) 2.0 else 1.0, .35 + ring * .06)
    }
    val sweep = o.seed * .07
    t.moveTo(0.0, 0.0).lineTo(cos(sweep) * r * .66, sin(sweep) * r * .66).stroke(o.primary, 1.5, .5)
    val la = sweep + .8
    val lx = cos(la) * r * .48
    val ly = sin(la) * r * .48
    val tick = r * .04
    t.moveTo(lx - tick * 2, ly - tick).lineTo(lx - tick * 2, ly - tick * 2).lineTo(lx - tick, ly - tick * 2).stroke(o.secondary, 1.5, .7)
    t.moveTo(lx + tick * 2, ly + tick).lineTo(lx + tick * 2, ly + tick * 2).lineTo(lx + tick, ly + tick * 2).stroke(o.secondary, 1.5, .7)
    t.circle(0.0, 0.0, r * .018).fill(o.primary, .8)
    t.circle(lx, ly, r * .014).fill(o.secondary, .7)
}

private fun brushStrokes(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (stroke in 0 until 4) {
        val horizontal = stroke % 2 == 0
        val along = (((o.seed + stroke * 23) % 50) / 100 - .25) * (if (horizontal) o.width else o.height)
        val across = (((o.seed + stroke * 41) % 60) / 100 - .3) * (if (horizontal) o.height else o.width)
        val length = r * (.3 + ((o.seed + stroke * 7) % 25) / 100)
        val x1 = if (horizontal) along - length else across
        val y1 = if (horizontal) across else along - length
        val x2 = if (horizontal) along + length else across
        val y2 = if (horizontal) across else along + length
        t.moveTo(x1, y1).lineTo(x2, y2).stroke(if (stroke == 1) o.secondary else o.primary, r * .04, .22)
        t.moveTo(x1, y1 + (if (horizontal) r * .035 else 0.0))
            .lineTo(if (horizontal) x2 * .6 else x2, if (horizontal) y2 + r * .035 else y2 * .6)
            .stroke(o.primary, r * .012, .45)
    }
    val size = r * .05
    val ax = o.width * .3
    val ay = -o.height * .3
    t.moveTo(ax - size, ay - size).lineTo(ax + size, ay - size).lineTo(ax + size, ay + size).stroke(o.secondary, 1.5, .6)
    t.rect(-ax - size / 2, -ay - size / 2, size, size).fill(o.primary, .4)
}

private fun stitchCorners(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val arm = r * .18
    val dash = r * .03
    val w = o.width; val h = o.height
    val corners = listOf(
        doubleArrayOf(-w * .39, -h * .36, 1.0, 1.0), doubleArrayOf(w * .39, -h * .36, -1.0, 1.0),
        doubleArrayOf(w * .39, h * .36, -1.0, -1.0), doubleArrayOf(-w * .39, h * .36, 1.0, -1.0),
    )
    corners.forEachIndexed { index, c ->
        val col = if (index % 2 != 0) o.secondary else o.primary
        var offset = 0.0
        while (offset + dash <= arm) {
            t.moveTo(c[0] + c[2] * offset, c[1]).lineTo(c[0] + c[2] * (offset + dash), c[1]).stroke(col, 2.0, .5)
            t.moveTo(c[0], c[1] + c[3] * offset).lineTo(c[0], c[1] + c[3] * (offset + dash)).stroke(col, 2.0, .5)
            offset += dash * 2
        }
    }
    val crossArm = r * .09
    var offset = -crossArm
    while (offset + dash * .6 <= crossArm) {
        t.moveTo(offset, 0.0).lineTo(offset + dash * .6, 0.0).stroke(o.primary, 1.0, .4)
        t.moveTo(0.0, offset).lineTo(0.0, offset + dash * .6).stroke(o.primary, 1.0, .4)
        offset += dash * 1.2
    }
    t.circle(0.0, 0.0, r * .012).fill(o.secondary, .7)
    val ac = corners[(o.seed % corners.size).toInt()]
    t.circle(ac[0] + ac[2] * arm, ac[1], r * .014).fill(o.primary, .6)
}

private val OPEN: List<(SMgOpts) -> Unit> = listOf(
    ::openArcBrackets, ::dashedOrbits, ::openFragments, ::horizonBundles,
    ::semiWreath, ::sideRulers, ::diagonalStream, ::cornerPetalSpray,
    ::dottedWindows, ::openRadar, ::brushStrokes, ::stitchCorners,
)

internal fun drawOpenSonnetMg(o: SMgOpts): Boolean {
    val f = OPEN.getOrNull(o.variant - SONNET_OPEN_GEO_START) ?: return false
    f(o)
    return true
}
