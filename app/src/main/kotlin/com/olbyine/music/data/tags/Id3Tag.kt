package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader
import java.io.ByteArrayOutputStream

/** 一个 ID3v2 标签。只动要改的几帧，其余的帧（歌词、作曲、回放增益……）按原字节搬过去 */
internal class Id3Tag(val version: Int, private val frames: ArrayList<Frame>) {
    class Frame(val id: String, val flags: Int, val body: ByteArray)

    fun values(field: TagField): List<String> {
        val id = if (version == 2) field.id3Old else field.id3
        return frames.filter { it.id == id }.flatMap(::texts)
    }

    fun cover(): ByteArray? {
        val pictures = frames.filter { it.id == pictureId }
        return (pictures.firstOrNull { pictureType(it) == 3 } ?: pictures.firstOrNull())?.let(::pictureData)
    }

    fun apply(change: TagChange): Boolean {
        var changed = false
        for (field in TagField.entries) {
            val wanted = change[field]?.trim() ?: continue
            val id = if (version == 2) field.id3Old else field.id3
            if (wanted.isEmpty()) {
                changed = frames.removeAll { it.id == id } || changed
                continue
            }
            if (sameText(values(field), wanted)) continue
            val at = frames.indexOfFirst { it.id == id }
            frames.removeAll { it.id == id }
            frames.add(if (at >= 0) at else field.ordinal.coerceAtMost(frames.size), textFrame(id, wanted))
            changed = true
        }
        val cover = change.cover
        if (cover != null && !cover().contentEquals(cover)) {
            val at = frames.indexOfFirst { it.id == pictureId }
            frames.removeAll(replacedPictures(frames.filter { it.id == pictureId }, ::pictureType).toSet())
            // 排在别的图片前面：很多播放器只认第一张
            frames.add(if (at >= 0) at else frames.size, pictureFrame(cover))
            changed = true
        }
        return changed
    }

