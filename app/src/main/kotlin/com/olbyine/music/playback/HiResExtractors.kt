package com.olbyine.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput

/*
 * ExoPlayer 本身不认识 APE、DSD（DSF / DFF）和 SACD ISO。这几个 Extractor 在读取文件时直接解码，
 * 以原始 PCM 交给播放器，所以 CUE 分轨（MediaItem 裁剪）、拖动进度、USB 输出都和 WAV 一样走现有流程。
 * 单声道 / 立体声的 DSD 不在这里转 PCM，而是装进 DoP 帧原样往下送，由 DsdSink 按输出设备决定直通还是转换；
 * 多声道的要缩混成立体声，1 位数据没法缩混，仍在这里转。
 */

@OptIn(UnstableApi::class)
private fun TrackOutput.emitPcm(bytes: ByteArray, length: Int, timeUs: Long) {
    if (length <= 0) return
    sampleData(ParsableByteArray(bytes, length), length)
    sampleMetadata(timeUs, C.BUFFER_FLAG_KEY_FRAME, length, 0, null)
}

@OptIn(UnstableApi::class)
private fun pcmFormat(channels: Int, rate: Int, encoding: Int, bytesPerSample: Int): Format =
    Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setChannelCount(channels)
        .setSampleRate(rate)
        .setPcmEncoding(encoding)
        .setAverageBitrate(rate * channels * bytesPerSample * 8)
        .build()

@OptIn(UnstableApi::class)
private fun ExtractorInput.readBytes(count: Int): ByteArray = ByteArray(count).also { readFully(it, 0, count) }

/** 尽量读满，遇到文件尾就停，返回实际读到的字节数 */
@OptIn(UnstableApi::class)
private fun ExtractorInput.readUpTo(target: ByteArray, offset: Int, count: Int): Int {
    var done = 0
    while (done < count) {
        val n = read(target, offset + done, count - done)
        if (n == C.RESULT_END_OF_INPUT) break
        done += n
    }
    return done
}

// ---------------------------------------------------------------------------------------------
// APE
// ---------------------------------------------------------------------------------------------

@OptIn(UnstableApi::class)
class ApeExtractor : Extractor {
    private lateinit var output: ExtractorOutput
    private var track: TrackOutput? = null
    private var info: ApeInfo? = null
    private var decoder: ApeDecoder? = null
    private var nextFrame = 0
    private var frameStartBlock = 0L
    private var frameDecodedBlocks = 0L
    private var frameBuffer = ByteArray(0)
    private var pcm = ByteArray(0)

