package com.olbyine.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.key
import io.github.neoruaa.glasmio.glass.rememberSettledBackdrop
import io.github.neoruaa.glasmio.glass.rememberCrossWindowBackdrop
import android.os.Build
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import com.olbyine.music.data.HapticArea
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.GlasmioMenuAnchorState
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.liquidMenuNeedsColorManagement
import io.github.neoruaa.glasmio.glass.navigationGlassBackground
import io.github.neoruaa.glasmio.glass.prewarmLiquidMenuMaterialShaders
import io.github.neoruaa.glasmio.glass.rememberNavigationInnerShadows
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.icons.GlasmioIconResolver
import io.github.neoruaa.glasmio.icons.LocalGlasmioIconResolver
import io.github.neoruaa.glasmio.icons.MaterialGlasmioIconResolver
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.menu.GlasmioMenu
import io.github.neoruaa.glasmio.menu.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBarStyle
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioSliderTrackConfiguration
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * iOS 风格的液态玻璃交给 Glasmio 画（折射要安卓 13 的着色器，再低的系统继续用 [glass] 原来的画法）。
 * 其它界面风格和电视不受影响。
 */
internal val LocalGlasmio = staticCompositionLocalOf { false }

/** 每个窗口有自己的实时背景。菜单只能读取它下方的窗口。 */
internal val LocalGlasmioRoot = staticCompositionLocalOf<GlasmioRoot?> { null }

internal class GlasmioRoot(val source: BackdropSource, val view: View, val parent: GlasmioRoot? = null) {
    var readers by androidx.compose.runtime.mutableIntStateOf(0)
    val blurRequests = androidx.compose.runtime.mutableStateMapOf<Any, () -> Float>()
    /** 主界面里所有能弹液态菜单的地方，统一由 [GlasmioMenuStage] 画在最上面 */
    val menuHosts = androidx.compose.runtime.mutableStateListOf<GlassPopupHostState>()
    val menuShown: Boolean get() = menuHosts.any { it.shown != null }
    // 空闲锚点只在主线程交接。预热晚到时留给下次，不替换动画中的锚点。
    var preparedAnchor: GlasmioMenuAnchorState? = null
}

@Composable
internal fun PrepareMenuShaders(root: GlasmioRoot) {
    if (!LocalGlasmioPopups.current || Build.VERSION.SDK_INT < 33) return
    LaunchedEffect(root) {
        if (root.preparedAnchor != null) return@LaunchedEffect
        val managed = liquidMenuNeedsColorManagement(root.view)
        val anchor = withContext(Dispatchers.Default) {
            runCatching { prewarmLiquidMenuMaterialShaders(managed) }
            runCatching {
                GlasmioMenuAnchorState().also { state ->
                    state.prewarmShaders()
                    state.shaderPrograms?.prewarmPlainMenu()
                }
            }.getOrNull()
        }
        if (root.preparedAnchor == null) root.preparedAnchor = anchor
    }
}

/** 页面里的按钮能取样的画面：只有最底下的背景。按钮自己就在页面里，不能取页面本身 */
internal val LocalContentGlass = staticCompositionLocalOf<BackdropSource?> { null }

/** 当前位置的控件能用的背景。已经在玻璃面板上、或没开 Glasmio 时返回 null */
@Composable
internal fun controlGlassSource(): BackdropSource? =
    if (!LocalGlasmio.current || LocalOnGlass.current) null else LocalGlassSource.current ?: LocalContentGlass.current

/** 同一个窗口里直接用；别的窗口里要按屏幕位置换算 */
@Composable
internal fun BackdropSource.inThisWindow(): Backdrop? {
    val root = LocalGlasmioRoot.current
    val away = root != null && root.view.rootView !== LocalView.current.rootView
    val layers = remember(this, under) { generateSequence(this) { it.under }.mapNotNull { it.glasmio }.toList().asReversed() }
    val placed = if (away) layers.map { layer -> key(layer) { rememberCrossWindowBackdrop(layer) } } else layers
    return if (placed.size <= 1) placed.firstOrNull() else rememberCombinedBackdrop(*placed.toTypedArray())
}

