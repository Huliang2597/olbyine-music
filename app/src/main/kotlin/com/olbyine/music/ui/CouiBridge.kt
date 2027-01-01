package com.olbyine.music.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonColors
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.effect.SpotlightPreset
import com.itos.coui.effect.rememberCouiSpotlight
import com.itos.coui.menu.CouiMenuDefaults
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.couiTouchMotion
import com.itos.coui.motion.rememberCouiTouchMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.progressbar.ProgressBar
import com.itos.coui.radiobutton.RadioButton
import com.itos.coui.segmentbutton.CouiSegmentedControlDefaults
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.textfield.TextField
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.CouiTypography
import com.olbyine.music.data.HapticArea
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** ColorOS 风格的控件交给 COUI-Kit 画。它要 Android 12 起，更老的系统和电视继续用原来的画法 */
@Composable
internal fun couiStyle(): Boolean = LocalStyleSpec.current.renderer == StyleRenderer.COUI

/** 底栏的实时模糊材质要 Android 14 */
@Composable
internal fun couiGlassDock(): Boolean = Build.VERSION.SDK_INT >= 34 && couiStyle()

/** 底栏取景用的页面图层，只在 ColorOS 风格、Android 14 以上才有 */
internal val LocalCouiDockSource = staticCompositionLocalOf<CouiBackdrop?> { null }

internal fun Modifier.couiDockSource(source: CouiBackdrop?): Modifier = if (source == null) this else couiBackdrop(source)

private fun couiColors(scheme: ColorScheme): CouiColorScheme = CouiColorScheme(
    accent = scheme.primary,
    onAccent = scheme.onPrimary,
    surface = scheme.surfaceContainer,
    container = scheme.surfaceContainerHigh,
    onSurface = scheme.onSurface,
    onSurfaceVariant = scheme.onSurfaceVariant,
    outlineVariant = scheme.outlineVariant,
    background = scheme.background,
    card = scheme.surfaceContainerLow,
    menuSurface = scheme.surfaceContainer,
)

private fun couiType(family: FontFamily?): CouiTypography {
    val base = CouiTypography()
    return if (family == null) base else base.copy(
        body = base.body.copy(fontFamily = family),
        label = base.label.copy(fontFamily = family),
        menuItem = base.menuItem.copy(fontFamily = family),
        chipLabelFontFamily = family,
        dialogTitleFontFamily = family,
        dialogMessageFontFamily = family,
        dialogButtonFontFamily = family,
        dialogInputFontFamily = family,
        dialogCounterFontFamily = family,
    )
}

@Composable
private fun isDarkNow(): Boolean = MaterialTheme.colorScheme.background.luminance() < .5f

/** 给 COUI 控件配好颜色和字体。库自己的震动全部关掉，软件的震动只按设置走 */
@Composable
internal fun CouiScope(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (LocalCouiScheme.current === scheme) {
        content()
        return
    }
    val colors = remember(scheme) { couiColors(scheme) }
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    val type = remember(family) { couiType(family) }
    CouiTheme(darkTheme = isDarkNow(), colorScheme = colors, typography = type) {
        CompositionLocalProvider(LocalCouiScheme provides scheme, LocalHapticFeedback provides SilentHaptics, content = content)
    }
}

@Composable
internal fun CouiToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    CouiScope {
        Switch(
            checked = checked,
            onCheckedChange = { value ->
                if (value != checked) {
                    if (value) haptics.confirm(HapticArea.SWITCHES) else haptics.click(HapticArea.SWITCHES)
                    onCheckedChange(value)
                }
            },
            hapticFeedbackEnabled = false,
        )
    }
}

@Composable
internal fun CouiValueSlider(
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
    CouiScope {
        Slider(
            modifier = modifier.excludeFromSheetGestures(),
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { next ->
                if (next != current) {
                    if (bucket(next) != bucket(current)) haptics.tick(HapticArea.SCRUB)
                    onValueChange(next)
                }
            },
            valueRange = valueRange,
            steps = steps,
            showTickMarks = steps in 1..20,
            enabled = enabled,
            hapticEnabled = false,
            onValueChangeFinished = { onValueChangeFinished?.invoke() },
        )
    }
}

