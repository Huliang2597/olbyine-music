package com.olbyine.music.playback

/**
 * SACD ISO（Scarlet Book）解析：主目录、立体声 / 多声道区的曲目表与曲名，以及音频扇区里的帧。
 * 结构参照 sacd_ripper 的 scarletbook.h。优先用立体声区，没有时用多声道区并缩混成立体声。
 */
internal class SacdTrack(
    val number: Int,
    val title: String?,
    val performer: String?,
    val startLsn: Long,
    val lengthLsn: Long,
    val startUs: Long,
    val durationUs: Long,
)

internal class SacdDisc(
    val albumTitle: String?,
    val albumArtist: String?,
    val channels: Int,
    /** 0：DST 压缩；2 / 3：未压缩 DSD */
    val frameFormat: Int,
    val tracks: List<SacdTrack>,
) {
    val dst: Boolean get() = frameFormat == 0
    val startLsn: Long get() = tracks.first().startLsn
    val endLsn: Long get() = tracks.last().let { it.startLsn + it.lengthLsn }
    val durationUs: Long get() = tracks.last().let { it.startUs + it.durationUs }
    val roles: List<Speaker> get() = Downmix.defaultRoles(channels)
}

internal object SacdIso {
    const val SECTOR = 2048
    const val MASTER_TOC = 510L
    const val DSD_RATE = 2_822_400
    const val FRAMES_PER_SECOND = 75

    fun isMasterToc(sector: ByteArray, at: Int = 0): Boolean =
        sector.size >= at + 8 && String(sector, at, 8, Charsets.ISO_8859_1) == "SACDMTOC"

    /** [readSectors] 从第 lsn 扇区起读 count 个扇区 */
    fun parse(readSectors: (Long, Int) -> ByteArray): SacdDisc {
        val master = readSectors(MASTER_TOC, 1)
        if (!isMasterToc(master)) throw ApeException("不是 SACD 光盘镜像")
        val twoCh = be32(master, 64)
        val multiCh = be32(master, 72)
        var albumTitle: String? = null
        var albumArtist: String? = null
        runCatching {
            val text = readSectors(MASTER_TOC + 1, 1)
            if (String(text, 0, 8, Charsets.ISO_8859_1) == "SACDText") {
                albumTitle = cString(text, be16(text, 16))
                albumArtist = cString(text, be16(text, 18))
            }
        }
        val candidates = listOf(twoCh, multiCh).filter { it > 0 }
        var lastError: Throwable? = null
        for (start in candidates) {
            val disc = runCatching { parseArea(readSectors, start, albumTitle, albumArtist) }
                .onFailure { lastError = it }.getOrNull()
            if (disc != null && disc.tracks.isNotEmpty()) return disc
        }
        throw ApeException("SACD 镜像里没有可播放的音频区" + (lastError?.message?.let { "：$it" } ?: ""))
    }

    private fun parseArea(readSectors: (Long, Int) -> ByteArray, start: Long, albumTitle: String?, albumArtist: String?): SacdDisc {
        val head = readSectors(start, 1)
        val id = String(head, 0, 8, Charsets.ISO_8859_1)
        if (id != "TWOCHTOC" && id != "MULCHTOC") throw ApeException("SACD 区目录损坏")
        val size = be16(head, 10).coerceIn(1, 64)
        val sampleFrequency = head[20].toInt() and 0xFF
        if (sampleFrequency != 4) throw ApeException("不支持的 SACD 采样率")
        val frameFormat = head[21].toInt() and 0x0F
        val channels = head[32].toInt() and 0xFF
        if (channels !in 1..6) throw ApeException("SACD 声道数无效")
        val toc = readSectors(start, size)
        var trl1 = -1
        var trl2 = -1
        var ttxt = -1
        for (s in 1 until size) {
            when (String(toc, s * SECTOR, 8, Charsets.ISO_8859_1)) {
                "SACDTRL1" -> if (trl1 < 0) trl1 = s * SECTOR
                "SACDTRL2" -> if (trl2 < 0) trl2 = s * SECTOR
                "SACDTTxt" -> if (ttxt < 0) ttxt = s * SECTOR
            }
        }
        if (trl1 < 0 || trl2 < 0) throw ApeException("SACD 缺少曲目表")
        val tracks = ArrayList<SacdTrack>()
        for (i in 0 until 255) {
            val lsn = be32(toc, trl1 + 8 + i * 4)
            val length = be32(toc, trl1 + 8 + 255 * 4 + i * 4)
            if (length <= 0) break
            val startTc = trl2 + 8 + i * 4
            val lengthTc = trl2 + 8 + 255 * 4 + i * 4
            val startUs = timecodeUs(toc, startTc)
            val durationUs = timecodeUs(toc, lengthTc)
            var title: String? = null
            var performer: String? = null
            if (ttxt >= 0) {
                runCatching {
                    val position = be16(toc, ttxt + 8 + i * 2)
                    if (position > 0) {
                        var p = ttxt + position
                        val amount = toc[p].toInt() and 0xFF
                        p += 4
                        repeat(amount.coerceAtMost(16)) {
                            val type = toc[p].toInt() and 0xFF
                            p += 2
                            val end = indexOfZero(toc, p)
                            if (end > p) {
                                val text = decodeText(toc, p, end)
                                if (type == 1 && title == null) title = text
                                if (type == 2 && performer == null) performer = text
                            }
                            p = end + 1
                            while (p < toc.size && toc[p].toInt() == 0) p++
                        }
                    }
                }
            }
            tracks += SacdTrack(i + 1, title?.takeIf(String::isNotBlank), performer?.takeIf(String::isNotBlank), lsn, length, startUs, durationUs)
        }
        return SacdDisc(albumTitle?.takeIf(String::isNotBlank), albumArtist?.takeIf(String::isNotBlank), channels, frameFormat, tracks)
    }