/** 面板、弹窗自己窗口里的画面也录下来，从里面再弹菜单、弹窗时能透出它 */
@Composable
internal fun GlasmioWindow(content: @Composable (Modifier) -> Unit) {
    KeepWindowSmooth()
    val parent = LocalGlasmioRoot.current
    if (parent == null || Build.VERSION.SDK_INT < 31) {
        content(Modifier)
        return
    }
    val view = LocalView.current
    val source = rememberBackdropSource()
    val here = remember(source, view, parent) { GlasmioRoot(source, view, parent) }
    CompositionLocalProvider(LocalGlasmioRoot provides here, LocalGlassSource provides null, LocalContentGlass provides null) {
        content(Modifier.popupHostBackdrop(here))
    }
}

/** 把头图、列表单独录一层，浮在它上面的按钮从这里取样。没开 Glasmio 时返回 null */
@Composable
internal fun rememberGlassLayer(): BackdropSource? {
    if (!LocalGlasmio.current) return null
    val below = LocalGlassSource.current ?: LocalContentGlass.current
    return rememberBackdropSource().also { it.under = below }
}

internal fun Modifier.glassLayer(source: BackdropSource?): Modifier = if (source == null) this else backdropSource(source)

/** 里面的按钮、标签从 [source] 取样；[source] 透明的地方接着透出页面背景 */
@Composable
internal fun GlassFrom(source: BackdropSource?, content: @Composable () -> Unit) {
    if (source == null || !LocalGlasmio.current) {
        content()
        return
    }
    source.fallThrough(LocalContentGlass.current)
    CompositionLocalProvider(LocalGlassSource provides source, content = content)
}

internal fun BackdropSource.fallThrough(below: BackdropSource?) {
    if (under == null && below !== this) under = below
}

/** 实色卡片里的按钮：卡片不透明，取页面背景会对不上，改成画出来的玻璃 */
@Composable
internal fun GlassOnCard(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalGlassSource provides null, LocalContentGlass provides null, content = content)

/** 菜单、弹窗能用的背景。从面板或弹窗里再弹时，把底下几层窗口的画面叠起来 */
@Composable
internal fun glasmioPopupBackdrop(): Backdrop? {
    if (!LocalGlasmioPopups.current) return null
    val root = LocalGlasmioRoot.current ?: return null
    if (root.view.rootView !== LocalView.current.rootView) return null
    val layers = remember(root) { generateSequence(root) { it.parent }.mapNotNull { it.source.glasmio }.toList().asReversed() }
    if (layers.size <= 1) return layers.firstOrNull()
    val crossed = layers.map { layer -> key(layer) { rememberCrossWindowBackdrop(layer) } }
    return rememberCombinedBackdrop(*crossed.toTypedArray())
}

/** 菜单和弹窗用不用 Glasmio：关了「玻璃弹窗」或「弹窗背景模糊」就用原来的 */
internal val LocalGlasmioPopups = staticCompositionLocalOf { false }

private val LocalInGlasmioMenu = compositionLocalOf { false }

internal fun glasmioAppearance(tuning: GlassTuning): GlassAppearance =
    // 库里 0.5 是标准，对应「玻璃浓度」的 1
    GlassAppearance(glassDiffusion = (.5f * tuning.opacity).coerceIn(0f, 1f))

/** 库自己会震动，软件的震动只按设置走，这里拦掉 */
internal object SilentHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/** 给 Glasmio 组件配好颜色、图标和背景。[popup] 是独立窗口里的菜单、弹窗要采样的画面 */
@Composable
internal fun GlasmioScope(
    popup: Backdrop? = null,
    icons: GlasmioIconResolver = MaterialGlasmioIconResolver,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < .5f
    val danger = destructiveColor()
    val colors = remember(dark, scheme.primary, danger) {
        defaultGlassColors(dark, accent = scheme.primary).copy(destructive = danger)
    }
    val empty = remember { emptyBackdrop() }
    CompositionLocalProvider(
        LocalGlassColors provides colors,
        LocalGlasmioIconResolver provides icons,
        LocalHapticFeedback provides SilentHaptics,
    ) {
        if (popup != null) GlasmioBackdropProvider(popup, content)
        else CompositionLocalProvider(LocalGlassBackdrop provides empty, LocalBlurBackdrop provides empty, content = content)
    }
}

/** 光线方向（跟陀螺仪）换成库的角度：正上方是 0，顺时针。取整到 6 度，免得手一动就重算 */
@Composable
private fun glassHighlightAngle(): Float {
    val angle by remember {
        derivedStateOf { ((atan2(GlassLight.x, -GlassLight.y) * 180f / PI.toFloat()) / 6f).roundToInt() * 6f }
    }
    return angle
}

