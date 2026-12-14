// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 宿主（VisualizerShell / VisualizerRenderer）：把歌词、主题、音频能量接到渲染器上，按「背景 → 样式 → 底部字幕」叠起来画。
// 控制面板里的预览小图也走这里，只是歌词换成内置的示例。
package com.olbyine.music.ui.lyricfx

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.playback.AudioEnergy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

// ---------------------------------------------------------------------------------------------
// 歌词与主题

internal fun LyricsDocument.toFxLines(): List<FxLine> {
    val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
    return sorted.mapIndexed { i, l -> l.toFx(i, sorted.getOrNull(i + 1)) }
}

private fun LyricLine.toFx(index: Int, next: LyricLine?): FxLine {
    val start = startMs / 1000.0
    var end = endMs / 1000.0
    if (end <= start) end = next?.let { it.startMs / 1000.0 } ?: (start + 4.0)
    val words = if (this.words.isNotEmpty()) {
        this.words.map { FxWord(it.text, it.startMs / 1000.0, max(it.startMs, it.endMs) / 1000.0) }
    } else synthesizeWords(text, start, end)
    return FxLine(index, text, start, end, words, translation?.takeIf { it.isNotBlank() }, romanization?.takeIf { it.isNotBlank() })
}

private fun hsv(color: Int): FloatArray = FloatArray(3).also { Color.colorToHSV(color, it) }

private fun fromHsv(h: Float, s: Float, v: Float, a: Int = 255): Int = Color.HSVToColor(a, floatArrayOf(h, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))

/**
 * 主题（folia 的 Theme）：上游由 AI 或封面调色板给出；这里直接从封面取色合成。
 * 背景取封面主色压暗，正文近白，强调色取最鲜艳的那一色提亮，次要色取第二色。
 * coverOnly 关掉时，没有封面色就退回应用的主题色。
 */
internal fun fxThemeFrom(coverColors: List<Int>, appAccent: Int, intensity: FxIntensity, coverOnly: Boolean): FxTheme {
    val colors = coverColors.filter { Color.alpha(it) > 0 }
    val base = colors.firstOrNull() ?: if (coverOnly) 0xff2a2f3a.toInt() else appAccent
    val vivid = colors.maxByOrNull { val h = hsv(it); h[1] * (0.4f + h[2]) } ?: if (coverOnly) base else appAccent
    val second = colors.getOrNull(1) ?: colors.getOrNull(2) ?: vivid
    val b = hsv(base)
    val background = fromHsv(b[0], min(b[1], 0.55f), 0.11f + b[2] * 0.08f)
    val v = hsv(vivid)
    val accent = fromHsv(v[0], max(0.45f, min(v[1], 0.85f)), max(0.82f, v[2]))
    val s = hsv(second)
    val secondary = fromHsv(s[0], min(s[1], 0.5f), max(0.7f, s[2]))
    val primary = fromHsv(b[0], 0.06f, 0.97f)
    return FxTheme(
        name = "cover",
        background = background,
        primary = primary,
        accent = accent,
        secondary = secondary,
        intensity = intensity,
    )
}

private fun loadCover(coverPath: String?, artworkUrl: String?): Bitmap? {
    val path = coverPath?.takeIf { java.io.File(it).length() > 0 }
        ?: artworkUrl?.let { runCatching { com.olbyine.music.ui.remoteArtworkFile(it)?.absolutePath }.getOrNull() }
        ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) sample *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}

// ---------------------------------------------------------------------------------------------
// 一组叠起来的渲染器

