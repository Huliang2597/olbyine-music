package com.olbyine.music.ui

import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.drawWithContent

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.itos.coui.menu.CouiMenuDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Stable
internal class GlassPopupRequest(
    val key: Any,
    val anchor: Rect,
    val onDismiss: () -> Unit,
    val content: @Composable ColumnScope.() -> Unit,
)

@Stable
internal class GlassPopupHostState {
    internal var coordinates: LayoutCoordinates? = null
    /** 菜单要画到别处去时，带上这里的颜色、字体等设置 */
    internal var locals: androidx.compose.runtime.CompositionLocalContext? = null
    internal var view: View? = null
    internal var current by mutableStateOf<GlassPopupRequest?>(null)
    internal var shown by mutableStateOf<GlassPopupRequest?>(null)

    fun open(request: GlassPopupRequest) {
        current = request
        shown = request
    }

    fun close(key: Any) {
        if (current?.key == key) current = null
    }
}

internal val LocalGlassPopupHost = staticCompositionLocalOf<GlassPopupHostState?> { null }

@Composable
internal fun rememberGlassPopupHostState(): GlassPopupHostState = remember { GlassPopupHostState() }

@Composable
internal fun OlbyineDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalGlassPopupHost.current
    val view = LocalView.current
    val haptics = rememberHaptics()
    LaunchedEffect(expanded) { if (expanded) haptics.light(com.olbyine.music.data.HapticArea.MENUS) }
    if (host == null || (host.view != null && host.view?.rootView !== view.rootView)) {
        // 小弹窗的窗口装不下菜单，仍用系统菜单
        val roomy = with(LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() } >= 480.dp
        val glasmio = if (roomy) glasmioPopupBackdrop() else null
        if (glasmio != null) GlasmioWindowMenu(expanded, onDismissRequest, glasmio, content)
        else LegacyDropdownMenu(expanded, onDismissRequest, content)
        return
    }
    val key = remember { Any() }
    val anchor = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val currentContent by rememberUpdatedState(content)
    Box(Modifier.size(0.dp).onPlaced { anchor[0] = it.parentLayoutCoordinates })
    LaunchedEffect(expanded) {
        if (expanded) {
            host.openAt(key, anchor[0], { currentDismiss() }) { currentContent.invoke(this) }
        } else {
            host.close(key)
        }
    }
    DisposableEffect(host, key) { onDispose { host.close(key) } }
}

@Composable
internal fun OlbyineAnchorMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    anchor: androidx.compose.ui.layout.LayoutCoordinates?,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val host = LocalGlassPopupHost.current
    val haptics = rememberHaptics()
    LaunchedEffect(expanded) { if (expanded) haptics.light(com.olbyine.music.data.HapticArea.MENUS) }
    val view = LocalView.current
    if (host == null || (host.view != null && host.view?.rootView !== view.rootView)) {
        LegacyDropdownMenu(expanded, onDismissRequest, content)
        return
    }
    val key = remember { Any() }
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val currentContent by rememberUpdatedState(content)
    LaunchedEffect(expanded, anchor) {
        if (expanded) {
            host.openAt(key, anchor, { currentDismiss() }) { currentContent.invoke(this) }
        } else {
            host.close(key)
        }
    }
    DisposableEffect(host, key) { onDispose { host.close(key) } }
}

@Composable
internal fun OlbyinePopMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (LocalGlasmioPopups.current || miuixStyle() || couiStyle()) {
        OlbyineDropdownMenu(expanded, onDismissRequest, content = content)
        return
    }
    WindowDropdown(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 188.dp, max = 260.dp),
        offset = androidx.compose.ui.unit.DpOffset(0.dp, 4.dp),
        corner = 20.dp,
        shadowElevation = 14.dp,
        content = content,
    )
}

