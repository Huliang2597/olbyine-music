package com.olbyine.music.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.mergeSimultaneousLines
import com.olbyine.music.playback.PlaybackState
import io.github.zennmn.lyrickt.DefaultLyricInkTheme
import io.github.zennmn.lyrickt.LyricInkTheme
import io.github.zennmn.lyrickt.LyricLine
import io.github.zennmn.lyrickt.LyricSong
import io.github.zennmn.lyrickt.LyricToken
import io.github.zennmn.lyrickt.LyricTypography
import io.github.zennmn.lyrickt.LyricVoice
import io.github.zennmn.lyrickt.NativeLyricsView
import io.github.zennmn.lyrickt.TtmlLyricsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 全屏歌词：使用 LyricKt（https://github.com/Zennmn/LyricKt，AGPL-3.0）的原生 [NativeLyricsView]，
 * 替代原先基于 WebView 的 AMLL 页面。参数与旧的 AmllLyricsView 保持一致，调用方无需改动。
 */
@Composable
internal fun LyricKtLyricsView(
    document: LyricsDocument,
    rawTtml: String?,
    playback: PlaybackState,
    fontSize: Float,
    lineGap: Float = 1.2f,
    fontWeight: Int,
    fontPath: String?,
    inactiveOpacity: Float,
    offsetMs: Long,
    onLineTap: (Long?) -> Unit,
    onTouching: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    fadeTopDp: Float = 0f,
    fadeBottomDp: Float = 0f,
    lineBlur: Boolean = false,
    playedOpacity: Float = .85f,
    wordByWord: Boolean = true,
    showTranslation: Boolean = true,
    showRoman: Boolean = true,
    subScale: Float = .5f,
    doubleTapSeek: Boolean = true,
    alignPosition: Float = .5f,
    onLongPress: ((Int?) -> Unit)? = null,
    /** 不为空时停在这个时间点上预览（电视用遥控器选句）；变回空时回到实际播放位置。 */
    previewMs: Long? = null,
    /** 强制歌词颜色（锁屏的霓虹、终端等样式用）；为空时按主题。 */
    tintColor: androidx.compose.ui.graphics.Color? = null,
    /** 左右内容边距；为空时用 LyricKt 默认值。 */
    sideInsetDp: Float? = null,
) {
    val latestLineTap = rememberUpdatedState(onLineTap)
    val latestTouching = rememberUpdatedState(onTouching)
    val latestLongPress = rememberUpdatedState(onLongPress)
    val latestDocument = rememberUpdatedState(document)
    val host = remember {
        LyricKtHost(
            onLineTap = { latestLineTap.value(it) },
            onTouching = { latestTouching.value(it) },
            onLongPress = { index -> latestLongPress.value?.invoke(index) },
            lines = { latestDocument.value },
        )
    }
    val density = LocalDensity.current
    val foreground = MaterialTheme.colorScheme.onBackground
    val reduceMotion = LocalReduceMotion.current
    val extendedRange = LocalHdrHighlights.current

    // 歌词内容：优先解析原始 TTML（保留对唱、和声、注音），否则把应用自己的歌词模型转换过去
    LaunchedEffect(document, rawTtml, wordByWord) {
        val prepared = withContext(Dispatchers.Default) {
            val song = buildLyricSong(document, rawTtml, wordByWord)
            NativeLyricsView.prepareSong(song)
        }
        host.measureAhead(prepared)
        host.install(prepared, document.trackId)
    }

    val typography = remember(fontSize, lineGap, subScale, sideInsetDp) {
        val main = fontSize.coerceIn(18f, 64f)
        val sub = (main * (subScale.coerceIn(.3f, 1f) + .1f)).coerceAtLeast(11f)
        LyricTypography(
            mainTextSizeSp = main,
            backgroundTextSizeSp = main * .65f,
            translationTextSizeSp = sub,
            pronunciationTextSizeSp = sub,
            lineSpacingDp = 20f * (lineGap.coerceIn(1f, 2.4f) / 1.2f),
            leftContentInsetDp = sideInsetDp,
            rightContentInsetDp = sideInsetDp,
        )
    }
    SideEffect {
        host.configure(
            playback = playback,
            offsetMs = offsetMs,
            active = active,
            doubleTapSeek = doubleTapSeek,
            typography = typography,
            alignPosition = alignPosition.coerceIn(.15f, .85f),
            fontWeight = fontWeight.coerceIn(100, 900),
            fontPath = fontPath,
            lineBlur = lineBlur && !reduceMotion,
            lightweight = reduceMotion,
            showTranslation = showTranslation,
            showRoman = showRoman,
            bottomInsetPx = with(density) { fadeBottomDp.coerceAtLeast(0f) * this.density },
            extendedRange = extendedRange,
            tint = (tintColor ?: foreground.takeIf { it.luminance() < .5f })?.toArgb(),
        )
        host.preview(previewMs)
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, host) {
        val observer = LifecycleEventObserver { _, _ ->
            host.setResumed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        host.setResumed(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose { lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            OlbyineLyricsView(context, host.theme).also { view ->
                view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                view.overScrollMode = View.OVER_SCROLL_NEVER
                host.attach(view)
            }
        },
        onRelease = { view -> host.detach(view) },
    )
}

/** 观察触摸，用于“按住时显示控件”和“点空白处显示控件”；点句跳转由 LyricKt 自己的 onSeek 处理。 */
@SuppressLint("ViewConstructor")
private class OlbyineLyricsView(context: Context, theme: LyricInkTheme) : NativeLyricsView(context, theme, true) {
    var touching: (Boolean) -> Unit = {}
    var blankTap: () -> Unit = {}
    var lineHandledAt = 0L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var moved = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; downAt = SystemClock.uptimeMillis(); moved = false
                touching(true)
            }
            MotionEvent.ACTION_MOVE -> if (hypot(ev.x - downX, ev.y - downY) > slop) moved = true
        }
        val handled = super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP -> {
                touching(false)
                val tap = !moved && SystemClock.uptimeMillis() - downAt < ViewConfiguration.getLongPressTimeout()
                if (tap) {
                    val gesture = downAt
                    post { if (lineHandledAt < gesture) blankTap() }
                }
            }
            MotionEvent.ACTION_CANCEL -> touching(false)
        }
        return handled
    }
}

