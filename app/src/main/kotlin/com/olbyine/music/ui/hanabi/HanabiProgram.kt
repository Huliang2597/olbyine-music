// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火的编排：歌词 → 段落 → 镜头（每个镜头挑一个预设），段落间转场，镜头内的世界上升 / 旋转 / 镜头运动时间线。
// 移植自 paragraphStructure.ts / hanabi/program.ts / hanabiProgram.ts / hanabiTransitions.ts / hanabiSceneFrames.ts / timeline.ts。
package com.olbyine.music.ui.hanabi

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 歌词（秒）

internal class HWord(val text: String, val start: Double, val end: Double)

internal class HLine(
    val text: String,
    val start: Double,
    val end: Double,
    val words: List<HWord>,
    val isChorus: Boolean = false,
) {
    val renderEnd: Double get() = max(end, words.lastOrNull()?.end ?: end)
}

internal class TextSeg(val start: Int, val end: Int, val text: String, val wordLike: Boolean)

/** 按 ICU 规则分词（中日文走词典）。 */
internal fun segmentText(text: String): List<TextSeg> {
    if (text.isEmpty()) return emptyList()
    val it = android.icu.text.BreakIterator.getWordInstance()
    it.setText(text)
    val out = ArrayList<TextSeg>()
    var start = it.first()
    var end = it.next()
    while (end != android.icu.text.BreakIterator.DONE) {
        val status = it.ruleStatus
        val piece = text.substring(start, end)
        val wordLike = status >= android.icu.text.BreakIterator.WORD_NUMBER || piece.any { c -> c.isLetterOrDigit() }
        out += TextSeg(start, end, piece, wordLike)
        start = end
        end = it.next()
    }
    return out
}

/** 按字素切分（emoji / 组合字符算一个）。 */
internal fun graphemes(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val it = android.icu.text.BreakIterator.getCharacterInstance()
    it.setText(text)
    val out = ArrayList<String>()
    var start = it.first()
    var end = it.next()
    while (end != android.icu.text.BreakIterator.DONE) {
        out += text.substring(start, end)
        start = end
        end = it.next()
    }
    return out
}

// ---------------------------------------------------------------------------------------------
// 段落结构

internal enum class ParagraphKind { breath, verse, lift, chorus, `break`, outro }

private class StructureLine(val sourceIndex: Int, val line: HLine, val renderEndTime: Double)

private fun median(values: List<Double>): Double {
    if (values.isEmpty()) return 0.5
    val s = values.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2 else s[m]
}

private fun buildStructure(lines: List<HLine>) = lines.mapIndexed { i, line ->
    StructureLine(i, line, max(line.start, min(line.renderEnd, lines.getOrNull(i + 1)?.start ?: Double.POSITIVE_INFINITY)))
}

private fun gapThreshold(lines: List<HLine>): Double {
    val gaps = (1 until lines.size).map { i -> lines[i].start - min(lines[i - 1].renderEnd, lines[i].start) }.filter { it > 0 }
    return clamp(median(gaps) * 2.5, 1.25, 3.5)
}

private fun splitOversized(draft: List<StructureLine>): List<List<StructureLine>> {
    val out = ArrayList<List<StructureLine>>()
    var remaining = draft
    var guard = 0
    while (remaining.size > 6 || (remaining.size > 1 && remaining.last().renderEndTime - remaining[0].line.start > 18)) {
        if (guard++ > 1000) break
        var best = -1
        var bestGap = Double.NEGATIVE_INFINITY
        for (k in 2 until remaining.size - 1) {
            val gap = remaining[k].line.start - remaining[k - 1].renderEndTime
            if (gap > bestGap) { bestGap = gap; best = k }
        }
        val split = max(1, if (best >= 0) best else min(4, remaining.size - 1))
        out += splitOversized(remaining.subList(0, split))
        remaining = remaining.subList(split, remaining.size)
    }
    out += remaining
    return out
}

