// Ported from folia-major (AGPL-3.0, Copyright (c) 2026 chthollyphile):
// src/components/visualizer/lumiere/{text/lyricEcho.ts, credits.ts, lumiereCreditsLayer.ts}
// 背景歌词：每个词唱到时从主光束里漂下一块空心大字碎片，七秒里慢慢散开、转动、被光照亮再暗下去。
// 片尾卡：最后一句唱完后歌词淡出并虚化，换上一个独立的小场景——两束光、量角器光环与取景框线稿、浮尘，
// 中间逐字点亮曲名，上下是歌手（大写、宽字距）与专辑。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// 背景歌词碎片

private const val ECHO_LIFE = 7.0
private const val ECHO_SPEED = 0.075
private const val ECHO_BIRTH_DISTANCE = 0.08
private const val ECHO_PREPARE = 3.0
private const val ECHO_OUTLINE = 0.012
private const val ECHO_MAX_TEX = 128.0

private class EchoGlyph(val blank: Boolean, val dx: Double, val dy: Double, val speed: Double, val spin: Double, val keyword: Rgb?) {
    var offset = 0.0
    val uv = FloatArray(4)
    var cellW = 0.0
    var cellH = 0.0
}

private class EchoFragment(
    val birth: Double, val across: Double, val speed: Double, val scale: Double, val rotation: Double,
    val stretch: Double, val shear: Double, val spin: Double, val start: Int, val end: Int, val glyphs: List<EchoGlyph>,
)

private class EchoLine(val text: List<String>, val first: Int, val last: Int, val from: Double, val to: Double) {
    var texture = 0
}

