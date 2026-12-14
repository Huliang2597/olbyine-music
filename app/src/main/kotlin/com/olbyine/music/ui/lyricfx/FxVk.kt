// olbyine：Vulkan 底座（试验，目前只有隐喻在用）。
// 和 FxGl 一样画进自己的 ImageReader：原生库在这块 Surface 上建交换链，画完一帧就 present，
// 这边取出最新那张 HardwareBuffer 包成硬件 Bitmap 贴到 Compose 的 Canvas 上（晚一帧）。
// 原生部分在 app/src/main/cpp/fx/（libolbyinefx.so）；设备不支持 Vulkan 时 nativeCreate 返回 0，由调用方退回 GLES。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "FxVk"

internal object FxVkNative {
    /** 库能不能加载（不代表设备一定有可用的 Vulkan 驱动）。 */
    val loaded: Boolean by lazy {
        try {
            System.loadLibrary("olbyinefx")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "libolbyinefx unavailable", t)
            false
        }
    }

    /** 在 [surface] 上建 Vulkan 设备、交换链和隐喻的管线；失败返回 0。 */
    @JvmStatic external fun nativeCreate(surface: Surface, width: Int, height: Int): Long

    /** 上传一句布景（图集 RGBA8 + 顶点 + 索引），返回句柄（失败 0）。三个缓冲都必须是 direct。 */
    @JvmStatic external fun nativeUploadSet(ctx: Long, atlas: ByteBuffer, width: Int, height: Int, verts: FloatBuffer, vertFloats: Int, indices: IntBuffer, indexCount: Int): Int

    @JvmStatic external fun nativeDisposeSet(ctx: Long, handle: Int)

    /** 画一帧并 present；false 表示交换链 / 设备坏了。 */
    @JvmStatic external fun nativeRender(ctx: Long, params: FloatArray, shapes: FloatArray, shapeCount: Int, set: Int, indexCount: Int): Boolean

    @JvmStatic external fun nativeDestroy(ctx: Long)
}

internal object FxVk {
    private val thread by lazy { HandlerThread("lyricfx-vk").apply { start() } }
    val handler: Handler by lazy { Handler(thread.looper) }
}

/**
 * Vulkan 样式的基类，结构照抄 [FxGlRenderer]：子类在渲染线程上 [vkSetup] / [vkRender] / [vkRelease]。
 * 原生上下文建不起来或某帧画坏了，[broken] 变成 true，由外层换回 GLES 版本。
 */
internal abstract class FxVkRenderer(protected val env: FxEnv, scale: Float = 1f) : FxRenderer {
    protected val vkWidth = max(1, (env.width * scale).roundToInt())
    protected val vkHeight = max(1, (env.height * scale).roundToInt())

    private val reader: ImageReader = ImageReader.newInstance(
        vkWidth, vkHeight, PixelFormat.RGBA_8888, MAX_IMAGES,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
    )

    /** 原生上下文指针（只在渲染线程上用）。 */
    var context = 0L
        private set
    private var ready = false
    private val released = AtomicBoolean(false)
    @Volatile var broken = false
        private set
    private val pending = AtomicReference<FxGlFrame?>(null)
    private val spare = ArrayDeque<FxGlFrame>()
    private val posted = AtomicBoolean(false)
    private val held = ArrayDeque<Image>()
    private val latest = AtomicReference<Bitmap?>(null)
    private var lastDrawn: FxGlFrame? = null
    private val dst = Rect()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var softCopy: Bitmap? = null
    private var softFrom: Bitmap? = null
    private val started = AtomicBoolean(false)

    override val animatesWhenPaused: Boolean get() = true

    protected abstract fun vkSetup()
    protected abstract fun vkRender(frame: FxGlFrame): Boolean
    protected abstract fun vkRelease()

    private fun setup() {
        if (released.get()) return
        try {
            if (!FxVkNative.loaded) { broken = true; return }
            context = FxVkNative.nativeCreate(reader.surface, vkWidth, vkHeight)
            if (context == 0L) { broken = true; return }
            vkSetup()
            ready = true
        } catch (t: Throwable) {
            Log.w(TAG, "Vulkan setup failed", t)
            broken = true
        }
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        if (!released.get() && !broken) {
            if (started.compareAndSet(false, true)) FxVk.handler.post { setup() }
            val snap = synchronized(spare) { spare.removeFirstOrNull() } ?: FxGlFrame()
            snap.copyFrom(frame)
            pending.getAndSet(snap)?.let { old -> synchronized(spare) { spare.addLast(old) } }
            if (posted.compareAndSet(false, true)) FxVk.handler.post(renderTask)
        }
        val bmp = latest.get() ?: return
        dst.set(0, 0, env.width, env.height)
        if (canvas.isHardwareAccelerated) {
            canvas.drawBitmap(bmp, null, dst, paint)
        } else {
            if (softFrom !== bmp) { softCopy?.recycle(); softCopy = bmp.copy(Bitmap.Config.ARGB_8888, false); softFrom = bmp }
            softCopy?.let { canvas.drawBitmap(it, null, dst, paint) }
        }
    }

    private val renderTask = Runnable {
        posted.set(false)
        val f = pending.getAndSet(null) ?: return@Runnable
        try {
            if (!ready || released.get() || broken) return@Runnable
            val last = lastDrawn
            if (last != null && last.sameAs(f)) return@Runnable
            // 原生那边等 GPU 画完才 present，取出来的这张可以直接交给界面线程
            if (!vkRender(f)) { broken = true; return@Runnable }
            collect()
            lastDrawn?.let { old -> synchronized(spare) { spare.addLast(old) } }
            lastDrawn = f
            return@Runnable
        } catch (t: Throwable) {
            Log.w(TAG, "Vulkan frame failed", t)
            broken = true
        }
        synchronized(spare) { spare.addLast(f) }
    }

    private fun collect() {
        val img = try { reader.acquireLatestImage() } catch (_: IllegalStateException) { null } ?: return
        val hb = img.hardwareBuffer
        if (hb == null) { img.close(); return }
        val bmp = Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB))
        hb.close()
        if (bmp == null) { img.close(); return }
        held.addLast(img)
        latest.set(bmp)
        while (held.size > KEEP_IMAGES) held.removeFirst().close()
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        FxVk.handler.post {
            try {
                if (ready) vkRelease()
            } catch (t: Throwable) {
                Log.w(TAG, "Vulkan release failed", t)
            }
            if (context != 0L) FxVkNative.nativeDestroy(context)
            context = 0L
            ready = false
            held.forEach { it.close() }
            held.clear()
            reader.close()
        }
    }

    companion object {
        private const val MAX_IMAGES = 5
        private const val KEEP_IMAGES = 3
    }
}
