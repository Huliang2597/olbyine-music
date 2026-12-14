package com.olbyine.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.olbyine.music.data.SpectrumConfig
import com.olbyine.music.playback.AudioEnergy
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Avee Player / Vizzy 式的音乐可视化：真实 FFT 频谱驱动，
 * 支持环形、条形、镜像、波形、点阵五种形状，低音驱动封面跳动、画面震动和粒子迸发。
 * 所有动态都在绘制阶段读取，不会每帧重组。
 */
@Composable
internal fun AveeSpectrum(
    config: SpectrumConfig,
    accent: Color,
    cover: ImageBitmap?,
    playing: Boolean,
    modifier: Modifier,
    showCover: Boolean = true,
    /** 不为空时所有条都用这个颜色（设计器里的频谱图层用）。 */
    tint: Color? = null,
) {
    val engine = remember { SpectrumEngine() }
    val latest = rememberUpdatedState(config)
    val latestPlaying = rememberUpdatedState(playing)
    val frame = remember { mutableLongStateOf(0L) }
    val static = LocalStaticDesign.current
    LaunchedEffect(engine) {
        while (!static) {
            withFrameNanos { now ->
                engine.step(now, latest.value, latestPlaying.value)
                frame.longValue = now
            }
        }
    }
    Canvas(modifier) {
        frame.longValue // 每帧重画
        syncDensity()
        val c = latest.value
        val shake = engine.kick * c.shake
        val jitter = Offset(engine.jitterX, engine.jitterY) * (shake * 7f * density)
        translate(jitter.x, jitter.y) {
            when (c.shape) {
                "bars" -> drawBars(engine, c, accent, tint, mirror = false)
                "mirror" -> drawBars(engine, c, accent, tint, mirror = true)
                "wave" -> drawWave(engine, c, accent, tint)
                "dots" -> drawDots(engine, c, accent, tint)
                else -> drawRing(engine, c, accent, tint, cover.takeIf { showCover })
            }
        }
    }
}

/** 频谱状态：每条的当前高度、峰值帽、粒子，以及低音包络。 */
private class SpectrumEngine {
    val values = FloatArray(MAX_BARS)
    val peaks = FloatArray(MAX_BARS)
    val peakHold = IntArray(MAX_BARS)
    var bars = 64
    var kick = 0f
    var bass = 0f
    private var bassAverage = 0f
    var jitterX = 0f
    var jitterY = 0f
    var spin = 0f
    var time = 0f
    private var last = 0L
    val particles = Array(PARTICLES) { Particle() }
    private val random = Random(7)