/** 胶囊按钮：主按钮、浅色按钮、弹窗按钮共用，按下的缩放、跟手形变都是库自带的 */
@Composable
internal fun CouiPressable(
    onClick: () -> Unit,
    modifier: Modifier,
    height: Dp,
    fill: Color,
    ink: Color,
    enabled: Boolean,
    padding: Dp,
    primary: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = rememberHaptics()
    val click = {
        haptics.click(HapticArea.MENUS)
        onClick()
    }
    CouiScope {
        if (LocalDialogAction.current) Button(
            modifier = modifier.height(height),
            onClick = click,
            enabled = enabled,
            style = if (primary) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
            colors = CouiButtonColors(surface = fill, content = ink, disabledSurface = fill, disabledContent = ink),
            contentPadding = PaddingValues(horizontal = padding),
            content = content,
        ) else ScrollFriendlyButton(click, modifier.height(height), fill, enabled, PaddingValues(horizontal = padding), primary, content = content)
    }
}

/** 库的按钮按住一拖就把手势占住，从按钮上起手页面滑不动。页面里的按钮用同一套形变、跟手光和按压，页面开始滚动时让出来 */
@Composable
internal fun ScrollFriendlyButton(
    onClick: () -> Unit,
    modifier: Modifier,
    fill: Color,
    enabled: Boolean,
    padding: PaddingValues,
    primary: Boolean,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable RowScope.() -> Unit,
) {
    val dark = isDarkNow()
    var scrolling by remember { mutableStateOf(false) }
    val live = enabled && !scrolling
    val motion = rememberCouiTouchMotion(live)
    val press = rememberCouiPressMotion()
    val (lightInput, light) = rememberCouiSpotlight(
        interactive = enabled,
        preset = if (primary) SpotlightPreset.OpaqueMedium1 else SpotlightPreset.OpaqueMedium2,
        dark = dark,
        cancelOnConsumedMove = true,
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = motion.scaleX.value + press.scale.value - 1f
                scaleY = motion.scaleY.value + press.scale.value - 1f
                translationX = motion.translationX.value
                translationY = motion.translationY.value
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            if (event.changes.any { it.isConsumed && it.pressed && it.position != it.previousPosition }) scrolling = true
                        } while (event.changes.any { it.pressed })
                    } finally {
                        scrolling = false
                    }
                }
            }
            .couiTouchMotion(motion, live)
            .couiPressMotion(press, enabled, cancelOnConsumedMove = true)
            .then(lightInput)
            .clip(CouiButtonOutline)
            .drawWithContent {
                drawContent()
                light?.invoke(this)
            }
            .background(fill)
            .couiButtonFeedback(dark, interaction, enabled)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(padding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 单独放着的圆形按钮（顶栏、播放页） */
@Composable
internal fun CouiRoundIcon(onClick: () -> Unit, modifier: Modifier, size: Dp, enabled: Boolean, fill: Color, content: @Composable () -> Unit) =
    CouiPressable(onClick, modifier.width(size), size, fill, MaterialTheme.colorScheme.onSurface, enabled, 0.dp) { content() }

/** 列表行里的小图标。库的按钮会接住滑动，手指从图标上起手列表就滑不动了，所以这里只用它的按压效果 */
@Composable
internal fun CouiPlainIcon(onClick: () -> Unit, modifier: Modifier, size: Dp, enabled: Boolean, content: @Composable () -> Unit) {
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val dark = isDarkNow()
    CouiScope {
        val press = rememberCouiPressMotion()
        Box(
            modifier
                .size(size)
                .couiPressMotion(press, enabled, cancelOnConsumedMove = true)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                    haptics.click(HapticArea.MENUS)
                    onClick()
                }
                .graphicsLayer {
                    scaleX = press.scale.value
                    scaleY = press.scale.value
                }
                .clip(CircleShape)
                .couiButtonFeedback(dark, interaction, enabled),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** 短列表使用分段选择器，长列表使用可滚动分类栏。选中值还没加载时保留兼容显示。 */
@Composable
internal fun <T> CouiTabs(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
    backdrop: CouiBackdrop?,
    overflow: @Composable () -> Unit,
) {
    val index = items.indexOfFirst { it.first == selected }
    if (index < 0) {
        overflow()
        return
    }
    val haptics = rememberHaptics()
    val labels = remember(items) { items.map { it.second } }
    val family = MaterialTheme.typography.labelLarge.fontFamily
    val ink = MaterialTheme.colorScheme.onSurface
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    CouiScope {
        val base = CouiSegmentedControlDefaults.textStyle()
        val style = remember(base, family, ink) { base.copy(fontFamily = family ?: base.fontFamily, color = ink) }
        val needed = remember(labels, style, density) {
            with(density) { labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() * labels.size } + 26.dp * labels.size + 8.dp
        }
        val side = contentPadding.calculateLeftPadding(LayoutDirection.Ltr) + contentPadding.calculateRightPadding(LayoutDirection.Ltr)
        val background = backdrop ?: LocalCouiWallpaper.current
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (needed + side > minOf(560.dp, maxWidth) || labels.size < 2) {
                CouiScrollingTabs(
                    labels, index, modifier, contentPadding, background,
                ) { next -> items.getOrNull(next)?.let { onSelect(it.first) } }
            } else {
                val view = androidx.compose.ui.platform.LocalView.current
                val renderer = if (Build.VERSION.SDK_INT >= 34 && background != null &&
                    view.isHardwareAccelerated && view.display != null && !LocalOnGlass.current
                ) remember(view) { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() } else null
                SegmentedControl(
                    modifier = modifier.padding(contentPadding).widthIn(max = 560.dp).fillMaxWidth(),
                    labels = labels, selectedIndex = index,
                    backdrop = background.takeIf { renderer != null }, renderer = renderer,
                    onSelected = { next ->
                        items.getOrNull(next)?.let {
                            haptics.tick(HapticArea.MENUS)
                            onSelect(it.first)
                        }
                    },
                    textStyle = style,
                )
            }
        }
    }
}

/** 播放页的「本地 / 监听」 */
@Composable
internal fun CouiSourceSwitch(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val family = MaterialTheme.typography.labelLarge.fontFamily
    CouiScope {
        val base = CouiSegmentedControlDefaults.textStyle()
        SegmentedControl(
            modifier = modifier.width(152.dp),
            labels = labels,
            selectedIndex = selected,
            onSelected = onSelect,
            dark = true,
            textStyle = base.copy(fontFamily = family ?: base.fontFamily, color = Color.White),
            containerColor = Color.White.copy(alpha = .12f),
        )
    }
}

@Composable
internal fun CouiSearch(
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
    CouiScope {
        TextField(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .clip(CouiCapsuleShape)
                .then(if (LocalOnGlass.current) Modifier.background(colors.onSurface.copy(alpha = .07f))
                    else Modifier.couiCardGlass(CouiCapsuleShape, colors.onSurface.copy(alpha = .045f))),
            value = text,
            onValueChange = change,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                onSubmit?.invoke()
                focusManager.clearFocus()
            }),
            interactionSource = interaction,
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            placeholder = placeholder,
            leading = {
                StyledIcon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = if (focused) colors.primary else colors.onSurfaceVariant)
            },
            trailing = {
                AnimatedVisibility(text.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = .7f), exit = fadeOut() + scaleOut(targetScale = .7f)) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = "清除搜索") { change("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = .3f)), contentAlignment = Alignment.Center) {
                            StyledIcon(Icons.Rounded.Close, "清除", Modifier.size(14.dp), tint = colors.onSurface)
                        }
                    }
                }
            },
        )
    }
}

