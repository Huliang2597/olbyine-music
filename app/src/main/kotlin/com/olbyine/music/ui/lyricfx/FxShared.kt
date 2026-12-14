// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 各样式共用的小工具：渲染提示（utils/lyrics/renderHints.ts）、逐词时序（glowWordTiming.ts）、颜色（colorMix.ts）、
// 字素拆分与逐字时间线（graphemeTiming.ts）、关键词着色（wordColoring.ts）、字体、发光 / 模糊文字、缓动与弹簧。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// 渲染提示

internal enum class FxTransition { NORMAL, FAST, NONE }
internal enum class FxReveal { NORMAL, FAST, INSTANT }

internal class FxHints(
    val rawDuration: Double,
    val renderEnd: Double,
    val transition: FxTransition,
    val reveal: FxReveal,
) {
    /** 词提前多久进入 active（glowWordTiming 的 wordLookahead）。 */
    val lookahead: Double get() = when (reveal) { FxReveal.INSTANT -> 0.03; FxReveal.FAST -> 0.08; FxReveal.NORMAL -> 0.15 }

    fun activeEnd(word: FxWord): Double = when (reveal) {
        FxReveal.INSTANT -> renderEnd
        FxReveal.FAST -> min(renderEnd, max(word.end, word.start + 0.12))
        FxReveal.NORMAL -> word.end
    }

    fun displayDuration(word: FxWord): Double {
        val floor = when (reveal) { FxReveal.INSTANT -> 0.08; FxReveal.FAST -> 0.12; FxReveal.NORMAL -> 0.1 }
        return max(activeEnd(word) - word.start, floor)
    }
}

internal class FxTransitionTiming(val enter: Double, val exit: Double, val passHold: Double)

internal fun fxTransitionTiming(raw: Double, transition: FxTransition, reveal: FxReveal): FxTransitionTiming = when (transition) {
    FxTransition.NONE -> FxTransitionTiming(0.0, 0.0, 0.0)
    FxTransition.FAST -> FxTransitionTiming(
        (raw * 0.45).coerceIn(0.045, 0.06),
        (raw * 0.22).coerceIn(0.03, 0.04),
        if (reveal == FxReveal.INSTANT) 0.0 else 0.03,
    )
    FxTransition.NORMAL -> FxTransitionTiming(
        min(0.42, max(0.22, max(raw, 0.12) * 0.34)),
        min(0.32, max(0.18, max(raw, 0.12) * 0.18)),
        if (reveal == FxReveal.INSTANT) 0.0 else 0.06,
    )
}

internal fun buildFxHints(line: FxLine): FxHints {
    val raw = max(line.end - line.start, 0.0)
    val transition = when { raw < 0.10 -> FxTransition.NONE; raw < 0.18 -> FxTransition.FAST; else -> FxTransition.NORMAL }
    val reveal = when (transition) { FxTransition.NONE -> FxReveal.INSTANT; FxTransition.FAST -> FxReveal.FAST; FxTransition.NORMAL -> FxReveal.NORMAL }
    val renderEnd = if (transition == FxTransition.NONE) {
        max(line.end, line.start + 0.067)
    } else {
        val timing = fxTransitionTiming(raw, transition, reveal)
        val lastWordEnd = line.words.lastOrNull()?.end ?: line.end
        val passStart = max(lastWordEnd, line.start) + timing.passHold
        val exitStart = if (transition == FxTransition.FAST) {
            maxOf(line.start + timing.enter + 0.01, passStart, line.end - timing.exit)
        } else max(passStart, line.end - timing.exit)
        max(line.end, exitStart + timing.exit)
    }
    return FxHints(raw, renderEnd, transition, reveal)
}

// ---------------------------------------------------------------------------------------------
// 数学与缓动

