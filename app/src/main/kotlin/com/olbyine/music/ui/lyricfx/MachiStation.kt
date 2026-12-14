// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的加油站（scenes/station：layout.ts、structures.ts、vehicles.ts、stationLights.ts、stationSigns.ts、stationSignPaint.ts、
// stationSeed.ts、stationScene.ts）：路边一座自助加油站，雨棚下两排加油机，三个停车位上停着出租车 / 轿车，
// 后面一辆广告卡车的车厢侧面是歌词屏，出租车顶灯上是跑马灯；立柱价格牌（数码管：已播 / 总长 / 第几行）、汽车旅馆的霓虹招牌
// （箭头上一圈跑马灯泡，副歌时 NO VACANCY 亮起）、停车场的路灯、门口三面旗。
// 与上游的差别：随机流换成 FxRng（摆法与上游同一首歌不同）；圆角盒按直角盒；招牌图标用自己画的三个。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PIF = PI.toFloat()

private object SL {
    const val ROAD = 0f
    const val APRON = .1f
    const val ROAD_Z0 = 2.35f
    const val ROAD_Z1 = 6f
    const val CURB = .16f
    val LANES = floatArrayOf(3.36f, 4.99f)
    val GAPS = listOf(floatArrayOf(-1.2f, .8f), floatArrayOf(1.8f, 3.6f))
    const val CX0 = 1.4f
    const val CX1 = 5.9f
    const val CZ0 = -5.6f
    const val CZ1 = -1.4f
    const val UNDER = 3.85f
    const val TOP = 4.3f
    val COLUMNS = listOf(floatArrayOf(2.05f, -2.1f), floatArrayOf(5.25f, -2.1f), floatArrayOf(2.05f, -4.9f), floatArrayOf(5.25f, -4.9f))
    const val IX0 = 2.45f
    const val IX1 = 4.85f
    val ISLAND_Z = floatArrayOf(-4.35f, -2.75f)
    const val ISLAND_W = .5f
    const val ISLAND_H = .16f
    val PUMPS = floatArrayOf(3.05f, 4.25f)
    const val AX0 = 1.2f
    const val AX1 = 6f
    const val AZ0 = -6f
    const val AZ1 = .4f
    const val T_REAR = -5.85f
    const val T_FRONT = 1.1f
    const val T_Z0 = -5.7f
    const val T_Z1 = -3.6f
    const val T_DECK = 1f
    const val T_BOX_TOP = 3.4f
    const val T_BOX_FRONT = -.7f
    const val T_CAB_BACK = -.55f
    const val T_CAB_TOP = 2.75f
    const val SCREEN_X = (T_REAR + T_BOX_FRONT) / 2
    const val SCREEN_Y = (T_DECK + .22f + T_BOX_TOP - .16f) / 2
    const val SCREEN_Z = T_Z1 + .03f
    const val SCREEN_W = T_BOX_FRONT - T_REAR - .36f
    const val SCREEN_H = T_BOX_TOP - .16f - (T_DECK + .22f)
    val STALL_X = floatArrayOf(-4.75f, -2.85f, -.95f)
    const val STALL_Z = -.3f
    const val STALL_W = 1.9f
    const val STALL_D = 3.6f
    const val CAR_L = 3.2f
    const val CAR_W = 1.42f
    const val PUMP_CAR_X = 3.65f
    const val PUMP_CAR_Z = -.95f
    const val KEI_X = 3.1f
    const val KEI_Z = 1.1f
    const val PYLON_X = 5.35f
    const val PYLON_Z = 1.75f
    const val PYLON_H = 4.1f
    const val PYLON_W = 1f
    const val MOTEL_X = -5.25f
    const val MOTEL_Z = 1.85f
    const val MOTEL_H = 6.4f
    const val LAMP_X = .9f
    const val LAMP_Z = 1.85f
    const val LAMP_H = 5f
    const val LAMP_ARM = 1.2f
    val VIEW_AZ = 25f * MACHI_DEG
    val VIEW_EL = 30f * MACHI_DEG
    const val VIEW_ZOOM = 1.48f
}

private val STATION_CAR_COLORS = listOf("#e8eaee", "#aeb5bf", "#25292f", "#22385f", "#b8322e", "#2f5a48", "#d8cdb4")
private val TAXI_LIVERIES = listOf("#f1c232" to "#2b2f36", "#2a2d33" to "#e8a23a", "#e9ecef" to "#2f8a4f", "#2f6fb0" to "#f1f1ec")
private val STALL_PATTERNS = listOf(
    listOf("taxi", "sedan", "taxi"), listOf("sedan", "taxi", "taxi"), listOf("taxi", "taxi", "sedan"),
    listOf("taxi", "empty", "taxi"), listOf("sedan", "taxi", "empty"), listOf("empty", "taxi", "sedan"),
)

/** 每首歌的摆法（stationSeed.ts）。 */
private class StationVariation(seed: String) {
    private val r = FxRng(fxHash("station:$seed"))
    private fun pick(a: Float, b: Float) = a + (b - a) * r.next().toFloat()
    private fun index(n: Int) = (r.next() * n).toInt().coerceIn(0, n - 1)
    val stalls = STALL_PATTERNS[index(STALL_PATTERNS.size)]
    val carColors = stalls.map { index(STATION_CAR_COLORS.size) }
    val pumpColor = index(STATION_CAR_COLORS.size)
    val keiColor = index(STATION_CAR_COLORS.size)
    val taxiLivery = index(TAXI_LIVERIES.size)
    val pumpCar = r.next() < .7
    val keiTruck = r.next() < .6
    val hazardStall: Int = run {
        val occupied = stalls.indices.filter { stalls[it] == "sedan" }
        if (occupied.isNotEmpty() && r.next() < .75) occupied[index(occupied.size)] else -1
    }
    val windYaw = pick(-.6f, .6f)
    val windSlant = pick(.06f, .2f)
    val puddleOffset = floatArrayOf(pick(-40f, 40f), pick(-40f, 40f))
    val puddleAmount = pick(.45f, .75f)
}

/** 加油站自己的颜色（stationScene.ts 的 STATION_ART + resolveStationArt）。 */
internal fun stationArt(seed: String, brand: List<Int>): Map<String, Int> {
    val v = StationVariation(seed)
    val livery = TAXI_LIVERIES[v.taxiLivery]
    val c = mapOf(
        "canopyFascia" to "#f3f1eb", "canopyTop" to "#aeb4bc", "canopyUnder" to "#d4d7dd", "canopyColumn" to "#e5e3dd",
        "canopyLight" to "#eef4ff", "pumpBody" to "#ecebe6", "truckBox" to "#e9ecef", "carGlass" to "#1b2230",
        "motelBack" to "#1b333d", "motelPole" to "#bdb6a8", "marker" to "#ffae42",
        "taxiBody" to livery.first, "taxiTrim" to livery.second,
        "car0" to STATION_CAR_COLORS[v.carColors[0]], "car1" to STATION_CAR_COLORS[v.carColors[1]], "car2" to STATION_CAR_COLORS[v.carColors[2]],
        "carPump" to STATION_CAR_COLORS[v.pumpColor],
        "carKei" to STATION_CAR_COLORS[(v.keiColor + machiSeedIndex(seed, "kei", 2)) % STATION_CAR_COLORS.size],
    ).mapValues { MachiColor.hex(it.value) }.toMutableMap()
    c["truckCab"] = machiVivid(brand[2], .5f, .38f, .5f)
    return c
}

