package com.olbyine.music.playback

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 动态样式的背景动画。[bgScale] 是每 dp 画多少像素：柔和的渐变类用很低的分辨率画、交给 ImageView 放大，
 * 每帧只有几十 KB；星星、花瓣、网格这类有细节的用 1 倍左右。
 */
internal enum class WidgetMotion(val bgScale: Float) {
    NONE(0f),
    FLUID(.5f),
    MESH(.5f),
    GRADIENT_FLOW(.5f),
    AURORA_FLOW(.6f),
    STARFIELD(1.25f),
    SPECTRUM(1f),
    PULSE(.75f),
    NEON_ORBIT(1f),
    SAKURA(1f),
    RIPPLE(.75f),
    CRT(1f),
    DOT_MATRIX(1f),
    VINYL_SPIN(.6f),
    ;

    /** 是否要从封面取色。 */
    val usesPalette: Boolean get() = this == FLUID || this == SPECTRUM || this == PULSE
}

/** 叠在 LyricKt 歌词上的后期效果。 */
internal enum class LyricEffect { NONE, SCANLINES, DOT_MATRIX }

/** 每帧传给动态背景的输入：时间（秒）、音频能量、是否在播放。 */
internal class MotionInput(
    val time: Float,
    val level: Float,
    val beat: Float,
    val bands: FloatArray,
    val playing: Boolean,
    val live: Boolean,
)

/** 跨帧保留的动画状态（频谱柱的平滑高度、律动光环）。 */
internal class MotionState {
    val bars = FloatArray(SPECTRUM_BARS)
    /** 平滑后的响度：上升快、回落慢，背景跟着音乐「呼吸」，而不是每个鼓点一明一暗地闪。 */
    var level = 0f
    val rings = ArrayList<Float>()
    var lastRing = -10f
    var lastTime = -1f
}

private const val SPECTRUM_BARS = 28

internal fun liveMotionInput(time: Float, playing: Boolean): MotionInput {
    val live = playing && System.nanoTime() - AudioEnergy.stamp < 300_000_000L
    return MotionInput(
        time = time,
        level = if (live) AudioEnergy.level.coerceIn(0f, 1f) else 0f,
        beat = if (live) AudioEnergy.beat.coerceIn(0f, 1f) else 0f,
        bands = if (live) AudioEnergy.bands.copyOf() else FloatArray(AudioEnergy.BANDS),
        playing = playing,
        live = live,
    )
}

/** 设置页预览用：没有真实音频时用正弦波模拟一段有起伏的能量。 */
internal fun previewMotionInput(time: Float): MotionInput {
    val level = .45f + .35f * sin(time * 3.1f).let { it * it }
    val beat = if ((time * 2f) % 1f < .15f) 1f else 0f
    val bands = FloatArray(AudioEnergy.BANDS) { i -> (.35f + .55f * abs(sin(time * (2.2f + i * .7f) + i))).coerceIn(0f, 1f) }
    return MotionInput(time, level, beat, bands, playing = true, live = true)
}

