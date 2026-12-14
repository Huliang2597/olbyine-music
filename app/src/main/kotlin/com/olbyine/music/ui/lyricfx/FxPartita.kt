// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 云阶（partita/）：一行切成几块，逐块错落着往下排，像一级级云中阶梯；每块有一条点亮的引导线。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal val PartitaStyle = FxStyle(
    id = "partita",
    label = "云阶",
    description = "歌词沿引导线逐块错落下行，像一级级云中阶梯",
    order = 40,
    previewSeed = "partita-preview",
    glyph = FxGlyphs.PARTITA,
    settings = listOf(
        FxSettingGroup("云阶参数", listOf(
            FxSetting.Toggle("showGuideLines", "引导线", true),
            FxSetting.Toggle("useSemanticLayout", "语义排列", true, hint = "按词切块，不把一个词拆到两级台阶上"),
            FxSetting.Slider("staggerMin", "错位最小值", 20f, 0f, 180f, 1f),
            FxSetting.Slider("staggerMax", "错位最大值", 100f, 0f, 180f, 1f),
            FxSetting.Toggle("avoidOverlap", "防止文字重叠", false, hint = "按字放大、旋转后的大小留出间距"),
        )),
    ),
    quickControls = listOf("showGuideLines", "useSemanticLayout"),
    create = ::PartitaRenderer,
)

private class PartitaWord(val word: FxWord, val anim: GlowWordAnimator, val dx: Float, val color: Int, val rippleSeed: Float)

private class PartitaChunk(
    val words: List<PartitaWord>,
    val start: Double,
    val activeEnd: Double,
    val lookahead: Double,
    val x: Float,
    val y: Float,
    val rotate: Float,
    val scale: Float,
    val cx: Float,
    val cy: Float,
    val width: Float,
    val guideLeft: Boolean,
    val color: Int,
)

private class PartitaLayout(val line: FxLine, val chunks: List<PartitaChunk>, val fontSize: Float)

