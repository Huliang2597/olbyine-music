// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩：把歌词编译成可随意 seek 的确定性分镜时间线（对应 temperaProgram.ts、temperaRandom.ts、visualizerSeedHash.ts）。
// 段落按时间空档切开，每行按词切成 2~4 词的分镜（或整句一镜），空档编进无歌词的桥接镜头。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 确定性散列（与上游逐位一致：FNV-1a 按 UTF-16 码元，imul 混合）

internal fun tHash(s: String): Long {
    var h = 0x811c9dc5.toInt()
    for (c in s) { h = h xor c.code; h *= 0x01000193 }
    return h.toLong() and 0xffffffffL
}

internal fun tMix(seed: Long, salt: Int): Long = ((seed.toInt() xor salt) * -1640531535).toLong() and 0xffffffffL

internal fun tHash01(seed: Long, index: Int, salt: Int): Double = tMix(seed + (index + 1) * 97, salt) / 4294967296.0

internal fun <T> chooseWithoutRepeat(choices: List<T>, seed: String, previous: T?): T {
    val start = (tHash(seed) % choices.size).toInt()
    for (o in choices.indices) {
        val c = choices[(start + o) % choices.size]
        if (c != previous) return c
    }
    return choices[start]
}

// ---------------------------------------------------------------------------------------------
// 类型

internal class TGraph(val char: String, var startTime: Double, var endTime: Double)

internal class TSegment(
    var text: String,
    val startOffset: Int,
    var endOffset: Int,
    val startTime: Double,
    var endTime: Double,
    val graphemes: MutableList<TGraph>,
    val isWordLike: Boolean,
)

internal class TLine(val sourceIndex: Int, val line: FxLine, val renderEnd: Double, val segments: List<TSegment>)

internal class TCam(val x: Double, val y: Double, val zoom: Double, val rotation: Double)

internal class TFragment(val char: String, val x: Double, val y: Double, val rotation: Double, val scale: Double)

internal class TWatermark(val text: String, val x: Double, val y: Double, val rotation: Double, val scale: Double)

internal val TEMPERA_MOTIFS = listOf("diamonds", "hatch-twin", "band-cross", "poster-diamond", "doodle")

internal class TDecor(
    val motif: String,
    val hatchAngle: Double,
    val crossCount: Int,
    val scribbleSeed: Long,
    val fragments: List<TFragment>,
    val watermark: TWatermark?,
)

internal class TSlice(val lineIndex: Int, val segmentStart: Int, val segmentEnd: Int)

internal class TShot(
    val id: String,
    val kind: String,
    var startTime: Double,
    val endTime: Double,
    /** 本镜最后一个字唱完的时刻（endTime 平铺到下一镜开头，会比歌词晚很多）。 */
    val lyricEndTime: Double,
    val slices: List<TSlice>,
    val isBridge: Boolean,
    val camera: TCam,
    val cameraEnd: TCam,
    /** 本镜图形的行进方向（弧度），相邻镜只小幅转向。 */
    val flowAngle: Double,
    val decor: TDecor,
)

internal const val TR_BLOCK_WIPE = "block-wipe"
internal const val TR_CAMERA_PAN = "camera-pan"
internal const val TR_SHAPE_CARRY = "shape-carry"
internal val TEMPERA_TRANSITIONS = listOf(TR_BLOCK_WIPE, TR_CAMERA_PAN, TR_SHAPE_CARRY)

internal class TTransition(val kind: String, val startTime: Double, val endTime: Double)

internal class TParagraph(
    val id: String,
    val kind: String,
    val startTime: Double,
    val endTime: Double,
    val lines: List<TLine>,
    val shots: List<TShot>,
    val transitionOut: TTransition?,
)

internal class TProgram(val seed: String, val paragraphs: List<TParagraph>, val lines: List<TLine>) {
    val byIndex: Map<Int, TLine> = lines.associateBy { it.sourceIndex }
}

// ---------------------------------------------------------------------------------------------
// 分段

private fun tMedian(values: List<Double>): Double {
    if (values.isEmpty()) return .5
    val s = values.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2 else s[m]
}

internal fun temperaGapThreshold(lines: List<FxLine>): Double {
    val gaps = (1 until lines.size).map { i -> lines[i].start - min(lines[i - 1].renderEnd, lines[i].start) }.filter { it > 0 }
    return (tMedian(gaps) * 2.5).coerceIn(1.25, 3.5)
}

