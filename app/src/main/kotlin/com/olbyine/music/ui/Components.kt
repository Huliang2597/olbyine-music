package com.olbyine.music.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.olbyine.music.data.Track
import com.olbyine.music.playback.PlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal fun Modifier.pressable(
    enabled: Boolean = true,
    pressedScale: Float = .9f,
    label: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val haptics = rememberHaptics()
    this
        .graphicsLayer {
            val scale = 1f - (1f - pressedScale) * press.value
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClickLabel = label,
            role = Role.Button,
            onClick = { haptics.click(com.olbyine.music.data.HapticArea.MENUS); onClick() },
        )
}

internal val LocalGlassSource = staticCompositionLocalOf<BackdropSource?> { null }

@Composable
internal fun controlGlass(corner: Dp, accent: Color? = null): GlassStyle? {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    if (LocalOnGlass.current) return null
    return when (LocalStyleSpec.current.style) {
        com.olbyine.music.data.UiStyle.MATERIAL -> null
        com.olbyine.music.data.UiStyle.IOS -> GlassStyle(
            cornerRadius = corner,
            blur = 6.dp,
            tint = accent?.let { it.copy(alpha = it.alpha * .82f) } ?: if (dark) Color.White.copy(alpha = .10f) else Color.White.copy(alpha = .38f),
            saturation = 1.5f,
            contrast = 1.1f,
            lens = true,
            refractionHeight = (corner * .55f).coerceAtMost(16.dp),
            refractionAmount = 14.dp,
            depthEffect = true,
            highlight = Color.White.copy(alpha = if (dark) .5f else .85f),
            highlightWidth = .8.dp,
            shadow = 6.dp,
            fallback = accent ?: colors.surfaceContainerHigh,
            accent = accent,
        )
        else -> GlassStyle(
            cornerRadius = corner,
            blur = 20.dp,
            tint = accent?.let { it.copy(alpha = it.alpha * .88f) } ?: colors.surfaceContainerHigh.copy(alpha = if (dark) .55f else .62f),
            saturation = 1.6f,
            highlight = Color.White.copy(alpha = if (dark) .14f else .5f),
            shadow = 4.dp,
            fallback = accent ?: colors.surfaceContainerHigh,
        )
    }
}

@Composable
internal fun Modifier.controlSurface(style: GlassStyle, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val source = LocalGlassSource.current
    if (source != null) return this.glass(source, style)
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val tuned = style.tuned(LocalGlassTuning.current, dark)
    return this
        .then(if (tuned.shadow > 0.dp) Modifier.shadow(tuned.shadow, shape, clip = false, ambientColor = Color.Black.copy(alpha = .3f), spotColor = Color.Black.copy(alpha = .3f)) else Modifier)
        .clip(shape)
        .background(tuned.tint)
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .10f else .26f), Color.Transparent)))
        .lightRim(shape, tuned.highlight.alpha.coerceAtLeast(if (dark) .32f else .6f))
}

