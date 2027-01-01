// Modified by Olbyine: reuse menu programs and unchanged highlight matrix uniforms.
package io.github.neoruaa.glasmio.glass

import android.os.Build
import androidx.annotation.RequiresApi
import android.graphics.RuntimeShader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScopeImpl
import io.github.neoruaa.glasmio.glass.render.highlight.NativeGlassEdgeFunctions
import io.github.neoruaa.glasmio.glass.render.highlight.NativeCasdfHighlightMaskFunctions
import io.github.neoruaa.glasmio.glass.render.highlight.NativeVibrantColorMatrix
import io.github.neoruaa.glasmio.glass.render.highlight.NativeVibrantColorMatrixFunctions
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max

/** Known native material metadata; custom paint callbacks keep their existing separate path. */
internal data class NativeGlassCompletion(
    val recipe: NavigationMaterialRecipe,
    val isDark: Boolean,
    val clearFraction: Float,
    val materialAlpha: Float = 1f,
    val edgeAlpha: Float = 1f,
    val shadow: NativeNavigationShadowProfile? = null,
    val shadowAlpha: Float = 1f,
    val sourceRecipe: NavigationMaterialRecipe? = null,
    val sourceAlpha: Float = 0f,
    val idleColor: Color = Color.Transparent,
    val overlayColor: Color = Color.Transparent,
    val outputSize: Size? = null,
    val outputDensity: Float? = null,
    val textureScale: Float? = null,
    val highlightAlpha: Float = 0f,
    val highlightAngle: Float = 0f,
    val sourceShadow: NativeGlassSourceShadow? = null,
    val darkFraction: Float = if (isDark) 1f else 0f,
    val pressGlow: NativeGlassPressGlow? = null,
    val specializeMenuTint: Boolean = false,
    val outputAlpha: Float = 1f,
)

/** A present capability keeps its shader topology even when no member is pressed. */
internal data class NativeGlassPressGlow(val sample: SampledPressHighlight?)

/** Recipe structure stays active even when an animation temporarily gives it zero opacity. */
internal data class NativeGlassCompletionTopology(
    val hasSourceRecipe: Boolean,
    val hasTargetAppearance: Boolean,
    val hasSourceAppearance: Boolean,
    val hasSourceShadow: Boolean = true,
    val hasTargetFills: Boolean = true,
    val hasSourceFills: Boolean = true,
    val hasPressGlow: Boolean = false,
    val hasTargetTintMatrix: Boolean = true,
    val hasSourceTintMatrix: Boolean = true,
    val hasShadow: Boolean = true,
) {
    val needsRoundedField: Boolean
        get() = hasPressGlow || (hasSourceShadow && hasShadow)

    val cacheKey: Int
        get() = (if (hasSourceRecipe) 4 else 0) or (if (hasTargetAppearance) 2 else 0) or
            (if (hasSourceAppearance) 1 else 0) or (if (hasSourceShadow) 8 else 0) or
            (if (hasTargetFills) 16 else 0) or (if (hasSourceFills) 32 else 0) or
            (if (hasPressGlow) 64 else 0) or (if (hasTargetTintMatrix) 128 else 0) or
            (if (hasSourceTintMatrix) 256 else 0) or (if (hasShadow) 512 else 0)
}

internal fun NavigationMaterialRecipe.hasTintMatrix(): Boolean =
    tintMatrix != null || appearanceAlternate?.tintMatrix != null

internal fun NativeGlassCompletion.programTopology(): NativeGlassCompletionTopology =
    NativeGlassCompletionTopology(
        hasSourceRecipe = sourceRecipe != null,
        hasTargetAppearance = recipe.appearanceAlternate != null,
        hasSourceAppearance = sourceRecipe?.appearanceAlternate != null,
        hasSourceShadow = sourceShadow != null,
        hasTargetFills = recipe.hasFillLayers(),
        hasSourceFills = sourceRecipe?.hasFillLayers() == true,
        hasPressGlow = pressGlow != null,
        hasTargetTintMatrix = recipe.hasTintMatrix(),
        hasSourceTintMatrix = sourceRecipe?.hasTintMatrix() == true,
        hasShadow = shadow != null || sourceShadow != null,
    )

internal data class NativeGlassSourceShadow(
    val profile: NativeNavigationShadowProfile,
    val bounds: Rect,
    val radii: Offset,
    val alpha: Float,
)

