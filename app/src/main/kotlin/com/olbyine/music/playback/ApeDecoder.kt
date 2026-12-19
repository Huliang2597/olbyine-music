package com.olbyine.music.playback

/**
 * Monkey's Audio（APE）解码，移植自 FFmpeg 6.1 的 libavcodec/apedec.c 与 libavformat/ape.c（LGPL-2.1+）。
 * 支持 3.93 及以后的文件（即 2003 年以后的所有常见 APE），8 / 16 / 24 位，单声道与立体声，全部压缩级别。
 * 不依赖 Android，方便在 JVM 单元测试里用帧 CRC 校验。
 */
internal class ApeInfo(
    val fileVersion: Int,
    val compression: Int,
    val formatFlags: Int,
    val blocksPerFrame: Int,
    val finalFrameBlocks: Int,
    val totalFrames: Int,
    val bitsPerSample: Int,
    val channels: Int,
    val sampleRate: Int,
    /** 每帧在文件里的起点（已按 4 字节对齐到帧数据的字边界） */
    val framePos: LongArray,
    /** 每帧开头要跳过的字节数（0..3） */
    val frameSkip: IntArray,
    /** 每帧要读的字节数（已含 skip，按 4 字节取整）；最后一帧在不知道文件长度时是估计值 */
    val frameSize: LongArray,
) {
    val totalBlocks: Long get() = if (totalFrames == 0) 0 else (totalFrames - 1).toLong() * blocksPerFrame + finalFrameBlocks
    val durationUs: Long get() = if (sampleRate > 0) totalBlocks * 1_000_000L / sampleRate else 0L
    fun blocksOf(frame: Int): Int = if (frame == totalFrames - 1) finalFrameBlocks else blocksPerFrame

    companion object {
        const val MIN_VERSION = 3930
        const val MAX_VERSION = 3990

        /** 文件开头可能有 ID3v2 标签，返回 "MAC " 所在位置；不是 APE 返回 -1 */
        fun locate(head: ByteArray, length: Int): Int {
            var at = 0
            if (length >= 10 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
                val size = ((head[6].toInt() and 0x7F) shl 21) or ((head[7].toInt() and 0x7F) shl 14) or
                    ((head[8].toInt() and 0x7F) shl 7) or (head[9].toInt() and 0x7F)
                at = 10 + size + if (head[5].toInt() and 0x10 != 0) 10 else 0
            }
            if (at + 4 > length) return -1
            return if (head[at] == 'M'.code.toByte() && head[at + 1] == 'A'.code.toByte() &&
                head[at + 2] == 'C'.code.toByte() && head[at + 3] == ' '.code.toByte()
            ) at else -1
        }

        /**
         * 解析文件头与 seek 表。[read] 按顺序从 "MAC " 处开始读取字节；[junk] 是 "MAC " 之前的字节数，
         * [fileLength] 未知时传 -1。
         */
        fun parse(read: (Int) -> ByteArray, junk: Long, fileLength: Long): ApeInfo {
            val first = Le(read(6))
            if (first.u32(0) != 0x2043414DL) throw ApeException("不是 APE 文件")
            val version = first.u16(4)
            if (version < MIN_VERSION) throw ApeException("APE ${version / 1000}.${version % 1000 / 10} 太旧，暂不支持（需要 3.93 及以上）")
            if (version > MAX_VERSION) throw ApeException("APE ${version / 1000}.${version % 1000 / 10} 暂不支持")
            var descriptorLength = 0L
            var headerLength: Long
            var seekTableLength: Long
            var wavHeaderLength: Long
            val wavTailLength: Long
            val compression: Int
            val flags: Int
            val blocksPerFrame: Int
            val finalFrameBlocks: Int
            val totalFrames: Int
            val bps: Int
            val channels: Int
            val rate: Int
            if (version >= 3980) {
                val d = Le(read(46))
                // padding1(2) descriptorLength(4) headerLength(4) seekTableLength(4) wavHeaderLength(4)
                // audioDataLength(4) audioDataLengthHigh(4) wavTailLength(4) md5(16)
                descriptorLength = d.u32(2)
                headerLength = d.u32(6)
                seekTableLength = d.u32(10)
                wavHeaderLength = d.u32(14)
                wavTailLength = d.u32(26)
                if (descriptorLength > 52) read((descriptorLength - 52).toInt())
                val h = Le(read(24))
                compression = h.u16(0)
                flags = h.u16(2)
                blocksPerFrame = h.u32(4).toInt()
                finalFrameBlocks = h.u32(8).toInt()
                totalFrames = h.u32(12).toInt()
                bps = h.u16(16)
                channels = h.u16(18)
                rate = h.u32(20).toInt()
                if (headerLength > 24) read((headerLength - 24).toInt())
            } else {
                headerLength = 32
                val h = Le(read(26))
                compression = h.u16(0)
                flags = h.u16(2)
                channels = h.u16(4)
                rate = h.u32(6).toInt()
                wavHeaderLength = h.u32(10)
                wavTailLength = h.u32(14)
                totalFrames = h.u32(18).toInt()
                finalFrameBlocks = h.u32(22).toInt()
                if (flags and 4 != 0) { read(4); headerLength += 4 }
                if (flags and 16 != 0) {
                    seekTableLength = Le(read(4)).u32(0) * 4
                    headerLength += 4
                } else seekTableLength = totalFrames.toLong() * 4
                bps = when {
                    flags and 1 != 0 -> 8
                    flags and 8 != 0 -> 24
                    else -> 16
                }
                blocksPerFrame = if (version >= 3950) 73728 * 4 else 73728
                if (flags and 32 == 0) read(wavHeaderLength.toInt())
            }
            if (totalFrames <= 0) throw ApeException("APE 文件没有音频帧")
            if (seekTableLength / 4 < totalFrames) throw ApeException("APE seek 表不完整")
            if (channels !in 1..2) throw ApeException("APE 只支持单声道和立体声")
            if (bps != 8 && bps != 16 && bps != 24) throw ApeException("不支持 $bps 位的 APE")
            if (compression % 1000 != 0 || compression !in 1000..5000) throw ApeException("APE 压缩级别 $compression 无效")
            val table = Le(read((seekTableLength).toInt()))
            if (version >= 3980) {
                // 新格式的 wav 头在 seek 表后面
                if (flags and 32 == 0 && wavHeaderLength > 0) read(wavHeaderLength.toInt())
            }
            val firstFrame = junk + descriptorLength + headerLength + seekTableLength + wavHeaderLength
            val raw = LongArray(totalFrames)
            raw[0] = firstFrame
            for (i in 1 until totalFrames) raw[i] = table.u32(i * 4) + junk
            val pos = LongArray(totalFrames)
            val skip = IntArray(totalFrames)
            val size = LongArray(totalFrames)
            for (i in 0 until totalFrames) {
                skip[i] = if (i == 0) 0 else ((raw[i] - raw[0]) and 3).toInt()
                size[i] = if (i < totalFrames - 1) raw[i + 1] - raw[i] else {
                    var last = if (fileLength > 0) fileLength - raw[i] - wavTailLength else 0L
                    last -= last and 3
                    if (last <= 0) finalFrameBlocks * 8L else last
                }
                pos[i] = raw[i] - skip[i]
                size[i] = (size[i] + skip[i] + 3) and 3L.inv()
            }
            return ApeInfo(version, compression, flags, blocksPerFrame, finalFrameBlocks, totalFrames, bps, channels, rate, pos, skip, size)
        }
    }
}