@Composable
internal fun OlbyineIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    container: Color? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
) {
    val uiStyle = LocalStyleSpec.current.style
    val burst = rememberHeartBurst(icon)
    val alpha by animateFloatAsState(if (enabled) 1f else .38f, tween(OlbyineTokens.Motion.quickMs), label = "icon-enabled")
    if (container == null && LocalGlasmio.current && !LocalOnGlass.current) {
        GlasmioPressable(
            onClick = onClick,
            modifier = modifier.size(size).drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            source = controlGlassSource(),
            enabled = enabled,
            fill = MaterialTheme.colorScheme.surfaceContainerHigh,
            circle = true,
        ) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    if (container == null && miuixStyle()) {
        MiuixIcon(
            onClick,
            modifier.drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            size, enabled,
        ) { IconSwap(icon, contentDescription, iconSize * 1.12f, tint) }
        return
    }
    if (container == null && couiStyle()) {
        CouiPlainIcon(
            onClick,
            modifier.drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            size, enabled,
        ) { IconSwap(icon, contentDescription, iconSize * 1.12f, tint) }
        return
    }
    if (uiStyle != com.olbyine.music.data.UiStyle.MATERIAL && container == null) {
        val haptics = rememberHaptics()
        val interaction = remember { MutableInteractionSource() }
        val press = rememberPressProgress(interaction)
        Box(
            modifier
                .size(size)
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = androidx.compose.ui.semantics.Role.Button) {
                    haptics.click(com.olbyine.music.data.HapticArea.MENUS)
                    onClick()
                }
                .drawBehind { drawHeartBurst(burst.value, tint) }
                .graphicsLayer { this.alpha = alpha * (1f - .6f * press.value) },
            contentAlignment = Alignment.Center,
        ) {
            IconSwap(icon, contentDescription, iconSize * 1.12f, tint)
        }
        return
    }
    val glass = controlGlass(size / 2, accent = container?.let { if (uiStyle == com.olbyine.music.data.UiStyle.IOS) MaterialTheme.colorScheme.onSurface else it })
    if (glass != null && LocalGlasmio.current) {
        GlasmioPressable(
            onClick = onClick,
            modifier = modifier.size(size).drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            source = controlGlassSource(),
            enabled = enabled,
            accent = glass.accent,
            circle = true,
        ) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    // 播放页开了玻璃按钮时仍用玻璃，其它地方用库里的
    if (glass == null && miuixStyle()) {
        MiuixIcon(
            onClick,
            modifier.drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            size, enabled, container ?: MaterialTheme.colorScheme.surfaceContainerHigh,
        ) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    if (glass == null && couiStyle()) {
        CouiRoundIcon(
            onClick,
            modifier.drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            size, enabled, container ?: MaterialTheme.colorScheme.surfaceContainerHigh,
        ) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    Box(
        modifier
            .size(size)
            .pressable(enabled = enabled, label = contentDescription, onClick = onClick)
            .drawBehind { drawHeartBurst(burst.value, tint) }
            .then(
                if (glass != null) Modifier.controlSurface(glass, CircleShape)
                else Modifier.clip(CircleShape).background(container ?: MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            .clip(CircleShape)
            .graphicsLayer { this.alpha = alpha },
        contentAlignment = Alignment.Center,
    ) {
        IconSwap(icon, contentDescription, iconSize, tint)
    }
}
@Composable
internal fun GhostIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    /** 顶栏、播放页上单独放着的按钮用玻璃；列表行里的不用 */
    glass: Boolean = false,
) {
    val burst = rememberHeartBurst(icon)
    val alpha by animateFloatAsState(if (enabled) 1f else .38f, tween(OlbyineTokens.Motion.quickMs), label = "icon-enabled")
    if (glass && LocalGlasmio.current && !LocalOnGlass.current) {
        GlasmioPressable(
            onClick = onClick,
            modifier = modifier.size(size).drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            source = controlGlassSource(),
            enabled = enabled,
            fill = MaterialTheme.colorScheme.surfaceContainerHigh,
            circle = true,
        ) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    if (miuixStyle()) {
        MiuixIcon(
            onClick,
            modifier.drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha },
            size, enabled,
        ) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    if (couiStyle()) {
        val look = modifier.drawBehind { drawHeartBurst(burst.value, tint) }.graphicsLayer { this.alpha = alpha }
        if (glass && !LocalOnGlass.current) CouiRoundIcon(onClick, look, size, enabled, tint.copy(alpha = .09f)) { IconSwap(icon, contentDescription, iconSize, tint) }
        else CouiPlainIcon(onClick, look, size, enabled) { IconSwap(icon, contentDescription, iconSize, tint) }
        return
    }
    Box(
        modifier
            .size(size)
            .drawBehind { drawHeartBurst(burst.value, tint) }
            .clip(CircleShape)
            .pressable(enabled = enabled, label = contentDescription, onClick = onClick)
            .graphicsLayer { this.alpha = alpha },
        contentAlignment = Alignment.Center,
    ) {
        IconSwap(icon, contentDescription, iconSize, tint)
    }
}

@Composable
internal fun IconSwap(icon: ImageVector, contentDescription: String?, iconSize: Dp, tint: Color) {
    val animatedTint by androidx.compose.animation.animateColorAsState(tint, tween(OlbyineTokens.Motion.standardMs), label = "icon-tint")
    val styled = styledVector(icon)
    val swap = rememberSwap(styled)
    if (swap == null) {
        Icon(styled, contentDescription, Modifier.size(iconSize), tint = animatedTint)
        return
    }
    val reduce = LocalReduceMotion.current
    rememberTransition(swap, label = "icon-swap").AnimatedContent(
        transitionSpec = {
            val heart = targetState == Icons.Rounded.Favorite || glyphOf(targetState)?.first == GlyphKey.HEART_ON
            val enterSpring = if (heart) androidx.compose.animation.core.spring<Float>(dampingRatio = .62f, stiffness = 700f)
            else appleSpring(response = .18f)
            (fadeIn(tween(110, easing = OlbyineTokens.Motion.easeOut)) + scaleIn(initialScale = if (heart) .4f else .6f, animationSpec = enterSpring))
                .togetherWith(fadeOut(tween(70)) + scaleOut(targetScale = .6f, animationSpec = tween(100, easing = OlbyineTokens.Motion.easeOut)))
                .using(SizeTransform(clip = false))
        },
        contentAlignment = Alignment.Center,
    ) { shown ->
        val changing = transition.currentState == androidx.compose.animation.EnterExitState.PreEnter
        val strokes = remember(shown) { strokePathNames(shown) }
        val drawOn = strokes.isNotEmpty() && changing && !reduce
        val drawn = remember { androidx.compose.animation.core.Animatable(if (drawOn) 0f else 1f) }
        LaunchedEffect(Unit) { if (drawn.value < 1f) drawn.animateTo(1f, tween(220, easing = OlbyineTokens.Motion.easeOut)) }
        if (drawn.value < 1f) {
            val progress = drawn.value
            val config = remember(progress) {
                object : androidx.compose.ui.graphics.vector.VectorConfig {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T> getOrDefault(property: androidx.compose.ui.graphics.vector.VectorProperty<T>, defaultValue: T): T =
                        if (property == androidx.compose.ui.graphics.vector.VectorProperty.TrimPathEnd) progress as T else defaultValue
                }
            }
            val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(
                defaultWidth = shown.defaultWidth,
                defaultHeight = shown.defaultHeight,
                viewportWidth = shown.viewportWidth,
                viewportHeight = shown.viewportHeight,
                name = shown.name,
                tintColor = animatedTint,
                autoMirror = shown.autoMirror,
            ) { _, _ -> androidx.compose.ui.graphics.vector.RenderVectorGroup(shown.root, strokes.associateWith { config }) }
            Icon(painter, contentDescription, Modifier.size(iconSize).then(morphBlur()), tint = animatedTint)
        } else {
            Icon(shown, contentDescription, Modifier.size(iconSize).then(morphBlur()), tint = animatedTint)
        }
    }
}
@Composable
internal fun rememberHeartBurst(icon: ImageVector): State<Float> {
    // 只有爱心会迸发，其他图标不用陪着跑
    if (icon != Icons.Rounded.Favorite && icon != Icons.Rounded.FavoriteBorder) return NoBurst
    val burst = remember { androidx.compose.animation.core.Animatable(1f) }
    val previous = remember { arrayOf(icon) }
    val enabled = playerFx(com.olbyine.music.data.PlayerFx.HEART_BURST)
    LaunchedEffect(icon) {
        val was = previous[0]
        previous[0] = icon
        if (enabled && was == Icons.Rounded.FavoriteBorder &&
            icon == Icons.Rounded.Favorite
        ) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(640, easing = androidx.compose.animation.core.LinearEasing))
        }
    }
    return burst.asState()
}

private val NoBurst = object : State<Float> {
    override val value = 1f
}

internal enum class PillStyle { FILLED, TONAL, OUTLINED }

private class PillLook(
    val fill: Color,
    val border: Color,
    val content: Color,
    val cornerFraction: Float,
    val pressScale: Float,
    val pressDim: Float,
    val pressVeil: Color,
    val sheen: Boolean,
    val shadow: Dp,
    val shadowColor: Color,
    val morph: Boolean,
    val weight: FontWeight,
)

@Composable
private fun pillLook(style: PillStyle): PillLook {
    val ui = LocalStyleSpec.current.style
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val clear = Color.Transparent
    return when (ui) {
        com.olbyine.music.data.UiStyle.IOS -> when (style) {
            PillStyle.FILLED -> PillLook(controlAccent(), clear, onControlAccent(), .5f, .97f, .75f, clear, false, 0.dp, clear, false, FontWeight.SemiBold)
            PillStyle.TONAL -> PillLook(if (dark) Color(0xFF2C2C2E) else Color.White, if (dark) Color.White.copy(alpha = .10f) else Color.Black.copy(alpha = .07f), colors.onSurface, .5f, .97f, .7f, clear, false,
                if (dark) 0.dp else 3.dp, Color.Black.copy(alpha = .10f), false, FontWeight.SemiBold)
            PillStyle.OUTLINED -> PillLook(clear, colors.outline, colors.primary, .5f, .97f, .7f, clear, false, 0.dp, clear, false, FontWeight.SemiBold)
        }
        com.olbyine.music.data.UiStyle.COLOROS -> when (style) {
            PillStyle.FILLED -> PillLook(colors.primary, clear, colors.onPrimary, .5f, .94f, 1f, Color.Black.copy(alpha = .08f), false,
                if (dark) 0.dp else 10.dp, colors.primary.copy(alpha = .45f), false, FontWeight.Medium)
            PillStyle.TONAL -> PillLook(colors.primary.copy(alpha = if (dark) .20f else .11f), clear, colors.primary, .5f, .94f, 1f, colors.primary.copy(alpha = .08f), false, 0.dp, clear, false, FontWeight.Medium)
            // COUI 没有描边按钮，次要操作是一块中性的浅底
            PillStyle.OUTLINED -> if (couiStyle()) PillLook(colors.onSurface.copy(alpha = if (dark) .10f else .07f), clear, colors.onSurface, .5f, .94f, 1f, clear, false, 0.dp, clear, false, FontWeight.Medium)
            else PillLook(clear, colors.primary.copy(alpha = .55f), colors.primary, .5f, .94f, 1f, colors.primary.copy(alpha = .06f), false, 0.dp, clear, false, FontWeight.Medium)
        }
        com.olbyine.music.data.UiStyle.HYPEROS -> when (style) {
            PillStyle.FILLED -> PillLook(colors.primary, clear, colors.onPrimary, .34f, .97f, 1f, Color.Black.copy(alpha = .12f), false, 0.dp, clear, false, FontWeight.SemiBold)
            PillStyle.TONAL -> PillLook(if (LocalOnGlass.current) colors.onSurface.copy(alpha = if (dark) .12f else .07f) else colors.surfaceContainerHigh, clear, colors.onSurface, .34f, .97f, 1f, Color.Black.copy(alpha = if (dark) .2f else .06f), false, 0.dp, clear, false, FontWeight.SemiBold)
            PillStyle.OUTLINED -> PillLook(clear, colors.outline, colors.onSurface, .34f, .97f, 1f, Color.Black.copy(alpha = .05f), false, 0.dp, clear, false, FontWeight.SemiBold)
        }
        com.olbyine.music.data.UiStyle.MATERIAL -> when (style) {
            PillStyle.FILLED -> PillLook(colors.primary, clear, colors.onPrimary, .5f, 1f, 1f, clear, false, 0.dp, clear, true, FontWeight.Medium)
            PillStyle.TONAL -> PillLook(colors.secondaryContainer, clear, colors.onSecondaryContainer, .5f, 1f, 1f, clear, false, 0.dp, clear, true, FontWeight.Medium)
            PillStyle.OUTLINED -> PillLook(clear, colors.outline, colors.primary, .5f, 1f, 1f, clear, false, 0.dp, clear, true, FontWeight.Medium)
        }
    }
}

@Composable
internal fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.FILLED,
    enabled: Boolean = true,
    height: Dp = 42.dp,
    horizontalPadding: Dp = 18.dp,
    /** 正在忙时显示的字。iOS 风格下换成小菊花，按钮大小不变 */
    busyText: String? = null,
) {
    val spinning = busyText != null && LocalGlasmio.current
    val look = pillLook(style)
    val material = LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val alpha by animateFloatAsState(if (enabled || spinning) 1f else .4f, tween(OlbyineTokens.Motion.quickMs), label = "pill-enabled")
    val fill by animateColorAsState(look.fill, tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut), label = "pill-fill")
    val border by animateColorAsState(look.border, tween(OlbyineTokens.Motion.standardMs), label = "pill-border")
    val contentColor by animateColorAsState(look.content, tween(OlbyineTokens.Motion.standardMs), label = "pill-content")
    val radius = height * look.cornerFraction
    val shadowColor = look.shadowColor
    val label: @Composable () -> Unit = {
        AnimatedContent(
            targetState = (if (spinning) text else busyText ?: text) to icon,
            transitionSpec = {
                (fadeIn(tween(180, easing = OlbyineTokens.Motion.easeOut)) + scaleIn(initialScale = .9f, animationSpec = tween(200, easing = OlbyineTokens.Motion.easeOut)))
                    .togetherWith(fadeOut(tween(90)))
                    .using(SizeTransform(clip = false) { _, _ -> OlbyineMotion.resize })
            },
            contentAlignment = Alignment.Center,
            label = "pill-label",
        ) { (shownText, shownIcon) ->
            Row(Modifier.then(morphBlur()), verticalAlignment = Alignment.CenterVertically) {
                if (shownIcon != null) {
                    StyledIcon(shownIcon, null, Modifier.size(19.dp), tint = contentColor)
                    Spacer(Modifier.width(7.dp))
                }
                Text(shownText, style = MaterialTheme.typography.labelLarge.copy(fontWeight = look.weight), color = contentColor, maxLines = 1)
            }
        }
    }
    // 主按钮是带主题色的玻璃，其它是透明玻璃；已经在玻璃面板上时不再叠一层，用半透明底
    if (LocalGlasmio.current) {
        val filled = style == PillStyle.FILLED
        val onGlass = LocalOnGlass.current
        GlasmioPressable(
            onClick = onClick,
            modifier = modifier.height(height).graphicsLayer { this.alpha = alpha },
            source = controlGlassSource(),
            enabled = enabled,
            accent = if (filled && !onGlass) fill else null,
            fill = if (filled) fill else if (onGlass) MaterialTheme.colorScheme.onSurface.copy(alpha = .12f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        ) { Box(Modifier.padding(horizontal = horizontalPadding)) { BusyLabel(spinning, contentColor, busyText ?: text) { label() } } }
        return
    }
    if (miuixStyle()) {
        MiuixPressable(onClick, modifier.graphicsLayer { this.alpha = alpha }, height, fill, enabled, horizontalPadding, border) { label() }
        return
    }
    if (couiStyle()) {
        CouiPressable(onClick, modifier.graphicsLayer { this.alpha = alpha }, height, fill, contentColor, enabled, horizontalPadding, primary = style == PillStyle.FILLED) { label() }
        return
    }
    Row(
        modifier
            .height(height)
            .graphicsLayer {
                val p = press.value
                val s = 1f - (1f - look.pressScale) * p
                scaleX = s
                scaleY = s
                this.alpha = alpha * (1f - (1f - look.pressDim) * p)
                val r = radius.toPx().let { if (look.morph) it - it * .5f * p else it }
                shape = RoundedCornerShape(r)
                clip = true
                if (look.shadow > 0.dp && enabled) {
                    shadowElevation = look.shadow.toPx() * (1f - .5f * p)
                    ambientShadowColor = shadowColor
                    spotShadowColor = shadowColor
                }
            }
            .drawBehind {
                drawRect(fill)
                if (look.sheen) {
                    drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = .20f), .55f to Color.Transparent))
                }
            }
            .then(
                if (border.alpha > 0f) {
                    Modifier.border(
                        1.dp,
                        if (look.sheen) Brush.verticalGradient(listOf(border, border.copy(alpha = border.alpha * .15f))) else androidx.compose.ui.graphics.SolidColor(border),
                        RoundedCornerShape(radius),
                    )
                } else Modifier,
            )
            .drawWithContent {
                drawContent()
                val veil = look.pressVeil
                if (veil.alpha > 0f) drawRect(veil.copy(alpha = veil.alpha * press.value))
            }
            .clickable(
                interactionSource = interaction,
                indication = if (material) androidx.compose.foundation.LocalIndication.current else null,
                enabled = enabled,
                role = Role.Button,
            ) { haptics.click(com.olbyine.music.data.HapticArea.MENUS); onClick() }
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) { label() }
}

