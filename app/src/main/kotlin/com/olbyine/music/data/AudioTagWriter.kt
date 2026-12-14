package com.olbyine.music.data

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class AudioTags(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val trackNumber: Int,
    val year: Int,
    val cover: ByteArray?,
)

internal object AudioTagWriter {
    fun supports(extension: String): Boolean = extension == "mp3" || extension == "flac"

    fun write(target: File, extension: String, tags: AudioTags): Boolean = runCatching {
        when (extension) {
            "mp3" -> writeMp3(target, tags)
            "flac" -> writeFlac(target, tags)
            else -> false
        }
    }.getOrDefault(false)

    fun detectExtension(file: File, fallback: String): String = runCatching {
        RandomAccessFile(file, "r").use { input ->
            val head = ByteArray(12)
            if (input.read(head) < 8) return@runCatching fallback
            if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
                input.seek(10L + synchsafeSize(head, 6))
                val inner = ByteArray(4)
                if (input.read(inner) == 4 &&
                    inner[0] == 'f'.code.toByte() && inner[1] == 'L'.code.toByte() &&
                    inner[2] == 'a'.code.toByte() && inner[3] == 'C'.code.toByte()
                ) return@runCatching "flac"
                return@runCatching "mp3"
            }
            when {
                head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
                    head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte() -> "flac"
                head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                    head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() -> "m4a"
                head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
                    head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() -> "wav"
                (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0 -> "mp3"
                else -> fallback
            }
        }
    }.getOrDefault(fallback)

    fun coverSize(target: File, extension: String): Int = runCatching {
        when (extension) {
            "mp3" -> mp3CoverBytes(target)
            "flac" -> flacCoverBytes(target)
            else -> 0
        }
    }.getOrDefault(0)

    fun tagPresent(target: File, extension: String): Boolean = runCatching {
        when (extension) {
            "mp3" -> mp3FrameSize(target, "TIT2") > 0
            "flac" -> flacBlockSize(target, 4) > 0
            else -> false
        }
    }.getOrDefault(false)

    private fun synchsafeSize(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)

    private fun plainSize(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun mp3CoverBytes(target: File): Int = runCatching {
        RandomAccessFile(target, "r").use { input ->
            val header = ByteArray(10)
            if (input.read(header) != 10) return@runCatching 0
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return@runCatching 0
            val version = header[3].toInt() and 0xFF
            val end = 10L + synchsafeSize(header, 6)
            var position = 10L
            while (position + 10 <= end) {
                input.seek(position)
                val frame = ByteArray(10)
                if (input.read(frame) != 10) return@runCatching 0
                if (frame[0] == 0.toByte() && frame[1] == 0.toByte() && frame[2] == 0.toByte() && frame[3] == 0.toByte()) return@runCatching 0
                val id = String(frame, 0, 4, Charsets.ISO_8859_1)
                val size = if (version >= 4) synchsafeSize(frame, 4) else plainSize(frame, 4)
                if (id == "APIC") {
                    if (size <= 0) return@runCatching 0
                    val payload = ByteArray(size)
                    if (input.read(payload) != size) return@runCatching 0
                    return@runCatching apicDataSize(payload)
                }
                if (size <= 0) return@runCatching 0
                position += 10L + size
            }
            return@runCatching 0
        }
    }.getOrDefault(0)

    private fun apicDataSize(payload: ByteArray): Int {
        if (payload.size < 3) return 0
        val encoding = payload[0].toInt() and 0xFF
        var index = 1
        while (index < payload.size && payload[index] != 0.toByte()) index++
        index++
        index++
        if (encoding == 1 || encoding == 2) {
            while (index + 1 < payload.size && !(payload[index] == 0.toByte() && payload[index + 1] == 0.toByte())) index++
            index += 2
        } else {
            while (index < payload.size && payload[index] != 0.toByte()) index++
            index++
        }
        return (payload.size - index).coerceAtLeast(0)
    }

    private fun flacCoverBytes(target: File): Int = runCatching {
        RandomAccessFile(target, "r").use { input ->
            val magic = ByteArray(4)
            if (input.read(magic) != 4) return@runCatching 0
            if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
                magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
            ) return@runCatching 0
            var last = false
            while (!last) {
                val head = ByteArray(4)
                if (input.read(head) != 4) return@runCatching 0
                last = (head[0].toInt() and 0x80) != 0
                val type = head[0].toInt() and 0x7F
                val length = ((head[1].toInt() and 0xFF) shl 16) or
                    ((head[2].toInt() and 0xFF) shl 8) or
                    (head[3].toInt() and 0xFF)
                if (type == 6) {
                    val block = ByteArray(length)
                    if (input.read(block) != length) return@runCatching 0
                    return@runCatching flacPictureDataSize(block)
                }
                input.seek(input.filePointer + length)
            }
            return@runCatching 0
        }
    }.getOrDefault(0)

