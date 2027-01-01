package com.olbyine.music.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.neoruaa.glasmio.glass.render.backdrops.RoutedBackdrop

/**
 * 底栏、迷你播放条、底部渐进模糊的取景。
 *
 * 它们原来都读整页：整页里的顶栏又各自读一遍列表，系统每帧要按引用次数把页面从头走一遍，
 * 流媒体首页就是二十来遍，搜索页六十来遍，界面线程全耗在等这一步。顶栏盖不到屏幕底部，
 * 页面停稳之后底栏下面只有「背景 + 列表」，直接读这两层，画面一个像素都不变。
 * 切页、打开子页面的过程中照旧读整页。
 */
@Stable
internal class BarSources(private val page: BackdropSource, private val wallpaper: BackdropSource) {
    val source = BackdropSource().also { bar ->
        bar.route = listOf(page)
        bar.routed = page.glasmio?.let { RoutedBackdrop(listOf(it)) }
    }

    private class Offer(val from: BackdropSource, val depth: Int)

    private val offers = ArrayList<Offer>()

    fun offer(from: BackdropSource, depth: Int): () -> Unit {
        val offer = Offer(from, depth)
        offers += offer
        update()
        return {
            offers -= offer
            update()
        }
    }

    private fun update() {
        val top = offers.maxByOrNull { it.depth }?.from
        val next = if (top == null) listOf(page) else listOf(wallpaper, top)
        if (next == source.route) return
        source.route = next
        source.routed?.route(next.mapNotNull { it.glasmio })
    }
}

internal val LocalBarSources = staticCompositionLocalOf<BarSources?> { null }

/** 当前页面停稳了，上面也没有别的页面盖着 */
internal val LocalPageSettled = compositionLocalOf { false }

/** [AnimatedVisibilityScope] 里的内容就是最终要显示的那一份，而且切换动画已经放完 */
@Composable
internal fun AnimatedVisibilityScope.settled(): Boolean =
    transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible

/** 告诉底栏：屏幕底部现在只有 [source] 这一层。页面套页面时，[depth] 大的算数 */
@Composable
internal fun OfferBarSource(source: BackdropSource?, depth: Int) {
    val bars = LocalBarSources.current ?: return
    val settled = LocalPageSettled.current
    DisposableEffect(bars, source, depth, settled) {
        val withdraw = if (source != null && settled) bars.offer(source, depth) else null
        onDispose { withdraw?.invoke() }
    }
}

@Composable
internal fun rememberBarSources(page: BackdropSource, wallpaper: BackdropSource): BarSources =
    remember(page, wallpaper) { BarSources(page, wallpaper) }
