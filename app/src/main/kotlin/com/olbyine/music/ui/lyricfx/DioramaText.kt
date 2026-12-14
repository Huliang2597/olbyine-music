// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 镜台的文字：整行 / 逐单元栅格（dioramaTextRaster.ts）、当前行拆单元并按整行排位（dioramaSceneLayout.ts）、
// 逐单元跟唱的纯函数（dioramaSceneUnits.ts）、常量（dioramaSceneConstants.ts）、背景尘埃（dioramaMoteField.ts）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

// ---------------------------------------------------------------------------------------------
// 常量

internal const val DIO_LINES_AHEAD = 3
internal const val DIO_LINES_BEHIND = 2
internal const val DIO_LINE_FONT_SIZE = .62f
internal const val DIO_TARGET_FRAME_WIDTH = .72f
internal const val DIO_MIN_FIT_SCALE = .28f
internal const val DIO_FOG_NEAR = 12f
internal const val DIO_FOG_FAR = 30f
internal const val DIO_COLOR_DAMP_RATE = 1.2f
internal const val DIO_ACTIVE_LINE_OPACITY = .92f
internal const val DIO_UNSUNG_UNIT_OPACITY = .5f
internal const val DIO_UNIT_GLOW_MAX_OPACITY = .9f
internal const val DIO_SOUL_MAX_OPACITY = .6f
internal const val DIO_SOUL_ACTIVE_LIFT_EM = .06f
internal const val DIO_SOUL_DETACH_LIFT_EM = .5f
internal const val DIO_SOUL_ACTIVE_SWELL = .1f
internal const val DIO_SOUL_DETACH_SWELL = .3f
internal const val DIO_SOUL_HANDOFF_SECONDS = .5f
private const val GRADIENT_HOLD_SECONDS = .35f
private const val GRADIENT_TRAIL_SECONDS = 1.8f

internal fun neighborLineOpacity(offset: Int) = when (offset) { -1 -> .3f; -2 -> .1f; 1 -> .34f; 2 -> .16f; 3 -> .06f; else -> 0f }

internal fun stepEnvelope(current: Float, target: Float, attack: Float, release: Float, dt: Float) =
    current + (target - current) * (1 - exp(-(if (target > current) attack else release) * dt))

internal fun dSmooth01(t: Float) = t * t * (3 - 2 * t)

internal fun gradientEnergy(now: Float, start: Float, end: Float): Float {
    if (now <= start) return 0f
    if (now < end) return dSmooth01(dClamp01((now - start) / max(end - start, .001f)))
    val since = now - end
    if (since <= GRADIENT_HOLD_SECONDS) return 1f
    return 1 - dSmooth01(dClamp01((since - GRADIENT_HOLD_SECONDS) / GRADIENT_TRAIL_SECONDS))
}

internal fun textLife(distanceToCamera: Float): Float {
    val farT = dClamp01((40f - distanceToCamera) / (40f - 32f))
    val nearT = dClamp01((distanceToCamera - .9f) / (2f - .9f))
    return farT * farT * (3 - 2 * farT) * (nearT * nearT * (3 - 2 * nearT))
}

internal fun frameFitScale(renderedWidth: Float, distance: Float, fovDeg: Float, aspect: Float): Float {
    if (renderedWidth <= 0 || distance <= 0) return 1f
    val frameWidth = 2 * distance * tan(fovDeg * PI.toFloat() / 360) * aspect
    return min(1f, max(DIO_MIN_FIT_SCALE, frameWidth * DIO_TARGET_FRAME_WIDTH / renderedWidth))
}

/** 句子坐标系（加上偏转）的朝向。 */
internal fun frameQuaternion(f: DioFrame, roll: Float, yaw: Float, out: Quat = Quat()): Quat {
    out.setFromBasis(f.right.x, f.right.y, f.right.z, f.up.x, f.up.y, f.up.z, -f.forward.x, -f.forward.y, -f.forward.z)
    if (yaw != 0f) out.multiply(Quat().setAxisAngle(0f, 1f, 0f, yaw))
    if (roll != 0f) out.multiply(Quat().setAxisAngle(0f, 0f, 1f, roll))
    return out
}

// ---------------------------------------------------------------------------------------------
// 栅格

