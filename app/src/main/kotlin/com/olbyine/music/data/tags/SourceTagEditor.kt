package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader
import java.util.Locale

/**
 * 只改音频文件里的歌名、歌手、专辑和封面：声音数据、歌词和其它标签都原样保留。
 * 这里只算出「改完之后的文件由哪些片段组成」，不碰文件；真正写入在 [SourceFileWriter]。
 */
internal object SourceTagEditor {
    private val EXTENSIONS = setOf(
        "mp3", "mp2", "mp1", "mpa", "m1a", "m2a", "aac", "adts", "tta", "flac",
        "m4a", "m4b", "mp4", "alac", "ogg", "oga", "opus", "spx", "ogg_flac", "ogg_spx",
        "wav", "wave", "bwf", "rf64", "aif", "aiff", "aifc", "dsf", "dff",
        "ape", "wv", "mpc", "mp+", "mpp", "tak", "ofr",
    )

    fun supports(name: String): Boolean = extension(name) in EXTENSIONS

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    /** 算不出安全的改法时抛 [TagEditException]；什么都不用改时返回 null */
    fun plan(source: RandomReader, name: String, change: TagChange): List<Piece>? {
        val pieces = format(source, name).plan(change) ?: return null
        check(source, pieces, name, change)
        return pieces
    }

    fun read(source: RandomReader, name: String): FileTags = format(source, name).read()

    /** 声音数据在文件里的位置：改标签前后，每一段的长度和内容都必须一样 */
    fun audio(source: RandomReader, name: String): List<Span> = format(source, name).audio()

    /** 写之前先读一遍改完的样子：要改的确实改了，声音数据一个字节都没变 */
    private fun check(source: RandomReader, pieces: List<Piece>, name: String, change: TagChange) {
        val result = pieces.over(source)
        val tags = runCatching { read(result, name) }.getOrNull() ?: throw TagEditException("这个文件的结构太特殊，没敢动")
        val written = TagField.entries.all { field -> change[field]?.let { sameText(tags[field], it) } ?: true } &&
            change.cover?.let { it.contentEquals(tags.cover) } ?: true
        if (!written || !sameAudio(source, result, name)) throw TagEditException("这个文件的结构太特殊，没敢动")
    }

    fun sameAudio(before: RandomReader, after: RandomReader, name: String, whole: Boolean = false): Boolean {
        val old = audio(before, name)
        val new = audio(after, name)
        if (old.isEmpty() || old.size != new.size) return false
        val step = if (whole) 1 else maxOf(1, old.size / 200)
        for (index in old.indices) {
            val a = old[index]
            val b = new[index]
            if (a.length != b.length) return false
            if (index % step != 0 && index != old.lastIndex) continue
            if (whole) {
                var at = 0L
                while (at < a.length) {
                    val count = minOf(a.length - at, 1L shl 20).toInt()
                    if (!before.read(a.from + at, count).contentEquals(after.read(b.from + at, count))) return false
                    at += count
                }
            } else {
                for (at in longArrayOf(0, a.length / 2, maxOf(0, a.length - SAMPLE))) {
                    val count = minOf(a.length - at, SAMPLE).toInt()
                    if (!before.read(a.from + at, count).contentEquals(after.read(b.from + at, count))) return false
                }
            }
        }
        return true
    }

    private const val SAMPLE = 2048L