private val STATION_GLOWS = mapOf(
    "canopyLight" to ("canopyLight" to 2.4f), "pumpScreen" to ("led" to 1.1f), "marker" to ("marker" to 1.8f),
    "carHead" to ("streetLight" to 2.2f), "carTail" to ("stopRed" to 1.6f), "hazard" to ("marker" to 2.4f),
    "hazardIdle" to ("marker" to .12f), "vacant" to ("stopRed" to 1.8f), "lampHead" to ("streetLight" to 3.2f),
    "motelNeon" to ("neon" to 1.6f),
    "bulb0" to ("streetLight" to 1f), "bulb1" to ("streetLight" to 1f), "bulb2" to ("streetLight" to 1f), "bulb3" to ("streetLight" to 1f),
)

private fun hazardOn(time: Float, seed: String): Boolean {
    val window = 18f
    val index = floor(time / window).toInt()
    val key = "hazard:$seed"
    if (machiHash01(key, index, 0x21) > .5f) return false
    val local = time - index * window - machiHash01(key, index, 0x42) * 10f
    if (local < 0f || local > 6f) return false
    return floor(local * 2.8f).toInt() % 2 == 0
}

private fun formatClock(seconds: Double): String {
    val total = max(0, floor(seconds).toInt())
    val minutes = min(99, total / 60)
    return minutes.toString().padStart(2, ' ') + ":" + (total % 60).toString().padStart(2, '0')
}

internal class StationScene(ctx: MachiSceneCtx) : MachiScene(ctx) {
    override val name = "MACHI"
    private val v = StationVariation(ctx.seed)
    private lateinit var lampHead: FloatArray
    private lateinit var motelGlow: FloatArray
    private val canopySigns = ArrayList<Int>()
    private val pylonSigns = ArrayList<Int>()
    private var pylonTex = 0
    private var motelTall = 0
    private var motelName = 0
    private var vacancy = 0
    private var vacancyTex = 0
    private var vacancyFullTex = 0
    private var pylonKey = ""
    private var pylonRows = listOf("" to "", "" to "", "" to "")
    private var exhaust = FloatArray(3)

    private fun t(key: String) = slots.toon(key)
    private fun glow(role: String): Int { val (key, level) = STATION_GLOWS.getValue(role); return slots.glow(role, key, level) }

    override fun build() {
        STATION_GLOWS.keys.forEach { glow(it) }
        viewAz = SL.VIEW_AZ; viewEl = SL.VIEW_EL; viewZoom = SL.VIEW_ZOOM
        focus[0] = SL.SCREEN_X; focus[1] = SL.SCREEN_Y; focus[2] = SL.SCREEN_Z
        reflectionY = .04f
        groundY = SL.APRON * .5f
        windYaw = v.windYaw; windSlant = v.windSlant
        puddleOffset[0] = v.puddleOffset[0]; puddleOffset[1] = v.puddleOffset[1]; puddleAmount = v.puddleAmount
        ground()
        canopy()
        islands()
        pylon()
        motel()
        lotLamp()
        truck()
        cars()
        props()
        // 雨雪、构图、旗、光柱、白气
        roofs += floatArrayOf(SL.CX0 - .05f, SL.CZ0 - .05f, SL.CX1 + .05f, SL.CZ1 + .05f, SL.TOP)
        roofs += floatArrayOf(SL.T_REAR, SL.T_Z0, SL.T_BOX_FRONT, SL.T_Z1, SL.T_BOX_TOP)
        roofs += floatArrayOf(SL.T_CAB_BACK, SL.T_Z0, SL.T_FRONT, SL.T_Z1, SL.T_CAB_TOP)
        val rng = FxRng(fxHash("station-drips:${ctx.seed}"))
        fun r() = rng.next().toFloat()
        val dl = ArrayList<KDrip>()
        var x = SL.CX0 + .2f
        while (x < SL.CX1) { dl += KDrip(x + (r() - .5f) * .1f, SL.CZ1 + .06f, SL.UNDER - .02f, SL.APRON, 1f + r() * 1.6f, r()); x += .45f }
        var z = SL.CZ1
        while (z > SL.CZ0 + .3f) { dl += KDrip(SL.CX1 + .06f, z + (r() - .5f) * .1f, SL.UNDER - .02f, SL.APRON, 1f + r() * 1.6f, r()); z -= .5f }
        drips = dl
        glints = listOf(
            floatArrayOf(lampHead[0] - .3f, 2.4f, lampHead[2] - .5f, 1.7f),
            floatArrayOf((SL.CX0 + SL.CX1) / 2, 2f, SL.CZ1 + .6f, 2.2f),
            floatArrayOf(motelGlow[0], motelGlow[1], motelGlow[2], 1.6f),
        )
        val fr = ArrayList<FloatArray>()
        machiBaseFraming(fr, { px, pz -> pz < 0 || px < 0 })
        fr += floatArrayOf(SL.CX0, SL.TOP, SL.CZ0); fr += floatArrayOf(SL.CX1, SL.TOP, SL.CZ0); fr += floatArrayOf(SL.CX1, SL.TOP, SL.CZ1)
        fr += floatArrayOf(SL.MOTEL_X, SL.MOTEL_H + .2f, SL.MOTEL_Z)
        fr += floatArrayOf(-5.9f, 3.5f, -5.7f); fr += floatArrayOf(1.1f, 3.5f, -5.7f)
        framing = fr
        glowA((SL.CX0 + SL.CX1) / 2, (SL.CZ0 + SL.CZ1) / 2 + 1f, 3.6f)
        glowB(lampHead[0] - .4f, lampHead[2] - .6f, 2.3f)
        val reach = 8f
        lanes = listOf(MachiLane(-reach, SL.LANES[0], reach, SL.LANES[0]), MachiLane(reach, SL.LANES[1], -reach, SL.LANES[1]))
        roadY = SL.ROAD
        flags = listOf(1.45f, 1.95f, 2.45f).map { MachiFlagSpot(it, SL.APRON, .15f, .4f) }
        val brand = ctx.palette.brand
        flagFaces = listOf(
            MachiFlagFace(brand[0], -1, "セルフ", null),
            MachiFlagFace(brand[2], -1, "洗車", 0),
            MachiFlagFace(brand[1], ctx.palette["signText"], "灯油", null),
        )
        cones = listOf(MachiCone(lampHead, floatArrayOf(lampHead[0] - .4f, SL.ROAD, lampHead[2] - .6f), 1.6f, 1f))
        steam = listOf(
            MachiSteamSource(exhaust[0], exhaust[1], exhaust[2], 5, 3.2f, .55f),
            MachiSteamSource(-2.6f, SL.ROAD + .02f, (SL.LANES[0] + SL.LANES[1]) / 2 + .4f, 6, 4.6f, .9f),
        )
        // 地上的光斑
        pools += KPool("canopyLight", .34f, SL.CX1 - SL.CX0 + 1.2f, SL.CZ1 - SL.CZ0 + 1.4f, (SL.CX0 + SL.CX1) / 2, (SL.CZ0 + SL.CZ1) / 2, true, SL.APRON + .016f, false)
        pools += KPool("streetLight", .5f, 3.4f, 3.4f, lampHead[0] - .4f, lampHead[2] - .6f, true, SL.ROAD + .016f, false)
        pools += KPool("boardLit", .16f, 5.2f, 2.6f, SL.SCREEN_X, SL.SCREEN_Z + 1.5f, true, SL.ROAD + .016f, false)
        boardFaces += KPlace(SL.SCREEN_X, SL.SCREEN_Y, SL.SCREEN_Z, 0f, SL.SCREEN_W, SL.SCREEN_H)
        boardW = SL.SCREEN_W; boardH = SL.SCREEN_H
        paintSigns()
        finishBuild()
    }

