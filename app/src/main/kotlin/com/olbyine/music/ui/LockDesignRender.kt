package com.olbyine.music.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.olbyine.music.data.LockScreenPrefs
import com.olbyine.music.playback.AudioEnergy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar
import kotlin.math.min
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 把一个设计画出来。锁屏、设置页预览和设计器画布用的都是它，所见即所得。
 * [interactive] 为 false 时图层不接收触摸（设计器里由上层手势接管）。
 */
@Composable
internal fun LockDesignCanvas(
    design: LockDesign,
    m: LockModel,
    modifier: Modifier,
    interactive: Boolean = true,
    introKey: Int = 0,
    canvasW: Float = CanvasW,
    canvasH: Float = CanvasH,
) {
    val clock = rememberDesignClock(introKey)
    // 只有用到混合模式的图层才需要整屏离屏缓冲；否则每帧白白多画一整屏
    val blending = remember(design.layers) { design.layers.any { it.visible && blendOf(it.s("blend")) != null } }
    BoxWithConstraints(
        modifier.background(Color(design.background))
            .then(if (blending) Modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen) else Modifier),
    ) {
        val density = LocalDensity.current
        val sx = constraints.maxWidth / canvasW
        val sy = constraints.maxHeight / canvasH
        for (layer in design.layers) {
            if (!layer.visible) continue
            androidx.compose.runtime.key(layer.id) {
                DesignLayerView(design, layer, m, sx, sy, clock, interactive, density)
            }
        }
    }
}

/** 为 true 时设计只画一帧静止画面（列表缩略图用），不跑任何逐帧循环。 */
internal val LocalStaticDesign = androidx.compose.runtime.staticCompositionLocalOf { false }

/** 画布共用的时钟（秒），只在绘制阶段读取。 */
@Composable
private fun rememberDesignClock(key: Int): State<Float> {
    val static = LocalStaticDesign.current
    val time = remember { mutableFloatStateOf(if (static) 30f else 0f) }
    val paused = LocalMotionPaused.current
    val lastKey = remember { intArrayOf(key) }
    if (!static) LaunchedEffect(key, paused) {
        if (lastKey[0] != key) {
            lastKey[0] = key
            time.floatValue = 0f
        }
        if (paused) return@LaunchedEffect
        // 暂停（被盖住）后从停下的时刻接着走
        val start = System.nanoTime() - (time.floatValue * 1e9f).toLong()
        while (true) withFrameNanos { time.floatValue = (it - start) / 1e9f }
    }
    return time
}

private fun blendOf(name: String): BlendMode? = when (name) {
    "multiply" -> BlendMode.Multiply
    "screen" -> BlendMode.Screen
    "overlay" -> BlendMode.Overlay
    "add" -> BlendMode.Plus
    "darken" -> BlendMode.Darken
    "lighten" -> BlendMode.Lighten
    "difference" -> BlendMode.Difference
    "softlight" -> BlendMode.Softlight
    "hardlight" -> BlendMode.Hardlight
    "color" -> BlendMode.Color
    "luminosity" -> BlendMode.Luminosity
    else -> null
}

internal val BlendChoices = listOf(
    "normal" to "正常", "multiply" to "正片叠底", "screen" to "滤色", "overlay" to "叠加", "softlight" to "柔光",
    "hardlight" to "强光", "add" to "线性减淡", "darken" to "变暗", "lighten" to "变亮", "difference" to "差值",
    "color" to "颜色", "luminosity" to "明度",
)

/** 低音 / 整体音量 / 鼓点，0～1。 */
private fun audioValue(band: String): Float {
    val fresh = System.nanoTime() - AudioEnergy.stamp < 400_000_000L
    if (!fresh) return 0f
    return when (band) {
        "level" -> AudioEnergy.level
        "beat" -> AudioEnergy.beat
        "mid" -> AudioEnergy.bands[2]
        "high" -> AudioEnergy.bands[3]
        else -> AudioEnergy.bands[0]
    }.coerceIn(0f, 1f)
}

