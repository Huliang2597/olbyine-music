package com.olbyine.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import com.olbyine.music.data.UiStyle
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.swipeBackExcluded
import io.github.neoruaa.glasmio.glass.DampedDragAnimation
import io.github.neoruaa.glasmio.glass.NativeControlLensStyle
import io.github.neoruaa.glasmio.glass.nativeControlLens
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
import kotlin.math.roundToInt

/** 系统的控件蓝，取自 iOS 27 / macOS 27 的开关 */
internal val IosBlue = Color(0xFF137CFE)

/** 界面是 iOS 27 的样子。「旧版控件」打开时保持 1.5.1 的样子，不算在内 */
@Composable
internal fun iosLook(): Boolean = LocalStyleSpec.current.let { it.style == UiStyle.IOS && !it.legacy }

/** 主题色是黑白时返回 null，控件用系统蓝 */
@Composable
internal fun colorfulPrimary(): Color? {
    val c = MaterialTheme.colorScheme.primary
    val spread = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
    return c.takeIf { spread > .12f }
}

/**
 * 控件「打开、选中、主要操作」用的颜色。iOS 风格的主题色是黑白的，文字和播放状态继续用黑白，
 * 只有控件用系统蓝；选了彩色主题时跟主题走。其他风格就是主题色。
 */
@Composable
internal fun controlAccent(): Color = if (iosLook()) colorfulPrimary() ?: IosBlue else MaterialTheme.colorScheme.primary

@Composable
internal fun onControlAccent(): Color =
    if (iosLook() && colorfulPrimary() == null) Color.White else MaterialTheme.colorScheme.onPrimary

/** 删除、退出这类操作的颜色。iOS 风格的 error 是黑白的，这里换成系统红 */
@Composable
internal fun destructiveColor(): Color = when {
    !iosLook() -> MaterialTheme.colorScheme.error
    MaterialTheme.colorScheme.background.luminance() < .5f -> Color(0xFFFF4245)
    else -> Color(0xFFFF383C)
}

/** 开关关闭时的底色，也是圆形小按钮的底色 */
@Composable
private fun controlGray(dark: Float, light: Float): Color =
    if (MaterialTheme.colorScheme.background.luminance() < .5f) Color.White.copy(alpha = dark) else Color.Black.copy(alpha = light)

@Composable
internal fun switchOffTrack(): Color = controlGray(.12f, .13f)

/**
 * iOS 27 的开关：63 × 28 的底、37 × 24 的滑块，按住时滑块抬起变成一块会折射的玻璃。
 * 尺寸、弹簧和折射都和 Glasmio 的 GlasmioSwitch 一致（Apache-2.0），那边关闭时的底色是写死的，所以在这里画。
 */
@Composable
internal fun IosSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val refracts = LocalGlassAppearance.current.usesRefraction
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val onTrack = controlAccent()
    val offTrack = switchOffTrack()
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val travel = with(LocalDensity.current) { 22.dp.toPx() }
    val scope = rememberCoroutineScope()
    val currentChecked by rememberUpdatedState(checked)
    val currentChange by rememberUpdatedState(onCheckedChange)
    var dragged by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    val motion = remember(scope, travel, ltr) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = fraction,
            valueRange = 0f..1f,
            visibilityThreshold = .001f,
            initialScale = 1f,
            pressedScale = 1.5f,
            onDragStarted = {},
            onDragStopped = {
                fraction = if (dragged) {
                    if (fraction >= .5f) 1f else 0f
                } else if (currentChecked) 0f else 1f
                dragged = false
                updateValue(fraction)
                currentChange(fraction == 1f)
            },
            onDrag = { _, amount ->
                dragged = dragged || amount.x != 0f
                val delta = amount.x / travel
                fraction = (if (ltr) fraction + delta else fraction - delta).coerceIn(0f, 1f)
                updateValue(fraction)
            },
            consumeGestures = true,
            horizontalDragOnly = true,
            onDragCancelled = {
                dragged = false
                fraction = if (currentChecked) 1f else 0f
                updateValue(fraction)
            },
            lensStyle = NativeControlLensStyle.SwitchThumb,
        )
    }
    LaunchedEffect(checked, motion) {
        dragged = false
        val target = if (checked) 1f else 0f
        if (target != fraction || target != motion.targetValue) {
            fraction = target
            // 点整行或者设置自己变了时，滑块只滑过去，不抬起
            motion.animateToValue(target, animatePress = false)
        }
    }

    val lifted by remember(motion) { derivedStateOf { motion.pressProgress > .0001f } }
    // 抬起的滑块比底高，上下会照到开关外面，那里要是卡片的颜色
    val around = cardColor().compositeOver(MaterialTheme.colorScheme.background)
    val aroundPaint = remember(around) {
        val clip = android.graphics.Rect()
        val paint: DrawScope.() -> Unit = {
            if (drawContext.canvas.nativeCanvas.getClipBounds(clip)) drawRect(
                around,
                Offset(clip.left.toFloat(), clip.top.toFloat()),
                Size(clip.width().toFloat(), clip.height().toFloat()),
            )
        }
        paint
    }
    val aroundFill = rememberCanvasBackdrop(aroundPaint)
    val track = rememberLayerBackdrop()
    val behindThumb = rememberCombinedBackdrop(aroundFill, track)
    val resting = remember(motion) {
        Modifier.graphicsLayer {
            val speed = motion.velocity / 50f
            scaleX = 1f / (1f - (speed * .75f).coerceIn(-.2f, .2f))
            scaleY = 1f - (speed * .25f).coerceIn(-.2f, .2f)
        }.background(Color.White, Capsule())
    }
    val glass = remember(behindThumb, motion, dark, onTrack) {
        Modifier.drawPlainBackdrop(
            backdrop = behindThumb,
            shape = { Capsule() },
            effects = {
                nativeControlLens(
                    style = NativeControlLensStyle.SwitchThumb,
                    liftProgress = motion.pressProgress,
                    isDark = dark,
                    tint = onTrack,
                )
            },
            layerBlock = {
                val speed = motion.velocity / 50f
                scaleX = 1f / (1f - (speed * .75f).coerceIn(-.2f, .2f))
                scaleY = 1f - (speed * .25f).coerceIn(-.2f, .2f)
            },
        )
    }
    Box(
        modifier
            .swipeBackExcluded()
            .size(63.dp, 28.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                stateDescription = if (checked) "开" else "关"
                onClick { currentChange(!currentChecked); true }
            }
            .then(motion.modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .then(if (refracts && lifted) Modifier.layerBackdrop(track, reuseContent = true) else Modifier)
                .size(63.dp, 28.dp)
                .drawBehind {
                    drawRoundRect(lerp(offTrack, onTrack, motion.value.coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height / 2f))
                },
        )
        Box(
            Modifier
                .graphicsLayer {
                    val inset = 2.dp.toPx()
                    val x = inset + travel * motion.value
                    translationX = if (ltr) x else -x
                }
                .size(37.dp, 24.dp)
                .switchLens { if (refracts) motion.pressProgress else 0f }
                .then(if (refracts && lifted) glass else resting),
        )
    }
}