internal class ApeException(message: String) : Exception(message)

private class Le(val b: ByteArray) {
    fun u16(at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
    fun u32(at: Int): Long = ((b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or
        ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24))
}

/**
 * 逐帧解码。用法：[startFrame] 喂入一帧的原始字节（文件里从对齐起点开始的 frameSize 字节），
 * 然后反复调用 [decode] 取出 PCM，直到 [remaining] 为 0。
 */
internal class ApeDecoder(private val info: ApeInfo) {
    private val version = info.fileVersion
    private val channels = info.channels
    private val bps = info.bitsPerSample
    private val fset = info.compression / 1000 - 1
    private val orders = FILTER_ORDERS[fset]
    private val fracbits = FILTER_FRACBITS[fset]
    private val filters = Array(3) { level -> if (orders[level] > 0) Array(2) { NlmsFilter(orders[level]) } else null }

    // 帧数据（已按 32 位字节序翻转）
    private var data = ByteArray(0)
    private var ptr = 0
    private var dataEnd = 0
    private var error = false

    private var crc = 0
    private var frameFlags = 0
    var remaining = 0
        private set

    // 区间解码器
    private var rcLow = 0
    private var rcRange = 0
    private var rcHelp = 0
    private var rcBuffer = 0

    private val riceX = Rice()
    private val riceY = Rice()

