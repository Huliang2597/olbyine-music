package com.olbyine.music.ui

import io.github.neoruaa.glasmio.glass.GlassRest
import io.github.neoruaa.glasmio.glass.LocalGlassRest
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import io.github.neoruaa.glasmio.glass.render.backdrops.RoutedBackdrop
import android.graphics.ColorMatrixColorFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import com.olbyine.music.diagnostics.VerboseLog
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop

internal object GlassMotion {
    init {
        // 播放页拖动、翻页时玻璃相对背景在动。只让玻璃重新取景，滤镜参数没变就不重建
        io.github.neoruaa.glasmio.glass.render.BackdropMotion.observe = { frame; readDrivers() }
    }

    var frame by mutableIntStateOf(0)
        private set

    fun bump() {
        frame++
    }

    private val drivers = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun readDrivers() {
        drivers.forEach { it() }
    }

    @Composable
    fun Drive(read: () -> Unit) {
        val current = androidx.compose.runtime.rememberUpdatedState(read)
        androidx.compose.runtime.DisposableEffect(Unit) {
            val driver: () -> Unit = { current.value() }
            drivers.add(driver)
            onDispose { drivers.remove(driver) }
        }
    }
}

@Stable
internal class BackdropSource {
    internal var layer: GraphicsLayer? = null
    internal var coordinates: LayoutCoordinates? = null
    internal var placement by mutableIntStateOf(0)

    /** 同一张截图层给 Glasmio 用的入口，没开 Glasmio 时是空的 */
    internal var glasmio: LayerBackdrop? = null

    /** 这一层透明的地方要接着往下透的背景 */
    internal var under: BackdropSource? = null

    /** 自己不录画面，转去读别的几层，见 [BarSources] */
    internal var routed: RoutedBackdrop? = null
    internal var route by mutableStateOf<List<BackdropSource>>(emptyList())

    /** 交给 Glasmio 取样的入口 */
    internal val glass: Backdrop? get() = routed ?: glasmio

    /** 真正录了画面的那几层，从下到上 */
    internal val recorded: List<BackdropSource> get() = route.ifEmpty { listOf(this) }

    private var placedSize = androidx.compose.ui.unit.IntSize.Zero
    private var placedStart = Offset.Unspecified
    private var placedEnd = Offset.Unspecified

    /** 取景源挂在滚动列表上时，每滚一帧都会收到一次位置回调，其实它自己没动。真的挪了才让玻璃重新取景 */
    internal fun placed(at: LayoutCoordinates) {
        val size = at.size
        val start = if (at.isAttached) at.localToScreen(Offset.Zero) else Offset.Unspecified
        val end = if (at.isAttached) at.localToScreen(Offset(size.width.toFloat(), size.height.toFloat())) else Offset.Unspecified
        if (at === coordinates && at.isAttached && size == placedSize && start == placedStart && end == placedEnd) return
        coordinates = at
        placedSize = size
        placedStart = start
        placedEnd = end
        placement++
    }

    /** 自己画的那几种玻璃，以及各自取景几次。Glasmio 的由它自己数。所在的页面看不见时不算 */
    internal val readers = androidx.compose.runtime.mutableStateListOf<BackdropReader>()
    internal val readerCount: Int
        get() = readers.sumOf { if (it.rest?.resting == true) 0 else it.times } + (glasmio?.consumerCount ?: 0)
}

internal class BackdropReader(val times: Int, val rest: GlassRest?)

/** 只对页面自己那个窗口里的玻璃有效，从页面里弹出来的窗口照常画 */
@Composable
internal fun currentGlassRest(): GlassRest? {
    val view = LocalView.current
    return LocalGlassRest.current?.takeIf { it.view === view }
}

private class HiddenPageRest(
    override val view: android.view.View,
    private val parent: GlassRest?,
    hidden: androidx.compose.runtime.State<() -> Boolean>,
) : GlassRest {
    val hidden by androidx.compose.runtime.derivedStateOf { hidden.value() }
    var settled by mutableStateOf(false)
    override val resting: Boolean get() = (settled && hidden) || parent?.resting == true
}

/**
 * 页面被别的页整个盖住、透明度已经是 0 时，系统仍会把它里面每块玻璃的滤镜照常算一遍：底下的流光背景每帧都在动，
 * 看不见的那一页就和看得见的一样费。[hidden] 之后让这一页的玻璃歇着，要露出来的那一帧就画回来，看到的画面不变。
 * 刚盖住的一小会儿照常画：来回划时不用反复重建，提前备好的页面也有机会先把玻璃准备好。
 */