@Composable
private fun DesignLayerView(
    design: LockDesign,
    layer: DesignLayer,
    m: LockModel,
    sx: Float,
    sy: Float,
    clock: State<Float>,
    interactive: Boolean,
    density: androidx.compose.ui.unit.Density,
) {
    val u = sx
    val wPx = layer.f("w") * u
    val hPx = layer.f("h") * u
    val left = layer.f("x") * sx - wPx / 2
    val top = layer.f("y") * sy - hPx / 2
    val blend = blendOf(layer.s("blend"))
    val isText = layer.kind == LayerKind.TEXT && blend == null && layer.s("maskFade") == "none" && layer.s("mask").let { it.isBlank() || it == "none" }
    val filters = remember(layer.f("blur"), layer.f("bright"), layer.f("contrast"), layer.f("sat"), layer.f("hue"), u) {
        filterEffect(layer.f("blur") * u, layer.f("bright"), layer.f("contrast"), layer.f("sat"), layer.f("hue"))
    }
    val anim = layer.s("anim")
    val speed = layer.f("animSpeed")
    val amount = layer.f("animAmount")
    val react = layer.s("react")
    val reactBand = layer.s("reactBand")
    val reactAmount = layer.f("reactAmount")
    val baseRot = layer.f("rot")
    val baseAlpha = layer.f("opacity")
    val intro = layer.s("intro")
    val introDelay = layer.f("introDelay")
    val introDur = layer.f("introDur").coerceAtLeast(.05f)
    fun introAt(seconds: Float) = if (intro == "none") 1f else ((seconds - introDelay) / introDur).coerceIn(0f, 1f)
    val maskShape = remember(layer.s("mask")) { maskShapeOf(layer.s("mask")) }
    val fade = layer.s("maskFade")
    val fadeAmount = layer.f("maskAmount").coerceIn(.02f, .98f)
    val wDp = with(density) { wPx.toDp() }
    val hDp = with(density) { hPx.toDp() }
    Box(
        Modifier
            .absoluteOffset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(wDp, hDp)
            .then(
                if (blend != null) {
                    Modifier.drawWithContent {
                        drawIntoCanvas { canvas ->
                            val paint = Paint().apply { blendMode = blend }
                            canvas.saveLayer(Rect(-size.width, -size.height, size.width * 2, size.height * 2), paint)
                            drawContent()
                            canvas.restore()
                        }
                    }
                } else Modifier,
            )
            .graphicsLayer {
                val t = clock.value * speed
                var scale = 1f
                var rot = baseRot
                var alpha = baseAlpha
                var dx = 0f
                var dy = 0f
                when (anim) {
                    "spin" -> rot += (t * 360f / 8f) % 360f
                    "pulse" -> scale *= 1f + amount * .12f * sin(t * 2f * PI.toFloat())
                    "float" -> dy += amount * 18f * u * sin(t * 1.4f)
                    "swing" -> rot += amount * 14f * sin(t * 2f)
                    "fade" -> alpha *= 1f - amount * (.5f + .5f * sin(t * 2f))
                    "shake" -> {
                        dx += amount * 4f * u * sin(t * 37f)
                        dy += amount * 4f * u * cos(t * 29f)
                    }
                    "bounce" -> dy -= amount * 22f * u * abs(sin(t * 3f))
                    "drift" -> dx += amount * 24f * u * sin(t * .8f)
                    "breathe" -> {
                        val k = .5f + .5f * sin(t * 1.2f)
                        scale *= 1f + amount * .06f * k
                        alpha *= 1f - amount * .3f * (1f - k)
                    }
                }
                val ip = introAt(clock.value)
                var introBlur = 0f
                if (ip < 1f) {
                    val ie = 1f - (1f - ip).pow(3)
                    when (intro) {
                        "fade" -> alpha *= ie
                        "up" -> { dy += (1f - ie) * 60f * u; alpha *= ie }
                        "down" -> { dy -= (1f - ie) * 60f * u; alpha *= ie }
                        "left" -> { dx -= (1f - ie) * 90f * u; alpha *= ie }
                        "right" -> { dx += (1f - ie) * 90f * u; alpha *= ie }
                        "zoom" -> { scale *= .6f + .4f * ie; alpha *= ie }
                        "pop" -> {
                            val x = ip - 1f
                            scale *= (1f + 2.70158f * x * x * x + 1.70158f * x * x).coerceAtLeast(0f)
                            alpha *= (ip * 3f).coerceAtMost(1f)
                        }
                        "spin" -> { rot -= (1f - ie) * 120f; scale *= .7f + .3f * ie; alpha *= ie }
                        "blur" -> { alpha *= ie; introBlur = (1f - ie) * 40f * u }
                    }
                }
                if (react != "none") {
                    val a = audioValue(reactBand) * reactAmount
                    when (react) {
                        "scale" -> scale *= 1f + a * .35f
                        "opacity" -> alpha *= (.25f + a * 1.2f).coerceIn(0f, 1f)
                        "rotate" -> rot += a * 25f
                        "y" -> dy -= a * 30f * u
                        "shake" -> {
                            val angle = clock.value * 97f
                            dx += cos(angle) * a * 10f * u
                            dy += sin(angle * 1.3f) * a * 10f * u
                        }
                    }
                }
                rotationZ = rot
                scaleX = scale
                scaleY = scale
                this.alpha = alpha.coerceIn(0f, 1f)
                translationX = dx
                translationY = dy
                renderEffect = when {
                    introBlur > .5f && Build.VERSION.SDK_INT >= 31 ->
                        (if (filters != null) RenderEffect.createBlurEffect(introBlur, introBlur, filters, Shader.TileMode.DECAL)
                        else RenderEffect.createBlurEffect(introBlur, introBlur, Shader.TileMode.DECAL)).asComposeRenderEffect()
                    filters != null -> filters.asComposeRenderEffect()
                    else -> null
                }
                // 文字半透明时不要整层离屏：离屏缓冲只有图层框那么大，会把文字阴影切成一块方形的灰黑底
                compositingStrategy = if (isText && renderEffect == null) CompositingStrategy.ModulateAlpha else CompositingStrategy.Auto
            }
            .then(
                if (intro == "wipe") {
                    Modifier.drawWithContent {
                        val p = introAt(clock.value)
                        if (p >= 1f) drawContent() else clipRect(right = size.width * (1f - (1f - p).pow(3))) { this@drawWithContent.drawContent() }
                    }
                } else Modifier,
            )
            .then(if (maskShape != null) Modifier.clip(maskShape) else Modifier)
            .then(
                if (fade != "none") {
                    Modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
                        drawContent()
                        drawRect(fadeBrush(fade, fadeAmount, size), blendMode = BlendMode.DstIn)
                    }
                } else Modifier,
            ),
    ) {
        LayerContent(design, layer, m, u, interactive)
    }
}

