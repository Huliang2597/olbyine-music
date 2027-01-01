// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 背景（visualizer/backgrounds）：
//   通用 common —— 模糊封面色彩层 + 漂浮几何图形与上升微粒 + 暗角；
//   莫奈 monet —— 封面裁成海报底图（模糊 / 去色 / 饱和度 / 水洗重着色 / 主题叠色 / 竖向纹理），缓慢漂移；
//   隐现 latent —— 流体网格渐变 + 4×4 抖动像素层，随宽频能量和起音加速。
// 隐现的两个着色器是照着上游的参数自己写的 AGSL（上游用 @paper-design/shaders，没有拷它的代码），
// Android 13 以下没有 RuntimeShader，退回几团移动的径向渐变。上传自定义图片、自定义水洗色没有移植。
package com.olbyine.music.ui.lyricfx

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

// =============================================================================================
// 共用：小图上的盒式模糊（三遍近似高斯，sigma ≈ r）

private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
    if (r < 1) return
    val tmp = IntArray(px.size)
    repeat(3) {
        blurPass(px, tmp, w, h, r, true)
        blurPass(tmp, px, w, h, r, false)
    }
}

private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val len = if (horizontal) w else h
    val lines = if (horizontal) h else w
    val div = 2 * r + 1
    for (line in 0 until lines) {
        var a = 0; var rr = 0; var g = 0; var b = 0
        fun at(i: Int): Int {
            val k = i.coerceIn(0, len - 1)
            return if (horizontal) src[line * w + k] else src[k * w + line]
        }
        for (i in -r..r) { val c = at(i); a += c ushr 24; rr += (c shr 16) and 0xff; g += (c shr 8) and 0xff; b += c and 0xff }
        for (i in 0 until len) {
            val o = if (horizontal) line * w + i else i * w + line
            dst[o] = ((a / div) shl 24) or ((rr / div) shl 16) or ((g / div) shl 8) or (b / div)
            val out = at(i - r); val inn = at(i + r + 1)
            a += (inn ushr 24) - (out ushr 24)
            rr += ((inn shr 16) and 0xff) - ((out shr 16) and 0xff)
            g += ((inn shr 8) and 0xff) - ((out shr 8) and 0xff)
            b += (inn and 0xff) - (out and 0xff)
        }
    }
}

/** background-size: cover 的变换：把 bw×bh 的图铺满 dst，posX 是 background-position 的横向百分比（0..1）。 */
private fun coverMatrix(bw: Int, bh: Int, dst: RectF, posX: Float = .5f, posY: Float = .5f): Matrix {
    val s = max(dst.width() / bw, dst.height() / bh)
    return Matrix().apply {
        setScale(s, s)
        postTranslate(dst.left + (dst.width() - bw * s) * posX, dst.top + (dst.height() - bh * s) * posY)
    }
}

/** CSS linear-gradient(<deg>, …) 在 w×h 框里的起止点。 */
private fun cssGradient(deg: Float, rect: RectF, colors: IntArray, stops: FloatArray?): LinearGradient {
    val a = deg * PI.toFloat() / 180f
    val dx = sin(a); val dy = -cos(a)
    val half = (abs(rect.width() * dx) + abs(rect.height() * dy)) / 2f
    val cx = rect.centerX(); val cy = rect.centerY()
    return LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, colors, stops, Shader.TileMode.CLAMP)
}

// =============================================================================================
// 通用

internal val CommonBackground = FxBackgroundStyle(
    id = "common",
    label = "通用",
    order = 10,
    glyph = FxGlyphs.BG_COMMON,
    settings = listOf(
        FxSettingGroup("通用背景", listOf(
            FxSetting.Toggle("useCoverColorBg", "添加封面色彩", false, hint = "使用当前歌曲封面生成歌词动画背景色彩"),
            FxSetting.Slider("opacity", "叠层透明度", .75f, 0f, 1f, .05f, ::pct),
            FxSetting.Toggle("hideShapes", "隐藏通用几何背景", false),
            FxSetting.Toggle("vignette", "暗角", true),
        )),
    ),
    quickControls = listOf("useCoverColorBg", "vignette"),
    create = ::CommonBackgroundRenderer,
)

private enum class GeoType { CIRCLE, SQUARE, TRIANGLE, CROSS }

private class GeoShape(
    val type: GeoType, val x: Float, val y: Float, val size: Float, val duration: Float, val delay: Float,
    val opacity: Float, val dir: Float, val filled: Boolean, val rotation: Float,
)

private class GeoParticle(val size: Float, val x: Float, val y: Float, val peak: Float, val duration: Float, val delay: Float)

