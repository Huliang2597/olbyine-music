package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.UUID

/** 正在改的源文件：读和写是同一个文件 */
internal class SourceFile(val input: FileChannel, val output: FileChannel) {
    val reader get() = RandomReader(input)
}

/**
 * 把改好的内容写进源文件。位置没变的部分不碰，要盖掉的部分先存一份到 [undoDir]：
 * 中途失败当场还原；写到一半应用被杀掉，下次启动时用 [recover] 还原。
 */
internal class SourceFileWriter(private val undoDir: File) {
    private class Range(val from: Long, val length: Long)

    /** 声音数据要不要挪位置（要的话，正在播放它的播放器得先松手） */
    fun movesAudio(pieces: List<Piece>): Boolean {
        val largest = pieces.filterIsInstance<Piece.Keep>().maxByOrNull { it.length } ?: return true
        var at = 0L
        for (piece in pieces) {
            if (piece === largest) return largest.from != at
            at += piece.length
        }
        return true
    }

    fun write(file: SourceFile, uri: String, name: String, pieces: List<Piece>) {
        val before = file.input.size()
        val replaced = replacedRanges(pieces, before)
        undoDir.mkdirs()
        if (undoDir.usableSpace < replaced.sumOf { it.length } + SPACE_MARGIN) throw TagEditException("手机存储空间不够，没有修改")
        val expected = pieces.sumOf { it.length }
        val undo = saveUndo(file, uri, before, expected, replaced)
        try {
            Undo.open(undo).use { old -> writePieces(file, pieces, old) }
            if (file.output.size() > expected) file.output.truncate(expected)
            file.output.force(true)
            if (file.input.size() != expected) throw TagEditException("系统没有把改动写进文件")
            val source = file.reader
            Undo.open(undo).use { old -> verify(source, pieces, old) }
            SourceTagEditor.read(source, name)
        } catch (error: Throwable) {
            val restored = runCatching { restore(undo, file.output) }.isSuccess
            if (!restored) throw TagEditException("写入失败，原文件还没能还原；下次打开应用时会再试一次")
            undo.delete()
            throw error as? TagEditException ?: TagEditException("写入失败，原文件已经还原：${error.message ?: "系统拒绝写入"}")
        }
        undo.delete()
    }

    /** 上次写到一半没写完的文件，逐个还原 */
    fun recover(open: (uri: String, restore: (FileChannel) -> Unit) -> Unit) {
        undoDir.listFiles()?.forEach { file ->
            if (file.extension != UNDO) {
                file.delete()
                return@forEach
            }
            runCatching {
                val old = Undo.open(file).also { it.close() }
                open(old.uri) { output ->
                    // 长度对不上，说明这个文件后来被换成了别的，不能拿旧内容去盖
                    if (output.size() in minOf(old.length, old.expected)..maxOf(old.length, old.expected)) restore(file, output)
                }
                file.delete()
            }
        }
    }

    /** 原文件里不会原地保留的那些部分 */
    private fun replacedRanges(pieces: List<Piece>, length: Long): List<Range> {
        val out = ArrayList<Range>()
        var at = 0L
        var done = 0L
        for (piece in pieces) {
            if (piece is Piece.Keep && piece.from == at) {
                if (at > done) out += Range(done, at - done)
                done = at + piece.length
            }
            at += piece.length
        }
        if (done < length) out += Range(done, length - done)
        return out
    }