/** 重排或转场中锚点可能还未放置，仍从触点打开，不将缺少坐标当作用户取消。 */
internal fun GlassPopupHostState.openAt(
    key: Any,
    anchor: LayoutCoordinates?,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = coordinates?.takeIf { it.isAttached }
    val measured = if (host != null && anchor?.isAttached == true) {
        runCatching { host.localBoundingBoxOf(anchor, clipBounds = false) }.getOrNull()
    } else null
    val bounds = measured?.takeIf { it.isFinite && !it.isEmpty } ?: run {
        val touch = AppTouchOrigin.last
        val center = if (touch.isSpecified && touch.x.isFinite() && touch.y.isFinite()) touch
            else Offset((host?.size?.width ?: 1) * .5f, (host?.size?.height ?: 1) * .5f)
        val radius = 20f * (view?.resources?.displayMetrics?.density ?: 1f)
        Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius)
    }
    open(GlassPopupRequest(key, bounds, onDismiss, content))
}

@Composable
private fun popupShape(corner: Dp): Shape = if (miuixStyle() || couiStyle()) softCorner(LocalStyleSpec.current.popupCorner) else RoundedCornerShape(corner)

/** 让 Material 自己处理定位、滚动、阴影和弹出动画。修饰符在弹出窗口内解析，覆盖内边距。 */
@Composable
private fun WindowDropdown(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: androidx.compose.ui.unit.DpOffset = androidx.compose.ui.unit.DpOffset.Zero,
    corner: Dp = 18.dp,
    shape: Shape = popupShape(corner),
    surface: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shadowElevation: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (expanded) MarkFrameScene("弹窗里的菜单")
    // 旧版的独立窗口由 Material 自己绘制。同窗的 MorphingPopup 仍采样实时背景。
    val blur = !LocalStyleSpec.current.legacy && popupBlurAvailable() && LocalGlasmioRoot.current != null
    androidx.compose.material3.DropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest, offset = offset,
        modifier = if (blur) modifier.composed { popupWindowGlass(corner, surface, shape) } else modifier,
        shape = shape, containerColor = if (blur) Color.Transparent else surface,
        tonalElevation = 0.dp, shadowElevation = shadowElevation,
        content = { KeepWindowSmooth(); content() },
    )
}

@Composable
private fun LegacyDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (miuixStyle()) {
        MiuixScope {
            val surface = MiuixTheme.colorScheme.surfaceContainer
            MiuixMenuSurface(LocalPopupBlur.current) {
                top.yukonga.miuix.kmp.window.WindowListPopup(
                    show = expanded, onDismissRequest = onDismissRequest, enableWindowDim = false,
                ) {
                    Column(
                        Modifier.widthIn(min = 200.dp, max = 300.dp).width(IntrinsicSize.Max)
                            .heightIn(max = maxPopupHeight())
                            .popupWindowGlass(16.dp, surface, SquircleShape(16.dp))
                            .pageVerticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        content = content,
                    )
                }
            }
        }
        return
    }
    if (couiStyle()) {
        val menu = CouiMenuDefaults.style()
        WindowDropdown(
            expanded = expanded, onDismissRequest = onDismissRequest, shape = menu.shape,
            corner = CouiMenuDefaults.radius, surface = menu.colors.surface,
            modifier = Modifier.widthIn(min = 176.dp, max = 300.dp), content = content,
        )
        return
    }
    WindowDropdown(expanded, onDismissRequest, content = content)
}

@Composable
internal fun popupGlassStyle(liquid: Boolean, blurScale: Float = 1f): GlassStyle {
    val colors = MaterialTheme.colorScheme
    val spec = LocalStyleSpec.current
    val dark = colors.background.luminance() < .5f
    val scale = blurScale.coerceIn(0f, 1f)
    return when {
        liquid && spec.popupLiquid -> GlassStyle(
            cornerRadius = spec.popupCorner,
            blur = 14.dp * scale,
            tint = if (dark) Color.Black.copy(alpha = .30f) else Color.White.copy(alpha = .46f),
            saturation = 1.8f,
            lens = scale > 0f,
            refractionHeight = 16.dp,
            refractionAmount = 22.dp,
            dispersion = true,
            highlight = Color.White.copy(alpha = if (dark) .72f else .9f),
            highlightWidth = 0.8.dp,
            shadow = 18.dp,
            fallback = colors.surfaceContainerHigh,
        )
        spec.style == com.olbyine.music.data.UiStyle.MATERIAL -> GlassStyle(
            cornerRadius = spec.popupCorner,
            blur = if (spec.legacy) 0.dp else 24.dp * scale,
            tint = colors.surfaceContainer.copy(alpha = if (spec.legacy) .98f else if (dark) .78f else .72f),
            saturation = 1f,
            shadow = 8.dp,
            fallback = colors.surfaceContainer,
        )
        else -> GlassStyle(
            cornerRadius = spec.popupCorner,
            blur = 30.dp * scale,
            tint = colors.surfaceContainerHigh.copy(alpha = if (dark) .74f else .70f),
            saturation = 1.7f,
            highlight = Color.White.copy(alpha = if (dark) .14f else .5f),
            shadow = 18.dp,
            fallback = colors.surfaceContainerHigh,
        )
    }
}
internal val PopupCorner = 22.dp

