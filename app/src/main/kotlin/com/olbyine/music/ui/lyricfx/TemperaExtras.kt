// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩的鼓点墨染与片尾海报（对应 temperaInkFlash.ts、temperaCreditsLayer.ts、temperaSceneBuilder.ts 的
// buildTemperaCreditsPoster）。
// 墨染：上游用离线鼓点分析（DrumHits，去掉踩镲、强度 ≥ 0.4、间隔 ≥ 0.2 s）；这里没有鼓点数据，
// 用宿主给的实时节拍冲击检出起拍当作鼓点。四张可平铺的墨云噪声图在后台线程生成一次，全进程共用；
// 生成好之前不画墨染。Android 13+ 用 AGSL 照搬上游的阈值 + 描边 + 斑驳；更早的系统用颜色矩阵做阈值（没有斑驳与描边）。
package com.olbyine.music.ui.lyricfx

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 墨云纹理

private const val INK_TEX_W = 512
private const val INK_TEX_H = 320
private const val INK_CELLS_X = 8
private const val INK_CELLS_Y = 5
private const val INK_TEXTURE_COUNT = 4
private const val INK_HIT_GAP = .2
private const val INK_FLASH_HOLD = .16
private const val INK_FLASH_FALL = .09
private const val INK_FLASH_ATTACK = .015
private const val INK_FLASH_ALPHA = .28
private const val INK_STAIN_ALPHA = .07
private const val INK_THRESHOLD = .68
private const val INK_STAIN_LIFT = .9
private const val INK_ONSET = .55f

/** seededRandom：32 位 LCG（与上游逐位一致）。 */
private class InkRandom(seed: Long) {
    private var state: Long = run {
        val s = (seed * 2654435761L + 12345L) and 0xffffffffL
        if (s == 0L) 1L else s
    }

    fun next(): Double {
        state = (state * 1664525L + 1013904223L) and 0xffffffffL
        return state / 4294967296.0
    }
}

private class TileNoise(seed: Long) {
    private val table = FloatArray(256 * 256).also { t -> val r = InkRandom(seed); for (i in t.indices) t[i] = r.next().toFloat() }

    private fun wrap(v: Int, p: Int) = ((v % p) + p) % p

    fun at(x: Double, y: Double, px: Int, py: Int): Double {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val xf = x - xi
        val yf = y - yi
        val u = xf * xf * (3 - 2 * xf)
        val v = yf * yf * (3 - 2 * yf)
        fun g(a: Int, b: Int) = table[(wrap(b, py) shl 8) or wrap(a, px)].toDouble()
        val a = g(xi, yi) + (g(xi + 1, yi) - g(xi, yi)) * u
        val b = g(xi, yi + 1) + (g(xi + 1, yi + 1) - g(xi, yi + 1)) * u
        return a + (b - a) * v
    }

    fun fbm(u: Double, v: Double, cx: Int, cy: Int, octaves: Int): Double {
        var sum = 0.0
        var amp = .5
        var norm = 0.0
        var scale = 1
        for (o in 0 until octaves) {
            sum += amp * at(u * cx * scale, v * cy * scale, cx * scale, cy * scale)
            norm += amp
            amp *= .5
            scale *= 2
        }
        return sum / norm
    }
}

/** 四张墨云图：R/G = 16 位密度（高 / 低字节），B = 斑驳。 */
internal object TemperaInkTextures {
    @Volatile private var ready: List<Bitmap>? = null
    @Volatile private var started = false

