package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader

/** Ogg 里的 Vorbis / Opus / Speex / FLAC：标签在开头几个包里，改完要重新分页，后面的页重新编号 */
internal class OggFormat(private val source: RandomReader) : TagFormat {
    private class Page(val at: Long, val head: ByteArray) {
        val flags = head.u8(5)
        val serial = head.le32(14)
        val sequence = head.le32(18)
        val lacing = head.copyOfRange(27, head.size)
        val bodyAt = at + head.size
        val bodySize = lacing.sumOf { it.toInt() and 0xFF }
        val end = bodyAt + bodySize
    }

    private enum class Codec(val magic: String, val skip: Int) { VORBIS("\u0001vorbis", 7), OPUS("OpusHead", 8), SPEEX("Speex   ", 0), FLAC("\u007FFLAC", 4) }

    private val first = page(0) ?: throw broken()
    private val codec: Codec
    private val packets = ArrayList<ByteArray>()
    private val audioStart: Long
    private var headerPages = 0

    init {
        val id = source.tagBytes(first.bodyAt, first.bodySize.toLong())
        codec = Codec.entries.firstOrNull { id.ascii(0, it.magic.length) == it.magic } ?: throw TagEditException("这种格式还不能直接改源文件")
        // 除了第一个包，声音开始之前还有几个包；0 是没写明，要看每个包自己的结束标记
        val count = when (codec) {
            Codec.VORBIS -> 2
            Codec.OPUS -> 1
            Codec.SPEEX -> 1 + if (id.size >= 72) id.le32(68).coerceIn(0, 16) else 0
            Codec.FLAC -> if (id.size >= 9) id.be16(7) else 0
        }
        var at = first.end
        var pending = ArrayList<ByteArray>()
        var done = false
        while (!done) {
            val page = page(at) ?: throw broken()
            if (page.serial != first.serial || page.flags and BEGIN != 0) throw TagEditException("文件里不止一路声音，没敢动")
            if (page.end - first.end > MAX_TAG_BYTES) throw broken()
            val body = source.tagBytes(page.bodyAt, page.bodySize.toLong())
            headerPages++
            at = page.end
            var from = 0
            var to = 0
            for ((index, value) in page.lacing.withIndex()) {
                val size = value.toInt() and 0xFF
                to += size
                if (size == 255) continue
                // 声音数据按规定从新的一页开始
                if (done) throw broken()
                pending += body.copyOfRange(from, to)
                val packet = joinBytes(pending)
                pending = ArrayList()
                packets += packet
                from = to
                done = if (count > 0) packets.size == count else packet.isNotEmpty() && packet.u8(0) and 0x80 != 0
                if (done && index != page.lacing.lastIndex) throw broken()
            }
            if (from < to) pending += body.copyOfRange(from, to)
        }
        audioStart = at
        val start = packets[0]
        val valid = when (codec) {
            Codec.VORBIS -> start.ascii(0, 7) == "\u0003vorbis"
            Codec.OPUS -> start.ascii(0, 8) == "OpusTags"
            Codec.SPEEX -> true
            Codec.FLAC -> start.size > 4 && start.u8(0) and 0x7F == 4
        }
        if (!valid) throw broken()
    }

    private fun broken() = TagEditException("文件不完整，没敢动")

    private fun page(at: Long): Page? {
        val fixed = source.read(at, 27)
        if (fixed.size < 27 || fixed.ascii(0, 4) != "OggS") return null
        val lacing = source.read(at + 27, fixed.u8(26))
        return if (lacing.size == fixed.u8(26)) Page(at, fixed + lacing) else null
    }

    private fun comment() = VorbisComment.parse(packets[0], codec.skip)

    /** Ogg FLAC 的图片也可能单独占一个包 */
    private fun picturePackets() = if (codec == Codec.FLAC) packets.filter { it.size > 4 && it.u8(0) and 0x7F == 6 } else emptyList()

    private fun picture(packet: ByteArray) = packet.copyOfRange(4, packet.size)

    override fun read(): FileTags {
        val comment = comment()
        val pictures = picturePackets().map(::picture)
        val cover = (pictures.firstOrNull { FlacPicture.type(it) == 3 } ?: pictures.firstOrNull())?.let(FlacPicture::data)
        return FileTags(TagField.entries.associateWith(comment::values), cover ?: comment.cover())
    }

