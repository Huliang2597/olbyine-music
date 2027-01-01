package com.olbyine.music.link

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.LyricsHub
import com.olbyine.music.data.MusicLibraryRepository
import com.olbyine.music.diagnostics.VerboseLog
import com.olbyine.music.playback.LinkAudio
import com.olbyine.music.playback.PlaybackConnection
import com.olbyine.music.playback.PlaybackState
import com.olbyine.music.data.LocalNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs

data class TvDevice(val id: String, val name: String, val host: String, val port: Int) {
    val address: String get() = (if (host.contains(':')) "[$host]" else host) + ":$port"
}

data class TvLinkState(
    val panel: Boolean = false,
    val searching: Boolean = false,
    val devices: List<TvDevice> = emptyList(),
    val connecting: TvDevice? = null,
    val needCode: TvDevice? = null,
    val connected: TvDevice? = null,
    val tvPlaying: Boolean = false,
    val tvBuffering: Boolean = false,
    val error: String? = null,
)

/**
 * 手机这一端：在局域网里找电视、配对、把正在播的歌推过去，然后当遥控器。
 *
 * 手机的播放器照常运行但静音，所以播放页、队列、歌词、通知、桌面小组件全都不用改；
 * 电视负责出声，手机每秒对一次电视的进度，悄悄把自己拨到和电视一致。
 */
