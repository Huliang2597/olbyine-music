package com.olbyine.music.ui

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import android.graphics.Canvas as ACanvas
import android.graphics.Paint as APaint
import android.graphics.Path as APath

/*
 * 二次元主题：背景插画全部用代码画（天空、云、樱花、银河、城市、海和电线杆），不含任何外部图片，
 * 没有版权问题。静态部分画一次缓存成位图，会动的东西（花瓣、星光、流星、萤火、海面反光）每帧单独画。
 */
internal object AnimeThemes {
    class Option(val id: String, val label: String, val subtitle: String, val seed: Color)

    val options = listOf(
        Option("sakura", "樱时", "晴空、积云与飘落的樱花", Color(0xFFEC7FA3)),
        Option("starry", "星夜", "银河、流星与城市灯火", Color(0xFF7A72E6)),
        Option("summer", "夏空", "积雨云、海平线与电线杆", Color(0xFF2E9FD8)),
    )

    fun seed(id: String?): Color? = options.firstOrNull { it.id == id }?.seed
    fun valid(id: String?): Boolean = options.any { it.id == id }
}

@Composable
internal fun AnimeBackdrop(
    theme: String,
    dark: Boolean,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    scrim: Color? = null,
) {
    val reduce = LocalReduceMotion.current
    val density = LocalDensity.current.density
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.coerceAtLeast(1)
        val h = constraints.maxHeight.coerceAtLeast(1)
        // 静态层按 0.75 倍分辨率画，背景本来就是柔的，省一半内存
        // 缩略图只要很低的分辨率；场景放后台线程画，并按尺寸缓存，同一场景的多张卡片共用一张图
        val static = LocalStaticDesign.current
        val scale = when { static -> .28f; w * h > 400_000 -> .75f; else -> 1f }
        val bw = (w * scale).roundToInt().coerceAtLeast(1)
        val bh = (h * scale).roundToInt().coerceAtLeast(1)
        val key = "$theme|$dark|$bw|$bh"
        // 尺寸变了（转屏、分屏）必须按新尺寸重画：produceState 的值不会随 key 清空，
        // 之前这里沿用了竖屏那张图，横屏时只铺到屏幕左边一截
        val still by androidx.compose.runtime.produceState(SceneCache.get(key), key) {
            val cached = SceneCache.get(key)
            value = cached ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                buildScene(theme, dark, bw, bh, density * scale).asImageBitmap().also { SceneCache.put(key, it) }
            }
        }
        val particles = remember(theme, dark, w, h) { AnimeParticles(theme, dark, w.toFloat(), h.toFloat(), density) }
        // 用逐帧时钟驱动：不受系统“动画时长缩放”影响，关了系统动画也照样会动
        val moving = animated && !static && !LocalMotionPaused.current
        val clock = remember { androidx.compose.runtime.mutableFloatStateOf(12f) }
        if (moving) {
            androidx.compose.runtime.LaunchedEffect(Unit) {
                // 从上次停下的时刻接着走，被盖住再露出来时画面不会跳
                val start = System.nanoTime() - ((clock.floatValue - 12f) * 1e9f).toLong()
                while (true) androidx.compose.runtime.withFrameNanos { clock.floatValue = 12f + (it - start) / 1e9f }
            }
        }
        val image = still
        Canvas(Modifier.fillMaxSize()) {
            if (image == null) return@Canvas
            val still = image
            val t = clock.floatValue
            // 镜头缓慢推拉平移，像动画里的长镜头
            val zoom = 1.06f + .025f * sin(t * .05f)
            val panX = (w * (zoom - 1f)) * (.5f + .45f * sin(t * .031f))
            val panY = (h * (zoom - 1f)) * (.5f + .4f * cos(t * .027f))
            drawImage(
                still, srcSize = IntSize(still.width, still.height),
                dstOffset = IntOffset(-panX.roundToInt(), -panY.roundToInt()),
                dstSize = IntSize((w * zoom).roundToInt(), (h * zoom).roundToInt()), filterQuality = FilterQuality.Medium,
            )
            particles.draw(this, t)
            if (scrim != null) {
                drawRect(scrim.copy(alpha = if (dark) .36f else .28f))
                // 顶部再压一点，标题和搜索框在插画上也看得清
                drawRect(Brush.verticalGradient(0f to scrim.copy(alpha = .45f), 1f to Color.Transparent, endY = 180f * density), size = size.copy(height = 180f * density))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 静态层

private object SceneCache {
    private val map = object : LinkedHashMap<String, androidx.compose.ui.graphics.ImageBitmap>(8, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, androidx.compose.ui.graphics.ImageBitmap>?) = size > 6
    }
    @Synchronized fun get(key: String) = map[key]
    @Synchronized fun put(key: String, value: androidx.compose.ui.graphics.ImageBitmap) { map[key] = value }
}

private fun argb(a: Float, rgb: Long): Int = ((a.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or (rgb.toInt() and 0xFFFFFF)
private fun opaque(rgb: Long): Int = argb(1f, rgb)

private fun buildScene(theme: String, dark: Boolean, w: Int, h: Int, d: Float): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = ACanvas(bmp)
    val rnd = java.util.Random(20261209L + theme.hashCode())
    when (theme) {
        "starry" -> starryScene(cv, w.toFloat(), h.toFloat(), d, dark, rnd)
        "summer" -> summerScene(cv, w.toFloat(), h.toFloat(), d, dark, rnd)
        else -> sakuraScene(cv, w.toFloat(), h.toFloat(), d, dark, rnd)
    }
    return bmp
}

private fun sky(cv: ACanvas, w: Float, h: Float, colors: IntArray, stops: FloatArray) {
    val p = APaint(APaint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, h, colors, stops, Shader.TileMode.CLAMP)
    cv.drawRect(0f, 0f, w, h, p)
}

private fun glow(cv: ACanvas, x: Float, y: Float, r: Float, color: Int) {
    if (r <= 0f) return
    val p = APaint(APaint.ANTI_ALIAS_FLAG)
    p.shader = RadialGradient(x, y, r, intArrayOf(color, color and 0xFFFFFF), null, Shader.TileMode.CLAMP)
    cv.drawCircle(x, y, r, p)
}

private class Puff(val x: Float, val y: Float, val r: Float)

/** 一朵积云：一串圆合成轮廓，竖向渐变打底，每个鼓包左上方加高光，底部压平。 */
private fun cloud(cv: ACanvas, puffs: List<Puff>, baseY: Float, lit: Int, shade: Int, highlight: Int) {
    if (puffs.isEmpty()) return
    val path = APath()
    puffs.forEach { path.addCircle(it.x, it.y, it.r, APath.Direction.CW) }
    val top = puffs.minOf { it.y - it.r }
    val left = puffs.minOf { it.x - it.r }
    val right = puffs.maxOf { it.x + it.r }
    cv.save()
    cv.clipRect(left - 2f, top - 2f, right + 2f, baseY)
    cv.clipPath(path)
    val p = APaint(APaint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, top, 0f, baseY, lit, shade, Shader.TileMode.CLAMP)
    cv.drawRect(left, top, right, baseY, p)
    puffs.forEach { glow(cv, it.x - it.r * .28f, it.y - it.r * .38f, it.r * .95f, highlight) }
    cv.restore()
}

private fun cumulus(rnd: java.util.Random, cx: Float, baseY: Float, width: Float, height: Float): List<Puff> {
    val out = ArrayList<Puff>()
    val n = 9
    for (i in 0 until n) {
        val u = i / (n - 1f)
        val bell = sin(u * PI).toFloat()
        val r = height * (.32f + .42f * bell) * (.85f + rnd.nextFloat() * .3f)
        out += Puff(cx - width / 2 + width * u, baseY - r * .55f - height * .25f * bell, r)
    }
    return out
}

/** 积雨云：一层层往上收窄的鼓包，顶上最高。 */
private fun tower(rnd: java.util.Random, cx: Float, baseY: Float, width: Float, height: Float): List<Puff> {
    val out = ArrayList<Puff>()
    val rows = 6
    for (row in 0 until rows) {
        val k = row / (rows - 1f)
        val rowW = width * (1f - k * .62f)
        val y = baseY - height * k * .82f
        val count = (7 - row).coerceAtLeast(2)
        for (i in 0 until count) {
            val u = if (count == 1) .5f else i / (count - 1f)
            val r = height * (.16f + .06f * (1 - k)) * (.8f + rnd.nextFloat() * .4f)
            out += Puff(cx - rowW / 2 + rowW * u + (rnd.nextFloat() - .5f) * r * .4f, y - r * .3f, r)
        }
    }
    return out
}

private fun sakuraScene(cv: ACanvas, w: Float, h: Float, d: Float, dark: Boolean, rnd: java.util.Random) {
    if (dark) {
        sky(cv, w, h, intArrayOf(opaque(0x161A45), opaque(0x3A3474), opaque(0x7A5A9C), opaque(0xE79AB6)), floatArrayOf(0f, .45f, .75f, 1f))
        val mx = w * .78f; val my = h * .16f
        glow(cv, mx, my, 120f * d, argb(.35f, 0xFFE6F0))
        val moon = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = argb(.95f, 0xFFF4E8) }
        cv.drawCircle(mx, my, 22f * d, moon)
        val star = APaint(APaint.ANTI_ALIAS_FLAG)
        repeat(90) {
            star.color = argb(.25f + rnd.nextFloat() * .55f, 0xFFFFFF)
            cv.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h * .55f, (.4f + rnd.nextFloat() * .9f) * d, star)
        }
    } else {
        sky(cv, w, h, intArrayOf(opaque(0x6FBFF0), opaque(0xA9DBF6), opaque(0xDDF0FA), opaque(0xFDE3EC)), floatArrayOf(0f, .4f, .7f, 1f))
        glow(cv, w * .82f, h * .08f, 220f * d, argb(.75f, 0xFFFFFF))
    }
    // 积云
    val lit = if (dark) argb(.55f, 0xD9C6E6) else argb(.97f, 0xFFFFFF)
    val shade = if (dark) argb(.5f, 0x6A5A92) else argb(.95f, 0xC9D9EE)
    val hl = if (dark) argb(.28f, 0xFFE1EE) else argb(.75f, 0xFFFFFF)
    cloud(cv, cumulus(rnd, w * .72f, h * .62f, w * .62f, 70f * d), h * .62f, lit, shade, hl)
    cloud(cv, cumulus(rnd, w * .2f, h * .7f, w * .5f, 52f * d), h * .7f, lit, shade, hl)
    // 远处一排樱花树
    val far = APaint(APaint.ANTI_ALIAS_FLAG)
    val line = h * .86f
    var x = -20f * d
    while (x < w + 20f * d) {
        val r = (18f + rnd.nextFloat() * 22f) * d
        far.color = if (dark) argb(.55f, 0xB06A93) else argb(.75f, 0xF6B8CD)
        cv.drawCircle(x, line - r * .3f, r, far)
        far.color = if (dark) argb(.4f, 0xD992B3) else argb(.7f, 0xFFD9E5)
        cv.drawCircle(x - r * .25f, line - r * .55f, r * .6f, far)
        x += r * 1.1f
    }
    val ground = APaint(APaint.ANTI_ALIAS_FLAG)
    ground.shader = LinearGradient(0f, line - 10f * d, 0f, h, intArrayOf(if (dark) argb(.9f, 0x5E3F72) else argb(.95f, 0xFBD3E0), if (dark) opaque(0x2B2046) else opaque(0xFFF0F5)), null, Shader.TileMode.CLAMP)
    cv.drawRect(0f, line - 4f * d, w, h, ground)
    // 左上角的樱花枝
    val bark = APaint(APaint.ANTI_ALIAS_FLAG).apply {
        style = APaint.Style.STROKE; strokeCap = APaint.Cap.ROUND
        color = if (dark) argb(.95f, 0x1E1430) else argb(.9f, 0x5C3A47)
    }
    val tips = ArrayList<Pair<Float, Float>>()
    branch(cv, bark, rnd, -10f * d, h * .02f, .38f, min(w, h) * .55f, 9f * d, 4, tips)
    branch(cv, bark, rnd, w + 10f * d, -6f * d, PI.toFloat() - .62f, min(w, h) * .32f, 6f * d, 3, tips)
    val petals = if (dark) longArrayOf(0xC97A9E, 0xE8A3C1, 0xF5C6D8) else longArrayOf(0xF7A6C0, 0xFFC5D7, 0xFFE4ED)
    tips.forEach { (tx, ty) ->
        repeat(9 + rnd.nextInt(7)) {
            val fx = tx + (rnd.nextFloat() - .5f) * 46f * d
            val fy = ty + (rnd.nextFloat() - .5f) * 34f * d
            flower(cv, fx, fy, (4.5f + rnd.nextFloat() * 4f) * d, argb(if (dark) .85f else .95f, petals[rnd.nextInt(petals.size)]), dark)
        }
    }
}

