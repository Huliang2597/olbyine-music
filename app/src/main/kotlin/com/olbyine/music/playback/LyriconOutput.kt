package com.olbyine.music.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import com.olbyine.music.R
import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.UserSettings
import com.olbyine.music.diagnostics.VerboseLog
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.provider.ConnectionListener
import io.github.proify.lyricon.provider.ConnectionStatus
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import io.github.proify.lyricon.provider.ProviderLogo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class LyriconLink(val failed: Boolean = false) {
    OFF, CONNECTING, CONNECTED,
    /** 没连上，手机里也没找到词幕 */
    NO_APP(true),
    /** 1.0.30-beta2 把服务拆成了单独的应用，没装它就没有服务 */
    NEEDS_CORE(true),
    /** 装了词幕，但系统界面里没有它的服务 */
    NO_REPLY(true),
    /** 服务在，但没接受 Olbyine */
    REJECTED(true),
}

/** [version] 是没连上时查到的词幕版本 */
data class LyriconStatus(val link: LyriconLink, val version: String? = null)

/**
 * 词幕（https://github.com/tomakino/lyricon）：把整首歌词和播放进度交给它，由它在系统状态栏里显示。
 * 进度只在播放、暂停、跳转时发一次，中间由词幕自己往前推算。除了 [status]，都在主线程调用。
 */
