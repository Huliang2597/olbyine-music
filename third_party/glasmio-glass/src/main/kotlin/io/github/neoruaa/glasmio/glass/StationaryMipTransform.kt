// Modified by Olbyine: a joined mip chain can be reprojected too.
package io.github.neoruaa.glasmio.glass

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntSize
import io.github.neoruaa.glasmio.glass.render.Backdrop

internal fun GraphicsLayerScope.canReprojectMip(): Boolean =
    scaleX.isFinite() && scaleX > 0f && scaleX != 1f && scaleX == scaleY &&
        translationX == 0f && translationY == 0f && rotationX == 0f && rotationY == 0f && rotationZ == 0f

/** Keep the padded background in screen space. Only its lookup changes during a popover spring. */
internal class StationaryMipTransform(
    private val owner: Backdrop,
    private val origin: Offset,
    private val size: Size,
    private val padding: Float,
    private val revision: Int?,
    private val pivot: Offset,
    val scale: Float,
) {
    fun sharesCapture(other: StationaryMipTransform?): Boolean = other != null &&
        owner === other.owner && origin == other.origin && size == other.size &&
        padding == other.padding && revision == other.revision

    // Use actual tile dimensions: odd-sized mip levels do not halve exactly.
    fun tilePivot(base: IntSize, tile: IntSize) = Offset(
        pivot.x * tile.width / base.width,
        pivot.y * tile.height / base.height,
    )

    fun draw(scope: DrawScope, layer: GraphicsLayer, base: IntSize, tile: IntSize) =
        transform(scope, base, tile) { drawLayer(layer) }

    inline fun transform(scope: DrawScope, base: IntSize, tile: IntSize, block: DrawScope.() -> Unit) = with(scope) {
        scale(1f / scale, 1f / scale, tilePivot(base, tile)) { block() }
    }
}
