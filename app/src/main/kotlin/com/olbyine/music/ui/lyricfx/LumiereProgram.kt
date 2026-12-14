// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/{paragraphStructure.ts, lumiere/program.ts, lumiere/lumiereProgram.ts, lumiere/lumiereSeamless.ts}
// 节目编排：歌词按时间空隙切段落、分类（主歌 / 副歌 / 间奏…），段落里按行分镜头，每个镜头按种子挑一个光位
// （段落情绪决定亮暗、不和最近三个重复、尽量换一族）。「轨迹过渡」（默认）：整首歌编成一个单元，段落只决定运镜往返；
// 关掉时每个段落各成一个单元，段落之间按种子轮换熄灯 / 闪白 / 拉焦三种转场（lumiereTransitions.ts）。
package com.olbyine.music.ui.lyricfx

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 单元里的一个镜头：光位、时间、覆盖哪几行（歌词下标）。 */
internal class LShot(val profile: LumiereProfile, val startTime: Double, val endTime: Double, val lines: List<Int>)

/** 段落转场：kind 为 LTR_*。 */
internal class LTransition(val kind: Int, val startTime: Double, val endTime: Double)

internal const val LTR_LIGHTS_OUT = 0
internal const val LTR_FLARE_CUT = 1
internal const val LTR_FOCUS_PULL = 2

/** 一个场景单元。lineIndices：单元里的歌词（整首歌的下标）；镜头的 lines 是单元内的下标。 */
internal class LUnit(
    val seed: String,
    val startTime: Double,
    val endTime: Double,
    val shots: List<LShot>,
    val sections: List<LSection>?,
    val opening: Boolean,
    val lineIndices: List<Int> = emptyList(),
    val transitionOut: LTransition? = null,
)

/** 整首歌：一个或多个单元；lyricEndTime 为最后一句唱完（纯音乐为 null，片尾卡按它出场）。 */
internal class LProgram(val units: List<LUnit>, val lyricEndTime: Double?)

