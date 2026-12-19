package com.olbyine.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32

/** 用真实 APE 文件逐帧比对 CRC。设置环境变量 OLBYINE_APE 指向文件才会运行。 */
class ApeDecoderTest {
    @Test
    fun decodesEveryFrameWithMatchingCrc() {
        val path = System.getenv("OLBYINE_APE")
        assumeTrue(path != null && File(path).exists())
        val maxFrames = System.getenv("OLBYINE_APE_FRAMES")?.toIntOrNull() ?: Int.MAX_VALUE
        RandomAccessFile(path, "r").use { file ->
            val head = ByteArray(4096)
            file.readFully(head, 0, minOf(4096, file.length().toInt()))
            val at = ApeInfo.locate(head, head.size)
            check(at >= 0)
            file.seek(at.toLong())
            val info = ApeInfo.parse({ n -> ByteArray(n).also { file.readFully(it) } }, at.toLong(), file.length())
            println("APE v${info.fileVersion} c${info.compression} ${info.bitsPerSample}bit ${info.channels}ch ${info.sampleRate}Hz frames=${info.totalFrames}")
            val decoder = ApeDecoder(info)
            val bytesPerBlock = info.channels * (info.bitsPerSample / 8)
            val out = ByteArray(4608 * bytesPerBlock)
            val started = System.nanoTime()
            var blocks = 0L
            for (frame in 0 until minOf(info.totalFrames, maxFrames)) {
                val size = info.frameSize[frame].coerceAtMost(file.length() - info.framePos[frame]).toInt()
                val raw = ByteArray(size)
                file.seek(info.framePos[frame])
                file.readFully(raw)
                decoder.startFrame(raw, size, info.frameSkip[frame], info.blocksOf(frame))
                val crc = CRC32()
                while (decoder.remaining > 0) {
                    val n = decoder.decode(4608, out)
                    crc.update(out, 0, n * bytesPerBlock)
                    blocks += n
                }
                assertEquals("frame $frame CRC", decoder.frameCrc.toLong() and 0xFFFFFFFFL, crc.value ushr 1)
            }
            val seconds = (System.nanoTime() - started) / 1e9
            println("decoded ${blocks} blocks (${"%.1f".format(blocks.toDouble() / info.sampleRate)} s audio) in ${"%.2f".format(seconds)} s")
        }
    }
}