internal const val DIO_RASTER_FONT_PX = 128f
private const val LINE_BAND_EM = 1.4f
private const val GLOW_PAD_EM = .7f
private const val PLAIN_PAD_EM = .2f
private const val MAX_CANVAS_PX = 4096
private const val GLOW_BLUR_EM = .16f

/** 白字位图（预乘 alpha）。宽高是像素。 */
internal class DioRaster(val bitmap: Bitmap, val widthPx: Int, val heightPx: Int, val advancePx: Float, val fontPx: Float)

internal class DioUnitRaster(val base: DioRaster, val glow: DioRaster)

internal class DioTextRasterizer(typeface: Typeface) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; this.typeface = typeface; textSize = DIO_RASTER_FONT_PX }

    fun measure(text: String, px: Float = DIO_RASTER_FONT_PX): Float { paint.textSize = px; return paint.measureText(text) }

    private fun baselineFor(h: Int): Float { val fm = paint.fontMetrics; return h / 2f - (fm.ascent + fm.descent) / 2 }

    fun line(text: String): DioRaster {
        var px = DIO_RASTER_FONT_PX
        var adv = max(1f, ceil(measure(text, px)))
        val pad = ceil(px * PLAIN_PAD_EM).toInt()
        if (adv + pad * 2 > MAX_CANVAS_PX) {
            px = max(24f, floor(px * (MAX_CANVAS_PX - pad * 2) / adv))
            adv = max(1f, ceil(measure(text, px)))
        }
        val w = adv.toInt() + pad * 2; val h = ceil(px * LINE_BAND_EM).toInt() + pad * 2
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        paint.textSize = px; paint.maskFilter = null; paint.xfermode = null; paint.alpha = 255
        Canvas(bmp).drawText(text, pad.toFloat(), baselineFor(h), paint)
        return DioRaster(bmp, w, h, adv, px)
    }

    fun unit(text: String): DioUnitRaster {
        val em = DIO_RASTER_FONT_PX
        val pad = ceil(em * GLOW_PAD_EM).toInt()
        val adv = max(1f, ceil(measure(text)))
        val w = adv.toInt() + pad * 2; val h = ceil(em * LINE_BAND_EM).toInt() + pad * 2
        paint.textSize = em
        val y = baselineFor(h)
        val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        paint.maskFilter = null; paint.xfermode = null; paint.alpha = 255
        Canvas(base).drawText(text, pad.toFloat(), y, paint)
        val glow = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val gc = Canvas(glow)
        val blur = em * GLOW_BLUR_EM
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        for ((b, a) in listOf(blur to .95f, blur to .85f, blur * 2 to .55f, blur * 2.9f to .3f)) {
            // canvas 的 shadowBlur 对应高斯 sigma = blur / 2；BlurMaskFilter 的半径约 sigma / 0.577
            paint.maskFilter = BlurMaskFilter(max(1f, b * .87f), BlurMaskFilter.Blur.NORMAL)
            paint.alpha = (a * 255).roundToInt()
            gc.drawText(text, pad.toFloat(), y, paint)
        }
        paint.maskFilter = null; paint.xfermode = null; paint.alpha = 255
        return DioUnitRaster(DioRaster(base, w, h, adv, em), DioRaster(glow, w, h, adv, em))
    }
}

// ---------------------------------------------------------------------------------------------
// 当前行的单元：CJK 一字一个，其他文字一词一个

private val DIO_CJK = Regex("[⺀-鿿぀-ヿ豈-﫿ｦ-ﾟ•·■-◿]")

internal class DioUnit(val text: String, val charStart: Int, val charEnd: Int, val start: Float, val end: Float)

internal fun splitDioUnits(line: FxLine, timeline: List<FxGrapheme>): List<DioUnit> {
    if (timeline.isEmpty()) return emptyList()
    val units = ArrayList<DioUnit>()
    fun push(from: Int, to: Int) {
        val text = timeline.subList(from, to).joinToString("") { it.text }
        if (text.isBlank()) return
        val last = timeline[to - 1]
        units += DioUnit(text, timeline[from].offset, last.offset + last.text.length, timeline[from].start.toFloat(), last.end.toFloat())
    }
    var i = 0
    while (i < timeline.size) {
        val g = timeline[i].text
        if (g.isBlank()) { i++; continue }
        if (DIO_CJK.containsMatchIn(g)) { push(i, i + 1); i++; continue }
        var j = i + 1
        while (j < timeline.size && timeline[j].text.isNotBlank() && !DIO_CJK.containsMatchIn(timeline[j].text)) j++
        push(i, j)
        i = j
    }
    return units
}

