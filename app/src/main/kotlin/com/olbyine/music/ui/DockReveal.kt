package com.olbyine.music.ui

import kotlin.math.roundToInt

internal fun dockVisibleHeight(measuredHeight: Int, bottomInset: Int, reveal: Float): Int {
    val height = measuredHeight.coerceAtLeast(0)
    val safeArea = bottomInset.coerceIn(0, height)
    return safeArea + ((height - safeArea) * reveal.coerceIn(0f, 1f)).roundToInt()
}
