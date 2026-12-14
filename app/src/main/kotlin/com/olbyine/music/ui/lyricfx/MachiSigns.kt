// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景招牌的 Canvas 画法：广告塔字面的排版与逐字点亮（engine/boardLayout.ts）、字面（上半未唱、下半唱到，
// engine/signRaster.ts 的 paintMachiBoard）、LED 跑马灯字条（paintMachiLedStrip），便利店的店招、立柱灯箱、玻璃海报、
// 窗内霓虹、屋顶 logo、A 字立牌（konbiniSignPaint.ts）。
// 上游的招牌图标来自主题的 lucide 图标；这里没有那套图标数据，换成自己画的三个小图标（音符、星、心），按序号轮流用。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal const val MACHI_REFERENCE_PX = 100f

internal class MachiFont(val theme: FxTheme, val weight: Int) {
    fun paint(px: Float, weight: Int = this.weight): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FxFonts.typeface(theme.fontStyle, weight)
        textSize = px
    }
}

/** 按参考字号量字宽（带缓存）。 */
internal class MachiMeasure(font: MachiFont) {
    private val paint = font.paint(MACHI_REFERENCE_PX)
    private val cache = HashMap<String, Float>()
    operator fun invoke(text: String): Float {
        if (text.isEmpty()) return 0f
        return cache.getOrPut(text) { if (cache.size > 4000) cache.clear(); paint.measureText(text) }
    }
}

// ---------------------------------------------------------------------------------------------
// 字面排版

internal class MachiBoardGlyph(val text: String, val offset: Int, val x0: Float, val x1: Float, val start: Double, val end: Double)
internal class MachiBoardRow(val glyphs: List<MachiBoardGlyph>, val fontPx: Float, val centerY: Float, val top: Float, val bottom: Float)
internal class MachiBoardLayout(val fontPx: Float, val rows: List<MachiBoardRow>, val width: Float, val height: Float)

private class BGlyph(val text: String, val offset: Int, val start: Double, val end: Double)
private class BToken(val glyphs: MutableList<BGlyph> = ArrayList())

private val STICKY_PUNCTUATION = Regex("^[，。、！？；：,.!?;:」』）)\\]】〉》…~～ー]+$")
private const val SINGLE_ROW_FILL = .56f
private const val LINE_GAP = 1.22f
private val ROW_PENALTY = floatArrayOf(1f, .94f, .84f)

private fun tokenize(line: FxLine): List<BToken> {
    val tokens = ArrayList<BToken>()
    var current: BToken? = null
    for (g in lineGraphemes(line)) {
        val glyph = BGlyph(g.text, g.offset, g.start, g.end)
        val space = g.text.isBlank()
        if (STICKY_PUNCTUATION.matches(g.text) && tokens.isNotEmpty() && current == null) { tokens.last().glyphs += glyph; continue }
        if (isCjk(g.text)) {
            current?.let { tokens += it }
            current = null
            tokens += BToken(mutableListOf(glyph))
            continue
        }
        val cur = current ?: BToken().also { current = it }
        cur.glyphs += glyph
        if (space) { tokens += cur; current = null }
    }
    current?.let { tokens += it }
    return tokens.filter { it.glyphs.isNotEmpty() }
}

private fun tokenText(t: BToken) = t.glyphs.joinToString("") { it.text }
private fun rowWidth(tokens: List<BToken>, measure: MachiMeasure) = measure(tokens.joinToString("") { tokenText(it) }.trimEnd())

private fun splitRows(tokens: List<BToken>, rows: Int, measure: MachiMeasure): List<List<BToken>> {
    if (rows <= 1 || tokens.size <= 1) return listOf(tokens)
    val target = rowWidth(tokens, measure) / rows
    val result = ArrayList<List<BToken>>()
    var current = ArrayList<BToken>()
    tokens.forEachIndexed { index, token ->
        val remainingRows = rows - result.size
        val remainingTokens = tokens.size - index
        val next = ArrayList(current).apply { add(token) }
        if (current.isNotEmpty() && remainingRows > 1 && rowWidth(next, measure) > target * 1.04f && remainingTokens >= remainingRows - 1) {
            val without = rowWidth(current, measure)
            val withIt = rowWidth(next, measure)
            if (kotlin.math.abs(withIt - target) < kotlin.math.abs(without - target) && remainingTokens > remainingRows - 1) {
                result += next
                current = ArrayList()
                return@forEachIndexed
            }
            result += current
            current = arrayListOf(token)
            return@forEachIndexed
        }
        current = next
    }
    if (current.isNotEmpty()) result += current
    return result
}

