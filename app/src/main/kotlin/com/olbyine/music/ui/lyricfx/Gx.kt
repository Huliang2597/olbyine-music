// olbyine：着色器样式的图形接口（照 GLES30 的签名）。
// 雾笺 / 镜台 / 绘光 / 町景 的渲染代码只通过 [gx] 调用图形接口：
// - [GxGl] 直接转给 GLES30（原来的 OpenGL ES 路径）；
// - [GxVk]（GxVk.kt）在 Kotlin 里记下 GL 状态，把资源操作和完整的绘制命令写进命令流，交给原生 Vulkan 执行器（cpp/fx/gx_vk.cpp）。
// 当前线程用哪一个由 [FxGlRenderer] 在调用 glSetup / glRender / glRelease 前设好。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.Buffer

internal abstract class Gx {
    /** 是不是 Vulkan 后端。 */
    abstract val vulkan: Boolean

    abstract fun glActiveTexture(texture: Int)
    abstract fun glAttachShader(program: Int, shader: Int)
    abstract fun glBindAttribLocation(program: Int, index: Int, name: String)
    abstract fun glBindBuffer(target: Int, buffer: Int)
    abstract fun glBindFramebuffer(target: Int, framebuffer: Int)
    abstract fun glBindRenderbuffer(target: Int, renderbuffer: Int)
    abstract fun glBindTexture(target: Int, texture: Int)
    abstract fun glBindVertexArray(array: Int)
    abstract fun glBlendEquation(mode: Int)
    abstract fun glBlendFunc(sfactor: Int, dfactor: Int)
    abstract fun glBlendFuncSeparate(srcRGB: Int, dstRGB: Int, srcAlpha: Int, dstAlpha: Int)
    abstract fun glBlitFramebuffer(srcX0: Int, srcY0: Int, srcX1: Int, srcY1: Int, dstX0: Int, dstY0: Int, dstX1: Int, dstY1: Int, mask: Int, filter: Int)
    abstract fun glBufferData(target: Int, size: Int, data: Buffer?, usage: Int)
    abstract fun glBufferSubData(target: Int, offset: Int, size: Int, data: Buffer)
    abstract fun glCheckFramebufferStatus(target: Int): Int
    abstract fun glClear(mask: Int)
    abstract fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float)
    abstract fun glCreateProgram(): Int
    abstract fun glDeleteBuffers(n: Int, buffers: IntArray, offset: Int)
    abstract fun glDeleteFramebuffers(n: Int, framebuffers: IntArray, offset: Int)
    abstract fun glDeleteProgram(program: Int)
    abstract fun glDeleteRenderbuffers(n: Int, renderbuffers: IntArray, offset: Int)
    abstract fun glDeleteShader(shader: Int)
    abstract fun glDeleteTextures(n: Int, textures: IntArray, offset: Int)
    abstract fun glDeleteVertexArrays(n: Int, arrays: IntArray, offset: Int)
    abstract fun glDepthFunc(func: Int)
    abstract fun glDepthMask(flag: Boolean)
    abstract fun glDisable(cap: Int)
    abstract fun glDisableVertexAttribArray(index: Int)
    abstract fun glDrawArrays(mode: Int, first: Int, count: Int)
    abstract fun glDrawArraysInstanced(mode: Int, first: Int, count: Int, instanceCount: Int)
    abstract fun glDrawBuffers(n: Int, bufs: IntArray, offset: Int)
    abstract fun glDrawElements(mode: Int, count: Int, type: Int, offset: Int)
    abstract fun glEnable(cap: Int)
    abstract fun glEnableVertexAttribArray(index: Int)
    abstract fun glFramebufferRenderbuffer(target: Int, attachment: Int, renderbuffertarget: Int, renderbuffer: Int)
    abstract fun glFramebufferTexture2D(target: Int, attachment: Int, textarget: Int, texture: Int, level: Int)
    abstract fun glGenBuffers(n: Int, buffers: IntArray, offset: Int)
    abstract fun glGenFramebuffers(n: Int, framebuffers: IntArray, offset: Int)
    abstract fun glGenRenderbuffers(n: Int, renderbuffers: IntArray, offset: Int)
    abstract fun glGenTextures(n: Int, textures: IntArray, offset: Int)
    abstract fun glGenVertexArrays(n: Int, arrays: IntArray, offset: Int)
    abstract fun glGenerateMipmap(target: Int)
    abstract fun glGetAttribLocation(program: Int, name: String): Int
    abstract fun glGetIntegerv(pname: Int, params: IntArray, offset: Int)
    abstract fun glGetProgramInfoLog(program: Int): String
    abstract fun glGetProgramiv(program: Int, pname: Int, params: IntArray, offset: Int)
    abstract fun glGetString(name: Int): String?
    abstract fun glGetUniformLocation(program: Int, name: String): Int
    abstract fun glLinkProgram(program: Int)
    abstract fun glPixelStorei(pname: Int, param: Int)
    abstract fun glReadBuffer(mode: Int)
    abstract fun glRenderbufferStorage(target: Int, internalformat: Int, width: Int, height: Int)
    abstract fun glRenderbufferStorageMultisample(target: Int, samples: Int, internalformat: Int, width: Int, height: Int)
    abstract fun glScissor(x: Int, y: Int, width: Int, height: Int)
    abstract fun glTexImage2D(target: Int, level: Int, internalformat: Int, width: Int, height: Int, border: Int, format: Int, type: Int, pixels: Buffer?)
    abstract fun glTexParameteri(target: Int, pname: Int, param: Int)
    abstract fun glUniform1f(location: Int, x: Float)
    abstract fun glUniform1fv(location: Int, count: Int, v: FloatArray, offset: Int)
    abstract fun glUniform1i(location: Int, x: Int)
    abstract fun glUniform2f(location: Int, x: Float, y: Float)
    abstract fun glUniform2fv(location: Int, count: Int, v: FloatArray, offset: Int)
    abstract fun glUniform3f(location: Int, x: Float, y: Float, z: Float)
    abstract fun glUniform3fv(location: Int, count: Int, v: FloatArray, offset: Int)
    abstract fun glUniform3i(location: Int, x: Int, y: Int, z: Int)
    abstract fun glUniform4f(location: Int, x: Float, y: Float, z: Float, w: Float)
    abstract fun glUniform4fv(location: Int, count: Int, v: FloatArray, offset: Int)
    abstract fun glUniformMatrix4fv(location: Int, count: Int, transpose: Boolean, value: FloatArray, offset: Int)
    abstract fun glUseProgram(program: Int)
    abstract fun glVertexAttribDivisor(index: Int, divisor: Int)
    abstract fun glVertexAttribPointer(indx: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int)
    abstract fun glViewport(x: Int, y: Int, width: Int, height: Int)

    /** 同 GLUtils.texImage2D(target, level, bitmap, border)。 */
    abstract fun texImage2D(target: Int, level: Int, bitmap: Bitmap, border: Int)

    /** 同 GLUtils.texSubImage2D(target, level, xoffset, yoffset, bitmap)。 */
    abstract fun texSubImage2D(target: Int, level: Int, xoffset: Int, yoffset: Int, bitmap: Bitmap)

    /** 同 GlKit.compile：编译失败抛 IllegalStateException。 */
    abstract fun compile(type: Int, src: String): Int

    /** 同 GlKit.program：链接失败抛 IllegalStateException。 */
    fun program(vs: String, fs: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, vs)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        val p = glCreateProgram()
        glAttachShader(p, v)
        glAttachShader(p, f)
        glLinkProgram(p)
        glDeleteShader(v)
        glDeleteShader(f)
        val ok = IntArray(1)
        glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = glGetProgramInfoLog(p)
            glDeleteProgram(p)
            throw IllegalStateException("program link failed: $log")
        }
        return p
    }

    /** 能不能往半浮点纹理里画。 */
    abstract fun halfFloatTargets(): Boolean
}

