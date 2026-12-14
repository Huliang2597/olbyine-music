// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的便利店街角（scenes/konbini：layout.ts、base.ts、store.ts、interior.ts、props.ts、konbiniLights.ts 的摆位）：
// 两条路在前右角相交，店占后左象限，屋顶三面广告塔，店招、立柱灯箱、贩卖机、空调外机、路灯、电线杆、反光镜、
// 停车标志、垃圾箱、A 字立牌，按歌变的自行车与伞。几何全写进 MachiGeo（静态），会动的只有两扇自动门和四个风扇。
// 路上的车、旗、光柱、白气在 MachiActors.kt，场景接口与每帧的灯在 MachiScene.kt 的 KonbiniScene。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val PIF = PI.toFloat()
private const val DEGF = PIF / 180f

internal object KLayout {
    const val HALF = 6f
    const val DEPTH = .6f
    const val ROAD = 0f
    const val LOT = .12f
    const val FLOOR = .16f
    const val ROAD_INNER = 2.2f
    const val ROAD_OUTER = 5.5f
    const val CURB = .16f
    const val EDGE_INSET = .24f
    const val SX0 = -5.4f
    const val SX1 = .8f
    const val SZ0 = -5.4f
    const val SZ1 = .4f
    const val WALL = .18f
    const val WALL_H = 3.2f
    const val ROOF_TOP = 3.42f
    const val PARAPET_TOP = 3.62f
    const val OVERHANG = .12f
    const val RIGHT_GLASS_END = -2.6f
    const val FRONT_PILLAR_END = -4.6f
    const val GLASS_BOTTOM = .24f
    const val GLASS_TOP = 2.5f
    const val DOOR_X0 = -1.3f
    const val DOOR_X1 = .5f
    const val DOOR_H = 2.2f
    const val DOOR_PANEL_W = .92f
    const val FASCIA_Y0 = 2.6f
    const val FASCIA_Y1 = 3.28f
    const val FASCIA_D = .16f
    const val BOARD_CX = -2.2f
    const val BOARD_CZ = -2.65f
    const val BOARD_W = 5.6f
    const val BOARD_H = 2.3f
    const val BOARD_Y0 = 4f
    val BOARD_AZ = 45f * DEGF
    val VIEW_AZ = 45f * DEGF
    val VIEW_EL = 31f * DEGF
    const val VIEW_ZOOM = 1.58f
    const val VEND_X = .82f
    val VEND_Z = floatArrayOf(-3.25f, -4.3f)
    const val VEND_W = 1f
    const val VEND_D = .74f
    const val VEND_H = 1.83f
}

/** 一块贴图招牌的摆放：中心、绕 y 转角、绕自身 x 的倾斜、宽高。 */
internal class KPlace(val x: Float, val y: Float, val z: Float, val rotY: Float, val w: Float, val h: Float, val tilt: Float = 0f)

internal class KLight(val x: Float, val y: Float, val z: Float, val distance: Float)

/** 地上的光斑：颜色键、亮度、尺寸、中心、圆还是条、高度、是否转 90°。 */
internal class KPool(val key: String, val level: Float, val w: Float, val d: Float, val x: Float, val z: Float, val round: Boolean, val y: Float, val turned: Boolean)

internal class KDrip(val x: Float, val z: Float, val from: Float, val to: Float, val period: Float, val phase: Float)

internal class KonbiniBuilt(
    val geo: MachiGeo,
    /** 一扇门的几何（门框 + 玻璃），本地坐标；两扇按 doorClosedX / doorDirection 摆。 */
    val door: MachiGeo,
    val doorClosedX: FloatArray,
    val doorDirection: FloatArray,
    val doorZ: Float,
    /** 风扇叶（本地），四个风扇的基准矩阵。 */
    val fan: MachiGeo,
    val fanBases: List<FloatArray>,
    val boardFaces: List<KPlace>,
    val fasciaFront: KPlace,
    val fasciaRight: KPlace,
    val pylonFaces: List<KPlace>,
    val aFrame: KPlace,
    val posters: List<KPlace>,
    val neon: KPlace,
    /** 广告塔顶盖：中心、三角（形状坐标）、顶面高度。 */
    val lidCenter: FloatArray,
    val lidShape: List<FloatArray>,
    val lidTop: Float,
    val lampHead: FloatArray,
    val interiorLights: List<KLight>,
    val spillLights: List<KLight>,
    val vendingLight: KLight,
    val pools: List<KPool>,
    val framing: List<FloatArray>,
    val drips: List<KDrip>,
    val glints: List<FloatArray>,
    val glowA: FloatArray,
    val glowB: FloatArray,
)

/** 自发光件：角色 → 颜色键与亮度倍数（KONBINI_GLOWS）。 */
internal val KONBINI_GLOWS = mapOf(
    "ceilingLight" to ("interiorLight" to 2.4f),
    "fridgeGlow" to ("vendingLight" to 1.5f),
    "vendingGlow" to ("vendingLight" to 1.7f),
    "lampHead" to ("streetLight" to 3.2f),
    "snackCase" to ("spillLight" to 1.6f),
    "screen" to ("led" to 1.3f),
    "redLamp" to ("brand0" to 1f),
    "neonRim" to ("neon" to 1.4f),
)

