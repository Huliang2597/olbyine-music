// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 回环（claddagh/）：歌词一字一字排在一条倾斜的细长椭圆轨道上，随演唱沿轨道推进，每行相隔半圈。
// 离焦点越远字越小、越淡、越糊；唱到的字从淡色闪成强调色并发光。中间一根随低音伸缩的轴线。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

internal val CladdaghStyle = FxStyle(
    id = "claddagh",
    label = "回环",
    description = "歌词沿倾斜圆环轨道循环推进，大小对比拉开纵深",
    order = 60,
    previewSeed = "claddagh-preview",
    glyph = FxGlyphs.CLADDAGH,
    settings = listOf(
        FxSettingGroup("轨道", listOf(
            FxSetting.Slider("focusScaleRatio", "主歌词放大倍率", 0.65f, 0f, 1.5f, 0.05f),
            FxSetting.Slider("radiusScale", "轨道半径", 1f, 0.5f, 1.6f, 0.05f),
            FxSetting.Slider("ellipseTiltDeg", "轨道倾斜度", 45f, 0f, 90f, 1f, { "${it.toInt()}°" }),
            FxSetting.Toggle("showAxisLine", "中间轴线", true),
            FxSetting.Slider("letterSpacingOffset", "主歌词字符间距", 0f, -10f, 40f, 1f),
            FxSetting.Slider("positionX", "左右位置", 0f, -40f, 40f, 1f, { "${it.toInt()}%" }),
            FxSetting.Slider("positionY", "上下位置", 0f, -40f, 40f, 1f, { "${it.toInt()}%" }),
        )),
        FxSettingGroup("翻译", listOf(
            FxSetting.Toggle("showTranslation", "显示翻译", false, hint = "把翻译排在轨道上，跟着歌词一起走"),
            FxSetting.Slider("translationScale", "翻译放大倍率", 1f, 0.5f, 2f, 0.05f),
            FxSetting.Slider("translationLetterSpacingOffset", "翻译字符间距", 0f, -10f, 40f, 1f),
        )),
    ),
    quickControls = listOf("showAxisLine", "showTranslation"),
    create = ::CladdaghRenderer,
)

private const val MAX_ARC_SPAN = 4.25
private const val BASE_TRACKING_EM = 0.18f
private const val BACK_FOLLOW_RATIO = 0.28
private const val BACK_ORBIT_FOLLOW_RATIO = 0.52
private const val NEXT_LINE_ENTRY_LEAD = 0.34

private class RingGlyph(val text: String, var start: Double, var end: Double, val color: Int?, var nominalAngle: Double = 0.0, var scaleFactor: Double = 1.0)

private class RingLine(val line: FxLine, val glyphs: List<RingGlyph>, val translation: List<RingGlyph>, val visualLength: Float)

private fun normalizeReadable(deg: Double): Double {
    var d = deg
    while (d > 90) d -= 180
    while (d < -90) d += 180
    return d
}

