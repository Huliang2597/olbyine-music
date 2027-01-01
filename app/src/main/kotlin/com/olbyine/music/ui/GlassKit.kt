package com.olbyine.music.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.olbyine.music.data.UiStyle

internal val LocalButtonEmphasis = compositionLocalOf { false }

@Composable
private fun paneColor(blur: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    return colors.surfaceContainerHigh.copy(alpha = if (!blur) .98f else if (dark) .70f else .76f)
}

@Composable
private fun rimBrush(): Brush {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    return Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .26f else .75f), Color.White.copy(alpha = .04f)))
}

@Composable
private fun sheenBrush(): Brush {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    return Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) .07f else .28f), .35f to Color.Transparent)
}

internal val LocalDialogAction = compositionLocalOf { false }

internal val LocalGlassDialogDismiss = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun GlassDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    text: @Composable () -> Unit,
) {
    MarkFrameScene("对话框")
    val style = LocalStyleSpec.current.style
    if (style == UiStyle.MATERIAL) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
            title = {
                if (!LocalStyleSpec.current.legacy) WindowBlurBehind(36.dp)
                Text(title)
            },
            text = { GlasmioWindow { capture -> Box(capture) { text() } } },
        )
        return
    }
    if (miuixStyle()) {
        MiuixDialog(onDismissRequest, title, confirmButton, dismissButton, text)
        return
    }
    if (couiStyle()) {
        CouiDialog(onDismissRequest, title, confirmButton, dismissButton, text)
        return
    }
    val blur = popupBlurAvailable()
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val reduce = LocalReduceMotion.current
    val hyper = style == UiStyle.HYPEROS
    val glasmio = glasmioPopupBackdrop()
    val hostView = LocalView.current
    val appear = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val currentDismiss by androidx.compose.runtime.rememberUpdatedState(onDismissRequest)
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                appear.animateTo(0f, tween(if (hyper) 220 else 170, easing = OlbyineTokens.Motion.easeOut))
                currentDismiss()
            }
        }
    }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (ready && !closing) appear.animateTo(
            1f,
            when {
                reduce -> tween(160)
                style == UiStyle.COLOROS -> appleSpring(response = .32f, damping = .96f)
                hyper -> appleSpring(response = .38f, damping = .9f)
                else -> appleSpring(response = .3f)
            },
        )
    }
    Dialog(onDismissRequest = dismiss, properties = StageDialogProperties) {
      TvFocusHost(LocalIsTv.current) { GlasmioWindow { capture ->
       DialogStage(
           hostView, blur && glasmio == null, bottom = hyper,
           dim = if (glasmio != null) (if (dark) .24f else .12f) else null,
           leaving = closing,
           onDismiss = dismiss, onReady = { ready = true }, progress = { appear.value },
       ) {
        val corner = when (style) { UiStyle.COLOROS -> 26.dp; else -> 32.dp }
        val shape = RoundedCornerShape(corner)
        val pane = when {
            !LocalPopupBlur.current -> colors.surfaceContainer.copy(alpha = .97f)
            style == UiStyle.IOS && blur -> if (dark) Color(0xFF2C2C2E).copy(alpha = .78f) else Color(0xFFF7F7F9).copy(alpha = .82f)
            else -> paneColor(blur)
        }
        val density = androidx.compose.ui.platform.LocalDensity.current
        val rise = with(density) { 220.dp.toPx() }
        val paneMax = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .86f).dp
        val paneScroll = rememberScrollState()
        Column(
            Modifier
                .then(capture)
                .padding(horizontal = if (hyper) 12.dp else 30.dp, vertical = if (hyper) 12.dp else 24.dp)
                .then(if (hyper) Modifier.navigationBarsPadding() else Modifier)
                .widthIn(max = if (hyper) 520.dp else 400.dp)
                .fillMaxWidth()
                .blockStageTaps()
                .then(if (glasmio != null) Modifier.glasmioPanel(glasmio, hostView, 34.dp, settled = { !appear.isRunning && appear.value == 1f }) {
                    val p = appear.value
                    alpha = stageAlpha(p)
                    if (!reduce && !closing) {
                        val s = 1.12f - .12f * p
                        scaleX = s
                        scaleY = s
                    }
                } else Modifier.graphicsLayer {
                    val p = appear.value
                    alpha = stageAlpha(p)
                    if (!reduce) {
                        when (style) {
                            UiStyle.IOS -> if (!closing) {
                                val s = 1.12f - .12f * p
                                scaleX = s
                                scaleY = s
                            }
                            UiStyle.COLOROS -> {
                                val s = .9f + .1f * p
                                scaleX = s
                                scaleY = s
                            }
                            else -> translationY = (1f - p) * rise
                        }
                    }
                }
                .shadow(if (style == UiStyle.IOS) 0.dp else 24.dp, shape, ambientColor = Color.Black.copy(alpha = .25f), spotColor = Color.Black.copy(alpha = .25f))
                .clip(shape)
                .background(pane))
                .heightIn(max = paneMax)
                .verticalScroll(paneScroll)
                .padding(top = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = if (style == UiStyle.IOS) 17.sp else 18.sp),
                fontWeight = if (style == UiStyle.COLOROS) FontWeight.Bold else FontWeight.SemiBold,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            CompositionLocalProvider(LocalGlassDialogDismiss provides dismiss) {
            CompositionLocalProvider(
                LocalContentColor provides colors.onSurfaceVariant,
                LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.TopCenter) {
                    CompositionLocalProvider(LocalOnGlass provides true) { text() }
                }
            }
            Spacer(Modifier.height(if (style == UiStyle.COLOROS) 18.dp else 20.dp))
            CompositionLocalProvider(LocalOnGlass provides true, LocalDialogAction provides true) {
                if (style == UiStyle.COLOROS) {
                    androidx.compose.material3.HorizontalDivider(thickness = .5.dp, color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (dismissButton != null) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { dismissButton() }
                            Box(Modifier.width(.5.dp).height(22.dp).background(colors.outlineVariant))
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            CompositionLocalProvider(LocalButtonEmphasis provides true) { confirmButton() }
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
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
      } }
    }
}

@Composable
internal fun GlassTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    /** iOS 风格下把文字换成小菊花，其它风格照常显示 [content] */
    loading: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val style = LocalStyleSpec.current.style
    if (style == UiStyle.MATERIAL) {
        androidx.compose.material3.TextButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = if (destructive) androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            else androidx.compose.material3.ButtonDefaults.textButtonColors(),
            content = content,
        )
        return
    }
    val emphasis = LocalButtonEmphasis.current
    val inDialog = LocalDialogAction.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val coui = couiStyle()
    val textAction = inDialog && style == UiStyle.COLOROS && !coui
    // iOS 里删除这类按钮是灰底红字，不是整块红
    val iosDanger = destructive && iosLook()
    val fill = when {
        textAction -> Color.Transparent
        iosDanger -> colors.onSurface.copy(alpha = if (dark) .14f else .075f)
        emphasis && destructive -> colors.error
        emphasis -> controlAccent()
        style == UiStyle.HYPEROS -> if (LocalOnGlass.current) colors.onSurface.copy(alpha = if (dark) .12f else .07f) else colors.surfaceContainerHigh
        else -> colors.onSurface.copy(alpha = if (dark) .14f else .075f)
    }
    val ink = when {
        textAction && destructive -> colors.error
        textAction -> if (emphasis) colors.primary else colors.onSurface
        iosDanger -> destructiveColor()
        emphasis && destructive -> colors.onError
        emphasis -> onControlAccent()
        destructive -> colors.error
        style == UiStyle.IOS && !inDialog -> colors.primary
        else -> colors.onSurface
    }
    val corner = when {
        textAction -> 0.dp
        style == UiStyle.HYPEROS -> 16.dp
        else -> 24.dp
    }
    val shape = RoundedCornerShape(corner)
    val spinning = loading && LocalGlasmio.current
    val alpha by animateFloatAsState(if (enabled || spinning) 1f else .4f, tween(OlbyineTokens.Motion.quickMs), label = "text-button-enabled")
    if (miuixStyle()) {
        MiuixPressable(
            onClick = onClick,
            modifier = modifier.then(if (inDialog) Modifier.fillMaxWidth() else Modifier).graphicsLayer { this.alpha = alpha },
            height = if (inDialog) 48.dp else 42.dp,
            fill = fill,
            enabled = enabled,
            padding = if (inDialog) 12.dp else 18.dp,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides ink,
                LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontSize = if (inDialog) 16.sp else 14.sp, fontWeight = FontWeight.SemiBold),
            ) { content() }
        }
        return
    }
    if (coui) {
        CouiPressable(
            onClick = onClick,
            modifier = modifier.then(if (inDialog) Modifier.fillMaxWidth() else Modifier).graphicsLayer { this.alpha = alpha },
            height = if (inDialog) 44.dp else 42.dp,
            fill = fill,
            ink = ink,
            enabled = enabled,
            padding = if (inDialog) 12.dp else 18.dp,
            primary = emphasis,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides ink,
                LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontSize = if (inDialog) 16.sp else 14.sp, fontWeight = FontWeight.Medium),
            ) { content() }
        }
        return
    }
    if (LocalGlasmio.current) {
        val source = if (inDialog) null else controlGlassSource()
        GlasmioPressable(
            onClick = onClick,
            modifier = modifier
                .then(if (inDialog) Modifier.fillMaxWidth().height(48.dp) else Modifier.height(42.dp))
                .graphicsLayer { this.alpha = alpha },
            source = source,
            enabled = enabled && !spinning,
            accent = if (emphasis && !iosDanger && source != null) fill else null,
            fill = fill,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides ink,
                LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontSize = if (inDialog) 16.sp else 14.sp, fontWeight = FontWeight.SemiBold),
            ) {
                BusyLabel(spinning, ink) {
                    Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) { content() }
                }
            }
        }
        return
    }
    Row(
        modifier
            .then(if (inDialog) Modifier.fillMaxWidth().then(if (textAction) Modifier.fillMaxHeight() else Modifier.height(48.dp)) else Modifier.height(42.dp))
            .graphicsLayer {
                val p = press.value
                val s = 1f - (if (textAction) 0f else .035f) * p
                scaleX = s
                scaleY = s
                this.alpha = alpha * (1f - (if (style == UiStyle.IOS) .18f else 0f) * p)
            }
            .clip(shape)
            .background(fill)
            .then(
                if (style == UiStyle.IOS && emphasis && !textAction && !iosLook()) {
                    Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = .18f), .55f to Color.Transparent))
                } else Modifier,
            )
            .drawWithContent {
                drawContent()
                val veil = if (style == UiStyle.IOS) 0f else press.value * (if (dark) .12f else .07f)
                if (veil > 0f) drawRect((if (emphasis && !textAction) Color.Black else colors.onSurface).copy(alpha = veil))
            }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptics.click(com.olbyine.music.data.HapticArea.MENUS)
                onClick()
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides ink,
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(
                fontSize = if (inDialog) 16.sp else 14.sp,
                fontWeight = if (emphasis || style != UiStyle.COLOROS) FontWeight.SemiBold else FontWeight.Medium,
            ),
        ) { content() }
    }
}