@Composable
internal fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    insetStatusBar: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    if (miuixStyle() || couiStyle()) {
        VendorHeader(title, subtitle, insetStatusBar, actions = actions)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (insetStatusBar) Modifier.statusBarsPadding() else Modifier)
            .padding(start = OlbyineTokens.Spacing.page, end = 16.dp, top = 18.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}

@Composable
internal fun Overline(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    /** 大标题上面那行小字，不是列表的分组名 */
    eyebrow: Boolean = false,
) {
    when {
        miuixStyle() -> top.yukonga.miuix.kmp.basic.SmallTitle(text, modifier, color, PaddingValues(0.dp))
        couiStyle() -> com.itos.coui.text.Text(modifier, text, com.itos.coui.text.CouiTextKind.GroupTitle, color,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        !eyebrow && iosLook() -> Text(
            text, modifier, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        else -> Text(text.uppercase(), modifier, style = OverlineStyle, color = color, maxLines = 1)
    }
}

@Composable
internal fun <T> PillTabs(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = OlbyineTokens.Spacing.page),
    couiBackdrop: com.itos.coui.backdrop.CouiBackdrop? = null,
) {
    if (miuixStyle()) {
        MiuixTabs(items, selected, onSelect, modifier, contentPadding)
        return
    }
    if (couiStyle()) {
        CouiTabs(items, selected, onSelect, modifier, contentPadding, couiBackdrop) {
            PillTabsRow(items, selected, onSelect, modifier, contentPadding)
        }
        return
    }
    PillTabsRow(items, selected, onSelect, modifier, contentPadding)
}

/** 左右可以滑的一排标签 */
@Composable
private fun <T> PillTabsRow(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val reduce = LocalReduceMotion.current
    val bounds = remember { androidx.compose.runtime.mutableStateMapOf<Int, Pair<Float, Float>>() }
    val selectedIndex = items.indexOfFirst { it.first == selected }
    val indicatorX = remember { androidx.compose.animation.core.Animatable(0f) }
    val indicatorW = remember { androidx.compose.animation.core.Animatable(0f) }
    var settled by remember { mutableStateOf(false) }
    val target = bounds[selectedIndex]
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(selectedIndex, target) {
        val (x, width) = target ?: return@LaunchedEffect
        if (!settled || reduce) {
            indicatorX.snapTo(x)
            indicatorW.snapTo(width)
            settled = true
        } else {
            launch { indicatorX.animateTo(x, OlbyineMotion.glide) }
            launch { indicatorW.animateTo(width, OlbyineMotion.glide) }
        }
        val viewport = scroll.viewportSize.toFloat()
        if (viewport > 0f) {
            val start = x - edge
            val end = x + width + edge - viewport
            when {
                start < scroll.value -> scroll.animateScrollTo(start.toInt().coerceAtLeast(0))
                end > scroll.value -> scroll.animateScrollTo(end.toInt().coerceAtMost(scroll.maxValue))
            }
        }
    }
    val dark = colors.background.luminance() < .5f
    val coui = couiStyle()
    val track = if (coui) colors.onSurface.copy(alpha = if (dark) .12f else .06f) else colors.surfaceContainerHigh
    // 液态玻璃、COUI：整条是一块底板，选中的那格是里面滑动的亮块
    val liquid = LocalGlasmio.current || coui
    val ink = when {
        coui -> Color.White.copy(alpha = if (dark) .20f else .70f)
        liquid -> colors.onBackground.copy(alpha = if (dark) .20f else .12f)
        else -> colors.onBackground
    }
    Row(
        (if (liquid) modifier.padding(contentPadding).glassPlate(track).horizontalScroll(scroll).padding(3.dp)
        else modifier.horizontalScroll(scroll).padding(contentPadding))
            .drawBehind {
                val radius = CornerRadius(size.height / 2f)
                if (!liquid) for (index in items.indices) {
                    val (x, width) = bounds[index] ?: continue
                    drawRoundRect(track, topLeft = Offset(x, 0f), size = Size(width, size.height), cornerRadius = radius)
                }
                val shown = if (settled) indicatorX.value to indicatorW.value else target
                if (shown != null && selectedIndex >= 0) {
                    drawRoundRect(ink, topLeft = Offset(shown.first, 0f), size = Size(shown.second, size.height), cornerRadius = radius)
                }
            },
        horizontalArrangement = Arrangement.spacedBy(if (liquid) 0.dp else 8.dp),
    ) {
        items.forEachIndexed { index, (key, label) ->
            val isSelected = key == selected
            val foreground by animateColorAsState(
                if (isSelected) (if (liquid) colors.onBackground else colors.background) else colors.onSurfaceVariant,
                tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut),
                label = "tab-fg",
            )
            Box(
                Modifier
                    .height(if (liquid) 34.dp else 36.dp)
                    .onPlaced { bounds[index] = it.positionInParent().x to it.size.width.toFloat() }
                    .clip(CircleShape)
                    .clickable(role = Role.Tab) { haptics.tick(com.olbyine.music.data.HapticArea.MENUS); onSelect(key) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = foreground, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun Badge(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, filled: Boolean = false) {
    val label: @Composable () -> Unit = {
        // 地方不够时不换行（换行会把后半截藏掉，只剩个空壳），而是把字号一点点缩到放得下
        val base = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp)
        var shrink by remember(text) { mutableStateOf(1f) }
        Text(
            text,
            style = if (shrink < 1f) base.copy(fontSize = base.fontSize * shrink, letterSpacing = base.letterSpacing * shrink) else base,
            color = color,
            maxLines = 1,
            softWrap = false,
            onTextLayout = { if (it.didOverflowWidth && shrink > .62f) shrink = (shrink - .06f).coerceAtLeast(.62f) },
        )
    }
    val shape = if (miuixStyle() || couiStyle()) CircleShape else RoundedCornerShape(6.dp)
    val frame = if (filled) modifier else modifier.border(1.dp, color.copy(alpha = .45f), shape)
    val fill = if (filled) color.copy(alpha = .16f) else Color.Transparent
    if (miuixStyle()) {
        top.yukonga.miuix.kmp.basic.Badge(modifier = frame, containerColor = fill, contentColor = color) { label() }
    } else {
        Box(frame.clip(shape).background(fill).padding(horizontal = if (couiStyle()) 8.dp else 6.dp, vertical = 1.5.dp)) {
            label()
        }
    }
}

@Composable
private fun SlideFade(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)) + androidx.compose.animation.slideInHorizontally(tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut)) { it / 12 },
        exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + androidx.compose.animation.slideOutHorizontally(tween(OlbyineTokens.Motion.quickMs, easing = OlbyineTokens.Motion.easeOut)) { it / 12 },
    ) { content() }
}

