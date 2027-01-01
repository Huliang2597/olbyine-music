package io.github.neoruaa.glasmio.glass

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import io.github.neoruaa.glasmio.glass.render.LiquidMenuMaterialPool
import io.github.neoruaa.glasmio.glass.render.RuntimeShader
import io.github.neoruaa.glasmio.glass.render.RuntimeShaderCacheImpl
import io.github.neoruaa.glasmio.glass.render.RuntimeShaderPool
import java.lang.reflect.Proxy
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class MenuCaptureTest {
    private fun assertCovers(actual: Rect, target: Rect) {
        assertTrue(actual.left <= target.left && actual.top <= target.top &&
            actual.right >= target.right && actual.bottom >= target.bottom)
    }

    @Test fun springCaptureIncludesAllSamplesAndGrowsLessOften() {
        var oldChanges = 0
        var newChanges = 0
        var checked = 0
        for (rate in listOf(60, 90, 120, 144)) for (d in listOf(1f, 2.625f, 3.5f)) {
            for (height in listOf(180f, 362f, 660f)) for (above in listOf(false, true)) {
                val motion = LiquidMenuMorphMotion()
                val src = Rect(286f*d, 720f*d, 330f*d, 764f*d)
                val target = Rect(105f*d, (if (above) 764f-height else 720f)*d,
                    330f*d, (if (above) 764f else 720f+height)*d)
                motion.initialize(src, target, 34f*d, d)
                motion.setOpeningDirection(above)
                var original = target.inflate(56f*d)
                var actual = original
                var foreground = target.inflate(48f*d)
                for ((expand, duration) in listOf(true to .20f, false to .13f, true to 1.5f, false to 1.5f)) {
                    motion.retarget(expand)
                    for (n in 0..(rate*duration).toInt()) {
                        val settled = motion.advanceBy(1f / rate)
                        val frame = motion.frame
                        val support = frame.bounds.inflate(2f*abs(frame.lensAmount)+50f*d)
                        val portal = frame.bounds.inflate(abs(frame.lensAmount)+4f*frame.portalBlur+1f)
                        val previous = actual
                        val next = growMenuCapture(original, support, 0f)
                        actual = growMenuCapture(previous, support, 32f)
                        foreground = growMenuCapture(foreground, portal, 16f)
                        if (original != next) oldChanges++
                        if (actual != previous) newChanges++
                        original = next
                        assertCovers(actual, original)
                        assertCovers(actual, previous)
                        assertCovers(actual, support)
                        assertCovers(foreground, portal)
                        assertTrue(actual.width <= original.width + 64.01f && actual.height <= original.height + 64.01f)
                        checked++
                        if (settled) break
                    }
                }
            }
        }
        println("Spring frames=$checked originalBoundsChanges=$oldChanges alignedBoundsChanges=$newChanges")
        assertTrue(newChanges < oldChanges)
    }

    @Test fun opticalPassUsesExactlyTheOriginalPackingClip() {
        val rng = Random(17)
        repeat(10000) {
            val size = IntSize(rng.nextInt(120, 1400), rng.nextInt(140, 1800))
            val w = size.width.toFloat()
            val h = size.height.toFloat()
            val rect = Rect(rng.nextFloat()*w*.45f, rng.nextFloat()*h*.45f,
                w*(.5f+.5f*rng.nextFloat()), h*(.5f+.5f*rng.nextFloat()))
            val amount = rng.nextFloat()*400f-200f
            val input = NativeMenuTransitionRefraction(size, rect, Offset.Zero, Size.Zero, 0f, amount, false)
            val support = rect.inflate(2f*abs(amount)+1f)
            val expected = Rect(maxOf(0f, floor(support.left)), maxOf(0f, floor(support.top)),
                minOf(w, ceil(support.right)), minOf(h, ceil(support.bottom)))
            assertEquals(expected, menuOpticalOutput(size, input))
            assertEquals(Rect(0f, 0f, w, h), menuOpticalOutput(size, null))
        }
    }

    @Test fun singleLensUsesTheOriginalFieldAndNoSecondaryTexture() {
        assertTrue(LiquidMenuPortalShader.contains("uniform shader smoothedField"))
        assertNull(RuntimeShaderPool.uniformSlots(LiquidMenuPortalShader))
        for (managed in listOf(false, true)) {
            val a = liquidMenuOpticalProgram(if (managed) nativeRegularHardwareManagedSampling else nativeRegularHardwareSdrSampling)
            val b = ordinaryMenuCompletionProgram(managed)
            assertTrue(a.contains("uniform float4 menuOpticalBounds"))
            assertTrue(b.contains("nativeGlassAberrate("))
            for (shader in listOf(a, b)) {
                assertNotNull(RuntimeShaderPool.uniformSlots(shader))
                assertTrue(shader.contains("nativeGlassRoundedField((point + nativeFieldOrigin) - center, halfSize, cornerRadii, 0.5)"))
                assertFalse(shader.contains("smoothedField"))
                assertFalse(shader.contains("secondaryCenter"))
                assertEquals(1, Regex("half4 main\\(").findAll(shader).count())
                assertEquals(1, Regex("uniform shader content;").findAll(shader).count())
            }
        }
    }

    @Test fun reopenedScopesBorrowExclusivelyAndResetEveryUniform() {
        val source = ordinaryMenuCompletionProgram(false) + "\n// test lease"
        val key = "Glasmio.NativeControl.menuComplete.test"
        val reset = mutableSetOf<String>()
        val slots = RuntimeShaderPool.uniformSlots(source)!!.associate { it.name to it.count }
        fun scope() = RuntimeShaderCacheImpl(compile = {
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(RuntimeShader::class.java)) { _, method, args ->
                check(method.name == "setFloatUniform")
                val values = args[1] as FloatArray
                val uniform = args[0] as String
                check(slots[uniform] == values.size && values.all { it == 0f })
                reset.add(uniform)
                null
            } as RuntimeShader
        })
        val first = scope()
        val nested = scope()
        val one = first.obtainRuntimeShader(key, source)
        val two = nested.obtainRuntimeShader(key, source)
        assertNotSame(one, two)
        assertSame(one, first.obtainRuntimeShader(key, source))
        first.clear()
        assertEquals(slots.keys, reset)
        val reopened = scope()
        assertSame(one, reopened.obtainRuntimeShader(key, source))
        assertNull(LiquidMenuMaterialPool.acquire(source))
        assertSame(two, nested.obtainRuntimeShader(key, source))
        nested.clear()
        reopened.clear()
    }
}
