// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 隐喻（visualizer/metaphor）：歌词、融球、物理草图都画进同一张「墨场」，再显影成网点印刷——
// 墨过阈值变成实墨，浅处变成网点；镜头按分镜切换、推拉，转场时整幅漫墨。
// 对应 createMetaphorRuntime.ts / metaphorShaders.ts / metaphorGlyphs.ts / metaphorBeatFx.ts，用 OpenGL ES 3 重写。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal val MetaphorStyle = FxStyle(
    id = "metaphor",
    label = "隐喻",
    description = "歌词与融球、物理草图一起渗进墨场，显影成网点印刷；镜头按分镜切换",
    order = 95,
    previewSeed = "metaphor",
    glyph = FxGlyphs.METAPHOR,
    settings = listOf(
        FxSettingGroup("镜头", listOf(
            FxSetting.Slider("cutPace", "切换快慢", 1f, .4f, 2f, .05f),
            FxSetting.Slider("cameraMotion", "运镜幅度", 1f, 0f, 2f, .05f),
            FxSetting.Toggle("flip", "画面反相", false),
            FxSetting.Toggle("keywordColors", "关键字着色", false),
            FxSetting.Toggle("negative", "反相镜头", true),
            FxSetting.Toggle("transitions", "转场", true),
        )),
        FxSettingGroup("渲染", listOf(
            FxSetting.Choice("backend", "渲染后端", "gles", listOf("gles" to "OpenGL ES", "vulkan" to "Vulkan（试验）"), hint = "Vulkan 建不起来或中途出错时自动退回 OpenGL ES；样式预览总是用 OpenGL ES"),
        )),
        FxSettingGroup("墨", listOf(
            FxSetting.Slider("flow", "流体", 1f, 0f, 2f, .05f),
            FxSetting.Slider("blobs", "融球与装饰", 1f, 0f, 2f, .05f),
            FxSetting.Slider("halftone", "网点大小", 1f, .5f, 2.5f, .05f),
            FxSetting.Slider("grain", "颗粒", 1f, 0f, 2f, .05f),
            FxSetting.Toggle("beatRings", "节拍湮灭环", true, hint = "对撞点随鼓点扩出圆环（上游的「湮灭对撞」节拍特效）"),
        )),
    ),
    quickControls = listOf("flip", "transitions"),
    backdrop = FxBackdrop.NONE,
    create = ::createMetaphor,
)

// ---------------------------------------------------------------------------------------------
// 着色器（GLSL ES 3.00）

private const val GLYPH_VS = """#version 300 es
layout(location = 0) in vec3 position;
layout(location = 1) in vec2 aOffset;
layout(location = 2) in vec2 uv;
layout(location = 3) in vec2 aTime;
layout(location = 4) in vec3 aMeta;
layout(location = 5) in vec3 aTint;
uniform mat4 uViewProj;
uniform float uTime;
uniform float uMelt;
uniform float uPop;
out vec2 vUv;
out vec2 vTime;
out vec3 vMeta;
out vec2 vWorld;
out vec2 vQuad;
out vec3 vTint;
void main() {
    float dt = uTime - aTime.x;
    float on = step(0.0, dt);
    float scale = mix(0.94, 1.0 + uPop * 0.18 * exp(-max(dt, 0.0) * 2.2), on);
    vec3 p = position;
    float away = aMeta.x * 6.2832;
    p.xy += vec2(cos(away), sin(away)) * uMelt * uMelt * (0.4 + fract(aMeta.x * 7.31) * 0.9) * aMeta.z;
    scale *= 1.0 + uMelt * 0.25;
    p.xy += aOffset * scale;
    vUv = uv;
    vTime = aTime;
    vMeta = aMeta;
    vTint = aTint;
    vWorld = p.xy;
    int corner = gl_VertexID - (gl_VertexID / 4) * 4;
    vQuad = vec2(corner == 0 || corner == 3 ? -1.0 : 1.0, corner < 2 ? -1.0 : 1.0);
    gl_Position = uViewProj * vec4(p, 1.0);
}
"""

private const val SHAKE = """
    vec2 shake = vec2(sin(w.y * 1.7 + T * 0.35) + sin(w.x * 0.9 - T * 0.2), sin(w.x * 1.3 - T * 0.3) + sin(w.y * 1.1 + T * 0.25)) * 0.5
        + 0.32 * vec2(sin(w.y * 7.1 + w.x * 2.3 + T * 0.6), sin(w.x * 6.3 - w.y * 1.9 - T * 0.5))
        + 0.12 * vec2(sin(w.y * 37.0 + w.x * 17.0) + sin(w.x * 53.0), sin(w.x * 41.0 - w.y * 13.0) + sin(w.y * 59.0));
"""

private val GLYPH_FS = """#version 300 es
precision highp float;
uniform sampler2D uAtlas;
uniform float uTime;
uniform float uReveal;
uniform float uMelt;
uniform float uShakeTime;
uniform float uWobble;
in vec2 vUv;
in vec2 vTime;
in vec3 vMeta;
in vec2 vWorld;
in vec2 vQuad;
in vec3 vTint;
layout(location = 0) out vec4 outField;
layout(location = 1) out vec4 outTint;
const float NOTE_SHAKE = 0.6;
const float NOTE_FRINGE = 0.05;
void main() {
    float note = step(vTime.y, -10000.0);
    vec2 w = vWorld;
    float T = uShakeTime;
    $SHAKE
    shake *= uWobble * NOTE_SHAKE * note;
    vec2 wx = dFdx(vWorld);
    vec2 wy = dFdy(vWorld);
    float det = wx.x * wy.y - wx.y * wy.x;
    float inv = abs(det) > 1e-12 ? 1.0 / det : 0.0;
    vec2 ux = dFdx(vUv);
    vec2 uy = dFdy(vUv);
    vec2 qx = dFdx(vQuad);
    vec2 qy = dFdy(vQuad);
    vec2 st = vec2(shake.x * wy.y - shake.y * wy.x, shake.y * wx.x - shake.x * wx.y) * inv;
    vec2 uv = vUv + ux * st.x + uy * st.y;
    vec2 s = texture(uAtlas, uv).rg;
    float fringe = 0.0;
    if (note > 0.5) {
        for (int i = 0; i < 6; i++) {
            float a = float(i) * 1.0472 + 0.3;
            vec2 o = vec2(cos(a), sin(a)) * NOTE_FRINGE;
            vec2 k = vec2(o.x * wy.y - o.y * wy.x, o.y * wx.x - o.x * wx.y) * inv;
            vec2 q = vQuad + qx * k.x + qy * k.y;
            float inside = step(max(abs(q.x), abs(q.y)), 1.0);
            fringe = max(fringe, textureLod(uAtlas, uv + ux * k.x + uy * k.y, 0.0).g * inside);
        }
    }
    float dt = uTime - vTime.x;
    float on = step(0.0, dt);
    float age = max(dt, 0.0);
    float set = on * (1.0 - exp(-age * 4.5));
    float bulge = on * exp(-age * 1.5);
    float keep = 1.0 - uMelt;
    float ink = s.r * set * keep * keep + s.g * (bulge * 1.25 + 0.3 * set + 0.9 * uMelt * set) * keep;
    float tone = (s.r * (1.0 - set) * 0.85 + s.g * (0.3 + 0.45 * set)) * uReveal * keep;
    ink = mix(ink, s.r * on * keep * keep * 1.12, note);
    tone = mix(tone, min(0.55, max(s.g, fringe) * 1.6) * on * keep, note);
    outField = vec4(ink * (1.0 - vMeta.y), tone, ink * vMeta.y, 1.0);
    outTint = vec4(vTint * (ink * vMeta.y), ink * vMeta.y);
}
"""

