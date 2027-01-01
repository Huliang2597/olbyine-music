package com.olbyine.music.data.tags

import com.olbyine.music.playback.RandomReader

/** M4A / MP4：标签在 moov/udta/meta/ilst 里。moov 变大时，声音数据的位置表要一起改 */
internal class Mp4Format(private val source: RandomReader) : TagFormat {
    private class Top(val type: String, val at: Long, val head: Int, val size: Long) {
        val end get() = at + size
    }

    private class Box(val type: String, val at: Int, val head: Int, val size: Int) {
        val body get() = at + head
        val end get() = at + size
    }

    private val tops = ArrayList<Top>()
    private val top: Top
    private val moov: ByteArray

    init {
        var at = 0L
        while (at + 8 <= source.length) {
            val head = source.read(at, 16)
            var size = head.be32(0).toLong() and 0xFFFFFFFFL
            var headSize = 8
            if (size == 1L && head.size == 16) {
                size = head.be64(8)
                headSize = 16
            } else if (size == 0L) {
                size = source.length - at
            }
            if (size < headSize || size > source.length - at) break
            tops += Top(head.ascii(4, 4), at, headSize, size)
            at += size
        }
        top = tops.firstOrNull { it.type == "moov" } ?: throw TagEditException("文件不完整，没敢动")
        moov = source.tagBytes(top.at + top.head, top.size - top.head)
    }

    private fun ByteArray.boxes(from: Int, to: Int): List<Box> {
        val out = ArrayList<Box>()
        var at = from
        while (at + 8 <= to) {
            var size = be32(at).toLong() and 0xFFFFFFFFL
            var head = 8
            if (size == 1L && at + 16 <= to) {
                size = be64(at + 8)
                head = 16
            } else if (size == 0L) {
                // QuickTime 的 udta 用四个 0 收尾
                break
            }
            if (size < head || size > to - at) break
            out += Box(ascii(at + 4, 4), at, head, size.toInt())
            at += size.toInt()
        }
        return out
    }

    private fun box(type: String, vararg body: ByteArray): ByteArray {
        val size = 8 + body.sumOf { it.size }
        return joinBytes(listOf(be32Bytes(size), type.toByteArray(Charsets.ISO_8859_1)) + body)
    }

    private fun ByteArray.cut(box: Box) = copyOfRange(box.at, box.end)

    /** meta 有的带 4 字节版本号，有的（QuickTime）不带 */
    private fun metaBody(bytes: ByteArray, meta: Box) = meta.body + if (bytes.ascii(meta.body + 4, 4) == "hdlr") 0 else 4

    private fun isItunes(bytes: ByteArray, meta: Box): Boolean {
        val handler = bytes.boxes(metaBody(bytes, meta), meta.end).firstOrNull { it.type == "hdlr" } ?: return true
        return bytes.ascii(handler.body + 8, 4) == "mdir"
    }

    private fun metaIn(bytes: ByteArray, from: Int, to: Int) = bytes.boxes(from, to).firstOrNull { it.type == "meta" && isItunes(bytes, it) }

    private fun items(): Pair<ByteArray, List<Box>>? {
        val udta = moov.boxes(0, moov.size).firstOrNull { it.type == "udta" && metaIn(moov, it.body, it.end) != null } ?: return null
        val meta = metaIn(moov, udta.body, udta.end) ?: return null
        val list = moov.boxes(metaBody(moov, meta), meta.end).firstOrNull { it.type == "ilst" } ?: return null
        return moov to moov.boxes(list.body, list.end)
    }

    private fun ByteArray.values(items: List<Box>, field: TagField): List<String> = items.filter { it.type == field.mp4 }.flatMap { item ->
        boxes(item.body, item.end).filter { it.type == "data" && it.size >= it.head + 8 }.map { data ->
            String(this, data.body + 8, data.end - data.body - 8, if (be24(data.body + 1) == 2) Charsets.UTF_16BE else Charsets.UTF_8)
        }
    }.filter(String::isNotBlank)

    private fun ByteArray.cover(items: List<Box>): ByteArray? = items.firstOrNull { it.type == "covr" }?.let { item ->
        boxes(item.body, item.end).firstOrNull { it.type == "data" && it.size > it.head + 8 }?.let { copyOfRange(it.body + 8, it.end) }
    }

