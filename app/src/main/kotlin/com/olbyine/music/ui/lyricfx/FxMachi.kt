// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景（machi）：移植自 folia-major visualizer/machi。正交斜俯视的微缩街角，三个场景（每首歌按种子挑一个，也可以在设置里定）：
// 便利店（MachiKonbini.kt）、路边加油站（MachiStation.kt）、城寨窄巷（MachiKowloon.kt）。场景交出几何、招牌、灯与构图
// （MachiScene.kt 的场景接口），这里只管画：广告屏逐字点亮当前行，跑马灯放下一句 / 译文；时间（自动按本机时钟）与天气
// （自动按歌）决定天色、灯、雨雪雾。有阴影（月光 / 太阳）、湿路面倒影、描边、辉光与横向光条、景深与移轴（MachiPost.kt）、
// 路过的车、旗、路灯光柱、白气（MachiActors.kt）；画面上单指拖动转镜头、双指缩放平移，松手 8 秒回位。
// 与上游的差别：节拍跟播放器的实时节拍与低 / 高频起音（上游读离线节拍表与鼓点表）；招牌图标换成自己画的三个；
// 场景按 ui 一次建好，换歌、换主题时整个重建（没有上游的换歌淡入淡出）；没有画质自动降级与 FXAA / SMAA（用 4× 多重采样）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val MACHI_SETTINGS = listOf(
    FxSettingGroup("环境", listOf(
        FxSetting.Choice("scene", "场景", "auto", listOf("auto" to "自动", "konbini" to "便利店", "station" to "加油站", "kowloon" to "城寨"),
            hint = "自动：每首歌按歌曲挑一个"),
        FxSetting.Choice("timeOfDay", "时间", "auto", listOf("auto" to "自动", "day" to "白天", "dusk" to "黄昏", "night" to "夜晚"),
            hint = "自动：按本机时钟，傍晚入夜、清晨天亮"),
        FxSetting.Choice("weather", "天气", "auto", listOf("auto" to "自动", "clear" to "晴", "rain" to "雨", "snow" to "雪", "fog" to "雾"),
            hint = "自动：每首歌按歌曲随机定一种"),
        FxSetting.Toggle("showText", "大屏显示歌词", true, hint = "关掉时大屏只放曲名卡"),
        FxSetting.Toggle("liveBeat", "跟着节拍", true,
            hint = "霓虹轮流随拍亮起，湿路面上随底鼓荡开涟漪（干路面上是光斑一跳），大屏随军鼓闪一下；关掉时按「模拟节拍」走"),
        FxSetting.Toggle("simulatedBeat", "模拟节拍", true, hint = "不跟节拍时，霓虹和大屏按固定节拍轻轻起伏"),
    )),
    FxSettingGroup("镜头", listOf(
        FxSetting.Toggle("motion", "运镜", false, hint = "镜头在静止位置附近缓慢地转、推拉、平移"),
        FxSetting.Slider("motionSpeed", "运镜速度", 1f, .25f, 3f, .05f),
        FxSetting.Slider("viewAzimuth", "转角", 0f, -75f, 75f, 1f,
            hint = "也可以直接在画面上拖：单指转镜头，双指缩放、平移；松手 8 秒后慢慢回到这里设的位置"),
        FxSetting.Slider("viewElevation", "俯仰", 0f, -11f, 39f, 1f),
        FxSetting.Slider("viewZoom", "缩放", 1f, .5f, 2.2f, .05f),
        FxSetting.Slider("panX", "左右平移", 0f, -5f, 5f, .1f),
        FxSetting.Slider("panZ", "前后平移", 0f, -5f, 5f, .1f),
    )),
    FxSettingGroup("景深", listOf(
        FxSetting.Slider("aperture", "光圈", 8f, 1.4f, 16f, .1f, format = { "f/%.1f".format(it) },
            hint = "f 值越小光圈越大：清晰的那一层越薄，焦外越虚，灯光和霓虹虚成圆形的光斑。f/8 是原来的微缩感。"),
        FxSetting.Slider("dof", "景深强度", 1f, 0f, 2f, .05f, hint = "离对焦处越远越虚；0 是关掉。"),
        FxSetting.Slider("dofRange", "清晰范围", 1f, .3f, 3f, .05f),
        FxSetting.Slider("tiltShift", "移轴", .3f, 0f, 1f, .05f, hint = "画面上下两头虚掉，像微缩模型的照片。"),
        FxSetting.Choice("focus", "对焦", "center", listOf("center" to "画面中心", "lyrics" to "歌词屏", "manual" to "手动"),
            hint = "画面中心：镜头绕着转的那一点。歌词屏：对在场景里的歌词屏上。手动：从画面中心往前或往后挪。"),
        FxSetting.Slider("focusOffset", "对焦前后", 0f, -10f, 10f, .1f),
    )),
    FxSettingGroup("画质", listOf(
        FxSetting.Toggle("glow", "辉光与光条", true, hint = "夜里灯和招牌晕开的光，以及横向的镜头光条。"),
        FxSetting.Toggle("outline", "描边", true, hint = "物体轮廓上一圈细细的深色描线。"),
        FxSetting.Choice("shadows", "阴影", "low", listOf("off" to "关", "low" to "低", "high" to "高"), hint = "月光和太阳的投影。"),
        FxSetting.Choice("reflections", "倒影", "low", listOf("off" to "关", "low" to "低", "high" to "高"),
            hint = "湿路面上灯和招牌的倒影；只在路面湿的时候才画。"),
    )),
)

internal val MachiStyle = FxStyle(
    id = "machi",
    label = "町景",
    description = "街角的微缩景（便利店、加油站、城寨），广告屏逐字点亮歌词，时间与天气会变",
    order = 98,
    previewSeed = "machi",
    glyph = FxGlyphs.MACHI,
    settings = MACHI_SETTINGS + FX_BACKEND_GROUP,
    quickControls = listOf("weather", "timeOfDay", "motion"),
    backdrop = FxBackdrop.NONE,
    create = { env -> fxGpuRenderer(env) { vk -> MachiRenderer(env, vk) } },
)

private const val PIF = PI.toFloat()
private const val DEG = PIF / 180f
private const val SWITCH_SECONDS = .3f
private const val PREHEAT_LEAD = 2.5
private const val SCREEN_TEX_W = 1280
private const val CELLS_X = 150
private const val LED_TEX_W = 4096
private const val LED_TEX_H = 96
private const val LED_DOTS = 18f
private const val CAMERA_DISTANCE = 60f
private const val MAX_SLOTS = 128

private val DIR_NIGHT = norm3(-6.5f, 14f, -5f)
private val DIR_DUSK = norm3(-11f, 5.5f, 6f)
private val DIR_DAY = norm3(-6f, 16f, 8f)

private fun norm3(x: Float, y: Float, z: Float): FloatArray { val l = sqrt(x * x + y * y + z * z); return floatArrayOf(x / l, y / l, z / l) }
private fun lerp3(out: FloatArray, a: FloatArray, b: FloatArray, t: Float): FloatArray {
    for (i in 0 until 3) out[i] = a[i] + (b[i] - a[i]) * t
    return out
}
private fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

/** 一个程序和它的 uniform 位置缓存。 */
private class MProg(vs: String, fs: String) {
    val id = gx.program(vs, fs)
    private val locs = HashMap<String, Int>()
    fun loc(name: String) = locs.getOrPut(name) { gx.glGetUniformLocation(id, name) }
    fun use() = gx.glUseProgram(id)
    fun f1(n: String, v: Float) = gx.glUniform1f(loc(n), v)
    fun f2(n: String, a: Float, b: Float) = gx.glUniform2f(loc(n), a, b)
    fun f3(n: String, v: FloatArray) = gx.glUniform3f(loc(n), v[0], v[1], v[2])
    fun f3(n: String, a: Float, b: Float, c: Float) = gx.glUniform3f(loc(n), a, b, c)
    fun f4(n: String, v: FloatArray) = gx.glUniform4f(loc(n), v[0], v[1], v[2], v[3])
    fun f4v(n: String, v: FloatArray, count: Int) = gx.glUniform4fv(loc(n), count, v, 0)
    fun f3v(n: String, v: FloatArray, count: Int) = gx.glUniform3fv(loc(n), count, v, 0)
    fun i1(n: String, v: Int) = gx.glUniform1i(loc(n), v)
    fun m4(n: String, m: FloatArray) = gx.glUniformMatrix4fv(loc(n), 1, false, m, 0)
    fun release() = gx.glDeleteProgram(id)
}

/** 一段顶点：VAO、VBO、顶点数。 */
private class MMesh(val vao: Int, val buffers: IntArray, val count: Int) {
    fun release() {
        gx.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        gx.glDeleteBuffers(buffers.size, buffers, 0)
    }
}

private fun vbo(data: FloatArray, size: Int = data.size): Int {
    val id = GlKit.gen(gx::glGenBuffers)
    gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id)
    val fb = GlKit.floats(max(1, size))
    fb.put(data, 0, size).position(0)
    gx.glBufferData(GLES30.GL_ARRAY_BUFFER, max(1, size) * 4, fb, GLES30.GL_STATIC_DRAW)
    return id
}

/** 属性：位置、尺寸（float 个数）、偏移（float 个数）。 */
private fun attribs(stride: Int, vararg spec: Triple<Int, Int, Int>, divisor: Int = 0) {
    for ((loc, n, off) in spec) {
        gx.glEnableVertexAttribArray(loc)
        gx.glVertexAttribPointer(loc, n, GLES30.GL_FLOAT, false, stride * 4, off * 4)
        if (divisor > 0) gx.glVertexAttribDivisor(loc, divisor)
    }
}

private fun worldMesh(f: MachiFloats): MMesh {
    val vao = GlKit.gen(gx::glGenVertexArrays)
    gx.glBindVertexArray(vao)
    val b = vbo(f.data, f.size)
    attribs(MACHI_STRIDE, Triple(0, 3, 0), Triple(1, 3, 3), Triple(2, 1, 6), Triple(3, 1, 7))
    gx.glBindVertexArray(0)
    return MMesh(vao, intArrayOf(b), f.vertexCount)
}

private fun newTexture(): Int {
    val id = GlKit.gen(gx::glGenTextures)
    gx.glBindTexture(GLES30.GL_TEXTURE_2D, id)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    return id
}

private fun upload(tex: Int, bmp: Bitmap, mipmap: Boolean = true) {
    gx.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
    gx.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
    if (mipmap) gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
    else gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
}

private val TAXI_LAMP = floatArrayOf(1.6f, 1.25f, .6f)
private val MACHI_SCENE_IDS = listOf("konbini", "station", "kowloon")

/** 场景：设置里定的，或按种子挑（scenes/index.ts 的 resolveMachiSceneId）。 */
private fun machiSceneId(setting: String, seed: String) =
    if (setting in MACHI_SCENE_IDS) setting else MACHI_SCENE_IDS[machiSeedIndex(seed, "machi-scene", MACHI_SCENE_IDS.size)]