    private fun timecodeUs(b: ByteArray, at: Int): Long {
        val minutes = b[at].toInt() and 0xFF
        val seconds = b[at + 1].toInt() and 0xFF
        val frames = b[at + 2].toInt() and 0xFF
        return ((minutes * 60L + seconds) * FRAMES_PER_SECOND + frames) * 1_000_000L / FRAMES_PER_SECOND
    }

    private fun indexOfZero(b: ByteArray, from: Int): Int {
        var i = from
        while (i < b.size && b[i].toInt() != 0) i++
        return i
    }

    private fun cString(b: ByteArray, at: Int): String? {
        if (at <= 0 || at >= b.size) return null
        val end = indexOfZero(b, at)
        return if (end > at) decodeText(b, at, end) else null
    }

    /** SACD 文本可能是 Latin-1、Shift_JIS、GB2312、Big5 或 KSC5601；按能否无错解码依次尝试 */
    private fun decodeText(b: ByteArray, from: Int, to: Int): String {
        if ((from until to).all { b[it] >= 0 }) return String(b, from, to - from, Charsets.US_ASCII).trim()
        for (name in listOf("UTF-8", "Shift_JIS", "GBK", "Big5", "EUC-KR")) {
            val charset = runCatching { java.nio.charset.Charset.forName(name) }.getOrNull() ?: continue
            val decoder = charset.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            val text = runCatching { decoder.decode(java.nio.ByteBuffer.wrap(b, from, to - from)).toString() }.getOrNull()
            if (text != null) return text.trim()
        }
        return String(b, from, to - from, Charsets.ISO_8859_1).trim()
    }

    fun be32(b: ByteArray, at: Int): Long = ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
        ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    fun be16(b: ByteArray, at: Int): Int = ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
}

/**
 * 把连续的音频扇区拼成 SACD 帧（1/75 秒）。每凑齐一帧回调一次，附带帧头里的时间码（没有时为 -1）。
 */
internal class SacdFrameAssembler(private val onFrame: (data: ByteArray, length: Int, timeUs: Long) -> Unit) {
    private var frame = ByteArray(64 * 1024)
    private var length = 0
    private var frameTimeUs = -1L
    private var inFrame = false

    fun reset() {
        length = 0
        inFrame = false
        frameTimeUs = -1
    }

    fun sector(s: ByteArray, from: Int = 0) {
        // 扇区头：高 3 位是包信息个数，接着 3 位是帧信息个数，最低位表示 DST 压缩
        val header = s[from].toInt() and 0xFF
        val packets = header ushr 5
        val frameInfos = (header ushr 2) and 7
        val dst = header and 1 != 0
        var p = from + 1
        val infoAt = p + packets * 2
        var dataAt = infoAt + frameInfos * (if (dst) 4 else 3)
        var nextInfo = 0
        for (i in 0 until packets) {
            val v = ((s[p].toInt() and 0xFF) shl 8) or (s[p + 1].toInt() and 0xFF)
            p += 2
            val start = v and 0x8000 != 0
            val type = (v shr 11) and 7
            val size = v and 0x7FF
            if (dataAt + size > from + SacdIso.SECTOR) return
            if (type == 2) {
                if (start) {
                    flush()
                    inFrame = true
                    frameTimeUs = if (nextInfo < frameInfos) {
                        val at = infoAt + nextInfo * (if (dst) 4 else 3)
                        val minutes = s[at].toInt() and 0xFF
                        val seconds = s[at + 1].toInt() and 0xFF
                        val frames = s[at + 2].toInt() and 0xFF
                        ((minutes * 60L + seconds) * SacdIso.FRAMES_PER_SECOND + frames) * 1_000_000L / SacdIso.FRAMES_PER_SECOND
                    } else -1
                    nextInfo++
                }
                if (inFrame) {
                    if (length + size > frame.size) frame = frame.copyOf(maxOf(frame.size * 2, length + size))
                    System.arraycopy(s, dataAt, frame, length, size)
                    length += size
                }
            }
            dataAt += size
        }
    }

    /** 区结束时把最后一帧交出去 */
    fun flush() {
        if (inFrame && length > 0) onFrame(frame, length, frameTimeUs)
        length = 0
        inFrame = false
    }
}