internal fun clamp01(v: Float) = v.coerceIn(0f, 1f)
internal fun clamp01(v: Double) = v.coerceIn(0.0, 1.0)
internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
internal fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = clamp01((x - e0) / (e1 - e0))
    return t * t * (3 - 2 * t)
}
internal fun easeOutCubic(t: Float): Float { val u = 1 - clamp01(t); return 1 - u * u * u }
internal fun easeInCubic(t: Float): Float { val u = clamp01(t); return u * u * u }
internal fun easeInOut(t: Float): Float { val u = clamp01(t); return if (u < .5f) 4 * u * u * u else 1 - (-2 * u + 2).let { it * it * it } / 2 }
internal fun easeOutBack(t: Float, s: Float = 1.70158f): Float { val u = clamp01(t) - 1; return 1 + (s + 1) * u * u * u + s * u * u }

/**
 * framer-motion 的弹簧（质量 1）从 0 走到 1 的位置，elapsed 秒。欠阻尼时会稍微冲过头。
 * 整个动画只由时间算出，所以不需要逐帧积分。
 */
internal fun springStep(elapsed: Double, stiffness: Double = 200.0, damping: Double = 20.0, mass: Double = 1.0): Float {
    if (elapsed <= 0) return 0f
    val w0 = sqrt(stiffness / mass)
    // 一律不过冲：阻尼至少取临界值，换句时只滑到位，不回弹
    val zeta = maxOf(1.0, damping / (2 * sqrt(stiffness * mass)))
    val v = if (zeta < 1) {
        val wd = w0 * sqrt(1 - zeta * zeta)
        1 - exp(-zeta * w0 * elapsed) * (cos(wd * elapsed) + zeta * w0 / wd * sin(wd * elapsed))
    } else {
        1 - exp(-w0 * elapsed) * (1 + w0 * elapsed)
    }
    return v.toFloat()
}

/** 0..1 的 tween 进度。 */
internal fun tween(elapsed: Double, duration: Double): Float = if (duration <= 0) 1f else clamp01((elapsed / duration).toFloat())

// ---------------------------------------------------------------------------------------------
// 颜色

internal fun withAlpha(color: Int, alpha: Float): Int =
    (color and 0xffffff) or ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24)

internal fun mulAlpha(color: Int, alpha: Float): Int =
    (color and 0xffffff) or (((color ushr 24) * alpha.coerceIn(0f, 1f)).roundToInt() shl 24)

internal fun mixColor(a: Int, b: Int, t: Float): Int {
    val u = clamp01(t)
    fun ch(s: Int) = (((a ushr s) and 0xff) + (((b ushr s) and 0xff) - ((a ushr s) and 0xff)) * u).roundToInt() shl s
    return ch(24) or ch(16) or ch(8) or ch(0)
}

/** 颜色太暗时发光看不出来：最亮通道从 110 到 160 渐入（colorMix.resolveGlowColorStrength）。 */
internal fun glowStrength(color: Int): Float {
    val m = maxOf(Color.red(color), Color.green(color), Color.blue(color))
    return smoothstep(0f, 1f, (m - 110f) / 50f)
}

internal fun luminance(color: Int): Float =
    (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f

internal fun parseFxColor(s: String, fallback: Int): Int = runCatching { Color.parseColor(s.trim()) }.getOrDefault(fallback)

// ---------------------------------------------------------------------------------------------
// 随机

/** FNV-1a 32 位。 */
internal fun fxHash(s: String): Int {
    var h = 0x811c9dc5.toInt()
    for (c in s) { h = h xor c.code; h *= 0x01000193 }
    return h
}

/** mulberry32，和上游同一个生成器，同一个种子出同一串数。 */
internal class FxRng(seed: Int) {
    private var a = seed
    fun next(): Double {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL) / 4294967296.0
    }
    fun range(lo: Double, hi: Double) = lo + (hi - lo) * next()
    fun rangeF(lo: Float, hi: Float) = (lo + (hi - lo) * next()).toFloat()
    fun int(n: Int) = (next() * n).toInt().coerceIn(0, max(0, n - 1))
    fun chance(p: Double) = next() < p
    fun <T> pick(list: List<T>): T = list[int(list.size)]
}

/** 一个确定的 0..1 值：同样的 key 永远得到同样的数（代替上游组件里的 Math.random()）。 */
internal fun fxNoise(vararg parts: Any?): Float = FxRng(fxHash(parts.joinToString("|"))).next().toFloat()

// ---------------------------------------------------------------------------------------------
// 字素

