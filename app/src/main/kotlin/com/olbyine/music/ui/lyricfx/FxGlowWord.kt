// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 流光 / 云阶共用的逐词组件（GlowWord.tsx + glowWordVariants.ts + wordGlow.ts + glowWordOverlap.ts）。
// 上游靠 framer-motion 在状态切换时起动画；这里状态切换的时刻都能从歌词时间算出来，
// 所以每一帧直接按「离切换过了多久」求出位置、缩放、颜色、模糊和光晕，不需要保存动画状态。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 激活的词放大到配置缩放的这么多倍。 */
internal const val GLOW_ACTIVE_SCALE = 1.4f
/** GlowWord 的行框高度（em）。 */
internal const val GLOW_LINE_HEIGHT = 1.22f

/** 一个词的排版与姿态（各模式的 WordLayoutConfig）。x / y / 宽度都是像素。 */
internal class GlowWordConfig(
    val x: Float,
    val y: Float,
    val rotate: Float,
    val scale: Float,
    val passedRotate: Float,
)

/** 词在一帧里的样子。 */
internal class GlowWordPose {
    var opacity = 0f
    var scale = 1f
    var x = 0f
    var y = 0f
    var rotate = 0f
    var color = 0
    var blur = 0f
}

/** 把排版里要的那些词拼起来：纯标点贴到前一个词上（applyStickyPunctuationLayoutUnits 的近似）。 */
internal fun glowDisplayWords(line: FxLine): List<FxWord> {
    val out = ArrayList<FxWord>()
    var pendingLead: FxWord? = null
    for (w in line.words) {
        val text = w.text.trim()
        if (text.isEmpty()) continue
        val punct = text.none { it.isLetterOrDigit() }
        if (punct) {
            val last = out.lastOrNull()
            if (last != null) out[out.lastIndex] = FxWord(last.text + text, last.start, max(last.end, w.end))
            else pendingLead = FxWord((pendingLead?.text ?: "") + text, pendingLead?.start ?: w.start, w.end)
            continue
        }
        val lead = pendingLead
        pendingLead = null
        out += if (lead != null) FxWord(lead.text + text, lead.start, w.end) else FxWord(text, w.start, w.end)
    }
    pendingLead?.let { out += it }
    return out
}

/**
 * 一个词：等待（淡、小、偏、糊）→ 演唱（弹簧到位、放大 1.4、变强调色、发光）→ 唱过（回到原大小、慢慢转、退回正文色）。
 */
internal class GlowWordAnimator(
    private val word: FxWord,
    private val hints: FxHints,
    private val config: GlowWordConfig,
    private val baseColor: Int,
    private val activeColor: Int,
    private val chaotic: Boolean,
    private val wordRotation: Boolean,
    private val density: Float,
) {
    private val tActive = word.start - hints.lookahead
    private val tPassed = hints.activeEnd(word)
    private val duration = hints.displayDuration(word)
    val graphemes: List<FxGrapheme> = wordGraphemes(word)

    // 三个姿态
    private val wX = config.x + sin(config.y) * 100f * density
    private val wY = config.y + cos(config.x) * 50f * density
    private val wRot = if (wordRotation) config.rotate + 20f else 0f
    private val aScale = if (config.scale.isNaN()) 1.5f else config.scale * GLOW_ACTIVE_SCALE

    fun pose(t: Double, out: GlowWordPose) {
        when {
            t < tActive -> setWaiting(out)
            t < tPassed || tPassed <= tActive -> activePose(t - tActive, out)
            else -> {
                // 唱过：从切换那一刻的样子出发（弹簧可能还没停稳）。
                activePose(tPassed - tActive, out)
                val e = t - tPassed
                val k = easeInOut(tween(e, 0.5))
                val passedOpacity = if (chaotic) 0.9f else 0.82f
                out.opacity = lerp(out.opacity, passedOpacity, k)
                out.scale = lerp(out.scale, if (config.scale == 0f) 1f else config.scale, k)
                out.x = lerp(out.x, config.x, k)
                out.y = lerp(out.y, config.y, k)
                out.rotate = lerp(out.rotate, config.rotate + config.passedRotate, tween(e, 5.0))
                val ck = easeInOut(tween(e, when (hints.reveal) { FxReveal.INSTANT -> 0.12; FxReveal.FAST -> 0.24; FxReveal.NORMAL -> 0.8 }))
                out.color = mixColor(out.color, baseColor, ck)
                out.blur = 0f
            }
        }
    }

    private fun setWaiting(out: GlowWordPose) {
        out.opacity = 0f
        out.scale = 0.5f
        out.x = wX
        out.y = wY
        out.rotate = wRot
        out.color = baseColor
        out.blur = 10f * density
    }

    private fun activePose(e: Double, out: GlowWordPose) {
        val p = springStep(e, 200.0, 20.0)
        out.opacity = tween(e, 0.1)
        out.scale = lerp(0.5f, aScale, p)
        out.x = lerp(wX, config.x, p)
        out.y = lerp(wY, config.y, p)
        out.rotate = lerp(wRot, config.rotate, p)
        out.color = mixColor(baseColor, activeColor, tween(e, if (duration > 0) duration else 0.2))
        val blurDur = when (hints.reveal) { FxReveal.INSTANT -> 0.08; FxReveal.FAST -> 0.12; FxReveal.NORMAL -> 0.2 }
        out.blur = 10f * density * (1f - tween(e, blurDur))
    }

    /** 字素 i（或整个词）此刻的光晕强度 0..1。 */
    fun glow(t: Double, index: Int): Float {
        if (t < tActive) return 0f
        val passedFade = if (t >= tPassed && tPassed > tActive) {
            1f - easeOutCubic(tween(t - tPassed, when (hints.reveal) { FxReveal.INSTANT -> 0.12; FxReveal.FAST -> 0.22; FxReveal.NORMAL -> 0.9 }))
        } else 1f
        if (passedFade <= 0f) return 0f
        val e = t - tActive
        val ramp: Float = when {
            hints.reveal == FxReveal.INSTANT -> keyframes3(e, min(duration, 0.12), 0.35, 0f, 1f, 0f)
            hints.reveal == FxReveal.FAST -> keyframes3(e, min(max(duration, 0.12), 0.2), 0.4, 0f, 1f, 0f)
            graphemes.size > 1 -> {
                val g = graphemes[index.coerceIn(0, graphemes.lastIndex)]
                val charDuration = max(g.end - g.start, 0.001)
                val delay = max(0.0, g.start - word.start)
                keyframes3(e - delay, charDuration * 6, 0.3, 0f, 1f, 0f)
            }
            else -> keyframes3(e, if (duration > 0) duration else 0.1, 0.9, 0f, 1f, 1f)
        }
        // 唱过时从当时的亮度往下淡。
        return if (t >= tPassed && tPassed > tActive) glow(tPassed - 1e-6, index).coerceAtLeast(0f) * passedFade else ramp
    }

    /** 三个关键帧 [a, b, c]，b 落在 mid（0..1）处，两段都是 easeInOut。 */
    private fun keyframes3(e: Double, duration: Double, mid: Double, a: Float, b: Float, c: Float): Float {
        if (e <= 0) return a
        if (duration <= 0) return c
        val u = e / duration
        return when {
            u >= 1 -> c
            u < mid -> lerp(a, b, easeInOut((u / mid).toFloat()))
            else -> lerp(b, c, easeInOut(((u - mid) / (1 - mid)).toFloat()))
        }
    }

    val activeStart: Double get() = tActive
}

