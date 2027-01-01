package io.github.neoruaa.glasmio.glass

import android.os.Build
import androidx.annotation.RequiresApi
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.neoruaa.glasmio.glass.render.RuntimeShaderCache
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScope
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScopeImpl
import io.github.neoruaa.glasmio.glass.render.GlassColorSpaceShaderFunctions
import io.github.neoruaa.glasmio.glass.render.asAndroidRuntimeShader
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.SharedBackdropMipCache
import io.github.neoruaa.glasmio.glass.render.internal.withFullHardwareBacking
import androidx.compose.ui.graphics.asComposeRenderEffect
import kotlin.math.ceil
import kotlin.math.floor

/** Recovered VariableBlurDownsample profiles; their rounded sums are deliberately retained. */
internal data class NativeGlassMipKernel(
    val innerOffset: Float,
    val outerOffset: Float,
    val centerWeight: Float,
    val innerWeight: Float,
    val diagonalWeight: Float,
    val outerWeight: Float,
    val outputGridOffsets: Boolean = false,
    val halfArithmetic: Boolean = false,
    val flushSmallRgb: Boolean = false,
    val oddQuadExpansion: Boolean = false,
    val clampToZero: Boolean = false,
) {
    private val texturePrograms = Array(2) { color ->
        Array(2) { sampler ->
            lazy {
                val managedDecode = color == 1
                nativeGlassAtlasColorFunctions(managedDecode) +
                    nativeMipTextureGridFunctions(clampToZero, sampler == 1, managedDecode) +
                    nativeMipTextureKernelFunctions(halfArithmetic, flushSmallRgb, managedDecode) +
                    nativeMipTextureDownsampleMain(outputGridOffsets)
            }
        }
    }

    fun textureProgram(managedDecode: Boolean, hardwareLinear: Boolean): String =
        texturePrograms[if (managedDecode) 1 else 0][if (hardwareLinear) 1 else 0].value

    companion object {
        val Fragment13Tap = NativeGlassMipKernel(
            innerOffset = 1.9600850343704224f,
            outerOffset = 3.9206759929656982f,
            centerWeight = .10549700260162354f,
            innerWeight = .09018599987030029f,
            diagonalWeight = .07709799706935883f,
            outerWeight = .05634099990129471f,
            oddQuadExpansion = true,
            clampToZero = true,
        )
        val Compute13Tap = NativeGlassMipKernel(
            innerOffset = 1f,
            outerOffset = 2f,
            centerWeight = .10546875f,
            innerWeight = .0902099609375f,
            diagonalWeight = .07708740234375f,
            outerWeight = .05633544921875f,
            outputGridOffsets = true,
            halfArithmetic = true,
            flushSmallRgb = true,
        )
    }
}

/** A discrete native mip grid represented over HWUI's unchanged source-coordinate extent. */
internal class NativeGlassMipLevel(
    val index: Int,
    val size: IntSize,
    val effect: RenderEffect?,
    private val sourceSize: IntSize,
    private val lastLevel: Int,
) {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun configure(shader: RuntimeShader, sampling: Boolean = true, weighting: Boolean = true) {
        if (sampling) {
            shader.setFloatUniform("nativeMipBaseSize", sourceSize.width.toFloat(), sourceSize.height.toFloat())
            shader.setFloatUniform("nativeMipLevelSize", size.width.toFloat(), size.height.toFloat())
            shader.setFloatUniform("nativeMipClampZero", 0f)
        }
        if (weighting) {
            shader.setFloatUniform("nativeMipLevel", index.toFloat())
            shader.setFloatUniform("nativeMipLastLevel", lastLevel.toFloat())
        }
    }
}

internal class NativeGlassMipProducer(val effect: RenderEffect?, val stages: List<RenderEffect>)

internal data class NativeMipSampleIslands(
    val first: Rect,
    val second: Rect,
    val rayGuard: Float,
    val fillGuard: Float,
    val lastRayLevel: Int,
)

/** Materialize only when the disjoint 13-tap support saves at least a fifth of the texels. */
private fun sparseNativeMipLevels(levels: List<IntRect>, islands: NativeMipSampleIslands): List<Pair<IntRect, IntRect>>? {
    // Overlap on every direct level makes two disjoint producer scissors impossible.
    val directGuard = minOf(islands.rayGuard, islands.fillGuard)
    if (islands.first.right + directGuard >= islands.second.left - directGuard) return null
    fun project(left: Double, top: Double, right: Double, bottom: Double, src: IntRect, dst: IntRect): IntRect {
        // Includes both bilinear neighbors and 0.005 texel for the managed shader's float
        // projection for extents <= 16384. Keep rectangle end points exclusive.
        fun low(value: Double, from: Int, to: Int) = (floor(value * to / from - .505).toInt()).coerceIn(0, to - 1)
        fun high(value: Double, from: Int, to: Int) = (floor(value * to / from - .495).toInt() + 2).coerceIn(1, to)
        return IntRect(low(left, src.width, dst.width), low(top, src.height, dst.height),
            high(right, src.width, dst.width), high(bottom, src.height, dst.height))
    }
    fun support(body: Rect): List<IntRect> {
        val result = levels.mapIndexed { index, level ->
            val bounds = body.inflate(if (index <= islands.lastRayLevel) maxOf(islands.rayGuard, islands.fillGuard) else islands.fillGuard)
            project(bounds.left.toDouble(), bounds.top.toDouble(), bounds.right.toDouble(), bounds.bottom.toDouble(), levels.first(), level)
        }.toMutableList()
        for (i in levels.lastIndex downTo 2) {
            val r = result[i]
            // Compute13Tap uses ±2 output-grid offsets from the preceding level's midpoint.
            val dependency = project(r.left - 1.5, r.top - 1.5, r.right + 1.5, r.bottom + 1.5, levels[i], levels[i - 1])
            val own = result[i - 1]
            result[i - 1] = IntRect(minOf(own.left, dependency.left), minOf(own.top, dependency.top),
                maxOf(own.right, dependency.right), maxOf(own.bottom, dependency.bottom))
        }
        return result
    }
    val first = support(islands.first)
    val second = support(islands.second)
    val result = (1 until levels.size).map { index -> first[index] to second[index] }
    // Avoid a double-filtered overlapping rectangle, or a crossing layout whose clips
    // cannot be issued in the original left-to-right order.
    if (result.isEmpty() || result.any { (a, b) -> a.right >= b.left }) return null
    fun area(r: IntRect) = r.width.toLong() * r.height
    val full = levels.drop(1).sumOf(::area)
    val used = result.sumOf { (a, b) -> area(a) + area(b) }
    return result.takeIf { used * 5 <= full * 4 }
}

private fun nativeMipConsumerRegions(levels: List<IntRect>, region: IntRect): List<IntRect> {
    val base = levels.first()
    return levels.map { level ->
        // These are the consumer's original source-to-mip coordinates, expanded through
        // both bilinear neighbors and a guard for the shader's floating-point projection.
        val left = (floor(region.left.toDouble() / base.width * level.width - .5).toInt() - 1).coerceIn(0, level.width - 1)
        val top = (floor(region.top.toDouble() / base.height * level.height - .5).toInt() - 1).coerceIn(0, level.height - 1)
        val right = (ceil(region.right.toDouble() / base.width * level.width - .5).toInt() + 2).coerceIn(left + 1, level.width)
        val bottom = (ceil(region.bottom.toDouble() / base.height * level.height - .5).toInt() + 2).coerceIn(top + 1, level.height)
        IntRect(left, top, right, bottom)
    }
}

/** Propagate nontransparent input bounds forward through the unchanged Compute13Tap kernel. */
private fun nativeMipSourceRegions(levels: List<IntRect>, source: IntRect): List<IntRect>? {
    val base = levels.first()
    if (base.width > 16384 || base.height > 16384 || levels.size < 2) return null
    val full = IntRect(0, 0, base.width, base.height)
    if (source == full) return null
    val regions = ArrayList<IntRect>(levels.size)
    regions += source
    fun first(index: Int, input: Int, output: Int) =
        if (index == 0) 0 else (floor((index - 1.0) * output / input).toInt() - 3).coerceAtLeast(0)
    fun last(index: Int, input: Int, output: Int) =
        if (index == input) output else (ceil((index + 1.0) * output / input).toInt() + 3).coerceAtMost(output)
    for (index in 1 until levels.size) {
        val from = levels[index - 1]
        val to = levels[index]
        val rect = regions.last()
        // A tap reaches two output spacings, both bilinear neighbors and one rounding guard.
        // Input-edge texels may be repeated by the recovered clamp-to-edge sampler.
        regions += if (rect.isEmpty) IntRect.Zero else IntRect(
            first(rect.left, from.width, to.width), first(rect.top, from.height, to.height),
            last(rect.right, from.width, to.width), last(rect.bottom, from.height, to.height),
        )
    }
    return regions
}

