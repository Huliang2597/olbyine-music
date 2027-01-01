package com.olbyine.music.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay

/** 正在试画，里面的列表不接滑动 */
internal val LocalRehearsing = staticCompositionLocalOf { false }

private val rehearsed = HashSet<String>()

/** 每种样式一次运行只试画一遍，返回 false 表示已经画过 */
internal fun claimRehearsal(kind: String): Boolean = rehearsed.add(kind)

/** 等界面稳定下来、手也离开屏幕一会儿再动手 */
internal suspend fun awaitQuietScreen(busy: () -> Boolean) {
    delay(1_500)
    while (busy() || android.os.SystemClock.uptimeMillis() - AppTouchOrigin.touchedAt < 1_000L) delay(250)
}

/** 试画的那一层：肉眼看不见，读屏读不到，点上去也照样点到下面的页面 */
internal fun Modifier.rehearsal(): Modifier =
    graphicsLayer { alpha = 1f / 255f }.clearAndSetSemantics { }.then(PassTouchesElement)

private object PassTouchesElement : ModifierNodeElement<PassTouchesNode>() {
    override fun create() = PassTouchesNode()
    override fun update(node: PassTouchesNode) = Unit
    override fun hashCode() = 1
    override fun equals(other: Any?) = other === this
    override fun InspectorInfo.inspectableProperties() {
        name = "passTouches"
    }
}

private class PassTouchesNode : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = Unit
    override fun onCancelPointerInput() = Unit
    override fun sharePointerInputWithSiblings() = true
}
