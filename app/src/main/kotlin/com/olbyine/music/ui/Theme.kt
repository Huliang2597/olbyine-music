package com.olbyine.music.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.olbyine.music.data.ThemeMode
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

val OlbyinePink = Color(0xFFF2839E)
val OlbyinePurple = Color(0xFFA89BCB)

private val OlbyineShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(OlbyineTokens.Corner.control),
    medium = RoundedCornerShape(OlbyineTokens.Corner.card),
    large = RoundedCornerShape(OlbyineTokens.Corner.dialog),
    extraLarge = RoundedCornerShape(30.dp),
)

private val OlbyineTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
        headlineMedium = headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineSmall = headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
        labelSmall = labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
    )
}

internal val OverlineStyle = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)

@Composable
fun OlbyineTheme(
    themeMode: ThemeMode,
    artworkColors: List<Int>?,
    useWallpaper: Boolean,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val context = LocalContext.current
    val wallpaper = useWallpaper && Build.VERSION.SDK_INT >= 31
    val artworkSeed = remember(artworkColors) { artworkColors?.let(::seedFromArtwork) }
    val scheme = remember(artworkSeed, dark, wallpaper) {
        if (wallpaper) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            MonetScheme.generate(artworkSeed ?: OlbyinePink, dark)
        }
    }
    val playerScheme = remember(artworkSeed, wallpaper) {
        val seed = artworkSeed ?: if (wallpaper) dynamicDarkColorScheme(context).primary else OlbyinePink
        MonetScheme.generate(seed, dark = true, player = true)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            @Suppress("DEPRECATION")
            activity.window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) activity.window.isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            activity.window.statusBarColor = android.graphics.Color.TRANSPARENT
        }
    }
    CompositionLocalProvider(LocalPlayerColorScheme provides playerScheme) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = OlbyineShapes,
            typography = OlbyineTypography,
            content = content,
        )
    }
}

internal val LocalPlayerColorScheme = staticCompositionLocalOf { MonetScheme.generate(OlbyinePink, dark = true, player = true) }

@Composable
internal fun PlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LocalPlayerColorScheme.current,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
        content = content,
    )
}

internal fun setSystemBarsLight(view: android.view.View, light: Boolean) {
    val activity = view.context as? Activity ?: return
    WindowCompat.getInsetsController(activity.window, view).apply {
        isAppearanceLightStatusBars = light
        isAppearanceLightNavigationBars = light
    }
}

internal fun seedFromArtwork(colors: List<Int>): Color? {
    if (colors.isEmpty()) return null
    return colors.map { Color(it) }.maxByOrNull { color ->
        val (l, c, _) = Oklch.from(color)
        c * (1f - 0.6f * kotlin.math.abs(l - 0.62f))
    }
}

