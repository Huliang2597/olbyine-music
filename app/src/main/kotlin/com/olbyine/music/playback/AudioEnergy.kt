package com.olbyine.music.playback

import androidx.media3.common.C
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

object AudioEnergy {
    @Volatile var level = 0f
        internal set
    @Volatile var beat = 0f
        internal set
    @Volatile var stamp = 0L
        internal set
    @JvmField val bands = FloatArray(BANDS)
    /** 频谱：[SPECTRUM] 个按对数分布在 20 Hz～20 kHz 的频段，0～1（-72 dB～-12 dB 线性映射，已按 +3 dB/倍频程补偿高频）。 */
    @JvmField val spectrum = FloatArray(SPECTRUM)
    @Volatile var spectrumStamp = 0L
        internal set

    const val BANDS = 4
    const val SPECTRUM = 120
    const val SPECTRUM_MIN_HZ = 20f
    const val SPECTRUM_MAX_HZ = 20_000f

    /** 第 [index] 个频谱格的中心频率。 */
    fun spectrumHz(index: Float): Float =
        SPECTRUM_MIN_HZ * Math.pow((SPECTRUM_MAX_HZ / SPECTRUM_MIN_HZ).toDouble(), (index / (SPECTRUM - 1)).toDouble()).toFloat()

    /** 频率在频谱数组里的（小数）位置。 */
    fun spectrumIndex(hz: Float): Float =
        (Math.log((hz / SPECTRUM_MIN_HZ).toDouble()) / Math.log((SPECTRUM_MAX_HZ / SPECTRUM_MIN_HZ).toDouble()) * (SPECTRUM - 1)).toFloat()
            .coerceIn(0f, SPECTRUM - 1f)

    internal fun silence() {
        level = 0f
        beat = 0f
        bands.fill(0f)
        spectrum.fill(0f)
        stamp = System.nanoTime()
    }
}