@Composable
internal fun GlassPopupLayer(
    state: GlassPopupHostState,
    source: BackdropSource?,
    style: GlassStyle,
    modifier: Modifier = Modifier,
    extraSources: List<BackdropSource> = emptyList(),
    couiSource: com.itos.coui.backdrop.CouiBackdrop? = null,
    rehearse: Boolean = false,
) {
    val view = LocalView.current
    state.view = view
    val shown = state.shown
    val open = state.current != null && state.current === shown
    val progress = remember { Animatable(0f) }
    val lastKey = remember { arrayOfNulls<Any>(1) }
    val coui = couiStyle()
    val stockMaterial = LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL
    val glasmio = glasmioPopupBackdrop()
    if (glasmio != null) {
        val root = LocalGlasmioRoot.current
        Box(modifier.fillMaxSize().onGloballyPositioned { state.coordinates = it }) {
            if (root != null && root.parent == null) StagedMenus(root, state)
            else if (shown != null) androidx.compose.runtime.key(shown) {
                GlasmioPopup(shown, open, state.coordinates, glasmio) {
                    if (state.shown === shown && state.current !== shown) state.shown = null
                }
            }
        }
        return
    }
    LaunchedEffect(shown, open, coui) {
        if (shown == null || coui) return@LaunchedEffect
        if (open) {
            if (lastKey[0] !== shown.key) progress.snapTo(0f)
            lastKey[0] = shown.key
            progress.animateTo(1f, spring(dampingRatio = if (stockMaterial) 1f else .9f, stiffness = 520f))
        } else {
            progress.animateTo(0f, spring(dampingRatio = 1f, stiffness = 900f))
            if (state.current == null && state.shown === shown) state.shown = null
        }
    }
    // 放在外面，和页面平级，触摸才能照样落到页面上
    if (rehearse) PopupRehearsal(state, source, style, extraSources, couiSource)
    Box(modifier.fillMaxSize().onGloballyPositioned { state.coordinates = it }) { androidx.compose.runtime.CompositionLocalProvider(LocalOnGlass provides true) {
        if (shown != null) {
            MarkFrameScene("菜单")
            BackHandler(enabled = open) { shown.onDismiss() }
            if (open || !coui) Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(shown) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            if (state.current === shown) shown.onDismiss()
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            )
            if (coui) {
                androidx.compose.runtime.key(shown.key) {
                    CouiScope {
                        CouiAnchoredMenu(shown, open, source, extraSources, couiSource, style.blur > 0.dp) {
                            if (state.current == null && state.shown === shown) state.shown = null
                        }
                    }
                }
            } else if (miuixStyle()) {
                androidx.compose.runtime.key(shown.key) { MiuixPopup(shown, progress, source, style, extraSources) }
            } else MorphingPopup(shown, progress, source, style, extraSources)
        }
    } }
}

