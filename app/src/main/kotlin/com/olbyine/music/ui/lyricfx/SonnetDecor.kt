// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁跟着词出现的小装饰（对应 sonnetGuides.ts、sonnetFrameDecor.ts、sonnetTextFixedGeo.ts、
// sonnetStaffView.ts、sonnetStaffNotation.ts、sonnetFrameOverlay.ts）：
// 引线（词入场前从侧面画进来的彗星线和迸开的小形状）、词框（四边描出 + 四角小装饰）、
// 词背后的浮标（空心框 / 圆环准星 / 双拱 / 实心球阴影线 / 音阶 / 折线）、♪ 变成循环演奏《La Folia》的五线谱、屏幕外框。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal fun easeSonnetInOut(v: Double) = cubicBezier(.65, 0.0, .35, 1.0, v)
internal fun easeSonnetExpoOut(v: Double) = if (v == 1.0) 1.0 else 1 - 2.0.pow(-10 * v)
internal fun easeSonnetElasticOut(v: Double): Double {
    val p = .3
    return 2.0.pow(-10 * v) * sin((v - p / 4) * (2 * PI) / p) + 1
}

internal fun sonnetGlyphMotionDuration(start: Double, end: Double): Double {
    val d = max(.001, end - start)
    return min(min(1.8, max(.65, d * .42)), d * .72)
}

private fun lineSeg(c: Canvas, paint: Paint, x0: Double, y0: Double, x1: Double, y1: Double) =
    c.drawLine(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), paint)

private fun strokeP(paint: Paint, color: Int, width: Double, alpha: Double) {
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = width.toFloat()
    paint.strokeCap = Paint.Cap.BUTT
    paint.strokeJoin = Paint.Join.MITER
    paint.color = sArgb(color, alpha)
}

private fun fillP(paint: Paint, color: Int, alpha: Double) {
    paint.style = Paint.Style.FILL
    paint.color = sArgb(color, alpha)
}

// ---------------------------------------------------------------------------------------------
// 引线

private class GShape(val type: Int, val size: Double, val angle: Double, val speed: Double, val rotSpeed: Double)
private class GTrail(val p: DoubleArray, val delay: Double)
private class GRect(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val thickness: Double, val delay: Double, val duration: Double)

