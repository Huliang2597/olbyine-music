package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class FlacTagRoundTripTest {
    private fun streamInfo(sampleRate: Int, totalSamples: Long): ByteArray {
        val data = ByteArray(34)
        data[10] = ((sampleRate shr 12) and 0xFF).toByte()
        data[11] = ((sampleRate shr 4) and 0xFF).toByte()
        data[12] = (((sampleRate and 0xF) shl 4) or (1 shl 1)).toByte()
        data[13] = (15 shl 4).toByte()
        data[14] = ((totalSamples shr 24) and 0xFF).toByte()
        data[15] = ((totalSamples shr 16) and 0xFF).toByte()
        data[16] = ((totalSamples shr 8) and 0xFF).toByte()
        data[17] = (totalSamples and 0xFF).toByte()
        return data
    }

    private fun minimalFlac(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        val info = streamInfo(44_100, 441_000)
        out.write(byteArrayOf(0x80.toByte(), 0, 0, 34))
        out.write(info)
        out.write(ByteArray(512) { 0x11 })
        return out.toByteArray()
    }

    private fun vorbisContentLength(block: ByteArray): Int {
        fun intAt(offset: Int): Int =
            (block[offset].toInt() and 0xFF) or
                ((block[offset + 1].toInt() and 0xFF) shl 8) or
                ((block[offset + 2].toInt() and 0xFF) shl 16) or
                ((block[offset + 3].toInt() and 0xFF) shl 24)
        var offset = 0
        offset += 4 + intAt(offset)
        val count = intAt(offset)
        offset += 4
        repeat(count) {
            val length = intAt(offset)
            offset += 4 + length
        }
        return offset
    }

    @Test
    fun writtenVorbisBlockHasNoTrailingBytes() {
        val file = Files.createTempFile("olbyine-flac", ".flac").toFile()
        try {
            file.writeBytes(minimalFlac())
            val cover = ByteArray(64) { 0x22 }
            val written = AudioTagWriter.write(
                file,
                "flac",
                AudioTags("Sepia Dream", "Kakun", "Emotional PURPLE", "Kakun", 0, 0, cover),
            )
            assertTrue(written)
            val data = file.readBytes()
            var pos = 4
            var vorbis: ByteArray? = null
            var last = false
            while (!last) {
                val head = data[pos].toInt()
                last = (head and 0x80) != 0
                val type = head and 0x7F
                val length = ((data[pos + 1].toInt() and 0xFF) shl 16) or
                    ((data[pos + 2].toInt() and 0xFF) shl 8) or
                    (data[pos + 3].toInt() and 0xFF)
                if (type == 4) vorbis = data.copyOfRange(pos + 4, pos + 4 + length)
                pos += 4 + length
            }
            assertNotNull(vorbis)
            assertEquals(vorbis!!.size, vorbisContentLength(vorbis))
        } finally {
            file.delete()
        }
    }

    @Test
    fun readerSurvivesTrailingBytesAndReadsDuration() {
        val block = java.io.ByteArrayOutputStream()
        val vendor = "Olbyine".toByteArray(Charsets.UTF_8)
        fun le(value: Int) = byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 24) and 0xFF).toByte(),
        )
        block.write(le(vendor.size))
        block.write(vendor)
        val fields = listOf("TITLE=Sepia Dream", "ARTIST=Kakun", "ALBUM=Emotional PURPLE")
        block.write(le(fields.size))
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            block.write(le(bytes.size))
            block.write(bytes)
        }
        block.write(ByteArray(4))
        val vorbis = block.toByteArray()

        val out = java.io.ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0, 0, 0, 34))
        out.write(streamInfo(44_100, 441_000))
        out.write(byteArrayOf(0x84.toByte(), ((vorbis.size shr 16) and 0xFF).toByte(), ((vorbis.size shr 8) and 0xFF).toByte(), (vorbis.size and 0xFF).toByte()))
        out.write(vorbis)
        out.write(ByteArray(256) { 0x33 })

        val tags = readFlacTags(ByteArrayInputStream(out.toByteArray()))
        assertNotNull(tags)
        assertEquals("Sepia Dream", tags!!.title)
        assertEquals("Kakun", tags.artist)
        assertEquals("Emotional PURPLE", tags.album)
        assertEquals(10_000L, tags.durationMs)
    }

    @Test
    fun readsRealDownloadWithOversizedVorbisBlock() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("broken_vorbis.flac")!!.use { it.readBytes() }
        val tags = readFlacTags(ByteArrayInputStream(bytes))
        assertNotNull(tags)
        assertEquals("Sepia Dream", tags!!.title)
        assertEquals("Kakun", tags.artist)
        assertEquals("Emotional PURPLE", tags.album)
        assertEquals(252_005L, tags.durationMs)
    }
}
