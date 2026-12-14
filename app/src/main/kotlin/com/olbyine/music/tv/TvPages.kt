package com.olbyine.music.tv

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.data.NeteaseCollectionKind
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import com.olbyine.music.data.QrLoginState
import com.olbyine.music.data.Track
import kotlinx.coroutines.delay

/** 一张封面卡片。 */
internal class TvCardItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val art: TvArt,
    val round: Boolean = false,
    val onClick: () -> Unit,
)

internal class TvShelfData(val key: String, val title: String, val items: List<TvCardItem>, val cardSize: Dp = 172.dp)

internal data class TvSong(val key: String, val title: String, val artist: String, val durationMs: Long, val art: TvArt, val playable: Boolean = true)

internal class TvSongList(val songs: List<TvSong>, val play: (index: Int, shuffle: Boolean) -> Unit)

/** 详情页：打开时才加载歌曲。 */
internal class TvCollection(
    val key: String,
    val title: String,
    val subtitle: String,
    val art: TvArt,
    /** 专辑的艺人（网易云编号和名字），详情页上可以点进艺人主页。 */
    val artists: List<Pair<Long, String>> = emptyList(),
    val load: suspend () -> TvSongList,
)

/** 播放入口：播放成功后进入播放页。 */
internal class TvActions(
    private val store: TvStore,
    private val openPlayer: () -> Unit,
    val openArtist: (id: Long, name: String) -> Unit,
) {
    /** 设置里关掉「点歌后进入播放页」时，只播放不跳页。 */
    private fun played() { if (store.prefs.value.openPlayerOnPlay) openPlayer() }

    fun playLocal(tracks: List<Track>, index: Int, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        store.playTracks(tracks, index, shuffle)
        played()
    }

    fun playNetease(songs: List<NeteaseSong>, index: Int, shuffle: Boolean = false) {
        if (store.playNetease(songs, index, shuffle)) played()
    }

    fun localCollection(key: String, title: String, subtitle: String, tracks: List<Track>) =
        TvCollection(key, title, subtitle, tracks.firstOrNull()?.let { TvArt.Local(it) } ?: TvArt.None) {
            TvSongList(tracks.map { TvSong("t:${it.id}", it.title, it.artist, it.durationMs, TvArt.Local(it)) }) { index, shuffle -> playLocal(tracks, index, shuffle) }
        }

    fun neteaseCollection(item: NeteasePlaylistSummary) = TvCollection(
        key = "ncm:${item.kind}:${item.id}",
        title = item.name,
        subtitle = listOfNotNull(item.creator.takeIf { it.isNotBlank() }, item.trackCount.takeIf { it > 0 }?.let { "$it 首" }).joinToString(" · "),
        art = TvArt.Url(neteaseThumb(item.coverUrl, 512)),
        artists = item.artists,
    ) {
        val songs = store.songsOf(item)
        TvSongList(songs.map(::song)) { index, shuffle -> playNetease(songs, index, shuffle) }
    }

    fun dailyCollection(songs: List<NeteaseSong>) =
        TvCollection("ncm:daily", "每日推荐", "根据你的口味每天更新", TvArt.Url(neteaseThumb(songs.firstOrNull()?.coverUrl, 512))) {
            TvSongList(songs.map(::song)) { index, shuffle -> playNetease(songs, index, shuffle) }
        }

    fun neteaseCard(item: NeteasePlaylistSummary, open: (TvCollection) -> Unit) = TvCardItem(
        key = "ncm:${item.kind}:${item.id}",
        title = item.name,
        subtitle = item.creator.ifBlank { if (item.trackCount > 0) "${item.trackCount} 首" else "" },
        art = TvArt.Url(neteaseThumb(item.coverUrl)),
        round = item.kind == NeteaseCollectionKind.ARTIST,
    ) { if (item.kind == NeteaseCollectionKind.ARTIST) openArtist(item.id, item.name) else open(neteaseCollection(item)) }

    fun artistCard(id: Long, name: String, picture: String?, subtitle: String = "") =
        TvCardItem("artist:$id", name, subtitle, TvArt.Url(neteaseThumb(picture)), round = true) { openArtist(id, name) }

    fun songCards(prefix: String, songs: List<NeteaseSong>) = songs.mapIndexed { index, s ->
        TvCardItem("$prefix:${s.id}", s.title, s.artist, TvArt.Url(neteaseThumb(s.coverUrl))) { playNetease(songs, index) }
    }

    private fun song(s: NeteaseSong) = TvSong("s:${s.id}", s.title, s.artist, s.durationMs, TvArt.Url(neteaseThumb(s.coverUrl, 120)), !s.unavailable)
}