/** 一行歌词在字面上的排版：1–3 行里挑字最大的（行数多扣分）。 */
internal fun layoutMachiBoardLine(line: FxLine, width: Float, height: Float, paddingX: Float, measure: MachiMeasure): MachiBoardLayout {
    val tokens = tokenize(line)
    val usable = width * (1 - paddingX * 2)
    var bestRows: List<List<BToken>>? = null
    var bestFont = 0f
    var bestScore = -1f
    for (rows in 1..3) {
        if (rows > tokens.size) break
        val split = splitRows(tokens, rows, measure)
        val widest = max(1f, split.maxOf { rowWidth(it, measure) })
        val byWidth = usable / widest * MACHI_REFERENCE_PX
        val byHeight = if (rows == 1) height * SINGLE_ROW_FILL else height * .86f / (split.size * LINE_GAP)
        val font = min(byWidth, byHeight)
        val score = font * ROW_PENALTY[split.size - 1]
        if (score > bestScore) { bestScore = score; bestRows = split; bestFont = font }
    }
    val rows = bestRows ?: return MachiBoardLayout(height * .4f, emptyList(), width, height)
    val scale = bestFont / MACHI_REFERENCE_PX
    val lineHeight = bestFont * LINE_GAP
    val firstCenter = height / 2 - lineHeight * rows.size / 2 + lineHeight / 2
    return MachiBoardLayout(bestFont, rows.mapIndexed { r, toks ->
        val glyphs = toks.flatMap { it.glyphs }
        val text = glyphs.joinToString("") { it.text }
        val left = (width - measure(text.trimEnd()) * scale) / 2
        val prefix = StringBuilder()
        val placed = glyphs.map { g ->
            val x0 = left + measure(prefix.toString()) * scale
            prefix.append(g.text)
            MachiBoardGlyph(g.text, g.offset, x0, left + measure(prefix.toString()) * scale, g.start, g.end)
        }
        val cy = firstCenter + r * lineHeight
        MachiBoardRow(placed, bestFont, cy, cy - lineHeight / 2, cy + lineHeight / 2)
    }, width, height)
}

/** 曲名卡：主标题一行（放不下缩字），副标题小一号。 */
internal fun layoutMachiBoardCard(title: String, subtitle: String, width: Float, height: Float, paddingX: Float, measure: MachiMeasure): MachiBoardLayout {
    val usable = width * (1 - paddingX * 2)
    val titleFont = min(height * (if (subtitle.isNotEmpty()) .4f else .5f), usable / max(1f, measure(title)) * MACHI_REFERENCE_PX)
    val subFont = if (subtitle.isNotEmpty()) min(titleFont * .52f, usable / max(1f, measure(subtitle)) * MACHI_REFERENCE_PX) else 0f
    val rows = ArrayList<MachiBoardRow>()
    val total = titleFont * 1.15f + (if (subtitle.isNotEmpty()) subFont * 1.4f else 0f)
    var y = height / 2 - total / 2
    fun row(text: String, px: Float) {
        val w = measure(text) * px / MACHI_REFERENCE_PX
        val left = (width - w) / 2
        val h = px * (if (rows.isEmpty()) 1.15f else 1.4f)
        rows += MachiBoardRow(listOf(MachiBoardGlyph(text, 0, left, left + w, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY)), px, y + h / 2, y, y + h)
        y += h
    }
    row(title, titleFont)
    if (subtitle.isNotEmpty()) row(subtitle, subFont)
    return MachiBoardLayout(titleFont, rows, width, height)
}

