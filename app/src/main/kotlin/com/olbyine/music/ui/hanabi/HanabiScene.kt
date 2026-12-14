// Copyright (c) 2026 chthollyphile (folia-android, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 一个段落场景：世界整体上升、贯穿整段一直在转；每个镜头在世界里各自的高度上组装
// 烟花（主烟花、被唱到的小烟花、升空尾迹）→ 装饰件(back) → 字底色块 → 字 → 装饰件(front)。
// 移植自 hanabi/scene.ts（不含 PV 拼贴、辉光滤镜与随拍开花）。
package com.olbyine.music.ui.hanabi

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 运行参数（folia 的 HanabiTuning 默认值；reduceMotion 时减弱）。 */
internal class HanabiTuning(
    val sparkAmount: Double = 1.0,
    val ornamentAmount: Double = 1.0,
    val textMotion: Double = 1.0,
    val blockOpacity: Double = 1.0,
    val riseSpeed: Double = 1.0,
    val spin: Double = 1.0,
    val ambient: Double = 1.0,
    val launches: Boolean = true,
    val fontScale: Double = 1.0,
)

private const val SHOT_PARTICLES = 750
private const val MAX_SUNG_BURSTS = 28
private const val MAX_DISSOLVE_BURSTS = 24
private val DISSOLVE_SPARK = BurstSpec("botan", 10, 0.03, 0.65, intArrayOf(0, 1, 2), 0.25, 0.6)
private val BRIDGE_KINDS = listOf("mine", "senrin", "kiku", "botan", "ring", "crossette", "willow-ring", "strobe")

private fun <T> thin(items: List<T>, max: Int): List<T> {
    if (items.size <= max) return items
    val step = items.size.toDouble() / max
    return List(max) { items[floor(it * step).toInt()] }
}

/** 整首歌的旋转方向（每段从这个方向起转）。 */
internal fun hanabiSpinDirection(programSeed: String) = if (Math.floorMod(hashString("$programSeed:spin-direction"), 2) == 0) 1.0 else -1.0

private class SceneShot(
    val id: String,
    val profile: HanabiProfile,
    val startTime: Double,
    val endTime: Double,
    val isBridge: Boolean,
    val line: HLine?,
)

private class BuiltShot(
    val shot: SceneShot,
    val timing: ShotTiming,
    val palette: HanabiPalette,
    val text: HanabiText?,
    val bursts: List<BurstEvent>,
    val launches: List<LaunchEvent>,
    val lifeStart: Double,
    val lifeEnd: Double,
) {
    var plans: HashMap<BurstEvent, BurstPlan>? = null
    var ornaments: List<Ornament>? = null
}