    // —— 地面 ——————————————————————————————————————————————————————————————

    private fun ground() {
        val g = geo
        val h = half
        machiPlinth(g, slots)
        g.planeUp(slots.slot("surface:asphalt", "asphalt", 2), h * 2, h * 2, 0f, SL.ROAD + .002f, 0f)
        g.planeUp(slots.slot("surface:concrete", "concrete", 2), SL.AX1 - SL.AX0, SL.AZ1 - SL.AZ0, (SL.AX0 + SL.AX1) / 2, SL.APRON + .002f, (SL.AZ0 + SL.AZ1) / 2)
        g.boxSpan(t("concrete"), SL.AX0 + .002f, SL.AX1 - .002f, SL.ROAD, SL.APRON - .004f, SL.AZ0 + .002f, SL.AZ1 - .002f)
        val curbZ0 = SL.ROAD_Z0 - SL.CURB
        var from = -h
        (SL.GAPS + listOf(floatArrayOf(h, h))).forEach { (g0, g1) ->
            if (g0 - from > .05f) g.boxSpan(t("curb"), from, g0, SL.ROAD, .12f, curbZ0, SL.ROAD_Z0)
            from = g1
        }
        val paint = t("roadPaint")
        val mid = (SL.LANES[0] + SL.LANES[1]) / 2
        var x = -h + .3f
        while (x < h - .6f) { g.planeUp(paint, .8f, .1f, x + .4f, SL.ROAD + .006f, mid); x += 1.4f }
        g.planeUp(paint, h * 2, .08f, 0f, SL.ROAD + .006f, SL.ROAD_Z0 + .22f)
        g.planeUp(paint, h * 2, .08f, 0f, SL.ROAD + .006f, SL.ROAD_Z1 - .2f)
        val edges = listOf(SL.STALL_X[0] - SL.STALL_W / 2) + SL.STALL_X.map { it + SL.STALL_W / 2 }
        edges.forEach { g.planeUp(paint, .09f, SL.STALL_D, it, SL.ROAD + .006f, SL.STALL_Z) }
        g.planeUp(paint, edges.last() - edges.first() + .09f, .09f, (edges.first() + edges.last()) / 2, SL.ROAD + .006f, SL.STALL_Z - SL.STALL_D / 2)
        SL.STALL_X.forEach { g.boxAt(t("curb"), .9f, .1f, .16f, it, SL.ROAD, SL.STALL_Z - SL.STALL_D / 2 + .45f) }
        g.group(-2.6f, SL.ROAD + .01f, mid + .4f) { g.cylinder(t("darkMetal"), .34f, .34f, .02f, 24) }
    }

    // —— 雨棚 ——————————————————————————————————————————————————————————————

    private fun canopy() {
        val g = geo
        g.boxSpan(t("canopyUnder"), SL.CX0, SL.CX1, SL.UNDER, SL.TOP - .06f, SL.CZ0, SL.CZ1)
        g.boxSpan(t("canopyTop"), SL.CX0 - .04f, SL.CX1 + .04f, SL.TOP - .08f, SL.TOP, SL.CZ0 - .04f, SL.CZ1 + .04f)
        fun band(role: String, y0: Float, y1: Float, inset: Float) {
            val m = t(role)
            val o = .02f + inset
            g.boxSpan(m, SL.CX0 - o, SL.CX1 + o, y0, y1, SL.CZ1 - .02f, SL.CZ1 + o)
            g.boxSpan(m, SL.CX0 - o, SL.CX1 + o, y0, y1, SL.CZ0 - o, SL.CZ0 + .02f)
            g.boxSpan(m, SL.CX1 - .02f, SL.CX1 + o, y0, y1, SL.CZ0 - o, SL.CZ1 + o)
            g.boxSpan(m, SL.CX0 - o, SL.CX0 + .02f, y0, y1, SL.CZ0 - o, SL.CZ1 + o)
        }
        band("brand0", SL.UNDER - .02f, SL.UNDER + .14f, .01f)
        band("brand2", SL.UNDER + .16f, SL.UNDER + .21f, .012f)
        SL.COLUMNS.forEach { (x, z) ->
            g.boxAt(t("canopyColumn"), .32f, SL.UNDER - SL.APRON, .32f, x, SL.APRON, z)
            g.boxAt(t("brand0"), .34f, .5f, .34f, x, 1.4f, z)
            g.boxAt(t("caution"), .5f, .42f, .5f, x, SL.APRON, z)
        }
        for (row in 0 until 2) for (col in 0 until 3) {
            val x = SL.CX0 + .85f + col * ((SL.CX1 - SL.CX0 - 1.7f) / 2)
            val z = SL.CZ0 + 1.2f + row * (SL.CZ1 - SL.CZ0 - 2.4f)
            g.group(x, SL.UNDER - .005f, z, rx = PIF / 2) { g.plane(glow("canopyLight"), .9f, .5f) }
        }
        val front = KPlace((SL.CX0 + SL.CX1) / 2, SL.TOP - .2f, SL.CZ1 + .035f, 0f, 2.3f, .34f)
        val right = KPlace(SL.CX1 + .035f, SL.TOP - .2f, (SL.CZ0 + SL.CZ1) / 2, PIF / 2, 2.3f, .34f)
        canopyPlaces += front; canopyPlaces += right
    }

