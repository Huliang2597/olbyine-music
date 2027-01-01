// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 粒子贴图（白色 ALPHA_8，靠 Paint 颜色着色）、精灵绘制、装饰件画笔与环境层。
// 移植自 hanabi/mg/textures.ts、mg/fireworks.ts、mg/ambient.ts。
package com.olbyine.music.ui.hanabi

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 贴图

internal object HanabiTextures {
    private fun canvasOf(w: Int, h: Int): Pair<Bitmap, Canvas> {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return bmp to Canvas(bmp)
    }

    private fun Bitmap.alphaOnly(): Bitmap {
        val a = extractAlpha()
        recycle()
        return a
    }

    private fun white(alpha: Double) = Color.argb((255 * clamp01(alpha)).roundToInt(), 255, 255, 255)

    private fun radial(size: Int, stops: List<Pair<Float, Double>>, radius: Float = size / 2f): Bitmap {
        val (bmp, c) = canvasOf(size, size)
        val r = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(r, r, radius, stops.map { white(it.second) }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        return bmp.alphaOnly()
    }

    val dot: Bitmap by lazy {
        val size = 32
        radial(size, listOf(0f to 1.0, max(0f, 1 - 2f / (size / 2f)) to 1.0, 1f to 0.0))
    }

    val glow: Bitmap by lazy {
        radial(96, listOf(0f to 1.0, 0.1f to 0.95, 0.22f to 0.55, 0.42f to 0.18, 0.7f to 0.05, 1f to 0.0))
    }

    val star4: Bitmap by lazy {
        val size = 96
        val (bmp, c) = canvasOf(size, size)
        val cc = size / 2f
        val r = size * 0.48f
        val halo = Paint(Paint.ANTI_ALIAS_FLAG)
        halo.shader = RadialGradient(cc, cc, r * 0.5f, white(0.9), white(0.0), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), halo)
        val pinch = r * 0.1f
        val path = Path().apply {
            moveTo(cc, cc - r)
            quadTo(cc + pinch, cc - pinch, cc + r, cc)
            quadTo(cc + pinch, cc + pinch, cc, cc + r)
            quadTo(cc - pinch, cc + pinch, cc - r, cc)
            quadTo(cc - pinch, cc - pinch, cc, cc - r)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        bmp.alphaOnly()
    }

    val streak: Bitmap by lazy {
        val w = 16
        val h = 128
        val (bmp, c) = canvasOf(w, h)
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(white(1.0), white(0.6), white(0.28)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val mask = Paint()
        mask.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(white(0.0), white(0.85), white(1.0), white(0.85), white(0.0)),
            floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f), Shader.TileMode.CLAMP)
        mask.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask)
        bmp.alphaOnly()
    }

    val ring: Bitmap by lazy {
        val size = 160
        val (bmp, c) = canvasOf(size, size)
        val line = max(1.5f, size * 0.05f)
        c.drawCircle(size / 2f, size / 2f, size / 2f - line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = line
        })
        bmp.alphaOnly()
    }

    val square: Bitmap by lazy {
        val (bmp, c) = canvasOf(8, 8)
        c.drawColor(Color.WHITE)
        bmp.alphaOnly()
    }

    val triangle: Bitmap by lazy {
        val size = 48
        val (bmp, c) = canvasOf(size, size)
        val cc = size / 2.0
        val r = size * 0.48
        val path = Path()
        for (i in 0 until 3) {
            val a = -PI / 2 + i * PI * 2 / 3
            val x = (cc + cos(a) * r).toFloat()
            val y = (cc + sin(a) * r + r * 0.12).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        bmp.alphaOnly()
    }

    val petal: Bitmap by lazy {
        val w = 32f
        val h = 44f
        val (bmp, c) = canvasOf(32, 44)
        val cx = w / 2
        val top = h * 0.06f
        val bottom = h * 0.96f
        val notch = h * 0.16f
        val path = Path().apply {
            moveTo(cx, bottom)
            cubicTo(cx - w * 0.62f, h * 0.62f, cx - w * 0.5f, top, cx - w * 0.14f, top)
            lineTo(cx, top + notch)
            lineTo(cx + w * 0.14f, top)
            cubicTo(cx + w * 0.5f, top, cx + w * 0.62f, h * 0.62f, cx, bottom)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        bmp.alphaOnly()
    }

    fun of(tex: SparkTex): Bitmap = when (tex) {
        SparkTex.glow, SparkTex.flash -> glow
        SparkTex.dot -> dot
        SparkTex.star4 -> star4
        SparkTex.streak -> streak
    }

    fun of(tex: Tex): Bitmap = when (tex) {
        Tex.dot -> dot
        Tex.glow -> glow
        Tex.star4 -> star4
        Tex.streak -> streak
        Tex.ring -> ring
        Tex.square -> square
        Tex.triangle -> triangle
        Tex.petal -> petal
    }
}

// ---------------------------------------------------------------------------------------------
// 精灵

/** 把一张白色贴图按中心、宽高、旋转画出来，颜色由 Paint 着色（Pixi 的 Sprite + tint）。 */
internal class SpriteDrawer {
    private val matrix = Matrix()
    private val normal = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val additive = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS }

    fun draw(canvas: Canvas, bmp: Bitmap, x: Double, y: Double, w: Double, h: Double, rotation: Double, alpha: Double, color: Int, add: Boolean = false) {
        val aw = abs(w)
        val ah = abs(h)
        if (alpha <= 0.004 || aw < 0.05 || ah < 0.05 || !x.isFinite() || !y.isFinite()) return
        val p = if (add) additive else normal
        p.color = color or 0xff000000.toInt()
        p.alpha = (255 * min(1.0, alpha)).roundToInt()
        com.olbyine.music.ui.HdrInk.prepare(p)
        matrix.setTranslate(-bmp.width / 2f, -bmp.height / 2f)
        matrix.postScale((aw / bmp.width).toFloat(), (ah / bmp.height).toFloat())
        if (rotation != 0.0) matrix.postRotate(Math.toDegrees(rotation).toFloat())
        matrix.postTranslate(x.toFloat(), y.toFloat())
        canvas.drawBitmap(bmp, matrix, p)
    }

    /** 烟花用的出口：flash 走叠加混合。 */
    fun sink(canvasOf: () -> Canvas, budget: IntArray): SparkSink = SparkSink { tex, x, y, w, h, rotation, alpha, tint ->
        if (budget[0] <= 0) return@SparkSink false
        budget[0] -= 1
        draw(canvasOf(), HanabiTextures.of(tex), x, y, w, h, rotation, alpha, tint, tex == SparkTex.flash)
        true
    }
}