/** [glass] 里能交给 Glasmio 的样式：带折射的整块玻璃。渐隐、只画一部分高度的顶栏留给原来的画法 */
internal fun GlassStyle.fitsGlasmio(dynamics: GlassDynamics?, sharp: Boolean): Boolean =
    lens && blur > 0.dp && !sharp && fadeEdge <= 0.dp && progressiveEdge <= 0.dp &&
        dynamics?.visibleHeight == null && dynamics?.materialAlpha == null

@Composable
internal fun glasmioBackdrop(source: BackdropSource?, extras: List<BackdropSource>): Backdrop? {
    val all = remember(source, extras) { (listOfNotNull(source) + extras).mapNotNull { it.glass } }
    return when (all.size) {
        0 -> null
        1 -> all[0]
        else -> rememberCombinedBackdrop(*all.toTypedArray())
    }
}

/** 圆角给到 [CapsuleCorner] 就是胶囊，不用知道控件多高 */
internal val CapsuleCorner = 200.dp

private fun plateShape(corner: Dp): Shape = if (corner >= CapsuleCorner) Capsule() else ContinuousRoundedRectangle(corner)

/** 我们的 [GlassStyle] 换成 Glasmio 的材质。玻璃设置里的模糊、浓度、折射、高光照样有效 */
@Composable
internal fun Modifier.glasmioGlass(backdrop: Backdrop, style: GlassStyle, dynamics: GlassDynamics?): Modifier {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val tuning = LocalGlassTuning.current
    val density = LocalDensity.current
    val inner = rememberNavigationInnerShadows(true)
    val radius = dynamics?.cornerRadius
    val shape: () -> Shape = remember(style.cornerRadius, radius, density) {
        val fixed = plateShape(style.cornerRadius);
        {
            if (radius == null) fixed else ContinuousRoundedRectangle(with(density) { radius().coerceAtLeast(0f).toDp() })
        }
    }
    val materialize = dynamics?.materialize
    val layerBlock: (GraphicsLayerScope.() -> Unit)? = remember(materialize) {
        materialize?.let { read -> { alpha = (read() * 2f).coerceIn(0f, 1f) } }
    }
    val colors = remember(dark) { defaultGlassColors(dark) }
    // 默认强度用库按尺寸算好的折射；调过折射才自己给数值
    var extent by remember { mutableFloatStateOf(0f) }
    val custom = tuning.refraction != 1f
    val measured = if (custom) Modifier.onSizeChanged { extent = minOf(it.width, it.height) / density.density } else Modifier
    val height = if (custom) (minOf(extent * .25f, 20f) * sqrt(tuning.refraction.coerceAtLeast(0f))).dp else Dp.Unspecified
    val amount = if (custom) (minOf(extent * .5f, 60f) * tuning.refraction.coerceAtLeast(0f)).dp else Dp.Unspecified
    // 大面板（播放列表、底部操作条）字多，用更实一点的材质
    val material = when {
        style.blur >= 26.dp -> NavigationGlassMaterial.RegularLarge
        else -> null
    }
    val frost = (material?.frostRadius ?: 5.dp) * tuning.blur
    return this.then(measured).navigationGlassBackground(
        backdrop = backdrop,
        shape = shape,
        containerColor = colors.container,
        navigationMaterial = true,
        innerShadows = inner,
        isDark = dark,
        highlightAngle = if (tuning.gyro) glassHighlightAngle() else 0f,
        layerBlock = layerBlock,
        appearance = LocalGlassAppearance.current,
        blurRadius = if (tuning.blur == 1f) Dp.Unspecified else frost,
        highlightAlphaMultiplier = tuning.highlight.coerceIn(0f, 1f),
        shadowAlpha = if (style.shadow > 0.dp) 1f else 0f,
        refractionHeight = height,
        refractionAmount = amount,
        material = material,
        prominentTint = style.accent?.copy(alpha = 1f),
        glassFractionProvider = materialize,
    ).then(
        if (radius == null) Modifier.clip(remember(style.cornerRadius) { plateShape(style.cornerRadius) })
        else Modifier.graphicsLayer {
            this.shape = ContinuousRoundedRectangle(radius().coerceAtLeast(0f).toDp())
            clip = true
        },
    )
}

