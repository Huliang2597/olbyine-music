// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁主图形 48–67（对应 sonnetShotMgCelestial.ts、sonnetShotMgMarine.ts）：
// 天体（旋涡星系、彗尾、日冕、流星雨、卫星轨道、极光、新月光环、星云、星图、月潮），
// 海洋（浪卷、鹦鹉螺、珊瑚枝、灯塔光束、罗盘玫瑰、帆船、气泡、潮池、海草、深流）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private const val TAU = PI * 2

internal fun sH01(o: SMgOpts, index: Int, salt: Int) = tHash01(o.seed.toLong(), index, salt)

// ---------------------------------------------------------------------------------------------
// 天体

private fun spiralGalaxy(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    for (arm in 0 until 2) {
        val offset = arm * PI + sH01(o, arm, 101) * .5
        t.moveTo(cos(offset) * rad * .06, sin(offset) * rad * .05)
        val steps = 56
        for (i in 1..steps) {
            val k = i.toDouble() / steps
            val a = offset + k * PI * 3.1
            val r = rad * (.06 + k * .62)
            t.lineTo(cos(a) * r, sin(a) * r * .72)
        }
        t.stroke(if (arm == 0) o.primary else o.secondary, 2.0, .5 - arm * .12)
    }
    t.circle(0.0, 0.0, rad * .07).fill(o.primary, .7)
    t.circle(0.0, 0.0, rad * .12).stroke(o.primary, 1.0, .3)
    for (i in 0 until 14) {
        val a = sH01(o, i, 103) * TAU
        val r = rad * (.2 + sH01(o, i, 107) * .55)
        t.circle(cos(a) * r, sin(a) * r * .72, 1.4 + sH01(o, i, 109) * 2.2)
            .fill(if (i % 3 == 0) o.secondary else o.primary, .3 + sH01(o, i, 113) * .35)
    }
}

private fun cometTrail(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val d = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val hx = r * .34 * d
    val hy = -r * .18
    for (tail in 0 until 3) {
        val spread = (tail - 1) * r * .12
        t.moveTo(hx - d * r * .04, hy + spread * .3)
            .bezierCurveTo(hx - d * r * .35, hy + spread, hx - d * r * .6, hy + r * .16 + spread, hx - d * r * (.85 + tail * .06), hy + r * .3 + spread * 1.2)
            .stroke(if (tail == 1) o.secondary else o.primary, 3.0 - tail, .55 - tail * .12)
    }
    t.circle(hx, hy, r * .09).fill(o.primary, .75)
    t.circle(hx, hy, r * .14).stroke(o.primary, 1.0, .35)
    for (i in 0 until 5) {
        val x = (sH01(o, i, 127) - .5) * r * 1.4
        val y = r * (.1 + sH01(o, i, 131) * .5)
        val s = 2.5 + sH01(o, i, 137) * 2.5
        t.moveTo(x - s, y).lineTo(x + s, y).stroke(o.secondary, 1.0, .45)
        t.moveTo(x, y - s).lineTo(x, y + s).stroke(o.secondary, 1.0, .45)
    }
}

private fun eclipseCorona(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val disc = r * .24
    t.circle(0.0, 0.0, disc).fill(o.primary, .16)
    t.circle(0.0, 0.0, disc).stroke(o.secondary, 2.0, .65)
    t.circle(0.0, 0.0, disc * 1.14).stroke(o.primary, 1.0, .25)
    val rays = 28
    for (i in 0 until rays) {
        val a = (i.toDouble() / rays) * TAU + sH01(o, i, 139) * .08
        val inner = disc * 1.2
        val outer = r * (if (i % 2 == 0) .6 else .42) * (.85 + sH01(o, i, 149) * .3)
        t.moveTo(cos(a) * inner, sin(a) * inner).lineTo(cos(a) * outer, sin(a) * outer)
            .stroke(if (i % 4 == 0) o.secondary else o.primary, if (i % 2 == 0) 2.0 else 1.0, .3 + (i % 3) * .1)
    }
}

