package com.olbyine.music.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.HapticArea
import kotlinx.coroutines.launch

/** 歌曲列表，右下角带「定位到正在播放的歌曲」。[itemIndex] 是那首歌排在列表第几项（算上前面的标题、按钮），不在这个列表里给 -1 */
@Composable
internal fun LocatableList(state: LazyListState, itemIndex: Int, bottomPadding: Dp, modifier: Modifier = Modifier.fillMaxSize(), enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(modifier) {
        content()
        LocateCurrentButton(state, itemIndex, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomPadding + 14.dp), enabled)
    }
}

/** 盖在主页面上的页面（网易云歌单、歌手等）底部被迷你播放条或手势条占掉的高度 */
@Composable
internal fun overlayBottomInset(): Dp {
    val mini = LocalOverlayMiniInset.current
    return if (mini > 0.dp) mini else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

/** 正在播放的歌在列表第几项；不在这个列表里返回 -1 */
@Composable
internal fun LocateCurrentButton(state: LazyListState, itemIndex: Int, modifier: Modifier = Modifier, enabled: Boolean = true, fabSource: com.itos.coui.backdrop.CouiBackdrop? = null) {
    val target by rememberUpdatedState(itemIndex)
    val away by remember(state) {
        derivedStateOf { target >= 0 && state.layoutInfo.visibleItemsInfo.let { rows -> rows.isNotEmpty() && rows.none { it.index == target } } }
    }
    val scope = rememberCoroutineScope()
    JumpButton(enabled && away, modifier, fabSource) {
        scope.launch {
            // 停在屏幕上方三分之一处，前后几首都看得到，方便挪位置
            state.animateScrollToItem(target.coerceAtLeast(0), -(state.layoutInfo.viewportSize.height / 3))
        }
    }
}

@Composable
internal fun LocateCurrentButton(state: LazyGridState, itemIndex: Int, modifier: Modifier = Modifier, enabled: Boolean = true, fabSource: com.itos.coui.backdrop.CouiBackdrop? = null) {
    val target by rememberUpdatedState(itemIndex)
    val away by remember(state) {
        derivedStateOf { target >= 0 && state.layoutInfo.visibleItemsInfo.let { rows -> rows.isNotEmpty() && rows.none { it.index == target } } }
    }
    val scope = rememberCoroutineScope()
    JumpButton(enabled && away, modifier, fabSource) {
        scope.launch { state.animateScrollToItem(target.coerceAtLeast(0), -(state.layoutInfo.viewportSize.height / 3)) }
    }
}

@Composable
private fun JumpButton(visible: Boolean, modifier: Modifier, fabSource: com.itos.coui.backdrop.CouiBackdrop?, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = .8f),
        exit = fadeOut() + scaleOut(targetScale = .8f),
        modifier = modifier,
    ) {
        val click = { haptics.light(HapticArea.GESTURES); onClick() }
        val colors = MaterialTheme.colorScheme
        val renderer = if (android.os.Build.VERSION.SDK_INT >= 34 && fabSource != null && couiStyle())
            remember { runCatching { com.itos.coui.effect.CouiFloatingRenderer.standalone() }.getOrNull() }
        else null
        val glyph: @Composable () -> Unit = {
            StyledIcon(Icons.Rounded.MyLocation, "定位到正在播放的歌曲", Modifier.size(22.dp), tint = colors.onPrimary)
        }
        if (miuixStyle()) MiuixScope {
            top.yukonga.miuix.kmp.basic.FloatingActionButton(
                onClick = click, modifier = Modifier.size(48.dp), minWidth = 48.dp, minHeight = 48.dp, content = glyph,
            )
        } else if (android.os.Build.VERSION.SDK_INT >= 34 && renderer != null && fabSource != null) {
            com.itos.coui.floatingactionbutton.Fab(
                modifier = Modifier.size(48.dp), backdrop = fabSource, renderer = renderer, onClick = click, content = glyph,
            )
        } else if (couiStyle()) {
            VendorPlayerButton("定位到正在播放的歌曲", 48.dp, click, fill = colors.primary, content = glyph)
        } else Box(
            Modifier.size(44.dp).glassPlate(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .92f), shape = CircleShape)
                .clickable { haptics.light(HapticArea.GESTURES); onClick() },
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(Icons.Rounded.MyLocation, "定位到正在播放的歌曲", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}