/** 按下会鼓起来、手指处发光的圆形或胶囊玻璃按钮 */
@Composable
internal fun GlasmioPressable(
    onClick: () -> Unit,
    modifier: Modifier,
    source: BackdropSource?,
    label: String? = null,
    enabled: Boolean = true,
    accent: Color? = null,
    fill: Color? = null,
    circle: Boolean = false,
    /** 原来就不带按键反馈的按钮 */
    quiet: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val currentClick by rememberUpdatedState(onClick)
    val backdrop = source?.inThisWindow()
    GlasmioScope {
        val base = LocalGlassColors.current
        val colors = if (accent != null) base.copy(prominentContainer = accent) else base
        CompositionLocalProvider(LocalGlassColors provides colors) {
            GlassSurface(
                modifier = modifier.then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
                backdrop = backdrop ?: LocalGlassBackdrop.current,
                shape = if (circle) CircleShape else Capsule(),
                sampleBackdrop = backdrop != null,
                navigationSurfaceColor = if (backdrop == null) fill ?: accent else null,
                navigationSurfaceAlphaMultiplier = if (backdrop == null) 1f else 1.25f,
                emphasis = if (accent != null && backdrop != null) GlassEmphasis.Prominent else GlassEmphasis.Regular,
                enabled = enabled,
                onClick = {
                    if (!quiet) haptics.click(HapticArea.MENUS)
                    currentClick()
                },
                content = content,
            )
        }
    }
}

@Composable
internal fun GlasmioToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    GlasmioScope {
        IosSwitch(
            checked = checked,
            onCheckedChange = { value ->
                if (value != checked) {
                    if (value) haptics.confirm(HapticArea.SWITCHES) else haptics.click(HapticArea.SWITCHES)
                    onCheckedChange(value)
                }
            },
        )
    }
}

@Composable
internal fun GlasmioValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChangeFinished: (() -> Unit)?,
    enabled: Boolean,
) {
    val haptics = rememberHaptics()
    val span = valueRange.endInclusive - valueRange.start
    // 档位不多时画刻度并吸附；很多档时只吸附，不然刻度挤成一条线
    val ticks = remember(steps) { if (steps in 1..20) GlasmioSliderTrackConfiguration(numberOfTicks = steps + 2) else null }
    fun snap(raw: Float): Float {
        if (steps <= 20) return raw
        val stop = span / (steps + 1)
        return valueRange.start + ((raw - valueRange.start) / stop).roundToInt() * stop
    }
    fun bucket(v: Float) = if (steps > 0) ((v - valueRange.start) / (span / (steps + 1))).roundToInt() else ((v - valueRange.start) / span * 10f).toInt()
    val current by rememberUpdatedState(value)
    GlasmioScope {
        GlasmioSlider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { raw ->
                val next = snap(raw)
                if (next != current) {
                    if (bucket(next) != bucket(current)) haptics.tick(HapticArea.SCRUB)
                    onValueChange(next)
                }
            },
            modifier = modifier.excludeFromSheetGestures(),
            valueRange = valueRange,
            enabled = enabled,
            trackConfiguration = ticks,
            minimumTrackTintColor = controlAccent(),
            onValueChangeFinished = onValueChangeFinished,
        )
    }
}

@Composable
internal fun GlasmioSourceSwitch(listening: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier, source: BackdropSource?) {
    val items = remember { listOf(false to "本地", true to "监听") }
    val ink = MaterialTheme.colorScheme.onBackground
    GlasmioScope {
        GlasmioSegmentedControl(
            items = items,
            selected = listening,
            onSelected = { if (it != listening) onChange(it) },
            modifier = modifier.width(150.dp),
            backdrop = source?.glass ?: LocalGlassBackdrop.current,
            height = 38.dp,
            itemContent = { value, selected ->
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                    val color = ink.copy(alpha = if (selected) 1f else .6f)
                    StyledIcon(sourceIcon(value), null, Modifier.size(15.dp), tint = color)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        items.first { it.first == value }.second,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = color,
                    )
                }
            },
        )
    }
}

internal class GlasmioDockItem<T>(val key: T, val label: String, val icon: ImageVector, val shift: Float = 0f)

private val DockSymbols = listOf(SfSymbol.MusicNoteList, SfSymbol.Cloud, SfSymbol.Settings, SfSymbol.House, SfSymbol.Star)

