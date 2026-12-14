// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 凝彩（tempera）：移植自 folia-major visualizer/tempera。成片的色块与细密网点随镜头缓缓重组，
// 歌词逐字落进每个构图留出的区域；字压过色块时按底下的明暗翻成纸色或墨色（文字动态反色）。
// 整首歌编成段落 → 镜头，每个镜头从十三族共一百二十一种构图里挑一种（TemperaComp*.kt），
// 段落之间三种转场（色块擦除、镜头平移、形状带出）。全部用 Canvas 画：构图是保留模式的 Path 节点树，
// 反色用两层 ColorMatrix 的 saveLayer 重放本帧已画的背景做阈值，再用字形 DST_IN 裁出来。
// 鼓点墨染（TemperaExtras.kt）开着时同时打开景深：镜头平移的升降、背景 / 回声层的视差、按字号分远近的字深与
// 水印虚化。片尾卡在最后一段之后浮出；镜头畸变 / RGB 偏移 / 对比度 / 暗角在 Android 13+ 用 AGSL 后处理链
// （与十四行共用 SonnetShaders），转场模糊用 RenderEffect（Android 12+）。
// 与上游的差别：没有用户图片层（宿主没有选图界面）；墨染的鼓点来自实时节拍冲击（上游用离线鼓点分析）；
// 分词用 ICU（上游 jieba / BudouX），测宽用 Paint；反色的背景里，更早镜头的字按未反色的墨色计；
// 没有换歌交接动画（每首歌重新建渲染器）。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val TEMPERA_SETTINGS = listOf(
    FxSettingGroup("动态与调色", listOf(
        FxSetting.Slider("cameraIntensity", "镜头运动强度", 1f, 0f, 2f, .05f),
        FxSetting.Slider("glyphMotion", "逐字动势", 1f, 0f, 2f, .05f),
        FxSetting.Slider("glyphSettleStretch", "逐字入场时序", .5f, 0f, 1f, .05f, hint = "0 = 每个字一闪就落位；1 = 入场拉满整句"),
        FxSetting.Choice("colorMode", "色彩模式", "duo", listOf("duo" to "主题双色", "mono" to "黑白灰", "gradient" to "封面渐变")),
    )),
    FxSettingGroup("鼓点与景深", listOf(
        FxSetting.Toggle("inkFlash", "鼓点墨染", false, hint = "随鼓点泼出墨云，同时打开下面的景深效果"),
        FxSetting.Slider("depthOfField", "景深", 1f, 0f, 2f, .05f, hint = "背景与回声层的视差、水印虚化"),
        FxSetting.Slider("depthPan", "镜头升降", 1f, 0f, 2f, .05f),
        FxSetting.Slider("glyphDepth", "字深", 1f, 0f, 2f, .05f, hint = "小字退远变淡、跟镜头慢半拍"),
    )),
    FxSettingGroup("显示内容", listOf(
        FxSetting.Toggle("showBlocks", "色块场景", true),
        FxSetting.Toggle("showDecor", "装饰元素", true),
        FxSetting.Toggle("showCornerMarks", "边角线框", true),
        FxSetting.Toggle("textInversion", "文字动态反色", true),
        FxSetting.Toggle("enableTransitions", "转场", true),
    )),
    FxSettingGroup("歌词分镜", listOf(
        FxSetting.Toggle("wholeLineLyrics", "整句显示歌词", false, hint = "每个镜头放一整句，不再按词切分"),
    )),
    FxSettingGroup("后处理", listOf(
        FxSetting.Toggle("postProcessEnabled", "后处理", true),
        FxSetting.Slider("postProcessGrain", "颗粒", .2f, 0f, 1f, .05f),
        FxSetting.Slider("postProcessContrast", "对比度", 0f, 0f, 1f, .05f),
        FxSetting.Slider("postProcessRgbShift", "RGB 偏移", 0f, 0f, 1f, .05f, hint = "需要 Android 13+"),
        FxSetting.Slider("postProcessVignette", "暗角", .85f, 0f, 2f, .05f),
        FxSetting.Slider("postProcessLensDistortion", "镜头畸变", .3f, 0f, 2f, .05f, hint = "需要 Android 13+"),
    )),
)

internal val TemperaStyle = FxStyle(
    id = "tempera",
    label = "凝彩",
    description = "成片的色块与细密网点缓缓重组，歌词压过颜色时翻出反色",
    order = 27,
    previewSeed = "tempera",
    glyph = FxGlyphs.TEMPERA,
    settings = TEMPERA_SETTINGS,
    quickControls = listOf("colorMode", "textInversion"),
    backdrop = FxBackdrop.SHARED,
    create = ::TemperaRenderer,
)

// ---------------------------------------------------------------------------------------------
// 转场（temperaTransitions.ts / temperaSceneFrame.ts）

private class TTrFrame(
    val x: Double = 0.0, val y: Double = 0.0, val scale: Double = 1.0, val rotation: Double = 0.0,
    val alpha: Double = 1.0, val wipe: Double = 0.0, val wipeAngle: Double = 0.0, val blur: Double = 0.0,
)

private val IDLE_TR = TTrFrame()

