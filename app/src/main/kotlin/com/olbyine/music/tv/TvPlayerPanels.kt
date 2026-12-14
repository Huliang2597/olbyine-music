package com.olbyine.music.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.data.LyricsCandidate
import com.olbyine.music.data.LyricsSearchSource
import com.olbyine.music.data.NeteaseCollectionKind
import com.olbyine.music.data.NeteaseComment
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 播放页右侧滑出的面板。 */
internal enum class TvPanel { QUEUE, COMMENTS, MORE, LYRICS_MATCH }

private val PanelBackground = Brush.horizontalGradient(listOf(Color(0xD90E0F13), Color(0xF70E0F13)))

/**
 * 面板外框。[refocusKey] 变化（内容被替换，比如加载完成、搜索结束）后，
 * 如果面板里已经没有控件有焦点，就把焦点放回 [fallback]。
 */
@Composable
private fun TvPanelFrame(
    title: String,
    subtitle: String?,
    width: Int = 520,
    fallback: FocusRequester? = null,
    refocusKey: Any? = null,
    content: @Composable () -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    if (fallback != null) LaunchedEffect(refocusKey) {
        repeat(6) {
            delay(50)
            if (hasFocus) return@LaunchedEffect
            runCatching { fallback.requestFocus() }
        }
    }
    Column(
        Modifier.width(width.dp).fillMaxHeight()
            .onFocusChanged { hasFocus = it.hasFocus }
            .background(PanelBackground)
            .padding(start = 30.dp, end = TvSafeH, top = TvSafeV + 12.dp),
    ) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) TvLine(subtitle, Color.White.copy(alpha = .55f), 15.sp)
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun TvPanelRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    TvFocusable(
        Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), 1.03f,
        idleColor = Color(0x14FFFFFF), requester = requester,
        label = listOfNotNull(title, subtitle).joinToString("，"), onClick = onClick,
    ) { focused ->
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(26.dp), tint = if (focused) TvColors.OnFocused else Color.White)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                TvLine(title, if (focused) TvColors.OnFocused else Color.White, 18.sp, fontWeight = FontWeight.Medium)
                if (!subtitle.isNullOrBlank()) TvLine(subtitle, if (focused) TvColors.OnFocused.copy(alpha = .6f) else Color.White.copy(alpha = .55f), 14.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- 更多

/** 「更多」面板：匹配歌词、看评论、去歌手 / 专辑页。 */
@Composable
internal fun TvMorePanel(
    store: TvStore,
    requester: FocusRequester,
    onLyricsMatch: () -> Unit,
    onComments: () -> Unit,
    onArtist: (Long, String) -> Unit,
    onAlbum: (NeteasePlaylistSummary) -> Unit,
) {
    val now by store.now.collectAsStateWithLifecycle()
    var song by remember { mutableStateOf<NeteaseSong?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(now.mediaId, now.title) {
        loading = true
        song = runCatching { store.currentNeteaseSong() }.getOrNull()
        loading = false
    }
    TvPanelFrame("更多", now.title) {
        LazyColumn(contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "match") { TvPanelRow(Icons.Rounded.Lyrics, "匹配歌词", "歌词不对或没有歌词时，从多个歌词库里重新搜", requester, onLyricsMatch) }
            item(key = "comments") { TvPanelRow(Icons.Rounded.ChatBubbleOutline, "查看评论", "网易云音乐的热门评论和最新评论", onClick = onComments) }
            val s = song
            if (s != null) {
                val pairs = s.artistIds.zip(s.artists).filter { it.first > 0 }
                items(pairs, key = { "artist:${it.first}" }) { (id, name) ->
                    TvPanelRow(Icons.Rounded.Person, name, "前往歌手主页") { onArtist(id, name) }
                }
                if (s.albumId > 0 && s.album.isNotBlank()) {
                    item(key = "album") {
                        TvPanelRow(Icons.Rounded.Album, s.album, "前往专辑") {
                            onAlbum(NeteasePlaylistSummary(s.albumId, s.album, s.coverUrl, 0, s.artist, liked = false, own = false, kind = NeteaseCollectionKind.ALBUM, artists = pairs))
                        }
                    }
                }
            } else if (loading) {
                item(key = "loading") { Text("正在查找歌手和专辑…", color = Color.White.copy(alpha = .5f), fontSize = 15.sp, modifier = Modifier.padding(start = 18.dp, top = 8.dp)) }
            }
        }
    }
}

// ---------------------------------------------------------------- 评论

private val commentDate = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)