    private fun saveUndo(file: SourceFile, uri: String, length: Long, expected: Long, ranges: List<Range>): File {
        val part = File(undoDir, UUID.randomUUID().toString() + ".part")
        try {
            FileOutputStream(part).use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeUTF(uri)
                out.writeLong(length)
                out.writeLong(expected)
                out.writeInt(ranges.size)
                for (range in ranges) {
                    out.writeLong(range.from)
                    out.writeLong(range.length)
                }
                val buffer = ByteBuffer.allocate(BUFFER)
                for (range in ranges) copy(range.length, buffer, { b, at -> file.input.read(b, range.from + at) }) { b, _ -> out.write(b.array(), 0, b.limit()); b.position(b.limit()) }
                out.flush()
                stream.fd.sync()
            }
            val done = File(undoDir, part.nameWithoutExtension + "." + UNDO)
            check(part.renameTo(done))
            return done
        } catch (error: Throwable) {
            part.delete()
            throw TagEditException("备份原文件时出错，没有修改：${error.message ?: "读取失败"}")
        }
    }

    private class Undo(
        private val channel: FileChannel,
        private val stream: java.io.Closeable,
        val uri: String,
        val length: Long,
        val expected: Long,
        val ranges: List<Range>,
        private val dataAt: Long,
    ) : java.io.Closeable {
        /** 原文件 [from] 处的内容在备份里的位置 */
        fun position(from: Long, length: Long): Long {
            var at = dataAt
            for (range in ranges) {
                if (from >= range.from && from + length <= range.from + range.length) return at + from - range.from
                at += range.length
            }
            error("备份里没有这一段")
        }

        fun read(buffer: ByteBuffer, at: Long) = channel.read(buffer, at)

        override fun close() = stream.close()

        companion object {
            fun open(file: File): Undo {
                val stream = java.io.FileInputStream(file)
                val input = DataInputStream(stream.buffered())
                val uri = input.readUTF()
                val length = input.readLong()
                val expected = input.readLong()
                val ranges = List(input.readInt()) { Range(input.readLong(), input.readLong()) }
                val head = file.length() - ranges.sumOf { it.length }
                return Undo(stream.channel, stream, uri, length, expected, ranges, head)
            }
        }
    }

    private fun writePieces(file: SourceFile, pieces: List<Piece>, old: Undo) {
        val buffer = ByteBuffer.allocate(BUFFER)
        var at = 0L
        for (piece in pieces) {
            val start = at
            when (piece) {
                is Piece.Put -> file.output.writeFully(ByteBuffer.wrap(piece.bytes), start)
                is Piece.Keep -> if (piece.from != start) {
                    val from = old.position(piece.from, piece.length)
                    copy(piece.length, buffer, { b, offset -> old.read(b, from + offset) }) { b, offset -> file.output.writeFully(b, start + offset) }
                }
            }
            at += piece.length
        }
    }

    /** 从源文件读回来，和打算写的内容逐字节对一遍 */
    private fun verify(source: RandomReader, pieces: List<Piece>, old: Undo) {
        val buffer = ByteBuffer.allocate(BUFFER)
        var at = 0L
        for (piece in pieces) {
            val start = at
            when (piece) {
                is Piece.Put -> if (!source.read(start, piece.bytes.size).contentEquals(piece.bytes)) throw TagEditException("写进去的内容和预期不一致，原文件已经还原")
                is Piece.Keep -> if (piece.from != start) {
                    val from = old.position(piece.from, piece.length)
                    copy(piece.length, buffer, { b, offset -> old.read(b, from + offset) }) { b, offset ->
                        val written = source.read(start + offset, b.remaining())
                        if (ByteBuffer.wrap(written) != b) throw TagEditException("写进去的内容和预期不一致，原文件已经还原")
                        b.position(b.limit())
                    }
                }
            }
            at += piece.length
        }
    }

    private fun restore(undo: File, output: FileChannel) = Undo.open(undo).use { old ->
        val buffer = ByteBuffer.allocate(BUFFER)
        for (range in old.ranges) {
            val from = old.position(range.from, range.length)
            copy(range.length, buffer, { b, offset -> old.read(b, from + offset) }) { b, offset -> output.writeFully(b, range.from + offset) }
        }
        if (output.size() > old.length) output.truncate(old.length)
        output.force(true)
    }

    private inline fun copy(length: Long, buffer: ByteBuffer, read: (ByteBuffer, Long) -> Int, write: (ByteBuffer, Long) -> Unit) {
        var at = 0L
        while (at < length) {
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), length - at).toInt())
            if (read(buffer, at) <= 0) throw java.io.EOFException("文件读到一半就没有了")
            buffer.flip()
            val count = buffer.limit()
            write(buffer, at)
            at += count
        }
    }

    private fun FileChannel.writeFully(buffer: ByteBuffer, position: Long) {
        var at = position
        while (buffer.hasRemaining()) at += write(buffer, at)
    }

    private companion object {
        const val UNDO = "undo"
        const val BUFFER = 1 shl 20
        const val SPACE_MARGIN = 32L * 1024 * 1024
    }
}
