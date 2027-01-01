/*
 * Copyright 2025 Kyant
 * Copyright 2026 Glasmio contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Adapted from AndroidLiquidGlass 2.0.1 generic capture/effect infrastructure.
 * Modified for Glasmio's owned namespace and Android material renderer.
 */

package io.github.neoruaa.glasmio.glass.render

import androidx.compose.ui.unit.IntRect
import io.github.neoruaa.glasmio.glass.GlassRest
import io.github.neoruaa.glasmio.glass.LocalGlassRest
import io.github.neoruaa.glasmio.glass.boundedSampleRegion
import io.github.neoruaa.glasmio.glass.NativeGlassAtlasBackingCopy
import io.github.neoruaa.glasmio.glass.NativeGlassAtlasPasses
import io.github.neoruaa.glasmio.glass.RetainedBackingSize
import io.github.neoruaa.glasmio.glass.SharedStaticMipPyramid
import io.github.neoruaa.glasmio.glass.NavigationGlassOutlineShape
import io.github.neoruaa.glasmio.glass.OutlineCaptureScale
import io.github.neoruaa.glasmio.glass.StationaryBackdrop
import io.github.neoruaa.glasmio.glass.StationaryMipTransform
import io.github.neoruaa.glasmio.glass.hasDeferredSharedCapture
import io.github.neoruaa.glasmio.glass.observeDetachedSharedBackdrop
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.node.requireView
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.RoutedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.hasBuiltInCoordinateIndependentSource
import io.github.neoruaa.glasmio.glass.render.backdrops.hasBuiltInLayerBlockIndependentSource
import io.github.neoruaa.glasmio.glass.render.backdrops.recordingSignature
import io.github.neoruaa.glasmio.glass.render.backdrops.fillsUniformly
import io.github.neoruaa.glasmio.glass.render.backdrops.preservesContent
import io.github.neoruaa.glasmio.glass.render.backdrops.staticRevision
import io.github.neoruaa.glasmio.glass.render.backdrops.staticRecordingSignature
import io.github.neoruaa.glasmio.glass.render.highlight.Highlight
import io.github.neoruaa.glasmio.glass.render.highlight.HighlightElement
import io.github.neoruaa.glasmio.glass.render.internal.ShapeProvider
import io.github.neoruaa.glasmio.glass.render.internal.withFullHardwareBacking
import io.github.neoruaa.glasmio.glass.render.internal.FilterOutputInset
import io.github.neoruaa.glasmio.glass.render.internal.recordLayer
import io.github.neoruaa.glasmio.glass.render.shadow.InnerShadow
import io.github.neoruaa.glasmio.glass.render.shadow.InnerShadowElement
import io.github.neoruaa.glasmio.glass.render.shadow.Shadow
import io.github.neoruaa.glasmio.glass.render.shadow.ShadowElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor

private val DefaultHighlight = { Highlight.Default }
private val DefaultShadow = { Shadow.Default }
private val FullResolutionSampling: (Size, Density) -> Float = { _, _ -> 1f }
private val DefaultOnDrawBackdrop: DrawScope.(DrawScope.() -> Unit) -> Unit = { it() }
private val NoBackdropEffects: BackdropEffectScope.() -> Unit = {}

/**
 * State read by every lens while drawing. An owner whose layers move without a layout pass reads its
 * motion here: each lens redraws, and records again only when its relative position really changed.
 */
object BackdropMotion {
    @JvmField
    var observe: (() -> Unit)? = null
}

/** Draws [backdrop] directly into the current draw pass without allocating an offscreen layer or RenderEffect. */
fun Modifier.drawDirectBackdrop(backdrop: Backdrop): Modifier =
    this.then(DirectBackdropElement(backdrop))

private class DirectBackdropElement(
    val backdrop: Backdrop,
) : ModifierNodeElement<DirectBackdropNode>() {
    override fun create(): DirectBackdropNode = DirectBackdropNode(backdrop)

    override fun update(node: DirectBackdropNode) {
        node.updateBackdrop(backdrop)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "drawDirectBackdrop"
        properties["backdrop"] = backdrop
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is DirectBackdropElement && backdrop == other.backdrop)

    override fun hashCode(): Int = backdrop.hashCode()
}

private class DirectBackdropNode(
    private var backdrop: Backdrop,
) : DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode, Modifier.Node() {
    private var layoutCoordinates: LayoutCoordinates? = null
    private var sourceObservation: (() -> Unit)? = null
    private var rest: GlassRest? = null

    fun updateBackdrop(value: Backdrop) {
        if (backdrop === value) return
        backdrop = value
        observeSource()
        invalidateDraw()
    }

    private fun observeSource() {
        sourceObservation?.invoke()
        sourceObservation = if (isAttached) {
            backdrop.observeSourceChanges { if (isAttached) invalidateDraw() }
        } else null
    }

    override fun onAttach() {
        rest = currentValueOf(LocalGlassRest)?.takeIf { it.view === requireView() }
        observeSource()
    }

    override fun onDetach() {
        sourceObservation?.invoke()
        sourceObservation = null
        layoutCoordinates = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached && layoutCoordinates !== coordinates) {
            layoutCoordinates = coordinates
            if (backdrop.isCoordinatesDependent) invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        if (rest?.resting == true) {
            sourceObservation?.invoke()
            sourceObservation = null
            drawContent()
            return
        }
        if (sourceObservation == null) observeSource()
        if (backdrop.hasDeferredSharedCapture()) {
            backdrop.observeDetachedSharedBackdrop(this@DirectBackdropNode, layoutCoordinates, drawContext.canvas)
        }
        val canvas = drawContext.canvas
        canvas.save()
        try {
            canvas.clipRect(0f, 0f, size.width, size.height)
            with(backdrop) {
                drawBackdrop(density = this@draw, coordinates = layoutCoordinates)
            }
        } finally {
            canvas.restore()
        }
        drawContent()
    }
}

/** Observe raw local backing without adding any visible material, layout layer or clip. */
fun Modifier.sampleBackdropLuminance(
    backdrop: Backdrop,
    luminanceState: BackdropLuminance,
    sampleBounds: (() -> Rect)? = null,
): Modifier = this.then(DrawBackdropElement(
    backdrop = backdrop, shapeProvider = ShapeProvider { RectangleShape }, effects = NoBackdropEffects,
    layerBlock = null, exportedBackdrop = null, luminanceState = luminanceState,
    samplingScale = FullResolutionSampling, onDrawBehind = null,
    onDrawBackdrop = DefaultOnDrawBackdrop, onDrawSurface = null, onDrawFront = null,
    luminanceOnly = true, sampleBounds = sampleBounds,
))

/** [samplingScale] reduces only the effect texture; source and surface callbacks retain logical geometry. */
fun Modifier.drawPlainBackdrop(
    backdrop: Backdrop,
    shape: () -> Shape,
    effects: BackdropEffectScope.() -> Unit,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    exportedBackdrop: LayerBackdrop? = null,
    luminanceState: BackdropLuminance? = null,
    samplingScale: (Size, Density) -> Float = FullResolutionSampling,
    onDrawBehind: (DrawScope.() -> Unit)? = null,
    onDrawBackdrop: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit = DefaultOnDrawBackdrop,
    onDrawSurface: (DrawScope.() -> Unit)? = null,
    onDrawFront: (DrawScope.() -> Unit)? = null,
): Modifier = drawPlainBackdrop(
    backdrop, shape, effects, layerBlock, exportedBackdrop, luminanceState,
    samplingScale, onDrawBehind, onDrawBackdrop, onDrawSurface, clipForeground = true, onDrawFront = onDrawFront,
)

/** Set [clipForeground] to false only when foreground content stays inside the native material. */
fun Modifier.drawPlainBackdrop(
    backdrop: Backdrop,
    shape: () -> Shape,
    effects: BackdropEffectScope.() -> Unit,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    exportedBackdrop: LayerBackdrop? = null,
    luminanceState: BackdropLuminance? = null,
    samplingScale: (Size, Density) -> Float = FullResolutionSampling,
    onDrawBehind: (DrawScope.() -> Unit)? = null,
    onDrawBackdrop: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit = DefaultOnDrawBackdrop,
    onDrawSurface: (DrawScope.() -> Unit)? = null,
    clipForeground: Boolean,
    onDrawFront: (DrawScope.() -> Unit)? = null,
): Modifier {
    val shapeProvider = ShapeProvider(shape)
    return this
        .then(
            if (layerBlock != null) {
                Modifier.graphicsLayer(layerBlock)
            } else {
                Modifier
            }
        )
        .then(
            DrawBackdropElement(
                backdrop = backdrop,
                shapeProvider = shapeProvider,
                effects = effects,
                layerBlock = layerBlock,
                exportedBackdrop = exportedBackdrop,
                luminanceState = luminanceState,
                samplingScale = samplingScale,
                onDrawBehind = onDrawBehind,
                onDrawBackdrop = onDrawBackdrop,
                onDrawSurface = onDrawSurface,
                onDrawFront = onDrawFront,
                clipForeground = clipForeground,
            )
        )
}