private fun commentTime(ms: Long): String {
    if (ms <= 0) return ""
    val diff = System.currentTimeMillis() - ms
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 30L * 86_400_000L -> "${diff / 86_400_000L} 天前"
        else -> commentDate.format(Date(ms))
    }
}

private fun countText(n: Int) = if (n >= 10_000) String.format(Locale.ROOT, "%.1f万", n / 10_000f) else n.toString()

/**
 * 网易云评论：上面热门评论，下面最新评论，往下翻到底自动加载更多。
 * 每条可以选中；有回复的按确认键展开回复。
 */
@Composable
internal fun TvCommentsPanel(store: TvStore, requester: FocusRequester) {
    val now by store.now.collectAsStateWithLifecycle()
    var songId by remember { mutableStateOf<Long?>(null) }
    var status by remember { mutableStateOf<String?>("正在加载评论…") }
    var total by remember { mutableStateOf(0) }
    val hot = remember { mutableStateListOf<NeteaseComment>() }
    val latest = remember { mutableStateListOf<NeteaseComment>() }
    var more by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    val replies = remember { mutableStateMapOf<Long, List<NeteaseComment>?>() }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()

    LaunchedEffect(now.mediaId, now.title) {
        hot.clear(); latest.clear(); replies.clear(); more = false; total = 0
        status = "正在加载评论…"
        val song = runCatching { store.currentNeteaseSong() }.getOrNull()
        if (song == null) { status = "在网易云上没有找到这首歌"; return@LaunchedEffect }
        songId = song.id
        runCatching { store.comments(song.id) }
            .onSuccess {
                hot.addAll(it.hot); latest.addAll(it.latest); more = it.more; total = it.total
                status = if (it.hot.isEmpty() && it.latest.isEmpty()) "还没有人评论这首歌" else null
            }
            .onFailure { status = "评论加载失败：${it.message ?: "网络错误"}" }
    }
    // 翻到倒数第三条时加载下一页
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .collect { (last, count) ->
                val id = songId ?: return@collect
                if (last == null || !more || loadingMore || last < count - 3) return@collect
                loadingMore = true
                runCatching { store.comments(id, offset = latest.size, before = latest.lastOrNull()?.time ?: 0L) }
                    .onSuccess { page ->
                        val seen = latest.mapTo(HashSet()) { it.id }
                        latest.addAll(page.latest.filter { it.id !in seen })
                        more = page.more && page.latest.isNotEmpty()
                    }
                    .onFailure { more = false }
                loadingMore = false
            }
    }

    TvPanelFrame("评论", if (total > 0) "${now.title} · 共 ${countText(total)} 条" else now.title, width = 600, fallback = requester, refocusKey = status) {
        if (status != null) {
            // 没有内容时也得有个能拿焦点的东西，返回键才回得去
            TvFocusable(Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), 1.02f, idleColor = Color(0x14FFFFFF), requester = requester, label = status, onClick = {}) { focused ->
                Text(status.orEmpty(), color = if (focused) TvColors.OnFocused else Color.White.copy(alpha = .7f), fontSize = 17.sp, modifier = Modifier.padding(18.dp))
            }
            return@TvPanelFrame
        }
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 64.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hot.isNotEmpty()) item(key = "h-hot") { TvPanelHeader("热门评论") }
            items(hot, key = { "hot:${it.id}" }) { c ->
                TvCommentItem(c, replies, if (c === hot.first()) requester else null) { toggleReplies(scope, store, songId, c, replies) }
            }
            if (latest.isNotEmpty()) item(key = "h-latest") { TvPanelHeader("最新评论") }
            items(latest, key = { "new:${it.id}" }) { c ->
                TvCommentItem(c, replies, if (hot.isEmpty() && c === latest.first()) requester else null) { toggleReplies(scope, store, songId, c, replies) }
            }
            if (loadingMore) item(key = "more") { Text("正在加载更多…", color = Color.White.copy(alpha = .5f), fontSize = 15.sp, modifier = Modifier.padding(12.dp)) }
        }
    }
}

