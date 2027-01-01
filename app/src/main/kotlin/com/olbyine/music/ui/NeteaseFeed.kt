package com.olbyine.music.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseEvent
import com.olbyine.music.data.NeteaseSong
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 网易云首页里哪些标签页要显示（「我的」固定显示）。 */
internal object NeteaseTabPrefs {
    private const val PREFS = "netease_tabs"
    private const val KEY = "hidden"
    private const val HEADER = "header_mode"
    private var loaded = false
    var hidden by mutableStateOf(emptySet<String>())
        private set

    /** 首页顶栏：always 常驻；scroll 滑动时显示、停下自动隐藏；direction 上滑隐藏、下滑显示。 */
    var headerMode by mutableStateOf("always")
        private set

    val HeaderModes = listOf("always" to "始终显示", "scroll" to "滑动时显示", "direction" to "上滑隐藏")

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        hidden = prefs.getStringSet(KEY, null)?.toSet().orEmpty()
        headerMode = prefs.getString(HEADER, "always") ?: "always"
    }

    fun setHeaderMode(context: Context, mode: String) {
        load(context)
        headerMode = mode
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(HEADER, mode).apply()
    }

    fun set(context: Context, tab: NeteaseTab, shown: Boolean) {
        load(context)
        hidden = if (shown) hidden - tab.name else hidden + tab.name
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, hidden).apply()
    }

    fun visible(): List<NeteaseTab> = NeteaseTab.entries.filter { it == NeteaseTab.MINE || it.name !in hidden }
}

@Composable
internal fun rememberNeteaseTabs(): List<NeteaseTab> {
    val context = LocalContext.current
    remember(context) { NeteaseTabPrefs.load(context.applicationContext) }
    return NeteaseTabPrefs.visible()
}

/** 设置页里的「网易云页面」开关。 */
@Composable
internal fun NeteaseTabSwitches() {
    val context = LocalContext.current.applicationContext
    remember(context) { NeteaseTabPrefs.load(context) }
    val hidden = NeteaseTabPrefs.hidden
    NeteaseTab.entries.filter { it != NeteaseTab.MINE }.forEachIndexed { index, tab ->
        if (index > 0) GroupDivider()
        SettingSwitch(tab.icon, tab.label, tab.hint, tab.name !in hidden) { NeteaseTabPrefs.set(context, tab, it) }
    }
}

private fun eventTime(ms: Long): String {
    if (ms <= 0) return ""
    val diff = System.currentTimeMillis() - ms
    val minute = 60_000L
    val hour = 60 * minute
    return when {
        diff < minute -> "刚刚"
        diff < hour -> "${diff / minute} 分钟前"
        diff < 24 * hour -> "${diff / hour} 小时前"
        else -> {
            val then = Calendar.getInstance().apply { timeInMillis = ms }
            val now = Calendar.getInstance()
            val pattern = if (then.get(Calendar.YEAR) == now.get(Calendar.YEAR)) "M月d日 HH:mm" else "yyyy年M月d日"
            SimpleDateFormat(pattern, Locale.CHINA).format(Date(ms))
        }
    }
}