private fun lsmooth01(v: Double): Double { val t = v.coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

/** 转场时长（按段落间隙）。 */
internal fun lumiereTransitionDuration(kind: Int, gap: Double) =
    if (kind == LTR_FOCUS_PULL) min(0.6, max(0.35, if (gap > 0) gap * 0.5 else 0.45))
    else min(1.1, max(0.5, if (gap > 0) gap * 0.6 else 0.8))

internal fun lumiereEnterDuration(kind: Int, startTime: Double, endTime: Double): Double {
    val (lo, hi) = if (kind == LTR_FOCUS_PULL) 0.3 to 0.6 else 0.4 to 0.9
    return max(lo, min(hi, endTime - startTime))
}

/** 一层场景的不透明度、缩放、模糊（CSS 像素）。 */
internal class LLayerFrame(val index: Int, val alpha: Double, val scale: Double, val blur: Double)

internal fun lumiereTransitionFrame(kind: Int, exit: Boolean, progress: Double): DoubleArray {
    val near = if (exit) lsmooth01(progress) else 1 - lsmooth01(progress)
    return when (kind) {
        LTR_LIGHTS_OUT -> doubleArrayOf(1 - near, 1.0, 0.0)
        LTR_FLARE_CUT -> doubleArrayOf(1 - 0.35 * near * near, 1 + 0.03 * near, 7 * near * near)
        else -> doubleArrayOf(1.0, 1 + 0.015 * near, 12 * near)
    }
}

private fun chooseLumiereTransition(seed: String, index: Int, previous: Int?): Int {
    val choices = listOf(LTR_LIGHTS_OUT, LTR_FLARE_CUT, LTR_FOCUS_PULL).filter { it != previous }
    var hash = 0
    for (c in "$seed:$index:transition") hash = hash * 31 + c.code
    return choices[(abs(hash.toLong()) % choices.size).toInt()]
}

/** resolveLumiereSceneFrames：当前段落（含退场）与上一段落的交叉。 */
internal fun lumiereSceneFrames(program: LProgram, active: Int, time: Double, transitions: Boolean): List<LLayerFrame> {
    val units = program.units
    if (units.isEmpty() || active < 0) return emptyList()
    if (!transitions || units.size == 1) return listOf(LLayerFrame(active, 1.0, 1.0, 0.0))
    fun exitOf(i: Int, t: Double): DoubleArray {
        val out = units[i].transitionOut
        if (out == null || t < out.startTime) return doubleArrayOf(1.0, 1.0, 0.0)
        val f = lumiereTransitionFrame(out.kind, true, (t - out.startTime) / max(out.endTime - out.startTime, 1e-3))
        if (out.kind == LTR_LIGHTS_OUT) f[0] = 1.0
        return f
    }
    val unit = units[active]
    val current = exitOf(active, time)
    val prevOut = if (active > 0) units[active - 1].transitionOut else null
    if (prevOut != null) {
        val enterDur = lumiereEnterDuration(prevOut.kind, prevOut.startTime, prevOut.endTime)
        val progress = (time - unit.startTime) / enterDur
        if (progress >= 0 && progress < 1) {
            val enter = lumiereTransitionFrame(prevOut.kind, false, progress)
            val weight = lsmooth01(progress)
            val peak = exitOf(active - 1, prevOut.endTime)
            val out = ArrayList<LLayerFrame>(2)
            if (peak[0] * (1 - weight) > 0.002) out += LLayerFrame(active - 1, peak[0] * (1 - weight), peak[1], peak[2])
            out += LLayerFrame(active, min(enter[0], weight) * current[0], enter[1] * current[1], max(enter[2], current[2]))
            return out
        }
    }
    return listOf(LLayerFrame(active, current[0], current[1], current[2]))
}

internal fun lumiereUnitAt(program: LProgram, time: Double): Int {
    var index = 0
    program.units.forEachIndexed { i, u -> if (u.startTime <= time) index = i }
    return index
}

private enum class PKind { BREATH, VERSE, LIFT, CHORUS, BREAK, OUTRO }

private class SLine(val index: Int, val line: FxLine, val renderEnd: Double)

private class PPlan(val lines: List<SLine>, val kind: PKind, val startTime: Double, val endTime: Double, val lyricEndTime: Double)

private class PShot(val lines: List<SLine>, val startTime: Double, val endTime: Double, val isBridge: Boolean)

private const val MAX_SHOT_DURATION = 7.0
private const val MAX_LINES_PER_SHOT = 2
private const val LONG_LINE = 3.6
private const val BRIDGE_GAP = 4.0
private const val REOPEN_GAP = 2.5
private const val INSTRUMENTAL_DURATION = 480.0
private const val INSTRUMENTAL_PARAGRAPH = 32.0
private const val BRIDGE_SHOT = 10.0
private const val BRIDGE_SPLIT = 16.0
private const val MAX_LINES = 6
private const val MAX_DURATION = 18.0
private const val RECENT = 3
private val BRIDGE_FAMILIES = setOf("motes", "astral", "zenith")

private fun moodsOf(kind: PKind): Set<Int>? = when (kind) {
    PKind.CHORUS, PKind.LIFT -> setOf(MOOD_LOUD, MOOD_NEUTRAL)
    PKind.VERSE, PKind.BREATH -> setOf(MOOD_QUIET, MOOD_NEUTRAL)
    PKind.OUTRO -> setOf(MOOD_QUIET)
    PKind.BREAK -> null
}

private fun median(values: List<Double>): Double {
    if (values.isEmpty()) return 0.5
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
}

private fun gapThreshold(lines: List<FxLine>): Double {
    val gaps = (1 until lines.size).map { i -> lines[i].start - min(lines[i - 1].renderEnd, lines[i].start) }.filter { it > 0 }
    return (median(gaps) * 2.5).coerceIn(1.25, 3.5)
}

private fun splitOversized(lines: List<SLine>): List<List<SLine>> {
    val out = ArrayList<List<SLine>>()
    var remaining = lines
    var guard = 0
    while (remaining.size > MAX_LINES || (remaining.size > 1 && remaining.last().renderEnd - remaining[0].line.start > MAX_DURATION)) {
        if (guard++ > 1000) break
        var best = -1
        var bestGap = Double.NEGATIVE_INFINITY
        for (i in 2 until remaining.size - 1) {
            val gap = remaining[i].line.start - remaining[i - 1].renderEnd
            if (gap > bestGap) { bestGap = gap; best = i }
        }
        val split = max(1, if (best >= 0) best else min(4, remaining.size - 1))
        out += splitOversized(remaining.subList(0, split))
        remaining = remaining.subList(split, remaining.size)
    }
    out += remaining
    return out
}

private fun classify(lines: List<SLine>, index: Int, total: Int): PKind {
    if (lines.any { it.line.isChorus }) return PKind.CHORUS
    if (index == total - 1) return PKind.OUTRO
    val duration = lines.last().renderEnd - lines[0].line.start
    val segments = lines.sumOf { l -> segmentWords(l.line.text).count { !it.blank } }
    val punct = lines.sumOf { l -> l.line.text.count { it in "!?！？…" } }
    if (duration <= 3.5 || segments <= 3) return PKind.BREATH
    if (punct >= 2 || segments / max(duration, 1.0) > 2.5) return PKind.LIFT
    return PKind.VERSE
}

private fun planShots(lines: List<SLine>, pStart: Double, pEnd: Double): List<PShot> {
    // 成组：短行两行一组，长行（≥ 3.6 秒）单独一组，一组不超过 7 秒。
    val groups = ArrayList<MutableList<SLine>>()
    for (line in lines) {
        val duration = line.renderEnd - line.line.start
        val last = groups.lastOrNull()
        val lastStart = last?.first()?.line?.start ?: 0.0
        val lastLong = if (last != null) last.size == 1 && last[0].renderEnd - lastStart >= LONG_LINE else true
        if (last != null && !lastLong && duration < LONG_LINE && last.size < MAX_LINES_PER_SHOT && line.renderEnd - lastStart <= MAX_SHOT_DURATION) last += line
        else groups += mutableListOf(line)
    }
    val shots = ArrayList<PShot>()
    groups.forEachIndexed { index, group ->
        val start = if (index == 0) min(pStart, group[0].line.start) else group[0].line.start
        val lyricEnd = group.maxOf { it.renderEnd }
        val nextStart = groups.getOrNull(index + 1)?.first()?.line?.start ?: pEnd
        if (nextStart - lyricEnd >= BRIDGE_GAP) {
            val end = lyricEnd + 0.6
            shots += PShot(group, start, end, false)
            shots += PShot(emptyList(), end, nextStart, true)
        } else {
            shots += PShot(group, start, max(nextStart, lyricEnd), false)
        }
    }
    if (groups.isEmpty() && pEnd > pStart) shots += PShot(emptyList(), pStart, pEnd, true)
    // 太长的间奏切成约 10 秒一个镜头。
    return shots.flatMap { shot ->
        val length = shot.endTime - shot.startTime
        if (!shot.isBridge || length <= BRIDGE_SPLIT) listOf(shot) else {
            val count = max(2, (length / BRIDGE_SHOT).roundToInt())
            (0 until count).map { i ->
                val s = shot.startTime + length * i / count
                val e = if (i == count - 1) shot.endTime else shot.startTime + length * (i + 1) / count
                PShot(emptyList(), s, e, true)
            }
        }
    }
}

private class Chain(var recent: List<String> = emptyList(), var family: String? = null)

private fun castShot(seed: String, paragraph: Int, shot: Int, kind: PKind, bridge: Boolean, chain: Chain): String {
    var candidates: List<LumiereProfile> = LUMIERE_PROFILES
    fun narrow(atLeast: Int = 1, keep: (LumiereProfile) -> Boolean) {
        val next = candidates.filter(keep)
        if (next.size >= atLeast) candidates = next
    }
    val moods = moodsOf(kind)
    if (bridge) narrow { it.family in BRIDGE_FAMILIES && it.mood != MOOD_LOUD }
    if (moods != null) narrow { it.mood in moods }
    narrow { it.kind !in chain.recent }
    chain.family?.let { f -> narrow(3) { it.family != f } }
    val random = FxRng(fxHash("$seed:$paragraph:$shot:cast"))
    return candidates[floor(random.next() * candidates.size).toInt().coerceIn(0, candidates.size - 1)].kind
}

/** 整首歌编排（种子与随机数生成器都与上游相同：`${seed}:${paragraph.id}`、mulberry32）。 */
internal fun compileLumiereProgram(lines: List<FxLine>, seed: String, duration: Double, seamless: Boolean): LProgram {
    val plans = ArrayList<PPlan>()
    var programEnd: Double
    if (lines.isEmpty()) {
        val total = max(1.0, if (duration > 0) duration else INSTRUMENTAL_DURATION)
        val count = max(1, (total / INSTRUMENTAL_PARAGRAPH).roundToInt())
        for (i in 0 until count) {
            val s = total * i / count
            val e = if (i == count - 1) total else total * (i + 1) / count
            plans += PPlan(emptyList(), PKind.BREAK, s, e, e)
        }
        programEnd = total
    } else {
        val structure = lines.mapIndexed { i, line ->
            SLine(i, line, max(line.start, min(line.renderEnd, lines.getOrNull(i + 1)?.start ?: Double.POSITIVE_INFINITY)))
        }
        val threshold = gapThreshold(lines)
        val drafts = ArrayList<List<SLine>>()
        var current = ArrayList<SLine>()
        structure.forEachIndexed { i, line ->
            val prev = structure.getOrNull(i - 1)
            if (prev != null && line.line.start - prev.renderEnd >= threshold && current.isNotEmpty()) {
                drafts += splitOversized(current)
                current = ArrayList()
            }
            current += line
        }
        if (current.isNotEmpty()) drafts += splitOversized(current)
        val lyricEnd = structure.maxOf { it.renderEnd }
        programEnd = max(lyricEnd, duration)
        val firstStart = structure[0].line.start
        val intro = firstStart >= BRIDGE_GAP
        if (intro) plans += PPlan(emptyList(), PKind.BREAK, 0.0, firstStart, firstStart)
        drafts.forEachIndexed { i, d ->
            plans += PPlan(
                d, classify(d, i, drafts.size),
                if (i == 0 && !intro) min(0.0, firstStart) else d[0].line.start,
                drafts.getOrNull(i + 1)?.get(0)?.line?.start ?: programEnd,
                d.last().renderEnd,
            )
        }
    }
    val chain = Chain()
    val perPlan = plans.mapIndexed { p, plan ->
        planShots(plan.lines, plan.startTime, plan.endTime).mapIndexed { si, shot ->
            val kind = castShot(seed, p, si, plan.kind, shot.isBridge, chain)
            chain.recent = (chain.recent + kind).takeLast(RECENT)
            val profile = lumiereProfileOf(kind)
            chain.family = profile.family
            profile to shot
        }
    }
    val lyricEndTime = if (lines.isEmpty()) null else plans.maxOfOrNull { it.lyricEndTime }
    val merged = plans.size >= 2
    if (seamless || plans.size < 2) {
        val shots = perPlan.flatten().map { (profile, shot) -> LShot(profile, shot.startTime, shot.endTime, shot.lines.map { it.index }) }
        return LProgram(listOf(LUnit(
            seed = "$seed:" + (if (merged) "lumiere-seamless" else "lumiere-p0"),
            startTime = plans.firstOrNull()?.startTime ?: 0.0,
            endTime = plans.lastOrNull()?.endTime ?: programEnd,
            shots = shots.ifEmpty { listOf(LShot(LUMIERE_PROFILES[0], 0.0, programEnd, emptyList())) },
            sections = if (merged) plans.map { LSection(it.startTime, it.endTime) } else null,
            opening = true,
            lineIndices = lines.indices.toList(),
        )), lyricEndTime)
    }
    var previous: Int? = null
    val units = plans.mapIndexed { p, plan ->
        val next = plans.getOrNull(p + 1)
        val transitionOut = next?.let {
            val kind = chooseLumiereTransition(seed, p, previous)
            previous = kind
            val gap = it.startTime - plan.lyricEndTime
            LTransition(kind, max(plan.startTime, plan.endTime - lumiereTransitionDuration(kind, gap)), plan.endTime)
        }
        val lineIndices = plan.lines.map { it.index }
        val local = lineIndices.withIndex().associate { (i, g) -> g to i }
        val prev = plans.getOrNull(p - 1)
        val shots = perPlan[p].map { (profile, shot) -> LShot(profile, shot.startTime, shot.endTime, shot.lines.mapNotNull { local[it.index] }) }
        LUnit(
            seed = "$seed:lumiere-p$p",
            startTime = plan.startTime,
            endTime = plan.endTime,
            shots = shots.ifEmpty { listOf(LShot(lumiereProfileOf(""), plan.startTime, plan.endTime, emptyList())) },
            sections = null,
            opening = prev == null || plan.startTime - prev.lyricEndTime >= REOPEN_GAP,
            lineIndices = lineIndices,
            transitionOut = transitionOut,
        )
    }
    return LProgram(units, lyricEndTime)
}

/** 领头光位（文字区、字号、运镜、浮尘、星空按它）：第一个有歌词的镜头。 */
internal fun leadShot(shots: List<LShot>): LShot = shots[max(0, shots.indexOfFirst { it.lines.isNotEmpty() })]

/** 第 i 行成为当前行时用它所在镜头的排版（不在任何镜头里的行跟随前一个有歌词的镜头）。 */
internal fun typographyOfLine(shots: List<LShot>, lineIndex: Int): Int {
    var found = shots[0]
    for (shot in shots) {
        if (lineIndex in shot.lines) return shot.profile.typography
        if (shot.lines.isNotEmpty() && shot.lines[0] < lineIndex) found = shot
    }
    return found.profile.typography
}
