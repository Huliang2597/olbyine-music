// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁排版：每镜的词块放在哪、多大、横排还是竖排（对应 sonnetTypographyLayout.ts、sonnetShotFlowLayouts.ts、
// sonnetPosterBlocksLayout.ts）。坐标以镜头中心为原点，单位是逻辑像素（CSS px）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal class SPlacement(
    val segmentIndex: Int,
    val displayText: String,
    val role: Int,
    val fontScale: Double,
    val measuredWidth: Double,
    val measuredHeight: Double,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val enterX: Double,
    val enterY: Double,
    val vertical: Boolean,
    val layoutVertical: Boolean,
    val timingPhase: Double,
)

internal class SBox(
    val index: Int,
    var isHero: Boolean,
    val isSemiHero: Boolean,
    var displayText: String,
    val verticalDisplayText: String?,
    val verticalMeasuredWidth: Double?,
    val verticalMeasuredHeight: Double?,
    val verticalFontScale: Double?,
    var fontScale: Double,
    var vertical: Boolean,
    var layoutVertical: Boolean,
    var rotation: Double,
    var measuredWidth: Double,
    var measuredHeight: Double,
    val timingPhase: Double,
    var role: Int? = null,
    var x: Double = 0.0,
    var y: Double = 0.0,
    var enterX: Double = 0.0,
    var enterY: Double = 0.0,
) {
    fun copyAsDecoration(fontScale: Double, x: Double, y: Double, rotation: Double, enterX: Double, enterY: Double) = SBox(
        index, false, isSemiHero, displayText, verticalDisplayText, verticalMeasuredWidth, verticalMeasuredHeight, verticalFontScale,
        fontScale, false, layoutVertical, rotation, measuredWidth, measuredHeight, timingPhase, SR_DECOR, x, y, enterX, enterY,
    )
}

private val SONNET_CJK = Regex("[\\u4e00-\\u9fff\\u3040-\\u30ff\\uac00-\\ud7af]")

internal fun isSonnetLayoutSegment(s: TSegment) = s.text.isNotBlank()

private fun shouldRotateNonCjk(s: TSegment, vertical: Boolean) =
    vertical && s.graphemes.count { it.char.isNotBlank() } > 1 && !SONNET_CJK.containsMatchIn(s.text)

private fun sonnetColumnChars(s: TSegment): List<String> =
    if (s.graphemes.isNotEmpty()) s.graphemes.map { it.char } else splitGraphemes(s.text)

private fun sonnetVerticalText(s: TSegment) = sonnetColumnChars(s).joinToString("\n")

/** 测字宽（上游 pretext；这里用 Paint）。 */
internal class SonnetMeasurer(private val style: FxFontStyle) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cache = HashMap<String, Double>()
    fun measure(text: String, weight: Int, size: Double): Double {
        val key = "$weight|$size|$text"
        return cache.getOrPut(key) {
            paint.typeface = FxFonts.typeface(style, weight)
            paint.textSize = size.toFloat()
            paint.measureText(text.ifEmpty { " " }).toDouble()
        }
    }
}

internal fun resolveSonnetFlowGaps(baseFontSize: Double): Pair<Double, Double> {
    val flowGap = (baseFontSize * .35).coerceIn(16.0, 40.0)
    return flowGap to max(24.0, flowGap * 1.35)
}