/** 模糊 + 亮度 / 对比度 / 饱和度 / 色相（Android 12 起生效）。 */
private fun filterEffect(blur: Float, bright: Float, contrast: Float, sat: Float, hue: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < 31) return null
    val needsColor = bright != 0f || contrast != 1f || sat != 1f || hue != 0f
    if (!needsColor && blur < .5f) return null
    var effect: RenderEffect? = null
    if (needsColor) {
        val matrix = ColorMatrix().apply { setSaturation(sat) }
        if (hue != 0f) matrix.postConcat(hueMatrix(hue))
        val c = contrast
        val b = bright * 255f
        val t = (1f - c) * 128f + b
        matrix.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        effect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
    }
    if (blur >= .5f) {
        effect = if (effect == null) RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL)
        else RenderEffect.createBlurEffect(blur, blur, effect, Shader.TileMode.DECAL)
    }
    return effect
}

/** 保持亮度的色相旋转矩阵。 */
private fun hueMatrix(degrees: Float): ColorMatrix {
    val a = Math.toRadians(degrees.toDouble())
    val c = cos(a).toFloat()
    val s = sin(a).toFloat()
    val r = .213f
    val g = .715f
    val b = .072f
    return ColorMatrix(
        floatArrayOf(
            r + c * (1 - r) + s * -r, g + c * -g + s * -g, b + c * -b + s * (1 - b), 0f, 0f,
            r + c * -r + s * .143f, g + c * (1 - g) + s * .14f, b + c * -b + s * -.283f, 0f, 0f,
            r + c * -r + s * -(1 - r), g + c * -g + s * g, b + c * (1 - b) + s * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

/** 渐隐蒙版：保留部分不透明，边缘渐变到透明。 */
private fun fadeBrush(mode: String, amount: Float, size: Size): Brush {
    val a = amount
    val clear = Color.Transparent
    val solid = Color.Black
    return when (mode) {
        "top" -> Brush.verticalGradient(0f to clear, a to solid, 1f to solid)
        "both" -> Brush.verticalGradient(0f to clear, a / 2 to solid, 1f - a / 2 to solid, 1f to clear)
        "left" -> Brush.horizontalGradient(0f to clear, a to solid, 1f to solid)
        "right" -> Brush.horizontalGradient(0f to solid, 1f - a to solid, 1f to clear)
        "radial" -> Brush.radialGradient(0f to solid, (1f - a) to solid, 1f to clear, center = Offset(size.width / 2, size.height / 2), radius = max(size.width, size.height) / 2)
        else -> Brush.verticalGradient(0f to solid, 1f - a to solid, 1f to clear)
    }
}

internal val MaskChoices = listOf(
    "none" to "无", "circle" to "圆形", "round" to "圆角", "arch" to "拱门", "hex" to "六边形",
    "diamond" to "菱形", "star" to "星形", "heart" to "心形",
)
internal val FadeChoices = listOf(
    "none" to "无", "bottom" to "下方渐隐", "top" to "上方渐隐", "both" to "上下渐隐", "left" to "左侧渐隐", "right" to "右侧渐隐", "radial" to "四周渐隐",
)

private fun maskShapeOf(name: String): Shape? = when (name) {
    "circle" -> CircleShape
    "round" -> RoundedCornerShape(22)
    "arch" -> RoundedCornerShape(topStartPercent = 50, topEndPercent = 50)
    "hex" -> PolygonShape(6, 0f)
    "diamond" -> PolygonShape(4, 0f)
    "star" -> PolygonShape(5, .45f)
    "heart" -> HeartShape
    else -> null
}

/** 正多边形 / 星形，铺满给定的矩形（椭圆半径）。inner 为 0 时是多边形。 */
internal fun polygonPath(size: Size, sides: Int, inner: Float): Path {
    val n = sides.coerceIn(3, 24)
    val points = if (inner > 0f) n * 2 else n
    val cx = size.width / 2
    val cy = size.height / 2
    return Path().apply {
        for (i in 0 until points) {
            val k = if (inner > 0f && i % 2 == 1) inner else 1f
            val angle = -PI / 2 + i * 2 * PI / points
            val x = cx + cos(angle).toFloat() * cx * k
            val y = cy + sin(angle).toFloat() * cy * k
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

private class PolygonShape(val sides: Int, val inner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(polygonPath(size, sides, inner))
}

private object HeartShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        return Outline.Generic(
            Path().apply {
                moveTo(w / 2, h * .28f)
                cubicTo(w * .5f, h * .05f, w * .05f, h * -.02f, w * .02f, h * .32f)
                cubicTo(0f, h * .58f, w * .28f, h * .74f, w / 2, h * .98f)
                cubicTo(w * .72f, h * .74f, w, h * .58f, w * .98f, h * .32f)
                cubicTo(w * .95f, h * -.02f, w * .5f, h * .05f, w / 2, h * .28f)
                close()
            },
        )
    }
}

private fun fontOf(name: String): FontFamily = when (name) {
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    "cursive" -> FontFamily.Cursive
    else -> FontFamily.SansSerif
}

internal val FontChoices = listOf("sans" to "无衬线", "serif" to "衬线", "mono" to "等宽", "cursive" to "手写")

internal fun fillBrush(layer: DesignLayer, size: Size): Brush {
    val a = Color(layer.color("fill"))
    val second = layer.color("fill2")
    if (second == 0L) return androidx.compose.ui.graphics.SolidColor(a)
    val angle = Math.toRadians(layer.f("gradAngle").toDouble())
    val dx = cos(angle).toFloat() * size.width / 2
    val dy = sin(angle).toFloat() * size.height / 2
    val c = Offset(size.width / 2, size.height / 2)
    return Brush.linearGradient(listOf(a, Color(second)), start = c - Offset(dx, dy), end = c + Offset(dx, dy))
}

@Composable
private fun LayerContent(design: LockDesign, layer: DesignLayer, m: LockModel, u: Float, interactive: Boolean) {
    val density = LocalDensity.current
    val radiusDp = with(density) { (layer.f("radius") * u).toDp() }
    val strokeDp = with(density) { (layer.f("stroke") * u).toDp() }
    val shape = RoundedCornerShape(radiusDp)
    when (layer.kind) {
        LayerKind.TEXT -> DesignText(layer, m, u)
        LayerKind.RECT, LayerKind.ELLIPSE -> Canvas(Modifier.fillMaxSize()) {
            val brush = fillBrush(layer, size)
            val stroke = layer.f("stroke") * u
            if (layer.kind == LayerKind.ELLIPSE) {
                drawOval(brush)
                if (stroke > 0f) drawOval(Color(layer.color("strokeColor")), topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
            } else {
                val r = CornerRadius(layer.f("radius") * u)
                drawRoundRect(brush, cornerRadius = r)
                if (stroke > 0f) drawRoundRect(Color(layer.color("strokeColor")), topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke), cornerRadius = r, style = Stroke(stroke))
            }
        }
        LayerKind.IMAGE -> {
            val context = LocalContext.current
            val name = layer.s("image")
            val bitmap by produceState<ImageBitmap?>(null, design.id, name) {
                value = if (name.isBlank()) null else withContext(Dispatchers.IO) {
                    runCatching { decodeDesignImage(LockDesignStore.imageFile(context, design.id, name).absolutePath, 1600)?.asImageBitmap() }.getOrNull()
                }
            }
            Box(
                Modifier.fillMaxSize().clip(shape)
                    .then(if (strokeDp > 0.dp) Modifier.border(strokeDp, Color(layer.color("strokeColor")), shape) else Modifier),
            ) {
                val image = bitmap
                if (image != null) {
                    Image(image, null, Modifier.fillMaxSize(), contentScale = if (layer.s("fit") == "fit") ContentScale.Fit else ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = .08f)), contentAlignment = Alignment.Center) {
                        Text("点“属性”选择图片", color = Color.White.copy(alpha = .5f), fontSize = 12.sp)
                    }
                }
            }
        }
        LayerKind.COVER -> Box(
            Modifier.fillMaxSize().clip(shape).background(Color.White.copy(alpha = .1f))
                .then(if (strokeDp > 0.dp) Modifier.border(strokeDp, Color(layer.color("strokeColor")), shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (m.cover != null) {
                Image(m.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = .45f), modifier = Modifier.fillMaxSize(.38f))
            }
        }
        LayerKind.LYRICS -> DesignLyrics(layer, m, u)
        LayerKind.PROGRESS -> DesignProgress(layer, m, u, interactive)
        LayerKind.CONTROLS -> DesignControls(layer, m, u, interactive)
        LayerKind.SPECTRUM -> {
            val context = LocalContext.current
            val base by remember { LockScreenPrefs.get(context) }.spectrum.collectAsState()
            val mode = layer.s("specColor")
            val config = base.copy(
                shape = layer.s("shape"),
                bars = layer.i("bars").coerceIn(16, 160),
                color = if (mode == "custom") "white" else mode,
                shake = layer.f("specShake"),
                pulse = layer.f("specPulse"),
            )
            AveeSpectrum(
                config, m.accent, m.cover, m.playback.isPlaying, Modifier.fillMaxSize(),
                showCover = layer.b("showCover"),
                tint = if (mode == "custom") Color(layer.color("fill")) else null,
            )
        }
        LayerKind.BACKDROP -> DesignBackdrop(layer, m)
        LayerKind.CLOCK -> DesignClock(layer, u)
        LayerKind.VINYL -> DesignVinyl(layer, m)
        LayerKind.GLOW -> Canvas(Modifier.fillMaxSize()) {
            val base = Color(layer.color("fill"))
            val color = if (layer.b("coverTint")) m.accent.copy(alpha = base.alpha) else base
            val soft = layer.f("softness").coerceIn(.05f, 1f)
            val r = size.minDimension / 2
            scale(size.width / (2 * r), size.height / (2 * r), center) {
                drawCircle(Brush.radialGradient(0f to color, (1f - soft) to color, 1f to Color.Transparent, center = center, radius = r), r, center)
            }
        }
        LayerKind.LINE -> Canvas(Modifier.fillMaxSize()) {
            val th = layer.f("thickness") * u
            drawLine(
                Color(layer.color("fill")), Offset(th / 2, center.y), Offset(size.width - th / 2, center.y), th, StrokeCap.Round,
                pathEffect = if (layer.b("dash")) PathEffect.dashPathEffect(floatArrayOf(th * 3f, th * 2.5f)) else null,
            )
        }
        LayerKind.ANIME -> AnimeBackdrop(layer.s("scene"), layer.b("night"), Modifier.fillMaxSize(), animated = layer.b("motion"))
        LayerKind.POLY -> Canvas(Modifier.fillMaxSize()) {
            val path = polygonPath(size, layer.i("sides"), if (layer.b("star")) layer.f("inner").coerceIn(.1f, .95f) else 0f)
            drawPath(path, fillBrush(layer, size))
            val stroke = layer.f("stroke") * u
            if (stroke > 0f) drawPath(path, Color(layer.color("strokeColor")), style = Stroke(stroke, join = StrokeJoin.Round))
        }
    }
}

// ------------------------------------------------------------ 表盘

internal val ClockFaces = listOf("ticks" to "刻度", "numbers" to "数字", "ring" to "圆环", "minimal" to "只有指针")

@Composable
private fun DesignClock(layer: DesignLayer, u: Float) {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val smooth = layer.b("seconds")
    val static = LocalStaticDesign.current
    LaunchedEffect(smooth) {
        while (!static) {
            if (smooth) withFrameNanos { now.longValue = System.currentTimeMillis() } else {
                now.longValue = System.currentTimeMillis()
                delay(1_000L - now.longValue % 1_000L)
            }
        }
    }
    val face = layer.s("face")
    val color = Color(layer.color("fill"))
    val second = Color(layer.color("fill2"))
    val th = layer.f("thickness") * u
    Canvas(Modifier.fillMaxSize()) {
        val cal = Calendar.getInstance().apply { timeInMillis = now.longValue }
        val s = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        val mi = cal.get(Calendar.MINUTE) + s / 60f
        val h = cal.get(Calendar.HOUR) + mi / 60f
        val r = size.minDimension / 2
        val c = center
        fun dir(deg: Float): Offset {
            val a = Math.toRadians((deg - 90f).toDouble())
            return Offset(cos(a).toFloat(), sin(a).toFloat())
        }
        when (face) {
            "ticks" -> for (i in 0 until 60) {
                val long = i % 5 == 0
                val d = dir(i * 6f)
                drawLine(color.copy(alpha = if (long) .9f else .35f), c + d * (r * if (long) .82f else .9f), c + d * (r * .97f), if (long) th * .7f else th * .35f, StrokeCap.Round)
            }
            "numbers" -> {
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color.toArgbInt()
                    textSize = r * .2f
                    textAlign = android.graphics.Paint.Align.CENTER
                    typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                }
                for (i in 1..12) {
                    val p = c + dir(i * 30f) * (r * .8f)
                    drawContext.canvas.nativeCanvas.drawText(i.toString(), p.x, p.y + paint.textSize * .35f, paint)
                }
            }
            "ring" -> drawCircle(color.copy(alpha = .5f), r - th / 2, c, style = Stroke(th * .5f))
        }
        fun hand(deg: Float, length: Float, width: Float, tint: Color) {
            val d = dir(deg)
            drawLine(tint, c - d * (r * .1f), c + d * length, width, StrokeCap.Round)
        }
        hand(h / 12f * 360f, r * .5f, th * 1.4f, color)
        hand(mi / 60f * 360f, r * .74f, th, color)
        if (smooth) hand(s / 60f * 360f, r * .86f, th * .45f, second)
        drawCircle(if (smooth) second else color, th * 1.1f, c)
    }
}

private fun Color.toArgbInt(): Int = android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

// ------------------------------------------------------------ 唱片

@Composable
private fun DesignVinyl(layer: DesignLayer, m: LockModel) {
    val spin = layer.b("spin")
    val angle = remember { mutableFloatStateOf(0f) }
    val static = LocalStaticDesign.current
    LaunchedEffect(spin, m.playing) {
        if (!spin || !m.playing || static) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) angle.floatValue = (angle.floatValue + (now - last) / 1e9f * 200f) % 360f
            last = now
        }
    }
    val label = layer.f("label").coerceIn(.15f, .8f)
    val disc = Color(layer.color("fill"))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = angle.floatValue }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(disc, r, center)
                var groove = r * .95f
                while (groove > r * label * 1.08f) {
                    drawCircle(Color.White.copy(alpha = .045f), groove, center, style = Stroke(1f))
                    groove -= r * .028f
                }
            }
            Box(Modifier.fillMaxSize(label).clip(CircleShape).background(m.accent), contentAlignment = Alignment.Center) {
                if (m.cover != null) Image(m.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        // 不跟着转的反光
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(
                Brush.sweepGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = .1f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = .08f), Color.Transparent),
                    center,
                ),
                r, center,
            )
            drawCircle(Color(0xFF0B0B0D), r * .025f, center)
        }
    }
}

