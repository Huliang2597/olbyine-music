package com.olbyine.music.link

import android.content.Context
import android.media.AudioManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.Track
import com.olbyine.music.diagnostics.VerboseLog
import com.olbyine.music.playback.PlaybackConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedWriter
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

data class TvReceiverState(
    val running: Boolean = false,
    val name: String = "",
    val code: String = "",
    val address: String? = null,
    val port: Int = 0,
    val phone: String? = null,
    val key: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artwork: String? = null,
    val lyrics: LyricsDocument = LyricsDocument.Empty,
    val message: String? = null,
)

/**
 * 电视这一端：在局域网里广播自己，等手机来配对，然后照手机的指令播放。
 *
 * 歌是从手机上转发过来的地址，电视自己的播放服务照常播放（媒体通知、音频焦点都不变）；
 * 遥控器按键不直接改播放状态，而是发回手机，由手机统一决定，这样两边不会互相打架。
 */
class TvReceiver(
    private val context: Context,
    private val playback: PlaybackConnection,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("tv_receiver", Context.MODE_PRIVATE)
    private val nsd: NsdManager? = context.getSystemService(NsdManager::class.java)
    private val _state = MutableStateFlow(TvReceiverState())
    val state: StateFlow<TvReceiverState> = _state.asStateFlow()

    private val deviceId: String = prefs.getString("id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }
    private var server: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var acceptJob: Job? = null
    private var statusJob: Job? = null
    private var client: Client? = null
    private var seekGen = 0

    private class Client(val socket: Socket, val writer: BufferedWriter, val name: String)

    val linked: Boolean get() = client != null

    fun start() {
        if (server != null) return
        val socket = runCatching { ServerSocket(0) }.getOrElse { error ->
            _state.update { it.copy(message = "无法开启投放服务：${error.message}") }
            return
        }
        server = socket
        val name = TvLinkProtocol.deviceName(context)
        _state.update {
            it.copy(
                running = true,
                name = name,
                code = it.code.ifBlank { "%04d".format(Random.nextInt(0, 10_000)) },
                address = TvLinkProtocol.localAddress(),
                port = socket.localPort,
            )
        }
        register(name, socket.localPort)
        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val incoming = runCatching { socket.accept() }.getOrNull() ?: break
                launch { runCatching { handle(incoming) }.onFailure { VerboseLog.w(TAG, "连接出错：${it.message}") } }
            }
        }
        statusJob = scope.launch {
            while (isActive) {
                delay(1_000)
                reportStatus()
            }
        }
    }

    /** 屏幕上的地址可能因为换网而变，回到前台时刷新一下。 */
    fun refreshAddress() {
        _state.update { it.copy(address = TvLinkProtocol.localAddress()) }
    }

    fun stop() {
        client?.let { current -> scope.launch(Dispatchers.IO) { runCatching { TvLinkProtocol.send(current.writer, TvLinkProtocol.message("bye")) }; runCatching { current.socket.close() } } }
        client = null
        registration?.let { runCatching { nsd?.unregisterService(it) } }
        registration = null
        acceptJob?.cancel()
        statusJob?.cancel()
        runCatching { server?.close() }
        server = null
        _state.update { it.copy(running = false, phone = null) }
    }

    private fun register(name: String, port: Int) {
        val manager = nsd ?: return
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = TvLinkProtocol.SERVICE_TYPE
            setPort(port)
            setAttribute("id", deviceId)
            setAttribute("name", name)
            setAttribute("v", TvLinkProtocol.VERSION.toString())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                VerboseLog.w(TAG, "局域网广播失败：$errorCode")
            }
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
        }
        registration = listener
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    // ---------------------------------------------------------------- 连接

    private suspend fun handle(socket: Socket) {
        socket.tcpNoDelay = true
        socket.soTimeout = 10_000
        val reader = socket.getInputStream().bufferedReader()
        val writer = socket.getOutputStream().bufferedWriter()
        val hello = TvLinkProtocol.read(reader)
        if (hello?.optString("t") != "hello") { socket.close(); return }
        val tokens = prefs.getStringSet("tokens", emptySet()).orEmpty()
        val token = hello.optString("token")
        val code = hello.optString("code")
        val accepted = (token.isNotBlank() && token in tokens) || (code.isNotBlank() && code == state.value.code)
        if (!accepted) {
            TvLinkProtocol.send(writer, TvLinkProtocol.message("denied") { put("reason", "code") })
            socket.close()
            return
        }
        val issued = token.takeIf { it in tokens } ?: UUID.randomUUID().toString().also { fresh ->
            prefs.edit().putStringSet("tokens", (tokens + fresh).toList().takeLast(16).toSet()).apply()
        }
        TvLinkProtocol.send(writer, TvLinkProtocol.message("welcome") {
            put("token", issued)
            put("name", state.value.name)
        })
        socket.soTimeout = 25_000
        val phone = hello.optString("name").ifBlank { "手机" }
        val current = Client(socket, writer, phone)
        withContext(Dispatchers.Main) {
            client?.let { previous -> scope.launch(Dispatchers.IO) { runCatching { previous.socket.close() } } }
            client = current
            _state.update { it.copy(phone = phone, message = null) }
        }
        while (true) {
            val message = runCatching { TvLinkProtocol.read(reader) }.getOrNull() ?: break
            withContext(Dispatchers.Main) { if (client === current) receive(message) }
        }
        runCatching { socket.close() }
        withContext(Dispatchers.Main) {
            if (client === current) {
                client = null
                _state.update { it.copy(phone = null, message = "$phone 已断开") }
            }
        }
    }

    private fun receive(message: JSONObject) {
        when (message.optString("t")) {
            "track" -> {
                val key = message.optString("key")
                val url = message.optString("url").takeIf { it.isNotBlank() } ?: return
                seekGen = message.optInt("gen")
                val id = "tv:$key"
                val track = Track(
                    id = id,
                    uri = url,
                    title = message.optString("title").ifBlank { "未知歌曲" },
                    artist = message.optString("artist"),
                    album = message.optString("album"),
                    durationMs = message.optLong("duration"),
                    displayName = message.optString("title"),
                    mimeType = message.optString("mime").takeIf { it == MimeTypes.APPLICATION_M3U8 },
                    sizeBytes = 0L,
                    coverPath = null,
                    lyrics = null,
                    wordLyrics = null,
                    translationLyrics = null,
                    romanLyrics = null,
                    lyricsSource = null,
                    lyricsFormat = null,
                    lyricsConfidence = null,
                    lyricsInstrumental = false,
                    lyricsLookupAt = 0L,
                    lyricsLookupStatus = null,
                    favorite = false,
                    addedAt = System.currentTimeMillis(),
                    artworkUrl = message.optString("art").takeIf { it.isNotBlank() },
                    cueStartMs = message.optLong("cueStart"),
                    cueEndMs = message.optLong("cueEnd"),
                )
                _state.update {
                    it.copy(
                        key = key,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        artwork = track.artworkUrl,
                        lyrics = TvLinkProtocol.decodeLyrics(message.optJSONObject("lyrics"), id),
                    )
                }
                playback.playQueueDirect(listOf(track), 0, message.optLong("position"))
                if (!message.optBoolean("playing", true)) playback.pause()
            }
            "lyrics" -> {
                val key = message.optString("key")
                if (key != state.value.key) return
                _state.update { it.copy(lyrics = TvLinkProtocol.decodeLyrics(message.optJSONObject("lyrics"), "tv:$key")) }
            }
            "state" -> {
                if (message.optString("key") != state.value.key) return
                if (message.optBoolean("playing")) {
                    val st = playback.state.value
                    if (st.playbackState == Player.STATE_ENDED || abs(st.estimatedPosition() - message.optLong("position")) > 2_000L) {
                        playback.seekToDirect(message.optLong("position"))
                    }
                    playback.play()
                } else {
                    playback.pause()
                }
            }
            "seek" -> {
                if (message.optString("key") != state.value.key) return
                seekGen = message.optInt("gen")
                playback.seekToDirect(message.optLong("position"))
                if (playback.state.value.playWhenReady) playback.play()
            }
            "stop" -> {
                playback.pause()
                _state.update { it.copy(key = null, title = "", artist = "", album = "", artwork = null, lyrics = LyricsDocument.Empty) }
            }
            "account" -> {
                // 手机上点了「同步网易云登录」：电视扫码登录常被风控拦，用手机已登录的账号最稳
                val musicU = message.optString("musicU").takeIf { it.isNotBlank() } ?: return
                val netease = (context.applicationContext as com.olbyine.music.OlbyineApplication).netease
                scope.launch(Dispatchers.IO) {
                    val result = runCatching { netease.signInWithCookie(musicU) }
                    _state.update {
                        it.copy(message = result.fold({ account -> "已同步「${account.nickname}」的网易云登录" }, { error -> "网易云登录同步失败：${error.message}" }))
                    }
                }
            }
            "volume" -> {
                val audio = context.getSystemService(AudioManager::class.java) ?: return
                val direction = if (message.optInt("dir") > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            }
        }
    }

    private fun reportStatus() {
        val current = client ?: return
        val key = state.value.key
        val st = playback.state.value
        val message = if (key == null || st.currentMediaId != "tv:$key") TvLinkProtocol.message("ping") else TvLinkProtocol.message("status") {
            put("key", key)
            put("position", st.estimatedPosition(SystemClock.elapsedRealtime()))
            put("playing", st.playWhenReady)
            put("ready", st.playbackState == Player.STATE_READY)
            put("gen", seekGen)
        }
        scope.launch(Dispatchers.IO) { runCatching { TvLinkProtocol.send(current.writer, message) } }
    }

    /**
     * 遥控器上的操作。连着手机时交给手机决定（手机是队列和进度的主人），没连手机就直接控制电视本机。
     * 返回 false 表示没有可操作的内容。
     */
    fun remote(action: String, delta: Long = 0L) {
        val current = client
        val key = state.value.key
        // 只有正在播放的是手机投过来的歌时才交给手机处理；电视自己点播的歌直接在本机控制
        if (current != null && key != null && playback.state.value.currentMediaId == "tv:$key") {
            val message = TvLinkProtocol.message("remote") {
                put("action", action)
                if (delta != 0L) put("delta", delta)
            }
            scope.launch(Dispatchers.IO) { runCatching { TvLinkProtocol.send(current.writer, message) } }
            return
        }
        when (action) {
            "toggle" -> playback.togglePlayPause()
            "next" -> playback.skipNext()
            "previous" -> playback.skipPrevious()
            "seekBy" -> {
                val st = playback.state.value
                playback.seekTo((st.estimatedPosition() + delta).coerceAtLeast(0L))
            }
        }
    }

    private companion object {
        const val TAG = "OlbyineTvReceiver"
    }
}
