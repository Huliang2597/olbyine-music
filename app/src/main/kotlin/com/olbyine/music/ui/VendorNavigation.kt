package com.olbyine.music.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button as CouiButton
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import top.yukonga.miuix.kmp.basic.Card as MiCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiCardDefaults
import top.yukonga.miuix.kmp.basic.SnackbarDefaults as MiSnackbarDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Snackbar as MiSnackbar
import top.yukonga.miuix.kmp.basic.SnackbarData as MiSnackbarData
import top.yukonga.miuix.kmp.basic.SnackbarDuration as MiSnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarVisuals
import top.yukonga.miuix.kmp.basic.Text as MiText
import top.yukonga.miuix.kmp.basic.TextButton as MiTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.pressable as miuixPressable

/** 浮动容器默认只放图标，这里嵌入同库带文字的导航栏，保留三个标签。 */
@Composable
internal fun MiuixDock(
    modifier: Modifier,
    source: BackdropSource,
    style: GlassStyle,
    gradualDock: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    val tuned = style.tuned(LocalGlassTuning.current, MaterialTheme.colorScheme.background.luminance() < .5f)
    val shape = remember(style.cornerRadius) { SquircleShape(style.cornerRadius) }
    // 只给胶囊内部取景。渐进模糊打开时，透出下方已从 dockSource 采样的画面。
    // 关闭时自行取同一层，图标、文字和阴影均在模糊之外。
    val frost = when {
        android.os.Build.VERSION.SDK_INT < 31 || tuned.blur <= 0.dp -> Modifier.background(tuned.fallback)
        gradualDock -> Modifier.background(tuned.tint)
        else -> Modifier.glass(source, style.copy(cornerRadius = 0.dp, highlight = Color.Transparent))
    }
    MiuixScope {
        // 库固定在底部另留 26/36dp 和系统导航区。外层已统一处理安全区和收起位移。
        Box(modifier.layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val height = minOf(child.height, NavigationBarDefaults.ItemHeight.roundToPx())
            layout(child.width, height) { child.placeRelative(0, 0) }
        }) {
            FloatingNavigationBar(
                modifier = Modifier.clip(shape).then(frost).lightRim(shape, tuned.highlight.alpha, tuned.highlightWidth),
                cornerRadius = style.cornerRadius, defaultWindowInsetsPadding = false,
                color = Color.Transparent,
            ) {
                NavigationBar(
                    color = Color.Transparent, showDivider = false,
                    defaultWindowInsetsPadding = false, content = content,
                )
            }
        }
    }
}

// miuix 的导航项只接收 ImageVector，没有可组合图标槽。让库保留图标位置、文字、
// 选中状态、无障碍和点击区域；同位置的动态图标不声明额外的点击或朗读内容。
private val DockIconSpace = ImageVector.Builder("DockIconSpace", 24.dp, 24.dp, 24f, 24f).build()

@Composable
internal fun RowScope.MiuixDockItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed = rememberPressProgress(interaction)
    val lift = animateFloatAsState(
        if (selected) 1f else 0f, spring(dampingRatio = .92f, stiffness = 600f), label = "hyper-lift",
    )
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariant, label = "hyper-tab")
    Box(Modifier.weight(1f).graphicsLayer {
        val scale = 1f + .08f * lift.value - .08f * pressed.value
        scaleX = scale
        scaleY = scale
    }, contentAlignment = Alignment.TopCenter) {
        Row(Modifier.fillMaxWidth()) {
            NavigationBarItem(
                selected = selected, icon = DockIconSpace, label = label,
                onClick = onClick,
                modifier = Modifier.miuixPressable(interaction, delay = null),
                colors = NavigationBarDefaults.navigationBarItemColors(
                    selectedContentColor = tint, unselectedContentColor = tint,
                ),
            )
        }
        Box(Modifier.padding(top = NavigationBarDefaults.IconTopPadding)) {
            IconSwap(icon, null, NavigationBarDefaults.IconSize, tint)
        }
    }
}