@Composable
internal fun <T> GlasmioDock(
    items: List<GlasmioDockItem<T>>,
    selected: T,
    source: BackdropSource,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    minimize: DockMinimizeState? = null,
) {
    val backdrop = source.glass ?: return
    val haptics = rememberHaptics()
    val vectors = items.mapIndexed { index, item ->
        val vector = styledVector(item.icon)
        DockSymbols[index].systemName to remember(vector, item.shift) { if (item.shift == 0f) vector else vector.shifted(item.shift) }
    }.toMap()
    val icons = remember(vectors) { GlasmioIconResolver { name -> vectors[name] ?: MaterialGlasmioIconResolver.resolve(name) } }
    val tabs = remember(items) { items.mapIndexed { index, item -> GlasmioTabItem(item.key, item.label, DockSymbols[index], badge = null) } }
    val expanded = remember { mutableFloatStateOf(0f) }
    val currentMinimize = rememberUpdatedState(minimize)
    val select: (T) -> Unit = { key ->
        haptics.tab(HapticArea.GESTURES)
        onSelect(key)
    }
    GlasmioScope(icons = icons) {
        GlasmioNavigationBar(
            items = tabs,
            selectedKey = selected,
            onSelected = select,
            onReselect = select,
            onExpand = { currentMinimize.value?.expand() },
            compactProgress = minimize?.progressState ?: expanded,
            compactSize = DockButtonSize,
            modifier = modifier,
            backdrop = backdrop,
            style = GlasmioNavigationBarStyle.Portrait,
        )
    }
}

/** 图形整体右移 [dx]（按图形自己的坐标），给画歪了的图标找回视觉中心 */
private fun ImageVector.shifted(dx: Float): ImageVector {
    val builder = ImageVector.Builder("$name.shifted", defaultWidth, defaultHeight, viewportWidth, viewportHeight, tintColor, tintBlendMode, autoMirror)
    fun add(group: VectorGroup) {
        for (node in group) when (node) {
            is VectorGroup -> {
                builder.addGroup(
                    node.name, node.rotation, node.pivotX, node.pivotY, node.scaleX, node.scaleY,
                    node.translationX, node.translationY, node.clipPathData,
                )
                add(node)
                builder.clearGroup()
            }
            is VectorPath -> builder.addPath(
                node.pathData, node.pathFillType, node.name, node.fill, node.fillAlpha, node.stroke, node.strokeAlpha,
                node.strokeLineWidth, node.strokeLineCap, node.strokeLineJoin, node.strokeLineMiter,
                node.trimPathStart, node.trimPathEnd, node.trimPathOffset,
            )
        }
    }
    builder.addGroup(translationX = dx)
    add(root)
    builder.clearGroup()
    return builder.build()
}

private val MenuInset = 10.dp

