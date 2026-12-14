// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 雾笺（nebbia）：雨夜车窗起了雾，歌词被手指一笔一笔写在雾上，水珠挂在玻璃上，窗外是流过的街景。
// 对应 folia-major visualizer/nebbia：nebbiaGl.ts、nebbiaBuildingCache.ts、nebbiaMaskGl.ts、nebbiaFogGl.ts、nebbiaNoiseTex.ts、
// nebbiaPrograms.ts、nebbiaSnowGl.ts、nebbiaFireflyGl.ts、nebbiaBehind.ts、createNebbiaRuntime.ts。着色器原样搬过来（NebbiaGlsl.kt）。
// 窗外三选一（雨夜街景 / 梦海流萤水族箱 / 共用背景透过雾），玻璃三选一（雨窗 / 凝露 / 融雪），两者分开选。
// 和上游不同的地方：上游的「疏雨轻车」「舞潮踏拍」跟离线分析的鼓点、节拍和人声分轨走，这里没有离线分析，
// 用播放器的实时节拍起拍代替（随鼓点颠簸、舞潮踏拍两个开关），雨点跟播放器的人声频段。
// 雨滴贴图不用上游的 PNG，按它的编码（RG = 折射取样坐标，A = 水珠形状）程序生成。
package com.olbyine.music.ui.lyricfx

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val NEBBIA_LAYOUT_LABELS = mapOf(
    "ribbon" to "横条", "lines2" to "两行错落", "lines3" to "三行错落", "cross" to "十字", "pillar" to "竖柱",
    "header" to "刊头", "badge" to "徽章", "columns" to "竖排几列", "orbit" to "环绕",
)
private val NEBBIA_SCENERY = listOf("spot", "buildings", "lights", "cars", "road")
private val NEBBIA_SCENERY_LABELS = mapOf("spot" to "聚光灯", "buildings" to "楼群", "lights" to "光斑", "cars" to "车灯", "road" to "马路")

internal val NebbiaStyle = FxStyle(
    id = "nebbia",
    label = "雾笺",
    description = "雨夜车窗起了雾，歌词被手指一笔一笔写在雾上；水珠挂在玻璃上，窗外街景流过",
    order = 96,
    previewSeed = "nebbia",
    glyph = FxGlyphs.NEBBIA,
    settings = listOf(
        FxSettingGroup("雾上写字", listOf(
            FxSetting.Toggle("appearWrite", "出现：手指书写", true),
            FxSetting.Toggle("appearFade", "出现：慢慢显现", true),
            FxSetting.Toggle("appearBreath", "出现：哈气后书写", false,
                hint = "书写的两种开着几种就每句随机挑一种；慢慢显现和书写一起开时，只用在来不及写完的句子上"),
            FxSetting.Toggle("fadeFog", "消失：慢慢起雾", true),
            FxSetting.Toggle("fadeFingers", "消失：手指抹掉", false, hint = "两种都开就每句随机"),
            FxSetting.Slider("jitter", "手写歪斜", .6f, 0f, 1.5f, .05f),
            FxSetting.Slider("warp", "手写变形", .6f, 0f, 1.5f, .05f),
            FxSetting.Slider("strokeWidth", "笔画粗细", .09f, .04f, .16f, .005f),
            FxSetting.Slider("writeSpeed", "书写速度", 1f, .4f, 2.5f, .05f),
            FxSetting.Slider("hold", "下一句开始后保持", 1.2f, 0f, 6f, .1f),
            FxSetting.Slider("refog", "重新起雾用时", 4f, .5f, 12f, .1f),
            FxSetting.Slider("doodle", "句尾涂鸦", .3f, 0f, 1f, .05f, hint = "没有 emoji 的句子，按这个概率在句尾顺手画个小图标"),
            FxSetting.Toggle("credits", "片尾写曲名和歌手", true, hint = "最后一句唱完后，在玻璃正中手写出曲名，下面写歌手"),
        )),
        FxSettingGroup("构图", NEBBIA_LAYOUTS.map { FxSetting.Toggle("layout_$it", NEBBIA_LAYOUT_LABELS.getValue(it), true) }),
        FxSettingGroup("车窗与街景", listOf(
            FxSetting.Slider("mist", "雾气浓度", .75f, .2f, 1f, .01f),
            FxSetting.Slider("busSpeed", "车速", 1f, 0f, 3f, .05f),
            FxSetting.Slider("neon", "霓虹", 1f, 0f, 2f, .05f),
            FxSetting.Slider("bump", "颠簸", 1f, 0f, 2.5f, .05f),
            FxSetting.Toggle("drumBumps", "随鼓点颠簸", false, hint = "车窗只在重拍上颠一下（不再随机颠簸）；上游用离线鼓点分析，这里用实时节拍"),
            FxSetting.Slider("spot", "聚光灯", .5f, 0f, 2f, .05f),
            FxSetting.Slider("spotX", "聚光灯位置", .8f, 0f, 1f, .01f),
            FxSetting.Slider("rainHit", "雨点打在玻璃上", 1f, 0f, 3f, .05f),
            FxSetting.Slider("rainBig", "吐字时的大雨点", 1f, 0f, 2f, .05f),
            FxSetting.Choice("rain", "窗外的雨", "slant", listOf("slant" to "斜着", "straight" to "竖直", "off" to "不下"),
                hint = "窗外的雨只在聚光灯的光柱里、玻璃擦干净的地方看得见；斜着落时随车速倾斜"),
        )),
        FxSettingGroup("窗外显示", NEBBIA_SCENERY.map { FxSetting.Toggle("scenery_$it", NEBBIA_SCENERY_LABELS.getValue(it), true) } + listOf(
            FxSetting.Choice("behind", "窗外", "night", listOf("night" to "雨夜街景", "aquarium" to "梦海流萤", "backdrop" to "背景"),
                hint = "雨夜街景、梦海流萤（水族箱），或者用共用背景：用背景时雾变成一层半透明的雾（日间主题是白雾、夜间主题是深色的雾），擦开的字透出后面的背景。" +
                    "水族箱里上面几项换个说法：聚光灯 = 水面打下来的光，楼群 = 礁石和水草，光斑 = 水草上的荧光粒子，车灯 = 大气泡，马路 = 沙底，窗外的雨 = 细气泡"),
            FxSetting.Slider("jellies", "水母数量", 16f, 0f, NEBBIA_MAX_JELLIES.toFloat(), 1f, hint = "只在梦海流萤里"),
            FxSetting.Slider("jellySize", "水母大小", 1f, .5f, 1.8f, .05f),
            FxSetting.Slider("bubbles", "气泡多少", .6f, 0f, 1f, .05f),
            FxSetting.Toggle("aquaBeat", "舞潮踏拍", false,
                hint = "跟着节拍：每拍水母伞盖收一下、往上窜一点，水草往一边摇一下再弹回来，沙底冒出一排大泡，聚光灯的光斑放大一下再缩回。上游用离线识别的节拍，这里用实时节拍"),
            FxSetting.Slider("aquaBeatStrength", "踏拍强度", 1f, 0f, 1.5f, .05f),
        )),
        FxSettingGroup("前面的玻璃", listOf(
            FxSetting.Choice("glass", "玻璃上的水", "rain", listOf("rain" to "雨窗", "dew" to "凝露", "snow" to "融雪"),
                hint = "雨窗：雾上挂着大大小小的水珠，下雨时雨点打在玻璃上；凝露：一层很密的细小冷凝水珠，一颗颗慢慢渗出来，还有萤火虫停在玻璃上；" +
                    "融雪：雪花打在玻璃上粘住，慢慢化成水珠挂在玻璃上，并得够大才往下滑；写字的手指经过时把雪抹开，窗外不下雨。玻璃和窗外分开选"),
            FxSetting.Slider("dew", "冷凝水珠多少", 1f, 0f, 1.5f, .05f),
            FxSetting.Slider("dewSize", "冷凝水珠大小", 1f, .5f, 2f, .05f),
            FxSetting.Slider("dewGlint", "冷凝水珠高光", 1f, 0f, 2f, .05f),
            FxSetting.Slider("snow", "雪多少", 1f, 0f, 3f, .05f),
            FxSetting.Slider("snowSize", "雪花大小", 1f, .5f, 2f, .05f),
            FxSetting.Slider("snowMelt", "雪化得多快", 1f, .25f, 3f, .05f),
        )),
        FX_BACKEND_GROUP,
    ),
    quickControls = listOf("behind", "glass", "rain", "credits"),
    backdrop = FxBackdrop.NONE,
    backdropFor = { t -> if (t.string("behind") == "backdrop") FxBackdrop.SHARED else FxBackdrop.NONE },
    create = { env -> fxGpuRenderer(env) { vk -> NebbiaRenderer(env, vk) } },
)

