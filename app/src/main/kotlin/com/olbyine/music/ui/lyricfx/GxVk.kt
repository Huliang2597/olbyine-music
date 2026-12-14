// olbyine：Gx 的 Vulkan 后端（Kotlin 这半边）。
// 在这里记下 GL 的状态（VAO、纹理单元、混合 / 深度 / 裁剪、视口、帧缓冲附件、每个 program 的 uniform 值），
// 把资源操作和完整描述好的绘制命令写进一条命令流（direct ByteBuffer，小端），攒够或一帧结束时交给原生执行器。
// 原生那边（cpp/fx/gx_vk.cpp）按命令建 Vulkan 资源、管线和渲染流程；program 由这边先用 GxShader 改写成 Vulkan GLSL。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.opengl.GLES30
import android.util.Log
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.ShortBuffer
import kotlin.math.max
import kotlin.math.min

private const val TAG = "GxVk"

/** 命令流的去处（真机上是 JNI；测试里可以换成记录器）。 */
internal interface GxVkSink {
    /** 建 program；成功返回 null，失败返回日志。 */
    fun program(id: Int, vs: String, fs: String, samplers: Int, vsUbo: Int, fsUbo: Int): String?

    /** 执行一段命令流；false 表示设备坏了。 */
    fun exec(buf: ByteBuffer, len: Int): Boolean
}

internal object GxVkNative {
    /** 在 [buffers]（输出环）上建 Vulkan 上下文；失败返回 0。 */
    @JvmStatic external fun nativeGxCreate(buffers: Array<HardwareBuffer>, width: Int, height: Int, cacheDir: String): Long

    /** [最大纹理边长, 最大多重采样数]。 */
    @JvmStatic external fun nativeGxInfo(ctx: Long): IntArray

    @JvmStatic external fun nativeGxProgram(ctx: Long, id: Int, vs: String, fs: String, samplers: Int, vsUbo: Int, fsUbo: Int): String?

    @JvmStatic external fun nativeGxExec(ctx: Long, buf: ByteBuffer, len: Int): Boolean

    /** 提交这一帧，等上一帧画完；返回上一帧用的输出槽（没有是 -1，出错 -2）。 */
    @JvmStatic external fun nativeGxEndFrame(ctx: Long): Int

    /** 等最后提交的那一帧画完，返回它的输出槽（没有 -1，出错 -2）。 */
    @JvmStatic external fun nativeGxFinish(ctx: Long): Int

    @JvmStatic external fun nativeGxDestroy(ctx: Long)
}

internal class GxVkJniSink(private val ctx: Long) : GxVkSink {
    override fun program(id: Int, vs: String, fs: String, samplers: Int, vsUbo: Int, fsUbo: Int): String? =
        GxVkNative.nativeGxProgram(ctx, id, vs, fs, samplers, vsUbo, fsUbo)

    override fun exec(buf: ByteBuffer, len: Int): Boolean = GxVkNative.nativeGxExec(ctx, buf, len)
}

/** 命令编号，和 gx_vk.cpp 里的一致。 */
internal object GxOp {
    const val TEX_IMAGE = 1
    const val TEX_SUB = 2
    const val TEX_PARAM = 3
    const val TEX_MIPMAP = 4
    const val IMAGE_DELETE = 5
    const val BUF_DATA = 6
    const val BUF_SUB = 7
    const val BUF_DELETE = 8
    const val RB_STORAGE = 9
    const val PROG_DELETE = 10
    const val CLEAR = 11
    const val DRAW = 12
    const val BLIT = 13
    /** 多目标输出：给一组颜色附件起个编号（[MRT_FLAG] 打头），绘制、清屏时用这个编号当颜色目标。 */
    const val MRT = 14

    // 纹理格式
    const val F_RGBA8 = 1
    const val F_R8 = 2
    const val F_RGBA16F = 3
    const val F_DEPTH = 4
    const val F_A8 = 5

    /** 帧缓冲 0（输出面）。 */
    const val OUTPUT = -1

    /** renderbuffer 的图像编号加上这一位，和纹理分开。 */
    const val RB_FLAG = 1 shl 24

    /** 多目标输出的颜色目标编号：帧缓冲编号加上这一位。 */
    const val MRT_FLAG = 1 shl 25

    /** 一趟最多几张颜色附件。 */
    const val MAX_COLOR = 4
}

