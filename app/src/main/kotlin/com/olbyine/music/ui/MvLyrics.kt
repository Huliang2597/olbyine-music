package com.olbyine.music.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.playback.PlaybackState
import com.olbyine.music.ui.lyricfx.FxLyricsHost
import com.olbyine.music.ui.lyricfx.FxRegistry
import com.olbyine.music.ui.lyricfx.FxStyle
import com.olbyine.music.ui.lyricfx.HanabiStyle

/*
 * MV 歌词：folia-major（chthollyphile，AGPL-3.0）的歌词动画样式，移植在 ui/lyricfx/ 下。
 * 每个样式是一个 FxStyle（描述 + 设置 schema + 原生 Canvas 渲染器），背景、底部字幕、控制面板都是共用的。
 * 设置存在单独的 SharedPreferences（lyric_fx）里；这里的枚举名就是设置里存的 lyricMvStyle。
 */
internal enum class MvStyle(val id: String) {
    CLASSIC("classic"),
    TILT("tilt"),
    CADENZA("cadenza"),
    PARTITA("partita"),
    FUME("fume"),
    PENDOLO("pendolo"),
    CLADDAGH("claddagh"),
    MONET("monet"),
    CAPPELLA("cappella"),
    HANABI("hanabi"),
    METAPHOR("metaphor"),
    NEBBIA("nebbia"),
    DIORAMA("diorama"),
    MACHI("machi"),
    STILL("still"),
    LUMIERE("lumiere"),
    TEMPERA("tempera"),
    SONNET("sonnet"),
    ;

    val fx: FxStyle get() = FxRegistry.style(id) ?: HanabiStyle
    val label: String get() = fx.label

    companion object {
        fun of(name: String?): MvStyle? = if (name.isNullOrBlank()) null else entries.firstOrNull { it.name == name }
        fun ofId(id: String?): MvStyle? = entries.firstOrNull { it.id == id }
        /** 控制面板里按登记表的顺序排。 */
        val ordered: List<MvStyle> get() = FxRegistry.styles.mapNotNull { s -> ofId(s.id) }
    }
}

@Composable
internal fun MvLyricsView(
    document: LyricsDocument,
    playback: PlaybackState,
    offsetMs: Long,
    active: Boolean,
    showTranslation: Boolean,
    @Suppress("UNUSED_PARAMETER") lineGap: Float = 1.2f,
    style: MvStyle,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    onLongPress: ((Int?) -> Unit)? = null,
    onSeek: ((Long) -> Unit)? = null,
    title: String? = null,
    artist: String? = null,
    album: String? = null,
    coverPath: String? = null,
    artworkUrl: String? = null,
    artworkColors: List<Int> = emptyList(),
    chromeBottomPx: Float = 0f,
    insetTopPx: Float = 0f,
    insetBottomPx: Float = 0f,
    windowInsets: Boolean = true,
) {
    val clock = rememberLyricClock(playback, offsetMs, active)
    val seed = remember(document, playback.currentMediaId) {
        playback.currentMediaId ?: document.trackId ?: document.lines.firstOrNull()?.text ?: "olbyine"
    }
    FxLyricsHost(
        document = document,
        clock = clock,
        playing = playback.isPlaying,
        active = active,
        style = style.fx,
        seed = seed,
        durationMs = playback.durationMs,
        title = title,
        artist = artist,
        album = album,
        coverPath = coverPath,
        artworkUrl = artworkUrl,
        artworkColors = artworkColors,
        showTranslation = showTranslation,
        reduceMotion = LocalReduceMotion.current,
        chromeBottomPx = chromeBottomPx,
        modifier = modifier,
        insetTopPx = insetTopPx,
        insetBottomPx = insetBottomPx,
        windowInsets = windowInsets,
        onTap = onTap,
        onSeek = onSeek,
        onLongPress = onLongPress,
    )
}
