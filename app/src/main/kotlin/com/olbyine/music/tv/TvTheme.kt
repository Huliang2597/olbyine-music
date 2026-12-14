package com.olbyine.music.tv

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.AnimationSpec
import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay

/**
 * 电视版的颜色、尺寸和焦点组件。
 *
 * 性能原则（电视芯片普遍很弱）：
 * - 焦点反馈只改 graphicsLayer 的缩放和绘制阶段的底色，不触发重新布局，也不重组；
 * - 不用实时模糊、玻璃、阴影动画；
 * - 动画短（130~250ms）且用减速曲线，按键连按时不会拖泥带水。
 */
internal object TvColors {
    val Background = Color(0xFF0F1014)
    val Card = Color(0xFF23242B)
    val TextPrimary = Color(0xFFF4F4F6)
    val TextSecondary = Color(0xFFA0A0A8)
    val TextMuted = Color(0xFF6E6E76)
    val Focused = Color(0xFFF4F4F6)
    val OnFocused = Color(0xFF111114)
    val Idle = Color(0x1FFFFFFF)
}

/** 电视画面四周可能被裁掉（过扫描），重要内容都放在这个安全区里。 */
internal val TvSafeH = 58.dp
internal val TvSafeV = 28.dp

internal const val TV_FOCUS_MS = 130

/** 遥控器按键时发现屏幕上没有任何控件有焦点，这个数会加一，页面据此把焦点放回来。 */
val LocalTvRefocus = compositionLocalOf { 0 }

/** 可以被遥控器选中的块：选中时放大并换成浅色底。[content] 拿到是否选中，自己决定文字颜色。 */
@Composable
internal fun TvFocusable(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.06f,
    idleColor: Color = TvColors.Idle,
    focusedColor: Color = TvColors.Focused,
    requester: FocusRequester? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    label: String? = null,
    onClick: () -> Unit,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, tween(TV_FOCUS_MS + 40, easing = FastOutSlowInEasing), label = "tv-scale")
    val background by animateColorAsState(if (focused) focusedColor else idleColor, tween(TV_FOCUS_MS), label = "tv-bg")
    if (onFocusChange != null) LaunchedEffect(focused) { onFocusChange(focused) }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.shape = shape
                clip = true
            }
            .drawBehind { drawRect(background) }
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            // 给了文字说明时，里面的文字、图片不再各占一个无障碍节点。
            // 小米电视默认开着语音控制的无障碍服务，节点越多，每次滚动后比对无障碍树越慢。
            .then(if (label != null) Modifier.clearAndSetSemantics { contentDescription = label } else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) { content(focused) }
}

@Composable
internal fun TvIconButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    dim: Boolean = false,
    onClick: () -> Unit,
) {
    TvFocusable(modifier.size(size), CircleShape, 1.14f, requester = requester, label = label, onClick = onClick) { focused ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                icon, label, Modifier.size(size * .46f),
                tint = when {
                    focused -> TvColors.OnFocused
                    dim -> TvColors.TextPrimary.copy(alpha = .45f)
                    else -> TvColors.TextPrimary
                },
            )
        }
    }
}

@Composable
internal fun TvPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    TvFocusable(modifier, CircleShape, 1.07f, requester = requester, label = text, onClick = onClick) { focused ->
        val tint = if (focused) TvColors.OnFocused else TvColors.TextPrimary
        Row(Modifier.padding(horizontal = 26.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(22.dp), tint = tint)
                Spacer(Modifier.size(10.dp))
            }
            Text(text, color = tint, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** 一行文字；[scrolling] 为真且放不下时左右滚动，否则末尾省略。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvLine(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    scrolling: Boolean = false,
) {
    Text(
        text, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = 1, softWrap = false,
        overflow = if (scrolling) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = if (scrolling) modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_400, velocity = 38.dp) else modifier,
    )
}

/**
 * 列表滚动动画。滚动过程中每一帧都会重新设定目标，只能用弹簧（定时长的动画每帧从头开始，会变成一点点往前爬）。
 * 临界阻尼不回弹；停止阈值放到 1 像素，不拖尾巴。
 */
internal val TvScrollSpec: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 650f, visibilityThreshold = 1f)

/**
 * 焦点在屏幕里移动时列表完全不动；只有焦点控件离边缘不到 [margin]（占容器的比例）时才滚，
 * 而且只滚到刚好留出这段边距。这样按一下方向键不会整排或整页跟着滑，嵌套的列表也不会连着动。
 */
@OptIn(ExperimentalFoundationApi::class)
internal class TvEdgeScroll(private val margin: Float) : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = TvScrollSpec
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val gap = containerSize * margin
        val leading = offset - gap
        val trailing = offset + size + gap
        val result = when {
            leading >= 0f && trailing <= containerSize -> 0f
            size + gap * 2 > containerSize -> leading
            leading < 0f -> leading
            else -> trailing - containerSize
        }
        return result
    }
}

/** 竖着的页面：卡片下面还有标题、上面还有分区名，边距留大一些。 */
internal val TvPageScroll = TvEdgeScroll(.14f)

/** 横着的一排卡片：边距和页面左右安全区差不多。 */
internal val TvRowScroll = TvEdgeScroll(.06f)

/** 进页面时把焦点放到指定控件上；遥控器按键却发现没有焦点时（[LocalTvRefocus] 变化）再放一次。 */
@Composable
internal fun TvInitialFocus(requester: FocusRequester, key: Any? = Unit, focused: () -> Boolean) {
    val refocus = LocalTvRefocus.current
    LaunchedEffect(requester, key, refocus) {
        var tries = 0
        while (tries < 25 && !focused()) {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
            delay(40)
            tries++
        }
    }
}

/** 记住最后选中的卡片，从播放页或详情页回来时把焦点放回去。 */
internal class TvFocusMemory {
    var last: String? = null
    var restore by mutableStateOf<String?>(null)
    fun restoreLast() { restore = last }
}

@Composable
internal fun Modifier.tvRemembered(memory: TvFocusMemory, key: String): Modifier {
    val requester = remember { FocusRequester() }
    if (memory.restore == key) {
        LaunchedEffect(Unit) {
            repeat(10) {
                withFrameNanos { }
                if (runCatching { requester.requestFocus() }.isSuccess) {
                    memory.restore = null
                    return@LaunchedEffect
                }
            }
            memory.restore = null
        }
    }
    return this.focusRequester(requester).onFocusChanged { if (it.hasFocus) memory.last = key }
}

/** 从封面取一个压暗的主色：缩成 8×8 求平均。 */
internal fun tvTint(bitmap: Bitmap?): Color {
    if (bitmap == null) return Color(0xFF1C1D24)
    val small = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
    var r = 0f
    var g = 0f
    var b = 0f
    for (x in 0 until 8) for (y in 0 until 8) {
        val c = small.getPixel(x, y)
        r += (c shr 16 and 0xFF); g += (c shr 8 and 0xFF); b += (c and 0xFF)
    }
    if (small !== bitmap) small.recycle()
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((r / 64).toInt(), (g / 64).toInt(), (b / 64).toInt(), hsv)
    hsv[1] = (hsv[1] * 1.1f).coerceAtMost(.65f)
    hsv[2] = hsv[2].coerceIn(.16f, .3f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

internal fun tvQr(content: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

internal fun tvTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