private fun draftParagraphs(lines: List<StructureLine>, threshold: Double): List<List<StructureLine>> {
    val drafts = ArrayList<List<StructureLine>>()
    var current = ArrayList<StructureLine>()
    lines.forEachIndexed { i, line ->
        val prev = lines.getOrNull(i - 1)
        if (prev != null && line.line.start - prev.renderEndTime >= threshold && current.isNotEmpty()) {
            drafts += splitOversized(current)
            current = ArrayList()
        }
        current += line
    }
    if (current.isNotEmpty()) drafts += splitOversized(current)
    return drafts
}

private val PUNCT = Regex("[!?！？…]")

private fun classifyParagraph(lines: List<StructureLine>, index: Int, total: Int): ParagraphKind {
    if (lines.any { it.line.isChorus }) return ParagraphKind.chorus
    if (index == total - 1) return ParagraphKind.outro
    val duration = lines.last().renderEndTime - lines[0].line.start
    val words = lines.sumOf { l -> segmentText(l.line.text).count { it.wordLike } }
    val punct = lines.sumOf { PUNCT.findAll(it.line.text).count() }
    if (duration <= 3.5 || words <= 3) return ParagraphKind.breath
    if (punct >= 2 || words / max(duration, 1.0) > 2.5) return ParagraphKind.lift
    return ParagraphKind.verse
}

// ---------------------------------------------------------------------------------------------
// 镜头

internal class Slice(val lineIndex: Int, val startOffset: Int, val endOffset: Int)

internal class Shot(
    val id: String,
    val kind: String,
    val slices: List<Slice>,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
    val isBridge: Boolean,
)

internal enum class TransitionKind { ascend, flash, bloom }

internal class TransitionOut(val kind: TransitionKind, val startTime: Double, val endTime: Double)

internal class Paragraph(
    val index: Int,
    val kind: ParagraphKind,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
    val shots: List<Shot>,
    val transitionOut: TransitionOut?,
)

internal class HanabiProgram(
    val seed: String,
    val duration: Double,
    val paragraphs: List<Paragraph>,
    val lines: List<HLine>,
) {
    fun paragraphAt(time: Double): Int {
        for (i in paragraphs.indices.reversed()) if (time >= paragraphs[i].startTime) return i
        return 0
    }
}

private const val BRIDGE_GAP = 3.0
private const val MAX_CHARS = 18
private const val MAX_LINE_SECONDS = 6.0
private const val BRIDGE_TAIL = 0.6
private val BRIDGE_FAMILIES = setOf("senrin", "uchiage", "kiku", "shakudama")

private class Located(val word: HWord, val start: Int, val end: Int)

private fun locateWords(line: HLine): List<Located>? {
    val out = ArrayList<Located>()
    var cursor = 0
    for (w in line.words) {
        if (w.text.isEmpty()) continue
        val i = line.text.indexOf(w.text, cursor)
        if (i < 0) return null
        out += Located(w, i, i + w.text.length)
        cursor = i + w.text.length
    }
    return out.ifEmpty { null }
}

private class Segment(val startOffset: Int, val endOffset: Int, val startTime: Double, val endTime: Double)

private fun segmentLine(line: HLine): List<Segment> {
    val located = locateWords(line)
    if (located != null && located.size >= 2) return located.map { Segment(it.start, it.end, it.word.start, it.word.end) }
    val merged = ArrayList<IntArray>()
    for (p in segmentText(line.text)) {
        val last = merged.lastOrNull()
        if (last != null && p.text.none { it.isLetterOrDigit() }) last[1] = p.end else merged += intArrayOf(p.start, p.end)
    }
    val length = max(line.text.length, 1).toDouble()
    fun timeAt(o: Int) = line.start + (line.end - line.start) * (o / length)
    return merged.map { Segment(it[0], it[1], timeAt(it[0]), timeAt(it[1])) }
}

