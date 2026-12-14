// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/text/{lyricWindow.ts, windowGeometry.ts, windowLines.ts, windowLineStore.ts,
// windowProtection.ts, glyphLine.ts, reveal.ts}
// 局部平铺的歌词窗口：只排当前行附近的几行。当前行最大，未来行是未点亮的刻字，过去行是余光；换行时各行换到新的
// 槽位（必要时字沿各自的贝塞尔曲线飞过去，身后拖一条径迹）。字点亮后慢慢漂离（崩解），没唱到的行从散开处聚拢。
// 每个字的亮度 = 点亮进度 × (底光 + 字所在位置的光场强度)，唱到的一瞬有四芒闪点。全部只由 t 决定。
// 字形：每行一张 R8 贴图（逐字一格，按行按需画、离开窗口后释放）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** 与 FxRng 同一个生成器（mulberry32），但可以直接跳过前 skip 个值。 */
private class LStream(seed: Int, skip: Long) {
    private var a = seed + (skip * 0x6D2B79F5L).toInt()
    fun next(): Double {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL) / 4294967296.0
    }
}

private const val GLYPH_DRAWS = 19
private const val LINE_DRAWS = 4
private const val WINDOW_REACH = 3
private const val PREBUILD = 2
private const val KEEP_MARGIN = 2

internal class LGlyph(
    @JvmField val index: Int, @JvmField val blank: Boolean, @JvmField val start: Double, @JvmField val end: Double,
    @JvmField val vRotation: Double, @JvmField val scale: Double,
    @JvmField val c1x: Double, @JvmField val c1y: Double, @JvmField val c2x: Double, @JvmField val c2y: Double,
    @JvmField val delay: Double, @JvmField val duration: Double, @JvmField val spin: Double, @JvmField val wobble: Double,
    @JvmField val starDx: Double, @JvmField val starDy: Double, @JvmField val starRot: Double, @JvmField val starSize: Double,
    @JvmField val driftDx: Double, @JvmField val driftDy: Double, @JvmField val driftSpeed: Double, @JvmField val driftSpin: Double,
    @JvmField val scatterX: Double, @JvmField val scatterY: Double, @JvmField val phase: Double,
    @JvmField val tintGlyph: Rgb?, @JvmField val tintHalo: Rgb?, @JvmField val tintStar: Rgb?,
) {
    /** 贴图里的格子（贴图坐标）与格子大小（贴图像素）。 */
    @JvmField val uv = FloatArray(4)
    @JvmField var cellW = 0f
    @JvmField var cellH = 0f
}

internal class LLine(
    val index: Int, val line: FxLine, val glyphs: List<LGlyph>, val flow: Array<Array<LineVariant>>, val placements: Map<Int, LSlot>,
    val singStart: Double, val singEnd: Double, val jitter: Double, val vx: Double, val vy: Double, val motionPhase: Double,
) {
    var texture = 0
    var texPx = 1.0
    /** 光斑插值要的逐字时刻（非空白字）。 */
    val spotStarts: DoubleArray = glyphs.filter { !it.blank }.map { it.start }.toDoubleArray()
    val spotEnds: DoubleArray = glyphs.filter { !it.blank }.map { it.end }.toDoubleArray()
}

internal class LMove(val toOrient: Double, val toWrap: Double, val phase: Double, val fly: Boolean)

internal class LTransform(
    @JvmField val current: Int, @JvmField val x: Double, @JvmField val y: Double, @JvmField val scale: Double, @JvmField val rotation: Double,
    @JvmField val alpha: Double, @JvmField val toOrient: Double, @JvmField val wrap: Double, @JvmField val orient: Double,
    @JvmField val fly: Boolean, @JvmField val restOrient: Double, @JvmField val restWrap: Double, @JvmField val moves: List<LMove>,
    @JvmField val slideStart: Double,
)

internal class LLocal(@JvmField val x: Double, @JvmField val y: Double, @JvmField val rotation: Double, @JvmField val gather: Double, @JvmField val flying: Double, @JvmField val scale: Double)

/** 歌词窗口每帧的输入。 */
internal class LWindowFrame(
    val time: Double, val beams: List<ResolvedBeam>, val litColor: Rgb, val unlitColor: Rgb, val unlitAlpha: Double,
    val intensity: Double, val hideTrails: Boolean,
)

/** 四层输出：光斑、径迹、光晕、字（各行一张贴图）、闪点。 */
internal class LWindowLayers(val spots: LQuads, val tracks: LQuads, val halos: LQuads, val glyphs: LQuads, val stars: LQuads)

