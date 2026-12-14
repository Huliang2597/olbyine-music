package com.olbyine.music.ui.headphone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 单张产品图 → 可 360° 转动的立体模型。
 *
 * 做法（“轮廓膨胀”建模，Monster Mash / Teddy 一类草图建模用的思路）：
 * 1. 抠出主体轮廓；
 * 2. 对轮廓做距离变换，离边越远越“鼓”，按圆弧剖面算出厚度，得到一个圆润的实体；
 * 3. 正面贴原图，背面贴镜像并稍暗，前后在轮廓处无缝闭合；
 * 4. OpenGL 实时渲染：漫反射 + 高光 + 边缘光，手指拖动转动，松手有惯性，闲置时缓慢自转。
 * 用 TextureView 渲染，能正常参与圆角裁剪、滚动和透明叠加。
 */
@SuppressLint("ViewConstructor")
class Headphone3DView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    @Volatile private var model: Bitmap? = null
    @Volatile private var shape: HeadphoneShape = HeadphoneShape.OVER_EAR
    @Volatile private var modelVersion = 0
    @Volatile private var yaw = -25f
    @Volatile private var pitch = 8f
    @Volatile private var spin = 0f
    @Volatile private var touching = false
    @Volatile private var lastInteract = 0L
    private var render: RenderThread? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun setModel(bitmap: Bitmap, kind: HeadphoneShape = HeadphoneShape.PHOTO) {
        if (bitmap === model && kind == shape) return
        model = bitmap
        shape = kind
        modelVersion++
    }

    fun release() {
        render?.quit()
        render = null
    }

    // ---------- 触摸：横向拖动转、纵向小幅俯仰，竖向滑动明显时交给外层滚动
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = 0L
    private var owned = false
    private var downX = 0f
    private var downY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val d = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true; owned = false
                downX = event.x; downY = event.y
                lastX = event.x; lastY = event.y; lastT = event.eventTime
                spin = 0f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!owned) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    if (dx > 6 * d && dx > dy) { owned = true; parent?.requestDisallowInterceptTouchEvent(true) }
                    else if (dy > 10 * d && dy > dx * 1.4f) { touching = false; return false }
                }
                val dx = event.x - lastX
                val dy = event.y - lastY
                val dt = max(1L, event.eventTime - lastT)
                yaw += dx / d * 0.55f
                pitch = (pitch + dy / d * 0.35f).coerceIn(-45f, 45f)
                spin = dx / d * 0.55f / dt * 1000f
                lastX = event.x; lastY = event.y; lastT = event.eventTime
                lastInteract = System.nanoTime()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                lastInteract = System.nanoTime()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        render = RenderThread(surface, width, height).also { it.start() }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        render?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        render?.quit()
        render = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    // ---------- 渲染线程
    private inner class RenderThread(private val texture: SurfaceTexture, @Volatile var w: Int, @Volatile var h: Int) : Thread("headphone-3d") {
        @Volatile private var running = true
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var program = 0
        private var partsProgram = 0
        private var parts = false
        private var hasDecal = false
        private var textureId = 0
        private var vbo = 0
        private var ibo = 0
        private var indexCount = 0
        private var builtVersion = -1

        fun resize(width: Int, height: Int) { w = width; h = height }
        fun quit() { running = false; interrupt() }

        override fun run() {
            if (!initEgl()) return
            program = buildProgram()
            partsProgram = buildPartsProgram()
            var last = System.nanoTime()
            val start = last
            while (running) {
                val now = System.nanoTime()
                val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val version = modelVersion
                val bitmap = model
                if (bitmap != null && version != builtVersion) {
                    // 换模型（或换类型）时从正面附近开始转
                    runCatching { upload(bitmap, shape) }
                    builtVersion = version
                }
                if (!touching) {
                    // 惯性逐渐衰减到缓慢自转；闲置 1.5 秒后俯仰角回到轻微俯视
                    val idle = (now - lastInteract) / 1e9f > 1.5f
                    val target = if (idle) 22f else 0f
                    spin += (target - spin) * min(1f, dt * if (idle) 0.8f else 2.2f)
                    yaw += spin * dt
                    if (idle) pitch += (8f + sin((now - start) / 1e9f * .7f) * 4f - pitch) * min(1f, dt * 1.5f)
                }
                draw()
                EGL14.eglSwapBuffers(display, eglSurface)
                val spent = (System.nanoTime() - now) / 1_000_000L
                try { sleep(max(1L, 16L - spent)) } catch (_: InterruptedException) { break }
            }
            cleanup()
        }

        private fun initEgl(): Boolean {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SAMPLE_BUFFERS, 1, EGL14.EGL_SAMPLES, 4, EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                // 不支持多重采样就退回普通配置
                attribs[attribs.size - 5] = EGL14.EGL_NONE
                if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) return false
            }
            val config = configs[0] ?: return false
            eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            eglSurface = EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0)
            return eglSurface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)
        }

        private fun cleanup() {
            runCatching {
                if (textureId != 0) GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
                if (vbo != 0) GLES20.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
                if (program != 0) GLES20.glDeleteProgram(program)
                if (partsProgram != 0) GLES20.glDeleteProgram(partsProgram)
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, eglSurface)
                EGL14.eglDestroyContext(display, eglContext)
                EGL14.eglTerminate(display)
            }
        }

        private fun upload(bitmap: Bitmap, kind: HeadphoneShape) {
            val generated = if (kind == HeadphoneShape.PHOTO) null else HeadphoneModels.build(bitmap, kind)
            val mesh = generated?.let { Mesh(it.vertices, it.indices) } ?: buildMesh(bitmap)
            parts = generated != null
            hasDecal = generated?.decal != null
            val textureSource = if (generated != null) generated.decal ?: Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888) else bitmap
            if (vbo == 0) {
                val ids = IntArray(2)
                GLES20.glGenBuffers(2, ids, 0)
                vbo = ids[0]; ibo = ids[1]
            }
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, mesh.vertices.capacity() * 4, mesh.vertices, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.capacity() * 2, mesh.indices, GLES20.GL_STATIC_DRAW)
            indexCount = mesh.indices.capacity()
            // 纹理缩放成 2 的幂，才能生成 mipmap，转到侧面时不闪
            val pot = if (textureSource.width == textureSource.height && Integer.bitCount(textureSource.width) == 1) textureSource
            else Bitmap.createScaledBitmap(textureSource, 1024, 1024, true)
            if (textureId == 0) {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                textureId = ids[0]
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, pot, 0)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            if (pot !== bitmap) pot.recycle()
            if (textureSource !== bitmap && textureSource !== pot && !textureSource.isRecycled) textureSource.recycle()
        }

        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val modelM = FloatArray(16)
        private val tmp = FloatArray(16)
        private val mvp = FloatArray(16)

        private fun draw() {
            GLES20.glViewport(0, 0, w, h)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            if (indexCount == 0 || textureId == 0) return
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            val program = if (parts) partsProgram else program
            GLES20.glUseProgram(program)
            val aspect = w.toFloat() / max(1, h)
            Matrix.perspectiveM(proj, 0, 28f, aspect, 0.5f, 30f)
            val fit = if (aspect < 1f) 1f / aspect else 1f
            Matrix.setLookAtM(view, 0, 0f, 0f, 6.4f * fit, 0f, 0f, 0f, 0f, 1f, 0f)
            Matrix.setIdentityM(modelM, 0)
            Matrix.rotateM(modelM, 0, pitch, 1f, 0f, 0f)
            Matrix.rotateM(modelM, 0, yaw, 0f, 1f, 0f)
            Matrix.multiplyMM(tmp, 0, view, 0, modelM, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uModel"), 1, false, modelM, 0)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "uEye"), 0f, 0f, 6.4f * fit)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTex"), 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
            if (parts) {
                GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHasDecal"), if (hasDecal) 1f else 0f)
                val stride = HeadphoneModels.STRIDE * 4
                bindAttr(program, "aPos", 3, stride, 0)
                bindAttr(program, "aNor", 3, stride, 12)
                bindAttr(program, "aUv", 2, stride, 24)
                bindAttr(program, "aCol", 3, stride, 32)
                bindAttr(program, "aDecal", 1, stride, 44)
                bindAttr(program, "aGloss", 1, stride, 48)
            } else {
                val stride = 9 * 4
                bindAttr(program, "aPos", 3, stride, 0)
                bindAttr(program, "aNor", 3, stride, 12)
                bindAttr(program, "aUv", 2, stride, 24)
                bindAttr(program, "aBack", 1, stride, 32)
            }
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)
        }

        private fun bindAttr(program: Int, name: String, size: Int, stride: Int, offset: Int) {
            val loc = GLES20.glGetAttribLocation(program, name)
            if (loc < 0) return
            GLES20.glEnableVertexAttribArray(loc)
            GLES20.glVertexAttribPointer(loc, size, GLES20.GL_FLOAT, false, stride, offset)
        }

        /** 程序生成模型用的着色器：每个部件自己的颜色和光泽，金属件有环境反射，面板上叠产品图。 */
        private fun buildPartsProgram(): Int {
            val vs = """
                uniform mat4 uMvp; uniform mat4 uModel;
                attribute vec3 aPos; attribute vec3 aNor; attribute vec2 aUv; attribute vec3 aCol; attribute float aDecal; attribute float aGloss;
                varying vec3 vNor; varying vec2 vUv; varying vec3 vPos; varying vec3 vCol; varying float vDecal; varying float vGloss;
                void main() {
                    vPos = (uModel * vec4(aPos, 1.0)).xyz;
                    vNor = (uModel * vec4(aNor, 0.0)).xyz;
                    vUv = aUv; vCol = aCol; vDecal = aDecal; vGloss = aGloss;
                    gl_Position = uMvp * vec4(aPos, 1.0);
                }
            """.trimIndent()
            val fs = """
                precision mediump float;
                uniform sampler2D uTex; uniform vec3 uEye; uniform float uHasDecal;
                varying vec3 vNor; varying vec2 vUv; varying vec3 vPos; varying vec3 vCol; varying float vDecal; varying float vGloss;
                void main() {
                    vec3 base = vCol;
                    if (uHasDecal > 0.5 && vDecal > 0.01) {
                        vec2 d = vUv - 0.5;
                        float inside = 1.0 - smoothstep(0.44, 0.5, length(d));
                        vec4 t = texture2D(uTex, clamp(vUv, 0.0, 1.0));
                        base = mix(base, t.rgb / max(t.a, 0.001), clamp(t.a * inside * vDecal, 0.0, 1.0));
                    }
                    vec3 n = normalize(vNor);
                    if (!gl_FrontFacing) n = -n;
                    vec3 v = normalize(uEye - vPos);
                    vec3 l1 = normalize(vec3(-0.5, 0.8, 0.9));
                    vec3 l2 = normalize(vec3(0.9, -0.2, 0.4));
                    float diff = max(dot(n, l1), 0.0) * 0.72 + max(dot(n, l2), 0.0) * 0.26;
                    float shine = mix(8.0, 110.0, vGloss);
                    float spec = pow(max(dot(n, normalize(l1 + v)), 0.0), shine) * mix(0.06, 0.85, vGloss)
                        + pow(max(dot(n, normalize(l2 + v)), 0.0), shine * 0.5) * mix(0.02, 0.22, vGloss);
                    vec3 r = reflect(-v, n);
                    vec3 env = mix(vec3(0.18, 0.19, 0.22), vec3(0.95, 0.96, 1.0), smoothstep(-0.4, 0.7, r.y));
                    float fres = pow(1.0 - max(dot(n, v), 0.0), 4.0);
                    float metal = smoothstep(0.88, 0.97, vGloss);
                    vec3 lit = base * (0.36 + 0.72 * diff);
                    lit = mix(lit, base * env * 1.15, metal * 0.55);
                    vec3 col = lit + vec3(spec) + env * fres * mix(0.05, 0.42, vGloss) + vec3(fres * 0.10);
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()
            fun shader(type: Int, src: String): Int = GLES20.glCreateShader(type).also {
                GLES20.glShaderSource(it, src)
                GLES20.glCompileShader(it)
            }
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(p)
            return p
        }

        private fun buildProgram(): Int {
            val vs = """
                uniform mat4 uMvp; uniform mat4 uModel;
                attribute vec3 aPos; attribute vec3 aNor; attribute vec2 aUv; attribute float aBack;
                varying vec3 vNor; varying vec2 vUv; varying vec3 vPos; varying float vBack;
                void main() {
                    vPos = (uModel * vec4(aPos, 1.0)).xyz;
                    vNor = (uModel * vec4(aNor, 0.0)).xyz;
                    vUv = aUv; vBack = aBack;
                    gl_Position = uMvp * vec4(aPos, 1.0);
                }
            """.trimIndent()
            val fs = """
                precision mediump float;
                uniform sampler2D uTex; uniform vec3 uEye;
                varying vec3 vNor; varying vec2 vUv; varying vec3 vPos; varying float vBack;
                void main() {
                    vec4 c = texture2D(uTex, vUv);
                    if (c.a < 0.35) discard;
                    vec3 base = c.rgb / max(c.a, 0.001);
                    base *= mix(1.0, 0.78, vBack);
                    vec3 n = normalize(vNor);
                    vec3 v = normalize(uEye - vPos);
                    vec3 l1 = normalize(vec3(-0.5, 0.8, 0.9));
                    vec3 l2 = normalize(vec3(0.9, -0.2, 0.4));
                    float d = max(dot(n, l1), 0.0) * 0.75 + max(dot(n, l2), 0.0) * 0.25;
                    vec3 hv = normalize(l1 + v);
                    float spec = pow(max(dot(n, hv), 0.0), 60.0) * 0.55 + pow(max(dot(n, normalize(l2 + v)), 0.0), 24.0) * 0.12;
                    float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.30;
                    vec3 col = base * (0.42 + 0.72 * d) + vec3(spec + rim);
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()
            fun shader(type: Int, src: String): Int = GLES20.glCreateShader(type).also {
                GLES20.glShaderSource(it, src)
                GLES20.glCompileShader(it)
            }
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(p)
            return p
        }
    }

    private class Mesh(val vertices: FloatBuffer, val indices: ShortBuffer)

    /** 轮廓膨胀建模：网格 + 距离变换 + 圆弧剖面厚度 + 法线。 */
    private fun buildMesh(bitmap: Bitmap): Mesh {
        val bw = bitmap.width
        val bh = bitmap.height
        val n = 110
        val gw = if (bw >= bh) n else max(12, n * bw / bh)
        val gh = if (bh >= bw) n else max(12, n * bh / bw)
        val px = IntArray(bw * bh)
        bitmap.getPixels(px, 0, bw, 0, 0, bw, bh)
        // 每个网格点取周围半格内最大透明度（膨胀一点，网格完全盖住主体，细边由片元着色器按透明度裁掉）
        val inside = BooleanArray(gw * gh)
        val rx = max(1, bw / (gw - 1) / 2 + 1)
        val ry = max(1, bh / (gh - 1) / 2 + 1)
        for (j in 0 until gh) for (i in 0 until gw) {
            val cx = i * (bw - 1) / (gw - 1)
            val cy = j * (bh - 1) / (gh - 1)
            var hit = false
            var y = max(0, cy - ry)
            while (!hit && y <= min(bh - 1, cy + ry)) {
                var x = max(0, cx - rx)
                while (x <= min(bw - 1, cx + rx)) {
                    if (Color.alpha(px[y * bw + x]) > 100) { hit = true; break }
                    x += 2
                }
                y += 2
            }
            inside[j * gw + i] = hit
        }
        // 距离变换（倒角近似）
        val inf = 1e9f
        val dist = FloatArray(gw * gh) { if (inside[it]) inf else 0f }
        for (j in 0 until gh) for (i in 0 until gw) {
            val k = j * gw + i
            if (!inside[k]) continue
            var v = dist[k]
            if (i == 0 || j == 0 || i == gw - 1 || j == gh - 1) v = min(v, 1f)
            if (i > 0) v = min(v, dist[k - 1] + 1f)
            if (j > 0) v = min(v, dist[k - gw] + 1f)
            if (i > 0 && j > 0) v = min(v, dist[k - gw - 1] + 1.414f)
            if (i < gw - 1 && j > 0) v = min(v, dist[k - gw + 1] + 1.414f)
            dist[k] = v
        }
        for (j in gh - 1 downTo 0) for (i in gw - 1 downTo 0) {
            val k = j * gw + i
            if (!inside[k]) continue
            var v = dist[k]
            if (i < gw - 1) v = min(v, dist[k + 1] + 1f)
            if (j < gh - 1) v = min(v, dist[k + gw] + 1f)
            if (i < gw - 1 && j < gh - 1) v = min(v, dist[k + gw + 1] + 1.414f)
            if (i > 0 && j < gh - 1) v = min(v, dist[k + gw - 1] + 1.414f)
            dist[k] = v
        }
        var dmax = 1f
        for (v in dist) if (v < inf && v > dmax) dmax = v
        val span = max(gw, gh) - 1f
        val world = 2f / span
        val thick = 0.20f
        val height = FloatArray(gw * gh)
        for (k in height.indices) if (inside[k]) {
            val t = ((dist[k] - 1f) / max(1f, dmax - 1f)).coerceIn(0f, 1f)
            // 圆弧剖面：边缘陡、中间平缓，像真实外壳一样圆润
            height[k] = thick * sqrt(1f - (1f - t) * (1f - t))
        }
        // 平滑一遍，法线更柔和
        val smooth = height.copyOf()
        for (j in 1 until gh - 1) for (i in 1 until gw - 1) {
            val k = j * gw + i
            if (!inside[k] || dist[k] <= 1f) continue
            smooth[k] = (height[k] * 4 + height[k - 1] + height[k + 1] + height[k - gw] + height[k + gw]) / 8f
        }
        val index = IntArray(gw * gh) { -1 }
        var count = 0
        for (k in inside.indices) if (inside[k]) index[k] = count++
        val verts = ByteBuffer.allocateDirect(count * 2 * 9 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val halfW = (gw - 1) * world / 2f
        val halfH = (gh - 1) * world / 2f
        for (side in 0..1) for (j in 0 until gh) for (i in 0 until gw) {
            val k = j * gw + i
            if (!inside[k]) continue
            val hz = smooth[k]
            val hl = if (i > 0 && inside[k - 1]) smooth[k - 1] else 0f
            val hr = if (i < gw - 1 && inside[k + 1]) smooth[k + 1] else 0f
            val hu = if (j > 0 && inside[k - gw]) smooth[k - gw] else 0f
            val hd = if (j < gh - 1 && inside[k + gw]) smooth[k + gw] else 0f
            val dx = (hr - hl) / (2f * world)
            val dy = -(hd - hu) / (2f * world)
            val sign = if (side == 0) 1f else -1f
            // 正面 z=+h、背面 z=-h，两面法线的 xy 分量相同（都朝轮廓外侧），z 分量相反
            var nx = -dx
            var ny = -dy
            var nz = sign
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            nx /= len; ny /= len; nz /= len
            verts.put(i * world - halfW).put(halfH - j * world).put(hz * sign)
            verts.put(nx).put(ny).put(nz)
            verts.put(i / (gw - 1f)).put(j / (gh - 1f))
            verts.put(side.toFloat())
        }
        verts.position(0)
        val tris = ArrayList<Short>()
        for (j in 0 until gh - 1) for (i in 0 until gw - 1) {
            val a = index[j * gw + i]
            val b = index[j * gw + i + 1]
            val c = index[(j + 1) * gw + i]
            val d = index[(j + 1) * gw + i + 1]
            if (a < 0 || b < 0 || c < 0 || d < 0) continue
            tris += a.toShort(); tris += c.toShort(); tris += b.toShort()
            tris += b.toShort(); tris += c.toShort(); tris += d.toShort()
            tris += (a + count).toShort(); tris += (b + count).toShort(); tris += (c + count).toShort()
            tris += (b + count).toShort(); tris += (d + count).toShort(); tris += (c + count).toShort()
        }
        val idx = ByteBuffer.allocateDirect(tris.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        tris.forEach { idx.put(it) }
        idx.position(0)
        return Mesh(verts, idx)
    }
}