/** 从封面取 4 个好看的颜色：按色相分桶，取占比最高的几个，再把饱和度和亮度拉到适合做背景的范围。 */
internal fun coverPalette(art: Bitmap?, fallback: List<Int>): IntArray {
    val defaults = (fallback.takeIf { it.size >= 2 } ?: listOf(0xFF5B6CFF.toInt(), 0xFFFF6FB1.toInt(), 0xFF00C9A7.toInt(), 0xFFFFB347.toInt()))
    if (art == null) return IntArray(4) { defaults[it % defaults.size] }
    val small = Bitmap.createScaledBitmap(art, 16, 16, true)
    val buckets = Array(12) { FloatArray(4) } // r, g, b, weight
    val hsl = FloatArray(3)
    for (y in 0 until 16) for (x in 0 until 16) {
        val p = small.getPixel(x, y)
        ColorUtils.colorToHSL(p, hsl)
        val weight = hsl[1] * (1f - abs(hsl[2] - .5f) * 1.6f).coerceAtLeast(.05f)
        val bucket = buckets[((hsl[0] / 30f).toInt()).coerceIn(0, 11)]
        bucket[0] += Color.red(p) * weight
        bucket[1] += Color.green(p) * weight
        bucket[2] += Color.blue(p) * weight
        bucket[3] += weight
    }
    if (small !== art) small.recycle()
    val picked = buckets.filter { it[3] > .4f }.sortedByDescending { it[3] }.take(4).map {
        val color = Color.rgb((it[0] / it[3]).roundToInt().coerceIn(0, 255), (it[1] / it[3]).roundToInt().coerceIn(0, 255), (it[2] / it[3]).roundToInt().coerceIn(0, 255))
        ColorUtils.colorToHSL(color, hsl)
        ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1].coerceIn(.45f, .85f), hsl[2].coerceIn(.42f, .62f)))
    }
    if (picked.isEmpty()) return IntArray(4) { defaults[it % defaults.size] }
    // 颜色不够 4 个时，用色相偏移补齐，保证流动时有层次
    return IntArray(4) { i ->
        picked.getOrNull(i) ?: run {
            ColorUtils.colorToHSL(picked[i % picked.size], hsl)
            ColorUtils.HSLToColor(floatArrayOf((hsl[0] + 28f * i) % 360f, hsl[1], (hsl[2] + if (i % 2 == 0) .08f else -.08f).coerceIn(.3f, .7f)))
        }
    }
}

private fun withAlpha(color: Int, alpha: Float) = ColorUtils.setAlphaComponent(color, (alpha.coerceIn(0f, 1f) * 255).roundToInt())

private fun tone(color: Int, lightness: Float, saturation: Float? = null): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color, hsl)
    return ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation ?: hsl[1], lightness))
}

private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)

private fun Canvas.blob(x: Float, y: Float, r: Float, color: Int, alpha: Float) {
    if (r <= 0f) return
    blobPaint.shader = RadialGradient(x, y, r, intArrayOf(withAlpha(color, alpha), withAlpha(color, alpha * .45f), withAlpha(color, 0f)),
        floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    drawCircle(x, y, r, blobPaint)
}

/** 稳定的伪随机数：同一个种子每帧都一样，星星、花瓣的位置才不会乱跳。 */
private fun hash(i: Int, salt: Int): Float {
    var x = i * 374761393 + salt * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xFFFFFF) / 16777215f
}

private fun fract(v: Float) = v - floor(v)