/** 抬起时把滑块真正变大，占的位置不变 */
private fun Modifier.switchLens(lift: () -> Float): Modifier = layout { measurable, constraints ->
    val restWidth = constraints.maxWidth
    val restHeight = constraints.maxHeight
    val progress = lift()
    val width = (restWidth * (1f + (58f / 37f - 1f) * progress)).roundToInt().coerceAtLeast(1)
    val height = (restHeight * (1f + (38.333333f / 24f - 1f) * progress)).roundToInt().coerceAtLeast(1)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(restWidth, restHeight) { placeable.place((restWidth - width) / 2, (restHeight - height) / 2) }
}

/** 灰色小圆底，里面放 ⌃⌄、? 或左右箭头 */
@Composable
internal fun IosRoundGray(size: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).background(controlGray(.10f, .07f)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun UpDownChevrons() {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.size(9.dp, 14.dp).drawBehind {
            val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val edge = stroke.width / 2f
            val rise = 3.6.dp.toPx()
            val path = Path().apply {
                moveTo(edge, edge + rise)
                lineTo(size.width / 2f, edge)
                lineTo(size.width - edge, edge + rise)
                moveTo(edge, size.height - edge - rise)
                lineTo(size.width / 2f, size.height - edge)
                lineTo(size.width - edge, size.height - edge - rise)
            }
            drawPath(path, ink, style = stroke)
        },
    )
}

/**
 * 一行多选一：左边标题，右边是当前的值和 ⌃⌄，点整行弹出液态菜单，选中的前面打勾。
 * 菜单从 ⌃⌄ 那个圆里长出来。
 */
@Composable
internal fun <T> IosOptionRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "",
    icon: (@Composable () -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    titleStyle: TextStyle = MaterialTheme.typography.titleSmall,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val value = options.firstOrNull { it.first == selected }?.second.orEmpty()
    Row(
        modifier.fillMaxWidth()
            .clickable(role = Role.DropdownList) { open = true }
            .semantics { stateDescription = value }
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = titleStyle, color = titleColor)
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        AnimatedContent(
            value,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false) },
            contentAlignment = Alignment.CenterEnd,
            label = "option-value",
        ) { shown ->
            Text(
                shown,
                Modifier.widthIn(max = 148.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface.copy(alpha = .86f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        IosRoundGray(26.dp) {
            UpDownChevrons()
            OlbyineDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (option, label) ->
                    GlassMenuItem(label, { open = false; onSelect(option) }, selected = option == selected)
                }
            }
        }
    }
}

/** 列表里单选的那个对勾 */
@Composable
internal fun IosCheckMark(visible: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(22.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible,
            enter = fadeIn(tween(OlbyineTokens.Motion.quickMs)) + scaleIn(appleSpring(response = .24f), initialScale = .5f),
            exit = fadeOut(tween(100)) + scaleOut(tween(100, easing = OlbyineTokens.Motion.easeOut), targetScale = .5f),
        ) { StyledIcon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = controlAccent()) }
    }
}
