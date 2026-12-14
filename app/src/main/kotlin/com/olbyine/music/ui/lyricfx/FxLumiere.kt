// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 绘光（lumiere）：移植自 folia-major visualizer/lumiere。体积光穿过烟雾与浮尘，歌词像被光一点点照亮的刻字。
// 整首歌按段落、镜头编成一串光位（天光、窗隙、棱镜、焦散、光路、衍射、叶脉、星象、追光、萤尘十族共一百种），
// 镜头之间光束在同一个光场里交叉渐变；「轨迹过渡」（默认开）让段落之间也这样交接，关掉时每段各成一个场景，
// 段落之间轮换熄灯 / 闪白 / 拉焦三种转场（多层场景按不透明度、缩放、高斯模糊合成）。
// 画面分三组：图形组（光场 + 背景歌词碎片 + 星空 + 线稿 + 浮尘，带 bloom）、文字组（十字爆闪 + 歌词窗口，带 bloom）、
// 前景散景，下面铺一层暗场，上面盖画框；最后一句唱完后歌词淡出虚化、换上片尾卡（LumiereExtras.kt）。
// 与上游的差别：没有主题图标（宿主主题里没有图标名单，上游在没有图标名时也不画）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Paint
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val LUMIERE_SETTINGS = listOf(
    FxSettingGroup("光", listOf(
        FxSetting.Slider("lightIntensity", "光强", 1f, .3f, 2f, .05f),
        FxSetting.Slider("audioResponse", "随音乐变亮", 1f, 0f, 2f, .05f, hint = "低频推光束、高频推浮尘、响度推烟雾"),
        FxSetting.Slider("bloom", "图形辉光", 1f, 0f, 2f, .05f),
        FxSetting.Slider("textBloom", "文字辉光", 1f, 0f, 2f, .05f),
        FxSetting.Slider("darkField", "暗场强度", .75f, 0f, 1f, .05f, hint = "压在背景上的暗底；浅色背景时至少 0.94"),
    )),
    FxSettingGroup("氛围", listOf(
        FxSetting.Slider("fogDensity", "烟雾浓度", 1f, 0f, 2f, .05f),
        FxSetting.Slider("fogOctaves", "烟雾细节", 5f, 2f, 6f, 1f),
        FxSetting.Slider("moteAmount", "浮尘数量", 1f, 0f, 2f, .05f),
        FxSetting.Toggle("frontBokeh", "前景散景", true),
        FxSetting.Slider("echo", "背景歌词", 1f, 0f, 2f, .05f, hint = "背景歌词调到 0 即关闭光束里漂下的分词碎片"),
        FxSetting.Toggle("lineArt", "线稿", true),
        FxSetting.Toggle("overlayFrame", "画框", true),
    )),
    FxSettingGroup("文字", listOf(
        FxSetting.Slider("unlitOpacity", "未唱字透明度", .22f, .05f, .6f, .01f),
        FxSetting.Choice("windowNeighbors", "邻行", "2", listOf("1" to "上一行 + 当前行", "2" to "上一行 + 当前行 + 下一行")),
        FxSetting.Slider("decay", "崩解强度", 1f, 0f, 2f, .05f),
        FxSetting.Toggle("trails", "所有换位都走轨迹线", true),
        FxSetting.Toggle("hideTrails", "隐藏轨迹线", false, hint = "字照样沿曲线飞，只是不画身后的细线"),
        FxSetting.Toggle("seamlessTransitions", "轨迹过渡", true,
            hint = "段落之间也像段内换镜头一样在同一束光里交接；关掉则段落之间熄灯、闪白或拉焦"),
        FxSetting.Toggle("textOnly", "仅显示歌词文字", false, hint = "光场、烟雾、星空、线稿、浮尘、画框都不画；字的明暗仍按光束算"),
    )),
    FxSettingGroup("主题", listOf(
        FxSetting.Slider("themeColorMix", "主题色占比", .3f, 0f, 1f, .05f, hint = "0 = 香槟金光；越高光色越接近强调色"),
        FxSetting.Toggle("keywordColors", "关键字着色", true),
    )),
    FxSettingGroup("性能", listOf(
        FxSetting.Choice("renderQuality", "画质", "full", listOf("full" to "全分辨率", "balanced" to "均衡", "low" to "省电"),
            hint = "只降光场与烟雾的分辨率，歌词始终清晰"),
    )),
)

internal val LumiereStyle = FxStyle(
    id = "lumiere",
    label = "绘光",
    description = "体积光穿过烟雾与浮尘，歌词像被光一点点照亮的刻字",
    order = 25,
    previewSeed = "lumiere",
    glyph = FxGlyphs.LUMIERE,
    settings = LUMIERE_SETTINGS + FX_BACKEND_GROUP,
    quickControls = listOf("overlayFrame", "hideTrails"),
    backdrop = FxBackdrop.SHARED,
    create = { env -> fxGpuRenderer(env) { vk -> LumiereRenderer(env, vk) } },
)

