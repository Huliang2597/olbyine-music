// 町景的时域超分：移植自 Arm® Accuracy Super Resolution™（Arm ASR，MIT），它本身改编自 AMD FidelityFX™ Super Resolution 2.2.2（MIT）。
// Copyright © 2023 Advanced Micro Devices, Inc. / Copyright © 2024-2025 Arm Limited. 许可见 licenses/arm-asr-LICENSE.txt。
//
// 算法按 ASR 的“平衡”档（5 点 Lanczos 上采样、9 点 Catmull-Rom 历史重投影、关掉亮度不稳定检测），
// 与原版的差别都是为了在 GLES 3.0 和我们自己的 Vulkan 翻译层上只用片元着色器跑：
//  - 原版“重建上一帧深度”是计算着色器原子写（把这一帧的深度散射回上一帧的位置）；这里直接留着上一帧的深度，
//    把这一帧的点换到上一帧相机里比，判断是不是刚露出来的（正交相机，按世界单位比）。
//  - 原版的“锁定”遍是计算着色器散射写到高分辨率；这里改成在累加遍里按高分辨率像素反查对应的低分辨率像素（一一对应，等价）。
//  - 原版的亮度金字塔（自动曝光 + 第 4 级 mip 当“着色变化”参考）改成两遍降采样，只做着色变化那一级；曝光固定为 1。
//  - 输入是町景后期之后的 sRGB 画面（不是线性 HDR）：累加在感知空间做，锁定用的亮度先按 c² 近似回线性。
//  - 运动矢量：静止的东西按深度和上一帧相机反投影出来，会动的（车、门、风扇）另画一遍速度；雨雪等透明物按
//    “画透明物之前 / 之后”的差自动生成反应遮罩（即 ASR 的 autogen reactive）。
package com.olbyine.music.ui.lyricfx

import android.opengl.GLES30
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** 一帧交给超分的参数。 */
internal class MachiAsrFrame {
    /** 这一帧的抖动（渲染像素，y 朝上，和投影矩阵里加的平移一致）。 */
    var jitterX = 0f
    var jitterY = 0f
    /** 带抖动的当前 viewProj 的逆。 */
    val invViewProj = FloatArray(16)
    /** 上一帧不带抖动的 viewProj。 */
    val prevViewProj = FloatArray(16)
    var near = .1f
    var far = 200f
    /** 渲染分辨率下一个像素对应的世界尺寸（判断“露出来”的深度差门限）。 */
    var pixelWorld = .01f
    var grain = 0f
    var time = 0f
    /** 镜头切换、场景重建时设 true：丢掉历史。 */
    var reset = false
}

/**
 * 输入：[inputTex]（后期之后的画面，渲染分辨率）、场景深度、速度图、透明物前后两张场景色；输出画到帧缓冲 0（显示分辨率）。
 * 只在 GL 线程上用。
 */
