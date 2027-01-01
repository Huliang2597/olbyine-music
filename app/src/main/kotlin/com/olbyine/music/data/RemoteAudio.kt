package com.olbyine.music.data

import android.media.MediaDataSource
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 服务器明确拒绝了，重试也没用 */
internal open class RemoteException(message: String) : IOException(message)

/** 网盘和 NAS 共用的连接：连接一直复用；服务器嫌太快（429 / 503）时大家一起等一会儿再试 */
internal object RemoteHttp {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()
    private val quietUntil = AtomicLong(0L)
    private const val ATTEMPTS = 4
    private const val BUSY_ATTEMPTS = 8

    /** 服务器出错或限流时自动重试，最后一次的结果原样交给 [use]；连不上时最多试 [connects] 次 */
    fun <T> call(request: Request, connects: Int = ATTEMPTS, use: (Response) -> T): T {
        var attempt = 0
        var refused = 0
        val address = request.url.host
        LocalNetwork.awaitFor(address)
        while (true) {
            // 错开一点再继续，免得同时醒来又挤在一起
            (quietUntil.get() - System.currentTimeMillis()).takeIf { it > 0L }?.let { Thread.sleep(it + (0L..300L).random()) }
            attempt++
            try {
                client.newCall(request).execute().use { response ->
                    val busy = response.code == 429 || response.code == 503
                    if (busy) { refused++; attempt-- }
                    val retry = if (busy) refused < BUSY_ATTEMPTS else response.code in RETRYABLE && attempt < ATTEMPTS
                    if (!retry) return use(response)
                    val wait = response.header("Retry-After")?.trim()?.toLongOrNull()?.let { it.coerceIn(1L, 20L) * 1_000L } ?: pause(if (busy) refused else attempt)
                    if (busy) quietUntil.accumulateAndGet(System.currentTimeMillis() + wait, ::maxOf) else Thread.sleep(wait)
                }
            } catch (error: RemoteException) {
                throw error
            } catch (error: IOException) {
                if (attempt >= connects || !LocalNetwork.allowed()) throw LocalNetwork.explain(address, error)
                Thread.sleep(pause(attempt))
            }
        }
    }

    private fun pause(attempt: Int) = 400L shl (attempt - 1).coerceIn(0, 4)

    private val RETRYABLE = setOf(500, 502, 504)
}

/**
 * 按需读取网络上的音频：只下载读标签真正要用到的几小段，封面图片和填充区直接当成空白跳过，
 * 所以一首几十 MB 的歌通常只要一两次小请求。跳转后的真实地址也会记住，不用每次都再绕一圈。
 */
