// Modified by Olbyine: use the Compose 1.13 nativePaint accessor.
package io.github.neoruaa.glasmio.glass.render.highlight

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.capsule.Continuity
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.glass.LiquidContactShape
import io.github.neoruaa.glasmio.glass.render.GlassColorSpaceShaderFunctions
import io.github.neoruaa.glasmio.glass.render.RuntimeShader
import io.github.neoruaa.glasmio.glass.render.RuntimeShaderCacheImpl
import io.github.neoruaa.glasmio.glass.render.asComposeShader
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import io.github.neoruaa.glasmio.glass.render.internal.ShapeProvider
import io.github.neoruaa.glasmio.glass.render.optics.GlassSdfShader
import io.github.neoruaa.glasmio.glass.render.optics.NativeGlassBoundaryField
import io.github.neoruaa.glasmio.glass.render.optics.glassCornerRadii
import kotlin.math.PI
import kotlin.math.ceil

/**
 * Reusable cache of native glass edge-highlight painters keyed by shape geometry, allowing
 * icon grids and repeated chrome surfaces to share compiled shaders, clip paths, and vibrant
 * blenders across equal outlines while still blending into each item's own artwork.
 */
class GlassHighlightCache(maxEntries: Int = 16) {
    private data class Key(
        val shape: Shape,
        val size: Size,
        val density: Float,
        val fontScale: Float,
        val direction: LayoutDirection,
    )

    private val entries = object : LruCache<Key, HighlightRenderer>(maxEntries.coerceAtLeast(1)) {
        override fun create(key: Key): HighlightRenderer = HighlightRenderer(ShapeProvider { key.shape })
        override fun entryRemoved(evicted: Boolean, key: Key?, oldValue: HighlightRenderer?, newValue: HighlightRenderer?) {
            if (evicted) oldValue?.clear()
        }
    }

    internal fun obtain(
        shape: Shape,
        size: Size,
        density: Float,
        fontScale: Float,
        direction: LayoutDirection,
    ): HighlightRenderer = entries.get(Key(shape, size, density, fontScale, direction))

    fun clear() {
        entries.evictAll()
    }
}

/**
 * Draws Glasmio's native SDF key/fill edge highlight over the composable's content without
 * requiring a backdrop capture layer. Pass a shared [cache] to reuse shaders and clip paths
 * across repeated surfaces of identical shape and size.
 */
fun Modifier.drawGlassHighlight(
    shape: Shape,
    highlight: Highlight = Highlight.Default,
    cache: GlassHighlightCache? = null,
): Modifier = if (cache != null) {
    drawWithCache {
        val renderer = cache.obtain(shape, size, density, fontScale, layoutDirection)
        onDrawWithContent {
            drawContent()
            with(renderer) { draw(highlight) }
        }
    }
} else {
    this then HighlightElement(ShapeProvider { shape }) { highlight }
}

internal data class HighlightElement(
    val shapeProvider: ShapeProvider,
    val highlight: () -> Highlight?,
) : ModifierNodeElement<HighlightNode>() {
    override fun create() = HighlightNode(shapeProvider, highlight)

    override fun update(node: HighlightNode) {
        node.renderer.shapeProvider = shapeProvider
        node.highlight = highlight
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassHighlight"
        properties["highlight"] = highlight
    }
}

internal class HighlightRenderer(var shapeProvider: ShapeProvider) {
    private val cache = RuntimeShaderCacheImpl()
    private val paint = Paint()
    private val path = Path()
    private var geometry: Geometry? = null
    private var style: HighlightStyle? = null
    private var shader: RuntimeShader? = null
    private var lastWidth = Float.NaN
    private var maxCornerRadius = 0f
    private var nativeBlender: NativeVibrantColorMatrixBlender? = null