internal class MachiAsr(
    private val renderW: Int,
    private val renderH: Int,
    private val displayW: Int,
    private val displayH: Int,
) {
    /** 后期最后一遍画到这里。 */
    val inputTex = tex(renderW, renderH, false, GLES30.GL_LINEAR)
    val inputFbo = fbo(inputTex)
    /** 画透明物（雨雪）之前的场景色。 */
    val snapTex = tex(renderW, renderH, false, GLES30.GL_NEAREST)
    val snapFbo = fbo(snapTex)
    /** 会动的东西的速度（rg：uv 单位的运动矢量，b：反应度，a：1 表示这里有速度）。 */
    val velTex = tex(renderW, renderH, true, GLES30.GL_NEAREST)
    val velFbo = fbo(velTex)

    private val dilated = Array(2) { tex(renderW, renderH, true, GLES30.GL_LINEAR) }
    private val reactiveIn = tex(renderW, renderH, false, GLES30.GL_NEAREST)
    private val prepared = tex(renderW, renderH, true, GLES30.GL_LINEAR)
    private val masks = tex(renderW, renderH, false, GLES30.GL_LINEAR)
    private val history = Array(2) { tex(displayW, displayH, true, GLES30.GL_LINEAR) }
    private val lock = Array(2) { tex(displayW, displayH, true, GLES30.GL_LINEAR) }
    private val lumaQW = max(1, (renderW + 3) / 4)
    private val lumaQH = max(1, (renderH + 3) / 4)
    private val lumaMW = max(1, renderW / 32)
    private val lumaMH = max(1, renderH / 32)
    private val lumaQ = tex(lumaQW, lumaQH, true, GLES30.GL_LINEAR)
    private val lumaM = tex(lumaMW, lumaMH, true, GLES30.GL_LINEAR)

    private val reconFbo = Array(2) { fbo(dilated[it], reactiveIn) }
    private val clipFbo = fbo(prepared, masks)
    private val accumFbo = Array(2) { fbo(history[it], lock[it]) }
    private val lumaQFbo = fbo(lumaQ)
    private val lumaMFbo = fbo(lumaM)

    private val pLumaQ = Prog(LUMA_Q_FS)
    private val pLumaM = Prog(LUMA_M_FS)
    private val pRecon = Prog(RECON_FS)
    private val pClip = Prog(CLIP_FS)
    private val pAccum = Prog(ACCUM_FS)
    private val pRcas = Prog(RCAS_FS)
    val pVel = Prog(VEL_FS, VEL_VS)

    private val vao: Int
    private val quad: Int

    /** 抖动序列长度（ASR：8 × 放大倍数²）。 */
    val phaseCount = max(1, (8f * (displayW.toFloat() / renderW).pow(2)).toInt())
    private var frameIndex = 0
    private var cur = 0

    val complete: Boolean

    init {
        vao = GlKit.gen(gx::glGenVertexArrays)
        quad = GlKit.gen(gx::glGenBuffers)
        gx.glBindVertexArray(vao)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quad)
        val tri = GlKit.floats(6).apply { put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)); flip() }
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, 24, tri, GLES30.GL_STATIC_DRAW)
        gx.glEnableVertexAttribArray(0)
        gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        gx.glBindVertexArray(0)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        var ok = true
        for (f in intArrayOf(inputFbo, snapFbo, velFbo, reconFbo[0], reconFbo[1], clipFbo, accumFbo[0], accumFbo[1], lumaQFbo, lumaMFbo)) {
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f)
            if (gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) ok = false
        }
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        complete = ok && listOf(pLumaQ, pLumaM, pRecon, pClip, pAccum, pRcas, pVel).all { it.id != 0 }
    }

    /** 第 [index] 帧的抖动（Halton 2、3，范围 ±0.5 像素）。 */
    fun jitter(out: FloatArray) {
        val i = frameIndex % phaseCount + 1
        out[0] = halton(i, 2) - .5f
        out[1] = halton(i, 3) - .5f
    }

    /** 跑完整个超分，结果画到帧缓冲 0。[sceneTex] / [depthTex]：后期解析出来的场景色和深度。 */
    fun render(f: MachiAsrFrame, sceneTex: Int, depthTex: Int) {
        if (f.reset) frameIndex = 0
        val prev = cur
        cur = 1 - cur
        gx.glDisable(GLES30.GL_DEPTH_TEST)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glDisable(GLES30.GL_CULL_FACE)
        gx.glDepthMask(false)
        gx.glBindVertexArray(vao)

        // 1. 亮度：1/4 再到 1/32（着色变化的参考）
        pLumaQ.use()
        bind(0, inputTex); pLumaQ.i1("tColor", 0)
        pLumaQ.f2("uSrcTexel", 1f / renderW, 1f / renderH)
        draw(lumaQFbo, lumaQW, lumaQH)
        pLumaM.use()
        bind(0, lumaQ); pLumaM.i1("tSrc", 0)
        pLumaM.f2("uSrcTexel", 1f / lumaQW, 1f / lumaQH)
        draw(lumaMFbo, lumaMW, lumaMH)

        // 2. 扩张：最近深度的运动矢量、深度、锁定亮度；反应遮罩输入
        pRecon.use()
        common(pRecon, f)
        bind(0, depthTex); pRecon.i1("tDepth", 0)
        bind(1, velTex); pRecon.i1("tVel", 1)
        bind(2, inputTex); pRecon.i1("tColor", 2)
        bind(3, snapTex); pRecon.i1("tSnap", 3)
        bind(4, sceneTex); pRecon.i1("tScene", 4)
        pRecon.m4("uInvVP", f.invViewProj)
        pRecon.m4("uPrevVP", f.prevViewProj)
        draw(reconFbo[cur], renderW, renderH)

        // 3. 露出检测 + 准备好的输入色 + 反应遮罩扩张
        pClip.use()
        common(pClip, f)
        bind(0, dilated[cur]); pClip.i1("tDilated", 0)
        bind(1, dilated[prev]); pClip.i1("tPrevDilated", 1)
        bind(2, reactiveIn); pClip.i1("tReactive", 2)
        bind(3, inputTex); pClip.i1("tColor", 3)
        pClip.m4("uInvVP", f.invViewProj)
        pClip.m4("uPrevVP", f.prevViewProj)
        val diag = kotlin.math.sqrt((renderW * renderW + renderH * renderH).toFloat())
        pClip.f1("uSep", max(.2f, 10f * f.pixelWorld))
        pClip.f1("uDepthPower", 1f + 2f * (diag / 2202.9f).coerceIn(0f, 1f))
        draw(clipFbo, renderW, renderH)

        // 4. 累加（含锁定）
        pAccum.use()
        common(pAccum, f)
        bind(0, masks); pAccum.i1("tMasks", 0)
        bind(1, prepared); pAccum.i1("tPrepared", 1)
        bind(2, dilated[cur]); pAccum.i1("tDilated", 2)
        bind(3, history[prev]); pAccum.i1("tHistory", 3)
        bind(4, lock[prev]); pAccum.i1("tLock", 4)
        bind(5, lumaM); pAccum.i1("tLumaMip", 5)
        pAccum.f1("uFrameIndex", frameIndex.toFloat())
        pAccum.f1("uPhases", phaseCount.toFloat())
        pAccum.f2("uMipSize", lumaMW.toFloat(), lumaMH.toFloat())
        draw(accumFbo[cur], displayW, displayH)

        // 5. RCAS 锐化 + 颗粒 → 帧缓冲 0
        pRcas.use()
        bind(0, history[cur]); pRcas.i1("tColor", 0)
        pRcas.f2("uDisplay", displayW.toFloat(), displayH.toFloat())
        pRcas.f1("uSharp", RCAS_SHARPNESS)
        pRcas.f1("uGrain", f.grain)
        pRcas.f1("uTime", f.time)
        draw(0, displayW, displayH)

        gx.glBindVertexArray(0)
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        gx.glDepthMask(true)
        frameIndex++
        f.reset = false
    }

    private fun common(p: Prog, f: MachiAsrFrame) {
        p.f2("uRender", renderW.toFloat(), renderH.toFloat())
        p.f2("uDisplay", displayW.toFloat(), displayH.toFloat())
        p.f2("uJitter", f.jitterX, f.jitterY)
        p.f1("uNear", f.near)
        p.f1("uFar", f.far)
    }

    private fun bind(unit: Int, t: Int) {
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, t)
    }

    private fun draw(target: Int, w: Int, h: Int) {
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target)
        gx.glViewport(0, 0, w, h)
        gx.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    fun release() {
        val texes = intArrayOf(inputTex, snapTex, velTex, dilated[0], dilated[1], reactiveIn, prepared, masks, history[0], history[1], lock[0], lock[1], lumaQ, lumaM)
        gx.glDeleteTextures(texes.size, texes, 0)
        val fbos = intArrayOf(inputFbo, snapFbo, velFbo, reconFbo[0], reconFbo[1], clipFbo, accumFbo[0], accumFbo[1], lumaQFbo, lumaMFbo)
        gx.glDeleteFramebuffers(fbos.size, fbos, 0)
        listOf(pLumaQ, pLumaM, pRecon, pClip, pAccum, pRcas, pVel).forEach { gx.glDeleteProgram(it.id) }
        gx.glDeleteBuffers(1, intArrayOf(quad), 0)
        gx.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }

    internal class Prog(fs: String, vs: String = QUAD_VS) {
        val id = runCatching { gx.program(vs, fs) }.getOrDefault(0)
        private val locs = HashMap<String, Int>()
        fun loc(n: String) = locs.getOrPut(n) { gx.glGetUniformLocation(id, n) }
        fun use() = gx.glUseProgram(id)
        fun f1(n: String, v: Float) = gx.glUniform1f(loc(n), v)
        fun f2(n: String, a: Float, b: Float) = gx.glUniform2f(loc(n), a, b)
        fun i1(n: String, v: Int) = gx.glUniform1i(loc(n), v)
        fun m4(n: String, m: FloatArray) = gx.glUniformMatrix4fv(loc(n), 1, false, m, 0)
    }

    private companion object {
        /** ASR 的锐度 0.8（0..1）→ RCAS 的“档”：2^-(2-2×0.8)。 */
        val RCAS_SHARPNESS = 2f.pow(-(2f - 2f * .8f))

        fun halton(index: Int, base: Int): Float {
            var f = 1f; var r = 0f; var i = index
            while (i > 0) { f /= base; r += f * (i % base); i /= base }
            return r
        }

        fun tex(w: Int, h: Int, half: Boolean, filter: Int): Int {
            val t = GlKit.gen(gx::glGenTextures)
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, t)
            if (half) gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
            else gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            return t
        }

        fun fbo(vararg colors: Int): Int {
            val f = GlKit.gen(gx::glGenFramebuffers)
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f)
            colors.forEachIndexed { k, t ->
                gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0 + k, GLES30.GL_TEXTURE_2D, t, 0)
            }
            if (colors.size > 1) gx.glDrawBuffers(colors.size, IntArray(colors.size) { GLES30.GL_COLOR_ATTACHMENT0 + it }, 0)
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            return f
        }

        const val QUAD_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }
"""

        const val COMMON = """
precision highp float;
precision highp int;
precision highp sampler2D;
in vec2 vUv;
uniform vec2 uRender;
uniform vec2 uDisplay;
uniform vec2 uJitter;
uniform float uNear;
uniform float uFar;
const float EPS = 1e-3;
float sat(float x) { return clamp(x, 0.0, 1.0); }
float lumaOf(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
float perceivedLuma(vec3 lin) {
    float l = lumaOf(lin);
    return (l <= 216.0 / 24389.0 ? l * (24389.0 / 27.0) : pow(l, 1.0 / 3.0) * 116.0 - 16.0) * 0.01;
}
vec3 rgbToYCoCg(vec3 c) { return vec3(0.25 * c.r + 0.5 * c.g + 0.25 * c.b, 0.5 * c.r - 0.5 * c.b, -0.25 * c.r + 0.5 * c.g - 0.25 * c.b); }
vec3 yCoCgToRgb(vec3 c) { return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z); }
vec3 tonemap(vec3 c) { return c / (max(max(0.0, c.r), max(c.g, c.b)) + 1.0); }
bool onScreen(ivec2 p, ivec2 s) { return p.x >= 0 && p.y >= 0 && p.x < s.x && p.y < s.y; }
ivec2 clampPx(ivec2 p, ivec2 s) { return clamp(p, ivec2(0), s - 1); }
vec2 clampUv(vec2 uv, vec2 size) { return clamp(uv * size, vec2(0.5), size - 0.5) / size; }
float viewDepth(float d) { return uNear + d * (uFar - uNear); }
"""

        // 1/4：每个像素取 4 个双线性点（覆盖 4×4），对数亮度求平均
        const val LUMA_Q_FS = "#version 300 es\n" + COMMON + """