/** 其它几种风格的菜单也趁空闲先画一遍，道理同 [GlasmioMenuStage] 里的那次 */
@Composable
private fun PopupRehearsal(
    state: GlassPopupHostState,
    source: BackdropSource?,
    style: GlassStyle,
    extraSources: List<BackdropSource>,
    couiSource: com.itos.coui.backdrop.CouiBackdrop?,
) {
    if (android.os.Build.VERSION.SDK_INT < 31) return
    val kind = LocalStyleSpec.current.let { it.style.name + it.renderer.name }
    var running by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(kind) {
        if (!claimRehearsal(kind)) return@LaunchedEffect
        awaitQuietScreen { state.shown != null }
        running = true
        kotlinx.coroutines.delay(600)
        running = false
    }
    if (!running) return
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val blurRadius = with(LocalDensity.current) { (36.dp * LocalGlassTuning.current.blur).toPx() }
    val blurs = popupBlurAvailable() && blurRadius >= 1f
    val request = remember {
        GlassPopupRequest(Any(), Rect(Offset(window.width * .5f, window.height * .3f), 50f), {}) {
            repeat(3) { GlassMenuItem("·", {}, icon = Icons.Rounded.Check, selected = it == 0, enabled = false) }
        }
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = .9f, stiffness = 520f)) }
    androidx.compose.runtime.CompositionLocalProvider(LocalRehearsing provides true, LocalOnGlass provides true) {
        Box(Modifier.fillMaxSize().rehearsal()) {
            when {
                couiStyle() -> CouiScope { CouiAnchoredMenu(request, true, source, extraSources, couiSource, style.blur > 0.dp, onExit = {}) }
                miuixStyle() -> MiuixPopup(request, progress, source, style, extraSources)
                else -> MorphingPopup(request, progress, source, style, extraSources)
            }
            // 对话框、底部面板虚化页面用的那一档模糊
            if (blurs) Box(
                Modifier.size(200.dp).graphicsLayer {
                    renderEffect = androidx.compose.ui.graphics.BlurEffect(blurRadius, blurRadius, androidx.compose.ui.graphics.TileMode.Clamp)
                }.background(Color.White),
            )
        }
    }
}

/** ListPopupContent 和每个 DropdownImpl 都会画 surfaceContainer，统一清掉，保留控件自身的按压反馈。 */
@Composable
private fun MiuixMenuSurface(transparent: Boolean, content: @Composable () -> Unit) {
    if (transparent) {
        MiuixTheme(colors = MiuixTheme.colorScheme.copy(surfaceContainer = Color.Transparent)) {
            // 播放页有自己的色板，避免内层菜单项再次套用不透明的页面主题。
            androidx.compose.runtime.CompositionLocalProvider(LocalMiuixScheme provides MaterialTheme.colorScheme, content = content)
        }
    } else content()
}

/** 保持菜单和长按起点处于同一窗口，手指不松开也能滑动选择。仅在图层阶段读动画进度。 */
@Composable
private fun MiuixPopup(
    request: GlassPopupRequest,
    progress: Animatable<Float, *>,
    source: BackdropSource?,
    style: GlassStyle,
    extraSources: List<BackdropSource>,
) {
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.getTop(density)
    val bottomInset = WindowInsets.navigationBars.getBottom(density)
    val shape = SquircleShape(16.dp)
    val surface = MiuixTheme.colorScheme.surfaceContainer
    // 只采样宿主已录制的页面或播放页，不采样包含菜单自身的根图层。
    val blur = source != null && LocalPopupBlur.current && style.blur > 0.dp && android.os.Build.VERSION.SDK_INT >= 31
    val material = if (blur) {
        // 库已处理外轮廓和展开裁剪，模糊层本身不再裁一遍普通圆角，避免露出白色边缘。
        val rim = style.highlight.copy(alpha = (style.highlight.alpha * LocalGlassTuning.current.highlight).coerceIn(0f, 1f))
        // 外层通过 graphicsLayer 缩放，不会重新布局。让取景位置也跟着同一条动画更新。
        val dynamics = remember(progress) { GlassDynamics(lensProgress = { progress.value }) }
        Modifier.border(style.highlightWidth, rim, shape).glass(source, style.copy(
            cornerRadius = 0.dp, shadow = 0.dp, highlight = Color.Transparent,
            tint = surface.copy(alpha = if (surface.luminance() < .5f) .58f else .52f),
            fallback = surface.copy(alpha = 1f),
        ), extraSources = extraSources, dynamics = dynamics)
    } else Modifier.background(surface)
    val anchor = request.anchor
    val scroll = rememberScrollState()
    val panel: @Composable () -> Unit = {
        Column(
            Modifier.width(IntrinsicSize.Max).widthIn(min = 200.dp, max = 300.dp)
                .pageVerticalScroll(scroll).padding(vertical = 8.dp),
            content = request.content,
        )
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val right = anchor.center.x > constraints.maxWidth / 2f
        val below = anchor.center.y < (constraints.maxHeight + topInset - bottomInset) / 2f
        val pivot = TransformOrigin(if (right) 1f else 0f, if (below) 0f else 1f)
        Layout(content = {
            var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            MiuixMenuSurface(blur) {
                top.yukonga.miuix.kmp.basic.ListPopupContent(
                    popupContentSize = size, onPopupContentSizeChange = { size = it },
                    fractionProgress = { progress.value.coerceIn(0f, 1.05f) },
                    alphaProgress = { (progress.value * 1.6f).coerceIn(0f, 1f) },
                    popupLayoutPosition = top.yukonga.miuix.kmp.basic.PopupLayoutPosition(below, !below, right),
                    localTransformOrigin = pivot,
                    modifier = Modifier.shadow(14.dp, shape, clip = false),
                ) {
                    // 放在库的 reveal 遮罩内部、纵向滚动容器外部，展开时同动，滚动时只移动文字。
                    Box(modifier = material) { panel() }
                }
            }
        }) { children, bounds ->
            val margin = 12.dp.roundToPx()
            val gap = 6.dp.roundToPx()
            val top = topInset + margin
            val bottom = (bounds.maxHeight - bottomInset - margin).coerceAtLeast(top)
            val popup = children.single().measure(Constraints(
                maxWidth = (bounds.maxWidth - 2 * margin).coerceAtLeast(0), maxHeight = bottom - top,
            ))
            val x = (if (right) anchor.right - popup.width else anchor.left).roundToInt()
                .coerceIn(margin, (bounds.maxWidth - margin - popup.width).coerceAtLeast(margin))
            val y = (if (below) anchor.bottom + gap else anchor.top - gap - popup.height).roundToInt()
                .coerceIn(top, bottom - popup.height)
            layout(bounds.maxWidth, bounds.maxHeight) { popup.place(x, y) }
        }
    }
}