    private val predictor = Predictor()
    /** 24 位：-1 尚未确定，0 用 32 位舍入，1 用 64 位（Monkey's Audio 中间版本的差异） */
    private var interimMode = if (bps == 24) -1 else 0

    private var decoded0 = IntArray(0)
    private var decoded1 = IntArray(0)
    private var interim0 = IntArray(0)
    private var interim1 = IntArray(0)

    /** 拖动进度时丢弃当前帧剩下的部分 */
    fun abort() {
        remaining = 0
    }

    fun startFrame(raw: ByteArray, length: Int, skip: Int, blocks: Int) {
        var size = length and 3.inv()
        if (version < 3950) size += 2
        if (data.size < size + 16) data = ByteArray(size + 16)
        var i = 0
        while (i + 3 < (length and 3.inv())) {
            data[i] = raw[i + 3]; data[i + 1] = raw[i + 2]; data[i + 2] = raw[i + 1]; data[i + 3] = raw[i]
            i += 4
        }
        java.util.Arrays.fill(data, length and 3.inv(), data.size, 0)
        dataEnd = size
        ptr = skip
        error = false
        if (skip > 3 || dataEnd - ptr < 6) throw ApeException("APE 帧损坏")
        if (blocks <= 0) throw ApeException("APE 帧长度无效")
        // 熵解码器
        crc = be32()
        frameFlags = 0
        if (version > 3820 && crc and 0x80000000.toInt() != 0) {
            crc = crc and 0x7FFFFFFF
            frameFlags = be32()
        }
        riceX.k = 10; riceX.ksum = (1 shl 10) * 16
        riceY.k = 10; riceY.ksum = (1 shl 10) * 16
        ptr++
        rangeStart()
        predictor.reset()
        for (level in 0 until 3) filters[level]?.forEach { it.reset() }
        remaining = blocks
    }

    /**
     * 解出最多 [max] 个采样块，交错写入 [out]（小端 PCM，8 位无符号 / 16 位 / 24 位），返回块数。
     */
    fun decode(max: Int, out: ByteArray): Int {
        val count = minOf(max, remaining)
        if (count <= 0) return 0
        if (decoded0.size < count) {
            decoded0 = IntArray(count); decoded1 = IntArray(count)
            interim0 = IntArray(count); interim1 = IntArray(count)
        }
        java.util.Arrays.fill(decoded0, 0, count, 0)
        java.util.Arrays.fill(decoded1, 0, count, 0)
        error = false
        if (channels == 1 || frameFlags and PSEUDO_STEREO != 0) unpackMono(count) else unpackStereo(count)
        if (error) {
            remaining = 0
            throw ApeException("APE 帧解码出错")
        }
        var o = 0
        for (i in 0 until count) {
            for (ch in 0 until channels) {
                val v = if (ch == 0) decoded0[i] else decoded1[i]
                when (bps) {
                    8 -> out[o++] = (v + 0x80).toByte()
                    16 -> { out[o++] = v.toByte(); out[o++] = (v shr 8).toByte() }
                    else -> { out[o++] = v.toByte(); out[o++] = (v shr 8).toByte(); out[o++] = (v shr 16).toByte() }
                }
            }
        }
        remaining -= count
        return count
    }

    /** 本帧头里记录的 CRC（测试用） */
    val frameCrc: Int get() = crc

    private fun be32(): Int {
        val v = ((data[ptr].toInt() and 0xFF) shl 24) or ((data[ptr + 1].toInt() and 0xFF) shl 16) or
            ((data[ptr + 2].toInt() and 0xFF) shl 8) or (data[ptr + 3].toInt() and 0xFF)
        ptr += 4
        return v
    }

    // ---------- 区间解码 ----------

