package com.olbyine.music.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.CouiEdge
import com.itos.coui.effect.CouiEdgeStyle
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.menu.CouiMenuDefaults
import com.itos.coui.menu.CouiMenuStyle
import com.itos.coui.menu.rememberCouiMenuBlur
import kotlin.math.sqrt

/**
 * 同窗浮层只重放自身下方的 RenderNode。取景边界不随弹簧缩放，不把文字、阴影或菜单本身录回去。
 * 主页直接读取底栏的 COUI 源，播放页和队列按原叠放次序合成菜单附近的区域。
 */
@Composable
internal fun CouiMenuSample(
    modifier: Modifier,
    guard: Int,
    source: BackdropSource?,
    extras: List<BackdropSource>,
    backdrop: CouiBackdrop?,
    surface: Color,
): (LayoutDirection) -> GraphicsLayer? {
    val density = LocalDensity.current
    val sample = rememberGraphicsLayer()
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val sources = remember(source, extras) { listOfNotNull(source) + extras }
    val matrix = remember { Matrix() }
    val strength = LocalGlassTuning.current.blur
    val hardware = Build.VERSION.SDK_INT >= 33 && LocalView.current.isHardwareAccelerated
    val useKawase = hardware && strength >= 1f
    val local = if (useKawase && backdrop == null) rememberCouiBackdrop {
        drawRect(surface)
        coordinates?.let { drawMenuSources(it, sources, matrix) }
    } else null
    val input = backdrop ?: local
    val kawase = if (useKawase && input != null) rememberCouiMenuBlur(input, surface) else null
    // 上游固定半径 160 是引擎等级。自定义强度按等效标准差调节，Android 12 沿用 12 dp 高斯。
    val radius = when {
        !hardware -> with(LocalDensity.current) { 12.dp.toPx() } * strength
        kawase == null -> 26f * strength
        else -> 26f * sqrt((strength * strength - 1f).coerceAtLeast(0f))
    }
    val extraBlur = remember(radius) { if (radius > 0f) BlurEffect(null, radius, radius, TileMode.Clamp) else null }
    // 这个节点只登记不动的取景区。播放器和队列将已有的图层引用录到 COUI 源，
    // 空裁剪只作用于源在页面的额外回放，不会裁剪独立 RenderNode 内的录制内容。
    Layout(modifier = modifier, content = {
        val recordOnly = if (local == null) Modifier else Modifier.drawWithContent {
            clipRect(right = 0f, bottom = 0f) { this@drawWithContent.drawContent() }
        }.couiDockSource(local)
        Spacer(Modifier.onGloballyPositioned { coordinates = it }.then(recordOnly))
    }) { children, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val expanded = children.single().measure(Constraints.fixed(width + guard * 2, height + guard * 2))
        layout(width, height) { expanded.place(-guard, -guard) }
    }
    // 只由面板的绘制缓存创建/更新采样图，不允许兄弟节点同时重录一张正在使用的图。
    // 引用的 RenderNode 保持实时更新，弹簧逐帧变化不需要重建整条滤镜链。
    return { direction ->
        val target = coordinates
        if (target == null || !target.isAttached || sample.isReleased) null else {
            sample.clip = true
            sample.renderEffect = extraBlur
            sample.record(density, direction, target.size) {
                if (Build.VERSION.SDK_INT >= 33 && kawase != null) {
                    kawase.draw(this, target)
                } else {
                    drawRect(surface)
                    if (backdrop != null) backdrop.draw(this, target) else drawMenuSources(target, sources, matrix)
                }
            }
            sample
        }
    }
}

private fun DrawScope.drawMenuSources(own: LayoutCoordinates, sources: List<BackdropSource>, matrix: Matrix) {
    if (!own.isAttached) return
    for (source in sources) {
        source.placement
        val node = source.layer ?: continue
        val from = source.coordinates ?: continue
        if (node.isReleased || !from.isAttached || own.findRootCoordinates() !== from.findRootCoordinates()) continue
        matrix.reset()
        own.transformFrom(from, matrix)
        withTransform({ transform(matrix) }) { drawLayer(node) }
    }
}

/** 只给背景施加 COUI 材质，跟手光、文字和图标在外层同一条轮廓内合成。 */
@Composable
internal fun Modifier.couiMenuGlass(
    style: CouiMenuStyle,
    dark: Boolean,
    capture: ((LayoutDirection) -> GraphicsLayer?)?,
    guard: Int,
    motion: () -> MenuTransform,
): Modifier {
    if (capture == null) return background(style.colors.container)
    val tuning = LocalGlassTuning.current
    val contour = LocalCouiContourGlowEnabled.current
    fun Color.tinted() = copy(alpha = (alpha * tuning.opacity).coerceIn(0f, 1f))
    val mix = (if (dark) Color(0x99262626) else Color(0x99CDCDCD)).tinted()
    val overlay = (if (dark) Color(0x99262626) else Color(0xBFEEEEEE)).tinted()
    val shape = CouiMenuDefaults.shape
    val density = LocalDensity.current
    val radius = with(density) { shape.radius.toPx() }
    val light = tuning.highlight
    val tint = style.themeTint
    val edge = if (Build.VERSION.SDK_INT >= 33 && LocalView.current.isHardwareAccelerated) {
        remember(dark, radius, mix, overlay, contour, light, tint) {
            runCatching {
                CouiEdge(
                    style = if (dark) CouiEdgeStyle.Dark else CouiEdgeStyle.Light,
                    radiusPx = radius, cornerWeight = shape.cornerWeight,
                    mix = mix, blend = overlay, themeTint = tint, contourGlowEnabled = contour,
                    innerGlowAlpha = ((if (dark) .06f else .54f) * light).coerceIn(0f, 1f),
                    lineAlpha = ((if (dark) .5f else .66f) * light).coerceIn(0f, 1f),
                )
            }.getOrNull()
        }
    } else null
    val material = rememberGraphicsLayer()
    val base = if (edge == null && contour) lightRim(shape, (if (dark) .14f else .5f) * light) else this
    return base.drawWithCache {
        val sample = capture(layoutDirection)
        val effect = if (Build.VERSION.SDK_INT >= 33 && edge != null) {
            runCatching { edge.renderEffect(size, density.density).asComposeRenderEffect() }.getOrNull()
        } else null
        material.clip = true
        material.renderEffect = effect
        val dimensions = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())
        onDrawWithContent {
            val frame = motion()
            material.record(density, layoutDirection, dimensions) {
                drawRect(style.colors.surface)
                if (sample != null && !sample.isReleased && frame.sx > 0f && frame.sy > 0f) {
                    // 抵消前景的变换，稳定采样网格；菜单移动时能看到实际经过的位置。
                    withTransform({
                        scale(1f / frame.sx, 1f / frame.sy, center)
                        translate(-guard - frame.offset.x, -guard - frame.offset.y)
                    }) { drawLayer(sample) }
                }
            }
            drawLayer(material)
            if (effect == null) {
                drawRect(mix, blendMode = BlendMode.Luminosity)
                drawRect(overlay, blendMode = BlendMode.Overlay)
                if (tint.isSpecified && tint.alpha > 0f) drawRect(tint.copy(alpha = .3f), blendMode = BlendMode.Color)
            }
            drawContent()
        }
    }
}
