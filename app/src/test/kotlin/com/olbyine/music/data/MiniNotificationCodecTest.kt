package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

class MiniNotificationCodecTest {
    @Test
    fun fragmentedAndCoalescedFramesPreserveProperties() {
        val source = MiniNotificationCodec.frame(1, 2, 3) + MiniNotificationCodec.frame(7, 3, 4, MiniNotificationCodec.properties(mapOf(5 to "hello", 0 to 123)))
        val reader = MiniNotificationCodec.FrameReader()
        val frames = source.flatMap { reader.push(byteArrayOf(it)) }
        assertEquals(listOf(1 to 2, 7 to 3), frames.map { MiniNotificationCodec.packet(it).let { p -> p.service to p.command } })
        assertEquals("hello", MiniNotificationCodec.readProperties(MiniNotificationCodec.packet(frames[1]).body)[5])
        assertEquals(2, MiniNotificationCodec.FrameReader().push(source).size)
        assertArrayEquals(byteArrayOf(2, 0, 3, 49, 50, 51, 5, 5, 104, 101, 108, 108, 111), MiniNotificationCodec.properties(mapOf(5 to "hello", 0 to 123)))
    }

    @Test
    fun compressedZeroLengthEnvelopeKeepsReceiptHeader() {
        val raw = byteArrayOf(12, 0, 0, 0, 0, 0, 0, 0, 0, 7, 3, 0, 0, 0) + MiniNotificationCodec.properties(mapOf(0 to 123, 1 to 100, 5 to "hello"))
        val zipped = ByteArrayOutputStream().also { sink -> DeflaterOutputStream(sink).use { it.write(raw) } }.toByteArray()
        val size = ByteArray(4) { (raw.size ushr (8 * it)).toByte() }
        val outer = MiniNotificationCodec.FrameReader().push(MiniNotificationCodec.frame(4, 1, 2, size + zipped)).single()
        outer[4] = 1
        val decoded = MiniNotificationCodec.embedded(MiniNotificationCodec.packet(outer).body)
        assertEquals(12L, decoded.deliveryId)
        assertArrayEquals(byteArrayOf(0, 7, 3, 1, 0, 0), decoded.header)
        assertEquals("hello", MiniNotificationCodec.readProperties(decoded.packet.body)[5])
    }

    @Test
    fun rejectsMalformedLengthsPropertiesAndInflation() {
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.FrameReader().push(byteArrayOf(-1, -1, -1, -1)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.FrameReader().push(byteArrayOf(4, 0, 0, 0, 0)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.readProperties(byteArrayOf(1, 5, 127)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.readProperties(byteArrayOf(2, 5, 0, 5, 0)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.readProperties(byteArrayOf(0, 0)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.readProperties(byteArrayOf(-127, 2)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.embedded(ByteArray(8)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.packet(byteArrayOf(1, 1, 0, 0, 2)) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.varint(1048577) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.StreamCipher(ByteArray(0)) }
        val zipped = ByteArrayOutputStream().also { sink -> DeflaterOutputStream(sink).use { it.write(ByteArray(1048577)) } }.toByteArray()
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.packet(byteArrayOf(4, 1, 0, 0, 1, 0, 0, 16, 0) + zipped) }
        assertThrows(IllegalArgumentException::class.java) { MiniNotificationCodec.packet(byteArrayOf(4, 1, 0, 0, 1, 0, 0, 0, 0) + zipped.copyOf(3)) }
    }

    @Test
    fun rc4MatchesPublishedVectorAcrossChunks() {
        val cipher = MiniNotificationCodec.StreamCipher("Key".toByteArray())
        val encrypted = cipher.transform("Plain".toByteArray()) + cipher.transform("text".toByteArray())
        assertEquals("bbf316e8d940af0ad3", encrypted.joinToString("") { "%02x".format(it.toInt() and 255) })
    }
}