    private fun rangeStart() {
        rcBuffer = data[ptr++].toInt() and 0xFF
        rcLow = rcBuffer ushr (8 - EXTRA_BITS)
        rcRange = 1 shl EXTRA_BITS
    }

    private fun normalize() {
        while (Integer.compareUnsigned(rcRange, BOTTOM_VALUE) <= 0) {
            rcBuffer = rcBuffer shl 8
            if (ptr < dataEnd) {
                rcBuffer += data[ptr].toInt() and 0xFF
                ptr++
            } else error = true
            rcLow = (rcLow shl 8) or ((rcBuffer ushr 1) and 0xFF)
            rcRange = rcRange shl 8
        }
    }

    private fun culfreq(totF: Int): Int {
        normalize()
        rcHelp = Integer.divideUnsigned(rcRange, totF)
        return Integer.divideUnsigned(rcLow, rcHelp)
    }

    private fun culshift(shift: Int): Int {
        normalize()
        rcHelp = rcRange ushr shift
        return Integer.divideUnsigned(rcLow, rcHelp)
    }

    private fun update(syF: Int, ltF: Int) {
        rcLow -= rcHelp * ltF
        rcRange = rcHelp * syF
    }

    private fun decodeBits(n: Int): Int {
        val sym = culshift(n)
        update(1, sym)
        return sym
    }

    private fun getSymbol(counts: IntArray, diff: IntArray): Int {
        val cf = culshift(16)
        if (Integer.compareUnsigned(cf, 65492) > 0) {
            val symbol = cf - 65535 + 63
            update(1, cf)
            if (Integer.compareUnsigned(cf, 65535) > 0) error = true
            return symbol
        }
        var symbol = 0
        while (counts[symbol + 1] <= cf) symbol++
        update(diff[symbol], counts[symbol])
        return symbol
    }

    private class Rice { var k = 0; var ksum = 0 }

    private fun updateRice(rice: Rice, x: Int) {
        val lim = if (rice.k != 0) 1 shl (rice.k + 4) else 0
        rice.ksum += ((x + 1) ushr 1) - ((rice.ksum + 16) ushr 5)
        if (Integer.compareUnsigned(rice.ksum, lim) < 0) rice.k--
        else if (Integer.compareUnsigned(rice.ksum, 1 shl (rice.k + 5)) >= 0 && rice.k < 24) rice.k++
    }

    private fun value3900(rice: Rice): Int {
        var overflow = getSymbol(COUNTS_3970, COUNTS_DIFF_3970)
        val tmpk: Int
        if (overflow == MODEL_ELEMENTS - 1) {
            tmpk = decodeBits(5)
            overflow = 0
        } else tmpk = if (rice.k < 1) 0 else rice.k - 1
        var x: Int
        if (tmpk <= 16 || version < 3910) {
            if (tmpk > 23) { error = true; return 0 }
            x = decodeBits(tmpk)
        } else if (tmpk <= 31) {
            x = decodeBits(16)
            x = x or (decodeBits(tmpk - 16) shl 16)
        } else { error = true; return 0 }
        x += overflow shl tmpk
        updateRice(rice, x)
        return ((x ushr 1) xor ((x and 1) - 1)) + 1
    }

    private fun value3990(rice: Rice): Int {
        val pivot = maxOf(rice.ksum ushr 5, 1)
        var overflow = getSymbol(COUNTS_3980, COUNTS_DIFF_3980)
        if (overflow == MODEL_ELEMENTS - 1) {
            overflow = decodeBits(16) shl 16
            overflow = overflow or decodeBits(16)
        }
        val base: Int
        if (Integer.compareUnsigned(pivot, 0x10000) < 0) {
            base = culfreq(pivot)
            update(1, base)
        } else {
            var baseHi = pivot
            var bbits = 0
            while (baseHi and 0xFFFF.inv() != 0) {
                baseHi = baseHi ushr 1
                bbits++
            }
            baseHi = culfreq(baseHi + 1)
            update(1, baseHi)
            val baseLo = culfreq(1 shl bbits)
            update(1, baseLo)
            base = (baseHi shl bbits) + baseLo
        }
        val x = base + overflow * pivot
        updateRice(rice, x)
        return ((x ushr 1) xor ((x and 1) - 1)) + 1
    }