/** 截取一行的 [start, end) 字符段，字时间按比例切。 */
internal fun sliceLine(line: HLine, startOffset: Int, endOffset: Int): HLine {
    val text = line.text
    val s = startOffset.coerceIn(0, text.length)
    val e = endOffset.coerceIn(s, text.length)
    if (s == 0 && e == text.length) return line
    val located = locateWords(line) ?: listOf(Located(HWord(text, line.start, line.end), 0, text.length))
    val words = ArrayList<HWord>()
    for (l in located) {
        val from = max(l.start, s)
        val to = min(l.end, e)
        if (to <= from) continue
        val span = max(l.end - l.start, 1).toDouble()
        val d = l.word.end - l.word.start
        words += HWord(text.substring(from, to), l.word.start + d * ((from - l.start) / span), l.word.start + d * ((to - l.start) / span))
    }
    val full = text.substring(s, e)
    if (words.isEmpty()) {
        val length = max(text.length, 1).toDouble()
        words += HWord(full, line.start + (line.end - line.start) * (s / length), line.start + (line.end - line.start) * (e / length))
    }
    return HLine(full, words.first().start, words.last().end, words, line.isChorus)
}

internal fun shotLine(lines: List<HLine>, slices: List<Slice>): HLine? {
    val parts = slices.mapNotNull { sl -> lines.getOrNull(sl.lineIndex)?.let { sliceLine(it, sl.startOffset, sl.endOffset) } }
        .filter { it.text.isNotBlank() }
    if (parts.isEmpty()) return null
    if (parts.size == 1) return parts[0]
    val words = ArrayList<HWord>()
    parts.forEachIndexed { i, part ->
        if (i > 0) {
            val gapAt = words.last().end
            words += HWord(" ", gapAt, max(gapAt, part.start))
        }
        words += part.words
    }
    return HLine(words.joinToString("") { it.text }, parts[0].start, parts.maxOf { it.end }, words, parts[0].isChorus)
}

private class LinePiece(val slice: Slice, val startTime: Double, val lyricEndTime: Double)

private fun splitLine(u: StructureLine): List<LinePiece> {
    val line = u.line
    val text = line.text
    val whole = listOf(LinePiece(Slice(u.sourceIndex, 0, text.length), line.start, u.renderEndTime))
    val count = graphemes(text).count { it.isNotBlank() }
    val duration = line.end - line.start
    if (count <= MAX_CHARS && duration <= MAX_LINE_SECONDS) return whole
    val segs = segmentLine(line)
    val pieces = minOf(3, segs.size, max(2, ceil(max(count.toDouble() / MAX_CHARS, duration / MAX_LINE_SECONDS)).toInt()))
    if (pieces < 2) return whole
    val cuts = ArrayList<Int>()
    var after = -1
    for (k in 1 until pieces) {
        val target = text.length * k.toDouble() / pieces
        var best = -1
        for (j in after + 1..segs.size - 1 - (pieces - k)) {
            val off = segs[j + 1].startOffset
            if (best < 0 || abs(off - target) < abs(segs[best + 1].startOffset - target)) best = j
        }
        if (best < 0) break
        cuts += best
        after = best
    }
    if (cuts.isEmpty()) return whole
    val bounds = listOf(-1) + cuts + (segs.size - 1)
    return (0 until bounds.size - 1).map { k ->
        val first = segs[bounds[k] + 1]
        val last = segs[bounds[k + 1]]
        val isFirst = k == 0
        val isLast = k == bounds.size - 2
        LinePiece(
            Slice(u.sourceIndex, if (isFirst) 0 else first.startOffset, if (isLast) text.length else segs[bounds[k + 1] + 1].startOffset),
            if (isFirst) line.start else first.startTime,
            if (isLast) u.renderEndTime else last.endTime,
        )
    }
}

private class Planned(val slices: List<Slice>, val startTime: Double, val endTime: Double, val lyricEndTime: Double, val isBridge: Boolean)