private fun meteorShower(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val d = if (o.seed % 2 == 0.0) 1.0 else -1.0
    for (i in 0 until 8) {
        val x = (sH01(o, i, 151) - .5) * r * 1.5
        val y = -r * .55 + sH01(o, i, 157) * r * .9
        val len = r * (.2 + sH01(o, i, 163) * .3)
        val dx = d * len
        val dy = len * .55
        t.moveTo(x, y).lineTo(x - dx, y - dy).stroke(o.primary, 2.0, .55)
        t.moveTo(x - dx * .15, y - dy * .15 + 3).lineTo(x - dx * .85, y - dy * .85 + 3).stroke(o.secondary, 1.0, .3)
        t.circle(x, y, 2 + sH01(o, i, 167) * 2).fill(if (i % 2 == 0) o.secondary else o.primary, .7)
    }
}

private fun orbitSatellites(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    for (ring in 0 until 3) {
        val r = rad * (.28 + ring * .18)
        val gapStart = sH01(o, ring, 173) * TAU
        val segs = 3 + ring
        for (s in 0 until segs) {
            val start = gapStart + (s.toDouble() / segs) * TAU
            t.arc(0.0, 0.0, r, start, start + (TAU / segs) * .68)
                .stroke(if (ring == 1) o.secondary else o.primary, if (ring == 0) 2.0 else 1.0, .35 + ring * .08)
        }
        val sa = sH01(o, ring, 179) * TAU
        val sx = cos(sa) * r
        val sy = sin(sa) * r
        val d = 5.0 + ring * 2
        t.moveTo(sx, sy - d).lineTo(sx + d, sy).lineTo(sx, sy + d).lineTo(sx - d, sy).lineTo(sx, sy - d).fill(o.secondary, .75)
    }
    t.circle(0.0, 0.0, rad * .06).fill(o.primary, .8)
}

private fun auroraRibbons(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (band in 0 until 4) {
        val x0 = -r * .6 + band * r * .38 + (sH01(o, band, 181) - .5) * r * .1
        val sway = (if (band % 2 == 0) 1.0 else -1.0) * r * .2
        t.moveTo(x0, -r * .75)
            .bezierCurveTo(x0 + sway, -r * .35, x0 - sway, r * .1, x0 + sway * .6, r * .55)
            .stroke(if (band % 2 == 0) o.primary else o.secondary, 7.0 - band, .16 + band * .05)
        t.moveTo(x0 + r * .06, -r * .7)
            .bezierCurveTo(x0 + sway + r * .06, -r * .3, x0 - sway + r * .06, r * .12, x0 + sway * .6 + r * .06, r * .5)
            .stroke(o.primary, 1.0, .3)
    }
    for (i in 0 until 8) {
        t.circle((sH01(o, i, 191) - .5) * r * 1.5, -r * .6 + sH01(o, i, 193) * r * .5, 1.4).fill(o.secondary, .5)
    }
}

private fun crescentHalo(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val moon = r * .3
    val cx = -r * .12
    val cy = -r * .1
    t.moveTo(cx, cy - moon)
    t.arc(cx, cy, moon, -PI / 2, PI / 2, false)
    t.quadraticCurveTo(cx - moon * .45, cy, cx, cy - moon)
    t.fill(o.primary, .55)
    t.circle(cx, cy, moon * 1.35).stroke(o.secondary, 1.0, .3)
    t.circle(cx, cy, moon * 1.5).stroke(o.primary, 1.0, .16)
    for (i in 0 until 3) {
        val px = r * (.18 + i * .16)
        val topY = -r * .5 + sH01(o, i, 197) * r * .1
        val len = r * (.14 + sH01(o, i, 199) * .12)
        t.moveTo(px, topY).lineTo(px, topY + len).stroke(o.primary, 1.0, .4)
        val sr = 4.0 + i
        val sy = topY + len + sr
        t.moveTo(px, sy - sr).lineTo(px + sr * .25, sy - sr * .25)
            .lineTo(px + sr, sy).lineTo(px + sr * .25, sy + sr * .25)
            .lineTo(px, sy + sr).lineTo(px - sr * .25, sy + sr * .25)
            .lineTo(px - sr, sy).lineTo(px - sr * .25, sy - sr * .25)
            .lineTo(px, sy - sr)
            .stroke(o.secondary, 1.0, .6)
    }
}