private fun branch(cv: ACanvas, paint: APaint, rnd: java.util.Random, x: Float, y: Float, angle: Float, len: Float, width: Float, depth: Int, tips: MutableList<Pair<Float, Float>>) {
    val ex = x + cos(angle) * len
    val ey = y + sin(angle) * len
    val bend = (rnd.nextFloat() - .5f) * len * .35f
    val path = APath().apply {
        moveTo(x, y)
        quadTo((x + ex) / 2 - sin(angle) * bend, (y + ey) / 2 + cos(angle) * bend, ex, ey)
    }
    paint.strokeWidth = width
    cv.drawPath(path, paint)
    if (depth <= 0 || width < 1.2f) { tips += ex to ey; return }
    val kids = 2 + rnd.nextInt(2)
    for (i in 0 until kids) {
        val t = .45f + rnd.nextFloat() * .55f
        val sx = x + (ex - x) * t
        val sy = y + (ey - y) * t
        val a = angle + (rnd.nextFloat() - .5f) * 1.3f + (if (i % 2 == 0) .35f else -.25f)
        branch(cv, paint, rnd, sx, sy, a, len * (.42f + rnd.nextFloat() * .2f), width * .62f, depth - 1, tips)
    }
    tips += ex to ey
}

private fun flower(cv: ACanvas, x: Float, y: Float, r: Float, color: Int, dark: Boolean) {
    val p = APaint(APaint.ANTI_ALIAS_FLAG).apply { this.color = color }
    for (k in 0 until 5) {
        val a = k * 2 * PI.toFloat() / 5
        cv.drawCircle(x + cos(a) * r * .55f, y + sin(a) * r * .55f, r * .52f, p)
    }
    p.color = if (dark) argb(.9f, 0xF2D27A) else argb(.95f, 0xE8667F)
    cv.drawCircle(x, y, r * .2f, p)
}