private class PartitaRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val t0 = env.tuning
    private val guides = t0.bool("showGuideLines")
    private val semantic = t0.bool("useSemanticLayout")
    private val staggerMin = min(t0.float("staggerMin"), t0.float("staggerMax")).coerceIn(0f, 180f)
    private val staggerMax = max(t0.float("staggerMin"), t0.float("staggerMax")).coerceIn(0f, 180f)
    private val avoidOverlap = t0.bool("avoidOverlap")
    private val chaotic = theme.intensity == FxIntensity.CHAOTIC
    private val calm = theme.intensity == FxIntensity.CALM
    private val css = env.density
    private val paint = fxTextPaint(theme, 10f)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pose = GlowWordPose()
    private val motion = LineMotion()
    private val layouts = HashMap<Int, PartitaLayout>()

    override val animatesWhenPaused: Boolean get() = !env.reduceMotion

    private fun layout(line: FxLine): PartitaLayout = layouts.getOrPut(line.index) {
        if (layouts.size > 6) layouts.keys.filter { it < line.index - 2 || it > line.index + 2 }.forEach { layouts.remove(it) }
        var l = build(line, 1f)
        if (avoidOverlap) {
            val h = l.second
            val avail = env.safe.height() * 0.7f - 64f * css
            if (h > avail) l = build(line, max(0.5f, avail / h * 0.98f))
        }
        l.first
    }

    private fun build(line: FxLine, fit: Float): Pair<PartitaLayout, Float> {
        val units = fxLayoutUnits(line, semantic)
        val totalGraphemes = max(max(splitGraphemes(line.text.replace(Regex("\\s+"), "")).size, line.words.size), 1)
        val density = (if (totalGraphemes > 40) 0.8f else 1f) * fit
        val fontSize = clampVw(env, 40f * density, 5.5f, 72f * density, env.fontScale)
        paint.textSize = fontSize
        val heightCss = env.safe.height() / css
        val targetRows = max(1, floor(heightCss * 0.65 / 100).toInt())
        val rowCount = min(units.size, targetRows)
        var seed = line.start
        val random = { val x = sin(seed++) * 10000; (x - floor(x)).toFloat() }
        // 每块的长度故意不均匀。
        val chunks = ArrayList<List<List<FxWord>>>()
        var remainingUnits = units.size
        var remainingChunks = rowCount
        var at = 0
        for (c in 0 until rowCount) {
            val last = c == rowCount - 1
            val avg = remainingUnits.toFloat() / remainingChunks
            var len = if (last) remainingUnits else {
                val mx = ceil(avg * 1.5f).toInt()
                max(1, min(mx, (avg + (random() - 0.5f) * avg).roundToInt()))
            }
            len = max(1, min(len, remainingUnits - (remainingChunks - 1)))
            chunks += units.subList(at, at + len)
            at += len; remainingUnits -= len; remainingChunks--
        }
        val baseSpread = (if (chaotic) 15f else if (calm) 0f else 6f) * css
        val baseRotate = if (chaotic) 8f else if (calm) 0f else 3f
        val wordMargin = 0.8f * 16f * css
        val lineH = fontSize * GLOW_LINE_HEIGHT
        val padV = 0.2f * 16f * css
        val chunkMargin = (if (chaotic) 0.4f else 0.6f) * 16f * css
        val extraBottom = if (avoidOverlap) fontSize * 0.35f else 0f

        class Row(val words: List<FxWord>, val widths: List<Float>, val margins: List<Float>, val width: Float, val cfg: FloatArray)
        val rows = ArrayList<Row>()
        chunks.forEachIndexed { rowIndex, unitList ->
            val chunkWords = unitList.flatten()
            if (chunkWords.isEmpty()) return@forEachIndexed
            val display = glowDisplayWords(FxLine(-1, chunkWords.joinToString("") { it.text }, chunkWords.first().start, chunkWords.last().end, chunkWords))
            val graphemeCount = if (chaotic) splitGraphemes(chunkWords.joinToString("") { it.text.trim() }.replace(Regex("\\s+"), "")).size else 0
            val rowBias = rowIndex - (rowCount - 1) / 2f
            val left = rowIndex % 2 == 0
            val stagger = staggerMin + random() * max(staggerMax - staggerMin, 0f)
            val sx = (if (left) -stagger else stagger) * css
            val sScale = if (calm) 1f else 0.8f + random() * 0.9f
            val scale = (if (chaotic) 1 + min(graphemeCount * 0.01f, 0.05f) else 1f) * sScale
            val widths = display.map { paint.measureText(it.text) }
            val margins = display.indices.map { i ->
                if (!avoidOverlap || i == display.lastIndex) wordMargin
                else {
                    val (hw1, _) = glowWordReach(widths[i], fontSize, scale, baseRotate, 20f)
                    val (hw2, _) = glowWordReach(widths[i + 1], fontSize, scale, baseRotate, 20f)
                    max(wordMargin, (hw1 - widths[i] / 2) + (hw2 - widths[i + 1] / 2) + baseSpread * 2 + 0.05f * fontSize)
                }
            }
            val w = widths.sum() + margins.sum() + 2 * 0.5f * 16f * css
            rows += Row(display, widths, margins, w, floatArrayOf(sx, if (calm) 0f else rowBias * 2.5f * css, if (chaotic) (if (left) -3f else 3f) else 0f, scale, if (left) 1f else 0f))
        }
        val rowH = lineH + padV * 2
        val totalH = rows.size * (rowH + chunkMargin + extraBottom) - chunkMargin
        var y = env.safe.centerY() - totalH / 2
        val cx = env.safe.centerX()
        val out = ArrayList<PartitaChunk>()
        val hints = line.hints
        for (row in rows) {
            val cy = y + rowH / 2
            var x = -row.width / 2 + 0.5f * 16f * css
            val rtl = isRtl(row.words.joinToString(" ") { it.text })
            val pw = row.words.mapIndexed { i, w ->
                val wordSeed = row.words[0].start + i * 7.13
                val r = { o: Int -> sinRandom(wordSeed, o.toDouble()) }
                val cfg = GlowWordConfig(
                    (r(1) - 0.5f) * baseSpread * 2, (r(2) - 0.5f) * baseSpread * 2,
                    (r(3) - 0.5f) * baseRotate * 2, row.cfg[3], (r(8) - 0.5f) * 20f,
                )
                val color = resolveWordColor(w.text, theme.wordColors, theme.accent)
                val dx = x + row.widths[i] / 2
                x += row.widths[i] + row.margins[i]
                PartitaWord(w, GlowWordAnimator(w, hints, cfg, theme.primary, color, chaotic, true, css), if (rtl) -dx else dx, color, fxNoise(line.index, i, row.words[0].start))
            }
            val first = row.words.first()
            val last = row.words.last()
            out += PartitaChunk(
                pw, first.start, hints.activeEnd(last), hints.lookahead,
                row.cfg[0], row.cfg[1], row.cfg[2], 1f, cx, cy, row.width, row.cfg[4] > 0.5f,
                resolveWordColor(row.words.joinToString(" ") { it.text }, theme.wordColors, theme.accent),
            )
            y += rowH + chunkMargin + extraBottom
        }
        return PartitaLayout(line, out, fontSize) to totalH
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val t = frame.time
        canvas.save()
        if (!env.reduceMotion) {
            val (dy, s) = glowBreathing(theme.intensity, 1f, frame.wallTime, css)
            canvas.translate(0f, dy)
            canvas.scale(s, s, env.width / 2f, env.safe.centerY())
        }
        val current = env.lines.getOrNull(frame.lineIndex)
        val last = current?.index ?: env.lines.indexOfLast { it.start <= t }
        for (i in max(0, last - 2)..last) {
            val line = env.lines.getOrNull(i) ?: continue
            if (line === current) continue
            val exitAt = glowExitTime(env.lines, line)
            if (t < exitAt || !glowLineExit(line, t - exitAt, css, motion)) continue
            drawLine(canvas, layout(line), t, motion)
        }
        if (current != null) drawLine(canvas, layout(current), t, glowLineEnter(current, t, css, motion))
        canvas.restore()
    }

    private fun drawLine(canvas: Canvas, layout: PartitaLayout, t: Double, m: LineMotion) {
        if (m.alpha <= 0.003f) return
        paint.textSize = layout.fontSize
        canvas.save()
        if (m.scale != 1f) canvas.scale(m.scale, m.scale, env.safe.centerX(), env.safe.centerY())
        for (c in layout.chunks) drawChunk(canvas, layout, c, t, m)
        canvas.restore()
    }

    private fun drawChunk(canvas: Canvas, layout: PartitaLayout, c: PartitaChunk, t: Double, m: LineMotion) {
        // 块的三态：等待（透明、0.85、往引导线一侧偏 40）→ 演唱（弹簧到位）→ 唱过（保持）。
        val tA = c.start - c.lookahead
        val e = t - tA
        val (alpha, scale, offX) = if (e < 0) Triple(0f, 0.85f, if (c.guideLeft) -40f * css else 40f * css) else {
            val p = springStep(e, 200.0, 20.0)
            Triple(tween(e, 0.1), lerp(0.85f, 1f, p), lerp(if (c.guideLeft) -40f * css else 40f * css, 0f, p))
        }
        val state = when { t < tA -> 0; t <= c.activeEnd -> 1; else -> 2 }
        val a = alpha * m.alpha
        canvas.save()
        canvas.translate(c.cx + c.x + offX, c.cy + c.y)
        if (c.rotate != 0f) canvas.rotate(c.rotate)
        canvas.scale(scale, scale)
        if (guides) drawGuides(canvas, c, t, state, m.alpha, layout.fontSize)
        for (w in c.words) {
            w.anim.pose(t, pose)
            if (m.blur > 0f) pose.blur = sqrt(pose.blur * pose.blur + m.blur * m.blur)
            drawGlowWord(canvas, w.anim, pose, t, w.word.text, w.dx, 0f, paint, w.color, layout.line.hints.reveal, css, a, layout.line.isChorus, ripplePaint, w.rippleSeed)
        }
        canvas.restore()
    }

    /** 引导线：一条竖线从块底往上长，一条横线从块的一侧往另一侧铺开；演唱时是强调色带光，唱过变淡。 */
    private fun drawGuides(canvas: Canvas, c: PartitaChunk, t: Double, state: Int, alpha: Float, fontSize: Float) {
        val since = when (state) { 0 -> return; 1 -> t - (c.start - c.lookahead); else -> t - c.activeEnd + 0.4 }
        val k = easeOutCubic(tween(since, 0.4))
        val color = when (state) { 1 -> c.color; else -> 0x38ffffff }
        val bottom = fontSize * GLOW_LINE_HEIGHT / 2 + 0.2f * 16f * css
        val w = c.width
        val px = css
        guidePaint.color = mulAlpha(color or 0, k * alpha)
        if (state == 1) guidePaint.setShadowLayer(10f * css, 0f, 0f, withAlpha(c.color, 0.27f * alpha * k)) else guidePaint.clearShadowLayer()
        if (c.guideLeft) {
            val x = -w / 2 - 8f * px
            canvas.drawRect(x, bottom + 16f * px - 32f * px * k, x + px, bottom + 16f * px, guidePaint)
            val hx = -w / 2 - 16f * px
            canvas.drawRect(hx, bottom + 8f * px - px, hx + (w + 36f * px) * k, bottom + 8f * px, guidePaint)
        } else {
            val x = w / 2 + 8f * px
            canvas.drawRect(x - px, bottom + 16f * px - 32f * px * k, x, bottom + 16f * px, guidePaint)
            val hx = w / 2 + 16f * px
            canvas.drawRect(hx - (w + 36f * px) * k, bottom + 8f * px - px, hx, bottom + 8f * px, guidePaint)
        }
        guidePaint.clearShadowLayer()
    }

    override fun release() { layouts.clear() }
}