    private fun flacPictureDataSize(block: ByteArray): Int {
        if (block.size < 8) return 0
        val mimeLength = plainSize(block, 4).coerceAtLeast(0)
        var index = 8 + mimeLength
        if (index + 4 > block.size) return 0
        index += 4
        index += 16
        if (index + 4 > block.size) return 0
        return plainSize(block, index)
    }

    private fun mp3FrameSize(target: File, wanted: String): Int = runCatching {
        RandomAccessFile(target, "r").use { input ->
            val header = ByteArray(10)
            if (input.read(header) != 10) return@runCatching 0
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return@runCatching 0
            val version = header[3].toInt() and 0xFF
            val end = 10L + synchsafeSize(header, 6)
            var position = 10L
            while (position + 10 <= end) {
                input.seek(position)
                val frame = ByteArray(10)
                if (input.read(frame) != 10) return@runCatching 0
                if (frame[0] == 0.toByte() && frame[1] == 0.toByte() && frame[2] == 0.toByte() && frame[3] == 0.toByte()) return@runCatching 0
                val id = String(frame, 0, 4, Charsets.ISO_8859_1)
                val size = if (version >= 4) synchsafeSize(frame, 4) else plainSize(frame, 4)
                if (id == wanted) return@runCatching size
                if (size <= 0) return@runCatching 0
                position += 10L + size
            }
            return@runCatching 0
        }
    }.getOrDefault(0)