    private val canopyPlaces = ArrayList<KPlace>()
    private val pylonPlaces = ArrayList<KPlace>()
    private lateinit var tallPlace: KPlace
    private lateinit var namePlace: KPlace
    private lateinit var vacancyPlace: KPlace

    private fun islands() {
        val g = geo
        val dark = t("darkMetal")
        SL.ISLAND_Z.forEach { z ->
            g.boxSpan(t("concrete"), SL.IX0, SL.IX1, SL.APRON, SL.APRON + SL.ISLAND_H, z - SL.ISLAND_W / 2, z + SL.ISLAND_W / 2)
            floatArrayOf(SL.IX0 + .12f, SL.IX1 - .12f).forEach { x -> g.cylinderAt(t("caution"), .06f, .75f, x, SL.APRON + SL.ISLAND_H, z, segments = 10) }
            SL.PUMPS.forEach { x ->
                val y0 = SL.APRON + SL.ISLAND_H
                g.boxAt(t("pumpBody"), .55f, 1.45f, .36f, x, y0, z)
                g.boxAt(t("brand0"), .58f, .24f, .39f, x, y0 + 1.45f, z)
                intArrayOf(-1, 1).forEach { side ->
                    g.group(x, y0 + 1.05f, z + side * .185f, ry = if (side < 0) PIF else 0f) { g.plane(glow("pumpScreen"), .34f, .2f) }
                    val hx = x + side * .3f; val hy = y0 + .8f
                    g.boxAt(dark, .08f, .2f, .12f, hx, hy - .1f, z)
                    val tx = x + side * .2f; val ty = y0 + 1.3f
                    val lx = x + side * .42f; val ly = y0 + .35f; val lz = z + .05f
                    g.tube(dark, tx, ty, z, lx, ly, lz, .025f)
                    g.tube(dark, lx, ly, lz, hx, hy, z, .025f)
                }
            }
        }
    }

    private fun pylon() {
        val g = geo
        val rot = SL.VIEW_AZ * .6f
        val boxBottom = .9f
        val boxHeight = SL.PYLON_H - boxBottom
        g.group(SL.PYLON_X, 0f, SL.PYLON_Z, ry = rot) {
            g.boxAt(t("darkMetal"), .1f, boxBottom + .1f, .14f, -SL.PYLON_W * .3f, SL.ROAD, 0f)
            g.boxAt(t("darkMetal"), .1f, boxBottom + .1f, .14f, SL.PYLON_W * .3f, SL.ROAD, 0f)
            g.boxAt(t("canopyFascia"), SL.PYLON_W, boxHeight, .22f, 0f, boxBottom, 0f)
            g.boxAt(t("brand0"), SL.PYLON_W + .04f, .08f, .26f, 0f, SL.PYLON_H - .02f, 0f)
            g.boxAt(t("concrete"), SL.PYLON_W + .2f, .16f, .5f, 0f, SL.ROAD, 0f)
        }
        val fw = SL.PYLON_W - .08f
        val fh = boxHeight - .1f
        val cy = boxBottom + boxHeight / 2
        intArrayOf(1, -1).forEach { side ->
            val lz = side * .115f
            // 本地 (0, cy, lz) 绕 y 转 rot：x = lz·sin，z = lz·cos
            pylonPlaces += KPlace(SL.PYLON_X + lz * sin(rot), cy, SL.PYLON_Z + lz * cos(rot), rot + if (side > 0) 0f else PIF, fw, fh)
        }
    }

    private fun motel() {
        val g = geo
        val rot = SL.VIEW_AZ
        val back = t("motelBack")
        val trim = glow("motelNeon")
        val tallW = .86f; val tallH = 2.5f; val tallY0 = SL.MOTEL_H - 2.55f; val tallX = .38f
        val nameW = 2.1f; val nameH = .62f; val nameY0 = tallY0 - .85f; val nameX = .55f
        val vacW = 1.3f; val vacH = .34f; val vacY0 = nameY0 - .5f; val vacX = .7f
        val ax = tallX + tallW / 2
        val top = tallY0 + tallH * .78f
        val neck = nameY0 + nameH + .28f
        val tip = nameY0 + nameH + .02f
        val outline = listOf(
            floatArrayOf(ax, top), floatArrayOf(ax + .85f, top), floatArrayOf(ax + .85f, neck), floatArrayOf(ax + 1.12f, neck),
            floatArrayOf(ax + .65f, tip), floatArrayOf(ax + .18f, neck), floatArrayOf(ax + .45f, neck), floatArrayOf(ax + .45f, top - .4f),
            floatArrayOf(ax, top - .4f),
        )
        g.group(SL.MOTEL_X, 0f, SL.MOTEL_Z, ry = rot) {
            g.cylinderAt(t("motelPole"), .11f, SL.MOTEL_H, 0f, SL.ROAD, 0f, radiusTop = .09f)
            g.cylinderAt(t("concrete"), .3f, .2f, 0f, SL.ROAD, 0f, segments = 14)
            g.boxAt(back, tallW, tallH, .26f, tallX, tallY0, 0f)
            g.boxAt(trim, tallW + .06f, .04f, .3f, tallX, tallY0 + tallH, 0f)
            g.boxAt(trim, tallW + .06f, .04f, .3f, tallX, tallY0 - .04f, 0f)
            g.boxAt(back, nameW, nameH, .26f, nameX, nameY0, 0f)
            g.boxAt(back, vacW, vacH, .24f, vacX, vacY0, 0f)
            // 箭头：横条 + 竖条 + 箭头三角（凹多边形拆成三块凸的拉伸）
            val arrow = t("brand0")
            g.group(z = -.06f) {
                g.prism(arrow, listOf(floatArrayOf(ax, top - .4f), floatArrayOf(ax + .85f, top - .4f), floatArrayOf(ax + .85f, top), floatArrayOf(ax, top)), .12f)
                g.prism(arrow, listOf(floatArrayOf(ax + .45f, neck), floatArrayOf(ax + .85f, neck), floatArrayOf(ax + .85f, top - .4f), floatArrayOf(ax + .45f, top - .4f)), .12f)
                g.prism(arrow, listOf(floatArrayOf(ax + .18f, neck), floatArrayOf(ax + .65f, tip), floatArrayOf(ax + 1.12f, neck)), .12f)
            }
            // 箭头一圈灯泡：每 0.16 一个，四个一组轮流亮
            var index = 0
            for (i in outline.indices) {
                val a = outline[i]; val b = outline[(i + 1) % outline.size]
                val steps = max(1, (hypot(b[0] - a[0], b[1] - a[1]) / .16f).roundToInt())
                for (s in 0 until steps) {
                    val k = s.toFloat() / steps
                    g.group(a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, .075f) { g.sphere(glow("bulb${index % 4}"), .04f, 8, 6) }
                    index++
                }
            }
        }
        val c = cos(rot); val s = sin(rot)
        fun world(x: Float, y: Float, z: Float) = floatArrayOf(SL.MOTEL_X + x * c + z * s, y, SL.MOTEL_Z - x * s + z * c)
        fun face(x: Float, y: Float, w: Float, h: Float, depth: Float): KPlace { val p = world(x, y, depth); return KPlace(p[0], p[1], p[2], rot, w, h) }
        tallPlace = face(tallX, tallY0 + tallH / 2, tallW - .12f, tallH - .12f, .135f)
        namePlace = face(nameX, nameY0 + nameH / 2, nameW - .1f, nameH - .1f, .135f)
        vacancyPlace = face(vacX, vacY0 + vacH / 2, vacW - .08f, vacH - .06f, .125f)
        motelGlow = world(.8f, tallY0 + .5f, .6f)
    }

