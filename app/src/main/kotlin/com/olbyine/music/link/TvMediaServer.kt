package com.olbyine.music.link

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import com.olbyine.music.diagnostics.VerboseLog
import com.olbyine.music.playback.LinkAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * 手机上的小型 HTTP 服务，把正在投放的歌转给电视。
 *
 * 取流走播放服务自己的通道，所以本地文件、WebDAV、网易云、SoundCloud、洛雪源都不用在电视上再登录一遍。
 * 地址里带一段随机密钥，而且只接受已配对那台电视的连接。
 */
@OptIn(UnstableApi::class)
internal class TvMediaServer(private val context: Context, private val allowed: InetAddress) {
    private class Entry(val uri: String, val mime: String?, val artwork: String?)

    val secret: String = ByteArray(12).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val entries = ConcurrentHashMap<String, Entry>()
    private val order = ArrayDeque<String>()
    private var server: ServerSocket? = null
    private var job: Job? = null
    val port: Int get() = server?.localPort ?: 0

    fun start(scope: CoroutineScope) {
        val socket = ServerSocket(0)
        server = socket
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { runCatching { serve(client) }.onFailure { VerboseLog.w(TAG, "转发失败：${it.message}") }; runCatching { client.close() } }
            }
        }
    }

    fun stop() {
        job?.cancel()
        runCatching { server?.close() }
        server = null
        entries.clear()
    }

    /** 记下一首要转发的歌，只保留最近几首，旧地址自然失效。 */
    @Synchronized
    fun register(key: String, uri: String, mime: String?, artwork: String?) {
        entries[key] = Entry(uri, mime, artwork)
        order.addLast(key)
        while (order.size > 4) entries.remove(order.removeFirst())
    }

    private fun serve(client: Socket) {
        if (client.inetAddress != allowed && !client.inetAddress.isLoopbackAddress) return
        client.soTimeout = 30_000
        client.tcpNoDelay = true
        val input = client.getInputStream()
        val requestLine = readLine(input) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0).orEmpty()
        val target = parts.getOrNull(1).orEmpty()
        val out = BufferedOutputStream(client.getOutputStream(), 64 * 1024)
        if (method != "GET" && method != "HEAD") return respond(out, "405 Method Not Allowed")
        val segments = target.removePrefix("/").split('/', limit = 4)
        if (segments.size < 3 || segments[1] != secret) return respond(out, "404 Not Found")
        val entry = entries[segments[2]] ?: return respond(out, "404 Not Found")
        val source = when (segments[0]) {
            "m" -> {
                val rest = segments.getOrNull(3).orEmpty()
                if (rest.isEmpty() || rest == "a" || rest == entry.uri.substringAfterLast('/')) entry.uri
                else runCatching { java.net.URI(entry.uri).resolve(rest).toString() }.getOrNull() ?: return respond(out, "404 Not Found")
            }
            "art" -> entry.artwork ?: return respond(out, "404 Not Found")
            else -> return respond(out, "404 Not Found")
        }
        if (segments[0] == "art") return serveArtwork(out, source, method == "HEAD")
        val range = headers["range"]?.let { RANGE.find(it) }
        val start = range?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val end = range?.groupValues?.get(2)?.toLongOrNull()
        val factory = LinkAudio.streamFactory ?: DefaultDataSource.Factory(context)
        val dataSource = factory.createDataSource()
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(source))
            .setPosition(start)
            .setLength(if (end != null && end >= start) end - start + 1 else C.LENGTH_UNSET.toLong())
            .build()
        val length = try {
            dataSource.open(spec)
        } catch (error: Exception) {
            runCatching { dataSource.close() }
            VerboseLog.w(TAG, "打开失败：${error.message}")
            return respond(out, "502 Bad Gateway")
        }
        try {
            val mime = when {
                source.substringBefore('?').endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
                !entry.mime.isNullOrBlank() && source == entry.uri -> entry.mime
                else -> "application/octet-stream"
            }
            val known = length != C.LENGTH_UNSET.toLong()
            val head = StringBuilder()
            if (range != null) {
                head.append("HTTP/1.1 206 Partial Content\r\n")
                if (known) head.append("Content-Range: bytes $start-${start + length - 1}/${if (end == null) (start + length).toString() else "*"}\r\n")
            } else {
                head.append("HTTP/1.1 200 OK\r\n")
            }
            if (known) head.append("Content-Length: $length\r\n")
            head.append("Content-Type: $mime\r\nAccept-Ranges: bytes\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (method == "GET") {
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = dataSource.read(buffer, 0, buffer.size)
                    if (read == C.RESULT_END_OF_INPUT) break
                    out.write(buffer, 0, read)
                }
            }
            out.flush()
        } finally {
            runCatching { dataSource.close() }
        }
    }

    private fun serveArtwork(out: OutputStream, artwork: String, head: Boolean) {
        val bytes = runCatching {
            context.contentResolver.openInputStream(Uri.parse(artwork))?.use { it.readBytes() }
        }.getOrNull() ?: return respond(out, "404 Not Found")
        out.write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nContent-Type: image/*\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        if (!head) out.write(bytes)
        out.flush()
    }

    private fun respond(out: OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (true) {
            val byte = input.read()
            if (byte < 0) return if (line.isEmpty()) null else line.toString()
            if (byte == '\n'.code) return line.toString().trimEnd('\r')
            if (line.length > 8192) return null
            line.append(byte.toChar())
        }
    }

    private companion object {
        const val TAG = "OlbyineTvLink"
        val RANGE = Regex("bytes=(\\d+)-(\\d*)")
    }
}