/** [samplingScale] leaves shape clipping, highlights, shadows, coatings and content at full resolution. */
fun Modifier.drawBackdrop(
    backdrop: Backdrop,
    shape: () -> Shape,
    effects: BackdropEffectScope.() -> Unit,
    highlight: (() -> Highlight?)? = DefaultHighlight,
    shadow: (() -> Shadow?)? = DefaultShadow,
    innerShadow: (() -> InnerShadow?)? = null,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    exportedBackdrop: LayerBackdrop? = null,
    luminanceState: BackdropLuminance? = null,
    samplingScale: (Size, Density) -> Float = FullResolutionSampling,
    onDrawBehind: (DrawScope.() -> Unit)? = null,
    onDrawBackdrop: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit = DefaultOnDrawBackdrop,
    onDrawSurface: (DrawScope.() -> Unit)? = null,
    onDrawFront: (DrawScope.() -> Unit)? = null,
): Modifier = drawBackdrop(
    backdrop, shape, effects, highlight, shadow, innerShadow, layerBlock, exportedBackdrop, luminanceState,
    samplingScale, onDrawBehind, onDrawBackdrop, onDrawSurface, clipForeground = true, onDrawFront = onDrawFront,
)

/** Set [clipForeground] to false only when foreground content stays inside the native material. */
fun Modifier.drawBackdrop(
    backdrop: Backdrop,
    shape: () -> Shape,
    effects: BackdropEffectScope.() -> Unit,
    highlight: (() -> Highlight?)? = DefaultHighlight,
    shadow: (() -> Shadow?)? = DefaultShadow,
    innerShadow: (() -> InnerShadow?)? = null,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    exportedBackdrop: LayerBackdrop? = null,
    luminanceState: BackdropLuminance? = null,
    samplingScale: (Size, Density) -> Float = FullResolutionSampling,
    onDrawBehind: (DrawScope.() -> Unit)? = null,
    onDrawBackdrop: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit = DefaultOnDrawBackdrop,
    onDrawSurface: (DrawScope.() -> Unit)? = null,
    clipForeground: Boolean,
    onDrawFront: (DrawScope.() -> Unit)? = null,
): Modifier {
    val shapeProvider = ShapeProvider(shape)
    return this
        .then(
            if (layerBlock != null) {
                Modifier.graphicsLayer(layerBlock)
            } else {
                Modifier
            }
        )
        .then(
            if (innerShadow != null) {
                InnerShadowElement(
                    shapeProvider = shapeProvider,
                    shadow = innerShadow
                )
            } else {
                Modifier
            }
        )
        .then(
            if (shadow != null) {
                ShadowElement(
                    shapeProvider = shapeProvider,
                    shadow = shadow
                )
            } else {
                Modifier
            }
        )
        .then(
            if (highlight != null) {
                HighlightElement(
                    shapeProvider = shapeProvider,
                    highlight = highlight
                )
            } else {
                Modifier
            }
        )
        .then(
            DrawBackdropElement(
                backdrop = backdrop,
                shapeProvider = shapeProvider,
                effects = effects,
                layerBlock = layerBlock,
                exportedBackdrop = exportedBackdrop,
                luminanceState = luminanceState,
                samplingScale = samplingScale,
                onDrawBehind = onDrawBehind,
                onDrawBackdrop = onDrawBackdrop,
                onDrawSurface = onDrawSurface,
                onDrawFront = onDrawFront,
                clipForeground = clipForeground,
            )
        )
}

private class DrawBackdropElement(
    val backdrop: Backdrop,
    val shapeProvider: ShapeProvider,
    val effects: BackdropEffectScope.() -> Unit,
    val layerBlock: (GraphicsLayerScope.() -> Unit)?,
    val exportedBackdrop: LayerBackdrop?,
    val luminanceState: BackdropLuminance?,
    val samplingScale: (Size, Density) -> Float,
    val onDrawBehind: (DrawScope.() -> Unit)?,
    val onDrawBackdrop: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit,
    val onDrawSurface: (DrawScope.() -> Unit)?,
    val onDrawFront: (DrawScope.() -> Unit)?,
    val luminanceOnly: Boolean = false,
    val sampleBounds: (() -> Rect)? = null,
    val clipForeground: Boolean = true,
) : ModifierNodeElement<DrawBackdropNode>() {

    override fun create(): DrawBackdropNode {
        return DrawBackdropNode(
            backdrop = backdrop,
            initialShapeProvider = shapeProvider,
            effects = effects,
            layerBlock = layerBlock,
            exportedBackdrop = exportedBackdrop,
            luminanceState = luminanceState,
            samplingScale = samplingScale,
            onDrawBehind = onDrawBehind,
            onDrawBackdrop = onDrawBackdrop,
            onDrawSurface = onDrawSurface,
            onDrawFront = onDrawFront,
            luminanceOnly = luminanceOnly,
            sampleBounds = sampleBounds,
            clipForeground = clipForeground,
        )
    }

    override fun update(node: DrawBackdropNode) {
        node.updateBackdrop(backdrop)
        node.shapeProvider = shapeProvider
        node.effects = effects
        node.layerBlock = layerBlock
        if (node.exportedBackdrop != exportedBackdrop) {
            node.exportedBackdrop?.clearRecordingCoordinates()
            node.exportedBackdrop = exportedBackdrop
        }
        node.updateLuminanceState(luminanceState)
        node.samplingScale = samplingScale
        node.onDrawBehind = onDrawBehind
        node.onDrawBackdrop = onDrawBackdrop
        node.onDrawSurface = onDrawSurface
        node.onDrawFront = onDrawFront
        node.luminanceOnly = luminanceOnly
        node.sampleBounds = sampleBounds
        node.clipForeground = clipForeground
        node.invalidateDrawCache()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "drawBackdrop"
        properties["backdrop"] = backdrop
        properties["shapeProvider"] = shapeProvider
        properties["effects"] = effects
        properties["layerBlock"] = layerBlock
        properties["exportedBackdrop"] = exportedBackdrop
        properties["luminanceState"] = luminanceState
        properties["samplingScale"] = samplingScale
        properties["onDrawBehind"] = onDrawBehind
        properties["onDrawBackdrop"] = onDrawBackdrop
        properties["onDrawSurface"] = onDrawSurface
        properties["onDrawFront"] = onDrawFront
        properties["luminanceOnly"] = luminanceOnly
        properties["sampleBounds"] = sampleBounds
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DrawBackdropElement) return false

        if (backdrop != other.backdrop) return false
        if (shapeProvider != other.shapeProvider) return false
        if (effects != other.effects) return false
        if (layerBlock != other.layerBlock) return false
        if (exportedBackdrop != other.exportedBackdrop) return false
        if (luminanceState != other.luminanceState) return false
        if (samplingScale != other.samplingScale) return false
        if (onDrawBehind != other.onDrawBehind) return false
        if (onDrawBackdrop != other.onDrawBackdrop) return false
        if (onDrawSurface != other.onDrawSurface) return false
        if (onDrawFront != other.onDrawFront) return false
        if (luminanceOnly != other.luminanceOnly) return false
        if (sampleBounds != other.sampleBounds) return false
        if (clipForeground != other.clipForeground) return false

        return true
    }

    override fun hashCode(): Int {
        var result = backdrop.hashCode()
        result = 31 * result + shapeProvider.hashCode()
        result = 31 * result + effects.hashCode()
        result = 31 * result + (layerBlock?.hashCode() ?: 0)
        result = 31 * result + (exportedBackdrop?.hashCode() ?: 0)
        result = 31 * result + (luminanceState?.hashCode() ?: 0)
        result = 31 * result + samplingScale.hashCode()
        result = 31 * result + (onDrawBehind?.hashCode() ?: 0)
        result = 31 * result + onDrawBackdrop.hashCode()
        result = 31 * result + (onDrawSurface?.hashCode() ?: 0)
        result = 31 * result + (onDrawFront?.hashCode() ?: 0)
        result = 31 * result + luminanceOnly.hashCode()
        result = 31 * result + (sampleBounds?.hashCode() ?: 0)
        result = 31 * result + clipForeground.hashCode()
        return result
    }
}