    override fun sniff(input: ExtractorInput): Boolean {
        val head = ByteArray(10)
        if (!input.peekFully(head, 0, 10, true)) return false
        if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            val size = ((head[6].toInt() and 0x7F) shl 21) or ((head[7].toInt() and 0x7F) shl 14) or
                ((head[8].toInt() and 0x7F) shl 7) or (head[9].toInt() and 0x7F)
            val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
            if (!input.advancePeekPosition(size + footer, true)) return false
            if (!input.peekFully(head, 0, 4, true)) return false
        }
        return head[0] == 'M'.code.toByte() && head[1] == 'A'.code.toByte() && head[2] == 'C'.code.toByte() && head[3] == ' '.code.toByte()
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val ape = info ?: return parseHeader(input, seekPosition)
        val trackOutput = track ?: return Extractor.RESULT_END_OF_INPUT
        val dec = decoder ?: return Extractor.RESULT_END_OF_INPUT
        if (dec.remaining > 0) {
            emitChunk(ape, dec, trackOutput)
            return Extractor.RESULT_CONTINUE
        }
        val frame = nextFrame
        if (frame >= ape.totalFrames) return Extractor.RESULT_END_OF_INPUT
        val start = ape.framePos[frame]
        if (input.position != start) {
            seekPosition.position = start
            return Extractor.RESULT_SEEK
        }
        val size = ape.frameSize[frame].toInt()
        if (frameBuffer.size < size) frameBuffer = ByteArray(size)
        val nextStart = if (frame + 1 < ape.totalFrames) ape.framePos[frame + 1] else Long.MAX_VALUE
        val readLength = minOf(size.toLong(), nextStart - start).toInt()
        val got = input.readUpTo(frameBuffer, 0, readLength)
        var total = got
        if (got == readLength && size > readLength) {
            // 相邻两帧在 4 字节对齐处有几个字节重叠：多出来的部分只偷看，不前移读位置
            if (input.peekFully(frameBuffer, readLength, size - readLength, true)) total = size
            input.resetPeekPosition()
        }
        if (total <= 0) return Extractor.RESULT_END_OF_INPUT
        java.util.Arrays.fill(frameBuffer, total, size, 0)
        nextFrame = frame + 1
        frameStartBlock = frame.toLong() * ape.blocksPerFrame
        frameDecodedBlocks = 0
        try {
            dec.startFrame(frameBuffer, size, ape.frameSkip[frame], ape.blocksOf(frame))
        } catch (error: ApeException) {
            android.util.Log.w("OlbyineApe", "跳过损坏的 APE 帧 $frame：${error.message}")
            return Extractor.RESULT_CONTINUE
        }
        emitChunk(ape, dec, trackOutput)
        return Extractor.RESULT_CONTINUE
    }

    private fun emitChunk(ape: ApeInfo, dec: ApeDecoder, trackOutput: TrackOutput) {
        val bytesPerBlock = ape.channels * (ape.bitsPerSample / 8)
        if (pcm.size < CHUNK * bytesPerBlock) pcm = ByteArray(CHUNK * bytesPerBlock)
        val blocks = try {
            dec.decode(CHUNK, pcm)
        } catch (error: RuntimeException) {
            android.util.Log.w("OlbyineApe", "APE 帧解码出错，跳到下一帧：${error.message}")
            dec.abort()
            return
        }
        val timeUs = (frameStartBlock + frameDecodedBlocks) * C.MICROS_PER_SECOND / ape.sampleRate
        frameDecodedBlocks += blocks
        trackOutput.emitPcm(pcm, blocks * bytesPerBlock, timeUs)
    }

    private fun parseHeader(input: ExtractorInput, seekPosition: PositionHolder): Int {
        input.resetPeekPosition()
        var junk = 0L
        val head = ByteArray(10)
        input.peekFully(head, 0, 10)
        input.resetPeekPosition()
        if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            val size = ((head[6].toInt() and 0x7F) shl 21) or ((head[7].toInt() and 0x7F) shl 14) or
                ((head[8].toInt() and 0x7F) shl 7) or (head[9].toInt() and 0x7F)
            val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
            junk = 10L + size + footer
            input.skipFully(junk.toInt())
        }
        val parsed = try {
            ApeInfo.parse({ n -> input.readBytes(n) }, junk, input.length.takeIf { it != C.LENGTH_UNSET.toLong() } ?: -1L)
        } catch (error: ApeException) {
            throw ParserException.createForUnsupportedContainerFeature(error.message)
        }
        info = parsed
        decoder = ApeDecoder(parsed)
        val trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
        val bytesPerSample = parsed.bitsPerSample / 8
        val encoding = when (parsed.bitsPerSample) {
            8 -> C.ENCODING_PCM_8BIT
            16 -> C.ENCODING_PCM_16BIT
            else -> C.ENCODING_PCM_24BIT
        }
        trackOutput.format(pcmFormat(parsed.channels, parsed.sampleRate, encoding, bytesPerSample))
        track = trackOutput
        output.seekMap(ApeSeekMap(parsed))
        output.endTracks()
        nextFrame = 0
        seekPosition.position = parsed.framePos[0]
        return Extractor.RESULT_SEEK
    }

    override fun seek(position: Long, timeUs: Long) {
        val ape = info
        decoder?.let { if (it.remaining > 0) it.abort() }
        if (position == 0L || ape == null) {
            info = null
            decoder = null
            track = null
            nextFrame = 0
            return
        }
        val index = java.util.Arrays.binarySearch(ape.framePos, position)
        nextFrame = if (index >= 0) index else (-index - 2).coerceAtLeast(0)
    }

    override fun release() = Unit

    private class ApeSeekMap(private val ape: ApeInfo) : SeekMap {
        override fun isSeekable() = true
        override fun getDurationUs() = ape.durationUs
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val block = timeUs * ape.sampleRate / C.MICROS_PER_SECOND
            val frame = (block / ape.blocksPerFrame).toInt().coerceIn(0, ape.totalFrames - 1)
            val point = SeekPoint(frame.toLong() * ape.blocksPerFrame * C.MICROS_PER_SECOND / ape.sampleRate, ape.framePos[frame])
            return SeekMap.SeekPoints(point)
        }
    }

    private companion object {
        const val CHUNK = 2048
    }
}