private const val AppearanceUniformCache = "Glasmio.NativeCompletion.Appearance"

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun configureNativeGlassCompletion(
    shader: RuntimeShader,
    completion: NativeGlassCompletion,
    scope: BackdropEffectScopeImpl,
    textureOrigin: Offset,
    setOutputAlpha: Boolean = false,
    reuseAppearanceEndpoints: Boolean = false,
    sharedShadow: Boolean = false,
) {
    val scale = completion.textureScale ?: scope.samplingScale
    val density = completion.outputDensity ?: scope.sourceDensity.density
    val output = completion.outputSize ?: scope.fullSize.takeIf { it.width.isFinite() }
        ?: Size(scope.size.width / scale, scope.size.height / scale)
    val clear = completion.clearFraction.coerceIn(0f, 1f)
    val shadow = completion.shadow
    val shadowRadius = max(shadow?.radius ?: 0f, completion.sourceShadow?.profile?.radius ?: 0f)
    val tintGuard = if (completion.recipe.hasTintMatrix() || completion.sourceRecipe?.hasTintMatrix() == true)
        10f * density + 1.5f else 0f
    val guard = ceil(max(max(.5333333333333333f * density + 1f, tintGuard),
        navigationShadowSupport(shadowRadius, density)))
    val outputOrigin = Offset(guard, guard)
    val outputSize = IntSize(ceil(output.width + guard * 2f).toInt(), ceil(output.height + guard * 2f).toInt())
    scope.materialOutputOrigin = outputOrigin
    scope.materialOutputSize = outputSize
    scope.nativeMaterialCompleted = true
    shader.setFloatUniform("nativeOutputOrigin", outputOrigin.x, outputOrigin.y)
    shader.setFloatUniform("nativeOutputSize", output.width, output.height)
    shader.setFloatUniform("nativeOutputScale", scale)
    shader.setFloatUniform("nativeOutputDensity", density)
    shader.setFloatUniform("nativeTextureOrigin", textureOrigin.x, textureOrigin.y)
    shader.setFloatUniform("nativeClearFraction", clear)
    shader.setFloatUniform("nativeEdgeAlpha", completion.edgeAlpha.coerceIn(0f, 1f))
    if (setOutputAlpha) shader.setFloatUniform("nativeOutputAlpha", completion.outputAlpha.coerceIn(0f, 1f))
    shader.setFloatUniform("nativeTopHighlight", completion.highlightAlpha, completion.highlightAngle)
    val highlightClear = if (completion.recipe.tint != null) 0f else if (completion.sourceRecipe?.tint != null)
        clear * (1f - completion.sourceAlpha.coerceIn(0f, 1f)) else clear
    val highlight = scope.cachedResource("Glasmio.NativeCompletion.Highlight") {
        NativeVibrantColorMatrix.HighlightInterpolation()
    }
    if (setOutputAlpha && reuseAppearanceEndpoints && scope.nativeGlassHardwareRendering) {
        // Only the dedicated menu completion builder owns this matrix. Alpha, angle,
        // geometry and the current backdrop remain independent of these six uniforms.
        scope.cachedResource("Glasmio.NativeCompletion.menuHighlight") { MenuUniformBinding<Int>() }
            .bind(shader, scope.runtimeShaderRevision, highlightClear.toRawBits()) {
                highlight.configure(highlightClear, shader::setFloatUniform)
            }
    } else {
        if (setOutputAlpha) scope.removeCachedResource("Glasmio.NativeCompletion.menuHighlight")
        highlight.configure(highlightClear, shader::setFloatUniform)
    }
    shader.setFloatUniform("nativeKeyThreshold", navigationGlassKeyThreshold(completion.darkFraction, clear, scope.nativeGlassHeadroom))
    val sourceShadow = completion.sourceShadow
    if (sharedShadow || shadow != null || sourceShadow != null) {
        shader.setFloatUniform("nativeShadow", shadow?.radius?.times(density) ?: 0f,
            (shadow?.opacity ?: 0f) * completion.shadowAlpha.coerceIn(0f, 1f), 8f * density, .3f)
        if (sourceShadow != null) {
            shader.setFloatUniform("nativeSourceShadow", sourceShadow.profile.radius * density,
                sourceShadow.profile.opacity * sourceShadow.alpha, 8f * density, .3f)
            val sourceBounds = sourceShadow.bounds
            shader.setFloatUniform("nativeSourceShadowBounds", sourceBounds.center.x, sourceBounds.center.y,
                sourceBounds.width * .5f, sourceBounds.height * .5f)
            shader.setFloatUniform("nativeSourceShadowRadii", sourceShadow.radii.x, sourceShadow.radii.y)
        }
    }
    fun color(name: String, value: Color) = shader.setFloatUniform(name, value.red, value.green, value.blue, value.alpha)
    color("nativeIdleColor", completion.idleColor)
    color("nativeOverlayColor", completion.overlayColor)
    val minimumDimension = output.minDimension / density
    // Each retained program has a fixed recipe topology. Upload only endpoints it can read.
    val recipe = completion.recipe.forMinimumDimension(minimumDimension)
    if (reuseAppearanceEndpoints && completion.sourceRecipe == null &&
        !recipe.hasFillLayers() && !recipe.hasTintMatrix()
    ) {
        scope.cachedResource(AppearanceUniformCache, ::NativeAppearanceUniforms).update(
            shader, scope.runtimeShaderRevision, recipe, completion.materialAlpha,
            set = shader::setFloatUniform,
            setScalar = shader::setFloatUniform,
        )
    } else {
        scope.removeCachedResource(AppearanceUniformCache)
        updateCompletionUniforms(recipe, completion.materialAlpha, shader::setFloatUniform)
    }
    completion.sourceRecipe?.let { source ->
        updateCompletionUniforms(source, completion.sourceAlpha) { name, value -> shader.setFloatUniform("source_$name", value) }
    }
    completion.pressGlow?.let { glow ->
        val sample = glow.sample
        val bounds = sample?.bounds ?: Rect.Zero
        val press = sample?.highlight
        val position = press?.position ?: Offset.Zero
        configureNativePressGlow(shader,
            progress = if (bounds.isEmpty) 0f else press?.glowProgress ?: 0f,
            position = bounds.topLeft + Offset(bounds.width * position.x, bounds.height * position.y),
            bounds = bounds, density = density, clampPosition = true, horizontalRadius = null,
            isDark = completion.isDark, tint = null, clear = false,
            dissipationProgress = press?.dissipationProgress ?: 0f,
            boundsHighlight = sample?.boundsHighlight ?: false,
            roundBounds = sample?.roundBounds == true,
            washCapsule = sample?.washCapsule,
        )
    }
}

private fun updateCompletionUniforms(
    recipe: NavigationMaterialRecipe,
    opacity: Float,
    set: (String, FloatArray) -> Unit,
) {
    if (recipe.appearanceAlternate == null) updateNavigationMaterialEndpointUniforms(recipe, opacity, set)
    else updateNavigationMaterialUniforms(recipe, opacity, set)
}

internal class NativeAppearanceUniforms {
    private var shader: Any? = null
    private var revision = 0
    private var primary: NavigationMaterialRecipe? = null
    private var secondary: NavigationMaterialRecipe? = null

