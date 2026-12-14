package com.olbyine.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 投到电视时用到的两样东西：
 * - [streamFactory]：播放服务自己的取流通道（网易云、SoundCloud、WebDAV 等都在里面解析），局域网转发直接复用它；
 * - [muted]：电视出声时手机本机静音，但手机的播放器照常走，好让播放页、歌词、通知都保持原样。
 */
object LinkAudio {
    @Volatile var muted: Boolean = false
        private set

    @Volatile var streamFactory: DataSource.Factory? = null

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun setMuted(value: Boolean) {
        if (muted == value) return
        muted = value
        listeners.forEach { it() }
    }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
}

/** 播放器每次把音量交给输出端时过一道闸：投放中一律给 0，渐变淡入淡出照旧生效。 */
@OptIn(UnstableApi::class)
internal class MuteGateSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun setVolume(volume: Float) = super.setVolume(if (LinkAudio.muted) 0f else volume)
}