@Composable
internal fun CouiInput(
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
    CouiScope {
        TextField(
            modifier = modifier.fillMaxWidth().clip(CouiShape(18.dp)).background(colors.onSurface.copy(alpha = .06f)),
            value = value,
            onValueChange = onValueChange,
            minLines = minLines,
            maxLines = maxOf(minLines, maxLines),
            keyboardOptions = if (password) keyboardOptions.copy(keyboardType = KeyboardType.Password) else keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = if (password && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            title = label,
            placeholder = placeholder,
            leading = icon?.let { { StyledIcon(it, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant) } },
            trailing = if (password) {
                {
                    GhostIconButton(
                        if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (reveal) "隐藏密码" else "显示密码",
                        { reveal = !reveal },
                        size = 32.dp,
                        iconSize = 20.dp,
                        tint = colors.onSurfaceVariant,
                    )
                }
            } else null,
        )
    }
}

@Composable
internal fun CouiCheck(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier) = CouiScope {
    Box(
        modifier.size(42.dp).clip(CircleShape).clickable(role = Role.Checkbox) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) { Checkbox(checked = checked) }
}

/** 只画勾选状态，点击由整行负责 */
@Composable
internal fun CouiCheckMark(checked: Boolean, modifier: Modifier) = CouiScope { Checkbox(modifier = modifier, checked = checked) }

@Composable
internal fun CouiRadioMark(selected: Boolean) = CouiScope { RadioButton(selected = selected) }

@RequiresApi(33)
@Composable
internal fun CouiProgress(progress: () -> Float, modifier: Modifier, color: Color, trackColor: Color) = CouiScope {
    ProgressBar(
        // 库按可拖动的进度条留了 24dp 高，这里只是展示，收回到一条线的高度
        modifier = modifier.layout { measurable, constraints ->
            val height = 4.dp.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
            val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
        progress = progress().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f },
        playing = false,
        color = color,
        trackColor = trackColor,
    )
}

private val CouiEnter = CubicBezierEasing(.3f, 0f, .1f, 1f)
private val CouiExit = CubicBezierEasing(.3f, 0f, 1f, 1f)

/** 按 COUI 弹窗的尺寸、圆角和入场方式显示；窗口模糊、滚动和按钮位置是我们自己的 */
@Composable
internal fun CouiDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)?,
    text: @Composable () -> Unit,
) {
    val blur = popupBlurAvailable()
    val colors = MaterialTheme.colorScheme
    val dark = isDarkNow()
    val reduce = LocalReduceMotion.current
    val appear = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val finished = rememberDismissGuard(onDismissRequest) {
        closing = false
        scope.launch { appear.animateTo(1f, tween(250, easing = CouiEnter)) }
    }
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                appear.animateTo(0f, tween(200, easing = CouiExit))
                finished()
            }
        }
    }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(ready) { if (ready && !closing) appear.animateTo(1f, tween(if (reduce) 160 else 300, easing = CouiEnter)) }
    val hostView = LocalView.current
    Dialog(onDismissRequest = dismiss, properties = StageDialogProperties) {
        DialogStage(
            hostView, blur, bottom = true, dim = if (blur) .22f else if (dark) .6f else .3f,
            onDismiss = dismiss, onReady = { ready = true }, progress = { appear.value },
        ) {
        val rise = with(LocalDensity.current) { 220.dp.toPx() }
        val maxHeight = (LocalConfiguration.current.screenHeightDp * .86f).dp
        GlasmioWindow { capture ->
        Column(
            capture
                .padding(horizontal = CouiDialogDefaults.horizontalMargin)
                .padding(top = 24.dp, bottom = 16.dp)
                .navigationBarsPadding()
                .widthIn(max = CouiDialogDefaults.maxWidth)
                .fillMaxWidth()
                .blockStageTaps()
                .graphicsLayer {
                    val p = appear.value.coerceIn(0f, 1f)
                    alpha = stageAlpha(p * 1.6f)
                    if (!reduce) translationY = (1f - p) * rise
                }
                .shadow(24.dp, CouiDialogDefaults.shape, clip = false, ambientColor = Color.Black.copy(alpha = .2f), spotColor = Color.Black.copy(alpha = .2f))
                .couiPanelMask(CouiDialogDefaults.shape)
                .background(colors.surfaceContainer.copy(alpha = if (!blur) .98f else if (dark) .63f else .68f))
                .heightIn(max = maxHeight)
                .pageVerticalScroll(rememberScrollState())
                .padding(top = CouiDialogDefaults.titleTop),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                Modifier.padding(horizontal = CouiDialogDefaults.contentPadding),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(CouiDialogDefaults.titleBottom + 4.dp))
            CompositionLocalProvider(LocalGlassDialogDismiss provides dismiss, LocalOnGlass provides true) {
                CompositionLocalProvider(
                    LocalContentColor provides colors.onSurfaceVariant,
                    LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
                ) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = CouiDialogDefaults.contentPadding), contentAlignment = Alignment.TopCenter) { text() }
                }
                Spacer(Modifier.height(CouiDialogDefaults.messageBottom + 4.dp))
                CompositionLocalProvider(LocalDialogAction provides true) {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = CouiDialogDefaults.buttonEdgePadding)
                            .padding(bottom = CouiDialogDefaults.buttonBottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(CouiDialogDefaults.buttonInsidePadding * 2),
                    ) {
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

@Composable
internal fun CouiSheet(
    onDismissRequest: () -> Unit,
    allowDismiss: Boolean,
    contentModifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val blur = popupBlurAvailable()
    val colors = MaterialTheme.colorScheme
    val dark = isDarkNow()
    val visible = remember { mutableStateOf(true) }
    val mounted = remember { mutableStateOf(true) }
    val dismiss by rememberUpdatedState(onDismissRequest)
    val shown = remember { mutableFloatStateOf(0f) }
    val host = rememberHostLocals()
    // 库没有「退场放完了」的回调，用内容被移走来判断
    LaunchedEffect(visible.value) {
        if (visible.value) return@LaunchedEffect
        snapshotFlow { mounted.value }.first { !it }
        dismiss()
        // 页面不让关（比如正在保存）就重新显示出来
        repeat(20) { withFrameNanos { } }
        visible.value = true
    }
    CouiScope {
        BottomSheet(
            visible = visible,
            onDismissRequest = { if (allowDismiss) visible.value = false },
            draggable = allowDismiss,
            dismissOnClickOutside = allowDismiss,
            colors = CouiDialogDefaults.themeColors(dark).copy(
                surface = colors.surfaceContainerHigh.copy(alpha = if (!blur) 1f else if (dark) .68f else .74f),
                dimAmount = if (blur) .24f else if (dark) .5f else .3f,
            ),
            material = null,
            showDragHandle = true,
            nestedScrollEnabled = allowDismiss,
            scrollableContent = false,
        ) {
            DisposableEffect(Unit) {
                mounted.value = true
                onDispose { mounted.value = false }
            }
            host.Restore {
                if (blur) WindowBlurBehind(radius = 36.dp) { shown.floatValue }
                GlasmioWindow { capture ->
                Column(
                    capture
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .onGloballyPositioned { coordinates ->
                            val window = coordinates.findRootCoordinates().size.height.toFloat()
                            val height = coordinates.size.height.toFloat().coerceAtLeast(1f)
                            shown.floatValue = ((window - coordinates.positionInRoot().y) / height).coerceIn(0f, 1f)
                        }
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

/** 原库菜单在独立 Popup 里消费窗口背景。强度可调、减少动态和长按滑选仍由同窗实现处理。 */
@Composable
internal fun couiStockMenuAvailable(): Boolean {
    if (!couiStyle() || LocalReduceMotion.current || !popupBlurAvailable()) return false
    val tuning = LocalGlassTuning.current
    return tuning.blur == 1f && tuning.opacity == 1f && tuning.highlight == 1f &&
        com.itos.coui.menu.rememberCouiWindowBackdrop() != null
}

/** COUI 同窗菜单项，支持自定义内容和从外部手势传入的悬停状态。 */
@Composable
internal fun CouiMenuRow(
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
    val dark = isDarkNow()
    val interaction = remember { MutableInteractionSource() }
    val ink = when {
        !enabled -> colors.onSurface.copy(alpha = .38f)
        destructive -> colors.error
        selected -> colors.primary
        else -> colors.onSurface
    }
    CouiScope {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 1.5.dp)
                .clip(CouiMenuDefaults.itemShape)
                .background(if (hovered) colors.onSurface.copy(alpha = .06f) else Color.Transparent)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled) {
                    haptics.click(HapticArea.MENUS)
                    onClick()
                }
                .couiButtonFeedback(dark, interaction, enabled, list = true)
                .heightIn(min = if (dense) 38.dp else 44.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                StyledIcon(icon, null, Modifier.size(20.dp), tint = ink)
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text,
                Modifier.weight(1f),
                style = if (dense) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            } else if (selected) {
                Spacer(Modifier.width(8.dp))
                StyledIcon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary)
            }
        }
    }
}

/** 悬浮胶囊底栏：背景实时模糊，手指可以按住左右滑着选。显卡不支持时返回 false，用回原来的底栏 */
@RequiresApi(34)
@Composable
internal fun CouiDock(
    items: List<CouiNavigationItem>,
    selected: Int,
    source: CouiBackdrop,
    onSelect: (Int) -> Unit,
    fallback: @Composable () -> Unit,
) {
    val renderer = remember { runCatching { CouiFloatingRenderer() }.getOrNull() }
    if (renderer == null) {
        fallback()
        return
    }
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    CouiScope {
        NavigationBar(
            modifier = Modifier.layout { measurable, constraints ->
                // 库在胶囊上下各留了 16dp，上面还有迷你播放条，往上收一点。
                // 左右两侧它总是给附加按钮留着位置，我们没有附加按钮，量的时候放宽，胶囊才有正常宽度
                val lift = 10.dp.roundToPx()
                val extra = 52.dp.roundToPx()
                val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra * 2))
                layout(constraints.maxWidth, (placeable.height - lift).coerceAtLeast(0)) {
                    placeable.place((constraints.maxWidth - placeable.width) / 2, -lift)
                }
            },
            backdrop = source,
            renderer = renderer,
            material = couiBarMaterial(),
            items = items,
            selectedIndex = selected.coerceIn(0, items.lastIndex),
            selectedColor = colors.primary,
            unselectedColor = colors.onSurface.copy(alpha = .72f),
            hapticFeedbackEnabled = false,
            showSelectionIndicator = true,
            onSelection = { index ->
                haptics.tab(HapticArea.GESTURES)
                onSelect(index)
            },
        )
    }
}

/** 与 [CouiButtonDefaults.shape] 同一外形：等宽高为圆，其他尺寸是平滑胶囊 */
private object CouiButtonOutline : SizedShape {
    override fun resolve(size: Size, density: Density): Shape =
        if (size.width == size.height) CircleShape else CouiCapsuleShape
}

/** 选项标签的外形：澎湃 OS 是平滑圆角，ColorOS 是平滑胶囊；正方形的仍是圆 */
private object CouiChip : SizedShape {
    override fun resolve(size: Size, density: Density): Shape =
        if (size.width <= size.height * 1.15f) CircleShape else CouiCapsuleShape
}

private object SquircleChip : SizedShape {
    override fun resolve(size: Size, density: Density): Shape =
        if (size.width <= size.height * 1.15f) CircleShape
        else SquircleShape(with(density) { (size.height * .36f).toDp() })
}

/** 写死的圆角换成各自的平滑圆角。圆角大到把短边占满的是标签，用标签的外形 */
private data class SoftShape(val original: RoundedCornerShape, val miuix: Boolean) : SizedShape {
    override fun resolve(size: Size, density: Density): Shape {
        val radius = original.topStart.toPx(size, density)
        return when {
            radius * 2f >= size.minDimension * .98f -> (if (miuix) SquircleChip else CouiChip).resolve(size, density)
            miuix -> SquircleShape(with(density) { radius.toDp() })
            else -> CouiShape(with(density) { radius.toDp() })
        }
    }
}

@Composable
internal fun chipShape(original: Shape, corner: Dp): Shape {
    val miuix = miuixStyle()
    if (!miuix && !couiStyle()) return original
    return when {
        original == CircleShape || original == RoundedCornerShape(50) -> if (miuix) SquircleChip else CouiChip
        original !is RoundedCornerShape -> original
        corner != CapsuleCorner -> softCorner(corner)
        else -> remember(original, miuix) { SoftShape(original, miuix) }
    }
}

/** 卡片、面板用的圆角：两种风格各用自己库里的平滑圆角 */
@Composable
internal fun softCorner(corner: Dp): Shape = when {
    miuixStyle() -> SquircleShape(corner)
    couiStyle() -> CouiShape(corner)
    else -> RoundedCornerShape(corner)
}
