// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 商籁的节拍特效、图标、片尾卡与后处理着色器（对应 sonnetBeatFx.ts、services/beatFx/clock.ts 的包络、
// sonnetIcons.ts / sonnetIconTextures.ts、sonnetCredits.ts、sonnetOutroBlur.ts、sonnetLensFilter.ts、
// sonnetPrintFilters.ts、sonnetGlitchFilter.ts）。
// 节拍：上游用离线节拍网格（beat_this）驱动；这里没有节拍网格，用宿主给的实时节拍冲击（FxAudio.beat）检出起拍，
// 每四拍记一次强拍，起拍时的低频 / 高频能量当作上游的 tone.low / tone.high。
// 图标：olbyine 的主题没有 lucide 图标名，上游此时回落到 Flower 一个图标，这里内嵌这一个图标的路径
// （lucide，ISC 许可，见 THIRD_PARTY_NOTICES）。
// 着色器用 AGSL（RuntimeShader，Android 13+ 且硬件画布）；更早的系统没有镜头 / RGB 偏移 / 网点，暗角与对比度走画布近似。
package com.olbyine.music.ui.lyricfx

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// ---------------------------------------------------------------------------------------------
// 节拍（sonnetBeatFx.ts）

private const val SB_ZOOM_PERCENT = 6.0
private const val SB_ROTATION_DEG = .6
private const val SB_DOWNBEAT_ZOOM_PERCENT = 5.0
private const val SB_TEAR = .6
private const val SB_TEAR_RATE = 24.0
private const val SB_FLARE = .7
private const val SB_ICON_POP = .4
private const val SB_ICON_DECAY_MS = 300.0
private const val SB_LINE_BASE_ALPHA = .78
private const val SB_BEAT_DECAY_MS = 160.0
private const val SB_DOWNBEAT_DECAY_MS = 200.0
private const val SB_ONSET = .55f

internal class SonnetBeatFx {
    var active = false
        private set
    var zoom = 1.0
        private set
    var rotation = 0.0
        private set
    var tear = 0.0
        private set
    var tearSeed = 0.0
        private set
    var flare = 0.0
        private set
    var lineLift = 0.0
        private set

    private var beatImpact = 0.0
    private var downImpact = 0.0
    private var rotationSign = 1.0
    private var smoothedTreble = 0.0
    private var lastWall = Double.NaN
    private var lastRaw = 0f
    private var lastOnsetWall = -1e9
    private var beatCount = 0
    private var accentZoom = 1.0
    private var accentTilt = 1.0

    fun update(frame: FxFrame, enabled: Boolean) {
        if (!enabled) {
            active = false
            smoothedTreble = 0.0
            beatImpact = 0.0; downImpact = 0.0
            lastWall = Double.NaN
            return
        }
        active = true
        val wall = frame.wallTime
        val dtMs = if (lastWall.isNaN()) 0.0 else min(100.0, max(0.0, (wall - lastWall) * 1000))
        lastWall = wall
        beatImpact *= exp(-dtMs / SB_BEAT_DECAY_MS * 2.3)
        downImpact *= exp(-dtMs / SB_DOWNBEAT_DECAY_MS * 2.3)
        if (beatImpact < 1e-4) beatImpact = 0.0
        if (downImpact < 1e-4) downImpact = 0.0
        val a = frame.audio
        val raw = if (frame.paused) 0f else a.beat
        if (raw > SB_ONSET && lastRaw <= SB_ONSET && wall - lastOnsetWall > .2) {
            lastOnsetWall = wall
            val barPos = beatCount % 4
            beatCount++
            beatImpact = max(beatImpact, 1.0)
            rotationSign = -rotationSign
            if (barPos == 0) downImpact = max(downImpact, 1.0)
            // resolveSonnetBeatFxAccent：起拍时的低频 / 高频当 tone
            accentZoom = .85 + .3 * a.bass.toDouble().coerceIn(0.0, 1.0)
            accentTilt = (.7 + .6 * a.treble.toDouble().coerceIn(0.0, 1.0)) * (if (barPos == 3) .5 else 1.0)
        }
        lastRaw = raw
        val target = ((a.treble - .04) / .35).toDouble().coerceIn(0.0, 1.0)
        smoothedTreble += (target - smoothedTreble) * (if (target > smoothedTreble) .25 else .08)
        val k = beatImpact
        val d = downImpact
        zoom = 1 + (SB_ZOOM_PERCENT / 100) * k * accentZoom + (SB_DOWNBEAT_ZOOM_PERCENT / 100) * d
        rotation = (SB_ROTATION_DEG * Math.PI / 180) * k * rotationSign * accentTilt
        tear = if (d > .02) SB_TEAR * d else 0.0
        tearSeed = floor(wall * SB_TEAR_RATE) % 997
        flare = SB_FLARE * d
        lineLift = smoothedTreble
    }