    fun step(now: Long, config: SpectrumConfig, playing: Boolean) {
        val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceIn(.001f, .05f)
        last = now
        time += dt
        bars = config.bars.coerceIn(16, MAX_BARS)
        val live = playing && System.nanoTime() - AudioEnergy.spectrumStamp < 400_000_000L
        val lo = AudioEnergy.spectrumIndex(config.minHz)
        val hi = AudioEnergy.spectrumIndex(max(config.maxHz, config.minHz * 2f))
        val frameScale = dt * 60f
        val decay = config.smoothing.coerceIn(0f, .95f).pow(frameScale)
        for (i in 0 until bars) {
            val target = when {
                live -> {
                    // 每条覆盖一段频率，取段内最大值，低频段宽度不足时插值
                    val from = lo + (hi - lo) * i / bars
                    val to = lo + (hi - lo) * (i + 1) / bars
                    var v = sample(from)
                    var k = from.toInt() + 1
                    while (k < to) { v = max(v, AudioEnergy.spectrum[k]); k++ }
                    (v.pow(1.6f) * config.sensitivity * 1.15f).coerceIn(0f, 1f)
                }
                playing -> {
                    val p = i / bars.toFloat()
                    ((.32f + .28f * sin(time * 3.3f + i * .47f) * sin(time * 1.9f + i * .19f)) * (1.1f - p * .6f)).coerceIn(.03f, 1f)
                }
                else -> 0f
            }
            val v = values[i]
            values[i] = if (target > v) v + (target - v) * min(1f, .75f * frameScale) else target + (v - target) * decay
            if (values[i] >= peaks[i]) {
                peaks[i] = values[i]
                peakHold[i] = 18
            } else if (peakHold[i] > 0) {
                peakHold[i]--
            } else {
                peaks[i] = max(values[i], peaks[i] - .012f * frameScale)
            }
        }
        // 低音：bassHz 以下的平均值；比近期均值高出的部分就是“鼓点”
        val bassTop = AudioEnergy.spectrumIndex(config.bassHz).toInt().coerceAtLeast(1)
        val rawBass = if (live) {
            var sum = 0f
            for (k in 0..bassTop) sum += AudioEnergy.spectrum[k]
            (sum / (bassTop + 1)).pow(1.4f) * config.sensitivity
        } else if (playing) {
            (.35f + .35f * max(0f, sin(time * 7.4f))).pow(3f)
        } else 0f
        bass += (rawBass - bass) * (if (rawBass > bass) .6f else .18f) * min(1f, frameScale)
        bassAverage += (bass - bassAverage) * .02f * frameScale
        val target = ((bass - bassAverage) * 3.2f).coerceIn(0f, 1f)
        kick += (target - kick) * (if (target > kick) .7f else .14f) * min(1f, frameScale)
        val angle = random.nextFloat() * 2f * PI.toFloat()
        jitterX = cos(angle) * kick
        jitterY = sin(angle) * kick
        if (config.rotate && playing) spin = (spin + dt * (8f + kick * 40f)) % 360f
        // 粒子：鼓点越强，飞出越多越快
        if (config.particles && playing) {
            val spawn = (kick * 4f + .25f).toInt()
            repeat(spawn) {
                particles.firstOrNull { it.life <= 0f }?.let { p ->
                    val a = random.nextFloat() * 2f * PI.toFloat()
                    p.angle = a
                    p.distance = 0f
                    p.speed = .12f + random.nextFloat() * .25f + kick * .5f
                    p.size = .5f + random.nextFloat()
                    p.life = 1f
                    p.hue = random.nextFloat()
                }
            }
        }
        for (p in particles) {
            if (p.life <= 0f) continue
            p.distance += p.speed * dt * (1f + kick * 2f)
            p.life -= dt * .55f
        }
    }

    private fun sample(index: Float): Float {
        val i = index.toInt().coerceIn(0, AudioEnergy.SPECTRUM - 1)
        val j = (i + 1).coerceAtMost(AudioEnergy.SPECTRUM - 1)
        val f = index - i
        return AudioEnergy.spectrum[i] * (1 - f) + AudioEnergy.spectrum[j] * f
    }

    class Particle {
        var angle = 0f
        var distance = 0f
        var speed = 0f
        var size = 1f
        var life = 0f
        var hue = 0f
    }

    companion object {
        const val MAX_BARS = 160
        const val PARTICLES = 120
    }
}

private fun barColor(config: SpectrumConfig, accent: Color, tint: Color?, position: Float, value: Float, time: Float): Color = when {
    tint != null -> tint
    config.color == "rainbow" -> Color.hsv((position * 300f + time * 25f) % 360f, .72f, 1f)
    config.color == "white" -> Color.White
    else -> lerpColor(accent, Color.White, (value * .8f).coerceIn(0f, 1f))
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t,
)

