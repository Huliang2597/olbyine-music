package com.olbyine.music.data

/**
 * 直接读 RIFF / RF64 的 fmt 和 data 块算时长。
 * 系统的 MediaMetadataRetriever 在不少机型上读不了 32 位浮点等 WAV，时长会变成 0。
 */
internal data class WavFormat(
    val formatTag: Int,
    val channels: Int,
    val sampleRate: Int,
    val bitsPerSample: Int,
    val blockAlign: Int,
    val dataBytes: Long,
) {
    val durationMs: Long
        get() = if (sampleRate <= 0 || blockAlign <= 0) 0L else dataBytes / blockAlign * 1000L / sampleRate

    val bitrate: Int
        get() = (sampleRate.toLong() * blockAlign * 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    companion object {
        /** [read] 按 (位置, 字节数) 读文件，[length] 是文件总长 */
        fun read(length: Long, read: (Long, Int) -> ByteArray): WavFormat? {
            if (length < 12) return null
            val head = read(0, 12)
            if (head.size < 12) return null
            val riff = head.ascii(0)
            if ((riff != "RIFF" && riff != "RF64" && riff != "BW64") || head.ascii(8) != "WAVE") return null
            var pos = 12L
            var ds64Data = -1L
            var fmt: ByteArray? = null
            var chunks = 0
            while (pos + 8 <= length && chunks++ < 512) {
                val header = read(pos, 8)
                if (header.size < 8) break
                val id = header.ascii(0)
                val size = header.u32(4)
                val body = pos + 8
                when (id) {
                    "ds64" -> read(body, 28).takeIf { it.size >= 16 }?.let { ds64Data = it.u64(8) }
                    "fmt " -> fmt = read(body, minOf(size, 40L).toInt())
                    "data" -> {
                        val f = fmt ?: return null
                        if (f.size < 16) return null
                        val remain = (length - body).coerceAtLeast(0L)
                        val declared = when {
                            size == 0xFFFFFFFFL && ds64Data >= 0 -> ds64Data
                            size == 0xFFFFFFFFL || size == 0L -> remain
                            else -> size
                        }
                        val bits = f.u16(14)
                        val channels = f.u16(2)
                        val align = f.u16(12).takeIf { it > 0 } ?: (channels * ((bits + 7) / 8))
                        return WavFormat(
                            formatTag = f.u16(0),
                            channels = channels,
                            sampleRate = f.u32(4).toInt(),
                            bitsPerSample = bits,
                            blockAlign = align,
                            // 录音软件中途断掉时 data 长度会写大，按文件实际剩余算
                            dataBytes = declared.coerceAtMost(remain),
                        )
                    }
                }
                val step = if (id == "data") return null else size + (size and 1L)
                if (step < 0) break
                pos = body + step
            }
            return null
        }

        private fun ByteArray.ascii(at: Int) = String(this, at, 4, Charsets.ISO_8859_1)
        private fun ByteArray.u16(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
        private fun ByteArray.u32(at: Int): Long =
            (this[at].toLong() and 0xFF) or ((this[at + 1].toLong() and 0xFF) shl 8) or
                ((this[at + 2].toLong() and 0xFF) shl 16) or ((this[at + 3].toLong() and 0xFF) shl 24)
        private fun ByteArray.u64(at: Int): Long = u32(at) or (u32(at + 4) shl 32)
    }
}