private const val SHAPE_VS = """#version 300 es
layout(location = 0) in vec2 position;
layout(location = 1) in vec2 iPos;
layout(location = 2) in vec2 iScale;
layout(location = 3) in float iRot;
layout(location = 4) in vec3 iMix;
layout(location = 5) in float iShape;
layout(location = 6) in float iParam;
uniform mat4 uViewProj;
out vec2 vL;
out vec2 vWorld;
out vec2 vTurn;
out vec3 vMix;
out float vShape;
out float vParam;
out vec2 vScale;
const float MARGIN = 0.2;
void main() {
    vec2 scale = iShape > 2.5 && iShape < 3.5 ? vec2(iScale.x) : iScale;
    vec2 local = position * (scale + MARGIN);
    float c = cos(iRot);
    float s = sin(iRot);
    vec2 o = vec2(local.x * c - local.y * s, local.x * s + local.y * c);
    vL = local;
    vWorld = iPos + o;
    vTurn = vec2(c, s);
    vMix = iMix;
    vShape = iShape;
    vParam = iParam;
    vScale = iScale;
    gl_Position = uViewProj * vec4(iPos + o, 0.0, 1.0);
}
"""

private val SHAPE_FS = """#version 300 es
precision highp float;
uniform float uTime;
uniform float uWobble;
uniform vec3 uAccent;
layout(location = 0) out vec4 outField;
layout(location = 1) out vec4 outTint;
in vec2 vL;
in vec2 vWorld;
in vec2 vTurn;
in vec3 vMix;
in float vShape;
in float vParam;
in vec2 vScale;
const float STROKE = 0.016;
const float FRINGE = 0.11;
void main() {
    vec2 w = vWorld;
    float T = uTime;
    $SHAKE
    shake *= uWobble;
    vec2 L = vL + vec2(shake.x * vTurn.x + shake.y * vTurn.y, shake.y * vTurn.x - shake.x * vTurn.y);
    float inked = min(1.0, vMix.x + vMix.z);
    float core;
    float halo;
    if (vShape < 0.5) {
        vec2 q = L / vScale;
        float k = max(0.0, 1.0 - dot(q, q));
        core = k * k * k * 1.45;
        halo = k * k * 0.55;
        outField = vec4(core * vMix.x, k * k * vMix.y * 0.6 + halo * (vMix.x + vMix.z), core * vMix.z, 1.0);
        outTint = vec4(uAccent * (core * vMix.z), core * vMix.z);
        return;
    }
    if (vShape < 1.5) {
        float band = abs(length(L / vScale) - 0.88);
        core = 1.0 - smoothstep(0.012, 0.03, band);
        halo = 1.0 - smoothstep(0.02, 0.12, band);
        outField = vec4(core * vMix.x, core * vMix.y + halo * 0.35, core * vMix.z, 1.0);
        outTint = vec4(uAccent * (core * vMix.z), core * vMix.z);
        return;
    }
    float d;
    float reach = STROKE;
    float cut = 1.0;
    if (vShape < 2.5) {
        reach = vScale.y;
        d = max(abs(L.y), abs(L.x) - vScale.x + reach);
        if (vParam > 0.5) cut = step(fract((L.x / vScale.x * 0.5 + 0.5) * vParam + 0.25), 0.55);
    } else if (vShape < 3.5) {
        reach = STROKE * vScale.y;
        d = abs(length(L) - 0.9 * vScale.x);
        cut = step(abs(atan(L.y, L.x)), vParam * 3.14159 + 0.001);
    } else {
        float phase = 1.5708 * vParam * (L.x / vScale.x + 1.0);
        float amp = vScale.y * 0.75;
        float slope = amp * cos(phase) * 1.5708 * vParam / vScale.x;
        d = abs(L.y - amp * sin(phase)) / sqrt(1.0 + slope * slope);
        cut = step(abs(L.x), vScale.x);
    }
    float soft = min(reach, STROKE);
    core = (1.0 - smoothstep(reach - soft * 0.8, reach + soft * 1.4, d)) * cut;
    halo = (1.0 - smoothstep(reach, reach + FRINGE, d)) * cut * max(inked * 0.55, vMix.y * 0.4);
    outField = vec4(core * vMix.x, core * vMix.y + halo, core * vMix.z, 1.0);
    outTint = vec4(uAccent * (core * vMix.z), core * vMix.z);
}
"""

private const val DEVELOP_VS = """#version 300 es
layout(location = 0) in vec2 position;
out vec2 vUv;
void main() {
    vUv = position * 0.5 + 0.5;
    gl_Position = vec4(position, 0.0, 1.0);
}
"""

