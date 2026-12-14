// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 歌词动画样式的统一契约（对应 folia-major visualizer/definition.ts、runtime.ts）。
// 每个样式 = 一个 FxStyle 描述 + 用原生 Canvas 画的 FxRenderer；设置项写成 schema，设置页、快捷控件与持久化都按它通用生成。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF

// ---------------------------------------------------------------------------------------------
// 歌词

/** 一个词（或音节），时间都是秒。 */
internal class FxWord(val text: String, val start: Double, val end: Double)

/** 一行歌词。index 是它在整首歌里的序号。 */
internal class FxLine(
    val index: Int,
    val text: String,
    val start: Double,
    val end: Double,
    val words: List<FxWord>,
    val translation: String? = null,
    val romanization: String? = null,
    val isChorus: Boolean = false,
) {
    /** 歌词管线给每行的渲染提示（时长档位、转场方式、逐字揭示方式），见 FxShared.kt 的 buildFxHints。 */
    val hints: FxHints by lazy(LazyThreadSafetyMode.NONE) { buildFxHints(this) }

    /** 这一行最晚可以留在屏幕上的时刻（含退场动画；有时词比行更晚结束）。 */
    val renderEnd: Double get() = hints.renderEnd
}

/** 当前行：start <= t 的最后一行，且 t 不超过它的结束（含逐字结束）；不在任何行里返回 -1（对应 folia 的 currentLineIndex）。 */
internal fun fxLineIndexAt(lines: List<FxLine>, t: Double): Int {
    var lo = 0
    var hi = lines.size - 1
    var found = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].start <= t) { found = mid; lo = mid + 1 } else hi = mid - 1
    }
    if (found < 0) return -1
    val line = lines[found]
    val next = lines.getOrNull(found + 1)
    // 两句之间不到 3 秒的短空档：留在刚唱完那句，免得各样式先退出焦点、下一句又弹回来
    val end = when {
        next == null -> line.renderEnd
        next.start - line.end < 3.0 -> next.start
        else -> minOf(line.renderEnd, next.start).coerceAtLeast(line.end)
    }
    return if (t <= end) found else -1
}

/** 空档时刚唱完的一行（底部字幕在空档里停在它上面）。 */
internal fun fxRecentCompleted(lines: List<FxLine>, index: Int, t: Double): FxLine? {
    if (index != -1) return null
    for (i in lines.indices.reversed()) if (t > lines[i].end) return lines[i]
    return null
}

internal fun fxUpcoming(lines: List<FxLine>, index: Int, t: Double): FxLine? {
    if (index >= 0) return lines.getOrNull(index + 1)
    return lines.firstOrNull { it.start > t }
}

// ---------------------------------------------------------------------------------------------
// 主题

internal enum class FxFontStyle { SANS, SERIF, MONO }

/** 动画强度（folia theme.animationIntensity）。 */
internal enum class FxIntensity(val label: String, val factor: Float) {
    CALM("平静", .6f), NORMAL("标准", 1f), CHAOTIC("混乱", 1.4f);
}

/**
 * 样式拿到的主题（folia 的 Theme）。颜色都是 ARGB。
 * background 是主题底色；primary 是歌词主色；accent 是强调色（唱到的字）；secondary 是次要文字色。
 */
internal class FxTheme(
    val name: String,
    val background: Int,
    val primary: Int,
    val accent: Int,
    val secondary: Int,
    val fontStyle: FxFontStyle = FxFontStyle.SANS,
    val fontWeight: Int = 700,
    val intensity: FxIntensity = FxIntensity.NORMAL,
    /** 关键词着色（folia theme.wordColors）：词 → 颜色。 */
    val wordColors: Map<String, Int> = emptyMap(),
    /** 白天（浅底）还是夜间（深底）。 */
    val isDaylight: Boolean = false,
)

// ---------------------------------------------------------------------------------------------
// 运行时输入

/** 音频能量（每帧更新）：0..1。 */
internal class FxAudio {
    var power = 0f
    var bass = 0f
    var lowMid = 0f
    var mid = 0f
    var vocal = 0f
    var treble = 0f
    /** 节拍冲击（0..1，打拍时跳起、随后衰减）。 */
    var beat = 0f
}