class TvLinkController(
    private val context: Context,
    private val playback: PlaybackConnection,
    private val library: MusicLibraryRepository,
    private val lyricsHub: LyricsHub,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("tv_link", Context.MODE_PRIVATE)
    private val nsd: NsdManager? = context.getSystemService(NsdManager::class.java)
    private val _state = MutableStateFlow(TvLinkState())
    val state: StateFlow<TvLinkState> = _state.asStateFlow()

    private var discovery: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var connectGeneration = 0L
    private var session: Session? = null

    private class Handshake(val socket: Socket, val reader: BufferedReader, val writer: BufferedWriter, val reply: JSONObject)

    private inner class Session(val device: TvDevice, val socket: Socket, val reader: BufferedReader, val writer: BufferedWriter) {
        val server = TvMediaServer(context, socket.inetAddress)
        val phoneHost: String = TvLinkProtocol.hostLiteral(socket.localAddress)
        val outbox = Channel<JSONObject>(Channel.UNLIMITED)
        val jobs = mutableListOf<Job>()
        var trackSeq = 0
        var sentKey: String? = null
        var sentId: String? = null
        var sentUri: String? = null
        var sentLyrics: LyricsDocument? = null
        var lastPlaying: Boolean? = null
        var lastState: PlaybackState? = null
        var seekGen = 0
        var correctionTarget: Long? = null
        var correctionAt = 0L

        fun post(message: JSONObject) { outbox.trySend(message) }
    }

    fun showPanel(show: Boolean) {
        if (show && !LocalNetwork.allowed()) {
            // 安卓 17：先得到局域网权限再找电视；没允许也打开面板，把原因写在里面
            scope.launch {
                val ok = LocalNetwork.ask(again = true)
                openPanel(true)
                if (!ok) _state.update { it.copy(error = LocalNetwork.DENIED) }
            }
        } else openPanel(show)
    }

    private fun openPanel(show: Boolean) {
        _state.update { it.copy(panel = show, error = if (show) it.error else null, needCode = if (show) it.needCode else null) }
        if (show) startDiscovery() else stopDiscovery()
    }

    fun dismissError() { _state.update { it.copy(error = null) } }

    // ---------------------------------------------------------------- 发现电视

    private fun startDiscovery() {
        val manager = nsd ?: return
        if (discovery != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                scope.launch(Dispatchers.Main) { discovery = null; _state.update { it.copy(searching = false) } }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String) {
                scope.launch(Dispatchers.Main) { _state.update { it.copy(searching = true) } }
            }
            override fun onDiscoveryStopped(serviceType: String) {
                scope.launch(Dispatchers.Main) { _state.update { it.copy(searching = false) } }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                scope.launch(Dispatchers.Main) { resolveQueue.addLast(info); resolveNext() }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                scope.launch(Dispatchers.Main) {
                    _state.update { current -> current.copy(devices = current.devices.filterNot { it.name == info.serviceName && it.id != current.connected?.id }) }
                }
            }
        }
        discovery = listener
        _state.update { it.copy(searching = true) }
        runCatching { manager.discoverServices(TvLinkProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { discovery = null; _state.update { it.copy(searching = false) } }
    }

    private fun stopDiscovery() {
        val listener = discovery ?: return
        discovery = null
        resolveQueue.clear()
        runCatching { nsd?.stopServiceDiscovery(listener) }
        _state.update { it.copy(searching = false) }
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val manager = nsd ?: return
        if (resolving) return
        val info = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                scope.launch(Dispatchers.Main) { resolving = false; resolveNext() }
            }
            override fun onServiceResolved(resolved: NsdServiceInfo) {
                scope.launch(Dispatchers.Main) {
                    resolving = false
                    val addresses = if (android.os.Build.VERSION.SDK_INT >= 34) resolved.hostAddresses else listOfNotNull(resolved.host)
                    val host = (addresses.firstOrNull { it is java.net.Inet4Address } ?: addresses.firstOrNull { !it.isLinkLocalAddress } ?: resolved.host)
                        ?.hostAddress?.substringBefore('%')
                    if (host != null && resolved.port > 0) {
                        val id = resolved.attributes["id"]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() } ?: resolved.serviceName
                        val name = resolved.attributes["name"]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() } ?: resolved.serviceName
                        val device = TvDevice(id, name, host, resolved.port)
                        _state.update { current -> current.copy(devices = current.devices.filterNot { it.id == id } + device) }
                    }
                    resolveNext()
                }
            }
        }
        runCatching { manager.resolveService(info, listener) }.onFailure { resolving = false }
    }

    // ---------------------------------------------------------------- 连接与配对

    fun connectManual(text: String) {
        val raw = text.trim().removePrefix("http://")
        val host: String
        val port: Int?
        if (raw.startsWith("[")) {
            host = raw.substringAfter('[').substringBefore(']')
            port = raw.substringAfter("]:", "").toIntOrNull()
        } else {
            host = raw.substringBeforeLast(':')
            port = raw.substringAfterLast(':', "").toIntOrNull()
        }
        if (host.isBlank() || port == null || port !in 1..65535) {
            _state.update { it.copy(error = "请输入电视屏幕上显示的完整地址，比如 192.168.1.20:41234") }
            return
        }
        connect(TvDevice("$host:$port", host, host, port))
    }

    fun connect(device: TvDevice, code: String? = null) {
        val generation = ++connectGeneration
        session?.let { end(it, sendStop = true, message = null) }
        _state.update { it.copy(connecting = device, needCode = null, error = null) }
        scope.launch {
            val permitted = LocalNetwork.ask(again = true)
            val outcome = withContext(Dispatchers.IO) { runCatching { handshake(device, code) } }
            val hs = outcome.getOrNull()
            if (generation != connectGeneration) {
                hs?.let { runCatching { it.socket.close() } }
                return@launch
            }
            if (hs == null) {
                VerboseLog.w(TAG, "连接电视失败：${outcome.exceptionOrNull()?.message}")
                _state.update { it.copy(connecting = null, error = if (!permitted) LocalNetwork.DENIED else "连不上「${device.name}」。请确认电视上的 Olbyine 已经打开，并且和手机连着同一个 Wi-Fi。") }
                return@launch
            }
            when (hs.reply.optString("t")) {
                "welcome" -> {
                    hs.reply.optString("token").takeIf { it.isNotBlank() }?.let { prefs.edit().putString(tokenKey(device), it).apply() }
                    val named = hs.reply.optString("name").takeIf { it.isNotBlank() }?.let { device.copy(name = it) } ?: device
                    begin(Session(named, hs.socket, hs.reader, hs.writer))
                }
                else -> {
                    runCatching { hs.socket.close() }
                    val wrongCode = code != null
                    prefs.edit().remove(tokenKey(device)).apply()
                    _state.update {
                        it.copy(
                            connecting = null,
                            needCode = device,
                            error = if (wrongCode) "配对码不对，请看一下电视屏幕上的四位数字" else null,
                        )
                    }
                }
            }
        }
    }

    private fun tokenKey(device: TvDevice) = "token_${device.id}"

    private fun handshake(device: TvDevice, code: String?): Handshake {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(device.host, device.port), 5_000)
            socket.tcpNoDelay = true
            socket.soTimeout = 8_000
            val reader = socket.getInputStream().bufferedReader()
            val writer = socket.getOutputStream().bufferedWriter()
            val token = prefs.getString(tokenKey(device), null)
            TvLinkProtocol.send(writer, TvLinkProtocol.message("hello") {
                put("v", TvLinkProtocol.VERSION)
                put("name", TvLinkProtocol.deviceName(context))
                if (code != null) put("code", code) else if (token != null) put("token", token)
            })
            val reply = TvLinkProtocol.read(reader) ?: error("电视没有回应")
            socket.soTimeout = 15_000
            return Handshake(socket, reader, writer, reply)
        } catch (error: Exception) {
            runCatching { socket.close() }
            throw error
        }
    }

    fun disconnect() {
        connectGeneration++
        session?.let { end(it, sendStop = true, message = null) }
        _state.update { it.copy(connecting = null, needCode = null) }
    }

    fun cancelCode() { _state.update { it.copy(needCode = null, error = null) } }

    /** 把手机上已登录的网易云账号同步给电视。没登录时返回 false。 */
    fun syncNeteaseLogin(): Boolean {
        val current = session ?: return false
        val musicU = (context.applicationContext as com.olbyine.music.OlbyineApplication).netease.musicUCookie ?: return false
        current.post(TvLinkProtocol.message("account") { put("musicU", musicU) })
        return true
    }

    fun tvVolume(up: Boolean) {
        session?.post(TvLinkProtocol.message("volume") { put("dir", if (up) 1 else -1) })
    }

    private fun begin(session: Session) {
        this.session = session
        session.server.start(scope)
        LinkAudio.setMuted(true)
        _state.update { it.copy(connected = session.device, connecting = null, needCode = null, error = null, tvPlaying = false, tvBuffering = false) }
        session.jobs += scope.launch(Dispatchers.IO) {
            for (message in session.outbox) {
                val sent = runCatching { TvLinkProtocol.send(session.writer, message) }.isSuccess
                if (!sent) { runCatching { session.socket.close() }; break }
            }
        }
        session.jobs += scope.launch(Dispatchers.IO) {
            var bye = false
            while (isActive) {
                val message = runCatching { TvLinkProtocol.read(session.reader) }.getOrNull() ?: break
                if (message.optString("t") == "bye") { bye = true; break }
                withContext(Dispatchers.Main) { if (this@TvLinkController.session === session) receive(session, message) }
            }
            withContext(Dispatchers.Main) {
                if (this@TvLinkController.session === session) {
                    playback.pause()
                    end(session, sendStop = false, message = if (bye) "电视上的 Olbyine 已退出，投放结束" else "和电视的连接断开了，已在手机上暂停")
                }
            }
        }
        session.jobs += scope.launch { playback.state.collect { if (this@TvLinkController.session === session) onPlayback(session, it) } }
        session.jobs += scope.launch { lyricsHub.document.collect { if (this@TvLinkController.session === session) onLyrics(session, it) } }
        session.jobs += scope.launch {
            while (isActive) {
                delay(5_000)
                session.post(TvLinkProtocol.message("ping"))
            }
        }
    }

    private fun end(session: Session, sendStop: Boolean, message: String?) {
        if (this.session === session) this.session = null
        val finish = scope.launch(Dispatchers.IO) {
            if (sendStop) runCatching { TvLinkProtocol.send(session.writer, TvLinkProtocol.message("stop")) }
            runCatching { session.socket.close() }
        }
        session.outbox.close()
        session.jobs.forEach { if (it !== finish) it.cancel() }
        session.server.stop()
        LinkAudio.setMuted(false)
        _state.update { it.copy(connected = null, tvPlaying = false, tvBuffering = false, error = message ?: it.error) }
    }

    // ---------------------------------------------------------------- 同步

    private fun onPlayback(session: Session, st: PlaybackState) {
        val id = st.currentMediaId
        val uri = st.currentUri
        if (id == null || uri.isNullOrBlank()) {
            if (session.sentKey != null) {
                session.post(TvLinkProtocol.message("stop"))
                session.sentKey = null
                session.sentId = null
                session.sentUri = null
            }
            session.lastState = null
            session.lastPlaying = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (id != session.sentId || uri != session.sentUri) {
            sendTrack(session, st, id, uri)
            return
        }
        val key = session.sentKey ?: return
        if (st.playWhenReady != session.lastPlaying) {
            session.lastPlaying = st.playWhenReady
            session.post(TvLinkProtocol.message("state") {
                put("key", key)
                put("playing", st.playWhenReady)
                put("position", st.estimatedPosition(now))
            })
        }
        // 手机上拖了进度、单曲循环回到开头、「上一首」退回 0 秒……都表现为进度跳变，统一转成 seek
        val previous = session.lastState
        session.lastState = st
        if (previous == null) return
        val actual = st.pendingSeekMs ?: st.positionMs
        val expected = previous.estimatedPosition(st.sampledAtElapsedMs)
        if (abs(actual - expected) <= 1_500L) return
        val ours = session.correctionTarget
        if (ours != null && now - session.correctionAt < 4_000L && abs(actual - ours) < 600L) return
        session.correctionTarget = null
        session.seekGen++
        session.post(TvLinkProtocol.message("seek") {
            put("key", key)
            put("position", actual)
            put("gen", session.seekGen)
        })
    }

    private fun sendTrack(session: Session, st: PlaybackState, id: String, uri: String) {
        lyricsHub.setCurrent(id)
        val key = (++session.trackSeq).toString()
        val stored = library.tracks.value.firstOrNull { it.id == id }
        val hls = stored?.mimeType == MimeTypes.APPLICATION_M3U8 || uri.substringBefore('?').endsWith(".m3u8")
        val artwork = st.currentArtwork
        val localArt = artwork?.takeUnless { it.startsWith("http://") || it.startsWith("https://") }
        session.server.register(key, uri, stored?.mimeType, localArt)
        val base = "http://${session.phoneHost}:${session.server.port}"
        val rest = if (hls) uri.substringBefore('?').substringAfterLast('/').ifBlank { "playlist.m3u8" } else "a"
        val document = lyricsHub.document.value.takeIf { it.trackId == id && it.lines.isNotEmpty() }
        session.sentKey = key
        session.sentId = id
        session.sentUri = uri
        session.sentLyrics = document
        session.lastPlaying = st.playWhenReady
        session.lastState = st
        session.correctionTarget = null
        session.post(TvLinkProtocol.message("track") {
            put("key", key)
            put("url", "$base/m/${session.server.secret}/$key/$rest")
            if (hls) put("mime", MimeTypes.APPLICATION_M3U8)
            when {
                artwork == null -> Unit
                localArt == null -> put("art", artwork)
                else -> put("art", "$base/art/${session.server.secret}/$key")
            }
            put("title", st.currentTitle ?: stored?.title.orEmpty())
            put("artist", st.currentArtist ?: stored?.artist.orEmpty())
            put("album", st.currentAlbum ?: stored?.album.orEmpty())
            put("duration", st.durationMs.takeIf { it > 0 } ?: stored?.durationMs ?: 0L)
            stored?.takeIf { it.cueEndMs > it.cueStartMs }?.let { put("cueStart", it.cueStartMs); put("cueEnd", it.cueEndMs) }
            put("position", st.estimatedPosition())
            put("playing", st.playWhenReady)
            put("gen", session.seekGen)
            document?.let { put("lyrics", TvLinkProtocol.encodeLyrics(it)) }
        })
    }

    private fun onLyrics(session: Session, document: LyricsDocument) {
        val key = session.sentKey ?: return
        if (document.trackId != session.sentId || document === session.sentLyrics) return
        session.sentLyrics = document
        session.post(TvLinkProtocol.message("lyrics") {
            put("key", key)
            put("lyrics", TvLinkProtocol.encodeLyrics(document))
        })
    }

    private fun receive(session: Session, message: JSONObject) {
        when (message.optString("t")) {
            "status" -> {
                if (message.optString("key") != session.sentKey || message.optInt("gen") < session.seekGen) return
                val tvPlaying = message.optBoolean("playing")
                val tvReady = message.optBoolean("ready")
                _state.update { it.copy(tvPlaying = tvPlaying, tvBuffering = tvPlaying && !tvReady) }
                val st = playback.state.value
                val now = SystemClock.elapsedRealtime()
                if (!tvReady || !tvPlaying || !st.playWhenReady || st.playbackState != Player.STATE_READY) return
                if (now - session.correctionAt < 3_000L) return
                val tvPosition = message.optLong("position")
                if (abs(st.estimatedPosition(now) - tvPosition) <= 700L) return
                val target = tvPosition + 60L
                session.correctionTarget = target
                session.correctionAt = now
                playback.seekToDirect(target)
            }
            "remote" -> when (message.optString("action")) {
                "toggle" -> playback.togglePlayPause()
                "play" -> playback.play()
                "pause" -> playback.pause()
                "next" -> playback.skipNext()
                "previous" -> playback.skipPrevious()
                "seekBy" -> {
                    val st = playback.state.value
                    val target = st.estimatedPosition() + message.optLong("delta")
                    playback.seekTo(if (st.durationMs > 0) target.coerceIn(0L, st.durationMs - 500L) else target.coerceAtLeast(0L))
                }
            }
        }
    }

    private companion object {
        const val TAG = "OlbyineTvLink"
    }
}