uniform sampler2D tColor;
uniform vec2 uSrcTexel;
out vec4 fragColor;
float logLuma(vec2 uv) { vec3 c = texture(tColor, uv).rgb; return log(max(EPS, lumaOf(c * c))); }
void main() {
    vec2 base = floor(gl_FragCoord.xy) * 4.0;
    float s = logLuma((base + vec2(1.0, 1.0)) * uSrcTexel) + logLuma((base + vec2(3.0, 1.0)) * uSrcTexel)
            + logLuma((base + vec2(1.0, 3.0)) * uSrcTexel) + logLuma((base + vec2(3.0, 3.0)) * uSrcTexel);
    fragColor = vec4(s * 0.25);
}
"""

        // 1/32（ASR 金字塔第 4 级）：在 1/4 图上取 4×4 个双线性点（覆盖 8×8）
        const val LUMA_M_FS = "#version 300 es\n" + COMMON + """
uniform sampler2D tSrc;
uniform vec2 uSrcTexel;
out vec4 fragColor;
void main() {
    vec2 base = floor(gl_FragCoord.xy) * 8.0;
    float s = 0.0;
    for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) s += texture(tSrc, (base + vec2(float(x), float(y)) * 2.0 + 1.0) * uSrcTexel).r;
    fragColor = vec4(s / 16.0);
}
"""

        // ReconstructAndDilate：3×3 里最近的深度、那里的运动矢量；锁定用的亮度；反应遮罩输入（autogen reactive）
        const val RECON_FS = "#version 300 es\n" + COMMON + """
uniform sampler2D tDepth;
uniform sampler2D tVel;
uniform sampler2D tColor;
uniform sampler2D tSnap;
uniform sampler2D tScene;
uniform mat4 uInvVP;
uniform mat4 uPrevVP;
layout(location = 0) out vec4 outDilated;
layout(location = 1) out vec4 outReactive;
vec2 motionAt(ivec2 p, float d) {
    vec4 v = texelFetch(tVel, p, 0);
    if (v.a > 0.5) return v.rg;
    if (d > 0.9999) return vec2(0.0);
    vec2 uv = (vec2(p) + 0.5) / uRender;
    vec4 w = uInvVP * vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    w /= w.w;
    vec4 pc = uPrevVP * w;
    return (pc.xy / pc.w * 0.5 + 0.5) - (uv - uJitter / uRender);
}
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    ivec2 size = ivec2(uRender);
    float nearest = texelFetch(tDepth, p, 0).x;
    ivec2 nearestAt = p;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 q = p + ivec2(x, y);
        if ((x == 0 && y == 0) || !onScreen(q, size)) continue;
        float d = texelFetch(tDepth, q, 0).x;
        if (d < nearest) { nearest = d; nearestAt = q; }
    }
    vec2 mv = motionAt(nearestAt, nearest);
    vec3 c = max(texelFetch(tColor, p, 0).rgb, vec3(0.0));
    float lockLuma = pow(perceivedLuma(c * c), 1.0 / 6.0);
    outDilated = vec4(mv, viewDepth(nearest), lockLuma);
    // 透明物前后的差（ASR autogen：先 tonemap，取分量最大）+ 速度图里写的反应度
    vec3 delta = abs(tonemap(texelFetch(tScene, p, 0).rgb) - tonemap(texelFetch(tSnap, p, 0).rgb));
    float autoR = clamp((max(delta.r, max(delta.g, delta.b)) - 0.01) * 4.0, 0.0, 0.9);
    float own = texelFetch(tVel, p, 0).b;
    outReactive = vec4(max(autoR, own), 0.0, 0.0, 1.0);
}
"""

        // DepthClip：露出检测、准备好的输入色（YCoCg）、反应遮罩（扩张）与运动发散
        const val CLIP_FS = "#version 300 es\n" + COMMON + """