private fun DrawScope.drawRing(e: SpectrumEngine, c: SpectrumConfig, accent: Color, tint: Color?, cover: ImageBitmap?) {
    val side = min(size.width, size.height)
    val pulse = 1f + e.kick * .09f * c.pulse
    val radius = side * .27f * pulse
    val maxLen = side * .2f
    val n = e.bars
    // 左右对称：低频在顶部和底部，高频在两侧
    val half = n / 2
    val stroke = (2f * PI.toFloat() * radius / n * .55f).coerceAtLeast(1.5f)
    // 背后的光晕
    drawCircle(
        Brush.radialGradient(listOf((tint ?: accent).copy(alpha = .28f + e.kick * .35f), Color.Transparent), center = center, radius = radius * 2.1f),
        radius * 2.1f, center,
    )
    for (i in 0 until half) {
        val v = e.values[i]
        val len = 2.dp() + v * maxLen
        val color = barColor(c, accent, tint, i / half.toFloat(), v, e.time)
        for (side2 in 0..1) {
            val t = (i + .5f) / half * PI.toFloat()
            val a = -PI.toFloat() / 2 + if (side2 == 0) t else -t
            val dir = Offset(cos(a), sin(a))
            val start = center + dir * (radius + 4.dp())
            drawLine(color, start, start + dir * len, stroke, StrokeCap.Round)
            if (c.peaks) {
                val p = center + dir * (radius + 6.dp() + e.peaks[i] * maxLen + stroke)
                drawCircle(color.copy(alpha = .9f), stroke * .45f, p)
            }
        }
    }
    // 粒子
    if (c.particles) {
        for (p in e.particles) {
            if (p.life <= 0f) continue
            val dir = Offset(cos(p.angle), sin(p.angle))
            val pos = center + dir * (radius + p.distance * side)
            val color = if (c.color == "rainbow" && tint == null) Color.hsv(p.hue * 360f, .6f, 1f) else (tint ?: Color.White)
            drawCircle(color.copy(alpha = (p.life * .85f).coerceIn(0f, 1f)), p.size * 1.6.dp(), pos)
        }
    }
    // 中间的封面
    val coverRadius = radius - 2.dp()
    if (cover != null) {
        val clip = Path().apply { addOval(Rect(center, coverRadius)) }
        clipPath(clip) {
            rotate(e.spin, center) {
                drawImage(
                    cover,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(cover.width, cover.height),
                    dstOffset = IntOffset((center.x - coverRadius).toInt(), (center.y - coverRadius).toInt()),
                    dstSize = IntSize((coverRadius * 2).toInt(), (coverRadius * 2).toInt()),
                )
            }
        }
    } else {
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .9f), accent.copy(alpha = .35f)), center = center, radius = coverRadius), coverRadius, center)
    }
    drawCircle((tint ?: Color.White).copy(alpha = .55f + e.kick * .45f), coverRadius, center, style = Stroke(1.5.dp() + e.kick * 2.dp()))
}

private fun DrawScope.drawBars(e: SpectrumEngine, c: SpectrumConfig, accent: Color, tint: Color?, mirror: Boolean) {
    val n = e.bars
    val gap = size.width / n
    val w = gap * .62f
    val base = if (mirror) size.height / 2 else size.height * .78f
    val maxH = if (mirror) size.height * .46f else size.height * .74f
    val r = CornerRadius(w / 2, w / 2)
    for (i in 0 until n) {
        val v = e.values[i]
        val h = max(v * maxH, 2.dp())
        val x = gap * i + (gap - w) / 2
        val color = barColor(c, accent, tint, i / n.toFloat(), v, e.time)
        val top = color
        val bottom = color.copy(alpha = .55f)
        if (mirror) {
            drawRoundRect(Brush.verticalGradient(listOf(bottom, top, bottom), startY = base - h, endY = base + h), Offset(x, base - h), Size(w, h * 2), r)
        } else {
            drawRoundRect(Brush.verticalGradient(listOf(top, bottom), startY = base - h, endY = base), Offset(x, base - h), Size(w, h), r)
            // 倒影
            drawRoundRect(
                Brush.verticalGradient(listOf(color.copy(alpha = .28f), Color.Transparent), startY = base + 2.dp(), endY = base + 2.dp() + h * .35f),
                Offset(x, base + 2.dp()), Size(w, h * .35f), r,
            )
        }
        if (c.peaks) {
            val p = e.peaks[i] * maxH
            drawRoundRect(color, Offset(x, base - p - 4.dp()), Size(w, 2.dp()), CornerRadius(1.dp(), 1.dp()))
            if (mirror) drawRoundRect(color, Offset(x, base + p + 2.dp()), Size(w, 2.dp()), CornerRadius(1.dp(), 1.dp()))
        }
    }
}

