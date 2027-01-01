package com.olbyine.music.playback

/**
 * 线控中键的连击：一下播放/暂停，两下下一首，三下上一首。
 * media3 自带的只认到两下，第三下会被当成新的一次播放/暂停。
 */
internal class HeadsetClicks(
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val onClicks: (Int) -> Unit,
) {
    private var count = 0
    private val settle = Runnable(::finish)

    fun press() {
        cancel(settle)
        count++
        if (count >= MAX) finish() else schedule(settle, WINDOW_MS)
    }

    /** 长按或按了别的键：已经按下的先算数，不再等 */
    fun flush() {
        cancel(settle)
        finish()
    }

    fun clear() {
        cancel(settle)
        count = 0
    }

    private fun finish() {
        val clicks = count
        count = 0
        if (clicks > 0) onClicks(clicks)
    }

    companion object {
        const val MAX = 3
        /** 系统的双击间隔是 300 毫秒，连按三下容易超，稍微放宽 */
        const val WINDOW_MS = 350L
    }
}