internal class LumiereWindow(
    private val lines: List<FxLine>,
    private val height: Double,
    private val band: LBand,
    private val region: LRegion,
    private val heroPx: Double,
    neighbors: Int,
    private val typographyOf: (Int) -> Int,
    private val decayStrength: Double,
    private val decayDelay: Double,
    private val alwaysFly: Boolean,
    private val seed: String,
    private val paint: Paint,
    wordColors: Map<String, Int>?,
    litColor: Rgb,
    /** 一个 CSS 像素合几个舞台像素（径迹线宽用）。 */
    private val css: Double,
    private val atlasTexture: Int,
    private val upload: (Bitmap) -> Int,
    private val free: (Int) -> Unit,
) {
    private val lineCount = lines.size
    private val nextAlpha = if (neighbors >= 2) 0.95 else 0.0
    private val columnCap = (band.bottom - band.top) * height
    private fun maxWidthOf(kind: Int) = (band.right - band.left) * height * (if (kind == TYPO_CROSSED) 0.9 else 1.0)
    private val fontH = heroPx / height
    private val measurer = LMeasurer(paint)
    private val keywords = wordColors?.takeIf { it.isNotEmpty() }
    private val lit = litColor

    // 每行都有的便宜信息：字素、逐字时刻、随机流起点。
    private val graphemes: List<List<FxGrapheme>> = lines.map { lineGraphemes(it) }
    private val randomOffset: LongArray = LongArray(lineCount).also { arr ->
        var o = 0L
        for (i in 0 until lineCount) { arr[i] = o; o += graphemes[i].size.toLong() * GLYPH_DRAWS + LINE_DRAWS }
    }
    private val views = arrayOfNulls<LLine>(lineCount)
    private val built = ArrayList<Int>()
    private val windowSeed = fxHash("$seed:window")

    // ---- 行仓库 ----

    private fun buildLine(index: Int): LLine {
        val line = lines[index]
        val gs = graphemes[index]
        val texts = gs.map { it.text }
        val words = segmentWords(line.text)
        val wordSeed = "$seed:$index:${line.text}"
        val scales = wordScales(words, wordSeed)
        val jags = wordJags(words, scales, wordSeed)
        val wordOf = IntArray(texts.size) { g -> max(0, words.indexOfFirst { g >= it.start && g < it.end }) }
        fun gScale(g: Int) = scales.getOrNull(wordOf[g]) ?: 1.0
        // 逐字宽度：前缀宽度之差（保留字距调整），字号 heroPx，带字距。
        paint.textSize = heroPx.toFloat()
        val spacing = LETTER_SPACING * heroPx
        val offsets = DoubleArray(texts.size + 1)
        run {
            var chars = 0
            for (i in texts.indices) {
                chars += texts[i].length
                offsets[i + 1] = paint.measureText(line.text, 0, min(chars, line.text.length)) + spacing * (i + 1)
            }
        }
        val charW = DoubleArray(texts.size) { max(0.5, offsets[it + 1] - offsets[it]) }
        val flow = flowLine(
            measurer,
            texts.indices.map { g -> FlowGlyph(texts[g], gScale(g), charW[g] * gScale(g), isUprightGlyph(texts[g]), (jags.getOrNull(wordOf[g]) ?: 0.0) * heroPx) },
            words, heroPx, maxWidthOf(TYPO_HORIZONTAL), columnCap,
        )
        val ranges = keywords?.let { wordColorRanges(line.text, it) }
        val rng = LStream(windowSeed, randomOffset[index])
        val r = { rng.next() }
        val glyphs = texts.indices.map { g ->
            val a1 = r() * PI * 2
            val a2 = a1 + PI * (if (r() < 0.5) 0.5 else 1.5) + (r() - 0.5) * 0.8
            val m1 = heroPx * (1.6 + r() * 3.2)
            val m2 = heroPx * (1 + r() * 2.6)
            val duration = 0.45 + r() * 0.4
            val delay = r() * (1 - duration)
            val spin = (r() - 0.5) * 2.4
            val wobble = r() * PI * 2
            val angle = -PI / 2 + (r() - 0.5) * 2.2
            val scatterAngle = r() * PI * 2
            val scatterDistance = 0.6 + r() * 1.4
            val starDx = -0.15 + r() * 0.5
            val starDy = -0.62 + r().pow(1.4) * 0.9
            val starRot = (r() - 0.5) * 0.5
            val starSize = 0.65 + r() * 0.7
            val driftSpeed = 0.6 + r() * 0.9
            val driftSpin = (r() - 0.5) * 2
            val phase = r() * PI * 2
            val blank = texts[g].isBlank()
            val kw = if (blank || ranges == null) null else ranges.colorAt(gs[g].offset, gs[g].offset + texts[g].length)?.let { lrgbOf(it) }
            LGlyph(
                g, blank, gs[g].start, gs[g].end, if (isUprightGlyph(texts[g])) 0.0 else PI / 2, gScale(g),
                cos(a1) * m1, sin(a1) * m1, cos(a2) * m2, sin(a2) * m2, delay, duration, spin, wobble,
                starDx, starDy, starRot, starSize, cos(angle), sin(angle), driftSpeed, driftSpin,
                cos(scatterAngle) * scatterDistance, sin(scatterAngle) * scatterDistance, phase,
                kw?.let { keywordLight(lit, it, 0.6) }, kw?.let { keywordLight(lit, it, 0.75) },
                kw?.let { mixRgb(keywordLight(lit, it, 0.55), L_WHITE, 0.35) },
            )
        }
        val sung = glyphs.filter { !it.blank }
        val jitter = (r() - 0.5) * 0.16
        val va = r() * PI * 2
        val speed = DRIFT_SPEED[0] + r() * (DRIFT_SPEED[1] - DRIFT_SPEED[0])
        val motion = r() * PI * 2
        val placementRng = FxRng(fxHash("$seed:placements:$index"))
        val view = LLine(
            index, line, glyphs, flow, freePlacements({ placementRng.next() }, region, nextAlpha),
            if (sung.isEmpty()) line.start else sung.minOf { it.start }, if (sung.isEmpty()) line.end else sung.maxOf { it.end },
            jitter, cos(va) * speed, sin(va) * speed, motion,
        )
        rasterize(view, texts, charW)
        var pos = 0
        while (pos < built.size && built[pos] < index) pos++
        built.add(pos, index)
        views[index] = view
        return view
    }

    /** 把一行的字逐个画进一张 R8 贴图（一字一格，行宽不超过 2048）。 */
    private fun rasterize(view: LLine, texts: List<String>, charW: DoubleArray) {
        var texPx = min(heroPx * 1.2, 240.0)
        val maxW = 2048
        var cells: List<IntArray>
        var atlasH: Int
        while (true) {
            val k = texPx / heroPx
            val padX = ceil(texPx * 0.2).toInt()
            val ch = ceil(texPx * 1.4).toInt()
            var x = 0
            var y = 0
            cells = texts.indices.map { g ->
                if (texts[g].isBlank()) return@map intArrayOf(0, 0, 0, 0)
                val cw = ceil(charW[g] * k).toInt() + padX * 2
                if (x + cw > maxW) { x = 0; y += ch }
                intArrayOf(x, y, cw, ch).also { x += cw }
            }
            atlasH = y + ch
            if (atlasH <= 2048 || texPx < 24) break
            texPx *= 0.8
        }
        val atlasW = max(1, cells.maxOf { it[0] + it[2] })
        val bmp = Bitmap.createBitmap(atlasW, max(1, atlasH), Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val p = Paint(paint).apply { textSize = texPx.toFloat(); color = -1; letterSpacing = 0f }
        val fm = p.fontMetrics
        val k = texPx / heroPx
        val padX = ceil(texPx * 0.2).toFloat()
        for (g in texts.indices) {
            val cell = cells[g]
            val glyph = view.glyphs[g]
            if (cell[2] == 0) continue
            val cx = cell[0] + padX
            val baseline = cell[1] + cell[3] / 2f - (fm.ascent + fm.descent) / 2f
            // 字在格子里按自己的宽度居中（格子宽 = 字宽 + 两边留白）。
            val w = p.measureText(texts[g])
            c.drawText(texts[g], cx + ((charW[g] * k).toFloat() - w) / 2f, baseline, p)
            glyph.uv[0] = cell[0].toFloat() / atlasW; glyph.uv[1] = cell[1].toFloat() / bmp.height
            glyph.uv[2] = (cell[0] + cell[2]).toFloat() / atlasW; glyph.uv[3] = (cell[1] + cell[3]).toFloat() / bmp.height
            glyph.cellW = cell[2].toFloat(); glyph.cellH = cell[3].toFloat()
        }
        view.texPx = texPx
        view.texture = upload(bmp)
        bmp.recycle()
    }

    private fun releaseLine(index: Int) {
        val v = views[index] ?: return
        views[index] = null
        built.remove(index)
        if (v.texture != 0) free(v.texture)
    }

    private fun lineOf(index: Int): LLine = views[index] ?: buildLine(index)

    fun releaseAll() { for (i in built.toList()) releaseLine(i) }

    // ---- 几何 ----

    private class Settled(val wrap: Int, val variant: LineVariant, val scale: Double)

    private fun settle(index: Int, kind: Int, orient: Int, scale: Double): Settled {
        val flow = lineOf(index).flow[orient]
        val budget = if (orient == 1) columnCap else maxWidthOf(kind)
        val wrap = if (shouldWrap(flow, budget, scale)) 1 else 0
        val variant = flow[wrap]
        return Settled(wrap, variant, scale * fitScale(variant.along, budget, scale))
    }

    private fun acrossOf(index: Int, kind: Int, orient: Int, scale: Double): Double {
        if (index < 0 || index >= lineCount) return fontH * scale
        val s = settle(index, kind, orient, scale)
        return s.variant.across / height * s.scale
    }

    private fun windowShiftX(current: Int, kind: Int): DoubleArray {
        if (current < 0 || current >= lineCount) return doubleArrayOf(0.0, 0.0)
        val s = settle(current, kind, if (kind == TYPO_VERTICAL) 1 else 0, 1.0)
        val w = s.variant.inkWidth / height * s.scale
        val h = s.variant.inkHeight / height * s.scale
        return doubleArrayOf(clampInto(region.cx, w, band.left, band.right) - region.cx, clampInto(region.cy, h, band.top, band.bottom) - region.cy)
    }

    private val slotCache = HashMap<Long, LSlot>()

    private fun slotOf(index: Int, current: Int, kind: Int): LSlot {
        val key = (index.toLong() shl 32) or ((current + 1).toLong() shl 2) or kind.toLong()
        slotCache[key]?.let { return it }
        val clamped = (index - current).coerceIn(-2, 2)
        val shift = windowShiftX(current, kind)
        var wrapOverride: Int? = null
        val slot: LSlot
        if (kind == TYPO_CROSSED && clamped != 0) {
            val base = lineOf(index).placements.getValue(clamped)
            val baseOrient = if (base.orient >= 0.5) 1 else 0
            val sgn = if (base.dy < 0) -1 else 1
            val currentHalf = if (current in 0 until lineCount) {
                val s = settle(current, kind, 0, 1.0)
                s.variant.inkHeight / height * s.scale / 2
            } else fontH / 2
            val gap = fontH * CROSSED_CLEARANCE
            val centerY = region.cy + shift[1]
            val room = if (sgn < 0) centerY - currentHalf - gap - band.top else band.bottom - (centerY + currentHalf + gap)
            val flow = lineOf(index).flow[baseOrient]
            val budget = if (baseOrient == 1) columnCap else maxWidthOf(kind)
            val tilt = abs(base.rotation) + 0.03
            fun heightOf(w: Int, s: Double) = (flow[w].inkHeight * cos(tilt) + flow[w].inkWidth * sin(tilt)) / height * s * fitScale(flow[w].along, budget, s)
            var scale = base.scale
            var w = settle(index, kind, baseOrient, scale).wrap
            if (baseOrient == 1 && room > 0) {
                if (w == 0 && flow[1].lines > 1 && heightOf(0, scale) > room) w = 1
                val tall = heightOf(w, scale)
                if (tall > room) scale = max(base.scale * 0.5, scale * (room / tall))
            }
            wrapOverride = w
            val clearance = currentHalf + gap + heightOf(w, scale) / 2
            val dy = sgn * max(abs(base.dy), clearance)
            val wider = if (baseOrient == 1) max(0.0, acrossOf(index, kind, 1, scale) - fontH * scale) / 2 else 0.0
            slot = base.copy(scale = scale, dy = dy, dx = base.dx + sign(base.dx) * wider)
        } else {
            val orient = if (kind == TYPO_VERTICAL) 1 else 0
            slot = fixedSlot(kind == TYPO_VERTICAL, clamped, region, fontH, nextAlpha) { offset, scale ->
                acrossOf(if (offset == clamped) index else current + offset, kind, orient, scale)
            }
        }
        val result = slot.copy(
            dx = slot.dx + shift[0], dy = slot.dy + shift[1],
            wrap = (wrapOverride ?: settle(index, kind, if (slot.orient >= 0.5) 1 else 0, slot.scale).wrap).toDouble(),
        )
        slotCache[key] = result
        return result
    }

    private fun cursorAt(time: Double): Int {
        var current = -1
        for (i in 0 until lineCount) { if (lines[i].start - W_LEAD <= time) current = i else break }
        return current
    }

    private fun firstLiveChange(time: Double, current: Int): Int {
        var c = current
        while (c >= 0 && lines[c].start - W_LEAD + W_MAX_LAG + W_SLIDE + TRACK_TIME > time) c--
        return c + 1
    }

    private fun typoAt(c: Int) = typographyOf(c.coerceIn(0, max(0, lineCount - 1)))

    fun lineTransform(index: Int, time: Double): LTransform {
        val view = lineOf(index)
        val current = cursorAt(time)
        val first = firstLiveChange(time, current)
        val base = first - 1
        val initialKind = typoAt(base)
        val initial = slotOf(index, base, initialKind)
        var dx = initial.dx; var dy = initial.dy; var scale = initial.scale; var rotation = initial.rotation
        var alpha = initial.alpha; var orient = initial.orient; var wrap = initial.wrap
        var latestBefore: LSlot? = null
        var latestAfter: LSlot? = null
        var latestPhase = 1.0
        var latestStart = Double.NEGATIVE_INFINITY
        var latestKind = initialKind
        var restOrient = initial.orient
        var restWrap = initial.wrap
        val moves = ArrayList<LMove>(2)
        var widthCap = maxWidthOf(initialKind)
        var jitterOn = if (initialKind == TYPO_CROSSED) 0.0 else 1.0
        var awayX = stackX(initialKind) * awayOf(index, base, initialKind)
        var awayY = (1 - stackX(initialKind)) * awayOf(index, base, initialKind)
        var hero = if (index == base) 1.0 else 0.0
        val last = min(lineCount - 1, current)
        for (c in first..last) {
            val beforeKind = typoAt(c - 1)
            val afterKind = typoAt(c)
            val before = slotOf(index, c - 1, beforeKind)
            val after = slotOf(index, c, afterKind)
            val kindChanged = beforeKind != afterKind
            if (before.same(after) && !kindChanged) continue
            val start = lines[c].start - W_LEAD + slideLag(index - c)
            val phase = lclamp((time - start) / W_SLIDE)
            val k = lsine(phase)
            if (kindChanged) {
                widthCap += (maxWidthOf(afterKind) - maxWidthOf(beforeKind)) * k
                jitterOn += ((if (afterKind == TYPO_CROSSED) 0.0 else 1.0) - (if (beforeKind == TYPO_CROSSED) 0.0 else 1.0)) * k
            }
            val awayBefore = awayOf(index, c - 1, beforeKind)
            val awayAfter = awayOf(index, c, afterKind)
            awayX += (stackX(afterKind) * awayAfter - stackX(beforeKind) * awayBefore) * k
            awayY += ((1 - stackX(afterKind)) * awayAfter - (1 - stackX(beforeKind)) * awayBefore) * k
            hero += ((if (index == c) 1.0 else 0.0) - (if (index == c - 1) 1.0 else 0.0)) * k
            val fade = if (after.alpha < before.alpha) lcubic(phase / 0.6) else if (after.alpha > before.alpha) lcubic((phase - 0.4) / 0.6) else k
            dx += (after.dx - before.dx) * k
            dy += (after.dy - before.dy) * k
            scale += (after.scale - before.scale) * k
            rotation += (after.rotation - before.rotation) * k
            alpha += (after.alpha - before.alpha) * fade
            orient += (after.orient - before.orient) * phase
            wrap += (after.wrap - before.wrap) * k
            if (phase > 0) { latestBefore = before; latestAfter = after; latestPhase = phase; latestStart = start; latestKind = afterKind }
            if (phase >= 1) {
                restOrient = after.orient; restWrap = after.wrap; moves.clear()
            } else if (phase > 0) {
                moves += LMove(after.orient, after.wrap, phase, alwaysFly || afterKind == TYPO_CROSSED || before.orient != after.orient)
            }
        }
        val o = lclamp(orient)
        val w = lclamp(wrap)
        val hS = view.flow[0][0]; val hW = view.flow[0][1]; val vS = view.flow[1][0]; val vW = view.flow[1][1]
        val fitH = llerp(fitScale(hS.along, widthCap, scale), fitScale(hW.along, widthCap, scale), w)
        val fitV = llerp(fitScale(vS.along, columnCap, scale), fitScale(vW.along, columnCap, scale), w)
        val fitted = scale * llerp(fitH, fitV, o)
        val jitter = jitterOn * view.jitter * region.w * lclamp((1 - scale) / 0.5)
        val baseX = region.cx + dx + jitter * (1 - orient)
        val baseY = region.cy + dy + jitter * 0.5 * orient
        val alongH = llerp(hS.inkWidth, hW.inkWidth, w) / height * fitted
        val alongV = llerp(vS.inkHeight, vW.inkHeight, w) / height * fitted
        val x = baseX + (clampInto(baseX, alongH, band.left, band.right) - baseX) * (1 - o) * jitterOn
        val y = baseY + (clampInto(baseY, alongV, band.top, band.bottom) - baseY) * o * jitterOn
        val age = time - view.line.start
        val m = view.motionPhase
        val orbitX = sin(time * 0.52 + m) * ORBIT
        val orbitY = cos(time * 0.41 + m * 1.3) * ORBIT * 0.7
        val held = lclamp(hero)
        val driftX = llerp(awayDrift(view.vx * age + orbitX, awayX), heldDrift(view.vx, view.vy, age, 0) + orbitX, held)
        val driftY = llerp(awayDrift(view.vy * age + orbitY, awayY), heldDrift(view.vx, view.vy, age, 1) + orbitY, held)
        val la = latestAfter
        val lb = latestBefore
        return LTransform(
            current = current,
            x = (x + driftX) * height, y = (y + driftY) * height,
            scale = fitted * (1 + 0.025 * sin(time * 0.43 + m)),
            rotation = rotation + 0.03 * sin(time * 0.23 + m * 0.7),
            alpha = lclamp(alpha),
            toOrient = la?.orient ?: initial.orient,
            wrap = w, orient = o,
            fly = la != null && lb != null && latestPhase < 1 && (alwaysFly || latestKind == TYPO_CROSSED || lb.orient != la.orient),
            restOrient = restOrient, restWrap = restWrap, moves = moves,
            slideStart = if (la != null) latestStart else Double.NEGATIVE_INFINITY,
        )
    }

    private fun flightProgress(g: LGlyph, phase: Double): Double {
        val t = ((phase - g.delay) / g.duration).coerceIn(0.0, 1.0)
        return if (t < 0.5) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2
    }

    fun glyphLocal(view: LLine, g: LGlyph, time: Double, tr: LTransform): LLocal {
        fun vx(orient: Double, wrap: Double) = view.flow[if (orient >= 0.5) 1 else 0][if (wrap >= 0.5) 1 else 0]
        var v = vx(tr.restOrient, tr.restWrap)
        var px = v.px[g.index]
        var py = v.py[g.index]
        var orientation = tr.restOrient
        var flying = 0.0
        for (move in tr.moves) {
            val t = vx(move.toOrient, move.toWrap)
            val tx = t.px[g.index]
            val ty = t.py[g.index]
            if (move.fly) {
                val s = flightProgress(g, move.phase)
                val u = 1 - s
                val a = u * u * u; val b = 3 * u * u * s; val c = 3 * u * s * s; val d = s * s * s
                val nx = a * px + b * (px + g.c1x) + c * (tx + g.c2x) + d * tx
                val ny = a * py + b * (py + g.c1y) + c * (ty + g.c2y) + d * ty
                px = nx; py = ny
                orientation = llerp(orientation, move.toOrient, s)
                flying = max(flying, sin(PI * s))
            } else {
                val k = lsine(move.phase)
                px = llerp(px, tx, k); py = llerp(py, ty, k)
                orientation = llerp(orientation, move.toOrient, k)
            }
        }
        var rotation = g.vRotation * orientation + g.spin * flying
        val pulse = 1 - 0.28 * flying
        val gather = lsmooth((time - (view.line.start - W_LEAD - GATHER_LEAD)) / GATHER)
        val scatter = (1 - gather).pow(2) * decayStrength
        px += g.scatterX * heroPx * scatter
        py += g.scatterY * heroPx * scatter
        val amount = decayAmount(decayStrength, decayDelay, g.start, time) * g.driftSpeed
        px += g.driftDx * heroPx * amount
        py += g.driftDy * heroPx * amount
        rotation += g.driftSpin * amount * 0.18
        val breath = heroPx * 0.022 * min(1.0, decayStrength + 0.3)
        px += sin(time * 0.9 + g.phase) * breath
        py += cos(time * 1.13 + g.phase * 1.7) * breath
        return LLocal(px, py, rotation, gather, flying, g.scale * pulse)
    }

    private fun worldX(tr: LTransform, x: Double, y: Double) = tr.x + (x * cos(tr.rotation) - y * sin(tr.rotation)) * tr.scale
    private fun worldY(tr: LTransform, x: Double, y: Double) = tr.y + (x * sin(tr.rotation) + y * cos(tr.rotation)) * tr.scale

    // ---- 保护框 ----

    private val boxes = Array(4) { ProtectBox() }
    private var boxCount = 0

    private fun buildBoxes(time: Double, current: Int, low: Int, transforms: Array<LTransform?>) {
        boxCount = 0
        var later = 0.0
        var j = current
        while (j >= low && boxCount < boxes.size) {
            val eased = lsine((time - (lines[j].start - W_LEAD)) / W_SLIDE)
            val tr = transforms[j]!!
            val o = lclamp(tr.orient)
            val weight = (eased - later) * lclamp(tr.alpha) * (1 - 4 * o * (1 - o))
            later = eased
            if (weight > 1e-4) {
                val f = lineOf(j).flow
                val w = tr.wrap
                val inkW = llerp(llerp(f[0][0].inkWidth, f[0][1].inkWidth, w), llerp(f[1][0].inkWidth, f[1][1].inkWidth, w), tr.orient)
                val inkH = llerp(llerp(f[0][0].inkHeight, f[0][1].inkHeight, w), llerp(f[1][0].inkHeight, f[1][1].inkHeight, w), tr.orient)
                val b = boxes[boxCount]
                b.line = j; b.x = tr.x; b.y = tr.y; b.cos = cos(tr.rotation); b.sin = sin(tr.rotation)
                b.halfW = inkW / 2 * tr.scale; b.halfH = inkH / 2 * tr.scale
                b.margin = PROTECT_MARGIN * heroPx * tr.scale; b.weight = weight
                boxCount++
            }
            if (eased >= 1) break
            j--
        }
    }

    private fun shield(index: Int, x: Double, y: Double, radius: Double, flying: Double) =
        if (boxCount > 0) protectedAlpha(protectionAt(boxes, boxCount, index, x, y, radius) * (1 - flying)) else 1.0

    // ---- 每帧 ----

    private var transforms = arrayOfNulls<LTransform>(max(1, lineCount))
    private val trackX = DoubleArray(TRACK_SAMPLES + 1)
    private val trackY = DoubleArray(TRACK_SAMPLES + 1)

    fun update(frame: LWindowFrame, out: LWindowLayers) {
        if (lineCount == 0) return
        val time = frame.time
        val current = cursorAt(time)
        val first = firstLiveChange(time, current)
        val low = max(0, min(current, first) - WINDOW_REACH)
        val high = min(lineCount - 1, max(current, 0) + WINDOW_REACH)
        // 窗口外的行释放（留一点余量，来回拖动时不反复重建）。
        for (i in built.toList()) if (i < low - KEEP_MARGIN || i > high + KEEP_MARGIN) releaseLine(i)
        if (slotCache.size > 4096) slotCache.clear()
        for (i in low..high) transforms[i] = lineTransform(i, time)
        buildBoxes(time, current, low, transforms)
        val lit = frame.litColor
        val starColor = mixRgb(lit, L_WHITE, 0.5)
        out.spots.texture(atlasTexture); out.tracks.texture(atlasTexture); out.halos.texture(atlasTexture); out.stars.texture(atlasTexture)
        for (index in low..high) {
            val view = lineOf(index)
            val tr = transforms[index]!!
            val lineAlpha = tr.alpha * frame.intensity
            if (lineAlpha <= 0.003) continue
            val passed = index < tr.current || (index == tr.current && time > view.line.end)
            val passedDim = if (passed) llerp(1.0, 0.75, lclamp((time - view.line.end) / 2.5)) else 1.0
            val lineFontPx = heroPx * tr.scale
            if (!frame.hideTrails) drawTracks(index, view, time, tr, lineAlpha * passedDim, lit, out.tracks)
            out.glyphs.texture(view.texture)
            val k = heroPx / view.texPx
            for (g in view.glyphs) {
                if (g.blank) continue
                val local = glyphLocal(view, g, time, tr)
                val fontPx = lineFontPx * local.scale
                val gx = worldX(tr, local.x, local.y)
                val gy = worldY(tr, local.x, local.y)
                val litK = lsmooth((time - g.start) / max(g.end - g.start, LIGHT_UP))
                val flash = flashEnvelope(g.start, time, 0.45)
                val illumination = compressLight(lightAt(frame.beams, gx / height, gy / height))
                val heat = lclamp(illumination * 1.3 + flash * 0.2)
                val dissolve = 1 - lclamp((decayAmount(decayStrength, decayDelay, g.start, time) * g.driftSpeed - DISSOLVE_FROM) / DISSOLVE_SPAN)
                val sh = shield(index, gx, gy, fontPx / 2, local.flying)
                val glyphAlpha = lineAlpha * passedDim * dissolve * (0.35 + 0.65 * local.gather) * sh
                val revealed = min(1.0, frame.unlitAlpha + illumination * 0.45 + local.flying * 0.4)
                val a = glyphAlpha * (revealed * (1 - litK) + litK * min(1.0, 0.55 + 0.4 * heat + 0.3 * local.flying))
                val hot = mixRgb(g.tintGlyph ?: lit, L_WHITE, lclamp(0.08 * illumination + 0.1 * flash + 0.25 * local.flying))
                val cold = mixRgb(frame.unlitColor, lit, illumination * 0.35)
                val col = mixRgb(cold, hot, litK)
                val s = (local.scale * tr.scale * k).toFloat()
                out.glyphs.quad(
                    gx.toFloat(), gy.toFloat(), g.cellW * s, g.cellH * s, .5f, .5f, (tr.rotation + local.rotation).toFloat(), g.uv,
                    col[0].toFloat(), col[1].toFloat(), col[2].toFloat(), a.toFloat(),
                )
                val haloAlpha = glyphAlpha * litK * (0.03 + 0.14 * illumination + 0.08 * flash) * (if (g.tintHalo != null) KEYWORD_HALO_GAIN else 1.0)
                if (haloAlpha > 0.003) {
                    val size = (fontPx * (2.2 + 0.8 * illumination)).toFloat()
                    val hc = g.tintHalo ?: lit
                    out.halos.quad(gx.toFloat(), gy.toFloat(), size, size * 0.9f, .5f, .5f, 0f, LAtlas.DOT, hc[0].toFloat(), hc[1].toFloat(), hc[2].toFloat(), haloAlpha.toFloat())
                }
                val starAlpha = lineAlpha * flash * 0.55 * sh
                if (starAlpha > 0.003) {
                    val size = (fontPx * g.starSize * (0.8 + 0.5 * flash)).toFloat()
                    val sc = g.tintStar ?: starColor
                    out.stars.quad(
                        (gx + fontPx * g.starDx).toFloat(), (gy + fontPx * g.starDy).toFloat(), size, size, .5f, .5f,
                        (g.starRot * (1 + (1 - flash) * 0.6)).toFloat(), LAtlas.STAR, sc[0].toFloat(), sc[1].toFloat(), sc[2].toFloat(), starAlpha.toFloat(),
                    )
                }
            }
            // 追字光斑：沿行心线（横排）或列心线（竖排）走，对过去 0.3 秒的位置取平均；唱前淡入、唱完淡出。
            val spotAlpha = lineAlpha * lsmooth((time - view.singStart + 0.3) / 0.3) * (1 - lsmooth((time - view.singEnd) / 0.6))
            if (spotAlpha > 0.003 && view.spotStarts.isNotEmpty()) {
                val vertical = tr.toOrient >= 0.5
                fun spot(wrap: Int): DoubleArray {
                    val v = view.flow[if (vertical) 1 else 0][wrap]
                    val idx = view.glyphs.filter { !it.blank }.map { it.index }
                    val cx = DoubleArray(idx.size) { v.sx[idx[it]] }
                    val cy = DoubleArray(idx.size) { v.sy[idx[it]] }
                    return doubleArrayOf(resolveSpot(view.spotStarts, view.spotEnds, cx, time), resolveSpot(view.spotStarts, view.spotEnds, cy, time))
                }
                val p = when {
                    tr.wrap <= 0 -> spot(0)
                    tr.wrap >= 1 -> spot(1)
                    else -> { val a = spot(0); val b = spot(1); doubleArrayOf(llerp(a[0], b[0], tr.wrap), llerp(a[1], b[1], tr.wrap)) }
                }
                val size = (lineFontPx * 5).toFloat()
                out.spots.quad(
                    worldX(tr, p[0], p[1]).toFloat(), worldY(tr, p[0], p[1]).toFloat(), size * (if (vertical) 1f else 1.6f), size * (if (vertical) 1.6f else 1f),
                    .5f, .5f, tr.rotation.toFloat(), LAtlas.DOT, lit[0].toFloat(), lit[1].toFloat(), lit[2].toFloat(), (0.07 * spotAlpha).toFloat(),
                )
            }
        }
        // 往后预先建几行（每帧最多一行）。
        for (i in high + 1..min(lineCount - 1, high + PREBUILD)) if (views[i] == null) { buildLine(i); break }
    }

    /** 径迹：字在画面上过去 TRACK_TIME 秒里真正走过的路，加一点抖动；字到位后尾端追上来、收拢消失。 */
    private fun drawTracks(index: Int, view: LLine, time: Double, tr: LTransform, alpha: Double, color: Rgb, out: LQuads) {
        if (alpha <= 0.003 || tr.slideStart == Double.NEGATIVE_INFINITY) return
        if (time > tr.slideStart + W_SLIDE + TRACK_TIME) return
        val from = max(tr.slideStart, time - TRACK_TIME)
        if (time - from < 1e-3) return
        val samples = DoubleArray(TRACK_SAMPLES + 1) { from + (time - from) * it / TRACK_SAMPLES }
        val trs = Array(TRACK_SAMPLES + 1) { lineTransform(index, samples[it]) }
        if (trs.none { it.fly }) return
        val width = (1.2 * css).toFloat()
        for (g in view.glyphs) {
            if (g.blank) continue
            var length = 0.0
            var fontPx = heroPx
            var flying = 0.0
            for (i in 0..TRACK_SAMPLES) {
                val local = glyphLocal(view, g, samples[i], trs[i])
                val wx = worldX(trs[i], local.x, local.y)
                val wy = worldY(trs[i], local.x, local.y)
                fontPx = heroPx * trs[i].scale * local.scale
                flying = local.flying
                val wobble = sin(i * 0.9 + g.wobble + samples[i] * 6) * heroPx * 0.02
                trackX[i] = wx + wobble
                trackY[i] = wy - wobble * 0.6
                if (i > 0) length += hypot(trackX[i] - trackX[i - 1], trackY[i] - trackY[i - 1])
            }
            val strength = min(1.0, length / (heroPx * 3))
            if (strength <= 0.05) continue
            val sh = shield(index, trackX[TRACK_SAMPLES], trackY[TRACK_SAMPLES], fontPx / 2, flying)
            val a = (alpha * 0.55 * strength * sh).toFloat()
            for (i in 1..TRACK_SAMPLES) {
                out.segment(trackX[i - 1].toFloat(), trackY[i - 1].toFloat(), trackX[i].toFloat(), trackY[i].toFloat(), width, color[0].toFloat(), color[1].toFloat(), color[2].toFloat(), a)
            }
        }
    }

    // ---- 给十字爆闪用 ----

    /** 某行可见字的序号与点亮时刻。 */
    fun glyphTimes(lineIndex: Int): List<Pair<Int, Double>> =
        graphemes.getOrNull(lineIndex)?.mapIndexedNotNull { i, g -> if (g.text.isBlank()) null else i to g.start } ?: emptyList()

    /** 某个字在时刻 time 的位置（舞台像素，含崩解偏移）与字号。 */
    fun glyphAnchor(lineIndex: Int, glyphIndex: Int, time: Double): DoubleArray {
        val tr = lineTransform(lineIndex, time)
        val view = lineOf(lineIndex)
        val local = glyphLocal(view, view.glyphs[glyphIndex], time, tr)
        return doubleArrayOf(worldX(tr, local.x, local.y), worldY(tr, local.x, local.y), heroPx * tr.scale * local.scale)
    }

    fun glyphKeyword(lineIndex: Int, glyphIndex: Int): Rgb? {
        val kw = keywords ?: return null
        val g = graphemes.getOrNull(lineIndex)?.getOrNull(glyphIndex) ?: return null
        if (g.text.isBlank()) return null
        return wordColorRanges(lines[lineIndex].text, kw).colorAt(g.offset, g.offset + g.text.length)?.let { lrgbOf(it) }
    }
}