    override fun read(): FileTags {
        val (bytes, items) = items() ?: return FileTags(emptyMap(), null)
        return FileTags(TagField.entries.associateWith { bytes.values(items, it) }, bytes.cover(items))
    }

    private fun data(type: Int, body: ByteArray) = box("data", be32Bytes(type), ByteArray(4), body)

    /** 返回新的 ilst 内容（不含盒子头），没有变化返回 null */
    private fun editItems(bytes: ByteArray, items: List<Box>, change: TagChange): ByteArray? {
        val out = items.mapTo(ArrayList<Pair<String, ByteArray>>()) { it.type to bytes.cut(it) }
        var changed = false
        fun set(type: String, item: ByteArray?) {
            val at = out.indexOfFirst { it.first == type }
            out.removeAll { it.first == type }
            if (item != null) out.add(if (at >= 0) at else out.size, type to item)
            changed = true
        }
        for (field in TagField.entries) {
            val wanted = change[field]?.trim() ?: continue
            if (wanted.isEmpty()) {
                if (out.any { it.first == field.mp4 }) set(field.mp4, null)
            } else if (!sameText(bytes.values(items, field), wanted)) {
                set(field.mp4, box(field.mp4, data(1, wanted.toByteArray(Charsets.UTF_8))))
            }
        }
        val cover = change.cover
        if (cover != null && !bytes.cover(items).contentEquals(cover)) {
            val rest = items.firstOrNull { it.type == "covr" }?.let { item -> bytes.boxes(item.body, item.end).drop(1).map { bytes.cut(it) } }.orEmpty()
            set("covr", box("covr", data(if (isPngImage(cover)) 14 else 13, cover), *rest.toTypedArray()))
        }
        return if (changed) joinBytes(out.map { it.second }) else null
    }

    private fun editMeta(bytes: ByteArray, meta: Box?, change: TagChange): ByteArray? {
        if (meta == null) {
            val list = editItems(bytes, emptyList(), change) ?: return null
            val handler = box("hdlr", ByteArray(8), "mdirappl".toByteArray(), ByteArray(9))
            return box("meta", ByteArray(4), handler, box("ilst", list), box("free", ByteArray(PADDING)))
        }
        val from = metaBody(bytes, meta)
        val children = bytes.boxes(from, meta.end)
        val list = children.firstOrNull { it.type == "ilst" }
        val edited = box("ilst", editItems(bytes, list?.let { bytes.boxes(it.body, it.end) }.orEmpty(), change) ?: return null)
        // 标签后面留着的空位正好用来抵消长短变化，后面的声音数据就不用挪
        val free = children.lastOrNull { it.type == "free" || it.type == "skip" }
        val spare = (free?.size ?: 0) - (edited.size - (list?.size ?: 0))
        val parts = ArrayList<ByteArray>()
        parts += bytes.copyOfRange(meta.body, from)
        for (child in children) when {
            child === list -> parts += edited
            child === free -> parts += if (spare in 8..MAX_SPARE) box(free.type, ByteArray(spare - 8)) else if (spare == 0) ByteArray(0) else box("free", ByteArray(PADDING))
            else -> parts += bytes.cut(child)
        }
        if (list == null) parts += edited
        if (free == null) parts += box("free", ByteArray(PADDING))
        parts += bytes.copyOfRange(children.lastOrNull()?.end ?: from, meta.end)
        return box("meta", *parts.toTypedArray())
    }

    private fun editMoov(change: TagChange): ByteArray? {
        val children = moov.boxes(0, moov.size)
        val udta = children.firstOrNull { it.type == "udta" && metaIn(moov, it.body, it.end) != null } ?: children.firstOrNull { it.type == "udta" }
        val inside = udta?.let { moov.boxes(it.body, it.end) }.orEmpty()
        val meta = udta?.let { metaIn(moov, it.body, it.end) }
        val edited = editMeta(moov, meta, change) ?: return null
        val parts = inside.mapTo(ArrayList()) { if (it.at == meta?.at) edited else moov.cut(it) }
        if (meta == null) parts += edited
        if (udta != null) parts += moov.copyOfRange(inside.lastOrNull()?.end ?: udta.body, udta.end)
        val fresh = box("udta", *parts.toTypedArray())
        val out = children.mapTo(ArrayList()) { if (it === udta) fresh else moov.cut(it) }
        if (udta == null) out += fresh
        out += moov.copyOfRange(children.lastOrNull()?.end ?: 0, moov.size)
        return joinBytes(out)
    }