/** 画一帧动态背景，[s] 是每 dp 的像素数。 */
internal fun drawMotionBackdrop(c: Canvas, w: Float, h: Float, s: Float, style: WidgetStyle, palette: IntArray, input: MotionInput, state: MotionState) {
    val t = input.time
    val dt = if (state.lastTime < 0f) 1f / 30f else (t - state.lastTime).coerceIn(0f, .25f)
    state.lastTime = t
    val rate = if (input.level > state.level) 6f else 1.8f
    state.level += (input.level - state.level) * (1f - exp(-rate * dt))
    val level = state.level
    when (style.motion) {
        WidgetMotion.NONE -> Unit
        WidgetMotion.FLUID -> {
            // Apple Music 式流体：几团封面色在暗底上缓慢漂移、互相融合，音乐越响团越大
            c.drawColor(tone(palette[0], .13f, .45f))
            for (i in 0 until 5) {
                val fx = .5f + .45f * sin(t * (.11f + .035f * i) + i * 1.7f)
                val fy = .5f + .5f * cos(t * (.09f + .04f * i) + i * 2.3f)
                val r = w * (.55f + .12f * sin(t * .23f + i)) * (1f + .14f * level)
                c.blob(fx * w, fy * h, r, palette[i % 4], .8f)
            }
            c.drawColor(0x38000000)
        }
        WidgetMotion.MESH -> {
            // iOS 18 式弥散渐变：浅色底上柔和的粉、蓝、绿、杏色互相晕染
            c.drawColor(style.colors.getOrElse(0) { 0xFFF7F3FA.toInt() })
            for (i in 0 until 4) {
                val color = style.colors.getOrElse(i + 1) { palette[i] }
                val fx = .5f + .5f * sin(t * (.13f + .03f * i) + i * 2.1f)
                val fy = .5f + .55f * cos(t * (.1f + .04f * i) + i * 1.3f)
                c.blob(fx * w, fy * h, w * (.5f + .08f * sin(t * .3f + i * 2f)), color, .95f)
            }
            c.drawColor(0x14FFFFFF)
        }
        WidgetMotion.GRADIENT_FLOW -> {
            // 幻彩流光：多色线性渐变缓慢旋转、平移，叠一团游走的高光
            val colors = (style.colors.takeIf { it.size >= 2 } ?: palette.toList()).toIntArray()
            val paint = Paint().apply {
                shader = LinearGradient(0f, 0f, w, 0f, colors + colors.first(), null, Shader.TileMode.MIRROR).apply {
                    setLocalMatrix(Matrix().apply {
                        postTranslate(-fract(t * .06f) * w * 2f, 0f)
                        postRotate(25f + 20f * sin(t * .2f), w / 2f, h / 2f)
                    })
                }
            }
            c.drawPaint(paint)
            c.blob(w * (.5f + .45f * sin(t * .35f)), h * (.3f + .3f * cos(t * .27f)), w * .45f, Color.WHITE, .22f)
            c.drawColor(0x26000000)
        }
        WidgetMotion.AURORA_FLOW -> {
            // 极光帷幕：沿一条飘动的曲线竖着画一排光柱，底边亮、往上渐隐，光柱亮度各不相同，看起来像垂下来的光帘
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h, 0xFF030816.toInt(), 0xFF0A1A2C.toInt(), Shader.TileMode.CLAMP)
            })
            drawStars(c, w, h, s, t, 26, .5f)
            val colors = style.colors.takeIf { it.size >= 3 } ?: palette.toList()
            val ray = Paint()
            val unit = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(Color.TRANSPARENT, 0x55FFFFFF, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, .55f, .9f, 1f), Shader.TileMode.CLAMP)
            val matrix = Matrix()
            val stepX = (1.5f * s).coerceAtLeast(1f)
            for (k in 0 until 3) {
                val color = colors[k % colors.size]
                ray.colorFilter = android.graphics.PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
                var x = 0f
                while (x < w) {
                    val u = x / w
                    val base = h * (.5f + .13f * k) + sin(u * 6.6f + t * (.5f + .17f * k) + k * 1.9f) * h * .1f +
                        sin(u * 15.4f - t * (.8f + .1f * k)) * h * .035f
                    val shimmer = .5f + .5f * sin(u * 37f + t * 1.7f + k * 2.2f) * sin(u * 11f - t * .9f)
                    val length = h * (.28f + .22f * shimmer)
                    matrix.setScale(1f, length + 4f * s)
                    matrix.postTranslate(0f, base - length)
                    unit.setLocalMatrix(matrix)
                    ray.shader = unit
                    ray.alpha = ((.25f + .55f * shimmer) * (1f - .2f * k) * 255).roundToInt().coerceIn(0, 255)
                    c.drawRect(x, base - length, x + stepX + .5f, base + 4f * s, ray)
                    x += stepX
                }
            }
            c.drawColor(0x1A000000)
        }
        WidgetMotion.STARFIELD -> {
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, w * .4f, h, 0xFF070B1F.toInt(), 0xFF1B1440.toInt(), Shader.TileMode.CLAMP)
            })
            c.blob(w * (.75f + .08f * sin(t * .05f)), h * .2f, w * .45f, 0xFF6A4CFF.toInt(), .22f)
            c.blob(w * .1f, h, w * .4f, 0xFF1F7AFF.toInt(), .16f)
            drawStars(c, w, h, s, t, 70, 1f)
            // 流星：每 7 秒一颗，起点随周期变化
            val cycle = floor(t / 7f).toInt()
            val phase = fract(t / 7f)
            if (phase < .14f) {
                val p = phase / .14f
                val sx = w * (.15f + hash(cycle, 9) * .5f)
                val sy = h * (.02f + hash(cycle, 11) * .2f)
                val hx = sx + w * .5f * p
                val hy = sy + h * .45f * p
                val tail = w * .16f
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = 1.4f * s
                    strokeCap = Paint.Cap.ROUND
                    shader = LinearGradient(hx, hy, hx - tail, hy - tail * .9f, withAlpha(Color.WHITE, 1f - p * .6f), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                }
                c.drawLine(hx, hy, hx - tail, hy - tail * .9f, paint)
            }
        }
        WidgetMotion.SPECTRUM -> {
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h, tone(palette[0], .1f, .4f), tone(palette[1], .05f, .3f), Shader.TileMode.CLAMP)
            })
            c.blob(w * .5f, h * 1.05f, w * .6f * (1f + level * .4f), palette[0], .35f + .3f * level)
            val n = SPECTRUM_BARS
            val gap = w / n
            val barW = gap * .56f
            val floorY = h - 8f * s
            val maxH = h * .5f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, floorY - maxH, 0f, floorY, intArrayOf(withAlpha(palette[2], .95f), withAlpha(palette[0], .85f), withAlpha(palette[1], .55f)),
                    floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            }
            for (i in 0 until n) {
                val f = i.toFloat() / (n - 1) * (AudioEnergy.BANDS - 1)
                val lo = floor(f).toInt().coerceIn(0, AudioEnergy.BANDS - 1)
                val hi = (lo + 1).coerceAtMost(AudioEnergy.BANDS - 1)
                val band = input.bands[lo] + (input.bands[hi] - input.bands[lo]) * (f - lo)
                val wobble = .72f + .28f * sin(t * 7.3f + i * 1.7f) * sin(t * 3.1f + i * .6f)
                val target = when {
                    input.live -> (.1f + .9f * band) * wobble
                    input.playing -> .1f + .09f * (.5f + .5f * sin(t * 2.4f + i * .45f))
                    else -> .05f
                }
                val current = state.bars[i]
                val rate = if (target > current) 22f else 6f
                state.bars[i] = current + (target - current) * (1f - exp(-rate * dt))
                val bh = (state.bars[i] * maxH).coerceAtLeast(2f * s)
                val x = i * gap + (gap - barW) / 2f
                c.drawRoundRect(RectF(x, floorY - bh, x + barW, floorY), barW / 2f, barW / 2f, paint)
            }
            c.drawColor(0x1F000000)
        }
        WidgetMotion.PULSE -> {
            c.drawColor(tone(palette[0], .1f, .5f))
            // 光环从封面中心扩散（标准版式里封面在左上角 14dp/12dp、44dp 大小）
            val cx = 36f * s
            val cy = 34f * s
            c.blob(cx, cy, w * .42f * (1f + .35f * level), palette[1], .75f)
            c.blob(w * .95f, h * .95f, w * .45f, palette[2], .45f)
            val beatNow = input.beat > .55f && t - state.lastRing > .28f
            val idle = input.playing && !input.live && t - state.lastRing > 1.6f
            if (beatNow || idle) {
                state.rings += t
                state.lastRing = t
            }
            state.rings.removeAll { t - it > 1.8f || t < it }
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
            for (born in state.rings) {
                val age = (t - born) / 1.8f
                ring.strokeWidth = (3f - 2f * age) * s
                ring.color = withAlpha(palette[3], (1f - age) * .55f)
                c.drawCircle(cx, cy, w * (.08f + .7f * age), ring)
            }
            c.drawColor(0x26000000)
        }
        WidgetMotion.NEON_ORBIT -> {
            // 合成波：紫黑天空、地平线发光，透视网格朝你移动；霓虹光沿边框流转
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF07040F.toInt(), 0xFF1A0730.toInt(), 0xFF2A0A3A.toInt()), floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP)
            })
            val horizon = h * .62f
            c.blob(w * .5f, horizon, w * .55f, style.colors.getOrElse(0) { Color.MAGENTA }, .45f + .25f * level)
            // 条纹落日
            val sunR = h * .3f
            val sunX = w * .8f
            // 单独一层画，条纹镂空只挖太阳，不挖背景
            c.saveLayer(sunX - sunR, horizon - sunR, sunX + sunR, horizon, null)
            val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, horizon - sunR, 0f, horizon, 0xFFFFD36E.toInt(), 0xFFFF3D8B.toInt(), Shader.TileMode.CLAMP)
            }
            c.drawCircle(sunX, horizon, sunR, sun)
            val cut = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
            val bandShift = fract(t * .35f)
            for (k in 0 until 6) {
                val y = horizon - sunR * .55f + (k + bandShift) * sunR * .1f
                c.drawRect(sunX - sunR, y, sunX + sunR, y + sunR * .025f * (k + bandShift + 1f), cut)
            }
            c.restore()
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(0x00000000, 0x00000000, 0x33000000), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
            })
            val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f * s }
            val shift = fract(t * .55f)
            for (k in 0 until 9) {
                val z = (k + shift) / 9f
                val y = horizon + (h - horizon) * z * z
                grid.color = withAlpha(style.colors.getOrElse(0) { Color.MAGENTA }, .1f + .35f * z)
                c.drawLine(0f, y, w, y, grid)
            }
            for (k in -8..8) {
                grid.color = withAlpha(style.colors.getOrElse(0) { Color.MAGENTA }, .22f)
                c.drawLine(w / 2f + k * w * .035f, horizon, w / 2f + k * w * .22f, h, grid)
            }
            val colors = (style.colors.takeIf { it.size >= 2 } ?: palette.toList()).toIntArray()
            val sweep = SweepGradient(w / 2f, h / 2f, colors + colors.first(), null).apply {
                setLocalMatrix(Matrix().apply { postRotate(t * 110f, w / 2f, h / 2f) })
            }
            val inset = 1.2f * s
            val rect = RectF(inset, inset, w - inset, h - inset)
            val radius = 24f * s - inset
            c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE; strokeWidth = 7f * s; shader = sweep; alpha = 70
                maskFilter = BlurMaskFilter(5f * s, BlurMaskFilter.Blur.NORMAL)
            })
            c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE; strokeWidth = 1.8f * s; shader = sweep
            })
        }
        WidgetMotion.SAKURA -> {
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, w, h, 0xFFFFF5F7.toInt(), 0xFFFADDE6.toInt(), Shader.TileMode.CLAMP)
            })
            c.blob(w * .9f, h * .1f, w * .4f, 0xFFFFC9D9.toInt(), .6f)
            val petal = Paint(Paint.ANTI_ALIAS_FLAG)
            val path = Path()
            for (i in 0 until 18) {
                val size = (5f + 5f * hash(i, 3)) * s
                val period = 7f + 6f * hash(i, 5)
                val y = fract(hash(i, 7) + t / period) * (h + size * 4f) - size * 2f
                val x = hash(i, 13) * w + sin(t * (.8f + hash(i, 17)) + i) * 14f * s
                val angle = t * (40f + 80f * hash(i, 19)) * if (i % 2 == 0) 1f else -1f
                c.save()
                c.translate(x, y)
                c.rotate(angle)
                c.scale(1f, .55f + .45f * abs(sin(t * 1.3f + i)))
                path.reset()
                // 花瓣：两段弧线拼成，尖端带一个小缺口
                // 樱花瓣：底部收窄成柄，顶端两片圆瓣中间一个 V 形缺口
                path.moveTo(0f, size)
                path.cubicTo(-size * .72f, size * .35f, -size * .62f, -size * .92f, -size * .16f, -size)
                path.lineTo(0f, -size * .8f)
                path.lineTo(size * .16f, -size)
                path.cubicTo(size * .62f, -size * .92f, size * .72f, size * .35f, 0f, size)
                path.close()
                petal.shader = LinearGradient(0f, -size, 0f, size, 0xFFFFE6EE.toInt(), 0xFFF28AAE.toInt(), Shader.TileMode.CLAMP)
                petal.alpha = (170 + 80 * hash(i, 23)).toInt()
                c.drawPath(path, petal)
                c.restore()
            }
        }
        WidgetMotion.RIPPLE -> {
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h, 0xFF0B2C44.toInt(), 0xFF041019.toInt(), Shader.TileMode.CLAMP)
            })
            c.blob(w * .85f, h * .12f, w * .3f, 0xFFBFE8FF.toInt(), .25f)
            val colors = style.colors.takeIf { it.size >= 3 } ?: palette.toList()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val path = Path()
            for (k in 0 until 4) {
                path.reset()
                val base = h * (.6f + .1f * k)
                val amp = h * (.05f + .015f * k) * (1f + level * 1.2f)
                val steps = 32
                path.moveTo(0f, h)
                for (i in 0..steps) {
                    val x = w * i / steps
                    val y = base + sin(x / w * 2f * PI.toFloat() * (1.1f + .35f * k) + t * (1.1f - .18f * k) + k * 1.4f) * amp
                    path.lineTo(x, y)
                }
                path.lineTo(w, h)
                path.close()
                val color = colors[k % colors.size]
                paint.shader = LinearGradient(0f, base - amp, 0f, h, withAlpha(color, .55f - .08f * k), withAlpha(color, .1f), Shader.TileMode.CLAMP)
                c.drawPath(path, paint)
            }
        }
        WidgetMotion.CRT -> {
            c.drawColor(0xFF020A05.toInt())
            c.blob(w * .45f, h * .5f, w * .75f, 0xFF0E3A1C.toInt(), .85f)
            // 慢慢往下滚的亮带
            val bandY = fract(t * .18f) * (h * 1.4f) - h * .2f
            c.drawRect(0f, bandY - h * .15f, w, bandY + h * .15f, Paint().apply {
                shader = LinearGradient(0f, bandY - h * .15f, 0f, bandY + h * .15f,
                    intArrayOf(0x0033FF77, 0x1433FF77, 0x0033FF77), null, Shader.TileMode.CLAMP)
            })
            val line = Paint().apply { color = 0x40000000 }
            var y = 0f
            while (y < h) {
                c.drawRect(0f, y, w, y + 1f * s, line)
                y += 3f * s
            }
        }
        WidgetMotion.DOT_MATRIX -> {
            c.drawColor(0xFF0B0B0C.toInt())
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x17FFFFFF }
            val step = 6f * s
            var y = step / 2f
            while (y < h) {
                var x = step / 2f
                while (x < w) {
                    c.drawCircle(x, y, .7f * s, dot)
                    x += step
                }
                y += step
            }
            // Nothing 式红色录音点：播放时呼吸
            val alpha = if (input.playing) .55f + .45f * sin(t * PI.toFloat()) else .35f
            c.drawCircle(w - 18f * s, 16f * s, 3.2f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(0xFFD71921.toInt(), alpha) })
        }
        WidgetMotion.VINYL_SPIN -> {
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, w, h, style.colors.getOrElse(0) { 0xFF30271F.toInt() }, style.colors.getOrElse(1) { 0xFF120F0D.toInt() }, Shader.TileMode.CLAMP)
            })
            c.blob(w * .2f, h * .5f, w * .4f, 0xFFF3B878.toInt(), .1f + .08f * level)
        }
    }
}

