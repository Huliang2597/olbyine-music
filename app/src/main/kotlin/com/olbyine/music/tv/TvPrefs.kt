package com.olbyine.music.tv

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 电视专属的设置：和手机分开存，默认值按电视的观看距离和芯片性能来定。 */
data class TvPrefs(
    /** 歌词字号（sp）。 */
    val lyricSize: Int = 36,
    /** 前后句模糊：好看但费显卡，弱一些的电视可以关掉。 */
    val lyricBlur: Boolean = true,
    /** 逐字扫光；关掉后整句一起亮。 */
    val wordByWord: Boolean = true,
    /** 歌词整体提前（负）或延后（正），毫秒。 */
    val lyricOffsetMs: Long = 0L,
    /** 当前句在歌词区里的高度位置（0 顶部，1 底部）。 */
    val lyricAlign: Float = .34f,
    /** 播放页背景：流动 / 静止。 */
    val flowingBackdrop: Boolean = true,
    /** 播放页控制条闲置多少秒后下沉；0 表示不自动下沉。 */
    val controlsHideSec: Int = 5,
    /** 点歌后直接进入播放页。 */
    val openPlayerOnPlay: Boolean = true,
    /** 播放时保持屏幕常亮。 */
    val keepScreenOn: Boolean = true,
    /** 打开应用时显示的页面：home / library / netease。 */
    val startTab: String = "home",
) {
    companion object {
        val LYRIC_SIZES = listOf(30 to "小", 36 to "中", 42 to "大", 48 to "特大")
        val HIDE_OPTIONS = listOf(3 to "3 秒", 5 to "5 秒", 10 to "10 秒", 0 to "不自动下沉")
        val ALIGN_OPTIONS = listOf(.26f to "偏上", .34f to "中间偏上", .44f to "居中")
        val START_TABS = listOf("home" to "首页", "library" to "资料库", "netease" to "网易云")
    }
}

internal class TvPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("tv_prefs", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<TvPrefs> = _state

    private fun read(): TvPrefs {
        val d = TvPrefs()
        return TvPrefs(
            lyricSize = prefs.getInt("lyric_size", d.lyricSize),
            lyricBlur = prefs.getBoolean("lyric_blur", d.lyricBlur),
            wordByWord = prefs.getBoolean("word_by_word", d.wordByWord),
            lyricOffsetMs = prefs.getLong("lyric_offset", d.lyricOffsetMs),
            lyricAlign = prefs.getFloat("lyric_align", d.lyricAlign),
            flowingBackdrop = prefs.getBoolean("flowing_backdrop", d.flowingBackdrop),
            controlsHideSec = prefs.getInt("controls_hide", d.controlsHideSec),
            openPlayerOnPlay = prefs.getBoolean("open_player", d.openPlayerOnPlay),
            keepScreenOn = prefs.getBoolean("keep_screen_on", d.keepScreenOn),
            startTab = prefs.getString("start_tab", d.startTab) ?: d.startTab,
        )
    }

    fun update(change: (TvPrefs) -> TvPrefs) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        prefs.edit()
            .putInt("lyric_size", next.lyricSize)
            .putBoolean("lyric_blur", next.lyricBlur)
            .putBoolean("word_by_word", next.wordByWord)
            .putLong("lyric_offset", next.lyricOffsetMs)
            .putFloat("lyric_align", next.lyricAlign)
            .putBoolean("flowing_backdrop", next.flowingBackdrop)
            .putInt("controls_hide", next.controlsHideSec)
            .putBoolean("open_player", next.openPlayerOnPlay)
            .putBoolean("keep_screen_on", next.keepScreenOn)
            .putString("start_tab", next.startTab)
            .apply()
    }

    companion object {
        @Volatile private var instance: TvPrefsStore? = null
        fun get(context: Context): TvPrefsStore = instance ?: synchronized(this) {
            instance ?: TvPrefsStore(context.applicationContext).also { instance = it }
        }
    }
}
