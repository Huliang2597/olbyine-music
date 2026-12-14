// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 群唱（cappella/VisualizerCappella.tsx）：歌词变成群聊气泡，左右几位「群友」轮流发言，
// 当前那条放大、逐字浮现、气泡随字变宽，间奏冒出表情。表情包与内置头像是上游的图片（作者声明可自由使用的 AI 生成图，
// 缩小后放在 assets/cappella）；还没读出来时表情用 emoji 顶着。上游的自定义表情包 / 头像（用户上传）没有移植。
package com.olbyine.music.ui.lyricfx

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.concurrent.thread

internal val CappellaStyle = FxStyle(
    id = "cappella",
    label = "群唱",
    description = "把歌词排成群聊，几位群友轮流发言，间奏发个表情",
    order = 80,
    previewSeed = "cappella-preview",
    glyph = FxGlyphs.CAPPELLA,
    settings = listOf(
        FxSettingGroup("群唱参数", listOf(
            FxSetting.Choice("avatarSource", "头像来源", "cover", listOf("cover" to "封面", "builtin" to "内置头像", "color" to "色块")),
            FxSetting.Toggle("showEmoMessages", "显示表情包", true),
        )),
    ),
    quickControls = listOf("avatarSource", "showEmoMessages"),
    create = ::CappellaRenderer,
)

// ---------------------------------------------------------------------------------------------
// 常量与强度配置（cappellaConstants.ts / cappellaIntensity.ts）

private const val SHORT_LINE_CHAR_LIMIT = 12
private const val MAX_VISIBLE_MESSAGES = 20
private const val AVATAR_GRID = 3
private val LEFT_AVATARS = intArrayOf(0, 3, 6, 1, 4)
private const val RIGHT_AVATAR = 8
private const val DEFAULT_CHAR_FADE = 0.22
private const val MIN_CHAR_FADE = 0.04
private const val WIDTH_LOOKAHEAD = 0.2
private val EMO_POOL = listOf("😆", "🥰", "😴", "🎶", "✨", "😌", "🤩", "🫶", "💤", "🎧")

private class CapSeq(
    val forceRightEvery: Int, val carryChance: Double, val sides: BooleanArray /* true = 右 */,
    val flipChance: Double, val emoChance: Double, val minLinesBetweenEmo: Int, val maxEmoRatio: Double,
)

private class CapMotion(
    val enterY: Float, val enterScale: Float, val enterDur: Double,
    val exitY: Float, val exitScale: Float, val exitDur: Double,
    val stiffness: Float, val damping: Float, val mass: Float,
    val activeScale: Float, val passedScale: Float, val passedOpacity: Float,
    val activeFont: Float, val inactiveFont: Float,
    val activePadX: Float, val activePadY: Float, val inactivePadX: Float, val inactivePadY: Float,
    val activeMinH: Float, val inactiveMinH: Float,
    val glowOpacity: Float, val glowDur: Double, val glowRightAlpha: Float, val glowLeftAlpha: Float,
    val shadowAlpha: Float, val emoActive: Float, val emoInactive: Float, val emoEnterScale: Float, val emoSizeDur: Double,
)

private fun sides(vararg s: Char) = BooleanArray(s.size) { s[it] == 'R' }

private fun capConfig(i: FxIntensity): Pair<CapSeq, CapMotion> = when (i) {
    FxIntensity.CALM -> CapSeq(7, .92, sides('L', 'L', 'R', 'L', 'R'), .08, 0.0, 6, 0.0) to
        CapMotion(14f, .992f, .28, -10f, .985f, .22, 280f, 30f, .78f, 1.07f, .96f, .88f, 1.22f, .96f,
            18f, 14f, 16f, 12f, 58f, 44f, .26f, 2.2, .26f, .14f, .24f, 132f, 96f, .74f, .22)
    FxIntensity.CHAOTIC -> CapSeq(3, .36, sides('L', 'R', 'R', 'L', 'R', 'L'), .42, .22, 2, 1.0 / 6) to
        CapMotion(30f, .968f, .38, -26f, .94f, .28, 360f, 24f, .68f, 1.18f, .88f, .76f, 1.4f, .92f,
            22f, 17f, 15f, 11f, 68f, 42f, .52f, 1.35, .42f, .24f, .42f, 178f, 122f, .54f, .28)
    FxIntensity.NORMAL -> CapSeq(5, .68, sides('L', 'R', 'L', 'R', 'R'), .18, .1, 3, 1.0 / 8) to
        CapMotion(22f, .98f, .32, -18f, .965f, .24, 340f, 28f, .72f, 1.12f, .92f, .82f, 1.34f, .94f,
            20f, 16f, 16f, 12f, 64f, 44f, .4f, 1.8, .34f, .18f, .34f, 160f, 110f, .6f, .25)
}

// ---------------------------------------------------------------------------------------------
// 消息（cappellaMessages.ts）