    fun update(
        shader: Any,
        revision: Int,
        recipe: NavigationMaterialRecipe,
        opacity: Float,
        set: (String, FloatArray) -> Unit,
        setScalar: (String, Float) -> Unit,
    ) {
        val alternate = recipe.appearanceAlternate
        if (this.shader === shader && this.revision == revision && recipe.matchesPlainUniforms(primary) &&
            (alternate?.matchesPlainUniforms(secondary) ?: (secondary == null))
        ) {
            val alpha = opacity.coerceIn(0f, 1f)
            setScalar("materialOpacity", alpha)
            if (alternate != null) {
                setScalar("materialAppearanceMix", recipe.darkFraction)
                setScalar("appearance_materialOpacity", alpha)
            }
            return
        }
        updateCompletionUniforms(recipe, opacity, set)
        this.shader = shader
        this.revision = revision
        primary = recipe
        secondary = alternate
    }

    private fun NavigationMaterialRecipe.matchesPlainUniforms(other: NavigationMaterialRecipe?): Boolean =
        other != null && nativeFace == other.nativeFace && saturation.toRawBits() == other.saturation.toRawBits() &&
            black.toRawBits() == other.black.toRawBits() && white.toRawBits() == other.white.toRawBits() &&
            faceFill == other.faceFill && luminanceRollOff.toRawBits() == other.luminanceRollOff.toRawBits() &&
            overlay == other.overlay
}

/** CPU uniform builder interpolates the angle before cos; its default maximum headroom is 1.2. */
internal fun navigationGlassKeyThreshold(isDark: Boolean, clear: Float, headroom: Float, maximumHeadroom: Float = 1.2f): Float {
    val progress = if (maximumHeadroom > 1f) ((minOf(headroom.takeIf { it.isFinite() } ?: 1f, maximumHeadroom) - 1f)
        .coerceAtLeast(0f) / (maximumHeadroom - 1f)) else 1f
    val regular = if (isDark) 1.3089969389957472f else
        1.8500490071139892f + (1.6755160819145563f - 1.8500490071139892f) * progress
    return cos(regular + (1.3089969389957472f - regular) * clear.coerceIn(0f, 1f))
}

internal fun navigationGlassKeyThreshold(darkFraction: Float, clear: Float, headroom: Float, maximumHeadroom: Float = 1.2f): Float {
    val fraction = darkFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    if (fraction == 0f) return navigationGlassKeyThreshold(false, clear, headroom, maximumHeadroom)
    if (fraction == 1f) return navigationGlassKeyThreshold(true, clear, headroom, maximumHeadroom)
    val progress = if (maximumHeadroom > 1f) ((minOf(headroom.takeIf { it.isFinite() } ?: 1f, maximumHeadroom) - 1f)
        .coerceAtLeast(0f) / (maximumHeadroom - 1f)) else 1f
    val light = 1.8500490071139892f + (1.6755160819145563f - 1.8500490071139892f) * progress
    val regular = light + (1.3089969389957472f - light) * fraction
    return cos(regular + (1.3089969389957472f - regular) * clear.coerceIn(0f, 1f))
}

/**
 * AIR glass_background_all_lpf coverage, stroke_mode, ring and backdrop-relative completion.
 * Geometry is evaluated on the final device raster; only texture addresses use capture scale.
 */
private val NativeGlassCompletionShaderPrefix = NativeGlassEdgeFunctions + NativeCasdfHighlightMaskFunctions +
    NativeVibrantColorMatrixFunctions + """
uniform float2 nativeOutputOrigin;
uniform float2 nativeOutputSize;
uniform float nativeOutputScale;
uniform float nativeOutputDensity;
uniform float2 nativeTextureOrigin;
uniform float nativeClearFraction;
uniform float nativeEdgeAlpha;
uniform float nativeKeyThreshold;
uniform float2 nativeTopHighlight;
uniform float4 nativeIdleColor;
uniform float4 nativeOverlayColor;
float nativeCompletionHighlightMask(float3 field) {
    if (nativeTopHighlight.x <= 0.0 || -field.x >= 8.0 * nativeOutputDensity + 1.0) return 0.0;
    return nativeCasdfHighlightCoverage(field.x, field.yz, nativeOutputDensity, nativeTopHighlight.y,
        .75, navigationGlassHighlightStrength(field.yz)) * nativeTopHighlight.x;
}
"""

private const val NativeGlassCompletionShadowUniforms = """
uniform float4 nativeShadow;
"""

private const val NativeGlassCompletionSourceShadowUniforms = """
uniform float4 nativeSourceShadow;
uniform float4 nativeSourceShadowBounds;
uniform float2 nativeSourceShadowRadii;
"""

private const val NativeGlassCompletionTintMask = """
float nativeCompletionTintMask(float3 field) {
    float aa = clamp(abs(field.y) + abs(field.z), .0001, 1.0);
    // Captured CASDF fill offset is negative: the mask retains the exterior half-point strip.
    float mask = clamp(.5 - (field.x - .5333333333333333 * nativeOutputDensity) / aa, 0.0, 1.0);
    if (field.x <= 0.0 || mask <= 0.0) return mask;
    // Native ramp stops [-1,0,10] keep their first two white stops. Only the exterior
    // [0,10] interval uses the captured cubic Bezier easing before the DestIn fill.
    float x = clamp(field.x / (10.0 * nativeOutputDensity), 0.0, 1.0);
    float t = x;
    // The captured x curve has derivative >= .6429 throughout [0,1].
    for (int i = 0; i < 4; i++) {
        float s = 1.0 - t;
        float q = 3.0 * s * s * t * .60938 + 3.0 * s * t * t * .47124 + t * t * t;
        float derivative = 3.0 * s * s * .60938 + 6.0 * s * t * (.47124 - .60938)
            + 3.0 * t * t * (1.0 - .47124);
        t = clamp(t - (q - x) / derivative, 0.0, 1.0);
    }
    float s = 1.0 - t;
    float eased = 3.0 * s * s * t * .00663 + 3.0 * s * t * t * .99115 + t * t * t;
    return mask * (1.0 - eased);
}
"""

