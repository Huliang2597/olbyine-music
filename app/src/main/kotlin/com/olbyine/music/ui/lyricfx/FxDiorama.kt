package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.opengl.GLES30
import java.nio.FloatBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.exp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// 镜台：移植自 folia-major visualizer/diorama（AGPL-3.0）。
// 一首歌一条走廊：宿主换歌时整个渲染器重建，所以没有上游换歌时的一镜到底转场。
// 节拍涟漪用三段频带的起音检测代替 beat_this；逐字跳拍跟播放器的实时节拍（特别重的一拍当小节首拍，跳得更高）。
// 主题色不做阻尼（换主题渲染器重建）。句子的文字栅格在后台线程生成，并预取下一句。

private val DIORAMA_SETTINGS = listOf(
    FxSettingGroup("镜头", listOf(
        FxSetting.Slider("cameraSpeed", "镜头速度", 1f, .55f, 1.85f, .05f),
        FxSetting.Slider("motionAmount", "运动幅度", 1f, .4f, 1.6f, .05f),
        FxSetting.Slider("audioReactivity", "点云音频响应", 1f, 0f, 1.5f, .05f),
    )),
    FxSettingGroup("点云几何", listOf(
        FxSetting.Toggle("geometryEnabled", "点云几何", true),
        FxSetting.Choice("geometryMode", "几何形态", "clouds", listOf("clouds" to "点云", "corridor" to "长廊"),
            hint = "点云：每句旁边摆几块点阵几何；长廊：沿镜头路径的一条点阵隧道"),
        FxSetting.Toggle("strands", "点云立方体", true),
        FxSetting.Toggle("blobs", "点云圆柱体", true),
        FxSetting.Toggle("ribbons", "三角晶体", true),
        FxSetting.Toggle("rings", "点云圆环", true),
        FxSetting.Slider("particleDensity", "点云密度", 576f, DIO_PARTICLE_DENSITY_MIN.toFloat(), DIO_PARTICLE_DENSITY_MAX.toFloat(), DIO_PARTICLE_DENSITY_STEP.toFloat()),
        FxSetting.Slider("particleScale", "点云整体体积", 1f, .65f, 1.6f, .05f),
        FxSetting.Toggle("particleGlowEnabled", "点云整体辉光", true),
        FxSetting.Slider("particleGlowIntensity", "辉光强度", .65f, .1f, 1.5f, .05f),
    )),
    FxSettingGroup("背景粒子", listOf(
        FxSetting.Toggle("showParticles", "背景粒子", true),
        FxSetting.Slider("backgroundParticleCircumference", "圆周密度", 28f, 4f, 48f, 2f),
        FxSetting.Slider("backgroundParticleRadial", "径向密度", 2f, 1f, 4f, 1f),
    )),
    FxSettingGroup("跟唱", listOf(
        FxSetting.Toggle("glowEnabled", "普通辉光跟唱", true),
        FxSetting.Slider("glowIntensity", "辉光强度", 1f, .1f, 1.5f, .05f),
        FxSetting.Toggle("soulEnabled", "灵魂出窍跟唱", true),
        FxSetting.Slider("soulIntensity", "出窍强度", 1f, .1f, 1.5f, .05f),
        FxSetting.Toggle("soulActiveEnabled", "当前字出窍", false, hint = "正在唱的字也叠一层虚影；关掉时只有唱完的字飞出"),
        FxSetting.Toggle("gradientEnabled", "渐变跟唱", false),
        FxSetting.Slider("gradientIntensity", "渐变强度", 1f, .1f, 1.5f, .05f),
        FxSetting.Toggle("keywordColoringEnabled", "关键字着色", true),
        FxSetting.Toggle("beatHop", "逐字跳拍", false, hint = "正在唱的字每拍往上跳一下，重拍跳得更高，随节拍衰减落回；上游跟智能动感模式的离线节拍，这里用实时节拍"),
    )),
)

internal val DioramaStyle = FxStyle(
    id = "diorama",
    label = "镜台",
    description = "点阵化的文字在 3D 空间里穿行，镜头跟着歌词运镜",
    order = 97,
    previewSeed = "diorama",
    glyph = FxGlyphs.DIORAMA,
    settings = DIORAMA_SETTINGS + FX_BACKEND_GROUP,
    quickControls = listOf("geometryMode", "showParticles"),
    create = { env -> fxGpuRenderer(env) { vk -> DioramaRenderer(env, vk) } },
)

private class DioTuning(t: FxTuning) {
    val cameraSpeed = t.float("cameraSpeed")
    val motionAmount = t.float("motionAmount")
    val audioReactivity = t.float("audioReactivity")
    val vis = DioVisibility(t.bool("geometryEnabled"), t.string("geometryMode") == "corridor", t.bool("strands"), t.bool("blobs"), t.bool("ribbons"), t.bool("rings"))
    val density = t.float("particleDensity").roundToInt()
    val particleScale = t.float("particleScale")
    val particleGlow = if (t.bool("particleGlowEnabled")) t.float("particleGlowIntensity") else 0f
    val showParticles = t.bool("showParticles")
    val circumference = (t.float("backgroundParticleCircumference").roundToInt() / 2 * 2).coerceIn(4, 48)
    val radial = t.float("backgroundParticleRadial").roundToInt().coerceIn(1, 4)
    val glow = if (t.bool("glowEnabled")) t.float("glowIntensity") else 0f
    val soul = if (t.bool("soulEnabled")) t.float("soulIntensity") else 0f
    val soulActive = t.bool("soulEnabled") && t.bool("soulActiveEnabled")
    val gradient = if (t.bool("gradientEnabled")) t.float("gradientIntensity") else 0f
    val keywords = t.bool("keywordColoringEnabled")
}

