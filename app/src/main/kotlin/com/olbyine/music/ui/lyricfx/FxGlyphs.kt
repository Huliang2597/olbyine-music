// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 样式与背景的小图标（各 entry.tsx 的 glyph）：24×24 的描边图，画法与上游的 SVG 一致。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.roundToInt

private sealed interface GlyphPart {
    val opacity: Float
    val fill: Boolean
    val strokeWidth: Float
}

private class PathPart(d: String, override val opacity: Float, override val fill: Boolean, override val strokeWidth: Float) : GlyphPart {
    val path: Path = PathParser().parsePathString(d).toPath().asAndroidPath()
}

private class OvalPart(
    val rect: RectF,
    val rx: Float,
    val rotate: Float,
    override val opacity: Float,
    override val fill: Boolean,
    override val strokeWidth: Float = 1.6f,
) : GlyphPart

private class GlyphBuilder {
    val parts = ArrayList<GlyphPart>()
    fun path(d: String, opacity: Float = 1f, width: Float = 1.6f) { parts += PathPart(d, opacity, false, width) }
    fun circle(cx: Float, cy: Float, r: Float, opacity: Float = 1f, fill: Boolean = false) {
        parts += OvalPart(RectF(cx - r, cy - r, cx + r, cy + r), -1f, 0f, opacity, fill)
    }
    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, rotate: Float = 0f, opacity: Float = 1f) {
        parts += OvalPart(RectF(cx - rx, cy - ry, cx + rx, cy + ry), -1f, rotate, opacity, false)
    }
    fun rect(x: Float, y: Float, w: Float, h: Float, rx: Float, opacity: Float = 1f) {
        parts += OvalPart(RectF(x, y, x + w, y + h), rx, 0f, opacity, false)
    }
}

private fun glyph(build: GlyphBuilder.() -> Unit): FxGlyph {
    val parts = GlyphBuilder().apply(build).parts
    return FxGlyph { canvas: Canvas, paint: Paint ->
        val baseAlpha = paint.alpha
        val baseStyle = paint.style
        val baseWidth = paint.strokeWidth
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        for (p in parts) {
            paint.alpha = (baseAlpha * p.opacity).roundToInt()
            paint.style = if (p.fill) Paint.Style.FILL else Paint.Style.STROKE
            paint.strokeWidth = p.strokeWidth
            when (p) {
                is PathPart -> canvas.drawPath(p.path, paint)
                is OvalPart -> {
                    if (p.rotate != 0f) { canvas.save(); canvas.rotate(p.rotate, p.rect.centerX(), p.rect.centerY()) }
                    if (p.rx < 0f) canvas.drawOval(p.rect, paint) else canvas.drawRoundRect(p.rect, p.rx, p.rx, paint)
                    if (p.rotate != 0f) canvas.restore()
                }
            }
        }
        paint.alpha = baseAlpha
        paint.style = baseStyle
        paint.strokeWidth = baseWidth
    }
}

