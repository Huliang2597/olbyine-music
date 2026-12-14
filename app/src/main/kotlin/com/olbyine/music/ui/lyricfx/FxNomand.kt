// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 「漫游」背景（backgrounds/nomand）：把封面罩上一层「纸感」图片效果——像素画、纹理玻璃、纸张纹理、半调网点、镜头畸变。
// 上游用 @paper-design/shaders 的五个组件；这里按同样的参数自己写了五个静态效果（不含 Paper 的代码），
// 效果都不动，所以在 CPU 上烘一张图就够了，之后每帧只贴图；烘图在后台线程做，烘好之前只铺主题底色。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private fun pctN(v: Float) = "${(v * 100).roundToInt()}%"

internal val NomandBackground = FxBackgroundStyle(
    id = "nomand",
    label = "漫游",
    order = 40,
    glyph = FxGlyphs.BG_NOMAND,
    settings = listOf(
        FxSettingGroup("漫游背景", listOf(
            FxSetting.Choice("effect", "效果", "dithering", listOf(
                "dithering" to "像素画", "fluted-glass" to "纹理玻璃", "paper-texture" to "纸张纹理",
                "halftone-dots" to "半调网点", "lens-distortion" to "镜头畸变",
            )),
            FxSetting.Toggle("overlayEnabled", "可读性叠色", true, hint = "在图片效果前叠加当前主题背景色，提升歌词可读性"),
            FxSetting.Slider("overlayOpacity", "叠色透明度", .35f, 0f, 1f, .05f, ::pctN),
        )),
        FxSettingGroup("像素画", listOf(
            FxSetting.Choice("ditheringType", "像素画图案", "8x8", listOf("2x2" to "2×2", "4x4" to "4×4", "8x8" to "8×8")),
            FxSetting.Slider("size", "网点尺寸", 3f, .5f, 20f, .5f),
            FxSetting.Slider("colorSteps", "色阶数量", 4f, 1f, 7f, 1f),
            FxSetting.Toggle("originalColors", "保留图片原色", false),
            FxSetting.Toggle("inverted", "反转图片明度", false),
        )),
        FxSettingGroup("纹理玻璃", listOf(
            FxSetting.Slider("flutedGlassSize", "纹理尺寸", .5f, .1f, 1f, .01f),
            FxSetting.Slider("flutedGlassDistortion", "扭曲", .5f, 0f, 1f, .01f),
            FxSetting.Slider("flutedGlassBlur", "模糊", .08f, 0f, 1f, .01f),
        )),
        FxSettingGroup("纸张纹理", listOf(
            FxSetting.Slider("paperTextureContrast", "对比度", .32f, 0f, 1f, .01f),
            FxSetting.Slider("paperTextureRoughness", "粗糙度", .42f, 0f, 1f, .01f),
            FxSetting.Slider("paperTextureFiber", "纤维", .3f, 0f, 1f, .01f),
        )),
        FxSettingGroup("半调网点", listOf(
            FxSetting.Slider("halftoneDotsSize", "网点尺寸", .5f, .1f, 1f, .01f),
            FxSetting.Slider("halftoneDotsRadius", "网点半径", 1.25f, .1f, 2f, .05f),
            FxSetting.Slider("halftoneDotsContrast", "对比度", .4f, 0f, 1f, .01f),
            FxSetting.Toggle("halftoneDotsOriginalColors", "保留图片原色", false),
            FxSetting.Toggle("halftoneDotsInverted", "反转图片明度", false),
        )),
        FxSettingGroup("镜头畸变", listOf(
            FxSetting.Slider("lensDistortionSpread", "色彩分离", .45f, 0f, 1f, .01f),
            FxSetting.Slider("lensDistortionBulge", "镜头膨胀", .3f, -1f, 1f, .01f),
            FxSetting.Slider("lensDistortionDispersion", "色彩色散", .65f, 0f, 1f, .01f),
        )),
    ),
    quickControls = listOf("effect", "overlayEnabled"),
    create = ::NomandRenderer,
)

// ---------------------------------------------------------------------------------------------

private const val WORK_LONG = 720

private class Px(val w: Int, val h: Int, val c: IntArray) {
    fun lum(i: Int): Float { val p = c[i]; return (.2126f * Color.red(p) + .7152f * Color.green(p) + .0722f * Color.blue(p)) / 255f }
    fun at(x: Float, y: Float): Int {
        val xi = x.roundToInt().coerceIn(0, w - 1)
        val yi = y.roundToInt().coerceIn(0, h - 1)
        return c[yi * w + xi]
    }
}

