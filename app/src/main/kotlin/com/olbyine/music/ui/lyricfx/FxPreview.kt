// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 控制面板里样式网格的预览小图（QuickEffectPicker / preview/）：用内置示例歌词把样式画在一张卡片里。
package com.olbyine.music.ui.lyricfx

import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Image
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale

/** 示例歌词：中日英混排，带翻译，一行一行有逐字时间。整段 26 秒，循环播放。 */
internal val FX_SAMPLE_LINES: List<FxLine> by lazy {
    val raw = listOf(
        Triple(0.6, "夜空に咲いた 光の花", "夜空中绽放的 光之花"),
        Triple(3.6, "君の名前を 呼んでいた", "我一直在呼唤你的名字"),
        Triple(6.8, "Every little spark becomes a song", "每一点火星都化作一首歌"),
        Triple(10.2, "风把旋律吹向远方", "风把旋律吹向远方"),
        Triple(13.4, "まだ消えないで このままで", "请不要消失 就这样停留"),
        Triple(16.6, "Hold the light until the morning", "把光握紧 直到天明"),
        Triple(19.8, "我们在歌里相遇", "我们在歌里相遇"),
        Triple(22.6, "ずっと ずっと", "永远 永远"),
    )
    raw.mapIndexed { i, (start, text, tr) ->
        val end = (raw.getOrNull(i + 1)?.first ?: 26.0) - 0.25
        val sungEnd = start + (end - start) * 0.82
        FxLine(i, text, start, end, synthesizeWords(text, start, sungEnd), translation = tr.takeIf { it != text })
    }
}

internal const val FX_SAMPLE_DURATION = 26.0

internal val FX_SAMPLE_SONG = FxSong("示例", "olbyine", null, "fx-preview", FX_SAMPLE_DURATION)

/**
 * 一张预览卡片的画面。live：跟着时间循环播放；否则停在样式的代表帧上（只画一次）。
 * 背景：样式要共享背景时画当前选中的背景类型。
 */
/** 静止预览渲染一次后存成图片：之后不再占着样式实例，GPU 也不用每帧重放它的绘制命令。 */
private object PreviewSnapshots {
    private val map = object : LinkedHashMap<String, androidx.compose.ui.graphics.ImageBitmap>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, androidx.compose.ui.graphics.ImageBitmap>?) = size > 40
    }
    @Synchronized fun get(key: String) = map[key]
    @Synchronized fun put(key: String, value: androidx.compose.ui.graphics.ImageBitmap) { map[key] = value }
}

private fun FxTheme.cacheKey(): String =
    "$name|$background|$primary|$accent|$secondary|$fontStyle|$fontWeight|$intensity|$isDaylight|${wordColors.hashCode()}"

@Composable
internal fun FxStylePreview(
    style: FxStyle,
    theme: FxTheme,
    live: Boolean,
    modifier: Modifier = Modifier,
    background: FxBackgroundStyle? = null,
) {
    val density = LocalDensity.current
    val tick = remember { mutableLongStateOf(0L) }
    val startedAt = remember(style, live) { SystemClock.uptimeMillis() }
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.coerceAtLeast(1)
        val h = constraints.maxHeight.coerceAtLeast(1)
        val styleTuning = FxSettings.tuning(style)
        val backgroundTuning = background?.let { FxSettings.tuning(it) } ?: FxTuning.EMPTY
        val snapKey = "${style.id}|${theme.cacheKey()}|$w|$h|${styleTuning.hashCode()}|${background?.id}|${backgroundTuning.hashCode()}|${density.density}"
        var snapshot by remember(snapKey, live) { mutableStateOf(if (live) null else PreviewSnapshots.get(snapKey)) }
        val shot = snapshot
        if (!live && shot != null) {
            Image(shot, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            return@BoxWithConstraints
        }
        val stack = remember(style, theme, w, h, styleTuning, background, backgroundTuning) {
            val env = FxEnv(
                w, h, density.density * 0.55f, RectF(0f, 0f, w.toFloat(), h.toFloat()),
                FX_SAMPLE_LINES, FX_SAMPLE_SONG, theme, styleTuning, 0.8f, FxSubtitleMode.NONE, false, true,
            )
            runCatching { FxStack(style, env, background, backgroundTuning) }.getOrNull()
        }
        DisposableEffect(stack) { onDispose { stack?.release() } }
        LaunchedEffect(live) {
            if (live) while (true) withFrameNanos { tick.longValue = it }
        }
        val layer = rememberGraphicsLayer()
        if (!live) LaunchedEffect(stack, snapKey) {
            if (stack == null) return@LaunchedEffect
            // 先连画几帧，让样式把要异步准备的东西（字形、贴图）就位，再定格存图
            repeat(8) { withFrameNanos { tick.longValue = it } }
            runCatching { layer.toImageBitmap() }.onSuccess { bitmap ->
                PreviewSnapshots.put(snapKey, bitmap)
                snapshot = bitmap
            }
        }
        val frame = remember { FxFrame() }
        Canvas(
            Modifier.fillMaxSize().then(
                if (live) Modifier else Modifier.drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
            ),
        ) {
            tick.longValue
            val canvas = drawContext.canvas.nativeCanvas
            canvas.drawColor(theme.background)
            val elapsed = if (live) (SystemClock.uptimeMillis() - startedAt) / 1000.0 else 3.0
            frame.time = (style.previewStartOffset + elapsed) % FX_SAMPLE_DURATION
            frame.lineIndex = fxLineIndexAt(FX_SAMPLE_LINES, frame.time)
            frame.wallTime = SystemClock.uptimeMillis() / 1000.0
            frame.paused = !live
            frame.audio.power = 0.35f + 0.25f * kotlin.math.sin(frame.time.toFloat() * 4f).coerceAtLeast(0f)
            frame.audio.bass = frame.audio.power
            frame.audio.mid = 0.3f
            frame.audio.treble = 0.2f
            canvas.save()
            canvas.clipRect(0f, 0f, size.width, size.height)
            runCatching { stack?.draw(canvas, frame) }
            canvas.restore()
        }
    }
}