private fun starryScene(cv: ACanvas, w: Float, h: Float, d: Float, dark: Boolean, rnd: java.util.Random) {
    if (dark) {
        sky(cv, w, h, intArrayOf(opaque(0x050822), opaque(0x15124A), opaque(0x37286C), opaque(0x7A4E92)), floatArrayOf(0f, .45f, .78f, 1f))
    } else {
        sky(cv, w, h, intArrayOf(opaque(0x2F4590), opaque(0x7C79C4), opaque(0xC9A8D8), opaque(0xF8C9BC)), floatArrayOf(0f, .45f, .75f, 1f))
    }
    // 银河：沿对角线的一条星带，几团星云打底
    val ax = -w * .1f; val ay = h * .78f; val bx = w * 1.1f; val by = h * .05f
    val len = sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay))
    val nx = -(by - ay) / len; val ny = (bx - ax) / len
    val nebula = longArrayOf(0x8E6BD8, 0xE58BC1, 0x5C8FE6, 0xB58CF0)
    repeat(16) {
        val t = rnd.nextFloat()
        val off = rnd.nextGaussian().toFloat() * 30f * d
        glow(cv, ax + (bx - ax) * t + nx * off, ay + (by - ay) * t + ny * off, (50f + rnd.nextFloat() * 80f) * d, argb(if (dark) .16f else .12f, nebula[rnd.nextInt(nebula.size)]))
    }
    val star = APaint(APaint.ANTI_ALIAS_FLAG)
    repeat(if (dark) 900 else 380) {
        val t = rnd.nextFloat()
        val off = rnd.nextGaussian().toFloat() * 44f * d
        star.color = argb((.2f + rnd.nextFloat() * .6f) * (if (dark) 1f else .7f), 0xFFFFFF)
        cv.drawCircle(ax + (bx - ax) * t + nx * off, ay + (by - ay) * t + ny * off, (.35f + rnd.nextFloat() * .7f) * d, star)
    }
    repeat(if (dark) 160 else 60) {
        star.color = argb((.3f + rnd.nextFloat() * .6f) * (if (dark) 1f else .7f), 0xFFFFFF)
        cv.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h * .8f, (.4f + rnd.nextFloat()) * d, star)
    }
    // 地平线的光
    glow(cv, w * .5f, h * 1.02f, w * .9f, if (dark) argb(.35f, 0xC07AB8) else argb(.45f, 0xFFD2B8))
    // 城市剪影和亮着的窗户
    val city = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = if (dark) opaque(0x0A0D24) else opaque(0x35396A) }
    val win = APaint(APaint.ANTI_ALIAS_FLAG)
    val base = h * .9f
    var x = 0f
    while (x < w) {
        val bw = (16f + rnd.nextFloat() * 40f) * d
        val bh = h * (.05f + rnd.nextFloat() * .13f)
        cv.drawRect(x, base - bh, x + bw + 1f, h, city)
        if (rnd.nextFloat() < .25f) cv.drawRect(x + bw * .45f, base - bh - 14f * d, x + bw * .45f + 1.5f * d, base - bh, city)
        var wy = base - bh + 5f * d
        while (wy < h - 3f * d) {
            var wx = x + 3f * d
            while (wx < x + bw - 4f * d) {
                if (rnd.nextFloat() < .2f) {
                    win.color = argb(.55f + rnd.nextFloat() * .4f, if (rnd.nextFloat() < .8f) 0xFFD88A else 0xA8D8FF)
                    cv.drawRect(wx, wy, wx + 1.6f * d, wy + 2.2f * d, win)
                }
                wx += 4.2f * d
            }
            wy += 5f * d
        }
        x += bw
    }
    cv.drawRect(0f, base, w, h, city)
}