/** 时刻 time 每一行亮到的 x（像素）。 */
internal fun machiBoardReveal(layout: MachiBoardLayout, time: Double, out: FloatArray) {
    out.fill(0f)
    layout.rows.forEachIndexed { i, row ->
        if (i >= out.size) return
        var lit = row.glyphs.firstOrNull()?.x0 ?: 0f
        for (g in row.glyphs) {
            if (time >= g.end) { lit = g.x1; continue }
            if (time > g.start) {
                val span = max(1e-3, g.end - g.start)
                lit = g.x0 + (g.x1 - g.x0) * min(1.0, (time - g.start) / span).toFloat()
            }
            break
        }
        out[i] = lit
    }
}

private fun Paint.baselineFor(centerY: Float): Float { val fm = fontMetrics; return centerY - (fm.ascent + fm.descent) / 2 }
internal fun machiBaseline(paint: Paint, centerY: Float): Float = paint.baselineFor(centerY)
internal fun machiFitFont(paint: Paint, text: String, maxWidth: Float, maxPx: Float, minPx: Float = 8f): Float = fitFont(paint, text, maxWidth, maxPx, minPx)
internal fun machiDrawIcon(canvas: Canvas, icon: Int, x: Float, y: Float, size: Float, color: Int, lineWidth: Float = 2.2f, glow: Float = 0f) =
    drawIcon(canvas, icon, x, y, size, color, lineWidth, glow)

/** 霓虹字（signRaster.ts 的 strokeNeonText）：本色粗描边带光晕，中间一道细白线。paint 的字号、对齐由调用方设好。 */
internal fun machiNeonText(canvas: Canvas, paint: Paint, text: String, x: Float, y: Float, color: Int, glow: Float) {
    val style = paint.style; val width = paint.strokeWidth; val c = paint.color
    paint.style = Paint.Style.STROKE
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = color
    paint.strokeWidth = glow * .45f
    paint.setShadowLayer(max(.1f, glow), 0f, 0f, color)
    canvas.drawText(text, x, y, paint)
    paint.color = Color.WHITE
    paint.strokeWidth = glow * .14f
    paint.setShadowLayer(max(.1f, glow * .4f), 0f, 0f, color)
    canvas.drawText(text, x, y, paint)
    paint.clearShadowLayer()
    paint.style = style; paint.strokeWidth = width; paint.color = c
}

/** 广告屏字面：上半张未唱的字，下半张唱到的字（关键词用自己的颜色）。 */
internal fun paintMachiBoard(
    bitmap: Bitmap, layout: MachiBoardLayout, font: MachiFont, unlit: Int, lit: Int, keywords: List<FxColorRange>, card: Boolean,
) {
    bitmap.eraseColor(Color.TRANSPARENT)
    val canvas = Canvas(bitmap)
    val half = bitmap.height / 2f
    val sy = half / layout.height
    val sx = bitmap.width / layout.width
    layout.rows.forEachIndexed { r, row ->
        val paint = font.paint(row.fontPx * sx)
        for (g in row.glyphs) {
            val x = g.x0 * sx
            val y = paint.baselineFor(row.centerY * sy)
            paint.color = if (card && r == 0) lit else unlit
            canvas.drawText(g.text, x, y, paint)
            paint.color = if (card) (if (r == 0) lit else unlit) else (keywords.colorAt(g.offset, g.offset + g.text.length) ?: lit)
            canvas.drawText(g.text, x, y + half, paint)
        }
    }
}

/** LED 字条：黑底白字一长条，返回实际用掉的宽度（像素）。 */
internal fun paintMachiLedStrip(bitmap: Bitmap, font: MachiFont, text: String): Float {
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.BLACK)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    val paint = font.paint(h * .78f).apply { color = Color.WHITE }
    fitFont(paint, text, w * .94f, h * .78f, h * .4f)
    val used = min(w, paint.measureText(text) + h * 3)
    canvas.drawText(text, h * 1.5f, paint.baselineFor(h * .54f), paint)
    return used
}

private fun fitFont(paint: Paint, text: String, maxWidth: Float, maxPx: Float, minPx: Float = 8f): Float {
    paint.textSize = maxPx
    val w = paint.measureText(text)
    var px = maxPx
    if (w > maxWidth) px = max(minPx, px * maxWidth / w)
    paint.textSize = px
    return px
}