@Composable
internal fun NeteaseRecent(
    client: NeteaseClient,
    signedIn: Boolean,
    bottomPadding: Dp,
    currentTrackId: String?,
    onLogin: () -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
) {
    if (!signedIn) {
        EmptyState(Icons.Rounded.History, "登录后查看最近播放", Modifier.fillMaxSize().padding(top = LocalNcmHomeTop.current), message = "最近播放来自网易云账号的播放记录") {
            PillButton("登录", onLogin)
        }
        return
    }
    val (recent, retry) = rememberLoad(Unit) { client.recentSongs() }
    val rows = recent.value.orEmpty()
    val songs = remember(rows) { rows.map { it.song } }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val currentAt = remember(rows, currentTrackId) {
        val at = rows.indexOfFirst { NeteaseSong.trackId(it.song.id) == currentTrackId }
        // 前面还有一排播放按钮，和每换一天多出来的日期标题
        if (at < 0) -1 else at + 1 + (0..at).count { it == 0 || dayLabel(rows[it].playedAt) != dayLabel(rows[it - 1].playedAt) }
    }
    PullRefresh(recent.loading, retry, LocalNcmHomeTop.current) {
    LocatableList(listState, currentAt, bottomPadding) {
    LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = LocalNcmHomeTop.current, bottom = bottomPadding + 24.dp)) {
        if (rows.isEmpty()) {
            if (recent.loading) skeletonRows(8)
            else item(key = "state") {
                if (recent.error != null) LoadingOrError(false, recent.error, retry, itemMotion())
                else Text("还没有播放记录", itemMotion().padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@LazyColumn
        }
        item(key = "actions") {
            Row(itemMotion().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("播放全部", { onPlay(songs, 0, false) }, icon = Icons.Rounded.PlayArrow)
                PillButton("随机", { onPlay(songs, 0, true) }, icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL)
                Spacer(Modifier.weight(1f))
                Text("${rows.size} 首", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        var lastDay = ""
        rows.forEachIndexed { index, row ->
            val day = dayLabel(row.playedAt)
            if (day != lastDay) {
                lastDay = day
                item(key = "day:$index:$day") { Overline(day, itemMotion().padding(start = 10.dp, top = 12.dp, bottom = 4.dp)) }
            }
            item(key = "r$index:${row.song.id}") {
                MotionItem { NeteaseSongRow(row.song, currentTrackId == NeteaseSong.trackId(row.song.id)) { onPlay(songs, index, false) } }
            }
        }
    }
    }
    }
}

private fun dayLabel(ms: Long): String {
    if (ms <= 0) return "更早"
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    fun sameDay(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    if (sameDay(then, today)) return "今天"
    val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (sameDay(then, yesterday)) return "昨天"
    val pattern = if (then.get(Calendar.YEAR) == today.get(Calendar.YEAR)) "M月d日" else "yyyy年M月d日"
    return SimpleDateFormat(pattern, Locale.CHINA).format(Date(ms))
}

@Composable
internal fun NeteaseEvents(
    client: NeteaseClient,
    signedIn: Boolean,
    bottomPadding: Dp,
    currentTrackId: String?,
    onLogin: () -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
) {
    if (!signedIn) {
        EmptyState(Icons.Rounded.DynamicFeed, "登录后查看好友动态", Modifier.fillMaxSize().padding(top = LocalNcmHomeTop.current), message = "这里显示你关注的人发的动态") {
            PillButton("登录", onLogin)
        }
        return
    }
    val events = remember { mutableStateListOf<NeteaseEvent>() }
    var cursor by remember { mutableStateOf(-1L) }
    var more by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val loadMore: () -> Unit = {
        if (!loading && more) {
            loading = true
            error = null
            scope.launch {
                try {
                    val (page, next, hasMore) = client.friendEvents(cursor)
                    events += page.filter { new -> events.none { it.id == new.id } }
                    cursor = next
                    more = hasMore && page.isNotEmpty()
                } catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    error = failure.message ?: "动态加载失败"
                }
                loading = false
            }
        }
    }
    LaunchedEffect(Unit) { if (events.isEmpty()) loadMore() }
    val refresh: () -> Unit = {
        if (!loading) {
            loading = true
            error = null
            scope.launch {
                try {
                    val (page, next, hasMore) = client.friendEvents(-1L)
                    events.clear()
                    events += page.distinctBy { it.id }
                    cursor = next
                    more = hasMore && page.isNotEmpty()
                } catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    error = failure.message ?: "动态加载失败"
                }
                loading = false
            }
        }
    }
    val reload: () -> Unit = {
        if (!loading) {
            events.clear()
            cursor = -1L
            more = true
            loadMore()
        }
    }
    val me = client.account.value?.userId
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(FeedFilter.ALL) }
    val privacyOverrides = remember { androidx.compose.runtime.mutableStateMapOf<Long, Int>() }
    var menuFor by remember { mutableStateOf<NeteaseEvent?>(null) }
    var composer by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<NeteaseEvent?>(null) }
    var fansOpen by remember { mutableStateOf(false) }
    // 上次打开动态页之后发过新动态的人，头像上加红点
    val feedPrefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("netease_feed", Context.MODE_PRIVATE)
    val seenBefore = remember { feedPrefs.getLong("seen", 0L) }
    LaunchedEffect(events.isNotEmpty()) { if (events.isNotEmpty()) feedPrefs.edit().putLong("seen", System.currentTimeMillis()).apply() }
    val newPosters = remember(events.size, seenBefore) {
        if (seenBefore <= 0L) emptySet() else events.filter { it.time > seenBefore && it.user.userId != me }.map { it.user.userId }.toSet()
    }
    // 动态里出现过的人和他们最新一条的时间，也放进顶栏
    val posters = remember(events.size) {
        events.filter { it.user.userId != me && it.user.userId > 0 }.groupBy { it.user.userId }
            .map { (_, list) -> list.maxBy { it.time }.let { it.user to it.time } }
    }
    val currentSongId = currentTrackId?.takeIf { it.startsWith("ncm:") }?.removePrefix("ncm:")?.toLongOrNull()
    val openProfile = LocalNeteaseProfile.current
    val push = LocalNcmPush.current
    val likedOverrides = remember { androidx.compose.runtime.mutableStateMapOf<Long, Boolean>() }
    var commentsFor by remember { mutableStateOf<NeteaseEvent?>(null) }
    var viewer by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    viewer?.let { (urls, index) -> ImageViewer(urls, index, onDismiss = { viewer = null }) }
    val context = androidx.compose.ui.platform.LocalContext.current
    commentsFor?.let { event ->
        NeteaseCommentsSheet(client, event.threadId, "${event.user.nickname} 的动态", onDismiss = { commentsFor = null })
    }
    menuFor?.let { event ->
        EventMenuSheet(
            client = client,
            event = event,
            mine = me != null && event.user.userId == me,
            privacy = privacyOverrides[event.id] ?: event.privacy,
            onDismiss = { menuFor = null },
            onDeleted = { events.removeAll { it.id == event.id } },
            onPrivacy = { privacyOverrides[event.id] = it },
            onEdit = { editing = event; composer = true },
        )
    }
    if (composer) {
        EventComposerSheet(
            client = client,
            currentSongId = currentSongId,
            editing = editing,
            onDismiss = { composer = false; editing = null },
            onPublished = reload,
        )
    }
    if (fansOpen) FansGroupSheet(client, onDismiss = { fansOpen = false }, onPictures = { urls, index -> viewer = urls to index })
    PullRefresh(loading, refresh, LocalNcmHomeTop.current) {
    LazyColumn(
        overscrollEffect = pageOverscroll(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = LocalNcmHomeTop.current, bottom = bottomPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "feed-header") {
            FeedHeader(
                client = client,
                newPosters = newPosters,
                posters = posters,
                filter = filter,
                onFilter = { filter = it },
                onCompose = { editing = null; composer = true },
                onFans = { fansOpen = true },
                onUser = { openProfile?.invoke(it) },
            )
        }
        if (events.isEmpty()) {
            if (loading || error == null) skeletonRows(6, avatar = true)
            else item(key = "state") { LoadingOrError(false, error, loadMore, itemMotion()) }
            return@LazyColumn
        }
        val shown = when (filter) {
            FeedFilter.ALL -> events.toList()
            FeedFilter.ARTIST -> events.filter { it.user.artist }
            FeedFilter.FRIEND -> events.filter { !it.user.artist }
        }
        if (shown.isEmpty()) item(key = "filter-empty") {
            LoadingOrError(loading, if (more) null else "没有${filter.label}的动态", loadMore, itemMotion())
        }
        itemsIndexed(shown, key = { _, it -> "ev${it.id}" }) { index, event ->
            if (index >= shown.size - 4) LaunchedEffect(events.size) { loadMore() }
            MotionItem {
                EventCard(
                    event = event,
                    current = event.song?.let { currentTrackId == NeteaseSong.trackId(it.id) } == true,
                    onUser = { openProfile?.invoke(event.user.userId) },
                    onSong = { song -> onPlay(listOf(song), 0, false) },
                    onCollection = { summary -> push?.invoke(NcmRoute.Collection(summary)) },
                    liked = likedOverrides[event.id] ?: event.liked,
                    onLike = {
                        val was = likedOverrides[event.id] ?: event.liked
                        likedOverrides[event.id] = !was
                        scope.launch {
                            runCatching { client.likeEvent(event.threadId, !was) }.onFailure { failure ->
                                if (failure is CancellationException) throw failure
                                likedOverrides[event.id] = was
                                notice(context, failure.message ?: "点赞失败")
                            }
                        }
                    },
                    onComments = { commentsFor = event },
                    onPicture = { index -> viewer = event.pics.take(9) to index },
                    privacy = privacyOverrides[event.id] ?: event.privacy,
                    mine = me != null && event.user.userId == me,
                    onMore = { menuFor = event },
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (loading || error != null) {
            item(key = "more") { LoadingOrError(loading, error, loadMore, itemMotion()) }
        }
    }
    }
}

@Composable
private fun EventCard(
    event: NeteaseEvent,
    current: Boolean,
    onUser: () -> Unit,
    onSong: (NeteaseSong) -> Unit,
    onCollection: (com.olbyine.music.data.NeteasePlaylistSummary) -> Unit,
    liked: Boolean,
    onLike: () -> Unit,
    onComments: () -> Unit,
    onPicture: (Int) -> Unit,
    privacy: Int,
    mine: Boolean,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().cardSurface(20.dp, colors.surfaceContainer.copy(alpha = .72f))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            UrlImage(event.user.avatarUrl, Modifier.size(40.dp).clip(CircleShape).background(colors.surfaceContainerHighest).clickable(onClick = onUser))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(event.user.nickname, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(6.dp))
                    Text(event.action, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(eventTime(event.time), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    androidx.compose.animation.AnimatedVisibility(mine && privacy != 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(6.dp))
                            StyledIcon(Icons.Rounded.Lock, null, Modifier.size(11.dp), tint = colors.onSurfaceVariant)
                            Spacer(Modifier.width(2.dp))
                            Text(privacyLabel(privacy), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            GhostIconButton(Icons.Rounded.MoreHoriz, "更多", onMore, size = 36.dp, iconSize = 20.dp, tint = colors.onSurfaceVariant)
        }
        if (event.text.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            EmojiText(event.text, style = MaterialTheme.typography.bodyMedium, maxLines = 12, overflow = TextOverflow.Ellipsis)
        }
        event.song?.let { song ->
            Spacer(Modifier.height(10.dp))
            AttachmentRow(
                cover = song.coverUrl?.replace("600y600", "160y160"),
                title = song.title,
                subtitle = song.artists.joinToString(" / "),
                highlighted = current,
                onClick = { onSong(song) },
            )
        }
        if (event.song == null) event.playlist?.let { summary ->
            Spacer(Modifier.height(10.dp))
            AttachmentRow(
                cover = summary.coverUrl,
                title = summary.name,
                subtitle = listOfNotNull(
                    if (summary.kind == com.olbyine.music.data.NeteaseCollectionKind.ALBUM) "专辑" else "歌单",
                    summary.creator.takeIf { it.isNotBlank() },
                    summary.trackCount.takeIf { it > 0 }?.let { "$it 首" },
                ).joinToString(" · "),
                highlighted = false,
                onClick = { onCollection(summary) },
            )
        }
        if (event.pics.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val shown = event.pics.take(9)
            val columns = if (shown.size == 1) 1 else 3
            shown.chunked(columns).forEachIndexed { lineIndex, line ->
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    line.forEachIndexed { indexInLine, url ->
                        val index = lineIndex * columns + indexInLine
                        UrlImage(
                            "$url?param=${if (columns == 1) "720y720" else "300y300"}",
                            Modifier.weight(1f).aspectRatio(if (columns == 1) 4f / 3f else 1f).clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHighest)
                                .clickable { onPicture(index) },
                        )
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val likeCount = event.likes + (if (liked) 1 else 0) - (if (event.liked) 1 else 0)
            val pop by androidx.compose.animation.core.animateFloatAsState(
                if (liked) 1f else 0f,
                androidx.compose.animation.core.spring(dampingRatio = .45f, stiffness = 420f),
                label = "eventLike",
            )
            EventAction(
                icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                text = if (likeCount > 0) "$likeCount" else "赞",
                tint = if (liked) colors.primary else colors.onSurfaceVariant,
                iconScale = 1f + .25f * kotlin.math.sin(pop * Math.PI.toFloat()),
                onClick = onLike,
            )
            Spacer(Modifier.width(6.dp))
            EventAction(
                icon = Icons.Rounded.ChatBubbleOutline,
                text = if (event.comments > 0) "${event.comments}" else "评论",
                tint = colors.onSurfaceVariant,
                onClick = onComments,
            )
        }
    }
}

@Composable
private fun EventAction(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit, iconScale: Float = 1f) {
    val animatedTint by androidx.compose.animation.animateColorAsState(tint, label = "eventActionTint")
    Row(
        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StyledIcon(icon, null, Modifier.size(17.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }, tint = animatedTint)
        Spacer(Modifier.width(5.dp))
        androidx.compose.animation.AnimatedContent(
            text,
            transitionSpec = {
                (androidx.compose.animation.slideInVertically { it / 2 } + androidx.compose.animation.fadeIn()) togetherWith
                    (androidx.compose.animation.slideOutVertically { -it / 2 } + androidx.compose.animation.fadeOut())
            },
            label = "eventActionCount",
        ) { value -> Text(value, style = MaterialTheme.typography.labelMedium, color = animatedTint) }
    }
}

@Composable
private fun AttachmentRow(cover: String?, title: String, subtitle: String, highlighted: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    LibraryListRow(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (highlighted) colors.primary.copy(alpha = .10f) else colors.onSurface.copy(alpha = .05f))
            .clickable(onClick = onClick),
        PaddingValues(8.dp),
    ) {
        Box(Modifier.size(44.dp)) {
            UrlImage(cover, Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHighest))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = libraryTitleStyle(), color = if (highlighted) colors.primary else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = librarySummaryStyle(), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        StyledIcon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
}
