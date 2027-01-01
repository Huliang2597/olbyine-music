package com.olbyine.music.playback

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.olbyine.music.data.RemoteAudio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** libolbyineff.so 的入口，见 app/src/main/cpp/ff。 */
internal object FfmpegNative {
    val available: Boolean = runCatching { System.loadLibrary("olbyineff") }.isSuccess

    @JvmStatic external fun nativeOpen(fd: Int, ext: String?): Long
    @JvmStatic external fun nativeInfo(handle: Long): LongArray
    @JvmStatic external fun nativeCodec(handle: Long): String
    @JvmStatic external fun nativeSeek(handle: Long, frame: Long): Int
    @JvmStatic external fun nativeRead(handle: Long, buffer: ByteArray, offset: Int, length: Int): Int
    @JvmStatic external fun nativeClose(handle: Long)
    @JvmStatic external fun nativeProbe(fd: Int, ext: String?): Array<Any?>?
}

/** FFmpeg 读出来的格式和标签 */
internal data class FfmpegTags(
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val bits: Int,
    val bitrate: Int,
    val codec: String,
    val format: String,
    val tags: Map<String, String>,
    val cover: ByteArray?,
) {
    fun tag(vararg keys: String): String? = keys.firstNotNullOfOrNull { tags[it]?.trim()?.takeIf(String::isNotEmpty) }
}

internal object FfmpegAudio {
    /** 交给 FFmpeg 解码的扩展名：安卓系统解不了，或者系统解码在部分机型上不可靠、不能拖动 */
    val EXTENSIONS = setOf(
        "tta", "tak", "wv", "mpc", "mp+", "mpp", "wma", "asf", "ra", "rm", "rma",
        "ac3", "eac3", "ec3", "dts", "dtshd", "dtsma", "thd", "mlp", "truehd",
        "mp2", "m1a", "m2a", "mpa", "mp1", "aac", "adts", "amr", "awb",
        "mka", "ogg", "oga", "opus", "caf", "w64", "au", "snd",
        // 游戏 / 主机 / 老设备的音频（内容是什么都交给 FFmpeg 按文件头识别）
        "aa3", "oma", "omg", "at3", "at9", "acb", "awb", "hca", "acm", "ads", "vag", "aud", "dsp", "idsp",
        "bcstm", "bfstm", "brstm", "bank", "bnk", "fsb", "wem", "xa", "xma", "xwb", "xwh", "sng",
        "wvc", "shn", "spx", "ogg_flac", "ogg_spx", "codec2", "usac", "damf", "ddp", "aifc",
        "it", "xm", "s3m", "mo3", "mt2", "mtm", "umx", "xi",
        // 没有文件头的裸流，按扩展名指定格式
        "aptx", "aptxhd", "dfpwm", "g722", "g723_1", "g726", "g729", "gsm", "sbc", "pcm", "raw",
    )

    /** 编码器名 → 显示名（FFmpeg 的解码器名，比如 mp3float / adpcm_ima_ws） */
    fun codecLabel(codec: String): String {
        val c = codec.lowercase(Locale.ROOT)
        return when {
            c.startsWith("mp3") -> "MP3"
            c.startsWith("mp2") -> "MP2"
            c.startsWith("mp1") -> "MP1"
            c == "aac_latm" -> "AAC LATM"
            c.startsWith("aac") -> "AAC"
            c.startsWith("ac3") -> "AC3"
            c == "eac3" -> "E-AC3"
            c == "dca" -> "DTS"
            c == "truehd" -> "TrueHD"
            c == "mlp" -> "MLP"
            c == "flac" -> "FLAC"
            c == "alac" -> "ALAC"
            c == "ape" -> "APE"
            c == "tta" -> "TTA"
            c == "tak" -> "TAK"
            c == "wavpack" -> "WavPack"
            c == "shorten" -> "Shorten"
            c == "vorbis" -> "Vorbis"
            c == "opus" -> "Opus"
            c == "speex" -> "Speex"
            c == "wmalossless" -> "WMA Lossless"
            c == "wmapro" -> "WMA Pro"
            c == "wmavoice" -> "WMA Voice"
            c.startsWith("wmav") -> "WMA"
            c == "mpc7" || c == "mpc8" -> "Musepack"
            c == "cook" -> "RealAudio Cook"
            c.startsWith("ra_") -> "RealAudio"
            c == "sipr" -> "RealAudio SIPR"
            c == "atrac3" -> "ATRAC3"
            c == "atrac3p" -> "ATRAC3plus"
            c == "atrac9" -> "ATRAC9"
            c == "atrac1" -> "ATRAC"
            c == "amrnb" -> "AMR-NB"
            c == "amrwb" -> "AMR-WB"
            c.startsWith("gsm") -> "GSM"
            c == "g722" -> "G.722"
            c == "g723_1" -> "G.723.1"
            c.startsWith("g726") -> "G.726"
            c == "g729" -> "G.729"
            c == "aptx" -> "aptX"
            c == "aptx_hd" -> "aptX HD"
            c == "sbc" -> "SBC"
            c == "dfpwm" -> "DFPWM"
            c == "hca" -> "HCA"
            c == "xma1" || c == "xma2" -> "XMA"
            c == "interplay_acm" -> "Interplay ACM"
            c.startsWith("pcm_f") -> "PCM 浮点"
            c.startsWith("pcm_alaw") -> "A-law"
            c.startsWith("pcm_mulaw") -> "μ-law"
            c.startsWith("pcm") -> "PCM"
            c.startsWith("adpcm_ima") -> "IMA ADPCM"
            c.startsWith("adpcm") -> "ADPCM"
            c.startsWith("dsd") -> "DSD"
            else -> c.uppercase(Locale.ROOT)
        }
    }

