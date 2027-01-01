package com.olbyine.music.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.HapticArea
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Check
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.theme.lightColorScheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlin.math.roundToInt

/** 澎湃 OS 风格的控件交给 miuix 画。电视上焦点逻辑是自己写的，继续用原来的画法 */
@Composable
internal fun miuixStyle(): Boolean = LocalStyleSpec.current.renderer == StyleRenderer.MIUIX

/** miuix 的平滑圆角，给卡片、菜单这些自己画的面用 */
internal class SquircleShape(private val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.minDimension <= 0f) return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        val radius = cornerPx(size, density)
        return Outline.Generic(Path().apply {
            addSquircleRect(width = size.width, height = size.height, cornerRadius = radius, squircleEnabled = true)
        })
    }

    fun cornerPx(size: Size, density: Density): Float =
        with(density) { corner.toPx() }.coerceIn(0f, size.minDimension / 2f)

    override fun equals(other: Any?) = other is SquircleShape && other.corner == corner
    override fun hashCode() = corner.hashCode()
}

/** 软件自己的主题色（含莫奈取色）换成 miuix 的色板 */
private fun miuixColors(scheme: ColorScheme, dark: Boolean, dim: Float): Colors {
    val ink = scheme.onSurface
    val off = ink.copy(alpha = if (dark) .20f else .13f)
    val plate = ink.copy(alpha = if (dark) .12f else .07f)
    val faint = ink.copy(alpha = .38f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        primaryVariant = scheme.primary,
        error = scheme.error,
        onError = scheme.onError,
        disabledPrimary = scheme.primary.copy(alpha = .4f),
        disabledOnPrimary = scheme.onPrimary.copy(alpha = .7f),
        disabledPrimaryButton = scheme.primary.copy(alpha = .4f),
        disabledOnPrimaryButton = scheme.onPrimary.copy(alpha = .7f),
        disabledPrimarySlider = scheme.primary.copy(alpha = .4f),
        secondary = off,
        onSecondary = Color.White,
        secondaryVariant = plate,
        onSecondaryVariant = ink,
        disabledSecondary = ink.copy(alpha = .07f),
        disabledOnSecondary = Color.White.copy(alpha = .7f),
        disabledSecondaryVariant = plate,
        disabledOnSecondaryVariant = faint,
        secondaryContainer = plate,
        onSecondaryContainer = scheme.onSurfaceVariant,
        tertiaryContainer = scheme.primary.copy(alpha = .12f),
        onTertiaryContainer = scheme.primary,
        background = scheme.surfaceContainer,
        onBackground = ink,
        surface = scheme.surface,
        onSurface = ink,
        surfaceVariant = scheme.surfaceContainer,
        onSurfaceSecondary = scheme.onSurfaceVariant,
        onSurfaceVariantSummary = scheme.onSurfaceVariant,
        onSurfaceVariantActions = scheme.onSurfaceVariant.copy(alpha = .7f),
        disabledOnSurface = faint,
        surfaceContainer = scheme.surfaceContainer,
        onSurfaceContainer = ink,
        onSurfaceContainerVariant = scheme.onSurfaceVariant,
        surfaceContainerHigh = scheme.surfaceContainerHigh,
        onSurfaceContainerHigh = scheme.onSurfaceVariant,
        surfaceContainerHighest = scheme.surfaceContainerHighest,
        onSurfaceContainerHighest = ink,
        outline = scheme.outline,
        dividerLine = scheme.outlineVariant,
        windowDimming = Color.Black.copy(alpha = dim),
        sliderKeyPoint = ink.copy(alpha = .22f),
        sliderKeyPointForeground = scheme.onPrimary.copy(alpha = .55f),
        sliderBackground = ink.copy(alpha = if (dark) .16f else .10f),
    )
}

private fun TextStyles.with(family: FontFamily?): TextStyles = if (family == null) this else copy(
    main = main.copy(fontFamily = family),
    paragraph = paragraph.copy(fontFamily = family),
    body1 = body1.copy(fontFamily = family),
    body2 = body2.copy(fontFamily = family),
    button = button.copy(fontFamily = family),
    footnote1 = footnote1.copy(fontFamily = family),
    footnote2 = footnote2.copy(fontFamily = family),
    headline1 = headline1.copy(fontFamily = family),
    headline2 = headline2.copy(fontFamily = family),
    subtitle = subtitle.copy(fontFamily = family),
    title1 = title1.copy(fontFamily = family),
    title2 = title2.copy(fontFamily = family),
    title3 = title3.copy(fontFamily = family),
    title4 = title4.copy(fontFamily = family),
)