private fun planShots(lines: List<StructureLine>, pStart: Double, pEnd: Double): List<Planned> {
    val pieces = lines.flatMap { splitLine(it) }
    val shots = ArrayList<Planned>()
    var cursor = if (pieces.isNotEmpty()) min(pStart, pieces[0].startTime) else pStart
    pieces.forEachIndexed { i, piece ->
        val start = cursor
        val nextStart = max(pieces.getOrNull(i + 1)?.startTime ?: pEnd, start + 0.05)
        val lyricEnd = piece.lyricEndTime
        if (i < pieces.size - 1 && nextStart - lyricEnd >= BRIDGE_GAP) {
            val end = max(start + 0.05, lyricEnd + BRIDGE_TAIL)
            shots += Planned(listOf(piece.slice), start, end, lyricEnd, false)
            shots += Planned(emptyList(), end, nextStart, nextStart, true)
        } else {
            val end = if (i < pieces.size - 1) nextStart else max(nextStart, lyricEnd)
            shots += Planned(listOf(piece.slice), start, end, min(lyricEnd, end), false)
        }
        cursor = shots.last().endTime
    }
    if (pieces.isEmpty() && pEnd > pStart) shots += Planned(emptyList(), pStart, pEnd, pEnd, true)
    return shots
}

private fun closeTail(shots: List<Planned>, endTime: Double): List<Planned> {
    val last = shots.lastOrNull() ?: return shots
    if (last.isBridge || endTime - last.lyricEndTime < BRIDGE_GAP) return shots
    val end = max(last.startTime + 0.05, last.lyricEndTime + BRIDGE_TAIL)
    return shots.dropLast(1) + Planned(last.slices, last.startTime, end, last.lyricEndTime, false) +
        Planned(emptyList(), end, endTime, endTime, true)
}

private fun splitLongBridges(shots: List<Planned>): List<Planned> = shots.flatMap { shot ->
    val length = shot.endTime - shot.startTime
    if (!shot.isBridge || length <= 10) listOf(shot) else {
        val count = max(2, (length / 7).roundToInt())
        (0 until count).map { i ->
            val s = shot.startTime + length * i / count
            val e = if (i == count - 1) shot.endTime else shot.startTime + length * (i + 1) / count
            Planned(emptyList(), s, e, e, true)
        }
    }
}

private fun moodsOf(kind: ParagraphKind): List<Mood>? = when (kind) {
    ParagraphKind.chorus, ParagraphKind.lift -> listOf(Mood.loud, Mood.neutral)
    ParagraphKind.verse -> listOf(Mood.neutral, Mood.quiet)
    ParagraphKind.breath, ParagraphKind.outro -> listOf(Mood.quiet, Mood.neutral)
    ParagraphKind.`break` -> null
}

internal val PROFILES: Map<String, HanabiProfile> by lazy { HANABI_CATALOG.associateBy { it.kind } }
internal fun profileOf(kind: String) = PROFILES[kind] ?: HANABI_CATALOG[0]

private class Chain(var recent: List<String> = emptyList(), var family: String? = null)

private fun castShot(seed: String, pIndex: Int, sIndex: Int, kind: ParagraphKind, isBridge: Boolean, chain: Chain, pool: List<HanabiProfile>): String {
    var candidates = pool.map { it.kind }
    fun narrow(keep: (String) -> Boolean) {
        val next = candidates.filter(keep)
        if (next.isNotEmpty()) candidates = next
    }
    val moods = moodsOf(kind)
    if (isBridge) narrow { profileOf(it).family in BRIDGE_FAMILIES }
    if (moods != null) narrow { profileOf(it).mood in moods }
    narrow { it !in chain.recent }
    chain.family?.let { f -> narrow { profileOf(it).family != f } }
    val rng = Rng("$seed:$pIndex:$sIndex:hanabi-cast")
    return candidates[floor(rng() * candidates.size).toInt().coerceAtMost(candidates.size - 1)]
}

private fun chooseTransition(seed: String, pIndex: Int, previous: TransitionKind?): TransitionKind {
    var hash = 0
    for (c in "$seed:$pIndex:hanabi-transition") hash = hash * 31 + c.code
    val roll = abs(hash)
    if (previous != TransitionKind.ascend && roll % 2 == 0) return TransitionKind.ascend
    val choices = TransitionKind.entries.filter { it != previous && it != TransitionKind.ascend }
    return choices[(roll shr 1) % choices.size]
}