internal class DioPlacedUnit(val raster: DioUnitRaster, val centerX: Float, val width: Float, val height: Float)

internal class DioActiveLayout(val units: List<DioPlacedUnit>, val lineWidth: Float)

internal fun layoutDioUnits(line: FxLine, units: List<DioUnit>, r: DioTextRasterizer): DioActiveLayout? {
    if (line.text.isEmpty() || units.isEmpty()) return null
    val worldPerPx = DIO_LINE_FONT_SIZE / DIO_RASTER_FONT_PX
    val full = line.text
    val total = r.measure(full)
    val rtl = full.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
    val placed = units.map { u ->
        val prefix = r.measure(full.substring(0, u.charStart.coerceIn(0, full.length)))
        val raster = r.unit(full.substring(u.charStart.coerceIn(0, full.length), u.charEnd.coerceIn(0, full.length)))
        val startPx = prefix + raster.base.advancePx / 2
        DioPlacedUnit(raster, (if (rtl) total / 2 - startPx else -total / 2 + startPx) * worldPerPx, raster.base.widthPx * worldPerPx, raster.base.heightPx * worldPerPx)
    }
    return DioActiveLayout(placed, total * worldPerPx)
}

// ---------------------------------------------------------------------------------------------
// 背景尘埃：只排读头前后几句的窗口，按句号对槽位回收

internal const val DIO_MOTE_LINES_BEHIND = 2
internal const val DIO_MOTE_LINES_AHEAD = 5
internal const val DIO_MOTE_WINDOW = DIO_MOTE_LINES_BEHIND + DIO_MOTE_LINES_AHEAD + 1

internal fun moteSlot(line: Int) = ((line % DIO_MOTE_WINDOW) + DIO_MOTE_WINDOW) % DIO_MOTE_WINDOW

private fun radicalInverse(index: Int, base: Int): Float {
    var result = 0f; var fraction = 1f / base; var i = index
    while (i > 0) { result += (i % base) * fraction; i /= base; fraction /= base }
    return result
}

internal fun extendFrame(f: DioFrame, steps: Int): DioFrame = if (steps == 0) f else DioFrame(
    V3(f.position.x + f.forward.x * DIO_STEP_DISTANCE * steps, f.position.y + f.forward.y * DIO_STEP_DISTANCE * steps, f.position.z + f.forward.z * DIO_STEP_DISTANCE * steps),
    f.forward, f.right, f.up,
)

internal fun writeMoteLine(out: FloatArray, f: DioFrame, line: Int, circumference: Int, radial: Int, seed: String?) {
    val base = dHashSeed(seed).toFloat()
    val golden = (PI * (3 - sqrt(5.0))).toFloat()
    val twoPi = (PI * 2).toFloat()
    val phase = dSeededUnit(base + 991) * twoPi
    val total = circumference * radial
    var write = moteSlot(line) * total * 3
    val p3 = V3()
    for (ri in 0 until radial) for (ci in 0 until circumference) {
        val p = ri * circumference + ci
        val s = base + line * 131f + p * 17f
        val stratum = (ri + .35f + dSeededUnit(s + 4) * .3f) / radial
        val radius = 2.4f + sqrt(stratum) * 5.2f
        val angle = phase + (line + ri) * golden + ci.toFloat() / circumference * twoPi + (dSeededUnit(s + 3) - .5f) * (twoPi / circumference)
        val depth = (radicalInverse(p + 1, 2) + (dSeededUnit(s + 2) - .5f) / total - .5f) * DIO_STEP_DISTANCE
        composeLocal(f, cos(angle) * radius, sin(angle) * radius * .64f, depth, p3)
        out[write] = p3.x; out[write + 1] = p3.y; out[write + 2] = p3.z
        write += 3
    }
}