private class PopupGeometry {
    var surface = Rect.Zero
    var target = Rect.Zero
    var radius = 0f
}

@Composable
private fun MorphingPopup(
    request: GlassPopupRequest,
    progress: Animatable<Float, *>,
    source: BackdropSource?,
    style: GlassStyle,
    extraSources: List<BackdropSource>,
) {
    val density = LocalDensity.current
    val geometry = remember(request) { PopupGeometry() }
    val finalRadius = with(density) { style.cornerRadius.toPx() }
    val anchorRadius = request.anchor.minDimension / 2f
    val statusBar = WindowInsets.statusBars.getTop(density)
    val navBar = WindowInsets.navigationBars.getBottom(density)
    val dynamics = remember(request) {
        GlassDynamics(
            cornerRadius = { geometry.radius },
            materialize = { (progress.value * 1.6f).coerceIn(0f, 1f) },
            lensProgress = { progress.value.coerceIn(0f, 1.2f) },
        )
    }
    val scroll = rememberScrollState()
    val scrollBarColor = MaterialTheme.colorScheme.onSurface
    Layout(
        content = {
            Box(
                Modifier
                    .layoutId("surface")
                    .glass(source, style, extraSources = extraSources, dynamics = dynamics),
            )
            Column(
                Modifier
                    .layoutId("items")
                    .graphicsLayer {
                        val t = geometry.target
                        val s = geometry.surface
                        val local = Rect(s.left - t.left, s.top - t.top, s.right - t.left, s.bottom - t.top)
                        val valid = local.width > 1f && local.height > 1f && geometry.radius.isFinite()
                        if (valid) {
                            shape = OffsetRoundRect(local, geometry.radius)
                            clip = true
                        } else {
                            clip = false
                        }
                        val p = progress.value
                        alpha = if (p.isFinite()) ((p - .15f) / .25f).coerceIn(0f, 1f) else 1f
                    }
                    .width(IntrinsicSize.Max)
                    .widthIn(min = 176.dp, max = 300.dp)
                    .heightIn(max = maxPopupHeight())
                    .verticalScroll(scroll)
                    .drawWithContent {
                        drawContent()
                        val max = scroll.maxValue
                        if (max > 0 && max != Int.MAX_VALUE) {
                            val pad = 8.dp.toPx()
                            val track = (size.height - pad * 2f).coerceAtLeast(1f)
                            val thumb = (track * track / (track + max)).coerceIn(28.dp.toPx(), track)
                            val top = pad + (track - thumb) * (scroll.value.toFloat() / max).coerceIn(0f, 1f)
                            drawRoundRect(
                                color = scrollBarColor.copy(alpha = .30f),
                                topLeft = androidx.compose.ui.geometry.Offset(size.width - 9.dp.toPx(), top),
                                size = androidx.compose.ui.geometry.Size(3.dp.toPx(), thumb),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()),
                            )
                        }
                    }
                    .padding(top = 6.dp, bottom = 12.dp),
                content = {
                    val hostColumn = this
                    androidx.compose.runtime.CompositionLocalProvider(LocalOnGlass provides true) {
                        request.content.invoke(hostColumn)
                    }
                },
            )
        },
    ) { measurables, constraints ->
        val margin = 12.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        val hostWidth = constraints.maxWidth
        val hostHeight = constraints.maxHeight
        val top = statusBar + margin
        val bottom = (hostHeight - navBar - margin).coerceAtLeast(top + 1)
        val itemsMeasurable = measurables.first { it.layoutId == "items" }
        val maxH = (bottom - top).coerceAtLeast(0)
        val items = itemsMeasurable.measure(
            Constraints(minWidth = 0, maxWidth = (hostWidth - margin * 2).coerceAtLeast(0), minHeight = 0, maxHeight = maxH),
        )
        val anchor = request.anchor
        val width = items.width.coerceIn(0, (hostWidth - margin * 2).coerceAtLeast(0))
        val height = minOf(items.height, maxH)
        val x = (if (anchor.center.x > hostWidth / 2f) anchor.right - width else anchor.left)
            .roundToInt().coerceIn(margin, (hostWidth - margin - width).coerceAtLeast(margin))
        val below = bottom - (anchor.bottom + gap)
        val above = (anchor.top - gap) - top
        val y = if (height <= below || below >= above) {
            (anchor.bottom + gap).roundToInt()
        } else {
            (anchor.top - gap - height).roundToInt()
        }.coerceIn(top, (bottom - height).coerceAtLeast(top))
        val target = Rect(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
        val p = progress.value
        val surface = Rect(
            lerp(anchor.left, target.left, p),
            lerp(anchor.top, target.top, p),
            lerp(anchor.right, target.right, p),
            lerp(anchor.bottom, target.bottom, p),
        )
        geometry.target = target
        geometry.surface = surface
        val safeRadius = lerp(anchorRadius, finalRadius, p.coerceIn(0f, 1f))
            .coerceAtMost(minOf(surface.width, surface.height) / 2f).coerceAtLeast(0f)
        geometry.radius = if (safeRadius.isFinite()) safeRadius else 0f
        val surfacePlaceable = measurables.first { it.layoutId == "surface" }.measure(
            Constraints.fixed(surface.width.roundToInt().coerceAtLeast(1), surface.height.roundToInt().coerceAtLeast(1)),
        )
        layout(hostWidth, hostHeight) {
            surfacePlaceable.place(surface.left.roundToInt(), surface.top.roundToInt())
            items.place(x, y)
        }
    }
}

