package com.olbyine.music.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

object NcmDecoder {
    data class Result(
        val title: String,
        val artist: String,
        val album: String,
        val albumArtist: String,
        val trackNumber: Int,
        val year: Int,
        val cover: ByteArray?,
        val format: String,
        val bytes: Long,
    )

    private val CORE_KEY = byteArrayOf(
        0x68, 0x7A, 0x48, 0x52, 0x41, 0x6D, 0x73, 0x6F, 0x35, 0x6B, 0x49, 0x6E, 0x62, 0x61, 0x78, 0x57,
    )
    private val META_KEY = byteArrayOf(
        0x23, 0x31, 0x34, 0x6C, 0x6A, 0x6B, 0x5F, 0x21, 0x5C, 0x5D, 0x26, 0x30, 0x55, 0x3C, 0x27, 0x28,
    )
    private const val MAGIC = "CTENFDAM"
    private const val CHUNK = 64 * 1024

    fun isNcm(name: String): Boolean = name.endsWith(".ncm", ignoreCase = true)

    fun decode(input: InputStream, output: OutputStream): Result {
        val magic = ByteArray(8)
        readFully(input, magic)
        require(String(magic, Charsets.ISO_8859_1) == MAGIC) { "不是 NCM 文件" }
        skipFully(input, 2)

        val keyLength = readInt(input)
        require(keyLength in 16..(1024 * 1024)) { "NCM 密钥区异常" }
        val keyRaw = ByteArray(keyLength)
        readFully(input, keyRaw)
        for (i in keyRaw.indices) keyRaw[i] = (keyRaw[i].toInt() xor 0x64).toByte()
        val keyText = aesDecrypt(keyRaw, CORE_KEY)
        require(keyText.size > 17) { "NCM 密钥无效" }
        val rc4Key = keyText.copyOfRange(17, keyText.size)

        var title = ""
        var artist = ""
        var album = ""
        var albumArtist = ""
        var trackNumber = 0
        var year = 0
        val metaLength = readInt(input)
        if (metaLength > 0) {
            val metaRaw = ByteArray(metaLength)
            readFully(input, metaRaw)
            for (i in metaRaw.indices) metaRaw[i] = (metaRaw[i].toInt() xor 0x63).toByte()
            val encoded = String(metaRaw, 22, metaRaw.size - 22, Charsets.ISO_8859_1)
            runCatching {
                val decoded = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                val plain = String(aesDecrypt(decoded, META_KEY), Charsets.UTF_8)
                val json = JSONObject(plain.substring(6))
                title = json.optString("musicName")
                album = json.optString("album")
                artist = artistNames(json.optJSONArray("artist"))
                albumArtist = json.optString("albumArtist").ifBlank { artist }
                trackNumber = json.optInt("trackNumber", json.optInt("track", 0))
                year = json.optInt("year", json.optInt("releaseYear", 0))
            }
        }

        skipFully(input, 5)
        val coverFrameLength = readInt(input)
        val coverLength = readInt(input)
        var cover: ByteArray? = null
        if (coverLength in 1..(8 * 1024 * 1024)) {
            val bytes = ByteArray(coverLength)
            readFully(input, bytes)
            cover = bytes
        } else if (coverLength > 0) {
            skipFully(input, coverLength.toLong())
        }
        val remaining = (coverFrameLength - coverLength).toLong()
        if (remaining > 0) skipFully(input, remaining)

        val box = buildKeyBox(rc4Key)
        val buffer = ByteArray(CHUNK)
        var written = 0L
        var index = 0
        var format = ""
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            for (i in 0 until read) {
                val j = (index + i + 1) and 0xFF
                buffer[i] = (buffer[i].toInt() xor box[(box[j] + box[(box[j] + j) and 0xFF]) and 0xFF].toInt()).toByte()
            }
            if (format.isEmpty() && read >= 4) {
                format = when {
                    buffer[0].toInt() == 0x49 && buffer[1].toInt() == 0x44 && buffer[2].toInt() == 0x33 -> "mp3"
                    buffer[0].toInt() == 0x66 && buffer[1].toInt() == 0x4C && buffer[2].toInt() == 0x61 && buffer[3].toInt() == 0x43 -> "flac"
                    else -> "flac"
                }
            }
            output.write(buffer, 0, read)
            written += read
            index = (index + read) and 0xFF
        }
        output.flush()
        return Result(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            year = year,
            cover = cover,
            format = format.ifBlank { "flac" },
            bytes = written,
        )
    }

    private fun artistNames(array: JSONArray?): String {
        if (array == null) return ""
        val names = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            when (item) {
                is JSONArray -> item.optString(0).takeIf { it.isNotBlank() }?.let(names::add)
                is String -> item.takeIf { it.isNotBlank() }?.let(names::add)
                is JSONObject -> item.optString("name").takeIf { it.isNotBlank() }?.let(names::add)
            }
        }
        return names.joinToString(", ")
    }

    private fun buildKeyBox(key: ByteArray): IntArray {
        val box = IntArray(256) { it }
        var last = 0
        var offset = 0
        for (i in 0 until 256) {
            val swap = box[i]
            val c = (swap + last + (key[offset].toInt() and 0xFF)) and 0xFF
            offset += 1
            if (offset >= key.size) offset = 0
            box[i] = box[c]
            box[c] = swap
            last = c
        }
        return box
    }

    private fun aesDecrypt(data: ByteArray, key: ByteArray): ByteArray {
        val usable = data.size - (data.size % 16)
        if (usable <= 0) return ByteArray(0)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        val plain = cipher.doFinal(data, 0, usable)
        if (plain.isEmpty()) return plain
        val pad = plain.last().toInt() and 0xFF
        val cut = if (pad in 1..16 && pad <= plain.size) plain.size - pad else plain.size
        return plain.copyOf(cut)
    }

    private fun readInt(input: InputStream): Int {
        val bytes = ByteArray(4)
        readFully(input, bytes)
        return (bytes[0].toInt() and 0xFF) or
            ((bytes[1].toInt() and 0xFF) shl 8) or
            ((bytes[2].toInt() and 0xFF) shl 16) or
            ((bytes[3].toInt() and 0xFF) shl 24)
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var read = 0
        while (read < target.size) {
            val count = input.read(target, read, target.size - read)
            require(count > 0) { "NCM 文件不完整" }
            read += count
        }
    }

    private fun skipFully(input: InputStream, count: Long) {
        var left = count
        val scratch = ByteArray(8 * 1024)
        while (left > 0) {
            val read = input.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
            require(read > 0) { "NCM 文件不完整" }
            left -= read
        }
    }
}
