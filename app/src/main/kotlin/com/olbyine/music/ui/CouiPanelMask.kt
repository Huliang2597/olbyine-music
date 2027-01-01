package com.olbyine.music.ui

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import com.itos.coui.shape.CouiShape

/**
 * 整个面板只在局部坐标合成一次。阴影在外面，底色、光效和滚动内容共用同一条抗锯齿边界。
 * 不让系统对逐帧缩放的多边形做二值裁剪。原库 Popup 有外层 clip，覆盖率在它内侧收尾。
 */
@Composable
internal fun Modifier.couiPanelMask(
    shape: Shape,
    outerClip: Boolean = false,
    opacity: () -> Float = { 1f },
): Modifier {
    val hardware = Build.VERSION.SDK_INT >= 33 && LocalView.current.isHardwareAccelerated
    val shader = if (hardware && shape is CouiShape) {
        remember { runCatching { ShaderPrograms.create(PANEL_MASK) }.getOrNull() }
    } else null
    return graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
        alpha = opacity()
    }.drawWithCache {
        if (Build.VERSION.SDK_INT >= 33 && shader != null && shape is CouiShape) {
            val radius = shape.radius.toPx().coerceIn(0f, size.minDimension * .5f)
            shader.setFloatUniform("halfSize", size.width * .5f, size.height * .5f)
            shader.setFloatUniform("radius", radius)
            shader.setFloatUniform("weight", shape.cornerWeight)
            shader.setFloatUniform("inset", if (outerClip) .65f else 0f)
            val mask = ShaderBrush(shader)
            onDrawWithContent {
                drawContent()
                drawRect(mask, blendMode = BlendMode.DstIn)
            }
        } else {
            val outside = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(-1f, -1f, size.width + 1f, size.height + 1f))
                addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache))
            }
            onDrawWithContent {
                drawContent()
                drawPath(outside, Color.Black, blendMode = BlendMode.DstOut)
            }
        }
    }
}

// 用与 CouiShape 相同的 Lp 圆角。除以梯度长度，使对角线的过渡宽度和直边相同。
private const val PANEL_MASK = """
    uniform float2 halfSize;
    uniform float radius;
    uniform float weight;
    uniform float inset;
    half4 main(float2 p) {
        float2 q = abs(p - halfSize) - halfSize + radius;
        if (min(q.x, q.y) <= 0.0 || radius < 1.0) return half4(1.0);
        float2 unit = q / radius;
        float2 g = pow(unit, float2(weight - 1.0));
        float grad = max(0.001, weight * length(g));
        float d = radius * (dot(unit, g) - 1.0) / grad;
        float cornerInset = inset * smoothstep(0.0, 0.25, min(unit.x, unit.y));
        return half4(1.0 - smoothstep(-0.9, 0.9, d + cornerInset));
    }
"""