/** COUI 玻璃底栏需要 Android 14。旧系统和平板窄侧栏共享库内的触摸反馈和文字。 */
@Composable
internal fun CouiNavItem(
    icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier, compact: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberCouiPressMotion()
    val colors = MaterialTheme.colorScheme
    val ink by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariant, label = "coui-nav-ink")
    val fill by animateColorAsState(if (selected) colors.primary.copy(alpha = .13f) else Color.Transparent, label = "coui-nav-fill")
    Column(
        modifier
            .graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }
            .clip(softCorner(if (compact) 18.dp else 26.dp))
            .background(fill)
            .couiPressMotion(press, cancelOnConsumedMove = true)
            .couiButtonFeedback(interactionSource = interaction)
            .selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconSwap(icon, null, if (compact) 21.dp else 24.dp, ink)
        Spacer(Modifier.height(2.dp))
        CouiText(text = label, kind = CouiTextKind.GroupTitle, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MiniControl(
    size: Dp, label: String, onClick: (() -> Unit)?, content: @Composable () -> Unit,
) {
    when {
        onClick != null && miuixStyle() -> MiuixIcon(onClick, Modifier, size, true, content = content)
        onClick != null && couiStyle() -> CouiPlainIcon(onClick, Modifier, size, true, content)
        else -> Box(
            Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape)
                .then(if (onClick != null) Modifier.pressable(label = label, onClick = onClick) else Modifier),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** 取景层只包含提示下方的页面。关掉弹窗模糊时不创建采样图层。 */
@Composable
internal fun Modifier.vendorHudPlate(
    source: BackdropSource,
    corner: Dp,
    elevation: Dp = 0.dp,
    surface: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
): Modifier {
    val shape = softCorner(corner)
    val plate = (if (elevation > 0.dp) shadow(elevation, shape, clip = false) else this).clip(shape)
    if (!LocalPopupBlur.current || android.os.Build.VERSION.SDK_INT < 31 || LocalGlassTuning.current.blur <= 0f) {
        return plate.background(surface)
    }
    val dark = surface.luminance() < .5f
    val style = GlassStyle(
        cornerRadius = 0.dp,
        blur = if (miuixStyle()) 28.dp else 24.dp,
        tint = surface.copy(alpha = if (dark) .62f else .58f),
        fallback = surface.copy(alpha = 1f),
        saturation = 1.6f,
    )
    val rim = (if (dark) .16f else .46f) * LocalGlassTuning.current.highlight
    return plate.glass(source, style).lightRim(shape, rim.coerceIn(0f, 1f), .7.dp)
}

/** 生命周期仍归原来的提示队列管理，切换主题不会丢失待处理的“重试”。 */
@Composable
internal fun MiuixMessage(data: SnackbarData, source: BackdropSource) = MiuixScope {
    val entry = remember(data) {
        object : MiSnackbarData {
            override val visuals = SnackbarVisuals(
                message = data.visuals.message, actionLabel = data.visuals.actionLabel,
                withDismissAction = data.visuals.withDismissAction, duration = MiSnackbarDuration.Indefinite,
            )
            override suspend fun dismiss() = data.dismiss()
            override suspend fun performAction() = data.performAction()
        }
    }
    val message = entry.visuals.message
    val measurer = rememberTextMeasurer()
    val body = MiuixTheme.textStyles.body2
    BoxWithConstraints(Modifier.widthIn(max = 560.dp)) {
        val reserved = 48.dp + (if (entry.visuals.actionLabel != null) 86.dp else 0.dp) +
            (if (entry.visuals.withDismissAction) 28.dp else 0.dp)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val maxTextWidth = (constraints.maxWidth - with(density) { reserved.roundToPx() }).coerceAtLeast(1)
        // Snackbar 固定最多两行，长错误使用同库卡片换行，避免截断原因。
        if (measurer.measure(message, body, constraints = Constraints(maxWidth = maxTextWidth), maxLines = 2).hasVisualOverflow) {
            MiCard(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    .vendorHudPlate(source, MiCardDefaults.CornerRadius, 8.dp, MiuixTheme.colorScheme.surfaceContainer),
                insideMargin = PaddingValues(12.dp),
                colors = MiCardDefaults.defaultColors(color = Color.Transparent),
            ) {
                MiText(text = message, style = body)
                if (entry.visuals.actionLabel != null || entry.visuals.withDismissAction) {
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        entry.visuals.actionLabel?.let { MiTextButton(text = it, onClick = data::performAction) }
                        if (entry.visuals.withDismissAction) MiTextButton(text = "关闭", onClick = data::dismiss)
                    }
                }
            }
        } else {
            val colors = MaterialTheme.colorScheme
            // miuix 把外边距加在组件内部，只在实际卡片的尺寸内取景，阴影仍由库绘制。
            Box(Modifier.padding(bottom = 8.dp)) {
                Box(Modifier.matchParentSize().padding(MiSnackbarDefaults.OuterPadding)
                    .vendorHudPlate(source, MiSnackbarDefaults.CornerRadius))
                MiSnackbar(
                    data = entry,
                    colors = MiSnackbarDefaults.snackbarColors(
                        containerColor = Color.Transparent, contentColor = colors.onSurface,
                    ),
                )
            }
        }
    }
}

// COUI 没有独立的 Snackbar，组合库内文字、按钮和面板圆角。
@Composable
internal fun CouiMessage(data: SnackbarData, source: BackdropSource) = CouiScope {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 528.dp)
            .vendorHudPlate(source, 24.dp, 8.dp)
            .defaultMinSize(minHeight = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CouiText(Modifier.weight(1f, fill = false), text = data.visuals.message, kind = CouiTextKind.ItemTitle, color = colors.onSurface)
        data.visuals.actionLabel?.let { label ->
            CouiButton(onClick = data::performAction, style = CouiButtonStyle.Primary) {
                CouiText(text = label, kind = CouiTextKind.Button)
            }
        }
        if (data.visuals.withDismissAction) {
            CouiButton(
                modifier = Modifier.size(40.dp), onClick = data::dismiss,
                style = CouiButtonStyle.Transparent, contentPadding = PaddingValues(0.dp),
            ) { StyledIcon(Icons.Rounded.Close, "关闭", Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
        }
    }
}

/** 收起状态和拖动中使用同一个圆角。玻璃继续取当前层的背景，不重复绘制阴影。 */
@Composable
internal fun Modifier.miniBackground(source: BackdropSource, style: GlassStyle, motion: CouiBarMotion? = null): Modifier {
    if (!miuixStyle() && !couiStyle()) return glass(source, style)
    val coui = LocalCouiDockSource.current
    if (android.os.Build.VERSION.SDK_INT >= 34 && coui != null && couiStyle()) {
        return couiBarSurface(coui, motion) { vendorBarFrost(source, style, motion) }
    }
    return vendorBarFrost(source, style, motion)
}

@Composable
internal fun Modifier.vendorBarFrost(source: BackdropSource, style: GlassStyle, motion: CouiBarMotion?): Modifier {
    val shape = if (couiStyle()) com.itos.coui.shape.CouiCapsuleShape else softCorner(style.cornerRadius)
    val tuned = style.tuned(LocalGlassTuning.current, MaterialTheme.colorScheme.background.luminance() < .5f)
    val shadowColor = Color.Black.copy(alpha = .35f)
    return then(if (motion != null) Modifier.graphicsLayer { motion.applyTo(this) } else Modifier)
        .shadow(tuned.shadow, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
        .clip(shape)
        .glass(source, style.copy(cornerRadius = 0.dp, shadow = 0.dp, highlight = Color.Transparent))
        .lightRim(shape, tuned.highlight.alpha, tuned.highlightWidth)
}
