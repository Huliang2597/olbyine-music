package com.olbyine.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role as semanticRole
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icon.Icon as CouiIcon
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon as MiIcon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TopAppBarDefaults
import top.yukonga.miuix.kmp.basic.Text as MiText
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.SinkFeedback

@Composable
internal fun vendorSettings() = miuixStyle() || couiStyle()

@Composable
internal fun VendorGroup(title: String, content: @Composable ColumnScope.() -> Unit) = VendorStyleRoot {
    val background = cardColor()
    if (miuixStyle()) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            if (title.isNotBlank()) {
                SmallTitle(title, Modifier.semantics { heading() }, textColor = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = LocalStyleSpec.current.cardMargin),
                colors = CardDefaults.defaultColors(color = background),
                content = content,
            )
        }
    } else if (LocalOnGlass.current) {
        CouiCardGroup(title, Modifier.background(background), content)
    } else {
        CouiCardGroup(title, Modifier.couiCardGlass(CouiPageDefaults.shape), content)
    }
}

/** 版式照 COUI 库里的 Group。库里的卡片按路径裁剪，一屏几张大卡片，滚动时每帧都要在 CPU 上重画遮罩，所以外框自己画 */
@Composable
private fun CouiCardGroup(title: String, surface: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val top = if (title.isEmpty()) CouiPageDefaults.groupSpacing else CouiPageDefaults.categoryTopSpacing
    Column(Modifier.fillMaxWidth().padding(top = top)) {
        if (title.isNotEmpty()) Row(
            Modifier.padding(horizontal = 32.dp, vertical = 8.dp).heightIn(min = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CouiText(
                text = title, kind = CouiTextKind.GroupTitle, color = CouiPageDefaults.themeColors().summary,
                modifier = Modifier.weight(1f).semantics { heading() }, textAlign = androidx.compose.ui.text.style.TextAlign.Start,
            )
        }
        Column(
            Modifier.padding(horizontal = CouiPageDefaults.horizontalMargin).fillMaxWidth()
                .clip(CouiPageDefaults.shape).then(surface),
            content = content,
        )
    }
}

@Composable
internal fun VendorDivider() = VendorStyleRoot {
    if (miuixStyle()) {
        top.yukonga.miuix.kmp.basic.HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    } else {
        com.itos.coui.layout.Divider()
    }
}

@Composable
internal fun VendorSettingIcon(icon: ImageVector, danger: Boolean) {
    val colors = MaterialTheme.colorScheme
    val vector = styledVector(icon)
    if (miuixStyle()) {
        Box(
            Modifier.size(34.dp).clip(SquircleShape(10.dp)).background(if (danger) colors.error else colors.primary),
            contentAlignment = Alignment.Center,
        ) {
            MiIcon(vector, null, Modifier.size(21.dp), tint = if (danger) colors.onError else colors.onPrimary)
        }
    } else {
        CouiIcon(Modifier.size(24.dp), vector, null, tint = if (danger) colors.error else colors.onSurface)
    }
}

@Composable
internal fun VendorSettingValue(value: String) = VendorStyleRoot {
    val accent = MaterialTheme.colorScheme.primary
    if (miuixStyle()) {
        MiText(text = value, color = accent, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        CouiText(text = value, kind = CouiTextKind.ItemValue, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun VendorNext(value: String? = null) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (value != null) {
            Box(Modifier.weight(1f, fill = false)) { VendorSettingValue(value) }
            Spacer(Modifier.width(6.dp))
        }
        if (miuixStyle()) {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            MiIcon(MiuixIcons.Basic.ArrowRight, null, Modifier.graphicsLayer { scaleX = if (rtl) -1f else 1f }, color)
        } else {
            CouiIcon(Modifier.size(15.dp), Icons.AutoMirrored.Rounded.ArrowForwardIos, null, color)
        }
    }
}

@Composable
internal fun VendorSetting(
    title: String,
    summary: String = "",
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    role: Role? = null,
    highlighted: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
    iconSize: Dp = 24.dp,
    end: (@Composable () -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
) = VendorStyleRoot {
    val colors = MaterialTheme.colorScheme
    val ink = if (highlighted) colors.primary else colors.onSurface
    if (miuixStyle()) {
        BasicComponent(
            modifier = modifier,
            title = title,
            titleColor = BasicComponentDefaults.titleColor(color = ink),
            summary = summary.takeIf { it.isNotBlank() },
            onClick = onClick,
            role = role,
            startAction = icon,
            endActions = if (end != null) { { end() } } else null,
            bottomAction = below,
        )
    } else {
        Column(modifier.fillMaxWidth()) {
            Item(
                modifier = if (role != null) Modifier.semantics { this.semanticRole = role } else Modifier,
                icon = icon,
                iconSize = iconSize,
                onClick = onClick,
                title = { CouiText(text = title, kind = CouiTextKind.ItemTitle, color = ink) },
                summary = if (summary.isBlank()) null else {
                    { CouiText(text = summary, kind = CouiTextKind.ItemSummary, color = colors.onSurfaceVariant) }
                },
                trailing = {
                    if (end != null) {
                        // 给长标题留出空间，右侧的值允许省略。
                        Box(Modifier.widthIn(max = 112.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) { end() }
                    }
                },
            )
            if (below != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp)) { below() }
        }
    }
}

@Composable
internal fun VendorSettingsTitle(title: String) = VendorStyleRoot {
    val modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() }
    val ink = MaterialTheme.colorScheme.onSurface
    if (miuixStyle()) {
        MiText(title, modifier, color = ink, style = MiuixTheme.textStyles.title1)
    } else {
        CouiText(modifier, title, CouiTextKind.HomeTitle, ink, textAlign = androidx.compose.ui.text.style.TextAlign.Start)
    }
}

@Composable
internal fun couiSettingsHeight(home: Boolean): Dp = with(androidx.compose.ui.platform.LocalDensity.current) {
    val textHeight = if (home) 62.sp.toDp() else 42.sp.toDp()
    maxOf(if (home) 132.dp else 108.dp, 64.dp + textHeight)
}

/** 一个标题从展开位置缩到安全区下方。标题、版本号和返回按钮始终在取景层之外。 */
@Composable
private fun CouiSettingsBar(
    title: String,
    scroll: androidx.compose.foundation.ScrollState,
    source: com.itos.coui.backdrop.CouiBackdrop,
    onBack: (() -> Unit)?,
) {
    val home = onBack == null
    val expanded = couiSettingsHeight(home)
    val compact = com.itos.coui.topappbar.CouiTopAppBarDefaults.height
    val density = androidx.compose.ui.platform.LocalDensity.current
    val range = with(density) { (expanded - compact).toPx().coerceAtLeast(1f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val colors = MaterialTheme.colorScheme
    val buttonSource = if (!home && android.os.Build.VERSION.SDK_INT >= 34) rememberCouiBackdrop(parent = source) else null
    val subtitleHeight = if (home) with(density) { 22.sp.toDp() } else 0.dp
    val topInset = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density)
    CouiTopFrost(
        source,
        Modifier.fillMaxWidth().height(with(density) { topInset.toDp() } + compact + 18.dp)
            .couiDockSource(buttonSource).sharedRaster(null, buttonSource != null),
        fade = 38.dp,
        reveal = { (scroll.value / (range * .45f)).coerceIn(0f, 1f) },
    )
    Box(Modifier.fillMaxWidth().statusBarsPadding().height(expanded)) {
        val largeStyle = com.itos.coui.text.rememberCouiTextStyle(CouiTextKind.HomeTitle).copy(fontSize = 32.sp)
        val smallStyle = com.itos.coui.topappbar.CouiTopAppBarDefaults.titleTextStyle()
        val targetScale = with(density) { smallStyle.fontSize.toPx() / largeStyle.fontSize.toPx() }
        Column(
            Modifier.padding(horizontal = 24.dp).semantics { heading() }.graphicsLayer {
                val p = (scroll.value / range).coerceIn(0f, 1f)
                val scale = 1f + (targetScale - 1f) * p
                val start = (expanded - 10.dp).toPx() - size.height
                val end = (compact.toPx() - (size.height - subtitleHeight.toPx()) * targetScale) * .5f
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0f)
                translationX = (if (home) -12.dp else 36.dp).toPx() * p * if (rtl) -1f else 1f
                translationY = start + (end - start) * p
                scaleX = scale
                scaleY = scale
            },
        ) {
            androidx.compose.material3.Text(
                title, style = largeStyle, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (home) Box(Modifier.height(subtitleHeight).graphicsLayer {
                alpha = (1f - scroll.value / (range * .62f)).coerceIn(0f, 1f)
            }, contentAlignment = Alignment.CenterStart) {
                CouiText(
                    text = "Olbyine ${com.olbyine.music.BuildConfig.VERSION_NAME}", kind = CouiTextKind.ItemSummary,
                    color = colors.onSurfaceVariant, maxLines = 1,
                )
            }
        }
        if (onBack != null) {
            val back = Icons.AutoMirrored.Rounded.ArrowBack
            val renderer = if (android.os.Build.VERSION.SDK_INT >= 34) {
                remember { runCatching { com.itos.coui.effect.CouiFloatingRenderer.standalone() }.getOrNull() }
            } else null
            Box(Modifier.padding(start = 12.dp).height(compact), contentAlignment = Alignment.Center) {
                if (android.os.Build.VERSION.SDK_INT >= 34 && buttonSource != null && renderer != null) {
                    com.itos.coui.topappbar.TopAppBarButton(onClick = onBack, backdrop = buttonSource, renderer = renderer) {
                        CouiIcon(Modifier.size(22.dp), styledVector(back), "返回", colors.onSurface)
                    }
                } else GhostIconButton(back, "返回", onBack)
            }
        }
    }
}

/** 只记录滚动内容，保留透明区域供壁纸透出。 */
internal fun Modifier.headerContentSource(source: BackdropSource): Modifier = backdropSource(source).sharedRaster(source)

@Composable
internal fun VendorSettingsBar(
    title: String,
    scroll: androidx.compose.foundation.ScrollState,
    source: com.itos.coui.backdrop.CouiBackdrop?,
    hyperSource: BackdropSource?,
    onBack: (() -> Unit)? = null,
) = VendorStyleRoot {
    if (source != null) return@VendorStyleRoot CouiSettingsBar(title, scroll, source, onBack)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val start = with(density) { (TopAppBarDefaults.CollapsedHeight - 30.dp).toPx() }
    val distance = with(density) { 34.dp.toPx() }
    val collapse = remember(scroll, start, distance) {
        { ((scroll.value - start) / distance).coerceIn(0f, 1f) }
    }
    val frost = remember(collapse) { GlassDynamics(materialAlpha = collapse) }
    // 滚动只改变绘制层的透明度，不随每个像素重新排版设置页。
    val reveal = Modifier.graphicsLayer { alpha = collapse() }
    val back = Icons.AutoMirrored.Rounded.ArrowBack
    Box(Modifier.fillMaxWidth()) {
        if (hyperSource != null) Spacer(
            Modifier.fillMaxWidth().hyperTopFrost(hyperSource, frost).statusBarsPadding()
                .height(TopAppBarDefaults.CollapsedHeight + BarEdge / 2),
        )
        Box(
            Modifier.fillMaxWidth().statusBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .height(TopAppBarDefaults.CollapsedHeight),
            contentAlignment = Alignment.Center,
        ) {
            MiText(
                text = title,
                modifier = reveal.padding(horizontal = if (onBack == null) 18.dp else 64.dp),
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = MiuixTheme.textStyles.title3.fontSize,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
            if (onBack != null) GhostIconButton(
                back, "返回", onBack, Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
            )
        }
    }
}

/** 缩略图保留实际画面，按压和选中语义由对应风格提供。 */
@Composable
internal fun Modifier.settingsPreview(selected: Boolean? = null, onClick: () -> Unit): Modifier {
    if (!vendorSettings()) return clickable(role = if (selected == null) null else Role.RadioButton, onClick = onClick)
    val source = remember { MutableInteractionSource() }
    val feedback = if (couiStyle()) couiButtonFeedback(interactionSource = source) else this
    val indication = if (miuixStyle()) remember { SinkFeedback() } else null
    if (selected == null) return feedback.clickable(source, indication, role = Role.Button, onClick = onClick)
    return feedback.selectable(
        selected = selected, interactionSource = source, indication = indication,
        role = Role.RadioButton, onClick = onClick,
    )
}

@Composable
internal fun VendorSearchCancel(onClick: () -> Unit) = VendorStyleRoot {
    val modifier = Modifier.padding(start = 8.dp)
    if (miuixStyle()) {
        top.yukonga.miuix.kmp.basic.TextButton(
            text = "取消", onClick = onClick, modifier = modifier,
            minWidth = 48.dp, minHeight = 40.dp, insideMargin = PaddingValues(horizontal = 8.dp),
        )
    } else {
        com.itos.coui.button.Button(
            modifier = modifier, onClick = onClick, style = com.itos.coui.button.CouiButtonStyle.Transparent,
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            CouiText(text = "取消", kind = CouiTextKind.Button, color = MaterialTheme.colorScheme.primary)
        }
    }
}