internal class SonnetGuide(
    val x: Double,
    val y: Double,
    val startTime: Double,
    val endTime: Double,
    val maxAlpha: Double,
    private val isHero: Boolean,
    private val color: Int,
    private val p0x: Double,
    private val p0y: Double,
) {
    private val shapes = ArrayList<GShape>()
    private val trails = ArrayList<GTrail>()
    private var rect: GRect? = null
    private val sAlpha = if (isHero) .8 else .6
    private val strokeAlpha = if (isHero) .82 else .55

    companion object {
        fun build(seg: TSegment, px: Double, py: Double, enterX: Double, enterY: Double, timingPhase: Double, role: Int, theme: FxTheme, fontSize: Double, textStart: Double, rnd: java.util.Random): SonnetGuide {
            val hero = isSonnetEmphasis(role)
            val dir = if (timingPhase < .5) -1 else 1
            val sx = if (enterX != 0.0) enterX else dir * fontSize * 1.8
            val sy = if (enterY != 0.0) enterY else -fontSize * .9
            val lead = min(.38, max(.2, .18 + (seg.endTime - seg.startTime) * .1))
            val g = SonnetGuide(px, py, textStart - lead, textStart + .65, if (hero) .95 else .7, hero, if (hero) theme.accent else theme.secondary, sx, sy)
            repeat(if (hero) 6 else 3) {
                val type = (rnd.nextDouble() * 4).toInt()
                val size = (if (hero) 3.0 else 1.5) + rnd.nextDouble() * 3.5
                g.shapes += GShape(type, size, rnd.nextDouble() * PI * 2, (15 + rnd.nextDouble() * 45) * (if (hero) 1.0 else .7), (rnd.nextDouble() - .5) * 8)
            }
            if (hero || rnd.nextDouble() > .4) {
                val d = if (rnd.nextDouble() > .5) 1 else -1
                val yo = (rnd.nextDouble() - .5) * fontSize * .8
                g.trails += GTrail(doubleArrayOf(
                    -d * fontSize * 2.5, yo + fontSize * 1.5, -d * fontSize * .8, yo - fontSize * 2.0,
                    d * fontSize * .8, yo + fontSize * 2.0, d * fontSize * 2.5, yo - fontSize * 1.5,
                ), rnd.nextDouble() * .15)
            }
            if (hero || rnd.nextDouble() > .6) {
                val d = if (rnd.nextDouble() > .5) 1 else -1
                g.trails += GTrail(doubleArrayOf(
                    -fontSize * 2.0, -d * fontSize * 1.8, fontSize * 2.0, d * fontSize * 1.8,
                    -fontSize * 2.0, d * fontSize * 1.8, fontSize * 2.0, -d * fontSize * 1.8,
                ), rnd.nextDouble() * .1)
            }
            if (rnd.nextDouble() > .4) {
                val length = fontSize * (1.2 + rnd.nextDouble() * 1.5)
                val thickness = (if (hero) 6.0 else 3.0) + rnd.nextDouble() * 8
                val angle = (rnd.nextDouble() - .5) * PI
                val rx = (rnd.nextDouble() - .5) * fontSize * 1.2
                val ry = (rnd.nextDouble() - .5) * fontSize * 1.2
                g.rect = GRect(rx, ry, rx + cos(angle) * length, ry + sin(angle) * length, thickness, rnd.nextDouble() * .15, .25 + rnd.nextDouble() * .2)
            }
            return g
        }

        private fun bez(p: DoubleArray, t: Double, out: DoubleArray) {
            val mt = 1 - t
            val a = mt * mt * mt; val b = 3 * mt * mt * t; val cc = 3 * mt * t * t; val d = t * t * t
            out[0] = a * p[0] + b * p[2] + cc * p[4] + d * p[6]
            out[1] = a * p[1] + b * p[3] + cc * p[5] + d * p[7]
        }
    }

    private val main by lazy { doubleArrayOf(p0x, p0y, p0x * .6, p0y * .4, p0x * .2, p0y * .1, 0.0, 0.0) }
    private val tmp = DoubleArray(2)
    private val tmp2 = DoubleArray(2)

    fun draw(c: Canvas, progress: Double, alpha: Double, paint: Paint, path: Path) {
        val save = c.save()
        c.translate(x.toFloat(), y.toFloat())
        val drawP = tc01(progress / .35)
        val fade = 1 - tc01((progress - .4) / .3)
        if (drawP > 0 && fade > 0) {
            val steps = 20
            var px = p0x; var py = p0y
            for (i in 1..steps) {
                bez(main, (i.toDouble() / steps) * drawP, tmp)
                val intensity = (i.toDouble() / steps).pow(2)
                strokeP(paint, color, (if (isHero) 2.5 else 1.5) + intensity * (if (isHero) 5.0 else 3.0), min(1.0, intensity * strokeAlpha * fade * 1.6) * alpha)
                lineSeg(c, paint, px, py, tmp[0], tmp[1])
                px = tmp[0]; py = tmp[1]
            }
            bez(main, drawP, tmp)
            fillP(paint, color, .5 * fade * alpha)
            c.drawCircle(tmp[0].toFloat(), tmp[1].toFloat(), if (isHero) 14f else 9f, paint)
            fillP(paint, 0xffffff, fade * alpha)
            c.drawCircle(tmp[0].toFloat(), tmp[1].toFloat(), if (isHero) 4.5f else 3f, paint)
        }
        for (trail in trails) {
            val lp = (progress - trail.delay) / .55
            if (lp > -.15 && fade > 0 && lp > 0 && lp < 1.3) {
                val headT = min(1.0, lp)
                val tailT = max(0.0, lp - .35)
                if (headT > tailT) {
                    bez(trail.p, tailT, tmp2)
                    var px = tmp2[0]; var py = tmp2[1]
                    for (i in 1..25) {
                        bez(trail.p, tailT + (i / 25.0) * (headT - tailT), tmp)
                        val intensity = (i / 25.0).pow(2)
                        strokeP(paint, color, (if (isHero) 2.0 else 1.0) + intensity * (if (isHero) 5.0 else 2.5), intensity * strokeAlpha * fade * .9 * alpha)
                        lineSeg(c, paint, px, py, tmp[0], tmp[1])
                        px = tmp[0]; py = tmp[1]
                    }
                }
                if (headT > 0 && headT < 1) {
                    bez(trail.p, headT, tmp)
                    val hx = tmp[0].toFloat(); val hy = tmp[1].toFloat()
                    fillP(paint, color, .9 * fade * alpha); c.drawCircle(hx, hy, if (isHero) 7f else 4f, paint)
                    fillP(paint, 0xffffff, fade * alpha); c.drawCircle(hx, hy, if (isHero) 2.5f else 1.5f, paint)
                    strokeP(paint, color, if (isHero) 2.0 else 1.0, .4 * fade * alpha); c.drawCircle(hx, hy, if (isHero) 20f else 12f, paint)
                }
            }
        }
        rect?.let { r ->
            val lp = (progress - r.delay) / r.duration
            if (lp > 0 && lp < 1.3 && fade > 0) {
                val headT = tc01(lp * 1.5)
                val tailT = tc01((lp - .3) * 1.5)
                if (headT > tailT) {
                    val hx = r.x0 + (r.x1 - r.x0) * headT; val hy = r.y0 + (r.y1 - r.y0) * headT
                    val tx = r.x0 + (r.x1 - r.x0) * tailT; val ty = r.y0 + (r.y1 - r.y0) * tailT
                    strokeP(paint, color, r.thickness, strokeAlpha * fade * .7 * alpha); lineSeg(c, paint, tx, ty, hx, hy)
                    strokeP(paint, 0xffffff, r.thickness * .3, strokeAlpha * fade * .9 * alpha); lineSeg(c, paint, tx, ty, hx, hy)
                }
            }
        }
        val burst = tc01((progress - .3) / .7)
        val ease = 1 - (1 - burst).pow(3)
        val shapeAlpha = (1 - burst) * (if (isHero) 1.0 else .8)
        if (shapeAlpha > .002) for (s in shapes) {
            val ss = c.save()
            c.translate((cos(s.angle) * s.speed * ease).toFloat(), (sin(s.angle) * s.speed * ease).toFloat())
            c.rotate(Math.toDegrees(s.rotSpeed * burst).toFloat())
            val sc = (1 - burst * .4).toFloat()
            c.scale(sc, sc)
            val z = s.size.toFloat()
            val a = sAlpha * shapeAlpha * alpha
            when (s.type) {
                0 -> { fillP(paint, color, a); c.drawCircle(0f, 0f, z, paint) }
                1 -> { fillP(paint, color, a); c.drawRect(-z, -z, z, z, paint) }
                2 -> { strokeP(paint, color, 2.0, a); c.drawLine(-z, 0f, z, 0f, paint); c.drawLine(0f, -z, 0f, z, paint) }
                else -> {
                    path.reset(); path.moveTo(0f, -z); path.lineTo(z, 0f); path.lineTo(0f, z); path.lineTo(-z, 0f); path.close()
                    fillP(paint, color, a); c.drawPath(path, paint)
                }
            }
            c.restoreToCount(ss)
        }
        c.restoreToCount(save)
    }
}