private fun nebbiaTuningOf(t: FxTuning): NebbiaTuning {
    fun pick(all: List<String>, prefix: String, fallback: List<String>) = all.filter { t.bool(prefix + it) }.ifEmpty { fallback }
    val appear = listOf("write" to "appearWrite", "fade" to "appearFade", "breath" to "appearBreath").filter { t.bool(it.second) }.map { it.first }
    val fade = listOf("fog" to "fadeFog", "fingers" to "fadeFingers").filter { t.bool(it.second) }.map { it.first }
    return NebbiaTuning(
        appear = appear.ifEmpty { listOf("write", "fade") },
        fade = fade.ifEmpty { listOf("fog") },
        layouts = pick(NEBBIA_LAYOUTS, "layout_", NEBBIA_LAYOUTS),
        scenery = NEBBIA_SCENERY.filter { t.bool("scenery_$it") }.toSet(),
        rain = t.string("rain").ifEmpty { "slant" },
        credits = t.bool("credits"),
        jitter = t.float("jitter"), warp = t.float("warp"), mist = t.float("mist"), hold = t.float("hold"), refog = t.float("refog"),
        strokeWidth = t.float("strokeWidth"), writeSpeed = t.float("writeSpeed"), busSpeed = t.float("busSpeed"), neon = t.float("neon"),
        spot = t.float("spot"), spotX = t.float("spotX"), rainHit = t.float("rainHit"), rainBig = t.float("rainBig"), bump = t.float("bump"),
        behind = t.string("behind").ifEmpty { "night" }, glass = t.string("glass").ifEmpty { "rain" },
        jellies = t.float("jellies"), jellySize = t.float("jellySize"), bubbles = t.float("bubbles"),
        dew = t.float("dew"), dewSize = t.float("dewSize"), dewGlint = t.float("dewGlint"),
        snow = t.float("snow"), snowSize = t.float("snowSize"), snowMelt = t.float("snowMelt"),
    )
}

// ---------------------------------------------------------------------------------------------
// 雨滴贴图：256×256，RG = 水珠里折射到的取样坐标（下半边是倒过来的透镜像，上半边收窄成尖顶），A = 水珠形状

private fun raindropSprite(): ByteBuffer {
    val n = 256
    val buf = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder())
    fun ss(a: Float, b: Float, x: Float) = nClamp((x - a) / (b - a)).let { it * it * (3 - 2 * it) }
    for (y in 0 until n) for (x in 0 until n) {
        val u = (x + .5f) / n; val v = (y + .5f) / n
        val k = ss(.2f, .56f, v)
        val r = .5f + (u - .5f) * k
        val g = if (v >= .5f) 1 - v else .5f + .057f * max(0f, 1 - ((v - .36f) / .17f).let { it * it })
        val a = 1 - ss(.08f, .42f, hypot(u - .5f, v - .5f))
        buf.put((r * 255).roundToInt().coerceIn(0, 255).toByte())
        buf.put((g * 255).roundToInt().coerceIn(0, 255).toByte())
        buf.put(0)
        buf.put((a * 255).roundToInt().coerceIn(0, 255).toByte())
    }
    buf.flip()
    return buf
}

// ---------------------------------------------------------------------------------------------
// GL 小件

private class NTex(val unit: Int) {
    val id: Int = GlKit.gen(gx::glGenTextures)
    var fb = 0
    init {
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }
    fun alloc(internal: Int, w: Int, h: Int, format: Int, type: Int) {
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internal, w, h, 0, format, type, null)
        if (fb == 0) fb = GlKit.gen(gx::glGenFramebuffers)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb)
        gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, id, 0)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }
    fun delete() {
        gx.glDeleteTextures(1, intArrayOf(id), 0)
        if (fb != 0) gx.glDeleteFramebuffers(1, intArrayOf(fb), 0)
    }
}