// ---------------------------------------------------------------- 通用

/** 页面里最靠上的控件：挂上「入口」（导航栏按下键会来这里），按上键回导航栏。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.tvTopRow(entry: FocusRequester?): Modifier {
    val tabs = LocalTvTabs.current
    return (if (entry != null) this.focusRequester(entry) else this).focusProperties { up = tabs }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvPageList(state: LazyListState, content: LazyListScope.() -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvPageScroll) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(top = TvTopInset, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(30.dp),
            content = content,
        )
    }
}

/** 把若干排卡片放进页面：第一排挂入口。 */
internal fun LazyListScope.tvShelves(shelves: List<TvShelfData>, memory: TvFocusMemory, entry: FocusRequester, entryTaken: Boolean) {
    shelves.filter { it.items.isNotEmpty() }.forEachIndexed { index, shelf ->
        item(key = shelf.key) { TvShelf(shelf, memory, if (index == 0 && !entryTaken) entry else null, top = index == 0 && !entryTaken) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvShelf(shelf: TvShelfData, memory: TvFocusMemory, entry: FocusRequester?, top: Boolean) {
    Column {
        Text(shelf.title, color = TvColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = TvSafeH))
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvRowScroll) {
            LazyRow(
                contentPadding = PaddingValues(start = TvSafeH, end = TvSafeH, top = 16.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                itemsIndexed(shelf.items, key = { _, item -> item.key }) { index, item ->
                    TvCard(item, memory, shelf.cardSize, if (index == 0) entry else null, top)
                }
            }
        }
    }
}

@Composable
private fun TvCard(item: TvCardItem, memory: TvFocusMemory, size: Dp, entry: FocusRequester?, top: Boolean) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (item.round) CircleShape else RoundedCornerShape(12.dp)
    val shift by animateFloatAsState(if (focused) 1f else 0f, tween(TV_FOCUS_MS + 40, easing = FastOutSlowInEasing), label = "tv-card")
    Column(Modifier.width(size)) {
        TvFocusable(
            modifier = (if (top) Modifier.tvTopRow(entry) else Modifier).tvRemembered(memory, item.key).size(size),
            shape = shape,
            focusedScale = 1.1f,
            idleColor = TvColors.Card,
            focusedColor = TvColors.Card,
            onFocusChange = { focused = it },
            label = listOf(item.title, item.subtitle).filter { it.isNotBlank() }.joinToString("，"),
            onClick = item.onClick,
        ) {
            TvCover(item.art, Modifier.fillMaxSize(), if (item.round) size / 2 else 12.dp)
        }
        // 卡片放大后，标题跟着往下让一点，免得被盖住
        Column(Modifier.padding(top = 12.dp).graphicsLayer { translationY = 9.dp.toPx() * shift }.clearAndSetSemantics { }) {
            TvLine(item.title, if (focused) TvColors.TextPrimary else TvColors.TextSecondary, 16.sp, fontWeight = FontWeight.Medium, scrolling = focused)
            if (item.subtitle.isNotBlank()) TvLine(item.subtitle, TvColors.TextMuted, 14.sp)
        }
    }
}

@Composable
internal fun TvHint(text: String, modifier: Modifier = Modifier) {
    Text(text, color = TvColors.TextSecondary, fontSize = 18.sp, lineHeight = 28.sp, modifier = modifier.padding(horizontal = TvSafeH))
}

// ---------------------------------------------------------------- 首页

@Composable
internal fun TvHomePage(
    store: TvStore,
    state: LazyListState,
    memory: TvFocusMemory,
    actions: TvActions,
    entry: FocusRequester,
    open: (TvCollection) -> Unit,
    onLogin: () -> Unit,
) {
    val home by store.home.collectAsStateWithLifecycle()
    val tracks by store.tracks.collectAsStateWithLifecycle()
    val recent = remember(tracks) { tracks.filter { it.lastPlayedAt > 0 }.sortedByDescending { it.lastPlayedAt }.take(24) }
    val shelves = remember(home, recent) {
        val daily = home.daily.takeIf { it.isNotEmpty() }?.let { songs ->
            listOf(TvCardItem("daily:all", "每日推荐", "${songs.size} 首 · 每天更新", TvArt.Url(neteaseThumb(songs.first().coverUrl))) { open(actions.dailyCollection(songs)) }) +
                actions.songCards("daily", songs.take(20))
        }.orEmpty()
        listOf(
            TvShelfData("daily", "每日推荐", daily),
            TvShelfData("recommended", "推荐歌单", home.recommended.map { actions.neteaseCard(it, open) }),
            TvShelfData("recent", "最近播放", recent.mapIndexed { i, t -> TvCardItem("recent:${t.id}", t.title, t.artist, TvArt.Local(t)) { actions.playLocal(recent, i) } }),
            TvShelfData("mine", "我的歌单", home.mine.map { actions.neteaseCard(it, open) }),
            TvShelfData("charts", "排行榜", home.charts.map { actions.neteaseCard(it, open) }),
        )
    }
    val needLogin = home.account == null
    TvPageList(state) {
        if (needLogin) item(key = "login") { TvLoginBanner(entry, onLogin) }
        tvShelves(shelves, memory, entry, entryTaken = needLogin)
        if (home.loading && shelves.all { it.items.isEmpty() }) item(key = "loading") { TvHint("正在加载…") }
        home.error?.let { item(key = "error") { TvHint("网易云内容加载失败：$it") } }
    }
}

@Composable
private fun TvLoginBanner(entry: FocusRequester, onLogin: () -> Unit) {
    Row(
        Modifier.padding(horizontal = TvSafeH).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF3A1D2A), Color(0xFF1E1F27))))
            .padding(horizontal = 32.dp, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("登录网易云音乐", color = TvColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("登录后这里会出现每日推荐和你的歌单", color = TvColors.TextSecondary, fontSize = 17.sp)
        }
        TvPill("去登录", Modifier.tvTopRow(entry), icon = Icons.Rounded.Cloud, onClick = onLogin)
    }
}