internal class GxVk(
    private val sink: GxVkSink,
    private val width: Int,
    private val height: Int,
    private val maxTextureSize: Int,
    private val maxSamples: Int,
) : Gx() {
    override val vulkan: Boolean get() = true

    /** 原生执行器报过错。 */
    var failed = false
        private set

    private var buf: ByteBuffer = ByteBuffer.allocateDirect(1 shl 20).order(ByteOrder.LITTLE_ENDIAN)

    // ---- 对象 ----
    private class Tex {
        var min = GLES30.GL_NEAREST_MIPMAP_LINEAR
        var mag = GLES30.GL_LINEAR
        var wrapS = GLES30.GL_REPEAT
        var wrapT = GLES30.GL_REPEAT
        var compareMode = GLES30.GL_NONE
        var compareFunc = GLES30.GL_LEQUAL
    }

    private class Fbo {
        val colors = IntArray(GxOp.MAX_COLOR)
        val color get() = colors[0]
        var depth = 0
        var drawNone = false
        var drawCount = 1
        /** 上次发给原生层的附件组合（变了才重发）。 */
        var sent: IntArray? = null
    }

    private class Attr {
        var enabled = false
        var buffer = 0
        var size = 4
        var type = GLES30.GL_FLOAT
        var normalized = false
        var stride = 0
        var offset = 0
        var divisor = 0
    }

    private class Vao {
        val attrs = Array(16) { Attr() }
        var element = 0
    }

    private class Prog {
        val sources = HashMap<Int, String>()
        val bound = HashMap<String, Int>()
        var layout: GxProgramLayout? = null
        var linked = false
        var log = ""
        var vs = IntArray(0)
        var fs = IntArray(0)
        var vsDirty = true
        var fsDirty = true
        var samplerUnits = IntArray(0)
        val uniformIndex = HashMap<String, Int>()
        val samplerIndex = HashMap<String, Int>()
    }

    private var nextName = 1
    private val textures = HashMap<Int, Tex>()
    private val buffers = HashSet<Int>()
    private val renderbuffers = HashSet<Int>()
    private val fbos = HashMap<Int, Fbo>()
    private val vaos = HashMap<Int, Vao>().apply { put(0, Vao()) }
    private val shaders = HashMap<Int, Pair<Int, String>>()
    private val progs = HashMap<Int, Prog>()

    // ---- 状态 ----
    private var arrayBuffer = 0
    private var vao = vaos.getValue(0)
    private val units = IntArray(32)
    private var activeUnit = 0
    private var drawFbo = 0
    private var readFbo = 0
    private var curRb = 0
    private var program = 0
    private var blend = false
    private var srcRGB = GLES30.GL_ONE
    private var dstRGB = GLES30.GL_ZERO
    private var srcA = GLES30.GL_ONE
    private var dstA = GLES30.GL_ZERO
    private var eqRGB = GLES30.GL_FUNC_ADD
    private var eqA = GLES30.GL_FUNC_ADD
    private var depthTest = false
    private var depthMask = true
    private var depthFunc = GLES30.GL_LESS
    private var cull = false
    private var scissorTest = false
    private val scissor = intArrayOf(0, 0, width, height)
    private val viewport = intArrayOf(0, 0, width, height)
    private val clearColor = FloatArray(4)
    private var unpackAlign = 4
    private var unpackRowLength = 0

    // ---- 命令流 ----

    private fun ensure(n: Int) {
        if (buf.remaining() >= n) return
        flush()
        if (buf.capacity() < n) {
            var cap = buf.capacity()
            while (cap < n) cap *= 2
            buf = ByteBuffer.allocateDirect(cap).order(ByteOrder.LITTLE_ENDIAN)
        }
    }

    /** 把攒着的命令交出去。 */
    fun flush() {
        val n = buf.position()
        if (n == 0) return
        if (!failed && !sink.exec(buf, n)) {
            failed = true
            Log.w(TAG, "native exec failed")
        }
        buf.clear()
    }

    private fun i(v: Int) { buf.putInt(v) }
    private fun f(v: Float) { buf.putFloat(v) }
    private fun b(v: Boolean) { buf.putInt(if (v) 1 else 0) }

    private fun pad4() { while (buf.position() and 3 != 0) buf.put(0) }

    /** 从 [src]（当前位置起）拷 [bytes] 个字节进命令流；不够的补 0。 */
    private fun putData(src: Buffer?, bytes: Int) {
        val start = buf.position()
        if (src != null && bytes > 0) {
            when (src) {
                is ByteBuffer -> {
                    val d = src.duplicate()
                    if (d.remaining() > bytes) d.limit(d.position() + bytes)
                    buf.put(d)
                }
                is FloatBuffer -> {
                    val d = src.duplicate()
                    val n = min(d.remaining(), bytes / 4)
                    d.limit(d.position() + n)
                    buf.asFloatBuffer().put(d)
                    buf.position(buf.position() + n * 4)
                }
                is IntBuffer -> {
                    val d = src.duplicate()
                    val n = min(d.remaining(), bytes / 4)
                    d.limit(d.position() + n)
                    buf.asIntBuffer().put(d)
                    buf.position(buf.position() + n * 4)
                }
                is ShortBuffer -> {
                    val d = src.duplicate()
                    val n = min(d.remaining(), bytes / 2)
                    d.limit(d.position() + n)
                    buf.asShortBuffer().put(d)
                    buf.position(buf.position() + n * 2)
                }
                else -> throw IllegalArgumentException("unsupported buffer ${src.javaClass}")
            }
        }
        while (buf.position() < start + bytes) buf.put(0)
        pad4()
    }

    // ---- 名字 ----

    private fun gen(n: Int, out: IntArray, offset: Int, register: (Int) -> Unit) {
        for (k in 0 until n) {
            val id = nextName++
            register(id)
            out[offset + k] = id
        }
    }

    override fun glGenTextures(n: Int, textures: IntArray, offset: Int) = gen(n, textures, offset) { this.textures[it] = Tex() }
    override fun glGenBuffers(n: Int, buffers: IntArray, offset: Int) = gen(n, buffers, offset) { this.buffers += it }
    override fun glGenFramebuffers(n: Int, framebuffers: IntArray, offset: Int) = gen(n, framebuffers, offset) { fbos[it] = Fbo() }
    override fun glGenRenderbuffers(n: Int, renderbuffers: IntArray, offset: Int) = gen(n, renderbuffers, offset) { this.renderbuffers += it }
    override fun glGenVertexArrays(n: Int, arrays: IntArray, offset: Int) = gen(n, arrays, offset) { vaos[it] = Vao() }

    override fun glDeleteTextures(n: Int, textures: IntArray, offset: Int) {
        for (k in 0 until n) {
            val id = textures[offset + k]
            if (this.textures.remove(id) == null) continue
            for (u in units.indices) if (units[u] == id) units[u] = 0
            ensure(8); i(GxOp.IMAGE_DELETE); i(id)
        }
    }

    override fun glDeleteBuffers(n: Int, buffers: IntArray, offset: Int) {
        for (k in 0 until n) {
            val id = buffers[offset + k]
            if (!this.buffers.remove(id)) continue
            if (arrayBuffer == id) arrayBuffer = 0
            ensure(8); i(GxOp.BUF_DELETE); i(id)
        }
    }

    override fun glDeleteFramebuffers(n: Int, framebuffers: IntArray, offset: Int) {
        for (k in 0 until n) {
            val id = framebuffers[offset + k]
            fbos.remove(id)
            if (drawFbo == id) drawFbo = 0
            if (readFbo == id) readFbo = 0
        }
    }

    override fun glDeleteRenderbuffers(n: Int, renderbuffers: IntArray, offset: Int) {
        for (k in 0 until n) {
            val id = renderbuffers[offset + k]
            if (!this.renderbuffers.remove(id)) continue
            ensure(8); i(GxOp.IMAGE_DELETE); i(id or GxOp.RB_FLAG)
        }
    }

    override fun glDeleteVertexArrays(n: Int, arrays: IntArray, offset: Int) {
        for (k in 0 until n) {
            val id = arrays[offset + k]
            if (id == 0) continue
            val v = vaos.remove(id)
            if (v === vao) vao = vaos.getValue(0)
        }
    }

    // ---- 绑定和状态 ----

    override fun glActiveTexture(texture: Int) { activeUnit = (texture - GLES30.GL_TEXTURE0).coerceIn(0, units.size - 1) }
    override fun glBindTexture(target: Int, texture: Int) { units[activeUnit] = texture }
    override fun glBindBuffer(target: Int, buffer: Int) {
        when (target) {
            GLES30.GL_ARRAY_BUFFER -> arrayBuffer = buffer
            GLES30.GL_ELEMENT_ARRAY_BUFFER -> vao.element = buffer
        }
    }
    override fun glBindVertexArray(array: Int) { vao = vaos[array] ?: vaos.getValue(0) }
    override fun glBindFramebuffer(target: Int, framebuffer: Int) {
        when (target) {
            GLES30.GL_READ_FRAMEBUFFER -> readFbo = framebuffer
            GLES30.GL_DRAW_FRAMEBUFFER -> drawFbo = framebuffer
            else -> { readFbo = framebuffer; drawFbo = framebuffer }
        }
    }
    override fun glBindRenderbuffer(target: Int, renderbuffer: Int) { curRb = renderbuffer }

    override fun glBlendEquation(mode: Int) { eqRGB = mode; eqA = mode }
    override fun glBlendFunc(sfactor: Int, dfactor: Int) { srcRGB = sfactor; srcA = sfactor; dstRGB = dfactor; dstA = dfactor }
    override fun glBlendFuncSeparate(srcRGB: Int, dstRGB: Int, srcAlpha: Int, dstAlpha: Int) {
        this.srcRGB = srcRGB; this.dstRGB = dstRGB; srcA = srcAlpha; dstA = dstAlpha
    }
    override fun glDepthFunc(func: Int) { depthFunc = func }
    override fun glDepthMask(flag: Boolean) { depthMask = flag }
    override fun glEnable(cap: Int) = setCap(cap, true)
    override fun glDisable(cap: Int) = setCap(cap, false)
    private fun setCap(cap: Int, on: Boolean) {
        when (cap) {
            GLES30.GL_BLEND -> blend = on
            GLES30.GL_DEPTH_TEST -> depthTest = on
            GLES30.GL_CULL_FACE -> cull = on
            GLES30.GL_SCISSOR_TEST -> scissorTest = on
        }
    }
    override fun glScissor(x: Int, y: Int, width: Int, height: Int) { scissor[0] = x; scissor[1] = y; scissor[2] = width; scissor[3] = height }
    override fun glViewport(x: Int, y: Int, width: Int, height: Int) { viewport[0] = x; viewport[1] = y; viewport[2] = width; viewport[3] = height }
    override fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float) {
        clearColor[0] = red; clearColor[1] = green; clearColor[2] = blue; clearColor[3] = alpha
    }
    override fun glPixelStorei(pname: Int, param: Int) {
        when (pname) {
            GLES30.GL_UNPACK_ALIGNMENT -> unpackAlign = max(1, param)
            GLES30.GL_UNPACK_ROW_LENGTH -> unpackRowLength = max(0, param)
        }
    }

    // ---- 顶点属性 ----

    override fun glEnableVertexAttribArray(index: Int) { if (index in 0..15) vao.attrs[index].enabled = true }
    override fun glDisableVertexAttribArray(index: Int) { if (index in 0..15) vao.attrs[index].enabled = false }
    override fun glVertexAttribDivisor(index: Int, divisor: Int) { if (index in 0..15) vao.attrs[index].divisor = divisor }
    override fun glVertexAttribPointer(indx: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) {
        if (indx !in 0..15) return
        val a = vao.attrs[indx]
        a.buffer = arrayBuffer; a.size = size; a.type = type; a.normalized = normalized; a.stride = stride; a.offset = offset
    }

    // ---- 缓冲 ----

    override fun glBufferData(target: Int, size: Int, data: Buffer?, usage: Int) {
        val id = boundBuffer(target)
        if (id == 0) return
        val bytes = (size + 3) and 3.inv()
        ensure(16 + bytes)
        i(GxOp.BUF_DATA); i(id); i(size); i(if (data == null) 0 else bytes)
        if (data != null) putData(data, bytes)
    }

    override fun glBufferSubData(target: Int, offset: Int, size: Int, data: Buffer) {
        val id = boundBuffer(target)
        if (id == 0 || size <= 0) return
        val bytes = (size + 3) and 3.inv()
        ensure(16 + bytes)
        i(GxOp.BUF_SUB); i(id); i(offset); i(size)
        putData(data, bytes)
    }

    private fun boundBuffer(target: Int) = when (target) {
        GLES30.GL_ARRAY_BUFFER -> arrayBuffer
        GLES30.GL_ELEMENT_ARRAY_BUFFER -> vao.element
        else -> 0
    }

    // ---- 纹理 ----

    private fun formatOf(internal: Int, format: Int, type: Int): Int = when (internal) {
        GLES30.GL_RGBA8 -> GxOp.F_RGBA8
        GLES30.GL_RGBA, GLES30.GL_RGB, GLES30.GL_RGB8 -> if (type == GLES30.GL_HALF_FLOAT || type == GLES30.GL_FLOAT) GxOp.F_RGBA16F else GxOp.F_RGBA8
        GLES30.GL_R8, GLES30.GL_RED, GLES30.GL_LUMINANCE -> GxOp.F_R8
        GLES30.GL_ALPHA -> GxOp.F_A8
        GLES30.GL_RGBA16F, GLES30.GL_RGBA32F, GLES30.GL_RGB16F, GLES30.GL_R11F_G11F_B10F -> GxOp.F_RGBA16F
        GLES30.GL_DEPTH_COMPONENT, GLES30.GL_DEPTH_COMPONENT16, GLES30.GL_DEPTH_COMPONENT24, GLES30.GL_DEPTH_COMPONENT32F,
        GLES30.GL_DEPTH24_STENCIL8, GLES30.GL_DEPTH32F_STENCIL8, GLES30.GL_DEPTH_STENCIL -> GxOp.F_DEPTH
        else -> when (format) {
            GLES30.GL_RED -> GxOp.F_R8
            GLES30.GL_DEPTH_COMPONENT -> GxOp.F_DEPTH
            else -> GxOp.F_RGBA8
        }
    }

    override fun glTexImage2D(target: Int, level: Int, internalformat: Int, width: Int, height: Int, border: Int, format: Int, type: Int, pixels: Buffer?) {
        if (level != 0) return
        val id = units[activeUnit]
        if (id == 0 || id !in textures) return
        val fmt = formatOf(internalformat, format, type)
        val w = max(1, width)
        val h = max(1, height)
        if (pixels == null || fmt == GxOp.F_RGBA16F || fmt == GxOp.F_DEPTH) {
            ensure(28); i(GxOp.TEX_IMAGE); i(id); i(fmt); i(w); i(h); i(w); i(0)
            return
        }
        // 源数据按 GL 的解包规则（行长、对齐）读，紧凑地写进命令流
        val srcComps = when (format) {
            GLES30.GL_RGBA -> 4; GLES30.GL_RGB -> 3; GLES30.GL_RG -> 2
            else -> 1
        }
        val dstBpp = if (fmt == GxOp.F_RGBA8) 4 else 1
        val rowPx = if (unpackRowLength > 0) unpackRowLength else w
        val srcPitch = (rowPx * srcComps + unpackAlign - 1) / unpackAlign * unpackAlign
        val bytes = w * h * dstBpp
        val padded = (bytes + 3) and 3.inv()
        ensure(28 + padded)
        i(GxOp.TEX_IMAGE); i(id); i(fmt); i(w); i(h); i(w); i(padded)
        val src = bytesOf(pixels, srcPitch * (h - 1) + w * srcComps)
        val base = src.position()
        val start = buf.position()
        if (srcComps == dstBpp) {
            if (srcPitch == w * srcComps) {
                val d = src.duplicate(); d.position(base); d.limit(min(d.capacity(), base + bytes)); buf.put(d)
            } else {
                for (y in 0 until h) {
                    val d = src.duplicate(); d.position(base + y * srcPitch); d.limit(min(d.capacity(), base + y * srcPitch + w * srcComps)); buf.put(d)
                }
            }
        } else {
            for (y in 0 until h) for (x in 0 until w) {
                val o = base + y * srcPitch + x * srcComps
                for (c in 0 until dstBpp) {
                    val v: Byte = if (c < srcComps && o + c < src.limit()) src.get(o + c) else if (c == 3) -1 else 0
                    buf.put(v)
                }
            }
        }
        while (buf.position() < start + padded) buf.put(0)
    }

    /** 把任意 Buffer 变成从当前位置起的字节视图。 */
    private fun bytesOf(b: Buffer, need: Int): ByteBuffer {
        if (b is ByteBuffer) return b.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val tmp = ByteBuffer.allocate(max(need, b.remaining() * 4)).order(ByteOrder.LITTLE_ENDIAN)
        when (b) {
            is FloatBuffer -> tmp.asFloatBuffer().put(b.duplicate())
            is IntBuffer -> tmp.asIntBuffer().put(b.duplicate())
            is ShortBuffer -> tmp.asShortBuffer().put(b.duplicate())
            else -> throw IllegalArgumentException("unsupported buffer ${b.javaClass}")
        }
        return tmp
    }

    private fun argb(bitmap: Bitmap): Bitmap =
        if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)

    override fun texImage2D(target: Int, level: Int, bitmap: Bitmap, border: Int) {
        if (level != 0) return
        val id = units[activeUnit]
        if (id == 0 || id !in textures) return
        val bmp = argb(bitmap)
        val bytes = bmp.rowBytes * bmp.height
        ensure(28 + bytes)
        i(GxOp.TEX_IMAGE); i(id); i(GxOp.F_RGBA8); i(bmp.width); i(bmp.height); i(bmp.rowBytes / 4); i(bytes)
        val lim = buf.position() + bytes
        val view = buf.duplicate()
        view.limit(lim)
        bmp.copyPixelsToBuffer(view)
        buf.position(lim)
        if (bmp !== bitmap) bmp.recycle()
    }

    override fun texSubImage2D(target: Int, level: Int, xoffset: Int, yoffset: Int, bitmap: Bitmap) {
        if (level != 0) return
        val id = units[activeUnit]
        if (id == 0 || id !in textures) return
        val bmp = argb(bitmap)
        val bytes = bmp.rowBytes * bmp.height
        ensure(36 + bytes)
        i(GxOp.TEX_SUB); i(id); i(xoffset); i(yoffset); i(bmp.width); i(bmp.height); i(bmp.rowBytes / 4); i(bytes)
        val lim = buf.position() + bytes
        val view = buf.duplicate()
        view.limit(lim)
        bmp.copyPixelsToBuffer(view)
        buf.position(lim)
        if (bmp !== bitmap) bmp.recycle()
    }

    override fun glTexParameteri(target: Int, pname: Int, param: Int) {
        val id = units[activeUnit]
        val t = textures[id] ?: return
        when (pname) {
            GLES30.GL_TEXTURE_MIN_FILTER -> t.min = param
            GLES30.GL_TEXTURE_MAG_FILTER -> t.mag = param
            GLES30.GL_TEXTURE_WRAP_S -> t.wrapS = param
            GLES30.GL_TEXTURE_WRAP_T -> t.wrapT = param
            GLES30.GL_TEXTURE_COMPARE_MODE -> t.compareMode = param
            GLES30.GL_TEXTURE_COMPARE_FUNC -> t.compareFunc = param
            else -> return
        }
        ensure(32)
        i(GxOp.TEX_PARAM); i(id); i(t.min); i(t.mag); i(t.wrapS); i(t.wrapT); i(if (t.compareMode == GLES30.GL_COMPARE_REF_TO_TEXTURE) 1 else 0); i(t.compareFunc)
    }

    override fun glGenerateMipmap(target: Int) {
        val id = units[activeUnit]
        if (id == 0 || id !in textures) return
        ensure(8); i(GxOp.TEX_MIPMAP); i(id)
    }

    // ---- renderbuffer / 帧缓冲 ----

    override fun glRenderbufferStorage(target: Int, internalformat: Int, width: Int, height: Int) =
        glRenderbufferStorageMultisample(target, 1, internalformat, width, height)

    override fun glRenderbufferStorageMultisample(target: Int, samples: Int, internalformat: Int, width: Int, height: Int) {
        val id = curRb
        if (id == 0 || id !in renderbuffers) return
        var s = 1
        while (s * 2 <= min(max(1, samples), maxSamples)) s *= 2
        ensure(24)
        i(GxOp.RB_STORAGE); i(id or GxOp.RB_FLAG); i(formatOf(internalformat, 0, GLES30.GL_UNSIGNED_BYTE)); i(max(1, width)); i(max(1, height)); i(s)
    }

    private fun fboFor(target: Int): Fbo? = fbos[if (target == GLES30.GL_READ_FRAMEBUFFER) readFbo else drawFbo]

    override fun glFramebufferTexture2D(target: Int, attachment: Int, textarget: Int, texture: Int, level: Int) {
        val f = fboFor(target) ?: return
        val ci = attachment - GLES30.GL_COLOR_ATTACHMENT0
        when {
            ci in 0 until GxOp.MAX_COLOR -> f.colors[ci] = texture
            attachment == GLES30.GL_DEPTH_ATTACHMENT || attachment == GLES30.GL_DEPTH_STENCIL_ATTACHMENT -> f.depth = texture
        }
    }

    override fun glFramebufferRenderbuffer(target: Int, attachment: Int, renderbuffertarget: Int, renderbuffer: Int) {
        val f = fboFor(target) ?: return
        val key = if (renderbuffer == 0) 0 else renderbuffer or GxOp.RB_FLAG
        val ci = attachment - GLES30.GL_COLOR_ATTACHMENT0
        when {
            ci in 0 until GxOp.MAX_COLOR -> f.colors[ci] = key
            attachment == GLES30.GL_DEPTH_ATTACHMENT || attachment == GLES30.GL_DEPTH_STENCIL_ATTACHMENT -> f.depth = key
        }
    }

    override fun glDrawBuffers(n: Int, bufs: IntArray, offset: Int) {
        val f = fbos[drawFbo] ?: return
        f.drawNone = n < 1 || bufs[offset] == GLES30.GL_NONE
        // 只认 GL_COLOR_ATTACHMENT0.. 依次排开的写法（多目标输出就这么用）
        var k = 0
        while (k < min(n, GxOp.MAX_COLOR) && bufs[offset + k] == GLES30.GL_COLOR_ATTACHMENT0 + k) k++
        f.drawCount = max(1, k)
    }

    override fun glReadBuffer(mode: Int) {}

    override fun glCheckFramebufferStatus(target: Int): Int {
        val f = fboFor(target) ?: return GLES30.GL_FRAMEBUFFER_COMPLETE
        return if (f.color != 0 || f.depth != 0) GLES30.GL_FRAMEBUFFER_COMPLETE else GLES30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT
    }

    private fun targetColor(fbo: Int): Int {
        if (fbo == 0) return GxOp.OUTPUT
        val f = fbos[fbo] ?: return 0
        if (f.drawNone) return 0
        if (f.drawCount <= 1) return f.color
        val n = f.drawCount
        val sent = f.sent
        var same = sent != null && sent.size == n
        if (same) for (k in 0 until n) if (sent!![k] != f.colors[k]) { same = false; break }
        val key = fbo or GxOp.MRT_FLAG
        if (!same) {
            f.sent = f.colors.copyOf(n)
            ensure(12 + n * 4)
            i(GxOp.MRT); i(key); i(n)
            for (k in 0 until n) i(f.colors[k])
        }
        return key
    }

    private fun targetDepth(fbo: Int): Int = if (fbo == 0) 0 else fbos[fbo]?.depth ?: 0

    override fun glClear(mask: Int) {
        val color = targetColor(drawFbo)
        val depth = targetDepth(drawFbo)
        var flags = 0
        if (mask and GLES30.GL_COLOR_BUFFER_BIT != 0 && color != 0) flags = flags or 1
        if (mask and GLES30.GL_DEPTH_BUFFER_BIT != 0 && depth != 0 && depthMask) flags = flags or 2
        if (flags == 0) return
        ensure(64)
        i(GxOp.CLEAR); i(color); i(depth); i(flags)
        f(clearColor[0]); f(clearColor[1]); f(clearColor[2]); f(clearColor[3]); f(1f)
        b(scissorTest); i(scissor[0]); i(scissor[1]); i(scissor[2]); i(scissor[3])
    }

    override fun glBlitFramebuffer(srcX0: Int, srcY0: Int, srcX1: Int, srcY1: Int, dstX0: Int, dstY0: Int, dstX1: Int, dstY1: Int, mask: Int, filter: Int) {
        val sc = if (readFbo == 0) GxOp.OUTPUT else fbos[readFbo]?.color ?: 0
        val sd = targetDepth(readFbo)
        val dc = if (drawFbo == 0) GxOp.OUTPUT else fbos[drawFbo]?.color ?: 0
        val dd = targetDepth(drawFbo)
        var flags = 0
        if (mask and GLES30.GL_COLOR_BUFFER_BIT != 0 && sc != 0 && dc != 0) flags = flags or 1
        if (mask and GLES30.GL_DEPTH_BUFFER_BIT != 0 && sd != 0 && dd != 0) flags = flags or 2
        if (flags == 0) return
        ensure(64)
        i(GxOp.BLIT); i(sc); i(sd); i(dc); i(dd); i(flags)
        i(srcX0); i(srcY0); i(srcX1); i(srcY1); i(dstX0); i(dstY0); i(dstX1); i(dstY1)
        i(if (filter == GLES30.GL_LINEAR) 1 else 0)
    }

    // ---- 着色器 / program ----

    override fun compile(type: Int, src: String): Int {
        val id = nextName++
        shaders[id] = type to src
        return id
    }

    override fun glCreateProgram(): Int {
        val id = nextName++
        progs[id] = Prog()
        return id
    }

    override fun glAttachShader(program: Int, shader: Int) {
        val p = progs[program] ?: return
        val s = shaders[shader] ?: return
        p.sources[s.first] = s.second
    }

    override fun glBindAttribLocation(program: Int, index: Int, name: String) { progs[program]?.bound?.put(name, index) }

    override fun glDeleteShader(shader: Int) { shaders.remove(shader) }

    override fun glLinkProgram(program: Int) {
        val p = progs[program] ?: return
        p.linked = false
        val vs = p.sources[GLES30.GL_VERTEX_SHADER]
        val fs = p.sources[GLES30.GL_FRAGMENT_SHADER]
        if (vs == null || fs == null) { p.log = "missing shader stage"; return }
        val lay = try {
            GxShader.convert(vs, fs, p.bound)
        } catch (t: Throwable) {
            p.log = "convert: ${t.message}"
            Log.w(TAG, "shader convert failed: ${t.message}")
            return
        }
        flush()
        val err = sink.program(program, lay.vs, lay.fs, lay.samplers.size, lay.vsUboSize, lay.fsUboSize)
        if (err != null) {
            p.log = err
            Log.w(TAG, "shader compile failed: $err")
            return
        }
        p.layout = lay
        p.vs = IntArray(lay.vsUboSize / 4)
        p.fs = IntArray(lay.fsUboSize / 4)
        p.vsDirty = true
        p.fsDirty = true
        p.samplerUnits = IntArray(lay.samplers.size)
        p.uniformIndex.clear()
        lay.uniforms.forEachIndexed { k, u -> p.uniformIndex[u.name] = k }
        p.samplerIndex.clear()
        lay.samplers.forEachIndexed { k, s -> p.samplerIndex[s] = k }
        p.linked = true
    }

    override fun glGetProgramiv(program: Int, pname: Int, params: IntArray, offset: Int) {
        val p = progs[program]
        params[offset] = when (pname) {
            GLES30.GL_LINK_STATUS -> if (p?.linked == true) 1 else 0
            GLES30.GL_INFO_LOG_LENGTH -> (p?.log?.length ?: 0) + 1
            else -> 0
        }
    }

    override fun glGetProgramInfoLog(program: Int): String = progs[program]?.log ?: ""

    override fun glDeleteProgram(program: Int) {
        if (progs.remove(program) == null) return
        if (this.program == program) this.program = 0
        ensure(8); i(GxOp.PROG_DELETE); i(program)
    }

    override fun glUseProgram(program: Int) { this.program = program }

    override fun glGetAttribLocation(program: Int, name: String): Int = progs[program]?.layout?.attribs?.get(name) ?: -1

    override fun glGetUniformLocation(program: Int, name: String): Int {
        val p = progs[program] ?: return -1
        var base = name
        var elem = 0
        val br = name.indexOf('[')
        if (br > 0) {
            base = name.substring(0, br)
            elem = name.substring(br + 1).substringBefore(']').trim().toIntOrNull() ?: return -1
        }
        p.samplerIndex[base]?.let { return ((SAMPLER_BASE + it) shl 12) or elem }
        val idx = p.uniformIndex[base] ?: return -1
        val u = p.layout!!.uniforms[idx]
        if (elem >= u.count) return -1
        return (idx shl 12) or elem
    }

    private fun current(): Prog? = progs[program]?.takeIf { it.layout != null }

    private fun setF(location: Int, count: Int, comps: Int, v: FloatArray, offset: Int) {
        if (location < 0) return
        val p = current() ?: return
        val idx = location ushr 12
        val elem = location and 0xFFF
        if (idx >= SAMPLER_BASE) {
            val s = idx - SAMPLER_BASE
            if (s < p.samplerUnits.size) p.samplerUnits[s] = v[offset].toInt()
            return
        }
        val u = p.layout!!.uniforms.getOrNull(idx) ?: return
        val n = min(count, u.count - elem)
        if (n <= 0) return
        val c = min(comps, u.type.comps)
        for (e in 0 until n) {
            val src = offset + e * comps
            if (u.vsOffset >= 0) { write(p.vs, u, u.vsOffset, elem + e, v, src, c); p.vsDirty = true }
            if (u.fsOffset >= 0) { write(p.fs, u, u.fsOffset, elem + e, v, src, c); p.fsDirty = true }
        }
    }

    private fun write(dst: IntArray, u: GxUniform, base: Int, elem: Int, v: FloatArray, src: Int, comps: Int) {
        val at = (base + (if (u.array > 0) elem * u.stride else 0)) / 4
        when (u.type.base) {
            0 -> for (k in 0 until comps) dst[at + k] = java.lang.Float.floatToRawIntBits(v[src + k])
            3 -> for (k in 0 until comps) dst[at + k] = if (v[src + k] != 0f) 1 else 0
            else -> for (k in 0 until comps) dst[at + k] = v[src + k].toInt()
        }
    }

    private fun setI(location: Int, vararg x: Int) {
        if (location < 0) return
        val p = current() ?: return
        val idx = location ushr 12
        val elem = location and 0xFFF
        if (idx >= SAMPLER_BASE) {
            val s = idx - SAMPLER_BASE
            if (s < p.samplerUnits.size) p.samplerUnits[s] = x[0]
            return
        }
        val u = p.layout!!.uniforms.getOrNull(idx) ?: return
        if (elem >= u.count) return
        val c = min(x.size, u.type.comps)
        fun put(dst: IntArray, base: Int) {
            val at = (base + (if (u.array > 0) elem * u.stride else 0)) / 4
            for (k in 0 until c) dst[at + k] = when (u.type.base) {
                0 -> java.lang.Float.floatToRawIntBits(x[k].toFloat())
                3 -> if (x[k] != 0) 1 else 0
                else -> x[k]
            }
        }
        if (u.vsOffset >= 0) { put(p.vs, u.vsOffset); p.vsDirty = true }
        if (u.fsOffset >= 0) { put(p.fs, u.fsOffset); p.fsDirty = true }
    }

    private val one = FloatArray(4)

    override fun glUniform1f(location: Int, x: Float) { one[0] = x; setF(location, 1, 1, one, 0) }
    override fun glUniform2f(location: Int, x: Float, y: Float) { one[0] = x; one[1] = y; setF(location, 1, 2, one, 0) }
    override fun glUniform3f(location: Int, x: Float, y: Float, z: Float) { one[0] = x; one[1] = y; one[2] = z; setF(location, 1, 3, one, 0) }
    override fun glUniform4f(location: Int, x: Float, y: Float, z: Float, w: Float) {
        one[0] = x; one[1] = y; one[2] = z; one[3] = w; setF(location, 1, 4, one, 0)
    }
    override fun glUniform1fv(location: Int, count: Int, v: FloatArray, offset: Int) = setF(location, count, 1, v, offset)
    override fun glUniform2fv(location: Int, count: Int, v: FloatArray, offset: Int) = setF(location, count, 2, v, offset)
    override fun glUniform3fv(location: Int, count: Int, v: FloatArray, offset: Int) = setF(location, count, 3, v, offset)
    override fun glUniform4fv(location: Int, count: Int, v: FloatArray, offset: Int) = setF(location, count, 4, v, offset)
    override fun glUniform1i(location: Int, x: Int) = setI(location, x)
    override fun glUniform3i(location: Int, x: Int, y: Int, z: Int) = setI(location, x, y, z)

    override fun glUniformMatrix4fv(location: Int, count: Int, transpose: Boolean, value: FloatArray, offset: Int) {
        if (location < 0) return
        val p = current() ?: return
        val idx = location ushr 12
        val elem = location and 0xFFF
        val u = p.layout!!.uniforms.getOrNull(idx) ?: return
        if (!u.type.matrix) return
        val cols = u.type.cols
        val rows = u.type.comps
        val n = min(count, u.count - elem)
        for (e in 0 until n) {
            fun put(dst: IntArray, base: Int) {
                val at = base + (elem + e) * u.stride
                for (c in 0 until cols) for (r in 0 until rows) {
                    val src = offset + e * 16 + if (transpose) r * 4 + c else c * 4 + r
                    dst[(at + c * 16) / 4 + r] = java.lang.Float.floatToRawIntBits(value[src])
                }
            }
            if (u.vsOffset >= 0) { put(p.vs, u.vsOffset); p.vsDirty = true }
            if (u.fsOffset >= 0) { put(p.fs, u.fsOffset); p.fsDirty = true }
        }
    }

    // ---- 绘制 ----

    override fun glDrawArrays(mode: Int, first: Int, count: Int) = draw(mode, first, count, 1, false, 0, 0)
    override fun glDrawArraysInstanced(mode: Int, first: Int, count: Int, instanceCount: Int) = draw(mode, first, count, instanceCount, false, 0, 0)
    override fun glDrawElements(mode: Int, count: Int, type: Int, offset: Int) = draw(mode, 0, count, 1, true, type, offset)

    private fun draw(mode: Int, first: Int, count: Int, instances: Int, elements: Boolean, indexType: Int, indexOffset: Int) {
        if (count <= 0 || instances <= 0) return
        val p = current() ?: return
        val lay = p.layout!!
        val color = targetColor(drawFbo)
        val depth = targetDepth(drawFbo)
        if (color == 0 && depth == 0) return
        val inputs = lay.attribs
        val vsBytes = if (p.vsDirty) p.vs.size * 4 else 0
        val fsBytes = if (p.fsDirty) p.fs.size * 4 else 0
        ensure(160 + inputs.size * 32 + lay.samplers.size * 4 + vsBytes + fsBytes)
        i(GxOp.DRAW); i(program); i(color); i(depth)
        i(viewport[0]); i(viewport[1]); i(viewport[2]); i(viewport[3])
        b(scissorTest); i(scissor[0]); i(scissor[1]); i(scissor[2]); i(scissor[3])
        i(mode)
        b(blend); i(srcRGB); i(dstRGB); i(srcA); i(dstA); i(eqRGB); i(eqA)
        b(depthTest && depth != 0); b(depthMask && depth != 0); i(depthFunc)
        b(cull)
        i(inputs.size)
        for ((_, loc) in inputs) {
            val a = if (loc in 0..15) vao.attrs[loc] else null
            i(loc)
            if (a != null && a.enabled && a.buffer != 0) {
                i(a.buffer); i(a.size); i(a.type); b(a.normalized); i(a.stride); i(a.offset); i(a.divisor)
            } else {
                i(0); i(4); i(GLES30.GL_FLOAT); i(0); i(0); i(0); i(0)
            }
        }
        if (elements) { i(vao.element); i(indexType); i(indexOffset) } else { i(0); i(0); i(0) }
        i(first); i(count); i(instances)
        i(lay.samplers.size)
        for (s in 0 until lay.samplers.size) {
            val unit = p.samplerUnits[s].coerceIn(0, units.size - 1)
            i(units[unit])
        }
        i(vsBytes)
        if (vsBytes > 0) { for (v in p.vs) buf.putInt(v); p.vsDirty = false }
        i(fsBytes)
        if (fsBytes > 0) { for (v in p.fs) buf.putInt(v); p.fsDirty = false }
    }

    // ---- 查询 ----

    override fun glGetIntegerv(pname: Int, params: IntArray, offset: Int) {
        params[offset] = when (pname) {
            GLES30.GL_MAX_TEXTURE_SIZE -> maxTextureSize
            GLES30.GL_MAX_SAMPLES -> maxSamples
            GLES30.GL_VIEWPORT -> { for (k in 0..3) params[offset + k] = viewport[k]; return }
            else -> 0
        }
    }

    override fun glGetString(name: Int): String? = when (name) {
        GLES30.GL_EXTENSIONS -> "GL_EXT_color_buffer_half_float GL_EXT_color_buffer_float"
        GLES30.GL_VERSION -> "OpenGL ES 3.2 (olbyine Vulkan)"
        GLES30.GL_RENDERER -> "Vulkan"
        GLES30.GL_VENDOR -> "olbyine"
        else -> null
    }

    override fun halfFloatTargets(): Boolean = true

    companion object {
        /** uniform 位置里大于等于这个的序号是 sampler。 */
        private const val SAMPLER_BASE = 0x4000
    }
}
