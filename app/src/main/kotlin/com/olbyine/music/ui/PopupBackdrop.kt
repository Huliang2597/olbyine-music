package com.olbyine.music.ui

import android.os.Build
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 保持宿主布局稳定。只有背景被请求虚化时才对下方页面设置效果，弹出的窗口始终独立绘制。 */
@Composable
internal fun Modifier.popupHostBackdrop(root: GlasmioRoot): Modifier {
    if (Build.VERSION.SDK_INT < 31) return this
    // 菜单或虚化期间页面先整张画好。它自己没变时不用重画，弹窗的每一帧只剩弹窗自己的活
    val page = if (LocalGlasmio.current || root.readers > 0) {
        backdropSource(root.source).sharedRaster(root.source) { root.menuShown || root.source.readerCount > 0 || root.blurRequests.isNotEmpty() }
    } else this
    // 图层一直在，打开弹窗时只改它的参数，不用换修饰符、重新组合整个界面
    return page.graphicsLayer {
        val radius = root.blurRequests.values.maxOfOrNull { it() } ?: 0f
        renderEffect = if (radius >= 1f) BlurEffect(radius, radius, TileMode.Clamp) else null
    }
}

/** 单独成一个函数：弹窗开关只让这一层重新组合，不牵动里面的页面 */
@Composable
internal fun PopupHost(root: GlasmioRoot, extra: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().popupHostBackdrop(root).then(extra)) { content() }
}

@Composable
internal fun RetainPopupSource(root: GlasmioRoot?) {
    if (root == null) return
    DisposableEffect(root) {
        val windows = generateSequence(root) { it.parent }.toList()
        windows.forEach { it.readers++ }
        onDispose { windows.forEach { it.readers-- } }
    }
}

/** 取当前窗口以下的画面，永远不允许弹窗读到它自己的录制层。 */
@Composable
private fun presentingWindow(): GlasmioRoot? {
    val current = LocalView.current.rootView
    var below = LocalGlasmioRoot.current
    while (below != null && below.view.rootView === current) below = below.parent
    return below
}

/** 小菜单只模糊面板覆盖的部分。子窗口重放画面时保留实际屏幕坐标和窗口缩放。 */
@Composable
internal fun Modifier.popupWindowGlass(
    corner: Dp,
    color: Color,
    shape: Shape = RoundedCornerShape(corner),
): Modifier {
    KeepWindowSmooth()
    val below = presentingWindow()
    if (below == null || !popupBlurAvailable()) return clip(shape).background(color)
    RetainPopupSource(below)
    val layers = remember(below) { generateSequence(below) { it.parent }.map { it.source }.toList().asReversed() }
    val view = LocalView.current
    DisposableEffect(below, view) {
        // RenderNode 的子层可能单独变化。跨窗口只通知重新提交绘制，不重新组合菜单内容。
        val listeners = generateSequence(below) { it.parent }.map { it.view.viewTreeObserver }
            .filter { it.isAlive && it !== view.viewTreeObserver }.distinct().toList()
        val listener = ViewTreeObserver.OnDrawListener { view.postInvalidateOnAnimation() }
        listeners.forEach { it.addOnDrawListener(listener) }
        onDispose { listeners.filter { it.isAlive }.forEach { it.removeOnDrawListener(listener) } }
    }
    val style = remember(color) {
        GlassStyle(
            cornerRadius = 0.dp, blur = 30.dp, saturation = 1.7f,
            tint = color.copy(alpha = if (color.luminance() < .5f) .58f else .52f),
            fallback = color.copy(alpha = 1f),
        )
    }
    return clip(shape).glass(null, style, extraSources = layers)
}

@Composable
internal fun popupBlurAvailable(): Boolean =
    LocalPopupBlur.current && Build.VERSION.SDK_INT >= 31 && LocalGlassTuning.current.blur > 0f

/**
 * 只在下层宿主添加 GPU 模糊。弹出窗口照常创建、显示、响应触摸。
 * 进度在绘制层读取，避免改变窗口参数引起重新布局，弹窗退出时只撤销自己的请求。
 */
@Composable
internal fun WindowBlurBehind(radius: Dp, progress: (() -> Float)? = null) {
    if (!popupBlurAvailable()) return
    val below = presentingWindow() ?: return
    val radiusPx = with(LocalDensity.current) { (radius * LocalGlassTuning.current.blur).toPx() }
    val latest = rememberUpdatedState(progress)
    DisposableEffect(below, radiusPx) {
        val token = Any()
        below.blurRequests[token] = {
            radiusPx * (latest.value?.invoke()?.coerceIn(0f, 1f) ?: 1f)
        }
        onDispose { below.blurRequests.remove(token) }
    }
}
