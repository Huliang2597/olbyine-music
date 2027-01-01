package io.github.neoruaa.glasmio.glass

import android.graphics.BlendMode
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.annotation.RestrictTo
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScope
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScopeImpl
import io.github.neoruaa.glasmio.glass.render.asAndroidRuntimeShader
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
import io.github.neoruaa.glasmio.glass.render.effects.blur
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp

/** Background treatment for scrolling top bars. Title motion and bottom bars are independent. */
enum class GlasmioTopBarEffect { ProgressiveBlur, UIKit }

val LocalGlasmioTopBarEffect = compositionLocalOf { GlasmioTopBarEffect.UIKit }

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
val GlasmioProgressiveBlurExtension = 34.dp

// One owner per header. A nested list and the stationary page can settle independently.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
class GlasmioHeaderOverscroll {
    private val sources = mutableStateMapOf<Any, Float>()
    val visible: Boolean get() = sources.isNotEmpty()

    val raisedPx: Float get() = sources.values.maxOrNull() ?: 0f

    fun update(source: Any, raisedPx: Float) {
        if (raisedPx > 0f) sources[source] = raisedPx else sources.remove(source)
    }
}

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
val LocalGlasmioHeaderOverscroll = compositionLocalOf<GlasmioHeaderOverscroll?> { null }

