// olbyine：着色器系样式（隐喻、雾笺、镜台、绘光、町景）共用的底座。
// OpenGL ES 3：所有 GL 工作都在一条独立线程上做；每个渲染器画进自己的 ImageReader，
// 画好的那张 HardwareBuffer 包成硬件 Bitmap，在 Compose 的 Canvas 上直接贴出来（晚一帧）。
// Vulkan（雾笺 / 镜台 / 绘光 / 町景）：同一套渲染代码经 Gx 转给原生执行器，画进自己分配的 HardwareBuffer 环，
// 提交第 N 帧后等第 N-1 帧画完再贴出来（晚两帧，CPU 和 GPU 能重叠）；建不起来或中途出错时由 [FxGpuAuto] 换回 OpenGL ES。
// 这样背景、字幕、预览卡片都照旧走 FxStack，不用为 GL 另开一套视图。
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
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "FxGl"
private const val EGL_OPENGL_ES3_BIT = 0x40

/** 共用的 GL 线程和 EGL 上下文；有渲染器在用时才建上下文，最后一个走了就拆掉。 */
internal object FxGl {
    private val thread by lazy { HandlerThread("lyricfx-gl").apply { start() } }
    val handler: Handler by lazy { Handler(thread.looper) }

    var display: EGLDisplay = EGL14.EGL_NO_DISPLAY; private set
    var context: EGLContext = EGL14.EGL_NO_CONTEXT; private set
    var config: EGLConfig? = null; private set
    private var users = 0
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE

    /** GL 线程上调用。 */
    fun acquire(): Boolean {
        if (context != EGL14.EGL_NO_CONTEXT) { users++; return true }
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (d == EGL14.EGL_NO_DISPLAY) return false
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(d, ver, 0, ver, 1)) return false
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(d, attribs, 0, configs, 0, 1, n, 0) || n[0] < 1) return false
        val ctx = EGL14.eglCreateContext(d, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return false
        display = d; context = ctx; config = configs[0]
        pbuffer = EGL14.eglCreatePbufferSurface(d, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        users = 1
        return true
    }

    /** GL 线程上调用：在没有自己窗口的时候（建立/释放资源）借一块 1×1 的离屏面。 */
    fun makeIdleCurrent() {
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
    }

    fun release() {
        if (users <= 0) return
        users--
        if (users > 0) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
        EGL14.eglDestroyContext(display, context)
        pbuffer = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
    }
}

/** 每帧交给 GL 线程的快照：UI 线程的 FxFrame 会被下一帧改掉，不能直接递过去。 */
internal class FxGlFrame {
    var time = 0.0
    var wallTime = 0.0
    var lineIndex = -1
    var paused = false
    var power = 0f
    var bass = 0f
    var mid = 0f
    var treble = 0f
    var vocal = 0f
    var beat = 0f

    fun copyFrom(f: FxFrame) {
        time = f.time; wallTime = f.wallTime; lineIndex = f.lineIndex; paused = f.paused
        power = f.audio.power; bass = f.audio.bass; mid = f.audio.mid; treble = f.audio.treble; vocal = f.audio.vocal; beat = f.audio.beat
    }

    fun sameAs(o: FxGlFrame) = time == o.time && paused == o.paused && power == o.power && beat == o.beat
}

/**
 * 着色器样式的基类。子类只管三件事（都在渲染线程上）：[glSetup] 建资源、[glRender] 画一帧、[glRelease] 拆资源，
 * 图形调用一律走 [gx]（OpenGL ES 时直接转给 GLES30，Vulkan 时转给原生执行器）。
 * [scale] 是相对屏幕像素的渲染倍率：字形外的东西都是软的，降一点分辨率省电。
 * [outScale] 是交出去的画面（帧缓冲 0）的倍率，默认和 [scale] 一样；做超分的子类按 [scale] 画、自己放大到 [outScale]。
 * [vulkan] 为真时走 Vulkan；出了错 [broken] 变成 true，由 [FxGpuAuto] 换成 OpenGL ES 版本。
 */