private const val DEVELOP_FS = """#version 300 es
precision highp float;
uniform sampler2D uField;
uniform sampler2D uTint;
uniform vec2 uRes;
uniform float uPixelRatio;
uniform float uTime;
uniform float uFlow;
uniform float uGrain;
uniform float uDot;
uniform float uAngle;
uniform float uFlood;
uniform float uInvert;
uniform float uSeed;
uniform vec3 uPaper;
uniform vec3 uInk;
uniform vec3 uAccent;
uniform vec3 uTone;
in vec2 vUv;
out vec4 fragColor;
float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}
void main() {
    vec2 frag = vUv * uRes / uPixelRatio;
    float aspect = uRes.x / uRes.y;
    vec2 p = vec2(vUv.x * aspect, vUv.y);
    float tq = floor(uTime * 8.0) / 8.0;
    float beat = floor(uTime * 6.0);
    vec2 warp = (vec2(vnoise(p * 3.2 + vec2(0.0, tq * 0.16)), vnoise(p * 3.2 + vec2(17.3, -tq * 0.13))) - 0.5) * 0.024
        + (vec2(vnoise(p * 9.0 + vec2(tq * 0.3, 3.0)), vnoise(p * 9.0 + vec2(31.7, -tq * 0.27))) - 0.5) * 0.007;
    warp *= uFlow;
    warp.x /= aspect;
    vec2 uv = vUv + warp;
    vec4 field = texture(uField, uv);
    vec4 tint = texture(uTint, uv);
    vec3 accentColor = tint.a > 0.002 ? clamp(tint.rgb / tint.a, 0.0, 1.0) : uAccent;
    float rough = (vnoise(frag * 0.45 + uSeed * 91.0) - 0.5) * 0.16 + (hash(floor(frag * 0.9) + uSeed * 13.0) - 0.5) * 0.08;
    float threshold = 0.5 + rough * uGrain;
    float inkField = field.r + uFlood;
    float inkEdge = max(fwidth(inkField), 0.0001) * 0.75;
    float ink = smoothstep(threshold - inkEdge, threshold + inkEdge, inkField);
    float accentEdge = max(fwidth(field.b), 0.0001) * 0.75;
    float accent = smoothstep(threshold - accentEdge, threshold + accentEdge, field.b);
    vec2 centered = vUv - 0.5;
    float vignette = smoothstep(0.42, 1.0, length(centered) * 1.3);
    float tone = clamp(field.g * 0.9 + (field.r + field.b) * 0.5 + vignette * 0.3, 0.0, 1.0);
    float ca = cos(uAngle);
    float sa = sin(uAngle);
    vec2 grid = vec2(frag.x * ca - frag.y * sa, frag.x * sa + frag.y * ca) / uDot;
    float radius = sqrt(tone) * 0.58;
    float soft = 0.9 / uDot;
    float dots = (1.0 - smoothstep(radius - soft, radius + soft, length(fract(grid) - 0.5))) * step(0.015, tone);
    vec3 paper = mix(uPaper, uInk, uInvert);
    vec3 inkColor = mix(uInk, uPaper, uInvert);
    vec3 color = mix(paper, mix(paper, uTone, 0.82), dots);
    color = mix(color, accentColor, accent);
    color = mix(color, mix(accentColor, inkColor, 0.4), dots * accent * smoothstep(0.85, 1.0, field.g));
    color = mix(color, inkColor, ink);
    vec2 edge = min(frag, uRes / uPixelRatio - frag);
    float mark = max(
        step(abs(edge.x - 18.0), 0.75) * step(18.0, edge.y) * step(edge.y, 34.0),
        step(abs(edge.y - 18.0), 0.75) * step(18.0, edge.x) * step(edge.x, 34.0));
    color = mix(color, inkColor, mark * 0.85);
    float fine = hash(floor(frag / 1.4) + beat * 7.13 + uSeed * 3.0);
    float mottle = vnoise(frag * 0.12 + uSeed * 50.0);
    float speck = step(0.988, hash(floor(frag / 2.2) + beat * 3.7 + 0.5));
    color *= 1.0 + ((fine - 0.5) * 0.22 + (mottle - 0.5) * 0.1) * uGrain;
    color = mix(color, mix(inkColor, paper, ink), speck * 0.55 * min(uGrain, 1.5));
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
"""

// ---------------------------------------------------------------------------------------------
// 字形图集（metaphorGlyphs.ts）：每个字画在 128 格里，R 通道是紧模糊（实墨），G 通道是宽模糊（晕开的墨）。

private const val GLYPH_EM = 72
private const val GLYPH_PAD = 28
private const val CELL = GLYPH_EM + GLYPH_PAD * 2
private const val GLYPH_WORLD = CELL.toFloat() / GLYPH_EM
private const val BASELINE = .86f
private const val TIGHT_RADIUS = 1
private const val WIDE_RADIUS = 6
private const val WIDE_GAIN = 1.5f
private const val DENSE_WEIGHT = 500
private const val DENSE_WIDE = .6f
private const val CACHE_LIMIT = 400
private const val NOTE_PREFIX = "\u0001"
private const val ATLAS_COLUMNS = 8
private val DENSE_CHAR = Regex("[⺀-⿟぀-ヿ㐀-䶿一-鿿가-힯豈-﫿]")

private fun blurLines(src: FloatArray, dst: FloatArray, radius: Int, step: Int, lineStep: Int) {
    val window = radius * 2 + 1f
    for (line in 0 until CELL) {
        val base = line * lineStep
        var sum = 0f
        for (i in 0..radius) sum += src[base + i * step]
        for (i in 0 until CELL) {
            dst[base + i * step] = sum / window
            val add = i + radius + 1
            val drop = i - radius
            if (add < CELL) sum += src[base + add * step]
            if (drop >= 0) sum -= src[base + drop * step]
        }
    }
}

private fun blurCell(buf: FloatArray, scratch: FloatArray, radius: Int) {
    repeat(3) {
        blurLines(buf, scratch, radius, 1, CELL)
        blurLines(scratch, buf, radius, CELL, 1)
    }
}

private class MetaGlyphSource(theme: FxTheme, weight: Int) {
    private val bitmap = Bitmap.createBitmap(CELL, CELL, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val pixels = IntArray(CELL * CELL)
    private val work = FloatArray(CELL * CELL)
    private val wide = FloatArray(CELL * CELL)
    private val scratch = FloatArray(CELL * CELL)
    private val cells = HashMap<String, ByteArray>()
    private val advances = HashMap<String, Float>()
    private fun paintFor(face: Typeface) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face; textSize = GLYPH_EM.toFloat(); textAlign = Paint.Align.CENTER; color = Color.WHITE
    }
    private val main = paintFor(FxFonts.typeface(theme.fontStyle, weight))
    private val dense = paintFor(FxFonts.typeface(theme.fontStyle, min(weight, DENSE_WEIGHT)))
    private val note = paintFor(FxFonts.typeface(FxFontStyle.SERIF, 500, italic = true))

    val measure: (String) -> Float = { ch -> advance(ch, ch, main) }
    val measureNote: (String) -> Float = { ch -> advance(NOTE_PREFIX + ch, ch, note) }

    private fun advance(key: String, ch: String, paint: Paint): Float = advances.getOrPut(key) {
        if (advances.size >= CACHE_LIMIT * 2) advances.clear()
        max(.2f, paint.measureText(ch) / GLYPH_EM)
    }

