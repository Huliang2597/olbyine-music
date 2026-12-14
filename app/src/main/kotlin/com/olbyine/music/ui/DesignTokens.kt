package com.olbyine.music.ui

import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.CubicBezierEasing

internal object OlbyineTokens {
    object Spacing {
        val xSmall = 4.dp
        val small = 8.dp
        val medium = 12.dp
        val large = 16.dp
        val xLarge = 24.dp
        val xxLarge = 32.dp

        val page = 20.dp
    }

    /** Material 3 Expressive（Beta）开关，由 MainActivity 按设置写入；关闭时一切保持原样。 */
    @Volatile var expressive: Boolean = false

    object Corner {
        val control get() = if (expressive) 16.dp else 12.dp
        val card get() = if (expressive) 24.dp else 18.dp
        val artwork get() = if (expressive) 28.dp else 22.dp
        val dialog get() = if (expressive) 32.dp else 28.dp
        val dock get() = if (expressive) 32.dp else 26.dp
        val thumb get() = if (expressive) 14.dp else 10.dp
    }

    object Motion {
        // Expressive 动效更舒展：时长略长，用强调型减速曲线
        val quickMs get() = if (expressive) 180 else 140
        val standardMs get() = if (expressive) 280 else 200
        val routeMs get() = if (expressive) 360 else 260

        private val classicEaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
        private val classicEaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
        private val classicDrawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
        private val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
        private val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

        val easeOut get() = if (expressive) emphasizedDecelerate else classicEaseOut
        val easeInOut get() = if (expressive) emphasized else classicEaseInOut
        val drawer get() = if (expressive) emphasizedDecelerate else classicDrawer
    }
}