private fun summerScene(cv: ACanvas, w: Float, h: Float, d: Float, dark: Boolean, rnd: java.util.Random) {
    val horizon = h * .74f
    if (dark) {
        sky(cv, w, h, intArrayOf(opaque(0x08142F), opaque(0x1A3264), opaque(0x3F639E), opaque(0x6C8CC0)), floatArrayOf(0f, .4f, .68f, .74f))
        val star = APaint(APaint.ANTI_ALIAS_FLAG)
        repeat(140) {
            star.color = argb(.25f + rnd.nextFloat() * .6f, 0xFFFFFF)
            cv.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * horizon * .7f, (.4f + rnd.nextFloat() * .8f) * d, star)
        }
        glow(cv, w * .22f, h * .2f, 110f * d, argb(.35f, 0xE8F0FF))
        cv.drawCircle(w * .22f, h * .2f, 18f * d, APaint(APaint.ANTI_ALIAS_FLAG).apply { color = argb(.95f, 0xF6F8FF) })
    } else {
        sky(cv, w, h, intArrayOf(opaque(0x1B86DC), opaque(0x5DB8F0), opaque(0xBFE6FA), opaque(0xEAF7FD)), floatArrayOf(0f, .42f, .68f, .74f))
        glow(cv, w * .2f, h * .06f, 200f * d, argb(.7f, 0xFFFFFF))
    }
    val lit = if (dark) argb(.6f, 0xA9BCE0) else argb(.98f, 0xFFFFFF)
    val shade = if (dark) argb(.6f, 0x2E4677) else argb(.98f, 0xB9D3EC)
    val hl = if (dark) argb(.3f, 0xDDE8FF) else argb(.8f, 0xFFFFFF)
    cloud(cv, tower(rnd, w * .64f, horizon + 4f * d, w * .8f, h * .42f), horizon + 4f * d, lit, shade, hl)
    cloud(cv, cumulus(rnd, w * .12f, horizon + 2f * d, w * .42f, 44f * d), horizon + 2f * d, lit, shade, hl)
    // 海
    val sea = APaint(APaint.ANTI_ALIAS_FLAG)
    sea.shader = LinearGradient(0f, horizon, 0f, h,
        if (dark) intArrayOf(opaque(0x1C3766), opaque(0x0B1934)) else intArrayOf(opaque(0x3AA6DA), opaque(0x1C6FB3)), null, Shader.TileMode.CLAMP)
    cv.drawRect(0f, horizon, w, h, sea)
    val line = APaint(APaint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.2f * d; strokeCap = APaint.Cap.ROUND }
    repeat(160) {
        val yy = horizon + (h - horizon) * rnd.nextFloat().let { it * it }
        val xx = rnd.nextFloat() * w
        val l = (6f + rnd.nextFloat() * 22f) * d * (1f + (yy - horizon) / (h - horizon))
        line.color = argb(.12f + rnd.nextFloat() * .25f, if (dark) 0xBFD3FF else 0xFFFFFF)
        cv.drawLine(xx, yy, xx + l, yy, line)
    }
    if (dark) {
        repeat(40) {
            val yy = horizon + 4f * d + rnd.nextFloat() * (h - horizon) * .8f
            val half = (4f + rnd.nextFloat() * 16f) * d
            line.color = argb(.25f + rnd.nextFloat() * .4f, 0xF0F4FF)
            cv.drawLine(w * .22f - half, yy, w * .22f + half, yy, line)
        }
    }
    // 电线杆和电线
    val pole = APaint(APaint.ANTI_ALIAS_FLAG).apply { color = if (dark) opaque(0x03060F) else opaque(0x26364D); strokeCap = APaint.Cap.ROUND }
    val px = w * .1f; val top = h * .2f
    cv.drawRect(px - 4f * d, top, px + 4f * d, h, pole)
    pole.strokeWidth = 3f * d
    cv.drawLine(px - 30f * d, top + 16f * d, px + 30f * d, top + 16f * d, pole)
    cv.drawLine(px - 22f * d, top + 34f * d, px + 22f * d, top + 34f * d, pole)
    val far = w * .84f; val farTop = horizon - h * .14f
    cv.drawRect(far - 1.6f * d, farTop, far + 1.6f * d, horizon + 30f * d, pole)
    cv.drawLine(far - 10f * d, farTop + 6f * d, far + 10f * d, farTop + 6f * d, pole.apply { strokeWidth = 1.4f * d })
    val wire = APaint(APaint.ANTI_ALIAS_FLAG).apply { style = APaint.Style.STROKE; color = pole.color; strokeWidth = 1.3f * d }
    listOf(-26f, -10f, 10f, 26f).forEachIndexed { i, dx ->
        val sy = top + (if (i % 2 == 0) 16f else 34f) * d
        val ey = farTop + 6f * d
        val ex = far + dx * .35f * d
        val path = APath().apply { moveTo(px + dx * d, sy); quadTo((px + ex) / 2, max(sy, ey) + 46f * d, ex, ey) }
        cv.drawPath(path, wire)
        // 出画的另一侧
        val back = APath().apply { moveTo(px + dx * d, sy); quadTo(px - 30f * d, sy + 30f * d, -10f * d, sy + 18f * d + i * 6f * d) }
        cv.drawPath(back, wire)
    }
}

