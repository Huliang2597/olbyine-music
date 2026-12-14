// Copyright (c) 2026 chthollyphile (folia-android / folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 花火：把 ui/hanabi/ 的段落场景接到 lyricfx 契约上。夜空自带，所以不叠共享背景。
package com.olbyine.music.ui.lyricfx

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import com.olbyine.music.ui.hanabi.HANABI_CATALOG
import com.olbyine.music.ui.hanabi.HLine
import com.olbyine.music.ui.hanabi.HWord
import com.olbyine.music.ui.hanabi.HanabiProgram
import com.olbyine.music.ui.hanabi.HanabiScene
import com.olbyine.music.ui.hanabi.HanabiSky
import com.olbyine.music.ui.hanabi.HanabiTuning
import com.olbyine.music.ui.hanabi.compileHanabi
import com.olbyine.music.ui.hanabi.sceneFrames
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal val HANABI_FAMILIES = listOf(
    "auto" to "自动",
    "uchiage" to "打上",
    "kiku" to "菊",
    "botan" to "牡丹",
    "yanagi" to "柳",
    "senrin" to "千輪",
    "hoshikuzu" to "星屑",
    "obi" to "帯",
    "senko" to "閃光",
    "senkohanabi" to "線香",
    "shakudama" to "尺玉",
)

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

internal val HanabiStyle = FxStyle(
    id = "hanabi",
    label = "花火",
    description = "日系 PV：每一镜从 50 套花火预设里抽一套，烟花、色块与运镜随段落情绪变化",
    order = 100,
    previewSeed = "hanabi-preview",
    previewStartOffset = 2.0,
    glyph = FxGlyphs.HANABI,
    settings = listOf(
        FxSettingGroup("预设", listOf(
            FxSetting.Choice("family", "烟花家族", "auto", HANABI_FAMILIES, hint = "自动按段落情绪从全部家族里抽，选定后只用这一家"),
        )),
        FxSettingGroup("画面", listOf(
            FxSetting.Slider("sparkAmount", "火花数量", 1f, 0f, 2f, 0.05f, ::pct),
            FxSetting.Slider("ornamentAmount", "装饰件", 1f, 0f, 2f, 0.05f, ::pct),
            FxSetting.Slider("blockOpacity", "字底色块", 1f, 0f, 1f, 0.05f, ::pct),
            FxSetting.Slider("ambient", "环境层", 1f, 0f, 2f, 0.05f, ::pct, hint = "夜空里的星点、薄烟和远处的小烟花"),
            FxSetting.Toggle("launches", "升空尾迹", true),
        )),
        FxSettingGroup("运动", listOf(
            FxSetting.Slider("textMotion", "文字动画", 1f, 0f, 1.5f, 0.05f, ::pct),
            FxSetting.Slider("riseSpeed", "镜头上升", 1f, 0f, 2f, 0.05f, ::pct),
            FxSetting.Slider("spin", "镜头旋转", 1f, 0f, 2f, 0.05f, ::pct),
        )),
    ),
    quickControls = listOf("family"),
    backdrop = FxBackdrop.NONE,
    create = ::HanabiFxRenderer,
)

/** 段落场景的管理：按转场帧画当前（与正在离场的）段落，提前备好下一段。 */
private class HanabiFxRenderer(private val env: FxEnv) : FxRenderer {
    private val accent = env.theme.accent and 0xffffff
    private val program: HanabiProgram
    private val tuning: HanabiTuning
    private val motion: Double
    private val left = env.safe.left
    private val top = env.safe.top
    private val innerWidth = max(1f, env.safe.width())
    private val innerHeight = max(1f, env.safe.height())

