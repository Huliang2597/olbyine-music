package com.olbyine.music.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity

/**
 * 面板里的列表：往上翻回顶部时多出来的下拉不会顺势把面板拉下来；
 * 但手指按下时列表已经在顶部、直接往下拉，面板照常跟手下拉关闭（拖标题、空白处也一样）。
 */
internal fun Modifier.protectSheetContentScroll(): Modifier = composed {
    val connection = remember { SheetContentScrollConnection() }
    nestedScroll(connection).pointerInput(connection) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            connection.listScrolled = false
        }
    }
}

internal class SheetContentScrollConnection : NestedScrollConnection {
    /** 这一次触摸里列表自己滚动过（说明是在翻列表，不是在拉面板）。 */
    var listScrolled = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) listScrolled = true
        // 惯性滚回顶部的余量、或者这次触摸先翻过列表：都不交给面板
        val keep = source != NestedScrollSource.UserInput || listScrolled
        return if (keep) Offset(0f, available.y.coerceAtLeast(0f)) else Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (listScrolled) Velocity(0f, available.y.coerceAtLeast(0f)) else Velocity.Zero
}