private const val NativeGlassCompletionShaderBodyPrefix = """
float4 nativeCompletionAppearance(float4 filtered, float3 original, float4 shadowResult,
    float coverage, float key, float ring, float tintMask, float highlightMask,
    bool targetAlternate, bool sourceAlternate) {
    float4 covered = float4(0.0);
    float3 originalFace = float3(0.0);
    for (int fc = 0; fc < 2; ++fc) {
        float4 faceResult = nativeCompletionFaceForAppearance(fc == 0 ? filtered : float4(original, 1.0),
            targetAlternate, sourceAlternate);
        if (fc == 0) {
            faceResult.rgb = mix(faceResult.rgb, nativeIdleColor.rgb, nativeIdleColor.a);
            faceResult.a = nativeIdleColor.a + faceResult.a * (1.0 - nativeIdleColor.a);
            faceResult.rgb = mix(faceResult.rgb, nativeOverlayColor.rgb, nativeOverlayColor.a);
            faceResult.a = nativeOverlayColor.a + faceResult.a * (1.0 - nativeOverlayColor.a);
            covered = mix(shadowResult, faceResult, coverage);
            covered.rgb *= 1.0 - ring;
            covered.a = covered.a * (1.0 - ring) + ring;
            if (!(key > .000001 && covered.a < 1.0)) break;
        } else {
            originalFace = faceResult.rgb;
        }
    }
    float4 completed = nativeGlassBackgroundCompletion(covered, original, originalFace, key, 1.0, -.3);
    // The tint layer sees the actual reconstructed backdrop, not signed relative RGB.
    completed = nativeCompletionTint(nativeCompletionTint(completed, original, tintMask, coverage, true, sourceAlternate),
        original, tintMask, coverage, false, targetAlternate);
    if (highlightMask > 0.0) {
        float4 actual = float4(completed.rgb + (1.0 - completed.a) * original, 1.0);
        float4 light = nativeVibrantColorMatrix(float4(0.0, 0.0, 0.0, highlightMask), actual);
        completed = light + completed * (1.0 - light.a);
    }
    return completed;
}
half4 main(float2 coordinate) {
"""

private const val NativeGlassCompletionShaderBodyPrefixWithoutShadow = """
float4 nativeCompletionAppearance(float4 filtered, float3 original,
    float coverage, float key, float ring, float tintMask, float highlightMask,
    bool targetAlternate, bool sourceAlternate) {
    float4 covered = float4(0.0);
    float3 originalFace = float3(0.0);
    for (int fc = 0; fc < 2; ++fc) {
        float4 faceResult = nativeCompletionFaceForAppearance(fc == 0 ? filtered : float4(original, 1.0),
            targetAlternate, sourceAlternate);
        if (fc == 0) {
            faceResult.rgb = mix(faceResult.rgb, nativeIdleColor.rgb, nativeIdleColor.a);
            faceResult.a = nativeIdleColor.a + faceResult.a * (1.0 - nativeIdleColor.a);
            faceResult.rgb = mix(faceResult.rgb, nativeOverlayColor.rgb, nativeOverlayColor.a);
            faceResult.a = nativeOverlayColor.a + faceResult.a * (1.0 - nativeOverlayColor.a);
            covered = faceResult * coverage;
            covered.rgb *= 1.0 - ring;
            covered.a = covered.a * (1.0 - ring) + ring;
            if (!(key > .000001 && covered.a < 1.0)) break;
        } else {
            originalFace = faceResult.rgb;
        }
    }
    float4 completed = nativeGlassBackgroundCompletion(covered, original, originalFace, key, 1.0, -.3);
    // The tint layer sees the actual reconstructed backdrop, not signed relative RGB.
    completed = nativeCompletionTint(nativeCompletionTint(completed, original, tintMask, coverage, true, sourceAlternate),
        original, tintMask, coverage, false, targetAlternate);
    if (highlightMask > 0.0) {
        float4 actual = float4(completed.rgb + (1.0 - completed.a) * original, 1.0);
        float4 light = nativeVibrantColorMatrix(float4(0.0, 0.0, 0.0, highlightMask), actual);
        completed = light + completed * (1.0 - light.a);
    }
    return completed;
}
half4 main(float2 coordinate) {
"""

private const val NativeGlassCompletionShapeWithShadow = """    if (coordinate.x < 0.0 || coordinate.y < 0.0 ||
        coordinate.x >= nativeOutputSize.x + nativeOutputOrigin.x * 2.0 ||
        coordinate.y >= nativeOutputSize.y + nativeOutputOrigin.y * 2.0) return half4(0.0);
    float2 p = coordinate - nativeOutputOrigin;
    float3 rawShapeField = navigationGlassShapeField(p * nativeOutputScale);
    float3 field = float3(rawShapeField.x / nativeOutputScale, rawShapeField.yz);
    float coverage = nativeGlassShapeCoverage(field, 1.0);
    float key = coverage < 1.0 && nativeEdgeAlpha > 0.0
        ? nativeGlassStrokeKeyFill(field, nativeOutputDensity, 1.0, nativeKeyThreshold) * nativeEdgeAlpha : 0.0;
    bool needsRing = coverage > 0.0 && nativeClearFraction < 1.0 && nativeEdgeAlpha > 0.0 &&
        field.x >= -36.0 * nativeOutputDensity;
    bool needsShadow = nativeShadow.x > 0.0 && nativeShadow.y > 0.0;
    float ring = 0.0, shadow = 0.0;
    if (needsRing || needsShadow) {
        // configureNativeGlassCompletion uses the native eight-point offset for both passes.
        float2 shiftedPoint = (p - float2(0.0, nativeShadow.z)) * nativeOutputScale;
        float2 distances = navigationGlassOffsetDistances(shiftedPoint, needsRing, needsShadow) / nativeOutputScale;
        if (needsRing) ring = nativeGlassRingCoverage(distances.x, coverage, nativeOutputDensity, nativeClearFraction) * nativeEdgeAlpha;
        if (needsShadow) shadow = nativeGaussianTail(distances.y / nativeShadow.x) * nativeShadow.y;
    }
"""

