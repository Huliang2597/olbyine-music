@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.olbyine.music.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.Track
import com.olbyine.music.data.UiStyle
import com.olbyine.music.playback.PlaybackState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal val LocalQueuePanel = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
private fun queueGlass(): GlassStyle {
    val spec = LocalStyleSpec.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    return when (spec.style) {
        UiStyle.IOS -> GlassStyle(
            cornerRadius = 34.dp,
            blur = 30.dp,
            tint = if (dark) Color.Black.copy(alpha = .30f) else Color.White.copy(alpha = .40f),
            saturation = 1.9f,
            lens = true,
            refractionHeight = 22.dp,
            refractionAmount = 30.dp,
            dispersion = true,
            highlight = Color.White.copy(alpha = if (dark) .62f else .9f),
            highlightWidth = 1.dp,
            shadow = 24.dp,
            fallback = colors.surfaceContainerHigh,
        )
        UiStyle.HYPEROS -> GlassStyle(
            cornerRadius = 32.dp,
            blur = 40.dp,
            tint = if (dark) Color(0xFF1C1C1E).copy(alpha = .55f) else Color.White.copy(alpha = .55f),
            saturation = 1.6f,
            highlight = Color.White.copy(alpha = if (dark) .16f else .6f),
            highlightWidth = 1.dp,
            shadow = 20.dp,
            fallback = colors.surfaceContainerHigh,
        )
        UiStyle.COLOROS -> GlassStyle(
            cornerRadius = 26.dp,
            blur = 32.dp,
            tint = colors.surfaceContainer.copy(alpha = .72f),
            saturation = 1.5f,
            shadow = 16.dp,
            fallback = colors.surfaceContainer,
        )
        UiStyle.MATERIAL -> GlassStyle(
            cornerRadius = 28.dp,
            blur = 0.dp,
            tint = colors.surfaceContainerLow,
            saturation = 1f,
            shadow = 8.dp,
            fallback = colors.surfaceContainerLow,
        )
    }
}