internal abstract class FxGlRenderer(protected val env: FxEnv, scale: Float = 1f, private val vulkan: Boolean = false, outScale: Float = scale) : FxRenderer {
    protected val glWidth = max(1, (env.width * scale).roundToInt())
    protected val glHeight = max(1, (env.height * scale).roundToInt())
    /** 帧缓冲 0 的尺寸。 */
    protected val outWidth = max(glWidth, (env.width * outScale).roundToInt())
    protected val outHeight = max(glHeight, (env.height * outScale).roundToInt())

    private val reader: ImageReader? = if (vulkan) null else ImageReader.newInstance(
        outWidth, outHeight, PixelFormat.RGBA_8888, MAX_IMAGES,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
    )
    private val handler: Handler get() = if (vulkan) FxVk.handler else FxGl.handler
    private var surface: EGLSurface? = null

    // Vulkan
    private var vk: GxVk? = null
    private var vkCtx = 0L
    private var vkBuffers: Array<HardwareBuffer>? = null
    private var vkBitmaps: Array<Bitmap?> = emptyArray()
    private var vkUnpublished = false

    /** Vulkan 后端坏了（建不起来或某帧出错），外层该换回 OpenGL ES。 */
    @Volatile var broken = false
        private set
    private var ready = false
    private val released = AtomicBoolean(false)
    @Volatile private var failed = false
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
    private var acquired = false

    /** 着色器样式在暂停时也得接着出帧（晚一帧的画面要补上），由基类判断画面是否真的变了。 */
    override val animatesWhenPaused: Boolean get() = true

    protected abstract fun glSetup()
    protected abstract fun glRender(frame: FxGlFrame)
    protected abstract fun glRelease()

    /** 同样的输入是否还要重画（有自己时钟的动画返回 true）。 */
    protected open fun animatesStill(frame: FxGlFrame): Boolean = false

