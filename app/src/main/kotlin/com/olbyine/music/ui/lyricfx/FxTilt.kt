// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 倾诉（tilt/VisualizerTilt.tsx）：长句按概率断成 1–4 行逐行浮现，随机一行换成细斜体、字上下错落；唱到的字轻轻一鼓。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private fun pct(v: Float) = "${(v * 100).toInt()}%"

internal val TiltStyle = FxStyle(
    id = "tilt",
    label = "倾诉",
    description = "长句自动断行、随机斜体强调，像有人凑近低声说话",
    order = 20,
    previewSeed = "tilt-preview",
    glyph = FxGlyphs.TILT,
    settings = listOf(
        FxSettingGroup("倾诉参数", listOf(
            FxSetting.Slider("splitProbability", "分行概率", 0.75f, 0f, 1f, 0.05f, ::pct),
            FxSetting.Slider("tiltStyleProbability", "斜体强调概率", 0.35f, 0f, 1f, 0.05f, ::pct),
            FxSetting.Choice("colorScheme", "配色方案", "default", listOf(
                "default" to "双色1", "swap" to "双色2", "accentAll" to "单色1", "primaryAll" to "单色2",
            )),
        )),
    ),
    quickControls = listOf("colorScheme"),
    create = ::TiltRenderer,
)

private class TiltChar(val text: String, val space: Boolean, val ci: Int, val start: Double, val end: Double, val x: Float, val width: Float)

private class TiltSegment(
    val text: String,
    val tilt: Boolean,
    val chars: List<TiltChar>,
    val width: Float,
    val fontSize: Float,
    val lineHeight: Float,
    val visibleAt: Double,
    var y: Float = 0f,
)

private class TiltLayout(val line: FxLine, val segments: List<TiltSegment>)