    private fun entropyMono(count: Int) {
        if (version >= 3990) for (i in 0 until count) decoded0[i] = value3990(riceY)
        else for (i in 0 until count) decoded0[i] = value3900(riceY)
    }

    private fun entropyStereo(count: Int) {
        if (version >= 3990) {
            for (i in 0 until count) {
                decoded0[i] = value3990(riceY)
                decoded1[i] = value3990(riceX)
            }
        } else {
            for (i in 0 until count) {
                decoded0[i] = value3900(riceY)
                decoded1[i] = value3900(riceX)
            }
        }
    }

    // ---------- 预测器 ----------

    private class Predictor {
        val history = LongArray(HISTORY_SIZE + PREDICTOR_SIZE)
        var buf = 0
        val lastA = LongArray(2)
        val filterA = LongArray(2)
        val filterB = LongArray(2)
        val coeffsA = Array(2) { LongArray(4) }
        val coeffsB = Array(2) { LongArray(5) }

        // 3930 系列用 32 位
        val history32 = IntArray(HISTORY_SIZE + PREDICTOR_SIZE)
        val lastA32 = IntArray(2)
        val filterA32 = IntArray(2)
        val coeffsA32 = Array(2) { IntArray(4) }

        fun reset() {
            java.util.Arrays.fill(history, 0, PREDICTOR_SIZE, 0L)
            java.util.Arrays.fill(history32, 0, PREDICTOR_SIZE, 0)
            buf = 0
            for (f in 0..1) {
                for (i in 0..3) { coeffsA[f][i] = INITIAL_COEFFS_3930[i].toLong(); coeffsA32[f][i] = INITIAL_COEFFS_3930[i] }
                java.util.Arrays.fill(coeffsB[f], 0L)
            }
            lastA.fill(0); filterA.fill(0); filterB.fill(0)
            lastA32.fill(0); filterA32.fill(0)
        }

        fun copyFrom(o: Predictor) {
            System.arraycopy(o.history, 0, history, 0, history.size)
            buf = o.buf
            System.arraycopy(o.lastA, 0, lastA, 0, 2)
            System.arraycopy(o.filterA, 0, filterA, 0, 2)
            System.arraycopy(o.filterB, 0, filterB, 0, 2)
            for (f in 0..1) {
                System.arraycopy(o.coeffsA[f], 0, coeffsA[f], 0, 4)
                System.arraycopy(o.coeffsB[f], 0, coeffsB[f], 0, 5)
            }
        }

        fun advance() {
            buf++
            if (buf == HISTORY_SIZE) {
                System.arraycopy(history, buf, history, 0, PREDICTOR_SIZE)
                buf = 0
            }
        }

        fun advance32() {
            buf++
            if (buf == HISTORY_SIZE) {
                System.arraycopy(history32, buf, history32, 0, PREDICTOR_SIZE)
                buf = 0
            }
        }
    }

    private val interimPredictor = Predictor()

    private fun update3930(p: Predictor, decoded: Int, filter: Int, delayA: Int): Int {
        val h = p.history32
        val b = p.buf
        h[b + delayA] = p.lastA32[filter]
        val d0 = h[b + delayA]
        val d1 = h[b + delayA] - h[b + delayA - 1]
        val d2 = h[b + delayA - 1] - h[b + delayA - 2]
        val d3 = h[b + delayA - 2] - h[b + delayA - 3]
        val c = p.coeffsA32[filter]
        val predictionA = d0 * c[0] + d1 * c[1] + d2 * c[2] + d3 * c[3]
        p.lastA32[filter] = decoded + (predictionA shr 9)
        p.filterA32[filter] = p.lastA32[filter] + ((p.filterA32[filter] * 31) shr 5)
        val sign = apeSign(decoded)
        c[0] += (if (d0 < 0) 1 else -1) * sign
        c[1] += (if (d1 < 0) 1 else -1) * sign
        c[2] += (if (d2 < 0) 1 else -1) * sign
        c[3] += (if (d3 < 0) 1 else -1) * sign
        return p.filterA32[filter]
    }