    fun DrawScope.draw(effect: Highlight?) {
        if (effect == null || size.minDimension <= 0f || effect.alpha <= 0f || effect.width.value <= 0f) return
        val nextStyle = effect.style
        val matrix = nextStyle.nativeVibrantMatrix()
        // API 33–35 applies this transfer in the sampled post-tint material shader.
        // A foreground white overlay cannot reproduce destination-driven vibrancy.
        if (matrix != null && Build.VERSION.SDK_INT < 36) return
        val shape = shapeProvider.innerShape
        val nativeStyle = nextStyle is HighlightStyle.Default || nextStyle is HighlightStyle.Ambient
        val selfClippedSupercircle = nativeStyle && isRuntimeShaderSupported() &&
            (shape == ContinuousCapsule || (shape is ContinuousRoundedRectangle && shape.continuity == Continuity.Default))
        val nextGeometry = Geometry(shape, size, layoutDirection, density, fontScale)
        val changed = geometry != nextGeometry || style != nextStyle
        if (changed) {
            if (!selfClippedSupercircle) {
                path.rewind()
                when (val outline = shapeProvider.shape.createOutline(size, layoutDirection, this)) {
                    is Outline.Rectangle -> path.addRect(outline.rect)
                    is Outline.Rounded -> path.addRoundRect(outline.roundRect)
                    is Outline.Generic -> path.addPath(outline.path)
                }
            }
            maxCornerRadius = if (nativeStyle && shape !is LiquidContactShape) {
                val r = glassCornerRadii(shape, size, layoutDirection, this)
                maxOf(r[0], r[1], r[2], r[3])
            } else Float.POSITIVE_INFINITY
        }
        if (changed || shape is LiquidContactShape) {
            shader = with(nextStyle) { createShader(shape, cache) }
            paint.shader = if (isRuntimeShaderSupported()) shader?.asComposeShader() else null
            geometry = nextGeometry
            style = nextStyle
            lastWidth = Float.NaN
        }
        val width = effect.width.toPx()
        if (nativeStyle && shader != null && lastWidth != width) {
            shader!!.setFloatUniform("height", width)
            lastWidth = width
        }
        paint.nativePaint.xfermode = null
        paint.blendMode = nextStyle.blendMode
        if (matrix != null && Build.VERSION.SDK_INT >= 36) {
            if (!drawContext.canvas.nativeCanvas.isHardwareAccelerated) return
            val blender = nativeBlender ?: NativeVibrantColorMatrixBlender().also { nativeBlender = it }
            blender.prepare(matrix)
            paint.nativePaint.xfermode = blender.shader
        }
        val fallbackAlpha = if (shader == null && nativeStyle) 0.28f else nextStyle.color.alpha
        paint.alpha = (effect.alpha * fallbackAlpha).coerceIn(0f, 1f)
        val canvas = drawContext.canvas
        if (shader == null) {
            canvas.save()
            try {
                canvas.clipPath(path)
                paint.color = nextStyle.color.copy(alpha = 1f)
                paint.alpha = (effect.alpha * fallbackAlpha).coerceIn(0f, 1f)
                paint.style = PaintingStyle.Stroke
                paint.strokeWidth = width * 2f
                canvas.drawPath(path, paint)
            } finally {
                canvas.restore()
            }
            return
        }
        paint.style = PaintingStyle.Fill
        val drawPerimeter = {
            // Native key/fill highlight is strictly zero deeper than 8*width from the G2 boundary.
            // Drawing 4 disjoint perimeter strips avoids shading/dst-reading the empty interior.
            val band = ceil(width * 8f + 2f)
            val strip = if (maxCornerRadius.isFinite()) ceil(maxCornerRadius * 0.36f + band) else Float.POSITIVE_INFINITY
            if (nativeStyle && shape !is LiquidContactShape &&
                size.width > strip * 2f + 8f && size.height > strip * 2f + 8f
            ) {
                val w = size.width
                val h = size.height
                canvas.drawRect(0f, 0f, w, strip, paint)
                canvas.drawRect(0f, h - strip, w, h, paint)
                canvas.drawRect(0f, strip, strip, h - strip, paint)
                canvas.drawRect(w - strip, strip, w, h - strip, paint)
            } else {
                canvas.drawRect(0f, 0f, size.width, size.height, paint)
            }
        }
        if (selfClippedSupercircle) {
            // The native CASDF highlight shader already masks to the exact G2 continuous supercircle.
            // Avoiding canvas.clipPath prevents Ganesh CPU mask rasterization and texture uploads.
            drawPerimeter()
        } else {
            canvas.save()
            try {
                // Keep custom/non-continuous shapes exact even when the shader uses primitive SDF geometry.
                canvas.clipPath(path)
                drawPerimeter()
            } finally {
                canvas.restore()
            }
        }
    }

    fun clear() {
        cache.clear()
        paint.shader = null
        shader = null
        style = null
        geometry = null
        nativeBlender = null
    }

    private data class Geometry(
        val shape: Shape,
        val size: Size,
        val direction: LayoutDirection,
        val density: Float,
        val fontScale: Float,
    )
}

