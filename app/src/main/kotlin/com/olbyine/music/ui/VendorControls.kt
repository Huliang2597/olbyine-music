package com.olbyine.music.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.rememberCouiTextStyle
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import top.yukonga.miuix.kmp.basic.TopAppBar

// 在页面根部建一次主题。播放页、深色面板单独换色时再按当前色板提供。
internal val LocalMiuixScheme = compositionLocalOf<androidx.compose.material3.ColorScheme?> { null }
internal val LocalCouiScheme = compositionLocalOf<androidx.compose.material3.ColorScheme?> { null }

@Composable
internal fun VendorStyleRoot(content: @Composable () -> Unit) {
    when {
        miuixStyle() -> MiuixScope(content = content)
        couiStyle() -> CouiScope(content)
        else -> content()
    }
}

// COUI 的回弹只处理纵向输入。横向翻页、歌词手势和拖动面板保留各自的处理。
@Composable
private fun useCouiScroll(): Boolean {
    if (!couiStyle() || LocalReduceMotion.current) return false
    val refresh = LocalView.current.display?.refreshRate ?: return false
    return refresh.isFinite() && refresh > 0f
}

@Composable
internal fun pageOverscroll(): androidx.compose.foundation.OverscrollEffect? = when {
    useCouiScroll() -> rememberCouiOverscrollEffect(hapticFeedbackEnabled = false)
    useIosScroll() -> androidx.compose.runtime.remember { IosOverscrollEffect() }
    else -> rememberOverscrollEffect()
}

/** iOS 玻璃下列表拉过头是回弹，不是安卓的拉伸 */
@Composable
private fun useIosScroll(): Boolean = LocalGlasmio.current && !LocalReduceMotion.current

@Composable
internal fun Modifier.pageVerticalScroll(state: ScrollState): Modifier =
    if (LocalRehearsing.current) verticalScroll(state, enabled = false)
    else if (useCouiScroll()) couiVerticalScroll(state, overscrollEffect = rememberCouiOverscrollEffect(hapticFeedbackEnabled = false))
    else if (useIosScroll()) verticalScroll(state, overscrollEffect = pageOverscroll())
    else verticalScroll(state)

@Composable
internal fun VendorHeader(
    title: String,
    subtitle: String?,
    insetStatusBar: Boolean,
    navigation: (@Composable () -> Unit)? = null,
    hasFrost: Boolean = false,
    actions: @Composable RowScope.() -> Unit,
) {
    val modifier = if (insetStatusBar) Modifier.statusBarsPadding() else Modifier
    if (miuixStyle()) {
        TopAppBar(
            title = title, subtitle = subtitle.orEmpty(), color = Color.Transparent,
            modifier = modifier, defaultWindowInsetsPadding = false,
            navigationIcon = { navigation?.invoke() }, actions = actions,
        )
    } else {
        // 浮在列表上的标题由页面提供完整取景；普通页只采样壁纸，不采样标题自身。
        Box(Modifier.fillMaxWidth()) {
            val wallpaper = LocalCouiWallpaper.current
            if (!hasFrost && wallpaper != null) CouiTopFrost(wallpaper, Modifier.matchParentSize())
            // 流媒体首页没有返回键，标题与来源按钮共用一行。长来源名先让标题自适应。
            if (navigation == null && subtitle.isNullOrBlank()) {
                Row(
                    modifier.fillMaxWidth().padding(start = OlbyineTokens.Spacing.page, end = 16.dp, top = 10.dp, bottom = 2.dp)
                        .heightIn(min = CouiTopAppBarDefaults.height),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BasicText(
                        title, Modifier.weight(1f).semantics { heading() },
                        style = rememberCouiTextStyle(CouiTextKind.HomeTitle).copy(color = MaterialTheme.colorScheme.onSurface),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 32.sp, stepSize = 1.sp),
                    )
                    actions()
                }
                return@Box
            }
            Column(modifier.fillMaxWidth().heightIn(min = if (subtitle.isNullOrBlank()) 108.dp else 132.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = CouiTopAppBarDefaults.height),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    navigation?.invoke()
                    Spacer(Modifier.weight(1f))
                    actions()
                }
                Column(Modifier.padding(horizontal = 24.dp, vertical = 6.dp).semantics { heading() }) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
                        style = rememberCouiTextStyle(CouiTextKind.HomeTitle).copy(fontSize = 32.sp))
                    if (!subtitle.isNullOrBlank()) {
                        com.itos.coui.text.Text(text = subtitle, kind = CouiTextKind.ItemSummary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** 单独一枚的筛选、来源或操作标签。COUI Chip 默认吞掉拖动，这里让父列表接管。 */
@Composable
internal fun VendorChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    subtle: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hyper = miuixStyle()
    val chip = if (hyper) null else CouiChipDefaults.colors()
    val fill by animateColorAsState(when {
        selected && !subtle -> colors.primary
        selected -> colors.primary.copy(alpha = .16f)
        else -> chip?.container ?: colors.onSurface.copy(alpha = .08f)
    }, label = "vendor-chip-fill")
    val ink by animateColorAsState(when {
        selected && !subtle -> colors.onPrimary
        selected -> colors.primary
        else -> chip?.content ?: colors.onSurface
    }.let { if (enabled) it else it.copy(alpha = .38f) }, label = "vendor-chip-ink")
    val control = modifier.semantics { this.selected = selected }
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            StyledIcon(icon, null, Modifier.size(16.dp), tint = ink)
            Spacer(Modifier.width(5.dp))
        }
        Text(label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (hyper) MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
                    else CouiChipDefaults.textStyle())
    }
    if (hyper) {
        MiuixPressable(onClick, control, 34.dp, fill, enabled, 13.dp, haptic = false, content = content)
    } else {
        val interaction = remember { MutableInteractionSource() }
        Row(
            control.heightIn(min = 32.dp).clip(CouiCapsuleShape).background(fill)
                .couiButtonFeedback(colors.background.luminance() < .5f, interaction, enabled)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                    onClick()
                }.padding(horizontal = 13.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** 播放控制的点击和长按由上层管理，保留按下缩放及原有图标切换动画。 */
@Composable
internal fun VendorPlayerButton(
    label: String,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = Color.Transparent,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed = rememberPressProgress(source)
    val base = modifier.size(size).semantics { contentDescription = label }.graphicsLayer {
        scaleX = 1f - .1f * pressed.value
        scaleY = scaleX
    }
    if (miuixStyle()) MiuixScope {
        top.yukonga.miuix.kmp.basic.Button(
            modifier = base, onClick = onClick, enabled = enabled, interactionSource = source,
            minWidth = size, minHeight = size, cornerRadius = size / 2, insideMargin = PaddingValues(0.dp),
            colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.buttonColors(color = fill, disabledColor = fill),
        ) { content() }
    } else {
        ScrollFriendlyButton(onClick, base, fill, enabled, PaddingValues(0.dp), fill.alpha > .5f, source) { content() }
    }
}

@Composable
internal fun VendorToolbar(modifier: Modifier, content: @Composable () -> Unit) {
    if (miuixStyle()) {
        top.yukonga.miuix.kmp.basic.FloatingToolbar(modifier = modifier, outSidePadding = PaddingValues(0.dp),
            cornerRadius = 24.dp, content = content)
    } else {
        val shape = com.itos.coui.layout.CouiPageDefaults.shape
        androidx.compose.foundation.layout.Box(modifier.shadow(8.dp, shape, clip = false).clip(shape)
            .background(com.itos.coui.layout.CouiPageDefaults.themeColors().card)) { content() }
    }
}
