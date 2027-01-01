// Modified by Olbyine: a buried or missing second lobe ends the sampled field, which is filled together with its lens field.
// Resizing an open menu reveals its rows at their own size and follows the host within the same frame.
package io.github.neoruaa.glasmio.glass

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms

import androidx.annotation.RequiresApi
import io.github.neoruaa.glasmio.glass.render.isRuntimeShaderSupported
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.*

import android.graphics.RenderEffect
import android.os.Build
import android.graphics.RuntimeShader
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorSpace
import android.graphics.Shader
import android.util.Half
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import com.kyant.capsule.ContinuousRoundedRectangle
import kotlin.math.ceil
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.GlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.ProvideGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.sampleBackdropLuminance
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.InteractiveHighlight

/** Draw the moving contour at its physical dimensions, with one material and one portal. */
@Composable
fun LiquidMenuMorphSurface(
    motion: LiquidMenuMorphMotion,
    screenOrigin: Offset,
    backdrop: Backdrop,
    exportChildBackdrop: Boolean,
    sourcePortal: ToolbarMenuPortal?,
    shaderPrograms: LiquidMenuShaderPrograms?,
    menuScale: () -> Float,
    transformOrigin: TransformOrigin,
    highlight: InteractiveHighlight,
    sourceHasGlassBackground: Boolean = true,
    sourceMaterial: NavigationGlassMaterial? = null,
    sourceFrostRadius: Dp? = null,
    sourceMaterialPaint: (DrawScope.(Float) -> Unit)? = null,
    sourceUsesShadowLift: Boolean = true,
    sourceUsesInnerShadows: Boolean = true,
    sourceMaterialEffect: ((Float) -> RenderEffect)? = null,
    materialContext: GlassMaterialContext? = null,
    sourceNativeMaterial: GlassMaterialSource? = null,
    sourceBackdrop: Backdrop? = null,
    contentModifier: Modifier = Modifier,
    panelTransform: (GraphicsLayerScope.() -> Unit)? = null,
    menuScaleOrigin: TransformOrigin = transformOrigin,
    content: @Composable ColumnScope.(LayerBackdrop) -> Unit,
) {
    val localDensity = LocalDensity.current
    // [screenOrigin] reaches this composition one frame after the host moves.
    val liveOrigin = remember { mutableStateOf(screenOrigin) }
    val context = materialContext ?: rememberGlassMaterialContext()
    val colors = context.colors
    val appearance = LocalGlassAppearance.current
    val standardSourceMaterial = remember(sourceHasGlassBackground, sourceMaterial, sourceMaterialPaint,
        sourceMaterialEffect, context.darkFraction, appearance.resolvedGlassDiffusion) {
        if (sourceHasGlassBackground && sourceMaterialPaint == null && sourceMaterialEffect == null)
            GlassMaterialSource(
                NavigationMaterialRecipe.resolve(
                    context.darkFraction, sourceMaterial, glassDiffusion = appearance.resolvedGlassDiffusion,
                ),
            ) else null
    }
    val source = rememberCrossWindowBackdrop(backdrop)
    val anchorBackdrop = sourceBackdrop?.let { rememberCrossWindowBackdrop(it) }
    val renderer = rememberGlassMorphRenderer(
        source, active = true, blurRadius = NavigationGlassMaterial.RegularMedium.frostRadius,
        programs = shaderPrograms, materialPreset = NavigationGlassMaterial.RegularMedium, isDark = context.isDark,
        darkFraction = context.darkFraction,
    )
    // Prominent glass keeps the departing tint on a sharp material group.
    // Only the receiving group follows the Gaussian field. Ordinary tints share one pass.
    val departing = if (sourceHasGlassBackground && sourceNativeMaterial?.recipe?.hasTintMatrix() == true &&
        appearance.usesBackdrop && isRuntimeShaderSupported()
    ) {
        val mirror = rememberGlassMorphRenderer(
            source, active = true, materialPreset = NavigationGlassMaterial.RegularMedium,
            isDark = context.isDark, darkFraction = context.darkFraction,
        )
        remember(mirror) { DepartingMenuMaterial(mirror) }
    } else null
    val sourceShadow = remember(sourceMaterial, context.isDark) {
        NavigationDropShadowRenderer(
            renderScale = 1f,
            shadowRadius = sourceMaterial?.shadowRadius ?: 15.dp,
            shadowOffsetY = sourceMaterial?.shadowOffsetY ?: 8.dp,
            shadowAlpha = sourceMaterial?.let {
                if (context.isDark) it.darkShadowAlpha else it.lightShadowAlpha
            } ?: 0.02f,
            useNativeProfile = true,
            nativeMaterial = sourceMaterial,
        )
    }
    DisposableEffect(sourceShadow) {
        onDispose { sourceShadow.release() }
    }
    val portal = remember(shaderPrograms) {
        if (isRuntimeShaderSupported()) shaderPrograms?.portal ?: ShaderPrograms.create(LiquidMenuPortalShader) else null
    }
    DisposableEffect(portal) {
        onDispose {
            if (isRuntimeShaderSupported() && portal != null) bindLiquidMenuField(portal, null)
            LiquidMenuNativeField.release()
        }
    }
    val childBackdrop = rememberLayerBackdrop()
    val contourWorkspace = remember { LiquidMenuContourWorkspace() }
    val contourPath = remember { Path() }
    val buttonClip = remember { Path() }
    val menuClip = remember { Path() }
    val foregroundPaint = remember { Paint() }
    val samplingLayer = remember { GraphicsLayerBlockScope() }
    val fieldTexture = remember { LiquidMenuFieldTexture() }
    val portalField = remember { LiquidMenuGaussianField() }
    val portalTexture = remember { LiquidMenuFieldTexture() }
    val foreground = rememberGraphicsLayer()
    val sourceContents = rememberGraphicsLayer()
    val materialOpacity = rememberGraphicsLayer()
    val sourceGroupPaint = remember { Paint() }
    val sourceBlendPaint = remember { Paint() }
    fun DrawScope.mixSurfaces(band: Rect, fraction: Float, from: () -> Unit, to: () -> Unit) {
        if (fraction <= 0f) return from()
        if (fraction >= 1f) return to()
        val canvas = drawContext.canvas
        fun drawPart(alpha: Float, mode: BlendMode, draw: () -> Unit) {
            sourceBlendPaint.alpha = alpha
            sourceBlendPaint.blendMode = mode
            canvas.saveLayer(band, sourceBlendPaint)
            try { draw() } finally { canvas.restore() }
        }
        // Mix premultiplied surfaces in isolation from the popup's backdrop.
        canvas.saveLayer(band, sourceGroupPaint)
        try {
            drawPart(1f - fraction, BlendMode.SrcOver, from)
            drawPart(fraction, BlendMode.Plus, to)
        } finally {
            canvas.restore()
        }
    }
    val drawCache = remember(motion) { LiquidMenuDrawCache() }
    val hasPreview = sourceHasGlassBackground || sourcePortal != null
    val luminanceModifier = remember(source, context.luminanceState, motion, hasPreview) {
        val luminance = context.luminanceState
        if (luminance != null) Modifier.sampleBackdropLuminance(
            backdrop = source, luminanceState = luminance,
            sampleBounds = {
                val frame = motion.frame
                val outgoing = frame.sourceLobe?.takeIf { hasPreview }
                val panel = frame.bounds
                val bounds = outgoing?.let {
                    Rect(minOf(panel.left, it.left), minOf(panel.top, it.top),
                        maxOf(panel.right, it.right), maxOf(panel.bottom, it.bottom))
                } ?: panel
                bounds.translate(-liveOrigin.value)
            },
        ) else Modifier
    }
    val menuLayerBlock: GraphicsLayerScope.() -> Unit = {
        this.transformOrigin = transformOrigin
        val scale = menuScale()
        if (panelTransform == null) {
            applyGlassDragScale(highlight.pressProgress, highlight.offset)
        } else {
            panelTransform()
        }
        translationX = scale * translationX +
            (1f - scale) * (menuScaleOrigin.pivotFractionX - this.transformOrigin.pivotFractionX) * size.width
        translationY = scale * translationY +
            (1f - scale) * (menuScaleOrigin.pivotFractionY - this.transformOrigin.pivotFractionY) * size.height
        scaleX *= scale
        scaleY *= scale
    }
    fun DrawScope.drawSourceForeground(frame: LiquidMenuMorphFrame) {
        val retainedPortal = sourcePortal ?: return
        if (frame.sourceOpacity <= 0f) return
        val crop = retainedPortal.currentSourceBounds
        val target = motion.buttonForeground(crop.size)
        if (drawCache.recordedSource !== retainedPortal || drawCache.recordedSourceBounds != crop) {
            sourceContents.clip = true
            sourceContents.record(IntSize(ceil(crop.width).toInt(), ceil(crop.height).toInt())) {
                withTransform({ translate(-crop.left, -crop.top) }) { drawLayer(retainedPortal.layer) }
            }
            drawCache.recordedSource = retainedPortal
            drawCache.recordedSourceBounds = crop
        }
        sourceContents.renderEffect = if (frame.sourceBlur > 0.01f) {
            createAnimatedBlurComposeRenderEffect(
                frame.sourceBlur,
                Shader.TileMode.CLAMP,
                androidx.compose.ui.geometry.Size(sourceContents.size.width.toFloat(), sourceContents.size.height.toFloat()),
            )
        } else null
        sourceContents.alpha = frame.sourceOpacity
        drawForeground(target, buttonClip, liveOrigin.value, foregroundPaint) {
            drawLayer(sourceContents)
        }
    }
    fun DrawScope.drawRenderedSource(source: MenuSourceSurface, frame: LiquidMenuMorphFrame, target: Rect) {
        val crop = source.bounds
        withTransform({
            translate(target.left, target.top)
            scale(target.width / crop.width, target.height / crop.height, Offset.Zero)
            translate(-crop.left, -crop.top)
        }) { drawLayer(source.layer) }
        if (!source.includesForeground) drawSourceForeground(frame)
    }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // A fixed capture band avoids changing the sampled background as the contour moves.
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned {
                coordinates = it
                liveOrigin.value = it.localToScreen(Offset.Zero)
            }
            .then(luminanceModifier)
            .drawWithContent {
                val frame = motion.frame
                val blend = motion.renderedSourceBlend
                val retained = if (blend > 0f) sourcePortal?.renderedSource?.invoke() else null
                val target = motion.buttonViewport?.translate(-liveOrigin.value)
                if (retained == null || target == null || target.isEmpty) {
                    drawContent()
                } else if (blend >= 1f) {
                    drawRenderedSource(retained, frame, target)
                } else {
                    val menu = frame.bounds.translate(-liveOrigin.value)
                    val band = Rect(minOf(target.left, menu.left), minOf(target.top, menu.top),
                        maxOf(target.right, menu.right), maxOf(target.bottom, menu.bottom)).inflate(56.dp.toPx())
                    mixSurfaces(band, blend, { drawContent() }, { drawRenderedSource(retained, frame, target) })
                }
            }
            .graphicsLayer(menuLayerBlock)
            .then(if (panelTransform == null) highlight.gestureModifier else Modifier)
            .then(if (exportChildBackdrop) Modifier.layerBackdrop(childBackdrop).trackBackdropPosition(childBackdrop) else Modifier)
            .drawWithContent {
                val host = coordinates ?: return@drawWithContent
                val frame = motion.frame
                val lensHeight = frame.lensHeight
                val lensAmount = frame.lensAmount
                // A twentieth of a pixel moves nothing. The spring spends many frames below it.
                val displacing = -lensAmount > maxOf(.001f * density, .05f)
                val portalBlur = frame.portalBlur
                val atSource = sourceHasGlassBackground && frame.contentProgress == 0f &&
                    frame.sourceOpacity == 1f && frame.lensProgress == 0f && frame.portalBlur == 0f
                if (atSource && !drawCache.atSource) {
                    renderer.invalidateRecording()
                    departing?.renderer?.invalidateRecording()
                }
                drawCache.atSource = atSource
                val sourceExtent = motion.sourceBounds.size.minDimension
                val knownSourceMaterial = sourceNativeMaterial ?: standardSourceMaterial?.takeIf { sourceExtent > 0f }
                    ?.forSize(sourceExtent / density)
                val sourceFrost = if (sourceHasGlassBackground) {
                    sourceFrostRadius ?: sourceMaterial?.frostRadius ?: 5.dp
                } else 0.dp
                val sourceGeometry = if (sourceHasGlassBackground) navigationGlassGeometryProfile(
                    knownSourceMaterial?.minimumDimension?.takeIf(Float::isFinite) ?: (sourceExtent / density),
                    sourceMaterial,
                ) else null
                val worldContour = frame.surfaceContour(liveOrigin.value, hasPreview)
                val incoming = worldContour.incoming
                if (incoming.isEmpty) return@drawWithContent
                val radii = worldContour.incomingRadii
                val outgoing = worldContour.outgoing
                val minRadius = minOf(radii.x, radii.y)
                val effectiveSmoothing = worldContour.unionSmoothness
                val bounds = worldContour.exteriorBounds()
                val shape = worldContour.copy(
                    incoming = incoming.translate(-bounds.topLeft),
                    outgoing = outgoing?.translate(-bounds.topLeft),
                    workspace = contourWorkspace,
                )
                // UIKit's lens and backdrop have equal distances and Gaussian
                // radii but ovalize only the foreground displacement normals.
                val lensField = if (isRuntimeShaderSupported() && portal != null) {
                    if (displacing || portalBlur > .01f) contourWorkspace.lensField(shape, portalField)
                    else {
                        portalField.clear()
                        null
                    }
                } else null
                val path = contourPath.apply {
                    rewind()
                    addPath(shape.path(bounds.size))
                    translate(bounds.topLeft)
                }
                if (isRuntimeShaderSupported()) {
                    fieldTexture.update(shape.sampledField(), bounds.topLeft)
                    if (portal != null) portalTexture.update(lensField, bounds.topLeft)
                }
                // Evaluate the live block rather than the layer's possibly previous-frame
                // coordinate matrix. The measured screen origin belongs to the stable host.
                samplingLayer.reset(this, size)
                menuLayerBlock(samplingLayer)
                val sampleScale = Offset(samplingLayer.scaleX, samplingLayer.scaleY)
                val rootScreenOrigin = host.findRootCoordinates().localToScreen(Offset.Zero)
                val stableOrigin = liveOrigin.value - rootScreenOrigin
                val origin = stableOrigin + Offset(
                    size.width * samplingLayer.transformOrigin.pivotFractionX * (1f - sampleScale.x) + samplingLayer.translationX,
                    size.height * samplingLayer.transformOrigin.pivotFractionY * (1f - sampleScale.y) + samplingLayer.translationY,
                )
                val visualBounds = Rect(
                    origin.x + bounds.left * sampleScale.x, origin.y + bounds.top * sampleScale.y,
                    origin.x + bounds.right * sampleScale.x, origin.y + bounds.bottom * sampleScale.y,
                )
                // The native lens reaches 75 pt; dispersion can sample twice its
                // displacement. Reserve the complete optical range before the first frame.
                val sampleGuard = 56.dp.toPx()
                val opticalGuard = 2f * kotlin.math.abs(lensAmount) * maxOf(1f, sampleScale.x, sampleScale.y) + 50.dp.toPx()
                val required = visualBounds.inflate(opticalGuard)
                val previousCapture = drawCache.viewport
                val captureBounds = if (previousCapture == null) Rect(
                    minOf(origin.x, visualBounds.left) - sampleGuard,
                    minOf(origin.y, visualBounds.top) - sampleGuard,
                    maxOf(origin.x + size.width * sampleScale.x, visualBounds.right) + sampleGuard,
                    maxOf(origin.y + size.height * sampleScale.y, visualBounds.bottom) + sampleGuard,
                ) else growMenuCapture(previousCapture, required, if (sourceHasGlassBackground) 0f else 32f)
                drawCache.viewport = captureBounds
                val capture = if (appearance.usesBackdrop && knownSourceMaterial != null && sourceGeometry?.captureScale == 0.5f) {
                    val frost = sourceFrost.toPx() * sourceGeometry.captureScale
                    val clear = sourceMaterial == NavigationGlassMaterial.Clear
                    val maximumLod = nativeNavigationGlassLod(if (clear) frost else frost * (8f / 5f))
                    val outer = if (clear || !appearance.usesRefraction) 0f else
                        sourceGeometry.outerAmount * density * sourceGeometry.captureScale
                    alignNavigationGlassCapture(captureBounds, motion.sourceBounds.topLeft - rootScreenOrigin,
                        navigationGlassMipSupport(maximumLod) + outer, sourceGeometry.captureScale, maximumLod)
                } else captureBounds
                if (sourceHasGlassBackground && knownSourceMaterial == null && frame.contentProgress < 1f && outgoing != null) {
                    val sourceShape = LiquidMenuContour(Rect(Offset.Zero, outgoing.size),
                        Offset(frame.sourceRadiusX, frame.sourceRadiusY), null, Offset.Zero, 0f)
                    sourceShadow.draw(this, sourceShape, outgoing, alpha = 1f - frame.contentProgress, field = null, cutout = path)
                }
                fun DrawScope.drawMaterial(
                    material: LiquidMenuMaterial? = null,
                    sharp: DepartingMenuMaterial? = null,
                    outputAlpha: Float = 1f,
                    directDropShadowAlpha: Float? = null,
                ) {
                    val progress = material?.panelWeight ?: frame.contentProgress
                    val surfaceRenderer = sharp?.renderer ?: renderer
                    // The foreground displacement map never samples the backdrop.
                    surfaceRenderer.updateMenuMaterial(
                        sourceFrost + (NavigationGlassMaterial.RegularMedium.frostRadius - sourceFrost) * progress,
                        material?.refraction ?: motion.backdropRefraction(sourceGeometry),
                    )
                    val contour = if (sharp == null) shape else shape.copy(smoothing = 0f, workspace = sharp.workspace)
                    val outline = if (sharp == null) path else sharp.path.apply {
                        rewind()
                        addPath(contour.path(bounds.size))
                        translate(bounds.topLeft)
                    }
                    val glowPosition = highlight.highlightPosition(size)
                    val retainedMaterialEffect = if (knownSourceMaterial == null && Build.VERSION.SDK_INT < 36 && sourceHasGlassBackground &&
                        sourceMaterialEffect != null && appearance.usesBackdrop && isRuntimeShaderSupported()) {
                        val sourceEffect = sourceMaterialEffect(1f - progress)
                        val targetEffect = surfaceRenderer.materialEffect(context.isDark, progress)
                        RenderEffect.createChainEffect(targetEffect, sourceEffect)
                    } else null
                    surfaceRenderer.draw(
                        scope = this,
                        coordinates = host,
                        viewport = capture,
                        origin = origin,
                        bounds = bounds,
                        radius = minRadius,
                        cornerRadii = radii,
                        lensBounds = incoming,
                        secondaryLensBounds = outgoing,
                        secondaryLensRadii = Offset(frame.sourceRadiusX, frame.sourceRadiusY),
                        lensSmoothing = effectiveSmoothing,
                        menuField = sharp?.field ?: fieldTexture,
                        shape = contour,
                        outlinePath = outline,
                        tint = colors.container,
                        highlightAlpha = 1f,
                        additionalOptics = true,
                        navigationMaterial = true,
                        shadowLiftProgress = if (sourceHasGlassBackground && !sourceUsesShadowLift) progress else 1f,
                        innerShadowProgress = if (sourceHasGlassBackground && !sourceUsesInnerShadows) progress else 1f,
                        sourceFilterMaterial = sourceMaterial,
                        sourceFilterProgress = progress.takeIf { sourceHasGlassBackground },
                        sourceNativeMaterial = knownSourceMaterial.takeIf { sourceHasGlassBackground },
                        pressHighlight = GlassPressHighlight(
                            highlight.pressProgress,
                            Offset((glowPosition.x - incoming.left) / incoming.width,
                                (glowPosition.y - incoming.top) / incoming.height),
                            highlight.glowProgress, highlight.dissipationProgress,
                        ),
                        pressHighlightBounds = incoming,
                        pressTint = highlight.materialTint,
                        pressClear = highlight.materialClear,
                        pressIsDark = context.isDark,
                        dropShadowAlpha = directDropShadowAlpha ?: if (sourceHasGlassBackground) progress
                            else if (progress < 1f) 0f else 1f,
                        materialEffect = retainedMaterialEffect,
                        materialPaint = if (retainedMaterialEffect != null) null else if (sourceHasGlassBackground) {
                            {
                                // Weight each original fill on the same sampled backing so
                                // non-SrcOver blend modes retain their native destination.
                                val sourceAlpha = 1f - progress
                                if (sourceAlpha > 0f) {
                                    if (sourceMaterialPaint != null) sourceMaterialPaint(sourceAlpha)
                                    else if (appearance.usesBackdrop) {
                                        surfaceRenderer.paintMaterial(this, context.isDark, sourceMaterial, sourceAlpha)
                                    } else {
                                        drawRect(
                                            colors.container.copy(alpha = if (appearance.reduceTransparency) 1f
                                            else colors.container.alpha * 1.25f),
                                            alpha = sourceAlpha,
                                        )
                                    }
                                }
                                if (progress > 0f) {
                                    if (appearance.usesBackdrop) {
                                        surfaceRenderer.paintMaterial(this, context.isDark, NavigationGlassMaterial.RegularMedium, progress)
                                    } else {
                                        drawRect(
                                            colors.container.copy(alpha = if (appearance.reduceTransparency) 1f
                                            else (colors.container.alpha * 1.25f).coerceIn(0f, 1f)),
                                            alpha = progress,
                                        )
                                    }
                                }
                            }
                        } else null,
                        isDark = context.isDark,
                        sampleScale = sampleScale,
                        outputAlpha = outputAlpha,
                        anchorBackdrop = anchorBackdrop,
                    )
                }
                if (departing != null && sourceGeometry != null) {
                    val groups = motion.prominentMaterials(sourceGeometry)
                    mixSurfaces(bounds.inflate(sampleGuard), groups.receiving.opacity,
                        { drawMaterial(groups.departing, departing) },
                        { drawMaterial(groups.receiving) },
                    )
                } else if (!sourceHasGlassBackground && frame.contentProgress < 1f &&
                    highlight.glowProgress <= 0f &&
                    renderer.canCompleteDirectlyWithAlpha(
                        context.isDark, drawContext.canvas.nativeCanvas.isHardwareAccelerated,
                    )
                ) {
                    // Apply fade opacity directly inside the completion shader targeting the popup
                    // window so RenderThread never compiles the menu pipeline twice across alpha=1.
                    drawMaterial(outputAlpha = frame.contentProgress, directDropShadowAlpha = frame.contentProgress)
                } else if (!sourceHasGlassBackground && frame.contentProgress < 1f) {
                    // Fade the plain menu as one material group; opaque completion owns
                    // its final shadow without retaining an extra full-opacity layer.
                    renderer.drawDropShadow(this, shape, bounds, frame.contentProgress, cutout = path)
                    val preset = NavigationGlassMaterial.RegularMedium
                    val shadowPadding = ceil(preset.shadowRadius.toPx() * 1.5f) + 1.dp.toPx()
                    val shadowOffset = preset.shadowOffsetY.toPx()
                    val required = Rect(
                        bounds.left - shadowPadding,
                        bounds.top - shadowPadding + minOf(shadowOffset, 0f),
                        bounds.right + shadowPadding,
                        bounds.bottom + shadowPadding + maxOf(shadowOffset, 0f),
                    )
                    val previous = drawCache.materialCapture
                    val materialCapture = if (previous == null) required else Rect(
                        minOf(previous.left, required.left), minOf(previous.top, required.top),
                        maxOf(previous.right, required.right), maxOf(previous.bottom, required.bottom),
                    )
                    drawCache.materialCapture = materialCapture
                    val surfaceSize = size
                    materialOpacity.clip = true
                    materialOpacity.alpha = frame.contentProgress
                    materialOpacity.record(
                        density = localDensity,
                        layoutDirection = layoutDirection,
                        size = IntSize(ceil(materialCapture.width).toInt(), ceil(materialCapture.height).toInt()),
                    ) {
                        val previousSize = drawContext.size
                        drawContext.size = surfaceSize
                        try {
                            withTransform({ translate(-materialCapture.left, -materialCapture.top) }) {
                                drawMaterial()
                            }
                        } finally {
                            drawContext.size = previousSize
                        }
                    }
                    withTransform({ translate(materialCapture.left, materialCapture.top) }) {
                        drawLayer(materialOpacity)
                    }
                } else {
                    drawMaterial()
                }
                // Clip in physical surface space. Scaling a clipped full-size menu would
                // squeeze its corners and make the initial capsule rectangular.
                clipPath(path) {
                    if (!isRuntimeShaderSupported() || portal == null ||
                        (!displacing && portalBlur <= 0.01f)) {
                        this@drawWithContent.drawContent()
                    } else {
                        // AnimationKit filters the shared portal container: Gaussian first,
                        // then the same SDF displacement map used by the glass surface.
                        // The portal has one native displacement sample (75 pt max),
                        // plus the four-sigma support of its 4 pt global blur.
                        val initialGuard = 48.dp.toPx()
                        val initial = Rect(
                            minOf(0f, bounds.left) - initialGuard, minOf(0f, bounds.top) - initialGuard,
                            maxOf(size.width, bounds.right) + initialGuard, maxOf(size.height, bounds.bottom) + initialGuard,
                        )
                        val guard = kotlin.math.abs(lensAmount) + 4f * portalBlur + 1f
                        val needed = Rect(
                            minOf(0f, bounds.left) - guard, minOf(0f, bounds.top) - guard,
                            maxOf(size.width, bounds.right) + guard, maxOf(size.height, bounds.bottom) + guard,
                        )
                        val old = drawCache.foregroundCapture
                        val capture = if (old == null) initial
                            else growMenuCapture(old, needed, if (sourceHasGlassBackground) 0f else 16f)
                        drawCache.foregroundCapture = capture
                        // Bound RuntimeShader RenderEffects (portal blur + warp) to the padded
                        // capture rectangle so Skia never allocates full-window intermediates.
                        foreground.clip = true
                        foreground.record(IntSize(ceil(capture.width).toInt(), ceil(capture.height).toInt())) {
                            withTransform({ translate(-capture.left, -capture.top) }) {
                                this@drawWithContent.drawContent()
                            }
                        }
                        portal.setFloatUniform("contentOrigin", capture.left, capture.top)
                        portal.setFloatUniform("drawingBounds", bounds.left - 1f, bounds.top - 1f, bounds.right + 1f, bounds.bottom + 1f)
                        portal.setFloatUniform("center", incoming.center.x, incoming.center.y)
                        portal.setFloatUniform("halfSize", incoming.width / 2f, incoming.height / 2f)
                        portal.setFloatUniform("cornerRadii", radii.x, radii.y)
                        portal.setFloatUniform("secondaryEnabled", if (outgoing != null) 1f else 0f)
                        val second = outgoing ?: incoming
                        portal.setFloatUniform("secondaryCenter", second.center.x, second.center.y)
                        portal.setFloatUniform("secondaryHalfSize", second.width / 2f, second.height / 2f)
                        portal.setFloatUniform("secondaryRadii", frame.sourceRadiusX, frame.sourceRadiusY)
                        portal.setFloatUniform("smoothing", effectiveSmoothing)
                        portal.setFloatUniform("height", lensHeight)
                        portal.setFloatUniform("amount", lensAmount)
                        bindLiquidMenuField(portal, portalTexture)
                        val warp = RenderEffect.createRuntimeShaderEffect(portal, "content")
                        foreground.renderEffect = (if (portalBlur > 0.01f) {
                            val portalBlurEffect = createAnimatedBlurRenderEffect(portalBlur, Shader.TileMode.DECAL)
                            if (portalBlurEffect != null) RenderEffect.createChainEffect(warp, portalBlurEffect) else warp
                        } else warp).asComposeRenderEffect()
                        withTransform({ translate(capture.left, capture.top) }) { drawLayer(foreground) }
                    }
                }
            }
            // Draw the press light with the moving surface.
            .then(highlight.modifier),
    ) {
        if (sourcePortal != null) {
            Box(Modifier.fillMaxSize().drawWithContent {
                drawSourceForeground(motion.frame)
            })
        }
        Column(
            Modifier.fillMaxSize().drawWithContent {
                if (motion.frame.contentProgress > 0f) {
                    drawForeground(motion.menuForeground(), menuClip, liveOrigin.value, foregroundPaint) {
                        this@drawWithContent.drawContent()
                    }
                }
            }.graphicsLayer {
                val frame = motion.frame
                alpha = frame.contentProgress
                val blur = frame.contentBlur
                clip = blur > 0.01f
                renderEffect = if (blur > 0.01f) {
                    createAnimatedBlurComposeRenderEffect(blur, Shader.TileMode.CLAMP, size)
                } else null
            }.padding(10.dp).then(contentModifier),
        ) {
            ProvideGlassMaterialContext(context) { content(childBackdrop) }
        }
    }
}