    private fun lotLamp() {
        val g = geo
        val metal = t("pole")
        val top = SL.ROAD + SL.LAMP_H
        val x = SL.LAMP_X; val z = SL.LAMP_Z
        g.cylinderAt(metal, .085f, SL.LAMP_H, x, SL.ROAD, z, radiusTop = .06f, segments = 10)
        g.cylinderAt(t("darkMetal"), .13f, .3f, x, SL.ROAD, z, segments = 10)
        g.tube(metal, x, top - .15f, z, x - SL.LAMP_ARM, top + .05f, z - .4f, .04f)
        val hx = x - SL.LAMP_ARM - .1f; val hz = z - .45f
        g.boxAt(t("darkMetal"), .6f, .1f, .3f, hx, top - .04f, hz, .3f)
        g.group(hx, top - .045f, hz, ry = .3f) { g.group(rx = PIF / 2) { g.plane(glow("lampHead"), .5f, .22f) } }
        lampHead = floatArrayOf(hx, top - .06f, hz)
    }

    // —— 车 ————————————————————————————————————————————————————————————————

    private fun wheel(x: Float, z: Float, radius: Float = .27f, width: Float = .2f, alongZ: Boolean = false) {
        if (alongZ) geo.group(x, radius, z, rx = PIF / 2) { geo.cylinder(t("rubber"), radius, radius, width, 14) }
        else geo.group(x, radius, z, rz = PIF / 2) { geo.cylinder(t("rubber"), radius, radius, width, 14) }
    }

    /** 停着的车（vehicles.ts 的 buildParkedCar），本地朝 +z；返回出租车顶灯的本地中心（没有就 null）。 */
    private fun parkedCar(kind: String, bodyKey: String, hazard: Boolean): FloatArray? {
        val g = geo
        val hazardRole = if (hazard) "hazard" else "hazardIdle"
        val kei = kind == "kei"
        val length = if (kei) 3f else SL.CAR_L
        val width = if (kei) 1.36f else SL.CAR_W
        val half = length / 2
        val body = t(bodyKey); val glass = t("carGlass"); val dark = t("darkMetal")
        var andon: FloatArray? = null
        if (kei) {
            g.boxSpan(body, -width / 2, width / 2, .3f, .72f, -half, half)
            g.boxSpan(body, -width / 2 + .02f, width / 2 - .02f, .72f, 1.42f, half - 1.05f, half)
            g.boxSpan(glass, -width / 2 + .06f, width / 2 - .06f, .95f, 1.36f, half - .06f, half + .005f)
            g.boxSpan(glass, -width / 2 - .005f, width / 2 + .005f, .98f, 1.34f, half - .95f, half - .2f)
            val bedBack = -half + .04f; val bedFront = half - 1.12f
            intArrayOf(-1, 1).forEach { side -> g.boxSpan(body, side * width / 2 - .03f, side * width / 2 + .03f, .72f, 1f, bedBack, bedFront) }
            g.boxSpan(body, -width / 2, width / 2, .72f, 1f, bedBack - .03f, bedBack + .03f)
            g.boxSpan(dark, -width / 2 + .06f, width / 2 - .06f, 1.42f, 1.48f, bedFront - .02f, bedFront + .04f)
        } else {
            g.boxSpan(body, -width / 2, width / 2, .25f, .8f, -half, half)
            g.boxSpan(glass, -width / 2 + .07f, width / 2 - .07f, .78f, 1.3f, -half * .62f, half * .42f)
            g.boxSpan(body, -width / 2 + .08f, width / 2 - .08f, 1.27f, 1.35f, -half * .55f, half * .32f)
            g.boxSpan(dark, -width / 2 - .004f, width / 2 + .004f, .52f, .54f, -half + .3f, half - .3f)
            if (kind == "taxi") {
                val ay = 1.35f
                g.boxSpan(dark, -.5f, .5f, ay, ay + .05f, -.2f, .12f)
                g.boxSpan(t("taxiTrim"), -.6f, .6f, ay + .05f, ay + .43f, -.18f, .1f)
                andon = floatArrayOf(0f, ay + .24f, .106f)
                g.group(width / 2 - .42f, .9f, half * .42f + .004f) { g.plane(glow("vacant"), .34f, .11f) }
                intArrayOf(-1, 1).forEach { side ->
                    val sx = side * (width / 2 + .004f)
                    g.boxSpan(t("taxiTrim"), sx - .004f, sx + .004f, .56f, .66f, -half + .25f, half - .25f)
                }
            }
        }
        g.boxSpan(dark, -width / 2 + .04f, width / 2 - .04f, .22f, .38f, half - .04f, half + .04f)
        g.boxSpan(dark, -width / 2 + .04f, width / 2 - .04f, .22f, .38f, -half - .04f, -half + .04f)
        intArrayOf(-1, 1).forEach { side ->
            g.boxAt(glow("carHead"), .3f, .1f, .04f, side * (width / 2 - .26f), .58f, half + .005f)
            g.boxAt(glow("carTail"), .26f, .1f, .04f, side * (width / 2 - .22f), .62f, -half - .005f)
            g.boxAt(glow(hazardRole), .1f, .06f, .03f, side * (width / 2 - .06f), .5f, half + .012f)
            g.boxAt(glow(hazardRole), .1f, .06f, .03f, side * (width / 2 - .06f), .5f, -half - .012f)
            if (!kei) g.boxAt(body, .14f, .08f, .06f, side * (width / 2 + .05f), .92f, half * .36f)
        }
        val axle = half - if (kei) .5f else .62f
        listOf(-1 to axle, 1 to axle, -1 to -axle, 1 to -axle).forEach { (side, z) -> wheel(side * (width / 2 - .085f), z) }
        return andon
    }

