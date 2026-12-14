// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁主图形 68–99（对应 sonnetShotMgMusic.ts、sonnetShotMgCraft.ts、sonnetShotMgKinetic.ts、
// sonnetExtendedShotMg.ts）：音乐 8 种、手工 10 种、动感 14 种，以及 24–99 的总分派。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU = PI * 2

internal const val SONNET_EXTENDED_GEO_START = 48

// ---------------------------------------------------------------------------------------------
// 音乐

private fun soundWave(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val steps = 72
    fun envelope(k: Double) = sin(k * PI) * (.4 + .6 * sH01(o, (k * 12).roundToInt(), 401))
    for (mirror in intArrayOf(-1, 1)) {
        t.moveTo(-bleed.x, 0.0)
        for (i in 1..steps) {
            val k = i.toDouble() / steps
            val x = -bleed.x + k * bleed.x * 2
            val y = mirror * sin(k * TAU * 5 + o.seed * .13) * r * .22 * envelope(k)
            t.lineTo(x, y)
        }
        t.stroke(if (mirror < 0) o.primary else o.secondary, if (mirror < 0) 2.0 else 1.0, .55)
    }
    t.moveTo(-bleed.x, 0.0).lineTo(bleed.x, 0.0).stroke(o.primary, 1.0, .18)
}

private fun vinylGrooves(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    for (groove in 0 until 7) {
        val r = rad * (.2 + groove * .08)
        val gap = sH01(o, groove, 409) * TAU
        t.arc(0.0, 0.0, r, gap, gap + TAU * .86).stroke(if (groove % 3 == 0) o.secondary else o.primary, if (groove % 3 == 0) 2.0 else 1.0, .3 + groove * .05)
    }
    t.circle(0.0, 0.0, rad * .12).stroke(o.primary, 2.0, .6)
    t.circle(0.0, 0.0, rad * .03).fill(o.secondary, .8)
    val px = rad * .62
    val py = -rad * .52
    t.circle(px, py, rad * .035).stroke(o.primary, 2.0, .6)
    t.moveTo(px, py).lineTo(rad * .18, -rad * .1).stroke(o.primary, 3.0, .5)
    t.circle(rad * .18, -rad * .1, 3.0).fill(o.secondary, .8)
}

private fun equalizerBloom(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bars = 17
    for (i in 0 until bars) {
        val k = i.toDouble() / (bars - 1)
        val x = -r * .66 + k * r * 1.32
        val arcY = r * .5 - sin(k * PI) * r * .12
        val h = r * (.08 + sin(k * PI) * .3 * (.5 + sH01(o, i, 419) * .8))
        t.moveTo(x, arcY).lineTo(x, arcY - h).stroke(if (i % 4 == 0) o.secondary else o.primary, 3.0, .5 + sin(k * PI) * .25)
        t.circle(x, arcY - h - 4, 1.6).fill(o.secondary, .55)
    }
}

private fun noteArc(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val head = r * .045
    val xs = DoubleArray(5)
    val ys = DoubleArray(5)
    for (i in 0 until 5) {
        val k = i / 4.0
        val x = -r * .55 + k * r * 1.1
        val y = r * .22 - sin(k * PI * .9) * r * .34
        xs[i] = x; ys[i] = y
        t.circle(x, y, head).fill(if (i == 2) o.secondary else o.primary, .8)
        t.moveTo(x + head, y).lineTo(x + head, y - r * .16).stroke(if (i == 2) o.secondary else o.primary, 2.0, .65)
    }
    t.moveTo(xs[0] + head, ys[0] - r * .16)
    for (i in 1 until 5) t.lineTo(xs[i] + head, ys[i] - r * .16)
    t.lineTo(xs[4] + r * .12, ys[4] - r * .13)
    t.stroke(o.primary, 3.0, .5)
    t.moveTo(xs[0] + head, ys[0] - r * .16)
        .quadraticCurveTo(xs[0] + r * .1, ys[0] - r * .1, xs[0] + r * .06, ys[0] - r * .02)
        .stroke(o.secondary, 1.5, .5)
}