/** Each portal clips the unwarped contents, even if the two glass shapes already overlap. */
private inline fun DrawScope.drawForeground(
    foreground: LiquidMenuForeground,
    path: Path,
    screenOrigin: Offset,
    paint: Paint,
    draw: DrawScope.() -> Unit,
) {
    val old = foreground.previous
    if (old == null) {
        drawPortal(foreground, path, screenOrigin, paint, 1f, draw)
    } else {
        val opacity = old.opacity + foreground.opacity
        drawPortal(old, path, screenOrigin, paint, old.opacity / opacity, draw)
        drawPortal(foreground, path, screenOrigin, paint, foreground.opacity / opacity, draw)
    }
}

private inline fun DrawScope.drawPortal(
    foreground: LiquidMenuForeground,
    path: Path,
    screenOrigin: Offset,
    paint: Paint,
    fraction: Float,
    draw: DrawScope.() -> Unit,
) {
    val bounds = foreground.viewport.translate(-screenOrigin)
    if (bounds.isEmpty || fraction <= 0f) return
    path.rewind()
    if (foreground.continuous) {
        val shape = ContinuousRoundedRectangle(foreground.radius.toDp())
        path.addOutline(shape.createOutline(bounds.size, layoutDirection, this))
        path.translate(bounds.topLeft)
    } else {
        path.addRoundRect(RoundRect(bounds, CornerRadius(foreground.radius)))
    }
    val canvas = drawContext.canvas
    if (fraction < 1f) {
        paint.alpha = fraction
        canvas.saveLayer(bounds, paint)
    }
    try {
        clipPath(path) {
            withTransform({
                translate(bounds.left, bounds.top)
                scale(foreground.scale, foreground.scale, Offset.Zero)
            }, draw)
        }
    } finally {
        if (fraction < 1f) canvas.restore()
    }
}