private val BLOOM_GRAPHICS = floatArrayOf(1.5f, .42f, .3f, 6f, .9f)
private val BLOOM_TEXT = floatArrayOf(1.15f, .12f, .2f, 5f, .95f)

/** 一个程序和它的 uniform 位置缓存。 */
private class LProg(vs: String, fs: String) {
    val id = gx.program(vs, fs)
    private val locs = HashMap<String, Int>()
    fun loc(n: String) = locs.getOrPut(n) { gx.glGetUniformLocation(id, n) }
    fun use() = gx.glUseProgram(id)
    fun f1(n: String, v: Float) = gx.glUniform1f(loc(n), v)
    fun f2(n: String, a: Float, b: Float) = gx.glUniform2f(loc(n), a, b)
    fun f3(n: String, a: Float, b: Float, c: Float) = gx.glUniform3f(loc(n), a, b, c)
    fun f4(n: String, a: Float, b: Float, c: Float, d: Float) = gx.glUniform4f(loc(n), a, b, c, d)
    fun f4v(n: String, v: FloatArray, count: Int) = gx.glUniform4fv(loc(n), count, v, 0)
    fun i1(n: String, v: Int) = gx.glUniform1i(loc(n), v)
    fun release() = gx.glDeleteProgram(id)
}

private class LFbo(val w: Int, val h: Int) {
    val tex = GlKit.gen(gx::glGenTextures)
    val fbo = GlKit.gen(gx::glGenFramebuffers)

    init {
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun bind() {
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        gx.glViewport(0, 0, w, h)
    }

    fun release() {
        gx.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        gx.glDeleteTextures(1, intArrayOf(tex), 0)
    }
}

/** 一条 bloom 链：降采样各级与升采样各级（升采样第 i 级与降采样第 i 级同大）。 */
private class LBloomChain(w: Int, h: Int, levels: Int) {
    val down = ArrayList<LFbo>()
    val up = ArrayList<LFbo>()

    init {
        var cw = w
        var ch = h
        for (level in 1..levels) {
            cw = max(1, cw / 2); ch = max(1, ch / 2)
            if (min(cw, ch) < 2) break
            down += LFbo(cw, ch)
        }
        for (i in 0 until down.size - 1) up += LFbo(down[i].w, down[i].h)
    }

    fun release() { down.forEach { it.release() }; up.forEach { it.release() } }
}

internal class LumiereRenderer(env: FxEnv, vulkan: Boolean = false) : FxGlRenderer(env, min(1f, 2f / max(1f, env.density)), vulkan) {
    private val t = env.tuning
    private val renderScale = min(1f, 2f / max(1f, env.density))
    private val W = glWidth.toDouble()
    private val H = glHeight.toDouble()
    private val css = env.density * renderScale.toDouble()
    private val quality = if (env.preview) "low" else t.string("renderQuality")
    private val graphicsScale = when (quality) { "balanced" -> .7; "low" -> .5; else -> 1.0 }
    private val maxOctaves = when (quality) { "balanced" -> 4; "low" -> 3; else -> 6 }
    private val moteScale = if (quality == "low") .6 else 1.0
    private val textOnly = t.bool("textOnly")
    private val lightIntensity = t.float("lightIntensity").toDouble()
    private val audioResponse = t.float("audioResponse").toDouble()
    private val fogDensity = t.float("fogDensity").toDouble()
    private val bloomK = t.float("bloom")
    private val textBloomK = t.float("textBloom")
    private val octaves = min(t.float("fogOctaves").roundToInt().coerceIn(2, 6), maxOctaves)
    private val seamless = t.bool("seamlessTransitions")
    private val transitions = !env.preview
    private val wantCredits = !env.preview && hasLumiereCredits(env.song)

    // 画框与文字区（舞台像素 / 高度单位）：画框边距再加上系统栏的安全区。
    private val stageScale = W / env.width
    private val padX = max(30 * css, W * 0.065) + max(env.safe.left * stageScale, (env.width - env.safe.right) * stageScale)
    private val padTop = max(30 * css, H * 0.085) + env.safe.top * stageScale
    private val padBottom = max(30 * css, H * 0.085) + (env.height - env.safe.bottom) * stageScale
    private val band = run {
        val left = padX / H + 0.04
        val top = padTop / H + 0.035
        LBand(left, W / H - left, top, max(top + 0.2, 1 - 0.2 - (env.height - env.safe.bottom) * stageScale / H))
    }
    private val dark = resolveLumiereDarkField(env.theme, t.float("darkField").toDouble())
    private val showOverlay = t.bool("overlayFrame") && !textOnly
    private val overlay = LQuads()

    // GL 资源
    private lateinit var field: LProg
    private lateinit var sprite: LProg
    private lateinit var downP: LProg
    private lateinit var upP: LProg
    private lateinit var combine: LProg
    private lateinit var solid: LProg
    private lateinit var layerP: LProg
    private lateinit var blurP: LProg
    private var emptyVao = 0
    private var vao = 0
    private var vbo = 0
    private var ibo = 0
    private var iboQuads = 0
    private var vboFloats = 0
    private var atlas = 0
    private lateinit var fboG: LFbo
    private lateinit var fboT: LFbo
    private lateinit var chainG: LBloomChain
    private lateinit var chainT: LBloomChain
    /** 多层合成用：整层先画进 fboL，要模糊时在半分辨率的 fboB1 / fboB2 里横竖各一遍。 */
    private var fboL: LFbo? = null
    private var fboB1: LFbo? = null
    private var fboB2: LFbo? = null
    private var upload: FloatBuffer = GlKit.floats(4096)

