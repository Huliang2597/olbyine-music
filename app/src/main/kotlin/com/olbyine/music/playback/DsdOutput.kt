package com.olbyine.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.olbyine.music.playback.usb.UsbAudioDriver
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * DSD 在播放器内部的搬运格式，就是 DoP：每个 24 位“采样”的低 16 位装 16 个 DSD 位（高位在前、时间在前），
 * 最高 8 位逐帧交替 05 / FA。播放器只当它是普通的 24 位数据；到了 USB 驱动再按 DAC 的能力发成原生 DSD 或 DoP。
 * 只有输出端收不了 DSD（手机扬声器、蓝牙、不支持的 DAC）时，才由 [DsdSink] 在送出前转成 PCM。
 */
@OptIn(UnstableApi::class)
internal object DsdFormat {
    private const val TAG = "dsd"

    /** 每个 DoP 采样在 24 位小端里占 3 字节 */
    const val SAMPLE_BYTES = 3

    fun of(dsdRate: Int, channels: Int): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setCodecs(TAG)
        .setChannelCount(channels)
        .setSampleRate(dsdRate / 16)
        .setPcmEncoding(C.ENCODING_PCM_24BIT)
        .setAverageBitrate(dsdRate * channels)
        .build()

    fun matches(format: Format): Boolean = format.codecs == TAG && format.sampleMimeType == MimeTypes.AUDIO_RAW

    fun dsdRate(format: Format): Int = format.sampleRate * 16

    /** 转成 PCM 时交给播放器的格式 */
    fun pcm(format: Format): Format = format.buildUpon()
        .setCodecs(null)
        .setSampleRate(DsdToPcm.OUT_RATE)
        .setAverageBitrate(DsdToPcm.OUT_RATE * format.channelCount * 24)
        .build()

    /**
     * 输出参数里没有放自定义标记的地方。“不卸载却要求卸载无缝”这个组合平时不会出现，拿来表示里面装的是 DSD；
     * 它参与相等比较，所以同采样率的 PCM 和 DSD 不会误用同一个输出。
     */
    fun tag(config: AudioOutputProvider.OutputConfig): AudioOutputProvider.OutputConfig =
        config.buildUpon().setUseOffloadGapless(true).build()

    fun matches(config: AudioOutputProvider.OutputConfig): Boolean = config.useOffloadGapless && !config.isOffload

    /**
     * 每声道 [perChannel] 个 DSD 字节（高位在前）→ DoP 帧，返回写出的字节数。
     * [blockStride] > 0：按声道分块；为 0：按字节交错。不足 4 字节的零头用 DSD 静音补齐，
     * 因为原生 DSD 要 32 位一组，落单的半组会让进度永远差一点。
     */
    fun pack(src: ByteArray, perChannel: Int, channels: Int, blockStride: Int, out: ByteArray): Int {
        val frames = (perChannel + 3) / 4 * 2
        for (ch in 0 until channels) {
            val start = if (blockStride > 0) ch * blockStride else ch
            val step = if (blockStride > 0) 1 else channels
            var at = ch * SAMPLE_BYTES
            for (f in 0 until frames) {
                val i = f * 2
                out[at] = if (i + 1 < perChannel) src[start + (i + 1) * step] else DsdToPcm.SILENCE
                out[at + 1] = if (i < perChannel) src[start + i * step] else DsdToPcm.SILENCE
                out[at + 2] = if (f and 1 == 0) 0x05 else 0xFA.toByte()
                at += channels * SAMPLE_BYTES
            }
        }
        return frames * channels * SAMPLE_BYTES
    }

    fun packedBytes(perChannel: Int, channels: Int): Int = (perChannel + 3) / 4 * 2 * channels * SAMPLE_BYTES
}

/**
 * 播放器内核（media3）每次开播都会把头 20 毫秒做淡入，1 位数据被它乘一下就成了噪音，而且没有开关。
 * 所以 DSD 不经过内核的手：真正的数据放在这条“带子”上，内核那边只管数帧数和算时间，
 * 输出端收到几帧，就从带子上取几帧。全程只在播放线程上用。
 */
internal class DsdTape {
    private val pieces = ArrayDeque<ByteBuffer>()
    private var spare: ByteBuffer? = null

