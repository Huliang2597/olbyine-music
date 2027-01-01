package com.olbyine.music.ui

import android.graphics.LinearGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.CouiBackdropEffectScope
import com.itos.coui.backdrop.drawCouiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.CouiFloatingMaterial
import com.itos.coui.effect.CouiCoverageBlurEffect
import com.itos.coui.effect.drawCouiGradientBackdrop
import com.itos.coui.navigation.CouiNavigationBarDefaults

// 只含壁纸的源位于所有列表下方。标题栏取「壁纸 + 列表」，卡片只取壁纸。
internal val LocalCouiWallpaper = staticCompositionLocalOf<CouiBackdrop?> { null }
internal val LocalCouiCardLayer = staticCompositionLocalOf<GraphicsLayer?> { null }

@Composable
internal fun rememberCouiPageSource(): CouiBackdrop? =
    if (couiStyle()) rememberCouiBackdrop(parent = LocalCouiWallpaper.current) else null

/**
 * 多选工具栏的取景源。它要把整页多画进一张离屏图，只在多选时才需要；平时不建，滚列表就少画一遍整屏。
 * 退出多选后等收起动画播完再撤。
 */
@Composable
internal fun rememberCouiToolbarSource(selecting: Boolean): CouiBackdrop? {
    var kept by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(selecting) {
        if (!selecting) kotlinx.coroutines.delay(1500)
        kept = selecting
    }
    return if ((selecting || kept) && couiGlassDock()) rememberCouiPageSource() else null
}

/** COUI 的材质半径单位是物理像素，和应用内 GlassStyle 的 dp 不同。 */
@Composable
internal fun couiBarMaterial(): CouiFloatingMaterial {
    val base = CouiNavigationBarDefaults.material()
    val tuning = LocalGlassTuning.current
    return remember(base, tuning) {
        base.copy(
            blurRadius = base.blurRadius * tuning.blur.coerceAtLeast(0f),
            firstColor = base.firstColor.copy(alpha = (base.firstColor.alpha * tuning.opacity).coerceIn(0f, 1f)),
            secondColor = base.secondColor.copy(alpha = (base.secondColor.alpha * tuning.opacity).coerceIn(0f, 1f)),
            edgeAlpha = (base.edgeAlpha * tuning.highlight).coerceIn(0f, 1f),
            innerGlowAlpha = (base.innerGlowAlpha * tuning.highlight).coerceIn(0f, 1f),
        )
    }
}

/** 所有可见卡片引用同一张原尺寸 GPU 图层。录制的是壁纸节点的引用，动画更新仍会传到每张卡片。 */
@Composable
internal fun Modifier.recordCouiCards(wallpaper: BackdropSource, cards: GraphicsLayer?): Modifier {
    if (cards == null) return this
    val radius = couiBarMaterial().blurRadius
    val effect = remember(radius) { if (radius > 0f) BlurEffect(null, radius, radius, TileMode.Clamp) else null }
    val blurred = androidx.compose.ui.graphics.rememberGraphicsLayer()
    return drawWithContent {
        drawContent()
        val source = wallpaper.layer ?: return@drawWithContent
        if (!source.isReleased && !cards.isReleased) {
            blurred.renderEffect = effect
            blurred.record { drawLayer(source) }
            // 模糊好的壁纸存成一张图。直接引用带滤镜的图层，每张卡片、滚动的每一帧都会各自再模糊一遍
            cards.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
            cards.record { drawLayer(blurred) }
        }
    }
}

