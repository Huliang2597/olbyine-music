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
import kotlinx.coroutines.launch

/**
 * 列表拖动排序：按住行尾的三条杠（长按）后上下拖动，松手保存。
 * 拖动中用 [order] 临时排列，保存后等数据刷新回来再清掉，避免松手瞬间跳回旧顺序。
 */
@Stable
internal class DragReorderState(val listState: LazyListState, private val scope: kotlinx.coroutines.CoroutineScope? = null) {
    var order by mutableStateOf<List<String>?>(null)
    var draggingKey by mutableStateOf<String?>(null)
        private set
    var dragTop by mutableFloatStateOf(0f)
        private set
    /** 松手后正从手指位置滑回自己那一行的项 */
    var settlingKey by mutableStateOf<String?>(null)
        private set
    private var settleOffset by mutableFloatStateOf(0f)

    /** 相对当前行位置的纵向位移：拖动中跟手，松手后滑回 0 */
    fun translation(key: String): Float {
        if (draggingKey == key) {
            val laidOut = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset ?: return 0f
            return dragTop - laidOut
        }
        return if (settlingKey == key) settleOffset else 0f
    }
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

    private var endedAt = 0L

    /** 刚结束（或正在）拖动时吞掉随后到来的点击：把手是菜单按钮时，长按松手不该弹出菜单。 */
    fun swallowClick(): Boolean = draggingKey != null || android.os.SystemClock.uptimeMillis() - endedAt < 400

    /** 结束拖动；顺序有变化时返回新顺序。 */
    fun end(): List<String>? {
        endedAt = android.os.SystemClock.uptimeMillis()
        val key = draggingKey
        val from = key?.let(::translation) ?: 0f
        val result = order
        val changed = result != null && result != startOrder
        draggingKey = null
        if (key != null && scope != null) {
            settlingKey = key
            settleOffset = from
            scope.launch {
                androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.spring(dampingRatio = .82f, stiffness = 420f)) { value, _ ->
                    if (settlingKey == key) settleOffset = from * (1f - value)
                }
                if (settlingKey == key) settlingKey = null
            }
        }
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
internal fun rememberDragReorder(listState: LazyListState): DragReorderState {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return remember(listState) { DragReorderState(listState, scope) }
}

/** 拖动中的那一行：长按后弹簧式微微放大抬起、跟手；松手滑回原位再落下。不加阴影。 */
internal fun Modifier.dragReorderItem(state: DragReorderState, key: String, idle: Modifier): Modifier = composed {
    val held = state.draggingKey == key
    val floating = held || state.settlingKey == key
    val lift by androidx.compose.animation.core.animateFloatAsState(
        if (held) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = .78f, stiffness = if (held) 520f else 380f),
        label = "row-lift",
    )
    this.then(if (floating) Modifier else idle)
        .zIndex(if (floating || lift > .01f) 1f else 0f)
        .graphicsLayer {
            translationY = state.translation(key)
            val scale = 1f + .03f * lift
            scaleX = scale
            scaleY = scale
        }
}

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

/**
 * 网格拖动排序（专辑自定义顺序）：长按卡片抬起，二维跟手，压到哪一格就让到哪一格；
 * 松手后卡片从手指位置弹回格子并落下。拖到上下边缘时自动滚动。
 */
