// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的场景接口（scenes/types.ts 的 MachiScene）：渲染器（FxMachi.kt）只管画——天空、实体、玻璃、招牌、大屏、跑马灯、
// 光斑、车、旗、光柱、白气、天气、阴影、倒影、后期；场景交出静态几何、会动的部件、招牌贴图与摆位、灯、构图，
// 每帧按时间、天气、节拍把灯与自发光件的亮度填好。三个场景：便利店（这里）、加油站（MachiStation.kt）、城寨（MachiKowloon.kt）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val PIF = PI.toFloat()
internal const val MACHI_DEG = PIF / 180f

/** 一块贴图面。place 是矩形；poly 是自定的多边形（每点 x y z u v，按扇形三角化）。 */
internal class MachiSign(
    val place: KPlace?,
    val tex: Int,
    /** 0 自发光、1 受光（+ emissive）、2 加色、5 全息面板、6 全息光束。 */
    val mode: Int,
    val reflect: Boolean = true,
    val emissive: Float = 0f,
    val u0: Float = 0f, val v0: Float = 0f, val u1: Float = 1f, val v1: Float = 1f,
    val poly: List<FloatArray>? = null,
    val normal: FloatArray? = null,
    /** 全息屏这类：亮度再乘这个颜色（调色板的键）。 */
    val tintKey: String? = null,
) {
    val aspect get() = place?.let { it.w / it.h } ?: 1f
}

/** 一张招牌贴图：全分辨率宽高（预览减半），怎么画。 */
internal class MachiTex(val w: Int, val h: Int, val paint: (Bitmap) -> Unit)

/** 一条 LED 跑马灯：摆位、竖向点数、角色（ticker 跟着当前行换字）。 */
internal class MachiLed(val place: KPlace, val dots: Float, val role: String)

/** 一个会动的部件：几何（本地）与每帧的模型矩阵。 */
internal class MachiPart(val geo: MachiGeo) { val model = FloatArray(16).also { Matrix.setIdentityM(it, 0) } }

internal class MachiFlagFace(val background: Int, val ink: Int, val text: String, val icon: Int?)

internal class MachiSceneCtx(
    val slots: MachiSlots,
    val palette: MachiPalette,
    val font: MachiFont,
    val song: FxSong,
    val lines: List<FxLine>,
    val seed: String,
    val theme: FxTheme,
    val lin: (String) -> FloatArray,
) {
    val title get() = song.title?.takeIf { it.isNotBlank() }
    val artist get() = song.artist?.takeIf { it.isNotBlank() }
    val album get() = song.album?.takeIf { it.isNotBlank() }
}

/** 每帧交给场景的东西（MachiSceneFrame）。 */
internal class MachiSceneFrame {
    var songTime = 0.0
    var ambient = 0f
    var dt = 0f
    var staticMode = false
    var chorus = 0f
    var chorusGlow = 0f
    var level = 0f
    var flicker = 1f
    var thump = 0f
    var target = -1
    var rain = 0f
    lateinit var look: MachiLook
    lateinit var env: MachiEnv
    lateinit var beat: MachiBeat
}

internal abstract class MachiScene(val ctx: MachiSceneCtx) {
    /** 没有曲名时招牌、大屏上用的名字。 */
    abstract val name: String
    val slots get() = ctx.slots
    val geo = MachiGeo(ctx.slots)
    val parts = ArrayList<MachiPart>()
    var framing: List<FloatArray> = emptyList()
    var viewAz = 45f * MACHI_DEG
    var viewEl = 30f * MACHI_DEG
    var viewZoom = 1.5f
    val focus = FloatArray(3)
    var reflectionY = .06f
    var groundY = 0f
    val half = 6f
    /** 雨雪落不进去的屋顶：x0 z0 x1 z1 y，最多 4 块。 */
    val roofs = ArrayList<FloatArray>()
    var drips: List<KDrip> = emptyList()
    /** 雨丝、雪片在灯下发亮的地方：x y z 半径，3 处。 */
    var glints: List<FloatArray> = emptyList()
    val glowA = FloatArray(4)
    val glowB = FloatArray(4)
    var windYaw = 0f
    var windSlant = .12f
    val puddleOffset = FloatArray(2)
    var puddleAmount = .6f
    var lanes: List<MachiLane> = emptyList()
    var roadY = 0f
    var flags: List<MachiFlagSpot> = emptyList()
    var flagFaces: List<MachiFlagFace> = emptyList()
    var cones: List<MachiCone> = emptyList()
    var coneKey = "streetLight"
    var steam: List<MachiSteamSource> = emptyList()
    val boardFaces = ArrayList<KPlace>()
    var boardW = 1f
    var boardH = 1f
    val leds = ArrayList<MachiLed>()
    val textures = ArrayList<MachiTex>()
    val signs = ArrayList<MachiSign>()
    val pools = ArrayList<KPool>()
    /** 车底的软影子（乘到地上，浓度 = level）。 */
    val shadows = ArrayList<KPool>()