private fun tuningFork(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    val fx = (if (o.seed % 2 == 0.0) -1.0 else 1.0) * rad * .08
    val topY = -rad * .4
    val pw = rad * .05
    val gap = rad * .1
    val uY = rad * .02
    t.moveTo(fx - gap / 2 - pw, topY).lineTo(fx - gap / 2 - pw, uY).stroke(o.primary, 2.5, .65)
    t.moveTo(fx + gap / 2 + pw, topY).lineTo(fx + gap / 2 + pw, uY).stroke(o.primary, 2.5, .65)
    t.arc(fx, uY, gap / 2 + pw, 0.0, PI).stroke(o.primary, 2.5, .65)
    t.moveTo(fx, uY + gap / 2 + pw).lineTo(fx, rad * .42).stroke(o.primary, 3.0, .6)
    t.circle(fx, rad * .46, rad * .035).stroke(o.secondary, 2.0, .6)
    for (side in intArrayOf(-1, 1)) {
        for (ring in 0 until 3) {
            val r = rad * (.14 + ring * .1)
            val cx = fx + side * rad * .06
            val cy = topY + rad * .1
            t.arc(cx, cy, r, if (side < 0) PI * .6 else -PI * .4, if (side < 0) PI * 1.4 else PI * .4)
                .stroke(if (ring == 1) o.secondary else o.primary, 1.5, .42 - ring * .1)
        }
    }
}

private fun pianoRibbon(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    t.moveTo(-bleed.x, r * .18).bezierCurveTo(-r * .3, -r * .05, r * .3, r * .3, bleed.x, r * .05).stroke(o.primary, 1.0, .25)
    val keys = 12
    for (i in 0 until keys) {
        val k = i.toDouble() / (keys - 1)
        val x = -r * .6 + k * r * 1.2
        val baseY = r * .18 + sin(k * PI) * -r * .1 + k * -r * .06
        val black = (i % 12) in intArrayOf(1, 3, 6, 8, 10)
        val len = r * (if (black) .14 else .24)
        t.moveTo(x, baseY).lineTo(x, baseY - len).stroke(if (black) o.secondary else o.primary, if (black) 4.0 else 3.0, if (black) .7 else .45)
    }
}

private fun metronome(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val cx = 0.0
    val baseY = r * .4
    val topY = -r * .36
    t.moveTo(cx - r * .2, baseY).lineTo(cx - r * .06, topY).stroke(o.primary, 2.0, .6)
    t.moveTo(cx + r * .2, baseY).lineTo(cx + r * .06, topY).stroke(o.primary, 2.0, .6)
    t.moveTo(cx - r * .06, topY).lineTo(cx + r * .06, topY).stroke(o.primary, 2.0, .6)
    val tilt = (sH01(o, 0, 431) - .5) * .9
    val pivotY = r * .16
    val tipX = cx + sin(tilt) * r * .5
    val tipY = pivotY - cos(tilt) * r * .5
    t.circle(cx, pivotY, r * .03).fill(o.secondary, .85)
    t.moveTo(cx, pivotY).lineTo(tipX, tipY).stroke(o.secondary, 2.0, .7)
    t.rect(tipX - 4, tipY - 4, 8.0, 8.0).fill(o.secondary, .7)
    for (i in 0 until 3) {
        val rr = r * (.24 + i * .12)
        t.arc(cx, pivotY, rr, -PI / 2 - .5 - i * .1, -PI / 2 + .5 + i * .1).stroke(o.primary, 1.0, .3 - i * .06)
    }
}

private fun staffWave(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    for (line in 0 until 5) {
        val y0 = -r * .16 + line * r * .08
        val lift = (if (line % 2 == 0) 1.0 else -1.0) * r * .05
        t.moveTo(-bleed.x, y0).bezierCurveTo(-r * .3, y0 + lift, r * .3, y0 - lift, bleed.x, y0)
            .stroke(o.primary, 1.0, .3 + (if (line == 2) .15 else 0.0))
    }
    for (i in 0 until 4) {
        val x = -r * .45 + i * r * .3 + (sH01(o, i, 439) - .5) * r * .08
        val y = -r * .16 + floor(sH01(o, i, 443) * 5) * r * .08
        val c = if (i % 2 == 0) o.secondary else o.primary
        t.circle(x, y, r * .032).fill(c, .85)
        t.moveTo(x + r * .032, y).lineTo(x + r * .032, y - r * .14).stroke(c, 1.5, .6)
    }
}

private val MUSIC: List<(SMgOpts) -> Unit> = listOf(
    ::soundWave, ::vinylGrooves, ::equalizerBloom, ::noteArc,
    ::tuningFork, ::pianoRibbon, ::metronome, ::staffWave,
)

// ---------------------------------------------------------------------------------------------
// 手工