private val graphemeIterator = ThreadLocal.withInitial { BreakIterator.getCharacterInstance() }

internal fun splitGraphemes(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val it = graphemeIterator.get()!!
    it.setText(text)
    val out = ArrayList<String>(text.length)
    var start = it.first()
    var end = it.next()
    while (end != BreakIterator.DONE) { out += text.substring(start, end); start = end; end = it.next() }
    return out
}

internal class FxGrapheme(val text: String, val start: Double, val end: Double, val offset: Int)

private val CJK = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
internal fun isCjk(text: String) = CJK.containsMatchIn(text)
internal fun hasReadableText(text: String?): Boolean = !text.isNullOrBlank() && text.any { it.isLetterOrDigit() }

/** 一个词里的每个字素平分词的时长（buildEvenGraphemeTimings）。 */
internal fun wordGraphemes(word: FxWord, baseOffset: Int = 0): List<FxGrapheme> {
    val parts = splitGraphemes(word.text)
    if (parts.isEmpty()) return emptyList()
    val step = (word.end - word.start) / parts.size
    var offset = baseOffset
    return parts.mapIndexed { i, g ->
        FxGrapheme(g, word.start + step * i, word.start + step * (i + 1), offset).also { offset += g.length }
    }
}

/**
 * 整行的逐字时间线（buildLineGraphemeTimeline）：把词的时间映射到整行文字的字素上，
 * 词之间的空格 / 标点拿后一个词的开始时间，找不到的字素沿用上一个已知时间。
 */
internal fun lineGraphemes(line: FxLine): List<FxGrapheme> {
    val parts = splitGraphemes(line.text)
    if (parts.isEmpty()) return emptyList()
    if (line.words.isEmpty()) {
        val step = (line.end - line.start) / parts.size
        var off = 0
        return parts.mapIndexed { i, g -> FxGrapheme(g, line.start + step * i, line.start + step * (i + 1), off).also { off += g.length } }
    }
    val starts = DoubleArray(parts.size) { Double.NaN }
    val ends = DoubleArray(parts.size) { Double.NaN }
    val offsets = IntArray(parts.size)
    run { var o = 0; for (i in parts.indices) { offsets[i] = o; o += parts[i].length } }
    var cursor = 0
    for (word in line.words) {
        val pos = line.text.indexOf(word.text, cursor).takeIf { it >= 0 && word.text.isNotEmpty() } ?: continue
        val wg = wordGraphemes(word)
        var gi = offsets.indexOfFirst { it >= pos }.takeIf { it >= 0 } ?: continue
        // 词前的空隙：拿这个词的开始时间。
        for (k in 0 until gi) if (starts[k].isNaN() && offsets[k] >= cursor) { starts[k] = word.start; ends[k] = word.start }
        for (g in wg) {
            if (gi >= parts.size) break
            starts[gi] = g.start; ends[gi] = g.end; gi++
        }
        cursor = pos + word.text.length
    }
    var last = line.start
    return parts.mapIndexed { i, g ->
        if (starts[i].isNaN()) { starts[i] = last; ends[i] = last } else last = ends[i]
        FxGrapheme(g, starts[i], ends[i], offsets[i])
    }
}

/**
 * 没有逐字时间的行（LRC）：按字素切成「词」均分整行时长。拉丁文按空格切词，CJK 一字一词。
 */
internal fun synthesizeWords(text: String, start: Double, end: Double): List<FxWord> {
    val tokens = ArrayList<String>()
    val sb = StringBuilder()
    for (g in splitGraphemes(text)) {
        val cjk = isCjk(g)
        if (g.isBlank()) {
            if (sb.isNotEmpty()) { sb.append(g); tokens += sb.toString(); sb.clear() } else if (tokens.isNotEmpty()) tokens[tokens.lastIndex] = tokens.last() + g
        } else if (cjk) {
            if (sb.isNotEmpty()) { tokens += sb.toString(); sb.clear() }
            tokens += g
        } else sb.append(g)
    }
    if (sb.isNotEmpty()) tokens += sb.toString()
    if (tokens.isEmpty()) return emptyList()
    val weights = tokens.map { t -> max(1, t.trim().length).toDouble() }
    val total = weights.sum()
    val span = max(0.05, end - start)
    var at = start
    return tokens.mapIndexed { i, t ->
        val d = span * weights[i] / total
        FxWord(t, at, at + d).also { at += d }
    }
}

