package com.olbyine.music.playback

import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** 导入时读取 APE / DSF / DFF / SACD ISO 的时长和标签（系统的 MediaMetadataRetriever 不认识这些格式） */
internal class HiResTags(
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val composer: String?,
    val track: Int,
    val disc: Int,
    val year: Int,
    val picture: ByteArray?,
    val durationMs: Long,
    val sampleRate: Int,
    val bits: Int,
)

internal class RandomReader(val length: Long, private val readAt: (ByteBuffer, Long) -> Int) {
    constructor(channel: FileChannel) : this(channel.size(), { buffer, at -> channel.read(buffer, at) })

    fun read(position: Long, count: Int): ByteArray {
        val n = minOf(count.toLong(), (length - position).coerceAtLeast(0)).toInt()
        val buffer = ByteBuffer.allocate(n)
        var at = position
        while (buffer.hasRemaining()) {
            val got = readAt(buffer, at)
            if (got <= 0) break
            at += got
        }
        if (buffer.position() < n) return buffer.array().copyOf(buffer.position())
        return buffer.array()
    }

    /** 顺序读取用的游标 */
    inner class Cursor(var position: Long) {
        fun read(n: Int): ByteArray {
            val bytes = this@RandomReader.read(position, n)
            if (bytes.size < n) throw ApeException("文件被截断")
            position += n
            return bytes
        }

        fun skip(n: Long) {
            position += n
        }
    }
}

internal object HiResProbe {
    val EXTENSIONS = setOf("ape", "dsf", "dff", "iso")

    fun read(reader: RandomReader): HiResTags? {
        val head = reader.read(0, 16)
        if (head.size < 16) return null
        return when {
            DsdFileInfo.isDsf(head) || DsdFileInfo.isDff(head) -> dsd(reader)
            reader.read(0, 64 * 1024).let { ApeInfo.locate(it, it.size) } >= 0 -> ape(reader)
            else -> sacd(reader)?.let { disc ->
                HiResTags(
                    disc.albumTitle, disc.albumArtist, disc.albumTitle, disc.albumArtist, null, 0, 0, 0, null,
                    disc.durationUs / 1000, SacdIso.DSD_RATE, 1,
                )
            }
        }
    }

    fun sacd(reader: RandomReader): SacdDisc? {
        if (reader.length < (SacdIso.MASTER_TOC + 1) * SacdIso.SECTOR) return null
        if (!SacdIso.isMasterToc(reader.read(SacdIso.MASTER_TOC * SacdIso.SECTOR, 8))) return null
        return runCatching {
            SacdIso.parse { lsn, count -> reader.read(lsn * SacdIso.SECTOR, count * SacdIso.SECTOR).copyOf(count * SacdIso.SECTOR) }
        }.getOrNull()
    }

    private fun ape(reader: RandomReader): HiResTags? {
        val head = reader.read(0, 64 * 1024)
        val at = ApeInfo.locate(head, head.size)
        if (at < 0) return null
        val cursor = reader.Cursor(at.toLong())
        val info = runCatching { ApeInfo.parse({ n -> cursor.read(n) }, at.toLong(), reader.length) }.getOrNull() ?: return null
        val (tags, apeCover) = apeTags(reader)
        val id3 = if (at > 0) Id3.frames(reader.read(0, at)) else emptyMap()
        fun pick(ape: String, frame: String) = tags[ape]?.takeIf(String::isNotBlank) ?: (id3[frame] as? String)?.takeIf(String::isNotBlank)
        return HiResTags(
            title = pick("title", "TIT2"),
            artist = pick("artist", "TPE1"),
            album = pick("album", "TALB"),
            albumArtist = pick("album artist", "TPE2") ?: tags["albumartist"],
            composer = pick("composer", "TCOM"),
            track = leading(pick("track", "TRCK")),
            disc = leading(pick("disc", "TPOS") ?: tags["discnumber"]),
            year = leading(pick("year", "TDRC") ?: pick("date", "TYER")).takeIf { it in 1000..9999 } ?: 0,
            picture = apeCover ?: id3["APIC"] as? ByteArray,
            durationMs = info.durationUs / 1000,
            sampleRate = info.sampleRate,
            bits = info.bitsPerSample,
        )
    }

