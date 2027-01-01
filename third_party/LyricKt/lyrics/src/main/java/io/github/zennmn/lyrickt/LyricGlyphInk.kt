package io.github.zennmn.lyrickt

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.Trace
import android.text.TextPaint
import android.util.DisplayMetrics
import android.util.LruCache
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Rasterizes the shaped text in its measured position once. Sampling the resulting texture
 * at fractional positions avoids the native text rasterizer snapping the animated baseline.
 */
internal class LyricGlyphInk private constructor(
    private val cache: Cache,
    private val shape: Shape,
    private val sourcePaint: TextPaint,
    shadowRadius: Float,
    private val originX: Float,
    private val originY: Float,
) {
    private val bodyBounds = RectF(originX, originY, originX + shape.width, originY + shape.height)
    private val haloBounds = RectF()
    private val paintedBodyBounds = RectF()
    private val haloKey = if (shadowRadius * shape.samples > 1f) HaloKey(shape, shadowRadius) else null
    private var haloQueued = false
    private var retainedBody: Texture? = null
    private var retainedHalo: Texture? = null
    val colorGlyph get() = shape.colorGlyph
    val hasHalo get() = haloKey != null

    fun drawHalo(
        canvas: Canvas,
        paint: Paint,
        alpha: Int,
        glowAlpha: Float,
        glowRadius: Float,
        scale: Float,
        shiftX: Float,
        shiftY: Float,
        retainTexture: Boolean = false,
    ) {
        val key = haloKey ?: return
        if (glowAlpha <= 0f) {
            releaseHalo()
            return
        }
        val glyph = retainedHalo ?: cache.haloTexture(key, retainTexture) {
            bodyTexture(retainTexture)
        }.also { if (retainTexture) retainedHalo = it }
        // Fade in the cached full-radius shadow during the initial radius ramp.
        val fraction = (glowRadius / key.radius).coerceIn(0f, 1f)
        val x = originX + glyph.x / glyph.density
        val y = originY + glyph.y / glyph.density
        val halo = glyph.bitmap
        haloBounds.set(x * scale + shiftX, y * scale + shiftY,
            (x + halo.width / glyph.density) * scale + shiftX,
            (y + halo.height / glyph.density) * scale + shiftY)
        paint.alpha = (alpha * glowAlpha * fraction).roundToInt()
        cache.drawTexture(canvas, halo, haloBounds, paint)
    }

    fun drawBody(
        canvas: Canvas,
        paint: Paint,
        alpha: Int,
        scale: Float,
        shiftX: Float,
        shiftY: Float,
        warmHalo: Boolean = false,
        retainTexture: Boolean = false,
    ) {
        val glyph = bodyTexture(retainTexture)
        if (warmHalo && haloKey != null && !haloQueued) {
            haloQueued = cache.prepareHalo(haloKey, glyph)
        }
        paint.alpha = alpha
        val bounds = if (scale == 1f && shiftX == 0f && shiftY == 0f) {
            bodyBounds
        } else {
            paintedBodyBounds.apply {
                set(bodyBounds.left * scale + shiftX, bodyBounds.top * scale + shiftY,
                    bodyBounds.right * scale + shiftX, bodyBounds.bottom * scale + shiftY)
            }
        }
        cache.drawTexture(canvas, glyph.bitmap, bounds, paint)
    }

    fun releaseHalo() {
        if (retainedHalo == null) return
        retainedHalo = null
        cache.release(checkNotNull(haloKey))
    }

    fun releaseTextures() {
        releaseHalo()
        if (retainedBody != null) {
            retainedBody = null
            cache.release(shape)
        }
        haloQueued = false
    }

    private fun bodyTexture(retain: Boolean): Texture =
        retainedBody ?: cache.bodyTexture(shape, sourcePaint, retain).also {
            if (retain) retainedBody = it
        }

    internal data class Texture(
        val bitmap: Bitmap,
        val density: Float,
        val x: Int = 0,
        val y: Int = 0,
    )

    internal sealed interface TextureKey

    internal data class HaloKey(val shape: Shape, val radius: Float) : TextureKey

    internal data class Shape(
        val text: String,
        val rtl: Boolean,
        val typeface: Typeface?,
        val size: Float,
        val tracking: Float,
        val flags: Int,
        val leftPadding: Int,
        val baseline: Int,
        val width: Int,
        val height: Int,
    ) : TextureKey {
        val samples: Int get() = if (width <= 2_048 && height <= 1_024 && width * height <= 96_000) 2 else 1
        // Row workers read this too.
        val colorGlyph: Boolean by lazy(LazyThreadSafetyMode.PUBLICATION) {
            var offset = 0
            while (offset < text.length) {
                val point = text.codePointAt(offset)
                if (point == 0xFE0F || UCharacter.hasBinaryProperty(point, UProperty.EMOJI_PRESENTATION)) {
                    return@lazy true
                }
                offset += Character.charCount(point)
            }
            false
        }
    }

    class Cache(private val maxBytes: Int = 1_536 * 1024) {
        internal data class Stats(
            val hits: Long,
            val misses: Long,
            val entries: Int,
            val bytes: Int,
            val maxBytes: Int,
        )

        private val entries = object : LruCache<TextureKey, Texture>(maxBytes) {
            override fun sizeOf(key: TextureKey, value: Texture): Int = value.bitmap.allocationByteCount
        }
        private class Retained(val texture: Texture, var users: Int = 1)

        // Visible rows share these references on the UI thread. An active body survives
        // cache pressure until its row releases it, even if halo prewarm fills the LRU.
        private val retained = HashMap<TextureKey, Retained>()
        private val queuedHalos = HashSet<HaloKey>()
        // Bodies being drawn right now, so the UI thread and the row workers never draw one twice.
        private val drawing = HashMap<Shape, FutureTask<Texture>>()
        private val shaderToBand = Matrix()
        private val shaderToBitmap = Matrix()

        /**
         * Set for a window in HDR mode. Skia converts both the plain paint color and the alpha mask to the
         * extended range there, which turns white ink gray. A color filter takes the path that converts once.
         */
        internal var extendedRange = false

        internal fun drawTexture(canvas: Canvas, bitmap: Bitmap, bounds: RectF, paint: Paint) {
            val shader = paint.shader
            val filter = if (extendedRange && shader == null && bitmap.config == Bitmap.Config.ALPHA_8) whiteInk else null
            if (paint.colorFilter !== filter) paint.colorFilter = filter
            if (shader == null || bitmap.config != Bitmap.Config.ALPHA_8) {
                canvas.drawBitmap(bitmap, null, bounds, paint)
                return
            }

            // Alpha masks sample their paint shader in bitmap space. Make the bitmap
            // placement explicit and undo it in the shader to keep the feather in band space.
            val scaleX = bounds.width() / bitmap.width
            val scaleY = bounds.height() / bitmap.height
            val hasShaderMatrix = shader.getLocalMatrix(shaderToBand)
            shaderToBitmap.setScale(1f / scaleX, 1f / scaleY)
            shaderToBitmap.preTranslate(-bounds.left, -bounds.top)
            if (hasShaderMatrix) shaderToBitmap.preConcat(shaderToBand)

            val saved = canvas.save()
            try {
                canvas.translate(bounds.left, bounds.top)
                canvas.scale(scaleX, scaleY)
                shader.setLocalMatrix(shaderToBitmap)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            } finally {
                shader.setLocalMatrix(if (hasShaderMatrix) shaderToBand else null)
                canvas.restoreToCount(saved)
            }
        }

        fun get(
            text: String,
            start: Int,
            end: Int,
            rtl: Boolean,
            paint: TextPaint,
            x: Float,
            width: Float,
            top: Float,
            bottom: Float,
            baseline: Float,
            shadowRadius: Float,
        ): LyricGlyphInk {
            val pad = ceil(paint.textSize * .25f).toInt().coerceAtLeast(3)
            // Placement stays fractional on the quad. The same run has one cache key
            // even when it occurs at a different fractional x in another bubble or word cell.
            val shape = Shape(
                text.substring(start, end), rtl, paint.typeface, paint.textSize, paint.letterSpacing, paint.flags,
                pad, (baseline - top).roundToInt() + pad,
                (ceil(width).toInt() + pad * 2).coerceAtLeast(1),
                (ceil(bottom - top).toInt() + pad * 2).coerceAtLeast(1),
            )
            return LyricGlyphInk(this, shape, paint, shadowRadius, x - pad, top - pad)
        }

        internal fun bodyTexture(shape: Shape, paint: TextPaint, retain: Boolean): Texture = texture(shape, retain) {
            LyricWork.timed(LyricWork.lateInks, LyricWork.lateInkNanos) { drawBodyOnce(shape, paint) }
        }

        /** Draws [shape] here, or waits for the thread that is already drawing the same glyph. */
        private fun drawBodyOnce(shape: Shape, paint: TextPaint): Texture {
            val task = synchronized(drawing) {
                drawing.getOrPut(shape) {
                    FutureTask {
                        val tracing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Trace.isEnabled()
                        if (tracing) Trace.beginSection("LyricKt.glyphRaster")
                        try {
                            rasterize(shape, paint).also {
                                it.bitmap.prepareToDraw()
                                entries.put(shape, it)
                            }
                        } finally {
                            if (tracing) Trace.endSection()
                        }
                    }
                }
            }
            task.run()
            return try {
                task.get()
            } catch (failure: ExecutionException) {
                throw failure.cause ?: failure
            } finally {
                synchronized(drawing) { if (drawing[shape] === task) drawing.remove(shape) }
            }
        }

        /**
         * Draws the glyph bodies of a measured row on a worker and uploads them between frames. [ready] runs on
         * the main thread. Returns null when every body is already available. The textures are identical to the
         * ones a draw pass would have created, which still draws whatever has not arrived when it needs it.
         */
        internal fun prepareBodies(inks: List<LyricGlyphInk>, ready: (RowWork) -> Unit): RowWork? {
            var missing: LinkedHashMap<Shape, TextPaint>? = null
            for (ink in inks) {
                val shape = ink.shape
                if (ink.retainedBody != null || retained.containsKey(shape) || missing?.containsKey(shape) == true ||
                    entries.get(shape) != null) continue
                (missing ?: LinkedHashMap<Shape, TextPaint>().also { missing = it })[shape] = ink.sourcePaint
            }
            val wanted = missing ?: return null
            // The row keeps changing its own paints while it draws.
            val copies = java.util.IdentityHashMap<TextPaint, TextPaint>()
            val jobs = wanted.map { (shape, paint) -> shape to copies.getOrPut(paint) { TextPaint(paint) } }
            val work = RowWork()
            rowWorkers.execute {
                try {
                    // From the end: a draw pass that cannot wait starts at the beginning and meets this worker.
                    for (index in jobs.indices.reversed()) {
                        if (work.cancelled) return@execute
                        val (shape, paint) = jobs[index]
                        if (entries.get(shape) == null) {
                            drawBodyOnce(shape, paint)
                            LyricWork.earlyInks.incrementAndGet()
                        }
                    }
                } catch (_: Throwable) {
                    // The draw pass repeats the work and reports its own error.
                }
                if (!work.cancelled) mainThread.post { ready(work) }
            }
            return work
        }

        internal fun haloTexture(key: HaloKey, retain: Boolean, body: () -> Texture): Texture =
            texture(key, retain) { rasterizeHalo(key, body()) }

        private inline fun texture(key: TextureKey, retain: Boolean, create: () -> Texture): Texture {
            val resident = retained[key]
            if (resident != null) {
                if (retain) resident.users++
                return resident.texture
            }
            val texture = entries.get(key) ?: create()
            if (retain) retained[key] = Retained(texture)
            return texture
        }

        internal fun release(key: TextureKey) {
            val resident = checkNotNull(retained[key])
            resident.users--
            if (resident.users == 0) {
                retained.remove(key)
                entries.put(key, resident.texture)
            }
        }

        /** Warm only glyphs that were drawn, with a bounded backlog during rapid scrolling. */
        internal fun prepareHalo(key: HaloKey, body: Texture): Boolean {
            if (retained.containsKey(key) || entries.get(key) != null) return true
            synchronized(queuedHalos) {
                if (key in queuedHalos) return true
                if (queuedHalos.size >= MAX_QUEUED_HALOS) return false
                queuedHalos.add(key)
            }
            haloWorker.execute {
                try {
                    if (entries.get(key) == null) rasterizeHalo(key, body, prewarm = true)
                } finally {
                    synchronized(queuedHalos) { queuedHalos.remove(key) }
                }
            }
            return true
        }

        internal fun statsForTest(): Stats = Stats(
            hits = entries.hitCount().toLong(),
            misses = entries.missCount().toLong(),
            entries = entries.snapshot().size,
            bytes = entries.size(),
            maxBytes = maxBytes,
        )

        private fun rasterize(shape: Shape, paint: TextPaint): Texture {
            // Two samples per axis leave enough precision for a 0.05em float even
            // with the fixed-point bilinear path used by software Canvas.
            val samples = shape.samples
            val density = samples.toFloat()
            val config = if (shape.colorGlyph) Bitmap.Config.ARGB_8888 else Bitmap.Config.ALPHA_8
            val body = Bitmap.createBitmap(shape.width * samples, shape.height * samples, config)
            body.density = Bitmap.DENSITY_NONE
            Canvas(body).apply {
                scale(density, density)
                drawTextRun(shape.text, 0, shape.text.length, 0, shape.text.length,
                    shape.leftPadding.toFloat(), shape.baseline.toFloat(), shape.rtl, paint)
            }
            return Texture(body, density)
        }

        private fun rasterizeHalo(key: HaloKey, body: Texture, prewarm: Boolean = false): Texture {
            val tracing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Trace.isEnabled()
            if (tracing) {
                Trace.beginSection(if (prewarm) "LyricKt.haloPrewarm" else "LyricKt.haloRaster")
            }
            try {
                val offset = IntArray(2)
                val sigma = key.radius * body.density / 2f
                // Match the CSS text-shadow sigma in Android's mask filter.
                val blur = Paint().apply {
                    color = Color.WHITE
                    maskFilter = BlurMaskFilter((sigma - .5f) / .57735026f, BlurMaskFilter.Blur.NORMAL)
                }
                val halo = body.bitmap.extractAlpha(blur, offset).apply {
                    density = Bitmap.DENSITY_NONE
                }
                val texture = Texture(halo, body.density, offset[0], offset[1])
                // A frame can need the halo before the worker finishes. Keep the texture
                // already published by either path so its GPU upload can be reused.
                val published = synchronized(entries) { entries.get(key) ?: texture.also { entries.put(key, it) } }
                if (published === texture) halo.prepareToDraw()
                return published
            } finally {
                if (tracing) Trace.endSection()
            }
        }

        internal class RowWork {
            @Volatile var cancelled = false
        }

        companion object {
            private const val MIN_LYRIC_BYTES = 20 * 1024 * 1024
            private const val MAX_LYRIC_BYTES = 40 * 1024 * 1024
            private const val REFERENCE_SCALED_DENSITY = 3f
            private const val MAX_QUEUED_HALOS = 16
            private const val ROW_WORKERS = 3
            private val whiteInk = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            private val mainThread by lazy { Handler(Looper.getMainLooper()) }
            private val rowWorkers = ThreadPoolExecutor(
                ROW_WORKERS, ROW_WORKERS, 10L, TimeUnit.SECONDS, LinkedBlockingQueue(),
            ) { work ->
                Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
                    work.run()
                }, "LyricKt ink").apply { isDaemon = true }
            }.apply { allowCoreThreadTimeOut(true) }
            private val haloWorker = Executors.newSingleThreadExecutor { work ->
                Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    work.run()
                }, "LyricKt glow").apply { isDaemon = true }
            }

            /**
             * Leaves room for both the outgoing and incoming lyric viewports during a seek.
             * At ordinary phone density this is 20 MiB. Larger text scales grow the budget
             * quadratically, capped at 40 MiB.
             */
            internal fun forLyrics(metrics: DisplayMetrics): Cache =
                Cache(recommendedBytesFor(metrics))

            internal fun recommendedBytesFor(metrics: DisplayMetrics): Int {
                val scale = (metrics.scaledDensity / REFERENCE_SCALED_DENSITY).coerceAtLeast(1f)
                val scaled = (MIN_LYRIC_BYTES.toDouble() * scale * scale).roundToLong()
                return scaled.coerceIn(MIN_LYRIC_BYTES.toLong(), MAX_LYRIC_BYTES.toLong()).toInt()
            }
        }
    }
}
