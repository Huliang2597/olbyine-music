// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁的逐笔描绘图形（对应 sonnetAnimatedGraphics.ts）：先把 moveTo / lineTo / arc… 记成命令，
// 每帧按进度只画出每条线的前一段（错开起笔、各自缓出），填充按进度淡入或像卷帘一样拉开。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun sArgb(color: Int, alpha: Double): Int =
    (color and 0xffffff) or ((alpha.coerceIn(0.0, 1.0) * 255).roundToInt() shl 24)

private sealed class SEl {
    class Move(val x: Double, val y: Double) : SEl()
    class Line(val x: Double, val y: Double, val len: Double, val lx: Double, val ly: Double) : SEl()
    class Quad(val cx: Double, val cy: Double, val tx: Double, val ty: Double, val len: Double, val lx: Double, val ly: Double) : SEl()
    class Bez(val c1x: Double, val c1y: Double, val c2x: Double, val c2y: Double, val tx: Double, val ty: Double, val len: Double, val lx: Double, val ly: Double) : SEl()
    class Arc(val cx: Double, val cy: Double, val r: Double, val start: Double, val diff: Double, val len: Double) : SEl()
    class RectHint(val x: Double, val y: Double, val w: Double, val h: Double) : SEl()
}

private class SCmd(
    val stroke: Boolean,
    val path: List<SEl>,
    val length: Double,
    val color: Int,
    val width: Double,
    val alpha: Double,
    val sx: Double,
    val sy: Double,
) {
    var delay = 0.0
    var span = 1.0
}

/** 可按进度逐笔描出来的图形（AnimatedGraphics）。坐标是图形自己的局部坐标。 */
internal class SAnimG(seed: Long) {
    private val rnd = java.util.Random(seed)
    private val commands = ArrayList<SCmd>()
    private var cur = ArrayList<SEl>()
    private var curLen = 0.0
    private var lastX = 0.0
    private var lastY = 0.0
    private var pathStartX = 0.0
    private var pathStartY = 0.0
    private var scheduled = false
    var rotation = 0.0
    var visible = true
    /** 遮罩矩形（局部坐标）。 */
    var clip: RectF? = null

    private fun push(e: SEl) {
        if (cur.isEmpty()) { pathStartX = lastX; pathStartY = lastY }
        cur += e
    }

    fun moveTo(x: Double, y: Double): SAnimG { push(SEl.Move(x, y)); lastX = x; lastY = y; return this }

    fun lineTo(x: Double, y: Double): SAnimG {
        val len = hypot(x - lastX, y - lastY)
        push(SEl.Line(x, y, len, lastX, lastY)); curLen += len; lastX = x; lastY = y
        return this
    }

    fun quadraticCurveTo(cx: Double, cy: Double, tx: Double, ty: Double): SAnimG {
        val len = hypot(cx - lastX, cy - lastY) + hypot(tx - cx, ty - cy)
        push(SEl.Quad(cx, cy, tx, ty, len, lastX, lastY)); curLen += len; lastX = tx; lastY = ty
        return this
    }

    fun bezierCurveTo(c1x: Double, c1y: Double, c2x: Double, c2y: Double, tx: Double, ty: Double): SAnimG {
        val len = hypot(c1x - lastX, c1y - lastY) + hypot(c2x - c1x, c2y - c1y) + hypot(tx - c2x, ty - c2y)
        push(SEl.Bez(c1x, c1y, c2x, c2y, tx, ty, len, lastX, lastY)); curLen += len; lastX = tx; lastY = ty
        return this
    }

    fun arc(cx: Double, cy: Double, r: Double, start: Double, end: Double, anticlockwise: Boolean = false): SAnimG {
        var diff = end - start
        if (anticlockwise && diff > 0) diff -= PI * 2
        else if (!anticlockwise && diff < 0) diff += PI * 2
        val len = abs(diff) * r
        push(SEl.Arc(cx, cy, r, start, diff, len)); curLen += len
        lastX = cx + cos(end) * r; lastY = cy + sin(end) * r
        return this
    }