    /** resolveSonnetLineFlashAlpha */
    val lineAlpha: Double get() = SB_LINE_BASE_ALPHA + (1 - SB_LINE_BASE_ALPHA) * lineLift.coerceIn(0.0, 1.0)
}

internal fun sonnetIconOnsetPop(time: Double, cues: List<SCue>): Double {
    var lastAt = Double.NEGATIVE_INFINITY
    for (c in cues) if (c.at <= time && c.at > lastAt) lastAt = c.at
    val ms = (time - lastAt) * 1000
    return if (ms >= 0 && ms.isFinite()) exp(-ms / SB_ICON_DECAY_MS * 2.3) else 0.0
}

internal fun sonnetIconPopScale(k: Double) = 1 + SB_ICON_POP * k * (1.15 - .15 * k)

// ---------------------------------------------------------------------------------------------
// 图标（sonnetBackgroundDecor.ts 的图标粒子 + sonnetShotMg.ts 的入场动画）

/** lucide「flower」（ISC License, Copyright (c) Lucide Contributors），24×24 视框，圆头描边。 */
private val LUCIDE_FLOWER: Path by lazy {
    val d = "M12 16.5A4.5 4.5 0 1 1 7.5 12 4.5 4.5 0 1 1 12 7.5a4.5 4.5 0 1 1 4.5 4.5 4.5 4.5 0 1 1-4.5 4.5" +
        "M12 7.5V9M7.5 12H9M16.5 12H15M12 16.5V15M8 8 9.88 9.88M14.12 9.88 16 8M8 16 9.88 14.12M14.12 14.12 16 16"
    PathParser().parsePathString(d).toPath().asAndroidPath().also { it.addCircle(12f, 12f, 3f, Path.Direction.CW) }
}

/** 图标透明度 / 缩放（每帧，按分镜时间、词起点与音频）。 */
internal class SonnetIconAnimator {
    private var smoothedAudio = 0.0

    fun update(decor: List<SDecorShape>, time: Double, cues: List<SCue>, start: Double, end: Double, audio: FxAudio, beat: SonnetBeatFx) {
        val onsetPop = beat.active
        val onsetK = if (onsetPop) sonnetIconOnsetPop(time, cues) else 0.0
        val onsetScale = if (onsetPop) sonnetIconPopScale(onsetK) else 1.0
        if (!onsetPop) {
            val energy = audio.bass.coerceIn(0f, 1f) * .34 + audio.vocal.coerceIn(0f, 1f) * .52 + audio.power.coerceIn(0f, 1f) * .14
            val gated = max(0.0, (energy - .08) / .92)
            val target = min(1.0, gated.pow(.68) * 1.35)
            smoothedAudio += (target - smoothedAudio) * (if (target > smoothedAudio) .34 else .16)
        }
        val sceneDur = max(.01, end - start)
        for (d in decor) {
            if (d.shape != "icon") continue
            val entryDur = minOf(max(.01, d.iconPreferredDuration), max(.08, sceneDur * .18), sceneDur)
            val entryDelay = d.iconEntryPhase.coerceIn(0.0, 1.0) * max(0.0, sceneDur - entryDur)
            val p = ((time - start - entryDelay) / entryDur).coerceIn(0.0, 1.0)
            val eased = 1 - (1 - p).pow(3)
            val loop = (kotlin.math.sin((time - start) * Math.PI * .7 + d.iconPhase) + 1) * .5
            val audioScale = if (onsetPop) onsetScale else 1 + smoothedAudio * .42
            val alphaLift = if (onsetPop) .86 + onsetK * .24 else .72 + smoothedAudio * .38
            d.iconAlpha = min(1.0, d.alpha * eased * (alphaLift + loop * .03))
            d.iconScale = (.72 + eased * .28) * audioScale * (1 + loop * .025)
        }
    }
}