    private fun updateFilter(
        p: Predictor, decoded: Int, filter: Int,
        delayA: Int, delayB: Int, adaptA: Int, adaptB: Int, interim: Int,
    ): Int {
        val h = p.history
        val b = p.buf
        h[b + delayA] = p.lastA[filter]
        h[b + adaptA] = apeSign(h[b + delayA].toInt()).toLong()
        h[b + delayA - 1] = h[b + delayA] - h[b + delayA - 1]
        h[b + adaptA - 1] = apeSign(h[b + delayA - 1].toInt()).toLong()
        val ca = p.coeffsA[filter]
        var predictionA = h[b + delayA] * ca[0] + h[b + delayA - 1] * ca[1] + h[b + delayA - 2] * ca[2] + h[b + delayA - 3] * ca[3]

        h[b + delayB] = p.filterA[filter xor 1] - ((p.filterB[filter] * 31) shr 5)
        h[b + adaptB] = apeSign(h[b + delayB].toInt()).toLong()
        h[b + delayB - 1] = h[b + delayB] - h[b + delayB - 1]
        h[b + adaptB - 1] = apeSign(h[b + delayB - 1].toInt()).toLong()
        p.filterB[filter] = p.filterA[filter xor 1]
        val cb = p.coeffsB[filter]
        var predictionB = h[b + delayB] * cb[0] + h[b + delayB - 1] * cb[1] + h[b + delayB - 2] * cb[2] +
            h[b + delayB - 3] * cb[3] + h[b + delayB - 4] * cb[4]

        if (interim < 1) {
            predictionA = predictionA.toInt().toLong()
            predictionB = predictionB.toInt().toLong()
            p.lastA[filter] = (decoded + ((predictionA + (predictionB shr 1)).toInt() shr 10)).toLong()
        } else {
            p.lastA[filter] = decoded + ((predictionA + (predictionB shr 1)) shr 10)
        }
        p.filterA[filter] = p.lastA[filter] + ((p.filterA[filter] * 31) shr 5)

        val sign = apeSign(decoded).toLong()
        ca[0] += h[b + adaptA] * sign
        ca[1] += h[b + adaptA - 1] * sign
        ca[2] += h[b + adaptA - 2] * sign
        ca[3] += h[b + adaptA - 3] * sign
        cb[0] += h[b + adaptB] * sign
        cb[1] += h[b + adaptB - 1] * sign
        cb[2] += h[b + adaptB - 2] * sign
        cb[3] += h[b + adaptB - 3] * sign
        cb[4] += h[b + adaptB - 4] * sign
        return p.filterA[filter].toInt()
    }

    private fun predictorStereo(count: Int) {
        applyFilters(decoded0, decoded1, count)
        if (version < 3950) {
            val p = predictor
            for (i in 0 until count) {
                val y = decoded1[i]
                val x = decoded0[i]
                decoded0[i] = update3930(p, y, 0, YDELAYA)
                decoded1[i] = update3930(p, x, 1, XDELAYA)
                p.advance32()
            }
            return
        }
        val passes = if (interimMode == -1) 2 else 1
        if (passes > 1) {
            interimPredictor.copyFrom(predictor)
            System.arraycopy(decoded0, 0, interim0, 0, count)
            System.arraycopy(decoded1, 0, interim1, 0, count)
        }
        for (pass in 0 until passes) {
            val mode = if (interimMode > 0 || pass > 0) 1 else 0
            val p = if (pass > 0) interimPredictor else predictor
            val out0 = if (pass > 0) interim0 else decoded0
            val out1 = if (pass > 0) interim1 else decoded1
            for (i in 0 until count) {
                val a0 = updateFilter(p, out0[i], 0, YDELAYA, YDELAYB, YADAPTCOEFFSA, YADAPTCOEFFSB, mode)
                val a1 = updateFilter(p, out1[i], 1, XDELAYA, XDELAYB, XADAPTCOEFFSA, XADAPTCOEFFSB, mode)
                out0[i] = a0
                out1[i] = a1
                if (passes > 1) {
                    val left = a1 - a0 / 2
                    val right = left + a0
                    if (minOf(nabs(left), nabs(right)) < -(1 shl 23)) {
                        interimMode = if (mode != 0) 0 else 1
                        break
                    }
                }
                p.advance()
            }
        }
        if (passes > 1 && interimMode > 0) {
            System.arraycopy(interim0, 0, decoded0, 0, count)
            System.arraycopy(interim1, 0, decoded1, 0, count)
            predictor.copyFrom(interimPredictor)
        }
    }