private fun DrawScope.drawWave(e: SpectrumEngine, c: SpectrumConfig, accent: Color, tint: Color?) {
    val n = e.bars
    val mid = size.height / 2
    val maxH = size.height * .44f
    val color = tint ?: if (c.color == "white") Color.White else accent
    fun path(sign: Float): Path = Path().apply {
        moveTo(0f, mid)
        var px = 0f
        var py = mid
        for (i in 0 until n) {
            val x = size.width * (i + .5f) / n
            val y = mid - sign * e.values[i] * maxH
            quadraticTo(px, py, (px + x) / 2, (py + y) / 2)
            px = x
            py = y
        }
        quadraticTo(px, py, size.width, mid)
    }
    val up = path(1f)
    val down = path(-1f)
    val fill = Path().apply { addPath(up); lineTo(size.width, mid); lineTo(0f, mid); close() }
    val fillDown = Path().apply { addPath(down); lineTo(size.width, mid); lineTo(0f, mid); close() }
    val brush = if (c.color == "rainbow" && tint == null) {
        Brush.horizontalGradient(listOf(Color(0xFFFF5F6D), Color(0xFFFFC371), Color(0xFF47E5BC), Color(0xFF5B8CFF), Color(0xFFD16BFF)))
    } else {
        Brush.verticalGradient(listOf(color.copy(alpha = .55f), color.copy(alpha = .05f)), startY = mid - maxH, endY = mid)
    }
    drawPath(fill, brush)
    drawPath(fillDown, brush, alpha = .5f)
    drawPath(up, color.copy(alpha = .35f), style = Stroke(6.dp() + e.kick * 6.dp(), cap = StrokeCap.Round))
    drawPath(up, Color.White.copy(alpha = .9f), style = Stroke(1.6.dp(), cap = StrokeCap.Round))
    drawPath(down, Color.White.copy(alpha = .4f), style = Stroke(1.dp(), cap = StrokeCap.Round))
}

private fun DrawScope.drawDots(e: SpectrumEngine, c: SpectrumConfig, accent: Color, tint: Color?) {
    val n = min(e.bars, 48)
    val rows = 18
    val gap = size.width / n
    val cell = min(gap, size.height / rows)
    val r = cell * .32f
    for (i in 0 until n) {
        // 点阵列数少于条数时取对应区间的最大值
        val from = i * e.bars / n
        val to = max(from + 1, (i + 1) * e.bars / n)
        var v = 0f
        for (k in from until to) v = max(v, e.values[k])
        val lit = (v * rows).toInt()
        val peak = (e.peaks[from] * rows).toInt()
        val x = gap * i + gap / 2
        for (row in 0 until rows) {
            val y = size.height - cell * (row + .5f)
            val on = row < lit
            val color = when {
                tint != null -> tint
                c.color == "rainbow" -> Color.hsv(120f - row * 120f / rows, .8f, 1f)
                c.color == "white" -> Color.White
                else -> lerpColor(accent, Color.White, row / rows.toFloat())
            }
            drawCircle(if (on || (c.peaks && row == peak)) color else color.copy(alpha = .08f), r, Offset(x, y))
        }
    }
}

private fun Int.dp(): Float = this * densityHolder
private fun Double.dp(): Float = (this * densityHolder).toFloat()

/** 绘制函数里用的 dp 换算，每帧绘制前更新（只在主线程绘制时读写）。 */
private var densityHolder = 3f

private fun DrawScope.syncDensity() { densityHolder = density }