    private fun format(source: RandomReader, name: String): TagFormat {
        val head = source.read(0, 12)
        when {
            head.ascii(0, 4) == "OggS" -> return OggFormat(source)
            head.ascii(0, 4) in setOf("RIFF", "RF64", "BW64") && head.ascii(8, 4) == "WAVE" -> return WavFormatTags(source)
            head.ascii(0, 4) == "FORM" && head.ascii(8, 4) in setOf("AIFF", "AIFC") -> return AiffFormatTags(source)
            head.ascii(0, 4) == "DSD " -> return DsfFormat(source)
            head.ascii(0, 4) == "FRM8" -> return DffFormat(source)
            head.ascii(4, 4) == "ftyp" -> return Mp4Format(source)
        }
        var start = Id3Tag.sizeAt(source, 0)
        while (true) start += Id3Tag.sizeAt(source, start).takeIf { it > 0 && start > 0 } ?: break
        // 有的标签没把后面补的零算进自己的大小
        val probe = source.read(start, 64 * 1024)
        val skip = probe.indexOfFirst { it != 0.toByte() }.coerceAtLeast(0)
        val magic = probe.ascii(skip, 4)
        val name4 = extension(name)
        return when {
            magic == "fLaC" -> FlacFormat(source, start + skip)
            magic in setOf("MAC ", "MACF", "wvpk", "MPCK", "tBaK", "OFR ") || magic.startsWith("MP+") -> StreamFormat(source, start, apeFirst = true)
            magic == "TTA1" || magic == "TTA2" -> StreamFormat(source, start, apeFirst = false)
            name4 in setOf("ape", "wv", "mpc", "mp+", "mpp", "tak", "ofr") -> throw TagEditException("文件内容和扩展名对不上，没敢动")
            isMpegSync(probe, skip) || name4 in MPEG_NAMES && (start > 0 || hasMpegSync(probe)) -> StreamFormat(source, start, apeFirst = false)
            else -> throw TagEditException("这种格式还不能直接改源文件")
        }
    }

    private val MPEG_NAMES = setOf("mp3", "mp2", "mp1", "mpa", "m1a", "m2a", "aac", "adts")

    private fun isMpegSync(bytes: ByteArray, at: Int) = at + 1 < bytes.size && bytes.u8(at) == 0xFF && bytes.u8(at + 1) and 0xE0 == 0xE0

    private fun hasMpegSync(bytes: ByteArray) = (0 until bytes.size - 1).any { isMpegSync(bytes, it) }
}

internal class Span(val from: Long, val length: Long)

internal interface TagFormat {
    fun read(): FileTags

    /** 没有要改的返回 null */
    fun plan(change: TagChange): List<Piece>?

    fun audio(): List<Span>
}

private fun texts(values: (TagField) -> List<String>): Map<TagField, List<String>> = TagField.entries.associateWith(values)

/** 声音数据前面是 ID3v2，后面可能有 APEv2 / Lyrics3 / ID3v1 的格式 */
private class StreamFormat(private val source: RandomReader, private val audioStart: Long, private val apeFirst: Boolean) : TagFormat {
    private val id3Size = Id3Tag.sizeAt(source, 0)
    private val id3 = if (id3Size > 0) Id3Tag.parse(source.tagBytes(0, id3Size)) else null
    private val v1At: Long
    private val apeAt: Long
    private val apeEnd: Long
    private val ape: ApeTag?

    init {
        var end = source.length
        v1At = (end - 128).takeIf { it >= audioStart && source.read(it, 3).ascii(0, 3) == "TAG" } ?: -1
        if (v1At >= 0) end = v1At
        val lyrics = source.read(maxOf(audioStart, end - 15), 15)
        if (lyrics.ascii(6, 9) == "LYRICS200") lyrics.ascii(0, 6).toLongOrNull()?.let { if (end - it - 15 >= audioStart) end -= it + 15 }
        val footer = if (end - 32 >= audioStart) source.read(end - 32, 32) else ByteArray(0)
        if (footer.ascii(0, 8) == ApeTag.MAGIC) {
            val size = footer.le32(12).toLong() and 0xFFFFFFFFL
            val from = end - size
            if (size < 32 || from < audioStart) throw TagEditException("文件里的标签已经损坏，没敢动")
            ape = ApeTag.parse(footer.le32(8), footer.le32(16), source.tagBytes(from, size - 32))
            apeAt = if (footer.le32(20) < 0 && source.read(from - 32, 8).ascii(0, 8) == ApeTag.MAGIC) from - 32 else from
        } else {
            ape = null
            apeAt = end
        }
        apeEnd = end
    }

    override fun read(): FileTags {
        val first = if (apeFirst) ape else null
        return FileTags(
            texts { field -> first?.values(field)?.ifEmpty { null } ?: id3?.values(field)?.ifEmpty { null } ?: ape?.values(field).orEmpty() },
            first?.cover() ?: id3?.cover() ?: ape?.cover(),
        )
    }

