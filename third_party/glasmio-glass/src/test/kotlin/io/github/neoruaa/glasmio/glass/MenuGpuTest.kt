package io.github.neoruaa.glasmio.glass

import android.view.WindowManager
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupProperties
import io.github.neoruaa.glasmio.glass.render.highlight.NativeVibrantColorMatrix
import io.github.neoruaa.glasmio.menu.menuPopupProperties
import org.junit.Assert.*
import org.junit.Test

class MenuGpuTest {
    @Test fun onlyTheHardwareBitChangesOnOpenAndClose() {
        // Compose hides the raw flags. Inspect the real dependency in this JVM test only.
        val flags = PopupProperties::class.java.getDeclaredField("flags").apply { isAccessible = true }
        for (expanded in listOf(true, false, true)) {
            val original = PopupProperties(
                focusable = expanded, dismissOnBackPress = expanded,
                dismissOnClickOutside = expanded, clippingEnabled = false,
            )
            val current = menuPopupProperties(expanded)
            assertEquals(flags.getInt(original) or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                flags.getInt(current))
            assertEquals(original.securePolicy, current.securePolicy)
            assertEquals(original.focusable, current.focusable)
            assertEquals(original.clippingEnabled, current.clippingEnabled)
            assertEquals(original.dismissOnBackPress, current.dismissOnBackPress)
            assertEquals(original.dismissOnClickOutside, current.dismissOnClickOutside)
            assertEquals(original.excludeFromSystemGesture, current.excludeFromSystemGesture)
            assertEquals(original.usePlatformDefaultWidth, current.usePlatformDefaultWidth)
        }
    }

    @Test fun retainOnlyTheLiveChildDrawAndInvalidateOnEveryInputChange() {
        data class Child(var frame: Int)
        val cache = MenuOpticalInput<Child>()
        var child = Child(0)
        var logical = IntSize(331, 744)
        var backing = IntSize(384, 768)
        var density = 2.625f
        var fontScale = 1f
        var direction = LayoutDirection.Ltr
        var records = 0
        var recorded: Child? = null
        fun submit(hardware: Boolean = true) {
            cache.record(hardware, child, logical, backing, density, fontScale, direction) {
                recorded = child
                records++
            }
            assertSame(child, recorded)
            assertEquals(child.frame, recorded!!.frame)
        }
        repeat(120) { child.frame = it; submit() }
        assertEquals(1, records)
        child = child.copy()
        submit()
        logical = IntSize(332, 744)
        submit()
        backing = IntSize(384, 832)
        submit()
        density = 3.5f
        submit()
        fontScale = 1.3f
        submit()
        direction = LayoutDirection.Rtl
        submit()
        submit()
        assertEquals(7, records)
        submit(false)
        submit(false)
        submit()
        submit()
        assertEquals(10, records)
        cache.clear()
        submit()
        assertEquals(11, records)
        assertThrows(IllegalStateException::class.java) {
            cache.record(true, child.copy(), logical, backing, density, fontScale, direction) {
                error("interrupted recording")
            }
        }
        submit()
        assertEquals(12, records)
    }

    @Test fun highlightUniformsMatchUncachedUploadsIncludingReversalsAndNewBuilders() {
        val cache = MenuUniformBinding<Int>()
        val expected = NativeVibrantColorMatrix.HighlightInterpolation()
        val actual = NativeVibrantColorMatrix.HighlightInterpolation()
        val reference = mutableMapOf<String, List<Int>>()
        val live = mutableMapOf<String, List<Int>>()
        var builder = Any()
        var revision = 1
        var writes = 0
        fun draw(fraction: Float) {
            expected.configure(fraction) { name, values -> reference[name] = values.map(Float::toRawBits) }
            cache.bind(builder, revision, fraction.toRawBits()) {
                actual.configure(fraction) { name, values ->
                    live[name] = values.map(Float::toRawBits)
                    writes++
                }
            }
            assertEquals(reference, live)
        }
        repeat(120) { draw(0f) }
        assertEquals(6, writes)
        for (t in listOf(.125f, .5f, 1f, 1f, .5f, .125f, 0f)) draw(t)
        assertEquals(42, writes)
        live.clear()
        revision++
        draw(0f)
        live.clear()
        builder = Any()
        draw(0f)
        assertEquals(54, writes)
    }

    @Test fun opticalGridIsUploadedAgainAfterChangesOrInterruptedBinding() {
        val cache = MenuUniformBinding<Any>()
        val shader = Any()
        val grid = Any()
        var writes = 0
        repeat(120) { cache.bind(shader, 1, grid) { writes++ } }
        assertEquals(1, writes)
        cache.bind(shader, 1, Any()) { writes++ }
        cache.bind(shader, 1, grid) { writes++ }
        assertThrows(IllegalStateException::class.java) {
            cache.bind(shader, 1, Any()) { error("partial upload") }
        }
        cache.bind(shader, 1, grid) { writes++ }
        cache.bind(shader, 2, grid) { writes++ }
        cache.bind(Any(), 2, grid) { writes++ }
        assertEquals(6, writes)
    }
}
