// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁（sonnet）：移植自 folia-major visualizer/sonnet。短线、边框与镂空巨字轮番铺开，
// 歌词像被排进一页页翻动的诗稿：整首歌编成段落 → 分镜，每镜七种排版之一（编辑栏、重排版、碎片拼贴、
// 跟踪飘带、遮罩揭示、海报块、静物），主角词放大、配角词绕着排，背后是逐笔描出的 HUD 线框与大号几何图形。
// 镜头跟着正在唱的词平移缩放，唱完后轻轻呼吸；段落 / 分镜之间三种转场（快速模糊、单色故障、镜头拉远）。
// 全部用 Canvas 画（逻辑像素 = CSS px，画布先按 density 缩放）。
// 与上游的差别：智能节拍没有离线节拍网格，用实时节拍冲击检出起拍（见 SonnetPost.kt）；主题图标只有回落的
// lucide Flower 一个（olbyine 主题不带图标名）；模糊（转场、片尾）要 Android 12+ 硬件画布，镜头畸变 / 色散、
// RGB 偏移、半调网点与带提亮的故障撕裂要 Android 13+（AGSL），更早的系统退回画布近似（故障只错位不提亮）；
// 文字发光用 setShadowLayer 近似 Pixi 的 dropShadow；分词用 ICU，测宽用 Paint。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val SONNET_SETTINGS = listOf(
    FxSettingGroup("动态与构图", listOf(
        FxSetting.Slider("cameraIntensity", "镜头运动强度", 1f, 0f, 2f, .05f),
        FxSetting.Slider("typographyMotion", "文字动势", 1f, 0f, 2f, .05f),
        FxSetting.Slider("mgDensity", "背景短线密度", 1f, 0f, 2f, .05f),
        FxSetting.Choice("outerFrameMode", "外层边框", "full", listOf("none" to "完全隐藏", "frame" to "仅显示框架", "full" to "完全显示")),
        FxSetting.Toggle("smartBeat", "智能动感", false, hint = "随节拍轻推镜头、强拍撕裂画面、高音提亮线条（上游「智能动感模式」）"),
    )),
    FxSettingGroup("显示内容", listOf(
        FxSetting.Toggle("showOnlyText", "仅显示文字", false),
        FxSetting.Toggle("showGuide", "轨迹线", true),
        FxSetting.Toggle("showBackgroundMg", "主场景", true),
        FxSetting.Toggle("showFixedGeo", "文字浮标", true),
        FxSetting.Toggle("showGiantDecorativeText", "巨型装饰镂空文字", true),
        FxSetting.Toggle("showBackgroundDecor", "背景装饰", true),
        FxSetting.Toggle("enableTransitions", "场景转场", true),
    )),
    FxSettingGroup("后处理", listOf(
        FxSetting.Toggle("postProcessEnabled", "整体后处理滤镜", false),
        FxSetting.Slider("postProcessGrain", "胶片颗粒", .2f, 0f, 1f, .05f),
        FxSetting.Slider("postProcessContrast", "对比度增强", 0f, 0f, 1f, .05f),
        FxSetting.Slider("postProcessVignette", "暗角", .85f, 0f, 2f, .05f),
        FxSetting.Slider("postProcessRgbShift", "RGB 偏移", 0f, 0f, 1f, .05f),
        FxSetting.Slider("postProcessHalftone", "半调网点", 0f, 0f, 1f, .05f),
        FxSetting.Slider("postProcessLensDistortion", "镜头畸变", .3f, 0f, 2f, .05f),
        FxSetting.Slider("postProcessLensDispersion", "镜头色散", .6f, 0f, 1f, .05f),
    )),
)

internal val SonnetStyle = FxStyle(
    id = "sonnet",
    label = "商籁",
    description = "短线、边框与镂空巨字轮番铺开，歌词像被排进一页页翻动的诗稿",
    order = 26,
    previewSeed = "sonnet",
    glyph = FxGlyphs.SONNET,
    settings = SONNET_SETTINGS,
    quickControls = listOf("outerFrameMode", "postProcessEnabled", "smartBeat"),
    backdrop = FxBackdrop.SHARED,
    create = ::SonnetRenderer,
)

// ---------------------------------------------------------------------------------------------
// 转场（sonnetTransitions.ts / sonnetSceneFrame.ts）

private class STrFrame(val alpha: Double = 1.0, val blur: Double = 0.0, val glitch: Double = 0.0, val glitchSeed: Double = 0.0)

private val S_IDLE = STrFrame()

private fun sTrEffect(kind: String, exit: Boolean, progress: Double, seed: Double): STrFrame {
    val linear = tc01(progress)
    val eased = easeSonnetInOut(linear)
    val amount = if (exit) eased else 1 - eased
    return when (kind) {
        STR_BLUR -> STrFrame(alpha = if (exit) 1 - amount else 1 - amount * .82, blur = amount * 14)
        STR_GLITCH -> {
            val step = floor(linear * 14)
            STrFrame(alpha = if (exit && linear > .86) 1 - (linear - .86) / .14 else 1.0, glitch = amount, glitchSeed = seed * .0001 + step * .173)
        }
        else -> STrFrame(alpha = if (exit) 1 - amount else 1 - amount * .72)
    }
}

private fun sBoundaryKind(seed: Long, boundary: Int): String {
    val mixed = (seed.toInt() xor ((boundary + 1) * 0x9e3779b1.toInt())).toLong() and 0xffffffffL
    return SONNET_TRANSITION_KINDS[(mixed % SONNET_TRANSITION_KINDS.size).toInt()]
}

private fun sShotTransition(shots: List<SShot>, active: Int, time: Double, enabled: Boolean, seed: Long): STrFrame {
    if (!enabled || shots.size < 2) return S_IDLE
    val cur = shots.getOrNull(active) ?: return S_IDLE
    if (active > 0) {
        val prev = shots[active - 1]
        val d = min(.24, max(.14, (cur.startTime - prev.startTime) * .18))
        if (time <= cur.startTime + d) {
            val since = time - cur.startTime
            return if (since < 0 || since > d) S_IDLE
            else sTrEffect(sBoundaryKind(seed, active - 1), false, since / max(d, .001), (seed + active * 97L).toDouble())
        }
    }
    val next = shots.getOrNull(active + 1) ?: return S_IDLE
    val d = min(.24, max(.14, (next.startTime - cur.startTime) * .18))
    val ts = next.startTime - d
    if (time < ts) return S_IDLE
    return sTrEffect(sBoundaryKind(seed, active), true, (time - ts) / d, (seed + (active + 1) * 97L).toDouble())
}

