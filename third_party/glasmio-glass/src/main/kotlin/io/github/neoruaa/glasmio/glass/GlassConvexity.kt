package io.github.neoruaa.glasmio.glass

import androidx.annotation.RestrictTo
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathSegment
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangularShape
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Skia classifies convexity from Float32 control points with an exact cross-product sign. G2 corner
 * junctions are tangent-collinear, and rounding lands some at ~1e-4 on the concave side, so whole
 * continuous outlines lose every convex fast path: each draw inside such a clip gets its own CPU
 * mask, and fills fall back to stencil rendering. Push those near-collinear points outward by
 * [ConvexityNudge] px; the curve moves by at most that much. Returns the receiver unless the result
 * is verified convex.
 */
internal fun Path.withSkiaConvexity(): Path {
    if (isConvex || isEmpty) return this
    val verbs = ArrayList<PathSegment.Type>()
    val coords = ArrayList<Float>()
    var moves = 0
    for (segment in this) {
        val p = segment.points
        when (segment.type) {
            PathSegment.Type.Move -> {
                moves++
                coords += p[0]
                coords += p[1]
            }
            PathSegment.Type.Line -> {
                coords += p[2]
                coords += p[3]
            }
            PathSegment.Type.Quadratic -> for (i in 2 until 6) coords += p[i]
            PathSegment.Type.Cubic -> for (i in 2 until 8) coords += p[i]
            PathSegment.Type.Close -> Unit
            PathSegment.Type.Done -> break
            else -> return this
        }
        verbs += segment.type
    }
    if (moves != 1) return this
    // Polygon of distinct consecutive points, each remembering every coordinate slot it occupies.
    val polygon = ArrayList<MutableList<Int>>()
    fun same(a: Int, b: Int) = coords[a * 2] == coords[b * 2] && coords[a * 2 + 1] == coords[b * 2 + 1]
    for (slot in 0 until coords.size / 2) {
        val last = polygon.lastOrNull()
        if (last != null && same(last.first(), slot)) {
            last += slot
        } else {
            polygon += mutableListOf(slot)
        }
    }
    if (polygon.size > 1 && same(polygon.first().first(), polygon.last().first())) {
        polygon.first() += polygon.removeAt(polygon.lastIndex)
    }
    val n = polygon.size
    if (n < 4) return this
    fun x(i: Int) = coords[polygon[(i + n) % n].first() * 2]
    fun y(i: Int) = coords[polygon[(i + n) % n].first() * 2 + 1]
    val cross = FloatArray(n) { i ->
        (x(i) - x(i - 1)) * (y(i + 1) - y(i)) - (y(i) - y(i - 1)) * (x(i + 1) - x(i))
    }
    val orientation = if (cross.count { it > 0f } >= cross.count { it < 0f }) 1f else -1f
    val moved = coords.toFloatArray()
    var changed = false
    for (i in 0 until n) {
        if (cross[i] * orientation >= 0f) continue
        val incomingLength = hypot(x(i) - x(i - 1), y(i) - y(i - 1))
        val outgoingLength = hypot(x(i + 1) - x(i), y(i + 1) - y(i))
        if (abs(cross[i]) > 1e-4f * incomingLength * outgoingLength) return this // a real concavity
        val dx = x(i + 1) - x(i - 1)
        val dy = y(i + 1) - y(i - 1)
        val length = hypot(dx, dy).takeIf { it > 0f } ?: return this
        val nx = orientation * dy / length * ConvexityNudge
        val ny = -orientation * dx / length * ConvexityNudge
        for (slot in polygon[i]) {
            moved[slot * 2] += nx
            moved[slot * 2 + 1] += ny
        }
        changed = true
    }
    if (!changed) return this
    val result = Path().apply { fillType = this@withSkiaConvexity.fillType }
    var index = 0
    for (verb in verbs) {
        when (verb) {
            PathSegment.Type.Move -> {
                result.moveTo(moved[index], moved[index + 1])
                index += 2
            }
            PathSegment.Type.Line -> {
                result.lineTo(moved[index], moved[index + 1])
                index += 2
            }
            PathSegment.Type.Quadratic -> {
                result.quadraticTo(moved[index], moved[index + 1], moved[index + 2], moved[index + 3])
                index += 4
            }
            PathSegment.Type.Cubic -> {
                result.cubicTo(
                    moved[index], moved[index + 1],
                    moved[index + 2], moved[index + 3],
                    moved[index + 4], moved[index + 5],
                )
                index += 6
            }
            PathSegment.Type.Close -> result.close()
            else -> Unit
        }
    }
    return if (result.isConvex) result else this
}

/**
 * [Shape.createOutline] with [withSkiaConvexity] applied to the kyant rounded-rectangle families only.
 * Compose's own rounded shapes return [Outline.Rounded]. Other generic outlines, including the
 * toolbar and contact unions (which extend CornerBasedShape), are usually truly concave and change
 * on every frame of their animations, so walking them would only cost main-thread time.
 */
internal fun Shape.createSkiaConvexOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
    val outline = createOutline(size, layoutDirection, density)
    if (outline !is Outline.Generic || (this !is Capsule && this !is RoundedRectangularShape)) return outline
    val path = outline.path.withSkiaConvexity()
    return if (path === outline.path) outline else Outline.Generic(path)
}

/**
 * [base] with outlines Skia accepts as convex, so fills avoid stencil paths and clips can skip
 * masks for contained draws. Use it where a shape is drawn, not where callers type-check it.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
data class SkiaConvexShape(val base: Shape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        base.createSkiaConvexOutline(size, layoutDirection, density)
}

private const val ConvexityNudge = 1e-3f