/** 装饰件的画笔：原生 Canvas + 精灵。 */
internal class CanvasPen(private val drawer: SpriteDrawer) : Pen {
    override lateinit var canvas: Canvas
    override val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun sprite(tex: Tex, x: Double, y: Double, w: Double, h: Double, rotation: Double, alpha: Double, color: Int, additive: Boolean) {
        drawer.draw(canvas, HanabiTextures.of(tex), x, y, w, h, rotation, alpha, color, additive)
    }

    override fun fill(color: Int, alpha: Double): Paint {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = color or 0xff000000.toInt()
        paint.alpha = (255 * clamp01(alpha)).roundToInt()
        return paint
    }

    override fun stroke(color: Int, alpha: Double, width: Double, cap: Paint.Cap, join: Paint.Join): Paint {
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(0.5, width).toFloat()
        paint.strokeCap = cap
        paint.strokeJoin = join
        paint.color = color or 0xff000000.toInt()
        paint.alpha = (255 * clamp01(alpha)).roundToInt()
        return paint
    }
}

// ---------------------------------------------------------------------------------------------
// 环境层

private const val STARS_NEAR = 0.42
private const val STARS_FAR = 0.2
private const val SMOKE = 0.3
private const val DISTANT = 0.55
private const val EMBERS = 1.25
private const val BOKEH = 1.45

internal fun parallaxY(y0: Double, rise: Double, parallax: Double, drift: Double, height: Double, margin: Double) =
    wrap(y0 + rise * parallax + drift + margin, height + margin * 2) - margin