// ---------------------------------------------------------------------------------------------
// 镜头运动（sonnetMotion.ts）

private class SCamFrame { var x = 0.0; var y = 0.0; var scale = 1.0; var rotation = 0.0 }

private fun sPathProgress(kind: String, p: Double): Double {
    val l = tc01(p)
    if (kind == SK_RIBBON || kind == SK_COLLAGE || kind == SK_QUIET || kind == SK_POSTER) return l * .55 + easeSonnetInOut(l) * .45
    if (l < .18) return easeSonnetExpoOut(l / .18) * .22
    if (l < .78) return .22 + ((l - .18) / .6) * .56
    val s = (l - .78) / .22
    return .78 + (1 - (1 - s) * (1 - s)) * .22
}

private fun sMotionFrame(kind: String, progress: Double, out: SCamFrame) {
    val l = tc01(progress)
    val e = sPathProgress(kind, l)
    when (kind) {
        SK_EDITORIAL -> { out.x = -.055 + e * .095; out.y = .025 - e * .04; out.scale = .98 + e * .07; out.rotation = -.006 + e * .01 }
        SK_IMPACT -> { out.x = -.035 + e * .07; out.y = .018 - e * .028; out.scale = 1 + (1 - easeSonnetExpoOut(min(l / .18, 1.0))) * .22 + e * .08; out.rotation = -.01 + e * .016 }
        SK_COLLAGE -> { out.x = -.045 + e * .085; out.y = .028 - sin(e * PI) * .055; out.scale = .97 + e * .09; out.rotation = -.014 + e * .028 }
        SK_RIBBON -> { out.x = -.16 + e * .28; out.y = .05 - e * .085; out.scale = .98 + e * .07; out.rotation = .008 - e * .014 }
        SK_MASK -> { out.x = .035 - e * .065; out.y = .1 - e * .135; out.scale = .96 + e * .12; out.rotation = -.006 + e * .009 }
        SK_POSTER -> { out.x = -.012 + e * .024; out.y = .008 - e * .016; out.scale = .99 + e * .025; out.rotation = -.0015 + e * .003 }
        else -> { out.x = -.022 + e * .04; out.y = .014 - e * .025; out.scale = 1 + e * .028; out.rotation = -.002 + e * .003 }
    }
}

// ---------------------------------------------------------------------------------------------
// 视图

private const val SG_TEXT = 0
private const val SG_BG = 1
private const val SG_STAFF = 2

private class SGlyph(
    val type: Int,
    val char: String,
    val baseX: Double,
    val baseY: Double,
    val enterX: Double,
    val enterY: Double,
    val entryRotation: Double,
    val finalRotation: Double,
    val startTime: Double,
    val settleTime: Double,
    val zDepth: Double,
    val caOffset: Double = 0.0,
    /** 次主角的描边残影：dirX, dirY, alphaBase。 */
    val ghosts: List<DoubleArray>? = null,
    val ghostDuration: Double = 0.0,
    val textGeo: SonnetTextGeo? = null,
    val staff: SonnetStaff? = null,
) {
    lateinit var seg: SSegView
    var x = 0.0; var y = 0.0; var rotation = 0.0; var scale = 1.0; var alpha = 0.0; var progress = 0.0
    var visible = false
    var caCurrent = 0.0
    var ghostEnvelope = 0.0; var ghostSpread = 0.0; var ghostActive = false
}

private class SSegView(
    val role: Int,
    val fontSize: Double,
    val weight: Int,
    val glowColor: Int,
    val glowStrength: Double,
    val guide: SonnetGuide?,
    val frameDecor: SonnetFrameDecor?,
    val glyphs: List<SGlyph>,
    val tracking: List<SGlyph>,
)

private class SShotView(
    val shot: SShot,
    val segs: List<SSegView>,
    val under: List<Any>,
    val main: List<SGlyph>,
    val baseX: Double,
    val baseY: Double,
    val pivotX: Double,
    val pivotY: Double,
    val mg: SMgView,
) {
    val trackSegs: List<SSegView> = segs.filter { it.role != SR_DECOR && it.tracking.isNotEmpty() }.ifEmpty { segs.filter { it.tracking.isNotEmpty() } }
    val revealDone: Double = if (trackSegs.isNotEmpty()) trackSegs.maxOf { it.tracking.last().startTime } else shot.endTime
    val focusRanges: List<Pair<Double, Double>> = trackSegs.map { (it.tracking.firstOrNull()?.startTime ?: shot.startTime) to (it.tracking.lastOrNull()?.startTime ?: shot.endTime) }
    val breathPhase = (tHash(shot.id) % 1024) / 1024.0 * PI * 2
    // 本帧
    var px = 0.0; var py = 0.0; var sx = 0.0; var sy = 0.0; var scale = 1.0; var rotation = 0.0
    val cam = SCamFrame()
}

private class SBgLine(val x: Double, val y: Double, val len: Double, val color: Int, val width: Double, val alpha: Double)

private class SSceneView(val paragraph: SParagraph, val shots: List<SShotView>, val lines: List<SBgLine>, val seed: Long)

// ---------------------------------------------------------------------------------------------
// 渲染器

