// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 底部字幕（VisualizerSubtitleOverlay.tsx）：当前行（空档里是刚唱完的一行）的翻译 / 罗马音，下面一行预告接下来的歌词。
// 样式自己画副字幕的（ownsSubtitle）不用它。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class FxSubtitleOverlay(private val env: FxEnv) {
    private val theme = env.theme
    private val mainPaint = fxTextPaint(theme, 1f, 500).apply { textAlign = Paint.Align.CENTER }
    private val nextPaint = fxTextPaint(theme, 1f, 400).apply { textAlign = Paint.Align.CENTER }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mainSize = clampVw(env, 18f, 2.6f, 20f, env.fontScale)
    private val nextSize = clampVw(env, 14f, 2f, 16f, env.fontScale)

    /** 离底边的距离（播放控件显示时由宿主抬高）。 */
    var bottomPx = 0f

    private class Rows(val key: Int, val rows: List<String>, val next: String?)

    private var shown: Rows? = null
    private var shownAt = 0.0
    private var previous: Rows? = null

    private fun rowsFor(frame: FxFrame): Rows? {
        val lines = env.lines
        val index = frame.lineIndex
        val line = lines.getOrNull(index) ?: fxRecentCompleted(lines, index, frame.time) ?: return null
        val rows = ArrayList<String>(2)
        val mode = env.subtitleMode
        if (mode == FxSubtitleMode.TRANSLATION || mode == FxSubtitleMode.BOTH) line.translation?.trim()?.takeIf(::hasReadableText)?.let { rows += it }
        if (mode == FxSubtitleMode.ROMANIZATION || mode == FxSubtitleMode.BOTH) {
            line.romanization?.trim()?.takeIf { hasReadableText(it) && it !in rows && it != line.text.trim() }?.let { rows += it }
        }
        if (mode == FxSubtitleMode.NONE) return null
        val next = if (index >= 0) fxUpcoming(lines, index, frame.time)?.text?.trim()?.takeIf(::hasReadableText) else null
        if (rows.isEmpty() && next == null) return null
        return Rows(line.index, rows, next)
    }

    fun draw(canvas: Canvas, frame: FxFrame) {
        val rows = rowsFor(frame)
        if (rows?.key != shown?.key) {
            previous = shown
            shown = rows
            shownAt = frame.time
        }
        val since = frame.time - shownAt
        val inT = if (since < 0) 1f else easeOutCubic(tween(since, 0.35))
        previous?.let { if (inT < 1f) drawRows(canvas, it, 1f - inT, -inT * env.dp(6f)) }
        if (inT >= 1f) previous = null
        shown?.let { drawRows(canvas, it, inT, (1f - inT) * env.dp(8f)) }
    }

    private fun drawRows(canvas: Canvas, rows: Rows, alpha: Float, dy: Float) {
        if (alpha <= 0.01f) return
        val cx = env.width / 2f
        val maxW = min(env.width * 0.86f, env.dp(640f))
        mainPaint.textSize = mainSize
        nextPaint.textSize = nextSize
        val texts = rows.rows.map { ellipsize(it, mainPaint, maxW) }
        val next = rows.next?.let { ellipsize(it, nextPaint, maxW) }
        val gap = mainSize * 0.35f
        val total = texts.size * mainSize * 1.3f + (if (next != null) nextSize * 1.3f + gap else 0f)
        var y = env.safe.bottom - bottomPx - env.dp(28f) - total + dy
        y = max(y, env.safe.top)
        // 背后一团径向渐变，把字从画面里托出来（subtitleOverlayBackground）。
        val widest = max(texts.maxOfOrNull { mainPaint.measureText(it) } ?: 0f, next?.let { nextPaint.measureText(it) } ?: 0f)
        if (widest > 0f) {
            val rx = widest * 0.62f + env.dp(24f)
            val ry = total * 0.75f + env.dp(10f)
            val cy = y + total / 2f
            glowPaint.shader = RadialGradient(0f, 0f, 1f,
                intArrayOf(withAlpha(theme.background, 0.62f * alpha), withAlpha(theme.background, 0.42f * alpha), withAlpha(theme.background, 0f)),
                floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(rx, ry)
            canvas.drawCircle(0f, 0f, 1f, glowPaint)
            canvas.restore()
        }
        val fg = theme.primary
        for (t in texts) {
            y += mainSize * 1.05f
            mainPaint.color = withAlpha(fg, 0.92f * alpha)
            mainPaint.setShadowLayer(env.dp(2f), 0f, env.dp(1f), withAlpha(theme.background, 0.24f * alpha))
            canvas.drawText(t, cx, y, mainPaint)
            mainPaint.clearShadowLayer()
            y += mainSize * 0.25f
        }
        if (next != null) {
            y += gap + nextSize * 1.05f
            nextPaint.color = withAlpha(fg, 0.5f * alpha)
            drawBlurredText(canvas, next, cx, y, nextPaint, env.dp(0.8f))
        }
    }

    companion object {
        fun alphaInt(a: Float) = (a * 255).roundToInt().coerceIn(0, 255)
    }
}