    fun circle(x: Double, y: Double, r: Double): SAnimG {
        val start = rnd.nextDouble() * PI * 2
        val anti = rnd.nextDouble() > .5
        val diff = if (anti) -PI * 2 else PI * 2
        moveTo(x + cos(start) * r, y + sin(start) * r)
        val len = PI * 2 * r
        push(SEl.Arc(x, y, r, start, diff, len)); curLen += len
        lastX = x + cos(start + diff) * r; lastY = y + sin(start + diff) * r
        return this
    }

    fun rect(x: Double, y: Double, w: Double, h: Double): SAnimG {
        push(SEl.RectHint(x, y, w, h))
        return moveTo(x, y).lineTo(x + w, y).lineTo(x + w, y + h).lineTo(x, y + h).lineTo(x, y)
    }

    fun stroke(color: Int, width: Double, alpha: Double): SAnimG {
        if (cur.isNotEmpty()) {
            commands += SCmd(true, cur, curLen, color, width, alpha, pathStartX, pathStartY)
            cur = ArrayList(); curLen = 0.0
        }
        return this
    }

    fun fill(color: Int, alpha: Double): SAnimG {
        if (cur.isNotEmpty()) {
            commands += SCmd(false, cur, curLen, color, 0.0, alpha, pathStartX, pathStartY)
            cur = ArrayList(); curLen = 0.0
        }
        return this
    }

    private fun schedule() {
        val golden = 0.6180339887498949
        var si = 0
        var fi = 0
        for (c in commands) {
            val index = if (c.stroke) si++ else fi++
            val slot = (index * golden) % 1.0
            val jitter = ((index.toLong() * 2654435761L) and 0xffffffffL) / 4294967296.0
            val delay = slot * if (c.stroke) .5 else .45
            val span = if (c.stroke) .32 + jitter * .26 else .4 + jitter * .25
            c.delay = delay
            c.span = min(span, 1 - delay)
        }
        scheduled = true
    }

    private val oval = RectF()

    private fun arcTo(p: Path, cx: Double, cy: Double, r: Double, start: Double, sweep: Double) {
        oval.set((cx - r).toFloat(), (cy - r).toFloat(), (cx + r).toFloat(), (cy + r).toFloat())
        val deg = Math.toDegrees(sweep)
        if (abs(deg) >= 360) {
            // arcTo 整圈会被当成 0，拆成两半。
            val half = (deg / 2).toFloat()
            p.arcTo(oval, Math.toDegrees(start).toFloat(), half, false)
            p.arcTo(oval, Math.toDegrees(start).toFloat() + half, half, false)
        } else p.arcTo(oval, Math.toDegrees(start).toFloat(), deg.toFloat(), false)
    }

    private fun append(p: Path, e: SEl) {
        when (e) {
            is SEl.Move -> p.moveTo(e.x.toFloat(), e.y.toFloat())
            is SEl.Line -> p.lineTo(e.x.toFloat(), e.y.toFloat())
            is SEl.Quad -> p.quadTo(e.cx.toFloat(), e.cy.toFloat(), e.tx.toFloat(), e.ty.toFloat())
            is SEl.Bez -> p.cubicTo(e.c1x.toFloat(), e.c1y.toFloat(), e.c2x.toFloat(), e.c2y.toFloat(), e.tx.toFloat(), e.ty.toFloat())
            is SEl.Arc -> arcTo(p, e.cx, e.cy, e.r, e.start, e.diff)
            is SEl.RectHint -> Unit
        }
    }

