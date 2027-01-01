package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.util.Random

/** 写到一半出什么岔子，原文件都要能还原 */
class SourceFileWriterTest {
    private val directory = Files.createTempDirectory("source-edit").toFile()
    private val undo = File(directory, "undo")
    private val song = File(directory, "a.mp3")
    private val original = ByteArray(3_000_000).also { Random(3).nextBytes(it) }.also { it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte() }
    private val change = TagChange("新歌名", "歌手", "专辑")

    @After
    fun clean() {
        directory.deleteRecursively()
    }

    /** 写满 [limit] 字节就报错，像存储空间突然没了；[onLimit] 之后所有写入都失败，像文件被系统收回 */
    private class Flaky(private val real: FileChannel, private var limit: Long, private val dead: Boolean) : FileChannel() {
        override fun write(source: ByteBuffer, position: Long): Int {
            if (limit < 0 && dead) throw java.io.IOException("文件不能写了")
            limit -= source.remaining()
            if (limit in Long.MIN_VALUE..-1 && limit + source.remaining() >= 0) throw java.io.IOException("空间不足")
            return real.write(source, position)
        }
        override fun size() = real.size()
        override fun truncate(size: Long): FileChannel = apply { real.truncate(size) }
        override fun force(metaData: Boolean) = real.force(metaData)
        override fun read(dst: ByteBuffer) = error("")
        override fun read(dsts: Array<out ByteBuffer>, offset: Int, length: Int) = error("")
        override fun write(src: ByteBuffer) = error("")
        override fun write(srcs: Array<out ByteBuffer>, offset: Int, length: Int) = error("")
        override fun position() = error("")
        override fun position(newPosition: Long) = error("")
        override fun transferTo(position: Long, count: Long, target: java.nio.channels.WritableByteChannel) = error("")
        override fun transferFrom(src: java.nio.channels.ReadableByteChannel, position: Long, count: Long) = error("")
        override fun read(dst: ByteBuffer, position: Long) = error("")
        override fun map(mode: MapMode, position: Long, size: Long) = error("")
        override fun lock(position: Long, size: Long, shared: Boolean) = error("")
        override fun tryLock(position: Long, size: Long, shared: Boolean) = error("")
        override fun implCloseChannel() = Unit
    }

    private fun write(wrap: (FileChannel) -> FileChannel = { it }) = RandomAccessFile(song, "rw").use { file ->
        val source = SourceFile(file.channel, wrap(file.channel))
        val pieces = SourceTagEditor.plan(source.reader, song.name, change)!!
        SourceFileWriter(undo).write(source, "file:a", song.name, pieces)
    }

    private fun title() = RandomAccessFile(song, "r").use { SourceTagEditor.read(RandomReader(it.channel), song.name)[TagField.TITLE] }

    @Test
    fun theWholeFileMovesAndNothingIsLeftBehind() {
        song.writeBytes(original)
        write()
        assertEquals(listOf("新歌名"), title())
        assertArrayEquals(original, song.readBytes().let { it.copyOfRange(it.size - original.size, it.size) })
        assertEquals(0, undo.listFiles()!!.size)
    }

    @Test
    fun aFailedWriteIsUndoneOnTheSpot() {
        song.writeBytes(original)
        for (limit in listOf(0L, 5_000L, 1_500_000L, 2_500_000L)) {
            val error = runCatching { write { Flaky(it, limit, dead = false) } }.exceptionOrNull()
            assertTrue("$error", error is TagEditException && "已经还原" in error.message!!)
            assertArrayEquals(original, song.readBytes())
            assertEquals(0, undo.listFiles()!!.size)
        }
    }

    @Test
    fun anInterruptedWriteIsUndoneAtTheNextStart() {
        song.writeBytes(original)
        val error = runCatching { write { Flaky(it, 1_500_000L, dead = true) } }.exceptionOrNull()
        assertTrue("$error", error is TagEditException && "下次打开" in error.message!!)
        assertTrue(!song.readBytes().contentEquals(original))
        // 还没授权时先留着，下次再试
        SourceFileWriter(undo).recover { _, _ -> error("打不开") }
        assertEquals(1, undo.listFiles()!!.size)
        SourceFileWriter(undo).recover { uri, restore ->
            assertEquals("file:a", uri)
            RandomAccessFile(song, "rw").use { restore(it.channel) }
        }
        assertArrayEquals(original, song.readBytes())
        assertEquals(0, undo.listFiles()!!.size)
    }

    @Test
    fun aReplacedFileIsNotOverwrittenByOldContent() {
        song.writeBytes(original)
        runCatching { write { Flaky(it, 1_500_000L, dead = true) } }
        val other = ByteArray(1_000_000) { 5 }
        song.writeBytes(other)
        SourceFileWriter(undo).recover { _, restore -> RandomAccessFile(song, "rw").use { restore(it.channel) } }
        assertArrayEquals(other, song.readBytes())
    }
}
