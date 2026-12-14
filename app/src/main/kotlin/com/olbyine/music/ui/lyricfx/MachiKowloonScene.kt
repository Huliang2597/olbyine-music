// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景的城寨：场景接口那一半（kowloonScene.ts、kowloonLights.ts、kowloonSigns.ts、kowloonSignPaint.ts、hologram.ts）。
// 几何在 MachiKowloon.kt。招牌：酒吧门头（鸡尾酒杯 + 曲名 + 酒吧）、吊出来的铺头招牌（竖排 / 横排，霓虹或灯箱，
// 有几块接触不良地闪）、楼顶「九龍城寨」、大牌档；门头上的歌词屏、跑马灯（译文 / 曲名）；街心的全息投影放下一句。
// 与上游的差别：招牌一块一张贴图（上游拼成一张图集）；全息屏标签用系统等宽字体。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PIF = PI.toFloat()

private val VERTICAL_SHOPS = listOf(
    "義體診所" to "CYBER CLINIC", "夜總會" to "NIGHT CLUB", "麻雀館" to null, "跌打" to null, "大押" to null, "旅館" to "HOTEL",
    "牙科" to "DENTAL", "電腦維修" to null, "髮廊" to null, "找換店" to null, "義肢" to null, "桑拿" to null,
)
private val HORIZONTAL_SHOPS = listOf("冰室", "魚蛋粉", "卡拉OK", "當舖", "網吧", "雀館", "燒臘", "涼茶", "電子煙", "記憶交易")
private val NEON_COLORS = listOf("#ff4fb0", "#3fe8ff", "#ffb547", "#57ff9a", "#ff5a4a", "#b38bff")
private val BOX_STYLES = listOf("#f4efe2" to "#c8282c", "#ffd23f" to "#1c1c1c", "#d8262c" to "#fff4d6", "#1f6fd1" to "#ffffff", "#18a058" to "#ffffff")
private const val HOLO_SWITCH = .35f

/** 招牌样式：霓虹（字色、边框色）或灯箱（底色、字色）。 */
private class KwStyle(val neon: Boolean, val a: Int, val b: Int)

