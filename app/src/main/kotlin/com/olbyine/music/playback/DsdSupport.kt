package com.olbyine.music.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * DSD（1 bit，2.8224 MHz 起）转 24 位 PCM，两级抽取：
 * 1. 查表 FIR 降到 352.8 kHz：每 8 个 bit 一张 256 项的表，只负责挡住会折回 0–24 kHz 的高频；
 * 2. 浮点 FIR 降到 44.1 kHz：20 kHz 内平直，24 kHz 起约 -100 dB，DSD 噪声整形推到超声区的大量噪声全部滤掉。
 * 输出 44.1 kHz 走的是所有手机最成熟的通道；88.2 kHz 在部分机型上会走高解析直通，容易时钟出错而变调。
 * 幅度：DSD 满调制（全 1）对应 PCM 满幅，SACD 的 0 dB（50% 调制）约为 -6 dBFS，不会削波。
 */
internal class DsdToPcm(val dsdRate: Int) {
    val outRate: Int = OUT_RATE
    /** 每输出一个 PCM 采样消耗的 DSD 字节数（每声道） */
    val bytesPerOutput: Int
    private val bytesPerStage1: Int
    private val tableBytes: Int
    private val tables: Array<FloatArray>
    private val taps2: Int
    private val half2: FloatArray
    private val decimation2: Int

    init {
        require(supports(dsdRate)) { "不支持的 DSD 采样率 $dsdRate" }
        bytesPerStage1 = dsdRate / MID_RATE / 8
        decimation2 = MID_RATE / outRate
        bytesPerOutput = bytesPerStage1 * decimation2

        // 第一级：通带 24 kHz，352.8k-24k 处起阻带 -100 dB
        val h1 = kaiserLowpass(dsdRate.toDouble(), 24_000.0, MID_RATE - 24_000.0, 100.0, multipleOf = 8)
        tableBytes = h1.size / 8
        tables = Array(tableBytes) { k ->
            FloatArray(256) { v ->
                var acc = 0.0
                for (b in 0 until 8) {
                    // 字节内 MSB 是时间上最早的 bit
                    val bit = (v shr (7 - b)) and 1
                    acc += if (bit == 1) h1[k * 8 + b] else -h1[k * 8 + b]
                }
                acc.toFloat()
            }
        }
        // 第二级：通带 20 kHz，24.1 kHz 起 -100 dB（22.05–24.1 kHz 的折叠只落在 20 kHz 以上）
        val h2 = kaiserLowpass(MID_RATE.toDouble(), 20_000.0, 24_100.0, 100.0, multipleOf = 2)
        taps2 = h2.size
        half2 = FloatArray(taps2 / 2) { h2[it].toFloat() }
    }

    /** 每个声道各自的历史（环形缓冲，长度翻倍免取模） */
    inner class Channel {
        private val ring1 = ByteArray(tableBytes * 2)
        private var pos1 = 0
        private var phase1 = 0
        private val ring2 = FloatArray(taps2 * 2)
        private var pos2 = 0
        private var phase2 = 0

        init { reset() }

        fun reset() {
            ring1.fill(SILENCE)
            ring2.fill(0f)
            pos1 = 0
            pos2 = 0
            phase1 = 0
            phase2 = 0
        }

        /**
         * 送入 MSB 在前的 DSD 字节，输出 PCM 值（-1..1 浮点）到 out[outAt + k * stride]，返回输出个数。
         */
        fun process(src: ByteArray, from: Int, count: Int, srcStride: Int, out: FloatArray, outAt: Int, stride: Int): Int {
            var produced = 0
            var s = from
            val tb = tableBytes
            val n2 = taps2
            val half = half2.size
            for (i in 0 until count) {
                val b = src[s]
                s += srcStride
                ring1[pos1] = b
                ring1[pos1 + tb] = b
                pos1++
                if (pos1 == tb) pos1 = 0
                if (++phase1 < bytesPerStage1) continue
                phase1 = 0
                var acc = 0f
                var p = pos1
                for (k in 0 until tb) {
                    acc += tables[k][ring1[p].toInt() and 0xFF]
                    p++
                }
                ring2[pos2] = acc
                ring2[pos2 + n2] = acc
                pos2++
                if (pos2 == n2) pos2 = 0
                if (++phase2 < decimation2) continue
                phase2 = 0
                // 对称 FIR：两头配对相加，乘法减半；ring2[pos2 ..< pos2 + n2] 按时间先后排好
                var sum = 0f
                var a = pos2
                var z = pos2 + n2 - 1
                for (k in 0 until half) {
                    sum += (ring2[a] + ring2[z]) * half2[k]
                    a++
                    z--
                }
                out[outAt + produced * stride] = sum
                produced++
            }
            return produced
        }
    }