private fun linkProgram(vs: String, fs: String, attribs: List<String>): Int {
    val v = gx.compile(GLES30.GL_VERTEX_SHADER, vs)
    val f = gx.compile(GLES30.GL_FRAGMENT_SHADER, fs)
    val p = gx.glCreateProgram()
    gx.glAttachShader(p, v); gx.glAttachShader(p, f)
    attribs.forEachIndexed { i, name -> gx.glBindAttribLocation(p, i, name) }
    gx.glLinkProgram(p)
    gx.glDeleteShader(v); gx.glDeleteShader(f)
    val ok = IntArray(1)
    gx.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
    if (ok[0] == 0) { val log = gx.glGetProgramInfoLog(p); gx.glDeleteProgram(p); throw IllegalStateException("nebbia link failed: $log") }
    return p
}

private fun canRenderHalfFloat(): Boolean {
    if (!gx.halfFloatTargets()) return false
    val tex = GlKit.gen(gx::glGenTextures); val fb = GlKit.gen(gx::glGenFramebuffers)
    gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
    gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
    gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb)
    gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
    val ok = gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
    gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    gx.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    gx.glDeleteFramebuffers(1, intArrayOf(fb), 0)
    gx.glDeleteTextures(1, intArrayOf(tex), 0)
    return ok
}

private class Uniforms(prog: Int, names: List<String>) {
    private val map = names.associateWith { gx.glGetUniformLocation(prog, it) }
    operator fun get(name: String) = map[name] ?: -1
}

private val PALETTE_UNIFORMS = listOf("uSky0", "uSky1", "uLa", "uLb", "uLc")
private val SCENE_UNIFORMS = listOf("uRes", "uSceneShift", "uTime", "uBus", "uNeon") + PALETTE_UNIFORMS +
    listOf("uSpotSrc", "uSpotSrc2", "uSpotTgt", "uSpotR", "uSpotI", "uScenery", "uBldOn", "uBldGeo",
        "uJelly", "uJellyC", "uJellyN", "uBubbles", "uSway", "uBurst", "uBurstN", "uBeatRows", "uWeedIdle", "uDewGlint")
private val MAIN_UNIFORMS = SCENE_UNIFORMS + listOf("uDewGlint", "uMist", "uEdge", "uRefract", "uGlint", "uGlassShift", "uBreathOn", "uBreathThick", "uNoiseOn", "uSeeThrough", "uMistTint")
private val BLD_FILL_UNIFORMS = listOf("uFillB", "uFillLayer", "uFillX0", "uFillGeo", "uFillSize")

// ---------------------------------------------------------------------------------------------
// 楼群缓存（nebbiaBuildingCache.ts）：楼群按层画进环形的横条纹理，滚动时只补新露出来的几列

private class BldLevel(val b: Float, val y0: Float, val y1: Float, val fog: Boolean)
private val BLD_LEVELS = listOf(BldLevel(.0012f, .03f, .63f, false), BldLevel(.03f, 0f, .66f, true), BldLevel(.09f, -.06f, .73f, true))
private val BLD_SPEED = floatArrayOf(.02f, .035f)
private const val BLD_SHARP_SCALE = .5f
private const val BLD_MARGIN = .15f
private const val BLD_SLACK = .2f

private class BldCache(val tex: NTex, val level: Int, val layer: Int) { var w = 1; var h = 1; var lo = 0f; var hi = 0f; var valid = false }

private class NebbiaBuildings(firstUnit: Int) {
    private val caches = ArrayList<BldCache>()
    private var span = 1f
    private var aspect = 1f
    val on = IntArray(3)
    val geo = FloatArray(9)

    init {
        for (level in BLD_LEVELS.indices) for (layer in BLD_SPEED.indices) {
            val tex = NTex(firstUnit + level * 2 + layer)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            caches += BldCache(tex, level, layer)
        }
    }

    fun bindSamplers(prog: Int) {
        gx.glUseProgram(prog)
        caches.forEachIndexed { i, c -> gx.glUniform1i(gx.glGetUniformLocation(prog, "uBld$i"), c.tex.unit) }
    }

    fun invalidate() { for (c in caches) c.valid = false }

    fun resize(canvasW: Int, canvasH: Int, fogH: Int) {
        aspect = canvasW.toFloat() / canvasH
        span = aspect + 2 * BLD_MARGIN + BLD_SLACK
        val maxSize = IntArray(1).also { gx.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        for (c in caches) {
            val l = BLD_LEVELS[c.level]
            val dens = min(if (l.fog) fogH.toFloat() else canvasH * BLD_SHARP_SCALE, maxSize / span)
            c.w = max(1, ceil(span * dens).toInt()); c.h = max(1, ceil((l.y1 - l.y0) * dens).toInt())
            c.tex.alloc(GLES30.GL_RGBA8, c.w, c.h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE)
            c.valid = false
        }
    }

    fun update(t: Float, prog: Int, u: Uniforms) {
        var fullLevel = -1; var drawing = false
        for (c in caches) {
            val off = t * BLD_SPEED[c.layer]; val lo = off - BLD_MARGIN; val hi = off + aspect + BLD_MARGIN
            if (c.valid && lo >= c.lo && hi <= c.hi) continue
            val ahead = c.valid && lo >= c.lo && hi - c.hi < span / 2
            if (!ahead && fullLevel >= 0 && fullLevel != c.level) { c.valid = false; continue }
            if (!drawing) { gx.glUseProgram(prog); gx.glEnable(GLES30.GL_SCISSOR_TEST); drawing = true }
            if (ahead) {
                val next = hi + BLD_SLACK / 4
                fill(c, c.hi, next, u)
                c.hi = next; c.lo = next - span
            } else {
                fullLevel = c.level
                c.lo = lo - BLD_SLACK / 4; c.hi = c.lo + span
                fill(c, c.lo, c.hi, u)
                c.valid = true
            }
        }
        if (drawing) { gx.glDisable(GLES30.GL_SCISSOR_TEST); gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0) }
        for (level in BLD_LEVELS.indices) {
            on[level] = if (caches[level * 2].valid && caches[level * 2 + 1].valid) 1 else 0
            val l = BLD_LEVELS[level]
            geo[level * 3] = l.y0; geo[level * 3 + 1] = l.y1; geo[level * 3 + 2] = span
        }
    }