private fun origamiCrane(o: SMgOpts) {
    val t = o.t
    val d = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val s = o.radius * .34
    t.moveTo(0.0, -s * .3).lineTo(d * s * .5, 0.0).lineTo(0.0, s * .35).lineTo(-d * s * .5, 0.0).lineTo(0.0, -s * .3).stroke(o.primary, 2.0, .6)
    t.moveTo(0.0, -s * .3).lineTo(-d * s * .15, -s * .95).lineTo(d * s * .28, -s * .1).stroke(o.primary, 1.5, .5)
    t.moveTo(0.0, -s * .3).lineTo(-d * s * .15, -s * .95).lineTo(-d * s * .42, s * .02).fill(o.primary, .07)
    t.moveTo(d * s * .5, 0.0).lineTo(d * s * .78, -s * .62).lineTo(d * s * .98, -s * .5).stroke(o.secondary, 1.5, .6)
    t.moveTo(-d * s * .5, 0.0).lineTo(-d * s * .85, -s * .5).stroke(o.primary, 1.5, .5)
    t.moveTo(0.0, -s * .3).lineTo(0.0, s * .35).stroke(o.secondary, 1.0, .3)
    t.moveTo(-d * s * .5, 0.0).lineTo(d * s * .5, 0.0).stroke(o.secondary, 1.0, .3)
}

private fun paperPlaneTrail(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val d = if (o.seed % 2 == 0.0) 1.0 else -1.0
    val px = r * .4 * d
    val py = -r * .28
    val s = r * .16
    t.moveTo(px + d * s, py).lineTo(px - d * s * .8, py - s * .55).lineTo(px - d * s * .35, py).lineTo(px + d * s, py).stroke(o.primary, 2.0, .65)
    t.moveTo(px + d * s, py).lineTo(px - d * s * .35, py).lineTo(px - d * s * .8, py + s * .4).stroke(o.secondary, 1.5, .5)
    for (seg in 0 until 3) {
        val start = PI * (.1 + seg * .55)
        t.arc(px - d * r * .35, py + r * .3, r * (.34 + seg * .06), start, start + PI * .4)
            .stroke(if (seg == 1) o.secondary else o.primary, 1.5, .45 - seg * .08)
    }
}

private fun weaveBand(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bandY = doubleArrayOf(-r * .12, r * .12)
    val strips = 7
    bandY.forEachIndexed { row, y ->
        val c = if (row == 0) o.primary else o.secondary
        for (i in 0 until strips) {
            val x0 = -r * .63 + i * r * .18
            if ((i + row) % 2 == 0) {
                t.moveTo(x0 + r * .02, y).lineTo(x0 + r * .16, y).stroke(c, 5.0, .4)
            } else {
                t.moveTo(x0 - r * .05, y).lineTo(x0 + r * .02, y).stroke(c, 5.0, .4)
                t.moveTo(x0 + r * .16, y).lineTo(x0 + r * .23, y).stroke(c, 5.0, .4)
            }
        }
    }
    for (i in 0 until strips) {
        val x = -r * .54 + i * r * .18
        val over = i % 2
        val y = bandY[over]
        t.moveTo(x, y - r * .05).lineTo(x, y + r * .05).stroke(o.primary, 6.0, .6)
        t.moveTo(x, bandY[1 - over] - r * .03).lineTo(x, bandY[1 - over] + r * .03).stroke(o.secondary, 2.0, .3)
    }
}

private fun knotLoop(o: SMgOpts) {
    val t = o.t
    val s = o.radius * .34
    t.moveTo(0.0, 0.0)
    t.bezierCurveTo(-s * .9, -s * .9, -s * 1.5, -s * .2, -s * .8, s * .28)
    t.stroke(o.primary, 3.0, .6)
    t.moveTo(-s * .62, s * .34)
    t.bezierCurveTo(-s * .3, s * .44, -s * .12, s * .2, 0.0, 0.0)
    t.stroke(o.primary, 3.0, .6)
    t.moveTo(s * .12, -s * .08)
    t.bezierCurveTo(s * .6, -s * .6, s * 1.4, -s * .3, s * .9, s * .2)
    t.stroke(o.secondary, 3.0, .6)
    t.moveTo(s * .72, s * .26)
    t.bezierCurveTo(s * .4, s * .4, s * .05, s * .14, -s * .06, s * .04)
    t.stroke(o.secondary, 3.0, .6)
    t.moveTo(0.0, 0.0).bezierCurveTo(-s * .2, s * .5, -s * .4, s * .8, -s * .3, s * 1.1).stroke(o.primary, 2.0, .4)
    t.moveTo(s * .06, -s * .02).bezierCurveTo(s * .3, -s * .5, s * .5, -s * .8, s * .42, -s * 1.05).stroke(o.secondary, 2.0, .4)
}

