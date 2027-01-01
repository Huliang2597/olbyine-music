package com.olbyine.music.ui

import android.os.Build
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.effect.CouiShadowDefaults
import com.itos.coui.effect.CouiShadowOutline
import com.itos.coui.effect.CouiShadowRenderer
import com.itos.coui.effect.SpotlightPreset
import com.itos.coui.effect.rememberCouiSpotlight
import com.itos.coui.menu.CouiMenuDefaults
import com.itos.coui.menu.CouiMenuOpenOpacitySpring
import com.itos.coui.menu.CouiMenuOpenScaleSpring
import com.itos.coui.motion.CouiTouchMotion
import com.itos.coui.motion.couiTouchMotion
import com.itos.coui.motion.rememberCouiTouchMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 到达平衡点时速度也要足够低，避免弹簧经过终点时被截断。末帧精确归位。 */
private class MenuChannel {
    var value by mutableFloatStateOf(0f)
        private set

    suspend fun moveTo(end: Float, spec: SpringSpec<Float>) {
        if (value == end) return
        AnimationState(initialValue = value).animateTo(end, spec) {
            this@MenuChannel.value = value
            if (abs(value - end) < .0001f && abs(velocity) < .001f) cancelAnimation()
        }
        value = end
    }
}

// 同窗菜单不改变长按手势的接收窗口，放置、变换和玻璃取景分别处理。
private class MenuMotion {
    var origin by mutableStateOf<Offset?>(null)
    val travel = MenuChannel()
    val scale = MenuChannel()
    val opacity = MenuChannel()

    suspend fun move(open: Boolean, reduce: Boolean) {
        if (open) snapshotFlow { origin }.first { it != null }
        val end = if (open) 1f else 0f
        coroutineScope {
            if (!reduce) launch {
                travel.moveTo(end, spring(
                    dampingRatio = if (open) .87f else 1f,
                    stiffness = if (open) 469.4f else 584f,
                    visibilityThreshold = .0001f,
                ))
            }
            if (!reduce) launch {
                scale.moveTo(end, if (open) CouiMenuOpenScaleSpring else spring(
                    stiffness = 895f, visibilityThreshold = .0001f,
                ))
            }
            launch {
                opacity.moveTo(end, if (open) CouiMenuOpenOpacitySpring else spring(
                    stiffness = 746f, visibilityThreshold = .0001f,
                ))
            }
        }
    }

    fun transform(touch: CouiTouchMotion, reduce: Boolean): MenuTransform {
        if (reduce) return MenuTransform(1f, 1f, Offset.Zero)
        val from = origin ?: Offset.Zero
        val p = travel.value
        val s = scale.value.coerceAtLeast(.001f)
        // 斜向弹出时沿轻微下弯的轨迹接近中心，纵向或横向对齐时无额外侧移。
        val length = from.getDistance().coerceAtLeast(1f)
        val diagonal = minOf(abs(from.x), abs(from.y)) / maxOf(1f, abs(from.x), abs(from.y))
        val arc = 97.5f * ((length - 30f) / 370f).coerceIn(0f, 1f) * diagonal
        val normal = Offset(if (from.x < 0f) from.y else -from.y, abs(from.x)) / length
        val offset = from * (1f - p) + normal * (4f * p * (1f - p) * arc) +
            Offset(touch.translationX.value, touch.translationY.value)
        return MenuTransform(s * touch.scaleX.value, s * touch.scaleY.value, offset)
    }
}

internal data class MenuTransform(val sx: Float, val sy: Float, val offset: Offset)

// 缩放层只做几何变换。阴影在遮罩外按同一条透明度曲线绘制，避免半透明
// RenderNode 临时离屏时把超出面板的部分裁掉，等到 alpha = 1 才突然出现。
@Composable
private fun menuShadow(shape: Shape, dark: Boolean, opacity: () -> Float): Modifier {
    if (Build.VERSION.SDK_INT >= 34 && LocalView.current.isHardwareAccelerated) {
        val renderer = remember { runCatching { CouiShadowRenderer() }.getOrNull() }
        if (renderer != null) {
            val style = remember(dark) { CouiShadowDefaults.menu(dark) }
            return Modifier.drawWithCache {
                val elevation = style.elevation.roundToPx().toFloat()
                val lightY = style.lightY.roundToPx().toFloat()
                val lightZ = style.lightZ.roundToPx().toFloat()
                val lightRadius = style.lightRadius.roundToPx().toFloat()
                val radius = CouiMenuDefaults.radius.toPx()
                onDrawBehind {
                    // 保持实体投影的网格不变，只更新光源颜色的 alpha。
                    val color = style.color.copy(alpha = style.color.alpha * opacity()).toArgb()
                    drawIntoCanvas { canvas ->
                        renderer.draw(
                            canvas.nativeCanvas, 0, size.width, size.height, 1f, 1f, 0f, 0f,
                            1f, color, elevation, lightY, lightZ, lightRadius,
                            CouiShadowOutline.RoundRect, radius, clipping = false,
                        )
                    }
                }
            }
        }
    }
    return Modifier.drawWithCache {
        val shadow = Shadow(12.dp, Color.Black.copy(alpha = if (dark) .24f else .12f), offset = DpOffset(0.dp, 3.dp))
        val painter = ShadowContext().createDropShadowPainter(shape, shadow)
        onDrawBehind { painter.run { draw(size, alpha = opacity()) } }
    }
}

