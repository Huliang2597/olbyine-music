// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁：歌词编译成段落 / 分镜时间线（对应 sonnetProgram.ts、sonnetSemantic.ts、sonnetTypographyRoles.ts）。
// 段落按时间空档切开，每段按 ≤4 行、≤6 秒分镜，每镜挑一种排版（不与上一镜重复）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal const val SK_EDITORIAL = "editorial-column"
internal const val SK_IMPACT = "type-impact"
internal const val SK_COLLAGE = "fragment-collage"
internal const val SK_RIBBON = "tracking-ribbon"
internal const val SK_MASK = "mask-reveal"
internal const val SK_POSTER = "poster-blocks"
internal const val SK_QUIET = "quiet-tableau"

internal val SONNET_SHOT_KINDS = listOf(SK_EDITORIAL, SK_IMPACT, SK_COLLAGE, SK_RIBBON, SK_MASK, SK_POSTER, SK_QUIET)

internal const val STR_BLUR = "fast-blur"
internal const val STR_GLITCH = "mono-glitch"
internal const val STR_PULL = "camera-pull"
internal val SONNET_TRANSITION_KINDS = listOf(STR_BLUR, STR_GLITCH, STR_PULL)

internal class SCue(val at: Double, val duration: Double, val accent: Boolean)

internal class SShot(
    val id: String,
    val kind: String,
    val startTime: Double,
    val endTime: Double,
    val lineIndices: List<Int>,
    val cues: List<SCue>,
    val camX: Double,
    val camY: Double,
    val camZoom: Double,
    val camRotation: Double,
)

internal class STransition(val kind: String, val startTime: Double, val endTime: Double)

internal class SParagraph(
    val id: String,
    val kind: String,
    val startTime: Double,
    val endTime: Double,
    val lines: List<TLine>,
    val shots: List<SShot>,
    val transitionOut: STransition?,
)

internal class SProgram(val seed: String, val paragraphs: List<SParagraph>)

private fun sMedian(values: List<Double>): Double {
    if (values.isEmpty()) return .5
    val s = values.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2 else s[m]
}

private fun sonnetSplitOversized(lines: List<TLine>): List<List<TLine>> {
    val out = ArrayList<List<TLine>>()
    var remaining = lines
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
        out += remaining.subList(0, split)
        remaining = remaining.subList(split, remaining.size)
    }
    out += remaining
    return out
}

private val SONNET_PUNCT = Regex("[!?！？…]")

private fun classifySonnetParagraph(lines: List<TLine>, index: Int, total: Int): String {
    if (lines.any { it.line.isChorus }) return "chorus"
    if (index == total - 1) return "outro"
    val duration = lines.last().renderEnd - lines[0].line.start
    val segs = lines.sumOf { l -> l.segments.count { it.isWordLike } }
    val punct = lines.sumOf { l -> SONNET_PUNCT.findAll(l.line.text).count() }
    if (duration <= 3.5 || segs <= 3) return "breath"
    if (punct >= 2 || segs / max(duration, 1.0) > 2.5) return "lift"
    return "verse"
}

private fun sonnetCues(lines: List<TLine>): List<SCue> {
    val segs = lines.flatMap { it.segments }.filter { it.text.isNotEmpty() }
    return segs.mapIndexed { i, s -> SCue(s.startTime, max(.08, s.endTime - s.startTime), i == segs.size - 1) }
}

private fun groupSonnetShotLines(lines: List<TLine>): List<List<TLine>> {
    val groups = ArrayList<List<TLine>>()
    var cur = ArrayList<TLine>()
    var groupStart = 0.0
    for (line in lines) {
        if (cur.isEmpty()) { cur += line; groupStart = line.line.start }
        else if (cur.size < 4 && line.renderEnd - groupStart <= 6.0) cur += line
        else { groups += cur; cur = arrayListOf(line); groupStart = line.line.start }
    }
    if (cur.isNotEmpty()) groups += cur
    return groups
}