@Composable
internal fun OlbyineSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null,
    /** 放在放大镜和文字之间，只有 iOS 风格用 */
    token: (@Composable () -> Unit)? = null,
) {
    if (miuixStyle()) {
        MiuixSearch(value, onValueChange, placeholder, modifier, onSubmit)
        return
    }
    if (couiStyle()) {
        CouiSearch(value, onValueChange, placeholder, modifier, onSubmit)
        return
    }
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // iOS 的搜索框聚焦时不描边，只有光标是蓝的
    val rim by animateColorAsState(if (focused && !iosLook()) colors.primary.copy(alpha = .55f) else colors.primary.copy(alpha = 0f), tween(OlbyineTokens.Motion.standardMs), label = "search-rim")
    val glyph by animateColorAsState(if (focused) colors.primary else colors.onSurfaceVariant, tween(OlbyineTokens.Motion.standardMs), label = "search-glyph")
    val shape = if (LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.HYPEROS) RoundedCornerShape(16.dp) else CircleShape
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value, focused) {
        val laggingEcho = value.isNotEmpty() && value.length < field.text.length && field.text.startsWith(value)
        if (!focused && !laggingEcho && value != field.text) field = TextFieldValue(value, TextRange(value.length))
    }
    BasicTextField(
        value = field,
        onValueChange = { next ->
            field = next
            if (next.text != value) onValueChange(next.text)
        },
        modifier = modifier,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(controlAccent()),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke(); focusManager.clearFocus() }),
        interactionSource = interaction,
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .glassPlate(colors.surfaceContainerHigh, shape = shape)
                    .border(1.5.dp, rim, shape)
                    .padding(start = 15.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyledIcon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = glyph)
                Spacer(Modifier.width(10.dp))
                token?.invoke()
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    SlideFade(visible = field.text.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                    }
                    inner()
                }
                AnimatedVisibility(field.text.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = .7f), exit = fadeOut() + scaleOut(targetScale = .7f)) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).clickable(onClickLabel = "清除搜索") {
                            field = TextFieldValue("")
                            onValueChange("")
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = .3f)), contentAlignment = Alignment.Center) {
                            StyledIcon(Icons.Rounded.Close, "清除", Modifier.size(14.dp), tint = colors.onSurface)
                        }
                    }
                }
            }
        },
    )
}

@Composable
internal fun OlbyineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    minLines: Int = 1,
) = GlassTextField(value, onValueChange, label, modifier, password = password, minLines = minLines)

@Composable
internal fun OlbyineDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    text: @Composable () -> Unit,
) = GlassDialog(onDismissRequest, title, confirmButton, dismissButton, text)

@Composable
internal fun frostedBarStyle(): GlassStyle {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    if (LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL) {
        if (LocalPageBackdrop.current) {
            return GlassStyle(cornerRadius = 0.dp, blur = 24.dp, tint = colors.background.copy(alpha = if (dark) .66f else .60f),
                saturation = 1.5f, fallback = colors.surfaceContainer)
        }
        return GlassStyle(cornerRadius = 0.dp, blur = 0.dp, tint = colors.surfaceContainer, saturation = 1f, fallback = colors.surfaceContainer)
    }
    return GlassStyle(
        cornerRadius = 0.dp,
        blur = 24.dp,
        tint = colors.background.copy(alpha = if (dark) .70f else .74f),
        saturation = 2.1f,
        fallback = colors.background.copy(alpha = .97f),
        fadeEdge = BarEdge,
        tintFalloff = true,
    )
}

internal val LocalPageBackdrop = staticCompositionLocalOf { false }

/**
 * 头图向下渐隐成透明：和下面的列表（纯色底或毛玻璃背景）自然衔接，不留一条硬边。
 * from 之前完全不透明，之后逐渐透明到底部。
 */
internal fun Modifier.fadeOutBottom(from: Float = .5f): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Color.Black,
                from to Color.Black,
                from + (1f - from) * .55f to Color.Black.copy(alpha = .45f),
                1f to Color.Transparent,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