private val DISTANT_KINDS = listOf("kiku", "botan", "ring", "yanagi", "senrin", "kamuro", "strobe", "kiku", "botan")
private const val DISTANT_DURATION = 2.6

private class DistantBurst(val y0: Double, val plan: BurstPlan)

private class Dot(
    val tex: Tex, val tint: Int, val x: Double, val y0: Double, val size: Double, val alpha: Double, val parallax: Double,
    val speed: Double, val freq: Double, val phase: Double, val sway: Double,
)

/**
 * 环境层（整个段落一份）：back = 薄烟、远处星点、远方的小烟花；front = 上升的火星、前景散景。
 * 都按屏幕坐标画，每个点在自己的视差层里随 rise 下移，在纵向 [−margin, height + margin) 里无缝循环。
 */
internal class HanabiAmbient(
    private val width: Double,
    private val height: Double,
    private val seed: String,
    private val palette: HanabiPalette,
    private val startTime: Double,
    private val endTime: Double,
    density0: Double,
    private val distantRate: Double,
) {
    private val unit = min(width, height)
    private val density = clamp(density0, 0.0, 2.0)
    private val margin = unit * 0.36
    private val span = height + margin * 2
    private val stars: List<Dot>
    private val smoke: List<Dot>
    private val embers: List<Dot>
    private val bokeh: List<Dot>
    private val distantMax = (240 * min(1.5, density)).roundToInt()
    private val distant = HashMap<Int, DistantBurst>()
    private val drawer = SpriteDrawer()

    private fun spark(i: Int) = if (palette.sparks.isEmpty()) WHITE else palette.sparks[i % palette.sparks.size]

    init {
        val rng = Rng("$seed:ambient")
        val starTint = mixColor(WHITE, palette.glow, 0.25)
        stars = List((110 * density).roundToInt()) {
            val bright = rng() < 0.08
            val depth = rng()
            Dot(
                if (bright) Tex.star4 else Tex.dot, if (bright) mixColor(WHITE, palette.glow, 0.4) else starTint, rng() * width, rng() * span,
                unit * (if (bright) 0.012 + rng() * 0.01 else 0.002 + rng() * 0.004), if (bright) 0.7 else 0.2 + rng() * 0.55,
                STARS_FAR + depth * (STARS_NEAR - STARS_FAR), 0.0, 0.15 + rng() * 0.7, rng() * TAU, 0.0,
            )
        }
        smoke = List((5 * min(1.5, density)).roundToInt()) { i ->
            Dot(Tex.glow, mixColor(spark(i), 0x9aa0b4, 0.6), width * (0.1 + rng() * 0.8), rng() * span, unit * (0.6 + rng() * 0.5),
                0.035 + rng() * 0.035, SMOKE, 0.0, 0.03 + rng() * 0.04, rng() * TAU, unit * (0.05 + rng() * 0.08))
        }
        embers = List((40 * density).roundToInt()) { i ->
            Dot(Tex.glow, mixColor(GOLD, spark(i), 0.3), rng() * width, rng() * span, unit * (0.012 + rng() * 0.016), 0.55 + rng() * 0.45,
                EMBERS + rng() * 0.1, unit * (0.05 + rng() * 0.12), 0.4 + rng() * 0.9, rng() * TAU, unit * (0.008 + rng() * 0.02))
        }
        bokeh = List((6 * density).roundToInt()) { i ->
            Dot(Tex.glow, spark(i + 2), rng() * width, rng() * span, unit * (0.08 + rng() * 0.1), 0.06 + rng() * 0.08, BOKEH,
                unit * (0.01 + rng() * 0.02), 0.1 + rng() * 0.2, rng() * TAU, unit * 0.02)
        }
    }

    private fun place(canvas: Canvas, d: Dot, x: Double, y: Double, size: Double, alpha: Double) {
        if (alpha <= 0.004 || y <= -size || y >= height + size) return
        drawer.draw(canvas, HanabiTextures.of(d.tex), x, y, size, size, 0.0, alpha, d.tint)
    }

    private val salt = ((hashString(seed).toLong() and 0xffffffffL) % 9973).toDouble()

    private fun distantAt(k: Int): DistantBurst {
        fun h(i: Int) = hash01((k * 17 + i).toDouble(), salt + 0.37)
        val at = startTime + (k + 0.1 + h(1) * 0.8) / distantRate
        val kind = DISTANT_KINDS[floor(h(2) * DISTANT_KINDS.size).toInt() % DISTANT_KINDS.size]
        val x = width * (0.06 + h(3) * 0.88)
        val y0 = span * h(4)
        val spec = BurstSpec(kind, 26 + floor(h(5) * 20).toInt(), 0.045 + h(8) * 0.045, DISTANT_DURATION * (0.75 + h(9) * 0.25),
            intArrayOf(floor(h(10) * 5).toInt(), floor(h(11) * 5).toInt(), floor(h(12) * 5).toInt()), 0.3 + h(13) * 0.4, h(14) * 0.6)
        val event = BurstEvent(x, 0.0, at, spec, "$seed:distant:$k", 1.0, 0.35 + h(6) * 0.65, (h(7) - 0.5) * 0.8)
        return DistantBurst(y0, planBurst(event, palette, unit, min(1.5, density)))
    }

    private val budget = IntArray(1)
    private var offsetY = 0.0
    private lateinit var target: Canvas
    private val distantSink = SparkSink { tex, x, y, w, h, rotation, alpha, tint ->
        if (budget[0] <= 0) return@SparkSink false
        budget[0] -= 1
        drawer.draw(target, HanabiTextures.of(tex), x, y + offsetY, w, h, rotation, min(1.0, alpha) * 0.6, tint, tex == SparkTex.flash)
        true
    }
    private val single = ArrayList<BurstPlan>(1)

    fun drawBack(canvas: Canvas, time: Double, rise: Double) {
        for (d in smoke) {
            val y = parallaxY(d.y0, rise, d.parallax, -time * unit * 0.01, height, margin)
            val x = d.x + sin(time * d.freq * TAU + d.phase) * d.sway
            place(canvas, d, x, y, d.size * (1 + 0.1 * sin(time * 0.2 + d.phase)), d.alpha)
        }
        for (d in stars) {
            val y = parallaxY(d.y0, rise, d.parallax, 0.0, height, margin)
            val twinkle = 0.55 + 0.45 * sin(time * d.freq * TAU + d.phase)
            place(canvas, d, d.x, y, d.size * (0.85 + 0.3 * twinkle), d.alpha * twinkle)
        }
        if (distantRate <= 0 || distantMax <= 0) return
        val count = max(0, floor((endTime - startTime) * distantRate).toInt())
        val first = max(0, floor((time - DISTANT_DURATION - startTime) * distantRate).toInt() - 1)
        val last = min(count - 1, floor((time - startTime) * distantRate).toInt())
        distant.keys.retainAll { it in first..last }
        target = canvas
        budget[0] = distantMax
        for (k in first..last) {
            val entry = distant.getOrPut(k) { distantAt(k) }
            if (time < entry.plan.at || time > entry.plan.end) continue
            offsetY = parallaxY(entry.y0, rise, DISTANT, 0.0, height, margin)
            single.clear()
            single += entry.plan
            drawBursts(single, time, budget[0], distantSink)
            if (budget[0] <= 0) break
        }
    }

    fun drawFront(canvas: Canvas, time: Double, rise: Double) {
        for (d in bokeh) {
            val y = parallaxY(d.y0, rise, d.parallax, -time * d.speed, height, margin)
            val x = d.x + sin(time * d.freq * TAU + d.phase) * d.sway
            place(canvas, d, x, y, d.size, d.alpha * (0.8 + 0.2 * sin(time * 0.5 + d.phase)))
        }
        for (d in embers) {
            val y = parallaxY(d.y0, rise, d.parallax, -time * d.speed, height, margin)
            val x = d.x + sin(time * d.freq * TAU + d.phase) * d.sway
            val flicker = if (hash01(floor(time * 14 + d.phase * 10), d.phase) < 0.25) 0.35 else 1.0
            val fade = 0.35 + 0.65 * clamp01(y / height)
            place(canvas, d, x, y, d.size * (0.8 + 0.4 * flicker), d.alpha * flicker * fade)
        }
    }
}
