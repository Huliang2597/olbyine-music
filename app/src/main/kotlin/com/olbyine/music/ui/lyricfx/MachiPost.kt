// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的后期（engine/fx/post.ts、postPasses.ts、bloomPass.ts、lensPass.ts）：深度描边、泛光、横向光芒、
// 景深（含移轴）、色差、暗角、颗粒、夜空的星星。
// 与上游的差别：场景着色器自己就做了色调映射（输出 sRGB），这里先按 neutral 色调映射的峰值压缩反推回线性 HDR，
// 加完泛光、光芒、离焦之后再压回去；大气（雾、云、闪电）仍在各个着色器里做，不在后期。
// 中间缓冲优先用半精度浮点（设备支持渲染到 RGBA16F 时），不支持时用 8 位并按 x/(1+x) 打包。
package com.olbyine.music.ui.lyricfx

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 一帧的后期参数（createMachiRuntime 里交给 post.render 的那些）。 */
internal class MachiPostFrame {
    /** 深度范围（far - near）与一个像素对应的世界尺寸（描边阈值用）。 */
    var depthRange = 199.9f
    var pixelWorld = .01f
    var bloom = .5f
    var streaks = .55f
    var stars = 0f
    var time = 0f
    // 镜头
    var focus = 60f
    var focusBand = 3f
    var focusFalloff = 7f
    var coc = 0f
    var tilt = 0f
    var aberration = .014f
    var vignette = .55f
    var grain = .032f
    var outline = true
}