private fun drawStars(c: Canvas, w: Float, h: Float, s: Float, t: Float, count: Int, strength: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    for (i in 0 until count) {
        val x = hash(i, 1) * w
        val y = hash(i, 2) * h * .9f
        val size = (.5f + 1.3f * hash(i, 4) * hash(i, 4)) * s
        val twinkle = .5f + .5f * sin(t * (1.2f + 2.5f * hash(i, 6)) + hash(i, 8) * 6.28f)
        paint.alpha = ((.2f + .8f * twinkle) * 255 * strength).roundToInt().coerceIn(0, 255)
        c.drawCircle(x, y, size, paint)
    }
}

/** 黑胶旋转：唱片本体（含封面标签）按播放进度转动，反光保持不动，看起来才像真的在转。 */
internal fun drawSpinningVinyl(base: Bitmap, angle: Float, out: Bitmap) {
    out.eraseColor(Color.TRANSPARENT)
    val c = Canvas(out)
    val s = out.width.toFloat()
    val cx = s / 2f
    c.save()
    c.rotate(angle, cx, cx)
    c.drawBitmap(base, null, RectF(0f, 0f, s, s), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    c.restore()
    c.drawCircle(cx, cx, cx - 1f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = SweepGradient(cx, cx, intArrayOf(0x00FFFFFF, 0x2EFFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x24FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, .08f, .2f, .5f, .58f, .7f, 1f))
    })
}