private const val NativeGlassCompletionShapeWithShadowUnified = """    if (coordinate.x < 0.0 || coordinate.y < 0.0 ||
        coordinate.x >= nativeOutputSize.x + nativeOutputOrigin.x * 2.0 ||
        coordinate.y >= nativeOutputSize.y + nativeOutputOrigin.y * 2.0) return half4(0.0);
    float2 p = coordinate - nativeOutputOrigin;
    float3 rawShapeField = float3(0.0);
    float3 field = float3(0.0);
    float coverage = 0.0;
    float key = 0.0;
    float ring = 0.0, shadow = 0.0;
    bool needsRing = false, needsShadow = false;
    // Single navigationGlassShapeField call site keeps the SDF tree from being inlined twice.
    for (int sp = 0; sp < 2; ++sp) {
        float2 query = (sp == 0 ? p : p - float2(0.0, nativeShadow.z)) * nativeOutputScale;
        float3 sampled = navigationGlassShapeField(query);
        if (sp == 0) {
            rawShapeField = sampled;
            field = float3(rawShapeField.x / nativeOutputScale, rawShapeField.yz);
            coverage = nativeGlassShapeCoverage(field, 1.0);
            key = coverage < 1.0 && nativeEdgeAlpha > 0.0
                ? nativeGlassStrokeKeyFill(field, nativeOutputDensity, 1.0, nativeKeyThreshold) * nativeEdgeAlpha : 0.0;
            needsRing = coverage > 0.0 && nativeClearFraction < 1.0 && nativeEdgeAlpha > 0.0 &&
                field.x >= -36.0 * nativeOutputDensity;
            needsShadow = nativeShadow.x > 0.0 && nativeShadow.y > 0.0;
            if (!needsRing && !needsShadow) break;
        } else {
            float dist = sampled.x / nativeOutputScale;
            if (needsRing) ring = nativeGlassRingCoverage(dist, coverage, nativeOutputDensity, nativeClearFraction) * nativeEdgeAlpha;
            if (needsShadow) shadow = nativeGaussianTail(dist / nativeShadow.x) * nativeShadow.y;
        }
    }
"""

private const val NativeGlassCompletionShapeWithoutShadow = """    if (coordinate.x < 0.0 || coordinate.y < 0.0 ||
        coordinate.x >= nativeOutputSize.x + nativeOutputOrigin.x * 2.0 ||
        coordinate.y >= nativeOutputSize.y + nativeOutputOrigin.y * 2.0) return half4(0.0);
    float2 p = coordinate - nativeOutputOrigin;
    float3 rawShapeField = float3(0.0);
    float3 field = float3(0.0);
    float coverage = 0.0;
    float key = 0.0;
    float ring = 0.0;
    // Single navigationGlassShapeField call site keeps the SDF tree from being inlined twice.
    for (int sp = 0; sp < 2; ++sp) {
        float2 query = (sp == 0 ? p : p - float2(0.0, 8.0 * nativeOutputDensity)) * nativeOutputScale;
        float3 sampled = navigationGlassShapeField(query);
        if (sp == 0) {
            rawShapeField = sampled;
            field = float3(rawShapeField.x / nativeOutputScale, rawShapeField.yz);
            coverage = nativeGlassShapeCoverage(field, 1.0);
            key = coverage < 1.0 && nativeEdgeAlpha > 0.0
                ? nativeGlassStrokeKeyFill(field, nativeOutputDensity, 1.0, nativeKeyThreshold) * nativeEdgeAlpha : 0.0;
            bool needsRing = coverage > 0.0 && nativeClearFraction < 1.0 && nativeEdgeAlpha > 0.0 &&
                field.x >= -36.0 * nativeOutputDensity;
            if (!needsRing) break;
        } else {
            ring = nativeGlassRingCoverage(sampled.x / nativeOutputScale, coverage, nativeOutputDensity, nativeClearFraction) * nativeEdgeAlpha;
        }
    }
"""

private const val NativeGlassCompletionSharedOpticalMainPrefix = """    bool opticalOnly = nativeOutputScale < 0.0;
    if (opticalOnly) {
        if (nativeOpticalTarget.x + nativeOpticalTarget.y > 0.0) {
            if (coordinate.x >= 0.0 && coordinate.y >= 0.0 &&
                coordinate.x < nativeOutputSize.x && coordinate.y < nativeOutputSize.y)
                return content.eval(nativeOutputOrigin + coordinate);
            coordinate -= nativeOpticalTarget;
        }
        if (coordinate.x < 0.0 || coordinate.y < 0.0 || coordinate.x >= nativeOutputSize.x
            || coordinate.y >= nativeOutputSize.y) return half4(0.0);
        coordinate += nativeOutputOrigin;
    } else if (coordinate.x < 0.0 || coordinate.y < 0.0 ||
        coordinate.x >= nativeOutputSize.x + nativeOutputOrigin.x * 2.0 ||
        coordinate.y >= nativeOutputSize.y + nativeOutputOrigin.y * 2.0) return half4(0.0);
    float2 p = coordinate - nativeOutputOrigin;
    float3 rawShapeField = float3(0.0);
    float3 field = float3(0.0);
    float coverage = 0.0;
    float key = 0.0;
    float ring = 0.0, shadow = 0.0;
    bool needsRing = false;
    bool needsShadow = nativeShadow.x > 0.0 && nativeShadow.y > 0.0;
    // Single navigationGlassShapeField call site shared by optical-only and completion modes.
    for (int sp = 0; sp < 2; ++sp) {
        float2 query = opticalOnly ? (coordinate - captureOrigin)
            : (sp == 0 ? p : p - float2(0.0, 8.0 * nativeOutputDensity)) * nativeOutputScale;
        float3 sampled = navigationGlassShapeField(query);
        if (sp == 0) {
            rawShapeField = sampled;
            if (opticalOnly) break;
            field = float3(rawShapeField.x / nativeOutputScale, rawShapeField.yz);
            coverage = nativeGlassShapeCoverage(field, 1.0);
            key = coverage < 1.0 && nativeEdgeAlpha > 0.0
                ? nativeGlassStrokeKeyFill(field, nativeOutputDensity, 1.0, nativeKeyThreshold) * nativeEdgeAlpha : 0.0;
            needsRing = coverage > 0.0 && nativeClearFraction < 1.0 && nativeEdgeAlpha > 0.0 &&
                field.x >= -36.0 * nativeOutputDensity;
            if (!needsRing && !needsShadow) break;
        } else {
            float dist = sampled.x / nativeOutputScale;
            if (needsRing) ring = nativeGlassRingCoverage(dist, coverage, nativeOutputDensity, nativeClearFraction) * nativeEdgeAlpha;
            if (needsShadow) shadow = nativeGaussianTail(dist / nativeShadow.x) * nativeShadow.y;
        }
    }
    if (!opticalOnly && coverage <= 0.0 && key <= .000001 && shadow <= .000001 && ring <= .000001) return half4(0.0);
    float2 samplePoint = opticalOnly ? coordinate : nativeTextureOrigin + p * nativeOutputScale;
    float4 filtered = float4(0.0);
    if (opticalOnly || coverage > 0.0) filtered = """