// ---------------------------------------------------------------- 资料库

@Composable
internal fun TvLibraryPage(store: TvStore, state: LazyListState, memory: TvFocusMemory, actions: TvActions, entry: FocusRequester, open: (TvCollection) -> Unit) {
    val tracks by store.tracks.collectAsStateWithLifecycle()
    val playlists by store.playlists.collectAsStateWithLifecycle()
    val shelves = remember(tracks, playlists) {
        val byId = tracks.associateBy(Track::id)
        val recent = tracks.sortedByDescending { it.addedAt }.take(30)
        val songs = (if (tracks.isEmpty()) emptyList() else listOf(
            TvCardItem("all-songs", "全部歌曲", "${tracks.size} 首", TvArt.Local(tracks.first())) {
                open(actions.localCollection("all-songs", "全部歌曲", "${tracks.size} 首", tracks.sortedBy { it.title }))
            },
        )) + recent.mapIndexed { i, t -> TvCardItem("added:${t.id}", t.title, t.artist, TvArt.Local(t)) { actions.playLocal(recent, i) } }
        val lists = playlists.mapNotNull { playlist ->
            val items = playlist.trackIds.mapNotNull(byId::get)
            if (items.isEmpty()) null else TvCardItem("pl:${playlist.id}", playlist.name, "${items.size} 首", TvArt.Local(items.first())) {
                open(actions.localCollection("pl:${playlist.id}", playlist.name, "${items.size} 首", items))
            }
        }
        val albums = tracks.filter { it.album.isNotBlank() }.groupBy { it.album }
            .entries.sortedByDescending { e -> e.value.maxOf { it.addedAt } }.take(40)
            .map { (album, items) ->
                val sorted = items.sortedWith(compareBy({ it.discNumber }, { it.trackNumber }, { it.title }))
                val artist = sorted.first().albumArtist?.takeIf { it.isNotBlank() } ?: sorted.first().artist
                TvCardItem("album:$album", album, artist, TvArt.Local(sorted.first())) { open(actions.localCollection("album:$album", album, "$artist · ${sorted.size} 首", sorted)) }
            }
        val artists = tracks.groupBy { it.artist.substringBefore(" / ").substringBefore("/").trim() }
            .filterKeys { it.isNotBlank() }.entries.sortedByDescending { it.value.size }.take(30)
            .map { (artist, items) ->
                TvCardItem("artist:$artist", artist, "${items.size} 首", TvArt.Local(items.first()), round = true) {
                    open(actions.localCollection("artist:$artist", artist, "${items.size} 首", items.sortedBy { it.title }))
                }
            }
        listOf(
            TvShelfData("songs", "最近添加", songs),
            TvShelfData("playlists", "歌单", lists),
            TvShelfData("albums", "专辑", albums),
            TvShelfData("artists", "艺人", artists, 150.dp),
        )
    }
    TvPageList(state) {
        if (tracks.isEmpty()) item(key = "empty") { TvHint("资料库里还没有歌曲。登录网易云可以直接听在线歌曲，也可以从手机投屏过来。") }
        tvShelves(shelves, memory, entry, entryTaken = false)
    }
}