@Composable
internal fun QueuePanel(
    visible: Boolean,
    source: BackdropSource,
    queue: List<Track>,
    playback: PlaybackState,
    onDismiss: () -> Unit,
    onPlay: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    actions: QueueItemActions? = null,
    artworkColors: List<Int> = emptyList(),
    /** 拖动排序；参数是「播放顺序」里的起止位置。 */
    onMove: ((Int, Int) -> Unit)? = null,
) {
    val together = LocalListenTogether.current
    val togetherState = together?.state?.collectAsStateWithLifecycle()?.value
    val roomMode = togetherState?.room != null
    var menuIndex by remember { mutableStateOf<Int?>(null) }
    val handleGuard = remember { HandleGuard() }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var dragOffset by remember { mutableStateOf(0f) }
    val handoff = remember { floatArrayOf(0f, 0f) }
    val panelDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val inkIsLight = panelDark
    // 次要文字（歌手、时长、统计）用跟随深浅模式的中性色：深色下是带透明度的白，浅色下是带透明度的黑，
    // 在玻璃面板和任意封面背景上都清晰，也不和“正在播放”的主题色抢眼
    val baseInk = MaterialTheme.colorScheme.onSurface.copy(alpha = if (inkIsLight) .66f else .62f)
    val queueShadow = remember(inkIsLight) { queueSoftHalo(inkIsLight) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    LaunchedEffect(visible) {
        settleJob[0]?.cancel()
        var velocity = 0f
        val travel = handoff[0]
        if (dragOffset != 0f && travel > 0f) {
            progress.snapTo((progress.value - dragOffset / travel).coerceIn(0f, 1f))
            velocity = -handoff[1] / travel
        }
        dragOffset = 0f
        handoff[1] = 0f
        if (velocity != 0f) {
            progress.animateTo(
                if (visible) 1f else 0f,
                spring(dampingRatio = 1f, stiffness = 620f),
                initialVelocity = velocity,
            )
        } else {
            progress.animateTo(
                if (visible) 1f else 0f,
                androidx.compose.animation.core.tween(
                    durationMillis = if (visible) 300 else 210,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                ),
            )
        }
    }
    GlassMotion.Drive { progress.value; dragOffset }
    if (!visible && progress.value <= 0.001f) return
    BackHandler(enabled = visible, onBack = onDismiss)
    val style = queueGlass()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelHeight = maxHeight * .74f
        val panelPx = with(density) { panelHeight.toPx() }
        handoff[0] = panelPx + 40f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (progress.value * (1f - dragOffset.coerceAtLeast(0f) / panelPx.coerceAtLeast(1f))).coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = .30f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(panelHeight)
                .navigationBarsPadding()
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                .graphicsLayer {
                    translationY = (1f - progress.value) * (panelPx + 40f) + dragOffset
                }
                .glass(source, style),
        ) { androidx.compose.runtime.CompositionLocalProvider(LocalOnGlass provides true, androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(panelPx) {
                            val tracker = VelocityTracker()
                            var dragged = 0f
                            val springBack: (Float) -> Unit = { velocity ->
                                settleJob[0] = scope.launch {
                                    Animatable(dragOffset).animateTo(0f, spring(dampingRatio = .8f, stiffness = 500f), initialVelocity = velocity) { dragOffset = value }
                                }
                            }
                            detectVerticalDragGestures(
                                onDragStart = {
                                    settleJob[0]?.cancel()
                                    tracker.resetTracking()
                                    dragged = dragOffset
                                },
                                onDragEnd = {
                                    val velocity = tracker.calculateVelocity().y
                                    if (dragOffset + projectFling(velocity) > panelPx * .22f) {
                                        handoff[1] = velocity.coerceAtLeast(0f)
                                        onDismiss()
                                    } else springBack(velocity)
                                },
                                onDragCancel = { springBack(0f) },
                            ) { change, amount ->
                                change.consume()
                                dragged += amount
                                tracker.addPosition(change.uptimeMillis, Offset(0f, dragged))
                                dragOffset = if (dragged >= 0f) dragged else rubberband(dragged, panelPx * .12f)
                            }
                        },
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(width = 38.dp, height = 5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .28f)))
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (roomMode) "一起听队列" else "播放队列", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                if (roomMode) "房间推荐 · ${togetherState?.room?.playback?.waitSongCount ?: 0} 首待播" else "${queue.size} 首 · ${formatTotalDuration(queue.sumOf { it.durationMs })}",
                                style = MaterialTheme.typography.bodySmall.copy(shadow = queueShadow),
                                color = baseInk,
                            )
                        }
                        if (!roomMode) {
                        ModeChip(Icons.Rounded.Shuffle, "随机", playback.shuffleEnabled) { haptics.tick(HapticArea.PLAYBACK); onShuffle() }
                        Spacer(Modifier.width(8.dp))
                        ModeChip(
                            if (playback.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            when (playback.repeatMode) { Player.REPEAT_MODE_ONE -> "单曲"; Player.REPEAT_MODE_ALL -> "循环"; else -> "顺序" },
                            playback.repeatMode != Player.REPEAT_MODE_OFF,
                        ) { haptics.tick(HapticArea.PLAYBACK); onRepeat() }
                        }
                    }
                }
                if (roomMode && together != null && togetherState != null) {
                    ListenTogetherQueueContent(together, togetherState, queue.getOrNull(playback.currentIndex))
                } else {
                val current = playback.currentIndex
                // 随机播放时按真实的播放先后排列：「正在播放」下面那首就是下一首
                val order = remember(queue, playback.playOrder, playback.shuffleEnabled) {
                    playback.playOrder.takeIf { playback.shuffleEnabled && it.size == queue.size } ?: queue.indices.toList()
                }
                val keys = remember(queue) {
                    val seen = HashMap<String, Int>()
                    queue.map { track -> val n = seen.merge(track.id, 1, Int::plus) ?: 1; "${track.id}#$n" }
                }
                // 拖动排序：拖动中先在本地改顺序，松手后交给播放器；播放器状态回来前保留本地顺序，避免闪回
                var liveOrder by remember { mutableStateOf<List<Int>?>(null) }
                var draggingKey by remember { mutableStateOf<String?>(null) }
                var dragTop by remember { mutableStateOf(0f) }
                val dragFrom = remember { intArrayOf(-1) }
                LaunchedEffect(order) { if (draggingKey == null) liveOrder = null }
                val shown = liveOrder?.takeIf { it.size == queue.size } ?: order
                val currentPos = shown.indexOf(current)
                val latestShown = androidx.compose.runtime.rememberUpdatedState(shown)
                val latestKeys = androidx.compose.runtime.rememberUpdatedState(keys)
                val latestMove = androidx.compose.runtime.rememberUpdatedState(onMove)
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = (order.indexOf(current) - 1).coerceAtLeast(0))
                fun dragSwap() {
                    val list = liveOrder ?: return
                    val info = listState.layoutInfo.visibleItemsInfo
                    val me = info.firstOrNull { it.key == draggingKey } ?: return
                    val center = dragTop + me.size / 2f
                    val target = info.firstOrNull { it.key != draggingKey && center > it.offset && center < it.offset + it.size } ?: return
                    val from = list.indexOfFirst { latestKeys.value.getOrNull(it) == draggingKey }
                    val to = list.indexOfFirst { latestKeys.value.getOrNull(it) == target.key }
                    if (from < 0 || to < 0 || from == to) return
                    liveOrder = list.toMutableList().apply { add(to, removeAt(from)) }
                    haptics.tick(HapticArea.MENUS)
                }
                fun dragEnd() {
                    val key = draggingKey ?: return
                    val to = liveOrder?.indexOfFirst { latestKeys.value.getOrNull(it) == key } ?: -1
                    val from = dragFrom[0]
                    draggingKey = null
                    val move = latestMove.value
                    if (move != null && from >= 0 && to >= 0 && from != to) {
                        move(from, to)
                        scope.launch {
                            kotlinx.coroutines.delay(1_500)
                            if (draggingKey == null) liveOrder = null
                        }
                    } else {
                        liveOrder = null
                    }
                }
                val shredderOn = playerFx(com.olbyine.music.data.PlayerFx.SHREDDER)
                val shredder = rememberShredderState()
                val navPx = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(density)
                val navDp = with(density) { navPx.toDp() }
                val shredFall = 22.dp
                val zone = if (shredderOn) (shredFall + 4.dp + 10.dp - navDp).coerceAtLeast(10.dp) else 0.dp
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(bottom = zone),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(shown, key = { _, real -> keys.getOrElse(real) { "row-$real" } }) { position, index ->
                            val track = queue.getOrNull(index) ?: return@itemsIndexed
                            val key = keys.getOrElse(index) { "row-$index" }
                            // 手指按在三条杠上时是拖动排序，不弹菜单
                            val openMenu: (() -> Unit)? = if (actions != null) ({
                                if (!handleGuard.held) { haptics.heavy(HapticArea.MENUS); menuIndex = keys.indexOf(key).takeIf { it >= 0 } }
                            }) else null
                            val dragged = draggingKey == key
                            val handle: Modifier? = if (onMove == null || shown.size < 2) null else Modifier.guardHandle(handleGuard).pointerInput(key) {
                                // 长按三条杠再拖动排序；长按歌曲本身是打开菜单
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        val me = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                        if (me != null) {
                                            val now = latestShown.value
                                            dragTop = me.offset.toFloat()
                                            liveOrder = now
                                            dragFrom[0] = now.indexOfFirst { latestKeys.value.getOrNull(it) == key }
                                            draggingKey = key
                                            haptics.heavy(HapticArea.MENUS)
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        if (draggingKey == key) {
                                            change.consume()
                                            dragTop += amount.y
                                            val layout = listState.layoutInfo
                                            val size = layout.visibleItemsInfo.firstOrNull { it.key == key }?.size ?: 0
                                            val edge = 56.dp.toPx()
                                            if (dragTop < layout.viewportStartOffset + edge) listState.dispatchRawDelta(-14f)
                                            else if (dragTop + size > layout.viewportEndOffset - edge) listState.dispatchRawDelta(14f)
                                            dragSwap()
                                        }
                                    },
                                    onDragEnd = { dragEnd() },
                                    onDragCancel = { dragEnd() },
                                )
                            }
                            SwipeToRemove(
                                enabled = index != current && !dragged,
                                onRemove = {
                                    val at = keys.indexOf(key)
                                    if (at >= 0) { haptics.tick(HapticArea.MENUS); onRemove(at) }
                                },
                                modifier = if (dragged) {
                                    Modifier.zIndex(1f).graphicsLayer {
                                        val laidOut = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset
                                        translationY = if (laidOut != null) dragTop - laidOut else 0f
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                        shadowElevation = 18f
                                    }
                                } else itemMotion(),
                            ) {
                                QueueRow(
                                    queueInk = baseInk,
                                    inkLight = inkIsLight,
                                    track = track,
                                    index = index,
                                    current = index == current,
                                    played = currentPos >= 0 && position < currentPos,
                                    playing = playback.isPlaying,
                                    dragHandle = handle,
                                    onClick = { haptics.click(HapticArea.PLAYBACK); onPlay(index) },
                                    onRemove = { haptics.tick(HapticArea.MENUS); onRemove(index) },
                                    onLongPress = if (shredderOn && index != current) null else openMenu,
                                    menu = if (actions != null && !shredderOn) queueMenuActions(track, index == current, actions) {
                                        val at = keys.indexOf(key)
                                        if (at >= 0) { haptics.tick(HapticArea.MENUS); onRemove(at) }
                                    } else null,
                                    modifier = if (shredderOn) Modifier.shreddable(shredder, key, enabled = index != current, onLongPress = openMenu) {
                                        val at = keys.indexOf(key)
                                        if (at >= 0) onRemove(at)
                                    } else Modifier,
                                )
                            }
                        }
                    }
                    if (shredderOn) ShredderLayer(
                        shredder,
                        Modifier.matchParentSize().layout { measurable, constraints ->
                            val placeable = measurable.measure(
                                constraints.copy(minHeight = constraints.minHeight + navPx, maxHeight = constraints.maxHeight + navPx),
                            )
                            layout(placeable.width, constraints.maxHeight) { placeable.place(0, 0) }
                        },
                        fall = shredFall,
                    )
                }
                }
            }
        } }
    }
    val menuTrack = menuIndex?.let { queue.getOrNull(it) }
    if (menuTrack != null && actions != null) {
        val at = menuIndex ?: 0
        QueueActionSheet(menuTrack, at == playback.currentIndex, actions, onRemove = { onRemove(at) }, onDismiss = { menuIndex = null })
    }
}

