package com.olbyine.music.ui

import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer

import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseAlbumEntry
import com.olbyine.music.data.NeteaseAlbumLayout
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseCollectionKind
import com.olbyine.music.data.NeteaseFriend
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import com.olbyine.music.data.NeteaseThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val PageRed = Color(0xFFE5303C)

internal sealed interface NcmRoute {
    data class Chat(val thread: NeteaseThread) : NcmRoute
    data class Artist(
        val id: Long?,
        val name: String,
        val coArtists: List<Pair<Long, String>> = emptyList(),
    ) : NcmRoute
    data class Web(val url: String) : NcmRoute
    data class Profile(val userId: Long) : NcmRoute
    data class Collection(val summary: NeteasePlaylistSummary) : NcmRoute
    data class People(val userId: Long, val name: String, val followers: Boolean) : NcmRoute
    data class Ranking(val userId: Long) : NcmRoute
    data object SavedAlbums : NcmRoute
    data object Podcasts : NcmRoute
    data class Podcast(val podcast: NeteaseClient.Podcast) : NcmRoute
    data class Mv(val id: Long) : NcmRoute
    data class Sheet(val sheetId: Long, val songTitle: String, val songId: Long = 0L) : NcmRoute
    data class Sheets(val songId: Long, val songTitle: String) : NcmRoute
    data object ManagePlaylists : NcmRoute
    /** 从「歌单管理」打开的歌单，和流媒体主页打开的是同一个页面 */
    data class ManagedPlaylist(val summary: NeteasePlaylistSummary) : NcmRoute
    data class AlbumShowcase(val albumId: Long, val title: String = "", val coverUrl: String? = null) : NcmRoute
}

internal val LocalNcmPush = androidx.compose.runtime.staticCompositionLocalOf<((NcmRoute) -> Unit)?> { null }

@Composable
internal fun NeteaseOverlayHost(
    stack: PageStackState<NcmRoute>,
    client: NeteaseClient,
    currentTrackId: String?,
    backEnabled: Boolean,
    onPush: (NcmRoute) -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
    onPauseMusic: () -> Unit = {},
    onPlayNext: (List<NeteaseSong>) -> Unit = {},
    onDownloadSong: (NeteaseSong) -> Unit = {},
    playlistPage: @Composable (NeteasePlaylistSummary, onBack: () -> Unit) -> Unit = { _, _ -> },
) {
    val onPop: () -> Unit = { stack.pop() }
    val downloadMany = LocalNeteaseDownloadMany.current
    PageStack(stack, backEnabled = backEnabled && stack.top !is NcmRoute.Web) { route ->
        val top = route == stack.top
        Box(
            Modifier.fillMaxSize().pageSurface()
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
        ) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground, LocalNcmPush provides onPush) {
            when (route) {
                is NcmRoute.Chat -> NeteaseChatScreen(client, route.thread, onBack = onPop, currentTrackId = currentTrackId)
                is NcmRoute.Web -> NeteaseWebScreen(client, route.url, onBack = onPop, backEnabled = backEnabled && top)
                is NcmRoute.Artist -> NeteaseArtistScreen(
                    client = client,
                    artistId = route.id,
                    artistName = route.name,
                    currentTrackId = currentTrackId,
                    onBack = onPop,
                    onPlay = { songs, index -> onPlay(songs, index, false) },
                    onOpenAlbum = { onPush(NcmRoute.Collection(it)) },
                    onAccount = { onPush(NcmRoute.Profile(it)) },
                    relatedArtists = route.coArtists,
                    onOpenArtist = { id, name -> onPush(NcmRoute.Artist(id, name)) },
                )
                is NcmRoute.Profile -> NeteaseProfileScreen(client, route.userId, onBack = onPop, onPush = onPush)
                is NcmRoute.Collection -> NeteaseCollectionScreen(
                    client, route.summary, currentTrackId,
                    onBack = onPop, onPush = onPush, onPlay = onPlay,
                    onPlayNext = onPlayNext, onDownloadSong = onDownloadSong,
                )
                is NcmRoute.People -> NeteasePeopleScreen(client, route.userId, route.name, route.followers, onBack = onPop, onPush = onPush)
                is NcmRoute.Ranking -> NeteaseRankingScreen(client, route.userId, currentTrackId, onBack = onPop, onPlay = { songs, index -> onPlay(songs, index, false) })
                NcmRoute.SavedAlbums -> NeteaseSavedAlbumsScreen(client, onBack = onPop, onOpen = { onPush(NcmRoute.Collection(it)) }, onOpenArtist = { id, name -> onPush(NcmRoute.Artist(id, name)) }, onDownloadSongs = { songs -> downloadMany?.invoke(songs) ?: songs.forEach(onDownloadSong) })
                NcmRoute.Podcasts -> NeteasePodcastsScreen(client, onBack = onPop, onOpen = { onPush(NcmRoute.Podcast(it)) })
                is NcmRoute.Podcast -> NeteasePodcastScreen(client, route.podcast, currentTrackId, onBack = onPop, onPlay = { songs, index -> onPlay(songs, index, false) })
                is NcmRoute.Mv -> NeteaseMvScreen(client, route.id, active = top, onBack = onPop, onStart = onPauseMusic)
                is NcmRoute.Sheet -> NeteaseSheetScreen(client, route.sheetId, route.songTitle, route.songId, onBack = onPop)
                is NcmRoute.Sheets -> NeteaseSheetListScreen(
                    client,
                    route.songId,
                    route.songTitle,
                    onBack = onPop,
                    onOpen = { sheet -> onPush(NcmRoute.Sheet(sheet.id, route.songTitle, route.songId)) },
                )
                NcmRoute.ManagePlaylists -> NeteasePlaylistManager(client, onBack = onPop, onOpen = { onPush(NcmRoute.ManagedPlaylist(it)) })
                is NcmRoute.ManagedPlaylist -> playlistPage(route.summary, onPop)
                is NcmRoute.AlbumShowcase -> NeteaseAlbumShowcaseScreen(
                    client, route.albumId, route.title, route.coverUrl, currentTrackId,
                    onBack = onPop, onPlay = onPlay,
                )
            }
        } }
    }
}