    private fun predictorMono(count: Int) {
        applyFilters(decoded0, null, count)
        val p = predictor
        if (version < 3950) {
            for (i in 0 until count) {
                decoded0[i] = update3930(p, decoded0[i], 0, YDELAYA)
                p.advance32()
            }
            return
        }
        val h = p.history
        val c = p.coeffsA[0]
        var currentA = p.lastA[0]
        for (i in 0 until count) {
            val a = decoded0[i]
            val b = p.buf
            h[b + YDELAYA] = currentA
            h[b + YDELAYA - 1] = h[b + YDELAYA] - h[b + YDELAYA - 1]
            val predictionA = h[b + YDELAYA] * c[0] + h[b + YDELAYA - 1] * c[1] + h[b + YDELAYA - 2] * c[2] + h[b + YDELAYA - 3] * c[3]
            currentA = a + (predictionA shr 10)
            h[b + YADAPTCOEFFSA] = apeSign(h[b + YDELAYA].toInt()).toLong()
            h[b + YADAPTCOEFFSA - 1] = apeSign(h[b + YDELAYA - 1].toInt()).toLong()
            val sign = apeSign(a).toLong()
            c[0] += h[b + YADAPTCOEFFSA] * sign
            c[1] += h[b + YADAPTCOEFFSA - 1] * sign
            c[2] += h[b + YADAPTCOEFFSA - 2] * sign
            c[3] += h[b + YADAPTCOEFFSA - 3] * sign
            p.advance()
            p.filterA[0] = currentA + ((p.filterA[0] * 31) shr 5)
            decoded0[i] = p.filterA[0].toInt()
        }
        p.lastA[0] = currentA
    }

    // ---------- NLMS 滤波 ----------

    private class NlmsFilter(val order: Int) {
        // [0, order) 系数；[order, ...) 历史，自适应系数与延迟线交错在同一段里
        val buf = ShortArray(order * 3 + HISTORY_SIZE)
        val hist = order
        var adapt = 0
        var delay = 0
        var avg = 0

        fun reset() {
            java.util.Arrays.fill(buf, 0, order + order * 2, 0)
            adapt = hist + order
            delay = hist + order * 2
            avg = 0
        }
    }

    private fun applyFilters(d0: IntArray, d1: IntArray?, count: Int) {
        for (level in 0 until 3) {
            if (orders[level] == 0) break
            val pair = filters[level]!!
            applyFilter(pair[0], d0, count, fracbits[level])
            if (d1 != null) applyFilter(pair[1], d1, count, fracbits[level])
        }
    }

    private fun applyFilter(f: NlmsFilter, data: IntArray, count: Int, frac: Int) {
        val buf = f.buf
        val order = f.order
        val round = 1L shl (frac - 1)
        for (n in 0 until count) {
            val input = data[n]
            val mul = apeSign(input)
            // 定点内积并按符号调整系数
            var res = 0
            val dStart = f.delay - order
            val aStart = f.adapt - order
            for (i in 0 until order) {
                res += buf[i] * buf[dStart + i]
                buf[i] = (buf[i] + mul * buf[aStart + i]).toShort()
            }
            var out = ((res.toLong() + round) shr frac).toInt()
            out += input
            data[n] = out
            buf[f.delay++] = out.coerceIn(-32768, 32767).toShort()
            if (version < 3980) {
                buf[f.adapt] = (if (out == 0) 0 else ((out shr 28) and 8) - 4).toShort()
                buf[f.adapt - 4] = (buf[f.adapt - 4].toInt() shr 1).toShort()
                buf[f.adapt - 8] = (buf[f.adapt - 8].toInt() shr 1).toShort()
            } else {
                val absres = if (out < 0) -out else out
                if (absres != 0) {
                    val avg = f.avg.toLong() and 0xFFFFFFFFL
                    val abs = absres.toLong() and 0xFFFFFFFFL
                    val third = (f.avg + Integer.divideUnsigned(f.avg, 3)).toLong() and 0xFFFFFFFFL
                    val shift = (if (abs > avg * 3) 1 else 0) + (if (abs > third) 1 else 0)
                    buf[f.adapt] = (apeSign(out) * (8 shl shift)).toShort()
                } else buf[f.adapt] = 0
                f.avg += (absres - f.avg) / 16
                buf[f.adapt - 1] = (buf[f.adapt - 1].toInt() shr 1).toShort()
                buf[f.adapt - 2] = (buf[f.adapt - 2].toInt() shr 1).toShort()
                buf[f.adapt - 8] = (buf[f.adapt - 8].toInt() shr 1).toShort()
            }
            f.adapt++
            if (f.delay == f.hist + HISTORY_SIZE + order * 2) {
                System.arraycopy(buf, f.delay - order * 2, buf, f.hist, order * 2)
                f.delay = f.hist + order * 2
                f.adapt = f.hist + order
            }
        }
    }

