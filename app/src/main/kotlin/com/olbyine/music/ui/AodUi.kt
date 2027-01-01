package com.olbyine.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AodInk = Color(0xFFE8E8E8)
private val AodDim = Color(0xFF8A8A8A)

/**
 * 息屏显示的画面：纯黑底，只点亮文字和图标（OLED 上黑色像素不发光）。
 * 内容每半分钟换个位置轻轻挪一点，避免烧屏。
 * 点按钮控制播放；长按任意处弹出播放列表 / 歌单；双击空白处离开。
 */
@Composable
internal fun AodScreen(onWake: () -> Unit, onIdle: (Boolean) -> Unit, onPanel: (Boolean) -> Unit) {
    val m = rememberLockModel()
    val context = LocalContext.current
    var panel by remember { mutableStateOf(false) }
    val wake by rememberUpdatedState(onWake)
    LaunchedEffect(panel) { onPanel(panel) }
    BackHandler(panel) { panel = false }

    // 暂停超过 5 分钟就不再强制常亮，交给系统熄屏
    LaunchedEffect(m.playing) {
        onIdle(false)
        if (!m.playing) {
            delay(5 * 60_000L)
            onIdle(true)
        }
    }

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000L - value % 1_000L)
        }
    }
    val battery by produceState(-1) {
        while (true) {
            val intent = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            value = if (level >= 0 && scale > 0) level * 100 / scale else -1
            delay(60_000L)
        }
    }
    // 只在换行时才更新（原来每 250ms 让整个息屏界面重组一次）
    val lyricIndex by produceState(-1, m.playback, m.lyrics, m.hasLyrics, m.settings.lyricOffsetMs) {
        while (true) {
            value = if (m.hasLyrics) m.lyrics.lineIndexAt(m.playback.estimatedPosition() + m.settings.lyricOffsetMs) else -1
            if (!m.playback.isPlaying) break
            delay(250L)
        }
    }
    val lyric = m.lyrics.lines.getOrNull(lyricIndex)

    // 防烧屏：每 30 秒随机挪动 ±14dp
    val density = LocalDensity.current
    var shiftX by remember { mutableIntStateOf(0) }
    var shiftY by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val range = with(density) { 14.dp.roundToPx() }
        val random = java.util.Random()
        while (true) {
            delay(30_000L)
            shiftX = random.nextInt(range * 2 + 1) - range
            shiftY = random.nextInt(range * 2 + 1) - range
        }
    }
    val shift by animateIntOffsetAsState(IntOffset(shiftX, shiftY), tween(4_000), label = "aod-shift")

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { wake() },
                    onLongPress = { panel = true },
                )
            },
    ) {
        Column(
            Modifier.align(Alignment.Center).offset { shift }.padding(horizontal = 32.dp).widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val is24 = android.text.format.DateFormat.is24HourFormat(context)
            Text(
                SimpleDateFormat(if (is24) "HH:mm" else "h:mm", Locale.CHINA).format(Date(now)),
                color = AodInk, fontSize = 76.sp, fontWeight = FontWeight.Light, letterSpacing = 2.sp,
            )
            Text(
                SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(now)) + if (battery >= 0) "  ·  $battery%" else "",
                color = AodDim, fontSize = 15.sp,
            )
            Spacer(Modifier.height(48.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val cover = m.cover
                if (cover != null) {
                    // 封面压暗、降饱和：既认得出是哪首，又不会在黑底上亮成一大块
                    Image(
                        cover, null,
                        Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).alpha(.62f),
                        contentScale = ContentScale.Crop,
                        colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.45f) }),
                    )
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.widthIn(max = 280.dp)) {
                    Text(m.title.ifBlank { "未在播放" }, color = AodInk, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (m.artist.isNotBlank()) Text(m.artist, color = AodDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(22.dp))
            Box(Modifier.height(52.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val text = lyric?.text.orEmpty()
                if (text.isNotBlank()) {
                    Text(text, color = AodInk.copy(alpha = .72f), fontSize = 16.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                AodButton(Icons.Rounded.SkipPrevious, "上一首", 46) { m.previous() }
                AodButton(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (m.playing) "暂停" else "播放", 60) { m.toggle() }
                AodButton(Icons.Rounded.SkipNext, "下一首", 46) { m.next() }
            }
            Spacer(Modifier.height(26.dp))
            Text("长按查看歌单和播放列表 · 双击空白处离开", color = AodDim.copy(alpha = .55f), fontSize = 11.sp)
        }

        AnimatedVisibility(panel, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f))
                    .clickable(remember { MutableInteractionSource() }, null) { panel = false },
            )
        }
        AnimatedVisibility(
            panel,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(240)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(160)),
        ) {
            AodPanel(m, onDone = { panel = false })
        }
    }
}

@Composable
private fun AodButton(icon: ImageVector, label: String, sizeDp: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape).border(1.dp, AodDim.copy(alpha = .5f), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = AodInk, modifier = Modifier.size((sizeDp * .5f).dp))
    }
}

/** 长按弹出：播放列表（当前队列）和歌单两页，点一下就播。 */
@Composable
private fun AodPanel(m: LockModel, onDone: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val playlists by m.app.musicLibrary.playlists.collectAsState()
    val tracks by m.app.musicLibrary.tracks.collectAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight(.62f)
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(Color(0xFF0E0E0E))
            .clickable(remember { MutableInteractionSource() }, null) {}
            .navigationBarsPadding()
            .padding(top = 14.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("播放列表", "歌单").forEachIndexed { index, label ->
                val selected = tab == index
                Box(
                    Modifier.glassPlate(if (selected) AodInk.copy(alpha = .14f) else Color.Transparent, shape = CircleShape, live = false)
                        .border(1.dp, AodDim.copy(alpha = if (selected) .0f else .35f), CircleShape)
                        .clickable { tab = index }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                ) { Text(label, color = if (selected) AodInk else AodDim, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (tab == 0) {
            val queue = m.playback.queueMeta
            val current = m.playback.currentIndex
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
            if (queue.isEmpty()) AodEmpty("播放列表是空的")
            else LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth(), state = listState) {
                itemsIndexed(queue) { index, item ->
                    AodRow(
                        title = item.title ?: "未知歌曲",
                        subtitle = item.artist.orEmpty(),
                        active = index == current,
                    ) {
                        m.app.playback.playQueueIndex(index)
                        onDone()
                    }
                }
            }
        } else {
            val favorites = remember(tracks) { tracks.filter { it.favorite } }
            val byId = remember(tracks) { tracks.associateBy { it.id } }
            val entries = remember(playlists, favorites) {
                buildList {
                    if (favorites.isNotEmpty()) add(Triple("我喜欢", favorites.size, "__favorites__"))
                    playlists.forEach { add(Triple(it.name, it.trackIds.size, it.id)) }
                }
            }
            if (entries.isEmpty()) AodEmpty("还没有歌单")
            else LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxWidth()) {
                itemsIndexed(entries) { _, (name, count, id) ->
                    AodRow(title = name, subtitle = "$count 首", active = false) {
                        val list = if (id == "__favorites__") favorites
                        else playlists.firstOrNull { it.id == id }?.trackIds?.mapNotNull(byId::get).orEmpty()
                        if (list.isNotEmpty()) m.app.playback.playQueue(list, 0)
                        onDone()
                    }
                }
            }
        }
    }
}

@Composable
private fun AodRow(title: String, subtitle: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (active) AodInk else Color.Transparent))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (active) AodInk else AodInk.copy(alpha = .82f), fontSize = 15.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = AodDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AodEmpty(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = AodDim, fontSize = 14.sp)
    }
}