private class TPart(val index: Int, val isWordLike: Boolean)

/** 分词（上游 jieba / BudouX / Intl.Segmenter；这里用 ICU 的词边界）。index 是字符偏移。 */
private fun temperaWordParts(text: String): List<TPart> {
    if (text.isEmpty()) return emptyList()
    val bi = android.icu.text.BreakIterator.getWordInstance()
    bi.setText(text)
    val out = ArrayList<TPart>()
    var s = bi.first()
    var e = bi.next()
    while (e != android.icu.text.BreakIterator.DONE) {
        out += TPart(s, bi.ruleStatus >= android.icu.text.BreakIterator.WORD_NONE_LIMIT)
        s = e
        e = bi.next()
    }
    return out
}

private val WHITESPACE_ONLY = Regex("^\\s+$")

/** 逐词分段，标点粘到前一个词上（零时长的标点改到前一个词的末尾）。 */
internal fun buildTemperaSegments(line: FxLine): List<TSegment> {
    val text = line.text
    if (text.isEmpty()) return emptyList()
    val timeline = lineGraphemes(line)
    val parts = temperaWordParts(text)
    val segments = parts.mapIndexed { i, part ->
        val startOffset = part.index
        val endOffset = parts.getOrNull(i + 1)?.index ?: text.length
        val gs = timeline.filter { g -> g.offset + g.text.length > startOffset && g.offset < endOffset }
            .map { TGraph(it.text, it.start, it.end) }
        TSegment(
            text.substring(startOffset, endOffset), startOffset, endOffset,
            gs.firstOrNull()?.startTime ?: line.start, gs.lastOrNull()?.endTime ?: line.end,
            gs.toMutableList(), part.isWordLike,
        )
    }
    val sticky = ArrayList<TSegment>()
    for (seg in segments) {
        val prev = sticky.lastOrNull()
        if (prev != null && !seg.isWordLike && !WHITESPACE_ONLY.matches(seg.text)) {
            prev.text += seg.text
            prev.endOffset = seg.endOffset
            val tail = prev.endTime
            val merged = seg.graphemes.map { g -> if (g.endTime > g.startTime) g else TGraph(g.char, tail, tail) }
            prev.graphemes += merged
            prev.endTime = max(prev.endTime, merged.maxOfOrNull { it.endTime } ?: prev.endTime)
        } else {
            sticky += TSegment(seg.text, seg.startOffset, seg.endOffset, seg.startTime, seg.endTime, seg.graphemes.toMutableList(), seg.isWordLike)
        }
    }
    return sticky
}

// ---------------------------------------------------------------------------------------------
// 段落

private class TDraft(val lines: List<TLine>)

private fun splitOversized(draft: TDraft): List<TDraft> {
    val out = ArrayList<TDraft>()
    var remaining = draft.lines
    var guard = 0
    while (remaining.size > 6 || (remaining.size > 1 && remaining.last().renderEnd - remaining[0].line.start > 18)) {
        if (guard++ > 1000) break
        var best = -1
        var bestGap = Double.NEGATIVE_INFINITY
        for (k in 2 until remaining.size - 1) {
            val gap = remaining[k].line.start - remaining[k - 1].renderEnd
            if (!gap.isNaN() && gap > bestGap) { bestGap = gap; best = k }
        }
        val split = max(1, if (best >= 0) best else min(4, remaining.size - 1))
        out += TDraft(remaining.subList(0, split))
        remaining = remaining.subList(split, remaining.size)
    }
    out += TDraft(remaining)
    return out
}

private val EXCLAIM = Regex("[!?！？…]")

private fun classifyParagraph(lines: List<TLine>, index: Int, total: Int): String {
    if (lines.any { it.line.isChorus }) return "chorus"
    if (index == total - 1) return "outro"
    val duration = lines.last().renderEnd - lines[0].line.start
    val segs = lines.sumOf { l -> l.segments.count { it.isWordLike } }
    val punct = lines.sumOf { l -> EXCLAIM.findAll(l.line.text).count() }
    if (duration <= 3.5 || segs <= 3) return "breath"
    if (punct >= 2 || segs / max(duration, 1.0) > 2.5) return "lift"
    return "verse"
}

private class TChunk(val lineIndex: Int, val segmentStart: Int, val segmentEnd: Int, val startTime: Double, var endTime: Double, val lyricEndTime: Double)