internal class HighlightNode(
    shapeProvider: ShapeProvider,
    var highlight: () -> Highlight?,
) : Modifier.Node(), DrawModifierNode {
    val renderer = HighlightRenderer(shapeProvider)

    override fun ContentDrawScope.draw() {
        drawContent()
        with(renderer) { draw(highlight()) }
    }

    override fun onDetach() {
        renderer.clear()
    }
}

/**
 * Creates a single-pass [Shader] that draws [bitmap] clipped to the exact iOS 27 G2 continuous
 * supercircle with antialiased SDF coverage and Glasmio's native vibrant key/fill edge highlight
 * fused directly over the sampled artwork pixels — eliminating separate path masks, CPU mask
 * uploads, and RuntimeXfermode framebuffer dst-read barriers on icons and static tiles.
 *
 * Returns null on pre-API-36 devices or unsupported highlight styles so callers can fall back to
 * the standard two-pass draw + [drawGlassHighlight].
 */
fun createFusedArtworkHighlightShader(
    bitmap: Bitmap,
    size: Size,
    cornerRadius: Float,
    density: Float,
    highlight: Highlight = Highlight.Default,
): Shader? {
    if (Build.VERSION.SDK_INT < 36 || !isRuntimeShaderSupported()) return null
    if (size.width <= 0f || size.height <= 0f || bitmap.width <= 0 || bitmap.height <= 0) return null
    val style = highlight.style
    val matrix = style.nativeVibrantMatrix() ?: return null
    val angle = (style as? HighlightStyle.Default)?.angle ?: 0f
    val falloff = (style as? HighlightStyle.Default)?.falloff ?: 1f
    val widthPx = highlight.width.value * density
    val alpha = (highlight.alpha * style.color.alpha).coerceIn(0f, 1f)
    if (widthPx <= 0f || !widthPx.isFinite() || alpha <= 0f || !alpha.isFinite()) return null
    return createFusedArtworkHighlightShaderApi36(
        bitmap = bitmap,
        size = size,
        cornerRadius = cornerRadius.coerceIn(0f, size.minDimension * 0.5f),
        widthPx = widthPx,
        angle = angle * (PI / 180.0).toFloat(),
        curvature = 0.75f * falloff.coerceAtLeast(0.01f),
        alpha = alpha,
        matrix = matrix,
    )
}

@RequiresApi(36)
private fun createFusedArtworkHighlightShaderApi36(
    bitmap: Bitmap,
    size: Size,
    cornerRadius: Float,
    widthPx: Float,
    angle: Float,
    curvature: Float,
    alpha: Float,
    matrix: NativeVibrantColorMatrix,
): Shader {
    val imageShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
        setLocalMatrix(Matrix().apply {
            setScale(size.width / bitmap.width, size.height / bitmap.height)
        })
    }
    return ShaderPrograms.create(FusedArtworkHighlightAgsl).apply {
        setInputShader("artwork", imageShader)
        setFloatUniform("size", size.width, size.height)
        setFloatUniform("cornerRadii", floatArrayOf(cornerRadius, cornerRadius, cornerRadius, cornerRadius))
        setFloatUniform("height", widthPx)
        setFloatUniform("angle", angle)
        setFloatUniform("curvature", curvature)
        setFloatUniform("highlightAlpha", alpha)
        matrix.configure(this::setFloatUniform)
    }
}

private const val FusedArtworkHighlightAgsl = GlassSdfShader + NativeGlassBoundaryField +
    NativeGlassEdgeFunctions + NativeCasdfHighlightMaskFunctions +
    GlassColorSpaceShaderFunctions + NativeVibrantColorMatrixFunctions + """
uniform shader artwork;
uniform float height;
uniform float angle;
uniform float curvature;
uniform float highlightAlpha;
half4 main(float2 p) {
    float3 field = glassBoundaryField(p);
    float coverage = nativeGlassShapeCoverage(field, 1.0);
    if (coverage <= 0.001) return half4(0.0);
    half4 dst = artwork.eval(p);
    float hMask = nativeCasdfHighlightCoverage(field.x, field.yz, height, angle, curvature, 1.0) * highlightAlpha;
    if (hMask <= 0.0001) return dst * half(coverage);
    float4 target = float4(dst);
    float3 nativeRgb = glassWorkingToNativeGamma(target.rgb / max(target.a, 0.000001));
    float4 sampled = float4(nativeRgb * target.a, target.a);
    float4 vibrant = nativeVibrantColorMatrixOver(float4(hMask), sampled, sampled);
    float3 working = glassNativeGammaToWorking(vibrant.rgb / max(vibrant.a, 0.000001));
    return half4(working * vibrant.a, vibrant.a) * half(coverage);
}
"""