    fun get(): List<Bitmap>? {
        ready?.let { return it }
        if (!started) synchronized(this) {
            if (!started) {
                started = true
                val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "tempera-ink").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
                exec.execute {
                    try {
                        ready = (0 until INK_TEXTURE_COUNT).map { build(it) }
                    } catch (_: Throwable) {
                    } finally {
                        exec.shutdown()
                    }
                }
            }
        }
        return null
    }

    private fun build(index: Int): Bitmap {
        val cloud = TileNoise(101L + index * 17)
        val warp = TileNoise(907L + index * 31)
        val shade = TileNoise(4409L + index * 13)
        val n = INK_TEX_W * INK_TEX_H
        val field = FloatArray(n)
        val mottle = FloatArray(n)
        for (y in 0 until INK_TEX_H) for (x in 0 until INK_TEX_W) {
            val u = x.toDouble() / INK_TEX_W
            val v = y.toDouble() / INK_TEX_H
            val wx = warp.fbm(u, v, INK_CELLS_X, INK_CELLS_Y, 2) - .5
            val wy = warp.fbm(u + .37, v + .61, INK_CELLS_X, INK_CELLS_Y, 2) - .5
            field[y * INK_TEX_W + x] = cloud.fbm(u + wx * .04, v + wy * .06, INK_CELLS_X, INK_CELLS_Y, 5).toFloat()
            mottle[y * INK_TEX_W + x] = shade.fbm(u + .5, v + .5, INK_CELLS_X * 3, INK_CELLS_Y * 3, 3).toFloat()
        }
        val sorted = field.copyOf().also { it.sort() }
        val low = sorted[(n * .02).toInt()]
        val high = sorted[(n * .98).toInt()]
        val px = IntArray(n)
        for (i in 0 until n) {
            val q = (((field[i] - low) / (high - low)).coerceIn(0f, 1f) * 65535).roundToInt()
            val m = (255 * mottle[i].coerceIn(0f, 1f)).roundToInt()
            px[i] = (0xff shl 24) or ((q shr 8) shl 16) or ((q and 255) shl 8) or m
        }
        return Bitmap.createBitmap(px, INK_TEX_W, INK_TEX_H, Bitmap.Config.ARGB_8888)
    }
}

private const val AGSL_INK = """
uniform shader uStain;
uniform shader uFlashA;
uniform shader uFlashB;
uniform float3 uAlphas;
uniform float3 uInk;
uniform float uThreshold;
uniform float uPx;
float decode(half4 t) { return t.r * (65280.0 / 65535.0) + t.g * (255.0 / 65535.0); }
float inkFrom(half4 t, float nx, float ny) {
    float n = decode(t);
    float edge = max((abs(nx - n) + abs(ny - n)) * 0.75, 1e-5);
    float body = smoothstep(uThreshold - edge, uThreshold + edge, n);
    float rim = body * (1.0 - smoothstep(uThreshold + 0.01, uThreshold + 0.07, n));
    return clamp(body * (0.88 + 0.12 * t.b) + rim * 0.3, 0.0, 1.0);
}
half4 main(float2 p) {
    float2 dx = float2(uPx, 0.0);
    float2 dy = float2(0.0, uPx);
    float alpha = 0.0;
    float3 color = float3(0.0);
    if (uAlphas.x > 0.0) {
        half4 t = uStain.eval(p);
        alpha = inkFrom(t, decode(uStain.eval(p + dx)), decode(uStain.eval(p + dy))) * uAlphas.x;
    }
    if (uAlphas.y > 0.0) {
        half4 t = uFlashA.eval(p);
        float a = inkFrom(t, decode(uFlashA.eval(p + dx)), decode(uFlashA.eval(p + dy))) * uAlphas.y;
        color = uInk * a + color * (1.0 - a);
        alpha = a + alpha * (1.0 - a);
    }
    if (uAlphas.z > 0.0) {
        half4 t = uFlashB.eval(p);
        float a = inkFrom(t, decode(uFlashB.eval(p + dx)), decode(uFlashB.eval(p + dy))) * uAlphas.z;
        color = uInk * a + color * (1.0 - a);
        alpha = a + alpha * (1.0 - a);
    }
    return half4(color, alpha);
}
"""

