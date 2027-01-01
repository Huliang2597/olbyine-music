package com.olbyine.music.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.glass.GlasmioHeaderOverscroll
import io.github.neoruaa.glasmio.glass.GlasmioTopBarBackground
import io.github.neoruaa.glasmio.glass.GlasmioTopBarEffect
import io.github.neoruaa.glasmio.glass.LocalGlasmioHeaderOverscroll
import io.github.neoruaa.glasmio.glass.LocalGlasmioTopBarEffect
import io.github.neoruaa.glasmio.glass.rememberGlasmioHeaderReveal

/** 设置里的「顶栏效果」选了滚动边缘 */
internal val LocalScrollEdgeBar = staticCompositionLocalOf { false }

/** 顶栏后面用滚动边缘，而不是原来的渐进模糊。要 iOS 风格的新版玻璃 */
@Composable
internal fun scrollEdgeBar(): Boolean = LocalGlasmio.current && LocalScrollEdgeBar.current

/**
 * iOS 27 的滚动边缘：内容滚到顶栏后面时蒙上一层薄薄的模糊，到栏的下沿为止，压一条细线。
 * 内容没滚到后面时不取样，也就没有开销。
 *
 * [height] 是顶栏从屏幕顶端到下沿的高度，[top] 是里面状态栏那一段；[shift] 是顶栏收起时往上挪的像素。
 */
@Composable
internal fun ScrollEdge(
    source: BackdropSource,
    height: Dp,
    top: Dp,
    progress: () -> Float,
    shift: () -> Float = { 0f },
) {
    source.fallThrough(LocalContentGlass.current)
    val backdrop = source.inThisWindow() ?: return
    val active by remember(progress) { derivedStateOf { progress() > .002f } }
    GlasmioScope {
        androidx.compose.runtime.CompositionLocalProvider(LocalGlasmioTopBarEffect provides GlasmioTopBarEffect.UIKit) {
            GlasmioTopBarBackground(
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth().height(height).graphicsLayer { translationY = shift() },
                active = active,
                progress = progress,
                headerTop = top,
                backgroundColor = MaterialTheme.colorScheme.background,
            )
        }
    }
}

/** 让 [content] 里的列表把回弹告诉顶栏 */
@Composable
internal fun BounceUnder(bounce: GlasmioHeaderOverscroll, content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalGlasmioHeaderOverscroll provides bounce, content = content)

/** 记着列表有没有滚到顶栏后面。[connection] 挂在列表外面 */
@Stable
internal class UnderHeader(internal var key: String, scrolled: Float) {
    internal var offset by mutableFloatStateOf(scrolled)
    /** 列表往上拉过头时也会钻到顶栏后面 */
    val bounce = GlasmioHeaderOverscroll()
    val covered by derivedStateOf { offset > 4f || bounce.visible }

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // 到顶还有多余的下拉，说明已经在最上面
            offset = if (available.y > 0f) 0f else (offset - consumed.y).coerceAtLeast(0f)
            return Offset.Zero
        }
    }
}

/** [page] 换了就当成新的一页，从顶部算起；转屏、从子页面返回时接着上次的位置 */
@Composable
internal fun rememberUnderHeader(page: String): UnderHeader {
    val state = rememberSaveable(saver = listSaver({ listOf(it.key, it.offset) }, { UnderHeader(it[0] as String, it[1] as Float) })) {
        UnderHeader(page, 0f)
    }
    SideEffect {
        if (state.key != page) {
            state.key = page
            state.offset = 0f
        }
    }
    return state
}

/** 顶栏效果的显隐：滚到后面时浮现，回到顶部时淡掉 */
@Composable
internal fun rememberHeaderReveal(covered: Boolean): () -> Float {
    val reveal = rememberGlasmioHeaderReveal(covered)
    return remember(reveal) { { reveal.value } }
}