internal fun resolveSonnetTypographyLayout(
    lines: List<List<TSegment>>,
    shotKind: String,
    width: Double,
    height: Double,
    baseFontSize: Double,
    themeWeight: Int,
    measurer: SonnetMeasurer,
): List<SPlacement> {
    val segments = lines.flatten()
    if (segments.isEmpty()) return emptyList()
    var offset = 0
    val heroIndices = ArrayList<Int>()
    val semiHeroIndices = ArrayList<Int>()
    for (lineSegs in lines) {
        val localHero = findSonnetHeroIndex(lineSegs)
        heroIndices += offset + localHero
        findSonnetSemiHeroIndices(lineSegs, localHero).forEach { semiHeroIndices += offset + it }
        offset += lineSegs.size
    }
    val heroIndex = findSonnetHeroIndex(segments)
    val midpoints = segments.map { (it.startTime + it.endTime) / 2 }
    val tlStart = midpoints.min()
    val tlDur = midpoints.max() - tlStart
    val phases = midpoints.mapIndexed { i, m -> if (tlDur > .001) (m - tlStart) / tlDur else i / max(1.0, segments.size - 1.0) }
    val layoutVariantSeed = segments.sumOf { it.text.trim().length.takeIf { l -> l > 0 } ?: 1 } + segments.size
    val posterLayoutSeed = tHash(segments.joinToString("␟") { it.text })
    var editorialVariant = layoutVariantSeed % 5
    val ribbonVariant = layoutVariantSeed % 3
    val tableauVariant = layoutVariantSeed % 4
    val collageVariant = layoutVariantSeed % 3
    var secondaryHeroIndex = -1
    if (editorialVariant == 3 && segments.size > 2) {
        var bestScore = Double.NEGATIVE_INFINITY
        segments.forEachIndexed { i, s ->
            if (i == heroIndex || !s.isWordLike || sonnetVisibleLength(s) == 0) return@forEachIndexed
            val score = scoreSonnetHero(s) + if (abs(i - heroIndex) > 1) 50 else 0
            if (score > bestScore) { bestScore = score; secondaryHeroIndex = i }
        }
        if (secondaryHeroIndex == -1) editorialVariant = 0
    } else if (editorialVariant == 3) editorialVariant = 0
    else if (editorialVariant == 4 && segments.size < 2) editorialVariant = 2

    val boxes = segments.mapIndexed { index, segment ->
        val isHero = index in heroIndices || (index == secondaryHeroIndex && shotKind == SK_EDITORIAL && editorialVariant == 3)
        val isSemi = index in semiHeroIndices && !isHero
        val emph = isHero || isSemi
        var heroScale: Double
        var supportScale: Double
        var vertical = false
        var rotation = 0.0
        when (shotKind) {
            SK_EDITORIAL -> when (editorialVariant) {
                3 -> { heroScale = 3.8; supportScale = 1.3 }
                4 -> { heroScale = 4.2; supportScale = 1.25; vertical = emph }
                else -> { heroScale = if (editorialVariant == 2) 3.2 else 4.0; supportScale = 1.2; vertical = emph && editorialVariant != 2 }
            }
            SK_IMPACT -> { heroScale = 5.5; supportScale = 1.5 }
            SK_COLLAGE -> { heroScale = 3.2; supportScale = 1.35; vertical = isSemi || index % 4 == 0 }
            SK_RIBBON -> { heroScale = 3.5; supportScale = 1.5 }
            SK_MASK -> { heroScale = 4.5; supportScale = 1.6; vertical = emph }
            SK_POSTER -> { heroScale = 4.4; supportScale = 1.15 }
            else -> { heroScale = 3.0; supportScale = 1.15; vertical = emph && (tableauVariant == 0 || tableauVariant == 1) }
        }
        var fontScale = if (isHero) heroScale else if (isSemi) max(supportScale * 1.35, heroScale * .72) else supportScale
        val rotates = shouldRotateNonCjk(segment, vertical)
        if (rotates) { vertical = false; rotation += PI / 2 }
        val displayText = if (vertical) sonnetVerticalText(segment) else segment.text
        val weight = sonnetRoleWeight(themeWeight, if (isHero) SR_HERO else if (isSemi) SR_SEMI else SR_SUPPORT)
        var target = baseFontSize * fontScale
        val hAdvance = if (rotates) segment.graphemes.sumOf { g ->
            if (g.char.isNotBlank()) max(target * .2, measurer.measure(g.char, weight, target)) else 0.0
        } else measurer.measure(displayText, weight, target)
        var mw = if (rotates) target * 1.2 else hAdvance
        var mh = if (rotates) hAdvance else target * 1.2
        if (vertical) {
            val chars = sonnetColumnChars(segment)
            val adv = chars.filter { it.isNotBlank() }.map { max(target * .2, measurer.measure(it, weight, target)) }
            mw = adv.maxOrNull() ?: target
            mh = max(1, chars.size) * target * .9
        }
        val maxW = width * .82
        val maxH = height * .82
        var fit = 1.0
        if (mw > maxW) fit = min(fit, maxW / mw)
        if (mh > maxH) fit = min(fit, maxH / mh)
        if (fit < 1) { target *= fit; fontScale *= fit; mw *= fit; mh *= fit }
        var pvText: String? = null
        var pvW: Double? = null
        var pvH: Double? = null
        var pvS: Double? = null
        if (shotKind == SK_POSTER && SONNET_CJK.containsMatchIn(segment.text)) {
            val chars = sonnetColumnChars(segment)
            val adv = chars.filter { it.isNotBlank() }.map { max(target * .2, measurer.measure(it, weight, target)) }
            var cw = adv.maxOrNull() ?: target
            var ch = max(1, chars.size) * target * .9
            val vf = minOf(1.0, maxW / cw, maxH / ch)
            cw *= vf; ch *= vf
            pvText = sonnetVerticalText(segment); pvW = cw; pvH = ch; pvS = fontScale * vf
        }
        SBox(index, isHero, isSemi, displayText, pvText, pvW, pvH, pvS, fontScale, vertical, false, rotation, mw, mh, phases[index])
    }.toMutableList()

    val heroBox = boxes.getOrNull(heroIndex)
    if (heroBox != null) {
        if (shotKind == SK_POSTER) layoutSonnetPosterBlocks(boxes, width, height, baseFontSize, posterLayoutSeed)
        else {
            val (flowGap, stackGap) = resolveSonnetFlowGaps(baseFontSize)
            val ctx = SFlowCtx(boxes, heroIndex, width, height, flowGap, stackGap)
            when (shotKind) {
                SK_QUIET -> layoutQuietTableau(ctx, tableauVariant)
                SK_RIBBON -> layoutTrackingRibbon(ctx, ribbonVariant)
                SK_EDITORIAL -> layoutEditorialColumn(ctx, editorialVariant, secondaryHeroIndex)
                SK_COLLAGE -> layoutFragmentCollage(ctx, collageVariant)
                else -> layoutCrossStack(ctx)
            }
        }
        heroBox.enterX = 0.0
        heroBox.enterY = height * .15
        val decorations = ArrayList<SBox>()
        if (shotKind != SK_QUIET && shotKind != SK_POSTER) {
            val heroes = boxes.filter { it.isHero }
            heroes.forEachIndexed { idx, h ->
                decorations += h.copyAsDecoration(
                    (h.fontScale * 3.5).coerceIn(2.8, 5.5),
                    h.x - width * (.1 - idx * .03), h.y - height * (.05 - idx * .02),
                    -.15 + if (idx % 2 == 0) 0.0 else .05, -width * .05, -height * .05,
                )
            }
            if (boxes.size > 1 && heroes.isNotEmpty()) {
                val d = if (boxes.last().isHero) boxes[0] else boxes.last()
                decorations += d.copyAsDecoration(
                    (heroes[0].fontScale * 2.2).coerceIn(1.8, 3.5),
                    heroes[0].x + width * .25, heroes[0].y + height * .15, .08, width * .05, height * .05,
                )
            }
        }
        boxes.addAll(0, decorations)
    }
    return boxes.map { b ->
        SPlacement(
            b.index, b.displayText, b.role ?: if (b.isHero) SR_HERO else if (b.isSemiHero) SR_SEMI else SR_SUPPORT,
            b.fontScale, b.measuredWidth, b.measuredHeight, b.x, b.y, b.rotation, b.enterX, b.enterY,
            b.vertical, b.layoutVertical, b.timingPhase,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// 流式布局

internal class SFlowCtx(
    val boxes: List<SBox>,
    val heroIndex: Int,
    val width: Double,
    val height: Double,
    val flowGap: Double,
    val stackGap: Double,
)

private fun placeWithGlobalFit(ctx: SFlowCtx, place: (Double) -> Unit) {
    val snap = ctx.boxes.map { doubleArrayOf(it.fontScale, it.measuredWidth, it.measuredHeight) }
    val safeHalfW = ctx.width * .48
    val safeHalfH = ctx.height * .46
    for (g in doubleArrayOf(1.0, .92, .84, .76, .68, .6, .52)) {
        ctx.boxes.forEachIndexed { i, b ->
            b.fontScale = snap[i][0] * g; b.measuredWidth = snap[i][1] * g; b.measuredHeight = snap[i][2] * g
        }
        place(g)
        if (ctx.boxes.all { abs(it.x) + it.measuredWidth / 2 <= safeHalfW + .5 && abs(it.y) + it.measuredHeight / 2 <= safeHalfH + .5 }) return
    }
}

private fun layoutQuietTableau(ctx: SFlowCtx, variant: Int) {
    val boxes = ctx.boxes
    val hero = boxes[ctx.heroIndex]
    val card = variant == 2 || variant == 3
    boxes.forEach { it.layoutVertical = !card }
    val safeHalfH = ctx.height * .46
    placeWithGlobalFit(ctx) {
        hero.x = 0.0
        hero.y = if (card) 0.0 else -ctx.height * .1
        val stagger = if (variant == 3) 70.0 else 0.0
        val columnStep = boxes.maxOf { it.measuredWidth } + ctx.stackGap + stagger
        fun xFor(b: SBox, i: Int) = when (variant) {
            1 -> hero.x - hero.measuredWidth / 2 + b.measuredWidth / 2
            3 -> hero.x + (if (i % 2 == 0) 1 else -1) * 35
            else -> hero.x
        }
        var column = 0
        var y = hero.y - hero.measuredHeight / 2 - ctx.stackGap
        for (i in ctx.heroIndex - 1 downTo 0) {
            val b = boxes[i]
            if (y - b.measuredHeight < -safeHalfH) { column++; y = safeHalfH }
            b.x = xFor(b, i) + column * columnStep
            b.y = y - b.measuredHeight / 2
            y -= b.measuredHeight + ctx.stackGap
            when (variant) {
                1 -> { b.enterX = 20.0; b.enterY = 0.0 }
                3 -> { b.enterX = if (b.x > hero.x) 30.0 else -30.0; b.enterY = 0.0 }
                else -> { b.enterX = 0.0; b.enterY = 20.0 }
            }
        }
        column = 0
        y = hero.y + hero.measuredHeight / 2 + ctx.stackGap
        for (i in ctx.heroIndex + 1 until boxes.size) {
            val b = boxes[i]
            if (y + b.measuredHeight > safeHalfH) { column++; y = -safeHalfH }
            b.x = xFor(b, i) - column * columnStep
            b.y = y + b.measuredHeight / 2
            y += b.measuredHeight + ctx.stackGap
            when (variant) {
                1 -> { b.enterX = -20.0; b.enterY = 0.0 }
                3 -> { b.enterX = if (b.x > hero.x) 30.0 else -30.0; b.enterY = 0.0 }
                else -> { b.enterX = 0.0; b.enterY = -20.0 }
            }
        }
    }
}

private fun layoutTrackingRibbon(ctx: SFlowCtx, variant: Int) {
    val boxes = ctx.boxes
    val hero = boxes[ctx.heroIndex]
    boxes.forEach { it.layoutVertical = false }
    placeWithGlobalFit(ctx) {
        hero.x = 0.0; hero.y = 0.0
        fun alignY(b: SBox, i: Int) = when (variant) {
            1 -> hero.y + hero.measuredHeight / 2 - b.measuredHeight / 2
            2 -> hero.y - hero.measuredHeight / 2 + b.measuredHeight / 2
            else -> hero.y + if (i % 2 == 0) 10 else -10
        }
        val enter = if (variant == 2) 20.0 else 30.0
        var x = hero.x - hero.measuredWidth / 2 - ctx.flowGap
        for (i in ctx.heroIndex - 1 downTo 0) {
            val b = boxes[i]
            b.x = x - b.measuredWidth / 2; b.y = alignY(b, i)
            x -= b.measuredWidth + ctx.flowGap
            b.enterX = enter; b.enterY = 0.0
        }
        x = hero.x + hero.measuredWidth / 2 + ctx.flowGap
        for (i in ctx.heroIndex + 1 until boxes.size) {
            val b = boxes[i]
            b.x = x + b.measuredWidth / 2; b.y = alignY(b, i)
            x += b.measuredWidth + ctx.flowGap
            b.enterX = -enter; b.enterY = 0.0
        }
    }
}

private fun layoutEditorialColumn(ctx: SFlowCtx, variant: Int, secondaryHeroIndex: Int) {
    val boxes = ctx.boxes
    val hi = ctx.heroIndex
    val hero = boxes[hi]
    val w = ctx.width
    val h = ctx.height
    val flowGap = ctx.flowGap
    val stackGap = ctx.stackGap
    when (variant) {
        0 -> {
            boxes.forEach { it.layoutVertical = true }
            placeWithGlobalFit(ctx) {
                hero.x = -w * .15; hero.y = 0.0
                var y = hero.y - hero.measuredHeight / 2 + stackGap * .5
                for (i in 0 until hi) {
                    val b = boxes[i]
                    b.x = hero.x + hero.measuredWidth / 2 + flowGap + b.measuredWidth / 2
                    b.y = y + b.measuredHeight / 2
                    y += b.measuredHeight + stackGap
                    b.enterX = -20.0; b.enterY = 0.0
                }
                y = hero.y - hero.measuredHeight / 2 + stackGap * .5
                for (i in hi + 1 until boxes.size) {
                    val b = boxes[i]
                    b.x = hero.x - hero.measuredWidth / 2 - flowGap - b.measuredWidth / 2
                    b.y = y + b.measuredHeight / 2
                    y += b.measuredHeight + stackGap
                    b.enterX = 20.0; b.enterY = 0.0
                }
            }
        }
        1 -> {
            boxes.forEach { it.layoutVertical = true }
            placeWithGlobalFit(ctx) {
                val rightEdge = w * .28
                val safeHalfH = h * .46
                val railStep = boxes.maxOf { it.measuredWidth } + stackGap
                val total = boxes.sumOf { it.measuredHeight } + stackGap * (boxes.size - 1)
                val fitsSingle = boxes.sumOf { it.measuredHeight } * .52 + stackGap * (boxes.size - 1) <= safeHalfH * 2
                if (fitsSingle) {
                    var y = -total / 2
                    boxes.forEach { b ->
                        b.x = rightEdge - b.measuredWidth / 2; b.y = y + b.measuredHeight / 2
                        y += b.measuredHeight + stackGap
                        b.enterX = 20.0; b.enterY = 0.0
                    }
                    return@placeWithGlobalFit
                }
                var rail = 0
                var y = -safeHalfH
                boxes.forEach { b ->
                    if (y + b.measuredHeight > safeHalfH) { rail++; y = -safeHalfH }
                    b.x = (rightEdge - rail * railStep) - b.measuredWidth / 2
                    b.y = y + b.measuredHeight / 2
                    y += b.measuredHeight + stackGap
                    b.enterX = 20.0; b.enterY = 0.0
                }
            }
        }
        2 -> {
            boxes.forEach { it.layoutVertical = false }
            placeWithGlobalFit(ctx) {
                hero.x = 0.0; hero.y = -h * .25
                val before = boxes.subList(0, hi)
                val after = boxes.subList(hi + 1, boxes.size)
                if (before.isNotEmpty()) {
                    val kh = before.maxOf { it.measuredHeight }
                    val kw = before.sumOf { it.measuredWidth } + flowGap * (before.size - 1)
                    val ky = hero.y - hero.measuredHeight / 2 - stackGap - kh / 2
                    var x = hero.x - kw / 2
                    before.forEach { b ->
                        b.x = x + b.measuredWidth / 2; b.y = ky
                        x += b.measuredWidth + flowGap
                        b.enterX = 0.0; b.enterY = -20.0
                    }
                }
                val leftAnchor = hero.x - hero.measuredWidth * .25 - flowGap
                val rightAnchor = hero.x + hero.measuredWidth * .25 + flowGap
                var y = hero.y + hero.measuredHeight / 2 + stackGap
                var pair = 0
                while (pair < after.size) {
                    val l = after[pair]
                    val r = after.getOrNull(pair + 1)
                    val rowH = max(l.measuredHeight, r?.measuredHeight ?: 0.0)
                    l.x = leftAnchor - l.measuredWidth / 2; l.y = y + l.measuredHeight / 2
                    l.enterX = -20.0; l.enterY = 0.0
                    if (r != null) {
                        r.x = rightAnchor + r.measuredWidth / 2; r.y = y + r.measuredHeight / 2
                        r.enterX = 20.0; r.enterY = 0.0
                    }
                    y += rowH + stackGap
                    pair += 2
                }
            }
        }
        3 -> {
            boxes.forEach { it.layoutVertical = false }
            placeWithGlobalFit(ctx) {
                hero.x = 0.0; hero.y = 0.0
                val first = min(hi, secondaryHeroIndex)
                val line1 = boxes.subList(0, first + 1)
                val line2 = boxes.subList(first + 1, boxes.size)
                val l1h = line1.maxOf { it.measuredHeight }
                val l2h = line2.maxOfOrNull { it.measuredHeight } ?: Double.NEGATIVE_INFINITY
                val total = l1h + stackGap + l2h
                val l1y = hero.y - total / 2 + l1h / 2
                val l2y = l1y + l1h / 2 + stackGap + l2h / 2
                fun lay(line: List<SBox>, ly: Double, ex: Double): Double {
                    val lw = line.sumOf { it.measuredWidth } + flowGap * (line.size - 1)
                    var x = -lw / 2
                    line.forEach { b ->
                        b.x = x + b.measuredWidth / 2; b.y = ly
                        x += b.measuredWidth + flowGap
                        b.enterX = ex; b.enterY = 0.0
                    }
                    return lw
                }
                val w1 = lay(line1, l1y, 30.0)
                val w2 = lay(line2, l2y, -30.0)
                val off = max(w1, w2) * .12
                line1.forEach { it.x -= off }
                line2.forEach { it.x += off }
            }
        }
        4 -> {
            boxes.forEachIndexed { i, b -> b.layoutVertical = i == hi }
            placeWithGlobalFit(ctx) {
                val heroOnRight = hi == boxes.size - 1
                val blockLeft = -w * .40
                val blockRight = w * .40
                var y = -h * .34
                fun flowWords(indices: List<Int>, region: (Double) -> Pair<Double, Double>) {
                    var (left, right) = region(y)
                    var x = left
                    var rowH = 0.0
                    for (idx in indices) {
                        val b = boxes[idx]
                        if (x > left && x + b.measuredWidth > right) {
                            y += rowH + stackGap
                            val r = region(y); left = r.first; right = r.second
                            x = left; rowH = 0.0
                        }
                        b.x = x + b.measuredWidth / 2; b.y = y + b.measuredHeight / 2
                        b.enterX = if (heroOnRight) -25.0 else 25.0; b.enterY = 0.0
                        x += b.measuredWidth + flowGap
                        rowH = max(rowH, b.measuredHeight)
                    }
                    if (indices.isNotEmpty()) y += rowH
                }
                flowWords((0 until hi).toList()) { blockLeft to blockRight }
                y += stackGap
                val pillarLeft = if (heroOnRight) blockRight - hero.measuredWidth else blockLeft
                hero.x = pillarLeft + hero.measuredWidth / 2
                hero.y = y + hero.measuredHeight / 2
                val pillarBottom = y + hero.measuredHeight + stackGap
                val besideLeft = if (heroOnRight) blockLeft else pillarLeft + hero.measuredWidth + flowGap
                val besideRight = if (heroOnRight) pillarLeft - flowGap else blockRight
                flowWords((hi + 1 until boxes.size).toList()) { top -> if (top < pillarBottom - .5) besideLeft to besideRight else blockLeft to blockRight }
            }
        }
    }
}

private class SRect(val left: Double, val right: Double, val top: Double, val bottom: Double)

private fun layoutFragmentCollage(ctx: SFlowCtx, variant: Int) {
    val boxes = ctx.boxes
    val hero = boxes[ctx.heroIndex]
    fun sep(a: SRect, b: SRect) = max(max(a.left - b.right, b.left - a.right), max(a.top - b.bottom, b.top - a.bottom))
    boxes.forEachIndexed { i, b ->
        if (i == ctx.heroIndex) return@forEachIndexed
        if (abs((b.rotation / (PI / 2)).roundToInt() % 2) == 1) {
            val rw = b.measuredHeight; b.measuredHeight = b.measuredWidth; b.measuredWidth = rw
        }
        b.rotation = 0.0
    }
    placeWithGlobalFit(ctx) { gs ->
        hero.x = 0.0; hero.y = 0.0
        val baseRadius = hypot(hero.measuredWidth, hero.measuredHeight) / 2 + ctx.stackGap
        val count = max(1, boxes.size - 1)
        val squash = .65
        val placed = arrayListOf(SRect(hero.x - hero.measuredWidth / 2, hero.x + hero.measuredWidth / 2, hero.y - hero.measuredHeight / 2, hero.y + hero.measuredHeight / 2))
        var angle = PI / 4
        var support = 0
        for (i in boxes.indices) {
            if (i == ctx.heroIndex) continue
            val b = boxes[i]
            var radius = baseRadius
            radius += when (variant) {
                1 -> (35 + (support.toDouble() / count) * 150) * gs
                2 -> (if (support % 2 == 1) 140.0 else 50.0) * gs
                else -> (45 + ((support * 23) % 90)) * gs
            }
            support++
            var cand = angle
            var rect = SRect(0.0, 0.0, 0.0, 0.0)
            var rr = radius
            var clear = false
            var ring = 0
            while (ring < 14 && !clear) {
                for (attempt in 0 until 400) {
                    rect = SRect(
                        cos(cand) * rr - b.measuredWidth / 2, cos(cand) * rr + b.measuredWidth / 2,
                        sin(cand) * rr * squash - b.measuredHeight / 2, sin(cand) * rr * squash + b.measuredHeight / 2,
                    )
                    if (placed.all { sep(it, rect) >= ctx.flowGap }) { clear = true; break }
                    cand += .07
                }
                if (!clear) rr += (36 + ring * 12) * gs
                ring++
            }
            angle = cand + .02
            placed += rect
            b.x = hero.x + cos(cand) * rr
            b.y = hero.y + sin(cand) * rr * squash
            b.layoutVertical = abs(cos(cand)) >= abs(sin(cand))
            b.enterX = cos(cand) * -60
            b.enterY = sin(cand) * -60
        }
    }
}

private fun layoutCrossStack(ctx: SFlowCtx) {
    val boxes = ctx.boxes
    val hi = ctx.heroIndex
    val hero = boxes[hi]
    val stackGap = ctx.stackGap
    val topCount = hi / 2
    val afterCount = boxes.size - 1 - hi
    val rightCount = ceil(afterCount / 2.0).toInt()
    fun fillColumn(column: List<SBox>): Double {
        if (column.isEmpty()) return 0.0
        val available = max(0.0, ctx.height * .46 - hero.measuredHeight / 2 - stackGap)
        if (available <= 0) return 0.0
        val gaps = stackGap * (column.size - 1)
        val content = column.sumOf { it.measuredHeight }
        val target = available * .72
        if (content + gaps < target) {
            val boost = min(2.2, (target - gaps) / max(1.0, content))
            column.forEach { b ->
                val capped = min(boost, (hero.fontScale * .6) / b.fontScale)
                if (capped > 1.05) { b.fontScale *= capped; b.measuredWidth *= capped; b.measuredHeight *= capped }
            }
        }
        if (column.size < 2) return 0.0
        val grown = column.sumOf { it.measuredHeight }
        val pitch = (available * .95 - grown) / (column.size - 1)
        return max(0.0, min(stackGap * 2, pitch - stackGap))
    }
    placeWithGlobalFit(ctx) {
        hero.x = 0.0; hero.y = 0.0
        val topStretch = fillColumn(boxes.subList(0, topCount))
        val bottomStretch = fillColumn(boxes.subList(min(boxes.size, hi + rightCount + 1), boxes.size))
        var x = hero.x - hero.measuredWidth / 2 - stackGap
        for (i in hi - 1 downTo topCount) {
            val b = boxes[i]
            b.layoutVertical = false
            b.x = x - b.measuredWidth / 2; b.y = hero.y + if (i % 2 == 0) 10 else -10
            x -= b.measuredWidth + ctx.flowGap
            b.enterX = -30.0; b.enterY = 0.0
        }
        var y = hero.y - hero.measuredHeight / 2 - stackGap
        for (i in topCount - 1 downTo 0) {
            val b = boxes[i]
            b.layoutVertical = true
            b.x = hero.x + if (i % 2 == 0) 15 else -15; b.y = y - b.measuredHeight / 2
            y -= b.measuredHeight + stackGap + topStretch
            b.enterX = 0.0; b.enterY = -30.0
        }
        x = hero.x + hero.measuredWidth / 2 + stackGap
        for (i in hi + 1..hi + rightCount) {
            val b = boxes[i]
            b.layoutVertical = false
            b.x = x + b.measuredWidth / 2; b.y = hero.y + if (i % 2 == 0) 10 else -10
            x += b.measuredWidth + ctx.flowGap
            b.enterX = 30.0; b.enterY = 0.0
        }
        y = hero.y + hero.measuredHeight / 2 + stackGap
        for (i in hi + rightCount + 1 until boxes.size) {
            val b = boxes[i]
            b.layoutVertical = true
            b.x = hero.x + if (i % 2 == 0) 15 else -15; b.y = y + b.measuredHeight / 2
            y += b.measuredHeight + stackGap + bottomStretch
            b.enterX = 0.0; b.enterY = 30.0
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 海报块：主角词各占一带，配角词像标签一样排在旁边（横向或竖向流）

private class PFlowRect(var u: Double, var v: Double, var uSize: Double, var vSize: Double)
private class PPlacement(val box: SBox, val rect: PFlowRect, var scale: Double, val vertical: Boolean)
private class PFloat(val extent: Double, val vBottom: Double)
private class PItem(val zone: SBox?, val group: List<SBox>?)

private fun partitionPosterItems(boxes: List<SBox>): List<PItem> {
    val items = ArrayList<PItem>()
    var group = ArrayList<SBox>()
    for (b in boxes) {
        if (b.isHero || b.isSemiHero) {
            if (group.isNotEmpty()) items += PItem(null, group)
            group = ArrayList()
            items += PItem(b, null)
        } else group += b
    }
    if (group.isNotEmpty()) items += PItem(null, group)
    return items
}

private class PAttempt(val placements: List<PPlacement>, var vTotal: Double)

private fun attemptPosterFlow(boxes: List<SBox>, horizontal: Boolean, spaceU: Double, spaceV: Double, gs: Double, chipGap: Double, lineGap: Double, seed: Long): PAttempt {
    val items = partitionPosterItems(boxes)
    val placements = ArrayList<PPlacement>()
    val floats = ArrayList<PFloat>()
    var v = 0.0
    var ownBandEnd = ((seed shr 1) and 1L) == 1L
    class Dims(val useVertical: Boolean, val baseScale: Double, val w: Double, val h: Double)
    fun measure(b: SBox): Dims {
        val uv = !horizontal && b.verticalMeasuredWidth != null && b.verticalMeasuredHeight != null && b.verticalFontScale != null
        return Dims(uv, if (uv) b.verticalFontScale!! else b.fontScale,
            (if (uv) b.verticalMeasuredWidth!! else b.measuredWidth) * gs,
            (if (uv) b.verticalMeasuredHeight!! else b.measuredHeight) * gs)
    }
    fun flowSize(w: Double, h: Double) = if (horizontal) w to h else h to w
    fun prune() { floats.removeAll { it.vBottom <= v } }
    items.forEachIndexed { itemIndex, item ->
        prune()
        if (item.group != null) {
            val reserved = floats.sumOf { it.extent }
            val capacity = max(chipGap * 2, spaceU - reserved)
            val uStart = reserved
            class Chip(val box: SBox, val dims: Dims, val uSize: Double, val vSize: Double, var shrink: Double = 1.0)
            val chips = item.group.map { b -> val d = measure(b); val (us, vs) = flowSize(d.w, d.h); Chip(b, d, us, vs) }
            var line = ArrayList<Chip>()
            var used = 0.0
            fun flush() {
                if (line.isEmpty()) return
                val lineV = line.maxOf { it.vSize * it.shrink }
                val leftover = capacity - used
                val spread = if (line.size > 1 && leftover > 0) min(leftover / (line.size - 1), chipGap * 2.5) else 0.0
                var u = uStart
                line.forEach { c ->
                    placements += PPlacement(c.box, PFlowRect(u, v, c.uSize * c.shrink, c.vSize * c.shrink), c.dims.baseScale * gs * c.shrink, c.dims.useVertical)
                    u += c.uSize * c.shrink + chipGap + spread
                }
                v += lineV + lineGap
                prune()
                line = ArrayList(); used = 0.0
            }
            for (c in chips) {
                val needed = used + (if (line.isNotEmpty()) chipGap else 0.0) + c.uSize
                if (needed > capacity && line.isNotEmpty()) flush()
                if (c.uSize > capacity) {
                    c.shrink = max(.5, capacity / c.uSize)
                    used = 0.0
                    line += c
                    flush()
                    continue
                }
                used += (if (line.isNotEmpty()) chipGap else 0.0) + c.uSize
                line += c
            }
            flush()
            return@forEachIndexed
        }
        val zone = item.zone!!
        v = max(max(v, floats.maxOfOrNull { it.vBottom } ?: Double.NEGATIVE_INFINITY), 0.0)
        floats.clear()
        val d = measure(zone)
        val (fu, fv) = flowSize(d.w, d.h)
        val followed = items.getOrNull(itemIndex + 1)?.group != null
        val shrink = minOf(1.0, (spaceU * (if (followed) .62 else .9)) / fu, (spaceV * .66) / fv)
        val us = fu * shrink
        val vs = fv * shrink
        val u = if (items.size == 1) (spaceU - us) / 2 else if (followed) 0.0 else if (ownBandEnd) spaceU - us else 0.0
        placements += PPlacement(zone, PFlowRect(u, v, us, vs), d.baseScale * gs * shrink, d.useVertical)
        if (followed) floats += PFloat(us + chipGap, v + vs + lineGap)
        else { v += vs + lineGap; ownBandEnd = !ownBandEnd }
    }
    return PAttempt(placements, placements.maxOfOrNull { it.rect.v + it.rect.vSize }?.let { max(0.0, it) } ?: 0.0)
}

private fun layoutSonnetPosterBlocks(boxes: List<SBox>, width: Double, height: Double, baseFontSize: Double, seed: Long) {
    if (boxes.isEmpty()) return
    val gap = (baseFontSize * .35).coerceIn(16.0, 40.0)
    val lineGap = gap * 1.15
    val cx = -width * .42
    val cy = -height * .40
    val cw = width * .84
    val ch = height * .80
    val horizontal = seed % 2 == 0L
    val su = if (horizontal) cw else ch
    val sv = if (horizontal) ch else cw
    var attempt = attemptPosterFlow(boxes, horizontal, su, sv, 1.0, gap, lineGap, seed)
    for (g in doubleArrayOf(.92, .84, .76, .68, .6, .52)) {
        if (attempt.vTotal <= sv + .5) break
        attempt = attemptPosterFlow(boxes, horizontal, su, sv, g, gap, lineGap, seed)
    }
    if (attempt.vTotal > sv) {
        val f = sv / attempt.vTotal
        attempt.placements.forEach { p -> p.rect.u *= f; p.rect.v *= f; p.rect.uSize *= f; p.rect.vSize *= f; p.scale *= f }
        attempt.vTotal = sv
    }
    val vShift = max(0.0, (sv - attempt.vTotal) / 2)
    for (p in attempt.placements) {
        val b = p.box
        val r = p.rect
        val rv = r.v + vShift
        val sx: Double; val sy: Double; val sw: Double; val sh: Double
        if (horizontal) { sx = cx + r.u; sy = cy + rv; sw = r.uSize; sh = r.vSize }
        else { sx = cx + cw - rv - r.vSize; sy = cy + r.u; sw = r.vSize; sh = r.uSize }
        b.fontScale = p.scale
        b.measuredWidth = sw; b.measuredHeight = sh
        b.x = sx + sw / 2; b.y = sy + sh / 2
        b.rotation = 0.0
        b.vertical = p.vertical
        if (p.vertical && b.verticalDisplayText != null) b.displayText = b.verticalDisplayText
        b.layoutVertical = !horizontal
        if (horizontal) {
            b.enterX = (if (sx + sw / 2 < 0) -1 else 1) * min(28.0, baseFontSize * .45)
            b.enterY = min(18.0, baseFontSize * .25)
        } else {
            b.enterX = min(18.0, baseFontSize * .25)
            b.enterY = (if (sy + sh / 2 < 0) -1 else 1) * min(28.0, baseFontSize * .45)
        }
    }
}