internal class LyriconOutput(private val context: Context) {
    /** 发给词幕要跨进程、整首歌词要编码，都放到后台按顺序做 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    @Volatile private var provider: LyriconProvider? = null
    private var triedAt = 0L
    private var tries = 0
    private var song: SongKey? = null
    private var display: Pair<Boolean, Boolean>? = null
    private var active = false
    private var speed = 0f
    private var position = 0L
    private var offset = 0L
    private var sentAt = 0L

    private data class SongKey(
        val id: String, val title: String, val artist: String, val timed: Boolean, val document: LyricsDocument?, val wordByWord: Boolean,
    )

    /** 词幕的服务刚启动（一般是系统界面重启完）。SDK 只在以前连上过时才理会，第一次没连上的要自己补 */
    private val bootReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            VerboseLog.i(TAG, "service started")
            tries = 0
            // 正在等上一次的回音时先不插队，等它超时后马上再试
            triedAt = 0L
            provider?.register()
        }
    }

    fun sync(player: Player, document: LyricsDocument, settings: UserSettings) {
        if (!settings.lyriconLyrics) return stop()
        val target = provider ?: connect()

        val shown = settings.lyricTranslation to settings.lyricRomanization
        if (shown != display) {
            display = shown
            send { target.player.setDisplayTranslation(shown.first); target.player.setDisplayRoma(shown.second) }
        }

        val item = player.currentMediaItem
        val metadata = item?.mediaMetadata
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: metadata?.durationMs ?: 0L
        val key = item?.let {
            // 开着车载歌词时标题会被换成歌词，原来的歌名存在 extras 里
            val title = metadata?.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: metadata?.title?.toString().orEmpty()
            val artist = metadata?.extras?.getString(LyricNotificationProvider.EXTRA_ARTIST) ?: metadata?.artist?.toString().orEmpty()
            val lyrics = document.takeIf { doc -> doc.trackId == it.mediaId && doc.isSynchronized && doc.lines.isNotEmpty() }
            SongKey(it.mediaId, title, artist, duration > 0L, lyrics, settings.lyricWordByWord)
        }
        val changedTrack = key?.id != song?.id
        if (key != song) {
            song = key
            send { target.player.setSong(key?.let { songOf(it.id, it.title, it.artist, duration, it.document, it.wordByWord) }) }
        }

        // 缓冲时进度不走，但不算暂停，免得换歌时状态栏里的歌词闪没
        val waiting = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        val nowActive = player.isPlaying || waiting
        val nowSpeed = if (player.isPlaying) player.playbackParameters.speed else 0f
        val nowPosition = (player.currentPosition + settings.lyricOffsetMs).coerceAtLeast(0L)
        val now = SystemClock.elapsedRealtime()
        val expected = position + ((now - sentAt) * speed).toLong()
        val jumped = changedTrack || settings.lyricOffsetMs != offset || abs(nowPosition - expected) > DRIFT_MS
        if (jumped || nowActive != active || nowSpeed != speed) {
            active = nowActive
            speed = nowSpeed
            position = nowPosition
            offset = settings.lyricOffsetMs
            sentAt = now
            val state = PlaybackState.Builder()
                .setState(if (nowActive) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, nowPosition, nowSpeed, now)
                .build()
            send {
                // 暂停时词幕不会自己去读进度，拖动后要单独告诉它
                if (jumped) target.player.seekTo(nowPosition)
                target.player.setPlaybackState(state)
            }
        }
        if (nowActive) retry(target, now)
    }

    fun stop() {
        val old = provider ?: return
        synchronized(this) {
            provider = null
            _status.value = LyriconStatus(LyriconLink.OFF)
        }
        runCatching { context.applicationContext.unregisterReceiver(bootReceiver) }
        song = null
        display = null
        active = false
        speed = 0f
        position = 0L
        sentAt = 0L
        send { old.destroy() }
    }

    private fun connect(): LyriconProvider {
        val logo = runCatching { ProviderLogo.fromDrawable(context, R.drawable.ic_stat_olbyine, LOGO_PX, LOGO_PX) }.getOrNull()
        val created = LyriconFactory.createProvider(context.applicationContext, logo = logo)
        provider = created
        created.service.addConnectionListener(object : ConnectionListener {
            override fun onConnected(provider: LyriconProvider) = report(provider, LyriconLink.CONNECTED)
            override fun onReconnected(provider: LyriconProvider) = report(provider, LyriconLink.CONNECTED)
            override fun onDisconnected(provider: LyriconProvider) = diagnose(provider)
            override fun onConnectTimeout(provider: LyriconProvider) = diagnose(provider)
        })
        triedAt = SystemClock.elapsedRealtime()
        tries = 0
        _status.value = LyriconStatus(LyriconLink.CONNECTING)
        ContextCompat.registerReceiver(context.applicationContext, bootReceiver, IntentFilter(ACTION_BOOT), ContextCompat.RECEIVER_EXPORTED)
        created.register()
        return created
    }

    /** SDK 第一次没连上就不再试了，播放时隔一会儿补一次。注册都在主线程发，同时发两次会把刚建好的连接断掉 */
    private fun retry(target: LyriconProvider, now: Long) {
        if (!_status.value.link.failed || now - triedAt < if (tries < QUICK_TRIES) RETRY_MS else SLOW_RETRY_MS) return
        triedAt = now
        tries++
        target.register()
    }

    @Synchronized
    private fun report(from: LyriconProvider, link: LyriconLink, version: String? = null) {
        if (from !== provider || (link.failed && from.service.connectionStatus == ConnectionStatus.CONNECTED)) return
        val status = LyriconStatus(link, version)
        if (_status.value != status) VerboseLog.i(TAG, "$status")
        _status.value = status
    }

    /** 没连上时查清楚是哪一步的问题：发一个只记录有没有人来问的空请求，服务在的话一定会来问 */
    private fun diagnose(from: LyriconProvider) {
        worker.launch {
            val probe = Probe()
            runCatching {
                context.sendBroadcast(
                    Intent(ACTION_REGISTER).setPackage("com.android.systemui").putExtra("bundle", Bundle().apply { putBinder("binder", probe) }),
                )
            }
            delay(PROBE_MS)
            val version = versionOf(PACKAGE)
            val link = when {
                probe.asked -> LyriconLink.REJECTED
                version == null -> LyriconLink.NO_APP
                version.contains("1.0.30-beta2") && versionOf("$PACKAGE.core") == null -> LyriconLink.NEEDS_CORE
                else -> LyriconLink.NO_REPLY
            }
            report(from, link, version)
        }
    }

    private fun versionOf(name: String): String? =
        runCatching { context.packageManager.getPackageInfo(name, 0).versionName.orEmpty() }.getOrNull()

    /** 对词幕的每个问题都回答“空”，它会当成无效请求丢掉，不会真的登记 */
    private class Probe : Binder() {
        @Volatile var asked = false

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code !in IBinder.FIRST_CALL_TRANSACTION..IBinder.LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            asked = true
            reply?.writeNoException()
            reply?.writeByteArray(null)
            return true
        }
    }

    private fun send(block: () -> Unit) {
        worker.launch { runCatching(block).onFailure { VerboseLog.w(TAG, "send failed", it) } }
    }

    companion object {
        private const val DRIFT_MS = 400L
        private const val RETRY_MS = 10_000L
        private const val SLOW_RETRY_MS = 60_000L
        private const val QUICK_TRIES = 6
        private const val PROBE_MS = 2_000L
        private const val TAG = "Lyricon"
        private const val PACKAGE = "io.github.proify.lyricon"
        private const val ACTION_REGISTER = "io.github.proify.lyricon.lyric.bridge.REGISTER_PROVIDER"
        private const val ACTION_BOOT = "io.github.proify.lyricon.lyric.bridge.CENTRAL_BOOT_COMPLETED"
        private const val LOGO_PX = 96
        private val _status = MutableStateFlow(LyriconStatus(LyriconLink.OFF))
        val status: StateFlow<LyriconStatus> = _status

        internal fun songOf(
            id: String, title: String, artist: String, durationMs: Long, document: LyricsDocument?, wordByWord: Boolean,
        ): Song {
            val lines = document?.lines.orEmpty()
            return Song(
                id = id,
                name = title,
                artist = artist,
                duration = durationMs,
                lyrics = lines.mapIndexedNotNull { index, line ->
                    if (line.text.isBlank()) return@mapIndexedNotNull null
                    val next = lines.subList(index + 1, lines.size).firstOrNull { it.startMs > line.startMs }?.startMs
                    lineOf(line, next ?: durationMs, wordByWord)
                },
            )
        }

        private fun lineOf(line: LyricLine, nextStart: Long, wordByWord: Boolean): RichLyricLine {
            val words = if (wordByWord) wordsOf(line) else emptyList()
            val end = maxOf(line.endMs, words.maxOfOrNull { it.end } ?: 0L).takeIf { it > line.startMs }
                ?: nextStart.takeIf { it > line.startMs } ?: (line.startMs + LAST_LINE_MS)
            return RichLyricLine(
                begin = line.startMs,
                end = end,
                text = line.text,
                words = words.ifEmpty { null },
                translation = line.translation?.takeIf(String::isNotBlank),
                roma = line.romanization?.takeIf(String::isNotBlank),
            )
        }

        /** 词幕把各个字直接拼成整行，所以字与字之间的空格要按原句补回去；对不上原句就不给逐字 */
        private fun wordsOf(line: LyricLine): List<LyricWord> {
            val words = line.words.filter { it.text.isNotBlank() && it.endMs >= it.startMs }
            if (words.isEmpty()) return emptyList()
            val starts = ArrayList<Int>(words.size)
            var cursor = 0
            for (word in words) {
                val token = word.text.trim()
                val at = line.text.indexOf(token, cursor)
                if (at < 0) return emptyList()
                starts += at
                cursor = at + token.length
            }
            return words.mapIndexed { index, word ->
                val from = if (index == 0) 0 else starts[index]
                val to = starts.getOrNull(index + 1) ?: line.text.length
                LyricWord(begin = word.startMs, end = word.endMs, text = line.text.substring(from, to))
            }
        }

        private const val LAST_LINE_MS = 5_000L
    }
}