internal class RemoteAudio(
    url: String,
    private val headers: Map<String, String>,
    /** 要不要封面图片；不要时当成空白跳过 */
    private val withPictures: Boolean = false,
    /** 一边放一边读：内容要一字不差，读过的只留最近几兆 */
    private val streaming: Boolean = false,
) : MediaDataSource() {
    private val origin: HttpUrl = url.toHttpUrl()
    private var target: HttpUrl = origin
    private val blocks = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > if (streaming) KEPT_STREAMING else KEPT
    }
    private val holes = ArrayList<LongRange>()
    private val pictures = ArrayList<LongRange>()
    private var window = 1
    private var expected = -1L

    var length = -1L
        private set

    /** 读取过程中遇到的网络错误；系统解析器只会报一个笼统的失败 */
    @Volatile var failure: IOException? = null
        private set

    /** 服务器不支持只读一部分 */
    class NoRangeException : RemoteException("服务器不支持分段读取")

    init {
        fetch(0L)
        if (!streaming) runCatching { planHoles() }
        runCatching { pictures.take(2).forEach(::prefetch) }
    }

    /** 封面的位置已经知道了，一次取完 */
    private fun prefetch(range: LongRange) {
        val blocksNeeded = (range.first / BLOCK..range.last / BLOCK).filter { it !in blocks }
        if (blocksNeeded.isEmpty() || range.last - range.first > MAX_PICTURE) return
        val start = blocksNeeded.first() * BLOCK
        store(blocksNeeded.first(), download(start, minOf((blocksNeeded.last() + 1) * BLOCK, length) - 1))
    }

    private fun store(index: Long, bytes: ByteArray) {
        var at = 0
        var block = index
        while (at < bytes.size) {
            val next = minOf(at + BLOCK, bytes.size)
            blocks[block++] = bytes.copyOfRange(at, next)
            at = next
        }
        expected = block
    }

    /** 音频自带的封面；没有时返回 null，网络出错时抛出异常 */
    fun picture(context: android.content.Context, name: String): ByteArray? {
        val retriever = android.media.MediaMetadataRetriever()
        val system = try {
            retriever.setDataSource(this)
            retriever.embeddedPicture
        } catch (_: RuntimeException) {
            null
        } finally {
            runCatching { retriever.release() }
        }
        failure?.let { throw it }
        if (system != null) return system
        // 系统读不了的格式自己找
        val own = runCatching {
            when (name.substringAfterLast('.', "").lowercase()) {
                in com.olbyine.music.playback.HiResProbe.EXTENSIONS ->
                    com.olbyine.music.playback.HiResProbe.read(com.olbyine.music.playback.RandomReader(length) { buffer, at -> read(at, buffer.remaining()).also(buffer::put).size })?.picture
                "aif", "aiff", "aifc" -> com.olbyine.music.playback.AiffTags.read(stream().buffered())?.picture
                else -> null
            }
        }.getOrNull() ?: if (name.substringAfterLast('.', "").lowercase() in SYSTEM_READS) null
        else com.olbyine.music.playback.FfmpegAudio.probe(context, android.net.Uri.EMPTY, name, this)?.cover
        failure?.let { throw it }
        return own
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position < 0 || position >= length) return -1
        val count = minOf(size.toLong(), length - position).toInt()
        var done = 0
        while (done < count) {
            val at = position + done
            val hole = holes.firstOrNull { at in it }
            if (hole != null) {
                val n = minOf((count - done).toLong(), hole.last + 1 - at).toInt()
                buffer.fill(0, offset + done, offset + done + n)
                done += n
                continue
            }
            val block = blocks[at / BLOCK] ?: run { fetch(at / BLOCK); blocks.getValue(at / BLOCK) }
            val from = (at % BLOCK).toInt()
            var n = minOf(count - done, block.size - from)
            if (n <= 0) break
            holes.forEach { if (it.first > at) n = minOf(n.toLong(), it.first - at).toInt() }
            block.copyInto(buffer, offset + done, from, from + n)
            done += n
        }
        return if (done == 0) -1 else done
    }

    override fun getSize(): Long = length

    override fun close() = Unit

    fun read(position: Long, count: Int): ByteArray {
        val bytes = ByteArray(minOf(count.toLong(), (length - position).coerceAtLeast(0L)).toInt())
        val got = readAt(position, bytes, 0, bytes.size)
        return if (got == bytes.size) bytes else bytes.copyOf(got.coerceAtLeast(0))
    }

    fun stream(): InputStream = object : InputStream() {
        private var position = 0L
        private val one = ByteArray(1)
        override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        override fun read(buffer: ByteArray, offset: Int, size: Int): Int =
            readAt(position, buffer, offset, size).also { if (it > 0) position += it }
        override fun skip(count: Long): Long = count.coerceIn(0L, (length - position).coerceAtLeast(0L)).also { position += it }
        override fun available(): Int = (length - position).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** 取 [index] 起的一段；一直往后顺着读时逐次加大，免得来回太多趟 */
    private fun fetch(index: Long) {
        window = if (index == expected) (window * 2).coerceAtMost(MAX_WINDOW) else 1
        val start = index * BLOCK
        var end = start + window.toLong() * BLOCK
        if (length >= 0) end = minOf(end, length)
        for (next in index + 1 until index + window) if (next in blocks) { end = minOf(end, next * BLOCK); break }
        holes.forEach { if (it.first >= start + BLOCK) end = minOf(end, (it.first + BLOCK - 1) / BLOCK * BLOCK) }
        val bytes = try {
            download(start, end - 1)
        } catch (error: IOException) {
            failure = error
            throw error
        }
        store(index, bytes)
    }

    private fun download(from: Long, to: Long): ByteArray {
        while (true) {
            val direct = target != origin
            val request = Request.Builder().url(target)
                .header("Range", "bytes=$from-$to")
                .header("Accept-Encoding", "identity")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                // 跳转到别的主机后不再带账号密码
                .apply { if (target.host == origin.host && target.port == origin.port && target.scheme == origin.scheme) headers.forEach { (name, value) -> header(name, value) } }
                .build()
            try {
                return RemoteHttp.call(request) { response ->
                    when (response.code) {
                        206 -> {
                            val total = response.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
                            if (total != null) length = total else if (length < 0) throw NoRangeException()
                            val bytes = response.body?.bytes() ?: ByteArray(0)
                            if (bytes.size.toLong() != minOf(to + 1, length) - from) throw IOException("数据不完整")
                            target = response.request.url
                            bytes
                        }
                        200 -> {
                            val total = response.body?.contentLength() ?: -1L
                            // 文件本来就小，一次给全了也能用
                            if (from != 0L || total < 0 || total > to + 1) throw NoRangeException()
                            length = total
                            response.body!!.bytes()
                        }
                        401 -> throw RemoteException("用户名或密码不对")
                        404 -> throw RemoteException("文件不存在")
                        else -> throw RemoteException("服务器返回 HTTP ${response.code}")
                    }
                }
            } catch (error: NoRangeException) {
                throw error
            } catch (error: IOException) {
                // 记住的真实地址可能过期了，从原地址重新走一遍
                if (!direct) throw error
                target = origin
            }
        }
    }

    /** 找出文件头里的封面和填充区，这些不用下载 */
    private fun planHoles() {
        val head = read(0, 10)
        var audio = 0L
        if (head.size == 10 && head.ascii(0, 3) == "ID3") {
            audio = 10L + synchsafe(head, 6)
            // 整个标签做过「去同步」时长度对不上，老老实实读
            if (head[5].toInt() and 0xC0 == 0) planId3(head[3].toInt(), minOf(audio, length))
        }
        if (read(audio, 4).let { it.size == 4 && it.ascii(0, 4) == "fLaC" }) planFlac(audio + 4)
    }

    private fun planId3(version: Int, end: Long) {
        val idLength = if (version == 2) 3 else 4
        val headerSize = if (version == 2) 6 else 10
        if (version !in 2..4) return
        fun isFrame(at: Long): Boolean {
            if (at == end) return true
            if (at + headerSize > end) return false
            val id = read(at, idLength)
            return id.all { it == 0.toByte() } || id.all { it.toInt().toChar() in 'A'..'Z' || it.toInt().toChar() in '0'..'9' }
        }
        var at = 10L
        while (at + headerSize <= end) {
            val frame = read(at, headerSize)
            if (frame[0] == 0.toByte()) {
                hole(at + headerSize, end)
                return
            }
            val plain = if (version == 2) ((frame[3].toInt() and 0xFF) shl 16) or ((frame[4].toInt() and 0xFF) shl 8) or (frame[5].toInt() and 0xFF)
            else ((frame[4].toInt() and 0xFF) shl 24) or ((frame[5].toInt() and 0xFF) shl 16) or ((frame[6].toInt() and 0xFF) shl 8) or (frame[7].toInt() and 0xFF)
            val body = at + headerSize
            // 有些软件写 v2.4 时长度没按规范编码，两种都试，后面能接上的才算数
            val size = (if (version == 4) listOf(synchsafe(frame, 4), plain) else listOf(plain))
                .firstOrNull { it > 0 && body + it <= end && isFrame(body + it) } ?: return
            val id = frame.ascii(0, idLength)
            if (id == "APIC" || id == "PIC") picture(body, body + size)
            at = body + size
        }
    }

    private fun planFlac(first: Long) {
        var at = first
        repeat(128) {
            val header = read(at, 4)
            if (header.size < 4) return
            val size = ((header[1].toInt() and 0xFF) shl 16) or ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
            val type = header[0].toInt() and 0x7F
            if (type == 6) picture(at + 4, at + 4 + size)
            if (type == 1) hole(at + 4, at + 4 + size)
            at += 4 + size
            if (header[0].toInt() and 0x80 != 0) {
                // 时长、采样率都写在文件头里，后面的音频数据用不着
                hole(at, length)
                return
            }
        }
    }

    private fun picture(from: Long, until: Long) {
        if (withPictures) { if (until > from) pictures += from until until } else hole(from + KEEP, until)
    }

    private fun hole(from: Long, until: Long) {
        if (until > from) holes += from until until
    }

    private fun ByteArray.ascii(from: Int, count: Int) = String(this, from, count, Charsets.ISO_8859_1)

    private fun synchsafe(bytes: ByteArray, at: Int) = ((bytes[at].toInt() and 0x7F) shl 21) or ((bytes[at + 1].toInt() and 0x7F) shl 14) or
        ((bytes[at + 2].toInt() and 0x7F) shl 7) or (bytes[at + 3].toInt() and 0x7F)

    private companion object {
        const val BLOCK = 64 * 1024
        const val MAX_WINDOW = 16
        const val KEPT_STREAMING = 64
        const val KEPT = 512
        /** 这些格式系统说没有封面就是真没有，不用再找一遍 */
        val SYSTEM_READS = setOf("mp3", "flac", "m4a")
        const val MAX_PICTURE = 16L * 1024 * 1024
        /** 封面块开头的类型、尺寸等照常读，只跳过图片本身 */
        const val KEEP = 512L
    }
}