    override fun plan(change: TagChange): List<Piece>? {
        val body = editMoov(change) ?: return null
        var delta = body.size + 8 - top.size
        val next = tops.getOrNull(tops.indexOf(top) + 1)
        var gap: ByteArray? = null
        var rest = top.end
        if (delta != 0L && next != null && (next.type == "free" || next.type == "skip") && next.head == 8) {
            val left = next.size - delta
            if (left == 0L || left in 8..MAX_SPARE.toLong()) {
                gap = if (left == 0L) ByteArray(0) else box(next.type, ByteArray((left - 8).toInt()))
                rest = next.end
                delta = 0
            }
        }
        // 声音都在 moov 前面的话，它变大变小都不影响
        if (delta != 0L && tops.any { it.at >= top.end && it.type in setOf("mdat", "moof") }) shiftOffsets(body, delta)
        return Layout().apply {
            keep(0, top.at)
            put(box("moov").also { be32Bytes(body.size + 8).copyInto(it) })
            put(body)
            gap?.let(::put)
            keep(rest, source.length - rest)
        }.pieces
    }

    private fun shiftOffsets(body: ByteArray, delta: Long) {
        if (tops.any { it.type == "mfra" } || tops.filter { it.type == "moof" }.any(::hasAbsoluteOffset)) throw TagEditException("这种分段的 MP4 还不能直接改源文件")
        for (table in body.offsetTables()) {
            val wide = table.type == "co64"
            val count = body.be32(table.body + 4)
            for (index in 0 until count) {
                val at = table.body + 8 + index * if (wide) 8 else 4
                if (at + (if (wide) 8 else 4) > table.end) break
                val old = if (wide) body.be64(at) else body.be32(at).toLong() and 0xFFFFFFFFL
                if (old < top.end) continue
                val new = old + delta
                if (wide) be64Bytes(new).copyInto(body, at)
                else if (new > 0xFFFFFFFFL) throw TagEditException("文件太大，没有地方放标签")
                else be32Bytes(new.toInt()).copyInto(body, at)
            }
        }
    }

    private fun ByteArray.offsetTables(): List<Box> {
        fun inside(boxes: List<Box>, type: String) = boxes.filter { it.type == type }.flatMap { boxes(it.body, it.end) }
        return inside(inside(inside(inside(boxes(0, size), "trak"), "mdia"), "minf"), "stbl").filter { (it.type == "stco" || it.type == "co64") && it.size >= it.head + 8 }
    }

    private fun hasAbsoluteOffset(moof: Top): Boolean {
        val bytes = source.tagBytes(moof.at + moof.head, moof.size - moof.head)
        return bytes.boxes(0, bytes.size).filter { it.type == "traf" }.flatMap { bytes.boxes(it.body, it.end) }
            .any { it.type == "tfhd" && it.size >= it.head + 4 && bytes.be24(it.body + 1) and 1 != 0 }
    }

    /** 整块声音数据，加上位置表指到的每一处开头 */
    override fun audio(): List<Span> {
        val whole = tops.filter { it.type == "mdat" || it.type == "moof" }.map { Span(it.at + it.head, it.size - it.head) }
        val chunks = moov.offsetTables().flatMap { table ->
            val wide = table.type == "co64"
            val count = minOf(moov.be32(table.body + 4), (table.end - table.body - 8) / if (wide) 8 else 4)
            List(maxOf(0, count)) { index ->
                val at = if (wide) moov.be64(table.body + 8 + index * 8) else moov.be32(table.body + 8 + index * 4).toLong() and 0xFFFFFFFFL
                // 位置超出文件的（没下载完整）长度算 0
                Span(at, minOf(32L, (tops.firstOrNull { at >= it.at && at < it.end }?.end ?: at) - at))
            }
        }
        return whole + chunks
    }

    private companion object {
        const val PADDING = 2048
        const val MAX_SPARE = 1024 * 1024
    }
}