// ---------------------------------------------------------------------------------------------
// 动态层

private class AnimeParticles(val theme: String, val dark: Boolean, val w: Float, val h: Float, val d: Float) {
    private val rnd = java.util.Random(99L + theme.hashCode())
    private val n = when (theme) { "starry" -> 90; "summer" -> if (dark) 40 else 60; else -> 70 }
    private val cloudN = 5
    private val cx0 = FloatArray(cloudN) { rnd.nextFloat() }
    private val cy0 = FloatArray(cloudN) { .05f + rnd.nextFloat() * .4f }
    private val cs = FloatArray(cloudN) { .6f + rnd.nextFloat() * .9f }
    private val px = FloatArray(n) { rnd.nextFloat() }
    private val py = FloatArray(n) { rnd.nextFloat() }
    private val speed = FloatArray(n) { .6f + rnd.nextFloat() * .8f }
    private val sz = FloatArray(n) { .6f + rnd.nextFloat() * .8f }
    private val phase = FloatArray(n) { rnd.nextFloat() * 6.283f }
    private val petal = Path().apply {
        moveTo(0f, -1f)
        cubicTo(.75f, -.75f, .7f, .55f, 0f, 1f)
        cubicTo(-.7f, .55f, -.75f, -.75f, 0f, -1f)
        close()
    }
    private val petalColors = if (dark) listOf(Color(0xFFE6A3C0), Color(0xFFD98AAE)) else listOf(Color(0xFFFFB7CC), Color(0xFFF79AB8), Color(0xFFFFD3E0))