private fun v3(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

private class KBuild(val g: MachiGeo, val s: MachiSlots) {
    fun t(key: String) = s.toon(key)
    fun glow(role: String): Int { val (key, level) = KONBINI_GLOWS.getValue(role); return s.glow(role, key, level) }
    val glass get() = s.slot("glass", "glass", 3)
}

// —— 底座 ————————————————————————————————————————————————————————————————

private fun KBuild.base() {
    val h = KLayout.HALF
    val size = h * 2
    // 台座：三层土石加一圈深色底框。
    g.box(t("plinthTop"), size, .1f, size, 0f, -.05f, 0f)
    g.box(t("plinthMid"), size - .024f, .2f, size - .024f, 0f, -.2f, 0f)
    g.box(t("plinthLow"), size - .012f, .22f, size - .012f, 0f, -.41f, 0f)
    g.box(t("plinthTrim"), size + .08f, .1f, size + .08f, 0f, -KLayout.DEPTH + .05f, 0f)
    // 路面、场地的顶面：湿地面材质。
    val asphalt = s.slot("surface:asphalt", "asphalt", 2)
    val concrete = s.slot("surface:concrete", "concrete", 2)
    val ri = KLayout.ROAD_INNER; val ro = KLayout.ROAD_OUTER; val c = KLayout.CURB; val lot = KLayout.LOT
    g.planeUp(asphalt, size, size, 0f, KLayout.ROAD + .002f, 0f)
    fun surf(x0: Float, x1: Float, z0: Float, z1: Float) = g.planeUp(concrete, x1 - x0, z1 - z0, (x0 + x1) / 2, lot + .002f, (z0 + z1) / 2)
    surf(-h, ri - c, -h, ri - c)
    surf(ro + c, h, -h, ri)
    surf(-h, ri, ro + c, h)
    surf(ro + c, h, ro + c, h)
    // 场地与人行道的混凝土板、路缘石。
    val slabs = listOf(floatArrayOf(-h, ri, -h, ri), floatArrayOf(ro, h, -h, ri), floatArrayOf(-h, ri, ro, h), floatArrayOf(ro, h, ro, h))
    slabs.forEach { (x0, x1, z0, z1) -> g.boxSpan(t("concrete"), x0 + .002f, x1 - .002f, KLayout.ROAD, lot - .004f, z0 + .002f, z1 - .002f) }
    val curbTop = lot + .012f
    listOf(
        floatArrayOf(-h, ri, ri - c, ri), floatArrayOf(ri - c, ri, -h, ri), floatArrayOf(ro, h, ri - c, ri), floatArrayOf(ro, ro + c, -h, ri),
        floatArrayOf(-h, ri, ro, ro + c), floatArrayOf(ri - c, ri, ro, h), floatArrayOf(ro, h, ro, ro + c), floatArrayOf(ro, ro + c, ro, h),
    ).forEach { (x0, x1, z0, z1) -> g.boxSpan(t("curb"), x0, x1, KLayout.ROAD, curbTop, z0, z1) }
    // 斑马线、路边线、停止线。
    val paint = t("roadPaint")
    fun bar(x: Float, z: Float, w: Float, d: Float) = g.planeUp(paint, w, d, x, KLayout.ROAD + .006f, z)
    val ax0 = .15f; val ax1 = 1.95f
    var zz = ri + .42f
    while (zz < ro - .3f) { bar((ax0 + ax1) / 2, zz + .2f, ax1 - ax0, .4f); zz += .8f }
    val bz0 = -.95f; val bz1 = .85f
    var xx = ri + .42f
    while (xx < ro - .3f) { bar(xx + .2f, (bz0 + bz1) / 2, .4f, bz1 - bz0); xx += .8f }
    val inset = KLayout.EDGE_INSET
    listOf(-h to ax0 - .3f, ax1 + .3f to ri - .1f).forEach { (x0, x1) ->
        bar((x0 + x1) / 2, ri + inset, x1 - x0, .1f); bar((x0 + x1) / 2, ro - inset, x1 - x0, .1f)
    }
    listOf(-h to bz0 - .3f, bz1 + .3f to ri - .1f).forEach { (z0, z1) ->
        bar(ri + inset, (z0 + z1) / 2, .1f, z1 - z0); bar(ro - inset, (z0 + z1) / 2, .1f, z1 - z0)
    }
    bar(ax0 - .45f, (ri + ro) / 2 + .85f, .3f, (ro - ri) / 2 - .2f)
    bar((ri + ro) / 2 - .85f, bz0 - .45f, (ro - ri) / 2 - .2f, .3f)
    // 井盖与排水沟盖板。
    val dark = t("darkMetal")
    g.group(-2.4f, KLayout.ROAD + .01f, (ri + ro) / 2 + .3f) { g.cylinder(dark, .36f, .36f, .02f, 24) }
    var count = 0
    var gx = -5.4f
    while (gx < ri - .6f && count < 7) { g.box(dark, .7f, .012f, .22f, gx, KLayout.ROAD + .006f, ri + .13f); gx += 1.1f; count++ }
    var gz = -5.4f
    while (gz < ri - .6f && count < 14) { g.box(dark, .22f, .012f, .7f, ri + .13f, KLayout.ROAD + .006f, gz); gz += 1.1f; count++ }
}

// —— 店身 ————————————————————————————————————————————————————————————————

private fun KBuild.shell() {
    val x0 = KLayout.SX0; val x1 = KLayout.SX1; val z0 = KLayout.SZ0; val z1 = KLayout.SZ1; val wall = KLayout.WALL
    val h = KLayout.WALL_H; val fl = KLayout.FLOOR
    val outer = t("wall"); val lining = t("interiorWall"); val floor = t("interiorFloor"); val frame = t("frame")
    g.boxSpan(floor, x0, x1, KLayout.LOT - .02f, fl, z0, z1)
    g.boxSpan(outer, x0, x1, fl, h, z0, z0 + wall)
    g.boxSpan(outer, x0, x0 + wall, fl, h, z0, z1)
    g.boxSpan(outer, x1 - wall, x1, fl, h, z0, KLayout.RIGHT_GLASS_END)
    g.boxSpan(outer, x0, KLayout.FRONT_PILLAR_END, fl, h, z1 - wall, z1)
    g.boxSpan(outer, x0, x1, KLayout.GLASS_TOP, h, z1 - wall, z1)
    g.boxSpan(outer, x1 - wall, x1, KLayout.GLASS_TOP, h, KLayout.RIGHT_GLASS_END, z1)
    g.boxSpan(lining, x0 + wall, x1 - wall, fl, h - .05f, z0 + wall, z0 + wall + .02f)
    g.boxSpan(lining, x0 + wall, x0 + wall + .02f, fl, h - .05f, z0 + wall, z1 - wall)
    g.boxSpan(lining, x1 - wall - .02f, x1 - wall, fl, h - .05f, z0 + wall, KLayout.RIGHT_GLASS_END)
    g.boxSpan(frame, x1 - .12f, x1, fl, KLayout.GLASS_TOP, z1 - .12f, z1)
    g.boxSpan(frame, KLayout.FRONT_PILLAR_END, x1, fl, KLayout.GLASS_BOTTOM, z1 - .1f, z1)
    g.boxSpan(frame, x1 - .1f, x1, fl, KLayout.GLASS_BOTTOM, KLayout.RIGHT_GLASS_END, z1)
    g.boxSpan(frame, KLayout.FRONT_PILLAR_END, x1, KLayout.GLASS_TOP - .05f, KLayout.GLASS_TOP + .02f, z1 - .1f, z1)
    g.boxSpan(frame, x1 - .1f, x1, KLayout.GLASS_TOP - .05f, KLayout.GLASS_TOP + .02f, KLayout.RIGHT_GLASS_END, z1)
}

private fun KBuild.glazing() {
    val x1 = KLayout.SX1; val z1 = KLayout.SZ1
    val frame = t("frame")
    val bottom = KLayout.GLASS_BOTTOM; val top = KLayout.GLASS_TOP - .05f; val height = top - bottom
    fun pane(width: Float, x: Float, z: Float, rotY: Float) = g.group(x, bottom + height / 2, z, ry = rotY) { g.plane(glass, width, height) }
    listOf(KLayout.FRONT_PILLAR_END to KLayout.DOOR_X0 - .08f, KLayout.DOOR_X1 + .08f to x1 - .12f).forEach { (a, b) ->
        pane(b - a, (a + b) / 2, z1 - .05f, 0f)
        val n = max(1, Math.round((b - a) / 1.25f))
        for (i in 0..n) { val x = a + (b - a) * i / n; g.boxSpan(frame, x - .03f, x + .03f, bottom, top, z1 - .09f, z1 - .01f) }
    }
    val r0 = KLayout.RIGHT_GLASS_END; val r1 = z1 - .12f
    pane(r1 - r0, x1 - .05f, (r0 + r1) / 2, PIF / 2)
    val n = max(1, Math.round((r1 - r0) / 1.25f))
    for (i in 0..n) { val z = r0 + (r1 - r0) * i / n; g.boxSpan(frame, x1 - .09f, x1 - .01f, bottom, top, z - .03f, z + .03f) }
}

private fun KBuild.doorFrame() {
    val z1 = KLayout.SZ1; val fl = KLayout.FLOOR
    val frame = t("frame"); val dark = t("darkMetal")
    val mid = (KLayout.DOOR_X0 + KLayout.DOOR_X1) / 2
    g.boxSpan(frame, KLayout.DOOR_X0 - .08f, KLayout.DOOR_X0, fl, KLayout.GLASS_TOP, z1 - .1f, z1 + .08f)
    g.boxSpan(frame, KLayout.DOOR_X1, KLayout.DOOR_X1 + .08f, fl, KLayout.GLASS_TOP, z1 - .1f, z1 + .08f)
    g.boxSpan(frame, KLayout.DOOR_X0 - .9f, KLayout.DOOR_X1 + .9f, KLayout.DOOR_H, KLayout.DOOR_H + .16f, z1 - .02f, z1 + .1f)
    g.boxSpan(dark, mid - .18f, mid + .18f, KLayout.DOOR_H - .07f, KLayout.DOOR_H, z1 + .04f, z1 + .11f)
    g.boxSpan(t("rubber"), KLayout.DOOR_X0 - .1f, KLayout.DOOR_X1 + .1f, KLayout.LOT, KLayout.LOT + .012f, z1 + .12f, z1 + .85f)
    g.boxSpan(t("rubber"), KLayout.DOOR_X0, KLayout.DOOR_X1, fl, fl + .01f, z1 - .9f, z1 - .12f)
    val th = KLayout.GLASS_TOP - KLayout.DOOR_H - .16f
    g.group(mid, (KLayout.DOOR_H + .16f + KLayout.GLASS_TOP) / 2, z1 - .05f) { g.plane(glass, KLayout.DOOR_X1 - KLayout.DOOR_X0, th) }
}

/** 一扇门（本地坐标，底面在 0）：两根竖框、上下横框、把手、玻璃。 */
private fun buildDoorPanel(slots: MachiSlots): MachiGeo {
    val g = MachiGeo(slots)
    val frame = slots.toon("frame"); val dark = slots.toon("darkMetal"); val glass = slots.slot("glass", "glass", 3)
    val w = KLayout.DOOR_PANEL_W
    val ph = KLayout.DOOR_H - KLayout.FLOOR - .02f
    g.boxSpan(frame, -w / 2, -w / 2 + .05f, 0f, ph, -.025f, .025f)
    g.boxSpan(frame, w / 2 - .05f, w / 2, 0f, ph, -.025f, .025f)
    g.boxSpan(frame, -w / 2, w / 2, 0f, .09f, -.025f, .025f)
    g.boxSpan(frame, -w / 2, w / 2, ph - .05f, ph, -.025f, .025f)
    g.boxSpan(dark, -.02f, .02f, .9f, 1.25f, .025f, .045f)
    g.group(0f, ph / 2 + .02f, 0f) { g.plane(glass, w - .1f, ph - .14f) }
    return g
}

private fun KBuild.roof() {
    val x0 = KLayout.SX0; val x1 = KLayout.SX1; val z0 = KLayout.SZ0; val z1 = KLayout.SZ1
    val o = KLayout.OVERHANG; val top = KLayout.ROOF_TOP; val p = KLayout.PARAPET_TOP; val th = .1f
    val roof = t("roof"); val trim = t("trim")
    g.boxSpan(roof, x0 - o, x1 + o, KLayout.WALL_H, top, z0 - o, z1 + o)
    g.boxSpan(trim, x0 - o, x1 + o, top, p, z0 - o, z0 - o + th)
    g.boxSpan(trim, x0 - o, x1 + o, top, p, z1 + o - th, z1 + o)
    g.boxSpan(trim, x0 - o, x0 - o + th, top, p, z0 - o, z1 + o)
    g.boxSpan(trim, x1 + o - th, x1 + o, top, p, z0 - o, z1 + o)
    val pipe = t("metal")
    val px = x0 - .06f; val pz = z1 - .12f; val lot = KLayout.LOT
    g.cylinderAt(pipe, .045f, top - lot - .2f, px, lot + .2f, pz, segments = 10)
    g.tube(pipe, px, lot + .22f, pz, px - .05f, lot + .06f, pz + .2f, .045f)
    g.tube(pipe, px, top - .02f, pz, px + .18f, top - .02f, pz + .2f, .04f)
}

private fun KBuild.fascia(): Pair<KPlace, KPlace> {
    val x0 = KLayout.SX0; val x1 = KLayout.SX1; val z0 = KLayout.SZ0; val z1 = KLayout.SZ1; val d = KLayout.FASCIA_D
    val y0 = KLayout.FASCIA_Y0; val y1 = KLayout.FASCIA_Y1
    val base = t("signBase")
    g.boxSpan(base, x0 - .02f, x1 + d, y0, y1, z1, z1 + d)
    g.boxSpan(base, x1, x1 + d, y0, y1, z0 + .4f, z1 + d - .01f)
    listOf(Triple("brand0", y1 - .07f, y1 - .01f), Triple("brand2", y0 + .1f, y0 + .15f), Triple("brand0", y0 + .03f, y0 + .08f)).forEach { (role, a, b) ->
        g.boxSpan(t(role), x0 - .01f, x1 + d + .01f, a, b, z1 + d - .02f, z1 + d + .008f)
        g.boxSpan(t(role), x1 + d - .02f, x1 + d + .008f, a, b, z0 + .41f, z1 + d)
    }
    val textH = (y1 - .08f) - (y0 + .16f)
    val textY = (y1 - .08f + y0 + .16f) / 2
    return KPlace((x0 + x1) / 2, textY, z1 + d + .006f, 0f, x1 - x0 - .2f, textH) to
        KPlace(x1 + d + .006f, textY, (z0 + .4f + z1) / 2, PIF / 2, z1 - z0 - .6f, textH)
}

private class Tower(val faces: List<KPlace>, val center: FloatArray, val shape: List<FloatArray>, val top: Float)

private fun KBuild.boardTower(): Tower {
    val steel = t("darkMetal"); val trim = t("trim")
    val W = KLayout.BOARD_W; val H = KLayout.BOARD_H; val y0 = KLayout.BOARD_Y0
    val inr = W / (2 * sqrt(3f)); val cir = W / sqrt(3f)
    val cx = KLayout.BOARD_CX; val cz = KLayout.BOARD_CZ
    val faces = ArrayList<KPlace>()
    val verts = ArrayList<FloatArray>()
    for (k in 0 until 3) {
        val a = KLayout.BOARD_AZ + k * 2 * PIF / 3
        val nx = sin(a); val nz = cos(a)
        faces += KPlace(cx + nx * (inr + .012f), y0 + H / 2, cz + nz * (inr + .012f), a, W - .14f, H - .12f)
        val va = a + PIF / 3
        verts += v3(cx + sin(va) * cir, 0f, cz + cos(va) * cir)
        g.group(cx + nx * (inr - .07f), y0 + H / 2, cz + nz * (inr - .07f), ry = a) { g.box(steel, W + .06f, H + .16f, .14f) }
        for (y in listOf(y0 + H + .1f, y0 - .1f)) g.group(cx + nx * (inr - .04f), y, cz + nz * (inr - .04f), ry = a) { g.box(trim, W + .14f, .09f, .2f) }
        g.group(cx + nx * (inr + .075f), y0 + H + .1f, cz + nz * (inr + .075f), ry = a) { g.box(glow("neonRim"), W + .1f, .04f, .04f) }
    }
    val shape = verts.map { floatArrayOf((it[0] - cx) * 1.01f, -(it[2] - cz) * 1.01f) }
    g.group(cx, y0 + H + .08f, cz, rx = -PIF / 2) { g.prism(t("metal"), shape, .06f) }
    verts.forEach { vtx ->
        var ix = cx - vtx[0]; var iz = cz - vtx[2]
        val l = sqrt(ix * ix + iz * iz); ix /= l; iz /= l
        val fx = vtx[0] + ix * .18f; val fz = vtx[2] + iz * .18f
        g.cylinderAt(steel, .06f, y0 + H + .1f - KLayout.ROOF_TOP, fx, KLayout.ROOF_TOP, fz, segments = 8)
        val bx = fx + ix * .9f; val bz = fz + iz * .9f
        g.tube(steel, bx, KLayout.ROOF_TOP, bz, fx, y0 - .1f, fz, .03f)
        g.boxSpan(trim, bx - .14f, bx + .14f, KLayout.ROOF_TOP, KLayout.ROOF_TOP + .06f, bz - .14f, bz + .14f)
    }
    return Tower(faces, v3(cx, 0f, cz), shape, y0 + H + .08f + .06f + .015f)
}

// —— 店内 ————————————————————————————————————————————————————————————————

private val SHELF_ROWS = floatArrayOf(-1.75f, -3.15f)
private const val SHELF_XA = -4.5f
private const val SHELF_XB = -1.4f
private const val SHELF_DEPTH = .86f
private const val SHELF_HEIGHT = 1.45f
private val SHELF_LEVELS = floatArrayOf(.12f, .45f, .78f, 1.1f)

private class ProductSlot(val x: Float, val y: Float, val z: Float, val w: Float, val h: Float, val d: Float, val color: Int, val shade: Float)

private fun KBuild.interior(seed: Int) {
    val random = FxRng(seed)
    fun rnd() = random.next().toFloat()
    val y = KLayout.FLOOR
    val shelf = t("shelf"); val dark = t("darkMetal")
    val shelfSlots = ArrayList<ProductSlot>()
    for (z in SHELF_ROWS) {
        val half = SHELF_DEPTH / 2
        g.boxSpan(dark, SHELF_XA, SHELF_XB, y, y + .1f, z - half, z + half)
        g.boxSpan(shelf, SHELF_XA, SHELF_XB, y + .1f, y + SHELF_HEIGHT, z - .03f, z + .03f)
        g.boxSpan(shelf, SHELF_XA - .04f, SHELF_XA, y, y + SHELF_HEIGHT + .05f, z - half, z + half)
        g.boxSpan(shelf, SHELF_XB, SHELF_XB + .04f, y, y + SHELF_HEIGHT + .05f, z - half, z + half)
        g.boxSpan(t("brand0"), SHELF_XB + .04f, SHELF_XB + .06f, y + SHELF_HEIGHT - .3f, y + SHELF_HEIGHT, z - half + .05f, z + half - .05f)
        for (i in 1 until SHELF_LEVELS.size) { val lv = SHELF_LEVELS[i]; g.boxSpan(shelf, SHELF_XA, SHELF_XB, y + lv - .025f, y + lv, z - half, z + half) }
        for (side in intArrayOf(-1, 1)) for (lv in SHELF_LEVELS) {
            var x = SHELF_XA + .06f
            while (x < SHELF_XB - .12f) {
                val w = .1f + rnd() * .14f; val hh = .12f + rnd() * .16f; val d = .18f + rnd() * .14f
                if (rnd() > .08f) shelfSlots += ProductSlot(x + w / 2, y + lv, z + side * (SHELF_DEPTH / 2 - d / 2 - .04f), w, hh, d, (rnd() * 8).toInt(), .82f + rnd() * .3f)
                x += w + .015f + rnd() * .03f
            }
        }
    }
    // 冰柜。
    val fx0 = -4.92f; val fx1 = -1.32f; val fz0 = -5.2f; val fz1 = -4.58f; val fh = 2.05f
    val body = t("fridgeBody"); val frame = t("frame")
    g.boxSpan(body, fx0, fx1, y, y + fh, fz0, fz0 + .06f)
    g.boxSpan(body, fx0, fx0 + .06f, y, y + fh, fz0, fz1)
    g.boxSpan(body, fx1 - .06f, fx1, y, y + fh, fz0, fz1)
    g.boxSpan(body, fx0, fx1, y + fh - .22f, y + fh, fz0, fz1)
    g.boxSpan(body, fx0, fx1, y, y + .16f, fz0, fz1)
    g.group((fx0 + fx1) / 2, y + .16f + (fh - .38f) / 2, fz0 + .065f) { g.plane(glow("fridgeGlow"), fx1 - fx0 - .14f, fh - .42f) }
    for (lv in 1..4) { val ly = y + .16f + lv * .33f; g.boxSpan(t("metal"), fx0 + .06f, fx1 - .06f, ly - .012f, ly, fz0 + .06f, fz1 - .05f) }
    val dw = (fx1 - fx0) / 5
    for (i in 0..5) {
        val x = fx0 + dw * i
        g.boxSpan(frame, x - .025f, x + .025f, y + .16f, y + fh - .22f, fz1 - .03f, fz1 + .01f)
        if (i < 5) g.boxSpan(frame, x + dw - .1f, x + dw - .08f, y + .8f, y + 1.3f, fz1 + .01f, fz1 + .04f)
    }
    g.group((fx0 + fx1) / 2, y + .16f + (fh - .38f) / 2, fz1 - .005f) { g.plane(glass, fx1 - fx0 - .08f, fh - .4f) }
    val bottles = ArrayList<ProductSlot>()
    for (lv in 0 until 5) {
        val ly = y + .16f + lv * .33f
        var x = fx0 + .1f
        while (x < fx1 - .14f) {
            val tall = .18f + rnd() * .07f
            bottles += ProductSlot(x + .04f, ly, fz0 + .32f, .075f, tall, .075f, (rnd() * 8).toInt(), .85f + rnd() * .3f)
            x += .11f + rnd() * .02f
        }
    }
    // 收银台。
    val xa = -.38f; val xb = .18f; val za = -2.55f; val zb = -1.05f
    g.boxSpan(t("counter"), xa, xb, y, y + .95f, za, zb)
    g.boxSpan(t("brand2"), xa - .01f, xa + .01f, y + .62f, y + .72f, za + .05f, zb - .05f)
    g.boxSpan(t("trim"), xa - .04f, xb + .02f, y + .95f, y + .99f, za - .02f, zb + .02f)
    g.boxSpan(dark, xa + .12f, xa + .42f, y + .99f, y + 1.13f, zb - .42f, zb - .12f)
    g.boxSpan(dark, xa + .4f, xa + .43f, y + 1.1f, y + 1.34f, zb - .38f, zb - .16f)
    g.boxSpan(dark, xa + .08f, xa + .38f, y + .99f, y + 1.36f, za + .12f, za + .42f)
    g.group(xa + .395f, y + 1.22f, zb - .27f, ry = -PIF / 2) { g.plane(glow("screen"), .2f, .14f) }
    g.boxSpan(glow("snackCase"), xa + .06f, xa + .5f, y + .99f, y + 1.3f, za + .58f, za + 1.02f)
    g.boxSpan(dark, xa + .04f, xa + .52f, y + 1.3f, y + 1.34f, za + .56f, za + 1.04f)
    // 杂志架、复印机、ATM、员工门。
    g.boxSpan(shelf, -4.45f, -1.65f, y, y + .9f, .02f, .28f)
    g.boxSpan(t("acUnit"), -5.18f, -4.62f, y, y + 1.12f, -.72f, -.08f)
    g.boxSpan(dark, -5.2f, -4.72f, y, y + 1.5f, -1.72f, -1.02f)
    g.boxSpan(frame, -.92f, -.08f, y, y + 2.05f, KLayout.SZ0 + KLayout.WALL, KLayout.SZ0 + KLayout.WALL + .04f)
    g.group(-4.715f, y + 1.12f, -1.37f, ry = PIF / 2) { g.plane(glow("screen"), .3f, .22f) }
    val magazines = ArrayList<ProductSlot>()
    var mx = -4.38f
    while (mx < -1.75f) {
        magazines += ProductSlot(mx, y + .9f, .15f, .17f, .24f, .02f, (rnd() * 8).toInt(), .9f + rnd() * .2f)
        mx += .2f + rnd() * .04f
    }
    // 天花灯。
    for (z in floatArrayOf(-.7f, -2.45f, -4f)) for (x in floatArrayOf(-3.9f, -2.2f, -.5f)) g.box(glow("ceilingLight"), 1.25f, .05f, .22f, x, KLayout.WALL_H - .06f, z)
    // 商品：单位盒 / 圆柱按槽位缩放，颜色走商品色槽，明暗走 shade。
    fun products(list: List<ProductSlot>, bottle: Boolean, tilt: Float = 0f) {
        for (p in list) {
            g.shade = p.shade
            g.group(p.x, p.y + p.h / 2, p.z, rx = tilt) {
                g.group(sx = p.w, sy = p.h, sz = p.d) {
                    if (bottle) g.cylinder(t("product${p.color}"), .5f, .5f, 1f, 8) else g.box(t("product${p.color}"), 1f, 1f, 1f)
                }
            }
        }
        g.shade = 1f
    }
    products(shelfSlots, false)
    products(bottles, true)
    products(magazines, false, -.25f)
}

// —— 道具 ————————————————————————————————————————————————————————————————

private fun KBuild.vending(z: Float) {
    val w = KLayout.VEND_W; val d = KLayout.VEND_D; val h = KLayout.VEND_H
    g.group(KLayout.VEND_X + d / 2 + .02f, KLayout.LOT, z, ry = PIF / 2) {
        g.boxAt(t("vendingBody"), w, h, d, 0f, 0f, 0f)
        g.boxAt(t("darkMetal"), w + .04f, .08f, d + .04f, 0f, 0f, 0f)
        g.boxAt(t("vendingAccent"), w - .08f, .06f, .02f, 0f, h - .12f, d / 2)
        g.boxAt(t("darkMetal"), w - .3f, .2f, .04f, -.08f, .16f, d / 2 - .01f)
        g.boxAt(t("metal"), .18f, .42f, .03f, w / 2 - .17f, .62f, d / 2)
        val wh = .86f
        g.group(0f, h - .2f - wh / 2, d / 2 - .05f) { g.plane(glow("vendingGlow"), w - .12f, wh) }
        for (i in 0 until 16) {
            val row = i / 8
            g.box(glow("redLamp"), .05f, .022f, .02f, -w / 2 + .1f + (i % 8) * ((w - .2f) / 7), h - .2f - (if (row == 0) .42f else wh + .05f), d / 2 - .02f)
        }
        g.shade = 1.1f
        for (row in 0 until 2) for (col in 0 until 8) {
            val cx = -w / 2 + .1f + col * ((w - .2f) / 7)
            val cy = h - .2f - wh + .08f + row * .44f
            g.group(cx, cy + .07f, d / 2 - .12f, sx = .07f, sy = .14f, sz = .07f) { g.cylinder(t("product${(col + row * 3) % 8}"), .5f, .5f, 1f, 8) }
        }
        g.shade = 1f
    }
}

private fun KBuild.bicycle() {
    val frame = t("bike"); val metal = t("metal"); val rubber = t("rubber")
    val wr = .33f
    for (x in floatArrayOf(-.55f, .58f)) {
        g.group(x, wr + .03f, 0f) {
            g.torus(rubber, wr, .028f, 6, 28)
            g.torus(metal, wr - .03f, .01f, 4, 24)
            g.group(rx = PIF / 2) { g.cylinder(metal, .03f, .03f, .09f, 8) }
            for (i in 0 until 6) {
                val a = i * PIF / 6; val r = wr - .03f
                g.tube(metal, cos(a) * r, sin(a) * r, 0f, -cos(a) * r, -sin(a) * r, 0f, .004f, 3)
            }
        }
    }
    val rearX = -.55f; val frontX = .58f; val axleY = wr + .03f
    val bb = v3(-.05f, .3f, 0f); val seat = v3(-.25f, .86f, 0f); val headTop = v3(.42f, .95f, 0f); val headLow = v3(.48f, .66f, 0f)
    fun tb(slot: Int, a: FloatArray, b: FloatArray, r: Float) = g.tube(slot, a[0], a[1], a[2], b[0], b[1], b[2], r)
    tb(frame, bb, seat, .022f)
    tb(frame, bb, headLow, .026f)
    tb(frame, headLow, headTop, .024f)
    tb(frame, bb, v3(rearX, axleY, .05f), .014f)
    tb(frame, v3(-.22f, .78f, 0f), v3(rearX, axleY, .05f), .014f)
    tb(metal, headLow, v3(frontX, axleY, 0f), .016f)
    g.boxAt(rubber, .24f, .06f, .13f, seat[0] - .02f, seat[1], 0f)
    tb(metal, v3(headTop[0] - .12f, headTop[1] + .08f, -.26f), v3(headTop[0] - .12f, headTop[1] + .08f, .26f), .014f)
    tb(metal, headTop, v3(headTop[0] - .1f, headTop[1] + .08f, 0f), .016f)
    g.boxAt(frame, .42f, .09f, .025f, -.28f, .28f, .07f)
    g.boxAt(metal, .38f, .02f, .2f, rearX - .02f, axleY + .36f, 0f)
    g.boxAt(metal, .32f, .22f, .3f, frontX + .04f, .82f, 0f)
    tb(metal, v3(rearX + .1f, axleY - .05f, .04f), v3(rearX + .25f, .01f, .14f), .01f)
}

/** 空调外机：返回风扇的基准矩阵。 */
private fun KBuild.acUnit(x: Float, y: Float, z: Float, rotY: Float): FloatArray {
    var base = FloatArray(16)
    g.group(x, y, z, ry = rotY) {
        g.boxAt(t("acUnit"), .82f, .62f, .3f, 0f, .04f, 0f)
        g.boxAt(t("darkMetal"), .86f, .04f, .34f, 0f, 0f, 0f)
        g.group(-.12f, .36f, .15f, rx = PIF / 2) { g.cylinder(t("darkMetal"), .22f, .22f, .02f, 20) }
        g.boxAt(t("darkMetal"), .04f, .3f, .04f, .32f, .1f, -.14f)
        g.group(-.12f, .36f, .165f) { base = g.current() }
    }
    return base
}

private fun buildFan(slots: MachiSlots): MachiGeo {
    val g = MachiGeo(slots)
    for (i in 0 until 3) {
        val a = i * 2 * PIF / 3
        g.group(cos(a) * .09f, sin(a) * .09f, 0f, rz = a) { g.box(slots.toon("metal"), .18f, .07f, .01f) }
    }
    return g
}

private fun KBuild.streetLamp(): FloatArray {
    val x = 5.74f; val z = -1.2f; val h = 5.2f; val arm = 1.3f; val lot = KLayout.LOT
    val metal = t("metal")
    g.group(x, 0f, z) {
        g.cylinderAt(metal, .085f, h, 0f, lot, 0f, radiusTop = .055f, segments = 10)
        g.cylinderAt(t("darkMetal"), .12f, .3f, 0f, lot, 0f, segments = 10)
        g.tube(metal, 0f, lot + h - .15f, 0f, -arm * .55f, lot + h + .12f, 0f, .04f)
        g.tube(metal, -arm * .55f, lot + h + .12f, 0f, -arm, lot + h + .08f, 0f, .04f)
        g.boxAt(t("darkMetal"), .56f, .1f, .24f, -arm - .12f, lot + h, 0f)
        g.group(-arm - .12f, lot + h - .003f, 0f, rx = PIF / 2) { g.plane(glow("lampHead"), .46f, .16f) }
    }
    return v3(x - arm - .12f, lot + h - .02f, z)
}

private fun KBuild.utilityPole() {
    val x = -5.3f; val z = 1.96f; val height = 7.6f; val lot = KLayout.LOT
    val top = lot + height
    g.cylinderAt(t("pole"), .15f, height, x, lot, z, radiusTop = .11f, segments = 14)
    g.cylinderAt(t("caution"), .165f, 1.6f, x, lot, z, segments = 14)
    g.cylinderAt(t("acUnit"), .2f, .62f, x + .32f, top - 2.2f, z, segments = 12)
    g.tube(t("darkMetal"), x, top - 1.9f, z, x + .32f, top - 1.9f, z, .03f)
    val insulators = ArrayList<FloatArray>()
    listOf(top - .7f, top - .25f).forEachIndexed { level, yy ->
        val span = if (level == 0) .9f else 1.2f
        g.boxSpan(t("darkMetal"), x - span / 2, x + span / 2, yy - .05f, yy + .05f, z - .06f, z + .06f)
        for (off in floatArrayOf(-span / 2 + .08f, 0f, span / 2 - .08f)) {
            if (off == 0f && level == 1) continue
            insulators += v3(x + off, yy + .05f, z)
        }
    }
    val wire = t("wire")
    insulators.forEachIndexed { i, p ->
        g.cylinderAt(t("white"), .04f, .1f, p[0], p[1], p[2], radiusTop = .025f, segments = 8)
        val end = v3(p[0], p[1] + .09f, p[2])
        g.sagWire(wire, end, v3(end[0] + (i - 2) * .03f, end[1] - .3f, -KLayout.HALF), .55f + i * .04f)
        g.sagWire(wire, end, v3(end[0] + (i - 2) * .03f, end[1] - .2f, KLayout.HALF), .35f + i * .03f)
    }
    g.sagWire(wire, v3(x + .1f, top - 2.6f, z), v3(KLayout.SX0 + .1f, KLayout.PARAPET_TOP - .1f, KLayout.SZ1 - .1f), .35f, .01f)
    g.boxAt(t("brand2"), .03f, .42f, .14f, x + .15f, lot + 1.9f, z)
}

private fun KBuild.pylon(): List<KPlace> {
    val x = 1.62f; val z = -5.4f; val height = 4.6f; val lot = KLayout.LOT
    val bw = 1.35f; val bh = 1.25f; val bd = .32f
    val rot = 45f * DEGF
    g.group(x, 0f, z, ry = rot) {
        g.boxAt(t("darkMetal"), .12f, height - bh, .12f, -.42f, lot, 0f)
        g.boxAt(t("darkMetal"), .12f, height - bh, .12f, .42f, lot, 0f)
        g.boxAt(t("signBase"), bw, bh, bd, 0f, lot + height - bh, 0f)
        g.boxAt(t("brand0"), bw + .04f, .1f, bd + .04f, 0f, lot + height - .04f, 0f)
        g.boxAt(t("brand2"), bw + .02f, .07f, bd + .02f, 0f, lot + height - bh, 0f)
        g.boxAt(t("concrete"), 1f, .18f, .4f, 0f, lot, 0f)
    }
    val cy = lot + height - bh / 2 - .02f
    val nx = sin(rot); val nz = cos(rot)
    return listOf(0f, PIF).map { turn ->
        val s = if (turn == 0f) 1f else -1f
        KPlace(x + nx * s * (bd / 2 + .006f), cy, z + nz * s * (bd / 2 + .006f), rot + turn, bw - .12f, bh - .22f)
    }
}

private fun KBuild.curveMirror() {
    val x = -1.2f; val z = 5.74f; val h = 2.7f; val lot = KLayout.LOT
    val pole = t("mirrorPole")
    g.group(x, 0f, z) {
        g.cylinderAt(pole, .035f, h, 0f, lot, 0f, segments = 8)
        g.tube(pole, 0f, lot + h - .1f, 0f, .2f, lot + h - .1f, -.14f, .025f)
        g.group(.26f, lot + h - .1f, -.18f, ry = 125f * DEGF) {
            g.rotate(-12f * DEGF, 1f, 0f, 0f)
            g.torus(pole, .3f, .035f, 6, 24)
            g.disc(t("metal"), .29f, 24)
        }
    }
}

private fun KBuild.stopSign() {
    val x = 1.95f; val z = 5.74f; val h = 2.4f; val lot = KLayout.LOT
    val r = .36f
    val pts = (0 until 3).map { val a = -PIF / 2 + it * 2 * PIF / 3; floatArrayOf(cos(a) * r, sin(a) * r) }
    g.group(x, 0f, z, ry = 60f * DEGF) {
        g.cylinderAt(t("metal"), .03f, h, 0f, lot, 0f, segments = 8)
        g.group(0f, lot + h - .15f, .03f) { g.prism(t("white"), pts.map { floatArrayOf(it[0] * 1.1f, it[1] * 1.1f) }, .02f) }
        g.group(0f, lot + h - .15f - .012f, .08f, sx = .86f) { g.polygon(t("stopRed"), pts) }
    }
}

private fun KBuild.trash() {
    val lids = listOf("brand0", "brand2", "trim")
    g.group(-3.55f, 0f, .68f) {
        lids.forEachIndexed { i, lid ->
            g.boxAt(t("acUnit"), .34f, .82f, .36f, (i - 1) * .37f, KLayout.LOT, 0f)
            g.boxAt(t(lid), .36f, .08f, .38f, (i - 1) * .37f, KLayout.LOT + .82f, 0f)
        }
    }
}

private fun KBuild.umbrellas(v: KonbiniVariation) {
    val x = -1.62f; val z = .68f; val lot = KLayout.LOT
    val umbrella = t("umbrella")
    g.group(x, 0f, z) {
        g.boxAt(t("metal"), .36f, .5f, .22f, 0f, lot, 0f)
        if (v.umbrellaInStand) floatArrayOf(-.09f, .04f, .11f).forEachIndexed { i, off ->
            g.group(off, lot + .4f, (i - 1) * .04f, rx = PIF, rz = (i - 1) * .12f) { g.cylinder(if (i == 1) t("trim") else umbrella, 0f, .05f, .72f, 8) }
        }
    }
    if (v.openUmbrella) g.group(x - .75f, lot + .32f, z + .55f, rx = .9f, ry = .6f, rz = .4f) {
        g.cylinder(umbrella, 0f, .48f, .28f, 8, open = true)
        g.tube(t("darkMetal"), 0f, .14f, 0f, 0f, -.45f, 0f, .01f)
    }
}

private fun KBuild.aFrame(): KPlace {
    val x = .95f; val z = 1.15f; val lean = 12f * DEGF; val bw = .56f; val bh = .82f; val rot = 30f * DEGF; val lot = KLayout.LOT
    g.group(x, 0f, z, ry = rot) {
        for (side in intArrayOf(1, -1)) {
            g.group(0f, lot + cos(lean) * bh / 2, side * sin(lean) * bh / 2, rx = side * -lean) { g.box(t("darkMetal"), bw, bh, .03f) }
        }
    }
    val nx = sin(rot); val nz = cos(rot); val off = sin(lean) * bh / 2 + .02f
    return KPlace(x + nx * off, lot + cos(lean) * bh / 2, z + nz * off, rot, bw - .06f, bh - .08f, -lean)
}

private fun KBuild.songProps(v: KonbiniVariation) {
    val slots = listOf(floatArrayOf(-4.5f, 1.32f), floatArrayOf(-2.85f, 1.36f))
    val first = slots[v.bikeSlot]
    g.group(first[0], KLayout.LOT, first[1], rx = -4f * DEGF, ry = PIF + v.bikeYaw) { bicycle() }
    if (v.secondBike) {
        val other = slots[1 - v.bikeSlot]
        g.group(other[0], KLayout.LOT, other[1] + .05f, rx = -4f * DEGF, ry = PIF - v.bikeYaw * .7f) { bicycle() }
    }
    umbrellas(v)
}

// —— 组装 ————————————————————————————————————————————————————————————————

internal fun buildKonbini(slots: MachiSlots, v: KonbiniVariation, seed: String, g: MachiGeo): KonbiniBuilt {
    val b = KBuild(g, slots)
    // 先登记自发光件的槽，顺序稳定。
    KONBINI_GLOWS.keys.forEach { b.glow(it) }
    b.base()
    b.shell()
    b.glazing()
    b.doorFrame()
    b.roof()
    val (fasciaFront, fasciaRight) = b.fascia()
    val tower = b.boardTower()
    b.interior(v.shelfSeed)
    KLayout.VEND_Z.forEach { b.vending(it) }
    val fanBases = ArrayList<FloatArray>()
    listOf(floatArrayOf(-.1f, -4.75f), floatArrayOf(-4.85f, -.35f)).forEachIndexed { i, at ->
        fanBases += b.acUnit(at[0], KLayout.ROOF_TOP, at[1], if (i == 0) 0f else PIF / 2)
    }
    floatArrayOf(-2f, -3.1f).forEach { fanBases += b.acUnit(-5.7f, KLayout.LOT, it, -PIF / 2) }
    val head = b.streetLamp()
    b.utilityPole()
    val pylonFaces = b.pylon()
    b.curveMirror()
    b.stopSign()
    b.trash()
    val aFrame = b.aFrame()
    b.songProps(v)

    val z1 = KLayout.SZ1; val x1 = KLayout.SX1
    val mid = (KLayout.DOOR_X0 + KLayout.DOOR_X1) / 2
    val w = KLayout.DOOR_PANEL_W
    val vendMidZ = (KLayout.VEND_Z[0] + KLayout.VEND_Z[1]) / 2
    val fpe = KLayout.FRONT_PILLAR_END
    // 构图点：底座顶面四角与两侧厚度、广告塔顶、立柱灯箱顶、店的后角。
    val framing = ArrayList<FloatArray>()
    val h = KLayout.HALF
    for (x in floatArrayOf(-h, h)) for (z in floatArrayOf(-h, h)) {
        framing += v3(x, 0f, z)
        if (x != z || x < 0) framing += v3(x, -KLayout.DEPTH, z)
    }
    val boardTop = KLayout.BOARD_Y0 + KLayout.BOARD_H + .6f
    val rr = KLayout.BOARD_W / sqrt(3f)
    for (k in 0 until 3) {
        val a = KLayout.BOARD_AZ + PIF / 3 + k * 2 * PIF / 3
        framing += v3(KLayout.BOARD_CX + sin(a) * rr, boardTop, KLayout.BOARD_CZ + cos(a) * rr)
    }
    framing += v3(1.62f, 4.6f + .3f, -5.4f)
    framing += v3(KLayout.SX0, KLayout.PARAPET_TOP, KLayout.SZ0)
    // 滴水：店招下沿与落水管口（上游用 Math.random，这里按 seed）。
    val rng = FxRng(fxHash("machi-drips:$seed"))
    fun r() = rng.next().toFloat()
    val drips = ArrayList<KDrip>()
    val frontZ = z1 + KLayout.FASCIA_D + .07f
    val rightX = x1 + KLayout.FASCIA_D + .07f
    var dx = KLayout.SX0 + .3f
    while (dx < x1) { drips += KDrip(dx + (r() - .5f) * .12f, frontZ, KLayout.FASCIA_Y0 - .02f, KLayout.LOT, 1.1f + r() * 1.8f, r()); dx += .42f }
    var dz = z1
    while (dz > KLayout.SZ0 + .5f) { drips += KDrip(rightX, dz + (r() - .5f) * .12f, KLayout.FASCIA_Y0 - .02f, KLayout.LOT, 1.1f + r() * 1.8f, r()); dz -= .45f }
    for (i in 0 until 4) drips += KDrip(KLayout.SX0 - .12f + (r() - .5f) * .04f, z1 + .06f, KLayout.LOT + .08f, KLayout.LOT, .32f + r() * .12f, i / 4f)
    val inr = KLayout.BOARD_W / (2 * sqrt(3f)) + .8f
    val glints = listOf(
        floatArrayOf(head[0] - .2f, 2.4f, head[2], 1.7f),
        floatArrayOf((fpe + x1) / 2, 1.5f, z1 + .9f, 2f),
        floatArrayOf(KLayout.BOARD_CX + sin(KLayout.BOARD_AZ) * inr, KLayout.BOARD_Y0 + KLayout.BOARD_H * .55f, KLayout.BOARD_CZ + cos(KLayout.BOARD_AZ) * inr, 2.1f),
    )
    val lot = KLayout.LOT
    val pools = listOf(
        KPool("spillLight", .5f, x1 - fpe + .6f, 2f, (fpe + x1) / 2, z1 + 1f, false, lot + .006f, false),
        KPool("spillLight", .42f, 2.2f, 1.7f, mid, z1 + .95f, true, lot + .007f, false),
        KPool("spillLight", .42f, 3.6f, 1.6f, x1 + .85f, (KLayout.RIGHT_GLASS_END + z1) / 2, false, lot + .006f, true),
        KPool("streetLight", .55f, 3.4f, 3.4f, head[0] - .3f, head[2], true, KLayout.ROAD + .016f, false),
        KPool("vendingLight", .32f, 1.4f, 2.4f, KLayout.VEND_X + KLayout.VEND_D + .6f, vendMidZ, true, lot + .006f, false),
    )
    return KonbiniBuilt(
        geo = g,
        door = buildDoorPanel(slots),
        doorClosedX = floatArrayOf(mid - (w / 2 - .02f), mid + (w / 2 - .02f)),
        doorDirection = floatArrayOf(-1f, 1f),
        doorZ = z1 + .035f,
        fan = buildFan(slots),
        fanBases = fanBases,
        boardFaces = tower.faces,
        fasciaFront = fasciaFront,
        fasciaRight = fasciaRight,
        pylonFaces = pylonFaces,
        aFrame = aFrame,
        posters = (0 until 2).map { KPlace(-4.05f + it * .72f, 1.62f, z1 - .075f, 0f, .56f, .8f) },
        neon = KPlace(x1 - .1f, 1.55f, -1.95f, PIF / 2, .86f, .86f),
        lidCenter = tower.center,
        lidShape = tower.shape,
        lidTop = tower.top,
        lampHead = head,
        interiorLights = listOf(KLight(-3.2f, KLayout.WALL_H - .45f, -1.6f, 9f), KLight(-1f, KLayout.WALL_H - .45f, -3.6f, 9f)),
        spillLights = listOf(KLight(-2.8f, 1.9f, z1 + .9f, 6f), KLight(x1 + .9f, 1.9f, -.9f, 6f)),
        vendingLight = KLight(KLayout.VEND_X + KLayout.VEND_D + .5f, 1.3f, vendMidZ, 3.2f),
        pools = pools,
        framing = framing,
        drips = drips,
        glints = glints,
        glowA = floatArrayOf((fpe + x1) / 2 + .6f, 0f, z1 + .9f, 3.4f),
        glowB = floatArrayOf(head[0], 0f, head[2], 2.3f),
    )
}

/** 雨能落到的高度：店顶上是屋顶，店外是路面或场地。 */
internal object KonbiniRoof {
    val x0 = KLayout.SX0 - KLayout.OVERHANG
    val x1 = KLayout.SX1 + KLayout.OVERHANG
    val z0 = KLayout.SZ0 - KLayout.OVERHANG
    val z1 = KLayout.SZ1 + KLayout.OVERHANG
    const val y = KLayout.ROOF_TOP
}
