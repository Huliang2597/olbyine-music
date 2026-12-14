package com.olbyine.music.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 当前是否启用了 Material 3 Expressive（Beta）界面。 */
internal val LocalExpressive = staticCompositionLocalOf { false }

/**
 * Material 3 Expressive（Beta）设计系统。
 *
 * 只在原有配色、字体、形状之上做“表现层”的再加工，不碰任何业务逻辑：
 * - 色彩：在动态取色（壁纸 / 封面 / 主题色）的结果上，重建一条层次分明的
 *   Surface Container 阶梯（Lowest → Low → Container → High → Highest），
 *   每一级都带一点主色调；容器色加饱和；所有 on-* 文字色都保证与底色对比度 ≥ 4.5。
 * - 字体：标题和数字更粗、更紧，正文保持易读，拉开层级。
 * - 形状：更大的圆角，卡片 / 弹窗 / 大号容器更圆润。
 * - 动效：见 [OlbyineTokens.Motion]，以及这里的弹簧参数。
 */
internal object ExpressiveDesign {

    // ------------------------------------------------------------ 动效
    /** 空间型弹簧（位置、尺寸），带一点轻微回弹。 */
    fun <T> spatial() = spring<T>(dampingRatio = .8f, stiffness = 380f)
    /** 效果型弹簧（透明度、颜色），不回弹。 */
    fun <T> effects() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1600f)

    // ------------------------------------------------------------ 形状
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(16.dp),
        medium = RoundedCornerShape(24.dp),
        large = RoundedCornerShape(28.dp),
        largeIncreased = RoundedCornerShape(32.dp),
        extraLarge = RoundedCornerShape(36.dp),
        extraLargeIncreased = RoundedCornerShape(40.dp),
        extraExtraLarge = RoundedCornerShape(48.dp),
    )

    // ------------------------------------------------------------ 字体
    val typography = Typography().run {
        copy(
            displayLarge = displayLarge.copy(fontSize = 57.sp, lineHeight = 64.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.2).sp),
            displayMedium = displayMedium.copy(fontSize = 45.sp, lineHeight = 52.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
            displaySmall = displaySmall.copy(fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
            headlineLarge = headlineLarge.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
            headlineMedium = headlineMedium.copy(fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
            headlineSmall = headlineSmall.copy(fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
            titleLarge = titleLarge.copy(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
            titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            titleSmall = titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
            bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
            bodySmall = bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
            labelLarge = labelLarge.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            labelMedium = labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
            labelSmall = labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
        )
    }

    // ------------------------------------------------------------ 色彩
    fun scheme(base: ColorScheme, dark: Boolean): ColorScheme {
        val p = base.primary
        val surface = base.surface
        // 以中性底色为起点，按固定步长朝亮 / 暗方向走，并混入少量主色
        fun step(level: Float, tint: Float): Color {
            val toward = if (dark) Color.White else Color.Black
            val moved = lerp(surface, toward, level)
            return p.copy(alpha = tint).compositeOver(moved)
        }
        val ladder = if (dark) {
            listOf(step(-0f, .02f).darker(.35f), step(.03f, .05f), step(.06f, .07f), step(.10f, .09f), step(.14f, .11f))
        } else {
            listOf(Color.White, step(.02f, .04f), step(.04f, .06f), step(.065f, .08f), step(.09f, .10f))
        }
        val (lowest, low, container, high, highest) = ladder
        val primaryContainer = if (dark) lerp(base.primaryContainer, p, .18f) else lerp(base.primaryContainer, p, .12f)
        val secondaryContainer = if (dark) lerp(base.secondaryContainer, p, .1f) else lerp(base.secondaryContainer, p, .08f)
        val tertiaryContainer = if (dark) lerp(base.tertiaryContainer, base.tertiary, .15f) else lerp(base.tertiaryContainer, base.tertiary, .1f)
        val onSurface = ensure(base.onSurface, surface, 7f)
        val onVariant = ensure(base.onSurfaceVariant, container, 4.5f)
        return base.copy(
            surfaceContainerLowest = lowest,
            surfaceContainerLow = low,
            surfaceContainer = container,
            surfaceContainerHigh = high,
            surfaceContainerHighest = highest,
            surfaceVariant = high,
            surfaceBright = if (dark) step(.18f, .1f) else Color.White,
            surfaceDim = if (dark) surface.darker(.25f) else step(.12f, .06f),
            primaryContainer = primaryContainer,
            onPrimaryContainer = ensure(base.onPrimaryContainer, primaryContainer, 4.5f),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = ensure(base.onSecondaryContainer, secondaryContainer, 4.5f),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = ensure(base.onTertiaryContainer, tertiaryContainer, 4.5f),
            onPrimary = ensure(base.onPrimary, base.primary, 4.5f),
            onSecondary = ensure(base.onSecondary, base.secondary, 4.5f),
            onTertiary = ensure(base.onTertiary, base.tertiary, 4.5f),
            onSurface = onSurface,
            onBackground = ensure(base.onBackground, base.background, 7f),
            onSurfaceVariant = onVariant,
            outline = ensure(base.outline, surface, 3f),
            outlineVariant = lerp(base.outlineVariant, highest, .3f),
        )
    }

    private fun Color.darker(k: Float) = lerp(this, Color.Black, k)

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + .05f
        val lb = b.luminance() + .05f
        return if (la > lb) la / lb else lb / la
    }

    /** 文字颜色对比度不够时，逐步朝黑或白推，直到达到 [target]。 */
    private fun ensure(fg: Color, bg: Color, target: Float): Color {
        if (contrast(fg, bg) >= target) return fg
        val toward = if (bg.luminance() > .4f) Color.Black else Color.White
        var t = .1f
        var c = fg
        while (t <= 1f) {
            c = lerp(fg, toward, t)
            if (contrast(c, bg) >= target) return c
            t += .1f
        }
        return toward
    }
}