/** 封面按 cover 方式铺到 w×h。 */
private fun coverFit(src: Bitmap, w: Int, h: Int): Px {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val s = max(w / src.width.toFloat(), h / src.height.toFloat())
    val m = Matrix().apply { setScale(s, s); postTranslate((w - src.width * s) / 2, (h - src.height * s) / 2) }
    Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
    val px = IntArray(w * h)
    out.getPixels(px, 0, w, 0, 0, w, h)
    out.recycle()
    return Px(w, h, px)
}

private fun mixRgb(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    return Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * k).roundToInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * k).roundToInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).roundToInt(),
    )
}

private fun nHash(x: Int, y: Int, s: Int): Float {
    var h = x * 374761393 + y * 668265263 + s * 982451653
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xffffff) / 16777215f
}

private fun vNoise(x: Float, y: Float, s: Int): Float {
    val xi = floor(x).toInt(); val yi = floor(y).toInt()
    var fx = x - xi; var fy = y - yi
    fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy)
    val a = nHash(xi, yi, s); val b = nHash(xi + 1, yi, s); val c = nHash(xi, yi + 1, s); val d = nHash(xi + 1, yi + 1, s)
    return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy
}

/** 三遍盒式模糊（每个通道）。 */
private fun blurPx(p: Px, radius: Int): Px {
    if (radius < 1) return p
    val w = p.w; val h = p.h
    var src = p.c.copyOf()
    var tmp = IntArray(w * h)
    repeat(3) {
        for (y in 0 until h) {
            var r = 0; var g = 0; var b = 0
            for (i in -radius..radius) { val q = src[y * w + i.coerceIn(0, w - 1)]; r += Color.red(q); g += Color.green(q); b += Color.blue(q) }
            val n = radius * 2 + 1
            for (x in 0 until w) {
                tmp[y * w + x] = Color.rgb(r / n, g / n, b / n)
                val add = src[y * w + (x + radius + 1).coerceAtMost(w - 1)]
                val drop = src[y * w + (x - radius).coerceAtLeast(0)]
                r += Color.red(add) - Color.red(drop); g += Color.green(add) - Color.green(drop); b += Color.blue(add) - Color.blue(drop)
            }
        }
        for (x in 0 until w) {
            var r = 0; var g = 0; var b = 0
            for (i in -radius..radius) { val q = tmp[i.coerceIn(0, h - 1) * w + x]; r += Color.red(q); g += Color.green(q); b += Color.blue(q) }
            val n = radius * 2 + 1
            for (y in 0 until h) {
                src[y * w + x] = Color.rgb(r / n, g / n, b / n)
                val add = tmp[(y + radius + 1).coerceAtMost(h - 1) * w + x]
                val drop = tmp[(y - radius).coerceAtLeast(0) * w + x]
                r += Color.red(add) - Color.red(drop); g += Color.green(add) - Color.green(drop); b += Color.blue(add) - Color.blue(drop)
            }
        }
    }
    return Px(w, h, src)
}

private fun bayer(n: Int): Array<IntArray> {
    var m = arrayOf(intArrayOf(0))
    var size = 1
    while (size < n) {
        val next = Array(size * 2) { IntArray(size * 2) }
        for (y in 0 until size) for (x in 0 until size) {
            val v = m[y][x] * 4
            next[y][x] = v; next[y][x + size] = v + 2; next[y + size][x] = v + 3; next[y + size][x + size] = v + 1
        }
        m = next; size *= 2
    }
    return m
}

