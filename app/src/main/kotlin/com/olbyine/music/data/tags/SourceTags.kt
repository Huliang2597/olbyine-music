package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader
import java.nio.ByteBuffer

/** 能改的几项文字，以及它们在各种标签里的名字 */
internal enum class TagField(
    val id3: String,
    val id3Old: String,
    val vorbis: String,
    val ape: String,
    val mp4: String,
    val riff: String,
    val aiff: String?,
) {
    TITLE("TIT2", "TT2", "TITLE", "Title", "\u00A9nam", "INAM", "NAME"),
    ARTIST("TPE1", "TP1", "ARTIST", "Artist", "\u00A9ART", "IART", "AUTH"),
    ALBUM("TALB", "TAL", "ALBUM", "Album", "\u00A9alb", "IPRD", null),
}

/** 要写进音频文件的内容：null 是这一项不动，空串是去掉这一项 */
internal class TagChange(val title: String? = null, val artist: String? = null, val album: String? = null, val cover: ByteArray? = null) {
    operator fun get(field: TagField): String? = when (field) {
        TagField.TITLE -> title
        TagField.ARTIST -> artist
        TagField.ALBUM -> album
    }

    val isEmpty get() = title == null && artist == null && album == null && cover == null
}

/** 文件里现在写着的内容；一项可能有好几个值（比如多位歌手） */
internal class FileTags(private val texts: Map<TagField, List<String>>, val cover: ByteArray?) {
    operator fun get(field: TagField): List<String> = texts[field].orEmpty()
}

/** 给用户看的失败原因 */
internal class TagEditException(message: String) : Exception(message)

/** 改完之后的文件由这些片段拼成：[Keep] 照搬原文件的一段，[Put] 是新内容 */
internal sealed interface Piece {
    val length: Long

    class Keep(val from: Long, override val length: Long) : Piece

    class Put(val bytes: ByteArray) : Piece {
        override val length: Long get() = bytes.size.toLong()
    }
}

internal class Layout {
    val pieces = ArrayList<Piece>()

    fun keep(from: Long, length: Long) {
        if (length <= 0) return
        val last = pieces.lastOrNull()
        if (last is Piece.Keep && last.from + last.length == from) pieces[pieces.lastIndex] = Piece.Keep(last.from, last.length + length)
        else pieces += Piece.Keep(from, length)
    }

    fun put(bytes: ByteArray) {
        if (bytes.isNotEmpty()) pieces += Piece.Put(bytes)
    }
}

/** 改完之后的文件长什么样，不用真的写出来就能读 */
internal fun List<Piece>.over(source: RandomReader): RandomReader {
    val starts = LongArray(size + 1)
    forEachIndexed { index, piece -> starts[index + 1] = starts[index] + piece.length }
    return RandomReader(starts[size]) { buffer, at ->
        var index = starts.binarySearch(at).let { if (it >= 0) it else -it - 2 }
        while (index < size && starts[index + 1] <= at) index++
        if (index >= size) return@RandomReader -1
        val offset = at - starts[index]
        val count = minOf(buffer.remaining().toLong(), this[index].length - offset).toInt()
        when (val piece = this[index]) {
            is Piece.Put -> buffer.put(piece.bytes, offset.toInt(), count)
            is Piece.Keep -> {
                val bytes = source.read(piece.from + offset, count)
                buffer.put(bytes)
                return@RandomReader if (bytes.isEmpty()) -1 else bytes.size
            }
        }
        count
    }
}

/** 文件里已经是这个内容就不用改；一项有好几个值时，界面上是用分隔符连起来显示的 */
internal fun sameText(current: List<String>, wanted: String): Boolean {
    val values = current.map(String::trim).filter(String::isNotEmpty)
    if (values.size == 1) return values[0] == wanted.trim()
    if (values.isEmpty()) return wanted.isBlank()
    fun split(text: String) = text.split(VALUE_SEPARATORS).map(String::trim).filter(String::isNotEmpty)
    return values.flatMap(::split).distinct() == split(wanted).distinct()
}

private val VALUE_SEPARATORS = Regex("[/;；、,，&\\u0000]")

/** 图片类型 3 是封面，0 是没说明用途的 */
internal fun isFrontCover(type: Int) = type == 3 || type == 0