/** 画一个图标粒子：精灵宽 = size × 7，描边 3.5（视框单位）。 */
internal fun drawSonnetIcon(c: Canvas, d: SDecorShape, paint: Paint, alphaMul: Double) {
    val a = d.iconAlpha * alphaMul
    if (a <= .003) return
    val s = c.save()
    c.translate(d.x.toFloat(), d.y.toFloat())
    c.rotate(Math.toDegrees(d.rotation).toFloat())
    val k = (d.size * 7 / 24 * d.iconScale).toFloat()
    c.scale(k, k)
    c.translate(-12f, -12f)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3.5f
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = sArgb(d.color, a)
    c.drawPath(LUCIDE_FLOWER, paint)
    paint.strokeCap = Paint.Cap.BUTT
    paint.strokeJoin = Paint.Join.MITER
    c.restoreToCount(s)
}

// ---------------------------------------------------------------------------------------------
// 片尾（sonnetCredits.ts / sonnetOutroBlur.ts）

internal class SCreditsFrame(
    val active: Boolean,
    val lyricAlpha: Double,
    val lyricBlur: Double,
    val posterAlpha: Double,
    val posterOffsetY: Double,
    val posterScale: Double,
)

private val S_CREDITS_IDLE = SCreditsFrame(false, 1.0, 0.0, 0.0, .04, .965)

internal fun sonnetCreditsFrame(time: Double, finalEnd: Double): SCreditsFrame {
    val elapsed = time - finalEnd
    if (elapsed <= 0) return S_CREDITS_IDLE
    val lyricExit = easeSonnetInOut(tc01(elapsed / 1.25))
    val enter = easeSonnetInOut(tc01((elapsed - .38) / 1.55))
    return SCreditsFrame(true, 1 - lyricExit, lyricExit * 18, enter, (1 - enter) * .04, .965 + enter * .035)
}

/** 片尾海报：曲名、艺人、专辑与几根线条。没有任何元数据时 hasContent = false。 */
internal class SonnetCreditsPoster(theme: FxTheme, song: FxSong, private val w: Double, private val h: Double, fontScale: Float) {
    private val title = song.title?.trim().orEmpty()
    private val artist = song.artist?.trim().orEmpty()
    private val album = song.album?.trim().orEmpty()
    val hasContent = title.isNotEmpty() || artist.isNotEmpty() || album.isNotEmpty()
    private val left = max(38.0, w * .105)
    private val right = max(38.0, w * .09)
    private val contentW = max(220.0, w - left - right)
    private val accent = theme.accent
    private val primary = theme.primary
    private val secondary = theme.secondary
    private val titleLayout: StaticLayout?
    private val artistLayout: StaticLayout?
    private val albumLayout: StaticLayout?

