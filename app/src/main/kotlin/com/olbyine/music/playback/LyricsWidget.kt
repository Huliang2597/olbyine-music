package com.olbyine.music.playback

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.olbyine.music.R
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.ui.toLyricSong
import io.github.zennmn.lyrickt.LyricInkTheme
import io.github.zennmn.lyrickt.LyricSong
import io.github.zennmn.lyrickt.LyricTypography
import io.github.zennmn.lyrickt.NativeLyricsView
import io.github.zennmn.lyrickt.TtmlLyricsParser
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/** 小组件的版式，对应 res/layout 里的一个布局。 */
internal enum class WidgetLayout(val res: Int) {
    STANDARD(R.layout.widget_lyrics),
    SERIF(R.layout.widget_lyrics_serif),
    SHADOW(R.layout.widget_lyrics_shadow),
    SIDE(R.layout.widget_lyrics_side),
    MINIMAL(R.layout.widget_lyrics_minimal);

    /** 歌词区尺寸（dp），和布局 XML 里的边距一一对应；算偏了也只会等比缩放，不会裁切。 */
    fun lyricArea(widthDp: Float, heightDp: Float): Pair<Float, Float> {
        val (w, h) = when (this) {
            SIDE -> (widthDp - 12f - 112f - 14f - 12f) to (heightDp - 24f - 32f - 4f - 36f)
            MINIMAL -> (widthDp - 16f - 8f - 8f) to (heightDp - 12f - 6f - 40f)
            else -> (widthDp - 14f - 8f - 6f) to (heightDp - 12f - 8f - 44f - 6f)
        }
        return w.coerceAtLeast(96f) to h.coerceAtLeast(40f)
    }
}

internal enum class WidgetBackdrop(val usesArt: Boolean = false) {
    GRADIENT, COVER_BLUR(true), COVER_TINT(true), AURORA, NEON, GLASS, PAPER,
}

internal enum class WidgetCover { ROUNDED, SQUARE, CIRCLE, VINYL }

/**
 * 一套小组件样式。歌词本身始终由 LyricKt 渲染（逐字扫光、翻译、上下句、间奏圆点都和应用内一致），
 * 样式只决定背景、封面形状、文字颜色，以及在 LyricKt 的白色墨迹上再叠的着色/渐变/辉光/投影。
 */
internal data class WidgetStyle(
    val name: String,
    val description: String,
    val layout: WidgetLayout,
    val backdrop: WidgetBackdrop,
    val colors: List<Int> = emptyList(),
    val ink: Int = Color.WHITE,
    val subInk: Int = 0xB3FFFFFF.toInt(),
    /** null 保持 LyricKt 原本的白色；一个颜色是纯色着色；多个颜色是从左到右的渐变。 */
    val lyricFill: List<Int>? = null,
    val glow: Int = 0,
    val shadow: Boolean = false,
    val serif: Boolean = false,
    val cover: WidgetCover = WidgetCover.ROUNDED,
    val stroke: Int = 0x22FFFFFF,
    /** 动态背景：不为 NONE 时背景每帧重画。 */
    val motion: WidgetMotion = WidgetMotion.NONE,
    val lyricEffect: LyricEffect = LyricEffect.NONE,
    /** 封面（黑胶）跟着播放进度旋转。 */
    val spinCover: Boolean = false,
) {
    val animated: Boolean get() = motion != WidgetMotion.NONE || spinCover
}

private fun argb(vararg values: Long): List<Int> = values.map(Long::toInt)

internal val WIDGET_STYLES: List<WidgetStyle> = listOf(
    WidgetStyle("经典深色", "深色磨砂卡片，和悬浮窗歌词一个味道", WidgetLayout.STANDARD, WidgetBackdrop.GRADIENT,
        argb(0xFF24212D, 0xFF0E0D12)),
    WidgetStyle("封面模糊", "当前封面做成毛玻璃背景，每首歌都不一样", WidgetLayout.STANDARD, WidgetBackdrop.COVER_BLUR,
        stroke = 0x1AFFFFFF),
    WidgetStyle("封面取色", "从封面提取主色铺成柔和渐变", WidgetLayout.STANDARD, WidgetBackdrop.COVER_TINT,
        stroke = 0x1AFFFFFF),
    WidgetStyle("浅色卡片", "白底深字，适合浅色壁纸", WidgetLayout.STANDARD, WidgetBackdrop.GRADIENT,
        argb(0xFFFFFFFF, 0xFFF0F1F5), ink = 0xFF16171B.toInt(), subInk = 0x9916171B.toInt(),
        lyricFill = argb(0xFF16171B), stroke = 0x14000000),
    WidgetStyle("霓虹", "暗夜里的粉紫青渐变字，带辉光", WidgetLayout.MINIMAL, WidgetBackdrop.NEON,
        argb(0xFF0A0712, 0xFFFF4FD8, 0xFF3DE7FF), lyricFill = argb(0xFFFF7AE0, 0xFFA48BFF, 0xFF5CEBFF),
        glow = 0x99FF4FD8.toInt(), cover = WidgetCover.CIRCLE, stroke = 0),
    WidgetStyle("极光", "深蓝夜空里铺开的极光色", WidgetLayout.STANDARD, WidgetBackdrop.AURORA,
        argb(0xFF0B1230, 0xFF5B5CFF, 0xFF00C9A7, 0xFFFF6FB1), stroke = 0x1FFFFFFF),
    WidgetStyle("通透", "半透明玻璃，让壁纸透出来", WidgetLayout.SHADOW, WidgetBackdrop.GLASS,
        shadow = true, stroke = 0x38FFFFFF),
    WidgetStyle("黑胶", "复古唱片和暖色歌词", WidgetLayout.SIDE, WidgetBackdrop.GRADIENT,
        argb(0xFF30271F, 0xFF120F0D), ink = 0xFFF6E7D2.toInt(), subInk = 0x99F6E7D2.toInt(),
        lyricFill = argb(0xFFF8E3C4), glow = 0x40F3B878, cover = WidgetCover.VINYL, stroke = 0x1FF6E7D2),
    WidgetStyle("杂志", "米色纸张配衬线字体", WidgetLayout.SERIF, WidgetBackdrop.PAPER,
        argb(0xFFF6F0E4, 0xFFECE2CF), ink = 0xFF1F1B16.toInt(), subInk = 0x8C1F1B16.toInt(),
        lyricFill = argb(0xFF1F1B16), serif = true, cover = WidgetCover.SQUARE, stroke = 0x141F1B16),
    WidgetStyle("极简", "只留歌词和一条小控制栏，字更大", WidgetLayout.MINIMAL, WidgetBackdrop.GRADIENT,
        argb(0xF2141418, 0xF20B0B0E), cover = WidgetCover.CIRCLE, stroke = 0x1AFFFFFF),
    WidgetStyle("日落", "橙粉到紫的暖色渐变", WidgetLayout.STANDARD, WidgetBackdrop.GRADIENT,
        argb(0xFFFF8A5B, 0xFFE0487A, 0xFF5B2A86), stroke = 0),
    // —— 以下是动态样式：背景随时间和音乐变化 ——
    WidgetStyle("流体封面", "动态 · Apple Music 式，封面颜色在背景里缓慢流动、随音乐涨落", WidgetLayout.STANDARD, WidgetBackdrop.COVER_TINT,
        shadow = true, stroke = 0x1AFFFFFF, motion = WidgetMotion.FLUID),
    WidgetStyle("弥散光", "动态 · iOS 式弥散渐变，粉蓝绿杏色互相晕染", WidgetLayout.STANDARD, WidgetBackdrop.GRADIENT,
        argb(0xFFF7F3FA, 0xFFFFB3D1, 0xFF9EC5FF, 0xFFA8F0D8, 0xFFFFD3A5), ink = 0xFF1D1A24.toInt(), subInk = 0x991D1A24.toInt(),
        lyricFill = argb(0xFF1D1A24), stroke = 0x14000000, motion = WidgetMotion.MESH),
    WidgetStyle("幻彩流光", "动态 · 多色渐变缓慢旋转，像镭射卡片", WidgetLayout.STANDARD, WidgetBackdrop.GRADIENT,
        argb(0xFF7F5AF0, 0xFF2CB67D, 0xFF00B4D8, 0xFFFF6FB1), shadow = true, stroke = 0, motion = WidgetMotion.GRADIENT_FLOW),
    WidgetStyle("极光流动", "动态 · 星空下飘动的极光帷幕", WidgetLayout.STANDARD, WidgetBackdrop.AURORA,
        argb(0xFF34E89E, 0xFF5B5CFF, 0xFFB16CEA), lyricFill = argb(0xFFE9FFF6, 0xFFD9D4FF), glow = 0x5534E89E,
        stroke = 0x1FFFFFFF, motion = WidgetMotion.AURORA_FLOW),
    WidgetStyle("星空", "动态 · 星星闪烁，偶尔划过一颗流星", WidgetLayout.STANDARD, WidgetBackdrop.AURORA,
        argb(0xFF070B1F, 0xFF6A4CFF), lyricFill = argb(0xFFFFFFFF, 0xFFC9B8FF), glow = 0x55A48BFF,
        cover = WidgetCover.CIRCLE, stroke = 0x1FFFFFFF, motion = WidgetMotion.STARFIELD),
    WidgetStyle("律动频谱", "动态 · 底部频谱柱跟着音乐实时跳动，颜色取自封面", WidgetLayout.STANDARD, WidgetBackdrop.COVER_TINT,
        shadow = true, stroke = 0x1AFFFFFF, motion = WidgetMotion.SPECTRUM),
    WidgetStyle("心跳脉冲", "动态 · 封面后面随鼓点扩散的光环", WidgetLayout.STANDARD, WidgetBackdrop.COVER_TINT,
        shadow = true, cover = WidgetCover.CIRCLE, stroke = 0x1AFFFFFF, motion = WidgetMotion.PULSE),
    WidgetStyle("合成波", "动态 · 80 年代霓虹，网格地平线和流转的霓虹边框", WidgetLayout.MINIMAL, WidgetBackdrop.NEON,
        argb(0xFFFF2BD6, 0xFF27E1FF, 0xFF8A5CFF), lyricFill = argb(0xFFFF7AE0, 0xFFB79BFF, 0xFF5CEBFF),
        glow = 0x99FF2BD6.toInt(), cover = WidgetCover.CIRCLE, stroke = 0, motion = WidgetMotion.NEON_ORBIT),
    WidgetStyle("落樱", "动态 · 浅粉纸面上飘落的樱花瓣，衬线字", WidgetLayout.SERIF, WidgetBackdrop.PAPER,
        argb(0xFFFFF5F7, 0xFFFADDE6), ink = 0xFF5A2A3A.toInt(), subInk = 0x995A2A3A.toInt(), lyricFill = argb(0xFF6B2D45),
        serif = true, stroke = 0x145A2A3A, motion = WidgetMotion.SAKURA),
    WidgetStyle("水波", "动态 · 层层海浪起伏，音乐越响浪越高", WidgetLayout.STANDARD, WidgetBackdrop.GRADIENT,
        argb(0xFF2EC4F1, 0xFF3A7BD5, 0xFF7CF2D6, 0xFF1E4F91), shadow = true, stroke = 0x1AFFFFFF, motion = WidgetMotion.RIPPLE),
    WidgetStyle("复古终端", "动态 · 绿色荧光屏，扫描线和缓慢滚动的亮带", WidgetLayout.MINIMAL, WidgetBackdrop.GRADIENT,
        argb(0xFF020A05, 0xFF0E3A1C), ink = 0xFF7CFFA4.toInt(), subInk = 0x997CFFA4.toInt(), lyricFill = argb(0xFF6CFF9A),
        glow = 0x8833FF77.toInt(), cover = WidgetCover.SQUARE, stroke = 0x2233FF77, motion = WidgetMotion.CRT,
        lyricEffect = LyricEffect.SCANLINES),
    WidgetStyle("点阵", "动态 · Nothing 式 LED 点阵歌词，红点呼吸", WidgetLayout.MINIMAL, WidgetBackdrop.GRADIENT,
        argb(0xFF0B0B0C, 0xFF0B0B0C), subInk = 0x99FFFFFF.toInt(), cover = WidgetCover.CIRCLE, stroke = 0x1FFFFFFF,
        motion = WidgetMotion.DOT_MATRIX, lyricEffect = LyricEffect.DOT_MATRIX),
    WidgetStyle("旋转黑胶", "动态 · 唱片随播放转动，暖色微光随音乐明暗", WidgetLayout.SIDE, WidgetBackdrop.GRADIENT,
        argb(0xFF30271F, 0xFF120F0D), ink = 0xFFF6E7D2.toInt(), subInk = 0x99F6E7D2.toInt(),
        lyricFill = argb(0xFFF8E3C4), glow = 0x40F3B878, cover = WidgetCover.VINYL, stroke = 0x1FF6E7D2,
        motion = WidgetMotion.VINYL_SPIN, spinCover = true),
)

