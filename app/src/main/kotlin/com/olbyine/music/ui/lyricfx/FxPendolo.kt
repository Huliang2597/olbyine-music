// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 时计（pendolo/VisualizerPendolo.tsx + pendoloClockworkDraw2d.ts）：轮心在屏幕左缘的一圈机芯，
// 歌词沿外圈弧线排开，换行时整圈擒纵弹簧一格格推过去；焦点句逐字扫色，合唱句加光晕。
// 表盘倾斜、轮心视角（句子立起来）、分层视差用 Canvas 的透视矩阵画（pendoloDialProjection.ts 的同一套 3×3 矩阵）；
// 鼓点特效（冲击波透镜、宝石闪光、刻度环点亮、火花、轻震、光环）按 2D 回退路径画，拍点取播放器的实时节拍；
// 上下拖动翻看前后的句子，停手 2.5 秒回到当前句。
package com.olbyine.music.ui.lyricfx

import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal val PendoloStyle = FxStyle(
    id = "pendolo",
    label = "时计",
    description = "封面嵌进钟表盘，歌词沿弧线随擒纵一格格推过；上下拖动翻看前后的句子",
    order = 100,
    previewSeed = "pendolo",
    glyph = FxGlyphs.PENDOLO,
    settings = listOf(
        FxSettingGroup("轮盘", listOf(
            FxSetting.Slider("wheelCenterX", "轮盘水平位置", 0f, -.2f, .4f, .01f, hint = "0 = 左边缘（镜像时为右边缘）"),
            FxSetting.Slider("arcRadius", "轮盘半径", .42f, .25f, .8f, .01f),
            FxSetting.Slider("arcAngleDeg", "弧度角度", 100f, 40f, 160f, 5f, { "${it.toInt()}°" }),
            FxSetting.Slider("tickSnappiness", "擒纵咬合力度", 2f, .5f, 2f, .1f),
            FxSetting.Slider("activeScale", "聚焦句缩放", 1.25f, 1f, 1.6f, .05f),
        )),
        FxSettingGroup("视角", listOf(
            FxSetting.Slider("tiltDeg", "表盘倾斜", 0f, -70f, 70f, 1f, { "${it.roundToInt()}°" }),
            FxSetting.Slider("tiltAxisDeg", "倾斜轴方向", 0f, -90f, 90f, 1f, { "${it.roundToInt()}°" }, hint = "0 = 水平"),
            FxSetting.Toggle("hubView", "轮心视角（顺着刻度针看）", false,
                hint = "相机在轮心后上方，顺着刻度针看向焦点句，句子立起来；打开时不用表盘倾斜"),
            FxSetting.Slider("hubViewHeight", "视角高度", 1.4f, .4f, 3f, .05f, { "%.2f".format(it) }),
            FxSetting.Slider("hubViewBack", "视角后退距离", 1.2f, .2f, 3f, .05f, { "%.2f".format(it) }),
            FxSetting.Slider("parallaxDepth", "分层视差", 1f, 0f, 2f, .05f, { "%.2f".format(it) },
                hint = "倾斜或轮心视角时生效：齿轮、摆轮和歌词各自浮在表盘上方不同高度"),
        )),
        FxSettingGroup("装饰", listOf(
            FxSetting.Choice("showGearDecor", "机械齿轮饰线", "subtle", listOf("none" to "关闭", "subtle" to "低调", "full" to "完整")),
            FxSetting.Toggle("showCenterGradient", "齿轮中央深色渐变", true),
            FxSetting.Toggle("showCoverOnWatchFace", "表盘显示专辑封面", false),
            FxSetting.Toggle("enableLineGlow", "线条发光效果", false),
            FxSetting.Toggle("mirrorLayout", "歌词左右镜像", false),
            FxSetting.Toggle("beatFx", "鼓点特效", true,
                hint = "随拍从轮心推出一圈冲击波，宝石闪光、刻度环点亮；重拍迸出火花，机芯轻轻一震"),
        )),
    ),
    quickControls = listOf("showCoverOnWatchFace", "showGearDecor"),
    ownsSubtitle = true,
    seeksOnLineTap = true,
    create = ::PendoloRenderer,
)

// ---------------------------------------------------------------------------------------------

/** pendoloMotionProfile.ts：按主题动感强度放大 / 收敛摆轮、擒纵和合唱光晕。 */
private class PendoloProfile(
    val balanceSpeed: Float,
    val balanceAmp: Float,
    val bassResponse: Float,
    val escSpring: Float,
    val escDamping: Float,
    val haloOpacity: Float,
    val haloScale: Float,
    val glow: Float,
    val transition: Float,
)

private fun pendoloProfile(intensity: FxIntensity) = when (intensity) {
    FxIntensity.CALM -> PendoloProfile(.72f, .58f, .62f, .72f, 1.2f, .22f, 1.012f, .72f, .52f)
    FxIntensity.CHAOTIC -> PendoloProfile(1.3f, 1.42f, 1.38f, 1.3f, .84f, .5f, 1.045f, 1.42f, .3f)
    else -> PendoloProfile(1f, 1f, 1f, 1f, 1f, .34f, 1.026f, 1f, .42f)
}

/** 焦点句的一行：字素区间和每个字素左缘的位置（offsets 比字素多一个，末尾是行宽）。 */
private class PendoloRow(val text: String, val g0: Int, val g1: Int, val offsets: FloatArray) {
    val width get() = offsets.last()
}

private class PendoloTrack(val rows: List<String>, val widths: FloatArray, val paint: Paint, val lh: Float, val gap: Float, val color: Int) {
    val height get() = gap + rows.size * lh
}

private class PendoloBlock(
    val rows: List<PendoloRow>?,      // 焦点句：逐字素排的行
    val plain: List<String>?,         // 非焦点句：普通折行
    val plainWidths: FloatArray?,
    val paint: Paint,
    val lh: Float,
    val tracks: List<PendoloTrack>,
    val graphemes: List<FxGrapheme>,
    val wordColors: IntArray,         // 0 = 没有关键字颜色
) {
    val mainRows get() = rows?.size ?: plain!!.size
    val mainHeight get() = mainRows * lh
    val height get() = mainHeight + tracks.sumOf { it.height.toDouble() }.toFloat()
    val width: Float get() {
        var w = 0f
        rows?.forEach { w = max(w, it.width) }
        plainWidths?.forEach { w = max(w, it) }
        tracks.forEach { tr -> tr.widths.forEach { w = max(w, it) } }
        return w
    }
}

private class PendoloItem(val index: Int, val angleRad: Float, val x: Float, val y: Float, val active: Boolean, val distance: Float, val alpha: Float, val scale: Float)