/** Plain and glass previews both participate in the field. Material opacity is independent. */
internal fun LiquidMenuMorphFrame.surfaceContour(
    screenOrigin: Offset,
    hasPreview: Boolean,
): LiquidMenuContour {
    val incoming = bounds.translate(-screenOrigin)
    val radii = Offset(radiusX, radiusY)
    val sourceRadii = Offset(sourceRadiusX, sourceRadiusY)
    val source = sourceLobe?.takeIf { hasPreview }?.translate(-screenOrigin)
    val outgoing = source?.takeUnless { isOutgoingBuried(it, sourceRadii, incoming, radii) }
    // V2 animates gaussianRadius on the whole union. CASDFLayer.smoothness
    // stays zero, including the frames where both elements overlap.
    // Once the source is buried only the corners are still blurred, by about smoothing^2 / (2 * radius).
    // Below half a pixel that is invisible, while the grid grows denser with every frame.
    val blurred = outgoing != null || smoothing * smoothing > minOf(radii.x, radii.y)
    return LiquidMenuContour(
        incoming, radii, outgoing, sourceRadii,
        if (blurred) smoothing else 0f, unionSmoothness = 0f, ovalizedNormals = false,
    )
}

/** True once [outgoing] lies inside [incoming]. Their union has no smoothing of its own, so it is [incoming] alone then. */
private fun isOutgoingBuried(outgoing: Rect, outgoingRadii: Offset, incoming: Rect, incomingRadii: Offset): Boolean {
    if (outgoing.isEmpty || incoming.isEmpty) return false
    val field = RoundedMenuField(incoming, incomingRadii)
    val radius = minOf(outgoingRadii.x, outgoingRadii.y, outgoing.size.minDimension / 2f)
    val reach = radius + kotlin.math.hypot(outgoing.width / 2f - radius, outgoing.height / 2f - radius)
    return field.distance(outgoing.center.x, outgoing.center.y) + reach * field.cornerAspect <= .5f
}