    fun draw(scope: DrawScope, t: Float) = with(scope) {
        if (!(theme == "starry" && dark)) rays(t)
        clouds(t)
        when (theme) {
            "starry" -> { stars(t); aurora(t) }
            "summer" -> if (dark) fireflies(t) else { glints(t); birds(t) }
            else -> { petals(t); if (dark) fireflies(t) }
        }
    }

    /** 斜射的丁达尔光束，缓慢摆动、明暗呼吸。 */
    private fun DrawScope.rays(t: Float) {
        val ox = w * (if (theme == "summer") .2f else .85f)
        val oy = -h * .05f
        val tint = when (theme) { "sakura" -> Color(0xFFFFF1F5); "starry" -> Color(0xFFE6E2FF); else -> Color(0xFFFFFFF0) }
        for (k in 0 until 5) {
            val base = (if (theme == "summer") 52f else 118f) + k * 9f + sin(t * .11f + k * 1.7f) * 3.5f
            val a = (if (dark) .05f else .09f) * (.55f + .45f * sin(t * .4f + k * 2.1f))
            val spread = (2.2f + k % 3) 
            val len = h * 1.3f
            val r1 = Math.toRadians((base - spread).toDouble()); val r2 = Math.toRadians((base + spread).toDouble())
            val path = Path().apply {
                moveTo(ox, oy)
                lineTo(ox + cos(r1).toFloat() * len, oy + sin(r1).toFloat() * len)
                lineTo(ox + cos(r2).toFloat() * len, oy + sin(r2).toFloat() * len)
                close()
            }
            drawPath(path, Brush.radialGradient(listOf(tint.copy(alpha = a), Color.Transparent), center = Offset(ox, oy), radius = len))
        }
    }