internal fun transitionDuration(kind: TransitionKind, gap: Double) = if (kind == TransitionKind.flash)
    min(0.5, max(0.28, if (gap > 0) gap * 0.4 else 0.35)) else min(1.1, max(0.5, if (gap > 0) gap * 0.6 else 0.8))

/**
 * 编译整首歌。[pool] 是可选的预设（按家族筛选时只传一个家族），[duration] 是歌曲时长（秒，未知时传 0）。
 */
internal fun compileHanabi(lines: List<HLine>, seed: String, duration: Double, pool: List<HanabiProfile>): HanabiProgram {
    class Plan(val lines: List<StructureLine>, val kind: ParagraphKind, val start: Double, val end: Double, val lyricEnd: Double)
    val plans = ArrayList<Plan>()
    val total: Double
    if (lines.isEmpty()) {
        total = max(1.0, if (duration > 0) duration else 480.0)
        val count = max(1, (total / 28).roundToInt())
        for (i in 0 until count) {
            val s = total * i / count
            val e = if (i == count - 1) total else total * (i + 1) / count
            plans += Plan(emptyList(), ParagraphKind.`break`, s, e, e)
        }
    } else {
        val structure = buildStructure(lines)
        val drafts = draftParagraphs(structure, gapThreshold(lines))
        val lyricEnd = structure.maxOf { it.renderEndTime }
        total = max(lyricEnd, duration)
        val firstStart = structure[0].line.start
        val intro = firstStart >= BRIDGE_GAP
        if (intro) plans += Plan(emptyList(), ParagraphKind.`break`, 0.0, firstStart, firstStart)
        drafts.forEachIndexed { i, d ->
            val next = drafts.getOrNull(i + 1)
            plans += Plan(
                d, classifyParagraph(d, i, drafts.size),
                if (i == 0 && !intro) min(0.0, firstStart) else d[0].line.start,
                next?.get(0)?.line?.start ?: total,
                d.last().renderEndTime,
            )
        }
    }
    val chain = Chain()
    var previous: TransitionKind? = null
    val paragraphs = plans.mapIndexed { index, plan ->
        val planned = splitLongBridges(closeTail(planShots(plan.lines, plan.start, plan.end), plan.end))
        val shots = planned.mapIndexed { si, shot ->
            val kind = castShot(seed, index, si, plan.kind, shot.isBridge, chain, pool)
            chain.recent = (chain.recent + kind).takeLast(6)
            chain.family = profileOf(kind).family
            Shot("p$index-hb$si", kind, shot.slices, shot.startTime, shot.endTime, shot.lyricEndTime, shot.isBridge)
        }
        val next = plans.getOrNull(index + 1)
        val out = next?.let {
            val kind = chooseTransition(seed, index, previous)
            previous = kind
            val gap = it.start - plan.lyricEnd
            TransitionOut(kind, max(plan.start, plan.end - transitionDuration(kind, gap)), plan.end)
        }
        Paragraph(index, plan.kind, plan.start, plan.end, plan.lyricEnd, shots, out)
    }
    return HanabiProgram(seed, total, paragraphs, lines)
}

// ---------------------------------------------------------------------------------------------
// 段落转场

internal fun easeSeptic(v: Double): Double {
    val t = clamp01(v)
    return t.pow(4) * (35 + t * (-84 + t * (70 - 20 * t)))
}
private fun easeSepticIntegral(t: Double) = t.pow(5) * (7 + t * (-14 + t * (10 - 2.5 * t)))

internal class LayerFrame(
    val index: Int,
    val alpha: Double = 1.0,
    val scale: Double = 1.0,
    val blur: Double = 0.0,
    val y: Double = 0.0,
    val rotation: Double = 0.0,
)