private class CommonBackgroundRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val t = env.tuning
    private val w = env.width.toFloat()
    private val h = env.height.toFloat()
    private val useCover = t.bool("useCoverColorBg") && env.song.cover != null
    private val overlayOpacity = t.float("opacity").coerceIn(0f, 1f)
    private val hideShapes = t.bool("hideShapes")
    private val vignette = t.bool("vignette")

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = css }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val baked: Bitmap? = if (useCover) bakeCover() else null
    private val vignettePaint = Paint().apply {
        shader = RadialGradient(w / 2, h / 2, hypot(w / 2, h / 2), intArrayOf(0, 0, 0x99000000.toInt()), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP)
    }
    private val triangle = Path().apply { moveTo(.5f, 0f); lineTo(0f, 1f); lineTo(1f, 1f); close() }
    private val cross = Path().apply {
        val pts = floatArrayOf(.2f, 0f, 0f, .2f, .3f, .5f, 0f, .8f, .2f, 1f, .5f, .7f, .8f, 1f, 1f, .8f, .7f, .5f, 1f, .2f, .8f, 0f, .5f, .3f)
        moveTo(pts[0], pts[1])
        for (i in 2 until pts.size step 2) lineTo(pts[i], pts[i + 1])
        close()
    }
    private val tmpPath = Path()
    private val tmpMatrix = Matrix()

    private val shapes: List<GeoShape>
    private val particles: List<GeoParticle>

    init {
        val rng = FxRng(fxHash("geometric|" + env.song.seed))
        var iconSlots = 0
        shapes = List(15) {
            // 上游的图标位：主题没有图标时这些形状照常显示，只是漂得快一点
            val icon = iconSlots < 6 && rng.next() > .7
            if (icon) { rng.next(); iconSlots++ }
            val type = GeoType.values()[rng.int(4)]
            GeoShape(
                type,
                x = rng.rangeF(0f, 1f), y = rng.rangeF(0f, 1f),
                size = rng.rangeF(40f, 140f) * css,
                duration = if (icon) rng.rangeF(20f, 40f) else rng.rangeF(30f, 60f),
                delay = rng.rangeF(0f, 5f),
                opacity = rng.rangeF(.11f, .19f),
                dir = if (rng.next() > .5) -1f else 1f,
                filled = rng.next() < .3,
                rotation = rng.rangeF(0f, 360f),
            )
        }
        particles = List(20) {
            GeoParticle(
                size = rng.rangeF(1f, 5f) * css, x = rng.rangeF(0f, 1f), y = rng.rangeF(0f, 1f),
                peak = rng.rangeF(0f, .3f), duration = rng.rangeF(15f, 35f), delay = rng.rangeF(0f, 10f),
            )
        }
    }

    private var lastWall = Double.NaN
    private var clock = 0.0
    private val bandScale = FloatArray(6) { .95f }

    /** FluidBackground：封面放大 1.5 倍铺满、糊掉（blur 60px），再叠一层主色→次色的 overlay 渐变。 */
    private fun bakeCover(): Bitmap? {
        val cover = env.song.cover ?: return null
        val bw = 96
        val bh = max(1, (bw * h / w).roundToInt())
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = max(bw.toFloat() / cover.width, bh.toFloat() / cover.height) * 1.5f
        val dw = cover.width * s; val dh = cover.height * s
        c.drawBitmap(cover, null, RectF((bw - dw) / 2, (bh - dh) / 2, (bw + dw) / 2, (bh + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        val px = IntArray(bw * bh)
        bmp.getPixels(px, 0, bw, 0, 0, bw, bh)
        boxBlur(px, bw, bh, max(1, (60f * 1.5f * bw / (w / css)).roundToInt()))
        bmp.setPixels(px, 0, bw, 0, 0, bw, bh)
        val diag = hypot(bw.toFloat(), bh.toFloat())
        val half = bw * bh / diag
        val dx = bh / diag * half; val dy = bw / diag * half
        c.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), Paint().apply {
            shader = LinearGradient(
                bw / 2f - dx, bh / 2f - dy, bw / 2f + dx, bh / 2f + dy,
                intArrayOf(theme.primary or (0xff shl 24), withAlpha(theme.primary, 0f), withAlpha(theme.secondary, 0f), theme.secondary or (0xff shl 24)),
                floatArrayOf(0f, .5f, .5f, 1f), Shader.TileMode.CLAMP,
            )
            blendMode = BlendMode.OVERLAY
            alpha = (255 * .4f).roundToInt()
        })
        return bmp
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val wall = frame.wallTime
        val dt = if (lastWall.isNaN()) 0.0 else (wall - lastWall).coerceIn(0.0, .1)
        lastWall = wall
        if (!frame.paused && !env.reduceMotion) clock += dt

        // 封面色彩层
        if (baked != null) {
            fill.shader = null
            fill.color = withAlpha(theme.background, .8f)
            canvas.drawRect(0f, 0f, w, h, fill)
            bitmapPaint.alpha = (255 * .3f).roundToInt()
            val sw = w * 1.2f; val sh = h * 1.2f
            canvas.drawBitmap(baked, null, RectF((w - sw) / 2, (h - sh) / 2, (w + sw) / 2, (h + sh) / 2), bitmapPaint)
        }
        fill.shader = null
        fill.color = withAlpha(theme.background, if (baked != null) overlayOpacity else 1f)
        canvas.drawRect(0f, 0f, w, h, fill)

        if (!hideShapes && !env.preview) drawShapes(canvas, frame, dt.toFloat())
        if (vignette) canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }

    /** 每种形状跟一个频段（useSpring 后映射 10..200 → 0.95..1.45）。 */
    private fun scaleFor(type: GeoType) = bandScale[type.ordinal]

    private fun drawShapes(canvas: Canvas, frame: FxFrame, dt: Float) {
        val a = frame.audio
        val bands = floatArrayOf(a.bass, a.lowMid, a.mid, a.treble)
        val k = 1f - exp(-dt * 14f)
        for (i in 0 until 4) {
            val target = (.95f + (bands[i] * 255f - 10f) / 190f * .5f).coerceIn(.95f, 1.45f)
            bandScale[i] += (target - bandScale[i]) * k
        }

        val sec = theme.secondary
        for (s in shapes) {
            val tau = clock - s.delay
            val p = if (tau <= 0) 0f else ((tau % s.duration) / s.duration).toFloat()
            val (tx, ty, rot) = if (p < .5f) {
                val u = p / .5f
                Triple(lerp(-15f, 15f, u), lerp(30f, -30f, u), s.rotation + 180f * u)
            } else {
                val u = (p - .5f) / .5f
                Triple(lerp(15f, -15f, u), lerp(-30f, 30f, u), s.rotation + 180f + 180f * u)
            }
            val cx = s.x * w + s.size / 2 + tx * s.dir * css
            val cy = s.y * h + s.size / 2 + ty * s.dir * css
            val sc = scaleFor(s.type)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(rot)
            canvas.scale(sc, sc)
            val half = s.size / 2
            val color = withAlpha(sec, s.opacity)
            when (s.type) {
                GeoType.CIRCLE, GeoType.SQUARE -> {
                    val p0 = if (s.filled) fill.apply { shader = null; this.color = color } else stroke.apply { this.color = color }
                    if (s.type == GeoType.CIRCLE) canvas.drawCircle(0f, 0f, if (s.filled) half else half - css / 2, p0)
                    else if (s.filled) canvas.drawRect(-half, -half, half, half, p0)
                    else canvas.drawRect(-half + css / 2, -half + css / 2, half - css / 2, half - css / 2, p0)
                }
                GeoType.TRIANGLE, GeoType.CROSS -> {
                    tmpMatrix.setScale(s.size, s.size)
                    tmpMatrix.postTranslate(-half, -half)
                    (if (s.type == GeoType.TRIANGLE) triangle else cross).transform(tmpMatrix, tmpPath)
                    fill.shader = null
                    fill.color = color
                    canvas.drawPath(tmpPath, fill)
                }
            }
            canvas.restore()
        }

        fill.shader = null
        for (pt in particles) {
            val tau = clock - pt.delay
            val p = if (tau <= 0) 0f else ((tau % pt.duration) / pt.duration).toFloat()
            val op = if (p < .5f) pt.peak * p / .5f else pt.peak * (1 - (p - .5f) / .5f)
            if (op < .005f) continue
            fill.color = withAlpha(theme.accent, op)
            canvas.drawCircle(pt.x * w + pt.size / 2, pt.y * h + pt.size / 2 - 100f * css * p, pt.size / 2, fill)
        }
    }

    override fun release() { baked?.recycle() }
}

