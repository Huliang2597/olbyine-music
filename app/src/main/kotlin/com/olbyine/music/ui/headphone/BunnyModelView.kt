package com.olbyine.music.ui.headphone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.MotionEvent
import android.view.TextureView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * TANCHJIM BUNNY DSP 的实拍级 3D 模型（亮面版）。
 *
 * 网格和材质着色器移植自用户提供的「BUNNY DSP · 亮面版套图」页面（Blender 建模导出、量化后的网格 + WebGL2 着色器）：
 * - 网格：assets/headphone/bunny.mesh，19 个材质块，每块 [short xyz, short 法线] × 顶点数 + uint16 索引；
 * - 着色：柔光箱反射的镀铬件、透明壳体（先画不透明件，再混合画透明件）、磨砂颗粒、金色导管等，与原页面一致；
 * - 摆位：两只耳机按原页面的“设计摆位”放置，正交投影。
 * 手指横拖转、竖拖俯仰，松手有惯性，闲置时缓慢自转（和“我的耳机”里的其他模型一样的手感）。
 */
@SuppressLint("ViewConstructor")
class BunnyModelView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    @Volatile private var yaw = 0f
    @Volatile private var pitch = 0f
    @Volatile private var spin = 0f
    @Volatile private var touching = false
    @Volatile private var lastInteract = 0L
    private var render: RenderThread? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun release() {
        render?.quit()
        render = null
    }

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
                pitch = (pitch + dy / d * 0.35f).coerceIn(-50f, 50f)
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

    private class DrawSet(val vao: Int, val kind: Int, val ear: Int, val count: Int)

    private inner class RenderThread(private val texture: SurfaceTexture, @Volatile var w: Int, @Volatile var h: Int) : Thread("bunny-3d") {
        @Volatile private var running = true
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var program = 0
        private val buffers = ArrayList<Int>()
        private var sets: List<DrawSet> = emptyList()
        private var uBasis = 0
        private var uCenter = 0
        private var uPerspective = 0
        private var uFlip = 0
        private var uKind = 0

        fun resize(width: Int, height: Int) { w = width; h = height }
        fun quit() { running = false; interrupt() }

        override fun run() {
            if (!initEgl()) return
            program = buildProgram()
            if (program == 0 || !loadMesh()) { cleanup(); return }
            var last = System.nanoTime()
            val start = last
            while (running) {
                val now = System.nanoTime()
                val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                if (!touching) {
                    // 惯性逐渐衰减到缓慢自转；闲置 1.5 秒后俯仰回到轻轻摆动
                    val idle = (now - lastInteract) / 1e9f > 1.5f
                    val target = if (idle) 22f else 0f
                    spin += (target - spin) * min(1f, dt * if (idle) 0.8f else 2.2f)
                    yaw += spin * dt
                    if (idle) pitch += (sin((now - start) / 1e9f * .7f) * 5f - pitch) * min(1f, dt * 1.5f)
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
            val es3 = 0x40 // EGL_OPENGL_ES3_BIT_KHR
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_RENDERABLE_TYPE, es3,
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
            eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false
            eglSurface = EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0)
            return eglSurface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)
        }

        private fun loadMesh(): Boolean = runCatching {
            val bytes = context.assets.open("headphone/bunny.mesh").use { it.readBytes() }
            val data = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            data.put(bytes).position(0)
            var offset = 0
            val out = ArrayList<DrawSet>()
            for (block in BLOCKS) {
                val (kind, ear, nv, ni) = block
                val vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
                GLES30.glBindVertexArray(vao)
                val ids = IntArray(2).also { GLES30.glGenBuffers(2, it, 0) }
                buffers += ids[0]; buffers += ids[1]
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
                data.position(offset)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 12 * nv, data.slice(), GLES30.GL_STATIC_DRAW)
                offset += 12 * nv
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_SHORT, false, 12, 0)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_SHORT, true, 12, 6)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[1])
                data.position(offset)
                GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, 2 * ni, data.slice(), GLES30.GL_STATIC_DRAW)
                offset += 2 * ni
                out += DrawSet(vao, kind, ear, ni)
            }
            GLES30.glBindVertexArray(0)
            sets = out.sortedByDescending { it.kind }
            true
        }.getOrDefault(false)

        private fun draw() {
            val W = max(1, w)
            val H = max(1, h)
            GLES30.glViewport(0, 0, W, H)
            GLES30.glUseProgram(program)
            GLES30.glDepthMask(true)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClearDepthf(1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)
            // 两只耳机 + 设计摆位时的取景范围（与原页面一致），四周留一点边
            val factor = min(W / 56.9f, H / 41.0f) * .94f
            GLES30.glUniform2f(uPerspective, 2 * factor / W, 2 * factor / H)
            val free = rotate(pitch, yaw, 0f)
            val parts = listOf(1, 2).map { ear ->
                val left = ear == 1
                val sign = if (left) 1f else -1f
                val local = if (left) rotate(9f, 12f, 8f) else rotate(6f, -19f, -5f)
                val basis = prod(free, local)
                val focus = floatArrayOf(-sign * .92f, 1.12f, -2.68f)
                val at = if (left) floatArrayOf(-11.15f, 7.75f, 0f) else floatArrayOf(11.15f, -7.75f, 1.5f)
                val moved = transform(basis, focus)
                val center = FloatArray(3) { at[it] - moved[it] }
                val matrix = intArrayOf(0, 3, 6, 1, 4, 7, 2, 5, 8).map { basis[it] }.toFloatArray()
                Triple(ear, matrix, center) to sign
            }
            for (clear in booleanArrayOf(false, true)) {
                if (clear) {
                    // 透明壳体：不写深度，按透明度混合（颜色预乘进帧缓冲，TextureView 透明合成需要）
                    GLES30.glDepthMask(false)
                    GLES30.glEnable(GLES30.GL_BLEND)
                    GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                } else GLES30.glDisable(GLES30.GL_BLEND)
                for ((part, sign) in parts) {
                    val (ear, matrix, center) = part
                    GLES30.glUniformMatrix3fv(uBasis, 1, false, matrix, 0)
                    GLES30.glUniform3fv(uCenter, 1, center, 0)
                    for (set in sets) {
                        if ((set.kind <= 4) != clear || (set.ear != 0 && set.ear != ear)) continue
                        val flip = if (set.ear != 0) 1f else sign
                        GLES30.glFrontFace(if (flip < 0) GLES30.GL_CW else GLES30.GL_CCW)
                        GLES30.glUniform1f(uFlip, flip)
                        GLES30.glUniform1i(uKind, set.kind)
                        GLES30.glBindVertexArray(set.vao)
                        GLES30.glDrawElements(GLES30.GL_TRIANGLES, set.count, GLES30.GL_UNSIGNED_SHORT, 0)
                    }
                }
            }
            GLES30.glBindVertexArray(0)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        private fun buildProgram(): Int {
            fun shader(type: Int, src: String): Int {
                val id = GLES30.glCreateShader(type)
                GLES30.glShaderSource(id, src)
                GLES30.glCompileShader(id)
                val ok = IntArray(1)
                GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) {
                    android.util.Log.w("BunnyModel", GLES30.glGetShaderInfoLog(id))
                    GLES30.glDeleteShader(id)
                    return 0
                }
                return id
            }
            val vs = shader(GLES30.GL_VERTEX_SHADER, VERTEX)
            val fs = shader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT)
            if (vs == 0 || fs == 0) return 0
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, vs)
            GLES30.glAttachShader(p, fs)
            GLES30.glLinkProgram(p)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                android.util.Log.w("BunnyModel", GLES30.glGetProgramInfoLog(p))
                GLES30.glDeleteProgram(p)
                return 0
            }
            uBasis = GLES30.glGetUniformLocation(p, "basis")
            uCenter = GLES30.glGetUniformLocation(p, "center")
            uPerspective = GLES30.glGetUniformLocation(p, "perspective")
            uFlip = GLES30.glGetUniformLocation(p, "flip")
            uKind = GLES30.glGetUniformLocation(p, "kind")
            return p
        }

        private fun cleanup() {
            runCatching {
                if (sets.isNotEmpty()) GLES30.glDeleteVertexArrays(sets.size, sets.map { it.vao }.toIntArray(), 0)
                if (buffers.isNotEmpty()) GLES30.glDeleteBuffers(buffers.size, buffers.toIntArray(), 0)
                if (program != 0) GLES30.glDeleteProgram(program)
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, eglSurface)
                EGL14.eglDestroyContext(display, eglContext)
                EGL14.eglTerminate(display)
            }
        }
    }

    private companion object {
        /** [材质, 哪只耳朵(0 两只共用 / 1 左 / 2 右), 顶点数, 索引数]，顺序就是 bunny.mesh 里的存放顺序。 */
        val BLOCKS = listOf(
            listOf(15, 0, 6048, 30096), listOf(12, 0, 6432, 34080), listOf(19, 0, 2504, 13500), listOf(4, 0, 17548, 101088),
            listOf(7, 0, 16212, 90060), listOf(11, 0, 1936, 9744), listOf(13, 0, 468, 2652), listOf(10, 1, 678, 1956),
            listOf(3, 0, 13148, 78132), listOf(14, 0, 3072, 18432), listOf(1, 0, 9816, 55464), listOf(2, 0, 4704, 25140),
            listOf(18, 0, 1544, 7752), listOf(8, 0, 3648, 19368), listOf(6, 0, 11808, 69696), listOf(16, 0, 1392, 3480),
            listOf(9, 0, 5696, 32424), listOf(5, 0, 768, 3444), listOf(10, 2, 754, 2124),
        )

        fun prod(a: FloatArray, b: FloatArray): FloatArray {
            val out = FloatArray(9)
            for (row in 0 until 3) for (col in 0 until 3) {
                out[row * 3 + col] = a[3 * row] * b[col] + a[3 * row + 1] * b[3 + col] + a[3 * row + 2] * b[6 + col]
            }
            return out
        }

        fun transform(m: FloatArray, v: FloatArray): FloatArray =
            intArrayOf(0, 3, 6).map { k -> v[0] * m[k] + v[1] * m[k + 1] + v[2] * m[k + 2] }.toFloatArray()

        fun rotate(x: Float, y: Float, z: Float): FloatArray {
            val a = Math.toRadians(x.toDouble()).toFloat()
            val b = Math.toRadians(y.toDouble()).toFloat()
            val c = Math.toRadians(z.toDouble()).toFloat()
            return prod(
                floatArrayOf(cos(c), -sin(c), 0f, sin(c), cos(c), 0f, 0f, 0f, 1f),
                prod(
                    floatArrayOf(cos(b), 0f, sin(b), 0f, 1f, 0f, -sin(b), 0f, cos(b)),
                    floatArrayOf(1f, 0f, 0f, 0f, cos(a), -sin(a), 0f, sin(a), cos(a)),
                ),
            )
        }

        val VERTEX = """
            #version 300 es
            precision highp float;
            layout (location=0) in vec3 point;
            layout (location=1) in vec3 normal;
            uniform mat3 basis;
            uniform vec3 center;
            uniform vec2 perspective;
            uniform float flip;
            out vec3 N;
            out vec3 P;
            out vec3 objectPoint;
            void main(){
             vec3 orientation=vec3(flip,1.0,1.0);
             objectPoint=point/2048.;
             P=basis*(objectPoint*orientation)+center;
             N=basis*(normal*orientation);
             gl_Position=vec4(P.xy*perspective,-P.z/100.,1.0);
            }
        """.trimIndent()

        val FRAGMENT = """
            #version 300 es
            precision highp float;
            uniform int kind;
            in vec3 N;
            in vec3 P;
            in vec3 objectPoint;
            out vec4 color;
            float film(vec2 p) {
             vec3 p3=fract(vec3(p.xyx)*.1031);
             p3+=dot(p3,p3.yzx+33.33);
             return fract((p3.x+p3.y)*p3.z);
            }
            float matteGrain(vec3 p, float frequency){
             vec2 uv=(p.xy+p.z*vec2(.37,.71))*frequency;
             vec2 cell=floor(uv), f=smoothstep(vec2(0.),vec2(1.),fract(uv));
             vec2 footprint=fwidth(uv);
             float fade=1.-smoothstep(.62,2.25,max(footprint.x,footprint.y));
             float rowA=mix(film(cell),film(cell+vec2(1.,0.)),f.x);
             float rowB=mix(film(cell+vec2(0.,1.)),film(cell+vec2(1.,1.)),f.x);
             return (mix(rowA,rowB,f.y)-.5)*fade;
            }
            float softbox(vec3 p, vec3 d, vec2 size, float blur){
             vec3 c=normalize(d), u=normalize(cross(c,vec3(0.,1.,0.))), v=cross(u,c);
             vec2 space=vec2(dot(p,u),dot(p,v));
             float distance=max(abs(space.x)-size.x,abs(space.y)-size.y);
             blur=max(blur,.42*fwidth(distance));
             return (1.-smoothstep(-blur,blur,distance))*smoothstep(0.,.38,dot(p,c));
            }
            float stripLights(vec3 r){
             float top=softbox(r,vec3(-.37,.74,.65),vec2(.74,.112),.023);
             float bar=softbox(r,vec3(.81,.14,-.26),vec2(.079,.89),.018);
             float stripe=softbox(r,vec3(-.9,-.32,.12),vec2(.107,.75),.019);
             float base=softbox(r,vec3(.05,-.84,.50),vec2(.74,.070),.018);
             float back=softbox(r,vec3(-.4,.50,-.88),vec2(.66,.135),.036);
             return max(max(top,.97*bar),max(.94*stripe,max(.91*base,.76*back)));
            }
            float polish(vec3 dir,vec3 viewNormal,vec3 location) {
             vec3 q=normalize(dir+.029*location);
             float a=softbox(q,vec3(-.57,.16,.86),vec2(.092,.9),.042);
             float b=softbox(q,vec3(.72,.36,.71),vec2(.22,.77),.084);
             float c=softbox(q,vec3(-.20,-.55,-.98),vec2(.84,.173),.03);
             float d=softbox(q,vec3(.02,.73,-.85),vec2(.251,.50),.04);
             float blade=softbox(q,vec3(.96,-.23,.085),vec2(.192,.72),.021);
             float black=softbox(q,vec3(-.74,.19,-.46),vec2(.14,.85),.034);
             float low=softbox(q,vec3(-.04,-.82,-.03),vec2(.58,.108),.038);
             float fill=.543+.18*q.y+.095*sin(q.x*10.+q.y*3.5)+.081*cos(q.z*18.);
             float seam=softbox(q,vec3(.24,.91,.05),vec2(.57,.123),.035);
             float side=softbox(q,vec3(.89,.12,.68),vec2(.047,.82),.032);
             float dark=max(max(black,max(blade,low)),max(seam,side));
             float white=max(max(a,b),max(c,d));
             float line=stripLights(q);
             return mix(mix(fill,.183,dark),1.096,max(white,line));
            }
            void main() {
             vec3 n=normalize(N);
             vec3 e=vec3(0.,0.,1.);
             vec3 r=reflect(-e,n);
             vec3 rr=normalize(r+.017*P);
             float v=clamp(dot(n,e),0.,1.);
             float key=max(dot(n,normalize(vec3(-.37,.65,.80))),0.);
             float cool=max(dot(n,normalize(vec3(.8,-.14,.45))),0.);
             float silk=softbox(rr,vec3(-.21,.41,.88),vec2(.6,.26),.33);
             if(kind<=4){
              float edge=pow(1.-v,.49);
              float lamp=stripLights(rr);
              float l=polish(r,n,P);
              float f=.034+.89*pow(1.-v,3.55);
              float clearLayer=kind==2?.17:kind==1?.20:kind==3?.251:.196;
              float reflection=clamp(f+.436*edge+.28*lamp+.143*smoothstep(.85,1.05,l),.0,.955);
              float tr=clearLayer*(1.-reflection);
              float alpha=tr+reflection;
              vec3 mirror=vec3(.993,1.,1.009)*l;
              vec3 sky=vec3(.934,.947,.965)*(.89+.10*key);
              color=vec4(clamp((mirror*reflection+sky*tr)/alpha,0.,1.),alpha);
              return;
             }
             if(kind==5){
              float grain= .093*matteGrain(objectPoint,18.1)+.056*matteGrain(objectPoint,35.);
              float light=.556+.223*key+.078*silk+.10*n.y;
              light+=.115*clamp((objectPoint.y+1.50)/6.,-1.,1.)-.016*clamp(objectPoint.x/8.,-1.,1.);
              color=vec4(vec3(.999,1.,1.003)*clamp(light+grain,.51,.883),1.);
              return;
             }
             if(kind==10){
              float grain=.077*matteGrain(objectPoint,20.);
              float white=clamp(.891+.076*key+.011*silk+grain,.86,.99);
              color=vec4(vec3(1.002,1.,.998)*white,1.);
              return;
             }
             if(kind==6||kind==7){
              float l=polish(r,n,P);
              float value=kind==6?l*1.06:l*.965;
              color=vec4(clamp(vec3(.993,1.,1.012)*value,0.,1.),1.);
              return;
             }
             float top=softbox(rr,vec3(-.37,.74,.65),vec2(.71,.19),.075);
             float bar=softbox(rr,vec3(.81,.14,-.26),vec2(.095,.89),.034);
             float stripe=softbox(rr,vec3(-.9,-.32,.12),vec2(.158,.75),.042);
             float base=softbox(rr,vec3(.05,-.84,.50),vec2(.73,.106),.038);
             float back=softbox(rr,vec3(-.4,.5,-.88),vec2(.64,.35),.14);
             float spec=top*.78+bar*.9+stripe*.88+base*.67+back*.91+silk*.36;
             vec3 chrome=(.217+.19*rr.y+.066*cos(12.*rr.x))*vec3(.86,.94,1.)+vec3(.97,.99,1.)*spec;
             vec3 C;
             if(kind==11){ C=vec3(1.,.991,.976)*(.555+.331*key+.08*cool)+.072*spec;
             }else if(kind==12||kind==14){ C=vec3(1.,.735,.371)*(.35+.55*key+.27*cool+.60*spec); if(kind==14) C*=vec3(.91,.66,.57);
             }else if(kind==15){ C=vec3(.06,.071,.09)*(.7+key*.4);
             }else if(kind==9||kind==8||kind==19){ C=vec3(.091,.115,.152)*(.64+key*.84)+.23*chrome; if(kind==19) C+=.134;
             }else if(kind==16){ C=vec3(.48,.51,.54)*(.79+.58*key)+.15*chrome;
             }else{C=chrome+.02+.16*key+.09*cool;}
             color=vec4(clamp(C,vec3(0),vec3(1)),1.);
            }
        """.trimIndent()
    }
}
