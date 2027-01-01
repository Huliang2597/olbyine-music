package com.olbyine.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.rememberCouiTextStyle
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 折叠位移仍由音乐库负责，顶部安全区也由外层统一留出。 */
@Composable
internal fun LibraryTitleBar(
    subtitle: String,
    openMenu: () -> Unit,
    actions: @Composable () -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val category: @Composable () -> Unit = {
        Row(
            Modifier.clip(chipShape(CircleShape, 14.dp)).clickable(onClick = openMenu).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = secondary,
                style = when {
                    miuixStyle() -> MiuixTheme.textStyles.body2
                    couiStyle() -> rememberCouiTextStyle(CouiTextKind.ItemSummary)
                    else -> MaterialTheme.typography.bodyMedium
                },
            )
            StyledIcon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp), tint = secondary)
        }
    }
    when {
        miuixStyle() -> SmallTopAppBar(
            title = "音乐库",
            color = Color.Transparent,
            modifier = Modifier.consumeWindowInsets(WindowInsets.systemBars.only(WindowInsetsSides.Top)),
            defaultWindowInsetsPadding = false,
            actions = { actions() },
            titlePadding = 18.dp,
            actionIconPadding = 14.dp,
            bottomContent = { Box(Modifier.padding(start = 18.dp)) { category() } },
        )
        couiStyle() -> Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                .heightIn(min = CouiTopAppBarDefaults.height),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                Text("音乐库", style = CouiTopAppBarDefaults.titleTextStyle(), color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                category()
            }
            actions()
        }
        else -> Row(
            Modifier.fillMaxWidth().padding(start = OlbyineTokens.Spacing.page, end = 14.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("音乐库", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                category()
            }
            actions()
        }
    }
}

@Composable
internal fun LibrarySelectionBar(content: @Composable RowScope.() -> Unit) {
    when {
        miuixStyle() -> FloatingToolbar(outSidePadding = PaddingValues(12.dp, 8.dp), cornerRadius = 24.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, content = content)
        }
        couiStyle() -> {
            Row(Modifier.fillMaxWidth().padding(10.dp).clip(CouiPageDefaults.shape)
                .background(CouiPageDefaults.themeColors().card.copy(alpha = .48f)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
        else -> Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** 图片、长按菜单、拖动手柄及多选动画共用一份内容，点击由调用方独占，避免两次响应。 */
@Composable
internal fun LibraryListRow(
    modifier: Modifier,
    padding: PaddingValues,
    content: @Composable RowScope.() -> Unit,
) {
    when {
        miuixStyle() -> BasicComponent(modifier = modifier, insideMargin = padding) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
        }
        couiStyle() -> Item(modifier = modifier, contentPadding = padding) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
        }
        else -> Row(modifier.padding(padding), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
internal fun libraryTitleStyle() = when {
    miuixStyle() -> MiuixTheme.textStyles.main
    couiStyle() -> rememberCouiTextStyle(CouiTextKind.ItemTitle)
    else -> MaterialTheme.typography.titleSmall
}

@Composable
internal fun librarySummaryStyle() = when {
    miuixStyle() -> MiuixTheme.textStyles.footnote1
    couiStyle() -> rememberCouiTextStyle(CouiTextKind.ItemSummary)
    else -> MaterialTheme.typography.bodySmall
}

@Composable
internal fun LibraryCard(
    modifier: Modifier,
    fill: Color = Color.Transparent,
    inset: Dp = 6.dp,
    corner: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    when {
        miuixStyle() -> Card(
            modifier = modifier, cornerRadius = corner, insideMargin = PaddingValues(inset),
            colors = CardDefaults.defaultColors(color = fill.compositeOver(MiuixTheme.colorScheme.surfaceContainer)),
            content = content,
        )
        couiStyle() -> Column(modifier.couiCardGlass(softCorner(corner), fill)
            .padding(inset), content = content)
        else -> Column(modifier.background(fill).padding(inset), content = content)
    }
}

/** 整块卡片的外形和底色：澎湃 OS 用 miuix 的卡片色，ColorOS 用 COUI 的卡片材质，其他风格照旧 */
@Composable
internal fun Modifier.cardSurface(corner: Dp, fallback: Color): Modifier {
    val shape = softCorner(corner)
    return clip(shape).then(
        when {
            miuixStyle() -> Modifier.background(MiuixTheme.colorScheme.surfaceContainer)
            couiStyle() -> Modifier.couiCardGlass(shape)
            else -> Modifier.background(fallback)
        },
    )
}

/** 标题的字重：澎湃 OS 和 ColorOS 的标题比 iOS 轻一档 */
@Composable
internal fun titleWeight(own: FontWeight): FontWeight = when {
    LocalStyleSpec.current.legacy -> own
    miuixStyle() -> FontWeight.Medium
    couiStyle() -> if (own == FontWeight.SemiBold) FontWeight(550) else FontWeight.SemiBold
    else -> own
}