/** 只含壁纸 / 封面背景 / 主题动画背景的那一层（开了背景时才有）。 */
internal val LocalPageWallpaper = staticCompositionLocalOf<BackdropSource?> { null }

/**
 * 二级页面的底：开了背景时用高斯模糊后的背景加一层半透明底色，和主页面连成一体；
 * 没开背景时就是纯色底。
 */
@Composable
internal fun Modifier.pageSurface(): Modifier {
    val colors = MaterialTheme.colorScheme
    val wallpaper = LocalPageWallpaper.current ?: return this.background(colors.background)
    val dark = colors.background.luminance() < .5f
    val style = remember(colors.background, dark) {
        GlassStyle(
            cornerRadius = 0.dp,
            blur = 26.dp,
            tint = colors.background.copy(alpha = if (dark) .50f else .56f),
            saturation = 1.25f,
            fallback = colors.background,
        )
    }
    return this.glass(wallpaper, style)
}

@Composable
internal fun rememberBarAlpha(ramp: Dp, scrolled: () -> Float): () -> Float {
    if (LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL) {
        val under by remember { androidx.compose.runtime.derivedStateOf { scrolled() > 1f } }
        val fraction = animateFloatAsState(
            if (under) 1f else 0f,
            spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
            label = "bar-material",
        )
        return remember(fraction) { { fraction.value } }
    }
    val rampPx = with(androidx.compose.ui.platform.LocalDensity.current) { ramp.toPx() }.coerceAtLeast(1f)
    return remember(rampPx) { { scrolled() / rampPx } }
}

internal val BarEdge: Dp
    @Composable get() = if (LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL) 0.dp else 44.dp

internal class TopClipShape(private val heightPx: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline =
        androidx.compose.ui.graphics.Outline.Rectangle(
            androidx.compose.ui.geometry.Rect(0f, 0f, size.width, heightPx.coerceIn(0f, size.height)),
        )
}

@Composable
internal fun LibraryLoading(modifier: Modifier = Modifier) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        OlbyineSpinner(
            Modifier.size(28.dp),
            strokeWidth = 2.5.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(14.dp))
        Text("正在载入音乐库…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val entrance = rememberEntrance()
    Column(
        modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.then(entrance.item(0, scaleFrom = .86f)).size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .12f)),
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(icon, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(18.dp))
        Text(title, entrance.item(1), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(message, entrance.item(2), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            Box(entrance.item(3)) { action() }
        }
    }
}

internal val LocalIsPlaying = staticCompositionLocalOf<() -> Boolean> { { false } }

@Composable
internal fun PlayingCoverScrim(current: Boolean, isPlaying: Boolean, corner: Dp, barSize: Dp = 16.dp) {
    androidx.compose.animation.AnimatedVisibility(
        visible = current,
        enter = androidx.compose.animation.fadeIn(tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut)),
        exit = androidx.compose.animation.fadeOut(tween(OlbyineTokens.Motion.quickMs)),
    ) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(corner)).background(Color.Black.copy(alpha = .42f)),
            contentAlignment = Alignment.Center,
        ) { EqualizerBars(isPlaying, Color.White, Modifier.size(barSize)) }
    }
}

@Composable
internal fun EqualizerBars(playing: Boolean, color: Color, modifier: Modifier = Modifier.size(16.dp)) {
    val levels = remember { FloatArray(4) { EQ_REST[it] } }
    val tick = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    @Suppress("NAME_SHADOWING")
    val playing = playing && !LocalReduceMotion.current
    val paused = LocalMotionPaused.current
    LaunchedEffect(playing, paused) {
        // 被播放页整个盖住时看不见，不用每帧推进；露出来时接着动
        if (paused) return@LaunchedEffect
        val start = System.nanoTime()
        var last = 0L
        while (true) {
            var settled = false
            androidx.compose.runtime.withFrameNanos { now: Long ->
                val dt = if (last == 0L) 1f / 60f else ((now - last) / 1e9f).coerceIn(0f, .05f)
                last = now
                val t = (now - start) / 1e9f
                val live = playing && System.nanoTime() - com.olbyine.music.playback.AudioEnergy.stamp < 250_000_000L
                var moving = false
                for (i in 0 until 4) {
                    val target = when {
                        !playing -> EQ_REST[i]
                        live -> (.16f + .84f * com.olbyine.music.playback.AudioEnergy.bands[i].let { it * (1.15f - .15f * it) }).coerceIn(.16f, 1f)
                        else -> {
                            val phase = t * EQ_SPEEDS[i] + i * 1.7f
                            .2f + .8f * (0.5f + 0.5f * kotlin.math.sin(phase)).let { it * it * (3f - 2f * it) }
                        }
                    }
                    val rate = if (target > levels[i]) 38f else 14f
                    levels[i] += (target - levels[i]) * (1f - kotlin.math.exp(-dt * rate))
                    if (kotlin.math.abs(target - levels[i]) > .002f) moving = true
                }
                tick.intValue++
                settled = !playing && !moving
            }
            if (settled) break
        }
    }
    Canvas(modifier) {
        tick.intValue
        val gap = size.width / 11f
        val barWidth = (size.width - gap * 3f) / 4f
        for (index in 0 until 4) {
            val height = (size.height * levels[index]).coerceAtLeast(barWidth)
            drawRoundRect(
                color = color,
                topLeft = Offset((barWidth + gap) * index, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

private val EQ_SPEEDS = floatArrayOf(7.1f, 9.3f, 6.2f, 8.4f)
private val EQ_REST = floatArrayOf(.42f, .78f, .56f, .34f)

@Composable
internal fun TrackArtwork(
    track: Track,
    modifier: Modifier,
    corner: Dp,
    decodeEdge: Int = SMALL_COVER_EDGE,
) {
    val artworkContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val filePath = track.coverPath
    val remotePath = track.artworkUrl
    val embeddedSource = if (filePath == null && remotePath == null) track.uri.substringBefore("#cue=") else null
    val key = filePath ?: remotePath ?: embeddedSource
    var bitmap by remember(key, decodeEdge) {
        mutableStateOf<ImageBitmap?>(
            key?.let { coverCache.get(it to decodeEdge)?.asImageBitmap() },
        )
    }
    // 大图还没解码好时，先用缓存里同一张封面的其它尺寸垫着，避免打开播放页时先出占位色再闪出封面
    var previous by remember(track.id, key) {
        mutableStateOf<ImageBitmap?>(
            if (bitmap != null || key == null) null
            else COVER_EDGES.asSequence().filter { it != decodeEdge }.firstNotNullOfOrNull { coverCache.get(key to it) }?.asImageBitmap(),
        )
    }
    LaunchedEffect(key, decodeEdge) {
        if (bitmap != null || key == null) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            if (embeddedSource != null && com.olbyine.music.data.RemoteCovers.handles(embeddedSource)) com.olbyine.music.data.RemoteCovers.load(embeddedSource)
            coverDecodeSemaphore.withPermit {
                when {
                    filePath != null -> decodeCover(filePath, decodeEdge)
                    remotePath != null -> runCatching { decodeRemote(key, decodeEdge) }.getOrNull()
                    else -> decodeEmbedded(artworkContext, key, decodeEdge)
                }?.asImageBitmap()
            }
        }
    }
    val current = bitmap
    androidx.compose.runtime.SideEffect { if (current != null && previous !== current) previous = current }
    val shown = current ?: previous
    val fade = remember(track.id) { androidx.compose.animation.core.Animatable(if (shown != null) 1f else 0f) }
    LaunchedEffect(shown != null) {
        if (shown != null && fade.value < 1f) fade.animateTo(1f, tween(OlbyineTokens.Motion.quickMs + 40, easing = OlbyineTokens.Motion.easeOut))
    }
    val placeholder = remember(track.id) { placeholderBrush(track.id) }
    Box(
        modifier = modifier.clip(RoundedCornerShape(corner)).drawBehind {
            if (shown == null || fade.value < 1f) drawRect(placeholder)
        },
        contentAlignment = Alignment.Center,
    ) {
        val image = shown
        if (image != null) {
            androidx.compose.foundation.Image(
                bitmap = image,
                contentDescription = "${track.title} 封面",
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
                contentScale = ContentScale.Crop,
            )
        } else {
            StyledIcon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(.36f), tint = Color.White.copy(alpha = .9f))
        }
    }
}

private fun placeholderBrush(seed: String): Brush {
    val hue = ((seed.hashCode().toLong() and 0x7fffffffL) % 360L).toFloat()
    val first = Color.hsv(hue, .42f, .62f)
    val second = Color.hsv((hue + 48f) % 360f, .50f, .42f)
    return Brush.linearGradient(listOf(first, second))
}

@Composable
internal fun CoverMosaic(tracks: List<Track>, modifier: Modifier, corner: Dp, seed: String) {
    Box(modifier.clip(RoundedCornerShape(corner))) {
        when {
            tracks.size >= 4 -> Column(Modifier.fillMaxSize()) {
                for (row in 0 until 2) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        for (column in 0 until 2) {
                            TrackArtwork(tracks[row * 2 + column], Modifier.weight(1f).fillMaxSize(), 0.dp)
                        }
                    }
                }
            }
            tracks.isNotEmpty() -> TrackArtwork(tracks.first(), Modifier.fillMaxSize(), 0.dp, decodeEdge = 512)
            else -> Box(
                Modifier.fillMaxSize().background(placeholderBrush(seed)),
                contentAlignment = Alignment.Center,
            ) {
                StyledIcon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.fillMaxSize(.34f), tint = Color.White.copy(alpha = .9f))
            }
        }
    }
}

