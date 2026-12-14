// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的城寨（scenes/kowloon：layout.ts、blocks.ts、bar.ts、street.ts 的几何）：一条窄巷，两侧挤满楼，窗、晾衣竹、
// 铁笼、空调外机、水管、霓虹灯条，楼顶水箱、天线、小屋；巷尾一间酒吧，门头上是歌词屏和跑马灯；吊出来的招牌、楼顶广告牌、
// 大牌档、电线杆、全息投影、贩卖机、摩托、推车。招牌、全息屏、每帧的灯在 MachiKowloonScene.kt。
// 与上游的差别：随机流换成 FxRng；圆角按直角；酒吧窗只在倒影里出现的那块替身板省掉。
package com.olbyine.music.ui.lyricfx

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

private const val PIF = PI.toFloat()

internal object KW {
    const val GROUND = .02f
    const val FLOOR = .06f
    const val FLOOR0 = 3f
    const val FLOOR_H = 1f
    const val BAR_X0 = -.1f
    const val BAR_X1 = 4.3f
    const val BAR_FRONT = -1.5f
    const val BAR_GLASS = -1.62f
    const val BAR_BACK = -4.2f
    const val BAR_CEILING = 2.95f
    const val DOOR0 = 3.3f
    const val DOOR1 = 4.2f
    const val CNT_X0 = .2f
    const val CNT_X1 = 3f
    const val CNT_Z0 = -3.4f
    const val CNT_Z1 = -2.85f
    const val CNT_H = 1.05f
    const val SIGN_X = 2.1f; const val SIGN_Y = 2.68f; const val SIGN_Z = -1.38f; const val SIGN_W = 3.9f; const val SIGN_H = .46f
    const val TICK_X = 2.1f; const val TICK_Y = 3.09f; const val TICK_Z = -1.41f; const val TICK_W = 4.2f; const val TICK_H = .17f
    const val SCR_X = 2.1f; const val SCR_Y = 4.22f; const val SCR_Z = -1.38f; const val SCR_W = 4.2f; const val SCR_H = 1.8f
    const val SIGN_DEPTH = .16f
    const val BB_X0 = -.05f; const val BB_X1 = 2.45f; const val BB_Z = -2.15f; const val BB_Y0 = 6.6f; const val BB_Y1 = 7.5f
    const val HOLO_X = .9f; const val HOLO_Z = 2.3f; const val HOLO_Y = 3f; const val HOLO_W = 3f; const val HOLO_H = 1.1f
    val HOLO_ROT = 30f * MACHI_DEG
    const val ST_X0 = 4.1f; const val ST_X1 = 5.85f; const val ST_Z0 = 1.3f; const val ST_Z1 = 2.25f
    const val ST_COUNTER = 1f; const val ST_BACK = 2.1f; const val ST_CANOPY = 2.35f
    const val TABLE_X = 4.85f; const val TABLE_Z = 3.25f
    const val POLE_X = 5.55f; const val POLE_Z = -1.15f; const val POLE_H = 7f; const val POLE_ARM = 1.25f; const val POLE_LAMP_Y = 5.05f
    const val VEND_X = 4.95f; const val VEND_Z = -1.95f
    val VIEW_AZ = 30f * MACHI_DEG
    val VIEW_EL = 30f * MACHI_DEG
    const val VIEW_ZOOM = 1.55f
}

internal class KwBlock(val name: String, val x0: Float, val x1: Float, val z0: Float, val z1: Float, val height: Float, val wall: String,
                       val hollow: FloatArray? = null /* x0 x1 z0 y1 */)

internal val KW_BLOCKS = listOf(
    KwBlock("L0", -6f, -3f, -6f, -1.8f, 6.9f, "wallA"),
    KwBlock("L1", -6f, -3.35f, -1.8f, -.2f, 7.3f, "wallB"),
    KwBlock("L2", -6f, -3.6f, -.2f, 1.3f, 6.6f, "wallD"),
    KwBlock("L3", -6f, -3.2f, 1.3f, 2.9f, 6.2f, "wallC"),
    KwBlock("L4", -6f, -3.45f, 2.9f, 4.5f, 5.2f, "wallE"),
    KwBlock("L5", -6f, -3.75f, 4.5f, 6f, 4f, "wallD"),
    KwBlock("B0", -3f, -1.6f, -6f, -1.8f, 6.4f, "wallE"),
    KwBlock("B0b", -1.6f, -.3f, -6f, -2.05f, 7f, "wallC"),
    KwBlock("B1", -.3f, 4.5f, -6f, -1.5f, 6.2f, "wallA", floatArrayOf(-.1f, 4.3f, -4.2f, 2.95f)),
    KwBlock("B2", 4.5f, 6f, -6f, -2.3f, 5.4f, "wallB"),
)

private fun kwBlock(name: String) = KW_BLOCKS.first { it.name == name }
private fun leftFaceAt(z: Float) = KW_BLOCKS.firstOrNull { it.name.startsWith("L") && z >= it.z0 && z < it.z1 }?.x1 ?: -3.4f

internal class KwHanging(val axisX: Boolean, val wall: Float, val tip: Float, val y0: Float, val y1: Float, val at: Float, val vertical: Boolean, val role: String)

internal val KW_HANGING = listOf(
    KwHanging(true, -3.45f, -2.65f, 2.95f, 4.75f, 3.65f, true, "artist"),
    KwHanging(true, -3.6f, -1.35f, 5.15f, 5.95f, .55f, false, "shop"),
    KwHanging(true, -3.35f, -2.67f, 3.3f, 5.5f, -.85f, true, "shop"),
    KwHanging(true, -3.2f, -1.45f, 3.45f, 4.2f, 2.25f, false, "shop"),
    KwHanging(true, -3.2f, -1.95f, 4.45f, 5.05f, 1.5f, false, "shop"),
    KwHanging(true, -3.75f, -3.1f, 2.6f, 3.75f, 5.25f, true, "shop"),
    KwHanging(false, -2.05f, -1.3f, 3.4f, 5.7f, -.72f, true, "shop"),
    KwHanging(false, -1.8f, -1.25f, 4f, 5.5f, -2.2f, true, "shop"),
)

/** 轴对齐的盒子（three 的 Box3）。 */
internal class KBox(var x0: Float, var y0: Float, var z0: Float, var x1: Float, var y1: Float, var z1: Float) {
    fun contains(x: Float, y: Float, z: Float) = x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1
    fun hits(o: KBox) = !(o.x1 < x0 || o.x0 > x1 || o.y1 < y0 || o.y0 > y1 || o.z1 < z0 || o.z0 > z1)
    companion object {
        fun of(a: FloatArray, b: FloatArray) = KBox(min(a[0], b[0]), min(a[1], b[1]), min(a[2], b[2]), max(a[0], b[0]), max(a[1], b[1]), max(a[2], b[2]))
    }
}

/** 一块挂出来 / 立着的招牌面（KowloonSignPlacement）。 */
internal class KwSignPlace(val place: KPlace, val vertical: Boolean, val role: String)

internal class KwStreet(
    val signs: List<KwSignPlace>, val lampHead: FloatArray, val stallBulb: FloatArray, val wok: FloatArray, val manhole: FloatArray,
    val signBoxes: List<KBox>, val footing: List<KBox>,
)