internal fun inkFlashEnvelope(age: Double): Double = when {
    age < 0 -> 0.0
    age < INK_FLASH_ATTACK -> age / INK_FLASH_ATTACK
    age < INK_FLASH_ATTACK + INK_FLASH_HOLD -> 1.0
    else -> exp(-(age - INK_FLASH_ATTACK - INK_FLASH_HOLD) / INK_FLASH_FALL)
}

/** 墨染层：一层缓缓上漂的墨渍 + 最近两次鼓点的墨云闪现。坐标为逻辑像素（画布已按 density 缩放）。 */
internal class TemperaInkFlash(private val density: Float) {
    private val hits = ArrayList<Double>()
    private var lastRaw = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    /** 每层各一组 BitmapShader（同一张纹理在不同层要不同矩阵）。 */
    private var layerShaders: Array<Array<BitmapShader>>? = null
    private val matrices = Array(3) { Matrix() }
    private val texOf = IntArray(3)
    private val alphas = DoubleArray(3)
    private var runtime: Any? = null
    private val tmp = Matrix()
    private val fallbackFilters = arrayOfNulls<ColorMatrixColorFilter>(3)
    private var fallbackInk = 0

    /** 每帧喂节拍冲击（歌词时间）；倒带时清掉之后的鼓点。 */
    fun feed(time: Double, beat: Float, paused: Boolean) {
        while (hits.isNotEmpty() && hits.last() > time + .05) hits.removeAt(hits.size - 1)
        val raw = if (paused) 0f else beat
        if (raw > INK_ONSET && lastRaw <= INK_ONSET && (hits.isEmpty() || time - hits.last() >= INK_HIT_GAP)) {
            hits += time
            if (hits.size > 4) hits.removeAt(0)
        }
        lastRaw = raw
    }

    private fun place(layer: Int, tex: Int, rotation: Double, sx: Double, sy: Double, ox: Double, oy: Double) {
        val c = cos(rotation); val s = sin(rotation)
        // 屏幕 → 纹素：t = (R·p + o) / scale；BitmapShader 要的是它的逆。
        tmp.setValues(floatArrayOf(
            (c / sx).toFloat(), (s / sx).toFloat(), (ox / sx).toFloat(),
            (-s / sy).toFloat(), (c / sy).toFloat(), (oy / sy).toFloat(),
            0f, 0f, 1f,
        ))
        tmp.invert(matrices[layer])
        texOf[layer] = tex
    }

    private fun shaderFor(layer: Int): BitmapShader {
        val bs = layerShaders!![layer][texOf[layer]]
        bs.setLocalMatrix(matrices[layer])
        return bs
    }

    fun draw(c: Canvas, time: Double, width: Double, height: Double, strength: Double, paragraphIndex: Int, inkColor: Int) {
        if (strength <= 0) return
        val tex = TemperaInkTextures.get() ?: return
        if (layerShaders == null) layerShaders = Array(3) { Array(tex.size) { BitmapShader(tex[it], Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) } }
        val unit = min(width, height)
        val cover = hypot(width, height) / INK_TEX_H
        var lift = 0.0
        alphas[1] = 0.0; alphas[2] = 0.0
        val last = hits.indexOfLast { it <= time }
        for (slot in 0 until 2) {
            val layer = 2 - slot
            val pos = last - slot
            val hitTime = if (pos >= 0) hits[pos] else Double.NEGATIVE_INFINITY
            val env = inkFlashEnvelope(time - hitTime)
            if (env < .01) { alphas[layer] = 0.0; continue }
            lift = max(lift, env)
            val r = InkRandom((hitTime * 100).roundToLong())
            val t = floor(r.next() * tex.size).toInt().coerceIn(0, tex.size - 1)
            val rotation = (r.next() - .5) * .7
            val scale = cover * (1 + r.next() * .15)
            val mirror = if (r.next() < .5) -1.0 else 1.0
            place(layer, t, rotation, scale * mirror, scale, r.next() * INK_TEX_W * scale, r.next() * INK_TEX_H * scale)
            alphas[layer] = (env * INK_FLASH_ALPHA * strength).coerceIn(0.0, 1.0)
        }
        val sr = InkRandom(max(0, paragraphIndex) * 7L + 3)
        val st = floor(sr.next() * tex.size).toInt().coerceIn(0, tex.size - 1)
        place(0, st, 0.0, cover, cover, sr.next() * width, sr.next() * height - time * unit * .006)
        alphas[0] = INK_STAIN_ALPHA * min(1.0, strength) * (1 - INK_STAIN_LIFT * lift)
        if (max(alphas[0], max(alphas[1], alphas[2])) < .003) return
        if (Build.VERSION.SDK_INT >= 33 && c.isHardwareAccelerated) drawAgsl(c, width, height, inkColor)
        else drawFallback(c, width, height, inkColor)
    }

