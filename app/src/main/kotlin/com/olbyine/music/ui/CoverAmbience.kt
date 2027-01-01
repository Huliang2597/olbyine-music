package com.olbyine.music.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp

/**
 * 全屏封面页用到的几种颜色，都取自封面，有动态封面时取自正在播的那一帧；换颜色时慢慢过渡。
 * 只在绘制时读，画面一直在变色也不会让整页跟着重新排版。
 */
@Stable
internal class CoverTones(val base: State<Color>, val top: State<Color>, val main: State<Color>, val accent: State<Color>)

@Composable
internal fun rememberCoverTones(edges: CoverEdges?, live: Boolean): CoverTones {
    val spec = if (live) tween<Color>(LIVE_COLOR_MS, easing = LinearEasing) else tween(OlbyineTokens.Motion.routeMs + 200)
    val fallback = Color(0xFF1A1820)
    val base = animateColorAsState(edges?.let { Color(fullCoverBaseColor(it.wideBottom)) } ?: fallback, spec, label = "full-cover-base")
    val top = animateColorAsState(edges?.let { Color(fullCoverBaseColor(it.top, gain = .5f, maxLight = .25f)) } ?: fallback, spec, label = "full-cover-top")
    val main = animateColorAsState(edges?.let { Color(coverGlowColor(it.sides.last())) } ?: fallback, spec, label = "full-cover-main")
    val accent = animateColorAsState(edges?.let { Color(coverGlowColor(it.accent)) } ?: fallback, spec, label = "full-cover-accent")
    return remember(base, top, main, accent) { CoverTones(base, top, main, accent) }
}

/**
 * 封面后面的底：上面是封面顶边的颜色，往下过渡到底边的颜色，再加几团从封面取色的柔光，标题和按钮就坐在这片光里。
 * [live] 为真时底下垫着的静态封面已经和画面对不上，颜色盖厚一些。
 */
internal fun Modifier.coverAmbience(tones: CoverTones, live: Boolean): Modifier = drawBehind {
    val base = tones.base.value
    val top = tones.top.value
    drawRect(
        Brush.verticalGradient(
            0f to top.copy(alpha = if (live) .74f else .46f),
            .28f to lerp(top, base, .45f).copy(alpha = if (live) .74f else .52f),
            .58f to base.copy(alpha = if (live) .78f else .62f),
            1f to base.copy(alpha = if (live) .88f else .76f),
        ),
    )
    glow(top, Offset(size.width * .5f, 0f), size.width * .9f, .30f)
    glow(tones.main.value, Offset(size.width * .98f, size.height * .72f), size.width * .9f, .42f)
    glow(tones.accent.value, Offset(size.width * .06f, size.height * .88f), size.width, .46f)
    drawRect(ditherBrush)
}

internal fun DrawScope.glow(color: Color, center: Offset, radius: Float, strength: Float) {
    if (radius <= 0f) return
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = strength),
            .3f to color.copy(alpha = strength * .72f),
            .62f to color.copy(alpha = strength * .24f),
            1f to color.copy(alpha = 0f),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}

/** 柔光的颜色：比底色亮、比封面暗，白字压在上面看得清 */
private fun coverGlowColor(raw: Int): Int {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(raw, hsl)
    hsl[1] = (hsl[1] * .95f).coerceAtMost(.58f)
    hsl[2] = (hsl[2] * .72f).coerceIn(.15f, .36f)
    return androidx.core.graphics.ColorUtils.HSLToColor(hsl)
}