private fun toggleReplies(
    scope: kotlinx.coroutines.CoroutineScope,
    store: TvStore,
    songId: Long?,
    comment: NeteaseComment,
    replies: MutableMap<Long, List<NeteaseComment>?>,
) {
    if (comment.replyCount <= 0 || songId == null) return
    if (replies.containsKey(comment.id)) { replies.remove(comment.id); return }
    replies[comment.id] = null
    scope.launch {
        replies[comment.id] = runCatching { store.replies(songId, comment.id) }.getOrDefault(emptyList())
    }
}

@Composable
private fun TvPanelHeader(text: String) {
    Text(text, color = Color.White.copy(alpha = .6f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp))
}

@Composable
private fun TvCommentItem(
    c: NeteaseComment,
    replies: Map<Long, List<NeteaseComment>?>,
    requester: FocusRequester?,
    onClick: () -> Unit,
) {
    val open = replies.containsKey(c.id)
    val thread = replies[c.id]
    TvFocusable(
        Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), 1.02f,
        idleColor = Color(0x10FFFFFF), requester = requester,
        label = "${c.user}：${c.content}", onClick = onClick,
    ) { focused ->
        val primary = if (focused) TvColors.OnFocused else Color.White
        val secondary = if (focused) TvColors.OnFocused.copy(alpha = .6f) else Color.White.copy(alpha = .5f)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvCover(TvArt.Url(neteaseThumb(c.avatarUrl, 80)), Modifier.size(34.dp), 17.dp, 80)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    TvLine(c.user, primary, 15.sp, fontWeight = FontWeight.Medium)
                    Text(commentTime(c.time), color = secondary, fontSize = 12.sp)
                }
                if (c.likedCount > 0) {
                    Icon(Icons.Rounded.ThumbUp, null, Modifier.size(15.dp), tint = secondary)
                    Spacer(Modifier.width(5.dp))
                    Text(countText(c.likedCount), color = secondary, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!c.replyTo.isNullOrBlank()) {
                Text(c.replyTo, color = secondary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.background(Color(0x14FFFFFF), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp))
                Spacer(Modifier.height(6.dp))
            }
            Text(c.content, color = primary, fontSize = 17.sp, lineHeight = 25.sp)
            if (c.replyCount > 0) {
                Spacer(Modifier.height(8.dp))
                Text(if (open) "收起回复" else "${c.replyCount} 条回复 · 确认键展开", color = secondary, fontSize = 13.sp)
            }
            if (open) {
                Spacer(Modifier.height(6.dp))
                when {
                    thread == null -> Text("正在加载回复…", color = secondary, fontSize = 14.sp)
                    thread.isEmpty() -> Text("回复加载失败", color = secondary, fontSize = 14.sp)
                    else -> thread.take(20).forEach { r ->
                        Text(
                            "${r.user}：${r.content}", color = primary.copy(alpha = .85f), fontSize = 15.sp, lineHeight = 22.sp,
                            modifier = Modifier.padding(top = 6.dp).background(Color(0x0FFFFFFF), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 歌词匹配

/**
 * 歌词匹配，和手机端同一套流程：改搜索词（歌名 / 歌手），换来源，选一个结果应用。
 * 搜索词点一下进入编辑（弹出电视输入法），输入法上点「完成」重新搜索。
 */
@Composable
internal fun TvLyricsMatchPanel(store: TvStore, requester: FocusRequester, onDone: () -> Unit) {
    val match by store.lyricsMatch.collectAsStateWithLifecycle()
    val state = match
    LaunchedEffect(state == null) { if (state == null) onDone() }
    if (state == null) return
    val sources = remember { LyricsSearchSource.entries.toList() }
    TvPanelFrame("匹配歌词", "选一个结果，替换这首歌的歌词", width = 640, fallback = requester, refocusKey = Triple(state.searching, state.downloading, state.candidates.size)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 64.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "title") {
                TvQueryField("歌名", state.title, requester) { store.lyricsMatchQuery(it, state.artist) }
            }
            item(key = "artist") {
                TvQueryField("歌手", state.artist, null) { store.lyricsMatchQuery(state.title, it) }
            }
            item(key = "sources") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
                    items(sources, key = { it.name }) { source ->
                        val selected = source == state.source
                        TvFocusable(
                            shape = RoundedCornerShape(50), focusedScale = 1.06f,
                            idleColor = if (selected) Color(0x40FFFFFF) else Color(0x14FFFFFF),
                            label = lyricsSourceName(source), onClick = { store.lyricsMatchSource(source) },
                        ) { focused ->
                            Text(
                                lyricsSourceName(source),
                                color = if (focused) TvColors.OnFocused else Color.White.copy(alpha = if (selected) 1f else .7f),
                                fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else null,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            when {
                state.searching -> item(key = "searching") { TvMatchStatus("正在从${lyricsSourceName(state.source)}搜索…") }
                state.downloading -> item(key = "downloading") { TvMatchStatus(state.message ?: "正在下载歌词…") }
                else -> {
                    state.message?.let { message ->
                        item(key = "message") {
                            TvPanelRow(Icons.Rounded.Refresh, message, "确认键重新搜索", onClick = store::retryLyricsMatch)
                        }
                    }
                    items(state.candidates, key = { "c:${it.source}:${it.id}" }) { candidate ->
                        TvCandidateRow(candidate) { store.applyLyrics(candidate) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvMatchStatus(text: String) {
    Text(text, color = Color.White.copy(alpha = .6f), fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp, top = 12.dp))
}

@Composable
private fun TvQueryField(label: String, value: String, requester: FocusRequester?, onSubmit: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(value) { mutableStateOf(value) }
    val field = remember { FocusRequester() }
    val own = remember { FocusRequester() }
    val self = requester ?: own
    var returning by remember { mutableStateOf(false) }
    LaunchedEffect(returning) {
        if (returning) {
            delay(60)
            runCatching { self.requestFocus() }
            returning = false
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(editing) {
        if (editing) {
            delay(60)
            runCatching { field.requestFocus() }
            keyboard?.show()
        }
    }
    if (editing) {
        Row(
            Modifier.fillMaxWidth().background(Color(0x33FFFFFF), RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Color.White.copy(alpha = .6f), fontSize = 16.sp, modifier = Modifier.width(56.dp))
            BasicTextField(
                text, { text = it },
                Modifier.weight(1f).focusRequester(field),
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    editing = false
                    returning = true
                    keyboard?.hide()
                    onSubmit(text)
                }),
            )
        }
    } else {
        TvFocusable(
            Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), 1.02f,
            idleColor = Color(0x14FFFFFF), requester = self,
            label = "$label：$value，确认键修改", onClick = { editing = true },
        ) { focused ->
            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = if (focused) TvColors.OnFocused.copy(alpha = .6f) else Color.White.copy(alpha = .6f), fontSize = 16.sp, modifier = Modifier.width(56.dp))
                TvLine(value.ifBlank { "（空）" }, if (focused) TvColors.OnFocused else Color.White, 18.sp, Modifier.weight(1f))
                Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = if (focused) TvColors.OnFocused else Color.White.copy(alpha = .5f))
            }
        }
    }
}

@Composable
private fun TvCandidateRow(c: LyricsCandidate, onClick: () -> Unit) {
    val duration = c.durationSeconds?.takeIf { it > 0 }?.let { tvTime((it * 1000).toLong()) }
    TvFocusable(
        Modifier.fillMaxWidth(), RoundedCornerShape(14.dp), 1.02f,
        idleColor = Color(0x10FFFFFF),
        label = "${c.title}，${c.artist}，${lyricsProviderName(c.source)}", onClick = onClick,
    ) { focused ->
        val primary = if (focused) TvColors.OnFocused else Color.White
        val secondary = if (focused) TvColors.OnFocused.copy(alpha = .6f) else Color.White.copy(alpha = .55f)
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TvLine(c.title.ifBlank { "未命名" }, primary, 18.sp, Modifier.weight(1f), FontWeight.Medium)
                if (duration != null) Text(duration, color = secondary, fontSize = 14.sp)
            }
            TvLine(listOf(c.artist, c.album).filter { it.isNotBlank() }.joinToString(" · "), secondary, 14.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvTag(lyricsProviderName(c.source), focused)
                if (c.hasWordTiming) TvTag("逐字", focused)
                if (c.translationLyrics.isNotBlank()) TvTag("翻译", focused)
                if (c.instrumental) TvTag("纯音乐", focused)
                if (c.matchConfidence > 0) TvTag("匹配度 ${(c.matchConfidence * 100).toInt().coerceAtMost(100)}%", focused)
            }
        }
    }
}

@Composable
private fun TvTag(text: String, focused: Boolean) {
    Box(Modifier.background(if (focused) Color(0x1A000000) else Color(0x1FFFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, color = if (focused) TvColors.OnFocused.copy(alpha = .75f) else Color.White.copy(alpha = .75f), fontSize = 12.sp)
    }
}