private const val DEPTH_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uLightVP;
uniform mat4 uModel;
void main() { gl_Position = uLightVP * uModel * vec4(aPos, 1.0); }
"""

private const val DEPTH_FS = """#version 300 es
precision mediump float;
out vec4 fragColor;
void main() { fragColor = vec4(1.0); }
"""

private class MachiTuning(t: FxTuning) {
    val scene = t.string("scene")
    val timeOfDay = t.string("timeOfDay")
    val weather = t.string("weather")
    val showText = t.bool("showText")
    val simulatedBeat = t.bool("simulatedBeat")
    val liveBeat = t.bool("liveBeat")
    val motion = t.bool("motion")
    val motionSpeed = t.float("motionSpeed")
    val azimuth = t.float("viewAzimuth")
    val elevation = t.float("viewElevation")
    val zoom = t.float("viewZoom")
    val panX = t.float("panX")
    val panZ = t.float("panZ")
    val aperture = t.float("aperture")
    val dof = t.float("dof")
    val dofRange = t.float("dofRange")
    val tiltShift = t.float("tiltShift")
    val focus = t.string("focus")
    val focusOffset = t.float("focusOffset")
    val glow = t.bool("glow")
    val outline = t.bool("outline")
    val shadows = t.string("shadows")
    val reflections = t.string("reflections")
}

/** 广告大屏的一张牌面贴图（上半未唱、下半唱到）。 */
private class ScreenSlot(val tex: Int) {
    var key = ""
    var layout: MachiBoardLayout? = null
    var usedAt = 0L
}

/** 一块贴图招牌在招牌顶点流里的位置。 */
private class SignRange(val first: Int, val count: Int)

/** 一条跑马灯：在招牌流里的位置、贴图、当前文字与滚动。 */
private class LedState(val led: MachiLed, val range: SignRange, val tex: Int) {
    var text: String? = null
    var used = 1f
    var window = .3f
    var scroll = 0f
    val aspect = led.place.w / led.place.h
}

private class MachiRenderer(env: FxEnv, vulkan: Boolean = false) :
    FxGlRenderer(
        env,
        if (env.preview) min(1f, 1.5f / env.density) else min(1f, 2f / env.density),
        vulkan,
        // 正式画面：按原分辨率渲染，时域超分到接近屏幕分辨率再输出
        if (env.preview) min(1f, 1.5f / env.density) else max(min(1f, 2f / env.density), min(1f, 3f / env.density)),
    ) {
    private val tuning = MachiTuning(env.tuning)
    private val seed = env.song.seed
    private val lines = env.lines
    private val staticMode = env.reduceMotion
    private val intensity = env.theme.intensity.factor
    private val sceneId = machiSceneId(tuning.scene, seed)
    private val palette = resolveMachiPalette(env.theme, seed, sceneId)
    private val font = MachiFont(env.theme, env.theme.fontWeight)
    private val measure = MachiMeasure(font)
    private val lightningTimes = machiLightningTimes(lines)
    private val weatherKind = machiWeatherKind(tuning.weather, seed)
    private val envTarget = machiEnvTarget(machiDaylight(tuning.timeOfDay), weatherKind)
    private val envState = machiEnvState(envTarget)
    private val look = MachiLook()
    private val audio = MachiAudioFollower()
    private val beat = MachiBeat()
    private val liveBeat = MachiLiveBeat()
    private var thump = 0f
    private val kickAge = floatArrayOf(-1f, -1f, -1f, -1f)
    private val kickAmp = FloatArray(4)
    private val linear = HashMap<String, FloatArray>()

    // —— 场景 ————————————————————————————————————————————————————————————
    private lateinit var slots: MachiSlots
    private lateinit var scene: MachiScene
    private val sceneFrame = MachiSceneFrame()
    private val slotData = FloatArray(MAX_SLOTS * 4)

    // —— GL 资源 ——————————————————————————————————————————————————————————
    private var fbo = 0
    private var colorRb = 0
    private var depthRb = 0
    private lateinit var world: MProg
    private lateinit var sign: MProg
    private lateinit var screen: MProg
    private lateinit var led: MProg
    private lateinit var sky: MProg
    private lateinit var rainProg: MProg
    private lateinit var splashProg: MProg
    private lateinit var dripProg: MProg
    private lateinit var snowProg: MProg
    private lateinit var solid: MMesh
    private lateinit var glass: MMesh
    private val partSolid = ArrayList<MMesh>()
    private val partGlass = ArrayList<MMesh>()
    private lateinit var signs: MMesh
    private lateinit var skyQuad: MMesh
    private lateinit var rain: MMesh
    private lateinit var splash: MMesh
    private lateinit var drip: MMesh
    private lateinit var snow: MMesh
    private val textures = ArrayList<Int>()
    private var post: MachiPost? = null
    // —— 时域超分（Arm ASR）：相机按 Halton 抖动，多重采样关掉 ——————————————————————
    private var asr: MachiAsr? = null
    private val asrFrame = MachiAsrFrame()
    private val jitter = FloatArray(2)
    private val curVP = FloatArray(16)
    private val prevVP = FloatArray(16)
    private var prevVPValid = false
    private val prevCarModel = FloatArray(16)
    private var prevCarValid = false
    private var prevPartModels: Array<FloatArray> = emptyArray()
    private var partsPrimed = false
    private val invTmp = FloatArray(16)

    // —— 车、旗、光柱、白气（actors/、fx/lightCones、fx/steam） ——————————————————————
    private lateinit var carMesh: MMesh
    private lateinit var taxiMesh: MMesh
    private lateinit var poleMesh: MMesh
    private var flagVao = 0
    private var flagBuf = 0
    private var flagData = FloatArray(0)
    private var flagFb: FloatBuffer = GlKit.floats(1)
    private val flagTex = ArrayList<Int>()
    private var glowFx: MachiGlowFx? = null
    private val trafficChance = when (env.theme.intensity) { FxIntensity.CALM -> .4f; FxIntensity.CHAOTIC -> .78f; else -> .6f }
    private var carPass: MachiCarPass? = null
    private val carAt = FloatArray(4)
    private val carBody = FloatArray(3)
    private val carGlass = MachiColor.linear(MachiColor.hex("#1a2130"))
    private val carQuad = FloatArray(12 * 8)
    private val carQuadFb: FloatBuffer = GlKit.floats(carQuad.size)
    private var carQuadVao = 0
    private var carQuadBuf = 0
    private val steamTint = MachiColor.linear(MachiColor.hex("#dde6f2"))
    private val steamColor = FloatArray(3)
    private val coneColor = FloatArray(3)

    // —— 阴影与倒影 ——————————————————————————————————————————————————————————
    private lateinit var depthProg: MProg
    private var shadowFbo = 0
    private var shadowTex = 0
    private var shadowSize = 1
    private val shadowVP = FloatArray(16)
    private val shadowDir = floatArrayOf(9f, 9f, 9f)
    private var shadowValid = false
    private var reflFbo = 0
    private var reflTex = 0
    private var reflDepth = 0
    private var reflW = 1
    private var reflH = 1
    private val reflMatrix = FloatArray(16)
    private var reflReady = false
    private val mirror = FloatArray(16)
    private val mirrorView = FloatArray(16)
    private val mirrorVP = FloatArray(16)
    private val postFrame = MachiPostFrame()

    private val boardFaces = ArrayList<SignRange>()
    private val signRanges = ArrayList<SignRange>()
    private val poolFaces = ArrayList<SignRange>()
    private val shadowFaces = ArrayList<SignRange>()
    private val ledStates = ArrayList<LedState>()
    private var sceneTex = IntArray(0)
    private var poolRoundTex = 0

    // —— 大屏与跑马灯 ——————————————————————————————————————————————————————
    private val screenW = if (env.preview) SCREEN_TEX_W / 2 else SCREEN_TEX_W
    private var screenFaceW = 1f
    private var screenFaceH = 1f
    private var screenHalf = 1
    private var screenBitmap: Bitmap? = null
    private val pool = ArrayList<ScreenSlot>()
    private var current: ScreenSlot? = null
    private var pendingSlot: ScreenSlot? = null
    private var switchElapsed = SWITCH_SECONDS
    private var usedCounter = 0L
    private var boardTarget = Int.MIN_VALUE
    private val reveal = FloatArray(3)
    private val rowBottom = floatArrayOf(1f, 1f, 1f)
    private var chorusGlow = 0f
    private val ledW = if (env.preview) LED_TEX_W / 2 else LED_TEX_W
    private val ledH = if (env.preview) LED_TEX_H / 2 else LED_TEX_H
    private var ledBitmap: Bitmap? = null

    // —— 时钟与状态 ——————————————————————————————————————————————————————
    private var lastWall = -1.0
    private var ambient = 0f
    private var lastAutoCheck = 0.0
    private var chorus = 0f
    private var motionWeight = 0f
    private var motionTime = 0f
    private var environmentMoving = false

    // —— 镜头 ——————————————————————————————————————————————————————————
    private val aspect = glWidth / max(1f, glHeight.toFloat())
    private var homeAz = 0f
    private var homeEl = 30 * DEG
    private var homeZoom = 1.5f
    private var halfHeight = 8f
    private val base = FloatArray(3)
    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val eye = FloatArray(3)
    private val camDir = FloatArray(3)
    private val camRight = FloatArray(3)
    private var zoom = 1f
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val model = FloatArray(16)

    // —— 每帧的颜色与灯 ——————————————————————————————————————————————————
    private val skyTop = FloatArray(3)
    private val skyBottom = FloatArray(3)
    private val hemiSky = FloatArray(3)
    private val hemiGround = FloatArray(3)
    private val moon = FloatArray(3)
    private val hemiSkyI = FloatArray(3)
    private val hemiGroundI = FloatArray(3)
    private val sunDir = FloatArray(3)
    private val sunColor = FloatArray(3)
    private val mistColor = FloatArray(3)
    private var mistAmount = 0f
    private val wind = FloatArray(2)
    private val roofData = FloatArray(16)
    private val roofY = FloatArray(4)
    private var haze = 0f
    private var lightning = 0f
    private val tmp = FloatArray(3)
    private val tmp2 = FloatArray(3)

    private fun lin(key: String): FloatArray = linear.getOrPut(key) { MachiColor.linear(if (key.startsWith("#")) MachiColor.hex(key) else palette[key]) }
    private fun linHex(hex: Int): FloatArray = MachiColor.linear(hex)

    // ---------------------------------------------------------------------------------------------
    // 建立

    override fun glSetup() {
        slots = MachiSlots()
        val ctx = MachiSceneCtx(slots, palette, font, env.song, lines, seed, env.theme, ::lin)
        scene = when (sceneId) {
            "station" -> StationScene(ctx)
            "kowloon" -> KowloonScene(ctx)
            else -> KonbiniScene(ctx)
        }
        scene.build()
        homeAz = scene.viewAz; homeEl = scene.viewEl; homeZoom = scene.viewZoom; zoom = homeZoom
        wind[0] = sin(scene.windYaw) * .06f; wind[1] = cos(scene.windYaw) * .06f
        scene.roofs.take(4).forEachIndexed { i, r -> for (k in 0 until 4) roofData[i * 4 + k] = r[k]; roofY[i] = r[4] }
        for (i in scene.roofs.size until 4) { roofData[i * 4] = 1e3f; roofData[i * 4 + 2] = 1e3f; roofY[i] = -1e3f }
        screenFaceW = scene.boardW; screenFaceH = scene.boardH
        screenHalf = max(8, (screenW * (screenFaceH / screenFaceW)).roundToInt())
        // 车、旗杆：各自一条实体流，和场景共用颜色槽
        val carGeo = MachiGeo(slots); val taxiGeo = MachiGeo(slots); val poleGeo = MachiGeo(slots)
        buildMachiCar(carGeo, slots, taxiGeo)
        buildMachiFlagPoles(poleGeo, slots, scene.flags)
        check(slots.size <= MAX_SLOTS) { "machi: too many color slots (${slots.size})" }
        carMesh = worldMesh(carGeo.solid)
        taxiMesh = worldMesh(taxiGeo.solid)
        poleMesh = worldMesh(poleGeo.solid)
        flagData = FloatArray(max(1, scene.flags.size * MACHI_FLAG_VERTS * 8))
        flagFb = GlKit.floats(flagData.size)
        flagVao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(flagVao)
        flagBuf = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flagBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, flagData.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        attribs(8, Triple(0, 3, 0), Triple(1, 3, 3), Triple(2, 2, 6))
        gx.glBindVertexArray(0)
        glowFx = MachiGlowFx(buildMachiCones(scene.cones), buildMachiSteam(scene.steam))

        world = MProg(MachiGlsl.WORLD_VS, MachiGlsl.WORLD_FS)
        sign = MProg(MachiGlsl.SIGN_VS, MachiGlsl.SIGN_FS)
        screen = MProg(MachiGlsl.SIGN_VS, MachiGlsl.SCREEN_FS)
        led = MProg(MachiGlsl.SIGN_VS, MachiGlsl.LED_FS)
        sky = MProg(MachiGlsl.SKY_VS, MachiGlsl.SKY_FS)
        rainProg = MProg(MachiGlsl.RAIN_VS, MachiGlsl.RAIN_FS)
        splashProg = MProg(MachiGlsl.SPLASH_VS, MachiGlsl.SPLASH_FS)
        dripProg = MProg(MachiGlsl.DRIP_VS, MachiGlsl.DRIP_FS)
        snowProg = MProg(MachiGlsl.SNOW_VS, MachiGlsl.SNOW_FS)

        solid = worldMesh(scene.geo.solid)
        glass = worldMesh(scene.geo.glass)
        scene.parts.forEach { partSolid += worldMesh(it.geo.solid); partGlass += worldMesh(it.geo.glass) }
        buildSigns()
        buildSky()
        buildWeather()
        val temporal = !env.preview
        setupTarget(msaa = !temporal)
        post = if (env.preview) null else runCatching { MachiPost(glWidth, glHeight) }.getOrNull()
        if (temporal && post != null) {
            val a = runCatching { MachiAsr(glWidth, glHeight, outWidth, outHeight) }.getOrNull()
            if (a != null && a.complete) asr = a else a?.release()
        }
        if (temporal && asr == null) {
            // 超分起不来（比如 GL 不能渲染到半精度浮点）：回到多重采样
            releaseTarget()
            setupTarget(msaa = true)
        }
        prevPartModels = Array(scene.parts.size) { FloatArray(16) }
        partsPrimed = false
        prevVPValid = false
        prevCarValid = false
        setupShadowAndReflection()
        paintStatics()
        fitCamera()
    }

    private fun releaseTarget() {
        gx.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        gx.glDeleteRenderbuffers(2, intArrayOf(colorRb, depthRb), 0)
    }

    private fun setupTarget(msaa: Boolean) {
        val samples = IntArray(1)
        gx.glGetIntegerv(GLES30.GL_MAX_SAMPLES, samples, 0)
        val n = if (msaa) min(4, samples[0]) else 1
        fbo = GlKit.gen(gx::glGenFramebuffers)
        colorRb = GlKit.gen(gx::glGenRenderbuffers)
        depthRb = GlKit.gen(gx::glGenRenderbuffers)
        gx.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, colorRb)
        if (n > 1) gx.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, n, GLES30.GL_RGBA8, glWidth, glHeight)
        else gx.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, glWidth, glHeight)
        gx.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depthRb)
        if (n > 1) gx.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, n, GLES30.GL_DEPTH_COMPONENT24, glWidth, glHeight)
        else gx.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, glWidth, glHeight)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        gx.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, colorRb)
        gx.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depthRb)
        val status = gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "machi: framebuffer incomplete ($status)" }
    }

    /** 招牌顶点流：位置 3、法线 3、uv 2。 */
    private fun buildSigns() {
        val out = MachiFloats(2048)
        fun vert(x: Float, y: Float, z: Float, n: FloatArray, u: Float, v: Float) {
            out.add(x); out.add(y); out.add(z); out.add(n[0]); out.add(n[1]); out.add(n[2]); out.add(u); out.add(v)
        }
        fun place(p: KPlace, w: Float = p.w, h: Float = p.h, u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f): SignRange {
            val first = out.size / 8
            val ca = cos(p.rotY); val sa = sin(p.rotY); val ct = cos(p.tilt); val st = sin(p.tilt)
            // 本地平面（朝 +z）先绕 x 倾斜，再绕 y 转（three 的 rotation.y 之后 rotateX）。
            fun world(lx: Float, ly: Float): FloatArray {
                val y = ly * ct; val z = ly * st
                return floatArrayOf(p.x + lx * ca + z * sa, p.y + y, p.z - lx * sa + z * ca)
            }
            val nz0 = ct; val ny0 = -st
            val n = floatArrayOf(nz0 * sa, ny0, nz0 * ca)
            val corners = listOf(floatArrayOf(-w / 2, -h / 2, u0, v0), floatArrayOf(w / 2, -h / 2, u1, v0), floatArrayOf(w / 2, h / 2, u1, v1), floatArrayOf(-w / 2, h / 2, u0, v1))
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
                val c = corners[i]
                val wp = world(c[0], c[1])
                vert(wp[0], wp[1], wp[2], n, c[2], c[3])
            }
            return SignRange(first, 6)
        }
        /** 贴地的矩形（光斑、车底影子）。 */
        fun flat(p: KPool): SignRange {
            val first = out.size / 8
            val up = floatArrayOf(0f, 1f, 0f)
            val uvs = listOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f), floatArrayOf(1f, 1f), floatArrayOf(0f, 1f))
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
                val uv = uvs[i]
                val lx = (uv[0] - .5f) * p.w
                val ly = (uv[1] - .5f) * p.d
                val (wx, wz) = if (p.turned) -ly to -lx else lx to -ly
                vert(p.x + wx, p.y, p.z + wz, up, uv[0], uv[1])
            }
            return SignRange(first, 6)
        }
        scene.boardFaces.forEach { boardFaces += place(it, screenFaceW, screenFaceH) }
        scene.leds.forEach { ledStates += LedState(it, place(it.place), 0) }
        for (s in scene.signs) {
            val p = s.place
            if (p != null) { signRanges += place(p, u0 = s.u0, v0 = s.v0, u1 = s.u1, v1 = s.v1); continue }
            val poly = s.poly!!
            val n = s.normal ?: floatArrayOf(0f, 0f, 1f)
            val first = out.size / 8
            for (i in 1 until poly.size - 1) for (k in intArrayOf(0, i, i + 1)) { val q = poly[k]; vert(q[0], q[1], q[2], n, q[3], q[4]) }
            signRanges += SignRange(first, out.size / 8 - first)
        }
        scene.pools.forEach { poolFaces += flat(it) }
        scene.shadows.forEach { shadowFaces += flat(it) }
        val vao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(vao)
        val b = vbo(out.data, out.size)
        attribs(8, Triple(0, 3, 0), Triple(1, 3, 3), Triple(2, 2, 6))
        gx.glBindVertexArray(0)
        signs = MMesh(vao, intArrayOf(b), out.size / 8)
    }

    private fun buildSky() {
        val vao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(vao)
        val b = vbo(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        attribs(2, Triple(0, 2, 0))
        gx.glBindVertexArray(0)
        skyQuad = MMesh(vao, intArrayOf(b), 4)
    }

    private fun buildWeather() {
        val rng = FxRng(fxHash("machi-weather-seeds:$seed"))
        fun r() = rng.next().toFloat()
        val half = scene.half + .6f
        val rainCount = if (env.preview) 800 else 2000
        val splashCount = if (env.preview) 160 else 560
        val snowCount = if (env.preview) 500 else 1400
        // 雨丝：每根两个顶点（头、尾），种子相同。
        val rainData = FloatArray(rainCount * 2 * 5)
        for (i in 0 until rainCount) {
            val sx = (r() * 2 - 1) * half; val sz = (r() * 2 - 1) * half; val ph = r(); val w = r()
            for (end in 0 until 2) {
                val o = (i * 2 + end) * 5
                rainData[o] = sx; rainData[o + 1] = sz; rainData[o + 2] = ph; rainData[o + 3] = w; rainData[o + 4] = end.toFloat()
            }
        }
        run {
            val vao = GlKit.gen(gx::glGenVertexArrays)
            gx.glBindVertexArray(vao)
            val b = vbo(rainData)
            attribs(5, Triple(0, 4, 0), Triple(1, 1, 4))
            gx.glBindVertexArray(0)
            rain = MMesh(vao, intArrayOf(b), rainCount * 2)
        }
        val corners = floatArrayOf(-.5f, -.5f, .5f, -.5f, -.5f, .5f, .5f, .5f)
        run {
            val seeds = FloatArray(splashCount * 4)
            for (i in 0 until splashCount) { seeds[i * 4] = r(); seeds[i * 4 + 1] = r(); seeds[i * 4 + 2] = r() * 10; seeds[i * 4 + 3] = r() }
            val vao = GlKit.gen(gx::glGenVertexArrays)
            gx.glBindVertexArray(vao)
            val qb = vbo(corners)
            attribs(2, Triple(0, 2, 0))
            val sb = vbo(seeds)
            attribs(4, Triple(1, 4, 0), divisor = 1)
            gx.glBindVertexArray(0)
            splash = MMesh(vao, intArrayOf(qb, sb), splashCount)
        }
        run {
            val drips = scene.drips
            val data = FloatArray(drips.size * 6)
            drips.forEachIndexed { i, d ->
                val o = i * 6
                data[o] = d.x; data[o + 1] = d.z; data[o + 2] = d.from; data[o + 3] = d.to; data[o + 4] = d.period; data[o + 5] = d.phase
            }
            val vao = GlKit.gen(gx::glGenVertexArrays)
            gx.glBindVertexArray(vao)
            val qb = vbo(corners)
            attribs(2, Triple(0, 2, 0))
            val db = vbo(data)
            attribs(6, Triple(1, 4, 0), Triple(2, 2, 4), divisor = 1)
            gx.glBindVertexArray(0)
            drip = MMesh(vao, intArrayOf(qb, db), drips.size)
        }
        run {
            val seeds = FloatArray(snowCount * 4)
            for (i in 0 until snowCount) { seeds[i * 4] = (r() * 2 - 1) * half; seeds[i * 4 + 1] = (r() * 2 - 1) * half; seeds[i * 4 + 2] = r(); seeds[i * 4 + 3] = r() }
            val vao = GlKit.gen(gx::glGenVertexArrays)
            gx.glBindVertexArray(vao)
            val b = vbo(seeds)
            attribs(4, Triple(0, 4, 0))
            gx.glBindVertexArray(0)
            snow = MMesh(vao, intArrayOf(b), snowCount)
        }
    }

    private fun tex(): Int = newTexture().also { textures += it }

    private val texScale get() = if (env.preview) .5f else 1f
    private fun bmp(w: Int, h: Int) = Bitmap.createBitmap(max(8, (w * texScale).roundToInt()), max(8, (h * texScale).roundToInt()), Bitmap.Config.ARGB_8888)

    /** 场景的一张招牌贴图：画好传上去。 */
    private fun paintSceneTex(i: Int) {
        val t = scene.textures[i]
        bmp(t.w, t.h).also { t.paint(it); upload(sceneTex[i], it); it.recycle() }
    }

    /** 招牌、旗、跑马灯与大屏的贴图。 */
    private fun paintStatics() {
        sceneTex = IntArray(scene.textures.size) { tex() }
        for (i in scene.textures.indices) paintSceneTex(i)
        scene.dirty.clear()
        scene.flags.indices.forEach { i ->
            val face = scene.flagFaces[i % scene.flagFaces.size]
            bmp(128, 416).also {
                paintKonbiniNobori(it, font, face.background, face.ink, face.text, face.icon)
                flagTex += tex().also { t -> upload(t, it) }
                it.recycle()
            }
        }
        carQuadVao = GlKit.gen(gx::glGenVertexArrays)
        gx.glBindVertexArray(carQuadVao)
        carQuadBuf = GlKit.gen(gx::glGenBuffers)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, carQuadBuf)
        gx.glBufferData(GLES30.GL_ARRAY_BUFFER, carQuad.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        attribs(8, Triple(0, 3, 0), Triple(1, 3, 3), Triple(2, 2, 6))
        gx.glBindVertexArray(0)
        // 光斑在着色器里按 uv 算，不用贴图；这张只占位（绑定时不读）。
        poolRoundTex = tex()
        ledStates.indices.forEach { i -> ledStates[i] = LedState(ledStates[i].led, ledStates[i].range, tex()) }
        if (ledStates.isNotEmpty()) ledBitmap = Bitmap.createBitmap(ledW, ledH, Bitmap.Config.ARGB_8888)
        screenBitmap = Bitmap.createBitmap(screenW, screenHalf * 2, Bitmap.Config.ARGB_8888)
        repeat(3) { pool += ScreenSlot(tex()) }
    }

    // ---------------------------------------------------------------------------------------------
    // 镜头

    private val fitCenter = FloatArray(3)
    private val fitUp = FloatArray(3)
    private var fitHalfW = 9f
    private var fitHalfH = 7f

    private fun orbit(az: Float, el: Float, out: FloatArray): FloatArray {
        out[0] = sin(az) * cos(el); out[1] = sin(el); out[2] = cos(az) * cos(el)
        return out
    }

    /** 按默认朝向把构图点投到镜头平面上，求目标点与半高（camera.ts 的 fitDefault + applyFrustum）。 */
    private fun fitCamera() {
        val dir = orbit(homeAz, homeEl, FloatArray(3))
        val fx = -dir[0]; val fy = -dir[1]; val fz = -dir[2]
        val right = norm3(-fz, 0f, fx)
        val up = norm3(right[1] * fz - right[2] * fy, right[2] * fx - right[0] * fz, right[0] * fy - right[1] * fx)
        var minR = Float.MAX_VALUE; var maxR = -Float.MAX_VALUE; var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE
        for (p in scene.framing) {
            val r = p[0] * right[0] + p[1] * right[1] + p[2] * right[2]
            val u = p[0] * up[0] + p[1] * up[1] + p[2] * up[2]
            minR = min(minR, r); maxR = max(maxR, r); minU = min(minU, u); maxU = max(maxU, u)
        }
        val cr = (minR + maxR) / 2; val cu = (minU + maxU) / 2
        for (i in 0 until 3) { fitCenter[i] = right[i] * cr + up[i] * cu; fitUp[i] = up[i] }
        fitHalfW = (maxR - minR) / 2; fitHalfH = (maxU - minU) / 2
        val usable = 1 - .02f * 2 - .05f
        halfHeight = max(fitHalfH, fitHalfW / aspect) / usable
        val overflow = max(0f, fitHalfH / usable - halfHeight / homeZoom)
        for (i in 0 until 3) base[i] = fitCenter[i] + fitUp[i] * overflow * (.85f - .5f) * 2
    }

    // —— 拖动镜头（camera.ts 的 OrbitControls 那一套）：单指转、双指缩放平移；松手 8 秒后慢慢回到静止位置 ——
    private val dragLock = Any()
    private val dragIn = FloatArray(5) // dAz 像素, dEl 像素, 缩放倍数, 平移 x, 平移 y
    private var dragHeld = false
    private var dragEndedAt = -1.0
    private var dragAz = 0f
    private var dragEl = 0f
    private var dragZoom = 1f
    private var dragPanX = 0f
    private var dragPanZ = 0f
    private var dragReturning = false
    private val viewPx = max(1, env.height).toFloat()

    override val takesDrag: Boolean get() = !env.preview

    override fun onDrag(dx: Float, dy: Float, zoom: Float, panX: Float, panY: Float) {
        synchronized(dragLock) {
            dragIn[0] += dx; dragIn[1] += dy; dragIn[2] *= zoom; dragIn[3] += panX; dragIn[4] += panY
            dragHeld = true
        }
    }

    override fun onDragEnd() { synchronized(dragLock) { dragHeld = false; dragEndedAt = -2.0 } }

    private fun dragActive() = synchronized(dragLock) { dragHeld || dragIn[0] != 0f || dragIn[1] != 0f || dragIn[2] != 1f || dragIn[3] != 0f || dragIn[4] != 0f } ||
        dragReturning || (dragEndedAt != -1.0 && (dragAz != 0f || dragEl != 0f || dragZoom != 1f || dragPanX != 0f || dragPanZ != 0f))

    /** 把这一帧攒下的手势折算进拖动偏移；松手后计时、回位。 */
    private fun stepDrag(wall: Double, realDt: Float, restEl: Float) {
        var dx = 0f; var dy = 0f; var zm = 1f; var px = 0f; var py = 0f; var held: Boolean; var ended: Boolean
        synchronized(dragLock) {
            dx = dragIn[0]; dy = dragIn[1]; zm = dragIn[2]; px = dragIn[3]; py = dragIn[4]
            dragIn[0] = 0f; dragIn[1] = 0f; dragIn[2] = 1f; dragIn[3] = 0f; dragIn[4] = 0f
            held = dragHeld
            ended = dragEndedAt == -2.0
        }
        if (ended) dragEndedAt = wall
        if (held || dx != 0f || dy != 0f || zm != 1f || px != 0f || py != 0f) {
            dragReturning = false
            if (held) dragEndedAt = -1.0
            // OrbitControls：横拖一屏高 = 2π × rotateSpeed
            val k = 2 * PIF * .55f / viewPx
            dragAz -= dx * k
            dragEl += dy * k
            val el = restEl + dragEl
            if (el > 70 * DEG) dragEl = 70 * DEG - restEl
            if (el < 20 * DEG) dragEl = 20 * DEG - restEl
            dragAz = dragAz.coerceIn(-75 * DEG - tuning.azimuth * DEG, 75 * DEG - tuning.azimuth * DEG)
            dragZoom *= zm
            if (px != 0f || py != 0f) {
                // 双指平移沿地面：屏幕上一像素 = 2·半高/缩放/屏高 个世界单位，往里要除掉俯角的透视压缩
                val wpp = 2 * halfHeight / max(.01f, zoom) / viewPx * .8f
                val sinEl = max(.25f, sin(restEl + dragEl))
                val wx = -px * wpp
                val wz = py * wpp / sinEl
                val fx = -camDir[0]; val fz = -camDir[2]; val fl = max(1e-4f, sqrt(fx * fx + fz * fz))
                val sx = camRight[0] * wx + fx / fl * wz
                val sz = camRight[2] * wx + fz / fl * wz
                dragPanX += sx * cos(homeAz) - sz * sin(homeAz)
                dragPanZ += -sx * sin(homeAz) - sz * cos(homeAz)
            }
        } else if (dragEndedAt >= 0 && wall - dragEndedAt > 8.0) {
            dragEndedAt = -1.0
            dragReturning = true
        }
        if (dragReturning) {
            val k = 1 - exp(-realDt * 1.6f)
            dragAz -= dragAz * k; dragEl -= dragEl * k; dragZoom += (1 - dragZoom) * k; dragPanX -= dragPanX * k; dragPanZ -= dragPanZ * k
            if (abs(dragAz) < 2e-4f && abs(dragEl) < 2e-4f && abs(dragZoom - 1) < 2e-4f && abs(dragPanX) < 2e-3f && abs(dragPanZ) < 2e-3f) {
                dragAz = 0f; dragEl = 0f; dragZoom = 1f; dragPanX = 0f; dragPanZ = 0f
                dragReturning = false
            }
        }
    }

    private fun placeCamera(realDt: Float, dt: Float) {
        val dragging = synchronized(dragLock) { dragHeld }
        // 拖动时运镜停下，松手回位后从 0 幅度重新走起来
        if (dragging) motionWeight = 0f
        val target = if (tuning.motion && !staticMode && !dragging && dragAz == 0f && dragEl == 0f && dragZoom == 1f && dragPanX == 0f && dragPanZ == 0f) 1f else 0f
        motionWeight = if (target > motionWeight) min(1f, motionWeight + realDt / 4f) else max(0f, motionWeight - realDt / 4f)
        if (motionWeight > 0f) motionTime += dt * tuning.motionSpeed
        val restEl0 = (homeEl + tuning.elevation * DEG).coerceIn(20 * DEG, 70 * DEG)
        stepDrag(lastWall, realDt, restEl0)
        val restAz = homeAz + tuning.azimuth * DEG + dragAz
        val restEl = (restEl0 + dragEl).coerceIn(20 * DEG, 70 * DEG)
        val restZoom = (homeZoom * tuning.zoom * dragZoom).coerceIn(.75f, 3.6f)
        dragZoom = restZoom / (homeZoom * tuning.zoom)
        val w = motionWeight * motionWeight * (3 - 2 * motionWeight)
        var az = restAz; var el = restEl; var zm = restZoom; var px = tuning.panX + dragPanX; var pz = tuning.panZ + dragPanZ
        if (w > 0f) {
            fun wave(period: Float, phase: Float) = sin(motionTime / period * PIF * 2 + phase)
            val dAz = 15 * wave(67f, 0f) + 5 * wave(29f, 1.3f)
            val dEl = 4 * wave(47f, .7f)
            val dZoom = exp(.08f * wave(41f, 2.1f))
            val panScale = w * min(1f, homeZoom / restZoom)
            az = (restAz + dAz * DEG * w).coerceIn(homeAz - 75 * DEG, homeAz + 75 * DEG)
            el = (restEl + dEl * DEG * w).coerceIn(20 * DEG, 70 * DEG)
            zm = (restZoom * dZoom.pow(w)).coerceIn(.75f, 3.6f)
            px += .45f * wave(53f, .4f) * panScale
            pz += .3f * wave(71f, 2.6f) * panScale
        }
        px = px.coerceIn(-5f, 5f); pz = pz.coerceIn(-5f, 5f)
        dragPanX = dragPanX.coerceIn(-5f - tuning.panX, 5f - tuning.panX); dragPanZ = dragPanZ.coerceIn(-5f - tuning.panZ, 5f - tuning.panZ)
        // 平移按默认朝向的“右”和“往里”。
        val rx = cos(homeAz); val rz = -sin(homeAz)
        val bx = -sin(homeAz); val bz = -cos(homeAz)
        val tx = base[0] + rx * px + bx * pz
        val ty = base[1]
        val tz = base[2] + rz * px + bz * pz
        orbit(az, el, camDir)
        eye[0] = tx + camDir[0] * CAMERA_DISTANCE; eye[1] = ty + camDir[1] * CAMERA_DISTANCE; eye[2] = tz + camDir[2] * CAMERA_DISTANCE
        Matrix.setLookAtM(view, 0, eye[0], eye[1], eye[2], tx, ty, tz, 0f, 1f, 0f)
        zoom = zm
        val shift = halfHeight * .05f
        val hw = halfHeight * aspect / zm
        val hh = halfHeight / zm
        Matrix.orthoM(proj, 0, -hw, hw, -shift - hh, -shift + hh, .1f, 200f)
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
        asr?.let { a ->
            // 不带抖动的留给运动矢量；画面用的投影按 Halton 序列错开不到一个像素
            viewProj.copyInto(curVP)
            if (!prevVPValid) curVP.copyInto(prevVP)
            a.jitter(jitter)
            proj[12] += jitter[0] * 2f / glWidth
            proj[13] += jitter[1] * 2f / glHeight
            Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
        }
        val r = norm3(camDir[2], 0f, -camDir[0])
        camRight[0] = r[0]; camRight[1] = r[1]; camRight[2] = r[2]
    }

    // ---------------------------------------------------------------------------------------------
    // 大屏

    private fun slotKey(target: Int) = if (target >= 0) "line:$target" else "card"

    private fun prepare(target: Int): ScreenSlot? {
        val key = slotKey(target)
        pool.firstOrNull { it.key == key }?.let { it.usedAt = ++usedCounter; return it }
        val slot = pool.filter { it !== current && it !== pendingSlot }.minByOrNull { it.usedAt } ?: return null
        val bitmap = screenBitmap ?: return null
        val line = lines.getOrNull(target)
        val card = line == null
        val w = screenW.toFloat(); val h = screenHalf.toFloat()
        val layout = if (card) {
            layoutMachiBoardCard("♪ ${env.song.title?.takeIf { it.isNotBlank() } ?: scene.name}",
                env.song.artist?.takeIf { it.isNotBlank() } ?: env.song.album ?: "", w, h, .05f, measure)
        } else layoutMachiBoardLine(line!!, w, h, .05f, measure)
        val keywords = if (card) emptyList() else wordColorRanges(line!!.text, env.theme.wordColors)
        paintMachiBoard(bitmap, layout, font, palette["boardUnlit"], palette["boardLit"], keywords, card)
        upload(slot.tex, bitmap)
        slot.key = key
        slot.layout = layout
        slot.usedAt = ++usedCounter
        return slot
    }

    private fun showBoard(target: Int, immediate: Boolean) {
        val same = boardTarget != Int.MIN_VALUE && slotKey(boardTarget) == slotKey(target)
        boardTarget = target
        ledStates.forEach { if (it.led.role == "ticker") it.text = null }
        scene.onBoard(target, immediate)
        val slot = prepare(target) ?: return
        if (same && current === slot) return
        if (immediate || current == null) {
            apply(slot)
            switchElapsed = SWITCH_SECONDS
            pendingSlot = null
        } else {
            pendingSlot = slot
            switchElapsed = 0f
        }
    }

    private fun apply(slot: ScreenSlot) {
        current = slot
        rowBottom.fill(1f)
        val layout = slot.layout ?: return
        layout.rows.forEachIndexed { i, row -> if (i < 3) rowBottom[i] = if (i == layout.rows.size - 1) 1f else row.bottom / layout.height }
    }

    private fun setTicker(s: LedState) {
        val text = scene.ledText(s.led.role, boardTarget)
        val bitmap = ledBitmap ?: return
        val used = paintMachiLedStrip(bitmap, font, text)
        upload(s.tex, bitmap, mipmap = false)
        s.text = text
        s.used = used / ledW
        s.window = min(4f, (kotlin.math.floor(s.led.dots * s.aspect) * (ledH / s.led.dots)) / max(1f, used))
    }

    // ---------------------------------------------------------------------------------------------
    // 每帧

    override fun animatesStill(frame: FxGlFrame): Boolean =
        switchElapsed < SWITCH_SECONDS || scene.busy || environmentMoving || dragActive() || (motionWeight > 0f && motionWeight < 1f) || (tuning.timeOfDay == "auto" && !frame.paused)

    private fun deriveColors() {
        val d = envState.daylight
        val dusk = MachiDaylight.DUSK
        val overcast = look.overcast
        for ((key, out) in listOf("skyTop" to skyTop, "skyBottom" to skyBottom, "hemiSky" to hemiSky, "hemiGround" to hemiGround, "moon" to moon)) {
            if (d <= dusk) lerp3(out, lin(key), lin("${key}Dusk"), d / dusk)
            else lerp3(out, lin("${key}Dusk"), lin("${key}Day"), (d - dusk) / (1 - dusk))
            val lum = out[0] * .2126f + out[1] * .7152f + out[2] * .0722f
            val g = lum * (if (key == "moon") 1f else .9f + .35f * d)
            tmp[0] = g; tmp[1] = g; tmp[2] = g
            lerp3(out, out, tmp, overcast * (if (key == "moon") .45f else .7f))
            if (key == "hemiGround") {
                val s = .35f + .65f * d
                tmp[0] = .55f * s; tmp[1] = .6f * s; tmp[2] = .7f * s
                lerp3(out, out, tmp, envState.snowCover * .5f)
            }
        }
    }

    override fun glRender(frame: FxGlFrame) {
        val wall = frame.wallTime
        val realDt = if (lastWall < 0) 0f else (wall - lastWall).toFloat().coerceIn(0f, .1f)
        lastWall = wall
        val dt = if (frame.paused) 0f else realDt
        ambient += dt
        val songTime = frame.time
        // 车：按歌和环境时钟排班（reduce motion 时不来车）
        carPass = if (staticMode || scene.lanes.isEmpty()) null else machiCarPass(ambient, seed, scene.lanes, trafficChance)
        carPass?.let { MachiColor.linear(MACHI_CAR_COLORS[it.colorIndex % MACHI_CAR_COLORS.size]).copyInto(carBody) }

        // 环境：自动时间每 30 秒对一次本机时钟。
        if (tuning.timeOfDay == "auto" && wall - lastAutoCheck > 30.0) {
            lastAutoCheck = wall
            envTarget.daylight = machiDaylight("auto")
        }
        val before = envState.daylight + envState.rain + envState.snow + envState.fog + envState.wetness + envState.snowCover
        stepMachiEnv(envState, envTarget, realDt)
        val after = envState.daylight + envState.rain + envState.snow + envState.fog + envState.wetness + envState.snowCover
        environmentMoving = !envState.settled(envTarget) || before != after
        look.resolve(envState)
        deriveColors()

        // 编排：牌面、副歌、音频、闪烁、节拍。
        val target = if (tuning.showText) machiBoardTarget(lines, songTime) else -1
        if (target != boardTarget) showBoard(target, staticMode || frame.paused)
        else if (target >= 0 && !frame.paused) {
            val next = lines.getOrNull(target + 1)
            if (next != null && next.start - songTime < PREHEAT_LEAD && pool.none { it.key == slotKey(target + 1) }) prepare(target + 1)
        }
        val chorusTarget = if (target >= 0 && lines[target].isChorus) 1f else 0f
        chorus = if (staticMode) chorusTarget else chorus + (chorusTarget - chorus) * (1 - exp(-dt * 2.5f))
        val level = if (frame.paused) audio.value else audio.step(frame.power, dt)
        val flicker = if (staticMode) 1f else machiFlicker(ambient, seed)
        thump = 0f
        if (frame.paused || staticMode) { beat.reset(); liveBeat.reset() }
        else if (tuning.liveBeat) {
            val wetK = smooth(.1f, .6f, envState.wetness)
            thump = liveBeat.step(songTime.toFloat(), dt, frame.beat, frame.bass, frame.mid, frame.treble, beat) * (1 - wetK)
        } else {
            liveBeat.reset()
            if (tuning.simulatedBeat) machiSteadyBeat(ambient, beat) else beat.reset()
        }
        for (i in 0 until 4) { kickAge[i] = liveBeat.rings[i * 2]; kickAmp[i] = liveBeat.rings[i * 2 + 1] }
        val rainAmount = envState.rain * (.62f + .22f * level + .12f * chorus) * intensity
        lightning = if (staticMode || envState.rain < .5f) 0f else machiLightning(lightningTimes, songTime) * envState.rain

        // 天光、月光 / 太阳。
        val d = envState.daylight
        if (d <= MachiDaylight.DUSK) lerp3(sunDir, DIR_NIGHT, DIR_DUSK, d / MachiDaylight.DUSK)
        else lerp3(sunDir, DIR_DUSK, DIR_DAY, (d - MachiDaylight.DUSK) / (1 - MachiDaylight.DUSK))
        norm3(sunDir[0], sunDir[1], sunDir[2]).copyInto(sunDir)
        val hemiI = look.hemiIntensity * (1 + 1.5f * lightning)
        for (i in 0 until 3) {
            hemiSkyI[i] = hemiSky[i] * hemiI
            hemiGroundI[i] = hemiGround[i] * hemiI
            sunColor[i] = moon[i] * look.sunIntensity * (1 + 1.2f * lightning)
            mistColor[i] = skyBottom[i] * (1.35f - .4f * d)
        }
        mistAmount = look.mist + .06f * min(1f, rainAmount)
        haze = look.haze

        // 场景：灯、自发光件、招牌亮度、会动的部件。
        chorusGlow += (chorus - chorusGlow) * (1 - exp(-dt * 3f))
        val f = sceneFrame
        f.songTime = songTime; f.ambient = ambient; f.dt = dt; f.staticMode = staticMode; f.chorus = chorus; f.chorusGlow = chorusGlow
        f.level = level; f.flicker = flicker; f.thump = thump; f.target = target; f.rain = rainAmount
        f.look = look; f.env = envState; f.beat = beat
        scene.direct(f)
        if (scene.dirty.isNotEmpty()) { scene.dirty.forEach { paintSceneTex(it) }; scene.dirty.clear() }
        for (i in 0 until slots.size) {
            val c = lin(slots.keys[i])
            var k = 1f
            if (slots.modes[i] == 1) k = slots.levels[i] * (scene.glow[slots.names[i].removePrefix("glow:")] ?: 1f)
            val cc = when (slots.names[i]) {
                "car:body" -> carBody
                "car:glass" -> carGlass
                "glow:taxiLamp" -> TAXI_LAMP
                else -> c
            }
            slotData[i * 4] = cc[0] * k; slotData[i * 4 + 1] = cc[1] * k; slotData[i * 4 + 2] = cc[2] * k
            slotData[i * 4 + 3] = slots.modes[i].toFloat()
        }

        // 大屏切换与跑马灯。
        var glitch = 0f
        if (switchElapsed < SWITCH_SECONDS) {
            switchElapsed += if (staticMode) SWITCH_SECONDS else max(dt, 1f / 120f)
            val t = min(1f, switchElapsed / SWITCH_SECONDS)
            if (t >= .45f) pendingSlot?.let { apply(it); pendingSlot = null }
            glitch = if (t >= 1f) 0f else sin(PIF * t).pow(.7f)
        }
        current?.layout?.let { machiBoardReveal(it, songTime, reveal) } ?: reveal.fill(0f)
        val ledSpeed = (if (staticMode) 0f else 70f) * scene.ledSpeed(chorusGlow)
        ledStates.forEach { s ->
            if (s.text == null) setTicker(s)
            s.scroll = (s.scroll + dt * ledSpeed * (ledW / LED_TEX_W.toFloat()) / max(1f, s.used * ledW)) % 1f
        }

        placeCamera(realDt, dt)

        // —— 画 ————————————————————————————————————————————————————————————
        gx.glDisable(GLES30.GL_CULL_FACE)
        renderShadow()
        // 阴影贴图在 7 号、倒影在 6 号纹理单元（所有用到公共代码的程序都指向这两个单元）
        gx.glActiveTexture(GLES30.GL_TEXTURE7)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        gx.glActiveTexture(GLES30.GL_TEXTURE6)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, reflTex)
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        gx.glViewport(0, 0, glWidth, glHeight)
        gx.glDisable(GLES30.GL_CULL_FACE)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glDepthMask(true)
        gx.glClearColor(0f, 0f, 0f, 1f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 天空
        gx.glDisable(GLES30.GL_DEPTH_TEST)
        sky.use()
        common(sky)
        sky.f3("uSkyTop", srgb(skyTop))
        sky.f3("uSkyBottom", srgb(skyBottom))
        lerp3(tmp, skyBottom, moon, .25f); for (i in 0 until 3) tmp[i] *= .7f
        for (i in 0 until 3) tmp2[i] = (skyBottom[i] + (1f - skyBottom[i]) * (.55f - .25f * look.overcast)) * .55f
        lerp3(tmp, tmp, tmp2, d)
        sky.f3("uCloudColor", tmp)
        sky.f1("uCloudAmount", look.clouds)
        sky.f1("uAspect", aspect)
        gx.glBindVertexArray(skyQuad.vao)
        gx.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // 实体
        gx.glEnable(GLES30.GL_DEPTH_TEST)
        gx.glDepthFunc(GLES30.GL_LEQUAL)
        world.use()
        common(world)
        world.m4("uViewProj", viewProj)
        world.f4v("uSlots", slotData, slots.size)
        world.f1("uRain", if (envState.rain > .02f) min(1f, .45f + .5f * rainAmount) else 0f)
        world.f1("uWet", envState.wetness)
        world.f3("uSky", skyBottom)
        world.f2("uPuddleOffset", scene.puddleOffset[0], scene.puddleOffset[1])
        world.f1("uPuddleAmount", scene.puddleAmount)
        world.f1("uGlassAlpha", .2f)
        world.i1("uReflection", 6)
        world.m4("uReflectMatrix", reflMatrix)
        world.f1("uReflectOn", if (reflReady) 1f else 0f)
        world.f1("uGlowOnly", 0f)
        world.f2("uKickCenter", scene.focus[0], scene.focus[2])
        world.f4("uKickAge", kickAge)
        world.f4("uKickAmp", kickAmp)
        world.m4("uModel", identity)
        draw(solid, GLES30.GL_TRIANGLES)
        scene.parts.forEachIndexed { i, p ->
            world.m4("uModel", p.model)
            draw(partSolid[i], GLES30.GL_TRIANGLES)
        }
        world.m4("uModel", identity)
        draw(poleMesh, GLES30.GL_TRIANGLES)
        // 路过的车（只画在底座上）
        val pass = carPass
        if (pass != null) {
            machiCarPlacement(pass, scene.lanes, scene.roadY, carAt)
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, carAt[0], carAt[1], carAt[2])
            Matrix.rotateM(model, 0, Math.toDegrees(carAt[3].toDouble()).toFloat(), 0f, 1f, 0f)
            world.m4("uModel", model)
            world.f1("uClip", scene.half)
            draw(carMesh, GLES30.GL_TRIANGLES)
            if (pass.colorIndex % MACHI_CAR_COLORS.size == MACHI_TAXI_INDEX) draw(taxiMesh, GLES30.GL_TRIANGLES)
            world.f1("uClip", 0f)
            world.m4("uModel", identity)
        }

        // 大屏
        gx.glBindVertexArray(signs.vao)
        screen.use()
        common(screen)
        screen.m4("uViewProj", viewProj)
        bindTex(current?.tex ?: pool[0].tex)
        screen.i1("uMap", 0)
        val boardBase = lin("boardBase")
        val baseScale = if (palette.boardIsLight) .98f else 1f
        screen.f3("uBase", boardBase[0] * baseScale, boardBase[1] * baseScale, boardBase[2] * baseScale)
        screen.f1("uBright", 1 + .05f * level + .06f * chorusGlow)
        screen.f1("uLitGain", if (palette.boardIsLight) 1f else 1.25f + .2f * chorusGlow)
        screen.f1("uUnlitGain", if (palette.boardIsLight) 1f else .9f)
        screen.f3("uRowBottom", rowBottom)
        screen.f3("uReveal", reveal[0] / screenW, reveal[1] / screenW, reveal[2] / screenW)
        screen.f1("uSoft", .004f)
        screen.f2("uCells", CELLS_X.toFloat(), (CELLS_X * screenFaceH / screenFaceW).roundToInt().toFloat())
        screen.f1("uGlitch", glitch)
        screen.f1("uPeak", if (palette.boardIsLight) .8f else .95f)
        screen.f3("uSheen", moon[0] * .35f, moon[1] * .35f, moon[2] * .35f)
        screen.f4("uSwellAt", beat.swellAt)
        screen.f4("uSwellAmp", beat.swellAmp)
        screen.f3("uCamDir", camDir)
        boardFaces.forEach { drawRange(it) }

        // 跑马灯
        led.use()
        common(led)
        led.m4("uViewProj", viewProj)
        led.i1("uMap", 0)
        led.f3("uLed", lin("led"))
        led.f1("uBright", .9f + .2f * level)
        ledStates.forEach { drawLed(it) }

        // 贴图招牌：自发光的、受光的
        sign.use()
        common(sign)
        sign.m4("uViewProj", viewProj)
        sign.i1("uMap", 0)
        sign.f1("uGlitch", scene.holoGlitch)
        drawSigns(0..1, false)
        // 旗：布按风摆（卡通受光 + 一点自发光）
        if (scene.flags.isNotEmpty()) {
            val flagWind = .35f + .65f * min(1f, envState.rain)
            var o = 0
            scene.flags.forEachIndexed { i, s -> o = writeMachiFlagCloth(flagData, o, s, i * 1.9f, ambient, flagWind) }
            gx.glBindVertexArray(flagVao)
            gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flagBuf)
            flagFb.clear(); flagFb.put(flagData, 0, o); flagFb.flip()
            gx.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, o * 4, flagFb)
            sign.i1("uMode", 1)
            sign.f1("uEmissive", .18f)
            for (i in scene.flags.indices) {
                bindTex(flagTex[i])
                gx.glDrawArrays(GLES30.GL_TRIANGLES, i * MACHI_FLAG_VERTS, MACHI_FLAG_VERTS)
            }
            gx.glBindVertexArray(signs.vao)
        }

        // 停着的车底下的软影子：乘到底下（1 - 影子）
        gx.glEnable(GLES30.GL_BLEND)
        gx.glDepthMask(false)
        if (shadowFaces.isNotEmpty()) {
            gx.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_COLOR)
            sign.i1("uMode", 3)
            bindTex(poolRoundTex)
            scene.shadows.forEachIndexed { i, p -> sign.f3("uTint", p.level * .55f, p.level * .55f, p.level * .55f); drawRange(shadowFaces[i]) }
        }
        // 加色：光斑、霓虹、全息屏
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        sign.f1("uEmissive", 0f)
        scene.pools.forEachIndexed { i, p ->
            sign.i1("uMode", if (p.round) 3 else 4)
            val c = lin(p.key)
            val scale = scene.poolLevel[i]
            sign.f3("uTint", c[0] * scale, c[1] * scale, c[2] * scale)
            bindTex(poolRoundTex)
            drawRange(poolFaces[i])
        }
        drawSigns(2..6, false)
        if (pass != null) {
            // 车头前地上的一片光
            writeCarQuads()
            gx.glBindVertexArray(carQuadVao)
            sign.f1("uClip", scene.half)
            sign.i1("uMode", 3)
            val sc = lin("streetLight")
            sign.f3("uTint", sc[0] * .3f * look.streetLamps, sc[1] * .3f * look.streetLamps, sc[2] * .3f * look.streetLamps)
            gx.glDrawArrays(GLES30.GL_TRIANGLES, 6, 6)
            // 车底的影子：乘到底下（1 - 影子）
            gx.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_COLOR)
            sign.f3("uTint", .26f, .26f, .26f)
            gx.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
            sign.f1("uClip", 0f)
        }
        // 光柱、白气
        lerp3(steamColor, skyBottom, steamTint, .5f); for (i in 0 until 3) steamColor[i] *= .32f
        val cc = lin(scene.coneKey); for (i in 0 until 3) coneColor[i] = cc[i]
        glowFx?.draw(viewProj, view, camDir, ambient, coneColor, scene.coneLevel, steamColor, wind)
        gx.glBindVertexArray(signs.vao)
        sign.use()

        // 玻璃
        gx.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        world.use()
        world.m4("uModel", identity)
        draw(glass, GLES30.GL_TRIANGLES)
        scene.parts.forEachIndexed { i, p ->
            world.m4("uModel", p.model)
            draw(partGlass[i], GLES30.GL_TRIANGLES)
        }
        world.m4("uModel", identity)

        asr?.let { a ->
            // 画雨雪之前的样子留一份：前后之差就是超分的反应遮罩（这些地方少用历史，免得拖影）
            gx.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fbo)
            gx.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, a.snapFbo)
            gx.glBlitFramebuffer(0, 0, glWidth, glHeight, 0, 0, glWidth, glHeight, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            gx.glViewport(0, 0, glWidth, glHeight)
        }
        drawWeather(rainAmount)
        renderReflection(pass)

        gx.glDepthMask(true)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glBindVertexArray(0)
        val pp = post
        if (pp != null) {
            // 后期：描边、辉光、光条、景深（post.ts）
            val f = postFrame
            val night = 1 - envState.daylight
            f.depthRange = 200f - .1f
            f.pixelWorld = 2 * halfHeight / zoom / max(1, glHeight)
            f.bloom = if (tuning.glow) (.12f + .38f * night) * beat.bloom else 0f
            f.streaks = if (tuning.glow) .55f * night * night else 0f
            f.stars = night * (1 - look.overcast) * smooth(.35f, .05f, envState.daylight)
            f.time = ambient
            f.outline = tuning.outline
            f.focus = focusDepth() - .1f
            // 放大时清晰的那一层不跟着变薄（不然双指放大看房子，整栋都落在焦外糊掉）；缩小时照旧变宽
            // 移轴只虚画面上下两头：放大后房子铺满整屏，两头也是房子，按放大倍数减弱
            val zoomIn = max(1f, zoom / homeZoom)
            machiLens(tuning.aperture, tuning.dof, tuning.dofRange, tuning.tiltShift / zoomIn, min(1f, zoom / homeZoom), f)
            val a = asr
            if (a != null) {
                pp.resolve(fbo)
                velocityPass(a, pp.depthTexture, pass, glitch)
                pp.render(fbo, f, target = a.inputFbo, resolved = true, grain = false)
                val af = asrFrame
                af.jitterX = jitter[0]; af.jitterY = jitter[1]
                Matrix.invertM(af.invViewProj, 0, viewProj, 0)
                prevVP.copyInto(af.prevViewProj)
                af.near = .1f; af.far = 200f
                af.pixelWorld = f.pixelWorld
                af.grain = f.grain
                af.time = ambient
                if (!prevVPValid) af.reset = true
                a.render(af, pp.sceneTexture, pp.depthTexture)
                curVP.copyInto(prevVP)
                prevVPValid = true
            } else pp.render(fbo, f, outW = outWidth, outH = outHeight)
        } else {
            // 多重采样解析到窗口面。
            gx.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fbo)
            gx.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0)
            gx.glBlitFramebuffer(0, 0, glWidth, glHeight, 0, 0, glWidth, glHeight, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)
        }
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun setupShadowAndReflection() {
        depthProg = MProg(DEPTH_VS, DEPTH_FS)
        shadowSize = when (tuning.shadows) { "high" -> 2048; "low" -> 1024; else -> 1 }
        if (env.preview && shadowSize > 1) shadowSize = 512
        shadowTex = tex()
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, shadowSize, shadowSize, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_COMPARE_REF_TO_TEXTURE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_FUNC, GLES30.GL_LEQUAL)
        shadowFbo = GlKit.gen(gx::glGenFramebuffers)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
        gx.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        gx.glReadBuffer(GLES30.GL_NONE)
        if (shadowSize > 1 && gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) shadowSize = 1
        // 倒影：按画面的几成画（低 0.3、高 0.5），带 mipmap（取样时按粗糙度往上偏）
        val scale = when (tuning.reflections) { "high" -> .5f; "low" -> .3f; else -> 0f }
        reflW = max(1, (glWidth * scale).roundToInt()); reflH = max(1, (glHeight * scale).roundToInt())
        reflTex = tex()
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, reflTex)
        gx.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, reflW, reflH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        gx.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        if (scale > 0f && !env.preview) {
            reflFbo = GlKit.gen(gx::glGenFramebuffers)
            reflDepth = GlKit.gen(gx::glGenRenderbuffers)
            gx.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, reflDepth)
            gx.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, reflW, reflH)
            gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, reflFbo)
            gx.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, reflTex, 0)
            gx.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, reflDepth)
            if (gx.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) reflFbo = 0
        }
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /** 阴影贴图：光的方向挪动超过一点点才重画（skyLights.ts 的 SHADOW_REDRAW_STEP）。 */
    private fun renderShadow() {
        if (shadowSize <= 1) return
        val dx = sunDir[0] - shadowDir[0]; val dy = sunDir[1] - shadowDir[1]; val dz = sunDir[2] - shadowDir[2]
        if (shadowValid && sqrt(dx * dx + dy * dy + dz * dz) <= .012f) return
        sunDir.copyInto(shadowDir)
        shadowValid = true
        val lv = FloatArray(16); val lp = FloatArray(16)
        Matrix.setLookAtM(lv, 0, sunDir[0] * 17f, sunDir[1] * 17f, sunDir[2] * 17f, 0f, 0f, 0f, 0f, 1f, 0f)
        val e = scene.shadowExtent
        Matrix.orthoM(lp, 0, -e, e, -e, e, 1f, 40f)
        Matrix.multiplyMM(shadowVP, 0, lp, 0, lv, 0)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        gx.glViewport(0, 0, shadowSize, shadowSize)
        gx.glEnable(GLES30.GL_DEPTH_TEST)
        gx.glDepthFunc(GLES30.GL_LEQUAL)
        gx.glDepthMask(true)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        depthProg.use()
        depthProg.m4("uLightVP", shadowVP)
        depthProg.m4("uModel", identity)
        draw(solid, GLES30.GL_TRIANGLES)
        draw(poleMesh, GLES30.GL_TRIANGLES)
        scene.parts.forEachIndexed { i, p -> depthProg.m4("uModel", p.model); draw(partSolid[i], GLES30.GL_TRIANGLES) }
    }

    /**
     * 倒影：镜像相机（绕倒影平面翻过来的视图）只画亮的东西——自发光的部件、大屏、跑马灯、店招、灯箱、窗内霓虹，
     * 画完生成 mipmap。在主画面画完以后画，给下一帧的湿路面用（各程序的 uniform 已经是这一帧的）。
     */
    private fun renderReflection(pass: MachiCarPass?) {
        if (reflFbo == 0 || envState.wetness <= .02f) { reflReady = false; return }
        val y = scene.reflectionY
        Matrix.setIdentityM(mirror, 0)
        mirror[5] = -1f; mirror[13] = 2 * y
        Matrix.multiplyMM(mirrorView, 0, view, 0, mirror, 0)
        Matrix.multiplyMM(mirrorVP, 0, proj, 0, mirrorView, 0)
        val bias = floatArrayOf(.5f, 0f, 0f, 0f, 0f, .5f, 0f, 0f, 0f, 0f, .5f, 0f, .5f, .5f, .5f, 1f)
        Matrix.multiplyMM(reflMatrix, 0, bias, 0, mirrorVP, 0)
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, reflFbo)
        gx.glViewport(0, 0, reflW, reflH)
        gx.glClearColor(0f, 0f, 0f, 1f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        gx.glEnable(GLES30.GL_DEPTH_TEST)
        gx.glDepthMask(true)
        gx.glDisable(GLES30.GL_BLEND)
        world.use()
        world.m4("uViewProj", mirrorVP)
        world.f1("uGlowOnly", 1f)
        world.f1("uReflectOn", 0f)
        world.m4("uModel", identity)
        draw(solid, GLES30.GL_TRIANGLES)
        scene.parts.forEachIndexed { i, p -> world.m4("uModel", p.model); draw(partSolid[i], GLES30.GL_TRIANGLES) }
        if (pass != null) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, carAt[0], carAt[1], carAt[2])
            Matrix.rotateM(model, 0, Math.toDegrees(carAt[3].toDouble()).toFloat(), 0f, 1f, 0f)
            world.m4("uModel", model)
            world.f1("uClip", scene.half)
            draw(carMesh, GLES30.GL_TRIANGLES)
            world.f1("uClip", 0f)
        }
        world.f1("uGlowOnly", 0f)
        world.m4("uModel", identity)
        gx.glBindVertexArray(signs.vao)
        screen.use()
        screen.m4("uViewProj", mirrorVP)
        bindTex(current?.tex ?: pool[0].tex)
        boardFaces.forEach { drawRange(it) }
        led.use()
        led.m4("uViewProj", mirrorVP)
        ledStates.forEach { drawLed(it) }
        sign.use()
        sign.m4("uViewProj", mirrorVP)
        drawSigns(0..1, true)
        gx.glEnable(GLES30.GL_BLEND)
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        gx.glDepthMask(false)
        drawSigns(2..6, true)
        gx.glDepthMask(true)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glBindVertexArray(0)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, reflTex)
        gx.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        reflReady = true
    }

    /** 场景的贴图招牌，按模式挑（倒影里只画标了 reflect 的）。招牌流的 VAO 已绑好。 */
    private fun drawSigns(modes: IntRange, reflection: Boolean) {
        scene.signs.forEachIndexed { i, s ->
            if (s.mode !in modes || (reflection && !s.reflect)) return@forEachIndexed
            sign.i1("uMode", s.mode)
            sign.f1("uEmissive", s.emissive)
            sign.f1("uAspect", s.aspect)
            val level = scene.signLevel[i]
            val tint = s.tintKey?.let { lin(it) }
            if (tint != null) sign.f3("uTint", tint[0] * level, tint[1] * level, tint[2] * level) else sign.f3("uTint", level, level, level)
            bindTex(sceneTex[scene.signTex[i]])
            drawRange(signRanges[i])
        }
    }

    private fun drawLed(s: LedState) {
        bindTex(s.tex)
        led.f1("uScroll", s.scroll)
        led.f1("uUsed", s.used)
        led.f1("uWindow", s.window)
        led.f1("uDots", s.led.dots)
        led.f1("uAspect", s.aspect)
        drawRange(s.range)
    }

    /** 车底影子（0..5）与车头光斑（6..11）：两张贴地的矩形，按车的朝向转。 */
    private fun writeCarQuads() {
        val cx = carAt[0]; val cz = carAt[2]; val yaw = carAt[3]
        val c = cos(yaw); val s = sin(yaw)
        var o = 0
        fun quad(ox: Float, w: Float, d: Float, y: Float) {
            val uvs = arrayOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f), floatArrayOf(1f, 1f), floatArrayOf(0f, 0f), floatArrayOf(1f, 1f), floatArrayOf(0f, 1f))
            for (uv in uvs) {
                val lx = ox + (uv[0] - .5f) * w; val lz = (uv[1] - .5f) * d
                // three 的 rotation.y：x' = x cos + z sin，z' = -x sin + z cos
                carQuad[o] = cx + lx * c + lz * s; carQuad[o + 1] = y; carQuad[o + 2] = cz - lx * s + lz * c
                carQuad[o + 3] = 0f; carQuad[o + 4] = 1f; carQuad[o + 5] = 0f
                carQuad[o + 6] = uv[0]; carQuad[o + 7] = uv[1]
                o += 8
            }
        }
        quad(0f, 3.7f, 1.9f, scene.roadY + .004f)
        quad(3.4f, 3.6f, 2.4f, scene.roadY + .008f)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, carQuadBuf)
        carQuadFb.clear(); carQuadFb.put(carQuad); carQuadFb.flip()
        gx.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, carQuad.size * 4, carQuadFb)
    }

    /** 对焦深度（离镜头的距离）：画面中心、歌词屏，或画面中心往前往后挪。 */
    private fun focusDepth(): Float {
        val center = CAMERA_DISTANCE
        return when (tuning.focus) {
            "lyrics" -> {
                val fp = scene.focus
                val dx = fp[0] - eye[0]; val dy = fp[1] - eye[1]; val dz = fp[2] - eye[2]
                -(dx * camDir[0] + dy * camDir[1] + dz * camDir[2])
            }
            "manual" -> center + tuning.focusOffset
            else -> center
        }
    }

    private fun drawWeather(rainAmount: Float) {
        val r = min(1f, rainAmount)
        val density = max(.15f, r)
        val rainColor = lerp3(FloatArray(3), skyBottom, linHex(MachiColor.hex("#dfe9ff")), .72f)
        val streetC = lin("streetLight"); val interior = lin("interiorLight")
        val glintColor = lerp3(FloatArray(3), streetC, interior, .4f)
        val glintScale = 1 - .9f * envState.daylight
        val glints = FloatArray(12)
        scene.glints.take(3).forEachIndexed { i, g ->
            glints[i * 4] = g[0]; glints[i * 4 + 1] = g[1]; glints[i * 4 + 2] = g[2]; glints[i * 4 + 3] = max(.001f, g[3] * glintScale)
        }
        gx.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        if (r > .01f) {
            rainProg.use()
            ground(rainProg)
            rainProg.m4("uViewProj", viewProj)
            rainProg.f1("uTime", ambient)
            rainProg.f2("uWind", sin(scene.windYaw) * scene.windSlant, cos(scene.windYaw) * scene.windSlant)
            rainProg.f1("uLength", .42f)
            rainProg.f1("uSpeed", 11f)
            rainProg.f1("uDensity", min(1f, r * 4) * (.35f + .65f * density))
            rainProg.f4v("uGlints", glints, 3)
            rainProg.f3("uColor", rainColor)
            rainProg.f3("uGlintColor", glintColor)
            rainProg.f1("uOpacity", .3f)
            draw(rain, GLES30.GL_LINES)

            splashProg.use()
            ground(splashProg)
            splashProg.m4("uViewProj", viewProj)
            splashProg.f1("uTime", ambient)
            splashProg.f1("uRate", 1.6f)
            splashProg.f1("uDensity", min(1f, r * 4) * (.3f + .7f * density))
            splashProg.f3("uColor", rainColor[0] * .8f, rainColor[1] * .8f, rainColor[2] * .8f)
            gx.glBindVertexArray(splash.vao)
            gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, splash.count)
        }
        if (envState.wetness > .05f && drip.count > 0) {
            dripProg.use()
            dripProg.m4("uViewProj", viewProj)
            dripProg.f1("uTime", ambient)
            dripProg.f3("uCamRight", camRight)
            dripProg.f3("uColor", lerp3(FloatArray(3), rainColor, interior, .25f))
            dripProg.f1("uAmount", min(1f, envState.wetness * 1.2f))
            gx.glBindVertexArray(drip.vao)
            gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, drip.count)
        }
        val s = min(1f, envState.snow * (.75f + .25f * intensity))
        if (s > .01f) {
            gx.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            snowProg.use()
            ground(snowProg)
            snowProg.m4("uViewProj", viewProj)
            snowProg.f1("uTime", ambient)
            snowProg.f2("uWind", sin(scene.windYaw) * scene.windSlant, cos(scene.windYaw) * scene.windSlant)
            snowProg.f1("uDensity", s * .85f)
            snowProg.f1("uPixelsPerUnit", glHeight / (2 * halfHeight / zoom))
            snowProg.f4v("uGlints", glints, 3)
            snowProg.f3("uColor", lerp3(FloatArray(3), linHex(MachiColor.hex("#f4f7fc")), hemiSky, .18f))
            snowProg.f3("uGlintColor", streetC)
            draw(snow, GLES30.GL_POINTS)
        }
    }

    private fun ground(p: MProg) {
        p.f4v("uRoof", roofData, 4)
        p.f4("uRoofY", roofY)
        p.f1("uGroundY", scene.groundY)
        p.f1("uHalf", scene.half)
    }

    private val srgbOut = FloatArray(3)
    private fun srgb(c: FloatArray): FloatArray { for (i in 0 until 3) srgbOut[i] = linearToSrgb(c[i].coerceIn(0f, 1f)); return srgbOut }

    private fun common(p: MProg) {
        p.f3("uHemiSky", hemiSkyI)
        p.f3("uHemiGround", hemiGroundI)
        p.f3("uSunDir", sunDir)
        p.f3("uSunColor", sunColor)
        p.f4v("uPL", scene.pl, 6)
        p.f3v("uPC", scene.pc, 6)
        p.f3v("uSpotPos", scene.spotPos, 3)
        p.f3v("uSpotDir", scene.spotDir, 3)
        p.f3v("uSpotColor", scene.spotColor, 3)
        p.f3v("uSpotParam", scene.spotParam, 3)
        p.f3("uAmbient", scene.ambientLight)
        p.f3("uMistColor", mistColor)
        p.f1("uMistAmount", mistAmount)
        p.f1("uTime", ambient)
        p.f2("uWind", wind[0], wind[1])
        p.f4("uGlowA", scene.glowA)
        p.f3("uGlowColorA", scene.glowColorA)
        p.f4("uGlowB", scene.glowB)
        p.f3("uGlowColorB", scene.glowColorB)
        p.f1("uHaze", haze)
        p.f1("uLightning", lightning)
        p.f3("uCamPos", eye)
        p.f3("uCamFwd", -camDir[0], -camDir[1], -camDir[2])
        p.f1("uSnow", envState.snowCover)
        val sc = linHex(MachiColor.hex("#f2f5fa"))
        p.f3("uSnowColor", sc)
        p.f4v("uRoof", roofData, 4)
        p.f4("uRoofY", roofY)
        p.i1("uShadowMap", 7)
        p.m4("uShadowVP", shadowVP)
        p.f1("uShadowOn", if (shadowSize > 1 && shadowValid) 1f else 0f)
    }

    private fun bindTex(id: Int) {
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, id)
    }

    private fun signDraw(tex: Int, level: Float, range: SignRange) {
        bindTex(tex)
        sign.f3("uTint", level, level, level)
        drawRange(range)
    }

    private fun drawRange(r: SignRange) = gx.glDrawArrays(GLES30.GL_TRIANGLES, r.first, r.count)

    private fun draw(mesh: MMesh, mode: Int) {
        if (mesh.count <= 0) return
        gx.glBindVertexArray(mesh.vao)
        gx.glDrawArrays(mode, 0, mesh.count)
    }

    /**
     * 超分要的速度图：会动的东西（门、风扇、车）按上一帧的模型矩阵算各自的运动矢量；
     * 旗（顶点在 CPU 上摆）、跑马灯（贴图在滚）、切换中的大屏只按相机算，另外标上反应度。
     * 只留和场景深度一致的那层（被挡住的不写）。
     */
    private fun velocityPass(a: MachiAsr, depthTex: Int, pass: MachiCarPass?, glitch: Float) {
        gx.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, a.velFbo)
        gx.glViewport(0, 0, glWidth, glHeight)
        gx.glClearColor(0f, 0f, 0f, 0f)
        gx.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        gx.glDisable(GLES30.GL_DEPTH_TEST)
        gx.glDisable(GLES30.GL_BLEND)
        gx.glDisable(GLES30.GL_CULL_FACE)
        gx.glDepthMask(false)
        val p = a.pVel
        p.use()
        gx.glActiveTexture(GLES30.GL_TEXTURE0)
        gx.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex)
        p.i1("tDepth", 0)
        p.f2("uRender", glWidth.toFloat(), glHeight.toFloat())
        p.m4("uViewProj", viewProj)
        p.m4("uCurVP", curVP)
        p.m4("uPrevVP", prevVP)
        p.f1("uReactive", 0f)
        p.f1("uClip", 0f)
        if (!partsPrimed) {
            scene.parts.forEachIndexed { i, part -> part.model.copyInto(prevPartModels[i]) }
            partsPrimed = true
        }
        scene.parts.forEachIndexed { i, part ->
            val prev = prevPartModels[i]
            if (!part.model.contentEquals(prev)) {
                p.m4("uModel", part.model)
                p.m4("uPrevModel", prev)
                draw(partSolid[i], GLES30.GL_TRIANGLES)
                part.model.copyInto(prev)
            }
        }
        if (pass != null) {
            // 换了一辆车（或者第一帧）：上一帧的位置对不上，只按相机算
            val jump = !prevCarValid || abs(prevCarModel[12] - model[12]) + abs(prevCarModel[14] - model[14]) > 2f
            if (jump) model.copyInto(prevCarModel)
            p.m4("uModel", model)
            p.m4("uPrevModel", prevCarModel)
            p.f1("uClip", scene.half)
            draw(carMesh, GLES30.GL_TRIANGLES)
            if (pass.colorIndex % MACHI_CAR_COLORS.size == MACHI_TAXI_INDEX) draw(taxiMesh, GLES30.GL_TRIANGLES)
            p.f1("uClip", 0f)
            model.copyInto(prevCarModel)
            prevCarValid = true
        } else prevCarValid = false
        p.m4("uModel", identity)
        p.m4("uPrevModel", identity)
        if (scene.flags.isNotEmpty()) {
            p.f1("uReactive", .5f)
            gx.glBindVertexArray(flagVao)
            gx.glDrawArrays(GLES30.GL_TRIANGLES, 0, scene.flags.size * MACHI_FLAG_VERTS)
        }
        gx.glBindVertexArray(signs.vao)
        p.f1("uReactive", .6f)
        ledStates.forEach { drawRange(it.range) }
        if (glitch > 0f) {
            p.f1("uReactive", glitch * .8f)
            boardFaces.forEach { drawRange(it) }
        }
        gx.glBindVertexArray(0)
        gx.glDepthMask(true)
    }

    override fun glRelease() {
        listOf(world, sign, screen, led, sky, rainProg, splashProg, dripProg, snowProg).forEach { it.release() }
        (listOf(solid, glass, signs, skyQuad, rain, splash, drip, snow, carMesh, taxiMesh, poleMesh) + partSolid + partGlass).forEach { it.release() }
        gx.glDeleteVertexArrays(2, intArrayOf(flagVao, carQuadVao), 0)
        gx.glDeleteBuffers(2, intArrayOf(flagBuf, carQuadBuf), 0)
        glowFx?.release(); glowFx = null
        depthProg.release()
        gx.glDeleteFramebuffers(2, intArrayOf(shadowFbo, reflFbo), 0)
        gx.glDeleteRenderbuffers(1, intArrayOf(reflDepth), 0)
        if (textures.isNotEmpty()) gx.glDeleteTextures(textures.size, textures.toIntArray(), 0)
        releaseTarget()
        asr?.release(); asr = null
        screenBitmap?.recycle(); screenBitmap = null
        ledBitmap?.recycle(); ledBitmap = null
        flagTex.clear()
        post?.release(); post = null
    }
}