internal class FxSong(
    val title: String?,
    val artist: String?,
    val album: String?,
    /** 种子：同一首歌每次画面一样。 */
    val seed: String,
    /** 歌曲时长（秒，未知为 0）。 */
    val duration: Double,
    val cover: Bitmap? = null,
    /** 封面取色（ARGB，主色在前）。 */
    val coverColors: List<Int> = emptyList(),
)

/** 底部字幕的内容（folia SubtitleContentMode）。 */
internal enum class FxSubtitleMode { TRANSLATION, ROMANIZATION, BOTH, NONE }

/**
 * 一个样式实例在整个生命周期里不变的输入：画布大小、歌词、主题、设置。任何一项变了宿主就重建渲染器。
 * safe 是安全区（像素，相对画布左上角）：歌词别画到状态栏、导航栏、横屏侧栏下面。
 */
internal class FxEnv(
    val width: Int,
    val height: Int,
    /** 1dp 对应的像素。 */
    val density: Float,
    val safe: RectF,
    val lines: List<FxLine>,
    val song: FxSong,
    val theme: FxTheme,
    val tuning: FxTuning,
    /** 歌词字号倍率（用户设置，1 = 样式原来的大小）。 */
    val fontScale: Float = 1f,
    val subtitleMode: FxSubtitleMode = FxSubtitleMode.TRANSLATION,
    val reduceMotion: Boolean = false,
    /** 控制面板里的小图：别做昂贵的事，也别响应点击。 */
    val preview: Boolean = false,
) {
    val unit: Float get() = minOf(width, height).toFloat()
    fun dp(v: Float) = v * density

    /** 底部播放控件占的高度（像素，宿主每帧更新）：自己排底部元素的样式要让开它。 */
    var chromeBottom: Float = 0f
}

/** 每帧的输入。renderer 可以就地读，不要留引用。 */
internal class FxFrame {
    /** 歌词时间（秒，已加偏移）。 */
    var time = 0.0
    /** 当前行（fxLineIndexAt），-1 表示在空档。 */
    var lineIndex = -1
    /** 墙钟秒（暂停时也在走，给闲置动画用）。 */
    var wallTime = 0.0
    var paused = false
    val audio = FxAudio()
}

/** 样式的渲染器：每帧在画布上画一遍。画布已经裁到 (0,0,width,height)。 */
internal interface FxRenderer {
    fun draw(canvas: Canvas, frame: FxFrame)

    /** 点在 (x, y) 上的那一行（点歌词跳转）；不支持返回 null。 */
    fun lineAt(x: Float, y: Float, frame: FxFrame): Int? = null

    /** 需要在暂停时也继续动（墙钟驱动的闲置动画）。 */
    val animatesWhenPaused: Boolean get() = false

    /** 接管拖动（町景转镜头）：true 时宿主把单指拖动、双指缩放平移交给 [onDrag]，不再当成点按。 */
    val takesDrag: Boolean get() = false

    /** 一次手势里的一小步（像素）：单指时 dx, dy；双指时 zoom（这一步的缩放倍数）和 panX, panY（两指中心的移动）。 */
    fun onDrag(dx: Float, dy: Float, zoom: Float, panX: Float, panY: Float) {}

    /** 手指全抬起。 */
    fun onDragEnd() {}

    fun release() {}
}

// ---------------------------------------------------------------------------------------------
// 设置 schema

internal sealed class FxSetting(val key: String, val label: String, val hint: String?) {
    class Toggle(key: String, label: String, val default: Boolean, hint: String? = null) : FxSetting(key, label, hint)

    /** 在几项里选一项。options：值 → 显示名。 */
    class Choice(key: String, label: String, val default: String, val options: List<Pair<String, String>>, hint: String? = null) :
        FxSetting(key, label, hint) {
        fun labelOf(value: String) = options.firstOrNull { it.first == value }?.second ?: value
    }

