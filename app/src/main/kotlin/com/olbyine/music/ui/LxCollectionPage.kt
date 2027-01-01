package com.olbyine.music.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileDownloadDone
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.KuwoSong
import com.olbyine.music.SortKeys
import kotlinx.coroutines.launch
import java.util.Locale

/** 洛雪歌曲的扩展操作：评论、歌手页、专辑页和下载都先在网易云里找到对应的那首歌 */
internal class LxSongActions(
    val comments: (KuwoSong) -> Unit,
    val artist: (KuwoSong) -> Unit,
    val album: (KuwoSong) -> Unit,
    val showcase: (KuwoSong) -> Unit,
    val download: (KuwoSong) -> Unit,
    val downloadMany: (List<KuwoSong>) -> Unit,
    /** 整个歌单：先选音质再下 */
    val downloadAll: (String, List<KuwoSong>) -> Unit,
    /** 列表没带封面的酷我歌曲，显示到它时再查 */
    val cover: suspend (KuwoSong) -> String?,
)

internal val LocalLxSongActions = staticCompositionLocalOf<LxSongActions?> { null }

internal fun KuwoSong.filterSong(): FilterSong = FilterSong(
    key = mediaId,
    title = title,
    artists = PlaylistFilter.splitArtists(artist),
    ncmId = id.takeIf { source == "wy" && isMatched },
)

/** 歌单里的一行：排序、筛选之后仍记得自己在原歌单里的位置，移出歌单时按这个位置删 */
internal class LxRow(val index: Int, val song: KuwoSong)

internal fun lxRows(songs: List<KuwoSong>, query: String, filter: String?, sort: OnlinePlaylistSort, descending: Boolean): List<LxRow> {
    val q = query.trim()
    val rows = PlaylistFilter.apply(songs.mapIndexed(::LxRow), filter) { it.song.filterSong() }
        .filter { row ->
            q.isEmpty() || row.song.title.contains(q, true) || row.song.artist.contains(q, true) || row.song.album.contains(q, true)
        }
    val sorted = when (sort) {
        OnlinePlaylistSort.DEFAULT -> rows
        OnlinePlaylistSort.DURATION -> rows.sortedBy { it.song.durationMs }
        OnlinePlaylistSort.TITLE -> rows.sortedBy { SortKeys.of(it.song.title) }
        OnlinePlaylistSort.ARTIST -> rows.sortedBy { SortKeys.of(it.song.artist) }
        OnlinePlaylistSort.ALBUM -> rows.sortedBy { SortKeys.of(it.song.album) }
    }
    return if (descending) sorted.reversed() else sorted
}

/** 单曲链接：哪个平台的歌就给哪个平台的链接；没匹配上的没有链接 */
internal fun lxSongLink(song: KuwoSong): String? {
    if (!song.isMatched) return null
    val info = com.olbyine.music.data.LxSongRef.unpack(song)
    return when (song.source) {
        "wy" -> "https://music.163.com/#/song?id=${song.id}"
        "kw" -> "https://www.kuwo.cn/play_detail/${song.id}"
        "kg" -> info?.let { "https://www.kugou.com/song/#hash=${it.optString("hash")}&album_id=${it.optString("albumId")}" }
        "tx" -> info?.let { "https://y.qq.com/n/ryqq/songDetail/${it.optString("songmid")}" }
        "mg" -> info?.let { "https://music.migu.cn/v3/music/song/${it.optString("copyrightId")}" }
        else -> null
    }
}

internal fun shareLxSong(context: android.content.Context, song: KuwoSong) {
    val link = lxSongLink(song) ?: return
    val artist = song.artist.takeIf(String::isNotBlank)?.let { " - $it" }.orEmpty()
    shareLxText(context, song.title, "分享单曲《${song.title}》$artist：$link", "分享单曲")
}