    fun cell(key: String): ByteArray {
        cells[key]?.let { return it }
        val isNote = key.startsWith(NOTE_PREFIX)
        val ch = if (isNote) key.substring(NOTE_PREFIX.length) else key
        val isDense = !isNote && DENSE_CHAR.containsMatchIn(ch)
        val gain = if (isDense) WIDE_GAIN * DENSE_WIDE else WIDE_GAIN
        bitmap.eraseColor(Color.TRANSPARENT)
        canvas.drawText(ch, CELL / 2f, GLYPH_PAD + GLYPH_EM * BASELINE, if (isNote) note else if (isDense) dense else main)
        bitmap.getPixels(pixels, 0, CELL, 0, 0, CELL, CELL)
        for (i in work.indices) { val a = (pixels[i] ushr 24) / 255f; work[i] = a; wide[i] = a }
        blurCell(work, scratch, TIGHT_RADIUS)
        blurCell(wide, scratch, WIDE_RADIUS)
        val out = ByteArray(CELL * CELL * 2)
        for (i in work.indices) {
            out[i * 2] = (min(1f, work[i]) * 255).roundToInt().toByte()
            out[i * 2 + 1] = (min(1f, wide[i] * gain) * 255).roundToInt().toByte()
        }
        if (cells.size >= CACHE_LIMIT) cells.clear()
        cells[key] = out
        return out
    }

    fun recycle() = bitmap.recycle()
}

private class MetaAtlas(val pixels: Bitmap, val rects: Map<String, FloatArray>)

private fun buildAtlas(source: MetaGlyphSource, keys: List<String>): MetaAtlas {
    val unique = LinkedHashSet(keys).toList()
    val columns = max(1, min(ATLAS_COLUMNS, unique.size))
    val rows = max(1, ceil(unique.size / columns.toFloat()).toInt())
    val width = columns * CELL
    val height = rows * CELL
    val data = IntArray(width * height)
    val rects = HashMap<String, FloatArray>()
    unique.forEachIndexed { order, key ->
        val column = order % columns
        val row = order / columns
        val cell = source.cell(key)
        for (y in 0 until CELL) {
            var to = (row * CELL + y) * width + column * CELL
            var from = y * CELL * 2
            for (x in 0 until CELL) {
                val r = cell[from].toInt() and 0xff
                val g = cell[from + 1].toInt() and 0xff
                data[to] = (0xff shl 24) or (r shl 16) or (g shl 8)
                to++; from += 2
            }
        }
        rects[key] = floatArrayOf(column / columns.toFloat(), row / rows.toFloat(), (column + 1) / columns.toFloat(), (row + 1) / rows.toFloat())
    }
    // 不预乘：alpha 恒为 1，RGB 原样进纹理
    val bmp = Bitmap.createBitmap(data, width, height, Bitmap.Config.ARGB_8888)
    return MetaAtlas(bmp, rects)
}

// ---------------------------------------------------------------------------------------------
// 渲染器：场景逻辑（MetaScene）只算数据，画图交给后端（MetaGpu）——OpenGL ES 3 或 Vulkan（试验）。

private const val NOTE_END = -100000f
private const val DEFAULT_WEIGHT = 300
private const val WOBBLE = .05f
private const val PREPARE_LEAD = 2.5
private const val DOT_SIZE = 7f
internal const val META_GLYPH_FLOATS = 15
private const val RING_LIFE = 2.2
private const val BEAT_ON = .55f

/** 一帧要画的全部参数；后端照着画（墨场 → 显影）。 */
internal class MetaDraw {
    /** false：只铺纸色（没有歌词时）。 */
    var full = true
    val viewProj = FloatArray(16)
    var shapes = FloatArray(0)
    var shapeCount = 0
    var shapeTime = 0f
    var wobble = 0f
    /** 这一句布景的句柄（0 = 没有字）和索引数。 */
    var set = 0
    var indexCount = 0
    var glyphTime = 0f
    var reveal = 0f
    var melt = 0f
    var pop = 0f
    var pixelRatio = 1f
    var fluidTime = 0f
    var flow = 0f
    var grain = 0f
    var dot = 0f
    var angle = 0f
    var flood = 0f
    var invert = 0f
    var seed = 0f
    lateinit var palette: MetaPalette
}

/** 隐喻的 GPU 后端。所有调用都在渲染线程上。 */
internal interface MetaGpu {
    fun setup()
    /** 上传一句的布景：atlas 是 RGBA8（R 紧模糊、G 宽模糊），verts 每顶点 [META_GLYPH_FLOATS] 个浮点。返回句柄（> 0）。 */
    fun uploadSet(atlas: Bitmap, verts: FloatBuffer, indices: IntBuffer, glyphCount: Int): Int
    fun disposeSet(handle: Int)
    /** 画一帧；返回 false 表示后端坏了（Vulkan 交换链失效等）。 */
    fun render(d: MetaDraw): Boolean
    fun release()
}

private class MetaSet(
    val layout: MetaLayout,
    val shapes: List<MetaShape>,
    val collisions: List<MetaCollision>,
    var handle: Int = 0,
    var indexCount: Int = 0,
)

/** 渲染倍率：字形外的东西都是软的，高密度屏降到约 2 倍 CSS 像素。 */
private fun metaScale(env: FxEnv) = min(1f, 2f / max(1f, env.density))

private class MetaScene(private val env: FxEnv, width: Int, private val gpu: MetaGpu) {
    private val tuning = env.tuning
    private val cutPace = tuning.float("cutPace")
    private val cameraMotion = tuning.float("cameraMotion")
    private val flip = tuning.bool("flip")
    private val keywordColors = tuning.bool("keywordColors")
    private val negative = tuning.bool("negative")
    private val transitions = tuning.bool("transitions")
    private val flow = tuning.float("flow")
    private val blobs = tuning.float("blobs")
    private val halftone = tuning.float("halftone")
    private val grain = tuning.float("grain")
    private val beatRings = tuning.bool("beatRings")
    private val still = env.reduceMotion
    private val aspect = env.width / max(1f, env.height.toFloat())
    private val pixelRatio = width / max(1f, env.width / env.density)
    private val palette = metaPalette(env.theme, flip)

    private lateinit var cues: List<MetaCue>
    private lateinit var glyphs: MetaGlyphSource
    private val tracker = MetaCameraTracker()
    private val sets = HashMap<Int, MetaSet>()
    private val shapeData = FloatArray(META_CAPACITY * META_STRIDE)
    private var audio = 0f
    private var audioAt = -1.0
    private var lastBeat = 0f
    private val beats = ArrayDeque<DoubleArray>() // [time, gain]
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val draw = MetaDraw().also { it.palette = palette; it.shapes = shapeData }