/** 换封面时要拿掉哪几张：封面和没说明用途的；只有一张别的类型时，播放器显示的就是它 */
internal fun <T> replacedPictures(pictures: List<T>, type: (T) -> Int): List<T> =
    pictures.filter { isFrontCover(type(it)) }.ifEmpty { pictures.take(1) }

internal fun isPngImage(bytes: ByteArray): Boolean = bytes.size > 24 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte()

internal fun imageMime(bytes: ByteArray): String = if (isPngImage(bytes)) "image/png" else "image/jpeg"

/** 从图片文件头读宽、高；读不出来返回 0 */
internal fun imageSize(bytes: ByteArray): Pair<Int, Int> {
    if (isPngImage(bytes)) return bytes.be32(16) to bytes.be32(20)
    if (bytes.size < 4 || bytes.u8(0) != 0xFF || bytes.u8(1) != 0xD8) return 0 to 0
    var at = 2
    while (at + 9 < bytes.size) {
        if (bytes.u8(at) != 0xFF) return 0 to 0
        val marker = bytes.u8(at + 1)
        if (marker == 0xFF) { at++; continue }
        if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) return bytes.be16(at + 7) to bytes.be16(at + 5)
        if (marker == 0xDA || marker == 0xD9) return 0 to 0
        at += 2 + if (marker == 0x01 || marker in 0xD0..0xD7) 0 else bytes.be16(at + 2)
    }
    return 0 to 0
}

/** FLAC 的图片块，Ogg 里也用它（再转成 base64） */
internal object FlacPicture {
    fun type(block: ByteArray): Int = if (block.size >= 4) block.be32(0) else -1

    fun data(block: ByteArray): ByteArray? = runCatching {
        var at = 4
        at += 4 + block.be32(at)
        at += 4 + block.be32(at)
        at += 16
        val size = block.be32(at)
        block.copyOfRange(at + 4, at + 4 + size).takeIf { size > 0 && at + 4 + size <= block.size }
    }.getOrNull()

    fun build(cover: ByteArray): ByteArray {
        val mime = imageMime(cover).toByteArray(Charsets.US_ASCII)
        val (width, height) = imageSize(cover)
        return ByteBuffer.allocate(32 + mime.size + cover.size)
            .putInt(3).putInt(mime.size).put(mime).putInt(0)
            .putInt(width).putInt(height).putInt(if (width > 0) 24 else 0).putInt(0)
            .putInt(cover.size).put(cover).array()
    }
}

internal fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF
internal fun ByteArray.be16(at: Int): Int = (u8(at) shl 8) or u8(at + 1)
internal fun ByteArray.be24(at: Int): Int = (u8(at) shl 16) or (u8(at + 1) shl 8) or u8(at + 2)
internal fun ByteArray.be32(at: Int): Int = (u8(at) shl 24) or be24(at + 1)
internal fun ByteArray.le32(at: Int): Int = u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16) or (u8(at + 3) shl 24)
internal fun ByteArray.le64(at: Int): Long = (le32(at).toLong() and 0xFFFFFFFFL) or (le32(at + 4).toLong() shl 32)
internal fun ByteArray.be64(at: Int): Long = (be32(at).toLong() shl 32) or (be32(at + 4).toLong() and 0xFFFFFFFFL)
internal fun ByteArray.ascii(at: Int, count: Int): String = if (at + count > size) "" else String(this, at, count, Charsets.ISO_8859_1)

internal fun be32Bytes(value: Int): ByteArray = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
internal fun le32Bytes(value: Int): ByteArray = be32Bytes(value).reversedArray()
internal fun be64Bytes(value: Long): ByteArray = be32Bytes((value ushr 32).toInt()) + be32Bytes(value.toInt())
internal fun le64Bytes(value: Long): ByteArray = be64Bytes(value).reversedArray()

internal fun joinBytes(parts: List<ByteArray>): ByteArray {
    val out = ByteArray(parts.sumOf { it.size })
    var at = 0
    for (part in parts) {
        part.copyInto(out, at)
        at += part.size
    }
    return out
}

/** 一段标签整个读进内存；声明的大小比文件还长就是文件坏了 */
internal fun RandomReader.tagBytes(at: Long, size: Long): ByteArray {
    if (size > MAX_TAG_BYTES || size < 0) throw TagEditException("文件里的标签太大，没敢动")
    val bytes = read(at, size.toInt())
    if (bytes.size < size) throw TagEditException("文件不完整，没敢动")
    return bytes
}

internal const val MAX_TAG_BYTES = 96L * 1024 * 1024