internal class QueueItemActions(
    val playNext: (Track) -> Unit,
    val addToPlaylist: (Track) -> Unit,
    val share: (Track) -> Unit,
    val comments: ((Track) -> Unit)?,
    val artist: ((Track) -> Unit)?,
    val album: ((Track) -> Unit)?,
    val mv: ((Track) -> Unit)?,
)

@Composable
private fun QueueActionSheet(track: Track, current: Boolean, actions: QueueItemActions, onRemove: () -> Unit, onDismiss: () -> Unit) {
    val ncm = track.id.startsWith("ncm:")
    val sc = track.id.startsWith("sc:")
    GlassBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackArtwork(track, Modifier.size(48.dp), 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(6.dp))
            val run: (() -> Unit) -> Unit = { action -> onDismiss(); action() }
            if (!current) GlassMenuItem("下一首播放", { run { actions.playNext(track) } }, icon = Icons.AutoMirrored.Rounded.PlaylistPlay)
            GlassMenuItem("收藏到歌单", { run { actions.addToPlaylist(track) } }, icon = Icons.AutoMirrored.Rounded.PlaylistAdd)
            if ((ncm || sc) && actions.comments != null) GlassMenuItem("评论", { run { actions.comments.invoke(track) } }, icon = Icons.Rounded.ChatBubbleOutline)
            GlassMenuItem("分享", { run { actions.share(track) } }, icon = Icons.Rounded.Share)
            actions.artist?.let { artist -> GlassMenuItem("歌手：${track.artist}", { run { artist(track) } }, icon = Icons.Rounded.Person) }
            if (!sc) actions.album?.let { album -> GlassMenuItem("专辑：${track.album}", { run { album(track) } }, icon = Icons.Rounded.Album) }
            if (ncm) actions.mv?.let { mv -> GlassMenuItem("查看 MV", { run { mv(track) } }, icon = Icons.Rounded.OndemandVideo) }
            if (!current) GlassMenuItem("从播放列表删除", { run(onRemove) }, icon = Icons.Rounded.DeleteOutline, destructive = true)
        }
    }
}