    // 场景
    private lateinit var program: LProgram
    private val scenes = HashMap<Int, LumiereScene>()
    private var credits: LCreditsScene? = null
    private val audio = LumiereAudio()

    override fun glSetup() {
        field = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.FIELD_FS)
        sprite = LProg(LumiereGlsl.SPRITE_VS, LumiereGlsl.SPRITE_FS)
        downP = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.DOWN_FS)
        upP = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.UP_FS)
        combine = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.COMBINE_FS)
        solid = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.SOLID_FS)
        layerP = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.LAYER_FS)
        blurP = LProg(LumiereGlsl.FULL_VS, LumiereGlsl.BLUR_FS)
        emptyVao = GlKit.gen(gx::glGenVertexArrays)
        vao = GlKit.gen(gx::glGenVertexArrays)
        vbo = GlKit.gen(gx::glGenBuffers)
        ibo = GlKit.gen(gx::glGenBuffers)
        gx.glBindVertexArray(vao)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        gx.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        val stride = 8 * 4
        gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, stride, 0)
        gx.glEnableVertexAttribArray(1); gx.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 8)
        gx.glEnableVertexAttribArray(2); gx.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 16)
        gx.glBindVertexArray(0)
        ensureIndices(4096)
        val atlasBmp = LAtlas.build()
        atlas = uploadAlpha(atlasBmp)
        atlasBmp.recycle()
        val gw = max(2, (glWidth * graphicsScale).roundToInt())
        val gh = max(2, (glHeight * graphicsScale).roundToInt())
        fboG = LFbo(gw, gh)
        fboT = LFbo(glWidth, glHeight)
        val levelDrop = if (graphicsScale < 1) max(0, (ln(1 / graphicsScale) / ln(2.0)).roundToInt()) else 0
        chainG = LBloomChain(gw, gh, BLOOM_GRAPHICS[3].toInt() - levelDrop)
        chainT = LBloomChain(glWidth, glHeight, BLOOM_TEXT[3].toInt())
        program = compileLumiereProgram(env.lines, env.song.seed, env.song.duration, seamless)
        if (showOverlay) {
            overlay.texture(atlas)
            val light = resolveLumierePalette(env.theme, t.float("themeColorMix").toDouble()).light
            drawLumiereOverlay(W, H, padX, padTop, padBottom, css, light, overlay)
        }
    }

    private val uploadFn: (Bitmap) -> Int = { uploadAlpha(it) }
    private val freeFn: (Int) -> Unit = { gx.glDeleteTextures(1, intArrayOf(it), 0) }

    private fun scene(index: Int): LumiereScene = scenes.getOrPut(index) {
        val unit = program.units[index]
        LumiereScene(env, unit, unit.lineIndices.mapNotNull { env.lines.getOrNull(it) }, band, W, H, css, textOnly, moteScale, atlas, uploadFn, freeFn)
    }

    /** ALPHA_8 位图 → R8 贴图（带 mipmap：字和点常被缩得很小）。 */
    private fun uploadAlpha(bmp: Bitmap): Int {
        val id = GlKit.gen(gx::glGenTextures)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        val buf = ByteBuffer.allocateDirect(bmp.rowBytes * bmp.height).order(ByteOrder.nativeOrder())
        bmp.copyPixelsToBuffer(buf)
        buf.position(0)
        gx.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        gx.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, bmp.rowBytes)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, bmp.width, bmp.height, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, buf)
        gx.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
        gx.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return id
    }

    private fun ensureIndices(quads: Int) {
        if (quads <= iboQuads) return
        var n = max(iboQuads, 4096)
        while (n < quads) n *= 2
        val ib: IntBuffer = ByteBuffer.allocateDirect(n * 6 * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
        for (q in 0 until n) {
            val v = q * 4
            ib.put(v).put(v + 1).put(v + 2).put(v).put(v + 2).put(v + 3)
        }
        ib.position(0)
        gx.glBindVertexArray(vao)
        gx.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        gx.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, n * 6 * 4, ib, GLES30.GL_STATIC_DRAW)
        gx.glBindVertexArray(0)
        iboQuads = n
    }

    /** 画一层精灵（舞台坐标）。cam 为空时不跟运镜。 */
    private fun drawQuads(q: LQuads, cam: LCamera?) {
        if (q.count == 0 || q.runs == 0) return
        val floats = q.count * LQuads.FLOATS_PER_QUAD
        if (upload.capacity() < floats) upload = GlKit.floats(max(floats, upload.capacity() * 2))
        upload.clear()
        upload.put(q.data, 0, floats)
        upload.position(0)
        ensureIndices(q.count)
        sprite.use()
        if (cam != null) {
            sprite.f4("uCam", cam.x.toFloat(), cam.y.toFloat(), cam.pivotX.toFloat(), cam.pivotY.toFloat())
            sprite.f2("uCamB", cam.scale.toFloat(), cam.rotation.toFloat())
        } else {
            sprite.f4("uCam", 0f, 0f, 0f, 0f)
            sprite.f2("uCamB", 1f, 0f)
        }
        sprite.f2("uScreen", glWidth.toFloat(), glHeight.toFloat())
        sprite.i1("uTex", 0)
        gx.glBindVertexArray(vao)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        if (floats > vboFloats) {
            vboFloats = max(floats, vboFloats * 2)
            gx.glBufferData(GLES30.GL_ARRAY_BUFFER, vboFloats * 4, null, GLES30.GL_STREAM_DRAW)
        }
        gx.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, floats * 4, upload)
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        for (r in 0 until q.runs) {
            val start = q.runStart[r]
            val end = if (r + 1 < q.runs) q.runStart[r + 1] else q.count
            if (end <= start) continue
            gx.glBindTexture(GLES30.GL_TEXTURE_2D, q.runTex[r])
            gx.glDrawElements(GLES30.GL_TRIANGLES, (end - start) * 6, GLES30.GL_UNSIGNED_INT, start * 6 * 4)
        }
        gx.glBindVertexArray(0)
    }

    private fun fullscreen() {
        gx.glBindVertexArray(emptyVao)
        gx.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        gx.glBindVertexArray(0)
    }

    private fun bindTex(unit: Int, tex: Int) {
        gx.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
    }

    /** 两段式 bloom：降采样（第一级带软阈值）→ 升采样叠加同级；返回最后一级（半分辨率）的贴图。 */
    private fun bloom(src: LFbo, chain: LBloomChain, preset: FloatArray): Int {
        if (chain.down.isEmpty()) return 0
        gx.glDisable(GLES30.GL_BLEND)
        downP.use()
        downP.i1("uTex", 0)
        var source = src
        chain.down.forEachIndexed { i, target ->
            target.bind()
            bindTex(0, source.tex)
            downP.f2("uHalf", 1f / source.w, 1f / source.h)
            downP.f3("uParams", preset[1], preset[2], if (i == 0) 1f else 0f)
            fullscreen()
            source = target
        }
        upP.use()
        upP.i1("uTex", 0)
        upP.i1("uAdd", 1)
        upP.f1("uSpread", preset[4])
        var current = chain.down.last()
        for (i in chain.down.size - 2 downTo 0) {
            val target = chain.up[i]
            target.bind()
            bindTex(0, current.tex)
            bindTex(1, chain.down[i].tex)
            upP.f2("uHalf", 1f / current.w, 1f / current.h)
            fullscreen()
            current = target
        }
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        return current.tex
    }

    private fun combineOnto(base: LFbo, glow: Int, strength: Float) {
        combine.use()
        combine.i1("uTex", 0)
        combine.i1("uAdd", 1)
        bindTex(0, base.tex)
        bindTex(1, if (glow != 0) glow else base.tex)
        combine.f1("uStrength", if (glow != 0) strength else 0f)
        combine.f1("uOpacity", 1f)
        fullscreen()
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private val beamA = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamB = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamC = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamD = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamE = FloatArray(LUMIERE_MAX_BEAMS * 4)
    private val beamF = FloatArray(LUMIERE_MAX_BEAMS * 4)

    private fun drawField(s: LSceneBase, time: Double) {
        val beams = s.beams
        beamA.fill(0f); beamB.fill(0f); beamC.fill(0f); beamD.fill(0f); beamE.fill(0f); beamF.fill(0f)
        beams.forEachIndexed { i, b ->
            val o = i * 4
            beamA[o] = b.ox.toFloat(); beamA[o + 1] = b.oy.toFloat(); beamA[o + 2] = b.dx.toFloat(); beamA[o + 3] = b.dy.toFloat()
            beamB[o] = b.halfWidth.toFloat(); beamB[o + 1] = b.tanSpread.toFloat(); beamB[o + 2] = b.softness.toFloat(); beamB[o + 3] = b.length.toFloat()
            beamC[o] = b.intensity.toFloat(); beamC[o + 1] = b.streaks.toFloat(); beamC[o + 2] = b.streakFreq.toFloat(); beamC[o + 3] = b.streakPhase.toFloat()
            beamD[o] = b.r.toFloat(); beamD[o + 1] = b.g.toFloat(); beamD[o + 2] = b.b.toFloat(); beamD[o + 3] = b.core.toFloat()
            beamE[o] = b.goboPattern.toFloat(); beamE[o + 1] = b.goboFreq.toFloat(); beamE[o + 2] = b.goboDuty.toFloat(); beamE[o + 3] = b.goboPhase.toFloat()
            beamF[o] = b.spectrum.toFloat(); beamF[o + 1] = b.reach.toFloat()
        }
        val p = field
        p.use()
        p.f4v("uBeamA", beamA, LUMIERE_MAX_BEAMS); p.f4v("uBeamB", beamB, LUMIERE_MAX_BEAMS); p.f4v("uBeamC", beamC, LUMIERE_MAX_BEAMS)
        p.f4v("uBeamD", beamD, LUMIERE_MAX_BEAMS); p.f4v("uBeamE", beamE, LUMIERE_MAX_BEAMS); p.f4v("uBeamF", beamF, LUMIERE_MAX_BEAMS)
        p.f4("uFrame", W.toFloat(), H.toFloat(), time.toFloat(), beams.size.toFloat())
        val cam = s.camera
        p.f4("uCam", cam.x.toFloat(), cam.y.toFloat(), cam.pivotX.toFloat(), cam.pivotY.toFloat())
        p.f2("uCamB", cam.scale.toFloat(), cam.rotation.toFloat())
        val rig = s.rig
        val fog = rig.fog
        val fogScale = s.fogScale
        p.f4("uFogA", (fog.density * fogScale).toFloat(), fog.tyndallBase.toFloat(), fog.scale.toFloat(), fog.warp.toFloat())
        p.f4("uFogB", fog.driftX.toFloat(), fog.driftY.toFloat(), (fog.ambient * fogScale).toFloat(), octaves.toFloat())
        val light = s.light
        p.f3("uFogColor", light[0].toFloat(), light[1].toFloat(), light[2].toFloat())
        p.f3("uGlareColor", light[0].toFloat(), light[1].toFloat(), light[2].toFloat())
        val aspect = W / H
        val glare = rig.glare
        if (glare != null) {
            p.f4("uGlare", (glare.x * aspect).toFloat(), glare.y.toFloat(), glare.radius.toFloat(), (glare.intensity * s.glareScale).toFloat())
            p.f4("uGlareB", glare.streak.toFloat(), 0f, 0f, 0f)
        } else {
            p.f4("uGlare", 0f, 0f, 0f, 0f)
            p.f4("uGlareB", 0f, 0f, 0f, 0f)
        }
        val c = rig.caustic
        p.f4("uCaustic", (c?.scale ?: 0.0).toFloat(), (c?.speed ?: 0.0).toFloat(), (c?.inBeam ?: 0.0).toFloat(), if (c != null) 1f else 0f)
        val fl = c?.floor
        p.f4("uCausticFloor", ((fl?.cx ?: 0.0) * aspect).toFloat(), (fl?.cy ?: 0.0).toFloat(), ((fl?.rx ?: 0.0) * aspect).toFloat(), (fl?.ry ?: 0.0).toFloat())
        p.f4("uCausticB", ((fl?.strength ?: 0.0) * s.glareScale).toFloat(), 0f, 0f, 0f)
        val w = rig.wave
        p.f4("uWave", (w?.mode ?: 0).toFloat(), (w?.frequency ?: 0.0).toFloat(), (w?.speed ?: 0.0).toFloat(), ((w?.strength ?: 0.0) * s.glareScale).toFloat())
        p.f4("uWaveB", ((w?.cx ?: 0.0) * aspect).toFloat(), (w?.cy ?: 0.0).toFloat(), (w?.radius ?: 0.0).toFloat(), (w?.separation ?: 0.0).toFloat())
        val region = s.shield
        p.f4("uShield", (region.cx * aspect).toFloat(), region.cy.toFloat(), (region.w * aspect / 2).toFloat(), (region.h / 2).toFloat())
        p.f4("uShieldB", (w?.shield ?: 0.0).toFloat(), 0f, 0f, 0f)
        fullscreen()
    }

    private fun bindScreen() {
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        gx.glViewport(0, 0, glWidth, glHeight)
    }

    /** 图形组与文字组各画进自己的 FBO 并做 bloom；返回两组的辉光贴图。 */
    private fun renderGroups(s: LSceneBase, fieldTime: Double): IntArray {
        var glowG = 0
        if (!textOnly) {
            fboG.bind()
            gx.glClearColor(0f, 0f, 0f, 0f)
            gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            gx.glDisable(GLES30.GL_BLEND)
            drawField(s, fieldTime)
            gx.glEnable(GLES30.GL_BLEND)
            gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            drawQuads(s.graphics, s.camera)
            if (bloomK > 0) glowG = bloom(fboG, chainG, BLOOM_GRAPHICS)
        }
        // 文字组：十字爆闪 → 光斑 → 径迹 → 光晕 → 字 → 闪点，带 bloom。
        fboT.bind()
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        drawQuads(s.bursts, s.camera)
        drawQuads(s.layers.spots, s.camera)
        drawQuads(s.layers.tracks, s.camera)
        drawQuads(s.layers.halos, s.camera)
        drawQuads(s.layers.glyphs, s.camera)
        drawQuads(s.layers.stars, s.camera)
        val glowT = if (textBloomK > 0) bloom(fboT, chainT, BLOOM_TEXT) else 0
        return intArrayOf(glowG, glowT)
    }

    private fun composeGroups(s: LSceneBase, glow: IntArray) {
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        if (!textOnly) combineOnto(fboG, glow[0], BLOOM_GRAPHICS[0] * bloomK)
        combineOnto(fboT, glow[1], BLOOM_TEXT[0] * textBloomK)
        drawQuads(s.front, s.camera)
    }

    /** 把一层场景合到屏幕：不透明、不缩放、不模糊时直接合；否则先画进 fboL，按需高斯模糊，再缩放、乘透明度贴上。 */
    private fun drawLayer(s: LSceneBase, fieldTime: Double, alpha: Double, scale: Double, blurCss: Double) {
        val glow = renderGroups(s, fieldTime)
        if (alpha >= 0.999 && kotlin.math.abs(scale - 1) < 1e-4 && blurCss < 0.01) {
            bindScreen()
            composeGroups(s, glow)
            return
        }
        val l = fboL ?: LFbo(glWidth, glHeight).also { fboL = it }
        l.bind()
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        composeGroups(s, glow)
        var tex = l.tex
        if (blurCss >= 0.01) {
            val b1 = fboB1 ?: LFbo(max(2, glWidth / 2), max(2, glHeight / 2)).also { fboB1 = it }
            val b2 = fboB2 ?: LFbo(b1.w, b1.h).also { fboB2 = it }
            // Pixi BlurFilter 的强度按 CSS 像素；这里取 σ ≈ 0.6 × 强度（舞台像素），半分辨率里再减半，一个抽头走 σ/2。
            val sigma = 0.3 * blurCss * css
            gx.glDisable(GLES30.GL_BLEND)
            blurP.use()
            blurP.i1("uTex", 0)
            b1.bind(); bindTex(0, l.tex)
            blurP.f2("uStep", (sigma / 2 / b1.w).toFloat(), 0f)
            fullscreen()
            b2.bind(); bindTex(0, b1.tex)
            blurP.f2("uStep", 0f, (sigma / 2 / b2.h).toFloat())
            fullscreen()
            tex = b2.tex
        }
        bindScreen()
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        layerP.use()
        layerP.i1("uTex", 0)
        bindTex(0, tex)
        layerP.f1("uAlpha", alpha.coerceIn(0.0, 1.0).toFloat())
        layerP.f1("uScale", scale.toFloat())
        fullscreen()
    }

    override fun glRender(frame: FxGlFrame) {
        audio.sample(frame.wallTime, frame.paused, frame.bass, frame.treble, frame.power)
        val time = frame.time
        val units = program.units
        val active = lumiereUnitAt(program, time)
        val layerFrames = lumiereSceneFrames(program, active, time, transitions)

        // 场景缓存：留当前、前后各一段与正在合成的；每帧最多预建一个（下一段或片尾卡）。
        val keep = layerFrames.map { it.index }.toMutableSet().apply { add(active); add(active + 1); add(active - 1) }
        scenes.keys.filter { it !in keep }.forEach { scenes.remove(it)?.release() }
        var built = false
        for (lf in layerFrames) if (!scenes.containsKey(lf.index)) { scene(lf.index); built = true }
        val lyricEnd = program.lyricEndTime
        val cf = if (wantCredits && lyricEnd != null) lumiereCreditsFrame(time, lyricEnd) else LCREDITS_INACTIVE
        if (!built && !env.preview) {
            if (active + 1 < units.size && !scenes.containsKey(active + 1)) scene(active + 1)
            else if (credits == null && wantCredits && lyricEnd != null && time >= lyricEnd - 4) credits = newCredits()
        }
        if (cf.active && credits == null) credits = newCredits()

        bindScreen()
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        val (darkRgb, darkAlpha) = dark
        if (darkAlpha > 0.002) {
            solid.use()
            solid.f4("uColor", (darkRgb[0] * darkAlpha).toFloat(), (darkRgb[1] * darkAlpha).toFloat(), (darkRgb[2] * darkAlpha).toFloat(), darkAlpha.toFloat())
            fullscreen()
        }
        for (lf in layerFrames) {
            val alpha = lf.alpha * cf.lyricAlpha
            if (alpha <= 0.002) continue
            val s = scene(lf.index)
            s.update(time, audio, lightIntensity, audioResponse, fogDensity)
            drawLayer(s, time, alpha, lf.scale, max(lf.blur, cf.lyricBlur))
        }
        val c = credits
        if (c != null && lyricEnd != null && cf.active && cf.posterAlpha > 0.002) {
            val elapsed = time - lyricEnd
            c.update(elapsed)
            drawLayer(c, max(0.0, elapsed), cf.posterAlpha, cf.posterScale, 0.0)
        }
        bindScreen()
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        drawQuads(overlay, null)
        gx.glDisable(GLES30.GL_BLEND)
    }

    private fun newCredits() = LCreditsScene(env, W, H, css, band, textOnly, atlas, uploadFn, freeFn)

    override fun glRelease() {
        scenes.values.forEach { it.release() }
        scenes.clear()
        credits?.release()
        credits = null
        if (::field.isInitialized) {
            listOf(field, sprite, downP, upP, combine, solid, layerP, blurP).forEach { it.release() }
            gx.glDeleteVertexArrays(2, intArrayOf(emptyVao, vao), 0)
            gx.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
            gx.glDeleteTextures(1, intArrayOf(atlas), 0)
        }
        if (::fboG.isInitialized) { fboG.release(); fboT.release(); chainG.release(); chainT.release() }
        fboL?.release(); fboB1?.release(); fboB2?.release()
        fboL = null; fboB1 = null; fboB2 = null
    }
}