    override fun plan(change: TagChange): List<Piece>? {
        val head = id3 ?: if (apeFirst) null else Id3Tag.empty()
        val tail = ape ?: if (apeFirst) ApeTag.empty() else null
        val headChanged = head?.apply(change) == true
        val tailChanged = tail?.apply(change) == true
        val v1 = if (v1At >= 0) source.read(v1At, 128) else null
        val newV1 = v1?.let { Id3v1.apply(it, change) }
        if (!headChanged && !tailChanged && (v1 == null || newV1.contentEquals(v1))) return null
        return Layout().apply {
            if (headChanged) put(head!!.encode(id3Size)) else keep(0, id3Size)
            keep(id3Size, apeAt - id3Size)
            if (tailChanged) put(tail!!.encode()) else keep(apeAt, apeEnd - apeAt)
            if (newV1 != null) {
                keep(apeEnd, v1At - apeEnd)
                put(newV1)
            } else {
                keep(apeEnd, source.length - apeEnd)
            }
        }.pieces
    }

    override fun audio() = listOf(Span(audioStart, apeAt - audioStart))
}

private class FlacFormat(private val source: RandomReader, private val start: Long) : TagFormat {
    private class Block(val type: Int, val from: Long, val size: Int)

    private val id3Size = Id3Tag.sizeAt(source, 0)
    private val blocks = ArrayList<Block>()
    private val audioStart: Long

    init {
        var at = start + 4
        while (true) {
            val head = source.read(at, 4)
            if (head.size < 4) throw TagEditException("文件不完整，没敢动")
            val block = Block(head.u8(0) and 0x7F, at + 4, head.be24(1))
            if (block.type == 127 || block.from + block.size > source.length) throw TagEditException("文件里的标签已经损坏，没敢动")
            blocks += block
            at = block.from + block.size
            if (head.u8(0) and 0x80 != 0) break
        }
        audioStart = at
    }

    private fun bytes(block: Block) = source.tagBytes(block.from, block.size.toLong())

    private fun comment() = blocks.firstOrNull { it.type == 4 }?.let { VorbisComment.parse(bytes(it), 0) }

    private fun type(block: Block) = source.read(block.from, 4).let { if (it.size == 4) it.be32(0) else -1 }

    override fun read(): FileTags {
        val comment = comment()
        val pictures = blocks.filter { it.type == 6 }
        val cover = (pictures.firstOrNull { type(it) == 3 } ?: pictures.firstOrNull())?.let { FlacPicture.data(bytes(it)) }
        return FileTags(texts { comment?.values(it).orEmpty() }, cover ?: comment?.cover())
    }

    override fun plan(change: TagChange): List<Piece>? {
        val comment = comment() ?: VorbisComment.empty()
        var commentChanged = comment.applyTexts(change)
        val pictures = blocks.filter { it.type == 6 }
        val cover = change.cover?.takeUnless { it.contentEquals(read().cover) && pictures.isNotEmpty() }
        if (cover != null) commentChanged = comment.dropCover() || commentChanged
        val id3 = if (id3Size > 0) Id3Tag.parse(source.tagBytes(0, id3Size)) else null
        val id3Changed = id3?.apply(change) == true
        if (!commentChanged && cover == null && !id3Changed) return null

        // 每一项是块类型和内容；原样保留的块不读进内存
        val out = ArrayList<Pair<Int, Any>>()
        var hasComment = false
        for (block in blocks) when (block.type) {
            1 -> Unit
            4 -> if (!hasComment) {
                hasComment = true
                out += 4 to if (commentChanged) comment.encode() else block
            }
            else -> out += block.type to block
        }
        if (!hasComment && commentChanged) out.add(minOf(1, out.size), 4 to comment.encode())
        if (cover != null) {
            val old = replacedPictures(pictures, ::type)
            val at = out.indexOfFirst { it.first == 6 }.takeIf { it >= 0 } ?: out.size
            out.removeAll { (_, body) -> old.any { it === body } }
            out.add(at.coerceAtMost(out.size), 6 to FlacPicture.build(cover))
        }
        fun size(body: Any) = if (body is Block) body.size else (body as ByteArray).size
        if (out.any { size(it.second) >= 1 shl 24 }) throw TagEditException("封面太大，写不进这个文件")
        val spare = audioStart - (start + 4) - out.sumOf { 4L + size(it.second) }
        if (spare != 0L) out += 1 to ByteArray(if (spare in 4..MAX_SPARE) (spare - 4).toInt() else PADDING)

        return Layout().apply {
            if (id3Changed) put(id3!!.encode(id3Size)) else keep(0, id3Size)
            keep(id3Size, start + 4 - id3Size)
            out.forEachIndexed { index, (type, body) ->
                put(be32Bytes(size(body)).also { it[0] = (type or if (index == out.lastIndex) 0x80 else 0).toByte() })
                if (body is Block) keep(body.from, body.size.toLong()) else put(body as ByteArray)
            }
            keep(audioStart, source.length - audioStart)
        }.pieces
    }

