// Copyright 2026 NEORUAA. Apache-2.0. Adapted from Glasmio 0.1.8 by Olbyine.
package io.github.neoruaa.glasmio.glass

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** One immutable set of uniforms on one scope-owned builder. Never retain a RenderEffect. */
internal class MenuUniformBinding<T : Any> {
    private var shader: Any? = null
    private var revision = 0
    private var value: T? = null

    inline fun bind(builder: Any, generation: Int, next: T, upload: () -> Unit) {
        if (shader === builder && revision == generation && value == next) return
        // A failed or partial upload cannot satisfy a subsequent draw.
        shader = null
        upload()
        shader = builder
        revision = generation
        value = next
    }
}

/**
 * A private optical layer records exactly one draw of a live child RenderNode.
 * Only that command is reusable. The child and the parent's RenderEffect remain live.
 */
internal class MenuOpticalInput<T : Any> {
    private var child: T? = null
    private var childSize = IntSize.Zero
    private var backing = IntSize.Zero
    private var densityBits = 0
    private var fontScaleBits = 0
    private var direction = LayoutDirection.Ltr

    fun clear() { child = null }

    inline fun record(
        retain: Boolean,
        input: T,
        size: IntSize,
        targetSize: IntSize,
        density: Float,
        fontScale: Float,
        layoutDirection: LayoutDirection,
        draw: () -> Unit,
    ) {
        if (retain && child === input && childSize == size && backing == targetSize &&
            densityBits == density.toRawBits() && fontScaleBits == fontScale.toRawBits() &&
            direction == layoutDirection
        ) return
        clear()
        draw()
        if (retain) {
            child = input
            childSize = size
            backing = targetSize
            densityBits = density.toRawBits()
            fontScaleBits = fontScale.toRawBits()
            direction = layoutDirection
        }
    }
}

/** B's unit normal and spectral offsets travel at most two lens amounts.
 * Include the extra interpolation texel used by the original packing clip. */
internal fun menuOpticalOutput(base: IntSize, transition: NativeMenuTransitionRefraction?): Rect {
    if (transition == null) return Rect(0f, 0f, base.width.toFloat(), base.height.toFloat())
    val support = transition.drawingBounds.inflate(2f * abs(transition.amount) + 1f)
    return Rect(maxOf(0f, floor(support.left)), maxOf(0f, floor(support.top)),
        minOf(base.width.toFloat(), ceil(support.right)), minOf(base.height.toFloat(), ceil(support.bottom)))
}

/** Grow only the sides crossed by the animated support. Integer steps keep the
 * original subpixel alignment and avoid allocating a new mip pyramid for every
 * fractional overshoot. A zero step retains the general two-lobe behaviour. */
internal fun growMenuCapture(previous: Rect, required: Rect, step: Float): Rect {
    if (required.left >= previous.left && required.top >= previous.top &&
        required.right <= previous.right && required.bottom <= previous.bottom
    ) return previous
    fun expand(edge: Float, need: Float): Float {
        if (need <= edge) return edge
        return if (step > 0f) maxOf(need, edge + ceil((need - edge) / step) * step) else need
    }
    return Rect(-expand(-previous.left, -required.left), -expand(-previous.top, -required.top),
        expand(previous.right, required.right), expand(previous.bottom, required.bottom))
}