    init {
        val t = env.tuning
        val k = env.theme.intensity.factor.toDouble()
        val reduce = env.reduceMotion
        tuning = HanabiTuning(
            sparkAmount = t.float("sparkAmount").toDouble() * (if (reduce) 0.7 else 1.0),
            ornamentAmount = t.float("ornamentAmount").toDouble() * (if (reduce) 0.6 else 1.0),
            textMotion = t.float("textMotion").toDouble() * k * (if (reduce) 0.35 else 1.0),
            blockOpacity = t.float("blockOpacity").toDouble(),
            riseSpeed = t.float("riseSpeed").toDouble() * (if (reduce) 0.4 else 1.0),
            spin = if (reduce) 0.0 else t.float("spin").toDouble() * k,
            ambient = t.float("ambient").toDouble() * (if (reduce) 0.6 else 1.0),
            launches = t.bool("launches"),
            fontScale = env.fontScale.toDouble(),
        )
        motion = if (reduce) 0.4 else 1.0
        val family = t.string("family")
        val pool = HANABI_CATALOG.filter { it.family == family }.ifEmpty { HANABI_CATALOG }
        val lines = env.lines.map { l -> HLine(l.text, l.start, max(l.start + 0.05, l.end), l.words.map { HWord(it.text, it.start, it.end) }) }
        program = compileHanabi(lines, env.song.seed, env.song.duration, pool)
    }

    private val sky = HanabiSky(accent)
    private val scenes = HashMap<Int, HanabiScene>()
    private val nodes = HashMap<Int, RenderNode>()
    private val layerPaint = Paint()

    private fun scene(index: Int) = scenes.getOrPut(index) {
        HanabiScene(innerWidth.toDouble(), innerHeight.toDouble(), program, index, accent, tuning, motion)
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val time = frame.time
        sky.draw(canvas, env.width.toFloat(), env.height.toFloat())
        if (program.paragraphs.isEmpty()) return
        val frames = sceneFrames(program, time)
        val activeIndex = program.paragraphAt(time)
        val keep = frames.mapTo(HashSet()) { it.index }
        keep += activeIndex + 1
        scenes.keys.retainAll(keep)
        nodes.keys.retainAll(keep)

        canvas.save()
        canvas.clipRect(0f, 0f, env.width.toFloat(), env.height.toFloat())
        canvas.translate(left, top)
        val cx = innerWidth / 2
        val cy = innerHeight / 2
        val blurScale = max(1f, min(innerWidth, innerHeight) / 540f)
        for (f in frames) {
            if (f.alpha <= 0.002) continue
            val s = scene(f.index)
            canvas.save()
            canvas.translate(cx, cy + (f.y * innerHeight).toFloat())
            if (f.rotation != 0.0) canvas.rotate(Math.toDegrees(f.rotation).toFloat())
            if (f.scale != 1.0) canvas.scale(f.scale.toFloat(), f.scale.toFloat())
            canvas.translate(-cx, -cy)
            val blur = (f.blur * blurScale).toFloat()
            if (blur > 0.6f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated) {
                val node = nodes.getOrPut(f.index) { RenderNode("hanabi-${f.index}").apply { setClipToBounds(false) } }
                node.setPosition(0, 0, innerWidth.roundToInt(), innerHeight.roundToInt())
                val rc = node.beginRecording()
                try { s.draw(rc, time) } finally { node.endRecording() }
                node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL))
                node.setAlpha(f.alpha.toFloat().coerceIn(0f, 1f))
                canvas.drawRenderNode(node)
            } else if (f.alpha < 0.998) {
                layerPaint.alpha = (255 * f.alpha).roundToInt().coerceIn(0, 255)
                canvas.saveLayer(-innerWidth, -innerHeight, innerWidth * 2, innerHeight * 2, layerPaint)
                s.draw(canvas, time)
                canvas.restore()
            } else {
                s.draw(canvas, time)
            }
            canvas.restore()
        }
        canvas.restore()

        // 下一段提前备好（排版与烟花事件），避免换段那一帧卡顿；一帧只备一段。
        val next = program.paragraphs.getOrNull(activeIndex + 1)
        if (next != null && !scenes.containsKey(next.index) && time > next.startTime - 2.5) scene(next.index)
    }

    override fun release() {
        nodes.values.forEach { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) it.discardDisplayList() }
        nodes.clear()
        scenes.clear()
    }
}
