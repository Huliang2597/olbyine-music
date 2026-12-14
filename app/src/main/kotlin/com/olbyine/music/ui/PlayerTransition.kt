package com.olbyine.music.ui

import androidx.compose.ui.geometry.Rect
import kotlin.math.pow

internal fun playerArtworkRect(progress: Float, mini: Rect, full: Rect): Rect {
    val p = progress.coerceIn(0f, 1f)
    if (p == 0f) return mini
    if (p == 1f) return full
    val remaining = 1f - p
    val sizeProgress = 1f - remaining * remaining
    val centerProgress = 1f - remaining * remaining * remaining
    val bottomProgress = p.pow(2.75f)
    val width = mini.width + (full.width - mini.width) * sizeProgress
    val height = mini.height + (full.height - mini.height) * sizeProgress
    val centerX = mini.center.x + (full.center.x - mini.center.x) * centerProgress
    val bottom = mini.bottom + (full.bottom - mini.bottom) * bottomProgress
    return Rect(centerX - width / 2f, bottom - height, centerX + width / 2f, bottom)
}

internal fun playerSheetDragProgress(start: Float, distance: Float, touchSlop: Float, travel: Float): Float =
    (start - (distance - touchSlop) / travel.coerceAtLeast(1f)).coerceIn(0f, 1f)

internal fun playerMiniAlpha(progress: Float): Float = (1f - progress / .32f).coerceIn(0f, 1f)

internal fun playerContentAlpha(progress: Float): Float = ((progress - .45f) / .45f).coerceIn(0f, 1f)