/** 在线歌单、榜单的链接；自己的歌单没有网页，返回 null，改为分享 .lxmc 文件 */
internal fun lxCollectionLink(key: String): String? = when {
    key.startsWith("kw:PLAYLIST:") -> "https://www.kuwo.cn/playlist_detail/${key.substringAfterLast(':')}"
    key.startsWith("kw:PLAYLIST@kg:") -> "https://www.kugou.com/yy/special/single/${key.substringAfterLast(':')}.html"
    key.startsWith("kw:PLAYLIST@tx:") -> "https://y.qq.com/n/ryqq/playlist/${key.substringAfterLast(':')}"
    key.startsWith("kw:PLAYLIST@wy:") -> "https://music.163.com/#/playlist?id=${key.substringAfterLast(':')}"
    key.startsWith("kw:PLAYLIST@mg:") -> "https://music.migu.cn/v3/music/playlist/${key.substringAfterLast(':')}"
    key.startsWith("kw:BOARD:") -> "https://www.kuwo.cn/rankList"
    else -> null
}

private fun shareLxText(context: android.content.Context, subject: String, text: String, title: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
        .putExtra(android.content.Intent.EXTRA_SUBJECT, subject)
    if (context.packageManager.queryIntentActivities(send, 0).isEmpty()) {
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText(subject, text))
        notice(context, "没有可分享的应用，链接已复制")
        return
    }
    runCatching { context.startActivity(android.content.Intent.createChooser(send, title)) }
        .onFailure { notice(context, "暂时无法打开分享") }
}

