package com.olbyine.music.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.HapticArea
import io.github.neoruaa.glasmio.glass.GlasmioToolbarActionGroup
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.ui.GlasmioActivityIndicator
import io.github.neoruaa.glasmio.ui.GlasmioBadge
import io.github.neoruaa.glasmio.ui.GlasmioBarButtonItemBadge
import io.github.neoruaa.glasmio.ui.GlasmioColorPicker
import io.github.neoruaa.glasmio.ui.GlasmioColorPickerLabels
import io.github.neoruaa.glasmio.ui.GlasmioPageControl
import io.github.neoruaa.glasmio.ui.GlasmioPickerComponent
import io.github.neoruaa.glasmio.ui.GlasmioPickerView
import io.github.neoruaa.glasmio.ui.GlasmioSearchScopeBar
import io.github.neoruaa.glasmio.ui.GlasmioSearchToken
import kotlinx.coroutines.launch

/**
 * 挨在一起的图标按钮。iOS 玻璃下合成一整条玻璃，按下时整条一起动；玻璃只画一次，比一个个画更省。
 * 其他风格照旧按 [gap] 排开。
 */
@Composable
internal fun ButtonGroup(gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (!LocalGlasmio.current || LocalOnGlass.current) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) { content() }
        return
    }
    val backdrop = controlGlassSource()?.inThisWindow()
    val haptics = LocalHapticFeedback.current
    GlasmioScope {
        CompositionLocalProvider(LocalGlassBackdrop provides (backdrop ?: LocalGlassBackdrop.current)) {
            GlasmioToolbarActionGroup(modifier) {
                CompositionLocalProvider(LocalHapticFeedback provides haptics) { content() }
            }
        }
    }
}

/** 往上滚时顶栏里冒出来的小标题：边浮上来边变清楚。[progress] 只在画的时候读，滚动不触发重组 */
internal fun Modifier.barTitle(soft: Boolean, progress: () -> Float): Modifier = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    alpha = p
    if (!soft) return@graphicsLayer
    val rest = 1f - p
    scaleX = 1f - .08f * rest
    scaleY = scaleX
    translationY = 15.dp.toPx() * rest
    val blur = 4.dp.toPx() * rest
    // 完全看不见或已经清楚时不挂模糊
    renderEffect = if (p > 0f && blur >= .5f) BlurEffect(blur, blur, TileMode.Decal) else null
}

/** 列表内边距：键盘弹出时底部自动让到键盘上面，最后几条搜索结果不会被挡住。只在排版时读键盘高度，不触发重组 */
@Composable
internal fun keyboardPadding(start: Dp = 0.dp, end: Dp = 0.dp, top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    return remember(ime, density, start, end, top, bottom) { KeyboardPadding(ime, density, start, end, top, bottom) }
}

@Stable
private class KeyboardPadding(
    private val ime: WindowInsets,
    private val density: Density,
    private val start: Dp,
    private val end: Dp,
    private val top: Dp,
    private val bottom: Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = if (layoutDirection == LayoutDirection.Ltr) start else end
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = if (layoutDirection == LayoutDirection.Ltr) end else start
    override fun calculateTopPadding() = top
    override fun calculateBottomPadding(): Dp {
        val keyboard = ime.getBottom(density)
        return if (keyboard <= 0) bottom else maxOf(bottom, with(density) { keyboard.toDp() } + 12.dp)
    }
}

/** 按钮忙的时候：文字原地淡掉、换成小菊花，按钮大小不变。[description] 是读屏念的状态 */
@Composable
internal fun BusyLabel(busy: Boolean, color: Color, description: String = "请稍候", content: @Composable () -> Unit) {
    val turned = animateFloatAsState(if (busy) 1f else 0f, tween(OlbyineTokens.Motion.quickMs), label = "busy")
    val showing by remember { derivedStateOf { turned.value > 0f } }
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { alpha = 1f - turned.value }) { content() }
        if (busy || showing) GlasmioActivityIndicator(
            Modifier.semantics { contentDescription = description }.graphicsLayer { alpha = turned.value },
            color = color,
            size = 16.dp,
        )
    }
}