@Composable
internal fun PathImage(
    path: String?,
    modifier: Modifier,
    maxEdge: Int = 720,
    contentDescription: String? = null,
    /** 路径换了（资料刷新、重新下载了图）时先留着旧图，新图解好再盖上去，不回到占位再淡入（单个大图用，列表里别开）。 */
    keepPrevious: Boolean = false,
    placeholder: @Composable () -> Unit = {},
) {
    var bitmap by remember(path, maxEdge) {
        mutableStateOf(path?.let { coverCache.get(it to maxEdge)?.asImageBitmap() })
    }
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path, maxEdge) {
        if (bitmap != null || path == null) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            coverDecodeSemaphore.withPermit { runCatching { decodeCover(path, maxEdge) }.getOrNull()?.asImageBitmap() }
        }
    }
    val fade = remember(path, maxEdge) { androidx.compose.animation.core.Animatable(if (bitmap != null) 1f else 0f) }
    var covered by remember(path, maxEdge) { mutableStateOf(bitmap != null) }
    LaunchedEffect(bitmap) {
        if (bitmap != null) {
            fade.animateTo(1f, tween(OlbyineTokens.Motion.quickMs + 40, easing = OlbyineTokens.Motion.easeOut))
            covered = true
            if (keepPrevious) previous = bitmap
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        val held = previous.takeIf { keepPrevious && it !== image }
        if ((image == null || !covered) && held == null) placeholder()
        if (held != null && (image == null || !covered)) {
            androidx.compose.foundation.Image(held, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (image != null) {
            androidx.compose.foundation.Image(image, contentDescription, Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }, contentScale = ContentScale.Crop)
        }
    }
}

private val urlImageSemaphore = Semaphore(2)

private suspend fun loadUrlImage(url: String, edge: Int): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
    urlImageSemaphore.withPermit {
        currentCoroutineContext().ensureActive()
        try {
            decodeRemote(url, edge).also { currentCoroutineContext().ensureActive() }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            null
        }
    }
}

internal fun remoteImageBytes(url: String): ByteArray {
    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 8_000
    connection.readTimeout = 10_000
    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
    return try {
        connection.inputStream.use { it.readBytes() }
    } finally {
        connection.disconnect()
    }
}