/**
 * 一个场景单元（轨迹过渡时是整首歌，否则是一个段落）：光位、背景歌词碎片、星空、线稿、浮尘、歌词窗口、十字爆闪、运镜。
 * 只由 t 决定，每帧把各层写成精灵四边形。lines 是单元里的歌词，镜头的 lines 是它们的下标。
 */
internal class LumiereScene(
    env: FxEnv,
    private val unit: LUnit,
    private val lines: List<FxLine>,
    band: LBand,
    private val W: Double,
    private val H: Double,
    private val css: Double,
    private val textOnly: Boolean,
    moteScale: Double,
    atlas: Int,
    upload: (Bitmap) -> Int,
    free: (Int) -> Unit,
) : LSceneBase() {
    private val t = env.tuning
    private val aspect = W / H
    val palette = resolveLumierePalette(env.theme, t.float("themeColorMix").toDouble())
    override val light: Rgb get() = palette.light
    private val shots = unit.shots
    private val seed = unit.seed
    val lead: LumiereProfile = leadShot(shots).profile
    override val shield: RegionSpec get() = lead.region
    private val rigs: List<LightRig> = shots.mapIndexed { i, shot ->
        val rng = FxRng(fxHash("$seed:$i:${shot.profile.kind}:light"))
        shot.profile.light(RigCtx(aspect) { rng.next() })
    }
    private val lineArts: List<LLineArt>? = if (t.bool("lineArt") && !textOnly) shots.mapIndexed { i, shot ->
        val rng = FxRng(fxHash("$seed:$i:${shot.profile.kind}:art"))
        LLineArt(shot.profile.lineArt(RigCtx(aspect) { rng.next() }), H)
    } else null
    private val motes = LMotes(W, H, "$seed:motes", lead.motes, (lead.motes.count * t.float("moteAmount") * moteScale).roundToInt(), LAtlas.DOT)
    private val unitDuration = unit.endTime - unit.startTime
    private val canOpen = unit.opening && unitDuration >= 2 && !textOnly
    private val starSpec: StarfallSpec? = lead.starfall?.let { base ->
        if (canOpen) base.copy(opening = min(base.opening, max(0.8, unitDuration * 0.4))) else base
    }
    private val starfall = if (starSpec != null && !textOnly) LStarfall(W, H, seed, starSpec, css) else null
    private val opening = canOpen && starSpec != null
    private val ignition = if (opening) starfallIgnition(starSpec!!) else 0.0
    private val starOffset = if (starSpec != null && !opening) starSpec.opening + 20 else 0.0
    private val frontMotes = lead.front?.takeIf { t.bool("frontBokeh") && !textOnly }?.let { LMotes(W, H, "$seed:front", it, it.count, LAtlas.BOKEH) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = FxFonts.typeface(env.theme.fontStyle, env.theme.fontWeight) }
    private val keywordColors = if (t.bool("keywordColors")) env.theme.wordColors else null
    private val echo: LEcho? = t.float("echo").toDouble().takeIf { it > 0 && !textOnly }?.let { amount ->
        LEcho(lines, H, aspect, seed, lead.echoSize ?: 0.34, amount, keywordColors, textPaint, upload, free)
    }
    /** 熄灯转场：段落末尾光一起暗下去。 */
    private val fadeOut = unit.transitionOut?.takeIf { it.kind == LTR_LIGHTS_OUT }

    private val window = LumiereWindow(
        lines = lines,
        height = H,
        band = band,
        region = LRegion(lead.region.cx * aspect, lead.region.cy, lead.region.w * aspect, lead.region.h),
        heroPx = lead.heroSize * H * env.fontScale,
        neighbors = if (t.string("windowNeighbors") == "1") 1 else 2,
        typographyOf = { typographyOfLine(shots, it) },
        decayStrength = lead.decay.strength * t.float("decay"),
        decayDelay = lead.decay.delay,
        alwaysFly = t.bool("trails"),
        seed = seed,
        paint = textPaint,
        wordColors = keywordColors,
        litColor = palette.lit,
        css = css,
        atlasTexture = atlas,
        upload = upload,
        free = free,
    )
    private val burstTriggers: List<LBurstTrigger> = shots.flatMapIndexed { shotIndex, shot ->
        val spec = shot.profile.burst ?: return@flatMapIndexed emptyList()
        val covered = shot.lines.toSet()
        val color = mixRgb(palette.light, spec.tint, 0.85)
        planBursts(spec, lines.indices.map { if (it in covered) window.glyphTimes(it) else emptyList() }, "$seed:$shotIndex").map { tr ->
            val kw = window.glyphKeyword(tr.lineIndex, tr.glyphIndex)
            LBurstTrigger(tr.lineIndex, tr.glyphIndex, tr.time, tr.size * spec.size, tr.dy, if (kw != null) keywordBurstColor(color, palette.light, kw) else color)
        }
    }.sortedBy { it.time }
    private val hideTrails = t.bool("hideTrails")
    private val unlitOpacity = t.float("unlitOpacity").toDouble()

    // 每帧的输出（其余在 LSceneBase）
    override var rig: LightRig = rigs[0]; private set
    init {
        graphics.texture(atlas); bursts.texture(atlas); front.texture(atlas)
    }

    private val atlasTex = atlas

    private fun activeShot(time: Double): Int {
        var index = 0
        for (i in shots.indices) if (shots[i].startTime <= time) index = i
        return index
    }

    fun update(time: Double, audio: LumiereAudio, lightIntensity: Double, response: Double, fogDensity: Double) {
        val local = time - unit.startTime
        val enter = if (opening) lsmooth((local - ignition + 0.4) / 1.6) else 1.0
        val ignite = if (opening && local >= ignition) 1.8 * kotlin.math.exp(-(local - ignition) / 0.35) else 0.0
        val exit = fadeOut?.let { 1 - lsmooth((time - it.startTime) / max(it.endTime - it.startTime, 0.05)) } ?: 1.0
        val intensity = enter * exit
        lumiereCamera(camera, time, W, H, lead.camera, unit.startTime, unit.endTime, unit.sections, motionOf())

        // 正在进行的爆闪（最多 MAX_BURSTS 个），以及它们给光场的一下提亮。
        bursts.clear(); bursts.texture(atlasTex)
        var boost = 0.0
        var shown = 0
        for (tr in burstTriggers) {
            val age = time - tr.time
            if (age < 0 || age > BURST_DURATION) continue
            boost += burstLightBoost(age)
            if (shown < MAX_BURSTS) {
                val a = window.glyphAnchor(tr.lineIndex, tr.glyphIndex, time)
                drawBurst(age, a[0], a[1] + a[2] * tr.dy, a[2] * tr.size, tr.color, bursts)
                shown++
            }
        }
        boost = min(boost, 0.45)

        // 光位：当前镜头的光束渐强、上一个镜头的渐弱，两套都进光场（超过上限时留最亮的）。
        val index = activeShot(time)
        val sinceShot = time - shots[index].startTime
        val handoff = if (index > 0) lsmooth(sinceShot / 0.9) else 1.0
        val glareK = if (index > 0) lcubic(sinceShot / 1.6) else 1.0
        val bass = min(1.0, audio.bass) * response
        fun drive(i: Int, weight: Double) = resolveBeams(rigs[i], time, aspect, intensity * lightIntensity * (1 + boost) * weight, bass, palette.light, time - shots[i].startTime)
        var b = drive(index, handoff)
        if (handoff < 1) b = (b + drive(index - 1, 1 - handoff)).sortedByDescending { it.intensity }.take(LUMIERE_MAX_BEAMS)
        beams = b
        rig = if (handoff < 1 || glareK < 1) blendRig(rigs[index - 1], rigs[index], handoff, glareK) else rigs[index]
        fogScale = fogDensity * (1 + boost * 0.5) * (1 + 0.2 * min(1.0, audio.power) * response)
        glareScale = intensity * lightIntensity * (1 + boost * 1.5 + ignite)

        graphics.clear(); graphics.texture(atlasTex)
        front.clear(); front.texture(atlasTex)
        if (!textOnly) {
            echo?.let {
                it.update(time, beams, palette.light, lsmooth(local / 1.2) * exit, graphics)
                graphics.texture(atlasTex)
            }
            starfall?.update(local + starOffset, time, beams, palette.light, 1.0, graphics)
            lineArts?.forEachIndexed { shotIndex, art ->
                val shot = shots[shotIndex]
                val begin = if (shotIndex == 0) unit.startTime + ignition - 0.6 else shot.startTime - 0.6
                val out = if (shotIndex == shots.size - 1) 1.0 else 1 - lsmooth((time - shot.endTime) / 0.8)
                val base = lsmooth((time - begin) / 1.2) * out
                val fade = base * shot.profile.artGain
                if (fade > 0.003) art.update(time, (time - begin) / 3.6, fade, beams, palette.light, graphics)
            }
            motes.update(time, beams, palette.light, 1 + 0.5 * min(1.0, audio.treble) * response, graphics)
            frontMotes?.update(time, beams, palette.light, 1.0, front)
        }
        layers.spots.clear(); layers.tracks.clear(); layers.halos.clear(); layers.glyphs.clear(); layers.stars.clear()
        window.update(LWindowFrame(time, beams, palette.lit, palette.unlit, unlitOpacity, lsmooth(local / 0.6), hideTrails), layers)
    }

    private val motionValue = if (env.reduceMotion) 0.0 else env.theme.intensity.factor.toDouble()
    private fun motionOf() = motionValue

    override fun release() {
        window.releaseAll()
        echo?.releaseAll()
    }
}
