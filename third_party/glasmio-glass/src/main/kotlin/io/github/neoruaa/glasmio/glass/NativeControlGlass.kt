// Modified by Olbyine: reuse the two liquid menu material programs across independent menu lifetimes.
package io.github.neoruaa.glasmio.glass

import android.graphics.BlendMode
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScope
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScopeImpl
import io.github.neoruaa.glasmio.glass.render.GlassColorSpaceShaderFunctions
import io.github.neoruaa.glasmio.glass.render.LiquidMenuMaterialPool
import io.github.neoruaa.glasmio.glass.render.asAndroidRuntimeShader
import io.github.neoruaa.glasmio.glass.render.effects.blur
import io.github.neoruaa.glasmio.glass.render.effects.colorFilter
import io.github.neoruaa.glasmio.glass.render.effects.lens
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import io.github.neoruaa.glasmio.glass.render.nativeGlassNeedsColorManagement
import io.github.neoruaa.glasmio.glass.render.internal.FilterOutputInset
import io.github.neoruaa.glasmio.glass.render.optics.glassCornerRadii
import io.github.neoruaa.glasmio.glass.render.optics.NativeGlassRefractionFunctions
import io.github.neoruaa.glasmio.glass.render.optics.NativeGlassSpectralFunctions
import io.github.neoruaa.glasmio.glass.render.optics.CustomGlassChromaticFunctions
import java.util.LinkedHashMap
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max

/**
 * Native face and coverage for an existing control's explicit optical recipe. The optical
 * lambda retains its own blur, track transform, lens and press physics. Its filtered sample
 * and the untouched source occupy separate GPU regions so completion always sees raw L0.
 */
fun BackdropEffectScope.nativeControlGlass(
    isDark: Boolean,
    materialAlpha: Float,
    idleColor: Color = Color.Transparent,
    overlayColor: Color = Color.Transparent,
    material: NavigationGlassMaterial? = null,
    optics: BackdropEffectScope.() -> Unit,
) = nativeControlGlassImpl(isDark, materialAlpha, idleColor, overlayColor, material, optics = optics)

/**
 * Single-pass fused control glass combining Gaussian blur, inward SDF lens refraction, native
 * coverage/edge completion, and optional post-completion [postColorMatrix] directly on a single
 * captured source texture — eliminating intermediate blur, lens, region-pack, BlendMode.PLUS, and
 * color-filter render passes while preserving exact optical output.
 *
 * Falls back cleanly to multi-pass [nativeControlGlassImpl] when [blurRadius] exceeds the
 * single-pass 4x4 hardware-bilinear Gaussian exactness envelope or hardware linear sampling is
 * unavailable.
 */