private fun launchCurve(p: Double) = if (p <= 0) 0.0 else if (p >= 1) 1 + 2 * (p - 1) else p * p * p * (2 - p)

private fun transitionFrame(kind: TransitionKind, exit: Boolean, progress: Double): LayerFrame {
    val p = max(0.0, if (exit) progress else min(1.0, progress))
    return when (kind) {
        TransitionKind.ascend -> if (exit) {
            val e = launchCurve(p)
            LayerFrame(-1, alpha = 1 - 0.7 * easeSeptic((p - 0.5) / 0.5), blur = 10 * min(e, 1.0), y = 0.32 * e, rotation = 0.55 * e)
        } else {
            val k = launchCurve(1 - p)
            LayerFrame(-1, alpha = 1 - 0.7 * k, blur = 10 * k, y = -0.26 * k, rotation = -0.5 * k)
        }
        TransitionKind.flash -> {
            val near = if (exit) easeSeptic(p) else 1 - easeSeptic(p)
            LayerFrame(-1, alpha = 1 - 0.55 * near * near, scale = 1 + 0.05 * near, blur = 9 * near * near, rotation = (if (exit) 0.12 else -0.12) * near)
        }
        TransitionKind.bloom -> if (exit) {
            val e = easeSeptic(p)
            LayerFrame(-1, alpha = 1 - e, scale = 1 + 0.18 * e, blur = 5 * e, rotation = 0.3 * e)
        } else {
            val k = 1 - easeSeptic(p)
            LayerFrame(-1, alpha = 1 - k, scale = 1 - 0.08 * k, blur = 4 * k, rotation = -0.25 * k)
        }
    }
}

private fun exitFrameOf(program: HanabiProgram, index: Int, time: Double, beyond: Boolean = false): LayerFrame {
    val out = program.paragraphs.getOrNull(index)?.transitionOut
    if (out == null || time < out.startTime) return LayerFrame(index)
    val progress = (time - out.startTime) / max(out.endTime - out.startTime, 1e-3)
    val f = transitionFrame(out.kind, true, if (beyond) progress else min(progress, 1.0))
    return LayerFrame(index, f.alpha, f.scale, f.blur, f.y, f.rotation)
}

/** 某一时刻要画的段落层（转场时前一段还在退场）。 */
internal fun sceneFrames(program: HanabiProgram, time: Double): List<LayerFrame> {
    if (program.paragraphs.isEmpty()) return emptyList()
    val active = program.paragraphAt(time)
    val paragraph = program.paragraphs[active]
    val current = exitFrameOf(program, active, time)
    val prevOut = if (active > 0) program.paragraphs[active - 1].transitionOut else null
    if (prevOut != null) {
        val (lo, hi) = if (prevOut.kind == TransitionKind.flash) 0.2 to 0.45 else 0.4 to 0.9
        val enterDuration = clamp(prevOut.endTime - prevOut.startTime, lo, hi)
        val progress = (time - paragraph.startTime) / enterDuration
        if (progress in 0.0..<1.0) {
            val enter = transitionFrame(prevOut.kind, false, progress)
            val weight = smooth01(progress)
            val layers = ArrayList<LayerFrame>(2)
            val leaving = exitFrameOf(program, active - 1, time, true)
            if (leaving.alpha * (1 - weight) > 0.002) {
                layers += LayerFrame(active - 1, leaving.alpha * (1 - weight), leaving.scale, leaving.blur, leaving.y, leaving.rotation)
            }
            layers += LayerFrame(
                active, min(enter.alpha, weight) * current.alpha, enter.scale * current.scale,
                max(enter.blur, current.blur), enter.y + current.y, enter.rotation + current.rotation,
            )
            return layers
        }
    }
    return listOf(current)
}

// ---------------------------------------------------------------------------------------------
// 时间线（一个段落 = 一个单元）

internal class TimelineShot(
    val startTime: Double,
    val endTime: Double,
    val firstSung: Double?,
    val lastSungEnd: Double?,
    val isBridge: Boolean,
    val camera: CameraSpec,
)

