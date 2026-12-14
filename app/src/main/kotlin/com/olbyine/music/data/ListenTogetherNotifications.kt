package com.olbyine.music.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class MiniNotificationSettings(
    val socketFactory: () -> Socket = { Socket() },
    val addressFactory: () -> InetSocketAddress = { InetSocketAddress("link-music-main.netease.im", 8080) },
    val publicKey: PublicKey? = null,
    val keyFactory: () -> ByteArray = { ByteArray(16).also { SecureRandom().nextBytes(it) } },
    val loginTimeoutMillis: Long = 12000,
    val totalTimeoutMillis: Long = 120000,
    val heartbeatMillis: Long = 10000,
)

class ListenTogetherNotifications internal constructor(private val settings: MiniNotificationSettings) {
    constructor() : this(MiniNotificationSettings())

    private val stateLock = Any()
    private var used = false
    private var closed = false
    private var activeSocket: Socket? = null
    private var activeJob: Job? = null

    suspend fun match(accId: String, token: String, start: suspend () -> Long): String {
        require(accId.isNotBlank() && accId.length <= 1024 && token.isNotBlank() && token.length <= 4096) { "未取得有效的网易云通知凭据" }
        return coroutineScope {
            val owner = currentCoroutineContext().job
            synchronized(stateLock) {
                check(!closed && !used) { "匹配通知连接已关闭" }
                used = true
                activeJob = owner
            }
            try {
                withTimeoutOrNull(settings.totalTimeoutMillis.coerceIn(1, 120000)) {
                    awaitRoom(accId, token, start)
                } ?: throw IOException("匹配超时，请重试或换一首歌")
            } finally {
                val socket = synchronized(stateLock) {
                    closed = true
                    activeJob = null
                    activeSocket.also { activeSocket = null }
                }
                closeSocket(socket)
            }
        }
    }

    private suspend fun awaitRoom(accId: String, token: String, start: suspend () -> Long): String = coroutineScope {
        val socket = settings.socketFactory()
        synchronized(stateLock) {
            if (closed) {
                closeSocket(socket)
                throw CancellationException("匹配已取消")
            }
            activeSocket = socket
        }
        val closeOnCancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { closeSocket(socket) }
        }
        val notices = Channel<MiniTimedNotice>(16, BufferOverflow.DROP_OLDEST)
        val authenticated = CompletableDeferred<Unit>()
        var protocol: MiniNotificationProtocol? = null
        var reader: Job? = null
        var heartbeat: Job? = null
        try {
            val wire = withContext(Dispatchers.IO) {
                MiniNotificationProtocol(accId, token, settings.keyFactory(), settings.publicKey ?: officialMiniPublicKey, UUID.randomUUID().toString(),
                    { bytes -> socket.getOutputStream().write(bytes) },
                    { authenticated.complete(Unit) },
                    { notice -> notices.trySend(notice); Unit },
                )
            }
            protocol = wire
            reader = launch(Dispatchers.IO) {
                try {
                    socket.tcpNoDelay = true
                    val address = resolveMiniAddress(settings.addressFactory)
                    currentCoroutineContext().ensureActive()
                    socket.connect(address, settings.loginTimeoutMillis.coerceIn(1, 12000).toInt())
                    currentCoroutineContext().ensureActive()
                    socket.getOutputStream().write(wire.handshake)
                    val input = socket.getInputStream()
                    val buffer = ByteArray(8192)
                    while (isActive) {
                        val count = input.read(buffer)
                        currentCoroutineContext().ensureActive()
                        if (count < 0) throw IOException("匹配通知连接已断开，请重试")
                        if (count > 0) wire.receive(buffer.copyOf(count))
                    }
                } catch (error: IOException) {
                    currentCoroutineContext().ensureActive()
                    throw IOException(error.message?.takeIf { it.startsWith("匹配通知") } ?: "无法连接网易云匹配通知服务，请检查网络后重试", error)
                }
            }
            val loggedIn = withTimeoutOrNull(settings.loginTimeoutMillis.coerceIn(1, 12000)) { authenticated.await(); true } ?: false
            if (!loggedIn) throw IOException("连接匹配通知服务超时，请重试")
            heartbeat = launch(Dispatchers.IO) {
                while (isActive) {
                    delay(settings.heartbeatMillis.coerceAtLeast(1))
                    wire.heartbeat()
                }
            }
            currentCoroutineContext().ensureActive()
            val minimumTime = start()
            require(minimumTime > 0) { "匹配启动时间无效" }
            while (true) {
                val timed = notices.receive()
                if (timed.timestamp < minimumTime.toDouble()) continue
                when (val notice = timed.notice) {
                    is MiniMatchNotice.Ready -> return@coroutineScope notice.roomId
                    is MiniMatchNotice.Failed -> throw IOException("官方匹配未成功（${notice.reason}），请重试或换一首歌")
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw IllegalStateException("匹配通知连接已关闭")
        } finally {
            reader?.cancel()
            heartbeat?.cancel()
            closeSocket(socket)
            withContext(NonCancellable) {
                reader?.join()
                heartbeat?.join()
                closeOnCancellation.cancelAndJoin()
            }
            protocol?.clear()
            notices.cancel()
        }
    }

    fun close() {
        val state = synchronized(stateLock) {
            if (closed) return
            closed = true
            activeJob to activeSocket
        }
        state.first?.cancel(CancellationException("匹配已取消"))
        closeSocket(state.second)
    }
}

private val miniAddressResolver = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "music-mini-resolver").apply { isDaemon = true }
}