internal class EnergyTapOutput(
    delegate: AudioOutput,
    config: AudioOutputProvider.OutputConfig,
) : ForwardingAudioOutput(delegate) {
    private val channels = Integer.bitCount(config.channelMask).coerceAtLeast(1)
    // DSD 直通时送出去的是 1 位数据，不能直接算频谱；另外转一份 PCM 只给频谱和律动用，不影响输出
    private val dsd = if (DsdFormat.matches(config)) DopToPcm(config.sampleRate * 16, channels) else null
    private var tap: ByteBuffer = ByteBuffer.allocateDirect(0)
    private val sampleRate = if (dsd != null) DsdToPcm.OUT_RATE else config.sampleRate
    private val encoding = if (dsd != null) C.ENCODING_PCM_FLOAT else config.encoding
    private val bytesPerSample = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 0
    }
    private val enabled = !config.isOffload && !config.isTunneling && bytesPerSample > 0 && sampleRate > 0
    private val chunkFrames = (sampleRate / 50).coerceAtLeast(64)
    private val lowPassCoefficient = (1.0 - exp(-2.0 * PI * 140.0 / sampleRate.coerceAtLeast(1))).toFloat()
    private var lowPass = 0f
    private val splitCoefficients = floatArrayOf(150f, 600f, 2500f).map { (1.0 - exp(-2.0 * PI * it / sampleRate.coerceAtLeast(1))).toFloat() }.toFloatArray()
    private val splits = FloatArray(3)
    private val bandSums = FloatArray(AudioEnergy.BANDS)
    private val ringBands = Array(AudioEnergy.BANDS) { FloatArray(RING) }
    private val bandPeaks = FloatArray(AudioEnergy.BANDS) { .01f }
    private var chunkSum = 0f
    private var chunkCount = 0
    private var framesWritten = 0L
    private val ringEnd = LongArray(RING)
    private val ringEnergy = FloatArray(RING)
    private var ringNext = 0
    private var ringSize = 0
    private var peak = 0.02f
    private var average = 0f

    // ---- 频谱（FFT）
    private val fftSize = Integer.highestOneBit((sampleRate * .046f).toInt().coerceAtLeast(512)).coerceIn(1024, 8192)
    private val history = FloatArray(fftSize)
    private var historyAt = 0
    private val window = FloatArray(fftSize) { (0.5 - 0.5 * Math.cos(2.0 * PI * it / (fftSize - 1))).toFloat() }
    private val windowSum = window.sum()
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private val bitReverse = IntArray(fftSize).also { table ->
        val bits = Integer.numberOfTrailingZeros(fftSize)
        for (i in table.indices) table[i] = Integer.reverse(i) ushr (32 - bits)
    }
    private val cosTable = FloatArray(fftSize / 2) { Math.cos(2.0 * PI * it / fftSize).toFloat() }
    private val sinTable = FloatArray(fftSize / 2) { -Math.sin(2.0 * PI * it / fftSize).toFloat() }
    private val ringSpectrum = Array(RING) { FloatArray(AudioEnergy.SPECTRUM) }
    // 每个频谱格对应的 FFT 区间
    private val binLow = IntArray(AudioEnergy.SPECTRUM)
    private val binHigh = IntArray(AudioEnergy.SPECTRUM)
    private val binTilt = FloatArray(AudioEnergy.SPECTRUM)
    init {
        val hzPerBin = sampleRate.coerceAtLeast(1).toFloat() / fftSize
        for (i in 0 until AudioEnergy.SPECTRUM) {
            val lo = AudioEnergy.spectrumHz(i - .5f)
            val hi = AudioEnergy.spectrumHz(i + .5f)
            binLow[i] = (lo / hzPerBin).toInt().coerceIn(1, fftSize / 2 - 1)
            binHigh[i] = (hi / hzPerBin).toInt().coerceIn(binLow[i], fftSize / 2 - 1)
            binTilt[i] = (3.0 * Math.log(AudioEnergy.spectrumHz(i.toFloat()) / 1000.0) / Math.log(2.0)).toFloat()
        }
    }

    override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
        val start = buffer.position()
        val result = super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
        if (enabled) {
            val end = buffer.position()
            if (end > start) runCatching { if (dsd != null) analyzeDsd(dsd, buffer, start, end) else analyze(buffer, start, end) }
        }
        return result
    }

    override fun getPositionUs(): Long {
        val position = super.getPositionUs()
        if (enabled && position >= 0 && ringSize > 0) publish(position * sampleRate / 1_000_000L)
        return position
    }

    override fun flush() {
        super.flush()
        dsd?.reset()
        framesWritten = 0L
        ringNext = 0
        ringSize = 0
        lowPass = 0f
        splits.fill(0f)
        bandSums.fill(0f)
        chunkSum = 0f
        chunkCount = 0
        AudioEnergy.silence()
    }

    override fun pause() {
        super.pause()
        AudioEnergy.silence()
    }

    override fun release() {
        super.release()
        AudioEnergy.silence()
    }

    private fun analyzeDsd(dsd: DopToPcm, buffer: ByteBuffer, start: Int, end: Int) {
        val count = dsd.convert(buffer, start, (end - start) / (channels * DsdFormat.SAMPLE_BYTES))
        val bytes = count * channels * 4
        if (tap.capacity() < bytes) tap = ByteBuffer.allocateDirect(bytes).order(java.nio.ByteOrder.nativeOrder())
        tap.clear()
        dsd.putFloat(count, tap)
        analyze(tap, 0, bytes)
    }

    private fun analyze(buffer: ByteBuffer, start: Int, end: Int) {
        val frameBytes = bytesPerSample * channels
        var index = start
        while (index + frameBytes <= end) {
            var sum = 0f
            for (channel in 0 until channels) sum += sample(buffer, index + channel * bytesPerSample)
            val mono = sum / channels
            lowPass += lowPassCoefficient * (mono - lowPass)
            chunkSum += lowPass * lowPass
            for (s in 0 until 3) splits[s] += splitCoefficients[s] * (mono - splits[s])
            val b0 = splits[0]
            val b1 = splits[1] - splits[0]
            val b2 = splits[2] - splits[1]
            val b3 = mono - splits[2]
            bandSums[0] += b0 * b0
            bandSums[1] += b1 * b1
            bandSums[2] += b2 * b2
            bandSums[3] += b3 * b3
            history[historyAt] = mono
            historyAt = (historyAt + 1) % fftSize
            chunkCount++
            framesWritten++
            if (chunkCount >= chunkFrames) {
                ringEnd[ringNext] = framesWritten
                ringEnergy[ringNext] = sqrt(chunkSum / chunkCount)
                for (b in 0 until AudioEnergy.BANDS) {
                    ringBands[b][ringNext] = sqrt(bandSums[b] / chunkCount)
                    bandSums[b] = 0f
                }
                spectrumInto(ringSpectrum[ringNext])
                ringNext = (ringNext + 1) % RING
                ringSize = (ringSize + 1).coerceAtMost(RING)
                chunkSum = 0f
                chunkCount = 0
            }
            index += frameBytes
        }
    }

    /** 对最近 fftSize 个采样做加窗 FFT，按对数频段取峰值，换算成 0～1。 */
    private fun spectrumInto(out: FloatArray) {
        val n = fftSize
        for (i in 0 until n) {
            val j = bitReverse[i]
            re[j] = history[(historyAt + i) % n] * window[i]
            im[j] = 0f
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val l = j + half
                    val tr = wr * re[l] - wi * im[l]
                    val ti = wr * im[l] + wi * re[l]
                    re[l] = re[j] - tr
                    im[l] = im[j] - ti
                    re[j] += tr
                    im[j] += ti
                    k += step
                }
                start += size
            }
            size *= 2
        }
        val scale = 2f / windowSum
        for (b in out.indices) {
            var best = 0f
            for (k in binLow[b]..binHigh[b]) {
                val power = re[k] * re[k] + im[k] * im[k]
                if (power > best) best = power
            }
            val amplitude = sqrt(best) * scale
            val db = 20f * kotlin.math.log10(amplitude + 1e-7f) + binTilt[b]
            out[b] = ((db + 72f) / 60f).coerceIn(0f, 1f)
        }
    }

    private fun sample(buffer: ByteBuffer, at: Int): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> buffer.getShort(at) / 32768f
        C.ENCODING_PCM_24BIT -> {
            val b0 = buffer.get(at).toInt() and 0xFF
            val b1 = buffer.get(at + 1).toInt() and 0xFF
            val b2 = buffer.get(at + 2).toInt()
            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
        }
        C.ENCODING_PCM_32BIT -> buffer.getInt(at) / 2147483648f
        C.ENCODING_PCM_FLOAT -> buffer.getFloat(at)
        else -> 0f
    }

    private fun publish(frame: Long) {
        var energy = -1f
        var heard = -1
        for (step in 1..ringSize) {
            val slot = (ringNext - step + RING) % RING
            if (ringEnd[slot] <= frame + chunkFrames) {
                energy = ringEnergy[slot]
                heard = slot
                if (ringEnd[slot] <= frame) break
            }
        }
        if (energy < 0f) return
        for (b in 0 until AudioEnergy.BANDS) {
            val value = ringBands[b][heard]
            bandPeaks[b] = max(value, bandPeaks[b] * 0.9993f).coerceAtLeast(0.004f)
            AudioEnergy.bands[b] = (value / bandPeaks[b]).coerceIn(0f, 1f)
        }
        System.arraycopy(ringSpectrum[heard], 0, AudioEnergy.spectrum, 0, AudioEnergy.SPECTRUM)
        AudioEnergy.spectrumStamp = System.nanoTime()
        peak = max(energy, peak * 0.9995f).coerceAtLeast(0.01f)
        val level = (energy / peak).coerceIn(0f, 1f)
        average += (level - average) * 0.04f
        AudioEnergy.level = level
        AudioEnergy.beat = ((level - average) * 2.6f).coerceIn(0f, 1f)
        AudioEnergy.stamp = System.nanoTime()
    }

    private companion object {
        const val RING = 512
    }
}