private fun renderable(s: TSegment) = s.text.trim().isNotEmpty() && s.graphemes.isNotEmpty()

private const val SINGLE_HAN_GLUE_MAX = 3.2

private fun isSingleHan(s: TSegment): Boolean {
    if (!s.isWordLike) return false
    val cp = s.text.codePointCount(0, s.text.length)
    return cp == 1 && Character.UnicodeScript.of(s.text.codePointAt(0)) == Character.UnicodeScript.HAN
}

private fun buildChunks(lines: List<TLine>, seed: String, paragraph: Int, wholeLine: Boolean): List<TChunk> {
    val chunks = ArrayList<TChunk>()
    for (line in lines) {
        val usable = line.segments.withIndex().filter { renderable(it.value) }
        if (usable.isEmpty()) continue
        if (wholeLine) {
            val first = usable.first()
            val last = usable.last()
            val end = max(last.value.endTime, first.value.startTime + .2)
            chunks += TChunk(line.sourceIndex, first.index, last.index + 1, first.value.startTime, end, end)
            continue
        }
        var segStart = usable[0].index
        var start = usable[0].value.startTime
        var words = 0
        for ((order, entry) in usable.withIndex()) {
            words++
            val chunkSeed = tHash("$seed:$paragraph:${line.sourceIndex}:${chunks.size}")
            val target = 2 + floor(tHash01(chunkSeed, 1, 179) * 3).toInt()
            val spent = entry.value.endTime - start
            val isLast = order == usable.size - 1
            if (!isLast && words < target && spent < 2.2) continue
            val next = usable.getOrNull(order + 1)
            if (!isLast && spent < SINGLE_HAN_GLUE_MAX && next != null && isSingleHan(entry.value) && isSingleHan(next.value) &&
                next.value.startOffset == entry.value.endOffset
            ) continue
            val end = max(entry.value.endTime, start + .2)
            chunks += TChunk(line.sourceIndex, segStart, entry.index + 1, start, end, end)
            if (next != null) { segStart = next.index; start = next.value.startTime; words = 0 }
        }
    }
    for (i in chunks.indices) chunks[i].endTime = max(chunks[i].startTime + .2, chunks.getOrNull(i + 1)?.startTime ?: chunks[i].endTime)
    return chunks
}

private fun buildCameraKeys(kind: String, seed: Long, flow: Double): Pair<TCam, TCam> {
    val jx = (tHash01(seed, 1, 11) - .5) * .02
    val jy = (tHash01(seed, 2, 23) - .5) * .02
    val jz = tHash01(seed, 3, 37) * .025
    val jr = (tHash01(seed, 4, 51) - .5) * .012
    val p = temperaProfile(kind)
    val tx = cos(flow) * p.travel
    val ty = sin(flow) * p.travel
    return TCam(-tx / 2 + jx, -ty / 2 + jy, p.zoomStart + jz, jr) to TCam(tx / 2 + jx, ty / 2 + jy, p.zoomEnd + jz, -jr)
}

private val PUNCT_ONLY = Regex("^[\\s\\p{P}\\p{S}]+$")

private fun buildFragments(pool: String, count: Int, seed: Long): List<TFragment> {
    val chars = ArrayList<String>()
    var i = 0
    while (i < pool.length) {
        val cp = pool.codePointAt(i)
        val ch = String(Character.toChars(cp))
        if (ch.trim().isNotEmpty() && !PUNCT_ONLY.matches(ch)) chars += ch
        i += Character.charCount(cp)
    }
    if (chars.isEmpty() || count <= 0) return emptyList()
    return List(count) { k ->
        val ch = chars[floor(tHash01(seed, k, 13) * chars.size).toInt() % chars.size]
        val onLeft = tHash01(seed, k, 29) > .5
        val edge = .03 + tHash01(seed, k, 41) * .13
        TFragment(
            ch, if (onLeft) edge else 1 - edge, .08 + tHash01(seed, k, 53) * .84,
            (tHash01(seed, k, 67) - .5) * .5, .26 + tHash01(seed, k, 71) * .2,
        )
    }
}

