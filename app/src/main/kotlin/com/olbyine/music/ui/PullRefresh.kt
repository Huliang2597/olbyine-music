// Copyright 2026 NEORUAA. Apache-2.0. Adapted by Olbyine from glasmio-scaffold 0.1.8
// (GlasmioPullToRefreshBox.kt): the ring also waits for loads that report back a frame later.

package com.olbyine.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.ui.ProgressRingGlyph
import io.github.neoruaa.glasmio.ui.ProgressRingSpin
import io.github.neoruaa.glasmio.ui.spinRefreshRing
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private val RefreshReveal = 56.dp
private val RefreshRingSize = 26.dp

/**
 * 下拉刷新，只在 iOS 玻璃下有；其他风格原样显示 [content]。
 * [busy] 是页面自己的加载状态，只有下拉触发的那次才转圈；[top] 是浮在列表上的顶栏高度，圈出现在它下面。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PullRefresh(busy: Boolean, onRefresh: () -> Unit, top: Dp = 0.dp, enabled: Boolean = true, content: @Composable () -> Unit) {
    // 面板里往下拉是收起面板，不抢这个手势
    if (!LocalGlasmio.current || LocalOnGlass.current) {
        content()
        return
    }
    val state = rememberPullToRefreshState()
    val motion = remember { RefreshMotion() }
    val density = LocalDensity.current.density
    val loading by rememberUpdatedState(busy)
    val refresh by rememberUpdatedState(onRefresh)
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled) {
        if (!pulled) return@LaunchedEffect
        // 加载状态要过一两帧才变；很快就好的也让圈转够半秒，不然一闪就没了
        withTimeoutOrNull(400) { snapshotFlow { loading }.first { it } }
        coroutineScope {
            launch { delay(500) }
            snapshotFlow { loading }.first { !it }
        }
        pulled = false
    }
    val releaseObserver = remember(motion, density) {
        object : NestedScrollConnection {
            override suspend fun onPreFling(available: Velocity): Velocity {
                // 松手越快，圈弹出来越急（UIKit 按每毫秒多少点算）
                val pointsPerMillis = abs(available.y) / (density * 1000f)
                motion.releaseStiffness = (pointsPerMillis * 48.333333f).coerceIn(5f, 150f)
                return Velocity.Zero
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .nestedScroll(releaseObserver)
            .pullToRefresh(
                isRefreshing = pulled,
                state = state,
                enabled = enabled && !pulled,
                threshold = RefreshReveal,
                onRefresh = {
                    motion.pendingPopStiffness.floatValue = motion.releaseStiffness
                    pulled = true
                    refresh()
                },
            ),
    ) {
        Box(
            Modifier.graphicsLayer {
                translationY = state.distanceFraction.coerceAtLeast(0f) * RefreshReveal.roundToPx()
            },
        ) { content() }
        Box(Modifier.matchParentSize().padding(top = top).clipToBounds()) {
            RefreshRing(state, pulled, motion, Modifier.align(Alignment.TopCenter))
        }
    }
}

private class RefreshMotion {
    var releaseStiffness = 5f
    val pendingPopStiffness = mutableFloatStateOf(0f)
    val spin = ProgressRingSpin()
    val exit = Animatable(0f)
    val active = mutableStateOf(false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefreshRing(state: PullToRefreshState, refreshing: Boolean, motion: RefreshMotion, modifier: Modifier) {
    val releaseStiffness = motion.pendingPopStiffness.floatValue
    if (releaseStiffness > 0f) SideEffect { motion.pendingPopStiffness.floatValue = 0f }
    LaunchedEffect(state, refreshing, motion) {
        if (refreshing) {
            motion.exit.snapTo(0f)
            motion.active.value = true
            spinRefreshRing(motion.spin, releaseStiffness, coroutineContext[MotionDurationScale])
        } else if (motion.active.value) {
            coroutineScope {
                val exitAnimation = launch(start = CoroutineStart.UNDISPATCHED) {
                    motion.exit.animateTo(1f, tween(durationMillis = 300, easing = EaseInOut))
                }
                snapshotFlow { state.distanceFraction <= 0f }.first { it }
                exitAnimation.cancel()
            }
            motion.active.value = false
        }
    }
    Box(
        modifier
            .size(RefreshRingSize)
            .graphicsLayer {
                val reveal = state.distanceFraction.coerceAtLeast(0f) * RefreshReveal.roundToPx()
                translationY = (reveal - size.height) / 2f
                alpha = if (motion.active.value) {
                    (1f - motion.exit.value) * (reveal / size.height).coerceIn(0f, 1f)
                } else {
                    EaseInOut.transform((reveal / RefreshReveal.roundToPx()).coerceIn(0f, 1f))
                }
                val exitScale = if (motion.active.value) 1f - 0.999f * motion.exit.value else 1f
                scaleX = exitScale
                scaleY = exitScale
            }
            .then(if (refreshing) Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate } else Modifier),
    ) {
        ProgressRingGlyph(
            spin = motion.spin,
            size = RefreshRingSize,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            pullFraction = { if (motion.active.value) null else state.distanceFraction },
            exitFraction = { motion.exit.value },
        )
    }
}
