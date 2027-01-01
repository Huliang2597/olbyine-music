package com.olbyine.music.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** 状态栏、标题和下方渐变共用一个取景区。屏幕上的标题、返回和搜索按钮不进入采样。 */
@Composable
internal fun Modifier.hyperTopFrost(source: BackdropSource, dynamics: GlassDynamics): Modifier {
    val wallpaper = LocalPageWallpaper.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val base = colors.surfaceContainer
    val tuning = LocalGlassTuning.current
    val density = LocalDensity.current
    val fade = with(density) { BarEdge.toPx() }
    val radius = with(density) { 24.dp.toPx() } * tuning.blur * (if (dark) 1f else 1.2f)
    val blur = Build.VERSION.SDK_INT >= 31 && LocalView.current.isHardwareAccelerated && radius >= 1f
    val layer = if (blur) rememberGraphicsLayer() else null
    CountBackdropReaders(listOfNotNull(source, wallpaper))
    var target by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val matrix = remember { Matrix() }
    val tint = if (dark) Color(0xff28292b) else Color(0xfff7f8fa)
    val strength = ((if (dark) .22f else .36f) * tuning.opacity).coerceIn(0f, 1f)
    return onGloballyPositioned { target = it }.drawWithCache {
        val h = size.height.coerceAtLeast(1f)
        val edge = fade.coerceIn(1f, h)
        val guard = if (blur) ceil(radius * 2f).toInt() else 0
        val area = IntSize(size.width.toInt(), h.toInt() + guard)
        val effect = if (Build.VERSION.SDK_INT >= 31 && blur) headerEffect(h, edge, radius) else null
        val veil = Brush.verticalGradient(
            0f to tint, .28f to tint.copy(alpha = .90f), .62f to tint.copy(alpha = .38f),
            .86f to tint.copy(alpha = .07f), 1f to tint.copy(alpha = 0f),
            startY = h - edge, endY = h,
        )
        onDrawWithContent {
            val alpha = dynamics.materialAlpha?.invoke()?.coerceIn(0f, 1f) ?: 1f
            val visible = dynamics.visibleHeight?.invoke()?.coerceIn(0f, h) ?: h
            val own = target
            if (alpha > 0f && visible > 0f && area.width > 0) {
                val shift = h - visible
                val ready = layer != null && !layer.isReleased && own?.isAttached == true && effect != null
                if (ready) {
                    layer.renderEffect = effect
                    layer.alpha = alpha
                    layer.clip = true
                    layer.record(density, layoutDirection, area) {
                        // 按整像素原尺寸录制一次。滑动时只移动取景区，复用三档渐变滤镜。
                        translate(top = shift) {
                            if (wallpaper == null) drawRect(base)
                            else drawHeaderSource(wallpaper, own, matrix)
                            drawHeaderSource(source, own, matrix)
                        }
                    }
                }
                clipRect(bottom = visible) {
                    translate(top = -shift) {
                        if (ready) drawLayer(layer)
                        drawRect(veil, alpha = alpha * if (ready) strength else (.62f * tuning.opacity).coerceIn(0f, 1f))
                    }
                }
            }
            drawContent()
        }
    }
}

private fun DrawScope.drawHeaderSource(source: BackdropSource, target: LayoutCoordinates, matrix: Matrix) {
    source.placement
    val layer = source.layer ?: return
    val from = source.coordinates ?: return
    if (!from.isAttached || layer.isReleased || from.findRootCoordinates() !== target.findRootCoordinates()) return
    matrix.reset()
    target.transformFrom(from, matrix)
    withTransform({ transform(matrix) }) { drawLayer(layer) }
}

/** 遮罩只作为 GPU 滤镜的 alpha 输入，绝不将遮罩颜色或不透明栏底直接绘制到页面。 */
@RequiresApi(31)
private fun headerEffect(height: Float, edge: Float, radius: Float): androidx.compose.ui.graphics.RenderEffect {
    val saturated = RenderEffect.createColorFilterEffect(
        ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.45f) }),
    )
    val stops = intArrayOf(-1, 0xdfffffff.toInt(), 0x80ffffff.toInt(), 0x20ffffff, 0x00ffffff)
    fun band(scale: Float, start: Float, end: Float): RenderEffect {
        val r = (radius * scale).coerceAtLeast(.5f)
        val filtered = RenderEffect.createBlurEffect(r, r, saturated, Shader.TileMode.CLAMP)
        val mask = RenderEffect.createShaderEffect(LinearGradient(
            0f, height - edge + edge * start, 0f, height - edge + edge * end, stops, null, Shader.TileMode.CLAMP,
        ))
        return RenderEffect.createBlendModeEffect(filtered, mask, android.graphics.BlendMode.DST_IN)
    }
    val near = band(.25f, .64f, 1f)
    val middle = band(.5f, .32f, .85f)
    val full = band(1f, 0f, .56f)
    return RenderEffect.createBlendModeEffect(
        RenderEffect.createBlendModeEffect(near, middle, android.graphics.BlendMode.SRC_OVER),
        full, android.graphics.BlendMode.SRC_OVER,
    ).asComposeRenderEffect()
}