    fun setup() {
        val weight = if (env.theme.fontWeight == 700) DEFAULT_WEIGHT else env.theme.fontWeight
        glyphs = MetaGlyphSource(env.theme, weight)
        cues = metaProgram(env.lines, env.song.seed, env.song.title, cutPace, negative, transitions, env.theme.intensity)
        gpu.setup()
    }

    // ---- 每一句的布景（buildSet）----

    private fun keywordTints(tokens: List<MetaToken>): List<Int?>? {
        if (!keywordColors || env.theme.wordColors.isEmpty()) return null
        val text = tokens.joinToString("") { it.text }
        val ranges = wordColorRanges(text, env.theme.wordColors)
        if (ranges.isEmpty()) return null
        var offset = 0
        return tokens.map { t ->
            val start = offset
            offset += t.text.length
            if (t.space) null else ranges.colorAt(start, offset)
        }
    }

    private fun collisionTimes(cue: MetaCue, layout: MetaLayout, rng: () -> Float): List<Double> {
        if (cue.lineIndex >= 0) {
            val onsets = layout.words.map { it.t0 }.distinct().sorted()
            val first = floor(rng() * min(3, onsets.size)).toInt()
            return onsets.filterIndexed { i, _ -> i >= first && (i - first) % 3 == 0 }.take(3)
        }
        val times = ArrayList<Double>()
        val end = if (cue.loop > 0) cue.start + cue.loop else cue.end
        var at = cue.start + META_COLLISION_APPROACH
        while (at < end - META_COLLISION_LIFE && times.size < 12) { times += at; at += 5 + rng() * 4 }
        return times
    }

    private fun buildSet(index: Int): MetaSet {
        val cue = cues[index]
        val rng = metaRng("metaphor:${env.song.seed}:$index")
        val line = if (cue.lineIndex >= 0) env.lines.getOrNull(cue.lineIndex) else null
        val tokens = when {
            line != null -> metaTokens(line)
            cue.text.isNotEmpty() -> metaTextTokens(cue.text, cue.start - 10)
            else -> emptyList()
        }
        val layout = if (tokens.any { !it.space }) {
            metaLayout(MetaLayoutInput(tokens, cue.composition, glyphs.measure, rng, tints = if (line != null) keywordTints(tokens) else null))
        } else {
            MetaLayout(MetaComposition.BLOCK, emptyList(), emptyList(), MetaRect(META_EMPTY_STAGE.x0, META_EMPTY_STAGE.y0, META_EMPTY_STAGE.x1, META_EMPTY_STAGE.y1))
        }
        val interlude = cue.lineIndex < 0
        val blobShapes = metaPlanShapes(layout.bounds, rng, blobs, interlude)
        val times = collisionTimes(cue, layout, rng)
        val collisions = metaPlanCollisions(layout.bounds, rng, times, blobs, interlude)
        val backdrop = metaPlanBackdrop(layout.bounds, rng, blobs, interlude, cue.lineIndex + 1, cue.singStart.toFloat())
        val figures = metaPlanFigures(layout.bounds, rng, blobs, interlude, aspect)
        val shapes = metaJoinShapes(backdrop.shapes, blobShapes, figures.shapes)
        val notes = metaLayoutNotes(backdrop.notes + figures.notes, glyphs.measureNote)

        class Entry(val key: String, val x: Float, val y: Float, val size: Float, val rot: Float, val t0: Float, val t1: Float, val accent: Boolean, val tint: Int?, val seed: Float)
        val entries = ArrayList<Entry>(layout.glyphs.size + notes.size)
        for (g in layout.glyphs) entries += Entry(g.char, g.x, g.y, g.size, g.rot, g.t0.toFloat(), g.t1.toFloat(), g.accent, g.tint, g.seed)
        for (n in notes) entries += Entry(NOTE_PREFIX + n.char, n.x, n.y, n.size, n.rot, (cue.start + n.born).toFloat(), NOTE_END, false, null, rng())
        val set = MetaSet(layout, shapes, collisions)
        if (entries.isEmpty()) return set

        val atlas = buildAtlas(glyphs, entries.map { it.key })
        val tintCache = HashMap<Int, MetaRgb>()
        val verts = GlKit.floats(entries.size * 4 * META_GLYPH_FLOATS)
        val indices = GlKit.bytes(entries.size * 6 * 4).asIntBuffer()
        val corners = arrayOf(floatArrayOf(-1f, -1f), floatArrayOf(1f, -1f), floatArrayOf(1f, 1f), floatArrayOf(-1f, 1f))
        entries.forEachIndexed { i, e ->
            val half = e.size * GLYPH_WORLD / 2
            val c = cos(e.rot); val s = sin(e.rot)
            val r = atlas.rects[e.key] ?: floatArrayOf(0f, 0f, 0f, 0f)
            val tint = e.tint?.let { col -> tintCache.getOrPut(col) { metaKeywordColor(col, palette) } } ?: palette.accent
            for ((corner, xy) in corners.withIndex()) {
                val cx = xy[0]; val cy = xy[1]
                verts.put(e.x).put(e.y).put(0f)
                verts.put((cx * c - cy * s) * half).put((cx * s + cy * c) * half)
                verts.put(if (cx < 0) r[0] else r[2]).put(if (cy > 0) r[1] else r[3])
                verts.put(e.t0).put(e.t1)
                verts.put(e.seed).put(if (e.accent) 1f else 0f).put(e.size)
                verts.put(tint.r).put(tint.g).put(tint.b)
                if (corner == 3) {
                    val b = i * 4
                    indices.put(b).put(b + 1).put(b + 2).put(b).put(b + 2).put(b + 3)
                }
            }
        }
        verts.position(0); indices.position(0)
        set.handle = gpu.uploadSet(atlas.pixels, verts, indices, entries.size)
        atlas.pixels.recycle()
        if (set.handle > 0) set.indexCount = entries.size * 6
        return set
    }

    private fun disposeSet(set: MetaSet) {
        if (set.handle > 0) gpu.disposeSet(set.handle)
        set.handle = 0
        set.indexCount = 0
    }

    private fun ensureSet(index: Int): MetaSet {
        sets[index]?.let { return it }
        val set = buildSet(index)
        sets[index] = set
        val stale = sets.keys.filter { abs(it - index) > 1 }
        for (k in stale) sets.remove(k)?.let(::disposeSet)
        return set
    }