uniform sampler2D tDilated;
uniform sampler2D tPrevDilated;
uniform sampler2D tReactive;
uniform sampler2D tColor;
uniform mat4 uInvVP;
uniform mat4 uPrevVP;
uniform float uSep;
uniform float uDepthPower;
layout(location = 0) out vec4 outPrepared;
layout(location = 1) out vec4 outMasks;
float prevDepth(ivec2 q) { return texelFetch(tPrevDilated, clampPx(q, ivec2(uRender)), 0).b; }
// 这一帧这个点在上一帧相机里的深度，和上一帧那里（周围 4 个像素里最远的）比：明显更远 = 上一帧被挡着。
// 取最远的那个而不是双线性插值，免得物体边上一两个像素因为抖动进出“扩张”被误判成刚露出来（那样边缘永远不累积）
float depthClip(vec2 uvPrev, float curPrevDepth) {
    vec2 px = uvPrev * uRender - 0.5;
    ivec2 base = ivec2(floor(px));
    float diff = 1e9;
    bool hit = false;
    for (int i = 0; i < 4; i++) {
        ivec2 q = base + ivec2(i & 1, i >> 1);
        if (!onScreen(q, ivec2(uRender))) continue;
        diff = min(diff, curPrevDepth - prevDepth(q));
        hit = true;
    }
    if (!hit || diff <= 0.0) return 0.0;
    return sat(1.0 - pow(sat(uSep / diff), uDepthPower));
}
float evaluateSurface(ivec2 p) {
    float d0 = prevDepth(p + ivec2(0, -1)), d1 = prevDepth(p), d2 = prevDepth(p + ivec2(0, 1));
    return 1.0 - float(((d0 - d1) > (d1 * 0.01)) && ((d1 - d2) > (d2 * 0.01)));
}
vec2 dmv(ivec2 q) { return texelFetch(tDilated, clampPx(q, ivec2(uRender)), 0).rg; }
float motionDivergence(ivec2 p) {
    float minConv = 1.0;
    vec2 nucleus = dmv(p);
    float maxVel = length(nucleus);
    if (length(nucleus * uRender) > 1e-2) {
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            vec2 m = dmv(p + ivec2(x, y));
            float v = length(m);
            maxVel = max(v, maxVel);
            v = max(v, maxVel);
            minConv = min(minConv, dot(m / v, nucleus / v));
        }
    }
    return sat(1.0 - minConv) * sat(maxVel / 0.01);
}
float depthDivergence(ivec2 p) {
    float dMax = 0.0, dMin = uFar;
    bool farFound = false;
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        ivec2 q = p + ivec2(x, y);
        float d = onScreen(q, ivec2(uRender)) ? texelFetch(tDilated, q, 0).b : 0.0;
        if (d >= uFar * 0.9995) farFound = true;
        dMin = min(dMin, d);
        dMax = max(dMax, d);
    }
    return farFound || dMax <= 0.0 ? 0.0 : 1.0 - dMin / dMax;
}
float temporalMotionDivergence(ivec2 p, vec2 mv) {
    vec2 uv = (vec2(p) + 0.5) / uRender;
    vec2 prevMv = texture(tPrevDilated, clampUv(uv + mv, uRender)).rg;
    float pxDist = length(mv * uDisplay);
    return pxDist > 1.0 ? mix(0.0, 1.0 - sat(length(prevMv) / length(mv)), sat(pow(pxDist / 20.0, 3.0))) : 0.0;
}
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec2 uv = (vec2(p) + 0.5) / uRender;
    vec4 dil = texelFetch(tDilated, p, 0);
    vec2 mv = dil.rg * float(length(dil.rg * uDisplay) > 0.01);
    // 最近深度那一点（按这个像素的位置）换到上一帧相机
    float d = (dil.b - uNear) / (uFar - uNear);
    vec4 w = uInvVP * vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    w /= w.w;
    vec4 pc = uPrevVP * w;
    float curPrevDepth = viewDepth(pc.z / pc.w * 0.5 + 0.5);
    float clip = d > 0.9999 ? 0.0 : depthClip(uv + mv, curPrevDepth) * evaluateSurface(p);
    vec3 c = max(texelFetch(tColor, p, 0).rgb, vec3(0.0));
    outPrepared = vec4(rgbToYCoCg(c), clip);

    float divergence = max(sat(temporalMotionDivergence(p, mv) - depthDivergence(p)), motionDivergence(p));
    // PreProcessReactiveMasks（没有透明合成遮罩）
    float reactive = 0.0;
    float sum = 0.0;
    float rs[9];
    vec3 cs[9];
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        int k = (y + 1) * 3 + x + 1;
        ivec2 q = clampPx(p + ivec2(x, y), ivec2(uRender));
        rs[k] = texelFetch(tReactive, q, 0).r;
        sum += rs[k];
    }
    if (sum > 0.0) {
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            int k = (y + 1) * 3 + x + 1;
            cs[k] = texelFetch(tColor, clampPx(p + ivec2(x, y), ivec2(uRender)), 0).rgb;
        }
        vec3 ref = cs[4];
        for (int k = 0; k < 9; k++) {
            float maxLenSq = max(dot(ref, ref), dot(cs[k], cs[k]));
            float similarity = maxLenSq > 0.0 ? dot(ref, cs[k]) / maxLenSq : 1.0;
            float power = 1.0 + (6.0 - similarity * 6.0);
            reactive = max(reactive, pow(rs[k], power));
        }
    }
    outMasks = vec4(reactive, divergence, 0.0, 1.0);
}
"""

        // Accumulate（平衡档）：重投影历史、锁定、5 点 Lanczos 上采样、方差框矫正、累加
        const val ACCUM_FS = "#version 300 es\n" + COMMON + """
uniform sampler2D tMasks;
uniform sampler2D tPrepared;
uniform sampler2D tDilated;
uniform sampler2D tHistory;
uniform sampler2D tLock;
uniform sampler2D tLumaMip;
uniform float uFrameIndex;
uniform float uPhases;
uniform vec2 uMipSize;
layout(location = 0) out vec4 outHistory;
layout(location = 1) out vec4 outLock;
const float LANCZOS_SCALE = 1.0 / 5.0;
const float AVG_LANCZOS = 0.74 * LANCZOS_SCALE;

