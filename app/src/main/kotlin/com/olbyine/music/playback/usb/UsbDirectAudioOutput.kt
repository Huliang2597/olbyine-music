package com.olbyine.music.playback.usb

import android.media.AudioDeviceInfo
import android.media.AudioTrack
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArraySet

@UnstableApi
internal class UsbDirectAudioOutput private constructor(
    private val config: AudioOutputProvider.OutputConfig,
    private val lease: UsbAudioDriver.StreamLease,
    private val encoding: Int,
    private val channels: Int,
    private val dsd: Boolean = false,
) : AudioOutput {
    private val inputFrameBytes = bytesPerSample(encoding) * channels
    private val listeners = CopyOnWriteArraySet<AudioOutput.Listener>()
    private var volume = 1f
    private var playing = false
    private var reportedAdvance = false
    private var lastUnderruns = 0
    private var lastPositionUs = 0L
    private var staging: ByteBuffer? = null
    private var released = false
    private val stream = lease.stream

    private inline fun <T> owned(fallback: T, block: (Long) -> T): T = synchronized(stream) {
        if (!lease.current || stream.handle == 0L) fallback else block(stream.handle)
    }

    override fun play() {
        playing = true
        reportedAdvance = false
        setPaused(false)
    }

    override fun pause() {
        playing = false
        setPaused(true)
    }

    // 设备重启时 handle 会短暂为 0，此时仍要保存最新的播放意图，供新流启用时读取。
    private fun setPaused(paused: Boolean) = synchronized(stream) {
        if (lease.current) {
            stream.paused = paused
            if (stream.handle != 0L) UsbAudioNative.nativeSetPaused(stream.handle, paused)
        }
    }

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean =
        synchronized(stream) { writeLocked(buffer) }

    private fun writeLocked(buffer: ByteBuffer): Boolean {
        // 旧流已经关闭时不能把整块 PCM 标成已播放，否则播放时钟停在原处，解码器却不停吃后面的数据。
        if (!lease.current) throw AudioOutput.WriteException(AudioTrack.ERROR_DEAD_OBJECT, true)
        // 流正在原地重启：先不收数据，让播放器稍后再写，数据不会丢
        if (stream.handle == 0L) return false
        if (UsbAudioNative.nativeFailed(stream.handle)) {
            UsbAudioDriver.reportFailure(stream, UsbAudioNative.nativeError(stream.handle))
            return false
        }
        val length = buffer.remaining() - buffer.remaining() % inputFrameBytes
        if (length <= 0) {
            buffer.position(buffer.limit())
            return true
        }
        // DSD 是 1 位数据，乘任何音量都会变成噪音，只区分出声和静音
        val gain = if (dsd) (if (volume <= .001f || UsbAudioDriver.dsdMuted) 0f else 1f) else volume * UsbAudioDriver.softwareGain
        val written = if (buffer.isDirect) {
            UsbAudioNative.nativeWrite(stream.handle, buffer, buffer.position(), length, encoding, channels, gain)
        } else {
            val direct = stagingFor(length)
            direct.clear()
            val slice = buffer.duplicate()
            slice.limit(slice.position() + length)
            direct.put(slice)
            UsbAudioNative.nativeWrite(stream.handle, direct, 0, length, encoding, channels, gain)
        }
        if (written < 0) {
            UsbAudioDriver.reportFailure(stream, UsbAudioNative.nativeError(stream.handle))
            return false
        }
        buffer.position(buffer.position() + written)
        return !buffer.hasRemaining()
    }

    private fun stagingFor(length: Int): ByteBuffer {
        val current = staging
        if (current != null && current.capacity() >= length) return current
        return ByteBuffer.allocateDirect(maxOf(length, 64 * 1024)).order(ByteOrder.nativeOrder()).also { staging = it }
    }

    override fun flush() {
        synchronized(stream) {
            if (lease.current) {
                if (stream.handle != 0L) UsbAudioNative.nativeFlush(stream.handle)
                stream.baseUs = 0L
            }
        }
        lastPositionUs = 0L
        reportedAdvance = false
    }

    /** 播放到末尾：缓冲里剩下的全部放完，不再等预缓冲门槛。 */
    override fun stop() {
        owned(Unit) { UsbAudioNative.nativeSetDraining(it, true) }
    }

    override fun release() {
        if (released) return
        released = true
        Thread({ runCatching { UsbAudioDriver.closeStream(lease) } }, "usb-close-stream").start()
        listeners.forEach { it.onReleased() }
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        stream.outputGain = this.volume
    }

    override fun isOffloadedPlayback(): Boolean = false

    override fun getAudioSessionId(): Int = config.audioSessionId

    override fun getSampleRate(): Int = config.sampleRate

    override fun getBufferSizeInFrames(): Long = owned(0L) { UsbAudioNative.nativeCapacityFrames(it) }

    override fun getPositionUs(): Long {
        val frames: Long
        val underruns: Int
        synchronized(stream) {
            if (!lease.current) return lastPositionUs
            if (stream.handle == 0L) return stream.baseUs
            frames = UsbAudioNative.nativeFramesPlayed(stream.handle)
            underruns = UsbAudioNative.nativeUnderruns(stream.handle)
            // 起点、帧数与设备采样率必须属于同一条流，不能在释放锁之后再读取新的起点。
            lastPositionUs = stream.baseUs + frames * 1_000_000L / stream.deviceRate
        }
        if (playing && frames > 0 && !reportedAdvance) {
            reportedAdvance = true
            val now = System.currentTimeMillis()
            listeners.forEach { it.onPositionAdvancing(now) }
        }
        if (underruns != lastUnderruns) {
            lastUnderruns = underruns
            listeners.forEach { it.onUnderrun() }
        }
        return lastPositionUs
    }

    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT

    override fun isStalled(): Boolean = !lease.current

    override fun addListener(listener: AudioOutput.Listener) {
        listeners += listener
    }

    override fun removeListener(listener: AudioOutput.Listener) {
        listeners -= listener
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit

    override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) = Unit

    override fun setOffloadEndOfStream() = Unit

    override fun attachAuxEffect(effectId: Int) = Unit

    override fun setAuxEffectSendLevel(level: Float) = Unit

    override fun setPreferredDevice(preferredDevice: AudioDeviceInfo?) = Unit

    companion object {
        fun create(config: AudioOutputProvider.OutputConfig): UsbDirectAudioOutput? {
            if (config.isOffload || config.isTunneling) return null
            val encoding = when (config.encoding) {
                C.ENCODING_PCM_16BIT -> UsbAudioNative.IN_S16
                C.ENCODING_PCM_24BIT -> UsbAudioNative.IN_S24
                C.ENCODING_PCM_32BIT -> UsbAudioNative.IN_S32
                C.ENCODING_PCM_FLOAT -> UsbAudioNative.IN_FLOAT
                else -> return null
            }
            val channels = Integer.bitCount(config.channelMask)
            if (channels !in 1..8) return null
            val sourceBits = when (encoding) {
                UsbAudioNative.IN_S16 -> 16
                UsbAudioNative.IN_S24, UsbAudioNative.IN_FLOAT -> 24
                else -> 32
            }
            val lease = UsbAudioDriver.openStream(config.sampleRate, channels, sourceBits) ?: return null
            return UsbDirectAudioOutput(config, lease, encoding, channels)
        }

        /** 直通 DSD：收到的是内部的 DoP 帧，由底层按 DAC 的能力送成原生 DSD 或 DoP。 */
        fun createDsd(config: AudioOutputProvider.OutputConfig, dsdRate: Int): UsbDirectAudioOutput? {
            val channels = Integer.bitCount(config.channelMask)
            if (config.encoding != C.ENCODING_PCM_24BIT || channels !in 1..2) return null
            val lease = UsbAudioDriver.openDsdStream(dsdRate, channels) ?: return null
            return UsbDirectAudioOutput(config, lease, UsbAudioNative.IN_S24, channels, dsd = true)
        }

        private fun bytesPerSample(encoding: Int) = when (encoding) {
            UsbAudioNative.IN_S16 -> 2
            UsbAudioNative.IN_S24 -> 3
            else -> 4
        }
    }
}
