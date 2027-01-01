package com.olbyine.music.data.tags

import java.util.Base64

/** Vorbis 注释：FLAC、Ogg、Opus 都用它。没改到的条目按原字节保留 */
internal class VorbisComment(private val vendor: ByteArray, private val entries: ArrayList<ByteArray>, private val tail: ByteArray) {
    private fun key(entry: ByteArray): String {
        val end = entry.indexOf('='.code.toByte())
        return if (end <= 0) "" else entry.ascii(0, end).uppercase(java.util.Locale.ROOT)
    }

    private fun value(entry: ByteArray): String = String(entry, Charsets.UTF_8).substringAfter('=')

    fun values(field: TagField): List<String> = entries.filter { key(it) == field.vorbis }.map(::value).filter(String::isNotBlank)

    private fun picture(entry: ByteArray): ByteArray? = runCatching { Base64.getMimeDecoder().decode(value(entry)) }.getOrNull()

    private fun pictures(): List<ByteArray> = entries.filter { key(it) == PICTURE }

    private fun type(entry: ByteArray): Int = picture(entry)?.let(FlacPicture::type) ?: -1

    fun cover(): ByteArray? = pictures().let { all -> all.firstOrNull { type(it) == 3 } ?: all.firstOrNull() }?.let(::picture)?.let(FlacPicture::data)
        ?: entries.firstOrNull { key(it) == "COVERART" }?.let(::picture)

    fun applyTexts(change: TagChange): Boolean {
        var changed = false
        for (field in TagField.entries) {
            val wanted = change[field]?.trim() ?: continue
            if (wanted.isEmpty()) {
                changed = entries.removeAll { key(it) == field.vorbis } || changed
                continue
            }
            if (sameText(values(field), wanted)) continue
            val at = entries.indexOfFirst { key(it) == field.vorbis }
            entries.removeAll { key(it) == field.vorbis }
            entries.add(if (at >= 0) at else entries.size, "${field.vorbis}=$wanted".toByteArray(Charsets.UTF_8))
            changed = true
        }
        return changed
    }

    /** 去掉注释里的旧封面 */
    fun dropCover(): Boolean {
        val old = replacedPictures(pictures(), ::type)
        return entries.removeAll { entry -> key(entry).let { it == "COVERART" || it == "COVERARTMIME" } || old.any { it === entry } }
    }

    fun putCover(cover: ByteArray): Boolean {
        if (cover().contentEquals(cover)) return false
        dropCover()
        val at = entries.indexOfFirst { key(it) == PICTURE }
        entries.add(if (at >= 0) at else entries.size, "$PICTURE=".toByteArray() + Base64.getEncoder().encode(FlacPicture.build(cover)))
        return true
    }

    fun encode(): ByteArray = joinBytes(
        listOf(le32Bytes(vendor.size), vendor, le32Bytes(entries.size)) + entries.flatMap { listOf(le32Bytes(it.size), it) } + tail,
    )

    companion object {
        private const val PICTURE = "METADATA_BLOCK_PICTURE"

        fun empty() = VorbisComment("Olbyine".toByteArray(), ArrayList(), ByteArray(0))

        fun parse(bytes: ByteArray, from: Int): VorbisComment = runCatching {
            var at = from
            fun block(): ByteArray {
                val size = bytes.le32(at)
                require(size >= 0 && at + 4L + size <= bytes.size)
                return bytes.copyOfRange(at + 4, at + 4 + size).also { at += 4 + size }
            }
            val vendor = block()
            val count = bytes.le32(at)
            at += 4
            require(count in 0..1_000_000)
            val entries = ArrayList<ByteArray>()
            repeat(count) { entries += block() }
            VorbisComment(vendor, entries, bytes.copyOfRange(at, bytes.size))
        }.getOrElse { throw TagEditException("文件里的标签已经损坏，没敢动") }
    }
}

/** APEv2 标签（APE / WavPack / Musepack / TAK，有的 MP3 尾部也有） */
internal class ApeTag(private val version: Int, private val items: ArrayList<Item>) {
    class Item(val key: String, val flags: Int, val value: ByteArray) {
        val isText get() = flags shr 1 and 3 == 0
    }

    private fun Item.named(name: String) = key.equals(name, ignoreCase = true)

    fun values(field: TagField): List<String> = items.filter { it.named(field.ape) && it.isText }
        .flatMap { String(it.value, Charsets.UTF_8).split('\u0000') }.filter(String::isNotBlank)

    fun cover(): ByteArray? = items.firstOrNull { it.named(COVER) }?.value?.let { value ->
        val name = value.indexOf(0.toByte())
        value.copyOfRange(name + 1, value.size).takeIf { it.isNotEmpty() }
    }

    fun apply(change: TagChange): Boolean {
        var changed = false
        fun set(name: String, item: Item?) {
            val at = items.indexOfFirst { it.named(name) }
            items.removeAll { it.named(name) }
            if (item != null) items.add(if (at >= 0) at else items.size, item)
            changed = true
        }
        for (field in TagField.entries) {
            val wanted = change[field]?.trim() ?: continue
            if (wanted.isEmpty()) {
                if (items.any { it.named(field.ape) }) set(field.ape, null)
            } else if (!sameText(values(field), wanted)) {
                set(field.ape, Item(field.ape, 0, wanted.toByteArray(Charsets.UTF_8)))
            }
        }
        val cover = change.cover
        if (cover != null && !cover().contentEquals(cover)) {
            val name = if (isPngImage(cover)) "cover.png" else "cover.jpg"
            set(COVER, Item(COVER, 1 shl 1, name.toByteArray() + 0 + cover))
        }
        return changed
    }

    fun encode(): ByteArray {
        val body = joinBytes(items.flatMap { listOf(le32Bytes(it.value.size), le32Bytes(it.flags), it.key.toByteArray(Charsets.ISO_8859_1) + 0, it.value) })
        val hasHeader = version >= 2000
        fun edge(isHeader: Boolean): ByteArray {
            val flags = (if (hasHeader) 1 shl 31 else 0) or (if (isHeader) 1 shl 29 else 0)
            return joinBytes(listOf(MAGIC.toByteArray(), le32Bytes(version), le32Bytes(body.size + 32), le32Bytes(items.size), le32Bytes(flags), ByteArray(8)))
        }
        return joinBytes(listOfNotNull(if (hasHeader) edge(true) else null, body, edge(false)))
    }

    companion object {
        const val MAGIC = "APETAGEX"
        private const val COVER = "Cover Art (Front)"

        fun empty() = ApeTag(2000, ArrayList())

        /** [body] 不含头尾各 32 字节 */
        fun parse(version: Int, count: Int, body: ByteArray): ApeTag = runCatching {
            val items = ArrayList<Item>()
            var at = 0
            repeat(count) {
                val size = body.le32(at)
                val flags = body.le32(at + 4)
                val keyEnd = (at + 8 until body.size).first { body[it] == 0.toByte() }
                val from = keyEnd + 1
                require(size >= 0 && from.toLong() + size <= body.size)
                items += Item(body.ascii(at + 8, keyEnd - at - 8), flags, body.copyOfRange(from, from + size))
                at = from + size
            }
            ApeTag(version, items)
        }.getOrElse { throw TagEditException("文件里的标签已经损坏，没敢动") }
    }
}