/** 从按钮里流出来的液态菜单。内容还是各页面自己写的那些菜单项 */
@Composable
internal fun GlasmioPopup(
    request: GlassPopupRequest,
    open: Boolean,
    host: LayoutCoordinates?,
    backdrop: Backdrop,
    inWindow: Boolean = false,
    interactive: Boolean = true,
    onClosed: () -> Unit,
) = GlasmioScope(popup = backdrop) {
    val density = LocalDensity.current
    var natural by remember { mutableStateOf<IntSize?>(null) }
    val size = natural
    if (size == null) {
        // 菜单要先知道内容多大才能从按钮长出来，所以先量一遍，不画
        LaunchedEffect(open) { if (!open) onClosed() }
        GlasmioMenuContent(
            Modifier.layout { measurable, constraints ->
                val margin = 64.dp.roundToPx()
                val placeable = measurable.measure(Constraints(maxWidth = (constraints.maxWidth - margin).coerceAtLeast(0)))
                natural = IntSize(placeable.width, placeable.height)
                layout(0, 0) {}
            }.width(IntrinsicSize.Max).widthIn(min = 190.dp, max = 300.dp),
            request,
        )
    } else {
        val anchor = remember(request, host) {
            val origin = host?.takeIf { it.isAttached }?.localToWindow(Offset.Zero) ?: Offset.Zero
            request.anchor.translate(origin)
        }
        // 每个菜单独占锚点，嵌套窗口可以借用上层空闲的着色器。未命中直接创建。
        val root = LocalGlasmioRoot.current
        val owner = remember(request, root) {
            generateSequence(root) { it.parent }.firstOrNull { it.preparedAnchor != null } ?: root
        }
        val menuAnchor = remember(request, owner) {
            owner?.preparedAnchor?.also { owner.preparedAnchor = null } ?: GlasmioMenuAnchorState()
        }
        SideEffect { menuAnchor.bind(null, anchor) }
        DisposableEffect(menuAnchor, owner) {
            onDispose {
                if (owner != null && owner.preparedAnchor == null && menuAnchor.shaderPrograms != null) {
                    owner.preparedAnchor = menuAnchor
                }
            }
        }
        // 长按列表的一整行时，按钮就是整行，流体变形会糊成一大片，直接从旁边弹出
        val morph = with(density) { anchor.width.toDp() } <= 140.dp
        // 刚打开就关掉时库不会回调，菜单会一直占着，播放页手势就失灵了
        LaunchedEffect(open) {
            if (!open) {
                delay(1500)
                onClosed()
            }
        }
        val startSide = anchor.center.x < with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() } / 2f
        GlasmioMenu(
            expanded = open,
            onExpandedChange = { if (!it) request.onDismiss() },
            itemCount = 1,
            backdrop = backdrop,
            expandFromAnchor = if (startSide) Alignment.Start else Alignment.End,
            externalAnchorBounds = anchor,
            menuAnchorState = menuAnchor,
            menuWidth = with(density) { size.width.toDp() } + MenuInset * 2,
            exportChildBackdrop = false,
            heightOverride = with(density) { size.height.toDp() } + MenuInset * 2,
            onClosed = onClosed,
            anchor = {},
            morphFromAnchor = morph,
            anchorEnabled = false,
            inWindow = inWindow,
            interactive = interactive,
            previewCornerRadius = with(density) { minOf(anchor.width, anchor.height).toDp() } / 2,
        ) { _, _ ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState(), enabled = interactive)) {
                // 子菜单展开、内容变多时，玻璃跟着长
                GlasmioMenuContent(
                    Modifier.fillMaxWidth().onSizeChanged { now ->
                        if (now.height > 0 && now.height != natural?.height) natural = IntSize(size.width, now.height)
                    },
                    request,
                    ownWindow = !inWindow,
                )
            }
        }
    }
}

/** 把 [state] 里的菜单交给 [GlasmioMenuStage] 画，颜色、字体这些仍按调用处的来 */
@Composable
internal fun StagedMenus(root: GlasmioRoot, state: GlassPopupHostState) {
    val locals = androidx.compose.runtime.currentCompositionLocalContext
    SideEffect { state.locals = locals }
    DisposableEffect(root, state) {
        root.menuHosts += state
        onDispose {
            root.menuHosts -= state
            state.locals = null
            if (state.current == null) state.shown = null
        }
    }
}

/**
 * 主窗口的液态菜单都画在这一层，不再各开一个窗口：另开窗口要等系统建好画布才出第一帧，
 * 之后每一帧还得把两个窗口都画一遍。
 */
@Composable
internal fun GlasmioMenuStage(root: GlasmioRoot) {
    val backdrop = glasmioPopupBackdrop() ?: return
    Box(Modifier.fillMaxSize()) {
        root.menuHosts.forEach { state ->
            val shown = state.shown
            if (shown != null) key(state, shown) { StagedMenu(state, shown, backdrop) }
        }
    }
    // 单独一层，和页面平级，触摸才能照样落到页面上
    MenuRehearsal(root, backdrop)
}

@Composable
private fun StagedMenu(state: GlassPopupHostState, shown: GlassPopupRequest, backdrop: Backdrop) {
    val open = state.current === shown
    val locals = remember { state.locals }
    val menu: @Composable () -> Unit = {
        androidx.activity.compose.BackHandler(enabled = open) { shown.onDismiss() }
        GlasmioPopup(shown, open, state.coordinates, backdrop, inWindow = true) {
            if (state.shown === shown && state.current !== shown) state.shown = null
        }
    }
    MarkFrameScene("菜单")
    if (locals != null) CompositionLocalProvider(locals, menu) else menu()
}

/**
 * 显卡程序要真的画一次才会编译，装完新版头一回打开弹窗时全挤在那一帧，必卡。
 * 趁没人操作，用看不见的浓度（1/255）把菜单、对话框、底部面板的玻璃各画一遍，等真正打开时已经备好。
 */
