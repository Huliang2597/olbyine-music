// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 流光（classic/Visualizer.tsx）：单行大字居中，逐字旋转点亮，整行随呼吸轻浮。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private fun pct(v: Float) = "${(v * 100).toInt()}%"

internal val ClassicStyle = FxStyle(
    id = "classic",
    label = "流光",
    description = "单行大字居中，逐字旋转点亮，整行随呼吸轻浮",
    order = 10,
    previewSeed = "classic-preview",
    glyph = FxGlyphs.CLASSIC,
    settings = listOf(
        FxSettingGroup("流光参数", listOf(
            FxSetting.Toggle("enableWordRotation", "逐字旋转", true),
            FxSetting.Slider("breathingFloatMultiplier", "呼吸浮动范围", 1f, 0f, 2f, 0.05f, ::pct),
            FxSetting.Choice("layout", "排版模式", "adaptive", listOf("adaptive" to "自适应", "legacy" to "旧版")),
            FxSetting.Slider("wordSpacing", "单词间距", 0.7f, 0f, 2f, 0.05f, ::pct),
            FxSetting.Toggle("avoidOverlap", "防止文字重叠", false, hint = "按字放大、旋转后的大小留出间距"),
        )),
    ),
    quickControls = listOf("enableWordRotation", "avoidOverlap"),
    create = ::ClassicRenderer,
)

/** 和上游一样的确定性随机：sin(seed + offset) 的小数部分。 */
internal fun sinRandom(seed: Double, offset: Double): Float {
    val x = sin(seed + offset) * 10000.0
    return (x - floor(x)).toFloat()
}

private class ClassicWord(
    val word: FxWord,
    val anim: GlowWordAnimator,
    val boxCx: Float,
    val boxCy: Float,
    val glowColor: Int,
    val rippleSeed: Float,
)

private class ClassicLayout(val line: FxLine, val words: List<ClassicWord>, val fontSize: Float)

