// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 莫奈（monet/VisualizerMonet.tsx）：海报式版面——左侧歌手 / 标题 / 专辑抬头和一条歌词轨，
// 当前行逐词扫色发光、前后行缩小虚化；宽屏右侧挂封面肖像，底部一条频谱。
// 在画面上竖着拖可以手动翻歌词（一次一行，松手 1.8 秒后回到当前行）。
// 上游的漂浮装饰来自主题的图标表（olbyine 的主题没有），自定义肖像 / 拖拽挂钩没有移植。
package com.olbyine.music.ui.lyricfx

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private fun pctScale(v: Float) = "${(v * 100).toInt()}%"

internal val MonetStyle = FxStyle(
    id = "monet",
    label = "莫奈",
    description = "海报式版面：左侧歌词轨、右侧肖像、底部频谱",
    order = 90,
    previewSeed = "monet",
    glyph = FxGlyphs.MONET,
    settings = listOf(
        FxSettingGroup("莫奈参数", listOf(
            FxSetting.Slider("fontScale", "字体缩放", 1.2f, 0.7f, 1.5f, 0.05f, ::pctScale),
            FxSetting.Toggle("keywordColoringEnabled", "关键字着色", true),
            FxSetting.Toggle("showDescription", "歌曲描述", true),
            FxSetting.Toggle("showAudioVisualization", "音频图案", true),
            FxSetting.Choice("audioStyle", "频谱样式", "bar", listOf("bar" to "柱状", "line" to "线条")),
            FxSetting.Toggle("mirrorLayout", "歌词左右镜像", false),
        )),
        FxSettingGroup("肖像（宽屏时显示）", listOf(
            FxSetting.Choice("portraitSource", "肖像来源", "cover", listOf("cover" to "封面", "none" to "关闭")),
            FxSetting.Choice("portraitStyle", "封面形状", "square", listOf("square" to "正方形", "rectangular" to "长方形")),
            FxSetting.Slider("portraitOffsetX", "封面水平偏移", 0f, -150f, 0f, 5f, { "${it.toInt()}" }),
        )),
    ),
    quickControls = listOf("showDescription", "showAudioVisualization", "mirrorLayout"),
    ownsSubtitle = true,
    seeksOnLineTap = true,
    create = ::MonetRenderer,
)

// ---------------------------------------------------------------------------------------------

/** CSS cubic-bezier(x1, y1, x2, y2) 缓动。 */
private class CubicBezier(private val x1: Float, private val y1: Float, private val x2: Float, private val y2: Float) {
    private fun bx(t: Float) = 3 * (1 - t) * (1 - t) * t * x1 + 3 * (1 - t) * t * t * x2 + t * t * t
    private fun by(t: Float) = 3 * (1 - t) * (1 - t) * t * y1 + 3 * (1 - t) * t * t * y2 + t * t * t
    fun ease(x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        var lo = 0f; var hi = 1f; var t = x
        repeat(18) { t = (lo + hi) / 2; if (bx(t) < x) lo = t else hi = t }
        return by(t)
    }
}

private val POSTER_EASE = CubicBezier(.25f, 1f, .5f, 1f)
private val TONE_EASE = CubicBezier(.32f, .72f, 0f, 1f)

/** 歌词文字列的左边界：和歌手、标题同一条边对齐。光晕要用的留白画在这条边外面，不能把文字也推出去。 */
internal fun monetTextLeft(contentLeft: Float, contentRight: Float, textWidth: Float, mirrored: Boolean): Float =
    if (mirrored) contentRight - textWidth else contentLeft

private enum class MonetStatus { ACTIVE, WAITING, PASSED }

private class MonetToken(val text: String, val start: Double, val end: Double, val timed: Boolean, val graphemes: List<FxGrapheme>, val offset: Int)

/** 排好版的一个字素（token 内的序号、在行里的位置）。 */
private class MonetGlyph(val token: Int, val sub: Int, val text: String, val row: Int, val x: Float, val width: Float)

private class MonetTrack(val text: List<String>, val fontPx: Float, val lineH: Float, val padTop: Float, val padBottom: Float, val alpha: Float, val weight: Int) {
    val height get() = text.size * lineH + padTop + padBottom
}

private class MonetLineLayout(
    val tokens: List<MonetToken>,
    val glyphs: List<MonetGlyph>,
    val rows: Int,
    val visibleRows: Int,
    val lineH: Float,
    val padTop: Float,
    val padBottom: Float,
    val rowWidths: FloatArray,
    val tracks: List<MonetTrack>,
) {
    val textHeight get() = visibleRows * lineH + padTop + padBottom
    val height get() = textHeight + tracks.sumOf { it.height.toDouble() }.toFloat()
}

private class MonetLineState(val index: Int) {
    var y = Float.NaN; var vy = 0f
    var scale = Float.NaN; var vScale = 0f
    var opacity = 0f
    var blur = 5f
    var fromOpacity = 0f; var toOpacity = 0f; var opacityAt = Double.NEGATIVE_INFINITY
    var fromBlur = 5f; var toBlur = 5f; var blurAt = Double.NEGATIVE_INFINITY
    var exitWall = Double.NaN
    var exitDir = 1f
    var status = MonetStatus.WAITING
    var height = 0f
    var trackAppear = Double.NaN
}

