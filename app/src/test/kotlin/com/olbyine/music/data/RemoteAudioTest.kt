package com.olbyine.music.data

import android.app.Application
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** 读网盘歌曲时只下载标签用得到的部分 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class RemoteAudioTest {
    private val ranges = CopyOnWriteArrayList<LongRange>()
    private val auth = CopyOnWriteArrayList<String?>()
    private var refuse = 0
    private var supportsRange = true
    private lateinit var body: ByteArray
    private val socket = ServerSocket(0)
    private val url = "http://127.0.0.1:${socket.localPort}/a.mp3"

    init {
        thread(isDaemon = true) {
            while (true) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                client.use {
                    val headers = it.getInputStream().bufferedReader().let { reader -> generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }.toList() }
                    fun header(name: String) = headers.firstOrNull { line -> line.startsWith("$name:", true) }?.substringAfter(':')?.trim()
                    auth += header("Authorization")
                    val (from, to) = header("Range")!!.removePrefix("bytes=").split('-').map(String::toLong)
                    val out = it.getOutputStream()
                    if (refuse > 0) {
                        refuse--
                        out.write("HTTP/1.1 429 Busy\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    } else if (!supportsRange) {
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    } else {
                        val last = minOf(to, body.size - 1L)
                        ranges += from..last
                        out.write("HTTP/1.1 206 Partial\r\nContent-Range: bytes $from-$last/${body.size}\r\nContent-Length: ${last - from + 1}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(body, from.toInt(), (last - from + 1).toInt())
                    }
                    out.flush()
                }
            }
        }
    }

    @After
    fun stop() = socket.close()

    private fun frame(id: String, data: ByteArray) =
        id.toByteArray() + byteArrayOf((data.size shr 24).toByte(), (data.size shr 16).toByte(), (data.size shr 8).toByte(), data.size.toByte(), 0, 0) + data

    /** 封面在前、歌词在后的 ID3 标签，后面跟着音频 */
    private fun song(): ByteArray {
        val cover = byteArrayOf(0) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0) + ByteArray(900_000) { 7 }
        val lyrics = byteArrayOf(3) + "chi".toByteArray() + byteArrayOf(0) + "[00:01.00]第一句\n[00:05.00]第二句".toByteArray()
        val tag = frame("APIC", cover) + frame("TCOM", byteArrayOf(3) + "作曲者".toByteArray()) + frame("USLT", lyrics) + ByteArray(200_000)
        val size = byteArrayOf((tag.size shr 21 and 0x7F).toByte(), (tag.size shr 14 and 0x7F).toByte(), (tag.size shr 7 and 0x7F).toByte(), (tag.size and 0x7F).toByte())
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + size + tag + ByteArray(3_000_000) { (it * 31).toByte() }
    }

    @Test
    fun readsTagsWithoutDownloadingCover() {
        body = song()
        val remote = RemoteAudio(url, mapOf("Authorization" to "Basic x"))
        assertEquals("[00:01.00]第一句\n[00:05.00]第二句", EmbeddedLyrics.read("a.mp3", { remote.stream() }, remote = remote))
        assertEquals(listOf("作曲者"), ComposerTags.read { remote.stream() })
        val downloaded = ranges.sumOf { it.last - it.first + 1 }
        assertTrue("下载了 $downloaded", downloaded < 400_000)
        assertTrue(auth.all { it == "Basic x" })
    }

    @Test
    fun audioBytesAreExact() {
        body = song()
        val remote = RemoteAudio(url, emptyMap())
        val at = body.size - 1_500_123
        assertArrayEquals(body.copyOfRange(at, at + 700_000), remote.read(at.toLong(), 700_000))
        assertArrayEquals(body.copyOfRange(body.size - 128, body.size), remote.read(body.size - 128L, 500))
    }

    @Test
    fun waitsWhenServerIsBusy() {
        body = song()
        refuse = 3
        assertEquals(body.size.toLong(), RemoteAudio(url, emptyMap()).length)
    }

    @Test(expected = RemoteAudio.NoRangeException::class)
    fun reportsServersWithoutRangeSupport() {
        body = song()
        supportsRange = false
        RemoteAudio(url, emptyMap())
    }
}