private fun nebulaVeil(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (blob in 0 until 4) {
        val bx = (sH01(o, blob, 211) - .5) * r * .5
        val by = (sH01(o, blob, 223) - .5) * r * .4
        val br = r * (.2 + blob * .1)
        val w = sH01(o, blob, 227) * .6
        t.moveTo(bx + br, by)
        t.bezierCurveTo(bx + br, by - br * (.6 + w * .3), bx + br * .5, by - br, bx, by - br * (.9 - w * .2))
        t.bezierCurveTo(bx - br * .6, by - br * .8, bx - br, by - br * .3, bx - br * (.85 + w * .2), by + br * .2)
        t.bezierCurveTo(bx - br * .7, by + br * .7, bx - br * .2, by + br, bx + br * .3, by + br * (.8 + w * .2))
        t.bezierCurveTo(bx + br * .8, by + br * .6, bx + br, by + br * .4, bx + br, by)
        t.stroke(if (blob % 2 == 0) o.primary else o.secondary, 1.5, .35 - blob * .04)
        if (blob < 2) t.fill(o.primary, .05)
    }
    for (i in 0 until 10) {
        t.circle((sH01(o, i, 229) - .5) * r * 1.2, (sH01(o, i, 233) - .5) * r, 1.2 + sH01(o, i, 239) * 1.8)
            .fill(o.primary, .25 + sH01(o, i, 241) * .3)
    }
}

private fun starMap(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (gx in 0 until 5) for (gy in 0 until 4) {
        val x = -r * .6 + gx * r * .3
        val y = -r * .45 + gy * r * .3
        t.moveTo(x - 3, y).lineTo(x + 3, y).stroke(o.primary, 1.0, .18)
        t.moveTo(x, y - 3).lineTo(x, y + 3).stroke(o.primary, 1.0, .18)
    }
    var px = 0.0
    var py = 0.0
    for (i in 0 until 6) {
        val x = -r * .5 + sH01(o, i, 251) * r
        val y = -r * .4 + sH01(o, i, 257) * r * .8
        if (i > 0) t.moveTo(px, py).lineTo(x, y).stroke(o.secondary, 1.5, .55)
        t.circle(x, y, 3.0).fill(o.primary, .8)
        t.circle(x, y, 6.5).stroke(o.primary, 1.0, .3)
        px = x; py = y
    }
}

private fun lunarTide(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val mx = r * .28 * (if (o.seed % 2 == 0.0) 1.0 else -1.0)
    val my = -r * .34
    t.circle(mx, my, r * .16).fill(o.primary, .2)
    t.circle(mx, my, r * .16).stroke(o.primary, 2.0, .6)
    t.arc(mx, my, r * .24, PI * .2, PI * .8).stroke(o.secondary, 1.0, .35)
    for (row in 0 until 4) {
        val y = r * (.05 + row * .14)
        val arcs = 6 - row
        for (i in 0 until arcs) {
            val x = -r * .62 + i * r * .24 + (row % 2) * r * .12
            t.arc(x, y, r * .09, PI, TAU).stroke(if (row % 2 == 0) o.primary else o.secondary, if (row == 0) 2.0 else 1.0, .45 - row * .07)
        }
    }
}

internal val SONNET_CELESTIAL_DRAWERS: List<(SMgOpts) -> Unit> = listOf(
    ::spiralGalaxy, ::cometTrail, ::eclipseCorona, ::meteorShower, ::orbitSatellites,
    ::auroraRibbons, ::crescentHalo, ::nebulaVeil, ::starMap, ::lunarTide,
)