private fun lerp(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction

@Composable
private fun maxPopupHeight(): Dp {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val insets = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(
        androidx.compose.ui.platform.LocalDensity.current,
    )
    val nav = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(
        androidx.compose.ui.platform.LocalDensity.current,
    )
    val density = androidx.compose.ui.platform.LocalDensity.current
    val usable = with(density) { configuration.screenHeightDp.dp - insets.toDp() - nav.toDp() - 24.dp }
    return usable.coerceAtLeast(160.dp)
}

private class OffsetRoundRect(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = radius.coerceAtMost(minOf(rect.width, rect.height) / 2f).coerceAtLeast(0f)
        return Outline.Rounded(
            androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius(r)),
        )
    }
}

internal val LocalMenuDense = androidx.compose.runtime.compositionLocalOf { false }

/** 菜单里既有单选项又有普通操作时打开，普通操作前面也空出对勾的位置 */
internal val LocalMenuChecks = androidx.compose.runtime.compositionLocalOf { false }

/** [selected] 为空表示这一项只是操作，没有选中不选中；[checkAtEnd] 把对勾放到最后面 */

@Composable
internal fun GlassMenuItem(
    text: String,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    destructive: Boolean = false,
    hovered: Boolean = false,
    checkAtEnd: Boolean = false,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    if (glasmioMenuItem(text, onClick, icon, selected, enabled, trailing, destructive, hovered, checkAtEnd)) return
    val option = selected
    @Suppress("NAME_SHADOWING")
    val selected = option == true
    if (miuixStyle()) {
        MiuixMenuRow(text, onClick, icon, selected, enabled, trailing, destructive, hovered, LocalMenuDense.current)
        return
    }
    if (couiStyle()) {
        CouiMenuRow(text, onClick, icon, selected, enabled, trailing, destructive, hovered, LocalMenuDense.current)
        return
    }
    val haptics = rememberHaptics()
    val accent = MaterialTheme.colorScheme.primary
    val dense = LocalMenuDense.current
    val ios = iosLook()
    val leadingCheck = ios && !checkAtEnd && (option != null || LocalMenuChecks.current)
    val color = when {
        !enabled -> ink.copy(alpha = .38f)
        destructive -> destructiveColor()
        selected -> accent
        else -> ink
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(if (dense) 12.dp else 14.dp))
            .background(
                when {
                    selected && !ios -> accent.copy(alpha = .12f)
                    hovered -> accent.copy(alpha = .07f)
                    else -> Color.Transparent
                },
            )
            .clickable(enabled = enabled) { haptics.click(com.olbyine.music.data.HapticArea.MENUS); onClick() }
            .padding(horizontal = 12.dp, vertical = if (dense) 9.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingCheck) {
            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                if (selected) StyledIcon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = ink)
            }
            Spacer(Modifier.width(8.dp))
        }
        if (icon != null) {
            StyledIcon(icon, null, Modifier.size(if (dense) 18.dp else 20.dp), tint = color)
            Spacer(Modifier.width(if (dense) 10.dp else 12.dp))
        }
        Text(
            text,
            Modifier.weight(1f),
            style = if (dense) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            color = color,
            maxLines = 1,
        )
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        } else if (selected && !leadingCheck) {
            Spacer(Modifier.width(10.dp))
            StyledIcon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = accent)
        }
    }
}