// ---------------------------------------------------------------- 搜索

@Composable
internal fun TvSearchPage(store: TvStore, state: LazyListState, memory: TvFocusMemory, actions: TvActions, entry: FocusRequester, open: (TvCollection) -> Unit) {
    val search by store.search.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(search.query) }
    var returned by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (!editing && returned) runCatching { entry.requestFocus() } }
    val result = search.result
    val shelves = remember(result, search.artists) {
        if (result == null) emptyList() else listOf(
            TvShelfData("songs", "歌曲", actions.songCards("search", result.songs)),
            TvShelfData("artists", "歌手", search.artists.map { actions.artistCard(it.id, it.name, it.pictureUrl, if (it.albumCount > 0) "${it.albumCount} 张专辑" else "") }, 150.dp),
            TvShelfData("playlists", "歌单", result.playlists.map { actions.neteaseCard(it, open) }),
            TvShelfData("albums", "专辑", result.albums.map { actions.neteaseCard(it, open) }),
        )
    }
    TvPageList(state) {
        item(key = "box") {
            Box(Modifier.fillMaxWidth().padding(horizontal = TvSafeH), contentAlignment = Alignment.Center) {
                if (editing) {
                    val field = remember { FocusRequester() }
                    val keyboard = LocalSoftwareKeyboardController.current
                    var had by remember { mutableStateOf(false) }
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TvColors.TextPrimary, fontSize = 22.sp),
                        cursorBrush = SolidColor(TvColors.TextPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            store.search(text)
                            keyboard?.hide()
                            returned = true
                            editing = false
                        }),
                        modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().clip(CircleShape).background(Color(0x33FFFFFF))
                            .focusRequester(field)
                            .onFocusChanged {
                                if (it.isFocused) had = true
                                else if (had) {
                                    returned = false
                                    editing = false
                                    if (text != search.query) store.search(text)
                                }
                            }
                            .padding(horizontal = 28.dp, vertical = 16.dp),
                    )
                    LaunchedEffect(Unit) {
                        delay(30)
                        runCatching { field.requestFocus() }
                        keyboard?.show()
                    }
                } else {
                    TvFocusable(Modifier.tvTopRow(entry).widthIn(max = 720.dp).fillMaxWidth(), CircleShape, 1.04f, onClick = { editing = true }) { focused ->
                        Row(Modifier.padding(horizontal = 28.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(24.dp), tint = if (focused) TvColors.OnFocused else TvColors.TextSecondary)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                search.query.ifBlank { "搜索歌曲、歌单、专辑" },
                                color = if (focused) TvColors.OnFocused else if (search.query.isBlank()) TvColors.TextMuted else TvColors.TextPrimary,
                                fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (result == null && search.hot.isNotEmpty()) {
            item(key = "hot") {
                Column {
                    Text("大家都在搜", color = TvColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = TvSafeH))
                    LazyRow(contentPadding = PaddingValues(horizontal = TvSafeH, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(search.hot, key = { it }) { word ->
                            TvPill(word, Modifier.tvRemembered(memory, "hot:$word")) {
                                text = word
                                store.search(word)
                            }
                        }
                    }
                }
            }
        }
        if (search.loading) item(key = "loading") { TvHint("正在搜索…") }
        search.error?.let { item(key = "error") { TvHint("搜索失败：$it") } }
        tvShelves(shelves, memory, entry, entryTaken = true)
        if (result != null && !search.loading && shelves.all { it.items.isEmpty() }) item(key = "none") { TvHint("没有找到「${search.query}」相关的内容") }
    }
}

// ---------------------------------------------------------------- 网易云

@Composable
internal fun TvNeteasePage(store: TvStore, state: LazyListState, memory: TvFocusMemory, actions: TvActions, entry: FocusRequester, open: (TvCollection) -> Unit) {
    val home by store.home.collectAsStateWithLifecycle()
    val account = home.account
    if (account == null) {
        TvNeteaseLogin(store, entry)
        return
    }
    val shelves = remember(home) {
        listOf(
            TvShelfData("own", "我创建的歌单", home.mine.filter { it.own }.map { actions.neteaseCard(it, open) }),
            TvShelfData("saved", "我收藏的歌单", home.mine.filterNot { it.own }.map { actions.neteaseCard(it, open) }),
            TvShelfData("recommended", "推荐歌单", home.recommended.map { actions.neteaseCard(it, open) }),
        )
    }
    TvPageList(state) {
        item(key = "account") {
            Row(Modifier.fillMaxWidth().padding(horizontal = TvSafeH), verticalAlignment = Alignment.CenterVertically) {
                TvCover(TvArt.Url(neteaseThumb(account.avatarUrl, 160)), Modifier.size(64.dp), 32.dp, 160)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(account.nickname, color = TvColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("网易云音乐", color = TvColors.TextSecondary, fontSize = 16.sp)
                }
                TvPill("刷新", Modifier.tvTopRow(entry), icon = Icons.Rounded.Refresh) { store.refreshHome() }
                Spacer(Modifier.width(14.dp))
                TvPill("退出登录", Modifier.tvTopRow(null), icon = Icons.AutoMirrored.Rounded.Logout) { store.signOut() }
            }
        }
        tvShelves(shelves, memory, entry, entryTaken = true)
        if (home.loading && home.mine.isEmpty()) item(key = "loading") { TvHint("正在加载…") }
    }
}

@Composable
private fun TvNeteaseLogin(store: TvStore, entry: FocusRequester) {
    val login by store.login.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        store.startLogin()
        onDispose { store.stopLogin() }
    }
    val qr = remember(login?.qr) { login?.qr?.let { runCatching { tvQr(it, 480).asImageBitmap() }.getOrNull() } }
    val status = login?.state
    Row(
        Modifier.fillMaxSize().padding(start = TvSafeH, end = TvSafeH, top = TvTopInset, bottom = TvSafeV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("登录网易云音乐", color = TvColors.TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Text("用手机上的网易云音乐 App 扫描右侧二维码，并在手机上确认登录。", color = TvColors.TextSecondary, fontSize = 19.sp, lineHeight = 29.sp)
            Spacer(Modifier.height(14.dp))
            Text(
                when (status) {
                    QrLoginState.SCANNED -> "已扫码，请在手机上确认"
                    QrLoginState.EXPIRED -> "二维码已过期，请刷新"
                    QrLoginState.CONFIRMED -> "登录成功，正在加载…"
                    QrLoginState.ERROR -> login?.message ?: "登录失败，请刷新二维码"
                    else -> if (qr == null) "正在生成二维码…" else "等待扫码"
                },
                color = TvColors.TextPrimary, fontSize = 20.sp,
            )
            Spacer(Modifier.height(24.dp))
            TvPill("刷新二维码", Modifier.tvTopRow(entry), icon = Icons.Rounded.Refresh) { store.startLogin() }
            Spacer(Modifier.height(24.dp))
            Text(
                "扫码被拦截时：在手机版 Olbyine 播放页菜单里选「投到电视」，连上后点「把网易云登录同步到电视」。",
                color = TvColors.TextMuted, fontSize = 16.sp, lineHeight = 25.sp,
            )
        }
        Spacer(Modifier.width(48.dp))
        Box(Modifier.size(270.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(16.dp), contentAlignment = Alignment.Center) {
            if (qr != null) Image(qr, "登录二维码", Modifier.fillMaxSize()) else Text("…", color = Color.Black, fontSize = 30.sp)
        }
    }
}

// ---------------------------------------------------------------- 投屏

@Composable
internal fun TvCastPage(store: TvStore, entry: FocusRequester) {
    val link by store.receiver.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(start = TvSafeH, end = TvSafeH, top = TvTopInset, bottom = TvSafeV)) {
        Text("从手机投屏", color = TvColors.TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            if (link.phone != null) "已连接「${link.phone}」，在手机上播放的歌会自动在电视上播放。"
            else "在手机上打开 Olbyine，进入播放页，点右上角菜单里的「投到电视」，选择这台电视并输入下面的配对码。",
            color = TvColors.TextSecondary, fontSize = 19.sp, lineHeight = 29.sp,
        )
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            TvInfoBlock("配对码", link.code.ifBlank { "····" }, Modifier.weight(1f), big = true)
            TvInfoBlock("电视名称", link.name.ifBlank { "这台电视" }, Modifier.weight(1f))
            TvInfoBlock("手动连接地址", link.address?.let { "$it:${link.port}" } ?: "未连接网络", Modifier.weight(1.3f))
        }
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvPill("刷新地址", Modifier.tvTopRow(entry), icon = Icons.Rounded.Refresh) { store.receiver.refreshAddress() }
            Spacer(Modifier.width(20.dp))
            Text("手机和电视需要连在同一个 Wi-Fi 下", color = TvColors.TextMuted, fontSize = 16.sp)
        }
    }
}