/** 当前线程的图形接口（没设时是 OpenGL ES）。 */
internal object GxCurrent {
    @JvmField val local = ThreadLocal<Gx>()
}

internal val gx: Gx get() = GxCurrent.local.get() ?: GxGl

/** OpenGL ES 3：直接转给 GLES30。 */
internal object GxGl : Gx() {
    override val vulkan: Boolean get() = false
    override fun glActiveTexture(texture: Int) = GLES30.glActiveTexture(texture)
    override fun glAttachShader(program: Int, shader: Int) = GLES30.glAttachShader(program, shader)
    override fun glBindAttribLocation(program: Int, index: Int, name: String) = GLES30.glBindAttribLocation(program, index, name)
    override fun glBindBuffer(target: Int, buffer: Int) = GLES30.glBindBuffer(target, buffer)
    override fun glBindFramebuffer(target: Int, framebuffer: Int) = GLES30.glBindFramebuffer(target, framebuffer)
    override fun glBindRenderbuffer(target: Int, renderbuffer: Int) = GLES30.glBindRenderbuffer(target, renderbuffer)
    override fun glBindTexture(target: Int, texture: Int) = GLES30.glBindTexture(target, texture)
    override fun glBindVertexArray(array: Int) = GLES30.glBindVertexArray(array)
    override fun glBlendEquation(mode: Int) = GLES30.glBlendEquation(mode)
    override fun glBlendFunc(sfactor: Int, dfactor: Int) = GLES30.glBlendFunc(sfactor, dfactor)
    override fun glBlendFuncSeparate(srcRGB: Int, dstRGB: Int, srcAlpha: Int, dstAlpha: Int) = GLES30.glBlendFuncSeparate(srcRGB, dstRGB, srcAlpha, dstAlpha)
    override fun glBlitFramebuffer(srcX0: Int, srcY0: Int, srcX1: Int, srcY1: Int, dstX0: Int, dstY0: Int, dstX1: Int, dstY1: Int, mask: Int, filter: Int) =
        GLES30.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter)
    override fun glBufferData(target: Int, size: Int, data: Buffer?, usage: Int) = GLES30.glBufferData(target, size, data, usage)
    override fun glBufferSubData(target: Int, offset: Int, size: Int, data: Buffer) = GLES30.glBufferSubData(target, offset, size, data)
    override fun glCheckFramebufferStatus(target: Int): Int = GLES30.glCheckFramebufferStatus(target)
    override fun glClear(mask: Int) = GLES30.glClear(mask)
    override fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float) = GLES30.glClearColor(red, green, blue, alpha)
    override fun glCreateProgram(): Int = GLES30.glCreateProgram()
    override fun glDeleteBuffers(n: Int, buffers: IntArray, offset: Int) = GLES30.glDeleteBuffers(n, buffers, offset)
    override fun glDeleteFramebuffers(n: Int, framebuffers: IntArray, offset: Int) = GLES30.glDeleteFramebuffers(n, framebuffers, offset)
    override fun glDeleteProgram(program: Int) = GLES30.glDeleteProgram(program)
    override fun glDeleteRenderbuffers(n: Int, renderbuffers: IntArray, offset: Int) = GLES30.glDeleteRenderbuffers(n, renderbuffers, offset)
    override fun glDeleteShader(shader: Int) = GLES30.glDeleteShader(shader)
    override fun glDeleteTextures(n: Int, textures: IntArray, offset: Int) = GLES30.glDeleteTextures(n, textures, offset)
    override fun glDeleteVertexArrays(n: Int, arrays: IntArray, offset: Int) = GLES30.glDeleteVertexArrays(n, arrays, offset)
    override fun glDepthFunc(func: Int) = GLES30.glDepthFunc(func)
    override fun glDepthMask(flag: Boolean) = GLES30.glDepthMask(flag)
    override fun glDisable(cap: Int) = GLES30.glDisable(cap)
    override fun glDisableVertexAttribArray(index: Int) = GLES30.glDisableVertexAttribArray(index)
    override fun glDrawArrays(mode: Int, first: Int, count: Int) = GLES30.glDrawArrays(mode, first, count)
    override fun glDrawArraysInstanced(mode: Int, first: Int, count: Int, instanceCount: Int) = GLES30.glDrawArraysInstanced(mode, first, count, instanceCount)
    override fun glDrawBuffers(n: Int, bufs: IntArray, offset: Int) = GLES30.glDrawBuffers(n, bufs, offset)
    override fun glDrawElements(mode: Int, count: Int, type: Int, offset: Int) = GLES30.glDrawElements(mode, count, type, offset)
    override fun glEnable(cap: Int) = GLES30.glEnable(cap)
    override fun glEnableVertexAttribArray(index: Int) = GLES30.glEnableVertexAttribArray(index)
    override fun glFramebufferRenderbuffer(target: Int, attachment: Int, renderbuffertarget: Int, renderbuffer: Int) =
        GLES30.glFramebufferRenderbuffer(target, attachment, renderbuffertarget, renderbuffer)
    override fun glFramebufferTexture2D(target: Int, attachment: Int, textarget: Int, texture: Int, level: Int) =
        GLES30.glFramebufferTexture2D(target, attachment, textarget, texture, level)
    override fun glGenBuffers(n: Int, buffers: IntArray, offset: Int) = GLES30.glGenBuffers(n, buffers, offset)
    override fun glGenFramebuffers(n: Int, framebuffers: IntArray, offset: Int) = GLES30.glGenFramebuffers(n, framebuffers, offset)
    override fun glGenRenderbuffers(n: Int, renderbuffers: IntArray, offset: Int) = GLES30.glGenRenderbuffers(n, renderbuffers, offset)
    override fun glGenTextures(n: Int, textures: IntArray, offset: Int) = GLES30.glGenTextures(n, textures, offset)
    override fun glGenVertexArrays(n: Int, arrays: IntArray, offset: Int) = GLES30.glGenVertexArrays(n, arrays, offset)
    override fun glGenerateMipmap(target: Int) = GLES30.glGenerateMipmap(target)
    override fun glGetAttribLocation(program: Int, name: String): Int = GLES30.glGetAttribLocation(program, name)
    override fun glGetIntegerv(pname: Int, params: IntArray, offset: Int) = GLES30.glGetIntegerv(pname, params, offset)
    override fun glGetProgramInfoLog(program: Int): String = GLES30.glGetProgramInfoLog(program)
    override fun glGetProgramiv(program: Int, pname: Int, params: IntArray, offset: Int) = GLES30.glGetProgramiv(program, pname, params, offset)
    override fun glGetString(name: Int): String? = GLES30.glGetString(name)
    override fun glGetUniformLocation(program: Int, name: String): Int = GLES30.glGetUniformLocation(program, name)
    override fun glLinkProgram(program: Int) = GLES30.glLinkProgram(program)
    override fun glPixelStorei(pname: Int, param: Int) = GLES30.glPixelStorei(pname, param)
    override fun glReadBuffer(mode: Int) = GLES30.glReadBuffer(mode)
    override fun glRenderbufferStorage(target: Int, internalformat: Int, width: Int, height: Int) =
        GLES30.glRenderbufferStorage(target, internalformat, width, height)
    override fun glRenderbufferStorageMultisample(target: Int, samples: Int, internalformat: Int, width: Int, height: Int) =
        GLES30.glRenderbufferStorageMultisample(target, samples, internalformat, width, height)
    override fun glScissor(x: Int, y: Int, width: Int, height: Int) = GLES30.glScissor(x, y, width, height)
    override fun glTexImage2D(target: Int, level: Int, internalformat: Int, width: Int, height: Int, border: Int, format: Int, type: Int, pixels: Buffer?) =
        GLES30.glTexImage2D(target, level, internalformat, width, height, border, format, type, pixels)
    override fun glTexParameteri(target: Int, pname: Int, param: Int) = GLES30.glTexParameteri(target, pname, param)
    override fun glUniform1f(location: Int, x: Float) = GLES30.glUniform1f(location, x)
    override fun glUniform1fv(location: Int, count: Int, v: FloatArray, offset: Int) = GLES30.glUniform1fv(location, count, v, offset)
    override fun glUniform1i(location: Int, x: Int) = GLES30.glUniform1i(location, x)
    override fun glUniform2f(location: Int, x: Float, y: Float) = GLES30.glUniform2f(location, x, y)
    override fun glUniform2fv(location: Int, count: Int, v: FloatArray, offset: Int) = GLES30.glUniform2fv(location, count, v, offset)
    override fun glUniform3f(location: Int, x: Float, y: Float, z: Float) = GLES30.glUniform3f(location, x, y, z)
    override fun glUniform3fv(location: Int, count: Int, v: FloatArray, offset: Int) = GLES30.glUniform3fv(location, count, v, offset)
    override fun glUniform3i(location: Int, x: Int, y: Int, z: Int) = GLES30.glUniform3i(location, x, y, z)
    override fun glUniform4f(location: Int, x: Float, y: Float, z: Float, w: Float) = GLES30.glUniform4f(location, x, y, z, w)
    override fun glUniform4fv(location: Int, count: Int, v: FloatArray, offset: Int) = GLES30.glUniform4fv(location, count, v, offset)
    override fun glUniformMatrix4fv(location: Int, count: Int, transpose: Boolean, value: FloatArray, offset: Int) =
        GLES30.glUniformMatrix4fv(location, count, transpose, value, offset)
    override fun glUseProgram(program: Int) = GLES30.glUseProgram(program)
    override fun glVertexAttribDivisor(index: Int, divisor: Int) = GLES30.glVertexAttribDivisor(index, divisor)
    override fun glVertexAttribPointer(indx: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) =
        GLES30.glVertexAttribPointer(indx, size, type, normalized, stride, offset)
    override fun glViewport(x: Int, y: Int, width: Int, height: Int) = GLES30.glViewport(x, y, width, height)
    override fun texImage2D(target: Int, level: Int, bitmap: Bitmap, border: Int) = GLUtils.texImage2D(target, level, bitmap, border)
    override fun texSubImage2D(target: Int, level: Int, xoffset: Int, yoffset: Int, bitmap: Bitmap) =
        GLUtils.texSubImage2D(target, level, xoffset, yoffset, bitmap)
    override fun compile(type: Int, src: String): Int = GlKit.compile(type, src)
    override fun halfFloatTargets(): Boolean = GlKit.halfFloatTargets()
}