@Stable
internal class GridDragReorderState(
    val gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    var order by mutableStateOf<List<String>?>(null)
    var draggingKey by mutableStateOf<String?>(null)
        private set
    /** 松手后正在弹回格子的那张卡片 */
    var settlingKey by mutableStateOf<String?>(null)
        private set
    var settleOffset by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
        private set
    /** 被拖卡片左上角在视口里的位置（和 layoutInfo 的 offset 同一坐标系） */
    private var dragPos by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    private var startOrder: List<String>? = null
    /** 为 false 时只跟手不换位（非自定义排序下拖进分组） */
    private var reorderEnabled = true
    /** 悬停在网格外的目标上时暂停换位和自动滚动 */
    var paused = false

    /** 被拖卡片左上角在视口里的位置 */
    val dragPosition: androidx.compose.ui.geometry.Offset get() = dragPos

    fun <T> arrange(items: List<T>, key: (T) -> String): List<T> {
        val o = order ?: return items
        if (o.size != items.size) return items
        val byKey = items.associateBy(key)
        if (o.any { it !in byKey }) return items
        return o.map { byKey.getValue(it) }
    }

    private fun laidOut(key: String) = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** 拖动中的卡片相对它当前格子的位移 */
    fun translation(key: String): androidx.compose.ui.geometry.Offset {
        if (draggingKey == key) {
            val slot = laidOut(key)?.offset ?: return androidx.compose.ui.geometry.Offset.Zero
            return androidx.compose.ui.geometry.Offset(dragPos.x - slot.x, dragPos.y - slot.y)
        }
        return if (settlingKey == key) settleOffset else androidx.compose.ui.geometry.Offset.Zero
    }

    fun start(key: String, keys: List<String>, reorder: Boolean = true): Boolean {
        val info = laidOut(key) ?: return false
        reorderEnabled = reorder
        paused = false
        order = keys
        startOrder = keys
        settlingKey = null
        draggingKey = key
        dragPos = androidx.compose.ui.geometry.Offset(info.offset.x.toFloat(), info.offset.y.toFloat())
        return true
    }

    fun drag(delta: androidx.compose.ui.geometry.Offset) {
        if (draggingKey == null) return
        dragPos += delta
        retarget()
    }

    /** 每帧调用：卡片贴近上下边缘时滚动网格 */
    fun autoScroll(edgePx: Float, stepPx: Float) {
        val key = draggingKey ?: return
        if (paused) return
        val layout = gridState.layoutInfo
        val me = laidOut(key) ?: return
        val bottomEdge = layout.viewportEndOffset - layout.afterContentPadding - edgePx
        val step = when {
            dragPos.y < edgePx -> -stepPx
            dragPos.y + me.size.height > bottomEdge -> stepPx
            else -> 0f
        }
        if (step != 0f && gridState.dispatchRawDelta(step) != 0f) retarget()
    }

    private fun retarget() {
        val key = draggingKey ?: return
        if (!reorderEnabled || paused) return
        val current = order ?: return
        val me = laidOut(key) ?: return
        val cx = dragPos.x + me.size.width / 2f
        val cy = dragPos.y + me.size.height / 2f
        val target = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            val k = info.key as? String
            k != null && k != key && k in current &&
                cx >= info.offset.x && cx < info.offset.x + info.size.width &&
                cy >= info.offset.y && cy < info.offset.y + info.size.height
        } ?: return
        val from = current.indexOf(key)
        val to = current.indexOf(target.key as String)
        if (from < 0 || to < 0) return
        // 懒加载网格会跟着「第一个可见项」的 key 保持滚动位置，挪动它时网格会被带着跑，这里钉回原处
        val first = gridState.firstVisibleItemIndex
        val firstOffset = gridState.firstVisibleItemScrollOffset
        order = current.toMutableList().apply { add(to, removeAt(from)) }
        if (from == first || to == first) scope.launch { gridState.scrollToItem(first, firstOffset) }
    }

    /** 结束拖动：卡片弹回格子；顺序有变化时返回新顺序。 */
    fun end(): List<String>? {
        val key = draggingKey ?: return null
        val from = translation(key)
        val result = order
        val changed = result != null && result != startOrder
        draggingKey = null
        startOrder = null
        if (!changed) order = null
        settlingKey = key
        settleOffset = from
        scope.launch {
            androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.spring(dampingRatio = .82f, stiffness = 420f)) { value, _ ->
                if (settlingKey == key) settleOffset = from * (1f - value)
            }
            if (settlingKey == key) settlingKey = null
        }
        return if (changed) result else null
    }

    fun settle() {
        if (draggingKey == null) order = null
    }

    /** 卡片被丢进别处（比如分组）：不弹回、不改顺序，直接结束 */
    fun abandon() {
        draggingKey = null
        startOrder = null
        order = null
        settlingKey = null
        paused = false
    }
}

@Composable
internal fun rememberGridDragReorder(gridState: androidx.compose.foundation.lazy.grid.LazyGridState): GridDragReorderState {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return remember(gridState) { GridDragReorderState(gridState, scope) }
}