@Composable
private fun SwipeToRemove(enabled: Boolean, onRemove: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    var width by remember { mutableStateOf(1f) }
    val threshold = width * .38f
    var armed by remember { mutableStateOf(false) }
    val danger = Color(0xFFD7263D)
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onDragEnd = {
                            val velocity = tracker.calculateVelocity().x
                            val target = offset.value + projectFling(velocity)
                            scope.launch {
                                if (-target > threshold) {
                                    offset.animateTo(-width, tween(160, easing = OlbyineTokens.Motion.easeOut), initialVelocity = velocity)
                                    onRemove()
                                    offset.snapTo(0f)
                                } else offset.animateTo(0f, appleSpring(response = .3f), initialVelocity = velocity)
                            }
                            armed = false
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f, appleSpring(response = .3f)) }; armed = false },
                    ) { change, amount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val next = (offset.value + amount).coerceAtMost(0f)
                        scope.launch { offset.snapTo(if (next > 0f) rubberband(next, width * .1f) else next) }
                        val nowArmed = -next > threshold
                        if (nowArmed != armed) {
                            armed = nowArmed
                            haptics.tick(HapticArea.GESTURES)
                        }
                    }
                },
            ),
    ) {
        val reveal = (-offset.value / threshold.coerceAtLeast(1f)).coerceIn(0f, 1.6f)
        if (offset.value < -0.5f) {
            Box(
                Modifier.matchParentSize().padding(vertical = 2.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(Modifier.padding(end = 22.dp).graphicsLayer { alpha = reveal.coerceAtMost(1f); val s = .8f + .2f * reveal.coerceAtMost(1f); scaleX = s; scaleY = s }, verticalAlignment = Alignment.CenterVertically) {
                    StyledIcon(Icons.Rounded.DeleteOutline, null, Modifier.size(20.dp), tint = danger)
                    Spacer(Modifier.width(6.dp))
                    Text("删除", style = MaterialTheme.typography.labelLarge, color = danger)
                }
            }
        }
        Box(Modifier.graphicsLayer { translationX = offset.value }) { content() }
    }
}