// Catmull-Rom 9 次双线性取样（带去振铃）
vec4 historySample(vec2 uv) {
    vec2 size = uDisplay;
    vec2 inv = 1.0 / size;
    vec2 samplePos = uv * size;
    vec2 t1 = floor(samplePos - 0.5) + 0.5;
    vec2 f = samplePos - t1;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 wa = w0, wb = w1 + w2, wc = w3;
    vec2 off12 = w2 / (w1 + w2);
    vec2 u0 = (t1 - 1.0) * inv, u1 = (t1 + 2.0) * inv, u2 = (t1 + off12) * inv;
    vec4 c00 = texture(tHistory, u0);
    vec4 c20 = texture(tHistory, vec2(u2.x, u0.y));
    vec4 c02 = texture(tHistory, vec2(u0.x, u2.y));
    vec4 c22 = texture(tHistory, u2);
    vec4 c = c00 * wa.x * wa.y + c20 * wb.x * wa.y + texture(tHistory, vec2(u1.x, u0.y)) * wc.x * wa.y
           + c02 * wa.x * wb.y + c22 * wb.x * wb.y + texture(tHistory, vec2(u1.x, u2.y)) * wc.x * wb.y
           + texture(tHistory, vec2(u0.x, u1.y)) * wa.x * wc.y + texture(tHistory, vec2(u2.x, u1.y)) * wb.x * wc.y
           + texture(tHistory, u1) * wc.x * wc.y;
    vec4 lo = min(min(c00, c20), min(c02, c22));
    vec4 hi = max(max(c00, c20), max(c02, c22));
    return clamp(c, lo, hi);
}

float lockLumaAt(ivec2 q) { return texelFetch(tDilated, clampPx(q, ivec2(uRender)), 0).a; }
// ComputeThinFeatureConfidence
bool thinFeature(ivec2 pos) {
    float nucleus = lockLumaAt(pos);
    float dMin = 65504.0, dMax = 0.0;
    int mask = 1 << 4;
    int idx = 0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            if (!(x == 0 && y == 0)) {
                float s = lockLumaAt(pos + ivec2(x, y));
                float difference = max(s, nucleus) / min(s, nucleus);
                if (difference > 0.0 && difference < 1.05) mask |= 1 << idx;
                else { dMin = min(dMin, s); dMax = max(dMax, s); }
            }
            idx++;
        }
    }
    if (!(nucleus > dMax || nucleus < dMin)) return false;
    const int m0 = (1 << 0) | (1 << 1) | (1 << 3) | (1 << 4);
    const int m1 = (1 << 1) | (1 << 2) | (1 << 4) | (1 << 5);
    const int m2 = (1 << 3) | (1 << 4) | (1 << 6) | (1 << 7);
    const int m3 = (1 << 4) | (1 << 5) | (1 << 7) | (1 << 8);
    if ((mask & m0) == m0 || (mask & m1) == m1 || (mask & m2) == m2 || (mask & m3) == m3) return false;
    return true;
}
// 锁定遍的散射写反过来：这个高分辨率像素对应哪个低分辨率像素（至多一个）
float newLockAt(ivec2 hr) {
    vec2 ds = uRender / uDisplay;
    vec2 lo = vec2(hr) * ds + uJitter - 0.5;
    ivec2 lr = ivec2(ceil(lo));
    if (any(greaterThanEqual(vec2(lr), lo + ds))) return 0.0;
    if (!onScreen(lr, ivec2(uRender))) return 0.0;
    return thinFeature(lr) ? 1.0 : 0.0;
}

float minDivMax(float a, float b) { float m = max(a, b); return m != 0.0 ? min(a, b) / m : 0.0; }
float lanczos2ApproxSq(float x2) {
    x2 = min(x2, 4.0);
    float a = (2.0 / 5.0) * x2 - 1.0;
    float b = (1.0 / 4.0) * x2 - 1.0;
    return ((25.0 / 16.0) * a * a - (25.0 / 16.0 - 1.0)) * (b * b);
}

