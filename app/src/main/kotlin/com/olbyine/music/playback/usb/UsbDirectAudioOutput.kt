package com.olbyine.music.playback.usb

import android.media.AudioDeviceInfo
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
) : AudioOutput {
    private val inputFrameBytes = bytesPerSample(encoding) * channels
    private val listeners = CopyOnWriteArraySet<AudioOutput.Listener>()
    private var volume = 1f
    private var playing = false
    private var reportedAdvance = false
    private var lastUnderruns = 0
    private var staging: ByteBuffer? = null
    private var released = false
    private val stream = lease.stream

    private inline fun <T> owned(fallback: T, block: (Long) -> T): T = synchronized(stream) {
        if (!lease.current || stream.handle == 0L) fallback else block(stream.handle)
    }

    override fun play() {
        playing = true
        reportedAdvance = false
        owned(Unit) { UsbAudioNative.nativeSetPaused(it, false); stream.paused = false }
    }

    override fun pause() {
        playing = false
        owned(Unit) { UsbAudioNative.nativeSetPaused(it, true); stream.paused = true }
    }

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
        if (!lease.current) {
            buffer.position(buffer.limit())
            return true
        }
        return synchronized(stream) { writeLocked(buffer) }
    }

    private fun writeLocked(buffer: ByteBuffer): Boolean {
        if (!lease.current) {
            buffer.position(buffer.limit())
            return true
        }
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
        val gain = volume * UsbAudioDriver.softwareGain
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
        owned(Unit) { UsbAudioNative.nativeFlush(it); stream.baseUs = 0 }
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
        val (frames, underruns) = synchronized(stream) {
            if (!lease.current) return 0L
            if (stream.handle == 0L) return stream.baseUs
            UsbAudioNative.nativeFramesPlayed(stream.handle) to UsbAudioNative.nativeUnderruns(stream.handle)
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
        return stream.baseUs + frames * 1_000_000L / stream.deviceRate
    }

    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT

    override fun isStalled(): Boolean = false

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

        private fun bytesPerSample(encoding: Int) = when (encoding) {
            UsbAudioNative.IN_S16 -> 2
            UsbAudioNative.IN_S24 -> 3
            else -> 4
        }
    }
}