    // —— 每帧填的 ——
    lateinit var signLevel: FloatArray
    lateinit var signTex: IntArray
    var holoGlitch = 0f
    /** 自发光件（slot 名 glow:角色）的亮度倍数。 */
    val glow = HashMap<String, Float>()
    val pl = FloatArray(24)
    val pc = FloatArray(18)
    val spotPos = FloatArray(9)
    val spotDir = FloatArray(9)
    val spotColor = FloatArray(9)
    val spotParam = FloatArray(9)
    val ambientLight = FloatArray(3)
    lateinit var poolLevel: FloatArray
    val glowColorA = FloatArray(3)
    val glowColorB = FloatArray(3)
    var coneLevel = 0f
    /** 要重画的贴图下标。 */
    val dirty = HashSet<Int>()
    open val busy: Boolean get() = false

    abstract fun build()
    abstract fun direct(f: MachiSceneFrame)
    open fun ledText(role: String, target: Int): String = machiTickerText(target, ctx.lines, ctx.song, name)
    open fun onBoard(target: Int, immediate: Boolean) {}
    /** 跑马灯的速度倍数（上游 ledStrip 的 speed）。 */
    open fun ledSpeed(chorus: Float) = .8f + .4f * chorus
    /** 阴影相机的半宽（楼高的场景要大一点）。 */
    open val shadowExtent = 9.5f

    fun finishBuild() {
        signLevel = FloatArray(signs.size) { 1f }
        signTex = IntArray(signs.size) { signs[it].tex }
        poolLevel = FloatArray(pools.size)
        clearLights()
    }

    fun tex(w: Int, h: Int, paint: (Bitmap) -> Unit): Int { textures += MachiTex(w, h, paint); return textures.size - 1 }
    fun sign(s: MachiSign): Int { signs += s; return signs.size - 1 }

    /** 全部灯关掉：没用上的灯挪到底座下面老远（着色器里不会除到 0、smoothstep 两头也不相等）。 */
    fun clearLights() {
        pl.fill(0f); pc.fill(0f); spotColor.fill(0f); ambientLight.fill(0f)
        for (i in 0 until 6) { pl[i * 4 + 1] = -100f; pl[i * 4 + 3] = 1f }
        for (i in 0 until 3) {
            spotPos[i * 3] = 0f; spotPos[i * 3 + 1] = -100f; spotPos[i * 3 + 2] = 0f
            spotDir[i * 3] = 0f; spotDir[i * 3 + 1] = 1f; spotDir[i * 3 + 2] = 0f
            spotParam[i * 3] = .9f; spotParam[i * 3 + 1] = .95f; spotParam[i * 3 + 2] = 1f
        }
    }

    /** 点光：位置、照到多远、颜色 × 强度。 */
    fun point(i: Int, x: Float, y: Float, z: Float, distance: Float, color: FloatArray, intensity: Float) {
        pl[i * 4] = x; pl[i * 4 + 1] = y; pl[i * 4 + 2] = z; pl[i * 4 + 3] = distance
        for (k in 0 until 3) pc[i * 3 + k] = color[k] * intensity
    }

    /** 聚光（three 的 SpotLight：angle 外圈半角、penumbra 软边比例）。 */
    fun spot(i: Int, pos: FloatArray, tx: Float, ty: Float, tz: Float, color: FloatArray, intensity: Float, angle: Float, penumbra: Float, distance: Float) {
        val dx = pos[0] - tx; val dy = pos[1] - ty; val dz = pos[2] - tz
        val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
        for (k in 0 until 3) { spotPos[i * 3 + k] = pos[k]; spotColor[i * 3 + k] = color[k] * intensity }
        spotDir[i * 3] = dx / l; spotDir[i * 3 + 1] = dy / l; spotDir[i * 3 + 2] = dz / l
        spotParam[i * 3] = cos(angle); spotParam[i * 3 + 1] = cos(angle * (1 - penumbra)); spotParam[i * 3 + 2] = distance
    }