    /** 前景慢慢飘过的薄云，速度不同造成视差。 */
    private fun DrawScope.clouds(t: Float) {
        val col = when {
            theme == "starry" -> Color(0xFF9AA4E8).copy(alpha = if (dark) .06f else .1f)
            dark -> Color(0xFFB9C6E6).copy(alpha = .08f)
            else -> Color.White.copy(alpha = .22f)
        }
        for (i in 0 until cloudN) {
            val span = w * 1.8f
            val x = ((cx0[i] * span + t * 6f * d * cs[i]) % span) - w * .4f
            val y = cy0[i] * h
            val r = 60f * d * cs[i]
            for (j in 0 until 5) {
                val ox = x + (j - 2) * r * .7f
                val oy = y + (if (j % 2 == 0) 0f else -r * .25f) + sin(t * .2f + j) * 2f * d
                drawCircle(Brush.radialGradient(listOf(col, Color.Transparent), center = Offset(ox, oy), radius = r), r, Offset(ox, oy))
            }
        }
    }

    private fun DrawScope.aurora(t: Float) {
        if (!dark) return
        for (k in 0 until 3) {
            val path = Path()
            val baseY = h * (.16f + k * .05f)
            path.moveTo(0f, baseY)
            var x = 0f
            while (x <= w) {
                path.lineTo(x, baseY + sin(x / w * 6f + t * (.25f + k * .07f) + k) * 18f * d)
                x += w / 24f
            }
            path.lineTo(w, baseY + 120f * d); path.lineTo(0f, baseY + 120f * d); path.close()
            val c = if (k == 1) Color(0xFF7A72E6) else Color(0xFF3CF0B0)
            drawPath(path, Brush.verticalGradient(listOf(c.copy(alpha = .1f + .05f * sin(t * .5f + k)), Color.Transparent), startY = baseY - 20f * d, endY = baseY + 120f * d))
        }
    }

    private fun DrawScope.birds(t: Float) {
        for (i in 0 until 4) {
            val span = w * 1.6f
            val x = ((i * .27f * span + t * (14f + i * 3f) * d) % span) - w * .3f
            val y = h * (.18f + i * .045f) + sin(t * .6f + i) * 8f * d
            val flap = sin(t * 7f + i * 1.3f) * 4f * d
            val s = (5f + i) * d
            val p = Path().apply { moveTo(x - s, y - flap); quadraticTo(x - s * .4f, y - s * .3f, x, y); quadraticTo(x + s * .4f, y - s * .3f, x + s, y - flap) }
            drawPath(p, Color(0xFF26364D).copy(alpha = .55f), style = Stroke(1.4f * d))
        }
    }