internal object MonetScheme {
    fun generate(seed: Color, dark: Boolean, player: Boolean = false): ColorScheme {
        val (_, seedChroma, hue) = Oklch.from(seed)
        val accentC = seedChroma.coerceIn(0.085f, if (dark) 0.15f else 0.16f)
        val n = if (player) 2.2f else 1f
        val tertiaryHue = hue + 60f
        fun t(l: Float, c: Float, h: Float = hue) = Oklch.color(l, c, h)
        return if (dark) {
            darkColorScheme(
                primary = t(0.80f, accentC),
                onPrimary = t(0.27f, 0.07f),
                primaryContainer = t(0.36f, 0.09f),
                onPrimaryContainer = t(0.92f, 0.05f),
                inversePrimary = t(0.48f, accentC),
                secondary = t(0.80f, 0.05f),
                onSecondary = t(0.28f, 0.03f),
                secondaryContainer = t(0.32f, 0.04f),
                onSecondaryContainer = t(0.92f, 0.025f),
                tertiary = t(0.80f, 0.08f, tertiaryHue),
                onTertiary = t(0.28f, 0.05f, tertiaryHue),
                tertiaryContainer = t(0.36f, 0.07f, tertiaryHue),
                onTertiaryContainer = t(0.92f, 0.04f, tertiaryHue),
                background = t(0.155f, 0.011f * n),
                onBackground = t(0.945f, 0.007f),
                surface = t(0.165f, 0.012f * n),
                onSurface = t(0.945f, 0.007f),
                surfaceVariant = t(0.30f, 0.022f * n),
                onSurfaceVariant = t(0.78f, 0.02f),
                surfaceTint = t(0.80f, accentC),
                inverseSurface = t(0.93f, 0.008f),
                inverseOnSurface = t(0.25f, 0.012f),
                error = Color(0xFFFFB4AB),
                onError = Color(0xFF690005),
                errorContainer = Color(0xFF93000A),
                onErrorContainer = Color(0xFFFFDAD6),
                outline = t(0.60f, 0.02f),
                outlineVariant = t(0.33f, 0.018f * n),
                scrim = Color.Black,
                surfaceBright = t(0.32f, 0.02f * n),
                surfaceDim = t(0.155f, 0.011f * n),
                surfaceContainer = t(0.215f, 0.016f * n),
                surfaceContainerHigh = t(0.25f, 0.018f * n),
                surfaceContainerHighest = t(0.29f, 0.02f * n),
                surfaceContainerLow = t(0.19f, 0.014f * n),
                surfaceContainerLowest = t(0.13f, 0.01f * n),
            )
        } else {
            lightColorScheme(
                primary = t(0.50f, accentC),
                onPrimary = t(0.99f, 0.004f),
                primaryContainer = t(0.90f, 0.05f),
                onPrimaryContainer = t(0.30f, 0.08f),
                inversePrimary = t(0.80f, accentC),
                secondary = t(0.50f, 0.045f),
                onSecondary = t(0.99f, 0.004f),
                secondaryContainer = t(0.91f, 0.03f),
                onSecondaryContainer = t(0.30f, 0.035f),
                tertiary = t(0.50f, 0.08f, tertiaryHue),
                onTertiary = t(0.99f, 0.004f, tertiaryHue),
                tertiaryContainer = t(0.90f, 0.05f, tertiaryHue),
                onTertiaryContainer = t(0.30f, 0.06f, tertiaryHue),
                background = t(0.972f, 0.006f),
                onBackground = t(0.20f, 0.012f),
                surface = t(0.982f, 0.005f),
                onSurface = t(0.20f, 0.012f),
                surfaceVariant = t(0.92f, 0.015f),
                onSurfaceVariant = t(0.44f, 0.02f),
                surfaceTint = t(0.50f, accentC),
                inverseSurface = t(0.26f, 0.012f),
                inverseOnSurface = t(0.95f, 0.006f),
                error = Color(0xFFBA1A1A),
                onError = Color.White,
                errorContainer = Color(0xFFFFDAD6),
                onErrorContainer = Color(0xFF410002),
                outline = t(0.62f, 0.02f),
                outlineVariant = t(0.87f, 0.012f),
                scrim = Color.Black,
                surfaceBright = t(0.995f, 0.003f),
                surfaceDim = t(0.90f, 0.01f),
                surfaceContainer = t(0.955f, 0.008f),
                surfaceContainerHigh = t(0.935f, 0.01f),
                surfaceContainerHighest = t(0.915f, 0.012f),
                surfaceContainerLow = t(0.992f, 0.004f),
                surfaceContainerLowest = Color.White,
            )
        }
    }
}

internal object Oklch {
    data class Lch(val l: Float, val c: Float, val h: Float)

    fun from(color: Color): Lch {
        val r = linear(color.red)
        val g = linear(color.green)
        val b = linear(color.blue)
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        val lightness = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
        val a = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
        val bb = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
        val chroma = sqrt(a * a + bb * bb)
        var hue = Math.toDegrees(atan2(bb, a).toDouble()).toFloat()
        if (hue < 0f) hue += 360f
        return Lch(lightness, chroma, hue)
    }

    fun color(lightness: Float, chroma: Float, hue: Float): Color {
        var low = 0f
        var high = chroma
        var best = toRgb(lightness, 0f, hue)
        if (inGamut(toRgb(lightness, chroma, hue))) return toColor(toRgb(lightness, chroma, hue))
        repeat(14) {
            val mid = (low + high) / 2f
            val rgb = toRgb(lightness, mid, hue)
            if (inGamut(rgb)) {
                best = rgb
                low = mid
            } else {
                high = mid
            }
        }
        return toColor(best)
    }

    private fun toRgb(lightness: Float, chroma: Float, hue: Float): FloatArray {
        val radians = Math.toRadians(hue.toDouble())
        val a = (chroma * cos(radians)).toFloat()
        val b = (chroma * sin(radians)).toFloat()
        val l = (lightness + 0.3963377774f * a + 0.2158037573f * b).let { it * it * it }
        val m = (lightness - 0.1055613458f * a - 0.0638541728f * b).let { it * it * it }
        val s = (lightness - 0.0894841775f * a - 1.2914855480f * b).let { it * it * it }
        return floatArrayOf(
            4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s,
            -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s,
            -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s,
        )
    }

    private fun inGamut(rgb: FloatArray) = rgb.all { it in -0.0005f..1.0005f }

    private fun toColor(rgb: FloatArray) = Color(
        gamma(rgb[0]).coerceIn(0f, 1f),
        gamma(rgb[1]).coerceIn(0f, 1f),
        gamma(rgb[2]).coerceIn(0f, 1f),
    )

    private fun linear(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f else ((channel + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    private fun gamma(channel: Float): Float {
        val c = channel.coerceIn(0f, 1f)
        return if (c <= 0.0031308f) 12.92f * c else (1.055 * c.toDouble().pow(1 / 2.4) - 0.055).toFloat()
    }
}