private class DepartingMenuMaterial(val renderer: GlassMorphRenderer) {
    val workspace = LiquidMenuContourWorkspace()
    val path = Path()
    val field = LiquidMenuFieldTexture()
}

/** Draw-local recordings must not invalidate composition when their capture bands grow. */
private class LiquidMenuDrawCache {
    var atSource = false
    var recordedSource: ToolbarMenuPortal? = null
    var recordedSourceBounds: Rect? = null
    var foregroundCapture: Rect? = null
    var viewport: Rect? = null
    var materialCapture: Rect? = null
}

/** Signed FP16 data avoids color conversion, premultiplication and RGBA8 distance quantization. */
class LiquidMenuFieldTexture {
    private var current: BitmapShader? = null
    private var generation = Long.MIN_VALUE
    private var sampled: LiquidMenuGaussianField? = null
    private var upload: ByteBuffer? = null
    var origin = Offset.Zero
        private set
    val step: Float get() = sampled?.step ?: 1f
    val width: Int get() = sampled?.width ?: 1
    val height: Int get() = sampled?.height ?: 1
    val input: BitmapShader? get() = if (sampled != null) current else null

    // RGBA_F16 storage requires the raw half-float bits, rather than numeric conversion.
    @android.annotation.SuppressLint("HalfFloat")
    fun update(value: LiquidMenuGaussianField?, offset: Offset) {
        val previous = sampled
        sampled = value
        if (value == null) {
            // Runtime shaders bind the empty field below. Their older native display
            // lists keep their own bitmap references until rendering has finished.
            current = null
            upload = null
            generation = Long.MIN_VALUE
            return
        }
        origin = value.origin + offset
        if (previous === value && generation == value.generation) return
        generation = value.generation
        // RenderEffect snapshots retain their child shader's pixels by reference. A field
        // nested in RuntimeShader is not covered by HWUI's direct BitmapShader pinning.
        // Publish each generation once, then leave it untouched until its last native
        // display-list reference is released. A frame-counted ring cannot bound RT latency.
        val bitmap = Bitmap.createBitmap(value.width, value.height, Bitmap.Config.RGBA_F16,
            false, ColorSpace.get(ColorSpace.Named.LINEAR_EXTENDED_SRGB)).apply { setPremultiplied(false) }
        // copyPixelsFromBuffer copies synchronously; upload storage is not GPU-owned.
        if ((upload?.capacity() ?: 0) < bitmap.byteCount) {
            val capacity = maxOf(bitmap.byteCount.toLong(),
                (upload?.capacity() ?: 0).toLong() * 3 / 2, 4096L)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            upload = null
            upload = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder())
        }
        val bytes = requireNotNull(upload)
        bytes.clear()
        val stride = bitmap.rowBytes
        if (!LiquidMenuNativeField.pack(value.rgba, value.width, value.height, stride, bytes)) {
            repeat(value.height) { row ->
                bytes.position(row * stride)
                val start = row * value.width * 4
                for (i in start until start + value.width * 4) bytes.putShort(Half.toHalf(value.rgba[i]))
            }
        }
        bytes.rewind()
        bitmap.copyPixelsFromBuffer(bytes)
        current = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            if (isRuntimeShaderSupported()) setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
    }
}