internal class SonnetRenderer(private val env: FxEnv) : FxRenderer {
    private val tuning = env.tuning
    private val theme = env.theme
    private val density = max(1f, env.density)
    private val w = max(env.width / density, 1f).toDouble()
    private val h = max(env.height / density, 1f).toDouble()
    private val staticMode = env.preview
    private val showOnlyText = tuning.bool("showOnlyText")
    private val showBackgroundMg = !showOnlyText && tuning.bool("showBackgroundMg")
    private val showFixedGeo = !showOnlyText && tuning.bool("showFixedGeo")
    private val showBackgroundDecor = !showOnlyText && tuning.bool("showBackgroundDecor")
    private val showGuide = !showOnlyText && tuning.bool("showGuide")
    private val showGiant = tuning.bool("showGiantDecorativeText")
    private val frameMode = tuning.string("outerFrameMode").ifEmpty { "full" }
    private val transitionsEnabled = tuning.bool("enableTransitions") && !staticMode
    private val mgDensity = tuning.float("mgDensity").toDouble()
    private val animScale = when (theme.intensity) { FxIntensity.CALM -> .65; FxIntensity.CHAOTIC -> 1.35; else -> 1.0 }
    private val motion = tuning.float("typographyMotion") * animScale
    private val camera = tuning.float("cameraIntensity") * animScale
    private val glowEnabled = !staticMode
    private val postEnabled = tuning.bool("postProcessEnabled") && !staticMode && !showOnlyText
    private val grain = tuning.float("postProcessGrain").toDouble()
    private val contrast = tuning.float("postProcessContrast") * .5
    private val vignette = tuning.float("postProcessVignette").toDouble()
    private val smartBeat = tuning.bool("smartBeat") && !staticMode
    private val beat = SonnetBeatFx()
    private val iconAnim = SonnetIconAnimator()
    private val haloBase = min(.62, .28 + motion * .12)
    private var glowBoost = 1.0
    private var curAudio = FxAudio()
    private val credits = SonnetCreditsPoster(theme, env.song, w, h, env.fontScale)
    /** Android 13+：AGSL 后处理链与故障着色器（预览不做后处理）。 */
    private val shaders: SonnetShaders? = if (!staticMode && SonnetShaders.supported()) SonnetShaders(
        env.width.toFloat(), env.height.toFloat(), density,
        if (postEnabled) tuning.float("postProcessLensDistortion").toDouble() else 0.0,
        if (postEnabled) tuning.float("postProcessLensDispersion").toDouble() else 0.0,
        if (postEnabled) contrast else 0.0,
        if (postEnabled) tuning.float("postProcessRgbShift").toDouble() else 0.0,
        if (postEnabled) tuning.float("postProcessHalftone").toDouble() else 0.0,
        if (postEnabled) vignette else 0.0,
    ) else null