fun BackdropEffectScope.nativeFusedControlGlass(
    isDark: Boolean,
    materialAlpha: Float = 1f,
    blurRadius: Float = 0f,
    lensHeight: Float = 0f,
    lensAmount: Float = 0f,
    material: NavigationGlassMaterial? = null,
    postColorMatrix: ColorMatrix? = null,
    idleColor: Color = Color.Transparent,
    overlayColor: Color = Color.Transparent,
) {
    val storage = this as? BackdropEffectScopeImpl
    val clampedBlur = blurRadius.takeIf { it.isFinite() && it > 0f } ?: 0f
    // Android RenderEffect.createBlurEffect converts radius -> Skia sigma via 0.57735 * r + 0.5.
    val sigma = if (clampedBlur > 0f) 0.57735f * clampedBlur + 0.5f else 0f
    val hasLens = lensHeight.isFinite() && lensAmount.isFinite() &&
        lensHeight > 0f && lensAmount > 0f && size.minDimension > 0f
    if (storage == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        !isRuntimeShaderSupported() ||
        !storage.nativeGlassHardwareRendering || !storage.supportsNativeGlassHardwareLinearSampling ||
        renderEffect != null ||
        sigma > 1.45f
    ) {
        val fallbackPadding = maxOf(ceil(sigma * 3.5f), if (hasLens) lensAmount else 0f, 4f)
        nativeControlGlassImpl(
            isDark = isDark,
            materialAlpha = materialAlpha,
            idleColor = idleColor,
            overlayColor = overlayColor,
            material = material,
            sourcePadding = fallbackPadding,
        ) {
            if (clampedBlur > 0f) blur(clampedBlur)
            if (hasLens) lens(lensHeight, lensAmount)
        }
        if (postColorMatrix != null) colorFilter(ColorFilter.colorMatrix(postColorMatrix))
        return
    }
    applyFusedControlGlass(
        storage = storage,
        isDark = isDark,
        materialAlpha = materialAlpha,
        sigma = sigma,
        hasLens = hasLens,
        lensHeight = lensHeight,
        lensAmount = lensAmount,
        material = material,
        postColorMatrix = postColorMatrix,
        idleColor = idleColor,
        overlayColor = overlayColor,
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun BackdropEffectScope.applyFusedControlGlass(
    storage: BackdropEffectScopeImpl,
    isDark: Boolean,
    materialAlpha: Float,
    sigma: Float,
    hasLens: Boolean,
    lensHeight: Float,
    lensAmount: Float,
    material: NavigationGlassMaterial?,
    postColorMatrix: ColorMatrix?,
    idleColor: Color,
    overlayColor: Color,
) {

    val blurMode = when {
        sigma <= 0f -> 0
        sigma <= 0.85f -> 1 // 3x3 hardware-bilinear Gaussian (9 taps, max step error <= 0.25/255)
        else -> 2           // 4x4 hardware-bilinear Gaussian (16 taps, max step error <= 0.74/255 at 520dpi)
    }
    var blurP0 = 0f
    var blurP1 = 0f
    var blurP2 = 0f
    var blurP3 = 0f
    val blurPad: Float
    when (blurMode) {
        0 -> blurPad = 2f
        1 -> {
            val inv2s2 = 0.5 / (sigma.toDouble() * sigma.toDouble())
            val w0 = 1.0
            val w1 = exp(-1.0 * inv2s2)
            val w2 = exp(-4.0 * inv2s2)
            val w12 = w1 + w2
            val d = (1.0 * w1 + 2.0 * w2) / w12
            val norm = w0 + 2.0 * w12
            blurP0 = d.toFloat()
            blurP1 = (w0 / norm).toFloat()
            blurP2 = (w12 / norm).toFloat()
            blurPad = ceil(d.toFloat() + 1.5f)
        }
        else -> {
            val inv2s2 = 0.5 / (sigma.toDouble() * sigma.toDouble())
            val w0h = 0.5
            val w1 = exp(-1.0 * inv2s2)
            val w2 = exp(-4.0 * inv2s2)
            val w3 = exp(-9.0 * inv2s2)
            val a1 = w0h + w1
            val d1 = w1 / a1
            val a2 = w2 + w3
            val d2 = (2.0 * w2 + 3.0 * w3) / a2
            val norm = 2.0 * (a1 + a2)
            blurP0 = d1.toFloat()
            blurP1 = (a1 / norm).toFloat()
            blurP2 = d2.toFloat()
            blurP3 = (a2 / norm).toFloat()
            blurPad = ceil(d2.toFloat() + 1.5f)
        }
    }
    val lensOverflow = if (hasLens) (lensAmount - size.minDimension).coerceAtLeast(0f) else 0f
    val requiredPad = maxOf(blurPad + lensOverflow, 4f)
    padding = max(padding, requiredPad)

    val base = IntSize(
        ceil(size.width + padding * 2f).toInt().coerceAtLeast(1),
        ceil(size.height + padding * 2f).toInt().coerceAtLeast(1),
    )
    val resolvedCompletion = NativeGlassCompletion(
        recipe = NavigationMaterialRecipe.resolve(isDark, material),
        isDark = isDark,
        clearFraction = if (material == NavigationGlassMaterial.Clear) 1f else 0f,
        materialAlpha = materialAlpha,
        edgeAlpha = materialAlpha,
        idleColor = idleColor,
        overlayColor = overlayColor,
    )
    val topology = resolvedCompletion.programTopology()
    val hasPostMatrix = postColorMatrix != null
    val colorManaged = storage.colorManagedNativeGlass
    val shaderKey = "Glasmio.NativeControl.fused.$colorManaged.$blurMode.$hasLens.$hasPostMatrix.${topology.cacheKey}"
    val sources = storage.cachedResource("Glasmio.NativeControl.fused.sources") {
        mutableMapOf<String, String>()
    }
    val source = sources.getOrPut(shaderKey) {
        buildFusedControlGlassShader(
            colorManaged = colorManaged,
            blurMode = blurMode,
            hasLens = hasLens,
            hasPostMatrix = hasPostMatrix,
            topology = topology,
        )
    }
    val shader = obtainRuntimeShader(shaderKey, source).asAndroidRuntimeShader()
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("cornerRadii", glassCornerRadii(shape, size, layoutDirection, this))
    shader.setFloatUniform("nativeFusedBaseSize", base.width.toFloat(), base.height.toFloat())
    if (hasLens) {
        shader.setFloatUniform("nativeFusedLens", lensHeight, lensAmount, 1f / lensHeight.coerceAtLeast(0.001f))
    }
    if (blurMode != 0) {
        shader.setFloatUniform("nativeFusedBlur", blurP0, blurP1, blurP2, blurP3)
    }
    if (postColorMatrix != null) {
        val m = postColorMatrix.values
        shader.setFloatUniform("nativePostRow0", m[0], m[1], m[2], m[3])
        shader.setFloatUniform("nativePostRow1", m[5], m[6], m[7], m[8])
        shader.setFloatUniform("nativePostRow2", m[10], m[11], m[12], m[13])
        shader.setFloatUniform("nativePostRow3", m[15], m[16], m[17], m[18])
        shader.setFloatUniform("nativePostBias", m[4] / 255f, m[9] / 255f, m[14] / 255f, m[19] / 255f)
    }
    storage.effectTextureSize = base
    storage.materializedMipAtlas = null
    storage.materializedInputEffects = emptyList()
    configureNativeGlassCompletion(shader, resolvedCompletion, storage, Offset(padding, padding))
    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}

private fun buildFusedControlGlassShader(
    colorManaged: Boolean,
    blurMode: Int,
    hasLens: Boolean,
    hasPostMatrix: Boolean,
    topology: NativeGlassCompletionTopology,
): String {
    val lensStep = if (hasLens) {
        """
    if (field.x <= 0.0 && -field.x < nativeFusedLens.x) {
        p += field.yz * nativeGlassDisplacement(field.x, nativeFusedLens.z, -nativeFusedLens.y);
    }
"""
    } else ""
    val blurBody = when (blurMode) {
        0 -> "    float4 sampled = nativeAtlasDecode(nativeFusedSample(p));\n"
        1 -> """
    float d = nativeFusedBlur.x;
    float w0 = nativeFusedBlur.y;
    float w1 = nativeFusedBlur.z;
    float4 r0 = nativeFusedSample(p + float2(-d, -d)) * w1 + nativeFusedSample(p + float2(0.0, -d)) * w0 + nativeFusedSample(p + float2(d, -d)) * w1;
    float4 r1 = nativeFusedSample(p + float2(-d, 0.0)) * w1 + nativeFusedSample(p) * w0 + nativeFusedSample(p + float2(d, 0.0)) * w1;
    float4 r2 = nativeFusedSample(p + float2(-d, d)) * w1 + nativeFusedSample(p + float2(0.0, d)) * w0 + nativeFusedSample(p + float2(d, d)) * w1;
    float4 sampled = nativeAtlasDecode(r0 * w1 + r1 * w0 + r2 * w1);
"""
        else -> """
    float d1 = nativeFusedBlur.x;
    float w1 = nativeFusedBlur.y;
    float d2 = nativeFusedBlur.z;
    float w2 = nativeFusedBlur.w;
    float4 r0 = (nativeFusedSample(p + float2(-d2, -d2)) + nativeFusedSample(p + float2(d2, -d2))) * w2
              + (nativeFusedSample(p + float2(-d1, -d2)) + nativeFusedSample(p + float2(d1, -d2))) * w1;
    float4 r1 = (nativeFusedSample(p + float2(-d2, -d1)) + nativeFusedSample(p + float2(d2, -d1))) * w2
              + (nativeFusedSample(p + float2(-d1, -d1)) + nativeFusedSample(p + float2(d1, -d1))) * w1;
    float4 r2 = (nativeFusedSample(p + float2(-d2, d1)) + nativeFusedSample(p + float2(d2, d1))) * w2
              + (nativeFusedSample(p + float2(-d1, d1)) + nativeFusedSample(p + float2(d1, d1))) * w1;
    float4 r3 = (nativeFusedSample(p + float2(-d2, d2)) + nativeFusedSample(p + float2(d2, d2))) * w2
              + (nativeFusedSample(p + float2(-d1, d2)) + nativeFusedSample(p + float2(d1, d2))) * w1;
    float4 sampled = nativeAtlasDecode((r0 + r3) * w2 + (r1 + r2) * w1);
"""
    }
    return nativeGlassCompletionFieldFunctions(NativeDefaultFieldShader, topology.needsRoundedField) +
        nativeGlassAtlasColorFunctions(colorManaged) +
        (if (hasLens) NativeGlassRefractionFunctions else "") +
        NativeControlFlushFunctions +
        """
uniform shader content;
uniform float2 nativeFusedBaseSize;
""" +
        (if (hasLens) "uniform float3 nativeFusedLens;\n" else "") +
        (if (blurMode != 0) "uniform float4 nativeFusedBlur;\n" else "") +
        """
float4 nativeFusedSample(float2 c) {
    return float4(content.eval(clamp(c, float2(0.5), nativeFusedBaseSize - float2(0.5))));
}
float4 nativeAtlasBilinear(float2 coordinate, int level) {
    return nativeAtlasDecode(nativeFusedSample(coordinate));
}
float4 nativeAtlasFiltered(float2 coordinate, float3 field) {
    float2 p = coordinate;
$lensStep$blurBody    return float4(nativeAtlasFlush(sampled.rgb / max(sampled.a, .000001)), sampled.a);
}
""" +
        nativeGlassCompletionShader(
            topology = topology,
            customShadowDistance = false,
            postColorMatrix = hasPostMatrix,
        )
}

internal fun BackdropEffectScope.nativeControlGlassImpl(
    isDark: Boolean,
    materialAlpha: Float,
    idleColor: Color = Color.Transparent,
    overlayColor: Color = Color.Transparent,
    material: NavigationGlassMaterial? = null,
    completion: NativeGlassCompletion? = null,
    field: NativeGlassFilterField? = null,
    sourcePadding: Float = 24.dp.toPx(),
    optics: BackdropEffectScope.() -> Unit,
) {
    val storage = this as? BackdropEffectScopeImpl
    if (storage == null || !isRuntimeShaderSupported()) { optics(); return }
    // Existing controls use an explicit blur no larger than 8 pt and an inward lens.
    // Reserve its Gaussian source support before the lambda binds its capture origin.
    padding = max(padding, sourcePadding)
    val raw = renderEffect?.asAndroidRenderEffect()
    optics()
    val filtered = renderEffect?.asAndroidRenderEffect()
    val base = IntSize(ceil(size.width + padding * 2f).toInt().coerceAtLeast(1),
        ceil(size.height + padding * 2f).toInt().coerceAtLeast(1))
    fun region(name: String, source: RenderEffect?, y: Float): RenderEffect {
        val shader = obtainRuntimeShader("Glasmio.NativeControl.pack.$name", NativeControlRegionShader).asAndroidRuntimeShader()
        shader.setFloatUniform("regionSize", base.width.toFloat(), base.height.toFloat())
        shader.setFloatUniform("regionOffset", 0f, y)
        val mask = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return source?.let { RenderEffect.createChainEffect(mask, it) } ?: mask
    }
    val producer = RenderEffect.createBlendModeEffect(region("raw", raw, 0f),
        region("filtered", filtered, base.height.toFloat()), BlendMode.PLUS)
    completeNativeFilteredGlass(base, producer, isDark, material, materialAlpha, idleColor, overlayColor,
        field = field, completion = completion)
}

/** Owned SDR menu optics over an already materialized native A plane, in effect pixels. */
internal data class NativeMenuTransitionRefraction(
    val sampleExtent: IntSize,
    val drawingBounds: Rect,
    val center: Offset,
    val halfSize: Size,
    val height: Float,
    val amount: Float,
    val hasSecondary: Boolean,
) {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun configure(shader: android.graphics.RuntimeShader) {
        shader.setFloatUniform("transitionSampleExtent", sampleExtent.width.toFloat(), sampleExtent.height.toFloat())
        shader.setFloatUniform("transitionDrawingBounds", drawingBounds.left, drawingBounds.top, drawingBounds.right, drawingBounds.bottom)
        shader.setFloatUniform("transitionCenter", center.x, center.y)
        shader.setFloatUniform("transitionHalfSize", halfSize.width, halfSize.height)
        shader.setFloatUniform("transitionLens", height, amount)
        shader.setFloatUniform("transitionHasSecondary", if (hasSecondary) 1f else 0f)
    }
}

private data class NativeControlCompletionSourceKey(
    val functions: String,
    val colorManaged: Boolean,
    val filteredIsNativeRaw: Boolean,
    val topology: NativeGlassCompletionTopology,
    val samplingLayoutKey: String,
)

/** Raw and explicitly filtered regions have identical grids, rather than native mip dimensions. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun BackdropEffectScope.completeNativeFilteredGlass(
    base: IntSize,
    producer: RenderEffect?,
    isDark: Boolean,
    material: NavigationGlassMaterial?,
    alpha: Float,
    idleColor: Color = Color.Transparent,
    overlayColor: Color = Color.Transparent,
    origin: Offset = Offset(padding, padding),
    field: NativeGlassFilterField? = null,
    completion: NativeGlassCompletion? = null,
    filteredIsNativeRaw: Boolean = false,
    opticalRect: IntRect = IntRect(0, base.height, base.width, base.height * 2),
    storageSize: IntSize = IntSize(base.width, base.height * 2),
): RenderEffect {
    val storage = this as BackdropEffectScopeImpl
    val resolvedCompletion = completion ?: NativeGlassCompletion(NavigationMaterialRecipe.resolve(isDark, material), isDark,
        if (material == NavigationGlassMaterial.Clear) 1f else 0f,
        materialAlpha = alpha, edgeAlpha = alpha,
        idleColor = idleColor, overlayColor = overlayColor)
    val topology = resolvedCompletion.programTopology()
    val atlas = NativeGlassMipAtlas(base, storageSize, listOf(
        IntRect(0, 0, base.width, base.height), opticalRect),
        producer, storage.colorManagedNativeGlass,
        allowHardwareLinearSampling = storage.supportsNativeGlassHardwareLinearSampling)
    val retainedPair = Build.VERSION.SDK_INT >= 36 && storage.supportsRetainedOpticalStage &&
        storage.supportsNativeGlassHardwareLinearSampling && !atlas.nativeGammaStorage && filteredIsNativeRaw &&
        field == null && topology == OrdinaryAtlasCompletion
    val functions = field?.shaderFunctions ?: NativeDefaultFieldShader
    val sources = storage.cachedResource("Glasmio.NativeControl.complete.sources") {
        object : LinkedHashMap<NativeControlCompletionSourceKey, String>(8, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<NativeControlCompletionSourceKey, String>?): Boolean =
                size > 8
        }
    }
    val source = if (retainedPair) {
        if (atlas.colorManaged) NativeRetainedCompletionProgramManaged else NativeRetainedCompletionProgram
    } else sources.getOrPut(
        NativeControlCompletionSourceKey(functions, atlas.colorManaged, filteredIsNativeRaw, topology,
        samplingLayoutKey = atlas.samplingLayoutKey)) {
        nativeGlassCompletionFieldFunctions(functions, topology.needsRoundedField) +
            atlas.samplingFunctions +
            (if (!atlas.colorManaged && !atlas.nativeGammaStorage && topology.hasPressGlow) GlassColorSpaceShaderFunctions else "") +
            (if (filteredIsNativeRaw) NativeControlFilteredRawFunctions else NativeControlFilteredFunctions) +
            nativeGlassCompletionShader(topology,
                customShadowDistance = functions.contains("navigationGlassShadowDistance("))
    }
    val shader = obtainRuntimeShader("Glasmio.NativeControl.complete.${atlas.colorManaged}.$filteredIsNativeRaw.$retainedPair.${topology.cacheKey}.layout=${atlas.samplingLayoutKey}.${functions.hashCode()}",
        source).asAndroidRuntimeShader()
    atlas.configure(shader)
    if (retainedPair) shader.setFloatUniform("nativeAtlasLastLevel", -1f)
    if (field == null) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("cornerRadii", glassCornerRadii(shape, size, layoutDirection, this))
    } else field.configure(shader)
    storage.materializeNativeGlassAtlas(atlas)
    configureNativeGlassCompletion(shader, resolvedCompletion, storage, origin, sharedShadow = retainedPair)
    return RenderEffect.createRuntimeShaderEffect(shader, "content").also { renderEffect = it.asComposeRenderEffect() }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun BackdropEffectScopeImpl.pairedMenuShader(
    field: String,
    topology: NativeGlassCompletionTopology,
): RuntimeShader {
    val key = "Glasmio.NativeControl.pairedMenu.$colorManagedNativeGlass.${topology.cacheKey}.${field.hashCode()}"
    val sources = cachedResource("Glasmio.NativeControl.pairedMenu.sources") {
        mutableMapOf<NativeControlCompletionSourceKey, String>()
    }
    val source = sources.getOrPut(NativeControlCompletionSourceKey(
        field, colorManagedNativeGlass, filteredIsNativeRaw = true, topology, "mip",
    )) {
        val sampling = if (colorManagedNativeGlass) nativeRegularHardwareManagedSampling else nativeRegularHardwareSdrSampling
        nativeGlassCompletionFieldFunctions(field, topology.needsRoundedField) + sampling +
            NativeAtlasMaterialFunctions + NativeMenuTransitionSampling +
            nativeGlassCompletionShader(topology,
                opticalStage = "    coordinate -= float2($FilterOutputInset.0);\n" + NativeAtlasOpticalStage,
                menuTransition = true)
    }
    return obtainRuntimeShader(key, source).asAndroidRuntimeShader()
}

// Both the prewarmer and the live renderer call these same source builders. The sampler
// contains the exact atlas layout, filtering and color-space functions. Only immutable
// source text survives a scope here, never the geometry, effects or texture bindings.
private data class MenuProgramKey(
    val sampling: String,
    val completion: NativeGlassCompletionTopology?,
    val glowColorSpace: Boolean = false,
)

private val menuProgramSources = object : LinkedHashMap<MenuProgramKey, String>(12, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MenuProgramKey, String>?) = size > 12
}

private inline fun menuProgram(key: MenuProgramKey, build: () -> String): String {
    synchronized(menuProgramSources) { menuProgramSources[key]?.let { return it } }
    val result = build()
    return synchronized(menuProgramSources) { menuProgramSources.getOrPut(key) { result } }
}

internal fun liquidMenuOpticalProgram(sampling: String): String =
    menuProgram(MenuProgramKey(sampling, null)) {
        MorphGlassFieldShader + sampling + NativeAtlasMaterialFunctions + MenuOpticalMain
    }

private fun menuCompletionProgram(
    functions: String,
    atlas: NativeGlassMipAtlas,
    topology: NativeGlassCompletionTopology,
): String {
    val glowColorSpace = !atlas.colorManaged && !atlas.nativeGammaStorage && topology.hasPressGlow
    fun build(): String =
        nativeGlassCompletionFieldFunctions(functions, topology.needsRoundedField) +
            atlas.samplingFunctions +
            (if (glowColorSpace) GlassColorSpaceShaderFunctions else "") +
            NativeControlFlushFunctions + NativeGlassRefractionFunctions + NativeMenuTransitionSampling +
            nativeGlassCompletionShader(topology,
                customShadowDistance = functions.contains("navigationGlassShadowDistance("),
                menuTransition = true)

    if (functions != MorphGlassFieldShader) return build()
    return menuProgram(MenuProgramKey(atlas.samplingFunctions, topology, glowColorSpace)) { build() }
}

/** Read on the host thread before dispatching the optional material prewarm. */
fun liquidMenuNeedsColorManagement(view: android.view.View): Boolean = nativeGlassNeedsColorManagement(view)

/** Run on a worker. A miss in either stage never delays menu creation waiting for this job. */
fun prewarmLiquidMenuMaterialShaders(colorManaged: Boolean = false) {
    if (!isRuntimeShaderSupported()) return
    val sampling = if (colorManaged) nativeRegularHardwareManagedSampling else nativeRegularHardwareSdrSampling
    LiquidMenuMaterialPool.prewarm(liquidMenuOpticalProgram(sampling))
    LiquidMenuMaterialPool.prewarm(ordinaryMenuCompletionProgram(colorManaged))
}

internal fun ordinaryMenuCompletionProgram(colorManaged: Boolean): String {
    // Stage B always uses the packed original + optical pair. Pixel dimensions are uniforms,
    // so these placeholders select the exact sampler without allocating a real image.
    val pair = NativeGlassMipAtlas(
        IntSize(1, 1), IntSize(1, 2), listOf(IntRect(0, 0, 1, 1), IntRect(0, 1, 1, 2)),
        null, colorManaged = colorManaged, allowHardwareLinearSampling = true,
    )
    return menuCompletionProgram(MorphGlassFieldShader, pair, OrdinaryAtlasCompletion)
}

/** Only the owned menu caller supplies A and raw L0; generic control sources remain unchanged. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun BackdropEffectScope.completeNativeMenuFilteredGlass(
    base: IntSize,
    origin: Offset,
    field: NativeGlassFilterField,
    completion: NativeGlassCompletion,
    transitionRefraction: NativeMenuTransitionRefraction?,
    opticalRect: IntRect = IntRect(0, base.height, base.width, base.height * 2),
    storageSize: IntSize = IntSize(base.width, base.height * 2),
    pairedMenu: Boolean = false,
): RenderEffect {
    val storage = this as BackdropEffectScopeImpl
    val topology = completion.programTopology()
    val atlas = NativeGlassMipAtlas(base, storageSize, listOf(
        IntRect(0, 0, base.width, base.height), opticalRect),
        null, storage.colorManagedNativeGlass,
        allowHardwareLinearSampling = storage.supportsNativeGlassHardwareLinearSampling)
    val functions = field.shaderFunctions
    val shader = if (pairedMenu) storage.pairedMenuShader(functions, topology) else {
        val sources = storage.cachedResource("Glasmio.NativeControl.menuComplete.sources") {
            object : LinkedHashMap<NativeControlCompletionSourceKey, String>(8, .75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<NativeControlCompletionSourceKey, String>?): Boolean =
                    size > 8
            }
        }
        val source = sources.getOrPut(NativeControlCompletionSourceKey(functions, atlas.colorManaged,
            filteredIsNativeRaw = true, topology = topology, samplingLayoutKey = atlas.samplingLayoutKey)) {
            menuCompletionProgram(functions, atlas, topology)
        }
        obtainRuntimeShader("Glasmio.NativeControl.menuComplete.${atlas.colorManaged}.${topology.cacheKey}.layout=${atlas.samplingLayoutKey}.${functions.hashCode()}",
            source).asAndroidRuntimeShader()
    }
    atlas.configure(shader)
    if (pairedMenu) shader.setFloatUniform("nativeAtlasLastLevel", -1f)
    field.configure(shader)
    if (transitionRefraction != null) transitionRefraction.configure(shader)
    else shader.setFloatUniform("transitionSampleExtent", 0f, 0f)
    storage.materializeNativeGlassAtlas(atlas)
    configureNativeGlassCompletion(shader, completion, storage, origin, setOutputAlpha = true,
        reuseAppearanceEndpoints = !pairedMenu)
    return RenderEffect.createRuntimeShaderEffect(shader, "content").also { renderEffect = it.asComposeRenderEffect() }
}

private const val NativeControlRegionShader = """
uniform shader content;
uniform float2 regionSize;
uniform float2 regionOffset;
half4 main(float2 p) {
    float2 local = p - regionOffset;
    if (local.x < 0.0 || local.y < 0.0 || local.x >= regionSize.x || local.y >= regionSize.y) return half4(0.0);
    return content.eval(local);
}
"""

private const val NativeControlFlushFunctions = """
float3 nativeAtlasFlush(float3 color) {
    return float3(abs(color.r) < .000001 ? 0.0 : color.r,
        abs(color.g) < .000001 ? 0.0 : color.g, abs(color.b) < .000001 ? 0.0 : color.b);
}
"""

private const val NativeControlFilteredFunctions = NativeControlFlushFunctions + """
float4 nativeAtlasFiltered(float2 coordinate, float3 field) {
    float4 sampled = nativeAtlasBilinear(coordinate, 1);
    return float4(nativeAtlasFlush(sampled.rgb / max(sampled.a, .000001)), sampled.a);
}
"""

private const val NativeControlFilteredRawFunctions = NativeControlFlushFunctions + """
float4 nativeAtlasFiltered(float2 coordinate, float3 field) {
    // Native inner/fill/outer already establishes its raw RGB/alpha contract.
    // A native outer sample with alpha below one must not be unpremultiplied here.
    return nativeAtlasBilinear(coordinate, 1);
}
"""

/** B samples A's private SDR texture once per address; raw L0 keeps its existing sampler. */
private const val NativeMenuTransitionSampling = """
uniform float2 transitionSampleExtent;
uniform float4 transitionDrawingBounds;
uniform float2 transitionCenter;
uniform float2 transitionHalfSize;
uniform float2 transitionLens;
uniform float transitionHasSecondary;
half4 nativeMenuTransitionSample(float2 coord) {
    float4 rect = nativeAtlasRect(1);
    return half4(nativeAtlasDecode(float4(content.eval(rect.xy + clamp(coord, float2(0.5), transitionSampleExtent - float2(0.5))))));
}
half4 nativeGlassSample(float2 coord, float blurRadius) { return nativeMenuTransitionSample(coord); }
""" + NativeGlassSpectralFunctions + CustomGlassChromaticFunctions + """
float4 nativeMenuFiltered(float2 coord, float3 liquid) {
    if (transitionSampleExtent.x == 0.0) return nativeAtlasBilinear(coord, 1);
    if (coord.x < transitionDrawingBounds.x || coord.y < transitionDrawingBounds.y ||
        coord.x > transitionDrawingBounds.z || coord.y > transitionDrawingBounds.w) return float4(0.0);
    float2 p = coord - transitionCenter;
    float sd = liquid.x;
    bool activeLens = transitionLens.x > 0.0 && transitionLens.y != 0.0;
    if (activeLens && transitionHasSecondary < 0.5 &&
        (abs(p.x) > transitionHalfSize.x + 1.0 || abs(p.y) > transitionHalfSize.y + 1.0)) return float4(0.0);
    if (!activeLens || -sd >= max(transitionLens.x, 0.0)) return float4(nativeMenuTransitionSample(coord));
    float d = nativeGlassDisplacement(sd, 1.0 / transitionLens.x, transitionLens.y);
    float2 grad = liquid.yz;
    float2 refracted = coord + d * grad;
    return float4(nativeGlassAberrate(refracted,
        customGlassChromaticVector(d * grad, p, transitionHalfSize), 0.0));
}
"""