    class Slider(
        key: String,
        label: String,
        val default: Float,
        val min: Float,
        val max: Float,
        val step: Float = 0f,
        val format: (Float) -> String = { v -> if (step >= 1f) v.toInt().toString() else "%.2f".format(v) },
        hint: String? = null,
    ) : FxSetting(key, label, hint)
}

internal class FxSettingGroup(val title: String, val items: List<FxSetting>)

/** 一个样式（或背景）当前的设置值；没存过的取 schema 默认值。 */
internal class FxTuning(private val values: Map<String, Any?>, private val schema: List<FxSettingGroup>) {
    private val defaults: Map<String, FxSetting> = schema.flatMap { it.items }.associateBy { it.key }

    // 按内容比较：界面每次重组都会新建一个 FxTuning，若按引用比较，宿主会把整套渲染器扔掉重建，
    // 着色器样式重建后头一帧是空的，表现就是一闪黑屏
    override fun equals(other: Any?): Boolean = other is FxTuning && other.schema === schema && other.values == values
    override fun hashCode(): Int = values.hashCode() * 31 + System.identityHashCode(schema)

    fun bool(key: String): Boolean = values[key] as? Boolean ?: (defaults[key] as? FxSetting.Toggle)?.default ?: false

    fun float(key: String): Float {
        val v = values[key]
        return when (v) {
            is Number -> v.toFloat()
            else -> (defaults[key] as? FxSetting.Slider)?.default ?: 0f
        }
    }

    fun int(key: String): Int = float(key).toInt()

    fun string(key: String): String = values[key] as? String ?: (defaults[key] as? FxSetting.Choice)?.default ?: ""

    fun raw(key: String): Any? = values[key] ?: when (val d = defaults[key]) {
        is FxSetting.Toggle -> d.default
        is FxSetting.Choice -> d.default
        is FxSetting.Slider -> d.default
        null -> null
    }

    companion object {
        val EMPTY = FxTuning(emptyMap(), emptyList())
    }
}

// ---------------------------------------------------------------------------------------------
// 样式与背景描述

/** 样式要的背景（folia entry.background）。 */
internal enum class FxBackdrop {
    /** 画在用户选的背景上。 */
    SHARED,
    /** 样式自己画满整个画面，不要背景。 */
    NONE,
}

/** 行里那颗小图标：在 24×24 的格子里用描边画（对应 folia modeGlyphs）。 */
internal fun interface FxGlyph {
    fun draw(canvas: Canvas, paint: android.graphics.Paint)
}

internal class FxStyle(
    /** 存盘用的 id（folia 的 mode）：发布后不要改。 */
    val id: String,
    val label: String,
    val description: String,
    val order: Int,
    val previewSeed: String,
    /** 小图从示例歌词的第几秒开始画。 */
    val previewStartOffset: Double = 0.0,
    val glyph: FxGlyph? = null,
    val settings: List<FxSettingGroup> = emptyList(),
    /** 控制面板「歌词样式」行下面那一排快捷控件：settings 里的 key（Toggle 画成开关，Choice 画成轮换胶囊）。 */
    val quickControls: List<String> = emptyList(),
    val backdrop: FxBackdrop = FxBackdrop.SHARED,
    /** 样式自己排翻译（不用共用的底部字幕）。 */
    val ownsSubtitle: Boolean = false,
    val seeksOnLineTap: Boolean = false,
    /** 背景要不要画由设置决定时（比如雾笺的「窗外：背景」）：按当前设置给出 [backdrop]。 */
    val backdropFor: ((FxTuning) -> FxBackdrop)? = null,
    val create: (FxEnv) -> FxRenderer,
) {
    fun backdropOf(tuning: FxTuning): FxBackdrop = backdropFor?.invoke(tuning) ?: backdrop
}

internal class FxBackgroundStyle(
    val id: String,
    val label: String,
    val order: Int,
    val glyph: FxGlyph? = null,
    val settings: List<FxSettingGroup> = emptyList(),
    val quickControls: List<String> = emptyList(),
    /** null：不画（沿用播放器自己的背景）。 */
    val create: ((FxEnv) -> FxRenderer)?,
)