    init {
        val titleSize = max(42.0, min(118.0, w * .088 * fontScale))
        val detailSize = max(13.0, min(25.0, w * .018 * fontScale))
        val titleWeight = theme.fontWeight
        val detailWeight = 500
        fun layout(text: String, size: Double, weight: Int, color: Int, spacingPx: Double, wrap: Double, leading: Double): StaticLayout? {
            if (text.isEmpty()) return null
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = FxFonts.typeface(theme.fontStyle, weight)
                textSize = size.toFloat()
                letterSpacing = (spacingPx / size).toFloat()
                this.color = color
            }
            return StaticLayout.Builder.obtain(text, 0, text.length, tp, max(1, wrap.toInt()))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(leading.toFloat(), 1f)
                .setIncludePad(false)
                .build()
        }
        artistLayout = layout(artist.uppercase(), detailSize, detailWeight, accent, max(2.0, detailSize * .18), contentW * .72, 0.0)
        titleLayout = layout(title, titleSize, titleWeight, primary, -max(.5, titleSize * .018), contentW * .88, -max(2.0, titleSize * .08))
        albumLayout = layout(if (album.isEmpty()) "" else "— $album", detailSize * .92, detailWeight, secondary, max(1.0, detailSize * .1), contentW * .72, 0.0)
    }

    fun draw(c: Canvas, frame: SCreditsFrame, paint: Paint) {
        val alpha = frame.posterAlpha
        if (alpha <= .003) return
        val layer = if (alpha < .999) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (alpha * 255).toInt().coerceIn(0, 255)) else c.save()
        c.translate((w / 2).toFloat(), (h / 2 + frame.posterOffsetY * h).toFloat())
        c.scale(frame.posterScale.toFloat(), frame.posterScale.toFloat())
        c.translate((-w / 2).toFloat(), (-h / 2).toFloat())
        paint.style = Paint.Style.FILL
        paint.color = sArgb(accent, .95)
        c.drawRect(left.toFloat(), (h * .155).toFloat(), (left + max(42.0, w * .075)).toFloat(), (h * .155 + 5).toFloat(), paint)
        paint.color = sArgb(primary, .22)
        c.drawRect(left.toFloat(), (h * .155).toFloat(), (left + 2).toFloat(), (h * .155 + h * .57).toFloat(), paint)
        paint.color = sArgb(secondary, .32)
        c.drawRect((w - right - 8).toFloat(), (h * .225).toFloat(), (w - right).toFloat(), (h * .225 + h * .34).toFloat(), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = sArgb(primary, .36)
        c.drawLine(left.toFloat(), (h * .79).toFloat(), (w - right).toFloat(), (h * .79).toFloat(), paint)
        fun put(l: StaticLayout?, x: Double, y: Double) {
            l ?: return
            val s = c.save()
            c.translate(x.toFloat(), y.toFloat())
            l.draw(c)
            c.restoreToCount(s)
        }
        put(artistLayout, left + 20, h * .205)
        put(titleLayout, left + 16, h * .285)
        put(albumLayout, left + 18, h * .825)
        c.restoreToCount(layer)
    }
}

// ---------------------------------------------------------------------------------------------
// 后处理着色器（AGSL）

private const val AGSL_LENS = """
uniform shader uTexture;
uniform float2 uSize;
uniform float uDistortion;
uniform float uDispersion;
half4 sampleInside(float2 uv) {
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) return half4(0.0);
    return uTexture.eval(uv * uSize);
}
half4 main(float2 fc) {
    float2 screenUv = fc / uSize;
    float2 centered = screenUv - 0.5;
    float aspect = uSize.x / max(uSize.y, 1.0);
    centered.x *= aspect;
    float r2 = dot(centered, centered);
    float curvature = uDistortion * 0.32;
    float radialScale = 1.0 - curvature * r2 + curvature * 0.16 * r2 * r2;
    float2 lensCentered = centered * radialScale;
    lensCentered.x /= aspect;
    float2 lensUv = lensCentered + 0.5;
    float radius = sqrt(r2);
    float2 dir = radius > 0.0001 ? centered / radius : float2(0.0);
    float edgeWeight = smoothstep(0.12, 0.9, radius);
    float2 dispersion = dir * uDispersion * 0.012 * edgeWeight;
    dispersion.x /= aspect;
    half4 center = sampleInside(lensUv);
    half4 redS = sampleInside(lensUv + dispersion);
    half4 blueS = sampleInside(lensUv - dispersion);
    float alpha = max(center.a, max(redS.a, blueS.a));
    float coreWeight = 0.84 - clamp(uDispersion, 0.0, 1.0) * 0.18;
    half3 core = center.rgb * coreWeight;
    half3 separated = half3(redS.r, center.g, blueS.b);
    return half4(max(core, separated), alpha);
}
"""

