package com.olbyine.music.ui

import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.CouiFloatingSurface
import com.itos.coui.effect.SpotlightPreset
import com.itos.coui.effect.couiFloatingSurface
import com.itos.coui.effect.rememberCouiSpotlight
import com.itos.coui.floatingtoolbar.CouiFloatingToolbarDefaults
import com.itos.coui.motion.CouiPressMotion
import com.itos.coui.motion.CouiTouchMotion
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.couiTouchMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.motion.rememberCouiTouchMotion
import com.itos.coui.shape.CouiCapsuleShape

/** 与 NavigationBar 共用 COUI 的位移、双轴形变和按压弹簧。手势识别仍由播放器独占。 */
@Stable
internal class CouiBarMotion(val touch: CouiTouchMotion, val press: CouiPressMotion) {
    val x get() = touch.translationX.value
    val y get() = touch.translationY.value
    val sx get() = touch.scaleX.value + press.scale.value - 1f
    val sy get() = touch.scaleY.value + press.scale.value - 1f

    // 播放页接替迷你条后，绕同一个中心继续形变，随迷你条淡出平滑交回全屏。
    fun applyTo(layer: GraphicsLayerScope, weight: Float = 1f, bounds: Rect? = null) = with(layer) {
        if (bounds != null && size.width > 0f && size.height > 0f) {
            transformOrigin = TransformOrigin(bounds.center.x / size.width, bounds.center.y / size.height)
        }
        translationX = x * weight
        translationY = y * weight
        scaleX = 1f + (sx - 1f) * weight
        scaleY = 1f + (sy - 1f) * weight
    }
}

@Composable
internal fun rememberCouiBarMotion(): CouiBarMotion? {
    if (!couiStyle() || LocalReduceMotion.current) return null
    val touch = rememberCouiTouchMotion(true)
    val press = rememberCouiPressMotion()
    return remember(touch, press) { CouiBarMotion(touch, press) }
}

internal fun Modifier.couiBarInput(motion: CouiBarMotion?): Modifier =
    if (motion == null) this else couiTouchMotion(motion.touch, true).couiPressMotion(motion.press)

@Composable
internal fun Modifier.couiBarLight(): Modifier {
    if (!couiStyle()) return this
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val (input, light) = rememberCouiSpotlight(
        interactive = true, preset = SpotlightPreset.OpaqueSmall2, dark = dark,
    )
    return then(input).drawBehind { light?.invoke(this) }
}

/** 每个显示节点各自持有 renderer 和文字图层，底栏、迷你条和展开副本只共用底图及材质参数。 */
@RequiresApi(34)
@Composable
internal fun Modifier.couiBarSurface(
    source: CouiBackdrop,
    motion: CouiBarMotion?,
    fallback: @Composable () -> Modifier,
): Modifier {
    val view = LocalView.current
    val renderer = remember(view) { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() }
    if (renderer == null || view.display == null || !view.isHardwareAccelerated) return fallback()
    val preset = CouiFloatingToolbarDefaults.style()
    val base = couiBarMaterial()
    val extension = with(LocalDensity.current) { 4.dp.roundToPx() }
    val material = remember(base, extension) { base.copy(index = 1, extension = extension) }
    val content = rememberGraphicsLayer()
    var measured by remember { mutableStateOf(IntSize.Zero) }
    return onSizeChanged { measured = it }
        .couiFloatingSurface(
            backdrop = source, renderer = renderer, material = material,
            shadow = preset.shadow, shape = CouiCapsuleShape, contentLayer = content,
            contourGlowEnabled = preset.contourGlowEnabled, foregroundComposition = true,
        ) {
            val x = motion?.x ?: 0f
            val y = motion?.y ?: 0f
            CouiFloatingSurface(
                bounds = Rect(x, y, x + measured.width, y + measured.height),
                scaleX = motion?.sx ?: 1f, scaleY = motion?.sy ?: 1f,
            )
        }
        .drawWithContent {
            // 材质节点负责合成前景；不在原位置再画一份文字和封面。
            content.record { this@drawWithContent.drawContent() }
        }
        .clip(CouiCapsuleShape)
        .lightRim(CouiCapsuleShape, .10f * LocalGlassTuning.current.highlight)
}