    /** APEv2 标签（文件尾，可能在 ID3v1 前面） */
    internal fun apeTags(reader: RandomReader): Pair<Map<String, String>, ByteArray?> {
        val result = HashMap<String, String>()
        var apeCover: ByteArray? = null
        val done = { result to apeCover }
        for (tail in longArrayOf(32, 32 + 128)) {
            if (reader.length < tail) continue
            val footer = reader.read(reader.length - tail, 32)
            if (footer.size < 32 || String(footer, 0, 8, Charsets.ISO_8859_1) != "APETAGEX") continue
            val buffer = ByteBuffer.wrap(footer).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val size = buffer.getInt(12)
            val count = buffer.getInt(16)
            if (size < 32 || size > 32 * 1024 * 1024) return done()
            val body = reader.read(reader.length - tail - (size - 32), size - 32)
            var p = 0
            repeat(count.coerceAtMost(256)) {
                if (p + 8 > body.size) return done()
                val length = ByteBuffer.wrap(body, p, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                val flags = ByteBuffer.wrap(body, p + 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                p += 8
                var end = p
                while (end < body.size && body[end].toInt() != 0) end++
                val key = String(body, p, end - p, Charsets.ISO_8859_1).lowercase()
                p = end + 1
                if (length < 0 || p + length > body.size) return done()
                val binary = (flags shr 1) and 3 == 1
                if (binary) {
                    if (key.startsWith("cover art") && (apeCover == null || key.contains("front"))) {
                        var s = p
                        while (s < p + length && body[s].toInt() != 0) s++
                        if (s + 1 < p + length) apeCover = body.copyOfRange(s + 1, p + length)
                    }
                } else {
                    // 多值用 \0 分隔
                    result[key] = String(body, p, length, Charsets.UTF_8).split('\u0000').filter(String::isNotBlank).joinToString(" / ").trim()
                }
                p += length
            }
            return done()
        }
        return done()
    }

    private fun dsd(reader: RandomReader): HiResTags? {
        val cursor = reader.Cursor(0)
        val info = runCatching { DsdFileInfo.parse({ n -> cursor.read(n) }, { n -> cursor.skip(n) }, { cursor.position }) }.getOrNull() ?: return null
        var id3: Map<String, Any> = emptyMap()
        if (info.container == DsdFileInfo.Container.DSF) {
            if (info.id3Offset > 0 && info.id3Offset + 10 < reader.length) id3 = readId3(reader, info.id3Offset)
        } else {
            // DFF：顶层 FRM8 里找 "ID3 " 块
            var p = 16L
            while (p + 12 <= reader.length) {
                val chunk = reader.read(p, 12)
                if (chunk.size < 12) break
                val id = String(chunk, 0, 4, Charsets.ISO_8859_1)
                val size = ByteBuffer.wrap(chunk, 4, 8).long
                if (size < 0) break
                if (id == "ID3 ") {
                    id3 = readId3(reader, p + 12)
                    break
                }
                p += 12 + size + (size and 1L)
            }
        }
        fun text(frame: String) = (id3[frame] as? String)?.takeIf(String::isNotBlank)
        return HiResTags(
            title = text("TIT2") ?: info.title,
            artist = text("TPE1") ?: info.artist,
            album = text("TALB"),
            albumArtist = text("TPE2"),
            composer = text("TCOM"),
            track = leading(text("TRCK")),
            disc = leading(text("TPOS")),
            year = leading(text("TDRC") ?: text("TYER")).takeIf { it in 1000..9999 } ?: 0,
            picture = id3["APIC"] as? ByteArray,
            durationMs = info.durationUs / 1000,
            sampleRate = info.dsdRate,
            bits = 1,
        )
    }

    private fun readId3(reader: RandomReader, at: Long): Map<String, Any> {
        val header = reader.read(at, 10)
        if (header.size < 10 || String(header, 0, 3, Charsets.ISO_8859_1) != "ID3") return emptyMap()
        val size = ((header[6].toInt() and 0x7F) shl 21) or ((header[7].toInt() and 0x7F) shl 14) or
            ((header[8].toInt() and 0x7F) shl 7) or (header[9].toInt() and 0x7F)
        if (size <= 0 || size > 32 * 1024 * 1024) return emptyMap()
        return runCatching { Id3.frames(reader.read(at, size + 10)) }.getOrDefault(emptyMap())
    }

    private fun leading(value: String?): Int =
        value?.let { Regex("^\\s*(\\d{1,4})").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
}