// ---------------------------------------------------------------------------------------------
// DSF / DFF
// ---------------------------------------------------------------------------------------------

@OptIn(UnstableApi::class)
class DsdExtractor : Extractor {
    private lateinit var output: ExtractorOutput
    private var track: TrackOutput? = null
    private var info: DsdFileInfo? = null
    private var converter: DsdToPcm? = null
    private var channels: Array<DsdToPcm.Channel> = emptyArray()
    private var downmix: Downmix? = null
    private var dst: DstDecoder? = null
    /** 从数据开头算起，每声道已经消耗的 DSD 字节数（用于时间戳） */
    private var consumedPerChannel = 0L
    private var dstFrameIndex = 0L
    private var needResync = false
    private var raw = ByteArray(0)
    private var dsd = ByteArray(0)
    private var floats = FloatArray(0)
    private var pcm = ByteArray(0)

    override fun sniff(input: ExtractorInput): Boolean {
        val head = ByteArray(16)
        if (!input.peekFully(head, 0, 16, true)) return false
        if (DsdFileInfo.isDsf(head)) return (head[4].toInt() and 0xFF) == 28
        return DsdFileInfo.isDff(head)
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val file = info ?: return parseHeader(input, seekPosition)
        val trackOutput = track ?: return Extractor.RESULT_END_OF_INPUT
        if (input.position >= file.dataEnd) return Extractor.RESULT_END_OF_INPUT
        return when {
            file.container == DsdFileInfo.Container.DSF -> readDsf(file, input, trackOutput)
            file.dst -> readDst(file, input, trackOutput)
            else -> readDff(file, input, trackOutput)
        }
    }

    private fun readDsf(file: DsdFileInfo, input: ExtractorInput, trackOutput: TrackOutput): Int {
        val group = file.blockSize * file.channels
        if (raw.size < group) raw = ByteArray(group)
        val want = minOf(group.toLong(), file.dataEnd - input.position).toInt()
        val got = input.readUpTo(raw, 0, want)
        if (got < group) java.util.Arrays.fill(raw, got, group, DsdToPcm.SILENCE)
        if (got <= 0) return Extractor.RESULT_END_OF_INPUT
        // 最后一块只有一部分是有效采样
        var valid = file.blockSize
        if (file.samplesPerChannel > 0) {
            val left = file.samplesPerChannel / 8 - consumedPerChannel
            valid = minOf(valid.toLong(), left).toInt().coerceAtLeast(0)
        }
        if (file.lsbFirst) for (i in 0 until group) raw[i] = DsdToPcm.REVERSE[raw[i].toInt() and 0xFF]
        convert(raw, valid, file.channels, blockStride = file.blockSize, trackOutput = trackOutput, file = file)
        return if (valid < file.blockSize) Extractor.RESULT_END_OF_INPUT else Extractor.RESULT_CONTINUE
    }

