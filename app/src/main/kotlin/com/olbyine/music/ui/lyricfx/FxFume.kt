// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 浮名（fume/VisualizerFume.tsx）：整首歌的每一句按种子打乱、像报纸版面一样分栏铺满一张大纸，
// 镜头追着正在唱的那句推过去、逐字「打印」点亮，唱完的句子留在纸上；最后一句唱到一半镜头拉远看全版。
// 世界坐标用 CSS px（和上游一样），画的时候全部换算到屏幕坐标，不用画布矩阵，这样光晕半径不会跟着缩放跑偏。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private fun pctF(v: Float) = "${(v * 100).roundToInt()}%"
private fun timesF(v: Float) = "×${"%.2f".format(v)}"

internal val FumeStyle = FxStyle(
    id = "fume",
    label = "浮名",
    description = "满屏歌词层层堆叠，镜头追着当前句推移，虚实之间浮沉",
    order = 60,
    previewSeed = "fume",
    previewStartOffset = 18.4,
    glyph = FxGlyphs.FUME,
    settings = listOf(
        FxSettingGroup("浮名参数", listOf(
            FxSetting.Toggle("hidePrintSymbols", "隐藏打印方块", false),
            FxSetting.Choice("cameraTrackingMode", "摄影机追焦方式", "smooth", listOf("smooth" to "平滑", "stepped" to "定格")),
            FxSetting.Slider("cameraSpeed", "摄影机移动速度", 1f, .55f, 1.85f, .05f, ::timesF),
            FxSetting.Slider("glowIntensity", "当前句辉光强度", 1f, 0f, 1.8f, .05f, ::timesF),
            FxSetting.Slider("heroScale", "大标题比例", 1f, .82f, 1.32f, .02f, ::timesF),
            FxSetting.Slider("textHoldRatio", "文字停留比例", 1f, 0f, 1f, .05f, ::pctF,
                hint = "小于 100% 时，唱过的句子过一阵会暗下去"),
            FxSetting.Slider("backgroundObjectOpacity", "世界背景物体透明度", .5f, 0f, 1f, .05f, ::pctF),
        )),
    ),
    quickControls = listOf("hidePrintSymbols", "cameraTrackingMode"),
    create = ::FumeRenderer,
)

// ---------------------------------------------------------------------------------------------