private fun trEffect(kind: String, exit: Boolean, progress: Double, flow: Double): TTrFrame {
    val linear = tc01(progress)
    val eased = easeTInOut(linear)
    val fx = cos(flow); val fy = sin(flow)
    return when (kind) {
        TR_BLOCK_WIPE -> TTrFrame(wipe = if (exit) eased else 1 + eased, wipeAngle = flow)
        TR_CAMERA_PAN -> {
            val travel = .5
            val offset = if (exit) eased * travel else -(1 - eased) * travel
            TTrFrame(
                x = fx * offset, y = fy * offset, scale = 1 + (if (exit) eased else 1 - eased) * .03,
                alpha = if (exit) 1 - tc01((linear - .72) / .28) else tc01(linear / .3), wipeAngle = flow,
            )
        }
        else -> {
            val drift = (if (exit) eased else eased - 1) * .09
            val away = if (exit) eased else 1 - eased
            TTrFrame(
                x = fx * drift, y = fy * drift, scale = 1 + away * .07,
                alpha = if (exit) 1 - tc01((linear - .55) / .45) else tc01(linear / .45), wipeAngle = flow, blur = away * 6,
            )
        }
    }
}

private fun trEnter(kind: String?, since: Double, duration: Double, enabled: Boolean, flow: Double): TTrFrame {
    if (!enabled || kind == null || since < 0 || since > duration) return IDLE_TR
    return trEffect(kind, false, since / max(duration, .001), flow)
}

private fun trExit(p: TParagraph, time: Double, enabled: Boolean): TTrFrame {
    val tr = p.transitionOut
    if (!enabled || tr == null || time < tr.startTime) return IDLE_TR
    val progress = (time - tr.startTime) / max(tr.endTime - tr.startTime, .001)
    return trEffect(tr.kind, true, progress, p.shots.lastOrNull()?.flowAngle ?: 0.0)
}

// ---------------------------------------------------------------------------------------------
// 镜头运动（temperaCamera.ts）

private fun camInOut(v: Double): Double {
    val t = tc01(v)
    return if (t < .5) 4 * t * t * t else 1 - Math.pow(-2 * t + 2, 3.0) / 2
}

private fun lerpD(a: Double, b: Double, t: Double) = a + (b - a) * t

private class TCamFrame { var x = 0.0; var y = 0.0; var scale = 1.0; var rotation = 0.0 }

private fun cameraFrame(shot: TShot, progress: Double, out: TCamFrame) {
    val c = tc01(progress)
    val amount = c * .5 + camInOut(c) * .5 + max(0.0, progress - 1) * .35
    out.x = lerpD(shot.camera.x, shot.cameraEnd.x, amount)
    out.y = lerpD(shot.camera.y, shot.cameraEnd.y, amount)
    out.scale = lerpD(shot.camera.zoom, shot.cameraEnd.zoom, amount)
    out.rotation = lerpD(shot.camera.rotation, shot.cameraEnd.rotation, amount)
}

private const val BREATH_OFFSET = .006
private const val BREATH_SCALE = .002
private const val BREATH_ROTATION = .0015

// ---------------------------------------------------------------------------------------------
// 场景（temperaSceneBuilder.ts / temperaTextView.ts）

private const val SHADOW_X = .06
private const val SHADOW_Y = .08
private const val SHADOW_ALPHA = .34

private const val BACK_PARALLAX = .55
private const val FRONT_PARALLAX = 1.6
private const val TEMPERA_BACK_BLUR = 1.6
private const val DEPTH_FAR_SIZE = .4
private const val FAR_GLYPH_ALPHA = .5
private const val MIN_GLYPH_SHADE = .2
private const val GLYPH_LEAD_NEAR = .5
private const val GLYPH_LAG_FAR = .4
private const val GLYPH_PARALLAX_CAP = .07
private val PAN_DIRECTIONS = arrayOf(doubleArrayOf(0.0, -1.0), doubleArrayOf(0.0, 1.0), doubleArrayOf(-1.0, 0.0), doubleArrayOf(1.0, 0.0))
private const val RISE_ENTER = .2
private const val RISE_ENTER_SECONDS = .9
private const val RISE_DRIFT = .18

private class TGlyphView(val p: TPlacement, val shadowDX: Double, val shadowDY: Double) {
    val f = TGlyphFrame()
    /** 0 = 最远（最小的字），1 = 最近。 */
    var depth = 1.0
    var dX = 0.0
    var dY = 0.0
    var shade = 1.0
}

private class TShotView(
    val shot: TShot,
    val blocks: TBlocks,
    val glyphs: List<TGlyphView>,
    val fragments: List<TFragment>,
    val watermark: TWatermark?,
    val baseFontSize: Double,
    val revealDoneTime: Double,
    val idHash: Long,
) {
    val matrix = Matrix()
    var alpha = 1.0
    var visible = false
    /** 景深视差：背景层（水印）与前景层（回声）在镜头里的额外位移。 */
    var backDX = 0.0
    var backDY = 0.0
    var frontDX = 0.0
    var frontDY = 0.0
}

private class TSceneView(val paragraph: TParagraph, val shots: List<TShotView>, val screentone: TNode?) {
    val matrix = Matrix()
    var alpha = 1.0
}

// ---------------------------------------------------------------------------------------------
// 渲染器