internal object FxGlyphs {
    val FALLBACK = glyph { path("M5 8h14"); path("M5 12h9", .5f); path("M5 16h12", .5f) }
    val PLAIN = glyph { path("M5 7h14", .5f); path("M5 12h14"); path("M5 17h14", .5f) }
    val CLASSIC = glyph { path("M3 12h18", .35f); path("M3 12h8") }
    val TILT = glyph { path("M4 9h16"); path("M5 16.5l14-3", .55f) }
    val CADENZA = glyph { circle(9.5f, 12.5f, 3.5f); path("M4 6.5h3.5", .45f); path("M16 8h4", .45f); path("M15 17h4.5", .45f) }
    val PARTITA = glyph { path("M4 7h7"); path("M8.5 12h7", .7f); path("M13 17h7", .45f) }
    val FUME = glyph { path("M6 7.5h9", .3f); path("M1 12h22"); path("M9 16.5h9", .3f) }
    val PENDOLO = glyph { circle(8f, 12f, 5f); circle(8f, 12f, 1.4f, fill = true); path("M16 10h5", .55f); path("M16 14h4", .55f) }
    val CLADDAGH = glyph { ellipse(12f, 12f, 9f, 4.5f, -18f); circle(18f, 9f, 1.5f, fill = true) }
    val MONET = glyph { path("M3 9.5h7"); path("M3 13.5h5", .55f); rect(14f, 5f, 7f, 14f, 1.5f, .55f) }
    val CAPPELLA = glyph { rect(3f, 5f, 12f, 6f, 3f); rect(9f, 13.5f, 12f, 6f, 3f, .5f) }
    val METAPHOR = glyph { path("M4.5 10.5a4 4 0 0 1 7.2-2.4c.9 1.1 1.9 1.1 2.8.3a3 3 0 1 1 1.2 5c-1.6-.5-2.7.2-3.4 1.4A4 4 0 0 1 4.5 10.5z"); circle(19.5f, 6f, 1f, .6f); path("M5 20h.01M9 20h.01M13 20h.01M17 20h.01", .5f) }
    val NEBBIA = glyph { rect(3.5f, 4f, 17f, 16f, 2.5f, .55f); path("M6.5 14c1.2-2.6 2.6-2.6 3.6 0s2.4 2.6 3.6 0 2.4-2.6 3.8 0"); circle(16.5f, 8f, 1f, .7f); circle(8.5f, 8.5f, .7f, .5f) }
    val DIORAMA = glyph { rect(3.5f, 4f, 17f, 16f, 2f); rect(9f, 9.5f, 6f, 5f, .6f, .6f); path("M3.5 4L9 9.5M20.5 4L15 9.5M3.5 20L9 14.5M20.5 20L15 14.5", .45f) }
    val MACHI = glyph { path("M4 20V11h11v9"); path("M6.5 11V8.5h6V11", .6f); path("M9 20v-4.5h3V20", .6f); path("M18 4l-1.2 3M21 6l-1.2 3M18.5 11l-1.2 3", .5f) }
    val STILL = glyph { path("M5 7.5h14", .35f); path("M3 12h18"); path("M6 16.5h12", .35f) }
    val LUMIERE = glyph { path("M10 3.5 6 15M14 3.5 18 15", .5f); path("M6 19h12") }
    val SONNET = glyph { path("M4 7V4.5h2.5M17.5 4.5H20V7M20 17v2.5h-2.5M6.5 19.5H4V17"); path("M8.5 12h7", .6f) }
    val TEMPERA = glyph { rect(4f, 4f, 10f, 10f, 1f); rect(10f, 10f, 10f, 10f, 1f, .5f); path("M6 18.5h.01M8.5 18.5h.01M17.5 6h.01", .5f, 2.2f) }
    val HANABI = glyph { path("M12 21v-8", .5f); path("M12 9V4M12 9l3.5-3.5M12 9l-3.5-3.5M12 9h5M12 9H7M12 9l3.5 3.5M12 9l-3.5 3.5") }

    val BG_DEFAULT = glyph { rect(3.5f, 5f, 17f, 14f, 2f); path("M3.5 9.5h17", .55f) }
    val BG_COMMON = glyph { path("M4 17l5-8 5 8z"); circle(17.5f, 8.5f, 3f, .55f) }
    val BG_MONET = glyph { rect(3.5f, 4.5f, 17f, 15f, 2f); path("M20.5 8.5L8 19.5", .55f) }
    val BG_LATENT = glyph { path("M4.5 7.5h.01M9 7.5h.01M13.5 7.5h.01M18 7.5h.01", .55f, 2.2f); path("M3 15c3-3.5 6-3.5 9 0s6 3.5 9 0") }
    val BG_SORA = glyph { path("M12 5.5l1.2 2.9 2.9 1.2-2.9 1.2L12 13.7l-1.2-2.9-2.9-1.2 2.9-1.2z"); path("M5.5 16.5h.01M18 15.5h.01M7 7h.01", .5f, 2.2f) }
    val BG_NOMAND = glyph { rect(4f, 4f, 6.5f, 6.5f, .8f); rect(13.5f, 4f, 6.5f, 6.5f, .8f, .45f); rect(4f, 13.5f, 6.5f, 6.5f, .8f, .45f); rect(13.5f, 13.5f, 6.5f, 6.5f, .8f) }
}