/** 调用方保留原生圆角裁剪、行内按压反馈和分隔线。弹窗内不穿过窗口去取主页面。 */
@Composable
internal fun Modifier.couiCardGlass(shape: Shape, fill: Color = Color.Transparent): Modifier {
    val colors = MaterialTheme.colorScheme
    val tuning = LocalGlassTuning.current
    val dark = colors.background.luminance() < .5f
    val wallpaper = LocalPageWallpaper.current
    val cards = LocalCouiCardLayer.current
    val material = couiBarMaterial()
    val tint = material.secondColor.copy(alpha = material.secondColor.alpha * if (dark) .66f else .90f)
    val rim = (if (dark) .15f else .55f) * tuning.highlight
    val base = if (cards == null || wallpaper == null) {
        // 纯色页面没有壁纸纹理，保留同款透色及轮廓，不为纯色重复执行卷积。
        background(if (dark) tint else Color.White.copy(alpha = (.78f * tuning.opacity).coerceIn(0f, 1f)))
    } else {
        then(CardPlateElement(wallpaper, cards, tint))
    }
    val wash = remember(dark, tuning.highlight) {
        val strength = ((if (dark) .045f else .14f) * tuning.highlight).coerceIn(0f, 1f)
        Brush.verticalGradient(listOf(Color.White.copy(alpha = strength), Color.White.copy(alpha = strength * .14f)))
    }
    return base.background(wash).background(fill).lightRim(shape, rim, 1.dp)
}

/**
 * 卡片底下那块模糊壁纸。卡片滚动时壁纸要留在原地，所以底图每帧都得反方向挪一点。
 * 底图单独放在一个图层里，滚动时只改这个图层的位置；卡片里的文字、图标都不用重新录制。
 */
private data class CardPlateElement(
    val wallpaper: BackdropSource,
    val cards: GraphicsLayer,
    val tint: Color,
) : ModifierNodeElement<CardPlateNode>() {
    override fun create() = CardPlateNode(wallpaper, cards, tint)

    override fun update(node: CardPlateNode) = node.update(wallpaper, cards, tint)

    override fun InspectorInfo.inspectableProperties() {
        name = "couiCardPlate"
    }
}

