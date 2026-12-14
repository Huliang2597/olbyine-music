package com.olbyine.music.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/** 顶部导航的各页。带图标的只显示图标，靠右放。 */
internal enum class TvTab(val label: String, val icon: ImageVector? = null) {
    HOME("首页"),
    LIBRARY("资料库"),
    NETEASE("网易云"),
    CAST("投屏"),
    SEARCH("搜索", Icons.Rounded.Search),
    SETTINGS("设置", Icons.Rounded.Settings),
}

private enum class TvLayer { BROWSE, DETAIL, PLAYER }

/** 盖在浏览页上面的详情页：歌单 / 专辑，或艺人主页。可以一层层往里点，返回键逐层退出。 */
internal sealed class TvRoute(val key: String) {
    class Collection(val collection: TvCollection) : TvRoute("c:" + collection.key)
    class Artist(val id: Long, val name: String) : TvRoute("a:$id")
}

/** 当前整屏显示什么；切换时用 [key] 判断要不要做过渡。 */
private class TvScreen(val layer: TvLayer, val route: TvRoute?) {
    val key: String get() = layer.name + (route?.key ?: "")
}

/** 页面里第一排控件按上键要回到的导航标签。 */
internal val LocalTvTabs = staticCompositionLocalOf { FocusRequester() }

/** 内容区顶部给导航栏留的高度。 */
internal val TvTopInset = 112.dp

