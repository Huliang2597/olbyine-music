// 来自 Glasmio 0.1.8（Apache-2.0，Copyright 2026 NEORUAA），改动：不再读取 SF Symbols 图形和字体
package io.github.neoruaa.glasmio.icons

import androidx.annotation.RestrictTo
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/** Code points are resolved by the SF Symbols CLI using exact-name matching. */
@Immutable
enum class SfSymbol(
    val systemName: String,
    val codePoint: Int,
    val autoMirrored: Boolean = false,
) {
    House("house", 0x10039E),
    HouseFilled("house.fill", 0x10039F),
    MusicHouse("music.house", 0x1004BC),
    MusicHouseFilled("music.house.fill", 0x1004BD),
    SquareStack("square.stack", 0x10040B),
    SquareStackFilled("square.stack.fill", 0x10040C),
    Layers("square.3.layers.3d", 0x100BF0),
    InfoCircle("info.circle", 0x100174),
    Sparkles("sparkles", 0x1001BF),
    MusicNote("music.note", 0x10046A),
    MusicNoteSquareStackFilled("music.note.square.stack.fill", 0x10343A),
    RadioWaves("dot.radiowaves.left.and.right", 0x100319),
    RadioFilled("radio.fill", 0x100A95),
    Safari("safari", 0x1003AC),
    SafariFilled("safari.fill", 0x1003AD),
    MusicNoteList("music.note.list", 0x10046C),
    Microphone("mic", 0x1002B0),
    Heart("heart", 0x1002B4),
    Star("star", 0x1002C2),
    StarFilled("star.fill", 0x1002C3),
    Download("arrow.down.circle", 0x100078),
    DownloadFilled("arrow.down.circle.fill", 0x100079),
    Cloud("icloud", 0x10030B),
    CloudFilled("icloud.fill", 0x10030C),
    Clock("clock", 0x10042B),
    ClockFilled("clock.fill", 0x10042C),
    ArrowClockwise("arrow.clockwise", 0x100148),
    Warning("exclamationmark.triangle", 0x1001FE),
    Search("magnifyingglass", 0x1002AB),
    Settings("gear", 0x10035F),
    Gearshape("gearshape", 0x1008CB),
    PersonFilled("person.fill", 0x10026A),
    Waveform("waveform", 0x10066B),
    PlayFilled("play.fill", 0x100284),
    PauseFilled("pause.fill", 0x100286),
    ForwardFilled("forward.fill", 0x10028C),
    BackwardFilled("backward.fill", 0x10028A),
    Ellipsis("ellipsis", 0x100360),
    Close("xmark", 0x100184),
    ChevronBack("chevron.left", 0x100189, autoMirrored = true),
}

val LocalSfToolbarSymbols = staticCompositionLocalOf { false }

/** Inherits an animated weight for symbols without an explicit weight. */
@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
val LocalSfIconVariableWeight = compositionLocalOf<Float?> { null }

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
val LocalOptionTrailingIconInset = staticCompositionLocalOf { 0.dp }

/**
 * Renders an SF symbol with [size] as its layout slot and [fontSize] as its typographic size.
 * [inkHeight] normalizes measured glyph height before optional slot fitting.
 * Disable [fitGlyphToBounds] to preserve native glyph metrics, including ink outside the slot.
 * Toolbar symbols skip slot fitting; vector fallbacks use the layout slot.
 */
@Composable
fun SfIcon(
    symbol: SfSymbol,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalGlasmioIconTint.current(),
    size: Dp = 24.dp,
    fontSize: TextUnit = TextUnit.Unspecified,
    weight: FontWeight? = null,
    mirrored: Boolean = false,
    fontFeatureSettings: String = "'ss16' 1",
    fitGlyphToBounds: Boolean = true,
    inkHeight: Dp? = null,
) {
    SfIconContent(
        symbol.systemName, contentDescription,
        Modifier.offset(x = -LocalOptionTrailingIconInset.current).then(modifier), tint, size,
        mirrored && symbol.autoMirrored,
    )
}

/** String-name overload of [SfIcon], with the same layout and glyph-fitting behavior. */
@Composable
fun SfIcon(
    systemName: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalGlasmioIconTint.current(),
    size: Dp = 24.dp,
    fontSize: TextUnit = TextUnit.Unspecified,
    weight: FontWeight? = null,
    mirrored: Boolean = false,
    fontFeatureSettings: String = "'ss16' 1",
    fitGlyphToBounds: Boolean = true,
    inkHeight: Dp? = null,
) {
    SfIconContent(
        systemName, contentDescription,
        Modifier.offset(x = -LocalOptionTrailingIconInset.current).then(modifier), tint, size, mirrored,
    )
}

/** Draws the selection mark with its visible stroke at the start of the icon slot. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
fun SfLeadingCheckmark(size: Dp, weight: FontWeight, tint: Color, modifier: Modifier = Modifier) {
    SfIconContent(
        systemName = "checkmark",
        contentDescription = null,
        modifier = modifier,
        tint = tint,
        size = size,
        mirrored = false,
        alignInkToStart = true,
    )
}

internal fun DrawScope.symbolInkCenterX(inkWidth: Float, alignInkToStart: Boolean): Float = when {
    !alignInkToStart -> center.x
    layoutDirection == LayoutDirection.Ltr -> inkWidth / 2f
    else -> size.width - inkWidth / 2f
}

@Composable
private fun SfIconContent(
    systemName: String,
    contentDescription: String?,
    modifier: Modifier,
    tint: Color,
    size: Dp,
    mirrored: Boolean,
    alignInkToStart: Boolean = false,
) {
    val vector = LocalGlasmioIconResolver.current.resolve(systemName) ?: MaterialGlasmioIconResolver.resolve(systemName)
    GlasmioResolvedIcon(
        vector, contentDescription, modifier, tint, size,
        mirrored && LocalLayoutDirection.current == LayoutDirection.Rtl, alignInkToStart,
    )
}