// ---------------------------------------------------------------------------------------------
// 词框

internal fun sonnetFrameDecorSpec(seg: TSegment): Pair<Boolean, Int> {
    val h = tHash("${seg.text}:${seg.startOffset}:${seg.endOffset}:frame-decor")
    return ((h and 1023) / 1024.0 < .4) to ((h ushr 10) % 4).toInt()
}

internal class SonnetFrameDecor(
    val x: Double,
    val y: Double,
    val rotation: Double,
    private val variant: Int,
    private val halfW: Double,
    private val halfH: Double,
    private val pad: Double,
    private val fontSize: Double,
    private val color: Int,
    val startTime: Double,
    val endTime: Double,
) {
    private val cornerGap = (min(halfW, halfH) * (if (variant == 1) .42 else .3)).coerceIn(6.0, 30.0)
    private val strokeWidth = (fontSize * .03).coerceIn(1.2, 2.2)
    // 四角：左上、右上、右下、左下
    private val cx = doubleArrayOf(-halfW, halfW, halfW, -halfW)
    private val cy = doubleArrayOf(-halfH, -halfH, halfH, halfH)
    private val csx = doubleArrayOf(-1.0, 1.0, 1.0, -1.0)
    private val csy = doubleArrayOf(-1.0, -1.0, 1.0, 1.0)

    companion object {
        fun build(seg: TSegment, p: SPlacement, px: Double, py: Double, theme: FxTheme, fontSize: Double, shotStart: Double, shotEnd: Double, firstGlyphStart: Double): SonnetFrameDecor? {
            if (p.role == SR_DECOR) return null
            val (applied, variant) = sonnetFrameDecorSpec(seg)
            if (!applied) return null
            val pad = (fontSize * .22).coerceIn(8.0, 20.0)
            val q = Math.round(p.rotation / (PI / 2))
            val odd = abs(p.rotation - q * (PI / 2)) < 1e-6 && abs(q % 2) == 1L
            val fw = if (odd) p.measuredHeight else p.measuredWidth
            val fh = if (odd) p.measuredWidth else p.measuredHeight
            val base = theme.primary
            fun dim(s: Int) = (((base shr s) and 255) * .55).roundToInt() shl s
            val color = dim(16) or dim(8) or dim(0)
            val grow = sonnetGlyphMotionDuration(shotStart, shotEnd) * 1.25
            return SonnetFrameDecor(px, py, p.rotation, variant, fw / 2 + pad, fh / 2 + pad, pad, fontSize, color, firstGlyphStart, firstGlyphStart + grow)
        }
    }

    private fun sideEnds(side: Int, out: DoubleArray) {
        val fx = cx[side]; val fy = cy[side]
        val tx = cx[(side + 1) % 4]; val ty = cy[(side + 1) % 4]
        val ix = if (tx == fx) 0.0 else cornerGap * (if (tx > fx) 1 else -1)
        val iy = if (ty == fy) 0.0 else cornerGap * (if (ty > fy) 1 else -1)
        out[0] = fx + ix; out[1] = fy + iy; out[2] = tx - ix; out[3] = ty - iy
    }

    private val ends = DoubleArray(4)

    private fun ornament(eased: Double, i: Int) = easeSonnetElasticOut(tc01((eased - .35 - i * .14) / .3))

    fun draw(c: Canvas, progress: Double, alpha: Double, paint: Paint, path: Path) {
        val eased = easeSonnetExpoOut(tc01(progress))
        if (eased <= 0) return
        val save = c.save()
        c.translate(x.toFloat(), y.toFloat())
        c.rotate(Math.toDegrees(rotation).toFloat())
        val dashed = variant == 3
        for (side in 0 until 4) {
            val sp = tc01((eased - side * .2) / .4)
            if (sp <= 0) continue
            sideEnds(side, ends)
            val (sx, sy, ex, ey) = ends
            strokeP(paint, color, strokeWidth, .85 * alpha)
            if (!dashed) { lineSeg(c, paint, sx, sy, sx + (ex - sx) * sp, sy + (ey - sy) * sp); continue }
            val len = hypot(ex - sx, ey - sy)
            if (len < 1) continue
            val ux = (ex - sx) / len; val uy = (ey - sy) / len
            val dash = (fontSize * .14).coerceIn(5.0, 8.0)
            val gap = dash * .7
            val traced = len * sp
            var o = 0.0
            while (o + dash <= traced + .001) {
                lineSeg(c, paint, sx + ux * o, sy + uy * o, sx + ux * (o + dash), sy + uy * (o + dash))
                o += dash + gap
            }
        }
        when (variant) {
            0 -> {
                val arm = (pad * .8).coerceIn(5.0, 12.0)
                for (i in 0 until 4) {
                    val op = ornament(eased, i)
                    if (op <= .02) continue
                    val ix = cx[i] + csx[i] * 3; val iy = cy[i] + csy[i] * 3
                    strokeP(paint, color, strokeWidth, .9 * min(1.0, op) * alpha)
                    path.reset()
                    path.moveTo((ix + csx[i] * arm * op).toFloat(), iy.toFloat()); path.lineTo(ix.toFloat(), iy.toFloat()); path.lineTo(ix.toFloat(), (iy + csy[i] * arm * op).toFloat())
                    c.drawPath(path, paint)
                }
            }
            1 -> {
                val r = (pad * .55).coerceIn(4.0, 9.0)
                for (i in 0 until 4) {
                    val op = ornament(eased, i)
                    if (op <= .02) continue
                    val petal = (r * .44 * op).toFloat()
                    val x0 = cx[i].toFloat(); val y0 = cy[i].toFloat(); val rf = r.toFloat()
                    fillP(paint, color, .8 * alpha)
                    if (petal > 0) {
                        c.drawCircle(x0 - rf, y0, petal, paint); c.drawCircle(x0 + rf, y0, petal, paint)
                        c.drawCircle(x0, y0 - rf, petal, paint); c.drawCircle(x0, y0 + rf, petal, paint)
                    }
                    val core = (r * .3 * op).toFloat()
                    if (core > 0) { fillP(paint, 0xffffff, .5 * alpha); c.drawCircle(x0, y0, core, paint) }
                }
            }
            2 -> {
                val arm = pad.coerceIn(6.0, 14.0)
                for (i in 0 until 4) {
                    val op = ornament(eased, i)
                    if (op <= .02) continue
                    val ix = cx[i] + csx[i] * 2.5; val iy = cy[i] + csy[i] * 2.5
                    strokeP(paint, color, strokeWidth * 1.4, .9 * alpha)
                    path.reset()
                    path.moveTo((ix + csx[i] * arm * op).toFloat(), iy.toFloat()); path.lineTo(ix.toFloat(), iy.toFloat()); path.lineTo(ix.toFloat(), (iy + csy[i] * arm * op).toFloat())
                    c.drawPath(path, paint)
                    strokeP(paint, color, strokeWidth * .8, .5 * alpha)
                    path.reset()
                    path.moveTo((ix + csx[i] * (arm * op + 4)).toFloat(), (iy + csy[i] * 4).toFloat())
                    path.lineTo((ix + csx[i] * 4).toFloat(), (iy + csy[i] * 4).toFloat())
                    path.lineTo((ix + csx[i] * 4).toFloat(), (iy + csy[i] * (arm * op + 4)).toFloat())
                    c.drawPath(path, paint)
                }
                val diamond = (pad * .45).coerceIn(3.5, 7.0)
                for (side in 0 until 4) {
                    val op = ornament(eased, side)
                    if (op <= .02) continue
                    sideEnds(side, ends)
                    val mx = (ends[0] + ends[2]) / 2; val my = (ends[1] + ends[3]) / 2
                    val s = diamond * op
                    path.reset()
                    path.moveTo(mx.toFloat(), (my - s).toFloat()); path.lineTo((mx + s).toFloat(), my.toFloat())
                    path.lineTo(mx.toFloat(), (my + s).toFloat()); path.lineTo((mx - s).toFloat(), my.toFloat()); path.close()
                    fillP(paint, color, .85 * alpha); c.drawPath(path, paint)
                }
            }
            else -> {
                val size = (pad * .6).coerceIn(4.0, 9.0)
                for (i in 0 until 4) {
                    val op = ornament(eased, i)
                    if (op <= .02) continue
                    val dx = csx[i] / sqrt(2.0); val dy = csy[i] / sqrt(2.0)
                    val qx = csy[i] / sqrt(2.0); val qy = -csx[i] / sqrt(2.0)
                    val tipX = cx[i] + dx * (2 + size * op); val tipY = cy[i] + dy * (2 + size * op)
                    val bx = cx[i] + dx * 2; val by = cy[i] + dy * 2
                    val half = size * .7 * op
                    path.reset()
                    path.moveTo(tipX.toFloat(), tipY.toFloat())
                    path.lineTo((bx + qx * half).toFloat(), (by + qy * half).toFloat())
                    path.lineTo((bx - qx * half).toFloat(), (by - qy * half).toFloat()); path.close()
                    fillP(paint, color, .85 * alpha); c.drawPath(path, paint)
                    fillP(paint, color, .9 * alpha); c.drawCircle(cx[i].toFloat(), cy[i].toFloat(), strokeWidth.toFloat(), paint)
                }
            }
        }
        c.restoreToCount(save)
    }
}