private suspend fun resolveMiniAddress(factory: () -> InetSocketAddress): InetSocketAddress = suspendCancellableCoroutine { continuation ->
    val task = miniAddressResolver.submit {
        try {
            val address = factory()
            continuation.resume(address)
        } catch (error: Exception) {
            continuation.resumeWithException(error)
        }
    }
    continuation.invokeOnCancellation { task.cancel(true) }
}

private fun closeSocket(socket: Socket?) {
    try { socket?.close() } catch (_: IOException) {}
}

private val officialMiniPublicKey: PublicKey by lazy {
    KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode("MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQCBxLuL8+xpQSddSnSvPkvNOHdcr5Euqw+kkOSzO/buDMheCfFILRC/v5+nv8BsL7/YZWVpDA8sIBTxfNRqSCu0uLjlbJqT/sMnPT1xxdQrkb1HSnuSyTbZbqaInQ13tBE2SfcAhsQZJJ1hKQSE2QyKOMxQPhP583qcsIhDbdExvwIDAQAB")))
}

private const val MUSIC_MINI_APP_KEY = "688ebe2a6a7da3d1125936d9ee8b0966"

internal data class MiniTimedNotice(val timestamp: Double, val notice: MiniMatchNotice)

internal class MiniNotificationProtocol(
    accId: String,
    token: String,
    key: ByteArray,
    publicKey: PublicKey,
    installationId: String,
    private val write: (ByteArray) -> Unit,
    private val onAuthenticated: () -> Unit,
    private val onNotice: (MiniTimedNotice) -> Unit,
) {
    private val encrypt = MiniNotificationCodec.StreamCipher(key)
    private val decrypt = MiniNotificationCodec.StreamCipher(key)
    private val reader = MiniNotificationCodec.FrameReader()
    private val writeLock = Any()
    private val seen = LinkedHashSet<Long>()
    private var serial = 2
    @Volatile private var authenticated = false
    private var login: ByteArray? = MiniNotificationCodec.frame(2, 2, serial, MiniNotificationCodec.properties(mapOf(
        3 to 64, 6 to 6, 8 to 0, 9 to 1, 18 to MUSIC_MINI_APP_KEY,
        19 to accId.lowercase(Locale.ROOT), 25 to "music-party", 26 to installationId, 1000 to token,
    )))
    val handshake: ByteArray

    init {
        val plaintext = MiniNotificationCodec.properties(mapOf(0 to key)) + requireNotNull(login)
        try {
            val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.ENCRYPT_MODE, publicKey) }
            val encrypted = ByteArrayOutputStream()
            var offset = 0
            while (offset < plaintext.size) {
                val count = minOf(117, plaintext.size - offset)
                encrypted.write(rsa.doFinal(plaintext, offset, count))
                offset += count
            }
            handshake = MiniNotificationCodec.frame(1, 5, 1, MiniNotificationCodec.properties(mapOf(
                0 to 6, 1 to 0, 2 to 0, 3 to 1, 4 to 1, 7 to 0, 8 to MUSIC_MINI_APP_KEY,
            )) + encrypted.toByteArray())
        } finally {
            plaintext.fill(0)
            key.fill(0)
        }
    }

    fun receive(bytes: ByteArray) {
        for (frame in reader.push(decrypt.transform(bytes))) receive(MiniNotificationCodec.packet(frame), 0)
    }

    private fun receive(value: MiniNotificationCodec.Packet, depth: Int) {
        require(depth <= 3) { "匹配通知包装无效" }
        when {
            value.service == 1 && value.command == 5 -> synchronized(writeLock) {
                val pending = login
                if (value.status != 200 || pending == null) throw IOException("匹配通知握手失败（${value.status}）")
                try {
                    write(encrypt.transform(pending))
                } finally {
                    pending.fill(0)
                    login = null
                }
            }
            value.service == 2 && value.command == 2 -> {
                if (value.status != 200 || login != null) throw IOException("匹配通知登录失败（${value.status}）")
                if (!authenticated) {
                    authenticated = true
                    onAuthenticated()
                }
            }
            value.service == 2 && value.command == 5 -> throw IOException("匹配通知连接已在其他设备关闭，请重试")
            value.service == 4 && value.command in listOf(1, 2, 10, 11) && authenticated -> {
                val inner = MiniNotificationCodec.embedded(value.body, if (value.command == 2) 0 else 1)
                if (inner.packet.service == 7 && inner.packet.command == 3 && inner.deliveryId > 0) send(4, 3, inner.id + inner.header)
                if (inner.deliveryId <= 0) receive(inner.packet, depth + 1) else if (inner.deliveryId !in seen) {
                    if (seen.size >= 128) seen.remove(seen.first())
                    seen += inner.deliveryId
                    receive(inner.packet, depth + 1)
                }
            }
            value.service == 7 && value.command == 3 && authenticated -> {
                val fields = MiniNotificationCodec.readProperties(value.body)
                val notice = parseMiniMatchNotice(fields[5]) ?: return
                val timestamp = miniTimestamp(fields[0]) ?: return
                if (timestamp.isFinite() && timestamp > 0) onNotice(MiniTimedNotice(timestamp, notice))
            }
        }
    }

    private fun send(service: Int, command: Int, body: ByteArray = ByteArray(0)) = synchronized(writeLock) {
        serial = serial % 998 + 1
        write(encrypt.transform(MiniNotificationCodec.frame(service, command, serial, body)))
    }

    fun heartbeat() {
        if (authenticated) send(1, 2)
    }

    fun clear() = synchronized(writeLock) {
        login?.fill(0)
        login = null
        authenticated = false
        seen.clear()
    }
}

