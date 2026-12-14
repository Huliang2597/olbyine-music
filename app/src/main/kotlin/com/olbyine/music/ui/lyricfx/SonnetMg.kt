// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁每个镜头背后的图形（对应 sonnetShotMg.ts、sonnetAdditionalShotMg.ts、sonnetSpatialMgGeometry.ts、
// sonnetBackgroundMgVariants.ts、sonnetFixedGeoVariants.ts、sonnetBackgroundDecor.ts）：
// 背景 HUD 线框（8 种）、大号主图形（重排版 / 拼贴镜头，0–23 在本文件，24–99 在 SonnetMgThemed / SonnetMgCelestial /
// SonnetMgExtended）、压在主图形上的小几何块（8 种）、四散的小形状（6 种排布，其中一部分换成 lucide 花朵图标）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val GEO_VARIANT_COUNT = 100

internal fun sonnetGeoVariant(seed: Long) = ((seed % GEO_VARIANT_COUNT) + GEO_VARIANT_COUNT).toInt() % GEO_VARIANT_COUNT
private fun geoSub(seed: Long, count: Int) = ((floor(seed.toDouble() / GEO_VARIANT_COUNT).toLong() % count + count) % count).toInt()
internal fun sonnetBgMgVariant(seed: Long) = (tMix(seed, 0x9e3779b9.toInt()) % 8).toInt()
internal fun sonnetFixedGeoVariant(seed: Long) = (tMix(seed, 0x85ebca6b.toInt()) % 8).toInt()
internal fun sonnetDecorVariant(seed: Long) = (tMix(seed, 0xc2b2ae35.toInt()) % 6).toInt()

private class SBleed(val x: Double, val y: Double)
private fun bleed(w: Double, h: Double, r: Double) = SBleed(max(r * .92, w * .64), max(r * .92, h * .64))

/** 一个小形状（背景散点）。 */
internal class SDecorShape(val shape: String, val size: Double, val color: Int, val alpha: Double, val x: Double, val y: Double, val rotation: Double) {
    /** 图标粒子（shape == "icon"）的入场参数（sonnetBackgroundDecor.ts 的 SonnetIconAnimation）。 */
    var iconEntryPhase = 0.0
    var iconPreferredDuration = 0.0
    var iconPhase = 0.0
    /** 本帧：图标的透明度与缩放。 */
    var iconAlpha = 0.0
    var iconScale = 1.0
}

/** buildSonnetIconParticleIndices：哪些散点换成图标（iconCount 个图标轮流用）。 */
internal fun sonnetIconParticleIndices(iconCount: Int, particleCount: Int, seed: Long): Array<Int?> {
    if (iconCount <= 0) return arrayOfNulls(particleCount)
    val iconParticles = min(particleCount, max(ceil(particleCount / 4.0).toInt(), iconCount))
    var emitted = 0
    return Array(particleCount) { index ->
        val prev = index * iconParticles / particleCount
        val cur = (index + 1) * iconParticles / particleCount
        if (cur == prev) null
        else {
            val icon = (((seed + emitted) % iconCount + iconCount) % iconCount).toInt()
            emitted++
            icon
        }
    }
}

internal fun sonnetIconEntryPhase(index: Int, count: Int): Double =
    if (count <= 1) .12 else .04 + (index.coerceIn(0, count - 1).toDouble() / (count - 1)) * .82

/** 一个镜头的背景图形。坐标以镜头局部原点为中心。 */
internal class SMgView(
    val bg: SAnimG,
    val geo: SAnimG?,
    val fixedParts: List<SAnimG>,
    val decor: List<SDecorShape>,
) {
    var progress = 0.0
}

// ---------------------------------------------------------------------------------------------
// 构建

internal fun buildSonnetShotMg(kind: String, primaryC: Int, secondaryC: Int, width: Double, height: Double, seed: Long, iconColor: Int? = null): SMgView {
    val primary = primaryC
    val secondary = secondaryC
    val radius = min(width, height)
    val bg = SAnimG(seed * 31 + 1)
    val hw = width / 2
    val hh = height / 2
    drawBackgroundHud(bg, sonnetBgMgVariant(seed), width, height, seed, primary, secondary)
    var geo: SAnimG? = null
    val fixedParts = ArrayList<SAnimG>()
    if (kind == SK_IMPACT || kind == SK_COLLAGE) {
        val g = SAnimG(seed * 31 + 2)
        geo = g
        val fullVariant = sonnetGeoVariant(seed)
        val variant = fullVariant
        if (variant < SONNET_THEMED_GEO_START) drawGeoVariant(g, variant, radius, width, height, seed, primary, secondary)
        else drawSonnetGeoAdditional(SMgOpts(g, variant, radius, width, height, seed.toDouble(), primary, secondary))
        val keepsUpright = variant in intArrayOf(6, 8, 9, 14, 15, 16, 17, 20, 22, 23) || variant >= SONNET_THEMED_GEO_START
        if (!keepsUpright) g.rotation = ((seed * 13) % 360) * (PI / 180)
        else if (variant == 8) g.rotation = geoSub(seed, 4) * (PI / 2)
        fixedParts += buildFixedGeo(sonnetFixedGeoVariant(seed), radius, seed, primary, secondary)
    } else if (kind == SK_EDITORIAL) {
        for (i in 1..6) {
            val x = -hw + width * (i / 7.0)
            bg.moveTo(x, -hh).lineTo(x, hh).stroke(primary, 1.0, .15)
        }
        for (i in 1..4) {
            val y = -hh + height * (i / 5.0)
            bg.moveTo(-hw, y).lineTo(hw, y).stroke(primary, 1.0, .15)
        }
        bg.rect(-hw + width * .2, -hh + height * .2, width * .6, height * .6).stroke(primary, 4.0, .5)
    } else {
        for (i in 0 until 5) {
            val size = 10.0 + (seed % (i + 1)) * 5
            bg.rect(
                -hw + width * (.2 + ((seed * 11 + i) % 60) / 100.0),
                -hh + height * (.2 + ((seed * 17 + i) % 60) / 100.0),
                size, size,
            ).fill(primary, .4)
        }
    }
    return SMgView(bg, geo, fixedParts, buildDecor(kind, width, height, seed, primary, secondary, iconColor))
}

/** 镜头里背景图形的描绘进度（mgLayer.updateTime）。 */
internal fun sonnetMgProgress(time: Double, cues: List<SCue>, start: Double, end: Double): Double {
    var target = if (cues.isNotEmpty()) max(cues.last().at, start + (end - start) * .95) else start + (end - start) * .95
    target = min(end, target)
    val dur = max(1.0, target - start)
    return tc01((time - start) / dur)
}

// ---------------------------------------------------------------------------------------------
// 背景 HUD 线框

private fun cross(t: SAnimG, x: Double, y: Double, size: Double, color: Int, alpha: Double = .5) {
    t.moveTo(x - size, y - size).lineTo(x + size, y + size).stroke(color, 1.0, alpha)
    t.moveTo(x + size, y - size).lineTo(x - size, y + size).stroke(color, 1.0, alpha)
}