    fun glowA(x: Float, z: Float, r: Float) { glowA[0] = x; glowA[1] = 0f; glowA[2] = z; glowA[3] = r }
    fun glowB(x: Float, z: Float, r: Float) { glowB[0] = x; glowB[1] = 0f; glowB[2] = z; glowB[3] = r }
    fun glowColors(a: FloatArray, ka: Float, b: FloatArray, kb: Float) {
        for (k in 0 until 3) { glowColorA[k] = a[k] * ka; glowColorB[k] = b[k] * kb }
    }
}

/** 台座（geometry/plinth.ts）：三层土石加一圈深色底框，三个场景共用。 */
internal fun machiPlinth(g: MachiGeo, s: MachiSlots, half: Float = 6f, depth: Float = .6f) {
    val size = half * 2
    g.box(s.toon("plinthTop"), size, .1f, size, 0f, -.05f, 0f)
    g.box(s.toon("plinthMid"), size - .024f, .2f, size - .024f, 0f, -.2f, 0f)
    g.box(s.toon("plinthLow"), size - .012f, .22f, size - .012f, 0f, -.41f, 0f)
    g.box(s.toon("plinthTrim"), size + .08f, .1f, size + .08f, 0f, -depth + .05f, 0f)
}

/** 构图点里底座的那几个角：上四角，再加看得见的那几个下角。 */
internal fun machiBaseFraming(out: MutableList<FloatArray>, keep: (Float, Float) -> Boolean, half: Float = 6f, depth: Float = .6f) {
    for (x in floatArrayOf(-half, half)) for (z in floatArrayOf(-half, half)) {
        out += floatArrayOf(x, 0f, z)
        if (keep(x, z)) out += floatArrayOf(x, -depth, z)
    }
}

/** 按种子算的 0..1（场景里那些上游用 Math.random 或 hash 的地方）。 */
internal fun machiHash01(key: String, index: Int, salt: Int): Float {
    val h = fxHash("$key:$index:$salt")
    return ((h.toLong() and 0xffffffffL) % 100000L) / 100000f
}

// =============================================================================================
// 便利店

internal class KonbiniScene(ctx: MachiSceneCtx) : MachiScene(ctx) {
    override val name = "KONBINI"
    private val variation = KonbiniVariation(ctx.seed)
    private val doorEvents = konbiniDoorEvents(ctx.lines, variation)
    private lateinit var built: KonbiniBuilt
    private val doors = ArrayList<MachiPart>()
    private val fans = ArrayList<MachiPart>()
    private var fascia = 0
    private val pylons = ArrayList<Int>()
    private var neon = 0

