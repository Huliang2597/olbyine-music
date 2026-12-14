// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 静止（still）：移植自 folia-major visualizer/still。低占用的静态样式：不画背景动画，只有主题底色加一层径向暗角，
// 正中三行歌词（上一句、当前句、下一句），当前句大、两边淡，各自带译文。空档时停在上一句上。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal val StillStyle = FxStyle(
    id = "still",
    label = "静止",
    description = "低占用的静态歌词：三行居中，不画背景动画",
    order = 130,
    previewSeed = "still",
    glyph = FxGlyphs.STILL,
    backdrop = FxBackdrop.NONE,
    ownsSubtitle = true,
    create = ::StillRenderer,
)

/** 一行排好的块：歌词若干行、译文若干行。 */
private class StillBlock(val text: List<String>, val textPaint: Paint, val textLead: Float,
                         val trans: List<String>, val transPaint: Paint, val transLead: Float, val transGap: Float) {
    val height: Float get() = text.size * textLead + (if (trans.isNotEmpty()) transGap + trans.size * transLead else 0f)
}

private class StillRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val showTranslation = env.subtitleMode != FxSubtitleMode.NONE
    private val vignette = Paint()
    private var effective = -1
    private var cachedFor = Int.MIN_VALUE
    private var blocks: List<StillBlock?> = emptyList()

    init {
        // 椭圆的径向渐变：中心透明，到角上全黑；浅色主题只压三成，深色主题压到 65%。
        val w = env.width.toFloat(); val h = env.height.toFloat()
        val alpha = if (theme.isDaylight) .3f else .65f
        val shader = RadialGradient(0f, 0f, 1f, intArrayOf(Color.TRANSPARENT, Color.argb((alpha * 255).toInt(), 0, 0, 0)), null, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setScale(w / 2 * sqrt(2f), h / 2 * sqrt(2f)); postTranslate(w / 2, h / 2) })
        vignette.shader = shader
    }

    private fun paint(px: Float, weight: Int, color: Int, alpha: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FxFonts.typeface(theme.fontStyle, weight)
        textSize = px
        textAlign = Paint.Align.CENTER
        letterSpacing = .02f
        this.color = color
        this.alpha = (alpha * 255).toInt()
        setShadowLayer(env.dp(3f), 0f, env.dp(2f), Color.argb(30, 0, 0, 0))
    }

    private fun layout(index: Int): List<StillBlock?> {
        val maxWidth = min(env.width - env.dp(48f) * 2, env.dp(896f))
        val scale = env.fontScale
        return listOf(-1, 0, 1).map { offset ->
            val line = env.lines.getOrNull(index + offset) ?: return@map null
            val current = offset == 0
            val textPaint = paint(env.dp(if (current) 40f else 30f) * scale, if (current) theme.fontWeight else max(100, theme.fontWeight - 100), theme.primary, if (current) 1f else .3f)
            val transPaint = paint(env.dp(if (current) 24f else 20f) * scale, if (current) 500 else 400, theme.secondary, if (current) .8f else .3f)
            val text = if (line.text.isNotBlank()) wrapText(line.text, textPaint, maxWidth, if (current) 4 else 2) else emptyList()
            val trans = line.translation?.takeIf { showTranslation && it.isNotBlank() }?.let { wrapText(it, transPaint, maxWidth, 2) } ?: emptyList()
            StillBlock(text, textPaint, textPaint.textSize * (if (current) 1.25f else 1.2f), trans, transPaint,
                transPaint.textSize * (if (current) 1.33f else 1.4f), env.dp(if (current) 12f else 8f))
        }
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        canvas.drawColor(theme.background)
        canvas.drawRect(0f, 0f, env.width.toFloat(), env.height.toFloat(), vignette)
        if (env.lines.isEmpty()) return
        // 当前行：有就用；空档时停在上一句；越界回到开头。
        if (frame.lineIndex >= 0) effective = frame.lineIndex
        else if (effective < 0 || effective >= env.lines.size) effective = 0
        if (cachedFor != effective) { blocks = layout(effective); cachedFor = effective }
        val gap = env.dp(32f)
        val empty = env.dp(80f)
        val total = blocks.sumOf { (it?.height ?: empty).toDouble() }.toFloat() + gap * (blocks.size - 1)
        val safe = env.safe
        val bottom = max(safe.top + total, safe.bottom - env.dp(64f))
        var y = (safe.top + bottom) / 2 - total / 2
        val cx = env.width / 2f
        for (b in blocks) {
            if (b == null) { y += empty + gap; continue }
            for (l in b.text) {
                val fm = b.textPaint.fontMetrics
                canvas.drawText(l, cx, y + b.textLead / 2 - (fm.ascent + fm.descent) / 2, b.textPaint)
                y += b.textLead
            }
            if (b.trans.isNotEmpty()) {
                y += b.transGap
                for (l in b.trans) {
                    val fm = b.transPaint.fontMetrics
                    canvas.drawText(l, cx, y + b.transLead / 2 - (fm.ascent + fm.descent) / 2, b.transPaint)
                    y += b.transLead
                }
            }
            y += gap
        }
    }
}