private const val AGSL_RGB_SHIFT = """
uniform shader uTexture;
uniform float2 uSize;
uniform float uAmount;
uniform float uDensity;
half4 sampleInside(float2 p) {
    if (p.x < 0.0 || p.y < 0.0 || p.x > uSize.x || p.y > uSize.y) return half4(0.0);
    return uTexture.eval(p);
}
half4 main(float2 fc) {
    float2 offset = float2(0.9063, 0.4226) * uAmount * 3.0 * uDensity;
    half4 redS = sampleInside(fc + offset);
    half4 center = sampleInside(fc);
    half4 blueS = sampleInside(fc - offset);
    float alpha = max(center.a, max(redS.a, blueS.a));
    float coreWeight = 0.84 - clamp(uAmount, 0.0, 1.0) * 0.18;
    half3 core = center.rgb * coreWeight;
    half3 separated = half3(redS.r, center.g, blueS.b);
    return half4(max(core, separated), alpha);
}
"""

private const val AGSL_HALFTONE = """
uniform shader uTexture;
uniform float uAmount;
uniform float uDensity;
float dotScreen(float2 p, float angle, float value, float cellSize, float edge) {
    float c = cos(angle);
    float s = sin(angle);
    float2 rotated = float2x2(c, s, -s, c) * p;
    float dist = length(fract(rotated / cellSize) - 0.5) * cellSize;
    float radius = sqrt(clamp(value, 0.0, 1.0)) * cellSize * 0.62;
    return 1.0 - smoothstep(radius - edge, radius + edge, dist);
}
half4 main(float2 fc) {
    half4 color = uTexture.eval(fc);
    if (color.a > 0.0) color.rgb /= color.a;
    float2 css = fc / uDensity;
    float edge = 1.2 / uDensity;
    float cell = 5.0;
    half3 screened = half3(
        dotScreen(css, radians(15.0), color.r, cell, edge),
        dotScreen(css, radians(75.0), color.g, cell, edge),
        dotScreen(css, 0.0, color.b, cell, edge));
    color.rgb = mix(color.rgb, screened, uAmount);
    color.rgb *= color.a;
    return color;
}
"""

private const val AGSL_VIGNETTE = """
uniform shader uTexture;
uniform float2 uSize;
uniform float uAmount;
half4 main(float2 fc) {
    half4 color = uTexture.eval(fc);
    float2 centered = fc / uSize - 0.5;
    centered.x *= uSize.x / max(uSize.y, 1.0);
    float v = clamp(smoothstep(0.52, 1.08, length(centered)) * uAmount * 0.6, 0.0, 1.0);
    return mix(color, half4(0.0, 0.0, 0.0, 1.0), v);
}
"""

private const val AGSL_GLITCH = """
uniform shader uTexture;
uniform float2 uSize;
uniform float uAmount;
uniform float uSeed;
float hash(float2 v) { return fract(sin(dot(v, float2(12.9898, 78.233))) * 43758.5453); }
half4 main(float2 fc) {
    float screenY = fc.y / max(uSize.y, 1.0);
    float coarseBand = floor(screenY * 14.0);
    float fineBand = floor(screenY * 58.0);
    float coarseNoise = hash(float2(coarseBand, uSeed));
    float fineNoise = hash(float2(fineBand + 41.0, uSeed * 1.37));
    float coarseGate = step(0.58, coarseNoise);
    float fineGate = step(0.88, fineNoise);
    float coarseShift = (hash(float2(coarseBand + 17.0, uSeed)) * 2.0 - 1.0) * coarseGate * uAmount * 0.1 * uSize.x;
    float fineShift = (hash(float2(fineBand + 73.0, uSeed)) * 2.0 - 1.0) * fineGate * uAmount * 0.037 * uSize.x;
    float x = clamp(fc.x + coarseShift + fineShift, 0.5, uSize.x - 0.5);
    half4 color = uTexture.eval(float2(x, fc.y));
    float tear = (coarseGate * (coarseNoise - 0.58) + fineGate * 0.12) * uAmount;
    color.rgb *= 1.0 + tear * 0.42;
    return color;
}
"""