    override fun audio() = listOf(Span(audioStart, source.length - audioStart)) + blocks.filter { it.type == 0 || it.type == 3 }.map { Span(it.from, it.size.toLong()) }

    private companion object {
        const val PADDING = 8192
        const val MAX_SPARE = 1024L * 1024
    }
}

private class DsfFormat(private val source: RandomReader) : TagFormat {
    private val head = source.tagBytes(0, 28)
    private val pointer = head.le64(20)
    private val tagAt = if (pointer in 28..source.length) pointer else source.length
    private val tagSize = if (tagAt < source.length) Id3Tag.sizeAt(source, tagAt) else 0L
    private val tag = if (tagSize > 0) Id3Tag.parse(source.tagBytes(tagAt, tagSize)) else null

    override fun read() = FileTags(texts { tag?.values(it).orEmpty() }, tag?.cover())

    override fun plan(change: TagChange): List<Piece>? {
        val next = tag ?: Id3Tag.empty()
        if (!next.apply(change)) return null
        val bytes = next.encode(tagSize)
        return Layout().apply {
            put(head.copyOf().also {
                le64Bytes(tagAt + bytes.size).copyInto(it, 12)
                le64Bytes(tagAt).copyInto(it, 20)
            })
            keep(28, tagAt - 28)
            put(bytes)
        }.pieces
    }

    override fun audio() = listOf(Span(28, tagAt - 28))
}

/** RIFF / AIFF / DSDIFF 这类由一块块数据组成的文件 */
private abstract class ChunkFormat(protected val source: RandomReader, private val wide: Boolean, private val little: Boolean) : TagFormat {
    protected class Chunk(val id: String, val at: Long, val body: Long, val size: Long, val padded: Boolean)

    private val headSize = if (wide) 12 else 8
    protected val chunks = ArrayList<Chunk>()

    /** 最后一块之后还有不成块的内容，原样留着 */
    private var end = 0L

    /** 声音数据一直到文件末尾、又没写对自己的大小：新内容只能放在它前面 */
    private var openEnded = false

    protected fun scan(from: Long, audioId: String, audioSize: Long?) {
        var at = from
        while (at + headSize <= source.length && chunks.size < 4096) {
            val head = source.read(at, headSize)
            if (!plausible(head)) break
            val id = head.ascii(0, 4)
            var size = when {
                wide -> head.be64(4)
                little -> head.le32(4).toLong() and 0xFFFFFFFFL
                else -> head.be32(4).toLong() and 0xFFFFFFFFL
            }
            if (id == audioId && size == 0xFFFFFFFFL && audioSize != null) size = audioSize
            val body = at + headSize
            if (size < 0 || body + size > source.length || (id == audioId && size == 0L && body < source.length && !plausible(source.read(body, headSize)))) {
                if (id != audioId) break
                openEnded = true
                size = source.length - body
            }
            var padded = size and 1L == 1L && body + size < source.length
            // 有的软件不补齐单数长度的块
            if (padded && !plausible(source.read(body + size + 1, headSize)) && plausible(source.read(body + size, headSize))) padded = false
            chunks += Chunk(id, at, body, size, padded)
            at = body + size + if (padded) 1 else 0
        }
        end = at
        if (chunks.none { it.id == audioId }) throw TagEditException("文件不完整，没敢动")
    }

    private fun plausible(head: ByteArray) = head.size == headSize && (0..3).all { head[it] in 0x20..0x7E }