    private fun setup() {
        if (released.get()) return
        if (vulkan) { setupVk(); return }
        try {
            if (!FxGl.acquire()) { failed = true; return }
            acquired = true
            val s = EGL14.eglCreateWindowSurface(FxGl.display, FxGl.config, reader!!.surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (s == null || s == EGL14.EGL_NO_SURFACE) { failed = true; return }
            surface = s
            EGL14.eglMakeCurrent(FxGl.display, s, s, FxGl.context)
            EGL14.eglSwapInterval(FxGl.display, 0)
            glSetup()
            ready = true
        } catch (t: Throwable) {
            Log.w(TAG, "GL setup failed", t)
            failed = true
        }
    }

    private fun setupVk() {
        try {
            if (!FxVkNative.loaded) { broken = true; return }
            val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
            val bufs = Array(VK_SLOTS) { HardwareBuffer.create(outWidth, outHeight, HardwareBuffer.RGBA_8888, 1, usage) }
            vkBuffers = bufs
            vkCtx = GxVkNative.nativeGxCreate(bufs, outWidth, outHeight, System.getProperty("java.io.tmpdir") ?: "")
            if (vkCtx == 0L) { broken = true; return }
            vkBitmaps = Array(VK_SLOTS) { Bitmap.wrapHardwareBuffer(bufs[it], ColorSpace.get(ColorSpace.Named.SRGB)) }
            val info = GxVkNative.nativeGxInfo(vkCtx)
            val g = GxVk(GxVkJniSink(vkCtx), outWidth, outHeight, info[0], info[1])
            vk = g
            GxCurrent.local.set(g)
            glSetup()
            g.flush()
            if (g.failed) { broken = true; return }
            ready = true
        } catch (t: Throwable) {
            Log.w(TAG, "Vulkan setup failed", t)
            broken = true
        } finally {
            GxCurrent.local.remove()
        }
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        if (!released.get() && !failed && !broken) {
            // 子类的字段要等构造完才齐，所以第一次画的时候才去渲染线程建资源
            if (started.compareAndSet(false, true)) handler.post { setup() }
            val snap = synchronized(spare) { spare.removeFirstOrNull() } ?: FxGlFrame()
            snap.copyFrom(frame)
            pending.getAndSet(snap)?.let { old -> synchronized(spare) { spare.addLast(old) } }
            if (posted.compareAndSet(false, true)) handler.post(renderTask)
        }
        val bmp = latest.get() ?: return
        dst.set(0, 0, env.width, env.height)
        if (canvas.isHardwareAccelerated) {
            canvas.drawBitmap(bmp, null, dst, paint)
        } else {
            // 软件画布（截图、某些预览路径）画不了硬件位图，拷一份
            if (softFrom !== bmp) { softCopy?.recycle(); softCopy = bmp.copy(Bitmap.Config.ARGB_8888, false); softFrom = bmp }
            softCopy?.let { canvas.drawBitmap(it, null, dst, paint) }
        }
    }

    private val renderTask = Runnable {
        posted.set(false)
        val f = pending.getAndSet(null) ?: return@Runnable
        if (vulkan) { renderVk(f); return@Runnable }
        try {
            if (!ready || released.get() || failed) return@Runnable
            val last = lastDrawn
            if (last != null && last.sameAs(f) && !animatesStill(f)) return@Runnable
            val surface = surface ?: return@Runnable
            EGL14.eglMakeCurrent(FxGl.display, surface, surface, FxGl.context)
            GLES30.glViewport(0, 0, glWidth, glHeight)
            glRender(f)
            // 等 GPU 画完再交出去：硬件位图会被界面线程的 RenderThread 直接采样
            GLES30.glFinish()
            EGL14.eglSwapBuffers(FxGl.display, surface)
            collect()
            lastDrawn?.let { old -> synchronized(spare) { spare.addLast(old) } }
            lastDrawn = f
            return@Runnable
        } catch (t: Throwable) {
            Log.w(TAG, "GL frame failed", t)
            failed = true
        }
        synchronized(spare) { spare.addLast(f) }
    }

    private fun renderVk(f: FxGlFrame) {
        val g = vk
        try {
            if (g == null || !ready || released.get() || broken) return
            val last = lastDrawn
            if (last != null && last.sameAs(f) && !animatesStill(f)) {
                // 画面没变：把还没贴出去的最后一帧等完贴上
                if (vkUnpublished) {
                    vkUnpublished = false
                    val s = GxVkNative.nativeGxFinish(vkCtx)
                    if (s == -2) broken = true else if (s >= 0) publish(s)
                }
                return
            }
            GxCurrent.local.set(g)
            glRender(f)
            g.flush()
            if (g.failed) { broken = true; return }
            val s = GxVkNative.nativeGxEndFrame(vkCtx)
            if (s == -2) { broken = true; return }
            vkUnpublished = true
            if (s >= 0) publish(s)
            lastDrawn?.let { old -> synchronized(spare) { spare.addLast(old) } }
            lastDrawn = f
            return
        } catch (t: Throwable) {
            Log.w(TAG, "Vulkan frame failed", t)
            broken = true
        } finally {
            GxCurrent.local.remove()
        }
        synchronized(spare) { spare.addLast(f) }
    }

    private fun publish(slot: Int) {
        vkBitmaps.getOrNull(slot)?.let { latest.set(it) }
    }

    private fun collect() {
        val reader = reader ?: return
        val img = try { reader.acquireLatestImage() } catch (_: IllegalStateException) { null } ?: return
        val hb = img.hardwareBuffer
        if (hb == null) { img.close(); return }
        val bmp = Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB))
        hb.close()
        if (bmp == null) { img.close(); return }
        held.addLast(img)
        latest.set(bmp)
        // 留着最近几张：界面线程可能还在画上一张，太早还回去会被下一帧写花
        while (held.size > KEEP_IMAGES) held.removeFirst().close()
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        if (vulkan) {
            FxVk.handler.post {
                val g = vk
                try {
                    if (ready && g != null) {
                        GxCurrent.local.set(g)
                        glRelease()
                        g.flush()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Vulkan release failed", t)
                } finally {
                    GxCurrent.local.remove()
                }
                if (vkCtx != 0L) GxVkNative.nativeGxDestroy(vkCtx)
                vkCtx = 0L
                vk = null
                ready = false
                vkBuffers?.forEach { it.close() }
                vkBuffers = null
            }
            return
        }
        FxGl.handler.post {
            try {
                val s = surface
                if (ready && s != null) {
                    EGL14.eglMakeCurrent(FxGl.display, s, s, FxGl.context)
                    glRelease()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "GL release failed", t)
            }
            surface?.let {
                FxGl.makeIdleCurrent()
                EGL14.eglDestroySurface(FxGl.display, it)
                surface = null
            }
            if (acquired) FxGl.release()
            acquired = false
            ready = false
            held.forEach { it.close() }
            held.clear()
            reader?.close()
        }
    }