/** 城寨自己的颜色（kowloonScene.ts 的 KOWLOON_ART + resolveKowloonArt）。 */
internal fun kowloonArt(brand: List<Int>, interiorLight: Int, led: Int): Map<String, Int> {
    val c = mapOf(
        "wallA" to "#6b6660", "wallB" to "#7a6e62", "wallC" to "#5d666e", "wallD" to "#857a6b", "wallE" to "#6e6a73",
        "slab" to "#4c4a47", "stain" to "#3f3a36", "windowFrame" to "#383c43", "windowDark" to "#1c222b", "cage" to "#5a6068",
        "rust" to "#7a4a33", "ac" to "#c6c4bb", "acGrille" to "#55595e", "pipe" to "#666a70", "bamboo" to "#b9a06a",
        "plant" to "#4f8a46", "roofTar" to "#3a393b", "tank" to "#557282", "antenna" to "#2b2f35", "shutter" to "#8d9095",
        "shutterDark" to "#62656a", "drain" to "#1d2026", "barFrame" to "#25222a", "barFloor" to "#2a2426", "barWall" to "#2d2533",
        "counter" to "#3b2620", "counterTop" to "#6b4a3a", "chrome" to "#aab1b9", "stool" to "#c2384a", "jukebox" to "#8a2f3c",
        "signBox" to "#1d1a22", "screenFrame" to "#26282d", "stallGreen" to "#2e6a55", "tarpRed" to "#c8423a", "tarpWhite" to "#efe9df",
        "table" to "#d9d3c5", "plastic" to "#d23a3a", "stoolBlue" to "#2f6fc0", "crate" to "#8a6a45", "crateBlue" to "#2f6fb0",
        "scooterA" to "#c43c3c", "scooterB" to "#e3dfd2", "bag" to "#22282a", "gas" to "#c9452f", "holoBase" to "#2b2f36",
        "neonPink" to "#ff4fb0", "neonCyan" to "#3fe8ff", "neonAmber" to "#ffb547", "shopGlow" to "#d6ecff", "cafeLight" to "#ffd2a0",
        "cityGlow" to "#5a4688", "pharmacy" to "#c9ffe0", "tube" to "#c8f4ff", "lampCool" to "#e2f2ff",
    ).mapValues { MachiColor.hex(it.value) }.toMutableMap()
    c["barBack"] = machiVivid(brand[0], .7f, .55f, .66f)
    c["barLight"] = MachiColor.mix(MachiColor.hex("#ff9fd0"), interiorLight, .45f)
    c["holo"] = MachiColor.mix(MachiColor.hex("#62f2ff"), led, .3f)
    return c
}

internal val KOWLOON_GLOWS = mapOf(
    "barBacklight" to ("barBack" to 1.2f), "barStrip" to ("neonCyan" to 1.6f), "barWindow" to ("barLight" to .9f),
    "pendant" to ("interiorLight" to 2f), "jukebox" to ("neonAmber" to 1.5f), "shopGlow" to ("shopGlow" to .72f),
    "cafe" to ("cafeLight" to .8f), "stripPink" to ("neonPink" to 1.3f), "stripCyan" to ("neonCyan" to 1.3f),
    "pharmacy" to ("pharmacy" to .72f), "shopWarm" to ("interiorLight" to .9f), "tube" to ("tube" to 1.5f),
    "stallBulb" to ("interiorLight" to 2.6f), "lampHead" to ("lampCool" to 3f), "vending" to ("vendingLight" to .75f),
    "holoLens" to ("holo" to 2.2f),
)

internal val KW_WINDOW_LIGHTS = listOf("#ffc47a", "#ffd39a", "#cfe2f5", "#b4f0cf", "#ff8fd0", "#8fc8f5")
private val WINDOW_WEIGHTS = floatArrayOf(.3f, .16f, .22f, .12f, .1f, .1f)
private val CLOTHES = listOf("#f1efe8", "#a9c8e8", "#d0463c", "#e8c24a", "#f0a3c0", "#2c3d63", "#9a9fa6", "#6fb08a")
private val BOTTLE_COLORS = listOf("#c98a3a", "#2f6b45", "#d9e4e8", "#3d6fb6", "#a8323a", "#e0b84f", "#7a4a2a")

internal class KwBuild(val g: MachiGeo, val s: MachiSlots) {
    fun t(key: String) = s.toon(key)
    fun glow(role: String): Int { val (key, level) = KOWLOON_GLOWS.getValue(role); return s.glow(role, key, level) }
    val glass get() = s.slot("glass", "glass", 3)
    /** 记下 body 里写出的顶点的外接盒（three 的 Box3.setFromObject）。 */
    fun bounds(body: () -> Unit): KBox {
        val from = g.solid.size
        body()
        val d = g.solid.data
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var z0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE; var z1 = -Float.MAX_VALUE
        var i = from
        while (i < g.solid.size) {
            x0 = min(x0, d[i]); y0 = min(y0, d[i + 1]); z0 = min(z0, d[i + 2]); x1 = max(x1, d[i]); y1 = max(y1, d[i + 1]); z1 = max(z1, d[i + 2])
            i += MACHI_STRIDE
        }
        return if (x0 > x1) KBox(0f, 0f, 0f, 0f, 0f, 0f) else KBox(x0, y0, z0, x1, y1, z1)
    }
}