    private fun flacBlockSize(target: File, wanted: Int): Int = runCatching {
        RandomAccessFile(target, "r").use { input ->
            val magic = ByteArray(4)
            if (input.read(magic) != 4) return@runCatching 0
            if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
                magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
            ) return@runCatching 0
            var last = false
            while (!last) {
                val head = ByteArray(4)
                if (input.read(head) != 4) return@runCatching 0
                last = (head[0].toInt() and 0x80) != 0
                val type = head[0].toInt() and 0x7F
                val length = ((head[1].toInt() and 0xFF) shl 16) or
                    ((head[2].toInt() and 0xFF) shl 8) or
                    (head[3].toInt() and 0xFF)
                if (type == wanted) return@runCatching length
                input.seek(input.filePointer + length)
            }
            return@runCatching 0
        }
    }.getOrDefault(0)

    private fun writeMp3(target: File, tags: AudioTags): Boolean {
        val id3 = buildId3(tags)
        val existing = existingId3Size(target)
        val temp = File(target.parentFile, target.name + ".tag")
        RandomAccessFile(target, "r").use { input ->
            if (existing > 0) input.seek(existing.toLong())
            RandomAccessFile(temp, "rw").use { output ->
                output.write(id3)
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
        return replace(temp, target)
    }

    private fun existingId3Size(target: File): Int = runCatching {
        RandomAccessFile(target, "r").use { file ->
            val header = ByteArray(10)
            if (file.read(header) != 10) return 0
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return 0
            val size = ((header[6].toInt() and 0x7F) shl 21) or
                ((header[7].toInt() and 0x7F) shl 14) or
                ((header[8].toInt() and 0x7F) shl 7) or
                (header[9].toInt() and 0x7F)
            val footer = if ((header[5].toInt() and 0x10) != 0) 10 else 0
            10 + size + footer
        }
    }.getOrDefault(0)

    private fun buildId3(tags: AudioTags): ByteArray {
        val frames = ArrayList<ByteArray>()
        frames += textFrame("TIT2", tags.title)
        frames += textFrame("TPE1", tags.artist)
        frames += textFrame("TALB", tags.album)
        frames += textFrame("TPE2", tags.albumArtist.ifBlank { tags.artist })
        if (tags.trackNumber > 0) frames += textFrame("TRCK", tags.trackNumber.toString())
        if (tags.year > 0) frames += textFrame("TDRC", tags.year.toString())
        frames += textFrame("TLAN", "chi")
        tags.cover?.let { frames += apicFrame(it) }
        val body = frames.fold(ByteArray(0)) { acc, frame -> acc + frame }
        val header = ByteArray(10)
        header[0] = 'I'.code.toByte()
        header[1] = 'D'.code.toByte()
        header[2] = '3'.code.toByte()
        header[3] = 3
        header[4] = 0
        header[5] = 0
        val size = body.size
        header[6] = ((size shr 21) and 0x7F).toByte()
        header[7] = ((size shr 14) and 0x7F).toByte()
        header[8] = ((size shr 7) and 0x7F).toByte()
        header[9] = (size and 0x7F).toByte()
        return header + body
    }

    private fun textFrame(id: String, value: String): ByteArray {
        if (value.isBlank()) return ByteArray(0)
        val text = byteArrayOf(0x01) + byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            value.toByteArray(Charsets.UTF_16LE)
        val header = ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN)
        header.put(id.toByteArray(Charsets.US_ASCII))
        header.putInt(text.size)
        header.put(byteArrayOf(0, 0))
        return header.array() + text
    }

    private fun apicFrame(cover: ByteArray): ByteArray {
        val mime = if (isPng(cover)) "image/png" else "image/jpeg"
        val payload = ByteArray(1 + mime.length + 1 + 1 + 1 + cover.size)
        var at = 0
        payload[at++] = 0x00
        mime.toByteArray(Charsets.ISO_8859_1).copyInto(payload, at)
        at += mime.length
        payload[at++] = 0x00
        payload[at++] = 0x03
        payload[at++] = 0x00
        cover.copyInto(payload, at)
        val header = ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN)
        header.put("APIC".toByteArray(Charsets.US_ASCII))
        header.putInt(payload.size)
        header.put(byteArrayOf(0, 0))
        return header.array() + payload
    }

    private fun isPng(bytes: ByteArray): Boolean = bytes.size > 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte()

    private fun writeFlac(target: File, tags: AudioTags): Boolean {
        var copied = false
        val temp = File(target.parentFile, target.name + ".tag")
        RandomAccessFile(target, "r").use { input ->
            val magic = ByteArray(4)
            if (input.read(magic) != 4) return false
            if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() || magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()) return false
            val blocks = ArrayList<Pair<Int, ByteArray>>()
            var last = false
            while (!last) {
                val head = ByteArray(4)
                if (input.read(head) != 4) break
                last = (head[0].toInt() and 0x80) != 0
                val type = head[0].toInt() and 0x7F
                val length = ((head[1].toInt() and 0xFF) shl 16) or
                    ((head[2].toInt() and 0xFF) shl 8) or
                    (head[3].toInt() and 0xFF)
                val data = ByteArray(length)
                if (input.read(data) != length) return false
                if (type == 4 || type == 6) continue
                blocks += type to data
            }
            val audioStart = input.filePointer
            blocks += 4 to vorbisComment(tags)
            tags.cover?.let { blocks += 6 to pictureBlock(it) }
            RandomAccessFile(temp, "rw").use { output ->
                output.write(magic)
                blocks.forEachIndexed { index, (type, data) ->
                    val head = ByteArray(4)
                    head[0] = (type or if (index == blocks.lastIndex) 0x80 else 0).toByte()
                    head[1] = ((data.size shr 16) and 0xFF).toByte()
                    head[2] = ((data.size shr 8) and 0xFF).toByte()
                    head[3] = (data.size and 0xFF).toByte()
                    output.write(head)
                    output.write(data)
                }
                input.seek(audioStart)
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                copied = true
            }
        }
        return copied && replace(temp, target)
    }

    private fun vorbisComment(tags: AudioTags): ByteArray {
        val vendor = "Olbyine".toByteArray(Charsets.UTF_8)
        val fields = ArrayList<String>()
        if (tags.title.isNotBlank()) fields += "TITLE=${tags.title}"
        if (tags.artist.isNotBlank()) fields += "ARTIST=${tags.artist}"
        if (tags.album.isNotBlank()) fields += "ALBUM=${tags.album}"
        val albumArtist = tags.albumArtist.ifBlank { tags.artist }
        if (albumArtist.isNotBlank()) fields += "ALBUMARTIST=$albumArtist"
        if (tags.trackNumber > 0) fields += "TRACKNUMBER=${tags.trackNumber}"
        if (tags.year > 0) fields += "DATE=${tags.year}"
        val buffer = ByteBuffer.allocate(4 + vendor.size + 4 + fields.sumOf { 4 + it.toByteArray(Charsets.UTF_8).size })
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(vendor.size)
        buffer.put(vendor)
        buffer.putInt(fields.size)
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            buffer.putInt(bytes.size)
            buffer.put(bytes)
        }
        return buffer.array()
    }

    private fun pictureBlock(cover: ByteArray): ByteArray {
        val mime = (if (isPng(cover)) "image/png" else "image/jpeg").toByteArray(Charsets.US_ASCII)
        val buffer = ByteBuffer.allocate(4 + 4 + mime.size + 4 + 16 + 4 + cover.size)
        buffer.order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(3)
        buffer.putInt(mime.size)
        buffer.put(mime)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(0)
        buffer.putInt(cover.size)
        buffer.put(cover)
        return buffer.array()
    }

    private fun replace(temp: File, target: File): Boolean {
        val backup = File(target.parentFile, target.name + ".bak")
        if (!target.renameTo(backup)) return false
        return if (temp.renameTo(target)) {
            backup.delete()
            true
        } else {
            backup.renameTo(target)
            false
        }
    }
}