    /** 封装名 → 显示名（FFmpeg 的 demuxer 名，比如 "mov,mp4,m4a,3gp,3g2,mj2"） */
    fun formatLabel(format: String): String {
        val f = format.lowercase(Locale.ROOT)
        return when {
            f.startsWith("mov,") -> "MP4"
            f.startsWith("matroska") -> "Matroska"
            f == "asf" -> "ASF"
            f == "ogg" -> "Ogg"
            f == "wav" -> "WAV"
            f == "w64" -> "Wave64"
            f == "aiff" -> "AIFF"
            f == "caf" -> "CAF"
            f == "wv" -> "WavPack"
            f == "rm" -> "RealMedia"
            f == "kvag" -> "Simon & Schuster KVAG"
            f == "wsaud" -> "Westwood AUD"
            f == "dts" || f == "dtshd" -> "DTS"
            f in setOf("s16le", "s16be", "s24le", "s32le", "f32le", "u8") -> "裸 PCM"
            f == "mp3" -> "MPEG 音频"
            f == "aac" -> "ADTS"
            else -> f.substringBefore(',').uppercase(Locale.ROOT)
        }
    }

    /** 存进曲库 mime 列：audio/x-ffmpeg;codec=…;format=… —— 曲库里的格式标签按真实编码显示 */
    fun mimeOf(codec: String, format: String): String = "$MIME_PREFIX;codec=$codec;format=$format"

    fun codecOfMime(mime: String?): String? =
        mime?.takeIf { it.startsWith(MIME_PREFIX) }?.substringAfter("codec=", "")?.substringBefore(';')?.takeIf(String::isNotBlank)

    fun formatOfMime(mime: String?): String? =
        mime?.takeIf { it.startsWith(MIME_PREFIX) }?.substringAfter("format=", "")?.substringBefore(';')?.takeIf(String::isNotBlank)

    const val MIME_PREFIX = "audio/x-ffmpeg"

    fun extensionOf(name: String?): String? =
        name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.takeIf(String::isNotBlank)

    /** 正在打开的文件的扩展名（裸流靠它认格式） */
    fun extension(context: Context, uri: Uri): String? {
        val plain = uri.withoutFragment()
        return extensionOf(when (plain.scheme) {
            "file" -> plain.lastPathSegment
            "content" -> names.getOrPut(plain.toString()) { displayName(context, plain) ?: "" }
            "http", "https" -> plain.lastPathSegment
            else -> null
        })
    }

    /** 数据源把解出的 PCM 包成 WAV 交给播放器；用这个类型告诉提取器工厂只用 WAV 去解析 */
    const val WAV_MIME = "audio/x-olbyine-ffmpeg-wav"

    private val names = ConcurrentHashMap<String, String>()
    private val _codecs = MutableStateFlow<Map<String, String>>(emptyMap())
    /** 正在用 FFmpeg 播放的文件 → "封装/解码器"，音频信息里显示 */
    val codecs: StateFlow<Map<String, String>> = _codecs.asStateFlow()