internal class ShotTiming(
    val start: Double,
    val end: Double,
    val worldY: Double,
    val launchAt: Double,
    val enterAt: Double,
    var exitAt: Double,
    var exitDuration: Double,
    val punchAt: Double,
    val riseFrom: Double,
    val riseTo: Double,
    val drift: Double,
    val spin: Double,
    val spinDrift: Double,
)

internal class CameraOffset(val scale: Double, val rotation: Double, val dx: Double, val dy: Double)

internal const val LAUNCH_DURATION = 0.45

private const val SWING_SHARPNESS = 4
private val SWING_TERMS: DoubleArray = DoubleArray(SWING_SHARPNESS + 1) { k ->
    var b = 1.0
    for (i in 1..k) b = b * (SWING_SHARPNESS - k + i) / i
    b * (if (k % 2 == 0) 1 else -1) / (2 * k + 1)
}
private fun swingPrimitive(u: Double): Double {
    val u2 = u * u
    var power = u
    var sum = 0.0
    for (t in SWING_TERMS) { sum += t * power; power *= u2 }
    return sum
}
private val SWING_HALF = swingPrimitive(1.0)
internal fun easeSwing(v: Double) = 0.5 + swingPrimitive(2 * clamp01(v) - 1) / (2 * SWING_HALF)

internal fun planSpin(durations: List<Double>, amount: Double, direction0: Double, rng: Rng): Pair<DoubleArray, DoubleArray> {
    val angles = DoubleArray(durations.size)
    val drift = DoubleArray(durations.size)
    var direction = direction0
    durations.forEachIndexed { i, d ->
        if (i > 0) {
            val last = i == durations.size - 1
            val roll = rng()
            val reversed = direction != direction0
            if (if (reversed) last || roll < 0.5 else !last && roll < 0.2) direction = -direction
        }
        val cruise = direction * amount * min(0.2, 0.85 / max(d, 0.5))
        drift[i] = cruise
        if (i > 0) {
            val swing = direction * amount * (0.6 + 0.8 * rng())
            angles[i] = angles[i - 1] + (drift[i - 1] * durations[i - 1] + cruise * d) / 2 + swing
        }
    }
    return angles to drift
}