    companion object {
        /** 中间采样率 */
        const val MID_RATE = 352_800
        const val OUT_RATE = 44_100

        fun supports(dsdRate: Int): Boolean = dsdRate > 0 && dsdRate % MID_RATE == 0 && (dsdRate / MID_RATE) % 8 == 0

        /** DSD 静音（交替 0/1） */
        const val SILENCE: Byte = 0x69

        private fun kaiserLowpass(rate: Double, pass: Double, stop: Double, attenuation: Double, multipleOf: Int): DoubleArray {
            val beta = 0.1102 * (attenuation - 8.7)
            val width = 2 * PI * (stop - pass) / rate
            var n = ceil((attenuation - 8) / (2.285 * width)).toInt() + 1
            n = (n + multipleOf - 1) / multipleOf * multipleOf
            val cutoff = (pass + stop) / 2 / rate
            val h = DoubleArray(n)
            val mid = (n - 1) / 2.0
            val i0Beta = besselI0(beta)
            var sum = 0.0
            for (i in 0 until n) {
                val x = i - mid
                val sinc = if (abs(x) < 1e-9) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
                val r = x / mid
                h[i] = sinc * besselI0(beta * sqrt((1 - r * r).coerceAtLeast(0.0))) / i0Beta
                sum += h[i]
            }
            for (i in 0 until n) h[i] /= sum
            return h
        }

        private fun besselI0(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            val q = x * x / 4
            var k = 1
            while (k < 200) {
                term *= q / (k.toDouble() * k)
                sum += term
                if (term < sum * 1e-12) break
                k++
            }
            return sum
        }

        val REVERSE = ByteArray(256) { v ->
            var r = 0
            for (b in 0 until 8) if (v and (1 shl b) != 0) r = r or (1 shl (7 - b))
            r.toByte()
        }

        /** 浮点 → 小端 24 位，削顶保护 */
        fun put24(out: ByteArray, at: Int, value: Float) {
            val v = (value * 8_388_607f).toInt().coerceIn(-8_388_608, 8_388_607)
            out[at] = v.toByte()
            out[at + 1] = (v shr 8).toByte()
            out[at + 2] = (v shr 16).toByte()
        }
    }
}

/** 声道角色，用于多声道缩混成立体声 */
internal enum class Speaker { L, R, C, LFE, LS, RS, OTHER }

/** 把任意声道数缩混成 1 或 2 声道输出 */
internal class Downmix(private val roles: List<Speaker>) {
    val outChannels: Int = if (roles.size == 1) 1 else 2
    private val left = FloatArray(roles.size)
    private val right = FloatArray(roles.size)

    init {
        if (roles.size <= 2) {
            if (roles.size == 2) { left[0] = 1f; right[1] = 1f } else left[0] = 1f
        } else {
            val side = .7071f
            roles.forEachIndexed { i, role ->
                when (role) {
                    Speaker.L -> left[i] = 1f
                    Speaker.R -> right[i] = 1f
                    Speaker.C -> { left[i] = side; right[i] = side }
                    Speaker.LS -> left[i] = side
                    Speaker.RS -> right[i] = side
                    Speaker.LFE -> Unit
                    Speaker.OTHER -> { left[i] = .5f; right[i] = .5f }
                }
            }
            // 防止叠加后削波
            val gain = 1f / maxOf(left.sum(), right.sum(), 1f)
            for (i in roles.indices) { left[i] *= gain; right[i] *= gain }
        }
    }

    /** frame：各声道的一个采样；写出 outChannels 个 24 位采样 */
    fun write(frame: FloatArray, out: ByteArray, at: Int): Int {
        if (outChannels == 1) {
            DsdToPcm.put24(out, at, frame[0])
            return 3
        }
        var l = 0f
        var r = 0f
        for (i in roles.indices) {
            l += frame[i] * left[i]
            r += frame[i] * right[i]
        }
        DsdToPcm.put24(out, at, l)
        DsdToPcm.put24(out, at + 3, r)
        return 6
    }