/** 自定义字体：沿用设置里的歌词字体文件与字重。 */
private class OlbyineInkTheme : LyricInkTheme {
    var fontPath: String? = null
        @Synchronized set(value) {
            if (field != value) { field = value; base = null; loadedFor = null }
        }
    private var base: Typeface? = null
    private var loadedFor: String? = null

    /** 界面线程和后台排版线程都会来取 */
    @Synchronized
    override fun typeface(context: Context, sizeSp: Float, weight: Int, exactWeight: Boolean): Typeface? {
        val path = fontPath ?: return null
        if (loadedFor != path) {
            base = runCatching { File(path).takeIf(File::isFile)?.let(Typeface::createFromFile) }.getOrNull()
            loadedFor = path
        }
        val font = base ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(font, weight.coerceIn(1, 1000), false) else font
    }

    override fun rowPressBackground(context: Context): Drawable? = DefaultLyricInkTheme.rowPressBackground(context)

    override fun attributionBadge(context: Context): Drawable? = null
}

/** 换歌时最多等这么久让后台把歌词行排好 */
private const val MEASURE_WAIT_MS = 160L

private class LyricKtHost(
    private val onLineTap: (Long?) -> Unit,
    private val onTouching: (Boolean) -> Unit,
    private val onLongPress: (Int?) -> Unit,
    private val lines: () -> LyricsDocument,
) {
    val theme = OlbyineInkTheme()
    private var view: OlbyineLyricsView? = null
    private var prepared: NativeLyricsView.PreparedSong? = null
    private var installedTrack: String? = null
    private var installedOnView = false
    private var playback = PlaybackState()
    private var offsetMs = 0L
    private var active = true
    private var resumed = true
    private var doubleTapSeek = true
    private var typography = LyricTypography()
    private var alignPosition = .5f
    private var lastSentPosition = Long.MIN_VALUE
    private var lastSentAt = 0L
    private var lastSentPlaying = false
    private var pendingSeek: Long? = null
    private var pendingSeekAt = 0L
    private var firstTapTarget: Long? = null
    private var firstTapAt = 0L
    private var applied: List<Any?> = emptyList()
    private var previewMs: Long? = null

    private val playing get() = active && resumed && playback.isPlaying && previewMs == null
    private fun lyricPosition(): Long = (playback.estimatedPosition() + offsetMs).coerceAtLeast(0L)

    fun attach(target: OlbyineLyricsView) {
        view = target
        installedOnView = false
        applied = emptyList()
        target.touching = onTouching
        target.blankTap = { onLineTap(null) }
        target.playbackPositionReader = { if (playing && pendingSeek == null) lyricPosition() else null }
        target.onSeek = { lineMs -> handleTap(target, lineMs) }
        target.onLyricLongPress = { lineMs ->
            target.lineHandledAt = SystemClock.uptimeMillis()
            onLongPress(lineIndexOf(lineMs))
            true
        }
        target.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) (v as? OlbyineLyricsView)?.let(::applyViewport)
        }
        installIfReady()
    }

    fun detach(target: OlbyineLyricsView) {
        target.touching = {}
        target.blankTap = {}
        target.onSeek = null
        target.onLyricLongPress = null
        target.playbackPositionReader = null
        if (view === target) view = null
    }

    /** 先在后台把当前位置附近的歌词行排好，再换上去；排不完也只等一小会儿 */
    suspend fun measureAhead(song: NativeLyricsView.PreparedSong) {
        val target = view ?: return
        withTimeoutOrNull(MEASURE_WAIT_MS) {
            suspendCancellableCoroutine { waiting ->
                target.measureAhead(song, lyricPosition()) { if (waiting.isActive) waiting.resume(Unit) }
            }
        }
    }

    fun install(song: NativeLyricsView.PreparedSong, trackId: String?) {
        val sameTrack = prepared != null && trackId != null && trackId == installedTrack
        prepared = song
        val target = view
        if (target != null && installedOnView && sameTrack) {
            target.replacePreparedSong(song)
        } else {
            installedOnView = false
            installIfReady()
        }
        installedTrack = trackId
    }

    private fun installIfReady() {
        val target = view ?: return
        val song = prepared ?: return
        applyViewport(target)
        target.setPreparedSong(song, lyricPosition(), playing)
        installedOnView = true
        pendingSeek = null
        markSent(lyricPosition())
    }

    fun setResumed(value: Boolean) {
        if (resumed == value) return
        resumed = value
        syncNow(discontinuity = false)
    }

    fun configure(
        playback: PlaybackState,
        offsetMs: Long,
        active: Boolean,
        doubleTapSeek: Boolean,
        typography: LyricTypography,
        alignPosition: Float,
        fontWeight: Int,
        fontPath: String?,
        lineBlur: Boolean,
        lightweight: Boolean,
        showTranslation: Boolean,
        showRoman: Boolean,
        bottomInsetPx: Float,
        extendedRange: Boolean,
        tint: Int?,
    ) {
        val offsetChanged = this.offsetMs != offsetMs
        this.playback = playback
        this.offsetMs = offsetMs
        this.active = active
        this.doubleTapSeek = doubleTapSeek
        val target = view ?: return
        target.concealed = !active
        target.extendedRange = extendedRange
        val next = listOf(typography, alignPosition, fontWeight, fontPath, lineBlur, lightweight, showTranslation, showRoman, bottomInsetPx, tint)
        if (next != applied) {
            val old = applied
            fun changed(i: Int) = old.getOrNull(i) != next[i] || old.isEmpty()
            this.typography = typography
            this.alignPosition = alignPosition
            if (changed(0) || changed(1)) applyViewport(target)
            if (changed(3)) { theme.fontPath = fontPath; target.refreshTypeface() }
            if (changed(2)) target.setFontWeight(fontWeight)
            if (changed(4) || changed(5)) {
                target.setLightweightMode(lightweight)
                if (!lightweight) target.setDistanceBlur(lineBlur, 0)
            }
            if (changed(6) || changed(7)) target.showAnnotations(showTranslation, showRoman)
            if (changed(8)) target.setBottomObstruction(bottomInsetPx)
            if (changed(9)) {
                if (tint == null) target.setLayerType(View.LAYER_TYPE_NONE, null)
                else target.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply {
                    colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
                })
            }
            applied = next
        }
        syncNow(discontinuity = offsetChanged)
    }

    /** 预览某个时间点：歌词停在那一句上；取消后按不连续跳回实际位置。 */
    fun preview(ms: Long?) {
        if (previewMs == ms) return
        previewMs = ms
        val target = view ?: return
        if (!installedOnView) return
        if (ms != null) {
            pendingSeek = null
            target.syncPlayback(ms + offsetMs + 20L, false, discontinuity = true)
        } else {
            syncNow(discontinuity = true)
        }
    }

    private fun applyViewport(target: OlbyineLyricsView) {
        val height = target.height
        target.setViewport(if (height > 0) height * alignPosition else null, typography)
    }

    private fun syncNow(discontinuity: Boolean) {
        val target = view ?: return
        if (!installedOnView || previewMs != null) return
        val position = lyricPosition()
        val now = SystemClock.elapsedRealtime()
        val seek = pendingSeek
        if (seek != null) {
            val landed = abs(position - seek) < 1_500L
            if (landed || now - pendingSeekAt > 4_000L) {
                target.confirmSeek(position, playing, requestedPositionMs = if (landed) seek else null)
                pendingSeek = null
                markSent(position)
            }
            return
        }
        // 位置相对上一次推算出现跳变（拖动进度条、单曲循环、切歌）时按不连续处理
        val expected = if (lastSentPlaying) lastSentPosition + ((now - lastSentAt) * playback.playbackSpeed).toLong() else lastSentPosition
        val jumped = lastSentPosition == Long.MIN_VALUE || abs(position - expected) > 1_200L
        if (discontinuity || jumped || playing != lastSentPlaying) {
            target.syncPlayback(position, playing, discontinuity = discontinuity || jumped)
            markSent(position)
        }
    }

    private fun markSent(position: Long) {
        lastSentPosition = position
        lastSentAt = SystemClock.elapsedRealtime()
        lastSentPlaying = playing
    }

    private fun handleTap(target: OlbyineLyricsView, lineMs: Long) {
        target.lineHandledAt = SystemClock.uptimeMillis()
        val now = SystemClock.elapsedRealtime()
        if (doubleTapSeek && !(firstTapTarget == lineMs && now - firstTapAt < 450L)) {
            // 双击跳转模式下第一次点击只显示控件，并撤销组件已经进入的预览状态
            firstTapTarget = lineMs
            firstTapAt = now
            target.confirmSeek(lyricPosition(), playing)
            onLineTap(null)
            return
        }
        firstTapTarget = null
        pendingSeek = lineMs
        pendingSeekAt = now
        onLineTap((lineMs - offsetMs).coerceAtLeast(0L))
    }

    private fun lineIndexOf(lineMs: Long): Int? {
        val all = lines().lines
        if (all.isEmpty()) return null
        val target = lineMs - offsetMs
        return all.indices.minByOrNull { abs(all[it].startMs - target) }
    }
}