/** 歌词后期：CRT 扫描线（把 LyricKt 的字切成一条条横线）。 */
internal fun applyScanlines(ink: Bitmap, scale: Float) {
    val c = Canvas(ink)
    val paint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        color = Color.argb(120, 0, 0, 0)
    }
    var y = 0f
    val step = 2.6f * scale
    while (y < ink.height) {
        c.drawRect(0f, y, ink.width.toFloat(), y + step * .38f, paint)
        y += step
    }
}

/**
 * 歌词后期：LED 点阵。把 LyricKt 画好的歌词按格子求平均，每格画一颗圆点，
 * 已唱/未唱的透明度层次原样保留，所以逐字扫光在点阵上也看得出来。
 */
internal fun applyDotMatrix(ink: Bitmap, scale: Float, out: Bitmap): Bitmap {
    val w = ink.width
    val h = ink.height
    val cell = (1.4f * scale).coerceAtLeast(3f)
    val cols = (w / cell).toInt().coerceAtLeast(1)
    val rows = (h / cell).toInt().coerceAtLeast(1)
    val pixels = IntArray(w * h)
    ink.getPixels(pixels, 0, w, 0, 0, w, h)
    out.eraseColor(Color.TRANSPARENT)
    val c = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val ox = (w - cols * cell) / 2f
    val oy = (h - rows * cell) / 2f
    for (row in 0 until rows) {
        val y0 = (oy + row * cell).toInt().coerceIn(0, h - 1)
        val y1 = (oy + (row + 1) * cell).toInt().coerceIn(y0 + 1, h)
        for (col in 0 until cols) {
            val x0 = (ox + col * cell).toInt().coerceIn(0, w - 1)
            val x1 = (ox + (col + 1) * cell).toInt().coerceIn(x0 + 1, w)
            var a = 0; var r = 0; var g = 0; var b = 0; var n = 0
            var yy = y0
            while (yy < y1) {
                var xx = x0
                val rowStart = yy * w
                while (xx < x1) {
                    val p = pixels[rowStart + xx]
                    val pa = p ushr 24
                    a += pa
                    if (pa > 0) { r += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255 }
                    n++
                    xx++
                }
                yy++
            }
            if (n == 0) continue
            val alpha = a.toFloat() / n / 255f
            if (alpha < .1f) continue
            val lit = sqrt(alpha).coerceAtMost(1f)
            paint.color = Color.argb((lit * 255).roundToInt(), 255, 255, 255)
            c.drawCircle(ox + (col + .5f) * cell, oy + (row + .5f) * cell, cell * .42f, paint)
        }
    }
    return out
}