/** 给 miuix 控件配好颜色和字体。库自己会震动，这里拦掉，软件的震动只按设置走 */
@Composable
internal fun MiuixScope(dim: Float = .3f, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (dim == .3f && LocalMiuixScheme.current === scheme) {
        // 组件显式派发已有的触感，勿再叠加页面的点击反馈。
        val indication = remember(scheme.onSurface) { top.yukonga.miuix.kmp.utils.MiuixIndication(scheme.onSurface) }
        CompositionLocalProvider(LocalIndication provides indication, content = content)
        return
    }
    val dark = scheme.background.luminance() < .5f
    val colors = remember(scheme, dark, dim) { miuixColors(scheme, dark, dim) }
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    val styles = remember(family) { defaultTextStyles().with(family) }
    MiuixTheme(colors = colors, textStyles = styles) {
        CompositionLocalProvider(LocalMiuixScheme provides scheme, LocalHapticFeedback provides SilentHaptics, content = content)
    }
}

/** 库的主题会顺手换掉点按水波、列表回弹和震动，弹窗里放我们自己的内容时要换回来 */
internal class HostLocals(
    private val indication: Indication,
    private val overscroll: OverscrollFactory?,
    private val haptics: HapticFeedback,
) {
    @Composable
    fun Restore(content: @Composable () -> Unit) = CompositionLocalProvider(
        LocalIndication provides indication,
        LocalOverscrollFactory provides overscroll,
        LocalHapticFeedback provides haptics,
        content = content,
    )
}

@Composable
internal fun rememberHostLocals(): HostLocals {
    val indication = LocalIndication.current
    val overscroll = LocalOverscrollFactory.current
    val haptics = LocalHapticFeedback.current
    return remember(indication, overscroll, haptics) { HostLocals(indication, overscroll, haptics) }
}

@Composable
internal fun MiuixToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    MiuixScope {
        Switch(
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
internal fun MiuixValueSlider(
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
    fun bucket(v: Float) = if (steps > 0) ((v - valueRange.start) / (span / (steps + 1))).roundToInt() else ((v - valueRange.start) / span * 10f).toInt()
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    val emit: (Float) -> Unit = { next ->
        if (next != current) {
            if (bucket(next) != bucket(current)) haptics.tick(HapticArea.SCRUB)
            change(next)
        }
    }
    MiuixScope {
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = emit,
            // 库的滑杆只能拖，点一下跳过去是我们原来就有的
            modifier = modifier.excludeFromSheetGestures().pointerInput(enabled, valueRange, steps) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val knob = size.height.toFloat()
                    val fraction = ((offset.x - knob / 2f) / (size.width - knob).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val raw = valueRange.start + fraction * span
                    val stop = span / (steps + 1)
                    emit(if (steps > 0) valueRange.start + ((raw - valueRange.start) / stop).roundToInt() * stop else raw)
                    finished?.invoke()
                }
            },
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = { finished?.invoke() },
            hapticEffect = SliderDefaults.SliderHapticEffect.None,
            showKeyPoints = steps in 1..20,
        )
    }
}

/** 主按钮、浅色按钮、弹窗按钮共用。按下除了库的压暗，还保留原来的轻微缩小 */
@Composable
internal fun MiuixPressable(
    onClick: () -> Unit,
    modifier: Modifier,
    height: Dp,
    fill: Color,
    enabled: Boolean,
    padding: Dp,
    border: Color = Color.Transparent,
    haptic: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val corner = minOf(ButtonDefaults.CornerRadius, height * .4f)
    MiuixScope {
        Button(
            onClick = {
                if (haptic) haptics.click(HapticArea.MENUS)
                onClick()
            },
            modifier = modifier
                .height(height)
                .graphicsLayer {
                    val s = 1f - .03f * press.value
                    scaleX = s
                    scaleY = s
                }
                .then(if (border.alpha > 0f) Modifier.border(1.dp, border, SquircleShape(corner)) else Modifier),
            enabled = enabled,
            cornerRadius = corner,
            minWidth = 0.dp,
            minHeight = height,
            colors = ButtonDefaults.buttonColors(color = fill, disabledColor = fill),
            insideMargin = PaddingValues(horizontal = padding),
            interactionSource = interaction,
            content = content,
        )
    }
}

