package com.olbyine.music.tv

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import com.olbyine.music.data.NeteasePlaylistSummary
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.olbyine.music.data.Track
import com.olbyine.music.playback.PlaybackState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 电视播放页，参考 Apple Music 电视版：
 * 背景是封面颜色缓慢流动；左边大封面和歌名（放不下会滚动），右边是 LyricKt 歌词；
 * 底部控制条闲置几秒（设置里可调）后下沉，封面放大回到正中；按方向键再升上来。
 * 控制条右边：评论、更多（匹配歌词、歌手、专辑）、待播清单，都从右侧滑出。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvPlayer(
    store: TvStore,
    onClose: () -> Unit,
    onOpenArtist: (Long, String) -> Unit,
    onOpenAlbum: (NeteasePlaylistSummary) -> Unit,
) {
    val now by store.now.collectAsStateWithLifecycle()
    val player by store.playback.state.collectAsStateWithLifecycle()
    val lyrics by store.lyrics.collectAsStateWithLifecycle()
    val queue by store.queue.collectAsStateWithLifecycle()
    val settings by store.settings.collectAsStateWithLifecycle()
    val prefs by store.prefs.collectAsStateWithLifecycle()
    val cover = rememberTvBitmap(now.artwork ?: now.track?.let { TvArt.Local(it).source() }, 720, keepPrevious = true)
    val hasLyrics = lyrics.lines.isNotEmpty()
    val fromPhone = now.fromPhone
    val shownQueue = if (fromPhone) emptyList() else queue

    val playRequester = remember { FocusRequester() }
    val panelRequester = remember { FocusRequester() }
    val lyricsRequester = remember { FocusRequester() }
    val seekRequester = remember { FocusRequester() }
    // 打开面板的按钮：关面板时焦点回到这里，而不是跳回播放键（接着按确认会误切歌）
    val commentsButton = remember { FocusRequester() }
    val moreButton = remember { FocusRequester() }
    val queueButton = remember { FocusRequester() }
    // 底部按钮按上键一定到进度条，进度条按上键到歌词、按下键回播放键，不靠位置猜
    val upToSeek = Modifier.focusProperties { up = seekRequester }
    var anyFocused by remember { mutableStateOf(false) }
    var lyricsFocused by remember { mutableStateOf(false) }
    var transportFocused by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<TvPanel?>(null) }
    // 面板滑出去的过程中还要画着它，记住最后一个
    var shownPanel by remember { mutableStateOf(TvPanel.QUEUE) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInput by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val hideMs = prefs.controlsHideSec * 1000L

    fun openPanel(next: TvPanel) {
        if (next == TvPanel.LYRICS_MATCH && !store.openLyricsMatch()) return
        shownPanel = next
        panel = next
    }
    fun openerOf(p: TvPanel?) = when (p) {
        TvPanel.COMMENTS -> commentsButton
        TvPanel.QUEUE -> queueButton
        TvPanel.MORE, TvPanel.LYRICS_MATCH -> moreButton
        null -> playRequester
    }
    fun closePanel() {
        val from = panel
        if (from == TvPanel.LYRICS_MATCH) store.closeLyricsMatch()
        panel = null
        runCatching { openerOf(from).requestFocus() }.onFailure { runCatching { playRequester.requestFocus() } }
    }

    TvInitialFocus(playRequester) { anyFocused }
    LaunchedEffect(lastInput, player.playWhenReady, panel, hideMs) {
        controlsVisible = true
        if (player.playWhenReady && panel == null && hideMs > 0) {
            delay(hideMs)
            controlsVisible = false
        }
    }
    LaunchedEffect(panel) { if (panel != null) { delay(60); runCatching { panelRequester.requestFocus() } } }
    // 闲置时界面下沉：控制条往下滑出屏幕，封面放大回到正中；有操作时再升上来
    val sink by animateFloatAsState(
        if (controlsVisible) 0f else 1f,
        tween(if (controlsVisible) 320 else 900, easing = FastOutSlowInEasing),
        label = "tv-sink",
    )
    val controlsHeight = remember { mutableIntStateOf(0) }

    BackHandler {
        when {
            panel != null -> closePanel()
            lyricsFocused -> runCatching { playRequester.requestFocus() }
            !controlsVisible -> lastInput = SystemClock.uptimeMillis()
            else -> onClose()
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onFocusChanged { anyFocused = it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val wasHidden = !controlsVisible
                lastInput = SystemClock.uptimeMillis()
                // 控制条藏起来时，第一下方向键只把它叫出来，不移动焦点
                wasHidden && transportFocused && event.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
            },
    ) {
        TvFlowingBackdrop(cover, prefs.flowingBackdrop)
        val bottomReserve = 168.dp
        val title = now.title.ifBlank { "未在播放" }
        val subtitle = listOf(now.artist, now.album).filter { it.isNotBlank() }.joinToString(" — ")
        if (hasLyrics) {
            // 封面占左边三分之一；控制条露出来时缩小一点并往上让开，下沉后放大回正中
            val art = minOf(maxWidth * .32f, maxHeight * .56f)
            val gap = maxWidth * .045f
            val lift = Modifier.graphicsLayer {
                val scale = .8f + .2f * sink
                scaleX = scale
                scaleY = scale
                translationY = -(1f - sink) * bottomReserve.toPx() / 2
            }
            Row(Modifier.fillMaxSize().padding(start = TvSafeH + 16.dp, end = TvSafeH)) {
                Column(
                    Modifier.width(art + 8.dp).fillMaxHeight().then(lift),
                    verticalArrangement = Arrangement.Center,
                ) {
                    TvArtwork(cover, art)
                    Spacer(Modifier.height(24.dp))
                    TvLine(title, Color.White, 28.sp, Modifier.width(art), FontWeight.Bold, scrolling = true)
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        TvLine(subtitle, Color.White.copy(alpha = .7f), 18.sp, Modifier.width(art), scrolling = true)
                    }
                }
                Spacer(Modifier.width(gap))
                TvLyrics(
                    lyrics = lyrics,
                    player = player,
                    showTranslation = settings.lyricTranslation,
                    requester = lyricsRequester,
                    onSeek = store::seekTo,
                    onExit = { runCatching { playRequester.requestFocus() } },
                    onFocusChange = { lyricsFocused = it },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    alignPosition = prefs.lyricAlign,
                    fontSize = prefs.lyricSize,
                    blur = prefs.lyricBlur,
                    wordByWord = prefs.wordByWord,
                    showRoman = settings.lyricRomanization,
                    offsetMs = prefs.lyricOffsetMs,
                )
            }
        } else {
            val lift = Modifier.graphicsLayer { translationY = -(1f - sink) * bottomReserve.toPx() / 2 }
            val art = minOf((maxHeight - bottomReserve) * .78f, maxWidth * .34f)
            Row(
                Modifier.fillMaxSize().then(lift).padding(start = TvSafeH + 40.dp, end = TvSafeH + 40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvArtwork(cover, art)
                Spacer(Modifier.width(56.dp))
                Column(Modifier.weight(1f)) {
                    TvLine(title, Color.White, 40.sp, fontWeight = FontWeight.Bold, scrolling = true)
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        TvLine(subtitle, Color.White.copy(alpha = .72f), 22.sp, scrolling = true)
                    }
                    if (fromPhone) {
                        Spacer(Modifier.height(18.dp))
                        TvPhoneBadge(now.phone)
                    }
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .onSizeChanged { controlsHeight.intValue = it.height }
                .graphicsLayer {
                    translationY = sink * controlsHeight.intValue
                    alpha = 1f - sink * sink
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // 完全沉下去以后整块不画，省掉一整条渐变和按钮的绘制
                .drawWithContent { if (sink < .995f) drawContent() }
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8C000000), Color(0xB3000000))))
                .padding(start = TvSafeH + 24.dp, end = TvSafeH + 24.dp, top = 48.dp, bottom = TvSafeV + 4.dp)
                .onFocusChanged { transportFocused = it.hasFocus },
        ) {
            player.error?.let {
                TvLine(it, Color(0xFFFF8A80), 15.sp)
                Spacer(Modifier.height(8.dp))
            }
            TvSeekBar(
                player, store::seekTo,
                Modifier.focusRequester(seekRequester).focusProperties {
                    up = if (hasLyrics) lyricsRequester else FocusRequester.Cancel
                    down = playRequester
                },
                active = sink < .995f,
            )
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth()) {
                if (fromPhone && hasLyrics) TvPhoneBadge(now.phone, Modifier.align(Alignment.CenterStart))
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!fromPhone) TvIconButton(Icons.Rounded.Shuffle, "随机", 46.dp, upToSeek, dim = !player.shuffleEnabled, onClick = store::toggleShuffle)
                    TvIconButton(Icons.Rounded.SkipPrevious, "上一首", 56.dp, upToSeek, onClick = store::previous)
                    TvIconButton(
                        if (player.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (player.playWhenReady) "暂停" else "播放", 70.dp, upToSeek, requester = playRequester, onClick = store::toggle,
                    )
                    TvIconButton(Icons.Rounded.SkipNext, "下一首", 56.dp, upToSeek, onClick = store::next)
                    if (!fromPhone) {
                        TvIconButton(
                            if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            "循环", 46.dp, upToSeek, dim = player.repeatMode == Player.REPEAT_MODE_OFF, onClick = store::cycleRepeat,
                        )
                    }
                }
                Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (now.title.isNotBlank()) {
                        TvIconButton(Icons.Rounded.ChatBubbleOutline, "评论", 46.dp, upToSeek, requester = commentsButton) { openPanel(TvPanel.COMMENTS) }
                        TvIconButton(Icons.Rounded.MoreHoriz, "更多", 46.dp, upToSeek, requester = moreButton) { openPanel(TvPanel.MORE) }
                    }
                    if (shownQueue.size > 1) {
                        TvIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "待播清单", 46.dp, upToSeek, requester = queueButton) { openPanel(TvPanel.QUEUE) }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = panel != null,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(220)) { it } + fadeOut(tween(180)),
        ) {
            when (shownPanel) {
                TvPanel.QUEUE -> TvQueuePanel(shownQueue, player.currentIndex, panelRequester) { index ->
                    store.playQueueIndex(index)
                    closePanel()
                }
                TvPanel.COMMENTS -> TvCommentsPanel(store, panelRequester)
                TvPanel.MORE -> TvMorePanel(
                    store, panelRequester,
                    onLyricsMatch = { openPanel(TvPanel.LYRICS_MATCH) },
                    onComments = { openPanel(TvPanel.COMMENTS) },
                    onArtist = onOpenArtist,
                    onAlbum = onOpenAlbum,
                )
                TvPanel.LYRICS_MATCH -> TvLyricsMatchPanel(store, panelRequester) {
                    if (panel == TvPanel.LYRICS_MATCH) {
                        panel = null
                        runCatching { moreButton.requestFocus() }
                    }
                }
            }
        }
    }
}