private enum class CapKind { TITLE, LYRIC, EMO }

private class CapMsg(
    val id: String,
    val kind: CapKind,
    val text: String,
    val line: FxLine?,
    val lineIndex: Int,
    val right: Boolean,
    val avatarIndex: Int,
    val emoji: String = "",
    val actStart: Double = 0.0,
    val actEnd: Double = 0.0,
)

private fun seededUnit(vararg parts: Any): Double = (fxHash(parts.joinToString("|")).toLong() and 0xffffffffL) / 4294967295.0

private fun pickEmo(vararg parts: Any): String = EMO_POOL[(floor(seededUnit(*parts) * EMO_POOL.size).toInt()).coerceIn(0, EMO_POOL.size - 1)]

private fun isInterlude(line: FxLine) = !hasReadableText(line.text)

private fun buildMessages(lines: List<FxLine>, title: String, seq: CapSeq, showEmo: Boolean, forcePreviewEmo: Boolean): List<CapMsg> {
    val out = ArrayList<CapMsg>()
    out += CapMsg("title", CapKind.TITLE, title, null, -1, true, AVATAR_GRID * AVATAR_GRID - 1)
    if (lines.isEmpty()) {
        if (showEmo) out += CapMsg("emo-no-lyrics", CapKind.EMO, "", null, 0, true, RIGHT_AVATAR,
            pickEmo("no-lyrics", title, seq.forceRightEvery), 0.0, 999999.0)
        return out
    }
    var seqCursor = 0
    var nextLeft = 0
    var last: Pair<Boolean, Int>? = null
    var sinceEmo = Int.MAX_VALUE / 2
    var emoCount = 0
    val emoCap = floor(lines.size * seq.maxEmoRatio).toInt()
    lines.forEachIndexed { i, line ->
        val next = lines.getOrNull(i + 1)
        val short = line.text.count { !it.isWhitespace() } <= SHORT_LINE_CHAR_LIMIT
        val forceRight = (i + 1) % seq.forceRightEvery == 0
        val carry = short && last != null && seededUnit("carry", line.start, i) <= seq.carryChance
        val base = seq.sides[seqCursor % seq.sides.size]
        val flip = !forceRight && seededUnit("flip", line.start, i) < seq.flipChance
        val side = if (flip) !base else base
        val sender: Pair<Boolean, Int> = when {
            forceRight -> true to RIGHT_AVATAR
            carry && last != null -> last!!
            else -> side to (if (side) RIGHT_AVATAR else nextLeft)
        }
        val interlude = isInterlude(line)
        val effEnd = min(line.renderEnd, next?.start ?: Double.POSITIVE_INFINITY)
        if (interlude && showEmo) {
            out += CapMsg("emo-${line.start}-$i", CapKind.EMO, "", line, i, sender.first, sender.second,
                pickEmo("interlude", line.start, i), line.start, max(line.start + .12, effEnd))
        } else if (!interlude) {
            out += CapMsg("line-${line.start}-$i", CapKind.LYRIC, line.text, line, i, sender.first, sender.second)
        }
        sinceEmo++
        val canEmo = !interlude && showEmo && seq.emoChance > 0 && emoCount < emoCap &&
            sinceEmo >= seq.minLinesBetweenEmo && line.hints.transition == FxTransition.NORMAL
        if (canEmo && seededUnit("random-emo", line.start, line.end, i, seq.emoChance) < seq.emoChance) {
            out += CapMsg("emo-reaction-${line.start}-$i", CapKind.EMO, "", line, i, sender.first, sender.second,
                pickEmo("reaction", line.start, line.end, i, if (sender.first) "right" else "left"),
                line.end, max(line.end + .08, effEnd))
            emoCount++
            sinceEmo = 0
        }
        when {
            forceRight -> { seqCursor = 0; last = null }
            !carry -> { if (!sender.first) nextLeft++; seqCursor++; last = sender }
            else -> last = sender
        }
    }
    if (forcePreviewEmo && showEmo && out.none { it.kind == CapKind.EMO }) {
        out.add(1, CapMsg("emo-preview", CapKind.EMO, "", lines.firstOrNull(), -1, true, RIGHT_AVATAR,
            pickEmo("preview-emo", title, lines.size), 0.0, Double.POSITIVE_INFINITY))
    }
    return out
}

// ---------------------------------------------------------------------------------------------
// 气泡排版：按字素折行（pre-wrap + overflow-wrap:anywhere），给逐字显现和逐字变宽用

private class CapText(
    val graphemes: List<FxGrapheme>,
    val widths: FloatArray,
    /** 每个字素的行号与行内 x。 */
    val row: IntArray,
    val x: FloatArray,
    val rows: Int,
    val maxRowWidth: Float,
)

