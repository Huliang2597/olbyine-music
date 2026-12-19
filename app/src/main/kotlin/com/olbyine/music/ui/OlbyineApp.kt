@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.olbyine.music.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.media3.common.Player
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleOut
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.olbyine.music.AppDestination
import com.olbyine.music.MainUiState
import com.olbyine.music.MainViewModel
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.Track
import com.olbyine.music.playback.PlaybackState
import com.olbyine.music.playback.asPlaybackState
import com.olbyine.music.playback.asTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OlbyineApp(state: MainUiState, lyrics: LyricsDocument, viewModel: MainViewModel) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val haptics = remember(context, hostView) { Haptics(context, hostView) }
    val appKeyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val appFocus = androidx.compose.ui.platform.LocalFocusManager.current
    androidx.compose.runtime.LaunchedEffect(state.destination) {
        if (state.destination == AppDestination.NOW_PLAYING) {
            appFocus.clearFocus()
            appKeyboard?.hide()
        }
    }
    haptics.enabled = state.settings.hapticsEnabled
    haptics.areas = state.settings.hapticAreas
    val reduceMotion = rememberSystemReduceMotion()
    val tvLink = rememberTvLink()
    val isTv = rememberIsTv()
    CompositionLocalProvider(
        LocalIsTv provides isTv,
        LocalStyleSpec provides remember(state.settings.uiStyle) { styleSpecOf(state.settings.uiStyle) },
        LocalHaptics provides haptics,
        LocalGlassTuning provides state.settings.glassTuning,
        LocalReduceMotion provides reduceMotion,
        LocalPlayerFx provides state.settings.playerFx,
        LocalPlayerButtons provides state.settings.playerButtons,
    ) {
        TrackGlassLight(state.settings.glassTuning.gyro && !reduceMotion && state.settings.uiStyle != com.olbyine.music.data.UiStyle.MATERIAL)
        TvFocusHost(isTv) { HapticRipple { TvLinkHost(tvLink) { ListenTogetherHost(viewModel.listenTogether) { OlbyineAppContent(state, lyrics, viewModel) } } } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OlbyineAppContent(state: MainUiState, lyrics: LyricsDocument, viewModel: MainViewModel) {
    val context = LocalContext.current
    // 先算好作曲人别名，播放页点作曲人时也按主名字找
    remember(state.tracks) { ComposerAliases.update(state.tracks) }
    val togetherState by viewModel.listenTogether.state.collectAsStateWithLifecycle()
    // 切页面/改设置时重新读一次：用户可能刚在设置里导入或停用了洛雪源
    val lxNeteaseFallback = remember(state.destination, state.settings) { viewModel.lxCanPlayNetease() }
    val snackbarHostState = remember { SnackbarHostState() }
    val dockSource = rememberBackdropSource()
    val overlaySource = rememberBackdropSource()
    val wallpaperSource = rememberBackdropSource()
    var lyricTargetId by remember { mutableStateOf<String?>(null) }
    var afterNotificationPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        afterNotificationPermission?.invoke()
        afterNotificationPermission = null
    }
    val runPlaybackAction: ((() -> Unit) -> Unit) = remember(context) {
        { action ->
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                afterNotificationPermission = action
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                action()
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
        viewModel::importAudio,
    )
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
        viewModel::addScanFolder,
    )
    val lyricPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        viewModel.importLyrics(uris, lyricTargetId)
        lyricTargetId = null
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importCustomFont)
    }

    // 不按类型过滤：.tta / .wem / .aa3 这类系统不认识的扩展名常被标成奇怪的类型而选不了，导入时再筛
    val openAudioPicker = { audioPicker.launch(arrayOf("*/*")) }
    val openLyricsPicker: (String?) -> Unit = { trackId ->
        lyricTargetId = trackId
        lyricPicker.launch(LYRIC_MIME_TYPES)
    }
    val playInOrder: (List<Track>) -> Unit = { tracks ->
        if (tracks.isNotEmpty()) runPlaybackAction {
            if (state.playback.shuffleEnabled) viewModel.toggleShuffle()
            viewModel.playTracks(tracks, 0)
        }
    }
    val shufflePlay: (List<Track>) -> Unit = { tracks ->
        if (tracks.isNotEmpty()) runPlaybackAction {
            if (!state.playback.shuffleEnabled) viewModel.toggleShuffle()
            viewModel.playTracks(tracks, tracks.indices.random())
        }
    }

    LaunchedEffect(state.message) {
        val value = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(value)
        viewModel.consumeMessage()
    }
    LaunchedEffect(state.playback.error) {
        val error = state.playback.error ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = error,
            actionLabel = "重试",
            withDismissAction = true,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.retryPlayback()
    }

    val playerOpen = state.destination == AppDestination.NOW_PLAYING
    val fullscreenMode = state.settings.playerFullscreen
    val portrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val fullscreenActive = playerOpen && when (fullscreenMode) {
        "portrait" -> portrait
        "landscape" -> !portrait
        "always" -> true
        else -> false
    }
    val fullscreenView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(fullscreenActive) {
        val window = (fullscreenView.context as? android.app.Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, fullscreenView)
            if (fullscreenActive) {
                controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        // 全屏时状态栏藏起来后，界面拿到的顶部安全区变成 0，内容会顶到前置摄像头下面。
        // 在根视图上把“状态栏”顶部安全区改成摄像头挖孔的高度，所有用状态栏留白的界面都会让开摄像头
        val content = (fullscreenView.context as? android.app.Activity)?.findViewById<android.view.View>(android.R.id.content)
        if (content != null) {
            if (fullscreenActive) {
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets -> keepClearOfCutout(insets) }
            } else {
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content, null)
            }
            androidx.core.view.ViewCompat.requestApplyInsets(content)
        }
        onDispose {
            content?.let {
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(it, null)
                androidx.core.view.ViewCompat.requestApplyInsets(it)
            }
            val disposeWindow = (fullscreenView.context as? android.app.Activity)?.window
            if (disposeWindow != null) {
                androidx.core.view.WindowCompat.getInsetsController(disposeWindow, fullscreenView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    val externalLyrics by viewModel.externalLyrics.collectAsState()
    val keepOnView = androidx.compose.ui.platform.LocalView.current
    val keepOnActive = playerOpen && state.settings.keepScreenOn && (if (externalLyrics.visible) externalLyrics.nowPlaying?.isPlaying == true else state.playback.isPlaying)
    androidx.compose.runtime.DisposableEffect(keepOnActive) {
        keepOnView.keepScreenOn = keepOnActive
        onDispose { keepOnView.keepScreenOn = false }
    }
    val sheet = rememberSpringValue(if (playerOpen) 1f else 0f)
    var infoVisible by rememberSaveable { mutableStateOf(false) }
    val pageTarget = when {
        state.lyricsVisible -> 1f
        infoVisible -> -1f
        else -> 0f
    }
    val pager = rememberSpringValue(pageTarget)
    val playerBackdrop = rememberBackdropSource()
    val metadataMatch by viewModel.metadataMatch.collectAsState()
    val metadataRevision by viewModel.metadataRevision.collectAsState()
    val playlistImport by viewModel.playlistImport.collectAsState()
    val basePopups = rememberGlassPopupHostState()
    val motionArtwork by viewModel.motionArtwork.collectAsState()
    val appleSettings by viewModel.appleMusicSettings.collectAsState()
    val usbDriver by viewModel.usbDriverState.collectAsState()
    val neteaseState by viewModel.neteaseState.collectAsState()
    val soundCloudLiked by viewModel.soundCloudLiked.collectAsState()
    val playingSoundCloud = state.currentTrack?.id?.startsWith("sc:") == true
    LaunchedEffect(playingSoundCloud) { if (playingSoundCloud) viewModel.loadSoundCloudLiked() }
    val collectionResume by viewModel.collectionResume.collectAsState()
    val activeCollection by viewModel.activeCollection.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()
    val albumRequest by viewModel.albumRequest.collectAsState()
    val composerRequest by viewModel.composerRequest.collectAsState()
    val trackReveal by viewModel.trackReveal.collectAsState()
    val onlineReveal by viewModel.onlineReveal.collectAsState()
    val appUpdate by viewModel.appUpdate.collectAsState()
    val neteaseDownloads by viewModel.neteaseDownloads.collectAsState()
    val kuwoState by viewModel.kuwoState.collectAsState()
    var downloadTarget by remember { mutableStateOf<com.olbyine.music.data.NeteaseSong?>(null) }
    var scRevealUser by remember { mutableStateOf<com.olbyine.music.data.ScUser?>(null) }
    var playlistPickerFor by remember { mutableStateOf<Track?>(null) }
    val neteaseLike = remember(neteaseState.liked, viewModel) {
        NeteaseLikeActions(
            isLiked = { id -> id in neteaseState.liked },
            toggle = { id -> viewModel.toggleNeteaseLike(id) },
        )
    }
    val trackActions = remember(viewModel) {
        TrackActions(
            addToPlaylist = { playlistPickerFor = it },
            playNext = { viewModel.playNext(listOf(it)) },
            enqueue = { viewModel.enqueue(listOf(it)) },
        )
    }
    var queueOpen by remember { mutableStateOf(false) }
    var webDavOpen by remember { mutableStateOf(false) }
    var commentsFor by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var scCommentsFor by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val openScComments: (Long, String) -> Unit = { id, title -> scCommentsFor = id to title }
    var streamingProvider by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(state.settings.startStreamingProvider) }
    LaunchedEffect(onlineReveal) {
        val request = onlineReveal ?: return@LaunchedEffect
        streamingProvider = request.provider
        viewModel.navigateTo(AppDestination.ONLINE)
        if (request.provider == "kuwo") viewModel.clearOnlineReveal()
        if (request.provider == "soundcloud" && request.scTrackId > 0) {
            scRevealUser = runCatching { viewModel.soundCloud.trackInfo(request.scTrackId).second }.getOrNull()
        }
    }
    var scSearch by remember { mutableStateOf<String?>(null) }
    val touchOrigin = AppTouchOrigin
    val ncmStack = rememberPageStack<NcmRoute>()
    // 网易云歌单页的页面栈放在这里保管，网易云页面重新组合时不丢
    val ncmPlaylistPages = rememberPageStack<com.olbyine.music.data.NeteasePlaylistSummary>()
    val appScope = androidx.compose.runtime.rememberCoroutineScope()
    // 从播放页（含歌手 / 专辑信息页）点进网易云艺人等子页面：播放页会先收起，
    // 一路返回到最后一层时要回到播放页（原来在信息页就回信息页），不能落到主页面上
    var ncmReturn by remember { mutableStateOf<Boolean?>(null) }
    val pushNcm: (NcmRoute) -> Unit = { route ->
        commentsFor = null
        if (sheet.value >= 0.5f && ncmStack.isEmpty) ncmReturn = infoVisible
        if (sheet.value < 0.5f) ncmStack.pushFromTouch(route) else ncmStack.push(route)
        viewModel.collapseNowPlaying()
    }
    val openNeteaseProfile: (Long) -> Unit = { userId -> pushNcm(NcmRoute.Profile(userId)) }
    val searchSoundCloud: (String) -> Unit = { query ->
        streamingProvider = "soundcloud"
        scSearch = query
        viewModel.navigateTo(AppDestination.ONLINE)
    }
    val openComments: (Long, String) -> Unit = { id, title -> commentsFor = id to title }
    var shareFor by remember { mutableStateOf<Pair<Track, String?>?>(null) }
    var wikiHistoryOpen by remember { mutableStateOf<Long?>(null) }
    var folderSheet by remember { mutableStateOf(false) }
    var equalizerSheet by remember { mutableStateOf(false) }
    val scanFolders by viewModel.scanFolders.collectAsState()
    var scOpenRequest by remember { mutableStateOf<Any?>(null) }
    val openChat: (com.olbyine.music.data.NeteaseThread) -> Unit = { thread -> pushNcm(NcmRoute.Chat(thread)) }
    val ncmEmpty = ncmStack.top == null
    LaunchedEffect(ncmEmpty) {
        if (!ncmEmpty) return@LaunchedEffect
        val toInfo = ncmReturn ?: return@LaunchedEffect
        ncmReturn = null
        if (state.destination != AppDestination.NOW_PLAYING) {
            viewModel.navigateTo(AppDestination.NOW_PLAYING)
            if (toInfo) infoVisible = true
        }
    }
    // 子页面开着时自己又打开了播放页，或者切了底栏：之后返回就不再自动回播放页
    LaunchedEffect(playerOpen) { if (playerOpen && !ncmStack.isEmpty) ncmReturn = null }
    val openArtist: (Long?, String) -> Unit = { id, name -> pushNcm(NcmRoute.Artist(id, name)) }
    val openArtistWith: (Long?, String, List<Pair<Long, String>>) -> Unit = { id, name, co ->
        pushNcm(NcmRoute.Artist(id, name, co.filter { it.second.isNotBlank() && it.first > 0L }))
    }
    val openNeteaseLink: (com.olbyine.music.data.NeteaseTarget) -> Unit = { target ->
        when (target) {
            is com.olbyine.music.data.NeteaseTarget.Song -> viewModel.openNeteaseTarget(target)
            is com.olbyine.music.data.NeteaseTarget.Playlist ->
                pushNcm(NcmRoute.Collection(com.olbyine.music.data.NeteasePlaylistSummary(target.id, "歌单", null, 0, "", liked = false, own = false)))
            is com.olbyine.music.data.NeteaseTarget.Album -> pushNcm(
                NcmRoute.Collection(com.olbyine.music.data.NeteasePlaylistSummary(target.id, "专辑", null, 0, "", liked = false, own = false, kind = com.olbyine.music.data.NeteaseCollectionKind.ALBUM)),
            )
            is com.olbyine.music.data.NeteaseTarget.Artist -> openArtist(target.id, target.name)
            is com.olbyine.music.data.NeteaseTarget.User -> openNeteaseProfile(target.id)
            is com.olbyine.music.data.NeteaseTarget.Mv -> pushNcm(NcmRoute.Mv(target.id))
            is com.olbyine.music.data.NeteaseTarget.Sheet ->
                if (target.songId > 0L) pushNcm(NcmRoute.Sheets(target.songId, ""))
                else pushNcm(NcmRoute.Sheet(target.sheetId, "", target.songId))
            is com.olbyine.music.data.NeteaseTarget.ListenTogether -> viewModel.listenTogether.joinInvitation(target.url)
            is com.olbyine.music.data.NeteaseTarget.Web -> {
                val host = runCatching { android.net.Uri.parse(target.url).host.orEmpty() }.getOrDefault("")
                if (host.endsWith("163.com") || host.endsWith("126.net")) pushNcm(NcmRoute.Web(target.url)) else openExternal(context, target.url)
            }
        }
    }
    val libraryNav = rememberLibraryNav(state.libraryFilter == com.olbyine.music.LibraryFilter.FAVORITES, state.settings.startLibrarySection)
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val appLayout = AppLayout.of(state.settings.layoutMode, configuration.screenWidthDp, configuration.screenHeightDp, configuration.smallestScreenWidthDp)
    val openLibrarySection: (LibrarySection) -> Unit = { item ->
        libraryNav.section = item
        libraryNav.albumKey = null
        viewModel.setLibraryFolderId(null)
        viewModel.setActivePlaylistId(null)
        viewModel.setLibraryFilter(if (item == LibrarySection.FAVORITES) com.olbyine.music.LibraryFilter.FAVORITES else com.olbyine.music.LibraryFilter.ALL)
        viewModel.navigateTo(AppDestination.LIBRARY)
    }
    var removeConfirmFor by remember { mutableStateOf<Track?>(null) }
    val haptics = rememberHaptics()
    val playerPopups = rememberGlassPopupHostState()

    val listening = externalLyrics.visible
    val external = externalLyrics.nowPlaying
    val externalArtwork = externalLyrics.artworkPath
    val externalTrack = remember(external?.key, externalArtwork, external?.durationMs, external?.album) {
        external?.asTrack()?.copy(coverPath = externalArtwork)
    }
    val playerState = if (listening) {
        state.copy(
            currentTrack = externalTrack,
            playback = external?.asPlaybackState() ?: PlaybackState(),
            queue = emptyList(),
        )
    } else {
        val current = state.currentTrack
        if (current != null && current.isOnline) {
            val liked = if (current.id.startsWith("sc:")) {
                current.id.removePrefix("sc:").toLongOrNull()?.let { it in soundCloudLiked } == true
            } else {
                current.id.removePrefix("ncm:").toLongOrNull()?.let { it in neteaseState.liked } == true
            }
            state.copy(currentTrack = current.copy(favorite = liked))
        } else state
    }
    val playerLyrics = if (listening) externalLyrics.document else lyrics
    val listeningInfo = if (listening) {
        ListeningInfo(external?.appName, externalLyrics.access, externalLyrics.searching, externalLyrics.message)
    } else {
        null
    }
    val togglePlay: () -> Unit = {
        haptics.click(com.olbyine.music.data.HapticArea.PLAYBACK)
        if (listening) viewModel.externalTogglePlay() else runPlaybackAction(viewModel::togglePlayPause)
    }
    val skipNext: () -> Unit = {
        haptics.click(com.olbyine.music.data.HapticArea.PLAYBACK)
        if (listening) viewModel.externalNext() else viewModel.skipNext()
    }
    val skipPrevious: () -> Unit = {
        haptics.click(com.olbyine.music.data.HapticArea.PLAYBACK)
        if (listening) viewModel.externalPrevious() else viewModel.skipPrevious()
    }
    val seekTo: (Long) -> Unit = { position -> if (listening) viewModel.externalSeek(position) else viewModel.seekTo(position) }
    var closingListening by remember { mutableStateOf(false) }
    val setListening: (Boolean) -> Unit = { on ->
        when {
            on -> viewModel.openExternalLyrics()
            state.currentTrack == null -> {
                closingListening = true
                viewModel.collapseNowPlaying()
            }
            else -> viewModel.closeExternalLyrics()
        }
    }
    val openListening: () -> Unit = {
        viewModel.openExternalLyrics()
        viewModel.navigateTo(AppDestination.NOW_PLAYING)
    }
    val openExternalApp: () -> Unit = {
        external?.packageName?.let { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { intent ->
                runCatching { context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
    val grantAccess: () -> Unit = {
        runCatching {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.refreshExternalAccess()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::importCustomBackground)
    }
    val shared = remember { SharedArtworkState() }
    val coverTrack = playerState.currentTrack
    val playerCoverPath by androidx.compose.runtime.produceState(coverTrack?.coverPath, coverTrack?.id, coverTrack?.coverPath, coverTrack?.artworkUrl, coverTrack?.uri) {
        value = withContext(Dispatchers.IO) {
            resolvePlayerCover(coverTrack) { id, title, artist -> viewModel.kuwoCover(id, title, artist) }
        }
    }
    // 全屏封面：切歌后提前算底色、解码大图，展开播放页时不会先黑一下再出封面
    androidx.compose.runtime.LaunchedEffect(coverTrack?.id, playerCoverPath, state.settings.fullScreenCover) {
        val warm = coverTrack ?: return@LaunchedEffect
        if (!state.settings.fullScreenCover) return@LaunchedEffect
        runCatching { prewarmFullCover(context, playerCoverPath?.let { warm.copy(coverPath = it) } ?: warm) }
    }
    val lxFavLive = viewModel.lxFavorites.collectAsState().value
    var coverPreviewOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var playerCoverPreview by remember { mutableStateOf<CoverPreviewRequest?>(null) }
    val density = LocalDensity.current
    val flingPx = with(density) { 700.dp.toPx() }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var miniBounds by remember { mutableStateOf<Rect?>(null) }
    val miniCoordinates = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    var miniArtBounds by remember { mutableStateOf<Rect?>(null) }
    var dockHeightPx by remember { mutableIntStateOf(0) }
    var dockCollapsed by rememberSaveable { mutableStateOf(false) }
    val overlayMiniMove = remember { androidx.compose.animation.core.Animatable(0f) }
    var overlayHandoff by remember { mutableStateOf(false) }
    val overlayOnScreen = ncmStack.entries.isNotEmpty() || webDavOpen
    val materialStyle = playerState.settings.uiStyle == com.olbyine.music.data.UiStyle.MATERIAL
    val materialDockJoined = materialStyle && !appLayout.tablet
    val webDavDockProgress by animateFloatAsState(
        targetValue = if (materialDockJoined && webDavOpen) 1f else 0f,
        animationSpec = tween(if (LocalReduceMotion.current) 0 else 260, easing = OlbyineTokens.Motion.easeOut),
        label = "webdav-dock-progress",
    )
    val overlayMiniProgress = if (materialDockJoined) {
        val entry = ncmStack.entries.firstOrNull()
        val pageProgress = entry?.let {
            it.progress.value.coerceIn(0f, 1f) * (1f - it.gesture.coerceIn(0f, 1f))
        } ?: 0f
        maxOf(pageProgress, webDavDockProgress)
    } else overlayMiniMove.value
    val miniDockToggleProgress = if (materialDockJoined) 1f - overlayMiniProgress else 1f
    val overlayMiniSuppress = overlayOnScreen || overlayMiniProgress > 0.002f
    LaunchedEffect(overlayMiniSuppress) {
        if (overlayMiniSuppress) {
            overlayHandoff = true
        } else if (overlayHandoff) {
            kotlinx.coroutines.delay(320L)
            overlayHandoff = false
        }
    }
    val miniArtBoundsProxy: (Rect) -> Unit = { bounds ->
        if (sheet.value < 0.001f && !sheet.dragging) miniArtBounds = bounds
    }
    var launchBounds by remember { mutableStateOf<Rect?>(null) }
    var baseDestination by rememberSaveable {
        mutableStateOf(if (state.destination == AppDestination.NOW_PLAYING) AppDestination.LIBRARY else state.destination)
    }
    // 子页面开着时切了底栏：之后返回就不再自动回播放页
    LaunchedEffect(baseDestination) { ncmReturn = null }
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val collapsedBounds: () -> Rect = {
        miniCoordinates[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: miniBounds?.let { box ->
            val move = overlayMiniProgress
            val shift = box.center.x - rootSize.width / 2f
            val offset = -shift * move
            // 子页面里迷你播放器会下移到屏幕底部（与 globalMiniTrack 处的 translationY 一致），收回目标也要跟着下移
            val overlayTop = rootSize.height - navBottomPx - with(density) { 10.dp.toPx() + MiniHeight.toPx() }
            val dy = (overlayTop - box.top) * move
            Rect(box.left + offset, box.top + dy, box.right + offset, box.bottom + dy)
        } ?: with(density) {
            val width = rootSize.width.toFloat()
            val height = rootSize.height.toFloat().coerceAtLeast(1f)
            val bottom = height - dockHeightPx.coerceAtLeast(96.dp.roundToPx()) + 84.dp.toPx()
            Rect(12.dp.toPx(), bottom - 66.dp.toPx(), width - 12.dp.toPx(), bottom)
        }
    }
    LaunchedEffect(state.destination) {
        if (state.destination != AppDestination.NOW_PLAYING) baseDestination = state.destination
    }
    val neteaseSignedIn = viewModel.neteaseClient.account.collectAsState().value != null
    LaunchedEffect(state.libraryLoaded, neteaseSignedIn) {
        if (state.libraryLoaded && neteaseSignedIn) viewModel.startComposerEnrichment()
    }
    LaunchedEffect(playerOpen) {
        if (playerOpen && sheet.value < .01f && !sheet.dragging && launchBounds == null) {
            val pressed = AppTouchOrigin.bounds?.takeIf {
                android.os.SystemClock.uptimeMillis() - AppTouchOrigin.boundsAt < 3_000 && it.width > 4f && it.height > 4f
            }
            val mini = if (materialDockJoined) miniCoordinates[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: miniBounds else miniBounds
            if (pressed != null && (mini == null || !pressed.overlaps(mini)) && pressed.top < rootSize.height - dockHeightPx) {
                launchBounds = pressed
            }
        }
        val target = if (playerOpen) 1f else 0f
        if (!sheet.dragging && sheet.target != target) {
            if (target == 1f && sheet.value < .001f) {
                sheet.prepare(target)
                snapshotFlow { shared.ready && (playerState.currentTrack == null || shared.bounds != null) }.first { it }
                androidx.compose.runtime.withFrameNanos { }
                androidx.compose.runtime.withFrameNanos { }
            }
            sheet.settle(target)
        }
    }
    LaunchedEffect(playerState.currentTrack?.id) { if (playerState.currentTrack == null) infoVisible = false }
    LaunchedEffect(pageTarget) {
        val target = pageTarget
        if (pager.dragging || pager.target == target) return@LaunchedEffect
        if (target == 0f && sheet.target == 0f) {
            snapshotFlow { sheet.value <= 0.001f || sheet.target == 1f }.first { it }
            if (sheet.target == 1f) pager.settle(0f) else pager.snap(0f)
        } else {
            pager.settle(target)
        }
    }
    val sheetComposed by remember { derivedStateOf { sheet.value > 0.001f || sheet.target > 0f || sheet.dragging } }
    GlassMotion.Drive { sheet.value; pager.value }
    val sheetSettledOpen by remember { derivedStateOf { sheet.value > 0.98f && !sheet.dragging } }
    val mainHidden by remember { derivedStateOf { sheet.value >= 0.999f } }
    val lyricsShown by remember { derivedStateOf { pager.value > 0.01f || pager.dragging } }
    val playerPageShown by remember { derivedStateOf { sheet.value > 0.3f && kotlin.math.abs(pager.value) < 0.99f } }
    val infoShown by remember { derivedStateOf { pager.value < -0.01f || pager.dragging } }
    LaunchedEffect(sheetSettledOpen) { if (sheetSettledOpen) launchBounds = null }
    LaunchedEffect(launchBounds) {
        if (launchBounds != null) {
            delay(2_500)
            if (sheet.target < 1f) launchBounds = null
        }
    }
    var lyricsWarm by remember { mutableStateOf(false) }
    LaunchedEffect(sheetSettledOpen, playerState.currentTrack != null) {
        if (sheetSettledOpen && playerState.currentTrack != null && !lyricsWarm) {
            delay(450)
            lyricsWarm = true
        }
    }
    LaunchedEffect(sheetComposed) { if (!sheetComposed) lyricsWarm = false }
    // 开了监听却没有任何软件可听时，播放页一收起就退出监听：
    // 否则底栏的歌曲是空的，整条播放栏都不见了
    LaunchedEffect(playerOpen, listening, external == null) {
        if (!playerOpen && listening && external == null && state.currentTrack != null) viewModel.closeExternalLyrics()
    }
    LaunchedEffect(closingListening) {
        if (!closingListening) return@LaunchedEffect
        snapshotFlow { sheet.value <= 0.001f || sheet.target == 1f }.first { it }
        if (sheet.target != 1f) viewModel.closeExternalLyrics()
        closingListening = false
    }

    val view = LocalView.current
    val baseDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    LaunchedEffect(baseDark, state.settings.backgroundStyle, view) {
        snapshotFlow { sheet.value > 0.5f }.collect { overPlayer ->
            setSystemBarsLight(view, light = !baseDark && (!overPlayer || state.settings.backgroundStyle == "off"))
        }
    }
    val activity = remember(context) { context.findActivity() }
    LaunchedEffect(activity) {
        snapshotFlow {
            when {
                sheet.value < 0.5f -> RefreshMode.SYSTEM
                pager.value > 0.5f || appLayout.splitPlayer -> RefreshMode.LYRICS
                else -> RefreshMode.PLAYER
            }
        }.collect { mode -> activity?.applyRefreshMode(mode) }
    }

    androidx.compose.runtime.key(playerOpen || state.lyricsVisible) {
        BackHandler(enabled = playerOpen || state.lyricsVisible) {
            when {
                state.lyricsVisible -> viewModel.showLyrics(false)
                infoVisible -> infoVisible = false
                else -> viewModel.collapseNowPlaying()
            }
        }
    }
    LaunchedEffect(appLayout.splitPlayer) {
        if (appLayout.splitPlayer && state.lyricsVisible) viewModel.showLyrics(false)
    }
    LaunchedEffect(playerOpen) {
        if (!playerOpen) {
            infoVisible = false
            queueOpen = false
        }
    }

    val overlayMiniOpen = overlayOnScreen && playerState.currentTrack != null
    LaunchedEffect(overlayMiniOpen, materialDockJoined) {
        if (materialDockJoined) return@LaunchedEffect
        val target = if (overlayMiniOpen) 1f else 0f
        val from = overlayMiniMove.value
        if (kotlin.math.abs(from - target) > 0.002f) {
            val durationMs = if (target > from) 320 else 260
            // 跟屏幕刷新同步推进（原来每 8ms 轮询一次，刷新率低时会多做无用功，高时又可能漏帧）
            var startNs = -1L
            var elapsed = 0L
            while (elapsed < durationMs) {
                val step = OlbyineTokens.Motion.easeOut.transform((elapsed.toFloat() / durationMs).coerceIn(0f, 1f))
                overlayMiniMove.snapTo(from + (target - from) * step)
                val frame = androidx.compose.runtime.withFrameNanos { it }
                if (startNs < 0L) startNs = frame
                elapsed = (frame - startNs) / 1_000_000L
            }
        }
        overlayMiniMove.snapTo(target)
    }
    val miniDrag: (Float) -> Unit = { deltaY ->
        sheet.drag((sheet.value - deltaY / collapsedBounds().top.coerceAtLeast(1f)).coerceIn(0f, 1f))
    }
    val miniDragStop: (Float) -> Unit = { velocityY ->
        val velocity = -velocityY / collapsedBounds().top.coerceAtLeast(1f)
        if (sheet.value > 0.22f || velocityY < -flingPx) {
            sheet.settle(1f, velocity)
            viewModel.navigateTo(AppDestination.NOW_PLAYING)
        } else {
            sheet.settle(0f, velocity)
        }
    }
    val miniClock = rememberLyricClock(playerState.playback, state.settings.lyricOffsetMs, active = !sheetSettledOpen)
    val miniLyric = rememberMiniLyric(playerLyrics, playerState.currentTrack?.id, miniClock)
    val dockReveal by animateFloatAsState(
        targetValue = if (dockCollapsed && !appLayout.tablet && playerState.currentTrack != null) 0f else 1f,
        animationSpec = tween(if (LocalReduceMotion.current) 0 else 260, easing = OlbyineTokens.Motion.easeOut),
        label = "dock-reveal",
    )
    val onToggleDock: (() -> Unit)? = if (!appLayout.tablet &&
        (materialDockJoined || !overlayOnScreen && overlayMiniProgress < .002f)) {
        {
            if (!overlayOnScreen && overlayMiniProgress < .002f) dockCollapsed = !dockCollapsed
        }
    } else null
    val joinedDockHeightPx = if (materialDockJoined) {
        val navigationHeight = with(density) { MaterialNavigationHeight.roundToPx() } + navBottomPx
        val bottomPadding = with(density) { if (navBottomPx > 0) navBottomPx + 6.dp.roundToPx() else 10.dp.roundToPx() }
        dockVisibleHeight(navigationHeight, bottomPadding, dockReveal)
    } else null
    val miniDockJoin = if (materialDockJoined) 1f - overlayMiniProgress else 0f
    val dockColorScheme = MaterialTheme.colorScheme

    var lastBackAt by remember { mutableStateOf(0L) }
    BackHandler {
        val now = System.currentTimeMillis()
        if (now - lastBackAt in 1L..2_000L) {
            activity?.finish()
        } else {
            lastBackAt = now
            android.widget.Toast.makeText(context, "再按一次退出应用", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { rootSize = it }
            .trackTouches(touchOrigin)
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (sheet.value >= 0.999f) 0f else 1f
                }
                .drawWithContent {
                    drawContent()
                    val p = sheet.value.coerceIn(0f, 1f)
                    if (p > 0f) drawRect(Color.Black.copy(alpha = 0.38f * p))
                },
        ) {
            CompositionLocalProvider(LocalMotionPaused provides mainHidden, LocalTrackActions provides trackActions, LocalNeteaseLike provides neteaseLike, LocalLxFavorites provides viewModel.lxPlaylists.favoriteIdsFlow, LocalLxFavoriteToggle provides viewModel::toggleLxFavorite, LocalGlassPopupHost provides basePopups, LocalOpenWebDav provides { webDavOpen = true }, LocalAppLayout provides appLayout, LocalLyricFeed provides LyricFeed(playerLyrics, playerLyrics.trackId, miniClock, state.settings.lyricTranslation), LocalNeteaseComments provides openComments, LocalScComments provides openScComments, LocalSearchSoundCloud provides searchSoundCloud, LocalNeteaseProfile provides openNeteaseProfile, LocalNeteaseChat provides openChat, LocalNeteaseLinks provides openNeteaseLink, LocalOpenArtist provides openArtist, LocalOpenArtistWith provides openArtistWith, LocalIsPlaying provides { playerState.playback.isPlaying }, LocalPlayerLaunch provides { bounds -> if (sheet.value < 0.001f && !sheet.dragging) launchBounds = bounds }) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = { androidx.compose.animation.AnimatedVisibility(
                    visible = !(NcmSelection.active && !appLayout.tablet) && !ImmersivePreview.active.value,
                    enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it },
                    exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it },
                ) { CompositionLocalProvider(LocalOnGlass provides true) {
                    BottomDock(
                        state = playerState,
                        selected = baseDestination,
                        source = dockSource,
                        lyric = miniLyric,
                        lyricClock = miniClock,
                        modifier = Modifier.onSizeChanged { dockHeightPx = it.height }
                            .then(if (materialDockJoined) {
                                Modifier
                                    .layout { measurable, constraints ->
                                        val placeable = measurable.measure(constraints.copy(minHeight = 0))
                                        val height = (placeable.height * (1f - overlayMiniProgress)).toInt()
                                        layout(placeable.width, height) { placeable.placeRelative(0, 0) }
                                    }
                                    .clipToBounds()
                                    .graphicsLayer { alpha = (1f - overlayMiniProgress * 3f).coerceIn(0f, 1f) }
                                    .then(if (overlayMiniProgress > .001f) Modifier.clearAndSetSemantics {} else Modifier)
                            } else Modifier),
                        onMiniBounds = { bounds -> miniBounds = bounds },
                        onOpenPlayer = { viewModel.navigateTo(AppDestination.NOW_PLAYING) },
                        onToggle = togglePlay,
                        onNext = skipNext,
                        onPrevious = skipPrevious,
                        onDragStart = { sheet.drag(sheet.value) },
                        onDrag = miniDrag,
                        onDragStop = miniDragStop,
                        onDragCancel = { sheet.settle(if (playerOpen) 1f else 0f) },
                        onSelect = viewModel::navigateTo,
                        tablet = appLayout.tablet,
                        startInset = appLayout.sidebarWidth,
                        miniSuppressed = overlayMiniSuppress,
                        instantMini = overlayHandoff,
                        onMiniArtBounds = miniArtBoundsProxy,
                        dockReveal = dockReveal,
                        joinedDockHeightPx = joinedDockHeightPx,
                    )
                } } },
            ) { scaffoldPadding ->
                val customBackground = state.settings.customBackgroundPath
                val artworkBackdrop = playerCoverPath?.takeIf { state.settings.artworkBackdrop && customBackground == null }
                val animeTheme = state.settings.animeTheme.takeIf { AnimeThemes.valid(it) && customBackground == null }
                val themeDesignId = state.settings.themeDesignId.takeIf { it.isNotBlank() && customBackground == null }
                val pageBackdrop = customBackground != null || artworkBackdrop != null || animeTheme != null || themeDesignId != null
                Box(Modifier.fillMaxSize().backdropSource(dockSource).dismissKeyboardOnTap()) {
                KeyboardDismissLayer()
                // 背景单独录一层，二级页面拿它做高斯模糊底
                Box(Modifier.fillMaxSize().then(if (pageBackdrop) Modifier.backdropSource(wallpaperSource) else Modifier)) {
                when {
                    customBackground != null -> CustomBackground(
                        path = customBackground,
                        blur = state.settings.customBackgroundBlur,
                        dim = state.settings.customBackgroundDim,
                        scrim = MaterialTheme.colorScheme.background,
                    )
                    // 播放页完全展开时主界面整层透明不画，背景的逐帧动画也停下来
                    themeDesignId != null -> CompositionLocalProvider(LocalMotionPaused provides mainHidden) {
                        ThemeDesignBackdrop(themeDesignId, state.settings.themeAccent, viewModel, MaterialTheme.colorScheme.background, baseDark)
                    }
                    animeTheme != null -> CompositionLocalProvider(LocalMotionPaused provides mainHidden) {
                        AnimeBackdrop(
                            theme = animeTheme,
                            dark = baseDark,
                            scrim = MaterialTheme.colorScheme.background,
                        )
                    }
                    else -> {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                        androidx.compose.animation.Crossfade(
                            targetState = artworkBackdrop,
                            animationSpec = tween(700),
                            label = "artwork-backdrop",
                        ) { cover ->
                            if (cover != null) {
                                CustomBackground(
                                    path = cover,
                                    blur = 1f,
                                    dim = if (baseDark) .58f else .52f,
                                    scrim = MaterialTheme.colorScheme.background,
                                )
                            }
                        }
                    }
                }
                }
                val tabMaterial = LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL
                val tabReduce = LocalReduceMotion.current
                AnimatedContent(
                    targetState = baseDestination,
                    modifier = Modifier.fillMaxSize().padding(start = appLayout.sidebarWidth),
                    transitionSpec = {
                        val from = DockTabs.indexOfFirst { it.destination == initialState }
                        val to = DockTabs.indexOfFirst { it.destination == targetState }
                        tabSwitch(if (to >= from) 1 else -1, tabMaterial, tabReduce)
                    },
                    label = "base-page",
                ) { destination ->
                    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop, LocalPageWallpaper provides wallpaperSource.takeIf { pageBackdrop }) {
                    when (destination) {
                        AppDestination.SETTINGS -> SettingsScreen(
                            state = state,
                            viewModel = viewModel,
                            bottomContentPadding = scaffoldPadding.calculateBottomPadding(),
                            onImportFont = { fontPicker.launch(arrayOf("*/*")) },
                            onPickBackground = {
                                backgroundPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onExternalLyrics = openListening,
                            onNeteaseLogin = viewModel::openNeteaseLogin,
                        )
                        AppDestination.ONLINE -> CompositionLocalProvider(
                            LocalStreamingSwitch provides {
                                var providerMenu by remember { mutableStateOf(false) }
                                Box {
                                    PillButton(
                                        when (streamingProvider) {
                                            "soundcloud" -> "SoundCloud"
                                            "navidrome" -> "Navidrome"
                                            "kuwo" -> "洛雪音乐"
                                            else -> "网易云"
                                        },
                                        { providerMenu = true },
                                        icon = Icons.Rounded.SwapHoriz,
                                        style = PillStyle.TONAL,
                                        height = 36.dp,
                                    )
                                    OlbyineDropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                                        listOf(
                                            "netease" to "网易云音乐",
                                            "kuwo" to "洛雪音乐",
                                            "soundcloud" to "SoundCloud",
                                            "navidrome" to "Navidrome",
                                        ).forEach { (key, label) ->
                                            GlassMenuItem(label, {
                                                providerMenu = false
                                                if (key != streamingProvider) {
                                                    haptics.tick(com.olbyine.music.data.HapticArea.MENUS)
                                                    streamingProvider = key
                                                }
                                            }, selected = key == streamingProvider)
                                        }
                                        MenuDivider()
                                        val pinned = state.settings.startStreamingProvider == streamingProvider
                                        GlassMenuItem(
                                            if (pinned) "已固定为启动首页" else "固定为启动首页",
                                            {
                                                providerMenu = false
                                                if (!pinned) {
                                                    viewModel.setStartStreamingProvider(streamingProvider)
                                                    viewModel.showMessage("以后启动会直接打开当前流媒体来源")
                                                }
                                            },
                                            icon = Icons.Rounded.PushPin,
                                            selected = pinned,
                                        )
                                    }
                                }
                            },
                            LocalPlayNextTrack provides { track -> runPlaybackAction { viewModel.playNext(listOf(track)) } },
                            LocalLxNeteaseFallback provides lxNeteaseFallback,
                            LocalNeteaseDownload provides { song -> downloadTarget = song },
                            LocalNeteaseDownloadMany provides { songs ->
                                val level = playerState.settings.neteaseDownloadQuality
                                viewModel.downloadNeteaseSongs(songs, level)
                            },
                            LocalDownloadTrack provides { track -> downloadTarget = neteaseSongOf(track) },
                            LocalNeteaseDownloads provides neteaseDownloads,
                            LocalSearchSoundCloud provides searchSoundCloud,
                            LocalNcmPush provides pushNcm,
                            LocalCollectionResume provides { key -> collectionResume[key] },
                            LocalResumeCollection provides { key, songs -> runPlaybackAction { viewModel.resumeNeteaseCollection(key, songs) } },
                            LocalPlayNeteaseCollection provides { key, songs, index, shuffle, startMs ->
                                runPlaybackAction { viewModel.playNeteaseSongs(songs, index, shuffle, key, startMs) }
                            },
                            LocalActiveCollection provides activeCollection,
                        ) {
                            AnimatedContent(
                                targetState = streamingProvider,
                                transitionSpec = {
                                    val order = listOf("netease", "kuwo", "soundcloud", "navidrome")
                                    tabSwitch(if (order.indexOf(targetState) > order.indexOf(initialState)) 1 else -1, tabMaterial, tabReduce)
                                },
                                label = "streaming-provider",
                            ) { provider ->
                            if (provider == "kuwo") {
                                KuwoScreen(
                                    state = kuwoState,
                                    bottomPadding = scaffoldPadding.calculateBottomPadding(),
                                    currentTrackId = state.currentTrack?.id,
                                    isPlaying = state.playback.isPlaying,
                                    onSearch = viewModel::searchKuwo,
                                    onSearchPlaylists = viewModel::searchKuwoPlaylists,
                                    onLoadHot = viewModel::loadKuwoHot,
                                    onLoadMine = viewModel::loadLxPlaylists,
                                    onLoadExplore = viewModel::loadKuwoExplore,
                                    onRecommendSort = viewModel::setKuwoRecommendSort,
                                    onOpenBoard = viewModel::openKuwoBoard,
                                    onOpenPlaylist = viewModel::openKuwoPlaylist,
                                    onOpenMine = viewModel::openLxPlaylist,
                                    onRetryMine = viewModel::retryLxMatches,
                                    onDeleteMine = viewModel::deleteLxPlaylist,
                                    onRenameMine = viewModel::renameLxPlaylist,
                                    onCreateMine = viewModel::createLxPlaylist,
                                    onImportBytes = { bytes, name -> viewModel.importLxPlaylistFile(bytes, name) },
                                    onImportText = { text, name -> viewModel.importLxPlaylist(text, name) },
                                    onExportMine = { id -> viewModel.exportLxPlaylist(id) },
                                    onAddToMine = { id, songs -> viewModel.addSongsToLxPlaylist(id, songs) },
                                    onRemoveFromMine = viewModel::removeSongFromLxPlaylistAt,
                                    onRemoveManyFromMine = viewModel::removeSongsFromLxPlaylistAt,
                                    onPlayNextMany = { songs -> runPlaybackAction { viewModel.playNext(songs.filter { it.isMatched }.map { it.toTrack() }) } },
                                    onCloseCollection = viewModel::closeKuwoCollection,
                                    backGestureEnabled = !playerOpen && !state.lyricsVisible,
                                    onPlay = { songs, index, shuffle -> runPlaybackAction { viewModel.playKuwo(songs, index, shuffle) } },
                                )
                            } else if (provider == "navidrome") {
                                NavidromeScreen(
                                    client = viewModel.navidrome,
                                    bottomPadding = scaffoldPadding.calculateBottomPadding(),
                                    currentTrackId = state.currentTrack?.id,
                                    isPlaying = state.playback.isPlaying,
                                    onPlay = { songs, index, shuffle, origin -> runPlaybackAction { viewModel.playNavidrome(songs, index, shuffle, origin) } },
                                    revealTitle = onlineReveal?.takeIf { it.provider == "navidrome" }?.title,
                                    revealAlbum = onlineReveal?.takeIf { it.provider == "navidrome" }?.ndAlbum,
                                    onRevealHandled = viewModel::clearOnlineReveal,
                                )
                            } else if (provider == "soundcloud") {
                                SoundCloudScreen(
                                    client = viewModel.soundCloud,
                                    bottomPadding = scaffoldPadding.calculateBottomPadding(),
                                    currentTrackId = state.currentTrack?.id,
                                    isPlaying = state.playback.isPlaying,
                                    searchRequest = scSearch,
                                    onSearchHandled = { scSearch = null },
                                    openUser = scOpenRequest as? com.olbyine.music.data.ScUser,
                                    onOpenUserHandled = { scOpenRequest = null },
                                    revealUser = scRevealUser,
                                    revealPlaylist = onlineReveal?.takeIf { it.provider == "soundcloud" }?.scPlaylist,
                                    revealTrackId = onlineReveal?.takeIf { it.provider == "soundcloud" }?.scTrackId,
                                    onRevealHandled = {
                                        scRevealUser = null
                                        viewModel.clearOnlineReveal()
                                    },
                                    onPlay = { tracks, index, shuffle, origin -> runPlaybackAction { viewModel.playSoundCloud(tracks, index, shuffle, origin) } },
                                )
                            } else {
                                NeteaseScreen(
                            state = neteaseState,
                            onlinePlayback = state.settings.neteaseOnline,
                            bottomContentPadding = scaffoldPadding.calculateBottomPadding(),
                            currentTrackId = state.currentTrack?.id,
                            isPlaying = state.playback.isPlaying,
                            onLogin = viewModel::openNeteaseLogin,
                            onRefresh = viewModel::loadNeteasePlaylists,
                            onOpenPlaylist = viewModel::openNeteasePlaylist,
                            onClosePlaylist = viewModel::closeNeteasePlaylist,
                            onPlay = { songs, index, shuffle -> runPlaybackAction { viewModel.playNeteaseSongs(songs, index, shuffle) } },
                            onLike = viewModel::toggleNeteaseLike,
                            onSaveLocal = viewModel::saveNeteasePlaylistLocally,
                            onOnlinePlayback = viewModel::setNeteaseOnline,
                            onSignOut = viewModel::signOutNetease,
                            client = viewModel.neteaseClient,
                            revealSongId = onlineReveal?.takeIf { it.provider == "netease" }?.songId,
                            onRevealHandled = viewModel::clearOnlineReveal,
                            pageStack = ncmPlaylistPages,
                            onRemoved = viewModel::dropNeteaseSongs,
                        )
                            }
                            }
                        }
                        else -> LibraryScreen(
                            state = state,
                            albums = albums,
                            importProgress = importProgress,
                            bottomContentPadding = scaffoldPadding.calculateBottomPadding(),
                            onDeleteTracks = viewModel::deleteTracks,
                            onAddTracksToPlaylist = viewModel::addTracksToPlaylist,
                            onSearch = viewModel::setSearch,
                            onFilter = viewModel::setLibraryFilter,
                            onPlayTracks = { tracks, index, origin -> runPlaybackAction { viewModel.playTracks(tracks, index, origin) } },
                            onPlayNext = { track -> runPlaybackAction { viewModel.playNext(listOf(track)) } },
                            onPlayInOrder = playInOrder,
                            onShufflePlay = shufflePlay,
                            onFavorite = viewModel::toggleFavorite,
                            onDelete = viewModel::deleteTrack,
                            onEdit = viewModel::updateMetadata,
                            onImportAudio = openAudioPicker,
                            onImportFolder = { viewModel.refreshScanFolders(); folderSheet = true },
                            onImportLyrics = openLyricsPicker,
                            onSearchLyrics = viewModel::searchOnlineLyrics,
                            onViewMode = viewModel::setLibraryViewMode,
                            onSortMode = viewModel::setLibrarySortMode,
                            onFolder = viewModel::setLibraryFolderId,
                            onPlaylist = viewModel::setActivePlaylistId,
                            onCreatePlaylist = viewModel::createPlaylist,
                            onRenamePlaylist = viewModel::renamePlaylist,
                            onDeletePlaylist = viewModel::deletePlaylist,
                            onAddToPlaylist = viewModel::addToPlaylist,
                            onRemoveFromPlaylist = viewModel::removeFromPlaylist,
                            onReorderPlaylistTracks = viewModel::reorderPlaylistTracks,
                            onReorderPlaylists = viewModel::reorderPlaylists,
                            onMatchMetadata = { track -> viewModel.matchMetadata(track) },
                            onImportNeteasePlaylist = viewModel::openPlaylistImport,
                            onAddStreamedPlaylist = viewModel::openStreamedPlaylistPicker,
                            onExternalLyrics = openListening,
                            albumRequest = albumRequest,
                            composerRequest = composerRequest,
                            onComposerRequestHandled = viewModel::consumeComposerRequest,
                            revealTrackId = trackReveal,
                            onRevealHandled = viewModel::clearTrackReveal,
                            onPlayOrigin = viewModel::setPlayOrigin,
                            onAlbumRequestHandled = viewModel::consumeAlbumRequest,
                            nav = libraryNav,
                            onAlbumStyle = viewModel::setAlbumStyle,
                            onAlbumSort = viewModel::setAlbumSort,
                            onAlbumOrder = viewModel::setAlbumOrder,
                            onLibraryCustomOrder = viewModel::setLibraryCustomOrder,
                            onReorderLibrary = viewModel::reorderLibraryTracks,
                        )
                    }
                    }
                }
                }
                if (playerFx(com.olbyine.music.data.PlayerFx.GRADUAL_BLUR) && !appLayout.tablet && dockHeightPx > 0 && !NcmSelection.active) {
                    val dockHeight = with(androidx.compose.ui.platform.LocalDensity.current) { dockHeightPx.toDp() }
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(dockHeight + 18.dp)
                                .gradualBlur(dockSource, BlurEdge.BOTTOM, strength = 10.dp, layers = 4, solid = dockHeight),
                        )
                    }
                }
                if (appLayout.tablet) {
                    TabletSidebar(
                        layout = appLayout,
                        destination = state.destination,
                        section = libraryNav.section,
                        playlists = state.playlists,
                        activePlaylistId = state.activePlaylistId,
                        favoriteCount = remember(state.tracks) { state.tracks.count { it.favorite } },
                        source = dockSource,
                        onLibrary = openLibrarySection,
                        onPlaylist = { id ->
                            openLibrarySection(LibrarySection.PLAYLISTS)
                            viewModel.setActivePlaylistId(id)
                        },
                        onDestination = viewModel::navigateTo,
                        onWebDav = { webDavOpen = true },
                        streamingProvider = streamingProvider,
                        onStreaming = { provider -> streamingProvider = provider; viewModel.navigateTo(AppDestination.ONLINE) },
                        modifier = Modifier.width(appLayout.sidebarWidth),
                    )
                }
            }
            }
            CompositionLocalProvider(LocalGlassPopupHost provides basePopups) {
                WebDavScreen(
                    visible = webDavOpen,
                    repository = viewModel.webDav,
                    importing = state.importing,
                    importProgress = importProgress,
                    backEnabled = !playerOpen,
                    onDismiss = { webDavOpen = false },
                    onImport = { server, url -> viewModel.importWebDav(server, url) },
                    onPlay = { server, entries, index -> runPlaybackAction { viewModel.playWebDav(server, entries, index) } },
                )
            }
            val overlayWallpaper = wallpaperSource.takeIf {
                state.settings.customBackgroundPath != null || (playerCoverPath != null && state.settings.artworkBackdrop) ||
                    AnimeThemes.valid(state.settings.animeTheme) || state.settings.themeDesignId.isNotBlank()
            }
            CompositionLocalProvider(
                LocalPageWallpaper provides overlayWallpaper,
                LocalTrackActions provides trackActions,
                LocalGlassPopupHost provides basePopups,
                LocalNeteaseLike provides neteaseLike, LocalLxFavorites provides viewModel.lxPlaylists.favoriteIdsFlow, LocalLxFavoriteToggle provides viewModel::toggleLxFavorite,
                LocalNeteaseLinks provides openNeteaseLink,
                LocalNeteaseProfile provides openNeteaseProfile,
                LocalNeteaseComments provides openComments,
                LocalNeteaseChat provides openChat,
                LocalOpenArtist provides openArtist, LocalOpenArtistWith provides openArtistWith,
                LocalLxNeteaseFallback provides lxNeteaseFallback,
                LocalPlayNextTrack provides { track -> runPlaybackAction { viewModel.playNext(listOf(track)) } },
                LocalNeteaseDownload provides { song -> downloadTarget = song },
                LocalNeteaseDownloadMany provides { songs ->
                    val level = playerState.settings.neteaseDownloadQuality
                    viewModel.downloadNeteaseSongs(songs, level)
                },
                LocalSearchSoundCloud provides { query ->
                    ncmReturn = null
                    ncmStack.clear()
                    searchSoundCloud(query)
                },
                LocalDownloadTrack provides { track -> downloadTarget = neteaseSongOf(track) },
                LocalNeteaseDownloads provides neteaseDownloads,
                LocalCollectionResume provides { key -> collectionResume[key] },
                LocalResumeCollection provides { key, songs -> runPlaybackAction { viewModel.resumeNeteaseCollection(key, songs) } },
                LocalPlayNeteaseCollection provides { key, songs, index, shuffle, startMs ->
                    runPlaybackAction { viewModel.playNeteaseSongs(songs, index, shuffle, key, startMs) }
                },
                LocalActiveCollection provides activeCollection,
                LocalIsPlaying provides { playerState.playback.isPlaying },
            ) {
                Box(Modifier.fillMaxSize().backdropSource(overlaySource)) {
                CompositionLocalProvider(
                    LocalOverlayMiniInset provides if (overlayOnScreen) MiniHeight + 20.dp + with(density) { navBottomPx.toDp() } else 0.dp,
                ) {
                NeteaseOverlayHost(
                    stack = ncmStack,
                    client = viewModel.neteaseClient,
                    currentTrackId = state.currentTrack?.id,
                    backEnabled = !playerOpen,
                    onPush = pushNcm,
                    onPlay = { songs, index, shuffle -> runPlaybackAction { viewModel.playNeteaseSongs(songs, index, shuffle) } },
                    onPlayNext = { songs ->
                        runPlaybackAction { viewModel.playNext(songs.map { it.toTrack() }) }
                    },
                    onDownloadSong = { song ->
                        val level = playerState.settings.neteaseDownloadQuality
                        viewModel.downloadNeteaseSong(song, level)
                    },
                    playlistPage = { playlist, onBack ->
                        var page by remember(playlist.id) {
                            mutableStateOf(com.olbyine.music.NeteaseUiState(openPlaylist = playlist, songsLoading = true))
                        }
                        LaunchedEffect(playlist.id) { viewModel.neteasePlaylistPage(playlist).collect { page = it } }
                        CompositionLocalProvider(
                            LocalResumeCollection provides { key, songs -> runPlaybackAction { viewModel.resumeNeteaseCollection(key, songs, page) } },
                            LocalPlayNeteaseCollection provides { key, songs, index, shuffle, startMs ->
                                runPlaybackAction { viewModel.playNeteaseSongs(songs, index, shuffle, key, startMs, page) }
                            },
                        ) {
                            NeteasePlaylistPage(
                                playlist = playlist,
                                state = page.copy(liked = neteaseState.liked),
                                onlinePlayback = state.settings.neteaseOnline,
                                bottomContentPadding = LocalOverlayMiniInset.current,
                                currentTrackId = state.currentTrack?.id,
                                isPlaying = state.playback.isPlaying,
                                onBack = onBack,
                                onPlay = { songs, index, shuffle -> runPlaybackAction { viewModel.playNeteaseSongs(songs, index, shuffle, page = page) } },
                                onLike = viewModel::toggleNeteaseLike,
                                onSaveLocal = { viewModel.saveNeteasePlaylistLocally(page) },
                                client = viewModel.neteaseClient,
                                onRemoved = { ids ->
                                    val gone = ids.toHashSet()
                                    page = page.copy(songs = page.songs.filter { it.id !in gone })
                                },
                            )
                        }
                    },
                )
                }
                }
                val globalMiniTrack = playerState.currentTrack
                val chatOpen = ncmStack.top is NcmRoute.Chat
                val webDavMiniFade = androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (webDavOpen || chatOpen) 0f else 1f,
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 220),
                    label = "webdav-mini-fade",
                )
                if (globalMiniTrack != null && !NcmSelection.active && !ImmersivePreview.active.value && webDavMiniFade.value > 0.002f) {
                    val slot = miniBounds
                    val slotTop = joinedDockHeightPx?.let { height ->
                        (rootSize.height - height - with(density) { MiniHeight.roundToPx() }).coerceAtLeast(0).toFloat()
                    } ?: slot?.top
                        ?: (rootSize.height - dockHeightPx - with(density) { MiniHeight.toPx() }).coerceAtLeast(0f)
                    val dockCenterX = if (materialDockJoined) rootSize.width / 2f else slot?.center?.x ?: (rootSize.width / 2f)
                    val overlayTopY = rootSize.height - navBottomPx - with(density) { 10.dp.toPx() + MiniHeight.toPx() }
                    CompositionLocalProvider(LocalOnGlass provides true) {
                        val slotLeftDp = if (materialDockJoined) 0.dp else slot?.left?.let { with(density) { it.toDp() } } ?: 12.dp
                        val slotWidthDp = if (materialDockJoined) with(density) { rootSize.width.toDp() }
                            else slot?.width?.let { with(density) { it.toDp() } }
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .offset { androidx.compose.ui.unit.IntOffset(0, slotTop.toInt()) },
                            contentAlignment = Alignment.TopStart,
                        ) {
                            Box(
                                Modifier
                                    .offset(x = slotLeftDp)
                                    .then(if (slotWidthDp != null) Modifier.width(slotWidthDp) else Modifier.fillMaxWidth())
                                    .padding(horizontal = 12.dp - 4.dp * miniDockJoin),
                                contentAlignment = Alignment.Center,
                            ) {
                                MiniPlayer(
                                    track = playerCoverPath?.let { globalMiniTrack.copy(coverPath = it) } ?: globalMiniTrack,
                                    playback = playerState.playback,
                                    lyric = miniLyric.value,
                                    lyricClock = miniClock,
                                    source = if (!ncmStack.isEmpty && overlayMiniProgress > 0.99f) overlaySource else dockSource,
                                    style = miniPlayerStyle(playerState.settings.liquidGlassEnabled && LocalStyleSpec.current.dock == DockKind.FLOATING_GLASS, miniDockJoin),
                                    modifier = (if (appLayout.tablet) Modifier.widthIn(max = 600.dp) else Modifier.fillMaxWidth())
                                        .graphicsLayer {
                                        translationX = -(dockCenterX - rootSize.width / 2f) * overlayMiniProgress
                                        translationY = (overlayTopY - slotTop) * overlayMiniProgress - (1f - webDavMiniFade.value) * 28.dp.toPx()
                                        alpha = if (sheetComposed) 0f else webDavMiniFade.value * if (slot != null) 1f else 0f
                                        scaleX = .94f + .06f * webDavMiniFade.value
                                        scaleY = .94f + .06f * webDavMiniFade.value
                                        clip = false
                                    }
                                        .onGloballyPositioned { miniCoordinates[0] = it },
                                    onOpen = { viewModel.navigateTo(AppDestination.NOW_PLAYING) },
                                    onToggle = togglePlay,
                                    onNext = skipNext,
                                    onPrevious = skipPrevious,
                                    onDragStart = { sheet.drag(sheet.value) },
                                    onDrag = miniDrag,
                                    onDragStop = miniDragStop,
                                    onDragCancel = { sheet.settle(if (playerOpen) 1f else 0f) },
                                    onArtBounds = miniArtBoundsProxy,
                                    dockCollapsed = dockCollapsed,
                                    dockReveal = dockReveal,
                                    onToggleDock = onToggleDock,
                                    dockToggleProgress = miniDockToggleProgress,
                                )
                            }
                        }
                    }
                }

            }
            SphereScrimOverlay()
            GlassPopupLayer(basePopups, if (overlayOnScreen) overlaySource else dockSource, popupGlassStyle(state.settings.glassPopups, state.settings.glassBlur))
        }

        if (sheetComposed) {
            val track = playerState.currentTrack
            val setPage: (Int) -> Unit = { requested ->
                val page = if (appLayout.splitPlayer && requested == 1) 0 else requested
                infoVisible = page == -1
                if (state.lyricsVisible != (page == 1)) viewModel.showLyrics(page == 1)
            }
            val onPlayMode: (PlayMode) -> Unit = { mode ->
                when (mode) {
                    PlayMode.SEQUENTIAL -> viewModel.setPlayMode(false, Player.REPEAT_MODE_OFF)
                    PlayMode.REPEAT_ALL -> viewModel.setPlayMode(false, Player.REPEAT_MODE_ALL)
                    PlayMode.REPEAT_ONE -> viewModel.setPlayMode(false, Player.REPEAT_MODE_ONE)
                    PlayMode.SHUFFLE -> viewModel.setPlayMode(true, Player.REPEAT_MODE_ALL)
                }
            }
            val playerBackgroundEnabled = state.settings.backgroundStyle != "off"
            val playerColorScheme = if (playerBackgroundEnabled) LocalPlayerColorScheme.current else dockColorScheme.copy(
                background = if (baseDark) Color.Black else Color.White,
            )
            MaterialTheme(colorScheme = playerColorScheme) { HapticRipple {
                val streamCellular by com.olbyine.music.data.NetworkState.cellular.collectAsState()
                val motionPresentation = motionArtwork?.let { motion ->
                    MotionPresentation(
                        cover = motion.square?.takeIf { state.settings.motionCover },
                        background = motion.tall?.takeIf { state.settings.motionBackground && playerBackgroundEnabled },
                        playing = playerState.playback.isPlaying && sheetSettledOpen,
                        tall = motion.tall?.takeIf { state.settings.motionCover },
                    )
                }
                CompositionLocalProvider(
                    LocalTrackActions provides trackActions,
                    LocalPlayerBackdrop provides playerBackdrop,
                    LocalGlassSource provides playerBackdrop,
                    LocalNeteaseComments provides openComments,
                    LocalScComments provides openScComments,
                    LocalNeteaseProfile provides openNeteaseProfile,
                    LocalNeteaseLinks provides openNeteaseLink,
                    LocalOpenArtist provides openArtist, LocalOpenArtistWith provides openArtistWith,
                    LocalGlassPopupHost provides playerPopups,
                    LocalMotionArtwork provides motionPresentation,
                    LocalQueuePanel provides { if (togetherState.room != null || playerState.queue.isNotEmpty()) queueOpen = true },
                    LocalAppLayout provides appLayout,
                    LocalNeteaseQuality provides ((if (streamCellular) state.settings.neteaseQualityMobile else state.settings.neteaseQualityWifi) to viewModel::switchNeteaseQuality),
                    LocalKuwoQuality provides ((if (streamCellular) state.settings.kuwoQualityMobile else state.settings.kuwoQualityWifi) to viewModel::switchKuwoQuality),
                    LocalStreamLikeCount provides viewModel::streamLikeCount,
                    LocalWatchMv provides { target ->
                        appScope.launch {
                            val mv = viewModel.neteaseMvOf(target)
                            if (mv > 0) pushNcm(NcmRoute.Mv(mv)) else viewModel.showMessage("这首歌没有 MV")
                        }
                    },
                ) {
                val playerPopupStyle = popupGlassStyle(state.settings.glassPopups, state.settings.glassBlur)
                // 自定义播放页是整页不透明的设计画布：停在播放页时，底下的流光背景 / 动态封面视频完全看不见，
                // 不画也不跑（滑到歌词页时立刻恢复，从停下的地方接着动）
                val customPlayerOn = state.settings.playerDesignId.isNotBlank() && track != null && !listening
                val customCovers by remember(customPlayerOn) {
                    derivedStateOf { customPlayerOn && kotlin.math.abs(pager.value) < 0.001f && !pager.dragging }
                }
                PlayerSheetHost(
                    sheet = sheet,
                    pager = pager,
                    collapsedBounds = collapsedBounds,
                    collapsedArtworkBounds = { miniArtBounds },
                    collapsedCorner = if (materialStyle) 16.dp * (1f - miniDockJoin) else MiniCorner,
                    lyricsAvailable = track != null && !appLayout.splitPlayer,
                    shared = shared,
                    onSheetReleased = { open, velocity ->
                        haptics.light(com.olbyine.music.data.HapticArea.GESTURES)
                        if (open) {
                            sheet.settle(1f, velocity)
                        } else {
                            sheet.settle(0f, velocity)
                            viewModel.collapseNowPlaying()
                        }
                    },
                    onPagerReleased = { page, velocity ->
                        if (page != kotlin.math.round(pager.target).toInt()) haptics.light(com.olbyine.music.data.HapticArea.GESTURES)
                        pager.settle(page.toFloat(), velocity)
                        setPage(page)
                    },
                    background = {
                        Box(Modifier.fillMaxSize().backdropSource(playerBackdrop).background(MaterialTheme.colorScheme.background)) {
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (customCovers) 0f else 1f }) {
                        CompositionLocalProvider(LocalMotionPaused provides customCovers) {
                            val custom = state.settings.customBackgroundPath
                            if (playerBackgroundEnabled && custom != null && state.settings.customBackgroundOnPlayer) {
                                CustomBackground(
                                    path = custom,
                                    blur = state.settings.customBackgroundBlur,
                                    dim = state.settings.customBackgroundDim.coerceAtLeast(.3f),
                                    scrim = Color.Black,
                                )
                            } else if (playerBackgroundEnabled && track != null) {
                                FlowingBackground(
                                    coverPath = playerCoverPath,
                                    seed = track.id,
                                    fallbackColors = playerState.artworkColors,
                                    modifier = Modifier.fillMaxSize(),
                                    beatReactive = state.settings.beatPulse && !listening,
                                    style = state.settings.backgroundStyle,
                                )
                                val tall = motionPresentation?.background
                                if (tall != null) {
                                    MotionVideo(
                                        tall,
                                        playing = motionPresentation.playing && !customCovers,
                                        modifier = Modifier.fillMaxSize(),
                                        blurRadius = 64.dp,
                                    )
                                    Box(
                                        Modifier.fillMaxSize().background(
                                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                                0f to Color.Black.copy(alpha = .18f),
                                                .45f to Color.Black.copy(alpha = .10f),
                                                .72f to Color.Black.copy(alpha = .45f),
                                                1f to Color.Black.copy(alpha = .80f),
                                            ),
                                        ),
                                    )
                                }
                            }
                            if (playerBackgroundEnabled && state.settings.playerFx and com.olbyine.music.data.PlayerFx.FILM_GRAIN != 0) {
                                FilmGrain(active = playerPageShown && !customCovers && !LocalReduceMotion.current, modifier = Modifier.fillMaxSize())
                            }
                        }
                        }
                        }
                    },
                    miniSurface = {
                        if (track != null) {
                            MaterialTheme(colorScheme = dockColorScheme) {
                            CompositionLocalProvider(LocalOnGlass provides true) {
                                MiniPlayerSurface(
                                    track = track,
                                    playback = playerState.playback,
                                    source = if (!ncmStack.isEmpty && overlayMiniProgress > .99f) overlaySource else dockSource,
                                    style = miniPlayerStyle(playerState.settings.liquidGlassEnabled && LocalStyleSpec.current.dock == DockKind.FLOATING_GLASS, miniDockJoin),
                                )
                            }
                            }
                        }
                    },
                    miniRow = {
                        if (track != null) {
                            MaterialTheme(colorScheme = dockColorScheme) {
                            MiniPlayerRow(
                                track = track,
                                playback = playerState.playback,
                                lyric = miniLyric.value,
                                clock = miniClock,
                                showArtwork = false,
                                interactive = false,
                                dockCollapsed = dockCollapsed,
                                dockReveal = dockReveal,
                                onToggleDock = onToggleDock,
                                dockToggleProgress = miniDockToggleProgress,
                            )
                            }
                        }
                    },
                    artwork = if (track != null) {
                        { TrackArtwork(track.copy(coverPath = playerCoverPath ?: track.coverPath), Modifier.fillMaxSize(), corner = 0.dp, decodeEdge = LARGE_COVER_EDGE) }
                    } else null,
                    playerPage = {
                        androidx.compose.runtime.CompositionLocalProvider(LocalLxFavorites provides viewModel.lxPlaylists.favoriteIdsFlow) {
                        PlayerPage(
                            state = playerState.copy(
                                currentTrack = playerState.currentTrack?.let { current ->
                                    playerCoverPath?.let { current.copy(coverPath = it) } ?: current
                                },
                                lxFavorites = lxFavLive,
                            ),
                            lyrics = playerLyrics,
                            listening = listeningInfo,
                            onTogglePlay = togglePlay,
                            onPrevious = skipPrevious,
                            onNext = skipNext,
                            onSeek = seekTo,
                            onLyrics = { setPage(1) },
                            onInfo = { setPage(-1) },
                            onCoverLongPress = { source ->
                                val path = playerCoverPath
                                val current = playerState.currentTrack
                                if (path != null && current != null) {
                                    playerCoverPreview = CoverPreviewRequest(
                                        path = path,
                                        title = current.title,
                                        artist = current.artist,
                                        origin = source.initial,
                                        originProvider = source.current,
                                        originShadow = source.shadow ?: (30.dp * shared.scale.value),
                                        originCorner = source.corner ?: (OlbyineTokens.Corner.artwork * shared.scale.value),
                                    )
                                    coverPreviewOpen = true
                                }
                            },
                            onFavorite = { state.currentTrack?.let(viewModel::toggleFavorite) },
                            onComposer = { chosen ->
                                val current = state.currentTrack
                                if (current != null) {
                                    val name = chosen?.trim().orEmpty().ifEmpty { current.artist.trim() }
                                    if (name.isNotEmpty()) {
                                        val isComposer = current.composerNames().any { it.equals(name, ignoreCase = true) }
                                        when {
                                            isComposer -> viewModel.openComposerNamed(name)
                                            current.id.startsWith("ncm:") ->
                                                appScope.launch { openArtist(viewModel.neteaseArtistIdFor(current, name), name) }
                                            else -> openArtist(null, name)
                                        }
                                    }
                                }
                            },
                            onPlayMode = onPlayMode,
                            onSpeed = viewModel::setPlaybackSpeed,
                            onSearchLyrics = { source -> viewModel.searchOnlineLyrics(state.currentTrack, source) },
                            onImportLyrics = { openLyricsPicker(state.currentTrack?.id) },
                            onMatchMetadata = { viewModel.matchMetadata(state.currentTrack) },
                            onPlayQueueIndex = viewModel::playQueueIndex,
                            onOpenLibrary = { viewModel.navigateTo(AppDestination.LIBRARY) },
                            onRevealInLibrary = { state.currentTrack?.let(viewModel::revealInLibrary) },
                            onListening = setListening,
                            onGrantAccess = grantAccess,
                            onOpenExternalApp = openExternalApp,
                            shared = shared,
                            pageActive = playerPageShown,
                            onTransition = viewModel::setTransitionMode,
                            onAddToPlaylist = { playlistPickerFor = state.currentTrack },
                            onGoToAlbum = {
                                state.currentTrack?.let { current ->
                                    if (current.id.startsWith("ncm:")) {
                                        appScope.launch {
                                            val albumId = viewModel.neteaseAlbumIdOf(current)
                                            if (albumId != null) openNeteaseLink(com.olbyine.music.data.NeteaseTarget.Album(albumId))
                                            else viewModel.showMessage("没有找到这首歌的专辑")
                                        }
                                    } else viewModel.openAlbumOf(current)
                                }
                            },
                            onShareLyric = {
                                val current = playerState.currentTrack
                                if (current != null) {
                                    val line = playerLyrics.lines.getOrNull(playerLyrics.lineIndexAt(playerState.playback.estimatedPosition() + state.settings.lyricOffsetMs))
                                        ?.text?.takeIf(String::isNotBlank)
                                    val text = buildString {
                                        if (line != null) append("「$line」\n")
                                        append("—— ${current.title} · ${current.artist}")
                                    }
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent.createChooser(
                                                android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                                    .putExtra(android.content.Intent.EXTRA_TEXT, text),
                                                "分享歌词",
                                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                            },
                            onRemoveFromLibrary = { removeConfirmFor = state.currentTrack },
                            onSleepTimer = viewModel::openSleepTimer,
                            onEqualizer = { equalizerSheet = true },
                            onShareSong = {
                                playerState.currentTrack?.let { current ->
                                    val line = playerLyrics.lines.getOrNull(playerLyrics.lineIndexAt(playerState.playback.estimatedPosition() + state.settings.lyricOffsetMs))
                                        ?.text?.takeIf(String::isNotBlank)
                                    shareFor = current to line
                                }
                            },
                        )
                        }
                    },
                    lyricsPage = if (track != null && (lyricsWarm || lyricsShown || state.lyricsVisible || appLayout.splitPlayer)) {
                        {
                            LyricsPage(
                                track = track,
                                document = playerLyrics,
                                playback = playerState.playback,
                                visible = lyricsShown || (appLayout.splitPlayer && sheetSettledOpen),
                                split = appLayout.splitPlayer,
                                lineBlur = state.settings.lyricBlur,
                                playedOpacity = state.settings.lyricPlayedOpacity,
                                wordByWord = state.settings.lyricWordByWord,
                                showTranslation = state.settings.lyricTranslation,
                                showRoman = state.settings.lyricRomanization,
                                onShowTranslation = viewModel::setLyricTranslation,
                                onShowRoman = viewModel::setLyricRomanization,
                                subScale = state.settings.lyricSubScale,
                                doubleTapSeek = state.settings.lyricDoubleTapSeek,
                            mvStyle = MvStyle.of(state.settings.lyricMvStyle),
                            onMvStyle = { viewModel.setLyricMvStyle(it?.name.orEmpty()) },
                                fontSize = state.settings.lyricFontSize,
                                lineGap = state.settings.lyricLineGap,
                                fontWeight = state.settings.lyricFontWeight,
                                fontPath = state.settings.lyricFontPath,
                                inactiveOpacity = state.settings.lyricInactiveOpacity,
                                offsetMs = state.settings.lyricOffsetMs,
                                alignPosition = state.settings.lyricAlignPosition,
                                onBack = { setPage(0) },
                                onSeek = { position ->
                                    haptics.click(com.olbyine.music.data.HapticArea.LYRICS)
                                    seekTo(position)
                                },
                                onImportLyrics = { openLyricsPicker(track.id) },
                                onSearchLyrics = { source -> viewModel.searchOnlineLyrics(track, source) },
                                lyricsSourceVisible = state.onlineLyrics.visible,
                                onlineSearching = state.onlineLyrics.searching && state.onlineLyrics.trackId == track.id,
                                queue = playerState.queue,
                                onTogglePlay = togglePlay,
                                onPrevious = skipPrevious,
                                onNext = skipNext,
                                onPlayMode = onPlayMode,
                                glassButtons = state.settings.playerGlassButtons && state.settings.uiStyle != com.olbyine.music.data.UiStyle.MATERIAL,
                                onFavorite = { viewModel.toggleFavorite(track) },
                                onPlayQueueIndex = viewModel::playQueueIndex,
                                artworkColors = playerState.artworkColors,
                                externalStatus = if (listening) {
                                    when {
                                        externalLyrics.searching -> "正在匹配歌词…"
                                        else -> externalLyrics.message ?: "暂无歌词"
                                    }
                                } else null,
                            )
                        }
                    } else null,
                    infoPage = if (track != null && (infoShown || infoVisible) && track.id.startsWith("sc:")) {
                        {
                            val scId = track.id.removePrefix("sc:").toLongOrNull() ?: 0L
                            ScTrackInfoPage(
                                client = viewModel.soundCloud,
                                trackId = scId,
                                progress = { (-pager.value).coerceIn(0f, 1f) },
                                onOpenUser = { user ->
                                    scOpenRequest = user
                                    streamingProvider = "soundcloud"
                                    ncmStack.clear()
                                    viewModel.collapseNowPlaying()
                                    viewModel.navigateTo(AppDestination.ONLINE)
                                },
                                onComments = { scCommentsFor = scId to track.title },
                            )
                        }
                    } else if (track != null && (infoShown || infoVisible)) {
                        {
                            ArtistAlbumPage(
                                track = track,
                                revision = metadataRevision,
                                progress = { (-pager.value).coerceIn(0f, 1f) },
                                loadArtist = viewModel::artistInfo,
                                loadAlbum = viewModel::albumInfo,
                                onSaveArtist = viewModel::saveArtistInfo,
                                onSaveAlbum = viewModel::saveAlbumInfo,
                                onMatch = { viewModel.matchMetadata(track) },
                                artistRoster = remember(track.id, state.tracks) {
                                    val names = runCatching { track.artist.split(" / ", "/", "、", ";", "&").map { it.trim() } }.getOrDefault(emptyList())
                                    val composerNames = listOfNotNull(track.composer, track.composerCredit)
                                        .flatMap { it.split(" / ", "/", "、", ";", "&", ",").map(String::trim) }
                                    (names + composerNames).filter(String::isNotBlank).distinct()
                                },
                                onArtistHome = { name ->
                                    val target = name.trim().ifBlank { track.artist }
                                    if (track.id.startsWith("ncm:")) {
                                        appScope.launch { openArtist(viewModel.neteaseArtistIdFor(track, target), target) }
                                    } else openArtist(null, target)
                                },
                                localComposerCount = remember(state.tracks, track.composer) {
                                    track.composer?.trim()?.takeIf { it.isNotEmpty() }?.let { composer ->
                                        state.tracks.count { other -> other.composerNames().any { it.equals(composer, ignoreCase = true) } }
                                    } ?: 0
                                },
                                localAlbumCount = remember(state.tracks, track.album, track.albumOwner) {
                                    state.tracks.count { other ->
                                        other.album.equals(track.album, ignoreCase = true) && other.albumOwner.equals(track.albumOwner, ignoreCase = true)
                                    }
                                },
                                onLocalComposer = { viewModel.openComposerOf(track) },
                                onLocalAlbum = { viewModel.openAlbumOf(track) },
                                onOpenAlbum = {
                                    if (track.id.startsWith("ncm:")) {
                                        appScope.launch {
                                            val albumId = viewModel.neteaseAlbumIdOf(track)
                                            if (albumId != null) openNeteaseLink(com.olbyine.music.data.NeteaseTarget.Album(albumId))
                                            else viewModel.showMessage("没有找到这首歌的专辑")
                                        }
                                    } else {
                                        viewModel.openAlbumOf(track)
                                    }
                                },
                                onAppear = { name ->
                                    viewModel.autoDetails(track)
                                    viewModel.ensureArtistInfo(name)
                                },
                                wiki = {
                                    SongWikiSection(
                                        client = viewModel.neteaseClient,
                                        track = track,
                                        resolveId = viewModel::neteaseSongIdOf,
                                        onContribute = { id ->
                                            if (viewModel.neteaseClient.signedIn) {
                                                pushNcm(NcmRoute.Web(viewModel.neteaseClient.wikiEditorUrl(id)))
                                            } else {
                                                viewModel.showMessage("参与百科共建需要先登录网易云音乐")
                                            }
                                        },
                                        onHistory = { id -> wikiHistoryOpen = id ?: 0L },
                                    )
                                },
                            )
                        }
                    } else if (track != null) {
                        {}
                    } else null,
                    gesturesEnabled = { playerPopups.shown == null && !queueOpen },
                    split = appLayout.splitPlayer,
                    overlay = { source ->
                        GlassPopupLayer(playerPopups, source, playerPopupStyle)
                        QueuePanel(
                            visible = queueOpen && playerOpen,
                            source = source,
                            queue = playerState.queue,
                            playback = playerState.playback,
                            onDismiss = { queueOpen = false },
                            onPlay = viewModel::playQueueIndex,
                            onRemove = viewModel::removeQueueIndex,
                            artworkColors = playerState.artworkColors,
                            onShuffle = viewModel::toggleShuffle,
                            onRepeat = viewModel::cycleRepeatMode,
                            onMove = viewModel::moveQueueInPlayOrder,
                            actions = QueueItemActions(
                                playNext = { viewModel.playNext(listOf(it)) },
                                addToPlaylist = { playlistPickerFor = it },
                                share = { shareFor = it to null },
                                comments = { target ->
                                    when {
                                        target.id.startsWith("ncm:") -> target.id.removePrefix("ncm:").toLongOrNull()?.let { openComments(it, target.title) }
                                        target.id.startsWith("sc:") -> target.id.removePrefix("sc:").toLongOrNull()?.let { openScComments(it, target.title) }
                                    }
                                },
                                artist = { target ->
                                    queueOpen = false
                                    if (target.id.startsWith("ncm:")) {
                                        appScope.launch {
                                            val song = target.id.removePrefix("ncm:").toLongOrNull()?.let { runCatching { viewModel.neteaseClient.song(it) }.getOrNull() }
                                            openArtist(song?.artistIds?.firstOrNull(), target.artist.split(" / ", "/", "、").first())
                                        }
                                    } else openArtist(null, target.artist.split(" / ", "/", "、").first())
                                },
                                album = { target ->
                                    queueOpen = false
                                    if (target.id.startsWith("ncm:")) {
                                        appScope.launch {
                                            val albumId = viewModel.neteaseAlbumIdOf(target)
                                            if (albumId != null) openNeteaseLink(com.olbyine.music.data.NeteaseTarget.Album(albumId))
                                            else viewModel.showMessage("没有找到这首歌的专辑")
                                        }
                                    } else {
                                        viewModel.collapseNowPlaying()
                                        viewModel.openAlbumOf(target)
                                    }
                                },
                                mv = { target ->
                                    queueOpen = false
                                    appScope.launch {
                                        val mv = viewModel.neteaseMvOf(target)
                                        if (mv > 0) pushNcm(NcmRoute.Mv(mv)) else viewModel.showMessage("这首歌没有 MV")
                                    }
                                },
                            ),
                        )
                    },
                )
                }
            } }
        }
        scCommentsFor?.let { (id, title) ->
            ScCommentsSheet(viewModel.soundCloud, id, title, onDismiss = { scCommentsFor = null }, positionMs = {
                if (playerState.currentTrack?.id == "sc:$id") playerState.playback.estimatedPosition() else 0L
            })
        }
        commentsFor?.let { (id, title) ->
            CompositionLocalProvider(
                LocalNeteaseProfile provides openNeteaseProfile,
                LocalGlassPopupHost provides basePopups,
            ) {
                NeteaseCommentsSheet(viewModel.neteaseClient, viewModel.neteaseClient.songThread(id), title, onDismiss = { commentsFor = null })
            }
        }
        shareFor?.let { (shareTrack, line) ->
            ShareSongSheet(
                track = shareTrack,
                lyricLine = line,
                client = viewModel.neteaseClient,
                resolveId = viewModel::neteaseSongIdOf,
                onMessage = viewModel::showMessage,
                onDismiss = { shareFor = null },
                soundCloud = viewModel.soundCloud,
            )
        }
        if (equalizerSheet) {
            EqualizerSheet(state, viewModel) { equalizerSheet = false }
        }
        if (folderSheet) {
            FolderScanSheet(
                folders = scanFolders,
                importing = state.importing,
                loadSubfolders = viewModel::subfolders,
                onAddFolder = { folderPicker.launch(null) },
                onRemoveFolder = viewModel::removeScanFolder,
                onScan = { targets ->
                    folderSheet = false
                    viewModel.importFolders(targets)
                },
                onDismiss = { folderSheet = false },
            )
        }
        wikiHistoryOpen?.let { songId ->
            WikiHistorySheet(viewModel.neteaseClient, songId.takeIf { it > 0 }, onDismiss = { wikiHistoryOpen = null })
        }
        val sleepTimer by viewModel.sleepTimer.collectAsState()
        if (sleepTimer.open) {
            SleepTimerSheet(
                state = sleepTimer,
                onPickMinutes = { minutes -> viewModel.setSleepTimer(minutes) },
                onPickSeconds = { seconds -> viewModel.setSleepTimer(seconds) },
                onEndOfTrack = viewModel::setSleepTimerEndOfTrack,
                onClear = viewModel::clearSleepTimer,
                onDismiss = viewModel::closeSleepTimer,
            )
        }
        CoverPreviewOverlay(
            request = playerCoverPreview.takeIf { coverPreviewOpen },
            onDismiss = { coverPreviewOpen = false; playerCoverPreview = null },
            onMessage = viewModel::showMessage,
            saveToGallery = { ctx, bmp, name -> ShareCard.save(ctx, bmp, name) },
        )
        VolumeHud(usbDriver, Modifier.align(Alignment.TopCenter))

        val snackbarBottom by animateDpAsState(
            if (playerOpen) 20.dp else with(density) { dockHeightPx.toDp() } + 4.dp,
            tween(OlbyineTokens.Motion.routeMs, easing = OlbyineTokens.Motion.easeOut),
            label = "snackbar-offset",
        )
        SnackbarHost(
            snackbarHostState,
            Modifier.align(Alignment.BottomCenter).then(
                if (playerOpen) Modifier.navigationBarsPadding() else Modifier,
            ).offset { IntOffset(0, -snackbarBottom.roundToPx()) },
        ) { data ->
            if (LocalStyleSpec.current.style != com.olbyine.music.data.UiStyle.MATERIAL) StyledToast(data) else Snackbar(
                snackbarData = data,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                actionColor = MaterialTheme.colorScheme.inversePrimary,
                dismissActionContentColor = MaterialTheme.colorScheme.inverseOnSurface,
            )
        }
    }
    LaunchedEffect(playlistPickerFor?.id) {
        if (com.olbyine.music.data.LxTrackRouting.favoriteId(playlistPickerFor?.id, playlistPickerFor?.uri) != null) viewModel.loadLxPlaylists()
    }
    val ncmPickId = playlistPickerFor?.id?.takeIf {
        it.startsWith("ncm:") && !com.olbyine.music.data.LxTrackRouting.isImportedNetease(it, playlistPickerFor?.uri)
    }?.removePrefix("ncm:")?.toLongOrNull()
    val scPickId = playlistPickerFor?.id?.takeIf { it.startsWith("sc:") }?.removePrefix("sc:")?.toLongOrNull()
    val pickContext = LocalContext.current
    if (scPickId != null) {
        val scTrack = playlistPickerFor
        ScPlaylistPicker(
            client = viewModel.soundCloud,
            trackId = scPickId,
            libraryPlaylists = state.playlists,
            libraryTracks = state.tracks + state.streamedTracks,
            onDone = { message ->
                playlistPickerFor = null
                android.widget.Toast.makeText(pickContext, message, android.widget.Toast.LENGTH_SHORT).show()
            },
            onPickLibrary = { id ->
                playlistPickerFor = null
                if (scTrack != null) viewModel.addStreamedTrackToLibraryPlaylist(id, scTrack)
            },
            onCreateLibrary = { name ->
                playlistPickerFor = null
                if (scTrack != null) viewModel.createLibraryPlaylistWithStreamedTrack(name, scTrack)
            },
            onDismiss = { playlistPickerFor = null },
        )
    } else if (ncmPickId != null) {
        val ncmTrack = playlistPickerFor
        NeteasePlaylistPicker(
            client = viewModel.neteaseClient,
            libraryPlaylists = state.playlists,
            libraryTracks = state.tracks + state.streamedTracks,
            onPick = { playlist -> playlistPickerFor = null; viewModel.addNeteaseSongToPlaylist(playlist, ncmPickId) },
            onPickLibrary = { id ->
                playlistPickerFor = null
                if (ncmTrack != null) viewModel.addStreamedTrackToLibraryPlaylist(id, ncmTrack)
            },
            onCreateLibrary = { name ->
                playlistPickerFor = null
                if (ncmTrack != null) viewModel.createLibraryPlaylistWithStreamedTrack(name, ncmTrack)
            },
            onDismiss = { playlistPickerFor = null },
        )
    } else if (com.olbyine.music.data.LxTrackRouting.favoriteId(playlistPickerFor?.id, playlistPickerFor?.uri) != null) {
        val kwTrack = playlistPickerFor!!
        LxPlaylistPicker(
            playlists = kuwoState.mine,
            trackTitle = kwTrack.title,
            libraryPlaylists = state.playlists,
            libraryTracks = state.tracks + state.streamedTracks,
            onAdd = { id ->
                playlistPickerFor = null
                viewModel.addTrackToLxPlaylist(id, kwTrack)
            },
            onCreate = { name ->
                playlistPickerFor = null
                viewModel.createLxPlaylistWithTrack(name, kwTrack)
            },
            onPickLibrary = { id ->
                playlistPickerFor = null
                viewModel.addStreamedTrackToLibraryPlaylist(id, kwTrack)
            },
            onCreateLibrary = { name ->
                playlistPickerFor = null
                viewModel.createLibraryPlaylistWithStreamedTrack(name, kwTrack)
            },
            onDismiss = { playlistPickerFor = null },
        )
    } else playlistPickerFor?.let { target ->
        OlbyineDialog(
            onDismissRequest = { playlistPickerFor = null },
            title = "加入歌单",
            confirmButton = { GlassTextButton(onClick = { playlistPickerFor = null }) { Text("完成") } },
        ) {
            if (state.playlists.isEmpty()) {
                Text("还没有歌单，先在音乐库右上角的 + 里新建一个。")
            } else {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    state.playlists.forEach { playlist ->
                        val included = target.id in playlist.trackIds
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                if (included) {
                                    viewModel.removeFromPlaylist(playlist.id, target.id)
                                } else if (target.isOnline || target.id.startsWith("dav:")) {
                                    viewModel.addStreamedTrackToLibraryPlaylist(playlist.id, target)
                                } else {
                                    viewModel.addToPlaylist(playlist.id, target.id)
                                }
                            }.padding(horizontal = 6.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            SwapContent(included, contentAlignment = Alignment.Center) { on ->
                                Icon(
                                    if (on) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                    null,
                                    tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    downloadTarget?.let { song ->
        NeteaseDownloadDialog(
            song = song,
            defaultLevel = state.settings.neteaseDownloadQuality,
            saveLyrics = state.settings.neteaseDownloadLyrics,
            onDismiss = { downloadTarget = null },
            onPick = { level ->
                downloadTarget = null
                viewModel.setNeteaseDownloadQuality(level)
                viewModel.downloadNeteaseSong(song, level)
            },
        )
    }
    val duplicateDownloads by viewModel.duplicateDownloads.collectAsState()
    duplicateDownloads.firstOrNull()?.let { prompt ->
        androidx.compose.runtime.key(prompt) {
            DuplicateDownloadDialog(prompt) { again -> viewModel.resolveDuplicateDownload(prompt, again) }
        }
    }
    appUpdate?.let { update ->
        OlbyineDialog(
            onDismissRequest = viewModel::dismissAppUpdate,
            title = "发现新版本 ${update.version}",
            confirmButton = {
                GlassTextButton(onClick = {
                    val target = update.apkUrl ?: update.pageUrl
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target))
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    viewModel.dismissAppUpdate()
                }) { Text("前往下载") }
            },
            dismissButton = { GlassTextButton(onClick = viewModel::dismissAppUpdate) { Text("稍后") } },
        ) {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    update.notes.ifBlank { "这个版本没有附更新说明，点「前往下载」查看详情。" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    removeConfirmFor?.let { target ->
        OlbyineDialog(
            onDismissRequest = { removeConfirmFor = null },
            title = "移除这首歌？",
            confirmButton = {
                GlassTextButton(destructive = true, onClick = {
                    removeConfirmFor = null
                    viewModel.collapseNowPlaying()
                    viewModel.deleteTrack(target)
                }) { Text("移除") }
            },
            dismissButton = { GlassTextButton(onClick = { removeConfirmFor = null }) { Text("取消") } },
        ) { Text("将从音乐库移除「${target.title}」，原音频文件不会被删除。") }
    }
    neteaseState.login?.let { login ->
        NeteaseLoginSheet(
            state = login,
            onRefreshQr = viewModel::refreshNeteaseQr,
            onCookie = viewModel::signInNeteaseWithCookie,
            onDismiss = viewModel::closeNeteaseLogin,
        )
    }
    val streamedPicker by viewModel.streamedPicker.collectAsState()
    StreamedPlaylistDialog(
        state = streamedPicker,
        onSource = viewModel::selectStreamedSource,
        onPick = viewModel::importStreamedPlaylist,
        onDismiss = viewModel::dismissStreamedPlaylistPicker,
    )
    if (playlistImport.visible) {
        PlaylistImportSheet(
            state = playlistImport,
            onSource = viewModel::selectPlaylistSource,
            onFetch = viewModel::fetchNeteasePlaylist,
            onSpotifyLogin = { id ->
                viewModel.spotifyLoginUrl(id)?.let { url ->
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url)) }
                }
            },
            onSpotifyLogout = viewModel::logoutSpotify,
            onConfirm = viewModel::confirmPlaylistImport,
            onDismiss = viewModel::dismissPlaylistImport,
        )
    }
    if (metadataMatch.visible) {
        MetadataMatchSheet(
            state = metadataMatch,
            onSearch = { title, artist ->
                viewModel.matchMetadata(state.tracks.firstOrNull { it.id == metadataMatch.trackId }, title, artist)
            },
            onApply = viewModel::applyMetadata,
            onDismiss = viewModel::dismissMetadataMatch,
        )
    }
    if (state.onlineLyrics.visible) {
        OnlineLyricsSheet(
            state = state.onlineLyrics,
            trackTitle = state.tracks.firstOrNull { it.id == state.onlineLyrics.trackId }?.title,
            onSelect = viewModel::applyOnlineLyrics,
            onSourceChange = viewModel::selectOnlineLyricsSource,
            onQueryChange = viewModel::updateOnlineLyricsQuery,
            onRetry = viewModel::retryOnlineLyrics,
            onDismiss = viewModel::dismissOnlineLyricsCandidates,
        )
    }
}

internal data class MiniLyric(val index: Int, val line: com.olbyine.music.data.LyricLine)

@Composable
private fun rememberMiniLyric(
    document: LyricsDocument,
    trackId: String?,
    clock: androidx.compose.runtime.State<Long>,
): androidx.compose.runtime.State<MiniLyric?> = remember(document, trackId) {
    derivedStateOf {
        if (trackId == null || document.trackId != trackId || !document.isSynchronized) return@derivedStateOf null
        val index = document.lineIndexAt(clock.value)
        val line = document.lines.getOrNull(index) ?: return@derivedStateOf null
        if (line.text.isBlank()) null else MiniLyric(index, line)
    }
}

@Composable
private fun dockGlass(liquid: Boolean, cornerRadius: Dp): GlassStyle {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    return if (liquid) {
        GlassStyle(
            cornerRadius = cornerRadius,
            blur = 5.dp,
            tint = if (dark) Color.Black.copy(alpha = .24f) else Color.White.copy(alpha = .34f),
            saturation = 1.5f,
            lens = true,
            refractionHeight = 24.dp,
            refractionAmount = 24.dp,
            dispersion = true,
            highlight = Color.White.copy(alpha = if (dark) .55f else .8f),
            shadow = 14.dp,
            fallback = colors.surfaceContainerHigh,
        )
    } else {
        GlassStyle(
            cornerRadius = cornerRadius,
            blur = 26.dp,
            tint = colors.surfaceContainerHigh.copy(alpha = if (dark) .70f else .66f),
            saturation = 1.7f,
            highlight = Color.White.copy(alpha = if (dark) .14f else .45f),
            shadow = 14.dp,
            fallback = colors.surfaceContainerHigh,
        )
    }
}

private suspend fun resolvePlayerCover(
    track: com.olbyine.music.data.Track?,
    kuwoCover: (suspend (Long, String, String) -> String?)? = null,
): String? {
    if (track == null) return null
    track.coverPath?.takeIf { java.io.File(it).let { f -> f.exists() && f.length() > 0 } }?.let { return it }
    remoteArtworkPath(track.artworkUrl)?.takeIf { java.io.File(it).exists() }?.let { return it }
    if (kuwoCover != null && track.id.startsWith("kw:")) {
        val songId = track.id.removePrefix("kw:").toLongOrNull()
        if (songId != null && songId > 0L) {
            val fetched = runCatching { kuwoCover(songId, track.title, track.artist) }.getOrNull()
            remoteArtworkPath(fetched)?.takeIf { java.io.File(it).exists() }?.let { return it }
        }
    }
    return embeddedCoverFile(track.uri)
}

private fun embeddedCoverFile(uriText: String): String? {
    val app = com.olbyine.music.OlbyineApplication.instance ?: return null
    val cacheDir = java.io.File(app.cacheDir, "player-cover").apply { mkdirs() }
    val file = java.io.File(cacheDir, "embed-${Math.abs(uriText.hashCode())}-${uriText.length}.jpg")
    if (file.exists() && file.length() > 0) return file.absolutePath
    val retriever = android.media.MediaMetadataRetriever()
    val bytes = runCatching {
        val target = android.net.Uri.parse(uriText.substringBefore("#cue="))
        retriever.setDataSource(app, target)
        retriever.embeddedPicture
    }.getOrNull()
    runCatching { retriever.release() }
    if (bytes == null || bytes.isEmpty()) return null
    if (android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return null
    return runCatching { file.writeBytes(bytes); file.absolutePath }.getOrNull()
}

@Composable
private fun miniPlayerStyle(liquid: Boolean, dockJoin: Float = 0f): GlassStyle {
    val spec = LocalStyleSpec.current
    val colors = MaterialTheme.colorScheme
    return when (spec.style) {
        com.olbyine.music.data.UiStyle.IOS -> dockGlass(liquid, MiniCorner)
        com.olbyine.music.data.UiStyle.MATERIAL -> GlassStyle(
            cornerRadius = 16.dp * (1f - dockJoin),
            blur = 0.dp,
            tint = androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh, colors.surfaceContainer, dockJoin),
            saturation = 1f,
            shadow = 3.dp * (1f - dockJoin),
            fallback = androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh, colors.surfaceContainer, dockJoin),
        )
        com.olbyine.music.data.UiStyle.HYPEROS -> dockGlass(false, 28.dp)
        com.olbyine.music.data.UiStyle.COLOROS -> dockGlass(false, 18.dp)
    }
}

@Composable
private fun BottomDock(
    state: MainUiState,
    selected: AppDestination,
    source: BackdropSource,
    lyric: androidx.compose.runtime.State<MiniLyric?>,
    lyricClock: androidx.compose.runtime.State<Long>,
    modifier: Modifier,
    onMiniBounds: (Rect) -> Unit,
    onOpenPlayer: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragStop: (Float) -> Unit,
    onDragCancel: () -> Unit,
    onSelect: (AppDestination) -> Unit,
    tablet: Boolean = false,
    startInset: androidx.compose.ui.unit.Dp = 0.dp,
    miniSuppressed: Boolean = false,
    instantMini: Boolean = false,
    onMiniArtBounds: (Rect) -> Unit = {},
    dockReveal: Float = 1f,
    joinedDockHeightPx: Int? = null,
) {
    val liquid = state.settings.liquidGlassEnabled
    val spec = LocalStyleSpec.current
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val bottomPadding = if (navBottom > 0) with(density) { navBottom.toDp() } + 6.dp else 10.dp
    val showMini = state.currentTrack != null && !miniSuppressed
    val joined = spec.style == com.olbyine.music.data.UiStyle.MATERIAL && !tablet
    Column(
        modifier.fillMaxWidth().padding(start = startInset)
            .then(if (joined) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier),
        verticalArrangement = Arrangement.spacedBy(if (joined) 0.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.currentTrack != null) {
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .then(if (tablet) Modifier.widthIn(max = 600.dp) else Modifier.fillMaxWidth())
                        .then(if (tablet) Modifier.fillMaxWidth() else Modifier)
                        .padding(start = if (joined) 0.dp else 12.dp, end = if (joined) 0.dp else 12.dp, top = if (joined) 0.dp else 6.dp)
                        .height(MiniHeight)
                        .onGloballyPositioned { onMiniBounds(it.boundsInRoot()) },
                ) {}
            }
        }
        if (tablet) {
            Spacer(Modifier.navigationBarsPadding().height(6.dp))
        } else Box(
            Modifier.fillMaxWidth()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0))
                    val visibleHeight = joinedDockHeightPx ?: dockVisibleHeight(placeable.height, bottomPadding.roundToPx(), dockReveal)
                    layout(placeable.width, visibleHeight) { placeable.placeRelative(0, 0) }
                }
                .clipToBounds()
                .then(if (dockReveal <= .001f) Modifier.clearAndSetSemantics {} else Modifier)
                .graphicsLayer { alpha = dockReveal },
            contentAlignment = Alignment.TopCenter,
        ) { when (spec.dock) {
            DockKind.FLOATING_GLASS -> Box(
                Modifier.fillMaxWidth().padding(bottom = bottomPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                LiquidTabBar(
                    tabs = DockTabs,
                    selected = selected,
                    source = source,
                    liquid = liquid,
                    hapticsEnabled = state.settings.hapticsEnabled,
                    onSelect = onSelect,
                )
            }
            DockKind.FLOATING_BAR -> FloatingTabBar(
                tabs = DockTabs,
                selected = selected,
                source = source,
                onSelect = onSelect,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = bottomPadding),
            )
            DockKind.FLAT_BAR -> FlatTabBar(DockTabs, selected, source, onSelect)
            DockKind.NAVIGATION_BAR -> MaterialNavigationBar(DockTabs, selected, onSelect)
        } }
    }
}