    companion object {
        /** 没有声道信息时按 SACD / DSF 的常见顺序猜 */
        fun defaultRoles(channels: Int): List<Speaker> = when (channels) {
            1 -> listOf(Speaker.C)
            2 -> listOf(Speaker.L, Speaker.R)
            3 -> listOf(Speaker.L, Speaker.R, Speaker.C)
            4 -> listOf(Speaker.L, Speaker.R, Speaker.LS, Speaker.RS)
            5 -> listOf(Speaker.L, Speaker.R, Speaker.C, Speaker.LS, Speaker.RS)
            6 -> listOf(Speaker.L, Speaker.R, Speaker.C, Speaker.LFE, Speaker.LS, Speaker.RS)
            else -> List(channels) { if (it == 0) Speaker.L else if (it == 1) Speaker.R else Speaker.OTHER }
        }
    }
}

/**
 * DST（SACD 无损压缩）解码，移植自 FFmpeg libavcodec/dstdec.c（LGPL-2.1+）。
 * 输出与 DFF 相同的布局：MSB 在前、按字节交错的 DSD。
 */
internal class DstDecoder(private val channels: Int, dsdRate: Int) {
    private val samplesPerFrame = 588 * (dsdRate / 44_100)
    val frameBytes = samplesPerFrame / 8 * channels

    private class Table {
        var elements = 1
        val length = IntArray(MAX_ELEMENTS)
        val coeff = Array(MAX_ELEMENTS) { IntArray(128) }
    }

    private val fsets = Table()
    private val probs = Table()
    private val filter = Array(MAX_ELEMENTS) { Array(16) { ShortArray(256) } }
    private val statusLo = LongArray(channels)
    private val statusHi = LongArray(channels)

    private lateinit var gb: Bits
    private var acA = 0
    private var acC = 0

    /** 解一帧到 out（frameBytes 字节） */
    fun decode(src: ByteArray, from: Int, size: Int, out: ByteArray) {
        if (size <= 1) throw ApeException("DST 帧过短")
        gb = Bits(src, from, size)
        if (gb.bit() == 0) {
            // 未压缩：直接是 DSD
            gb.bit()
            if (gb.bits(6) != 0) throw ApeException("DST 帧损坏")
            val n = minOf(size - 1, frameBytes)
            System.arraycopy(src, from + 1, out, 0, n)
            java.util.Arrays.fill(out, n, frameBytes, DsdToPcm.SILENCE)
            return
        }
        if (gb.bit() == 0 || gb.bit() == 0 || gb.bit() == 0) throw ApeException("不支持的 DST 分段")
        val sameMap = gb.bit()
        val mapF = IntArray(channels)
        val mapP = IntArray(channels)
        readMap(fsets, mapF)
        if (sameMap != 0) {
            probs.elements = fsets.elements
            System.arraycopy(mapF, 0, mapP, 0, channels)
        } else readMap(probs, mapP)
        val halfProb = IntArray(channels) { gb.bit() }
        readTable(fsets, FSETS_PRED, 7, 9, true, 0)
        readTable(probs, PROBS_PRED, 6, 7, false, 1)
        if (gb.bit() != 0) throw ApeException("DST 帧损坏")
        acA = 4095
        acC = gb.bits(12)
        buildFilter()
        statusLo.fill(STATUS_INIT)
        statusHi.fill(STATUS_INIT)
        java.util.Arrays.fill(out, 0, frameBytes, 0)
        acGet(probDstXBit(fsets.coeff[0][0]))
        for (i in 0 until samplesPerFrame) {
            for (ch in 0 until channels) {
                val felem = mapF[ch]
                val table = filter[felem]
                val lo = statusLo[ch]
                val hi = statusHi[ch]
                var sum = 0
                for (x in 0 until 8) sum += table[x][((lo ushr (x * 8)) and 0xFF).toInt()]
                for (x in 0 until 8) sum += table[x + 8][((hi ushr (x * 8)) and 0xFF).toInt()]
                val predict = sum.toShort().toInt()
                val prob = if (halfProb[ch] == 0 || i >= fsets.length[felem]) {
                    val pelem = mapP[ch]
                    val index = abs(predict) shr 3
                    probs.coeff[pelem][minOf(index, probs.length[pelem] - 1)]
                } else 128
                val residual = acGet(prob)
                val v = ((predict shr 15) xor residual) and 1
                val at = (i shr 3) * channels + ch
                out[at] = (out[at].toInt() or (v shl (7 - (i and 7)))).toByte()
                statusHi[ch] = (hi shl 1) or (lo ushr 63)
                statusLo[ch] = (lo shl 1) or v.toLong()
            }
        }
    }