// GIF / 动态 WebP（如网易云会员动态背景）：能解成动图就循环播放，解不了就退回静态第一帧
@Composable
internal fun UrlImage(
    url: String?,
    modifier: Modifier,
    edge: Int = SMALL_COVER_EDGE,
    placeholder: @Composable () -> Unit = {},
) {
    var bitmap by remember(url, edge) { mutableStateOf(url?.let { coverCache.get(it to edge)?.asImageBitmap() }) }
    LaunchedEffect(url, edge) {
        if (bitmap != null || url == null) return@LaunchedEffect
        bitmap = loadUrlImage(url, edge)?.asImageBitmap()
    }
    val fade = remember(url, edge) { androidx.compose.animation.core.Animatable(if (bitmap != null) 1f else 0f) }
    var covered by remember(url, edge) { mutableStateOf(bitmap != null) }
    LaunchedEffect(bitmap) {
        if (bitmap != null) {
            fade.animateTo(1f, tween(150, easing = OlbyineTokens.Motion.easeOut))
            covered = true
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image == null || !covered) placeholder()
        if (image != null) {
            androidx.compose.foundation.Image(
                image,
                null,
                Modifier.fillMaxSize().then(if (covered) Modifier else Modifier.graphicsLayer { alpha = fade.value }),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
internal fun UrlImageFit(url: String?, modifier: Modifier, maxEdge: Int = 1_600, placeholder: @Composable () -> Unit = {}) {
    var bitmap by remember(url) { mutableStateOf(url?.let { coverCache.get(it to maxEdge)?.asImageBitmap() }) }
    LaunchedEffect(url) {
        if (bitmap != null || url == null) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) { decodeRemote(url, maxEdge) }?.asImageBitmap()
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image == null) placeholder() else androidx.compose.foundation.Image(
            image,
            null,
            Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height.coerceAtLeast(1)),
            contentScale = ContentScale.Fit,
        )
    }
}

internal fun invalidateImage(path: String) {
    coverCache.snapshot().keys.filter { it.first == path }.forEach { coverCache.remove(it) }
}

private val remoteLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()

internal fun remoteArtworkFile(url: String): java.io.File? {
    val base = com.olbyine.music.OlbyineApplication.artworkCacheDir
        ?: java.io.File(System.getProperty("java.io.tmpdir") ?: return null, "remote-art")
    val directory = base.apply { mkdirs() }
    val file = java.io.File(directory, url.hashCode().toUInt().toString(16) + "-" + url.length + ".img")
    if (file.length() > 0L) return file.also(com.olbyine.music.data.CacheLimit::used)
    synchronized(remoteLocks.getOrPut(url) { Any() }) {
        if (file.length() > 0L) return file
        repeat(3) { attempt ->
            val ok = runCatching {
                val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                val bytes = try {
                    connection.connectTimeout = 8_000
                    connection.readTimeout = 12_000
                    connection.instanceFollowRedirects = true
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                    require(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
                    connection.inputStream.use { it.readBytes() }
                } finally {
                    connection.disconnect()
                }
                require(bytes.size in 64..8 * 1024 * 1024)
                val temporary = java.io.File(directory, file.name + ".part")
                temporary.writeBytes(bytes)
                check(temporary.renameTo(file))
                com.olbyine.music.data.CacheLimit.wrote(bytes.size.toLong())
            }.isSuccess
            if (ok) return file
            Thread.sleep(400L * (attempt + 1))
        }
    }
    return null
}

internal suspend fun remoteArtworkPath(url: String?): String? =
    url?.let { withContext(Dispatchers.IO) { remoteArtworkFile(it)?.absolutePath } }

internal fun coverSampleSize(width: Int, height: Int, maxEdge: Int): Int {
    if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
    var sample = 1
    while (width / (sample * 2) >= maxEdge && height / (sample * 2) >= maxEdge) sample *= 2
    return sample
}

internal fun decodeRemote(url: String, maxEdge: Int): android.graphics.Bitmap? {
    val key = url to maxEdge
    coverCache.get(key)?.let { return it }
    return synchronized(remoteLocks.getOrPut("decode:$maxEdge:$url") { Any() }) {
        coverCache.get(key)?.let { return@synchronized it }
        val file = remoteArtworkFile(url) ?: return@synchronized null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return@synchronized null
        val sampleSize = coverSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            ?.also { it.prepareToDraw(); coverCache.put(key, it) }
    }
}

private val embeddedMisses = java.util.Collections.synchronizedSet(HashSet<String>())

private fun decodeEmbedded(context: android.content.Context, source: String, maxEdge: Int): android.graphics.Bitmap? {
    val key = source to maxEdge
    coverCache.get(key)?.let { return it }
    if (com.olbyine.music.data.RemoteCovers.handles(source)) {
        val file = com.olbyine.music.data.RemoteCovers.cached(source) ?: return null
        return decodeCover(file.absolutePath, maxEdge)?.also {
            coverCache.remove(file.absolutePath to maxEdge)
            coverCache.put(key, it)
        }
    }
    if (source in embeddedMisses) return null
    return synchronized(remoteLocks.getOrPut("embedded:" + source) { Any() }) {
        coverCache.get(key)?.let { return@synchronized it }
        if (source in embeddedMisses) return@synchronized null
        val retriever = android.media.MediaMetadataRetriever()
        try {
            if (source.startsWith("file://")) {
                retriever.setDataSource(source.removePrefix("file://"))
            } else {
                retriever.setDataSource(context, android.net.Uri.parse(source))
            }
            val bytes = retriever.embeddedPicture
            if (bytes == null) {
                embeddedMisses.add(source)
                return@synchronized null
            }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                embeddedMisses.add(source)
                return@synchronized null
            }
            var sample = 1
            while (bounds.outWidth / sample > maxEdge * 2 || bounds.outHeight / sample > maxEdge * 2) sample *= 2
            android.graphics.BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
            )?.also { it.prepareToDraw(); coverCache.put(key, it) }
        } catch (t: Throwable) {
            embeddedMisses.add(source)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}

private fun decodeCover(path: String, maxEdge: Int): android.graphics.Bitmap? {
    val key = path to maxEdge
    coverCache.get(key)?.let { return it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxEdge || bounds.outHeight / sampleSize > maxEdge) {
        sampleSize *= 2
    }
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
        ?.also { it.prepareToDraw(); coverCache.put(key, it) }
}

internal const val SMALL_COVER_EDGE = 256

/**
 * 封面底边的主色，压暗后用作全屏封面下方的纯色底（类似网易云的沉浸式播放页）。
 * 取封面最下面 14% 的像素平均值，保留色相，把亮度压到 8%–16%、饱和度不超过 45%。
 */
private val COVER_EDGES = intArrayOf(WIDE_COVER_EDGE, LARGE_COVER_EDGE, 512, SMALL_COVER_EDGE)
/**
 * 封面边缘的颜色（未压暗）。[top] 是顶边的颜色，[accent] 是封面里和主色不同的另一种颜色（只有一种颜色时就是主色）。[bottom] 是底边的平均色；[wideBottom] 和 [sides]（右边从上到下三段）给平板横屏用，
 * 取的时候偏向有颜色的像素，不会被大片黑白灰冲淡成灰褐色。
 */
internal class CoverEdges(val bottom: Int, val wideBottom: Int, val sides: List<Int>, val top: Int, val accent: Int)

private val edgeColorCache = android.util.LruCache<String, CoverEdges>(256)

private fun coverKey(track: Track): String? =
    track.coverPath ?: track.artworkUrl ?: if (track.coverPath == null && track.artworkUrl == null) track.uri.substringBefore("#cue=") else null

/** 已经算过的封面底色（同步读取，打开全屏封面时直接用，不再从深色过渡）。 */
internal fun cachedCoverEdges(track: Track): CoverEdges? = coverKey(track)?.let(edgeColorCache::get)

internal fun cachedCoverBottomColor(track: Track): Int? = cachedCoverEdges(track)?.bottom

/** 切歌时提前算好全屏封面要用的底色并解码大图，展开播放页时立即可用。 */
internal suspend fun prewarmFullCover(context: android.content.Context, track: Track, edge: Int = LARGE_COVER_EDGE) {
    coverBottomColor(context, track)
    val key = coverKey(track) ?: return
    if (coverCache.get(key to edge) != null) return
    withContext(Dispatchers.IO) {
        if (com.olbyine.music.data.RemoteCovers.handles(key)) com.olbyine.music.data.RemoteCovers.load(key)
        coverDecodeSemaphore.withPermit {
            when {
                track.coverPath != null -> decodeCover(key, edge)
                track.artworkUrl != null -> runCatching { decodeRemote(key, edge) }.getOrNull()
                else -> decodeEmbedded(context.applicationContext, key, edge)
            }
        }
    }
}

internal suspend fun coverBottomColor(context: android.content.Context, track: Track): Int? = coverEdges(context, track)?.bottom

internal suspend fun coverEdges(context: android.content.Context, track: Track): CoverEdges? {
    val key = coverKey(track) ?: return null
    edgeColorCache.get(key)?.let { return it }
    return computeCoverEdges(context, track)?.also { edgeColorCache.put(key, it) }
}

private suspend fun computeCoverEdges(context: android.content.Context, track: Track): CoverEdges? = withContext(Dispatchers.IO) {
    val filePath = track.coverPath
    val remotePath = track.artworkUrl
    val embeddedSource = if (filePath == null && remotePath == null) track.uri.substringBefore("#cue=") else null
    val key = filePath ?: remotePath ?: embeddedSource ?: return@withContext null
    val edge = 64
    if (embeddedSource != null && com.olbyine.music.data.RemoteCovers.handles(embeddedSource)) com.olbyine.music.data.RemoteCovers.load(embeddedSource)
    val bitmap = coverCache.get(key to SMALL_COVER_EDGE) ?: coverDecodeSemaphore.withPermit {
        when {
            filePath != null -> decodeCover(filePath, edge)
            remotePath != null -> runCatching { decodeRemote(key, edge) }.getOrNull()
            else -> decodeEmbedded(context.applicationContext, key, edge)
        }
    } ?: return@withContext null
    val small = if (bitmap.width > edge || bitmap.height > edge) {
        android.graphics.Bitmap.createScaledBitmap(bitmap, edge, (edge * bitmap.height / bitmap.width.coerceAtLeast(1)).coerceAtLeast(1), true)
    } else bitmap
    coverEdgesOf(small)
}

/** 从一张小图（封面或动态封面的一帧）里取底边和右边的颜色 */
internal fun coverEdgesOf(small: android.graphics.Bitmap): CoverEdges {
    fun average(xs: IntRange, ys: IntRange, vivid: Boolean = false): Int {
        var r = 0L; var g = 0L; var b = 0L; var n = 0L
        for (y in ys) for (x in xs) {
            val c = small.getPixel(x, y)
            val cr = android.graphics.Color.red(c); val cg = android.graphics.Color.green(c); val cb = android.graphics.Color.blue(c)
            // 越鲜艳的像素分量越重；整片都没颜色时所有像素权重一样，结果仍是灰的
            val weight = if (vivid) 40 + (maxOf(cr, cg, cb) - minOf(cr, cg, cb)) else 1
            r += cr * weight; g += cg * weight; b += cb * weight; n += weight
        }
        n = n.coerceAtLeast(1L)
        return android.graphics.Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
    val top = (small.height * .86f).toInt().coerceIn(0, small.height - 1)
    val left = (small.width * .86f).toInt().coerceIn(0, small.width - 1)
    fun mix(a: Int, b: Int, amount: Float) = androidx.core.graphics.ColorUtils.blendARGB(a, b, amount)
    // 掺进整张封面和整条右边的色调：角落里一小块鲜艳的贴纸、文字不会把一大片底色染偏
    val whole = average(0 until small.width, 0 until small.height, vivid = true)
    val side = mix(average(left until small.width, 0 until small.height, vivid = true), whole, .35f)
    return CoverEdges(
        bottom = average(0 until small.width, top until small.height),
        wideBottom = mix(average(0 until small.width, top until small.height, vivid = true), whole, .3f),
        sides = (0 until 3).map { part ->
            val from = small.height * part / 3
            val ys = from until (small.height * (part + 1) / 3).coerceAtLeast(from + 1).coerceAtMost(small.height)
            mix(average(left until small.width, ys, vivid = true), side, .6f)
        },
        top = mix(average(0 until small.width, 0 until (small.height - top).coerceAtLeast(1), vivid = true), whole, .2f),
        accent = secondColor(small) ?: whole,
    )
}

/** 封面的辅助色：把鲜艳的像素按色相分成 12 份，除开最多的那种颜色和它两边的，剩下里最多的一种。占比太小就不算 */
private fun secondColor(small: android.graphics.Bitmap): Int? {
    val pixels = IntArray(small.width * small.height)
    small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
    val weight = FloatArray(12)
    val red = FloatArray(12)
    val green = FloatArray(12)
    val blue = FloatArray(12)
    val hsv = FloatArray(3)
    for (c in pixels) {
        android.graphics.Color.colorToHSV(c, hsv)
        val amount = hsv[1] * hsv[2]
        if (amount < .08f) continue
        val bin = (hsv[0] / 30f).toInt().coerceIn(0, 11)
        weight[bin] += amount
        red[bin] += android.graphics.Color.red(c) * amount
        green[bin] += android.graphics.Color.green(c) * amount
        blue[bin] += android.graphics.Color.blue(c) * amount
    }
    val main = weight.indices.maxBy { weight[it] }
    val second = weight.indices.filter { bin -> (bin - main + 12) % 12 in 2..10 }.maxBy { weight[it] }
    val picked = if (weight[second] >= weight[main] * .12f) second else main
    val total = weight[picked]
    if (total <= 0f) return null
    return android.graphics.Color.rgb((red[picked] / total).toInt(), (green[picked] / total).toInt(), (blue[picked] / total).toInt())
}

/** 全屏封面页的底色：由封面底边的平均色压暗得到，保留色相（像 Apple Music 那样的深紫、深蓝），白字可读。 */
internal fun fullCoverBaseColor(raw: Int, gain: Float = .42f, maxLight: Float = .19f): Int {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(raw, hsl)
    hsl[1] = (hsl[1] * .85f).coerceAtMost(.42f)
    hsl[2] = (hsl[2] * gain).coerceIn(.11f, maxLight)
    return androidx.core.graphics.ColorUtils.HSLToColor(hsl)
}
internal const val LARGE_COVER_EDGE = 1_024
/** 平板横屏的全屏封面有上千像素宽，用更大的一档解码，1500 像素左右的原图不再缩小一半 */
internal const val WIDE_COVER_EDGE = 1_600
private val coverDecodeSemaphore = Semaphore(2)
// 解好的图：按应用可用内存的 1/6 留（至少 32MB、最多 128MB）。原来固定 32MB，放不下几张大头图 / 大封面，
// 来回切页就得反复解码、反复往 GPU 传，时不时卡一下
private val coverCacheKb = (Runtime.getRuntime().maxMemory() / 1_024 / 6).toInt().coerceIn(32 * 1_024, 128 * 1_024)
private val coverCache = object : android.util.LruCache<Pair<String, Int>, android.graphics.Bitmap>(coverCacheKb) {
    override fun sizeOf(key: Pair<String, Int>, value: android.graphics.Bitmap): Int = value.byteCount / 1_024
}

@Composable
internal fun rememberPlaybackPosition(
    playback: PlaybackState,
    intervalMs: Long,
    enabled: Boolean = true,
): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var positionMs by remember(playback.currentMediaId) {
        mutableLongStateOf(playback.estimatedPosition())
    }
    LaunchedEffect(
        playback.currentMediaId,
        playback.sampledAtElapsedMs,
        playback.isPlaying,
        playback.pendingSeekMs,
        intervalMs,
        enabled,
        lifecycle,
    ) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            positionMs = playback.estimatedPosition()
            while (enabled && playback.isPlaying && playback.pendingSeekMs == null) {
                delay(intervalMs)
                positionMs = playback.estimatedPosition()
            }
        }
    }
    return positionMs
}