private fun layoutGraphemes(gs: List<FxGrapheme>, count: Int, paint: Paint, maxW: Float, widthsIn: FloatArray? = null): CapText {
    val n = min(count, gs.size)
    val widths = widthsIn ?: FloatArray(gs.size) { paint.measureText(gs[it].text) }
    val row = IntArray(n)
    val xs = FloatArray(n)
    var r = 0
    var x = 0f
    var lineStart = 0
    var maxRow = 0f
    var i = 0
    while (i < n) {
        val g = gs[i].text
        val space = g.isBlank()
        if (g == "\n") { r++; x = 0f; lineStart = i + 1; row[i] = r; xs[i] = 0f; i++; continue }
        if (x == 0f && space && i > lineStart) { row[i] = r; xs[i] = 0f; i++; lineStart = i; continue }
        if (x + widths[i] > maxW && i > lineStart && !space) {
            // 尽量在空格处折：把空格之后的那段挪到下一行
            var brk = -1
            for (k in i - 1 downTo lineStart) if (gs[k].text.isBlank()) { brk = k; break }
            if (brk >= lineStart && brk < i - 1) {
                r++
                var nx = 0f
                for (k in brk + 1 until i) { row[k] = r; xs[k] = nx; nx += widths[k] }
                x = nx
                lineStart = brk + 1
            } else {
                r++; x = 0f; lineStart = i
            }
        }
        row[i] = r; xs[i] = x; x += widths[i]
        i++
    }
    for (k in 0 until n) if (!gs[k].text.isBlank()) maxRow = max(maxRow, xs[k] + widths[k])
    return CapText(gs, widths, row, xs, if (n == 0) 1 else r + 1, maxRow)
}

// ---------------------------------------------------------------------------------------------

private class RowState(val msg: CapMsg) {
    var y = Float.NaN
    var vy = 0f
    var scale = 1f
    var vScale = 0f
    var margin = 0f
    var vMargin = 0f
    var opacity = 1f
    var bw = Float.NaN
    var bh = Float.NaN
    var emoSize = Float.NaN
    var appearWall = Double.NEGATIVE_INFINITY
    var exitWall = Double.NaN
    var lastX = 0f
}

private class RowLayout(val st: RowState, val active: Boolean, val passed: Boolean, val width: Float, val height: Float, val margin: Float, val fontSize: Float, val padX: Float, val padY: Float)

private class CappellaRenderer(private val env: FxEnv) : FxRenderer {
    private val theme = env.theme
    private val css = env.density
    private val cfg = capConfig(theme.intensity)
    private val seq = cfg.first
    private val motion = cfg.second
    private val showEmo = env.tuning.bool("showEmoMessages")
    private val avatarSource = env.tuning.string("avatarSource")
    private val coverAvatar = avatarSource == "cover" && env.song.cover != null
    /** 内置头像：封面来源却没有封面时也用它（resolveCappellaAvatarUrl）。 */
    private val builtinAvatar = avatarSource == "builtin" || (avatarSource == "cover" && env.song.cover == null)
    private val avatarSeed = env.song.title?.takeIf { it.isNotBlank() } ?: env.song.seed
    private val artShader = HashMap<Bitmap, BitmapShader>()
    private val emoRect = RectF()
    private val emoBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    init { CappellaArt.ensure() }
    private val messages = buildMessages(env.lines, env.song.title?.takeIf { it.isNotBlank() } ?: "未在播放",
        seq, showEmo, env.preview)
    private val baseFont = (18f * env.fontScale).coerceIn(15f, 26f) * css
    private val panelW = min(max(env.width - 32 * css, 1f), 896 * css)
    private val panelLeft = (env.width - panelW) / 2f
    private val maxTextW = max(96 * css, floor(panelW * (if (env.width >= 640 * css) .68f else .78f) - 56 * css))
    private val gap = 12 * css
    private val avatar = 40 * css