private fun fumeSeeded(s: String): Float = ((fxHash(s).toLong() and 0xffffffffL) % 10000L) / 10000f
private fun mixF(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun easeInOutCubic(t: Float): Float = easeInOut(t)
private fun quadBezier(a: Float, b: Float, c: Float, t: Float): Float { val u = 1 - t; return u * u * a + 2 * u * t * b + t * t * c }

private const val CAMERA_SCALE_MIN = .22f
private const val CAMERA_SCALE_MAX = 2.24f
private const val OVERVIEW_SOURCE = -2

private class FumeRange(val word: FxWord, val start: Int, val end: Int)

private class FumeBlock(
    val lineIndex: Int,
    val line: FxLine,
    val hero: Boolean,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val fontPx: Float,
    val lineHeight: Float,
    val graphemes: List<String>,
    /** 每个字素所在的行、行内 x、宽度（CSS px）。 */
    val row: IntArray,
    val gx: FloatArray,
    val gw: FloatArray,
    val rowStart: IntArray,
    val rowEnd: IntArray,
    val rowLeft: FloatArray,
    val rowWidth: FloatArray,
    val ranges: List<FumeRange>,
    val rangeOf: IntArray,
    val cjk: Boolean,
)

/** 一句歌词在 100px 字号下量出来的东西：字号是线性的，其它字号按比例算。 */
private class FumeMeasure(val graphemes: List<String>, val widths100: FloatArray, val total100: Float, val renderable: Int)

private class FumeArticle(
    val width: Float,
    val height: Float,
    val paper: RectF,
    val blocks: List<FumeBlock>,
    val byLine: Map<Int, FumeBlock>,
    val chronological: List<FumeBlock>,
    val lastEnd: Double,
)

private class FumeShape(
    val kind: Int, // 0 环 1 方 2 十字 3 星芒
    val x: Float, val y: Float, val size: Float,
    val rotation: Float, val rotationSpeed: Float, val stroke: Float, val opacity: Float,
    val accent: Boolean, val depth: Float, val band: Int, val gapStart: Float, val gapSize: Float,
) {
    var base: LinearGradient? = null
    var top: LinearGradient? = null
}

private class FumeRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val tu = env.tuning
    private val showStamp = !tu.bool("hidePrintSymbols")
    private val stepped = tu.string("cameraTrackingMode") == "stepped"
    private val cameraSpeed = tu.float("cameraSpeed").coerceIn(.55f, 1.85f)
    private val glowIntensity = tu.float("glowIntensity").coerceIn(0f, 1.8f)
    private val heroScale = tu.float("heroScale").coerceIn(.82f, 1.32f)
    private val holdRatio = tu.float("textHoldRatio").coerceIn(0f, 1f)
    private val objectOpacity = tu.float("backgroundObjectOpacity").coerceIn(0f, 1f)
    private val vw = env.width / css
    private val vh = env.height / css
    private val activeGlowBoost = when (theme.intensity) { FxIntensity.CHAOTIC -> 1.15f; FxIntensity.CALM -> .72f; else -> .92f } * glowIntensity
    private val passedGlowBase = when (theme.intensity) { FxIntensity.CHAOTIC -> .95f; FxIntensity.CALM -> .35f; else -> .62f } * glowIntensity

    private val bodyPaint = fxTextPaint(theme, 100f, 640)
    private val heroPaint = fxTextPaint(theme, 100f, 780)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val rectPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val oval = RectF()

    private val article: FumeArticle? = buildArticle()
    private val overview: Triple<Float, Float, Float>? = article?.let { overviewCamera(it) }
    private val overviewStart: Double = env.lines.lastOrNull { it.text.isNotBlank() }?.let { it.start + max(it.renderEnd - it.start, 0.0) * .5 } ?: Double.POSITIVE_INFINITY
    private val passedFade: Double = run {
        if (holdRatio >= 1f) Double.POSITIVE_INFINITY else {
            val timed = env.lines.filter { it.renderEnd >= it.start }
            if (timed.size <= 1) (8.0 * holdRatio).coerceIn(2.4, 130.0)
            else ((timed.maxOf { it.renderEnd } - timed.minOf { it.start }).coerceAtLeast(0.0) * holdRatio).coerceIn(2.4, 130.0)
        }
    }
    private val shapes: List<FumeShape>
    private val sceneW: Float
    private val sceneH: Float

    // 镜头
    private var camX = 0f; private var camY = 0f; private var camS = 1.18f
    private var velX = 0f; private var velY = 0f; private var velS = 0f
    private var focusX = 0f; private var focusY = 0f; private var focusS = 1.18f
    private var rtSource = -1; private var rtStart = 0.0; private var rtDur = .18
    private var rtFromX = 0f; private var rtFromY = 0f; private var rtFromS = 1f
    private var bridge = 0 // 0 无 1 直接 2 经总览
    private var wpX = 0f; private var wpY = 0f; private var wpS = 1f
    private var lastWall = Double.NaN
    private var lastTime = 0.0

    init {
        val a = article
        camX = (a?.width ?: 0f) / 2; camY = (a?.height ?: 0f) / 2
        focusX = camX; focusY = camY
        val worldW = max(a?.width ?: vw * 1.8f, vw * 1.2f)
        val worldH = max(a?.height ?: vh * 1.8f, vh * 1.2f)
        sceneW = worldW; sceneH = worldH
        shapes = buildShapes(worldW, worldH, a?.paper)
    }

    // -----------------------------------------------------------------------------------------
    // 版面（fumeArticleLayout.ts）

    private fun measure(text: String, hero: Boolean): FumeMeasure {
        val gs = splitGraphemes(text)
        val p = if (hero) heroPaint else bodyPaint
        val w = FloatArray(gs.size) { p.measureText(gs[it]) }
        return FumeMeasure(gs, w, w.sum(), gs.count { it.isNotBlank() })
    }

    private fun naturalHero(line: FxLine, count: Int, index: Int, total: Int): Boolean {
        if (count == 0) return false
        if (line.isChorus && count <= 22) return true
        val shortEnough = count in 4..28
        val centered = abs(index - total / 2f) / max(total, 1)
        val random = fumeSeeded("${line.text}:$index")
        return shortEnough && centered < .72f && ((index + 1) % 6 == 0 || random > .965f)
    }

    private fun fallbackHero(entries: List<Pair<FxLine, Int>>, counts: List<Int>): Int {
        if (entries.isEmpty()) return -1
        if (entries.indices.any { naturalHero(entries[it].first, counts[it], it, entries.size) }) return -1
        var best = -1; var bestScore = Float.NEGATIVE_INFINITY
        entries.forEachIndexed { bi, (line, _) ->
            val c = counts[bi]
            if (c == 0 || c > 36) return@forEachIndexed
            val centerScore = 1 - abs(bi - entries.size / 2f) / max(entries.size, 1)
            val lengthScore = if (c in 6..22) 1f else if (c <= 28) .72f else .36f
            val score = centerScore * .62f + lengthScore * .34f + (if (line.isChorus) .28f else 0f) + fumeSeeded("${line.text}:$bi:fallback-hero") * .04f
            if (score > bestScore) { bestScore = score; best = bi }
        }
        if (best >= 0) return best
        var shortest = -1; var sc = Int.MAX_VALUE
        counts.forEachIndexed { i, c -> if (c in 1 until sc) { sc = c; shortest = i } }
        return shortest
    }

    /** 尽量一行放下的最大字号（chooseSingleLineFontPx 的二分）。返回字号与行数。 */
    private fun fontFor(m: FumeMeasure, hero: Boolean, width: Float, density: Float): Pair<Float, Int> {
        var lo = if (hero) 18f else 10f
        var hi = if (hero) 58f else 30f
        val k = env.fontScale * density * (if (hero) heroScale else 1f)
        var best = -1f
        repeat(8) {
            val cand = (lo + hi) / 2 * k
            if (m.total100 * cand / 100f <= width) { best = cand; lo = (lo + hi) / 2 } else hi = (lo + hi) / 2
        }
        if (best > 0) return best to 1
        val fallback = (if (hero) 18f else 10f) * k
        return fallback to wrapRows(m, fallback, width).second
    }

    /** 折行：返回每个字素的行号和行数（在空格处断，放不下再硬断）。 */
    private fun wrapRows(m: FumeMeasure, fs: Float, width: Float): Pair<IntArray, Int> {
        val n = m.graphemes.size
        val rows = IntArray(n)
        var r = 0; var x = 0f; var lineStart = 0
        var i = 0
        while (i < n) {
            val w = m.widths100[i] * fs / 100f
            val space = m.graphemes[i].isBlank()
            if (x + w > width && i > lineStart && !space) {
                var brk = -1
                for (k in i - 1 downTo lineStart) if (m.graphemes[k].isBlank()) { brk = k; break }
                r++
                if (brk >= lineStart && brk < i - 1) {
                    x = 0f
                    for (k in brk + 1 until i) { rows[k] = r; x += m.widths100[k] * fs / 100f }
                    lineStart = brk + 1
                } else { x = 0f; lineStart = i }
            }
            rows[i] = r; x += w; i++
        }
        return rows to (if (n == 0) 1 else r + 1)
    }

    private class Attempt(val height: Float, val blocks: List<FumeBlock>?, val paper: RectF, val width: Float)

    private fun attempt(
        entries: List<Pair<FxLine, Int>>, measures: Map<Long, FumeMeasure>, counts: List<Int>, forcedHero: Int,
        paperW: Float, columns: Int, gap: Float, density: Float, render: Boolean,
    ): Attempt {
        val hMargin = max(vw * .86f, 280f)
        val vMargin = max(vh * .82f, 220f)
        val colW = (paperW - gap * (columns - 1)) / columns
        val heights = FloatArray(columns) { vMargin }
        var bodyTie = 0; var heroTie = 0
        val blocks = if (render) ArrayList<FumeBlock>() else null
        entries.forEachIndexed { bi, (line, index) ->
            val hero = bi == forcedHero || naturalHero(line, counts[bi], bi, entries.size)
            val span = if (hero) min(columns, if (columns <= 1) 1 else 2) else 1
            val spanW = if (span > 1) colW * span + gap * (span - 1) else paperW
            val blockW = if (hero) { if (span == 1) paperW else if (columns == 2) colW * 1.5f + gap * .5f else spanW } else colW
            val inner = max(blockW, 120f)
            val m = measures[(index.toLong() shl 1) or (if (hero) 1L else 0L)]!!
            val (fs, lineCount) = fontFor(m, hero, inner, density)
            val lh = (fs * (if (hero) 1.02f else 1.06f)).roundToInt().toFloat()
            val blockGap = if (hero) max((lh * .2f).roundToInt(), 6).toFloat() else max((lh * .08f).roundToInt(), 2).toFloat()
            val blockH = lineCount * lh
            var x: Float; var y: Float
            if (hero) {
                if (span == 1) {
                    y = heights.max(); x = hMargin; heights[0] = y + blockH + blockGap
                } else {
                    var bestH = Float.POSITIVE_INFINITY
                    val starts = ArrayList<Int>()
                    for (s in 0..columns - span) {
                        var covered = 0f
                        for (c in s until s + span) covered = max(covered, heights[c])
                        if (covered < bestH) { bestH = covered; starts.clear(); starts += s } else if (covered == bestH) starts += s
                    }
                    val target = if (starts.isNotEmpty()) starts[heroTie % starts.size] else 0
                    heroTie++
                    y = bestH
                    x = hMargin + target * (colW + gap) + max((spanW - blockW) * .5f, 0f)
                    for (c in target until target + span) heights[c] = y + blockH + blockGap
                }
            } else {
                var minH = heights[0]
                val cands = arrayListOf(0)
                for (c in 1 until columns) {
                    if (heights[c] < minH) { minH = heights[c]; cands.clear(); cands += c } else if (heights[c] == minH) cands += c
                }
                val target = cands[bodyTie % cands.size]
                bodyTie++
                x = hMargin + target * (colW + gap)
                y = heights[target]
                heights[target] = y + blockH + blockGap
            }
            if (blocks != null) blocks += buildBlock(line, index, hero, x, y, blockW, inner, fs, lh, m)
        }
        val h = heights.max() + vMargin
        return Attempt(h, blocks, RectF(hMargin, vMargin, hMargin + paperW, max(h - vMargin, vMargin)), paperW + hMargin * 2)
    }

    private fun buildBlock(line: FxLine, index: Int, hero: Boolean, x: Float, y: Float, blockW: Float, inner: Float, fs: Float, lh: Float, m: FumeMeasure): FumeBlock {
        val (rows, count) = wrapRows(m, fs, inner)
        val n = m.graphemes.size
        val gx = FloatArray(n); val gw = FloatArray(n)
        val rowStart = IntArray(count) { Int.MAX_VALUE }; val rowEnd = IntArray(count)
        val rowW = FloatArray(count)
        var cur = -1; var cx = 0f
        for (i in 0 until n) {
            if (rows[i] != cur) { cur = rows[i]; cx = 0f }
            gw[i] = m.widths100[i] * fs / 100f
            gx[i] = cx; cx += gw[i]
            rowStart[cur] = min(rowStart[cur], i); rowEnd[cur] = i + 1
            if (m.graphemes[i].isNotBlank()) rowW[cur] = max(rowW[cur], cx)
        }
        for (r in 0 until count) if (rowStart[r] == Int.MAX_VALUE) { rowStart[r] = 0; rowEnd[r] = 0 }
        val rowLeft = FloatArray(count) { if (hero) max((blockW - rowW[it]) * .08f, 0f) else 0f }
        // 词区间：按字素数依次铺，词后的空格并进这个词（buildWordRangesFromWords）
        val ranges = ArrayList<FumeRange>()
        var cursor = 0
        for (w in line.words) {
            val wc = splitGraphemes(w.text).size
            if (wc == 0) continue
            val s = cursor.coerceIn(0, n)
            var e = (s + wc).coerceIn(s, n)
            while (e < n && m.graphemes[e].isBlank()) e++
            ranges += FumeRange(w, s, e)
            cursor = e
        }
        val rangeOf = IntArray(n) { -1 }
        ranges.forEachIndexed { ri, r -> for (k in r.start until r.end) rangeOf[k] = ri }
        return FumeBlock(index, line, hero, x, y, blockW, count * lh, fs, lh, m.graphemes, rows, gx, gw, rowStart, rowEnd, rowLeft, rowW, ranges, rangeOf, isCjk(line.text))
    }

    private fun buildArticle(): FumeArticle? {
        if (env.lines.isEmpty() || vw <= 0 || vh <= 0) return null
        val paperW = max(vw * 1.95f, vw + 520f).coerceIn(920f, 2400f)
        val maxColumns = when { paperW >= 1120 -> 4; paperW >= 760 -> 3; paperW >= 500 -> 2; else -> 1 }
        val target = max(vh, 240f) * 2.45f
        val measures = HashMap<Long, FumeMeasure>()
        var best: Triple<Int, Float, Float>? = null // columns, gap, density
        var bestScore = Float.POSITIVE_INFINITY
        var bestOrder: List<Pair<FxLine, Int>> = emptyList()
        for (columns in maxColumns downTo 1) {
            val seedKey = "${theme.name}:$columns:${fmtNum(paperW)}"
            val entries = env.lines.mapIndexed { i, l -> l to i }.filter { it.first.text.isNotBlank() }
                .sortedBy { fumeSeeded("$seedKey:${it.second}:${it.first.text}") }
            for ((line, i) in entries) {
                measures.getOrPut(i.toLong() shl 1) { measure(line.text, false) }
                measures.getOrPut((i.toLong() shl 1) or 1L) { measure(line.text, true) }
            }
            val counts = entries.map { measures[it.second.toLong() shl 1]!!.renderable }
            val forced = fallbackHero(entries, counts)
            val gap = (paperW * (if (columns >= 4) .0065f else if (columns == 3) .0085f else .0115f)).roundToInt().toFloat().coerceIn(6f, 14f)
            var lo = .82f; var hi = 1.42f
            repeat(8) {
                val d = (lo + hi) / 2
                val a = attempt(entries, measures, counts, forced, paperW, columns, gap, d, false)
                val score = abs(a.height - target) + if (a.height < target) 0f else (a.height - target) * .14f
                if (score < bestScore) { bestScore = score; best = Triple(columns, gap, d); bestOrder = entries }
                if (a.height < target) lo = d else hi = d
            }
        }
        val (columns, gap, density) = best ?: return null
        val counts = bestOrder.map { measures[it.second.toLong() shl 1]!!.renderable }
        val a = attempt(bestOrder, measures, counts, fallbackHero(bestOrder, counts), paperW, columns, gap, density, true)
        val blocks = a.blocks ?: return null
        val chrono = blocks.sortedBy { it.lineIndex }
        return FumeArticle(a.width, a.height, a.paper, blocks, chrono.associateBy { it.lineIndex }, chrono,
            chrono.lastOrNull()?.line?.renderEnd ?: Double.NEGATIVE_INFINITY)
    }

    /** JS 的数字转字符串（整数不带 .0），种子要和上游一致。 */
    private fun fmtNum(v: Float): String = if (v == floor(v)) v.toLong().toString() else v.toString()

    private fun overviewCamera(a: FumeArticle): Triple<Float, Float, Float> {
        if (a.blocks.isEmpty()) {
            val fit = min(vw / max(a.width, 1f), vh / max(a.height, 1f))
            return Triple(a.width / 2, a.height / 2, (fit * .92f).coerceIn(CAMERA_SCALE_MIN, .72f))
        }
        val minX = a.blocks.minOf { it.x }; val minY = a.blocks.minOf { it.y }
        val maxX = a.blocks.maxOf { it.x + it.width }; val maxY = a.blocks.maxOf { it.y + it.height }
        val px = (vw * .2f).coerceIn(120f, 280f); val py = (vh * .2f).coerceIn(96f, 220f)
        val fit = min(vw / max(maxX - minX + px * 2, 1f), vh / max(maxY - minY + py * 2, 1f))
        return Triple((minX + maxX) / 2, (minY + maxY) / 2, fit.coerceIn(CAMERA_SCALE_MIN, .72f))
    }

    // -----------------------------------------------------------------------------------------
    // 世界背景里的几何物件（FumeBackground.ts）

    private fun buildShapes(worldW: Float, worldH: Float, paperIn: RectF?): List<FumeShape> {
        val seed = "${env.song.seed}:${theme.name}"
        val baseUnit = (min(vw, vh) * .72f).coerceIn(320f, 760f)
        val paper = paperIn ?: RectF(worldW * .24f, worldH * .18f, worldW * .76f, worldH * .82f)
        val kinds = intArrayOf(0, 1, 2, 0, 1, 2)
        val shapeCount = if (worldW > worldH) 8 else 7
        val sparkCount = if (worldW > worldH) 12 else 9
        val bands = intArrayOf(4, 3, 2, 4, 1)
        val out = ArrayList<FumeShape>()
        val wk = fmtNum(worldW); val hk = fmtNum(worldH)
        for (i in 0 until shapeCount) {
            val ls = "$seed:$wk:$hk:$i"
            val kind = kinds[i % kinds.size]
            val size = baseUnit * mixF(.82f, 1.36f, fumeSeeded("$ls:size"))
            val (ax, ay) = haloAnchor(paper, worldW, worldH, size, ls)
            out += FumeShape(kind, ax, ay, size,
                mixF(-.2f, .2f, fumeSeeded("$ls:rotation")) * Math.PI.toFloat(),
                mixF(-.045f, .045f, fumeSeeded("$ls:rotation-speed")),
                mixF(.25f, 2.1f, fumeSeeded("$ls:stroke-width")),
                mixF(.01f, .16f, fumeSeeded("$ls:opacity")),
                fumeSeeded("$ls:color") > .5f, fumeSeeded("$ls:depth"), -1,
                mixF(-1f, 1f, fumeSeeded("$ls:gap-start")) * Math.PI.toFloat(),
                mixF(.12f, .24f, fumeSeeded("$ls:gap-size")) * Math.PI.toFloat())
        }
        val aL = worldW * .2f; val aR = worldW * .8f; val aT = worldH * .18f; val aB = worldH * .82f
        val cols = ceil(sqrt(sparkCount * (worldW / max(worldH, 1f)))).toInt().coerceAtLeast(1)
        val rows = ceil(sparkCount / cols.toFloat()).toInt().coerceAtLeast(1)
        val cw = (aR - aL) / cols; val ch = (aB - aT) / rows
        for (i in 0 until sparkCount) {
            val ls = "$seed:$wk:$hk:spark:$i"
            val size = baseUnit * mixF(.1f, .24f, fumeSeeded("$ls:size"))
            val c = i % cols; val r = i / cols
            val x = (aL + (c + .5f) * cw + mixF(-.32f, .32f, fumeSeeded("$ls:jitter-x")) * cw).coerceIn(aL, aR)
            val y = (aT + (r + .5f) * ch + mixF(-.32f, .32f, fumeSeeded("$ls:jitter-y")) * ch).coerceIn(aT, aB)
            out += FumeShape(3, x, y, size,
                mixF(-1f, 1f, fumeSeeded("$ls:rotation")) * Math.PI.toFloat(),
                mixF(-.18f, .18f, fumeSeeded("$ls:rotation-speed")),
                mixF(.75f, 1.7f, fumeSeeded("$ls:stroke-width")),
                mixF(.08f, .22f, fumeSeeded("$ls:opacity")),
                fumeSeeded("$ls:color") > .5f, fumeSeeded("$ls:depth"), bands[i % bands.size], 0f, 0f)
        }
        return out.sortedBy { it.depth }
    }

    private fun haloAnchor(p: RectF, ww: Float, wh: Float, size: Float, key: String): Pair<Float, Float> {
        if (fumeSeeded("$key:inside-chance") < .22f) return Pair(
            mixF(p.left + size * .12f, p.right - size * .12f, fumeSeeded("$key:inside-x")).coerceIn(0f, ww),
            mixF(p.top + size * .12f, p.bottom - size * .12f, fumeSeeded("$key:inside-y")).coerceIn(0f, wh))
        val side = floor(fumeSeeded("$key:side") * 4).toInt() % 4
        val ox = size * mixF(.16f, .24f, fumeSeeded("$key:overflow-x"))
        val oy = size * mixF(.16f, .24f, fumeSeeded("$key:overflow-y"))
        val jx = size * mixF(-.18f, .18f, fumeSeeded("$key:span-jitter-x"))
        val jy = size * mixF(-.18f, .18f, fumeSeeded("$key:span-jitter-y"))
        val ySpan = (mixF(p.top - size * .12f, p.bottom + size * .12f, fumeSeeded("$key:y")) + jy).coerceIn(0f, wh)
        val xSpan = (mixF(p.left - size * .12f, p.right + size * .12f, fumeSeeded("$key:x")) + jx).coerceIn(0f, ww)
        return when (side) {
            0 -> (p.left - ox).coerceIn(0f, ww) to ySpan
            1 -> (p.right + ox).coerceIn(0f, ww) to ySpan
            2 -> xSpan to (p.top - oy).coerceIn(0f, wh)
            else -> xSpan to (p.bottom + oy).coerceIn(0f, wh)
        }
    }

    private fun shapePath(kind: Int, size: Float, gapStart: Float, gapSize: Float) {
        path.rewind()
        val h = size / 2
        when (kind) {
            0 -> {
                val gs = gapSize.coerceIn(.18f, Math.PI.toFloat() * .6f)
                oval.set(-h, -h, h, h)
                path.addArc(oval, Math.toDegrees((gapStart + gs).toDouble()).toFloat(), Math.toDegrees((Math.PI * 2 - gs)).toFloat())
            }
            1 -> path.addRect(-h, -h, h, h, Path.Direction.CW)
            2 -> {
                val arm = size * .3f
                path.moveTo(-arm, -h); path.lineTo(arm, -h); path.lineTo(arm, -arm); path.lineTo(h, -arm)
                path.lineTo(h, arm); path.lineTo(arm, arm); path.lineTo(arm, h); path.lineTo(-arm, h)
                path.lineTo(-arm, arm); path.lineTo(-h, arm); path.lineTo(-h, -arm); path.lineTo(-arm, -arm); path.close()
            }
            else -> {
                val inner = size * .13f
                path.moveTo(0f, -h); path.lineTo(inner, -inner); path.lineTo(h, 0f); path.lineTo(inner, inner)
                path.lineTo(0f, h); path.lineTo(-inner, inner); path.lineTo(-h, 0f); path.lineTo(-inner, -inner); path.close()
            }
        }
    }

    private fun lineGradient(size: Float, opacity: Float): LinearGradient = LinearGradient(
        -size * .55f, -size * .28f, size * .55f, size * .28f,
        intArrayOf(
            withAlpha(theme.secondary, opacity * .18f),
            withAlpha(mixColor(theme.secondary, theme.accent, .24f), opacity * .58f),
            withAlpha(mixColor(theme.secondary, theme.accent, .62f), opacity * .92f),
            withAlpha(theme.accent, opacity * .7f),
        ), floatArrayOf(0f, .28f, .54f, 1f), Shader.TileMode.CLAMP)

    private fun bandLevel(a: FxAudio, band: Int) = when (band) { 0 -> a.bass; 1 -> a.lowMid; 2 -> a.mid; 3 -> a.vocal; else -> a.treble } * 255f

    private fun drawShapes(canvas: Canvas, frame: FxFrame) {
        if (objectOpacity <= 0f || shapes.isEmpty()) return
        val s = camS
        val bcx = sceneW / 2; val bcy = sceneH / 2
        val vOff = (vh * .22f / max(s, .001f)).coerceIn(48f, 180f)
        val bx = mixF(bcx, camX, .9f)
        val by = mixF(bcy, camY, .74f) - vOff
        val bs = (s * .94f).coerceIn(CAMERA_SCALE_MIN, CAMERA_SCALE_MAX)
        val c = canvas.save()
        canvas.scale(css, css)
        canvas.translate(vw / 2, vh / 2)
        canvas.scale(bs, bs)
        canvas.translate(-bx, -by)
        val wall = frame.wallTime.toFloat()
        for (sh in shapes) {
            val level = if (sh.band >= 0) bandLevel(frame.audio, sh.band) else Float.NaN
            val k = if (level.isNaN()) 0f else clamp01((level - 10f) / 190f)
            val audioScale = if (level.isNaN()) 1f else mixF(.95f, 1.45f, k)
            val boost = if (level.isNaN()) 1f else mixF(.85f, 1.55f, k)
            val response = mixF(.58f, 1.16f, sh.depth)
            val x = sh.x + (camX - bcx) * (1 - response)
            val y = sh.y + (camY - bcy) * (1 - response)
            val rot = sh.rotation + wall * sh.rotationSpeed
            val color = if (sh.accent) theme.accent else theme.secondary
            val sc = canvas.save()
            canvas.translate(x, y)
            canvas.rotate(Math.toDegrees(rot.toDouble()).toFloat())
            shapePath(sh.kind, sh.size * audioScale, sh.gapStart, sh.gapSize)
            if (sh.kind == 3) {
                strokePaint.shader = null
                strokePaint.strokeWidth = sh.stroke
                strokePaint.color = withAlpha(color, (sh.opacity * boost * objectOpacity).coerceIn(0f, .42f))
                strokePaint.setShadowLayer(10f * audioScale * bs * css * .5f + .5f, 0f, 0f, withAlpha(color, (sh.opacity * boost * .75f * objectOpacity).coerceIn(0f, 1f)))
                canvas.drawPath(path, strokePaint)
                strokePaint.clearShadowLayer()
            } else {
                val op = sh.opacity * objectOpacity
                val base = sh.base ?: lineGradient(sh.size, op * .56f).also { sh.base = it }
                val top = sh.top ?: lineGradient(sh.size, op).also { sh.top = it }
                strokePaint.color = -0x1000000
                strokePaint.shader = base
                strokePaint.strokeWidth = max(sh.stroke * .28f, .14f)
                canvas.drawPath(path, strokePaint)
                strokePaint.shader = top
                strokePaint.strokeWidth = max(sh.stroke * .92f, .78f)
                canvas.drawPath(path, strokePaint)
                strokePaint.shader = null
            }
            canvas.restoreToCount(sc)
        }
        canvas.restoreToCount(c)
    }

    // -----------------------------------------------------------------------------------------
    // 打印进度（fumeReveal.ts）

    private fun printedCount(b: FumeBlock, t: Double): Int {
        val n = b.graphemes.size
        if (n == 0 || t < b.line.start) return 0
        if (t >= b.line.end) return n
        if (b.ranges.isEmpty()) {
            val p = clamp01(((t - b.line.start) / max(b.line.end - b.line.start, .12)).toFloat())
            return floor(p * n + (if (p > 0) 1 else 0)).toInt().coerceIn(0, n)
        }
        var printed = 0
        for (r in b.ranges) {
            val len = max(r.end - r.start, 0)
            val partial = when {
                len == 0 || t < r.word.start -> 0
                else -> {
                    val p = if (r.word.end <= r.word.start) (if (t >= r.word.end) 1f else 0f)
                    else clamp01(((t - r.word.start) / max(r.word.end - r.word.start, .08)).toFloat())
                    if (p >= 1f) len else floor(p * len + .2f).toInt().coerceIn(if (p > 0) 1 else 0, len)
                }
            }
            printed = r.start + partial
            if (partial < len) return printed.coerceIn(0, n)
        }
        return printed.coerceIn(0, n)
    }

    private fun printedProgress(b: FumeBlock, t: Double): Float {
        val n = b.graphemes.size
        if (n == 0 || t < b.line.start) return 0f
        if (t >= b.line.end) return n.toFloat()
        if (b.ranges.isEmpty()) return clamp01(((t - b.line.start) / max(b.line.end - b.line.start, .12)).toFloat()) * n
        var printed = 0f
        for (r in b.ranges) {
            if (t < r.word.start) return printed.coerceIn(0f, n.toFloat())
            val p = clamp01(((t - r.word.start) / max(r.word.end - r.word.start, .08)).toFloat())
            printed = r.start + p * (r.end - r.start)
            if (p < 1f) return printed.coerceIn(0f, n.toFloat())
        }
        return printed.coerceIn(0f, n.toFloat())
    }

    private fun rowOfOffset(b: FumeBlock, offset: Float): Int {
        for (r in b.rowStart.indices) if (offset <= b.rowEnd[r]) return r
        return b.rowStart.size - 1
    }

    private fun pointOnRow(b: FumeBlock, r: Int, offset: Float): Pair<Float, Float> {
        val s = b.rowStart[r]; val e = b.rowEnd[r]
        val o = offset.coerceIn(s.toFloat(), e.toFloat())
        val base = floor(o).toInt()
        val frac = o - base
        val baseW = if (base > s && base - 1 < b.gx.size) b.gx[base - 1] + b.gw[base - 1] else 0f
        val adv = if (base in s until e) b.gw[base] else 0f
        val minX = b.x + b.rowLeft[r]
        return (minX + baseW + adv * frac).coerceIn(minX, minX + b.rowWidth[r]) to b.y + r * b.lineHeight + b.lineHeight / 2
    }

    private fun focusPoint(b: FumeBlock, t: Double): Pair<Float, Float> {
        if (b.rowStart.isEmpty() || b.graphemes.isEmpty()) return b.x + b.width / 2 to b.y + b.height / 2
        if (stepped) {
            val off = printedCount(b, t).toFloat()
            return pointOnRow(b, rowOfOffset(b, off), off.coerceAtMost(b.rowEnd[rowOfOffset(b, off)].toFloat()))
        }
        val off = printedProgress(b, t)
        val ri = rowOfOffset(b, off)
        var p = pointOnRow(b, ri, off)
        val window = .7f
        if (ri > 0 && off < b.rowStart[ri] + window) {
            val blend = easeInOutCubic(clamp01(1 - (off - b.rowEnd[ri - 1]) / window))
            val q = pointOnRow(b, ri - 1, b.rowEnd[ri - 1].toFloat())
            p = mixF(p.first, q.first, blend) to mixF(p.second, q.second, blend)
        } else if (ri < b.rowStart.size - 1 && off > b.rowEnd[ri] - window) {
            val blend = easeInOutCubic(clamp01((off - (b.rowEnd[ri] - window)) / window))
            val q = pointOnRow(b, ri + 1, b.rowStart[ri + 1].toFloat())
            p = mixF(p.first, q.first, blend) to mixF(p.second, q.second, blend)
        }
        return p
    }

    private fun focusBlock(a: FumeArticle, lineIndex: Int, t: Double): FumeBlock? {
        if (lineIndex >= 0) a.byLine[lineIndex]?.let { return it }
        val last = a.chronological.lastOrNull()
        if (last != null && t >= a.lastEnd) return last
        for (k in a.chronological.indices.reversed()) if (printedCount(a.chronological[k], t) > 0) return a.chronological[k]
        return a.chronological.firstOrNull()
    }

    private fun retargetDuration(line: FxLine): Double {
        val h = line.hints
        val tt = fxTransitionTiming(h.rawDuration, h.transition, h.reveal)
        return when (h.transition) {
            FxTransition.NONE -> (max(h.rawDuration, .08) * .34).coerceIn(.04, .075)
            FxTransition.FAST -> (tt.enter * .5 + tt.exit * .12).coerceIn(.055, .095)
            FxTransition.NORMAL -> (tt.enter * .44 + tt.passHold * .22).coerceIn(.075, .13)
        }
    }

    private fun startRetarget(source: Int, time: Double, duration: Double) {
        rtSource = source; rtStart = time; rtDur = duration
        rtFromX = camX; rtFromY = camY; rtFromS = camS
        bridge = 0; wpX = 0f; wpY = 0f; wpS = 1f
    }

    /** stepFumeCamera：选目标（焦点句 / 总览 / 纸中央）→ 加漂浮 → 走过桥或弹簧。返回总览时唱过的字恢复的进度。 */
    private fun stepCamera(a: FumeArticle, frame: FxFrame, dt: Float, snap: Boolean): Float {
        val t = frame.time
        val fb = focusBlock(a, frame.lineIndex, t)
        val ov = overview
        val showOverview = ov != null && t >= overviewStart
        var tx = a.width / 2; var ty = a.height / 2; var ts = 1.18f
        var entry: Pair<Float, Float>? = null
        var retargeted = false
        if (showOverview && ov != null) {
            tx = ov.first; ty = ov.second; ts = ov.third
            if (rtSource != OVERVIEW_SOURCE) {
                startRetarget(OVERVIEW_SOURCE, t, ((min(vw, vh) / 1500f).coerceIn(.38f, .58f) / cameraSpeed).toDouble().coerceIn(.12, 1.2))
                retargeted = true
            }
        } else if (fb != null) {
            val (fx, fy) = focusPoint(fb, t)
            tx = fx; ty = fy
            entry = if (fb.rowStart.isEmpty()) null else (fb.x + fb.rowLeft[0]) to (fb.y + fb.lineHeight / 2)
            ts = ((min(vw, vh).coerceAtLeast(1f) * .115f).coerceIn(64f, 124f) / max(fb.lineHeight, 1f)).coerceIn(.88f, 2.2f)
            if (rtSource != fb.lineIndex) {
                startRetarget(fb.lineIndex, t, (retargetDuration(fb.line) / cameraSpeed).coerceIn(.03, .3))
                retargeted = true
            }
        } else if (rtSource != -1) {
            startRetarget(-1, t, (.18 / cameraSpeed).coerceIn(.05, .4))
            retargeted = true
        }
        val elapsed = max(t - rtStart, 0.0)
        val phase = clamp01((elapsed / max(rtDur, .001)).toFloat())
        val restore = if (showOverview && rtSource == OVERVIEW_SOURCE) easeInOutCubic(phase) else 0f
        val boost = 1 - easeOutCubic(phase)
        val entryBias = boost.pow(.58f)
        entry?.let { tx = mixF(tx, it.first, entryBias); ty = mixF(ty, it.second, entryBias) }
        if (!env.reduceMotion) {
            val (dist, dur, amp) = when (theme.intensity) { FxIntensity.CHAOTIC -> Triple(24f, 5.8f, .014f); FxIntensity.CALM -> Triple(14f, 8.5f, .008f); else -> Triple(18f, 7f, .011f) }
            val fp = (frame.wallTime / dur * Math.PI * 2).toFloat()
            val att = if (showOverview) .36f else 1f
            val sfx = sin(fp * .74f + .8f) * dist * .34f
            val sfy = (sin(fp) * dist + sin(fp * .5f + 1.1f) * dist * .22f) * att
            val div = max(ts, .001f)
            tx -= sfx / div; ty -= sfy / div
            ts = (ts * (1 + sin(fp + .9f) * amp * att)).coerceIn(CAMERA_SCALE_MIN, CAMERA_SCALE_MAX)
        }
        if (snap) {
            camX = tx; camY = ty; camS = ts; focusX = tx; focusY = ty; focusS = ts
            velX = 0f; velY = 0f; velS = 0f
            rtStart = t - rtDur - 1
            return restore
        }
        if (retargeted) {
            val bs = max(max(camS, ts), .001f)
            val sd = hypot(abs(tx - rtFromX) * bs, abs(ty - rtFromY) * bs)
            bridge = if (sd >= min(vw, vh) * .42f) 1 else 0
            wpX = tx; wpY = ty; wpS = ts
            if (rtSource >= 0 && ov != null) {
                // resolveOverviewFlightBridge：跳得太远就从总览那边绕一下
                val safe = max(max(rtFromS, ts), max(ov.third, .001f))
                val minSide = max(min(vw, vh), 1f)
                val wd = hypot(rtFromX - tx, rtFromY - ty)
                val screen = wd * safe
                if (wd > 0 && screen >= minSide * 2.75f) {
                    val loft = clamp01((screen / minSide - 2.75f) / 3.4f)
                    val mx = mixF(rtFromX, tx, .5f); val my = mixF(rtFromY, ty, .5f)
                    val bias = mixF(.18f, .42f, loft)
                    wpX = mixF(mx, ov.first, bias); wpY = mixF(my, ov.second, bias)
                    val endS = max(max(rtFromS, ts), .001f)
                    wpS = max(endS * mixF(.62f, .4f, loft), ov.third * mixF(1.85f, 1.55f, loft))
                        .coerceIn(CAMERA_SCALE_MIN, max(endS * .92f, CAMERA_SCALE_MIN))
                    bridge = 2
                    val dur = (.26f + (screen / (minSide * 5.5f)) * .28f).coerceIn(.3f, .68f)
                    rtDur = max(rtDur, (dur / cameraSpeed).toDouble().coerceIn(.16, .9))
                }
            }
        }
        val distance = hypot(tx - camX, ty - camY)
        val phase2 = clamp01((max(t - rtStart, 0.0) / max(rtDur, .001)).toFloat())
        val boost2 = 1 - easeOutCubic(phase2)
        if (bridge != 0 && phase2 < 1f) {
            val bx: Float; val by: Float; val bsc: Float
            if (bridge == 2) {
                val bp = easeOutCubic(phase2)
                bx = quadBezier(rtFromX, wpX, tx, bp); by = quadBezier(rtFromY, wpY, ty, bp); bsc = quadBezier(rtFromS, wpS, ts, bp)
            } else {
                val bp = easeInOutCubic(phase2)
                bx = mixF(rtFromX, tx, bp); by = mixF(rtFromY, ty, bp); bsc = mixF(rtFromS, ts, bp)
            }
            val catchUp = 1 - exp(-dt * (if (bridge == 2) mixF(12.5f, 22f, 1 - phase2) else mixF(10.5f, 17.5f, 1 - phase2)))
            focusX = bx; focusY = by; focusS = bsc
            camX += (bx - camX) * catchUp; camY += (by - camY) * catchUp
            camS = (camS + (bsc - camS) * catchUp).coerceIn(CAMERA_SCALE_MIN, CAMERA_SCALE_MAX)
            velX *= .72f; velY *= .72f; velS *= .68f
        } else {
            val boostedRate = (4.8f / max(rtDur.toFloat(), .05f)).coerceIn(20f, 54f)
            val catchUp = 1 - exp(-dt * mixF(11.2f, boostedRate, boost2))
            focusX += (tx - focusX) * catchUp; focusY += (ty - focusY) * catchUp; focusS += (ts - focusS) * catchUp
            val k = mixF(208f, (15.8f / max((rtDur * rtDur).toFloat(), .0064f)).coerceIn(260f, 780f), boost2)
            val damp = mixF(24f, (sqrt(k) * 1.36f).coerceIn(24f, 40f), boost2)
            velX += ((focusX - camX) * k - velX * damp) * dt
            velY += ((focusY - camY) * k - velY * damp) * dt
            val maxV = mixF(1320f, (distance / max(rtDur.toFloat() * .28f, .028f)).coerceIn(2600f, 8800f), boost2)
            velX = velX.coerceIn(-maxV, maxV); velY = velY.coerceIn(-maxV, maxV)
            camX += velX * dt; camY += velY * dt
            val sk = mixF(54f, 108f, boost2); val sd = mixF(13.5f, 21f, boost2)
            velS = (velS + ((focusS - camS) * sk - velS * sd) * dt).coerceIn(-1.6f, 1.6f)
            camS = (camS + velS * dt).coerceIn(CAMERA_SCALE_MIN, CAMERA_SCALE_MAX)
        }
        return restore
    }

    // -----------------------------------------------------------------------------------------

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val a = article ?: return
        val wall = frame.wallTime
        val t = frame.time
        val dt = if (lastWall.isNaN()) 0f else (wall - lastWall).toFloat().coerceIn(0f, .1f)
        val jumped = !lastWall.isNaN() && abs(t - lastTime) > max(1.5, dt * 4.0)
        val snap = lastWall.isNaN() || jumped || env.preview
        lastWall = wall
        lastTime = t
        val restore = stepCamera(a, frame, dt, snap)

        drawShapes(canvas, frame)

        val s = camS * css
        val cx = env.width / 2f; val cy = env.height / 2f
        fun sx(wx: Float) = cx + (wx - camX) * s
        fun sy(wy: Float) = cy + (wy - camY) * s
        val over = 180f * css
        for ((bi, b) in a.chronological.withIndex()) {
            val l = sx(b.x); val tp = sy(b.y)
            val r = l + b.width * s; val bt = tp + b.height * s
            if (r < -over || l > env.width + over || bt < -over || tp > env.height + over) continue
            val next = a.chronological.getOrNull(bi + 1)?.line?.start
            drawBlock(canvas, b, t, next, restore, s, ::sx, ::sy)
        }
    }

    private class Passed(val opacity: Float, val glow: Float, val shadowBase: Float, val shadowTrail: Float)

    private fun passedStyle(hero: Boolean, dimmed: Boolean) =
        if (dimmed) Passed(if (hero) .11f else .075f, 0f, 0f, 0f)
        else Passed(if (hero) .74f else .58f, 1f, .1f, .16f)

    /** canvas shadowBlur（设备像素、不随矩阵缩放）→ setShadowLayer 半径。 */
    private fun blurR(blur: Float) = blur * css * .5f

    private fun setupPaint(b: FumeBlock, s: Float) {
        textPaint.typeface = FxFonts.typeface(theme.fontStyle, if (b.hero) 780 else 640)
        textPaint.textSize = b.fontPx * s
    }

    private fun baselineY(b: FumeBlock, row: Int, s: Float, sy: (Float) -> Float): Float {
        val mid = sy(b.y + row * b.lineHeight + b.lineHeight * (if (b.cjk) .52f else .5f))
        val fm = textPaint.fontMetrics
        return mid - (fm.ascent + fm.descent) / 2
    }

    private fun drawBlock(
        canvas: Canvas, b: FumeBlock, t: Double, nextStart: Double?, restore: Float, s: Float,
        sx: (Float) -> Float, sy: (Float) -> Float,
    ) {
        if (b.graphemes.isEmpty()) return
        val waitingOpacity = if (b.hero) .06f else .035f
        val activeOpacity = if (b.hero) .985f else .92f
        val dimmed = holdRatio < 1f
        val passed = passedStyle(b.hero, dimmed)
        val trans = passedStyle(b.hero, false)
        val lineEnd = b.line.renderEnd
        val cutoff = if (nextStart != null) min(lineEnd, nextStart) else lineEnd
        val revealDone = t >= b.line.end
        val cutoffReached = t >= cutoff
        val lineDur = max(lineEnd - b.line.start, .18)
        val trailDur = (lineDur * (if (b.hero) .42 else .52)).coerceIn(.45, 1.45)
        setupPaint(b, s)

        // 静止状态：没唱到的极淡；唱过的定格颜色（可选慢慢暗下去）
        if (t < b.line.start || t >= lineEnd + trailDur) {
            val waiting = t < b.line.start
            var op = if (waiting) waitingOpacity else passed.opacity
            var shadowA = if (waiting) 0f else passed.shadowBase
            var glowMul = if (waiting) 0f else passed.glow
            if (!waiting && dimmed) {
                val passedAt = lineEnd + trailDur
                val dim = easeInCubic(clamp01(((t - passedAt) / passedFade).toFloat())) * (1 - restore)
                op = mixF(trans.opacity, passed.opacity, dim)
                shadowA = mixF(trans.shadowBase, passed.shadowBase, dim)
                glowMul = mixF(1f, 0f, dim)
            }
            textPaint.color = withAlpha(theme.primary, op)
            val blur = (2 + b.fontPx * .1f) * .65f * passedGlowBase * glowMul
            if (!waiting && blur > .5f && shadowA > .003f) textPaint.setShadowLayer(quantizeBlur(blurR(blur)), 0f, 0f, withAlpha(theme.primary, shadowA))
            for (r in b.rowStart.indices) {
                if (b.rowEnd[r] <= b.rowStart[r]) continue
                val text = b.graphemes.subList(b.rowStart[r], b.rowEnd[r]).joinToString("")
                canvas.drawText(text, sx(b.x + b.rowLeft[r]), baselineY(b, r, s, sy), textPaint)
            }
            textPaint.clearShadowLayer()
            return
        }

        val printed = printedCount(b, t)
        val total = b.graphemes.size
        // 当前句整行的底光
        if (t >= b.line.start && t <= cutoff) {
            val end = max(b.line.start + .001, min(b.line.start + max(lineDur, .001), cutoff))
            val lp = clamp01(((t - b.line.start) / max(end - b.line.start, .001)).toFloat())
            val envl = if (lp <= .8f) easeOutCubic(lp / .8f) else 1 - easeInCubic((lp - .8f) / .2f)
            val ga = ((if (b.hero) .16f else .12f) + envl * (if (b.hero) .26f else .2f)) * glowIntensity
            val gb = ((if (b.hero) 12f else 8f) + envl * (b.fontPx * (if (b.hero) .7f else .52f))) * glowIntensity
            if (ga > .003f) {
                textPaint.color = withAlpha(theme.accent, ga.coerceAtMost(1f))
                if (gb >= 1f) textPaint.setShadowLayer(quantizeBlur(blurR(gb)), 0f, 0f, withAlpha(theme.accent, (ga * 1.35f).coerceAtMost(1f)))
                for (r in b.rowStart.indices) {
                    if (b.rowEnd[r] <= b.rowStart[r]) continue
                    val text = b.graphemes.subList(b.rowStart[r], b.rowEnd[r]).joinToString("")
                    if (text.isBlank()) continue
                    canvas.drawText(text, sx(b.x + b.rowLeft[r]), baselineY(b, r, s, sy), textPaint)
                }
                textPaint.clearShadowLayer()
            }
        }

        // 逐字：打印、着色、拖尾
        for (r in b.rowStart.indices) {
            val by = baselineY(b, r, s, sy)
            val rx = b.x + b.rowLeft[r]
            for (g in b.rowStart[r] until b.rowEnd[r]) {
                val ch = b.graphemes[g]
                if (ch.isBlank()) continue
                val isPrinted = revealDone || g < printed
                val frontier = printed in 1 until total && g == printed && !revealDone && !cutoffReached
                var alpha = if (isPrinted) activeOpacity else if (frontier) .82f else waitingOpacity
                var fill = withAlpha(theme.primary, alpha)
                var shadow = 0f
                var shadowColor = 0
                val ri = b.rangeOf[g]
                if (ri >= 0) {
                    val range = b.ranges[ri]
                    val w = range.word
                    val wDur = max(w.end - w.start, .08)
                    val wp = clamp01(((t - w.start) / wDur).toFloat())
                    val gc = max(range.end - range.start, 1)
                    val gi = g - range.start
                    val gStart = w.start + gi.toDouble() / gc * wDur
                    val gDur = max(wDur / gc, .001)
                    val gp = easeOutCubic(clamp01(wp * gc - gi + .16f))
                    val active = resolveWordColor(w.text, theme.wordColors, theme.accent)
                    val trailStart = gStart + gDur * .18
                    val trailEnd = max(trailStart + .001, min(trailStart + trailDur, cutoff))
                    val trail = clamp01(((t - trailStart) / max(trailEnd - trailStart, .001)).toFloat()).pow(1.35f)
                    if (cutoffReached || t > trailStart) {
                        alpha = mixF(activeOpacity, trans.opacity, trail)
                        fill = withAlpha(mixColor(active, theme.primary, .18f + trail * .82f), alpha)
                        shadow = (2 + b.fontPx * .1f) * (1 - trail * .35f) * passedGlowBase * trans.glow
                        shadowColor = withAlpha(mixColor(active, theme.primary, .55f + trail * .45f), trans.shadowBase + (1 - trail) * trans.shadowTrail)
                    } else if (t < w.start) {
                        alpha = waitingOpacity
                        fill = withAlpha(theme.primary, alpha)
                    } else {
                        alpha = mixF(waitingOpacity, activeOpacity, gp)
                        fill = withAlpha(mixColor(theme.primary, active, .22f + gp * .78f), alpha)
                        shadow = (4 + b.fontPx * .22f) * gp * activeGlowBoost
                        shadowColor = withAlpha(active, .4f + gp * .44f)
                    }
                    // 打印方块：字落下前一个小色块砸下来、随后淡掉
                    if (showStamp) {
                        val win = max(wDur / gc, .04)
                        val lead = min(win * .86, lineDur * .16).coerceIn(.055, if (b.hero) .2 else .16)
                        val ws = trailStart - lead
                        val we = trailStart + lead * .42
                        val sp = visual(ws, we - ws, t, cutoff)
                        if (sp > 0f && sp < 1f) {
                            val tph = visual(trailStart, max(we - trailStart, .001), t, cutoff)
                            val dropping = tph <= 0f
                            val drop = if (dropping) easeOutCubic(visual(ws, max(trailStart - ws, .001), t, cutoff)) else 1f
                            val fade = if (dropping) 0f else easeInOutCubic(tph)
                            val pulse = if (dropping) mixF(.18f, 1f, drop.pow(.78f)) else (1 - fade).pow(1.2f)
                            val visW = max(b.gw[g] * .88f, if (isCjk(ch)) b.fontPx * .56f else b.fontPx * .38f)
                            val cxw = rx + b.gx[g] + b.gw[g] * .5f
                            val dropDist = b.lineHeight * (if (b.hero) .24f else .2f)
                            val bw = visW + b.fontPx * (if (b.hero) .18f else .12f)
                            val bh = b.fontPx * (if (b.hero) .72f else .62f)
                            val midW = b.y + r * b.lineHeight + b.lineHeight * (if (b.cjk) .52f else .5f)
                            val byw = midW - b.fontPx * .38f - mixF(dropDist, 0f, drop)
                            rectPaint.color = withAlpha(active, pulse * (if (b.hero) .82f else .72f))
                            val sb = (8 + b.fontPx * .24f) * pulse * activeGlowBoost
                            if (sb >= 1f) rectPaint.setShadowLayer(quantizeBlur(blurR(sb)), 0f, 0f, withAlpha(active, .56f * pulse)) else rectPaint.clearShadowLayer()
                            canvas.drawRect(sx(cxw - bw / 2), sy(byw - bh / 2), sx(cxw + bw / 2), sy(byw + bh / 2), rectPaint)
                            rectPaint.clearShadowLayer()
                        }
                    }
                }
                if (alpha <= .002f) continue
                textPaint.color = fill
                if (shadow >= 1f && (shadowColor ushr 24) > 0) textPaint.setShadowLayer(quantizeBlur(blurR(shadow)), 0f, 0f, shadowColor)
                canvas.drawText(ch, sx(rx + b.gx[g]), by, textPaint)
                textPaint.clearShadowLayer()
            }
        }
    }

    private fun visual(startedAt: Double, duration: Double, t: Double, cutoff: Double): Float {
        val end = max(startedAt + .001, min(startedAt + max(duration, .001), cutoff))
        return clamp01(((t - startedAt) / max(end - startedAt, .001)).toFloat())
    }
}