private class ClassicRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val tuning = env.tuning
    private val rotation = tuning.bool("enableWordRotation")
    private val breathing = tuning.float("breathingFloatMultiplier").coerceIn(0f, 2f)
    private val legacy = tuning.string("layout") == "legacy"
    private val spacing = tuning.float("wordSpacing").coerceIn(0f, 2f)
    private val avoidOverlap = tuning.bool("avoidOverlap") && !legacy
    private val chaotic = theme.intensity == FxIntensity.CHAOTIC
    private val calm = theme.intensity == FxIntensity.CALM
    private val css = env.density // 上游的 1 CSS px
    private val paint = fxTextPaint(theme, 10f)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pose = GlowWordPose()
    private val layouts = HashMap<Int, ClassicLayout>()

    override val animatesWhenPaused: Boolean get() = breathing > 0f && !env.reduceMotion

    private fun mainFontSize(scale: Float) = clampVw(env, 36f, 6f, 72f, env.fontScale * scale)

    private fun layout(line: FxLine): ClassicLayout = layouts.getOrPut(line.index) {
        if (layouts.size > 6) layouts.keys.filter { abs(it - line.index) > 2 }.forEach { layouts.remove(it) }
        var fit = 1f
        var result = buildLayout(line, fit)
        if (avoidOverlap) {
            val (_, h) = result
            val avail = env.safe.height() * 0.7f - 64f * css
            if (h > avail && h > 0f) {
                fit = max(0.5f, avail / h * 0.98f)
                result = buildLayout(line, fit)
            }
        }
        result.first
    }

    private fun abs(v: Int) = if (v < 0) -v else v

    /** 排一行：先给每个词定姿态和右边距，再按 flex-wrap 折行、按 justify 摆开、整块垂直居中。返回布局和总高。 */
    private fun buildLayout(line: FxLine, fit: Float): Pair<ClassicLayout, Float> {
        val words = if (legacy) line.words.filter { it.text.isNotBlank() }.map { FxWord(it.text.trim(), it.start, it.end) } else glowDisplayWords(line)
        val fontSize = mainFontSize(fit)
        paint.textSize = fontSize
        val seed = line.start
        val interlude = line.text.trim() == "......"
        val justifyOptions = if (calm) listOf("center") else listOf("start", "center", "end", "around", "between")
        val justify = if (interlude) "center" else justifyOptions[floor(seed % justifyOptions.size).toInt().coerceIn(0, justifyOptions.lastIndex)]
        val widths = words.map { paint.measureText(it.text) }
        val baseSpread = (if (chaotic) 60f else if (calm) 0f else 20f) * css
        val baseRotate = if (chaotic) 30f else if (calm) 0f else 5f
        val rtl = isRtl(line.text)

        class Placement(val width: Float, val scale: Float, val rotate: Float, val passedRotate: Float, val ox: Float, val oy: Float)
        fun placementOf(i: Int): Placement {
            val r = { o: Int -> sinRandom(seed + i, o.toDouble()) }
            return Placement(
                widths.getOrElse(i) { 0f },
                if (chaotic) 0.8f + r(4) * 0.6f else 1.1f + r(4) * 0.2f,
                if (rotation) (r(3) - 0.5f) * baseRotate * 2 else 0f,
                if (rotation) (r(8) - 0.5f) * 45f else 0f,
                (r(1) - 0.5f) * baseSpread * 2,
                (r(2) - 0.5f) * baseSpread * 2,
            )
        }

        var reachTop = 0f
        var reachBottom = 0f
        val configs = ArrayList<GlowWordConfig>(words.size)
        val margins = FloatArray(words.size)
        for (i in words.indices) {
            val r = { o: Int -> sinRandom(seed + i, o.toDouble()) }
            if (interlude) {
                configs += GlowWordConfig(0f, (r(2) - 0.5f) * 15f * css, 0f, 1.5f, 0f)
                margins[i] = 48f * css
                continue
            }
            val p = placementOf(i)
            var margin = if (chaotic) r(5) * 1.5f * 16f * css else 0.8f * 16f * css
            if (!legacy) {
                val sI = p.scale * GLOW_ACTIVE_SCALE
                var wNext = 0f
                var sNext = 1f
                var xNext = 0f
                if (i + 1 < words.size) {
                    val n = placementOf(i + 1)
                    sNext = n.scale * GLOW_ACTIVE_SCALE; xNext = n.ox; wNext = n.width
                }
                val gap = 0.05f * fontSize
                val diff = if (rtl) xNext - p.ox else p.ox - xNext
                val calculated = (p.width * (sI - 1) / 2 + wNext * (sNext - 1) / 2 + diff + gap) * spacing
                val minMargin = (if (chaotic) 0.08f else 0.12f) * fontSize * spacing
                margin = max(minMargin, calculated)
                if (avoidOverlap) {
                    if (i + 1 < words.size) {
                        val n = placementOf(i + 1)
                        val (hw1, _) = glowWordReach(p.width, fontSize, p.scale, p.rotate, p.passedRotate)
                        val (hw2, _) = glowWordReach(n.width, fontSize, n.scale, n.rotate, n.passedRotate)
                        val toward = if (rtl) n.ox - p.ox else p.ox - n.ox
                        margin = max(margin, (hw1 - p.width / 2) + (hw2 - n.width / 2) + toward + gap)
                    }
                    val (_, hh) = glowWordReach(p.width, fontSize, p.scale, p.rotate, p.passedRotate)
                    val over = hh - fontSize * GLOW_LINE_HEIGHT / 2
                    reachTop = max(reachTop, max(0f, over - p.oy))
                    reachBottom = max(reachBottom, max(0f, over + p.oy))
                }
            }
            margins[i] = margin
            configs += GlowWordConfig(p.ox, p.oy, p.rotate, p.scale, p.passedRotate)
        }

        // flex-wrap 折行
        val maxW = min(1152f * css, env.safe.width() - 64f * css).coerceAtLeast(fontSize * 2)
        val rows = ArrayList<MutableList<Int>>()
        var cur = ArrayList<Int>()
        var used = 0f
        for (i in words.indices) {
            val outer = widths[i] + margins[i]
            if (cur.isNotEmpty() && used + widths[i] > maxW) { rows += cur; cur = ArrayList(); used = 0f }
            cur += i
            used += outer
        }
        if (cur.isNotEmpty()) rows += cur
        val lineH = fontSize * GLOW_LINE_HEIGHT
        val rowGap = if (avoidOverlap) reachTop + reachBottom else 0f
        val blockH = rows.size * lineH + max(0, rows.size - 1) * rowGap + (if (avoidOverlap) reachTop + reachBottom else 0f)
        val areaLeft = env.safe.centerX() - maxW / 2
        val cy0 = env.safe.centerY() - blockH / 2 + (if (avoidOverlap) reachTop else 0f) + lineH / 2
        val out = ArrayList<ClassicWord>(words.size)
        rows.forEachIndexed { ri, row ->
            val total = row.sumOf { (widths[it] + margins[it]).toDouble() }.toFloat()
            val free = max(0f, maxW - total)
            val n = row.size
            var x = when (justify) {
                "center" -> free / 2
                "end" -> free
                "around" -> free / n / 2
                else -> 0f
            }
            val between = when (justify) { "between" -> if (n > 1) free / (n - 1) else 0f; "around" -> free / n; else -> 0f }
            val cy = cy0 + ri * (lineH + rowGap)
            for (i in row) {
                val boxCx = if (rtl) areaLeft + maxW - (x + widths[i] / 2) else areaLeft + x + widths[i] / 2
                // 合唱时强调色按关键词着色
                val active = resolveWordColor(words[i].text, theme.wordColors, theme.accent)
                val c = configs[i]
                val cfg = if (rtl) GlowWordConfig(c.x, c.y, c.rotate, c.scale, c.passedRotate) else c
                out += ClassicWord(
                    words[i],
                    GlowWordAnimator(words[i], line.hints, cfg, theme.primary, active, chaotic, rotation, css),
                    boxCx, cy, active, fxNoise(line.index, i, "ripple"),
                )
                x += widths[i] + margins[i] + between
            }
        }
        return ClassicLayout(line, out, fontSize) to blockH
    }

    /** 整行容器的入场 / 离场：返回 (不透明度, 缩放, 模糊像素)。 */
    private fun lineEnter(line: FxLine, t: Double): Triple<Float, Float, Float> {
        val e = t - line.start
        return when (line.hints.transition) {
            FxTransition.NONE -> Triple(1f, 1f, 0f)
            FxTransition.FAST -> {
                val k = easeOutCubic(tween(e, 0.16))
                Triple(lerp(0.35f, 1f, k), lerp(0.96f, 1f, k), 4f * css * (1 - k))
            }
            FxTransition.NORMAL -> Triple(tween(e, 0.3), lerp(0.9f, 1f, springStep(e, 500.0, 25.0)), 10f * css * (1 - easeOutCubic(tween(e, 0.3))))
        }
    }

    private fun lineExit(line: FxLine, e: Double): Triple<Float, Float, Float>? {
        val (dur, scale, blur) = when (line.hints.transition) {
            FxTransition.NONE -> Triple(0.12, 1.02f, 6f)
            FxTransition.FAST -> Triple(0.16, 1.04f, 10f)
            FxTransition.NORMAL -> Triple(0.3, 1.1f, 20f)
        }
        if (e >= dur) return null
        val k = easeOutCubic(tween(e, dur))
        return Triple(1f - k, lerp(1f, scale, k), blur * css * k)
    }

    /** 这一行什么时候离开（下一行开始或它的渲染结束，取先到的）。 */
    private fun exitTime(line: FxLine): Double {
        val next = env.lines.getOrNull(line.index + 1)
        return if (next != null) min(line.renderEnd, next.start).coerceAtLeast(line.end) else line.renderEnd
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val t = frame.time
        canvas.save()
        // 整行呼吸：y [0, -d, 0, .45d, 0]，缩放 [1, 1+.01m, 1, 1-.005m, 1]。
        if (breathing > 0f && !env.reduceMotion) {
            val (dist, dur) = when (theme.intensity) { FxIntensity.CALM -> 10f to 8.5; FxIntensity.NORMAL -> 14f to 7.0; FxIntensity.CHAOTIC -> 18f to 5.8 }
            val d = dist * breathing * css
            val u = ((frame.wallTime % dur) / dur * 4).toFloat()
            val seg = u.toInt().coerceIn(0, 3)
            val k = easeInOut(u - seg)
            val ys = floatArrayOf(0f, -d, 0f, d * 0.45f, 0f)
            val ss = floatArrayOf(1f, 1 + 0.01f * breathing, 1f, 1 - 0.005f * breathing, 1f)
            canvas.translate(0f, lerp(ys[seg], ys[seg + 1], k))
            val s = lerp(ss[seg], ss[seg + 1], k)
            canvas.scale(s, s, env.width / 2f, env.safe.centerY())
        }
        // 正在离场的行（最多前两行）
        val current = env.lines.getOrNull(frame.lineIndex)
        val last = current?.index ?: env.lines.indexOfLast { it.start <= t }
        for (i in max(0, last - 2)..last) {
            val line = env.lines.getOrNull(i) ?: continue
            if (line === current) continue
            val exitAt = exitTime(line)
            if (t < exitAt) continue
            val ex = lineExit(line, t - exitAt) ?: continue
            drawLine(canvas, layout(line), t, ex.first, ex.second, ex.third)
        }
        if (current != null) {
            val (a, s, b) = lineEnter(current, t)
            drawLine(canvas, layout(current), t, a, s, b)
        }
        canvas.restore()
    }

    private fun drawLine(canvas: Canvas, layout: ClassicLayout, t: Double, alpha: Float, scale: Float, blur: Float) {
        if (alpha <= 0.003f) return
        paint.textSize = layout.fontSize
        canvas.save()
        if (scale != 1f) canvas.scale(scale, scale, env.safe.centerX(), env.safe.centerY())
        for (w in layout.words) {
            w.anim.pose(t, pose)
            if (blur > 0f) pose.blur = sqrt(pose.blur * pose.blur + blur * blur)
            drawGlowWord(
                canvas, w.anim, pose, t, w.word.text, w.boxCx, w.boxCy, paint, w.glowColor,
                layout.line.hints.reveal, css, alpha, layout.line.isChorus, ripplePaint, w.rippleSeed,
            )
        }
        canvas.restore()
    }

    override fun release() { layouts.clear() }
}
