package com.olbyine.music.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import com.olbyine.music.data.UserSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HiResOutputTest {
    /** 每次最多收 [chunk] 字节的假输出，模拟系统缓冲写不下 */
    private class Sink(private val chunk: Int) {
        val bytes = java.io.ByteArrayOutputStream()
        val output = Proxy.newProxyInstance(AudioOutput::class.java.classLoader, arrayOf(AudioOutput::class.java)) { _, method, args ->
            if (method.name == "write") {
                val buffer = args[0] as ByteBuffer
                val part = ByteArray(minOf(chunk, buffer.remaining()))
                buffer.get(part)
                bytes.write(part)
                !buffer.hasRemaining()
            } else null
        } as AudioOutput

        fun data(): ByteBuffer = ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder())
    }

    private fun floats(vararg values: Float): ByteBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).apply { values.forEach(::putFloat); flip() }

    private fun drain(output: AudioOutput, buffer: ByteBuffer) {
        var turns = 0
        while (!output.write(buffer, 1, 0L)) check(++turns < 1_000)
        assertFalse(buffer.hasRemaining())
    }

    @After
    fun reset() = AudioEffects.update(UserSettings())

    @Test
    fun `只有三星的浮点输出会改`() {
        assertEquals(C.ENCODING_PCM_32BIT, HiResOutput.systemEncoding(C.ENCODING_PCM_FLOAT, "samsung", 34))
        assertEquals(C.ENCODING_PCM_16BIT, HiResOutput.systemEncoding(C.ENCODING_PCM_FLOAT, "samsung", 30))
        assertEquals(C.ENCODING_PCM_16BIT, HiResOutput.systemEncoding(C.ENCODING_PCM_16BIT, "samsung", 34))
        assertEquals(C.ENCODING_PCM_FLOAT, HiResOutput.systemEncoding(C.ENCODING_PCM_FLOAT, "Xiaomi", 34))
    }

    @Test
    fun `浮点转 32 位整数，写不完能接着写，超过满幅的削平`() {
        val sink = Sink(chunk = 8)
        drain(FloatToIntOutput(sink.output, C.ENCODING_PCM_32BIT), floats(0f, .5f, -.5f, 1f, -1f, 1.4f, -1.4f, Float.NaN).asReadOnlyBuffer().order(ByteOrder.nativeOrder()))
        val data = sink.data().asIntBuffer()
        val values = IntArray(data.remaining()).also(data::get).toList()
        assertEquals(listOf(0, 1 shl 30, -(1 shl 30), Int.MAX_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MIN_VALUE, 0), values)
    }

    @Test
    fun `浮点转 16 位时进度按原来的长度走`() {
        val sink = Sink(chunk = 4)
        val output = FloatToIntOutput(sink.output, C.ENCODING_PCM_16BIT)
        val input = floats(0f, .5f, 1.2f, -1f)
        assertFalse(output.write(input, 1, 0L))
        assertEquals(8, input.position())
        drain(output, input)
        val data = sink.data().asShortBuffer()
        assertEquals(listOf<Short>(0, 16384, 32767, -32768), ShortArray(data.remaining()).also(data::get).toList())
    }

    @Test
    fun `清空后丢掉没写完的旧数据`() {
        val sink = Sink(chunk = 4)
        val output = FloatToIntOutput(sink.output, C.ENCODING_PCM_32BIT)
        output.write(floats(.5f, .5f), 1, 0L)
        output.flush()
        drain(output, floats(-.5f))
        val data = sink.data().asIntBuffer()
        assertEquals(listOf(1 shl 30, -(1 shl 30)), IntArray(data.remaining()).also(data::get).toList())
    }

    @Test
    fun `解码器给的只读缓冲也能处理声道平衡`() {
        AudioEffects.update(UserSettings(balance = 1f))
        val config = AudioOutputProvider.OutputConfig.Builder().setEncoding(C.ENCODING_PCM_FLOAT).setSampleRate(48_000)
            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO).setBufferSize(4_096).build()
        val sink = Sink(chunk = 8)
        drain(EffectsOutput(sink.output, config), floats(.5f, .5f, .25f, .25f).asReadOnlyBuffer().order(ByteOrder.nativeOrder()))
        val data = sink.data().asFloatBuffer()
        assertEquals(listOf(0f, .5f, 0f, .25f), FloatArray(data.remaining()).also(data::get).toList())
        assertTrue(config.encoding == C.ENCODING_PCM_FLOAT)
    }
}