    private fun drawAgsl(c: Canvas, width: Double, height: Double, ink: Int) {
        if (Build.VERSION.SDK_INT < 33) return
        val rs = (runtime as? RuntimeShader) ?: ShaderPrograms.create(AGSL_INK).also { runtime = it }
        rs.setInputShader("uStain", shaderFor(0))
        rs.setInputShader("uFlashA", shaderFor(1))
        rs.setInputShader("uFlashB", shaderFor(2))
        rs.setFloatUniform("uAlphas", alphas[0].toFloat(), alphas[1].toFloat(), alphas[2].toFloat())
        rs.setFloatUniform("uInk", ((ink shr 16) and 255) / 255f, ((ink shr 8) and 255) / 255f, (ink and 255) / 255f)
        rs.setFloatUniform("uThreshold", INK_THRESHOLD.toFloat())
        rs.setFloatUniform("uPx", 1f / density)
        paint.reset()
        paint.shader = rs
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    /** 颜色矩阵阈值：alpha = 斜率 ×（密度高字节 − 阈值），RGB = 墨色（墨渍层为黑）。没有斑驳与描边。 */
    private fun drawFallback(c: Canvas, width: Double, height: Double, ink: Int) {
        if (fallbackFilters[0] == null || fallbackInk != ink) {
            fallbackInk = ink
            val k = 1f / (2 * .006f)
            val off = 127.5f - 255f * INK_THRESHOLD.toFloat() * k
            for (layer in 0 until 3) {
                val col = if (layer == 0) 0 else ink
                val r = ((col shr 16) and 255).toFloat(); val g = ((col shr 8) and 255).toFloat(); val b = (col and 255).toFloat()
                fallbackFilters[layer] = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                    0f, 0f, 0f, 0f, r,
                    0f, 0f, 0f, 0f, g,
                    0f, 0f, 0f, 0f, b,
                    k, 0f, 0f, 0f, off,
                )))
            }
        }
        for (layer in 0 until 3) {
            val a = alphas[layer]
            if (a < .003) continue
            paint.reset()
            paint.isFilterBitmap = true
            paint.shader = shaderFor(layer)
            paint.colorFilter = fallbackFilters[layer]
            paint.alpha = (a.coerceIn(0.0, 1.0) * 255).roundToInt()
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        paint.reset()
    }
}

// ---------------------------------------------------------------------------------------------
// 片尾海报

internal class TCreditsFrame(val active: Boolean, val lyricAlpha: Double, val posterAlpha: Double, val posterOffsetY: Double, val posterScale: Double)

internal fun temperaCreditsFrame(time: Double, finalEnd: Double): TCreditsFrame {
    val poster = easeTInOut((time - finalEnd - .9) / 1.1)
    return TCreditsFrame(
        time > finalEnd + .35,
        1 - easeTInOut((time - finalEnd - .1) / .9),
        poster, (1 - poster) * .06, .96 + poster * .04,
    )
}

private class TCreditsItem(
    val node: TNode, val baseX: Double, val baseY: Double, val baseAlpha: Double,
    val enterDX: Double, val enterDY: Double, val delay: Double, val driftX: Double, val driftY: Double, val grow: Double,
)