private const val NativeGlassCompletionSharedOpticalArguments = """(samplePoint,
        navigationGlassOpticalFieldFromShape(opticalOnly ? (coordinate - captureOrigin) : p * nativeOutputScale, rawShapeField));
    float4 originalRaw = float4(0.0);
    float4 completed = filtered;
    if (!opticalOnly) {
        float tintMask = hasTint > .5 && coverage < 1.0 ? nativeCompletionTintMask(field) : 1.0;
        float highlightMask = nativeCompletionHighlightMask(field);
        float3 original = float3(0.0);
        if (coverage != 1.0 || filtered.a != 1.0 || shadow != 0.0 || highlightMask > 0.0 || key > .000001) {
            originalRaw = nativeAtlasBilinear(samplePoint, 0);
"""
private const val NativeGlassCompletionSharedOpticalResult = """
        completed = nativeCompletionAppearance(filtered, original, shadowResult,
            coverage, key, ring, tintMask, highlightMask, false, false);
    }
    return half4(nativeAtlasEncodeRelative(completed, originalRaw));
}
"""

private const val NativeGlassCompletionSourceShadowBlock = """
    if (nativeSourceShadow.x > 0.0 && nativeSourceShadow.y > 0.0) {
        float d = nativeGlassRoundedField(p - nativeSourceShadowBounds.xy - float2(0.0, nativeSourceShadow.z),
            nativeSourceShadowBounds.zw, nativeSourceShadowRadii, .5).x;
        float sourceShadow = nativeGaussianTail(d / nativeSourceShadow.x) * nativeSourceShadow.y;
        shadow = sourceShadow + shadow * (1.0 - sourceShadow);
    }
"""

private const val NativeGlassCompletionShaderBodySuffixWithShadow = """
    if (coverage <= 0.0 && key <= .000001 && shadow <= .000001 && ring <= .000001) return half4(0.0);
    float2 samplePoint = nativeTextureOrigin + p * nativeOutputScale;
    float4 filtered = float4(0.0);
    if (coverage > 0.0) filtered = """

private const val NativeGlassCompletionShaderBodySuffixWithoutShadow = """
    if (coverage <= 0.0 && key <= .000001 && ring <= .000001) return half4(0.0);
    float2 samplePoint = nativeTextureOrigin + p * nativeOutputScale;
    float4 filtered = float4(0.0);
    if (coverage > 0.0) filtered = """

private const val NativeGlassCompletionFilteredArguments = """(samplePoint,
        navigationGlassOpticalFieldFromShape(p * nativeOutputScale, rawShapeField));
"""

private const val NativeGlassCompletionAfterTintMask = """
    float highlightMask = nativeCompletionHighlightMask(field);
    float4 originalRaw = float4(0.0);
    float3 original = float3(0.0);
    // With a live shadow, even mix(shadowResult, faceResult, 1) can round against its RGB.
    if (coverage != 1.0 || filtered.a != 1.0 || shadow != 0.0 || highlightMask > 0.0 || key > .000001) {
        originalRaw = """

private const val NativeGlassCompletionAfterTintMaskWithoutShadow = """
    float highlightMask = nativeCompletionHighlightMask(field);
    float4 originalRaw = float4(0.0);
    float3 original = float3(0.0);
    if (coverage != 1.0 || filtered.a != 1.0 || highlightMask > 0.0 || key > .000001) {
        originalRaw = """

private const val NativeGlassCompletionOriginalWithShadow = """
        original = nativeAtlasFlush(originalRaw.rgb / max(originalRaw.a, .000001));
    }
    if (coverage <= 0.0) filtered = float4(original, 1.0);
    float4 shadowResult = float4(original * (1.0 - nativeShadow.w) * shadow, shadow);
    if (originalRaw.a < 1.0) {
        // A caller may deliberately provide no captured backdrop (emptyBackdrop). Keep
        // its traditional black-fill shadow instead of interpreting missing color as an
        // opaque black capture. This is a portable input adapter, not a native chooser.
        float capturedAlpha = clamp(originalRaw.a, 0.0, 1.0);
        shadowResult = float4(originalRaw.rgb * (1.0 - nativeShadow.w) * shadow,
            (nativeShadow.w + (1.0 - nativeShadow.w) * capturedAlpha) * shadow);
    }
"""
private const val NativeGlassCompletionOriginalSuffixWithShadow = ";" + NativeGlassCompletionOriginalWithShadow

private const val NativeGlassCompletionOriginalSuffixWithoutShadow = """;
        original = nativeAtlasFlush(originalRaw.rgb / max(originalRaw.a, .000001));
    }
    if (coverage <= 0.0) filtered = float4(original, 1.0);
"""

private const val NativeGlassCompletionShaderSuffix = """
    return half4(nativeAtlasEncodeRelative(completed, originalRaw));
}
"""

private const val NativeGlassCompletionShaderSuffixWithAlpha = """
    return half4(nativeAtlasEncodeRelative(completed, originalRaw)) * half(nativeOutputAlpha);
}
"""