private fun stitchSampler(o: SMgOpts) {
    val t = o.t; val r = o.radius
    fun stitch(x: Double, y: Double, size: Double, color: Int, alpha: Double) {
        t.moveTo(x - size, y - size).lineTo(x + size, y + size).stroke(color, 1.5, alpha)
        t.moveTo(x + size, y - size).lineTo(x - size, y + size).stroke(color, 1.5, alpha)
    }
    for (row in 0 until 4) {
        val y = -r * .36 + row * r * .24
        val count = 7 - abs(row - 1.5)
        // JS: for (i = 0; i < 5.5; i++) → 0..5
        var i = 0
        while (i < count) {
            val x = (i - (count - 1) / 2) * r * .16 + (row % 2) * r * .08
            val edge = 1 - abs(i - (count - 1) / 2) / (count / 2 + .5)
            stitch(x, y, 4.0 + (row % 2), if ((i + row) % 3 == 0) o.secondary else o.primary, .25 + edge * .4)
            i++
        }
    }
}

private fun foldedFan(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val pivotY = r * .42
    val ribs = 11
    val spread = PI * .9
    for (i in 0 until ribs) {
        val a = -PI / 2 - spread / 2 + (i.toDouble() / (ribs - 1)) * spread
        val len = r * (.5 + sin((i.toDouble() / (ribs - 1)) * PI) * .12)
        t.moveTo(0.0, pivotY).lineTo(cos(a) * len, pivotY + sin(a) * len)
            .stroke(if (i % 2 == 0) o.primary else o.secondary, if (i == 5) 2.5 else 1.5, .5)
    }
    t.arc(0.0, pivotY, r * .5, -PI / 2 - spread / 2, -PI / 2 + spread / 2).stroke(o.primary, 2.0, .45)
    t.arc(0.0, pivotY, r * .58, -PI / 2 - spread / 2 + .06, -PI / 2 + spread / 2 - .06).stroke(o.secondary, 1.0, .3)
    t.circle(0.0, pivotY, r * .03).fill(o.secondary, .8)
}

private fun ribbonCurl(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    val cx = rad * .15 * (if (o.seed % 2 == 0.0) 1.0 else -1.0)
    val start = sH01(o, 0, 449) * TAU
    for (echo in 0..1) {
        val off = echo * rad * .035
        t.moveTo(cx + cos(start) * rad * .06, -rad * .1 + sin(start) * rad * .06 + off)
        val steps = 64
        for (i in 1..steps) {
            val k = i.toDouble() / steps
            val a = start + k * TAU * 2.4
            val r = rad * (.06 + k * .42)
            t.lineTo(cx + cos(a) * r, -rad * .1 + sin(a) * r * .8 + off)
        }
        t.stroke(if (echo == 0) o.primary else o.secondary, if (echo == 0) 3.0 else 1.0, if (echo == 0) .55 else .3)
    }
    val end = start + TAU * 2.4
    val ex = cx + cos(end) * rad * .48
    val ey = -rad * .1 + sin(end) * rad * .38
    t.moveTo(ex, ey).quadraticCurveTo(ex + rad * .1, ey - rad * .12, ex + rad * .16, ey - rad * .04).stroke(o.primary, 2.0, .5)
}

private fun patchworkTrio(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val cfg = listOf(
        doubleArrayOf(-r * .22, -r * .05, r * .3, 1.0),
        doubleArrayOf(r * .18, -r * .12, r * .24, 0.0),
        doubleArrayOf(r * .05, r * .2, r * .2, 1.0),
    )
    cfg.forEachIndexed { index, c ->
        val x = c[0]; val y = c[1]; val s = c[2]; val up = c[3] != 0.0
        val topY = if (up) y - s * .6 else y
        val baseY = if (up) y + s * .4 else y + s
        t.moveTo(x, topY).lineTo(x + s * .55, baseY).lineTo(x - s * .55, baseY).lineTo(x, topY)
            .stroke(if (index == 1) o.secondary else o.primary, 2.0, .55)
        for (stripe in 1..3) {
            val k = stripe / 4.0
            val sy = topY + (baseY - topY) * k
            val half = s * .55 * (if (up) k else 1 - k)
            t.moveTo(x - half, sy).lineTo(x + half, sy).stroke(if (index == 1) o.primary else o.secondary, 1.0, .35)
        }
    }
}