@Composable
private fun MenuRehearsal(root: GlasmioRoot, backdrop: Backdrop) {
    if (Build.VERSION.SDK_INT < 33) return
    var step by remember(root) { mutableStateOf(0) }
    LaunchedEffect(root) {
        if (!claimRehearsal("glasmio")) return@LaunchedEffect
        awaitQuietScreen { root.menuShown || root.blurRequests.isNotEmpty() }
        step = 1
        delay(600)
        step = 2
        delay(2_000)
        step = 3
    }
    if (step != 1 && step != 2) return
    val view = LocalView.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val radius = with(LocalDensity.current) { 20.dp.toPx() }
    val request = remember {
        val center = Offset(window.width * .5f, window.height * .3f)
        GlassPopupRequest(Any(), androidx.compose.ui.geometry.Rect(center, radius), {}) {
            repeat(3) { GlassMenuItem("·", {}, icon = androidx.compose.material.icons.Icons.Rounded.Check, selected = it == 0) }
        }
    }
    Box(Modifier.fillMaxSize().rehearsal()) {
        GlasmioPopup(request, step == 1, null, backdrop, inWindow = true, interactive = false) { step = 3 }
        if (step == 1) {
            Box(Modifier.align(Alignment.Center).size(260.dp, 180.dp).glasmioPanel(backdrop, view, 34.dp, settled = { true }) {})
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(220.dp).glasmioSheet(backdrop, view, 36.dp) {})
        }
    }
}

@Composable
private fun GlasmioMenuContent(modifier: Modifier, request: GlassPopupRequest, ownWindow: Boolean = false) {
    if (ownWindow) {
        // 菜单在自己的窗口里，库的震动走这个窗口的 View；软件的震动不经过它
        val view = LocalView.current
        SideEffect { view.isHapticFeedbackEnabled = false }
        KeepWindowSmooth()
    }
    CompositionLocalProvider(LocalOnGlass provides true, LocalInGlasmioMenu provides true) {
        Column(modifier) { request.content.invoke(this) }
    }
}

/** 在液态菜单里时画成库的菜单项，返回 false 表示不在里面 */
@Composable
internal fun glasmioMenuItem(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector?,
    selected: Boolean?,
    enabled: Boolean,
    trailing: (@Composable () -> Unit)?,
    destructive: Boolean,
    hovered: Boolean,
    checkAtEnd: Boolean,
): Boolean {
    if (!LocalInGlasmioMenu.current) return false
    val haptics = rememberHaptics()
    val ink = MaterialTheme.colorScheme.onSurface
    val tint = if (destructive) destructiveColor() else ink
    val glyph: (@Composable () -> Unit)? = icon?.let { vector -> { StyledIcon(vector, null, Modifier.size(20.dp), tint = tint) } }
    val tail: (@Composable () -> Unit)? = trailing ?: if (checkAtEnd && selected == true) {
        { StyledIcon(androidx.compose.material.icons.Icons.Rounded.Check, null, Modifier.size(18.dp), tint = ink) }
    } else null
    GlasmioMenuItem(
        title = text,
        onClick = {
            haptics.click(HapticArea.MENUS)
            onClick()
        },
        modifier = if (hovered) Modifier.background(ink.copy(alpha = .08f), CircleShape) else Modifier,
        destructive = destructive,
        enabled = enabled,
        // 选中的在最前面打勾，没选中的留出同样的位置，文字才对得齐
        checked = if (checkAtEnd) null else selected ?: LocalMenuChecks.current.takeIf { it }?.let { false },
        icon = glyph,
        trailing = tail?.let { draw -> { Spacer(Modifier.width(10.dp)); draw() } },
    )
    return true
}

/** 弹窗的整块玻璃。渐显、缩放都交给 [layerBlock]，外面再套图层会把阴影切掉 */
@Composable
internal fun Modifier.glasmioPanel(
    backdrop: Backdrop,
    sourceView: View,
    corner: Dp,
    settled: () -> Boolean,
    layerBlock: GraphicsLayerScope.() -> Unit,
): Modifier {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val colors = remember(dark) { defaultGlassColors(dark) }
    val shape = remember(corner) { ContinuousRoundedRectangle(corner) }
    val material = NavigationGlassMaterial.RegularMedium
    return this.navigationGlassBackground(
        backdrop = rememberSettledBackdrop(backdrop, sourceView, settled),
        shape = { shape },
        containerColor = colors.container,
        navigationMaterial = true,
        innerShadows = rememberNavigationInnerShadows(true),
        isDark = dark,
        layerBlock = layerBlock,
        appearance = LocalGlassAppearance.current,
        blurRadius = material.frostRadius * LocalGlassTuning.current.blur,
        material = material,
    ).clip(shape)
}