    private fun fill(c: BldCache, a: Float, b: Float, u: Uniforms) {
        val l = BLD_LEVELS[c.level]
        val w = c.w
        val ca = floor(a / span * w).toInt(); val n = min(w, ceil(b / span * w).toInt() - ca)
        if (n <= 0) return
        val start = ((ca % w) + w) % w; val first = min(max(n, 0), w - start)
        val x0 = ca * span / w
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + c.tex.unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, c.tex.fb)
        gx.glViewport(0, 0, c.w, c.h)
        gx.glUniform1f(u["uFillB"], l.b); gx.glUniform1f(u["uFillLayer"], c.layer.toFloat()); gx.glUniform1f(u["uFillX0"], x0)
        gx.glUniform3f(u["uFillGeo"], l.y0, l.y1, span); gx.glUniform2f(u["uFillSize"], c.w.toFloat(), c.h.toFloat())
        fun run(s: Int, len: Int) { gx.glScissor(s, 0, len, c.h); gx.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4) }
        if (n > first) { run(start, first); run(0, n - first) } else run(start, n)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, c.tex.id)
    }

    fun delete() { for (c in caches) c.tex.delete() }
}

// ---------------------------------------------------------------------------------------------
// 渲染器

private class NebbiaRenderer(env: FxEnv, vulkan: Boolean = false) : FxGlRenderer(env, min(1f, 2f / max(1f, env.density)), vulkan) {
    private val tuning = nebbiaTuningOf(env.tuning)
    /** 逻辑尺寸（dp，相当于上游的 CSS 像素）：排版、遮罩、水珠都按它算。 */
    private val w = max(1, (env.width / env.density).roundToInt())
    private val h = max(1, (env.height / env.density).roundToInt())

    /** 窗外：街景或水族箱（选「背景」时折射街景，雾半透明透出共用背景）。 */
    private val aquaScene = tuning.behind == "aquarium"
    private val seeThrough = tuning.behind == "backdrop"
    private val glass = tuning.glass
    private val aquarium = if (aquaScene) NebbiaAquarium() else null
    private val condensation = if (glass == "dew") NebbiaCondensation() else null
    private val fireflies = if (glass == "dew") NebbiaFireflies() else null
    private var snow: NebbiaSnow? = null
    private val liveBeats = NebbiaLiveBeats()
    private val aquaBeats = if (env.tuning.bool("aquaBeat") && !env.preview) env.tuning.float("aquaBeatStrength").let { NebbiaAquaBeats(it, it, it, it) } else null

    private val mask = NebbiaMask().apply {
        if (glass != "rain") { sweeps = FloatList(); wet = FloatList() }
        if (glass == "snow") ice = FloatList()
    }
    private val motion = NebbiaGlassMotion()
    private val spot = NebbiaSpot()
    private val energy = VocalEnergy()
    private val clock = NebbiaSceneClock()
    private val fieldInst = FloatList(1024)
    private val uni = NebbiaUniforms()
    private val shake = FloatArray(3)
    private var hits = NebbiaHits(0)
    private var laid: List<LaidLine> = emptyList()

    private var fogOk = false
    private var progMain = 0; private var progFog = 0; private var progSprite = 0; private var progMask = 0; private var progBld = 0; private var progNoise = 0
    private var progFlake = 0; private var progFirefly = 0
    private var flakeVao = 0; private var flakeBuf = 0; private var flakeCorner = 0
    private var fireVao = 0; private var fireBuf = 0; private var fireCorner = 0
    private var uFlakeView = -1; private var uFlakeShift = -1; private var uFlakeGrid = -1; private var uFireView = -1
    private var texAtlas: NTex? = null
    private var flakeRows = 0
    private var fieldValid = false
    private var flakeFloats: FloatBuffer = GlKit.floats(FLAKE_FLOATS * 256)
    private var fireFloats: FloatBuffer = GlKit.floats(FIREFLY_FLOATS * 128)
    private lateinit var uMain: Uniforms
    private var uFog: Uniforms? = null
    private lateinit var uBld: Uniforms
    private var uSpriteView = -1; private var uMaskView = -1; private var uFogB = -1
    private var quadVao = 0; private var spriteVao = 0; private var maskVao = 0
    private var instBuf = 0; private var segBuf = 0; private var quadBuf = 0; private var cornerBuf = 0; private var maskCornerBuf = 0
    private lateinit var texMask: NTex; private lateinit var texDrop: NTex; private lateinit var texField: NTex; private lateinit var texSprite: NTex
    private lateinit var texBreath: NTex; private lateinit var texNoise: NTex
    private val fogLayers = ArrayList<Triple<NTex, Int, Float>>() // 纹理、分母、模糊
    private val fogSize = IntArray(6)
    private var bld: NebbiaBuildings? = null
    private var maskW = 1; private var maskH = 1
    private var noiseOk = false; private var noiseDirty = true
    private var breathVersion = -1; private var breathW = 0; private var breathH = 0
    private var instFloats: FloatBuffer = GlKit.floats(6 * 512)
    private var segFloats: FloatBuffer = GlKit.floats(NEBBIA_SEGMENT_FLOATS * 1024)

    override fun animatesStill(frame: FxGlFrame) = !frame.paused