// ---------------------------------------------------------------------------------------------
// 小图标（24×24 的格子，描边）

private fun iconPath(index: Int): Path = when (((index % 3) + 3) % 3) {
    0 -> Path().apply {
        // 音符：两根符干一道横梁，两个符头。
        moveTo(9f, 17f); lineTo(9f, 5.5f); lineTo(19f, 3.5f); lineTo(19f, 15f)
        moveTo(9f, 9f); lineTo(19f, 7f)
        addCircle(6.5f, 17f, 2.5f, Path.Direction.CW)
        addCircle(16.5f, 15f, 2.5f, Path.Direction.CW)
    }
    1 -> Path().apply {
        for (i in 0 until 10) {
            val a = -Math.PI / 2 + i * Math.PI / 5
            val r = if (i % 2 == 0) 9.5f else 4f
            val x = 12f + (cos(a) * r).toFloat(); val y = 12.5f + (sin(a) * r).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    else -> Path().apply {
        moveTo(12f, 20f)
        cubicTo(5f, 15.5f, 3f, 12f, 3f, 9f)
        cubicTo(3f, 6f, 5.2f, 4f, 7.6f, 4f)
        cubicTo(9.6f, 4f, 11f, 5.2f, 12f, 6.8f)
        cubicTo(13f, 5.2f, 14.4f, 4f, 16.4f, 4f)
        cubicTo(18.8f, 4f, 21f, 6f, 21f, 9f)
        cubicTo(21f, 12f, 19f, 15.5f, 12f, 20f)
        close()
    }
}

private fun drawIcon(canvas: Canvas, icon: Int, x: Float, y: Float, size: Float, color: Int, lineWidth: Float = 2.2f, glow: Float = 0f) {
    canvas.save()
    canvas.translate(x, y)
    canvas.scale(size / 24f, size / 24f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
        strokeWidth = lineWidth
        if (glow > 0f) setShadowLayer(glow * 24f / size, 0f, 0f, color)
    }
    canvas.drawPath(iconPath(icon), paint)
    canvas.restore()
}

// ---------------------------------------------------------------------------------------------
// 便利店的招牌

/** 前面店招：左边圆形 logo，中间店名（曲名），右边 24H。 */
internal fun paintKonbiniFascia(bitmap: Bitmap, font: MachiFont, title: String, icon: Int, base: Int, text: Int, brand: List<Int>) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(base)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val badge = h * .86f; val bx = h * .3f; val by = (h - badge) / 2
    fill.color = brand[0]
    c.drawCircle(bx + badge / 2, by + badge / 2, badge / 2, fill)
    drawIcon(c, icon, bx + badge * .2f, by + badge * .2f, badge * .6f, Color.WHITE, 2.4f)
    val tagW = h * 1.5f
    val left = bx + badge + h * .35f
    val right = w - tagW - h * .3f
    val p = font.paint(h * .6f).apply { color = text }
    fitFont(p, title, right - left, h * .6f)
    c.drawText(title, left, p.baselineFor(h * .53f), p)
    fill.color = brand[2]
    c.drawRoundRect(RectF(w - tagW - h * .15f, h * .18f, w - h * .15f, h * .82f), h * .12f, h * .12f, fill)
    val tp = font.paint(h * .42f, 800).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    fitFont(tp, "24H", tagW * .8f, h * .42f)
    c.drawText("24H", w - tagW / 2 - h * .15f, tp.baselineFor(h * .52f), tp)
}

/** 立柱灯箱：上半品牌色带大图标，下半白底写 24 HOURS。 */
internal fun paintKonbiniPylon(bitmap: Bitmap, font: MachiFont, icon: Int, base: Int, brand: List<Int>) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(base)
    val fill = Paint()
    fill.color = brand[0]; c.drawRect(0f, 0f, w, h * .58f, fill)
    fill.color = brand[2]; c.drawRect(0f, h * .58f, w, h * .63f, fill)
    val iconSize = h * .44f
    drawIcon(c, icon, (w - iconSize) / 2, h * .07f, iconSize, Color.WHITE, 2.6f)
    val p = font.paint(h * .26f, 800).apply { color = brand[2]; textAlign = Paint.Align.CENTER }
    fitFont(p, "24", w * .5f, h * .26f)
    c.drawText("24", w * .32f, p.baselineFor(h * .8f), p)
    val q = font.paint(h * .12f).apply { color = Color.rgb(0x2a, 0x2f, 0x3a); textAlign = Paint.Align.CENTER }
    fitFont(q, "HOURS", w * .36f, h * .12f)
    c.drawText("HOURS", w * .66f, q.baselineFor(h * .8f), q)
}

