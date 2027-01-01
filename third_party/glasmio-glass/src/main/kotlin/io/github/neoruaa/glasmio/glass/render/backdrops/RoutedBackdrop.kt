// Added by Olbyine.
package io.github.neoruaa.glasmio.glass.render.backdrops

import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.glass.render.Backdrop

/**
 * Draws whichever captures currently hold the pixels behind its consumers, bottom first. HWUI walks a captured page
 * once per reference, and captures nested in that page multiply. A consumer that can name the one capture below it
 * avoids the whole page. Changing [sources] only records again: consumers keep their nodes, layers and programs.
 */
@Stable
class RoutedBackdrop(sources: List<LayerBackdrop>) : Backdrop {
    var sources: List<LayerBackdrop> = sources
        private set

    private val observers = LinkedHashMap<() -> Unit, List<() -> Unit>>()

    override val isCoordinatesDependent: Boolean get() = true

    fun route(next: List<LayerBackdrop>) {
        if (next == sources) return
        sources = next
        for (entry in observers.entries) {
            val previous = entry.value
            entry.setValue(next.map { it.observeSourceChanges(entry.key) })
            previous.forEach { it() }
        }
        observers.keys.toList().forEach { it() }
    }

    override fun observeSourceChanges(observer: () -> Unit): () -> Unit {
        observers.put(observer, sources.map { it.observeSourceChanges(observer) })
        return { observers.remove(observer)?.forEach { it() } }
    }

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        for (source in sources) with(source) { drawBackdrop(density, coordinates, layerBlock) }
    }
}