// ---------------------------------------------------------------------------------------------
// 海洋

private fun waveScrolls(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    for (row in 0 until 4) {
        val y = -r * .3 + row * r * .22
        val crest = r * .1
        val step = crest * 2.1
        val count = ceil((bleed.x * 2) / step).toInt()
        for (i in 0 until count) {
            val x = -bleed.x + i * step + (row % 2) * crest
            t.arc(x, y, crest, PI, TAU).stroke(if ((i + row) % 3 == 0) o.secondary else o.primary, if (row == 1) 2.0 else 1.0, .42 - row * .06)
        }
    }
    for (i in 0 until 6) {
        t.circle((sH01(o, i, 263) - .5) * bleed.x * 1.4, -r * .55 + sH01(o, i, 269) * r * .25, 1.6).fill(o.secondary, .4)
    }
}

private fun nautilus(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    val turns = 2.6
    val steps = 90
    val sa = sH01(o, 0, 271) * TAU
    t.moveTo(cos(sa) * rad * .04, sin(sa) * rad * .04)
    for (i in 1..steps) {
        val k = i.toDouble() / steps
        val a = sa + k * turns * TAU
        val r = rad * (.04 + k * .5)
        t.lineTo(cos(a) * r, sin(a) * r * .94)
    }
    t.stroke(o.primary, 2.5, .65)
    for (i in 1..8) {
        val k = i / 9.0
        val a = sa + k * turns * TAU
        val r = rad * (.04 + k * .5)
        t.moveTo(cos(a) * r * .55, sin(a) * r * .52).lineTo(cos(a) * r, sin(a) * r * .94).stroke(o.secondary, 1.0, .35)
    }
    t.circle(0.0, 0.0, rad * .05).stroke(o.primary, 1.5, .5)
}

private fun coralBranch(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val baseX = (if (o.seed % 2 == 0.0) -1.0 else 1.0) * r * .12
    fun fork(x: Double, y: Double, angle: Double, len: Double, w: Double, depth: Int, limb: Int) {
        val ex = x + cos(angle) * len
        val ey = y + sin(angle) * len
        t.moveTo(x, y).quadraticCurveTo(x + cos(angle + .3) * len * .5, y + sin(angle + .3) * len * .5, ex, ey)
            .stroke(if (depth == 0) o.secondary else o.primary, w, .6 - depth * .12)
        t.circle(ex, ey, w * .9).fill(o.secondary, .5)
        if (depth < 2) {
            val spread = .55 + sH01(o, limb, 277) * .3
            fork(ex, ey, angle - spread, len * .62, max(1.0, w - 1), depth + 1, limb * 2 + 1)
            fork(ex, ey, angle + spread * .8, len * .68, max(1.0, w - 1), depth + 1, limb * 2 + 2)
        }
    }
    fork(baseX, r * .62, -PI / 2, r * .34, 3.0, 0, 0)
    for (i in 0 until 5) {
        t.circle(baseX + (sH01(o, i, 281) - .5) * r * .9, r * (.3 + sH01(o, i, 283) * .3), 1.8).fill(o.primary, .35)
    }
}

private fun lighthouseBeam(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val d = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val bx = -r * .3 * d
    val baseY = r * .42
    t.moveTo(bx - r * .09, baseY).lineTo(bx - r * .05, baseY - r * .42).lineTo(bx + r * .05, baseY - r * .42).lineTo(bx + r * .09, baseY)
        .stroke(o.primary, 2.0, .6)
    t.rect(bx - r * .07, baseY - r * .52, r * .14, r * .1).stroke(o.primary, 1.5, .55)
    t.circle(bx, baseY - r * .47, r * .025).fill(o.secondary, .9)
    for (beam in 0 until 2) {
        val spread = r * (.1 + beam * .12)
        t.moveTo(bx, baseY - r * .47).lineTo(bx + d * r * .85, baseY - r * .47 - spread).stroke(o.secondary, 1.5, .4 - beam * .1)
        t.moveTo(bx, baseY - r * .47).lineTo(bx + d * r * .85, baseY - r * .47 + spread).stroke(o.secondary, 1.5, .4 - beam * .1)
    }
    for (i in 0 until 5) {
        val x = -r * .6 + i * r * .3
        t.arc(x, r * .56, r * .1, PI, TAU).stroke(o.primary, 1.0, .35)
    }
}