    private val program = compileSonnetProgram(env.lines, env.song.seed)
    private val measurer = SonnetMeasurer(theme.fontStyle)
    private val scenes = HashMap<Int, SSceneView>()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val caPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER; blendMode = BlendMode.SCREEN }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = FxFonts.typeface(FxFontStyle.SANS, 400) }
    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FxFonts.typeface(theme.fontStyle, if (theme.fontWeight != 700) theme.fontWeight else 700)
        textSize = 14f
        letterSpacing = 4f / 14f
    }
    private val baselineShift: Double = run {
        textPaint.typeface = FxFonts.typeface(theme.fontStyle, 700)
        textPaint.textSize = 100f
        val fm = textPaint.fontMetrics
        -(fm.ascent + fm.descent) / 2.0 / 100.0
    }

    // 后处理
    private val contrastPaint: Paint? = if (postEnabled && contrast > 0) Paint().apply {
        val v = (contrast + 1).toFloat()
        val o = -128f * (v - 1)
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(v, 0f, 0f, 0f, o, 0f, v, 0f, 0f, o, 0f, 0f, v, 0f, o, 0f, 0f, 0f, 1f, 0f)))
    } else null
    private val vignettePaint: Paint? = if (postEnabled && vignette > 0) Paint().apply {
        val n = 24
        val colors = IntArray(n)
        val stops = FloatArray(n)
        for (i in 0 until n) {
            val t = i / (n - 1.0)
            val s = tc01((t * 1.08 - .52) / (1.08 - .52))
            colors[i] = (((s * s * (3 - 2 * s) * vignette * .6).coerceIn(0.0, 1.0) * 255).roundToInt() shl 24)
            stops[i] = t.toFloat()
        }
        shader = RadialGradient((w / 2).toFloat(), (h / 2).toFloat(), (h * 1.08).toFloat(), colors, stops, Shader.TileMode.CLAMP)
    } else null
    private var grainBitmap: Bitmap? = null
    private val grainPaint: Paint? = if (postEnabled && grain > 0) Paint().apply {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val px = IntArray(size * size)
        val rnd = java.util.Random(tHash(env.song.seed))
        val amount = grain * .35
        for (i in px.indices) {
            val n = rnd.nextDouble() - .5
            val a = (abs(n) * amount * 255).roundToInt().coerceIn(0, 255)
            px[i] = (a shl 24) or (if (n > 0) 0xffffff else 0)
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        grainBitmap = bmp
        shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    } else null

    private var node: RenderNode? = null

    // ------------------------------------------------------------------ 建场景

    private fun glowStrengthOf(color: Int): Double {
        val v = maxOf((color shr 16) and 255, (color shr 8) and 255, color and 255).toDouble()
        val p = ((v - 110) / 50).coerceIn(0.0, 1.0)
        return p * p * (3 - 2 * p)
    }

    private fun keywordColor(text: String): Int? {
        val t = text.lowercase()
        return theme.wordColors.entries.firstOrNull { it.key.lowercase() == t }?.value
    }

    private fun buildScene(index: Int): SSceneView {
        val para = program.paragraphs[index]
        val sceneSeed = tHash("${program.seed}:${para.id}")
        val lines = ArrayList<SBgLine>()
        if (showBackgroundMg) {
            val count = (4 + mgDensity * 5).roundToInt()
            for (i in 0 until count) {
                lines += SBgLine(
                    ((sceneSeed + i * 97) % 997) / 997.0 * w, ((sceneSeed + i * 193) % 991) / 991.0 * h,
                    32.0 + ((sceneSeed + i * 43) % 180), if (i % 2 != 0) theme.secondary else theme.accent,
                    if (i % 3 == 0) 2.0 else 1.0, .12 + (i % 4) * .04,
                )
            }
        }
        val shots = para.shots.mapIndexed { si, shot -> buildShot(para, shot, si, sceneSeed) }
        return SSceneView(para, shots, lines, sceneSeed)
    }

    private fun buildShot(para: SParagraph, shot: SShot, shotIndex: Int, sceneSeed: Long): SShotView {
        val compiled = shot.lineIndices.mapNotNull { li -> para.lines.firstOrNull { it.sourceIndex == li } }
        val linesSegs = compiled.map { l -> l.segments.filter { isSonnetLayoutSegment(it) } }.filter { it.isNotEmpty() }
        val segments = linesSegs.flatten()
        val wordCount = max(1, segments.count { it.isWordLike })
        val heroScale = when (shot.kind) { SK_IMPACT -> 1.55; SK_QUIET -> .82; else -> 1.0 }
        val fontSize = max(24.0, min(112.0, (w / max(7.0, wordCount * 2.15)) * heroScale * env.fontScale))
        val placements = resolveSonnetTypographyLayout(linesSegs, shot.kind, w, h, fontSize, theme.fontWeight, measurer)
        val shotSeed = sceneSeed + shotIndex * 97L
        val mg = buildSonnetShotMg(shot.kind, theme.primary, theme.secondary, w, h, shotSeed, iconColor = theme.accent)
        val rnd = java.util.Random(shotSeed * 7919 + 17)
        val segViews = ArrayList<SSegView>()
        val under = ArrayList<Any>()
        val main = ArrayList<SGlyph>()
        var staffAdded = false
        for (p in placements) {
            val seg = segments[p.segmentIndex]
            if (seg.text == "♪") {
                if (staffAdded) continue
                staffAdded = true
            }
            val view = buildSegment(seg, p, fontSize, shot, para, rnd, under, main)
            segViews += view
        }
        val hero = placements.firstOrNull { it.role == SR_HERO }
        val poster = shot.kind == SK_POSTER
        val pivotX = if (poster) 0.0 else hero?.x ?: 0.0
        val pivotY = if (poster) 0.0 else hero?.y ?: 0.0
        val baseX = w * (if (poster) .5 else .5 + shot.camX)
        val baseY = h * (if (poster) .5 else .48 + shot.camY + if (shotIndex % 2 != 0) .025 else -.025)
        return SShotView(shot, segViews, under, main, baseX, baseY, pivotX, pivotY, mg)
    }

    private fun buildSegment(
        seg: TSegment, placement: SPlacement, baseFontSize: Double, shot: SShot, para: SParagraph,
        rnd: java.util.Random, under: MutableList<Any>, main: MutableList<SGlyph>,
    ): SSegView {
        val fs = baseFontSize * placement.fontScale
        val normalSeed = tHash("${seg.text}:${seg.startOffset}:${seg.endOffset}:${placement.segmentIndex}:normal-offset")
        var px = placement.x
        var py = placement.y
        if (placement.role == SR_SUPPORT) {
            val dist = ((normalSeed / 4294967295.0).coerceIn(0.0, 1.0) * 2 - 1) * fs * .3
            val na = placement.rotation + if (placement.layoutVertical) 0.0 else PI / 2
            px += cos(na) * dist
            py += sin(na) * dist
        }
        val emph = isSonnetEmphasis(placement.role)
        val isDecor = placement.role == SR_DECOR
        val glowColor = keywordColor(seg.text) ?: if (emph) theme.primary else theme.accent
        val weight = sonnetRoleWeight(theme.fontWeight, placement.role)
        val zDepth = if (!isDecor) 0.0 else if (rnd.nextDouble() > .5) .5 + rnd.nextDouble() * .8 else -.5 - rnd.nextDouble() * .8
        val glowStrength = if (glowEnabled && !isDecor) glowStrengthOf(glowColor) else 0.0

        if (seg.text == "♪") {
            val staff = SonnetStaff(baseFontSize, w, theme.primary, theme.accent, shot.startTime)
            val g = SGlyph(SG_STAFF, "", px, py, placement.enterX, placement.enterY, 0.0, placement.rotation, shot.startTime, shot.startTime + .5, 0.0, staff = staff)
            val guide = if (!isDecor) SonnetGuide.build(seg, px, py, placement.enterX, placement.enterY, placement.timingPhase, placement.role, theme, fs, shot.startTime, rnd) else null
            val view = SSegView(placement.role, fs, weight, glowColor, glowStrength, guide, null, listOf(g), listOf(g))
            g.seg = view
            main += g
            return view
        }

        // 逐字位置（sonnetGlyphLayout.ts）
        val graphs: List<TGraph> = seg.graphemes.ifEmpty {
            val chars = splitGraphemes(seg.text)
            chars.mapIndexed { i, ch ->
                val d = seg.endTime - seg.startTime
                TGraph(ch, seg.startTime + d * i / max(1, chars.size), seg.startTime + d * (i + 1) / max(1, chars.size))
            }
        }
        val advances = graphs.map { if (placement.vertical) fs * .9 else max(fs * .2, measurer.measure(it.char, weight, fs)) }
        val motionDur = sonnetGlyphMotionDuration(shot.startTime, shot.endTime)
        var cursor = -advances.sum() / 2
        val cosR = cos(placement.rotation)
        val sinR = sin(placement.rotation)
        val ghostDir: DoubleArray? = if (placement.role == SR_SEMI) {
            val sx = if (placement.layoutVertical) 1.0 else 0.0
            val sy = if (placement.layoutVertical) 0.0 else 1.0
            val c = cos(-placement.rotation); val s = sin(-placement.rotation)
            doubleArrayOf(sx * c - sy * s, sx * s + sy * c)
        } else null
        val ghostDuration = min(.7, max(.4, (shot.endTime - shot.startTime) * .12 + .1))
        val caOffset = if (isDecor) 0.0 else fs * (if (emph) .025 else .010)
        val glyphs = ArrayList<SGlyph>()
        graphs.forEachIndexed { i, gr ->
            val adv = advances[i]
            val lx = if (placement.vertical) 0.0 else cursor + adv / 2
            val ly = if (placement.vertical) cursor + adv / 2 else 0.0
            cursor += adv
            val stagger = if (i % 2 == 0) -1 else 1
            val ghosts = ghostDir?.let { d ->
                val side = if (normalSeed % 2 == 0L) 1 else -1
                listOf(
                    doubleArrayOf(d[0] * side * fs * .85, d[1] * side * fs * .85, .3),
                    doubleArrayOf(d[0] * side * 1.7 * fs * .85, d[1] * side * 1.7 * fs * .85, .16),
                )
            }
            glyphs += SGlyph(
                SG_TEXT, gr.char,
                px + lx * cosR - ly * sinR, py + lx * sinR + ly * cosR,
                placement.enterX + if (placement.vertical) stagger * fs * .28 else 0.0,
                placement.enterY + if (placement.vertical) 0.0 else stagger * fs * .24,
                stagger * (if (emph) .055 else .035), placement.rotation,
                gr.startTime, max(gr.startTime, gr.startTime + motionDur), zDepth,
                caOffset, ghosts, ghostDuration,
            )
        }
        val textGlyphs = glyphs.toList()
        main.addAll(textGlyphs)

        val textSeed = seg.text.sumOf { it.code } + placement.segmentIndex * 13
        val chorusEffect = para.kind == "chorus" || textSeed % 100 < 35
        val threshold = if (chorusEffect) 26 else 15
        val hasFrame = sonnetFrameDecorSpec(seg).first
        if (showFixedGeo && textSeed % 100 < threshold && !isDecor && seg.isWordLike && !hasFrame && glyphs.isNotEmpty()) {
            val first = glyphs[0]
            val bg = SGlyph(
                SG_BG, "", px, py, placement.enterX, placement.enterY, 0.0, placement.rotation,
                first.startTime, first.settleTime, -.5 - (textSeed % 5) * .1,
                textGeo = SonnetTextGeo(textSeed, chorusEffect, fs, w, theme),
            )
            glyphs.add(0, bg)
            under.add(0, bg)
        }
        val guide = if (!isDecor) SonnetGuide.build(seg, px, py, placement.enterX, placement.enterY, placement.timingPhase, placement.role, theme, fs, glyphs.firstOrNull()?.startTime ?: shot.startTime, rnd) else null
        val frame = SonnetFrameDecor.build(seg, placement, px, py, theme, fs, shot.startTime, shot.endTime, textGlyphs.firstOrNull()?.startTime ?: seg.startTime)
        if (frame != null) under.add(0, frame)
        val view = SSegView(placement.role, fs, weight, glowColor, glowStrength, guide, frame, glyphs, glyphs.filter { it.type != SG_BG })
        glyphs.forEach { it.seg = view }
        return view
    }

    private fun scene(index: Int) = scenes.getOrPut(index) { buildScene(index) }

    // ------------------------------------------------------------------ 每帧更新（sonnetShotFrame.ts）

    private fun focusAt(v: SShotView, t: Double, out: DoubleArray) {
        val ranges = v.focusRanges
        val logs = DoubleArray(ranges.size) { i ->
            val (a, b) = ranges[i]
            val s = min(a, b); val e = max(a, b)
            val d = if (t < s) s - t else if (t > e) t - e else 0.0
            -(d * d) / (2 * .35 * .35)
        }
        val maxLog = logs.maxOrNull() ?: 0.0
        val ws = DoubleArray(logs.size) { exp(logs[it] - maxLog) }
        val total = ws.sum()
        var fx = 0.0
        var fy = 0.0
        v.trackSegs.forEachIndexed { i, s ->
            val g = s.tracking
            if (g.isEmpty()) return@forEachIndexed
            val wgt = ws[i] / total
            val first = g.first(); val last = g.last()
            val cx = (first.baseX + last.baseX) / 2; val cy = (first.baseY + last.baseY) / 2
            var ex = first.baseX; var ey = first.baseY
            if (t >= last.startTime) { ex = last.baseX; ey = last.baseY }
            else if (t > first.startTime) {
                for (k in 0 until g.size - 1) {
                    val a = g[k]; val b = g[k + 1]
                    if (t < a.startTime || t > b.startTime) continue
                    val p = (t - a.startTime) / max(.001, b.startTime - a.startTime)
                    ex = a.baseX + (b.baseX - a.baseX) * p; ey = a.baseY + (b.baseY - a.baseY) * p
                    break
                }
            }
            fx += (cx + (ex - cx) * .5) * wgt
            fy += (cy + (ey - cy) * .5) * wgt
        }
        out[0] = fx; out[1] = fy
    }

    private val focusTmp = DoubleArray(2)
    private val focusSamples = arrayOf(DoubleArray(2), DoubleArray(2), DoubleArray(2), DoubleArray(2), DoubleArray(2))
    private val focusOffsets = doubleArrayOf(-1.0, -.5, 0.0, .5, 1.0)
    private val focusWeights = doubleArrayOf(1.0, 4.0, 6.0, 4.0, 1.0)

    private fun updateShot(v: SShotView, time: Double) {
        val shot = v.shot
        val progress = tc01((time - shot.startTime) / max(shot.endTime - shot.startTime, .001))
        val f = v.cam
        sMotionFrame(shot.kind, progress, f)
        val gap = max(0.0, time - shot.endTime)
        if (gap > 0) {
            val tail = SCamFrame()
            sMotionFrame(shot.kind, .8, tail)
            val drift = (1 - exp(-gap * .4)) * 2.0
            f.x += (f.x - tail.x) * drift; f.y += (f.y - tail.y) * drift
            f.scale += (f.scale - tail.scale) * drift; f.rotation += (f.rotation - tail.rotation) * drift
        }
        val breathW = easeSonnetInOut(tc01((time - v.revealDone) / 1.2))
        if (breathW > 0) {
            val tau = time * PI * 2
            val ph = v.breathPhase
            f.x += (sin(tau * .13 + ph) * .65 + sin(tau * .31 + ph * 1.7) * .35) * .006 * breathW
            f.y += (cos(tau * .11 + ph * 2.3) * .65 + sin(tau * .29 + ph * .9) * .35) * .006 * breathW
            f.scale += sin(tau * .09 + ph * 1.3) * .002 * breathW
            f.rotation += sin(tau * .07 + ph * 2.9) * .0015 * breathW
        }
        var focusX = v.pivotX
        var focusY = v.pivotY
        if (v.trackSegs.isNotEmpty()) {
            val ft = max(shot.startTime, min(time, shot.endTime))
            val s0 = min(shot.startTime, shot.endTime)
            val s1 = max(shot.startTime, shot.endTime)
            if (s0 == s1) { focusAt(v, min(s1, max(s0, ft)), focusTmp); focusX = focusTmp[0]; focusY = focusTmp[1] }
            else {
                for (k in 0 until 5) focusAt(v, min(s1, max(s0, ft + focusOffsets[k] * .12)), focusSamples[k])
                val c = focusSamples[2]
                var sx = 0.0; var sy = 0.0; var tw = 0.0
                for (k in 0 until 5) {
                    val p = focusSamples[k]
                    if ((p[0] - c[0]).pow(2) + (p[1] - c[1]).pow(2) > 96.0 * 96.0) continue
                    sx += p[0] * focusWeights[k]; sy += p[1] * focusWeights[k]; tw += focusWeights[k]
                }
                focusX = sx / tw; focusY = sy / tw
            }
        }
        v.px = v.pivotX + (focusX - v.pivotX) * camera
        v.py = v.pivotY + (focusY - v.pivotY) * camera
        v.scale = shot.camZoom * (1 + (f.scale - 1) * camera)
        v.rotation = (shot.camRotation + f.rotation) * camera
        v.sx = v.baseX + f.x * w * camera
        v.sy = v.baseY + f.y * h * camera
        if (beat.active) {
            v.scale *= beat.zoom
            v.rotation += beat.rotation
        }
        v.mg.progress = sonnetMgProgress(time, shot.cues, shot.startTime, shot.endTime)
        if (showBackgroundDecor) iconAnim.update(v.mg.decor, time, shot.cues, shot.startTime, shot.endTime, curAudio, beat)

        for (s in v.segs) for (g in s.glyphs) {
            val p = easeSonnetExpoOut(tc01((time - g.startTime) / max(g.settleTime - g.startTime, .08)))
            g.progress = p
            val waiting = time < g.startTime
            val offset = (1 - p) * motion
            g.alpha = if (waiting) 0.0 else .16 + p * .84
            g.scale = if (isSonnetEmphasis(s.role) && shot.kind == SK_IMPACT) .52 + p * .48 else .86 + p * .14
            val isGiant = s.role == SR_DECOR
            val isText = g.type == SG_TEXT
            g.visible = if (showOnlyText) isText && (!isGiant || showGiant)
            else (g.type != SG_BG || showBackgroundDecor) && (!isGiant || showGiant)
            val depth = g.zDepth
            g.x = g.baseX + g.enterX * offset + f.x * w * camera * depth * 2.5
            g.y = g.baseY + g.enterY * offset + f.y * h * camera * depth * 2.5
            g.scale *= 1 + depth * .45
            g.rotation = g.finalRotation + g.entryRotation * offset
            if (g.caOffset > 0) g.caCurrent = g.caOffset * (1 - easeSonnetInOut(p) * .8)
            if (g.ghosts != null) {
                val gp = tc01((time - g.startTime) / g.ghostDuration)
                g.ghostActive = g.visible && gp > 0 && gp < 1
                g.ghostEnvelope = if (gp <= .2) gp / .2 else (1 - (gp - .2) / .8).pow(2)
                g.ghostSpread = 1 - (1 - gp).pow(3)
            }
        }
    }

    // ------------------------------------------------------------------ 画

    private fun mulColor(c: Int, tint: Int): Int {
        fun ch(s: Int) = (((c shr s) and 255) * ((tint shr s) and 255) / 255) shl s
        return ch(16) or ch(8) or ch(0)
    }

    private fun setupText(p: Paint, s: SSegView) {
        p.typeface = FxFonts.typeface(theme.fontStyle, s.weight)
        p.textSize = s.fontSize.toFloat()
    }

    private fun drawGlyphText(c: Canvas, g: SGlyph, sceneAlpha: Double) {
        val s = g.seg
        val a = g.alpha * sceneAlpha
        if (a <= .003) return
        val save = c.save()
        c.translate(g.x.toFloat(), g.y.toFloat())
        c.rotate(Math.toDegrees(g.rotation).toFloat())
        c.scale(g.scale.toFloat(), g.scale.toFloat())
        setupText(textPaint, s)
        val base = (baselineShift * s.fontSize).toFloat()
        val outline = max(1.0, min(8.0, s.fontSize * .006)).toFloat()
        if (g.ghostActive) g.ghosts?.forEach { d ->
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = outline
            textPaint.clearShadowLayer()
            textPaint.color = sArgb(s.glowColor, a * g.ghostEnvelope * d[2])
            c.drawText(g.char, (d[0] * g.ghostSpread).toFloat(), (d[1] * g.ghostSpread).toFloat() + base, textPaint)
        }
        if (s.role == SR_DECOR) {
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = outline
            textPaint.clearShadowLayer()
            textPaint.color = sArgb(s.glowColor, a * .2)
        } else {
            textPaint.style = Paint.Style.FILL
            textPaint.color = sArgb(theme.primary, a)
            if (s.glowStrength > 0) {
                val blur = max(12.0, s.fontSize * .18)
                textPaint.setShadowLayer((blur * .5).toFloat(), 0f, 0f, sArgb(s.glowColor, min(1.0, .8 * s.glowStrength * a * glowBoost)))
            } else textPaint.clearShadowLayer()
        }
        c.drawText(g.char, 0f, base, textPaint)
        textPaint.clearShadowLayer()
        c.restoreToCount(save)
    }

    private fun drawGlyphCa(c: Canvas, g: SGlyph, sceneAlpha: Double) {
        val s = g.seg
        val a = g.alpha * sceneAlpha
        if (a <= .003 || g.caOffset <= 0 || !g.visible || showOnlyText) return
        val save = c.save()
        c.translate(g.x.toFloat(), g.y.toFloat())
        c.rotate(Math.toDegrees(g.rotation).toFloat())
        c.scale(g.scale.toFloat(), g.scale.toFloat())
        setupText(caPaint, s)
        val base = (baselineShift * s.fontSize).toFloat()
        val o = g.caCurrent.toFloat()
        val ca = if (isSonnetEmphasis(s.role)) .8 else .5
        caPaint.color = sArgb(mulColor(theme.primary, 0x00ffff), a * ca)
        c.drawText(g.char, -o, o * .5f + base, caPaint)
        caPaint.color = sArgb(mulColor(theme.primary, 0xff0044), a * ca)
        c.drawText(g.char, o, -o * .5f + base, caPaint)
        c.restoreToCount(save)
    }

    private fun drawGlyphShape(c: Canvas, g: SGlyph, time: Double, sceneAlpha: Double) {
        val a = g.alpha * sceneAlpha
        if (!g.visible || a <= .003) return
        val save = c.save()
        c.translate(g.x.toFloat(), g.y.toFloat())
        c.rotate(Math.toDegrees(g.rotation).toFloat())
        c.scale(g.scale.toFloat(), g.scale.toFloat())
        g.textGeo?.draw(c, a, paint, path)
        g.staff?.draw(c, time, a, paint, path)
        c.restoreToCount(save)
    }

    private fun drawShot(c: Canvas, v: SShotView, time: Double, sceneAlpha: Double) {
        val save = c.save()
        c.translate(v.sx.toFloat(), v.sy.toFloat())
        c.rotate(Math.toDegrees(v.rotation).toFloat())
        c.scale(v.scale.toFloat(), v.scale.toFloat())
        c.translate(-v.px.toFloat(), -v.py.toFloat())
        val mg = v.mg
        if (showBackgroundMg || showFixedGeo || showBackgroundDecor) {
            val lineAlpha = sceneAlpha * (if (beat.active) beat.lineAlpha else 1.0)
            if (showBackgroundMg) mg.geo?.draw(c, mg.progress, paint, path, lineAlpha)
            if (showFixedGeo && mg.fixedParts.isNotEmpty()) {
                val s2 = c.save()
                c.rotate(Math.toDegrees(-v.rotation).toFloat())
                for (part in mg.fixedParts) part.draw(c, mg.progress, paint, path, lineAlpha)
                c.restoreToCount(s2)
            }
            if (showBackgroundMg) mg.bg.draw(c, mg.progress, paint, path, lineAlpha)
            if (showBackgroundDecor) {
                val f = v.cam
                val s2 = c.save()
                c.translate((f.x * w * camera * .4).toFloat(), (f.y * h * camera * .4).toFloat())
                c.rotate(Math.toDegrees((time - v.shot.startTime) * .05).toFloat())
                val ps = (1 + (f.scale - 1) * .3).toFloat()
                c.scale(ps, ps)
                for (d in mg.decor) {
                    if (d.shape == "icon") drawSonnetIcon(c, d, paint, sceneAlpha)
                    else drawSonnetDecorShape(c, d, paint, path, sceneAlpha)
                }
                c.restoreToCount(s2)
            }
        }
        if (showGuide) for (s in v.segs) {
            val g = s.guide ?: continue
            if (time < g.startTime || time > g.endTime) continue
            g.draw(c, tc01((time - g.startTime) / max(.001, g.endTime - g.startTime)), g.maxAlpha * sceneAlpha, paint, path)
        }
        for (u in v.under) {
            when (u) {
                is SonnetFrameDecor -> if (showFixedGeo) u.draw(c, tc01((time - u.startTime) / max(.001, u.endTime - u.startTime)), sceneAlpha, paint, path)
                is SGlyph -> drawGlyphShape(c, u, time, sceneAlpha)
            }
        }
        if (!showOnlyText) for (g in v.main) if (g.type == SG_TEXT) drawGlyphCa(c, g, sceneAlpha)
        for (g in v.main) {
            if (!g.visible) continue
            if (g.type == SG_TEXT) drawGlyphText(c, g, sceneAlpha) else drawGlyphShape(c, g, time, sceneAlpha)
        }
        c.restoreToCount(save)
    }

    private fun activeShotIndex(scene: SSceneView, time: Double): Int {
        for (i in scene.shots.indices.reversed()) if (time >= scene.shots[i].shot.startTime) return i
        return 0
    }

    private fun drawSceneContent(c: Canvas, scene: SSceneView, active: Int, time: Double, shaderPost: Boolean) {
        val sh = shaders
        val cp = if (shaderPost && sh != null && sh.hasContrast) null else contrastPaint
        val layer = if (cp != null) c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), cp) else -1
        if (showBackgroundMg) {
            paint.style = Paint.Style.FILL
            paint.color = sArgb(theme.background, .10)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.BUTT
            for (l in scene.lines) {
                paint.strokeWidth = l.width.toFloat()
                paint.color = sArgb(l.color, l.alpha)
                c.drawLine(l.x.toFloat(), l.y.toFloat(), min(w, l.x + l.len).toFloat(), l.y.toFloat(), paint)
            }
        }
        if (frameMode == "full" && !showOnlyText && theme.name.isNotEmpty()) {
            val s = c.save()
            c.translate(20f, (h - 20).toFloat())
            c.rotate(-90f)
            namePaint.color = sArgb(theme.primary, .2)
            c.drawText("[ THEME ] ${theme.name.uppercase()}", 0f, -namePaint.fontMetrics.descent, namePaint)
            c.restoreToCount(s)
        }
        scene.shots.getOrNull(active)?.let { drawShot(c, it, time, 1.0) }
        if (!(shaderPost && sh != null && sh.hasVignette)) vignettePaint?.let { c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), it) }
        grainPaint?.let { gp ->
            val s2 = c.save()
            c.scale(1 / density, 1 / density)
            c.drawRect(0f, 0f, env.width.toFloat(), env.height.toFloat(), gp)
            c.restoreToCount(s2)
        }
        if (layer >= 0) c.restoreToCount(layer)
    }

    private fun glitchHash(a: Double, b: Double): Double {
        val v = sin(a * 12.9898 + b * 78.233) * 43758.5453
        return v - floor(v)
    }

    /** 单色故障：横向条带按种子错位（sonnetGlitchFilter.ts 的条带部分）。 */
    private fun drawGlitched(c: Canvas, amount: Double, seed: Double, draw: (Canvas) -> Unit) {
        val bounds = sortedSetOf(0.0, 1.0)
        for (k in 1 until 14) bounds += k / 14.0
        for (k in 1 until 58) bounds += k / 58.0
        val edges = bounds.toList()
        class Band(val y0: Double, val y1: Double, val shift: Double)
        val bands = ArrayList<Band>()
        for (i in 0 until edges.size - 1) {
            val y0 = edges[i]; val y1 = edges[i + 1]
            val mid = (y0 + y1) / 2
            val cb = floor(mid * 14)
            val fb = floor(mid * 58)
            val cn = glitchHash(cb, seed)
            val fnz = glitchHash(fb + 41, seed * 1.37)
            val cg = if (cn >= .58) 1.0 else 0.0
            val fg = if (fnz >= .88) 1.0 else 0.0
            val shift = ((glitchHash(cb + 17, seed) * 2 - 1) * cg * amount * .1 + (glitchHash(fb + 73, seed) * 2 - 1) * fg * amount * .037) * w
            val last = bands.lastOrNull()
            if (last != null && abs(last.shift - shift) < 1e-9) bands[bands.size - 1] = Band(last.y0, y1, shift)
            else bands += Band(y0, y1, shift)
        }
        val shifted = bands.filter { abs(it.shift) > .01 }
        val base = c.save()
        for (b in shifted) c.clipOutRect(0f, (b.y0 * h).toFloat(), w.toFloat(), (b.y1 * h).toFloat())
        draw(c)
        c.restoreToCount(base)
        for (b in shifted) {
            val s = c.save()
            c.clipRect(0f, (b.y0 * h).toFloat(), w.toFloat(), (b.y1 * h).toFloat())
            c.translate((-b.shift).toFloat(), 0f)
            draw(c)
            c.restoreToCount(s)
        }
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val c = canvas
        val time = frame.time
        val paras = program.paragraphs
        curAudio = frame.audio
        beat.update(frame, smartBeat)
        glowBoost = if (beat.active) (haloBase + (1 - haloBase) * min(1.0, beat.flare)) / haloBase else 1.0
        val creditsFrame = if (paras.isNotEmpty() && credits.hasContent) sonnetCreditsFrame(time, paras.last().endTime) else null
        val save = c.save()
        c.scale(density, density)
        if (paras.isNotEmpty()) {
            val index = sonnetParagraphAt(program, time)
            scenes.keys.filter { it < index - 1 || it > index + 1 }.forEach { scenes.remove(it) }
            val scene = scene(index)
            val active = activeShotIndex(scene, time)
            scene.shots.getOrNull(active)?.let { updateShot(it, time) }
            // 转场帧：分镜之间优先，其次段落进出。
            val trSeed = tHash("${program.seed}:${scene.paragraph.id}:transition-frame")
            val prevTr = if (index > 0) paras[index - 1].transitionOut else null
            val enterDur = if (prevTr != null) max(.16, min(.3, prevTr.endTime - prevTr.startTime)) else 0.0
            val entering = transitionsEnabled && prevTr != null && time >= scene.paragraph.startTime && time <= scene.paragraph.startTime + enterDur
            val paraFrame = if (entering) {
                val since = time - scene.paragraph.startTime
                if (since < 0 || since > enterDur) S_IDLE else sTrEffect(prevTr!!.kind, false, since / max(enterDur, .001), trSeed.toDouble())
            } else {
                val tr = scene.paragraph.transitionOut
                if (!transitionsEnabled || tr == null || time < tr.startTime) S_IDLE
                else sTrEffect(tr.kind, true, (time - tr.startTime) / max(tr.endTime - tr.startTime, .001), trSeed.toDouble())
            }
            val shotFrame = sShotTransition(scene.shots.map { it.shot }, active, time, transitionsEnabled, trSeed)
            val tf = if (shotFrame !== S_IDLE) shotFrame else paraFrame
            val finalScene = index == paras.lastIndex && creditsFrame != null
            drawScene(c, scene, active, time, tf, if (finalScene) creditsFrame!!.lyricAlpha else 1.0, if (finalScene) creditsFrame!!.lyricBlur else 0.0)
        }
        if (creditsFrame != null && creditsFrame.active && !showOnlyText) credits.draw(c, creditsFrame, paint)
        if (!showOnlyText && frameMode != "none") drawSonnetFrameOverlay(c, w, h, theme.primary, paint, path, starPaint)
        c.restoreToCount(save)
        if (paras.isNotEmpty() && !staticMode) {
            val index = sonnetParagraphAt(program, time)
            if (index + 1 < paras.size && !scenes.containsKey(index + 1)) scene(index + 1)
            else if (index - 1 >= 0 && !scenes.containsKey(index - 1)) scene(index - 1)
        }
    }

    private fun drawScene(c: Canvas, scene: SSceneView, active: Int, time: Double, tf: STrFrame, lyricAlpha: Double, outroBlur: Double) {
        val alpha = (tf.alpha * lyricAlpha).coerceIn(0.0, 1.0)
        if (alpha <= .002) return
        val hw = c.isHardwareAccelerated
        val sh = if (hw && Build.VERSION.SDK_INT >= 33) shaders else null
        // 故障：转场的和节拍撕裂取较强的一个（createSonnetPixiRuntime 的 beatTearWins）
        val beatWins = beat.active && beat.tear > tf.glitch
        val glitch = if (beatWins) beat.tear else tf.glitch
        val glitchSeed = if (beatWins) beat.tearSeed else tf.glitchSeed
        val blur = hypot(tf.blur, outroBlur)
        val shaderPost = sh?.post != null
        val content: (Canvas) -> Unit = { cc -> drawSceneContent(cc, scene, active, time, shaderPost) }
        val layer = if (alpha < .999) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (alpha * 255).roundToInt()) else -1
        val blurOk = blur > .01 && hw && Build.VERSION.SDK_INT >= 31
        val shaderGlitch = glitch > .01 && sh != null
        if (blurOk || shaderPost || shaderGlitch) {
            val n = recordNode(content)
            if (Build.VERSION.SDK_INT >= 31) {
                var e: RenderEffect? = sh?.post
                if (shaderGlitch) sh!!.glitch(glitch, glitchSeed)?.let { e = chainEffect(it, e) }
                if (blurOk) {
                    val r = (blur * density * .6).toFloat().coerceAtLeast(.1f)
                    e = chainEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP), e)
                }
                n.setRenderEffect(e)
            }
            if (glitch > .01 && !shaderGlitch) drawGlitched(c, glitch, glitchSeed) { cc -> drawNode(cc, n) } else drawNode(c, n)
        } else if (glitch > .01) {
            if (hw) {
                val n = recordNode(content)
                if (Build.VERSION.SDK_INT >= 31) n.setRenderEffect(null)
                drawGlitched(c, glitch, glitchSeed) { cc -> drawNode(cc, n) }
            } else drawGlitched(c, glitch, glitchSeed, content)
        } else content(c)
        if (layer >= 0) c.restoreToCount(layer)
    }

    @androidx.annotation.RequiresApi(31)
    private fun chainEffect(outer: RenderEffect, inner: RenderEffect?): RenderEffect =
        if (inner == null) outer else RenderEffect.createChainEffect(outer, inner)

    private fun recordNode(content: (Canvas) -> Unit): RenderNode {
        val n = node ?: RenderNode("sonnet").also { node = it }
        n.setPosition(0, 0, env.width, env.height)
        val rc = n.beginRecording(env.width, env.height)
        rc.scale(density, density)
        content(rc)
        n.endRecording()
        return n
    }

    /** RenderNode 以设备像素录制；当前画布已按 density 缩放，画的时候先缩回去。 */
    private fun drawNode(c: Canvas, n: RenderNode) {
        val s = c.save()
        c.scale(1 / density, 1 / density)
        c.drawRenderNode(n)
        c.restoreToCount(s)
    }

    override fun release() {
        scenes.clear()
        node?.discardDisplayList()
        node = null
        grainBitmap?.recycle()
        grainBitmap = null
    }
}