    override fun build() {
        built = buildKonbini(slots, variation, ctx.seed, geo)
        viewAz = KLayout.VIEW_AZ; viewEl = KLayout.VIEW_EL; viewZoom = KLayout.VIEW_ZOOM
        focus[0] = KLayout.BOARD_CX + sin(KLayout.BOARD_AZ) * KLayout.BOARD_W / (2 * sqrt(3f))
        focus[1] = KLayout.BOARD_Y0 + KLayout.BOARD_H / 2
        focus[2] = KLayout.BOARD_CZ + cos(KLayout.BOARD_AZ) * KLayout.BOARD_W / (2 * sqrt(3f))
        reflectionY = .06f
        groundY = 0f
        framing = built.framing
        roofs += floatArrayOf(KonbiniRoof.x0, KonbiniRoof.z0, KonbiniRoof.x1, KonbiniRoof.z1, KonbiniRoof.y)
        drips = built.drips
        glints = built.glints
        built.glowA.copyInto(glowA); built.glowB.copyInto(glowB)
        windYaw = variation.windYaw; windSlant = variation.windSlant
        puddleOffset[0] = variation.puddleOffset[0]; puddleOffset[1] = variation.puddleOffset[1]
        puddleAmount = variation.puddleAmount
        val reach = 8f
        lanes = listOf(
            MachiLane(-reach, KLayout.ROAD_INNER + .92f, reach, KLayout.ROAD_INNER + .92f),
            MachiLane(reach, KLayout.ROAD_OUTER - 1.12f, -reach, KLayout.ROAD_OUTER - 1.12f),
            MachiLane(KLayout.ROAD_INNER + .92f, reach, KLayout.ROAD_INNER + .92f, -reach),
            MachiLane(KLayout.ROAD_OUTER - 1.12f, -reach, KLayout.ROAD_OUTER - 1.12f, reach),
        )
        roadY = KLayout.ROAD
        flags = listOf(-3.25f, -2.5f, -1.78f).map { MachiFlagSpot(it, KLayout.LOT, 1.9f, .35f) }
        val lamp = built.lampHead
        cones = listOf(MachiCone(lamp, floatArrayOf(lamp[0] - .2f, KLayout.ROAD, lamp[2]), 1.65f, 1f))
        steam = listOf(
            MachiSteamSource(-2.4f, KLayout.ROAD + .02f, (KLayout.ROAD_INNER + KLayout.ROAD_OUTER) / 2 + .3f, 7, 4.4f, 1f),
            MachiSteamSource(-.1f - .12f, KLayout.ROOF_TOP + .68f, -4.75f + .2f, 5, 3.3f, .6f),
        )
        boardFaces += built.boardFaces
        boardW = KLayout.BOARD_W - .14f
        boardH = KLayout.BOARD_H - .12f
        leds += MachiLed(built.fasciaRight, 18f, "ticker")
        repeat(2) { doors += MachiPart(built.door).also { parts += it } }
        built.fanBases.forEach { fans += MachiPart(built.fan).also { p -> it.copyInto(p.model); parts += p } }
        pools += built.pools
        paintSigns()
        finishBuild()
    }

    private fun paintSigns() {
        val font = ctx.font
        val palette = ctx.palette
        val brand = palette.brand
        val title = ctx.title ?: ctx.album ?: name
        fun icon(i: Int) = i % 3
        val ff = built.fasciaFront
        fascia = sign(MachiSign(ff, tex(1600, Math.round(1600 * ff.h / ff.w)) {
            paintKonbiniFascia(it, font, title, icon(0), palette["signBase"], palette["signText"], brand)
        }, 0))
        val pf = built.pylonFaces[0]
        val pylonTex = tex(384, Math.round(384 * pf.h / pf.w)) { paintKonbiniPylon(it, font, icon(0), palette["signBase"], brand) }
        built.pylonFaces.forEach { pylons += sign(MachiSign(it, pylonTex, 0)) }
        val posterA = tex(256, 364) {
            paintKonbiniPoster(it, font, ctx.artist ?: title, ctx.album ?: "NOW ON SALE", icon(1), brand[1], brand[0], brand[2], "NEW")
        }
        val posterB = tex(256, 364) { paintKonbiniPoster(it, font, ctx.album ?: title, "LIMITED", icon(2), brand[2], -1, brand[0], "限定") }
        built.posters.forEachIndexed { i, p -> posters += sign(MachiSign(p, if (i == 0) posterA else posterB, 0, reflect = false)) }
        neon = sign(MachiSign(built.neon, tex(256, 256) { paintKonbiniNeon(it, icon(0), palette["neon"]) }, 2))
        val af = built.aFrame
        sign(MachiSign(af, tex(256, Math.round(256 * af.h / af.w)) {
            paintKonbiniAFrame(it, font, "本日のテーマ", title, ctx.song.artist ?: "", icon(1), MachiColor.hex("#eef1ea"), brand[0])
        }, 1, reflect = false))
        // 屋顶 logo：顶盖三角，形状坐标映射到贴图（外接正方形）。
        val reach = built.lidShape.maxOf { sqrt(it[0] * it[0] + it[1] * it[1]) } * 1.02f
        val poly = built.lidShape.take(3).map { pt ->
            floatArrayOf(built.lidCenter[0] + pt[0], built.lidTop + .004f, built.lidCenter[2] - pt[1], pt[0] / (2 * reach) + .5f, pt[1] / (2 * reach) + .5f)
        }
        sign(MachiSign(null, tex(512, 512) {
            val s = it.width.toFloat()
            val corners = built.lidShape.take(3).map { p -> floatArrayOf((p[0] / (2 * reach) + .5f) * s, (.5f - p[1] / (2 * reach)) * s) }
            paintKonbiniRoofLogo(it, corners, icon(0), brand, -PIF / 4)
        }, 1, reflect = false, emissive = .32f, poly = poly, normal = floatArrayOf(0f, 1f, 0f)))
        flagFaces = listOf(
            MachiFlagFace(brand[0], -1, title, null),
            MachiFlagFace(brand[2], -1, "新発売", icon(0)),
            MachiFlagFace(brand[1], palette["signText"], "おでん", null),
        )
    }