internal class LEcho(
    lines: List<FxLine>,
    private val height: Double,
    private val aspect: Double,
    seed: String,
    size: Double,
    private val opacity: Double,
    wordColors: Map<String, Int>?,
    private val paint: Paint,
    private val upload: (Bitmap) -> Int,
    private val free: (Int) -> Unit,
) {
    private val fontPx = size * height
    private val fragments = ArrayList<EchoFragment>()
    private val echoLines = ArrayList<EchoLine>()

    init {
        val rng = FxRng(fxHash("$seed:echo"))
        val kw = wordColors?.takeIf { it.isNotEmpty() }
        for (line in lines) {
            val gs = lineGraphemes(line)
            val ranges = kw?.let { wordColorRanges(line.text, it) }
            val first = fragments.size
            for (word in segmentWords(line.text)) {
                if (word.blank) continue
                val end = min(word.end, gs.size)
                if (end <= word.start) continue
                val birth = gs.getOrNull(word.start)?.start ?: line.start
                val across = (rng.next() - 0.5) * 2.8
                val speed = 0.7 + rng.next() * 0.7
                val scale = 0.4 + rng.next() * 0.6
                val rotation = (rng.next() - 0.5) * 0.9
                val stretch = 0.75 + rng.next() * 0.7
                val shear = (rng.next() - 0.5) * 0.12
                val spin = (rng.next() - 0.5) * 0.08
                val glyphs = (word.start until end).map { g ->
                    val angle = rng.next() * PI * 2
                    val gSpeed = 0.3 + rng.next() * 0.9
                    val gSpin = (rng.next() - 0.5) * 0.5
                    val gr = gs[g]
                    val key = if (ranges == null || gr.text.isBlank()) null else ranges.colorAt(gr.offset, gr.offset + gr.text.length)?.let { lrgbOf(it) }
                    EchoGlyph(gr.text.isBlank(), cos(angle), sin(angle), gSpeed, gSpin, key)
                }
                fragments += EchoFragment(birth, across, speed, scale, rotation, stretch, shear, spin, word.start, end, glyphs)
            }
            if (fragments.size == first) continue
            val births = fragments.subList(first, fragments.size).map { it.birth }
            echoLines += EchoLine(gs.map { it.text }, first, fragments.size, births.min(), births.max())
        }
    }

    /** 整行按字切格子画进一张 ALPHA_8：14% 实心 + 描边（空心大字）。 */
    private fun rasterize(line: EchoLine) {
        val texPx = min(fontPx, ECHO_MAX_TEX)
        val k = texPx / fontPx
        val p = Paint(paint).apply { textSize = texPx.toFloat(); color = -1; letterSpacing = 0f }
        val fm = p.fontMetrics
        val pad = ceil(texPx * 0.25)
        val cellH = (ceil((fm.descent - fm.ascent).toDouble()) + pad * 2)
        val spacing = LETTER_SPACING * fontPx
        val widths = line.text.map { p.measureText(it).toDouble() / k }
        val offsets = DoubleArray(widths.size + 1)
        for (i in widths.indices) offsets[i + 1] = offsets[i] + widths[i] + spacing
        val cellsW = widths.map { ceil(it * k + pad * 2) }
        val atlasW = max(1, cellsW.sum().toInt())
        val bmp = Bitmap.createBitmap(atlasW, max(1, cellH.toInt()), Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val stroke = Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = (texPx * ECHO_OUTLINE).toFloat().coerceAtLeast(1f) }
        val fill = Paint(p).apply { alpha = (255 * 0.14).roundToInt() }
        val baseline = (cellH / 2 - (fm.ascent + fm.descent) / 2).toFloat()
        val cellX = DoubleArray(widths.size)
        var x = 0.0
        for (i in widths.indices) {
            cellX[i] = x
            val t = line.text[i]
            if (t.isNotBlank()) {
                c.drawText(t, (x + pad).toFloat(), baseline, fill)
                c.drawText(t, (x + pad).toFloat(), baseline, stroke)
            }
            x += cellsW[i]
        }
        for (fi in line.first until line.last) {
            val f = fragments[fi]
            val left = offsets[f.start]
            val right = offsets[f.end - 1] + widths[f.end - 1]
            val middle = (left + right) / 2
            f.glyphs.forEachIndexed { j, g ->
                val i = f.start + j
                g.offset = offsets[i] + widths[i] / 2 - middle
                g.uv[0] = (cellX[i] / atlasW).toFloat(); g.uv[1] = 0f
                g.uv[2] = ((cellX[i] + cellsW[i]) / atlasW).toFloat(); g.uv[3] = 1f
                g.cellW = cellsW[i] / k
                g.cellH = cellH / k
            }
        }
        line.texture = upload(bmp)
        bmp.recycle()
    }

    private fun release(line: EchoLine) {
        if (line.texture != 0) free(line.texture)
        line.texture = 0
    }

    fun releaseAll() = echoLines.forEach { release(it) }

    private fun prepare(time: Double) {
        var budget = 1
        for (l in echoLines) {
            if (time < l.from - ECHO_PREPARE || time > l.to + ECHO_LIFE) {
                if (l.texture != 0) release(l)
            } else if (l.texture == 0 && (time >= l.from || budget-- > 0)) rasterize(l)
        }
    }

    private val keywordCache = HashMap<Rgb, Rgb>()

    fun update(time: Double, beams: List<ResolvedBeam>, light: Rgb, intensity: Double, out: LQuads) {
        if (opacity <= 0 || intensity <= 0.001) return
        prepare(time)
        val beam = beams.firstOrNull()
        val ox = beam?.ox ?: aspect / 2
        val oy = beam?.oy ?: 0.0
        val bx = beam?.dx ?: 0.0
        val by = beam?.dy ?: 1.0
        fun halfAt(d: Double) = (if (beam != null) beam.halfWidth + d * beam.tanSpread else 0.08) + 0.04
        for (l in echoLines) {
            if (l.texture == 0) continue
            var textured = false
            for (fi in l.first until l.last) {
                val f = fragments[fi]
                val age = time - f.birth
                if (age < 0 || age > ECHO_LIFE) continue
                val presence = lsmooth(age / 0.9) * (1 - lsmooth((age - (ECHO_LIFE - 2.5)) / 2.5))
                val alpha = presence * intensity * opacity
                if (alpha <= 0.003) continue
                val distance = ECHO_BIRTH_DISTANCE + ECHO_SPEED * f.speed * age
                val across = f.across * halfAt(distance)
                val hx = (ox + bx * distance - by * across) * height
                val hy = (oy + by * distance + bx * across) * height
                val rot = f.rotation + f.spin * age
                val sx = f.scale * f.stretch
                val sy = f.scale
                val skew = f.shear * age
                // Pixi：a = cos(r)·sx，b = sin(r)·sx，c = −sin(r − skewX)·sy，d = cos(r − skewX)·sy。
                val a = cos(rot) * sx; val b = sin(rot) * sx
                val c = -sin(rot - skew) * sy; val d = cos(rot - skew) * sy
                val split = 0.05 * age.pow(1.3)
                val lit = compressLight(lightAt(beams, hx / height, hy / height))
                val glyphAlpha = (alpha * (0.05 + 0.4 * lit)).toFloat()
                if (glyphAlpha <= 0.002f) continue
                if (!textured) { out.texture(l.texture); textured = true }
                for (g in f.glyphs) {
                    if (g.blank || g.cellW <= 0) continue
                    val gx = g.offset + g.dx * fontPx * split * g.speed
                    val gy = g.dy * fontPx * split * g.speed
                    val gr = g.spin * split * 4
                    val gc = cos(gr); val gs = sin(gr)
                    val hw = g.cellW / 2; val hh = g.cellH / 2
                    val col = g.keyword?.let { kw -> keywordCache.getOrPut(kw) { keywordLight(light, kw, 0.3) } } ?: light
                    fun px(lx: Double, ly: Double): Float {
                        val x0 = gx + lx * gc - ly * gs; val y0 = gy + lx * gs + ly * gc
                        return (hx + a * x0 + c * y0).toFloat()
                    }
                    fun py(lx: Double, ly: Double): Float {
                        val x0 = gx + lx * gc - ly * gs; val y0 = gy + lx * gs + ly * gc
                        return (hy + b * x0 + d * y0).toFloat()
                    }
                    out.quad4(
                        px(-hw, -hh), py(-hw, -hh), px(hw, -hh), py(hw, -hh),
                        px(hw, hh), py(hw, hh), px(-hw, hh), py(-hw, hh),
                        g.uv, col[0].toFloat(), col[1].toFloat(), col[2].toFloat(), glyphAlpha,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 片尾卡

private const val CREDITS_TITLE_START = 1.5
private const val CREDITS_TITLE_SPAN = 2.4
private const val CREDITS_TITLE_STEP = 0.14

/** 片尾帧：歌词淡出（alpha、模糊 CSS 像素）与海报淡入（alpha、缩放）。 */
internal class LCreditsFrame(val active: Boolean, val lyricAlpha: Double, val lyricBlur: Double, val posterAlpha: Double, val posterScale: Double)

internal val LCREDITS_INACTIVE = LCreditsFrame(false, 1.0, 0.0, 0.0, 1.0)

internal fun lumiereCreditsFrame(time: Double, finalEnd: Double): LCreditsFrame {
    val elapsed = time - finalEnd
    if (elapsed <= 0) return LCreditsFrame(false, 1.0, 0.0, 0.0, 0.985)
    val exit = lsmooth(elapsed / 1.6)
    val enter = lsmooth((elapsed - 0.5) / 1.4)
    return LCreditsFrame(true, 1 - exit, exit * 10, enter, 0.985 + 0.015 * enter)
}

internal fun hasLumiereCredits(song: FxSong) =
    !song.title.isNullOrBlank() || !song.artist.isNullOrBlank() || !song.album.isNullOrBlank()

/** 渲染器画一个场景要的东西（正片段落与片尾卡共用）。 */
internal abstract class LSceneBase {
    val camera = LCamera()
    var beams: List<ResolvedBeam> = emptyList(); protected set
    abstract val rig: LightRig
    var fogScale = 1.0; protected set
    var glareScale = 1.0; protected set
    abstract val light: Rgb
    /** 干涉光避让的文字区（高度单位，x 未乘 aspect）。 */
    abstract val shield: RegionSpec
    val graphics = LQuads()
    val bursts = LQuads()
    val layers = LWindowLayers(LQuads(), LQuads(), LQuads(), LQuads(), LQuads())
    val front = LQuads()
    abstract fun release()
}

private val CREDITS_SHIELD = RegionSpec(0.5, 0.49, 0.6, 0.2)

internal class LCreditsScene(
    env: FxEnv,
    private val W: Double,
    private val H: Double,
    private val css: Double,
    band: LBand,
    private val textOnly: Boolean,
    atlas: Int,
    private val upload: (Bitmap) -> Int,
    private val free: (Int) -> Unit,
) : LSceneBase() {
    private val t = env.tuning
    private val aspect = W / H
    private val palette = resolveLumierePalette(env.theme, t.float("themeColorMix").toDouble())
    override val light: Rgb = palette.light
    override val shield = CREDITS_SHIELD
    override val rig = LightRig(
        beams = listOf(
            SHAFT.copy(spread = 0.1, width = 0.06, length = 0.9, intensity = 0.85),
            SHAFT.copy(spread = 0.3, width = 0.1, length = 0.6, softness = 0.9, intensity = 0.22, streaks = 0.85, streakFreq = 26.0, core = 0.3),
        ),
        fog = FOG.copy(density = 0.9),
        glare = GLARE.copy(intensity = 0.8),
    )
    private val atlasTex = atlas
    private val lightIntensity = t.float("lightIntensity").toDouble()
    private val fogDensity = t.float("fogDensity").toDouble()
    private val unlitOpacity = t.float("unlitOpacity").toDouble()
    private val hideTrails = t.bool("hideTrails")
    private val lineArtOn = t.bool("lineArt")
    private val art = run {
        val rng = FxRng(fxHash("lumiere:credits"))
        LLineArt(mergeArt(
            protractorHalo(cx = aspect * 0.5, cy = 0.03, radius = 0.3, alpha = 0.55),
            viewfinderFrame(aspect, 0.16, 0.27, 0.84, 0.7, delay = 0.1, alpha = 0.32),
            scatteredSparks(aspect, 14, { rng.next() }, delay = 0.3),
        ), H)
    }
    private val motes = LMotes(W, H, "lumiere:credits:motes", MOTES, (MOTES.count * t.float("moteAmount")).roundToInt(), LAtlas.DOT)
    private val title = env.song.title?.trim().orEmpty()
    private val window: LumiereWindow? = if (title.isEmpty()) null else {
        val chars = splitGraphemes(title)
        val step = min(CREDITS_TITLE_STEP, CREDITS_TITLE_SPAN / max(chars.size, 1))
        val words = chars.mapIndexed { i, ch -> FxWord(ch, CREDITS_TITLE_START + i * step, CREDITS_TITLE_START + (i + 1) * step) }
        val line = FxLine(0, title, CREDITS_TITLE_START, CREDITS_TITLE_START + step * chars.size + 0.6, words)
        LumiereWindow(
            lines = listOf(line),
            height = H,
            band = band,
            region = LRegion(0.5 * aspect, 0.49, 0.6 * aspect, 0.2),
            heroPx = 0.1 * H * env.fontScale,
            neighbors = 1,
            typographyOf = { TYPO_HORIZONTAL },
            decayStrength = 0.0,
            decayDelay = 1.0,
            alwaysFly = false,
            seed = "lumiere:credits:title",
            paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = FxFonts.typeface(env.theme.fontStyle, env.theme.fontWeight) },
            wordColors = null,
            litColor = palette.lit,
            css = css,
            atlasTexture = atlas,
            upload = upload,
            free = free,
        )
    }

    private class Detail(val texture: Int, val w: Double, val h: Double, val y: Double, val color: Rgb, val delay: Double)

    private val details: List<Detail> = run {
        val artist = env.song.artist?.trim().orEmpty()
        val album = env.song.album?.trim().orEmpty()
        val size = max(13 * css, H * 0.028)
        val titleDelay = if (title.isNotEmpty()) CREDITS_TITLE_START + min(CREDITS_TITLE_SPAN, CREDITS_TITLE_STEP * splitGraphemes(title).size) - 0.6 else 0.0
        val typeface = FxFonts.typeface(env.theme.fontStyle, env.theme.fontWeight)
        listOfNotNull(
            if (artist.isNotEmpty()) Triple(artist.uppercase(), doubleArrayOf(0.35, size, 0.32, 0.9), palette.lit) else null,
            if (album.isNotEmpty()) Triple(album, doubleArrayOf(0.65, size * 0.85, 0.16, 1.2), palette.unlit) else null,
        ).map { (text, spec, color) ->
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                textSize = spec[1].toFloat()
                letterSpacing = spec[2].toFloat()
                this.color = -1
            }
            val wrap = max(1, (W * 0.6).toInt())
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, wrap).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build()
            val pad = 4
            val bmp = Bitmap.createBitmap(wrap + pad * 2, max(1, layout.height + pad * 2), Bitmap.Config.ALPHA_8)
            val c = Canvas(bmp)
            c.translate(pad.toFloat(), pad.toFloat())
            layout.draw(c)
            val tex = upload(bmp)
            val d = Detail(tex, bmp.width.toDouble(), bmp.height.toDouble(), spec[0] * H, color, spec[3] + titleDelay)
            bmp.recycle()
            d
        }
    }

    fun update(elapsed: Double) {
        val time = max(0.0, elapsed)
        val rise = lsmooth((time - 0.6) / 1.6)
        val ignite = if (time >= 0.9) 1.2 * exp(-(time - 0.9) / 0.4) else 0.0
        beams = resolveBeams(rig, time, aspect, rise * lightIntensity, 0.0, light, time)
        fogScale = fogDensity
        glareScale = rise * lightIntensity * (1 + ignite)
        graphics.clear(); graphics.texture(atlasTex)
        if (!textOnly) {
            val draw = (time - 0.8) / 3.6
            if (lineArtOn && draw > 0) art.update(time, draw, lsmooth((time - 0.8) / 1.2), beams, light, graphics)
            motes.update(time, beams, light, rise, graphics)
        }
        layers.spots.clear(); layers.tracks.clear(); layers.halos.clear(); layers.glyphs.clear(); layers.stars.clear()
        window?.update(LWindowFrame(time, beams, palette.lit, palette.unlit, unlitOpacity, lsmooth((time - 0.4) / 0.8), hideTrails), layers)
        // 歌手 / 专辑在文字组里（跟曲名一起带辉光），压在曲名之上。
        for (d in details) {
            val a = lsmooth((time - d.delay) / 1.4) * 0.9
            if (a <= 0.003) continue
            layers.stars.texture(d.texture)
            layers.stars.quad((W / 2).toFloat(), d.y.toFloat(), d.w.toFloat(), d.h.toFloat(), .5f, .5f, 0f, FULL_UV,
                d.color[0].toFloat(), d.color[1].toFloat(), d.color[2].toFloat(), a.toFloat())
        }
    }

    override fun release() {
        window?.releaseAll()
        for (d in details) free(d.texture)
    }
}

private val FULL_UV = floatArrayOf(0f, 0f, 1f, 1f)
