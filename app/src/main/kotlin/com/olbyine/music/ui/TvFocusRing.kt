package com.olbyine.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 当前是不是在电视上运行；在整个界面最外层提供。 */
internal val LocalIsTv = staticCompositionLocalOf { false }

@Composable
internal fun rememberIsTv(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) { com.olbyine.music.TvActivity.isTelevision(context) }
}

/**
 * 遥控器的焦点高亮，做法参考 NewPipe 的 FocusOverlayView：
 * 在窗口最上层画一个框，框住当前获得焦点的控件；只在用遥控器（非触摸模式）时显示，
 * 按键后的一小段时间逐帧跟随（焦点移动会带动列表滚动），其余时间低频刷新。
 *
 * 界面里大多数按钮为了自定义按压效果关掉了系统的焦点反馈（indication = null），
 * 在手机上没问题，到了电视上就看不出焦点停在哪里，这一层把它统一补上。
 * Compose 里的焦点不对应 View 焦点，所以从语义树里找带「已聚焦」标记的节点。
 */
@Composable
internal fun TvFocusHost(enabled: Boolean, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val view = LocalView.current
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var tick by remember { mutableIntStateOf(0) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var ring by remember { mutableStateOf<Rect?>(null) }
    Box(
        Modifier
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) tick++
                false
            }
            .onGloballyPositioned { origin = it.positionInWindow(); size = it.size },
    ) {
        content()
        LaunchedEffect(keyboard) {
            var seen = -1
            var followUntil = 0L
            while (keyboard) {
                val now = System.currentTimeMillis()
                if (tick != seen) {
                    seen = tick
                    followUntil = now + 900L
                }
                ring = focusedBounds(view, size)
                if (now < followUntil) withFrameMillis { } else delay(200)
            }
            ring = null
        }
        val rect = ring
        if (keyboard && rect != null) {
            Canvas(Modifier.fillMaxSize()) {
                val pad = 4.dp.toPx()
                val box = Rect(rect.left - origin.x - pad, rect.top - origin.y - pad, rect.right - origin.x + pad, rect.bottom - origin.y + pad)
                val corner = CornerRadius(minOf(14.dp.toPx(), box.height / 2f))
                drawRoundRect(Color.White.copy(alpha = .14f), box.topLeft, box.size, corner)
                drawRoundRect(Color.White.copy(alpha = .85f), box.topLeft, box.size, corner, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

/** 语义树里第一个「已聚焦」的节点在窗口里的范围；焦点落在整个窗口上（没有具体控件）时不画。 */
private fun focusedBounds(view: android.view.View, host: IntSize): Rect? {
    val root = (view as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode ?: return null
    val found = findFocused(root) ?: return null
    if (found.width < 1f || found.height < 1f) return null
    if (host.width > 0 && found.width >= host.width * .95f && found.height >= host.height * .9f) return null
    return found
}

private fun findFocused(node: SemanticsNode): Rect? {
    if (node.config.getOrNull(SemanticsProperties.Focused) == true) return node.boundsInWindow
    for (child in node.children) findFocused(child)?.let { return it }
    return null
}

/**
 * 让进度条、滑杆这类只能拖动的控件也能被遥控器选中，左右键调节。
 * 选中后左右键归它用，按上下键离开。
 */
internal fun Modifier.dpadAdjust(enabled: Boolean, onStep: (Int) -> Unit): Modifier =
    if (!enabled) this else this
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> { onStep(-1); true }
                Key.DirectionRight -> { onStep(1); true }
                else -> false
            }
        }
        .focusable()