private fun dreamcatcher(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val ring = r * .32
    val cy = -r * .12
    t.circle(0.0, cy, ring).stroke(o.primary, 2.0, .6)
    val hubX = r * .05
    val hubY = cy - r * .03
    for (i in 0 until 8) {
        val a = (i / 8.0) * TAU + .2
        t.moveTo(cos(a) * ring * .92, cy + sin(a) * ring * .92).lineTo(hubX, hubY).stroke(if (i % 2 == 0) o.primary else o.secondary, 1.0, .4)
    }
    t.circle(hubX, hubY, r * .035).stroke(o.secondary, 1.5, .6)
    for (i in -1..1) {
        val sx = i * ring * .55
        val topY = cy + sqrt(max(0.0, ring * ring - sx * sx))
        val len = r * (.22 + (1 - abs(i)) * .12 + sH01(o, i + 1, 457) * .06)
        t.moveTo(sx, topY).lineTo(sx, topY + len).stroke(o.primary, 1.0, .45)
        val fy = topY + len
        t.moveTo(sx, fy).lineTo(sx, fy + r * .12).stroke(o.secondary, 1.5, .55)
        for (barb in 1..3) {
            val by = fy + barb * r * .03
            val bl = r * .04 * (1 - barb * .18)
            t.moveTo(sx, by).lineTo(sx - bl, by + r * .02).stroke(o.secondary, 1.0, .4)
            t.moveTo(sx, by).lineTo(sx + bl, by + r * .02).stroke(o.secondary, 1.0, .4)
        }
    }
}

private fun tasselDrop(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val barY = -r * .4
    t.moveTo(-r * .3, barY).lineTo(r * .3, barY).stroke(o.primary, 2.0, .4)
    for (i in 0 until 7) {
        val x = -r * .27 + i * r * .09
        val len = r * (.3 + sH01(o, i, 461) * .35)
        val sway = (sH01(o, i, 463) - .5) * r * .08
        t.moveTo(x, barY).quadraticCurveTo(x + sway, barY + len * .6, x + sway * .6, barY + len)
            .stroke(if (i % 2 == 0) o.primary else o.secondary, 1.5, .45)
        t.circle(x + sway * .6, barY + len + 3, 2.5).fill(if (i % 3 == 0) o.secondary else o.primary, .6)
    }
}

private val CRAFT: List<(SMgOpts) -> Unit> = listOf(
    ::origamiCrane, ::paperPlaneTrail, ::weaveBand, ::knotLoop, ::stitchSampler,
    ::foldedFan, ::ribbonCurl, ::patchworkTrio, ::dreamcatcher, ::tasselDrop,
)

// ---------------------------------------------------------------------------------------------
// 动感

private fun pendulumWave(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val pivotY = -r * .42
    val bobs = 9
    for (i in 0 until bobs) {
        val x = -r * .5 + (i.toDouble() / (bobs - 1)) * r
        val len = r * (.4 + i * .035)
        val swing = sin(i * .9 + o.seed * .07) * .35
        val bx = x + sin(swing) * len
        val by = pivotY + cos(swing) * len
        t.moveTo(x, pivotY).lineTo(bx, by).stroke(o.primary, 1.0, .4)
        t.circle(bx, by, 3.5 + (i % 3)).fill(if (i % 2 == 0) o.secondary else o.primary, .7)
    }
    t.moveTo(-r * .58, pivotY).lineTo(r * .58, pivotY).stroke(o.primary, 2.0, .35)
}

private fun dominoArc(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val count = 10
    val arcR = r * .55
    for (i in 0 until count) {
        val a = PI * 1.15 + (i.toDouble() / (count - 1)) * PI * .7
        val bx = cos(a) * arcR
        val by = sin(a) * arcR + r * .5
        val tilt = (i.toDouble() / (count - 1)) * 1.1 * (if (o.seed % 2 == 0.0) 1.0 else -1.0)
        val w = r * .035
        val h = r * .14
        val c = cos(tilt); val s = sin(tilt)
        fun cx(x: Double, y: Double) = bx + x * c - y * s
        fun cy(x: Double, y: Double) = by + x * s + y * c
        t.moveTo(cx(-w, 0.0), cy(-w, 0.0)).lineTo(cx(w, 0.0), cy(w, 0.0)).lineTo(cx(w, -h * 2), cy(w, -h * 2))
            .lineTo(cx(-w, -h * 2), cy(-w, -h * 2)).lineTo(cx(-w, 0.0), cy(-w, 0.0))
            .stroke(if (i % 3 == 0) o.secondary else o.primary, 1.5, .55)
    }
}