/** Compact consumer packing for sampled-scene Tabs: omits unused portal/blur planes and outer padding. */
internal class NativeControlConsumerPacking(
    val baseSize: IntSize,
    val cropInset: Int,
    val rawRect: IntRect,
    val sceneRect: IntRect,
    val storageSize: IntSize,
) {
    private val packedRects = FloatArray(32 * 4).apply {
        this[0] = rawRect.left.toFloat()
        this[1] = rawRect.top.toFloat()
        this[2] = rawRect.width.toFloat()
        this[3] = rawRect.height.toFloat()
        this[12] = sceneRect.left.toFloat()
        this[13] = sceneRect.top.toFloat()
        this[14] = sceneRect.width.toFloat()
        this[15] = sceneRect.height.toFloat()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun configure(shader: RuntimeShader) {
        shader.setFloatUniform("nativeAtlasBaseSize", baseSize.width.toFloat(), baseSize.height.toFloat())
        shader.setFloatUniform("nativeAtlasRects", packedRects)
        shader.setFloatUniform("nativeAtlasLastLevel", 3f)
    }
}

/**
 * HWUI walks every path from the window to a RenderNode once per frame and never merges repeated
 * references, so a mip fan-in multiplies the complete page tree, and nested glass multiplies it again.
 * Here each pass draws only its predecessor: it forwards the finished levels and adds the next one.
 */
internal class NativeGlassMipChain(
    /** L0 travels along, so the page is referenced once. Otherwise L0 stays separate and it is referenced twice. */
    val carriesBase: Boolean,
    /** Region of the packed atlas held by the forwarding passes. */
    val region: IntRect,
    /**
     * Every pass in order, joined into one filter. Skia still renders each of them into its own texture, but no
     * pass needs a RenderNode surface for its input. The input is L0 or, without [carriesBase], L0 drawn at L1's size.
     */
    val filter: RenderEffect,
) {
    val composeFilter by lazy(LazyThreadSafetyMode.NONE) { filter.asComposeRenderEffect() }
}

/** Forwarding L0 costs its area once per level. Larger captures keep it in its own texture. */
private const val MaxForwardedBasePixels = 160_000

/** Packed real-resolution mip texels. The producer must render over [size] before sampling it. */
internal class NativeGlassMipAtlas(
    val baseSize: IntSize,
    val size: IntSize,
    val rects: List<IntRect>,
    producerEffect: RenderEffect?,
    val colorManaged: Boolean = false,
    /** Each entry consumes a materialized texture from the preceding pass. */
    producerStages: List<RenderEffect> = listOfNotNull(producerEffect),
    /** Real-resolution tile passes; the compatibility producer DAG is never drawn here. */
    val textureStages: List<RenderEffect> = emptyList(),
    val textureSource: RenderEffect? = null,
    /** Control lenses retain the packed extract but blur only this plane before any scene pass. */
    val controlBlurPlane: IntRect? = null,
    /** A separately materialized optical scene; packing happens only at the consumer. */
    val controlScenePlane: IntRect? = null,
    /** Compact consumer-only packing for sampled-scene Tabs that never read portal or blur planes. */
    val controlConsumerPacking: NativeControlConsumerPacking? = null,
    /** Owned SDR Tab Gaussian H reads its raw input without an extracted quarter texture. */
    val controlUnwarpedBlurSource: Boolean = false,
    /** Internal native-gamma channel transport; only the sampler may display these values. */
    val nativeGammaStorage: Boolean = false,
    /** Only the owned regular pyramid uses an analytically addressed row or column strip. */
    private val regularMipRow: Boolean? = null,
    allowHardwareLinearSampling: Boolean = false,
    val consumerRegions: List<IntRect>? = null,
    val sparseLevels: List<Pair<IntRect, IntRect>>? = null,
    val canPropagateSourceBounds: Boolean = false,
    /** SDR hardware-linear Compute13Tap tiles run directly at output size with an exact 8-tap bilinear kernel. */
    val quarterAreaTiles: Boolean = false,
    /** Replaces [textureStages]: the forwarding passes, preceded by the L1 pass when L0 stays separate. */
    val chain: NativeGlassMipChain? = null,
    compatibilityProducer: (() -> NativeGlassMipProducer)? = null,
) {
    var controlSceneEffect: RenderEffect? = null
    internal val composeControlSceneEffect by lazy(LazyThreadSafetyMode.NONE) {
        controlSceneEffect?.asComposeRenderEffect()
    }
    internal val hasControlPlanes: Boolean
        get() = controlBlurPlane != null || controlScenePlane != null
    /** The levels are rendered from the capture into textures, not by one producer filter. */
    internal val hasTexturePasses: Boolean get() = chain != null || textureStages.isNotEmpty()
    private val immediateEffect = producerEffect
    private val immediateStages = producerStages
    private val compatibility by lazy(LazyThreadSafetyMode.NONE) { compatibilityProducer?.invoke() }
    val producerEffect: RenderEffect? get() = compatibility?.effect ?: immediateEffect
    val producerStages: List<RenderEffect> get() = compatibility?.stages ?: immediateStages
    // AndroidRenderEffect wrappers use reference equality. Retain one wrapper per immutable
    // filter so a source-only redraw does not repeatedly replace every RenderNode's filter.
    internal val composeProducerStages by lazy(LazyThreadSafetyMode.NONE) {
        producerStages.map { it.asComposeRenderEffect() }
    }
    internal val composeTextureStages = textureStages.map { it.asComposeRenderEffect() }
    internal val composeTextureSource = textureSource?.asComposeRenderEffect()
    val lookupCapacity: Int = when {
        rects.size <= 1 -> 1
        rects.size <= 2 -> 2
        rects.size <= 4 -> 4
        rects.size <= 8 -> 8
        rects.size <= 16 -> 16
        else -> 32
    }
    internal val hasRegularMipLayout: Boolean get() = regularMipRow != null
    private val hardwareLinearSampling = allowHardwareLinearSampling
    // Share one color-managed texel decode site in a 4-corner loop whenever manual bilinear is used.
    private val sharedControlDecode = !hardwareLinearSampling && colorManaged && !nativeGammaStorage
    val samplingLayoutKey: String = (if (regularMipRow == null) "packed$lookupCapacity" else "mip") +
        ".linear=$hardwareLinearSampling" + if (sharedControlDecode) ".control" else ""
    val samplingFunctions: String = (if (regularMipRow == null)
        NativeAtlasSamplingFunctionBuckets.getValue(lookupCapacity).value
    else NativeAtlasRegularSamplingFunctions)[when {
        sharedControlDecode -> 2
        hardwareLinearSampling -> 1
        else -> 0
    }][when {
        nativeGammaStorage -> 2
        colorManaged -> 1
        else -> 0
    }].value

    private val packedRects = FloatArray(32 * 4).apply {
        rects.forEachIndexed { index, rect ->
            this[index * 4] = rect.left.toFloat()
            this[index * 4 + 1] = rect.top.toFloat()
            this[index * 4 + 2] = rect.width.toFloat()
            this[index * 4 + 3] = rect.height.toFloat()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun configure(shader: RuntimeShader) {
        shader.setFloatUniform("nativeAtlasBaseSize", baseSize.width.toFloat(), baseSize.height.toFloat())
        shader.setFloatUniform("nativeAtlasRects", packedRects)
        shader.setFloatUniform("nativeAtlasLastLevel", (rects.size - 1).toFloat())
        if (regularMipRow != null) shader.setFloatUniform("nativeAtlasMipRow", if (regularMipRow) 1f else 0f)
    }
}

/**
 * Low-rate optical pre-filter output + cropped full-rate L0 packed tightly for full-rate completion.
 * [effect] writes both regions, so the consumer references the capture through one layer only.
 */
internal class NativeGlassTwoRateOpticalStage(
    val effect: RenderEffect,
    val opticalOrigin: Offset,
    val opticalSize: IntSize,
    val originalConsumerRect: IntRect,
    val opticalConsumerRect: IntRect,
    val packedConsumerInputSize: IntSize,
    atlas: NativeGlassMipAtlas,
) {
    val composeEffect by lazy(LazyThreadSafetyMode.NONE) { effect.asComposeRenderEffect() }
    /** A chain that carries L0 already holds everything this pass reads, so it can be the chain's last pass. */
    private val joined = atlas.chain?.takeIf { it.carriesBase }
    val composeJoinedEffect by lazy(LazyThreadSafetyMode.NONE) {
        joined?.let { RenderEffect.createChainEffect(effect, it.filter).asComposeRenderEffect() }
    }
    /** Extent the consumer has to show. A joined filter evaluates only what its consumer's clip asks for. */
    val consumerInputSize = if (joined == null) packedConsumerInputSize else IntSize(
        maxOf(packedConsumerInputSize.width, atlas.size.width), maxOf(packedConsumerInputSize.height, atlas.size.height))
}

/** Keep packed storage separate from the padded base image and its original coordinates. */
internal fun BackdropEffectScope.materializeNativeGlassAtlas(atlas: NativeGlassMipAtlas): Boolean {
    val storage = this as? BackdropEffectScopeImpl ?: return false
    storage.effectTextureSize = atlas.size
    storage.materializedMipAtlas = atlas.takeIf { it.hasTexturePasses || it.hasControlPlanes }
    storage.materializedInputEffects = if (storage.materializedMipAtlas != null) emptyList()
        else atlas.composeProducerStages
    return true
}

/**
 * Retains 64-pixel aligned hardware backing sizes across live resizes (e.g. expanding sheets)
 * so RenderThread avoids synchronous VkImage allocations on every height step. Static surfaces
 * keep exact 64-pixel alignment with zero extra allocation overhead.
 */
internal class RetainedBackingSize {
    private var lastRequired = IntSize.Zero
    private var resizeStreak = 0
    private var retained = IntSize.Zero

    fun resolve(required: IntSize, alignTo64: Boolean, inset: Int = 0): IntSize {
        val aligned = if (alignTo64) required.withFullHardwareBacking(inset) else required
        if (!alignTo64) {
            retained = aligned
            lastRequired = required
            resizeStreak = 0
            return aligned
        }
        if (lastRequired != IntSize.Zero && lastRequired != required) {
            resizeStreak = (resizeStreak + 1).coerceAtMost(4)
        }
        lastRequired = required
        if (retained.width >= aligned.width && retained.height >= aligned.height &&
            retained.width <= aligned.width * 2 + 256 && retained.height <= aligned.height * 2 + 256
        ) {
            return retained
        }
        val next = if (resizeStreak >= 2) {
            fun grow(cur: Int, prev: Int): Int {
                if (cur <= prev) return prev
                val step = if (cur >= 512) 512 else 256
                return ((cur + step - 1) / step) * step
            }
            IntSize(grow(aligned.width, retained.width), grow(aligned.height, retained.height))
        } else aligned
        retained = next
        return next
    }

    fun reset() {
        lastRequired = IntSize.Zero
        resizeStreak = 0
        retained = IntSize.Zero
    }
}

/**
 * Shared half-resolution Compute13Tap mip pyramid owned by a static [LayerBackdrop].
 * Built once per backdrop recordingRevision so all scrolling glass cards over static
 * wallpapers skip per-surface base captures and mip downsample passes completely.
 */
internal class SharedStaticMipPyramid : SharedBackdropMipCache {
    private var base: GraphicsLayer? = null
    private val tiles = ArrayList<GraphicsLayer>()
    private val levelSizes = ArrayList<IntSize>()
    private var recordedRevision = -1L
    private var recordedSourceSize = IntSize.Zero
    private var recordedDensity = Float.NaN
    private var recordedDirection: LayoutDirection? = null
    private var recordedColorManaged = false
    private var cachedContext: GraphicsContext? = null

    fun levelLayer(index: Int): GraphicsLayer =
        if (index == 0) requireNotNull(base) else tiles[index - 1]

    fun levelSize(index: Int): IntSize = levelSizes[index]

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun ensureUpdated(
        backdrop: LayerBackdrop,
        requiredLevels: Int,
        colorManaged: Boolean,
        context: GraphicsContext,
        shaders: RuntimeShaderCache,
        density: Density,
        layoutDirection: LayoutDirection,
    ): Boolean {
        if (Build.VERSION.SDK_INT < 36 || !backdrop.staticContent) return false
        val sourceSize = backdrop.graphicsLayer.size
        if (sourceSize.width !in 1..4096 || sourceSize.height !in 1..4096) return false
        val targetLevels = maxOf(requiredLevels, 6)
        if (cachedContext === context &&
            recordedRevision == backdrop.recordingRevision &&
            recordedSourceSize == sourceSize &&
            recordedDensity == density.density &&
            recordedDirection == layoutDirection &&
            recordedColorManaged == colorManaged &&
            base != null &&
            levelSizes.size >= requiredLevels
        ) {
            return true
        }
        if (cachedContext != null && cachedContext !== context) {
            release(requireNotNull(cachedContext))
        }
        cachedContext = context
        val baseSize = IntSize(
            ceil(sourceSize.width * 0.5f).toInt().coerceAtLeast(1),
            ceil(sourceSize.height * 0.5f).toInt().coerceAtLeast(1),
        )
        levelSizes.clear()
        levelSizes += baseSize
        var prev = baseSize
        while (levelSizes.size < targetLevels && (prev.width > 1 || prev.height > 1)) {
            prev = IntSize((prev.width / 2).coerceAtLeast(1), (prev.height / 2).coerceAtLeast(1))
            levelSizes += prev
        }
        if (levelSizes.size < requiredLevels) return false
        val original = base ?: context.createGraphicsLayer().also { base = it }
        original.clip = true
        original.compositingStrategy = CompositingStrategy.Offscreen
        original.renderEffect = null
        original.record(density, layoutDirection, baseSize.withFullHardwareBacking()) {
            clipRect(0f, 0f, baseSize.width.toFloat(), baseSize.height.toFloat()) {
                scale(0.5f, 0.5f, Offset.Zero) {
                    drawLayer(backdrop.graphicsLayer)
                }
            }
        }
        val tileCount = levelSizes.size - 1
        while (tiles.size > tileCount) context.releaseGraphicsLayer(tiles.removeAt(tiles.lastIndex))
        while (tiles.size < tileCount) tiles += context.createGraphicsLayer()
        val shader = shaders.obtainRuntimeShader(
            "Glasmio.NativeMip.quarter8.$colorManaged.true",
            nativeMipQuarter8TapShader(colorManaged = colorManaged, flushSmallRgb = true),
        ).asAndroidRuntimeShader()
        var previousLayer = original
        for (index in 0 until tileCount) {
            val support = levelSizes[index]
            val output = levelSizes[index + 1]
            val tile = tiles[index]
            shader.setFloatUniform("nativeMipOutputSize", output.width.toFloat(), output.height.toFloat())
            tile.clip = true
            tile.compositingStrategy = CompositingStrategy.Offscreen
            tile.renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            val input = previousLayer
            tile.record(density, layoutDirection, output.withFullHardwareBacking()) {
                clipRect(0f, 0f, output.width.toFloat(), output.height.toFloat()) {
                    scale(
                        scaleX = output.width.toFloat() / support.width.toFloat(),
                        scaleY = output.height.toFloat() / support.height.toFloat(),
                        pivot = Offset.Zero,
                    ) {
                        drawLayer(input)
                    }
                }
            }
            previousLayer = tile
        }
        recordedRevision = backdrop.recordingRevision
        recordedSourceSize = sourceSize
        recordedDensity = density.density
        recordedDirection = layoutDirection
        recordedColorManaged = colorManaged
        return true
    }

    override fun release(context: GraphicsContext) {
        tiles.forEach(context::releaseGraphicsLayer)
        tiles.clear()
        base?.let(context::releaseGraphicsLayer)
        base = null
        levelSizes.clear()
        recordedRevision = -1L
        recordedSourceSize = IntSize.Zero
        recordedDensity = Float.NaN
        recordedDirection = null
        cachedContext = null
    }
}

/** Explicit texture barriers keep child image-filter programs from expanding across passes. */
/**
 * HWUI repaints a layer only where its child reported damage, and a child reports its own coordinates.
 * A filter that writes elsewhere in the same image (a mip strip, a packed optical region) would leave those
 * texels stale in the next layer. HWUI reports damage crossing a projective matrix as unbounded, so this
 * node draws [layer] between two exactly cancelling matrices: any change repaints the whole parent, no
 * change still repaints nothing, and the texels are drawn with the original matrix.
 */
internal class NativeGlassDamageLink(private val context: GraphicsContext) {
    private var node: GraphicsLayer? = null

    fun record(layer: GraphicsLayer, record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit) {
        val link = node ?: context.createGraphicsLayer().also { node = it }
        link.compositingStrategy = CompositingStrategy.Auto
        record(link, layer.size) { projected(ProjectiveInverse) { drawLayer(layer) } }
    }

    fun draw(scope: DrawScope) = with(scope) { projected(Projective) { drawLayer(requireNotNull(node)) } }

    fun release() {
        node?.let(context::releaseGraphicsLayer)
        node = null
    }

    private inline fun DrawScope.projected(matrix: android.graphics.Matrix, block: DrawScope.() -> Unit) {
        val canvas = drawContext.canvas
        canvas.save()
        canvas.nativeCanvas.concat(matrix)
        block()
        canvas.restore()
    }

    private companion object {
        // A power of two keeps translation * W exact, so the two matrices cancel to the last bit.
        private val W = Math.scalb(1f, -66)
        private fun matrix(w: Float) = android.graphics.Matrix().apply {
            setValues(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, w, 0f, 1f))
        }
        val Projective = matrix(W)
        val ProjectiveInverse = matrix(-W)
    }
}

internal class NativeGlassAtlasPasses(private val context: GraphicsContext) {
    private val baseLink = NativeGlassDamageLink(context)
    /** For the result of the joined forwarding passes. */
    private val chainLink = NativeGlassDamageLink(context)
    /** For the pass that packs its optical output beside the atlas. */
    val opticalLink = NativeGlassDamageLink(context)
    private val retained = ArrayList<GraphicsLayer>()

    fun layers(effects: List<androidx.compose.ui.graphics.RenderEffect>): List<GraphicsLayer> {
        recordedPyramid = null
        recordedControl = null
        return configureLayers(effects)
    }

    private fun configureLayers(effects: List<androidx.compose.ui.graphics.RenderEffect>): List<GraphicsLayer> {
        while (retained.size > effects.size) context.releaseGraphicsLayer(retained.removeAt(retained.lastIndex))
        while (retained.size < effects.size) retained += context.createGraphicsLayer()
        retained.forEachIndexed { index, layer ->
            layer.clip = true
            layer.compositingStrategy = CompositingStrategy.Offscreen
            layer.renderEffect = effects[index]
        }
        return retained
    }

    private var base: GraphicsLayer? = null
    private var assembled: GraphicsLayer? = null
    private val tiles = ArrayList<GraphicsLayer>()
    private val sparseTiles = ArrayList<GraphicsLayer>()
    private val baseBacking = RetainedBackingSize()
    private val opticalBacking = RetainedBackingSize()
    private var chainLayer: GraphicsLayer? = null
    private val chainBacking = RetainedBackingSize()
    private var chainExtent = IntSize.Zero
    private var chainHoldsCapture = false
    private var chainPacksOptical = false
    private var opticalAtlasSize = IntSize.Zero
    private var sharedPyramidBase: GraphicsLayer? = null

    /** Active raw base layer (shared or private) for zero-copy luminance probing. */
    fun rawBaseLayer(): GraphicsLayer? = sharedPyramidBase ?: base
    private data class RecordingContext(
        val densityBits: Int,
        val fontScaleBits: Int,
        val layoutDirection: LayoutDirection,
        val hardware: Boolean,
    )
    private fun DrawScope.recordingContext() = RecordingContext(
        density.toRawBits(), fontScale.toRawBits(), layoutDirection,
        drawContext.canvas.nativeCanvas.isHardwareAccelerated,
    )
    private var recordedPyramid: NativeGlassMipAtlas? = null
    private var pyramidContext: RecordingContext? = null
    private var pyramidSourceRegions: List<IntRect>? = null
    private var pyramidSource: GraphicsLayer? = null
    private var pyramidSourceSize = IntSize.Zero
    private var pyramidSourceEffect: androidx.compose.ui.graphics.RenderEffect? = null
    private var privateBase = false
    private var stationaryFrame: StationaryMipTransform? = null
    private var opticalLayer: GraphicsLayer? = null
    private var opticalJoined = false
    private var opticalContext: RecordingContext? = null
    private var recordedControl: NativeGlassMipAtlas? = null
    private var controlContext: RecordingContext? = null
    private var controlInput: GraphicsLayer? = null
    private var controlOutput: GraphicsLayer? = null
    private var controlSource: GraphicsLayer? = null
    private var sceneInput: GraphicsLayer? = null

    /** Capture, optional blur and optical scene have independent GPU owners and extents. */
    fun recordControlPlanes(
        atlas: NativeGlassMipAtlas,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        sourceBlock: DrawScope.() -> Unit,
        fullHardwareBacking: Boolean = false,
    ) {
        if (atlas.controlScenePlane == null) {
            recordControlBlur(atlas, record, sourceBlock, fullHardwareBacking)
            return
        }
        recordedPyramid = null
        val scene = atlas.controlScenePlane
        val rawProducer = if (atlas.controlBlurPlane == null) atlas.composeProducerStages.singleOrNull() else null
        val captureBottom = if (rawProducer != null) atlas.rects[2].bottom else atlas.rects[1].bottom
        val supportSize = IntSize(
            maxOf(atlas.baseSize.width, scene.width),
            maxOf(captureBottom, atlas.controlBlurPlane?.bottom ?: 0, scene.height),
        )
        if (atlas.controlBlurPlane != null) {
            recordControlBlur(atlas, record, sourceBlock, fullHardwareBacking)
        } else {
            val raw = controlSource ?: context.createGraphicsLayer().also { controlSource = it }
            raw.clip = true
            raw.compositingStrategy = CompositingStrategy.Offscreen
            raw.renderEffect = rawProducer
            record(raw, supportSize, sourceBlock)
        }
        val input = sceneInput ?: context.createGraphicsLayer().also { sceneInput = it }
        input.clip = true
        input.compositingStrategy = CompositingStrategy.Offscreen
        input.renderEffect = requireNotNull(atlas.composeControlSceneEffect)
        // HWUI's image-filter input subset is the logical RenderNode size. Keep every
        // input plane available; clip only its output when packing the consumer input.
        // Extending the private input subset to the 64-pixel hardware backing keeps one
        // Skia GrTextureEffect domain variant across warmup and every animation size.
        val sceneRecordSize = if (fullHardwareBacking) supportSize.withFullHardwareBacking() else supportSize
        record(input, sceneRecordSize) { drawControlInputs(this, atlas) }
        recordedControl = atlas
    }

    fun drawControlPlanes(scope: DrawScope, atlas: NativeGlassMipAtlas) = with(scope) {
        if (atlas.controlScenePlane == null) {
            drawControlBlurAtlas(this, atlas)
            return@with
        }
        val consumer = atlas.controlConsumerPacking
        if (consumer != null) {
            // Sampled-scene Tab consumers read the raw backdrop and precomposed scene.
            // Crop the outer padding beyond their sampling range.
            val raw = if (atlas.controlBlurPlane != null) {
                if (atlas.controlUnwarpedBlurSource) requireNotNull(controlSource) else retained[0]
            } else requireNotNull(controlSource)
            val inset = consumer.cropInset.toFloat()
            val rawRect = consumer.rawRect
            clipRect(rawRect.left.toFloat(), rawRect.top.toFloat(), rawRect.right.toFloat(), rawRect.bottom.toFloat()) {
                translate(rawRect.left - inset, rawRect.top - inset) { drawLayer(raw) }
            }
            val sceneRect = consumer.sceneRect
            clipRect(sceneRect.left.toFloat(), sceneRect.top.toFloat(), sceneRect.right.toFloat(), sceneRect.bottom.toFloat()) {
                translate(sceneRect.left - inset, sceneRect.top - inset) { drawLayer(requireNotNull(sceneInput)) }
            }
            return@with
        }
        drawControlInputs(this, atlas)
        val scene = atlas.controlScenePlane
        translate(scene.left.toFloat(), scene.top.toFloat()) {
            clipRect(0f, 0f, scene.width.toFloat(), scene.height.toFloat()) {
                // The consumer's materialized input is already the scene-output barrier.
                drawLayer(requireNotNull(sceneInput))
            }
        }
    }

    private fun drawControlInputs(scope: DrawScope, atlas: NativeGlassMipAtlas) = with(scope) {
        if (atlas.controlBlurPlane != null) drawControlBlurPlanes(this, atlas)
        else {
            val captureBottom = if (atlas.composeProducerStages.singleOrNull() != null)
                atlas.rects[2].bottom else atlas.rects[1].bottom
            clipRect(0f, 0f, atlas.baseSize.width.toFloat(), captureBottom.toFloat()) {
                drawLayer(requireNotNull(controlSource))
            }
        }
    }

    fun recordControlBlur(
        atlas: NativeGlassMipAtlas,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        sourceBlock: DrawScope.() -> Unit,
        fullHardwareBacking: Boolean = false,
    ) {
        recordedPyramid = null
        val plane = requireNotNull(atlas.controlBlurPlane)
        if (atlas.controlUnwarpedBlurSource) {
            recordControlUnwarpedBlur(atlas, record, sourceBlock, fullHardwareBacking)
            return
        }
        check(atlas.producerStages.size in 3..4)
        val stages = configureLayers(atlas.composeProducerStages)
        // Keep the original extract's raw and portal pixels. Its two Gaussian successors
        // consume only the third plane, retaining the same independent texture barriers.
        val scene = atlas.controlScenePlane
        val support = if (scene == null) atlas.size else IntSize(
            maxOf(atlas.baseSize.width, scene.width),
            maxOf(plane.bottom, scene.height),
        )
        record(stages[0], support, sourceBlock)
        val planeSize = IntSize(plane.width, plane.height)
        var environment: RecordingContext? = null
        record(stages[1], planeSize) {
            environment = recordingContext()
            translate(-plane.left.toFloat(), -plane.top.toFloat()) { drawLayer(stages[0]) }
        }
        // The source callback can mutate stage 0's outline, shadow or other layer state.
        // Always draw it through stage 1 so Compose configures that state on every call.
        // Stage 2 references only the private stage 1 RenderNode, whose input stays live.
        if (recordedControl !== atlas || controlInput !== stages[1] || controlOutput !== stages[2] ||
            controlContext != environment || environment?.hardware != true) {
            record(stages[2], planeSize) { drawLayer(stages[1]) }
        }
        if (stages.size == 4) {
            // Reconstruct the original three input planes inside the existing scene
            // layer. Its unchanged effect still materializes the fourth plane.
            record(stages[3], atlas.size) { drawControlBlurPlanes(this, atlas) }
        }
        recordedControl = atlas
        controlContext = environment
        controlInput = stages[1]
        controlOutput = stages[2]
    }

    /** Keep full raw support for H, while its shader and the V input bound the quarter output. */
    private fun recordControlUnwarpedBlur(
        atlas: NativeGlassMipAtlas,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        sourceBlock: DrawScope.() -> Unit,
        fullHardwareBacking: Boolean = false,
    ) {
        check(atlas.producerStages.size == 2)
        val plane = requireNotNull(atlas.controlBlurPlane)
        val stages = configureLayers(atlas.composeProducerStages)
        val raw = controlSource ?: context.createGraphicsLayer().also { controlSource = it }
        raw.clip = true
        raw.compositingStrategy = CompositingStrategy.Offscreen
        raw.renderEffect = null
        val rawSize = IntSize(atlas.baseSize.width, atlas.baseSize.height * 2)
        record(raw, rawSize, sourceBlock)
        var environment: RecordingContext? = null
        // Pre-scale raw by 0.25x directly into the quarter-sized Gaussian H FBO (16x fewer pixels
        // than recording H at full raw baseSize). Keep 64-pixel alignment for one Skia domain variant.
        val planeSize = IntSize(plane.width, plane.height)
        val stage0Size = if (fullHardwareBacking) planeSize.withFullHardwareBacking() else planeSize
        record(stages[0], stage0Size) {
            environment = recordingContext()
            clipRect(0f, 0f, plane.width.toFloat(), plane.height.toFloat()) {
                scale(0.25f, 0.25f, Offset.Zero) {
                    clipRect(0f, 0f, atlas.baseSize.width.toFloat(), atlas.baseSize.height.toFloat()) {
                        drawLayer(raw)
                    }
                }
            }
        }
        val stage1Size = if (fullHardwareBacking) planeSize.withFullHardwareBacking() else planeSize
        if (recordedControl !== atlas || controlInput !== stages[0] || controlOutput !== stages[1] ||
            controlContext != environment || environment?.hardware != true) {
            record(stages[1], stage1Size) {
                clipRect(0f, 0f, plane.width.toFloat(), plane.height.toFloat()) { drawLayer(stages[0]) }
            }
        }
        recordedControl = atlas
        controlContext = environment
        controlInput = stages[0]
        controlOutput = stages[1]
    }

    fun drawControlBlurAtlas(scope: DrawScope, atlas: NativeGlassMipAtlas) = with(scope) {
        check(retained.size == atlas.composeProducerStages.size &&
            (if (atlas.controlUnwarpedBlurSource) retained.size == 2 else retained.size in 3..4))
        if (retained.size == 4) drawLayer(retained[3])
        else drawControlBlurPlanes(this, atlas)
    }

    private fun drawControlBlurPlanes(scope: DrawScope, atlas: NativeGlassMipAtlas) = with(scope) {
        val plane = requireNotNull(atlas.controlBlurPlane)
        // Compose into the existing consumer or scene input recording. No additional
        // packed offscreen layer or second source callback is introduced.
        val raw = if (atlas.controlUnwarpedBlurSource) requireNotNull(controlSource) else retained[0]
        val blurred = if (atlas.controlUnwarpedBlurSource) retained[1] else retained[2]
        clipRect(0f, 0f, atlas.baseSize.width.toFloat(), plane.top.toFloat()) { drawLayer(raw) }
        translate(plane.left.toFloat(), plane.top.toFloat()) {
            clipRect(0f, 0f, plane.width.toFloat(), plane.height.toFloat()) { drawLayer(blurred) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun recordFromSharedPyramid(
        atlas: NativeGlassMipAtlas,
        shared: SharedStaticMipPyramid,
        translation: Offset,
        padding: Float,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        recordingScope: DrawScope,
    ): GraphicsLayer {
        recordedControl = null
        recordedPyramid = null
        pyramidContext = recordingScope.recordingContext()
        stationaryFrame = null
        val sharedBase = shared.levelLayer(0)
        val sharedBaseSize = shared.levelSize(0)
        val baseOffsetX = padding + translation.x * 0.5f
        val baseOffsetY = padding + translation.y * 0.5f
        sharedPyramidBase = sharedBase
        val output = assembled ?: context.createGraphicsLayer().also { assembled = it }
        output.clip = true
        output.compositingStrategy = CompositingStrategy.Auto
        output.renderEffect = null
        val cw0 = atlas.baseSize.width.toFloat()
        val ch0 = atlas.baseSize.height.toFloat()
        val sw0 = sharedBaseSize.width.toFloat()
        val sh0 = sharedBaseSize.height.toFloat()
        record(output, atlas.size) {
            atlas.rects.forEachIndexed { index, rect ->
                val srcLayer = shared.levelLayer(index)
                val srcSize = shared.levelSize(index)
                val sx = (rect.width.toFloat() / cw0) * (sw0 / srcSize.width.toFloat())
                val sy = (rect.height.toFloat() / ch0) * (sh0 / srcSize.height.toFloat())
                val tx = baseOffsetX * (rect.width.toFloat() / cw0)
                val ty = baseOffsetY * (rect.height.toFloat() / ch0)
                translate(rect.left.toFloat(), rect.top.toFloat()) {
                    clipRect(0f, 0f, rect.width.toFloat(), rect.height.toFloat()) {
                        translate(tx, ty) {
                            scale(sx, sy, Offset.Zero) {
                                clipRect(0f, 0f, srcSize.width.toFloat(), srcSize.height.toFloat()) {
                                    drawLayer(srcLayer)
                                }
                            }
                        }
                    }
                }
            }
        }
        return output
    }

    /** Repack the retained screen-space levels without re-recording the base or blur passes. */
    private fun recordStationaryAtlas(
        atlas: NativeGlassMipAtlas,
        frame: StationaryMipTransform,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
    ): GraphicsLayer {
        val output = requireNotNull(assembled)
        record(output, atlas.size) {
            atlas.rects.forEachIndexed { index, rect ->
                val layer = if (index == 0) requireNotNull(base) else tiles[index - 1]
                translate(rect.left.toFloat(), rect.top.toFloat()) {
                    clipRect(0f, 0f, rect.width.toFloat(), rect.height.toFloat()) {
                        frame.draw(this, layer, atlas.baseSize, rect.size)
                    }
                }
            }
        }
        return output
    }

    fun recordPyramid(
        atlas: NativeGlassMipAtlas,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        sourceBlock: DrawScope.() -> Unit,
        inputEffects: List<androidx.compose.ui.graphics.RenderEffect> = emptyList(),
        // Only private rectangular captures without elevation may retain the complete graph:
        // drawLayer must not rebuild their outline or toggle the parent's Z recording.
        // Arbitrary backdrop callbacks still run on every call.
        sourceLayer: GraphicsLayer? = null,
        recordingScope: DrawScope? = null,
        sourceSupport: IntRect? = null,
        privateCapture: Boolean = false,
        /** The caller samples [rawBaseLayer]. Otherwise a chain may hold the capture itself. */
        keepBase: Boolean = false,
        stationary: StationaryMipTransform? = null,
    ): GraphicsLayer {
        atlas.chain?.let {
            recordChain(atlas, it, record, sourceBlock, inputEffects, sourceLayer, recordingScope, privateCapture, keepBase,
                stationary = stationary)
            return requireNotNull(assembled)
        }
        recordedControl = null
        sharedPyramidBase = null
        val previousFrame = stationaryFrame
        stationaryFrame = stationary
        val directSource = sourceLayer?.takeIf { inputEffects.isEmpty() }
        val canReplayBase = privateCapture && directSource == null && inputEffects.isEmpty()
        val directContext = recordingScope?.recordingContext()
        val hardware = directContext?.hardware == true
        val alignBacking = atlas.quarterAreaTiles && Build.VERSION.SDK_INT >= 36 && hardware
        val regions = if (sourceSupport != null && atlas.canPropagateSourceBounds && inputEffects.isEmpty())
            nativeMipSourceRegions(atlas.rects, sourceSupport) else null
        val regionChanged = regions != pyramidSourceRegions
        if (!regionChanged && hardware &&
            recordedPyramid === atlas && pyramidContext == directContext
        ) {
            if (stationary != null && stationary.sharesCapture(previousFrame)) {
                return recordStationaryAtlas(atlas, stationary, record)
            }
            if (canReplayBase && privateBase) {
                val baseRecordSize = baseBacking.resolve(atlas.baseSize, alignTo64 = alignBacking)
                record(requireNotNull(base), baseRecordSize) {
                    if (baseRecordSize != atlas.baseSize) {
                        clipRect(0f, 0f, atlas.baseSize.width.toFloat(), atlas.baseSize.height.toFloat()) {
                            sourceBlock()
                        }
                    } else sourceBlock()
                }
                return requireNotNull(assembled)
            }
            if (directSource != null && pyramidSource === directSource &&
                pyramidSourceSize == directSource.size && pyramidSourceEffect === directSource.renderEffect
            ) return requireNotNull(assembled)
        }
        var prepared: GraphicsLayer? = null
        for (pass in configureLayers(inputEffects)) {
            val input = prepared
            record(pass, atlas.baseSize, if (input == null) sourceBlock else { { drawLayer(input) } })
            prepared = pass
        }
        val original = base ?: context.createGraphicsLayer().also { base = it }
        original.clip = true
        original.compositingStrategy = CompositingStrategy.Offscreen
        original.renderEffect = atlas.composeTextureSource
        val input = prepared
        val baseRecordSize = baseBacking.resolve(atlas.baseSize, alignTo64 = alignBacking && atlas.composeTextureSource == null)
        record(original, baseRecordSize) {
            if (baseRecordSize != atlas.baseSize) {
                clipRect(0f, 0f, atlas.baseSize.width.toFloat(), atlas.baseSize.height.toFloat()) {
                    if (input == null) sourceBlock() else drawLayer(input)
                }
            } else {
                if (input == null) sourceBlock() else drawLayer(input)
            }
        }
        while (tiles.size > atlas.textureStages.size) context.releaseGraphicsLayer(tiles.removeAt(tiles.lastIndex))
        while (tiles.size < atlas.textureStages.size) tiles += context.createGraphicsLayer()
        val sparseLevels = atlas.sparseLevels
        val sparseCount = sparseLevels?.size ?: 0
        // Keep the small owner pool across repeated compact/expanded transitions. Idle nodes
        // are absent from the active graph and release() drops every owner on detach.
        while (sparseTiles.size < sparseCount) sparseTiles += context.createGraphicsLayer().apply {
            clip = true
            compositingStrategy = CompositingStrategy.Offscreen
        }
        var previous = original
        var environment: RecordingContext? = null
        tiles.forEachIndexed { index, tile ->
            val input = previous
            tile.clip = true
            tile.compositingStrategy = CompositingStrategy.Offscreen
            tile.renderEffect = atlas.composeTextureStages[index]
            val support = atlas.rects[index]
            // HWUI clips a RuntimeShader's input to its layer bounds. Retain the complete
            // preceding mip as input support; only the top-left output tile is evaluated.
            if (index == 0) {
                // This direct source draw must run even with a stable atlas: sourceBlock
                // can modify original's public layer state, including outline and Z.
                record(tile, IntSize(support.width, support.height)) {
                    environment = recordingContext()
                    drawLayer(input)
                }
            } else if (recordedPyramid !== atlas || pyramidContext != environment || environment?.hardware != true ||
                (sparseLevels == null && regions?.get(index) != pyramidSourceRegions?.get(index))) {
                // Deeper stages contain only a fixed draw of another private RenderNode.
                // Retaining their display lists preserves every GPU texture barrier while
                // the freshly recorded source propagates through the live child references.
                val crop = if (sparseLevels == null) regions?.get(index) else null
                record(tile, IntSize(support.width, support.height)) {
                    if (crop == null) drawLayer(input)
                    else if (!crop.isEmpty) clipRect(crop.left.toFloat(), crop.top.toFloat(),
                        crop.right.toFloat(), crop.bottom.toFloat()) { drawLayer(input) }
                }
            }
            if (sparseLevels == null) previous = tile else {
                // The filter owner still records the entire preceding image. Issue the two
                // clipped filter draws once on a private, unfiltered node at the mip's
                // original resolution. The next mip and final consumer share that texture.
                val materialized = sparseTiles[index]
                if (recordedPyramid !== atlas || pyramidContext != environment || environment?.hardware != true ||
                    regions?.get(index + 1) != pyramidSourceRegions?.get(index + 1)) {
                    val level = atlas.rects[index + 1]
                    val (first, second) = sparseLevels[index]
                    val active = regions?.get(index + 1)
                    record(materialized, IntSize(level.width, level.height)) {
                        fun DrawScope.drawRegion(r: IntRect) {
                            val crop = active?.intersect(r) ?: r
                            if (!crop.isEmpty) clipRect(crop.left.toFloat(), crop.top.toFloat(),
                                crop.right.toFloat(), crop.bottom.toFloat()) { drawLayer(tile) }
                        }
                        drawRegion(first)
                        drawRegion(second)
                    }
                }
                previous = materialized
            }
        }
        val output = assembled ?: context.createGraphicsLayer().also { assembled = it }
        output.clip = true
        // The final filter materializes this packed input; packing alone needs no copy target.
        output.compositingStrategy = CompositingStrategy.Auto
        output.renderEffect = null
        if (stationary != null) {
            recordStationaryAtlas(atlas, stationary, record)
        } else record(output, atlas.size) {
            val consumerCrops = atlas.consumerRegions
            if (consumerCrops != null || regions != null) {
                // HWUI evaluates the filter on the original atlas extent and grid. Limit
                // only the completed texture quads that are copied into the consumer.
                atlas.rects.forEachIndexed { index, rect ->
                    val consumer = consumerCrops?.get(index)
                    val producer = regions?.get(index)
                    val crop = when {
                        consumer == null -> requireNotNull(producer)
                        producer == null -> consumer
                        else -> consumer.intersect(producer)
                    }
                    if (crop.isEmpty) return@forEachIndexed
                    val layer = if (index == 0) original else (if (sparseLevels == null) tiles else sparseTiles)[index - 1]
                    translate(rect.left.toFloat(), rect.top.toFloat()) {
                        clipRect(crop.left.toFloat(), crop.top.toFloat(), crop.right.toFloat(), crop.bottom.toFloat()) {
                            drawLayer(layer)
                        }
                    }
                }
                return@record
            }
            clipRect(0f, 0f, atlas.baseSize.width.toFloat(), atlas.baseSize.height.toFloat()) {
                drawLayer(original)
            }
            tiles.forEachIndexed { index, tile ->
                val rect = atlas.rects[index + 1]
                translate(rect.left.toFloat(), rect.top.toFloat()) {
                    clipRect(0f, 0f, rect.width.toFloat(), rect.height.toFloat()) { drawLayer(tile) }
                }
            }
        }
        recordedPyramid = atlas
        privateBase = canReplayBase
        pyramidSourceRegions = regions
        pyramidContext = environment
        pyramidSource = directSource.takeIf { directContext?.hardware == true && directContext == environment }
        pyramidSourceSize = directSource?.size ?: IntSize.Zero
        pyramidSourceEffect = directSource?.renderEffect
        return output
    }

    /**
     * One layer holds the capture and its filter runs every forwarding pass, then [optical] if there is one. Nothing
     * but the capture can change while the atlas and context are stable. The layer's own surface follows the page's
     * damage, its filter writes elsewhere in the same image, so the result always crosses [chainLink].
     */
    private fun recordChain(
        atlas: NativeGlassMipAtlas,
        chain: NativeGlassMipChain,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        sourceBlock: DrawScope.() -> Unit,
        inputEffects: List<androidx.compose.ui.graphics.RenderEffect>,
        sourceLayer: GraphicsLayer?,
        recordingScope: DrawScope?,
        privateCapture: Boolean,
        keepBase: Boolean,
        optical: NativeGlassTwoRateOpticalStage? = null,
        stationary: StationaryMipTransform? = null,
    ) {
        recordedControl = null
        sharedPyramidBase = null
        val previousFrame = stationaryFrame
        stationaryFrame = stationary
        val directSource = sourceLayer?.takeIf { inputEffects.isEmpty() }
        val canReplayBase = privateCapture && directSource == null && inputEffects.isEmpty()
        val directContext = recordingScope?.recordingContext()
        val hardware = directContext?.hardware == true
        val align = Build.VERSION.SDK_INT >= 36 && hardware
        val region = chain.region
        val extent = optical?.consumerInputSize ?: IntSize(region.width, region.height)
        val holdsCapture = chain.carriesBase && !keepBase && atlas.composeTextureSource == null
        val baseWidth = atlas.baseSize.width.toFloat()
        val baseHeight = atlas.baseSize.height.toFloat()
        val stable = hardware && recordedPyramid === atlas && pyramidContext == directContext &&
            chainExtent == extent && chainHoldsCapture == holdsCapture && chainPacksOptical == (optical != null)
        if (stable && stationary != null && stationary.sharesCapture(previousFrame)) {
            packStationaryChain(atlas, chain, stationary, record)
            return
        }
        val fixedFrame = stationary == null && previousFrame == null

        val packed = chainLayer ?: context.createGraphicsLayer().also { chainLayer = it }
        packed.clip = true
        packed.compositingStrategy = CompositingStrategy.Offscreen
        packed.renderEffect = if (optical != null) requireNotNull(optical.composeJoinedEffect) else chain.composeFilter
        if (stable && fixedFrame && directSource != null && pyramidSource === directSource &&
            pyramidSourceSize == directSource.size && pyramidSourceEffect === directSource.renderEffect) return

        var prepared: GraphicsLayer? = null
        for (pass in configureLayers(inputEffects)) {
            val input = prepared
            record(pass, atlas.baseSize, if (input == null) sourceBlock else { { drawLayer(input) } })
            prepared = pass
        }
        val input = prepared
        val capture = if (holdsCapture) {
            base?.let(context::releaseGraphicsLayer)
            base = null
            packed
        } else (base ?: context.createGraphicsLayer().also { base = it }).apply {
            clip = true
            compositingStrategy = CompositingStrategy.Offscreen
            renderEffect = atlas.composeTextureSource
        }
        val captureSize = if (holdsCapture) chainBacking.resolve(extent, alignTo64 = align)
            else baseBacking.resolve(atlas.baseSize, alignTo64 = align && atlas.composeTextureSource == null)
        var environment: RecordingContext? = null
        // This source draw must run even with a stable atlas: sourceBlock can modify the
        // public state of the layers it draws, including outline and Z.
        record(capture, captureSize) {
            environment = recordingContext()
            clipRect(0f, 0f, baseWidth, baseHeight) { if (input == null) sourceBlock() else drawLayer(input) }
        }
        if (stable && fixedFrame && canReplayBase && privateBase) return

        if (!holdsCapture) {
            val firstLevel = atlas.rects[1]
            val first = if (chain.carriesBase) atlas.baseSize else IntSize(firstLevel.width, firstLevel.height)
            baseLink.record(capture, record)
            record(packed, chainBacking.resolve(extent, alignTo64 = align)) {
                clipRect(0f, 0f, first.width.toFloat(), first.height.toFloat()) {
                    scale(first.width / baseWidth, first.height / baseHeight, Offset.Zero) {
                        clipRect(0f, 0f, baseWidth, baseHeight) { baseLink.draw(this) }
                    }
                }
            }
        }
        chainLink.record(packed, record)
        if (stationary != null) packStationaryChain(atlas, chain, stationary, record)
        else if (optical == null) {
            val output = assembled ?: context.createGraphicsLayer().also { assembled = it }
            output.clip = true
            // The final filter materializes this packed input; packing alone needs no copy target.
            output.compositingStrategy = CompositingStrategy.Auto
            output.renderEffect = null
            record(output, atlas.size) {
                if (!chain.carriesBase) clipRect(0f, 0f, baseWidth, baseHeight) { drawLayer(capture) }
                translate(region.left.toFloat(), region.top.toFloat()) {
                    clipRect(0f, 0f, extent.width.toFloat(), extent.height.toFloat()) { chainLink.draw(this) }
                }
            }
        }
        recordedPyramid = atlas
        chainExtent = extent
        chainHoldsCapture = holdsCapture
        chainPacksOptical = optical != null
        privateBase = canReplayBase
        pyramidSourceRegions = null
        pyramidContext = environment
        pyramidSource = directSource.takeIf { hardware && directContext == environment }
        pyramidSourceSize = directSource?.size ?: IntSize.Zero
        pyramidSourceEffect = directSource?.renderEffect
    }

    /** [recordStationaryAtlas] for a chain, whose single image already holds every level. */
    private fun packStationaryChain(
        atlas: NativeGlassMipAtlas,
        chain: NativeGlassMipChain,
        frame: StationaryMipTransform,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
    ) {
        val output = assembled ?: context.createGraphicsLayer().also { assembled = it }
        output.clip = true
        output.compositingStrategy = CompositingStrategy.Auto
        output.renderEffect = null
        record(output, atlas.size) {
            atlas.rects.forEachIndexed { index, rect ->
                translate(rect.left.toFloat(), rect.top.toFloat()) {
                    clipRect(0f, 0f, rect.width.toFloat(), rect.height.toFloat()) {
                        frame.transform(this, atlas.baseSize, rect.size) {
                            clipRect(0f, 0f, rect.width.toFloat(), rect.height.toFloat()) {
                                if (index == 0 && !chain.carriesBase) drawLayer(requireNotNull(base))
                                else translate((chain.region.left - rect.left).toFloat(), (chain.region.top - rect.top).toFloat()) {
                                    chainLink.draw(this)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Materialize Stage A optical pre-filter over the padded atlas while bounding its active writes. */
    fun recordTwoRatePyramid(
        atlas: NativeGlassMipAtlas,
        stage: NativeGlassTwoRateOpticalStage,
        record: (GraphicsLayer, IntSize, DrawScope.() -> Unit) -> Unit,
        sourceBlock: DrawScope.() -> Unit,
        inputEffects: List<androidx.compose.ui.graphics.RenderEffect> = emptyList(),
        sourceLayer: GraphicsLayer? = null,
        recordingScope: DrawScope? = null,
        sourceSupport: IntRect? = null,
        privateCapture: Boolean = false,
        sharedPyramid: SharedStaticMipPyramid? = null,
        sharedTranslation: Offset = Offset.Zero,
        sharedPadding: Float = 0f,
        keepBase: Boolean = false,
        stationary: StationaryMipTransform? = null,
    ) {
        val chain = atlas.chain
        // A reprojected frame moves the finished levels, so the optical pass has to stay apart from the blur.
        opticalJoined = sharedPyramid == null && stationary == null && chain != null && stage.composeJoinedEffect != null
        if (opticalJoined) {
            recordChain(atlas, requireNotNull(chain), record, sourceBlock, inputEffects, sourceLayer, recordingScope,
                privateCapture, keepBase, stage)
            return
        }
        val assembledLayer = if (sharedPyramid != null && recordingScope != null && Build.VERSION.SDK_INT >= 33) {
            recordFromSharedPyramid(atlas, sharedPyramid, sharedTranslation, sharedPadding, record, recordingScope)
        } else recordPyramid(
            atlas = atlas,
            record = record,
            sourceBlock = sourceBlock,
            inputEffects = inputEffects,
            sourceLayer = sourceLayer,
            recordingScope = recordingScope,
            sourceSupport = sourceSupport,
            privateCapture = privateCapture,
            keepBase = keepBase,
            stationary = stationary,
        )
        val optical = opticalLayer ?: context.createGraphicsLayer().also { opticalLayer = it }
        optical.clip = true
        optical.compositingStrategy = CompositingStrategy.Offscreen
        optical.renderEffect = stage.composeEffect
        val align = Build.VERSION.SDK_INT >= 36 && pyramidContext?.hardware == true
        val packed = stage.packedConsumerInputSize
        val backing = opticalBacking.resolve(
            IntSize(maxOf(atlas.size.width, packed.width), maxOf(atlas.size.height, packed.height)), alignTo64 = align)
        if (optical.size != backing || opticalAtlasSize != atlas.size || opticalContext != pyramidContext ||
            pyramidContext?.hardware != true
        ) {
            opticalLink.record(assembledLayer, record)
            record(optical, backing) { opticalLink.draw(this) }
            opticalAtlasSize = atlas.size
            opticalContext = pyramidContext
        }
    }

    /** Stage A already packed cropped L0 beside its optical output at the consumer's own coordinates. */
    fun drawTwoRateConsumerInputs(scope: DrawScope, stage: NativeGlassTwoRateOpticalStage) = with(scope) {
        val visible = if (opticalJoined) stage.consumerInputSize else stage.packedConsumerInputSize
        clipRect(0f, 0f, visible.width.toFloat(), visible.height.toFloat()) {
            if (opticalJoined) chainLink.draw(this) else drawLayer(requireNotNull(opticalLayer))
        }
    }

    fun release() {
        retained.forEach(context::releaseGraphicsLayer)
        retained.clear()
        tiles.forEach(context::releaseGraphicsLayer)
        tiles.clear()
        sparseTiles.forEach(context::releaseGraphicsLayer)
        sparseTiles.clear()
        base?.let(context::releaseGraphicsLayer)
        chainLayer?.let(context::releaseGraphicsLayer)
        assembled?.let(context::releaseGraphicsLayer)
        opticalLayer?.let(context::releaseGraphicsLayer)
        controlSource?.let(context::releaseGraphicsLayer)
        sceneInput?.let(context::releaseGraphicsLayer)
        baseLink.release()
        chainLink.release()
        opticalLink.release()
        controlSource = null
        sceneInput = null
        base = null
        assembled = null
        opticalLayer = null
        opticalContext = null
        opticalAtlasSize = IntSize.Zero
        baseBacking.reset()
        opticalBacking.reset()
        chainLayer = null
        chainBacking.reset()
        chainExtent = IntSize.Zero
        chainHoldsCapture = false
        chainPacksOptical = false
        opticalJoined = false
        sharedPyramidBase = null
        privateBase = false
        stationaryFrame = null
        recordedPyramid = null
        pyramidContext = null
        pyramidSource = null
        pyramidSourceRegions = null
        pyramidSourceSize = IntSize.Zero
        pyramidSourceEffect = null
        recordedControl = null
        controlContext = null
        controlInput = null
        controlOutput = null
    }
}

/**
 * Same-frame, GPU-only reconstruction of the recovered discrete downsample pyramid.
 * Production shrinks each pass with its preceding mip's complete input support and packs the
 * completed tiles once. Explicit center/bilinear sampling preserves the recovered grid
 * without a hardware bitmap snapshot or readback. The original full-extent DAG remains
 * available for numeric fixture comparison. Stable grids retain their programs and layers.
 */
internal class NativeGlassMipPyramid(private val shaders: RuntimeShaderCache) {
    private var initialized = false
    private var source: RenderEffect? = null
    private var sourceSize = IntSize.Zero
    private var kernel: NativeGlassMipKernel? = null
    private var lastLevel = -1
    private var cachedLevels = emptyList<NativeGlassMipLevel>()
    private var atlasSource: RenderEffect? = null
    private var atlasKernel: NativeGlassMipKernel? = null
    private var atlasColorManaged = false
    private var atlasNativeGammaStorage = false
    private var atlasAllowHardwareLinearSampling = false
    private var atlasFinalSampleRegion: IntRect? = null
    private var atlasSampleIslands: NativeMipSampleIslands? = null
    private var atlasPreferredOutputSize: IntSize? = null
    private var cachedAtlas: NativeGlassMipAtlas? = null

    /** One unique single-input stage per level; no shared-prefix branch evaluation. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun atlas(
        source: RenderEffect?,
        sourceSize: IntSize,
        maxLod: Float,
        kernel: NativeGlassMipKernel = NativeGlassMipKernel.Compute13Tap,
        colorManaged: Boolean = false,
        nativeGammaStorage: Boolean = colorManaged,
        allowHardwareLinearSampling: Boolean = false,
        finalSampleRegion: IntRect? = null,
        sampleIslands: NativeMipSampleIslands? = null,
        preferredOutputSize: IntSize? = null,
    ): NativeGlassMipAtlas {
        val extent = IntSize(sourceSize.width.coerceAtLeast(1), sourceSize.height.coerceAtLeast(1))
        val requested = ceil(maxLod.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f).toInt()
        var minimum = extent
        var count = 1
        while (count <= requested && (minimum.width > 1 || minimum.height > 1)) {
            minimum = halfSize(minimum)
            count++
        }
        // A single-level source keeps its existing capture path and does not add a conversion pass.
        val storeNativeGamma = colorManaged && nativeGammaStorage && count > 1
        val retained = cachedAtlas
        fun requestedSparseLevels(rects: List<IntRect>) =
            if (finalSampleRegion != null && sampleIslands != null && kernel == NativeGlassMipKernel.Compute13Tap)
                sparseNativeMipLevels(rects, sampleIslands) else null
        if (retained != null && atlasSource === source && atlasKernel == kernel && atlasColorManaged == colorManaged &&
            atlasNativeGammaStorage == storeNativeGamma && atlasAllowHardwareLinearSampling == allowHardwareLinearSampling &&
            (retained.chain != null || atlasFinalSampleRegion == finalSampleRegion) &&
            atlasPreferredOutputSize == preferredOutputSize &&
            retained.baseSize == extent && retained.rects.size == count) {
            // Fractional shape motion may leave every actual raster scissor unchanged. Keep
            // the producer and its private RenderNodes while the final geometry advances.
            if (retained.chain != null || atlasSampleIslands == sampleIslands ||
                requestedSparseLevels(retained.rects) == retained.sparseLevels) {
                atlasSampleIslands = sampleIslands
                return retained
            }
        }
        val continuousRects = ArrayList<IntRect>()
        continuousRects += IntRect(0, 0, extent.width, extent.height)
        var previous = extent
        var continuousX = 0
        while (continuousRects.size <= requested && (previous.width > 1 || previous.height > 1)) {
            previous = halfSize(previous)
            continuousRects += IntRect(continuousX, extent.height,
                continuousX + previous.width, extent.height + previous.height)
            continuousX += previous.width
        }
        fun bounds(rectangles: List<IntRect>) = IntSize(rectangles.maxOf { it.right }, rectangles.maxOf { it.bottom })
        fun area(size: IntSize) = size.width.toLong() * size.height.toLong()
        fun analyticRects(row: Boolean): List<IntRect>? {
            val major = if (row) extent.width else extent.height
            val result = ArrayList<IntRect>(continuousRects.size)
            result += continuousRects[0]
            var previousEnd = 0
            for (index in 1 until continuousRects.size) {
                val remaining = major shr (index - 1)
                if (remaining == 0) return null
                val origin = major - remaining
                val tile = continuousRects[index]
                val length = if (row) tile.width else tile.height
                // The final 1px tile may use the remaining slot after the major axis reaches 1.
                if (origin < previousEnd || length > major - origin) return null
                val x = if (row) origin else extent.width
                val y = if (row) extent.height else origin
                result += IntRect(x, y, x + tile.width, y + tile.height)
                previousEnd = origin + length
            }
            return result
        }
        var selectedRects: List<IntRect> = continuousRects
        var atlasSize = bounds(continuousRects)
        val originalArea = area(atlasSize)
        var regularMipRow: Boolean? = null
        if (maxOf(extent.width, extent.height) <= 65536) {
            for (row in listOf(true, false)) {
                val candidate = analyticRects(row) ?: continue
                val candidateSize = bounds(candidate)
                val candidateArea = area(candidateSize)
                if (candidateArea <= originalArea) {
                    val better = if (preferredOutputSize != null) {
                        val candidateConsumerArea = area(IntSize(
                            maxOf(candidateSize.width, preferredOutputSize.width),
                            maxOf(candidateSize.height, preferredOutputSize.height),
                        ))
                        val currentConsumerArea = area(IntSize(
                            maxOf(atlasSize.width, preferredOutputSize.width),
                            maxOf(atlasSize.height, preferredOutputSize.height),
                        ))
                        regularMipRow == null || candidateConsumerArea < currentConsumerArea ||
                            (candidateConsumerArea == currentConsumerArea && candidateArea < area(atlasSize))
                    } else {
                        regularMipRow == null || candidateArea < area(atlasSize)
                    }
                    if (better) {
                        selectedRects = candidate
                        atlasSize = candidateSize
                        regularMipRow = row
                    }
                }
            }
        }
        val rects = selectedRects
        // Use HWUI's hardware bilinear sampler in linear working space, then decode once per tap
        // instead of 4x manual texel fetches + 4x color-space decodes; transparent-border kernels keep 4 taps.
        val textureHardwareLinear = allowHardwareLinearSampling && !kernel.clampToZero
        val useQuarterAreaTiles = !storeNativeGamma && textureHardwareLinear &&
            kernel.outputGridOffsets && kernel.halfArithmetic && rects.size > 1
        // Forwarding passes always hold complete levels.
        val consumerRegions = if (!useQuarterAreaTiles && finalSampleRegion != null && rects.size > 1)
            nativeMipConsumerRegions(rects, finalSampleRegion) else null
        val sparseLevels = if (useQuarterAreaTiles) null else requestedSparseLevels(rects)
        val textureSource = if (storeNativeGamma) {
            val program = shaders.obtainRuntimeShader("Glasmio.NativeMip.nativeGammaStorage", NativeAtlasEncodeStorageShader)
                .asAndroidRuntimeShader()
            val conversion = RenderEffect.createRuntimeShaderEffect(program, "content")
            source?.let { RenderEffect.createChainEffect(conversion, it) } ?: conversion
        } else source
        val compatibilityProducer = {
            var effect = textureSource
            val stages = ArrayList<RenderEffect>()
            textureSource?.let(stages::add)
            for (index in 1 until rects.size) {
                val input = rects[index - 1]
                val output = rects[index]
                val program = shaders.obtainRuntimeShader("Glasmio.NativeMip.atlas.$colorManaged.$storeNativeGamma.$index",
                    if (colorManaged && !storeNativeGamma) NativeMipAtlasManagedDownsampleShader else NativeMipAtlasDownsampleShader)
                    .asAndroidRuntimeShader()
                program.setFloatUniform("nativeMipBaseSize", extent.width.toFloat(), extent.height.toFloat())
                program.setFloatUniform("nativeMipLevelSize", input.width.toFloat(), input.height.toFloat())
                program.setFloatUniform("nativeMipClampZero", if (kernel.clampToZero) 1f else 0f)
                program.setFloatUniform("nativeMipAtlasInputOrigin", input.left.toFloat(), input.top.toFloat())
                program.setFloatUniform("nativeMipAtlasOutputRect", output.left.toFloat(), output.top.toFloat(),
                    output.width.toFloat(), output.height.toFloat())
                program.setFloatUniform("nativeMipCenterScale",
                    if (kernel.oddQuadExpansion && input.width > 1) output.width * 2f / input.width else 1f,
                    if (kernel.oddQuadExpansion && input.height > 1) output.height * 2f / input.height else 1f)
                program.setFloatUniform("nativeMipKernelOffsets", kernel.innerOffset, kernel.outerOffset)
                program.setFloatUniform("nativeMipKernelWeights", kernel.centerWeight, kernel.innerWeight,
                    kernel.diagonalWeight, kernel.outerWeight)
                program.setFloatUniform("nativeMipKernelMode", if (kernel.outputGridOffsets) 1f else 0f,
                    if (kernel.halfArithmetic) 1f else 0f, if (kernel.flushSmallRgb) 1f else 0f)
                program.setFloatUniform("nativeMipAtlasFirstStage", if (index == 1) 1f else 0f)
                val stage = RenderEffect.createRuntimeShaderEffect(program, "content")
                stages += stage
                effect = effect?.let { RenderEffect.createChainEffect(stage, it) } ?: stage
            }
            NativeGlassMipProducer(effect, stages)
        }
        val textureStages = ArrayList<RenderEffect>(rects.size - 1)
        val chain = if (useQuarterAreaTiles) {
            val carriesBase = area(extent) <= MaxForwardedBasePixels
            // L1 starts both strips, so the region's origin is also L1's origin.
            val region = if (carriesBase) IntRect(0, 0, atlasSize.width, atlasSize.height)
                else IntRect(rects[1].left, rects[1].top, atlasSize.width, atlasSize.height)
            var filter: RenderEffect? = null
            fun append(pass: RenderEffect) {
                filter = filter?.let { RenderEffect.createChainEffect(pass, it) } ?: pass
            }
            if (!carriesBase) {
                val output = rects[1]
                val quarterShader = shaders.obtainRuntimeShader(
                    "Glasmio.NativeMip.quarter8.$colorManaged.${kernel.flushSmallRgb}",
                    nativeMipQuarter8TapShader(colorManaged = colorManaged, flushSmallRgb = kernel.flushSmallRgb),
                ).asAndroidRuntimeShader()
                quarterShader.setFloatUniform("nativeMipOutputSize", output.width.toFloat(), output.height.toFloat())
                append(RenderEffect.createRuntimeShaderEffect(quarterShader, "content"))
            }
            val forward = shaders.obtainRuntimeShader(
                "Glasmio.NativeMip.forward13.$colorManaged.${kernel.flushSmallRgb}",
                nativeMipForwardShader(colorManaged = colorManaged, flushSmallRgb = kernel.flushSmallRgb),
            ).asAndroidRuntimeShader()
            fun place(name: String, rect: IntRect) = forward.setFloatUniform(name,
                (rect.left - region.left).toFloat(), (rect.top - region.top).toFloat(),
                rect.width.toFloat(), rect.height.toFloat())
            for (index in (if (carriesBase) 1 else 2) until rects.size) {
                place("nativeMipInput", rects[index - 1])
                place("nativeMipOutput", rects[index])
                append(RenderEffect.createRuntimeShaderEffect(forward, "content"))
            }
            NativeGlassMipChain(carriesBase, region, requireNotNull(filter))
        } else null
        if (chain == null) {
            val textureMode = "${kernel.outputGridOffsets}.${kernel.halfArithmetic}.${kernel.flushSmallRgb}.${kernel.clampToZero}"
            val textureProgramKey = "$colorManaged.$storeNativeGamma.$textureMode.linear=$textureHardwareLinear"
            val texture = if (rects.size > 1) {
                val textureProgram = kernel.textureProgram(colorManaged && !storeNativeGamma, textureHardwareLinear)
                shaders.obtainRuntimeShader("Glasmio.NativeMip.texture.$textureProgramKey", textureProgram)
                    .asAndroidRuntimeShader().apply {
                        setFloatUniform("nativeMipClampZero", if (kernel.clampToZero) 1f else 0f)
                        setFloatUniform("nativeMipKernelOffsets", kernel.innerOffset, kernel.outerOffset)
                        setFloatUniform("nativeMipKernelWeights", kernel.centerWeight, kernel.innerWeight,
                            kernel.diagonalWeight, kernel.outerWeight)
                        setFloatUniform("nativeMipKernelMode", if (kernel.outputGridOffsets) 1f else 0f,
                            if (kernel.halfArithmetic) 1f else 0f, if (kernel.flushSmallRgb) 1f else 0f)
                    }
            } else null
            if (texture != null) for (index in 1 until rects.size) {
                val input = rects[index - 1]
                val output = rects[index]
                texture.setFloatUniform("nativeMipBaseSize", input.width.toFloat(), input.height.toFloat())
                texture.setFloatUniform("nativeMipLevelSize", input.width.toFloat(), input.height.toFloat())
                texture.setFloatUniform("nativeMipOutputSize", output.width.toFloat(), output.height.toFloat())
                texture.setFloatUniform("nativeMipCenterScale",
                    if (kernel.oddQuadExpansion && input.width > 1) output.width * 2f / input.width else 1f,
                    if (kernel.oddQuadExpansion && input.height > 1) output.height * 2f / input.height else 1f)
                textureStages += RenderEffect.createRuntimeShaderEffect(texture, "content")
            }
        }
        atlasSource = source
        atlasKernel = kernel
        atlasColorManaged = colorManaged
        atlasNativeGammaStorage = storeNativeGamma
        atlasAllowHardwareLinearSampling = allowHardwareLinearSampling
        atlasFinalSampleRegion = finalSampleRegion
        atlasSampleIslands = sampleIslands
        atlasPreferredOutputSize = preferredOutputSize
        return NativeGlassMipAtlas(extent, atlasSize, rects, null, colorManaged, emptyList(),
            textureStages, textureSource, nativeGammaStorage = storeNativeGamma,
            regularMipRow = regularMipRow,
            allowHardwareLinearSampling = allowHardwareLinearSampling,
            consumerRegions = consumerRegions, sparseLevels = sparseLevels,
            canPropagateSourceBounds = kernel == NativeGlassMipKernel.Compute13Tap && textureSource == null,
            quarterAreaTiles = useQuarterAreaTiles, chain = chain,
            compatibilityProducer = compatibilityProducer).also { cachedAtlas = it }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun levels(
        source: RenderEffect?,
        sourceSize: IntSize,
        maxLod: Float,
        kernel: NativeGlassMipKernel = NativeGlassMipKernel.Compute13Tap,
    ): List<NativeGlassMipLevel> {
        val extent = IntSize(sourceSize.width.coerceAtLeast(1), sourceSize.height.coerceAtLeast(1))
        val required = ceil(maxLod.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f).toInt()
        var finalSize = extent
        var levelCount = 0
        while (levelCount < required && (finalSize.width > 1 || finalSize.height > 1)) {
            finalSize = halfSize(finalSize)
            levelCount++
        }
        if (initialized && this.source === source && this.sourceSize == extent &&
            this.kernel == kernel && lastLevel == levelCount) return cachedLevels

        val result = ArrayList<NativeGlassMipLevel>(levelCount + 1)
        result += NativeGlassMipLevel(0, extent, source, extent, levelCount)
        var previousSize = extent
        var previousEffect = source
        for (index in 1..levelCount) {
            val size = halfSize(previousSize)
            val program = shaders.obtainRuntimeShader("Glasmio.NativeMip.downsample.$index", NativeMipDownsampleShader)
                .asAndroidRuntimeShader()
            program.setFloatUniform("nativeMipBaseSize", extent.width.toFloat(), extent.height.toFloat())
            program.setFloatUniform("nativeMipLevelSize", previousSize.width.toFloat(), previousSize.height.toFloat())
            program.setFloatUniform("nativeMipClampZero", if (kernel.clampToZero) 1f else 0f)
            program.setFloatUniform("nativeMipOutputSize", size.width.toFloat(), size.height.toFloat())
            // The fragment fallback expands odd-size quads but keeps the original surface
            // projection and source UVs. Its centers are (2 * index + 1) / previousSize.
            program.setFloatUniform("nativeMipCenterScale",
                if (kernel.oddQuadExpansion && previousSize.width > 1) size.width * 2f / previousSize.width else 1f,
                if (kernel.oddQuadExpansion && previousSize.height > 1) size.height * 2f / previousSize.height else 1f)
            program.setFloatUniform("nativeMipKernelOffsets", kernel.innerOffset, kernel.outerOffset)
            program.setFloatUniform("nativeMipKernelWeights", kernel.centerWeight, kernel.innerWeight,
                kernel.diagonalWeight, kernel.outerWeight)
            program.setFloatUniform("nativeMipKernelMode", if (kernel.outputGridOffsets) 1f else 0f,
                if (kernel.halfArithmetic) 1f else 0f, if (kernel.flushSmallRgb) 1f else 0f)
            val downsample = RenderEffect.createRuntimeShaderEffect(program, "content")
            val effect = previousEffect?.let { RenderEffect.createChainEffect(downsample, it) } ?: downsample
            result += NativeGlassMipLevel(index, size, effect, extent, levelCount)
            previousSize = size
            previousEffect = effect
        }
        this.source = source
        this.sourceSize = extent
        this.kernel = kernel
        lastLevel = levelCount
        cachedLevels = result
        initialized = true
        return cachedLevels
    }

    fun reset() {
        initialized = false
        source = null
        sourceSize = IntSize.Zero
        kernel = null
        lastLevel = -1
        cachedLevels = emptyList()
        atlasSource = null
        atlasKernel = null
        atlasColorManaged = false
        atlasNativeGammaStorage = false
        atlasAllowHardwareLinearSampling = false
        cachedAtlas = null
    }

    private fun halfSize(size: IntSize) = IntSize((size.width / 2).coerceAtLeast(1), (size.height / 2).coerceAtLeast(1))
}

/** Common discrete texture reconstruction, independent of the field/ray/material composition. */
private const val NativeMipGridFunctions = """
uniform shader content;
uniform float2 nativeMipBaseSize;
uniform float2 nativeMipLevelSize;
uniform float nativeMipClampZero;
float4 nativeMipTexel(float2 index) {
    if (nativeMipClampZero > .5 && (index.x < 0.0 || index.y < 0.0
        || index.x >= nativeMipLevelSize.x || index.y >= nativeMipLevelSize.y)) return float4(0.0);
    float2 bounded = clamp(index, float2(0.0), nativeMipLevelSize - 1.0);
    return float4(content.eval((bounded + .5) * nativeMipBaseSize / nativeMipLevelSize));
}
float4 nativeMipBilinear(float2 coordinate) {
    float2 pixel = coordinate / nativeMipBaseSize * nativeMipLevelSize - .5;
    if (nativeMipClampZero < .5) pixel = clamp(pixel, float2(0.0), nativeMipLevelSize - 1.0);
    float2 index = floor(pixel);
    float2 fraction = pixel - index;
    float4 upper = mix(nativeMipTexel(index), nativeMipTexel(index + float2(1.0, 0.0)), fraction.x);
    float4 lower = mix(nativeMipTexel(index + float2(0.0, 1.0)), nativeMipTexel(index + 1.0), fraction.x);
    return mix(upper, lower, fraction.y);
}
"""

/**
 * Prepend to a per-level ray/fill program. The caller owns native sampling footprints and
 * adds the branches with PLUS; the normalized triangular weights implement trilinear LOD.
 */
internal const val NativeGlassMipSamplingFunctions = NativeMipGridFunctions + """
uniform float nativeMipLevel;
uniform float nativeMipLastLevel;
float nativeGlassLod(float radius) {
    float scaledRadius = max(radius, 0.0) * 1.6;
    return max(log2(scaledRadius < 2.0 ? 1.0 + scaledRadius * .5 : scaledRadius), 0.0);
}
float nativeMipWeight(float lod) {
    return max(1.0 - abs(clamp(lod, 0.0, nativeMipLastLevel) - nativeMipLevel), 0.0);
}
"""

private const val NativeMipKernelUniforms = """
uniform float4 nativeMipKernelWeights;
uniform float3 nativeMipKernelMode;
"""

/** The native kernels use unrolled 13-tap sampling with preserved accumulation orders and precision. */
private const val NativeMipHalfKernelBody = """
    half4 axisInner = half4(nativeMipBilinear(center + float2(0.0, -inner.y))) + half4(nativeMipBilinear(center + float2(-inner.x, 0.0)));
    axisInner = axisInner + half4(nativeMipBilinear(center + float2(0.0, inner.y)));
    axisInner = axisInner + half4(nativeMipBilinear(center + float2(inner.x, 0.0)));
    half4 value = axisInner * half(nativeMipKernelWeights.y) + half4(nativeMipBilinear(center)) * half(nativeMipKernelWeights.x);
    half4 diagonal = half4(nativeMipBilinear(center - inner)) + half4(nativeMipBilinear(center + float2(-inner.x, inner.y)));
    diagonal = diagonal + half4(nativeMipBilinear(center + float2(inner.x, -inner.y)));
    diagonal = diagonal + half4(nativeMipBilinear(center + inner));
    value = value + diagonal * half(nativeMipKernelWeights.z);
    half4 axisOuter = half4(nativeMipBilinear(center + float2(-outer.x, 0.0))) + half4(nativeMipBilinear(center + float2(0.0, -outer.y)));
    axisOuter = axisOuter + half4(nativeMipBilinear(center + float2(0.0, outer.y)));
    axisOuter = axisOuter + half4(nativeMipBilinear(center + float2(outer.x, 0.0)));
    value = value + axisOuter * half(nativeMipKernelWeights.w);
"""

private const val NativeMipHalfKernelFlush = """
            value.rgb = half3(abs(float(value.r)) < .00010001659393310547 ? 0.0 : float(value.r),
                abs(float(value.g)) < .00010001659393310547 ? 0.0 : float(value.g),
                abs(float(value.b)) < .00010001659393310547 ? 0.0 : float(value.b));
"""

private const val NativeMipFloatKernelBody = """
    float4 value = nativeMipBilinear(center) * nativeMipKernelWeights.x;
    float4 axisInner = nativeMipBilinear(center + float2(-inner.x, 0.0)) + nativeMipBilinear(center + float2(inner.x, 0.0))
        + nativeMipBilinear(center + float2(0.0, -inner.y)) + nativeMipBilinear(center + float2(0.0, inner.y));
    value = value + axisInner * nativeMipKernelWeights.y;
    float4 diagonal = nativeMipBilinear(center - inner) + nativeMipBilinear(center + inner)
        + nativeMipBilinear(center + float2(-inner.x, inner.y)) + nativeMipBilinear(center + float2(inner.x, -inner.y));
    value = value + diagonal * nativeMipKernelWeights.z;
    float4 axisOuter = nativeMipBilinear(center + float2(-outer.x, 0.0)) + nativeMipBilinear(center + float2(outer.x, 0.0))
        + nativeMipBilinear(center + float2(0.0, -outer.y)) + nativeMipBilinear(center + float2(0.0, outer.y));
    return half4(value + axisOuter * nativeMipKernelWeights.w);
"""

private const val NativeMipKernelFunctions = NativeMipKernelUniforms + """
half4 nativeMipKernel(float2 center, float2 inner, float2 outer) {
    if (nativeMipKernelMode.y > .5) {
""" + NativeMipHalfKernelBody + """
        if (nativeMipKernelMode.z > .5) {
""" + NativeMipHalfKernelFlush + """
        }
        return value;
    }
""" + NativeMipFloatKernelBody + """
}
"""

/** Loop-structured 13-tap half kernel keeping a single managed decode site for fast HDR cold compiles. */
private const val NativeMipHalfKernelManagedLoopBody = """
    half4 value = half4(0.0);
    for (int tap = 0; tap < 13; ++tap) {
        float2 delta = float2(0.0);
        half w = half(nativeMipKernelWeights.x);
        if (tap < 4) {
            delta = tap == 0 ? float2(0.0, -inner.y)
                : (tap == 1 ? float2(-inner.x, 0.0)
                : (tap == 2 ? float2(0.0, inner.y) : float2(inner.x, 0.0)));
            w = half(nativeMipKernelWeights.y);
        } else if (tap > 4) {
            if (tap < 9) {
                delta = float2((tap == 5 || tap == 6) ? -inner.x : inner.x,
                    (tap == 5 || tap == 7) ? -inner.y : inner.y);
                w = half(nativeMipKernelWeights.z);
            } else {
                delta = tap == 9 ? float2(-outer.x, 0.0)
                    : (tap == 10 ? float2(0.0, -outer.y)
                    : (tap == 11 ? float2(0.0, outer.y) : float2(outer.x, 0.0)));
                w = half(nativeMipKernelWeights.w);
            }
        }
        value += half4(nativeMipBilinear(center + delta)) * w;
    }
"""

/** Only the private texture producer has a statically known arithmetic/flush mode. */
private fun nativeMipTextureKernelFunctions(
    halfArithmetic: Boolean,
    flushSmallRgb: Boolean,
    sharedManagedLoop: Boolean = false,
): String =
    NativeMipKernelUniforms + """
half4 nativeMipKernel(float2 center, float2 inner, float2 outer) {
""" + (if (halfArithmetic) (if (sharedManagedLoop) NativeMipHalfKernelManagedLoopBody else NativeMipHalfKernelBody) +
        (if (flushSmallRgb) NativeMipHalfKernelFlush else "") + "    return value;\n"
    else NativeMipFloatKernelBody) + "}\n"

private const val NativeMipDownsampleShader = NativeMipGridFunctions + NativeMipKernelFunctions + """
uniform float2 nativeMipOutputSize;
uniform float2 nativeMipCenterScale;
uniform float2 nativeMipKernelOffsets;
half4 main(float2 coordinate) {
    float2 index = clamp(floor(coordinate / nativeMipBaseSize * nativeMipOutputSize),
        float2(0.0), nativeMipOutputSize - 1.0);
    float2 center = (index + .5) * nativeMipBaseSize / nativeMipOutputSize * nativeMipCenterScale;
    float2 grid = nativeMipKernelMode.x > .5 ? nativeMipOutputSize : nativeMipLevelSize;
    return nativeMipKernel(center, nativeMipKernelOffsets.x * nativeMipBaseSize / grid,
        nativeMipKernelOffsets.y * nativeMipBaseSize / grid);
}
"""

private const val NativeAtlasRawColorFunctions = """
float4 nativeAtlasDecode(float4 value) { return value; }
float4 nativeAtlasEncode(float4 value) { return value; }
float4 nativeAtlasEncodeRelative(float4 relative, float4 backdrop) { return relative; }
"""

private const val NativeAtlasManagedEncodeFunctions = """
float4 nativeAtlasEncode(float4 value) { return glassNativeGammaToWorkingPremul(value); }
float4 nativeAtlasEncodeRelative(float4 relative, float4 backdrop) {
    // Share one managed encode site across the opaque, actual and backdrop paths.
    bool singlePass = relative.a == 1.0 ||
        (backdrop.r == 0.0 && backdrop.g == 0.0 && backdrop.b == 0.0 && backdrop.a == 0.0);
    float4 actualWorking = float4(0.0);
    float4 backdropWorking = float4(0.0);
    for (int i = 0; i < 2; ++i) {
        float4 sampleInput = i == 0
            ? (singlePass ? relative : relative + backdrop * (1.0 - relative.a))
            : backdrop;
        float4 encoded = nativeAtlasEncode(sampleInput);
        if (i == 0) {
            if (singlePass) return encoded;
            actualWorking = encoded;
        } else {
            backdropWorking = encoded;
        }
    }
    return float4(actualWorking.rgb - backdropWorking.rgb * (1.0 - relative.a), relative.a);
}
"""

private const val NativeAtlasManagedColorFunctions = GlassColorSpaceShaderFunctions + """
float4 nativeAtlasDecode(float4 value) { return glassWorkingToNativeGammaPremul(value); }
""" + NativeAtlasManagedEncodeFunctions

private const val NativeAtlasNativeGammaColorFunctions = GlassColorSpaceShaderFunctions + """
float4 nativeAtlasDecode(float4 value) { return value; }
""" + NativeAtlasManagedEncodeFunctions

private const val NativeAtlasEncodeStorageShader = GlassColorSpaceShaderFunctions + """
uniform shader content;
half4 main(float2 p) {
    return half4(glassWorkingToNativeGammaPremul(float4(content.eval(p))));
}
"""

internal fun nativeGlassAtlasColorFunctions(managed: Boolean): String =
    if (managed) NativeAtlasManagedColorFunctions else NativeAtlasRawColorFunctions

private const val NativeMipAtlasGridFunctions = """
uniform shader content;
uniform float2 nativeMipBaseSize;
uniform float2 nativeMipLevelSize;
uniform float nativeMipClampZero;
uniform float2 nativeMipAtlasInputOrigin;
float4 nativeMipTexel(float2 index) {
    if (nativeMipClampZero > .5 && (index.x < 0.0 || index.y < 0.0
        || index.x >= nativeMipLevelSize.x || index.y >= nativeMipLevelSize.y)) return float4(0.0);
    float2 bounded = clamp(index, float2(0.0), nativeMipLevelSize - 1.0);
    float4 sampled = float4(content.eval(nativeMipAtlasInputOrigin + bounded + .5));
    return nativeAtlasDecode(sampled);
}
float4 nativeMipBilinear(float2 coordinate) {
    float2 pixel = coordinate / nativeMipBaseSize * nativeMipLevelSize - .5;
    if (nativeMipClampZero < .5) pixel = clamp(pixel, float2(0.0), nativeMipLevelSize - 1.0);
    float2 index = floor(pixel);
    float2 fraction = pixel - index;
    float4 upper = mix(nativeMipTexel(index), nativeMipTexel(index + float2(1.0, 0.0)), fraction.x);
    float4 lower = mix(nativeMipTexel(index + float2(0.0, 1.0)), nativeMipTexel(index + 1.0), fraction.x);
    return mix(upper, lower, fraction.y);
}
"""

private const val NativeMipAtlasDownsampleMain = """
uniform float4 nativeMipAtlasOutputRect;
uniform float2 nativeMipCenterScale;
uniform float2 nativeMipKernelOffsets;
uniform float nativeMipAtlasFirstStage;
half4 main(float2 coordinate) {
    float2 local = coordinate - nativeMipAtlasOutputRect.xy;
    if (local.x < 0.0 || local.y < 0.0
        || local.x >= nativeMipAtlasOutputRect.z || local.y >= nativeMipAtlasOutputRect.w) {
        if (nativeMipAtlasFirstStage > .5 && (coordinate.x >= nativeMipBaseSize.x
            || coordinate.y >= nativeMipBaseSize.y)) return half4(0.0);
        return content.eval(coordinate);
    }
    float2 index = floor(local);
    float2 center = (index + .5) * nativeMipBaseSize / nativeMipAtlasOutputRect.zw * nativeMipCenterScale;
    float2 grid = nativeMipKernelMode.x > .5 ? nativeMipAtlasOutputRect.zw : nativeMipLevelSize;
    half4 value = nativeMipKernel(center, nativeMipKernelOffsets.x * nativeMipBaseSize / grid,
        nativeMipKernelOffsets.y * nativeMipBaseSize / grid);
    return half4(nativeAtlasEncode(float4(value)));
}
"""

private const val NativeMipAtlasDownsampleShader = NativeAtlasRawColorFunctions + NativeMipAtlasGridFunctions +
    NativeMipKernelFunctions + NativeMipAtlasDownsampleMain
private const val NativeMipAtlasManagedDownsampleShader = NativeAtlasManagedColorFunctions + NativeMipAtlasGridFunctions +
    NativeMipKernelFunctions + NativeMipAtlasDownsampleMain

/** Real-sized intermediate textures keep every recovered tap on its original discrete grid. */
private fun nativeMipTextureGridFunctions(
    clampToZero: Boolean,
    hardwareLinear: Boolean,
    sharedManagedLoop: Boolean = false,
): String = """
uniform shader content;
uniform float2 nativeMipBaseSize;
uniform float2 nativeMipLevelSize;
uniform float nativeMipClampZero;
float4 nativeMipTexel(float2 index) {
""" + (if (clampToZero) """
    if (index.x < 0.0 || index.y < 0.0
        || index.x >= nativeMipLevelSize.x || index.y >= nativeMipLevelSize.y) return float4(0.0);
""" else "") + """
    float2 bounded = clamp(index, float2(0.0), nativeMipLevelSize - 1.0);
    return nativeAtlasDecode(float4(content.eval(bounded + .5)));
}
float4 nativeMipBilinear(float2 coordinate) {
    float2 pixel = coordinate - .5;
""" + (if (clampToZero) "" else """
    pixel = clamp(pixel, float2(0.0), nativeMipLevelSize - 1.0);
""") + (if (hardwareLinear) """
    return nativeAtlasDecode(float4(content.eval(pixel + .5)));
""" else if (sharedManagedLoop) """
    float2 index = floor(pixel);
    float2 fraction = pixel - index;
    float4 left = float4(0.0), upper = float4(0.0), lower = float4(0.0);
    for (int corner = 0; corner < 4; ++corner) {
        bool right = corner == 1 || corner == 3;
        float2 offset = float2(right ? 1.0 : 0.0, corner >= 2 ? 1.0 : 0.0);
        float4 value = nativeMipTexel(index + offset);
        if (!right) left = value;
        else if (corner == 1) upper = mix(left, value, fraction.x);
        else lower = mix(left, value, fraction.x);
    }
    return mix(upper, lower, fraction.y);
""" else """
    float2 index = floor(pixel);
    float2 fraction = pixel - index;
    float4 upper = mix(nativeMipTexel(index), nativeMipTexel(index + float2(1.0, 0.0)), fraction.x);
    float4 lower = mix(nativeMipTexel(index + float2(0.0, 1.0)), nativeMipTexel(index + 1.0), fraction.x);
    return mix(upper, lower, fraction.y);
""") + """
}
"""
/**
 * Exact 8-tap hardware-bilinear Compute13Tap kernel over an already half-scaled output-resolution tile.
 * The 9 inner taps (center=0.10547, 4x inner=0.09021, 4x diag=0.07709) factor to 4 bilinear fetches
 * at (±0.6309772, ±0.6309772) with weight 0.19366455 (max tap delta <= 0.00002, < 0.005/255).
 * In color-managed (HDR/WCG) mode, a compact loop keeps a single decode site for fast cold compiles.
 */
internal val regularMipForwardProgram get() = nativeMipForwardShader(colorManaged = false, flushSmallRgb = true)
internal val regularMipQuarterProgram get() = nativeMipQuarter8TapShader(colorManaged = false, flushSmallRgb = true)

private fun nativeMipQuarter8TapShader(colorManaged: Boolean, flushSmallRgb: Boolean): String =
    if (colorManaged) {
        nativeGlassAtlasColorFunctions(managed = true) + """
uniform shader content;
uniform float2 nativeMipOutputSize;
half4 main(float2 p) {
    if (p.x < 0.0 || p.y < 0.0 || p.x >= nativeMipOutputSize.x || p.y >= nativeMipOutputSize.y)
        return half4(0.0);
    float2 lo = float2(0.5);
    float2 hi = max(nativeMipOutputSize - float2(0.5), lo);
    const float a = 0.6309772;
    half4 value = half4(0.0);
    for (int tap = 0; tap < 8; ++tap) {
        float2 d;
        half w;
        if (tap < 4) {
            d = float2((tap == 0 || tap == 2) ? -a : a, tap < 2 ? -a : a);
            w = half(0.19366455);
        } else {
            d = tap == 4 ? float2(-2.0, 0.0)
              : (tap == 5 ? float2(0.0, -2.0)
              : (tap == 6 ? float2(0.0, 2.0) : float2(2.0, 0.0)));
            w = half(0.05633544921875);
        }
        value += half4(nativeAtlasDecode(float4(content.eval(clamp(p + d, lo, hi))))) * w;
    }
""" + (if (flushSmallRgb) NativeMipHalfKernelFlush else "") + """
    return half4(nativeAtlasEncode(float4(value)));
}
"""
    } else """
uniform shader content;
uniform float2 nativeMipOutputSize;
half4 main(float2 p) {
    if (p.x < 0.0 || p.y < 0.0 || p.x >= nativeMipOutputSize.x || p.y >= nativeMipOutputSize.y)
        return half4(0.0);
    float2 lo = float2(0.5);
    float2 hi = max(nativeMipOutputSize - float2(0.5), lo);
    const float a = 0.6309772;
    half4 diag = content.eval(clamp(p + float2(-a, -a), lo, hi))
               + content.eval(clamp(p + float2( a, -a), lo, hi))
               + content.eval(clamp(p + float2(-a,  a), lo, hi))
               + content.eval(clamp(p + float2( a,  a), lo, hi));
    half4 outer = content.eval(clamp(p + float2(-2.0,  0.0), lo, hi))
                + content.eval(clamp(p + float2( 0.0, -2.0), lo, hi))
                + content.eval(clamp(p + float2( 0.0,  2.0), lo, hi))
                + content.eval(clamp(p + float2( 2.0,  0.0), lo, hi));
    half4 value = diag * half(0.19366455) + outer * half(0.05633544921875);
""" + (if (flushSmallRgb) NativeMipHalfKernelFlush else "") + """
    return value;
}
"""

/**
 * The same kernel as [nativeMipQuarter8TapShader], written as its 13 discrete taps. Each tap is the hardware
 * bilinear shrink of the preceding level, and clamping output cells keeps every footprint inside that level.
 * Texels outside the new level pass through unchanged.
 */
private fun nativeMipForwardShader(colorManaged: Boolean, flushSmallRgb: Boolean): String =
    (if (colorManaged) nativeGlassAtlasColorFunctions(managed = true) else "") + """
uniform shader content;
uniform float4 nativeMipInput;
uniform float4 nativeMipOutput;
half4 main(float2 p) {
    float2 local = p - nativeMipOutput.xy;
    if (local.x < 0.0 || local.y < 0.0 || local.x >= nativeMipOutput.z || local.y >= nativeMipOutput.w)
        return content.eval(p);
    float2 cell = floor(local);
    float2 last = nativeMipOutput.zw - 1.0;
    float2 ratio = nativeMipInput.zw / nativeMipOutput.zw;
    float2 origin = nativeMipInput.xy + .5 * ratio;
""" + (if (colorManaged) """
    half4 value = half4(0.0);
    // One decode site keeps the color-managed program small.
    for (int tap = 0; tap < 13; ++tap) {
        float2 d = float2(0.0);
        half w = half(.10546875);
        if (tap > 0 && tap < 9) {
            float side = (tap == 1 || tap == 3 || tap == 5 || tap == 7) ? -1.0 : 1.0;
            d = tap < 3 ? float2(side, 0.0) : (tap < 5 ? float2(0.0, side) : float2(side, tap < 7 ? -1.0 : 1.0));
            w = tap < 5 ? half(.0902099609375) : half(.07708740234375);
        } else if (tap > 8) {
            float side = (tap == 9 || tap == 11) ? -2.0 : 2.0;
            d = tap < 11 ? float2(side, 0.0) : float2(0.0, side);
            w = half(.05633544921875);
        }
        float2 index = clamp(cell + d, float2(0.0), last);
        value += half4(nativeAtlasDecode(float4(content.eval(origin + index * ratio)))) * w;
    }
""" else """
    float2 c = origin + cell * ratio;
    float2 a = origin + max(cell - 1.0, float2(0.0)) * ratio;
    float2 b = origin + min(cell + 1.0, last) * ratio;
    float2 f = origin + max(cell - 2.0, float2(0.0)) * ratio;
    float2 g = origin + min(cell + 2.0, last) * ratio;
    half4 axis = content.eval(float2(a.x, c.y)) + content.eval(float2(b.x, c.y))
               + content.eval(float2(c.x, a.y)) + content.eval(float2(c.x, b.y));
    half4 diag = content.eval(a) + content.eval(float2(b.x, a.y))
               + content.eval(float2(a.x, b.y)) + content.eval(b);
    half4 outer = content.eval(float2(f.x, c.y)) + content.eval(float2(g.x, c.y))
                + content.eval(float2(c.x, f.y)) + content.eval(float2(c.x, g.y));
    half4 value = content.eval(c) * half(.10546875) + axis * half(.0902099609375)
                + diag * half(.07708740234375) + outer * half(.05633544921875);
""") + (if (flushSmallRgb) NativeMipHalfKernelFlush else "") +
        (if (colorManaged) "    return half4(nativeAtlasEncode(float4(value)));\n}\n" else "    return value;\n}\n")

private fun nativeMipTextureDownsampleMain(outputGridOffsets: Boolean): String = """
uniform float2 nativeMipOutputSize;
uniform float2 nativeMipCenterScale;
uniform float2 nativeMipKernelOffsets;
half4 main(float2 p) {
    if (p.x < 0.0 || p.y < 0.0 || p.x >= nativeMipOutputSize.x || p.y >= nativeMipOutputSize.y)
        return half4(0.0);
    float2 index = floor(p);
    float2 center = (index + .5) * nativeMipBaseSize / nativeMipOutputSize * nativeMipCenterScale;
    float2 grid = ${if (outputGridOffsets) "nativeMipOutputSize" else "nativeMipLevelSize"};
    half4 value = nativeMipKernel(center, nativeMipKernelOffsets.x * nativeMipBaseSize / grid,
        nativeMipKernelOffsets.y * nativeMipBaseSize / grid);
    return half4(nativeAtlasEncode(float4(value)));
}
"""

/** Native source sampler: each tile clamps independently, then the two integer LODs mix. */
private const val NativeAtlasSamplingUniforms = """
uniform shader content;
uniform float2 nativeAtlasBaseSize;
uniform float4 nativeAtlasRects[32];
uniform float nativeAtlasLastLevel;
uniform float nativeAtlasMipRow;
"""

private const val NativeAtlasRectLookup = """float4 nativeAtlasRect(int level) {
    if (level == 0) return nativeAtlasRects[0];
    if (level == 1) return nativeAtlasRects[1];
    if (level == 2) return nativeAtlasRects[2];
    if (level == 3) return nativeAtlasRects[3];
    if (level == 4) return nativeAtlasRects[4];
    if (level == 5) return nativeAtlasRects[5];
    if (level == 6) return nativeAtlasRects[6];
    if (level == 7) return nativeAtlasRects[7];
    if (level == 8) return nativeAtlasRects[8];
    if (level == 9) return nativeAtlasRects[9];
    if (level == 10) return nativeAtlasRects[10];
    if (level == 11) return nativeAtlasRects[11];
    if (level == 12) return nativeAtlasRects[12];
    if (level == 13) return nativeAtlasRects[13];
    if (level == 14) return nativeAtlasRects[14];
    if (level == 15) return nativeAtlasRects[15];
    if (level == 16) return nativeAtlasRects[16];
    if (level == 17) return nativeAtlasRects[17];
    if (level == 18) return nativeAtlasRects[18];
    if (level == 19) return nativeAtlasRects[19];
    if (level == 20) return nativeAtlasRects[20];
    if (level == 21) return nativeAtlasRects[21];
    if (level == 22) return nativeAtlasRects[22];
    if (level == 23) return nativeAtlasRects[23];
    if (level == 24) return nativeAtlasRects[24];
    if (level == 25) return nativeAtlasRects[25];
    if (level == 26) return nativeAtlasRects[26];
    if (level == 27) return nativeAtlasRects[27];
    if (level == 28) return nativeAtlasRects[28];
    if (level == 29) return nativeAtlasRects[29];
    if (level == 30) return nativeAtlasRects[30];
    return nativeAtlasRects[31];
}
"""

private const val NativeAtlasTexelFunctions = """float4 nativeAtlasTexel(float2 index, float4 rect) {
    float4 sampled = float4(content.eval(rect.xy + clamp(index, float2(0.0), rect.zw - 1.0) + .5));
    return nativeAtlasDecode(sampled);
}
"""

private const val NativeAtlasManualCoordinates = """    float2 pixel = clamp(coordinate / nativeAtlasBaseSize * rect.zw - .5, float2(0.0), rect.zw - 1.0);
    float2 index = floor(pixel);
    float2 fraction = pixel - index;
"""

private const val NativeAtlasBilinearCoordinates = """float4 nativeAtlasBilinear(float2 coordinate, int level) {
    float4 rect = nativeAtlasRect(level);
""" + NativeAtlasManualCoordinates

private const val NativeAtlasManualCorners = """
    float4 upper = mix(nativeAtlasTexel(index, rect), nativeAtlasTexel(index + float2(1.0, 0.0), rect), fraction.x);
    float4 lower = mix(nativeAtlasTexel(index + float2(0.0, 1.0), rect), nativeAtlasTexel(index + 1.0, rect), fraction.x);
    return mix(upper, lower, fraction.y);
}
"""

// The managed control scene and foreground share one texel decode site during compilation.
internal const val NativeControlBilinearCorners = """
    float4 left = float4(0.0), upper = float4(0.0), lower = float4(0.0);
    for (int corner = 0; corner < 4; ++corner) {
        bool right = corner == 1 || corner == 3;
        float2 offset = float2(right ? 1.0 : 0.0, corner >= 2 ? 1.0 : 0.0);
        float4 value = nativeAtlasTexel(index + offset, rect);
        if (!right) left = value;
        else if (corner == 1) upper = mix(left, value, fraction.x);
        else lower = mix(left, value, fraction.x);
    }
    return mix(upper, lower, fraction.y);
}
"""

private const val NativeAtlasManualBilinear = NativeAtlasBilinearCoordinates + NativeAtlasManualCorners

internal const val NativeStoredPairBilinear = """float4 nativeStoredPairBilinear(float2 coordinate, float4 rect) {
""" + NativeAtlasManualCoordinates + NativeAtlasManualCorners

internal const val NativeStoredPairHardwareLinear = """float4 nativeStoredPairBilinear(float2 coordinate, float4 rect) {
    float2 pixel = clamp(coordinate / nativeAtlasBaseSize * rect.zw - .5, float2(0.0), rect.zw - 1.0);
    return nativeAtlasDecode(float4(content.eval(rect.xy + pixel + .5)));
}
"""

internal val nativeRegularHardwareSdrSampling: String get() = NativeAtlasRegularSamplingFunctions[1][0].value
internal val nativeRegularHardwareManagedSampling: String get() = NativeAtlasRegularSamplingFunctions[1][1].value

private const val NativeAtlasControlBilinear = NativeAtlasBilinearCoordinates + NativeControlBilinearCorners

private const val NativeAtlasHardwareLinearBilinear = """float4 nativeAtlasBilinear(float2 coordinate, int level) {
    float4 rect = nativeAtlasRect(level);
    float2 pixel = clamp(coordinate / nativeAtlasBaseSize * rect.zw - .5, float2(0.0), rect.zw - 1.0);
    return nativeAtlasDecode(float4(content.eval(rect.xy + pixel + .5)));
}
"""

private const val NativeAtlasHardwareLinearLodFunctions = """float4 nativeAtlasSample(float2 coordinate, float lod) {
    float bounded = clamp(lod, 0.0, nativeAtlasLastLevel);
    int lower = int(floor(bounded));
    int upper = int(min(float(lower + 1), nativeAtlasLastLevel));
    return mix(nativeAtlasBilinear(coordinate, lower), nativeAtlasBilinear(coordinate, upper), fract(bounded));
}
"""

private const val NativeAtlasManualLodFunctions = """float4 nativeAtlasSample(float2 coordinate, float lod) {
    float bounded = clamp(lod, 0.0, nativeAtlasLastLevel);
    int lower = int(floor(bounded));
    float weight = fract(bounded);
    float4 first = float4(0.0);
    // Share the color-managed four-texel decode between levels. An integral LOD
    // uses only its lower level, including the last level of a clamped request.
    for (int level = 0; level < 2; ++level) {
        float4 value = nativeAtlasBilinear(coordinate, lower + level);
        if (level == 1) return mix(first, value, weight);
        first = value;
        if (weight == 0.0) break;
    }
    return first;
}
"""

private const val NativeAtlasLodFromRadius = """float nativeGlassLod(float radius) {
    float packedRadius = max(radius, 0.0) * 1.6;
    return max(log2(packedRadius < 2.0 ? 1.0 + packedRadius * .5 : packedRadius), 0.0);
}
"""

private const val NativeAtlasSamplingBody =
    NativeAtlasTexelFunctions + NativeAtlasManualBilinear + NativeAtlasManualLodFunctions + NativeAtlasLodFromRadius
private const val NativeAtlasHardwareLinearSamplingBody =
    NativeAtlasTexelFunctions + NativeAtlasHardwareLinearBilinear + NativeAtlasManualLodFunctions + NativeAtlasLodFromRadius

private const val NativeAtlasSamplingFunctions =
    NativeAtlasSamplingUniforms + NativeAtlasRectLookup + NativeAtlasSamplingBody

internal const val NativeGlassAtlasSamplingFunctions = NativeAtlasRawColorFunctions + NativeAtlasSamplingFunctions
private const val NativeGlassAtlasManagedSamplingFunctions = NativeAtlasManagedColorFunctions + NativeAtlasSamplingFunctions
private const val NativeGlassAtlasNativeGammaSamplingFunctions = NativeAtlasNativeGammaColorFunctions + NativeAtlasSamplingFunctions

/** Unused packed slots are zero, including slot 31 whenever a smaller bucket is selected. */
private val NativeAtlasSamplingFunctionBuckets: Map<Int, Lazy<Array<Array<Lazy<String>>>>> by lazy {
    listOf(1, 2, 4, 8, 16, 32).associateWith { capacity ->
        lazy {
            val lookup = if (capacity == 32) NativeAtlasRectLookup else buildString {
                append("float4 nativeAtlasRect(int level) {\n")
                repeat(capacity) { level ->
                    append("    if (level == $level) return nativeAtlasRects[$level];\n")
                }
                append("    return nativeAtlasRects[31];\n}\n")
            }
            nativeAtlasSamplingVariants(lookup)
        }
    }
}

/** One program addresses either strip orientation without specializing on mip count or shape. */
private val NativeAtlasRegularSamplingFunctions: Array<Array<Lazy<String>>> by lazy {
    val lookup = """
float4 nativeAtlasRect(int level) {
    if (level == 0) return nativeAtlasRects[0];
    if (level == 1 && nativeAtlasLastLevel < 0.0) return nativeAtlasRects[1];
    if (level < 0 || float(level) > nativeAtlasLastLevel) return float4(0.0);
    float scale = exp2(-float(level));
    // For integer extents and level >= 1, the half-texel guard preserves the exact floor
    // while keeping an exp2 rounding error away from the lower integer boundary.
    float2 mipSize = max(floor((nativeAtlasBaseSize + .5) * scale), float2(1.0));
    float2 remainder = floor((nativeAtlasBaseSize + .5) * (scale * 2.0));
    float2 origin = nativeAtlasMipRow > .5
        ? float2(nativeAtlasBaseSize.x - remainder.x, nativeAtlasBaseSize.y)
        : float2(nativeAtlasBaseSize.x, nativeAtlasBaseSize.y - remainder.y);
    return float4(origin, mipSize);
}
"""
    nativeAtlasSamplingVariants(lookup)
}

/** Build only the selected immutable source; shader instances remain owned by their consumer. */
private fun nativeAtlasSamplingVariants(lookup: String): Array<Array<Lazy<String>>> =
    Array(3) { sampling ->
        Array(3) { color ->
            lazy {
                val colors = when (color) {
                    0 -> NativeAtlasRawColorFunctions
                    1 -> NativeAtlasManagedColorFunctions
                    else -> NativeAtlasNativeGammaColorFunctions
                }
                val body = when (sampling) {
                    0 -> NativeAtlasSamplingBody
                    1 -> NativeAtlasHardwareLinearSamplingBody
                    else -> NativeAtlasTexelFunctions + NativeAtlasControlBilinear +
                        NativeAtlasManualLodFunctions + NativeAtlasLodFromRadius
                }
                colors + NativeAtlasSamplingUniforms + lookup + body
            }
        }
    }