    protected abstract val audioId: String
    protected abstract val tagIds: Set<String>
    protected val tagChunk get() = chunks.firstOrNull { it.id in tagIds && Id3Tag.sizeAt(source, it.body) > 0 }
    protected fun bytes(chunk: Chunk) = source.tagBytes(chunk.body, chunk.size)
    protected fun id3() = tagChunk?.let { Id3Tag.parse(source.tagBytes(it.body, minOf(it.size, Id3Tag.sizeAt(source, it.body)))) }

    private fun chunk(id: String, body: ByteArray): ByteArray {
        val size = when {
            wide -> be64Bytes(body.size.toLong())
            little -> le32Bytes(body.size)
            else -> be32Bytes(body.size)
        }
        return joinBytes(listOf(id.toByteArray(Charsets.ISO_8859_1), size, body, ByteArray(body.size and 1)))
    }

    /** [edited] 里是内容变了的块；[head] 根据新的总长度给出文件头 */
    protected fun rebuild(change: TagChange, edited: Map<Chunk, ByteArray>, headLength: Long, head: (total: Long) -> ByteArray): List<Piece>? {
        val tag = id3() ?: Id3Tag.empty()
        val old = tagChunk
        val fresh = if (tag.apply(change)) tag.encode(old?.size ?: 0L) else null
        if (fresh == null && edited.isEmpty()) return null
        val body = Layout()
        for (item in chunks) {
            if (openEnded && item.id == audioId && old == null && fresh != null) body.put(chunk(tagIds.first(), fresh))
            val bytes = if (item === old) fresh else edited[item]
            if (bytes != null) {
                body.put(chunk(item.id, bytes))
            } else {
                body.keep(item.at, item.body - item.at + item.size + if (item.padded) 1 else 0)
                if (item.size and 1L == 1L && !item.padded && item.body + item.size == source.length && !openEnded) body.put(ByteArray(1))
            }
        }
        if (!openEnded && old == null && fresh != null) body.put(chunk(tagIds.first(), fresh))
        val total = headLength + body.pieces.sumOf { it.length }
        return Layout().apply {
            put(head(total))
            for (piece in body.pieces) if (piece is Piece.Keep) keep(piece.from, piece.length) else put((piece as Piece.Put).bytes)
            keep(end, source.length - end)
        }.pieces
    }

    override fun audio() = chunks.filter { it.id == audioId }.map { Span(it.body, it.size) }
}

private class WavFormatTags(source: RandomReader) : ChunkFormat(source, wide = false, little = true) {
    override val audioId = "data"
    override val tagIds = linkedSetOf("id3 ", "ID3 ")
    private val head = source.tagBytes(0, 12)
    private val large = head.ascii(0, 4) != "RIFF"
    private val info: Chunk?

    init {
        val sizes = if (large && source.read(12, 4).ascii(0, 4) == "ds64") source.read(20, 16) else ByteArray(0)
        scan(12, audioId, if (sizes.size == 16) sizes.le64(8) else null)
        info = chunks.firstOrNull { it.id == "LIST" && it.size >= 4 && source.read(it.body, 4).ascii(0, 4) == "INFO" }
    }

    private class Info(val items: ArrayList<Pair<String, ByteArray>>) {
        fun texts(): Map<TagField, List<String>> {
            val raw = TagField.entries.map { field -> items.firstOrNull { it.first == field.riff }?.second }
            return TagField.entries.zip(com.olbyine.music.data.TagCharset.decode(raw)).associate { (field, text) -> field to listOfNotNull(text?.takeIf(String::isNotBlank)) }
        }
    }

    private fun info(): Info? {
        val body = bytes(info ?: return null)
        val items = ArrayList<Pair<String, ByteArray>>()
        var at = 4
        while (at + 8 <= body.size) {
            val size = body.le32(at + 4)
            if (size < 0 || at + 8L + size > body.size) break
            items += body.ascii(at, 4) to body.copyOfRange(at + 8, at + 8 + size)
            at += 8 + size + (size and 1)
        }
        return Info(items)
    }

    override fun read(): FileTags {
        val tag = id3()
        val texts = info()?.texts()
        return FileTags(texts { field -> texts?.get(field)?.ifEmpty { null } ?: tag?.values(field).orEmpty() }, tag?.cover())
    }