internal data class FlacTags(
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val track: Int,
    val year: Int,
    val durationMs: Long,
    val cover: ByteArray?,
)

internal fun readFlacTags(input: java.io.InputStream): FlacTags? = runCatching {
    val magic = ByteArray(4)
    if (input.read(magic) != 4) return@runCatching null
    if (magic[0] != 'f'.code.toByte() || magic[1] != 'L'.code.toByte() ||
        magic[2] != 'a'.code.toByte() || magic[3] != 'C'.code.toByte()
    ) return@runCatching null
    var duration = 0L
    var title: String? = null
    var artist: String? = null
    var album: String? = null
    var albumArtist: String? = null
    var track = 0
    var year = 0
    var cover: ByteArray? = null
    var last = false
    var guard = 0
    while (!last && guard++ < 64) {
        val head = ByteArray(4)
        if (input.read(head) != 4) break
        last = (head[0].toInt() and 0x80) != 0
        val type = head[0].toInt() and 0x7F
        val length = ((head[1].toInt() and 0xFF) shl 16) or
            ((head[2].toInt() and 0xFF) shl 8) or
            (head[3].toInt() and 0xFF)
        val data = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(data, read, length - read)
            if (count <= 0) break
            read += count
        }
        if (read < length) break
        when (type) {
            0 -> duration = streamInfoDuration(data)
            4 -> {
                val fields = parseVorbisComments(data)
                title = fields["TITLE"] ?: title
                artist = fields["ARTIST"] ?: artist
                album = fields["ALBUM"] ?: album
                albumArtist = fields["ALBUMARTIST"] ?: albumArtist
                track = fields["TRACKNUMBER"]?.takeWhile(Char::isDigit)?.toIntOrNull() ?: track
                year = fields["DATE"]?.take(4)?.toIntOrNull() ?: fields["YEAR"]?.take(4)?.toIntOrNull() ?: year
            }
            6 -> cover = parsePicture(data)
        }
    }
    FlacTags(title, artist, album, albumArtist, track, year, duration, cover)
}.getOrNull()

private fun streamInfoDuration(data: ByteArray): Long {
    if (data.size < 18) return 0L
    val sampleRate = ((data[10].toInt() and 0xFF) shl 12) or
        ((data[11].toInt() and 0xFF) shl 4) or
        ((data[12].toInt() and 0xF0) shr 4)
    val totalSamples = ((data[13].toLong() and 0x0F) shl 32) or
        ((data[14].toLong() and 0xFF) shl 24) or
        ((data[15].toLong() and 0xFF) shl 16) or
        ((data[16].toLong() and 0xFF) shl 8) or
        (data[17].toLong() and 0xFF)
    if (sampleRate <= 0 || totalSamples <= 0L) return 0L
    return totalSamples * 1000L / sampleRate
}

private fun parseVorbisComments(data: ByteArray): Map<String, String> {
    val result = HashMap<String, String>()
    if (data.size < 8) return result
    fun intAt(offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    var offset = 0
    val vendorLength = intAt(offset)
    offset += 4 + vendorLength
    if (offset + 4 > data.size) return result
    val count = intAt(offset)
    offset += 4
    var index = 0
    while (index < count && offset + 4 <= data.size) {
        val length = intAt(offset)
        offset += 4
        if (length < 0 || offset + length > data.size) break
        val entry = String(data, offset, length, Charsets.UTF_8)
        offset += length
        val split = entry.indexOf('=')
        if (split > 0) {
            val key = entry.substring(0, split).uppercase(java.util.Locale.ROOT)
            if (key !in result) result[key] = entry.substring(split + 1)
        }
        index++
    }
    return result
}

private fun parsePicture(data: ByteArray): ByteArray? {
    if (data.size < 32) return null
    fun intAt(offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    var offset = 4
    val mimeLength = intAt(offset)
    offset += 4 + mimeLength
    if (offset + 4 > data.size) return null
    val descriptionLength = intAt(offset)
    offset += 4 + descriptionLength + 16
    if (offset + 4 > data.size) return null
    val pictureLength = intAt(offset)
    offset += 4
    if (pictureLength <= 0 || offset + pictureLength > data.size) return null
    return data.copyOfRange(offset, offset + pictureLength)
}