// ---- 文字平面 / 尘埃点着色器 ----

private const val SRGB_FN = """
vec3 toSrgb(vec3 c) {
    vec3 s = max(c, vec3(0.0));
    return mix(pow(s, vec3(0.41666)) * 1.055 - vec3(0.055), s * 12.92, vec3(lessThanEqual(s, vec3(0.0031308))));
}
"""

private const val TEXT_VS = """
attribute vec2 aCorner;
uniform mat4 uModel;
uniform mat4 uView;
uniform mat4 uProj;
uniform vec2 uSize;
uniform vec4 uLocal;
varying vec2 vUv;
varying float vDepth;
void main() {
    vec3 local = vec3(aCorner * uSize * uLocal.w + uLocal.xy, uLocal.z);
    vec4 mv = uView * (uModel * vec4(local, 1.0));
    vDepth = -mv.z;
    vUv = vec2(aCorner.x + 0.5, 0.5 - aCorner.y);
    gl_Position = uProj * mv;
}
"""

private const val TEXT_FS = """
precision mediump float;
uniform sampler2D uTex;
uniform vec3 uColor;
uniform float uOpacity;
uniform vec3 uFog;
uniform vec2 uFogRange;
varying vec2 vUv;
varying float vDepth;
$SRGB_FN
void main() {
    float a = texture2D(uTex, vUv).a * uOpacity;
    if (a < 0.002) discard;
    float f = smoothstep(uFogRange.x, uFogRange.y, vDepth);
    vec3 c = mix(toSrgb(uColor), toSrgb(uFog), f);
    gl_FragColor = vec4(c * a, a);
}
"""

private const val MOTE_VS = """
attribute vec3 aPos;
uniform mat4 uView;
uniform mat4 uProj;
uniform vec3 uOffset;
uniform float uSize;
uniform float uScale;
varying float vDepth;
void main() {
    vec4 mv = uView * vec4(aPos + uOffset, 1.0);
    vDepth = -mv.z;
    gl_PointSize = max(1.0, uSize * (uScale / max(-mv.z, 0.001)));
    gl_Position = uProj * mv;
}
"""

private const val MOTE_FS = """
precision mediump float;
uniform vec3 uColor;
uniform float uOpacity;
uniform vec3 uFog;
uniform vec2 uFogRange;
varying float vDepth;
$SRGB_FN
void main() {
    float f = smoothstep(uFogRange.x, uFogRange.y, vDepth);
    vec3 c = mix(toSrgb(uColor), toSrgb(uFog), f);
    gl_FragColor = vec4(c * uOpacity, uOpacity);
}
"""

private class DioTex(val id: Int)

private fun uploadDioTex(bmp: Bitmap): DioTex {
    val id = GlKit.gen(gx::glGenTextures)
    gx.glBindTexture(GLES30.GL_TEXTURE_2D, id)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    gx.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
    gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
    bmp.recycle()
    return DioTex(id)
}

private fun deleteDioTex(t: DioTex) { gx.glDeleteTextures(1, intArrayOf(t.id), 0) }

/** 邻句：整句一张图。 */
private class DioLineTex(val tex: DioTex, val widthPx: Int, val heightPx: Int, val advancePx: Float, val fontPx: Float)

/** 当前句的一个单元：原字 + 辉光两张图。 */
private class DioUnitTex(val base: DioTex, val glow: DioTex, val centerX: Float, val width: Float, val height: Float)

private class DioActive(
    val index: Int, val units: List<DioUnit>, val tex: List<DioUnitTex>, val lineWidth: Float,
    val keyword: Array<FloatArray?>,
) {
    val light = FloatArray(units.size)
    val soul = FloatArray(units.size)
}

private class DioramaRenderer(env: FxEnv, vulkan: Boolean = false) : FxGlRenderer(env, min(1f, 2f / max(1f, env.density)), vulkan) {
    private val tu = DioTuning(env.tuning)
    private val lines = env.lines
    private val seed: String? = env.song.seed
    private val frames = buildDioramaPath(lines.size, seed)
    private val motion = dioMotionParams(tu.motionAmount, tu.cameraSpeed, tu.audioReactivity, env.theme.intensity)
    private val camera = DioramaCamera(seed)
    /** 栅格只在后台线程上用（预览时在 GL 线程上同步用）。 */
    private val raster = DioTextRasterizer(FxFonts.typeface(env.theme.fontStyle, env.theme.fontWeight))
    private val rasterExec: ExecutorService? = if (env.preview) null else Executors.newSingleThreadExecutor { r -> Thread(r, "diorama-raster").apply { isDaemon = true } }
    private val pendingLines = HashMap<Int, Future<DioRaster?>>()
    private val pendingActive = HashMap<Int, Future<DioActiveLayout?>>()
    private val aspect = glWidth.toFloat() / glHeight