@Composable
private fun FlatTabBar(tabs: List<DockTab>, selected: AppDestination, source: BackdropSource, onSelect: (AppDestination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val style = remember(colors) {
        GlassStyle(
            cornerRadius = 0.dp,
            blur = 24.dp,
            tint = colors.surfaceContainer.copy(alpha = .82f),
            saturation = 1.6f,
            fallback = colors.surfaceContainer,
        )
    }
    Box(Modifier.fillMaxWidth().glass(source, style).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val isSelected = tab.destination == selected
                val tint by animateColorAsState(if (isSelected) colors.primary else colors.onSurfaceVariant, label = "flat-tab")
                val tabPress = remember { MutableInteractionSource() }
                val pressed = rememberPressProgress(tabPress)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = tabPress,
                            indication = null,
                            role = Role.Tab,
                        ) {
                            haptics.tab(com.olbyine.music.data.HapticArea.GESTURES)
                            onSelect(tab.destination)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.graphicsLayer { val s = 1f - .1f * pressed.value; scaleX = s; scaleY = s }) {
                        IconSwap(if (isSelected) tab.selectedIcon else tab.icon, tab.label, 24.dp, tint)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(tab.label, fontSize = 11.sp, color = tint, fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun FloatingTabBar(
    tabs: List<DockTab>,
    selected: AppDestination,
    source: BackdropSource,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    Box(modifier.fillMaxWidth().height(64.dp).glass(source, dockGlass(false, 32.dp))) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val isSelected = tab.destination == selected
                val tint by animateColorAsState(if (isSelected) colors.primary else colors.onSurfaceVariant, label = "hyper-tab")
                val lift by animateFloatAsState(if (isSelected) 1f else 0f, spring(dampingRatio = .92f, stiffness = 600f), label = "hyper-lift")
                val tabPress = remember { MutableInteractionSource() }
                val pressed = rememberPressProgress(tabPress)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = tabPress,
                            indication = null,
                            role = Role.Tab,
                        ) {
                            haptics.tab(com.olbyine.music.data.HapticArea.GESTURES)
                            onSelect(tab.destination)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.graphicsLayer { val s = 1f + .08f * lift - .08f * pressed.value; scaleX = s; scaleY = s }) {
                        IconSwap(if (isSelected) tab.selectedIcon else tab.icon, tab.label, 24.dp, tint)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(tab.label, fontSize = 10.5.sp, color = tint, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun MaterialNavigationBar(tabs: List<DockTab>, selected: AppDestination, onSelect: (AppDestination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    Box(Modifier.fillMaxWidth().background(colors.surfaceContainer).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(MaterialNavigationHeight), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val isSelected = tab.destination == selected
                val indicator by animateFloatAsState(if (isSelected) 1f else 0f, spring(dampingRatio = 1f, stiffness = 500f), label = "m3-indicator")
                val tabPress = remember { MutableInteractionSource() }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = tabPress,
                            indication = null,
                            role = Role.Tab,
                        ) {
                            haptics.tab(com.olbyine.music.data.HapticArea.GESTURES)
                            onSelect(tab.destination)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(width = 64.dp, height = 32.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = .5f + .5f * indicator
                                    alpha = indicator
                                }
                                .clip(CircleShape)
                                .background(colors.secondaryContainer),
                        )
                        IconSwap(
                            if (isSelected) tab.selectedIcon else tab.icon,
                            tab.label,
                            24.dp,
                            if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

internal fun tabSwitch(direction: Int, material: Boolean, reduce: Boolean): androidx.compose.animation.ContentTransform {
    if (reduce) return fadeIn(tween(120)).togetherWith(fadeOut(tween(80)))
    if (material) {
        return (fadeIn(tween(210, delayMillis = 90, easing = OlbyineTokens.Motion.easeOut)) +
            scaleIn(tween(210, delayMillis = 90, easing = OlbyineTokens.Motion.easeOut), initialScale = .92f))
            .togetherWith(fadeOut(tween(90, easing = androidx.compose.animation.core.LinearEasing)))
    }
    val glide = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 1f, stiffness = 520f)
    return (fadeIn(tween(200, delayMillis = 30, easing = OlbyineTokens.Motion.easeOut)) +
        slideInHorizontally(glide) { width -> direction * width / 9 })
        .togetherWith(
            fadeOut(tween(120, easing = OlbyineTokens.Motion.easeOut)) +
                slideOutHorizontally(glide) { width -> -direction * width / 14 },
        )
}

private val CollapseEaseIn = androidx.compose.animation.core.CubicBezierEasing(0.32f, 0f, 0.18f, 1f)
private val CollapseEaseOut = androidx.compose.animation.core.CubicBezierEasing(0.36f, 0f, 0.16f, 1f)

internal val MiniCorner = 22.dp
internal val MiniHeight = 58.dp
internal val MiniArtSize = 42.dp
internal val MiniArtInset = 8.dp
private val MaterialNavigationHeight = 80.dp
private val TabWidth = 92.dp
private val TabBarHeight = 62.dp
private val TabBarPadding = 5.dp

private data class DockTab(
    val destination: AppDestination,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val DockTabs = listOf(
    DockTab(AppDestination.LIBRARY, "音乐库", Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic),
    DockTab(AppDestination.ONLINE, "流媒体", Icons.Outlined.Cloud, Icons.Rounded.Cloud),
    DockTab(AppDestination.SETTINGS, "设置", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
private fun LiquidTabBar(
    tabs: List<DockTab>,
    selected: AppDestination,
    source: BackdropSource,
    liquid: Boolean,
    hapticsEnabled: Boolean,
    onSelect: (AppDestination) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val tabWidthPx = with(density) { TabWidth.toPx() }
    val paddingPx = with(density) { TabBarPadding.toPx() }
    val maxX = tabWidthPx * (tabs.size - 1)
    val selectedIndex = tabs.indexOfFirst { it.destination == selected }.coerceAtLeast(0)
    val indicatorX = remember { androidx.compose.animation.core.Animatable(selectedIndex * tabWidthPx) }
    val press = remember { androidx.compose.animation.core.Animatable(0f) }
    var velocity by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val currentTabs by androidx.compose.runtime.rememberUpdatedState(tabs)
    val currentSelect by androidx.compose.runtime.rememberUpdatedState(onSelect)
    LaunchedEffect(selectedIndex, tabWidthPx) {
        if (!dragging) indicatorX.animateTo(selectedIndex * tabWidthPx, spring(dampingRatio = .72f, stiffness = 380f))
    }
    val accentSource = rememberBackdropSource()
    val barStyle = dockGlass(liquid, TabBarHeight / 2)
    val primary = MaterialTheme.colorScheme.primary
    val indicatorStyle = barStyle.copy(
        cornerRadius = (TabBarHeight - TabBarPadding * 2) / 2,
        lens = liquid,
        refractionHeight = 12.dp,
        refractionAmount = 16.dp,
        dispersion = liquid,
        highlight = if (liquid) Color.White.copy(alpha = .85f) else Color.Transparent,
        shadow = 0.dp,
    )
    val indicatorDynamics = remember { GlassDynamics(lensProgress = { press.value }) }

    Box(
        Modifier
            .width(TabWidth * tabs.size + TabBarPadding * 2)
            .height(TabBarHeight)
            .glass(source, barStyle)
            .pointerInput(tabs.size, tabWidthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = indicatorX.value
                    val fingerX = down.position.x - paddingPx - tabWidthPx / 2f
                    val onIndicator = kotlin.math.abs(fingerX - start) < tabWidthPx / 2f
                    val origin = if (onIndicator) start else fingerX.coerceIn(0f, maxX)
                    dragging = true
                    scope.launch { press.animateTo(1f, spring(dampingRatio = .85f, stiffness = 600f)) }
                    if (!onIndicator) scope.launch { indicatorX.animateTo(origin, spring(dampingRatio = .8f, stiffness = 600f)) }
                    val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    var moved = false
                    var lastIndex = kotlin.math.round(origin / tabWidthPx).toInt()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val dx = change.position.x - down.position.x
                        if (!moved && kotlin.math.abs(dx) > viewConfiguration.touchSlop) moved = true
                        if (moved) {
                            val x = rubberbandClamp(origin + dx, 0f, maxX, dimension = tabWidthPx * .4f)
                            scope.launch { indicatorX.snapTo(x) }
                            velocity = tracker.calculateVelocity().x
                            val index = kotlin.math.round(x / tabWidthPx).toInt().coerceIn(0, currentTabs.lastIndex)
                            if (index != lastIndex) {
                                haptics.tick(com.olbyine.music.data.HapticArea.GESTURES)
                                lastIndex = index
                            }
                            change.consume()
                        }
                    }
                    val flingVelocity = tracker.calculateVelocity().x
                    val finalIndex = if (moved) {
                        kotlin.math.round((indicatorX.value + projectFling(flingVelocity, .99f)) / tabWidthPx).toInt()
                    } else {
                        ((down.position.x - paddingPx) / tabWidthPx).toInt()
                    }.coerceIn(0, currentTabs.lastIndex)
                    dragging = false
                    velocity = 0f
                    scope.launch {
                        indicatorX.animateTo(
                            finalIndex * tabWidthPx,
                            spring(dampingRatio = .86f, stiffness = 420f),
                            initialVelocity = if (moved) flingVelocity else 0f,
                        )
                    }
                    scope.launch { press.animateTo(0f, spring(dampingRatio = .82f, stiffness = 300f)) }
                    if (!moved || finalIndex != lastIndex) haptics.tab(com.olbyine.music.data.HapticArea.GESTURES)
                    currentSelect(currentTabs[finalIndex].destination)
                }
            }
            .padding(TabBarPadding),
    ) {
        TabRowContent(tabs, accent = true, modifier = Modifier.matchParentSize().hiddenBackdropSource(accentSource))
        TabRowContent(tabs, accent = false, modifier = Modifier.matchParentSize())
        Box(
            Modifier
                .width(TabWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = indicatorX.value
                    val p = press.value
                    val stretch = (kotlin.math.abs(velocity) / 7000f).coerceAtMost(.16f) * p
                    scaleX = 1f + .08f * p + stretch
                    scaleY = 1f + .08f * p - stretch * .5f
                }
                .glass(source, indicatorStyle, dynamics = indicatorDynamics, sharpSources = listOf(accentSource))
                .drawBehind { drawRect(primary.copy(alpha = .13f * (1f - press.value * .6f))) },
        )
    }
}

@Composable
private fun TabRowContent(tabs: List<DockTab>, accent: Boolean, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        tabs.forEach { tab ->
            Column(
                Modifier.width(TabWidth).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val tabInk = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                val dockIcon = if (accent) tab.selectedIcon else tab.icon
                val isSettingsTab = tab.destination == AppDestination.SETTINGS
                StyledCenteredIcon(
                    dockIcon,
                    contentDescription = if (accent) null else tab.label,
                    modifier = Modifier
                        .size(22.dp)
                        .then(if (isSettingsTab) Modifier.offset(x = (5f / 3f).dp) else Modifier),
                    tint = tabInk,
                    opticalCenterInset = 0.dp,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    tab.label,
                    fontSize = 11.sp,
                    fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerSurface(
    track: Track,
    playback: PlaybackState,
    source: BackdropSource,
    style: GlassStyle,
) {
    val clock = rememberPlaybackClock(playback, intervalMs = 250L)
    val duration = playback.durationMs.takeIf { it > 0L } ?: track.durationMs
    val progressColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f)
    Box(Modifier.fillMaxSize().glass(source, style).drawBehind {
        val inset = 22.dp.toPx()
        val lineHeight = 2.dp.toPx()
        val top = size.height - 5.dp.toPx() - lineHeight
        val width = size.width - inset * 2
        val position = playback.pendingSeekMs ?: clock.value
        val fraction = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        drawRoundRect(trackColor, androidx.compose.ui.geometry.Offset(inset, top), Size(width, lineHeight), CornerRadius(lineHeight))
        drawRoundRect(progressColor, androidx.compose.ui.geometry.Offset(inset, top), Size(width * fraction, lineHeight), CornerRadius(lineHeight))
    })
}

@Composable
private fun MiniPlayer(
    track: Track,
    playback: PlaybackState,
    lyric: MiniLyric?,
    lyricClock: androidx.compose.runtime.State<Long>,
    source: BackdropSource,
    style: GlassStyle,
    modifier: Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragStop: (Float) -> Unit,
    onDragCancel: () -> Unit,
    onArtBounds: (Rect) -> Unit = {},
    dockCollapsed: Boolean = false,
    dockReveal: Float = 1f,
    onToggleDock: (() -> Unit)? = null,
    dockToggleProgress: Float = 1f,
) {
    val clock = rememberPlaybackClock(playback, intervalMs = 250L)
    val currentDragStart by rememberUpdatedState(onDragStart)
    val currentDrag by rememberUpdatedState(onDrag)
    val currentDragStop by rememberUpdatedState(onDragStop)
    val currentDragCancel by rememberUpdatedState(onDragCancel)
    val currentNext by rememberUpdatedState(onNext)
    val currentPrevious by rememberUpdatedState(onPrevious)
    var swipeX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val swipeScope = rememberCoroutineScope()
    val animateSwipe: suspend (Float, Int, androidx.compose.animation.core.Easing) -> Unit = { target, durationMs, easing ->
        val from = swipeX
        var startNs = -1L
        var elapsed = 0L
        while (elapsed < durationMs) {
            val step = easing.transform((elapsed.toFloat() / durationMs).coerceIn(0f, 1f))
            swipeX = from + (target - from) * step
            val frame = androidx.compose.runtime.withFrameNanos { it }
            if (startNs < 0L) startNs = frame
            elapsed = (frame - startNs) / 1_000_000L
        }
        swipeX = target
    }
    val duration = playback.durationMs.takeIf { it > 0L } ?: track.durationMs
    val pendingSeek = playback.pendingSeekMs
    val progressColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f)
    Box(
        modifier
            .fillMaxWidth()
            .height(MiniHeight)
            .glass(source, style)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    val slop = viewConfiguration.touchSlop
                    var previousY = down.position.y
                    var previousX = down.position.x
                    var totalY = 0f
                    var totalX = 0f
                    var dragStarted = false
                    var sideways = false
                    var canceled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size > 1) {
                            canceled = true
                            if (dragStarted) currentDragCancel()
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            if (dragStarted && pressed.isNotEmpty()) {
                                canceled = true
                                currentDragCancel()
                            }
                            break
                        }
                        val deltaY = change.position.y - previousY
                        val deltaX = change.position.x - previousX
                        previousY = change.position.y
                        previousX = change.position.x
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!dragStarted && !sideways) {
                            totalY += deltaY
                            totalX += deltaX
                            if (kotlin.math.abs(totalX) > slop && kotlin.math.abs(totalX) > kotlin.math.abs(totalY)) {
                                sideways = true
                                swipeX = totalX
                                change.consume()
                            } else if (totalY <= -slop) {
                                dragStarted = true
                                currentDragStart()
                                currentDrag(totalY + slop)
                                change.consume()
                            }
                        } else if (dragStarted) {
                            totalX += deltaX
                            currentDrag(deltaY)
                            change.consume()
                        } else {
                            totalX += deltaX
                            swipeX = totalX
                            change.consume()
                        }
                    }
                    if (dragStarted && !canceled) {
                        currentDragStop(tracker.calculateVelocity().y)
                    } else if (sideways) {
                        val velocityX = tracker.calculateVelocity().x
                        val reach = 44.dp.toPx()
                        val goNext = totalX <= -reach || velocityX <= -700f
                        val goPrevious = totalX >= reach || velocityX >= 700f
                        if (!canceled && (goNext || goPrevious)) {
                            val direction = if (goNext) -1f else 1f
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            swipeScope.launch {
                                animateSwipe(direction * width * .55f, 150, CollapseEaseOut)
                                if (goNext) currentNext() else currentPrevious()
                                animateSwipe(0f, 220, CollapseEaseIn)
                            }
                        } else {
                            swipeScope.launch { animateSwipe(0f, 200, CollapseEaseIn) }
                        }
                    }
                }
            }
            .clickable(onClickLabel = "打开播放器", onClick = onOpen),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { }
                .drawBehind {
                    val inset = 22.dp.toPx()
                    val lineHeight = 2.dp.toPx()
                    val top = size.height - 5.dp.toPx() - lineHeight
                    val width = size.width - inset * 2
                    val fraction = if (duration > 0L) ((pendingSeek ?: clock.value).toFloat() / duration).coerceIn(0f, 1f) else 0f
                    drawRoundRect(trackColor, androidx.compose.ui.geometry.Offset(inset, top), Size(width, lineHeight), CornerRadius(lineHeight))
                    drawRoundRect(progressColor, androidx.compose.ui.geometry.Offset(inset, top), Size(width * fraction, lineHeight), CornerRadius(lineHeight))
                },
        )
        MiniPlayerRow(
            track = track,
            artBounds = onArtBounds,
            playback = playback,
            lyric = lyric,
            clock = lyricClock,
            showArtwork = true,
            interactive = true,
            onToggle = onToggle,
            onNext = onNext,
            dockCollapsed = dockCollapsed,
            dockReveal = dockReveal,
            onToggleDock = onToggleDock,
            dockToggleProgress = dockToggleProgress,
            modifier = Modifier.graphicsLayer {
                translationX = swipeX
                val progress = (kotlin.math.abs(swipeX) / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                alpha = 1f - progress * .35f
            },
        )
    }
}

@Composable
internal fun MiniPlayerRow(
    track: Track,
    artBounds: (Rect) -> Unit = {},
    playback: PlaybackState,
    lyric: MiniLyric?,
    clock: androidx.compose.runtime.State<Long>,
    showArtwork: Boolean,
    interactive: Boolean,
    onToggle: () -> Unit = {},
    onNext: () -> Unit = {},
    dockCollapsed: Boolean = false,
    dockReveal: Float = 1f,
    onToggleDock: (() -> Unit)? = null,
    dockToggleProgress: Float = 1f,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxSize().padding(start = MiniArtInset, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val direction = rememberSkipDirection(playback.currentIndex, playback.mediaItemCount)
        val travel = skipDistance()
        val reduce = LocalReduceMotion.current
        if (showArtwork) {
            AnimatedContent(
                targetState = track,
                contentKey = { it.coverPath ?: it.artworkUrl ?: it.id },
                transitionSpec = { skipTransition(direction, travel / 2, reduce) },
                label = "mini-art",
            ) { shown -> TrackArtwork(shown, Modifier.size(MiniArtSize).onGloballyPositioned { artBounds(it.boundsInRoot()) }, corner = OlbyineTokens.Corner.thumb) }
        } else Spacer(Modifier.size(MiniArtSize))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            AnimatedContent(
                targetState = track,
                contentKey = { it.id },
                transitionSpec = { skipTransition(direction, travel, reduce) },
                label = "mini-title",
            ) { shown ->
                Text(
                    shown.title,
                    Modifier.fillMaxWidth().then(
                        if (interactive && !reduce) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2_200, velocity = 28.dp)
                        else Modifier,
                    ),
                    maxLines = 1,
                    overflow = if (interactive && !reduce) TextOverflow.Clip else TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            val lyricStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
            AnimatedContent(
                targetState = lyric,
                contentKey = { it?.index ?: -1 },
                transitionSpec = {
                    (slideInVertically(spring(dampingRatio = .9f, stiffness = 420f)) { it } + fadeIn(tween(200)))
                        .togetherWith(slideOutVertically(spring(dampingRatio = .9f, stiffness = 420f)) { -it } + fadeOut(tween(140)))
                },
                label = "mini-subtitle",
            ) { shown ->
                if (shown != null) {
                    LyricSweepLine(
                        line = shown.line,
                        clock = clock,
                        started = true,
                        synced = true,
                        style = lyricStyle,
                        ink = MaterialTheme.colorScheme.onSurface,
                        centered = false,
                        unsungAlpha = .5f,
                    )
                } else {
                    Text(
                        track.artist,
                        Modifier.fillMaxWidth(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .then(if (interactive) Modifier.pressable(label = "播放或暂停", onClick = onToggle) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (playback.isBuffering) {
                OlbyineSpinner(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurface)
            } else {
                AnimatedContent(
                    targetState = playback.isPlaying,
                    transitionSpec = {
                        (fadeIn(tween(140)) + scaleIn(initialScale = .7f, animationSpec = tween(160, easing = OlbyineTokens.Motion.easeOut)))
                            .togetherWith(fadeOut(tween(90)))
                    },
                    label = "mini-play",
                ) { playing ->
                    StyledIcon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playing) "暂停" else "播放",
                        Modifier.size(28.dp).then(morphBlur()),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        val togetherState = LocalListenTogether.current?.state?.collectAsStateWithLifecycle()?.value
        if (togetherState?.room != null) {
            Spacer(Modifier.size(42.dp))
        } else if (interactive) {
            GhostIconButton(Icons.Rounded.SkipNext, "下一首", onNext, size = 42.dp, iconSize = 24.dp)
        } else {
            Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                StyledIcon(Icons.Rounded.SkipNext, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        val dockToggleAction = onToggleDock
        val toggleProgress by animateFloatAsState(
            targetValue = if (dockToggleAction != null) dockToggleProgress.coerceIn(0f, 1f) else 0f,
            animationSpec = tween(if (LocalReduceMotion.current) 0 else 220, easing = OlbyineTokens.Motion.easeOut),
            label = "mini-dock-toggle",
        )
        val label = if (dockCollapsed) "展开 Dock 栏" else "收起 Dock 栏"
        Box(
            Modifier.width(40.dp * toggleProgress).height(40.dp).clip(CircleShape)
                .graphicsLayer { alpha = toggleProgress },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxSize()
                    .then(
                        if (interactive && toggleProgress > .999f && dockToggleAction != null) {
                            Modifier.semantics { contentDescription = label }.pressable(label = label, onClick = dockToggleAction)
                        } else Modifier.clearAndSetSemantics {},
                    ),
                contentAlignment = Alignment.Center,
            ) {
                StyledIcon(
                    Icons.Rounded.KeyboardArrowDown,
                    null,
                    Modifier.size(22.dp).graphicsLayer { rotationZ = 180f * (1f - dockReveal) },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private enum class RefreshMode { SYSTEM, PLAYER, LYRICS }

private fun Activity.applyRefreshMode(mode: RefreshMode) {
    val window = window ?: return
    val rates = runCatching { window.decorView.display?.supportedModes?.map { it.refreshRate } }.getOrNull().orEmpty()
    val rate = when (mode) {
        RefreshMode.SYSTEM -> 0f
        RefreshMode.PLAYER, RefreshMode.LYRICS -> rates.maxOrNull() ?: 0f
    }
    window.attributes = window.attributes.apply { preferredRefreshRate = rate }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

internal val SPEEDS = listOf(.75f, 1f, 1.25f, 1.5f, 2f)
internal fun Float.formatSpeed(): String = if (this % 1f == 0f) "${toInt()}.0" else toString()
private val LYRIC_MIME_TYPES = arrayOf("*/*")

@Composable
private fun VolumeHud(driver: com.olbyine.music.playback.usb.UsbDriverState, modifier: Modifier) {
    var visible by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(driver.volume) {
        if (first) {
            first = false
            return@LaunchedEffect
        }
        visible = true
        delay(1_300)
        visible = false
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.statusBarsPadding().padding(top = 8.dp),
        enter = fadeIn(tween(160, easing = OlbyineTokens.Motion.easeOut)) +
            scaleIn(initialScale = .92f, animationSpec = appleSpring(response = .3f)),
        exit = fadeOut(tween(OlbyineTokens.Motion.quickMs, easing = OlbyineTokens.Motion.easeOut)) +
            scaleOut(targetScale = .96f, animationSpec = tween(OlbyineTokens.Motion.quickMs, easing = OlbyineTokens.Motion.easeOut)),
    ) {
        Row(
            Modifier
                .shadow(12.dp, CircleShape)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (driver.volume == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(120.dp).height(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .12f))) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(driver.volume / 100f).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text("${driver.volume}", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
        }
    }
}

private fun neteaseSongOf(track: Track): com.olbyine.music.data.NeteaseSong? {
    val id = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") } ?: return null
    return com.olbyine.music.data.NeteaseSong(
        id = id,
        title = track.title,
        artists = listOf(track.artist),
        album = track.album,
        durationMs = track.durationMs,
        coverUrl = track.artworkUrl,
        unavailable = false,
    )
}

object SphereScrimHost {
    var zoom by mutableStateOf<androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>?>(null)
}

@androidx.compose.runtime.Composable
private fun SphereScrimOverlay() {
    val alpha = (SphereScrimHost.zoom?.value ?: 0f).coerceIn(0f, 1f)
    if (alpha > 0.001f) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { this.alpha = alpha }
                .background(MaterialTheme.colorScheme.background.copy(alpha = .78f)),
        )
    }
}





/** 状态栏被隐藏时，把状态栏顶部安全区补成挖孔（前置摄像头）的高度，免得内容被摄像头挡住。 */
private fun keepClearOfCutout(insets: androidx.core.view.WindowInsetsCompat): androidx.core.view.WindowInsetsCompat {
    val type = androidx.core.view.WindowInsetsCompat.Type.statusBars()
    if (insets.isVisible(type) && insets.getInsets(type).top > 0) return insets
    val cutoutTop = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top
    if (cutoutTop <= 0) return insets
    val current = insets.getInsets(type)
    return androidx.core.view.WindowInsetsCompat.Builder(insets)
        .setInsets(type, androidx.core.graphics.Insets.of(current.left, maxOf(current.top, cutoutTop), current.right, current.bottom))
        .build()
}
