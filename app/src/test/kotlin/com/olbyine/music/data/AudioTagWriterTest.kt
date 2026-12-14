package com.olbyine.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class AudioTagWriterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val cover = ByteArray(2048) { index -> (index % 251).toByte() }.also {
        it[0] = 0xFF.toByte()
        it[1] = 0xD8.toByte()
        it[2] = 0xFF.toByte()
    }

    @Test
    fun writesMp3CoverAndVerifies() {
        val file = folder.newFile("sample.mp3")
        file.writeBytes(ByteArray(4096) { 0x55 })
        assertTrue(AudioTagWriter.write(file, "mp3", tags(cover)))
        assertTrue(AudioTagWriter.tagPresent(file, "mp3"))
        assertEquals(cover.size, AudioTagWriter.coverSize(file, "mp3"))
        assertEquals("mp3", AudioTagWriter.detectExtension(file, "flac"))
    }

    @Test
    fun flacCoverIsDetectedAfterRewrite() {
        val file = folder.newFile("sample.flac")
        file.writeBytes(fakeFlac())
        assertTrue(AudioTagWriter.write(file, "flac", tags(cover)))
        assertTrue(AudioTagWriter.tagPresent(file, "flac"))
        assertEquals(cover.size, AudioTagWriter.coverSize(file, "flac"))
        assertEquals("flac", AudioTagWriter.detectExtension(file, "mp3"))
    }

    @Test
    fun rewritingKeepsSingleCoverBlock() {
        val file = folder.newFile("again.flac")
        file.writeBytes(fakeFlac())
        assertTrue(AudioTagWriter.write(file, "flac", tags(cover)))
        assertTrue(AudioTagWriter.write(file, "flac", tags(cover)))
        assertEquals(cover.size, AudioTagWriter.coverSize(file, "flac"))
    }

    @Test
    fun missingCoverIsReported() {
        val file = folder.newFile("bare.mp3")
        file.writeBytes(ByteArray(2048) { 0x22 })
        assertTrue(AudioTagWriter.write(file, "mp3", tags(null)))
        assertTrue(AudioTagWriter.tagPresent(file, "mp3"))
        assertEquals(0, AudioTagWriter.coverSize(file, "mp3"))
    }

    @Test
    fun realFlacServedAsMp3IsDetected() {
        val file = folder.newFile("mislabelled.flac")
        file.writeBytes(fakeFlac())
        assertEquals("flac", AudioTagWriter.detectExtension(file, "mp3"))
        assertFalse(AudioTagWriter.detectExtension(file, "mp3") == "mp3")
    }

    @Test
    fun mp3PayloadIsDetectedByFrameSync() {
        val file = folder.newFile("raw.mp3")
        file.writeBytes(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte()) + ByteArray(1024))
        assertEquals("mp3", AudioTagWriter.detectExtension(file, "flac"))
    }

    private fun tags(coverBytes: ByteArray?) = AudioTags(
        title = "标题",
        artist = "艺人",
        album = "专辑",
        albumArtist = "艺人",
        trackNumber = 1,
        year = 2024,
        cover = coverBytes,
    )

    private fun fakeFlac(): ByteArray {
        val streamInfo = ByteArray(34)
        val out = java.io.ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        out.write(0x80)
        out.write((streamInfo.size shr 16) and 0xFF)
        out.write((streamInfo.size shr 8) and 0xFF)
        out.write(streamInfo.size and 0xFF)
        out.write(streamInfo)
        out.write(ByteArray(8192) { index -> (index % 199).toByte() })
        return out.toByteArray()
    }
}