    private fun readMap(t: Table, map: IntArray) {
        t.elements = 1
        map[0] = 0
        if (gb.bit() == 0) {
            for (ch in 1 until channels) {
                val bits = log2(t.elements) + 1
                map[ch] = gb.bits(bits)
                if (map[ch] == t.elements) {
                    t.elements++
                    if (t.elements >= MAX_ELEMENTS) throw ApeException("DST 帧损坏")
                } else if (map[ch] > t.elements) throw ApeException("DST 帧损坏")
            }
        } else map.fill(0)
    }

    private fun readTable(t: Table, pred: Array<IntArray>, lengthBits: Int, coeffBits: Int, signed: Boolean, offset: Int) {
        for (i in 0 until t.elements) {
            t.length[i] = gb.bits(lengthBits) + 1
            if (gb.bit() == 0) {
                for (j in 0 until t.length[i]) t.coeff[i][j] = (if (signed) gb.sbits(coeffBits) else gb.bits(coeffBits)) + offset
            } else {
                val method = gb.bits(2)
                if (method == 3) throw ApeException("DST 帧损坏")
                for (j in 0..method) t.coeff[i][j] = (if (signed) gb.sbits(coeffBits) else gb.bits(coeffBits)) + offset
                val lsbSize = gb.bits(3)
                for (j in method + 1 until t.length[i]) {
                    var x = 0
                    for (k in 0..method) x += pred[method][k] * t.coeff[i][j - k - 1]
                    var c = golomb(lsbSize)
                    c = if (x >= 0) c - (x + 4) / 8 else c + (-x + 3) / 8
                    if (!signed && (c < offset || c >= offset + (1 shl coeffBits))) throw ApeException("DST 帧损坏")
                    t.coeff[i][j] = c
                }
            }
        }
    }

    /** JPEG-LS 式 Golomb：前导 0 的个数为商，再读 k 位余数，非零时再读符号位 */
    private fun golomb(k: Int): Int {
        var q = 0
        while (gb.bit() == 0) {
            q++
            if (q > 4096) throw ApeException("DST 帧损坏")
        }
        var v = if (k > 0) (q shl k) or gb.bits(k) else q
        if (v != 0 && gb.bit() != 0) v = -v
        return v
    }

    private fun buildFilter() {
        for (i in 0 until fsets.elements) {
            val length = fsets.length[i]
            for (j in 0 until 16) {
                val total = (length - j * 8).coerceIn(0, 8)
                val row = filter[i][j]
                for (k in 0 until 256) {
                    var v = 0L
                    for (l in 0 until total) v += (((k shr l) and 1) * 2 - 1) * fsets.coeff[i][j * 8 + l]
                    if (v.toShort().toLong() != v) throw ApeException("DST 帧损坏")
                    row[k] = v.toShort()
                }
            }
        }
    }

    private fun acGet(p: Int): Int {
        val k = (acA ushr 8) or ((acA ushr 7) and 1)
        val q = k * p
        val aq = acA - q
        val e: Int
        if (Integer.compareUnsigned(acC, aq) < 0) {
            e = 1
            acA = aq
        } else {
            e = 0
            acA = q
            acC -= aq
        }
        if (Integer.compareUnsigned(acA, 2048) < 0) {
            val n = 11 - log2(acA)
            acA = acA shl n
            acC = (acC shl n) or gb.bits(n)
        }
        return e
    }

    private fun probDstXBit(c: Int): Int = ((DsdToPcm.REVERSE[c and 127].toInt() and 0xFF) shr 1) + 1

    private class Bits(private val data: ByteArray, private val from: Int, size: Int) {
        private val end = from + size
        private var pos = 0L

        fun bit(): Int {
            val byte = from + (pos ushr 3).toInt()
            val v = if (byte < end) (data[byte].toInt() shr (7 - (pos and 7).toInt())) and 1 else 0
            pos++
            return v
        }

        fun bits(n: Int): Int {
            var v = 0
            for (i in 0 until n) v = (v shl 1) or bit()
            return v
        }

        fun sbits(n: Int): Int {
            val v = bits(n)
            return (v shl (32 - n)) shr (32 - n)
        }
    }

    private companion object {
        const val MAX_ELEMENTS = 12
        const val STATUS_INIT = -0x5555555555555556L // 0xAAAAAAAAAAAAAAAA
        val FSETS_PRED = arrayOf(intArrayOf(-8, 0, 0), intArrayOf(-16, 8, 0), intArrayOf(-9, -5, 6))
        val PROBS_PRED = arrayOf(intArrayOf(-8, 0, 0), intArrayOf(-16, 8, 0), intArrayOf(-24, 24, -8))
        fun log2(v: Int): Int = 31 - Integer.numberOfLeadingZeros(v or 1)
    }
}