// ---------------------------------------------------------------------------------------------
// 关键词着色

internal class FxColorRange(val start: Int, val end: Int, val color: Int, val priority: Int)

/** 一行里命中关键词表的区间（buildWordColorRanges），区间互不重叠，按长词优先。 */
internal fun wordColorRanges(lineText: String, wordColors: Map<String, Int>): List<FxColorRange> {
    if (lineText.isEmpty() || wordColors.isEmpty()) return emptyList()
    val ranges = ArrayList<FxColorRange>()
    val english = HashMap<String, Pair<Int, Int>>()
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == '_' }
    for ((rawTarget, color) in wordColors) {
        val target = rawTarget.trim()
        if (target.isEmpty()) continue
        if (isCjk(target)) {
            var cursor = 0
            while (cursor < lineText.length) {
                val at = lineText.indexOf(target, cursor)
                if (at < 0) break
                ranges += FxColorRange(at, at + target.length, color, target.length)
                cursor = at + max(target.length, 1)
            }
        } else {
            val words = target.split(Regex("\\s+")).map(::norm).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            val priority = words.maxOf { it.length }
            for (w in words) { val cur = english[w]; if (cur == null || priority > cur.second) english[w] = color to priority }
        }
    }
    if (english.isNotEmpty()) {
        for (m in Regex("\\w+").findAll(lineText)) {
            val hit = english[norm(m.value)] ?: continue
            ranges += FxColorRange(m.range.first, m.range.last + 1, hit.first, hit.second)
        }
    }
    val selected = ArrayList<FxColorRange>()
    for (r in ranges.sortedWith(compareByDescending<FxColorRange> { it.priority }.thenBy { it.start }.thenBy { it.end })) {
        if (selected.none { it.start < r.end && r.start < it.end }) selected += r
    }
    return selected.sortedBy { it.start }
}

internal fun List<FxColorRange>.colorAt(start: Int, end: Int): Int? =
    firstOrNull { it.start < end && start < it.end }?.color

/** 单个词查关键词色（resolveWordColor，默认「目标包含该词」匹配）。 */
internal fun resolveWordColor(word: String, wordColors: Map<String, Int>, fallback: Int): Int {
    val clean = word.trim()
    if (clean.isEmpty() || wordColors.isEmpty()) return fallback
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == '_' }
    for ((target, color) in wordColors) {
        val t = target.trim()
        if (t.isEmpty()) continue
        if (isCjk(clean)) { if (t.contains(clean)) return color } else {
            val n = norm(clean)
            if (n.isNotEmpty() && t.split(Regex("\\s+")).map(::norm).contains(n)) return color
        }
    }
    return fallback
}

// ---------------------------------------------------------------------------------------------
// 字体

internal object FxFonts {
    private val cache = HashMap<Long, Typeface>()

