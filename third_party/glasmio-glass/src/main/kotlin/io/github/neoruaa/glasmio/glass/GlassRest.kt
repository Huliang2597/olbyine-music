// Added by Olbyine.
package io.github.neoruaa.glasmio.glass

import android.view.View
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * A page that is kept composed while another page covers it completely.
 *
 * HWUI renders every layer whose content changed, even below a parent with zero opacity. A hidden lens over a moving
 * background would therefore run all its filters in every frame. While [resting], lenses leave the frame and stop
 * observing their source; the first visible frame records them again.
 */
@Stable
interface GlassRest {
    /** The composition the page belongs to. A dialog or menu opened from the page has its own and never rests. */
    val view: View

    /** Snapshot-backed, so a lens draws again in the same frame in which the page returns. */
    val resting: Boolean
}

val LocalGlassRest = staticCompositionLocalOf<GlassRest?> { null }