    private fun readDff(file: DsdFileInfo, input: ExtractorInput, trackOutput: TrackOutput): Int {
        val perChannel = 4704 * 4
        val group = perChannel * file.channels
        if (raw.size < group) raw = ByteArray(group)
        val want = minOf(group.toLong(), file.dataEnd - input.position).toInt()
        val got = input.readUpTo(raw, 0, want)
        if (got <= 0) return Extractor.RESULT_END_OF_INPUT
        convert(raw, got / file.channels, file.channels, blockStride = 0, trackOutput = trackOutput, file = file)
        return Extractor.RESULT_CONTINUE
    }

    private fun readDst(file: DsdFileInfo, input: ExtractorInput, trackOutput: TrackOutput): Int {
        val decoder = dst ?: return Extractor.RESULT_END_OF_INPUT
        if (needResync) {
            // 拖动到大致位置后，往后找下一个 DSTF 块头
            val window = ByteArray(4)
            while (true) {
                if (!input.peekFully(window, 0, 4, true)) return Extractor.RESULT_END_OF_INPUT
                if (window[0] == 'D'.code.toByte() && window[1] == 'S'.code.toByte() && window[2] == 'T'.code.toByte() && window[3] == 'F'.code.toByte()) {
                    input.resetPeekPosition()
                    break
                }
                input.resetPeekPosition()
                input.skipFully(1)
            }
            needResync = false
        }
        val header = ByteArray(12)
        if (!input.readFully(header, 0, 12, true)) return Extractor.RESULT_END_OF_INPUT
        val id = String(header, 0, 4, Charsets.ISO_8859_1)
        var size = 0L
        for (i in 4 until 12) size = (size shl 8) or (header[i].toLong() and 0xFF)
        if (size < 0 || size > 16 * 1024 * 1024) return Extractor.RESULT_END_OF_INPUT
        if (id != "DSTF") {
            input.skipFully((size + (size and 1L)).toInt())
            return Extractor.RESULT_CONTINUE
        }
        val length = size.toInt()
        if (raw.size < length) raw = ByteArray(length)
        input.readFully(raw, 0, length)
        if (size and 1L == 1L) input.skipFully(1)
        if (dsd.size < decoder.frameBytes) dsd = ByteArray(decoder.frameBytes)
        try {
            decoder.decode(raw, 0, length, dsd)
        } catch (error: ApeException) {
            java.util.Arrays.fill(dsd, 0, decoder.frameBytes, DsdToPcm.SILENCE)
        }
        consumedPerChannel = dstFrameIndex * (file.dsdRate / 8 / 75)
        dstFrameIndex++
        convert(dsd, decoder.frameBytes / file.channels, file.channels, blockStride = 0, trackOutput = trackOutput, file = file)
        return Extractor.RESULT_CONTINUE
    }

    /**
     * 把每声道 [perChannel] 个 DSD 字节转成 PCM 并输出。
     * blockStride > 0：按声道分块（DSF）；为 0：按字节交错（DFF / DST）。
     */
    private fun convert(src: ByteArray, perChannel: Int, channelCount: Int, blockStride: Int, trackOutput: TrackOutput, file: DsdFileInfo) {
        if (perChannel <= 0) return
        if (channelCount <= 2) {
            val bytes = DsdFormat.packedBytes(perChannel, channelCount)
            if (pcm.size < bytes) pcm = ByteArray(bytes)
            DsdFormat.pack(src, perChannel, channelCount, blockStride, pcm)
            val timeUs = consumedPerChannel * 8 * C.MICROS_PER_SECOND / file.dsdRate
            consumedPerChannel += perChannel
            trackOutput.emitPcm(pcm, bytes, timeUs)
            return
        }
        val conv = converter ?: return
        val mix = downmix ?: return
        val outputs = perChannel / conv.bytesPerOutput + 1
        if (floats.size < outputs * channelCount) floats = FloatArray(outputs * channelCount)
        var produced = 0
        for (ch in 0 until channelCount) {
            produced = if (blockStride > 0) {
                channels[ch].process(src, ch * blockStride, perChannel, 1, floats, ch, channelCount)
            } else {
                channels[ch].process(src, ch, perChannel, channelCount, floats, ch, channelCount)
            }
        }
        val frameBytes = mix.outChannels * 3
        if (pcm.size < produced * frameBytes) pcm = ByteArray(produced * frameBytes)
        val frame = FloatArray(channelCount)
        var o = 0
        for (i in 0 until produced) {
            System.arraycopy(floats, i * channelCount, frame, 0, channelCount)
            o += mix.write(frame, pcm, o)
        }
        val timeUs = consumedPerChannel * 8 * C.MICROS_PER_SECOND / file.dsdRate
        consumedPerChannel += perChannel
        trackOutput.emitPcm(pcm, o, timeUs)
    }