/** 光晕半径（CSS text-shadow 的两层），像素。 */
internal fun glowRadii(reveal: FxReveal, density: Float): Pair<Float, Float> = when (reveal) {
    FxReveal.INSTANT -> 14f to 24f
    FxReveal.FAST -> 18f to 32f
    FxReveal.NORMAL -> 20f to 40f
}.let { (a, b) -> a * density to b * density }

/**
 * 画一个词：pose 已求好；(cx, baseline) 是排版框的中心线位置（文字基线）。
 * 光晕层按字素分别画（逐字扫过的光），正文层带模糊与颜色。
 */
internal fun drawGlowWord(
    canvas: Canvas,
    anim: GlowWordAnimator,
    pose: GlowWordPose,
    t: Double,
    text: String,
    boxCx: Float,
    boxCy: Float,
    paint: Paint,
    glowColor: Int,
    reveal: FxReveal,
    density: Float,
    alpha: Float,
    chorusRipple: Boolean,
    ripplePaint: Paint,
    rippleSeed: Float,
) {
    val a = pose.opacity * alpha
    if (a <= 0.003f) return
    val width = paint.measureText(text)
    val fm = paint.fontMetrics
    val baselineOffset = -(fm.ascent + fm.descent) / 2f
    canvas.save()
    canvas.translate(boxCx + pose.x, boxCy + pose.y)
    if (pose.rotate != 0f) canvas.rotate(pose.rotate)
    canvas.scale(pose.scale, pose.scale)
    val left = -width / 2f
    // 光晕
    val (inner, outer) = glowRadii(reveal, density)
    val strength = glowStrength(glowColor)
    if (strength > 0.01f) {
        if (anim.graphemes.size > 1) {
            var x = left
            for ((i, g) in anim.graphemes.withIndex()) {
                val gw = paint.measureText(g.text)
                val k = anim.glow(t, i)
                if (k > 0.01f) drawTextGlow(canvas, g.text, x, baselineOffset, paint, glowColor, inner, outer, k * a * strength)
                x += gw
            }
        } else {
            val k = anim.glow(t, 0)
            if (k > 0.01f) drawTextGlow(canvas, text, left, baselineOffset, paint, glowColor, inner, outer, k * a * strength)
        }
    }
    // 正文
    paint.color = mulAlpha(pose.color, a)
    drawBlurredText(canvas, text, left, baselineOffset, paint, pose.blur)
    // 合唱涟漪：演唱开始的半秒里，一个圆圈从字中心扩散开。
    if (chorusRipple) {
        val e = t - anim.activeStart
        if (e in 0.0..0.5) {
            val k = easeOutCubic((e / 0.5).toFloat())
            val size = paint.textSize * GLOW_LINE_HEIGHT * 1.5f
            val scale = lerp(0.2f, 1.5f + rippleSeed * 2f, k)
            ripplePaint.color = withAlpha(glowColor, 0.8f * (1f - k) * alpha)
            ripplePaint.strokeWidth = density / max(0.2f, pose.scale)
            canvas.drawCircle(0f, 0f, size / 2f * scale / max(0.2f, pose.scale), ripplePaint)
        }
    }
    canvas.restore()
}