private class DrawBackdropNode(
    private var backdrop: Backdrop,
    initialShapeProvider: ShapeProvider,
    var effects: BackdropEffectScope.() -> Unit,
    var layerBlock: (GraphicsLayerScope.() -> Unit)?,
    var exportedBackdrop: LayerBackdrop?,
    var luminanceState: BackdropLuminance?,
    var samplingScale: (Size, Density) -> Float,
    var onDrawBehind: (DrawScope.() -> Unit)?,
    var onDrawBackdrop: DrawScope.(drawBackdrop: DrawScope.() -> Unit) -> Unit,
    var onDrawSurface: (DrawScope.() -> Unit)?,
    var onDrawFront: (DrawScope.() -> Unit)?,
    luminanceOnly: Boolean,
    var sampleBounds: (() -> Rect)?,
    var clipForeground: Boolean,
) : LayoutModifierNode, DrawModifierNode, GlobalPositionAwareModifierNode, ObserverModifierNode,
    CompositionLocalConsumerModifierNode, Modifier.Node() {

    // The retained layer block must refresh its outline even when only the shape changes.
    var shapeProvider by mutableStateOf(initialShapeProvider)
    var luminanceOnly by mutableStateOf(luminanceOnly)

    private val effectScope =
        object : BackdropEffectScopeImpl() {

            override val supportsNativeControlLensConsumerSharing: Boolean get() = true
            override val supportsTwoRateNativeOpticalStage: Boolean get() = true
            override val outputInset: Int
                get() = if (nativeGlassHardwareRendering && android.os.Build.VERSION.SDK_INT >= 36 &&
                    materializedMipAtlas?.hasControlPlanes == true) FilterOutputInset else 0
            override val supportsNativeGlassHardwareLinearSampling: Boolean get() = true
            override val supportsNativeControlLensPlaneStages: Boolean
                get() = onDrawBackdrop === DefaultOnDrawBackdrop &&
                    (layerBlock == null || (backdrop.hasBuiltInLayerBlockIndependentSource() &&
                        (this.auxiliaryBackdrop?.hasBuiltInLayerBlockIndependentSource() ?: true)))

            override val shape: Shape get() = shapeProvider.innerShape
        }

    private var graphicsLayer: GraphicsLayer? = null
    private var atlasPasses: NativeGlassAtlasPasses? = null
    private var stationaryFrame: StationaryMipTransform? = null
    private var atlasProducerLayer: GraphicsLayer? = null
    private var atlasBackingLayer: GraphicsLayer? = null
    private val consumerBacking = RetainedBackingSize()
    private var luminanceSourceLayer: GraphicsLayer? = null
    private var luminanceProbeLayer: GraphicsLayer? = null
    private var luminancePixels: IntArray? = null
    private var luminanceJob: Job? = null
    private var luminanceCapturing = false
    private var luminanceGeneration = 0L
    private var luminanceRevision = 0L
    private var luminanceProbeRevision = 0L
    private var lastLuminanceStartNanos = 0L
    private var sourceObservation: (() -> Unit)? = null
    private var rest: GlassRest? = null
    private var dynamicRangeObservation: (() -> Unit)? = null
    private val layerHeadroomTracker = NativeGlassLayerHeadroomTracker()
    private var pendingLayerRecreate = false
    private var luminanceSourceDirty = false
    private var luminanceLogicalSize = Size.Zero
    private var luminanceLogicalDensity: Density = Density(1f)
    private var luminanceLayoutDirection = LayoutDirection.Ltr
    private var luminanceSampleRegion: Rect? = null
    private var luminanceSampleDensity = Float.NaN
    private var luminanceSampleFontScale = Float.NaN
    private var luminanceSampleDirection = LayoutDirection.Ltr
    private var luminanceSourceMatrix: Matrix? = null
    private var luminanceScreenMatrix: Matrix? = null
    private var luminanceSampleTransform: FloatArray? = null
    private var luminanceSampleSourceAlpha = Float.NaN
    private var luminanceSampleSourceEffect: Any? = null
    private var luminanceSampleSourceColorFilter: Any? = null
    private var luminanceSampleSourceBlendMode: Any? = null
    private val onBackdropSourceChanged: () -> Unit = {
        if (isAttached && !keepsStaticSourceRecording()) {
            recordedSourceSignature = null
            invalidateDraw()
            luminanceState?.let { state ->
                luminanceRevision++
                luminanceSourceDirty = true
                luminanceProbeLayer?.let { captureLuminance(state, it) }
            }
        }
    }
    private var foregroundClipPath: Path? = null
    private var foregroundClipRoundRect: RoundRect? = null
    private var completedLayout by mutableStateOf(false)
    private var effectRevision by mutableIntStateOf(0)
    private var appliedEffectRevision = -1

    private val layoutLayerBlock: GraphicsLayerScope.() -> Unit = {
        // The native background owns its SDF coverage, including the exterior key/fill strip.
        // Clip foreground explicitly below instead of cropping the entire control layer.
        clip = !completedLayout &&
            !shapeProvider.shape.createOutline(size, requireLayoutDirection(), this).needsConcaveClip()
        shape = shapeProvider.shape
        compositingStrategy = if (completedLayout) androidx.compose.ui.graphics.CompositingStrategy.Auto
            else androidx.compose.ui.graphics.CompositingStrategy.Offscreen
    }

    private var layoutCoordinates: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())

    // What the current source recordings contain relative to this consumer; see recordingSignature.
    private var recordedSourceSignature: Any? = null
    private var recordedStaticSourceRevision: Long? = null
    // Filters only change inside observeEffects, which also runs for every size, density, color and headroom change.
    private var effectGeneration = 0
    private var recordedKey: RecordingKey? = null
    private var settledLayer: GraphicsLayer? = null

    private data class RecordingKey(
        val backdrop: Backdrop,
        val source: Any,
        val sourceRevision: Long?,
        val effectGeneration: Int,
        val baseSize: IntSize,
        val consumerSize: IntSize,
    )

    /**
     * The private captures reference the source as a live node, so HWUI refreshes their pixels by itself when
     * the source changes. They need another recording only when the relative transform, the size or a filter did.
     */
    private fun recordingKey(baseSize: IntSize, consumerSize: IntSize): RecordingKey? {
        if (luminanceState != null || stationaryFrame != null) return null
        if (layerBlock != null && !(backdrop.hasBuiltInLayerBlockIndependentSource() &&
                effectScope.auxiliaryBackdrop?.hasBuiltInLayerBlockIndependentSource() != false)) return null
        val signature = sourceSignature(layoutCoordinates) ?: staticSignature() ?: return null
        return RecordingKey(backdrop, signature, backdrop.staticRevision(), effectGeneration, baseSize, consumerSize)
    }

    /** Glasmio 0.1.8: a shared capture that never changes is described by its revision and exact transform. */
    private fun staticSignature(): Any? {
        if (luminanceOnly || sampleBounds != null || onDrawBackdrop !== DefaultOnDrawBackdrop ||
            effectScope.auxiliaryBackdrop != null) return null
        val consumer = layoutCoordinates?.takeIf { it.isAttached } ?: return null
        return backdrop.staticRecordingSignature(consumer, recordingRegion() ?: return null)
    }

    private val recordSettledBlock: DrawScope.() -> Unit = {
        val layer = graphicsLayer
        if (layer != null) {
            val inset = effectScope.outputInset.toFloat()
            translate(-inset, -inset) { drawLayer(layer) }
        }
    }

    /** A finished material over one flat color is kept as pixels: scrolling then moves one texture instead of filtering again. */
    private fun settledTarget(layer: GraphicsLayer): GraphicsLayer? {
        if (!effectScope.nativeMaterialCompleted || !effectScope.nativeGlassHardwareRendering ||
            recordedConsumerSize.width <= 0 || recordedConsumerSize.height <= 0 || layer.renderEffect == null ||
            effectScope.auxiliaryBackdrop != null || !backdrop.fillsUniformly()
        ) {
            releaseSettledLayer()
            return null
        }
        return settledLayer ?: requireGraphicsContext().createGraphicsLayer().also {
            it.clip = true
            it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
            settledLayer = it
        }
    }

    private fun releaseSettledLayer() {
        settledLayer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        settledLayer = null
    }

    private fun keepsStaticSourceRecording(): Boolean {
        val source = backdrop as? LayerBackdrop ?: return false
        val signature = recordedSourceSignature ?: return false
        if (!source.staticContent || recordedStaticSourceRevision != source.recordingRevision ||
            !source.graphicsLayer.preservesContent()
        ) return false

        // A page slide moves the source and consumer together. Reuse only if the recorded
        // source and their exact relative transform still describe the same pixels.
        return androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            val coordinates = source.layerCoordinates?.takeIf { it.isAttached } ?: return@withoutReadObservation false
            coordinates.size == source.graphicsLayer.size && sourceSignature(layoutCoordinates) == signature
        }
    }

    private var padding by mutableFloatStateOf(0f)

    /**
     * Describes the position-dependent content of this node's source recordings, or null when
     * they must be recorded again after every move. The luminance source and its probe derive
     * from the same padded recording; standalone probes, sample bounds and custom backdrop
     * callbacks may depend on position in ways a signature cannot describe.
     */
    private fun sourceSignature(coordinates: LayoutCoordinates?): Any? {
        if (luminanceOnly || sampleBounds != null || onDrawBackdrop !== DefaultOnDrawBackdrop) return null
        val consumer = coordinates?.takeIf { it.isAttached } ?: return null
        val region = recordingRegion() ?: return null
        val primary = backdrop.recordingSignature(consumer, region) ?: return null
        val auxiliary = effectScope.auxiliaryBackdrop?.let { it.recordingSignature(consumer, region) ?: return null }
        return listOf(primary, auxiliary, region)
    }

    private fun recordingRegion(): Rect? {
        // Only a filtered layer bounds its source to the recorded size; unfiltered layers can overflow.
        if (graphicsLayer?.renderEffect == null) return null
        val scale = effectScope.samplingScale
        val size = effectScope.size
        if (!size.width.isFinite() || !size.height.isFinite() || scale <= 0f) return null
        // Every source recording starts at -padding. With a materialized texture, recordSource clips
        // the source and its auxiliary plane to the padded base; otherwise the consumer layer itself
        // records the source and may extend to the material output.
        val texturePadding = padding
        val output = if (effectScope.effectTextureSize == null) effectScope.materialOutputSize else null
        val width = maxOf(size.width + texturePadding * 2f, (output?.width ?: 0).toFloat())
        val height = maxOf(size.height + texturePadding * 2f, (output?.height ?: 0).toFloat())
        return Rect(-texturePadding / scale - 1f, -texturePadding / scale - 1f,
            (ceil(width) - texturePadding) / scale + 1f, (ceil(height) - texturePadding) / scale + 1f)
    }

    private fun DrawScope.recordSource(applyDrawCallback: Boolean, source: GraphicsLayer? = null) {
        val canvas = drawContext.canvas
        val sourcePadding = padding
        val previousSize = drawContext.size
        val previousDensity = drawContext.density
        val scale = effectScope.samplingScale
        canvas.save()
        try {
            if (effectScope.effectTextureSize != null) {
                canvas.clipRect(0f, 0f, effectScope.size.width + sourcePadding * 2f,
                    effectScope.size.height + sourcePadding * 2f)
            }
            // Public backdrop callbacks and coordinate transforms always operate in logical pixels.
            // Only the recording canvas and the effect scope use reduced texture pixels.
            drawContext.size = effectScope.fullSize
            drawContext.density = effectScope.sourceDensity
            if (sourcePadding != 0f) canvas.translate(sourcePadding, sourcePadding)
            if (scale != 1f) canvas.scale(scale, scale)
            if (applyDrawCallback) onDrawBackdrop { drawSource(source) }
            else drawSource(source)
        } finally {
            drawContext.size = previousSize
            drawContext.density = previousDensity
            canvas.restore()
        }
        if (applyDrawCallback) recordAuxiliarySource()
    }

    private fun DrawScope.recordAuxiliarySource() {
        val auxiliary = effectScope.auxiliaryBackdrop ?: return
        val sourcePadding = padding
        val width = ceil(effectScope.size.width + sourcePadding * 2f)
        val height = ceil(effectScope.size.height + sourcePadding * 2f)
        val canvas = drawContext.canvas
        val previousSize = drawContext.size
        val previousDensity = drawContext.density
        canvas.save()
        try {
            canvas.clipRect(0f, height, width, height * 2f)
            canvas.translate(sourcePadding, height + sourcePadding)
            val scale = effectScope.samplingScale
            if (scale != 1f) canvas.scale(scale, scale)
            drawContext.size = effectScope.fullSize
            drawContext.density = effectScope.sourceDensity
            with(auxiliary) {
                drawBackdrop(density = effectScope.sourceDensity, coordinates = coordinatesForSource(auxiliary), layerBlock = layerBlock)
            }
        } finally {
            drawContext.size = previousSize
            drawContext.density = previousDensity
            canvas.restore()
        }
    }

    private fun coordinatesForSource(source: Backdrop): LayoutCoordinates? {
        val defaultDrawing = luminanceState == null && !luminanceOnly && sampleBounds == null &&
            exportedBackdrop == null && layerBlock == null && samplingScale === FullResolutionSampling &&
            onDrawBackdrop === DefaultOnDrawBackdrop && onDrawBehind == null &&
            onDrawSurface == null && onDrawFront == null
        return if (defaultDrawing && source.hasBuiltInCoordinateIndependentSource() && !source.isCoordinatesDependent) {
            // Keep the actual argument, suppressing only an irrelevant position subscription.
            // The source callback and every other captured state read remain observed.
            androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { layoutCoordinates }
        } else layoutCoordinates
    }

    private fun DrawScope.drawSource(source: GraphicsLayer?) {
        if (source == null) {
            with(backdrop) {
                drawBackdrop(
                    density = effectScope.sourceDensity,
                    coordinates = coordinatesForSource(backdrop),
                    layerBlock = if (stationaryFrame == null) layerBlock else null,
                )
            }
        } else {
            val canvas = drawContext.canvas
            val scale = effectScope.samplingScale
            canvas.save()
            try {
                // The raw luminance source already contains the sampling transform and padding.
                // Undo that baseline inside the callback, preserving any callback-local transform.
                if (scale != 1f) canvas.scale(1f / scale, 1f / scale)
                if (padding != 0f) canvas.translate(-padding, -padding)
                drawLayer(source)
            } finally {
                canvas.restore()
            }
        }
    }

    private val recordBackdropBlock: DrawScope.() -> Unit = { recordSource(applyDrawCallback = true) }
    private val recordLuminanceSourceBlock: DrawScope.() -> Unit = { recordSource(applyDrawCallback = false) }
    private val recordBackdropFromLuminanceBlock: DrawScope.() -> Unit = {
        recordSource(applyDrawCallback = true, source = luminanceSourceLayer)
    }
    private val recordAtlasBackingBlock: DrawScope.() -> Unit = {
        val atlas = effectScope.materializedMipAtlas
        val opticalStage = effectScope.materializedOpticalStage
        if (atlas?.hasControlPlanes == true) atlasPasses?.drawControlPlanes(this, atlas)
        else if (opticalStage != null) atlasPasses?.drawTwoRateConsumerInputs(this, opticalStage)
        else atlasProducerLayer?.let { drawLayer(it) }
    }
    private val recordAtlasConsumerBlock: DrawScope.() -> Unit = { atlasBackingLayer?.let { drawLayer(it) } }

    private var recordedConsumerSize = IntSize.Zero

    private fun DrawScope.drawRecordedBackdrop() {
        val layer = graphicsLayer ?: return
        val settled = settledLayer
        val scale = effectScope.samplingScale
        val canvas = drawContext.canvas
        canvas.save()
        try {
            if (effectScope.nativeMaterialCompleted) {
                val origin = effectScope.materialOutputOrigin
                canvas.translate(-origin.x, -origin.y)
                // Runtime image filters report unbounded output. Bound the final draw to
                // its complete recorded consumer, including the atlas sampled by the effect.
                canvas.clipRect(0f, 0f, recordedConsumerSize.width.toFloat(), recordedConsumerSize.height.toFloat())
                if (settled != null) {
                    drawLayer(settled)
                    return
                }
                val inset = effectScope.outputInset.toFloat()
                if (inset > 0f) canvas.translate(-inset, -inset)
            } else {
                if (scale != 1f) canvas.scale(1f / scale, 1f / scale)
                if (padding != 0f) canvas.translate(-padding, -padding)
            }
            drawLayer(layer)
        } finally {
            canvas.restore()
        }
    }

    private fun boundedSourcePixels(size: IntSize): IntRect? {
        if (!effectScope.nativeGlassHardwareRendering || onDrawBackdrop !== DefaultOnDrawBackdrop ||
            effectScope.auxiliaryBackdrop != null || size.width > 16384 || size.height > 16384) return null
        val consumer = layoutCoordinates?.takeIf { it.isAttached } ?: return null
        val region = backdrop.boundedSampleRegion(consumer, effectScope.fullSize) ?: return null
        val scale = effectScope.samplingScale
        if (scale !in .125f..4f || !region.isFinite || padding !in 0f..16384f) return null
        fun first(edge: Float, limit: Int) = floor(edge.toDouble() * scale + padding - 2.0).toInt().coerceIn(0, limit)
        fun last(edge: Float, limit: Int) = ceil(edge.toDouble() * scale + padding + 2.0).toInt().coerceIn(0, limit)
        return IntRect(first(region.left, size.width), first(region.top, size.height),
            last(region.right, size.width), last(region.bottom, size.height))
    }

    private fun stationaryMipTransform(): StationaryMipTransform? {
        val stationary = backdrop as? StationaryBackdrop ?: return null
        val transform = layerBlock ?: return null
        val atlas = effectScope.materializedMipAtlas ?: return null
        if (!effectScope.nativeGlassHardwareRendering || !effectScope.nativeMaterialCompleted ||
            effectScope.samplingScale != OutlineCaptureScale || shapeProvider.innerShape !is NavigationGlassOutlineShape ||
            atlas.hasControlPlanes || atlas.sparseLevels != null || atlas.consumerRegions != null ||
            atlas.composeTextureSource != null || effectScope.materializedInputEffects.isNotEmpty() ||
            effectScope.auxiliaryBackdrop != null || onDrawBackdrop !== DefaultOnDrawBackdrop
        ) return null
        return stationary.mipTransform(effectScope.sourceDensity, transform, padding)
    }

    private val drawBackdropLayer: DrawScope.() -> Unit = drawBackdropLayer@{
        val layer = graphicsLayer
        if (layer != null) {
            val baseSize = IntSize(
                ceil(effectScope.size.width + padding * 2f).toInt().coerceAtLeast(1),
                ceil(effectScope.size.height + padding * 2f).toInt().coerceAtLeast(1)
            )
            val recordingSize = effectScope.effectTextureSize ?: baseSize
            val outputSize = effectScope.materialOutputSize
            val consumerSize = if (outputSize == null) recordingSize else IntSize(
                maxOf(recordingSize.width, outputSize.width), maxOf(recordingSize.height, outputSize.height))
            val key = recordingKey(baseSize, consumerSize)
            if (key != null && key == recordedKey && !layer.isReleased &&
                (settledLayer != null) == (effectScope.nativeMaterialCompleted && backdrop.fillsUniformly())
            ) {
                drawRecordedBackdrop()
                recordedSourceSignature = key.source
                return@drawBackdropLayer
            }
            recordedKey = null
            recordedConsumerSize = consumerSize
            val producerEffects = effectScope.materializedInputEffects
            val mipAtlas = effectScope.materializedMipAtlas
            val opticalStage = effectScope.materializedOpticalStage
            val reusePyramidBaseForLuminance = luminanceState != null &&
                mipAtlas != null && !mipAtlas.hasControlPlanes &&
                producerEffects.isEmpty() && onDrawBackdrop === DefaultOnDrawBackdrop &&
                effectScope.auxiliaryBackdrop == null && mipAtlas.composeTextureSource == null
            val source = if (luminanceState != null && !reusePyramidBaseForLuminance) {
                luminanceSourceLayer ?: requireGraphicsContext().createGraphicsLayer().also {
                    luminanceSourceLayer = it
                }
            } else null
            if (source != null) {
                recordLayer(this@DrawBackdropNode, source, baseSize, recordLuminanceSourceBlock)
                recordLuminanceProbe(source)
            }
            if (mipAtlas != null || producerEffects.isNotEmpty()) {
                val context = requireGraphicsContext()
                val passes = atlasPasses ?: NativeGlassAtlasPasses(context).also { atlasPasses = it }
                val privateCapture = (backdrop is LayerBackdrop || backdrop is RoutedBackdrop) && onDrawBackdrop === DefaultOnDrawBackdrop &&
                    effectScope.auxiliaryBackdrop == null
                var sharedPyramid: SharedStaticMipPyramid? = null
                var sharedTranslation = Offset.Zero
                if (mipAtlas != null && mipAtlas.quarterAreaTiles && producerEffects.isEmpty() &&
                    source == null && onDrawBackdrop === DefaultOnDrawBackdrop &&
                    effectScope.auxiliaryBackdrop == null && effectScope.samplingScale == 0.5f &&
                    android.os.Build.VERSION.SDK_INT >= 36 && drawContext.canvas.nativeCanvas.isHardwareAccelerated
                ) {
                    val staticBackdrop = (backdrop as? LayerBackdrop)?.takeIf { it.staticContent }
                    val coords = layoutCoordinates
                    if (staticBackdrop != null && coords != null) {
                        val translation = staticBackdrop.unitTranslationTo(coords)
                        if (translation != null) {
                            val cache = (staticBackdrop.sharedMipCache as? SharedStaticMipPyramid)
                                ?: SharedStaticMipPyramid().also { staticBackdrop.sharedMipCache = it }
                            if (cache.ensureUpdated(
                                    staticBackdrop, mipAtlas.rects.size, mipAtlas.colorManaged, context,
                                    effectScope, effectScope.sourceDensity, layoutDirection,
                                )
                            ) {
                                sharedPyramid = cache
                                sharedTranslation = translation
                            }
                        }
                    }
                }
                val previous = if (mipAtlas?.hasControlPlanes == true) {
                    val controlFullBacking = effectScope.nativeGlassHardwareRendering &&
                        android.os.Build.VERSION.SDK_INT >= 36
                    passes.recordControlPlanes(mipAtlas,
                        record = { target, targetSize, block ->
                            recordLayer(this@DrawBackdropNode, target, targetSize, block)
                        },
                        sourceBlock = if (source != null) recordBackdropFromLuminanceBlock else recordBackdropBlock,
                        fullHardwareBacking = controlFullBacking)
                    null
                } else if (mipAtlas != null && opticalStage != null) {
                    passes.recordTwoRatePyramid(
                        mipAtlas,
                        opticalStage,
                        recordingScope = this,
                        privateCapture = privateCapture,
                        inputEffects = producerEffects,
                        sourceSupport = if (sharedPyramid == null && mipAtlas.canPropagateSourceBounds && producerEffects.isEmpty()) boundedSourcePixels(baseSize) else null,
                        record = { target, targetSize, block ->
                            recordLayer(this@DrawBackdropNode, target, targetSize, block)
                        },
                        sourceBlock = if (source != null) recordBackdropFromLuminanceBlock else recordBackdropBlock,
                        sharedPyramid = sharedPyramid,
                        sharedTranslation = sharedTranslation,
                        sharedPadding = padding,
                        keepBase = reusePyramidBaseForLuminance,
                        stationary = stationaryFrame,
                    )
                    null
                } else if (mipAtlas != null && sharedPyramid != null && android.os.Build.VERSION.SDK_INT >= 33) {
                    passes.recordFromSharedPyramid(
                        mipAtlas,
                        sharedPyramid,
                        sharedTranslation,
                        padding,
                        record = { target, targetSize, block ->
                            recordLayer(this@DrawBackdropNode, target, targetSize, block)
                        },
                        recordingScope = this,
                    )
                } else if (mipAtlas != null) passes.recordPyramid(
                    mipAtlas,
                    stationary = stationaryFrame,
                    recordingScope = this,
                    privateCapture = privateCapture,
                    inputEffects = producerEffects,
                    sourceSupport = if (mipAtlas.canPropagateSourceBounds && producerEffects.isEmpty()) boundedSourcePixels(baseSize) else null,
                    record = { target, targetSize, block ->
                        recordLayer(this@DrawBackdropNode, target, targetSize, block)
                    },
                    sourceBlock = if (source != null) recordBackdropFromLuminanceBlock else recordBackdropBlock,
                    keepBase = reusePyramidBaseForLuminance,
                ) else {
                    var inputLayer: GraphicsLayer? = null
                    for (producer in passes.layers(producerEffects)) {
                        val input = inputLayer
                        recordLayer(this@DrawBackdropNode, producer, recordingSize,
                            if (input != null) { { drawLayer(input) } }
                            else if (source != null) recordBackdropFromLuminanceBlock else recordBackdropBlock)
                        inputLayer = producer
                    }
                    inputLayer
                }
                if (reusePyramidBaseForLuminance) {
                    if (sharedPyramid != null) {
                        recordLuminanceProbeFromShared(
                            sharedPyramid.levelLayer(0),
                            sharedPyramid.levelSize(0),
                            sharedTranslation,
                        )
                    } else {
                        passes.rawBaseLayer()?.let { recordLuminanceProbe(it) }
                    }
                }
                atlasProducerLayer = previous
                // The final layer's raw repaint evaluates the producer over the complete
                // atlas before the final effect is composed into the visible shape.
                // Material and control consumers sample only their original packed tile rectangles.
                // Extending its private input subset to the real backing lets Skia use hardware edges.
                val finalInputSize = if (effectScope.nativeGlassHardwareRendering && effectScope.nativeMaterialCompleted &&
                    mipAtlas != null && (mipAtlas.hasTexturePasses || mipAtlas.hasControlPlanes || opticalStage != null) &&
                    android.os.Build.VERSION.SDK_INT >= 36) {
                    if (mipAtlas.hasControlPlanes) consumerSize.withFullHardwareBacking(effectScope.outputInset)
                    else consumerBacking.resolve(consumerSize, alignTo64 = true, inset = effectScope.outputInset)
                } else consumerSize
                if (NativeGlassAtlasBackingCopy) {
                    val backing = atlasBackingLayer ?: context.createGraphicsLayer().also { atlasBackingLayer = it }
                    backing.clip = true
                    backing.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                    backing.renderEffect = null
                    recordLayer(this@DrawBackdropNode, backing, recordingSize, recordAtlasBackingBlock)
                    recordLayer(this@DrawBackdropNode, layer, finalInputSize, recordAtlasConsumerBlock)
                } else recordLayer(this@DrawBackdropNode, layer, finalInputSize, recordAtlasBackingBlock)
            } else {
                val directSize = if (effectScope.nativeGlassHardwareRendering && effectScope.nativeMaterialCompleted &&
                    android.os.Build.VERSION.SDK_INT >= 36
                ) {
                    consumerBacking.resolve(consumerSize, alignTo64 = true, inset = effectScope.outputInset)
                } else consumerSize
                if (source != null) {
                    recordLayer(this@DrawBackdropNode, layer, directSize, recordBackdropFromLuminanceBlock)
                } else {
                    recordLayer(this@DrawBackdropNode, layer, directSize, recordBackdropBlock)
                }
            }

            layer.topLeft = IntOffset.Zero
            settledTarget(layer)?.let { recordLayer(this@DrawBackdropNode, it, consumerSize, recordSettledBlock) }
            drawRecordedBackdrop()
            recordedKey = key
            recordedSourceSignature = sourceSignature(layoutCoordinates)
            recordedStaticSourceRevision = (backdrop as? LayerBackdrop)?.takeIf { it.staticContent }?.recordingRevision
        } else {
            recordedSourceSignature = null
            recordedKey = null
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (luminanceOnly) placeable.place(IntOffset.Zero)
            else placeable.placeWithLayer(IntOffset.Zero, layerBlock = layoutLayerBlock)
        }
    }

    override fun ContentDrawScope.draw() {
        if (rest?.resting == true) {
            // HWUI drops the private layers with the last display list that references them.
            sourceObservation?.invoke()
            sourceObservation = null
            drawContent()
            return
        }
        if (sourceObservation == null) {
            recordedSourceSignature = null
            recordedKey = null
            observeBackdropSource()
        }
        if (backdrop.hasDeferredSharedCapture()) {
            backdrop.observeDetachedSharedBackdrop(this@DrawBackdropNode, layoutCoordinates, drawContext.canvas)
        }
        if (luminanceState != null) {
            luminanceLogicalSize = size
            if (luminanceLogicalDensity.density != density || luminanceLogicalDensity.fontScale != fontScale) {
                luminanceLogicalDensity = Density(density, fontScale)
            }
            luminanceLayoutDirection = layoutDirection
        }
        if (luminanceOnly) {
            updateLuminanceRegion()
            recordStandaloneLuminanceProbe()
            drawContent()
            return
        }
        BackdropMotion.observe?.invoke()
        val view = requireView()
        val managed = nativeGlassNeedsColorManagement(view)
        val rawHeadroom = nativeGlassRawDisplayHeadroom(view)
        if (pendingLayerRecreate || layerHeadroomTracker.needsLayerRecreation(managed, rawHeadroom)) {
            pendingLayerRecreate = false
            recreateBackdropLayers()
            layerHeadroomTracker.onLayersAllocated(managed, rawHeadroom)
        }
        val colorSpaceChanged = effectScope.colorManagedNativeGlass != managed
        effectScope.colorManagedNativeGlass = managed
        val headroom = nativeGlassOpticalHeadroom(rawHeadroom)
        val headroomChanged = effectScope.nativeGlassHeadroom != headroom
        effectScope.nativeGlassHeadroom = headroom
        val rawScale = samplingScale(size, this)
        val staticBackdrop = (backdrop as? LayerBackdrop)?.takeIf {
            it.staticContent && android.os.Build.VERSION.SDK_INT >= 36 &&
                onDrawBackdrop === DefaultOnDrawBackdrop &&
                drawContext.canvas.nativeCanvas.isHardwareAccelerated
        }
        val canShareStatic = staticBackdrop != null && rawScale in 0.25f..0.5f &&
            layoutCoordinates?.let { staticBackdrop.unitTranslationTo(it) } != null
        val effectiveScale = if (canShareStatic) 0.5f else rawScale
        val geometryChanged = effectScope.update(this, effectiveScale)
        val revision = effectRevision
        if (revision != appliedEffectRevision || geometryChanged || colorSpaceChanged || headroomChanged) {
            observeEffects()
            appliedEffectRevision = revision
        }

        val frame = stationaryMipTransform()
        if (luminanceState != null && frame?.sharesCapture(stationaryFrame) != true) {
            updateLuminanceRegion()
        }
        stationaryFrame = frame
        if (effectScope.nativeMaterialCompleted) {
            onDrawBehind?.invoke(this)
            drawBackdropLayer()
            recordExportedBackdrop()
            if (clipForeground) {
                withForegroundClip {
                    onDrawSurface?.invoke(this)
                    this@draw.drawContent()
                    onDrawFront?.invoke(this)
                }
            } else {
                onDrawSurface?.invoke(this)
                drawContent()
                onDrawFront?.invoke(this)
            }
        } else if (shapeProvider.shape.createOutline(size, layoutDirection, this).needsConcaveClip()) {
            // The hardware outline clip can omit protrusions from concave shapes.
            withForegroundClip {
                onDrawBehind?.invoke(this)
                drawBackdropLayer()
                this@draw.recordExportedBackdrop()
                onDrawSurface?.invoke(this)
                this@draw.drawContent()
                onDrawFront?.invoke(this)
            }
        } else {
            onDrawBehind?.invoke(this)
            drawBackdropLayer()
            recordExportedBackdrop()
            onDrawSurface?.invoke(this)
            drawContent()
            onDrawFront?.invoke(this)
        }
    }

    // Descendant lenses can read the completed surface during their first draw.
    private fun ContentDrawScope.recordExportedBackdrop() {
        exportedBackdrop?.graphicsLayer?.let { layer ->
            recordLayer(this@DrawBackdropNode, layer) {
                onDrawBehind?.invoke(this)
                // Exports retain full logical dimensions and full-resolution coatings/foreground.
                if (effectScope.nativeMaterialCompleted) {
                    drawRecordedBackdrop()
                    if (onDrawSurface != null || onDrawFront != null) {
                        withForegroundClip {
                            onDrawSurface?.invoke(this)
                            onDrawFront?.invoke(this)
                        }
                    }
                } else {
                    drawRecordedBackdrop()
                    onDrawSurface?.invoke(this)
                    onDrawFront?.invoke(this)
                }
            }
            exportedBackdrop?.notifySourceRecorded()
        }
    }

    private fun Outline.needsConcaveClip(): Boolean = this is Outline.Generic && !path.isConvex

    private inline fun DrawScope.withForegroundClip(block: DrawScope.() -> Unit) {
        val canvas = drawContext.canvas
        canvas.save()
        try {
            when (val outline = shapeProvider.shape.createOutline(size, layoutDirection, this)) {
                is Outline.Rectangle -> canvas.clipRect(outline.rect)
                is Outline.Rounded -> {
                    val path = foregroundClipPath ?: Path().also { foregroundClipPath = it }
                    // Preserve stable geometry's path generation so HWUI can reuse its
                    // exact antialiased mask when the drawing transform also permits it.
                    if (foregroundClipRoundRect != outline.roundRect) {
                        path.rewind()
                        path.addRoundRect(outline.roundRect)
                        foregroundClipRoundRect = outline.roundRect
                    }
                    canvas.clipPath(path)
                }
                is Outline.Generic -> canvas.clipPath(outline.path)
            }
            block()
        } finally { canvas.restore() }
    }

    fun updateBackdrop(value: Backdrop) {
        if (backdrop === value) return
        recordedSourceSignature = null
        recordedKey = null
        // An old source's in-flight snapshot must not publish into the replacement.
        luminanceGeneration++
        luminanceJob?.cancel()
        luminanceJob = null
        luminanceCapturing = false
        luminancePixels = null
        lastLuminanceStartNanos = 0L
        luminanceSampleRegion = null
        backdrop = value
        observeBackdropSource()
        onBackdropSourceChanged()
    }

    private fun observeBackdropSource() {
        sourceObservation?.invoke()
        sourceObservation = if (isAttached)
            backdrop.observeSourceChanges(onBackdropSourceChanged) else null
    }

    fun updateLuminanceState(state: BackdropLuminance?) {
        if (luminanceState === state) return
        luminanceGeneration++
        luminanceJob?.cancel()
        luminanceJob = null
        luminanceCapturing = false
        luminancePixels = null
        luminanceState = state
        luminanceSourceDirty = false
        luminanceRevision = 0L
        luminanceProbeRevision = 0L
        lastLuminanceStartNanos = 0L
        luminanceSampleRegion = null
        observeBackdropSource()
        if (state == null && isAttached) releaseLuminanceLayers()
    }

    /** Material-only redraws do not change a recorded backdrop's raw sample. */
    private fun updateLuminanceRegion() {
        val region = if (luminanceOnly) sampleBounds?.invoke() ?: Rect(Offset.Zero, luminanceLogicalSize)
            else Rect(Offset.Zero, luminanceLogicalSize)
        // Custom sources can read arbitrary draw state without source notifications.
        // Their existing draw-driven sampling remains necessary.
        val coordinates = layoutCoordinates?.takeIf { it.isAttached }
        val source = backdrop as? LayerBackdrop
        val sourceCoordinates = source?.layerCoordinates?.takeIf { it.isAttached }
        val observedSource = sourceCoordinates != null && coordinates != null
        var changed = !observedSource || region != luminanceSampleRegion ||
            luminanceLogicalDensity.density != luminanceSampleDensity ||
            luminanceLogicalDensity.fontScale != luminanceSampleFontScale ||
            luminanceLayoutDirection != luminanceSampleDirection
        if (observedSource) {
            try {
                val consumer = requireNotNull(coordinates)
                val recorded = requireNotNull(sourceCoordinates)
                val sourceMatrix = luminanceSourceMatrix ?: Matrix().also { luminanceSourceMatrix = it }
                sourceMatrix.reset()
                if (recorded.findRootCoordinates() === consumer.findRootCoordinates()) {
                    consumer.transformFrom(recorded, sourceMatrix)
                } else {
                    recorded.transformToScreen(sourceMatrix)
                    val screenMatrix = luminanceScreenMatrix ?: Matrix().also { luminanceScreenMatrix = it }
                    screenMatrix.reset()
                    consumer.transformToScreen(screenMatrix)
                    screenMatrix.invert()
                    sourceMatrix *= screenMatrix
                }
                val layer = requireNotNull(source).graphicsLayer
                // Public layer transforms, clipping and shadows can change without
                // recording its display list. Keep those sources draw-driven.
                if (layer.clip || layer.shadowElevation != 0f || layer.topLeft != IntOffset.Zero ||
                    layer.scaleX != 1f || layer.scaleY != 1f ||
                    layer.translationX != 0f || layer.translationY != 0f ||
                    layer.rotationX != 0f || layer.rotationY != 0f || layer.rotationZ != 0f ||
                    layer.compositingStrategy != androidx.compose.ui.graphics.layer.CompositingStrategy.Auto) changed = true
                if (layer.alpha != luminanceSampleSourceAlpha ||
                    layer.renderEffect !== luminanceSampleSourceEffect ||
                    layer.colorFilter !== luminanceSampleSourceColorFilter ||
                    layer.blendMode != luminanceSampleSourceBlendMode) changed = true
                luminanceSampleSourceAlpha = layer.alpha
                luminanceSampleSourceEffect = layer.renderEffect
                luminanceSampleSourceColorFilter = layer.colorFilter
                luminanceSampleSourceBlendMode = layer.blendMode
                val values = sourceMatrix.values
                val previous = luminanceSampleTransform
                if (values.any { !it.isFinite() }) {
                    luminanceSampleTransform = null
                    changed = true
                }
                else if (previous == null) {
                    luminanceSampleTransform = values.copyOf()
                    changed = true
                } else if (!previous.contentEquals(values)) {
                    values.copyInto(previous)
                    changed = true
                }
            } catch (_: Exception) {
                luminanceSampleTransform = null
                changed = true
            }
        } else luminanceSampleTransform = null
        luminanceSampleRegion = region
        luminanceSampleDensity = luminanceLogicalDensity.density
        luminanceSampleFontScale = luminanceLogicalDensity.fontScale
        luminanceSampleDirection = luminanceLayoutDirection
        if (changed) {
            luminanceRevision++
            luminanceSourceDirty = true
        }
    }

    private fun DrawScope.recordLuminanceProbe(source: GraphicsLayer) {
        val state = luminanceState ?: return
        val width = effectScope.size.width
        val height = effectScope.size.height
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return
        if (!luminanceSourceDirty && luminanceProbeRevision == luminanceRevision && luminanceProbeLayer != null) return
        if (luminanceCapturing) return

        val probe = luminanceProbeLayer ?: requireGraphicsContext().createGraphicsLayer().also {
            luminanceProbeLayer = it
        }
        val sourcePadding = padding
        recordLayer(this@DrawBackdropNode, probe, IntSize(16, 16)) {
            scale(16f / width, 16f / height, Offset.Zero) {
                translate(-sourcePadding, -sourcePadding) { drawLayer(source) }
            }
        }
        luminanceSourceDirty = false
        luminanceProbeRevision = luminanceRevision
        captureLuminance(state, probe)
    }

    private fun DrawScope.recordLuminanceProbeFromShared(
        sharedBase: GraphicsLayer,
        sharedBaseSize: IntSize,
        translation: Offset,
    ) {
        val state = luminanceState ?: return
        val width = effectScope.size.width
        val height = effectScope.size.height
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return
        if (!luminanceSourceDirty && luminanceProbeRevision == luminanceRevision && luminanceProbeLayer != null) return
        if (luminanceCapturing) return

        val probe = luminanceProbeLayer ?: requireGraphicsContext().createGraphicsLayer().also {
            luminanceProbeLayer = it
        }
        recordLayer(this@DrawBackdropNode, probe, IntSize(16, 16)) {
            scale(16f / width, 16f / height, Offset.Zero) {
                translate(translation.x * 0.5f, translation.y * 0.5f) {
                    clipRect(0f, 0f, sharedBaseSize.width.toFloat(), sharedBaseSize.height.toFloat()) {
                        drawLayer(sharedBase)
                    }
                }
            }
        }
        luminanceSourceDirty = false
        luminanceProbeRevision = luminanceRevision
        captureLuminance(state, probe)
    }

    private fun DrawScope.recordStandaloneLuminanceProbe() {
        val state = luminanceState ?: return
        if (!luminanceSourceDirty && luminanceProbeRevision == luminanceRevision && luminanceProbeLayer != null) return
        if (luminanceCapturing) return
        val probe = luminanceProbeLayer ?: requireGraphicsContext().createGraphicsLayer().also {
            luminanceProbeLayer = it
        }
        if (recordRetainedLuminanceProbe(probe)) captureLuminance(state, probe)
    }

    /** Refresh only the retained raw 16x16 probe, independently of visible glass rendering. */
    private fun recordRetainedLuminanceProbe(probe: GraphicsLayer): Boolean {
        val logicalSize = luminanceLogicalSize
        val region = if (luminanceOnly) sampleBounds?.invoke() ?: Rect(Offset.Zero, logicalSize)
            else Rect(Offset.Zero, logicalSize)
        if (!region.left.isFinite() || !region.top.isFinite() ||
            !region.width.isFinite() || !region.height.isFinite() || region.isEmpty) return false
        val logicalDensity = luminanceLogicalDensity
        probe.record(logicalDensity, luminanceLayoutDirection, IntSize(16, 16)) {
            val previousSize = drawContext.size
            val previousDensity = drawContext.density
            val canvas = drawContext.canvas
            canvas.save()
            try {
                canvas.scale(16f / region.width, 16f / region.height)
                canvas.translate(-region.left, -region.top)
                drawContext.size = logicalSize
                drawContext.density = logicalDensity
                with(backdrop) {
                    drawBackdrop(density = logicalDensity, coordinates = layoutCoordinates,
                        layerBlock = if (luminanceOnly) null else this@DrawBackdropNode.layerBlock)
                }
            } finally {
                drawContext.size = previousSize
                drawContext.density = previousDensity
                canvas.restore()
            }
        }
        luminanceSourceDirty = false
        luminanceProbeRevision = luminanceRevision
        return true
    }

    private fun captureLuminance(state: BackdropLuminance, probe: GraphicsLayer) {
        if (luminanceJob != null) return

        val generation = luminanceGeneration
        val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
            var capturedRevision = luminanceProbeRevision
            try {
                val elapsed = System.nanoTime() - lastLuminanceStartNanos
                // Bound readback to 30 Hz, with at most one snapshot in flight.
                val waitNanos = 33_333_333L - elapsed
                if (waitNanos > 0L) delay((waitNanos + 999_999L) / 1_000_000L)
                if (!isAttached || generation != luminanceGeneration || luminanceState !== state) return@launch
                if (luminanceSourceDirty) {
                    capturedRevision = luminanceRevision
                    if (!recordRetainedLuminanceProbe(probe)) return@launch
                }
                luminanceCapturing = true
                capturedRevision = luminanceProbeRevision
                lastLuminanceStartNanos = System.nanoTime()
                val image = probe.toImageBitmap()
                if (!isAttached || generation != luminanceGeneration || luminanceState !== state) return@launch
                val pixels = luminancePixels ?: IntArray(16 * 16).also { luminancePixels = it }
                // A hardware bitmap read waits for RenderThread/GPU completion. Keep that
                // wait off the UI dispatcher; recording the GraphicsLayer stays on UI.
                withContext(Dispatchers.Default) { image.readPixels(pixels) }
                if (!isAttached || generation != luminanceGeneration || luminanceState !== state) return@launch
                var weightedLuminance = 0f
                var totalAlpha = 0f
                for (pixel in pixels) {
                    val alpha = ((pixel ushr 24) and 255) / 255f
                    val red = ((pixel ushr 16) and 255) / 255f
                    val green = ((pixel ushr 8) and 255) / 255f
                    val blue = (pixel and 255) / 255f
                    weightedLuminance += alpha * (0.2126f * red + 0.7152f * green + 0.0722f * blue)
                    totalAlpha += alpha
                }
                if (totalAlpha > 0f) state.publish(weightedLuminance / totalAlpha)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A missing GPU snapshot retains the last completed region sample.
            } finally {
                if (generation == luminanceGeneration) {
                    luminanceCapturing = false
                    luminanceJob = null
                    if (isAttached && luminanceState === state && luminanceRevision > capturedRevision) {
                        // Source recording and readback do not request another window frame.
                        // Coalesce changes received in flight into the next budgeted small probe.
                        luminanceSourceDirty = true
                        captureLuminance(state, probe)
                    }
                }
            }
        }
        luminanceJob = job
        job.start()
    }

    private fun releaseLuminanceLayers() {
        val graphicsContext = requireGraphicsContext()
        luminanceSourceLayer?.let(graphicsContext::releaseGraphicsLayer)
        luminanceProbeLayer?.let(graphicsContext::releaseGraphicsLayer)
        luminanceSourceLayer = null
        luminanceProbeLayer = null
        luminancePixels = null
        luminanceSourceMatrix = null
        luminanceScreenMatrix = null
        luminanceSampleRegion = null
        luminanceSampleTransform = null
        luminanceSampleSourceAlpha = Float.NaN
        luminanceSampleSourceEffect = null
        luminanceSampleSourceColorFilter = null
        luminanceSampleSourceBlendMode = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) {
            // An effect may attach a coordinate-dependent portal after this layout pass,
            // even when its primary source is an empty or coordinate-free backdrop.
            // A move that leaves every source recording identical keeps those recordings,
            // so HWUI can reuse the filtered layers instead of repeating every pass.
            val signature = recordedSourceSignature
            if (signature == null || layoutCoordinates !== coordinates || sourceSignature(coordinates) != signature) {
                layoutCoordinates = coordinates
            }
            exportedBackdrop?.layerCoordinates = coordinates
        }
    }

    override fun onObservedReadsChanged() {
        invalidateDrawCache()
    }

    fun invalidateDrawCache() {
        // Publish the filter only while recording its matching source planes. Applying it
        // to a retained atlas from the previous frame can expose rectangular artifacts.
        // The wrapped layer that records this draw must observe effect changes itself.
        effectRevision++
        invalidateDraw()
    }

    private fun observeEffects() {
        observeReads { updateEffects() }
    }

    private fun updateEffects() {
        if (!isRenderEffectSupported()) return
        if (!effectScope.size.width.isFinite() || !effectScope.size.height.isFinite()) return

        effectGeneration++
        effectScope.apply(effects)
        completedLayout = effectScope.nativeMaterialCompleted
        graphicsLayer?.renderEffect = effectScope.renderEffect
        padding = effectScope.padding
    }

    private fun recreateBackdropLayers() {
        val graphicsContext = requireGraphicsContext()
        graphicsLayer?.let(graphicsContext::releaseGraphicsLayer)
        graphicsLayer = graphicsContext.createGraphicsLayer()
        atlasBackingLayer?.let(graphicsContext::releaseGraphicsLayer)
        atlasBackingLayer = null
        atlasPasses?.release()
        atlasPasses = null
        atlasProducerLayer = null
        consumerBacking.reset()
        recordedSourceSignature = null
        recordedKey = null
        releaseSettledLayer()
        appliedEffectRevision = -1
    }

    override fun onAttach() {
        val graphicsContext = requireGraphicsContext()
        graphicsLayer = graphicsContext.createGraphicsLayer()
        recordedKey = null
        rest = currentValueOf(LocalGlassRest)?.takeIf { it.view === requireView() }
        observeBackdropSource()
        layerHeadroomTracker.reset()
        pendingLayerRecreate = false
        dynamicRangeObservation?.invoke()
        dynamicRangeObservation = observeGlassDynamicRangeChanges(requireView()) { event ->
            if (!isAttached || luminanceOnly || !effectScope.size.width.isFinite()) return@observeGlassDynamicRangeChanges
            if (event == GlassDynamicRangeEvent.WindowResumed) {
                layerHeadroomTracker.markWindowResumed()
            }
            val view = requireView()
            val managed = nativeGlassNeedsColorManagement(view)
            val rawHeadroom = nativeGlassRawDisplayHeadroom(view)
            val opticalHeadroom = nativeGlassOpticalHeadroom(rawHeadroom)
            val recreate = (event == GlassDynamicRangeEvent.ForceLayerRecreate && managed) ||
                layerHeadroomTracker.needsLayerRecreation(
                    managed,
                    rawHeadroom,
                    settled = event == GlassDynamicRangeEvent.Settled,
                )
            if (recreate) {
                if (!pendingLayerRecreate) {
                    pendingLayerRecreate = true
                    invalidateDrawCache()
                    view.invalidate()
                }
            } else if (managed != effectScope.colorManagedNativeGlass ||
                opticalHeadroom != effectScope.nativeGlassHeadroom
            ) {
                invalidateDrawCache()
                view.invalidate()
            }
        }
        appliedEffectRevision = -1
    }

    override fun onDetach() {
        sourceObservation?.invoke()
        sourceObservation = null
        dynamicRangeObservation?.invoke()
        dynamicRangeObservation = null
        layerHeadroomTracker.reset()
        pendingLayerRecreate = false
        luminanceGeneration++
        luminanceJob?.cancel()
        luminanceJob = null
        luminanceCapturing = false
        releaseLuminanceLayers()
        val graphicsContext = requireGraphicsContext()
        graphicsLayer?.let { layer ->
            graphicsContext.releaseGraphicsLayer(layer)
            graphicsLayer = null
        }
        releaseSettledLayer()
        recordedKey = null
        atlasPasses?.release()
        atlasPasses = null
        atlasBackingLayer?.let(graphicsContext::releaseGraphicsLayer)
        atlasProducerLayer = null
        atlasBackingLayer = null
        consumerBacking.reset()
        foregroundClipPath = null
        foregroundClipRoundRect = null

        effectScope.reset()
        stationaryFrame = null
        completedLayout = false
        recordedSourceSignature = null
        layoutCoordinates = null
        exportedBackdrop?.clearRecordingCoordinates()
    }
}
