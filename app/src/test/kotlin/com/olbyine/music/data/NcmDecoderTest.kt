package com.olbyine.music.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class NcmDecoderTest {
    private val coreKey = byteArrayOf(
        0x68, 0x7A, 0x48, 0x52, 0x41, 0x6D, 0x73, 0x6F, 0x35, 0x6B, 0x49, 0x6E, 0x62, 0x61, 0x78, 0x57,
    )

    private fun box(key: ByteArray): IntArray {
        val table = IntArray(256) { it }
        var last = 0
        var offset = 0
        for (i in 0 until 256) {
            val swap = table[i]
            val c = (swap + last + (key[offset].toInt() and 0xFF)) and 0xFF
            offset += 1
            if (offset >= key.size) offset = 0
            table[i] = table[c]
            table[c] = swap
            last = c
        }
        return table
    }

    private fun apply(plain: ByteArray, table: IntArray): ByteArray {
        val out = ByteArray(plain.size)
        for (i in plain.indices) {
            val j = (i + 1) and 0xFF
            val mask = table[(table[j] + table[(table[j] + j) and 0xFF]) and 0xFF]
            out[i] = (plain[i].toInt() xor mask).toByte()
        }
        return out
    }

    private fun le(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )

    private fun encrypt(raw: ByteArray, key: ByteArray): ByteArray {
        val pad = 16 - raw.size % 16
        val padded = raw + ByteArray(pad) { pad.toByte() }
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(padded)
    }

    private fun buildNcm(rc4Key: ByteArray, audio: ByteArray, cover: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("CTENFDAM".toByteArray(Charsets.ISO_8859_1))
        out.write(byteArrayOf(0x01, 0x70))
        val keyText = "neteasecloudmusic".toByteArray(Charsets.ISO_8859_1) + rc4Key
        val encryptedKey = encrypt(keyText, coreKey)
        val xoredKey = ByteArray(encryptedKey.size) { (encryptedKey[it].toInt() xor 0x64).toByte() }
        out.write(le(xoredKey.size))
        out.write(xoredKey)
        out.write(le(0))
        out.write(ByteArray(5))
        out.write(le(cover.size))
        out.write(le(cover.size))
        out.write(cover)
        out.write(apply(audio, box(rc4Key)))
        return out.toByteArray()
    }

    @Test
    fun decodesFlacWithoutMetadata() {
        val rc4Key = ByteArray(32) { (it * 7 + 3).toByte() }
        val audio = ByteArray(5000) { (it % 251).toByte() }.also {
            "fLaC".toByteArray(Charsets.ISO_8859_1).copyInto(it, 0)
        }
        val cover = ByteArray(300) { 0x11 }
        val ncm = buildNcm(rc4Key, audio, cover)

        val sink = ByteArrayOutputStream()
        val decoded = NcmDecoder.decode(ByteArrayInputStream(ncm), sink)
        assertEquals("flac", decoded.format)
        assertEquals(audio.size.toLong(), decoded.bytes)
        assertArrayEquals(audio, sink.toByteArray())
        assertEquals(cover.size, decoded.cover?.size)
    }

    @Test
    fun resultIsIndependentOfChunkBoundaries() {
        val rc4Key = ByteArray(99) { (it * 11 + 1).toByte() }
        val audio = ByteArray(64 * 1024 + 777) { (it % 199).toByte() }
        val ncm = buildNcm(rc4Key, audio, ByteArray(0))
        val sink = ByteArrayOutputStream()
        NcmDecoder.decode(ByteArrayInputStream(ncm), sink)
        assertArrayEquals(audio, sink.toByteArray())
    }

    @Test
    fun detectsMp3Header() {
        val rc4Key = ByteArray(48) { (it * 5).toByte() }
        val audio = ByteArray(2048) { it.toByte() }
        "ID3".toByteArray(Charsets.ISO_8859_1).copyInto(audio, 0)
        val ncm = buildNcm(rc4Key, audio, ByteArray(0))
        val sink = ByteArrayOutputStream()
        val decoded = NcmDecoder.decode(ByteArrayInputStream(ncm), sink)
        assertEquals("mp3", decoded.format)
        assertTrue(sink.size() == audio.size)
    }
}