@Composable
private fun ModeChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = .22f) else ink.copy(alpha = .08f))
            .pressable(label = label, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyledIcon(icon, null, Modifier.size(17.dp), tint = if (active) MaterialTheme.colorScheme.primary else ink.copy(alpha = .75f))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (active) MaterialTheme.colorScheme.primary else ink.copy(alpha = .75f))
    }
}

@Composable
private fun QueueRow(
    track: Track,
    index: Int,
    current: Boolean,
    played: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier,
    queueInk: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    inkLight: Boolean = false,
    menu: List<QueueMenuAction>? = null,
    dragHandle: Modifier? = null,
) {
    // 按住滑动选择：长按弹出菜单后手指不用松开，滑到某一项上松手即执行；松手时不在菜单上则菜单保留，可再点选
    var menuOpen by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf<String?>(null) }
    val itemRects = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>() }
    val rowCoords = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val menuHaptics = rememberHaptics()
    val slideModifier = if (menu.isNullOrEmpty()) Modifier else Modifier
        .onGloballyPositioned { rowCoords[0] = it }
        .pointerInput(menu) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (!menuOpen) continue
                    val change = event.changes.firstOrNull() ?: continue
                    val attached = rowCoords[0]?.takeIf { it.isAttached }
                    val root = attached?.localToRoot(change.position) ?: change.position
                    if (change.pressed) {
                        // 菜单打开期间吃掉移动，列表不会跟着滚、也不会触发左滑删除
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                        val hit = menu.firstOrNull { itemRects[it.id]?.contains(root) == true }?.id
                        if (hit != hovered) {
                            hovered = hit
                            if (hit != null) menuHaptics.tick(HapticArea.MENUS)
                        }
                    } else {
                        val picked = menu.firstOrNull { it.id == hovered }
                        hovered = null
                        if (picked != null) {
                            menuOpen = false
                            event.changes.forEach { it.consume() }
                            menuHaptics.click(HapticArea.MENUS)
                            picked.run()
                        }
                    }
                }
            }
        }
    Box(slideModifier) {
    if (!menu.isNullOrEmpty()) {
        OlbyineDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false; hovered = null }) {
            menu.forEach { action ->
                Box(Modifier.onGloballyPositioned { itemRects[action.id] = it.boundsInRoot() }) {
                    GlassMenuItem(
                        action.label,
                        { menuOpen = false; hovered = null; action.run() },
                        icon = action.icon,
                        destructive = action.destructive,
                        hovered = hovered == action.id,
                    )
                }
            }
        }
    }
    QueueRowContent(track, index, current, played, playing, onClick, onRemove,
        if (!menu.isNullOrEmpty()) ({ menuHaptics.heavy(HapticArea.MENUS); menuOpen = true }) else onLongPress,
        modifier, queueInk, inkLight, dragHandle)
    }
}