private class PendoloRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val t = env.tuning
    private val mirrored = t.bool("mirrorLayout")
    private val side = if (mirrored) -1f else 1f
    private val profile = pendoloProfile(theme.intensity)

    private val w = env.width.toFloat()
    private val h = env.height.toFloat()
    private val unit = min(w, h)
    private val wheelX = t.float("wheelCenterX").coerceIn(-.2f, .4f)
    private val cx = if (mirrored) w * (1 - wheelX) else w * wheelX
    private val cy = h * .5f
    private val baseR = unit * t.float("arcRadius").coerceIn(.25f, .8f)
    private val ringR = baseR + unit * .06f
    private val angleStep = degToRad(t.float("arcAngleDeg").coerceIn(40f, 160f)) / 8f
    private val snap = t.float("tickSnappiness").coerceIn(.5f, 2f)
    private val activeScale = t.float("activeScale").coerceIn(1f, 1.6f)
    private val decor = t.string("showGearDecor").ifEmpty { "subtle" }
    private val showGradient = t.bool("showCenterGradient")
    private val showCover = t.bool("showCoverOnWatchFace")
    private val lineGlow = t.bool("enableLineGlow")

    // ---- 视角（pendoloDialProjection.ts）：以轮心为原点的射影矩阵，各层按高度再抬一点 ----
    private val hubView = t.bool("hubView")
    private val parallax = t.float("parallaxDepth").coerceIn(0f, 2f)
    private val hubCamH = baseR * max(t.float("hubViewHeight").coerceIn(.4f, 3f), PENDOLO_ICON_H * parallax + .15f)
    private val hubCamBack = baseR * t.float("hubViewBack").coerceIn(.2f, 3f)
    private val proj: PendoloProj =
        if (hubView) pendoloHubProj(hubCamH, hubCamBack, ringR, side, cx, cy, w, h)
        else pendoloTiltProj(t.float("tiltDeg"), t.float("tiltAxisDeg"), w, h)
    private val parallaxPx = if (proj.flat) 0f else parallax * baseR
    private val layerProjs = HashMap<Float, PendoloProj>()
    private val layerMats = HashMap<Float, Matrix>()
    private fun layerProj(height: Float) = layerProjs.getOrPut(height) { pendoloLayerProj(proj, height * parallaxPx) }
    private fun layerMat(height: Float): Matrix? =
        if (proj.flat) null else layerMats.getOrPut(height) { layerProj(height).toMatrix(cx, cy) }
    /** 轮心视角下句子立起来：横向朝相机的右手，绕底边往后仰 atan2(D', H)。 */
    private val standLyrics = hubView
    private val standTilt = -atan2(ringR + hubCamBack, hubCamH)
    private val standVals = FloatArray(9)
    /** 轮心视角：相机后面的东西不画（w 太小的那半边裁掉）。 */
    private val frontW = proj.m[8] * .08f

    // ---- 分层绘制的状态：当前一遍的冲击波切片（裁剪圆环、放大）与提亮 ----
    private var partBase = 0
    private var clipR0 = 0f
    private var clipR1 = 0f
    private var clipOutside = false
    private var lensScale = 1f
    private var litA = 0f
    private var litT = 0f
    private val ringPath = Path().apply { fillType = Path.FillType.EVEN_ODD }

    // ---- 鼓点特效（pendoloBeatFx.ts） ----
    private val beatOn = t.bool("beatFx") && !env.preview && !env.reduceMotion
    private val beatColor = pendoloBeatColor(theme.accent)
    private val waveReach = hypot(max(cx, w - cx), max(cy, h - cy)) * 1.05f
    private var lastRawBeat = 0f
    private var lastOnset = -9.0
    private var beatPeriod = .5f
    private var waveStart = -1.0
    private var waveDuration = PENDOLO_WAVE_SECONDS
    private var waveGain = 0f
    private var wavePunch = 0f
    private var waveDials = 0
    private var jewelFlare = 0f
    private var smallFlare = 0f
    private var tickLight = 0f
    private var outerLight = 0f
    private var shake = 0f
    private var shakeX = 0f
    private var shakeY = 0f
    private val sparks = FloatArray(PENDOLO_MAX_SPARKS * 6)
    private var sparkCursor = 0
    private var sparksAlive = false
    private val rnd = kotlin.random.Random(env.song.seed.hashCode())
    private val fxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT; blendMode = BlendMode.PLUS
    }
    private val fxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; blendMode = BlendMode.PLUS }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = BlendMode.PLUS
        shader = RadialGradient(
            cx, cy, waveReach,
            intArrayOf(withAlpha(beatColor, 0f), withAlpha(beatColor, 0f), withAlpha(beatColor, .45f * .15f), withAlpha(beatColor, .45f), withAlpha(beatColor, 0f)),
            floatArrayOf(0f, .45f, .65f, .88f, 1f), Shader.TileMode.CLAMP,
        )
    }

    // ---- 手动翻看（上下拖动，PENDOLO_TOUCH_STEP_PX 一格，停手 2.5 秒回去） ----
    private var dragPending = 0f
    private var dragTouched = false
    private var manualAnchor = -1
    private var manualAt = 0.0
    private var dragAcc = 0f
    private var dragDir = 0
    private var pendingSeek = -1

    private val textWidth = max(
        140f * css,
        min(w * .46f, if (mirrored) cx - baseR - 48f * css else w - (cx + baseR) - 48f * css),
    )

    private val fontScale = env.fontScale
    private val focalFs = (28f * fontScale).roundToInt() * css
    private val idleFs = (22f * fontScale).roundToInt() * css
    private val focalPaint = fxTextPaint(theme, focalFs)
    private val idlePaint = fxTextPaint(theme, idleFs).apply { letterSpacing = .01f }
    private val trackPaints = HashMap<Int, Paint>()

    // ---- 机芯 ----
    private val m = if (decor == "full") 1f else .6f
    private val primary = theme.primary
    private val accent = theme.accent
    private val primaryA10 = withAlpha(primary, .10f * m)
    private val primaryA15 = withAlpha(primary, .15f * m)
    private val accentA35 = withAlpha(accent, .35f * m)
    private val gearPrimary = withAlpha(primary, .42f * m)
    private val gearPrimarySubtle = withAlpha(primary, .32f * m)
    private val gearAccent = withAlpha(accent, .58f * m)
    private val gearAccentStrong = withAlpha(accent, .72f * m)
    private val planetGear = withAlpha(primary, .24f * m)
    private val jewelFill = withAlpha(accent, .28f * m)
    private val jewelStroke = withAlpha(accent, .65f * m)
    private val mainGearFill = withAlpha(accent, .08f * m)
    private val balanceGearFill = withAlpha(accent, .10f * m)
    private val secondGearFill = withAlpha(accent, .06f * m)
    private val bevelRing = withAlpha(primary, .18f * m)
    private val rivetStroke = withAlpha(primary, .25f * m)
    private val guillocheAlt = withAlpha(primary, .07f * m)
    private val genevaAlt = withAlpha(primary, .06f * m)
    private val idlerStroke = withAlpha(primary, .28f * m)
    private val idlerInner = withAlpha(primary, .18f * m)
    private val hairspringColor = withAlpha(accent, .30f * m)

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gearPaths = HashMap<String, Path>()
    private val hairspring: Path by lazy { buildHairspring(balanceR * .56f, balanceR * .88f, 3.5f) }

    private val balanceCx = cx + baseR * .2f
    private val balanceCy = cy - baseR * .75f
    private val balanceR = baseR * .28f
    private val transCx = cx + baseR * .32f
    private val transCy = cy + baseR * .78f
    private val transR = baseR * .34f
    private val secondCx = cx + baseR * .68f
    private val secondCy = cy + baseR * .76f
    private val secondR = baseR * .16f
    private val idlerCx = (transCx + secondCx) * .5f + baseR * .04f
    private val idlerCy = (transCy + secondCy) * .5f - baseR * .02f
    private val idlerR = baseR * .08f
    private val focalAxisEnd = ringR - max(14f * css, baseR * .025f)
    private val orbitR = baseR * .52f
    private val planetR = baseR * .16f
    private val coverR = baseR * .88f
    private val gradientR = baseR * 1.65f

    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx, cy, gradientR,
            intArrayOf(withAlpha(theme.background, .72f), withAlpha(theme.background, .52f), withAlpha(theme.background, .2f), withAlpha(theme.background, 0f)),
            floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP,
        )
    }
    private val coverPaint: Paint? = env.song.cover?.takeIf { showCover }?.let { bmp ->
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(coverR * 2 / bmp.width, coverR * 2 / bmp.height)
                    postTranslate(cx - coverR, cy - coverR)
                })
            }
            alpha = (255 * .42f * m).roundToInt()
        }
    }
    private val starPath: Path by lazy { buildStar(max(14f * css, baseR * .13f)) }

    // ---- 运动状态 ----
    private var lastWall = Double.NaN
    private var tick = Float.NaN
    private var tickV = 0f
    private var tickTarget = Float.NaN
    private var phase = 0f
    private var smoothedBass = .15f
    private var secondElapsed = 0f
    private var secondStep = 0
    private var secondAngle = 0f
    private var secondV = 0f
    private var chorusLine = -1
    private var chorusMix = 0f

    private val blocks = HashMap<Long, PendoloBlock>()
    private val reserved = HashMap<Int, Float>()
    private val graphemeCache = HashMap<Int, List<FxGrapheme>>()
    private val colorCache = HashMap<Int, IntArray>()
    private val hits = ArrayList<Triple<Matrix, RectF, Int>>()
    private val tmpPts = FloatArray(2)

    override val animatesWhenPaused get() = true

    override val takesDrag: Boolean get() = !env.preview && env.lines.isNotEmpty()

    override fun onDrag(dx: Float, dy: Float, zoom: Float, panX: Float, panY: Float) {
        // 手指往上推 = 往后翻
        dragPending -= dy / css
        dragTouched = true
    }

    override fun onDragEnd() { dragTouched = true }

    // ------------------------------------------------------------------------------------------
    // 文字排版

    private fun trackPaint(px: Float, weight: Int): Paint =
        trackPaints.getOrPut(px.roundToInt() * 1000 + weight) { fxTextPaint(theme, px, weight).apply { letterSpacing = .01f } }

    private fun subtitleTexts(line: FxLine): List<String> {
        val mode = env.subtitleMode
        val out = ArrayList<String>(2)
        if (mode == FxSubtitleMode.TRANSLATION || mode == FxSubtitleMode.BOTH) line.translation?.trim()?.takeIf(::hasReadableText)?.let { out += it }
        if (mode == FxSubtitleMode.ROMANIZATION || mode == FxSubtitleMode.BOTH) line.romanization?.trim()?.takeIf(::hasReadableText)?.let { out += it }
        return out
    }

    private fun buildTracks(line: FxLine, focal: Boolean, maxWidth: Float): List<PendoloTrack> {
        val base = (if (focal) 16f else 12f) * fontScale
        return subtitleTexts(line).mapIndexed { i, text ->
            val secondary = i > 0
            val px = (if (secondary) base * .88f else base).roundToInt().toFloat()
            val paint = trackPaint(px * css, if (secondary) 400 else 500)
            val rows = wrapText(text, paint, maxWidth)
            val color = if (focal) theme.secondary else mulAlpha(theme.secondary, .6f)
            PendoloTrack(
                rows, FloatArray(rows.size) { paint.measureText(rows[it]) }, paint,
                px * 1.5f * css, .25f * px * css,
                if (secondary) mulAlpha(color, .82f) else color,
            )
        }
    }

    private fun graphemesOf(line: FxLine) = graphemeCache.getOrPut(line.index) { lineGraphemes(line) }

    private fun wordColorsOf(line: FxLine, gs: List<FxGrapheme>) = colorCache.getOrPut(line.index) {
        if (theme.wordColors.isEmpty()) IntArray(gs.size) else {
            val ranges = wordColorRanges(line.text, theme.wordColors)
            IntArray(gs.size) { ranges.colorAt(gs[it].offset, gs[it].offset + gs[it].text.length) ?: 0 }
        }
    }

    /** 焦点句逐字素折行（拉丁文尽量在空格处断）；每行记下字素左缘，扫色按它走。 */
    private fun wrapGraphemes(gs: List<FxGrapheme>, paint: Paint, maxWidth: Float): List<PendoloRow> {
        val rows = ArrayList<PendoloRow>()
        val widths = FloatArray(gs.size) { paint.measureText(gs[it].text) }
        var start = 0
        while (start < gs.size) {
            // 行首的空格不占位
            while (start < gs.size && gs[start].text.isBlank() && rows.isNotEmpty()) start++
            if (start >= gs.size) break
            var end = start
            var acc = 0f
            var lastSpace = -1
            while (end < gs.size) {
                val gw = widths[end]
                if (acc + gw > maxWidth && end > start) break
                if (gs[end].text.isBlank()) lastSpace = end
                acc += gw; end++
            }
            if (end < gs.size && lastSpace > start && !isCjk(gs[end].text)) end = lastSpace + 1
            val sb = StringBuilder()
            for (k in start until end) sb.append(gs[k].text)
            val text = sb.toString()
            val offsets = FloatArray(end - start + 1)
            val prefix = StringBuilder()
            for (k in start until end) {
                prefix.append(gs[k].text)
                offsets[k - start + 1] = paint.measureText(prefix, 0, prefix.length)
            }
            rows += PendoloRow(text, start, end, offsets)
            start = end
        }
        return rows
    }

    private fun blockFor(line: FxLine, focal: Boolean, scale: Float): PendoloBlock {
        val key = (line.index.toLong() shl 20) or (if (focal) 1L shl 19 else 0L) or (scale * 1000).roundToInt().toLong()
        blocks[key]?.let { return it }
        if (blocks.size > 160) blocks.clear()
        val maxWidth = textWidth / scale
        val gs = graphemesOf(line)
        val block = if (focal) {
            PendoloBlock(
                wrapGraphemes(gs, focalPaint, maxWidth), null, null, focalPaint,
                (28f * fontScale).roundToInt().let { (it * 1.2f).roundToInt() } * css,
                buildTracks(line, true, maxWidth), gs, wordColorsOf(line, gs),
            )
        } else {
            val plain = wrapText(line.text, idlePaint, maxWidth)
            PendoloBlock(
                null, plain, FloatArray(plain.size) { idlePaint.measureText(plain[it]) }, idlePaint,
                idleFs * 1.25f,  // CSS 默认 line-height: normal ≈ 1.2–1.3
                buildTracks(line, false, maxWidth), gs, IntArray(0),
            )
        }
        blocks[key] = block
        return block
    }

    /** 轮盘排布时为每行预留的高度：总按聚焦状态量（再乘聚焦缩放），换焦点时不会叠住。 */
    private fun reservedHeight(i: Int): Float = reserved.getOrPut(i) {
        blockFor(env.lines[i], true, activeScale).height * activeScale
    }

    // ------------------------------------------------------------------------------------------
    // 轮盘排布（calculatePendoloWheelLayout）

    private fun targetIndex(frame: FxFrame): Float {
        val lines = env.lines
        if (lines.isEmpty()) return 0f
        if (manualAnchor >= 0) return manualAnchor.coerceIn(0, lines.size - 1).toFloat()
        val li = frame.lineIndex
        if (li in lines.indices) return li.toFloat()
        val time = frame.time
        if (time < lines[0].start) return -1f
        if (time > lines.last().renderEnd) return lines.size.toFloat()
        var last = 0
        for (k in lines.indices) if (lines[k].start <= time) last = k else break
        return last + .5f
    }

    private fun layoutItems(target: Float): List<PendoloItem> {
        val lines = env.lines
        if (lines.isEmpty()) return emptyList()
        val isInt = target == floor(target)
        val activeIndex = if (isInt && target >= 0 && target < lines.size) target.toInt() else -1
        val centerRef = floor(if (target >= 0) target else 0f).toInt().coerceIn(0, lines.size - 1)
        val ws = max(0, centerRef - 8)
        val we = min(lines.size - 1, centerRef + 8)
        val angles = HashMap<Int, Float>()
        if (isInt && target.toInt() in ws..we) {
            val a = target.toInt()
            angles[a] = 0f
            for (i in a + 1..we) {
                val sp = max(angleStep, (reservedHeight(i - 1) + reservedHeight(i) + 24f * css) / (2 * ringR))
                angles[i] = angles[i - 1]!! + sp
            }
            for (i in a - 1 downTo ws) {
                val sp = max(angleStep, (reservedHeight(i + 1) + reservedHeight(i) + 24f * css) / (2 * ringR))
                angles[i] = angles[i + 1]!! - sp
            }
        }
        val out = ArrayList<PendoloItem>(we - ws + 1)
        for (i in ws..we) {
            val d = i - target
            val ang = angles[i] ?: (d * angleStep)
            if (abs(ang) >= PI.toFloat() / 2) continue
            val x = cx + side * ringR * cos(ang)
            val y = cy + ringR * sin(ang)
            val ad = abs(d)
            val alpha = max(.12f, cos(ang * .75f).pow(2.5f) * (1 - ad * .18f))
            val active = i == activeIndex
            out += PendoloItem(i, ang, x, y, active, ad, alpha, if (active) activeScale else max(.7f, 1 - ad * .08f))
        }
        return out
    }

    // ------------------------------------------------------------------------------------------

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val wall = frame.wallTime
        val dt = if (lastWall.isNaN()) 0f else (wall - lastWall).toFloat().coerceIn(0f, .05f)
        lastWall = wall
        stepManual(frame, wall)
        val target = targetIndex(frame)
        stepTick(target, dt)
        stepClockwork(dt, frame.audio.bass, frame.paused || env.reduceMotion)
        stepBeat(frame, dt, wall)
        val wave = currentWave(wall)
        if (wave != null) lightDials(wave)

        // 光环在机芯和歌词下面，也不跟着震
        canvas.save()
        canvas.translate(shakeX, shakeY)
        drawBackdrop(canvas)
        canvas.restore()
        if (wave != null) drawWaveHalo(canvas, wave, wall)
        canvas.save()
        canvas.translate(shakeX, shakeY)
        drawClockwork(canvas, wave)
        drawBeatOverlay(canvas)
        drawLyrics(canvas, frame, target, dt, wave)
        canvas.restore()
    }

    /** 拖动换算成一格格的翻看（VisualizerPendolo 的 touch 处理），停手 2.5 秒回到当前句。 */
    private fun stepManual(frame: FxFrame, wall: Double) {
        val lines = env.lines
        if (lines.isEmpty()) { manualAnchor = -1; return }
        if (dragTouched) {
            dragTouched = false
            val d = dragPending
            dragPending = 0f
            if (manualAnchor < 0) {
                manualAnchor = floor(targetIndex(frame).coerceIn(0f, (lines.size - 1).toFloat())).toInt()
            }
            val dir = if (abs(d) < 1f) 0 else if (d > 0f) 1 else -1
            if (dir != 0 && dragDir != 0 && dir != dragDir) dragAcc = 0f
            if (dir != 0) dragDir = dir
            dragAcc += d
            val steps = (dragAcc / 60f).toInt().coerceIn(-5, 5)
            if (steps != 0) {
                dragAcc = 0f
                manualAnchor = (manualAnchor + steps).coerceIn(0, lines.size - 1)
            }
            manualAt = wall
        }
        if (pendingSeek >= 0 && frame.lineIndex == pendingSeek) { pendingSeek = -1; manualAnchor = -1 }
        if (manualAnchor >= 0 && pendingSeek < 0 && wall - manualAt > 2.5) {
            manualAnchor = -1; dragAcc = 0f; dragDir = 0
        }
    }

    /** useSpring(targetLineIndex)：质量 .8 的弹簧，换行时从当前位置推向新行。 */
    private fun stepTick(target: Float, dt: Float) {
        if (tick.isNaN() || env.preview || env.reduceMotion || abs(target - tick) > 16f) {
            tick = target; tickV = 0f; tickTarget = target; return
        }
        tickTarget = target
        val k = 180f * snap * profile.escSpring
        val mass = .8f
        // 阻尼不低于临界值，转到新行不冲过头
        val c = max((18f + 4f / max(.5f, snap)) * profile.escDamping, 2f * kotlin.math.sqrt(k * mass))
        var left = dt
        while (left > 0f) {
            val h = min(left, 1f / 240f)
            val a = (-k * (tick - target) - c * tickV) / mass
            tickV += a * h
            tick += tickV * h
            left -= h
        }
        if (abs(tick - target) < 1e-4f && abs(tickV) < 1e-3f) { tick = target; tickV = 0f }
    }

    /** stepPendoloClockworkMotion 的无鼓点分支：摆轮随低音加速，秒轮每秒咬一齿。 */
    private fun stepClockwork(dt: Float, rawBass: Float, paused: Boolean) {
        val bassIn = (if (rawBass > 1f) rawBass / 255f else rawBass).coerceIn(0f, 1f)
        smoothedBass += (bassIn - smoothedBass) * min(.24f, .12f * profile.bassResponse)
        if (paused) return
        phase += dt * (2.8f + smoothedBass * 3.5f * profile.bassResponse) * profile.balanceSpeed
        secondElapsed += dt
        val steps = floor(secondElapsed).toInt()
        if (steps > 0) { secondStep += steps; secondElapsed -= steps }
        val targetAngle = secondStep * (2 * PI.toFloat() / 15f)
        secondV += (targetAngle - secondAngle) * 92f * profile.escSpring * dt
        secondV *= exp(-13f * profile.escDamping * dt)
        secondAngle += secondV * dt
    }

    // ------------------------------------------------------------------------------------------
    // 机芯（drawPendoloClockwork2d）

    private fun gearPath(radius: Float, teeth: Int, depth: Float): Path = gearPaths.getOrPut("$radius|$teeth|$depth") {
        val p = Path()
        val inner = radius - depth
        val per = 2 * PI / teeth
        for (i in 0 until teeth) {
            val base = i * per
            val a0 = base - per * .22; val a1 = base - per * .12; val a2 = base + per * .12; val a3 = base + per * .22
            val x0 = (inner * cos(a0)).toFloat(); val y0 = (inner * sin(a0)).toFloat()
            if (i == 0) p.moveTo(x0, y0) else p.lineTo(x0, y0)
            p.lineTo((radius * cos(a1)).toFloat(), (radius * sin(a1)).toFloat())
            p.lineTo((radius * cos(a2)).toFloat(), (radius * sin(a2)).toFloat())
            p.lineTo((inner * cos(a3)).toFloat(), (inner * sin(a3)).toFloat())
        }
        p.close()
        p
    }

    private fun buildHairspring(startR: Float, endR: Float, coils: Float): Path {
        val p = Path()
        val total = coils * 2 * PI.toFloat()
        val steps = (coils * 60).toInt()
        for (i in 0..steps) {
            val tt = i.toFloat() / steps
            val ang = tt * total
            val r = startR + (endR - startR) * tt.pow(.9f)
            val x = r * cos(ang); val y = r * sin(ang)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        return p
    }

    /** 摆轮旁的小星标（上游是主题图标，没有就退回一颗星）。 */
    private fun buildStar(size: Float): Path {
        val p = Path()
        val outer = size * .5f
        val inner = outer * .42f
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val a = -PI / 2 + i * PI / 5
            val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return p
    }

    private fun strokeWith(color: Int, width: Float): Paint = stroke.apply { this.color = lit(color); strokeWidth = width * css }

    /** 冲击波切片里的提亮（叠一层自己）和染色（source-atop 一层波的颜色）。 */
    private fun lit(c: Int): Int {
        if (litA <= 0f && litT <= 0f) return c
        val a = min(255f, Color.alpha(c) * (1 + litA))
        return Color.argb(
            a.roundToInt(),
            (Color.red(c) + (Color.red(beatColor) - Color.red(c)) * litT).roundToInt(),
            (Color.green(c) + (Color.green(beatColor) - Color.green(c)) * litT).roundToInt(),
            (Color.blue(c) + (Color.blue(beatColor) - Color.blue(c)) * litT).roundToInt(),
        )
    }

    private fun drawGear(canvas: Canvas, x: Float, y: Float, radius: Float, teeth: Int, depth: Float, rot: Float, color: Int, width: Float, fillColor: Int = 0) {
        val path = gearPath(radius, teeth, depth * css)
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rot * 180f / PI.toFloat())
        if (fillColor != 0) { fill.color = lit(fillColor); canvas.drawPath(path, fill) }
        canvas.drawPath(path, strokeWith(color, width))
        canvas.restore()
    }

    private fun drawSpoked(canvas: Canvas, x: Float, y: Float, hubR: Float, rimR: Float, spokes: Int, rot: Float, color: Int, width: Float) {
        val p = strokeWith(color, width)
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rot * 180f / PI.toFloat())
        canvas.drawCircle(0f, 0f, hubR, p)
        canvas.drawCircle(0f, 0f, rimR, p)
        val step = 2 * PI.toFloat() / spokes
        for (i in 0 until spokes) {
            val a = i * step
            canvas.drawLine(hubR * cos(a), hubR * sin(a), rimR * cos(a), rimR * sin(a), p)
        }
        val midR = (hubR + rimR) * .5f
        val holeR = (rimR - hubR) * .22f
        for (i in 0 until spokes) {
            val a = i * step + step * .5f
            canvas.drawCircle(midR * cos(a), midR * sin(a), holeR, p)
        }
        canvas.restore()
    }

    private fun drawJewel(canvas: Canvas, x: Float, y: Float, outerR: Float, innerR: Float, outerW: Float, innerW: Float) {
        canvas.drawCircle(x, y, outerR * css, strokeWith(jewelStroke, outerW))
        canvas.drawCircle(x, y, innerR * css, strokeWith(jewelFill, innerW))
    }

    /** 进入分层绘制：part() 之间互不影响，结束时恢复。 */
    private inline fun layered(canvas: Canvas, block: () -> Unit) {
        partBase = canvas.save()
        block()
        canvas.restoreToCount(partBase)
    }

    /** 换到离表盘 height（× 轮盘半径 × 视差深度）高的一层：投影、相机后面裁掉、冲击波切片、镜像。 */
    private fun part(canvas: Canvas, height: Float, mirror: Boolean = true) {
        canvas.restoreToCount(partBase)
        canvas.save()
        layerMat(height)?.let { canvas.concat(it); clipFront(canvas, height) }
        if (clipR1 > 0f) {
            ringPath.rewind()
            ringPath.addCircle(cx, cy, clipR1, Path.Direction.CW)
            if (clipR0 > 0f) ringPath.addCircle(cx, cy, clipR0, Path.Direction.CW)
            if (clipOutside) canvas.clipOutPath(ringPath) else canvas.clipPath(ringPath)
        }
        if (lensScale != 1f) canvas.scale(lensScale, lensScale, cx, cy)
        if (mirror && mirrored) canvas.scale(-1f, 1f, cx, cy)
    }

    private fun clipFront(canvas: Canvas, height: Float) {
        val v = layerProj(height).m
        if (v[7] != 0f || abs(v[6]) < 1e-12f) return
        val far = 4f * max(w, h)
        val xb = (frontW - v[8]) / v[6]
        if (v[6] > 0f) canvas.clipRect(cx + xb, cy - far, cx + far, cy + far)
        else canvas.clipRect(cx - far, cy - far, cx + xb, cy + far)
    }

    /** 中央深色渐变与表盘封面：表盘面上，不随镜像翻（上游翻过表盘后会把封面再翻回来）。 */
    private fun drawBackdrop(canvas: Canvas) {
        if (!showGradient && coverPaint == null) return
        layered(canvas) {
            part(canvas, 0f, mirror = false)
            if (showGradient) canvas.drawCircle(cx, cy, gradientR, gradientPaint)
            coverPaint?.let { canvas.drawCircle(cx, cy, coverR, it) }
        }
    }

    /** 冲击波（drawPendoloWaveLens2d）：圆环外照常画；圆环里分成一圈圈切片，每片按凸起放大、提亮、染色再画一遍。 */
    private fun drawClockwork(canvas: Canvas, wave: PendoloWave?) {
        if (decor == "none") return
        if (lineGlow) {
            val glow = withAlpha(accent, .55f)
            stroke.setShadowLayer(5f * css, 0f, 0f, glow)
            fill.setShadowLayer(5f * css, 0f, 0f, glow)
        }
        if (wave == null) drawMechanism(canvas)
        else {
            clipR0 = max(0f, wave.radius - wave.band); clipR1 = wave.radius; clipOutside = true
            drawMechanism(canvas)
            clipOutside = false
            for (i in 0 until PENDOLO_WAVE_SLICES) {
                val r0 = max(0f, wave.radius - wave.band + wave.band * i / PENDOLO_WAVE_SLICES)
                val r1 = wave.radius - wave.band + wave.band * (i + 1) / PENDOLO_WAVE_SLICES
                if (r1 <= 0f) continue
                val bump = waveBump(wave, (r0 + r1) / 2)
                if (bump <= 0f) continue
                val light = PENDOLO_WAVE_LIGHT * wave.strength * bump
                clipR0 = r0; clipR1 = r1
                lensScale = 1 + PENDOLO_WAVE_PUSH * wave.strength * bump
                litA = min(1f, light); litT = min(1f, PENDOLO_WAVE_TINT * light)
                drawMechanism(canvas)
            }
            clipR0 = 0f; clipR1 = 0f; lensScale = 1f; litA = 0f; litT = 0f
        }
        if (lineGlow) { stroke.clearShadowLayer(); fill.clearShadowLayer() }
    }

    /** 机芯各部件，按 pendoloParallax.ts 的高度分层（不倾斜时都在表盘面上，画法和原来一样）。 */
    private fun drawMechanism(canvas: Canvas) {
        val esc = (if (tick.isNaN()) 0f else tick) * angleStep
        val bassOsc = sin(phase) * (.15f + smoothedBass * .7f * profile.bassResponse) * profile.balanceAmp
        val twoPi = 2 * PI.toFloat()
        layered(canvas) {
            // 刻度环与斜面（main-static）
            part(canvas, 0f)
            val ring = strokeWith(primaryA15, 1f)
            for (r in floatArrayOf(.3f, .6f, .85f, 1.15f, 1.4f)) canvas.drawCircle(cx, cy, baseR * r, ring)
            val bevel = strokeWith(bevelRing, .8f)
            canvas.drawCircle(cx, cy, baseR * .88f, bevel)
            canvas.drawCircle(cx, cy, baseR * .92f, bevel)

            // 外圈刻度（main-ticks）
            part(canvas, .02f)
            val outerTick = baseR * 1.15f
            for (i in 0 until 60) {
                val a = i * twoPi / 60 + esc * .2f
                val major = i % 5 == 0
                val len = (if (major) 12f else 6f) * css
                val p = strokeWith(if (major) accentA35 else primaryA15, if (major) 1.5f else 1f)
                val c = cos(a); val s = sin(a)
                canvas.drawLine(cx + outerTick * c, cy + outerTick * s, cx + (outerTick + len) * c, cy + (outerTick + len) * s, p)
            }

            // 主齿轮、扭索纹、铆钉（main-esc）
            part(canvas, .05f)
            drawGear(canvas, cx, cy, baseR + 8f * css, 36, 10f, esc, gearAccent, 2.2f, mainGearFill)
            drawSpoked(canvas, cx, cy, baseR * .2f, baseR * .85f, 6, esc, gearPrimary, 1.8f)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(esc * 180f / PI.toFloat())
            val gIn = baseR * .62f
            val gOut = baseR * .83f
            for (i in 0 until 48) {
                val a = i * twoPi / 48
                val r0 = if (i % 2 == 0) gIn else gIn + (gOut - gIn) * .3f
                val p = strokeWith(if (i % 2 == 0) primaryA10 else guillocheAlt, .7f)
                canvas.drawLine(r0 * cos(a), r0 * sin(a), gOut * cos(a), gOut * sin(a), p)
            }
            canvas.restore()
            val rivetR = baseR * .96f
            val rivet = strokeWith(rivetStroke, .8f)
            for (i in 0 until 12) {
                val a = i * twoPi / 12 + esc
                canvas.drawCircle(cx + rivetR * cos(a), cy + rivetR * sin(a), 2.2f * css, rivet)
            }

            // 中心小齿轮（main-sun / main-jewel）
            part(canvas, .09f)
            drawGear(canvas, cx, cy, baseR * .22f, 12, 6f, -esc * 2.5f, gearAccentStrong, 2.1f)
            drawJewel(canvas, cx, cy, 4.5f, 2.5f, 1.2f, .8f)

            // 三颗行星轮（planet-*）
            part(canvas, .11f)
            val orbitBase = esc * .4f
            for (k in 0 until 3) {
                val a = orbitBase + k * twoPi / 3
                val px = cx + orbitR * cos(a)
                val py = cy + orbitR * sin(a)
                drawGear(canvas, px, py, planetR, 14, 5f, -esc * 3 + k * .5f, planetGear, 1.7f)
                drawJewel(canvas, px, py, 3.5f, 1.8f, 1f, .7f)
            }

            // 摆轮与游丝（balance-* / hairspring）
            part(canvas, .2f)
            val balanceAngle = phase * .1f
            drawGear(canvas, balanceCx, balanceCy, balanceR, 20, 7f, balanceAngle, gearAccentStrong, 2.1f, balanceGearFill)
            canvas.drawCircle(balanceCx, balanceCy, balanceR * .52f, strokeWith(gearPrimarySubtle, 1.8f))
            canvas.save()
            canvas.translate(balanceCx, balanceCy)
            canvas.rotate((bassOsc * .6f + balanceAngle * .3f) * 180f / PI.toFloat())
            canvas.drawPath(hairspring, strokeWith(hairspringColor, .8f))
            canvas.restore()
            drawJewel(canvas, balanceCx, balanceCy, 3.5f, 1.8f, 1f, .7f)

            // 传动轮（带日内瓦纹，trans-*）
            part(canvas, .14f)
            val transAngle = -esc * 1.4f
            drawGear(canvas, transCx, transCy, transR, 24, 7f, transAngle, gearPrimary, 1.8f)
            drawSpoked(canvas, transCx, transCy, transR * .25f, transR * .85f, 5, transAngle, gearPrimarySubtle, 1.5f)
            canvas.save()
            canvas.translate(transCx, transCy)
            canvas.rotate(transAngle * 180f / PI.toFloat())
            genevaClip.rewind()
            genevaClip.addCircle(0f, 0f, transR * .8f, Path.Direction.CW)
            canvas.clipPath(genevaClip)
            val span = transR * 1.6f
            val gStep = span / 10f
            for (i in 1..9) {
                val yOff = -span * .5f + i * gStep
                canvas.drawLine(-transR, yOff, transR, yOff, strokeWith(if (i % 2 == 0) primaryA10 else genevaAlt, .7f))
            }
            canvas.restore()
            drawJewel(canvas, transCx, transCy, 3.5f, 1.8f, 1f, .7f)

            // 秒轮（second-*）
            part(canvas, .1f)
            drawGear(canvas, secondCx, secondCy, secondR, 15, 5f, secondAngle, gearAccent, 1.8f, secondGearFill)
            drawSpoked(canvas, secondCx, secondCy, secondR * .28f, secondR * .76f, 4, -secondAngle, gearPrimarySubtle, 1.3f)
            drawJewel(canvas, secondCx, secondCy, 2.8f, 1.5f, .8f, .6f)

            // 惰轮（idler-*）
            part(canvas, .08f)
            drawGear(canvas, idlerCx, idlerCy, idlerR, 10, 3.5f, esc * 2.2f, idlerStroke, 1.3f)
            canvas.drawCircle(idlerCx, idlerCy, idlerR * .45f, strokeWith(idlerInner, .8f))
            drawJewel(canvas, idlerCx, idlerCy, 2.2f, 1.2f, .7f, .5f)

            // 指向焦点句的轴线和箭头（axis）
            part(canvas, .1f)
            canvas.drawLine(cx + baseR * .8f, cy, cx + focalAxisEnd, cy, strokeWith(gearAccentStrong, 2f))
            val ax = cx + focalAxisEnd
            fill.color = lit(gearAccentStrong)
            arrowPath.rewind()
            arrowPath.moveTo(ax, cy - 4f * css); arrowPath.lineTo(ax + 8f * css, cy); arrowPath.lineTo(ax, cy + 4f * css); arrowPath.close()
            canvas.drawPath(arrowPath, fill)

            // 摆轮上的星标（不随镜像翻转，位置跟着翻）
            part(canvas, PENDOLO_ICON_H, mirror = false)
            canvas.translate(cx + side * baseR * .2f, balanceCy)
            canvas.drawPath(starPath, strokeWith(withAlpha(accent, .62f), 1.2f).apply { strokeJoin = Paint.Join.ROUND })
            stroke.strokeJoin = Paint.Join.MITER
        }
    }

    private val genevaClip = Path()
    private val arrowPath = Path()

    // ------------------------------------------------------------------------------------------
    // 鼓点特效（pendoloBeatFx.ts / pendoloBeatFxDraw.ts）

    /** 播放器的实时节拍：包络冲过 .55 算一拍，冲过 .85 算重拍（火花与轻震只在重拍）。 */
    private fun stepBeat(frame: FxFrame, dt: Float, now: Double) {
        if (!beatOn) return
        val raw = frame.audio.beat
        if (!frame.paused && raw > .55f && lastRawBeat <= .55f && now - lastOnset >= .2) {
            val gap = (now - lastOnset).toFloat()
            if (gap < 1.5f) beatPeriod += (gap - beatPeriod) * .3f
            lastOnset = now
            val down = raw > .85f
            val accentGain = raw.coerceIn(0f, 1f)
            waveStart = now
            waveDuration = min(PENDOLO_WAVE_SECONDS, max(.3f, .85f * beatPeriod))
            waveGain = min(1.5f, accentGain)
            waveDials = 0
            wavePunch = pendoloWavePunch(accentGain)
            jewelFlare = max(jewelFlare, wavePunch)
            smallFlare = max(smallFlare, wavePunch)
            if (down) { spawnSparks(1f); shake = max(shake, 1f) }
        }
        lastRawBeat = raw
        val flareDecay = exp(-dt / .25f * 2.3f)
        jewelFlare *= flareDecay
        smallFlare *= flareDecay
        shake *= exp(-9f * dt)
        val dialDecay = exp(-dt / .45f * 2.3f)
        tickLight *= dialDecay
        outerLight *= dialDecay
        if (tickLight < 1e-3f) tickLight = 0f
        if (outerLight < 1e-3f) outerLight = 0f
        if (jewelFlare < 1e-3f) jewelFlare = 0f
        if (smallFlare < 1e-3f) smallFlare = 0f
        if (shake < .01f) shake = 0f
        if (waveStart >= 0 && now - waveStart > waveDuration) waveStart = -1.0
        val drag = exp(-3f * dt)
        sparksAlive = false
        var at = 0
        while (at < sparks.size) {
            if (sparks[at + 4] > 0f) {
                sparks[at] += sparks[at + 2] * dt
                sparks[at + 1] += sparks[at + 3] * dt
                sparks[at + 2] *= drag
                sparks[at + 3] = sparks[at + 3] * drag + 120f * css * dt
                sparks[at + 4] -= dt
                if (sparks[at + 4] > 0f) sparksAlive = true
            }
            at += 6
        }
        if (shake > 0f && !frame.paused) {
            val amount = 8f * css * shake
            shakeX = (rnd.nextFloat() - .5f) * 2 * amount
            shakeY = (rnd.nextFloat() - .5f) * 2 * amount
        } else { shakeX = 0f; shakeY = 0f }
    }

    /** 火花从两对齿轮咬合处和主齿轮朝传动轮那一点沿切线迸出（resolvePendoloMeshPoints）。 */
    private fun spawnSparks(gain: Float) {
        val tx0 = transCx - cx; val ty0 = transCy - cy
        val tl = hypot(tx0, ty0).coerceAtLeast(1f)
        val pts = floatArrayOf(
            (transCx + idlerCx) / 2, (transCy + idlerCy) / 2, -(idlerCy - transCy), idlerCx - transCx,
            (idlerCx + secondCx) / 2, (idlerCy + secondCy) / 2, -(secondCy - idlerCy), secondCx - idlerCx,
            cx + tx0 / tl * baseR, cy + ty0 / tl * baseR, -ty0, tx0,
        )
        val per = (10 + 10 * min(1.5f, gain)).roundToInt()
        for (p in 0 until 3) {
            val len = hypot(pts[p * 4 + 2], pts[p * 4 + 3]).let { if (it == 0f) 1f else it }
            val tx = pts[p * 4 + 2] / len
            val ty = pts[p * 4 + 3] / len
            repeat(per) {
                val dir = if (rnd.nextFloat() < .5f) 1f else -1f
                val speed = (180f + rnd.nextFloat() * 320f) * css
                val spread = (rnd.nextFloat() - .5f) * .9f
                val life = .18f + rnd.nextFloat() * .22f
                val at = sparkCursor * 6
                sparks[at] = pts[p * 4]
                sparks[at + 1] = pts[p * 4 + 1]
                sparks[at + 2] = (tx * dir + ty * spread) * speed
                sparks[at + 3] = (ty * dir - tx * spread) * speed
                sparks[at + 4] = life
                sparks[at + 5] = life
                sparkCursor = (sparkCursor + 1) % PENDOLO_MAX_SPARKS
            }
        }
        sparksAlive = true
    }

    private fun currentWave(now: Double): PendoloWave? {
        if (!beatOn || waveStart < 0) return null
        val p = ((now - waveStart) / waveDuration).toFloat()
        if (p < 0f || p > 1f) return null
        val eased = .3f * p + .7f * p * p
        val start = baseR * .08f
        return PendoloWave(
            start + (waveReach - start) * eased,
            (200f + 140f * waveGain) * css,
            (1 - p).pow(.8f) * min(1.3f, 1.3f * waveGain),
            p,
        )
    }

    /** 冲击波扫过刻度环、外圈时把它们点亮（lightPendoloDials）。 */
    private fun lightDials(wave: PendoloWave) {
        if (waveDials and 1 == 0 && wave.radius >= baseR * PENDOLO_TICK_DIAL) { waveDials = waveDials or 1; tickLight = max(tickLight, wavePunch) }
        if (waveDials and 2 == 0 && wave.radius >= baseR * PENDOLO_OUTER_DIAL) { waveDials = waveDials or 2; outerLight = max(outerLight, wavePunch) }
    }

    private fun waveBump(wave: PendoloWave, distance: Float): Float {
        val u = (distance - (wave.radius - wave.band)) / wave.band
        if (u <= 0f || u >= 1f) return 0f
        val s = sin(PI.toFloat() * u)
        return s * s
    }

    /** 轮心推出的柔光环：只有前缘一圈亮，随波长大、淡出（表盘面上，叠加）。 */
    private fun drawWaveHalo(canvas: Canvas, wave: PendoloWave, now: Double) {
        val op = wavePunch * (1 - wave.progress).pow(.5f)
        if (op <= .004f) return
        layered(canvas) {
            part(canvas, 0f, mirror = false)
            val k = wave.radius / waveReach
            canvas.scale(k, k, cx, cy)
            haloPaint.alpha = (255 * min(1f, op)).roundToInt()
            canvas.drawCircle(cx, cy, waveReach, haloPaint)
        }
    }

    private fun fxStrokeWith(color: Int, alpha: Float, width: Float): Paint = fxStroke.apply {
        this.color = withAlpha(color, alpha.coerceIn(0f, 1f)); strokeWidth = width * css
    }

    /** drawPendoloBeatFxOverlay2d：点亮的刻度与圆环、宝石闪光、火花，全部叠加。 */
    private fun drawBeatOverlay(canvas: Canvas) {
        if (!beatOn) return
        val flares = jewelFlare > .01f || smallFlare > .01f
        if (!flares && tickLight <= 0f && outerLight <= 0f && !sparksAlive) return
        val esc = (if (tick.isNaN()) 0f else tick) * angleStep
        val twoPi = 2 * PI.toFloat()
        layered(canvas) {
            if (tickLight > 0f) {
                part(canvas, .02f)
                val outerTick = baseR * PENDOLO_TICK_DIAL
                val p = fxStrokeWith(pendoloHeat(beatColor, .25f * tickLight), .35f + .65f * tickLight, 1.5f + 2.5f * tickLight)
                for (i in 0 until 60) {
                    val a = i * twoPi / 60 + esc * .2f
                    val len = (if (i % 5 == 0) 12f else 6f) * css
                    val c = cos(a); val s = sin(a)
                    canvas.drawLine(cx + outerTick * c, cy + outerTick * s, cx + (outerTick + len) * c, cy + (outerTick + len) * s, p)
                }
            }
            if (tickLight > 0f || outerLight > 0f) {
                part(canvas, 0f)
                for ((r, light) in listOf(PENDOLO_TICK_DIAL to tickLight, PENDOLO_OUTER_DIAL to outerLight)) {
                    if (light <= 0f) continue
                    canvas.drawCircle(cx, cy, baseR * r, fxStrokeWith(beatColor, .22f * light, 10f))
                    canvas.drawCircle(cx, cy, baseR * r, fxStrokeWith(pendoloHeat(beatColor, .3f * light), light, 1.5f + 1.5f * light))
                }
            }
            if (flares) {
                val hot = pendoloHeat(beatColor, .6f)
                val jewels = ArrayList<FloatArray>(8)
                jewels += floatArrayOf(cx, cy, 0f, .09f)
                jewels += floatArrayOf(balanceCx, balanceCy, 0f, .2f)
                jewels += floatArrayOf(transCx, transCy, 1f, .14f)
                jewels += floatArrayOf(secondCx, secondCy, 1f, .1f)
                jewels += floatArrayOf(idlerCx, idlerCy, 1f, .08f)
                for (k in 0 until 3) {
                    val a = esc * .4f + k * twoPi / 3
                    jewels += floatArrayOf(cx + orbitR * cos(a), cy + orbitR * sin(a), 1f, .11f)
                }
                for (j in jewels) {
                    val small = j[2] > 0f
                    val flare = if (small) max(jewelFlare, smallFlare) else jewelFlare
                    if (flare <= .01f) continue
                    val r = (if (small) 26f else 40f) * (.6f + min(1.5f, flare)) * css
                    val fa = min(1f, flare)
                    part(canvas, j[3])
                    fxFill.shader = RadialGradient(
                        j[0], j[1], r,
                        intArrayOf(withAlpha(hot, fa), withAlpha(hot, fa * .25f), withAlpha(hot, 0f)),
                        floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP,
                    )
                    canvas.drawCircle(j[0], j[1], r, fxFill)
                }
                fxFill.shader = null
            }
            if (sparksAlive) {
                part(canvas, PENDOLO_OVERLAY_H)
                val head = pendoloHeat(beatColor, .8f)
                var p = 0
                while (p < sparks.size) {
                    val life = sparks[p + 4]
                    if (life > 0f) {
                        val x = sparks[p]; val y = sparks[p + 1]
                        val vx = sparks[p + 2]; val vy = sparks[p + 3]
                        val alpha = (life / .3f).coerceIn(0f, 1f)
                        canvas.drawLine(x, y, x - vx * .045f, y - vy * .045f, fxStrokeWith(beatColor, alpha, 2.2f))
                        canvas.drawLine(x, y, x - vx * .012f, y - vy * .012f, fxStrokeWith(head, alpha, 2.6f))
                    }
                    p += 6
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // 歌词

    private fun lineOpacity(angleDeg: Float, wheelDeg: Float, base: Float): Float {
        val visible = abs(angleDeg + wheelDeg)
        if (visible >= 110f) return 0f
        return base * min(1f, (110f - visible) / 28f)
    }

    private fun drawLyrics(canvas: Canvas, frame: FxFrame, target: Float, dt: Float, wave: PendoloWave?) {
        hits.clear()
        val lines = env.lines
        if (lines.isEmpty()) return
        val items = layoutItems(target)
        val tickNow = if (tick.isNaN()) target else tick
        val wheelDeg = -(tickNow - target) * angleStep * 180f / PI.toFloat()
        val railDeg = wheelDeg * side
        val textCorr = -railDeg * .65f

        // 合唱光晕淡入淡出
        val chorusTarget = items.firstOrNull { it.active && it.index == frame.lineIndex && lines[it.index].isChorus }
        if (chorusTarget != null && chorusTarget.index != chorusLine) { chorusLine = chorusTarget.index; chorusMix = 0f }
        val rate = if (env.preview || env.reduceMotion) 1f else dt / profile.transition
        chorusMix = if (chorusTarget != null) min(1f, chorusMix + rate) else max(0f, chorusMix - rate)
        if (chorusMix <= 0f && chorusTarget == null) chorusLine = -1

        for (pass in 0..1) for (item in items) {
            if (item.active != (pass == 1)) continue
            val angleDeg = item.angleRad * 180f / PI.toFloat()
            var a = lineOpacity(angleDeg, wheelDeg, item.alpha)
            // 轮心视角下两侧太斜的句子淡掉（PENDOLO_STAND_FADE_DEG..HIDE_DEG）
            if (standLyrics) a *= ((75f - abs(angleDeg + wheelDeg)) / 10f).coerceIn(0f, 1f)
            // 冲击波扫过时句子被往外推一下、提亮（resolvePendoloLineWave）
            var pushX = 0f
            var pushY = 0f
            if (wave != null && a > 0f) {
                val dx = item.x - cx; val dy = item.y - cy
                val len = hypot(dx, dy)
                val reach = 40f * css
                val bump = waveBump(wave, len + reach)
                if (bump > 0f && len > 0f) {
                    val push = (len + reach) * PENDOLO_WAVE_PUSH * wave.strength * bump
                    pushX = dx / len * push; pushY = dy / len * push
                    val light = min(1f, PENDOLO_WAVE_LIGHT * wave.strength * bump)
                    a += (1 - a) * light * min(1f, a * 4)
                }
            }
            if (a < .005f) continue
            val line = lines[item.index]
            val block = blockFor(line, item.active, item.scale)
            val chorus = if (item.index == chorusLine) easeOutCubic(chorusMix) else 0f
            val haloScale = 1f + (profile.haloScale - 1f) * chorus

            val mtx = Matrix()
            if (standLyrics) {
                standMatrix(mtx, item.x + pushX, item.y + pushY, railDeg)
                mtx.preScale(item.scale * haloScale, item.scale * haloScale)
            } else {
                mtx.setRotate(railDeg, cx, cy)
                mtx.preTranslate(item.x + pushX, item.y + pushY)
                mtx.preRotate(textCorr + side * angleDeg * .35f)
                mtx.preScale(item.scale * haloScale, item.scale * haloScale)
                layerMat(PENDOLO_LYRIC_H)?.let { mtx.postConcat(it) }
            }

            canvas.save()
            canvas.concat(mtx)
            val bw = block.width
            val bh = block.height
            val top = if (standLyrics) -bh else -bh / 2f
            val left = if (standLyrics) -bw / 2f else if (mirrored) -bw else 0f
            if (chorus > 0f) drawHalo(canvas, left, top, bw, block.mainHeight, chorus)
            if (item.active) drawFocal(canvas, block, frame.time, top, a, chorus) else drawPlain(canvas, block, top, a)
            drawTracks(canvas, block, top + block.mainHeight, a)
            canvas.restore()

            if (a > .05f) hits += Triple(mtx, RectF(left, top, left + bw, top + bh), item.index)
        }
    }

    private fun baseline(paint: Paint, rowTop: Float, lh: Float): Float {
        val fm = paint.fontMetrics
        return rowTop + lh / 2f - (fm.ascent + fm.descent) / 2f
    }

    private fun rowX(width: Float) = if (standLyrics) -width / 2f else if (mirrored) -width else 0f

    /**
     * 立起来的句子：字面横向是表盘上的 (0, side)，竖向绕底边往后仰 standTilt（往上即离开表盘），
     * 句子底边中点放在轨道转过 railDeg 后的位置；表盘点 + 高度合起来经歌词那一层的投影上屏，整体还是一个 3×3 射影。
     */
    private fun standMatrix(out: Matrix, ix: Float, iy: Float, railDeg: Float) {
        val r = degToRad(railDeg)
        val dx = ix - cx; val dy = iy - cy
        val ax = dx * cos(r) - dy * sin(r)
        val ay = dx * sin(r) + dy * cos(r)
        val lp = layerProj(PENDOLO_LYRIC_H)
        val m = lp.m; val lift = lp.lift
        val ct = cos(standTilt); val st = sin(standTilt)
        standVals[0] = side * m[1]; standVals[3] = side * m[4]; standVals[6] = side * m[7]
        standVals[1] = -side * ct * m[0] + st * lift[0]
        standVals[4] = -side * ct * m[3] + st * lift[1]
        standVals[7] = -side * ct * m[6] + st * lift[2]
        standVals[2] = m[0] * ax + m[1] * ay + m[2]
        standVals[5] = m[3] * ax + m[4] * ay + m[5]
        standVals[8] = m[6] * ax + m[7] * ay + m[8]
        out.setValues(standVals)
        out.postTranslate(cx, cy)
    }

    private fun drawPlain(canvas: Canvas, block: PendoloBlock, top: Float, a: Float) {
        val paint = block.paint
        paint.shader = null
        paint.color = withAlpha(theme.primary, .75f * a)
        block.plain!!.forEachIndexed { r, text ->
            canvas.drawText(text, rowX(block.plainWidths!![r]), baseline(paint, top + r * block.lh, block.lh), paint)
        }
    }

    private fun drawTracks(canvas: Canvas, block: PendoloBlock, startY: Float, a: Float) {
        var y = startY
        for (tr in block.tracks) {
            y += tr.gap
            tr.paint.color = mulAlpha(tr.color, a)
            tr.rows.forEachIndexed { r, text ->
                canvas.drawText(text, rowX(tr.widths[r]), baseline(tr.paint, y + r * tr.lh, tr.lh), tr.paint)
            }
            y += tr.rows.size * tr.lh
        }
    }

    /** 合唱句背后的径向光晕（inset -.7em -1.1em，圆心偏向轮心一侧）。 */
    private fun drawHalo(canvas: Canvas, left: Float, top: Float, bw: Float, mainH: Float, k: Float) {
        val em = focalFs
        val rect = RectF(left - 1.1f * em, top - .7f * em, left + bw + 1.1f * em, top + mainH + .7f * em)
        val hx = rect.left + rect.width() * (if (mirrored) .58f else .42f)
        val hy = rect.centerY()
        val radius = hypot(max(hx - rect.left, rect.right - hx), rect.height() / 2f)
        val op = profile.haloOpacity * k
        fill.shader = RadialGradient(
            hx, hy, radius,
            intArrayOf(withAlpha(accent, .14f * op), withAlpha(accent, .035f * op), withAlpha(accent, 0f)),
            floatArrayOf(0f, .55f, .82f), Shader.TileMode.CLAMP,
        )
        fill.alpha = (255 * op).roundToInt().coerceIn(0, 255)
        canvas.drawRoundRect(rect, 16f * css, 16f * css, fill)
        fill.shader = null
        fill.alpha = 255
    }

    /** PendoloActiveLyricSweep：底字 primary .52，上面一层按字素时间从左往右扫出填色，前缘 8–16px 软边。 */
    private fun drawFocal(canvas: Canvas, block: PendoloBlock, time: Double, top: Float, a: Float, chorus: Float) {
        val paint = block.paint
        val gs = block.graphemes
        val fillColor = mixColor(theme.primary, theme.accent, .32f + (.58f - .32f) * chorus)
        val soft = (focalFs / css * .42f).coerceIn(8f, 16f) * css
        val glowMul = profile.glow * chorus
        block.rows!!.forEachIndexed { r, row ->
            val rx = rowX(row.width)
            val by = baseline(paint, top + r * block.lh, block.lh)
            paint.shader = null
            paint.color = withAlpha(theme.primary, .52f * a)
            canvas.drawText(row.text, rx, by, paint)
            if (row.g1 <= row.g0) return@forEachIndexed

            // 扫到哪里
            var fillW = row.width
            if (time <= gs[row.g0].start) fillW = 0f else {
                for (k in row.g0 until row.g1) {
                    val g = gs[k]
                    val sw = row.offsets[k - row.g0]
                    val ew = row.offsets[k - row.g0 + 1]
                    if (time < g.start) { fillW = sw; break }
                    if (time <= g.end) { fillW = sw + (ew - sw) * ((time - g.start) / max(.001, g.end - g.start)).toFloat(); break }
                }
            }
            if (fillW <= 0f) return@forEachIndexed

            // 合唱时扫过的部分带两层光（drop-shadow），只在已扫区域里画
            if (glowMul > 0f) {
                canvas.save()
                canvas.clipRect(rx - focalFs, top + r * block.lh - focalFs, rx + fillW, top + (r + 1) * block.lh + focalFs)
                paint.color = withAlpha(fillColor, a)
                paint.setShadowLayer(max(.5f, focalFs * .62f * glowMul), 0f, 0f, withAlpha(accent, .28f * a))
                canvas.drawText(row.text, rx, by, paint)
                paint.setShadowLayer(max(.5f, focalFs * .3f * glowMul), 0f, 0f, withAlpha(fillColor, .72f * a))
                canvas.drawText(row.text, rx, by, paint)
                paint.clearShadowLayer()
                canvas.restore()
            }

            // 填色：按关键字颜色分段，每段一个前缘渐隐的渐变
            val full = fillW >= row.width + soft
            var k = row.g0
            while (k < row.g1) {
                val c = block.wordColors.getOrElse(k) { 0 }.let { if (it == 0) fillColor else it }
                var e = k + 1
                while (e < row.g1 && block.wordColors.getOrElse(e) { 0 }.let { if (it == 0) fillColor else it } == c) e++
                val sx = rx + row.offsets[k - row.g0]
                if (row.offsets[k - row.g0] < fillW + soft) {
                    val color = withAlpha(c, a)
                    if (full) {
                        paint.shader = null
                        paint.color = color
                    } else {
                        val x0 = rx + fillW - soft
                        paint.color = 0xff000000.toInt()
                        paint.shader = LinearGradient(
                            x0, 0f, x0 + soft * 2, 0f,
                            intArrayOf(color, mulAlpha(color, .84f), withAlpha(c, 0f)),
                            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP,
                        )
                    }
                    val sb = StringBuilder()
                    for (q in k until e) sb.append(gs[q].text)
                    canvas.drawText(sb, 0, sb.length, sx, by, paint)
                }
                k = e
            }
            paint.shader = null
        }
    }

    override fun lineAt(x: Float, y: Float, frame: FxFrame): Int? {
        val inv = Matrix()
        for (i in hits.indices.reversed()) {
            val (mtx, rect, index) = hits[i]
            if (!mtx.invert(inv)) continue
            tmpPts[0] = x; tmpPts[1] = y
            inv.mapPoints(tmpPts)
            if (rect.contains(tmpPts[0], tmpPts[1])) {
                if (index == frame.lineIndex) { manualAnchor = -1; pendingSeek = -1 }
                else { manualAnchor = index; pendingSeek = index; manualAt = frame.wallTime }
                return index
            }
        }
        return null
    }

    override fun release() {
        blocks.clear(); reserved.clear(); graphemeCache.clear(); colorCache.clear(); hits.clear(); gearPaths.clear()
    }
}

// ---------------------------------------------------------------------------------------------
// 表盘投影（pendoloDialProjection.ts）：以轮心为原点的 3×3 射影矩阵（行主序，和 android.graphics.Matrix 的 9 个值同序）；
// lift 是表盘法向（往上抬一像素，齐次坐标挪多少），invFocal 给倾斜时各层的缩小用。

private const val PENDOLO_TILT_LIMIT = 70f
private const val PENDOLO_LYRIC_H = .1f
private const val PENDOLO_ICON_H = .2f
private const val PENDOLO_OVERLAY_H = .02f
private const val PENDOLO_MAX_SPARKS = 192
private const val PENDOLO_WAVE_SECONDS = .5f
private const val PENDOLO_WAVE_SLICES = 10
private const val PENDOLO_WAVE_PUSH = .2f
private const val PENDOLO_WAVE_LIGHT = 1.8f
private const val PENDOLO_WAVE_TINT = .5f
private const val PENDOLO_TICK_DIAL = 1.15f
private const val PENDOLO_OUTER_DIAL = 1.4f

private class PendoloWave(val radius: Float, val band: Float, val strength: Float, val progress: Float)

private class PendoloProj(val m: FloatArray, val flat: Boolean, val lift: FloatArray, val invFocal: Float) {
    /** 同一个变换换到画布坐标（矩阵以 (cx, cy) 为原点）。 */
    fun toMatrix(cx: Float, cy: Float): Matrix = Matrix().apply {
        setValues(m.copyOf())
        preTranslate(-cx, -cy)
        postTranslate(cx, cy)
    }
}

/** 表盘绕平面内一根轴（与水平成 axisDeg）倾斜 tiltDeg，透视焦距 1.2 × 视口长边。 */
private fun pendoloTiltProj(tiltDeg: Float, axisDeg: Float, vw: Float, vh: Float): PendoloProj {
    val focal = 1.2f * max(1f, max(vw, vh))
    if (tiltDeg == 0f) return PendoloProj(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), true, floatArrayOf(0f, 0f, -1f / focal), 1f / focal)
    val theta = degToRad(tiltDeg.coerceIn(-PENDOLO_TILT_LIMIT, PENDOLO_TILT_LIMIT))
    val phi = degToRad(axisDeg.coerceIn(-90f, 90f))
    val ux = cos(phi); val uy = sin(phi)
    val c = cos(theta); val s = sin(theta); val k = 1 - c
    val m = floatArrayOf(
        c + ux * ux * k, ux * uy * k, 0f,
        ux * uy * k, c + uy * uy * k, 0f,
        uy * s / focal, -ux * s / focal, 1f,
    )
    return PendoloProj(m, false, floatArrayOf(uy * s, -ux * s, -c / focal), 1f / focal)
}

/** 轮心视角：相机在轮心后上方（高 camH、沿刻度针反方向退 back），看向 target 远处的焦点句，焦点落在屏幕 (.5, .42)。 */
private fun pendoloHubProj(camH: Float, back: Float, target: Float, side: Float, hubX: Float, hubY: Float, vw: Float, vh: Float): PendoloProj {
    val hh = max(1f, camH)
    val b = max(0f, back)
    val d = max(1f, target)
    val dc = d + b
    val l2 = dc * dc + hh * hh
    val l = sqrt(l2)
    val f = .75f * max(1f, max(vw, vh))
    val sx = vw * .5f - hubX
    val sy = vh * .42f - hubY
    val w0 = side * dc / l2
    val wc = (dc * b + hh * hh) / l2
    val m = floatArrayOf(
        sx * w0, f * side / l, sx * wc,
        -f * side * hh / l2 + sy * w0, 0f, f * d * hh / l2 + sy * wc,
        w0, 0f, wc,
    )
    val lw = -hh / l2
    return PendoloProj(m, false, floatArrayOf(sx * lw, -f * dc / l2 + sy * lw, lw), 0f)
}

/** 浮在表盘上方 heightPx 的那一层（buildPendoloLayerProjection）。 */
private fun pendoloLayerProj(p: PendoloProj, heightPx: Float): PendoloProj {
    if (p.flat || heightPx == 0f) return p
    val m = p.m
    val shrink = 1 - heightPx * p.invFocal
    val lx = p.lift[0]; val ly = p.lift[1]; val lw = p.lift[2]
    return PendoloProj(floatArrayOf(
        m[0] * shrink, m[1] * shrink, m[2] + heightPx * lx,
        m[3] * shrink, m[4] * shrink, m[5] + heightPx * ly,
        m[6] * shrink, m[7] * shrink, m[8] + heightPx * lw,
    ), false, p.lift, p.invFocal)
}

/** resolvePendoloWavePunch：重音越弱，冲击越淡（30 dB 的范围，弱拍底线 .35）。 */
private fun pendoloWavePunch(accent: Float): Float {
    val a = accent.coerceIn(0f, 1f)
    if (a <= 0f) return 0f
    val below = (1 - a) / (1 - .35f)
    return min(1f, 10f.pow(-(30f / 20f) * below))
}

/** resolvePendoloBeatFxColor：强调色提到饱和 ≥ .6、亮度 ≥ .7；灰色的强调色换成金色。 */
private fun pendoloBeatColor(accent: Int): Int {
    val r = Color.red(accent) / 255f; val g = Color.green(accent) / 255f; val b = Color.blue(accent) / 255f
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
    val l = (mx + mn) / 2
    if (mx == mn) return Color.rgb(243, 196, 107)
    val d = mx - mn
    val s = if (l > .5f) d / (2 - mx - mn) else d / (mx + mn)
    if (s < .12f) return Color.rgb(243, 196, 107)
    val hue = when (mx) {
        r -> (g - b) / d + (if (g < b) 6 else 0)
        g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    } / 6f
    val s2 = max(s, .6f); val l2 = max(l, .7f)
    val q = if (l2 < .5f) l2 * (1 + s2) else l2 + s2 - l2 * s2
    val p = 2 * l2 - q
    fun ch(t0: Float): Int {
        val t = ((t0 % 1f) + 1f) % 1f
        val v = when {
            t < 1f / 6 -> p + (q - p) * 6 * t
            t < .5f -> q
            t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6
            else -> p
        }
        return (v * 255).roundToInt().coerceIn(0, 255)
    }
    return Color.rgb(ch(hue + 1f / 3), ch(hue), ch(hue - 1f / 3))
}

private fun pendoloHeat(c: Int, heat: Float): Int = Color.rgb(
    (Color.red(c) + (255 - Color.red(c)) * heat).roundToInt().coerceIn(0, 255),
    (Color.green(c) + (255 - Color.green(c)) * heat).roundToInt().coerceIn(0, 255),
    (Color.blue(c) + (255 - Color.blue(c)) * heat).roundToInt().coerceIn(0, 255),
)