private fun gearCluster(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val gears = listOf(doubleArrayOf(0.0, 0.0, r * .26, 10.0), doubleArrayOf(r * .42, -r * .2, r * .16, 8.0), doubleArrayOf(-r * .4, r * .22, r * .13, 7.0))
    gears.forEachIndexed { gi, g ->
        val color = if (gi == 1) o.secondary else o.primary
        t.circle(g[0], g[1], g[2]).stroke(color, 2.0, .55)
        t.circle(g[0], g[1], g[2] * .3).stroke(color, 1.5, .45)
        val off = sH01(o, gi, 467) * TAU
        val teeth = g[3].toInt()
        for (k in 0 until teeth) {
            val a = off + (k.toDouble() / teeth) * TAU
            t.moveTo(g[0] + cos(a) * g[2], g[1] + sin(a) * g[2]).lineTo(g[0] + cos(a) * g[2] * 1.18, g[1] + sin(a) * g[2] * 1.18).stroke(color, 3.0, .5)
        }
    }
}

private fun circuitDelta(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    for (lane in 0 until 4) {
        val y = -r * .36 + lane * r * .24
        val bendX = -r * .3 + sH01(o, lane, 479) * r * .6
        val drop = (if (lane % 2 == 0) 1.0 else -1.0) * r * .08
        t.moveTo(-bleed.x, y).lineTo(bendX - abs(drop), y).lineTo(bendX, y + drop).lineTo(bleed.x, y + drop)
            .stroke(if (lane == 1) o.secondary else o.primary, 1.5, .45)
        t.circle(bendX, y + drop, 3.0).fill(o.secondary, .7)
        t.circle(-bleed.x * .55, y, 2.5).stroke(o.primary, 1.0, .5)
    }
}

private fun signalTower(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    val baseY = rad * .45
    val topY = -rad * .3
    t.moveTo(-rad * .12, baseY).lineTo(0.0, topY).lineTo(rad * .12, baseY).stroke(o.primary, 2.0, .6)
    for (brace in 1..3) {
        val y = baseY - (baseY - topY) * (brace / 4.0)
        val half = rad * .12 * (1 - brace / 4.5)
        t.moveTo(-half, y).lineTo(half, y - rad * .06).stroke(o.primary, 1.0, .4)
    }
    t.circle(0.0, topY, rad * .03).fill(o.secondary, .9)
    for (side in intArrayOf(-1, 1)) for (ring in 0 until 3) {
        val r = rad * (.12 + ring * .13)
        t.arc(0.0, topY, r, if (side < 0) PI * .75 else -PI * .25, if (side < 0) PI * 1.25 else PI * .25)
            .stroke(if (ring == 1) o.secondary else o.primary, 1.5, .45 - ring * .1)
    }
}

private fun spiralStair(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    val sa = sH01(o, 0, 487) * TAU
    for (i in 0 until 12) {
        val a = sa + i * .42
        val r = rad * (.14 + i * .04)
        val x = cos(a) * r
        val y = rad * .4 - i * rad * .055
        val tread = rad * .09
        val ex = x + cos(a) * tread
        val ey = y + sin(a) * tread * .4
        t.moveTo(x, y).lineTo(ex, ey).stroke(if (i % 3 == 0) o.secondary else o.primary, 2.0, .55)
        t.moveTo(ex, ey).lineTo(ex, ey - rad * .055).stroke(o.primary, 1.0, .35)
    }
    t.moveTo(0.0, rad * .45).lineTo(0.0, -rad * .35).stroke(o.primary, 2.0, .3)
}

private fun waterfallLines(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val streams = 9
    for (i in 0 until streams) {
        val x = -r * .5 + (i.toDouble() / (streams - 1)) * r + (sH01(o, i, 491) - .5) * r * .05
        val topY = -r * .6 + sH01(o, i, 499) * r * .15
        val len = r * (.55 + sH01(o, i, 503) * .35)
        t.moveTo(x, topY).lineTo(x, topY + len).stroke(if (i % 3 == 0) o.secondary else o.primary, if (i % 3 == 0) 2.0 else 1.0, .4 + (i % 3) * .08)
    }
    for (i in 0 until 5) {
        val x = -r * .4 + i * r * .2
        t.arc(x, r * .5, r * .07, PI, TAU).stroke(o.secondary, 1.0, .4)
    }
}