    // 主题色（线性）。渲染器随主题重建，所以上游的颜色阻尼在这里恒等于目标色。
    private val primary = argbToLinear(env.theme.primary)
    private val accent = argbToLinear(env.theme.accent)
    private val secondary = argbToLinear(env.theme.secondary)
    private val bg = argbToLinear(env.theme.background)
    private val pPrimary = adaptDioColor(primary, bg, 4.6f)
    private val pAccent = adaptDioColor(accent, bg, 4.1f)
    private val pSecondary = adaptDioColor(secondary, bg, 4.6f)
    private val moteColor = FloatArray(3) { secondary[it] + (accent[it] - secondary[it]) * .3f }
    private val sungTint = FloatArray(3)
    private val gradDeep = FloatArray(3)

    // 时钟与包络
    private var lastWall = -1.0
    private var startWall = -1.0
    private var activeWall = 0.0
    private var trebleEnv = 0f
    private var powerEnv = 0f

    // 矩阵
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)

    // GL
    private var progText = 0; private var progMote = 0; private var progParticle = 0
    private var quadBuf = 0; private var moteBuf = 0; private var particleBuf = 0
    private lateinit var uText: Map<String, Int>
    private lateinit var uMote: Map<String, Int>
    private lateinit var uPart: Map<String, Int>
    private var aTextCorner = 0; private var aMotePos = 0
    private val aPart = IntArray(7)

    // 尘埃
    private val motes = FloatArray(DIO_MOTE_WINDOW * tu.circumference * tu.radial * 3)
    private val moteWritten = IntArray(DIO_MOTE_WINDOW) { Int.MIN_VALUE }
    private val moteFb: FloatBuffer = GlKit.floats(motes.size)

    // 文字
    private val lineCache = HashMap<Int, DioLineTex?>()
    private var active: DioActive? = null
    private var activeLineWidth = 0f
    private val camLines = HashMap<Int, DioCamLine>()

    // 点云
    private var particleKey = ""
    private var particleCount = 0
    private var waveNumberMax = 8f
    private val trackers = Array(3) { DioBandTracker() }
    private val ripples = DioRipplePool()
    private val elastic = DioElastic()
    private var flowTime = 0f
    private var prevPlayback = Float.NaN

    override fun glSetup() {
        progText = gx.program(TEXT_VS, TEXT_FS)
        progMote = gx.program(MOTE_VS, MOTE_FS)
        progParticle = gx.program(DIO_PARTICLE_VS, DIO_PARTICLE_FS)
        uText = uniforms(progText, "uModel", "uView", "uProj", "uSize", "uLocal", "uTex", "uColor", "uOpacity", "uFog", "uFogRange")
        uMote = uniforms(progMote, "uView", "uProj", "uOffset", "uSize", "uScale", "uColor", "uOpacity", "uFog", "uFogRange")
        uPart = uniforms(progParticle, "uView", "uProj", "uCamPos", "uTime", "uCorridor", "uAmplitude", "uMaxSwell", "uWaveNumberMax", "uDetail",
            "uRippleSource", "uRippleShape", "uOffsetGain", "uFlow", "uPulse", "uSpectralCentroid", "uViewportHeight", "uSizeBase", "uSizeGain",
            "uGlow", "uGlowPass", "uPrimaryColor", "uAccentColor", "uSecondaryColor")
        aTextCorner = gx.glGetAttribLocation(progText, "aCorner")
        aMotePos = gx.glGetAttribLocation(progMote, "aPos")
        listOf("aPos", "aNormal", "aAnchor", "aScale", "aPhase", "aStyle", "aWave").forEachIndexed { i, n -> aPart[i] = gx.glGetAttribLocation(progParticle, n) }

        quadBuf = GlKit.gen(gx::glGenBuffers)
        val quad = GlKit.floats(8).apply { put(floatArrayOf(-.5f, -.5f, .5f, -.5f, -.5f, .5f, .5f, .5f)); flip() }
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, 32, quad, GLES30.GL_STATIC_DRAW)
        moteBuf = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, moteBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, motes.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        particleBuf = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        M4.perspective(proj, DIO_FOV, aspect, .1f, 1000f)
    }

    private fun uniforms(p: Int, vararg names: String) = names.associateWith { gx.glGetUniformLocation(p, it) }

    override fun animatesStill(frame: FxGlFrame) = !frame.paused || frame.wallTime - activeWall < 4.0 || pendingLines.isNotEmpty() || pendingActive.isNotEmpty()

    override fun glRender(frame: FxGlFrame) {
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (lines.isEmpty() || frames.isEmpty()) return
        val wall = frame.wallTime
        if (startWall < 0) startWall = wall
        val dt = if (lastWall < 0) 1 / 60f else (wall - lastWall).toFloat().coerceIn(0f, .1f)
        lastWall = wall
        if (!frame.paused) activeWall = wall
        val clock = (wall - startWall).toFloat()
        val now = frame.time.toFloat()
        val li = frame.lineIndex.coerceIn(0, lines.size - 1)
        frameBass = frame.bass; frameMid = frame.mid; frameTreble = frame.treble
        frameBeat = frame.beat; framePaused = frame.paused

        // 音频包络（上游 0..255 / 255 已是 0..1）
        val audioK = motion.audioLevel
        trebleEnv = stepEnvelope(trebleEnv, min(1f, frame.treble) * audioK, 14f, 3.2f, dt)
        powerEnv = stepEnvelope(powerEnv, min(1f, frame.power) * audioK, 18f, 3.5f, dt)

        // 镜头
        camera.update(camLine(li), now, dt, aspect, activeLineWidth, motion)
        M4.view(view, camera.position, camera.orientation)

        gx.glDisable(GLES30.GL_DEPTH_TEST)
        gx.glEnable(GLES30.GL_BLEND)

        if (tu.showParticles) drawMotes(li, clock)
        drawNeighborLines(li)
        drawParticles(li, now, dt)
        drawActive(li, now, dt, clock)

        gx.glDisable(GLES30.GL_BLEND)
    }

    private fun camLine(i: Int): DioCamLine = camLines.getOrPut(i) {
        if (camLines.size > 16) camLines.keys.filter { abs(it - i) > 4 }.forEach { camLines.remove(it) }
        val line = lines[i]
        DioCamLine(
            frames[i], dioTextPlacement(i, seed, motion.weaveScale), dioShot(i, lines, seed, motion.subMode), i,
            line.start.toFloat(), line.renderEnd.toFloat(), lineGraphemes(line), isRtl(line.text),
        )
    }

    private fun isRtl(s: String) = s.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }

    private fun linePosition(i: Int, pl: DioPlacement): V3 = composeLocal(frames[i], pl.offsetR, pl.offsetU, 0f)

    // ---- 尘埃 ----

    private fun drawMotes(li: Int, clock: Float) {
        var dirty = false
        val last = lines.size - 1
        for (line in li - DIO_MOTE_LINES_BEHIND..li + DIO_MOTE_LINES_AHEAD) {
            val slot = moteSlot(line)
            if (moteWritten[slot] == line) continue
            val anchor = line.coerceIn(0, last)
            writeMoteLine(motes, extendFrame(frames[anchor], line - anchor), line, tu.circumference, tu.radial, seed)
            moteWritten[slot] = line
            dirty = true
        }
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, moteBuf)
        if (dirty) {
            moteFb.clear(); moteFb.put(motes); moteFb.flip()
            gx.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, motes.size * 4, moteFb)
        }
        gx.glUseProgram(progMote)
        val u = uMote
        gx.glUniformMatrix4fv(u.getValue("uView"), 1, false, view, 0)
        gx.glUniformMatrix4fv(u.getValue("uProj"), 1, false, proj, 0)
        gx.glUniform3f(u.getValue("uOffset"), sin(clock * .17f) * .12f, sin(clock * .11f + 1.7f) * .09f, cos(clock * .13f) * .12f)
        gx.glUniform1f(u.getValue("uSize"), .03f * (1 + .42f * trebleEnv))
        gx.glUniform1f(u.getValue("uScale"), glHeight / 2f)
        gx.glUniform3fv(u.getValue("uColor"), 1, moteColor, 0)
        gx.glUniform1f(u.getValue("uOpacity"), .16f + .18f * powerEnv)
        gx.glUniform3fv(u.getValue("uFog"), 1, bg, 0)
        gx.glUniform2f(u.getValue("uFogRange"), DIO_FOG_NEAR, DIO_FOG_FAR)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        gx.glEnableVertexAttribArray(aMotePos)
        gx.glVertexAttribPointer(aMotePos, 3, GLES30.GL_FLOAT, false, 12, 0)
        gx.glDrawArrays(GLES30.GL_POINTS, 0, motes.size / 3)
        gx.glDisableVertexAttribArray(aMotePos)
    }

    // ---- 文字 ----

    private fun beginText(): Map<String, Int> {
        gx.glUseProgram(progText)
        val u = uText
        gx.glUniformMatrix4fv(u.getValue("uView"), 1, false, view, 0)
        gx.glUniformMatrix4fv(u.getValue("uProj"), 1, false, proj, 0)
        gx.glUniform1i(u.getValue("uTex"), 0)
        gx.glUniform3fv(u.getValue("uFog"), 1, bg, 0)
        gx.glUniform2f(u.getValue("uFogRange"), DIO_FOG_NEAR, DIO_FOG_FAR)
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadBuf)
        gx.glEnableVertexAttribArray(aTextCorner)
        gx.glVertexAttribPointer(aTextCorner, 2, GLES30.GL_FLOAT, false, 8, 0)
        return u
    }

    private fun textQuad(u: Map<String, Int>, tex: DioTex, w: Float, h: Float, x: Float, y: Float, z: Float, swell: Float, color: FloatArray, opacity: Float) {
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex.id)
        gx.glUniform2f(u.getValue("uSize"), w, h)
        gx.glUniform4f(u.getValue("uLocal"), x, y, z, swell)
        gx.glUniform3fv(u.getValue("uColor"), 1, color, 0)
        gx.glUniform1f(u.getValue("uOpacity"), opacity)
        gx.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun lineTex(i: Int): DioLineTex? {
        if (lineCache.containsKey(i)) return lineCache[i]
        val text = lines[i].text
        val r: DioRaster? = if (text.isBlank()) null else {
            val exec = rasterExec
            if (exec == null) raster.line(text) else {
                val f = pendingLines.getOrPut(i) { exec.submit<DioRaster?> { raster.line(text) } }
                if (!f.isDone) return null
                pendingLines.remove(i)
                runCatching { f.get() }.getOrNull() ?: return null
            }
        }
        val t = r?.let { DioLineTex(uploadDioTex(it.bitmap), it.widthPx, it.heightPx, it.advancePx, it.fontPx) }
        lineCache[i] = t
        return t
    }

    private fun discardPending(keep: (Int) -> Boolean) {
        for (map in listOf<HashMap<Int, out Future<*>>>(pendingLines, pendingActive)) {
            val it = map.entries.iterator()
            while (it.hasNext()) {
                val (k, f) = it.next()
                if (keep(k)) continue
                f.cancel(false)
                if (f.isDone && !f.isCancelled) recycleRaster(runCatching { f.get() }.getOrNull())
                it.remove()
            }
        }
    }

    private fun recycleRaster(r: Any?) {
        when (r) {
            is DioRaster -> r.bitmap.recycle()
            is DioActiveLayout -> r.units.forEach { it.raster.base.bitmap.recycle(); it.raster.glow.bitmap.recycle() }
        }
    }

    private fun activeLayout(li: Int): Future<DioActiveLayout?>? {
        val exec = rasterExec ?: return null
        val line = lines.getOrNull(li) ?: return null
        if (line.text.isBlank()) return null
        return pendingActive.getOrPut(li) { exec.submit<DioActiveLayout?> { layoutDioUnits(line, splitDioUnits(line, lineGraphemes(line)), raster) } }
    }

    private class NeighborDraw(val i: Int, val pos: V3, val q: Quat, val fit: Float, val tex: DioLineTex, val opacity: Float, val color: FloatArray, val dist: Float)

    private fun drawNeighborLines(li: Int) {
        val first = max(0, li - DIO_LINES_BEHIND); val last = min(lines.size - 1, li + DIO_LINES_AHEAD)
        lineCache.keys.filter { it < first || it > last }.forEach { k -> lineCache.remove(k)?.let { deleteDioTex(it.tex) } }
        discardPending { it in first..last }
        val draws = ArrayList<NeighborDraw>()
        for (i in first..last) {
            if (i == li) continue
            val offset = i - li
            val base = neighborLineOpacity(offset)
            if (base <= 0) continue
            val t = lineTex(i) ?: continue
            val pl = dioTextPlacement(i, seed, motion.weaveScale)
            val pos = linePosition(i, pl)
            val worldPerPx = DIO_LINE_FONT_SIZE / t.fontPx
            val fit = frameFitScale(t.advancePx * worldPerPx, DIO_HERO_DISTANCE, DIO_FOV, aspect) * pl.scale * env.fontScale
            val dist = pos.dist(camera.position)
            val opacity = base * textLife(dist)
            if (opacity <= .002f) continue
            draws += NeighborDraw(i, pos, frameQuaternion(frames[i], pl.roll, pl.yaw), fit, t, opacity, if (offset < 0) primary else secondary, dist)
        }
        if (draws.isEmpty()) return
        draws.sortByDescending { it.dist }
        val u = beginText()
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        for (d in draws) {
            M4.compose(model, d.pos, d.q, d.fit, d.fit, d.fit)
            gx.glUniformMatrix4fv(u.getValue("uModel"), 1, false, model, 0)
            val worldPerPx = DIO_LINE_FONT_SIZE / d.tex.fontPx
            textQuad(u, d.tex.tex, d.tex.widthPx * worldPerPx, d.tex.heightPx * worldPerPx, 0f, 0f, 0f, 1f, d.color, d.opacity)
        }
        gx.glDisableVertexAttribArray(aTextCorner)
    }

    private fun ensureActive(li: Int): DioActive? {
        activeLayout(li + 1) // 预取下一句
        active?.let { if (it.index == li) return it }
        val line = lines[li]
        val units = splitDioUnits(line, lineGraphemes(line))
        val made: DioActiveLayout? = if (rasterExec == null) {
            if (line.text.isBlank()) null else layoutDioUnits(line, units, raster)
        } else {
            val f = activeLayout(li)
            // 还没栅格好：这一帧先不画当前句（通常已经预取好，最多一两帧）
            if (f != null && !f.isDone) return null
            pendingActive.remove(li)
            f?.let { runCatching { it.get() }.getOrNull() }
        }
        val layout = made ?: run { dropActive(); return null }
        dropActive()
        hopUnit = -1
        val tex = layout.units.map { DioUnitTex(uploadDioTex(it.raster.base.bitmap), uploadDioTex(it.raster.glow.bitmap), it.centerX, it.width, it.height) }
        val keyword = arrayOfNulls<FloatArray>(units.size)
        if (tu.keywords && env.theme.wordColors.isNotEmpty()) {
            val ranges = wordColorRanges(line.text, env.theme.wordColors)
            if (ranges.isNotEmpty()) {
                val adapted = HashMap<Int, FloatArray>()
                units.forEachIndexed { i, u ->
                    val c = ranges.colorAt(u.charStart, u.charEnd) ?: return@forEachIndexed
                    keyword[i] = adapted.getOrPut(c) { dioKeywordColor(argbToLinear(c), primary, accent, bg) }
                }
            }
        }
        return DioActive(li, units, tex, layout.lineWidth, keyword).also { active = it }
    }

    private fun dropActive() {
        active?.tex?.forEach { deleteDioTex(it.base); deleteDioTex(it.glow) }
        active = null
    }

    // 逐字跳拍（dioramaBeatRipples.ts 的 resolveDioramaLyricHop）
    private val hopOn = env.tuning.bool("beatHop") && !env.preview
    private var hopRaw = 0f
    private var hopBeat = 0f
    private var hopDown = 0f
    private var hopUnit = -1
    private var hopLast = -1e9f
    private var frameBeat = 0f
    private var framePaused = false

    private fun stepHop(a: DioActive, now: Float, dt: Float): Float {
        if (!hopOn) return 0f
        val raw = if (framePaused) 0f else frameBeat
        if (raw > .55f && hopRaw <= .55f && now - hopLast >= .2f) {
            hopLast = now
            if (raw > .85f) hopDown = min(1f, raw) else hopBeat = min(1f, raw / .85f)
            var picked = -1
            a.units.forEachIndexed { i, u -> if (u.start <= now) picked = i }
            hopUnit = picked
        }
        if (now < hopLast - .5f) hopLast = -1e9f
        hopRaw = raw
        hopBeat *= exp(-dt / .14f); hopDown *= exp(-dt / .18f)
        return min(.8f, hopBeat * .25f + hopDown * .4f)
    }

    private fun drawActive(li: Int, now: Float, dt: Float, clock: Float) {
        val a = ensureActive(li)
        if (a == null || a.units.isEmpty()) { activeLineWidth = 0f; return }
        val pl = dioTextPlacement(li, seed, motion.weaveScale)
        val pos = linePosition(li, pl)
        val fit = frameFitScale(a.lineWidth, DIO_HERO_DISTANCE, DIO_FOV, aspect) * pl.scale * env.fontScale
        activeLineWidth = a.lineWidth * fit
        val life = textLife(pos.dist(camera.position))
        val breath = .9f + .1f * sin(clock * 1.9f)
        M4.compose(model, pos, frameQuaternion(frames[li], pl.roll, pl.yaw), fit, fit, fit)

        // 唱过的颜色：accent 和 primary 太近时往中性灰推开
        val sep = abs(accent[0] - primary[0]) + abs(accent[1] - primary[1]) + abs(accent[2] - primary[2])
        accent.copyInto(sungTint)
        if (sep < .4f) {
            val deficit = 1 - sep / .4f
            val pl0 = (primary[0] + primary[1] + primary[2]) / 3; val al = (accent[0] + accent[1] + accent[2]) / 3
            val target = if (pl0 > .5f) al * (1 - .5f * deficit) else al + (1 - al) * .55f * deficit
            for (k in 0..2) sungTint[k] += (target - sungTint[k]) * deficit
        }
        val gradStrength = min(1.5f, tu.gradient)
        val gradHot = ((gradStrength - .1f) / 1.4f).coerceIn(0f, 1f)
        for (k in 0..2) gradDeep[k] = sungTint[k] * (.8f - .18f * gradHot)

        val n = a.units.size
        val baseColor = Array(n) { FloatArray(3) }
        val baseOp = FloatArray(n); val glowOp = FloatArray(n); val soulOp = FloatArray(n); val soulLift = FloatArray(n); val soulSwell = FloatArray(n)
        for (i in 0 until n) {
            val unit = a.units[i]
            val isCurrent = now >= unit.start && now < unit.end
            val sung = now >= unit.end
            val span = max(unit.end - unit.start, .001f)
            val sungMix = if (sung) 1f else if (isCurrent) dClamp01((now - unit.start) / span) else 0f
            a.light[i] = stepEnvelope(a.light[i], if (isCurrent) 1f else 0f, 14f, 4.5f, dt)
            val ge = gradientEnergy(now, unit.start, unit.end) * gradStrength
            baseOp[i] = min(1f, (DIO_UNSUNG_UNIT_OPACITY + (DIO_ACTIVE_LINE_OPACITY - DIO_UNSUNG_UNIT_OPACITY) * sungMix + .08f * min(1f, ge)) * life)
            val target = a.keyword[i] ?: if (tu.gradient > 0) gradDeep else sungTint
            val progress = dClamp01(if (tu.gradient > 0) ge else a.light[i] * 1.15f)
            for (k in 0..2) baseColor[i][k] = primary[k] + (target[k] - primary[k]) * progress
            val glowLevel = a.light[i] * life * breath * (.6f + .4f * powerEnv) * min(1.5f, tu.glow)
            glowOp[i] = if (glowLevel > .012f) min(1f, DIO_UNIT_GLOW_MAX_OPACITY * glowLevel) else 0f
            a.soul[i] = stepEnvelope(a.soul[i], if (isCurrent) 1f else 0f, 12f, 2.2f, dt)
            val soulStrength = min(1.5f, tu.soul)
            val flight = if (sung) dSmooth01(dClamp01((now - unit.end) / DIO_SOUL_HANDOFF_SECONDS)) else 0f
            val onGlyph = (1 - flight) * (if (tu.soulActive) soulStrength else 0f)
            val flown = flight * soulStrength
            val so = min(1f, DIO_SOUL_MAX_OPACITY * life * a.soul[i] * (onGlyph + flown))
            soulOp[i] = if (so > .015f) so else 0f
            soulLift[i] = DIO_LINE_FONT_SIZE * (DIO_SOUL_ACTIVE_LIFT_EM * onGlyph + DIO_SOUL_DETACH_LIFT_EM * flown)
            soulSwell[i] = 1 + DIO_SOUL_ACTIVE_SWELL * onGlyph + DIO_SOUL_DETACH_SWELL * flown
        }

        // 跳拍：被选中的那个单元三层一起往上抬（高度按单元高）
        val hop = stepHop(a, now, dt)
        fun lift(i: Int) = if (i == hopUnit && hop > 0f) hop * a.tex[i].height else 0f
        val u = beginText()
        gx.glUniformMatrix4fv(u.getValue("uModel"), 1, false, model, 0)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        for (i in 0 until n) if (glowOp[i] > 0) { val t = a.tex[i]; textQuad(u, t.glow, t.width, t.height, t.centerX, lift(i), -.01f, 1f, baseColor[i], glowOp[i]) }
        for (i in 0 until n) if (soulOp[i] > 0) { val t = a.tex[i]; textQuad(u, t.base, t.width, t.height, t.centerX, soulLift[i] + lift(i), -.005f, soulSwell[i], baseColor[i], soulOp[i]) }
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        for (i in 0 until n) { val t = a.tex[i]; textQuad(u, t.base, t.width, t.height, t.centerX, lift(i), 0f, 1f, baseColor[i], baseOp[i]) }
        gx.glDisableVertexAttribArray(aTextCorner)
    }

    // ---- 点云 ----

    private fun rebuildParticles(li: Int) {
        val vis = tu.vis
        if (!vis.enabled) { particleCount = 0; particleKey = "off"; return }
        val key = if (vis.corridor) "c$li" else {
            val first = max(0, li - DIO_LINES_BEHIND); val last = min(lines.size - 1, li + DIO_LINES_AHEAD)
            "k$first-$last"
        }
        if (key == particleKey) return
        particleKey = key
        val data = if (vis.corridor) buildDioCorridorData(buildDioCorridorWindow(frames, li), tu.density) else {
            val first = max(0, li - DIO_LINES_BEHIND); val last = min(lines.size - 1, li + DIO_LINES_AHEAD)
            buildDioCloudData(buildDioClusters(first..last, frames, lines, seed, motion, vis, tu.particleScale), tu.density)
        }
        particleCount = data.pointCount
        waveNumberMax = dioWaveNumberMax(data.spacing)
        if (particleCount == 0) return
        val fb = GlKit.floats(data.buffer.size).apply { put(data.buffer); flip() }
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, data.buffer.size * 4, fb, GLES30.GL_STATIC_DRAW)
    }

    private fun drawParticles(li: Int, now: Float, dt: Float) {
        rebuildParticles(li)
        val corridor = tu.vis.corridor
        // 包络照跑（即使暂时没有点）：上游的音频跟踪也不看几何在不在
        val bass = stepDioBand(trackers[0], frame0(frameBass), dt)
        val mid = stepDioBand(trackers[1], frame0(frameMid), dt)
        val treble = stepDioBand(trackers[2], frame0(frameTreble), dt)
        val gain = max(0f, motion.audioLevel)
        val playback = max(0f, now)
        val delta = if (prevPlayback.isNaN()) 0f else playback - prevPlayback
        if (prevPlayback.isNaN() || delta < -.05f || delta > .5f) { flowTime = playback * .28f; ripples.reset() }
        else if (delta > 0) flowTime += delta * dioFlowSpeed(bass)
        prevPlayback = playback
        val readHeadAlong = li * (DIO_STEP_DISTANCE / DIO_CORRIDOR_RADIUS)
        if (gain > .001f) arrayOf(bass, mid, treble).forEachIndexed { i, s -> if (s.onset) ripples.spawn(i, s.transient, flowTime, corridor, readHeadAlong) }
        val pulse = stepDioElastic(elastic, dioPulseTarget(dioClusterPulse(bass, mid), gain, corridor), dt)
        if (particleCount == 0) return

        gx.glUseProgram(progParticle)
        val u = uPart
        gx.glUniformMatrix4fv(u.getValue("uView"), 1, false, view, 0)
        gx.glUniformMatrix4fv(u.getValue("uProj"), 1, false, proj, 0)
        gx.glUniform3f(u.getValue("uCamPos"), camera.position.x, camera.position.y, camera.position.z)
        gx.glUniform1f(u.getValue("uTime"), flowTime)
        gx.glUniform1f(u.getValue("uCorridor"), if (corridor) 1f else 0f)
        gx.glUniform1f(u.getValue("uAmplitude"), gain * (if (corridor) min(.45f, .1f + bass.sustained * .18f + mid.sustained * .08f) else .34f))
        gx.glUniform1f(u.getValue("uMaxSwell"), .85f * (if (corridor) .45f else .34f))
        gx.glUniform1f(u.getValue("uWaveNumberMax"), waveNumberMax)
        gx.glUniform1f(u.getValue("uDetail"), min(1f, treble.sustained * gain))
        gx.glUniform4fv(u.getValue("uRippleSource"), DIO_RIPPLE_COUNT, ripples.sources, 0)
        gx.glUniform4fv(u.getValue("uRippleShape"), DIO_RIPPLE_COUNT, ripples.shapes, 0)
        gx.glUniform1f(u.getValue("uOffsetGain"), mid.sustained * gain)
        gx.glUniform1f(u.getValue("uFlow"), if (corridor) 1f else 0f)
        gx.glUniform1f(u.getValue("uPulse"), pulse)
        gx.glUniform1f(u.getValue("uSpectralCentroid"), min(1f, .2f + treble.sustained * .8f))
        gx.glUniform1f(u.getValue("uViewportHeight"), glHeight.toFloat())
        gx.glUniform1f(u.getValue("uSizeBase"), if (corridor) .072f else .05f)
        gx.glUniform1f(u.getValue("uSizeGain"), if (corridor) .34f else .3f)
        gx.glUniform3fv(u.getValue("uPrimaryColor"), 1, pPrimary, 0)
        gx.glUniform3fv(u.getValue("uAccentColor"), 1, pAccent, 0)
        gx.glUniform3fv(u.getValue("uSecondaryColor"), 1, pSecondary, 0)

        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleBuf)
        val stride = DIO_PARTICLE_STRIDE * 4
        val sizes = intArrayOf(3, 3, 3, 3, 1, 3, 2)
        var off = 0
        for (k in 0 until 7) {
            val loc = aPart[k]
            if (loc >= 0) {
                gx.glEnableVertexAttribArray(loc)
                gx.glVertexAttribPointer(loc, sizes[k], GLES30.GL_FLOAT, false, stride, off * 4)
            }
            off += sizes[k]
        }
        if (tu.particleGlow > 0f) {
            gx.glUniform1f(u.getValue("uGlow"), tu.particleGlow)
            gx.glUniform1f(u.getValue("uGlowPass"), 1f)
            gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
            gx.glDrawArrays(GLES30.GL_POINTS, 0, particleCount)
        }
        gx.glUniform1f(u.getValue("uGlow"), 0f)
        gx.glUniform1f(u.getValue("uGlowPass"), 0f)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        gx.glDrawArrays(GLES30.GL_POINTS, 0, particleCount)
        for (k in 0 until 7) if (aPart[k] >= 0) gx.glDisableVertexAttribArray(aPart[k])
    }

    // 这一帧的频带（glRender 开头写入）
    private var frameBass = 0f; private var frameMid = 0f; private var frameTreble = 0f
    private fun frame0(v: Float) = v.coerceIn(0f, 1f)

    override fun glRelease() {
        lineCache.values.forEach { it?.let { t -> deleteDioTex(t.tex) } }
        lineCache.clear()
        dropActive()
        rasterExec?.shutdownNow()
        discardPending { false }
        gx.glDeleteBuffers(3, intArrayOf(quadBuf, moteBuf, particleBuf), 0)
        gx.glDeleteProgram(progText); gx.glDeleteProgram(progMote); gx.glDeleteProgram(progParticle)
    }
}