@Composable
internal fun RestHiddenGlass(hidden: () -> Boolean, content: @Composable () -> Unit) {
    val view = LocalView.current
    val parent = currentGlassRest()
    val current = androidx.compose.runtime.rememberUpdatedState(hidden)
    val rest = remember(view, parent) { HiddenPageRest(view, parent, current) }
    androidx.compose.runtime.LaunchedEffect(rest) {
        androidx.compose.runtime.snapshotFlow { rest.hidden }.collectLatest { covered ->
            rest.settled = false
            if (covered) {
                delay(700)
                rest.settled = true
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalGlassRest provides rest, content = content)
}

/** 登记从 [readFrom] 取景的次数 */
@Composable
internal fun CountBackdropReaders(readFrom: List<BackdropSource>, times: Int = 1) {
    val rest = currentGlassRest()
    val sources = readFrom.flatMap { it.recorded }
    androidx.compose.runtime.DisposableEffect(sources, times, rest) {
        val reader = BackdropReader(times, rest)
        sources.forEach { it.readers += reader }
        onDispose { sources.forEach { it.readers -= reader } }
    }
}

/**
 * 被多块玻璃取景的整页内容，每帧按原尺寸只画一次，屏幕和每块玻璃都用这一张图。
 * 不这样做的话，每块玻璃、每档模糊都要把整页从头重画一遍，全排在同一条渲染线程上，CPU 和 GPU 都闲着也会掉帧。
 * 分辨率、刷新时机和效果都不变。放在取景修饰符的最里面；只给铺满自己范围、内容不会溢出去的页面用。
 *
 * [coui]：外面已经有 [couiDockSource] 时传 true。COUI 的取景源自己就会先把整页画成一张图，这里再离屏一次等于整屏多画一遍，
 * 所以只留一个普通图层：页面内容变化时只重录这一层，不惊动取景源。
 */
internal fun Modifier.sharedRaster(source: BackdropSource?, coui: Boolean = false, hold: () -> Boolean = { false }): Modifier =
    if ((source == null && !coui) || Build.VERSION.SDK_INT < 31) this
    else graphicsLayer {
        compositingStrategy = if (!coui && ((source != null && source.readerCount >= 2) || hold())) {
            androidx.compose.ui.graphics.CompositingStrategy.Offscreen
        } else {
            androidx.compose.ui.graphics.CompositingStrategy.Auto
        }
    }

@Composable
internal fun rememberBackdropSource(): BackdropSource {
    val layer = rememberGraphicsLayer()
    val glasmio = if (LocalGlasmio.current) rememberLayerBackdrop(layer) else null
    return remember(layer, glasmio) { BackdropSource().also { it.layer = layer; it.glasmio = glasmio } }
}

internal fun Modifier.hiddenBackdropSource(source: BackdropSource): Modifier = this
    .onGloballyPositioned(source::placed)
    .drawWithContent {
        source.layer?.record { this@drawWithContent.drawContent() }
    }

internal fun Modifier.backdropSource(source: BackdropSource): Modifier = this
    .onGloballyPositioned(source::placed)
    .then(
        // 菜单、弹窗开在别的窗口里，要靠登记的位置才知道背景在屏幕哪里，漏了就取不到背景
        source.glasmio?.let { Modifier.layerBackdrop(it, reuseContent = true).trackBackdropPosition(it) } ?: Modifier.drawWithContent {
            val layer = source.layer
            if (layer == null) {
                drawContent()
            } else {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
        },
    )

@Stable
internal data class GlassStyle(
    val cornerRadius: Dp,
    val blur: Dp,
    val tint: Color,
    val saturation: Float = 1.5f,
    val lens: Boolean = false,
    val refractionHeight: Dp = 24.dp,
    val refractionAmount: Dp = 24.dp,
    val dispersion: Boolean = false,
    val highlight: Color = Color.Transparent,
    val highlightWidth: Dp = 0.7.dp,
    val shadow: Dp = 0.dp,
    val fallback: Color = tint,
    val fadeEdge: Dp = 0.dp,
    val progressiveEdge: Dp = 0.dp,
    val hairline: Color = Color.Transparent,
    val tintFalloff: Boolean = false,
    val depthEffect: Boolean = false,
    val contrast: Float = 1f,
    /** 采不到背景时（安卓 11 及以下、背景还没量好）保持半透明，而不是铺成实色。给浮在封面上的小控件用 */
    val seeThrough: Boolean = false,
    /** 染色玻璃的颜色（主按钮），Glasmio 用它而不是 [tint] */
    val accent: Color? = null,
)

internal class GlassDynamics(
    val visibleHeight: (() -> Float)? = null,
    val materialAlpha: (() -> Float)? = null,
    val lensProgress: (() -> Float)? = null,
    val cornerRadius: (() -> Float)? = null,
    val materialize: (() -> Float)? = null,
)

internal fun Modifier.glass(
    source: BackdropSource?,
    style: GlassStyle,
    extraSources: List<BackdropSource> = emptyList(),
    dynamics: GlassDynamics? = null,
    sharpSources: List<BackdropSource> = emptyList(),
): Modifier = composed {
    if (LocalGlasmio.current && style.fitsGlasmio(dynamics, sharpSources.isNotEmpty())) {
        glasmioBackdrop(source, extraSources)?.let { return@composed this.glasmioGlass(it, style, dynamics) }
    }
    val style = style.tuned(LocalGlassTuning.current, androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < .5f)
    CountBackdropReaders(listOfNotNull(source) + extraSources + sharpSources, if (style.progressiveEdge > 0.dp) 3 else 1)
    val effectLayer = rememberGraphicsLayer()
    val sharpLayer = if (sharpSources.isEmpty()) null else rememberGraphicsLayer()
    val edgeLayers = if (style.progressiveEdge > 0.dp) {
        listOf(rememberGraphicsLayer(), rememberGraphicsLayer())
    } else {
        emptyList()
    }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var placement by remember { mutableIntStateOf(0) }
    val shaders = remember(style.lens, style.dispersion, style.highlight.alpha > 0f) {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { GlassShaders(style.lens, style.dispersion, style.highlight.alpha > 0f) }
                .onFailure { VerboseLog.w("OlbyineGlass", "Glass shaders unavailable", it) }
                .getOrNull()
        } else null
    }
    val rest = currentGlassRest()
    // 半透明的底下垫阴影会透出一圈脏边
    val shadow = if (style.seeThrough && (style.blur <= 0.dp || Build.VERSION.SDK_INT < 31)) 0.dp else style.shadow
    val dynamicRadius = dynamics?.cornerRadius
    val shapeModifier = if (dynamicRadius != null) {
        Modifier.graphicsLayer {
            shape = RoundedCornerShape(dynamicRadius().coerceAtLeast(0f))
            clip = true
            if (shadow > 0.dp) {
                shadowElevation = shadow.toPx() * (dynamics.materialize?.invoke()?.coerceIn(0f, 1f) ?: 1f)
                ambientShadowColor = Color.Black.copy(alpha = .35f)
                spotShadowColor = Color.Black.copy(alpha = .35f)
            }
        }
    } else {
        val shape = RoundedCornerShape(style.cornerRadius)
        Modifier
            .then(if (shadow > 0.dp) Modifier.shadow(shadow, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = .35f), spotColor = Color.Black.copy(alpha = .35f)) else Modifier)
            .clip(shape)
    }
    this
        .then(shapeModifier)
        .onGloballyPositioned {
            coordinates[0] = it
            placement++
        }
        .drawWithContent {
            if (rest?.resting == true) {
                drawContent()
                return@drawWithContent
            }
            placement
            GlassMotion.frame
            GlassMotion.readDrivers()
            source?.recorded?.forEach { it.placement }
            extraSources.forEach { it.placement }
            sharpSources.forEach { it.placement }
            val alpha = dynamics?.materialAlpha?.invoke()?.coerceIn(0f, 1f) ?: 1f
            val visible = (dynamics?.visibleHeight?.invoke() ?: size.height).coerceIn(0f, size.height)
            val materialize = dynamics?.materialize?.invoke()?.coerceIn(0f, 1f) ?: 1f
            val progress = (dynamics?.lensProgress?.invoke()?.coerceIn(0f, 1.5f) ?: 1f) * materialize
            val radius = (dynamicRadius?.invoke() ?: style.cornerRadius.toPx()).coerceIn(0f, size.minDimension / 2f)
            val fadePx = style.fadeEdge.toPx()
            val edgePx = style.progressiveEdge.toPx()
            val layered = alpha < 1f || fadePx > 0f || visible < size.height || edgePx > 0f
            if (alpha > 0.001f && visible > 0.5f && materialize > 0.001f) {
                if (layered) {
                    drawContext.canvas.saveLayer(
                        androidx.compose.ui.geometry.Rect(0f, 0f, size.width, visible),
                        androidx.compose.ui.graphics.Paint().apply { this.alpha = alpha },
                    )
                }
                val own = coordinates[0]
                if (edgePx > 0f && edgeLayers.size == 2) {
                    drawProgressive(
                        levels = listOf(edgeLayers[1], edgeLayers[0], effectLayer),
                        source = source,
                        extraSources = extraSources,
                        own = own,
                        style = style,
                        shaders = shaders,
                        visible = visible,
                        edgePx = edgePx,
                    )
                } else {
                    val full = androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)
                    val sampled = style.blur > 0.dp && drawSources(effectLayer, source, extraSources, own, style, progress, shaders,
                        region = full, blurScale = materialize, radius = radius)
                    if (sampled && style.tintFalloff) {
                        val tint = style.tint.copy(alpha = style.tint.alpha * materialize)
                        drawRect(
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to tint,
                                .55f to tint.copy(alpha = tint.alpha * .7f),
                                1f to tint.copy(alpha = tint.alpha * .35f),
                                startY = 0f,
                                endY = visible,
                            ),
                        )
                    } else if (sampled) {
                        drawRect(style.tint.copy(alpha = style.tint.alpha * materialize))
                    } else {
                        val solid = if (style.seeThrough) style.fallback.alpha else maxOf(style.fallback.alpha, .97f)
                        drawRect(style.fallback.copy(alpha = solid * materialize))
                    }
                    if (sharpLayer != null) {
                        drawSources(sharpLayer, null, sharpSources, own, style.copy(blur = 0.dp, saturation = 1f), progress, shaders,
                            region = full, blurScale = 1f, radius = radius)
                    }
                    if (style.hairline.alpha > 0f) {
                        val line = .6.dp.toPx().coerceAtLeast(1f)
                        drawRect(style.hairline, topLeft = Offset(0f, visible - line), size = androidx.compose.ui.geometry.Size(size.width, line))
                    }
                    if (fadePx > 0f) {
                        drawRect(
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color.Black,
                                .2f to Color.Black.copy(alpha = .93f),
                                .4f to Color.Black.copy(alpha = .74f),
                                .6f to Color.Black.copy(alpha = .46f),
                                .8f to Color.Black.copy(alpha = .17f),
                                1f to Color.Transparent,
                                startY = visible - fadePx,
                                endY = visible,
                            ),
                            topLeft = Offset(0f, visible - fadePx),
                            size = androidx.compose.ui.geometry.Size(size.width, fadePx),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                    val highlight = if (Build.VERSION.SDK_INT >= 33) shaders?.highlight else null
                    if (Build.VERSION.SDK_INT >= 33 && highlight != null && style.highlight.alpha > 0f && progress > 0.01f) {
                        val c = style.highlight
                        val a = (c.alpha * progress).coerceIn(0f, 1f)
                        val ready = runCatching {
                            highlight.setFloatUniform("size", size.width, size.height)
                            highlight.setFloatUniform("radius", radius)
                            highlight.setFloatUniform("lightDir", GlassLight.x, GlassLight.y)
                            highlight.setFloatUniform("falloff", 1f)
                            highlight.setFloatUniform("color", c.red * a, c.green * a, c.blue * a, a)
                        }.isSuccess
                        if (ready) {
                            drawRoundRect(
                                brush = ShaderBrush(highlight),
                                cornerRadius = CornerRadius(radius),
                                style = Stroke(style.highlightWidth.toPx() * 2f),
                                blendMode = BlendMode.Plus,
                            )
                        }
                    }
                }
                if (layered) drawContext.canvas.restore()
            }
            drawContent()
        }
}