    // ---- 节拍湮灭环（metaphorBeatFx.writeMetaphorBeatRings）：这里没有节拍网格，用音频的鼓点脉冲当事件 ----

    private fun trackBeats(f: FxGlFrame) {
        if (f.paused) { lastBeat = f.beat; return }
        if (f.beat > BEAT_ON && lastBeat <= BEAT_ON && (beats.isEmpty() || f.time - beats.last()[0] > .25)) {
            beats.addLast(doubleArrayOf(f.time, min(1f, f.beat).toDouble()))
        }
        lastBeat = f.beat
        while (beats.isNotEmpty() && (f.time - beats.first()[0] > RING_LIFE || beats.first()[0] > f.time + .1)) beats.removeFirst()
    }

    private fun writeBeatRings(hits: List<MetaCollision>, time: Double, shift: Double, out: FloatArray, offset: Int): Int {
        var count = offset
        if (hits.isEmpty()) return count
        for (ev in beats) {
            val t = ev[0]
            if (t > time) continue
            val at = t + shift
            var site: MetaCollision? = null
            for (hit in hits) {
                val since = at - hit.time
                if (since < -META_COLLISION_APPROACH || since >= META_COLLISION_LIFE) continue
                if (site == null || abs(since) < abs(at - site.time)) site = hit
            }
            if (site == null || abs(at - site.time) < .05) continue
            val age = time - t
            val fade = (1 - age / RING_LIFE).toFloat()
            val reach = (.5f + .9f * ev[1].toFloat())
            val radius = site.unit * (.16f + reach * (1 - exp(-age * 1.1)).toFloat())
            count = metaPut(out, count, META_RING, site.x, site.y, radius, radius, 0f, if (age < .25) 1f else 0f, fade, 0f)
        }
        return count
    }

    // ---- 画一帧 ----

    fun render(frame: FxGlFrame): Boolean {
        val d = draw
        if (cues.isEmpty()) {
            d.full = false
            return gpu.render(d)
        }
        val time = if (frame.time.isFinite()) max(0.0, frame.time) else 0.0
        val cueIndex = metaFindCue(cues, time)
        val cue = cues[cueIndex]
        val set = ensureSet(cueIndex)
        val cueTime = metaCueTime(cue, time)
        val shot = metaFindShot(cue, cueTime)
        val flood = metaFlood(cues, cueIndex, time)
        val pose = if (still) metaStillPose(set.layout, aspect) else tracker.pose(shot, set.layout, cueTime, aspect, cameraMotion)
        Matrix.perspectiveM(proj, 0, pose.fov, aspect, .05f, 400f)
        Matrix.setIdentityM(view, 0)
        Matrix.rotateM(view, 0, -Math.toDegrees(pose.roll.toDouble()).toFloat(), 0f, 0f, 1f)
        Matrix.translateM(view, 0, -pose.x, -pose.y, -pose.distance)
        Matrix.multiplyMM(d.viewProj, 0, proj, 0, view, 0)

        val fluidTime = if (still) cue.start else time
        val level = if (frame.paused || !frame.power.isFinite()) 0f else frame.power.coerceIn(0f, 1f)
        val dt = if (audioAt >= 0) min(.1, abs(frame.wallTime - audioAt)) else .016
        audioAt = frame.wallTime
        audio += ((level - audio) * (1 - exp(-dt / (if (level > audio) .3 else .9)))).toFloat()
        val a = if (still) 0f else audio

        var count = metaWriteShapes(set.shapes, fluidTime, a, flow, shapeData, if (still) Double.POSITIVE_INFINITY else time - cue.start)
        if (!still) {
            count = metaWritePairs(set.layout.glyphs, time, shapeData, count)
            count = metaWriteCollisions(set.collisions, cueTime, shapeData, count)
            if (beatRings) {
                trackBeats(frame)
                count = writeBeatRings(set.collisions, time, cueTime - time, shapeData, count)
            }
        }
        val quantized = floor(fluidTime * 8) / 8

        d.full = true
        d.shapeCount = count
        d.shapeTime = quantized.toFloat()
        d.wobble = WOBBLE * flow
        d.set = set.handle
        d.indexCount = set.indexCount
        d.glyphTime = time.toFloat()
        d.reveal = metaReveal(cue, time)
        d.melt = metaMelt(cue, time)
        d.pop = if (still) 0f else 1f
        d.pixelRatio = pixelRatio
        d.fluidTime = fluidTime.toFloat()
        d.flow = if (still) flow * .5f else flow * (1 + a * .6f)
        d.grain = grain
        d.dot = DOT_SIZE * halftone
        d.angle = if (still) degToRad(30f) else shot.screenAngle
        d.flood = if (still) 0f else flood
        d.invert = if (!still && shot.invert) 1f else 0f
        d.seed = if (still) .37f else shot.seed
        val ok = gpu.render(d)

        // 下一句快到了就先备好布景（在渲染线程上，画完这一帧再做，不卡界面）
        val next = cueIndex + 1
        if (ok && next < cues.size && cues[next].start - time < PREPARE_LEAD && !sets.containsKey(next)) sets[next] = buildSet(next)
        return ok
    }

    fun release() {
        sets.values.forEach(::disposeSet)
        sets.clear()
        gpu.release()
        if (::glyphs.isInitialized) glyphs.recycle()
    }
}

// ---------------------------------------------------------------------------------------------
// OpenGL ES 3 后端

private class MetaGlGpu(private val width: Int, private val height: Int) : MetaGpu {
    private class GlSet(val vao: Int, val vbo: Int, val ibo: Int, val texture: Int)

    private val glSets = HashMap<Int, GlSet>()
    private var nextHandle = 1
    private val shapeBuf = GlKit.floats(META_CAPACITY * META_STRIDE)
    private var glyphProg = 0
    private var shapeProg = 0
    private var developProg = 0
    private var shapeVao = 0
    private var shapeQuad = 0
    private var shapeIdx = 0
    private var shapeInst = 0
    private var developVao = 0
    private var developVbo = 0
    private var fbo = 0
    private val fieldTex = IntArray(2)
    private val gU = HashMap<String, Int>()
    private val sU = HashMap<String, Int>()
    private val dU = HashMap<String, Int>()