/** 玻璃上的海报：色底、大图标、标题、角上一个小标签。 */
internal fun paintKonbiniPoster(bitmap: Bitmap, font: MachiFont, heading: String, body: String, icon: Int, background: Int, ink: Int, accent: Int, tag: String) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(background)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ink; alpha = 46; strokeWidth = w * .02f }
    c.drawRect(w * .05f, w * .05f, w * .95f, h - w * .05f, stroke)
    val iconSize = w * .5f
    drawIcon(c, icon, (w - iconSize) / 2, h * .12f, iconSize, ink, 2.4f)
    val p = font.paint(w * .15f).apply { color = ink; textAlign = Paint.Align.CENTER }
    val px = fitFont(p, heading, w * .84f, w * .15f)
    wrapText(heading, p, w * .84f, 2).forEachIndexed { i, l -> c.drawText(l, w / 2, p.baselineFor(h * .62f + i * px * 1.15f), p) }
    val q = font.paint(w * .075f, max(400, font.weight - 300)).apply { color = ink; alpha = 191; textAlign = Paint.Align.CENTER }
    fitFont(q, body, w * .8f, w * .075f)
    c.drawText(body, w / 2, q.baselineFor(h * .86f), q)
    c.save()
    c.translate(w * .78f, h * .07f)
    c.rotate(Math.toDegrees(.22).toFloat())
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    c.drawRoundRect(RectF(-w * .17f, -w * .06f, w * .17f, w * .06f), w * .03f, w * .03f, fill)
    val tp = font.paint(w * .08f, 800).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    fitFont(tp, tag, w * .28f, w * .08f)
    c.drawText(tag, 0f, tp.baselineFor(w * .005f), tp)
    c.restore()
}

/** 窗内霓虹：透明底上一个发光的图标线稿。 */
internal fun paintKonbiniNeon(bitmap: Bitmap, icon: Int, color: Int) {
    bitmap.eraseColor(Color.TRANSPARENT)
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    val size = min(w, h) * .7f
    val x = (w - size) / 2; val y = (h - size) / 2
    drawIcon(c, icon, x, y, size, color, 1.6f, glow = size * .12f)
    drawIcon(c, icon, x, y, size, Color.WHITE, .6f, glow = size * .04f)
}

