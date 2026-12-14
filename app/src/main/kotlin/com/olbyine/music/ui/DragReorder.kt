package com.olbyine.music.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * 列表拖动排序：按住行尾的三条杠（长按）后上下拖动，松手保存。
 * 拖动中用 [order] 临时排列，保存后等数据刷新回来再清掉，避免松手瞬间跳回旧顺序。
 */
@Stable
internal class DragReorderState(val listState: LazyListState) {
    var order by mutableStateOf<List<String>?>(null)
    var draggingKey by mutableStateOf<String?>(null)
        private set
    var dragTop by mutableFloatStateOf(0f)
        private set
    private var startOrder: List<String>? = null
    /** 手指按在三条杠上时为 true，整行长按菜单据此让路。 */
    val guard = HandleGuard()

    fun <T> arrange(items: List<T>, key: (T) -> String): List<T> {
        val o = order ?: return items
        if (o.size != items.size) return items
        val byKey = items.associateBy(key)
        if (o.any { it !in byKey }) return items
        return o.map { byKey.getValue(it) }
    }

    fun start(key: String, keys: List<String>): Boolean {
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        order = keys
        startOrder = keys
        draggingKey = key
        dragTop = info.offset.toFloat()
        return true
    }

    fun drag(dy: Float, edgePx: Float) {
        val key = draggingKey ?: return
        dragTop += dy
        val layout = listState.layoutInfo
        val me = layout.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        if (dragTop < layout.viewportStartOffset + edgePx) listState.dispatchRawDelta(-14f)
        else if (dragTop + me.size > layout.viewportEndOffset - edgePx) listState.dispatchRawDelta(14f)
        val current = order ?: return
        val center = dragTop + me.size / 2f
        val target = layout.visibleItemsInfo.firstOrNull { info ->
            val k = info.key as? String
            k != null && k != key && k in current && center > info.offset && center < info.offset + info.size
        } ?: return
        val from = current.indexOf(key)
        val to = current.indexOf(target.key as String)
        if (from < 0 || to < 0) return
        val mid = target.offset + target.size / 2f
        if ((to > from && center < mid) || (to < from && center > mid)) return
        order = current.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** 结束拖动；顺序有变化时返回新顺序。 */
    fun end(): List<String>? {
        val result = order
        val changed = result != null && result != startOrder
        draggingKey = null
        startOrder = null
        if (!changed) order = null
        return if (changed) result else null
    }

    /** 数据源刷新后（保存完成）丢掉临时顺序。 */
    fun settle() {
        if (draggingKey == null) order = null
    }
}

@Composable
internal fun rememberDragReorder(listState: LazyListState): DragReorderState = remember(listState) { DragReorderState(listState) }

/** 拖动中的那一行：浮起、跟手。 */
internal fun Modifier.dragReorderItem(state: DragReorderState, key: String, idle: Modifier): Modifier =
    if (state.draggingKey == key) {
        this.zIndex(1f).graphicsLayer {
            val laidOut = state.listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset
            translationY = if (laidOut != null) state.dragTop - laidOut else 0f
            scaleX = 1.02f
            scaleY = 1.02f
            shadowElevation = 18f
        }
    } else this.then(idle)

/**
 * 记录手指是不是按在三条杠上：按住把手时整行的长按菜单不弹出。
 * 在 Initial 阶段只观察、不消费事件，不影响把手自己的拖动手势。
 */
internal class HandleGuard {
    var held = false
}

internal fun Modifier.guardHandle(guard: HandleGuard): Modifier = pointerInput(guard) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        guard.held = true
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
        } finally {
            guard.held = false
        }
    }
}

/** 三条杠把手：长按后拖动排序。 */
internal fun Modifier.dragReorderHandle(state: DragReorderState, key: String, keys: () -> List<String>, onMoved: (List<String>) -> Unit): Modifier = composed {
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val currentKeys by rememberUpdatedState(keys)
    val currentMoved by rememberUpdatedState(onMoved)
    guardHandle(state.guard).pointerInput(key) {
        detectDragGesturesAfterLongPress(
            onDragStart = {
                state.start(key, currentKeys())
            },
            onDrag = { change, amount ->
                if (state.draggingKey == key) {
                    change.consume()
                    state.drag(amount.y, edge)
                }
            },
            onDragEnd = { state.end()?.let { currentMoved(it) } },
            onDragCancel = { state.end()?.let { currentMoved(it) } },
        )
    }
}
