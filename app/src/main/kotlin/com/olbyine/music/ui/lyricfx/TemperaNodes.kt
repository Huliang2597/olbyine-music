// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩：保留模式的图形节点（代替 Pixi Graphics / Container）、图形工厂、曲线几何与色块运动
// （对应 temperaShapes.ts、temperaCurves.ts、temperaCompositionContext.ts、temperaBlocks.ts）。
// 几何在建场景时一次做成 Path，播放时只改节点的位置、缩放、旋转和透明度。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// 节点

internal class TGradient(val colors: IntArray, val angle: Double)

internal class TOp(
    val path: Path,
    val stroke: Boolean,
    val color: Int,
    val alpha: Double,
    val width: Float = 0f,
    val shader: Shader? = null,
)

/** 一个可变换的节点：pivot 是自身原点，alpha 逐级相乘（与 Pixi 的 worldAlpha 一致，不是组合成组）。 */
internal open class TNode {
    var x = 0.0
    var y = 0.0
    var pivotX = 0.0
    var pivotY = 0.0
    var scaleX = 1.0
    var scaleY = 1.0
    var rotation = 0.0
    var alpha = 1.0
    var visible = true
    val children = ArrayList<TNode>(0)
    val ops = ArrayList<TOp>(1)

    fun add(child: TNode) { children += child }

    fun setPos(px: Double, py: Double) { x = px; y = py }

    fun applyTransform(c: Canvas) {
        c.translate(x.toFloat(), y.toFloat())
        if (rotation != 0.0) c.rotate((rotation * 180 / PI).toFloat())
        if (scaleX != 1.0 || scaleY != 1.0) c.scale(scaleX.toFloat(), scaleY.toFloat())
        if (pivotX != 0.0 || pivotY != 0.0) c.translate(-pivotX.toFloat(), -pivotY.toFloat())
    }

    open fun draw(c: Canvas, paint: Paint, parentAlpha: Double) {
        if (!visible) return
        val a = alpha * parentAlpha
        if (a <= .001) return
        val save = c.save()
        applyTransform(c)
        for (op in ops) {
            paint.reset()
            paint.isAntiAlias = true
            paint.style = if (op.stroke) Paint.Style.STROKE else Paint.Style.FILL
            if (op.stroke) paint.strokeWidth = op.width
            paint.color = op.color or 0xff000000.toInt()
            paint.shader = op.shader
            val baseAlpha = (op.color ushr 24) / 255.0
            paint.alpha = (255 * (op.alpha * a * baseAlpha).coerceIn(0.0, 1.0)).roundToInt()
            c.drawPath(op.path, paint)
        }
        for (child in children) child.draw(c, paint, a)
        c.restoreToCount(save)
    }
}

private fun polyPath(poly: DoubleArray, close: Boolean = true): Path {
    val p = Path()
    if (poly.size < 4) return p
    p.moveTo(poly[0].toFloat(), poly[1].toFloat())
    var i = 2
    while (i + 1 < poly.size) { p.lineTo(poly[i].toFloat(), poly[i + 1].toFloat()); i += 2 }
    if (close) p.close()
    return p
}

private fun boundsCenter(poly: DoubleArray): Pair<Double, Double> {
    var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
    for (i in poly.indices step 2) { minX = min(minX, poly[i]); maxX = max(maxX, poly[i]); minY = min(minY, poly[i + 1]); maxY = max(maxY, poly[i + 1]) }
    return (minX + maxX) / 2 to (minY + maxY) / 2
}

/** gradient 模式：四色 ramp 每档向形状要的 tone 混 50%，沿 ramp 角度在形状包围盒里线性铺开。 */
private fun gradientShader(path: Path, g: TGradient, color: Int): Shader {
    val b = RectF()
    @Suppress("DEPRECATION")
    path.computeBounds(b, true)
    val dx = cos(g.angle) * .5
    val dy = sin(g.angle) * .5
    val colors = IntArray(g.colors.size) { tMixColor(g.colors[it], color, .5) }
    val pos = FloatArray(colors.size) { if (colors.size > 1) it.toFloat() / (colors.size - 1) else 0f }
    return LinearGradient(
        (b.left + (.5 - dx) * b.width()).toFloat(), (b.top + (.5 - dy) * b.height()).toFloat(),
        (b.left + (.5 + dx) * b.width()).toFloat(), (b.top + (.5 + dy) * b.height()).toFloat(),
        colors, pos, Shader.TileMode.CLAMP,
    )
}