/** 面板松手后往下收时，触摸放给底下的页面。正在打开、手指还按着时不动 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PassTouchesWhenHiding(state: SheetState, touching: androidx.compose.runtime.State<Boolean>) {
    val window = (LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return
    LaunchedEffect(window, state) {
        val hidden = androidx.compose.material3.SheetValue.Hidden
        androidx.compose.runtime.snapshotFlow { state.targetValue }.first { it != hidden }
        androidx.compose.runtime.snapshotFlow { state.targetValue == hidden && !touching.value }.collect(window::passTouches)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState? = null,
    dismissBlocked: Boolean = false,
    protectContentScroll: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    MarkFrameScene("底部面板")
    if (miuixStyle()) {
        MiuixSheet(
            onDismissRequest = onDismissRequest,
            allowDismiss = !dismissBlocked || protectContentScroll,
            contentModifier = if (protectContentScroll) Modifier.protectSheetContentScroll() else Modifier,
            content = content,
        )
        return
    }
    if (couiStyle()) {
        CouiSheet(
            onDismissRequest = onDismissRequest,
            allowDismiss = !dismissBlocked || protectContentScroll,
            contentModifier = if (protectContentScroll) Modifier.protectSheetContentScroll() else Modifier,
            content = content,
        )
        return
    }
    val blocked = androidx.compose.runtime.rememberUpdatedState(dismissBlocked)
    val ownState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        // dismissBlocked 是靠拒绝“收起”实现的，会连点空白处、返回键一起拦掉（列表滑过一点面板就关不掉）。
        // 开了 protectContentScroll 的面板，翻列表不会误拉面板，就不再拦
        confirmValueChange = { value -> value != androidx.compose.material3.SheetValue.Hidden || !blocked.value || protectContentScroll },
    )
    val state = sheetState ?: ownState
    // 手指还按在面板上（正在拖）时不要因为内容尺寸变化去把面板弹回展开位置，否则会拉不下来
    val touching = remember { mutableStateOf(false) }
    val touchWatch = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                touching.value = event.changes.any { it.pressed }
            }
        }
    }
    val contentScroll = touchWatch.then(if (protectContentScroll) Modifier.protectSheetContentScroll() else Modifier)
    val anchored = remember(state) { mutableIntStateOf(0) }
    LaunchedEffect(anchored.intValue, state.isVisible, touching.value) {
        // 正在往下收的时候内容尺寸变了也不要再弹回去
        if (anchored.intValue > 0 && state.isVisible && !touching.value &&
            state.currentValue == androidx.compose.material3.SheetValue.Expanded &&
            state.targetValue == androidx.compose.material3.SheetValue.Expanded
        ) runCatching { state.expand() }
    }
    if (LocalStyleSpec.current.style == UiStyle.MATERIAL) {
        ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = state) {
            if (!LocalStyleSpec.current.legacy) WindowBlurBehind(36.dp)
            GlasmioWindow { capture ->
                Column(capture.heightIn(max = sheetMaxHeight()).then(contentScroll).onSizeChanged { anchored.intValue = it.height }) { content() }
            }
        }
        return
    }
    val blur = popupBlurAvailable()
    val colors = MaterialTheme.colorScheme
    val shown = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val glasmio = glasmioPopupBackdrop()
    if (glasmio != null) {
        val sourceView = LocalView.current
        val insets = androidx.compose.material3.BottomSheetDefaults.modalWindowInsets.only(androidx.compose.foundation.layout.WindowInsetsSides.Bottom)
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = state,
            shape = androidx.compose.ui.graphics.RectangleShape,
            containerColor = Color.Transparent,
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
            scrimColor = Color.Black.copy(alpha = if (colors.background.luminance() < .5f) .30f else .16f),
            dragHandle = null,
            // 玻璃要铺到导航条底下，避让交给面板里面的内容
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            PassTouchesWhenHiding(state, touching)
            GlasmioWindow { capture ->
                Box(capture.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                    Column(
                        Modifier.fillMaxWidth()
                            .glasmioSheet(glasmio, sourceView, 36.dp) { shown.floatValue }
                            .windowInsetsPadding(insets),
                    ) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(width = 36.dp, height = 5.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .28f)))
                        }
                        Column(
                            Modifier
                                .heightIn(max = sheetMaxHeight() - 8.dp)
                                .then(contentScroll)
                                .onSizeChanged { size -> anchored.intValue = size.height }
                                .onGloballyPositioned { shown.floatValue = it.positionInRoot().y },
                        ) {
                            CompositionLocalProvider(LocalOnGlass provides true) { content() }
                        }
                    }
                }
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = state,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = if (LocalStyleSpec.current.legacy) {
            colors.surfaceContainerHigh.copy(alpha = if (!blur) .98f else if (colors.background.luminance() < .5f) .93f else .95f)
        } else paneColor(blur),
        contentColor = colors.onSurface,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = .24f),
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 36.dp, height = 5.dp).clip(CircleShape).background(colors.onSurface.copy(alpha = .22f)))
            }
        },
    ) {
        if (blur) WindowBlurBehind(radius = 36.dp) { shown.floatValue }
        GlasmioWindow { capture ->
        Column(
            capture.heightIn(max = sheetMaxHeight())
                .then(contentScroll)
                .onSizeChanged { size -> anchored.intValue = size.height }
                .onGloballyPositioned { coordinates ->
                val window = coordinates.findRootCoordinates().size.height.toFloat()
                val top = coordinates.positionInRoot().y
                val height = coordinates.size.height.toFloat().coerceAtLeast(1f)
                shown.floatValue = ((window - top) / height).coerceIn(0f, 1f)
            },
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalOnGlass provides true) { content() }
        }
        }
    }
}

@Composable
internal fun GlassCheck(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    if (LocalStyleSpec.current.style == UiStyle.MATERIAL) {
        androidx.compose.material3.Checkbox(checked, onCheckedChange, modifier)
        return
    }
    if (miuixStyle()) {
        MiuixCheck(checked, onCheckedChange, modifier)
        return
    }
    if (couiStyle()) {
        CouiCheck(checked, onCheckedChange, modifier)
        return
    }
    val colors = MaterialTheme.colorScheme
    val on by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = .8f, stiffness = 700f), label = "glass-check")
    val accent = controlAccent()
    Box(
        modifier
            .padding(10.dp)
            .size(22.dp)
            .clip(CircleShape)
            .background(lerp(colors.onSurface.copy(alpha = .08f), accent, on))
            .border(1.5.dp, lerp(colors.onSurfaceVariant.copy(alpha = .5f), accent, on), CircleShape)
            .clickable(role = Role.Checkbox) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        StyledIcon(
            Icons.Rounded.Check,
            null,
            Modifier.size(15.dp).graphicsLayer {
                alpha = on
                scaleX = .4f + .6f * on
                scaleY = .4f + .6f * on
            },
            tint = onControlAccent(),
        )
    }
}

@Composable
internal fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (minLines > 1) 10 else 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    placeholder: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    var reveal by remember { mutableStateOf(false) }
    if (LocalStyleSpec.current.style == UiStyle.MATERIAL) {
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } },
            leadingIcon = icon?.let { { StyledIcon(it, null) } },
            keyboardActions = keyboardActions,
            singleLine = maxLines == 1,
            minLines = minLines,
            maxLines = maxLines,
            visualTransformation = if (password && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = if (password) keyboardOptions.copy(keyboardType = KeyboardType.Password) else keyboardOptions,
            trailingIcon = if (password) {
                { androidx.compose.material3.IconButton(onClick = { reveal = !reveal }) { StyledIcon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (reveal) "隐藏密码" else "显示密码") } }
            } else null,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }
    if (miuixStyle()) {
        MiuixInput(value, onValueChange, label, modifier, password, minLines, maxLines, keyboardOptions, keyboardActions, placeholder, icon)
        return
    }
    if (couiStyle()) {
        CouiInput(value, onValueChange, label, modifier, password, minLines, maxLines, keyboardOptions, keyboardActions, placeholder, icon)
        return
    }
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    // iOS 的输入框是一块灰底，不描边，聚焦时只有光标是蓝的
    val ios = iosLook()
    val rim by animateColorAsState(if (ios) Color.Transparent else if (focused) colors.primary else colors.onSurface.copy(alpha = .12f), tween(180), label = "field-rim")
    val shape = RoundedCornerShape(if (ios) 22.dp else 16.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        singleLine = maxLines == 1,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(controlAccent()),
        visualTransformation = if (password && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (password) keyboardOptions.copy(keyboardType = KeyboardType.Password) else keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .clip(shape)
                    .background(colors.onSurface.copy(alpha = if (ios) .09f else .06f))
                    .border(if (focused) 1.5.dp else 1.dp, rim, shape)
                    .padding(start = 16.dp, end = if (password) 4.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    StyledIcon(icon, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                    AnimatedVisibility(
                        visible = focused || value.isNotEmpty(),
                        enter = fadeIn(tween(150)) + expandVertically(tween(160)),
                        exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (focused && !ios) colors.primary else colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Box {
                        if (value.isEmpty() && !focused) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant.copy(alpha = .85f), maxLines = 1)
                        }
                        if (value.isEmpty() && focused && placeholder != null) {
                            Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant.copy(alpha = .6f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                }
                if (password) {
                    GhostIconButton(
                        if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (reveal) "隐藏密码" else "显示密码",
                        { reveal = !reveal },
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        },
    )
}


/** 弹出面板内容的最大高度：面板顶端（含拖动条）不越过状态栏和前置摄像头的下沿，全屏隐藏状态栏时也一样。 */
@Composable
internal fun sheetMaxHeight(): androidx.compose.ui.unit.Dp {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val status = sheetStatusTop()
    val cutout = WindowInsets.displayCutout.getTop(density)
    val top = maxOf(status, cutout)
    return with(density) { (window - top).toDp() } - 25.dp - 8.dp
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun sheetStatusTop(): Int = WindowInsets.statusBarsIgnoringVisibility.getTop(androidx.compose.ui.platform.LocalDensity.current)