private fun pinwheel(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val hub = r * .05
    for (blade in 0 until 4) {
        val a = (blade / 4.0) * TAU + sH01(o, 0, 509) * .5
        val tip = r * .5
        val tx = cos(a) * tip
        val ty = sin(a) * tip
        val edge = a + .7
        val c = if (blade % 2 == 0) o.primary else o.secondary
        t.moveTo(cos(a) * hub, sin(a) * hub).quadraticCurveTo(cos(edge) * tip * .55, sin(edge) * tip * .55, tx, ty).stroke(c, 2.0, .55)
        t.moveTo(tx, ty).lineTo(cos(a + .45) * tip * .62, sin(a + .45) * tip * .62).stroke(c, 1.5, .4)
    }
    t.circle(0.0, 0.0, hub).fill(o.secondary, .8)
    t.circle(0.0, 0.0, r * .56).stroke(o.primary, 1.0, .15)
}

private fun rippleDrop(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    val dx = (sH01(o, 0, 521) - .5) * rad * .2
    t.moveTo(dx, -rad * .52)
    t.bezierCurveTo(dx + rad * .07, -rad * .36, dx + rad * .06, -rad * .3, dx, -rad * .27)
    t.bezierCurveTo(dx - rad * .06, -rad * .3, dx - rad * .07, -rad * .36, dx, -rad * .52)
    t.stroke(o.secondary, 2.0, .65)
    for (ring in 0 until 4) {
        val r = rad * (.14 + ring * .13)
        val gap = sH01(o, ring, 523) * TAU
        t.arc(dx, rad * .25, r, gap, gap + TAU * .72).stroke(if (ring % 2 == 0) o.primary else o.secondary, if (ring == 0) 2.0 else 1.0, .5 - ring * .09)
    }
    t.moveTo(dx - rad * .05, rad * .2).lineTo(dx - rad * .02, rad * .12).stroke(o.primary, 1.5, .5)
    t.moveTo(dx + rad * .05, rad * .2).lineTo(dx + rad * .02, rad * .12).stroke(o.primary, 1.5, .5)
}

private fun suspensionBridge(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val deckY = r * .3
    val towerX = r * .34
    val towerTop = -r * .28
    t.moveTo(-bleed.x, deckY).lineTo(bleed.x, deckY).stroke(o.primary, 2.0, .5)
    for (side in intArrayOf(-1, 1)) {
        val x = side * towerX
        t.moveTo(x - r * .03, deckY).lineTo(x - r * .03, towerTop).stroke(o.primary, 2.0, .55)
        t.moveTo(x + r * .03, deckY).lineTo(x + r * .03, towerTop).stroke(o.primary, 2.0, .55)
        t.moveTo(x - r * .04, towerTop + r * .08).lineTo(x + r * .04, towerTop + r * .08).stroke(o.secondary, 1.5, .45)
    }
    t.moveTo(-bleed.x, deckY - r * .1).quadraticCurveTo(-towerX, towerTop - r * .06, -towerX, towerTop).stroke(o.secondary, 1.5, .5)
    t.moveTo(-towerX, towerTop).quadraticCurveTo(0.0, deckY - r * .04, towerX, towerTop).stroke(o.secondary, 1.5, .5)
    t.moveTo(towerX, towerTop).quadraticCurveTo(bleed.x, deckY - r * .1, bleed.x, deckY - r * .06).stroke(o.secondary, 1.5, .5)
    for (i in 1 until 7) {
        val k = i / 7.0
        val x = -towerX + k * towerX * 2
        val cableY = (1 - k) * (1 - k) * towerTop + 2 * (1 - k) * k * (deckY - r * .04) + k * k * towerTop
        t.moveTo(x, cableY).lineTo(x, deckY).stroke(o.primary, 1.0, .35)
    }
}

private fun fieldLines(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val gap = r * .2
    for (loop in 0 until 4) {
        val bulge = r * (.2 + loop * .16)
        for (m in intArrayOf(-1, 1)) {
            t.moveTo(0.0, -gap)
            t.bezierCurveTo(m * bulge, -gap - r * .1, m * bulge, gap + r * .1, 0.0, gap)
            t.stroke(if (loop % 2 == 0) o.primary else o.secondary, if (loop == 0) 2.0 else 1.0, .5 - loop * .08)
        }
    }
    t.circle(0.0, -gap, r * .04).fill(o.secondary, .85)
    t.circle(0.0, gap, r * .04).fill(o.primary, .85)
    t.moveTo(-r * .1, -gap).lineTo(r * .1, -gap).stroke(o.secondary, 1.5, .5)
    t.moveTo(-r * .1, gap).lineTo(r * .1, gap).stroke(o.primary, 1.5, .5)
}