internal enum class BlurEdge { TOP, BOTTOM }

internal fun Modifier.gradualBlur(
    source: BackdropSource,
    edge: BlurEdge = BlurEdge.BOTTOM,
    strength: Dp = 24.dp,
    layers: Int = 6,
    tint: Color = Color.Transparent,
    reveal: (() -> Float)? = null,
    solid: Dp = 0.dp,
    /** 不带过渡的那一段临时缩短多少像素 */
    trim: (() -> Float)? = null,
): Modifier = composed {
    val blurred = rememberGraphicsLayer()
    val cache = remember { GradualEffectCache() }
    CountBackdropReaders(listOf(source))
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var placement by remember { mutableIntStateOf(0) }
    val style = remember(strength) { GlassStyle(cornerRadius = 0.dp, blur = strength, tint = Color.Transparent, saturation = 1.08f) }
    val rest = currentGlassRest()
    this
        .onGloballyPositioned {
            coordinates[0] = it
            placement++
        }
        .drawWithContent {
            drawContent()
            if (rest?.resting == true) return@drawWithContent
            placement
            GlassMotion.frame
            GlassMotion.readDrivers()
            source.recorded.forEach { it.placement }
            val shown = (reveal?.invoke() ?: 1f).coerceIn(0f, 1f)
            if (shown <= .01f || size.height < 1f) return@drawWithContent
            val full = androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)
            val h = size.height
            val ramp = (h - solid.toPx() + (trim?.invoke() ?: 0f)).coerceIn(1f, h)
            fun yAt(u: Float) = if (edge == BlurEdge.BOTTOM) u * ramp else h - u * ramp
            val progressive = if (Build.VERSION.SDK_INT >= 33) cache.progressive(style.blur.toPx()) else null
            if (progressive != null) clipRect(0f, 0f, size.width, size.height) {
                drawSources(blurred, source, emptyList(), coordinates[0], style, 0f, null, region = full,
                    blurScale = shown, radius = 0f, effectScale = ProgressiveBlur.Scale, effect = {
                        progressive.effect(size, yAt(0f), yAt(1f), style.blur.toPx() * shown, layers, style.saturation)
                    })
            } else if (Build.VERSION.SDK_INT >= 31) {
                val bands = (0 until layers).mapNotNull { i ->
                    val t = (i + 1f) / layers
                    val level = (Math.pow(2.0, 4.0 * t).toFloat() - 1f) / 15f * shown
                    val blur = style.blur.toPx() * level
                    if (blur < .5f) null else GradualBand(kotlin.math.round(blur * 4f) / 4f, yAt(i.toFloat() / layers), yAt(t))
                }
                if (bands.isNotEmpty()) clipRect(0f, 0f, size.width, size.height) {
                    drawSources(blurred, source, emptyList(), coordinates[0], style, 0f, null, region = full,
                        blurScale = shown, radius = 0f, effect = { padding -> cache.effect(bands, style, padding) })
                }
            }
            if (tint.alpha > 0f) {
                val stops = Array(9) { k ->
                    val u = k / 8f
                    val alpha = u * u * u * (u * (u * 6f - 15f) + 10f)
                    u to tint.copy(alpha = tint.alpha * alpha * shown)
                }
                drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(*stops, startY = yAt(0f), endY = yAt(1f)),
                )
            }
        }
}