    private fun cars() {
        var andons = 0
        v.stalls.forEachIndexed { i, kind ->
            if (kind == "empty") return@forEachIndexed
            val x = SL.STALL_X[i]; val z = SL.STALL_Z + .15f
            var andon: FloatArray? = null
            geo.group(x, SL.ROAD, z) { andon = parkedCar(kind, if (kind == "taxi") "taxiBody" else "car$i", i == v.hazardStall) }
            val length = SL.CAR_L; val width = SL.CAR_W
            shadows += KPool("", .5f, width + .5f, length + .5f, x, z, true, SL.ROAD + .004f, false)
            andon?.let {
                leds += MachiLed(KPlace(x + it[0], SL.ROAD + it[1], z + it[2], 0f, 1.08f, .32f), 10f, if (andons == 0) "ticker" else "credits")
                andons++
            }
        }
        if (v.pumpCar) {
            geo.group(SL.PUMP_CAR_X, SL.APRON, SL.PUMP_CAR_Z, ry = PIF / 2) { parkedCar("sedan", "carPump", false) }
            shadows += KPool("", .5f, SL.CAR_W + .5f, SL.CAR_L + .5f, SL.PUMP_CAR_X, SL.PUMP_CAR_Z, true, SL.APRON + .004f, true)
        }
        if (v.keiTruck) {
            geo.group(SL.KEI_X, SL.ROAD, SL.KEI_Z, ry = -PIF / 2) { parkedCar("kei", "carKei", false) }
            shadows += KPool("", .5f, 1.86f, 3.5f, SL.KEI_X, SL.KEI_Z, true, SL.ROAD + .004f, true)
        }
    }

    /** 广告卡车（buildAdTruck）：车厢朝前那面是歌词屏。 */
    private fun truck() {
        val g = geo
        val zc = (SL.T_Z0 + SL.T_Z1) / 2
        val width = SL.T_Z1 - SL.T_Z0
        val dark = t("darkMetal"); val glass = t("carGlass")
        g.boxSpan(dark, SL.T_REAR + .1f, SL.T_FRONT - .2f, .55f, SL.T_DECK, zc - .7f, zc + .7f)
        g.boxSpan(t("truckBox"), SL.T_REAR, SL.T_BOX_FRONT, SL.T_DECK, SL.T_BOX_TOP, SL.T_Z0, SL.T_Z1)
        g.boxSpan(dark, SL.T_REAR + .12f, SL.T_BOX_FRONT - .12f, SL.T_DECK + .14f, SL.T_BOX_TOP - .08f, SL.T_Z1 - .02f, SL.T_Z1 + .02f)
        val spacing = (SL.T_BOX_FRONT - SL.T_REAR - .4f) / 7
        for (i in 0..7) {
            val x = SL.T_REAR + .2f + i * spacing
            g.boxAt(glow("marker"), .1f, .05f, .03f, x, SL.T_BOX_TOP - .05f, SL.T_Z1 + .02f)
            g.boxAt(glow("marker"), .1f, .05f, .03f, x, SL.T_DECK + .02f, SL.T_Z1 + .02f)
        }
        val front = SL.T_FRONT
        g.boxSpan(t("truckCab"), SL.T_CAB_BACK, front, .75f, SL.T_CAB_TOP, SL.T_Z0 + .05f, SL.T_Z1 - .05f)
        g.boxSpan(glass, front - .03f, front + .005f, 1.55f, SL.T_CAB_TOP - .25f, SL.T_Z0 + .18f, SL.T_Z1 - .18f)
        floatArrayOf(SL.T_Z0 + .045f, SL.T_Z1 - .045f).forEach { z -> g.boxSpan(glass, front - .75f, front - .12f, 1.6f, SL.T_CAB_TOP - .3f, z - .01f, z + .01f) }
        g.boxSpan(dark, front - .05f, front + .06f, SL.T_CAB_TOP - .2f, SL.T_CAB_TOP - .12f, SL.T_Z0 + .1f, SL.T_Z1 - .1f)
        g.boxSpan(dark, front - .1f, front + .08f, .45f, .85f, SL.T_Z0 + .04f, SL.T_Z1 - .04f)
        floatArrayOf(SL.T_Z0 + .32f, SL.T_Z1 - .32f).forEach { z -> g.boxAt(glow("carHead"), .04f, .14f, .3f, front + .085f, .86f, z) }
        g.boxSpan(dark, front - .03f, front + .01f, .95f, 1.45f, zc - .45f, zc + .45f)
        floatArrayOf(SL.T_Z0 - .08f, SL.T_Z1 + .08f).forEach { z ->
            g.tube(dark, front - .2f, 2.05f, if (z > zc) SL.T_Z1 - .05f else SL.T_Z0 + .05f, front - .05f, 2.05f, z, .02f)
            g.boxAt(dark, .06f, .38f, .14f, front - .03f, 1.86f, z)
        }
        val sx = SL.T_CAB_BACK - .1f; val sy = SL.T_CAB_TOP + .35f; val sz = SL.T_Z1 - .18f
        g.cylinderAt(t("metal"), .07f, sy - 1f, sx, 1f, sz, segments = 10)
        g.group(SL.T_CAB_BACK + .55f, .12f + .45f, SL.T_Z1 - .3f, rz = PIF / 2) { g.cylinder(t("metal"), .22f, .22f, .9f, 14) }
        val wheelZ = width / 2 - .22f
        floatArrayOf(SL.T_REAR + .95f, SL.T_REAR + 1.95f, front - .9f).forEach { x ->
            intArrayOf(-1, 1).forEach { side -> wheel(x, zc + side * wheelZ, .45f, .32f, alongZ = true) }
        }
        shadows += KPool("", .5f, front - SL.T_REAR + .6f, width + .6f, (front + SL.T_REAR) / 2, zc, true, .004f, false)
        exhaust = floatArrayOf(sx, sy + .05f, sz)
    }

    private fun props() {
        val g = geo
        val dark = t("darkMetal")
        g.boxAt(t("brand2"), .36f, 1.1f, .3f, 1.6f, SL.APRON, -.75f)
        g.tube(dark, 1.7f, SL.APRON + .95f, -.6f, 1.9f, SL.APRON + .1f, -.45f, .02f)
        for (i in 0 until 4) g.group(5.6f, SL.APRON + .11f + i * .21f, -2.9f, rx = PIF / 2) { g.torus(t("rubber"), .26f, .11f, 8, 18) }
        floatArrayOf(-1.2f, -1.57f).forEachIndexed { i, z -> g.boxAt(t(if (i == 0) "brand0" else "brand2"), .34f, .78f, .34f, 1.6f, SL.APRON, z) }
        g.boxAt(t("canopyColumn"), .9f, 1f, .32f, 5.3f, SL.APRON, -5.55f)
        for (i in 0 until 6) g.boxAt(t("product$i"), .1f, .18f, .08f, 4.95f + (i % 3) * .32f, SL.APRON + 1f, -5.42f)
    }

    // —— 招牌 ——————————————————————————————————————————————————————————————

