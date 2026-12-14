package com.olbyine.music.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.BuildConfig
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 电视设置页。每一行：确认键往后切换一个选项；能调大小的项左右键直接加减。
 * 分组：播放、歌词、界面、存储、关于。
 */
@Composable
internal fun TvSettingsPage(store: TvStore, state: LazyListState, entry: FocusRequester) {
    val settings by store.settings.collectAsStateWithLifecycle()
    val prefs by store.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var cacheTick by remember { mutableStateOf(0) }
    LaunchedEffect(cacheTick) { cacheBytes = store.imageCacheBytes() }

    fun onOff(value: Boolean) = if (value) "开" else "关"
    fun <T> cycle(options: List<Pair<T, String>>, current: T, step: Int): T {
        val index = options.indexOfFirst { it.first == current }.let { if (it < 0) 0 else it }
        return options[((index + step) % options.size + options.size) % options.size].first
    }
    fun <T> label(options: List<Pair<T, String>>, current: T) = options.firstOrNull { it.first == current }?.second ?: options.first().second

    LazyColumn(
        Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(top = TvTopInset, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "h-play") { TvSettingHeader("播放", first = true) }
        item(key = "online") {
            TvSettingRow("在线播放网易云歌曲", onOff(settings.neteaseOnline), "关掉后只播放资料库里的歌", Modifier.tvTopRow(entry)) { store.setNeteaseOnline(!settings.neteaseOnline) }
        }
        item(key = "quality") {
            val qualities = store.neteaseQualities
            TvSettingRow("网易云音质", label(qualities, settings.neteaseQualityWifi), "音质越高越吃网速，部分音质需要会员", adjust = { step ->
                store.setNeteaseQuality(cycle(qualities, settings.neteaseQualityWifi, step))
            })
        }
        item(key = "open-player") {
            TvSettingRow("点歌后进入播放页", onOff(prefs.openPlayerOnPlay), "关掉后点歌只开始播放，留在当前页面") { store.updatePrefs { it.copy(openPlayerOnPlay = !it.openPlayerOnPlay) } }
        }
        item(key = "screen-on") {
            TvSettingRow("播放时屏幕常亮", onOff(prefs.keepScreenOn), "关掉后电视会按系统设置进入屏保") { store.updatePrefs { it.copy(keepScreenOn = !it.keepScreenOn) } }
        }

        item(key = "h-lyrics") { TvSettingHeader("歌词") }
        item(key = "lyric-size") {
            TvSettingRow("歌词字号", label(TvPrefs.LYRIC_SIZES, prefs.lyricSize), "左右键调整", adjust = { step ->
                store.updatePrefs { it.copy(lyricSize = cycle(TvPrefs.LYRIC_SIZES, it.lyricSize, step)) }
            })
        }
        item(key = "lyric-align") {
            TvSettingRow("当前句位置", label(TvPrefs.ALIGN_OPTIONS, prefs.lyricAlign), "正在唱的那一句在屏幕上的高度", adjust = { step ->
                store.updatePrefs { it.copy(lyricAlign = cycle(TvPrefs.ALIGN_OPTIONS, it.lyricAlign, step)) }
            })
        }
        item(key = "lyric-offset") {
            val ms = prefs.lyricOffsetMs
            val text = when {
                ms == 0L -> "不调整"
                ms > 0 -> String.format(Locale.ROOT, "延后 %.1f 秒", ms / 1000f)
                else -> String.format(Locale.ROOT, "提前 %.1f 秒", -ms / 1000f)
            }
            TvSettingRow("歌词偏移", text, "歌词和声音对不上时，左右键每次调 0.1 秒；确认键归零", adjust = { step ->
                store.updatePrefs { it.copy(lyricOffsetMs = (it.lyricOffsetMs + step * 100L).coerceIn(-5_000L, 5_000L)) }
            }, onClick = { store.updatePrefs { it.copy(lyricOffsetMs = 0L) } })
        }
        item(key = "word") {
            TvSettingRow("逐字高亮", onOff(prefs.wordByWord), "关掉后整句一起亮") { store.updatePrefs { it.copy(wordByWord = !it.wordByWord) } }
        }
        item(key = "blur") {
            TvSettingRow("前后句模糊", onOff(prefs.lyricBlur), "画面卡顿时可以关掉") { store.updatePrefs { it.copy(lyricBlur = !it.lyricBlur) } }
        }
        item(key = "translation") {
            TvSettingRow("显示歌词翻译", onOff(settings.lyricTranslation)) { store.setLyricTranslation(!settings.lyricTranslation) }
        }
        item(key = "roman") {
            TvSettingRow("显示罗马音", onOff(settings.lyricRomanization), "日语、韩语歌词下面显示读音") { store.setLyricRomanization(!settings.lyricRomanization) }
        }

        item(key = "h-ui") { TvSettingHeader("界面") }
        item(key = "backdrop") {
            TvSettingRow("播放页背景", if (prefs.flowingBackdrop) "流动" else "静止", "静止更省电，弱一些的电视更流畅") { store.updatePrefs { it.copy(flowingBackdrop = !it.flowingBackdrop) } }
        }
        item(key = "hide") {
            TvSettingRow("控制条自动收起", label(TvPrefs.HIDE_OPTIONS, prefs.controlsHideSec), "播放页多久不操作后只留封面和歌词", adjust = { step ->
                store.updatePrefs { it.copy(controlsHideSec = cycle(TvPrefs.HIDE_OPTIONS, it.controlsHideSec, step)) }
            })
        }
        item(key = "start") {
            TvSettingRow("打开时显示", label(TvPrefs.START_TABS, prefs.startTab), adjust = { step ->
                store.updatePrefs { it.copy(startTab = cycle(TvPrefs.START_TABS, it.startTab, step)) }
            })
        }

        item(key = "h-storage") { TvSettingHeader("存储") }
        item(key = "cache") {
            val size = when {
                cacheBytes < 0 -> "计算中…"
                cacheBytes < 1024 * 1024 -> "${cacheBytes / 1024} KB"
                else -> String.format(Locale.ROOT, "%.1f MB", cacheBytes / 1024f / 1024f)
            }
            TvSettingRow("清除封面缓存", size, "封面会在下次显示时重新下载") {
                scope.launch {
                    store.clearImageCache()
                    cacheTick++
                }
            }
        }

        item(key = "h-about") { TvSettingHeader("关于") }
        item(key = "version") {
            TvSettingRow("版本", "Olbyine Lite ${BuildConfig.VERSION_NAME}", "设置会在电视上单独保存，不影响手机") {}
        }
    }
}

