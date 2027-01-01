package com.olbyine.music.playback

import androidx.media3.common.C
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 正在播的 DSD 怎么出去的。[obstacle] 是没能直通的原因，直通时为 null。 */
data class DsdChain(val rate: Int, val direct: Boolean, val obstacle: String?)

data class AudioChainState(
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val encoding: String = "",
    val direct: Boolean = false,
    val deviceName: String? = null,
    /** AudioTrack / USB 直通的缓冲区 */
    val bufferBytes: Int = 0,
    val bufferMs: Int = 0,
    val sessionId: Int = 0,
    val offload: Boolean = false,
    val tunneling: Boolean = false,
    /** 播放器内部是否用 32 位浮点处理 */
    val floatPipeline: Boolean = false,
    /** 兼容模式下用 Sonic 软件重采样到的频率，0 = 没有 */
    val softwareResampleHz: Int = 0,
    val decoder: String? = null,
    val decoderInitMs: Long = 0L,
    /** 本次输出以来的缓冲欠载次数（卡顿） */
    val underruns: Int = 0,
    /** 播的是 DSD 时才有 */
    val dsd: DsdChain? = null,
)

object AudioChainRuntime {
    private val mutableState = MutableStateFlow(AudioChainState())
    val state: StateFlow<AudioChainState> = mutableState.asStateFlow()

    internal fun publish(
        sampleRate: Int,
        channels: Int,
        encoding: Int,
        direct: Boolean,
        deviceName: String?,
        bufferBytes: Int = 0,
        sessionId: Int = 0,
        offload: Boolean = false,
        tunneling: Boolean = false,
        encodingLabel: String? = null,
    ) {
        val frameBytes = channels.coerceAtLeast(1) * when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> 0
        }
        val current = mutableState.value
        mutableState.value = current.copy(
            sampleRate = sampleRate,
            channels = channels,
            encoding = encodingLabel ?: encodingName(encoding),
            direct = direct,
            deviceName = deviceName,
            bufferBytes = bufferBytes.coerceAtLeast(0),
            bufferMs = if (frameBytes > 0 && sampleRate > 0 && bufferBytes > 0) (bufferBytes.toLong() * 1000 / frameBytes / sampleRate).toInt() else 0,
            sessionId = sessionId,
            offload = offload,
            tunneling = tunneling,
            underruns = 0,
        )
    }

    internal fun dsd(value: DsdChain?) {
        if (mutableState.value.dsd != value) mutableState.value = mutableState.value.copy(dsd = value)
    }

    internal fun pipeline(float: Boolean, resampleHz: Int) {
        mutableState.value = mutableState.value.copy(floatPipeline = float, softwareResampleHz = resampleHz)
    }

    internal fun decoder(name: String, initMs: Long) {
        mutableState.value = mutableState.value.copy(decoder = name, decoderInitMs = initMs)
    }

    internal fun clearDecoder() {
        if (mutableState.value.decoder != null) mutableState.value = mutableState.value.copy(decoder = null, decoderInitMs = 0L)
    }

    internal fun underrun() {
        mutableState.value = mutableState.value.copy(underruns = mutableState.value.underruns + 1)
    }

    internal fun routed(deviceName: String?) {
        val current = mutableState.value
        if (current.deviceName == deviceName) return
        mutableState.value = current.copy(deviceName = deviceName)
    }

    internal fun reset() {
        val current = mutableState.value
        mutableState.value = AudioChainState(floatPipeline = current.floatPipeline, softwareResampleHz = current.softwareResampleHz)
    }

    private fun encodingName(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_16BIT -> "PCM 16 位"
        C.ENCODING_PCM_24BIT -> "PCM 24 位"
        C.ENCODING_PCM_32BIT -> "PCM 32 位"
        C.ENCODING_PCM_FLOAT -> "PCM 32 位浮点"
        else -> "PCM"
    }
}