    fun isFfmpegName(name: String?): Boolean =
        FfmpegNative.available && name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT) in EXTENSIONS

    fun handles(context: Context, uri: Uri): Boolean {
        if (!FfmpegNative.available) return false
        val plain = uri.withoutFragment()
        val name = when (plain.scheme) {
            "file" -> plain.lastPathSegment
            "content" -> names.getOrPut(plain.toString()) { displayName(context, plain) ?: "" }
            "http", "https" -> if (webDav()?.owns(plain.toString()) == true) plain.lastPathSegment else return false
            else -> return false
        }
        return isFfmpegName(name)
    }

    private fun webDav() = com.olbyine.music.OlbyineApplication.instance?.webDav

    /** 网盘里的文件没有本地句柄，让系统造一个：FFmpeg 读到哪里，就从网上取哪里 */
    private fun remoteFd(context: Context, remote: RemoteAudio): ParcelFileDescriptor {
        val thread = HandlerThread("remote-audio").apply { start() }
        return try {
            context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,
                object : ProxyFileDescriptorCallback() {
                    override fun onGetSize(): Long = remote.length

                    override fun onRead(offset: Long, size: Int, data: ByteArray): Int = try {
                        remote.readAt(offset, data, 0, size).coerceAtLeast(0)
                    } catch (_: IOException) {
                        throw ErrnoException("read", OsConstants.EIO)
                    }

                    override fun onRelease() {
                        thread.quitSafely()
                    }
                },
                Handler(thread.looper),
            )
        } catch (error: Throwable) {
            thread.quitSafely()
            throw error
        }
    }

    fun isRemote(uri: Uri) = uri.scheme == "http" || uri.scheme == "https"

    fun openFd(context: Context, uri: Uri): ParcelFileDescriptor {
        val plain = uri.withoutFragment()
        return if (isRemote(plain)) {
            val url = plain.toString()
            remoteFd(context, RemoteAudio(url, webDav()?.headersFor(url).orEmpty(), streaming = true))
        } else if (plain.scheme == "file") {
            ParcelFileDescriptor.open(File(plain.path ?: throw IOException("无效的文件路径")), ParcelFileDescriptor.MODE_READ_ONLY)
        } else {
            context.contentResolver.openFileDescriptor(plain, "r") ?: throw IOException("无法打开文件")
        }
    }

    /** [remote] 是已经打开的网盘文件 */
    fun probe(context: Context, uri: Uri, name: String? = null, remote: RemoteAudio? = null): FfmpegTags? {
        if (!FfmpegNative.available) return null
        val ext = extensionOf(name) ?: extension(context, uri)
        return runCatching {
            (if (remote != null) remoteFd(context, remote) else openFd(context, uri)).use { pfd ->
                val raw = FfmpegNative.nativeProbe(pfd.fd, ext) ?: return@use null
                val numbers = raw[0] as LongArray
                val tags = (raw[3] as? ByteArray)?.let(::decodeText).orEmpty()
                    .lineSequence()
                    .mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1) } }
                    // 值里原来的换行写成了 0x1E，只有歌词需要还原
                    .map { (key, value) -> key to value.replace('\u001E', if ("lyric" in key) '\n' else ' ') }
                    .toMap()
                FfmpegTags(
                    durationMs = numbers[0],
                    sampleRate = numbers[1].toInt(),
                    channels = numbers[2].toInt(),
                    bits = numbers[3].toInt(),
                    bitrate = numbers[4].coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    codec = raw[1] as? String ?: "",
                    format = raw[2] as? String ?: "",
                    tags = tags,
                    cover = raw[4] as? ByteArray,
                )
            }
        }.getOrNull()
    }

    internal fun playing(uri: Uri, codec: String?) {
        val key = uri.withoutFragment().toString()
        _codecs.value = if (codec == null) _codecs.value - key else _codecs.value + (key to codec)
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    /** 标签按 UTF-8 解，不合法就当 GBK（老的 WMA / APE 标签常见） */
    private fun decodeText(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        String(bytes, runCatching { Charset.forName("GBK") }.getOrDefault(Charsets.ISO_8859_1))
    }
}

internal fun Uri.withoutFragment(): Uri = if (fragment == null) this else buildUpon().fragment(null).build()

/**
 * 用 FFmpeg 把文件解成 PCM，再在前面补一个 WAV 头，交给播放器自带的 WAV 解析。
 * 这样定位、时长、无缝播放都走现成的逻辑；定位时按字节位置换算成采样帧，FFmpeg 那边精确对齐。
 */
