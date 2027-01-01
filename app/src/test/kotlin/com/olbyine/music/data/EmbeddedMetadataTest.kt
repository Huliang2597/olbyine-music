package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EmbeddedMetadataTest {
    private val lyrics = (0 until 3000).joinToString("\n") { "[%02d:%02d.00]第%d句".format(it / 60, it % 60, it) }

    private fun le(value: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun frame(id: String, body: ByteArray) = id.toByteArray() + ByteBuffer.allocate(4).putInt(body.size).array() + ByteArray(2) + body

    private fun id3(vararg frames: ByteArray): ByteArray {
        val body = frames.fold(ByteArray(0)) { all, one -> all + one }
        val size = byteArrayOf((body.size shr 21 and 127).toByte(), (body.size shr 14 and 127).toByte(), (body.size shr 7 and 127).toByte(), (body.size and 127).toByte())
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + size + body
    }

    private fun utf16(text: String) = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)

    private val tag = id3(frame("USLT", byteArrayOf(1) + "chi".toByteArray() + utf16("") + ByteArray(2) + utf16("[00:01.00]你好")))

    private fun read(name: String, bytes: ByteArray) = EmbeddedLyrics.read(name, open = { bytes.inputStream() })

    @Test
    fun oggLyricsSpanningPagesAreJoined() {
        val entry = "LYRICS=$lyrics".toByteArray()
        val packet = byteArrayOf(3) + "vorbis".toByteArray() + le(0) + le(1) + le(entry.size) + entry + byteArrayOf(1)
        val out = ByteArrayOutputStream()
        fun page(sizes: ByteArray, data: ByteArray) {
            out.write("OggS".toByteArray() + ByteArray(22) + byteArrayOf(sizes.size.toByte()) + sizes + data)
        }
        page(byteArrayOf(30), ByteArray(30))
        val sizes = ByteArray(packet.size / 255) { -1 } + (packet.size % 255).toByte()
        var at = 0
        sizes.toList().chunked(255).forEach { part ->
            val length = part.sumOf { it.toInt() and 0xFF }
            page(part.toByteArray(), packet.copyOfRange(at, at + length))
            at += length
        }
        assertEquals(lyrics, read("a.ogg", out.toByteArray()))
    }

    @Test
    fun wavAndDsfLyricsComeFromTheirId3Tag() {
        val wav = "RIFF".toByteArray() + le(0) + "WAVE".toByteArray() + "data".toByteArray() + le(5) + ByteArray(6) + "id3 ".toByteArray() + le(tag.size) + tag
        assertEquals("[00:01.00]你好", read("a.wav", wav))
        val dsf = "DSD ".toByteArray() + ByteArray(16) + le(100) + le(0) + ByteArray(72) + tag
        assertEquals("[00:01.00]你好", read("a.dsf", dsf))
    }

    @Test
    fun utf16ComposerIsNotGarbled() {
        val bytes = id3(frame("TCOM", byteArrayOf(1) + utf16("久石让"))) + ByteArray(16)
        assertEquals(listOf("久石让"), ComposerTags.read { bytes.inputStream() })
    }
}