// =============================================================================================
// 莫奈

internal val MonetBackground = FxBackgroundStyle(
    id = "monet",
    label = "莫奈",
    order = 20,
    glyph = FxGlyphs.BG_MONET,
    settings = listOf(
        FxSettingGroup("布局", listOf(
            FxSetting.Choice("backgroundLayout", "布局模式", "full-overlay", listOf("full-overlay" to "全屏叠色", "half-pane-gradient" to "半屏渐变")),
            FxSetting.Slider("backgroundHalfPaneOffsetX", "图片水平偏移", 0f, -40f, 40f, 1f, { "${it.toInt()}" }, hint = "半屏渐变时生效"),
            FxSetting.Toggle("backgroundDriftEnabled", "缓慢漂移", true, hint = "让背景图缓慢缩放漂移，图片会预先放大一点"),
            FxSetting.Slider("backgroundDriftStrength", "漂移幅度", .5f, 0f, 1f, .05f, ::pct),
        )),
        FxSettingGroup("背景图片后处理", listOf(
            FxSetting.Slider("backgroundBlurPx", "背景模糊", 6f, 0f, 60f, 1f, { "${it.toInt()}px" }),
            FxSetting.Slider("backgroundSaturation", "饱和度", 1.05f, 0f, 2f, .05f),
            FxSetting.Slider("backgroundGrayscale", "去色", 0f, 0f, 1f, .05f, ::pct),
            FxSetting.Slider("backgroundOverlayOpacity", "主题叠色强度", .74f, 0f, 1f, .02f, ::pct),
            FxSetting.Slider("backgroundWash", "水洗重着色", .34f, 0f, 1f, .02f, ::pct),
            FxSetting.Toggle("backgroundStreaksEnabled", "竖向纹理", true, hint = "在背景上绘制细竖线纹理"),
        )),
    ),
    quickControls = listOf("backgroundLayout", "backgroundStreaksEnabled"),
    create = ::MonetBackgroundRenderer,
)

private const val MONET_W = 640
private const val MONET_H = 360
private const val MONET_SRC_W = 1920f

