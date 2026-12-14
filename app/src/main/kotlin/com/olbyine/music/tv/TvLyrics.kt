package com.olbyine.music.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.playback.PlaybackState
import com.olbyine.music.ui.LyricKtLyricsView
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * 电视播放页的歌词：显示用和手机一样的 LyricKt（逐字扫光、弹簧滚动、前后句模糊），
 * 外面包一层遥控器操作：按上键进来，上下键选一句（LyricKt 停在那一句上预览），确认键跳过去；
 * 5 秒不操作回到跟随播放。
 */
@Composable
internal fun TvLyrics(
    lyrics: LyricsDocument,
    player: PlaybackState,
    showTranslation: Boolean,
    requester: FocusRequester,
    onSeek: (Long) -> Unit,
    onExit: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    alignPosition: Float = .34f,
    fontSize: Int = 36,
    blur: Boolean = true,
    wordByWord: Boolean = true,
    showRoman: Boolean = false,
    /** 歌词偏移：正数歌词延后。歌词时间 = 播放位置 - offsetMs。 */
    offsetMs: Long = 0L,
) {
    // LyricKt 内部是「歌词时间 = 播放位置 + offset」，这里的偏移方向和设置页一致（正数 = 延后）
    val viewOffset = -offsetMs
    fun lyricTime() = player.estimatedPosition() + viewOffset
    // 能跳的时间点：每句的开始时间（同时开始的对唱行算一个）
    val stops = remember(lyrics) { if (lyrics.isSynchronized) lyrics.lines.map { it.startMs }.distinct().sorted() else emptyList() }
    var focused by remember { mutableStateOf(false) }
    var cursor by remember(lyrics) { mutableStateOf<Int?>(null) }
    // 确认跳转后，播放器真正跳到位之前歌词先停在选中的那句，免得闪回旧位置
    var landing by remember(lyrics) { mutableStateOf<Long?>(null) }
    var keyTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(cursor, keyTick, focused) {
        if (!focused) cursor = null
        if (cursor != null) {
            delay(5_000)
            cursor = null
        }
    }
    LaunchedEffect(landing, player) {
        val target = landing ?: return@LaunchedEffect
        if (abs(lyricTime() - target) < 1_500L) landing = null
        else {
            delay(3_000)
            landing = null
        }
    }
    fun currentStop(): Int = stops.indexOfLast { it <= lyricTime() + 150L }.coerceAtLeast(0)

    Box(
        modifier
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                onFocusChange(it.isFocused)
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || stops.isEmpty()) return@onKeyEvent false
                keyTick++
                val from = cursor ?: currentStop()
                when (event.key) {
                    Key.DirectionUp -> { cursor = (from - 1).coerceAtLeast(0); true }
                    Key.DirectionDown -> {
                        if (cursor == null || from >= stops.lastIndex) { cursor = null; onExit() } else cursor = from + 1
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        val chosen = cursor
                        if (chosen == null) cursor = from
                        else {
                            val ms = stops[chosen]
                            landing = ms
                            cursor = null
                            onSeek((ms - viewOffset).coerceAtLeast(0L))
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        LyricKtLyricsView(
            document = lyrics,
            rawTtml = lyrics.rawTtml,
            playback = player,
            fontSize = fontSize.toFloat(),
            lineGap = 1.3f,
            fontWeight = 700,
            fontPath = null,
            inactiveOpacity = .35f,
            offsetMs = viewOffset,
            onLineTap = {},
            onTouching = {},
            modifier = Modifier.fillMaxSize().clearAndSetSemantics { },
            lineBlur = blur,
            wordByWord = wordByWord,
            showTranslation = showTranslation,
            showRoman = showRoman,
            doubleTapSeek = false,
            alignPosition = alignPosition,
            previewMs = (cursor?.let { stops.getOrNull(it) } ?: landing)?.let { it - viewOffset },
        )
        AnimatedVisibility(
            visible = focused && stops.isNotEmpty(),
            modifier = Modifier.align(Alignment.TopStart).padding(top = TvSafeV + 4.dp),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
        ) {
            val chosen = cursor?.let { stops.getOrNull(it) }
            Text(
                if (chosen != null) "确认键跳到 ${tvTime(chosen)}  ·  ▲ ▼ 换一句" else "▲ ▼ 选一句歌词  ·  ▼ 回到进度条",
                color = Color.White.copy(alpha = .85f), fontSize = 15.sp,
                modifier = Modifier.background(Color(0x33000000), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}