/** 画完整的一帧动态背景（含描边和 24dp 圆角）到 [bitmap]，[scale] 是每 dp 的像素数。 */
internal fun drawMotionFrame(bitmap: Bitmap, style: WidgetStyle, palette: IntArray, scale: Float, input: MotionInput, state: MotionState) {
    bitmap.eraseColor(Color.TRANSPARENT)
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat()
    val h = bitmap.height.toFloat()
    drawMotionBackdrop(c, w, h, scale, style, palette, input, state)
    val radius = 24f * scale
    // 分辨率太低时描边会糊，干脆不画
    if (style.stroke != 0 && style.motion != WidgetMotion.NEON_ORBIT && scale >= .9f) {
        val inset = .9f * scale
        c.drawRoundRect(RectF(inset / 2, inset / 2, w - inset / 2, h - inset / 2), radius - inset / 2, radius - inset / 2,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = inset; color = style.stroke })
    }
    // Android 12 起根布局 clipToOutline 会按 24dp 圆角清晰地裁剪；低分辨率位图自己抠圆角，放大后边缘反而发虚
    if (android.os.Build.VERSION.SDK_INT >= 31) return
    val outside = Path().apply {
        addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
        fillType = Path.FillType.INVERSE_WINDING
    }
    c.drawPath(outside, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
}
