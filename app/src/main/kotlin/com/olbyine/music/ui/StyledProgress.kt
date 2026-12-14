package com.olbyine.music.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.State
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.UiStyle
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun OlbyineSpinner(modifier: Modifier = Modifier, color: Color = Color.Unspecified, strokeWidth: Dp = 3.dp) {
    androidx.compose.material3.CircularProgressIndicator(modifier, color = if (color.isSpecified) color else MaterialTheme.colorScheme.primary, strokeWidth = strokeWidth)
}

@Composable
internal fun OlbyineProgressBar(progress: (() -> Float)?, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, trackColor: Color = color.copy(alpha = .16f)) {
    if (progress != null) androidx.compose.material3.LinearProgressIndicator(progress = progress, modifier = modifier, color = color, trackColor = trackColor)
    else androidx.compose.material3.LinearProgressIndicator(modifier, color = color, trackColor = trackColor)
}

@Composable
internal fun StyledToast(data: SnackbarData) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance2() < .5f
    val fill = if (dark) Color(0xFF2C2C2E).copy(alpha = .96f) else Color(0xFF1C1C1E).copy(alpha = .92f)
    Row(
        Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            .shadow(14.dp, RoundedCornerShape(22.dp), clip = false)
            .clip(RoundedCornerShape(22.dp))
            .background(fill)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, color = Color.White, modifier = Modifier.weight(1f, fill = false))
        data.visuals.actionLabel?.let { label ->
            Spacer(Modifier.width(14.dp))
            Text(
                label,
                Modifier.clip(RoundedCornerShape(8.dp)).pressable(label = label) { data.performAction() }.padding(horizontal = 4.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary.let { if (it.luminance2() < .35f) Color(0xFF8AB4FF) else it },
            )
        }
    }
}

private fun Color.luminance2(): Float = .2126f * red + .7152f * green + .0722f * blue