private fun buildWatermark(pool: List<String>, seed: Long, allowed: Boolean): TWatermark? {
    val words = pool.map { it.trim() }.filter { it.isNotEmpty() && it.length <= 12 }
    if (!allowed || words.isEmpty() || tHash01(seed, 4, 107) > .62) return null
    return TWatermark(
        words[floor(tHash01(seed, 5, 109) * words.size).toInt() % words.size],
        .28 + tHash01(seed, 6, 113) * .44, .26 + tHash01(seed, 7, 127) * .48,
        (tHash01(seed, 8, 131) - .5) * .5, 2.6 + tHash01(seed, 9, 137) * 1.9,
    )
}

private fun buildDecor(paragraphKind: String, kind: String, key: String, fragmentPool: String, watermarkPool: List<String>, previousMotif: String?): TDecor {
    val seed = tHash(key)
    val motif = chooseWithoutRepeat(TEMPERA_MOTIFS, key, previousMotif)
    val mood = temperaProfile(kind).mood
    val sparse = mood == TMOOD_QUIET || paragraphKind == "break" || paragraphKind == "outro"
    return TDecor(
        motif,
        (tHash01(seed, 1, 83) - .5) * (PI / 2),
        1 + floor(tHash01(seed, 2, 89) * 3).toInt(),
        tMix(seed, 97),
        if (sparse) buildFragments(fragmentPool, 3 + floor(tHash01(seed, 3, 101) * 3).toInt(), seed) else emptyList(),
        buildWatermark(watermarkPool, seed, mood != TMOOD_LOUD),
    )
}

private fun resolveFlow(previous: Double?, seed: Long): Double {
    if (previous == null) {
        val sign = if (tHash01(seed, 6, 71) > .5) 1 else -1
        return sign * PI / 2 + (tHash01(seed, 8, 79) - .5) * .4
    }
    val axis = (if (sin(previous) >= 0) 1 else -1) * PI / 2
    return previous + (axis - previous) * .3 + (tHash01(seed, 7, 73) - .5) * .5
}

private class TCursor(var kind: String?, var motif: String?, var flow: Double?)

private fun buildShots(lines: List<TLine>, song: List<TLine>, kind: String, p: Int, seed: String, cur: TCursor, wholeLine: Boolean): List<TShot> {
    val paragraphEnd = lines.lastOrNull()?.renderEnd ?: 0.0
    val chunks = buildChunks(lines, seed, p, wholeLine)
    val byIndex = lines.associateBy { it.sourceIndex }
    return chunks.mapIndexed { si, chunk ->
        val line = byIndex[chunk.lineIndex]
        val slice = line?.segments?.subList(chunk.segmentStart, chunk.segmentEnd) ?: emptyList()
        val sliceText = slice.joinToString("") { it.text }
        val wordCount = slice.count { it.isWordLike }
        val sparse = kind == "breath" || (kind != "chorus" && wordCount <= 2)
        val moods = when {
            sparse -> intArrayOf(TMOOD_QUIET)
            kind == "chorus" -> intArrayOf(TMOOD_NEUTRAL, TMOOD_LOUD)
            else -> intArrayOf(TMOOD_QUIET, TMOOD_NEUTRAL, TMOOD_LOUD)
        }
        val shotKind = chooseWithoutRepeat(temperaCandidates(moods), "$seed:$p:$si:$sliceText", cur.kind)
        cur.kind = shotKind
        val camSeed = tHash("$seed:$p:$si:camera")
        val flow = resolveFlow(cur.flow, camSeed)
        cur.flow = flow
        val (start, end) = buildCameraKeys(shotKind, camSeed, flow)
        val outside = lines.flatMap { item ->
            if (item.sourceIndex == chunk.lineIndex) item.segments.filterIndexed { i, _ -> i < chunk.segmentStart || i >= chunk.segmentEnd }
            else item.segments
        }
        val pool = outside.ifEmpty { song.flatMap { if (it.sourceIndex == chunk.lineIndex) emptyList() else it.segments } }
        val decor = buildDecor(kind, shotKind, "$seed:$p:$si:decor", pool.joinToString("") { it.text }, pool.filter { it.isWordLike }.map { it.text }, cur.motif)
        cur.motif = decor.motif
        TShot(
            "p$p-s$si", shotKind, chunk.startTime,
            if (si == chunks.size - 1) max(chunk.endTime, paragraphEnd) else chunk.endTime,
            chunk.lyricEndTime, listOf(TSlice(chunk.lineIndex, chunk.segmentStart, chunk.segmentEnd)),
            false, start, end, flow, decor,
        )
    }
}