    fun typeface(style: FxFontStyle, weight: Int = 700, italic: Boolean = false): Typeface {
        val key = (style.ordinal.toLong() shl 32) or (weight.toLong() shl 1) or (if (italic) 1L else 0L)
        return cache.getOrPut(key) {
            val family = when (style) {
                FxFontStyle.SANS -> Typeface.SANS_SERIF
                FxFontStyle.SERIF -> Typeface.SERIF
                FxFontStyle.MONO -> Typeface.MONOSPACE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(family, weight.coerceIn(1, 1000), italic)
            else Typeface.create(family, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
        }
    }
}

internal fun fxTextPaint(theme: FxTheme, sizePx: Float, weight: Int = theme.fontWeight): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = FxFonts.typeface(theme.fontStyle, weight)
        textSize = sizePx
    }

/** 从右往左书写的行（textDirection.ts：第一个强方向字母决定）。 */
internal fun isRtl(text: String): Boolean {
    for (c in text) {
        when (Character.getDirectionality(c)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
    }
    return false
}

// ---------------------------------------------------------------------------------------------
// 发光与模糊文字
//
// 硬件加速的 Canvas 上，文字的 setShadowLayer 是唯一便宜的模糊：字形缓存里取出、模糊、贴回。
// 想要「只有光晕没有字」或「整个字被糊掉」，就把字画到画面外很远的地方，再用阴影偏移把光晕拉回原位。

private const val FAR = 20000f

/** 只画字的模糊影子（CSS 的 filter: blur 近似），radius 像素。radius 很小时直接画字。 */
/** 模糊半径取整到 0.5 / 1 像素：硬件加速的字形缓存按半径缓存模糊后的字形，连续变化的半径会不停重新栅格化。 */
internal fun quantizeBlur(r: Float): Float = if (r < 4f) (r * 2).roundToInt() / 2f else r.roundToInt().toFloat()

internal fun drawBlurredText(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint, radiusIn: Float) {
    val radius = quantizeBlur(radiusIn)
    if (radius < 0.5f) { canvas.drawText(text, x, y, paint); return }
    val color = paint.color
    paint.color = color or (0xff shl 24)
    paint.setShadowLayer(radius, -FAR, 0f, color)
    canvas.drawText(text, x + FAR, y, paint)
    paint.clearShadowLayer()
    paint.color = color
}

/** 只画光晕（CSS text-shadow 0 0 inner, 0 0 outer，字本身透明），alpha 0..1。 */
internal fun drawTextGlow(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint, color: Int, inner: Float, outer: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    val old = paint.color
    paint.color = withAlpha(color, 1f)
    val a = clamp01(alpha)
    paint.setShadowLayer(max(0.5f, quantizeBlur(outer)), -FAR, 0f, mulAlpha(color, a))
    canvas.drawText(text, x + FAR, y, paint)
    paint.setShadowLayer(max(0.5f, quantizeBlur(inner)), -FAR, 0f, mulAlpha(color, a))
    canvas.drawText(text, x + FAR, y, paint)
    paint.clearShadowLayer()
    paint.color = old
}

/** 字号随画面缩放：clamp(min, vw, max)，单位 px；scale 是用户的字号倍数。 */
internal fun clampVw(env: FxEnv, minDp: Float, vw: Float, maxDp: Float, scale: Float = 1f): Float =
    (env.width * vw / 100f).coerceIn(env.dp(minDp), env.dp(maxDp)) * scale

/** 按宽度截断，末尾加省略号。 */
internal fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    val n = paint.breakText(text, true, max(0f, maxWidth - paint.measureText("…")), null)
    return text.take(n).trimEnd() + "…"
}

/** 按宽度折行：拉丁文在空格处断，CJK 任意字素处断。 */
internal fun wrapText(text: String, paint: Paint, maxWidth: Float, maxLines: Int = Int.MAX_VALUE): List<String> {
    val out = ArrayList<String>()
    var rest = text.trim()
    while (rest.isNotEmpty() && out.size < maxLines) {
        if (paint.measureText(rest) <= maxWidth) { out += rest; break }
        var n = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
        val space = rest.lastIndexOf(' ', n)
        if (space > 0 && !isCjk(rest.substring(0, n))) n = space
        out += rest.substring(0, n).trimEnd()
        rest = rest.substring(n).trimStart()
        if (out.size == maxLines && rest.isNotEmpty()) out[out.lastIndex] = ellipsize(out.last() + " " + rest, paint, maxWidth)
    }
    return out
}

internal fun degToRad(d: Float) = d * PI.toFloat() / 180f
internal fun absf(v: Float) = abs(v)

// ---------------------------------------------------------------------------------------------
// 排版单元（utils/lyrics/cjkSemanticLayout.ts 的近似）

/**
 * 把一行的词分成排版单元。semantic 时用 ICU 的分词（BreakIterator 对中日文按词典切词）把同一个词里的
 * 单字归到一起，否则一个词一个单元；纯标点贴到前一个单元上。
 */
internal fun fxLayoutUnits(line: FxLine, semantic: Boolean): List<List<FxWord>> {
    val words = line.words.filter { it.text.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val groupOf = IntArray(words.size) { it }
    if (semantic && isCjk(line.text)) {
        val text = line.text
        val bi = BreakIterator.getWordInstance(java.util.Locale.CHINESE)
        bi.setText(text)
        val bounds = ArrayList<Int>()
        var b = bi.first()
        while (b != BreakIterator.DONE) { bounds += b; b = bi.next() }
        var cursor = 0
        var lastSegment = -1
        var group = -1
        for ((i, w) in words.withIndex()) {
            val at = text.indexOf(w.text.trim().ifEmpty { w.text }, cursor)
            val segment = if (at < 0) -1 else bounds.indexOfLast { it <= at }
            val cjk = isCjk(w.text)
            if (!(cjk && segment >= 0 && segment == lastSegment)) group++
            groupOf[i] = group
            lastSegment = if (cjk) segment else -1
            if (at >= 0) cursor = at + w.text.length
        }
    }
    val units = ArrayList<MutableList<FxWord>>()
    var lastGroup = -1
    for ((i, w) in words.withIndex()) {
        val punct = w.text.trim().let { it.isNotEmpty() && it.none { c -> c.isLetterOrDigit() } }
        if ((punct && units.isNotEmpty()) || (groupOf[i] == lastGroup && units.isNotEmpty())) units.last() += w
        else units += mutableListOf(w)
        lastGroup = groupOf[i]
    }
    return units
}

// ---------------------------------------------------------------------------------------------
// 断句（utils/lyrics/sentenceLayout.ts 的近似）：把一行拆成 count 段，各段首尾相接正好是原文。

private val SENTENCE_PUNCT = Regex("[，。；！？、…·.,;!?]+\\s*")

internal fun splitSentences(text: String, count: Int, seed: Double): List<String> {
    if (count <= 1 || text.isBlank()) return listOf(text)
    // 一级：标点
    var parts = ArrayList<String>()
    var last = 0
    for (m in SENTENCE_PUNCT.findAll(text)) {
        val end = m.range.last + 1
        if (end > last) { parts += text.substring(last, end); last = end }
    }
    if (last < text.length) parts += text.substring(last)
    parts = ArrayList(parts.filter { it.isNotEmpty() })
    if (parts.isEmpty()) parts += text
    // 二级：不够就把最长的一段在中间附近（优先空格处）劈开
    var guard = 0
    while (parts.size < count && guard++ < 12) {
        val i = parts.indices.maxByOrNull { splitGraphemes(parts[it].trim()).size } ?: break
        val p = parts[i]
        val g = splitGraphemes(p)
        if (g.count { it.isNotBlank() } < 2) break
        val jitter = (FxRng(fxHash("$seed|$guard")).next() - 0.5) * 0.2
        val target = (g.size * (0.5 + jitter)).toInt().coerceIn(1, g.size - 1)
        // 拉丁文找最近的空格
        var cut = target
        if (!isCjk(p)) {
            val spaces = g.indices.filter { g[it].isBlank() && it in 1 until g.size - 1 }
            spaces.minByOrNull { kotlin.math.abs(it - target) }?.let { cut = it + 1 } ?: break
        }
        val a = g.subList(0, cut).joinToString("")
        val b = g.subList(cut, g.size).joinToString("")
        parts[i] = a
        parts.add(i + 1, b)
    }
    // 多了就把相邻最短的两段合并
    while (parts.size > count) {
        var best = 0
        var bestLen = Int.MAX_VALUE
        for (i in 0 until parts.size - 1) {
            val len = parts[i].length + parts[i + 1].length
            if (len < bestLen) { bestLen = len; best = i }
        }
        parts[best] = parts[best] + parts[best + 1]
        parts.removeAt(best + 1)
    }
    return parts
}

/** 只画一层光晕（text-shadow 0 0 radius color），字本身不画。 */
internal fun drawTextShadowOnly(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint, color: Int, radius: Float) {
    if (Color.alpha(color) < 3 || radius < 0.5f) return
    val old = paint.color
    paint.color = color or (0xff shl 24)
    paint.setShadowLayer(quantizeBlur(radius), -FAR, 0f, color)
    canvas.drawText(text, x + FAR, y, paint)
    paint.clearShadowLayer()
    paint.color = old
}