@Composable
private fun DesignBackdrop(layer: DesignLayer, m: LockModel) {
    Box(Modifier.fillMaxSize()) {
        when (layer.s("mode")) {
            "blur" -> if (m.cover != null) {
                Image(
                    m.cover, null,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = 1.3f
                        scaleY = 1.3f
                        if (Build.VERSION.SDK_INT >= 31) renderEffect = RenderEffect.createBlurEffect(120f, 120f, Shader.TileMode.CLAMP).asComposeRenderEffect()
                    },
                    contentScale = ContentScale.Crop,
                )
            }
            "cover" -> if (m.cover != null) Image(m.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            "color" -> Box(Modifier.fillMaxSize().background(Color(layer.color("fill"))))
            else -> FlowingBackground(
                coverPath = m.coverPath,
                seed = m.mediaId ?: "design",
                fallbackColors = listOf(0xFF2A2340.toInt(), 0xFF3D2B52.toInt(), 0xFF1F2E48.toInt(), 0xFF432A3E.toInt()),
                modifier = Modifier.fillMaxSize(),
                beatReactive = m.settings.beatPulse,
                style = m.settings.backgroundStyle,
            )
        }
        val dim = layer.f("dim")
        if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim.coerceIn(0f, 1f))))
    }
}

// ------------------------------------------------------------ 文字