internal fun compileSonnetProgram(lines: List<FxLine>, seed: String): SProgram {
    val compiled = lines.mapIndexed { i, line ->
        TLine(i, line, max(line.start, min(line.renderEnd, lines.getOrNull(i + 1)?.start ?: Double.POSITIVE_INFINITY)), buildTemperaSegments(line))
    }
    val gaps = (1 until lines.size).map { i -> lines[i].start - min(lines[i - 1].renderEnd, lines[i].start) }.filter { it > 0 }
    val threshold = (sMedian(gaps) * 2.5).coerceIn(1.25, 3.5)
    val drafts = ArrayList<List<TLine>>()
    var current = ArrayList<TLine>()
    compiled.forEachIndexed { i, line ->
        val prev = compiled.getOrNull(i - 1)
        val gap = if (prev != null) line.line.start - prev.renderEnd else 0.0
        if (prev != null && gap >= threshold && current.isNotEmpty()) {
            drafts += sonnetSplitOversized(current)
            current = ArrayList()
        }
        current += line
    }
    if (current.isNotEmpty()) drafts += sonnetSplitOversized(current)

    var previousShot: String? = null
    var previousTransition: String? = null
    val paragraphs = drafts.mapIndexed { index, draft ->
        val kind = classifySonnetParagraph(draft, index, drafts.size)
        var lastKind = previousShot
        val shots = groupSonnetShotLines(draft).mapIndexed { shotIndex, group ->
            val signature = group.joinToString("|") { it.line.text }
            var shotKind = chooseWithoutRepeat(SONNET_SHOT_KINDS, "$seed:$index:$shotIndex:$signature", lastKind)
            val wordCount = group.sumOf { g -> g.segments.count { it.isWordLike } }
            if (kind == "breath" && shotIndex == 0 && wordCount <= 2) shotKind = SK_QUIET
            if (kind == "chorus" && shotKind == SK_QUIET) shotKind = SK_IMPACT
            lastKind = shotKind
            val r = tHash("$seed:$index:$shotIndex:camera")
            val zoomRandom = ((r ushr 16) and 255) / 255.0
            val zoomBase = when (shotKind) { SK_POSTER -> 1.02; SK_QUIET -> 1.12; else -> 1.22 }
            val zoomSpan = when (shotKind) { SK_POSTER -> .16; SK_QUIET -> .2; else -> .26 }
            SShot(
                "p$index-s$shotIndex", shotKind, group[0].line.start, group.last().renderEnd,
                group.map { it.sourceIndex }, sonnetCues(group),
                ((r and 255) / 255.0 - .5) * .18,
                (((r ushr 8) and 255) / 255.0 - .5) * .14,
                zoomBase + zoomRandom * zoomSpan,
                (((r ushr 24) and 255) / 255.0 - .5) * .08,
            )
        }
        previousShot = shots.lastOrNull()?.kind ?: previousShot
        val next = drafts.getOrNull(index + 1)
        val endTime = draft.last().renderEnd
        val gap = if (next != null) next[0].line.start - endTime else 0.0
        val tKind = if (next != null) chooseWithoutRepeat(SONNET_TRANSITION_KINDS, "$seed:$index:transition", previousTransition) else null
        if (tKind != null) previousTransition = tKind
        val tDur = if (next != null) min(.3, max(.16, if (gap > 0) gap * .5 else .2)) else 0.0
        val tEnd = next?.get(0)?.line?.start ?: endTime
        SParagraph(
            "sonnet-p$index", kind, draft[0].line.start, endTime, draft, shots,
            tKind?.let { STransition(it, max(draft[0].line.start, tEnd - tDur), tEnd) },
        )
    }
    return SProgram(seed, paragraphs)
}

internal fun sonnetParagraphAt(program: SProgram, time: Double): Int {
    for (i in program.paragraphs.indices.reversed()) if (time >= program.paragraphs[i].startTime) return i
    return 0
}

// ---------------------------------------------------------------------------------------------
// 排版角色（主角 / 次主角 / 配角 / 装饰）

internal const val SR_HERO = 0
internal const val SR_SEMI = 1
internal const val SR_SUPPORT = 2
internal const val SR_DECOR = 3

internal fun isSonnetEmphasis(role: Int) = role == SR_HERO || role == SR_SEMI

/** 主题字重是 700（默认）时按角色给粗细，否则用主题设定的字重。 */
internal fun sonnetRoleWeight(themeWeight: Int, role: Int): Int {
    if (themeWeight != 700) return themeWeight
    if (isSonnetEmphasis(role)) return 900
    return if (role == SR_DECOR) 300 else 700
}

internal fun sonnetVisibleLength(s: TSegment) = s.graphemes.count { it.char.isNotBlank() }

internal fun scoreSonnetHero(s: TSegment): Double =
    min(sonnetVisibleLength(s), 8) * 14.0 + min(2.5, max(0.0, s.endTime - s.startTime)) * 18

internal fun findSonnetHeroIndex(segments: List<TSegment>): Int {
    var best = segments.indexOfFirst { it.isWordLike }
    var bestScore = Double.NEGATIVE_INFINITY
    segments.forEachIndexed { i, s ->
        if (!s.isWordLike || sonnetVisibleLength(s) == 0) return@forEachIndexed
        val score = scoreSonnetHero(s)
        if (score > bestScore) { bestScore = score; best = i }
    }
    return max(0, best)
}

internal fun findSonnetSemiHeroIndices(segments: List<TSegment>, heroIndex: Int): List<Int> {
    val hero = segments.getOrNull(heroIndex) ?: return emptyList()
    val wordLike = segments.count { it.isWordLike && sonnetVisibleLength(it) > 0 }
    if (wordLike < 4) return emptyList()
    val threshold = scoreSonnetHero(hero) * .35
    val candidates = segments.indices.filter { i ->
        val s = segments[i]
        i != heroIndex && s.isWordLike && sonnetVisibleLength(s) >= 2 && abs(i - heroIndex) >= 2 && scoreSonnetHero(s) >= threshold
    }
    if (candidates.isEmpty()) return emptyList()
    fun bestOf(list: List<Int>): Int? {
        var best: Int? = null
        for (i in list) if (best == null || scoreSonnetHero(segments[i]) > scoreSonnetHero(segments[best])) best = i
        return best
    }
    val leansEarly = heroIndex <= (segments.size - 1) / 2.0
    val primarySide = candidates.filter { if (leansEarly) it > heroIndex else it < heroIndex }
    val secondarySide = candidates.filter { if (leansEarly) it < heroIndex else it > heroIndex }
    val picks = ArrayList<Int>()
    val primary = bestOf(primarySide) ?: bestOf(secondarySide)
    if (primary != null) picks += primary
    if (wordLike >= 9 && primary != null) {
        bestOf(secondarySide.filter { abs(it - primary) >= 2 })?.let { picks += it }
    }
    return picks.sorted()
}