private class TiltRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val split = env.tuning.float("splitProbability").coerceIn(0f, 1f)
    private val tiltProb = env.tuning.float("tiltStyleProbability").coerceIn(0f, 1f)
    private val scheme = env.tuning.string("colorScheme")
    private val css = env.density
    private val normalPaint = fxTextPaint(theme, 10f, 400)
    private val tiltPaint = fxTextPaint(theme, 10f, 300).apply {
        typeface = FxFonts.typeface(theme.fontStyle, 300, italic = true)
        textSkewX = if (typeface?.isItalic == true) 0f else -0.2f
    }
    private val layouts = HashMap<Int, TiltLayout>()
    private val normalColor = when (scheme) { "swap", "accentAll" -> theme.accent; else -> theme.primary }
    private val tiltColor = when (scheme) { "swap", "primaryAll" -> theme.primary; else -> theme.accent }

    private fun seeded(seed: Double, offset: Int): Float {
        val x = sin(seed * 1000 + offset) * 10000
        return (x - floor(x)).toFloat()
    }

    private fun lineCount(charCount: Int, seed: Double): Int {
        val normalized = ln(charCount + 4.0) / ln(24.0)
        val jitter = seeded(seed, 1) * 0.6 + 0.7
        val score = normalized * jitter * split
        return when { score < 0.45 -> 1; score < 1.05 -> 2; score < 1.7 -> 3; else -> 4 }
    }

    private fun layout(line: FxLine): TiltLayout = layouts.getOrPut(line.index) {
        if (layouts.size > 6) layouts.keys.filter { it < line.index - 2 || it > line.index + 2 }.forEach { layouts.remove(it) }
        build(line)
    }

    private fun build(line: FxLine): TiltLayout {
        val full = line.text
        val seed = line.start
        val available = env.safe.width() * 0.85f
        val basePx = max(env.width * 0.06875f, 90f * css * env.fontScale)
        val ellipsis = full.trim().all { it.isWhitespace() || it in ".…·。" }
        var texts = if (ellipsis) listOf(full) else splitSentences(full, lineCount(full.trim().length, seed), seed)
        fun pickTilt(n: Int, offsetBase: Int): Int {
            val candidates = (0 until n).filter { seeded(seed, offsetBase + it) < tiltProb }
            return if (candidates.isEmpty()) -1 else candidates[floor(seeded(seed, 200) * candidates.size).toInt().coerceIn(0, candidates.lastIndex)]
        }
        var tiltIndex = pickTilt(texts.size, 100)
        fun width(text: String, tilt: Boolean, px: Float): Float {
            val p = if (tilt) tiltPaint else normalPaint
            p.textSize = px
            return p.measureText(text.trim()) * (1f + if (tilt) 0.15f else 0.08f)
        }
        var scale = 1f
        val tiltW = texts.withIndex().filter { it.index == tiltIndex }.maxOfOrNull { width(it.value, true, basePx) } ?: 0f
        val normalW = texts.withIndex().filter { it.index != tiltIndex }.maxOfOrNull { width(it.value, false, basePx) } ?: 0f
        val maxOver = max(tiltW / available, normalW / available)
        if (maxOver > 1f) {
            if (maxOver >= 1.6f) {
                val target = available * 1.45f
                val total = width(full, false, basePx)
                val n = min(4, max(texts.size + 1, kotlin.math.ceil(total / target).toInt()))
                if (n > texts.size) {
                    texts = splitSentences(full, n, seed)
                    tiltIndex = if (seeded(seed, 300) < tiltProb) floor(seeded(seed, 301) * texts.size).toInt().coerceIn(0, texts.lastIndex) else -1
                    val w = if (tiltIndex >= 0) width(texts[tiltIndex], true, basePx) else texts.maxOf { width(it, false, basePx) }
                    if (w > available) scale = max(if (tiltIndex >= 0) 0.5f else 0.55f, available / w)
                }
            } else {
                scale = if (tiltW / available >= normalW / available && tiltW > 0) max(0.5f, available / tiltW) else max(0.55f, available / normalW)
            }
        }
        // 每段对应的词与时间
        val graphemes = lineGraphemes(line)
        var offset = 0
        val segs = ArrayList<TiltSegment>()
        val n = texts.size
        texts.forEachIndexed { i, raw ->
            val lead = raw.length - raw.trimStart().length
            val text = raw.trim()
            val segStart = offset + lead
            val segEnd = segStart + text.length
            offset += raw.length
            val segG = graphemes.filter { it.offset >= segStart && it.offset < segEnd }
            val startT = segG.firstOrNull { it.text.isNotBlank() }?.start ?: line.start
            val endT = segG.lastOrNull { it.text.isNotBlank() }?.end ?: line.renderEnd
            val tilt = i == tiltIndex
            val shortLast = i == n - 1 && n >= 2 && !tilt && text.length <= 2 && text.length * 2 <= texts[n - 2].trim().length
            val b = scale * env.fontScale * (if (shortLast) 1.18f else 1f)
            val size = clampVw(env, 50f, 6.875f, 90f, if (tilt) scale * env.fontScale else b)
            val paint = if (tilt) tiltPaint else normalPaint
            paint.textSize = size
            val spacing = size * if (tilt) 0.15f else 0.08f
            var x = 0f
            var ci = 0
            val chars = splitGraphemes(text).mapIndexed { gi, g ->
                val space = g.isBlank()
                val w = if (space) max(paint.measureText(" "), size * if (tilt) 0.35f else 0.25f) else paint.measureText(g)
                val timing = segG.getOrNull(gi)
                val dur = (endT - startT).coerceAtLeast(0.3)
                val nonSpace = text.count { !it.isWhitespace() }.coerceAtLeast(1)
                val s = timing?.start ?: (startT + ci * dur / nonSpace)
                val e = timing?.end?.takeIf { it > s } ?: (s + dur / nonSpace)
                TiltChar(g, space, ci, s, e, x, w).also { x += w + spacing; if (!space) ci++ }
            }
            segs += TiltSegment(text, tilt, chars, max(0f, x - spacing), size, size * if (tilt) 1.25f else 1.35f, max(line.start, startT - 0.25))
        }
        val gap = 14f * css
        val totalH = segs.sumOf { it.lineHeight.toDouble() }.toFloat() + gap * (segs.size - 1)
        var y = env.safe.centerY() - totalH / 2
        for (s in segs) { s.y = y + s.lineHeight / 2; y += s.lineHeight + gap }
        return TiltLayout(line, segs)
    }

    /** 唱到一个字：一鼓（正弦起落），之后留 0.25 的余温。 */
    private fun pulse(t: Double, c: TiltChar): Float {
        val raw = max(c.end - c.start, 0.05)
        val dur = raw.coerceIn(0.2, 0.9)
        val e = t - c.start
        if (e < 0) return 0f
        if (e <= dur) return sin(e / dur * PI).toFloat()
        val after = e - dur
        val ramp = dur * 1.2
        return if (after >= ramp) 0.25f else (0.25 * after / ramp).toFloat()
    }

    private fun ease(t: Float) = easeOutQuadish(t)
    private fun easeOutQuadish(t: Float): Float { val u = clamp01(t); return 1 - (1 - u) * (1 - u) }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val t = frame.time
        val current = env.lines.getOrNull(frame.lineIndex)
        val last = current?.index ?: env.lines.indexOfLast { it.start <= t }
        for (i in max(0, last - 2)..last) {
            val line = env.lines.getOrNull(i) ?: continue
            if (line === current) continue
            val exitAt = glowExitTime(env.lines, line)
            val e = t - exitAt
            if (e < 0 || e >= 0.45) continue
            drawLine(canvas, layout(line), t, 1f - easeInOut((e / 0.45).toFloat()), exitAt)
        }
        if (current != null) drawLine(canvas, layout(current), t, tween(t - current.start, 0.3), Double.MAX_VALUE)
    }

    private fun drawLine(canvas: Canvas, layout: TiltLayout, t: Double, alpha: Float, frozenAt: Double) {
        if (alpha <= 0.003f) return
        val cx = env.safe.centerX()
        for (s in layout.segments) {
            val e = min(t, frozenAt) - s.visibleAt
            if (e < 0) continue
            val k = ease((e / if (s.tilt) 0.6 else 0.55).toFloat())
            val segAlpha = k * alpha
            if (segAlpha <= 0.003f) continue
            val dy = (if (s.tilt) 24f else 20f) * css * (1 - k)
            val sc = if (s.tilt) lerp(0.92f, 1f, k) else 1f
            val paint = if (s.tilt) tiltPaint else normalPaint
            paint.textSize = s.fontSize
            val fm = paint.fontMetrics
            val base = -(fm.ascent + fm.descent) / 2
            val yOffset = s.fontSize / 6f
            canvas.save()
            canvas.translate(cx, s.y + dy)
            canvas.scale(sc, sc)
            val left = -s.width / 2
            for (c in s.chars) {
                if (c.space) continue
                val ce = e - c.ci * (if (s.tilt) 0.05 else 0.04)
                val ca = ease((ce / 0.5).toFloat())
                if (ca <= 0.003f) continue
                val stagger = if (s.tilt) (if (c.ci % 2 == 0) -1f else 1f) * yOffset * (2f - ca) else 0f
                val p = 1f + pulse(t, c) * if (s.tilt) 0.18f else 0.15f
                paint.color = mulAlpha(if (s.tilt) tiltColor else normalColor, ca * segAlpha)
                canvas.save()
                canvas.translate(left + c.x + c.width / 2, stagger)
                if (p != 1f) canvas.scale(p, p)
                canvas.drawText(c.text, -c.width / 2, base, paint)
                canvas.restore()
            }
            canvas.restore()
        }
    }

    override fun release() { layouts.clear() }
}