private class CladdaghRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val tu = env.tuning
    private val css = env.density
    private val focusScale = tu.float("focusScaleRatio").toDouble()
    private val tilt = tu.float("ellipseTiltDeg").toDouble()
    private val showAxis = tu.bool("showAxisLine")
    private val letterOffset = tu.float("letterSpacingOffset") * css
    private val posX = tu.float("positionX") / 100f * env.width
    private val posY = tu.float("positionY") / 100f * env.height
    private val showTranslation = tu.bool("showTranslation")
    private val baseFont = 72f * css * env.fontScale * if (env.preview) 0.6f else 1f
    private val translationFont = baseFont * 0.5f * tu.float("translationScale")
    private val translationOffset = tu.float("translationLetterSpacingOffset") * css
    private val rx = min(env.width * 0.44f, 560f * css) * tu.float("radiusScale")
    private val spacingScale = (1 + focusScale) / 1.65
    private val paint = fxTextPaint(theme, baseFont).apply { textAlign = Paint.Align.LEFT }
    private val trPaint = fxTextPaint(theme, translationFont, 600)
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val baseColor = withAlpha(theme.primary, 0.55f)
    private val highlight = theme.accent
    private val rings = HashMap<Int, RingLine>()

    // ---- 排版：字素时间线（空格补时长）+ 量出来的弧长角度
    private fun ring(index: Int): RingLine? {
        val line = env.lines.getOrNull(index) ?: return null
        return rings.getOrPut(index) {
            if (rings.size > 8) rings.keys.filter { it < index - 3 || it > index + 3 }.forEach { rings.remove(it) }
            val ranges = wordColorRanges(line.text, theme.wordColors)
            val glyphs = lineGraphemes(line).map { g -> RingGlyph(g.text, g.start, g.end, ranges.colorAt(g.offset, g.offset + g.text.length)) }
            adjustTimeline(glyphs, line)
            measure(glyphs, paint, baseFont, spacingScale, letterOffset)
            val tr = if (showTranslation) line.translation?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
                splitGraphemes(text).map { RingGlyph(it, 0.0, 0.0, null) }.also { measure(it, trPaint, translationFont, 1.0, translationOffset) }
            } ?: emptyList() else emptyList()
            RingLine(line, glyphs, tr, line.text.sumOf { if (isCjk(it.toString())) 1.0 else 0.5 }.toFloat())
        }
    }

    /** 时长为零的字（空格、词间）从左右邻居借时长，每个至少 60 毫秒。 */
    private fun adjustTimeline(g: List<RingGlyph>, line: FxLine) {
        val n = g.size
        var i = 0
        while (i < n) {
            if (g[i].start == g[i].end) {
                var j = i
                while (j < n && g[j].start == g[j].end) j++
                val count = j - i
                var gs = if (i > 0) g[i - 1].end else line.start
                var ge = if (j < n) g[j].start else line.end
                val need = count * 0.06
                var dur = ge - gs
                if (dur < need) {
                    val deficit = need - dur
                    if (i > 0 && j < n) {
                        val prevSteal = min(deficit / 2, max(0.0, g[i - 1].end - g[i - 1].start - 0.04))
                        val nextSteal = min(deficit - prevSteal, max(0.0, g[j].end - g[j].start - 0.04))
                        gs -= prevSteal; ge += nextSteal
                        g[i - 1].end = gs; g[j].start = ge
                    } else if (i > 0) {
                        val steal = min(deficit, max(0.0, g[i - 1].end - g[i - 1].start - 0.04))
                        gs -= steal; g[i - 1].end = gs
                    } else if (j < n) {
                        val steal = min(deficit, max(0.0, g[j].end - g[j].start - 0.04))
                        ge += steal; g[j].start = ge
                    }
                    dur = ge - gs
                }
                val unit = if (dur > 0) dur / count else 0.0
                for (k in i until j) { g[k].start = gs + unit * (k - i); g[k].end = gs + unit * (k - i + 1) }
                i = j
            } else i++
        }
    }

    private fun measure(g: List<RingGlyph>, p: Paint, px: Float, scale: Double, extra: Float) {
        if (g.isEmpty()) return
        val offsets = FloatArray(g.size + 1)
        val sb = StringBuilder()
        for (i in g.indices) {
            sb.append(g[i].text)
            val w = p.measureText(sb.toString()) + px * 0.04f * (i + 1)
            offsets[i + 1] = max(offsets[i], w + i * px * BASE_TRACKING_EM + i * extra)
        }
        val total = offsets[g.size] * scale
        val radius = max(rx, max(px * 2, 1f)).toDouble()
        val span = total / radius
        val factor = if (span > MAX_ARC_SPAN) MAX_ARC_SPAN / span else 1.0
        for (i in g.indices) {
            val center = (offsets[i] + offsets[i + 1]) / 2.0 * scale
            g[i].nominalAngle = (center / radius - span / 2) * factor
            g[i].scaleFactor = factor
        }
    }

    // ---- 时间 → 角度
    private fun fractionalIndex(g: List<RingGlyph>, t: Double, renderEnd: Double): Double {
        if (g.isEmpty()) return 0.0
        if (g.size == 1) {
            val dur = max(0.2, renderEnd - g[0].start)
            return if (t <= g[0].start) 0.0 else (t - g[0].start) / dur
        }
        if (t <= g[0].start) return 0.0
        val last = g.lastIndex
        if (t >= g[last].start) {
            if (renderEnd > g[last].start) return last + ((t - g[last].start) / (renderEnd - g[last].start)).coerceIn(0.0, 1.0) * 2.0
            val itemDur = g[last].end - g[last].start
            val gap = g[last].start - g[last - 1].start
            val step = if (itemDur > 0) itemDur else if (gap > 0) gap else 0.5
            return last + min((t - g[last].start) / step, 1.8)
        }
        for (i in 0 until last) {
            val a = g[i].start
            val b = g[i + 1].start
            if (t >= a && t < b) return if (b == a) i.toDouble() else i + (t - a) / (b - a)
        }
        return last.toDouble()
    }

    private fun wordOffset(g: List<RingGlyph>, t: Double, renderEnd: Double): Double {
        if (g.isEmpty()) return 0.0
        val f = fractionalIndex(g, t, renderEnd)
        val last = g.lastIndex
        if (f <= last) {
            val i = floor(f).toInt()
            val a = g[i].nominalAngle
            val b = g[min(i + 1, last)].nominalAngle
            return a + (b - a) * (f - i)
        }
        val step = g[last].nominalAngle - g[max(0, last - 1)].nominalAngle
        return g[last].nominalAngle + step * (f - last)
    }

    private fun progress(g: List<RingGlyph>, t: Double, renderEnd: Double): Double {
        if (g.isEmpty()) return 0.0
        if (g.size == 1) return ((t - g[0].start) / max(0.001, renderEnd - g[0].start)).coerceIn(0.0, 1.0)
        return (fractionalIndex(g, t, renderEnd) / max(1, g.lastIndex)).coerceIn(0.0, 1.0)
    }

    private fun ownRenderEnd(index: Int): Double {
        val line = env.lines[index]
        val next = env.lines.getOrNull(index + 1)
        return max(line.renderEnd, next?.let { it.start - NEXT_LINE_ENTRY_LEAD } ?: (line.end + 10.0))
    }

    /** 焦点行：当前行，空档里是刚唱完的那行。 */
    private fun focusIndex(frame: FxFrame): Int {
        if (frame.lineIndex >= 0) return frame.lineIndex
        return env.lines.indexOfLast { it.end < frame.time }
    }

    /** 整个轨道的转角：换行时用弹簧（55 / 14 / 0.9）转半圈。 */
    private fun lineOffset(center: Int, t: Double): Double {
        if (center <= 0) return max(center, 0) * PI
        val start = env.lines[center].start
        val e = t - start
        if (e > 4 || e < 0) return center * PI
        return (center - 1) * PI + PI * springStep(e, 55.0, 14.0, 0.9)
    }

    override val animatesWhenPaused: Boolean get() = false

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val t = frame.time
        val center = focusIndex(frame)
        val bass = frame.audio.bass.coerceIn(0f, 1f).let { if (frame.paused) 0f else it }
        val vocal = frame.audio.vocal.coerceIn(0f, 1f).let { if (frame.paused) 0f else it }
        val cx = env.width / 2f + posX
        val cy = env.height / 2f + posY
        val chorus = env.lines.getOrNull(center)?.isChorus == true
        if (showAxis) drawAxis(canvas, cx, cy, bass, vocal, chorus, t, center)
        if (center < 0 && env.lines.isEmpty()) return
        val base = max(0, center)
        val offset = lineOffset(center, t)
        val activeRing = ring(base)
        val activeEnd = ownRenderEnd(base)
        val activeWord = activeRing?.let { wordOffset(it.glyphs, t, activeEnd) } ?: 0.0
        val activeProgress = activeRing?.let { progress(it.glyphs, t, activeEnd) } ?: 0.0
        val (intensityMul, maxScale) = when (theme.intensity) { FxIntensity.CALM -> 0.08f to 1.08f; FxIntensity.NORMAL -> 0.25f to 1.25f; FxIntensity.CHAOTIC -> 0.95f to 1.95f }
        val scaleFactor = min(1 + bass * intensityMul, maxScale)
        val curRx = rx * scaleFactor
        canvas.save()
        canvas.translate(cx, cy)
        for (idx in (base - 1)..(base + 2)) {
            val r = ring(idx) ?: continue
            drawRing(canvas, r, idx, max(center, -1), t, offset, curRx, bass, activeWord, activeProgress)
        }
        canvas.restore()
    }

    private fun drawAxis(canvas: Canvas, cx: Float, cy: Float, bass: Float, vocal: Float, chorus: Boolean, t: Double, center: Int) {
        var to = theme.accent
        if (to == theme.primary) to = theme.secondary
        if (to == theme.primary) to = 0xffffffff.toInt()
        val power = max(bass, vocal)
        val ratio = min(1f, max(0f, power - 0.02f) / 0.58f)
        val mixed = withAlpha(mixColor(theme.primary, to, ratio), 0.2f + 0.75f * ratio)
        val sq = bass * bass
        val w = 300f * css
        val h = 4f * css
        axisPaint.shader = LinearGradient(-w / 2, 0f, w / 2, 0f, intArrayOf(0, mixed, mixed, 0), floatArrayOf(0f, 0.2f, 0.8f, 1f), Shader.TileMode.CLAMP)
        val since = env.lines.getOrNull(center)?.let { t - it.start } ?: 1.0
        val glowI = if (chorus) clamp01((since / 0.33).toFloat()) else 0f
        if (glowI > 0.001f) axisPaint.setShadowLayer((4 + bass * 12) * glowI * css, 0f, 0f, withAlpha(mixed, glowI)) else axisPaint.clearShadowLayer()
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate((90 - tilt).toFloat())
        canvas.scale(1 + sq * 1.5f, 1 + sq * 0.5f)
        canvas.drawRect(-w / 2, -h / 2, w / 2, h / 2, axisPaint)
        canvas.restore()
    }

    private fun drawRing(canvas: Canvas, r: RingLine, lineIndex: Int, center: Int, t: Double, lineOffset: Double, curRx: Float, power: Float, activeWord: Double, activeProgress: Double) {
        val line = r.line
        val upcoming = lineIndex > center
        val entry = if (upcoming) ((t - (line.start - NEXT_LINE_ENTRY_LEAD)) / NEXT_LINE_ENTRY_LEAD).coerceIn(0.0, 1.0).toFloat() else 0f
        val diff = abs(lineOffset - lineIndex * PI) / PI
        val curLen = env.lines.getOrNull(center)?.let { ring(it.index)?.visualLength } ?: 0f
        var lengthFade = 1f
        var lengthScale = 1f
        if (lineIndex > center && curLen > 10) {
            val strength = clamp01((curLen - 10) / 8) * ((r.visualLength - 5) / 5).coerceIn(0.4f, 1f)
            val p = clamp01(((diff - 0.4) / 0.5).toFloat())
            lengthFade = 1f - strength * p
            lengthScale = 1f - strength * 0.25f * p
        }
        val ownEnd = ownRenderEnd(lineIndex)
        var word = wordOffset(r.glyphs, t, ownEnd)
        if (lineIndex >= center) {
            val follow = if (lineIndex > center) 1.0 else diff.coerceIn(0.0, 1.0)
            val orbit = PI * BACK_ORBIT_FOLLOW_RATIO * (1 - (1 - activeProgress).pow(1.35))
            word += (activeWord * BACK_FOLLOW_RATIO + orbit) * follow
        }
        val rMajor = curRx.toDouble()
        val rMinor = curRx * 0.09
        val rot = -tilt * PI / 180
        val cosR = cos(rot)
        val sinR = sin(rot)
        val activeFactor = max(0.0, 1 - diff)
        val maxVisible = curRx * 0.48
        paint.textSize = baseFont
        val fm = paint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2
        for ((i, g) in r.glyphs.withIndex()) {
            if (g.text.isBlank()) continue
            val psi = lineIndex * PI + g.nominalAngle - lineOffset - word
            val delta = psi * rMajor
            val theta = delta / rMajor
            val lc = cos(theta)
            val d = (lc + 1) / 2
            val spacing = 0.35 + 0.65 * d.pow(1.2)
            val rawX = sin(theta) * rMajor * spacing
            var rawY = lc * rMinor
            if (line.isChorus) rawY += (if (i % 2 == 0) 1 else -1) * baseFont * (0.06 + power * 0.12)
            val x = rawX * cosR - rawY * sinR
            val y = rawX * sinR + rawY * cosR
            val tx = cos(theta) * rMajor
            val ty = -sin(theta) * rMinor
            val tangent = normalizeReadable(atan2(tx * sinR + ty * cosR, tx * cosR - ty * sinR) * 180 / PI)
            val f = activeFactor * (1 - min(1.0, abs(delta) / maxVisible)).pow(1.8)
            var opacity = (0.35 + 0.65 * d.pow(1.5) * (0.35 + 0.65 * f)) * (0.68 + 0.32 * d.pow(1.9))
            opacity *= (2 - diff).coerceIn(0.0, 1.0)
            if (lineIndex < center) opacity *= max(0.0, 1 - diff)
            opacity *= lengthFade
            if (upcoming) opacity *= 0.18 + 0.82 * entry
            if (diff > 0.02) {
                val threshold = 1.0 - 1.2 * ((diff - 0.3) / 0.6).coerceIn(0.0, 1.0)
                if (lc > threshold) opacity *= (1.0 - (lc - threshold) / 0.15).coerceIn(0.0, 1.0)
            }
            if (opacity < 0.002) continue
            val scale = (0.22 + 0.98 * d.pow(1.5)) * (1.0 + focusScale * f) * lengthScale * g.scaleFactor
            val blur = 8.0 * (1 - d) * (1 - 0.5 * f) * css
            val tiltAngle = (tangent * (0.4 + 0.6 * d)).coerceIn(-38.0, 38.0)
            // 颜色：没唱到是淡正文色，唱的一瞬闪一下，唱过是强调色。
            val progressC = when { t >= g.end -> 1.0; t > g.start -> if (g.end > g.start) (t - g.start) / (g.end - g.start) else 1.0; else -> 0.0 }
            val baseGlow = if (line.isChorus) (36 + power * 24) * f.pow(1.5) else 24 * f.pow(2.0)
            val hi = g.color ?: highlight
            var color = baseColor
            var alpha = 0.55f
            var flash = 0.0
            if (progressC >= 1) { color = hi; alpha = 1f } else if (progressC > 0) {
                val pf = min(1.0, progressC * 15).toFloat()
                alpha = 0.55f + 0.45f * pf
                color = withAlpha(mixColor(baseColor, hi, pf), alpha)
                if (progressC < 0.4) flash = (1 - progressC / 0.4).pow(2.0) * 0.65
            }
            val glowRadius = (baseGlow * (1 + flash)).toFloat() * css
            val fade = clamp01((glowRadius / css - 0.5f) / 2f)
            val w = paint.measureText(g.text)
            canvas.save()
            canvas.translate(x.toFloat(), y.toFloat())
            canvas.rotate(tiltAngle.toFloat())
            canvas.scale(scale.toFloat(), scale.toFloat())
            val a = opacity.toFloat()
            if (glowRadius > 0.5f && fade > 0.01f) {
                if (line.isChorus) {
                    drawTextShadowOnly(canvas, g.text, -w / 2, baseline, paint, mulAlpha(withAlpha(mixColor(color, theme.primary, 0.65f), fade), a), glowRadius * 0.35f)
                }
                drawTextShadowOnly(canvas, g.text, -w / 2, baseline, paint, mulAlpha(withAlpha(color, alpha * fade), a), glowRadius)
            }
            paint.color = mulAlpha(color, a)
            drawBlurredText(canvas, g.text, -w / 2, baseline, paint, blur.toFloat())
            canvas.restore()
        }
        // 沿轨道的翻译
        if (r.translation.isNotEmpty()) {
            trPaint.textSize = translationFont
            val tfm = trPaint.fontMetrics
            val tb = -(tfm.ascent + tfm.descent) / 2
            val gap = baseFont * 0.62 * (1 + focusScale * 0.5) + translationFont * 0.8
            val sung = progress(r.glyphs, t, ownEnd) * r.translation.size
            for ((i, g) in r.translation.withIndex()) {
                if (g.text.isBlank()) continue
                val psi = lineIndex * PI + g.nominalAngle - lineOffset - word
                val delta = psi * rMajor
                val theta = delta / rMajor
                val lc = cos(theta)
                val d = (lc + 1) / 2
                val depth = 0.22 + 0.98 * d.pow(1.5)
                val rawX = sin(theta) * rMajor * (0.35 + 0.65 * d.pow(1.2))
                val rawY = lc * rMinor + gap * depth
                val x = rawX * cosR - rawY * sinR
                val y = rawX * sinR + rawY * cosR
                val tx = cos(theta) * rMajor
                val ty = -sin(theta) * rMinor
                val tangent = normalizeReadable(atan2(tx * sinR + ty * cosR, tx * cosR - ty * sinR) * 180 / PI)
                val f = activeFactor * (1 - min(1.0, abs(delta) / maxVisible)).pow(1.8)
                var opacity = (0.35 + 0.65 * d.pow(1.5) * (0.35 + 0.65 * f)) * (0.68 + 0.32 * d.pow(1.9))
                opacity *= (2 - diff).coerceIn(0.0, 1.0) * lengthFade * 0.9
                if (lineIndex < center) opacity *= max(0.0, 1 - diff)
                if (upcoming) opacity *= 0.18 + 0.82 * entry
                if (diff > 0.02) {
                    val threshold = 1.0 - 1.2 * ((diff - 0.3) / 0.6).coerceIn(0.0, 1.0)
                    if (lc > threshold) opacity *= (1.0 - (lc - threshold) / 0.15).coerceIn(0.0, 1.0)
                }
                if (opacity < 0.002) continue
                val scale = depth * (1 + focusScale * 0.35 * f) * lengthScale * g.scaleFactor
                val blur = 8.0 * (1 - d) * (1 - 0.5 * f) * css
                val tiltAngle = (tangent * (0.4 + 0.6 * d)).coerceIn(-38.0, 38.0)
                val s = (sung - i).coerceIn(0.0, 1.0).toFloat()
                val color = if (s > 0) withAlpha(mixColor(baseColor, highlight, s), 0.55f + 0.3f * s) else baseColor
                val w = trPaint.measureText(g.text)
                canvas.save()
                canvas.translate(x.toFloat(), y.toFloat())
                canvas.rotate(tiltAngle.toFloat())
                canvas.scale(scale.toFloat(), scale.toFloat())
                trPaint.color = mulAlpha(color, opacity.toFloat())
                drawBlurredText(canvas, g.text, -w / 2, tb, trPaint, blur.toFloat())
                canvas.restore()
            }
        }
    }

    override fun release() { rings.clear() }
}