@OptIn(UnstableApi::class)
internal class FfmpegDataSource(private val context: Context) : BaseDataSource(false) {
    private var handle = 0L
    private var uri: Uri? = null
    private var header = ByteArray(0)
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val ext = FfmpegAudio.extension(context, dataSpec.uri)
        val opened = FfmpegAudio.openFd(context, dataSpec.uri).use { pfd -> FfmpegNative.nativeOpen(pfd.fd, ext) }
        handle = opened
        val info = FfmpegNative.nativeInfo(opened)
        val rate = info[0].toInt()
        val channels = info[1].toInt()
        val format = info[3].toInt()
        val frameBytes = info[4].toInt()
        val totalFrames = info[5]
        val dataBytes = if (totalFrames >= 0) totalFrames * frameBytes else -1L
        header = wavHeader(rate, channels, format, frameBytes, dataBytes)
        val total = if (dataBytes >= 0) header.size + dataBytes else C.LENGTH_UNSET.toLong()
        position = dataSpec.position
        if (position > header.size) {
            val pcm = position - header.size
            if (FfmpegNative.nativeSeek(opened, pcm / frameBytes) != 0) throw IOException("无法定位")
            skip(pcm % frameBytes)
        }
        remaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            total >= 0 -> (total - position).coerceAtLeast(0)
            else -> C.LENGTH_UNSET.toLong()
        }
        FfmpegAudio.playing(dataSpec.uri, FfmpegNative.nativeCodec(opened))
        this.opened = true
        transferStarted(dataSpec)
        return remaining
    }

    private fun skip(bytes: Long) {
        if (bytes <= 0) return
        val scratch = ByteArray(bytes.toInt())
        var done = 0
        while (done < scratch.size) {
            val n = FfmpegNative.nativeRead(handle, scratch, done, scratch.size - done)
            if (n <= 0) break
            done += n
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        var want = length
        if (remaining != C.LENGTH_UNSET.toLong()) want = minOf(want.toLong(), remaining).toInt()
        val read = if (position < header.size) {
            val n = minOf(want, header.size - position.toInt())
            System.arraycopy(header, position.toInt(), buffer, offset, n)
            n
        } else {
            val n = FfmpegNative.nativeRead(handle, buffer, offset, want)
            if (n < 0) throw IOException("FFmpeg 解码出错")
            if (n == 0) return C.RESULT_END_OF_INPUT
            n
        }
        position += read
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = mapOf("Content-Type" to listOf(FfmpegAudio.WAV_MIME))

    override fun close() {
        if (handle != 0L) {
            FfmpegNative.nativeClose(handle)
            handle = 0L
        }
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun wavHeader(rate: Int, channels: Int, format: Int, frameBytes: Int, dataBytes: Long): ByteArray {
        val float = format == 3
        val bits = when (format) {
            0 -> 16
            1 -> 24
            else -> 32
        }
        val size = if (dataBytes in 0..(0xFFFF_FFFFL - 36)) dataBytes else 0xFFFF_FFFFL - 36
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36 + size).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(if (float) 3 else 1)
            putShort(channels.toShort())
            putInt(rate)
            putInt(rate * frameBytes)
            putShort(frameBytes.toShort())
            putShort(bits.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(size.toInt())
        }.array()
    }
}

/** 按文件扩展名决定走 FFmpeg 还是原来的数据源 */
@OptIn(UnstableApi::class)
internal class FfmpegRoutingDataSource(
    private val context: Context,
    private val upstream: DataSource,
) : DataSource {
    private val ffmpeg = FfmpegDataSource(context)
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
        ffmpeg.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        if (!FfmpegAudio.handles(context, dataSpec.uri)) {
            active = upstream
            return upstream.open(dataSpec)
        }
        active = ffmpeg
        return try {
            ffmpeg.open(dataSpec)
        } catch (error: IOException) {
            // 网盘不支持分段读取之类的情况，交给播放器自己连
            if (!FfmpegAudio.isRemote(dataSpec.uri)) throw error
            ffmpeg.close()
            active = upstream
            upstream.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: throw IOException("数据源没有打开")

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

    override fun close() {
        val current = active
        active = null
        current?.close()
    }

    class Factory(private val context: Context, private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = FfmpegRoutingDataSource(context.applicationContext, upstream.createDataSource())
    }
}