    private fun paintSigns() {
        val font = ctx.font
        val palette = ctx.palette
        val title = ctx.title ?: ctx.album ?: name
        val c0 = canopyPlaces[0]
        val canopyTex = tex(1024, (1024 * c0.h / c0.w).roundToInt()) {
            paintStationCanopy(it, font, (ctx.artist ?: ctx.album ?: title).uppercase(), 0, palette["signBase"], palette["signText"], palette.brand)
        }
        canopyPlaces.forEach { canopySigns += sign(MachiSign(it, canopyTex, 0)) }
        val p0 = pylonPlaces[0]
        pylonTex = tex(360, (360 * p0.h / p0.w).roundToInt()) { paintStationPylon(it, font, 0, palette.brand, pylonRows, MachiColor.hex("#ff5a3c")) }
        pylonPlaces.forEach { pylonSigns += sign(MachiSign(it, pylonTex, 0)) }
        motelTall = sign(MachiSign(tallPlace, tex(256, (256 * tallPlace.h / tallPlace.w).roundToInt()) { paintMotelTall(it, font, palette["neon"]) }, 0))
        motelName = sign(MachiSign(namePlace, tex(640, (640 * namePlace.h / namePlace.w).roundToInt()) { paintMotelName(it, font, title, palette.brand[2]) }, 0))
        val vh = (384 * vacancyPlace.h / vacancyPlace.w).roundToInt()
        vacancyTex = tex(384, vh) { paintMotelVacancy(it, font, false) }
        vacancyFullTex = tex(384, vh) { paintMotelVacancy(it, font, true) }
        vacancy = sign(MachiSign(vacancyPlace, vacancyTex, 0))
    }

    override fun ledText(role: String, target: Int): String =
        if (role == "ticker") machiTickerText(target, ctx.lines, ctx.song, name)
        else "♪ ${ctx.title ?: name}${ctx.artist?.let { " — $it" } ?: ""}   ◆   空車   ◆   "

    override fun direct(f: MachiSceneFrame) {
        val look = f.look
        val beat = f.beat
        val d = f.env.daylight
        val flicker = if (f.staticMode) 1f else machiFlicker(f.ambient + 1.7f, "${ctx.seed}:canopy", .4f)
        val lampFlicker = if (f.staticMode) 1f else machiFlicker(f.ambient + 4.2f, "${ctx.seed}:lamp", .45f)
        val lamp = look.streetLamps * (.75f + .25f * lampFlicker)
        val canopyLevel = (.85f + .15f * flicker) * (1 + .08f * f.chorus) * look.artificial * beat.warm
        val motelNeon = look.artificial * (.8f + .2f * f.flicker)
        val screenLevel = (1 - .8f * d) * (1 + .2f * f.chorus)
        val poolsLevel = (1 - .85f * d) * (1 + f.thump)
        clearLights()
        val canopyC = ctx.lin("canopyLight"); val streetC = ctx.lin("streetLight")
        val zc = (SL.CZ0 + SL.CZ1) / 2
        floatArrayOf(SL.CX0 + 1.3f, SL.CX1 - 1.3f).forEachIndexed { i, x ->
            spot(i, floatArrayOf(x, SL.UNDER - .06f, zc), x, 0f, zc + .4f, canopyC, 16f * canopyLevel, 1.15f, .7f, 9f)
        }
        spot(2, lampHead, lampHead[0] - .4f, 0f, lampHead[2] - .6f, streetC, 24f * lamp, .9f, .6f, 9f)
        point(0, motelGlow[0], motelGlow[1], motelGlow[2], 5f, ctx.lin("neon"), 3f * motelNeon * beat.neonMean)
        point(1, SL.SCREEN_X, SL.SCREEN_Y - .4f, SL.SCREEN_Z + 1.4f, 5.5f, ctx.lin("boardLit"), 2.4f * screenLevel)
        poolLevel[0] = .34f * canopyLevel * poolsLevel
        poolLevel[1] = .5f * lamp * poolsLevel
        poolLevel[2] = .16f * screenLevel * poolsLevel
        glow["canopyLight"] = .4f + .6f * canopyLevel
        glow["lampHead"] = .15f + .85f * look.streetLamps
        glow["motelNeon"] = motelNeon * beat.neon(2)
        glow["marker"] = .5f + .5f * look.artificial
        glow["carHead"] = .12f + .88f * (1 - d)
        glow["carTail"] = .3f + .7f * (1 - d)
        glow["hazard"] = if (!f.staticMode && v.hazardStall >= 0 && hazardOn(f.ambient, ctx.seed)) 1f else .06f
        val bulbTime = if (f.staticMode) 0f else f.ambient
        for (k in 0 until 4) {
            val phase = ((k - bulbTime * 6f) / 4f).let { it - floor(it) }
            glow["bulb$k"] = (if (phase >= .5f) 1.9f else .18f) * look.artificial
        }
        coneLevel = lamp * (1 - .6f * d)
        val night = 1 - .85f * d
        glowColors(canopyC, .5f * canopyLevel * night, streetC, .42f * lamp * night)
        // 招牌
        val chorus = f.chorusGlow
        val neon = (.8f + .2f * f.flicker) * (1 + .15f * chorus) * beat.neon(0)
        signLevel[motelTall] = 1.15f * neon * look.artificial
        signLevel[motelName] = 1.1f * look.artificial * beat.neon(1)
        signLevel[vacancy] = 1.1f * look.artificial * beat.neon(2)
        signTex[vacancy] = if (chorus > .5f) vacancyFullTex else vacancyTex
        canopySigns.forEach { signLevel[it] = .82f * (.7f + .3f * look.artificial) * beat.lightbox(1) }
        pylonSigns.forEach { signLevel[it] = .92f * (.75f + .25f * look.artificial) * beat.lightbox(2) }
        // 价格牌：已播 / 总长 / 第几行，变了才重画
        val total = ctx.lines.lastOrNull()?.end ?: 0.0
        val rows = listOf("レギュラー" to formatClock(f.songTime), "ハイオク" to formatClock(total),
            "軽油" to if (f.target >= 0) (f.target + 1).toString().padStart(3, ' ') else "---")
        val key = rows.joinToString("|") { it.second }
        if (key != pylonKey) { pylonKey = key; pylonRows = rows; dirty += pylonTex }
    }
}

// =============================================================================================
// 加油站招牌的画法（stationSignPaint.ts）

private fun paintStationCanopy(bitmap: Bitmap, font: MachiFont, name: String, icon: Int, base: Int, text: Int, brand: List<Int>) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(base)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val badge = h * .86f; val bx = h * .2f; val by = (h - badge) / 2
    fill.color = brand[0]
    c.drawCircle(bx + badge / 2, by + badge / 2, badge / 2, fill)
    machiDrawIcon(c, icon, bx + badge * .2f, by + badge * .2f, badge * .6f, Color.WHITE, 2.4f)
    val tagW = h * 1.7f
    val left = bx + badge + h * .3f
    val right = w - tagW - h * .3f
    val p = font.paint(h * .62f).apply { color = text }
    machiFitFont(p, name, right - left, h * .62f)
    c.drawText(name, left, machiBaseline(p, h * .53f), p)
    fill.color = brand[2]
    c.drawRoundRect(RectF(w - tagW - h * .12f, h * .16f, w - h * .12f, h * .84f), h * .12f, h * .12f, fill)
    val tp = font.paint(h * .46f, 800).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    machiFitFont(tp, "SELF", tagW * .8f, h * .46f)
    c.drawText("SELF", w - tagW / 2 - h * .12f, machiBaseline(tp, h * .53f), tp)
}