@Composable
private fun TvSettingHeader(text: String, first: Boolean = false) {
    Text(
        text, color = TvColors.TextSecondary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = TvSafeH + 26.dp, end = TvSafeH, top = if (first) 0.dp else 22.dp, bottom = 2.dp),
    )
}

/**
 * 一行设置。[adjust] 不为空时左右键加减（-1 / +1），确认键默认等于 +1；
 * 给了 [onClick] 时确认键执行它。
 */
@Composable
private fun TvSettingRow(
    title: String,
    value: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
    adjust: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val keys = if (adjust == null) Modifier else Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionLeft -> { adjust(-1); true }
            Key.DirectionRight -> { adjust(1); true }
            else -> false
        }
    }
    TvFocusable(
        modifier.widthIn(max = 820.dp).fillMaxWidth().padding(horizontal = TvSafeH).then(keys),
        RoundedCornerShape(16.dp), 1.03f,
        label = "$title，$value",
        onClick = { onClick?.invoke() ?: adjust?.invoke(1) },
    ) { focused ->
        Row(Modifier.padding(horizontal = 26.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (focused) TvColors.OnFocused else TvColors.TextPrimary, fontSize = 20.sp)
                if (hint != null) {
                    Text(hint, color = if (focused) TvColors.OnFocused.copy(alpha = .6f) else TvColors.TextMuted, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.width(20.dp))
            val color = if (focused) TvColors.OnFocused.copy(alpha = .75f) else TvColors.TextSecondary
            Text(if (adjust != null && focused) "‹  $value  ›" else value, color = color, fontSize = 18.sp)
        }
    }
}