internal class HanabiScene(
    private val width: Double,
    private val height: Double,
    program: HanabiProgram,
    paragraphIndex: Int,
    private val themeAccent: Int,
    private val tuning: HanabiTuning,
    motion: Double,
) {
    private val unit = min(width, height)
    private val seed: String
    private val timeline: Timeline
    private val built: List<BuiltShot>
    private val ambient: HanabiAmbient?
    private val paletteCache = HashMap<String, HanabiPalette>()
    private val drawer = SpriteDrawer()
    private val pen = CanvasPen(drawer)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val budget = IntArray(1)
    private lateinit var target: Canvas
    private val sink = drawer.sink({ target }, budget)
    private val active = ArrayList<BurstPlan>()

    private fun paletteOf(p: HanabiProfile) = paletteCache.getOrPut(p.palette) { resolvePalette(p.palette, themeAccent) }

    init {
        val paragraph = program.paragraphs[paragraphIndex]
        seed = "${program.seed}:p$paragraphIndex"
        val shots = paragraph.shots.map { s ->
            SceneShot(s.id, profileOf(s.kind), s.startTime, s.endTime, s.isBridge, if (s.isBridge) null else shotLine(program.lines, s.slices))
        }.ifEmpty { listOf(SceneShot("p$paragraphIndex", HANABI_CATALOG[0], paragraph.startTime, paragraph.endTime, true, null)) }

        val timelineShots = shots.map { shot ->
            val line = shot.line
            val words = line?.words.orEmpty().filter { it.text.isNotBlank() }
            val first = if (words.isEmpty()) line?.start else words[0].start
            val last = if (words.isEmpty()) line?.end else words.maxOf { it.end }
            TimelineShot(shot.startTime, shot.endTime, if (shot.isBridge) null else first, if (shot.isBridge) null else last, shot.isBridge, shot.profile.camera)
        }
        val (spinAngles, spinDrift) = planSpin(shots.map { it.endTime - it.startTime }, max(0.0, tuning.spin),
            hanabiSpinDirection(program.seed), Rng("$seed:spin"))
        timeline = Timeline(timelineShots, paragraph.endTime, height, max(0.0, tuning.riseSpeed), motion * max(0.0, tuning.textMotion),
            paragraph.transitionOut?.startTime, spinAngles, spinDrift)

        val lead = shots[0]
        val distantRate = shots.sumOf { when (it.profile.mood) { Mood.quiet -> 0.08; Mood.neutral -> 0.2; Mood.loud -> 0.35 } } / max(shots.size, 1)
        ambient = if (tuning.ambient > 0) HanabiAmbient(width, height, "$seed:ambient", paletteOf(lead.profile), paragraph.startTime,
            paragraph.endTime, min(2.0, tuning.ambient), distantRate) else null

        built = shots.mapIndexed { index, shot ->
            val profile = shot.profile
            val timing = timeline.timings[index]
            val palette = paletteOf(profile)
            val region = profile.region
            val text = if (shot.line != null && !shot.isBridge && shot.line.text.isNotBlank()) {
                val t = profile.text
                HanabiText(
                    width, height, shot.line, region.w * width, region.h * height,
                    TextSpec(t.layout, t.heroSize * tuning.fontScale, t.emphasis, t.tilt, t.block, t.enter, t.sing, t.exit, t.stagger, t.outline, t.hardShadow),
                    palette, "$seed:${shot.id}:text", timing.enterAt, timing.exitAt, timing.exitDuration,
                    max(0.0, tuning.textMotion), clamp01(tuning.blockOpacity),
                )
            } else null
            val (bursts, launches) = planShotEvents(shot, index, timing, palette, text)
            val burstEnd = bursts.maxOfOrNull { it.at + it.spec.duration } ?: Double.NEGATIVE_INFINITY
            val launchEnd = launches.maxOfOrNull { it.at + it.duration + 0.7 } ?: Double.NEGATIVE_INFINITY
            BuiltShot(
                shot, timing, palette, text, bursts, launches,
                min(timing.launchAt, timing.enterAt) - 0.25,
                maxOf(timing.exitAt + timing.exitDuration + 0.3, burstEnd + 0.05, launchEnd),
            )
        }
    }

    private fun screenToShot(item: Pair<Region, ShotTiming>, sx: Double, sy: Double, time: Double): Pt =
        Pt(sx - item.first.cx * width, sy - (item.first.cy * height + item.second.worldY + timeline.rise(time)))

    private fun planShotEvents(shot: SceneShot, index: Int, timing: ShotTiming, palette: HanabiPalette, text: HanabiText?): Pair<List<BurstEvent>, List<LaunchEvent>> {
        if (tuning.sparkAmount <= 0) return emptyList<BurstEvent>() to emptyList()
        val profile = shot.profile
        val region = profile.region
        val random = Rng("$seed:${shot.id}:$index:events")
        val bursts = ArrayList<BurstEvent>()
        val launches = ArrayList<LaunchEvent>()
        val located = region to timing
        fun locate(sx: Double, sy: Double, time: Double) = screenToShot(located, sx, sy, time)
        val withLaunch = profile.launch && tuning.launches

        fun launchTo(x: Double, y: Double, arrive: Double, key: String) {
            val at = arrive - LAUNCH_DURATION
            val bottom = locate(0.0, height * 1.03, at).y
            launches += LaunchEvent(x + (random() - 0.5) * width * 0.08, max(bottom, y + height * 0.2), x, y, at, LAUNCH_DURATION,
                palette.glow, "$seed:${shot.id}:$key:launch")
        }

        fun shaped(x: Double, y: Double, at: Double, spec: BurstSpec, key: String, scale: Double): BurstEvent {
            val shapedKind = spec.kind == "ring" || spec.kind == "willow-ring" || spec.kind == "heart" || spec.kind == "star"
            return if (shapedKind) {
                val squash = if (spec.kind == "ring") 0.4 + random() * 0.5 else 1.0
                BurstEvent(x, y, at, spec, key, scale, squash, (random() - 0.5) * 0.6)
            } else BurstEvent(x, y, at, spec, key, scale)
        }

        if (shot.isBridge) {
            val from = timing.start + 0.15
            val to = timing.end - 0.3
            val duration = max(0.0, to - from)
            val count = max(1, min(10, (duration / 0.75).roundToInt()))
            val kinds = if (profile.burst != null) listOf(profile.burst.kind) + BRIDGE_KINDS else BRIDGE_KINDS
            for (k in 0 until count) {
                val at = from + (if (count == 1) 0.0 else k.toDouble() / (count - 1) * duration * 0.85) + random() * 0.12
                val kind = kinds[min(kinds.size - 1, floor(random() * kinds.size).toInt())]
                val spec = burstPreset(kind, intArrayOf(k % 5, (k + 1) % 5, (k + 2) % 5))
                if (kind == "mine") {
                    val p = locate(width * (0.2 + random() * 0.6), height * 0.94, at)
                    bursts += BurstEvent(p.x, p.y, at, spec, "$seed:${shot.id}:b$k", 0.8 + random() * 0.3)
                    continue
                }
                val p = locate(width * (0.15 + random() * 0.7), height * (0.14 + random() * 0.34), at)
                bursts += shaped(p.x, p.y, at, spec, "$seed:${shot.id}:b$k", 0.55 + random() * 0.4)
                if (tuning.launches) launchTo(p.x, p.y, at, "b$k")
            }
            bursts.sortBy { it.at }
            return bursts to launches
        }

        val bounds = text?.bounds ?: Bounds(-region.w * width / 2, -region.h * height / 2, region.w * width, region.h * height)
        val centerX = bounds.x + bounds.width / 2
        val centerY = bounds.y + bounds.height / 2

        val main = profile.burst
        if (main != null) {
            val radius = main.radius * unit
            val at = timing.enterAt
            val key = "$seed:${shot.id}:main"
            val minY = height * 0.12 - region.cy * height
            val maxX = width * 0.42
            val points = ArrayList<Triple<Double, Double, Double>>()
            when {
                main.kind == "mine" -> {
                    val sx = if (profile.burstAt == "sides") listOf(0.25, 0.75) else listOf(0.3 + random() * 0.4)
                    sx.forEachIndexed { k, x -> points += Triple(x * width - region.cx * width, height * 0.94 - region.cy * height, at + k * 0.15) }
                }
                profile.burstAt == "behind" -> points += Triple(centerX + (random() - 0.5) * bounds.width * 0.15, centerY - radius * 0.15, at)
                profile.burstAt == "above" -> points += Triple(centerX + (random() - 0.5) * bounds.width * 0.3, max(minY, bounds.y - radius * 0.45), at)
                profile.burstAt == "sides" -> {
                    val dx = min(maxX, bounds.width / 2 + radius * 0.35)
                    points += Triple(centerX - dx, max(minY, centerY - radius * 0.3), at)
                    points += Triple(centerX + dx, max(minY, centerY - radius * 0.3), at + 0.15)
                }
                else -> {
                    val p = locate(width * (0.2 + random() * 0.6), height * (0.12 + random() * 0.22), timing.enterAt + 0.6)
                    points += Triple(p.x, p.y, at)
                }
            }
            points.forEachIndexed { k, (px, py, pat) ->
                val x = clamp(px, -region.cx * width + width * 0.06, width * (1 - region.cx) - width * 0.06)
                bursts += shaped(x, py, pat, main, "$key$k", 1.0)
                if (withLaunch && main.kind != "mine") launchTo(x, py, pat, "main$k")
            }
        }

        if (text != null) {
            val glyphs = text.anchors(timing.enterAt).mapIndexed { k, a -> k to a }.filter { !it.second.blank }
            val sung = profile.sungBurst
            if (sung != null) {
                val candidates = glyphs.filter { it.second.sungAt >= timing.enterAt && it.second.sungAt < timing.exitAt }
                thin(candidates, MAX_SUNG_BURSTS).forEachIndexed { n, (k, anchor) ->
                    val now = text.anchors(anchor.sungAt).getOrNull(k) ?: anchor
                    val colors = if (sung.colors.isNotEmpty()) IntArray(sung.colors.size) { j -> sung.colors[(j + n) % sung.colors.size] } else intArrayOf(n)
                    bursts += BurstEvent(now.x, now.y - now.size * 0.1, anchor.sungAt,
                        BurstSpec(sung.kind, sung.count, sung.radius, sung.duration, colors, sung.trail, sung.twinkle),
                        "$seed:${shot.id}:sung$k", clamp(now.size / (unit * 0.1), 0.6, 1.6))
                }
            }
            if (profile.text.exit == "dissolve") {
                val chosen = thin(glyphs, MAX_DISSOLVE_BURSTS)
                val step = min(0.05, timing.exitDuration * 0.6 / max(chosen.size, 1))
                chosen.forEachIndexed { n, (k, _) ->
                    val at = timing.exitAt + n * step
                    val now = text.anchors(at).getOrNull(k) ?: return@forEachIndexed
                    bursts += BurstEvent(now.x, now.y, at, DISSOLVE_SPARK, "$seed:${shot.id}:dissolve$k", 1.0)
                }
            }
        }
        bursts.sortBy { it.at }
        return bursts to launches
    }

    private fun ornamentsOf(item: BuiltShot): List<Ornament> {
        item.ornaments?.let { return it }
        val region = item.shot.profile.region
        val bounds = item.text?.bounds ?: Bounds(-region.w * width / 2, -region.h * height / 2, region.w * width, region.h * height)
        val text = item.text
        val anchorsAt: (Double) -> List<GlyphAnchor> = if (text != null) { t -> text.anchors(t) } else { _ -> emptyList() }
        val list = if (tuning.ornamentAmount > 0) item.shot.profile.ornaments.mapIndexed { k, spec ->
            Ornament(spec, width, height, "$seed:${item.shot.id}:ornament$k", item.palette, bounds, anchorsAt,
                item.timing.enterAt, item.timing.exitAt, item.timing.exitDuration, min(2.0, tuning.ornamentAmount))
        } else emptyList()
        item.ornaments = list
        return list
    }

    private fun drawFireworks(canvas: Canvas, item: BuiltShot, time: Double) {
        if (item.bursts.isEmpty() && item.launches.isEmpty()) return
        target = canvas
        val plans = item.plans ?: HashMap<BurstEvent, BurstPlan>().also { item.plans = it }
        active.clear()
        for (e in item.bursts) {
            if (e.at > time) break
            if (time > e.at + e.spec.duration) continue
            val plan = plans.getOrPut(e) { planBurst(e, item.palette, unit, max(0.0, tuning.sparkAmount)) }
            if (time >= plan.at && time <= plan.end) active += plan
        }
        budget[0] = (SHOT_PARTICLES * 0.2).toInt()
        for (l in item.launches) {
            if (time < l.at || time > launchEnd(l)) continue
            if (!drawLaunch(l, time, unit, sink)) break
        }
        val used = (SHOT_PARTICLES * 0.2).toInt() - budget[0]
        budget[0] = SHOT_PARTICLES - used
        drawBursts(active, time, budget[0], sink)
    }

    fun draw(canvas: Canvas, time: Double) {
        val cam = timeline.camera(time)
        val rise = timeline.rise(time)
        val cx = (width / 2).toFloat()
        val cy = (height / 2).toFloat()
        canvas.save()
        canvas.translate((width / 2 + cam.dx).toFloat(), (height / 2 + cam.dy).toFloat())
        if (cam.rotation != 0.0) canvas.rotate(Math.toDegrees(cam.rotation).toFloat())
        canvas.scale(cam.scale.toFloat(), cam.scale.toFloat())
        canvas.translate(-cx, -cy)

        ambient?.drawBack(canvas, time, rise)

        canvas.save()
        canvas.rotate(Math.toDegrees(timeline.spin(time)).toFloat(), cx, cy)
        canvas.translate(0f, rise.toFloat())
        pen.canvas = canvas
        for (item in built) {
            if (time < item.lifeStart || time > item.lifeEnd) {
                if (item.plans != null || item.ornaments != null) { item.plans = null; item.ornaments = null }
                continue
            }
            val region = item.shot.profile.region
            val worldY = item.timing.worldY
            canvas.save()
            canvas.rotate(Math.toDegrees(-item.timing.spin).toFloat(), cx, (height / 2 + worldY).toFloat())
            canvas.translate((region.cx * width).toFloat(), (region.cy * height + worldY).toFloat())
            drawFireworks(canvas, item, time)
            val ornaments = ornamentsOf(item)
            for (o in ornaments) if (!o.front) o.draw(pen, time)
            item.text?.let {
                it.drawBlocks(canvas, textPaint, time)
                it.drawGlyphs(canvas, textPaint, time)
            }
            for (o in ornaments) if (o.front) o.draw(pen, time)
            canvas.restore()
        }
        canvas.restore()

        ambient?.drawFront(canvas, time, rise)
        canvas.restore()
    }
}

/** 夜空：四个色标的竖向渐变（不随段落变）。 */
internal class HanabiSky(themeAccent: Int, private val opacity: Double = 0.85) {
    private val stops = skyStops(themeAccent)
    private val paint = Paint()
    private var shaderHeight = -1f

    fun draw(canvas: Canvas, width: Float, height: Float) {
        if (opacity <= 0) return
        if (height != shaderHeight) {
            shaderHeight = height
            paint.shader = LinearGradient(0f, 0f, 0f, height, stops.map { it.second or 0xff000000.toInt() }.toIntArray(),
                stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        }
        paint.alpha = (255 * clamp01(opacity)).roundToInt()
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}