/** 背景 + 样式 + 底部字幕。宿主和预览共用。 */
internal class FxStack(
    val style: FxStyle,
    private val env: FxEnv,
    background: FxBackgroundStyle?,
    backgroundTuning: FxTuning,
) {
    val renderer: FxRenderer = style.create(env)
    private val backgroundRenderer: FxRenderer? = if (style.backdropOf(env.tuning) == FxBackdrop.SHARED) {
        background?.create?.invoke(env.copy(tuning = backgroundTuning))
    } else null
    private val subtitle = if (!style.ownsSubtitle && env.subtitleMode != FxSubtitleMode.NONE) FxSubtitleOverlay(env) else null

    var subtitleBottom: Float
        get() = subtitle?.bottomPx ?: 0f
        set(v) { subtitle?.bottomPx = v; env.chromeBottom = v }

    val animatesWhenPaused: Boolean get() = renderer.animatesWhenPaused || backgroundRenderer?.animatesWhenPaused == true

    fun draw(canvas: Canvas, frame: FxFrame) {
        backgroundRenderer?.draw(canvas, frame)
        renderer.draw(canvas, frame)
        subtitle?.draw(canvas, frame)
    }

    fun lineAt(x: Float, y: Float, frame: FxFrame): Int? = renderer.lineAt(x, y, frame)

    val takesDrag: Boolean get() = renderer.takesDrag
    fun onDrag(dx: Float, dy: Float, zoom: Float, panX: Float, panY: Float) = renderer.onDrag(dx, dy, zoom, panX, panY)
    fun onDragEnd() = renderer.onDragEnd()

    fun release() {
        renderer.release()
        backgroundRenderer?.release()
    }
}

internal fun FxEnv.copy(tuning: FxTuning = this.tuning, preview: Boolean = this.preview): FxEnv =
    FxEnv(width, height, density, safe, lines, song, theme, tuning, fontScale, subtitleMode, reduceMotion, preview)

/** 音频能量：4 段频带 → folia 的 bass / lowMid / mid / treble，带一点平滑。 */
private class AudioSmoother {
    private var last = 0L
    fun update(audio: FxAudio, playing: Boolean) {
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0.001f, 0.1f)
        last = now
        val k = 1f - kotlin.math.exp(-dt * 14f)
        fun s(cur: Float, target: Float) = cur + (target - cur) * k
        val b = AudioEnergy.bands
        val on = if (playing) 1f else 0f
        audio.power = s(audio.power, AudioEnergy.level * on)
        audio.bass = s(audio.bass, b[0] * on)
        audio.lowMid = s(audio.lowMid, b[1] * on)
        audio.mid = s(audio.mid, b[2] * on)
        audio.vocal = s(audio.vocal, (b[1] + b[2]) * 0.5f * on)
        audio.treble = s(audio.treble, b[3] * on)
        audio.beat = max(audio.beat * kotlin.math.exp(-dt * 6f), AudioEnergy.beat * on)
    }
}

// ---------------------------------------------------------------------------------------------
// 宿主

/**
 * 画一个样式。clock 是播放位置（毫秒，含歌词偏移）；playing 决定暂停时要不要继续出帧。
 * chromeBottomPx：底部播放控件占的高度，字幕会让开。
 */