/** buildTemperaCreditsPoster：铺满的底色、三块大圆、交叉线、角标与居中的曲名（原点在画面中心）。 */
internal class TemperaCreditsPoster(
    palette: TPalette,
    song: FxSong,
    theme: FxTheme,
    private val width: Double,
    private val height: Double,
    fontScale: Float,
    showDecor: Boolean,
) {
    private val title = song.title?.trim().orEmpty()
    private val artist = song.artist?.trim().orEmpty()
    private val album = song.album?.trim().orEmpty()
    val hasContent = title.isNotEmpty() || artist.isNotEmpty() || album.isNotEmpty()
    private val items = ArrayList<TCreditsItem>()
    private val root = TNode()
    /** 曲名行：布局、中心 y、透明度。 */
    val titleLines = ArrayList<Triple<StaticLayout, Double, Double>>()
    var titleAlpha = 0.0
        private set
    var titleOffsetY = 0.0
        private set
    private val titleItemDelay = .78
    private val titleEnterDY: Double

    init {
        val seed = tHash("${song.title ?: ""}|${song.artist ?: ""}")
        val diagonal = hypot(width, height)
        val bleed = diagonal * .25
        val hw = width / 2
        val hh = height / 2
        val flip = if (tHash01(seed, 1, 229) > .5) 1.0 else -1.0
        val gradient = palette.gradient?.takeIf { it.size > 1 }?.let { TGradient(it, tHash01(seed, 3, 197) * PI * 2) }
        fun add(node: TNode, alpha: Double = 1.0, enterDX: Double = 0.0, enterDY: Double = 0.0, delay: Double = 0.0, driftX: Double = 0.0, driftY: Double = 0.0, grow: Double = 0.0) {
            items += TCreditsItem(node, node.x, node.y, alpha, enterDX, enterDY, delay, driftX, driftY, grow)
            root.add(node)
        }
        root.add(drawPolygonFill(rectPolygon(-hw - bleed, -hh - bleed, width + bleed * 2, height + bleed * 2), palette.tone1, 1.0, gradient))
        val tones = intArrayOf(palette.tone2, palette.tone3, palette.tone4)
        val baseAngle = tHash01(seed, 4, 241) * PI * 2
        val hatchIndex = floor(tHash01(seed, 5, 251) * 3).toInt() % 3
        for (index in 0 until 3) {
            val angle = baseAngle + index * PI * 2 / 3 + (tHash01(seed, index, 257) - .5) * .7
            val distance = diagonal * (.58 + tHash01(seed, index, 263) * .14)
            val radius = distance + diagonal * (.06 + tHash01(seed, index, 269) * .1)
            val polygon = circlePolygon(0.0, 0.0, radius, 72)
            val cx = cos(angle) * distance
            val cy = sin(angle) * distance
            val delay = .08 + index * .16
            fun place(node: TNode, d: Double) {
                node.setPos(cx, cy)
                add(node, enterDX = cos(angle) * diagonal * .16, enterDY = sin(angle) * diagonal * .16, delay = d,
                    driftX = -cos(angle) * diagonal * .024, driftY = -sin(angle) * diagonal * .024)
            }
            place(drawPolygonFill(polygon, tones[index], 1.0, gradient), delay)
            if (index == hatchIndex) place(drawHatchFill(polygon, buildHatchSpec(seed, 271), palette.paper, .28), delay + .06)
            place(drawPolygonOutline(polygon, palette.ink, 2.4, .8), delay + .04)
        }
        val lines = buildCrossingLines(seed, 31, width, height, 2).map { TSeg(it.x1 - hw, it.y1 - hh, it.x2 - hw, it.y2 - hh) }
        add(drawLines(lines, palette.tone4, 1.3, .6), delay = .5, enterDX = width * .2)
        if (showDecor) {
            val cornerX = hw * .66 * flip
            val cornerY = hh * .62
            add(drawCrossMarks(buildCrossRow(seed, 71, cornerX - width * .1, cornerY, 5, width * .05, 8.0), palette.tone4, 2.0, .8), delay = .62, enterDX = -width * .06)
            val box = rectPolygon(-cornerX - 19, -cornerY - 19, 38.0, 38.0)
            add(drawHatchFill(box, buildHatchSpec(seed, 67), palette.tone4, .7), delay = .68, grow = .06)
            add(drawPolygonOutline(box, palette.tone4, 1.2, .6), delay = .72)
        }
        val wrap = min(width * .72, diagonal * .52)
        val subtitle = listOf(artist, album).filter { it.isNotEmpty() }.joinToString(" - ")
        val titleSize = max(26.0, min(width, height) * .085 * fontScale)
        fun line(text: String, size: Double, offsetY: Double, alpha: Double): StaticLayout {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = FxFonts.typeface(theme.fontStyle, theme.fontWeight)
                textSize = size.toFloat()
                color = palette.ink or 0xff000000.toInt()
            }
            val l = StaticLayout.Builder.obtain(text, 0, text.length, tp, max(1, wrap.toInt()))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build()
            titleLines += Triple(l, offsetY, alpha)
            return l
        }
        val t = line(title.ifEmpty { "♪" }, titleSize, if (subtitle.isNotEmpty()) -titleSize * .35 else 0.0, 1.0)
        if (subtitle.isNotEmpty()) line(subtitle, max(14.0, titleSize * .34), t.height / 2.0 + titleSize * .22, .75)
        titleEnterDY = diagonal * .03
        update(0.0)
    }

    fun update(elapsed: Double) {
        val creep = 1 - exp(-max(0.0, elapsed) / 7)
        for (it in items) {
            val enter = easeTEnter((elapsed - it.delay) / 1.1)
            it.node.alpha = it.baseAlpha * enter
            it.node.visible = enter > .001
            it.node.x = it.baseX + it.enterDX * (1 - enter) + it.driftX * creep
            it.node.y = it.baseY + it.enterDY * (1 - enter) + it.driftY * creep
            if (it.grow != 0.0) { it.node.scaleX = 1 + it.grow * creep; it.node.scaleY = it.node.scaleX }
        }
        val enter = easeTEnter((elapsed - titleItemDelay) / 1.1)
        titleAlpha = enter
        titleOffsetY = titleEnterDY * (1 - enter)
    }

    /** 画图形部分（原点已在画面中心）。 */
    fun drawShapes(c: Canvas, paint: Paint) = root.draw(c, paint, 1.0)

    /** 曲名（原点在画面中心）；color 非空时全用该色（做蒙版）。 */
    fun drawTitle(c: Canvas, color: Int?) {
        if (titleAlpha <= .001) return
        for ((l, y, a) in titleLines) {
            val s = c.save()
            c.translate((-l.width / 2.0).toFloat(), (titleOffsetY + y - l.height / 2.0).toFloat())
            val p = l.paint
            val old = p.color
            if (color != null) p.color = color
            p.alpha = (255 * a * titleAlpha).roundToInt().coerceIn(0, 255)
            l.draw(c)
            p.color = old
            c.restoreToCount(s)
        }
    }

    /** 曲名的包围盒（原点在画面中心）。 */
    fun titleBounds(out: android.graphics.RectF) {
        var top = Double.MAX_VALUE; var bottom = -Double.MAX_VALUE; var half = 0.0
        for ((l, y, _) in titleLines) {
            top = min(top, titleOffsetY + y - l.height / 2.0)
            bottom = max(bottom, titleOffsetY + y + l.height / 2.0)
            half = max(half, l.width / 2.0)
        }
        out.set((-half - 4).toFloat(), (top - 4).toFloat(), (half + 4).toFloat(), (bottom + 4).toFloat())
    }
}