internal class TemperaRenderer(private val env: FxEnv) : FxRenderer {
    private val tuning = env.tuning
    private val density = max(1f, env.density)
    /** 上游以 CSS 像素排版（线宽、最小字号都按它定），这里把画布缩到同样的逻辑尺寸。 */
    private val w = max(env.width / density, 1f).toDouble()
    private val h = max(env.height / density, 1f).toDouble()
    private val staticMode = env.preview
    private val showBlocks = tuning.bool("showBlocks")
    private val showDecor = tuning.bool("showDecor")
    private val showCornerMarks = tuning.bool("showCornerMarks")
    private val textInversion = tuning.bool("textInversion")
    private val transitionsEnabled = tuning.bool("enableTransitions") && !staticMode
    private val cameraIntensity = tuning.float("cameraIntensity").toDouble()
    private val glyphMotionAmount = tuning.float("glyphMotion").toDouble()
    private val settleStretch = tuning.float("glyphSettleStretch").toDouble()
    private val postEnabled = tuning.bool("postProcessEnabled") && !staticMode
    private val grain = tuning.float("postProcessGrain").toDouble()
    private val vignette = tuning.float("postProcessVignette").toDouble()
    private val inkOn = tuning.bool("inkFlash") && !staticMode
    private val depthOfField = tuning.float("depthOfField").toDouble()
    private val depthPan = tuning.float("depthPan").toDouble()
    private val glyphDepthAmount = tuning.float("glyphDepth").toDouble()
    /** 上游 depthMix：墨染开着时为 1（设置一改就重建渲染器，不用逐帧缓动）。 */
    private val depthMix = if (inkOn) 1.0 else 0.0
    /** 景深模糊：水印按 1.6 × 景深 × 宽/1280 虚化（上游 replaceWithBlurred）。 */
    private val watermarkBlur: BlurMaskFilter? = (TEMPERA_BACK_BLUR * depthOfField * w / 1280).takeIf { depthMix > 0 && it > .05 }
        ?.let { BlurMaskFilter(it.toFloat(), BlurMaskFilter.Blur.NORMAL) }
    /** 场景后处理（applyTemperaScenePostProcess）：畸变、对比度 ×0.5、RGB 偏移、暗角；Android 13+。 */
    private val shaders: SonnetShaders? = if (postEnabled) SonnetShaders(
        env.width.toFloat(), env.height.toFloat(), density,
        tuning.float("postProcessLensDistortion").toDouble(), 0.0,
        tuning.float("postProcessContrast").toDouble() * .5,
        tuning.float("postProcessRgbShift").toDouble(), 0.0, vignette,
    ) else null
    private val contrastFallback: Paint? = (tuning.float("postProcessContrast") * .5f).takeIf { postEnabled && it > 0 }?.let { k ->
        val v = k + 1
        val o = -128f * (v - 1)
        Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                v, 0f, 0f, 0f, o, 0f, v, 0f, 0f, o, 0f, 0f, v, 0f, o, 0f, 0f, 0f, 1f, 0f,
            )))
        }
    }
    private val sceneNodes = arrayOfNulls<RenderNode>(2)
    private val inkFlash = TemperaInkFlash(density)
    private val credits: TemperaCreditsPoster? by lazy {
        TemperaCreditsPoster(palette, env.song, env.theme, w, h, env.fontScale, showDecor).takeIf { it.hasContent && !staticMode }
    }
    private val animScale = when (env.theme.intensity) {
        FxIntensity.CALM -> .65
        FxIntensity.CHAOTIC -> 1.35
        else -> 1.0
    }

    private val palette = resolveTemperaPalette(env.theme, tuning.string("colorMode").ifEmpty { "duo" }, env.song.coverColors)
    private val program = compileTemperaProgram(env.lines, env.song.seed, tuning.bool("wholeLineLyrics"))
    private val typeface = FxFonts.typeface(env.theme.fontStyle, env.theme.fontWeight)
    private val measurer = TMeasurer(Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = this@TemperaRenderer.typeface })
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = this@TemperaRenderer.typeface
        textAlign = Paint.Align.CENTER
    }
    /** 字框中心到基线的距离（按字号 1 计）：Pixi 的 anchor 0.5 以 ascent..descent 的中点为中心。 */
    private val baselineShift: Double = run {
        textPaint.textSize = 100f
        val fm = textPaint.fontMetrics
        -(fm.ascent + fm.descent) / 2.0 / 100.0
    }
    private val wordRanges = HashMap<Int, List<FxColorRange>>()

    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scenes = HashMap<Int, TSceneView>()

    // 反色层
    private val thresholdPaint = Paint()
    private val tonePaint = Paint()
    private val dstInPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val tintPaint = Paint()
    private val tint: IntArray? = palette.textGradient?.takeIf { it.size >= 2 }

    // 后处理
    private val vignettePaint: Paint? = if (vignette > 0) Paint().apply {
        val n = 24
        val colors = IntArray(n)
        val stops = FloatArray(n)
        for (i in 0 until n) {
            val t = i / (n - 1.0)
            val d = t * 1.08
            val s = tc01((d - .52) / (1.08 - .52))
            val a = (s * s * (3 - 2 * s) * vignette * .6).coerceIn(0.0, 1.0)
            colors[i] = ((a * 255).roundToInt() shl 24)
            stops[i] = t.toFloat()
        }
        shader = RadialGradient((w / 2).toFloat(), (h / 2).toFloat(), (h * 1.08).toFloat(), colors, stops, Shader.TileMode.CLAMP)
    } else null
    private var grainBitmap: Bitmap? = null
    private val grainPaint: Paint? = if (grain > 0 && postEnabled) Paint().apply {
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

    private val camFrame = TCamFrame()
    private val tmpRect = RectF()
    private val backdrop = ArrayList<(Canvas) -> Unit>()
    private var pendingWipe: Triple<Double, Double, Int>? = null
    private val wipePath = Path()

    init {
        // 文字反色：灰度阈值（离墨色近 → 1 = 纸色）……
        val inkLum = tLum(palette.ink) / 255.0
        val paperLum = tLum(palette.paper) / 255.0
        val s = if (inkLum >= paperLum) 1.0 else -1.0
        val k = 40.0 * s
        val mid = (inkLum + paperLum) / 2 * 255
        val off = (127.5 - k * mid).toFloat()
        val kr = (k * .2126).toFloat(); val kg = (k * .7152).toFloat(); val kb = (k * .0722).toFloat()
        thresholdPaint.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            kr, kg, kb, 0f, off,
            kr, kg, kb, 0f, off,
            kr, kg, kb, 0f, off,
            0f, 0f, 0f, 0f, 255f,
        )))
        // ……再把 0..1 映射成 墨色..纸色。
        fun ch(c: Int, shift: Int) = ((c shr shift) and 0xff).toFloat()
        val ink = palette.ink; val paper = palette.paper
        tonePaint.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            (ch(paper, 16) - ch(ink, 16)) / 255f, 0f, 0f, 0f, ch(ink, 16),
            (ch(paper, 8) - ch(ink, 8)) / 255f, 0f, 0f, 0f, ch(ink, 8),
            (ch(paper, 0) - ch(ink, 0)) / 255f, 0f, 0f, 0f, ch(ink, 0),
            0f, 0f, 0f, 1f, 0f,
        )))
    }

    // ------------------------------------------------------------------ 建场景

    private fun rangesOf(line: TLine) = wordRanges.getOrPut(line.sourceIndex) { wordColorRanges(line.line.text, env.theme.wordColors) }

    private fun buildScene(index: Int): TSceneView {
        val para = program.paragraphs[index]
        val sceneSeed = tHash("${program.seed}:${para.id}")
        val screentone = if (showBlocks) {
            val spacing = max(26.0, sqrt(w * h / 6000))
            drawSquareMarks(buildDotGrid(w, h, spacing, 1.6), palette.tone4, .05)
        } else null
        val shots = para.shots.mapIndexed { si, shot ->
            val entries = shot.slices.mapNotNull { sl ->
                val line = program.byIndex[sl.lineIndex] ?: return@mapNotNull null
                val from = sl.segmentStart.coerceIn(0, line.segments.size)
                val to = sl.segmentEnd.coerceIn(from, line.segments.size)
                val segs = line.segments.subList(from, to).filter { it.text.trim().isNotEmpty() }
                if (segs.isEmpty()) null else line to segs
            }
            val lines = entries.map { it.second }
            val colors = entries.map { (line, segs) ->
                val ranges = rangesOf(line)
                segs.map { seg -> ranges.firstOrNull { it.start < seg.endOffset && seg.startOffset < it.end }?.color }
            }
            val maxG = max(3, lines.maxOfOrNull { l -> l.sumOf { it.graphemes.size } } ?: 0)
            val baseFont = max(34.0, min(150.0, w / max(5.0, maxG * 1.05) * 1.5)) * env.fontScale
            val shotSeed = sceneSeed + si * 97L
            val blocks = TBlocks(shotSeed, shot.flowAngle, w, h)
            val gradient = palette.gradient?.takeIf { it.size > 1 }?.let { TGradient(it, tHash01(shotSeed, 3, 197) * PI * 2) }
            drawTemperaComposition(TCtx(
                shot.kind, palette, shot.decor, w, h, shotSeed, showDecor,
                blocks.carry + max(w, h) * .08, shot.flowAngle, gradient, blocks,
            ))
            blocks.container.visible = showBlocks
            val placements = if (lines.isEmpty()) emptyList()
            else resolveTemperaLayout(measurer, lines, shot.kind, w, h, baseFont, shotSeed, colors, settleStretch)
            val glyphs = placements.filter { it.char.trim().isNotEmpty() }
                .map { TGlyphView(it, it.fontSize * SHADOW_X, it.fontSize * SHADOW_Y) }
            // 字号换成远近：整镜最大的字最近（temperaTextView）。
            val biggest = glyphs.maxOfOrNull { it.p.fontSize } ?: 0.0
            if (biggest > 0) for (g in glyphs) g.depth = tc01((g.p.fontSize / biggest - DEPTH_FAR_SIZE) / (1 - DEPTH_FAR_SIZE))
            TShotView(
                shot, blocks, glyphs,
                if (showDecor) shot.decor.fragments else emptyList(),
                shot.decor.watermark?.takeIf { showDecor && it.text.trim().isNotEmpty() },
                baseFont,
                glyphs.maxOfOrNull { it.p.settleTime } ?: shot.startTime,
                tHash(shot.id),
            )
        }
        return TSceneView(para, shots, screentone)
    }

    private fun scene(index: Int) = scenes.getOrPut(index) { buildScene(index) }

    // ------------------------------------------------------------------ 每帧

    private fun updateShot(v: TShotView, time: Double, sceneMatrix: Matrix, sceneAlpha: Double) {
        val shot = v.shot
        val duration = max(shot.endTime - shot.startTime, .001)
        val raw = (time - shot.startTime) / duration
        val camera = cameraIntensity * animScale
        val motion = glyphMotionAmount * animScale
        val f = camFrame
        cameraFrame(shot, raw, f)
        val breathW = camInOut(tc01((time - v.revealDoneTime) / 1.2))
        if (breathW > 0) {
            val phase = (v.idHash % 1024) / 1024.0 * PI * 2
            val tau = time * PI * 2
            f.x += (sin(tau * .13 + phase) * .65 + sin(tau * .31 + phase * 1.7) * .35) * BREATH_OFFSET * breathW
            f.y += (cos(tau * .11 + phase * 2.3) * .65 + sin(tau * .29 + phase * .9) * .35) * BREATH_OFFSET * breathW
            f.scale += sin(tau * .09 + phase * 1.3) * BREATH_SCALE * breathW
            f.rotation += sin(tau * .07 + phase * 2.9) * BREATH_ROTATION * breathW
        }
        val handoff = pacedDuration(duration, .3, .4, 1.1)
        val span = max(w, h)
        val enter = easeTEnter(tc01((time - shot.startTime) / (handoff * .8)))
        val exit = easeTInOut(tc01((time - shot.endTime) / handoff))
        val travel = exit * span * .55 - (1 - enter) * span * .32
        val dir = PAN_DIRECTIONS[Math.floorMod(v.idHash ushr 5, PAN_DIRECTIONS.size.toLong()).toInt()]
        val panEnter = 1 - easeTEnter(tc01((time - shot.startTime) / RISE_ENTER_SECONDS))
        val pan = (panEnter * RISE_ENTER + (.5 - tc01(raw)) * RISE_DRIFT) * h * camera * depthMix * depthPan
        val cx = f.x * w * camera + cos(shot.flowAngle) * travel - dir[0] * pan
        val cy = f.y * h * camera + sin(shot.flowAngle) * travel - dir[1] * pan
        val parallax = depthMix * depthOfField
        v.backDX = cx * parallax * (BACK_PARALLAX - 1); v.backDY = cy * parallax * (BACK_PARALLAX - 1)
        v.frontDX = cx * parallax * (FRONT_PARALLAX - 1); v.frontDY = cy * parallax * (FRONT_PARALLAX - 1)
        val scale = (1 + (f.scale - 1) * camera) * (1 - exit * .08)
        v.alpha = sceneAlpha * (1 - exit)
        v.matrix.set(sceneMatrix)
        v.matrix.preTranslate((w / 2 + cx).toFloat(), (h / 2 + cy).toFloat())
        v.matrix.preRotate((f.rotation * camera * 180 / PI).toFloat())
        v.matrix.preScale(scale.toFloat(), scale.toFloat())
        v.matrix.preTranslate((-w / 2).toFloat(), (-h / 2).toFloat())
        v.blocks.update(time, shot.startTime, shot.endTime, shot.lyricEndTime)
        val cap = min(w, h) * GLYPH_PARALLAX_CAP
        val glyphDepth = depthMix * glyphDepthAmount
        for (g in v.glyphs) {
            glyphMotion(g.p, time, motion, g.f)
            if (glyphDepth > 0) {
                val lead = (g.depth * (GLYPH_LEAD_NEAR + GLYPH_LAG_FAR) - GLYPH_LAG_FAR) * glyphDepth
                g.dX = (cx * lead).coerceIn(-cap, cap)
                g.dY = (cy * lead).coerceIn(-cap, cap)
                g.shade = max(MIN_GLYPH_SHADE, 1 - (1 - FAR_GLYPH_ALPHA) * (1 - g.depth) * glyphDepth)
            } else { g.dX = 0.0; g.dY = 0.0; g.shade = 1.0 }
        }
    }

    private fun drawText(c: Canvas, text: String, size: Double, x: Double, y: Double, rotation: Double, sx: Double, sy: Double, color: Int, alpha: Double, blur: BlurMaskFilter? = null) {
        if (alpha <= .003 || size <= 0) return
        textPaint.maskFilter = blur
        textPaint.textSize = size.toFloat()
        textPaint.color = color or 0xff000000.toInt()
        textPaint.alpha = (alpha.coerceIn(0.0, 1.0) * 255).roundToInt()
        val save = c.save()
        c.translate(x.toFloat(), y.toFloat())
        if (rotation != 0.0) c.rotate((rotation * 180 / PI).toFloat())
        if (sx != 1.0 || sy != 1.0) c.scale(sx.toFloat(), sy.toFloat())
        c.drawText(text, 0f, (baselineShift * size).toFloat(), textPaint)
        c.restoreToCount(save)
    }

    /** 文字层：投影、碎字、正文（关键字不在这层）。color 非空时全用这个颜色（做蒙版）。 */
    private fun drawTextLayer(c: Canvas, v: TShotView, color: Int?) {
        val save = c.save()
        c.concat(v.matrix)
        val a = v.alpha
        if (showDecor) for (g in v.glyphs) {
            val f = g.f
            if (!f.visible || g.p.color != null) continue
            drawText(c, g.p.char, g.p.fontSize, g.p.x + f.x + g.dX + g.shadowDX, g.p.y + f.y + g.dY + g.shadowDY, f.rotation, f.scaleX, f.scaleY,
                color ?: palette.ink, f.alpha * g.shade * SHADOW_ALPHA * a)
        }
        for (fr in v.fragments) {
            drawText(c, fr.char, max(12.0, v.baseFontSize * fr.scale), fr.x * w, fr.y * h, fr.rotation, 1.0, 1.0, color ?: palette.ink, .42 * a)
        }
        for (g in v.glyphs) {
            val f = g.f
            if (!f.visible || g.p.color != null) continue
            drawText(c, g.p.char, g.p.fontSize, g.p.x + f.x + g.dX, g.p.y + f.y + g.dY, f.rotation, f.scaleX, f.scaleY, color ?: palette.ink, f.alpha * g.shade * a)
        }
        // 投影只在开装饰时有，但上游关键字的投影也进文字层。
        if (showDecor) for (g in v.glyphs) {
            val f = g.f
            if (!f.visible || g.p.color == null) continue
            drawText(c, g.p.char, g.p.fontSize, g.p.x + f.x + g.dX + g.shadowDX, g.p.y + f.y + g.dY + g.shadowDY, f.rotation, f.scaleX, f.scaleY,
                color ?: palette.ink, f.alpha * g.shade * SHADOW_ALPHA * a)
        }
        c.restoreToCount(save)
    }

    /** 回声与关键字：不进反色层。 */
    private fun drawFrontText(c: Canvas, v: TShotView) {
        val save = c.save()
        c.concat(v.matrix)
        val a = v.alpha
        if (showDecor && !staticMode) for (g in v.glyphs) {
            val f = g.f
            if (!f.visible || f.echoAlpha <= .004) continue
            for (i in 0 until 2) {
                val depth = 1 + i * .85
                drawText(c, g.p.char, g.p.fontSize, g.p.x + v.frontDX + g.dX + f.echoX * depth, g.p.y + v.frontDY + g.dY + f.echoY * depth,
                    f.rotation, f.scaleX, f.scaleY, g.p.color ?: palette.tone4, f.echoAlpha * g.shade / (i + 1.4) * a)
            }
        }
        for (g in v.glyphs) {
            val f = g.f
            val col = g.p.color ?: continue
            if (!f.visible) continue
            drawText(c, g.p.char, g.p.fontSize, g.p.x + f.x + g.dX, g.p.y + f.y + g.dY, f.rotation, f.scaleX, f.scaleY, col, f.alpha * g.shade * a)
        }
        c.restoreToCount(save)
    }

    /** 文字层在画布坐标里的包围盒（含运动偏移）；没有可见内容返回 false。 */
    private fun textBounds(v: TShotView, out: RectF): Boolean {
        var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        fun add(x: Double, y: Double, r: Double) {
            minX = min(minX, x - r); maxX = max(maxX, x + r); minY = min(minY, y - r); maxY = max(maxY, y + r)
        }
        for (g in v.glyphs) {
            val f = g.f
            if (!f.visible || f.alpha <= .003 || g.p.color != null && !showDecor) continue
            val r = g.p.fontSize * max(1.0, max(abs(f.scaleX), abs(f.scaleY))) * .9 + 4
            add(g.p.x + f.x + g.dX, g.p.y + f.y + g.dY, r)
            if (showDecor) add(g.p.x + f.x + g.dX + g.shadowDX, g.p.y + f.y + g.dY + g.shadowDY, r)
        }
        for (fr in v.fragments) add(fr.x * w, fr.y * h, max(12.0, v.baseFontSize * fr.scale) + 4)
        if (minX > maxX) return false
        out.set(minX.toFloat(), minY.toFloat(), maxX.toFloat(), maxY.toFloat())
        v.matrix.mapRect(out)
        return out.intersect(-2f, -2f, (w + 2).toFloat(), (h + 2).toFloat())
    }

    /** 文字反色 / 渐变着色：在 r 里把 backdropDraw 做阈值映射成墨 / 纸两色，再用 mask 的字形裁出来。 */
    private fun drawMasked(c: Canvas, r: RectF, backdropDraw: (Canvas) -> Unit, mask: (Canvas) -> Unit) {
        val outer = c.saveLayer(r, null)
        if (textInversion) {
            c.saveLayer(r, tonePaint)
            c.saveLayer(r, thresholdPaint)
            fillPaint.reset(); fillPaint.color = palette.paper or 0xff000000.toInt()
            c.drawRect(r, fillPaint)
            backdropDraw(c)
            c.restore()
            c.restore()
        }
        val t = tint
        if (t != null) {
            val colors = IntArray(4) { t[min(it, t.size - 1)] or 0xff000000.toInt() }
            tintPaint.reset()
            tintPaint.shader = LinearGradient(r.left, 0f, r.right, 0f, colors, floatArrayOf(0f, 1f / 3, 2f / 3, 1f), Shader.TileMode.CLAMP)
            // 反色时保留明暗、只换色相（上游按亮度匹配渐变色）；只有渐变时直接铺色。
            if (textInversion) tintPaint.blendMode = BlendMode.COLOR
            c.drawRect(r, tintPaint)
        }
        c.saveLayer(r, dstInPaint)
        mask(c)
        c.restore()
        c.restoreToCount(outer)
    }

    private fun drawInvertedText(c: Canvas, v: TShotView) {
        val r = tmpRect
        if (!textBounds(v, r)) return
        drawMasked(c, r, { cv -> for (item in backdrop) item(cv) }, { cv -> drawTextLayer(cv, v, 0xff000000.toInt()) })
    }

    private fun drawShot(c: Canvas, v: TShotView) {
        if (v.alpha <= .002) return
        val m = Matrix(v.matrix)
        val a = v.alpha
        val back: (Canvas) -> Unit = { cv ->
            val save = cv.save()
            cv.concat(m)
            if (v.blocks.container.visible) v.blocks.container.draw(cv, nodePaint, a)
            v.watermark?.let { wm ->
                drawText(cv, wm.text, max(48.0, v.baseFontSize * wm.scale), wm.x * w + v.backDX, wm.y * h + v.backDY, wm.rotation, 1.0, 1.0,
                    palette.tone4, .16 * a, watermarkBlur)
                textPaint.maskFilter = null
            }
            cv.restoreToCount(save)
        }
        back(c)
        backdrop += back
        if (textInversion || tint != null) drawInvertedText(c, v) else drawTextLayer(c, v, null)
        drawFrontText(c, v)
        backdrop += { cv -> drawTextLayer(cv, v, null); drawFrontText(cv, v) }
    }

    private fun drawScene(c: Canvas, scene: TSceneView, index: Int, time: Double, isIncoming: Boolean, outgoing: TTransition?, lyricAlpha: Double) {
        val para = scene.paragraph
        val prevTr = program.paragraphs.getOrNull(index - 1)?.transitionOut
        val enterDur = if (prevTr != null) max(.35, min(1.0, prevTr.endTime - prevTr.startTime)) else 0.0
        val entering = transitionsEnabled && prevTr != null && prevTr.kind == TR_BLOCK_WIPE &&
            time >= para.startTime && time <= para.startTime + enterDur
        val flow0 = para.shots.firstOrNull()?.flowAngle ?: 0.0
        val tf = when {
            isIncoming && outgoing != null -> trEnter(outgoing.kind, time - outgoing.startTime, max(.001, outgoing.endTime - outgoing.startTime), true, flow0)
            entering && prevTr != null -> trEnter(prevTr.kind, time - para.startTime, enterDur, true, flow0)
            else -> trExit(para, time, transitionsEnabled)
        }
        scene.alpha = tf.alpha * lyricAlpha
        val m = scene.matrix
        m.reset()
        m.preTranslate((w / 2 + tf.x * w).toFloat(), (h / 2 + tf.y * h).toFloat())
        if (tf.rotation != 0.0) m.preRotate((tf.rotation * 180 / PI).toFloat())
        m.preScale(tf.scale.toFloat(), tf.scale.toFloat())
        m.preTranslate((-w / 2).toFloat(), (-h / 2).toFloat())

        drawWithPost(c, if (isIncoming) 1 else 0, if (transitionsEnabled) tf.blur else 0.0) { cc ->
            if (scene.alpha > .002 && showBlocks) {
                val sm = Matrix(m)
                val sa = scene.alpha
                val base: (Canvas) -> Unit = { cv ->
                    val save = cv.save()
                    cv.concat(sm)
                    fillPaint.reset()
                    fillPaint.color = palette.paper or 0xff000000.toInt()
                    fillPaint.alpha = (255 * .35 * sa).roundToInt()
                    cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
                    scene.screentone?.draw(cv, nodePaint, sa)
                    cv.restoreToCount(save)
                }
                base(cc)
                backdrop += base
            }

            var active = 0
            for (i in scene.shots.indices.reversed()) if (time >= scene.shots[i].shot.startTime) { active = i; break }
            scene.shots.forEachIndexed { i, v ->
                val handoff = pacedDuration(max(v.shot.endTime - v.shot.startTime, .001), .3, .4, 1.1)
                val handingOff = i < active && tc01((time - v.shot.endTime) / handoff) < 1
                v.visible = i == active || handingOff
                if (!v.visible) return@forEachIndexed
                updateShot(v, time, m, scene.alpha)
                drawShot(cc, v)
            }
        }
        if (tf.wipe > .001 && tf.wipe < 1.999) pendingWipe = Triple(tf.wipe, tf.wipeAngle, palette.tone3)
    }

    /** 场景后处理：Android 13+ 用 AGSL 链（畸变、对比度、RGB 偏移、暗角），12+ 再接转场模糊；更早只有对比度。 */
    private fun drawWithPost(c: Canvas, slot: Int, blur: Double, body: (Canvas) -> Unit) {
        val hw = c.isHardwareAccelerated
        val post = if (hw && Build.VERSION.SDK_INT >= 33) shaders?.post else null
        val blurOk = hw && Build.VERSION.SDK_INT >= 31 && blur > .01
        val run: (Canvas) -> Unit = { cc ->
            val layer = if (post == null) contrastFallback?.let { cc.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), it) } ?: -1 else -1
            body(cc)
            if (layer >= 0) cc.restoreToCount(layer)
        }
        if (post == null && !blurOk) { run(c); return }
        val n = sceneNodes[slot] ?: RenderNode("tempera$slot").also { sceneNodes[slot] = it }
        n.setPosition(0, 0, env.width, env.height)
        val rc = n.beginRecording(env.width, env.height)
        rc.scale(density, density)
        run(rc)
        n.endRecording()
        if (Build.VERSION.SDK_INT >= 31) {
            var e: RenderEffect? = post
            if (blurOk) {
                val r = (blur * density).toFloat().coerceAtLeast(.1f)
                val b = RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                e = if (e == null) b else RenderEffect.createChainEffect(b, e)
            }
            n.setRenderEffect(e)
        }
        val s = c.save()
        c.scale(1 / density, 1 / density)
        c.drawRenderNode(n)
        c.restoreToCount(s)
    }

    private fun drawCredits(c: Canvas, cr: TemperaCreditsPoster, frame: TCreditsFrame, elapsed: Double) {
        if (!frame.active || frame.posterAlpha <= .002) return
        cr.update(elapsed)
        val s = c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (frame.posterAlpha.coerceIn(0.0, 1.0) * 255).roundToInt())
        c.translate((w / 2).toFloat(), (h / 2 + frame.posterOffsetY * h).toFloat())
        c.scale(frame.posterScale.toFloat(), frame.posterScale.toFloat())
        cr.drawShapes(c, nodePaint)
        if (textInversion || tint != null) {
            val r = tmpRect
            cr.titleBounds(r)
            drawMasked(c, r, { cv -> cr.drawShapes(cv, nodePaint) }, { cv -> cr.drawTitle(cv, 0xff000000.toInt()) })
        } else cr.drawTitle(c, null)
        c.restoreToCount(s)
    }

    private fun drawWipe(c: Canvas, travel: Double, angle: Double, color: Int) {
        val span = hypot(w, h)
        val notch = span * .08
        val length = span + notch * 2
        val start = -span / 2 - notch
        val end = start + length
        val half = span / 2
        wipePath.reset()
        wipePath.moveTo(start.toFloat(), (-half).toFloat())
        wipePath.lineTo(end.toFloat(), (-half).toFloat())
        wipePath.lineTo((end + notch).toFloat(), 0f)
        wipePath.lineTo(end.toFloat(), half.toFloat())
        wipePath.lineTo(start.toFloat(), half.toFloat())
        wipePath.lineTo((start + notch).toFloat(), 0f)
        wipePath.close()
        val offset = (travel - 1) * length
        val save = c.save()
        c.translate((w / 2 + cos(angle) * offset).toFloat(), (h / 2 + sin(angle) * offset).toFloat())
        c.rotate((angle * 180 / PI).toFloat())
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.color = color or 0xff000000.toInt()
        c.drawPath(wipePath, fillPaint)
        c.restoreToCount(save)
    }

    private fun drawCornerMarks(c: Canvas) {
        val px = max(28.0, w * .045).toFloat()
        val py = max(28.0, h * .045).toFloat()
        val ww = w.toFloat(); val hh = h.toFloat()
        fillPaint.reset()
        fillPaint.isAntiAlias = true
        fillPaint.style = Paint.Style.STROKE
        fillPaint.strokeWidth = 1.5f
        fillPaint.color = env.theme.primary or 0xff000000.toInt()
        fillPaint.alpha = 128
        wipePath.reset()
        wipePath.moveTo(px, py + 14); wipePath.lineTo(px, py); wipePath.lineTo(px + 14, py)
        wipePath.moveTo(ww - px - 14, hh - py); wipePath.lineTo(ww - px, hh - py); wipePath.lineTo(ww - px, hh - py - 14)
        c.drawPath(wipePath, fillPaint)
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val c = canvas
        val save = c.save()
        c.scale(density, density)
        backdrop.clear()
        pendingWipe = null
        val time = frame.time
        val paras = program.paragraphs
        val creditsFrame = if (credits != null && paras.isNotEmpty()) temperaCreditsFrame(time, paras.last().endTime) else null
        if (paras.isNotEmpty()) {
            val index = temperaParagraphAt(program, time)
            val outgoing = paras[index].transitionOut
            val preRoll = transitionsEnabled && outgoing != null && outgoing.kind != TR_BLOCK_WIPE && time >= outgoing.startTime
            scenes.keys.filter { it < index - 1 || it > index + 1 }.forEach { scenes.remove(it) }
            val last = paras.size - 1
            fun lyricAlpha(i: Int) = if (i == last && creditsFrame != null) creditsFrame.lyricAlpha.coerceIn(0.0, 1.0) else 1.0
            drawScene(c, scene(index), index, time, false, outgoing, lyricAlpha(index))
            if (preRoll && index + 1 < paras.size) drawScene(c, scene(index + 1), index + 1, time, true, outgoing, lyricAlpha(index + 1))
            pendingWipe?.let { (travel, angle, color) -> drawWipe(c, travel, angle, color) }
        }
        if (postEnabled) {
            val shaderVignette = c.isHardwareAccelerated && Build.VERSION.SDK_INT >= 33 && shaders?.post != null && shaders.hasVignette
            if (!shaderVignette) vignettePaint?.let { c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), it) }
            grainPaint?.let { gp ->
                // 颗粒按设备像素铺，不随逻辑缩放放大。
                val s2 = c.save()
                c.scale(1 / density, 1 / density)
                c.drawRect(0f, 0f, env.width.toFloat(), env.height.toFloat(), gp)
                c.restoreToCount(s2)
            }
        }
        val cr = credits
        if (cr != null && creditsFrame != null) drawCredits(c, cr, creditsFrame, time - paras.last().endTime)
        if (inkOn) {
            inkFlash.feed(time, frame.audio.beat, frame.paused)
            val pi = if (paras.isEmpty()) 0 else temperaParagraphAt(program, time)
            inkFlash.draw(c, time, w, h, 1.0, pi, palette.accent)
        }
        if (showCornerMarks) drawCornerMarks(c)
        c.restoreToCount(save)
        backdrop.clear()
        // 每帧最多预建一个相邻段落，避免进段落时一次建好几个场景卡顿。
        if (paras.isNotEmpty() && !staticMode) {
            val index = temperaParagraphAt(program, time)
            if (index + 1 < paras.size && !scenes.containsKey(index + 1)) scene(index + 1)
            else if (index - 1 >= 0 && !scenes.containsKey(index - 1)) scene(index - 1)
        }
    }

    override fun release() {
        scenes.clear()
        grainBitmap?.recycle()
        grainBitmap = null
        for (n in sceneNodes) n?.discardDisplayList()
    }
}