// Normalize a critically damped response to finish at the requested duration.
private val HeaderRevealEasing = Easing { fraction ->
    val end = 2.0 * PI
    val x = end * fraction
    ((1.0 - (1.0 + x) * exp(-x)) / (1.0 - (1.0 + end) * exp(-end))).toFloat()
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
fun rememberGlasmioHeaderReveal(visible: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (visible) 1f else 0f,
    animationSpec = tween(if (visible) 250 else 350, easing = HeaderRevealEasing),
    label = "GlasmioHeaderReveal",
)

/** A measured scaffold supplies its own bounds. Pages and sheets pass the occupied header height. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
fun GlasmioTopBarBackground(
    backdrop: Backdrop,
    modifier: Modifier,
    active: Boolean,
    progress: () -> Float,
    headerHeight: Dp = Dp.Unspecified,
    headerTop: Dp = 0.dp,
    backgroundColor: Color = LocalGlassColors.current.groupedBackground,
) {
    val film = LocalGlasmioTopBarEffect.current == GlasmioTopBarEffect.UIKit
    val usesBackdrop = LocalGlassAppearance.current.usesBackdrop
    val dark = LocalGlassColors.current.isDark
    val bounds = if (!headerHeight.isSpecified) modifier else {
        modifier.height(headerHeight + if (usesBackdrop && !film) GlasmioProgressiveBlurExtension else 0.dp)
    }
    if (usesBackdrop && !film) {
        Box(bounds.progressiveBlurBackdrop(backdrop, active = active, alpha = progress))
        return
    }
    val layer = bounds.graphicsLayer {
        alpha = progress().coerceIn(0f, 1f)
        clip = true
    }
    val edge = if (!film) layer else layer.drawWithContent {
        drawContent()
        drawRect(
            color = if (dark) Color.White else Color.Black,
            topLeft = Offset(0f, size.height - 1f),
            size = Size(size.width, 1f),
            alpha = .1f,
        )
    }
    Box(
        if (usesBackdrop) edge.drawPlainBackdrop(
            backdrop = if (active) backdrop else emptyBackdrop(),
            shape = { RectangleShape },
            samplingScale = { _, _ -> .5f },
            effects = { topBarFilmEffect(headerTop, dark) },
        ) else edge.background(backgroundColor.copy(alpha = 1f)),
    )
}

internal data class TopBarFilm(val radius: Float, val rampStart: Float)

// ScrollEdgeEffectView.v8 thinFilm(floating). All lengths are in effect texture pixels.
internal fun topBarFilm(height: Float, inset: Float, density: Float): TopBarFilm {
    val bar = (height - inset) / density
    val fraction = ((bar - 54f) / (98f - 54f)).coerceIn(0f, 1f)
    return TopBarFilm(
        radius = (2f + .5f * fraction) * density,
        rampStart = maxOf(inset, height - 64f * density).coerceAtMost(height),
    )
}

private fun BackdropEffectScope.topBarFilmEffect(headerTop: Dp, dark: Boolean) {
    if (size.isEmpty()) return
    val film = topBarFilm(size.height, headerTop.toPx(), density)
    if (isRuntimeShaderSupported() && this is BackdropEffectScopeImpl) {
        val fillRadius = 16.dp.toPx()
        val pyramid = cachedResource("Glasmio.TopBar.Pyramid") { NativeGlassMipPyramid(this) }
        // The keyline bounds the source. Clamp at that edge instead of sampling rows below it.
        val atlas = pyramid.atlas(
            source = null,
            sourceSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()),
            maxLod = nativeNavigationGlassLod(fillRadius),
            colorManaged = colorManagedNativeGlass,
            nativeGammaStorage = false,
            allowHardwareLinearSampling = supportsNativeGlassHardwareLinearSampling,
        )
        val key = "Glasmio.TopBar.Film.${atlas.samplingLayoutKey}.${atlas.colorManaged}"
        val program = cachedResource("$key.source") { atlas.samplingFunctions + TopBarFilmShader }
        val shader = obtainRuntimeShader(key, program).asAndroidRuntimeShader()
        atlas.configure(shader)
        // Resolve the atlas directly on the display grid. Upscaling a clipped half-size
        // layer can interpolate its first row with transparent pixels outside the layer.
        materialOutputSize = IntSize(ceil(fullSize.width).toInt(), ceil(fullSize.height).toInt())
        nativeMaterialCompleted = true
        shader.setFloatUniform("filmOutput", fullSize.width, fullSize.height, samplingScale)
        shader.setFloatUniform("filmRamp", film.rampStart, size.height)
        shader.setFloatUniform("filmRadii", film.radius, fillRadius)
        if (dark) shader.setFloatUniform("filmWeights", .6f, .4f, 0f)
        else shader.setFloatUniform("filmWeights", .4f, .6f, .25f)
        materializeNativeGlassAtlas(atlas)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        return
    }

    // Android 12 has no programmable RuntimeShader consumer.
    blur(film.radius)
    val detail = renderEffect?.asAndroidRenderEffect() ?: return
    val fill = RenderEffect.createBlurEffect(16.dp.toPx(), 16.dp.toPx(), Shader.TileMode.CLAMP)
    fun blend(base: RenderEffect, opacity: Float, mode: BlendMode): RenderEffect {
        val alpha = ColorMatrix().apply { setScale(1f, 1f, 1f, opacity) }
        val source = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(alpha), fill)
        return RenderEffect.createBlendModeEffect(base, source, mode)
    }
    val lighter = blend(detail, if (dark) .4f else .6f, BlendMode.LIGHTEN)
    val darker = blend(lighter, if (dark) .6f else .4f, BlendMode.DARKEN)
    val composite = if (dark) darker else blend(darker, .25f, BlendMode.SRC_OVER)
    val tone = ColorMatrix().apply {
        setSaturation(1.25f)
        val bias = .03f * 255f
        array[4] = bias
        array[9] = bias
        array[14] = bias
    }
    renderEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(tone), composite).asComposeRenderEffect()
}

internal const val TopBarFilmShader = """
uniform float3 filmOutput;
uniform float2 filmRamp;
uniform float2 filmRadii;
uniform float3 filmWeights;

// CAMediaTimingFunction.easeInEaseOut has control points (.42, 0) and (.58, 1).
float pocketMask(float y) {
    float x = clamp((y - filmRamp.x) / max(filmRamp.y - filmRamp.x, .001), 0.0, 1.0);
    float u = x;
    for (int i = 0; i < 3; ++i) {
        float dx = u * (1.26 + u * (-.78 + .52 * u)) - x;
        u -= dx / (1.26 + u * (-1.56 + 1.56 * u));
    }
    return 1.0 - .6 * u * u * (3.0 - 2.0 * u);
}

half4 main(float2 pixel) {
    if (pixel.x < 0.0 || pixel.y < 0.0 || pixel.x >= filmOutput.x || pixel.y >= filmOutput.y)
        return half4(0.0);
    float2 p = pixel * filmOutput.z;
    // The red mask varies detail LOD. The green fill mask is constant for thinFilm(floating).
    float lod = nativeGlassLod(filmRadii.x * pocketMask(p.y));
    float2 delta = float2(.25 * lod);
    float2 crossDelta = float2(delta.x, -delta.y);
    float4 detail = .25 * (nativeAtlasSample(p - delta, lod) + nativeAtlasSample(p + delta, lod)
        + nativeAtlasSample(p - crossDelta, lod) + nativeAtlasSample(p + crossDelta, lod));
    float fillLod = nativeGlassLod(filmRadii.y);
    float offset = .25 * fillLod;
    float4 fill = .5 * (nativeAtlasSample(p - offset, fillLod) + nativeAtlasSample(p + offset, fillLod));
    float3 color = detail.rgb / max(detail.a, .000001);
    float3 broad = fill.rgb / max(fill.a, .000001);
    color = filmWeights.x * min(color, broad) + filmWeights.y * max(color, broad);
    color = mix(color, broad, filmWeights.z);
    float luma = dot(color, float3(.2126, .7152, .0722));
    color = mix(float3(luma), color, 1.25) + .03;
    // CAFilterSDRNormalize with inputClamp = 1 and inputClampPreserveHue enabled.
    float peak = max(1.0, max(color.r, max(color.g, color.b)));
    color = clamp(color / peak, 0.0, 1.0);
    return half4(nativeAtlasEncode(float4(color * detail.a, detail.a)));
}
"""
