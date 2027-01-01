/*
 * 滚动判断移植自 Glasmio 0.1.8 的 GlasmioNavigationScrollState（https://github.com/NEORUAA/Glasmio，Apache License 2.0），
 * 已改写：不绑定具体列表，只看嵌套滚动报上来的距离；迷你播放器一起让位。
 */
package com.olbyine.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/** 底栏收成的圆钮，和迷你播放器一样高 */
internal val DockButtonSize = MiniHeight
/** 圆钮和播放条离屏幕边的距离，与迷你播放器平时一致 */
internal val DockButtonMargin = 12.dp
private val DockButtonGap = 8.dp
/** 迷你播放器和底栏之间的空隙，与底栏那一列的间距一致 */
internal val DockRowGap = 6.dp
/** 手指往下翻过这么远，底栏就收起来 */
private val MinimizeDistance = 64.dp

/**
 * 往下翻时把底栏收成左下角的圆钮，迷你播放器落到同一行；翻回顶部、点圆钮或换页时展开。
 * 进度只在测量、摆放和绘制时读取，滚动和形变都不引起重组。
 */
@Stable
internal class DockMinimizeState {
    /** 收起还是展开，只在真正翻转时变 */
    var compact by mutableStateOf(false)
        private set
    /** 0 展开，1 收起；带一点回弹，会略微越过两端 */
    val progress = Animatable(0f)
    /** 还没收起、正在往下翻时，底栏先缩小一点点作提示 */
    val hint = Animatable(0f)
    val progressState = progress.asState()

    /** 收起时迷你播放器要下移多少，也就是它和底栏两行的中心距离 */
    var drop by mutableStateOf(0.dp)
        internal set

    private var travelled by mutableFloatStateOf(0f)
    private var tracking = false
    private var coasting = false
    private var counting = false
    private var enabled = false
    private var distancePx = 1f

    internal fun bind(enabled: Boolean, distancePx: Float, drop: Dp) {
        this.distancePx = distancePx.coerceAtLeast(1f)
        this.drop = drop
        if (this.enabled == enabled) return
        this.enabled = enabled
        if (!enabled) expand()
    }

    fun expand() = settle(false)

    private fun settle(compact: Boolean) {
        travelled = 0f
        counting = false
        this.compact = compact
    }

    /** 只旁观，不吃掉任何滚动距离 */
    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (enabled && available.y != 0f && source == NestedScrollSource.UserInput && !tracking) {
                tracking = true
                coasting = false
                counting = true
                travelled = 0f
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (!enabled || !(source == NestedScrollSource.UserInput || coasting)) return Offset.Zero
            if (available.y > 0f) {
                // 已经到顶还在往下拉
                if (compact || travelled > 0f) settle(false)
            } else if (counting && !compact && consumed.y != 0f) {
                travelled = (travelled - consumed.y).coerceIn(0f, distancePx)
                if (travelled >= distancePx) settle(true)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            tracking = false
            coasting = available.y != 0f
            if (!coasting) finish()
            return Velocity.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // 惯性还没停就又按了下去时，这里是上一次滑动的收尾，不能动新的这次
            if (!tracking) finish()
            return Velocity.Zero
        }
    }

    private fun finish() {
        coasting = false
        counting = false
        travelled = 0f
    }

    internal suspend fun run(reduceMotion: Boolean) = snapshotFlow { compact }.collectLatest { compact ->
        val target = if (compact) 1f else 0f
        if (reduceMotion) progress.snapTo(target) else progress.animateTo(target, dockSpring(.3f))
    }

    internal suspend fun runHint(reduceMotion: Boolean) {
        if (reduceMotion) hint.snapTo(0f) else snapshotFlow { travelled / distancePx }.collectLatest { target ->
            hint.animateTo(target, dockSpring(when {
                target == 0f -> .3f
                tracking -> .1f
                else -> .5f
            }))
        }
    }

    /** 圆钮占掉的那一截宽度 */
    internal fun Density.reserved(): Float = (DockButtonSize + DockButtonGap).toPx() * progress.value
}

private fun dockSpring(response: Float) = spring(
    dampingRatio = .8f,
    stiffness = (2.0 * PI / response).let { it * it }.toFloat(),
    visibilityThreshold = .0001f,
)

@Composable
internal fun rememberDockMinimize(enabled: Boolean, barHeight: Dp): DockMinimizeState {
    val state = remember { DockMinimizeState() }
    val reduce = LocalReduceMotion.current
    val distance = with(LocalDensity.current) { MinimizeDistance.toPx() }
    SideEffect { state.bind(enabled, distance, MiniHeight + DockRowGap + (barHeight - MiniHeight) / 2) }
    LaunchedEffect(state, reduce) { state.run(reduce) }
    LaunchedEffect(state, reduce) { state.runHint(reduce) }
    return state
}

/** 收起时整条让出左边的圆钮，落到底栏那一行；[share] 为 0 时保持原位（子页面盖上来以后迷你播放器自己占一行） */
internal fun Modifier.besideDockButton(state: DockMinimizeState, share: () -> Float): Modifier = layout { measurable, constraints ->
    val amount = share()
    val start = (with(state) { reserved() } * amount).roundToInt()
    val width = (constraints.maxWidth - start).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) {
        placeable.place(start, (state.drop.toPx() * state.progress.value * amount).roundToInt())
    }
}

/** 底栏平时居中，收起时移到左下角 */
internal fun Modifier.dockButtonPlace(state: DockMinimizeState): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0))
    layout(constraints.maxWidth, placeable.height) {
        val centered = (constraints.maxWidth - placeable.width) / 2f
        placeable.place((centered + (DockButtonMargin.toPx() - centered) * state.progress.value).roundToInt(), 0)
    }
}

internal fun Modifier.dockScrollHint(state: DockMinimizeState): Modifier = graphicsLayer {
    val scale = state.hintScale()
    scaleX = scale
    scaleY = scale
}

internal fun DockMinimizeState.hintScale() = 1f - .05f * hint.value