private fun smoothNight(daylight: Float): Float {
    val t = ((.65f - daylight) / .45f).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

internal class KowloonScene(ctx: MachiSceneCtx) : MachiScene(ctx) {
    override val name = "KOWLOON"
    private lateinit var street: KwStreet
    /** 招牌：下标、闪烁组（0 稳定、1 / 2 接触不良）、跟哪组节拍。 */
    private val neonSigns = ArrayList<Triple<Int, Int, Int>>()
    private var holoPanel = 0
    private var holoBeam = 0
    private var holoTex = 0
    private var holoKey = ""
    private var holoLabel = "NOW PLAYING"
    private var holoText = ""
    private var holoPending: Pair<String, String>? = null
    private var holoSwitch = HOLO_SWITCH
    private val font get() = ctx.font

    override val busy get() = holoSwitch < HOLO_SWITCH
    override val shadowExtent = 11f

    override fun build() {
        KOWLOON_GLOWS.forEach { (role, spec) -> slots.glow(role, spec.first, spec.second) }
        KW_WINDOW_LIGHTS.indices.forEach { slots.glow("win$it", KW_WINDOW_LIGHTS[it], 1f) }
        val b = KwBuild(geo, slots)
        street = b.street(ctx.seed)
        val blockDrips = b.blocks(ctx.seed, kowloonWindowAvoid(), street.signBoxes + kowloonScreenFront(), street.footing)
        b.bar(ctx.seed)
        viewAz = KW.VIEW_AZ; viewEl = KW.VIEW_EL; viewZoom = KW.VIEW_ZOOM
        focus[0] = KW.SCR_X; focus[1] = KW.SCR_Y; focus[2] = KW.SCR_Z
        reflectionY = KW.GROUND
        groundY = KW.GROUND
        framing = kowloonFraming()
        roofs += kowloonRoofs()
        val rng = FxRng(fxHash("kowloon:${ctx.seed}"))
        fun r() = rng.next().toFloat()
        puddleOffset[0] = r() * 80 - 40; puddleOffset[1] = r() * 80 - 40
        puddleAmount = .5f + r() * .25f
        val dl = ArrayList(blockDrips)
        var x = KW.ST_X0
        while (x <= KW.ST_X1 + .1f) { dl += KDrip(x + (r() - .5f) * .1f, KW.ST_Z1 + .62f, 1.95f, KW.GROUND, 1f + r() * 1.4f, r()); x += .45f }
        x = KW.SIGN_X - KW.SIGN_W / 2
        while (x < KW.SIGN_X + KW.SIGN_W / 2) { dl += KDrip(x + r() * .2f, KW.BAR_FRONT + .12f, KW.SIGN_Y - KW.SIGN_H / 2 - .08f, KW.GROUND, 1.3f + r() * 1.8f, r()); x += .6f }
        drips = dl
        val lamp = street.lampHead
        glints = listOf(
            floatArrayOf(-2f, 3f, 1f, 2f),
            floatArrayOf(KW.SCR_X, 1.9f, KW.BAR_FRONT + 1f, 2f),
            floatArrayOf(lamp[0] - .25f, 2.6f, lamp[2] + .1f, 1.6f),
        )
        windYaw = (r() - .5f) * 1.2f
        windSlant = .06f + r() * .12f
        glowA(-2f, 1f, 3.4f)
        glowB(KW.SCR_X, KW.BAR_FRONT + .8f, 3f)
        coneKey = "lampCool"
        cones = listOf(MachiCone(lamp, floatArrayOf(lamp[0] - .25f, KW.GROUND, lamp[2] + .1f), 1.3f, 1f))
        steam = listOf(
            MachiSteamSource(street.wok[0], street.wok[1], street.wok[2], 5, 2.6f, .45f),
            MachiSteamSource(street.manhole[0], KW.GROUND + .02f, street.manhole[2], 6, 4.4f, .85f),
        )
        fun pool(key: String, level: Float, w: Float, d: Float, px: Float, pz: Float) { pools += KPool(key, level, w, d, px, pz, true, KW.GROUND + .008f, false) }
        pool("barLight", .34f, 4.8f, 2.4f, (KW.BAR_X0 + KW.BAR_X1) / 2, KW.BAR_FRONT + 1f)
        pool("neonPink", .3f, 3.6f, 4.2f, -2.3f, 1.4f)
        pool("neonCyan", .22f, 2.6f, 2.4f, -1.6f, -.6f)
        pool("holo", .26f, 2.4f, 1.8f, KW.HOLO_X, KW.HOLO_Z + .2f)
        pool("interiorLight", .32f, 2.6f, 2.4f, (KW.ST_X0 + KW.ST_X1) / 2, KW.ST_Z1 + .7f)
        pool("lampCool", .4f, 3f, 3f, lamp[0] - .25f, lamp[2] + .1f)
        boardFaces += KPlace(KW.SCR_X, KW.SCR_Y, KW.SCR_Z, 0f, KW.SCR_W, KW.SCR_H)
        boardW = KW.SCR_W; boardH = KW.SCR_H
        leds += MachiLed(KPlace(KW.TICK_X, KW.TICK_Y, KW.TICK_Z, 0f, KW.TICK_W, KW.TICK_H), 9f, "ticker")
        signs()
        hologram()
        finishBuild()
    }

    private fun signs() {
        val rng = FxRng(fxHash("kowloon:signs:${ctx.seed}"))
        fun r() = rng.next().toFloat()
        val verticalPool = VERTICAL_SHOPS.toMutableList()
        val horizontalPool = HORIZONTAL_SHOPS.toMutableList()
        fun <T> take(pool: MutableList<T>): T = pool.removeAt((r() * pool.size).toInt().coerceIn(0, pool.size - 1))
        fun hex(s: String) = MachiColor.hex(s)
        fun neon(): KwStyle {
            val color = NEON_COLORS[(r() * NEON_COLORS.size).toInt().coerceIn(0, NEON_COLORS.size - 1)]
            val border = if (r() < .5f) color else NEON_COLORS[(r() * NEON_COLORS.size).toInt().coerceIn(0, NEON_COLORS.size - 1)]
            return KwStyle(true, hex(color), hex(border))
        }
        fun box(): KwStyle { val (bg, ink) = BOX_STYLES[(r() * BOX_STYLES.size).toInt().coerceIn(0, BOX_STYLES.size - 1)]; return KwStyle(false, hex(bg), hex(ink)) }
        fun texFor(p: KPlace, fine: Boolean, paint: (Bitmap) -> Unit): Int {
            val density = if (fine) 300f else 220f
            var w = p.w * density; var h = p.h * density
            val k = min(1f, 2048f / max(w, h))
            w *= k; h *= k
            return tex(max(16, w.roundToInt()), max(16, h.roundToInt()), paint)
        }
        var steady = 0
        fun add(p: KPlace, group: Int, fine: Boolean, paint: (Bitmap) -> Unit) {
            val beat = if (group == 0) steady++ % 3 else group
            neonSigns += Triple(sign(MachiSign(p, texFor(p, fine, paint), 0)), group, beat)
        }
        val title = ctx.title ?: ctx.album ?: name
        add(KPlace(KW.SIGN_X, KW.SIGN_Y, KW.SIGN_Z, 0f, KW.SIGN_W, KW.SIGN_H), 0, true) {
            paintKowloonBarSign(it, font, title, ctx.palette["neon"], hex("#3fe8ff"), hex("#ff4fb0"))
        }
        street.signs.forEach { board ->
            if (board.role == "artist") {
                add(board.place, 0, true) {
                    val background = hex("#f4efe2")
                    val ink = MachiColor.adjustForContrast(machiVivid(ctx.palette.brand[0], .62f, .3f, .46f), background, 4.5)
                    paintKowloonSign(it, font, ctx.artist ?: ctx.album ?: ctx.title ?: "歌手", true, KwStyle(false, background, ink), null)
                }
                return@forEach
            }
            var caption: String? = null
            val text: String
            val style: KwStyle
            when {
                board.role == "billboard" -> { text = "九龍城寨"; style = KwStyle(true, hex("#ff4a5a"), hex("#3fe8ff")) }
                board.role == "stall" -> { text = "大牌檔"; style = KwStyle(false, hex("#f3ead6"), hex("#c6282c")) }
                board.vertical -> { val pick = take(verticalPool); text = pick.first; caption = pick.second; style = if (r() < .55f) neon() else box() }
                else -> { text = take(horizontalPool); style = if (r() < .6f) neon() else box() }
            }
            val group = if (board.role == "shop" && style.neon && r() < .45f) 1 + (r() * 2).toInt().coerceIn(0, 1) else 0
            add(board.place, group, board.role == "billboard") { paintKowloonSign(it, font, text, board.vertical, style, caption) }
        }
    }

    private fun hologram() {
        val rot = KW.HOLO_ROT
        holoTex = tex(1024, 376) { paintKowloonHologram(it, font, holoLabel, holoText) }
        holoPanel = sign(MachiSign(KPlace(KW.HOLO_X, KW.HOLO_Y, KW.HOLO_Z, rot, KW.HOLO_W, KW.HOLO_H), holoTex, 5, tintKey = "holo"))
        val baseY = .27f
        val rise = KW.HOLO_Y - KW.HOLO_H / 2 - baseY
        val half = KW.HOLO_W / 2
        val lens = .08f
        val c = cos(rot); val s = sin(rot)
        fun pt(lx: Float, ly: Float, u: Float, v: Float) = floatArrayOf(KW.HOLO_X + lx * c, baseY + ly, KW.HOLO_Z - lx * s, u, v)
        holoBeam = sign(MachiSign(null, holoTex, 6, tintKey = "holo",
            poly = listOf(pt(-lens, 0f, 0f, 0f), pt(lens, 0f, 1f, 0f), pt(half, rise, 1f, 1f), pt(-half, rise, 0f, 1f)),
            normal = floatArrayOf(s, 0f, c)))
        val t = holoTextFor(-1)
        holoLabel = t.first; holoText = t.second
    }

    private fun holoTextFor(target: Int): Pair<String, String> {
        val lines = ctx.lines
        val title = ctx.title ?: name
        if (target >= 0) {
            val next = lines.drop(target + 1).firstOrNull { it.text.isNotBlank() }
            if (next != null) return "NEXT" to next.text.trim()
            lines.getOrNull(target)?.translation?.trim()?.takeIf { it.isNotEmpty() }?.let { return "TRANSLATION" to it }
        }
        return "NOW PLAYING" to (ctx.artist?.let { "$title — $it" } ?: title)
    }

    override fun onBoard(target: Int, immediate: Boolean) {
        val t = holoTextFor(target)
        val key = "${t.first}|${t.second}"
        if (key == holoKey) return
        holoKey = key
        if (immediate) {
            holoLabel = t.first; holoText = t.second; dirty += holoTex
            holoSwitch = HOLO_SWITCH; holoPending = null
        } else {
            holoPending = t; holoSwitch = 0f
        }
    }

    override fun ledText(role: String, target: Int): String {
        val current = ctx.lines.getOrNull(target)
        current?.translation?.trim()?.takeIf { it.isNotEmpty() }?.let { return "◆ $it   " }
        return "♪ ${ctx.title ?: name}${ctx.artist?.let { " — $it" } ?: ""}   ◆   九龍城寨   ◆   OPEN ALL NIGHT   ◆   "
    }

    override fun ledSpeed(chorus: Float) = .8f + .4f * chorus

    override fun direct(f: MachiSceneFrame) {
        val look = f.look
        val beat = f.beat
        val d = f.env.daylight
        val night = 1 - d
        val lampFlicker = if (f.staticMode) 1f else machiFlicker(f.ambient + 4.2f, "${ctx.seed}:lamp", .45f)
        val tubeFlicker = if (f.staticMode) 1f else machiFlicker(f.ambient + .6f, "${ctx.seed}:tube", 2.2f)
        val lamp = look.streetLamps * (.75f + .25f * lampFlicker)
        val artificial = look.artificial * beat.warm
        val neon = (.25f + .75f * night) * (.85f + .15f * f.flicker)
        val chorus = f.chorus
        val bar = artificial * (1 + .1f * chorus)
        val screen = (1 - .8f * d) * (1 + .2f * chorus)
        val neonLevel = neon * beat.neonMean
        val holo = 1 - .85f * d
        val stall = .3f + .7f * look.streetLamps
        val poolsK = (1 - .85f * d) * (1 + f.thump)
        clearLights()
        point(0, (KW.BAR_X0 + KW.BAR_X1) / 2, 2.3f, (KW.BAR_BACK + KW.BAR_GLASS) / 2 + .3f, 6f, ctx.lin("barLight"), 4.2f * bar)
        point(1, KW.SCR_X, KW.SCR_Y - .6f, KW.SCR_Z + 1.6f, 6f, ctx.lin("boardLit"), 2.2f * screen)
        point(2, -2.4f, 4.3f, 1.4f, 6.5f, ctx.lin("neonPink"), 3.6f * neonLevel)
        point(3, -1.7f, 4.9f, -.9f, 5.5f, ctx.lin("neonCyan"), 2.6f * neonLevel)
        point(4, KW.HOLO_X, KW.HOLO_Y - .3f, KW.HOLO_Z + .3f, 4f, ctx.lin("holo"), 1.6f * holo)
        val bulb = street.stallBulb
        point(5, bulb[0], bulb[1] - .1f, bulb[2], 4.5f, ctx.lin("interiorLight"), 3f * stall)
        val head = street.lampHead
        spot(0, head, head[0] - .25f, 0f, head[2] + .1f, ctx.lin("lampCool"), 20f * lamp, .85f, .6f, 9f)
        val city = ctx.lin("cityGlow")
        for (k in 0 until 3) ambientLight[k] = city[k] * 1.1f * neonLevel * poolsK
        val sources = floatArrayOf(bar, neonLevel, neonLevel, holo, stall, lamp)
        pools.forEachIndexed { i, p -> poolLevel[i] = p.level * sources[i] * poolsK }
        glow["barBacklight"] = artificial * (1 + .15f * chorus)
        for (role in listOf("barStrip", "barWindow", "pendant", "shopGlow", "cafe", "pharmacy", "shopWarm", "vending")) glow[role] = artificial
        glow["jukebox"] = artificial * (.65f + .6f * f.level)
        glow["stripPink"] = neon * beat.neon(1)
        glow["stripCyan"] = neon * beat.neon(2)
        glow["tube"] = artificial * tubeFlicker * tubeFlicker
        glow["stallBulb"] = .4f + .6f * look.streetLamps
        glow["lampHead"] = .15f + .85f * look.streetLamps
        glow["holoLens"] = .4f + .6f * night
        val windows = (.28f + .6f * smoothNight(d)) * beat.warm
        KW_WINDOW_LIGHTS.indices.forEach { glow["win$it"] = windows }
        coneLevel = lamp * (1 - .6f * d)
        val glowK = 1 - .85f * d
        glowColors(ctx.lin("neonPink"), .42f * neonLevel * glowK, ctx.lin("barLight"), .36f * artificial * glowK)
        // 招牌：稳定的一组随闪烁轻轻起伏，接触不良的两组时不时暗下去
        val signChorus = f.chorusGlow
        val neonSign = look.artificial.pow(1.4f) * (1 + .1f * signChorus)
        val steady = neonSign * (.93f + .07f * f.flicker)
        fun broken(salt: String, offset: Float): Float {
            if (f.staticMode) return neonSign
            val fl = machiFlicker(f.ambient + offset, "${ctx.seed}:$salt", 1.8f)
            return neonSign * if (fl < 1f) .12f + .3f * (fl - .5f) else 1f
        }
        val levels = floatArrayOf(steady, broken("neonA", 1.3f), broken("neonB", 3.7f))
        neonSigns.forEach { (index, group, beatGroup) -> signLevel[index] = levels[group] * beat.neon(beatGroup) }
        // 全息屏：换字时撕裂一下
        holoGlitch = 0f
        if (holoSwitch < HOLO_SWITCH) {
            holoSwitch += if (f.staticMode) HOLO_SWITCH else max(f.dt, 1f / 120f)
            val t = min(1f, holoSwitch / HOLO_SWITCH)
            if (t >= .4f) holoPending?.let { holoLabel = it.first; holoText = it.second; holoPending = null; dirty += holoTex }
            holoGlitch = if (t >= 1f) 0f else sin(PIF * t)
        }
        val holoLevel = (.3f + .7f * night) * (.9f + .1f * f.flicker) * (1 + .15f * signChorus)
        signLevel[holoPanel] = holoLevel
        signLevel[holoBeam] = holoLevel
    }
}

// =============================================================================================
// 城寨招牌的画法（kowloonSignPaint.ts、hologram.ts 的 paint）

private val NEON_BACKGROUND = MachiColor.hex("#130f19")

private fun isCjk(cp: Int): Boolean {
    val s = Character.UnicodeScript.of(cp)
    return s == Character.UnicodeScript.HAN || s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA || s == Character.UnicodeScript.HANGUL
}

private fun writeKwText(c: Canvas, p: Paint, text: String, cx: Float, cy: Float, px: Float, style: KwStyle) {
    val y = machiBaseline(p, cy)
    if (style.neon) {
        p.style = Paint.Style.FILL
        p.color = style.a
        p.setShadowLayer(max(.1f, px * .25f), 0f, 0f, style.a)
        c.drawText(text, cx, y, p)
        p.clearShadowLayer()
        machiNeonText(c, p, text, cx, y, style.a, px * .07f)
        return
    }
    p.style = Paint.Style.FILL
    p.color = style.b
    c.drawText(text, cx, y, p)
}

private fun paintPanel(c: Canvas, w: Float, h: Float, style: KwStyle) {
    val unit = min(w, h)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    if (style.neon) {
        c.drawColor(NEON_BACKGROUND)
        p.style = Paint.Style.STROKE
        p.color = style.b
        p.strokeWidth = max(2f, unit * .025f)
        p.setShadowLayer(max(.1f, unit * .05f), 0f, 0f, style.b)
        val inset = unit * .06f
        c.drawRoundRect(RectF(inset, inset, w - inset, h - inset), unit * .06f, unit * .06f, p)
        return
    }
    c.drawColor(style.a)
    c.drawColor(Color.argb(41, 0, 0, 0))
    p.style = Paint.Style.STROKE
    p.color = style.b
    p.alpha = 140
    p.strokeWidth = max(2f, unit * .02f)
    val inset = unit * .05f
    c.drawRoundRect(RectF(inset, inset, w - inset, h - inset), unit * .04f, unit * .04f, p)
}

private fun paintKowloonSign(bitmap: Bitmap, font: MachiFont, text: String, vertical: Boolean, style: KwStyle, caption: String?) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    paintPanel(c, w, h, style)
    val p = font.paint(h * .5f, 800).apply { textAlign = Paint.Align.CENTER }
    val captionHeight = if (caption != null) min(w, h) * .22f else 0f
    if (vertical) {
        val compact = text.replace(Regex("\\s+"), "")
        val cps = compact.codePoints().toArray()
        val glyphs = cps.map { String(Character.toChars(it)) }
        val top = h * .07f
        val usable = h * .86f - captionHeight
        if (glyphs.isEmpty() || cps.any(::isCjk) || glyphs.size <= 7) {
            val list = if (glyphs.size > 8) glyphs.take(7) + "…" else glyphs
            val count = max(1, list.size)
            val step = usable / count
            val px = min(w * .7f, step * .86f)
            p.textSize = px
            list.forEachIndexed { i, g -> writeKwText(c, p, g, w / 2, top + step * (i + .5f), px, style) }
        } else {
            c.save()
            c.translate(w / 2, top + usable / 2)
            c.rotate(90f)
            val px = machiFitFont(p, text.trim(), usable * .94f, w * .62f)
            writeKwText(c, p, text.trim(), 0f, 0f, px, style)
            c.restore()
        }
        if (caption != null) {
            val cp = font.paint(captionHeight * .7f, 700).apply { textAlign = Paint.Align.CENTER }
            val px = machiFitFont(cp, caption, w * .84f, captionHeight * .7f)
            writeKwText(c, cp, caption, w / 2, h * .93f - captionHeight / 2, px, style)
        }
    } else {
        val px = machiFitFont(p, text, w * .84f, h * .66f)
        writeKwText(c, p, text, w / 2, h * .53f, px, style)
    }
}