/**
 * 封面。阴影是换尺寸时用软件画布画一次的模糊位图，每帧只贴一张图；
 * 不用 shadowElevation（Mali 上每帧都要重新算一遍阴影）。
 */
@Composable
private fun TvArtwork(cover: Bitmap?, size: Dp) {
    val image = remember(cover) { cover?.asImageBitmap() }
    val density = LocalDensity.current
    val shadow = remember(size, density) { with(density) { tvShadow(size.roundToPx(), 14.dp.toPx(), 26.dp.toPx()) } }
    val spread = with(density) { 26.dp.toPx() }
    Box(
        Modifier.size(size)
            .drawBehind { drawImage(shadow, Offset(-spread, -spread + spread * .35f)) },
    ) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Color(0x22FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(image, animationSpec = tween(400), label = "tv-art") { bitmap ->
                if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, Modifier.size(size * .3f), tint = Color.White.copy(alpha = .5f))
                }
            }
        }
    }
}

/** 预渲染的柔和阴影：边长 [edge] 的圆角方块四周各留 [spread] 像素，用 BlurMaskFilter 画一次。 */
private fun tvShadow(edge: Int, corner: Float, spread: Float): ImageBitmap {
    val pad = spread.toInt()
    val bitmap = Bitmap.createBitmap(edge + pad * 2, edge + pad * 2, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(150, 0, 0, 0)
        maskFilter = android.graphics.BlurMaskFilter(spread * .55f, android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawRoundRect(pad.toFloat(), pad.toFloat(), (pad + edge).toFloat(), (pad + edge).toFloat(), corner, corner, paint)
    return bitmap.asImageBitmap()
}

@Composable
private fun TvPhoneBadge(phone: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Smartphone, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = .6f))
        Spacer(Modifier.width(8.dp))
        Text("由「${phone.orEmpty()}」投屏", color = Color.White.copy(alpha = .6f), fontSize = 15.sp)
    }
}