    override fun setup() {
        glyphProg = GlKit.program(GLYPH_VS, GLYPH_FS)
        shapeProg = GlKit.program(SHAPE_VS, SHAPE_FS)
        developProg = GlKit.program(DEVELOP_VS, DEVELOP_FS)
        for (n in listOf("uViewProj", "uAtlas", "uTime", "uReveal", "uMelt", "uPop", "uShakeTime", "uWobble")) gU[n] = GLES30.glGetUniformLocation(glyphProg, n)
        for (n in listOf("uViewProj", "uTime", "uWobble", "uAccent")) sU[n] = GLES30.glGetUniformLocation(shapeProg, n)
        for (n in listOf("uField", "uTint", "uRes", "uPixelRatio", "uTime", "uFlow", "uGrain", "uDot", "uAngle", "uFlood", "uInvert", "uSeed", "uPaper", "uInk", "uAccent", "uTone")) {
            dU[n] = GLES30.glGetUniformLocation(developProg, n)
        }

        // 形状：一个四边形，实例数据交错存放（每个 10 个浮点）
        shapeVao = GlKit.gen(GLES30::glGenVertexArrays)
        GLES30.glBindVertexArray(shapeVao)
        shapeQuad = GlKit.gen(GLES30::glGenBuffers)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shapeQuad)
        val quad = GlKit.floats(8).apply { put(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f)); position(0) }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 32, quad, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        shapeIdx = GlKit.gen(GLES30::glGenBuffers)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, shapeIdx)
        val idx = GlKit.bytes(12).apply { asShortBuffer().put(shortArrayOf(0, 1, 2, 0, 2, 3)); position(0) }
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, 12, idx, GLES30.GL_STATIC_DRAW)
        shapeInst = GlKit.gen(GLES30::glGenBuffers)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shapeInst)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, META_CAPACITY * META_STRIDE * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val stride = META_STRIDE * 4
        val layout = intArrayOf(1, 2, 0, 2, 2, 2, 3, 1, 4, 4, 3, 5, 5, 1, 8, 6, 1, 9) // location, size, float offset
        for (i in layout.indices step 3) {
            GLES30.glEnableVertexAttribArray(layout[i])
            GLES30.glVertexAttribPointer(layout[i], layout[i + 1], GLES30.GL_FLOAT, false, stride, layout[i + 2] * 4)
            GLES30.glVertexAttribDivisor(layout[i], 1)
        }
        GLES30.glBindVertexArray(0)

        // 显影：一张盖满屏幕的大三角形
        developVao = GlKit.gen(GLES30::glGenVertexArrays)
        GLES30.glBindVertexArray(developVao)
        developVbo = GlKit.gen(GLES30::glGenBuffers)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, developVbo)
        val tri = GlKit.floats(6).apply { put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)); position(0) }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 24, tri, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindVertexArray(0)

        // 墨场：两张附件（墨/调/强调色，强调色的颜色），能用半浮点就用
        val half = GlKit.halfFloatTargets()
        GLES30.glGenTextures(2, fieldTex, 0)
        for (t in fieldTex) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
            if (half) GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, width, height, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
            else GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }
        fbo = GlKit.gen(GLES30::glGenFramebuffers)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fieldTex[0], 0)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT1, GLES30.GL_TEXTURE_2D, fieldTex[1], 0)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE && half) {
            // 半浮点画不进去：退回 8 位
            for (t in fieldTex) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            }
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    override fun uploadSet(atlas: Bitmap, verts: FloatBuffer, indices: IntBuffer, glyphCount: Int): Int {
        val texture = GlKit.gen(GLES30::glGenTextures)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, atlas, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val vao = GlKit.gen(GLES30::glGenVertexArrays)
        GLES30.glBindVertexArray(vao)
        val vbo = GlKit.gen(GLES30::glGenBuffers)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, glyphCount * 4 * META_GLYPH_FLOATS * 4, verts, GLES30.GL_STATIC_DRAW)
        val stride = META_GLYPH_FLOATS * 4
        val attrs = intArrayOf(0, 3, 0, 1, 2, 3, 2, 2, 5, 3, 2, 7, 4, 3, 9, 5, 3, 12)
        for (k in attrs.indices step 3) {
            GLES30.glEnableVertexAttribArray(attrs[k])
            GLES30.glVertexAttribPointer(attrs[k], attrs[k + 1], GLES30.GL_FLOAT, false, stride, attrs[k + 2] * 4)
        }
        val ibo = GlKit.gen(GLES30::glGenBuffers)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, glyphCount * 6 * 4, indices, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        val handle = nextHandle++
        glSets[handle] = GlSet(vao, vbo, ibo, texture)
        return handle
    }

    override fun disposeSet(handle: Int) {
        val s = glSets.remove(handle) ?: return
        GLES30.glDeleteVertexArrays(1, intArrayOf(s.vao), 0)
        GLES30.glDeleteBuffers(2, intArrayOf(s.vbo, s.ibo), 0)
        GLES30.glDeleteTextures(1, intArrayOf(s.texture), 0)
    }

    override fun render(d: MetaDraw): Boolean {
        val palette = d.palette
        if (!d.full) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glClearColor(palette.paper.r, palette.paper.g, palette.paper.b, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return true
        }
        // 1) 墨场
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glDrawBuffers(2, intArrayOf(GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1), 0)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)

        val count = d.shapeCount
        if (count > 0) {
            shapeBuf.position(0)
            shapeBuf.put(d.shapes, 0, count * META_STRIDE)
            shapeBuf.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shapeInst)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * META_STRIDE * 4, shapeBuf)
            GLES30.glUseProgram(shapeProg)
            GLES30.glUniformMatrix4fv(sU["uViewProj"]!!, 1, false, d.viewProj, 0)
            GLES30.glUniform1f(sU["uTime"]!!, d.shapeTime)
            GLES30.glUniform1f(sU["uWobble"]!!, d.wobble)
            GLES30.glUniform3f(sU["uAccent"]!!, palette.accent.r, palette.accent.g, palette.accent.b)
            GLES30.glBindVertexArray(shapeVao)
            GLES30.glDrawElementsInstanced(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_SHORT, 0, count)
        }
        val set = glSets[d.set]
        if (set != null && d.indexCount > 0) {
            GLES30.glUseProgram(glyphProg)
            GLES30.glUniformMatrix4fv(gU["uViewProj"]!!, 1, false, d.viewProj, 0)
            GLES30.glUniform1f(gU["uTime"]!!, d.glyphTime)
            GLES30.glUniform1f(gU["uReveal"]!!, d.reveal)
            GLES30.glUniform1f(gU["uMelt"]!!, d.melt)
            GLES30.glUniform1f(gU["uPop"]!!, d.pop)
            GLES30.glUniform1f(gU["uShakeTime"]!!, d.shapeTime)
            GLES30.glUniform1f(gU["uWobble"]!!, d.wobble)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, set.texture)
            GLES30.glUniform1i(gU["uAtlas"]!!, 0)
            GLES30.glBindVertexArray(set.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, d.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)

        // 2) 显影
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(developProg)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fieldTex[0])
        GLES30.glUniform1i(dU["uField"]!!, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fieldTex[1])
        GLES30.glUniform1i(dU["uTint"]!!, 1)
        GLES30.glUniform2f(dU["uRes"]!!, width.toFloat(), height.toFloat())
        GLES30.glUniform1f(dU["uPixelRatio"]!!, d.pixelRatio)
        GLES30.glUniform1f(dU["uTime"]!!, d.fluidTime)
        GLES30.glUniform1f(dU["uFlow"]!!, d.flow)
        GLES30.glUniform1f(dU["uGrain"]!!, d.grain)
        GLES30.glUniform1f(dU["uDot"]!!, d.dot)
        GLES30.glUniform1f(dU["uAngle"]!!, d.angle)
        GLES30.glUniform1f(dU["uFlood"]!!, d.flood)
        GLES30.glUniform1f(dU["uInvert"]!!, d.invert)
        GLES30.glUniform1f(dU["uSeed"]!!, d.seed)
        GLES30.glUniform3f(dU["uPaper"]!!, palette.paper.r, palette.paper.g, palette.paper.b)
        GLES30.glUniform3f(dU["uInk"]!!, palette.ink.r, palette.ink.g, palette.ink.b)
        GLES30.glUniform3f(dU["uAccent"]!!, palette.accent.r, palette.accent.g, palette.accent.b)
        GLES30.glUniform3f(dU["uTone"]!!, palette.tone.r, palette.tone.g, palette.tone.b)
        GLES30.glBindVertexArray(developVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        return true
    }

    override fun release() {
        for (h in glSets.keys.toList()) disposeSet(h)
        GLES30.glDeleteProgram(glyphProg)
        GLES30.glDeleteProgram(shapeProg)
        GLES30.glDeleteProgram(developProg)
        GLES30.glDeleteVertexArrays(2, intArrayOf(shapeVao, developVao), 0)
        GLES30.glDeleteBuffers(4, intArrayOf(shapeQuad, shapeIdx, shapeInst, developVbo), 0)
        GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        GLES30.glDeleteTextures(2, fieldTex, 0)
    }
}