private const val POST_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }
"""

private const val POST_COMMON = """
precision highp float;
in vec2 vUv;
out vec4 fragColor;
vec3 toLin(vec3 c) { return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, vec3(lessThanEqual(c, vec3(0.04045)))); }
vec3 toSrgb(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(pow(c, vec3(0.41666)) * 1.055 - 0.055, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}
// neutral 色调映射的峰值压缩反过来：0.76 以上的峰值还原成 HDR（最多到 12 左右）。
vec3 unTone(vec3 c) {
    float p = max(c.r, max(c.g, c.b));
    if (p <= 0.76) return c;
    float np = min(p, 0.995);
    float hp = 0.0576 / (1.0 - np) - 0.24 + 0.76;
    return c * (hp / p);
}
// 场景已经减过暗部偏移，这里只做峰值压缩与去饱和，不再减一次。
vec3 neutralTone(vec3 color) {
    float peak = max(color.r, max(color.g, color.b));
    if (peak < 0.76) return color;
    float d = 0.24;
    float newPeak = 1.0 - d * d / (peak + d - 0.76);
    color *= newPeak / peak;
    float g = 1.0 - 1.0 / (0.15 * (peak - newPeak) + 1.0);
    return mix(color, vec3(newPeak), g);
}
#ifdef MACHI_PACK
vec3 pack(vec3 c) { c = max(c, 0.0); return sqrt(c / (1.0 + c)); }
vec3 unpack(vec3 e) { e = min(e * e, vec3(0.996)); return e / (1.0 - e); }
#else
vec3 pack(vec3 c) { return max(c, 0.0); }
vec3 unpack(vec3 e) { return e; }
#endif
"""

private const val GLOW_GLSL = """
uniform sampler2D tScene;
uniform sampler2D tBloom0;
uniform sampler2D tBloom1;
uniform sampler2D tBloom2;
uniform sampler2D tStreak;
uniform float uBloom;
uniform float uStreak;
vec3 hdr(vec2 uv) { return unTone(toLin(texture(tScene, uv).rgb)); }
vec3 bloomAt(vec2 uv) {
    return (unpack(texture(tBloom0, uv).rgb) * 0.53 + unpack(texture(tBloom1, uv).rgb) * 0.58 + unpack(texture(tBloom2, uv).rgb) * 0.62) * uBloom;
}
vec3 bloomed(vec2 uv) { return hdr(uv) + bloomAt(uv); }
vec3 glowed(vec2 uv) { return bloomed(uv) + unpack(texture(tStreak, uv).rgb) * vec3(0.62, 0.74, 1.0) * uStreak; }
"""

private const val COC_GLSL = """
uniform float uDepthRange;
uniform float uFocus;
uniform float uFocusBand;
uniform float uFocusFalloff;
uniform float uCocRadius;
uniform float uTiltRadius;
uniform float uCocNorm;
float machiCoc(float depth01, vec2 uv) {
    float offset = depth01 * uDepthRange - uFocus;
    float coc = smoothstep(uFocusBand, uFocusBand + uFocusFalloff, abs(offset)) * uCocRadius * (offset < 0.0 ? -1.0 : 1.0);
    float tilt = smoothstep(0.2, 0.55, abs(uv.y - 0.5)) * uTiltRadius;
    return abs(coc) >= tilt ? coc : tilt;
}
float encCoc(float c) { return clamp(0.5 + 0.5 * c / uCocNorm, 0.0, 1.0); }
float decCoc(float a) { return (a * 2.0 - 1.0) * uCocNorm; }
"""

/** 亮部：四个点取平均，亮度过阈值的留下（bloomPass 的 high pass，带 MACHI_SPREAD）。 */
private const val BRIGHT_FS = POST_COMMON + """
uniform sampler2D tScene;
uniform vec2 uSpread;
uniform float uThreshold;
uniform float uWidth;
vec3 bright(vec2 uv) {
    vec3 c = unTone(toLin(texture(tScene, uv).rgb));
    return c * smoothstep(uThreshold, uThreshold + uWidth, dot(c, vec3(0.2126, 0.7152, 0.0722)));
}
void main() {
    vec3 c = (bright(vUv - uSpread) + bright(vUv + vec2(uSpread.x, -uSpread.y)) + bright(vUv + vec2(-uSpread.x, uSpread.y)) + bright(vUv + uSpread)) * 0.25;
    fragColor = vec4(pack(c), 1.0);
}
"""

/** 可分离高斯（成对取样）。 */
private const val BLUR_FS = POST_COMMON + """
uniform sampler2D tSource;
uniform vec2 uStep;
uniform float uCenter;
uniform float uOffsets[12];
uniform float uWeights[12];
uniform int uTaps;
void main() {
    vec3 sum = unpack(texture(tSource, vUv).rgb) * uCenter;
    for (int i = 0; i < 12; i++) {
        if (i >= uTaps) break;
        vec2 o = uStep * uOffsets[i];
        sum += (unpack(texture(tSource, vUv + o).rgb) + unpack(texture(tSource, vUv - o).rgb)) * uWeights[i];
    }
    fragColor = vec4(pack(sum), 1.0);
}
"""

/** 光芒：泛光后的亮点（阈值更高）。 */
private const val STREAK_BRIGHT_FS = POST_COMMON + GLOW_GLSL + """
uniform vec2 uTexel;
uniform float uThreshold;
void main() {
    vec3 c = bloomed(vUv + uTexel * vec2(-1.0, -1.0)) + bloomed(vUv + uTexel * vec2(1.0, -1.0))
        + bloomed(vUv + uTexel * vec2(-1.0, 1.0)) + bloomed(vUv + uTexel * vec2(1.0, 1.0));
    c *= 0.25;
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    fragColor = vec4(pack(c * smoothstep(uThreshold, uThreshold + 0.5, l)), 1.0);
}
"""

private const val STREAK_BLUR_FS = POST_COMMON + """
uniform sampler2D tSource;
uniform vec2 uStep;
void main() {
    vec3 sum = unpack(texture(tSource, vUv).rgb) * 0.2;
    float w[4];
    w[0] = 0.17; w[1] = 0.13; w[2] = 0.08; w[3] = 0.04;
    for (int i = 0; i < 4; i++) {
        vec2 o = uStep * float(i + 1);
        sum += (unpack(texture(tSource, vUv + o).rgb) + unpack(texture(tSource, vUv - o).rgb)) * w[i];
    }
    fragColor = vec4(pack(sum), 1.0);
}
"""

private const val PREFILTER_FS = POST_COMMON + GLOW_GLSL + COC_GLSL + """
uniform sampler2D tDepth;
uniform vec2 uSourceTexel;
float widest(float a, float b) { return abs(a) >= abs(b) ? a : b; }
void main() {
    vec2 o = uSourceTexel * 0.5;
    vec2 p0 = vUv + vec2(-o.x, -o.y);
    vec2 p1 = vUv + vec2(o.x, -o.y);
    vec2 p2 = vUv + vec2(-o.x, o.y);
    vec2 p3 = vUv + vec2(o.x, o.y);
    vec3 color = (glowed(p0) + glowed(p1) + glowed(p2) + glowed(p3)) * 0.25;
    float coc = widest(widest(machiCoc(texture(tDepth, p0).x, p0), machiCoc(texture(tDepth, p1).x, p1)),
        widest(machiCoc(texture(tDepth, p2).x, p2), machiCoc(texture(tDepth, p3).x, p3)));
    fragColor = vec4(pack(color), encCoc(coc));
}
"""

private const val DOWNSAMPLE_FS = POST_COMMON + """
uniform sampler2D tSource;
uniform vec2 uSourceTexel;
float widestA(float a, float b) { return abs(a - 0.5) >= abs(b - 0.5) ? a : b; }
void main() {
    vec2 o = uSourceTexel * 0.5;
    vec4 s0 = texture(tSource, vUv + vec2(-o.x, -o.y));
    vec4 s1 = texture(tSource, vUv + vec2(o.x, -o.y));
    vec4 s2 = texture(tSource, vUv + vec2(-o.x, o.y));
    vec4 s3 = texture(tSource, vUv + vec2(o.x, o.y));
    vec3 c = (unpack(s0.rgb) + unpack(s1.rgb) + unpack(s2.rgb) + unpack(s3.rgb)) * 0.25;
    fragColor = vec4(pack(c), widestA(widestA(s0.a, s1.a), widestA(s2.a, s3.a)));
}
"""

private const val GATHER_FS = POST_COMMON + """
uniform sampler2D tSource;
uniform vec2 uTexel;
uniform float uMaxCoc;
uniform float uLevelScale;
uniform float uTaps;
uniform float uCocNorm;
const mat2 GOLDEN_TURN = mat2(-0.73736888, 0.67549029, -0.67549029, -0.73736888);
const float MARGIN = 1.2;
float decCoc(float a) { return (a * 2.0 - 1.0) * uCocNorm; }
void main() {
    vec4 center = texture(tSource, vUv);
    vec3 centerRgb = unpack(center.rgb);
    float centerCoc = decCoc(center.a) / uLevelScale;
    vec4 far = vec4(0.0);
    vec4 near = vec4(0.0);
    vec2 direction = vec2(1.0, 0.0);
    for (int i = 0; i < 48; i++) {
        if (float(i) >= uTaps) break;
        float radius = sqrt((float(i) + 0.5) / uTaps) * uMaxCoc;
        vec4 tap = texture(tSource, vUv + direction * radius * uTexel);
        direction = GOLDEN_TURN * direction;
        vec3 rgb = unpack(tap.rgb);
        float tapCoc = decCoc(tap.a) / uLevelScale;
        float farCoc = max(min(centerCoc, tapCoc), 0.0);
        float farWeight = clamp((farCoc - radius + MARGIN) / MARGIN, 0.0, 1.0);
        float nearWeight = clamp((-tapCoc - radius + MARGIN) / MARGIN, 0.0, 1.0) * step(1.0, -tapCoc);
        far += vec4(rgb, 1.0) * farWeight;
        near += vec4(rgb, 1.0) * nearWeight;
    }
    vec3 farColor = far.a > 0.0 ? far.rgb / far.a : centerRgb;
    vec3 nearColor = near.a > 0.0 ? near.rgb / near.a : centerRgb;
    float nearAlpha = clamp(near.a * 3.14159 / uTaps, 0.0, 1.0);
    fragColor = vec4(pack(mix(farColor, nearColor, nearAlpha)), nearAlpha);
}
"""

private const val TENT_FS = POST_COMMON + """
uniform sampler2D tSource;
uniform vec2 uTexel;
void main() {
    vec2 o = uTexel * 0.5;
    vec4 a = texture(tSource, vUv + vec2(-o.x, -o.y));
    vec4 b = texture(tSource, vUv + vec2(o.x, -o.y));
    vec4 c = texture(tSource, vUv + vec2(-o.x, o.y));
    vec4 d = texture(tSource, vUv + vec2(o.x, o.y));
    fragColor = vec4(pack((unpack(a.rgb) + unpack(b.rgb) + unpack(c.rgb) + unpack(d.rgb)) * 0.25), (a.a + b.a + c.a + d.a) * 0.25);
}
"""

/** 最后一遍：描边（深度的拉普拉斯）、离焦混合、星星、色差、暗角、颗粒，再压回 sRGB。 */
private const val LENS_FS = POST_COMMON + GLOW_GLSL + COC_GLSL + """
uniform sampler2D tDepth;
uniform sampler2D tBokeh;
uniform vec2 uTexel;
uniform float uThresholdInk;
uniform float uInkStrength;
uniform vec3 uInk;
uniform float uDofMix;
uniform vec2 uBlend;
uniform float uAberration;
uniform float uVignette;
uniform float uGrain;
uniform float uStars;
uniform float uTime;
uniform float uAspect;
float gHash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
float depthAt(vec2 uv) { return texture(tDepth, uv).x * uDepthRange; }
void main() {
    vec2 centered = vUv - 0.5;
    float edge = dot(centered, centered);
    vec2 shift = centered * edge * uAberration;
    vec3 sharp = vec3(glowed(vUv + shift).r, glowed(vUv).g, glowed(vUv - shift).b);
    float raw = texture(tDepth, vUv).x;
    bool sky = raw > 0.9999;
    if (uInkStrength > 0.0 && !sky) {
        float d = raw * uDepthRange;
        vec2 s = uTexel;
        float l = depthAt(vUv - vec2(s.x, 0.0));
        float r = depthAt(vUv + vec2(s.x, 0.0));
        float u = depthAt(vUv + vec2(0.0, s.y));
        float b = depthAt(vUv - vec2(0.0, s.y));
        float lu = depthAt(vUv + vec2(-s.x, s.y));
        float rb = depthAt(vUv + vec2(s.x, -s.y));
        float ru = depthAt(vUv + s);
        float lb = depthAt(vUv - s);
        float laplace = abs(l + r - 2.0 * d) + abs(u + b - 2.0 * d) + 0.5 * (abs(lu + rb - 2.0 * d) + abs(ru + lb - 2.0 * d));
        float line = smoothstep(uThresholdInk, uThresholdInk * 2.6, laplace);
        sharp = mix(sharp, uInk, line * uInkStrength);
    }
    vec3 color = sharp;
    if (uDofMix > 0.0) {
        vec4 bokeh = texture(tBokeh, vUv);
        float own = smoothstep(uBlend.x, uBlend.y, abs(machiCoc(raw, vUv)));
        float amount = (own + bokeh.a - own * bokeh.a) * uDofMix;
        color = mix(sharp, unpack(bokeh.rgb), clamp(amount, 0.0, 1.0));
    }
    if (uStars > 0.001 && sky) {
        vec2 sp = vec2(vUv.x * uAspect, vUv.y) * 140.0;
        vec2 cell = floor(sp);
        float starSeed = gHash(cell);
        vec2 starAt = vec2(gHash(cell + 3.7), gHash(cell + 9.1)) * 0.6 + 0.2;
        float star = step(0.984, starSeed) * smoothstep(0.24, 0.0, length(fract(sp) - starAt))
            * (0.55 + 0.45 * sin(uTime * (0.8 + starSeed * 3.0) + starSeed * 60.0));
        color += vec3(0.85, 0.9, 1.0) * star * uStars * 1.3 * smoothstep(0.1, 0.55, vUv.y);
    }
    vec2 v = centered * vec2(uAspect, 1.0);
    float vignette = smoothstep(1.15, 0.35, length(v) * 1.15);
    color *= mix(1.0, vignette, uVignette);
    float grain = gHash(vUv * vec2(1733.0, 977.0) + fract(uTime * 7.31)) - 0.5;
    color += grain * uGrain * (0.25 + dot(color, vec3(0.3333)));
    fragColor = vec4(toSrgb(neutralTone(max(color, 0.0))), 1.0);
}
"""

private class PostTarget(val w: Int, val h: Int, half: Boolean) {
    val tex = GlKit.gen(gx::glGenTextures)
    val fbo = GlKit.gen(gx::glGenFramebuffers)

    init {
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        if (half) gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
        else gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        postTexParams(GLES30.GL_LINEAR)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
    }

    fun complete(): Boolean {
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        return gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
    }

    fun release() {
        gx.glDeleteTextures(1, intArrayOf(tex), 0)
        gx.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
    }
}

private fun postTexParams(filter: Int) {
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
}

private class PostProg(vs: String, fs: String) {
    val id = gx.program(vs, fs)
    private val locs = HashMap<String, Int>()
    fun loc(n: String) = locs.getOrPut(n) { gx.glGetUniformLocation(id, n) }
    fun use() = gx.glUseProgram(id)
    fun f1(n: String, v: Float) = gx.glUniform1f(loc(n), v)
    fun f2(n: String, a: Float, b: Float) = gx.glUniform2f(loc(n), a, b)
    fun f3(n: String, a: Float, b: Float, c: Float) = gx.glUniform3f(loc(n), a, b, c)
    fun i1(n: String, v: Int) = gx.glUniform1i(loc(n), v)
    fun f1v(n: String, v: FloatArray) = gx.glUniform1fv(loc(n), v.size, v, 0)
}

/** 成对取样的高斯（bloomPass.ts 的 blurTaps）。 */
private class BlurTaps(kernelRadius: Int) {
    val center: Float
    val offsets = FloatArray(12)
    val weights = FloatArray(12)
    val count: Int

    init {
        val sigma = kernelRadius / 3f
        val w = FloatArray(kernelRadius) { i -> .39894f * exp(-.5f * i * i / (sigma * sigma)) / sigma }
        center = w[0]
        var n = 0
        var i = 1
        while (i < kernelRadius && n < 12) {
            val a = w[i]
            val b = if (i + 1 < kernelRadius) w[i + 1] else 0f
            offsets[n] = i + b / (a + b)
            weights[n] = a + b
            n++
            i += 2
        }
        count = n
    }
}

private const val BLOOM_SCALE = 4
private const val BLOOM_MIPS = 3
private const val DOF_LEVELS = 5
private const val LEVEL_MAX_COC = 8f
private const val MAX_TAPS = 48
private val BLOOM_KERNELS = intArrayOf(6, 10, 14)

/**
 * 场景画进多重采样缓冲以后，由这里解析成颜色 + 深度两张贴图，跑完后期画到当前绑定的窗口面上。
 * 只在 GL 线程上用。
 */
internal class MachiPost(private val width: Int, private val height: Int) {
    private val half: Boolean
    private val pack: Boolean
    private val resolveFbo = GlKit.gen(gx::glGenFramebuffers)
    private val sceneTex = GlKit.gen(gx::glGenTextures)
    private val depthTex = GlKit.gen(gx::glGenTextures)
    /** 解析出来的场景色和深度（超分要读）。 */
    val sceneTexture get() = sceneTex
    val depthTexture get() = depthTex
    private val quad: Int
    private val vao: Int

    private val bright: PostTarget
    private val bloomH: List<PostTarget>
    private val bloomV: List<PostTarget>
    private val streakA: PostTarget
    private val streakB: PostTarget
    private var streakOut = 0
    private val chain: List<PostTarget>
    private val gathered = HashMap<Int, Pair<PostTarget, PostTarget>>()
    private val black: Int

    private val pBright: PostProg
    private val pBlur: PostProg
    private val pStreakBright: PostProg
    private val pStreakBlur: PostProg
    private val pPrefilter: PostProg
    private val pDown: PostProg
    private val pGather: PostProg
    private val pTent: PostProg
    private val pLens: PostProg
    private val taps = BLOOM_KERNELS.map { BlurTaps(max(2, (it * 2f / BLOOM_SCALE).roundToInt())) }

    init {
        val ext = gx.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        var useHalf = ext.contains("GL_EXT_color_buffer_half_float") || ext.contains("GL_EXT_color_buffer_float")
        // 解析目标：颜色 RGBA8（场景本来就是 sRGB），深度 24 位（和多重采样缓冲同格式才能 blit）。
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTex)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        postTexParams(GLES30.GL_LINEAR)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, width, height, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        postTexParams(GLES30.GL_NEAREST)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, resolveFbo)
        gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneTex, 0)
        gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, depthTex, 0)
        check(gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "machi post: resolve target incomplete" }

        fun sized(div: Int) = max(1, (width.toFloat() / div).roundToInt()) to max(1, (height.toFloat() / div).roundToInt())
        // 半精度不一定真能渲染：先建一张试试，不完整就退回 8 位。
        if (useHalf) {
            val probe = PostTarget(4, 4, true)
            if (!probe.complete()) useHalf = false
            probe.release()
        }
        half = useHalf
        pack = !useHalf
        var (bw, bh) = sized(BLOOM_SCALE)
        bright = PostTarget(bw, bh, half)
        val hs = ArrayList<PostTarget>(); val vs = ArrayList<PostTarget>()
        repeat(BLOOM_MIPS) {
            hs += PostTarget(bw, bh, half); vs += PostTarget(bw, bh, half)
            bw = max(1, (bw / 2f).roundToInt()); bh = max(1, (bh / 2f).roundToInt())
        }
        bloomH = hs; bloomV = vs
        val (sw, sh) = sized(4)
        streakA = PostTarget(sw, sh, half); streakB = PostTarget(sw, sh, half)
        chain = (0 until DOF_LEVELS).map { val (w, h) = sized(1 shl (it + 1)); PostTarget(w, h, half) }
        black = GlKit.gen(gx::glGenTextures)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, black)
        val px = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).apply { put(ByteArray(4)); flip() }
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
        postTexParams(GLES30.GL_NEAREST)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        fun fs(src: String) = if (pack) src.replaceFirst("precision highp float;", "precision highp float;\n#define MACHI_PACK 1") else src
        val vsSrc = POST_VS
        pBright = PostProg(vsSrc, "#version 300 es\n" + fs(BRIGHT_FS))
        pBlur = PostProg(vsSrc, "#version 300 es\n" + fs(BLUR_FS))
        pStreakBright = PostProg(vsSrc, "#version 300 es\n" + fs(STREAK_BRIGHT_FS))
        pStreakBlur = PostProg(vsSrc, "#version 300 es\n" + fs(STREAK_BLUR_FS))
        pPrefilter = PostProg(vsSrc, "#version 300 es\n" + fs(PREFILTER_FS))
        pDown = PostProg(vsSrc, "#version 300 es\n" + fs(DOWNSAMPLE_FS))
        pGather = PostProg(vsSrc, "#version 300 es\n" + fs(GATHER_FS))
        pTent = PostProg(vsSrc, "#version 300 es\n" + fs(TENT_FS))
        pLens = PostProg(vsSrc, "#version 300 es\n" + fs(LENS_FS))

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
    }

    private fun bind(unit: Int, tex: Int) {
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
    }

    private var finalTarget = 0

    private fun drawTo(t: PostTarget?, outW: Int = width, outH: Int = height) {
        if (t == null) {
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, finalTarget)
            gx.glViewport(0, 0, outW, outH)
        } else {
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, t.fbo)
            gx.glViewport(0, 0, t.w, t.h)
        }
        gx.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun glowInputs(p: PostProg, f: MachiPostFrame, bloomOn: Boolean, streakOn: Boolean) {
        bind(0, sceneTex); p.i1("tScene", 0)
        bind(1, if (bloomOn) bloomH[0].tex else black); p.i1("tBloom0", 1)
        bind(2, if (bloomOn) bloomH[1].tex else black); p.i1("tBloom1", 2)
        bind(3, if (bloomOn) bloomH[2].tex else black); p.i1("tBloom2", 3)
        bind(4, if (streakOn) streakOut else black); p.i1("tStreak", 4)
        p.f1("uBloom", if (bloomOn) f.bloom else 0f)
        p.f1("uStreak", if (streakOn) f.streaks else 0f)
    }

    private fun cocInputs(p: PostProg, f: MachiPostFrame, cocPx: Float, tiltPx: Float, norm: Float) {
        p.f1("uDepthRange", f.depthRange)
        p.f1("uFocus", f.focus)
        p.f1("uFocusBand", f.focusBand)
        p.f1("uFocusFalloff", f.focusFalloff)
        p.f1("uCocRadius", cocPx)
        p.f1("uTiltRadius", tiltPx)
        p.f1("uCocNorm", norm)
    }

    /** 把多重采样的场景（色和深度）解析到 [sceneTexture] / [depthTexture]。 */
    fun resolve(msFbo: Int) {
        gx.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msFbo)
        gx.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, resolveFbo)
        gx.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT, GLES30.GL_NEAREST)
    }

    /**
     * 跑后期，最后一遍画到 [target]（0 = 窗口面）。[resolved]：已经调过 [resolve]。
     * [grain]：false 时最后一遍不加颗粒（超分时颗粒在锐化之后加）。
     */
    fun render(msFbo: Int, f: MachiPostFrame, target: Int = 0, resolved: Boolean = false, grain: Boolean = true, outW: Int = width, outH: Int = height) {
        if (!resolved) resolve(msFbo)
        finalTarget = target
        gx.glDisable(GLES30.GL_DEPTH_TEST)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glDisable(GLES30.GL_CULL_FACE)
        gx.glDepthMask(false)
        gx.glBindVertexArray(vao)

        val bloomOn = f.bloom > .005f
        val streakOn = f.streaks > .005f
        // 泛光：亮部 → 三级各自横竖模糊（每级从上一级的结果缩下来）
        if (bloomOn) {
            pBright.use()
            bind(0, sceneTex); pBright.i1("tScene", 0)
            pBright.f2("uSpread", BLOOM_SCALE / 4f / width, BLOOM_SCALE / 4f / height)
            pBright.f1("uThreshold", .86f)
            pBright.f1("uWidth", .01f)
            drawTo(bright)
            pBlur.use()
            pBlur.i1("tSource", 0)
            var src = bright
            for (i in 0 until BLOOM_MIPS) {
                val t = taps[i]
                pBlur.f1("uCenter", t.center); pBlur.f1v("uOffsets", t.offsets); pBlur.f1v("uWeights", t.weights); pBlur.i1("uTaps", t.count)
                bind(0, src.tex)
                pBlur.f2("uStep", 1f / bloomV[i].w, 0f)
                drawTo(bloomV[i])
                bind(0, bloomV[i].tex)
                pBlur.f2("uStep", 0f, 1f / bloomH[i].h)
                drawTo(bloomH[i])
                src = bloomH[i]
            }
        }
        // 光芒：泛光后的亮点横向拉三遍
        if (streakOn) {
            pStreakBright.use()
            glowInputs(pStreakBright, f, bloomOn, false)
            pStreakBright.f2("uTexel", 1f / width, 1f / height)
            pStreakBright.f1("uThreshold", 1.1f)
            drawTo(streakA)
            pStreakBlur.use()
            pStreakBlur.i1("tSource", 0)
            var a = streakA; var b = streakB
            for (spread in intArrayOf(1, 4, 14)) {
                bind(0, a.tex)
                pStreakBlur.f2("uStep", spread.toFloat() / a.w, 0f)
                drawTo(b)
                val t = a; a = b; b = t
            }
            streakOut = a.tex
        }

        // 景深
        val cocPx = max(0f, f.coc) * height
        val tiltPx = max(0f, f.tilt) * height
        val dof = cocPx > .5f || tiltPx > .5f
        val norm = max(cocPx, tiltPx) + 1f
        var bokehTex = black
        var blendLo = 1f; var blendHi = 3f
        if (dof) {
            var level = 0
            var levelCoc = max(cocPx, tiltPx) / 2
            while (levelCoc > LEVEL_MAX_COC && level < DOF_LEVELS - 1) { level++; levelCoc /= 2 }
            val tapCount = min(MAX_TAPS, max(12, ceil(PI * levelCoc * levelCoc / 4).toInt()))
            val scale = (1 shl (level + 1)).toFloat()
            blendLo = .5f * scale; blendHi = 1.5f * scale
            pPrefilter.use()
            glowInputs(pPrefilter, f, bloomOn, streakOn)
            cocInputs(pPrefilter, f, cocPx, tiltPx, norm)
            bind(5, depthTex); pPrefilter.i1("tDepth", 5)
            pPrefilter.f2("uSourceTexel", 1f / width, 1f / height)
            drawTo(chain[0])
            pDown.use()
            pDown.i1("tSource", 0)
            for (i in 1..level) {
                val s = chain[i - 1]
                bind(0, s.tex)
                pDown.f2("uSourceTexel", 1f / s.w, 1f / s.h)
                drawTo(chain[i])
            }
            val source = chain[level]
            val (g, sm) = gathered.getOrPut(level) { PostTarget(source.w, source.h, half) to PostTarget(source.w, source.h, half) }
            pGather.use()
            bind(0, source.tex); pGather.i1("tSource", 0)
            pGather.f2("uTexel", 1f / source.w, 1f / source.h)
            pGather.f1("uMaxCoc", levelCoc)
            pGather.f1("uLevelScale", scale)
            pGather.f1("uTaps", tapCount.toFloat())
            pGather.f1("uCocNorm", norm)
            drawTo(g)
            pTent.use()
            bind(0, g.tex); pTent.i1("tSource", 0)
            pTent.f2("uTexel", 1f / source.w, 1f / source.h)
            drawTo(sm)
            bokehTex = sm.tex
        }

        // 最后一遍
        pLens.use()
        glowInputs(pLens, f, bloomOn, streakOn)
        cocInputs(pLens, f, cocPx, tiltPx, norm)
        bind(5, depthTex); pLens.i1("tDepth", 5)
        bind(6, bokehTex); pLens.i1("tBokeh", 6)
        pLens.f2("uTexel", 1f / width, 1f / height)
        pLens.f1("uThresholdInk", max(.004f, f.pixelWorld * .7f))
        pLens.f1("uInkStrength", if (f.outline) .82f else 0f)
        // 0x0b0f1a 换成线性
        pLens.f3("uInk", .0033f, .0048f, .0103f)
        pLens.f1("uDofMix", if (dof) 1f else 0f)
        pLens.f2("uBlend", blendLo, blendHi)
        pLens.f1("uAberration", f.aberration)
        pLens.f1("uVignette", f.vignette)
        pLens.f1("uGrain", if (grain) f.grain else 0f)
        pLens.f1("uStars", f.stars)
        pLens.f1("uTime", f.time)
        pLens.f1("uAspect", width / max(1f, height.toFloat()))
        drawTo(null, outW, outH)

        gx.glBindVertexArray(0)
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        gx.glDepthMask(true)
    }

    fun release() {
        gx.glDeleteFramebuffers(1, intArrayOf(resolveFbo), 0)
        gx.glDeleteTextures(3, intArrayOf(sceneTex, depthTex, black), 0)
        (listOf(bright, streakA, streakB) + bloomH + bloomV + chain + gathered.values.flatMap { listOf(it.first, it.second) }).forEach { it.release() }
        listOf(pBright, pBlur, pStreakBright, pStreakBlur, pPrefilter, pDown, pGather, pTent, pLens).forEach { gx.glDeleteProgram(it.id) }
        gx.glDeleteBuffers(1, intArrayOf(quad), 0)
        gx.glDeleteVertexArrays(1, intArrayOf(vao), 0)
    }
}

/** lens.ts 的 resolveMachiLens：光圈按 f/8 换算，景深按相对默认构图的缩放走。 */
internal fun machiLens(aperture: Float, dof: Float, dofRange: Float, tiltShift: Float, zoom: Float, out: MachiPostFrame) {
    val open = 8f / aperture
    val depth = dofRange / max(1e-3f, zoom)
    out.focusBand = 3.4f * depth / open
    out.focusFalloff = 7.5f * depth / sqrt(open)
    out.coc = .012f * dof * open
    out.tilt = .012f * max(1f, dof) * tiltShift
}
