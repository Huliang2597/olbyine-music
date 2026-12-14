// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 心象（cadenza/）：整句量好、折好行，再把每个词碎片按「主角词居中、其余绕开它」的碰撞搜索散落到画面上，
// 唱到的词放大、变强调色、发光，唱过的词慢慢向外漂、转一点角度。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal val CadenzaStyle = FxStyle(
    id = "cadenza",
    label = "心象",
    description = "整句拆成单字散落画面，像脑海里浮起的碎片",
    order = 30,
    previewSeed = "cadenza-preview",
    glyph = FxGlyphs.CADENZA,
    settings = listOf(
        FxSettingGroup("心象参数", listOf(
            FxSetting.Slider("fontScale", "字号", 1.12f, 0.6f, 1.6f, 0.02f),
            FxSetting.Slider("widthRatio", "排版宽度", 0.72f, 0.4f, 1f, 0.02f),
            FxSetting.Slider("motionAmount", "律动幅度", 1f, 0f, 2f, 0.05f),
            FxSetting.Slider("glowIntensity", "发光强度", 1f, 0f, 2f, 0.05f),
        )),
    ),
    create = ::CadenzaRenderer,
)

private class CadPlacement(
    val id: Int,
    val word: FxWord,
    val text: String,
    val color: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val scale: Float,
    val passedRotate: Float,
    val driftX: Float,
    val driftY: Float,
    val fragmentStart: Int,
    val wordGraphemes: List<FxGrapheme>,
    val interlude: Boolean,
) {
    val glyphs = splitGraphemes(text)
    val cjk = isCjk(text)
}

private class CadState(var x: Float, var y: Float, var rot: Float, var scale: Float, var alpha: Float, var blur: Float, var mix: Float, var glow: Float)

private class CadPrepared(val line: FxLine, val fontPx: Float, val placements: List<CadPlacement>)