    companion object {
        private const val MAX_IMAGES = 5
        private const val KEEP_IMAGES = 3

        /** Vulkan 输出环：正在画、刚贴出去、界面可能还在用的几张都要错开。 */
        private const val VK_SLOTS = 5
    }
}

/** 雾笺 / 镜台 / 绘光 / 町景的「渲染后端」设置。 */
internal val FX_BACKEND_GROUP = FxSettingGroup("渲染", listOf(
    FxSetting.Choice("backend", "渲染后端", "vulkan", listOf("vulkan" to "Vulkan", "gles" to "OpenGL ES"),
        hint = "Vulkan 建不起来或中途出错时自动退回 OpenGL ES；样式预览总是用 OpenGL ES"),
))

/** 着色器样式要不要走 Vulkan：设置里没选 OpenGL ES、不是预览、原生库能加载。 */
internal fun fxWantsVulkan(env: FxEnv): Boolean =
    !env.preview && env.tuning.string("backend") != "gles" && FxVkNative.loaded

/** 按设置建渲染器：要 Vulkan 时先试 Vulkan，坏了自动换回 OpenGL ES。 */
internal fun fxGpuRenderer(env: FxEnv, make: (Boolean) -> FxGlRenderer): FxRenderer =
    if (fxWantsVulkan(env)) FxGpuAuto(make) else make(false)

/** 先用 Vulkan 版本；它建不起来或中途坏了，就拆掉换成 OpenGL ES 版本（之后不再试）。 */
internal class FxGpuAuto(private val make: (Boolean) -> FxGlRenderer) : FxRenderer {
    @Volatile private var cur: FxGlRenderer = make(true)
    private var fellBack = false

    private fun pick(): FxGlRenderer {
        val c = cur
        if (!fellBack && c.broken) {
            fellBack = true
            Log.w(TAG, "Vulkan backend failed, falling back to OpenGL ES")
            c.release()
            cur = make(false)
        }
        return cur
    }

    override fun draw(canvas: Canvas, frame: FxFrame) = pick().draw(canvas, frame)
    override fun lineAt(x: Float, y: Float, frame: FxFrame): Int? = cur.lineAt(x, y, frame)
    override val animatesWhenPaused: Boolean get() = cur.animatesWhenPaused
    override val takesDrag: Boolean get() = cur.takesDrag
    override fun onDrag(dx: Float, dy: Float, zoom: Float, panX: Float, panY: Float) = cur.onDrag(dx, dy, zoom, panX, panY)
    override fun onDragEnd() = cur.onDragEnd()
    override fun release() = cur.release()
}

// ---------------------------------------------------------------------------------------------
// 小工具

internal object GlKit {
    fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(s)
            GLES30.glDeleteShader(s)
            throw IllegalStateException("shader compile failed: $log")
        }
        return s
    }

    fun program(vs: String, fs: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            throw IllegalStateException("program link failed: $log")
        }
        return p
    }

    fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    fun bytes(n: Int): ByteBuffer = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())

    fun gen(f: (Int, IntArray, Int) -> Unit): Int { val a = IntArray(1); f(1, a, 0); return a[0] }

    fun hasExtension(name: String): Boolean = GLES30.glGetString(GLES30.GL_EXTENSIONS)?.split(' ')?.contains(name) == true

    /** 能不能往半浮点纹理里画（GLES 3.2 核心或扩展）。 */
    fun halfFloatTargets(): Boolean {
        val ver = GLES30.glGetString(GLES30.GL_VERSION) ?: ""
        return hasExtension("GL_EXT_color_buffer_half_float") || hasExtension("GL_EXT_color_buffer_float") || ver.contains("OpenGL ES 3.2")
    }
}