private val EmptyLiquidMenuField by lazy {
    val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.RGBA_F16,
        false, ColorSpace.get(ColorSpace.Named.LINEAR_EXTENDED_SRGB)).apply { setPremultiplied(false) }
    BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        if (isRuntimeShaderSupported()) setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
fun bindLiquidMenuField(
    shader: RuntimeShader,
    field: LiquidMenuFieldTexture?,
    coordinateScale: Offset = Offset(1f, 1f),
    coordinateOffset: Offset = Offset.Zero,
) {
    val input = field?.input
    shader.setInputBuffer("smoothedField", input ?: EmptyLiquidMenuField)
    shader.setFloatUniform("smoothedFieldEnabled", if (input != null) 1f else 0f)
    val step = field?.step ?: 1f
    val origin = field?.origin ?: Offset.Zero
    shader.setFloatUniform("fieldCoordinateScale", 1f / (coordinateScale.x * step), 1f / (coordinateScale.y * step))
    shader.setFloatUniform("fieldCoordinateOffset",
        (-coordinateOffset.x / coordinateScale.x - origin.x) / step + 0.5f,
        (-coordinateOffset.y / coordinateScale.y - origin.y) / step + 0.5f,
    )
    val distanceScale = minOf(coordinateScale.x, coordinateScale.y)
    shader.setFloatUniform("fieldDistanceScale", distanceScale)
    shader.setFloatUniform("fieldGradientScale", distanceScale / coordinateScale.x, distanceScale / coordinateScale.y)
    shader.setFloatUniform("fieldExtent", field?.width?.toFloat() ?: 1f, field?.height?.toFloat() ?: 1f)
}