/** 词画出来伸出排版框的半宽 / 半高（getGlowWordReach）：激活的放大和唱过时的慢转都算上。 */
internal fun glowWordReach(width: Float, fontSize: Float, scale: Float, rotate: Float, passedRotate: Float): Pair<Float, Float> {
    fun at(s: Float, deg: Float): Pair<Float, Float> {
        val r = degToRad(deg)
        val c = abs(cos(r))
        val sn = abs(sin(r))
        return (s * (width * c + fontSize * sn)) / 2f to (s * (fontSize * c + width * sn)) / 2f
    }
    var (hw, hh) = at(scale * GLOW_ACTIVE_SCALE, rotate)
    for (step in 0..8) {
        val (w, h) = at(scale, rotate + passedRotate * step / 8f)
        hw = max(hw, w); hh = max(hh, h)
    }
    return hw to hh
}

// ---------------------------------------------------------------------------------------------
// 整行容器（getGlowWordLineContainerMotion）与呼吸浮动：流光、云阶共用。

internal class LineMotion(var alpha: Float = 1f, var scale: Float = 1f, var blur: Float = 0f)

/** 入场：normal 淡入 + 从 0.9 弹到 1 + 去模糊；fast 0.16 秒；none 直接出现。 */
internal fun glowLineEnter(line: FxLine, t: Double, css: Float, out: LineMotion): LineMotion {
    val e = t - line.start
    when (line.hints.transition) {
        FxTransition.NONE -> { out.alpha = 1f; out.scale = 1f; out.blur = 0f }
        FxTransition.FAST -> {
            val k = easeOutCubic(tween(e, 0.16))
            out.alpha = lerp(0.35f, 1f, k); out.scale = lerp(0.96f, 1f, k); out.blur = 4f * css * (1 - k)
        }
        FxTransition.NORMAL -> {
            out.alpha = tween(e, 0.3)
            out.scale = lerp(0.9f, 1f, springStep(e, 500.0, 25.0))
            out.blur = 10f * css * (1 - easeOutCubic(tween(e, 0.3)))
        }
    }
    return out
}

/** 离场：放大、变糊、淡出；e 是离场开始后过了多久。播完了返回 false。 */
internal fun glowLineExit(line: FxLine, e: Double, css: Float, out: LineMotion): Boolean {
    val dur: Double
    val scale: Float
    val blur: Float
    when (line.hints.transition) {
        FxTransition.NONE -> { dur = 0.12; scale = 1.02f; blur = 6f }
        FxTransition.FAST -> { dur = 0.16; scale = 1.04f; blur = 10f }
        FxTransition.NORMAL -> { dur = 0.3; scale = 1.1f; blur = 20f }
    }
    if (e >= dur) return false
    val k = easeOutCubic(tween(e, dur))
    out.alpha = 1f - k; out.scale = lerp(1f, scale, k); out.blur = blur * css * k
    return true
}

/** 这一行什么时候离开（下一行开始或它的渲染结束，取先到的）。 */
internal fun glowExitTime(lines: List<FxLine>, line: FxLine): Double {
    val next = lines.getOrNull(line.index + 1)
    return if (next != null) min(line.renderEnd, next.start).coerceAtLeast(line.end) else line.renderEnd
}

/** 整块歌词的呼吸：y [0, -d, 0, .45d, 0]，缩放 [1, 1+.01m, 1, 1-.005m, 1]，每段 easeInOut。返回 (dy, scale)。 */
internal fun glowBreathing(intensity: FxIntensity, multiplier: Float, wallTime: Double, css: Float): Pair<Float, Float> {
    if (multiplier <= 0f) return 0f to 1f
    val (dist, dur) = when (intensity) { FxIntensity.CALM -> 10f to 8.5; FxIntensity.NORMAL -> 14f to 7.0; FxIntensity.CHAOTIC -> 18f to 5.8 }
    val d = dist * multiplier * css
    val u = ((wallTime % dur) / dur * 4).toFloat()
    val seg = u.toInt().coerceIn(0, 3)
    val k = easeInOut(u - seg)
    val ys = floatArrayOf(0f, -d, 0f, d * 0.45f, 0f)
    val ss = floatArrayOf(1f, 1 + 0.01f * multiplier, 1f, 1 - 0.005f * multiplier, 1f)
    return lerp(ys[seg], ys[seg + 1], k) to lerp(ss[seg], ss[seg + 1], k)
}