private fun fillOp(path: Path, color: Int, alpha: Double, gradient: TGradient?) =
    if (gradient != null && gradient.colors.size > 1) TOp(path, false, color, alpha, shader = gradientShader(path, gradient, color))
    else TOp(path, false, color, alpha)

private fun nodeOf(op: TOp) = TNode().also { it.ops += op }

// ---------------------------------------------------------------------------------------------
// 图形工厂（与 temperaShapes.ts 同名，去掉 pixi 参数）

internal fun drawPolygonFill(poly: DoubleArray, color: Int, alpha: Double = 1.0, gradient: TGradient? = null): TNode =
    nodeOf(fillOp(polyPath(poly), color, alpha, gradient))

/** 挖洞的填充：洞是真透明的，露出底下的背景。 */
internal fun drawPolygonFillWithHoles(poly: DoubleArray, holes: List<DoubleArray>, color: Int, alpha: Double = 1.0, gradient: TGradient? = null): TNode {
    val path = polyPath(poly)
    for (h in holes) if (h.size >= 6) path.op(polyPath(h), Path.Op.DIFFERENCE)
    return nodeOf(fillOp(path, color, alpha, gradient))
}

internal fun drawPolygonOutline(poly: DoubleArray, color: Int, width: Double, alpha: Double = 1.0): TNode =
    nodeOf(TOp(polyPath(poly), true, color, alpha, width.toFloat()))

private fun segPath(lines: List<TSeg>): Path {
    val p = Path()
    for (l in lines) { p.moveTo(l.x1.toFloat(), l.y1.toFloat()); p.lineTo(l.x2.toFloat(), l.y2.toFloat()) }
    return p
}

internal fun drawHatchFill(poly: DoubleArray, spec: THatchSpec, color: Int, alpha: Double = 1.0): TNode {
    val lines = buildHatchLines(poly, spec)
    val node = TNode()
    if (lines.isNotEmpty()) node.ops += TOp(segPath(lines), true, color, alpha, spec.width.toFloat())
    val (cx, cy) = boundsCenter(poly)
    node.pivotX = cx; node.pivotY = cy; node.x = cx; node.y = cy
    return node
}

internal class TDisc(val x: Double, val y: Double, val radius: Double)

private fun discsCenter(discs: List<TDisc>): Pair<Double, Double> {
    if (discs.isEmpty()) return 0.0 to 0.0
    var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
    for (d in discs) { minX = min(minX, d.x - d.radius); maxX = max(maxX, d.x + d.radius); minY = min(minY, d.y - d.radius); maxY = max(maxY, d.y + d.radius) }
    return (minX + maxX) / 2 to (minY + maxY) / 2
}

private fun discPath(discs: List<TDisc>): Path {
    val p = Path()
    for (d in discs) p.addCircle(d.x.toFloat(), d.y.toFloat(), max(.5, d.radius).toFloat(), Path.Direction.CW)
    return p
}

private fun pivotOnSelf(node: TNode, c: Pair<Double, Double>): TNode { node.pivotX = c.first; node.pivotY = c.second; node.x = c.first; node.y = c.second; return node }

internal fun drawDiscs(discs: List<TDisc>, color: Int, alpha: Double = 1.0, gradient: TGradient? = null): TNode {
    val node = TNode()
    if (discs.isNotEmpty()) node.ops += fillOp(discPath(discs), color, alpha, gradient)
    return pivotOnSelf(node, discsCenter(discs))
}

internal fun drawRings(discs: List<TDisc>, color: Int, width: Double, alpha: Double = 1.0): TNode {
    val node = TNode()
    if (discs.isNotEmpty()) node.ops += TOp(discPath(discs), true, color, alpha, width.toFloat())
    return pivotOnSelf(node, discsCenter(discs))
}

internal fun drawLines(lines: List<TSeg>, color: Int, width: Double, alpha: Double = 1.0): TNode {
    val node = TNode()
    if (lines.isNotEmpty()) node.ops += TOp(segPath(lines), true, color, alpha, width.toFloat())
    return node
}

internal fun drawPolyline(points: DoubleArray, color: Int, width: Double, alpha: Double = 1.0): TNode {
    val node = TNode()
    if (points.size < 4) return node
    node.ops += TOp(polyPath(points, close = false), true, color, alpha, width.toFloat())
    return node
}