    override fun glSetup() {
        fogOk = canRenderHalfFloat()
        val vsNames = listOf("aPos")
        val mainSrc = if (aquaScene) (if (fogOk) NEBBIA_AQUA_MAIN_FS else NEBBIA_AQUA_MAIN_FALLBACK_FS) else (if (fogOk) NEBBIA_MAIN_FS else NEBBIA_MAIN_FALLBACK_FS)
        // 凝露玻璃：主着色器多编一个 NEBBIA_DEW（冷凝水珠的高光、透过水珠看到的清晰窗外）。
        progMain = linkProgram(NEBBIA_VS, if (glass == "dew") mainSrc.replaceFirst("#version 300 es\n", "#version 300 es\n#define NEBBIA_DEW 1\n") else mainSrc, vsNames)
        if (fogOk) progFog = linkProgram(NEBBIA_VS, if (aquaScene) NEBBIA_AQUA_FOG_FS else NEBBIA_FOG_FS, vsNames)
        if (glass == "snow") progFlake = linkProgram(NEBBIA_FLAKE_VS, NEBBIA_FLAKE_FS, listOf("aCorner", "aA", "aB", "aC"))
        if (glass == "dew") progFirefly = linkProgram(NEBBIA_FIREFLY_VS, NEBBIA_FIREFLY_FS, listOf("aCorner", "aA", "aB", "aC"))
        progSprite = linkProgram(NEBBIA_SPRITE_VS, NEBBIA_SPRITE_FS, listOf("aCorner", "aRect", "aParam"))
        progMask = linkProgram(NEBBIA_MASK_VS, NEBBIA_MASK_FS, listOf("aCorner", "aSeg", "aParam"))
        if (!aquaScene) progBld = linkProgram(NEBBIA_VS, NEBBIA_BLD_FILL_FS, vsNames)
        progNoise = linkProgram(NEBBIA_VS, NEBBIA_NOISE_FS, vsNames)

        quadVao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(quadVao)
        quadBuf = staticBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        texMask = NTex(2); texDrop = NTex(3); texField = NTex(4); texSprite = NTex(5); texBreath = NTex(8)
        if (fogOk) {
            fogLayers += Triple(NTex(6), NEBBIA_FOG_DIV, .03f)
            fogLayers += Triple(NTex(7), NEBBIA_FOG_DIV * 2, .09f)
            // 凝露：再多一层几乎不糊的窗外，透过冷凝水珠看出去是清楚的
            if (glass == "dew" && !seeThrough) fogLayers += Triple(NTex(1), 4, .006f)
        }
        if (!aquaScene) bld = NebbiaBuildings(9)
        texNoise = NTex(15)

        maskVao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(maskVao)
        maskCornerBuf = staticBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        segBuf = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, segBuf)
        val segStride = NEBBIA_SEGMENT_FLOATS * 4
        gx.glEnableVertexAttribArray(1); gx.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, segStride, 0); gx.glVertexAttribDivisor(1, 1)
        gx.glEnableVertexAttribArray(2); gx.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, segStride, 16); gx.glVertexAttribDivisor(2, 1)

        spriteVao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(spriteVao)
        cornerBuf = staticBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        instBuf = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instBuf)
        gx.glEnableVertexAttribArray(1); gx.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 24, 0); gx.glVertexAttribDivisor(1, 1)
        gx.glEnableVertexAttribArray(2); gx.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 24, 16); gx.glVertexAttribDivisor(2, 1)
        gx.glBindVertexArray(0)

        // 雨滴贴图
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + texSprite.unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, texSprite.id)
        gx.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 256, 256, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, raindropSprite())
        gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)

        // 取 uniform、绑采样器
        uMain = Uniforms(progMain, MAIN_UNIFORMS)
        gx.glUseProgram(progMain)
        val samplers = mutableListOf("uMask" to texMask, "uDrop" to texDrop, "uField" to texField, "uBreath" to texBreath, "uNoise" to texNoise)
        if (fogOk) { samplers += "uFogBlur" to fogLayers[0].first; samplers += "uFogGlow" to fogLayers[1].first }
        if (fogLayers.size > 2) samplers += "uFogSharp" to fogLayers[2].first
        for ((name, tex) in samplers) gx.glUniform1i(gx.glGetUniformLocation(progMain, name), tex.unit)
        gx.glUniform1f(uMain["uBreathThick"], NebbiaFixed.BREATH_THICK)
        gx.glUniform1i(uMain["uSeeThrough"], if (seeThrough) 1 else 0)
        bld?.bindSamplers(progMain)
        if (fogOk) {
            uFog = Uniforms(progFog, SCENE_UNIFORMS)
            uFogB = gx.glGetUniformLocation(progFog, "uFogB")
            bld?.bindSamplers(progFog)
        }
        uBld = if (progBld != 0) Uniforms(progBld, PALETTE_UNIFORMS + BLD_FILL_UNIFORMS) else Uniforms(progMain, emptyList())
        val lit = fogOk && !seeThrough
        if (progFlake != 0) {
            // 雪花图集（nebbiaSnowFlakes.ts）：16 个融化阶段 × 每种雪花一行
            val sn = NebbiaSnow().also { snow = it }
            flakeRows = sn.rows
            val atlas = NTex(1).also { texAtlas = it }
            gx.glActiveTexture(GLES30.GL_TEXTURE0 + atlas.unit)
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, atlas.id)
            gx.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, FLAKE_SPRITE * FLAKE_STAGES, FLAKE_SPRITE * flakeRows, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, sn.atlas())
            gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAX_LEVEL, 4)
            gx.glUseProgram(progFlake)
            uFlakeView = gx.glGetUniformLocation(progFlake, "uView")
            uFlakeShift = gx.glGetUniformLocation(progFlake, "uShift")
            uFlakeGrid = gx.glGetUniformLocation(progFlake, "uGrid")
            gx.glUniform1i(gx.glGetUniformLocation(progFlake, "uAtlas"), atlas.unit)
            gx.glUniform1i(gx.glGetUniformLocation(progFlake, "uGlow"), 7)
            gx.glUniform1i(gx.glGetUniformLocation(progFlake, "uBehind"), 6)
            gx.glUniform1i(gx.glGetUniformLocation(progFlake, "uLit"), if (lit) 1 else 0)
            flakeVao = GlKit.gen(gx::glGenVertexArrays)
            gx.glBindVertexArray(flakeVao)
            flakeCorner = staticBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
            flakeBuf = GlKit.gen(gx::glGenBuffers)
            gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flakeBuf)
            val st = FLAKE_FLOATS * 4
            gx.glEnableVertexAttribArray(1); gx.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, st, 0); gx.glVertexAttribDivisor(1, 1)
            gx.glEnableVertexAttribArray(2); gx.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, st, 16); gx.glVertexAttribDivisor(2, 1)
            gx.glEnableVertexAttribArray(3); gx.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, st, 32); gx.glVertexAttribDivisor(3, 1)
            gx.glBindVertexArray(0)
        }
        if (progFirefly != 0) {
            gx.glUseProgram(progFirefly)
            uFireView = gx.glGetUniformLocation(progFirefly, "uView")
            gx.glUniform1f(gx.glGetUniformLocation(progFirefly, "uHalo"), max(.05f, NebbiaFireflyParams.HALO))
            gx.glUniform1i(gx.glGetUniformLocation(progFirefly, "uGlow"), 7)
            gx.glUniform1i(gx.glGetUniformLocation(progFirefly, "uLit"), if (lit) 1 else 0)
            fireVao = GlKit.gen(gx::glGenVertexArrays)
            gx.glBindVertexArray(fireVao)
            fireCorner = staticBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
            fireBuf = GlKit.gen(gx::glGenBuffers)
            gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, fireBuf)
            val st = FIREFLY_FLOATS * 4
            for (a in 1..3) { gx.glEnableVertexAttribArray(a); gx.glVertexAttribPointer(a, 4, GLES30.GL_FLOAT, false, st, (a - 1) * 16); gx.glVertexAttribDivisor(a, 1) }
            gx.glBindVertexArray(0)
        }
        gx.glUseProgram(progSprite)
        uSpriteView = gx.glGetUniformLocation(progSprite, "uView")
        gx.glUniform1i(gx.glGetUniformLocation(progSprite, "uSprite"), texSprite.unit)
        uMaskView = gx.glGetUniformLocation(progMask, "uView")

        applyPalette()
        resize()

        // 场景：逐字骨架、排版、雨点
        motion.bump = tuning.bump
        when {
            condensation != null -> condensation.build(w.toFloat(), h.toFloat())
            snow == null -> motion.buildField(w.toFloat(), h.toFloat())
        }
        snow?.resize(w.toFloat(), h.toFloat())
        fireflies?.resize(w.toFloat(), h.toFloat())
        mask.resize(w, h)
        clock.songChanged()
        val glyphs = NebbiaGlyphCache(FxFonts.typeface(env.theme.fontStyle, env.theme.fontWeight))
        try {
            val base = buildNebbiaLines(env.lines, env.song.seed, env.tuning.float("doodle"))
            val source = appendNebbiaCredits(base, if (tuning.credits) env.song.title else null, env.song.artist)
            laid = buildNebbiaScene(source, glyphs, tuning, w.toFloat(), h.toFloat(), env.fontScale, env.song.seed)
            hits = NebbiaHits(fxHash(env.song.seed))
            hits.buildBig(laid, source.map { it.words }, w.toFloat(), h.toFloat())
        } finally { glyphs.release() }
        spot.reset()
    }

    private fun staticBuffer(data: FloatArray): Int {
        val b = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b)
        val fb = GlKit.floats(data.size).put(data).also { it.flip() }
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        return b
    }

    private fun applyPalette() {
        val p = nebbiaPalette(env.theme)
        for ((prog, u) in listOf(progMain to uMain, progFog to uFog, progBld to uBld)) {
            if (prog == 0 || u == null) continue
            gx.glUseProgram(prog)
            gx.glUniform3fv(u["uSky0"], 1, p.sky0, 0); gx.glUniform3fv(u["uSky1"], 1, p.sky1, 0)
            gx.glUniform3fv(u["uLa"], 1, p.la, 0); gx.glUniform3fv(u["uLb"], 1, p.lb, 0); gx.glUniform3fv(u["uLc"], 1, p.lc, 0)
        }
        bld?.invalidate()
        aquarium?.setPalette(p.la, p.lb, p.lc)
        fireflies?.setPalette(p.la, p.lb, p.lc)
    }

    private fun resize() {
        maskW = max(1, (w * NEBBIA_MASK_SCALE).roundToInt()); maskH = max(1, (h * NEBBIA_MASK_SCALE).roundToInt())
        texMask.alloc(GLES30.GL_R8, maskW, maskH, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE)
        texDrop.alloc(GLES30.GL_RGBA8, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE)
        texField.alloc(GLES30.GL_RGBA8, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE)
        fogLayers.forEachIndexed { i, (tex, div, _) ->
            fogSize[i * 2] = max(1, ceil(glWidth.toFloat() / div).toInt()); fogSize[i * 2 + 1] = max(1, ceil(glHeight.toFloat() / div).toInt())
            tex.alloc(GLES30.GL_RGBA16F, fogSize[i * 2], fogSize[i * 2 + 1], GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT)
        }
        val maxSize = IntArray(1).also { gx.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        noiseOk = glWidth <= maxSize && glHeight <= maxSize
        if (noiseOk) texNoise.alloc(GLES30.GL_RGBA8, glWidth, glHeight, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE)
        noiseDirty = true
        bld?.resize(glWidth, glHeight, max(1, ceil(glHeight.toFloat() / NEBBIA_FOG_DIV).toInt()))
    }

    private fun drawMask() {
        val segs = mask.ctx
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, texMask.fb)
        gx.glViewport(0, 0, maskW, maskH)
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (segs.count > 0) {
            val n = segs.count * NEBBIA_SEGMENT_FLOATS
            if (segFloats.capacity() < n) segFloats = GlKit.floats(n + n / 2)
            segFloats.clear(); segFloats.put(segs.data, 0, n); segFloats.flip()
            gx.glUseProgram(progMask)
            gx.glBindVertexArray(maskVao)
            gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, segBuf)
            gx.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 4, segFloats, GLES30.GL_DYNAMIC_DRAW)
            gx.glUniform2f(uMaskView, maskW.toFloat(), maskH.toFloat())
            gx.glEnable(GLES30.GL_BLEND)
            gx.glBlendEquation(GLES30.GL_MAX)
            gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, segs.count)
            gx.glBlendEquation(GLES30.GL_FUNC_ADD)
            gx.glDisable(GLES30.GL_BLEND)
            gx.glBindVertexArray(0)
        }
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun renderDrops(tex: NTex, inst: FloatList) = renderDrops(tex, inst.a, inst.size)

    private fun renderDrops(tex: NTex, data: FloatArray, size: Int) {
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, tex.fb)
        gx.glViewport(0, 0, w, h)
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (size > 0) {
            if (instFloats.capacity() < size) instFloats = GlKit.floats(size + size / 2)
            instFloats.clear(); instFloats.put(data, 0, size); instFloats.flip()
            gx.glUseProgram(progSprite)
            gx.glBindVertexArray(spriteVao)
            gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instBuf)
            gx.glBufferData(GLES30.GL_ARRAY_BUFFER, size * 4, instFloats, GLES30.GL_DYNAMIC_DRAW)
            gx.glUniform2f(uSpriteView, w.toFloat(), h.toFloat())
            gx.glEnable(GLES30.GL_BLEND)
            gx.glBlendFuncSeparate(GLES30.GL_ONE_MINUS_DST_COLOR, GLES30.GL_ONE_MINUS_SRC_COLOR, GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, size / 6)
            gx.glDisable(GLES30.GL_BLEND)
            gx.glBindVertexArray(0)
        }
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun setScene(u: Uniforms) {
        gx.glUniform2f(u["uRes"], glWidth.toFloat(), glHeight.toFloat())
        gx.glUniform1f(u["uTime"], uni.time); gx.glUniform1f(u["uBus"], uni.bus); gx.glUniform1f(u["uNeon"], uni.neon)
        gx.glUniform2fv(u["uSceneShift"], 1, uni.sceneShift, 0)
        gx.glUniform2fv(u["uSpotSrc"], 1, uni.spotSrc, 0); gx.glUniform2fv(u["uSpotSrc2"], 1, uni.spotSrc2, 0); gx.glUniform2fv(u["uSpotTgt"], 1, uni.spotTgt, 0)
        gx.glUniform1f(u["uSpotR"], uni.spotR); gx.glUniform1f(u["uSpotI"], uni.spotI)
        gx.glUniform1i(u["uScenery"], uni.scenery)
        gx.glUniform1f(u["uDewGlint"], uni.dewGlint)
        uni.aqua?.let { a ->
            gx.glUniform4fv(u["uJelly"], NEBBIA_MAX_JELLIES, a.jelly, 0); gx.glUniform4fv(u["uJellyC"], NEBBIA_MAX_JELLIES, a.jellyColor, 0)
            gx.glUniform1i(u["uJellyN"], a.count); gx.glUniform1f(u["uBubbles"], a.bubbles)
            gx.glUniform4fv(u["uSway"], 1, a.sway, 0); gx.glUniform4fv(u["uBurst"], NEBBIA_MAX_BURSTS, a.bursts, 0); gx.glUniform1i(u["uBurstN"], a.burstCount)
            gx.glUniform1f(u["uBeatRows"], a.beatRows); gx.glUniform1f(u["uWeedIdle"], a.weedIdle)
        }
        val b = bld
        val on = if (b != null && buildingsOn) b.on else NO_BLD_ON
        gx.glUniform3i(u["uBldOn"], on[0], on[1], on[2])
        gx.glUniform3fv(u["uBldGeo"], 3, if (b != null && buildingsOn) b.geo else NO_BLD_GEO, 0)
    }

    private var buildingsOn = false
    private val drumBumps = env.tuning.bool("drumBumps") && !env.preview
    private var lastBeatRaw = 0f
    private var lastBumpAt = Double.NEGATIVE_INFINITY
    private var lastBumpT = 0.0

    override fun glRender(frame: FxGlFrame) {
        val now = frame.wallTime
        val paused = frame.paused
        val dt = clock.tick(now, paused).toFloat()
        val t = frame.time.toFloat()
        val tu = tuning

        // 水族箱里没有车，不颠；雨点只打在雨窗上
        val rainGlass = glass == "rain"
        val bumpy = aquarium == null
        motion.beginFrame(now, paused, bumpy && !drumBumps)
        if (drumBumps && bumpy) {
            // nebbiaDrumBumps：重拍（强度 ≥ 0.35、间隔 ≥ 0.3 秒）颠一下，幅度 0.3 + 0.7 × 强度；倒带 / 跳转后重新对齐。
            val tt = frame.time
            if (tt < lastBumpT || tt - lastBumpT > .5) lastBumpAt = Double.NEGATIVE_INFINITY
            val raw = if (paused) 0f else frame.beat
            if (!paused && tuning.bump > 0 && raw > .55f && lastBeatRaw <= .55f && tt - lastBumpAt >= .3) {
                lastBumpAt = tt
                motion.trigger(now, .3f + .7f * min(1f, raw))
            }
            lastBeatRaw = raw
            lastBumpT = tt
        }
        val e = energy.update(frame.vocal * 255f, max(dt, 1 / 60f))
        val vocalStrength = if (rainGlass) 1f else 0f
        hits.advance(t, e, tu.rainHit * vocalStrength, NebbiaHits.lifeOf(tu.refog, NebbiaFixed.BEAD_HOLD), w.toFloat(), h.toFloat())
        mask.draw(laid, t, now, tu, motion, hits, tu.rainBig * vocalStrength)
        spot.update(laid, t, dt)
        val beatHits = if (aquaBeats != null) liveBeats.step(frame.time, frame.beat, paused) else emptyList()
        val aqua = aquarium?.step(dt, clock.time.toFloat(), w.toFloat() / h, tu, beatHits, aquaBeats)
        val sn = snow
        if (sn != null) {
            sn.step(if (paused) 0f else dt, tu, mask.sweeps!!, mask.wet!!, if (aquarium != null) 0f else tu.busSpeed, aquarium == null)
            sn.drawFog(mask.ctx, tu)
        } else condensation?.touchInk(mask.sweeps, mask.wet, tu.dewSize)
        fieldInst.clear()
        motion.shake(shake)
        nebbiaFrameUniforms(uni, tu, shake[0], shake[1], spot.x, spot.y, spot.r, spot.i, w.toFloat(), h.toFloat(), clock.time.toFloat(), aqua)

        drawMask()
        val breath = mask.breath
        val bmp = breath.bitmap
        if (breath.active && bmp != null && breath.version != breathVersion) {
            gx.glActiveTexture(GLES30.GL_TEXTURE0 + texBreath.unit)
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, texBreath.id)
            if (bmp.width == breathW && bmp.height == breathH) gx.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bmp)
            else gx.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            breathVersion = breath.version; breathW = bmp.width; breathH = bmp.height
        }
        renderDrops(texDrop, motion.drops)
        // 玻璃上固定的一层水：雨窗是挂着的水珠，凝露是冷凝水珠，融雪是雪化的水；后两种没变时不重画
        val cond = condensation
        when {
            cond != null -> {
                cond.instances(if (paused) 0f else dt, tu.dew, tu.dewSize)
                if (cond.changed || !fieldValid) renderDrops(texField, cond.out, cond.count * 6)
            }
            sn != null -> {
                val field = sn.instances(fieldInst)
                if (sn.changed || !fieldValid) renderDrops(texField, field)
            }
            else -> renderDrops(texField, motion.fieldInstances(fieldInst, tu.busSpeed))
        }
        fieldValid = true

        gx.glBindVertexArray(quadVao)
        val b = bld
        buildingsOn = b != null && !seeThrough && (uni.scenery and NEBBIA_SCN_BUILDINGS) != 0
        if (buildingsOn) b!!.update(uni.time * uni.bus, progBld, uBld)
        if (noiseOk && noiseDirty) {
            gx.glActiveTexture(GLES30.GL_TEXTURE0 + texNoise.unit)
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            gx.glUseProgram(progNoise)
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, texNoise.fb)
            gx.glViewport(0, 0, glWidth, glHeight)
            gx.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, texNoise.id)
            noiseDirty = false
        }
        val uf = uFog
        if (fogOk && uf != null && !seeThrough) {
            gx.glUseProgram(progFog)
            setScene(uf)
            fogLayers.forEachIndexed { i, (tex, _, blur) ->
                gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, tex.fb)
                gx.glViewport(0, 0, fogSize[i * 2], fogSize[i * 2 + 1])
                gx.glUniform1f(uFogB, blur)
                gx.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }
        gx.glUseProgram(progMain)
        setScene(uMain)
        gx.glUniform1f(uMain["uMist"], uni.mist); gx.glUniform1f(uMain["uEdge"], uni.edge)
        gx.glUniform1f(uMain["uRefract"], uni.refract); gx.glUniform1f(uMain["uGlint"], uni.glint)
        gx.glUniform2fv(uMain["uGlassShift"], 1, uni.glassShift, 0)
        gx.glUniform1i(uMain["uBreathOn"], if (breath.active) 1 else 0)
        gx.glUniform1i(uMain["uNoiseOn"], if (noiseOk) 1 else 0)
        if (env.theme.isDaylight) gx.glUniform3f(uMain["uMistTint"], .86f, .89f, .92f) else gx.glUniform3f(uMain["uMistTint"], .07f, .08f, .1f)
        gx.glViewport(0, 0, glWidth, glHeight)
        gx.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        gx.glBindVertexArray(0)
        if (sn != null && progFlake != 0) drawFlakes(sn)
        val ff = fireflies
        if (ff != null && progFirefly != 0) drawFireflies(ff, ff.step(if (paused) 0f else dt))
    }

    /** 雪花一层（nebbiaSnowGl.ts）：窗外落雪、粘着的雪花、冰珠，按玻璃的晃动一起挪。 */
    private fun drawFlakes(sn: NebbiaSnow) {
        val count = sn.flakeInstances(mask.ice)
        if (count <= 0 || flakeRows == 0) return
        val n = count * FLAKE_FLOATS
        if (flakeFloats.capacity() < n) flakeFloats = GlKit.floats(n + n / 2)
        flakeFloats.clear(); flakeFloats.put(sn.inst, 0, n); flakeFloats.flip()
        gx.glUseProgram(progFlake)
        gx.glBindVertexArray(flakeVao)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flakeBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 4, flakeFloats, GLES30.GL_DYNAMIC_DRAW)
        gx.glUniform2f(uFlakeView, w.toFloat(), h.toFloat())
        gx.glUniform2f(uFlakeShift, -uni.glassShift[0] * w, -uni.glassShift[1] * h)
        gx.glUniform2f(uFlakeGrid, FLAKE_STAGES.toFloat(), flakeRows.toFloat())
        gx.glViewport(0, 0, glWidth, glHeight)
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glBindVertexArray(0)
    }

    /** 萤火虫一层（nebbiaFireflyGl.ts）。 */
    private fun drawFireflies(ff: NebbiaFireflies, count: Int) {
        if (count <= 0) return
        val n = count * FIREFLY_FLOATS
        if (fireFloats.capacity() < n) fireFloats = GlKit.floats(n + n / 2)
        fireFloats.clear(); fireFloats.put(ff.out, 0, n); fireFloats.flip()
        gx.glUseProgram(progFirefly)
        gx.glBindVertexArray(fireVao)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, fireBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 4, fireFloats, GLES30.GL_DYNAMIC_DRAW)
        gx.glUniform2f(uFireView, w.toFloat(), h.toFloat())
        gx.glViewport(0, 0, glWidth, glHeight)
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, count)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glBindVertexArray(0)
    }

    override fun glRelease() {
        for (p in intArrayOf(progMain, progFog, progSprite, progMask, progBld, progNoise, progFlake, progFirefly)) if (p != 0) gx.glDeleteProgram(p)
        for (v in intArrayOf(flakeVao, fireVao)) if (v != 0) gx.glDeleteVertexArrays(1, intArrayOf(v), 0)
        for (b in intArrayOf(flakeBuf, flakeCorner, fireBuf, fireCorner)) if (b != 0) gx.glDeleteBuffers(1, intArrayOf(b), 0)
        texAtlas?.delete()
        gx.glDeleteVertexArrays(3, intArrayOf(quadVao, spriteVao, maskVao), 0)
        gx.glDeleteBuffers(6, intArrayOf(instBuf, segBuf, quadBuf, cornerBuf, maskCornerBuf, 0), 0)
        if (::texMask.isInitialized) for (t in listOf(texMask, texDrop, texField, texSprite, texBreath, texNoise)) t.delete()
        for ((t, _, _) in fogLayers) t.delete()
        bld?.delete()
        mask.release()
    }
}

private val NO_BLD_ON = intArrayOf(0, 0, 0)
private val NO_BLD_GEO = floatArrayOf(0f, 1f, 1f, 0f, 1f, 1f, 0f, 1f, 1f)