@Composable
internal fun MiuixIcon(
    onClick: () -> Unit,
    modifier: Modifier,
    size: Dp,
    enabled: Boolean,
    fill: Color = Color.Transparent,
    content: @Composable () -> Unit,
) {
    val haptics = rememberHaptics()
    MiuixScope {
        IconButton(
            onClick = {
                haptics.click(HapticArea.MENUS)
                onClick()
            },
            modifier = modifier.size(size),
            enabled = enabled,
            backgroundColor = fill,
            cornerRadius = size / 2,
            minHeight = size,
            minWidth = size,
            content = content,
        )
    }
}

private val MiuixTabWidth = 560.dp

@Composable
internal fun <T> MiuixTabs(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    if (items.isEmpty()) return
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val labels = remember(items) { items.map { it.second } }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    MiuixScope {
        // 库把每格做成一样宽，放不下就省略；按最长的那个标签留宽度，字不会被截
        val style = MiuixTheme.textStyles.main.copy(fontSize = MiuixTheme.textStyles.body2.fontSize, fontWeight = FontWeight.Bold)
        val cell = remember(labels, style, density) {
            with(density) { labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() } + 22.dp
        }.coerceAtLeast(TabRowDefaults.TabRowWithContourMinWidth)
        val whole = cell * labels.size + 5.dp * (labels.size + 1)
        Box(modifier.padding(contentPadding)) {
            Box(Modifier.widthIn(max = maxOf(MiuixTabWidth, whole))) {
                TabRowWithContour(
                    tabs = labels,
                    selectedTabIndex = items.indexOfFirst { it.first == selected }.coerceAtLeast(0),
                    onTabSelected = { index ->
                        items.getOrNull(index)?.let {
                            haptics.tick(HapticArea.MENUS)
                            onSelect(it.first)
                        }
                    },
                    colors = TabRowDefaults.tabRowColors(
                        backgroundColor = if (LocalOnGlass.current) colors.onSurface.copy(alpha = if (dark) .10f else .06f) else colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant,
                        selectedBackgroundColor = if (dark) Color.White.copy(alpha = .17f) else colors.surfaceContainerLowest,
                        selectedContentColor = colors.onSurface,
                    ),
                    minWidth = cell,
                    maxWidth = maxOf(cell, TabRowDefaults.TabRowWithContourMaxWidth),
                    height = 42.dp,
                )
            }
        }
    }
}

@Composable
internal fun MiuixSearch(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier,
    onSubmit: (() -> Unit)?,
) {
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // 外面的值可能慢半拍才回来，输入框自己留一份，不然打字快了会吞字
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value, focused) {
        val laggingEcho = value.isNotEmpty() && value.length < text.length && text.startsWith(value)
        if (!focused && !laggingEcho && value != text) text = value
    }
    val change: (String) -> Unit = { next ->
        text = next
        if (next != value) onValueChange(next)
    }
    val host = rememberHostLocals()
    MiuixScope {
        InputField(
            query = text,
            onQueryChange = change,
            onSearch = {
                onSubmit?.invoke()
                focusManager.clearFocus()
            },
            // 只当普通搜索框用；库的展开状态一变回收起就会把字清掉
            expanded = false,
            onExpandedChange = {},
            modifier = modifier,
            label = placeholder,
            color = if (LocalOnGlass.current) colors.onSurface.copy(alpha = .07f) else colors.surfaceContainerHigh,
            leadingIcon = {
                StyledIcon(Icons.Rounded.Search, null, Modifier.padding(start = 16.dp, end = 10.dp).size(20.dp), tint = if (focused) colors.primary else colors.onSurfaceVariant)
            },
            trailingIcon = {
                host.Restore {
                    AnimatedVisibility(text.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = .7f), exit = fadeOut() + scaleOut(targetScale = .7f)) {
                        Box(
                            Modifier.padding(end = 6.dp).size(34.dp).clip(CircleShape).clickable(onClickLabel = "清除搜索") { change("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(20.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = .3f)), contentAlignment = Alignment.Center) {
                                StyledIcon(Icons.Rounded.Close, "清除", Modifier.size(14.dp), tint = colors.onSurface)
                            }
                        }
                    }
                }
            },
            interactionSource = interaction,
        )
    }
}