private data class GradualBand(val blur: Float, val from: Float, val to: Float)

/**
 * 每一档模糊都从同一张取景图算，按各自的过渡带叠好，一次画完。
 * 系统每帧会把取景的页面按引用次数从头走一遍，一档引用一次的话，页面里再套玻璃就会成倍地慢下去。
 */
private class GradualEffectCache {
    private var blur: ProgressiveBlur? = null
    private var unavailable = false

    /** 着色器编不出来的机型退回逐档叠加的画法 */
    @androidx.annotation.RequiresApi(33)
    fun progressive(strengthPx: Float): ProgressiveBlur? {
        if (unavailable) return null
        val reach = ProgressiveBlur.reach(strengthPx)
        blur?.let { if (it.limit == reach) return it }
        return runCatching { ProgressiveBlur(reach) }
            .onFailure { unavailable = true; VerboseLog.w("OlbyineGlass", "Progressive blur unavailable", it) }
            .getOrNull().also { blur = it }
    }

    private var key: Triple<List<GradualBand>, GlassStyle, Int>? = null
    private var value: androidx.compose.ui.graphics.RenderEffect? = null

    @androidx.annotation.RequiresApi(31)
    fun effect(bands: List<GradualBand>, style: GlassStyle, padding: Int): androidx.compose.ui.graphics.RenderEffect {
        val next = Triple(bands, style, padding)
        value?.let { if (key == next) return it }
        val color = android.graphics.RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(saturationMatrix(style.saturation, style.contrast)),
        )
        val stops = intArrayOf(0, 0xff000000.toInt())
        return bands.map { band ->
            val filtered = if (band.blur < 1f) color else {
                android.graphics.RenderEffect.createBlurEffect(band.blur, band.blur, color, Shader.TileMode.CLAMP)
            }
            val mask = android.graphics.RenderEffect.createShaderEffect(
                android.graphics.LinearGradient(0f, band.from + padding, 0f, band.to + padding, stops, null, Shader.TileMode.CLAMP),
            )
            android.graphics.RenderEffect.createBlendModeEffect(filtered, mask, android.graphics.BlendMode.DST_IN)
        }.reduce { below, above ->
            android.graphics.RenderEffect.createBlendModeEffect(below, above, android.graphics.BlendMode.SRC_OVER)
        }.asComposeRenderEffect().also { key = next; value = it }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawProgressive(
    levels: List<GraphicsLayer>,
    source: BackdropSource?,
    extraSources: List<BackdropSource>,
    own: LayoutCoordinates?,
    style: GlassStyle,
    shaders: GlassShaders?,
    visible: Float,
    edgePx: Float,
) {
    val bottom = visible
    val top = (visible - edgePx).coerceAtLeast(0f)
    val band = bottom - top
    val yHalf = bottom - band * .5f
    val yQuarter = bottom - band * .25f
    val specs = listOf(
        floatArrayOf(.25f, top, bottom, yQuarter, bottom),
        floatArrayOf(.5f, top, yQuarter, yHalf, yQuarter),
        floatArrayOf(1f, 0f, yHalf, top, yHalf),
    )
    var sampledAny = false
    specs.forEachIndexed { index, spec ->
        val region = androidx.compose.ui.geometry.Rect(0f, spec[1], size.width, spec[2])
        if (region.height < 0.5f) return@forEachIndexed
        drawContext.canvas.saveLayer(region, androidx.compose.ui.graphics.Paint())
        // 滤镜需要越界采样，但卷积留白不能覆盖下一档或可见栏下方的列表。
        drawContext.canvas.clipRect(region)
        val sampled = drawSources(levels[index], source, extraSources, own, style, 0f, shaders,
            region = region, blurScale = spec[0], radius = 0f)
        sampledAny = sampledAny || sampled
        if (spec[4] > spec[3] + 0.5f) {
            drawRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Black,
                    1f to Color.Transparent,
                    startY = spec[3],
                    endY = spec[4],
                ),
                topLeft = Offset(0f, spec[3]),
                size = androidx.compose.ui.geometry.Size(size.width, (region.bottom - spec[3]).coerceAtLeast(0f)),
                blendMode = BlendMode.DstIn,
            )
        }
        drawContext.canvas.restore()
    }
    val veil = if (sampledAny) style.tint else style.fallback
    if (visible > 1f) {
        val start = (top / visible).coerceIn(0f, .98f)
        val mid = ((top + band * .5f) / visible).coerceIn(start + .005f, .995f)
        drawRect(
            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to veil,
                start to veil,
                mid to veil.copy(alpha = veil.alpha * .42f),
                1f to veil.copy(alpha = 0f),
                startY = 0f,
                endY = visible,
            ),
            size = androidx.compose.ui.geometry.Size(size.width, visible),
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSources(
    effectLayer: GraphicsLayer,
    source: BackdropSource?,
    extraSources: List<BackdropSource>,
    own: LayoutCoordinates?,
    style: GlassStyle,
    progress: Float,
    shaders: GlassShaders?,
    region: androidx.compose.ui.geometry.Rect,
    blurScale: Float,
    radius: Float,
    /** 取景图自带的整套滤镜，收到的是图四周留白的宽度 */
    effect: ((padding: Int) -> androidx.compose.ui.graphics.RenderEffect)? = null,
    /** [effect] 自己会处理图的边缘、不用留白时，取景图可以录得小一些 */
    effectScale: Float = 1f,
): Boolean {
    if (own == null || !own.isAttached) return false
    if (Build.VERSION.SDK_INT < 31) return false
    val layers = (source?.recorded.orEmpty() + extraSources).mapNotNull { candidate ->
        val layer = candidate.layer
        val coordinates = candidate.coordinates
        if (layer != null && !layer.isReleased && coordinates != null && coordinates.isAttached) {
            val sameWindow = coordinates.findRootCoordinates() === own.findRootCoordinates()
            fun position(point: Offset): Offset = if (sameWindow) coordinates.localPositionOf(own, point)
                else coordinates.screenToLocal(own.localToScreen(point))
            val origin = position(Offset.Zero)
            if (!origin.x.isFinite() || !origin.y.isFinite()) return@mapNotNull null
            val scaleX = (position(Offset(1f, 0f)).x - origin.x).takeIf { it.isFinite() && it > 0.01f } ?: 1f
            val scaleY = (position(Offset(0f, 1f)).y - origin.y).takeIf { it.isFinite() && it > 0.01f } ?: 1f
            SampledLayer(layer, origin, scaleX, scaleY)
        } else null
    }
    if (layers.isEmpty()) return false
    val blurPx = style.blur.toPx() * blurScale
    val padding = if (effectScale < 1f) 0 else ceil(maxOf(blurPx * 2f, 2f)).toInt()
    val left = region.left.toInt()
    val top = region.top.toInt()
    val width = ceil(region.width).toInt().coerceAtLeast(1)
    val height = ceil(region.height).toInt().coerceAtLeast(1)
    val lensActive = Build.VERSION.SDK_INT >= 33 && style.lens && shaders?.lens != null && progress > 0.01f
    val down = when {
        effect != null -> effectScale
        lensActive -> 1f
        blurPx >= 24f -> .25f
        blurPx >= 10f -> .5f
        else -> 1f
    }
    if (down < 1f) {
        val scaledWidth = ceil((width + padding * 2) * down).toInt().coerceAtLeast(1)
        val scaledHeight = ceil((height + padding * 2) * down).toInt().coerceAtLeast(1)
        effectLayer.renderEffect = effect?.invoke(padding) ?: cachedEffect(effectLayer, style, blurPx * down)
        effectLayer.topLeft = IntOffset.Zero
        effectLayer.record(size = IntSize(scaledWidth, scaledHeight)) {
            scale(down, down, pivot = Offset.Zero) {
                layers.forEach { sampled ->
                    translate((padding - left).toFloat(), (padding - top).toFloat()) {
                        scale(1f / sampled.scaleX, 1f / sampled.scaleY, pivot = Offset.Zero) {
                            translate(-sampled.origin.x, -sampled.origin.y) { drawLayer(sampled.layer) }
                        }
                    }
                }
            }
        }
        translate((left - padding).toFloat(), (top - padding).toFloat()) {
            scale(1f / down, 1f / down, pivot = Offset.Zero) { drawLayer(effectLayer) }
        }
        return true
    }
    effectLayer.renderEffect = if (effect != null) effect(padding) else if (lensActive) {
        cachedGlassEffect(effectLayer, style, blurPx, left - padding, top - padding, shaders, progress, radius)
    } else {
        cachedEffect(effectLayer, style, blurPx)
    }
    effectLayer.topLeft = IntOffset(left - padding, top - padding)
    effectLayer.record(size = IntSize(width + padding * 2, height + padding * 2)) {
        layers.forEach { sampled ->
            translate((padding - left).toFloat(), (padding - top).toFloat()) {
                scale(1f / sampled.scaleX, 1f / sampled.scaleY, pivot = Offset.Zero) {
                    translate(-sampled.origin.x, -sampled.origin.y) { drawLayer(sampled.layer) }
                }
            }
        }
    }
    drawLayer(effectLayer)
    return true
}

private val effectCache = java.util.WeakHashMap<GraphicsLayer, CachedEffect>()

private class CachedEffect(val blur: Float, val saturation: Float, val contrast: Float, val effect: androidx.compose.ui.graphics.RenderEffect)

@androidx.annotation.RequiresApi(31)
private fun cachedEffect(layer: GraphicsLayer, style: GlassStyle, blurPx: Float): androidx.compose.ui.graphics.RenderEffect {
    val rounded = kotlin.math.round(blurPx * 4f) / 4f
    effectCache[layer]?.let { if (it.blur == rounded && it.saturation == style.saturation && it.contrast == style.contrast) return it.effect }
    var effect: android.graphics.RenderEffect = android.graphics.RenderEffect.createColorFilterEffect(
        ColorMatrixColorFilter(saturationMatrix(style.saturation, style.contrast)),
    )
    if (rounded >= 1f) {
        effect = android.graphics.RenderEffect.createBlurEffect(rounded, rounded, effect, Shader.TileMode.CLAMP)
    }
    return effect.asComposeRenderEffect().also { effectCache[layer] = CachedEffect(rounded, style.saturation, style.contrast, it) }
}

private data class LensKey(
    val blur: Float, val offsetX: Int, val offsetY: Int, val width: Float, val height: Float, val radius: Float,
    val progress: Float, val style: GlassStyle, val density: Float,
)

private class CachedLens(val key: LensKey, val effect: androidx.compose.ui.graphics.RenderEffect)

private val lensCache = java.util.WeakHashMap<GraphicsLayer, CachedLens>()

/** 透镜效果参数没变（静止时、只有背景内容在动时）就复用上一帧的 RenderEffect，不再每帧重建着色器链。 */
@androidx.annotation.RequiresApi(31)
private fun androidx.compose.ui.graphics.drawscope.DrawScope.cachedGlassEffect(
    layer: GraphicsLayer,
    style: GlassStyle,
    blurPx: Float,
    offsetX: Int,
    offsetY: Int,
    shaders: GlassShaders?,
    progress: Float,
    radius: Float,
): androidx.compose.ui.graphics.RenderEffect {
    val key = LensKey(
        kotlin.math.round(blurPx * 4f) / 4f, offsetX, offsetY, size.width, size.height, radius,
        kotlin.math.round(progress * 1000f) / 1000f, style, density,
    )
    lensCache[layer]?.let { if (it.key == key) return it.effect }
    return glassEffect(style, key.blur, offsetX, offsetY, shaders, key.progress, radius)
        .also { lensCache[layer] = CachedLens(key, it) }
}

private class SampledLayer(val layer: GraphicsLayer, val origin: Offset, val scaleX: Float, val scaleY: Float)

@androidx.annotation.RequiresApi(31)
private fun androidx.compose.ui.graphics.drawscope.DrawScope.glassEffect(
    style: GlassStyle,
    blurPx: Float,
    offsetX: Int,
    offsetY: Int,
    shaders: GlassShaders?,
    progress: Float,
    radius: Float,
): androidx.compose.ui.graphics.RenderEffect {
    var effect: android.graphics.RenderEffect = android.graphics.RenderEffect.createColorFilterEffect(
        ColorMatrixColorFilter(saturationMatrix(style.saturation, style.contrast)),
    )
    if (blurPx >= 1f) {
        effect = android.graphics.RenderEffect.createBlurEffect(blurPx, blurPx, effect, Shader.TileMode.CLAMP)
    }
    val lens = if (Build.VERSION.SDK_INT >= 33) shaders?.lens else null
    if (style.lens && lens != null && Build.VERSION.SDK_INT >= 33 && progress > 0.01f) {
        val lensEffect = runCatching {
            lens.setFloatUniform("size", size.width, size.height)
            lens.setFloatUniform("offset", offsetX.toFloat(), offsetY.toFloat())
            lens.setFloatUniform("radius", radius)
            lens.setFloatUniform(
                "refractionHeight",
                (style.refractionHeight.toPx() * progress).coerceIn(1f, size.minDimension / 2f),
            )
            lens.setFloatUniform("refractionAmount", -style.refractionAmount.toPx() * progress)
            lens.setFloatUniform("depthEffect", if (style.depthEffect) 1f else 0f)
            if (style.dispersion) lens.setFloatUniform("chromaticAberration", 1f)
            android.graphics.RenderEffect.createRuntimeShaderEffect(lens, "content")
        }.getOrNull()
        if (lensEffect != null) {
            effect = android.graphics.RenderEffect.createChainEffect(lensEffect, effect)
        }
    }
    return effect.asComposeRenderEffect()
}

private fun saturationMatrix(saturation: Float, contrast: Float = 1f): FloatArray {
    val inv = 1f - saturation
    val r = 0.213f * inv * contrast
    val g = 0.715f * inv * contrast
    val b = 0.072f * inv * contrast
    val s = saturation * contrast
    val shift = (0.5f - 0.5f * contrast) * 255f
    return floatArrayOf(
        r + s, g, b, 0f, shift,
        r, g + s, b, 0f, shift,
        r, g, b + s, 0f, shift,
        0f, 0f, 0f, 1f, 0f,
    )
}

private val LIGHT_X = cos(Math.toRadians(45.0)).toFloat()
private val LIGHT_Y = sin(Math.toRadians(45.0)).toFloat()

@androidx.annotation.RequiresApi(33)
private class GlassShaders(lens: Boolean, dispersion: Boolean, highlight: Boolean) {
    val lens: RuntimeShader? = if (lens) ShaderPrograms.create(if (dispersion) LENS_DISPERSION_AGSL else LENS_AGSL) else null
    val highlight: RuntimeShader? = if (highlight) ShaderPrograms.create(HIGHLIGHT_AGSL) else null
}

private const val ROUNDED_RECT_SDF = """
float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}
"""

private const val LENS_UNIFORMS = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float radius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float chromaticAberration;
uniform float depthEffect;
"""

private const val LENS_AGSL = LENS_UNIFORMS + ROUNDED_RECT_SDF + """
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));
    return content.eval(coord + d * grad);
}
"""

private const val LENS_DISPERSION_AGSL = LENS_UNIFORMS + ROUNDED_RECT_SDF + """
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));
    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration *
        ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color = half4(0.0);
    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5;
    color.a += red.a / 7.0;
    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5;
    color.g += orange.g / 7.0;
    color.a += orange.a / 7.0;
    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5;
    color.g += yellow.g / 3.5;
    color.a += yellow.a / 7.0;
    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5;
    color.a += green.a / 7.0;
    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5;
    color.b += cyan.b / 3.0;
    color.a += cyan.a / 7.0;
    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0;
    color.a += blue.a / 7.0;
    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0;
    color.b += purple.b / 3.0;
    color.a += purple.a / 7.0;
    return color;
}
"""

private const val HIGHLIGHT_AGSL = """
uniform float2 size;
uniform float radius;
uniform float2 lightDir;
uniform float falloff;
uniform half4 color;

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float d = dot(grad, lightDir);
    float intensity = pow(abs(d), falloff);
    return color * half(intensity);
}
"""