private fun compassRose(o: SMgOpts) {
    val t = o.t
    val rose = o.radius * .42
    for (i in 0 until 8) {
        val a = (i / 8.0) * TAU - PI / 2
        val long = i % 2 == 0
        val len = if (long) rose else rose * .55
        val hw = if (long) .09 else .06
        val tx = cos(a) * len; val ty = sin(a) * len
        val lx = cos(a + hw) * rose * .16; val ly = sin(a + hw) * rose * .16
        val rx = cos(a - hw) * rose * .16; val ry = sin(a - hw) * rose * .16
        t.moveTo(lx, ly).lineTo(tx, ty).lineTo(rx, ry).stroke(if (long) o.primary else o.secondary, if (long) 2.0 else 1.0, if (long) .65 else .45)
        if (long && i % 4 == 0) t.moveTo(lx, ly).lineTo(tx, ty).lineTo(rx, ry).fill(o.primary, .1)
    }
    t.circle(0.0, 0.0, rose * .14).stroke(o.primary, 1.5, .6)
    t.circle(0.0, 0.0, rose * .05).fill(o.secondary, .8)
    val arcStart = sH01(o, 0, 293) * TAU
    for (i in 0..24) {
        val a = arcStart + (i / 24.0) * PI * 1.2
        val inner = rose * 1.12
        val outer = inner + (if (i % 6 == 0) 10 else 5)
        t.moveTo(cos(a) * inner, sin(a) * inner).lineTo(cos(a) * outer, sin(a) * outer).stroke(o.primary, 1.0, .4)
    }
}

private fun sailRegatta(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (boat in 0 until 3) {
        val scale = 1 - boat * .24
        val bx = (boat - 1) * r * .44 + (sH01(o, boat, 307) - .5) * r * .08
        val by = r * (.28 - boat * .12)
        val mast = r * .34 * scale
        t.moveTo(bx, by).lineTo(bx, by - mast).stroke(o.primary, 2.0, .6)
        t.moveTo(bx, by - mast).quadraticCurveTo(bx + r * .2 * scale, by - mast * .55, bx, by - mast * .08)
            .stroke(if (boat == 1) o.secondary else o.primary, 1.5, .55)
        t.moveTo(bx, by - mast * .92).lineTo(bx - r * .13 * scale, by - mast * .1).lineTo(bx, by - mast * .1).stroke(o.primary, 1.0, .4)
        t.moveTo(bx - r * .15 * scale, by).quadraticCurveTo(bx, by + r * .07 * scale, bx + r * .15 * scale, by).stroke(o.primary, 2.0, .55)
    }
    for (i in 0 until 7) {
        val x = -r * .66 + i * r * .22
        val y = r * (.42 + (i % 2) * .05)
        t.moveTo(x, y).lineTo(x + r * .1, y).stroke(o.secondary, 1.0, .35)
    }
}

private fun bubbleRise(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    for (column in 0 until 3) {
        val x = (column - 1) * rad * .34 + (sH01(o, column, 311) - .5) * rad * .12
        val count = 5 + column
        for (i in 0 until count) {
            val k = i.toDouble() / count
            val y = rad * .55 - k * rad * 1.05
            val wob = (sH01(o, column * 10 + i, 313) - .5) * rad * .08
            val r = rad * (.02 + k * .055)
            t.circle(x + wob, y, r).stroke(if (i % 3 == 0) o.secondary else o.primary, 1.0, .35 + k * .35)
            if (r > rad * .05) t.arc(x + wob, y, r * .55, PI * 1.1, PI * 1.6).stroke(o.secondary, 1.0, .5)
        }
    }
}

