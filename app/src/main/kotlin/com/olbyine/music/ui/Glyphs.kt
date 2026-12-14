package com.olbyine.music.ui

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

@Composable
internal fun styledVector(icon: ImageVector): ImageVector = icon

@Composable
internal fun StyledIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = androidx.compose.material3.LocalContentColor.current) {
    Icon(icon, contentDescription, modifier, tint = tint)
}

@Composable
internal fun StyledCenteredIcon(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = androidx.compose.material3.LocalContentColor.current,
    opticalCenterInset: androidx.compose.ui.unit.Dp? = null,
) {
    Icon(icon, contentDescription, modifier, tint = tint)
}