private const val BRIDGE_MIN_GAP = 1.2
private const val BRIDGE_MAX_LENGTH = 5.0

private fun buildBridges(kind: String, p: Int, seed: String, pool: String, gapStart: Double, gapEnd: Double, cur: TCursor): List<TShot> {
    val gap = gapEnd - gapStart
    if (gap < BRIDGE_MIN_GAP) return emptyList()
    val count = min(3, max(1, ceil(gap / BRIDGE_MAX_LENGTH).toInt()))
    val step = gap / count
    return List(count) { i ->
        val shotKind = chooseWithoutRepeat(temperaCandidates(intArrayOf(TMOOD_QUIET, TMOOD_NEUTRAL)), "$seed:$p:bridge$i", cur.kind)
        cur.kind = shotKind
        val camSeed = tHash("$seed:$p:bridge$i:camera")
        val flow = resolveFlow(cur.flow, camSeed)
        cur.flow = flow
        val (start, end) = buildCameraKeys(shotKind, camSeed, flow)
        val decor = buildDecor(kind, shotKind, "$seed:$p:bridge$i:decor", pool, emptyList(), cur.motif)
        cur.motif = decor.motif
        TShot("p$p-b$i", shotKind, gapStart + step * i, gapStart + step * (i + 1), gapStart + step * (i + 1), emptyList(), true, start, end, flow, decor)
    }
}

internal fun compileTemperaProgram(lines: List<FxLine>, seed: String, wholeLine: Boolean): TProgram {
    val compiled = lines.mapIndexed { i, line ->
        TLine(i, line, max(line.start, min(line.renderEnd, lines.getOrNull(i + 1)?.start ?: Double.POSITIVE_INFINITY)), buildTemperaSegments(line))
    }
    val threshold = temperaGapThreshold(lines)
    val drafts = ArrayList<TDraft>()
    var current = ArrayList<TLine>()
    compiled.forEachIndexed { i, line ->
        val prev = compiled.getOrNull(i - 1)
        val gap = if (prev != null) line.line.start - prev.renderEnd else 0.0
        if (prev != null && gap >= threshold && current.isNotEmpty()) {
            drafts += splitOversized(TDraft(current))
            current = ArrayList()
        }
        current += line
    }
    if (current.isNotEmpty()) drafts += splitOversized(TDraft(current))

    val cur = TCursor(null, null, null)
    var prevTransition: String? = null
    val paragraphs = drafts.mapIndexed { i, draft ->
        val kind = classifyParagraph(draft.lines, i, drafts.size)
        val lyric = buildShots(draft.lines, compiled, kind, i, seed, cur, wholeLine)
        val next = drafts.getOrNull(i + 1)
        val end = draft.lines.last().renderEnd
        val gap = if (next != null) next.lines[0].line.start - end else 0.0
        val bridges = if (next != null) {
            buildBridges(kind, i, seed, draft.lines.joinToString("") { it.line.text }, end, next.lines[0].line.start, cur)
        } else emptyList()
        val tk = if (next != null) chooseWithoutRepeat(TEMPERA_TRANSITIONS, "$seed:$i:transition", prevTransition) else null
        if (tk != null) prevTransition = tk
        val dur = if (next != null) min(1.0, max(.35, max(gap, 0.0) + .3)) else 0.0
        val tEnd = next?.lines?.get(0)?.line?.start ?: end
        TParagraph(
            "tempera-p$i", kind, draft.lines[0].line.start, end, draft.lines, lyric + bridges,
            tk?.let { TTransition(it, max(draft.lines[0].line.start, tEnd - dur), tEnd) },
        )
    }
    paragraphs.forEachIndexed { i, para ->
        val incoming = para.shots.firstOrNull() ?: return@forEachIndexed
        val tr = paragraphs.getOrNull(i - 1)?.transitionOut ?: return@forEachIndexed
        if (tr.kind == TR_BLOCK_WIPE) return@forEachIndexed
        incoming.startTime = min(incoming.startTime, max(tr.startTime, paragraphs[i - 1].endTime))
    }
    return TProgram(seed, paragraphs, compiled)
}

internal fun temperaParagraphAt(program: TProgram, time: Double): Int {
    for (i in program.paragraphs.indices.reversed()) if (time >= program.paragraphs[i].startTime) return i
    return 0
}