internal fun drawConcentricDiamonds(cx: Double, cy: Double, rx: Double, ry: Double, rings: Int, color: Int, alpha: Double = 1.0): TNode {
    val node = TNode()
    for (r in 0 until max(1, rings)) {
        val k = 1 - r * .22
        node.ops += TOp(polyPath(doubleArrayOf(cx, cy - ry * k, cx + rx * k, cy, cx, cy + ry * k, cx - rx * k, cy)), true, color, alpha, if (r % 2 == 0) 3.5f else 1.4f)
    }
    node.pivotX = cx; node.pivotY = cy; node.x = cx; node.y = cy
    return node
}

internal fun drawCrossMarks(marks: List<TMark>, color: Int, width: Double, alpha: Double = 1.0): TNode {
    val node = TNode()
    if (marks.isEmpty()) return node
    val p = Path()
    for (m in marks) {
        val c = cos(m.rotation + PI / 4) * m.size
        val s = sin(m.rotation + PI / 4) * m.size
        p.moveTo((m.x - c).toFloat(), (m.y - s).toFloat()); p.lineTo((m.x + c).toFloat(), (m.y + s).toFloat())
        p.moveTo((m.x - s).toFloat(), (m.y + c).toFloat()); p.lineTo((m.x + s).toFloat(), (m.y - c).toFloat())
    }
    node.ops += TOp(p, true, color, alpha, width.toFloat())
    return node
}

internal fun drawSquareMarks(marks: List<TMark>, color: Int, alpha: Double = 1.0): TNode {
    val node = TNode()
    if (marks.isEmpty()) return node
    val p = Path()
    for (m in marks) p.addRect((m.x - m.size / 2).toFloat(), (m.y - m.size / 2).toFloat(), (m.x + m.size / 2).toFloat(), (m.y + m.size / 2).toFloat(), Path.Direction.CW)
    node.ops += TOp(p, false, color, alpha)
    return node
}

// ---------------------------------------------------------------------------------------------
// 曲线几何（temperaCurves.ts）

private const val TAU = PI * 2

internal fun ellipsePolygon(cx: Double, cy: Double, rx: Double, ry: Double, segments: Int = 32): DoubleArray {
    val n = max(8, segments)
    return DoubleArray(n * 2) { k -> val a = (k / 2).toDouble() / n * TAU; if (k % 2 == 0) cx + cos(a) * rx else cy + sin(a) * ry }
}

internal fun roundedRectPolygon(x: Double, y: Double, w: Double, h: Double, radius: Double, cornerSegments: Int = 6): DoubleArray {
    val lim = max(0.0, min(radius, min(w, h) / 2))
    val steps = max(1, cornerSegments)
    val corners = arrayOf(
        doubleArrayOf(x + w - lim, y + lim, -PI / 2), doubleArrayOf(x + w - lim, y + h - lim, 0.0),
        doubleArrayOf(x + lim, y + h - lim, PI / 2), doubleArrayOf(x + lim, y + lim, PI),
    )
    val out = DoubleArray(4 * (steps + 1) * 2)
    var k = 0
    for (c in corners) for (s in 0..steps) {
        val a = c[2] + s.toDouble() / steps * (PI / 2)
        out[k++] = c[0] + cos(a) * lim; out[k++] = c[1] + sin(a) * lim
    }
    return out
}

internal fun rotatePolygon(poly: DoubleArray, cx: Double, cy: Double, angle: Double): DoubleArray {
    val c = cos(angle); val s = sin(angle)
    return DoubleArray(poly.size) { k ->
        val i = k - k % 2
        val dx = poly[i] - cx; val dy = poly[i + 1] - cy
        if (k % 2 == 0) cx + dx * c - dy * s else cy + dx * s + dy * c
    }
}

internal fun lobedPolygon(cx: Double, cy: Double, rx: Double, ry: Double, lobes: Int, amplitude: Double, segments: Int = 96): DoubleArray {
    val n = max(24, segments)
    val petals = max(1, lobes)
    val swell = max(0.0, amplitude)
    return DoubleArray(n * 2) { k ->
        val a = (k / 2).toDouble() / n * TAU
        val sc = (1 + cos(a * petals) * swell) / (1 + swell)
        if (k % 2 == 0) cx + cos(a) * rx * sc else cy + sin(a) * ry * sc
    }
}

