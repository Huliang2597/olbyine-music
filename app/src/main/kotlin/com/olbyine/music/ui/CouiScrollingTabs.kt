package com.olbyine.music.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.chip.ChipTab
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.rememberCouiTextStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 复用 COUI 的单颗 ChipTab。共享选中框与按钮同在滚动内容坐标系，宽度按实测文字变化。 */
@Composable
internal fun CouiScrollingTabs(
    labels: List<String>,
    selected: Int,
    modifier: Modifier,
    insets: PaddingValues,
    backdrop: CouiBackdrop?,
    onSelected: (Int) -> Unit,
) {
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val tuning = LocalGlassTuning.current
    val reduce = LocalReduceMotion.current
    val view = LocalView.current
    val direction = LocalLayoutDirection.current
    val rtl = direction == LayoutDirection.Rtl
    val density = LocalDensity.current
    val start = with(density) { insets.calculateStartPadding(direction).roundToPx() }
    val end = with(density) { insets.calculateEndPadding(direction).roundToPx() }
    val bounds = remember(labels) { mutableStateMapOf<Int, Rect>() }
    val target = bounds[selected]
    val indicator = remember(labels) { Animatable(Rect.Zero, Rect.VectorConverter) }
    val viewport = scroll.viewportSize
    val extent = scroll.maxValue
    LaunchedEffect(indicator, target, viewport, extent, start, end, rtl, reduce) {
        if (target == null || viewport <= 0 || extent == Int.MAX_VALUE) return@LaunchedEffect
        val initial = indicator.value.isEmpty
        if (initial || reduce) indicator.snapTo(target)
        else launch { indicator.animateTo(target, spring(dampingRatio = .82f, stiffness = 470f)) }
        // 只滚动被遮住的部分。两端对齐停靠位置，在边缘渐隐带以内保持完整可读。
        val available = (viewport - start - end).coerceAtLeast(1)
        val left = if (rtl) extent + available - target.right else target.left
        val right = left + target.width
        val offset = when {
            left < scroll.value -> left
            right > scroll.value + available -> right - available
            else -> return@LaunchedEffect
        }.roundToInt().coerceIn(0, extent)
        // 手指接管滚动时只取消自动滚动，选中框仍能完成自己的弹簧动画。
        launch {
            if (initial || reduce) scroll.scrollTo(offset)
            else scroll.animateScrollTo(offset, spring(dampingRatio = .9f, stiffness = 400f))
        }
    }

    val rate = view.display?.refreshRate
    val canRender = backdrop != null && view.isHardwareAccelerated && rate != null && rate.isFinite() && rate > 0f
    val base = rememberCouiTextStyle(CouiTextKind.Chip)
    val textStyle = base.copy(fontFamily = MaterialTheme.typography.labelLarge.fontFamily ?: base.fontFamily, color = Color.Unspecified)
    val accent = colors.primary
    val contour = LocalCouiContourGlowEnabled.current && tuning.highlight > 0f
    Box(
        modifier.fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val fade = minOf(size.width / 2f, 12.dp.toPx()).coerceAtLeast(1f)
                val leftInset = (if (rtl) end else start).toFloat().coerceIn(fade, maxOf(fade, size.width / 2))
                val rightInset = (if (rtl) start else end).toFloat().coerceIn(fade, maxOf(fade, size.width / 2))
                val left = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), leftInset - fade, leftInset)
                val right = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - rightInset, size.width - rightInset + fade)
                onDrawWithContent {
                    drawContent()
                    if (if (rtl) scroll.canScrollForward else scroll.canScrollBackward) drawRect(left, blendMode = BlendMode.DstIn)
                    if (if (rtl) scroll.canScrollBackward else scroll.canScrollForward) drawRect(right, blendMode = BlendMode.DstIn)
                }
            }
            .horizontalScroll(scroll).padding(insets).padding(vertical = 8.dp),
    ) {
        Row(
            Modifier.selectableGroup().drawWithContent {
                drawContent()
                val rect = indicator.value.takeUnless { it.isEmpty } ?: target ?: return@drawWithContent
                val radius = CornerRadius(rect.height / 2)
                drawRoundRect(accent.copy(alpha = (.13f * tuning.opacity).coerceIn(0f, 1f)), rect.topLeft, rect.size, radius)
                val line = 1.dp.toPx()
                val outline = rect.deflate(line / 2)
                if (contour && !outline.isEmpty) drawRoundRect(
                    accent.copy(alpha = (.36f * tuning.highlight).coerceIn(0f, 1f)),
                    outline.topLeft, outline.size, radius, style = Stroke(line),
                )
            },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val placement = Modifier.onPlaced { bounds[index] = Rect(it.positionInParent(), it.size.toSize()) }
                val choose = { if (index != selected) onSelected(index) }
                val renderer = if (Build.VERSION.SDK_INT >= 34 && canRender) {
                    remember(view) { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() }
                } else null
                if (Build.VERSION.SDK_INT >= 34 && backdrop != null && renderer != null) {
                    ChipTab(
                        modifier = placement, label = label, selected = index == selected,
                        onClick = choose, backdrop = backdrop, renderer = renderer, textStyle = textStyle,
                        contentColor = colors.onSurface, selectedContentColor = accent,
                        selectedColor = accent.copy(alpha = (.11f * tuning.opacity).coerceIn(0f, 1f)),
                        contourGlowEnabled = contour,
                    )
                } else {
                    VendorChip(label, index == selected, placement, subtle = true, onClick = choose)
                }
            }
        }
    }
}