// ---------------------------------------------------------------------------------------------
// 词背后的浮标

private val HOLLOW = listOf("straight-frame", "rotated-frame", "orbit-crosshair", "split-arches")
private val SOLID = listOf("orb-hatch", "music-steps", "bent-lines")

private fun sonnetTextGeoPlan(seed: Int, chorus: Boolean): String {
    fun hollow(divisor: Int, offset: Int): String {
        val idx = seed / divisor + offset
        return HOLLOW[((idx % 4) + 4) % 4]
    }
    if (chorus) {
        val cs = ((seed % 10) + 10) % 10
        if (cs < 9) return hollow(10, cs)
        return SOLID[(seed / 10) % 3]
    }
    val legacy = ((seed % 4) + 4) % 4
    if (legacy == 1 || legacy == 2) return hollow(4, legacy)
    return SOLID[(seed / 4) % 3]
}

internal class SonnetTextGeo(private val seed: Int, private val chorus: Boolean, fontSize: Double, layoutWidth: Double, private val theme: FxTheme) {
    private val plan = sonnetTextGeoPlan(seed, chorus)
    private val color = if (seed % 2 == 0) theme.primary else theme.secondary
    private val alpha = (if (chorus) .4 else .25) + (seed % 10) * .03
    private val mult = if (chorus) 1.5 + (seed % 5) * .3 else 1.0
    private val w = max(fontSize * 2.5 * mult, layoutWidth * .12 * mult)
    private val h = max(fontSize * 1.8 * mult, layoutWidth * .08 * mult)
    private val fs = fontSize
    private val oval = RectF()