    fun append(data: ByteBuffer) {
        val size = data.remaining()
        val piece = spare?.takeIf { it.capacity() >= size } ?: ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        spare = null
        piece.clear()
        piece.put(data.duplicate())
        piece.flip()
        pieces.addLast(piece)
    }

    /** 最前面还没送完的一段；带子空了就补上静音，宁可安静也不送错数据 */
    fun front(frames: Int, channels: Int): ByteBuffer {
        while (pieces.isNotEmpty() && !pieces.first().hasRemaining()) spare = pieces.removeFirst()
        pieces.firstOrNull()?.let { return it }
        val silent = ByteArray(frames * channels * DsdFormat.SAMPLE_BYTES) { if (it % 3 == 2) 0x05 else DsdToPcm.SILENCE }
        append(ByteBuffer.wrap(silent))
        return pieces.first()
    }

    fun clear() {
        pieces.lastOrNull()?.let { spare = it }
        pieces.clear()
    }
}

/** 内核交来的只是占位的帧，按帧数换成带子上的 DSD 再往下送。 */
@OptIn(UnstableApi::class)
private class DsdTapeOutput(delegate: AudioOutput, config: AudioOutputProvider.OutputConfig, private val tape: DsdTape) :
    ForwardingAudioOutput(delegate) {
    private val channels = Integer.bitCount(config.channelMask).coerceAtLeast(1)
    private val carrierBytes = channels * when (config.encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        else -> 4
    }
    private val frameBytes = channels * DsdFormat.SAMPLE_BYTES

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
        while (buffer.remaining() >= carrierBytes) {
            val frames = buffer.remaining() / carrierBytes
            val piece = tape.front(frames, channels)
            val start = piece.position()
            val limit = piece.limit()
            piece.limit(minOf(limit, start + frames * frameBytes))
            val done = try {
                super.write(piece, encodedAccessUnitCount, presentationTimeUs)
            } finally {
                piece.limit(limit)
                buffer.position(buffer.position() + (piece.position() - start) / frameBytes * carrierBytes)
            }
            if (!done) return false
        }
        buffer.position(buffer.limit())
        return true
    }
}

@OptIn(UnstableApi::class)
private class DsdOutputProvider(provider: AudioOutputProvider, private val tape: DsdTape) : ForwardingAudioOutputProvider(provider) {
    override fun getOutputConfig(formatConfig: AudioOutputProvider.FormatConfig): AudioOutputProvider.OutputConfig {
        val format = formatConfig.format
        if (!DsdFormat.matches(format)) return super.getOutputConfig(formatConfig)
        // 系统的 AudioTrack 不认识 705.6 kHz 这类采样率，让它算缓冲大小会直接报错；直通用不到这个缓冲，自己给一个
        val bytes = (format.sampleRate / 4L * format.channelCount * 4).coerceAtMost(960_000L).toInt()
        return DsdFormat.tag(super.getOutputConfig(formatConfig.buildUpon().setPreferredBufferSize(bytes).build()))
    }

    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        if (!DsdFormat.matches(config)) return super.getAudioOutput(config)
        // 带子上永远是 24 位
        return DsdTapeOutput(super.getAudioOutput(config.buildUpon().setEncoding(C.ENCODING_PCM_24BIT).build()), config, tape)
    }
}

/** 内部 DoP 帧 → 44.1 kHz PCM。 */
internal class DopToPcm(dsdRate: Int, private val channels: Int) {
    private val converter = DsdToPcm(dsdRate)
    private val states = Array(channels) { converter.Channel() }
    private var bits = ByteArray(0)
    private var floats = FloatArray(0)

    fun reset() = states.forEach { it.reset() }

    /** 从 [input] 的 [start] 处取 [frames] 帧转换，返回每声道得到的 PCM 采样数；再用 [put24] / [putFloat] 取走 */
    fun convert(input: ByteBuffer, start: Int, frames: Int): Int {
        val perChannel = frames * 2
        if (bits.size < perChannel) bits = ByteArray(perChannel)
        val room = (perChannel / converter.bytesPerOutput + 1) * channels
        if (floats.size < room) floats = FloatArray(room)
        var produced = 0
        for (ch in 0 until channels) {
            var at = start + ch * DsdFormat.SAMPLE_BYTES
            for (f in 0 until frames) {
                bits[f * 2] = input.get(at + 1)
                bits[f * 2 + 1] = input.get(at)
                at += channels * DsdFormat.SAMPLE_BYTES
            }
            produced = states[ch].process(bits, 0, perChannel, 1, floats, ch, channels)
        }
        return produced
    }