private val SEGMENTS = mapOf('0' to "abcdef", '1' to "bc", '2' to "abdeg", '3' to "abcdg", '4' to "bcfg", '5' to "acdfg", '6' to "acdefg",
    '7' to "abc", '8' to "abcdefg", '9' to "abcdfg", '-' to "g", ' ' to "")

private fun drawSevenSegment(c: Canvas, ch: Char, x: Float, y: Float, w: Float, h: Float, on: Int, off: Int) {
    val lit = SEGMENTS[ch] ?: ""
    val t = w * .18f
    val half = h / 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun segment(name: Char, sx: Float, sy: Float, horizontal: Boolean, length: Float) {
        paint.color = if (name in lit) on else off
        val p = Path()
        if (horizontal) {
            p.moveTo(sx + t * .5f, sy); p.lineTo(sx + t, sy - t * .5f); p.lineTo(sx + length - t, sy - t * .5f)
            p.lineTo(sx + length - t * .5f, sy); p.lineTo(sx + length - t, sy + t * .5f); p.lineTo(sx + t, sy + t * .5f)
        } else {
            p.moveTo(sx, sy + t * .5f); p.lineTo(sx + t * .5f, sy + t); p.lineTo(sx + t * .5f, sy + length - t)
            p.lineTo(sx, sy + length - t * .5f); p.lineTo(sx - t * .5f, sy + length - t); p.lineTo(sx - t * .5f, sy + t)
        }
        p.close()
        c.drawPath(p, paint)
    }
    segment('a', x, y + t * .5f, true, w)
    segment('g', x, y + half, true, w)
    segment('d', x, y + h - t * .5f, true, w)
    segment('f', x + t * .5f, y, false, half)
    segment('e', x + t * .5f, y + half, false, half)
    segment('b', x + w - t * .5f, y, false, half)
    segment('c', x + w - t * .5f, y + half, false, half)
}

/** 立柱价格牌：上面品牌色头、下面三行数码管（标签 + 数字）。 */
private fun paintStationPylon(bitmap: Bitmap, font: MachiFont, icon: Int, brand: List<Int>, rows: List<Pair<String, String>>, digit: Int) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(MachiColor.hex("#f4f2ec"))
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val head = h * .34f
    fill.color = brand[0]; c.drawRect(0f, 0f, w, head, fill)
    fill.color = brand[2]; c.drawRect(0f, head - h * .025f, w, head, fill)
    val iconSize = head * .62f
    machiDrawIcon(c, icon, (w - iconSize) / 2, head * .08f, iconSize, Color.WHITE, 2.3f)
    val sp = font.paint(head * .2f, 800).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    machiFitFont(sp, "SELF", w * .8f, head * .2f)
    c.drawText("SELF", w / 2, machiBaseline(sp, head * .84f), sp)
    val rowTop = head + h * .03f
    val rowH = (h - rowTop - h * .03f) / rows.size
    fun span(value: String): Float {
        var sum = 0f
        value.forEachIndexed { i, ch -> sum += (if (ch == ':') .26f else .52f) + if (i > 0 && ch != ':' && value[i - 1] != ':') .1664f else 0f }
        return sum
    }
    val widest = max(1f, rows.maxOf { span(it.second) })
    val panelTop = rowH * .06f
    val panelH = rowH * .88f
    val labelBand = panelH * .28f
    val digitArea = panelH - labelBand - panelH * .06f
    val digitH = min(digitArea * .88f, (w * .8f) / widest)
    val off = Color.argb(13, 255, 255, 255)
    rows.forEachIndexed { index, (label, value) ->
        val y = rowTop + index * rowH
        fill.color = MachiColor.hex("#16191f")
        c.drawRect(w * .05f, y + panelTop, w * .95f, y + panelTop + panelH, fill)
        val lp = font.paint(labelBand * .62f).apply { color = MachiColor.hex("#e8eaee") }
        machiFitFont(lp, label, w * .78f, labelBand * .62f)
        c.drawText(label, w * .1f, machiBaseline(lp, y + panelTop + labelBand * .58f), lp)
        val digitW = digitH * .52f
        val gap = digitW * .32f
        val colonW = digitW * .5f
        var x = w * .9f - span(value) * digitH
        val dy = y + panelTop + labelBand + (digitArea - digitH) / 2
        value.forEachIndexed { i, ch ->
            if (i > 0 && ch != ':' && value[i - 1] != ':') x += gap
            if (ch == ':') {
                fill.color = digit
                val r = digitW * .09f
                c.drawCircle(x + colonW * .5f, dy + digitH * .32f, r, fill)
                c.drawCircle(x + colonW * .5f, dy + digitH * .72f, r, fill)
                x += colonW
            } else {
                drawSevenSegment(c, ch, x, dy, digitW, digitH, digit, off)
                x += digitW
            }
        }
    }
}

private val MOTEL_BACK = MachiColor.hex("#10161c")

private fun paintMotelTall(bitmap: Bitmap, font: MachiFont, neon: Int) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(MOTEL_BACK)
    val letters = "MOTEL"
    val step = h / (letters.length + .2f)
    val p = font.paint(min(w * .72f, step * .86f), 800).apply { textAlign = Paint.Align.CENTER }
    letters.forEachIndexed { i, ch -> machiNeonText(c, p, ch.toString(), w / 2, machiBaseline(p, step * (i + .6f)), neon, w * .08f) }
}

private fun paintMotelName(bitmap: Bitmap, font: MachiFont, title: String, neon: Int) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(MOTEL_BACK)
    val p = font.paint(h * .62f).apply { textAlign = Paint.Align.CENTER }
    machiFitFont(p, title, w * .86f, h * .62f)
    machiNeonText(c, p, title, w / 2, machiBaseline(p, h * .54f), neon, h * .1f)
}

private fun paintMotelVacancy(bitmap: Bitmap, font: MachiFont, noLit: Boolean) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(MOTEL_BACK)
    val p = font.paint(h * .62f, 800).apply { textAlign = Paint.Align.LEFT }
    val y = machiBaseline(p, h * .55f)
    if (noLit) machiNeonText(c, p, "NO", w * .05f, y, MachiColor.hex("#ff3b4a"), h * .12f)
    else { p.color = MachiColor.hex("#3a2328"); c.drawText("NO", w * .05f, y, p) }
    p.textAlign = Paint.Align.RIGHT
    machiNeonText(c, p, "VACANCY", w * .95f, y, MachiColor.hex("#58f0a0"), h * .12f)
}
