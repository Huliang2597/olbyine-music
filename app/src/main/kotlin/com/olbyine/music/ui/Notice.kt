package com.olbyine.music.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import io.github.neoruaa.glasmio.ui.GlasmioToastHost
import io.github.neoruaa.glasmio.ui.GlasmioToastHostState

private class NoticeHost(val view: View, val state: GlasmioToastHostState)

private val noticeHosts = ArrayList<NoticeHost>()

/** 能在当前窗口顶部落下横幅就落下，返回有没有显示出来 */
private fun banner(text: String, millis: Long): Boolean {
    if (Looper.myLooper() !== Looper.getMainLooper()) return false
    val host = noticeHosts.lastOrNull { it.view.hasWindowFocus() } ?: return false
    host.state.show(title = text, durationMillis = millis)
    return true
}

/**
 * 轻提示，全软件都走这里。iOS 风格在屏幕顶部落下一条横幅；
 * 其它风格，或者上面正盖着弹窗、面板时（横幅会被挡住），用系统自带的提示。
 */
internal fun notice(context: Context, text: String, long: Boolean = false) {
    if (banner(text, if (long) 4_000L else 2_400L)) return
    Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

/** 只在能用横幅时显示，返回 false 就由调用的地方自己想办法 */
internal fun bannerNotice(text: String): Boolean = banner(text, 2_800L)

/** 放在整个窗口的最上面 */
@Composable
internal fun NoticeStage() {
    if (!LocalGlasmio.current) return
    val view = LocalView.current
    val state = remember { GlasmioToastHostState() }
    DisposableEffect(view, state) {
        val host = NoticeHost(view, state)
        noticeHosts += host
        onDispose { noticeHosts -= host }
    }
    GlasmioScope { GlasmioToastHost(state, Modifier) }
}