internal fun widgetStyle(index: Int): WidgetStyle = WIDGET_STYLES[index.coerceIn(0, WIDGET_STYLES.lastIndex)]

/** 小组件种类：每种对应一个 AppWidgetProvider 和一个布局。 */
internal enum class WidgetKind { LYRICS, NOW_PLAYING, QUEUE, PLAYLISTS }

internal val WidgetKind.provider: Class<*>
    get() = when (this) {
        WidgetKind.LYRICS -> LyricsWidgetProvider::class.java
        WidgetKind.NOW_PLAYING -> NowPlayingWidgetProvider::class.java
        WidgetKind.QUEUE -> QueueWidgetProvider::class.java
        WidgetKind.PLAYLISTS -> PlaylistsWidgetProvider::class.java
    }

internal data class WidgetQueueEntry(val index: Int, val title: String, val artist: String, val artwork: Uri?)

internal data class WidgetPlaylistEntry(val id: String, val name: String, val count: Int, val artworks: List<Uri>)

/** 主线程采样的一份播放状态，渲染线程据此画所有小组件；播放中的位置按采样时间外推。 */
internal data class WidgetSnapshot(
    val ids: Map<WidgetKind, IntArray>,
    val style: Int,
    val fps: Float,
    val title: String,
    val artist: String,
    val artwork: Uri?,
    val track: String?,
    val playing: Boolean,
    val positionMs: Long,
    val sampledAt: Long,
    val durationMs: Long,
    val translation: Boolean,
    val lyricLine: String?,
    val queue: List<WidgetQueueEntry>,
    val playlists: List<WidgetPlaylistEntry>,
)

/**
 * 桌面小组件的渲染器。系统小组件只能放 RemoteViews，装不下 LyricKt 的 RecyclerView，
 * 所以在独立线程里维护一个不挂窗口的 [NativeLyricsView]，按歌词区的真实尺寸排版，每帧画成位图交给 ImageView。
 * 渲染线程自己按设定帧率循环出帧（息屏、暂停、Olbyine 在前台时停下），LyricKt 的换行滚动、逐字扫光都按真实时间推进。
 * 背景、封面、歌单封面墙也都画成位图，样式不受 RemoteViews 限制。
 */