private class CadenzaRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val fontScale = env.tuning.float("fontScale")
    private val widthRatio = env.tuning.float("widthRatio")
    private val motion = env.tuning.float("motionAmount")
    private val glowK = env.tuning.float("glowIntensity")
    private val chaotic = theme.intensity == FxIntensity.CHAOTIC
    private val calm = theme.intensity == FxIntensity.CALM
    private val paint = fxTextPaint(theme, 10f)
    private val ripple = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val prepared = HashMap<Int, CadPrepared>()
    private val states = HashMap<Int, CadState>()
    private var statesLine = -1
    private var lastWall = -1.0

    override val animatesWhenPaused: Boolean get() = true

    // ---------------------------------------------------------------- 准备
    private fun prepare(line: FxLine): CadPrepared = prepared.getOrPut(line.index) {
        if (prepared.size > 4) prepared.keys.filter { it < line.index - 1 || it > line.index + 1 }.forEach { prepared.remove(it) }
        build(line)
    }

    private fun build(line: FxLine): CadPrepared {
        val vw = env.width / css
        val graphemes = splitGraphemes(line.text)
        val wordCount = max(1, line.words.size)
        val widthBase = (vw * 0.086f).coerceIn(34f, 94f)
        val lengthPenalty = if (graphemes.size > 12) min((graphemes.size - 12) * 1.8f, 34f) else 0f
        val densityPenalty = if (wordCount > 7) min((wordCount - 7) * 1.5f, 18f) else 0f
        val fontCss = ((widthBase - lengthPenalty - densityPenalty).coerceIn(28f, 104f) * fontScale).coerceIn(24f, 132f) * env.fontScale * (if (env.preview) 0.7f else 1f)
        val fontPx = fontCss * css
        paint.textSize = fontPx
        val lineHeight = (fontPx * if (isCjk(line.text)) 1.22f else 1.1f).roundToInt().toFloat()
        val available = max(env.width - 48f * css, 120f * css)
        val minWidth = min(220f * css, available)
        val compression = if (graphemes.size > 12) (0.92f - (graphemes.size - 12) * 0.018f).coerceIn(0.62f, 0.92f) else 0.92f
        val maxWidth = min(env.width * widthRatio * compression, 820f * css).coerceIn(minWidth, available)

        // 词 → 字素区间
        class Range(val wordIndex: Int, val word: FxWord, val start: Int, val end: Int, val color: Int, val g: List<FxGrapheme>)
        val ranges = ArrayList<Range>()
        var cursor = 0
        for ((wi, w) in line.words.withIndex()) {
            val target = splitGraphemes(w.text)
            var start = -1
            var i = cursor
            while (i <= graphemes.size - target.size) {
                var ok = true
                for (j in target.indices) if (graphemes[i + j] != target[j]) { ok = false; break }
                if (ok) { start = i; break }
                i++
            }
            if (start < 0) start = cursor.coerceIn(0, graphemes.size)
            val end = (start + target.size).coerceIn(start, graphemes.size)
            ranges += Range(wi, w, start, end, resolveWordColor(w.text, theme.wordColors, theme.accent), wordGraphemes(w))
            cursor = end
        }
        // 折行：空格后或 CJK 字之间可断
        val adv = graphemes.map { paint.measureText(it) }
        val lineBreaks = ArrayList<IntRange>()
        var ls = 0
        var width = 0f
        var lastBreak = -1
        var gi = 0
        while (gi < graphemes.size) {
            width += adv[gi]
            if (width > maxWidth && gi > ls) {
                val cut = if (lastBreak > ls) lastBreak else gi
                lineBreaks += ls until cut
                ls = cut
                while (ls < graphemes.size && graphemes[ls].isBlank()) ls++
                width = (ls..gi).sumOf { if (it < graphemes.size) adv[it].toDouble() else 0.0 }.toFloat()
                lastBreak = -1
                gi = max(gi, ls - 1) + 1
                continue
            }
            if (graphemes[gi].isBlank() || isCjk(graphemes[gi]) || graphemes.getOrNull(gi + 1)?.let(::isCjk) == true) lastBreak = gi + 1
            gi++
        }
        if (ls < graphemes.size) lineBreaks += ls until graphemes.size
        fun widthOf(a: Int, b: Int) = (a until b).sumOf { adv.getOrElse(it) { 0f }.toDouble() }.toFloat()

        class Frag(val r: Range, val lineIdx: Int, val text: String, val startX: Float, val endX: Float, val fragStart: Int, var primary: Boolean, var split: Boolean)
        val lines = lineBreaks.mapIndexed { li, lr ->
            val lineWidth = widthOf(lr.first, lr.last + 1).let { w -> w - (lr.reversed().takeWhile { graphemes[it].isBlank() }.sumOf { adv[it].toDouble() }).toFloat() }
            lineWidth to ranges.filter { it.end > lr.first && it.start <= lr.last }.map { r ->
                val fs = max(r.start, lr.first)
                val fe = min(r.end, lr.last + 1)
                Frag(r, li, graphemes.subList(fs, fe).joinToString("").trim(), widthOf(lr.first, fs), widthOf(lr.first, fe), fs - r.start, true, false)
            }.filter { it.text.isNotEmpty() }
        }
        val counts = HashMap<Int, Int>()
        lines.forEach { (_, fr) -> fr.forEach { counts[it.r.wordIndex] = (counts[it.r.wordIndex] ?: 0) + 1 } }
        val seen = HashMap<Int, Int>()
        lines.forEach { (_, fr) -> fr.forEach { f -> val k = seen[f.r.wordIndex] ?: 0; seen[f.r.wordIndex] = k + 1; f.primary = k == 0; f.split = (counts[f.r.wordIndex] ?: 1) > 1 } }

        val interlude = line.text == "......"
        // 主角词
        val primaries = lines.flatMap { it.second }.filter { it.primary }
        var heroIndex = -1
        var heroBoost = 1f
        if (!interlude) {
            primaries.filter { !it.split && it.text.isNotBlank() }.map { f ->
                val gc = max(splitGraphemes(f.r.word.text).size, 1)
                val semantic = if (isCjk(f.r.word.text)) 0.18f else min(gc * 0.08f, 0.36f)
                val centerBias = 1 - abs(f.r.wordIndex - (primaries.size - 1) / 2f) / max(primaries.size, 1)
                f to semantic + centerBias * 0.18f
            }.maxByOrNull { it.second }?.let { (f, score) ->
                heroIndex = f.r.wordIndex
                heroBoost = 1.46f * (1 + (score - 0.48f).coerceIn(0f, 0.52f))
            }
        }
        val totalHeight = max(lines.size, 1) * lineHeight
        val baseMargin = (if (calm) 4f else 6f) * css
        val baseScale = if (chaotic) 1.02f else if (calm) 1f else 1.01f

        class Plan(val f: Frag, val lineIdx: Int, val fragIdx: Int, val baseX: Float, val baseY: Float, val emphasis: Float, val width: Float, val height: Float, val scale: Float, val cw: Float, val ch: Float, val pad: Float)
        val plans = lines.flatMapIndexed { li, (lw, frs) ->
            val left = -lw / 2
            val baseline = -totalHeight / 2 + fontPx + li * lineHeight
            frs.mapIndexed { fi, f ->
                val emphasis = if (f.r.wordIndex == heroIndex && f.primary) heroBoost else 1f
                val w = max(f.endX - f.startX, fontPx * 0.18f)
                val sc = if (emphasis > 1) baseScale * emphasis else baseScale
                val h = fontPx * sc * 0.95f
                Plan(f, li, fi, left + f.startX, baseline, emphasis, w, h, sc, w * sc * (if (emphasis > 1) 1.48f else 1.26f), h * (if (emphasis > 1) 1.36f else 1.24f), baseMargin + (if (emphasis > 1) 10f else 2f) * css)
            }
        }.sortedWith(compareByDescending<Plan> { it.emphasis }.thenBy { it.lineIdx }.thenBy { it.f.startX })
        val heroPlan = plans.firstOrNull { it.f.r.wordIndex == heroIndex }
        val heroCx = heroPlan?.let { it.width * it.scale / 2 }
        val heroCy = heroPlan?.let { -it.height * 0.46f }
        val heroW = heroPlan?.let { it.width * it.scale }

        val rects = ArrayList<FloatArray>()
        fun overlap(l: Float, t: Float, r: Float, b: Float): Float {
            var area = 0f
            for (rc in rects) {
                val ow = min(r, rc[2]) - max(l, rc[0])
                val oh = min(b, rc[3]) - max(t, rc[1])
                if (ow > 0 && oh > 0) area += ow * oh
            }
            return area
        }
        val seed = line.start * 1000
        val out = ArrayList<CadPlacement>()
        var id = 0
        for (p in plans) {
            val wordSeed = seed + p.f.r.wordIndex * 17 + p.lineIdx * 31 + p.fragIdx * 13
            val rnd = { o: Int -> sinRandom(wordSeed, o.toDouble()) }
            val passedRotate = (rnd(3) - 0.5f) * if (chaotic) 20f else 12f
            val step = max(10f * css, (fontPx * 0.14f).roundToInt().toFloat())
            val maxR = if (p.emphasis > 1) max(20f * css, lineHeight * 0.5f) else maxOf(lineHeight * 2.2f, p.cw * 0.75f, 56f * css)
            var px = if (p.emphasis > 1) -p.width / 2 else p.baseX
            var py = if (p.emphasis > 1) 0f else p.baseY
            if (!interlude && p.emphasis <= 1 && heroCx != null && heroCy != null && heroW != null) {
                var dx = px + p.width / 2 - heroCx
                var dy = py - p.height * 0.46f - heroCy
                val dist = hypot(dx, dy)
                if (dist < 1) { dx = if (px >= 0) 1f else -1f; dy = if (p.lineIdx % 2 == 0) -0.65f else 0.65f }
                val minSep = heroW * 0.34f + p.width * 0.52f + p.pad * 2
                if (dist < minSep) {
                    val n = max(hypot(dx, dy), 1f)
                    val push = minSep - dist
                    px += dx / n * push
                    py += dy / n * push * 0.92f
                }
            }
            val hMin = -maxWidth / 2 - 72f * css
            val hMax = maxWidth / 2 + 72f * css
            val vMin = -max(totalHeight * 0.9f, lineHeight * 1.6f)
            val vMax = max(totalHeight * 0.9f, lineHeight * 1.45f)
            var cx = px
            var cy = py
            var found = false
            var best = Triple(px, py, Float.MAX_VALUE)
            val baseAngle = if (heroCx != null && p.emphasis <= 1) atan2(py, px + p.width / 2) else 0f
            var radius = 0f
            while (radius <= maxR && !found) {
                val samples = if (radius == 0f) 1 else if (p.emphasis > 1) 8 else max(12, (PI * 2 * radius / max(step * 1.1f, 10f)).roundToInt())
                for (s in 0 until samples) {
                    val ang = baseAngle + s.toFloat() / samples * PI.toFloat() * 2
                    val dx = if (radius == 0f) 0f else cos(ang) * radius
                    val dy = if (radius == 0f) 0f else sin(ang) * radius * (if (p.emphasis > 1) 0.8f else 0.92f)
                    val l = px + dx - p.pad
                    val t = py + dy - p.ch - p.pad
                    val r = l + p.cw + p.pad * 2
                    val b = t + p.ch + p.pad * 2
                    if (l < hMin || r > hMax || t < vMin || b > vMax) continue
                    val area = overlap(l, t, r, b)
                    val score = area * 2.2f / css + hypot(dx, dy)
                    if (score < best.third) best = Triple(px + dx, py + dy, score)
                    if (area <= 0f) { cx = px + dx; cy = py + dy; found = true; break }
                }
                radius += step
            }
            if (!found) { cx = best.first; cy = best.second }
            rects += floatArrayOf(cx - p.pad, cy - p.ch - p.pad, cx + p.cw + p.pad, cy + p.pad)
            val ox = cx + p.width / 2
            val oy = cy - p.height * 0.46f
            val ol = max(hypot(ox, oy), 1f)
            val drift = (if (interlude) 3 + rnd(6) * 3 else if (p.emphasis > 1) 4 + rnd(6) * 4 else if (chaotic) 8 + rnd(6) * 9 else 5 + rnd(6) * 6) * css
            out += CadPlacement(
                id++, p.f.r.word, p.f.text, p.f.r.color, cx, cy, p.width, p.height, p.scale, passedRotate,
                ox / ol * drift + (rnd(7) - 0.5f) * 2.4f * css, oy / ol * drift * 0.72f + (rnd(8) - 0.5f) * 2f * css,
                p.f.fragStart, p.f.r.g, interlude,
            )
        }
        return CadPrepared(line, fontPx, out)
    }

    // ---------------------------------------------------------------- 包络
    private fun status(t: Double, line: FxLine, w: FxWord): Int {
        val h = line.hints
        val look = when (h.reveal) { FxReveal.FAST -> 0.045; FxReveal.INSTANT -> 0.0; FxReveal.NORMAL -> 0.18 }
        val end = if (h.reveal == FxReveal.INSTANT) h.renderEnd else w.end
        return when { t >= w.start - look && t <= end -> 1; t > end -> 2; else -> 0 }
    }

    private fun wordProgress(t: Double, reveal: FxReveal, w: FxWord): Float {
        if (reveal == FxReveal.INSTANT) return if (t < w.start) 0f else 1f
        val d = max(w.end - w.start, if (reveal == FxReveal.FAST) 0.045 else 0.01)
        return clamp01(((t - w.start) / d).toFloat())
    }

    private fun keyGlow(p: Double): Float = when { p <= 0 || p >= 1 -> 0f; p < 0.3 -> easeOutCubic((p / 0.3).toFloat()); else -> 1f - clamp01(((p - 0.3) / 0.7).toFloat()) }

    private fun glowEnvelope(t: Double, line: FxLine, w: FxWord): Float {
        val h = line.hints
        return when (h.reveal) {
            FxReveal.INSTANT -> if (t < w.start || t > h.renderEnd) 0f else keyGlow(((t - w.start) / 0.067).coerceIn(0.0, 1.0))
            FxReveal.FAST -> {
                val d = max(w.end - w.start, 0.045)
                when {
                    t < w.start -> 0f
                    t <= w.end -> { val p = ((t - w.start) / d).coerceIn(0.0, 1.0); if (p < 0.14) easeOutCubic((p / 0.14).toFloat()) else if (p < 0.82) 1f else lerp(1f, 0.92f, ((p - 0.82) / 0.18).toFloat()) }
                    else -> (1f - clamp01(((t - w.end) / 0.14).toFloat())).pow(2)
                }
            }
            FxReveal.NORMAL -> {
                val d = max(w.end - w.start, 0.1)
                when {
                    t < w.start -> 0f
                    t <= w.end -> { val p = ((t - w.start) / d).coerceIn(0.0, 1.0); if (p < 0.18) easeOutCubic((p / 0.18).toFloat()) else if (p < 0.9) 1f else lerp(1f, 0.9f, ((p - 0.9) / 0.1).toFloat()) }
                    else -> 0.9f * (1f - clamp01(((t - w.end) / 0.9).toFloat())).pow(2)
                }
            }
        }
    }

    private fun charGlow(t: Double, w: FxWord, index: Int, count: Int, g: List<FxGrapheme>): Float {
        val d = max(w.end - w.start, 0.1)
        val single = d / max(count, 1)
        val timing = g.getOrNull(index)
        val charDur = timing?.let { max(it.end - it.start, 0.001) } ?: single
        val charStart = timing?.start ?: (w.start + single * index)
        val e = t - charStart
        val active = if (e <= 0) 0f else keyGlow(e / (charDur * 6))
        if (t <= w.end) return active
        return active * (1f - clamp01(((t - w.end) / 0.9).toFloat())).pow(2)
    }

    private fun bodyMix(t: Double, line: FxLine, w: FxWord): Float {
        val h = line.hints
        if (h.reveal == FxReveal.INSTANT) return if (t < w.start) 0f else if (t <= h.renderEnd) 1f else 0f
        if (t < w.start) return 0f
        if (t <= w.end) return wordProgress(t, h.reveal, w)
        return 1f - clamp01(((t - w.end) / if (h.reveal == FxReveal.FAST) 0.12 else 0.8).toFloat())
    }

    /** 整行：入场淡入放大去糊，离场淡出放大变糊。返回 (不透明度, 缩放, 模糊)。 */
    private fun lineEnvelope(t: Double, line: FxLine): Triple<Float, Float, Float> {
        val h = line.hints
        val timing = fxTransitionTiming(h.rawDuration, h.transition, h.reveal)
        val lastWordEnd = line.words.lastOrNull()?.end ?: line.end
        val passStart = max(lastWordEnd, line.start) + timing.passHold
        return when (h.transition) {
            FxTransition.NONE -> Triple(1f, 1f, 0f)
            FxTransition.FAST -> {
                val exitStart = maxOf(line.start + timing.enter + 0.01, passStart, h.renderEnd - timing.exit)
                val ep = easeOutCubic(((t - line.start) / timing.enter).toFloat())
                var o = lerp(0.65f, 1f, ep); var s = lerp(0.97f, 1f, ep); var b = lerp(4f, 0f, ep)
                val xp = easeOutCubic(((t - exitStart) / timing.exit).toFloat())
                if (xp > 0) { o = lerp(o, 0f, xp); s = lerp(s, 1.03f, xp); b = max(b, lerp(0f, 6f, xp)) }
                Triple(clamp01(o), s, b * css)
            }
            FxTransition.NORMAL -> {
                val pre = min(0.1, timing.enter * 0.35)
                val ep = easeOutCubic(((t - (line.start - pre)) / (timing.enter + pre)).toFloat())
                var o = ep; var s = lerp(0.9f, 1f, ep); var b = lerp(10f, 0f, ep)
                val exitStart = max(passStart, h.renderEnd - timing.exit)
                val xp = easeOutCubic(((t - exitStart) / timing.exit).toFloat())
                if (xp > 0) { o *= 1 - xp; s = lerp(s, 1.1f, xp); b = max(b, lerp(0f, 20f, xp)) }
                Triple(clamp01(o), s, b * css)
            }
        }
    }

    // ---------------------------------------------------------------- 绘制
    override fun draw(canvas: Canvas, frame: FxFrame) {
        val t = frame.time
        val dt = if (lastWall < 0) 1 / 60.0 else (frame.wallTime - lastWall).coerceIn(1 / 240.0, 0.05)
        lastWall = frame.wallTime
        val line = env.lines.getOrNull(frame.lineIndex) ?: run { states.clear(); statesLine = -1; return }
        if (statesLine != line.index) { states.clear(); statesLine = line.index }
        // 预备下一行
        env.lines.getOrNull(line.index + 1)?.let { if (it.start - t < 1.2) prepare(it) }
        val prep = prepare(line)
        val (lineAlpha, lineScale, lineBlur) = lineEnvelope(t, line)
        if (lineAlpha <= 0.003f) return
        val reveal = line.hints.reveal
        val instant = reveal == FxReveal.INSTANT
        val energy = frame.audio.power.coerceIn(0f, 1f)
        val motionEnergy = energy * motion
        val lift = sin(t * 2.3).toFloat() * (3 + motionEnergy * 8) * css
        val focusY = env.safe.top + env.safe.height() * 0.42f + lift
        val cx0 = env.safe.centerX()
        paint.textSize = prep.fontPx
        val fm = paint.fontMetrics
        canvas.save()
        canvas.scale(lineScale, lineScale, cx0, env.safe.centerY())
        val transformK = (1 - exp(-11 * dt)).toFloat()
        val visualK = (1 - exp(-14 * dt)).toFloat()
        val glowKdt = (1 - exp(-16 * dt)).toFloat()
        var order = 0
        for (pass in intArrayOf(0, 2, 1)) {
            for (p in prep.placements) {
                val st = status(t, line, p.word)
                if (st != pass) continue
                val index = order++
                val progress = wordProgress(t, reveal, p.word)
                val passedAlpha = if (instant) 0f else if (chaotic) 0.9f else 0.82f
                val pulse = if (st == 1 && !instant) 1 + sin(t * 10 + p.word.start * 5).toFloat() * 0.04f * motion else 1f
                val drift = if (instant || t <= p.word.end) 0f else easeInOutQuad(clamp01(((t - p.word.end) / 5).toFloat()))
                val tScale = when (st) { 0 -> if (instant) p.scale else max(p.scale * 0.5f, 0.5f); 1 -> if (instant) p.scale else p.scale * 1.3f * pulse; else -> p.scale }
                val tRot = when (st) { 0 -> if (instant) 0f else 20f; 2 -> if (instant) 0f else p.passedRotate * drift; else -> 0f }
                val fx = sin(t * 1.2 + index * 0.6).toFloat() * motionEnergy * 4 * css
                val fy = cos(t * 1.5 + index * 0.4).toFloat() * motionEnergy * 2.5f * css
                val tx = cx0 + p.x + fx + if (st == 2) p.driftX * drift else 0f
                val ty = focusY + p.y + fy + if (st == 2) p.driftY * drift else 0f
                val tAlpha = when (st) { 0 -> 0f; 1 -> 1f; else -> passedAlpha }
                val tBlur = if (st == 0 && !instant) 10f * css else 0f
                val tMix = bodyMix(t, line, p.word)
                val tGlow = glowEnvelope(t, line, p.word)
                val init = instant && t >= p.word.start
                val s = states.getOrPut(p.id) {
                    CadState(cx0 + p.x, focusY + p.y, if (init) tRot else tRot + 16, if (init) tScale else max(p.scale * 0.5f, 0.5f),
                        if (init) tAlpha else 0f, if (init) tBlur else 10f * css, if (init) tMix else 0f, if (init) tGlow else 0f)
                }
                s.x = lerp(s.x, tx, transformK); s.y = lerp(s.y, ty, transformK)
                s.rot = lerp(s.rot, tRot, transformK); s.scale = lerp(s.scale, tScale, transformK)
                s.alpha = lerp(s.alpha, tAlpha, visualK); s.blur = lerp(s.blur, tBlur, visualK)
                s.mix = lerp(s.mix, tMix, visualK); s.glow = lerp(s.glow, tGlow, glowKdt)
                if (s.alpha < 0.015f && s.glow < 0.015f) continue
                val a = s.alpha * lineAlpha
                val anchorX = s.x + p.width / 2
                val anchorY = s.y - p.height * 0.42f
                if (st == 1 && !p.interlude && line.isChorus) {
                    val vw = p.width * s.scale
                    val vh = p.height * s.scale * 1.08f
                    ripple.color = withAlpha(p.color, 0.45f * (1 - progress) * a)
                    ripple.strokeWidth = 1.2f * css
                    canvas.drawCircle(anchorX, s.y - p.height * s.scale * 0.42f, max(vw, vh) * (0.55f + progress * 0.45f), ripple)
                }
                canvas.save()
                canvas.translate(anchorX, anchorY)
                canvas.rotate(s.rot)
                canvas.scale(s.scale, s.scale)
                val textX = -p.width / 2
                val base = -(fm.ascent + fm.descent) / 2
                // 光晕（三层 40px 的 text-shadow 近似成两层）
                val blurScale = 1 + energy * 0.22f
                val r = 40f * css * 0.6f * blurScale
                if (reveal == FxReveal.NORMAL && !p.cjk && p.glyphs.size > 1) {
                    var gx = textX
                    for ((gi, g) in p.glyphs.withIndex()) {
                        val gw = paint.measureText(g)
                        val k = (charGlow(t, p.word, p.fragmentStart + gi, max(p.wordGraphemes.size, p.glyphs.size), p.wordGraphemes) * clamp01(s.glow) * max(glowK, 0f)).coerceIn(0f, 1.6f)
                        if (k > 0.01f) {
                            drawTextShadowOnly(canvas, g, gx, base, paint, withAlpha(p.color, min(0.98f, k) * lineAlpha), r)
                            drawTextShadowOnly(canvas, g, gx, base, paint, withAlpha(p.color, min(0.35f, k * 0.26f) * lineAlpha), r * 1.6f)
                        }
                        gx += gw
                    }
                } else {
                    val k = (glowEnvelope(t, line, p.word) * clamp01(s.glow) * max(glowK, 0f)).coerceIn(0f, 1.6f)
                    if (k > 0.01f) {
                        drawTextShadowOnly(canvas, p.text, textX, base, paint, withAlpha(p.color, min(0.98f, k) * lineAlpha), r)
                        drawTextShadowOnly(canvas, p.text, textX, base, paint, withAlpha(p.color, min(0.35f, k * 0.26f) * lineAlpha), r * 1.6f)
                    }
                }
                paint.color = withAlpha(mixColor(theme.primary, p.color, s.mix), a)
                drawBlurredText(canvas, p.text, textX, base, paint, max(s.blur, lineBlur))
                canvas.restore()
            }
        }
        canvas.restore()
    }

    private fun easeInOutQuad(v: Float): Float { val n = clamp01(v); return if (n < 0.5f) 2 * n * n else 1 - (-2 * n + 2).pow(2) / 2 }

    override fun release() { prepared.clear(); states.clear() }
}
