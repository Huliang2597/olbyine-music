package com.olbyine.music.playback

import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 部分三星机型的系统音频处理 32 位浮点有问题，会炸音。那里改送 32 位整数，精度不丢；
 * 安卓 11 及以下的系统只收 16 位和浮点，只能用 16 位。
 */
@OptIn(UnstableApi::class)
internal object HiResOutput {
    fun systemEncoding(encoding: Int, manufacturer: String = Build.MANUFACTURER, sdk: Int = Build.VERSION.SDK_INT): Int = when {
        encoding != C.ENCODING_PCM_FLOAT || !manufacturer.equals("samsung", ignoreCase = true) -> encoding
        sdk >= 31 -> C.ENCODING_PCM_32BIT
        else -> C.ENCODING_PCM_16BIT
    }

    /** 交给系统的输出参数；不用改时返回原来那个 */
    fun systemConfig(config: AudioOutputProvider.OutputConfig): AudioOutputProvider.OutputConfig {
        if (config.isOffload || config.isTunneling) return config
        val encoding = systemEncoding(config.encoding)
        if (encoding == config.encoding) return config
        val bufferSize = if (encoding == C.ENCODING_PCM_16BIT) config.bufferSize / 2 else config.bufferSize
        return config.buildUpon().setEncoding(encoding).setBufferSize(bufferSize).build()
    }

    fun wrap(output: AudioOutput, from: AudioOutputProvider.OutputConfig, to: AudioOutputProvider.OutputConfig): AudioOutput =
        if (from.encoding == to.encoding) output else FloatToIntOutput(output, to.encoding)
}

/** 播放器给的是浮点，换成整数再写给系统；超过满幅的削平，不会绕回成爆音 */
@OptIn(UnstableApi::class)
internal class FloatToIntOutput(output: AudioOutput, private val encoding: Int) : ForwardingAudioOutput(output) {
    private var source: ByteBuffer? = null
    private var converted: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var floats = FloatArray(0)
    private val sampleBytes = if (encoding == C.ENCODING_PCM_16BIT) 2 else 4

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
        if (buffer !== source || !converted.hasRemaining()) {
            convert(buffer)
            source = buffer
        }
        val before = converted.position()
        val done = super.write(converted, encodedAccessUnitCount, presentationTimeUs)
        val samples = (converted.position() - before) / sampleBytes
        buffer.position(minOf(buffer.position() + samples * 4, buffer.limit()))
        if (!converted.hasRemaining()) source = null
        return done
    }

    override fun flush() {
        super.flush()
        source = null
        converted.limit(0)
    }

    private fun convert(buffer: ByteBuffer) {
        val count = buffer.remaining() / 4
        if (floats.size < count) floats = FloatArray(count)
        buffer.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer().get(floats, 0, count)
        val bytes = count * sampleBytes
        if (converted.capacity() < bytes) converted = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        converted.clear()
        if (encoding == C.ENCODING_PCM_16BIT) {
            for (i in 0 until count) converted.putShort(Math.round(floats[i] * 32768f).coerceIn(-32768, 32767).toShort())
        } else {
            for (i in 0 until count) converted.putInt((floats[i] * 2147483648.0).toInt())
        }
        converted.flip()
    }
}