/** 关键字颜色：先和 primary 拉开，再保证在背景上读得清（dioramaKeywordColor.ts）。 */
private fun dioKeywordColor(keyword: FloatArray, primary: FloatArray, accent: FloatArray, bg: FloatArray): FloatArray {
    fun lerp(a: FloatArray, b: FloatArray, t: Float) = FloatArray(3) { a[it] + (b[it] - a[it]) * t }
    fun nudge(c: FloatArray, target: FloatArray, minimum: Float, measure: (FloatArray) -> Float): FloatArray {
        if (measure(c) >= minimum) return c.copyOf()
        var lo = 0f; var hi = 1f
        repeat(10) { val m = (lo + hi) * .5f; if (measure(lerp(c, target, m)) >= minimum) hi = m else lo = m }
        return lerp(c, target, hi)
    }
    fun lum(c: FloatArray) = .2126f * c[0] + .7152f * c[1] + .0722f * c[2]
    fun shownContrast(c: FloatArray): Float {
        val shown = FloatArray(3) { srgbToLinear(linearToSrgb(c[it]) * DIO_ACTIVE_LINE_OPACITY + linearToSrgb(bg[it]) * (1 - DIO_ACTIVE_LINE_OPACITY)) }
        val a = lum(shown); val b = lum(bg)
        return (max(a, b) + .05f) / (min(a, b) + .05f)
    }
    val separated = nudge(keyword, accent, .4f) { abs(it[0] - primary[0]) + abs(it[1] - primary[1]) + abs(it[2] - primary[2]) }
    val light = floatArrayOf(1f, 1f, 1f)
    val d = srgbToLinear(5f / 255f)
    val dark = floatArrayOf(d, d, d)
    val pole = if (shownContrast(light) >= shownContrast(dark)) light else dark
    return nudge(separated, pole, 4.5f, ::shownContrast)
}