    private val posters = ArrayList<Int>()
    override fun ledSpeed(chorus: Float) = 1f + .5f * chorus
    private var doorOpenness = 0f

    override fun direct(f: MachiSceneFrame) {
        val look = f.look
        val beat = f.beat
        val d = f.env.daylight
        val streetFlicker = if (f.staticMode) 1f else machiFlicker(f.ambient + 3.1f, "${ctx.seed}:street", .45f)
        val street = look.streetLamps * (.75f + .25f * streetFlicker)
        doorOpenness = konbiniDoorOpenness(doorEvents, f.songTime, variation, ctx.lines.isEmpty())
        val interiorLevel = (1 + .1f * f.chorus + .06f * doorOpenness) * look.artificial * beat.warm
        val poolsLevel = (1 - .85f * d) * (1 + f.thump)
        glow["neonRim"] = (.75f + .25f * f.flicker) * (1 + .4f * f.chorus) * look.artificial * beat.neon(1)
        glow["lampHead"] = .15f + .85f * look.streetLamps
        val interior = ctx.lin("interiorLight"); val spill = ctx.lin("spillLight"); val vend = ctx.lin("vendingLight"); val streetC = ctx.lin("streetLight")
        clearLights()
        fun pt(i: Int, l: KLight, c: FloatArray, k: Float) = point(i, l.x, l.y, l.z, l.distance, c, k)
        pt(0, built.interiorLights[0], interior, 9f * interiorLevel)
        pt(1, built.interiorLights[1], interior, 8f * interiorLevel)
        pt(2, built.spillLights[0], spill, 4.2f * interiorLevel)
        pt(3, built.spillLights[1], spill, 3.6f * interiorLevel)
        pt(4, built.vendingLight, vend, 2.4f)
        val head = built.lampHead
        spot(0, head, head[0] - .3f, 0f, head[2], streetC, 26f * street, .95f, .65f, 9f)
        val night = 1 - .85f * d
        glowColors(interior, .55f * interiorLevel * night, streetC, .42f * street * night)
        coneLevel = street * (1 - .6f * d)
        pools.forEachIndexed { i, p ->
            poolLevel[i] = (when (p.key) { "streetLight" -> street; "spillLight" -> interiorLevel; else -> 1f }) * poolsLevel * p.level
        }
        // 招牌
        val signFlicker = if (f.chorusGlow > .5f) 1f else f.flicker
        val lift = 1 + .08f * f.chorusGlow + .05f * f.level
        signLevel[fascia] = .78f * lift * beat.lightbox(2)
        pylons.forEach { signLevel[it] = .95f * signFlicker * lift * beat.lightbox(0) }
        posters.forEach { signLevel[it] = .95f }
        val neonPulse = if (f.staticMode) 1f else .85f + .15f * sin(f.ambient * 2.2f) + .4f * f.chorusGlow
        signLevel[neon] = 1.6f * neonPulse * beat.neon(0)
        // 门、风扇
        doors.forEachIndexed { i, p ->
            Matrix.setIdentityM(p.model, 0)
            Matrix.translateM(p.model, 0, built.doorClosedX[i] + built.doorDirection[i] * .86f * doorOpenness, KLayout.FLOOR + .01f, built.doorZ)
        }
        fans.forEachIndexed { i, p ->
            built.fanBases[i].copyInto(p.model)
            Matrix.rotateM(p.model, 0, Math.toDegrees((-f.ambient * (variation.fanSpeed + i * .37f) * PIF * 2).toDouble()).toFloat(), 0f, 0f, 1f)
        }
    }
}