/** 搜索分类。iOS 风格是搜索栏下面那种等宽分段，其它风格还是一排标签。两边占的高度一样 */
@Composable
internal fun <T> SearchScopes(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    couiBackdrop: com.itos.coui.backdrop.CouiBackdrop? = null,
) {
    if (!LocalGlasmio.current) {
        PillTabs(items, selected, onSelect, modifier, couiBackdrop = couiBackdrop)
        return
    }
    GlasmioScopeBar(items, selected, onSelect, modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp))
}

@Composable
internal fun <T> GlasmioScopeBar(items: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier) {
    val haptics = rememberHaptics()
    GlasmioScope {
        GlasmioSearchScopeBar(
            items = items,
            selected = selected,
            onSelected = { if (it != selected) { haptics.tick(HapticArea.MENUS); onSelect(it) } },
            modifier = modifier,
        )
    }
}

/** 搜索框里的范围标记，点一下去掉、改成搜全部 */
@Composable
internal fun SearchToken(label: String, onRemove: () -> Unit) {
    GlasmioScope {
        GlasmioSearchToken(label, onRemove, removeLabel = "改为搜索全部歌曲")
    }
}

private const val WHEEL_HOURS = 99

/** 时 / 分 / 秒三个转轮 */
@Composable
internal fun TimerWheels(hours: Int, minutes: Int, seconds: Int, onChange: (Int, Int, Int) -> Unit, modifier: Modifier) {
    val sixty = remember { List(60) { it.toString() } }
    val topHour = maxOf(WHEEL_HOURS, hours)
    val hourLabels = remember(topHour) { List(topHour + 1) { it.toString() } }
    GlasmioScope {
        GlasmioPickerView(
            components = listOf(
                GlasmioPickerComponent(hourLabels, hours, contentDescription = "小时", unitLabel = "小时"),
                GlasmioPickerComponent(sixty, minutes, contentDescription = "分钟", unitLabel = "分"),
                GlasmioPickerComponent(sixty, seconds, contentDescription = "秒", unitLabel = "秒"),
            ),
            onSelectedRowChange = { component, row ->
                when (component) {
                    0 -> onChange(row, minutes, seconds)
                    1 -> onChange(hours, row, seconds)
                    else -> onChange(hours, minutes, row)
                }
            },
            modifier = modifier.fillMaxWidth().height(94.dp).excludeFromSheetGestures(),
            rowHeight = 30.dp,
            visibleRowCount = 3,
        )
    }
}

private val ColorLabels = GlasmioColorPickerLabels(
    grid = "网格",
    spectrum = "光谱",
    sliders = "滑块",
    opacity = "不透明度",
    close = "关闭",
    eyedropper = "吸管",
    saveColor = "保存颜色",
    red = "红",
    green = "绿",
    blue = "蓝",
    hex = "十六进制颜色",
)

/** 取色面板。拖动时会一直报颜色，攒到收起时只交一次，撤销也就只退一步 */
@Composable
internal fun ColorSheet(visible: Boolean, title: String, color: Color, onPick: (Color) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf<Color?>(null) }
    GlasmioScope(popup = glasmioPopupBackdrop()) {
        GlasmioColorPicker(
            visible = visible,
            selectedColor = color,
            onColorSelected = { picked = it },
            onDismiss = {
                picked?.takeIf { it.toArgb() != color.toArgb() }?.let(onPick)
                picked = null
                onDismiss()
            },
            title = title,
            labels = ColorLabels,
        )
    }
}

/** 翻页圆点：点两侧翻一页，按住左右拖能连着翻 */
@Composable
internal fun GlasmioPageDots(pager: PagerState, count: Int, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    GlasmioScope {
        GlasmioPageControl(
            numberOfPages = count,
            currentPage = pager.currentPage,
            onPageChange = { page -> scope.launch { pager.animateScrollToPage(page) } },
            modifier = modifier,
            pageIndicatorTintColor = Color.White.copy(alpha = .4f),
            currentPageIndicatorTintColor = Color.White,
            pageDescription = { page, pages -> "第 $page 张，共 $pages 张" },
            pageOffset = pager.currentPageOffsetFraction,
        )
    }
}

/** 未读数角标 */
@Composable
internal fun UnreadBadge(count: Int, color: Color) {
    val said = "$count 条未读"
    GlasmioScope {
        GlasmioBadge(
            if (count > 99) GlasmioBarButtonItemBadge.badgeWithString("99+", said, color, Color.White)
            else GlasmioBarButtonItemBadge.badgeWithCount(count, said, color, Color.White),
        )
    }
}