void main() {
    ivec2 hr = ivec2(gl_FragCoord.xy);
    vec2 hrUv = (vec2(hr) + 0.5) / uDisplay;
    vec2 lrUv = clampUv(hrUv + uJitter / uRender, uRender);
    vec2 mv = texelFetch(tDilated, clampPx(ivec2(hrUv * uRender), ivec2(uRender)), 0).rg;
    float hrVel = length(mv * uDisplay);
    vec2 reprojUv = hrUv + mv;
    bool existing = reprojUv.x >= 0.0 && reprojUv.x <= 1.0 && reprojUv.y >= 0.0 && reprojUv.y <= 1.0;
    bool reset = uFrameIndex < 0.5;

    vec3 hist = vec3(0.0);
    vec2 lockSt = vec2(0.0);
    float tReactive = 0.0;
    bool inMotionLast = false;
    bool newLock = false;
    if (existing && !reset) {
        vec4 h = historySample(reprojUv);
        hist = rgbToYCoCg(clamp(h.rgb, 0.0, 65504.0));
        tReactive = sat(abs(h.w));
        inMotionLast = h.w < 0.0;
        newLock = newLockAt(hr) > 127.0 / 255.0;
        lockSt = texture(tLock, reprojUv).rg;
    }
    vec2 m = texture(tMasks, lrUv).rg;
    float dilatedReactive = m.x;
    float accumMask = m.y;
    float depthClip = sat(texture(tPrepared, lrUv).w);
    float thisReactive = max(dilatedReactive, tReactive);

    // UpdateLockStatus
    float shading = pow(exp(texture(tLumaMip, clampUv(hrUv, uMipSize)).r), 1.0 / 6.0);
    lockSt.y = lockSt.y == 0.0 ? shading : lockSt.y;
    float lumDiff = 1.0 - minDivMax(lockSt.y, shading);
    if (newLock) {
        lockSt.y = shading;
        lockSt.x = lockSt.x != 0.0 ? 2.0 : 1.0;
    } else if (lockSt.x <= 1.0) {
        lockSt.y = mix(lockSt.y, shading, 0.5);
    } else if (lumDiff > 0.1) {
        lockSt.x = 0.0;
    }
    thisReactive = max(thisReactive, sat((lumDiff - 0.1) * 10.0));
    lockSt.x *= (1.0 - thisReactive);
    lockSt.x *= sat(1.0 - accumMask);
    lockSt.x *= float(depthClip < 0.1);
    float lockContrib = sat(sat(sat(lockSt.x - 1.0) * 4.0) * sat(minDivMax(lockSt.y, shading)));

    bool isNew = !existing || reset;

    // ComputeUpsampledColorAndWeight（5 点 Lanczos）
    vec2 ds = uRender / uDisplay;
    vec2 srcOut = (vec2(hr) + 0.5) * ds;
    ivec2 srcIn = ivec2(floor(srcOut));
    vec2 baseOff = (vec2(srcIn) + 0.5 - uJitter) - srcOut;
    float kReactive = max(thisReactive, float(isNew));
    float kMax = min(1.99, 1.0 + (1.0 / ds.x - 1.0)) * (1.0 - kReactive);
    float kMin = max(1.0, (1.0 + kMax) * 0.3);
    float kFactor = max(0.0, max(0.25 * depthClip, kReactive));
    float kBias = mix(kMax, kMin, kFactor);
    float curveBias = mix(-2.0, -3.0, sat(hrVel / 50.0));
    vec4 cw = vec4(0.0);
    vec3 boxCenter = vec3(0.0), boxVec = vec3(0.0), aMin = vec3(0.0), aMax = vec3(0.0);
    float boxW = 0.0;
    ivec2 offs[5] = ivec2[5](ivec2(0, -1), ivec2(-1, 0), ivec2(0, 0), ivec2(1, 0), ivec2(0, 1));
    for (int k = 0; k < 5; k++) {
        vec3 s = texelFetch(tPrepared, clampPx(srcIn + offs[k], ivec2(uRender)), 0).rgb;
        vec2 o = baseOff + vec2(offs[k]);
        vec2 ob = o * kBias;
        float wl = lanczos2ApproxSq(dot(ob, ob));
        cw += vec4(s * wl, wl);
        float wb = exp(curveBias * dot(o, o));
        if (k == 0) { aMin = s; aMax = s; boxCenter = s * wb; boxVec = s * s * wb; boxW = wb; }
        else { aMin = min(aMin, s); aMax = max(aMax, s); boxCenter += s * wb; boxVec += s * s * wb; boxW += wb; }
    }
    boxW = abs(boxW) > EPS ? boxW : 1.0;
    boxCenter /= boxW;
    boxVec /= boxW;
    boxVec = sqrt(abs(boxVec - boxCenter * boxCenter));
    cw.w *= float(cw.w > EPS);
    if (cw.w > EPS) {
        cw.xyz = clamp(cw.xyz / cw.w, aMin, aMax);
        cw.w *= LANCZOS_SCALE;
    }

    // FinalizeLockStatus
    vec2 nextUv = hrUv - mv;
    if (nextUv.x < 0.0 || nextUv.x > 1.0 || nextUv.y < 0.0 || nextUv.y > 1.0) lockSt.x = 0.0;
    else lockSt.x = max(0.0, lockSt.x - cw.w / (uPhases * AVG_LANCZOS));

    // ComputeBaseAccumulationWeight
    float base = float(existing) * (1.0 - thisReactive) * (1.0 - depthClip);
    base = min(base, mix(base, cw.w * 10.0, max(float(inMotionLast), sat(hrVel * 10.0))));
    base = min(base, mix(base, cw.w, sat(hrVel / 20.0)));
    vec3 accum = vec3(base);

    vec3 outColor;
    if (isNew) {
        outColor = yCoCgToRgb(cw.xyz);
    } else {
        // RectifyHistory
        float scaleInfluence = min(20.0, pow(1.0 / abs(ds.x * ds.y), 3.0));
        float boxT = max(depthClip, max(accumMask, sat(hrVel / 20.0)));
        float boxScale = mix(scaleInfluence, 1.0, boxT);
        vec3 bMin = max(aMin, boxCenter - boxVec * boxScale);
        vec3 bMax = min(aMax, boxCenter + boxVec * boxScale);
        if (any(greaterThan(bMin, hist)) || any(greaterThan(hist, bMax))) {
            vec3 clamped = clamp(hist, bMin, bMax);
            float contrib = lockContrib * (1.0 - pow(dilatedReactive, 0.5));
            hist = mix(clamped, hist, sat(contrib));
            accum = mix(min(accum, vec3(0.1)), accum, sat(contrib));
        }
        // Accumulate
        accum = max(vec3(EPS), accum + cw.w);
        hist = mix(hist, cw.xyz, cw.w / accum);
        outColor = yCoCgToRgb(hist);
    }

    // ComputeTemporalReactiveFactor
    float nf = min(0.99, thisReactive);
    nf = max(nf, mix(nf, 0.4, sat(hrVel)));
    nf = max(nf * nf, max(depthClip * 0.1, dilatedReactive));
    nf = isNew ? 1.0 : nf;
    if (sat(hrVel * 10.0) >= 1.0) nf = -max(EPS, nf);

    outHistory = vec4(outColor, nf);
    outLock = vec4(lockSt, 0.0, 1.0);
}
"""

        // RCAS（FSR1，带 FSR_RCAS_DENOISE）；颗粒在锐化之后加（ASR 建议），跟原来后期里一样的公式
        const val RCAS_FS = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;
uniform sampler2D tColor;
uniform vec2 uDisplay;
uniform float uSharp;
uniform float uGrain;
uniform float uTime;
in vec2 vUv;
out vec4 fragColor;
vec3 at(ivec2 p) { return texelFetch(tColor, clamp(p, ivec2(0), ivec2(uDisplay) - 1), 0).rgb; }
float gHash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
vec3 toLin(vec3 c) { return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, vec3(lessThanEqual(c, vec3(0.04045)))); }
vec3 toSrgb(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(pow(c, vec3(0.41666)) * 1.055 - 0.055, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec3 b = at(p + ivec2(0, 1)), d = at(p + ivec2(-1, 0)), e = at(p), f = at(p + ivec2(1, 0)), h = at(p + ivec2(0, -1));
    float bL = b.b * 0.5 + (b.r * 0.5 + b.g);
    float dL = d.b * 0.5 + (d.r * 0.5 + d.g);
    float eL = e.b * 0.5 + (e.r * 0.5 + e.g);
    float fL = f.b * 0.5 + (f.r * 0.5 + f.g);
    float hL = h.b * 0.5 + (h.r * 0.5 + h.g);
    float nz = 0.25 * bL + 0.25 * dL + 0.25 * fL + 0.25 * hL - eL;
    float range = max(max(max(bL, dL), max(eL, fL)), hL) - min(min(min(bL, dL), min(eL, fL)), hL);
    nz = clamp(abs(nz) / max(range, 1e-5), 0.0, 1.0);
    nz = -0.5 * nz + 1.0;
    vec3 mn4 = min(min(b, d), min(f, h));
    vec3 mx4 = max(max(b, d), max(f, h));
    vec3 hitMin = min(mn4, e) / max(4.0 * mx4, vec3(1e-5));
    vec3 hitMax = (1.0 - max(mx4, e)) / min(4.0 * mn4 - 4.0, vec3(-1e-5));
    vec3 lobeRGB = max(-hitMin, hitMax);
    float lobe = max(-(0.25 - 1.0 / 16.0), min(max(lobeRGB.r, max(lobeRGB.g, lobeRGB.b)), 0.0)) * uSharp;
    lobe *= nz;
    vec3 c = (lobe * (b + d + h + f) + e) / (4.0 * lobe + 1.0);
    if (uGrain > 0.0) {
        vec3 lin = toLin(clamp(c, 0.0, 1.0));
        float grain = gHash(vUv * vec2(1733.0, 977.0) + fract(uTime * 7.31)) - 0.5;
        lin += grain * uGrain * (0.25 + dot(lin, vec3(0.3333)));
        c = toSrgb(max(lin, 0.0));
    }
    fragColor = vec4(c, 1.0);
}
"""

        // 速度：会动的东西（车、门、风扇、旗、跑马灯）再画一遍，按场景深度只留最前面的那层
        const val VEL_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uViewProj;
uniform mat4 uCurVP;
uniform mat4 uPrevVP;
uniform mat4 uModel;
uniform mat4 uPrevModel;
out vec4 vCur;
out vec4 vPrev;
out vec3 vWorld;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0);
    vWorld = w.xyz;
    vCur = uCurVP * w;
    vPrev = uPrevVP * (uPrevModel * vec4(aPos, 1.0));
    gl_Position = uViewProj * w;
}
"""

        const val VEL_FS = """#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D tDepth;
uniform vec2 uRender;
uniform float uReactive;
uniform float uClip;
in vec4 vCur;
in vec4 vPrev;
in vec3 vWorld;
out vec4 fragColor;
void main() {
    if (uClip > 0.0 && (abs(vWorld.x) > uClip || abs(vWorld.z) > uClip)) discard;
    float scene = texelFetch(tDepth, ivec2(gl_FragCoord.xy), 0).x;
    if (gl_FragCoord.z > scene + 2e-4) discard;
    vec2 mv = (vPrev.xy / vPrev.w - vCur.xy / vCur.w) * 0.5;
    fragColor = vec4(mv, uReactive, 1.0);
}
"""
    }
}