internal fun scallopBandPolygon(x0: Double, x1: Double, flatY: Double, baseY: Double, bumps: Int, segmentsPerBump: Int = 10): DoubleArray {
    val count = max(1, bumps)
    val steps = max(3, segmentsPerBump)
    val span = (x1 - x0) / count
    val radius = abs(span) / 2
    val dir = if (baseY >= flatY) 1 else -1
    val out = ArrayList<Double>()
    out += listOf(x0, flatY, x1, flatY)
    for (b in count - 1 downTo 0) {
        val cx = x0 + span * (b + .5)
        for (s in 0..steps) {
            val a = s.toDouble() / steps * PI
            out += cx + cos(a) * (span / 2); out += baseY + dir * sin(a) * radius
        }
    }
    return out.toDoubleArray()
}

internal fun heartPolygon(cx: Double, cy: Double, rx: Double, ry: Double, segments: Int = 64): DoubleArray {
    val n = max(16, segments)
    val raw = DoubleArray(n * 2)
    var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
    for (i in 0 until n) {
        val t = i.toDouble() / n * TAU
        val x = sin(t).pow(3) * 16
        val y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t))
        raw[i * 2] = x; raw[i * 2 + 1] = y
        minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
    }
    val hw = max(1e-6, (maxX - minX) / 2); val hh = max(1e-6, (maxY - minY) / 2)
    val mx = (minX + maxX) / 2; val my = (minY + maxY) / 2
    return DoubleArray(n * 2) { k -> if (k % 2 == 0) cx + (raw[k] - mx) / hw * rx else cy + (raw[k] - my) / hh * ry }
}

internal fun annularSectorPolygon(cx: Double, cy: Double, inner: Double, outer: Double, start: Double, end: Double, segments: Int = 10): DoubleArray {
    val steps = max(2, segments)
    val out = ArrayList<Double>()
    for (s in 0..steps) { val a = start + (end - start) * s / steps; out += cx + cos(a) * outer; out += cy + sin(a) * outer }
    for (s in steps downTo 0) { val a = start + (end - start) * s / steps; out += cx + cos(a) * inner; out += cy + sin(a) * inner }
    return out.toDoubleArray()
}

internal fun starPolygon(cx: Double, cy: Double, outer: Double, inner: Double, points: Int, rotation: Double = 0.0): DoubleArray {
    val tips = max(3, points)
    return DoubleArray(tips * 4) { k ->
        val i = k / 2
        val r = if (i % 2 == 0) outer else inner
        val a = rotation - PI / 2 + i.toDouble() / (tips * 2) * TAU
        if (k % 2 == 0) cx + cos(a) * r else cy + sin(a) * r
    }
}

internal fun arcRibbonPolygon(x0: Double, x1: Double, y: Double, thickness: Double, sag: Double, steps: Int = 28): DoubleArray {
    val n = max(4, steps)
    val half = thickness / 2
    val top = ArrayList<Double>(); val bottom = ArrayList<Double>()
    for (i in 0..n) {
        val p = i.toDouble() / n
        val x = x0 + (x1 - x0) * p
        val c = y + sin(p * PI) * sag
        top += x; top += c - half; bottom += x; bottom += c + half
    }
    val out = ArrayList(top)
    var i = bottom.size - 2
    while (i >= 0) { out += bottom[i]; out += bottom[i + 1]; i -= 2 }
    return out.toDoubleArray()
}

