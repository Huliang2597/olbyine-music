package com.olbyine.music.ui

import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import android.annotation.SuppressLint
import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ArrowDownward
import com.olbyine.music.SortKeys
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileDownloadDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.olbyine.music.NeteaseLoginUiState
import com.olbyine.music.NeteaseUiState
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSong
import com.olbyine.music.data.QrLoginState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val NeteaseRed = Color(0xFFE5303C)

@Composable
internal fun NeteaseScreen(
    state: NeteaseUiState,
    onlinePlayback: Boolean,
    bottomContentPadding: Dp,
    currentTrackId: String?,
    isPlaying: Boolean,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPlaylist: (NeteasePlaylistSummary) -> Unit,
    onClosePlaylist: () -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
    onLike: (Long) -> Unit,
    onSaveLocal: () -> Unit,
    onOnlinePlayback: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    client: com.olbyine.music.data.NeteaseClient? = null,
    revealSongId: Long? = null,
    onRevealHandled: () -> Unit = {},
    pageStack: PageStackState<NeteasePlaylistSummary>? = null,
    onRemoved: (List<Long>) -> Unit = {},
) {
    val open = state.openPlaylist
    // 页面栈由外层保管：切底栏、打开再关掉网易云艺人页等让这里重新组合时，原来开着的歌单（连同打开进度）原样还在，
    // 不会先露出首页、再从刚才点按的位置放大重播一遍打开动画
    val pages = pageStack ?: remember { PageStackState<NeteasePlaylistSummary>() }
    remember(pages) { if (pages.isEmpty) state.openPlaylist?.let(pages::restore) }
    LaunchedEffect(open) {
        if (open != null && pages.top?.id != open.id) pages.pushFromTouch(open)
        if (open == null && !pages.isEmpty) pages.pop()
    }
    val goBack: () -> Unit = {
        if (pages.size > 1) {
            pages.pop()
            pages.top?.let(onOpenPlaylist)
        } else {
            onClosePlaylist()
        }
    }
    var shown by remember { mutableStateOf(state) }
    if (state.openPlaylist != null) shown = state
    PageStack(
        pages,
        backEnabled = !pages.isEmpty,
        onBack = goBack,
        base = {
            androidx.compose.runtime.CompositionLocalProvider(LocalPageSettled provides (LocalPageSettled.current && pages.entries.isEmpty())) {
                NeteaseHome(state, onlinePlayback, bottomContentPadding, currentTrackId, client, onLogin, onRefresh, onOpenPlaylist, onPlay, onOnlinePlayback, onSignOut)
            }
        },
    ) { playlist ->
        Box(Modifier.fillMaxSize().pageSurface().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}) {
            NeteasePlaylistPage(
                playlist = playlist,
                state = if (shown.openPlaylist?.id == playlist.id) shown else state,
                onlinePlayback = onlinePlayback,
                bottomContentPadding = bottomContentPadding,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                onBack = goBack,
                onPlay = onPlay,
                onLike = onLike,
                onSaveLocal = onSaveLocal,
                revealSongId = revealSongId.takeIf { pages.top?.id == playlist.id },
                onRevealed = onRevealHandled,
                client = client,
                onRemoved = onRemoved,
            )
        }
    }
}
@Composable
private fun NeteaseHome(
    state: NeteaseUiState,
    onlinePlayback: Boolean,
    bottomContentPadding: Dp,
    currentTrackId: String?,
    client: com.olbyine.music.data.NeteaseClient?,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPlaylist: (NeteasePlaylistSummary) -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
    onOnlinePlayback: (Boolean) -> Unit,
    onSignOut: () -> Unit,
) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(NeteaseTab.MINE) }
    val tabs = rememberNeteaseTabs()
    if (tab !in tabs) tab = NeteaseTab.MINE
    val haptics = rememberHaptics()
    // 顶栏浮在内容上，内容滚到顶栏下面时逐级变模糊，不再在顶栏下沿一刀切
    val couiHeader = rememberCouiPageSource()
    val contentSource = if (couiHeader == null) rememberBackdropSource() else null
    OfferBarSource(contentSource, depth = 1)
    val density = LocalDensity.current
    var headerPx by remember { mutableStateOf(0) }
    val headerHeight = with(density) { headerPx.toDp() }
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val headerTint = colors.background.copy(alpha = if (LocalPageBackdrop.current) (if (dark) .52f else .58f) else (if (dark) .80f else .84f))
    // 顶栏显隐：按设置里选的方式，跟着列表滑动收起 / 弹出
    val headerMode = NeteaseTabPrefs.headerMode
    var headerWanted by remember { mutableStateOf(true) }
    var lastScrollAt by remember { mutableStateOf(0L) }
    val scrolledFromTop = remember { floatArrayOf(0f) }
    LaunchedEffect(tab) {
        scrolledFromTop[0] = 0f
        headerWanted = true
    }
    LaunchedEffect(headerMode, lastScrollAt) {
        if (headerMode != "scroll") {
            if (headerMode == "always") headerWanted = true
            return@LaunchedEffect
        }
        if (lastScrollAt == 0L) return@LaunchedEffect
        headerWanted = true
        kotlinx.coroutines.delay(1_500L)
        if (scrolledFromTop[0] < -4f) headerWanted = false
    }
    val headerScroll = remember(headerMode) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                // 记下离顶部滚了多远；到顶时多余的下拉说明已经在最上面
                scrolledFromTop[0] = if (available.y > 0f) 0f else (scrolledFromTop[0] + consumed.y).coerceAtMost(0f)
                when (headerMode) {
                    "scroll" -> if (consumed.y != 0f) lastScrollAt = android.os.SystemClock.uptimeMillis()
                    "direction" -> when {
                        scrolledFromTop[0] > -4f -> headerWanted = true
                        consumed.y < -6f -> headerWanted = false
                        consumed.y > 6f -> headerWanted = true
                    }
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val headerShown by androidx.compose.animation.core.animateFloatAsState(
        if (headerMode == "always" || headerWanted) 1f else 0f,
        androidx.compose.animation.core.tween(280, easing = OlbyineTokens.Motion.easeInOut),
        label = "ncm-header",
    )
    // 搜索页有自己的一整片渐进模糊（从屏幕顶端盖到搜索栏下方），首页这层在搜索页上就不画了：
    // 这层采样的是整页内容，里面就包含搜索页那 5 层模糊，叠在一起每帧要多算二十多次模糊，滑动会卡
    val homeBlur by androidx.compose.animation.core.animateFloatAsState(
        if (tab == NeteaseTab.SEARCH) 0f else 1f,
        tween(150, easing = OlbyineTokens.Motion.easeOut),
        label = "ncm-home-blur",
    )
    val scrollEdge = scrollEdgeBar()
    val underHeader = rememberUnderHeader(tab.name)
    Box(Modifier.fillMaxSize().nestedScroll(headerScroll).then(if (scrollEdge) Modifier.nestedScroll(underHeader.connection) else Modifier)) {
        BounceUnder(underHeader.bounce) {
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.fillMaxSize().glassLayer(contentSource).couiDockSource(couiHeader).sharedRaster(contentSource, couiHeader != null),
            transitionSpec = { fadeIn(tween(150, easing = OlbyineTokens.Motion.easeOut)) togetherWith fadeOut(tween(90, easing = OlbyineTokens.Motion.easeOut)) },
            label = "netease-tab",
        ) { shownTab ->
            androidx.compose.runtime.CompositionLocalProvider(
                LocalNcmHomeTop provides headerHeight,
                LocalNcmHeaderShown provides { headerShown },
                LocalPageSettled provides (LocalPageSettled.current && shownTab == tab && settled()),
            ) {
            val tab = shownTab
            when {
                tab == NeteaseTab.MINE || client == null ->
                    NeteaseMine(state, onlinePlayback, bottomContentPadding, client, onLogin, onRefresh, onOpenPlaylist, onOnlinePlayback, onSignOut)
                tab == NeteaseTab.DISCOVER -> NeteaseDiscover(client, state.account != null, bottomContentPadding, onOpenPlaylist)
                tab == NeteaseTab.CHARTS -> NeteaseCharts(client, bottomContentPadding, onOpenPlaylist)
                tab == NeteaseTab.SEARCH -> NeteaseSearch(client, bottomContentPadding, currentTrackId, onOpenPlaylist) { songs, index -> onPlay(songs, index, false) }
                tab == NeteaseTab.EVENTS -> NeteaseEvents(client, state.account != null, bottomContentPadding, currentTrackId, onLogin, onPlay)
                tab == NeteaseTab.RECENT -> NeteaseRecent(client, state.account != null, bottomContentPadding, currentTrackId, onLogin, onPlay)
                else -> NeteaseMessages(client, state.account != null, bottomContentPadding, onLogin)
            }
            }
        }
        }
        // 渐进模糊层：比顶栏多出 28dp 的过渡带，越往上越糊、底色越实
        if (headerPx > 0 && couiHeader != null) {
            CouiTopFrost(
                couiHeader, Modifier.fillMaxWidth().height(headerHeight + 28.dp),
                reveal = { headerShown * homeBlur },
            )
        } else if (headerPx > 0 && contentSource != null && scrollEdge) {
            val reveal = rememberHeaderReveal(underHeader.covered)
            ScrollEdge(
                contentSource, headerHeight, WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                progress = { reveal() * headerShown * homeBlur },
                shift = { -headerPx * (1f - headerShown) },
            )
        } else if (headerPx > 0 && contentSource != null) {
            Box(
                Modifier.fillMaxWidth().height(headerHeight + 28.dp)
                    .graphicsLayer { translationY = -size.height * .35f * (1f - headerShown) }
                    .gradualBlur(contentSource, BlurEdge.TOP, strength = 22.dp, layers = 5, tint = headerTint, solid = headerHeight * .55f, reveal = { headerShown * homeBlur }),
            )
        }
        GlassFrom(contentSource) {
        Column(
            Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }
                .graphicsLayer {
                    translationY = -size.height * (1f - headerShown)
                    alpha = headerShown
                },
        ) {
            if (miuixStyle() || couiStyle()) VendorHeader("网易云音乐", null, insetStatusBar = true, hasFrost = true) { LocalStreamingSwitch.current?.invoke() }
            else Row(Modifier.statusBarsPadding().padding(start = 20.dp, top = 18.dp, end = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("网易云音乐", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                LocalStreamingSwitch.current?.invoke()
            }
            PillTabs(
                tabs.map { it to it.label },
                tab,
                { haptics.tick(HapticArea.MENUS); tab = it },
                Modifier.padding(bottom = if (couiHeader != null) 2.dp else 10.dp),
                couiBackdrop = couiHeader,
            )
        }
        }
    }
}