private class CardPlateNode(
    private var wallpaper: BackdropSource,
    private var cards: GraphicsLayer,
    private var tint: Color,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode, ObserverModifierNode {
    private var plate: GraphicsLayer? = null
    private var recorded: GraphicsLayer? = null
    private var own: LayoutCoordinates? = null
    private var ownSize = IntSize.Zero
    private var sourceSize = IntSize.Zero
    private var visible = false

    override fun onAttach() {
        plate = requireGraphicsContext().createGraphicsLayer()
        follow()
    }

    override fun onDetach() {
        plate?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        plate = null
        recorded = null
        own = null
        visible = false
    }

    fun update(wallpaper: BackdropSource, cards: GraphicsLayer, tint: Color) {
        val moved = this.wallpaper !== wallpaper
        if (!moved && this.cards === cards && this.tint == tint) return
        this.wallpaper = wallpaper
        this.cards = cards
        this.tint = tint
        if (moved) follow()
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        own = coordinates
        ownSize = coordinates.size
        place()
    }

    override fun onObservedReadsChanged() = follow()

    /** 壁纸自己挪了位置也要跟着对齐 */
    private fun follow() {
        if (!isAttached) return
        observeReads { wallpaper.placement }
        place()
    }

    private fun place() {
        val own = own
        val source = wallpaper.coordinates
        var shown = false
        if (own?.isAttached == true && source?.isAttached == true && own.findRootCoordinates() === source.findRootCoordinates()) {
            val origin = own.localPositionOf(source, Offset.Zero)
            if (origin.x.isFinite() && origin.y.isFinite()) {
                shown = origin.y < ownSize.height && origin.y + source.size.height > 0f
                plate?.let {
                    it.translationX = origin.x
                    it.translationY = origin.y
                }
            }
            if (sourceSize != source.size) {
                sourceSize = source.size
                recorded = null
                invalidateDraw()
            }
        }
        if (shown != visible) {
            visible = shown
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val plate = plate
        if (visible && plate != null && !plate.isReleased && !cards.isReleased && sourceSize != IntSize.Zero) {
            if (recorded !== cards) {
                plate.record(size = sourceSize) { drawLayer(cards) }
                recorded = cards
            }
            drawLayer(plate)
        }
        drawRect(tint)
        drawContent()
    }
}

/** 顶部渐变只占一个绘制节点，不拦截列表和搜索框的触摸。固定过渡带跟随可见栏底。 */
@Composable
internal fun CouiTopFrost(
    source: CouiBackdrop,
    modifier: Modifier,
    fade: Dp = 60.dp,
    reveal: () -> Float = { 1f },
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val fadePx = with(LocalDensity.current) { fade.toPx() }
    val tuning = LocalGlassTuning.current
    val radius = 30f * tuning.blur.coerceAtLeast(0f)
    val tint = colors.background.copy(alpha = ((if (dark) .36f else .48f) * tuning.opacity).coerceIn(0f, 1f))
    val blur = when {
        radius <= 0f -> Modifier
        Build.VERSION.SDK_INT >= 33 -> Modifier.drawCouiGradientBackdrop(source, fadePx, radius)
        Build.VERSION.SDK_INT >= 31 -> Modifier.couiLegacyHeader(source, radius, fadePx)
        else -> Modifier
    }
    // 完全收起时连模糊也不画：图层透明度是 0，系统照样会把里面的两遍高斯算完。
    // 进页面先画一次，把着色器备好，第一下滑动不用现编
    val current = androidx.compose.runtime.rememberUpdatedState(reveal)
    val shown = remember { androidx.compose.runtime.derivedStateOf { current.value() > 0f } }
    val warmed = remember { booleanArrayOf(false) }
    Spacer(
        modifier.graphicsLayer { alpha = reveal().coerceIn(0f, 1f) }
            .drawWithContent {
                if (shown.value || !warmed[0]) drawContent()
                warmed[0] = true
            }
            .drawWithCache {
                val veil = Brush.verticalGradient(
                    0f to tint, .3f to tint.copy(alpha = tint.alpha * .8f),
                    .7f to tint.copy(alpha = tint.alpha * .22f), 1f to tint.copy(alpha = 0f),
                    startY = size.height - fadePx, endY = size.height,
                )
                onDrawWithContent { drawContent(); drawRect(veil) }
            }.then(blur),
    )
}

/** Android 12 沿用 COUI 的三档高斯卷积，在 GPU 内按同一渐变带合成。 */
@RequiresApi(31)
@Composable
private fun Modifier.couiLegacyHeader(source: CouiBackdrop, radius: Float, fadePx: Float): Modifier {
    val filter = remember<CouiBackdropEffectScope.() -> Unit>(radius, fadePx) {
        val levels = listOf(
            Triple(CouiCoverageBlurEffect(radius * .25f), .68f, 1f),
            Triple(CouiCoverageBlurEffect(radius * 7f / 12f), .44f, .82f),
            Triple(CouiCoverageBlurEffect(radius), .28f, .68f),
        )
        val stops = intArrayOf(0xff000000.toInt(), 0xd7000000.toInt(), 0x80000000.toInt(), 0x28000000, 0)
        var previousHeight = -1f
        var cached: androidx.compose.ui.graphics.RenderEffect? = null
        return@remember {
            padding = levels.last().first.padding
            if (previousHeight != size.height) {
                val top = padding + size.height - fadePx
                var result = RenderEffect.createOffsetEffect(0f, 0f)
                levels.forEach { (level, from, to) ->
                    val mask = RenderEffect.createShaderEffect(LinearGradient(
                        0f, top + from * fadePx, 0f, top + to * fadePx, stops, null, Shader.TileMode.CLAMP,
                    ))
                    val blurred = RenderEffect.createBlendModeEffect(level.effect, mask, android.graphics.BlendMode.DST_IN)
                    result = RenderEffect.createBlendModeEffect(result, blurred, android.graphics.BlendMode.SRC_OVER)
                }
                cached = result.asComposeRenderEffect()
                previousHeight = size.height
            }
            renderEffect = cached
        }
    }
    return drawCouiBackdrop(source, shape = { RectangleShape }, effects = filter)
}