private const val NativeGlassCompletionPostMatrixUniforms = """
uniform float4 nativePostRow0;
uniform float4 nativePostRow1;
uniform float4 nativePostRow2;
uniform float4 nativePostRow3;
uniform float4 nativePostBias;
"""

private const val NativeGlassCompletionShaderSuffixWithPostMatrix = """
    float4 encoded = nativeAtlasEncodeRelative(completed, originalRaw);
    float pa = encoded.a;
    float3 unpremul = pa > .000001 ? encoded.rgb / pa : float3(0.0);
    float4 u = float4(unpremul, pa);
    float4 mapped = clamp(float4(
        dot(nativePostRow0, u),
        dot(nativePostRow1, u),
        dot(nativePostRow2, u),
        dot(nativePostRow3, u)
    ) + nativePostBias, 0.0, 1.0);
    return half4(mapped.rgb * mapped.a, mapped.a);
}
"""

/** Preserve the transparent capture's transfer; only the foreground delta receives coverage. */
private const val NativeGlassCompletionPressGlowSuffix = """
    float4 encoded = float4(half4(nativeAtlasEncodeRelative(completed, originalRaw)));
    if (coverage > 0.0 && (pressOpacity.x > 0.0 || pressOpacity.y > 0.0)) {
        half2 mask = half2(pressOpacity.x * nativePressBigMask(p), pressOpacity.y * nativePressShadow(p));
        if (mask.x > 0.0 || mask.y > 0.0) {
            half4 target = half4(glassWorkingToNativeGammaPremul(encoded));
            half4 glowing = nativeApplyPressGlow(target, float(mask.x), float(mask.y), pressDodgeGain);
            float4 working = float4(half4(glassNativeGammaToWorkingPremul(float4(glowing))));
            encoded += coverage * (working - encoded);
        }
    }
    return half4(encoded);
}
"""

private const val NativeGlassCompletionPressGlowSuffixWithAlpha = """
    float4 encoded = float4(half4(nativeAtlasEncodeRelative(completed, originalRaw)));
    if (coverage > 0.0 && (pressOpacity.x > 0.0 || pressOpacity.y > 0.0)) {
        half2 mask = half2(pressOpacity.x * nativePressBigMask(p), pressOpacity.y * nativePressShadow(p));
        if (mask.x > 0.0 || mask.y > 0.0) {
            half4 target = half4(glassWorkingToNativeGammaPremul(encoded));
            half4 glowing = nativeApplyPressGlow(target, float(mask.x), float(mask.y), pressDodgeGain);
            float4 working = float4(half4(glassNativeGammaToWorkingPremul(float4(glowing))));
            encoded += coverage * (working - encoded);
        }
    }
    return half4(encoded) * half(nativeOutputAlpha);
}
"""

/** An overlay-only endpoint uses the shape coverage directly. The exterior tint ramp belongs to a matrix. */
private fun nativeCompletionTintExpression(prefix: String, hasMatrix: Boolean, hasAppearance: Boolean): String {
    val alternate = if (hasAppearance) "alternate" else "false"
    if (hasMatrix) return "${prefix}navigationMaterialTintForAppearance(destination, original, mask, coverage, $alternate)"
    fun endpoint(name: String): String = if (hasAppearance) {
        "(alternate ? ${prefix}appearance_$name : $prefix$name)"
    } else "$prefix$name"
    return "nativeCompletionOverlay(destination, coverage, ${endpoint("overlay")}, ${endpoint("materialOpacity")})"
}