internal class QueueMenuAction(
    val id: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val destructive: Boolean = false,
    val run: () -> Unit,
)

@Composable
private fun queueMenuActions(track: Track, current: Boolean, actions: QueueItemActions, onRemove: () -> Unit): List<QueueMenuAction> {
    val latestRemove by androidx.compose.runtime.rememberUpdatedState(onRemove)
    return remember(track, current, actions) {
        val ncm = track.id.startsWith("ncm:")
        val sc = track.id.startsWith("sc:")
        buildList {
            if (!current) add(QueueMenuAction("next", "下一首播放", Icons.AutoMirrored.Rounded.PlaylistPlay) { actions.playNext(track) })
            add(QueueMenuAction("playlist", "收藏到歌单", Icons.AutoMirrored.Rounded.PlaylistAdd) { actions.addToPlaylist(track) })
            if ((ncm || sc) && actions.comments != null) add(QueueMenuAction("comments", "评论", Icons.Rounded.ChatBubbleOutline) { actions.comments.invoke(track) })
            add(QueueMenuAction("share", "分享", Icons.Rounded.Share) { actions.share(track) })
            actions.artist?.let { artist -> add(QueueMenuAction("artist", "打开歌手页", Icons.Rounded.Person) { artist(track) }) }
            if (!sc) actions.album?.let { album -> add(QueueMenuAction("album", "打开专辑页", Icons.Rounded.Album) { album(track) }) }
            if (ncm) actions.mv?.let { mv -> add(QueueMenuAction("mv", "查看 MV", Icons.Rounded.OndemandVideo) { mv(track) }) }
            if (!current) add(QueueMenuAction("remove", "从播放列表删除", Icons.Rounded.DeleteOutline, destructive = true) { latestRemove() })
        }
    }
}