@Composable
internal fun MenuQuickRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (miuixStyle() || couiStyle()) 14.dp else 8.dp, vertical = 4.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
internal fun androidx.compose.foundation.layout.RowScope.MenuQuickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val haptics = rememberHaptics()
    val ink = MaterialTheme.colorScheme.onSurface
    val color = if (enabled) ink else ink.copy(alpha = .35f)
    androidx.compose.foundation.layout.Column(
        Modifier
            .weight(1f)
            .clip(if (miuixStyle()) SquircleShape(12.dp) else if (couiStyle()) softCorner(16.dp) else RoundedCornerShape(14.dp))
            .background(ink.copy(alpha = .06f))
            .clickable(enabled = enabled) { haptics.click(com.olbyine.music.data.HapticArea.MENUS); onClick() }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StyledIcon(icon, null, Modifier.size(20.dp), tint = color)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

@Composable
internal fun MenuSubmenu(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, androidx.compose.animation.core.spring(dampingRatio = .8f, stiffness = 600f), label = "submenu-chevron")
    GlassMenuItem(text, { open = !open }, icon = icon, trailing = {
        StyledIcon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            Modifier.size(18.dp).graphicsLayer { rotationZ = turn },
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    })
    val reveal = androidx.compose.animation.core.animateFloatAsState(
        if (open) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = if (open) 600f else 800f),
        label = "submenu-reveal",
    )
    Layout(
        modifier = Modifier.clip(androidx.compose.ui.graphics.RectangleShape).graphicsLayer { alpha = reveal.value.coerceIn(0f, 1f) },
        content = { Column(Modifier.padding(start = 14.dp)) { content() } },
    ) { measurables, constraints ->
        val items = measurables.single().measure(constraints.copy(minHeight = 0))
        val height = (items.height * reveal.value.coerceIn(0f, 1f)).roundToInt()
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(items.width, height) {
            if (height > 0) items.placeRelative(0, 0)
        }
    }
}
