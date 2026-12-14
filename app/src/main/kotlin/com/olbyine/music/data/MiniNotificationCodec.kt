package com.olbyine.music.data

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DataFormatException
import java.util.zip.Inflater

internal object MiniNotificationCodec {
    const val MAX_FRAME = 1024 * 1024

    data class Packet(val service: Int, val command: Int, val status: Int, val body: ByteArray)
    data class Embedded(val deliveryId: Long, val id: ByteArray, val header: ByteArray, val packet: Packet)

    fun varint(value: Int): ByteArray {
        require(value in 0..MAX_FRAME) { "通知数据长度无效" }
        var remaining = value
        val bytes = ByteArrayOutputStream(4)
        do {
            val next = remaining and 127
            remaining = remaining ushr 7
            bytes.write(next or if (remaining != 0) 128 else 0)
        } while (remaining != 0)
        return bytes.toByteArray()
    }

    private fun readVarint(bytes: ByteArray, start: Int = 0): Pair<Int, Int>? {
        var value = 0
        for (i in 0 until 4) {
            if (start + i >= bytes.size) return null
            val byte = bytes[start + i].toInt() and 255
            value += (byte and 127) shl (7 * i)
            require(value <= MAX_FRAME) { "通知数据过大" }
            if (byte and 128 == 0) return value to start + i + 1
        }
        throw IllegalArgumentException("通知数据长度无效")
    }

    fun properties(fields: Map<Int, Any>): ByteArray {
        val result = ByteArrayOutputStream()
        result.write(varint(fields.size))
        for ((key, value) in fields.toSortedMap()) {
            val bytes = if (value is ByteArray) value else value.toString().toByteArray(Charsets.UTF_8)
            result.write(varint(key))
            result.write(varint(bytes.size))
            result.write(bytes)
        }
        require(result.size() <= MAX_FRAME) { "通知数据过大" }
        return result.toByteArray()
    }

    fun readProperties(bytes: ByteArray): Map<Int, String> {
        require(bytes.size <= MAX_FRAME) { "通知数据过大" }
        var position = 0
        fun number(): Int {
            val result = requireNotNull(readVarint(bytes, position)) { "通知字段不完整" }
            position = result.second
            return result.first
        }
        val count = number()
        require(count <= 256) { "通知字段过多" }
        val result = LinkedHashMap<Int, String>()
        repeat(count) {
            val key = number()
            val length = number()
            require(length <= bytes.size - position && key !in result) { "通知字段无效" }
            result[key] = String(bytes, position, length, Charsets.UTF_8)
            position += length
        }
        require(position == bytes.size) { "通知字段长度不符" }
        return result
    }

    fun frame(service: Int, command: Int, serial: Int, body: ByteArray = ByteArray(0)): ByteArray {
        require(service in 0..255 && command in 0..255 && serial in 0..65535) { "通知帧无效" }
        require(body.size <= MAX_FRAME - 5) { "通知数据过大" }
        return varint(5 + body.size) + byteArrayOf(service.toByte(), command.toByte(), serial.toByte(), (serial ushr 8).toByte(), 0) + body
    }

    fun packet(bytes: ByteArray): Packet {
        require(bytes.size in 5..MAX_FRAME) { "通知帧不完整" }
        val flags = bytes[4].toInt() and 255
        val offset = if (flags and 2 != 0) 7 else 5
        require(bytes.size >= offset) { "通知帧不完整" }
        var body = bytes.copyOfRange(offset, bytes.size)
        if (flags and 1 != 0) {
            require(body.size >= 4) { "通知压缩帧无效" }
            val expected = ByteBuffer.wrap(body, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
            require(expected <= MAX_FRAME) { "通知数据过大" }
            val inflater = Inflater()
            try {
                inflater.setInput(body, 4, body.size - 4)
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (!inflater.finished()) {
                    val count = inflater.inflate(buffer)
                    require(output.size() + count <= MAX_FRAME) { "通知数据过大" }
                    output.write(buffer, 0, count)
                    require(count != 0 || inflater.finished()) { "通知压缩帧无效" }
                }
                body = output.toByteArray()
                require(body.size.toLong() == expected) { "通知压缩长度不符" }
            } catch (error: DataFormatException) {
                throw IllegalArgumentException("通知压缩帧无效", error)
            } finally {
                inflater.end()
            }
        }
        val status = if (flags and 2 != 0) (bytes[5].toInt() and 255) or ((bytes[6].toInt() and 255) shl 8) else 200
        return Packet(bytes[0].toInt() and 255, bytes[1].toInt() and 255, status, body)
    }

    fun embedded(bytes: ByteArray, serial: Int = 1): Embedded {
        require(bytes.size in 9..MAX_FRAME) { "通知包装不完整" }
        val length = requireNotNull(readVarint(bytes, 8)) { "通知包装不完整" }
        val inner = bytes.copyOfRange(length.second, bytes.size)
        val parsed = packet(inner)
        val header = bytes.copyOfRange(8, length.second + if (inner[4].toInt() and 2 != 0) 7 else 5)
        val serialOffset = length.second - 8 + 2
        header[serialOffset] = serial.toByte()
        header[serialOffset + 1] = (serial ushr 8).toByte()
        val id = bytes.copyOfRange(0, 8)
        return Embedded(ByteBuffer.wrap(id).order(ByteOrder.LITTLE_ENDIAN).long, id, header, parsed)
    }

    class FrameReader {
        private var pending = ByteArray(0)

        fun push(bytes: ByteArray): List<ByteArray> {
            require(bytes.size <= MAX_FRAME + 4 - pending.size) { "通知数据过大" }
            pending += bytes
            val result = ArrayList<ByteArray>()
            var position = 0
            while (position < pending.size) {
                val length = readVarint(pending, position) ?: break
                require(length.first >= 5) { "通知帧无效" }
                if (pending.size - length.second < length.first) break
                result += pending.copyOfRange(length.second, length.second + length.first)
                position = length.second + length.first
            }
            if (position > 0) pending = pending.copyOfRange(position, pending.size)
            return result
        }
    }

    class StreamCipher(key: ByteArray) {
        private val state = IntArray(256) { it }
        private var i = 0
        private var j = 0

        init {
            require(key.isNotEmpty()) { "通知密钥无效" }
            var index = 0
            for (position in state.indices) {
                index = (index + state[position] + (key[position % key.size].toInt() and 255)) and 255
                val previous = state[position]
                state[position] = state[index]
                state[index] = previous
            }
        }

        fun transform(bytes: ByteArray): ByteArray = ByteArray(bytes.size) { position ->
            i = (i + 1) and 255
            j = (j + state[i]) and 255
            val previous = state[i]
            state[i] = state[j]
            state[j] = previous
            (bytes[position].toInt() xor state[(state[i] + state[j]) and 255]).toByte()
        }
    }
}