/**
 * 整体后处理链（Android 13+）：镜头畸变 / 色散 → 对比度 → RGB 偏移 → 半调网点 → 暗角，
 * 外加每帧变化的单色故障（转场或节拍撕裂，带撕裂条带提亮）。
 */
internal class SonnetShaders(
    private val pxW: Float,
    private val pxH: Float,
    density: Float,
    lensDistortion: Double,
    lensDispersion: Double,
    contrast: Double,
    rgbShift: Double,
    halftone: Double,
    vignette: Double,
) {
    /** 静态的后处理链；没有任何一项时为 null。 */
    val post: RenderEffect?
    val hasContrast = contrast > 0
    val hasVignette = vignette > 0
    private val glitch: RuntimeShader?

    init {
        if (Build.VERSION.SDK_INT >= 33) {
            glitch = ShaderPrograms.create(AGSL_GLITCH).apply { setFloatUniform("uSize", pxW, pxH) }
            post = buildPost(density, lensDistortion, lensDispersion, contrast, rgbShift, halftone, vignette)
        } else {
            glitch = null
            post = null
        }
    }

    @RequiresApi(33)
    private fun buildPost(density: Float, lensDistortion: Double, lensDispersion: Double, contrast: Double, rgbShift: Double, halftone: Double, vignette: Double): RenderEffect? {
        var e: RenderEffect? = null
        fun add(next: RenderEffect) { e = e?.let { RenderEffect.createChainEffect(next, it) } ?: next }
        if (lensDistortion > 0 || lensDispersion > 0) {
            val s = ShaderPrograms.create(AGSL_LENS)
            s.setFloatUniform("uSize", pxW, pxH)
            s.setFloatUniform("uDistortion", lensDistortion.toFloat())
            s.setFloatUniform("uDispersion", lensDispersion.toFloat())
            add(RenderEffect.createRuntimeShaderEffect(s, "uTexture"))
        }
        if (contrast > 0) {
            val v = (contrast + 1).toFloat()
            val o = -128f * (v - 1)
            add(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix(floatArrayOf(v, 0f, 0f, 0f, o, 0f, v, 0f, 0f, o, 0f, 0f, v, 0f, o, 0f, 0f, 0f, 1f, 0f)))))
        }
        if (rgbShift > 0) {
            val s = ShaderPrograms.create(AGSL_RGB_SHIFT)
            s.setFloatUniform("uSize", pxW, pxH)
            s.setFloatUniform("uAmount", rgbShift.toFloat())
            s.setFloatUniform("uDensity", density)
            add(RenderEffect.createRuntimeShaderEffect(s, "uTexture"))
        }
        if (halftone > 0) {
            val s = ShaderPrograms.create(AGSL_HALFTONE)
            s.setFloatUniform("uAmount", halftone.toFloat())
            s.setFloatUniform("uDensity", density)
            add(RenderEffect.createRuntimeShaderEffect(s, "uTexture"))
        }
        if (vignette > 0) {
            val s = ShaderPrograms.create(AGSL_VIGNETTE)
            s.setFloatUniform("uSize", pxW, pxH)
            s.setFloatUniform("uAmount", vignette.toFloat())
            add(RenderEffect.createRuntimeShaderEffect(s, "uTexture"))
        }
        return e
    }

    /** 单色故障（带撕裂提亮）。RenderEffect 创建时拷贝 uniform，所以复用同一个 RuntimeShader。 */
    fun glitch(amount: Double, seed: Double): RenderEffect? {
        if (Build.VERSION.SDK_INT < 33) return null
        val g = glitch ?: return null
        g.setFloatUniform("uAmount", amount.toFloat())
        g.setFloatUniform("uSeed", seed.toFloat())
        return RenderEffect.createRuntimeShaderEffect(g, "uTexture")
    }

    companion object {
        fun supported() = Build.VERSION.SDK_INT >= 33
    }
}
