package com.olbyine.music.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip as platformClip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.olbyine.music.diagnostics.VerboseLog
import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import top.yukonga.miuix.kmp.squircle.SquircleDefaults

/** 量好大小才知道用哪种外形 */
internal interface SizedShape : Shape {
    fun resolve(size: Size, density: Density): Shape

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        resolve(size, density).createOutline(size, layoutDirection, density)
}

/**
 * 界面里所有 `Modifier.clip` 都走这里，不要在这个包里 import `androidx.compose.ui.draw.clip`。
 *
 * 普通圆角系统自己就能在 GPU 上裁。ColorOS、澎湃 OS 的平滑圆角是一条路径，系统只能每帧在 CPU 上给每张卡片、每张封面
 * 重画一张和它一样大的遮罩再传给 GPU，屏幕上卡片一多，渲染线程就忙不过来。这里把同一条轮廓写成算式交给 GPU 逐像素算，
 * 和原路径相差不到 0.02 像素。
 */
internal fun Modifier.clip(shape: Shape): Modifier =
    if (Build.VERSION.SDK_INT >= 33 &&
        (shape is CouiShape || shape is SquircleShape || shape is SizedShape || shape === CouiCapsuleShape)
    ) {
        platformClip(SmoothClipBounds).then(SmoothClipElement(shape))
    } else platformClip(shape)

/** 触摸范围和独立图层照旧。四边各放宽一个像素，缩放时边缘的抗锯齿不会被切掉 */
private object SmoothClipBounds : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(-1f, -1f, size.width + 1f, size.height + 1f))
}

@RequiresApi(33)
private data class SmoothClipElement(val shape: Shape) : ModifierNodeElement<SmoothClipNode>() {
    override fun create() = SmoothClipNode(shape)

    override fun update(node: SmoothClipNode) {
        if (node.shape == shape) return
        node.shape = shape
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "smoothClip"
        properties["shape"] = shape
    }
}

@RequiresApi(33)
private class SmoothClipNode(var shape: Shape) : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        val canvas = drawContext.canvas.nativeCanvas
        val mask = if (canvas.isHardwareAccelerated) SmoothClipShaders.mask(shape, size, this) else null
        if (mask == null) {
            val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@draw)) }
            clipPath(path) { this@draw.drawContent() }
            return
        }
        val saved = canvas.save()
        // 录制时就把当前参数存进了画面，同一个着色器接着给下一张卡片用也不会互相影响
        canvas.clipShader(mask)
        drawContent()
        canvas.restoreToCount(saved)
    }
}

/** 只在界面线程用。每种外形全程序共用一个，不为每张卡片重新编译 */
@RequiresApi(33)
private object SmoothClipShaders {
    private val corner by lazy(LazyThreadSafetyMode.NONE) { program(CORNER_CLIP) }
    private val capsule by lazy(LazyThreadSafetyMode.NONE) { program(CAPSULE_CLIP) }
    private val squircle by lazy(LazyThreadSafetyMode.NONE) { program(SQUIRCLE_CLIP) }

    private fun program(source: String): RuntimeShader? =
        runCatching { ShaderPrograms.create(source) }
            .onFailure { VerboseLog.w("OlbyineClip", "Smooth clip unavailable", it) }
            .getOrNull()

    fun mask(shape: Shape, size: Size, density: Density): RuntimeShader? {
        val half = size.minDimension * .5f
        if (half <= 0f) return null
        val resolved = if (shape is SizedShape) shape.resolve(size, density) else shape
        return when {
            resolved is CouiShape -> corner(size, with(density) { resolved.radius.toPx() }.coerceIn(0f, half), resolved.cornerWeight)
            resolved == CircleShape -> corner(size, half, 2f)
            resolved === CouiCapsuleShape -> capsule?.apply {
                setFloatUniform("halfSize", size.width * .5f, size.height * .5f)
            }
            resolved is SquircleShape -> squircle?.apply {
                setFloatUniform("halfSize", size.width * .5f, size.height * .5f)
                setFloatUniform("tile", (resolved.cornerPx(size, density) * SquircleDefaults.Extension).coerceAtMost(half))
            }
            else -> null
        }
    }

    private fun corner(size: Size, radius: Float, weight: Float): RuntimeShader? = corner?.apply {
        setFloatUniform("halfSize", size.width * .5f, size.height * .5f)
        setFloatUniform("radius", radius)
        setFloatUniform("weight", weight)
    }
}

// 下面三段算的都是到轮廓的有向距离，里面为负，按一个像素宽的覆盖率收边，与系统的抗锯齿一致。

/** [CouiShape] 的 Lp 圆角。weight = 2 时就是正圆角 */
private const val CORNER_CLIP = """
    uniform float2 halfSize;
    uniform float radius;
    uniform float weight;
    half4 main(float2 p) {
        float2 q = abs(p - halfSize) - halfSize + radius;
        float d = max(q.x, q.y) - radius;
        if (min(q.x, q.y) > 0.0 && radius >= 1.0) {
            float2 unit = q / radius;
            float2 g = pow(unit, float2(weight - 1.0));
            d = radius * (dot(unit, g) - 1.0) / max(0.001, weight * length(g));
        }
        return half4(half(clamp(0.5 - d, 0.0, 1.0)));
    }
"""

/** [CouiCapsuleShape] 取样用的同一个距离函数 */
private const val CAPSULE_CLIP = """
    uniform float2 halfSize;
    half4 main(float2 p) {
        float2 c = p - halfSize;
        bool tall = halfSize.x < halfSize.y;
        float qx = length(float2(tall ? c.y : c.x, 1.0));
        float qy = length(float2(tall ? c.x : c.y, 1.0));
        float r = min(halfSize.x, halfSize.y);
        float s = qx - abs(halfSize.x - halfSize.y);
        float hard = max(s, 0.0);
        float k = r * 0.3325;
        float soft = 0.5 * (s + sqrt(s * s + k * k));
        float wx = 1.0 - smoothstep(0.0, max(r * 0.875, 0.001), abs(s));
        float wy = smoothstep(r - max(r * 0.75, 0.001), r, qy);
        float d = length(float2(hard + (soft - hard) * wx * wy, qy)) - r;
        return half4(half(clamp(0.5 - d, 0.0, 1.0)));
    }
"""

/**
 * miuix 的圆角是一段关于对角线对称的三次贝塞尔，控制柄 0.643。沿对角线方向求出轮廓上的对应点，再投到法线上。
 * h = 1 - 0.643，c = (1 - 3h) / 4。
 */
private const val SQUIRCLE_CLIP = """
    uniform float2 halfSize;
    uniform float tile;
    half4 main(float2 p) {
        float2 e = halfSize - abs(p - halfSize);
        float d = -min(e.x, e.y);
        if (max(e.x, e.y) < tile && d < 1.0 && tile >= 1.0) {
            const float h = 0.357;
            const float c = -0.01775;
            float2 u = e / tile;
            float m = u.x - u.y;
            float w = m / (1.0 - c + c * m * m);
            float a = 1.0 - c + 3.0 * c * w * w;
            float b = 1.5 * (1.0 - h) * w;
            float edge = 1.0 - 0.75 * (1.0 - h) * (1.0 - w * w);
            d = (edge - u.x - u.y) * 0.5 * a / sqrt((a * a + b * b) * 0.5) * tile;
        }
        return half4(half(clamp(0.5 - d, 0.0, 1.0)));
    }
"""