@Composable
internal fun CouiAnchoredMenu(
    request: GlassPopupRequest,
    open: Boolean,
    source: BackdropSource?,
    extras: List<BackdropSource>,
    backdrop: CouiBackdrop?,
    allowBlur: Boolean,
    onExit: () -> Unit,
) {
    val motion = remember { MenuMotion() }
    val reduce = LocalReduceMotion.current
    val touch = rememberCouiTouchMotion(open && !reduce)
    val frame = remember(motion, touch, reduce) {
        androidx.compose.runtime.derivedStateOf { motion.transform(touch, reduce) }
    }
    val transform = remember(frame) { { frame.value } }
    val latestExit by rememberUpdatedState(onExit)
    LaunchedEffect(open, reduce) {
        motion.move(open, reduce)
        if (!open) latestExit()
    }
    val style = CouiMenuDefaults.style()
    val dark = style.dark ?: (style.colors.surface.luminance() < .5f)
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.getTop(density)
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    val anchor = request.anchor
    val scroll = rememberScrollState()
    val opacity = remember(motion) { { motion.opacity.value.coerceIn(0f, 1f) } }
    val shadow = menuShadow(style.shape, dark, opacity)
    val blur = allowBlur && popupBlurAvailable() && (source != null || backdrop != null)
    val (lightInput, light) = rememberCouiSpotlight(
        interactive = open, preset = SpotlightPreset.TranslucentLarge1,
        dark = dark, diffuse = CouiMenuDefaults.spotlightDiffuse,
    )
    Layout(content = {
        // 采样层始终停在最终位置，只有前面的单个面板执行弹簧和跟手变换。
        Box {
            val guard = with(density) { 48.dp.roundToPx() }
            val sample = if (blur) CouiMenuSample(
                Modifier.matchParentSize(), guard, source, extras, backdrop, style.colors.surface,
            ) else null
            Column(
                Modifier.graphicsLayer {
                    val frame = transform()
                    transformOrigin = TransformOrigin.Center
                    scaleX = frame.sx
                    scaleY = frame.sy
                    translationX = frame.offset.x
                    translationY = frame.offset.y
                }.then(shadow)
                    .couiPanelMask(style.shape, opacity = opacity)
                    .couiTouchMotion(touch, open && !reduce)
                    .pointerInput(open) {
                        if (open) return@pointerInput
                        // 退场时只屏蔽面板上的重复提交，外面的控件可以立即再次唤起菜单。
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                .changes.forEach { it.consume() }
                        }
                    }
                    .then(lightInput)
                    .couiMenuGlass(style, dark, sample, guard, transform)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent { light?.invoke(this); drawContent() }
                    .widthIn(min = 196.dp, max = 256.dp).width(IntrinsicSize.Max)
                    .pageVerticalScroll(scroll).padding(vertical = 8.dp),
                content = request.content,
            )
        }
    }, modifier = Modifier.fillMaxSize()) { children, bounds ->
        val margin = 12.dp.roundToPx()
        val gap = 4.dp.roundToPx()
        val top = topInset + margin
        val bottom = (bounds.maxHeight - bottomInset - margin).coerceAtLeast(top)
        val panel = children.single().measure(Constraints(
            maxWidth = (bounds.maxWidth - 2 * margin).coerceAtLeast(0), maxHeight = bottom - top,
        ))
        val right = anchor.center.x > bounds.maxWidth * .5f
        val x = (if (right) anchor.right - panel.width else anchor.left).roundToInt()
            .coerceIn(margin, (bounds.maxWidth - margin - panel.width).coerceAtLeast(margin))
        val below = bottom - anchor.bottom - gap
        val above = anchor.top - top - gap
        val down = below >= panel.height || below >= above
        val y = (if (down) anchor.bottom + gap else anchor.top - gap - panel.height)
            .roundToInt().coerceIn(top, bottom - panel.height)
        layout(bounds.maxWidth, bounds.maxHeight) {
            motion.origin = Offset(anchor.center.x - x, (if (down) anchor.bottom else anchor.top) - y) -
                Offset(panel.width * .5f, panel.height * .5f)
            panel.place(x, y)
        }
    }
}