internal fun buildDiscField(seed: Long, salt: Int, width: Double, height: Double, count: Int, radius: Double): List<TDisc> {
    val total = max(0, count)
    if (total == 0 || width <= 0 || height <= 0) return emptyList()
    val cols = max(1, sqrt(total * (width / height)).roundToInt())
    val rows = max(1, ceil(total.toDouble() / cols).toInt())
    val cw = width / cols; val ch = height / rows
    return List(total) { i ->
        val col = i % cols; val row = i / cols
        TDisc(
            cw * (col + .15 + tHash01(seed, i, salt) * .7), ch * (row + .15 + tHash01(seed, i, salt + 3) * .7),
            radius * (.55 + tHash01(seed, i, salt + 7) * .75),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// 构图上下文与色块运动

internal class TOpt(
    val alpha: Double = 1.0,
    val enterDX: Double = 0.0,
    val enterDY: Double = 0.0,
    /** 镜头时长的比例，运行时换成秒。 */
    val delay: Double = 0.0,
    val span: Double = .45,
    /** 落位后缓慢呼吸。 */
    val drift: Boolean = false,
    /** 从 pivot 横向展开（网点密度揭开）。 */
    val grow: Boolean = false,
)

private class TBlockItem(
    val node: TNode,
    val baseX: Double,
    val baseY: Double,
    val baseAlpha: Double,
    val enterDX: Double,
    val enterDY: Double,
    val delayFraction: Double,
    val spanFraction: Double,
    val drift: Boolean,
    val driftPhase: Double,
    val grow: Boolean,
)

internal class TCtx(
    val kind: String,
    val palette: TPalette,
    val decor: TDecor,
    val width: Double,
    val height: Double,
    val seed: Long,
    val showDecor: Boolean,
    /** 满出血形状要多伸出画面的量（整个镜头沿 flow 一直在走）。 */
    val bleed: Double,
    val flowAngle: Double,
    val gradient: TGradient?,
    private val blocks: TBlocks,
) {
    fun add(node: TNode, opt: TOpt = TOpt(), parent: TNode? = null) = blocks.addItem(node, opt, parent)
    fun createGroup(rotation: Double, x: Double, y: Double): TNode = blocks.createGroup(rotation, x, y)
}

/** 一个镜头的网点色块层：入场按歌词时长错峰，之后沿 flow 慢慢爬行。 */
internal class TBlocks(val seed: Long, flowAngle: Double, width: Double, height: Double) {
    val container = TNode()
    private val items = ArrayList<TBlockItem>()
    private val flowX = cos(flowAngle)
    private val flowY = sin(flowAngle)
    val carry = max(width, height) * .09
    private var schedulePace = Double.NaN
    private var delays = DoubleArray(0)
    private var spans = DoubleArray(0)

    fun addItem(node: TNode, opt: TOpt, parent: TNode?) {
        items += TBlockItem(
            node, node.x, node.y, opt.alpha, opt.enterDX, opt.enterDY, opt.delay, opt.span, opt.drift,
            tHash01(seed, items.size, 173) * PI * 2, opt.grow,
        )
        (parent ?: container).add(node)
    }

    fun createGroup(rotation: Double, x: Double, y: Double): TNode {
        val g = TNode()
        g.rotation = rotation; g.x = x; g.y = y
        container.add(g)
        return g
    }

    private fun resolveSchedule(pace: Double) {
        if (pace == schedulePace && delays.size == items.size) return
        schedulePace = pace
        delays = DoubleArray(items.size)
        spans = DoubleArray(items.size)
        val budget = max(.5, pace)
        items.forEachIndexed { i, it ->
            val d = pacedDuration(pace, it.delayFraction, 0.0, 1.4)
            val s = pacedDuration(pace, it.spanFraction, .7, 2.6)
            val k = min(1.0, budget / (d + s))
            delays[i] = d * k; spans[i] = s * k
        }
    }

    fun update(time: Double, shotStart: Double, shotEnd: Double, lyricEnd: Double) {
        val duration = max(shotEnd - shotStart, .2)
        val pace = max(lyricEnd - shotStart, .2)
        val progress = tc01((time - shotStart) / duration)
        val creep = easeTInOut(progress) * carry * .35
        resolveSchedule(pace)
        for (i in items.indices) {
            val it = items[i]
            val enter = easeTEnter((time - shotStart - delays[i]) / spans[i])
            it.node.alpha = it.baseAlpha * enter
            it.node.visible = enter > .001
            val behind = (1 - enter) * carry - creep
            it.node.x = it.baseX + it.enterDX * (1 - enter) - flowX * behind
            it.node.y = it.baseY + it.enterDY * (1 - enter) - flowY * behind
            if (it.drift || it.grow) {
                val f = if (it.drift) 1 + sin(time * .5 + it.driftPhase) * .02 else 1.0
                it.node.scaleX = if (it.grow) max(.0001, enter) * f else f
                it.node.scaleY = f
                if (it.drift) it.node.rotation = sin(time * .33 + it.driftPhase) * .012
            }
        }
    }
}

/** 构图族函数的签名。 */
internal typealias TDrawer = (TCtx) -> Unit

internal fun tFloor(v: Double) = floor(v).toInt()