    fun draw(c: Canvas, a: Double, paint: Paint, path: Path) {
        val sec = theme.secondary
        when (plan) {
            "orbit-crosshair" -> {
                val r = min(w, h) * .46
                strokeP(paint, color, 1.5, alpha * a); c.drawCircle(0f, 0f, r.toFloat(), paint)
                strokeP(paint, sec, 1.0, alpha * .72 * a)
                c.drawCircle((-w * .17).toFloat(), 0f, (r * .72).toFloat(), paint)
                c.drawCircle((w * .17).toFloat(), 0f, (r * .72).toFloat(), paint)
                strokeP(paint, color, 1.0, alpha * .64 * a)
                lineSeg(c, paint, -w * .62, 0.0, w * .62, 0.0)
                lineSeg(c, paint, 0.0, -h * .62, 0.0, h * .62)
            }
            "split-arches" -> {
                val hw = w * .46
                val ar = min(w * .34, h * .52)
                for ((index, d) in intArrayOf(-1, 1).withIndex()) {
                    val x = d * hw * .42
                    fun arch(rr: Double, col: Int, width: Double, al: Double) {
                        path.reset()
                        path.moveTo((x - rr).toFloat(), (h * .42).toFloat())
                        path.lineTo((x - rr).toFloat(), 0f)
                        oval.set((x - rr).toFloat(), (-rr).toFloat(), (x + rr).toFloat(), rr.toFloat())
                        path.arcTo(oval, 180f, 180f, false)
                        path.lineTo((x + rr).toFloat(), (h * .42).toFloat())
                        strokeP(paint, col, width, al * a); c.drawPath(path, paint)
                    }
                    arch(ar * .72, if (index == 0) color else sec, 1.5, alpha)
                    arch(ar * .48, if (index == 0) sec else color, 1.0, alpha * .58)
                }
                strokeP(paint, color, 2.0, alpha * .72 * a)
                lineSeg(c, paint, -hw, h * .42, hw, h * .42)
            }
            "straight-frame", "rotated-frame" -> {
                val rot = plan == "rotated-frame"
                val fw = if (rot) w * .8 else w
                val fh = if (rot) h * .8 else h
                val save = c.save()
                if (rot) c.rotate(45f)
                strokeP(paint, color, max(1.5, fs * .02), alpha * a)
                c.drawRect((-fw / 2).toFloat(), (-fh / 2).toFloat(), (fw / 2).toFloat(), (fh / 2).toFloat(), paint)
                if (chorus && seed % 2 == 0) {
                    strokeP(paint, color, 1.0, alpha * .5 * a)
                    c.drawRect((-fw * .6).toFloat(), (-fh * .6).toFloat(), (fw * .6).toFloat(), (fh * .6).toFloat(), paint)
                }
                c.restoreToCount(save)
            }
            "music-steps" -> {
                val heights = doubleArrayOf(.24, .35, .2, .82, .3, .1, .23, .16)
                val spacing = w / (heights.size + 1)
                heights.forEachIndexed { i, hr ->
                    val x = -w / 2 + spacing * (i + 1)
                    val base = h * (.12 - i * .035)
                    strokeP(paint, if (i % 2 == 0) theme.accent else sec, max(2.0, h * .025), alpha * .52 * a)
                    lineSeg(c, paint, x - spacing * .12, base - h * hr * .5, x + spacing * .12, base + h * hr * .5)
                }
            }
            "bent-lines" -> {
                for (i in 0 until 5) {
                    val x = -w * .34 + i * w * .17
                    strokeP(paint, if (i % 2 == 0) theme.accent else sec, max(2.0, h * .022), alpha * .52 * a)
                    path.reset()
                    path.moveTo((x - w * .16).toFloat(), (-h * (.42 - i * .035)).toFloat())
                    path.lineTo(x.toFloat(), (-h * (.08 - i * .025)).toFloat())
                    path.lineTo((x - w * .015).toFloat(), (h * (.35 + i * .035)).toFloat())
                    c.drawPath(path, paint)
                }
            }
            else -> {
                val r = w * .5
                fillP(paint, color, alpha * .15 * a); c.drawCircle(0f, 0f, r.toFloat(), paint)
                val sp = max(4.0, w * .05)
                strokeP(paint, color, 1.5, alpha * .6 * a)
                var o = -r
                while (o < r) {
                    val lh = sqrt(max(0.0, r * r - o * o))
                    lineSeg(c, paint, o + r * .4, -lh + r * .4, o + r * .4, lh + r * .4)
                    o += sp
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 五线谱（♪）

private val LA_FOLIA = listOf(
    doubleArrayOf(6.0, 1.0, 0.0), doubleArrayOf(6.0, 1.5, 0.0), doubleArrayOf(7.0, .5, 0.0), doubleArrayOf(5.0, 1.0, 1.0),
    doubleArrayOf(5.0, 1.0, 1.0), doubleArrayOf(5.0, 1.0, 1.0), doubleArrayOf(6.0, 1.0, 0.0), doubleArrayOf(6.0, 1.5, 0.0),
    doubleArrayOf(6.0, .5, 0.0), doubleArrayOf(7.0, 1.0, 0.0), doubleArrayOf(7.0, 1.0, 0.0), doubleArrayOf(7.0, 1.0, 0.0),
    doubleArrayOf(8.0, 1.0, 0.0), doubleArrayOf(8.0, 1.5, 0.0), doubleArrayOf(8.0, .5, 0.0), doubleArrayOf(7.0, 1.0, 0.0),
    doubleArrayOf(7.0, 1.0, 0.0), doubleArrayOf(7.0, 1.0, 0.0), doubleArrayOf(6.0, 1.0, 0.0), doubleArrayOf(6.0, 1.5, 0.0),
    doubleArrayOf(5.0, .5, 1.0), doubleArrayOf(6.0, 3.0, 0.0),
)
private val LA_FOLIA_STARTS: DoubleArray = run {
    var b = 0.0
    DoubleArray(LA_FOLIA.size) { i -> val s = b; b += LA_FOLIA[i][1]; s }
}
private val LA_FOLIA_BEATS = LA_FOLIA.sumOf { it[1] }
private const val LA_FOLIA_CYCLE = 8.0

internal class SonnetStaff(baseFontSize: Double, width: Double, private val primary: Int, private val accent: Int, private val shotStart: Double) {
    private val staffWidth = max(300.0, width * .6)
    private val ls = baseFontSize * .25
    private val halfW = staffWidth / 2
    private val halfH = ls * 2
    private val playable = staffWidth * .92
    private val beatW = playable / LA_FOLIA_BEATS
    private val oval = RectF()

    fun draw(c: Canvas, time: Double, a: Double, paint: Paint, path: Path) {
        strokeP(paint, primary, 2.0, .3 * a)
        for (i in 0 until 5) { val y = -halfH + i * ls; lineSeg(c, paint, -halfW, y, halfW, y) }
        strokeP(paint, primary, 1.0, .16 * a)
        for (bar in 1 until 8) { val x = -playable / 2 + beatW * bar * 3; lineSeg(c, paint, x, -halfH, x, halfH) }
        strokeP(paint, primary, 4.0, .5 * a); lineSeg(c, paint, -halfW + 10, -halfH, -halfW + 10, halfH)
        strokeP(paint, primary, 2.0, .5 * a); lineSeg(c, paint, halfW - 10, -halfH, halfW - 10, halfH)
        strokeP(paint, primary, 6.0, .5 * a); lineSeg(c, paint, halfW - 4, -halfH, halfW - 4, halfH)
        val elapsed = ((time - shotStart) % LA_FOLIA_CYCLE + LA_FOLIA_CYCLE) % LA_FOLIA_CYCLE
        val beat = (elapsed / LA_FOLIA_CYCLE) * LA_FOLIA_BEATS
        val cursorX = -playable / 2 + beatW * beat
        strokeP(paint, accent, 1.5, .34 * a); lineSeg(c, paint, cursorX, -halfH - ls * .8, cursorX, halfH + ls * .8)
        LA_FOLIA.forEachIndexed { index, note ->
            val step = note[0]; val beats = note[1]; val sharp = note[2] > 0
            val start = LA_FOLIA_STARTS[index]
            val active = beat >= start && beat < start + beats
            val pulse = if (active) (sin(elapsed * PI * 5 + index * .4) + 1) * .5 else 0.0
            val ns = if (active) 1 + pulse * .12 else 1.0
            val rx = ls * .42 * ns
            val ry = ls * .29 * ns
            val x = -playable / 2 + beatW * (start + beats * .5)
            val y = halfH - step * ls * .5
            val al = if (active) .78 + pulse * .16 else .28 + (index % 3) * .03
            val stemDown = step >= 6
            val stemX = x + if (stemDown) -rx else rx
            val stemEnd = y + if (stemDown) ls * 3.1 else -ls * 3.1
            fillP(paint, accent, al * a)
            oval.set((x - rx).toFloat(), (y - ry).toFloat(), (x + rx).toFloat(), (y + ry).toFloat())
            c.drawOval(oval, paint)
            strokeP(paint, primary, 1.6, min(.9, al + .08) * a)
            lineSeg(c, paint, stemX, y, stemX, stemEnd)
            if (beats <= .5) {
                val fd = if (stemDown) -1 else 1
                path.reset()
                path.moveTo(stemX.toFloat(), stemEnd.toFloat())
                path.quadTo((stemX + ls * 1.1).toFloat(), (stemEnd + ls * .55 * fd).toFloat(), (stemX + ls * .1).toFloat(), (stemEnd + ls * fd).toFloat())
                c.drawPath(path, paint)
            }
            if (sharp) {
                val sx = x - rx * 2.3
                val sh = ls * 1.15
                strokeP(paint, primary, 1.2, min(.86, al + .08) * a)
                lineSeg(c, paint, sx - ls * .16, y - sh * .5, sx - ls * .16, y + sh * .5)
                lineSeg(c, paint, sx + ls * .16, y - sh * .5, sx + ls * .16, y + sh * .5)
                lineSeg(c, paint, sx - ls * .34, y - ls * .12, sx + ls * .34, y - ls * .28)
                lineSeg(c, paint, sx - ls * .34, y + ls * .28, sx + ls * .34, y + ls * .12)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 屏幕外框

internal fun drawSonnetFrameOverlay(c: Canvas, w: Double, h: Double, primary: Int, paint: Paint, path: Path, starPaint: Paint) {
    val px = max(30.0, w * .05)
    val py = max(30.0, h * .05)
    fillP(paint, primary, .8)
    c.drawRect(px.toFloat(), py.toFloat(), (px + 30).toFloat(), (py + 4).toFloat(), paint)
    strokeP(paint, primary, 1.0, .5); lineSeg(c, paint, px, py + 16, px, py + 120)
    fillP(paint, primary, .8)
    c.drawRect((w - px - 4).toFloat(), (h - py - 16).toFloat(), (w - px).toFloat(), (h - py).toFloat(), paint)
    strokeP(paint, primary, 1.0, .5)
    lineSeg(c, paint, w - px - 160, h - py, w - px - 20, h - py)
    lineSeg(c, paint, w - px, h - py - 180, w - px, h - py - 30)
    strokeP(paint, primary, 1.0, .8)
    lineSeg(c, paint, w - px - 6, py + 20, w - px + 6, py + 20)
    lineSeg(c, paint, w - px, py + 14, w - px, py + 26)
    path.reset()
    path.moveTo(px.toFloat(), (h - py - 4).toFloat()); path.lineTo((px + 4).toFloat(), (h - py).toFloat())
    path.lineTo(px.toFloat(), (h - py + 4).toFloat()); path.lineTo((px - 4).toFloat(), (h - py).toFloat()); path.close()
    fillP(paint, primary, .7); c.drawPath(path, paint)
    starPaint.color = sArgb(primary, .6)
    starPaint.textSize = 12f
    starPaint.textAlign = Paint.Align.RIGHT
    val fm = starPaint.fontMetrics
    c.drawText("✦", (w - px - 10).toFloat(), (h - py - (fm.ascent + fm.descent) / 2).toFloat(), starPaint)
}