/**
 * 流动背景：封面缩成很小的图再模糊、压暗（换歌时算一次），放大铺满后缓慢旋转、漂移。
 * 只有一层贴图；设置里选「静止」时连动画都不跑。
 */
@Composable
private fun TvFlowingBackdrop(cover: Bitmap?, flowing: Boolean) {
    val image = remember(cover) { cover?.let(::tvBlurredThumb) }
    Crossfade(image, animationSpec = tween(1_000), label = "tv-flow-cross") { bitmap ->
        if (bitmap == null) {
            Box(Modifier.fillMaxSize().background(Color(0xFF17181F)))
        } else if (!flowing) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.6f; scaleY = 1.6f })
        } else {
            val transition = rememberInfiniteTransition(label = "tv-flow")
            val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(120_000, easing = LinearEasing)), label = "tv-flow-spin")
            val drift by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(17_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "tv-flow-drift")
            Image(
                bitmap, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 2.4f; scaleY = 2.4f
                    rotationZ = spin
                    translationX = (drift - .5f) * size.width * .12f
                    translationY = (.5f - drift) * size.height * .1f
                },
            )
        }
    }
}

/** 封面缩到 36×36，三遍盒式模糊，提饱和度并压暗，直接当背景用（不用再叠暗色层）。 */
private fun tvBlurredThumb(source: Bitmap): ImageBitmap {
    val edge = 36
    val small = Bitmap.createScaledBitmap(source, edge, edge, true)
    val pixels = IntArray(edge * edge)
    small.getPixels(pixels, 0, edge, 0, 0, edge, edge)
    if (small !== source) small.recycle()
    val r = FloatArray(pixels.size) { (pixels[it] shr 16 and 0xFF).toFloat() }
    val g = FloatArray(pixels.size) { (pixels[it] shr 8 and 0xFF).toFloat() }
    val b = FloatArray(pixels.size) { (pixels[it] and 0xFF).toFloat() }
    repeat(3) { for (channel in arrayOf(r, g, b)) boxBlur(channel, edge, 3) }
    val hsv = FloatArray(3)
    val out = IntArray(pixels.size) { i ->
        android.graphics.Color.RGBToHSV(r[i].toInt(), g[i].toInt(), b[i].toInt(), hsv)
        hsv[1] = (hsv[1] * 1.3f).coerceAtMost(1f)
        hsv[2] = (hsv[2] * .62f).coerceIn(.1f, .55f)
        android.graphics.Color.HSVToColor(hsv)
    }
    return Bitmap.createBitmap(out, edge, edge, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun boxBlur(channel: FloatArray, edge: Int, radius: Int) {
    val tmp = FloatArray(channel.size)
    for (y in 0 until edge) for (x in 0 until edge) {
        var sum = 0f
        var count = 0
        for (k in -radius..radius) {
            val xx = x + k
            if (xx in 0 until edge) { sum += channel[y * edge + xx]; count++ }
        }
        tmp[y * edge + x] = sum / count
    }
    for (y in 0 until edge) for (x in 0 until edge) {
        var sum = 0f
        var count = 0
        for (k in -radius..radius) {
            val yy = y + k
            if (yy in 0 until edge) { sum += tmp[yy * edge + x]; count++ }
        }
        channel[y * edge + x] = sum / count
    }
}

/**
 * 进度条。选中后左右键调整：先只移动画面上的目标位置（立刻有反应），
 * 停手半秒后才真正跳转一次；按住不放时步长逐渐加大。
 */
@Composable
private fun TvSeekBar(player: PlaybackState, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, active: Boolean = true) {
    val duration = player.durationMs
    val frame = remember { mutableLongStateOf(0L) }
    // 控制条沉下去看不见时不再逐帧刷新
    LaunchedEffect(active, player.playWhenReady) { while (active && player.playWhenReady) withFrameMillis { frame.longValue = it } }
    var preview by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    var commit by remember { mutableStateOf<Job?>(null) }
    val live = { frame.longValue; player.estimatedPosition() }
    val second by remember(player) { derivedStateOf { ((preview ?: live()) / 1000L) } }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val grow by animateFloatAsState(if (focused) 1f else 0f, tween(TV_FOCUS_MS), label = "tv-seek")
    Column(
        modifier.fillMaxWidth()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || duration <= 0) return@onKeyEvent false
                val dir = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onKeyEvent false
                }
                val repeat = event.nativeKeyEvent.repeatCount
                val step = when {
                    repeat < 4 -> 10_000L
                    repeat < 14 -> 20_000L
                    else -> 40_000L
                }
                val target = ((preview ?: player.estimatedPosition()) + dir * step).coerceIn(0L, duration)
                preview = target
                commit?.cancel()
                commit = scope.launch {
                    delay(500)
                    onSeek(target)
                    delay(700)
                    preview = null
                }
                true
            }
            .focusable(interactionSource = interaction),
    ) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val position = preview ?: live()
            val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val thickness = size.height * (.42f + .58f * grow)
            val top = (size.height - thickness) / 2
            val radius = CornerRadius(thickness / 2)
            drawRoundRect(Color.White.copy(alpha = .22f + .1f * grow), Offset(0f, top), Size(size.width, thickness), radius)
            drawRoundRect(Color.White, Offset(0f, top), Size(size.width * fraction, thickness), radius)
            if (grow > 0f) drawCircle(Color.White, radius = size.height * .5f * (1f + .45f * grow), center = Offset(size.width * fraction, size.height / 2))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tvTime(second * 1000), color = Color.White.copy(alpha = if (preview != null) 1f else .7f), fontSize = 15.sp, fontWeight = if (preview != null) FontWeight.Bold else null)
            Spacer(Modifier.weight(1f))
            if (focused) Text(if (preview != null) "松开后跳到 ${tvTime(preview ?: 0)}" else "◀  快退      快进  ▶", color = Color.White.copy(alpha = .85f), fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Text(if (duration > 0) "-" + tvTime((duration - second * 1000).coerceAtLeast(0L)) else "--:--", color = Color.White.copy(alpha = .7f), fontSize = 15.sp)
        }
    }
}