    private val textPaint = fxTextPaint(theme, baseFont, 400)
    private val stampPaint = fxTextPaint(theme, 11 * css, 500)
    private val emoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = css }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)

    private val states = LinkedHashMap<String, RowState>()
    private val graphemeCache = HashMap<Int, List<FxGrapheme>>()
    private val widthCache = HashMap<Long, FloatArray>()
    private val prefixCache = HashMap<Long, CapText>()
    private val coverShader: BitmapShader? = env.song.cover?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val shaderMatrix = Matrix()
    private var lastWall = Double.NaN
    private var lastTime = Double.NaN

    override val animatesWhenPaused get() = true

    private fun graphemes(line: FxLine) = graphemeCache.getOrPut(line.index) {
        if (graphemeCache.size > 40) graphemeCache.clear()
        lineGraphemes(line)
    }

    private fun widths(line: FxLine, fs: Float): FloatArray = widthCache.getOrPut(line.index.toLong() shl 20 or fs.toBits().toLong().and(0xfffff)) {
        if (widthCache.size > 80) widthCache.clear()
        textPaint.textSize = fs
        graphemes(line).map { textPaint.measureText(it.text) }.toFloatArray()
    }

    private fun textLayout(msg: CapMsg, fs: Float, count: Int = Int.MAX_VALUE): CapText {
        textPaint.textSize = fs
        val line = msg.line
        if (msg.kind == CapKind.TITLE || line == null) {
            var o = 0
            val gs = splitGraphemes(msg.text).map { g -> FxGrapheme(g, 0.0, 0.0, o).also { o += g.length } }
            return layoutGraphemes(gs, gs.size, textPaint, maxTextW)
        }
        val gs = graphemes(line)
        val c = min(count, gs.size)
        val key = (line.index.toLong() shl 32) or (c.toLong() shl 12) or (fs.toInt().toLong() and 0xfff)
        return prefixCache.getOrPut(key) {
            if (prefixCache.size > 120) prefixCache.clear()
            layoutGraphemes(gs, c, textPaint, maxTextW, widths(line, fs))
        }
    }

    private fun stateOf(msg: CapMsg, t: Double, lineIndex: Int): Pair<Boolean, Boolean> = when (msg.kind) {
        CapKind.TITLE -> false to false
        CapKind.EMO -> (t >= msg.actStart && t < msg.actEnd) to (t >= msg.actEnd)
        CapKind.LYRIC -> (msg.lineIndex == lineIndex) to (lineIndex >= 0 && msg.lineIndex < lineIndex)
    }

    private fun lh(fs: Float) = fs * 1.45f

    /** 气泡（或表情）在当前状态下的目标尺寸。 */
    private fun bubbleSize(msg: CapMsg, active: Boolean, t: Double): Triple<Float, Float, Float> {
        val fs = when {
            msg.kind == CapKind.TITLE -> baseFont
            active -> baseFont * motion.activeFont
            else -> baseFont * motion.inactiveFont
        }
        val padX = (if (active) motion.activePadX else motion.inactivePadX) * css
        val padY = (if (active) motion.activePadY else motion.inactivePadY) * css
        val minH = max((if (active) motion.activeMinH else motion.inactiveMinH) * css, lh(fs) + padY * 2)
        val count = if (active && msg.kind == CapKind.LYRIC && msg.line != null) {
            val gs = graphemes(msg.line)
            gs.count { it.start - WIDTH_LOOKAHEAD <= t }
        } else Int.MAX_VALUE
        val lay = textLayout(msg, fs, count)
        var w = lay.maxRowWidth + padX * 2 + 2 * css
        val h = max(lay.rows * lh(fs) + padY * 2 + 2 * css, minH)
        if (active) w = max(w, 72 * css)
        return Triple(w, h, fs)
    }

    private fun fullHeight(msg: CapMsg, active: Boolean): Float {
        if (msg.kind == CapKind.EMO) return (if (active) motion.emoActive else motion.emoInactive) * css
        val fs = when { msg.kind == CapKind.TITLE -> baseFont; active -> baseFont * motion.activeFont; else -> baseFont * motion.inactiveFont }
        val padY = (if (active) motion.activePadY else motion.inactivePadY) * css
        val minH = max((if (active) motion.activeMinH else motion.inactiveMinH) * css, lh(fs) + padY * 2)
        return max(textLayout(msg, fs).rows * lh(fs) + padY * 2 + 2 * css, minH)
    }

    private fun estimatedRowHeight(msg: CapMsg, active: Boolean): Float {
        val h = fullHeight(msg, active)
        val overflow = if (active && motion.activeScale > 1) ceil(h * (motion.activeScale - 1)) else 0f
        return h + overflow + gap + if (msg.kind == CapKind.EMO) 48 * css else 0f
    }

    private fun spring(pos: Float, vel: Float, target: Float, dt: Float): Pair<Float, Float> {
        var p = pos
        var v = vel
        val steps = max(1, ceil(dt / (1f / 120f)).toInt())
        val h = dt / steps
        repeat(steps) {
            val c = max(motion.damping, 2f * kotlin.math.sqrt(motion.stiffness * motion.mass))
            val a = (-motion.stiffness * (p - target) - c * v) / motion.mass
            v += a * h
            p += v * h
        }
        return p to v
    }

    override fun draw(canvas: Canvas, frame: FxFrame) {
        val t = frame.time
        val wall = frame.wallTime
        val dt = if (lastWall.isNaN()) 0f else (wall - lastWall).toFloat().coerceIn(0f, .1f)
        val jumped = !lastTime.isNaN() && (t < lastTime - .25 || t > lastTime + max(1.0, dt * 4.0))
        val first = lastWall.isNaN() || jumped
        lastWall = wall
        lastTime = t
        if (jumped) states.clear()
        val snap = first || env.reduceMotion

        // 可见消息：从最新往回堆，堆满可用高度就停（getVisibleMessages）
        var visibleLine = -1
        for (l in env.lines.indices.reversed()) if (t >= env.lines[l].start) { visibleLine = l; break }
        val candidates = messages.filter {
            when (it.kind) {
                CapKind.TITLE -> true
                CapKind.EMO -> t >= it.actStart
                CapKind.LYRIC -> it.lineIndex <= visibleLine
            }
        }
        val top = env.safe.top + 48 * css
        val usable = max(200 * css, env.safe.height() - 240 * css)
        val visible = ArrayList<CapMsg>()
        var acc = 0f
        for (i in candidates.indices.reversed()) {
            val m = candidates[i]
            val active = stateOf(m, t, frame.lineIndex).first
            val est = estimatedRowHeight(m, active)
            if (acc + est > usable && visible.size >= 2) break
            acc += est
            visible.add(0, m)
            if (visible.size >= MAX_VISIBLE_MESSAGES) break
        }

        // 走掉的行进入退场
        val visibleIds = visible.mapTo(HashSet()) { it.id }
        val iter = states.values.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            if (s.msg.id !in visibleIds) {
                if (snap) { iter.remove(); continue }
                if (s.exitWall.isNaN()) s.exitWall = wall
                if (wall - s.exitWall > motion.exitDur) iter.remove()
            } else s.exitWall = Double.NaN
        }

        // 布局（自上而下），弹簧跟随
        val layouts = ArrayList<RowLayout>(visible.size)
        var y = top
        for (m in visible) {
            val st = states.getOrPut(m.id) { RowState(m).also { s -> if (!snap) s.appearWall = wall } }
            val (active, passed) = stateOf(m, t, frame.lineIndex)
            val w: Float; val h: Float; var fs = baseFont; var padX = 0f; var padY = 0f
            if (m.kind == CapKind.EMO) {
                val target = (if (active) motion.emoActive else motion.emoInactive) * css
                st.emoSize = if (st.emoSize.isNaN() || snap) target else st.emoSize + (target - st.emoSize) * clamp01(dt / motion.emoSizeDur.toFloat() * 3f)
                w = st.emoSize; h = st.emoSize
            } else {
                val (tw, th, f) = bubbleSize(m, active, t)
                fs = f
                padX = (if (active) motion.activePadX else motion.inactivePadX) * css
                padY = (if (active) motion.activePadY else motion.inactivePadY) * css
                val k = clamp01(dt / .2f * 3f)
                st.bw = if (st.bw.isNaN() || snap) tw else st.bw + (tw - st.bw) * k
                st.bh = if (st.bh.isNaN() || snap) th else st.bh + (th - st.bh) * k
                w = st.bw; h = st.bh
            }
            val overflowTarget = if (active && motion.activeScale > 1) ceil(max(fullHeight(m, true), 40 * css) * (motion.activeScale - 1)) else 0f
            val scaleTarget = if (active) motion.activeScale else if (passed) motion.passedScale else 1f
            val opTarget = if (passed) motion.passedOpacity else 1f
            if (snap) {
                st.scale = scaleTarget; st.vScale = 0f; st.margin = overflowTarget; st.vMargin = 0f; st.opacity = opTarget
            } else {
                spring(st.scale, st.vScale, scaleTarget, dt).let { (p, v) -> st.scale = p; st.vScale = v }
                spring(st.margin, st.vMargin, overflowTarget, dt).let { (p, v) -> st.margin = p; st.vMargin = v }
                st.opacity += (opTarget - st.opacity) * clamp01(dt * 10f)
            }
            val rowTop = y + st.margin + if (m.kind == CapKind.EMO) 48 * css else 0f
            val rowH = max(h, avatar)
            if (st.y.isNaN() || snap) { st.y = rowTop; st.vy = 0f } else spring(st.y, st.vy, rowTop, dt).let { (p, v) -> st.y = p; st.vy = v }
            layouts += RowLayout(st, active, passed, w, h, st.margin, fs, padX, padY)
            y = rowTop + rowH + gap
        }

        // 退场中的行（不再参与布局，留在原处淡出上移）
        for (s in states.values) if (!s.exitWall.isNaN()) {
            val (a, p) = stateOf(s.msg, t, frame.lineIndex)
            val w = if (s.msg.kind == CapKind.EMO) s.emoSize else s.bw
            val h = if (s.msg.kind == CapKind.EMO) s.emoSize else s.bh
            if (w.isNaN() || h.isNaN()) continue
            val (_, _, fs) = if (s.msg.kind == CapKind.EMO) Triple(0f, 0f, baseFont) else bubbleSize(s.msg, a, t)
            val padX = (if (a) motion.activePadX else motion.inactivePadX) * css
            val padY = (if (a) motion.activePadY else motion.inactivePadY) * css
            drawRow(canvas, RowLayout(s, a, p, w, h, s.margin, fs, padX, padY), t, wall)
        }
        for (l in layouts) drawRow(canvas, l, t, wall)
    }

    private fun drawRow(canvas: Canvas, l: RowLayout, t: Double, wall: Double) {
        val st = l.st
        val m = st.msg
        val right = m.right
        // 行级进出场
        var alpha = 1f
        var dy = 0f
        var rowScale = 1f
        if (!st.exitWall.isNaN()) {
            val p = easeInCubic(tween(wall - st.exitWall, motion.exitDur).toFloat())
            alpha = 1 - p; dy = motion.exitY * css * p; rowScale = lerp(1f, motion.exitScale, p)
        } else if (st.appearWall.isFinite()) {
            val p = easeOutCubic(tween(wall - st.appearWall, motion.enterDur).toFloat())
            alpha = p; dy = motion.enterY * css * (1 - p); rowScale = lerp(motion.enterScale, 1f, p)
        }
        alpha *= st.opacity
        if (alpha <= .003f) return

        val rowH = max(l.height, avatar)
        val bottom = st.y + rowH + dy
        val panelRight = panelLeft + panelW
        val groupW = avatar + gap + l.width
        val groupLeft = if (right) panelRight - groupW else panelLeft
        val originX = if (right) panelRight else panelLeft
        val save = canvas.save()
        // 进出场缩放绕行中心，激活缩放绕气泡底角（transformOrigin 100%/0% 100%）
        canvas.scale(rowScale, rowScale, (groupLeft + groupLeft + groupW) / 2f, bottom - rowH / 2f)
        canvas.scale(st.scale, st.scale, originX, bottom)
        val a255 = (alpha * 255).toInt().coerceIn(0, 255)

        // 头像
        val avX = if (right) panelRight - avatar else panelLeft
        drawAvatar(canvas, m, avX, bottom - avatar, a255)

        val bx = if (right) avX - gap - l.width else avX + avatar + gap
        val by = bottom - l.height
        if (m.kind == CapKind.EMO) {
            val enter = if (st.appearWall.isFinite()) easeOutCubic(tween(wall - st.appearWall, motion.enterDur).toFloat()) else 1f
            val s = lerp(motion.emoEnterScale, 1f, enter)
            val rot = if (env.reduceMotion) 0f else 1.6f * sin(wall * 2 * Math.PI / 1.9).toFloat()
            val c = canvas.save()
            canvas.rotate(rot, bx + l.width / 2, by + l.height / 2)
            canvas.scale(s, s, bx + l.width / 2, by + l.height / 2)
            val pack = CappellaArt.emo
            if (!pack.isNullOrEmpty()) {
                // 图片按 contain 放进方框，圆角 16（rounded-2xl）
                val bmp = pack[(cappellaHash(m.id) % pack.size.toLong()).toInt()]
                val k = min(l.width / bmp.width, l.height / bmp.height)
                val bw = bmp.width * k; val bh = bmp.height * k
                emoRect.set(bx + (l.width - bw) / 2, by + (l.height - bh) / 2, bx + (l.width + bw) / 2, by + (l.height + bh) / 2)
                val sh = artShader.getOrPut(bmp) { BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
                shaderMatrix.reset()
                shaderMatrix.setScale(k, k)
                shaderMatrix.postTranslate(emoRect.left, emoRect.top)
                sh.setLocalMatrix(shaderMatrix)
                emoBitmapPaint.shader = sh
                emoBitmapPaint.alpha = (a255 * enter).toInt()
                canvas.drawRoundRect(emoRect, 16 * css, 16 * css, emoBitmapPaint)
                emoBitmapPaint.shader = null
            } else {
                emoPaint.textSize = l.width * .78f
                emoPaint.alpha = (a255 * enter).toInt()
                val fm = emoPaint.fontMetrics
                canvas.drawText(m.emoji, bx + l.width / 2, by + l.height / 2 - (fm.ascent + fm.descent) / 2, emoPaint)
            }
            canvas.restoreToCount(c)
            if (t >= m.actEnd) drawStamp(canvas, m, right, bx, bx + l.width, bottom - 2 * css, t - m.actEnd, a255)
        } else {
            drawBubble(canvas, l, bx, by, t, wall, a255)
            val line = m.line
            if (line != null) {
                val ready = if (l.passed) Double.NEGATIVE_INFINITY else readyTime(line)
                if (t >= ready) drawStamp(canvas, m, right, bx, bx + l.width, bottom - 4 * css, if (ready.isFinite()) t - ready else 1.0, a255)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun readyTime(line: FxLine): Double {
        val gs = graphemes(line)
        if (gs.isEmpty()) return line.end
        var latest = line.start
        for (g in gs) latest = max(latest, g.start + fadeOf(g))
        return latest
    }

    private fun fadeOf(g: FxGrapheme) = if (g.end > g.start) max(g.end - g.start, MIN_CHAR_FADE) else DEFAULT_CHAR_FADE

    private fun bubbleColors(m: CapMsg): Triple<Int, Int, Int> {
        if (m.right) return Triple(
            withAlpha(mixColor(theme.accent, theme.primary, .18f), .94f),
            withAlpha(mixColor(theme.accent, theme.primary, .34f), .3f),
            theme.background,
        )
        val tone = (m.avatarIndex % 9) / 8f
        val mix = .18f + tone * .62f
        return Triple(
            mixColor(theme.secondary, theme.accent, mix),
            withAlpha(mixColor(theme.secondary, theme.accent, min(mix + .18f, 1f)), .26f),
            theme.primary,
        )
    }

    private fun drawBubble(canvas: Canvas, l: RowLayout, bx: Float, by: Float, t: Double, wall: Double, a255: Int) {
        val m = l.st.msg
        val (bg, border, fg) = bubbleColors(m)
        val big = 24 * css
        val small = 6 * css
        for (i in 0 until 8) radii[i] = big
        if (m.right) { radii[4] = small; radii[5] = small } else { radii[6] = small; radii[7] = small }
        rect.set(bx, by, bx + l.width, by + l.height)
        path.rewind()
        path.addRoundRect(rect, radii, Path.Direction.CW)

        fill.color = bg
        fill.alpha = (android.graphics.Color.alpha(bg) * a255 / 255)
        if (l.active) fill.setShadowLayer(24 * css, 0f, 18 * css,
            withAlpha(mixColor(theme.background, theme.accent, .2f), motion.shadowAlpha * a255 / 255f))
        else fill.clearShadowLayer()
        canvas.drawPath(path, fill)
        fill.clearShadowLayer()

        val c = canvas.save()
        canvas.clipPath(path)
        if (l.active && !env.reduceMotion) {
            val glowA = (if (m.right) motion.glowRightAlpha else motion.glowLeftAlpha)
            val glow = withAlpha(android.graphics.Color.WHITE, glowA)
            val w2 = l.width * 2
            val phase = ((wall / motion.glowDur) % 1.0).toFloat()
            val ox = bx - phase * l.width
            val dx = .966f; val dyv = .259f
            val len = w2 * dx + l.height * dyv
            val cx = ox + w2 / 2; val cy = by + l.height / 2
            glowPaint.shader = LinearGradient(cx - dx * len / 2, cy - dyv * len / 2, cx + dx * len / 2, cy + dyv * len / 2,
                intArrayOf(0, glow, 0, 0, glow, 0, 0), floatArrayOf(0f, .23f, .34f, .5f, .73f, .84f, 1f), Shader.TileMode.CLAMP)
            glowPaint.alpha = (motion.glowOpacity * a255).toInt()
            canvas.drawRect(rect, glowPaint)
        }
        // 文字
        textPaint.textSize = l.fontSize
        textPaint.color = fg
        val lineH = lh(l.fontSize)
        val fm = textPaint.fontMetrics
        val baseOff = (lineH - (fm.descent - fm.ascent)) / 2 - fm.ascent
        val tx = bx + css + l.padX
        val ty = by + css + l.padY
        val line = m.line
        if (m.kind == CapKind.LYRIC && l.active && line != null) {
            val gs = graphemes(line)
            val visibleCount = gs.count { it.start <= t }
            val lay = textLayout(m, l.fontSize)
            for (i in 0 until min(visibleCount, lay.row.size)) {
                val g = gs[i]
                if (g.text.isBlank()) continue
                val p = clamp01(((t - g.start) / fadeOf(g)).toFloat())
                textPaint.alpha = (easeOutCubic(p) * a255).toInt()
                canvas.drawText(g.text, tx + lay.x[i], ty + lay.row[i] * lineH + baseOff, textPaint)
            }
        } else {
            val lay = textLayout(m, l.fontSize)
            textPaint.alpha = a255
            // 同一行连续的字素合并成一段画，省调用
            var i = 0
            val sb = StringBuilder()
            while (i < lay.row.size) {
                val r = lay.row[i]
                val x0 = lay.x[i]
                sb.setLength(0)
                while (i < lay.row.size && lay.row[i] == r) { sb.append(lay.graphemes[i].text); i++ }
                canvas.drawText(sb.toString(), tx + x0, ty + r * lineH + baseOff, textPaint)
            }
        }
        canvas.restoreToCount(c)

        stroke.color = border
        stroke.alpha = android.graphics.Color.alpha(border) * a255 / 255
        canvas.drawPath(path, stroke)
    }

    private fun drawAvatar(canvas: Canvas, m: CapMsg, x: Float, y: Float, a255: Int) {
        val r = avatar / 2
        val cx = x + r
        val cy = y + r
        val shader = coverShader
        val cover: Bitmap? = env.song.cover
        val builtin = if (builtinAvatar) CappellaArt.avatars?.let { pickCappellaAvatar(it, m.avatarIndex, m.right, avatarSeed) } else null
        if (builtin != null) {
            // cover 裁切铺满圆形
            val sh = artShader.getOrPut(builtin) { BitmapShader(builtin, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val k = avatar / min(builtin.width, builtin.height)
            shaderMatrix.reset()
            shaderMatrix.setScale(k, k)
            shaderMatrix.postTranslate(x - (builtin.width * k - avatar) / 2, y - (builtin.height * k - avatar) / 2)
            sh.setLocalMatrix(shaderMatrix)
            avatarPaint.shader = sh
        } else if (coverAvatar && shader != null && cover != null) {
            // 封面切成 3×3，右边固定第 8 格，左边轮流用 0/3/6/1/4
            val idx = if (m.right) RIGHT_AVATAR else LEFT_AVATARS[((m.avatarIndex % LEFT_AVATARS.size) + LEFT_AVATARS.size) % LEFT_AVATARS.size]
            val col = idx % AVATAR_GRID
            val row = idx / AVATAR_GRID
            val cell = min(cover.width, cover.height) / AVATAR_GRID.toFloat()
            val s = avatar / cell
            shaderMatrix.reset()
            shaderMatrix.setScale(s, s)
            shaderMatrix.postTranslate(x - col * cell * s, y - row * cell * s)
            shader.setLocalMatrix(shaderMatrix)
            avatarPaint.shader = shader
        } else {
            val tone = if (m.right) 1f else (m.avatarIndex % 9) / 8f
            avatarPaint.shader = LinearGradient(x, y, x + avatar, y + avatar,
                mixColor(theme.primary, theme.secondary, tone * .5f), mixColor(theme.accent, theme.primary, tone * .4f), Shader.TileMode.CLAMP)
        }
        avatarPaint.alpha = a255
        canvas.drawCircle(cx, cy, r, avatarPaint)
        avatarPaint.shader = null
        stroke.color = withAlpha(android.graphics.Color.WHITE, .24f * a255 / 255f)
        canvas.drawCircle(cx, cy, r - css / 2, stroke)
    }

    private fun drawStamp(canvas: Canvas, m: CapMsg, right: Boolean, bubbleLeft: Float, bubbleRight: Float, baseline: Float, since: Double, a255: Int) {
        val line = m.line ?: return
        val p = easeOutCubic(tween(since, .18).toFloat())
        val secs = max(0, floor(line.end).toInt())
        val text = "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}"
        stampPaint.color = theme.secondary
        stampPaint.alpha = (.62f * p * a255).toInt()
        val w = stampPaint.measureText(text)
        val x = if (right) bubbleLeft - 8 * css - w else bubbleRight + 8 * css
        canvas.drawText(text, x, baseline - stampPaint.fontMetrics.descent + 4 * css * (1 - p), stampPaint)
    }

    override fun release() {
        artShader.clear()
        states.clear(); prefixCache.clear(); widthCache.clear(); graphemeCache.clear()
    }
}


// ---------------------------------------------------------------------------------------------
// 内置表情与头像（emoImages.ts / avatarImages.ts）

/** 后台读一次 assets/cappella 下的图，之后所有群唱共用；读出来之前是 null。 */
private object CappellaArt {
    @Volatile var emo: List<Bitmap>? = null
    @Volatile var avatars: List<Bitmap>? = null
    @Volatile private var started = false

    fun ensure() {
        if (started) return
        val am = FxSettings.assets ?: return
        started = true
        thread(isDaemon = true, name = "cappella-art") {
            emo = load(am, "cappella/emo")
            avatars = load(am, "cappella/avatar")
        }
    }

    private fun load(am: AssetManager, dir: String): List<Bitmap> =
        runCatching { am.list(dir)?.sorted().orEmpty() }.getOrDefault(emptyList()).mapNotNull { name ->
            runCatching { am.open("$dir/$name").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
}

/** FNV-1a（avatarImages.ts 的 hashString），按 UTF-16 码元。 */
private fun cappellaHash(input: String): Long {
    var h = 0x811c9dc5.toInt()
    for (c in input) {
        h = h xor c.code
        h *= 16777619
    }
    return h.toLong() and 0xffffffffL
}

/** pickStableBuiltinAvatarImage：右边按种子固定一张，左边从剩下的里按种子错开、再按发言人序号轮流。 */
private fun pickCappellaAvatar(avatars: List<Bitmap>, avatarIndex: Int, right: Boolean, seed: String): Bitmap? {
    if (avatars.isEmpty()) return null
    val rightIndex = (cappellaHash("$seed|right|${avatars.size}") % avatars.size).toInt()
    if (right) return avatars[rightIndex]
    val pool = avatars.filterIndexed { i, _ -> i != rightIndex }
    if (pool.isEmpty()) return avatars[rightIndex]
    val offset = (cappellaHash("$seed|left|${pool.size}") % pool.size).toInt()
    return pool[abs(avatarIndex + offset) % pool.size]
}