private fun v3(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

// —— 街道 ————————————————————————————————————————————————————————————————

internal fun hangingSignBox(sign: KwHanging, margin: Float = 0f): KBox {
    val a = min(sign.wall, sign.tip); val b = max(sign.wall, sign.tip)
    val half = KW.SIGN_DEPTH / 2 + margin
    return if (sign.axisX) KBox(a - margin, sign.y0 - margin, sign.at - half, b + margin, sign.y1 + margin, sign.at + half)
    else KBox(sign.at - half, sign.y0 - margin, a - margin, sign.at + half, sign.y1 + margin, b + margin)
}

internal fun kowloonWindowAvoid() = listOf(
    KBox(KW.SCR_X - KW.SCR_W / 2 - .25f, KW.SCR_Y - KW.SCR_H / 2 - .25f, -1.9f, KW.SCR_X + KW.SCR_W / 2 + .25f, KW.SCR_Y + KW.SCR_H / 2 + .1f, -1f),
    KBox(KW.BB_X0 - .3f, KW.BB_Y0 - .5f, KW.BB_Z - .6f, KW.BB_X1 + .3f, KW.BB_Y1 + .3f, KW.BB_Z + .6f),
)

internal fun kowloonScreenFront() = KBox(
    KW.SCR_X - KW.SCR_W / 2 - .4f, KW.SCR_Y - KW.SCR_H / 2 - .3f, KW.SCR_Z - .2f,
    KW.SCR_X + KW.SCR_W / 2 + .4f, KW.SCR_Y + KW.SCR_H / 2 + 1.2f, KW.SCR_Z + 1.6f,
)

internal fun KwBuild.street(seed: String): KwStreet {
    val rng = FxRng(fxHash("kowloon:street:$seed"))
    fun r() = rng.next().toFloat()
    val h = 6f
    machiPlinth(g, s)
    g.planeUp(s.slot("surface:concrete", "concrete", 2), h * 2, h * 2, 0f, KW.GROUND + .002f, 0f)
    KW_BLOCKS.filter { it.name.startsWith("L") }.forEach { b ->
        val z0 = max(b.z0, -1.8f)
        if (b.z1 <= z0) return@forEach
        g.boxSpan(t("drain"), b.x1, b.x1 + .22f, 0f, KW.GROUND + .004f, z0, b.z1)
        g.boxSpan(t("curb"), b.x1 + .22f, b.x1 + .28f, 0f, KW.GROUND + .05f, z0, b.z1)
    }
    val manhole = v3(1.6f, KW.GROUND + .01f, 4.1f)
    g.group(manhole[0], manhole[1], manhole[2]) { g.cylinder(t("darkMetal"), .32f, .32f, .02f, 20) }
    val footing = ArrayList<KBox>()
    // 挂出来的招牌
    val signs = ArrayList<KwSignPlace>()
    val box = t("signBox"); val rod = t("antenna")
    KW_HANGING.forEach { sign ->
        val b = hangingSignBox(sign)
        g.boxSpan(box, b.x0, b.x1, b.y0, b.y1, b.z0, b.z1)
        val length = abs(sign.tip - sign.wall)
        val dir = sign(sign.tip - sign.wall)
        fun along(o: Float, y: Float) = if (sign.axisX) v3(sign.wall + dir * o, y, sign.at) else v3(sign.at, y, sign.wall + dir * o)
        val a0 = along(0f, sign.y1 + .45f); val a1 = along(length * .85f, sign.y1 + .02f)
        g.tube(rod, a0[0], a0[1], a0[2], a1[0], a1[1], a1[2], .015f)
        val b0 = along(0f, sign.y1 + .02f); val b1 = along(.06f, sign.y1 + .02f)
        g.tube(rod, b0[0], b0[1], b0[2], b1[0], b1[1], b1[2], .03f)
        val width = length - .08f
        val height = sign.y1 - sign.y0 - .08f
        val mid = (sign.wall + sign.tip) / 2
        val face = KW.SIGN_DEPTH / 2 + .004f
        signs += if (sign.axisX) KwSignPlace(KPlace(mid, (sign.y0 + sign.y1) / 2, sign.at + face, 0f, width, height), sign.vertical, sign.role)
        else KwSignPlace(KPlace(sign.at + face, (sign.y0 + sign.y1) / 2, mid, PIF / 2, width, height), sign.vertical, sign.role)
    }
    // 楼顶广告牌
    run {
        val steel = t("antenna")
        val roof = kwBlock("B1").height + .03f
        g.boxSpan(t("signBox"), KW.BB_X0, KW.BB_X1, KW.BB_Y0, KW.BB_Y1, KW.BB_Z - .1f, KW.BB_Z)
        floatArrayOf(KW.BB_X0 + .25f, KW.BB_X1 - .25f).forEach { x ->
            g.boxSpan(steel, x - .04f, x + .04f, roof, KW.BB_Y0 + .2f, KW.BB_Z - .14f, KW.BB_Z - .1f)
            g.tube(steel, x, roof, KW.BB_Z - .7f, x, KW.BB_Y0 + .1f, KW.BB_Z - .12f, .02f)
        }
        g.boxSpan(steel, KW.BB_X0, KW.BB_X1, KW.BB_Y0 + .05f, KW.BB_Y0 + .1f, KW.BB_Z - .16f, KW.BB_Z - .1f)
        signs += KwSignPlace(KPlace((KW.BB_X0 + KW.BB_X1) / 2, (KW.BB_Y0 + KW.BB_Y1) / 2, KW.BB_Z + .004f, 0f, KW.BB_X1 - KW.BB_X0 - .06f, KW.BB_Y1 - KW.BB_Y0 - .06f), false, "billboard")
    }
    // 大牌档
    val bulb: FloatArray
    val wok: FloatArray
    run {
        val green = t("stallGreen"); val steel = t("chrome")
        val x0 = KW.ST_X0; val x1 = KW.ST_X1; val z0 = KW.ST_Z0; val z1 = KW.ST_Z1
        g.boxSpan(green, x0, x1, 0f, KW.ST_COUNTER, z0, z1)
        g.boxSpan(steel, x0 - .04f, x1 + .04f, KW.ST_COUNTER, KW.ST_COUNTER + .04f, z0 - .04f, z1 + .08f)
        g.boxSpan(green, x0, x1, KW.ST_COUNTER, KW.ST_BACK, z0, z0 + .06f)
        g.boxSpan(green, x0, x0 + .05f, KW.ST_COUNTER, KW.ST_BACK, z0, z1)
        g.boxSpan(green, x1 - .05f, x1, KW.ST_COUNTER, KW.ST_BACK, z0, z1)
        g.boxSpan(t("slab"), x0 + .1f, x1 - .1f, 1.55f, 1.58f, z0 + .06f, z0 + .3f)
        val bx0 = x0 + .2f; val bx1 = x1 - .2f; val by0 = KW.ST_CANOPY + .12f; val by1 = KW.ST_CANOPY + .52f
        g.boxSpan(t("signBox"), bx0, bx1, by0, by1, z0 - .1f, z0 - .02f)
        floatArrayOf(bx0 + .15f, bx1 - .15f).forEach { x -> g.boxSpan(steel, x - .02f, x + .02f, KW.ST_BACK, by0, z0 - .08f, z0 - .04f) }
        val stripes = 8
        val width = x1 - x0 + .3f
        val depth = z1 - z0 + .9f
        g.group((x0 + x1) / 2, KW.ST_CANOPY, z0 - .1f, rx = .2f) {
            for (i in 0 until stripes) g.box(t(if (i % 2 == 1) "tarpWhite" else "tarpRed"), width / stripes, .025f, depth, -width / 2 + (i + .5f) * (width / stripes), 0f, depth / 2)
        }
        val front = z0 - .1f + depth * cos(.2f) - .06f
        val frontY = KW.ST_CANOPY - depth * sin(.2f)
        floatArrayOf(x0 - .1f, x1 + .1f).forEach { x -> g.cylinderAt(steel, .025f, frontY, x, 0f, front, segments = 6) }
        bulb = v3((x0 + x1) / 2 + .2f, frontY - .35f, (z1 + front) / 2)
        g.cylinderAt(t("wire"), .006f, .3f, bulb[0], bulb[1] + .05f, bulb[2], segments = 4)
        g.group(bulb[0], bulb[1], bulb[2]) { g.sphere(glow("stallBulb"), .07f, 10, 8) }
        val wk = v3(x0 + .5f, KW.ST_COUNTER + .04f, (z0 + z1) / 2 + .1f)
        g.cylinderAt(t("darkMetal"), .2f, .08f, wk[0], wk[1], wk[2], segments = 12)
        g.group(wk[0], wk[1] + .32f, wk[2]) { g.sphere(t("darkMetal"), .24f, 14, 6, PIF * .62f, PIF * .38f) }
        g.cylinderAt(steel, .2f, .36f, x1 - .45f, KW.ST_COUNTER + .04f, (z0 + z1) / 2, segments = 14)
        g.boxAt(t("table"), .85f, .04f, .85f, KW.TABLE_X, .7f, KW.TABLE_Z)
        listOf(-.36f to -.36f, .36f to -.36f, -.36f to .36f, .36f to .36f).forEach { (dx, dz) -> g.boxAt(steel, .03f, .7f, .03f, KW.TABLE_X + dx, 0f, KW.TABLE_Z + dz) }
        listOf(-.68f to .1f, .68f to -.05f, .05f to .7f, -.1f to -.68f).forEachIndexed { i, (dx, dz) ->
            g.cylinderAt(t(if (i % 3 == 2) "stoolBlue" else "plastic"), .15f, .42f, KW.TABLE_X + dx, 0f, KW.TABLE_Z + dz, radiusTop = .13f, segments = 10)
        }
        signs += KwSignPlace(KPlace((bx0 + bx1) / 2, (by0 + by1) / 2, z0 - .016f, 0f, bx1 - bx0 - .06f, by1 - by0 - .06f), false, "stall")
        wok = v3(wk[0], KW.ST_COUNTER + .45f, wk[2])
    }
    // 电线杆与路灯
    val lampHead: FloatArray
    val anchors = ArrayList<FloatArray>()
    run {
        val x = KW.POLE_X; val z = KW.POLE_Z; val height = KW.POLE_H
        val steel = t("antenna")
        g.cylinderAt(t("pole"), .12f, height, x, 0f, z, radiusTop = .085f, segments = 10)
        floatArrayOf(height - .35f, height - .8f).forEach { y ->
            g.boxSpan(steel, x - .05f, x + .05f, y - .05f, y + .05f, z - .65f, z + .65f)
            floatArrayOf(-.55f, -.2f, .2f, .55f).forEach { dz ->
                g.cylinderAt(t("ac"), .03f, .09f, x, y + .05f, z + dz, segments = 6)
                anchors += v3(x, y + .12f, z + dz)
            }
        }
        g.cylinderAt(t("tank"), .24f, .62f, x + .3f, height - 2.2f, z, segments = 12)
        g.boxSpan(steel, x + .05f, x + .1f, height - 2f, height - 1.9f, z - .04f, z + .04f)
        val hx = x - .05f; val hy = KW.POLE_LAMP_Y + .12f; val hz = z + KW.POLE_ARM
        g.tube(steel, x, KW.POLE_LAMP_Y - .15f, z + .1f, hx, hy + .08f, hz - .2f, .03f)
        g.boxSpan(t("darkMetal"), hx - .13f, hx + .13f, hy, hy + .1f, hz - .26f, hz + .26f)
        g.boxSpan(glow("lampHead"), hx - .09f, hx + .09f, hy - .02f, hy, hz - .2f, hz + .2f)
        lampHead = v3(hx, hy - .04f, hz)
    }
    // 电线
    run {
        val wire = t("wire")
        val b1 = kwBlock("B1"); val b2 = kwBlock("B2"); val l1 = kwBlock("L1")
        anchors.take(4).forEachIndexed { i, a ->
            val to = if (i < 2) v3(3.4f + i * .5f, b1.height + .2f, b1.z1 - .3f - i * .4f) else v3(b2.x0 + .4f + i * .2f, b2.height + .15f, b2.z1 - .2f)
            g.sagWire(wire, a, to, .15f + r() * .15f, .013f)
        }
        anchors.drop(4).forEachIndexed { i, a ->
            g.sagWire(wire, a, v3(l1.x1, l1.height - .25f - i * .12f, l1.z0 + .4f + i * .25f), .3f + r() * .2f, .013f)
        }
        for (i in 0 until 11) {
            val z = -1.6f + r() * 4.4f
            val from = v3(leftFaceAt(z), 3.3f + r() * 2.8f, z)
            val toX = -2.9f + r() * 2.5f
            val to = v3(toX, 3.3f + r() * 2.7f, if (toX < -1.6f) -1.8f else -2.05f)
            g.sagWire(wire, from, to, .12f + r() * .35f, .011f)
        }
    }
    shopfronts(footing)
    props(footing, ::r)
    return KwStreet(signs, lampHead, bulb, wok, manhole, KW_HANGING.map { hangingSignBox(it, .08f) }, footing)
}

private fun KwBuild.shopfronts(footing: MutableList<KBox>) {
    val shutter = t("shutter"); val shutterDark = t("shutterDark"); val frame = t("windowFrame"); val dark = t("windowDark")
    fun face(name: String): Float { val b = kwBlock(name); return if (name.startsWith("L")) b.x1 else b.z1 }
    fun part(body: () -> Unit) { footing += bounds(body) }
    fun shutterX(x0: Float, x1: Float, z: Float, top: Float, open: Float = 0f) {
        part { g.boxSpan(shutterDark, x0 - .05f, x1 + .05f, top, top + .28f, z, z + .2f) }
        var y = open
        while (y < top - .05f) { val yy = y; part { g.boxSpan(if (yy % .32f < .16f) shutter else shutterDark, x0, x1, yy, min(top, yy + .15f), z, z + .04f) }; y += .16f }
    }
    fun shutterZ(z0: Float, z1: Float, x: Float, top: Float, open: Float = 0f) {
        part { g.boxSpan(shutterDark, x, x + .2f, top, top + .28f, z0 - .05f, z1 + .05f) }
        var y = open
        while (y < top - .05f) { val yy = y; part { g.boxSpan(if (yy % .32f < .16f) shutter else shutterDark, x, x + .04f, yy, min(top, yy + .15f), z0, z1) }; y += .16f }
    }
    fun doorZ(z0: Float, z1: Float, x: Float, top: Float = 2.3f) {
        part { g.boxSpan(dark, x, x + .03f, 0f, top, z0, z1) }
        part { g.boxSpan(frame, x, x + .08f, 0f, top + .1f, z0 - .07f, z0) }
        part { g.boxSpan(frame, x, x + .08f, 0f, top + .1f, z1, z1 + .07f) }
        part { g.boxSpan(frame, x, x + .08f, top, top + .12f, z0 - .07f, z1 + .07f) }
    }
    fun windowZ(z0: Float, z1: Float, x: Float, glowRole: String) {
        part { g.boxSpan(glow(glowRole), x, x + .02f, .45f, 2.3f, z0, z1) }
        val count = max(1, ((z1 - z0) / .65f).roundToInt())
        for (i in 0..count) { val z = z0 + (z1 - z0) * i / count; part { g.boxSpan(frame, x, x + .07f, .45f, 2.3f, z - .03f, z + .03f) } }
        part { g.boxSpan(frame, x, x + .08f, 0f, .45f, z0 - .03f, z1 + .03f) }
        part { g.boxSpan(frame, x, x + .08f, 2.3f, 2.42f, z0 - .03f, z1 + .03f) }
    }
    shutterX(-2.9f, -1.7f, face("B0"), 2.45f)
    val cafe = face("B0b")
    part { g.boxSpan(glow("cafe"), -1.5f, -.42f, .4f, 2.4f, cafe, cafe + .02f) }
    part { g.boxSpan(frame, -1.56f, -.36f, 0f, .4f, cafe, cafe + .08f) }
    part { g.boxSpan(frame, -1.56f, -.36f, 2.4f, 2.55f, cafe, cafe + .08f) }
    floatArrayOf(-1.53f, -.96f, -.39f).forEach { x -> part { g.boxSpan(frame, x - .03f, x + .03f, .4f, 2.4f, cafe, cafe + .07f) } }
    part { g.boxSpan(dark, -1.42f, -1.04f, .4f, .95f, cafe + .02f, cafe + .035f) }
    part { g.boxSpan(dark, -.88f, -.5f, .4f, .95f, cafe + .02f, cafe + .035f) }
    val l1 = face("L1")
    doorZ(-1.55f, -.85f, l1)
    part { g.boxSpan(t("rust"), l1, l1 + .1f, 1.1f, 1.6f, -.65f, -.32f) }
    windowZ(0f, 1.15f, face("L2"), "pharmacy")
    val l3 = face("L3")
    part { g.boxSpan(glow("shopWarm"), l3, l3 + .02f, .02f, .95f, 1.45f, 2.75f) }
    shutterZ(1.45f, 2.75f, l3, 2.5f, .95f)
    val l4 = face("L4")
    doorZ(3.05f, 3.7f, l4)
    windowZ(3.9f, 4.4f, l4, "shopGlow")
    doorZ(4.8f, 5.5f, face("L5"), 2.2f)
    val b2 = face("B2")
    part { g.boxSpan(dark, 5.3f, 5.95f, 0f, 2.4f, b2, b2 + .03f) }
    part { g.boxSpan(frame, 5.22f, 5.3f, 0f, 2.5f, b2, b2 + .08f) }
    part { g.boxSpan(glow("tube"), 5.35f, 5.9f, 2.55f, 2.59f, b2, b2 + .06f) }
    val wire = t("wire")
    KW_BLOCKS.filter { it.name.startsWith("L") && it.z1 > -1.8f }.forEach { b ->
        var z = b.z0 + .1f
        while (z < b.z1 - .3f) { g.sagWire(wire, v3(b.x1 + .05f, 2.8f, z), v3(b.x1 + .05f, 2.8f, min(b.z1 - .05f, z + .7f)), .06f, .018f); z += .7f }
    }
    part { g.boxSpan(t("ac"), l1, l1 + .12f, 1.6f, 2.1f, -.3f, -.18f) }
    part { g.boxSpan(t("ac"), -2.95f, -2.6f, 2.55f, 2.85f, face("B0"), face("B0") + .12f) }
}

private fun KwBuild.props(footing: MutableList<KBox>, r: () -> Float) {
    fun part(body: () -> Unit) { footing += bounds(body) }
    val x = KW.VEND_X; val z = KW.VEND_Z
    part { g.boxSpan(t("vendingBody"), x - .34f, x + .34f, 0f, 1.8f, z - .32f, z + .28f) }
    part { g.boxSpan(glow("vending"), x - .27f, x + .27f, .75f, 1.65f, z + .28f, z + .3f) }
    part { g.boxSpan(t("windowDark"), x - .24f, x + .24f, .18f, .4f, z + .28f, z + .31f) }
    val crate = t("crate")
    listOf(floatArrayOf(-3.45f, 5.75f, 0f), floatArrayOf(-3.45f, 5.75f, .36f), floatArrayOf(-3f, 5.6f, 0f)).forEach { (cx, cz, cy) ->
        part { g.boxAt(crate, .5f, .36f, .42f, cx, cy, cz) }
    }
    for (i in 0 until 4) {
        val sy = .75f + r() * .2f
        val bx = -3.05f + r() * .25f; val bz = -.75f + i * .24f + r() * .1f
        part { g.group(bx, .16f, bz, sx = 1f, sy = sy, sz = .9f) { g.sphere(t("bag"), .22f, 10, 8) } }
    }
    listOf(-3.1f to 4.25f, -3.1f to 3.95f).forEach { (cx, cz) -> part { g.cylinderAt(t("gas"), .13f, .62f, cx, KW.GROUND, cz, segments = 10) } }
    part { g.boxAt(t("holoBase"), .46f, .24f, .46f, KW.HOLO_X, 0f, KW.HOLO_Z) }
    part { g.cylinderAt(glow("holoLens"), .13f, .03f, KW.HOLO_X, .24f, KW.HOLO_Z, segments = 14) }
    listOf(Triple(-2.75f, 4.75f, "scooterA"), Triple(-2.75f, 5.35f, "scooterB")).forEach { (sx, sz, color) ->
        val yaw = PIF / 2 + (r() - .5f) * .3f
        part { scooter(color, sx, KW.GROUND, sz, yaw) }
    }
    val cart = t("crate")
    part { g.boxAt(cart, 1f, .06f, .6f, 3.25f, .55f, 3.55f) }
    part { g.boxAt(cart, 1f, .18f, .04f, 3.25f, .61f, 3.27f) }
    part { g.boxAt(cart, 1f, .18f, .04f, 3.25f, .61f, 3.83f) }
    g.tube(cart, 2.75f, .62f, 3.3f, 2.35f, .8f, 3.3f, .025f)
    g.tube(cart, 2.75f, .62f, 3.8f, 2.35f, .8f, 3.8f, .025f)
    floatArrayOf(3.27f, 3.83f).forEach { cz ->
        part { g.group(3.45f, .24f, cz + if (cz < 3.5f) -.05f else .05f, rx = PIF / 2) { g.cylinder(t("rubber"), .22f, .22f, .05f, 14) } }
    }
    part { g.boxAt(cart, .04f, .32f, .04f, 2.85f, .24f, 3.55f) }
    listOf(floatArrayOf(5.55f, 2.8f, 0f), floatArrayOf(5.55f, 2.8f, .3f), floatArrayOf(5.15f, 2.75f, 0f)).forEach { (cx, cz, cy) ->
        part { g.boxAt(t("crateBlue"), .42f, .3f, .32f, cx, cy, cz) }
    }
}

private fun KwBuild.scooter(color: String, x: Float, y: Float, z: Float, rotY: Float) {
    val body = t(color); val dark = t("rubber")
    g.group(x, y, z, ry = rotY) {
        g.boxSpan(body, -.42f, .05f, .22f, .55f, -.16f, .16f)
        g.boxSpan(body, .05f, .42f, .18f, .26f, -.13f, .13f)
        g.boxSpan(body, .38f, .48f, .2f, .85f, -.17f, .17f)
        g.boxSpan(dark, -.4f, .02f, .55f, .64f, -.13f, .13f)
        g.boxSpan(t("chrome"), .45f, .5f, .85f, .9f, -.24f, .24f)
        floatArrayOf(-.38f, .5f).forEach { wx -> g.group(wx, .16f, 0f, rx = PIF / 2) { g.cylinder(dark, .16f, .16f, .08f, 14) } }
    }
}

// —— 楼 ——————————————————————————————————————————————————————————————————

private class KwFace(val block: KwBlock, val ox: Float, val oz: Float, val ax: Float, val az: Float, val nx: Float, val nz: Float, val width: Float, val rot: Float) {
    fun point(s: Float, y: Float, out: Float = 0f) = floatArrayOf(ox + ax * s + nx * out, y, oz + az * s + nz * out)
}

private fun facesOf(b: KwBlock) = listOf(
    KwFace(b, b.x0, b.z1, 1f, 0f, 0f, 1f, b.x1 - b.x0, 0f),
    KwFace(b, b.x1, b.z1, 0f, -1f, 1f, 0f, b.z1 - b.z0, PIF / 2),
    KwFace(b, b.x0, b.z0, 0f, 1f, -1f, 0f, b.z1 - b.z0, -PIF / 2),
)

private fun insideAnyBlock(p: FloatArray, eps: Float = .01f) = KW_BLOCKS.any { b ->
    p[0] > b.x0 + eps && p[0] < b.x1 - eps && p[2] > b.z0 + eps && p[2] < b.z1 - eps && p[1] < b.height - eps
}

private fun insideAny(p: FloatArray, boxes: List<KBox>) = boxes.any { it.contains(p[0], p[1], p[2]) }

private fun faceBounds(f: KwFace, s0: Float, s1: Float, y0: Float, y1: Float, out0: Float, out1: Float) = KBox.of(f.point(s0, y0, out0), f.point(s1, y1, out1))

/** 楼群（blocks.ts）：返回往外滴水的地方。 */
internal fun KwBuild.blocks(seed: String, avoid: List<KBox>, signBoxes: List<KBox>, footing: List<KBox>): List<KDrip> {
    val rng = FxRng(fxHash("kowloon:blocks:$seed"))
    fun r() = rng.next().toFloat()
    val frame = t("windowFrame"); val slab = t("slab"); val cages = intArrayOf(t("cage"), t("rust"))
    val ac = t("ac"); val acGrille = t("acGrille"); val pipe = t("pipe"); val bamboo = t("bamboo"); val stain = t("stain")
    val darkWin = t("windowDark")
    val drips = ArrayList<KDrip>()
    val outward = ArrayList<KBox>()
    fun claim(b: KBox): Boolean { if (outward.any { it.hits(b) }) return false; outward += b; return true }
    val overhead = signBoxes + avoid
    val groundBoxes = footing + KW_BLOCKS.mapNotNull { b -> b.hollow?.let { KBox(it[0], 0f, b.z1 - .05f, it[1], it[3], b.z1 + .5f) } }
    fun faceBox(slot: Int, f: KwFace, s: Float, y: Float, w: Float, h: Float, d: Float, out: Float) {
        val p = f.point(s, y + h / 2, out)
        g.group(p[0], p[1], p[2], ry = f.rot) { g.box(slot, w, h, d) }
    }
    fun pickWindow(): Int {
        var roll = r() * WINDOW_WEIGHTS.sum()
        for (i in WINDOW_WEIGHTS.indices) { roll -= WINDOW_WEIGHTS[i]; if (roll <= 0f) return i }
        return WINDOW_WEIGHTS.size - 1
    }
    fun glassPane(f: KwFace, s: Float, y: Float, w: Float, h: Float, out: Float) {
        val p = f.point(s, y, out)
        val slot = if (r() < .46f) s.let { val k = pickWindow(); this.s.glow("win$k", KW_WINDOW_LIGHTS[k], 1f) } else darkWin
        g.group(p[0], p[1], p[2], ry = f.rot) { g.plane(slot, w, h) }
    }
    KW_BLOCKS.forEach { block ->
        val wall = t(block.wall)
        val hollow = block.hollow
        if (hollow != null) {
            g.boxSpan(wall, block.x0, block.x1, hollow[3], block.height, block.z0, block.z1)
            g.boxSpan(wall, block.x0, block.x1, 0f, hollow[3], block.z0, hollow[2])
            g.boxSpan(wall, block.x0, hollow[0], 0f, hollow[3], hollow[2], block.z1)
            g.boxSpan(wall, hollow[1], block.x1, 0f, hollow[3], hollow[2], block.z1)
        } else g.boxSpan(wall, block.x0, block.x1, 0f, block.height, block.z0, block.z1)
        facesOf(block).forEach { face ->
            val probe = face.point(face.width / 2, block.height - .5f, .2f)
            val outer = abs(probe[0]) > 6f || abs(probe[2]) > 6f
            var y = KW.FLOOR0
            while (y < block.height - .3f) {
                faceBox(slab, face, face.width / 2, y - .03f, face.width, .06f, .1f, 0f)
                if (!outer && r() < .14f) {
                    val length = min(face.width - .2f, .9f + r() * 1.6f)
                    val s = .1f + length / 2 + r() * (face.width - .2f - length)
                    if (!insideAnyBlock(face.point(s, y + .1f, .15f)) && !insideAny(face.point(s, y, .1f), avoid)) {
                        faceBox(glow(if (r() < .55f) "stripPink" else "stripCyan"), face, s, y + .03f, length, .035f, .03f, .06f)
                    }
                }
                y += KW.FLOOR_H
            }
            val columns = max(1, floor((face.width - .2f) / .64f).toInt())
            val spacing = face.width / columns
            val pipes = 1 + floor(r() * 2).toInt()
            for (i in 0 until pipes) {
                val pick = r()
                val s = if (columns > 1) (1 + floor(pick * (columns - 1))) * spacing else if (pick < .5f) .12f else face.width - .12f
                if (insideAnyBlock(face.point(s, block.height - .4f, .12f))) continue
                val top = block.height - .1f
                val bottom = if (groundBoxes.any { it.hits(faceBounds(face, s - .05f, s + .05f, 0f, KW.FLOOR0, .04f, .14f)) }) KW.FLOOR0 - .03f else 0f
                val b = faceBounds(face, s - .05f, s + .05f, bottom, top, .04f, .14f)
                if (overhead.any { it.hits(b) } || !claim(b)) continue
                val at = face.point(s, 0f, .09f)
                g.cylinderAt(pipe, .045f, top - bottom, at[0], bottom, at[2], segments = 6)
            }
            var fy = KW.FLOOR0
            while (fy + .85f <= block.height - .15f) {
                for (column in 0 until columns) {
                    val s = (column + .5f) * spacing + (r() - .5f) * .08f
                    val center = fy + .55f
                    val probes = floatArrayOf(-.27f, 0f, .27f).map { face.point(s + it, center, .12f) }
                    if (probes.any { insideAnyBlock(it) }) continue
                    if (probes.any { insideAny(it, avoid) }) continue
                    fun nearSign(out: Float, dy: Float = 0f) = floatArrayOf(-.26f, 0f, .26f).any { ds -> insideAny(face.point(s + ds, center + dy, out), overhead) }
                    val roll = r()
                    if (!outer && roll < .08f && !nearSign(.3f) && claim(faceBounds(face, s - .3f, s + .3f, fy + .06f, fy + .92f, 0f, .4f))) {
                        faceBox(t(if (r() < .5f) "wallD" else "wallB"), face, s, fy + .06f, .6f, .86f, .4f, .2f)
                        faceBox(frame, face, s, fy + .3f, .42f, .44f, .04f, .41f)
                        glassPane(face, s, center + .02f, .32f, .34f, .435f)
                        continue
                    }
                    faceBox(frame, face, s, center - .3f, .46f, .6f, .06f, 0f)
                    faceBox(slab, face, s, center - .33f, .52f, .04f, .12f, .02f)
                    glassPane(face, s, center, .36f, .48f, .035f)
                    if (outer) continue
                    if (roll < .36f && !nearSign(.15f) && claim(faceBounds(face, s - .27f, s + .27f, center - .37f, center + .37f, 0f, .25f))) {
                        val m = cages[if (r() < .35f) 1 else 0]
                        val depth = .24f
                        val bottom = center - .34f; val top = center + .34f
                        faceBox(m, face, s, top, .54f, .03f, depth, depth / 2)
                        faceBox(m, face, s, bottom - .03f, .54f, .03f, depth, depth / 2)
                        floatArrayOf(-.25f, -.125f, 0f, .125f, .25f).forEach { ds -> faceBox(m, face, s + ds, bottom, .02f, top - bottom, .02f, depth) }
                        faceBox(m, face, s, center, .54f, .02f, .02f, depth)
                        floatArrayOf(-.25f, .25f).forEach { ds -> faceBox(m, face, s + ds, center, .02f, .02f, depth, depth / 2) }
                        if (r() < .4f) faceBox(t("plant"), face, s + (r() - .5f) * .24f, bottom, .14f, .14f, .14f, .14f)
                    } else if (roll < .7f && !nearSign(.2f, -.4f) && claim(faceBounds(face, s - .21f, s + .21f, center - .72f, center - .42f, 0f, .33f))) {
                        val acY = center - .72f
                        faceBox(ac, face, s, acY, .42f, .3f, .32f, .16f)
                        faceBox(acGrille, face, s - .04f, acY + .05f, .28f, .2f, .02f, .325f)
                        if (r() < .45f) {
                            val length = .45f + r() * .7f
                            faceBox(stain, face, s + (r() - .5f) * .2f, acY - length, .08f + r() * .08f, length, .012f, .006f)
                        }
                        if (drips.size < 28 && r() < .6f) {
                            val at = face.point(s + .12f, acY, .3f)
                            drips += KDrip(at[0], at[2], acY, KW.GROUND, 1.4f + r() * 2.2f, r())
                        }
                    } else if (roll < .82f && !nearSign(.6f, .35f) && claim(faceBounds(face, s - .03f, s + .03f, center - .08f, center + .4f, 0f, .96f))) {
                        val poleY = center + .38f
                        val a = face.point(s, poleY, .02f); val b = face.point(s, poleY, .95f)
                        g.tube(bamboo, a[0], a[1], a[2], b[0], b[1], b[2], .014f, 5)
                        val count = 2 + floor(r() * 2).toInt()
                        val pieces = List(count) { floatArrayOf(.16f + r() * .12f, .26f + r() * .18f, r(), floor(r() * CLOTHES.size)) }
                        val near = .12f; val far = .92f; val gap = .03f
                        val room = far - near - gap * (count - 1)
                        val total = pieces.sumOf { it[0].toDouble() }.toFloat()
                        val narrow = min(1f, room / total)
                        val slack = (room - total * narrow) / count
                        var out = near
                        pieces.forEach { pc ->
                            val w = pc[0] * narrow
                            out += slack * pc[2]
                            val p = face.point(s, poleY - pc[1] / 2 - .01f, out + w / 2)
                            val slot = this.s.toon(CLOTHES[pc[3].toInt().coerceIn(0, CLOTHES.size - 1)])
                            g.group(p[0], p[1], p[2], ry = face.rot + PIF / 2) { g.box(slot, w, pc[1], .018f) }
                            out += w + gap + slack * (1 - pc[2])
                        }
                    }
                }
                fy += KW.FLOOR_H
            }
        }
        val top = block.height
        g.boxSpan(t("roofTar"), block.x0 + .06f, block.x1 - .06f, top, top + .03f, block.z0 + .06f, block.z1 - .06f)
        val parapet = t("slab")
        g.boxSpan(parapet, block.x0, block.x1, top, top + .26f, block.z1 - .08f, block.z1)
        g.boxSpan(parapet, block.x0, block.x1, top, top + .26f, block.z0, block.z0 + .08f)
        g.boxSpan(parapet, block.x0, block.x0 + .08f, top, top + .26f, block.z0, block.z1)
        g.boxSpan(parapet, block.x1 - .08f, block.x1, top, top + .26f, block.z0, block.z1)
        roofClutter(block, ::r, avoid)
    }
    return drips
}

private fun KwBuild.roofClutter(block: KwBlock, r: () -> Float, avoid: List<KBox>) {
    val top = block.height + .03f
    val tank = t("tank"); val metal = t("antenna")
    fun fits(x: Float, z: Float, rr: Float, h: Float) = listOf(x - rr to z - rr, x + rr to z - rr, x - rr to z + rr, x + rr to z + rr).all { (cx, cz) ->
        if (cx < block.x0 + .15f || cx > block.x1 - .15f || cz < block.z0 + .15f || cz > block.z1 - .15f) false
        else { val p = floatArrayOf(cx, top + h * .5f, cz); !insideAnyBlock(p) && !insideAny(p, avoid) }
    }
    val step = .95f
    var x = block.x0 + .6f
    while (x < block.x1 - .4f) {
        var z = block.z0 + .6f
        while (z < block.z1 - .4f) {
            val px = x + (r() - .5f) * .4f
            val pz = z + (r() - .5f) * .4f
            val roll = r()
            if (roll < .22f && fits(px, pz, .4f, 1f)) {
                listOf(-.22f to -.22f, .22f to -.22f, -.22f to .22f, .22f to .22f).forEach { (dx, dz) -> g.boxAt(metal, .05f, .36f, .05f, px + dx, top, pz + dz) }
                g.cylinderAt(tank, .33f, .6f, px, top + .36f, pz, segments = 14)
            } else if (roll < .36f && fits(px, pz, .55f, 1f)) {
                g.boxAt(t(if (r() < .5f) "wallD" else "shutter"), 1f, .85f, .85f, px, top, pz)
                g.boxAt(t("roofTar"), 1.12f, .05f, .98f, px, top + .85f, pz)
                g.boxAt(t("windowDark"), .32f, .62f, .04f, px + .2f, top, pz + .43f)
            } else if (roll < .68f && fits(px, pz, .32f, 1.4f)) {
                val height = .9f + r() * .6f
                g.cylinderAt(metal, .018f, height, px, top, pz, segments = 5)
                val yaw = r() * PIF
                floatArrayOf(.55f, .75f, .92f).forEachIndexed { i, k -> g.boxAt(metal, .62f - i * .12f, .016f, .016f, px, top + height * k, pz, yaw) }
            } else if (roll < .76f && fits(px, pz, .3f, .8f)) {
                g.cylinderAt(metal, .025f, .35f, px, top, pz, segments = 5)
                val tilt = -.9f - r() * .4f
                val yaw = r() * PIF * 2
                g.group(px, top + .42f, pz, ry = yaw) { g.group(rx = tilt) { g.sphere(t("ac"), .26f, 12, 6, 0f, PIF * .32f) } }
            } else if (roll < .86f && fits(px, pz, .36f, .6f)) {
                g.boxAt(t("ac"), .62f, .48f, .48f, px, top, pz)
                g.boxAt(t("acGrille"), .4f, .04f, .4f, px, top + .48f, pz)
            }
            z += step
        }
        x += step
    }
}

// —— 酒吧 ————————————————————————————————————————————————————————————————

internal fun KwBuild.bar(seed: String) {
    val rng = FxRng(fxHash("kowloon:bar:$seed"))
    fun r() = rng.next().toFloat()
    val x0 = KW.BAR_X0; val x1 = KW.BAR_X1; val glassZ = KW.BAR_GLASS; val back = KW.BAR_BACK; val ceiling = KW.BAR_CEILING
    val frame = t("barFrame")
    g.boxSpan(t("barFloor"), x0, x1, 0f, KW.FLOOR, back, glassZ)
    g.boxSpan(t("barWall"), x0, x1, ceiling - .05f, ceiling, back, glassZ)
    g.boxSpan(t("barWall"), x0, x0 + .04f, KW.FLOOR, ceiling, back, glassZ)
    g.boxSpan(t("barWall"), x1 - .04f, x1, KW.FLOOR, ceiling, back, glassZ)
    g.boxSpan(t("barWall"), x0, x1, KW.FLOOR, ceiling, back, back + .04f)
    g.boxSpan(frame, x0 - .22f, x0 + .01f, 0f, ceiling, glassZ - .02f, KW.BAR_FRONT + .03f)
    g.boxSpan(frame, x1 - .01f, x1 + .22f, 0f, ceiling, glassZ - .02f, KW.BAR_FRONT + .03f)
    g.boxSpan(frame, x0, KW.DOOR0, 0f, .36f, glassZ - .06f, glassZ + .04f)
    g.boxSpan(frame, x0, x1, 2.32f, 2.4f, glassZ - .06f, glassZ + .04f)
    g.boxSpan(t("slab"), KW.DOOR0 - .1f, KW.DOOR1 + .1f, 0f, KW.FLOOR, glassZ, KW.BAR_FRONT + .3f)
    fun pane(a: Float, b: Float, bottom: Float, top: Float) = g.group((a + b) / 2, (bottom + top) / 2, glassZ) { g.plane(glass, b - a, top - bottom) }
    pane(x0, KW.DOOR0, .36f, 2.32f)
    val mullions = max(1, ((KW.DOOR0 - x0) / 1.1f).roundToInt())
    for (i in 0..mullions) { val x = x0 + (KW.DOOR0 - x0) * i / mullions; g.boxSpan(frame, x - .03f, x + .03f, .36f, 2.32f, glassZ - .04f, glassZ + .03f) }
    val d0 = KW.DOOR0; val d1 = KW.DOOR1
    g.boxSpan(frame, d0, d0 + .07f, KW.FLOOR, 2.32f, glassZ - .04f, glassZ + .04f)
    g.boxSpan(frame, d1 - .07f, d1, KW.FLOOR, 2.32f, glassZ - .04f, glassZ + .04f)
    g.boxSpan(frame, d0, d1, KW.FLOOR, KW.FLOOR + .12f, glassZ - .04f, glassZ + .04f)
    g.boxSpan(t("chrome"), d1 - .2f, d1 - .16f, .9f, 1.4f, glassZ + .03f, glassZ + .07f)
    pane(d0 + .07f, d1 - .07f, KW.FLOOR + .12f, 2.32f)
    g.boxSpan(frame, x1 - .2f, x1, .36f, 2.32f, glassZ - .04f, glassZ + .04f)
    val shelfX0 = x0 + .35f; val shelfX1 = KW.CNT_X1 + .15f
    g.boxSpan(glow("barBacklight"), shelfX0, shelfX1, 1f, 2.55f, back + .04f, back + .06f)
    val levels = floatArrayOf(1.05f, 1.55f, 2.05f)
    levels.forEach { l -> g.boxSpan(t("counterTop"), shelfX0, shelfX1, l - .03f, l, back + .06f, back + .3f) }
    levels.forEach { l ->
        var x = shelfX0 + .08f
        while (x < shelfX1 - .08f) {
            if (r() > .12f) {
                val bz = back + .17f + (r() - .5f) * .06f
                val h = .2f + r() * .14f
                val color = BOTTLE_COLORS[floor(r() * BOTTLE_COLORS.size).toInt().coerceIn(0, BOTTLE_COLORS.size - 1)]
                g.cylinderAt(t(color), .04f, h, x, l, bz, radiusTop = .032f, segments = 8)
            }
            x += .1f + r() * .05f
        }
    }
    g.boxSpan(t("counter"), KW.CNT_X0, KW.CNT_X1, KW.FLOOR, KW.CNT_H - .05f, KW.CNT_Z0, KW.CNT_Z1)
    g.boxSpan(t("counterTop"), KW.CNT_X0 - .06f, KW.CNT_X1 + .06f, KW.CNT_H - .05f, KW.CNT_H, KW.CNT_Z0 - .04f, KW.CNT_Z1 + .1f)
    g.boxSpan(glow("barStrip"), KW.CNT_X0, KW.CNT_X1, KW.CNT_H - .11f, KW.CNT_H - .08f, KW.CNT_Z1 + .005f, KW.CNT_Z1 + .03f)
    g.boxSpan(t("chrome"), KW.CNT_X0 + .05f, KW.CNT_X1 - .05f, .22f, .25f, KW.CNT_Z1 + .08f, KW.CNT_Z1 + .11f)
    for (i in 0 until 5) {
        val x = KW.CNT_X0 + .3f + (KW.CNT_X1 - KW.CNT_X0 - .6f) * i / 4
        val z = KW.CNT_Z1 + .42f
        g.cylinderAt(t("chrome"), .15f, .03f, x, KW.FLOOR, z)
        g.cylinderAt(t("chrome"), .025f, .7f, x, KW.FLOOR, z, segments = 6)
        g.cylinderAt(t("stool"), .17f, .08f, x, .74f, z, segments = 14)
    }
    floatArrayOf(.25f, .5f, .75f).forEach { k ->
        val x = KW.CNT_X0 + (KW.CNT_X1 - KW.CNT_X0) * k
        val z = (KW.CNT_Z0 + KW.CNT_Z1) / 2 + .25f
        g.cylinderAt(t("wire"), .008f, ceiling - 2.25f, x, 2.25f, z, segments = 4)
        g.group(x, 2.2f, z) { g.sphere(glow("pendant"), .09f, 12, 8) }
    }
    val jx = (KW.CNT_X1 + x1) / 2 + .15f
    val jz = back + .32f
    g.boxSpan(t("jukebox"), jx - .32f, jx + .32f, KW.FLOOR, 1.05f, jz - .22f, jz + .22f)
    g.boxSpan(t("windowDark"), jx - .22f, jx + .22f, .55f, .95f, jz + .2f, jz + .235f)
    g.group(jx, 1.05f, jz, rx = PIF / 2) { g.cylinder(glow("jukebox"), .32f, .32f, .44f, 16, thetaStart = -PIF / 2, thetaLength = PIF) }
    val box = t("signBox")
    g.boxSpan(box, KW.SIGN_X - KW.SIGN_W / 2 - .08f, KW.SIGN_X + KW.SIGN_W / 2 + .08f, KW.SIGN_Y - KW.SIGN_H / 2 - .06f, KW.SIGN_Y + KW.SIGN_H / 2 + .06f, KW.BAR_FRONT, KW.SIGN_Z - .005f)
    g.boxSpan(box, KW.TICK_X - KW.TICK_W / 2 - .05f, KW.TICK_X + KW.TICK_W / 2 + .05f, KW.TICK_Y - KW.TICK_H / 2 - .04f, KW.TICK_Y + KW.TICK_H / 2 + .04f, KW.BAR_FRONT, KW.TICK_Z - .005f)
    g.boxSpan(t("screenFrame"), KW.SCR_X - KW.SCR_W / 2 - .1f, KW.SCR_X + KW.SCR_W / 2 + .1f, KW.SCR_Y - KW.SCR_H / 2 - .08f, KW.SCR_Y + KW.SCR_H / 2 + .08f, KW.BAR_FRONT, KW.SCR_Z - .005f)
}

/** 构图点（kowloonFramingPoints）。 */
internal fun kowloonFraming(): List<FloatArray> {
    val out = ArrayList<FloatArray>()
    machiBaseFraming(out, { x, z -> z < 0 || x < 0 })
    KW_BLOCKS.forEach { b ->
        out += v3(b.x0, b.height + .3f, b.z0); out += v3(b.x1, b.height + .3f, b.z0); out += v3(b.x0, b.height + .3f, b.z1)
    }
    out += v3(KW.BB_X0, KW.BB_Y1 + .1f, KW.BB_Z); out += v3(KW.BB_X1, KW.BB_Y1 + .1f, KW.BB_Z)
    out += v3(KW.POLE_X, KW.POLE_H + .1f, KW.POLE_Z)
    return out
}

/** 雨雪落不进去的屋顶（kowloonRoofs）。 */
internal fun kowloonRoofs(): List<FloatArray> {
    fun span(vararg names: String): FloatArray {
        val bs = names.map(::kwBlock)
        return floatArrayOf(bs.minOf { it.x0 }, bs.minOf { it.z0 }, bs.minOf { it.x1 }, bs.maxOf { it.z1 }, bs.minOf { it.height })
    }
    val b0 = span("B0", "B0b")
    return listOf(span("L0", "L1", "L2"), span("L3", "L4", "L5"), floatArrayOf(-3f, b0[1], -.3f, -2.05f, b0[4]), span("B1"))
}