@Composable
internal fun MiuixInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier,
    password: Boolean,
    minLines: Int,
    maxLines: Int,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    placeholder: String?,
    icon: ImageVector?,
) {
    val colors = MaterialTheme.colorScheme
    var reveal by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    MiuixScope {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            colors = TextFieldDefaults.textFieldColors(
                backgroundColor = colors.onSurface.copy(alpha = .07f),
                labelColor = if (focused) colors.primary else colors.onSurfaceVariant,
                borderColor = colors.primary,
            ),
            // 库没有单独的示例文字，点进来还没输入时把标签换成示例
            label = if (focused && value.isEmpty() && placeholder != null) placeholder else label,
            textStyle = MiuixTheme.textStyles.main.copy(color = colors.onSurface),
            keyboardOptions = if (password) keyboardOptions.copy(keyboardType = KeyboardType.Password) else keyboardOptions,
            keyboardActions = keyboardActions,
            leadingIcon = icon?.let { { StyledIcon(it, null, Modifier.padding(start = 16.dp, end = 12.dp).size(22.dp), tint = colors.onSurfaceVariant) } },
            trailingIcon = if (password) {
                {
                    GhostIconButton(
                        if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (reveal) "隐藏密码" else "显示密码",
                        { reveal = !reveal },
                        Modifier.padding(horizontal = 4.dp),
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = colors.onSurfaceVariant,
                    )
                }
            } else null,
            singleLine = maxLines == 1,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = if (password && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            interactionSource = interaction,
        )
    }
}

@Composable
internal fun MiuixCheck(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier) = MiuixScope {
    Box(modifier.size(42.dp), contentAlignment = Alignment.Center) {
        Checkbox(state = ToggleableState(checked), onClick = { onCheckedChange(!checked) })
    }
}

/** 只画状态，点击由整行负责 */
@Composable
internal fun MiuixCheckMark(checked: Boolean, modifier: Modifier) = MiuixScope {
    Checkbox(state = ToggleableState(checked), onClick = null, modifier = modifier)
}

@Composable
internal fun MiuixRadioMark(selected: Boolean) = MiuixScope { RadioButton(selected = selected, onClick = null) }

@Composable
internal fun MiuixProgress(progress: (() -> Float)?, modifier: Modifier, color: Color, trackColor: Color) = MiuixScope {
    LinearProgressIndicator(
        modifier = modifier,
        progress = progress?.invoke()?.takeIf { it.isFinite() } ?: if (progress != null) 0f else null,
        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = color, backgroundColor = trackColor),
    )
}

@Composable
internal fun MiuixRing(progress: () -> Float, modifier: Modifier, strokeWidth: Dp) = MiuixScope {
    CircularProgressIndicator(modifier = modifier, progress = progress().takeIf { it.isFinite() } ?: 0f, strokeWidth = strokeWidth, size = 24.dp)
}

/** 关掉后页面还留着弹窗（比如正在保存、不让关）时，把它重新显示出来，不然会剩一层看不见的窗口挡着 */
@Composable
internal fun rememberDismissGuard(onDismissRequest: () -> Unit, reopen: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    val again by rememberUpdatedState(reopen)
    return remember(scope) {
        {
            dismiss()
            scope.launch {
                repeat(20) { withFrameNanos { } }
                again()
            }
        }
    }
}