@Composable
internal fun rememberPlaybackClock(
    playback: PlaybackState,
    enabled: Boolean = true,
    intervalMs: Long = 0L,
): State<Long> {
    val clock = remember(playback.currentMediaId) { mutableLongStateOf(playback.estimatedPosition()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(
        playback.currentMediaId,
        playback.sampledAtElapsedMs,
        playback.isPlaying,
        playback.pendingSeekMs,
        playback.playbackSpeed,
        enabled,
        intervalMs,
    ) {
        clock.longValue = playback.estimatedPosition()
        if (!enabled || !playback.isPlaying || playback.pendingSeekMs != null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                if (intervalMs > 0L) delay(intervalMs) else androidx.compose.runtime.withFrameMillis { }
                clock.longValue = playback.estimatedPosition()
            }
        }
    }
    return clock
}

internal fun formatDuration(value: Long): String {
    val totalSeconds = value.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    return if (hours > 0) "%d:%02d:%02d".format(hours, (totalSeconds / 60L) % 60L, totalSeconds % 60L)
    else "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}

internal fun formatTotalDuration(value: Long): String {
    val minutes = (value.coerceAtLeast(0L) / 60_000L)
    return if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分钟" else "$minutes 分钟"
}

internal fun Track.formatLabel(): String? {
    com.olbyine.music.playback.FfmpegAudio.codecOfMime(mimeType)?.let { return com.olbyine.music.playback.FfmpegAudio.codecLabel(it) }
    val extension = displayName.substringAfterLast('.', "").lowercase()
    val mime = mimeType.orEmpty().lowercase()
    return when {
        extension == "flac" || "flac" in mime -> "FLAC"
        extension in setOf("m4a", "mp4", "alac") || "mp4" in mime -> "M4A"
        extension == "mp3" || "mpeg" in mime -> "MP3"
        extension in setOf("wav", "wave") || "wav" in mime -> "WAV"
        extension in setOf("dsf", "dff") -> "DSD"
        extension in setOf("ogg", "opus", "ape", "aac", "aiff", "aif", "wma", "tta", "tak", "mpc", "mka", "ac3", "dts", "amr", "caf", "w64") -> extension.uppercase()
        extension == "wv" -> "WavPack"
        extension in setOf("eac3", "ec3") -> "E-AC3"
        extension in setOf("dtshd", "dtsma") -> "DTS-HD"
        extension in setOf("mp2", "m2a", "mpa") -> "MP2"
        extension in setOf("mp1", "m1a") -> "MPEG 音频"
        extension in setOf("ra", "rma", "rm") -> "RealAudio"
        extension in setOf("thd", "truehd", "mlp") -> "TrueHD"
        com.olbyine.music.playback.FfmpegAudio.isFfmpegName(displayName) -> extension.uppercase()
        else -> null
    }
}


/** 能动的远程图（GIF / 动态 WebP，比如网易云主页背景）：走本仓库的封面磁盘缓存，用系统 ImageDecoder 解码并播放。 */
@Composable
internal fun AnimatedUrlImage(url: String?, modifier: Modifier) {
    val drawable by androidx.compose.runtime.produceState<android.graphics.drawable.Drawable?>(null, url) {
        val target = url ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = remoteArtworkFile(target) ?: return@runCatching null
                android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file)) { decoder, info, _ ->
                    val scale = (1080f / info.size.width.coerceAtLeast(1)).coerceAtMost(1f)
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
    }
    Box(modifier) {
        val shown = drawable
        if (shown != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { context -> android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    if (view.drawable !== shown) {
                        view.setImageDrawable(shown)
                        (shown as? android.graphics.drawable.AnimatedImageDrawable)?.start()
                    }
                },
            )
        }
    }
}