internal class LyricsWidgetRenderer(context: Context) {
    private val app = context.applicationContext
    private val power = app.getSystemService(PowerManager::class.java)
    private val thread = HandlerThread("lyrics-widget", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val latest = AtomicReference<WidgetSnapshot?>()
    private val fullPending = AtomicBoolean(false)
    private val posted = AtomicBoolean(false)

    // 以下只在渲染线程里访问
    private var docTrack: String? = null
    private var document = LyricsDocument.Empty
    private var prepared: NativeLyricsView.PreparedSong? = null
    private var documentKey: Any? = null
    private var songFitKey: String? = null
    private var songSp = 0f
    private var resync = false
    private var lyricView: NativeLyricsView? = null
    private var lyricViewKey: String? = null
    private var installedOn: NativeLyricsView? = null
    private var installedSong: NativeLyricsView.PreparedSong? = null
    private var inkBitmap: Bitmap? = null
    private var outBitmap: Bitmap? = null
    private var progressBitmap: Bitmap? = null
    private var progressShownAt = 0L
    private val art = object : LinkedHashMap<String, Bitmap>(48, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 64
    }
    private val missingArt = HashSet<String>()
    private val backdrops = HashMap<WidgetKind, Pair<String, Bitmap>>()
    private val shownLayouts = HashMap<WidgetKind, Int>()
    private val motionFrames = HashMap<WidgetKind, Bitmap>()
    private val motionStates = HashMap<WidgetKind, MotionState>()
    private var paletteKey: String? = null
    private var palette = IntArray(4)
    private var dotBitmap: Bitmap? = null
    private var vinylBase: Pair<String, Bitmap>? = null
    private var vinylFrame: Bitmap? = null

    /** 测试钩子：截获要推给桌面的 RemoteViews、指定小组件尺寸（dp）。 */
    internal var testSink: ((WidgetKind, RemoteViews) -> Unit)? = null
    internal var testSize: Pair<Float, Float>? = null

    fun setDocument(document: LyricsDocument, wordByWord: Boolean) {
        handler.post {
            val key = Triple(document, document.rawTtml, wordByWord)
            if (key == documentKey) return@post
            documentKey = key
            this.document = document
            docTrack = document.trackId
            songFitKey = null
            prepared = if (document.lines.isEmpty()) null else runCatching {
                NativeLyricsView.prepareSong(buildSong(document, wordByWord))
            }.getOrNull()
        }
    }

    /** 提交新的播放状态；[full] 表示要连背景、封面、文字一起重画（换歌、换行、暂停、样式变化）。 */
    fun submit(snapshot: WidgetSnapshot, full: Boolean) {
        latest.set(snapshot)
        if (full) fullPending.set(true)
        wake(0L)
    }

    /** 下次全量刷新时重新画背景和封面（小组件尺寸变化、重新添加等）。 */
    fun invalidate() {
        handler.post {
            backdrops.clear()
            shownLayouts.clear()
            fullPending.set(true)
        }
    }

    fun release() {
        thread.quitSafely()
    }

    private fun wake(delayMs: Long) {
        if (posted.compareAndSet(false, true)) handler.postDelayed(drain, delayMs)
    }

    private val drain = Runnable {
        posted.set(false)
        val snapshot = latest.get() ?: return@Runnable
        val full = fullPending.getAndSet(false)
        val started = SystemClock.uptimeMillis()
        runCatching { draw(snapshot, full) }.onFailure { Log.w(TAG, "widget render failed", it) }
        if (snapshot.playing && power?.isInteractive != false && !FloatingLyrics.appInFront) {
            val lyrics = snapshot.ids[WidgetKind.LYRICS]?.isNotEmpty() == true
            val nowPlaying = snapshot.ids[WidgetKind.NOW_PLAYING]?.isNotEmpty() == true
            if (lyrics || nowPlaying) {
                val smooth = lyrics || widgetStyle(snapshot.style).animated
                val interval = if (smooth) (1000f / snapshot.fps.coerceIn(1f, 240f)).toLong() else 1000L
                wake((interval - (SystemClock.uptimeMillis() - started)).coerceAtLeast(4L))
            }
        }
    }

    private fun draw(s: WidgetSnapshot, fullRequested: Boolean) {
        val manager = AppWidgetManager.getInstance(app)
        val style = widgetStyle(s.style)
        val position = (s.positionMs + if (s.playing) SystemClock.uptimeMillis() - s.sampledAt else 0L).coerceAtLeast(0L)
        for ((kind, ids) in s.ids) {
            if (ids.isEmpty()) continue
            val layout = layoutFor(kind, style)
            val full = fullRequested || shownLayouts[kind] != layout
            val (w, h) = widgetSize(manager, ids)
            when (kind) {
                WidgetKind.LYRICS -> drawLyricsWidget(manager, ids, s, style, layout, w, h, position, full)
                WidgetKind.NOW_PLAYING -> drawNowPlaying(manager, ids, s, style, layout, w, h, position, full)
                WidgetKind.QUEUE -> if (full) drawQueue(manager, ids, s, style, layout, w, h)
                WidgetKind.PLAYLISTS -> if (full) drawPlaylists(manager, ids, s, style, layout, w, h)
            }
            if (full) shownLayouts[kind] = layout
        }
    }

    private fun layoutFor(kind: WidgetKind, style: WidgetStyle): Int = when (kind) {
        WidgetKind.LYRICS -> style.layout.res
        WidgetKind.NOW_PLAYING -> R.layout.widget_now_playing
        WidgetKind.QUEUE -> R.layout.widget_queue
        WidgetKind.PLAYLISTS -> R.layout.widget_playlists
    }

    private fun drawLyricsWidget(manager: AppWidgetManager, ids: IntArray, s: WidgetSnapshot, style: WidgetStyle,
        layout: Int, w: Float, h: Float, position: Long, full: Boolean) {
        val (areaW, areaH) = style.layout.lyricArea(w, h)
        val views = RemoteViews(app.packageName, layout)
        views.setImageViewBitmap(R.id.widget_lyric, renderLyrics(style, areaW, areaH, position, s))
        val density = app.resources.displayMetrics.density
        val coverPx = ((if (style.layout == WidgetLayout.SIDE) 112f else 52f) * density).roundToInt().coerceIn(96, 360)
        if (!full) {
            bindMotion(views, WidgetKind.LYRICS, s, style, w, h, position, coverPx)
            push(manager, WidgetKind.LYRICS, ids, views, true)
            return
        }
        bindChrome(views, WidgetKind.LYRICS, s, style, w, h, coverPx, style.cover)
        bindMotion(views, WidgetKind.LYRICS, s, style, w, h, position, coverPx)
        push(manager, WidgetKind.LYRICS, ids, views, false)
    }

    private fun drawNowPlaying(manager: AppWidgetManager, ids: IntArray, s: WidgetSnapshot, style: WidgetStyle,
        layout: Int, w: Float, h: Float, position: Long, full: Boolean) {
        val now = SystemClock.uptimeMillis()
        val progressDue = full || now - progressShownAt >= 900L
        if (!progressDue && style.motion == WidgetMotion.NONE) return
        val views = RemoteViews(app.packageName, layout)
        if (progressDue) {
            progressShownAt = now
            views.setImageViewBitmap(R.id.widget_progress, progressBar(style, (w - 10f - 52f - 12f - 112f - 6f).coerceAtLeast(60f), position, s.durationMs))
        }
        if (!full) {
            bindMotion(views, WidgetKind.NOW_PLAYING, s, style, w, h, position, 0)
            push(manager, WidgetKind.NOW_PLAYING, ids, views, true)
            return
        }
        val coverPx = (52f * app.resources.displayMetrics.density).roundToInt().coerceIn(96, 200)
        bindChrome(views, WidgetKind.NOW_PLAYING, s, style, w, h, coverPx, if (style.cover == WidgetCover.VINYL) WidgetCover.ROUNDED else style.cover)
        s.lyricLine?.takeIf(String::isNotBlank)?.let { views.setTextViewText(R.id.widget_artist, it) }
        bindMotion(views, WidgetKind.NOW_PLAYING, s, style, w, h, position, 0)
        push(manager, WidgetKind.NOW_PLAYING, ids, views, false)
    }

    private fun drawQueue(manager: AppWidgetManager, ids: IntArray, s: WidgetSnapshot, style: WidgetStyle,
        layout: Int, w: Float, h: Float) {
        val views = RemoteViews(app.packageName, layout)
        val coverPx = (44f * app.resources.displayMetrics.density).roundToInt().coerceIn(96, 200)
        bindChrome(views, WidgetKind.QUEUE, s, style, w, h, coverPx, if (style.cover == WidgetCover.VINYL) WidgetCover.ROUNDED else style.cover)
        val slots = ((h - 12f - 44f - 26f - 8f) / 36f).toInt().coerceIn(0, QUEUE_SLOTS)
        val shown = s.queue.take(slots)
        val thumbPx = (30f * app.resources.displayMetrics.density).roundToInt().coerceIn(48, 120)
        views.setTextColor(R.id.widget_queue_label, ColorUtils.setAlphaComponent(style.subInk, 150))
        views.setViewVisibility(R.id.widget_queue_label, if (slots > 0) View.VISIBLE else View.GONE)
        for (i in 0 until QUEUE_SLOTS) {
            val entry = shown.getOrNull(i)
            views.setViewVisibility(QUEUE_ROWS[i], if (entry != null) View.VISIBLE else View.GONE)
            if (entry == null) continue
            views.setTextViewText(QUEUE_TITLES[i], entry.title)
            views.setTextViewText(QUEUE_ARTISTS[i], entry.artist)
            views.setTextColor(QUEUE_TITLES[i], style.ink)
            views.setTextColor(QUEUE_ARTISTS[i], style.subInk)
            views.setImageViewBitmap(QUEUE_COVERS[i], cover(entry.artwork, WidgetCover.ROUNDED, thumbPx))
            views.setOnClickPendingIntent(QUEUE_ROWS[i], WidgetActionReceiver.playIndexIntent(app, i, entry.index))
        }
        views.setTextColor(R.id.widget_queue_empty, style.subInk)
        views.setViewVisibility(R.id.widget_queue_empty, if (slots > 0 && shown.isEmpty()) View.VISIBLE else View.GONE)
        push(manager, WidgetKind.QUEUE, ids, views, false)
    }

    private fun drawPlaylists(manager: AppWidgetManager, ids: IntArray, s: WidgetSnapshot, style: WidgetStyle,
        layout: Int, w: Float, h: Float) {
        val views = RemoteViews(app.packageName, layout)
        bindChrome(views, WidgetKind.PLAYLISTS, s, style, w, h, coverPx = 0, shape = style.cover)
        views.setTextViewText(R.id.widget_title, "我的歌单")
        views.setTextViewText(R.id.widget_artist, if (s.playlists.isEmpty()) "" else "${s.playlists.size} 个")
        val rows = if (h >= 228f) 2 else 1
        views.setViewVisibility(R.id.pl_row_1, if (rows == 2) View.VISIBLE else View.GONE)
        val tilePx = (64f * app.resources.displayMetrics.density).roundToInt().coerceIn(96, 220)
        for (i in 0 until PLAYLIST_SLOTS) {
            val entry = if (i < rows * 4) s.playlists.getOrNull(i) else null
            views.setViewVisibility(PLAYLIST_TILES[i], if (entry != null) View.VISIBLE else View.INVISIBLE)
            if (entry == null) continue
            views.setTextViewText(PLAYLIST_NAMES[i], entry.name)
            views.setTextColor(PLAYLIST_NAMES[i], style.ink)
            views.setImageViewBitmap(PLAYLIST_COVERS[i], playlistCover(entry, style, tilePx))
            views.setOnClickPendingIntent(PLAYLIST_TILES[i], WidgetActionReceiver.playPlaylistIntent(app, i, entry.id))
        }
        views.setViewVisibility(R.id.pl_row_0, if (s.playlists.isEmpty()) View.GONE else View.VISIBLE)
        views.setTextColor(R.id.widget_playlists_empty, style.subInk)
        views.setViewVisibility(R.id.widget_playlists_empty, if (s.playlists.isEmpty()) View.VISIBLE else View.GONE)
        push(manager, WidgetKind.PLAYLISTS, ids, views, false)
    }

    private fun push(manager: AppWidgetManager, kind: WidgetKind, ids: IntArray, views: RemoteViews, partial: Boolean) {
        testSink?.let { it(kind, views); return }
        try {
            if (partial) manager.partiallyUpdateAppWidget(ids, views) else manager.updateAppWidget(ids, views)
        } catch (error: IllegalArgumentException) {
            // 安卓 17 起图片总量超过系统上限会直接抛错；跳过这一次，不能让播放跟着停
            com.olbyine.music.diagnostics.VerboseLog.w("LyricsWidget", "小组件没更新：${error.message}")
        }
    }

    /** 各小组件共用的部分：背景、封面、歌名歌手、按钮着色与点击。 */
    private fun bindChrome(views: RemoteViews, kind: WidgetKind, s: WidgetSnapshot, style: WidgetStyle,
        w: Float, h: Float, coverPx: Int, shape: WidgetCover) {
        val main = artBitmap(s.artwork, ART_PX)
        val density = app.resources.displayMetrics.density
        val key = "${style.name}|${w.roundToInt()}x${h.roundToInt()}|${if (style.backdrop.usesArt) s.artwork else ""}"
        val animatedKind = kind == WidgetKind.LYRICS || kind == WidgetKind.NOW_PLAYING
        val backdrop = if (style.motion != WidgetMotion.NONE && animatedKind) null
        else if (style.motion != WidgetMotion.NONE) {
            // 队列、歌单不逐帧刷新，用动态背景的一帧当静态背景
            motionFrame(kind, style, main, s.artwork, w, h, liveMotionInput(motionClock(), s.playing)).copy(Bitmap.Config.ARGB_8888, false)
        } else backdrops[kind]?.takeIf { it.first == key }?.second ?: run {
            val scale = minOf(density, 1.25f)
            drawWidgetBackdrop(style, main, (w * scale).roundToInt(), (h * scale).roundToInt(), scale).also { backdrops[kind] = key to it }
        }
        views.setInt(android.R.id.background, "setBackgroundResource", R.drawable.widget_clip)
        // 动态样式的背景帧由 bindMotion 设置，这里不再塞一张静态背景（少传一张大图，也不会有两张背景先后应用）
        backdrop?.let { views.setImageViewBitmap(R.id.widget_bg, it) }
        if (coverPx > 0) views.setImageViewBitmap(R.id.widget_cover, cover(s.artwork, shape, coverPx))
        views.setTextViewText(R.id.widget_title, s.title)
        views.setTextViewText(R.id.widget_artist, s.artist)
        views.setTextColor(R.id.widget_title, style.ink)
        views.setTextColor(R.id.widget_artist, style.subInk)
        views.setImageViewResource(R.id.widget_toggle, if (s.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        for (id in intArrayOf(R.id.widget_previous, R.id.widget_toggle, R.id.widget_next)) views.setInt(id, "setColorFilter", style.ink)
        LyricsWidgetProvider.bindActions(app, views)
    }

    /** 动态样式每帧要换的部分：背景帧，以及旋转中的黑胶封面。 */
    private fun bindMotion(views: RemoteViews, kind: WidgetKind, s: WidgetSnapshot, style: WidgetStyle,
        w: Float, h: Float, position: Long, coverPx: Int) {
        if (style.motion != WidgetMotion.NONE) {
            val main = if (style.motion.usesPalette) artBitmap(s.artwork, ART_PX) else null
            views.setImageViewBitmap(R.id.widget_bg, motionFrame(kind, style, main, s.artwork, w, h, liveMotionInput(motionClock(), s.playing)))
        }
        if (style.spinCover && coverPx > 0) {
            // 每秒 200° ≈ 33⅓ 转/分，和真唱机一样；按播放进度算角度，暂停就停在原处
            val angle = (position % 1_800L) * .2f
            views.setImageViewBitmap(R.id.widget_cover, spinningCover(s.artwork, coverPx, angle))
        }
    }

    private fun motionFrame(kind: WidgetKind, style: WidgetStyle, art: Bitmap?, artUri: Uri?, w: Float, h: Float, input: MotionInput): Bitmap {
        val key = "${style.name}|$artUri"
        if (key != paletteKey) {
            paletteKey = key
            palette = coverPalette(art, style.colors)
        }
        val scale = style.motion.bgScale
        val bitmap = reuse(motionFrames[kind], (w * scale).roundToInt(), (h * scale).roundToInt()).also { motionFrames[kind] = it }
        val state = motionStates.getOrPut(kind, ::MotionState)
        drawMotionFrame(bitmap, style, palette, scale, input, state)
        return bitmap
    }

    private fun spinningCover(uri: Uri?, coverPx: Int, angle: Float): Bitmap {
        // 每帧都要传一张封面，尺寸压到 ~200px 以内：转动中看不出细节差别
        val px = minOf(coverPx, 200)
        val key = "$uri|$px"
        val base = vinylBase?.takeIf { it.first == key }?.second
            ?: drawWidgetCover(artBitmap(uri, ART_PX), WidgetCover.VINYL, px).also { vinylBase = key to it }
        val out = reuse(vinylFrame, px, px).also { vinylFrame = it }
        drawSpinningVinyl(base, angle, out)
        return out
    }

    /** 动画时钟（秒）。按小时取模，保证 Float 精度够用。 */
    private fun motionClock(): Float = (SystemClock.uptimeMillis() % 3_600_000L) / 1000f

    private fun progressBar(style: WidgetStyle, widthDp: Float, position: Long, duration: Long): Bitmap {
        val scale = minOf(app.resources.displayMetrics.density, 2f)
        val w = (widthDp * scale).roundToInt().coerceAtLeast(8)
        val h = (3f * scale).roundToInt().coerceAtLeast(2)
        val bitmap = reuse(progressBitmap, w, h).also { progressBitmap = it }
        bitmap.eraseColor(Color.TRANSPARENT)
        val c = Canvas(bitmap)
        val r = h / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(style.ink, 56) }
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, paint)
        val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        if (fraction > 0f) {
            paint.color = style.ink
            style.lyricFill?.takeIf { it.size > 1 }?.let { paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, it.toIntArray(), null, Shader.TileMode.CLAMP) }
            c.drawRoundRect(RectF(0f, 0f, maxOf(h.toFloat(), w * fraction), h.toFloat()), r, r, paint)
        }
        return bitmap
    }