private enum class ProfileTab(val label: String) { PLAYLISTS("歌单"), ABOUT("简介") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NeteaseProfileScreen(client: NeteaseClient, userId: Long, onBack: () -> Unit, onPush: (NcmRoute) -> Unit) {
    val (profile, retry) = rememberLoad(userId) { client.userProfile(userId) }
    val (playlists, _) = rememberLoad(userId) { client.userPlaylists(userId) }
    var tab by rememberSaveable(userId) { mutableStateOf(ProfileTab.PLAYLISTS) }
    val user = profile.value
    var followed by remember(user) { mutableStateOf(user?.followed == true) }
    var busy by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val downloadMany = LocalNeteaseDownloadMany.current
    val me = client.account.value?.userId
    val own = playlists.value.orEmpty().filter { it.own }
    val saved = playlists.value.orEmpty().filter { !it.own }
    val colors = MaterialTheme.colorScheme
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LazyVerticalGrid(
        overscrollEffect = pageOverscroll(),
        columns = GridCells.Adaptive(140.dp),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
        contentPadding = PaddingValues(bottom = 32.dp + LocalOverlayMiniInset.current),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
            Box(Modifier.fillMaxWidth().clipToBounds()) {
                val heroGlass = rememberGlassLayer()
                // 主页背景图向下渐隐到透明，和下面的内容连成一片
                Box(Modifier.fillMaxWidth().height(320.dp).glassLayer(heroGlass).parallaxHeader(gridState).fadeOutBottom(.42f)) {
                    AnimatedUrlImage(user?.backgroundUrl, Modifier.fillMaxWidth().height(320.dp).background(colors.surfaceContainerHighest.copy(alpha = .5f)))
                    Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .35f), Color.Transparent, colors.background.copy(alpha = .35f)))))
                }
                GlassFrom(heroGlass) {
                Box(Modifier.statusBarsPadding().padding(10.dp)) {
                    OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
                }
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 156.dp)) {
                    UrlImage(user?.avatarUrl, Modifier.size(88.dp).clip(CircleShape).border(2.dp, colors.background, CircleShape).background(colors.surfaceContainerHighest))
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(user?.nickname.orEmpty(), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if ((user?.level ?: 0) > 0) {
                            Spacer(Modifier.width(8.dp))
                            Badge("Lv.${user?.level}", color = PageRed, filled = true)
                        }
                    }
                    if (!user?.identity.isNullOrBlank()) Text(user?.identity.orEmpty(), style = MaterialTheme.typography.bodySmall, color = PageRed)
                    if (user == null) {
                        LoadingOrError(profile.loading, profile.error, retry)
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CountChip("关注", user.follows) { onPush(NcmRoute.People(user.userId, user.nickname, followers = false)) }
                            CountChip("粉丝", user.followers) { onPush(NcmRoute.People(user.userId, user.nickname, followers = true)) }
                            CountChip("听歌", user.listened, null)
                        }
                        if (user.signature.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(user.signature, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            
                            if (user.artistId > 0) {
                                PillButton("歌手主页", { onPush(NcmRoute.Artist(user.artistId, user.nickname)) }, icon = Icons.Rounded.Mic, style = PillStyle.TONAL, height = 38.dp)
                            }
                        }
                    }
                }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "tabs") {
            PillTabs(ProfileTab.entries.map { it to it.label }, tab, { tab = it }, Modifier.padding(top = 14.dp, bottom = 4.dp))
        }
        if (tab == ProfileTab.PLAYLISTS) {
            if (own.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "own") { Overline("创建的歌单", itemMotion().padding(start = 18.dp, top = 10.dp)) }
                gridItemsIndexed(own, key = { index, it -> "o$index:${it.id}" }) { _, playlist ->
                    NeteaseCoverCard(playlist, { onPush(NcmRoute.Collection(playlist)) }, itemMotion().padding(horizontal = 6.dp))
                }
            }
            if (saved.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "saved") { Overline("收藏的歌单", itemMotion().padding(start = 18.dp, top = 14.dp)) }
                gridItemsIndexed(saved, key = { index, it -> "s$index:${it.id}" }) { _, playlist ->
                    NeteaseCoverCard(playlist, { onPush(NcmRoute.Collection(playlist)) }, itemMotion().padding(horizontal = 6.dp))
                }
            }
            if (playlists.value == null && playlists.loading) skeletonCards(6)
            if (playlists.value != null && own.isEmpty() && saved.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "none") {
                    Text("TA 的歌单不公开，或者还没有歌单", itemMotion().padding(20.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (user != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "about") {
                Column(itemMotion().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    AboutRow("昵称", user.nickname)
                    if (user.level > 0) AboutRow("等级", "Lv.${user.level}")
                    when (user.gender) {
                        1 -> AboutRow("性别", "男")
                        2 -> AboutRow("性别", "女")
                    }
                    if (user.birthday > 0) {
                        val year = java.util.Calendar.getInstance().apply { timeInMillis = user.birthday }.get(java.util.Calendar.YEAR)
                        AboutRow("年龄", "${(year % 100) / 5 * 5}后".padStart(3, '0'))
                    }
                    if (user.days > 0) AboutRow("村龄", if (user.days >= 365) "${user.days / 365} 年" else "${user.days} 天")
                    if (user.identity.isNotBlank()) AboutRow("认证", user.identity)
                    if (user.eventCount > 0) AboutRow("动态", "${user.eventCount} 条")
                    if (user.signature.isNotBlank()) AboutRow("签名", user.signature)
                    if (user.links.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Overline("社交网络")
                        Spacer(Modifier.height(6.dp))
                        user.links.forEach { (label, url) ->
                            LibraryListRow(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { openExternal(context, url) },
                                PaddingValues(vertical = 10.dp, horizontal = 4.dp),
                            ) {
                                Text(label, Modifier.width(76.dp), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                                Text(url, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                StyledIcon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                    if (user.artistId > 0) {
                        Spacer(Modifier.height(14.dp))
                        PillButton("查看歌手主页", { onPush(NcmRoute.Artist(user.artistId, user.nickname)) }, icon = Icons.Rounded.Mic, style = PillStyle.TONAL)
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "bottom") { Spacer(Modifier.navigationBarsPadding()) }
    }
}

@Composable
private fun CountChip(label: String, count: Int, onClick: (() -> Unit)?) {
    if ((miuixStyle() || couiStyle()) && onClick != null) {
        VendorChip("${playCountLabel(count.toLong())} $label ›", false, onClick = onClick)
        return
    }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.glassPlate(colors.onSurface.copy(alpha = .07f), shape = CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(playCountLabel(count.toLong()), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        if (onClick != null) Text(" ›", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(label, Modifier.width(76.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun NeteasePeopleScreen(client: NeteaseClient, userId: Long, name: String, followers: Boolean, onBack: () -> Unit, onPush: (NcmRoute) -> Unit) {
    val people = remember(userId, followers) { mutableStateListOf<NeteaseFriend>() }
    var more by remember(userId, followers) { mutableStateOf(true) }
    var loading by remember(userId, followers) { mutableStateOf(false) }
    var error by remember(userId, followers) { mutableStateOf<String?>(null) }
    val following = remember(userId, followers) { mutableStateListOf<Long>() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val me = client.account.value?.userId
    val load: () -> Unit = {
        if (!loading && more) {
            loading = true
            error = null
            scope.launch {
                try {
                    val (page, hasMore) = if (followers) client.userFollowers(userId, people.size) else client.userFollows(userId, people.size)
                    val fresh = page.filter { new -> people.none { it.userId == new.userId } }
                    people += fresh
                    following += fresh.filter { it.followed }.map { it.userId }
                    more = hasMore && fresh.isNotEmpty()
                } catch (failure: Throwable) {
                    if (failure is CancellationException) throw failure
                    error = failure.message ?: "加载失败"
                }
                loading = false
            }
        }
    }
    LaunchedEffect(userId, followers) { load() }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(if (followers) "粉丝" else "关注", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
                Text(name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 32.dp + LocalOverlayMiniInset.current)) {
            itemsIndexed(people, key = { index, it -> "$index:${it.userId}" }) { index, person ->
                if (index >= people.size - 6) LaunchedEffect(people.size) { load() }
                LibraryListRow(
                    itemMotion().fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPush(NcmRoute.Profile(person.userId)) },
                    PaddingValues(8.dp),
                ) {
                    UrlImage(person.avatarUrl, Modifier.size(48.dp).clip(CircleShape).background(colors.surfaceContainerHighest))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(person.nickname, style = libraryTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (person.signature.isNotBlank()) Text(person.signature, style = librarySummaryStyle(), color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (client.signedIn && person.userId != me) {
                        val on = person.userId in following
                        PillButton(if (on) "已关注" else "关注", {
                            if (on) following.remove(person.userId) else following.add(person.userId)
                            scope.launch {
                                runCatching { client.setFollowUser(person.userId, !on) }.onFailure { failure ->
                                    if (on) following.add(person.userId) else following.remove(person.userId)
                                    notice(context, failure.message ?: "操作失败")
                                }
                            }
                        }, style = if (on) PillStyle.TONAL else PillStyle.FILLED, height = 32.dp)
                    }
                }
            }
            if (loading && people.isEmpty()) skeletonRows(8, avatar = true)
            else if (loading || error != null || people.isEmpty()) item(key = "state") {
                if (!loading && error == null) Text("还没有人", itemMotion().padding(24.dp), color = colors.onSurfaceVariant)
                else LoadingOrError(loading, error, load, itemMotion())
            }
        }
    }
}

internal object NcmSelection {
    var active by androidx.compose.runtime.mutableStateOf(false)
}

@Composable
private fun CollectionActionLayout(
    modifier: Modifier,
    play: @Composable () -> Unit,
    shuffle: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    keepActionsInline: Boolean = false,
) {
    Layout(
        modifier = if (keepActionsInline) modifier.horizontalScroll(rememberScrollState()) else modifier,
        content = {
            Box { play() }
            Box { shuffle() }
            Box { actions() }
        },
    ) { measurables, constraints ->
        val gap = (if (keepActionsInline) 4.dp else 8.dp).roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val playButton = measurables[0].measure(loose)
        val shuffleButton = measurables[1].measure(loose)
        val actionButtons = measurables[2].measure(loose)
        val width = if (keepActionsInline) {
            maxOf(constraints.minWidth, playButton.width + shuffleButton.width + actionButtons.width + gap * 2)
        } else constraints.maxWidth
        val playbackTogether = playButton.width + gap + shuffleButton.width <= width
        val playbackHeight = if (playbackTogether) maxOf(playButton.height, shuffleButton.height)
            else playButton.height + gap + shuffleButton.height
        val actionsTogether = actionButtons.width > 0 && playbackTogether &&
            playButton.width + shuffleButton.width + actionButtons.width + gap * 2 <= width
        val height = if (actionsTogether) maxOf(playbackHeight, actionButtons.height)
            else playbackHeight + if (actionButtons.width > 0) gap + actionButtons.height else 0
        val playbackRowHeight = if (actionsTogether) height else playbackHeight
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            playButton.placeRelative(0, if (playbackTogether) (playbackRowHeight - playButton.height) / 2 else 0)
            shuffleButton.placeRelative(
                if (playbackTogether) playButton.width + gap else 0,
                if (playbackTogether) (playbackRowHeight - shuffleButton.height) / 2 else playButton.height + gap,
            )
            actionButtons.placeRelative(
                (width - actionButtons.width).coerceAtLeast(0),
                if (actionsTogether) (height - actionButtons.height) / 2 else playbackHeight + gap,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun NeteaseCollectionScreen(
    client: NeteaseClient,
    target: NeteasePlaylistSummary,
    currentTrackId: String?,
    onBack: () -> Unit,
    onPush: (NcmRoute) -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
    onPlayNext: (List<NeteaseSong>) -> Unit = {},
    onDownloadSong: (NeteaseSong) -> Unit = {},
) {
    val (loaded, retry) = rememberLoadStream(target.id, target.kind) { client.collectionStream(target) }
    val data = loaded.value
    val summary = data?.summary ?: target
    val allSongs = data?.songs.orEmpty()
    var query by rememberSaveable(target.id) { mutableStateOf("") }
    var sortMode by rememberSaveable(target.id) { mutableStateOf(OnlinePlaylistSort.DEFAULT) }
    var sortDesc by rememberSaveable(target.id) { mutableStateOf(false) }
    val sortedMode = summary.kind != NeteaseCollectionKind.ALBUM
    var songFilter by rememberSaveable(target.id) { mutableStateOf<String?>(null) }
    var filterSheet by remember(target.id) { mutableStateOf(false) }
    val filterRevision = rememberFilterRevision(songFilter)
    val songs = remember(allSongs, query, sortMode, sortDesc, sortedMode, songFilter, filterRevision) {
        val filtered = if (sortedMode) PlaylistFilter.apply(allSongs, songFilter) { it.filterSong() } else allSongs
        sortNeteaseSongs(filterSongs(filtered, query), if (sortedMode) sortMode else OnlinePlaylistSort.DEFAULT, if (sortedMode) sortDesc else false)
    }
    if (filterSheet) {
        val pool = remember(allSongs) { allSongs.map { it.filterSong() } }
        PlaylistFilterSheet(pool, songFilter, onPick = { songFilter = it; filterSheet = false }, onDismiss = { filterSheet = false })
    }
    val albumEntries = remember(songs, summary.kind) {
        if (summary.kind == NeteaseCollectionKind.ALBUM) NeteaseAlbumLayout.entries(songs) else emptyList()
    }
    var expanded by remember(target.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val downloadMany = LocalNeteaseDownloadMany.current
    var saved by remember(target.id) { mutableStateOf<Boolean?>(null) }
    var commentsFor by remember(target.id) { mutableStateOf(false) }
    var artistChoices by remember(target.id) { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var selecting by remember(target.id) { mutableStateOf(false) }
    val chosen = remember(target.id) { mutableStateListOf<Long>() }
    var savePicker by remember(target.id) { mutableStateOf(false) }
    var unsaveConfirm by remember(target.id) { mutableStateOf(false) }
    var removeConfirm by remember(target.id) { mutableStateOf(false) }
    var coverPreview by remember(target.id) { mutableStateOf<CoverPreviewRequest?>(null) }
    val coverCoordinates = remember(target.id) { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val previewView = androidx.compose.ui.platform.LocalView.current
    val clipboard = LocalClipboardManager.current
    androidx.compose.runtime.DisposableEffect(selecting) {
        NcmSelection.active = selecting
        onDispose { if (selecting) NcmSelection.active = false }
    }
    val startSelection: () -> Unit = remember(target.id) { { selecting = true; chosen.clear() } }
    LaunchedEffect(target.id, target.kind, client.signedIn) {
        if (target.kind == NeteaseCollectionKind.ALBUM && client.signedIn && saved == null) {
            client.albumSaved(target.id)?.let { if (saved == null) saved = it }
        }
    }
    val resumeKey = collectionKey(summary.kind.name, summary.id)
    val scopedPlay = LocalPlayNeteaseCollection.current
    val play: (Int, Boolean) -> Unit = { index, shuffle ->
        if (scopedPlay != null) scopedPlay(resumeKey, songs, index, shuffle, 0L) else onPlay(songs, index, shuffle)
    }
    val songRow: @Composable (Modifier, Int, NeteaseSong, Int?) -> Unit = { modifier, index, song, number ->
        Box(modifier.padding(horizontal = 10.dp)) {
            NeteaseSongRow(song, current = currentTrackId == NeteaseSong.trackId(song.id), number = number) {
                if (selecting) { if (!chosen.remove(song.id)) chosen += song.id } else play(index, false)
            }
            if (selecting) {
                val picked = song.id in chosen
                Box(
                    Modifier.matchParentSize().clip(RoundedCornerShape(12.dp))
                        .background(if (picked) PageRed.copy(alpha = .18f) else Color.Transparent),
                )
            }
            PopIn(selecting, Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(48.dp)) {
                SelectionCover(song.id in chosen, Modifier.fillMaxSize())
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSongSelection provides startSelection) {
    Box(Modifier.fillMaxSize()) {
    val songKeys = remember(songs) { stableSongKeys(songs.map { it.id }) }
    val slide = rememberSortSlide(listState, Triple(sortMode, sortDesc, songFilter), songKeys)
    val listGlass = rememberGlassLayer()
    val toolbarSource = rememberCouiToolbarSource(selecting)
    // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
    Box(Modifier.fillMaxSize().glassLayer(listGlass).couiDockSource(toolbarSource).sharedRaster(listGlass, toolbarSource != null)) {
    LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.fillMaxSize(), state = listState, contentPadding = keyboardPadding(bottom = 32.dp + LocalOverlayMiniInset.current)) {
        item(key = "head") {
            Box(Modifier.fillMaxWidth().clipToBounds()) {
                val heroGlass = rememberGlassLayer()
                Box(Modifier.fillMaxWidth().height(340.dp).glassLayer(heroGlass).parallaxHeader(listState).fadeOutBottom(.45f)) {
                    UrlImage(
                        summary.coverUrl?.let { "$it?param=200y200" },
                        Modifier.fillMaxWidth().height(340.dp).blur(40.dp).background(colors.surfaceContainerHighest),
                    )
                    Box(Modifier.fillMaxWidth().height(340.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .30f), colors.background.copy(alpha = .55f), colors.background.copy(alpha = .72f)))))
                }
                GlassFrom(heroGlass) {
                Column(Modifier.statusBarsPadding().padding(horizontal = 10.dp)) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
                        Spacer(Modifier.weight(1f))
                        if (!sortedMode) {
                            OlbyineIconButton(Icons.Rounded.Share, "分享", { shareNeteaseCollection(context, summary) }, size = 40.dp, iconSize = 20.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        PillButton(
                            if (selecting) "完成" else "多选",
                            { selecting = !selecting; chosen.clear() },
                            icon = Icons.Rounded.DoneAll,
                            style = if (selecting) PillStyle.FILLED else PillStyle.TONAL,
                            height = 36.dp,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        UrlImage(
                            summary.coverUrl?.let { "$it?param=1000y1000" },
                            Modifier
                                .size(136.dp)
                                .shadow(16.dp, softCorner(18.dp), clip = false)
                                .clip(softCorner(18.dp))
                                .background(colors.surfaceContainerHighest)
                                .onGloballyPositioned { coverCoordinates[0] = it }
                                .combinedClickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                    indication = null,
                                    onClick = {},
                                    onLongClick = {
                                        val url = summary.coverUrl?.let { "$it?param=1000y1000" } ?: return@combinedClickable
                                        coverPreview = CoverPreviewRequest(
                                            url = url,
                                            title = summary.name,
                                            artist = summary.creator,
                                            origin = coverCoordinates[0]?.coverPreviewOrigin(previewView),
                                            originProvider = { coverCoordinates[0]?.coverPreviewOrigin(previewView) },
                                            originCorner = 18.dp,
                                        )
                                    },
                                ),
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Badge(
                                when (summary.kind) {
                                    NeteaseCollectionKind.ALBUM -> "专辑"
                                    NeteaseCollectionKind.ARTIST -> "热门歌曲"
                                    NeteaseCollectionKind.CHART -> "榜单"
                                    NeteaseCollectionKind.DAILY -> "每日推荐"
                                    NeteaseCollectionKind.PLAYLIST -> "歌单"
                                },
                                color = PageRed,
                                filled = true,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                summary.name,
                                Modifier.combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        clipboard.setText(AnnotatedString(summary.name))
                                        notice(context, "已复制专辑名")
                                    },
                                ),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (summary.creator.isNotBlank()) {
                                val byline: (() -> Unit)? = when {
                                    summary.kind == NeteaseCollectionKind.ALBUM && summary.artists.isNotEmpty() -> { {
                                        if (summary.artists.size > 1) artistChoices = summary.artists
                                        else summary.artists.first().let { (id, name) -> onPush(NcmRoute.Artist(id.takeIf { it > 0L }, name)) }
                                    } }
                                    data?.ownerId?.let { it > 0 } == true -> { { onPush(NcmRoute.Profile(data.ownerId)) } }
                                    data?.artistId?.let { it > 0 } == true -> { { onPush(NcmRoute.Artist(data.artistId, summary.creator)) } }
                                    else -> null
                                }
                                Text(
                                    summary.creator + if (byline != null) " ›" else "",
                                    Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).then(if (byline != null) Modifier.clickable(onClickLabel = if (summary.kind == NeteaseCollectionKind.ALBUM) "选择作曲人" else null, onClick = byline) else Modifier),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurface.copy(alpha = .8f),
                                    maxLines = if (summary.kind == NeteaseCollectionKind.ALBUM) Int.MAX_VALUE else 1,
                                )
                            }
                            Text(
                                listOfNotNull(
                                    (songs.size.takeIf { it > 0 } ?: summary.trackCount.takeIf { it > 0 })?.let { "$it 首" },
                                    summary.playCount.takeIf { it > 0 }?.let { "播放 " + playCountLabel(it) },
                                    summary.note.takeIf(String::isNotBlank),
                                ).joinToString(" · "),
                                Modifier.padding(top = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    val tags = data?.tags.orEmpty()
                    if (tags.isNotEmpty()) {
                        FlowRow(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            tags.forEach { Badge(it) }
                        }
                    }
                    val description = data?.description.orEmpty()
                    if (description.isNotBlank()) {
                        Text(
                            description,
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp).expandable().clip(RoundedCornerShape(10.dp)).clickable { expanded = !expanded },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = if (expanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val actionTextMeasurer = rememberTextMeasurer()
                    val actionTextHeight = listOf("播放全部", "随机播放").maxOf {
                        actionTextMeasurer.measure(it, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1).size.height
                    }
                    val actionHeight = maxOf(40.dp, with(LocalDensity.current) { actionTextHeight.toDp() } + 16.dp)
                    CollectionActionLayout(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                        play = { PillButton("播放全部", { if (songs.isNotEmpty()) play(0, false) }, icon = Icons.Rounded.PlayArrow, enabled = songs.isNotEmpty(), height = actionHeight, horizontalPadding = if (summary.kind == NeteaseCollectionKind.ALBUM) 12.dp else 18.dp) },
                        shuffle = { PillButton("随机播放", { if (songs.isNotEmpty()) play(0, true) }, icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL, enabled = songs.isNotEmpty(), height = actionHeight, horizontalPadding = if (summary.kind == NeteaseCollectionKind.ALBUM) 12.dp else 18.dp) },
                        keepActionsInline = summary.kind == NeteaseCollectionKind.ALBUM,
                        actions = {
                            Row(
                                Modifier.then(if (sortedMode) Modifier.fillMaxWidth() else Modifier),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (sortedMode) {
                                    OnlineSortPill(sortMode, sortDesc) { mode ->
                                        if (mode == sortMode) sortDesc = !sortDesc else {
                                            sortMode = mode
                                            sortDesc = false
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                }
                                ButtonGroup(8.dp) {
                                if (sortedMode) {
                                    OlbyineIconButton(
                                        Icons.Rounded.FilterList,
                                        songFilter?.let { "筛选中：${PlaylistFilter.label(it)}" } ?: "筛选歌曲",
                                        { filterSheet = true },
                                        modifier = Modifier.requiredSize(48.dp),
                                        size = 48.dp,
                                        iconSize = 20.dp,
                                        tint = if (songFilter != null) controlAccent() else MaterialTheme.colorScheme.onSurface,
                                    )
                                    OlbyineIconButton(Icons.Rounded.Share, "分享", { shareNeteaseCollection(context, summary) }, modifier = Modifier.requiredSize(48.dp), size = 48.dp, iconSize = 20.dp)
                                }
                                if (summary.kind == NeteaseCollectionKind.ALBUM) {
                                    OlbyineIconButton(Icons.Rounded.Forum, "评论", { commentsFor = true }, modifier = Modifier.requiredSize(48.dp), size = 48.dp, iconSize = 20.dp)
                                }
                                if (client.signedIn && (summary.kind == NeteaseCollectionKind.ALBUM || (summary.kind == NeteaseCollectionKind.PLAYLIST && !summary.own))) {
                                    val on = (saved ?: data?.saved) == true
                                    OlbyineIconButton(
                                        if (on) Icons.Rounded.Check else Icons.Rounded.LibraryAdd,
                                        if (on) "取消收藏" else "收藏",
                                        {
                                            if (on) {
                                                unsaveConfirm = true
                                            } else {
                                                saved = true
                                                scope.launch {
                                                    val ok = runCatching {
                                                        if (summary.kind == NeteaseCollectionKind.ALBUM) client.setAlbumSaved(summary.id, true) else client.setPlaylistSaved(summary.id, true)
                                                    }.isSuccess
                                                    if (!ok) saved = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.requiredSize(48.dp),
                                        size = 48.dp,
                                        iconSize = 20.dp,
                                    )
                                }
                                }
                            }
                        },
                    )
                    if (allSongs.size > 8) {
                        OlbyineSearchField(query, { query = it }, if (summary.kind == NeteaseCollectionKind.ALBUM) "在专辑中搜索" else "在歌单中搜索",
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 6.dp))
                    }
                    val resumePoint = LocalCollectionResume.current?.invoke(resumeKey)
                    val resumeCollection = LocalResumeCollection.current
                    if (resumePoint != null && resumeCollection != null && LocalActiveCollection.current != resumeKey) {
                        CollectionResumeRow(resumePoint, Modifier.padding(top = 8.dp)) { resumeCollection(resumeKey, allSongs) }
                    }
                }
                }
            }
        }
        if (data == null && loaded.loading) skeletonRows(10)
        else if (data == null) item(key = "state") { LoadingOrError(false, loaded.error, retry, itemMotion()) }
        else if (songs.isEmpty() && query.isNotBlank()) item(key = "none") {
            Text("没有找到「$query」", itemMotion().fillMaxWidth().padding(24.dp), color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (albumEntries.isNotEmpty()) {
            itemsIndexed(albumEntries, key = { index, entry ->
                when (entry) {
                    is NeteaseAlbumEntry.Header -> "h$index:${entry.title}"
                    is NeteaseAlbumEntry.Track -> "t$index:${entry.song.id}"
                }
            }) { _, entry ->
                when (entry) {
                    is NeteaseAlbumEntry.Header -> AlbumSectionHeader(entry.title, itemMotion())
                    is NeteaseAlbumEntry.Track -> songRow(itemMotion(), entry.index, entry.song, entry.number)
                }
            }
        } else {
            itemsIndexed(songs, key = { index, _ -> songKeys[index] }) { index, song -> songRow(itemMotion().sortSlide(slide, songKeys[index]), index, song, null) }
        }
        if (data != null && !data.complete) item(key = "more") {
            Box(itemMotion().fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) { OlbyineSpinner() }
        }
        item(key = "bottom") { Spacer(Modifier.navigationBarsPadding()) }
    }
    }
    GlassFrom(listGlass) {
    val currentAt = remember(songs, albumEntries, currentTrackId, data == null) {
        val at = if (currentTrackId == null || data == null) -1
        else if (albumEntries.isNotEmpty()) albumEntries.indexOfFirst { it is NeteaseAlbumEntry.Track && NeteaseSong.trackId(it.song.id) == currentTrackId }
        else songs.indexOfFirst { NeteaseSong.trackId(it.id) == currentTrackId }
        if (at < 0) -1 else at + 1
    }
    LocateCurrentButton(
        listState, currentAt,
        Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 14.dp + overlayBottomInset()), enabled = !selecting,
    )
    androidx.compose.animation.AnimatedVisibility(
        visible = selecting,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it },
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        SongSelectionBar(
            toolbarSource = toolbarSource,
            count = chosen.size,
            total = songs.size,
            removable = summary.own && summary.kind != NeteaseCollectionKind.ARTIST,
            onSelectAll = {
                if (chosen.size == songs.size) chosen.clear() else { chosen.clear(); songs.forEach { chosen += it.id } }
            },
            onClose = { selecting = false; chosen.clear() },
            onPlayNext = {
                val picked = songs.filter { it.id in chosen }
                if (picked.isNotEmpty()) { onPlayNext(picked); selecting = false; chosen.clear() }
            },
            onSave = { if (chosen.isNotEmpty()) savePicker = true },
            onDownload = {
                val picked = songs.filter { it.id in chosen }
                if (downloadMany != null) downloadMany(picked) else picked.forEach(onDownloadSong)
                selecting = false
                chosen.clear()
            },
            onRemove = {
                if (songs.any { it.id in chosen }) removeConfirm = true
            },
            modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp),
        )
    }
    }
    }
    }
    if (unsaveConfirm) {
        val isAlbum = summary.kind == NeteaseCollectionKind.ALBUM
        ConfirmDialog(
            title = "取消收藏？",
            message = if (isAlbum) "《${summary.name}》会从收藏的专辑里移除，专辑本身仍然保留。"
            else "「${summary.name}」会从收藏的歌单里移除，歌单本身仍然保留。",
            confirmLabel = "取消收藏",
            onConfirm = {
                saved = false
                scope.launch {
                    val ok = runCatching {
                        if (isAlbum) client.setAlbumSaved(summary.id, false) else client.setPlaylistSaved(summary.id, false)
                    }.isSuccess
                    if (!ok) saved = true
                }
            },
            onDismiss = { unsaveConfirm = false },
        )
    }
    if (removeConfirm) {
        val ids = songs.filter { it.id in chosen }.map { it.id }
        ConfirmDialog(
            title = "从歌单移出？",
            message = "选中的 ${ids.size} 首歌会从「${summary.name}」里移出，歌曲本身不受影响。",
            confirmLabel = "移出",
            onConfirm = {
                scope.launch {
                    runCatching { client.removeFromPlaylist(target.id, ids) }
                        .onSuccess { retry() }
                        .onFailure { notice(context, it.message ?: "移除失败") }
                    selecting = false
                    chosen.clear()
                }
            },
            onDismiss = { removeConfirm = false },
        )
    }
    artistChoices?.let { artists ->
        ArtistSelectionDialog(
            artists = artists.map { (id, name) -> id.takeIf { it > 0L } to name },
            onDismissRequest = { artistChoices = null },
            onSelect = { id, name -> onPush(NcmRoute.Artist(id, name)) },
        )
    }
    if (commentsFor) {
        NeteaseCommentsSheet(client, client.albumThread(summary.id), summary.name, onDismiss = { commentsFor = false })
    }
    CoverPreviewOverlay(
        request = coverPreview,
        onDismiss = { coverPreview = null },
        onMessage = { msg -> notice(context, msg) },
        saveToGallery = { ctx, bmp, name -> ShareCard.save(ctx, bmp, name) },
    )
    if (savePicker) {
        val (lists, _) = rememberLoad(Unit) { client.playlists() }
        GlassBottomSheet(onDismissRequest = { savePicker = false }, protectContentScroll = true) {
            Column(Modifier.fillMaxWidth().pageVerticalScroll(rememberScrollState())) {
            Text("收藏到歌单", Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
            lists.value.orEmpty().filter { it.own || true }.forEach { playlist ->
                PickerRow(
                    leading = {
                        UrlImage(playlist.coverUrl, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))) {
                            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)))
                        }
                    },
                    title = playlist.name,
                    subtitle = "${playlist.trackCount} 首",
                    onClick = {
                        savePicker = false
                        val ids = songs.filter { it.id in chosen }.map { it.id }
                        scope.launch {
                            runCatching { client.addToPlaylist(playlist.id, ids) }
                                .onSuccess { notice(context, "已加入「${playlist.name}」") }
                                .onFailure { notice(context, it.message ?: "收藏失败") }
                            selecting = false
                            chosen.clear()
                        }
                    },
                )
            }
            Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
}

@Composable
private fun BarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .35f)
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StyledIcon(icon, label, Modifier.size(20.dp), tint = tint)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

private class SongAction(
    val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val enabled: Boolean, val run: () -> Unit,
)

@Composable
private fun VendorSongToolbar(
    count: Int, actions: List<SongAction>, modifier: Modifier, source: com.itos.coui.backdrop.CouiBackdrop?,
) {
    val colors = MaterialTheme.colorScheme
    val title = "已选 $count 首"
    if (android.os.Build.VERSION.SDK_INT >= 34 && couiStyle() && source != null) {
        val renderer = remember { runCatching { com.itos.coui.effect.CouiFloatingRenderer.standalone() }.getOrNull() }
        if (renderer != null) {
            Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, Modifier.background(colors.surfaceContainer, CircleShape).padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                com.itos.coui.floatingtoolbar.FloatingToolbar(
                    items = actions.mapIndexed { index, action ->
                        com.itos.coui.floatingtoolbar.CouiFloatingToolbarItem(index, action.label, styledVector(action.icon), action.enabled)
                    },
                    onItemClick = { i -> actions.getOrNull(i)?.takeIf { it.enabled }?.run?.invoke() },
                    style = com.itos.coui.floatingtoolbar.CouiFloatingToolbarDefaults.style().copy(material = couiBarMaterial()),
                    backdrop = source, renderer = renderer,
                )
            }
            return
        }
    }
    VendorToolbar(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Overline(title)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                actions.forEach { action -> BarAction(action.icon, action.label, action.run, action.enabled) }
            }
        }
    }
}

@Composable
internal fun SongSelectionBar(
    count: Int,
    total: Int,
    removable: Boolean,
    onSelectAll: () -> Unit,
    onClose: () -> Unit,
    onPlayNext: () -> Unit,
    onSave: () -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    downloadable: Boolean = true,
    toolbarSource: com.itos.coui.backdrop.CouiBackdrop? = null,
) {
    val colors = MaterialTheme.colorScheme
    if (miuixStyle() || couiStyle()) {
        val actions = buildList {
            add(SongAction("退出", Icons.Rounded.Close, true, onClose))
            add(SongAction(if (count == total && total > 0) "取消全选" else "全选", Icons.Rounded.SelectAll, true, onSelectAll))
            add(SongAction("下一首", Icons.AutoMirrored.Rounded.PlaylistPlay, count > 0, onPlayNext))
            add(SongAction("收藏歌单", Icons.AutoMirrored.Rounded.PlaylistAdd, count > 0, onSave))
            if (downloadable) add(SongAction("下载", Icons.Rounded.FileDownload, count > 0, onDownload))
            if (removable) add(SongAction("移除", Icons.Rounded.Delete, count > 0, onRemove))
        }
        VendorSongToolbar(count, actions, modifier, toolbarSource)
        return
    }
    // 六个按钮已经占满一行，计数单独放一行，避免被挤成零宽后逐字换行把整条栏撑高
    Column(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).glassPlate(colors.surfaceContainerHigh, shape = RoundedCornerShape(24.dp), corner = 24.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "已选 $count 首",
            Modifier.padding(top = 2.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BarAction(Icons.Rounded.Close, "退出", onClose)
            BarAction(Icons.Rounded.SelectAll, if (count == total && total > 0) "取消全选" else "全选", onSelectAll)
            BarAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "下一首", onPlayNext, enabled = count > 0)
            BarAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "收藏歌单", onSave, enabled = count > 0)
            if (downloadable) BarAction(Icons.Rounded.FileDownload, "下载", onDownload, enabled = count > 0)
            if (removable) BarAction(Icons.Rounded.Delete, "移除", onRemove, enabled = count > 0)
        }
    }
}

// 多选时盖在封面上的勾选标记，代替整行的圆角色块
@Composable
internal fun SelectionCover(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val scrim by androidx.compose.animation.animateColorAsState(
        if (selected) controlAccent().copy(alpha = .62f) else Color.Black.copy(alpha = .28f),
        tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut),
        label = "select-cover",
    )
    Box(modifier.clip(softCorner(10.dp)).background(scrim), contentAlignment = Alignment.Center) {
        SwapContent(selected, contentAlignment = Alignment.Center) { on ->
            val mark = Modifier.size(24.dp).semantics { contentDescription = if (on) "已选择" else "未选择" }
            if (miuixStyle()) MiuixCheckMark(on, mark)
            else if (couiStyle()) CouiCheckMark(on, mark)
            else StyledIcon(
                if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                if (on) "已选择" else "未选择",
                Modifier.size(24.dp),
                tint = Color.White,
            )
        }
    }
}

@Composable
internal fun AlbumSectionHeader(title: String, modifier: Modifier) {
    if (miuixStyle() || couiStyle()) {
        Overline(title, modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 4.dp))
        return
    }
    Text(
        title,
        modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

internal fun filterSongs(songs: List<NeteaseSong>, query: String): List<NeteaseSong> {
    val q = query.trim()
    if (q.isEmpty()) return songs
    return songs.filter { song ->
        song.title.contains(q, ignoreCase = true) || song.album.contains(q, ignoreCase = true) ||
            song.artists.any { it.contains(q, ignoreCase = true) }
    }
}