@Composable
private fun QueueRowContent(
    track: Track,
    index: Int,
    current: Boolean,
    played: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier,
    queueInk: Color,
    inkLight: Boolean,
    dragHandle: Modifier? = null,
) {
    val queueShadow = remember(inkLight) { queueSoftHalo(inkLight) }
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (current) ink.copy(alpha = .10f) else Color.Transparent)
            .combinedClickable(onLongClick = onLongPress, onClick = onClick)
            .padding(start = 10.dp, top = 8.dp, bottom = 8.dp)
            .graphicsLayer { alpha = if (played) .5f else 1f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (current) 54.dp else 46.dp)) {
            TrackArtwork(track, Modifier.fillMaxSize(), 12.dp)
            if (current) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .38f)), contentAlignment = Alignment.Center) {
                    EqualizerBars(playing, Color.White, Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (current) {
                Text("正在播放", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                color = ink,
            )
            Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall.copy(shadow = queueShadow), color = queueInk)
        }
        Text(
            formatDuration(track.durationMs),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum", shadow = queueShadow),
            color = queueInk,
        )
        if (!current) {
            GhostIconButton(Icons.Rounded.Close, "从队列移除", onRemove, size = 40.dp, iconSize = 18.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (dragHandle == null) {
            Spacer(Modifier.width(14.dp))
        }
        if (dragHandle != null) {
            // 按住右侧把手上下拖动即可调整顺序
            Box(
                dragHandle.size(width = 36.dp, height = 44.dp).padding(end = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = "拖动调整顺序",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

internal fun androidx.compose.ui.graphics.Color.luminance(): Float =
    0.299f * red + 0.587f * green + 0.114f * blue

internal fun queueCoverIsLight(colors: List<Int>): Boolean {
    if (colors.isEmpty()) return false
    var sum = 0f
    colors.forEach { argb ->
        sum += (0.299f * android.graphics.Color.red(argb) + 0.587f * android.graphics.Color.green(argb) + 0.114f * android.graphics.Color.blue(argb)) / 255f
    }
    return sum / colors.size > 0.5f
}

internal fun queueInk(colors: List<Int>): androidx.compose.ui.graphics.Color =
    if (queueCoverIsLight(colors)) {
        androidx.compose.ui.graphics.Color(0xFF0A3D1C)
    } else {
        androidx.compose.ui.graphics.Color(0xFFB7F5BC)
    }

internal fun queueInkHalo(colors: List<Int>): androidx.compose.ui.graphics.Shadow =
    queueInkHaloFor(queueCoverIsLight(colors))

/** 很轻的文字光晕：深色面板下给浅色字一圈淡黑，浅色面板下不加，避免发灰。 */
private fun queueSoftHalo(darkPanel: Boolean): androidx.compose.ui.graphics.Shadow =
    if (darkPanel) androidx.compose.ui.graphics.Shadow(color = Color.Black.copy(alpha = .35f), blurRadius = 6f)
    else androidx.compose.ui.graphics.Shadow.None

internal fun queueInkHaloFor(light: Boolean): androidx.compose.ui.graphics.Shadow =
    androidx.compose.ui.graphics.Shadow(
        color = if (light) androidx.compose.ui.graphics.Color(1f, 1f, 1f, 0.75f)
        else androidx.compose.ui.graphics.Color(0f, 0f, 0f, 0.85f),
        offset = androidx.compose.ui.geometry.Offset(0f, 0.5f),
        blurRadius = 7f,
    )