@Composable
private fun TvInfoBlock(label: String, value: String, modifier: Modifier, big: Boolean = false) {
    Column(modifier.height(126.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1E1F26)).padding(horizontal = 24.dp, vertical = 18.dp)) {
        Text(label, color = TvColors.TextSecondary, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = TvColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (big) 42.sp else 22.sp, letterSpacing = if (big) 8.sp else 0.sp)
    }
}

// ---------------------------------------------------------------- 详情页

@Composable
internal fun TvCollectionPage(
    collection: TvCollection,
    memory: TvFocusMemory,
    onPlayed: () -> Unit,
    onArtist: (Long, String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var list by remember(collection.key) { mutableStateOf<TvSongList?>(null) }
    var error by remember(collection.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(collection.key) {
        runCatching { collection.load() }.onSuccess { list = it }.onFailure { error = it.message ?: "加载失败" }
    }
    val play = remember { FocusRequester() }
    var anyFocused by remember { mutableStateOf(false) }
    if (memory.restore == null) TvInitialFocus(play) { anyFocused }
    LaunchedEffect(memory.restore) {
        if (memory.restore != null) {
            delay(700)
            memory.restore = null
        }
    }
    val cover = rememberTvBitmap(collection.art.source(), 256)
    val tint by animateColorAsState(remember(cover) { tvTint(cover) }, tween(500), label = "tv-collection-tint")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint, TvColors.Background), endY = 1400f))) {
        Row(Modifier.fillMaxSize().onFocusChanged { anyFocused = it.hasFocus }) {
            Column(Modifier.width(400.dp).fillMaxHeight().padding(start = TvSafeH + 8.dp, end = 28.dp, top = 52.dp)) {
                TvCover(collection.art, Modifier.size(280.dp), 16.dp, 512)
                Spacer(Modifier.height(20.dp))
                Text(collection.title, color = TvColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 32.sp)
                if (collection.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    TvLine(collection.subtitle, TvColors.TextSecondary, 16.sp)
                }
                Spacer(Modifier.height(22.dp))
                val songs = list
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TvPill("播放", icon = Icons.Rounded.PlayArrow, requester = play) {
                        songs?.let { s -> s.songs.indexOfFirst { it.playable }.takeIf { it >= 0 }?.let { s.play(it, false); onPlayed() } }
                    }
                    TvPill("随机", icon = Icons.Rounded.Shuffle) {
                        songs?.let { if (it.songs.isNotEmpty()) { it.play(0, true); onPlayed() } }
                    }
                }
                collection.artists.filter { it.first > 0 }.take(3).forEach { (id, name) ->
                    Spacer(Modifier.height(12.dp))
                    TvPill(name, icon = Icons.Rounded.Person) { onArtist(id, name) }
                }
            }
            val songs = list
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    error != null -> TvHint("加载失败：$error", Modifier.padding(top = 60.dp))
                    songs == null -> TvHint("正在加载…", Modifier.padding(top = 60.dp))
                    songs.songs.isEmpty() -> TvHint("这里还没有歌曲", Modifier.padding(top = 60.dp))
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(top = 48.dp, bottom = 64.dp, end = TvSafeH),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(songs.songs, key = { i, s -> "$i:${s.key}" }) { index, song ->
                            TvSongRow(index, song, Modifier.tvRemembered(memory, "${collection.key}#$index")) {
                                songs.play(index, false)
                                onPlayed()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSongRow(index: Int, song: TvSong, modifier: Modifier, onClick: () -> Unit) {
    TvFocusable(modifier.fillMaxWidth(), RoundedCornerShape(12.dp), 1.025f, idleColor = Color.Transparent, label = "${song.title}，${song.artist}", onClick = onClick) { focused ->
        val primary = if (focused) TvColors.OnFocused else if (song.playable) TvColors.TextPrimary else TvColors.TextMuted
        val secondary = if (focused) TvColors.OnFocused.copy(alpha = .65f) else TvColors.TextSecondary
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", color = secondary, fontSize = 16.sp, modifier = Modifier.width(40.dp))
            TvCover(song.art, Modifier.size(48.dp), 6.dp, 120)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                TvLine(song.title, primary, 18.sp, scrolling = focused)
                TvLine(song.artist, secondary, 14.sp)
            }
            if (song.durationMs > 0) Text(tvTime(song.durationMs), color = secondary, fontSize = 15.sp)
        }
    }
}