private suspend fun buildLyricSong(document: LyricsDocument, rawTtml: String?, wordByWord: Boolean): LyricSong {
    val parsed = rawTtml?.takeIf(String::isNotBlank)?.let { xml ->
        runCatching { TtmlLyricsParser.parse(xml) }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
    }
    val song = parsed ?: document.toLyricSong()
    return if (!wordByWord && song.timing == "Word") song.copy(timing = "Line") else song
}

internal fun LyricsDocument.toLyricSong(): LyricSong {
    if (lines.isEmpty()) return LyricSong()
    if (!isSynchronized) {
        return LyricSong(
            timing = "None",
            lines = lines.map { line ->
                LyricLine(0L, 0L, LyricVoice(text = line.text, translation = line.translation.orEmpty(), pronunciation = line.romanization.orEmpty()), sectionBreakBefore = false)
            },
        )
    }
    val merged = mergeSimultaneousLines(lines)
    val timed = merged.any { it.words.isNotEmpty() }
    val converted = merged.mapIndexed { index, line ->
        val nextStart = merged.getOrNull(index + 1)?.startMs
        val end = when {
            line.endMs > line.startMs -> line.endMs
            line.words.isNotEmpty() -> line.words.maxOf { it.endMs }.coerceAtLeast(line.startMs + 1)
            nextStart != null && nextStart > line.startMs -> nextStart
            else -> line.startMs + 5_000L
        }
        val tokens = line.words.map { word ->
            LyricToken(
                begin = word.startMs,
                end = word.endMs.coerceAtLeast(word.startMs),
                text = word.text.trimEnd(),
                spaceAfter = word.text.isNotEmpty() && word.text.last().isWhitespace(),
            )
        }
        LyricLine(
            begin = line.startMs,
            end = end,
            main = LyricVoice(
                text = line.text,
                tokens = tokens,
                translation = line.translation.orEmpty(),
                pronunciation = line.romanization.orEmpty(),
            ),
            sectionBreakBefore = false,
        )
    }
    return LyricSong(
        timing = if (timed) "Word" else "Line",
        duration = converted.maxOf { it.end },
        lines = converted,
    )
}