    private fun cover(uri: Uri?, shape: WidgetCover, px: Int): Bitmap {
        val key = "cover|$uri|$shape|$px"
        art[key]?.let { return it }
        return drawWidgetCover(artBitmap(uri, if (px > 200) ART_PX else THUMB_PX), shape, px).also { art[key] = it }
    }

    /** 歌单封面：够 4 张图就拼成 2×2，否则用第一张，没有图就用歌单名首字。 */
    private fun playlistCover(entry: WidgetPlaylistEntry, style: WidgetStyle, px: Int): Bitmap {
        val key = "playlist|${entry.id}|${entry.name}|${entry.artworks}|${style.cover}|$px"
        art[key]?.let { return it }
        val images = entry.artworks.mapNotNull { artBitmap(it, THUMB_PX) }
        val s = px.toFloat()
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val radius = s * if (style.cover == WidgetCover.SQUARE) .05f else .2f
        val clip = Path().apply { addRoundRect(RectF(0f, 0f, s, s), radius, radius, Path.Direction.CW) }
        c.save()
        c.clipPath(clip)
        when {
            images.size >= 4 -> {
                val half = s / 2f
                images.take(4).forEachIndexed { i, image ->
                    val x = (i % 2) * half
                    val y = (i / 2) * half
                    c.drawBitmap(drawWidgetCover(image, WidgetCover.SQUARE, (half + 1).roundToInt()), x, y, null)
                }
            }
            images.isNotEmpty() -> c.drawBitmap(drawWidgetCover(images.first(), WidgetCover.SQUARE, px), 0f, 0f, null)
            else -> {
                val hue = ((entry.name.hashCode() and 0x7fffffff) % 360).toFloat()
                c.drawPaint(Paint().apply {
                    shader = LinearGradient(0f, 0f, s, s, ColorUtils.HSLToColor(floatArrayOf(hue, .55f, .58f)),
                        ColorUtils.HSLToColor(floatArrayOf((hue + 40f) % 360f, .6f, .32f)), Shader.TileMode.CLAMP)
                })
                val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE; textSize = s * .42f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
                }
                c.drawText(entry.name.trim().take(1).ifEmpty { "♪" }, s / 2f, s / 2f - (text.descent() + text.ascent()) / 2f, text)
            }
        }
        c.restore()
        c.drawRoundRect(RectF(.5f, .5f, s - .5f, s - .5f), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE; strokeWidth = 1f; color = 0x1F000000
        })
        art[key] = bitmap
        return bitmap
    }

    private fun widgetSize(manager: AppWidgetManager, ids: IntArray): Pair<Float, Float> {
        testSize?.let { return it }
        val options = runCatching { manager.getAppWidgetOptions(ids.first()) }.getOrNull()
        // 竖屏时宽取 MIN_WIDTH、高取 MAX_HEIGHT（官方文档的约定）
        val w = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)?.takeIf { it > 0 } ?: 320
        val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)?.takeIf { it > 0 } ?: 150
        return w.toFloat() to h.toFloat()
    }

    private fun renderLyrics(style: WidgetStyle, areaWDp: Float, areaHDp: Float, position: Long, s: WidgetSnapshot): Bitmap {
        val device = app.resources.displayMetrics.density
        var scale = minOf(device, 2.5f)
        while (scale > 1.5f && areaWDp * scale * areaHDp * scale > MAX_LYRIC_PIXELS) scale -= .25f
        val w = (areaWDp * scale).roundToInt()
        val h = (areaHDp * scale).roundToInt()
        val ink = reuse(inkBitmap, w, h).also { inkBitmap = it }
        ink.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(ink)
        val song = prepared?.takeIf { docTrack != null && docTrack == s.track }
        if (song == null) {
            drawPlaceholder(canvas, h, scale, style)
        } else {
            val view = lyricView(style.serif, scale)
            view.showAnnotations(s.translation, false)
            if (installedOn !== view || installedSong !== song) {
                view.setPreparedSong(song, position, s.playing)
                installedOn = view
                installedSong = song
                resync = true
            }
            // 整首歌统一一个字号：取最长那句（含翻译）也能完整放进歌词区的大小，换行动画才不会因为字号变化而跳
            val fitKey = "${s.track}|${song.hashCode()}|${s.translation}|${w}x$h|${style.serif}"
            if (fitKey != songFitKey) {
                songSp = fitSongSize(view, w, h, (areaHDp / 3.4f).coerceIn(13f, 21f), s.playing)
                songFitKey = fitKey
                resync = true
            }
            val typography = widgetTypography(songSp)
            // 换歌、重新排版后的第一帧直接落到正确位置，之后的帧才带 LyricKt 的滚动动画。
            // 排版高度给到两倍：对唱、和声这种同时唱的多行会排在焦点行下面，要让它们也真的排出来、画得到。
            // [zoom] < 1 时按更宽更高的虚拟尺寸排版、画的时候再缩回来，等于临时把这一组整体缩小
            fun layoutAt(zoom: Float) {
                view.setViewport(h * .48f / zoom, typography)
                view.layoutDetached((w / zoom).roundToInt(), (h * 2 / zoom).roundToInt(), position, s.playing,
                    animated = !resync, discontinuity = resync)
            }
            val margin = h * .05f
            val room = h - 2f * margin
            if (resync) { blockZoom = 1f; blockFocus = -1 }
            layoutAt(blockZoom)
            // 焦点换到新的一句：恢复正常字号
            val focus = view.activeFocusPosition()
            if (focus != blockFocus) {
                blockFocus = focus
                if (blockZoom != 1f) { blockZoom = 1f; layoutAt(1f) }
            }
            // 同时在唱的行（对唱、和声、超长句）整体放不下：这一组临时缩小，最多缩到 62%；同一句里只缩不放，避免来回跳
            repeat(2) {
                val span = view.activeSpan() ?: return@repeat
                val height = (span[1] - span[0]) * blockZoom
                if (height <= room || blockZoom <= MIN_BLOCK_ZOOM) return@repeat
                blockZoom = (blockZoom * room / height).coerceAtLeast(MIN_BLOCK_ZOOM)
                layoutAt(blockZoom)
            }
            // 整组超出歌词区时平移进来；还是比歌词区高就让开头贴顶，结尾交给底部渐隐
            var target = 0f
            view.activeSpan()?.let { span ->
                val top = span[0] * blockZoom
                val bottom = span[1] * blockZoom
                if (bottom > h - margin) target = h - margin - bottom
                if (top + target < margin) target = margin - top
            }
            val now = SystemClock.uptimeMillis()
            lyricShift = if (resync || lyricShiftAt == 0L) target else {
                val dt = ((now - lyricShiftAt) / 1000f).coerceIn(0f, .25f)
                lyricShift + (target - lyricShift) * (1f - kotlin.math.exp(-9f * dt))
            }
            // 缩放也用 ~250ms 缓动过去，不在换句时突然一跳
            displayZoom = if (resync || lyricShiftAt == 0L) blockZoom else {
                val dt = ((now - lyricShiftAt) / 1000f).coerceIn(0f, .25f)
                displayZoom + (blockZoom - displayZoom) * (1f - kotlin.math.exp(-12f * dt))
            }
            lyricShiftAt = now
            canvas.save()
            canvas.translate(0f, lyricShift)
            canvas.scale(displayZoom, displayZoom)
            view.draw(canvas)
            canvas.restore()
            resync = false
        }
        // 上下边缘渐隐：露出来的上一句/下一句淡出，不会出现被切掉一半的字
        if (edgeFadeHeight != h) {
            edgeFadeHeight = h
            edgeFade.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                floatArrayOf(0f, .06f, .88f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), edgeFade)
        val lyric = finishLyricInk(ink, style, scale) { reuse(dotBitmap, w, h).also { dotBitmap = it } }
        if (style.glow == 0 && !style.shadow) return lyric
        val out = reuse(outBitmap, w, h).also { outBitmap = it }
        out.eraseColor(Color.TRANSPARENT)
        val oc = Canvas(out)
        val offset = IntArray(2)
        if (style.glow != 0) {
            val halo = lyric.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(7f * scale, BlurMaskFilter.Blur.NORMAL) }, offset)
            oc.drawBitmap(halo, offset[0].toFloat(), offset[1].toFloat(), Paint().apply { color = style.glow })
            halo.recycle()
        }
        if (style.shadow) {
            val shade = lyric.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(4f * scale, BlurMaskFilter.Blur.NORMAL) }, offset)
            oc.drawBitmap(shade, offset[0].toFloat(), offset[1] + 1.2f * scale, Paint().apply { color = 0x99000000.toInt() })
            shade.recycle()
        }
        oc.drawBitmap(lyric, 0f, 0f, null)
        return out
    }

    /**
     * 用 LyricKt 自己排一遍每句歌词，找出「同时在唱的行」整体最高的那一刻，反推出整首歌都放得下的字号。
     * 字号最多缩到基准的 78%：个别特别长的对唱段落放不下时，播放到那里再临时缩小那一组，不把整首歌缩得很小。
     */
    private fun fitSongSize(view: NativeLyricsView, w: Int, h: Int, base: Float, playing: Boolean): Float {
        val starts = document.lines.filter { it.text.isNotBlank() }.map { it.startMs + 30L }
        if (!document.isSynchronized || starts.isEmpty()) return base
        val floor = maxOf(MIN_LYRIC_SP, base * .78f)
        var size = base
        repeat(3) {
            view.setViewport(h * .48f, widgetTypography(size))
            val heights = starts.map { start ->
                view.layoutDetached(w, h * 3, start, playing, animated = false, discontinuity = true)
                view.activeSpan()?.let { it[1] - it[0] } ?: view.activeRowHeight()
            }.sorted()
            // 按 85% 的句子放得下来定字号；剩下特别长的几组播放时临时缩小
            val tallest = heights[((heights.size - 1) * .85f).roundToInt()]
            if (tallest <= h * .9f || size <= floor) return size
            size = (size * h * .86f / tallest).coerceAtLeast(floor)
        }
        return size
    }

    private var lyricShift = 0f
    private var blockZoom = 1f
    private var displayZoom = 1f
    private var blockFocus = -1
    private var lyricShiftAt = 0L
    private val edgeFade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var edgeFadeHeight = -1

    private fun drawPlaceholder(canvas: Canvas, h: Int, scale: Float, style: WidgetStyle) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 150
            textSize = 15f * scale
            typeface = if (style.serif) Typeface.create(Typeface.SERIF, Typeface.BOLD) else Typeface.DEFAULT_BOLD
        }
        val y = h / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText("暂无歌词", 0f, y, paint)
    }

    private fun lyricView(serif: Boolean, scale: Float): NativeLyricsView {
        val key = "$serif|$scale"
        lyricView?.takeIf { lyricViewKey == key }?.let { return it }
        val configuration = Configuration(app.resources.configuration).apply { densityDpi = (scale * 160f).roundToInt() }
        val context = app.createConfigurationContext(configuration)
        val view = NativeLyricsView(context, if (serif) SerifWidgetInkTheme else WidgetInkTheme, false).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            setDistanceBlur(false, 0)
        }
        lyricView = view
        lyricViewKey = key
        installedOn = null
        songFitKey = null
        return view
    }

    private fun artBitmap(uri: Uri?, maxPx: Int): Bitmap? {
        uri ?: return null
        val key = "art|$uri|$maxPx"
        art[key]?.let { return it }
        if (key in missingArt) return null
        val decoded = runCatching {
            val bytes = when (uri.scheme) {
                "file" -> uri.path?.let(::File)?.takeIf(File::exists)?.readBytes()
                "content" -> app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                "http", "https" -> com.olbyine.music.ui.remoteArtworkFile(uri.toString())?.readBytes()
                else -> null
            } ?: return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
        if (decoded == null) {
            if (missingArt.size > 256) missingArt.clear()
            missingArt += key
        } else art[key] = decoded
        return decoded
    }

    /** 同步全量渲染一次（只用于测试和截图核对，不走渲染线程）。 */
    internal fun drawNow(document: LyricsDocument, snapshot: WidgetSnapshot) {
        if (documentKey != document) {
            documentKey = document
            this.document = document
            docTrack = document.trackId
            songFitKey = null
            prepared = if (document.lines.isEmpty()) null else NativeLyricsView.prepareSong(buildSong(document, true))
        }
        draw(snapshot, true)
    }

    /** 同步渲染一帧歌词区（只用于测试和截图核对，不走渲染线程）。 */
    internal fun renderLyricsNow(document: LyricsDocument, style: Int, areaWDp: Float, areaHDp: Float,
        positionMs: Long, translation: Boolean = true): Bitmap {
        if (documentKey != document) {
            documentKey = document
            this.document = document
            docTrack = document.trackId
            songFitKey = null
            prepared = NativeLyricsView.prepareSong(buildSong(document, true))
        }
        val snapshot = WidgetSnapshot(emptyMap(), style, 20f, "", "", null, document.trackId, true, positionMs,
            SystemClock.uptimeMillis(), 0L, translation, null, emptyList(), emptyList())
        return renderLyrics(widgetStyle(style), areaWDp, areaHDp, positionMs, snapshot).copy(Bitmap.Config.ARGB_8888, false)
    }

    companion object {
        private const val TAG = "LyricsWidget"
        private const val MAX_LYRIC_PIXELS = 200_000f
        private const val MIN_LYRIC_SP = 12f
        private const val MIN_BLOCK_ZOOM = .62f

        private fun widgetTypography(mainSp: Float) = LyricTypography(
            mainTextSizeSp = mainSp,
            backgroundTextSizeSp = mainSp * .66f,
            translationTextSizeSp = mainSp * .64f,
            pronunciationTextSizeSp = mainSp * .6f,
            lineSpacingDp = mainSp * .32f,
            leftContentInsetDp = 0f,
            rightContentInsetDp = 0f,
        )
        private const val ART_PX = 384
        private const val THUMB_PX = 160
        private const val QUEUE_SLOTS = 6
        private const val PLAYLIST_SLOTS = 8
        private val QUEUE_ROWS = intArrayOf(R.id.queue_row_0, R.id.queue_row_1, R.id.queue_row_2, R.id.queue_row_3, R.id.queue_row_4, R.id.queue_row_5)
        private val QUEUE_COVERS = intArrayOf(R.id.queue_cover_0, R.id.queue_cover_1, R.id.queue_cover_2, R.id.queue_cover_3, R.id.queue_cover_4, R.id.queue_cover_5)
        private val QUEUE_TITLES = intArrayOf(R.id.queue_title_0, R.id.queue_title_1, R.id.queue_title_2, R.id.queue_title_3, R.id.queue_title_4, R.id.queue_title_5)
        private val QUEUE_ARTISTS = intArrayOf(R.id.queue_artist_0, R.id.queue_artist_1, R.id.queue_artist_2, R.id.queue_artist_3, R.id.queue_artist_4, R.id.queue_artist_5)
        private val PLAYLIST_TILES = intArrayOf(R.id.pl_tile_0, R.id.pl_tile_1, R.id.pl_tile_2, R.id.pl_tile_3, R.id.pl_tile_4, R.id.pl_tile_5, R.id.pl_tile_6, R.id.pl_tile_7)
        private val PLAYLIST_COVERS = intArrayOf(R.id.pl_cover_0, R.id.pl_cover_1, R.id.pl_cover_2, R.id.pl_cover_3, R.id.pl_cover_4, R.id.pl_cover_5, R.id.pl_cover_6, R.id.pl_cover_7)
        private val PLAYLIST_NAMES = intArrayOf(R.id.pl_name_0, R.id.pl_name_1, R.id.pl_name_2, R.id.pl_name_3, R.id.pl_name_4, R.id.pl_name_5, R.id.pl_name_6, R.id.pl_name_7)

        private fun reuse(bitmap: Bitmap?, w: Int, h: Int): Bitmap =
            bitmap?.takeIf { it.width == w && it.height == h && !it.isRecycled }
                ?: Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)

        private fun buildSong(document: LyricsDocument, wordByWord: Boolean): LyricSong {
            val parsed = document.rawTtml?.takeIf(String::isNotBlank)?.let { xml ->
                runCatching { kotlinx.coroutines.runBlocking { TtmlLyricsParser.parse(xml) } }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
            }
            val song = parsed ?: document.toLyricSong()
            return if (!wordByWord && song.timing == "Word") song.copy(timing = "Line") else song
        }

        /** 歌词墨迹的后期：点阵化、着色、扫描线。返回最终的墨迹位图。 */
        internal inline fun finishLyricInk(ink: Bitmap, style: WidgetStyle, scale: Float, dots: () -> Bitmap): Bitmap {
            val result = if (style.lyricEffect == LyricEffect.DOT_MATRIX) applyDotMatrix(ink, scale, dots()) else ink
            applyFill(Canvas(result), result.width, result.height, style.lyricFill)
            if (style.lyricEffect == LyricEffect.SCANLINES) applyScanlines(result, scale)
            return result
        }

        /** 把 LyricKt 的白色墨迹换成样式的颜色：保留原本的透明度层次（已唱/未唱/上下句）。 */
        internal fun applyFill(canvas: Canvas, w: Int, h: Int, fill: List<Int>?) {
            if (fill.isNullOrEmpty()) return
            val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) }
            if (fill.size == 1) paint.color = fill[0]
            else paint.shader = LinearGradient(0f, 0f, w.toFloat(), h * .3f, fill.toIntArray(), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }

        /**
         * 设置页里的样式预览：按 340×150dp 的小组件比例画一张示意图，背景和封面走真实的绘制代码，
         * 歌词用普通文字模拟 LyricKt 的已唱/未唱效果。
         */
        internal fun preview(context: Context, style: WidgetStyle, widthPx: Int, time: Float = 2.4f,
            state: MotionState = MotionState()): Bitmap {
            val d = widthPx / 340f
            val heightPx = (150f * d).roundToInt()
            val sampleArt = sampleArt
            val bitmap = if (style.motion == WidgetMotion.NONE) drawWidgetBackdrop(style, sampleArt, widthPx, heightPx, d) else {
                Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).also {
                    drawMotionFrame(it, style, coverPalette(sampleArt, style.colors), d, previewMotionInput(time), state)
                }
            }
            val canvas = Canvas(bitmap)
            val serif = if (style.serif) Typeface.SERIF else Typeface.DEFAULT
            val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.ink; textSize = 14f * d; typeface = Typeface.create(serif, Typeface.BOLD)
            }
            val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.subInk; textSize = 12f * d; typeface = Typeface.create(serif, Typeface.NORMAL)
            }
            val icons = listOf(R.drawable.ic_widget_previous, R.drawable.ic_widget_pause, R.drawable.ic_widget_next)
                .mapNotNull { context.getDrawable(it)?.mutate()?.apply { colorFilter = PorterDuffColorFilter(style.ink, PorterDuff.Mode.SRC_IN) } }
            fun drawIcons(x: Float, y: Float, size: Float, gap: Float) {
                icons.forEachIndexed { i, icon -> drawIcon(canvas, icon, x + i * (size + gap), y, size) }
            }
            val lyricLeft: Float
            val lyricTop: Float
            val lyricW: Float
            val lyricH: Float
            when (style.layout) {
                WidgetLayout.SIDE -> {
                    val cover = drawWidgetCover(sampleArt, style.cover, (112f * d).roundToInt()).let { base ->
                        if (!style.spinCover) base else Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
                            .also { drawSpinningVinyl(base, time * 200f, it) }
                    }
                    val size = minOf(112f, 126f) * d
                    canvas.drawBitmap(cover, null, RectF(12f * d, (150f * d - size) / 2f, 12f * d + size, (150f * d + size) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
                    val x = (12f + 112f + 14f) * d
                    canvas.drawText(ellipsize("Run Away With Me", title, widthPx - x - 12f * d), x, 12f * d + 14f * d, title)
                    canvas.drawText("Carly Rae Jepsen", x, 12f * d + 30f * d, sub)
                    drawIcons(x, (150f - 12f - 30f) * d, 24f * d, 14f * d)
                    lyricLeft = x; lyricTop = 50f * d; lyricW = widthPx - x - 12f * d; lyricH = 54f * d
                }
                WidgetLayout.MINIMAL -> {
                    val cover = drawWidgetCover(sampleArt, style.cover, (26f * d).roundToInt().coerceAtLeast(8))
                    val rowY = (150f - 6f - 40f) * d
                    canvas.drawBitmap(cover, 16f * d, rowY + 7f * d, null)
                    val small = TextPaint(title).apply { textSize = 12f * d }
                    canvas.drawText("Run Away With Me", (16f + 26f + 9f) * d, rowY + 18f * d, small)
                    canvas.drawText("Carly Rae Jepsen", (16f + 26f + 9f) * d, rowY + 32f * d, TextPaint(sub).apply { textSize = 10.5f * d })
                    drawIcons(widthPx - (8f + 3 * 22f + 2 * 14f) * d, rowY + 9f * d, 22f * d, 14f * d)
                    lyricLeft = 16f * d; lyricTop = 18f * d; lyricW = widthPx - 32f * d; lyricH = 82f * d
                }
                else -> {
                    val cover = drawWidgetCover(sampleArt, style.cover, (44f * d).roundToInt().coerceAtLeast(8))
                    canvas.drawBitmap(cover, 14f * d, 12f * d, null)
                    val x = (14f + 44f + 11f) * d
                    canvas.drawText("Run Away With Me", x, 12f * d + 19f * d, title)
                    canvas.drawText("Carly Rae Jepsen", x, 12f * d + 36f * d, sub)
                    drawIcons(widthPx - (10f + 3 * 24f + 2 * 12f) * d, 22f * d, 24f * d, 12f * d)
                    lyricLeft = 14f * d; lyricTop = 66f * d; lyricW = widthPx - 28f * d; lyricH = 76f * d
                }
            }
            // 模拟 LyricKt：当前句前半已唱、后半未唱，下方翻译，再下一句更暗
            val lw = lyricW.roundToInt().coerceAtLeast(1)
            val lh = lyricH.roundToInt().coerceAtLeast(1)
            val ink = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888)
            val ic = Canvas(ink)
            val main = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = minOf(lyricH / 3.4f, 21f * d); typeface = Typeface.create(serif, Typeface.BOLD)
            }
            val line = "Run away with me"
            val baseline = main.textSize * 1.05f
            val sungWidth = main.measureText(line.substring(0, 9))
            main.alpha = 102
            ic.drawText(line, 0f, baseline, main)
            ic.save()
            ic.clipRect(0f, 0f, sungWidth, lh.toFloat())
            main.alpha = 255
            ic.drawText(line, 0f, baseline, main)
            ic.restore()
            val tr = TextPaint(main).apply { textSize = main.textSize * .64f; alpha = 150; typeface = Typeface.create(serif, Typeface.BOLD) }
            ic.drawText("和我一起逃离", 0f, baseline + tr.textSize * 1.6f, tr)
            val next = TextPaint(main).apply { alpha = 70 }
            ic.drawText("Let's run away", 0f, baseline + tr.textSize * 1.6f + main.textSize * 1.35f, next)
            ic.drawRect(0f, 0f, lw.toFloat(), lh.toFloat(), Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(0f, 0f, 0f, lh.toFloat(), intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                    floatArrayOf(0f, .78f, 1f), Shader.TileMode.CLAMP)
            })
            val lyric = finishLyricInk(ink, style, d) { Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888) }
            val offset = IntArray(2)
            if (style.glow != 0) {
                val halo = lyric.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(7f * d, BlurMaskFilter.Blur.NORMAL) }, offset)
                canvas.drawBitmap(halo, lyricLeft + offset[0], lyricTop + offset[1], Paint().apply { color = style.glow })
            }
            if (style.shadow) {
                val shade = lyric.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(4f * d, BlurMaskFilter.Blur.NORMAL) }, offset)
                canvas.drawBitmap(shade, lyricLeft + offset[0], lyricTop + offset[1] + 1.2f * d, Paint().apply { color = 0x99000000.toInt() })
            }
            canvas.drawBitmap(lyric, lyricLeft, lyricTop, null)
            return bitmap
        }

        private fun ellipsize(text: String, paint: TextPaint, width: Float): String =
            TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

        private fun drawIcon(canvas: Canvas, icon: Drawable, x: Float, y: Float, size: Float) {
            icon.setBounds(x.roundToInt(), y.roundToInt(), (x + size).roundToInt(), (y + size).roundToInt())
            icon.draw(canvas)
        }

        /** 预览用的示意封面：一张带光斑的渐变图，让「封面模糊/封面取色」也有东西可看。 */
        private val sampleArt: Bitmap by lazy { buildSampleArt() }

        private fun buildSampleArt(): Bitmap {
            val size = 96
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bitmap)
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), 0xFFE9E4DA.toInt(), 0xFF6D6A73.toInt(), Shader.TileMode.CLAMP)
            })
            c.drawCircle(size * .3f, size * .35f, size * .32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2E7DD7.toInt() })
            c.drawCircle(size * .78f, size * .8f, size * .26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF1C232.toInt() })
            return bitmap
        }
    }
}