internal val TextTokens = listOf(
    "{time}" to "时间", "{date}" to "日期", "{weekday}" to "星期", "{title}" to "歌名", "{artist}" to "歌手",
    "{album}" to "专辑", "{lyric}" to "当前歌词", "{next}" to "下一句", "{translation}" to "歌词翻译", "{position}" to "已播放",
    "{duration}" to "总时长", "{percent}" to "进度百分比", "{hour}" to "时", "{minute}" to "分", "{second}" to "秒",
    "{year}" to "年", "{month}" to "月", "{day}" to "日", "{battery}" to "电量",
)

private val TickingTokens = listOf(
    "{time}", "{date}", "{weekday}", "{lyric}", "{next}", "{translation}", "{position}", "{percent}",
    "{hour}", "{minute}", "{second}", "{year}", "{month}", "{day}",
)

@Composable
private fun DesignText(layer: DesignLayer, m: LockModel, u: Float) {
    val template = layer.s("text")
    val dynamic = template.contains('{')
    // 只有跟时间、进度、歌词有关的占位符才需要定时刷新；歌名、歌手这些跟着歌曲变就够了
    val ticking = dynamic && TickingTokens.any { template.contains(it) }
    val now by produceState(System.currentTimeMillis(), ticking) {
        while (ticking) {
            value = System.currentTimeMillis()
            delay(250)
        }
    }
    val context = LocalContext.current
    val battery by produceState(-1, template.contains("{battery}")) {
        while (template.contains("{battery}")) {
            val intent = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            value = if (level >= 0 && scale > 0) level * 100 / scale else -1
            delay(30_000)
        }
    }
    val raw = if (!dynamic) template else remember(template, now, battery, m.title, m.artist, m.album, m.lyrics) {
        val is24 = android.text.format.DateFormat.is24HourFormat(context)
        val position = m.playback.estimatedPosition()
        val index = m.lyrics.lineIndexAt(position + m.settings.lyricOffsetMs)
        template
            .replace("{time}", SimpleDateFormat(if (is24) "HH:mm" else "h:mm", Locale.CHINA).format(Date(now)))
            .replace("{date}", SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(now)))
            .replace("{weekday}", SimpleDateFormat("EEEE", Locale.CHINA).format(Date(now)))
            .replace("{title}", m.title)
            .replace("{artist}", m.artist)
            .replace("{album}", m.album)
            .replace("{lyric}", m.lyrics.lines.getOrNull(index)?.text.orEmpty())
            .replace("{next}", m.lyrics.lines.getOrNull(index + 1)?.text.orEmpty())
            .replace("{position}", designTime(position))
            .replace("{duration}", designTime(m.playback.durationMs))
            .replace("{translation}", m.lyrics.lines.getOrNull(index)?.translation.orEmpty())
            .replace("{percent}", if (m.playback.durationMs > 0) "${(position * 100 / m.playback.durationMs).coerceIn(0, 100)}%" else "0%")
            .replace("{hour}", SimpleDateFormat(if (is24) "HH" else "h", Locale.CHINA).format(Date(now)))
            .replace("{minute}", SimpleDateFormat("mm", Locale.CHINA).format(Date(now)))
            .replace("{second}", SimpleDateFormat("ss", Locale.CHINA).format(Date(now)))
            .replace("{year}", SimpleDateFormat("yyyy", Locale.CHINA).format(Date(now)))
            .replace("{month}", SimpleDateFormat("M", Locale.CHINA).format(Date(now)))
            .replace("{day}", SimpleDateFormat("d", Locale.CHINA).format(Date(now)))
            .replace("{battery}", if (battery >= 0) "$battery%" else "--")
    }
    val cased = if (layer.b("upper")) raw.uppercase(Locale.ROOT) else raw
    // 竖排：每个字一行
    val text = if (!layer.b("vertical")) cased else buildString {
        var i = 0
        while (i < cased.length) {
            val n = Character.charCount(cased.codePointAt(i))
            val piece = cased.substring(i, i + n)
            if (piece.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(piece)
            }
            i += n
        }
    }
    val density = LocalDensity.current
    val size = with(density) { (layer.f("size") * u).toSp() }
    val shadowColor = layer.color("shadow")
    val style = TextStyle(
        color = Color(layer.color("fill")),
        fontSize = size,
        lineHeight = size * layer.f("lineHeight"),
        fontFamily = fontOf(layer.s("font")),
        fontWeight = FontWeight(layer.i("weight").coerceIn(100, 900)),
        fontStyle = if (layer.b("italic")) FontStyle.Italic else FontStyle.Normal,
        letterSpacing = layer.f("tracking").em,
        textAlign = when (layer.s("align")) {
            "start" -> TextAlign.Start
            "end" -> TextAlign.End
            else -> TextAlign.Center
        },
        fontFeatureSettings = "tnum",
        shadow = if (shadowColor != 0L) Shadow(Color(shadowColor), Offset(layer.f("shadowX") * u, layer.f("shadowY") * u), layer.f("shadowBlur") * u) else null,
    )
    val brushText = layer.color("fill2") != 0L
    val mainStyle = if (brushText) style.copy(brush = Brush.linearGradient(listOf(Color(layer.color("fill")), Color(layer.color("fill2"))))) else style
    val vertical = layer.b("vertical")
    val alignment = when {
        vertical -> Alignment.Center
        layer.s("align") == "start" -> Alignment.CenterStart
        layer.s("align") == "end" -> Alignment.CenterEnd
        else -> Alignment.Center
    }
    val bg = layer.color("bgColor")
    val pad = with(density) { (layer.f("bgPad") * u).toDp() }
    val wrap = bg != 0L || vertical
    val inner = if (wrap) Modifier else Modifier.fillMaxWidth()
    val strokeWidth = layer.f("textStroke") * u
    // 文字框装得下几行就最多几行；只装得下一行的（歌名、歌手这类）不换行，太长就滚动显示，不会压到下面的图层
    val lineHeightPx = layer.f("size") * u * layer.f("lineHeight").coerceAtLeast(1f)
    val fitLines = if (vertical || text.contains('\n')) Int.MAX_VALUE
        else (layer.f("h") * u / lineHeightPx.coerceAtLeast(1f) + .25f).toInt().coerceAtLeast(1)
    val singleLine = fitLines == 1
    val reduceMotion = LocalReduceMotion.current
    // 文字不裁边：裁切会把带模糊的文字阴影切成一条灰黑色的长方形底。
    // 只有一行放不下、真的需要滚动时才套跑马灯，并且上下留出阴影的空间
    var overflows by remember(text, fitLines) { mutableStateOf(false) }
    val shadowPad = with(density) { (layer.f("shadowBlur") * u * 1.3f + abs(layer.f("shadowY")) * u + 2f).toDp() }
    val marquee = singleLine && overflows && !reduceMotion && !LocalStaticDesign.current
    val textMod = if (marquee) {
        inner.wrapContentHeight(unbounded = true)
            .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_800)
            .padding(vertical = shadowPad)
    } else inner
    val onLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = { result ->
        if (singleLine && !overflows && result.hasVisualOverflow) overflows = true
    }
    Box(Modifier.fillMaxSize(), contentAlignment = alignment) {
        Box(
            if (bg != 0L) Modifier.clip(RoundedCornerShape(pad * .8f)).background(Color(bg)).padding(horizontal = pad, vertical = pad * .5f) else inner,
        ) {
            if (strokeWidth > 0f) {
                Text(
                    text,
                    style = style.copy(color = Color(layer.color("textStrokeColor")), shadow = null, drawStyle = Stroke(strokeWidth * 2, join = StrokeJoin.Round)),
                    modifier = textMod, overflow = TextOverflow.Visible, maxLines = fitLines, softWrap = !singleLine,
                )
            }
            Text(text, style = mainStyle, modifier = textMod, overflow = TextOverflow.Visible, maxLines = fitLines, softWrap = !singleLine, onTextLayout = onLayout)
        }
    }
}