private class MonetBackgroundRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val t = env.tuning
    private val w = env.width.toFloat()
    private val h = env.height.toFloat()
    private val halfPane = t.string("backgroundLayout") == "half-pane-gradient"
    private val offsetX = t.float("backgroundHalfPaneOffsetX").coerceIn(-40f, 40f)
    private val driftStrength = if (t.bool("backgroundDriftEnabled") && !env.reduceMotion && !env.preview) t.float("backgroundDriftStrength").coerceIn(0f, 1f) else 0f
    private val overlay = t.float("backgroundOverlayOpacity").coerceIn(0f, 1f)
    private val streaks = t.bool("backgroundStreaksEnabled")

    private val picture: Bitmap? = env.song.cover?.let { bakePicture(it) }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val full = RectF(0f, 0f, w, h)

    // 漂移轨迹（monetBackgroundDrift.ts）：240 秒一圈的周期噪声，平移最多 3.4%、呼吸缩放 3.5%。
    private val driftX = FloatArray(157)
    private val driftY = FloatArray(157)
    private val driftS = FloatArray(157)
    private val travel = 3.4f * driftStrength
    private val minScale = 1f + travel / 100f * 2f + .01f
    private val breath = .035f * driftStrength

    init {
        fun hash(lattice: Int, seed: Double): Double { val v = sin(lattice * 127.1 + seed * 311.7) * 43758.5453; return v - floor(v) }
        fun noise(tt: Double, points: Int, seed: Double): Double {
            val cell = floor(tt).toInt()
            val from = hash(((cell % points) + points) % points, seed)
            val to = hash((((cell + 1) % points) + points) % points, seed)
            val f = tt - cell
            return from + (to - from) * (f * f * (3 - 2 * f))
        }
        fun fbm(tt: Double, seed: Double) = (noise(tt, 76, seed) * .68 + noise(tt * 2, 152, seed + 17.31) * .32) * 2 - 1
        fun fillNorm(out: FloatArray, seed: Double) {
            for (i in out.indices) out[i] = fbm(76.0 * i / 156, seed).toFloat()
            val peak = out.maxOf { abs(it) }
            if (peak > 0f) for (i in out.indices) out[i] /= peak
        }
        fillNorm(driftX, 12.9898); fillNorm(driftY, 78.233); fillNorm(driftS, 39.425)
    }

    private fun lum(r: Float, g: Float, b: Float) = .2126f * r + .7152f * g + .0722f * b

    /** paintMonetBackground：1920×1080 的海报底图，这里按三分之一分辨率烤一次。 */
    private fun bakePicture(cover: Bitmap): Bitmap {
        val bmp = Bitmap.createBitmap(MONET_W, MONET_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(theme.background or (0xff shl 24))
        c.drawBitmap(cover, coverMatrix(cover.width, cover.height, RectF(0f, 0f, MONET_W.toFloat(), MONET_H.toFloat())), Paint(Paint.FILTER_BITMAP_FLAG))

        val px = IntArray(MONET_W * MONET_H)
        bmp.getPixels(px, 0, MONET_W, 0, 0, MONET_W, MONET_H)
        val blur = t.float("backgroundBlurPx").coerceIn(0f, 60f) * MONET_W / MONET_SRC_W
        boxBlur(px, MONET_W, MONET_H, blur.roundToInt())

        val gray = t.float("backgroundGrayscale").coerceIn(0f, 1f)
        val sat = t.float("backgroundSaturation").coerceIn(0f, 2f)
        val wash = t.float("backgroundWash").coerceIn(0f, 1f)
        if (gray > 0f || abs(sat - 1f) >= .001f || wash > 0f) {
            fun ch(c: Int) = floatArrayOf(((c shr 16) and 0xff).toFloat(), ((c shr 8) and 0xff).toFloat(), (c and 0xff).toFloat())
            val bg = ch(theme.background); val ac = ch(theme.accent); val pr = ch(theme.primary)
            val (shadow, highlight) = if (lum(bg[0], bg[1], bg[2]) <= lum(pr[0], pr[1], pr[2])) bg to pr else pr to bg
            for (i in px.indices) {
                val c0 = px[i]
                var r = ((c0 shr 16) and 0xff).toFloat(); var g = ((c0 shr 8) and 0xff).toFloat(); var b = (c0 and 0xff).toFloat()
                val l = lum(r, g, b)
                if (gray > 0f) { r = lerp(r, l, gray); g = lerp(g, l, gray); b = lerp(b, l, gray) }
                if (abs(sat - 1f) >= .001f) { val sl = lum(r, g, b); r = sl + (r - sl) * sat; g = sl + (g - sl) * sat; b = sl + (b - sl) * sat }
                if (wash > 0f) {
                    val n = (l / 255f).coerceIn(0f, 1f)
                    val (from, to, u) = if (n <= .55f) Triple(shadow, ac, n / .55f) else Triple(ac, highlight, (n - .55f) / .45f)
                    r = lerp(r, lerp(from[0], to[0], u), wash); g = lerp(g, lerp(from[1], to[1], u), wash); b = lerp(b, lerp(from[2], to[2], u), wash)
                }
                px[i] = (0xff shl 24) or (r.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)
            }
        }
        bmp.setPixels(px, 0, MONET_W, 0, 0, MONET_W, MONET_H)

        // 主题叠色
        val W = MONET_W.toFloat(); val H = MONET_H.toFloat()
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, W, H,
            intArrayOf(withAlpha(theme.accent, .08f + overlay * .62f), withAlpha(theme.background, .16f + overlay * .58f), withAlpha(theme.primary, .06f + overlay * .36f)),
            floatArrayOf(0f, .44f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        p.shader = RadialGradient(W * .18f, H * .34f, W * .55f, withAlpha(theme.accent, overlay * .42f), withAlpha(theme.background, 0f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        p.shader = LinearGradient(W * .45f, 0f, W, 0f, withAlpha(theme.background, 0f), withAlpha(theme.background, .18f + overlay * .38f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, p)
        return bmp
    }

    private val fallbackShader = cssGradient(135f, full,
        intArrayOf(withAlpha(theme.accent, .22f), withAlpha(theme.background, .96f), withAlpha(theme.primary, .18f)), floatArrayOf(0f, .5f, 1f))
    private val readabilityShader = LinearGradient(0f, 0f, w, 0f,
        intArrayOf(withAlpha(theme.background, .18f), withAlpha(theme.background, .32f), withAlpha(theme.background, .66f), withAlpha(theme.background, .82f)),
        floatArrayOf(0f, .34f, .7f, 1f), Shader.TileMode.CLAMP)

    // 半屏渐变的图层
    private val paneW = w * when { w / css >= 1024f -> .6f; w / css >= 640f -> .68f; else -> .72f }
    private val paneMask = LinearGradient(0f, 0f, paneW, 0f,
        intArrayOf(0xff000000.toInt(), 0xf0000000.toInt(), 0x75000000, 0), floatArrayOf(0f, .48f, .74f, 1f), Shader.TileMode.CLAMP)
    private val paneShade = LinearGradient(0f, 0f, w, 0f,
        intArrayOf(withAlpha(theme.background, .14f), withAlpha(theme.background, .28f), withAlpha(theme.background, .62f), withAlpha(theme.background, .86f)),
        floatArrayOf(0f, .28f, .64f, 1f), Shader.TileMode.CLAMP)
    private val paneBloom = RadialGradient(w * .18f, h * .34f, hypot(w * .82f, h * .66f),
        intArrayOf(withAlpha(theme.accent, .18f), withAlpha(theme.accent, 0f)), floatArrayOf(0f, .36f), Shader.TileMode.CLAMP)
    private val maskPaint = Paint().apply { shader = paneMask; blendMode = BlendMode.DST_IN }

    private fun driftAt(wall: Double, out: FloatArray) {
        if (driftStrength <= 0f) { out[0] = 0f; out[1] = 0f; out[2] = 1f; return }
        val f = ((wall % 240.0) / 240.0 * 156.0).toFloat()
        val i = f.toInt().coerceIn(0, 155)
        val u = f - i
        out[0] = lerp(driftX[i], driftX[i + 1], u) * travel / 100f
        out[1] = lerp(driftY[i], driftY[i + 1], u) * travel / 100f
        out[2] = minScale + breath * ((lerp(driftS[i], driftS[i + 1], u) + 1) / 2)
    }

    private val drift = FloatArray(3)

    /** 图片（带竖向纹理）铺进 box，外面套上漂移。 */
    private fun drawPicture(canvas: Canvas, box: RectF, posX: Float, alpha: Float, wall: Double) {
        val pic = picture ?: return
        driftAt(wall, drift)
        canvas.save()
        canvas.translate(drift[0] * box.width(), drift[1] * box.height())
        canvas.scale(drift[2], drift[2], box.centerX(), box.centerY())
        val m = coverMatrix(MONET_W, MONET_H, box, posX)
        bitmapPaint.alpha = (255 * alpha).roundToInt()
        canvas.drawBitmap(pic, m, bitmapPaint)
        if (streaks) {
            canvas.concat(m)
            val sx = MONET_W / MONET_SRC_W
            fill.shader = null
            fill.color = mulAlpha(withAlpha(theme.background, .1f + overlay * .08f), alpha)
            val lineW = max(sx, 1f / max(1e-3f, m.mapRadius(1f)))
            for (i in 0 until 18) {
                val x = ((i * 127) % 1920) * sx
                val y = (((i * 211) % 1080) - 40) * sx
                canvas.drawRect(x, y, x + lineW, y + MONET_H * .28f, fill)
            }
        }
        canvas.restore()
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val wall = if (frame.paused) pausedWall(frame.wallTime) else liveWall(frame.wallTime)
        if (!halfPane) {
            fill.shader = null
            fill.color = theme.background or (0xff shl 24)
            canvas.drawRect(full, fill)
            if (picture != null) drawPicture(canvas, full, .5f, 1f, wall)
            else { fill.shader = fallbackShader; canvas.drawRect(full, fill) }
            fill.shader = readabilityShader
            canvas.drawRect(full, fill)
            fill.shader = null
            return
        }
        fill.shader = null
        fill.color = theme.background or (0xff shl 24)
        canvas.drawRect(full, fill)
        fill.shader = fallbackShader
        canvas.drawRect(full, fill)
        if (picture != null) {
            val pane = RectF(0f, 0f, paneW, h)
            val imageOpacity = (if (theme.isDaylight) .7f else .3f) + overlay * .16f
            canvas.saveLayer(pane, null)
            canvas.clipRect(pane)
            drawPicture(canvas, pane, ((50f + offsetX).coerceIn(10f, 90f)) / 100f, imageOpacity, wall)
            canvas.drawRect(pane, maskPaint)
            canvas.restore()
        }
        fill.shader = paneShade; canvas.drawRect(full, fill)
        fill.shader = paneBloom; canvas.drawRect(full, fill)
        fill.shader = readabilityShader; canvas.drawRect(full, fill)
        fill.shader = null
    }

    // 暂停时漂移停在原处（墙上时间继续走，扣掉暂停的那段）
    private var pausedAt = Double.NaN
    private var pausedTotal = 0.0
    private fun pausedWall(wall: Double): Double { if (pausedAt.isNaN()) pausedAt = wall; return pausedAt - pausedTotal }
    private fun liveWall(wall: Double): Double {
        if (!pausedAt.isNaN()) { pausedTotal += wall - pausedAt; pausedAt = Double.NaN }
        return wall - pausedTotal
    }

    override val animatesWhenPaused get() = false

    override fun release() { picture?.recycle() }
}

// =============================================================================================
// 隐现

internal val LatentBackground = FxBackgroundStyle(
    id = "latent",
    label = "隐现",
    order = 30,
    glyph = FxGlyphs.BG_LATENT,
    settings = listOf(
        FxSettingGroup("隐现背景", listOf(
            FxSetting.Choice("displayMode", "显示图层", "both", listOf("dithering" to "像素", "mesh" to "流体", "both" to "混合")),
            FxSetting.Choice("colorSource", "颜色来源", "cover-theme", listOf("cover-theme" to "封面与主题", "cover-only" to "仅封面取色")),
            FxSetting.Toggle("enhancedBeatResponse", "增强节拍响应", true, hint = "让像素和流体速度在宽频能量上升沿产生更明显的加速"),
            FxSetting.Toggle("overlayEnabled", "可读性叠色", true),
            FxSetting.Slider("overlayOpacity", "叠色透明度", .35f, 0f, 1f, .05f, ::pct),
        )),
        FxSettingGroup("像素背景", listOf(
            FxSetting.Slider("ditheringSpeed", "基础速度", .1f, 0f, 2f, .05f),
            FxSetting.Slider("ditheringAudioSpeed", "音频响应最大速度", 1.2f, 0f, 2f, .05f),
            FxSetting.Slider("ditheringSize", "像素尺寸", 2.5f, .5f, 8f, .1f),
            FxSetting.Slider("ditheringOpacity", "像素层透明度", .55f, 0f, 1f, .05f, ::pct),
        )),
        FxSettingGroup("流体背景", listOf(
            FxSetting.Slider("meshSpeed", "基础速度", .3f, 0f, 2f, .05f),
            FxSetting.Slider("meshAudioSpeed", "音频响应最大速度", 2f, 0f, 2f, .05f),
            FxSetting.Slider("meshDistortion", "流体扭曲", .8f, 0f, 2f, .05f),
            FxSetting.Slider("meshSwirl", "流体旋涡", .1f, 0f, 1f, .05f),
        )),
    ),
    quickControls = listOf("displayMode", "colorSource", "overlayEnabled"),
    create = ::LatentBackgroundRenderer,
)

private class LatentBackgroundRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val t = env.tuning
    private val w = env.width.toFloat()
    private val h = env.height.toFloat()
    private val mode = t.string("displayMode").ifEmpty { "both" }
    private val showDithering = mode != "mesh"
    private val showMesh = mode != "dithering"
    private val enhanced = t.bool("enhancedBeatResponse")
    private val overlayOn = t.bool("overlayEnabled")
    private val overlayOpacity = t.float("overlayOpacity").coerceIn(0f, 1f)
    private val dSpeed = t.float("ditheringSpeed").coerceIn(0f, 2f)
    private val dAudio = t.float("ditheringAudioSpeed").coerceIn(0f, 2f)
    private val dSize = t.float("ditheringSize").coerceIn(.5f, 8f)
    private val dOpacity = t.float("ditheringOpacity").coerceIn(0f, 1f)
    private val mSpeed = t.float("meshSpeed").coerceIn(0f, 2f)
    private val mAudio = t.float("meshAudioSpeed").coerceIn(0f, 2f)
    private val mDistortion = t.float("meshDistortion").coerceIn(0f, 2f)
    private val mSwirl = t.float("meshSwirl").coerceIn(0f, 1f)
    private val static = env.preview || env.reduceMotion

    // resolveLatentShaderColors
    private val ditherBack: Int
    private val ditherFront: Int
    private val mesh: IntArray

    init {
        val cc = env.song.coverColors
        val primary = cc.getOrNull(0) ?: theme.secondary
        if (t.string("colorSource") == "cover-only") {
            val secondary = cc.getOrNull(1) ?: primary
            val tertiary = cc.getOrNull(2) ?: secondary
            ditherBack = tertiary; ditherFront = primary
            mesh = intArrayOf(primary, secondary, tertiary, cc.getOrNull(3) ?: primary, cc.getOrNull(4) ?: secondary, cc.getOrNull(5) ?: tertiary)
        } else {
            val secondary = cc.getOrNull(1) ?: theme.primary
            ditherBack = theme.background; ditherFront = primary
            mesh = intArrayOf(primary, secondary, cc.getOrNull(2) ?: primary, cc.getOrNull(3) ?: secondary, theme.background, theme.accent)
        }
    }

    // 着色器编译失败（个别 GPU 驱动不认某些写法）时同样退回渐变，不让整页崩掉
    private val shaders: LatentShaders? =
        if (Build.VERSION.SDK_INT >= 33) runCatching { LatentShaders(w, h, mesh, ditherBack, ditherFront) }.getOrNull() else null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderPaint = Paint()

    private var lastWall = Double.NaN
    private var playing = 1f
    private var power = 0f
    private var bass = 0f
    private var mid = 0f
    private var beatSpeed = 0f
    private var prevEnergy = 0f
    private var onset = 0f
    private var meshTime = 0f
    private var ditherTime = 0f

    override val animatesWhenPaused get() = !static

    private fun ease(a: Float, b: Float, k: Float) = a + (b - a) * k

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val wall = frame.wallTime
        val dtMs = if (lastWall.isNaN()) 0.0 else ((wall - lastWall) * 1000).coerceIn(0.0, 100.0)
        lastWall = wall
        val paused = frame.paused
        playing = ease(playing, if (paused) 0f else 1f, (1 - exp(-dtMs / 300.0)).toFloat())
        val a = frame.audio
        val energy = if (paused) 0f else (a.bass * .22f + a.lowMid * .18f + a.mid * .22f + a.vocal * .28f + a.treble * .1f).coerceIn(0f, 1f).pow(.55f)
        power = ease(power, if (paused) 0f else a.power, .12f)
        bass = ease(bass, if (paused) 0f else a.bass, .16f)
        mid = ease(mid, if (paused) 0f else max(a.mid, a.vocal), .13f)
        onset = if (enhanced) max(onset * .84f, ((energy - prevEnergy) * 7f).coerceIn(0f, 1f)) else 0f
        prevEnergy = energy
        val speedTarget = if (enhanced) (energy * .42f + onset * .85f).coerceIn(0f, 1f) else energy
        beatSpeed = ease(beatSpeed, speedTarget, if (speedTarget > beatSpeed) .42f else .14f)
        fun speedOf(base: Float, audio: Float) = ease(base * .12f, ease(base, audio, beatSpeed).coerceIn(0f, 2f), playing)
        if (!static) {
            val dt = (dtMs / 1000.0).toFloat()
            meshTime += dt * speedOf(mSpeed, mAudio)
            ditherTime += dt * speedOf(dSpeed, dAudio)
        }

        fill.shader = null
        fill.color = theme.background or (0xff shl 24)
        canvas.drawRect(0f, 0f, w, h, fill)

        val sh = shaders
        if (sh != null) {
            if (showMesh) {
                shaderPaint.blendMode = BlendMode.SRC_OVER
                shaderPaint.alpha = 255
                shaderPaint.shader = sh.mesh(meshTime, mDistortion + power * .62f, mSwirl + mid * .38f, 1.04f + mid * .34f, .94f + power * .16f, 1.025f + power * .018f)
                canvas.drawRect(0f, 0f, w, h, shaderPaint)
            }
            if (showDithering) {
                shaderPaint.blendMode = if (showMesh) BlendMode.SOFT_LIGHT else BlendMode.SRC_OVER
                shaderPaint.alpha = (255 * if (showMesh) min(1f, dOpacity + bass * .25f) else 1f).roundToInt()
                shaderPaint.shader = sh.dither(ditherTime, max(.5f, dSize - bass * dSize * .34f) * css, 1.015f + bass * .025f)
                canvas.drawRect(0f, 0f, w, h, shaderPaint)
            }
            shaderPaint.shader = null
            shaderPaint.blendMode = BlendMode.SRC_OVER
        } else {
            drawFallback(canvas)
        }

        if (overlayOn && overlayOpacity > 0f) {
            fill.color = withAlpha(theme.background, overlayOpacity)
            canvas.drawRect(0f, 0f, w, h, fill)
        }
    }

    /** 没有 RuntimeShader（Android 12 及以下）：几团缓慢游走的径向渐变代替流体，像素层省掉。 */
    private fun drawFallback(canvas: Canvas) {
        if (!showMesh) {
            fill.shader = LinearGradient(0f, 0f, w, h, ditherBack, ditherFront, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, fill)
            fill.shader = null
            return
        }
        val tt = meshTime
        val r = hypot(w, h) * .55f
        for (i in mesh.indices) {
            val x = w * (.5f + .42f * sin(tt * (.31f + .07f * i) + i * 1.7f))
            val y = h * (.5f + .4f * cos(tt * (.27f + .05f * i) + i * 2.3f))
            fill.shader = RadialGradient(x, y, r, withAlpha(mesh[i], .55f), withAlpha(mesh[i], 0f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, fill)
        }
        fill.shader = null
    }
}

@RequiresApi(33)
private class LatentShaders(private val w: Float, private val h: Float, mesh: IntArray, back: Int, front: Int) {
    private val meshShader = ShaderPrograms.create(MESH_AGSL)
    private val ditherShader = ShaderPrograms.create(DITHER_AGSL)

    init {
        meshShader.setFloatUniform("res", w, h)
        mesh.forEachIndexed { i, c -> setColor(meshShader, "c$i", c) }
        ditherShader.setFloatUniform("res", w, h)
        setColor(ditherShader, "back", back)
        setColor(ditherShader, "front", front)
    }

    private fun setColor(s: RuntimeShader, name: String, c: Int) =
        s.setFloatUniform(name, ((c shr 16) and 0xff) / 255f, ((c shr 8) and 0xff) / 255f, (c and 0xff) / 255f, 1f)

    fun mesh(time: Float, distortion: Float, swirl: Float, sat: Float, bright: Float, zoom: Float): Shader {
        meshShader.setFloatUniform("t", time)
        meshShader.setFloatUniform("distortion", distortion)
        meshShader.setFloatUniform("swirl", swirl)
        meshShader.setFloatUniform("sat", sat)
        meshShader.setFloatUniform("bright", bright)
        meshShader.setFloatUniform("zoom", zoom)
        return meshShader
    }

    fun dither(time: Float, px: Float, zoom: Float): Shader {
        ditherShader.setFloatUniform("t", time)
        ditherShader.setFloatUniform("px", px)
        ditherShader.setFloatUniform("zoom", zoom)
        return ditherShader
    }

    companion object {
        /** 六个色点沿各自的利萨如轨迹游走，按反距离加权混色；先做一层正弦扭曲，再绕中心旋一下。 */
        private val MESH_AGSL: String = buildString {
            append(
                """
                uniform float2 res;
                uniform float t;
                uniform float distortion;
                uniform float swirl;
                uniform float sat;
                uniform float bright;
                uniform float zoom;
                uniform float4 c0; uniform float4 c1; uniform float4 c2; uniform float4 c3; uniform float4 c4; uniform float4 c5;
                half4 main(float2 fc) {
                    float2 q = (fc - res * 0.5) / zoom + res * 0.5;
                    float ar = res.x / res.y;
                    float2 p = float2((q.x / res.x - 0.5) * ar, q.y / res.y - 0.5);
                    p += distortion * 0.16 * float2(
                        sin(p.y * 3.1 + t * 0.8 + sin(p.x * 2.2 - t * 0.5) * 1.3),
                        cos(p.x * 2.9 - t * 0.7 + sin(p.y * 2.4 + t * 0.4) * 1.3));
                    float r = length(p);
                    float a = swirl * 4.0 * exp(-r * 2.2);
                    float cs = cos(a); float sn = sin(a);
                    p = float2(p.x * cs - p.y * sn, p.x * sn + p.y * cs);
                    float3 col = float3(0.0);
                    float ws = 0.0;
                """.trimIndent()
            )
            append('\n')
            for (i in 0 until 6) {
                val fx = .23 + .061 * i; val fy = .19 + .047 * i
                append("    { float2 k = float2(sin(t * $fx + ${i * 1.7}) * 0.46 * ar, cos(t * $fy + ${i * 2.3}) * 0.42);")
                append(" float d = distance(p, k); float wt = 1.0 / (d * d * d + 0.015); col += c$i.rgb * wt; ws += wt; }\n")
            }
            append(
                """
                    col /= ws;
                    float l = dot(col, float3(0.2126, 0.7152, 0.0722));
                    col = mix(float3(l), col, sat) * bright;
                    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
                }
                """.trimIndent()
            )
        }

        /** 「warp」形状的流动明暗场，按像素格做 4×4 Bayer 有序抖动成前景 / 背景两色。 */
        private val DITHER_AGSL: String = """
            uniform float2 res;
            uniform float t;
            uniform float px;
            uniform float zoom;
            uniform float4 back;
            uniform float4 front;
            float bayer2(float2 a) { a = floor(a); return fract(a.x * 0.5 + a.y * a.y * 0.75); }
            float bayer4(float2 a) { return bayer2(0.5 * a) * 0.25 + bayer2(a); }
            half4 main(float2 fc) {
                float2 c = (fc - res * 0.5) / zoom + res * 0.5;
                float2 cell = floor(c / px);
                float2 uv = cell * px / res.y;
                float2 wv = uv * 2.2;
                for (int i = 0; i < 3; i++) {
                    float fi = float(i);
                    wv += 0.55 * float2(sin(wv.y * 1.7 + t * 0.6 + fi), cos(wv.x * 1.5 - t * 0.5 + fi * 1.3));
                }
                float v = 0.5 + 0.5 * sin(wv.x + wv.y * 0.6 + t * 0.4);
                float thr = bayer4(cell) + 0.03125;
                return v > thr ? half4(front) : half4(back);
            }
        """.trimIndent()
    }
}