/** 洛雪的歌单、榜单页：功能和网易云歌单页对齐 */
@Composable
internal fun LxCollectionPage(
    pageKey: String,
    title: String,
    coverUrl: String?,
    description: String,
    songs: List<KuwoSong>,
    localMatches: Map<String, String>,
    loading: Boolean,
    message: String?,
    bottomPadding: Dp,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlay: (List<KuwoSong>, Int, Boolean) -> Unit,
    onResume: () -> Unit,
    onSaveLocal: () -> Unit,
    onShareFile: () -> Unit,
    savedIds: Set<Long>,
    onLongPressSong: (Int, KuwoSong) -> Unit,
    onRetryMatches: (() -> Unit)?,
    matching: String?,
    onPlayNextMany: (List<KuwoSong>) -> Unit,
    onSaveMany: (List<KuwoSong>) -> Unit,
    onRemoveMany: ((List<Int>) -> Unit)?,
    revealTrackId: String?,
    onRevealed: () -> Unit,
) {
    val board = pageKey.startsWith("kw:BOARD:")
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable(pageKey) { mutableStateOf("") }
    var sortMode by rememberSaveable(pageKey) { mutableStateOf(OnlinePlaylistSort.DEFAULT) }
    var sortDesc by rememberSaveable(pageKey) { mutableStateOf(false) }
    var songFilter by rememberSaveable(pageKey) { mutableStateOf<String?>(null) }
    var filterSheet by remember(pageKey) { mutableStateOf(false) }
    val filterRevision = rememberFilterRevision(songFilter)
    val rows = remember(songs, query, sortMode, sortDesc, songFilter, filterRevision) { lxRows(songs, query, songFilter, sortMode, sortDesc) }
    val shown = remember(rows) { rows.map { it.song } }
    if (filterSheet) {
        val pool = remember(songs) { songs.map { it.filterSong() } }
        PlaylistFilterSheet(pool, songFilter, onPick = { songFilter = it; filterSheet = false }, onDismiss = { filterSheet = false })
    }

    // 多选按原歌单里的位置记，歌单里可能有重复或没匹配上的歌
    var selecting by remember(pageKey) { mutableStateOf(false) }
    val chosen = remember(pageKey) { mutableStateListOf<Int>() }
    var removeConfirm by remember(pageKey) { mutableStateOf(false) }
    LaunchedEffect(songs.size) { chosen.removeAll { it >= songs.size } }
    DisposableEffect(selecting) {
        NcmSelection.active = selecting
        onDispose { if (selecting) NcmSelection.active = false }
    }
    val stopSelecting = { selecting = false; chosen.clear() }
    val startSelection: () -> Unit = remember(pageKey) { { selecting = true; chosen.clear() } }
    androidx.activity.compose.BackHandler(enabled = selecting) { stopSelecting() }
    // 移出歌单要对着原位置删；播放、收藏、下载按屏幕上看到的顺序
    val picked = { rows.filter { it.index in chosen }.map { it.song } }

    val playable: (KuwoSong) -> Boolean = { it.isMatched || it.mediaId in localMatches }
    val firstPlayable = remember(shown, localMatches) { shown.indexOfFirst(playable) }
    val localCount = remember(songs, localMatches) { songs.count { it.mediaId in localMatches } }
    val lxActions = LocalLxSongActions.current

    val listState = rememberLazyListState()
    val songKeys = remember(shown) { stableSongKeys(shown.map { it.storageId }) }
    val slide = rememberSortSlide(listState, Triple(sortMode, sortDesc, songFilter), songKeys)

    // 从播放页「在歌单中定位」过来：歌曲读到以后滚到它那一行
    val revealOffset = with(LocalDensity.current) { 96.dp.roundToPx() }
    LaunchedEffect(revealTrackId, shown, loading) {
        val target = revealTrackId ?: return@LaunchedEffect
        val index = shown.indexOfFirst { it.mediaId == target }
        if (index < 0) {
            if (!loading) onRevealed()
            return@LaunchedEffect
        }
        listState.scrollToItem(1 + (if (message != null) 1 else 0) + index)
        listState.scrollBy(-revealOffset.toFloat())
        onRevealed()
    }

    CompositionLocalProvider(LocalSongSelection provides startSelection) {
        Box(Modifier.fillMaxSize()) {
            val listGlass = rememberGlassLayer()
            val toolbarSource = rememberCouiToolbarSource(selecting)
            // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
            Box(Modifier.fillMaxSize().glassLayer(listGlass).couiDockSource(toolbarSource).sharedRaster(listGlass, toolbarSource != null)) {
            LazyColumn(
                overscrollEffect = pageOverscroll(),
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = keyboardPadding(start = 12.dp, end = 12.dp, bottom = bottomPadding + 24.dp + 68.dp),
            ) {
                item(key = "head") {
                    val bleed = with(LocalDensity.current) { 12.dp.roundToPx() }
                    val heroGlass = rememberGlassLayer()
                    Box(
                        Modifier.fillMaxWidth().layout { measurable, constraints ->
                            val wide = constraints.maxWidth + bleed * 2
                            val placeable = measurable.measure(
                                Constraints(minWidth = wide, maxWidth = wide, minHeight = constraints.minHeight, maxHeight = constraints.maxHeight),
                            )
                            layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
                        },
                    ) {
                        val cover = coverUrl ?: songs.firstOrNull { it.coverUrl != null }?.coverUrl
                        Box(Modifier.matchParentSize().glassLayer(heroGlass).fadeOutBottom(.45f)) {
                            UrlImage(cover, Modifier.fillMaxSize().blur(40.dp).background(colors.surfaceContainerHighest))
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = .32f), colors.background.copy(alpha = .58f), colors.background.copy(alpha = .72f)),
                                    ),
                                ),
                            )
                        }
                        GlassFrom(heroGlass) {
                        Column(Modifier.statusBarsPadding().padding(horizontal = 20.dp)) {
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 38.dp, iconSize = 19.dp)
                                Spacer(Modifier.weight(1f))
                                PillButton(
                                    if (selecting) "完成" else "多选",
                                    { selecting = !selecting; chosen.clear() },
                                    icon = Icons.Rounded.DoneAll,
                                    style = if (selecting) PillStyle.FILLED else PillStyle.TONAL,
                                    enabled = songs.isNotEmpty(),
                                    height = 34.dp,
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val shape = RoundedCornerShape(20.dp)
                                UrlImage(cover, Modifier.size(112.dp).clip(shape).background(colors.surfaceContainerHighest)) {
                                    Box(Modifier.size(112.dp).clip(shape).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                                        StyledIcon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(34.dp), tint = colors.onSurfaceVariant)
                                    }
                                }
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    if (vendorSettings()) Badge(if (board) "榜单" else "歌单", color = colors.primary, filled = true)
                                    else Text(
                                        if (board) "榜单" else "歌单",
                                        Modifier.clip(RoundedCornerShape(6.dp)).background(colors.primary).padding(horizontal = 6.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onPrimary,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        listOf(
                                            if (songs.isEmpty() && loading) "正在读取" else "${songs.size} 首",
                                            "本地已有 $localCount 首",
                                            description,
                                        ).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val playRow: @Composable () -> Unit = {
                                    PillButton(
                                        "播放", { haptics.click(HapticArea.PLAYBACK); onPlay(shown, firstPlayable.coerceAtLeast(0), false) },
                                        icon = Icons.Rounded.PlayArrow, enabled = firstPlayable >= 0,
                                    )
                                    PillButton(
                                        "随机", { haptics.click(HapticArea.PLAYBACK); onPlay(shown, 0, true) },
                                        icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL, enabled = firstPlayable >= 0,
                                    )
                                    if (lxActions != null) PillButton(
                                        "下载", { lxActions.downloadAll(title, shown) },
                                        icon = Icons.Rounded.FileDownload, style = PillStyle.TONAL, enabled = shown.isNotEmpty(),
                                    )
                                }
                                val sortControl: @Composable () -> Unit = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OnlineSortPill(sortMode, sortDesc) { mode ->
                                            if (mode == sortMode) sortDesc = !sortDesc else {
                                                sortMode = mode
                                                sortDesc = false
                                            }
                                        }
                                        GhostIconButton(
                                            Icons.Rounded.FilterList,
                                            songFilter?.let { "筛选中：${PlaylistFilter.label(it)}" } ?: "筛选歌曲",
                                            { filterSheet = true },
                                            tint = if (songFilter != null) controlAccent() else colors.onSurface,
                                            glass = true,
                                        )
                                    }
                                }
                                val tools: @Composable () -> Unit = { ButtonGroup(8.dp) {
                                    GhostIconButton(Icons.Rounded.Share, "分享", {
                                        val link = lxCollectionLink(pageKey)
                                        val label = if (board) "榜单" else "歌单"
                                        if (link == null) onShareFile() else shareLxText(context, title, "分享$label《$title》：$link", "分享$label")
                                    }, glass = true)
                                    GhostIconButton(Icons.Rounded.LibraryAdd, "存为本地歌单", onSaveLocal, enabled = localCount > 0, glass = true)
                                } }
                                if (maxWidth >= 500.dp) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        playRow()
                                        Spacer(Modifier.weight(1f))
                                        sortControl()
                                        tools()
                                    }
                                } else {
                                    Column(Modifier.fillMaxWidth()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { playRow() }
                                        Spacer(Modifier.height(8.dp))
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            sortControl()
                                            Spacer(Modifier.weight(1f))
                                            tools()
                                        }
                                    }
                                }
                            }
                            if (onRetryMatches != null) {
                                Spacer(Modifier.height(8.dp))
                                PillButton("重新匹配", onRetryMatches, icon = Icons.Rounded.Restore, style = PillStyle.TONAL, enabled = matching == null)
                            }
                            if (matching != null) {
                                Text(matching, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            if (songs.size > 8) {
                                Spacer(Modifier.height(12.dp))
                                OlbyineSearchField(query, { query = it }, if (board) "在榜单中搜索" else "在歌单中搜索", Modifier.fillMaxWidth())
                            }
                            val resumePoint = LocalCollectionResume.current?.invoke(pageKey)
                            if (resumePoint != null && songs.isNotEmpty() && LocalActiveCollection.current != pageKey) {
                                Spacer(Modifier.height(10.dp))
                                CollectionResumeRow(resumePoint) {
                                    haptics.click(HapticArea.PLAYBACK)
                                    onResume()
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        }
                    }
                }
                if (message != null) item(key = "message") {
                    Text(message, itemMotion().padding(12.dp), color = colors.error)
                }
                if (loading && songs.isEmpty()) skeletonRows(10)
                if (songs.isNotEmpty() && rows.isEmpty()) item(key = "nothing") {
                    Text("没有符合条件的歌曲", itemMotion().padding(16.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                items(rows.size, key = { songKeys[it] }) { position ->
                    val row = rows[position]
                    val song = row.song
                    val local = localMatches[song.mediaId]
                    KuwoSongRow(
                        song = song,
                        current = currentTrackId != null && (currentTrackId == song.mediaId || currentTrackId == local),
                        modifier = itemMotion().sortSlide(slide, songKeys[position]),
                        playing = isPlaying,
                        // 排过序或筛选后名次仍是榜单上的名次
                        rank = if (board) row.index + 1 else null,
                        local = local != null,
                        savedIds = savedIds,
                        selecting = selecting,
                        picked = row.index in chosen,
                        onClick = {
                            if (selecting) {
                                if (!chosen.remove(row.index)) chosen += row.index
                            } else {
                                haptics.click(HapticArea.PLAYBACK)
                                onPlay(shown, position, false)
                            }
                        },
                        onLongClick = if (selecting) null else ({ onLongPressSong(row.index, song) }),
                    )
                }
                if (loading && songs.isNotEmpty()) item(key = "more") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) { OlbyineSpinner() }
                }
            }
            }

            GlassFrom(listGlass) {
            val showTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 || listState.firstVisibleItemScrollOffset > 240 } }
            AnimatedVisibility(
                visible = showTop && !selecting,
                enter = fadeIn() + scaleIn(initialScale = .8f),
                exit = fadeOut() + scaleOut(targetScale = .8f),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomPadding + 14.dp),
            ) {
                Box(
                    Modifier.size(44.dp).glassPlate(colors.surfaceContainerHigh.copy(alpha = .92f), shape = CircleShape)
                        .clickable { scope.launch { listState.animateScrollToItem(0) } },
                    contentAlignment = Alignment.Center,
                ) { StyledIcon(Icons.Rounded.KeyboardArrowUp, "回到顶部", Modifier.size(22.dp), tint = colors.onSurfaceVariant) }
            }
            val currentAt = remember(shown, currentTrackId, localMatches, message) {
                if (currentTrackId == null) -1
                else shown.indexOfFirst { it.mediaId == currentTrackId || localMatches[it.mediaId] == currentTrackId }
                    .let { if (it < 0) -1 else it + 1 + (if (message != null) 1 else 0) }
            }
            LocateCurrentButton(
                listState, currentAt,
                Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomPadding + 66.dp), enabled = !selecting,
            )
            AnimatedVisibility(
                visible = selecting,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                SongSelectionBar(
                    toolbarSource = toolbarSource,
                    count = chosen.size,
                    total = rows.size,
                    removable = onRemoveMany != null,
                    downloadable = lxActions != null,
                    onSelectAll = {
                        val all = chosen.size == rows.size
                        chosen.clear()
                        if (!all) chosen.addAll(rows.map { it.index })
                    },
                    onClose = stopSelecting,
                    onPlayNext = {
                        val ready = picked().filter { it.isMatched }
                        if (ready.isNotEmpty()) { onPlayNextMany(ready); stopSelecting() }
                    },
                    onSave = {
                        val ready = picked().filter { it.isMatched }
                        if (ready.isNotEmpty()) { onSaveMany(ready); stopSelecting() }
                    },
                    onDownload = {
                        val wanted = picked()
                        if (wanted.isNotEmpty()) { lxActions?.downloadMany?.invoke(wanted); stopSelecting() }
                    },
                    onRemove = { if (chosen.isNotEmpty()) removeConfirm = true },
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp),
                )
            }
            }
        }
    }
    if (removeConfirm && onRemoveMany != null) {
        val indices = chosen.filter { it < songs.size }
        ConfirmDialog(
            title = "从歌单移出？",
            message = "选中的 ${indices.size} 首歌会从「$title」里移出，歌曲本身不受影响。",
            confirmLabel = "移出",
            onConfirm = {
                onRemoveMany(indices)
                stopSelecting()
            },
            onDismiss = { removeConfirm = false },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun KuwoSongRow(
    song: KuwoSong,
    current: Boolean,
    modifier: Modifier = Modifier,
    playing: Boolean = LocalIsPlaying.current(),
    rank: Int? = null,
    local: Boolean = false,
    savedIds: Set<Long> = emptySet(),
    selecting: Boolean = false,
    picked: Boolean = false,
    /** 聚合搜索时标出这首歌来自哪个音乐源 */
    sourceLabel: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val quick = tween<Color>(OlbyineTokens.Motion.standardMs)
    val highlight by animateColorAsState(if (current) colors.primary.copy(alpha = .08f) else Color.Transparent, quick, label = "row-current")
    val titleColor by animateColorAsState(if (current) colors.primary else colors.onSurface, quick, label = "row-title")
    val dim by animateFloatAsState(if (song.isMatched || local) 1f else .42f, tween(OlbyineTokens.Motion.standardMs), label = "row-playable")
    // 窄屏放不下单独一列时长，挪到歌手前面
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 480
    val duration = formatKuwoDuration(song.durationMs)
    LibraryListRow(
        modifier.fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selecting && picked) controlAccent().copy(alpha = .18f) else highlight)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        PaddingValues(start = 8.dp, top = 6.dp, bottom = 6.dp),
    ) {
        if (rank != null) {
            Text(
                rank.toString(),
                Modifier.width(if (rank > 99) 34.dp else 28.dp),
                style = MaterialTheme.typography.titleMedium,
                color = if (current) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box(Modifier.size(48.dp).alpha(dim)) {
            val lookup = LocalLxSongActions.current
            val cover by androidx.compose.runtime.produceState(song.coverUrl, song) {
                value = song.coverUrl
                if (song.coverUrl == null && song.isMatched && song.source == "kw") value = lookup?.cover?.invoke(song)
            }
            UrlImage(cover, Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest))
            PlayingCoverScrim(current, playing, 10.dp, barSize = 15.dp)
            PopIn(selecting, Modifier.fillMaxSize()) { SelectionCover(picked, Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).alpha(dim)) {
            Text(song.title, style = libraryTitleStyle(), color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val badge = when {
                    local -> "本地"
                    song.isMatched -> null
                    song.matchFailure == "request_failed" -> "请求失败"
                    else -> "未匹配"
                }
                if (badge != null) {
                    if (local) Badge(badge, color = colors.primary, filled = true) else Badge(badge, filled = true)
                    Spacer(Modifier.width(5.dp))
                }
                if (!sourceLabel.isNullOrBlank()) {
                    Badge(sourceLabel)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    listOf(if (narrow && song.durationMs > 0) duration else "", song.artist, song.album).filter(String::isNotBlank).joinToString(" · "),
                    style = librarySummaryStyle(),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!narrow) {
            Spacer(Modifier.width(8.dp))
            Text(duration, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant.copy(alpha = .8f))
        }
        val lx = LocalLxSongActions.current
        if (!song.isMatched && !local) {
            LocalSearchSoundCloud.current?.let { search ->
                GhostIconButton(
                    Icons.Rounded.TravelExplore, "在 SoundCloud 搜索音源", { search("${song.title} ${song.artist}".trim()) },
                    size = 40.dp, iconSize = 19.dp, tint = colors.primary,
                )
            }
        }
        if (lx != null) {
            GhostIconButton(Icons.Rounded.ChatBubbleOutline, "评论", { lx.comments(song) }, size = 40.dp, iconSize = 19.dp, tint = colors.onSurfaceVariant)
        }
        val actions = LocalTrackActions.current
        if (actions == null || !song.isMatched) {
            DownloadMark(song)
            return@LibraryListRow
        }
        val track = remember(song) { song.toTrack() }
        GhostIconButton(
            Icons.AutoMirrored.Rounded.PlaylistPlay, "下一首播放",
            { haptics.tick(HapticArea.MENUS); actions.playNext(track) },
            size = 40.dp, iconSize = 19.dp, tint = colors.onSurfaceVariant,
        )
        DownloadMark(song)
        val toggle = LocalLxFavoriteToggle.current
        HeartWithMenu(
            track = { track },
            liked = song.storageId in savedIds,
            onToggle = { toggle?.invoke(song) ?: actions.addToPlaylist(track) },
            iconSize = 20.dp,
            minSize = 40.dp,
            onOpenArtist = if (lx != null && song.artist.isNotBlank()) ({ lx.artist(song) }) else null,
            onOpenAlbum = if (lx != null) ({ lx.album(song) }) else null,
            onDownload = if (lx != null) ({ lx.download(song) }) else null,
            onShare = { shareLxSong(context, song) },
        )
    }
}

/** 正在下载的进度圈，下完变成对勾 */
@Composable
private fun DownloadMark(song: KuwoSong) {
    val download = LocalNeteaseDownloads.current[song.downloadId]
    if (download?.done == true) {
        StyledIcon(Icons.Rounded.FileDownloadDone, "已下载", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    } else if (download != null && !download.failed) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            OlbyineRing(
                progress = { if (download.progress > 0f) download.progress else .05f },
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
        }
    }
}

private fun formatKuwoDuration(ms: Long): String {
    if (ms <= 0L) return "--:--"
    val total = ms / 1000
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}