@Composable
private fun TvQueuePanel(queue: List<Track>, currentIndex: Int, requester: FocusRequester, onPlay: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
    Column(
        Modifier.width(440.dp).fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(Color(0xCC0E0F13), Color(0xF20E0F13))))
            .padding(start = 28.dp, end = TvSafeH, top = TvSafeV + 12.dp),
    ) {
        Text("待播清单", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("${queue.size} 首", color = Color.White.copy(alpha = .55f), fontSize = 15.sp)
        Spacer(Modifier.height(14.dp))
        LazyColumn(state = state, contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(queue, key = { index, track -> "$index:${track.id}" }) { index, track ->
                val current = index == currentIndex
                TvFocusable(
                    Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), 1.03f,
                    idleColor = if (current) Color(0x26FFFFFF) else Color.Transparent,
                    requester = if (current || (currentIndex !in queue.indices && index == 0)) requester else null,
                    label = "${track.title}，${track.artist}",
                    onClick = { onPlay(index) },
                ) { focused ->
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TvCover(TvArt.Local(track), Modifier.size(52.dp), 8.dp, 120)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            TvLine(track.title, if (focused) TvColors.OnFocused else Color.White, 16.sp, scrolling = focused)
                            TvLine(if (current) "正在播放" else track.artist, if (focused) TvColors.OnFocused.copy(alpha = .6f) else Color.White.copy(alpha = .6f), 13.sp)
                        }
                    }
                }
            }
        }
    }
}