/** 广告塔顶的屋顶 logo：品牌色三角、内圈两道描边、中间一个大图标。corners 按画布像素。 */
internal fun paintKonbiniRoofLogo(bitmap: Bitmap, corners: List<FloatArray>, icon: Int, brand: List<Int>, rotation: Float) {
    bitmap.eraseColor(Color.TRANSPARENT)
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat()
    val cx = corners.sumOf { it[0].toDouble() }.toFloat() / corners.size
    val cy = corners.sumOf { it[1].toDouble() }.toFloat() / corners.size
    fun tri(scale: Float) = Path().apply {
        corners.forEachIndexed { i, p ->
            val x = cx + (p[0] - cx) * scale; val y = cy + (p[1] - cy) * scale
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = brand[0] }
    c.drawPath(tri(1f), paint)
    paint.style = Paint.Style.STROKE; paint.strokeJoin = Paint.Join.ROUND
    paint.color = brand[1]; paint.strokeWidth = w * .022f; c.drawPath(tri(.86f), paint)
    paint.color = brand[2]; paint.strokeWidth = w * .014f; c.drawPath(tri(.78f), paint)
    val radius = corners.minOf { hypot(it[0] - cx, it[1] - cy) }
    val size = radius * .62f
    c.save()
    c.translate(cx, cy)
    c.rotate(Math.toDegrees(rotation.toDouble()).toFloat())
    drawIcon(c, icon, -size / 2, -size / 2, size, Color.WHITE, 2.6f)
    c.restore()
}

/** 门口 A 字立牌：黑板底、粉笔字。 */
internal fun paintKonbiniAFrame(bitmap: Bitmap, font: MachiFont, heading: String, title: String, note: String, icon: Int, chalk: Int, accent: Int) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(Color.rgb(0x7a, 0x5a, 0x3a))
    val fill = Paint().apply { color = Color.rgb(0x1f, 0x2a, 0x25) }
    c.drawRect(w * .05f, w * .05f, w * .95f, h - w * .05f, fill)
    val hp = font.paint(w * .09f).apply { color = accent; textAlign = Paint.Align.CENTER }
    fitFont(hp, heading, w * .8f, w * .09f)
    c.drawText(heading, w / 2, hp.baselineFor(h * .12f), hp)
    val tp = font.paint(w * .15f).apply { color = chalk; textAlign = Paint.Align.CENTER }
    val tpx = fitFont(tp, title, w * .82f, w * .15f, w * .08f)
    wrapText(title, tp, w * .82f, 2).forEachIndexed { i, l -> c.drawText(l, w / 2, tp.baselineFor(h * .3f + i * tpx * 1.2f), tp) }
    val np = font.paint(w * .065f, max(400, font.weight - 300)).apply { color = chalk; alpha = 217; textAlign = Paint.Align.CENTER }
    wrapText(note, np, w * .8f, 4).forEachIndexed { i, l -> c.drawText(l, w / 2, np.baselineFor(h * .55f + i * w * .085f), np) }
    drawIcon(c, icon, w * .38f, h * .8f, w * .24f, accent, 1.8f)
}

/** 门口的旗（nobori.ts 的 paint）：底色、上下白线、左边一道阴影，竖排文字（拉丁字转 90°），可带一个图标。 */
internal fun paintKonbiniNobori(bitmap: Bitmap, font: MachiFont, background: Int, ink: Int, text: String, icon: Int?) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(background)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    fill.color = Color.argb(217, 255, 255, 255)
    c.drawRect(0f, h * .03f, w, h * .042f, fill)
    c.drawRect(0f, h * .955f, w, h * .967f, fill)
    fill.color = Color.argb(46, 0, 0, 0)
    c.drawRect(0f, 0f, w * .08f, h, fill)
    var top = h * .07f
    if (icon != null) {
        val size = w * .62f
        drawIcon(c, icon, (w - size) / 2 + w * .03f, top, size, ink, 2.2f)
        top += size + h * .03f
    }
    val bottom = h * .93f
    val x = w * .53f
    val body = text.trim().ifEmpty { " " }
    val chars = body.codePoints().toArray().map { String(Character.toChars(it)) }
    val latin = body.none { ch -> Character.UnicodeScript.of(ch.code).let { s -> s == Character.UnicodeScript.HAN || s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA || s == Character.UnicodeScript.HANGUL } }
    val available = bottom - top
    val p = font.paint(w * .8f).apply { color = ink; textAlign = Paint.Align.CENTER }
    if (latin) {
        var px = w * .8f
        p.textSize = px
        val tw = p.measureText(body)
        if (tw > available) px = px * available / tw
        p.textSize = px
        c.save()
        c.translate(x, (top + bottom) / 2)
        c.rotate(90f)
        val fm = p.fontMetrics
        c.drawText(body, 0f, -(fm.ascent + fm.descent) / 2, p)
        c.restore()
        return
    }
    val px = min(w * .82f, available / chars.size / 1.04f)
    p.textSize = px
    val step = px * 1.04f
    val start = top + (available - step * chars.size) / 2 + step / 2
    val fm = p.fontMetrics
    chars.forEachIndexed { i, ch -> c.drawText(ch, x, start + i * step - (fm.ascent + fm.descent) / 2, p) }
}