private fun drawBackgroundHud(t: SAnimG, variant: Int, width: Double, height: Double, seed: Long, primary: Int, secondary: Int) {
    val hw = width / 2
    val hh = height / 2
    val mx = width * .05
    val my = height * .05
    when (variant % 8) {
        1 -> {
            val arm = min(hw, hh) * .08
            val inset = 6.0
            val corners = listOf(
                doubleArrayOf(-hw + mx, -hh + my, 1.0, 1.0), doubleArrayOf(hw - mx, -hh + my, -1.0, 1.0),
                doubleArrayOf(-hw + mx, hh - my, 1.0, -1.0), doubleArrayOf(hw - mx, hh - my, -1.0, -1.0),
            )
            corners.forEachIndexed { index, (cx, cy, sx, sy) ->
                t.moveTo(cx + sx * arm, cy).lineTo(cx, cy).lineTo(cx, cy + sy * arm).stroke(primary, 2.0, .55)
                t.moveTo(cx + sx * (arm + inset), cy + sy * inset).lineTo(cx + sx * inset, cy + sy * inset)
                    .lineTo(cx + sx * inset, cy + sy * (arm + inset)).stroke(primary, 1.0, .25)
                if (index % 2 == 0) t.rect(cx + sx * arm * .4 - 2, cy + sy * arm * .4 - 2, 4.0, 4.0).fill(secondary, .6)
            }
            val rulerY = hh - my + inset
            t.moveTo(-hw + mx + arm + 12, rulerY).lineTo(hw - mx - arm - 12, rulerY).stroke(primary, 1.0, .3)
            val ticks = 24
            val span = (hw - mx - arm - 12) * 2
            for (i in 0..ticks) {
                val x = -hw + mx + arm + 12 + span * i / ticks
                val long = i % 6 == 0
                t.moveTo(x, rulerY).lineTo(x, rulerY - if (long) 8 else 4).stroke(if (long) secondary else primary, 1.0, if (long) .55 else .3)
            }
            for (i in 0 until 5) {
                val y = -hh + my + arm + 14 + i * ((hh - my - arm - 14) * 2) / 5
                t.circle(-hw + mx - 4, y, 1.5).fill(primary, .35)
                t.circle(hw - mx + 4, y + (seed % 7), 1.5).fill(primary, .35)
            }
        }
        2 -> {
            val left = -hw + mx
            val right = hw - mx
            for (direction in intArrayOf(-1, 1)) {
                val y = direction * (hh - my)
                t.moveTo(left, y).lineTo(right, y).stroke(primary, 2.0, .45)
                t.moveTo(left, y + direction * 6).lineTo(right, y + direction * 6).stroke(primary, 1.0, .2)
                t.rect(left, y - 3, 14.0, 6.0).fill(secondary, .55)
                t.rect(right - 14, y - 3, 14.0, 6.0).fill(secondary, .55)
                for (i in 1 until 18) {
                    val x = left + (right - left) * i / 18
                    if (i % 3 == 0) t.moveTo(x, y).lineTo(x, y + direction * 6).stroke(primary, 1.0, .35)
                }
            }
            cross(t, 0.0, -hh + my, 4.0, primary, .5)
            t.moveTo(-6.0, hh - my - 14).lineTo(0.0, hh - my - 8).lineTo(6.0, hh - my - 14).stroke(secondary, 1.0, .6)
        }
        3 -> {
            val corner = min(hw, hh) * .12
            val corners = listOf(
                doubleArrayOf(-hw + mx, -hh + my, 1.0, 1.0), doubleArrayOf(hw - mx, -hh + my, -1.0, 1.0),
                doubleArrayOf(-hw + mx, hh - my, 1.0, -1.0), doubleArrayOf(hw - mx, hh - my, -1.0, -1.0),
            )
            corners.forEachIndexed { index, (cx, cy, sx, sy) ->
                t.moveTo(cx + sx * corner, cy).lineTo(cx, cy).lineTo(cx, cy + sy * corner).lineTo(cx + sx * corner, cy).stroke(primary, 1.5, .5)
                t.moveTo(cx + sx * corner * .55, cy).lineTo(cx, cy + sy * corner * .55).stroke(if (index % 2 == 0) secondary else primary, 1.0, .4)
                t.moveTo(cx + sx * corner * .3, cy).lineTo(cx, cy + sy * corner * .3).stroke(primary, 1.0, .25)
            }
            val barY = hh - my - 12
            t.moveTo(-hw + mx + corner + 10, barY).lineTo(hw - mx - corner - 10, barY).stroke(primary, 1.0, .3)
            for (i in 0 until 5) {
                val x = -hw + mx + corner + 30 + i * 26
                val s = if (i == 2) 5.0 else 3.0
                t.moveTo(x, barY - s).lineTo(x + s, barY).lineTo(x, barY + s).lineTo(x - s, barY).lineTo(x, barY - s)
                    .stroke(if (i == 2) secondary else primary, 1.0, .55)
            }
        }
        4 -> {
            val rows = 14
            for (i in 0 until rows) {
                val y = -hh + my + 10 + i * ((hh - my - 10) * 2) / (rows - 1)
                val strong = i % 4 == 0
                t.circle(-hw + mx, y, if (strong) 2.4 else 1.4).fill(if (strong) secondary else primary, if (strong) .6 else .3)
                t.circle(hw - mx, y, if (strong) 2.4 else 1.4).fill(if (strong) secondary else primary, if (strong) .6 else .3)
            }
            t.moveTo(-18.0, 0.0).lineTo(18.0, 0.0).stroke(primary, 1.0, .22)
            t.moveTo(0.0, -18.0).lineTo(0.0, 18.0).stroke(primary, 1.0, .22)
            t.circle(0.0, 0.0, 6.0).stroke(primary, 1.0, .3)
            val barY = hh - my - 8
            t.moveTo(-hw + mx + 16, barY).lineTo(hw - mx - 16, barY).stroke(primary, 1.0, .3)
            cross(t, -hw + mx + 8, barY, 3.0, primary, .5)
            cross(t, hw - mx - 8, barY, 3.0, primary, .5)
        }
        5 -> {
            val left = -hw + mx; val right = hw - mx; val top = -hh + my; val bottom = hh - my
            val gapX = (right - left) * .18
            val gapY = (bottom - top) * .22
            val cx = (left + right) / 2
            val cy = (top + bottom) / 2
            t.moveTo(left, top).lineTo(cx - gapX / 2, top).stroke(primary, 2.0, .45)
            t.moveTo(cx + gapX / 2, top).lineTo(right, top).stroke(primary, 2.0, .45)
            t.moveTo(left, bottom).lineTo(cx - gapX / 2, bottom).stroke(primary, 2.0, .45)
            t.moveTo(cx + gapX / 2, bottom).lineTo(right, bottom).stroke(primary, 2.0, .45)
            t.moveTo(left, top).lineTo(left, cy - gapY / 2).stroke(primary, 2.0, .45)
            t.moveTo(left, cy + gapY / 2).lineTo(left, bottom).stroke(primary, 2.0, .45)
            t.moveTo(right, top).lineTo(right, cy - gapY / 2).stroke(primary, 2.0, .45)
            t.moveTo(right, cy + gapY / 2).lineTo(right, bottom).stroke(primary, 2.0, .45)
            val inset = 7.0
            t.rect(left + inset, top + inset, right - left - inset * 2, bottom - top - inset * 2).stroke(primary, 1.0, .18)
            listOf(left to top, right to top, left to bottom, right to bottom).forEachIndexed { index, (x, y) ->
                t.rect(x - 3, y - 3, 6.0, 6.0).fill(if (index % 2 == 0) secondary else primary, .6)
            }
            t.moveTo(cx - 5, top).lineTo(cx + 5, top).stroke(secondary, 3.0, .5)
            t.moveTo(cx - 5, bottom).lineTo(cx + 5, bottom).stroke(secondary, 3.0, .5)
        }
        6 -> {
            val left = -hw + mx; val right = hw - mx; val top = -hh + my; val bottom = hh - my
            for (i in 0..32) {
                val x = left + (right - left) * i / 32
                val major = i % 8 == 0
                val len = if (major) 12.0 else if (i % 4 == 0) 7.0 else 4.0
                val color = if (major) secondary else primary
                t.moveTo(x, top).lineTo(x, top + len).stroke(color, 1.0, if (major) .55 else .32)
                t.moveTo(x, bottom).lineTo(x, bottom - len).stroke(color, 1.0, if (major) .55 else .32)
            }
            for (i in 0..18) {
                val y = top + (bottom - top) * i / 18
                val major = i % 6 == 0
                val len = if (major) 12.0 else if (i % 3 == 0) 7.0 else 4.0
                val color = if (major) secondary else primary
                t.moveTo(left, y).lineTo(left + len, y).stroke(color, 1.0, if (major) .55 else .32)
                t.moveTo(right, y).lineTo(right - len, y).stroke(color, 1.0, if (major) .55 else .32)
            }
            t.circle(0.0, 0.0, 10.0).stroke(primary, 1.0, .25)
            t.circle(0.0, 0.0, 3.0).fill(secondary, .4)
        }
        7 -> {
            val arcR = min(hw, hh) * .11
            val corners = listOf(
                doubleArrayOf(-hw + mx, -hh + my, 0.0, PI / 2), doubleArrayOf(hw - mx, -hh + my, PI / 2, PI),
                doubleArrayOf(hw - mx, hh - my, PI, PI * 1.5), doubleArrayOf(-hw + mx, hh - my, PI * 1.5, PI * 2),
            )
            fun arcFrom(cx: Double, cy: Double, r: Double, s: Double, e: Double) = t.moveTo(cx + cos(s) * r, cy + sin(s) * r).arc(cx, cy, r, s, e)
            corners.forEachIndexed { index, (cx, cy, s, e) ->
                arcFrom(cx, cy, arcR, s, e).stroke(primary, 2.0, .5)
                arcFrom(cx, cy, arcR * .72, s, e).stroke(primary, 1.0, .25)
                val mid = (s + e) / 2
                t.circle(cx + cos(mid) * arcR, cy + sin(mid) * arcR, 2.0).fill(if (index % 2 == 0) secondary else primary, .6)
            }
            t.circle(0.0, -hh + my, 2.0).fill(primary, .45)
            t.circle(-hw + mx, 0.0, 2.0).fill(primary, .45)
            t.circle(hw - mx, 0.0, 2.0).fill(primary, .45)
            val gaugeY = hh - my + arcR * .4
            val gaugeR = min(hw, hh) * .16
            arcFrom(0.0, gaugeY, gaugeR, PI, PI * 2).stroke(primary, 1.5, .4)
            for (i in 0..8) {
                val a = PI + (i / 8.0) * PI
                t.moveTo(cos(a) * (gaugeR - 5), gaugeY + sin(a) * (gaugeR - 5)).lineTo(cos(a) * gaugeR, gaugeY + sin(a) * gaugeR)
                    .stroke(if (i % 4 == 0) secondary else primary, 1.0, .45)
            }
            val needle = PI + ((seed % 100) / 100.0) * PI
            t.moveTo(0.0, gaugeY).lineTo(cos(needle) * (gaugeR - 8), gaugeY + sin(needle) * (gaugeR - 8)).stroke(secondary, 2.0, .6)
            t.circle(0.0, gaugeY, 2.5).fill(primary, .7)
        }
        else -> {
            val size = 4.0
            cross(t, -hw + mx, -hh + my, size, primary, .4)
            cross(t, hw - mx, -hh + my, size, primary, .4)
            cross(t, -hw + mx, hh - my, size, primary, .4)
            cross(t, hw - mx, hh - my, size, primary, .4)
            for (i in 0 until 8) cross(t, -hw + mx, -hh + my + i * 20 + 30, 3.0, primary, .3)
            val barY = hh - my - 10
            t.moveTo(-hw + mx + 20, barY).lineTo(hw - mx - 20, barY).stroke(primary, 1.0, .3)
            cross(t, -hw + mx + 10, barY, 3.0, primary, .5)
            cross(t, -hw + mx + 30, barY, 3.0, primary, .5)
            cross(t, hw - mx - 10, barY, 3.0, primary, .5)
            t.circle(0.0, barY, 2.0).fill(secondary, .8)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 立体块（sonnetSpatialMgGeometry.ts）

private fun polygon(t: SAnimG, pts: List<DoubleArray>, color: Int, alpha: Double) {
    t.moveTo(pts[0][0], pts[0][1])
    for (i in 1 until pts.size) t.lineTo(pts[i][0], pts[i][1])
    t.lineTo(pts[0][0], pts[0][1]).fill(color, alpha)
}

private fun cuboid(t: SAnimG, x: Double, y: Double, w: Double, h: Double, dx: Double, dy: Double, color: Int, alpha: Double) {
    val l = x - w / 2; val r = x + w / 2; val top = y - h / 2; val b = y + h / 2
    polygon(t, listOf(doubleArrayOf(l, top), doubleArrayOf(l + dx, top + dy), doubleArrayOf(r + dx, top + dy), doubleArrayOf(r, top)), color, alpha * .42)
    polygon(t, listOf(doubleArrayOf(r, top), doubleArrayOf(r + dx, top + dy), doubleArrayOf(r + dx, b + dy), doubleArrayOf(r, b)), color, alpha * .68)
    polygon(t, listOf(doubleArrayOf(l, top), doubleArrayOf(r, top), doubleArrayOf(r, b), doubleArrayOf(l, b)), color, alpha * .24)
}

private fun extruded(t: SAnimG, front: List<DoubleArray>, dx: Double, dy: Double, color: Int, alpha: Double) {
    val back = front.map { doubleArrayOf(it[0] + dx, it[1] + dy) }
    for (i in front.indices) {
        val n = (i + 1) % front.size
        polygon(t, listOf(front[i], back[i], back[n], front[n]), color, alpha * (.34 + (i % 3) * .12))
    }
    polygon(t, front, color, alpha * .22)
}

private fun triPrism(t: SAnimG, x: Double, y: Double, w: Double, h: Double, dx: Double, dy: Double, c: Int, a: Double) =
    extruded(t, listOf(doubleArrayOf(x, y - h / 2), doubleArrayOf(x + w / 2, y + h / 2), doubleArrayOf(x - w / 2, y + h / 2)), dx, dy, c, a)

private fun hexPrism(t: SAnimG, x: Double, y: Double, w: Double, h: Double, dx: Double, dy: Double, c: Int, a: Double) =
    extruded(t, listOf(
        doubleArrayOf(x - w * .25, y - h / 2), doubleArrayOf(x + w * .25, y - h / 2), doubleArrayOf(x + w / 2, y),
        doubleArrayOf(x + w * .25, y + h / 2), doubleArrayOf(x - w * .25, y + h / 2), doubleArrayOf(x - w / 2, y),
    ), dx, dy, c, a)

private fun trapPrism(t: SAnimG, x: Double, y: Double, tw: Double, bw: Double, h: Double, dx: Double, dy: Double, c: Int, a: Double) =
    extruded(t, listOf(
        doubleArrayOf(x - tw / 2, y - h / 2), doubleArrayOf(x + tw / 2, y - h / 2),
        doubleArrayOf(x + bw / 2, y + h / 2), doubleArrayOf(x - bw / 2, y + h / 2),
    ), dx, dy, c, a)

// ---------------------------------------------------------------------------------------------
// 主图形

private fun drawGeoVariant(g: SAnimG, variant: Int, radius: Double, width: Double, height: Double, seed: Long, primary: Int, secondary: Int) {
    when (variant) {
        0 -> {
            g.circle(0.0, 0.0, radius * .6).stroke(primary, 6.0, .8)
            g.circle(0.0, 0.0, radius * .58).stroke(primary, 2.0, .4)
            for (i in 0 until 32) {
                val a = (i / 32.0) * PI * 2
                val r1 = radius * (.3 + (i % 3) * .05)
                val r2 = radius * .55
                g.moveTo(cos(a) * r1, sin(a) * r1).lineTo(cos(a) * r2, sin(a) * r2).stroke(primary, 1.0, .2 + (i % 2) * .1)
            }
        }
        1 -> {
            val r = radius * .7
            g.moveTo(0.0, -r).lineTo(r, 0.0).lineTo(0.0, r).lineTo(-r, 0.0).lineTo(0.0, -r).stroke(primary, 6.0, .8)
            g.moveTo(0.0, -r * .96).lineTo(r * .96, 0.0).lineTo(0.0, r * .96).lineTo(-r * .96, 0.0).lineTo(0.0, -r * .96).stroke(primary, 2.0, .4)
            g.moveTo(0.0, -r * .4).lineTo(r * .4, 0.0).lineTo(0.0, r * .4).lineTo(-r * .4, 0.0).lineTo(0.0, -r * .4).stroke(primary, 1.0, .6)
            g.moveTo(-r, 0.0).lineTo(r, 0.0).stroke(primary, 1.0, .3)
            g.moveTo(0.0, -r).lineTo(0.0, r).stroke(primary, 1.0, .3)
        }
        2 -> {
            fun hex(x: Double, y: Double, r: Double, w: Double, a: Double) {
                g.moveTo(x, y - r)
                for (j in 1..6) g.lineTo(x + r * sin(j * PI / 3), y - r * cos(j * PI / 3))
                g.stroke(primary, w, a)
            }
            hex(0.0, 0.0, radius * .6, 6.0, .8)
            hex(0.0, 0.0, radius * .57, 2.0, .4)
            hex(0.0, 0.0, radius * .25, 1.0, .5)
            for (j in 0 until 6) {
                val a = j * PI / 3 - PI / 6
                g.moveTo(cos(a) * radius * .25, sin(a) * radius * .25).lineTo(cos(a) * radius * .57, sin(a) * radius * .57).stroke(primary, 2.0, .4)
            }
        }
        3 -> drawMolecule(g, geoSub(seed, 3), radius, primary)
        4 -> {
            val ellR = radius * .7
            for (i in 0 until 3) {
                val a = i * PI / 3
                for (j in 0..60) {
                    val t = j * PI * 2 / 60
                    val ex = cos(t) * ellR
                    val ey = sin(t) * ellR * .18
                    val rx = ex * cos(a) - ey * sin(a)
                    val ry = ex * sin(a) + ey * cos(a)
                    if (j == 0) g.moveTo(rx, ry) else g.lineTo(rx, ry)
                }
                g.stroke(primary, 1.0, .3)
            }
            g.circle(0.0, 0.0, radius * .05).fill(primary, .8)
        }
        5 -> {
            val pr = radius * .25
            g.circle(0.0, 0.0, pr).fill(primary, .15).stroke(primary, 2.0, .8)
            g.moveTo(-pr * .7, -pr * .5).quadraticCurveTo(0.0, -pr * .2, pr * .7, -pr * .5).stroke(primary, 1.0, .4)
            g.moveTo(-pr * .9, 0.0).quadraticCurveTo(0.0, pr * .3, pr * .9, 0.0).stroke(primary, 1.0, .4)
            val ringRx = radius * .6
            val ringRy = radius * .15
            val tilt = PI / 6
            fun ellipse(rx: Double, ry: Double, w: Double, a: Double) {
                for (j in 0..60) {
                    val t = j * PI * 2 / 60
                    val ex = cos(t) * rx; val ey = sin(t) * ry
                    val x = ex * cos(tilt) - ey * sin(tilt); val y = ex * sin(tilt) + ey * cos(tilt)
                    if (j == 0) g.moveTo(x, y) else g.lineTo(x, y)
                }
                g.stroke(primary, w, a)
            }
            ellipse(ringRx, ringRy, 4.0, .5)
            ellipse(ringRx * 1.1, ringRy * 1.15, 1.0, .3)
            ellipse(ringRx * 1.25, ringRy * 1.3, 2.0, .2)
            g.circle(0.0, 0.0, radius * .7).stroke(primary, 1.0, .2)
            g.circle(cos(PI / 4) * radius * .7, sin(PI / 4) * radius * .7, 8.0).fill(primary, .6)
        }
        6 -> {
            val b = bleed(width, height, radius)
            val w = b.x * 1.08
            val h = radius * .8
            val baseY = radius * .2
            g.circle(0.0, baseY - h * .6, radius * .3).stroke(primary, 2.0, .4)
            for (i in 0 until 5) g.moveTo(-b.x, baseY - h * .6 + i * 15).lineTo(b.x, baseY - h * .6 + i * 15).stroke(primary, 1.0, .3)
            val peaks = 7
            for (layer in 0 until 3) {
                val lw = w * (1 + layer * .2)
                val lh = h * (.5 + layer * .25)
                g.moveTo(-lw / 2, baseY)
                for (i in 1 until peaks) {
                    val px = -lw / 2 + (lw / peaks) * i
                    val py = baseY - lh * (.3 + .7 * abs(sin((seed + layer * 11 + i * 7).toDouble())))
                    g.lineTo(px, py)
                }
                g.lineTo(lw / 2, baseY)
                g.stroke(primary, 3.0 - layer, .6 - layer * .15)
            }
            g.moveTo(-w, baseY).lineTo(w, baseY).stroke(primary, 4.0, .8)
            for (i in 0 until 5) {
                val gy = baseY + i.toDouble().pow(1.5) * 12
                g.moveTo(-w, gy).lineTo(w, gy).stroke(primary, 1.0, .4 - i * .08)
            }
            for (i in -4..4) g.moveTo(i * radius * .2, baseY).lineTo(i * b.x * .32, b.y).stroke(primary, 1.0, .3)
        }
        7 -> {
            for (i in 1..6) g.circle(0.0, 0.0, radius * .15 * i).stroke(primary, if (i % 2 == 0) 2.0 else 1.0, .2 + (i % 3) * .1)
            g.moveTo(-radius * .9, 0.0).lineTo(radius * .9, 0.0).stroke(primary, 1.0, .4)
            g.moveTo(0.0, -radius * .9).lineTo(0.0, radius * .9).stroke(primary, 1.0, .4)
            g.moveTo(0.0, 0.0)
            g.arc(0.0, 0.0, radius * .75, 0.0, PI / 4)
            g.lineTo(0.0, 0.0)
            g.fill(primary, .1)
            g.stroke(primary, 2.0, .5)
            val ro = radius * .8
            for (i in 0 until 72) {
                val a = (i / 72.0) * PI * 2
                val len = if (i % 18 == 0) 20.0 else if (i % 6 == 0) 10.0 else 5.0
                g.moveTo(cos(a) * ro, sin(a) * ro).lineTo(cos(a) * (ro + len), sin(a) * (ro + len)).stroke(primary, 1.0, .4)
            }
            val lock = (seed % 360) * PI / 180
            val lr = radius * .45
            val lx = cos(lock) * lr
            val ly = sin(lock) * lr
            g.rect(lx - 15, ly - 15, 30.0, 30.0).stroke(primary, 2.0, .8)
            g.moveTo(lx, ly - 20).lineTo(lx, ly + 20).stroke(primary, 1.0, .6)
            g.moveTo(lx - 20, ly).lineTo(lx + 20, ly).stroke(primary, 1.0, .6)
        }
        8 -> {
            val fw = radius * .85
            val fh = radius * .65
            val bs = radius * .15
            fun bracket(cx: Double, cy: Double, sx: Double, sy: Double) {
                g.moveTo(cx - sx * bs, cy).lineTo(cx, cy).lineTo(cx, cy - sy * bs).stroke(primary, 3.0, .7)
                g.moveTo(cx - sx * bs * .8, cy - sy * 8).lineTo(cx - sx * 8, cy - sy * 8).lineTo(cx - sx * 8, cy - sy * bs * .8).stroke(primary, 1.0, .4)
            }
            bracket(-fw, -fh, -1.0, -1.0)
            bracket(fw, -fh, 1.0, -1.0)
            bracket(-fw, fh, -1.0, 1.0)
            bracket(fw, fh, 1.0, 1.0)
            var i = -fw + 20
            while (i < fw - 20) {
                val major = abs(i % 60) < 1e-9
                g.moveTo(i, -fh).lineTo(i, -fh - if (major) 12 else 6).stroke(primary, 1.0, .5)
                g.moveTo(i, fh).lineTo(i, fh + if (major) 12 else 6).stroke(primary, 1.0, .5)
                i += 20
            }
            g.circle(0.0, 0.0, radius * .1).stroke(primary, 2.0, .4)
            g.moveTo(-radius * .15, 0.0).lineTo(radius * .15, 0.0).stroke(primary, 1.0, .4)
            g.moveTo(0.0, -radius * .15).lineTo(0.0, radius * .15).stroke(primary, 1.0, .4)
            g.rect(-fw, -fh + 20, 10.0, 40.0).fill(primary, .5)
            g.rect(-fw, -fh + 65, 10.0, 15.0).fill(primary, .3)
            g.rect(fw - 10, fh - 60, 10.0, 40.0).fill(primary, .5)
        }
        9 -> {
            fun cube(cx: Double, cy: Double, size: Double, alpha: Double) {
                val dy = size * .5
                val dx = size * .866
                g.moveTo(cx, cy - size).lineTo(cx + dx, cy - dy).lineTo(cx, cy).lineTo(cx - dx, cy - dy).lineTo(cx, cy - size)
                    .fill(primary, alpha * .15).stroke(primary, 2.0, alpha * .8)
                g.moveTo(cx, cy).lineTo(cx + dx, cy - dy).lineTo(cx + dx, cy + size - dy).lineTo(cx, cy + size).lineTo(cx, cy)
                    .fill(primary, alpha * .3).stroke(primary, 2.0, alpha * .8)
                g.moveTo(cx, cy).lineTo(cx - dx, cy - dy).lineTo(cx - dx, cy + size - dy).lineTo(cx, cy + size).lineTo(cx, cy)
                    .fill(primary, alpha * .05).stroke(primary, 2.0, alpha * .8)
            }
            cube(0.0, 0.0, radius * .35, .8)
            cube(radius * .4, -radius * .15, radius * .2, .5)
            cube(-radius * .45, radius * .25, radius * .25, .6)
            cube(0.0, radius * .45, radius * .15, .4)
            g.moveTo(0.0, 0.0).lineTo(radius * .4, -radius * .15).stroke(primary, 1.0, .3)
            g.moveTo(0.0, 0.0).lineTo(-radius * .45, radius * .25).stroke(primary, 1.0, .3)
        }
        10 -> {
            g.circle(0.0, 0.0, radius * .75).stroke(primary, 1.0, .2)
            g.circle(0.0, 0.0, radius * .73).stroke(primary, 2.0, .1)
            val nodes = (0 until 18).map { i ->
                val r = radius * (.1 + ((seed * 17 + i * 23) % 65) / 100.0)
                val a = ((seed * 11 + i * 37) % 360) * PI / 180
                doubleArrayOf(cos(a) * r, sin(a) * r)
            }
            for (i in nodes.indices) {
                g.circle(nodes[i][0], nodes[i][1], 3.0).fill(primary, .7)
                g.circle(nodes[i][0], nodes[i][1], 6.0).stroke(primary, 1.0, .3)
                for (j in i + 1 until nodes.size) {
                    val d = hypot(nodes[i][0] - nodes[j][0], nodes[i][1] - nodes[j][1])
                    if (d < radius * .45) g.moveTo(nodes[i][0], nodes[i][1]).lineTo(nodes[j][0], nodes[j][1]).stroke(primary, 1.0, .4 * (1 - d / (radius * .45)))
                }
            }
        }
        11 -> {
            val mr = radius * .4
            g.moveTo(0.0, -mr)
            g.arc(0.0, 0.0, mr, -PI / 2, PI / 2, false)
            g.quadraticCurveTo(-mr * .4, 0.0, 0.0, -mr)
            g.fill(primary, .8)
            g.circle(0.0, 0.0, mr).stroke(primary, 1.0, .3)
            val or = radius * .65
            g.circle(0.0, 0.0, or).stroke(primary, 1.0, .2)
            for (i in 0 until 8) {
                val a = (i / 8.0) * PI * 2 - PI / 2
                val mx = cos(a) * or
                val my = sin(a) * or
                g.circle(mx, my, 8.0).stroke(primary, 1.0, .5)
                if (i == 4) g.circle(mx, my, 6.0).fill(primary, .8)
                else if (i != 0) g.moveTo(mx, my - 6).arc(mx, my, 6.0, -PI / 2, PI / 2, i > 4).lineTo(mx, my - 6).fill(primary, .5)
            }
            fun star(sx: Double, sy: Double, sr: Double) {
                g.moveTo(sx, sy - sr).lineTo(sx + sr * .2, sy - sr * .2).lineTo(sx + sr, sy).lineTo(sx + sr * .2, sy + sr * .2)
                    .lineTo(sx, sy + sr).lineTo(sx - sr * .2, sy + sr * .2).lineTo(sx - sr, sy).lineTo(sx - sr * .2, sy - sr * .2)
                    .fill(primary, .7)
            }
            star(-radius * .4, -radius * .5, 12.0)
            star(radius * .5, -radius * .3, 8.0)
            star(-radius * .2, radius * .5, 15.0)
        }
        12 -> {
            val pl = radius * .5
            fun petal(a: Double, len: Double, w: Double, alpha: Double) {
                val ex = cos(a) * len; val ey = sin(a) * len
                val cd = len * .5
                g.moveTo(0.0, 0.0)
                g.quadraticCurveTo(cos(a - w) * cd, sin(a - w) * cd, ex, ey)
                g.quadraticCurveTo(cos(a + w) * cd, sin(a + w) * cd, 0.0, 0.0)
                g.stroke(primary, 1.0, alpha)
                if (alpha > .5) g.fill(primary, alpha * .2)
            }
            for (layer in 0 until 4) {
                val petals = 8 + layer * 4
                val len = pl * (1 - layer * .2)
                val w = .3 - layer * .05
                val off = layer * (PI / petals)
                for (i in 0 until petals) petal((i.toDouble() / petals) * PI * 2 + off, len, w, .8 - layer * .15)
            }
            g.circle(0.0, 0.0, radius * .08).stroke(primary, 2.0, .8)
            g.circle(0.0, 0.0, radius * .03).fill(primary, .9)
            val sr = radius * .65
            for (i in 0 until 3) {
                val s = (i / 3.0) * PI * 2
                g.moveTo(cos(s) * sr, sin(s) * sr)
                g.bezierCurveTo(cos(s + 1) * sr * 1.2, sin(s + 1) * sr * 1.2, cos(s + 2) * sr * .8, sin(s + 2) * sr * .8, cos(s + 3) * sr, sin(s + 3) * sr)
                    .stroke(primary, 1.0, .4)
                g.circle(cos(s + 1.5) * sr * 1.05, sin(s + 1.5) * sr * 1.05, 4.0).fill(primary, .6)
            }
        }
        13 -> {
            val sr = radius * .25
            g.circle(0.0, 0.0, sr).stroke(primary, 1.5, .35)
            for (i in 0 until 6) {
                val a = (i / 6.0) * PI * 2
                g.circle(cos(a) * sr, sin(a) * sr, sr).stroke(primary, 1.5, .2)
            }
            for (i in 0 until 12) {
                val a = (i / 12.0) * PI * 2
                val d = if (i % 2 == 0) sr * 2 else sr * sqrt(3.0)
                g.circle(cos(a) * d, sin(a) * d, sr).stroke(secondary, 1.0, .1)
            }
            g.circle(0.0, 0.0, sr * 3).stroke(primary, 1.5, .2)
            g.circle(0.0, 0.0, sr * 3.1).stroke(secondary, 1.0, .08)
            for (i in 0 until 12) {
                val a = (i / 12.0) * PI * 2
                g.moveTo(cos(a) * sr * .5, sin(a) * sr * .5).lineTo(cos(a) * sr * 3, sin(a) * sr * 3).stroke(secondary, 1.0, .05)
            }
        }
        14 -> {
            val d = if (seed % 2 == 0L) 1.0 else -1.0
            val r = radius
            cuboid(g, r * .18 * d, r * .03, r * .62, r * .7, r * .22 * d, -r * .16, primary, .34)
            cuboid(g, -r * .48 * d, r * .24, r * .28, r * .38, r * .12 * d, -r * .09, primary, .24)
            cuboid(g, r * .55 * d, -r * .3, r * .2, r * .26, r * .09 * d, -r * .07, primary, .2)
        }
        15 -> {
            val d = if (seed % 2 == 0L) 1.0 else -1.0
            val r = radius
            triPrism(g, -r * .12 * d, r * .02, r * .72, r * .68, r * .18 * d, -r * .13, primary, .34)
            triPrism(g, r * .48 * d, r * .26, r * .28, r * .25, -r * .08 * d, -r * .06, primary, .22)
            triPrism(g, -r * .5 * d, -r * .3, r * .2, r * .18, r * .06 * d, -r * .05, primary, .18)
        }
        16 -> {
            val d = if (seed % 2 == 0L) 1.0 else -1.0
            val r = radius
            hexPrism(g, r * .12 * d, 0.0, r * .68, r * .72, r * .2 * d, -r * .14, primary, .32)
            hexPrism(g, -r * .48 * d, r * .27, r * .25, r * .28, r * .07 * d, -r * .05, primary, .2)
            hexPrism(g, r * .52 * d, -r * .3, r * .18, r * .2, -r * .06 * d, -r * .045, primary, .17)
        }
        17 -> {
            val d = if (seed % 2 == 0L) 1.0 else -1.0
            val r = radius
            trapPrism(g, r * .12 * d, r * .04, r * .3, r * .68, r * .62, r * .18 * d, -r * .13, primary, .34)
            trapPrism(g, -r * .42 * d, r * .28, r * .2, r * .38, r * .22, r * .08 * d, -r * .06, primary, .21)
            trapPrism(g, r * .5 * d, -r * .3, r * .2, r * .12, r * .22, -r * .06 * d, -r * .05, primary, .18)
        }
        18 -> {
            for (ring in 0 until 8) {
                val base = radius * (.16 + ring * .075)
                for (step in 0..48) {
                    val a = (step / 48.0) * PI * 2
                    val ripple = sin(a * 3 + seed * .07 + ring) * radius * .018 + cos(a * 5 - seed * .03 + ring * .7) * radius * .012
                    val x = cos(a) * (base + ripple) + sin(ring * 1.7) * radius * .055
                    val y = sin(a) * (base + ripple) * .72 + cos(ring * 1.3) * radius * .035
                    if (step == 0) g.moveTo(x, y) else g.lineTo(x, y)
                }
                g.stroke(if (ring % 3 == 0) secondary else primary, if (ring % 3 == 0) 2.0 else 1.0, .2 + ring * .045)
            }
            g.moveTo(-radius * .78, radius * .52).lineTo(-radius * .58, radius * .52).lineTo(-radius * .58, radius * .46).lineTo(-radius * .38, radius * .46)
                .stroke(primary, 3.0, .64)
        }
        19 -> {
            for (i in 0 until 64) {
                val a = (i / 64.0) * PI * 2
                val signal = .5 + .5 * sin(i * 1.83 + seed * .11)
                val inner = radius * (.29 + signal * .035)
                val outer = radius * (.43 + signal * .21)
                g.moveTo(cos(a) * inner, sin(a) * inner).lineTo(cos(a) * outer, sin(a) * outer)
                    .stroke(if (i % 8 == 0) secondary else primary, if (i % 8 == 0) 3.0 else 1.0, if (i % 2 == 0) .58 else .32)
            }
            g.circle(0.0, 0.0, radius * .24).stroke(primary, 5.0, .7)
            g.circle(0.0, 0.0, radius * .68).stroke(secondary, 1.0, .18)
            g.circle(0.0, 0.0, radius * .72).stroke(primary, 2.0, .12)
        }
        20 -> {
            val d = if (seed % 2 == 0L) 1.0 else -1.0
            val b = bleed(width, height, radius)
            val routes = listOf(
                listOf(-.72 to -.38, -.38 to -.38, -.38 to .08, .08 to .08, .08 to .52, .68 to .52),
                listOf(-.62 to .58, -.62 to .24, -.14 to .24, -.14 to -.52, .5 to -.52, .5 to -.2, .74 to -.2),
                listOf(-.78 to -.06, -.5 to -.06, -.5 to -.62, .24 to -.62, .24 to .3, .72 to .3),
            )
            routes.forEachIndexed { ri, route ->
                g.moveTo(-b.x * d, route.first().second * radius)
                route.forEach { (x, y) -> g.lineTo(x * radius * d, y * radius) }
                g.lineTo(b.x * d, route.last().second * radius)
                g.stroke(if (ri == 1) secondary else primary, if (ri == 0) 5.0 else 2.0, .34 + ri * .12)
                route.forEachIndexed { pi, (x, y) ->
                    if (pi == 0 || pi == route.size - 1 || (pi + ri) % 2 == 0) {
                        val px = x * radius * d
                        val py = y * radius
                        g.circle(px, py, if (pi == 0) 10.0 else 6.0).fill(if (pi % 2 == 0) primary else secondary, .72)
                        g.circle(px, py, if (pi == 0) 16.0 else 11.0).stroke(primary, 1.0, .36)
                    }
                }
            }
        }
        21 -> {
            listOf(.2, .38, .62).forEachIndexed { i, s ->
                g.circle(0.0, 0.0, radius * s).stroke(if (i == 1) secondary else primary, if (i == 2) 4.0 else 2.0, .3 + i * .13)
            }
            for (tick in 0 until 48) {
                val a = (tick / 48.0) * PI * 2
                val outer = radius * .72
                val inner = outer - radius * if (tick % 4 == 0) .11 else .045
                g.moveTo(cos(a) * inner, sin(a) * inner).lineTo(cos(a) * outer, sin(a) * outer)
                    .stroke(if (tick % 4 == 0) secondary else primary, if (tick % 4 == 0) 3.0 else 1.0, .5)
            }
            val hand = ((seed % 60) / 60.0) * PI * 2 - PI / 2
            val second = (((seed * 7) % 60) / 60.0) * PI * 2 - PI / 2
            g.moveTo(-cos(hand) * radius * .12, -sin(hand) * radius * .12).lineTo(cos(hand) * radius * .55, sin(hand) * radius * .55).stroke(primary, 6.0, .74)
            g.moveTo(0.0, 0.0).lineTo(cos(second) * radius * .65, sin(second) * radius * .65).stroke(secondary, 2.0, .72)
            g.circle(0.0, 0.0, radius * .055).fill(primary, .85)
        }
        22 -> {
            val d = if (seed % 2 == 0L) 1.0 else -1.0
            val b = bleed(width, height, radius)
            for (band in 0 until 5) {
                val y = (-.5 + band * .25) * radius
                val off = (if (band % 2 == 0) 1 else -1) * d
                g.moveTo(-b.x, y).bezierCurveTo(-radius * .38, y - radius * .28 * off, radius * .18, y + radius * .28 * off, b.x, y)
                    .stroke(if (band % 2 == 0) primary else secondary, if (band == 2) 12.0 else 5.0, .24 + band * .08)
                val k = radius * .055
                g.moveTo(-b.x, y + k).bezierCurveTo(-radius * .38, y - radius * .28 * off + k, radius * .18, y + radius * .28 * off + k, b.x, y + k)
                    .stroke(primary, 1.0, .3)
            }
            g.moveTo(-radius * .34, -b.y).lineTo(-radius * .34, -radius * .18).stroke(primary, 2.0, .18)
            g.moveTo(radius * .34, radius * .18).lineTo(radius * .34, b.y).stroke(primary, 2.0, .18)
        }
        else -> {
            val spacing = radius * .17
            val b = bleed(width, height, radius)
            val cols = ceil((b.x * 2) / spacing).toInt() + 2
            val rows = ceil((b.y * 2) / spacing).toInt() + 2
            for (row in 0 until rows) for (col in 0 until cols) {
                val x = (col - (cols - 1) / 2.0) * spacing
                val y = (row - (rows - 1) / 2.0) * spacing
                val dist = hypot(x, y) / radius
                val pulse = .5 + .5 * sin(col * .9 + row * 1.4 + seed * .08)
                val dr = radius * (.009 + max(0.0, .72 - dist) * .034 + pulse * .012)
                g.circle(x, y, dr).fill(if ((row + col) % 5 == 0) secondary else primary, .24 + pulse * .5)
            }
            g.moveTo(-b.x, -b.y * .72).lineTo(b.x, -b.y * .72).stroke(secondary, 2.0, .28)
            g.moveTo(-b.x * .58, -b.y).lineTo(-b.x * .58, b.y).stroke(primary, 1.0, .2)
        }
    }
}

private fun drawMolecule(g: SAnimG, mol: Int, radius: Double, primary: Int) {
    val hexR = radius * .22
    when (mol) {
        0 -> {
            fun benzene(cx: Double, cy: Double, scale: Double, rot: Double = 0.0) {
                val r = hexR * scale
                g.moveTo(cx + r * sin(rot), cy - r * cos(rot))
                for (j in 1..6) g.lineTo(cx + r * sin(j * PI / 3 + rot), cy - r * cos(j * PI / 3 + rot))
                g.stroke(primary, 3.0, .8)
                var j = 0
                while (j < 6) {
                    val ir = r * .82
                    g.moveTo(cx + ir * sin(j * PI / 3 + rot), cy - ir * cos(j * PI / 3 + rot))
                        .lineTo(cx + ir * sin((j + 1) * PI / 3 + rot), cy - ir * cos((j + 1) * PI / 3 + rot))
                        .stroke(primary, 2.0, .5)
                    j += 2
                }
            }
            val rMain = hexR * 1.2
            benzene(0.0, 0.0, 1.2)
            benzene(sin(PI / 3) * rMain * 2, 0.0, 1.2)
            val bd = sin(PI / 3) * rMain * 2
            benzene(-sin(PI / 6) * bd, -cos(PI / 6) * bd, 1.2)
            g.moveTo(0.0, rMain).lineTo(0.0, rMain + radius * .2).lineTo(radius * .15, rMain + radius * .35).stroke(primary, 2.0, .6)
        }
        1 -> {
            g.moveTo(0.0, -hexR)
            for (j in 1..6) g.lineTo(hexR * sin(j * PI / 3), -hexR * cos(j * PI / 3))
            g.stroke(primary, 3.0, .8)
            g.moveTo(hexR * .8 * sin(PI / 3), -hexR * .8 * cos(PI / 3)).lineTo(hexR * .8 * sin(2 * PI / 3), -hexR * .8 * cos(2 * PI / 3)).stroke(primary, 2.0, .5)
            g.moveTo(hexR * .8 * sin(4 * PI / 3), -hexR * .8 * cos(4 * PI / 3)).lineTo(hexR * .8 * sin(5 * PI / 3), -hexR * .8 * cos(5 * PI / 3)).stroke(primary, 2.0, .5)
            val px1 = hexR * sqrt(3.0) / 2; val py1 = -hexR / 2
            val px2 = hexR * sqrt(3.0) / 2; val py2 = hexR / 2
            val ptx = px1 + hexR * .8; val pty = py1 - hexR * .1
            val pmx = px1 + hexR * 1.2; val pmy = 0.0
            val pbx = px2 + hexR * .8; val pby = py2 + hexR * .1
            g.moveTo(px1, py1).lineTo(ptx, pty).lineTo(pmx, pmy).lineTo(pbx, pby).lineTo(px2, py2).stroke(primary, 3.0, .8)
            fun branch(sx: Double, sy: Double, a: Double, len: Double, node: Boolean) {
                val ex = sx + cos(a) * len; val ey = sy + sin(a) * len
                g.moveTo(sx, sy).lineTo(ex, ey).stroke(primary, 2.0, .6)
                if (node) g.circle(ex, ey, 6.0).stroke(primary, 2.0, .8)
            }
            branch(0.0, -hexR, -PI / 2, radius * .15, true)
            branch(-hexR * sqrt(3.0) / 2, hexR / 2, PI * .8, radius * .2, true)
            branch(-hexR * sqrt(3.0) / 2, -hexR / 2, -PI * .8, radius * .15, false)
            branch(pmx, pmy, 0.0, radius * .18, false)
            branch(pmx + radius * .18, pmy, PI / 4, radius * .1, true)
        }
        else -> {
            val segLen = radius * .18
            val steps = 7
            var cx = -segLen * (steps / 2.0) * cos(PI / 6)
            var cy: Double
            val pts = arrayListOf(doubleArrayOf(cx, 0.0))
            for (i in 0 until steps) {
                cx += segLen * cos(PI / 6)
                cy = (if (i % 2 == 0) 1 else -1) * segLen * sin(PI / 6)
                pts += doubleArrayOf(cx, cy)
            }
            g.moveTo(pts[0][0], pts[0][1])
            for (i in 1..steps) g.lineTo(pts[i][0], pts[i][1])
            g.stroke(primary, 3.0, .8)
            val nx = -sin(PI / 6) * 6
            val ny = cos(PI / 6) * 6
            g.moveTo(pts[1][0] + nx, pts[1][1] + ny).lineTo(pts[2][0] + nx, pts[2][1] + ny).stroke(primary, 2.0, .5)
            for (i in 1 until steps) {
                val a = if (i % 2 == 0) PI / 2 else -PI / 2
                val bx = pts[i][0]
                val by = pts[i][1] + sin(a) * segLen * .6
                g.moveTo(pts[i][0], pts[i][1]).lineTo(bx, by).stroke(primary, 2.0, .5)
                if (i % 2 != 0) g.circle(bx, by, 5.0).stroke(primary, 2.0, .8)
                else g.moveTo(bx, by).lineTo(bx + segLen * .5, by - segLen * .3).stroke(primary, 2.0, .5)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 压在主图形上的小几何块（反向旋转，保持正立）

private fun buildFixedGeo(variant: Int, r: Double, seed: Long, primary: Int, secondary: Int): List<SAnimG> {
    val geo = SAnimG(seed * 31 + 3)
    val parts = arrayListOf(geo)
    val accent = if (seed % 2 == 0L) secondary else primary
    val dir = if (seed % 2 == 0L) 1.0 else -1.0
    fun hatch(x: Double, y: Double, w: Double, h: Double, spacing: Double = 6.0) {
        val hg = SAnimG(seed * 31 + 4 + parts.size)
        var i = -w
        while (i < w + h) { hg.moveTo(x + i, y).lineTo(x + i + h, y + h).stroke(primary, 1.0, .15); i += spacing }
        hg.clip = RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        parts += hg
    }
    when (variant % 8) {
        1 -> {
            geo.rect(-r * .34, -r * .28, r * .12, r * .56).fill(accent, .65)
            geo.rect(-r * .34 + r * .035, -r * .28 + r * .035, r * .05, r * .49).fill(primary, .35)
            geo.rect(r * .06, -r * .34, r * .28, r * .68).stroke(primary, 2.0, .6)
            geo.rect(r * .06 + r * .04, -r * .34 + r * .04, r * .2, r * .6).stroke(primary, 1.0, .3)
            hatch(-r * .14, -r * .2, r * .12, r * .4, 5.0)
        }
        2 -> {
            geo.circle(-r * .2, r * .12, r * .15).fill(accent, .7)
            geo.circle(-r * .2, r * .12, r * .06).fill(primary, .5)
            geo.circle(r * .14, -r * .06, r * .3).stroke(primary, 2.0, .6)
            geo.circle(r * .14, -r * .06, r * .22).stroke(primary, 1.0, .3)
            hatch(r * .02, -r * .14, r * .24, r * .16, 5.0)
        }
        3 -> {
            val dr = r * .3
            val cx = -r * .08 * dir
            geo.moveTo(cx, -dr).lineTo(cx + dr, 0.0).lineTo(cx, dr).lineTo(cx - dr, 0.0).lineTo(cx, -dr).stroke(primary, 2.0, .6)
            geo.moveTo(cx, -dr * .7).lineTo(cx + dr * .7, 0.0).lineTo(cx, dr * .7).lineTo(cx - dr * .7, 0.0).lineTo(cx, -dr * .7).stroke(primary, 1.0, .3)
            val sr = r * .11
            val sx = r * .3 * dir
            val sy = -r * .2
            geo.moveTo(sx, sy - sr).lineTo(sx + sr, sy).lineTo(sx, sy + sr).lineTo(sx - sr, sy).lineTo(sx, sy - sr).fill(accent, .7)
            hatch(sx - sr * .8, r * .16, sr * 1.6, sr * 1.2, 4.0)
        }
        4 -> {
            geo.rect(-r * .36 * dir - r * .2, -r * .26, r * .56, r * .09).fill(accent, .7)
            geo.rect(-r * .28, -r * .06, r * .56, r * .16).stroke(primary, 2.0, .6)
            geo.rect(-r * .2 * dir, r * .2, r * .4, r * .045).fill(primary, .5)
            hatch(r * .26 * dir, -r * .3, r * .12, r * .6, 5.0)
        }
        5 -> {
            val arm = r * .24
            val thick = r * .07
            val x1 = -r * .3 * dir
            val y1 = -r * .24
            geo.rect(x1 - (if (dir < 0) arm else 0.0), y1, arm, thick).fill(accent, .7)
            geo.rect(if (dir < 0) x1 - arm else x1, y1, thick, arm).fill(accent, .7)
            val x2 = r * .3 * dir
            val y2 = r * .24
            geo.rect(if (dir < 0) x2 else x2 - arm, y2 - thick, arm, thick).fill(primary, .55)
            geo.rect(if (dir < 0) x2 + arm - thick else x2 - thick, y2 - arm, thick, arm).fill(primary, .55)
            geo.rect(-r * .13, -r * .13, r * .26, r * .26).stroke(primary, 2.0, .6)
            hatch(-r * .09 * dir, r * .02, r * .16, r * .1, 4.0)
        }
        6 -> {
            val wx = -r * .14 * dir
            geo.moveTo(wx, -r * .3).lineTo(wx + r * .24, r * .02).lineTo(wx - r * .24, r * .02).lineTo(wx, -r * .3).fill(accent, .6)
            val hx = r * .16 * dir
            geo.moveTo(hx, r * .3).lineTo(hx + r * .24, -r * .02).lineTo(hx - r * .24, -r * .02).lineTo(hx, r * .3).stroke(primary, 2.0, .6)
            geo.moveTo(hx, r * .2).lineTo(hx + r * .15, 0.0).lineTo(hx - r * .15, 0.0).lineTo(hx, r * .2).stroke(primary, 1.0, .3)
            hatch(-r * .3 * dir - r * .05, r * .1, r * .2, r * .18, 5.0)
        }
        7 -> {
            val cx = ((seed % 3) - 1) * r * .08
            val arm = r * .17
            val thick = r * .075
            geo.rect(cx - arm, -thick / 2, arm * 2, thick).fill(accent, .7)
            geo.rect(cx - thick / 2, -arm, thick, arm * 2).fill(accent, .7)
            geo.circle(cx, 0.0, r * .3).stroke(primary, 2.0, .6)
            geo.circle(cx, 0.0, r * .36).stroke(primary, 1.0, .25)
            hatch(cx + r * .18, r * .14, r * .16, r * .16, 4.0)
        }
        else -> {
            geo.rect(-r * .4, -r * .2, r * .6, r * .15).fill(primary, .7)
            geo.rect(-r * .1, r * .1, r * .5, r * .3).stroke(primary, 2.0, .6)
            hatch(-r * .3, -r * .4, r * .4, r * .25)
        }
    }
    return parts
}

// ---------------------------------------------------------------------------------------------
// 散点小形状

private val SHAPE_PALETTES = listOf(
    listOf("square", "diamond", "sparkle"),
    listOf("ring", "hexagon", "dot"),
    listOf("bar", "plus", "square"),
    listOf("triangle", "diamond", "plus"),
    listOf("dot", "ring", "sparkle"),
    listOf("chevron", "bar", "hexagon"),
)

private fun buildDecor(kind: String, width: Double, height: Double, seed: Long, primary: Int, secondary: Int, iconColor: Int?): List<SDecorShape> {
    val variant = sonnetDecorVariant(seed)
    val palette = SHAPE_PALETTES[variant]
    val count = if (kind == SK_IMPACT) 24 else 12
    val iconIdx = sonnetIconParticleIndices(if (iconColor != null) 1 else 0, count, seed)
    val hw = width / 2
    val hh = height / 2
    val radius = min(width, height)
    return (0 until count).map { i ->
        val size = 4.0 + ((seed + i) % 12)
        val shape = palette[((seed + i) % palette.size).toInt()]
        val color = if (i % 2 == 0) primary else secondary
        val alpha = .55 + tHash01(seed, i, 59) * .3
        fun jitter(salt: Int, range: Double) = (tHash01(seed, i, salt) - .5) * range
        val baseRot = tHash01(seed, i, 11) * PI * 2
        var x: Double; var y: Double; var rot: Double
        when (variant) {
            1 -> {
                val ringR = radius * (.36 + (i % 2) * .26)
                val a = (i.toDouble() / count) * PI * 4 + jitter(13, .35)
                x = cos(a) * ringR; y = sin(a) * ringR * .86; rot = a + PI / 2
            }
            2 -> {
                val side = if (i % 2 == 0) -1 else 1
                val t = (i / 2 + .5) / max(1, count / 2)
                x = -hw + width * (.06 + .88 * t) + jitter(17, width * .03)
                y = side * hh * .78 + jitter(19, height * .05)
                rot = if (side < 0) 0.0 else PI
            }
            3 -> {
                val corner = i % 4
                val sx = if (corner % 2 == 0) -1 else 1
                val sy = if (corner < 2) -1 else 1
                x = sx * hw * .68 + jitter(23, width * .12); y = sy * hh * .62 + jitter(29, height * .12); rot = baseRot
            }
            4 -> {
                val col = i % 6
                val row = (i / 6) % 4
                x = -hw * .8 + (col / 5.0) * hw * 1.6 + jitter(31, width * .06)
                y = -hh * .72 + (row / 3.0) * hh * 1.44 + jitter(37, height * .06)
                rot = baseRot
            }
            5 -> {
                val side = if (i % 2 == 0) -1 else 1
                val t = (i / 2 + .5) / max(1.0, ceil(count / 2.0))
                x = side * hw * .74 + jitter(41, width * .04); y = -hh * .8 + t * hh * 1.6 + jitter(43, height * .05)
                rot = if (side < 0) PI else 0.0
            }
            else -> {
                x = -hw + width * tHash01(seed, i, 47); y = -hh + height * tHash01(seed, i, 53); rot = baseRot
            }
        }
        if (iconColor != null && iconIdx[i] != null) {
            val iconSeed = abs(seed + i * 17)
            SDecorShape("icon", size, iconColor, .85, x, y, rot).apply {
                iconPreferredDuration = .62 + (iconSeed % 4) * .08
                iconPhase = (iconSeed % 31) * .2
            }
        } else SDecorShape(shape, size, color, alpha, x, y, rot)
    }.also { list ->
        val icons = list.filter { it.shape == "icon" }
        icons.forEachIndexed { k, d -> d.iconEntryPhase = sonnetIconEntryPhase(k, icons.size) }
    }
}

internal fun drawSonnetDecorShape(c: Canvas, s: SDecorShape, paint: Paint, path: Path, alphaMul: Double) {
    val p = s.size
    val save = c.save()
    c.translate(s.x.toFloat(), s.y.toFloat())
    c.rotate(Math.toDegrees(s.rotation).toFloat())
    fun fill(a: Double) { paint.style = Paint.Style.FILL; paint.color = sArgb(s.color, a * alphaMul) }
    fun stroke(w: Double, a: Double) { paint.style = Paint.Style.STROKE; paint.strokeWidth = w.toFloat(); paint.color = sArgb(s.color, a * alphaMul) }
    val a = s.alpha
    path.reset()
    when (s.shape) {
        "diamond" -> { path.moveTo(0f, -p.toFloat()); path.lineTo(p.toFloat(), 0f); path.lineTo(0f, p.toFloat()); path.lineTo(-p.toFloat(), 0f); path.close(); fill(a * .85); c.drawPath(path, paint) }
        "sparkle" -> {
            val q = (p * 1.5).toFloat()
            path.moveTo(0f, -q); path.quadTo(0f, 0f, q, 0f); path.quadTo(0f, 0f, 0f, q); path.quadTo(0f, 0f, -q, 0f); path.quadTo(0f, 0f, 0f, -q)
            fill(a * 1.2); c.drawPath(path, paint)
        }
        "plus" -> {
            val arm = (p * .34).toFloat(); val pf = p.toFloat()
            fill(a * .9)
            c.drawRect(-pf, -arm, pf, arm, paint)
            c.drawRect(-arm, -pf, arm, pf, paint)
        }
        "ring" -> { stroke(max(1.0, p * .22), a * .9); c.drawCircle(0f, 0f, p.toFloat(), paint) }
        "triangle" -> {
            path.moveTo(0f, -p.toFloat()); path.lineTo((p * .9).toFloat(), (p * .7).toFloat()); path.lineTo((-p * .9).toFloat(), (p * .7).toFloat()); path.close()
            fill(a * .85); c.drawPath(path, paint)
        }
        "hexagon" -> {
            for (j in 0..6) {
                val ang = j * PI / 3
                val x = (sin(ang) * p).toFloat(); val y = (-cos(ang) * p).toFloat()
                if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            stroke(max(1.0, p * .16), a); c.drawPath(path, paint)
        }
        "bar" -> { fill(a * .85); c.drawRect(-p.toFloat(), (-p * .18).toFloat(), p.toFloat(), (p * .18).toFloat(), paint) }
        "dot" -> { fill(a); c.drawCircle(0f, 0f, (p * .34).toFloat(), paint) }
        "chevron" -> {
            path.moveTo((-p * .5).toFloat(), (-p * .55).toFloat()); path.lineTo((p * .35).toFloat(), 0f); path.lineTo((-p * .5).toFloat(), (p * .55).toFloat())
            stroke(max(1.5, p * .2), a); c.drawPath(path, paint)
        }
        else -> { fill(a); c.drawRect((-p / 2).toFloat(), (-p / 2).toFloat(), (p / 2).toFloat(), (p / 2).toFloat(), paint) }
    }
    c.restoreToCount(save)
}