// QuartzCore sdf_glass_displacement followed by displacement_map_lpf.
private const val PortalGeometry = """
uniform shader content;
uniform float2 contentOrigin;
uniform float4 drawingBounds;
uniform float2 center;
uniform float2 halfSize;
uniform float2 cornerRadii;
uniform float height;
uniform float amount;
"""

private const val PortalDisplacement = """
half4 main(float2 coord) {
    float2 point = coord + contentOrigin;
    if (point.x < drawingBounds.x || point.y < drawingBounds.y ||
        point.x > drawingBounds.z || point.y > drawingBounds.w) return half4(0.0);
    float3 field = liquidFieldGradient(point);
    float inside = -field.x;
    float aa = max(abs(field.y) + abs(field.z), 0.0001);
    float coverage = inside < -5.0 ? 0.0 : clamp(inside / aa + 0.5, 0.0, 1.0);
    if (coverage < 0.0039215686) return half4(0.0);
    float t = clamp(inside / max(height, 0.0001), 0.0, 1.0);
    float profile = sqrt(max(1.0 - (1.0 - t) * (1.0 - t), 0.0));
    float innerAA = clamp((height - inside) / aa + 0.5, 0.0, 1.0);
    return content.eval(coord + amount * field.yz * (1.0 - profile) * innerAA) * half(coverage);
}
"""


const val LiquidMenuPortalShader = PortalGeometry + """
uniform float secondaryEnabled;
uniform float2 secondaryCenter;
uniform float2 secondaryHalfSize;
uniform float2 secondaryRadii;
uniform float smoothing;
""" + LiquidMorphFieldShader + PortalDisplacement