/** DSF / DFF 的格式信息 */
internal class DsdFileInfo(
    val container: Container,
    val channels: Int,
    val dsdRate: Int,
    /** 每声道采样（bit）数；未知为 -1 */
    val samplesPerChannel: Long,
    val dataStart: Long,
    val dataEnd: Long,
    /** DSF：每声道块大小；DFF：0 */
    val blockSize: Int,
    val lsbFirst: Boolean,
    val dst: Boolean,
    /** DFF DST：每帧的 (位置, 长度)，来自 DSTI；没有时为空 */
    val dstIndex: LongArray,
    val dstFrames: Long,
    val roles: List<Speaker>,
    val id3Offset: Long,
    val title: String?,
    val artist: String?,
) {
    enum class Container { DSF, DFF }

    val durationUs: Long
        get() = when {
            samplesPerChannel > 0 -> samplesPerChannel * 1_000_000L / dsdRate
            dst && dstFrames > 0 -> dstFrames * 1_000_000L / 75
            else -> 0L
        }

    companion object {
        fun isDsf(head: ByteArray) = head.size >= 4 && head[0] == 'D'.code.toByte() && head[1] == 'S'.code.toByte() &&
            head[2] == 'D'.code.toByte() && head[3] == ' '.code.toByte()

        fun isDff(head: ByteArray) = head.size >= 16 && String(head, 0, 4, Charsets.ISO_8859_1) == "FRM8" &&
            String(head, 12, 4, Charsets.ISO_8859_1) == "DSD "

        /**
         * 顺序读取解析文件头。[read] 读 n 个字节，[skip] 跳过 n 个字节，[position] 当前位置。
         * DSF 读到 data 块开头即停；DFF 读到 DSD / DST 声音块开头即停（DST 的 DSTI 索引在其后，另行读取）。
         */
        fun parse(read: (Int) -> ByteArray, skip: (Long) -> Unit, position: () -> Long): DsdFileInfo {
            val head = read(4)
            return if (isDsf(head)) parseDsf(read, skip, position) else parseDff(head, read, skip, position)
        }

        private fun le64(b: ByteArray, at: Int): Long {
            var v = 0L
            for (i in 7 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 0xFF)
            return v
        }

        private fun le32(b: ByteArray, at: Int): Long = (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or
            ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

        private fun be64(b: ByteArray, at: Int): Long {
            var v = 0L
            for (i in 0 until 8) v = (v shl 8) or (b[at + i].toLong() and 0xFF)
            return v
        }

        private fun be32(b: ByteArray, at: Int): Long = ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

        private fun parseDsf(read: (Int) -> ByteArray, skip: (Long) -> Unit, position: () -> Long): DsdFileInfo {
            val dsd = read(24)
            val dsdSize = le64(dsd, 0)
            val metadata = le64(dsd, 16)
            if (dsdSize > 28) skip(dsdSize - 28)
            val fmtId = read(4)
            if (String(fmtId, Charsets.ISO_8859_1) != "fmt ") throw ApeException("DSF 缺少 fmt 块")
            val fmtSize = le64(read(8), 0)
            val fmt = read(40)
            if (fmtSize > 52) skip(fmtSize - 52)
            val formatId = le32(fmt, 4)
            val channelType = le32(fmt, 8).toInt()
            val channels = le32(fmt, 12).toInt()
            val rate = le32(fmt, 16).toInt()
            val bits = le32(fmt, 20).toInt()
            val samples = le64(fmt, 24)
            val block = le32(fmt, 32).toInt()
            if (formatId != 0L) throw ApeException("不支持的 DSF 编码")
            if (channels !in 1..6 || block <= 0 || rate <= 0) throw ApeException("DSF 格式无效")
            val dataId = read(4)
            if (String(dataId, Charsets.ISO_8859_1) != "data") throw ApeException("DSF 缺少 data 块")
            val dataSize = le64(read(8), 0)
            val start = position()
            val roles = when (channelType) {
                1 -> listOf(Speaker.C)
                2 -> listOf(Speaker.L, Speaker.R)
                3 -> listOf(Speaker.L, Speaker.R, Speaker.C)
                4 -> listOf(Speaker.L, Speaker.R, Speaker.LS, Speaker.RS)
                5 -> listOf(Speaker.L, Speaker.R, Speaker.C, Speaker.LFE)
                6 -> listOf(Speaker.L, Speaker.R, Speaker.C, Speaker.LS, Speaker.RS)
                7 -> listOf(Speaker.L, Speaker.R, Speaker.C, Speaker.LFE, Speaker.LS, Speaker.RS)
                else -> Downmix.defaultRoles(channels)
            }.takeIf { it.size == channels } ?: Downmix.defaultRoles(channels)
            return DsdFileInfo(
                Container.DSF, channels, rate, samples, start, start + dataSize - 12, block, bits == 1, false,
                LongArray(0), 0, roles, metadata, null, null,
            )
        }

        private fun parseDff(head: ByteArray, read: (Int) -> ByteArray, skip: (Long) -> Unit, position: () -> Long): DsdFileInfo {
            if (String(head, Charsets.ISO_8859_1) != "FRM8") throw ApeException("不是 DSD 文件")
            read(8)
            if (String(read(4), Charsets.ISO_8859_1) != "DSD ") throw ApeException("不是 DSDIFF 文件")
            var channels = 0
            var rate = 0
            var dst = false
            var roles: List<Speaker>? = null
            var title: String? = null
            var artist: String? = null
            while (true) {
                val chunk = read(12)
                val id = String(chunk, 0, 4, Charsets.ISO_8859_1)
                val size = be64(chunk, 4)
                when (id) {
                    "PROP" -> {
                        val end = position() + size
                        read(4) // "SND "
                        while (position() < end) {
                            val sub = read(12)
                            val subId = String(sub, 0, 4, Charsets.ISO_8859_1)
                            val subSize = be64(sub, 4)
                            when (subId) {
                                "FS  " -> { rate = be32(read(4), 0).toInt(); if (subSize > 4) skip(subSize - 4) }
                                "CHNL" -> {
                                    val body = read(subSize.toInt())
                                    channels = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
                                    roles = (0 until channels).map { i ->
                                        when (String(body, 2 + i * 4, 4, Charsets.ISO_8859_1)) {
                                            "SLFT", "MLFT" -> Speaker.L
                                            "SRGT", "MRGT" -> Speaker.R
                                            "C   " -> Speaker.C
                                            "LFE " -> Speaker.LFE
                                            "LS  " -> Speaker.LS
                                            "RS  " -> Speaker.RS
                                            else -> Speaker.OTHER
                                        }
                                    }
                                }
                                "CMPR" -> {
                                    val body = read(subSize.toInt())
                                    dst = String(body, 0, 4, Charsets.ISO_8859_1) == "DST "
                                }
                                else -> skip(subSize)
                            }
                            if (subSize and 1L == 1L) skip(1)
                        }
                    }
                    "DIIN" -> {
                        val end = position() + size
                        while (position() + 12 <= end) {
                            val sub = read(12)
                            val subId = String(sub, 0, 4, Charsets.ISO_8859_1)
                            val subSize = be64(sub, 4)
                            if (subId == "DITI" || subId == "DIAR") {
                                val body = read(subSize.toInt())
                                val n = be32(body, 0).toInt().coerceIn(0, body.size - 4)
                                val text = String(body, 4, n, Charsets.UTF_8).trim('\u0000', ' ')
                                if (subId == "DITI") title = text else artist = text
                            } else skip(subSize)
                            if (subSize and 1L == 1L) skip(1)
                        }
                    }
                    "DSD ", "DST " -> {
                        if (channels <= 0 || rate <= 0) throw ApeException("DSDIFF 缺少格式信息")
                        val start = position()
                        var frames = 0L
                        var audioStart = start
                        if (id == "DST ") {
                            // 读 FRTE 拿到帧数
                            val sub = read(12)
                            if (String(sub, 0, 4, Charsets.ISO_8859_1) == "FRTE") {
                                val body = read(be64(sub, 4).toInt())
                                frames = be32(body, 0)
                                audioStart = position()
                            }
                        }
                        val samples = if (id == "DSD ") size / channels * 8 else frames * (rate / 75)
                        return DsdFileInfo(
                            Container.DFF, channels, rate, samples, audioStart, start + size, 0, false,
                            id == "DST " || dst, LongArray(0), frames,
                            roles?.takeIf { it.size == channels } ?: Downmix.defaultRoles(channels), -1, title, artist,
                        )
                    }
                    else -> skip(size)
                }
                if (size and 1L == 1L) skip(1)
            }
        }
    }
}