/** 小组件里的 LyricKt 主题：系统字体，不要点按背景和署名角标（离屏渲染用不到）。 */
private object WidgetInkTheme : LyricInkTheme {
    override fun typeface(context: Context, sizeSp: Float, weight: Int, exactWeight: Boolean): Typeface? = null
    override fun rowPressBackground(context: Context): Drawable? = null
    override fun attributionBadge(context: Context): Drawable? = null
}

/** 「杂志」样式：衬线字体（中文会落到系统的思源宋体/Noto Serif CJK）。 */
private object SerifWidgetInkTheme : LyricInkTheme {
    override fun typeface(context: Context, sizeSp: Float, weight: Int, exactWeight: Boolean): Typeface? =
        Typeface.create(Typeface.SERIF, weight.coerceIn(1, 1000), false)
    override fun rowPressBackground(context: Context): Drawable? = null
    override fun attributionBadge(context: Context): Drawable? = null
}

/** 画小组件背景（含 24dp 圆角和描边）。[scale] 是每 dp 的像素数。 */
internal fun drawWidgetBackdrop(style: WidgetStyle, art: Bitmap?, w: Int, h: Int, scale: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val c = Canvas(bitmap)
    val fw = w.toFloat()
    val fh = h.toFloat()
    fun blob(x: Float, y: Float, r: Float, color: Int, alpha: Float) {
        val center = ColorUtils.setAlphaComponent(color, (alpha * 255).roundToInt())
        c.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, r, intArrayOf(center, ColorUtils.setAlphaComponent(color, 0)), null, Shader.TileMode.CLAMP)
        })
    }
    fun diagonal(colors: IntArray) {
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, fw, fh, colors, null, Shader.TileMode.CLAMP) })
    }
    val fallback = intArrayOf(0xFF24212D.toInt(), 0xFF0E0D12.toInt())
    when (style.backdrop) {
        WidgetBackdrop.GRADIENT -> {
            diagonal(style.colors.takeIf { it.size >= 2 }?.toIntArray() ?: fallback)
            blob(fw * .08f, 0f, fw * .5f, Color.WHITE, if (Color.luminance(style.colors.firstOrNull() ?: 0) > .5f) .0f else .06f)
        }
        WidgetBackdrop.COVER_BLUR -> {
            if (art == null) diagonal(fallback) else {
                val small = blurredThumb(art, fw / fh)
                c.drawBitmap(small, null, RectF(0f, 0f, fw, fh), Paint(Paint.FILTER_BITMAP_FLAG))
                c.drawColor(0x59000000)
                c.drawPaint(Paint().apply {
                    shader = LinearGradient(0f, 0f, 0f, fh, intArrayOf(0x14000000, 0x73000000), null, Shader.TileMode.CLAMP)
                })
            }
        }
        WidgetBackdrop.COVER_TINT -> {
            val base = art?.let(::averageColor) ?: 0xFF5B4B8A.toInt()
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(base, hsl)
            val s = hsl[1].coerceIn(.32f, .72f)
            fun tone(l: Float, shift: Float = 0f) = ColorUtils.HSLToColor(floatArrayOf((hsl[0] + shift + 360f) % 360f, s, l))
            diagonal(intArrayOf(tone(.44f, -8f), tone(.30f), tone(.15f, 10f)))
            blob(fw * .1f, fh * .05f, fw * .55f, Color.WHITE, .10f)
            blob(fw * .95f, fh, fw * .5f, tone(.55f, 30f), .22f)
        }
        WidgetBackdrop.AURORA -> {
            c.drawColor(style.colors.getOrElse(0) { 0xFF0B1230.toInt() })
            blob(fw * .12f, fh * .05f, fw * .55f, style.colors.getOrElse(1) { Color.BLUE }, .8f)
            blob(fw * .82f, fh * .3f, fw * .5f, style.colors.getOrElse(2) { Color.CYAN }, .6f)
            blob(fw * .5f, fh * 1.15f, fw * .6f, style.colors.getOrElse(3) { Color.MAGENTA }, .55f)
            c.drawColor(0x29000000)
        }
        WidgetBackdrop.NEON -> {
            c.drawColor(style.colors.getOrElse(0) { Color.BLACK })
            blob(fw * .05f, 0f, fw * .45f, style.colors.getOrElse(1) { Color.MAGENTA }, .38f)
            blob(fw, fh, fw * .45f, style.colors.getOrElse(2) { Color.CYAN }, .32f)
        }
        WidgetBackdrop.GLASS -> {
            c.drawColor(0x47101014)
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, fh, intArrayOf(0x1FFFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            })
        }
        WidgetBackdrop.PAPER -> {
            c.drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, fh, style.colors.getOrElse(0) { 0xFFF6F0E4.toInt() },
                    style.colors.getOrElse(1) { 0xFFECE2CF.toInt() }, Shader.TileMode.CLAMP)
            })
            // 纸张颗粒
            val random = java.util.Random(7)
            val grain = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat((fw * fh / 60f).toInt().coerceAtMost(20_000)) {
                grain.color = if (random.nextBoolean()) 0x0F3A2A18 else 0x14FFFFFF
                c.drawCircle(random.nextFloat() * fw, random.nextFloat() * fh, (.4f + random.nextFloat() * .6f) * scale, grain)
            }
        }
    }
    val radius = 24f * scale
    val rect = RectF(0f, 0f, fw, fh)
    if (style.backdrop == WidgetBackdrop.NEON) {
        val inset = 1.2f * scale
        c.drawRoundRect(RectF(inset / 2, inset / 2, fw - inset / 2, fh - inset / 2), radius - inset / 2, radius - inset / 2,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeStyle()
                strokeWidth = inset
                shader = LinearGradient(0f, 0f, fw, fh, intArrayOf(0xCCFF4FD8.toInt(), 0x667B61FF, 0xCC3DE7FF.toInt()), null, Shader.TileMode.CLAMP)
            })
    } else if (style.stroke != 0) {
        val inset = .9f * scale
        c.drawRoundRect(RectF(inset / 2, inset / 2, fw - inset / 2, fh - inset / 2), radius - inset / 2, radius - inset / 2,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeStyle()
                strokeWidth = inset
                color = style.stroke
            })
    }
    // 抠出圆角（带抗锯齿；Android 12 以下系统不会替我们裁圆角）
    val outside = Path().apply {
        addRoundRect(rect, radius, radius, Path.Direction.CW)
        fillType = Path.FillType.INVERSE_WINDING
    }
    c.drawPath(outside, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
    return bitmap
}