    override fun plan(change: TagChange): List<Piece>? {
        val edited = HashMap<Chunk, ByteArray>()
        val old = info()
        if (old != null) {
            val texts = old.texts()
            if (TagField.entries.any { field -> change[field]?.let { !sameText(texts[field].orEmpty(), it) } == true }) {
                // 这种标签不写明编码，三项一起换成 UTF-8，免得有的是 GBK 有的是 UTF-8
                for (field in TagField.entries) {
                    val value = change[field]?.trim() ?: texts[field]?.firstOrNull() ?: ""
                    val at = old.items.indexOfFirst { it.first == field.riff }
                    old.items.removeAll { it.first == field.riff }
                    if (value.isNotEmpty()) old.items.add(if (at >= 0) at else old.items.size, field.riff to value.toByteArray(Charsets.UTF_8) + 0)
                }
                edited[info!!] = joinBytes(listOf("INFO".toByteArray()) + old.items.flatMap { (id, body) ->
                    listOf(id.toByteArray(Charsets.ISO_8859_1), le32Bytes(body.size), body, ByteArray(body.size and 1))
                })
            }
        }
        val ds64 = if (large) chunks.firstOrNull { it.id == "ds64" && it.size >= 16 } else null
        if (large && ds64 == null) throw TagEditException("文件不完整，没敢动")
        val headLength = if (large) 12 + 8 + ds64!!.size else 12L
        if (ds64 != null) chunks.remove(ds64)
        return rebuild(change, edited, headLength) { total ->
            if (large) {
                source.tagBytes(0, headLength).also { le64Bytes(total - 8).copyInto(it, 20) }
            } else {
                if (total - 8 > 0xFFFFFFFFL) throw TagEditException("文件太大，没有地方放标签")
                head.copyOf().also { le32Bytes((total - 8).toInt()).copyInto(it, 4) }
            }
        }
    }
}

private class AiffFormatTags(source: RandomReader) : ChunkFormat(source, wide = false, little = false) {
    override val audioId = "SSND"
    override val tagIds = linkedSetOf("ID3 ", "id3 ")
    private val head = source.tagBytes(0, 12)

    init {
        scan(12, audioId, null)
    }

    private fun text(field: TagField) = field.aiff?.let { id -> chunks.firstOrNull { it.id == id } }

    private fun value(chunk: Chunk?) = listOfNotNull(chunk?.let { com.olbyine.music.data.TagCharset.decode(listOf(bytes(it))).single() }?.takeIf(String::isNotBlank))

    override fun read(): FileTags {
        val tag = id3()
        return FileTags(texts { field -> tag?.values(field)?.ifEmpty { null } ?: value(text(field)) }, tag?.cover())
    }

    override fun plan(change: TagChange): List<Piece>? {
        val edited = HashMap<Chunk, ByteArray>()
        for (field in TagField.entries) {
            val chunk = text(field) ?: continue
            val wanted = change[field]?.trim() ?: continue
            if (!sameText(value(chunk), wanted)) edited[chunk] = wanted.toByteArray(Charsets.UTF_8)
        }
        return rebuild(change, edited, 12) { total ->
            if (total - 8 > 0xFFFFFFFFL) throw TagEditException("文件太大，没有地方放标签")
            head.copyOf().also { be32Bytes((total - 8).toInt()).copyInto(it, 4) }
        }
    }
}

private class DffFormat(source: RandomReader) : ChunkFormat(source, wide = true, little = false) {
    private val head = source.tagBytes(0, 16)
    override val audioId: String
    override val tagIds = linkedSetOf("ID3 ")

    init {
        // DST 是压缩过的 DSD，数据块名字不一样
        val compressed = generateSequence(16L) { at ->
            val chunk = source.read(at, 12)
            if (chunk.size < 12 || chunk.be64(4) < 0) null else at + 12 + chunk.be64(4) + (chunk.be64(4) and 1L)
        }.take(64).any { source.read(it, 4).ascii(0, 4) == "DST " }
        audioId = if (compressed) "DST " else "DSD "
        scan(16, audioId, null)
    }

    override fun read() = id3().let { tag -> FileTags(texts { tag?.values(it).orEmpty() }, tag?.cover()) }

    override fun plan(change: TagChange): List<Piece>? =
        rebuild(change, emptyMap(), 16) { total -> head.copyOf().also { be64Bytes(total - 12).copyInto(it, 4) } }
}