    // ---------- 帧 ----------

    private fun unpackMono(count: Int) {
        if (frameFlags and STEREO_SILENCE != 0) return
        entropyMono(count)
        if (error) return
        predictorMono(count)
        if (channels == 2) System.arraycopy(decoded0, 0, decoded1, 0, count)
    }

    private fun unpackStereo(count: Int) {
        if (frameFlags and STEREO_SILENCE == STEREO_SILENCE) return
        entropyStereo(count)
        if (error) return
        predictorStereo(count)
        for (i in 0 until count) {
            val left = decoded1[i] - decoded0[i] / 2
            val right = left + decoded0[i]
            decoded0[i] = left
            decoded1[i] = right
        }
    }

    private companion object {
        const val HISTORY_SIZE = 512
        const val PREDICTOR_ORDER = 8
        const val PREDICTOR_SIZE = 50
        const val YDELAYA = 18 + PREDICTOR_ORDER * 4
        const val YDELAYB = 18 + PREDICTOR_ORDER * 3
        const val XDELAYA = 18 + PREDICTOR_ORDER * 2
        const val XDELAYB = 18 + PREDICTOR_ORDER
        const val YADAPTCOEFFSA = 18
        const val XADAPTCOEFFSA = 14
        const val YADAPTCOEFFSB = 10
        const val XADAPTCOEFFSB = 5
        const val STEREO_SILENCE = 3
        const val PSEUDO_STEREO = 4
        const val MODEL_ELEMENTS = 64
        const val EXTRA_BITS = 7
        const val BOTTOM_VALUE = 1 shl 23

        val FILTER_ORDERS = arrayOf(intArrayOf(0, 0, 0), intArrayOf(16, 0, 0), intArrayOf(64, 0, 0), intArrayOf(32, 256, 0), intArrayOf(16, 256, 1280))
        val FILTER_FRACBITS = arrayOf(intArrayOf(0, 0, 0), intArrayOf(11, 0, 0), intArrayOf(11, 0, 0), intArrayOf(10, 13, 0), intArrayOf(11, 13, 15))
        val INITIAL_COEFFS_3930 = intArrayOf(360, 317, -109, 98)

        val COUNTS_3970 = intArrayOf(
            0, 14824, 28224, 39348, 47855, 53994, 58171, 60926,
            62682, 63786, 64463, 64878, 65126, 65276, 65365, 65419,
            65450, 65469, 65480, 65487, 65491, 65493,
        )
        val COUNTS_DIFF_3970 = intArrayOf(
            14824, 13400, 11124, 8507, 6139, 4177, 2755, 1756,
            1104, 677, 415, 248, 150, 89, 54, 31,
            19, 11, 7, 4, 2,
        )
        val COUNTS_3980 = intArrayOf(
            0, 19578, 36160, 48417, 56323, 60899, 63265, 64435,
            64971, 65232, 65351, 65416, 65447, 65466, 65476, 65482,
            65485, 65488, 65490, 65491, 65492, 65493,
        )
        val COUNTS_DIFF_3980 = intArrayOf(
            19578, 16582, 12257, 7906, 4576, 2366, 1170, 536,
            261, 119, 65, 31, 19, 10, 6, 3,
            3, 2, 1, 1, 1,
        )

        /** 反号：正数 -1，负数 1，零 0 */
        fun apeSign(x: Int): Int = (if (x < 0) 1 else 0) - (if (x > 0) 1 else 0)
        fun nabs(x: Int): Int = if (x > 0) -x else x
    }
}