/**
 * 电视版界面的根。排版参考 Apple Music 电视版：顶部一排导航，内容往下翻时导航收起；
 * 歌单详情、播放页整屏盖上来。
 *
 * 焦点走向不靠系统按位置猜：导航栏按下键直接进当前页的第一个控件，第一排控件按上键直接回导航栏。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvRoot(store: TvStore, onFocusPresence: (Boolean) -> Unit = {}) {
    val now by store.now.collectAsStateWithLifecycle()
    val toast by store.toast.collectAsStateWithLifecycle()
    var tab by rememberSaveable {
        mutableStateOf(
            when (store.prefs.value.startTab) {
                "library" -> TvTab.LIBRARY
                "netease" -> TvTab.NETEASE
                else -> TvTab.HOME
            },
        )
    }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var routes by remember { mutableStateOf(listOf<TvRoute>()) }
    // 每打开一层，记下打开它的那个控件，退回来时把焦点放回去
    val openers = remember { ArrayList<String?>() }
    val memory = remember { TvFocusMemory() }
    val lists = remember { TvTab.entries.associateWith { LazyListState() } }
    var anyFocused by remember { mutableStateOf(false) }

    // 手机开始投屏时直接进播放页
    val phoneKey by remember { derivedStateOf { if (now.fromPhone) now.mediaId else null } }
    LaunchedEffect(phoneKey) { if (phoneKey != null) playerOpen = true }

    fun push(route: TvRoute) {
        if (routes.lastOrNull()?.key == route.key) return
        openers += memory.last
        routes = routes + route
    }
    fun pop() {
        if (routes.isEmpty()) return
        routes = routes.dropLast(1)
        memory.last = openers.removeLastOrNull()
        memory.restoreLast()
    }
    val openArtist: (Long, String) -> Unit = { id, name ->
        playerOpen = false
        push(TvRoute.Artist(id, name))
    }
    val actions = remember(store) { TvActions(store, openPlayer = { playerOpen = true }, openArtist = openArtist) }
    val openCollection: (TvCollection) -> Unit = { push(TvRoute.Collection(it)) }
    val screen = when {
        playerOpen -> TvScreen(TvLayer.PLAYER, null)
        routes.isNotEmpty() -> TvScreen(TvLayer.DETAIL, routes.last())
        else -> TvScreen(TvLayer.BROWSE, null)
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides TvPageScroll) {
        Box(
            Modifier.fillMaxSize().background(TvColors.Background)
                .onFocusChanged { anyFocused = it.hasFocus; onFocusPresence(it.hasFocus) },
        ) {
            AnimatedContent(
                screen,
                transitionSpec = { layerTransition(initialState.layer, targetState.layer) },
                contentKey = { it.key },
                label = "tv-layer",
            ) { target ->
                when (target.layer) {
                    TvLayer.PLAYER -> TvPlayer(
                        store,
                        onClose = {
                            playerOpen = false
                            memory.restoreLast()
                        },
                        onOpenArtist = openArtist,
                        onOpenAlbum = { album ->
                            playerOpen = false
                            openCollection(actions.neteaseCollection(album))
                        },
                    )
                    TvLayer.DETAIL -> when (val route = target.route) {
                        is TvRoute.Collection -> TvCollectionPage(
                            route.collection, memory,
                            onPlayed = { if (store.prefs.value.openPlayerOnPlay) playerOpen = true },
                            onArtist = openArtist,
                            onBack = ::pop,
                        )
                        is TvRoute.Artist -> TvArtistPage(store, route.id, route.name, actions, memory, onOpen = openCollection, onBack = ::pop)
                        null -> Unit
                    }
                    TvLayer.BROWSE -> TvBrowse(
                        store = store,
                        tab = tab,
                        onTab = { tab = it },
                        lists = lists,
                        memory = memory,
                        actions = actions,
                        now = now,
                        anyFocused = { anyFocused },
                        onOpenPlayer = { playerOpen = true },
                        onOpenCollection = openCollection,
                    )
                }
            }
            TvToast(toast, store::consumeToast, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private fun layerTransition(from: TvLayer, to: TvLayer): ContentTransform = when {
    to == TvLayer.PLAYER ->
        (slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 10 } + fadeIn(tween(240))) togetherWith fadeOut(tween(160))
    from == TvLayer.PLAYER ->
        fadeIn(tween(220)) togetherWith (slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it / 10 } + fadeOut(tween(200)))
    to == TvLayer.DETAIL ->
        (fadeIn(tween(220)) + scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = .96f)) togetherWith fadeOut(tween(140))
    else ->
        fadeIn(tween(220)) togetherWith (fadeOut(tween(160)) + scaleOut(tween(220), targetScale = .96f))
}

@Composable
private fun TvBrowse(
    store: TvStore,
    tab: TvTab,
    onTab: (TvTab) -> Unit,
    lists: Map<TvTab, LazyListState>,
    memory: TvFocusMemory,
    actions: TvActions,
    now: TvNow,
    anyFocused: () -> Boolean,
    onOpenPlayer: () -> Unit,
    onOpenCollection: (TvCollection) -> Unit,
) {
    val tabRequester = remember { FocusRequester() }
    val entry = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var barFocused by remember { mutableStateOf(false) }
    // 在标签之间移动时不立刻换页，停 160ms 再换，免得快速划过时每一页都要建一遍
    var pending by remember { mutableStateOf(tab) }
    LaunchedEffect(pending) {
        if (pending != tab) {
            delay(160)
            onTab(pending)
        }
    }
    val list = lists.getValue(tab)
    // 焦点回到顶栏时，页面滚回最上面，顶栏不会压着卡片
    LaunchedEffect(barFocused, tab) {
        if (barFocused && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0)) list.animateScrollToItem(0)
    }
    val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 60 } }
    val hide = scrolled && !barFocused
    val barShift by animateFloatAsState(if (hide) 1f else 0f, tween(220, easing = FastOutSlowInEasing), label = "tv-bar")

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(240.dp).background(Brush.verticalGradient(listOf(Color(0xFF1C1E29), Color.Transparent))))
        // 换页：新页淡入并轻微上移，旧页直接撤掉（不叠两页，省一半绘制）
        val fade = remember(tab) { Animatable(0f) }
        LaunchedEffect(tab) { fade.animateTo(1f, tween(200, easing = FastOutSlowInEasing)) }
        CompositionLocalProvider(LocalTvTabs provides tabRequester) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value; translationY = (1f - fade.value) * 24f }) {
                val state = lists.getValue(tab)
                when (tab) {
                    TvTab.HOME -> TvHomePage(store, state, memory, actions, entry, onOpenCollection, onLogin = { pending = TvTab.NETEASE; onTab(TvTab.NETEASE) })
                    TvTab.LIBRARY -> TvLibraryPage(store, state, memory, actions, entry, onOpenCollection)
                    TvTab.NETEASE -> TvNeteasePage(store, state, memory, actions, entry, onOpenCollection)
                    TvTab.CAST -> TvCastPage(store, entry)
                    TvTab.SEARCH -> TvSearchPage(store, state, memory, actions, entry, onOpenCollection)
                    TvTab.SETTINGS -> TvSettingsPage(store, state, entry)
                }
            }
        }
        TvTopBar(
            tab = pending,
            onFocusTab = { pending = it },
            onClickTab = { pending = it; onTab(it) },
            requester = tabRequester,
            now = now,
            onOpenPlayer = onOpenPlayer,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onFocusChanged { barFocused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    // 下键直接进当前页的第一个控件
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        if (pending != tab) {
                            // 新页还没建出来：先换页，等它出现在屏幕上再把焦点放进去
                            onTab(pending)
                            scope.launch {
                                repeat(12) {
                                    withFrameNanos { }
                                    if (runCatching { entry.requestFocus() }.isSuccess) return@launch
                                }
                            }
                            true
                        } else runCatching { entry.requestFocus() }.isSuccess
                    } else false
                }
                .graphicsLayer {
                    translationY = -110.dp.toPx() * barShift
                    alpha = 1f - barShift
                },
        )
    }
    if (memory.restore == null) TvInitialFocus(tabRequester) { anyFocused() }
    LaunchedEffect(memory.restore) {
        if (memory.restore != null) {
            delay(700)
            memory.restore = null
        }
    }
    BackHandler(enabled = !barFocused) { runCatching { tabRequester.requestFocus() } }
}

@Composable
private fun TvTopBar(
    tab: TvTab,
    onFocusTab: (TvTab) -> Unit,
    onClickTab: (TvTab) -> Unit,
    requester: FocusRequester,
    now: TvNow,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().padding(start = TvSafeH, end = TvSafeH, top = TvSafeV + 2.dp)) {
        Text("Olbyine Lite", color = TvColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (now.active) TvTabButton("正在播放", Icons.Rounded.Equalizer, selected = false, requester = null, iconOnly = false, onFocus = {}, onClick = onOpenPlayer)
            TvTab.entries.filter { it.icon == null }.forEach { item ->
                TvTabButton(item.label, null, item == tab, if (item == tab) requester else null, false, { onFocusTab(item) }) { onClickTab(item) }
            }
        }
        Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvTab.entries.filter { it.icon != null }.forEach { item ->
                TvTabButton(item.label, item.icon, item == tab, if (item == tab) requester else null, true, { onFocusTab(item) }) { onClickTab(item) }
            }
        }
    }
}

@Composable
private fun TvTabButton(
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    requester: FocusRequester?,
    iconOnly: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    TvFocusable(
        shape = CircleShape,
        focusedScale = 1.1f,
        idleColor = if (selected) Color(0x2EFFFFFF) else Color.Transparent,
        requester = requester,
        onFocusChange = { if (it) onFocus() },
        onClick = onClick,
    ) { focused ->
        val tint by animateColorAsState(
            when {
                focused -> TvColors.OnFocused
                selected -> TvColors.TextPrimary
                else -> TvColors.TextSecondary
            },
            tween(TV_FOCUS_MS), label = "tv-tab",
        )
        Row(
            Modifier.padding(horizontal = if (iconOnly) 12.dp else 20.dp, vertical = if (iconOnly) 12.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, label, Modifier.size(22.dp), tint = tint)
            if (!iconOnly) {
                if (icon != null) Spacer(Modifier.width(8.dp))
                Text(label, color = tint, fontSize = 19.sp, fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun TvToast(message: String?, onShown: () -> Unit, modifier: Modifier) {
    var shown by remember { mutableStateOf("") }
    if (message != null) shown = message
    LaunchedEffect(message) {
        if (message != null) {
            delay(3_200)
            onShown()
        }
    }
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier.padding(bottom = 44.dp),
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(180)),
    ) {
        Box(Modifier.clip(CircleShape).background(Color(0xF02A2B33)).padding(horizontal = 28.dp, vertical = 14.dp)) {
            Text(shown, color = TvColors.TextPrimary, fontSize = 18.sp)
        }
    }
}