    private fun DrawScope.petals(t: Float) {
        for (i in 0 until n) {
            val depth = (i % 3) // 0 远 1 中 2 近
            val dk = .55f + depth * .45f
            val fall = 26f * d * speed[i] * dk
            val travel = h + 60f * d
            val y = ((py[i] * travel + t * fall) % travel) - 30f * d
            val x = px[i] * w + sin(t * .7f * speed[i] + phase[i]) * 28f * d + y * .12f
            val s = 6f * d * sz[i] * dk
            val spin = t * 60f * speed[i] + phase[i] * 57f
            val flip = abs(cos(t * 1.3f * speed[i] + phase[i])).coerceAtLeast(.25f)
            translate(x % (w + 40f * d), y) {
                rotate(spin, Offset.Zero) {
                    scale(s * flip, s, Offset.Zero) { drawPath(petal, petalColors[i % petalColors.size].copy(alpha = (if (dark) .7f else .85f) * (.5f + depth * .25f))) }
                }
            }
        }
    }

    private fun DrawScope.stars(t: Float) {
        for (i in 0 until n) {
            val tw = .5f + .5f * sin(t * (1.2f + speed[i]) + phase[i])
            val x = px[i] * w
            val y = py[i] * h * .75f
            val r = (1f + sz[i]) * d
            val a = (if (dark) .9f else .6f) * tw
            drawCircle(Color.White.copy(alpha = a * .35f), r * 3.2f, Offset(x, y))
            drawCircle(Color.White.copy(alpha = a), r * .8f, Offset(x, y))
            if (sz[i] > 1.1f) {
                drawLine(Color.White.copy(alpha = a * .6f), Offset(x - r * 4f, y), Offset(x + r * 4f, y), strokeWidth = .7f * d)
                drawLine(Color.White.copy(alpha = a * .6f), Offset(x, y - r * 4f), Offset(x, y + r * 4f), strokeWidth = .7f * d)
            }
        }
        // 每 9 秒一颗流星，划 1.1 秒
        val cycle = t % 9f
        if (cycle < 1.1f) {
            val k = cycle / 1.1f
            val seed = (t / 9f).toInt()
            val sx = w * (.35f + ((seed * 37) % 50) / 100f)
            val sy = h * (.06f + ((seed * 13) % 20) / 100f)
            val hx = sx - k * w * .45f
            val hy = sy + k * w * .22f
            val fade = sin(k * PI.toFloat())
            drawLine(
                Brush.linearGradient(listOf(Color.White.copy(alpha = .9f * fade), Color.Transparent), start = Offset(hx, hy), end = Offset(hx + 90f * d, hy - 44f * d)),
                Offset(hx, hy), Offset(hx + 90f * d, hy - 44f * d), strokeWidth = 1.6f * d,
            )
            drawCircle(Color.White.copy(alpha = fade), 1.8f * d, Offset(hx, hy))
        }
    }

    private fun DrawScope.glints(t: Float) {
        val horizon = h * .74f
        for (i in 0 until n) {
            val tw = sin(t * (1.5f + speed[i] * 1.5f) + phase[i]).coerceAtLeast(0f)
            if (tw <= .02f) continue
            val y = horizon + (h - horizon) * py[i] * py[i]
            val x = px[i] * w
            val r = (1.2f + sz[i] * 1.6f) * d
            drawCircle(Color.White.copy(alpha = .55f * tw), r * 2.6f, Offset(x, y))
            drawLine(Color.White.copy(alpha = .9f * tw), Offset(x - r * 3f, y), Offset(x + r * 3f, y), strokeWidth = 1f * d)
            drawLine(Color.White.copy(alpha = .7f * tw), Offset(x, y - r * 1.8f), Offset(x, y + r * 1.8f), strokeWidth = .8f * d)
        }
    }

    private fun DrawScope.fireflies(t: Float) {
        for (i in 0 until n) {
            val x = px[i] * w + sin(t * .3f * speed[i] + phase[i]) * 40f * d
            val y = h * (.45f + py[i] * .5f) + cos(t * .23f * speed[i] + phase[i] * 2f) * 30f * d
            val pulse = (.35f + .65f * sin(t * (1f + speed[i]) + phase[i]).coerceAtLeast(0f))
            val r = (1.6f + sz[i]) * d
            drawCircle(Color(0xFFDFFF8A).copy(alpha = .22f * pulse), r * 5f, Offset(x, y))
            drawCircle(Color(0xFFF4FFB8).copy(alpha = .9f * pulse), r, Offset(x, y))
        }
    }

    @Suppress("unused") private val ring = Stroke(1f)
}
