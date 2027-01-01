package io.github.neoruaa.glasmio.glass

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Wait for a tap or horizontal drag from an unconsumed [down] on the Main pass. Vertical intent
 * yields the entire gesture to the parent. Once dragging, consume vertical drift as well.
 * The drag position stays continuous when another finger takes over at a different location.
 * Returning without invoking [onTap] or [onDragEnd] means the gesture was cancelled.
 */
suspend fun AwaitPointerEventScope.awaitHorizontalControlGesture(
    down: PointerInputChange,
    allowPointerHandoff: Boolean = true,
    startOnHorizontalMovement: Boolean = false,
    retainDragOnConsumedMove: Boolean = false,
    onTap: ((up: PointerInputChange) -> Unit)? = null,
    onDrag: ((change: PointerInputChange, position: Offset, delta: Offset) -> Unit)? = null,
    onDragEnd: (up: PointerInputChange, position: Offset) -> Unit = { _, _ -> },
) {
    if (down.isConsumed) return
    // Compose Foundation uses 0.125 dp / 18 dp of the configured touch slop for a mouse.
    val slop = if (down.type == PointerType.Mouse) viewConfiguration.touchSlop / 144f else viewConfiguration.touchSlop
    val horizontalSlop = if (startOnHorizontalMovement) minOf(slop, 1.dp.toPx()) else slop
    var pointerId = down.id
    var tapCandidate = true
    var dragging = false
    var travel = Offset.Zero
    // Before a handoff, use real local positions, including transforms of a moving control.
    var handoffOffset = Offset.Zero
    while (true) {
        val pass = if (dragging) PointerEventPass.Initial else PointerEventPass.Main
        val event = awaitPointerEvent(pass)
        val pointer = event.changes.firstOrNull { it.id == pointerId } ?: return
        // A claimed slider drag survives a consumed move, but never a consumed up/cancel.
        if (pointer.isConsumed && !(retainDragOnConsumedMove && dragging && pointer.pressed)) return
        if (event.changes.size > 1) tapCandidate = false
        val position = pointer.position + handoffOffset
        val delta = pointer.position - pointer.previousPosition
        travel += delta
        val horizontalIntent = abs(travel.x) > abs(travel.y)
        val horizontalReady = if (startOnHorizontalMovement) abs(travel.x) >= horizontalSlop
            else travel.getDistance() >= slop
        if (!dragging && horizontalIntent && horizontalReady) {
            if (onDrag == null) return
            dragging = true
            pointer.consume()
            onDrag(pointer, position, Offset(travel.x, 0f))
        } else if (!dragging && !horizontalIntent && travel.getDistance() >= slop) {
            return
        } else if (dragging) {
            pointer.consume()
            if (delta.x != 0f) onDrag?.invoke(pointer, position, Offset(delta.x, 0f))
        }
        val next = if (!pointer.pressed && allowPointerHandoff) {
            event.changes.firstOrNull { it.pressed && !it.isConsumed }
        } else null
        if (!pointer.pressed && next == null) {
            if (dragging) onDragEnd(pointer, position)
            else if (tapCandidate && onTap != null) {
                pointer.consume()
                onTap(pointer)
            }
            return
        }
        if (!dragging || next != null) {
            // An ancestor can claim a move later in Main, before we see the next event.
            val final = awaitPointerEvent(PointerEventPass.Final)
            val claimed = final.changes.any {
                it.isConsumed && (it.id == next?.id || (!dragging && it.id == pointerId))
            }
            if (claimed) {
                // A claimed replacement leaves the completed drag with its original finger.
                if (dragging) onDragEnd(pointer, position)
                return
            }
        }
        if (next != null) {
            pointerId = next.id
            handoffOffset = position - next.position
        }
    }
}