/** 底部面板的整块玻璃。面板大、字多，用最实的材质再垫一层底色，底下的歌词不会抢字 */
@Composable
internal fun Modifier.glasmioSheet(backdrop: Backdrop, sourceView: View, corner: Dp, moving: () -> Unit): Modifier {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < .5f
    val colors = remember(dark) { defaultGlassColors(dark) }
    val fixed = remember(corner) { ContinuousRoundedRectangle(corner) }
    // 宿主已共享原尺寸离屏层。直接复用并监听宿主绘制，子层单独播放的封面和歌词也能更新。
    val crossed = rememberSettledBackdrop(backdrop, sourceView) { true }
    val material = NavigationGlassMaterial.RegularLarge
    val current by rememberUpdatedState(moving)
    return this.navigationGlassBackground(
        backdrop = crossed,
        // 读一下面板位置，拖动时玻璃跟着重画
        shape = { current(); fixed },
        containerColor = colors.container,
        navigationMaterial = true,
        innerShadows = rememberNavigationInnerShadows(true),
        isDark = dark,
        appearance = LocalGlassAppearance.current,
        blurRadius = material.frostRadius * (1.6f * LocalGlassTuning.current.blur),
        material = material,
        overlayColor = scheme.surfaceContainerHigh.copy(alpha = (if (dark) .42f else .46f) * LocalGlassTuning.current.opacity.coerceIn(0f, 2f)),
    ).clip(fixed)
}

/** 标签、搜索框、分段条这类小底板的玻璃。[live] 为真时真的折射；一屏一大堆的小标签用画出来的，滚动才不卡 */
@Composable
internal fun Modifier.glassPlate(
    fill: Color,
    shape: Shape = CircleShape,
    corner: Dp = CapsuleCorner,
    accent: Color? = null,
    live: Boolean = true,
): Modifier {
    if (!LocalGlasmio.current) return this.clip(chipShape(shape, corner)).background(fill)
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val backdrop = if (live) controlGlassSource()?.inThisWindow() else null
    if (backdrop != null) {
        val style = remember(corner, accent) {
            GlassStyle(cornerRadius = corner, blur = 6.dp, tint = Color.Transparent, lens = true, accent = accent)
        }
        return this.glasmioGlass(backdrop, style, null)
    }
    return this
        .clip(shape)
        .background(fill)
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .09f else .30f), Color.Transparent)))
        .lightRim(shape, if (dark) .38f else .8f)
}

/** 从面板、弹窗自己的窗口里弹出的液态菜单。主窗口的菜单走 [GlassPopupLayer] */
@Composable
internal fun GlasmioWindowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    backdrop: Backdrop,
    content: @Composable ColumnScope.() -> Unit,
) {
    val anchor = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val dismiss by rememberUpdatedState(onDismissRequest)
    val body by rememberUpdatedState(content)
    var request by remember { mutableStateOf<GlassPopupRequest?>(null) }
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val radius = with(LocalDensity.current) { 20.dp.toPx() }
    if (expanded) MarkFrameScene("弹窗里的菜单")
    Box(Modifier.size(0.dp).onPlaced { anchor[0] = it.parentLayoutCoordinates })
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        val bounds = anchor[0]?.takeIf { it.isAttached }?.boundsInWindow(clipBounds = false)
            ?.takeIf { it.isFinite && !it.isEmpty }
            ?: androidx.compose.ui.geometry.Rect(Offset(window.width * .5f, window.height * .5f), radius)
        request = GlassPopupRequest(Any(), bounds, { dismiss() }) { body(this) }
    }
    val root = LocalGlasmioRoot.current
    if (root != null && root.parent == null) {
        // 就在主窗口里，和别的菜单一样画在最上面那层
        val stage = remember { GlassPopupHostState() }
        StagedMenus(root, stage)
        LaunchedEffect(request, expanded) {
            val current = request ?: return@LaunchedEffect
            if (expanded) stage.open(current) else stage.close(current.key)
        }
        return
    }
    val shown = request
    if (shown != null) key(shown) {
        GlasmioPopup(shown, expanded, null, backdrop) { if (request === shown && !expanded) request = null }
    }
}