private fun prismBeam(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val bleed = sonnetMgBleed(o.width, o.height, r)
    val s = r * .24
    val topY = -s * .7
    val baseY = s * .55
    t.moveTo(0.0, topY).lineTo(s * .8, baseY).lineTo(-s * .8, baseY).lineTo(0.0, topY).stroke(o.primary, 2.0, .6)
    t.moveTo(0.0, topY).lineTo(s * .8, baseY).lineTo(-s * .8, baseY).lineTo(0.0, topY).fill(o.primary, .06)
    val entryX = -s * .35
    val entryY = s * .05
    t.moveTo(-bleed.x, entryY + r * .12).lineTo(entryX, entryY).stroke(o.secondary, 2.5, .6)
    for (ray in 0 until 4) {
        val exitY = -r * .1 + ray * r * .09
        t.moveTo(s * .4, entryY - r * .05).lineTo(bleed.x, exitY).stroke(if (ray == 1) o.secondary else o.primary, 1.5, .45 - ray * .05)
    }
}

private fun echoArcs(o: SMgOpts) {
    val t = o.t; val rad = o.radius
    for (hop in 0 until 5) {
        val side = if (hop % 2 == 0) -1.0 else 1.0
        val cx = side * rad * .52
        val cy = -rad * .35 + hop * rad * .18
        val r = rad * (.14 + hop * .045)
        t.arc(cx, cy, r, if (side < 0) -PI / 2 else PI / 2, if (side < 0) PI / 2 else PI * 1.5)
            .stroke(if (hop % 2 == 0) o.primary else o.secondary, 2 - hop * .2, .55 - hop * .07)
        t.circle(cx + (if (side < 0) r else -r) * .4, cy + r * .6, 1.8).fill(o.secondary, .5)
    }
}

private fun kiteString(o: SMgOpts) {
    val t = o.t; val r = o.radius
    val kx = r * .22 * (if (o.seed % 2 == 0.0) 1.0 else -1.0)
    val ky = -r * .3
    val kw = r * .16
    val kh = r * .22
    t.moveTo(kx, ky - kh).lineTo(kx + kw, ky).lineTo(kx, ky + kh).lineTo(kx - kw, ky).lineTo(kx, ky - kh).stroke(o.primary, 2.0, .6)
    t.moveTo(kx, ky - kh).lineTo(kx, ky + kh).stroke(o.secondary, 1.0, .4)
    t.moveTo(kx - kw, ky).lineTo(kx + kw, ky).stroke(o.secondary, 1.0, .4)
    t.moveTo(kx, ky - kh).lineTo(kx + kw, ky).lineTo(kx, ky + kh).lineTo(kx - kw, ky).lineTo(kx, ky - kh).fill(o.primary, .06)
    val bows = ArrayList<DoubleArray>()
    t.moveTo(kx, ky + kh)
    val steps = 24
    for (i in 1..steps) {
        val k = i.toDouble() / steps
        val x = kx - k * r * .5 + sin(k * PI * 2.2) * r * .08
        val y = ky + kh + k * r * .6
        t.lineTo(x, y)
        if (i == 7 || i == 13 || i == 19) bows += doubleArrayOf(x, y)
    }
    t.stroke(o.primary, 1.5, .5)
    for (b in bows) {
        val x = b[0]; val y = b[1]
        val s = r * .035
        t.moveTo(x, y).lineTo(x - s, y - s).lineTo(x, y - s * .3).lineTo(x + s, y - s).lineTo(x, y).stroke(o.secondary, 1.0, .55)
    }
}

private val KINETIC: List<(SMgOpts) -> Unit> = listOf(
    ::pendulumWave, ::dominoArc, ::gearCluster, ::circuitDelta, ::signalTower,
    ::spiralStair, ::waterfallLines, ::pinwheel, ::rippleDrop, ::suspensionBridge,
    ::fieldLines, ::prismBeam, ::echoArcs, ::kiteString,
)

private val EXTENDED: List<(SMgOpts) -> Unit> =
    SONNET_CELESTIAL_DRAWERS + SONNET_MARINE_DRAWERS + MUSIC + CRAFT + KINETIC

internal fun drawExtendedSonnetMg(o: SMgOpts): Boolean {
    val f = EXTENDED.getOrNull(o.variant - SONNET_EXTENDED_GEO_START) ?: return false
    f(o)
    return true
}

/** 24–99 的总入口；返回 false 表示该 variant 不在这几组里。 */
internal fun drawSonnetGeoAdditional(o: SMgOpts): Boolean =
    drawThemedSonnetMg(o) || drawOpenSonnetMg(o) || drawExtendedSonnetMg(o)

internal val SONNET_EXTENDED_GEO_COUNT get() = EXTENDED.size