private fun tidePools(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (pool in 0 until 4) {
        val px = (sH01(o, pool, 317) - .5) * r * .7
        val py = (sH01(o, pool, 331) - .2) * r * .5
        val pr = r * (.16 + sH01(o, pool, 337) * .12)
        t.moveTo(px + pr, py)
        t.bezierCurveTo(px + pr, py - pr * .7, px + pr * .4, py - pr, px, py - pr * .9)
        t.bezierCurveTo(px - pr * .7, py - pr * .8, px - pr, py - pr * .2, px - pr * .9, py + pr * .3)
        t.bezierCurveTo(px - pr * .6, py + pr * .8, px + pr * .2, py + pr, px + pr * .6, py + pr * .7)
        t.bezierCurveTo(px + pr * .95, py + pr * .5, px + pr, py + pr * .3, px + pr, py)
        t.stroke(if (pool % 2 == 0) o.primary else o.secondary, 1.5, .45)
        for (pebble in 0 until 3) {
            t.circle(px + (sH01(o, pool * 4 + pebble, 347) - .5) * pr, py + (sH01(o, pool * 4 + pebble, 349) - .5) * pr * .7, 1.6 + pebble)
                .fill(o.secondary, .45)
        }
    }
}

private fun seaweedSway(o: SMgOpts) {
    val t = o.t; val r = o.radius
    for (blade in 0 until 6) {
        val x = -r * .55 + blade * r * .22 + (sH01(o, blade, 353) - .5) * r * .06
        val h = r * (.4 + sH01(o, blade, 359) * .3)
        val sway = (if (blade % 2 == 0) 1.0 else -1.0) * r * .12
        t.moveTo(x, r * .62).bezierCurveTo(x + sway, r * .62 - h * .4, x - sway, r * .62 - h * .7, x + sway * .5, r * .62 - h)
            .stroke(if (blade % 2 == 0) o.primary else o.secondary, 2.0, .5 - blade * .03)
        t.circle(x + sway * .5, r * .62 - h, 2.0).fill(o.secondary, .5)
    }
    for (i in 0 until 6) {
        t.circle((sH01(o, i, 367) - .5) * r * 1.1, -r * .5 + sH01(o, i, 373) * r * .5, 1.4 + sH01(o, i, 379) * 1.6).stroke(o.primary, 1.0, .35)
    }
}

private fun deepCurrent(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    for (line in 0 until 5) {
        val y = -r * .4 + line * r * .2
        val lift = (if (line % 2 == 0) 1.0 else -1.0) * r * .06
        t.moveTo(-bleed.x, y).bezierCurveTo(-r * .3, y + lift, r * .3, y - lift, bleed.x, y)
            .stroke(if (line == 2) o.secondary else o.primary, if (line == 2) 2.0 else 1.0, .32 + (line % 3) * .07)
    }
    for (i in 0 until 6) {
        val x = (sH01(o, i, 383) - .5) * r * 1.2
        val y = -r * .3 + sH01(o, i, 389) * r * .6
        val s = 5 + sH01(o, i, 397) * 4
        val flip = if (i % 2 == 0) 1.0 else -1.0
        t.moveTo(x - s * flip, y - s * .5).lineTo(x, y).lineTo(x - s * flip, y + s * .5).stroke(o.secondary, 1.5, .55)
    }
}

internal val SONNET_MARINE_DRAWERS: List<(SMgOpts) -> Unit> = listOf(
    ::waveScrolls, ::nautilus, ::coralBranch, ::lighthouseBeam, ::compassRose,
    ::sailRegatta, ::bubbleRise, ::tidePools, ::seaweedSway, ::deepCurrent,
)