private class MetaphorRenderer(env: FxEnv) : FxGlRenderer(env, metaScale(env)) {
    private val scene = MetaScene(env, glWidth, MetaGlGpu(glWidth, glHeight))
    override fun animatesStill(frame: FxGlFrame) = false
    override fun glSetup() = scene.setup()
    override fun glRender(frame: FxGlFrame) { scene.render(frame) }
    override fun glRelease() = scene.release()
}

// ---------------------------------------------------------------------------------------------
// Vulkan 后端（试验）：同一套着色器的 SPIR-V 版本在 libolbyinefx.so 里（cpp/fx/metaphor_vk.cpp）

private class MetaVkGpu(private val owner: FxVkRenderer) : MetaGpu {
    private val params = FloatArray(META_VK_PARAMS)
    private var atlasBuf: ByteBuffer? = null

    override fun setup() {}

    override fun uploadSet(atlas: Bitmap, verts: FloatBuffer, indices: IntBuffer, glyphCount: Int): Int {
        val bytes = atlas.width * atlas.height * 4
        val buf = atlasBuf?.takeIf { it.capacity() >= bytes } ?: ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).also { atlasBuf = it }
        buf.position(0)
        atlas.copyPixelsToBuffer(buf)
        buf.position(0)
        return FxVkNative.nativeUploadSet(owner.context, buf, atlas.width, atlas.height, verts, glyphCount * 4 * META_GLYPH_FLOATS, indices, glyphCount * 6)
    }

    override fun disposeSet(handle: Int) = FxVkNative.nativeDisposeSet(owner.context, handle)

    override fun render(d: MetaDraw): Boolean {
        val p = params
        val pal = d.palette
        d.viewProj.copyInto(p, 0)
        p[16] = d.glyphTime; p[17] = d.reveal; p[18] = d.melt; p[19] = d.pop; p[20] = d.shapeTime; p[21] = d.wobble
        p[22] = d.shapeTime
        p[23] = pal.accent.r; p[24] = pal.accent.g; p[25] = pal.accent.b
        p[26] = d.pixelRatio; p[27] = d.fluidTime; p[28] = d.flow; p[29] = d.grain; p[30] = d.dot; p[31] = d.angle
        p[32] = d.flood; p[33] = d.invert; p[34] = d.seed
        p[35] = pal.paper.r; p[36] = pal.paper.g; p[37] = pal.paper.b
        p[38] = pal.ink.r; p[39] = pal.ink.g; p[40] = pal.ink.b
        p[41] = pal.tone.r; p[42] = pal.tone.g; p[43] = pal.tone.b
        p[44] = if (d.full) 1f else 0f
        return FxVkNative.nativeRender(owner.context, p, d.shapes, if (d.full) d.shapeCount else 0, if (d.full) d.set else 0, if (d.full) d.indexCount else 0)
    }

    override fun release() {}
}

private const val META_VK_PARAMS = 45

private class MetaphorVkRenderer(env: FxEnv) : FxVkRenderer(env, metaScale(env)) {
    private val scene = MetaScene(env, vkWidth, MetaVkGpu(this))
    override fun vkSetup() = scene.setup()
    override fun vkRender(frame: FxGlFrame): Boolean = scene.render(frame)
    override fun vkRelease() = scene.release()
}

/** 选了 Vulkan：先试 Vulkan，建不起来或中途坏了就换回 OpenGL ES。 */
private class MetaphorAutoRenderer(private val env: FxEnv) : FxRenderer {
    private var vk: MetaphorVkRenderer? = MetaphorVkRenderer(env)
    private var gl: MetaphorRenderer? = null

    override val animatesWhenPaused: Boolean get() = true

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val v = vk
        if (v != null && v.broken) {
            v.release()
            vk = null
        }
        val current: FxRenderer = vk ?: gl ?: MetaphorRenderer(env).also { gl = it }
        current.draw(canvas, frame)
    }

    override fun release() {
        vk?.release()
        gl?.release()
        vk = null
        gl = null
    }
}

private fun createMetaphor(env: FxEnv): FxRenderer =
    if (!env.preview && env.tuning.string("backend") == "vulkan" && FxVkNative.loaded) MetaphorAutoRenderer(env) else MetaphorRenderer(env)