@Composable
internal fun MiuixDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)?,
    text: @Composable () -> Unit,
) {
    val blur = popupBlurAvailable()
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    var show by remember { mutableStateOf(true) }
    val dismiss: () -> Unit = remember { { show = false } }
    val finished = rememberDismissGuard(onDismissRequest) { show = true }
    val look = androidx.compose.animation.core.animateFloatAsState(
        if (show) 1f else 0f,
        androidx.compose.animation.core.tween(if (show) 300 else 240, easing = OlbyineTokens.Motion.easeOut),
        label = "miuix-dialog-blur",
    )
    val host = rememberHostLocals()
    MiuixScope(dim = if (blur) .24f else if (dark) .6f else .36f) {
        WindowDialog(
            show = show,
            title = title,
            titleColor = colors.onSurface,
            backgroundColor = colors.surfaceContainer.copy(alpha = if (!blur) .98f else if (dark) .63f else .68f),
            onDismissRequest = dismiss,
            onDismissFinished = finished,
        ) {
            host.Restore {
                if (blur) WindowBlurBehind(radius = 36.dp) { look.value }
                GlasmioWindow { capture ->
                CompositionLocalProvider(LocalGlassDialogDismiss provides dismiss, LocalOnGlass provides true) {
                    Column(capture.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .74f).dp)) {
                        CompositionLocalProvider(
                            LocalContentColor provides colors.onSurfaceVariant,
                            LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
                        ) {
                            Box(
                                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                                contentAlignment = Alignment.TopCenter,
                            ) { text() }
                        }
                        Spacer(Modifier.height(20.dp))
                        CompositionLocalProvider(LocalDialogAction provides true) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (dismissButton != null) Box(Modifier.weight(1f)) { dismissButton() }
                                Box(Modifier.weight(1f)) {
                                    CompositionLocalProvider(LocalButtonEmphasis provides true) { confirmButton() }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

/** 库在拖动条下面留了一行标题的位置，我们的面板标题都写在内容里，把内容往上提 */
private fun Modifier.pullUp(by: Dp): Modifier = layout { measurable, constraints ->
    val lift = by.roundToPx()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - lift).coerceAtLeast(0)) { placeable.place(0, -lift) }
}

@Composable
internal fun MiuixSheet(
    onDismissRequest: () -> Unit,
    allowDismiss: Boolean,
    contentModifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val blur = popupBlurAvailable()
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    var show by remember { mutableStateOf(true) }
    val finished = rememberDismissGuard(onDismissRequest) { show = true }
    val shown = remember { mutableFloatStateOf(0f) }
    val host = rememberHostLocals()
    MiuixScope(dim = if (blur) .24f else if (dark) .5f else .32f) {
        WindowBottomSheet(
            show = show,
            backgroundColor = colors.surfaceContainerHigh.copy(alpha = if (!blur) .98f else if (dark) .68f else .74f),
            insideMargin = DpSize(0.dp, 0.dp),
            dragHandleColor = colors.onSurface,
            onDismissRequest = { show = false },
            onDismissFinished = finished,
            allowDismiss = allowDismiss,
        ) {
            host.Restore {
                if (blur) WindowBlurBehind(radius = 36.dp) { shown.floatValue }
                GlasmioWindow { capture ->
                Column(
                    capture
                        .pullUp(14.dp)
                        .fillMaxWidth()
                        .onGloballyPositioned { coordinates ->
                            val window = coordinates.findRootCoordinates().size.height.toFloat()
                            val height = coordinates.size.height.toFloat().coerceAtLeast(1f)
                            shown.floatValue = ((window - coordinates.positionInRoot().y) / height).coerceIn(0f, 1f)
                        }
                        .navigationBarsPadding()
                        .heightIn(max = sheetMaxHeight())
                        .then(contentModifier),
                ) {
                    CompositionLocalProvider(LocalOnGlass provides true, LocalContentColor provides colors.onSurface) { content() }
                }
                }
            }
        }
    }
}

/** 按 miuix 的尺寸和配色画菜单项；我们的菜单有危险项、尾部按钮和拖选高亮，库的菜单项放不下这些 */
@Composable
internal fun MiuixMenuRow(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector?,
    selected: Boolean,
    enabled: Boolean,
    trailing: (@Composable () -> Unit)?,
    destructive: Boolean,
    hovered: Boolean,
    dense: Boolean,
) {
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val ink = when {
        !enabled -> colors.onSurface.copy(alpha = .38f)
        destructive -> colors.error
        selected -> colors.primary
        else -> colors.onSurface
    }
    if (!dense && !destructive && !hovered && trailing == null) {
        MiuixScope {
            Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) {
                top.yukonga.miuix.kmp.basic.DropdownImpl(
                    item = top.yukonga.miuix.kmp.basic.DropdownItem(
                        text = text, enabled = enabled, selected = selected,
                        icon = icon?.let { vector -> { cell -> StyledIcon(vector, null, cell, tint = ink) } },
                    ),
                    optionSize = 1, index = 0, isSelected = selected, isFirst = false, isLast = false,
                    onSelectedIndexChange = { haptics.click(HapticArea.MENUS); onClick() },
                )
            }
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                when {
                    selected -> colors.primary.copy(alpha = .10f)
                    hovered -> colors.onSurface.copy(alpha = .06f)
                    else -> Color.Transparent
                },
            )
            .clickable(enabled = enabled) {
                haptics.click(HapticArea.MENUS)
                onClick()
            }
            .padding(horizontal = 20.dp, vertical = if (dense) 10.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            StyledIcon(icon, null, Modifier.size(if (dense) 19.dp else 22.dp), tint = ink)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text,
            Modifier.weight(1f),
            style = if (dense) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = ink,
            maxLines = 1,
        )
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        } else if (selected) {
            Spacer(Modifier.width(12.dp))
            androidx.compose.material3.Icon(MiuixIcons.Basic.Check, null, Modifier.size(20.dp), tint = colors.primary)
        }
    }
}