private fun designTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

// ------------------------------------------------------------ 歌词

@Composable
private fun DesignLyrics(layer: DesignLayer, m: LockModel, u: Float) {
    val density = LocalDensity.current
    val fade = with(density) { (layer.f("fade") * u).toDp() }
    // 设计器里字号按画布缩放；sp 值要换回“当前屏幕上的 dp”
    val sizeSp = layer.f("lyricSize") * u / density.density / density.fontScale
    LockLyricsPublic(
        m,
        Modifier.fillMaxSize(),
        align = layer.f("lyricAlign").coerceIn(.15f, .85f),
        fadeTop = fade,
        fadeBottom = fade,
        tint = if (layer.b("tintOn")) Color(layer.color("fill")) else null,
        glow = if (layer.b("glow")) Color(layer.color("fill")).copy(alpha = .6f) else null,
        fontSize = sizeSp,
        inset = 0f,
    )
}

// ------------------------------------------------------------ 进度条

@Composable
private fun DesignProgress(layer: DesignLayer, m: LockModel, u: Float, interactive: Boolean) {
    val duration = m.playback.durationMs
    val static = LocalStaticDesign.current
    val time = remember { mutableLongStateOf(0L) }
    LaunchedEffect(m.playback) {
        while (true) {
            withFrameNanos { }
            time.longValue = m.playback.estimatedPosition()
            if (!m.playback.isPlaying || static) break
        }
    }
    val played = Color(layer.color("fill"))
    val track = Color(layer.color("fill2"))
    val thick = layer.f("thickness") * u
    val style = layer.s("pstyle")
    val showTimes = layer.b("times") && style != "ring"
    // 时间文字每秒才变一次，不跟着逐帧的进度重组
    val shownSecond by remember { androidx.compose.runtime.derivedStateOf { time.longValue / 1000L } }
    Column(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxWidth().weight(1f).then(
                if (interactive) Modifier.pointerInput(duration) {
                    detectTapGestures { o -> if (duration > 0) m.seek((o.x / size.width * duration).toLong().coerceIn(0L, duration)) }
                } else Modifier,
            ),
        ) {
            val fraction = if (duration > 0) (time.longValue.toFloat() / duration).coerceIn(0f, 1f) else 0f
            when (style) {
                "ticks" -> {
                    val n = 60
                    val step = size.width / n
                    for (i in 0 until n) {
                        val x = step * (i + .5f)
                        val h = size.height * (.35f + .45f * abs(sin(i * 1.7f)))
                        drawLine(if ((i + .5f) / n <= fraction) played else track, Offset(x, center.y - h / 2), Offset(x, center.y + h / 2), thick.coerceAtMost(step * .7f), StrokeCap.Round)
                    }
                }
                "dots" -> {
                    val n = 24
                    val step = size.width / n
                    for (i in 0 until n) drawCircle(if ((i + .5f) / n <= fraction) played else track, thick, Offset(step * (i + .5f), center.y))
                }
                "ring" -> {
                    val s = minOf(size.width, size.height) - thick
                    val tl = Offset(center.x - s / 2, center.y - s / 2)
                    drawArc(track, 0f, 360f, false, tl, Size(s, s), style = Stroke(thick))
                    drawArc(played, -90f, 360f * fraction, false, tl, Size(s, s), style = Stroke(thick, cap = StrokeCap.Round))
                }
                else -> {
                    val y = center.y
                    drawLine(track, Offset(0f, y), Offset(size.width, y), thick, StrokeCap.Round)
                    drawLine(played, Offset(0f, y), Offset(size.width * fraction, y), thick, StrokeCap.Round)
                    drawCircle(played, thick * 1.4f, Offset(size.width * fraction, y))
                }
            }
        }
        if (showTimes) {
            val small = TextStyle(color = played.copy(alpha = .7f), fontSize = with(LocalDensity.current) { (11f * u).toSp() }, fontFeatureSettings = "tnum")
            Row(Modifier.fillMaxWidth()) {
                Text(designTime(shownSecond * 1000L), style = small)
                Spacer(Modifier.weight(1f))
                Text(designTime(duration), style = small)
            }
        }
    }
}