private val MINI_DECIMAL_NUMBER = Regex("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[eE][+-]?[0-9]+)?")

private fun miniTimestamp(value: String?): Double? {
    val number = value?.trim { it.isWhitespace() || it == '\uFEFF' } ?: return null
    if (MINI_DECIMAL_NUMBER.matches(number)) return number.toDoubleOrNull()
    val radix = when (number.take(2).lowercase(Locale.ROOT)) {
        "0x" -> 16
        "0o" -> 8
        "0b" -> 2
        else -> return null
    }
    val digits = number.drop(2)
    if (digits.isEmpty() || digits.any { it.digitToIntOrNull(radix) == null || it.code > 127 }) return null
    return BigInteger(digits, radix).toDouble()
}

internal sealed interface MiniMatchNotice {
    data class Ready(val roomId: String) : MiniMatchNotice
    data class Failed(val reason: String) : MiniMatchNotice
}

internal fun parseMiniMatchNotice(content: Any?): MiniMatchNotice? {
    val envelope = miniRecord(content) ?: return null
    val type = envelope["msgType"] as? Number ?: return null
    if (type.toDouble() !in listOf(132.0, 133.0) || envelope["bizType"] != "music_listenTogether_multi_match_song") return null
    val event = miniRecord(envelope["serverExt"]) ?: return null
    val data = miniRecord(event["data"]) ?: return null
    return when (event["subType"]) {
        "STRANGER_MULTI_MATCH_WAIT_ACK" -> {
            val room = data["roomId"] as? String ?: return null
            if (room.length !in 1..128 || room.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '_' && it != '-' }) null else MiniMatchNotice.Ready(room)
        }
        "STRANGER_MULTI_MATCH_FAILED" -> MiniMatchNotice.Failed((data["failedType"] as? String)?.take(100) ?: "MATCH_FAILED")
        else -> null
    }
}