    override fun plan(change: TagChange): List<Piece>? {
        val comment = comment()
        var changed = comment.applyTexts(change)
        val next = ArrayList(packets)
        val cover = change.cover?.takeUnless { it.contentEquals(read().cover) }
        if (cover != null) {
            changed = true
            val old = replacedPictures(picturePackets()) { FlacPicture.type(picture(it)) }.firstOrNull()
            if (old == null) {
                comment.putCover(cover)
            } else {
                comment.dropCover()
                next[next.indexOfFirst { it === old }] = flacBlock(old.u8(0), FlacPicture.build(cover))
            }
        }
        if (!changed) return null
        next[0] = when (codec) {
            Codec.FLAC -> flacBlock(packets[0].u8(0), comment.encode())
            else -> packets[0].copyOf(codec.skip) + comment.encode()
        }
        val pages = paginate(next, first.sequence + 1)
        return Layout().apply {
            keep(0, first.end)
            pages.forEach(::put)
            renumber(this, pages.size - headerPages)
        }.pieces
    }

    private fun flacBlock(head: Int, body: ByteArray): ByteArray {
        if (body.size >= 1 shl 24) throw TagEditException("封面太大，写不进这个文件")
        return be32Bytes(body.size).also { it[0] = head.toByte() } + body
    }

    private fun paginate(packets: List<ByteArray>, from: Int): List<ByteArray> {
        class Segment(val packet: ByteArray, val at: Int, val size: Int, val ends: Boolean)
        val segments = packets.flatMap { packet ->
            // 长度正好是 255 的倍数时，要用一个长度为 0 的段收尾
            List(packet.size / 255 + 1) { index -> Segment(packet, index * 255, minOf(255, packet.size - index * 255), index == packet.size / 255) }
        }
        var continued = false
        return segments.chunked(255).mapIndexed { index, part ->
            val head = ByteArray(27 + part.size)
            "OggS".toByteArray().copyInto(head)
            head[5] = if (continued) CONTINUED.toByte() else 0
            if (part.none { it.ends }) head.fill(-1, 6, 14)
            le32Bytes(first.serial).copyInto(head, 14)
            le32Bytes(from + index).copyInto(head, 18)
            head[26] = part.size.toByte()
            part.forEachIndexed { i, segment -> head[27 + i] = segment.size.toByte() }
            continued = !part.last().ends
            val body = joinBytes(part.map { it.packet.copyOfRange(it.at, it.at + it.size) })
            seal(head, body)
            head + body
        }
    }

    private fun seal(head: ByteArray, body: ByteArray) {
        head.fill(0, 22, 26)
        le32Bytes(crc(crc(0, head), body)).copyInto(head, 22)
    }

    /** 标签占的页数变了，后面每一页的编号和校验都要跟着改 */
    private fun renumber(layout: Layout, delta: Int) {
        if (delta == 0) return layout.keep(audioStart, source.length - audioStart)
        var at = audioStart
        while (at < source.length) {
            val page = page(at)
            if (page == null || page.end > source.length) {
                // 没下载完整的文件，最后半页原样留着
                if (source.length - at > MAX_PAGE) throw broken()
                break
            }
            if (page.serial == first.serial) {
                val head = page.head.copyOf()
                le32Bytes(page.sequence + delta).copyInto(head, 18)
                seal(head, source.read(page.bodyAt, page.bodySize))
                layout.put(head)
                layout.keep(page.bodyAt, page.bodySize.toLong())
            } else {
                layout.keep(page.at, page.end - page.at)
            }
            at = page.end
            if (page.serial == first.serial && page.flags and END != 0) break
        }
        layout.keep(at, source.length - at)
    }

    override fun audio(): List<Span> {
        val out = ArrayList<Span>()
        var at = audioStart
        while (at < source.length) {
            val page = page(at)?.takeIf { it.end <= source.length } ?: break
            out += Span(page.bodyAt, page.bodySize.toLong())
            at = page.end
        }
        if (at < source.length) out += Span(at, source.length - at)
        return out
    }

    private companion object {
        const val CONTINUED = 1
        const val BEGIN = 2
        const val END = 4
        const val MAX_PAGE = 27 + 255 + 255 * 255

        val TABLE = IntArray(256) { index ->
            var value = index shl 24
            repeat(8) { value = if (value < 0) (value shl 1) xor 0x04C11DB7 else value shl 1 }
            value
        }

        fun crc(start: Int, bytes: ByteArray): Int {
            var value = start
            for (byte in bytes) value = (value shl 8) xor TABLE[(value ushr 24) xor (byte.toInt() and 0xFF)]
            return value
        }
    }
}