internal class Timeline(
    private val shots: List<TimelineShot>,
    unitEnd: Double,
    private val height: Double,
    riseSpeed: Double,
    private val motion: Double,
    exitStart: Double?,
    spinAngles: DoubleArray,
    spinDrift: DoubleArray,
) {
    val timings: List<ShotTiming>
    private val count = shots.size
    private val mids: DoubleArray

    init {
        fun durationOf(i: Int) = max(shots[i].endTime - shots[i].startTime, 0.05)
        val before = DoubleArray(count) { i -> if (i == 0) 0.0 else min(0.6, 0.45 * durationOf(i - 1)) }
        val after = DoubleArray(count) { i -> if (i == 0) 0.0 else min(0.6, 0.35 * durationOf(i)) }
        val list = ArrayList<ShotTiming>(count)
        var worldY = 0.0
        shots.forEachIndexed { i, shot ->
            if (i > 0) worldY -= clamp(shot.camera.rise, 0.0, 1.2) * riseSpeed * height
            val boundary = shot.startTime
            val sung = shot.firstSung ?: boundary
            var enterAt = if (shot.isBridge) boundary else min(boundary, sung) - 0.4
            if (i > 0) enterAt = maxOf(enterAt, boundary - before[i], list[i - 1].enterAt + 0.1)
            list += ShotTiming(
                shot.startTime, shot.endTime, worldY, enterAt - LAUNCH_DURATION, enterAt, 0.0, 0.0, enterAt + 0.08,
                if (i == 0) 0.0 else boundary - before[i], if (i == 0) 0.0 else boundary + after[i],
                riseSpeed * height * min(0.03, 0.15 / durationOf(i)),
                spinAngles.getOrElse(i) { 0.0 }, spinDrift.getOrElse(i) { 0.0 },
            )
        }
        list.forEachIndexed { i, t ->
            val sungEnd = shots[i].lastSungEnd ?: t.end
            val exitAt: Double
            val exitDuration: Double
            if (i < count - 1) {
                exitAt = clamp(sungEnd, t.end - before[i + 1], t.end - 0.15)
                exitDuration = clamp(t.end + after[i + 1] - exitAt, 0.35, 0.9)
            } else if (exitStart != null) {
                exitAt = min(max(sungEnd, exitStart), unitEnd - 0.2)
                exitDuration = clamp(unitEnd - exitAt, 0.25, 0.7)
            } else {
                exitAt = unitEnd
                exitDuration = 0.5
            }
            t.exitAt = max(exitAt, t.enterAt + 0.3)
            t.exitDuration = exitDuration
        }
        timings = list
        mids = DoubleArray(count) { (list[it].start + list[it].end) / 2 }
    }

    fun shotAt(time: Double): Int {
        var found = 0
        for (i in 0 until count) if (timings[i].start <= time) found = i
        return found
    }

    private inline fun blended(time: Double, value: (Int, Double) -> Double): Double {
        for (i in 1 until count) {
            val t = timings[i]
            if (time >= t.riseFrom && time <= t.riseTo) {
                val k = easeSwing((time - t.riseFrom) / max(t.riseTo - t.riseFrom, 1e-3))
                val a = value(i - 1, time)
                return a + (value(i, time) - a) * k
            }
        }
        return value(shotAt(time), time)
    }

    fun rise(time: Double): Double = if (count == 0) 0.0 else blended(time) { i, t ->
        val tm = timings[i]
        -tm.worldY + tm.drift * (t - (tm.start + tm.end) / 2)
    }

    private fun spinStep(index: Int, time: Double): Double {
        val prev = timings[index - 1]
        val t = timings[index]
        val ramp = max(t.riseTo - t.riseFrom, 1e-3)
        val from = mids[index - 1]
        fun drift(tt: Double): Double {
            val x = (tt - t.riseFrom) / ramp
            val switched = if (x <= 0) 0.0 else if (x >= 1) ramp / 2 + (tt - t.riseTo) else ramp * easeSepticIntegral(x)
            return prev.spinDrift * (tt - from) + (t.spinDrift - prev.spinDrift) * switched
        }
        val swing = t.spin - prev.spin - drift(mids[index])
        return prev.spin + drift(time) + swing * easeSwing((time - t.riseFrom) / ramp)
    }

    fun spin(time: Double): Double {
        if (count == 0) return 0.0
        if (time <= mids[0]) return timings[0].spin + timings[0].spinDrift * (time - mids[0])
        for (i in 1 until count) if (time < mids[i]) return spinStep(i, time)
        val last = timings[count - 1]
        return last.spin + last.spinDrift * (time - mids[count - 1])
    }

    fun camera(time: Double): CameraOffset {
        if (count == 0) return CameraOffset(1.0, 0.0, 0.0, 0.0)
        var scale = blended(time) { i, t ->
            val tm = timings[i]
            1 + shots[i].camera.push * smooth01((t - tm.start) / max(tm.end - tm.start, 0.05))
        }
        val rotation = blended(time) { i, t -> shots[i].camera.roll * motion * sin((t - timings[i].start) * 0.9 + i * 1.3) }
        var dx = 0.0
        var dy = 0.0
        for (i in 0 until count) {
            val age = time - timings[i].punchAt
            val punch = shots[i].camera.punch
            if (age < 0 || age > 0.9 || punch <= 0 || shots[i].isBridge) continue
            val amp = punch * motion * exp(-age / 0.16) * smooth01(age / 0.05)
            dx += amp * 0.012 * height * sin(age * 70 + i)
            dy += amp * 0.016 * height * kotlin.math.cos(age * 55 + i * 2)
            scale *= 1 + amp * 0.03
        }
        return CameraOffset(scale, rotation, dx, dy)
    }
}