    private fun parseHeader(input: ExtractorInput, seekPosition: PositionHolder): Int {
        input.resetPeekPosition()
        val file = try {
            DsdFileInfo.parse({ n -> input.readBytes(n) }, { n -> input.skipFully(n.toInt()) }, { input.position })
        } catch (error: ApeException) {
            throw ParserException.createForUnsupportedContainerFeature(error.message)
        }
        val conv = try {
            DsdToPcm(file.dsdRate)
        } catch (error: IllegalArgumentException) {
            throw ParserException.createForUnsupportedContainerFeature(error.message)
        }
        info = file
        converter = conv
        channels = Array(file.channels) { conv.Channel() }
        val mix = Downmix(file.roles)
        downmix = mix
        if (file.dst) dst = DstDecoder(file.channels, file.dsdRate)
        val trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
        trackOutput.format(
            if (file.channels <= 2) DsdFormat.of(file.dsdRate, file.channels)
            else pcmFormat(mix.outChannels, conv.outRate, C.ENCODING_PCM_24BIT, 3),
        )
        track = trackOutput
        output.seekMap(DsdSeekMap(file))
        output.endTracks()
        consumedPerChannel = 0
        dstFrameIndex = 0
        seekPosition.position = file.dataStart
        return Extractor.RESULT_SEEK
    }

    override fun seek(position: Long, timeUs: Long) {
        val file = info
        channels.forEach { it.reset() }
        if (position == 0L || file == null) {
            info = null
            track = null
            return
        }
        val offset = (position - file.dataStart).coerceAtLeast(0)
        when {
            file.container == DsdFileInfo.Container.DSF -> consumedPerChannel = offset / file.channels
            file.dst -> {
                dstFrameIndex = timeUs * 75 / C.MICROS_PER_SECOND
                needResync = true
            }
            else -> consumedPerChannel = offset / file.channels
        }
    }

    override fun release() = Unit