private class NomandRenderer(private val env: FxEnv) : FxRenderer {
    private val t = env.tuning
    private val theme = env.theme
    private val overlay = t.bool("overlayEnabled")
    private val overlayOpacity = t.float("overlayOpacity")
    private val effect = t.string("effect")
    private val paint = Paint()
    private val dst = RectF()
    /** 预览缩略图只画一帧：同步烘。 */
    @Volatile private var baked: Bitmap? = if (env.preview) env.song.cover?.let { runCatching { bake(it) }.getOrNull() } else null
    @Volatile private var released = false
    private val baker: java.util.concurrent.ExecutorService? = env.song.cover?.takeIf { !env.preview }?.let { cover ->
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "nomand-bake").apply { isDaemon = true } }.also { ex ->
            ex.execute {
                val b = runCatching { bake(cover) }.getOrNull()
                synchronized(this) { if (released) b?.recycle() else baked = b }
            }
            ex.shutdown()
        }
    }

    private fun workSize(): Pair<Int, Int> {
        val s = min(1f, WORK_LONG / max(env.width, env.height).toFloat())
        return max(1, (env.width * s).roundToInt()) to max(1, (env.height * s).roundToInt())
    }

    private fun bake(cover: Bitmap): Bitmap = when (effect) {
        "fluted-glass" -> flutedGlass(cover)
        "paper-texture" -> paperTexture(cover)
        "halftone-dots" -> halftone(cover)
        "lens-distortion" -> lens(cover)
        else -> dithering(cover)
    }

    /** 日间且不保留原色时，明度要倒过来（resolveDaylightInversion）。 */
    private fun daylightInvert(inverted: Boolean, original: Boolean) = if (theme.isDaylight && !original) !inverted else inverted

    // ---- 像素画：有序抖动 ----
    private fun dithering(cover: Bitmap): Bitmap {
        val n = when (t.string("ditheringType")) { "2x2" -> 2; "4x4" -> 4; else -> 8 }
        val cell = max(1f, t.float("size") * env.density)
        val cols = max(1, ceil(env.width / cell).toInt())
        val rows = max(1, ceil(env.height / cell).toInt())
        val steps = t.float("colorSteps").roundToInt().coerceIn(1, 7)
        val original = t.bool("originalColors")
        val invert = daylightInvert(t.bool("inverted"), original)
        val src = coverFit(cover, cols, rows)
        val m = bayer(n)
        val out = IntArray(cols * rows)
        fun q(v: Float, th: Float) = (floor(v * steps + th + .5f) / steps).coerceIn(0f, 1f)
        for (y in 0 until rows) for (x in 0 until cols) {
            val i = y * cols + x
            val th = (m[y % n][x % n] + .5f) / (n * n) - .5f
            val p = src.c[i]
            out[i] = if (original) {
                val r = Color.red(p) / 255f; val g = Color.green(p) / 255f; val b = Color.blue(p) / 255f
                val f = { v: Float -> ((if (invert) 1 - v else v).let { q(it, th) } * 255).roundToInt() }
                Color.rgb(f(r), f(g), f(b))
            } else {
                var l = src.lum(i)
                if (invert) l = 1 - l
                val level = (q(l, th) * steps).roundToInt()
                when {
                    level <= 0 -> theme.background
                    level >= steps -> if (steps >= 2) theme.primary else theme.accent
                    else -> mixRgb(theme.background, theme.accent, level / (steps - 1f))
                }
            }
        }
        return Bitmap.createBitmap(out, cols, rows, Bitmap.Config.ARGB_8888)
    }

    // ---- 纹理玻璃：竖条棱镜，每条把后面的图斜着折过来 ----
    private fun flutedGlass(cover: Bitmap): Bitmap {
        val (w, h) = workSize()
        val scale = w / env.width.toFloat()
        val src = blurPx(coverFit(cover, w, h), (t.float("flutedGlassBlur") * 24 * scale * env.density / 2).roundToInt())
        val stripe = max(3f, (6f + t.float("flutedGlassSize") * 54f) * env.density * scale)
        val distortion = t.float("flutedGlassDistortion")
        val out = IntArray(w * h)
        val shadow = theme.secondary
        val highlight = theme.primary
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x / stripe) - floor(x / stripe)
            // 棱镜：条内取样位置线性偏移，越靠右越往回折
            val sx = x + (u - .5f) * stripe * distortion * 1.6f
            var c = src.at(sx, y.toFloat())
            c = mixRgb(c, shadow, .25f * u.pow(3))
            c = mixRgb(c, highlight, .1f * (1 - u).pow(8))
            if (u < .04f) c = mixRgb(c, shadow, .25f)
            out[y * w + x] = c
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // ---- 纸张纹理：折痕、揉皱、纤维、粗糙颗粒做成高度场，按光照打明暗 ----
    private fun paperTexture(cover: Bitmap): Bitmap {
        val (w, h) = workSize()
        val src = coverFit(cover, w, h)
        val contrast = t.float("paperTextureContrast")
        val roughness = t.float("paperTextureRoughness")
        val fiber = t.float("paperTextureFiber")
        val rng = FxRng(fxHash("nomand-paper"))
        // 5 道折痕：随机直线，高度为到直线距离的帐篷形
        val folds = List(5) {
            val a = rng.next().toFloat() * 3.1416f
            floatArrayOf(cos(a), sin(a), (rng.next().toFloat() - .5f) * w, (rng.next().toFloat() - .5f) * h, .4f + rng.next().toFloat() * .6f)
        }
        val height = FloatArray(w * h)
        val unit = max(w, h).toFloat()
        for (y in 0 until h) for (x in 0 until w) {
            val px = x - w / 2f; val py = y - h / 2f
            var v = 0f
            for (f in folds) {
                val d = (px - f[2]) * -f[1] + (py - f[3]) * f[0]
                v += .65f * f[4] * (1 - min(1f, abs(d) / (unit * .35f))) * (if (d > 0) 1f else -.6f)
            }
            v += .35f * (vNoise(x / (unit * .06f), y / (unit * .06f), 3) - .5f) * 2
            v += fiber * .25f * (vNoise(x / 2.5f, y / 14f, 7) - .5f)
            v += roughness * .35f * (nHash(x, y, 11) - .5f)
            height[y * w + x] = v
        }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val dx = height[y * w + min(w - 1, x + 1)] - height[y * w + max(0, x - 1)]
            val dy = height[min(h - 1, y + 1) * w + x] - height[max(0, y - 1) * w + x]
            val shade = (-dx * .7f - dy * .7f) * 2.2f
            val p = src.c[i]
            val tint = mixRgb(theme.background, theme.accent, .5f + height[i] * .5f)
            var c = mixRgb(p, tint, contrast * .45f)
            c = if (shade > 0) mixRgb(c, Color.WHITE, min(1f, shade * contrast)) else mixRgb(c, Color.BLACK, min(1f, -shade * contrast))
            out[i] = c
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // ---- 半调网点：六边形网格，网点大小随明度 ----
    private fun halftone(cover: Bitmap): Bitmap {
        val (w, h) = workSize()
        val scale = w / env.width.toFloat()
        val src = blurPx(coverFit(cover, w, h), 2)
        val cell = max(3f, (4f + t.float("halftoneDotsSize") * 36f) * env.density * scale)
        val radius = t.float("halftoneDotsRadius")
        val contrast = t.float("halftoneDotsContrast")
        val original = t.bool("halftoneDotsOriginalColors")
        val invert = daylightInvert(!t.bool("halftoneDotsInverted"), original)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(theme.background)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        val rowH = cell * .866f
        var row = 0
        var y = 0f
        while (y < h + cell) {
            var x = if (row % 2 == 0) 0f else cell / 2
            while (x < w + cell) {
                val p = src.at(x, y)
                var l = (.2126f * Color.red(p) + .7152f * Color.green(p) + .0722f * Color.blue(p)) / 255f
                l = ((l - .5f) * (1 + contrast * 2) + .5f).coerceIn(0f, 1f)
                if (invert) l = 1 - l
                val r = cell * .5f * radius * sqrt(l)
                if (r > .3f) {
                    dot.color = if (original) p else theme.accent
                    canvas.drawCircle(x, y, r, dot)
                }
                x += cell
            }
            y += rowH; row++
        }
        // 细颗粒
        val px = IntArray(w * h)
        out.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val g = (nHash(i % w, i / w, 5) - .5f) * .12f
            px[i] = if (g > 0) mixRgb(px[i], Color.WHITE, g) else mixRgb(px[i], Color.BLACK, -g)
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    // ---- 镜头畸变：二十片圆形透镜，鼓起、旋一点、三色分离 ----
    private fun lens(cover: Bitmap): Bitmap {
        val (w, h) = workSize()
        val src = coverFit(cover, w, h)
        val spread = t.float("lensDistortionSpread")
        val bulge = t.float("lensDistortionBulge")
        val dispersion = t.float("lensDistortionDispersion")
        val rng = FxRng(fxHash("nomand-lens"))
        val unit = min(w, h).toFloat()
        class L(val x: Float, val y: Float, val r: Float)
        val lenses = List(20) {
            L(rng.next().toFloat() * w, rng.next().toFloat() * h, unit * (.08f + rng.next().toFloat() * .22f) * (.5f + spread))
        }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var best: L? = null
            var bestN = 1f
            for (l in lenses) {
                val n = hypot(x - l.x, y - l.y) / l.r
                if (n < bestN) { bestN = n; best = l }
            }
            val l = best
            if (l == null) { out[y * w + x] = src.c[y * w + x]; continue }
            val dx = x - l.x; val dy = y - l.y
            val n = bestN
            val k = 1 - bulge * .6f * (1 - n * n)
            val a = atan2(dy, dx) + .08f * (1 - n)
            val d = hypot(dx, dy)
            val disp = dispersion * .04f * n
            fun sample(f: Float): Int = src.at(l.x + cos(a) * d * k * f, l.y + sin(a) * d * k * f)
            var c = Color.rgb(Color.red(sample(1 + disp)), Color.green(sample(1f)), Color.blue(sample(1 - disp)))
            if (n > .9f) c = mixRgb(c, Color.WHITE, .1f * (n - .9f) * 10)
            out[y * w + x] = c
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        canvas.drawColor(theme.background)
        val b = baked
        if (b != null) {
            dst.set(0f, 0f, env.width.toFloat(), env.height.toFloat())
            // 像素画要硬边，其余平滑放大
            paint.isFilterBitmap = effect != "dithering"
            if (effect == "dithering") {
                val cell = max(1f, t.float("size") * env.density)
                dst.set(0f, 0f, b.width * cell, b.height * cell)
            }
            canvas.drawBitmap(b, null, dst, paint)
            if (overlay && overlayOpacity > 0f) canvas.drawColor(withAlpha(theme.background, overlayOpacity))
        }
    }

    override fun release() {
        baker?.shutdownNow()
        synchronized(this) {
            released = true
            baked?.recycle()
            baked = null
        }
    }
}
