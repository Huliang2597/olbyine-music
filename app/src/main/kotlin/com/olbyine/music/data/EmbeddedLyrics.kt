package com.olbyine.music.data

import com.olbyine.music.playback.HiResProbe
import com.olbyine.music.playback.RandomReader
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset

internal object EmbeddedLyrics {
    private const val MAX_TAG = 16 * 1024 * 1024

    fun read(name: String, open: () -> InputStream?, channel: (() -> FileChannel?)? = null, remote: RemoteAudio? = null): String? = runCatching {
        val ext = name.substringAfterLast('.', "").lowercase()
        val head = open()?.use { it.readNBytesCompat(12) } ?: return null
        fun magic(at: Int) = if (head.size >= at + 4) String(head, at, 4, Charsets.ISO_8859_1) else ""
        fun apeTag() = if (remote != null) ape(RandomReader(remote.length) { buffer, at -> remote.read(at, buffer.remaining()).also(buffer::put).size })
        else channel?.invoke()?.use { ape(RandomReader(it)) }
        when {
            head.size >= 3 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                open()?.use { id3(it) }
                    ?: open()?.use { it.skipFully(10L + synchsafe(head, 6)); if (String(it.readNBytesCompat(4), Charsets.ISO_8859_1) == "fLaC") flac(it, 0) else null }
                    ?: if (ext in APE_TAGGED) apeTag() else null
            head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "fLaC" -> open()?.use { flac(it) }
            ext in setOf("m4a", "mp4", "m4b", "alac", "aac") || (head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") ->
                if (remote != null) mp4(remote.length) { buffer, at -> remote.read(at, buffer.remaining()).also(buffer::put).size }
                else channel?.invoke()?.use { file -> mp4(file.size()) { buffer, at -> file.read(buffer, at) } }
            head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "OggS" ->
                open()?.use { oggComments(it) } ?: if (remote == null) open()?.use { vorbisScan(it) } else null
            magic(8) == "WAVE" -> open()?.use { riffId3(it) }
            magic(0) == "DSD " -> open()?.use { dsfId3(it) }
            magic(0) == "FRM8" -> open()?.use { dffId3(it) }
            head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "FORM" -> open()?.use { aiffId3(it) }
            else -> apeTag()
        }?.trim()?.takeIf { it.length >= 2 }?.let(::decrypted)
    }.getOrNull()

    /** 有的工具把 QQ 音乐下发的十六进制密文原样写进了标签 */
    private fun decrypted(text: String): String =
        if (text.length < 64 || text.length % 16 != 0 || text.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) text
        else runCatching { QrcDecrypter.decryptHex(text) }.getOrNull()?.takeIf(String::isNotBlank) ?: text

    private val WORD_TIMED = Regex("<tt[\\s>]|<\\d{1,3}:\\d{1,2}(?:[.:,]\\d{1,6})?>|(?m:^\\s*\\[\\d+,\\d+])|LyricContent=", RegexOption.IGNORE_CASE)
    private val LINE_TIMED = Regex("(?m)^\\s*\\[\\d{1,3}:\\d{1,2}(?:[.:,]\\d{1,6})?]")

    /** 同一个文件里存了好几份歌词时：先要带逐字时间的，再要带行时间的；同档次按给出的顺序 */
    internal fun richest(candidates: List<String>): String? {
        val usable = candidates.filter(String::isNotBlank)
        return usable.firstOrNull(WORD_TIMED::containsMatchIn)
            ?: usable.firstOrNull(LINE_TIMED::containsMatchIn)
            ?: usable.firstOrNull()
    }

    private fun id3(input: InputStream): String? {
        val header = input.readNBytesCompat(10)
        if (header.size < 10) return null
        val version = header[3].toInt()
        val size = synchsafe(header, 6)
        if (size <= 0 || size > MAX_TAG) return null
        val tag = input.readNBytesCompat(size)
        return id3Frames(tag, version)
    }

    private fun id3Frames(tag: ByteArray, version: Int): String? {
        var pos = 0
        val unsynced = mutableListOf<String>()
        val synced = mutableListOf<String>()
        val idLength = if (version == 2) 3 else 4
        while (pos + idLength * 2 < tag.size) {
            val id = String(tag, pos, idLength, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val frameSize = when (version) {
                2 -> ((tag[pos + 3].toInt() and 0xFF) shl 16) or ((tag[pos + 4].toInt() and 0xFF) shl 8) or (tag[pos + 5].toInt() and 0xFF)
                4 -> synchsafe(tag, pos + 4)
                else -> ByteBuffer.wrap(tag, pos + 4, 4).int
            }
            val headerSize = if (version == 2) 6 else 10
            val start = pos + headerSize
            if (frameSize <= 0 || start + frameSize > tag.size) break
            val body = tag.copyOfRange(start, start + frameSize)
            when (id) {
                "USLT", "ULT" -> uslt(body)?.let(unsynced::add)
                "SYLT", "SLT" -> sylt(body)?.let(synced::add)
                "TXXX", "TXX" -> txxx(body)?.let { (key, value) -> if (key.contains("lyric", true)) unsynced += value }
            }
            pos = start + frameSize
        }
        // USLT 里要是写了完整的时间轴，通常还带着翻译和每句的结束时间，比 SYLT 全
        return richest(unsynced.filter { WORD_TIMED.containsMatchIn(it) || LINE_TIMED.containsMatchIn(it) && synced.none(WORD_TIMED::containsMatchIn) } + synced + unsynced)
    }

    private fun charset(encoding: Int): Charset = when (encoding) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun terminator(encoding: Int) = if (encoding == 1 || encoding == 2) 2 else 1

    private fun stringEnd(data: ByteArray, from: Int, encoding: Int): Int {
        val step = terminator(encoding)
        var i = from
        while (i + step - 1 < data.size) {
            if (step == 1 && data[i] == 0.toByte()) return i
            if (step == 2 && data[i] == 0.toByte() && data[i + 1] == 0.toByte()) return i
            i += step
        }
        return data.size
    }

    private fun uslt(body: ByteArray): String? {
        if (body.size < 5) return null
        val encoding = body[0].toInt()
        val descriptorEnd = stringEnd(body, 4, encoding)
        val textStart = (descriptorEnd + terminator(encoding)).coerceAtMost(body.size)
        return decode(body, textStart, body.size, encoding)
    }

    private fun sylt(body: ByteArray): String? {
        if (body.size < 7) return null
        val encoding = body[0].toInt()
        val format = body[4].toInt()
        if (format != 2) return null
        var pos = (stringEnd(body, 6, encoding) + terminator(encoding)).coerceAtMost(body.size)
        val entries = ArrayList<Pair<Long, String>>()
        while (pos < body.size) {
            val end = stringEnd(body, pos, encoding)
            val text = decode(body, pos, end, encoding).orEmpty().replace("\r\n", "\n").replace('\r', '\n')
            pos = end + terminator(encoding)
            if (pos + 4 > body.size) break
            entries += (ByteBuffer.wrap(body, pos, 4).int.toLong() and 0xFFFFFFFFL) to text
            pos += 4
        }
        return syltText(entries).takeIf { it.isNotBlank() }
    }

    private class SyltLine(val parts: MutableList<Pair<Long, String>> = mutableListOf(), var end: Long? = null)

    /**
     * SYLT 可以一句一条，也可以一个音节一条、用换行符标出句子的分界。后一种要先拼回整句，
     * 写成 [行时间]<字时间>字… 的逐字歌词，不然每个字都会各占一行。
     */
    internal fun syltText(entries: List<Pair<Long, String>>): String {
        val lines = mutableListOf<SyltLine>()
        var current = SyltLine()
        fun flush(at: Long) {
            if (current.parts.isNotEmpty()) {
                current.end = at
                lines += current
            }
            current = SyltLine()
        }
        val broken = entries.any { '\n' in it.second }
        // 没有写换行符、又全是零碎音节的，只能靠停顿来断句
        val syllables = !broken && entries.size >= 20 && entries.sumOf { it.second.trim().length } <= entries.size * 4
        entries.forEachIndexed { index, (time, text) ->
            if (!broken) {
                if (!syllables || time - (entries.getOrNull(index - 1)?.first ?: time) >= SYLLABLE_GAP_MS) flush(time)
                if (text.isNotBlank()) current.parts += time to text
                return@forEachIndexed
            }
            text.split('\n').forEachIndexed { piece, value ->
                if (piece > 0) flush(time)
                if (value.isBlank()) current.parts.lastOrNull()?.let { last -> current.parts[current.parts.lastIndex] = last.first to last.second + value }
                else current.parts += time to value
            }
        }
        flush((entries.lastOrNull()?.first ?: 0L) + SYLLABLE_MAX_MS)
        val perWord = lines.any { it.parts.size > 1 }
        return buildString {
            lines.forEach { line ->
                val start = line.parts.first().first
                append(lrcTime(start, '[', ']'))
                if (!perWord) append(line.parts.first().second.trim()) else {
                    line.parts.forEach { (time, text) -> append(lrcTime(time, '<', '>')).append(text) }
                    // 结束时间是从下一句的开头推出来的，间奏前的最后一个字不能一直拖到下一句
                    val last = line.parts.last().first
                    append(lrcTime((line.end ?: last).coerceIn(last + 1, last + SYLLABLE_MAX_MS), '<', '>'))
                }
                append('\n')
            }
        }
    }

    private const val SYLLABLE_GAP_MS = 900L
    private const val SYLLABLE_MAX_MS = 2_000L

    private fun txxx(body: ByteArray): Pair<String, String>? {
        if (body.size < 2) return null
        val encoding = body[0].toInt()
        val keyEnd = stringEnd(body, 1, encoding)
        val key = decode(body, 1, keyEnd, encoding).orEmpty()
        val value = decode(body, (keyEnd + terminator(encoding)).coerceAtMost(body.size), body.size, encoding).orEmpty()
        return key to value
    }

    private fun decode(data: ByteArray, from: Int, to: Int, encoding: Int): String? {
        if (from >= to) return null
        val text = String(data, from, to - from, charset(encoding)).trimEnd('\u0000')
        return text.removePrefix("﻿")
    }

    private fun synchsafe(data: ByteArray, at: Int): Int =
        ((data[at].toInt() and 0x7F) shl 21) or ((data[at + 1].toInt() and 0x7F) shl 14) or
            ((data[at + 2].toInt() and 0x7F) shl 7) or (data[at + 3].toInt() and 0x7F)

    private fun lrcTime(ms: Long, open: Char, close: Char): String =
        open + "%02d:%02d.%03d".format(java.util.Locale.ROOT, ms / 60_000, (ms % 60_000) / 1000, ms % 1000) + close

    private fun aiffId3(input: InputStream): String? {
        val header = input.readNBytesCompat(12)
        if (header.size < 12) return null
        while (true) {
            val chunk = input.readNBytesCompat(8)
            if (chunk.size < 8) return null
            val id = String(chunk, 0, 4, Charsets.ISO_8859_1)
            val size = ByteBuffer.wrap(chunk, 4, 4).int
            if (size < 0) return null
            if (id == "ID3 " || id == "id3 ") return id3(input.readNBytesCompat(size).inputStream())
            input.skipFully(size.toLong() + (size and 1))
        }
    }

    /** WAV：标签放在 id3 块里，块长度是小端 */
    private fun riffId3(input: InputStream): String? {
        input.skipFully(12)
        repeat(256) {
            val chunk = input.readNBytesCompat(8)
            if (chunk.size < 8) return null
            val size = ByteBuffer.wrap(chunk, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (String(chunk, 0, 4, Charsets.ISO_8859_1).equals("id3 ", ignoreCase = true)) return id3(input)
            input.skipFully(size + (size and 1L))
        }
        return null
    }

    /** DSF：文件头里写着 ID3 标签的位置 */
    private fun dsfId3(input: InputStream): String? {
        val head = input.readNBytesCompat(28)
        if (head.size < 28) return null
        val at = ByteBuffer.wrap(head, 20, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long
        if (at < 28) return null
        input.skipFully(at - 28)
        return id3(input)
    }

    private fun dffId3(input: InputStream): String? {
        input.skipFully(16)
        repeat(256) {
            val chunk = input.readNBytesCompat(12)
            if (chunk.size < 12) return null
            val size = ByteBuffer.wrap(chunk, 4, 8).long
            if (size < 0) return null
            if (String(chunk, 0, 4, Charsets.ISO_8859_1) == "ID3 ") return id3(input)
            input.skipFully(size + (size and 1L))
        }
        return null
    }

    private val APE_TAGGED = setOf("ape", "wv", "tak", "mpc", "mp+", "mpp", "tta", "ofr")

    private fun ape(reader: RandomReader): String? =
        richest(HiResProbe.apeTags(reader).first.filterKeys { "lyric" in it }.values.toList())

    /** Ogg：第二个包就是注释。歌词长了会跨好几页，要把页头去掉再拼起来，不能直接在文件里搜 */
    private fun oggComments(input: InputStream): String? {
        val packet = java.io.ByteArrayOutputStream()
        var serial = -1
        var index = 0
        while (packet.size() < MAX_TAG) {
            val page = input.readNBytesCompat(27)
            if (page.size < 27 || String(page, 0, 4, Charsets.ISO_8859_1) != "OggS") return null
            val stream = ByteBuffer.wrap(page, 14, 4).int
            val sizes = input.readNBytesCompat(page[26].toInt() and 0xFF)
            if (serial == -1) serial = stream
            if (stream != serial) {
                input.skipFully(sizes.sumOf { it.toInt() and 0xFF }.toLong())
                continue
            }
            for (part in sizes) {
                val size = part.toInt() and 0xFF
                val data = input.readNBytesCompat(size)
                if (index == 1) packet.write(data)
                if (size == 255) continue
                if (index++ == 1) return oggPacket(packet.toByteArray())
            }
        }
        return null
    }

    private fun oggPacket(packet: ByteArray): String? {
        fun starts(text: String, at: Int = 0) = packet.size > at + text.length && String(packet, at, text.length, Charsets.ISO_8859_1) == text
        val skip = when {
            starts("vorbis", 1) -> 7
            starts("OpusTags") -> 8
            // Ogg 里装 FLAC：前面是 FLAC 的块头
            packet.isNotEmpty() && packet[0].toInt() and 0x7F == 4 -> 4
            else -> 0
        }
        return vorbisComments(packet.copyOfRange(skip.coerceAtMost(packet.size), packet.size))
    }

    private fun flac(input: InputStream, magic: Long = 4L): String? {
        input.skipFully(magic)
        while (true) {
            val header = input.readNBytesCompat(4)
            if (header.size < 4) return null
            val last = header[0].toInt() and 0x80 != 0
            val type = header[0].toInt() and 0x7F
            val length = ((header[1].toInt() and 0xFF) shl 16) or ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
            if (type == 4) return vorbisComments(input.readNBytesCompat(length))
            input.skipFully(length.toLong())
            if (last) return null
        }
    }

    private fun vorbisComments(block: ByteArray): String? {
        val buffer = ByteBuffer.wrap(block).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        if (buffer.remaining() < 8) return null
        val vendor = buffer.int
        if (vendor < 0 || vendor > buffer.remaining()) return null
        buffer.position(buffer.position() + vendor)
        val count = buffer.int
        val found = HashMap<String, String>()
        repeat(count.coerceAtMost(10_000)) {
            if (buffer.remaining() < 4) return@repeat
            val length = buffer.int
            if (length < 0 || length > buffer.remaining()) return@repeat
            val text = String(block, buffer.position(), length, Charsets.UTF_8)
            buffer.position(buffer.position() + length)
            val key = text.substringBefore('=').uppercase()
            if (key in LYRIC_KEYS) found[key] = text.substringAfter('=')
        }
        return richest(LYRIC_KEYS.mapNotNull(found::get))
    }

    private fun vorbisScan(input: InputStream): String? {
        val data = input.readNBytesCompat(2 * 1024 * 1024)
        val text = String(data, Charsets.ISO_8859_1)
        for (key in LYRIC_KEYS) {
            var index = text.indexOf("$key=", ignoreCase = true)
            while (index >= 4) {
                val length = ByteBuffer.wrap(data, index - 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                if (length > key.length && index + length <= data.size) {
                    return String(data, index + key.length + 1, length - key.length - 1, Charsets.UTF_8)
                }
                index = text.indexOf("$key=", index + 1, ignoreCase = true)
            }
        }
        return null
    }

    private val LYRIC_KEYS = listOf("SYNCEDLYRICS", "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS")

    private fun mp4(length: Long, readAt: (ByteBuffer, Long) -> Int): String? {
        val path = listOf("moov", "udta", "meta", "ilst", "©lyr", "data")
        return mp4Find(readAt, 0, length, path, 0)
    }

    private fun mp4Find(readAt: (ByteBuffer, Long) -> Int, start: Long, end: Long, path: List<String>, depth: Int): String? {
        var pos = start
        val header = ByteBuffer.allocate(16)
        while (pos + 8 <= end) {
            header.clear().limit(8)
            if (readAt(header, pos) < 8) return null
            header.flip()
            var size = header.int.toLong() and 0xFFFFFFFFL
            val type = String(ByteArray(4).also { header.get(it) }, Charsets.ISO_8859_1)
            var headerSize = 8L
            if (size == 1L) {
                header.clear().limit(8)
                readAt(header, pos + 8)
                header.flip()
                size = header.long
                headerSize = 16
            } else if (size == 0L) size = end - pos
            if (size < headerSize) return null
            if (type == path[depth]) {
                var childStart = pos + headerSize
                if (type == "meta") childStart += 4
                if (depth == path.lastIndex) {
                    val length = (size - headerSize - 8).toInt()
                    if (length <= 0 || length > MAX_TAG) return null
                    val text = ByteBuffer.allocate(length)
                    readAt(text, childStart + 8)
                    return String(text.array(), Charsets.UTF_8)
                }
                return mp4Find(readAt, childStart, pos + size, path, depth + 1)
            }
            pos += size
        }
        return null
    }

    private fun InputStream.readNBytesCompat(count: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(count, 64 * 1024))
        val buffer = ByteArray(64 * 1024)
        var remaining = count
        while (remaining > 0) {
            val read = read(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun InputStream.skipFully(count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = skip(remaining)
            if (skipped <= 0) {
                if (read() < 0) return
                remaining--
            } else remaining -= skipped
        }
    }
}