// ------------------------------------------------------------ 播放按钮

@Composable
private fun DesignControls(layer: DesignLayer, m: LockModel, u: Float, interactive: Boolean) {
    val fill = Color(layer.color("fill"))
    val icon = Color(layer.color("iconColor"))
    val style = layer.s("cstyle")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = minOf(maxHeight, maxWidth / 3)
        val small = big * .72f
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            DesignButton(Icons.Rounded.SkipPrevious, small, style, fill, icon, main = false, interactive) { m.previous() }
            DesignButton(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, big, style, fill, icon, main = true, interactive) { m.toggle() }
            DesignButton(Icons.Rounded.SkipNext, small, style, fill, icon, main = false, interactive) { m.next() }
        }
    }
}

@Composable
private fun DesignButton(
    vector: androidx.compose.ui.graphics.vector.ImageVector,
    size: androidx.compose.ui.unit.Dp,
    style: String,
    fill: Color,
    icon: Color,
    main: Boolean,
    interactive: Boolean,
    onClick: () -> Unit,
) {
    val filled = style == "filled" && main
    val outlined = style == "outline"
    Box(
        Modifier.size(size).clip(CircleShape)
            .then(if (filled) Modifier.background(fill) else Modifier)
            .then(if (style == "outline") Modifier.border(1.5.dp, fill, CircleShape) else Modifier)
            .then(if (style == "glass") Modifier.background(fill.copy(alpha = .18f)).border(.8.dp, fill.copy(alpha = .4f), CircleShape) else Modifier)
            .then(if (interactive) Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(vector, null, tint = if (filled) icon else fill, modifier = Modifier.fillMaxSize(if (outlined) .5f else .52f))
    }
}

private fun decodeDesignImage(path: String, maxEdge: Int): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
    return android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
}