    fun put24(count: Int, out: ByteBuffer) {
        val pcm = ByteArray(3)
        for (i in 0 until count * channels) {
            DsdToPcm.put24(pcm, 0, floats[i])
            out.put(pcm)
        }
    }

    fun putFloat(count: Int, out: ByteBuffer) {
        for (i in 0 until count * channels) out.putFloat(floats[i])
    }
}

/** DSD 这一刻怎么出去；[obstacle] 是不能直通的原因。 */
internal data class DsdRoute(val direct: Boolean, val obstacle: String? = null)

/**
 * 站在播放器和真正的输出之间。DSD 能直通就原样往下送，不能直通就在这里转成 PCM。
 * 每来一块新数据都重新看一眼，所以播放中插拔 DAC、变速、改设置都能马上换过去，不用重新读文件。
 */
@OptIn(UnstableApi::class)
internal class DsdSink(
    sink: AudioSink,
    /** 这个播放器本身就不能直通的原因：过渡用的副播放器只走系统输出，兼容重采样会改变帧数 */
    private val pipelineObstacle: String?,
    private val onRoute: (Format?, DsdRoute?) -> Unit = { _, _ -> },
    private val driverObstacle: (Int) -> String? = UsbAudioDriver::dsdObstacle,
) : ForwardingAudioSink(sink) {
    private val tape = DsdTape()
    private var source: Format? = null
    private var specifiedBufferSize = 0
    private var outputChannels: IntArray? = null
    private var route: DsdRoute? = null
    private var converter: DopToPcm? = null

    /** 播放器给的这一块，和它的起点（推算后面各段的时间用） */
    private var current: ByteBuffer? = null
    private var startAt = 0
    /** 正在往下送的一小段：直通时是原数据的一个窗口，转 PCM 时是转好的数据 */
    private var chunk: ByteBuffer? = null
    private var chunkBytes = 0
    /** 这一段已经交给下层。交出去以后必须送完，不能中途换格式 */
    private var offered = false
    private var pcm: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var sessionId = 0

    /**
     * 界面要的变速 / 跳过静音。直通时不能马上告诉下层：已经交出去的那一段 DSD 会被当成 PCM 变速，变成一声噪音；
     * 等换成 PCM 之后再生效。
     */
    private var parameters = sink.playbackParameters
    private var skipSilence = sink.skipSilenceEnabled

    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int =
        super.getFormatSupport(if (DsdFormat.matches(format)) DsdFormat.pcm(format) else format)

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        forget()
        if (!DsdFormat.matches(inputFormat)) {
            source = null
            route = null
            converter = null
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
            passSpeed()
            onRoute(null, null)
            return
        }
        val sameRate = source?.sampleRate == inputFormat.sampleRate && source?.channelCount == inputFormat.channelCount
        source = inputFormat
        this.specifiedBufferSize = specifiedBufferSize
        this.outputChannels = outputChannels
        if (!sameRate) converter = null
        apply(pick(inputFormat), inputFormat)
    }

    private fun pick(format: Format): DsdRoute {
        val effects = AudioEffects.current
        val obstacle = pipelineObstacle
            ?: driverObstacle(DsdFormat.dsdRate(format))
            ?: when {
                parameters != PlaybackParameters.DEFAULT -> "正在变速或变调"
                skipSilence -> "开着跳过静音"
                effects.mono -> "开着单声道"
                effects.balance != 0f -> "开着声道平衡"
                else -> null
            }
        return DsdRoute(obstacle == null, obstacle)
    }

    private fun apply(next: DsdRoute, format: Format) {
        val before = route
        route = next
        if (next.direct) {
            super.configure(format, specifiedBufferSize, outputChannels)
        } else {
            if (converter == null) converter = DopToPcm(DsdFormat.dsdRate(format), format.channelCount)
            // 直通时没有喂过滤波器，里面还是老数据
            if (before?.direct != false) converter?.reset()
            super.configure(DsdFormat.pcm(format), specifiedBufferSize, outputChannels)
        }
        passSpeed()
        onRoute(format, next)
    }

    private fun reroute(format: Format) {
        val wanted = pick(format)
        val now = route
        if (wanted == now) return
        if (wanted.direct == now?.direct) {
            // 还是转 PCM，只是原因变了
            route = wanted
            onRoute(format, wanted)
            return
        }
        chunk = null
        apply(wanted, format)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val format = source ?: return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        val frameBytes = format.channelCount * DsdFormat.SAMPLE_BYTES
        if (buffer !== current) {
            current = buffer
            startAt = buffer.position()
            chunk = null
            offered = false
        }
        while (true) {
            if (!offered) reroute(format)
            val piece = chunk ?: nextChunk(buffer, format, frameBytes)
            if (piece == null) {
                buffer.position(buffer.limit())
                current = null
                return true
            }
            chunk = piece
            if (!offered && route?.direct == true) tape.append(piece)
            offered = true
            val frames = (buffer.position() - startAt).toLong() / frameBytes
            val accepted = try {
                super.handleBuffer(piece, presentationTimeUs + frames * C.MICROS_PER_SECOND / format.sampleRate, 1)
            } catch (error: AudioSink.InitializationException) {
                // 输出没建起来（DAC 刚拔掉，或者拒绝了 DSD）：能转 PCM 就接着放，不报错
                offered = false
                tape.clear()
                if (route?.direct != true || pick(format).direct) throw error
                continue
            }
            if (!accepted) return false
            chunk = null
            offered = false
            buffer.position(buffer.position() + chunkBytes)
        }
    }

    private fun nextChunk(buffer: ByteBuffer, format: Format, frameBytes: Int): ByteBuffer? {
        val frames = minOf(buffer.remaining() / frameBytes, CHUNK_FRAMES)
        if (frames <= 0) return null
        chunkBytes = frames * frameBytes
        if (route?.direct == true) {
            return buffer.duplicate().order(buffer.order()).apply { limit(position() + chunkBytes) }
        }
        val conv = converter ?: return null
        val count = conv.convert(buffer, buffer.position(), frames)
        val bytes = count * frameBytes
        if (pcm.capacity() < bytes) pcm = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        pcm.clear()
        conv.put24(count, pcm)
        pcm.flip()
        return pcm
    }

    private fun forget() {
        current = null
        chunk = null
        offered = false
    }

    /** 直通只在常速下发生，所以这里交给下层的不是常速时，下层收到的一定已经是 PCM */
    private fun passSpeed() {
        if (super.getPlaybackParameters() != parameters) super.setPlaybackParameters(parameters)
        if (super.getSkipSilenceEnabled() != skipSilence) super.setSkipSilenceEnabled(skipSilence)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        // 下层会把速度限制在 0.1～8 倍，这里要报告同样的值
        parameters = PlaybackParameters(playbackParameters.speed.coerceIn(.1f, 8f), playbackParameters.pitch.coerceIn(.1f, 8f))
        if (route?.direct != true) super.setPlaybackParameters(playbackParameters)
    }

    override fun getPlaybackParameters(): PlaybackParameters = parameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        skipSilence = skipSilenceEnabled
        if (route?.direct != true) super.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilence

    /** 换会话号会清空下层（插拔 DAC 时就是这样触发的），之前交出去的那段不用再送完，可以马上换路线 */
    override fun setAudioSessionId(audioSessionId: Int) {
        super.setAudioSessionId(audioSessionId)
        val changed = audioSessionId != sessionId
        sessionId = audioSessionId
        if (source == null || !changed) return
        super.flush()
        tape.clear()
        chunk = null
        offered = false
    }

    override fun setAudioOutputProvider(audioOutputProvider: AudioOutputProvider) =
        super.setAudioOutputProvider(DsdOutputProvider(audioOutputProvider, tape))

    override fun flush() {
        super.flush()
        tape.clear()
        forget()
        converter?.reset()
    }

    override fun reset() {
        super.reset()
        tape.clear()
        forget()
        converter?.reset()
    }

    private companion object {
        /** 一次转多少帧：DSD64 约 93 ms */
        const val CHUNK_FRAMES = 16_384
    }
}