/** Assemble only material recipes that can contribute to this program. */
internal fun nativeGlassCompletionShader(topology: NativeGlassCompletionTopology,
    opticalStage: String = "",
    retainedPair: Boolean = false,
    twoRateSample: Boolean = false,
    customShadowDistance: Boolean = true,
    menuTransition: Boolean = false,
    postColorMatrix: Boolean = false,
): String {
    val sourceFace = if (topology.hasSourceRecipe) {
        val face = if (topology.hasSourceAppearance) "source_navigationMaterialFaceRawForAppearance(sampled, sourceAlternate)"
            else "source_endpoint_navigationMaterialFaceRaw(sampled)"
        "if (source_materialOpacity > 0.0) result = mix(sampled, $face, source_materialOpacity);"
    } else ""
    val targetFace = if (topology.hasTargetAppearance)
        "navigationMaterialFaceRawForAppearance(result, targetAlternate)" else "endpoint_navigationMaterialFaceRaw(result)"
    val sourceTint = if (topology.hasSourceRecipe) {
        nativeCompletionTintExpression("source_", topology.hasSourceTintMatrix, topology.hasSourceAppearance)
    } else {
        // The original zero-opacity source performs this over, including its signed-zero behavior.
        "float4(0.0) + destination * 1.0"
    }
    val targetTint = nativeCompletionTintExpression("", topology.hasTargetTintMatrix, topology.hasTargetAppearance)
    val needsTintMask = topology.hasTargetTintMatrix || (topology.hasSourceRecipe && topology.hasSourceTintMatrix)
    val hasShadow = topology.hasShadow
    val sourceFunctions = if (topology.hasSourceRecipe) navigationMaterialSourceShaderFunctions(
        topology.hasSourceFills,
        hasAppearance = topology.hasSourceAppearance,
        hasTint = topology.hasSourceTintMatrix,
    ) else ""
    val appearanceCallSuffix = if (hasShadow) {
        "filtered, original, shadowResult,\n        coverage, key, ring, tintMask, highlightMask"
    } else {
        "filtered, original,\n        coverage, key, ring, tintMask, highlightMask"
    }
    val header = navigationMaterialNativeShaderFunctions(
        topology.hasTargetFills,
        hasAppearance = topology.hasTargetAppearance,
        hasTint = topology.hasTargetTintMatrix,
    ) + sourceFunctions + NativeGlassCompletionShaderPrefix +
        (if (menuTransition) "uniform float nativeOutputAlpha;\n" else "") +
        (if (postColorMatrix) NativeGlassCompletionPostMatrixUniforms else "") +
        (if (hasShadow) NativeGlassCompletionShadowUniforms else "") +
        (if (hasShadow && topology.hasSourceShadow) NativeGlassCompletionSourceShadowUniforms else "") +
        (if (topology.hasPressGlow) NativePressGlowApplyFunctions + NativePressGlowMaskFunctions else "") + """
float4 nativeCompletionFaceForAppearance(float4 sampled, bool targetAlternate, bool sourceAlternate) {
    float4 result = sampled;
    $sourceFace
    if (materialOpacity > 0.0) result = mix(result, $targetFace, materialOpacity);
    return result;
}
float4 nativeCompletionOverlay(float4 destination, float coverage, float4 overlayColor, float opacity) {
    float alpha = coverage * overlayColor.a * opacity;
    return float4(overlayColor.rgb * alpha, alpha) + destination * (1.0 - alpha);
}
float4 nativeCompletionTint(float4 destination, float3 original, float mask, float coverage, bool source, bool alternate) {
    return source ? $sourceTint
        : $targetTint;
}
""" + (if (needsTintMask) NativeGlassCompletionTintMask else "") +
        (if (hasShadow) NativeGlassCompletionShaderBodyPrefix else NativeGlassCompletionShaderBodyPrefixWithoutShadow)
    if (retainedPair) {
        return "uniform float2 nativeOpticalTarget;\n" + header + NativeGlassCompletionSharedOpticalMainPrefix + "nativeStoredOrOptical" +
            NativeGlassCompletionSharedOpticalArguments + NativeGlassCompletionOriginalWithShadow +
            NativeGlassCompletionSharedOpticalResult
    }
    val shapeWithShadow = if (customShadowDistance) NativeGlassCompletionShapeWithShadow
        else NativeGlassCompletionShapeWithShadowUnified
    return header +
        opticalStage +
        (if (hasShadow) shapeWithShadow else NativeGlassCompletionShapeWithoutShadow) +
        (if (hasShadow && topology.hasSourceShadow) NativeGlassCompletionSourceShadowBlock else "") +
        (if (hasShadow) NativeGlassCompletionShaderBodySuffixWithShadow else NativeGlassCompletionShaderBodySuffixWithoutShadow) +
        (if (twoRateSample) "nativeTwoRateFiltered(samplePoint);\n"
         else (if (menuTransition) "nativeMenuFiltered" else "nativeAtlasFiltered") +
            NativeGlassCompletionFilteredArguments) + (if (needsTintMask)
            "    float tintMask = coverage == 1.0 ? 1.0 : nativeCompletionTintMask(field);\n"
        else "    float tintMask = 0.0;\n") +
        (if (hasShadow) NativeGlassCompletionAfterTintMask else NativeGlassCompletionAfterTintMaskWithoutShadow) +
        (if (twoRateSample) "nativeTwoRateOriginal(samplePoint)"
         else "nativeAtlasBilinear(samplePoint, 0)") +
        (if (hasShadow) NativeGlassCompletionOriginalSuffixWithShadow else NativeGlassCompletionOriginalSuffixWithoutShadow) +
        buildString {
        val hasTargetApp = topology.hasTargetAppearance
        val hasSourceApp = topology.hasSourceRecipe && topology.hasSourceAppearance
        when {
            !hasTargetApp && !hasSourceApp -> append("""
    float4 completed = nativeCompletionAppearance($appearanceCallSuffix, false, false);
""")
            hasTargetApp && !hasSourceApp -> append("""
    float targetMix = materialOpacity > 0.0 ? materialAppearanceMix : 0.0;
    float4 completed = float4(0.0);
    for (int ap = 0; ap < 2; ++ap) {
        float4 res = nativeCompletionAppearance($appearanceCallSuffix, ap == 1, false);
        if (ap == 0) {
            completed = res;
            if (targetMix <= 0.0) break;
        } else {
            completed = mix(completed, res, targetMix);
        }
    }
""")
            !hasTargetApp && hasSourceApp -> append("""
    float sourceMix = source_materialOpacity > 0.0 ? source_materialAppearanceMix : 0.0;
    float4 completed = float4(0.0);
    for (int ap = 0; ap < 2; ++ap) {
        float4 res = nativeCompletionAppearance($appearanceCallSuffix, false, ap == 1);
        if (ap == 0) {
            completed = res;
            if (sourceMix <= 0.0) break;
        } else {
            completed = mix(completed, res, sourceMix);
        }
    }
""")
            else -> append("""
    float targetMix = materialOpacity > 0.0 ? materialAppearanceMix : 0.0;
    float sourceMix = source_materialOpacity > 0.0 ? source_materialAppearanceMix : 0.0;
    float4 completed = float4(0.0);
    float4 altSource = float4(0.0);
    for (int ap = 0; ap < 4; ++ap) {
        if (ap == 1 && targetMix <= 0.0) continue;
        if (ap == 2 && sourceMix <= 0.0) break;
        if (ap == 3 && targetMix <= 0.0) break;
        float4 res = nativeCompletionAppearance($appearanceCallSuffix, ap == 1 || ap == 3, ap >= 2);
        if (ap == 0) completed = res;
        else if (ap == 1) completed = mix(completed, res, targetMix);
        else if (ap == 2) altSource = res;
        else altSource = mix(altSource, res, targetMix);
    }
    if (sourceMix > 0.0) completed = mix(completed, altSource, sourceMix);
""")
        }
    } + if (topology.hasPressGlow) {
        if (menuTransition) NativeGlassCompletionPressGlowSuffixWithAlpha else NativeGlassCompletionPressGlowSuffix
    } else {
        when {
            menuTransition -> NativeGlassCompletionShaderSuffixWithAlpha
            postColorMatrix -> NativeGlassCompletionShaderSuffixWithPostMatrix
            else -> NativeGlassCompletionShaderSuffix
        }
    }
}

/** Full graph retained for callers without known recipe structure. */
internal val NativeGlassCompletionShader: String by lazy {
    nativeGlassCompletionShader(NativeGlassCompletionTopology(true, true, true, hasSourceShadow = true))
}