    /** progress 0..1：描绘进度。alphaMul 乘到每条线 / 每块填充上。 */
    fun draw(c: Canvas, progress: Double, paint: Paint, path: Path, alphaMul: Double = 1.0) {
        if (!visible || commands.isEmpty()) return
        if (!scheduled) schedule()
        val save = c.save()
        if (rotation != 0.0) c.rotate(Math.toDegrees(rotation).toFloat())
        clip?.let { c.clipRect(it) }
        val raw = progress
        for (cmd in commands) {
            val localRaw = tc01((raw - cmd.delay) / cmd.span)
            val local = 1 - (1 - localRaw).pow(3)
            path.reset()
            val first = cmd.path.firstOrNull { it !is SEl.RectHint }
            if (first != null && first !is SEl.Move && first !is SEl.Arc) path.moveTo(cmd.sx.toFloat(), cmd.sy.toFloat())
            if (!cmd.stroke) {
                val ap = 1 - (1 - min(1.0, localRaw * 2)).pow(3)
                val a = cmd.alpha * ap * alphaMul
                if (a <= .002) continue
                val hint = cmd.path[0]
                if (cmd.path.size == 6 && hint is SEl.RectHint) {
                    path.addRect(hint.x.toFloat(), hint.y.toFloat(), (hint.x + hint.w * local).toFloat(), (hint.y + hint.h).toFloat(), Path.Direction.CW)
                } else for (e in cmd.path) append(path, e)
                paint.style = Paint.Style.FILL
                paint.color = sArgb(cmd.color, a)
                c.drawPath(path, paint)
            } else {
                if (cmd.length <= 0 || local <= 0) continue
                val target = cmd.length * local
                var acc = 0.0
                for (e in cmd.path) {
                    if (e is SEl.RectHint) continue
                    if (e is SEl.Move) { path.moveTo(e.x.toFloat(), e.y.toFloat()); continue }
                    if (acc >= target) break
                    val len = when (e) { is SEl.Line -> e.len; is SEl.Quad -> e.len; is SEl.Bez -> e.len; is SEl.Arc -> e.len; else -> 0.0 }
                    if (acc + len <= target) { append(path, e); acc += len; continue }
                    val r = (target - acc) / len
                    when (e) {
                        is SEl.Line -> path.lineTo((e.lx + (e.x - e.lx) * r).toFloat(), (e.ly + (e.y - e.ly) * r).toFloat())
                        is SEl.Arc -> arcTo(path, e.cx, e.cy, e.r, e.start, e.diff * r)
                        is SEl.Quad -> {
                            val ncx = e.lx + r * (e.cx - e.lx); val ncy = e.ly + r * (e.cy - e.ly)
                            val ntx = (1 - r) * (1 - r) * e.lx + 2 * (1 - r) * r * e.cx + r * r * e.tx
                            val nty = (1 - r) * (1 - r) * e.ly + 2 * (1 - r) * r * e.cy + r * r * e.ty
                            path.quadTo(ncx.toFloat(), ncy.toFloat(), ntx.toFloat(), nty.toFloat())
                        }
                        is SEl.Bez -> {
                            val q0x = e.lx + r * (e.c1x - e.lx); val q0y = e.ly + r * (e.c1y - e.ly)
                            val q1x = e.c1x + r * (e.c2x - e.c1x); val q1y = e.c1y + r * (e.c2y - e.c1y)
                            val q2x = e.c2x + r * (e.tx - e.c2x); val q2y = e.c2y + r * (e.ty - e.c2y)
                            val r0x = q0x + r * (q1x - q0x); val r0y = q0y + r * (q1y - q0y)
                            val r1x = q1x + r * (q2x - q1x); val r1y = q1y + r * (q2y - q1y)
                            path.cubicTo(q0x.toFloat(), q0y.toFloat(), r0x.toFloat(), r0y.toFloat(), (r0x + r * (r1x - r0x)).toFloat(), (r0y + r * (r1y - r0y)).toFloat())
                        }
                        else -> Unit
                    }
                    acc = target
                    break
                }
                val a = cmd.alpha * alphaMul
                if (a <= .002) continue
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = cmd.width.toFloat()
                paint.strokeCap = Paint.Cap.BUTT
                paint.strokeJoin = Paint.Join.MITER
                paint.color = sArgb(cmd.color, a)
                c.drawPath(path, paint)
            }
        }
        c.restoreToCount(save)
    }
}