private fun drawCocktail(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; this.color = color; strokeWidth = size * .07f
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        setShadowLayer(size * .18f, 0f, 0f, color)
    }
    val top = cy - size * .42f
    val path = Path().apply {
        moveTo(cx - size * .38f, top); lineTo(cx + size * .38f, top); lineTo(cx, cy + size * .05f); close()
        moveTo(cx, cy + size * .05f); lineTo(cx, cy + size * .38f)
        moveTo(cx - size * .2f, cy + size * .4f); lineTo(cx + size * .2f, cy + size * .4f)
    }
    c.drawPath(path, p)
    c.drawCircle(cx + size * .08f, top + size * .14f, size * .07f, p)
}

private fun paintKowloonBarSign(bitmap: Bitmap, font: MachiFont, title: String, neon: Int, glass: Int, mark: Int) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(NEON_BACKGROUND)
    drawCocktail(c, h * .6f, h * .5f, h * .8f, glass)
    val markWidth = h * .7f
    val markX = w - markWidth * .75f
    val markPx = h * .36f
    val mp = font.paint(markPx, 800).apply { textAlign = Paint.Align.CENTER }
    val markStyle = KwStyle(true, mark, mark)
    writeKwText(c, mp, "酒", markX, h * .29f, markPx, markStyle)
    writeKwText(c, mp, "吧", markX, h * .71f, markPx, markStyle)
    val left = h * 1.15f
    val right = markX - markWidth * .55f
    val tp = font.paint(h * .6f).apply { textAlign = Paint.Align.CENTER }
    val px = machiFitFont(tp, title, right - left, h * .6f)
    writeKwText(c, tp, title, (left + right) / 2, h * .54f, px, KwStyle(true, neon, neon))
}

/** 全息屏贴图：黑底白字（着色器只读红色通道）。 */
private fun paintKowloonHologram(bitmap: Bitmap, font: MachiFont, label: String, text: String) {
    val c = Canvas(bitmap)
    val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
    c.drawColor(Color.BLACK)
    val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textSize = h * .1f; color = Color.WHITE; alpha = 191
    }
    c.drawText("▸ $label", w * .05f, machiBaseline(lp, h * .14f), lp)
    val maxWidth = w * .88f
    var px = h * .3f
    val p = font.paint(px).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    var rows = wrapText(text, p, maxWidth, 2)
    if (rows.size > 1) {
        px = h * .28f
        p.textSize = px
        rows = wrapText(text, p, maxWidth, 2)
    }
    if (rows.size == 1) px = machiFitFont(p, rows[0], maxWidth, px)
    val center = h * .58f
    rows.forEachIndexed { i, row -> c.drawText(row, w / 2, machiBaseline(p, center + (i - (rows.size - 1) / 2f) * px * 1.18f), p) }
}