    private class DsdSeekMap(private val file: DsdFileInfo) : SeekMap {
        override fun isSeekable() = true
        override fun getDurationUs() = file.durationUs
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val bytesPerSecond = file.dsdRate / 8L
            return when {
                file.container == DsdFileInfo.Container.DSF -> {
                    val block = (timeUs * bytesPerSecond / C.MICROS_PER_SECOND / file.blockSize)
                    val maxBlock = ((file.dataEnd - file.dataStart) / (file.blockSize.toLong() * file.channels) - 1).coerceAtLeast(0)
                    val b = block.coerceIn(0, maxBlock)
                    SeekMap.SeekPoints(SeekPoint(b * file.blockSize * C.MICROS_PER_SECOND / bytesPerSecond, file.dataStart + b * file.blockSize * file.channels))
                }
                file.dst -> {
                    val duration = file.durationUs.coerceAtLeast(1)
                    val fraction = (timeUs.toDouble() / duration).coerceIn(0.0, 1.0)
                    val position = file.dataStart + ((file.dataEnd - file.dataStart) * fraction).toLong()
                    SeekMap.SeekPoints(SeekPoint(timeUs, if (timeUs <= 0) file.dataStart else position))
                }
                else -> {
                    val unit = 4704L
                    val step = (timeUs * bytesPerSecond / C.MICROS_PER_SECOND / unit)
                    val maxStep = ((file.dataEnd - file.dataStart) / (unit * file.channels) - 1).coerceAtLeast(0)
                    val s = step.coerceIn(0, maxStep)
                    SeekMap.SeekPoints(SeekPoint(s * unit * C.MICROS_PER_SECOND / bytesPerSecond, file.dataStart + s * unit * file.channels))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// SACD ISO
// ---------------------------------------------------------------------------------------------

@OptIn(UnstableApi::class)
class SacdIsoExtractor : Extractor {
    private lateinit var output: ExtractorOutput
    private var track: TrackOutput? = null
    private var disc: SacdDisc? = null
    private var converter: DsdToPcm? = null
    private var channels: Array<DsdToPcm.Channel> = emptyArray()
    private var downmix: Downmix? = null
    private var dst: DstDecoder? = null
    private var lastFrameUs = -1L
    private val sectors = ByteArray(SacdIso.SECTOR * READ_SECTORS)
    private var dsd = ByteArray(0)
    private var floats = FloatArray(0)
    private var pcm = ByteArray(0)
    private val assembler = SacdFrameAssembler { data, length, timeUs -> onFrame(data, length, timeUs) }
    private var pendingOutput: TrackOutput? = null

    override fun sniff(input: ExtractorInput): Boolean {
        if (!input.advancePeekPosition((SacdIso.MASTER_TOC * SacdIso.SECTOR).toInt(), true)) return false
        val id = ByteArray(8)
        if (!input.peekFully(id, 0, 8, true)) return false
        return SacdIso.isMasterToc(id)
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val sacd = disc ?: return parseHeader(input, seekPosition)
        val trackOutput = track ?: return Extractor.RESULT_END_OF_INPUT
        val end = sacd.endLsn * SacdIso.SECTOR
        val position = input.position
        if (position >= end) {
            pendingOutput = trackOutput
            assembler.flush()
            return Extractor.RESULT_END_OF_INPUT
        }
        if (position % SacdIso.SECTOR != 0L) {
            seekPosition.position = (position / SacdIso.SECTOR + 1) * SacdIso.SECTOR
            return Extractor.RESULT_SEEK
        }
        val count = minOf(READ_SECTORS.toLong(), (end - position) / SacdIso.SECTOR).toInt()
        val got = input.readUpTo(sectors, 0, count * SacdIso.SECTOR)
        val whole = got / SacdIso.SECTOR
        pendingOutput = trackOutput
        for (s in 0 until whole) assembler.sector(sectors, s * SacdIso.SECTOR)
        if (whole < count) {
            assembler.flush()
            return Extractor.RESULT_END_OF_INPUT
        }
        return Extractor.RESULT_CONTINUE
    }

    private fun onFrame(data: ByteArray, length: Int, timeUs: Long) {
        val sacd = disc ?: return
        val trackOutput = pendingOutput ?: return
        val decoder = dst
        val frameDsd: ByteArray
        val frameLength: Int
        if (decoder != null) {
            if (dsd.size < decoder.frameBytes) dsd = ByteArray(decoder.frameBytes)
            try {
                decoder.decode(data, 0, length, dsd)
            } catch (error: ApeException) {
                java.util.Arrays.fill(dsd, 0, decoder.frameBytes, DsdToPcm.SILENCE)
            }
            frameDsd = dsd
            frameLength = decoder.frameBytes
        } else {
            frameDsd = data
            frameLength = length - length % sacd.channels
        }
        val perChannel = frameLength / sacd.channels
        if (perChannel <= 0) return
        val stamp = if (timeUs >= 0) timeUs else if (lastFrameUs >= 0) lastFrameUs + FRAME_US else 0L
        lastFrameUs = stamp
        if (sacd.channels <= 2) {
            val bytes = DsdFormat.packedBytes(perChannel, sacd.channels)
            if (pcm.size < bytes) pcm = ByteArray(bytes)
            DsdFormat.pack(frameDsd, perChannel, sacd.channels, blockStride = 0, out = pcm)
            trackOutput.emitPcm(pcm, bytes, stamp)
            return
        }
        val conv = converter ?: return
        val mix = downmix ?: return
        val outputs = perChannel / conv.bytesPerOutput + 1
        if (floats.size < outputs * sacd.channels) floats = FloatArray(outputs * sacd.channels)
        var produced = 0
        for (ch in 0 until sacd.channels) {
            produced = channels[ch].process(frameDsd, ch, perChannel, sacd.channels, floats, ch, sacd.channels)
        }
        val frameBytes = mix.outChannels * 3
        if (pcm.size < produced * frameBytes) pcm = ByteArray(produced * frameBytes)
        val frame = FloatArray(sacd.channels)
        var o = 0
        for (i in 0 until produced) {
            System.arraycopy(floats, i * sacd.channels, frame, 0, sacd.channels)
            o += mix.write(frame, pcm, o)
        }
        trackOutput.emitPcm(pcm, o, stamp)
    }

    private fun parseHeader(input: ExtractorInput, seekPosition: PositionHolder): Int {
        input.resetPeekPosition()
        val cache = HashMap<Long, ByteArray>()
        val readSectors: (Long, Int) -> ByteArray = { lsn, count ->
            val out = ByteArray(count * SacdIso.SECTOR)
            for (i in 0 until count) {
                val s = lsn + i
                val sector = cache[s] ?: run {
                    val at = s * SacdIso.SECTOR
                    if (at < input.position) throw ApeException("SACD 目录顺序异常")
                    input.skipFully((at - input.position).toInt())
                    input.readBytes(SacdIso.SECTOR).also { cache[s] = it }
                }
                System.arraycopy(sector, 0, out, i * SacdIso.SECTOR, SacdIso.SECTOR)
            }
            out
        }
        val parsed = try {
            SacdIso.parse(readSectors)
        } catch (error: ApeException) {
            throw ParserException.createForUnsupportedContainerFeature(error.message)
        }
        disc = parsed
        val conv = DsdToPcm(SacdIso.DSD_RATE)
        converter = conv
        channels = Array(parsed.channels) { conv.Channel() }
        val mix = Downmix(parsed.roles)
        downmix = mix
        dst = if (parsed.dst) DstDecoder(parsed.channels, SacdIso.DSD_RATE) else null
        val trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
        trackOutput.format(
            if (parsed.channels <= 2) DsdFormat.of(SacdIso.DSD_RATE, parsed.channels)
            else pcmFormat(mix.outChannels, conv.outRate, C.ENCODING_PCM_24BIT, 3),
        )
        track = trackOutput
        output.seekMap(SacdSeekMap(parsed))
        output.endTracks()
        assembler.reset()
        lastFrameUs = -1
        seekPosition.position = parsed.startLsn * SacdIso.SECTOR
        return Extractor.RESULT_SEEK
    }

    override fun seek(position: Long, timeUs: Long) {
        assembler.reset()
        channels.forEach { it.reset() }
        lastFrameUs = -1
        if (position == 0L) {
            disc = null
            track = null
        }
    }

    override fun release() = Unit

    private class SacdSeekMap(private val disc: SacdDisc) : SeekMap {
        override fun isSeekable() = true
        override fun getDurationUs() = disc.durationUs
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val track = disc.tracks.lastOrNull { it.startUs <= timeUs } ?: disc.tracks.first()
            if (timeUs <= track.startUs) {
                return SeekMap.SeekPoints(SeekPoint(track.startUs, track.startLsn * SacdIso.SECTOR))
            }
            val fraction = ((timeUs - track.startUs).toDouble() / track.durationUs.coerceAtLeast(1)).coerceIn(0.0, 1.0)
            val lsn = track.startLsn + (track.lengthLsn * fraction).toLong()
            return SeekMap.SeekPoints(SeekPoint(timeUs, lsn * SacdIso.SECTOR))
        }
    }

    private companion object {
        const val READ_SECTORS = 16
        const val FRAME_US = 1_000_000L / SacdIso.FRAMES_PER_SECOND
    }
}