private class MonetRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val t = env.tuning
    private val mirrored = t.bool("mirrorLayout")
    private val side = if (mirrored) -1f else 1f
    private val keywordColoring = t.bool("keywordColoringEnabled")
    private val showDescription = t.bool("showDescription")
    private val showAudio = t.bool("showAudioVisualization")
    private val lineAudio = t.string("audioStyle") == "line"
    private val squarePortrait = t.string("portraitStyle") != "rectangular"
    private val portraitOffset = t.float("portraitOffsetX").coerceIn(-150f, 0f) * css * side
    private val vwCss = env.width / css / 100f
    private val vhCss = env.height / css / 100f
    private val lss = run {
        val w = env.width / css
        if (w <= 1536f) 1f else 1f + .16f * min(1f, (w - 1536f) / (2200f - 1536f))
    }
    private val fontScale = t.float("fontScale").coerceIn(.7f, 1.5f) * env.fontScale
    private fun clampFont(minRem: Float, vw: Float, maxRem: Float) = min(maxRem * 16f, max(minRem * 16f, vwCss * vw)) * css
    private val lyricFont = clampFont(1.34f, 2.75f, 2.28f) * fontScale * lss
    private val inactiveFont = clampFont(1.08f, 2f, 1.48f) * fontScale * lss
    private val translationFont = clampFont(.94f, 1.28f, 1.14f) * fontScale * lss
    private val inactiveScale = (inactiveFont / max(lyricFont, 1f)).coerceIn(.72f, .92f)
    private val glowBuffer = Math.round(lyricFont * 1.2f).toFloat()

    // 版面
    private val widthCss = env.width / css
    private val showPortrait = t.string("portraitSource") != "none" && widthCss >= 768f && env.song.cover != null
    private val rowW = min(env.width.toFloat(), 1520f * lss * css)
    private val rowLeft = (env.width - rowW) / 2f
    private val portraitColW = if (showPortrait) (28f * vwCss).coerceIn(220f, 430f * lss) * css else 0f
    private val portraitInnerW = (26f * vwCss).coerceIn(210f, 380f * lss) * css
    private val padX = when { widthCss >= 1536 -> 80f; widthCss >= 1024 -> 56f; widthCss >= 640 -> 32f; else -> 20f } * css
    private val padY = when { widthCss >= 1024 -> 32f; widthCss >= 640 -> 24f; else -> 20f } * css
    private val colLeft = if (mirrored) rowLeft + portraitColW else rowLeft
    private val colRight = colLeft + rowW - portraitColW
    private val contentLeft = colLeft + padX
    private val contentRight = colRight - padX
    private val contentW = max(contentRight - contentLeft, 120f * css)
    private val railW = min(contentW + glowBuffer * 2, 780f * lss * css)
    private val railContentW = max(railW - glowBuffer * 2, 0f)
    private val measureW = max(railContentW - 8 * css, 180f * css)

    // 画笔
    private val lyricPaint = fxTextPaint(theme, lyricFont, 600)
    private val trackPaint = fxTextPaint(theme, translationFont, 500)
    private val artistPaint = fxTextPaint(theme, 16f * css, 400).apply {
        typeface = FxFonts.typeface(theme.fontStyle, 400, italic = true)
        textSkewX = if (typeface?.isItalic == true) 0f else -.2f
    }
    private val titlePaint = fxTextPaint(theme, 24f * css, 600)
    private val albumPaint = fxTextPaint(theme, 14f * css, 400)
    private val capsulePaint = fxTextPaint(theme, 12f * css, 400)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val rect = RectF()
    private val path = Path()
    private val matrix = Matrix()
    private val coverShader = env.song.cover?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }

    private val accentInk = withAlpha(theme.primary, .98f)
    private val layouts = HashMap<Long, MonetLineLayout>()
    private val states = HashMap<Int, MonetLineState>()
    private val hitRects = ArrayList<Pair<RectF, Int>>()
    private val colorRanges = HashMap<Int, List<FxColorRange>>()

    private var introWall = Double.NaN
    private var lastWall = Double.NaN
    private var lastTime = 0.0

    // 暂停时也出帧：频谱在动，或者要能手动翻歌词。
    override val animatesWhenPaused get() = (showAudio || env.lines.isNotEmpty()) && !env.preview

    // —— 手动翻歌词（MonetLyricsRail.tsx 的触摸滚动）：竖着拖过 52 css 像素翻一行，停手 1.8 秒回到当前行 ——
    private val scrollLock = Any()
    private var scrollPending = 0
    private var scrollAccum = 0f
    private var scrollDirection = 0
    private var scrollStarted = false
    private var scrollTouched = false
    private var scrollHeld = false
    private var manualAnchor = -1
    private var manualResetAt = Double.NaN

    override val takesDrag get() = !env.preview && env.lines.isNotEmpty()

    override fun onDrag(dx: Float, dy: Float, zoom: Float, panX: Float, panY: Float) {
        if (dy == 0f) return
        synchronized(scrollLock) {
            if (!scrollHeld) { scrollHeld = true; scrollStarted = true; scrollAccum = 0f; scrollDirection = 0 }
            val delta = -dy
            val direction = if (delta > 0f) 1 else -1
            if (scrollDirection != 0 && direction != scrollDirection) scrollAccum = 0f
            scrollDirection = direction
            scrollAccum += delta
            val steps = (scrollAccum / (52f * css)).toInt().coerceIn(-1, 1)
            if (steps != 0) { scrollAccum = 0f; scrollPending += steps }
            scrollTouched = true
        }
    }

    override fun onDragEnd() {
        synchronized(scrollLock) { scrollHeld = false; scrollAccum = 0f; scrollDirection = 0; scrollTouched = true }
    }

    /** 把攒下的手势折算成手动锚点；停手一会儿后放开。 */
    private fun stepManualScroll(wall: Double, fallback: Int) {
        var steps: Int; var started: Boolean; var touched: Boolean
        synchronized(scrollLock) {
            steps = scrollPending; started = scrollStarted; touched = scrollTouched
            scrollPending = 0; scrollStarted = false; scrollTouched = false
        }
        val count = env.lines.size
        if (count == 0) { manualAnchor = -1; return }
        if (started && manualAnchor < 0) manualAnchor = fallback.coerceIn(0, count - 1)
        if (steps != 0) manualAnchor = ((if (manualAnchor >= 0) manualAnchor else fallback) + steps).coerceIn(0, count - 1)
        if (touched || steps != 0) manualResetAt = wall + 1.8
        if (manualAnchor >= 0 && !manualResetAt.isNaN() && wall > manualResetAt && !synchronized(scrollLock) { scrollHeld }) {
            manualAnchor = -1; manualResetAt = Double.NaN
        }
    }

    // -----------------------------------------------------------------------------------------
    // 排版

    private fun tokens(line: FxLine): List<MonetToken> {
        val words = line.words.ifEmpty { synthesizeWords(line.text, line.start, line.end) }
        val out = ArrayList<MonetToken>()
        var cursor = 0
        for (w in words) {
            if (w.text.isEmpty()) continue
            val at = line.text.indexOf(w.text, cursor)
            if (at < 0) continue
            if (at > cursor) {
                val s = line.text.substring(cursor, at)
                out += MonetToken(s, 0.0, 0.0, false, staticGraphemes(s, cursor), cursor)
            }
            out += MonetToken(w.text, w.start, w.end, true, wordGraphemes(w, at), at)
            cursor = at + w.text.length
        }
        if (cursor < line.text.length) {
            val s = line.text.substring(cursor)
            out += MonetToken(s, 0.0, 0.0, false, staticGraphemes(s, cursor), cursor)
        }
        return out
    }

    private fun staticGraphemes(s: String, base: Int): List<FxGrapheme> {
        var o = base
        return splitGraphemes(s).map { g -> FxGrapheme(g, 0.0, 0.0, o).also { o += g.length } }
    }

    /** 折行：pre-wrap + break-words，尽量在空格处断。 */
    private fun wrap(items: List<Pair<Int, String>>, subs: IntArray, paint: Paint, maxW: Float): Triple<List<MonetGlyph>, Int, FloatArray> {
        val n = items.size
        val widths = FloatArray(n) { paint.measureText(items[it].second) }
        val rows = IntArray(n)
        val xs = FloatArray(n)
        var r = 0; var x = 0f; var lineStart = 0
        var i = 0
        while (i < n) {
            val g = items[i].second
            val space = g.isBlank()
            if (g == "\n") { r++; x = 0f; rows[i] = r; i++; lineStart = i; continue }
            if (x == 0f && space && i > lineStart) { rows[i] = r; xs[i] = 0f; i++; lineStart = i; continue }
            if (x + widths[i] > maxW && i > lineStart && !space) {
                var brk = -1
                for (k in i - 1 downTo lineStart) if (items[k].second.isBlank()) { brk = k; break }
                if (brk >= lineStart && brk < i - 1) {
                    r++
                    var nx = 0f
                    for (k in brk + 1 until i) { rows[k] = r; xs[k] = nx; nx += widths[k] }
                    x = nx; lineStart = brk + 1
                } else { r++; x = 0f; lineStart = i }
            }
            rows[i] = r; xs[i] = x; x += widths[i]; i++
        }
        val rowCount = if (n == 0) 1 else r + 1
        val rowW = FloatArray(rowCount)
        val glyphs = ArrayList<MonetGlyph>(n)
        for (k in 0 until n) {
            glyphs += MonetGlyph(items[k].first, subs[k], items[k].second, rows[k], xs[k], widths[k])
            if (!items[k].second.isBlank()) rowW[rows[k]] = max(rowW[rows[k]], xs[k] + widths[k])
        }
        return Triple(glyphs, rowCount, rowW)
    }

    private fun tracksFor(line: FxLine): List<MonetTrack> {
        val texts = ArrayList<String>()
        val mode = env.subtitleMode
        if (mode == FxSubtitleMode.TRANSLATION || mode == FxSubtitleMode.BOTH) line.translation?.trim()?.takeIf(::hasReadableText)?.let { texts += it }
        if (mode == FxSubtitleMode.ROMANIZATION || mode == FxSubtitleMode.BOTH) line.romanization?.trim()?.takeIf(::hasReadableText)?.let { texts += it }
        return texts.mapIndexed { i, text ->
            val secondary = i > 0
            val fs = if (secondary) translationFont * .88f else translationFont
            val weight = if (secondary) 400 else 500
            trackPaint.textSize = fs
            trackPaint.typeface = FxFonts.typeface(theme.fontStyle, weight, false)
            val rows = wrapText(text, trackPaint, measureW, 2)
            MonetTrack(rows, fs, fs * 1.28f,
                if (secondary) fs * .25f else max(fs * .45f, 7 * css), max(fs * .18f, 5 * css),
                if (secondary) .68f * .82f else .68f, weight)
        }
    }

    private fun layout(line: FxLine, active: Boolean): MonetLineLayout {
        val key = (line.index.toLong() shl 1) or (if (active) 1L else 0L)
        return layouts.getOrPut(key) {
            if (layouts.size > 40) layouts.clear()
            val toks = tokens(line)
            val items = ArrayList<Pair<Int, String>>()
            val subList = ArrayList<Int>()
            toks.forEachIndexed { ti, tok -> tok.graphemes.forEachIndexed { gi, g -> items += ti to g.text; subList += gi } }
            lyricPaint.textSize = lyricFont
            val (glyphs, rows, rowW) = wrap(items, subList.toIntArray(), lyricPaint, measureW)
            val limit = if (active) 14 else 2
            MonetLineLayout(toks, glyphs, rows, min(rows, limit), lyricFont * 1.18f,
                max(lyricFont * .16f, 8 * css), max(lyricFont * .34f, 14 * css), rowW,
                if (active) tracksFor(line) else emptyList())
        }
    }

    // -----------------------------------------------------------------------------------------

    private fun statusOf(line: FxLine, index: Int, activeIndex: Int, time: Double): MonetStatus = when {
        index == activeIndex || (activeIndex < 0 && time >= line.start && time <= line.end) -> MonetStatus.ACTIVE
        time > line.end || (activeIndex >= 0 && index < activeIndex) -> MonetStatus.PASSED
        else -> MonetStatus.WAITING
    }

    private class Tone(val opacity: Float, val scale: Float, val blur: Float, val baseColor: Int)

    private fun tone(status: MonetStatus, offset: Int): Tone {
        if (status == MonetStatus.ACTIVE) return Tone(1f, 1f, 0f, withAlpha(theme.primary, .34f))
        val d = max(abs(offset), 1)
        val waiting = status == MonetStatus.WAITING
        return Tone(
            if (waiting) (.72f - (d - 1) * .18f).coerceIn(.36f, .72f) else (.52f - (d - 1) * .12f).coerceIn(.28f, .52f),
            (inactiveScale * .9f.pow(d - 1)).coerceIn(.68f, .92f),
            if (waiting) (if (d == 1) .7f else 1.8f + (d - 2) * .8f) else 1.1f + (d - 1) * .7f,
            withAlpha(theme.primary, if (waiting) .46f else .36f),
        )
    }

    private fun spring(p0: Float, v0: Float, target: Float, dt: Float, k: Float, c: Float, m: Float): Pair<Float, Float> {
        var p = p0; var v = v0
        val steps = max(1, (dt / (1f / 120f)).toInt() + 1)
        val h = dt / steps
        repeat(steps) { val a = (-k * (p - target) - c * v) / m; v += a * h; p += v * h }
        return p to v
    }

    private fun intro(wall: Double, delay: Double, duration: Double): Float {
        if (env.preview || env.reduceMotion || introWall.isNaN()) return 1f
        return POSTER_EASE.ease(((wall - introWall - delay) / duration).toFloat())
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val time = frame.time
        val wall = frame.wallTime
        if (introWall.isNaN()) introWall = wall
        if (time < .1 && lastTime > 2.0) { introWall = wall; states.clear() }
        val dt = if (lastWall.isNaN()) 0f else (wall - lastWall).toFloat().coerceIn(0f, .1f)
        val jumped = abs(time - lastTime) > max(1.5, dt * 4.0) && !lastWall.isNaN()
        if (jumped) states.clear()
        lastWall = wall
        lastTime = time
        hitRects.clear()

        val bottomLimit = env.safe.bottom - env.chromeBottom
        val audioH = 40f * css
        val audioTop = bottomLimit - audioH
        val chromeTop = if (showAudio) audioTop - 8 * css else bottomLimit

        // --- 抬头：歌手 / 竖线 / 标题 / 专辑 ---
        val artistSize = (1.8f * vwCss).coerceIn(16f, 28.8f * lss) * css
        val titleSize = (3.3f * vwCss).coerceIn(23.2f, 44.8f * lss) * css
        artistPaint.textSize = artistSize
        titlePaint.textSize = titleSize
        val portraitBleed = if (showPortrait && squarePortrait) max(0f, .35135f * portraitInnerW - 48 * css) else 0f
        val headerW = max(192f * css, contentW - portraitBleed - abs(min(0f, portraitOffset)))
        val titleRows = wrapText(env.song.title?.takeIf { it.isNotBlank() } ?: "Monet", titlePaint, headerW, 2)
        val artistLineH = artistSize * 1.5f
        val titleLineH = titleSize * 1.06f
        val headerH = artistLineH + 6 * css + 56 * css + 12 * css + titleRows.size * titleLineH + 4 * css + 20 * css + 24 * css
        val capsuleH = if (showDescription) 16 * css + 34 * css else 0f
        val railMaxH = max(520f * lss * css, lyricFont * 1.18f * 7)
        val available = chromeTop - (env.safe.top + padY) - padY
        val railH = min((52f * vhCss * css).coerceIn(280f * css, railMaxH), max(200f * css, available - headerH - capsuleH))
        val blockH = headerH + railH
        val colTop = env.safe.top + padY
        val top = if (showDescription) colTop else colTop + max(0f, (available - blockH) / 2f)
        val alignRight = mirrored
        val ax = if (alignRight) contentRight else contentLeft

        var y = top
        // 歌手
        run {
            val p = intro(wall, .15, 1.2)
            val c = canvas.save()
            canvas.translate(-30f * css * side * (1 - p), -10f * css * (1 - p))
            artistPaint.color = withAlpha(theme.primary, .96f * p)
            val text = ellipsize(env.song.artist?.takeIf { it.isNotBlank() } ?: "Monet", artistPaint, headerW)
            val w = artistPaint.measureText(text)
            val fm = artistPaint.fontMetrics
            canvas.drawText(text, if (alignRight) ax - w else ax, y + (artistLineH - (fm.descent - fm.ascent)) / 2 - fm.ascent, artistPaint)
            canvas.restoreToCount(c)
        }
        y += artistLineH + 6 * css
        // 竖线
        run {
            val p = intro(wall, .5, 1.5)
            if (p > 0f) {
                val h = 56f * css * p
                val x = if (alignRight) ax - css else ax
                fill.shader = LinearGradient(0f, y, 0f, y + 56f * css, withAlpha(theme.primary, .72f), withAlpha(theme.primary, 0f), Shader.TileMode.CLAMP)
                rect.set(x, y, x + css, y + h)
                canvas.drawRoundRect(rect, css / 2, css / 2, fill)
                fill.shader = null
            }
        }
        y += 56 * css + 12 * css
        // 标题 + 专辑
        run {
            val p = intro(wall, .3, 1.3)
            val c = canvas.save()
            canvas.translate(-40f * css * side * (1 - p), 0f)
            val fm = titlePaint.fontMetrics
            for ((i, row) in titleRows.withIndex()) {
                val w = titlePaint.measureText(row)
                val bx = if (alignRight) ax - w else ax
                val by = y + i * titleLineH + (titleLineH - (fm.descent - fm.ascent)) / 2 - fm.ascent
                titlePaint.color = withAlpha(theme.background, .28f * p)
                drawBlurredText(canvas, row, bx, by + 14 * css, titlePaint, 18 * css)
                titlePaint.color = withAlpha(theme.primary, p)
                canvas.drawText(row, bx, by, titlePaint)
            }
            val ay = y + titleRows.size * titleLineH + 4 * css
            albumPaint.color = withAlpha(theme.secondary, .84f * p)
            val album = ellipsize((env.song.album?.takeIf { it.isNotBlank() } ?: "Monet").uppercase(), albumPaint, headerW)
            val afm = albumPaint.fontMetrics
            val aw = albumPaint.measureText(album)
            canvas.drawText(album, if (alignRight) ax - aw else ax, ay + (20 * css - (afm.descent - afm.ascent)) / 2 - afm.ascent, albumPaint)
            canvas.restoreToCount(c)
        }
        y += titleRows.size * titleLineH + 4 * css + 20 * css + 24 * css

        // --- 歌词轨 ---
        run {
            val p = intro(wall, .65, 1.2)
            val railLeft = monetTextLeft(contentLeft, contentRight, railContentW, alignRight)
            val c = canvas.save()
            canvas.translate(0f, 20f * css * (1 - p))
            drawRail(canvas, frame, railLeft, y, railH, p, dt, wall)
            canvas.restoreToCount(c)
        }

        // --- 描述胶囊 ---
        if (showDescription) {
            val p = intro(wall, .95, 1.0)
            val label = (theme.name.takeIf { it.isNotBlank() } ?: "Monet").uppercase()
            capsulePaint.textSize = 12f * css
            val tw = capsulePaint.measureText(label)
            val w = 16 * css + 10 * css + 12 * css + tw + 16 * css
            val h = 34f * css
            val by = chromeTop - h
            val bx = if (alignRight) ax - w else ax
            val c = canvas.save()
            val s = lerp(.9f, 1f, p)
            canvas.translate(0f, 10f * css * (1 - p))
            canvas.scale(s, s, bx + w / 2, by + h / 2)
            rect.set(bx, by, bx + w, by + h)
            fill.color = withAlpha(theme.background, .18f * p)
            canvas.drawRoundRect(rect, h / 2, h / 2, fill)
            stroke.strokeWidth = css
            stroke.color = withAlpha(theme.primary, .16f * p)
            canvas.drawRoundRect(rect, h / 2, h / 2, stroke)
            fill.color = withAlpha(theme.accent, p)
            canvas.drawCircle(bx + 16 * css + 5 * css, by + h / 2, 5 * css, fill)
            capsulePaint.color = withAlpha(theme.primary, .9f * p)
            val fm = capsulePaint.fontMetrics
            canvas.drawText(label, bx + 16 * css + 10 * css + 12 * css, by + h / 2 - (fm.ascent + fm.descent) / 2, capsulePaint)
            canvas.restoreToCount(c)
        }

        // --- 肖像 ---
        if (showPortrait) drawPortrait(canvas, wall)

        // --- 频谱 ---
        if (showAudio) {
            val p = intro(wall, .8, 1.2)
            val w = min(450f * css, env.width * .55f) - padX * 2
            val left = if (mirrored) env.width - padX - w else padX
            val c = canvas.save()
            canvas.translate(0f, 15f * css * (1 - p))
            drawAudio(canvas, frame, left, audioTop, w, audioH, p, wall)
            canvas.restoreToCount(c)
        }
    }

    // -----------------------------------------------------------------------------------------

    private fun drawRail(canvas: Canvas, frame: FxFrame, left: Float, top: Float, height: Float, alphaIn: Float, dt: Float, wall: Double) {
        val lines = env.lines
        if (lines.isEmpty() || alphaIn <= 0f) return
        val time = frame.time
        val activeIndex = frame.lineIndex
        val upcoming = lines.indexOfFirst { it.start > time }
        val recent = lines.indexOfLast { it.end <= time }
        val auto = when { activeIndex >= 0 -> activeIndex; upcoming >= 0 -> upcoming; else -> recent }
        stepManualScroll(wall, if (activeIndex >= 0) activeIndex else max(0, auto))
        val manual = manualAnchor >= 0
        val anchor = if (manual) manualAnchor else auto
        if (anchor < 0) return
        // 手动翻的时候前后各露 4 行（buildScrollableRailEntries），平时 2 行
        val reach = if (manual) 4 else 2
        val from = max(0, anchor - reach)
        val to = min(lines.size - 1, anchor + reach)

        // 目标位置
        class Entry(val index: Int, val status: MonetStatus, val tone: Tone, val layout: MonetLineLayout, var y: Float = 0f) {
            val scaled get() = layout.height * tone.scale
        }
        val entries = (from..to).map { i ->
            val st = statusOf(lines[i], i, activeIndex, time)
            Entry(i, st, tone(st, i - anchor), layout(lines[i], st == MonetStatus.ACTIVE))
        }
        fun gap(a: Entry, b: Entry) = if (a.status == MonetStatus.ACTIVE || b.status == MonetStatus.ACTIVE)
            max(18f * css, lyricFont * .49f) else max(14f * css, lyricFont * .38f)
        val ai = entries.indexOfFirst { it.index == anchor }.coerceAtLeast(0)
        entries[ai].y = height * .46f - entries[ai].scaled / 2
        for (k in ai + 1 until entries.size) entries[k].y = entries[k - 1].y + entries[k - 1].scaled + gap(entries[k - 1], entries[k])
        for (k in ai - 1 downTo 0) entries[k].y = entries[k + 1].y - entries[k].scaled - gap(entries[k], entries[k + 1])

        val snap = dt == 0f || env.reduceMotion
        val live = entries.mapTo(HashSet()) { it.index }
        // 退场
        val iter = states.values.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            if (s.index !in live) {
                if (snap) { iter.remove(); continue }
                if (s.exitWall.isNaN()) { s.exitWall = wall; s.exitDir = if (s.status == MonetStatus.PASSED || s.index < anchor) -1f else 1f }
                if (wall - s.exitWall > .2) iter.remove()
            } else s.exitWall = Double.NaN
        }

        // 轨道遮罩：上下 11% / 12% 渐隐
        rect.set(left - glowBuffer, top, left + railContentW + glowBuffer, top + height)
        val layer = canvas.saveLayer(rect, null)
        val originX = if (mirrored) left + railContentW else left

        for (e in entries) {
            val s = states.getOrPut(e.index) {
                MonetLineState(e.index).also { n ->
                    if (snap || manual) { n.y = e.y; n.scale = e.tone.scale; n.opacity = e.tone.opacity; n.blur = e.tone.blur; n.fromOpacity = n.opacity; n.toOpacity = n.opacity; n.fromBlur = n.blur; n.toBlur = n.blur }
                    else {
                        val off = if (e.index - anchor >= 0) 34f * css else -34f * css
                        n.y = e.y + off; n.scale = e.tone.scale * .98f; n.opacity = 0f; n.blur = 5f
                        n.fromOpacity = 0f; n.toOpacity = 0f; n.fromBlur = 5f; n.toBlur = 5f
                    }
                }
            }
            if (s.status != e.status) s.trackAppear = if (e.status == MonetStatus.ACTIVE) wall else Double.NaN
            s.status = e.status
            if (snap) {
                s.y = e.y; s.vy = 0f; s.scale = e.tone.scale; s.vScale = 0f
                s.opacity = e.tone.opacity; s.blur = e.tone.blur; s.toOpacity = s.opacity; s.toBlur = s.blur
            } else {
                spring(s.y, s.vy, e.y, dt, 142f, 28f, .82f).let { (p, v) -> s.y = p; s.vy = v }
                spring(s.scale, s.vScale, e.tone.scale, dt, 150f, 30f, .78f).let { (p, v) -> s.scale = p; s.vScale = v }
                if (s.toOpacity != e.tone.opacity) { s.fromOpacity = s.opacity; s.toOpacity = e.tone.opacity; s.opacityAt = wall }
                if (s.toBlur != e.tone.blur) { s.fromBlur = s.blur; s.toBlur = e.tone.blur; s.blurAt = wall }
                s.opacity = lerp(s.fromOpacity, s.toOpacity, TONE_EASE.ease(((wall - s.opacityAt) / .28).toFloat()))
                s.blur = lerp(s.fromBlur, s.toBlur, TONE_EASE.ease(((wall - s.blurAt) / .32).toFloat()))
            }
            s.height = e.layout.height
            drawLine(canvas, lines[e.index], e.status, e.tone, e.layout, s, left, top, originX, time, wall, alphaIn, 0f, 0f)
            val sy = top + s.y
            hitRects += RectF(left, sy, left + railContentW, sy + e.layout.height * s.scale) to e.index
        }
        // 退场中的行
        for (s in states.values) if (!s.exitWall.isNaN()) {
            val p = TONE_EASE.ease(((wall - s.exitWall) / .2).toFloat())
            val line = lines.getOrNull(s.index) ?: continue
            val st = s.status
            val lay = layout(line, st == MonetStatus.ACTIVE)
            drawLine(canvas, line, st, tone(st, 3), lay, s, left, top, originX, time, wall, alphaIn * (1 - p), s.exitDir * 38f * css * p, lerp(s.blur, 6f, p))
        }

        maskPaint.shader = LinearGradient(0f, top, 0f, top + height,
            intArrayOf(0, -0x1000000, -0x1000000, 0), floatArrayOf(0f, .11f, .88f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(rect, maskPaint)
        maskPaint.shader = null
        canvas.restoreToCount(layer)
    }

    private fun wordColor(line: FxLine, tok: MonetToken, fallback: Int): Int {
        if (!keywordColoring || theme.wordColors.isEmpty()) return fallback
        val ranges = colorRanges.getOrPut(line.index) {
            if (colorRanges.size > 60) colorRanges.clear()
            wordColorRanges(line.text, theme.wordColors)
        }
        return ranges.colorAt(tok.offset, tok.offset + tok.text.length) ?: fallback
    }

    private fun glowOf(time: Double, start: Double, end: Double, lineEnd: Double): Float {
        if (time <= start) return 0f
        val rise = max(.001, end - start) * 1.18
        val peak = start + rise
        val tail = max(lineEnd, end + 1.05)
        if (time <= peak) { val p = clamp01(((time - start) / rise).toFloat()); return p * p * (3 - 2 * p) }
        val r = 1 - clamp01(((time - peak) / max(.18, tail - peak)).toFloat())
        return r * r * (3 - 2 * r)
    }

    private fun drawLine(
        canvas: Canvas, line: FxLine, status: MonetStatus, tone: Tone, lay: MonetLineLayout, s: MonetLineState,
        left: Float, top: Float, originX: Float, time: Double, wall: Double, alphaIn: Float, extraY: Float, blurOverride: Float,
    ) {
        val alpha = s.opacity * alphaIn
        if (alpha <= .004f) return
        val active = status == MonetStatus.ACTIVE
        val y0 = top + s.y + extraY
        val c = canvas.save()
        canvas.scale(s.scale, s.scale, originX, y0)
        val blur = (if (blurOverride > 0f) blurOverride else s.blur) * css * 2f

        // 合唱：当前行背后一团放射状的强调色
        if (line.isChorus && active) {
            val cx = left + railContentW / 2
            val cy = y0 + lay.height / 2
            val rx = railContentW / 2
            val ry = lay.height / 2 + 56 * css
            fill.shader = RadialGradient(0f, 0f, 1f,
                intArrayOf(withAlpha(theme.accent, .14f), withAlpha(theme.accent, .12f), withAlpha(theme.accent, .085f), withAlpha(theme.accent, .05f), withAlpha(theme.accent, .022f), withAlpha(theme.accent, .007f), 0),
                floatArrayOf(0f, .15f, .35f, .55f, .72f, .87f, 1f), Shader.TileMode.CLAMP).also {
                matrix.setScale(rx, ry); matrix.postTranslate(cx, cy); it.setLocalMatrix(matrix)
            }
            fill.alpha = (alpha * 255).toInt()
            canvas.drawRect(cx - rx, cy - ry, cx + rx, cy + ry, fill)
            fill.shader = null
            fill.alpha = 255
        }

        lyricPaint.textSize = lyricFont
        val fm = lyricPaint.fontMetrics
        val baseOff = (lay.lineH - (fm.descent - fm.ascent)) / 2 - fm.ascent
        val textTop = y0 + lay.padTop
        val chorusAccent = if (line.isChorus) mixColor(accentInk, theme.accent, .48f) else accentInk
        val lineEnd = line.renderEnd
        val edge = (lyricFont * .45f).coerceIn(6f * css, 16f * css)

        fun rowX(row: Int) = if (mirrored) left + railContentW - lay.rowWidths[row] else left

        // 每个 token 画一次：先光晕、再底色、最后扫色
        for ((ti, tok) in lay.tokens.withIndex()) {
            val tokColor = if (tok.timed) wordColor(line, tok, chorusAccent) else tone.baseColor
            val glyphs = lay.glyphs.filter { it.token == ti && it.row < lay.visibleRows && !it.text.isBlank() }
            if (glyphs.isEmpty()) continue
            val glow = if (tok.timed && (active || status == MonetStatus.PASSED)) glowOf(time, tok.start, tok.end, lineEnd) else 0f
            val wordPassed = tok.timed && ((active && time > tok.end) || status == MonetStatus.PASSED)
            val base = if (wordPassed) tokColor else tone.baseColor
            val progress = if (active && tok.timed) clamp01(((time - tok.start) / max(.001, tok.end - tok.start)).toFloat()) else 0f
            // 同一行的连续字素合成一段
            var gi = 0
            while (gi < glyphs.size) {
                val row = glyphs[gi].row
                val sb = StringBuilder()
                val x0 = glyphs[gi].x
                var x1 = x0
                val startGi = gi
                while (gi < glyphs.size && glyphs[gi].row == row) { sb.append(glyphs[gi].text); x1 = glyphs[gi].x + glyphs[gi].width; gi++ }
                val text = sb.toString()
                val bx = rowX(row) + x0
                val by = textTop + row * lay.lineH + baseOff
                if (glow > .01f) {
                    val inner = lyricFont * (if (line.isChorus) .45f else .28f)
                    val outer = lyricFont * (if (line.isChorus) .9f else .65f)
                    drawTextGlow(canvas, text, bx, by, lyricPaint, withAlpha(tokColor, if (line.isChorus) 1f else .88f), inner * .85f, outer * .85f, glow * alpha)
                }
                lyricPaint.color = mulAlpha(base, alpha)
                if (blur >= 1f) drawBlurredText(canvas, text, bx, by, lyricPaint, blur) else canvas.drawText(text, bx, by, lyricPaint)
                // 扫色：按字素时间推进填充宽度，带一段柔边
                if (active && tok.timed && progress > 0f && !wordPassed) {
                    val segStart = glyphs[startGi]
                    var filled = 0f
                    for (k in startGi until gi) {
                        val g = glyphs[k]
                        val gr = tok.graphemes.getOrNull(g.sub)
                        val gs = max(tok.start, gr?.start ?: tok.start)
                        val ge = max(gs, gr?.end ?: tok.end)
                        val f = when { time <= gs -> 0f; time >= ge -> 1f; else -> ((time - gs) / max(.001, ge - gs)).toFloat() }
                        filled += g.width * f
                        if (f < 1f) break
                    }
                    val full = x1 - x0
                    if (filled > 0f && full > 0f) {
                        val sweepEnd = filled + edge * clamp01(filled / full)
                        val solid = max(sweepEnd - edge, 0f)
                        val feather = max(sweepEnd - edge * .55f, 0f)
                        val fillColor = mulAlpha(mixColor(tone.baseColor, tokColor, min(progress, 1f)), alpha)
                        val sx = rowX(row) + segStart.x
                        lyricPaint.shader = LinearGradient(sx, 0f, sx + max(sweepEnd, .01f), 0f,
                            intArrayOf(fillColor, fillColor, mulAlpha(fillColor, .92f), fillColor and 0x00ffffff),
                            floatArrayOf(0f, (solid / max(sweepEnd, .01f)).coerceIn(0f, 1f), (feather / max(sweepEnd, .01f)).coerceIn(0f, 1f), 1f),
                            Shader.TileMode.CLAMP)
                        lyricPaint.color = -0x1000000
                        canvas.drawText(text, bx, by, lyricPaint)
                        lyricPaint.shader = null
                    }
                }
            }
        }
        // 翻译 / 音译：只跟着当前行
        if (lay.tracks.isNotEmpty()) {
            var ty = y0 + lay.textHeight
            val appear = if (s.trackAppear.isNaN()) 1f else 0f
            for ((i, tr) in lay.tracks.withIndex()) {
                val p = if (appear == 1f) 1f else TONE_EASE.ease(((wall - s.trackAppear - i * .04) / .28).toFloat())
                trackPaint.textSize = tr.fontPx
                trackPaint.typeface = FxFonts.typeface(theme.fontStyle, tr.weight, false)
                trackPaint.color = withAlpha(theme.primary, tr.alpha * alpha * p)
                val tfm = trackPaint.fontMetrics
                var ry = ty + tr.padTop + 8 * css * (1 - p)
                for (row in tr.text) {
                    val w = trackPaint.measureText(row)
                    val x = if (mirrored) left + railContentW - w else left
                    canvas.drawText(row, x, ry + (tr.lineH - (tfm.descent - tfm.ascent)) / 2 - tfm.ascent, trackPaint)
                    ry += tr.lineH
                }
                ty += tr.height
            }
        }
        canvas.restoreToCount(c)
    }

    // -----------------------------------------------------------------------------------------

    private fun drawPortrait(canvas: Canvas, wall: Double) {
        val cover = env.song.cover ?: return
        val shader = coverShader ?: return
        val p = intro(wall, .25, 1.6)
        if (p <= 0f) return
        val colLeftP = if (mirrored) rowLeft else rowLeft + rowW - portraitColW
        // 外框 px-3 + 靠内侧的 pr / pl；lg 以上贴边
        val sidePad = when { widthCss >= 1280 -> 48f; widthCss >= 1024 -> 40f; widthCss >= 640 -> 32f; else -> 20f } * css
        val boxW = min(portraitInnerW, portraitColW - 12 * css - sidePad)
        val boxLeft = if (mirrored) colLeftP + sidePad else colLeftP + portraitColW - sidePad - boxW
        val w: Float; val h: Float; val x: Float
        if (squarePortrait) {
            w = boxW * 1.35135f; h = w
            x = if (mirrored) boxLeft else boxLeft - boxW * .35135f
        } else {
            w = boxW; h = boxW / .74f; x = boxLeft
        }
        val midY = (env.safe.top + env.safe.bottom - env.chromeBottom) / 2f
        val yTop = midY - h / 2
        val c = canvas.save()
        // 进场：从外侧滑入、微缩、轻转
        canvas.translate(portraitOffset + 50f * css * side * (1 - p), 0f)
        val sc = lerp(.95f, 1f, p)
        canvas.scale(sc, sc, x + w / 2, yTop + h / 2)
        canvas.rotate(side * (1 - p), x + w / 2, yTop + h / 2)
        if (theme.intensity == FxIntensity.CHAOTIC && !env.reduceMotion) {
            // 9 秒一圈的缓慢漂浮（y 0,-18,0,18 / x 0,-9,0,9 / 转 0,1.2,0,-1.2）
            val ph = (((wall - introWall - .2) / 9.0) % 1.0).toFloat().let { if (it < 0) it + 1 else it }
            val s4 = sin(ph * 2 * Math.PI).toFloat()
            canvas.translate(-9f * css * s4, -18f * css * s4)
            canvas.rotate(1.2f * s4, x + w / 2, yTop + h / 2)
        }
        val alpha = p
        if (squarePortrait) {
            val r = 32f * css
            rect.set(x, yTop, x + w, yTop + h)
            fill.setShadowLayer(40 * css, 0f, 36 * css, withAlpha(theme.background, .45f * alpha))
            fill.color = withAlpha(theme.primary, .08f * alpha)
            canvas.drawRoundRect(rect, r, r, fill)
            fill.setShadowLayer(21 * css, 0f, 20 * css, withAlpha(theme.accent, .22f * alpha))
            canvas.drawRoundRect(rect, r, r, fill)
            fill.clearShadowLayer()
            drawCover(canvas, cover.width, cover.height, shader, rect, r, alpha)
        } else {
            val r = 34.4f * css
            rect.set(x, yTop, x + w, yTop + h)
            fill.setShadowLayer(30 * css, 0f, 24 * css, withAlpha(theme.background, .35f * alpha))
            fill.color = withAlpha(theme.background, .15f * alpha)
            canvas.drawRoundRect(rect, r, r, fill)
            fill.clearShadowLayer()
            stroke.strokeWidth = css
            stroke.color = withAlpha(theme.primary, .1f * alpha)
            canvas.drawRoundRect(rect, r, r, stroke)
            val inner = RectF(x + 6 * css, yTop + 6 * css, x + w - 6 * css, yTop + h - 6 * css)
            drawCover(canvas, cover.width, cover.height, shader, inner, 29.6f * css, alpha)
        }
        canvas.restoreToCount(c)
    }

    private fun drawCover(canvas: Canvas, bw: Int, bh: Int, shader: BitmapShader, dst: RectF, radius: Float, alpha: Float) {
        // object-cover：按短边铺满、居中裁切
        val s = max(dst.width() / bw, dst.height() / bh)
        matrix.setScale(s, s)
        matrix.postTranslate(dst.centerX() - bw * s / 2, dst.centerY() - bh * s / 2)
        shader.setLocalMatrix(matrix)
        fill.shader = shader
        fill.alpha = (alpha * 255).toInt()
        canvas.drawRoundRect(dst, radius, radius, fill)
        fill.shader = null
        fill.alpha = 255
    }

    // -----------------------------------------------------------------------------------------

    private val anchorsBuf = FloatArray(11)

    private fun profile(bands: FloatArray, idx: Float): Float {
        val (bass, lowMid, mid, vocal, treble) = bands
        val a = anchorsBuf
        a[0] = bass * 1.08f; a[1] = bass * .96f; a[2] = bass * .74f + lowMid * .26f; a[3] = lowMid
        a[4] = lowMid * .58f + mid * .42f; a[5] = mid; a[6] = mid * .42f + vocal * .58f; a[7] = vocal
        a[8] = vocal * .48f + treble * .52f; a[9] = treble; a[10] = treble * .82f
        for (k in a.indices) a[k] = clamp01(a[k])
        val ci = clamp01(idx)
        val scaled = log10(1 + ci * 9) * (a.size - 1)
        val lo = floor(scaled).toInt().coerceIn(0, a.size - 1)
        val hi = min(lo + 1, a.size - 1)
        val v = a[lo] + (a[hi] - a[lo]) * (scaled - lo)
        val contour = .92f + sin(ci * Math.PI * 3.4 - Math.PI * .3).toFloat() * .08f + sin(ci * Math.PI * 9.2 + Math.PI * .2).toFloat() * .035f
        return clamp01(v * contour)
    }

    private fun drawAudio(canvas: Canvas, frame: FxFrame, left: Float, top: Float, width: Float, height: Float, alpha: Float, wall: Double) {
        if (width <= 0f || alpha <= 0f) return
        val a = frame.audio
        val static = env.preview
        val bands = floatArrayOf(a.bass, a.lowMid, a.mid, a.vocal, a.treble)
        val energy = a.power.coerceIn(.08f, 1f)
        val count = 72
        val ink = LinearGradient(left, 0f, left + width, 0f,
            intArrayOf(withAlpha(theme.primary, .72f * alpha), withAlpha(theme.primary, .94f * alpha), withAlpha(theme.primary, .72f * alpha)),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        val ms = wall * 1000
        if (lineAudio) {
            path.rewind()
            var px = 0f; var py = 0f
            for (i in 0 until count) {
                val si = i / (count - 1f)
                val x = left + si * width
                val env0 = sin(si * Math.PI).toFloat()
                val amp = if (static) .12f + (sin(i * .35f) * .5f + .5f) * .42f
                else energy * .04f + profile(bands, si) * .8f + (sin(i * .24 + ms * .004) * .08 + sin(i * .68 + ms * .0028) * .05).toFloat() * .04f
                val y = top + height - max(0f, height * amp * env0)
                if (i == 0) path.moveTo(x, y) else path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
                px = x; py = y
            }
            path.lineTo(px, py)
            val area = Path(path).apply { lineTo(left + width, top + height); lineTo(left, top + height); close() }
            fill.shader = LinearGradient(0f, top, 0f, top + height, withAlpha(theme.primary, .24f * alpha), withAlpha(theme.primary, 0f), Shader.TileMode.CLAMP)
            canvas.drawPath(area, fill)
            fill.shader = null
            stroke.shader = ink
            stroke.strokeWidth = 2f * css
            stroke.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(path, stroke)
            stroke.shader = null
        } else {
            val gap = width / count
            fill.shader = ink
            for (i in 0 until count) {
                val si = i / (count - 1f)
                val env0 = sin(si * Math.PI).toFloat()
                val barH = if (static) height * (.02f + (.12f + (sin(i * .35f) * .5f + .5f) * .42f) * .8f * env0)
                else {
                    val pulse = (sin(i * .45 + ms * .006) * .5 + .5).toFloat()
                    height * (.02f + (energy * .04f + profile(bands, si) * .82f + pulse * .02f) * env0)
                }
                val x = left + i * gap + gap * .14f
                canvas.drawRect(x, top + height - barH, x + max(1.35f * css, gap * .34f), top + height, fill)
            }
            fill.shader = null
        }
    }

    override fun lineAt(x: Float, y: Float, frame: FxFrame): Int? =
        hitRects.firstOrNull { it.first.contains(x, y) }?.second

    override fun release() {
        layouts.clear(); states.clear(); hitRects.clear()
    }
}