private fun Paint.strokeStyle() { this.style = Paint.Style.STROKE }

/** 画各种形状的封面：圆角方形、方形、圆形、黑胶唱片。 */
internal fun drawWidgetCover(art: Bitmap?, shape: WidgetCover, size: Int): Bitmap {
    val s = size.toFloat()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bitmap)
    fun artPaint(target: Float, offset: Float): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (art == null) {
            paint.shader = LinearGradient(offset, offset, offset + target, offset + target, 0xFF8E7CFF.toInt(), 0xFF3B2C91.toInt(), Shader.TileMode.CLAMP)
        } else {
            val scale = target / minOf(art.width, art.height)
            paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(offset + (target - art.width * scale) / 2f, offset + (target - art.height * scale) / 2f)
                })
            }
        }
        return paint
    }
    fun note(cx: Float, cy: Float, r: Float) {
        if (art != null) return
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt(); textSize = r * 1.1f; textAlign = Paint.Align.CENTER }
        c.drawText("♪", cx, cy - (paint.descent() + paint.ascent()) / 2f, paint)
    }
    when (shape) {
        WidgetCover.ROUNDED, WidgetCover.SQUARE -> {
            val r = s * if (shape == WidgetCover.ROUNDED) .22f else .05f
            c.drawRoundRect(RectF(0f, 0f, s, s), r, r, artPaint(s, 0f))
            c.drawRoundRect(RectF(.5f, .5f, s - .5f, s - .5f), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeStyle(); strokeWidth = 1f; color = 0x1A000000
            })
            note(s / 2f, s / 2f, s * .4f)
        }
        WidgetCover.CIRCLE -> {
            c.drawCircle(s / 2f, s / 2f, s / 2f, artPaint(s, 0f))
            c.drawCircle(s / 2f, s / 2f, s / 2f - s * .02f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeStyle(); strokeWidth = s * .04f; color = 0x40FFFFFF
            })
            note(s / 2f, s / 2f, s * .4f)
        }
        WidgetCover.VINYL -> {
            val cx = s / 2f
            val r = s / 2f - 1f
            c.drawCircle(cx, cx, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(cx, cx, r, intArrayOf(0xFF2B2B2D.toInt(), 0xFF141415.toInt(), 0xFF0A0A0B.toInt()),
                    floatArrayOf(0f, .7f, 1f), Shader.TileMode.CLAMP)
            })
            val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeStyle(); strokeWidth = maxOf(.6f, s / 400f) }
            var k = .46f
            while (k < .97f) {
                groove.color = if (((k * 100).toInt() % 3) == 0) 0x1FFFFFFF else 0x0FFFFFFF
                c.drawCircle(cx, cx, r * k, groove)
                k += .028f
            }
            // 唱片反光
            c.drawCircle(cx, cx, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = SweepGradient(cx, cx, intArrayOf(0x00FFFFFF, 0x26FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x1FFFFFFF, 0x00FFFFFF, 0x00FFFFFF),
                    floatArrayOf(0f, .08f, .2f, .5f, .58f, .7f, 1f))
            })
            val label = r * .38f
            c.drawCircle(cx, cx, label + s * .012f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0C0C0D.toInt() })
            c.drawCircle(cx, cx, label, artPaint(label * 2f, cx - label))
            note(cx, cx, label * .8f)
            c.drawCircle(cx, cx, s * .022f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A1715.toInt() })
        }
    }
    return bitmap
}