    /** [room] 是原来标签占的字节数。放得下就占一样大，后面的声音数据不用挪位置 */
    fun encode(room: Long): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ByteArray(10))
        for (frame in frames) {
            out.write(frame.id.toByteArray(Charsets.ISO_8859_1))
            val size = frame.body.size
            when (version) {
                2 -> out.write(be32Bytes(size), 1, 3)
                3 -> out.write(be32Bytes(size))
                else -> out.write(syncSafe(size))
            }
            if (version > 2) {
                out.write(frame.flags shr 8)
                out.write(frame.flags)
            }
            out.write(frame.body)
        }
        val used = out.size().toLong()
        val total = if (used <= room && room - used <= MAX_SPARE) room else used + PADDING
        if (total - 10 >= 1L shl 28) throw TagEditException("封面太大，写不进这个文件")
        val bytes = out.toByteArray().copyOf(total.toInt())
        "ID3".toByteArray().copyInto(bytes)
        bytes[3] = version.toByte()
        syncSafe((total - 10).toInt()).copyInto(bytes, 6)
        return bytes
    }

    private val pictureId get() = if (version == 2) "PIC" else "APIC"

    private fun textFrame(id: String, value: String): Frame = Frame(id, 0, when {
        value.all { it.code in 1..0x7F } -> byteArrayOf(0) + value.toByteArray(Charsets.ISO_8859_1)
        version == 4 -> byteArrayOf(3) + value.toByteArray(Charsets.UTF_8)
        else -> byteArrayOf(1, 0xFF.toByte(), 0xFE.toByte()) + value.toByteArray(Charsets.UTF_16LE)
    })

    private fun pictureFrame(cover: ByteArray): Frame {
        val kind = if (version == 2) (if (isPngImage(cover)) "PNG" else "JPG").toByteArray() else imageMime(cover).toByteArray() + 0
        return Frame(pictureId, 0, joinBytes(listOf(byteArrayOf(0), kind, byteArrayOf(3, 0), cover)))
    }

    private fun pictureType(frame: Frame): Int {
        val body = plain(frame) ?: return -1
        val at = afterMime(body)
        return if (at < body.size) body.u8(at) else -1
    }

    private fun afterMime(body: ByteArray): Int {
        if (version == 2) return 4
        var at = 1
        while (at < body.size && body[at] != 0.toByte()) at++
        return at + 1
    }

    private fun pictureData(frame: Frame): ByteArray? {
        val body = plain(frame) ?: return null
        val step = if (body.isNotEmpty() && body[0].toInt() in 1..2) 2 else 1
        var at = afterMime(body) + 1
        while (at + step <= body.size && (0 until step).any { body[at + it] != 0.toByte() }) at += step
        at += step
        return if (at < body.size) body.copyOfRange(at, body.size) else null
    }

    private fun texts(frame: Frame): List<String> {
        val body = plain(frame)?.takeIf { it.isNotEmpty() } ?: return emptyList()
        val charset = when (body[0].toInt()) {
            1 -> if (body.size > 2 && body.u8(1) != 0xFE && body.u8(1) != 0xFF) Charsets.UTF_16LE else Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(body, 1, body.size - 1, charset).split('\u0000').map { it.trim('\uFEFF', ' ') }.filter(String::isNotEmpty)
    }

    /** 去掉帧自带的附加信息，得到真正的内容；压缩或加密过的返回 null */
    private fun plain(frame: Frame): ByteArray? {
        if (frame.flags == 0) return frame.body
        var body = frame.body
        if (version == 3) {
            if (frame.flags and 0xC0 != 0) return null
            return if (frame.flags and 0x20 != 0 && body.isNotEmpty()) body.copyOfRange(1, body.size) else body
        }
        if (frame.flags and 0x0C != 0) return null
        if (frame.flags and 0x02 != 0) body = resync(body)
        val skip = (if (frame.flags and 0x40 != 0) 1 else 0) + (if (frame.flags and 0x01 != 0) 4 else 0)
        return if (skip <= body.size) body.copyOfRange(skip, body.size) else null
    }

    companion object {
        /** 留一点空位，下次再改就不用重写整个文件 */
        private const val PADDING = 4096L
        private const val MAX_SPARE = 1024L * 1024

        fun empty() = Id3Tag(3, ArrayList())

        /** [at] 处的 ID3v2 标签一共占多少字节，没有就是 0 */
        fun sizeAt(reader: RandomReader, at: Long): Long {
            val head = reader.read(at, 10)
            if (head.ascii(0, 3) != "ID3" || head.u8(3) == 0xFF || (6..9).any { head[it] < 0 }) return 0
            return 10L + syncSafe(head, 6) + if (head.u8(3) == 4 && head.u8(5) and 0x10 != 0) 10 else 0
        }

        fun parse(tag: ByteArray): Id3Tag {
            val version = tag.u8(3)
            val flags = tag.u8(5)
            if (version !in 2..4 || (version == 2 && flags and 0x40 != 0)) throw TagEditException("这个文件的标签版本太特殊，没敢动")
            var body = tag.copyOfRange(10, minOf(tag.size, 10 + syncSafe(tag, 6)))
            val unsynced = flags and 0x80 != 0
            if (unsynced && version < 4) body = resync(body)
            var at = 0
            if (version > 2 && flags and 0x40 != 0 && body.size >= 4) at = if (version == 3) 4 + body.be32(0) else syncSafe(body, 0)
            val idSize = if (version == 2) 3 else 4
            val headSize = if (version == 2) 6 else 10
            val frames = ArrayList<Frame>()
            fun isFrame(pos: Int) = pos >= 0 && pos + headSize <= body.size && (0 until idSize).all {
                val c = body[pos + it].toInt().toChar()
                // iTunes 会把三个字母的旧名字补一位写进新版标签
                c in FRAME_CHARS || (it == 3 && (c == ' ' || c == '\u0000'))
            }
            fun isEnd(pos: Int) = pos == body.size || (pos in 0 until body.size && body[pos] == 0.toByte())
            while (isFrame(at)) {
                val id = body.ascii(at, idSize)
                val size = when (version) {
                    2 -> body.be24(at + 3)
                    3 -> body.be32(at + 4)
                    else -> {
                        // iTunes 写的 2.4 标签里，帧大小没按规范拆成 7 位一组
                        val safe = syncSafe(body, at + 4)
                        val raw = body.be32(at + 4)
                        fun fits(size: Int) = size >= 0 && at + 10L + size <= body.size && (isFrame(at + 10 + size) || isEnd(at + 10 + size))
                        if (safe == raw || fits(safe) || !fits(raw)) safe else raw
                    }
                }
                var flag = if (version == 2) 0 else body.be16(at + 8)
                val from = at + headSize
                if (size < 0 || from.toLong() + size > body.size) break
                var data = body.copyOfRange(from, from + size)
                if (version == 4 && unsynced) {
                    data = resync(data)
                    flag = flag and 0x02.inv()
                }
                if (size > 0) frames += Frame(id, flag, data)
                at = from + size
            }
            return Id3Tag(version, frames)
        }

        private val FRAME_CHARS = ('A'..'Z').toSet() + ('0'..'9')

        /** 还原「不同步」处理：FF 00 变回 FF */
        private fun resync(data: ByteArray): ByteArray {
            val out = ByteArray(data.size)
            var size = 0
            var at = 0
            while (at < data.size) {
                out[size++] = data[at]
                if (data[at] == 0xFF.toByte() && at + 1 < data.size && data[at + 1] == 0.toByte()) at++
                at++
            }
            return out.copyOf(size)
        }

        private fun syncSafe(bytes: ByteArray, at: Int): Int =
            ((bytes.u8(at) and 0x7F) shl 21) or ((bytes.u8(at + 1) and 0x7F) shl 14) or ((bytes.u8(at + 2) and 0x7F) shl 7) or (bytes.u8(at + 3) and 0x7F)

        private fun syncSafe(value: Int): ByteArray =
            byteArrayOf((value shr 21 and 0x7F).toByte(), (value shr 14 and 0x7F).toByte(), (value shr 7 and 0x7F).toByte(), (value and 0x7F).toByte())
    }
}

/** 文件尾部 128 字节的 ID3v1。只装得下 30 字节，老式车机还在用它，留着旧歌名会对不上 */
internal object Id3v1 {
    fun apply(tag: ByteArray, change: TagChange): ByteArray {
        val out = tag.copyOf()
        for (field in TagField.entries) {
            val wanted = change[field]?.trim() ?: continue
            val at = 3 + field.ordinal * 30
            out.fill(0, at, at + 30)
            fit(wanted).copyInto(out, at)
        }
        return out
    }

    private fun fit(text: String): ByteArray {
        val charset = if (text.all { it.code < 0x80 }) Charsets.ISO_8859_1 else charset("GBK")
        if (!charset.newEncoder().canEncode(text)) return ByteArray(0)
        var end = text.length
        while (text.substring(0, end).toByteArray(charset).size > 30) end--
        return text.substring(0, end).toByteArray(charset)
    }
}