/** 网易云首页顶栏的高度：各个标签页把它加到列表顶部留白里，内容可以滚到顶栏下面。 */
internal val LocalNcmHomeTop = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** 网易云首页顶栏当前显示了多少（1 全显示，0 收起）：搜索页的搜索栏跟着一起收。 */
internal val LocalNcmHeaderShown = androidx.compose.runtime.compositionLocalOf<() -> Float> { { 1f } }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun NeteaseMine(
    state: NeteaseUiState,
    onlinePlayback: Boolean,
    bottomContentPadding: Dp,
    client: com.olbyine.music.data.NeteaseClient?,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onOpenPlaylist: (NeteasePlaylistSummary) -> Unit,
    onOnlinePlayback: (Boolean) -> Unit,
    onSignOut: () -> Unit,
) {
    val account = state.account
    val profileClient = client
    val profileUserId = account?.userId
    val (profileState, retryProfile) = rememberLoad(profileUserId, profileClient) {
        val source = profileClient
        val userId = profileUserId
        if (source == null || userId == null) null else source.userProfile(userId)
    }
    val liked = state.playlists.firstOrNull { it.liked }
    val own = state.playlists.filter { it.own && !it.liked }
    val saved = state.playlists.filter { !it.own && !it.liked }
    var ownExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var savedExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadMany = LocalNeteaseDownloadMany.current
    var menuTarget by remember { mutableStateOf<NeteasePlaylistSummary?>(null) }
    var editing by remember { mutableStateOf<NeteasePlaylistSummary?>(null) }
    var deleting by remember { mutableStateOf<NeteasePlaylistSummary?>(null) }
    var unsubscribing by remember { mutableStateOf<NeteasePlaylistSummary?>(null) }
    val toast: (String) -> Unit = { message -> notice(context, message) }
    val downloadPlaylist: (NeteasePlaylistSummary) -> Unit = { playlist ->
        val source = client
        if (source == null) toast("请先登录网易云音乐") else scope.launch {
            toast("正在获取「${playlist.name}」…")
            val songs = runCatching { source.playlistSongs(playlist.id) }.getOrNull()
            val sink = downloadMany
            when {
                songs.isNullOrEmpty() -> toast("这个歌单没有可下载的歌曲")
                sink == null -> toast("下载功能不可用")
                else -> {
                    sink(songs)
                    toast("已开始下载 ${songs.size} 首")
                }
            }
        }
    }
    PullRefresh(state.loading, onRefresh, LocalNcmHomeTop.current, enabled = account != null) {
    LazyVerticalGrid(
        overscrollEffect = pageOverscroll(),
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = LocalNcmHomeTop.current, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (account == null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "login") { LoginCard(onLogin) }
            return@LazyVerticalGrid
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "account") {
            Column(
                Modifier.fillMaxWidth().cardSurface(24.dp, MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .78f))
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val openProfile = LocalNeteaseProfile.current
                    UrlImage(account.avatarUrl, Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable { openProfile?.invoke(account.userId) })
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(account.nickname, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (account.vipType > 0) {
                                Spacer(Modifier.width(6.dp))
                                Badge("VIP", color = NeteaseRed, filled = true)
                            }
                        }
                        Text(
                            "${state.playlists.size} 个歌单",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val profileStyle = LocalStyleSpec.current.style
                    val signOutIconSize = when (profileStyle) {
                        com.olbyine.music.data.UiStyle.IOS -> 24.dp
                        com.olbyine.music.data.UiStyle.HYPEROS -> 22.2.dp
                        com.olbyine.music.data.UiStyle.COLOROS -> 20.dp
                        com.olbyine.music.data.UiStyle.MATERIAL -> 18.dp
                    }
                    val signOutIconOffset = if (profileStyle == com.olbyine.music.data.UiStyle.IOS) 2.7.dp else 0.dp
                    GhostIconButton(Icons.Rounded.Refresh, "刷新", onRefresh, size = 40.dp, iconSize = 20.dp, glass = true)
                    Box(
                        Modifier.size(40.dp).offset(x = (-4).dp).clip(CircleShape).pressable(label = "退出登录", onClick = onSignOut),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.offset(y = signOutIconOffset)) {
                            IconSwap(Icons.AutoMirrored.Rounded.Logout, "退出登录", signOutIconSize, MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val profile = profileState.value
                if (profile == null && profileState.error != null) {
                    LibraryListRow(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .clickable { retryProfile() },
                        PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(profileState.error.orEmpty(), Modifier.weight(1f), style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("重试", style = MaterialTheme.typography.labelLarge, color = controlAccent())
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().clip(softCorner(16.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .04f))
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MineStatCell(profile?.follows?.takeIf { it > 0 }?.let { playCountLabel(it.toLong()) }, "关注", Modifier.weight(1f))
                        MineStatCell(profile?.followers?.takeIf { it > 0 }?.let { playCountLabel(it.toLong()) }, "粉丝", Modifier.weight(1f))
                        MineStatCell(profile?.level?.takeIf { it > 0 }?.let { "Lv.$it" }, "等级", Modifier.weight(1f))
                        MineStatCell(profile?.listened?.takeIf { it > 0 }?.let { playCountLabel(it.toLong()) + " 首" }, "听歌", Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(12.dp))
                LibraryListRow(
                    Modifier.fillMaxWidth().clip(softCorner(16.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f))
                        .clickable { onOnlinePlayback(!onlinePlayback) },
                    PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    StyledIcon(Icons.Rounded.Cloud, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("在线播放", style = libraryTitleStyle())
                        Text(
                            if (onlinePlayback) "曲库里没有的歌从网易云在线播放" else "只播放本地曲库里已有的歌曲",
                            style = librarySummaryStyle(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OlbyineSwitch(onlinePlayback, onOnlinePlayback)
                }
                NeteaseMineShortcuts(account.userId)
            }
        }
        if (state.loading && state.playlists.isEmpty()) skeletonCards(6)
        state.message?.let { message ->
            item(span = { GridItemSpan(maxLineSpan) }, key = "message") {
                Text(message, itemMotion().padding(8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (liked != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "liked") { MotionItem { LikedCard(liked) { onOpenPlaylist(liked) } } }
        }
        if (own.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "own-title") { Overline("创建的歌单", itemMotion().padding(start = 6.dp, top = 14.dp, bottom = 2.dp)) }
            val ownShown = if (ownExpanded) own else own.take(9)
            itemsIndexed(ownShown, key = { index, it -> "own:$index:${it.id}" }) { _, playlist ->
                MotionItem {
                    var tileAnchor by remember(playlist.id) { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
                    Box(Modifier.onGloballyPositioned { tileAnchor = it }) {
                        PlaylistTile(playlist, { onOpenPlaylist(playlist) }, onLongClick = { menuTarget = playlist })
                        Box(Modifier.align(Alignment.TopStart)) {
                        OlbyineAnchorMenu(expanded = menuTarget?.id == playlist.id, onDismissRequest = { menuTarget = null }, anchor = tileAnchor) {
                            Text(
                                playlist.name,
                                Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            GlassMenuItem("下载", {
                                menuTarget = null
                                downloadPlaylist(playlist)
                            }, icon = Icons.Rounded.Download)
                            GlassMenuItem("分享", {
                                menuTarget = null
                                shareNeteaseCollection(context, playlist)
                            }, icon = Icons.Rounded.Share)
                            GlassMenuItem("编辑歌单信息", {
                                menuTarget = null
                                editing = playlist
                            }, icon = Icons.Rounded.Edit)
                            GlassMenuItem("删除歌单", {
                                menuTarget = null
                                deleting = playlist
                            }, icon = Icons.Rounded.DeleteOutline, destructive = true)
                        }
                        }
                    }
                }
            }
            if (own.size > 9) {
                item(key = "own-more") {
                    MotionItem {
                        MoreTile(if (ownExpanded) "收起" else "显示更多", if (ownExpanded) 0 else own.size - 9, ownExpanded) { ownExpanded = !ownExpanded }
                    }
                }
            }
        }
        if (saved.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "saved-title") { Overline("收藏的歌单", itemMotion().padding(start = 6.dp, top = 14.dp, bottom = 2.dp)) }
            val savedShown = if (savedExpanded) saved else saved.take(9)
            itemsIndexed(savedShown, key = { index, it -> "saved:$index:${it.id}" }) { _, playlist ->
                MotionItem {
                    var tileAnchor by remember(playlist.id) { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
                    Box(Modifier.onGloballyPositioned { tileAnchor = it }) {
                        PlaylistTile(playlist, { onOpenPlaylist(playlist) }, onLongClick = { menuTarget = playlist })
                        Box(Modifier.align(Alignment.TopStart)) {
                        OlbyineAnchorMenu(expanded = menuTarget?.id == playlist.id, onDismissRequest = { menuTarget = null }, anchor = tileAnchor) {
                            Text(
                                playlist.name,
                                Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            GlassMenuItem("下载", {
                                menuTarget = null
                                downloadPlaylist(playlist)
                            }, icon = Icons.Rounded.Download)
                            GlassMenuItem("分享", {
                                menuTarget = null
                                shareNeteaseCollection(context, playlist)
                            }, icon = Icons.Rounded.Share)
                            GlassMenuItem("取消收藏", {
                                menuTarget = null
                                unsubscribing = playlist
                            }, icon = Icons.Rounded.BookmarkRemove)
                        }
                        }
                    }
                }
            }
            if (saved.size > 9) {
                item(key = "saved-more") {
                    MotionItem {
                        MoreTile(if (savedExpanded) "收起" else "显示更多", if (savedExpanded) 0 else saved.size - 9, savedExpanded) { savedExpanded = !savedExpanded }
                    }
                }
            }
        }
    }
    }
    editing?.let { playlist ->
        val source = client
        if (source != null) {
            PlaylistEditDialog(source, playlist, onDismiss = { editing = null }, onSaved = {
                toast("「${playlist.name}」已更新")
                onRefresh()
            })
        }
    }
    deleting?.let { playlist ->
        OlbyineDialog(
            onDismissRequest = { deleting = null },
            title = "删除歌单？",
            confirmButton = {
                val close = LocalGlassDialogDismiss.current ?: { deleting = null }
                GlassTextButton(destructive = true, onClick = {
                    val source = client
                    if (source == null) {
                        deleting = null
                        toast("请先登录网易云音乐")
                    } else scope.launch {
                        val done = runCatching { source.deletePlaylist(playlist.id) }
                        if (done.isSuccess) {
                            toast("已删除「${playlist.name}」")
                            onRefresh()
                        } else toast(done.exceptionOrNull()?.message ?: "删除失败")
                        close()
                    }
                }) { Text("删除") }
            },
            dismissButton = { GlassTextButton(onClick = { deleting = null }) { Text("取消") } },
        ) { Text("「${playlist.name}」会从你的网易云账号里删除，无法恢复。") }
    }
    unsubscribing?.let { playlist ->
        OlbyineDialog(
            onDismissRequest = { unsubscribing = null },
            title = "取消收藏？",
            confirmButton = {
                val close = LocalGlassDialogDismiss.current ?: { unsubscribing = null }
                GlassTextButton(onClick = {
                    val source = client
                    if (source == null) {
                        unsubscribing = null
                        toast("请先登录网易云音乐")
                    } else scope.launch {
                        val done = runCatching { source.setPlaylistSaved(playlist.id, false) }
                        if (done.isSuccess) {
                            toast("已取消收藏「${playlist.name}」")
                            onRefresh()
                        } else toast(done.exceptionOrNull()?.message ?: "取消收藏失败")
                        close()
                    }
                }) { Text("取消收藏") }
            },
            dismissButton = { GlassTextButton(onClick = { unsubscribing = null }) { Text("取消") } },
        ) { Text("「${playlist.name}」会从收藏的歌单里移除，歌单本身仍然保留。") }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlaylistEditDialog(
    client: com.olbyine.music.data.NeteaseClient,
    playlist: NeteasePlaylistSummary,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(playlist.id) { mutableStateOf(playlist.name) }
    var desc by rememberSaveable(playlist.id) { mutableStateOf("") }
    val chosenTags = remember(playlist.id) { mutableStateListOf<String>() }
    val (groups, retryGroups) = rememberLoad(Unit) { client.playlistCategories() }
    var loaded by remember(playlist.id) { mutableStateOf(false) }
    var coverBytes by remember(playlist.id) { mutableStateOf<ByteArray?>(null) }
    var coverPreview by remember(playlist.id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(playlist.id) {
        runCatching { client.playlistMeta(playlist.id) }
            .onSuccess { meta ->
                if (!loaded) {
                    name = meta.name
                    desc = meta.desc
                    chosenTags.clear()
                    chosenTags += meta.tags
                    loaded = true
                }
            }
            .onFailure { error = it.message ?: "读取歌单信息失败" }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val source = context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: error("无法读取这张图片")
                    val long = maxOf(source.width, source.height)
                    val ratio = if (long > 720) 720f / long else 1f
                    val scaled = if (ratio < 1f) {
                        android.graphics.Bitmap.createScaledBitmap(
                            source,
                            (source.width * ratio).toInt().coerceAtLeast(1),
                            (source.height * ratio).toInt().coerceAtLeast(1),
                            true,
                        )
                    } else source
                    java.io.ByteArrayOutputStream().use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        out.toByteArray()
                    }
                }.getOrNull()
            }
            if (bytes == null) {
                error = "读取这张图片失败"
            } else {
                coverBytes = bytes
                coverPreview = withContext(Dispatchers.IO) {
                    runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                }
                error = null
            }
        }
    }
    OlbyineDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = "编辑歌单信息",
        confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(enabled = !saving && name.isNotBlank(), loading = saving, onClick = {
                saving = true
                error = null
                scope.launch {
                    val done = runCatching {
                        client.updatePlaylist(
                            playlist.id,
                            name.trim(),
                            desc.trim(),
                            chosenTags.toList(),
                        )
                        coverBytes?.let { bytes ->
                            client.setPlaylistCover(playlist.id, client.uploadPlaylistCover(bytes))
                        }
                    }
                    saving = false
                    if (done.isSuccess) {
                        onSaved()
                        close()
                    } else error = done.exceptionOrNull()?.message ?: "保存失败"
                }
            }) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("取消") } },
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(84.dp).clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(enabled = !saving) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                contentAlignment = Alignment.Center,
            ) {
                val preview = coverPreview
                if (preview != null) {
                    Image(preview, "封面预览", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    UrlImage(playlist.coverUrl?.let { "$it?param=240y240" }, Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.height(8.dp))
            PillButton(
                "更换封面",
                { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                icon = Icons.Rounded.PhotoCamera,
                style = PillStyle.TONAL,
                height = 32.dp,
            )
            Spacer(Modifier.height(10.dp))
            OlbyineTextField(name, { name = it }, "名称", Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth().clip(softCorner(14.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f))
                    .heightIn(max = 150.dp)
                    .pageVerticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    "分类（最多 3 个，已选 ${chosenTags.size}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val list = groups.value
                if (list == null) LoadingOrError(groups.loading, groups.error, retryGroups)
                list.orEmpty().forEach { (group, names) ->
                    Text(group, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        names.forEach { tag ->
                            val on = tag in chosenTags
                            if (vendorSettings()) VendorChip(tag, on) { if (on) chosenTags.remove(tag) else if (chosenTags.size < 3) chosenTags += tag }
                            else Text(
                                tag,
                                Modifier.glassPlate(if (on) controlAccent() else MaterialTheme.colorScheme.onSurface.copy(alpha = .07f), shape = CircleShape, live = false)
                                    .clickable { if (on) chosenTags.remove(tag) else if (chosenTags.size < 3) chosenTags += tag }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (on) onControlAccent() else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                val extras = chosenTags.filter { tag -> list.orEmpty().none { tag in it.second } }
                if (extras.isNotEmpty()) {
                    Text("已选（非官方标签）", Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        extras.forEach { tag ->
                            if (vendorSettings()) VendorChip(tag, true) { chosenTags.remove(tag) }
                            else Text(
                                tag,
                                Modifier.glassPlate(controlAccent(), shape = CircleShape, live = false)
                                    .clickable { chosenTags.remove(tag) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = onControlAccent(),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OlbyineTextField(desc, { desc = it }, "简介", Modifier.fillMaxWidth(), minLines = 2)
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun MineStatCell(value: String?, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value ?: "—",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun LoginCard(onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(softCorner(20.dp))
            .background(Brush.linearGradient(listOf(NeteaseRed.copy(alpha = .9f), Color(0xFFB0213A))))
            .padding(22.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            StyledIcon(Icons.Rounded.Cloud, null, Modifier.size(30.dp), tint = Color.White)
        }
        Spacer(Modifier.height(16.dp))
        Text("登录网易云音乐", style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = titleWeight(FontWeight.SemiBold))
        Spacer(Modifier.height(6.dp))
        Text(
            "登录后可以收听你创建和收藏的歌单、「我喜欢的音乐」，红心会同步回网易云。能播放什么由网易云按你的账号决定（会员歌曲需要会员）。凭据只保存在本机，只发送给网易云。",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = .86f),
        )
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.height(44.dp).clip(CircleShape).background(Color.White).clickable(onClick = onLogin).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("登录", style = MaterialTheme.typography.labelLarge, color = NeteaseRed, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LikedCard(playlist: NeteasePlaylistSummary, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(softCorner(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFFF4D6D), Color(0xFFB72A6F))))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            StyledIcon(Icons.Rounded.Favorite, null, Modifier.size(32.dp), tint = Color.White)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("我喜欢的音乐", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = titleWeight(FontWeight.SemiBold))
            Text("${playlist.trackCount} 首", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .85f))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            StyledIcon(Icons.Rounded.PlayArrow, "打开", tint = Color(0xFFD7335F))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PlaylistTile(playlist: NeteasePlaylistSummary, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    LibraryCard(Modifier.fillMaxWidth().clip(softCorner(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        UrlImage(
            playlist.coverUrl?.let { "$it?param=400y400" },
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
        Text(playlist.name, Modifier.padding(start = 2.dp, top = 8.dp), style = libraryTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOf("${playlist.trackCount} 首", playlist.creator.takeIf { !playlist.own }).filterNotNull().joinToString(" · "),
            Modifier.padding(start = 2.dp),
            style = librarySummaryStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 网易云歌曲行右侧的爱心：长按菜单在所有页面都是同一份（多选、收藏到歌单、下一首、播放列表、下载、分享、歌手页、专辑页） */
@Composable
internal fun NeteaseSongHeart(song: NeteaseSong, liked: Boolean, onToggle: () -> Unit) {
    val download = LocalNeteaseDownload.current
    val openArtist = LocalOpenArtist.current
    val openArtistWith = LocalOpenArtistWith.current
    val openLink = LocalNeteaseLinks.current
    val context = LocalContext.current
    val track = remember(song) { song.toTrack() }
    val open: ((Long?, String) -> Unit)? = if (openArtist != null || openArtistWith != null) ({ id, name ->
        if (openArtistWith != null) openArtistWith(id, name, song.artistIds.zip(song.artists).filter { it.first > 0L })
        else openArtist?.invoke(id, name)
    }) else null
    HeartWithMenu(
        track = { track },
        liked = liked,
        onToggle = onToggle,
        likedColor = NeteaseRed,
        idleColor = MaterialTheme.colorScheme.onSurfaceVariant,
        iconSize = 20.dp,
        minSize = 40.dp,
        onOpenArtist = open?.let { go -> ({ go(song.artistIds.firstOrNull(), song.artists.firstOrNull().orEmpty()) }) },
        artistChoices = { song.artistIds.zip(song.artists) },
        onOpenArtistId = open,
        onOpenAlbum = if (openLink != null && song.albumId > 0) ({
            openLink(com.olbyine.music.data.NeteaseTarget.Album(song.albumId))
        }) else null,
        onDownload = download?.let { trigger -> ({ trigger(song) }) },
        onShare = { shareNeteaseSong(context, song.title, song.artists.joinToString(" / "), song.id) },
    )
}

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun NeteasePlaylistPage(
    playlist: NeteasePlaylistSummary,
    state: NeteaseUiState,
    onlinePlayback: Boolean,
    bottomContentPadding: Dp,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlay: (List<NeteaseSong>, Int, Boolean) -> Unit,
    onLike: (Long) -> Unit,
    onSaveLocal: () -> Unit,
    revealSongId: Long? = null,
    onRevealed: () -> Unit = {},
    client: com.olbyine.music.data.NeteaseClient? = null,
    onRemoved: (List<Long>) -> Unit = {},
) {
    val allSongs = state.songs
    val summary = state.openPlaylist?.takeIf { it.id == playlist.id } ?: playlist
    var query by androidx.compose.runtime.saveable.rememberSaveable(playlist.id) { mutableStateOf("") }
    var sortMode by androidx.compose.runtime.saveable.rememberSaveable(playlist.id) { mutableStateOf(OnlinePlaylistSort.DEFAULT) }
    var sortDesc by androidx.compose.runtime.saveable.rememberSaveable(playlist.id) { mutableStateOf(false) }
    // 歌单筛选（歌手 / 语种 / 曲风 / 最近常听），和本地歌单同一套
    var songFilter by androidx.compose.runtime.saveable.rememberSaveable(playlist.id) { mutableStateOf<String?>(null) }
    var filterSheet by remember(playlist.id) { mutableStateOf(false) }
    val filterRevision = rememberFilterRevision(songFilter)
    val songs = remember(allSongs, query, sortMode, sortDesc, songFilter, filterRevision) {
        sortNeteaseSongs(filterSongs(PlaylistFilter.apply(allSongs, songFilter) { it.filterSong() }, query), sortMode, sortDesc)
    }
    if (filterSheet) {
        val pool = remember(allSongs) { allSongs.map { it.filterSong() } }
        PlaylistFilterSheet(pool, songFilter, onPick = { songFilter = it; filterSheet = false }, onDismiss = { filterSheet = false })
    }
    val albumSections = remember(songs, playlist.kind, sortMode, songFilter) {
        if (playlist.kind == com.olbyine.music.data.NeteaseCollectionKind.ALBUM && sortMode == OnlinePlaylistSort.DEFAULT && songFilter == null) {
            val entries = com.olbyine.music.data.NeteaseAlbumLayout.entries(songs)
            val headers = HashMap<Int, String>()
            val numbers = HashMap<Int, Int>()
            var header: String? = null
            entries.forEach { entry ->
                when (entry) {
                    is com.olbyine.music.data.NeteaseAlbumEntry.Header -> header = entry.title
                    is com.olbyine.music.data.NeteaseAlbumEntry.Track -> {
                        header?.let { headers[entry.index] = it }
                        numbers[entry.index] = entry.number
                        header = null
                    }
                }
            }
            headers to numbers
        } else emptyMap<Int, String>() to emptyMap<Int, Int>()
    }
    var selecting by remember(playlist.id) { mutableStateOf(false) }
    val chosen = remember(playlist.id) { androidx.compose.runtime.mutableStateListOf<Long>() }
    var savePicker by remember(playlist.id) { mutableStateOf(false) }
    var removeConfirm by remember(playlist.id) { mutableStateOf(false) }
    var copySong by remember(playlist.id) { mutableStateOf<NeteaseSong?>(null) }
    val scope2 = androidx.compose.runtime.rememberCoroutineScope()
    val ctx2 = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(selecting) {
        NcmSelection.active = selecting
        onDispose { if (selecting) NcmSelection.active = false }
    }
    val startSelection: () -> Unit = remember(playlist.id) { { selecting = true; chosen.clear() } }
    val playNextTrack = LocalPlayNextTrack.current
    val neteaseDownload = LocalNeteaseDownload.current
    val downloadMany = LocalNeteaseDownloadMany.current
    val localCount = remember(allSongs, state.localMatches) { allSongs.count { it.id in state.localMatches } }
    val haptics = rememberHaptics()
    val resumeKey = collectionKey(summary.kind.name, summary.id)
    val scopedPlay = LocalPlayNeteaseCollection.current
    val play: (Int, Boolean) -> Unit = { index, shuffle ->
        if (scopedPlay != null) scopedPlay(resumeKey, songs, index, shuffle, 0L) else onPlay(songs, index, shuffle)
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val revealLead = 1 + (if (state.songsLoading && songs.isNotEmpty()) 1 else 0) + (if (state.message != null) 1 else 0)
    val revealOffset = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.roundToPx() }
    var handledReveal by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(revealSongId, songs, state.songsLoading) {
        val id = revealSongId ?: return@LaunchedEffect
        if (handledReveal == id) return@LaunchedEffect
        val index = songs.indexOfFirst { it.id == id }
        if (index < 0) {
            if (songs.isNotEmpty() || !state.songsLoading) onRevealed()
            return@LaunchedEffect
        }
        handledReveal = id
        listState.scrollToItem(revealLead + index)
        listState.scrollBy(-revealOffset.toFloat())
        onRevealed()
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSongSelection provides startSelection) {
    Box(Modifier.fillMaxSize()) {
    val songKeys = remember(songs) { stableSongKeys(songs.map { it.id }) }
    val slide = rememberSortSlide(listState, Triple(sortMode, sortDesc, songFilter), songKeys)
    val listGlass = rememberGlassLayer()
    val toolbarSource = rememberCouiToolbarSource(selecting)
    // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
    Box(Modifier.fillMaxSize().glassLayer(listGlass).couiDockSource(toolbarSource).sharedRaster(listGlass, toolbarSource != null)) {
    androidx.compose.foundation.lazy.LazyColumn(
        overscrollEffect = pageOverscroll(),
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = keyboardPadding(start = 12.dp, end = 12.dp, bottom = bottomContentPadding + 24.dp + 68.dp),
    ) {
        item(key = "header") {
            val headerCover = summary.coverUrl ?: songs.firstOrNull()?.coverUrl
            val bleedPx = with(LocalDensity.current) { 12.dp.roundToPx() }
            val heroGlass = rememberGlassLayer()
            Box(
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val wide = constraints.maxWidth + bleedPx * 2
                        val placeable = measurable.measure(Constraints(minWidth = wide, maxWidth = wide, minHeight = constraints.minHeight, maxHeight = constraints.maxHeight))
                        layout(constraints.maxWidth, placeable.height) { placeable.place(-bleedPx, 0) }
                    },
            ) {
                Box(Modifier.matchParentSize().glassLayer(heroGlass).fadeOutBottom(.45f)) {
                    UrlImage(
                        headerCover?.let { "$it?param=200y200" },
                        Modifier.fillMaxSize().blur(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = .32f),
                                    MaterialTheme.colorScheme.background.copy(alpha = .58f),
                                    MaterialTheme.colorScheme.background.copy(alpha = .72f),
                                ),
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
                        height = 34.dp,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (summary.liked) {
                        Box(
                            Modifier.size(112.dp).clip(softCorner(20.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFFFF4D6D), Color(0xFFB72A6F)))),
                            contentAlignment = Alignment.Center,
                        ) { StyledIcon(Icons.Rounded.Favorite, null, Modifier.size(48.dp), tint = Color.White) }
                    } else {
                        val cover = summary.coverUrl ?: songs.firstOrNull()?.coverUrl
                        UrlImage(cover?.let { "$it?param=500y500" }, Modifier.size(112.dp).clip(softCorner(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        if (vendorSettings()) Badge(if (summary.kind == com.olbyine.music.data.NeteaseCollectionKind.ALBUM) "专辑" else "歌单", color = NeteaseRed, filled = true)
                        else Text(
                            if (summary.kind == com.olbyine.music.data.NeteaseCollectionKind.ALBUM) "专辑" else "歌单",
                            Modifier.clip(RoundedCornerShape(6.dp)).background(NeteaseRed).padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(if (summary.liked) "我喜欢的音乐" else summary.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            (if (allSongs.isNotEmpty()) "${allSongs.size} 首" else "${summary.trackCount} 首") + " · 本地已有 $localCount 首" +
                                (summary.creator.takeIf { it.isNotBlank() && !summary.own }?.let { " · $it" } ?: "") +
                                (summary.note.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                val onSort: (OnlinePlaylistSort) -> Unit = { mode ->
                    if (mode == sortMode) sortDesc = !sortDesc else {
                        sortMode = mode
                        sortDesc = false
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val roomy = maxWidth >= 380.dp
                    val playRow: @Composable () -> Unit = {
                        PillButton("播放", { haptics.click(HapticArea.PLAYBACK); play(0, false) }, icon = Icons.Rounded.PlayArrow, enabled = songs.isNotEmpty())
                        PillButton("随机", { haptics.click(HapticArea.PLAYBACK); play(0, true) }, icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL, enabled = songs.isNotEmpty())
                    }
                    val sortControl: @Composable () -> Unit = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnlineSortPill(sortMode, sortDesc, onSort)
                            GhostIconButton(
                                Icons.Rounded.FilterList,
                                songFilter?.let { "筛选中：${PlaylistFilter.label(it)}" } ?: "筛选歌曲",
                                { filterSheet = true },
                                tint = if (songFilter != null) controlAccent() else MaterialTheme.colorScheme.onSurface,
                                glass = true,
                            )
                        }
                    }
                    val shareControl: @Composable () -> Unit = {
                        GhostIconButton(Icons.Rounded.Share, "分享", { shareNeteaseCollection(ctx2, summary) }, glass = true)
                    }
                    val saveControl: @Composable () -> Unit = {
                        GhostIconButton(Icons.Rounded.LibraryAdd, "存为本地歌单", onSaveLocal, enabled = localCount > 0, glass = true)
                    }
                    if (roomy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            playRow()
                            Spacer(Modifier.weight(1f))
                            sortControl()
                            ButtonGroup(8.dp) {
                                shareControl()
                                saveControl()
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { playRow() }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                sortControl()
                                Spacer(Modifier.weight(1f))
                                ButtonGroup(8.dp) {
                                    shareControl()
                                    saveControl()
                                }
                            }
                        }
                    }
                }
                if (!onlinePlayback) {
                    Text(
                        "在线播放已关闭：只会播放本地曲库里已有的歌曲。",
                        Modifier.padding(top = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (allSongs.size > 8) {
                    Spacer(Modifier.height(12.dp))
                    OlbyineSearchField(query, { query = it }, if (summary.liked) "在我喜欢的音乐中搜索" else "在歌单中搜索", Modifier.fillMaxWidth())
                }
                val resumePoint = LocalCollectionResume.current?.invoke(resumeKey)
                val resumeCollection = LocalResumeCollection.current
                if (resumePoint != null && resumeCollection != null && LocalActiveCollection.current != resumeKey) {
                    Spacer(Modifier.height(10.dp))
                    CollectionResumeRow(resumePoint) {
                        haptics.click(HapticArea.PLAYBACK)
                        resumeCollection(resumeKey, allSongs)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            }
            }
        }
        if (state.songsLoading && songs.isEmpty()) {
            skeletonRows(10)
        } else if (state.songsLoading) {
            item(key = "loading") { Box(itemMotion().fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { OlbyineSpinner() } }
        }
        state.message?.let { message ->
            item(key = "message") { Text(message, itemMotion().padding(12.dp), color = MaterialTheme.colorScheme.error) }
        }
        items(songs.size, key = { index -> songKeys[index] }) { index ->
            albumSections.first[index]?.let { AlbumSectionHeader(it, itemMotion()) }
            val song = songs[index]
            val local = song.id in state.localMatches
            val lxFallback = LocalLxNeteaseFallback.current
            val playable = local || (onlinePlayback && !song.unavailable) || lxFallback
            val current = currentTrackId != null && (currentTrackId == NeteaseSong.trackId(song.id) || currentTrackId == state.localMatches[song.id])
            val highlight by androidx.compose.animation.animateColorAsState(
                if (current) MaterialTheme.colorScheme.primary.copy(alpha = .08f) else Color.Transparent, tween(OlbyineTokens.Motion.standardMs), label = "row-current",
            )
            val dim by androidx.compose.animation.core.animateFloatAsState(if (playable) 1f else .42f, tween(OlbyineTokens.Motion.standardMs), label = "row-playable")
            LibraryListRow(
                itemMotion().sortSlide(slide, songKeys[index]).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .semantics { isTraversalGroup = true }
                    .background(if (selecting && song.id in chosen) controlAccent().copy(alpha = .18f) else highlight)
                    .combinedClickable(
                        enabled = playable || selecting,
                        onClick = {
                            if (selecting) {
                                if (!chosen.remove(song.id)) chosen += song.id
                            } else {
                                haptics.click(HapticArea.PLAYBACK); play(index, false)
                            }
                        },
                        onLongClick = { copySong = song },
                    )
                    .alpha(dim),
                PaddingValues(start = 6.dp, top = 6.dp, bottom = 6.dp),
            ) {
                if (copySong?.id == song.id) {
                    SongCopyMenu(
                        expanded = true,
                        onDismiss = { copySong = null },
                        title = song.title,
                        artist = song.artists.joinToString(" / "),
                        album = song.album,
                        albumId = song.albumId,
                        coverUrl = song.coverUrl,
                    )
                }
                albumSections.second[index]?.let { number ->
                    Text(
                        "$number",
                        Modifier.width(26.dp),
                        style = librarySummaryStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Box(Modifier.size(48.dp)) {
                    UrlImage(song.coverUrl?.replace("600y600", "160y160"), Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                    androidx.compose.animation.AnimatedVisibility(
                        visible = current,
                        enter = fadeIn(tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut)),
                        exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)),
                    ) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = .42f)), contentAlignment = Alignment.Center) {
                            EqualizerBars(isPlaying, Color.White, Modifier.size(16.dp))
                        }
                    }
                    PopIn(selecting, Modifier.fillMaxSize()) { SelectionCover(song.id in chosen, Modifier.fillMaxSize()) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        style = libraryTitleStyle(),
                        color = androidx.compose.animation.animateColorAsState(
                            if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, tween(OlbyineTokens.Motion.standardMs), label = "row-title",
                        ).value,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (local) {
                            Badge("本地", color = MaterialTheme.colorScheme.primary, filled = true)
                            Spacer(Modifier.width(5.dp))
                        } else if (song.unavailable && !lxFallback) {
                            Badge("不可播放", filled = true)
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            remember(song) { listOf(song.artist, song.album).filter(String::isNotBlank).joinToString(" · ") },
                            style = librarySummaryStyle(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (song.unavailable && !local && !lxFallback) {
                    LocalSearchSoundCloud.current?.let { search ->
                        GhostIconButton(Icons.Rounded.TravelExplore, "在 SoundCloud 搜索音源", { search(song.title + " " + song.artists.firstOrNull().orEmpty()) },
                            size = 40.dp, iconSize = 19.dp, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                LocalNeteaseComments.current?.let { openComments ->
                    GhostIconButton(Icons.Rounded.ChatBubbleOutline, "评论", { openComments(song.id, song.title) }, size = 40.dp, iconSize = 19.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LocalPlayNextTrack.current?.let { next ->
                    GhostIconButton(
                        Icons.AutoMirrored.Rounded.PlaylistPlay,
                        "下一首播放",
                        { haptics.tick(HapticArea.MENUS); next(song.toTrack()) },
                        size = 40.dp,
                        iconSize = 19.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val downloadState = LocalNeteaseDownloads.current[song.id]
                when {
                    downloadState?.done == true -> StyledIcon(
                        Icons.Rounded.FileDownloadDone, "已下载", Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    downloadState != null && !downloadState.failed -> Box(
                        Modifier.size(40.dp), contentAlignment = Alignment.Center,
                    ) {
                        OlbyineRing(
                            progress = { if (downloadState.progress > 0f) downloadState.progress else 0.05f },
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    else -> Unit
                }
                val liked = song.id in state.liked
                NeteaseSongHeart(song, liked, onToggle = { onLike(song.id) })
            }
        }
        if (state.songsPartial) item(key = "more") {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) { OlbyineSpinner() }
        }
    }
    }

    GlassFrom(listGlass) {
    val showTop by remember { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 1 || listState.firstVisibleItemScrollOffset > 240 } }
    androidx.compose.animation.AnimatedVisibility(
        visible = showTop && !selecting,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = .8f),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = .8f),
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomContentPadding + 14.dp),
    ) {
        Box(
            Modifier.size(44.dp).glassPlate(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .92f), shape = CircleShape)
                .clickable {
                    haptics.light(com.olbyine.music.data.HapticArea.GESTURES)
                    scope2.launch { listState.animateScrollToItem(0) }
                },
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(Icons.Rounded.KeyboardArrowUp, "回到顶部", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val currentAt = remember(songs, currentTrackId, state.localMatches, revealLead) {
        if (currentTrackId == null) -1
        else songs.indexOfFirst { NeteaseSong.trackId(it.id) == currentTrackId || state.localMatches[it.id] == currentTrackId }.let { if (it < 0) -1 else it + revealLead }
    }
    LocateCurrentButton(
        listState, currentAt,
        Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomContentPadding + 66.dp), enabled = !selecting,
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
            removable = summary.own && client != null,
            onSelectAll = {
                if (chosen.size == songs.size) chosen.clear() else { chosen.clear(); songs.forEach { chosen += it.id } }
            },
            onClose = { selecting = false; chosen.clear() },
            onPlayNext = {
                val picked = songs.filter { it.id in chosen }
                if (playNextTrack != null && picked.isNotEmpty()) picked.asReversed().forEach { playNextTrack(it.toTrack()) }
                selecting = false; chosen.clear()
            },
            onSave = { if (chosen.isNotEmpty()) savePicker = true },
            onDownload = {
                val picked = songs.filter { it.id in chosen }
                if (downloadMany != null) downloadMany(picked) else picked.forEach { neteaseDownload?.invoke(it) }
                selecting = false; chosen.clear()
            },
            onRemove = {
                if (client != null && songs.any { it.id in chosen }) removeConfirm = true
            },
            modifier = Modifier.navigationBarsPadding().padding(bottom = 14.dp),
        )
    }
    }
    }
    }
    if (removeConfirm) {
        val source = client
        val ids = songs.filter { it.id in chosen }.map { it.id }
        ConfirmDialog(
            title = "从歌单移出？",
            message = "选中的 ${ids.size} 首歌会从「${summary.name}」里移出，歌曲本身不受影响。",
            confirmLabel = "移出",
            onConfirm = {
                if (source != null) scope2.launch {
                    runCatching { source.removeFromPlaylist(summary.id, ids) }
                        .onSuccess { onRemoved(ids) }
                        .onFailure { notice(ctx2, it.message ?: "移除失败") }
                    selecting = false; chosen.clear()
                }
            },
            onDismiss = { removeConfirm = false },
        )
    }
    if (savePicker && client != null) {
        val (lists, _) = rememberLoad(Unit) { client.playlists() }
        GlassBottomSheet(onDismissRequest = { savePicker = false }, protectContentScroll = true) {
            Column(Modifier.fillMaxWidth().pageVerticalScroll(rememberScrollState())) {
                Text("收藏到歌单", Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold))
                lists.value.orEmpty().forEach { target ->
                    PickerRow(
                        leading = {
                            UrlImage(target.coverUrl, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))) {
                                Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)))
                            }
                        },
                        title = target.name,
                        subtitle = "${target.trackCount} 首",
                        onClick = {
                            savePicker = false
                            val ids = songs.filter { it.id in chosen }.map { it.id }
                            scope2.launch {
                                runCatching { client.addToPlaylist(target.id, ids) }
                                    .onFailure { notice(ctx2, it.message ?: "收藏失败") }
                                selecting = false; chosen.clear()
                            }
                        },
                    )
                }
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
}

private enum class LoginMethod(val label: String) { QR("扫码"), WEB("手机号"), COOKIE("粘贴凭据") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NeteaseLoginSheet(
    state: NeteaseLoginUiState,
    onRefreshQr: () -> Unit,
    onCookie: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var method by rememberSaveable { mutableStateOf(LoginMethod.QR) }
    var webOpen by remember { mutableStateOf(false) }
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
            Text("登录网易云音乐", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            Spacer(Modifier.height(12.dp))
            PillTabs(
                items = LoginMethod.entries.map { it to it.label },
                selected = method,
                onSelect = { method = it },
                contentPadding = PaddingValues(0.dp),
            )
            Spacer(Modifier.height(16.dp))
            SwapContent(method, Modifier.fillMaxWidth()) { shownMethod ->
            when (shownMethod) {
                LoginMethod.QR -> QrLogin(state, onRefreshQr)
                LoginMethod.WEB -> Column {
                    Text(
                        "在网易云自己的登录页里用手机号 + 验证码（或密码）登录，登录完成后会自动回到这里。Olbyine 不会看到你的密码。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    PillButton("打开网易云登录页", { webOpen = true }, icon = Icons.Rounded.Smartphone)
                }
                LoginMethod.COOKIE -> CookieLogin(onCookie)
            }
            }
            state.error?.let {
                Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            RevealIn(state.busy && method != LoginMethod.QR) {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) { OlbyineSpinner(Modifier.size(24.dp)) }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(20.dp))
    }
    if (webOpen) {
        NeteaseWebLogin(
            onCookie = { cookie ->
                webOpen = false
                onCookie(cookie)
            },
            onDismiss = { webOpen = false },
        )
    }
}

@Composable
private fun QrLogin(state: NeteaseLoginUiState, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val content = state.qrContent
    var saved by remember(content) { mutableStateOf(false) }
    val bitmap by androidx.compose.runtime.produceState<Bitmap?>(null, content) {
        value = content?.let { withContext(Dispatchers.Default) { runCatching { qrBitmap(it, 720) }.getOrNull() } }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(220.dp).clip(softCorner(24.dp)).background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, softCorner(24.dp))
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            SwapContent(bitmap, Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { image ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (image != null) Image(image.asImageBitmap(), "登录二维码", Modifier.fillMaxSize())
                    else OlbyineSpinner(color = NeteaseRed)
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = state.status?.state == QrLoginState.EXPIRED || state.status?.state == QrLoginState.ERROR,
                enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)),
                exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)),
            ) {
                Box(
                    Modifier.fillMaxSize().clip(softCorner(12.dp)).background(Color.White.copy(alpha = .92f)).clickable(onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        StyledIcon(Icons.Rounded.Refresh, null, tint = NeteaseRed)
                        Text(if (state.status?.state == QrLoginState.ERROR) "登录没成功，点按换一张" else "二维码已过期，点按刷新", color = Color(0xFF333333), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = state.status?.state == QrLoginState.CONFIRMED,
                enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)),
                exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)),
            ) {
                Box(Modifier.fillMaxSize().clip(softCorner(12.dp)).background(Color.White.copy(alpha = .94f)), contentAlignment = Alignment.Center) {
                    AnimatedTick(true, NeteaseRed, size = 72.dp, appear = true)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        SwapContent(
            when (state.status?.state) {
                QrLoginState.SCANNED -> "已扫码" + (state.status.nickname?.let { "（$it）" } ?: "") + "，请在网易云 App 里确认登录"
                QrLoginState.CONFIRMED -> "登录成功"
                QrLoginState.EXPIRED -> "二维码已过期"
                QrLoginState.ERROR -> state.status.message ?: "登录失败"
                else -> "打开网易云音乐 App，用「扫一扫」扫描二维码"
            },
            contentAlignment = Alignment.Center,
        ) { line ->
            Text(line, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "只有这一台手机？点下面保存二维码，再到网易云 App「扫一扫」里从相册选择这张图片。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(
                if (saved) "已保存到相册" else "保存二维码",
                {
                    val image = bitmap ?: return@PillButton
                    scope.launch {
                        saved = withContext(Dispatchers.IO) { saveToGallery(context, image) }
                    }
                },
                icon = Icons.Rounded.Download,
                style = PillStyle.TONAL,
                enabled = bitmap != null,
            )
            PillButton("刷新", onRefresh, icon = Icons.Rounded.QrCode2, style = PillStyle.OUTLINED)
        }
    }
}

@Composable
private fun CookieLogin(onCookie: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf("") }
    Column {
        Text(
            "已经在电脑浏览器登录过网易云？在 music.163.com 的开发者工具里复制 Cookie 中的 MUSIC_U（或整段 Cookie）粘贴到这里。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        OlbyineTextField(value, { value = it }, "MUSIC_U 或 Cookie")
        Spacer(Modifier.height(12.dp))
        PillButton("登录", { onCookie(value) }, icon = Icons.Rounded.VpnKey, enabled = value.length > 40)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun NeteaseWebLogin(onCookie: (String) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                GhostIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "关闭", onDismiss, glass = true)
                Text("网易云音乐登录", style = MaterialTheme.typography.titleMedium)
            }
            var delivered by remember { mutableStateOf(false) }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        val cookies = CookieManager.getInstance()
                        cookies.setAcceptCookie(true)
                        cookies.setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String) {
                                val cookie = cookies.getCookie("https://music.163.com").orEmpty()
                                if (!delivered && cookie.contains("MUSIC_U=")) {
                                    delivered = true
                                    onCookie(cookie)
                                }
                            }
                        }
                        loadUrl("https://music.163.com/m/login")
                    }
                },
                onRelease = { it.destroy() },
            )
        }
    }
}

private fun qrBitmap(content: String, size: Int): Bitmap {
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
        content,
        com.google.zxing.BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1),
    )
    val pixels = IntArray(size * size) { index ->
        if (matrix.get(index % size, index / size)) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

private fun saveToGallery(context: android.content.Context, bitmap: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "olbyine-netease-login-${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Olbyine")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } != null
}.getOrDefault(false)

internal enum class OnlinePlaylistSort(val label: String) {
    DEFAULT("默认顺序"),
    TITLE("歌曲名"),
    ARTIST("艺术家"),
    ALBUM("专辑"),
    DURATION("时长"),
}

internal fun sortNeteaseSongs(songs: List<NeteaseSong>, mode: OnlinePlaylistSort, descending: Boolean): List<NeteaseSong> {
    if (mode == OnlinePlaylistSort.DEFAULT) return if (descending) songs.reversed() else songs
    val sorted = when (mode) {
        OnlinePlaylistSort.DURATION -> songs.sortedBy { it.durationMs }
        else -> songs.sortedBy {
            SortKeys.of(
                when (mode) {
                    OnlinePlaylistSort.ARTIST -> it.artist
                    OnlinePlaylistSort.ALBUM -> it.album
                    else -> it.title
                },
            )
        }
    }
    return if (descending) sorted.reversed() else sorted
}

/**
 * 列表项 key 只跟歌曲走、不带位置：重新排序时行会滑到新位置（和音乐库一样），而不是原地淡出淡入。
 * 同一首歌在歌单里出现多次时按出现次序加后缀，保证 key 不重复。
 */
internal fun stableSongKeys(ids: List<Long>): List<String> {
    val seen = HashMap<Long, Int>()
    return ids.map { id ->
        val n = seen.getOrDefault(id, 0)
        seen[id] = n + 1
        if (n == 0) "s$id" else "s$id#$n"
    }
}

/**
 * 长歌单重新排序的动画。
 * Compose 列表只记得当前位置前后约 130 行（30 行一档的窗口再各加 100 行）的 key → 位置；
 * 排序后从更远处换到屏幕上的歌它不知道原来在哪，只会原地淡入，几百上千首的歌单看起来就像没动画。
 * 这里把这些「远道而来」的行接过来：原来在下面的从屏幕下沿、原来在上面的从上沿成块滑进来，
 * 与 Compose 对近处行的滑动用同一条弹簧；近处的行仍交给 Compose，不重复位移。
 */
@androidx.compose.runtime.Stable
internal class SortSlide(private val listState: androidx.compose.foundation.lazy.LazyListState) {
    internal var keys: List<String> = emptyList()
    private var oldIndex: Map<String, Int> = emptyMap()
    private var anchor = 0
    private var shifts: Map<String, Float>? = null
    internal var progress by androidx.compose.runtime.mutableFloatStateOf(1f)

    internal fun begin(previous: List<String>) {
        oldIndex = HashMap<String, Int>(previous.size * 2).apply { previous.forEachIndexed { i, k -> put(k, i) } }
        anchor = listState.firstVisibleItemIndex
        shifts = null
        progress = 0f
    }

    /** 在 graphicsLayer 里读：那时这一帧的新布局已经量好了 */
    fun offset(key: String): Float {
        val p = progress
        if (p >= 1f) return 0f
        val map = shifts ?: compute().also { shifts = it }
        return (map[key] ?: return 0f) * (1f - p)
    }

    private fun compute(): Map<String, Float> {
        val info = listState.layoutInfo
        val newIndex = HashMap<String, Int>(keys.size * 2).apply { keys.forEachIndexed { i, k -> put(k, i) } }
        val window = 30 * (anchor / 30)
        val known = maxOf(window - 100, 0) until window + 30 + 100
        val fromEnd = ArrayList<androidx.compose.foundation.lazy.LazyListItemInfo>()
        val fromStart = ArrayList<androidx.compose.foundation.lazy.LazyListItemInfo>()
        info.visibleItemsInfo.forEach { item ->
            val key = item.key as? String ?: return@forEach
            val now = newIndex[key] ?: return@forEach
            val before = oldIndex[key] ?: return@forEach
            if (before == now) return@forEach
            // 歌曲在列表里的位置 = 前面的头部项数 + 歌曲序号；Compose 记得的旧位置交给它自己动
            if (item.index - now + before in known) return@forEach
            if (before > now) fromEnd += item else fromStart += item
        }
        val out = HashMap<String, Float>()
        if (fromEnd.isNotEmpty()) {
            val shift = (info.viewportEndOffset - fromEnd.minOf { it.offset }).toFloat().coerceAtLeast(0f)
            fromEnd.forEach { out[it.key as String] = shift }
        }
        if (fromStart.isNotEmpty()) {
            val shift = (info.viewportStartOffset - fromStart.maxOf { it.offset + it.size }).toFloat().coerceAtMost(0f)
            fromStart.forEach { out[it.key as String] = shift }
        }
        return out
    }
}

/**
 * 排序方式变了时：让列表按位置（而不是按第一行的歌）保持滚动位置，否则会跟着那首歌跳走；
 * 同时启动 [SortSlide]，长歌单里远处换上来的行也有滑动动画。
 */
@Composable
internal fun rememberSortSlide(listState: androidx.compose.foundation.lazy.LazyListState, sortKey: Any, keys: List<String>): SortSlide {
    val slide = remember(listState) { SortSlide(listState) }
    val reduce = LocalReduceMotion.current
    var last by remember { mutableStateOf(sortKey) }
    var token by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    if (last != sortKey) {
        last = sortKey
        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        if (!reduce && slide.keys.isNotEmpty()) {
            slide.begin(slide.keys)
            token++
        }
    }
    slide.keys = keys
    LaunchedEffect(token) {
        if (token == 0) return@LaunchedEffect
        androidx.compose.animation.core.animate(
            slide.progress, 1f,
            animationSpec = appleSpring(response = .36f, visibilityThreshold = .001f),
        ) { value, _ -> slide.progress = value }
        slide.progress = 1f
    }
    return slide
}

internal fun Modifier.sortSlide(slide: SortSlide, key: String): Modifier =
    graphicsLayer { translationY = slide.offset(key) }

@Composable
internal fun OnlineSortPill(mode: OnlinePlaylistSort, descending: Boolean, onPick: (OnlinePlaylistSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton(
            (if (mode == OnlinePlaylistSort.DEFAULT) "默认顺序" else mode.label) + (if (descending) " ↓" else " ↑"),
            { open = true },
            icon = Icons.Rounded.SwapVert,
            style = PillStyle.TONAL,
            height = 40.dp,
        )
        OlbyineDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            OnlinePlaylistSort.entries.forEach { entry ->
                val active = mode == entry
                val desc = if (active) descending else false
                // 和音乐库一样：选了之后菜单不收起，可以接着换排序方式或切换升降序，看着列表重新排
                GlassMenuItem(
                    entry.label,
                    { onPick(entry) },
                    selected = active,
                    trailing = {
                        StyledIcon(
                            if (desc) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                            if (desc) "降序" else "升序",
                            Modifier.size(18.dp),
                            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f),
                        )
                    },
                )
            }
        }
    }
}

internal fun shareNeteaseSong(context: android.content.Context, title: String, artist: String, id: Long) {
    if (id <= 0L) return
    val text = "分享单曲《$title》" + artist.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty() +
        "：https://music.163.com/#/song?id=$id"
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
        .putExtra(android.content.Intent.EXTRA_SUBJECT, title)
    if (context.packageManager.queryIntentActivities(send, 0).isEmpty()) {
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText(title, text))
        notice(context, "没有可分享的应用，链接已复制")
        return
    }
    runCatching {
        context.startActivity(android.content.Intent.createChooser(send, "分享单曲"))
    }.onFailure { notice(context, "暂时无法打开分享") }
}

internal fun shareNeteaseCollection(context: android.content.Context, summary: NeteasePlaylistSummary) {
    val link = when (summary.kind) {
        com.olbyine.music.data.NeteaseCollectionKind.ALBUM -> "https://music.163.com/album?id=${summary.id}"
        com.olbyine.music.data.NeteaseCollectionKind.ARTIST -> "https://music.163.com/#/artist?id=${summary.id}"
        com.olbyine.music.data.NeteaseCollectionKind.CHART -> "https://music.163.com/#/discover/toplist?id=${summary.id}"
        com.olbyine.music.data.NeteaseCollectionKind.DAILY -> "https://music.163.com/#/discover/recommend"
        com.olbyine.music.data.NeteaseCollectionKind.PLAYLIST -> "https://music.163.com/#/playlist?id=${summary.id}"
    }
    val label = when (summary.kind) {
        com.olbyine.music.data.NeteaseCollectionKind.ALBUM -> "专辑"
        com.olbyine.music.data.NeteaseCollectionKind.ARTIST -> "歌手"
        else -> "歌单"
    }
    val name = if (summary.liked) "我喜欢的音乐" else summary.name
    val text = "分享$label《$name》" +
        summary.creator.takeIf { it.isNotBlank() && !summary.own && summary.kind != com.olbyine.music.data.NeteaseCollectionKind.ARTIST }
            ?.let { " - $it" }.orEmpty() +
        "：$link"
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
        .putExtra(android.content.Intent.EXTRA_SUBJECT, name)
    if (context.packageManager.queryIntentActivities(send, 0).isEmpty()) {
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText(name, text))
        notice(context, "没有可分享的应用，链接已复制")
        return
    }
    runCatching {
        context.startActivity(android.content.Intent.createChooser(send, "分享$label"))
    }.onFailure { notice(context, "暂时无法打开分享") }
}

@Composable
private fun MoreTile(label: String, remaining: Int, expanded: Boolean, onClick: () -> Unit) {
    LibraryCard(Modifier.fillMaxWidth().clip(softCorner(20.dp)).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(softCorner(16.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .05f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StyledIcon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    null,
                    Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(label, style = libraryTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
                if (!expanded) {
                    Text("还有 $remaining 个", style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
