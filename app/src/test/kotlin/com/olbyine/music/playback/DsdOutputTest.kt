package com.olbyine.music.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DsdOutputTest {
    private val dsd64 = 2_822_400

    private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02X".format(it) }
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun direct(data: ByteArray): ByteBuffer =
        ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).apply { put(data); flip() }

    /** 一阶 Σ-Δ 调制的正弦，得到真正能听的 DSD 位流 */
    private fun sine(perChannel: Int, hz: Double, amplitude: Double = .5): ByteArray {
        val out = ByteArray(perChannel)
        var error = 0.0
        for (i in 0 until perChannel * 8) {
            val v = amplitude * sin(2 * Math.PI * hz * i / dsd64)
            val bit = if (v + error >= 0) 1 else 0
            error += v - if (bit == 1) 1.0 else -1.0
            if (bit == 1) out[i / 8] = (out[i / 8].toInt() or (0x80 shr (i % 8))).toByte()
        }
        return out
    }

    private fun packed(left: ByteArray, right: ByteArray): ByteArray {
        val src = left + right
        val out = ByteArray(DsdFormat.packedBytes(left.size, 2))
        DsdFormat.pack(src, left.size, 2, left.size, out)
        return out
    }

    // ───────── 打包与转换

    @Test
    fun packsBlocksAndInterleavedBytesTheSameWay() {
        val out = ByteArray(24)
        val expected = "02 01 05 12 11 05 04 03 FA 14 13 FA"
        assertEquals(12, DsdFormat.pack(bytes(1, 2, 3, 4, 0, 0, 0x11, 0x12, 0x13, 0x14, 0, 0), 4, 2, 6, out))
        assertEquals(expected, hex(out.copyOf(12)))
        assertEquals(12, DsdFormat.pack(bytes(1, 0x11, 2, 0x12, 3, 0x13, 4, 0x14), 4, 2, 0, out))
        assertEquals(expected, hex(out.copyOf(12)))
    }

    @Test
    fun oddTailIsFilledWithDsdSilenceToAWholePair() {
        val out = ByteArray(DsdFormat.packedBytes(5, 1))
        assertEquals(12, DsdFormat.pack(bytes(1, 2, 3, 4, 5), 5, 1, 5, out))
        assertEquals("02 01 05 04 03 FA 69 05 05 69 69 FA", hex(out))
    }

    @Test
    fun dopTurnsIntoTheSamePcmAsConvertingTheFileDirectly() {
        val left = sine(8_192, 1_000.0)
        val right = sine(8_192, 440.0)
        val conv = DsdToPcm(dsd64)
        val expected = FloatArray((left.size / conv.bytesPerOutput + 1) * 2)
        var count = 0
        for ((ch, data) in listOf(left, right).withIndex()) {
            count = conv.Channel().process(data, 0, data.size, 1, expected, ch, 2)
        }
        val dop = packed(left, right)
        // 分几次喂也一样
        val pcm = DopToPcm(dsd64, 2)
        val input = direct(dop)
        val out = ByteBuffer.allocate(expected.size * 4).order(ByteOrder.nativeOrder())
        var frame = 0
        var produced = 0
        while (frame < left.size / 2) {
            val take = minOf(1_001, left.size / 2 - frame)
            val n = pcm.convert(input, frame * 6, take)
            pcm.putFloat(n, out)
            produced += n
            frame += take
        }
        assertEquals(count, produced)
        for (i in 0 until count * 2) assertEquals("$i", expected[i], out.getFloat(i * 4), 0f)
    }

    // ───────── 直通还是转换

    private class FakeSink {
        val formats = mutableListOf<Format>()
        val written = mutableListOf<Pair<Long, ByteArray>>()
        var parameters: PlaybackParameters = PlaybackParameters.DEFAULT
        var skip = false
        var accept = true
        var failure: Exception? = null
        var flushes = 0
        val sink = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
            when (method.name) {
                "configure" -> { formats += args[0] as Format; null }
                "handleBuffer" -> {
                    failure?.let { throw it }
                    if (accept) {
                        val buffer = args[0] as ByteBuffer
                        written += (args[1] as Long) to ByteArray(buffer.remaining()).also { buffer.get(it) }
                    }
                    accept
                }
                "getPlaybackParameters" -> parameters
                "setPlaybackParameters" -> { parameters = args[0] as PlaybackParameters; null }
                "getSkipSilenceEnabled" -> skip
                "setSkipSilenceEnabled" -> { skip = args[0] as Boolean; null }
                "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                "flush" -> { flushes++; null }
                else -> when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            }
        } as AudioSink
        val data: ByteArray get() = written.fold(ByteArray(0)) { all, (_, part) -> all + part }
    }

    @Test
    fun directPathPassesEveryByteAndKeepsTime() {
        val fake = FakeSink()
        val sink = DsdSink(fake.sink, null, driverObstacle = { null })
        val data = packed(Random(1).nextBytes(80_000), Random(2).nextBytes(80_000))
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        assertTrue(sink.handleBuffer(direct(data), 1_000_000, 1))
        assertArrayEquals(data, fake.data)
        assertTrue(DsdFormat.matches(fake.formats.single()))
        assertEquals(listOf(1_000_000L, 1_092_879L, 1_185_759L), fake.written.map { it.first })
    }

    @Test
    fun withoutADacDsdBecomesPcm() {
        val fake = FakeSink()
        var route: DsdRoute? = null
        val sink = DsdSink(fake.sink, null, onRoute = { _, r -> route = r }, driverObstacle = { "没有开启 USB 独占" })
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        assertTrue(sink.handleBuffer(direct(packed(sine(65_536, 1_000.0), sine(65_536, 1_000.0))), 0, 1))
        val format = fake.formats.single()
        assertEquals(44_100, format.sampleRate)
        assertEquals(C.ENCODING_PCM_24BIT, format.pcmEncoding)
        assertNull(format.codecs)
        assertEquals("没有开启 USB 独占", route?.obstacle)
        // 65536 字节 × 8 位 / 64 = 8192 个采样；峰值应当就是调制前的 0.5
        val pcm = fake.data
        assertEquals(8_192 * 6, pcm.size)
        val peak = (1_000 until 8_192).maxOf { i ->
            val at = i * 6
            abs(((pcm[at].toInt() and 0xFF) or ((pcm[at + 1].toInt() and 0xFF) shl 8) or (pcm[at + 2].toInt() shl 16)) / 8_388_608f)
        }
        assertEquals(.5f, peak, .02f)
    }

    @Test
    fun switchesWhilePlayingOnlyBetweenPieces() {
        val fake = FakeSink()
        var obstacle: String? = null
        val sink = DsdSink(fake.sink, null, driverObstacle = { obstacle })
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        val buffer = direct(packed(Random(1).nextBytes(8_192), Random(2).nextBytes(8_192)))
        fake.accept = false
        assertFalse(sink.handleBuffer(buffer, 0, 1))
        obstacle = "拔掉了"
        assertFalse(sink.handleBuffer(buffer, 0, 1))
        assertEquals("已经交出去的那段不能换格式", 1, fake.formats.size)
        fake.accept = true
        assertTrue(sink.handleBuffer(buffer, 0, 1))
        assertTrue(sink.handleBuffer(direct(packed(ByteArray(8_192), ByteArray(8_192))), 46_439, 1))
        assertEquals(listOf(176_400, 44_100), fake.formats.map { it.sampleRate })
        obstacle = null
        assertTrue(sink.handleBuffer(direct(packed(ByteArray(8_192), ByteArray(8_192))), 92_879, 1))
        assertEquals(listOf(176_400, 44_100, 176_400), fake.formats.map { it.sampleRate })
    }

    @Test
    fun newSessionDropsThePendingPieceAndSwitchesAtOnce() {
        val fake = FakeSink()
        var obstacle: String? = null
        val sink = DsdSink(fake.sink, null, driverObstacle = { obstacle })
        sink.setAudioSessionId(7)
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        val buffer = direct(packed(ByteArray(8_192), ByteArray(8_192)))
        fake.accept = false
        assertFalse(sink.handleBuffer(buffer, 0, 1))
        sink.setAudioSessionId(7)
        assertEquals("会话没变就不清空", 0, fake.flushes)
        obstacle = "拔掉了"
        sink.setAudioSessionId(8)
        assertEquals(1, fake.flushes)
        fake.accept = true
        assertTrue(sink.handleBuffer(buffer, 0, 1))
        assertEquals(listOf(176_400, 44_100), fake.formats.map { it.sampleRate })
        assertEquals(1_024 * 6, fake.data.size)
    }

    @Test
    fun speedNeverReachesDsdData() {
        val fake = FakeSink()
        val sink = DsdSink(fake.sink, null, driverObstacle = { null })
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        val buffer = direct(packed(ByteArray(8_192), ByteArray(8_192)))
        fake.accept = false
        sink.handleBuffer(buffer, 0, 1)
        sink.playbackParameters = PlaybackParameters(1.5f)
        sink.skipSilenceEnabled = true
        assertEquals(PlaybackParameters(1.5f), sink.playbackParameters)
        assertEquals("直通的数据还没送完", PlaybackParameters.DEFAULT, fake.parameters)
        assertFalse(fake.skip)
        fake.accept = true
        sink.handleBuffer(buffer, 0, 1)
        sink.handleBuffer(direct(packed(ByteArray(8_192), ByteArray(8_192))), 46_439, 1)
        assertEquals(44_100, fake.formats.last().sampleRate)
        assertEquals(PlaybackParameters(1.5f), fake.parameters)
        assertTrue(fake.skip)
        sink.playbackParameters = PlaybackParameters.DEFAULT
        sink.skipSilenceEnabled = false
        assertEquals(PlaybackParameters.DEFAULT, fake.parameters)
        sink.handleBuffer(direct(packed(ByteArray(8_192), ByteArray(8_192))), 92_879, 1)
        assertEquals(176_400, fake.formats.last().sampleRate)
    }

    @Test
    fun speedChangedDuringDsdAppliesToTheNextOrdinarySong() {
        val fake = FakeSink()
        val sink = DsdSink(fake.sink, null, driverObstacle = { null })
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        sink.playbackParameters = PlaybackParameters(1.25f)
        val flac = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setChannelCount(2).setSampleRate(44_100)
            .setPcmEncoding(C.ENCODING_PCM_16BIT).build()
        sink.configure(flac, 0, null)
        assertEquals(PlaybackParameters(1.25f), fake.parameters)
        val data = Random(3).nextBytes(400)
        assertTrue(sink.handleBuffer(direct(data), 0, 1))
        assertArrayEquals("普通音频原样经过", data, fake.data)
    }

    @Test
    fun refusedDsdFallsBackToPcm() {
        val fake = FakeSink()
        var obstacle: String? = null
        val sink = DsdSink(fake.sink, null, driverObstacle = { obstacle })
        sink.configure(DsdFormat.of(dsd64, 2), 0, null)
        val buffer = direct(packed(ByteArray(8_192), ByteArray(8_192)))
        val format = DsdFormat.of(dsd64, 2)
        val delegate = fake
        delegate.failure = AudioSink.InitializationException(0, 176_400, 12, C.ENCODING_PCM_24BIT, 0, format, false, null)
        obstacle = null
        val thrown = runCatching { sink.handleBuffer(buffer, 0, 1) }.exceptionOrNull()
        assertTrue("还能直通时如实报错", thrown is AudioSink.InitializationException)
        obstacle = "DAC 没有接受 DSD 格式"
        delegate.failure = null
        assertTrue(sink.handleBuffer(buffer, 0, 1))
    }

    // ───────── 从文件到输出，走真正的播放器

    /** 假输出：记下收到的字节，按写入量推进时间 */
    private class Output(val config: AudioOutputProvider.OutputConfig) {
        val bytes = ByteArrayOutputStream()
        private val frameBytes = Integer.bitCount(config.channelMask) * when (config.encoding) { C.ENCODING_PCM_FLOAT -> 4; C.ENCODING_PCM_24BIT -> 3; else -> 2 }
        private val listeners = mutableListOf<AudioOutput.Listener>()
        private var playing = false
        val output = Proxy.newProxyInstance(AudioOutput::class.java.classLoader, arrayOf(AudioOutput::class.java)) { self, method, args ->
            when (method.name) {
                "addListener" -> { listeners += args[0] as AudioOutput.Listener; null }
                "release" -> { listeners.toList().forEach { it.onReleased() }; null }
                "play" -> { playing = true; null }
                "pause" -> { playing = false; null }
                "write" -> {
                    val buffer = args[0] as ByteBuffer
                    // 每次只收一部分，且不是整块，模拟真实缓冲
                    val take = minOf(buffer.remaining(), 4_999 * frameBytes)
                    val part = ByteArray(take).also { buffer.get(it) }
                    synchronized(bytes) { bytes.write(part) }
                    !buffer.hasRemaining()
                }
                "getPositionUs" -> if (playing) synchronized(bytes) { bytes.size() }.toLong() / frameBytes * 1_000_000 / config.sampleRate else 0L
                "getSampleRate" -> config.sampleRate
                "getAudioSessionId" -> config.audioSessionId
                "getBufferSizeInFrames" -> 44_100L
                "getPlaybackParameters" -> PlaybackParameters.DEFAULT
                "canReuseAudioOutput" -> args.filterIsInstance<AudioOutputProvider.OutputConfig>().toSet().size == 1
                "isOffloadedPlayback", "isStalled" -> false
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === args[0]
                "toString" -> "Output"
                else -> null
            }
        } as AudioOutput
    }

    private fun dsf(left: ByteArray, right: ByteArray): File {
        val blocks = (left.size + 4_095) / 4_096
        val data = ByteBuffer.allocate(blocks * 8_192)
        for (b in 0 until blocks) for (src in listOf(left, right)) {
            val block = ByteArray(4_096)
            src.copyInto(block, 0, b * 4_096, minOf(src.size, (b + 1) * 4_096))
            // DSF 里低位在前
            data.put(ByteArray(4_096) { Integer.reverse(block[it].toInt() and 0xFF).ushr(24).toByte() })
        }
        val total = 28 + 52 + 12 + data.capacity()
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.put("DSD ".toByteArray()).putLong(28).putLong(total.toLong()).putLong(0)
        out.put("fmt ".toByteArray()).putLong(52).putInt(1).putInt(0).putInt(2).putInt(2).putInt(dsd64).putInt(1)
            .putLong(left.size * 8L).putInt(4_096).putInt(0)
        out.put("data".toByteArray()).putLong(12L + data.capacity()).put(data.array())
        return File.createTempFile("tone", ".dsf").apply { writeBytes(out.array()); deleteOnExit() }
    }

    private fun play(file: File, driverObstacle: (Int) -> String?, float: Boolean = true, refuse: () -> Boolean = { false }): List<Output> {
        val context = RuntimeEnvironment.getApplication()
        val outputs = Collections.synchronizedList(mutableListOf<Output>())
        val provider = object : ForwardingAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build()) {
            override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                if (DsdFormat.matches(config) && refuse()) throw AudioOutputProvider.InitializationException(IllegalStateException("拒绝"))
                return Output(config).also { outputs += it }.output
            }
        }
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DsdSink(DefaultAudioSink.Builder(context).setEnableFloatOutput(float).build(), null, driverObstacle = driverObstacle)
        }
        val player = ExoPlayer.Builder(context, renderers).setAudioOutputProvider(provider).build()
        try {
            player.setMediaSource(
                ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context), ExtractorsFactory { arrayOf(DsdExtractor()) })
                    .createMediaSource(MediaItem.fromUri("file://${file.absolutePath}")),
            )
            player.prepare()
            player.play()
            val deadline = System.nanoTime() + 8_000_000_000L
            while (player.playbackState != Player.STATE_ENDED && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10))
                player.playerError?.let { throw it }
                Thread.sleep(2)
            }
            assertEquals("没有播完", Player.STATE_ENDED, player.playbackState)
        } finally {
            player.release()
        }
        return outputs.toList()
    }

    @Test
    fun aDsfFileReachesTheDacBitForBit() {
        val left = Random(11).nextBytes(4_096 * 40)
        val right = Random(12).nextBytes(4_096 * 40)
        val file = dsf(left, right)
        for (float in listOf(true, false)) {
            val output = play(file, { null }, float).single()
            assertTrue(DsdFormat.matches(output.config))
            assertEquals(176_400, output.config.sampleRate)
            assertEquals(C.ENCODING_PCM_24BIT, output.config.encoding)
            // 第一个字节起就要一致：内核开头的 20 毫秒淡入不能碰到它。每 4096 字节一块，标记的奇偶在块内交替
            assertArrayEquals(packed(left, right), output.bytes.toByteArray())
        }
    }

    @Test
    fun theSameFilePlaysAsPcmWithoutADac() {
        val tone = sine(4_096 * 40, 1_000.0)
        val output = play(dsf(tone, tone), { "没有连接 USB DAC" }).single()
        assertFalse(DsdFormat.matches(output.config))
        assertEquals(44_100, output.config.sampleRate)
        val data = ByteBuffer.wrap(output.bytes.toByteArray()).order(ByteOrder.nativeOrder())
        assertEquals(4_096 * 40 / 8 * 8, data.capacity())
        val peak = (2_000 until data.capacity() / 4).maxOf { abs(data.getFloat(it * 4)) }
        assertEquals(.5f, peak, .02f)
    }

    @Test
    fun aDacThatRefusesDsdStillPlaysTheWholeSong() {
        val tone = sine(4_096 * 40, 1_000.0)
        var refused = false
        val outputs = play(dsf(tone, tone), { if (refused) "DAC 没有接受 DSD 格式" else null }, refuse = { refused = true; true })
        assertEquals(44_100, outputs.single().config.sampleRate)
        assertEquals(4_096 * 40, outputs.single().bytes.size())
    }

    @Test
    fun visualizersStillHearDsd() {
        val config = DsdFormat.tag(
            AudioOutputProvider.OutputConfig.Builder().setSampleRate(176_400).setEncoding(C.ENCODING_PCM_24BIT)
                .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO).build(),
        )
        AudioEnergy.silence()
        val fake = Output(config)
        val tap = EnergyTapOutput(fake.output, config)
        val tone = sine(65_536, 440.0)
        val buffer = direct(packed(tone, tone))
        tap.play()
        while (!tap.write(buffer, 1, 0)) Unit
        assertArrayEquals("频谱只是旁听", packed(tone, tone), fake.bytes.toByteArray())
        tap.positionUs
        assertTrue("音量 ${AudioEnergy.level}", AudioEnergy.level > .1f)
    }

    @Test
    fun unpluggingMidSongContinuesAsPcm() {
        val tone = sine(4_096 * 80, 1_000.0)
        var asked = 0
        val outputs = play(dsf(tone, tone), { if (++asked > 30) "没有连接 USB DAC" else null })
        assertEquals(listOf(176_400, 44_100), outputs.map { it.config.sampleRate })
        val dsdFrames = outputs[0].bytes.size() / 6
        val pcmFrames = outputs[1].bytes.size() / 8
        assertEquals("两段加起来正好是整首歌", tone.size / 2, dsdFrames + pcmFrames * 4)
    }
}