/** 缩到很小再三遍盒式模糊，最后由 ImageView 放大：便宜的毛玻璃。 */
private fun blurredThumb(art: Bitmap, aspect: Float): Bitmap {
    val w = 64
    val h = (64f / aspect).roundToInt().coerceIn(16, 64)
    // 按目标比例居中裁剪
    val srcAspect = art.width.toFloat() / art.height
    val crop = if (srcAspect > w.toFloat() / h) {
        val cw = (art.height * w.toFloat() / h).roundToInt()
        android.graphics.Rect((art.width - cw) / 2, 0, (art.width + cw) / 2, art.height)
    } else {
        val ch = (art.width * h.toFloat() / w).roundToInt()
        android.graphics.Rect(0, (art.height - ch) / 2, art.width, (art.height + ch) / 2)
    }
    val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(small).drawBitmap(art, crop, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    val pixels = IntArray(w * h)
    small.getPixels(pixels, 0, w, 0, 0, w, h)
    repeat(3) { boxBlur(pixels, w, h, 4) }
    small.setPixels(pixels, 0, w, 0, 0, w, h)
    return small
}

private fun boxBlur(pixels: IntArray, w: Int, h: Int, radius: Int) {
    val tmp = IntArray(pixels.size)
    fun pass(src: IntArray, dst: IntArray, horizontal: Boolean) {
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        for (o in 0 until outer) {
            var r = 0; var g = 0; var b = 0
            fun at(i: Int): Int {
                val k = i.coerceIn(0, inner - 1)
                return if (horizontal) src[o * w + k] else src[k * w + o]
            }
            for (i in -radius..radius) { val p = at(i); r += p shr 16 and 255; g += p shr 8 and 255; b += p and 255 }
            val n = radius * 2 + 1
            for (i in 0 until inner) {
                val index = if (horizontal) o * w + i else i * w + o
                dst[index] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                val add = at(i + radius + 1)
                val remove = at(i - radius)
                r += (add shr 16 and 255) - (remove shr 16 and 255)
                g += (add shr 8 and 255) - (remove shr 8 and 255)
                b += (add and 255) - (remove and 255)
            }
        }
    }
    pass(pixels, tmp, true)
    pass(tmp, pixels, false)
}

private fun averageColor(art: Bitmap): Int {
    val small = Bitmap.createScaledBitmap(art, 12, 12, true)
    var r = 0L; var g = 0L; var b = 0L
    for (y in 0 until 12) for (x in 0 until 12) {
        val p = small.getPixel(x, y)
        r += Color.red(p); g += Color.green(p); b += Color.blue(p)
    }
    if (small !== art) small.recycle()
    return Color.rgb((r / 144).toInt(), (g / 144).toInt(), (b / 144).toInt())
}
