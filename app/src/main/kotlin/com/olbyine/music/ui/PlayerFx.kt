package com.olbyine.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

internal val LocalPlayerButtons = staticCompositionLocalOf { com.olbyine.music.data.PlayerButtons.DEFAULT }

@Composable
internal fun playerButton(bit: Int): Boolean = LocalPlayerButtons.current and bit != 0

internal val LocalPlayerPageActive = staticCompositionLocalOf { true }

@Composable
internal fun RevealText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    delayMs: Long = 0L,
    textModifier: Modifier = Modifier,
) {
    Box(modifier) {
        Text(
            text,
            Modifier.fillMaxWidth().then(textModifier),
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun RollingTime(
    text: String,
    value: Long,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
) {
    Text(text, modifier, style = style, color = color, textAlign = if (alignEnd) TextAlign.End else TextAlign.Start, maxLines = 1)
}