@Composable
internal fun FxLyricsHost(
    document: LyricsDocument,
    clock: State<Long>,
    playing: Boolean,
    active: Boolean,
    style: FxStyle,
    seed: String,
    durationMs: Long,
    title: String?,
    artist: String?,
    album: String?,
    coverPath: String?,
    artworkUrl: String?,
    artworkColors: List<Int>,
    showTranslation: Boolean,
    reduceMotion: Boolean,
    chromeBottomPx: Float,
    /** 顶栏 / 底部按钮占住的高度（像素）：样式排版的安全区会让开它们。 */
    insetTopPx: Float = 0f,
    insetBottomPx: Float = 0f,
    /** 画面不贴着窗口边（例如横屏 16:9 居中画面）时，不再叠加系统栏的安全区。 */
    windowInsets: Boolean = true,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    onSeek: ((Long) -> Unit)? = null,
    onLongPress: ((Int?) -> Unit)? = null,
) {
    val context = LocalContext.current
    remember { FxSettings.init(context) }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing
    val appAccent = MaterialTheme.colorScheme.primary.toArgb()
    val lines = remember(document) { document.toFxLines() }
    val intensity = FxSettings.intensity
    val coverOnly = FxSettings.coverOnly
    val theme = remember(artworkColors, appAccent, intensity, coverOnly) { fxThemeFrom(artworkColors, appAccent, intensity, coverOnly) }
    val cover by produceState<Bitmap?>(null, coverPath, artworkUrl) {
        value = withContext(Dispatchers.IO) { runCatching { loadCover(coverPath, artworkUrl) }.getOrNull() }
    }
    val durationSec = (durationMs / 1000L).toDouble()
    val song = remember(seed, title, artist, album, durationSec, cover, artworkColors) {
        FxSong(title, artist, album, seed, durationSec, cover, artworkColors)
    }
    val styleTuning = FxSettings.tuning(style)
    val background = FxRegistry.background(FxSettings.background)
    val backgroundTuning = FxSettings.tuning(background)
    val fontScale = FxSettings.fontScale
    val subtitleMode = if (showTranslation) FxSettings.subtitleMode else FxSubtitleMode.NONE
    val latestTap = rememberUpdatedState(onTap)
    val latestSeek = rememberUpdatedState(onSeek)
    val latestLongPress = rememberUpdatedState(onLongPress)
    val frame = remember { FxFrame() }
    val smoother = remember { AudioSmoother() }
    val wall = remember { mutableLongStateOf(0L) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val sysL = if (windowInsets) insets.getLeft(density, direction).toFloat() else 0f
        val sysT = if (windowInsets) insets.getTop(density).toFloat() else 0f
        val sysR = if (windowInsets) insets.getRight(density, direction).toFloat() else 0f
        val sysB = if (windowInsets) insets.getBottom(density).toFloat() else 0f
        val safe = RectF(sysL, maxOf(sysT, insetTopPx), w - sysR, h - maxOf(sysB, insetBottomPx))
        val stack = remember(style, lines, song, theme, styleTuning, background, backgroundTuning, fontScale, subtitleMode, reduceMotion, w, h, safe) {
            val env = FxEnv(w, h, density.density, safe, lines, song, theme, styleTuning, fontScale, subtitleMode, reduceMotion, false)
            FxStack(style, env, background, backgroundTuning)
        }
        DisposableEffect(stack) { onDispose { stack.release() } }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // 播放时歌词时钟每帧都在走；暂停时只有需要的样式（呼吸、漂浮）才继续出帧。
        LaunchedEffect(stack, active, playing) {
            if (!active || playing || !stack.animatesWhenPaused) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) withFrameNanos { wall.longValue = it }
            }
        }
        stack.subtitleBottom = chromeBottomPx
        Canvas(
            Modifier.fillMaxSize().pointerInput(stack) {
                // 样式要拖动（町景转镜头）：单指拖过触摸阈值后转镜头，双指缩放 / 平移；拖过的手势不再算点按。
                if (!stack.takesDrag) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var dragging = false
                    var travel = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            dragging = true
                            val pan = event.calculatePan()
                            stack.onDrag(0f, 0f, event.calculateZoom(), pan.x, pan.y)
                            event.changes.forEach { it.consume() }
                        } else {
                            val ch = pressed[0]
                            val d = ch.positionChange()
                            if (!dragging) {
                                travel += d.getDistance()
                                if (travel > viewConfiguration.touchSlop) dragging = true
                            }
                            if (dragging) { stack.onDrag(d.x, d.y, 1f, 0f, 0f); ch.consume() }
                        }
                    }
                    if (dragging) stack.onDragEnd()
                }
            }.pointerInput(stack) {
                detectTapGestures(
                    onTap = { pos ->
                        val hit = if (style.seeksOnLineTap) stack.lineAt(pos.x, pos.y, frame) else null
                        val line = hit?.let { lines.getOrNull(it) }
                        if (line != null && latestSeek.value != null) latestSeek.value?.invoke((line.start * 1000).toLong())
                        else latestTap.value()
                    },
                    onLongPress = { pos ->
                        val hit = stack.lineAt(pos.x, pos.y, frame)
                        latestLongPress.value?.invoke(hit ?: fxLineIndexAt(lines, clock.value / 1000.0).takeIf { it >= 0 })
                    },
                )
            },
        ) {
            wall.longValue
            frame.time = clock.value / 1000.0
            frame.lineIndex = fxLineIndexAt(lines, frame.time)
            frame.wallTime = SystemClock.uptimeMillis() / 1000.0
            frame.paused = !playing
            smoother.update(frame.audio, playing)
            stack.draw(drawContext.canvas.nativeCanvas, frame)
        }
    }
}