private fun miniRecord(value: Any?): Map<*, *>? = if (value is String) {
    try {
        MiniJsonReader(value).parse() as? Map<*, *>
    } catch (_: IllegalArgumentException) {
        null
    }
} else value as? Map<*, *>

private class MiniJsonReader(private val source: String) {
    private var position = 0

    fun parse(): Any? {
        require(source.length <= MiniNotificationCodec.MAX_FRAME) { "通知数据过大" }
        val value = value(0)
        whitespace()
        require(position == source.length) { "通知JSON无效" }
        return value
    }

    private fun whitespace() {
        while (position < source.length && source[position] in " \t\r\n") position++
    }

    private fun consume(character: Char): Boolean {
        whitespace()
        return if (position < source.length && source[position] == character) {
            position++
            true
        } else false
    }

    private fun value(depth: Int): Any? {
        require(depth <= 32) { "通知JSON嵌套过深" }
        whitespace()
        require(position < source.length) { "通知JSON不完整" }
        return when (source[position]) {
            '{' -> {
                position++
                val result = LinkedHashMap<String, Any?>()
                if (!consume('}')) {
                    do {
                        whitespace()
                        val key = string()
                        require(consume(':')) { "通知JSON无效" }
                        result[key] = value(depth + 1)
                    } while (consume(','))
                    require(consume('}')) { "通知JSON无效" }
                }
                result
            }
            '[' -> {
                position++
                val result = ArrayList<Any?>()
                if (!consume(']')) {
                    do { result += value(depth + 1) } while (consume(','))
                    require(consume(']')) { "通知JSON无效" }
                }
                result
            }
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> {
                val number = NUMBER.find(source, position)
                require(number != null && number.range.first == position) { "通知JSON数字无效" }
                position = number.range.last + 1
                number.value.toDouble()
            }
        }
    }

    private fun literal(text: String, result: Any?): Any? {
        require(source.startsWith(text, position)) { "通知JSON无效" }
        position += text.length
        return result
    }

    private fun string(): String {
        require(position < source.length && source[position++] == '"') { "通知JSON字符串无效" }
        val result = StringBuilder()
        while (position < source.length) {
            val character = source[position++]
            if (character == '"') return result.toString()
            require(character >= ' ') { "通知JSON字符串无效" }
            if (character != '\\') result.append(character) else {
                require(position < source.length) { "通知JSON不完整" }
                result.append(when (val escaped = source[position++]) {
                    '"', '\\', '/' -> escaped
                    'b' -> '\b'
                    'f' -> '\u000c'
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    'u' -> {
                        require(position + 4 <= source.length) { "通知JSON不完整" }
                        val hex = source.substring(position, position + 4)
                        require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) { "通知JSON转义无效" }
                        position += 4
                        hex.toInt(16).toChar()
                    }
                    else -> throw IllegalArgumentException("通知JSON转义无效")
                })
            }
        }
        throw IllegalArgumentException("通知JSON不完整")
    }

    companion object {
        private val NUMBER = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
    }
}
