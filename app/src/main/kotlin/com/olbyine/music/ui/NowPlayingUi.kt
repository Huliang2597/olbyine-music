@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.olbyine.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.olbyine.music.MainUiState
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.LyricsSearchSource
import com.olbyine.music.data.Track
import com.olbyine.music.playback.PlaybackState
import com.olbyine.music.playback.UsbBitPerfectStatus
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlin.math.abs
import kotlin.math.roundToLong

internal enum class PlayMode(val label: String, val icon: ImageVector) {
    SEQUENTIAL("顺序播放", Icons.AutoMirrored.Rounded.PlaylistPlay),
    REPEAT_ALL("列表循环", Icons.Rounded.Repeat),
    REPEAT_ONE("单曲循环", Icons.Rounded.RepeatOne),
    SHUFFLE("随机播放", Icons.Rounded.Shuffle),
}

internal fun PlaybackState.playMode(): PlayMode = when {
    shuffleEnabled -> PlayMode.SHUFFLE
    repeatMode == Player.REPEAT_MODE_ONE -> PlayMode.REPEAT_ONE
    repeatMode == Player.REPEAT_MODE_ALL -> PlayMode.REPEAT_ALL
    else -> PlayMode.SEQUENTIAL
}

internal val LocalPlayerBackdrop = androidx.compose.runtime.staticCompositionLocalOf<BackdropSource?> { null }

internal data class ListeningInfo(
    val appName: String?,
    val access: Boolean,
    val searching: Boolean,
    val message: String?,
)

@Composable
internal fun PlayerPage(
    state: MainUiState,
    lyrics: LyricsDocument,
    listening: ListeningInfo?,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLyrics: () -> Unit,
    onInfo: () -> Unit,
    onFavorite: () -> Unit,
    onComposer: (String?) -> Unit = {},
    onCoverLongPress: ((CoverPreviewSource) -> Unit)? = null,
    onPlayMode: (PlayMode) -> Unit,
    onSpeed: (Float) -> Unit,
    onSearchLyrics: (LyricsSearchSource) -> Unit,
    onImportLyrics: () -> Unit,
    onMatchMetadata: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onOpenLibrary: () -> Unit,
    onRevealInLibrary: () -> Unit = {},
    onListening: (Boolean) -> Unit,
    onGrantAccess: () -> Unit,
    onOpenExternalApp: () -> Unit,
    shared: SharedArtworkState,
    pageActive: Boolean,
    onTransition: (com.olbyine.music.data.TransitionMode) -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    onGoToAlbum: () -> Unit = {},
    onShareLyric: () -> Unit = {},
    onSleepTimer: () -> Unit = {},
    onEqualizer: () -> Unit = {},
    onRemoveFromLibrary: () -> Unit = {},
    onShareSong: () -> Unit = {},
    topExtra: (@Composable () -> Unit)? = null,
    /** 平板分屏的全屏封面：封面和底色由整窗背景层画，这里只放顶栏、标题和控件 */
    wideCover: Boolean = false,
) {
    val track = state.currentTrack
    var queueVisible by remember { mutableStateOf(false) }
    val openQueue = LocalQueuePanel.current
    val openModeMenu = rememberPlayModeMenu(state.playback.playMode(), onPlayMode)
    val onQueue: () -> Unit = { openQueue?.invoke() ?: run { queueVisible = true } }
    val playerMenu: @Composable (Track) -> Unit = { track ->
        PlayerMenu(
            enabled = listening == null,
            hasLyrics = track.hasLyrics,
            onSearchLyrics = onSearchLyrics,
            onImportLyrics = onImportLyrics,
            speed = if (listening == null) state.playback.playbackSpeed else null,
            onSpeed = onSpeed,
            showLyricTools = listening == null,
            lyricTrackId = track.id,
            glass = state.settings.playerGlassButtons,
            quickActions = { close ->
                val songId = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") }
                val scId = track.id.removePrefix("sc:").toLongOrNull()?.takeIf { track.id.startsWith("sc:") }
                val openComments = LocalNeteaseComments.current
                val openScComments = LocalScComments.current
                MenuQuickAction(Icons.Rounded.Lyrics, "歌词") { close(); onLyrics() }
                if (listening == null) {
                    MenuQuickAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "加入歌单") { close(); onAddToPlaylist() }
                    MenuQuickAction(Icons.Rounded.Share, "分享") { close(); onShareSong() }
                    when {
                        songId != null && openComments != null ->
                            MenuQuickAction(Icons.Rounded.ChatBubbleOutline, "评论") { close(); openComments(songId, track.title) }
                        scId != null && openScComments != null ->
                            MenuQuickAction(Icons.Rounded.ChatBubbleOutline, "评论") { close(); openScComments(scId, track.title) }
                        else -> MenuQuickAction(Icons.Rounded.Person, "信息") { close(); onInfo() }
                    }
                } else {
                    MenuQuickAction(Icons.Rounded.Person, "信息") { close(); onInfo() }
                }
            },
        ) { close ->
            if (listening == null) {
                val together = LocalListenTogether.current
                if (together != null && com.olbyine.music.data.ListenTogetherProtocol.isNeteaseStream(track.id, track.uri)) {
                    GlassMenuItem("一起听", { close(); together.showPanel("setup") }, icon = Icons.Rounded.Headphones)
                }
                LocalTvLink.current?.let { tvLink ->
                    val linked by tvLink.state.collectAsStateWithLifecycle()
                    GlassMenuItem(if (linked.connected != null) "电视投放中" else "投到电视", { close(); tvLink.showPanel(true) },
                        icon = if (linked.connected != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast, selected = linked.connected != null, checkAtEnd = true)
                }
                GlassMenuItem("歌手与专辑", { close(); onInfo() }, icon = Icons.Rounded.Person)
                GlassMenuItem("前往专辑", { close(); onGoToAlbum() }, icon = Icons.Rounded.Album, enabled = !track.id.startsWith("sc:"))
                GlassMenuItem("定时关闭", { close(); onSleepTimer() }, icon = Icons.Rounded.Bedtime)
                GlassMenuItem("均衡器", { close(); onEqualizer() }, icon = Icons.Rounded.Equalizer)
                val watchMv = LocalWatchMv.current
                if (watchMv != null && track.id.startsWith("ncm:")) {
                    GlassMenuItem("观看 MV", { close(); watchMv(track) }, icon = Icons.Rounded.OndemandVideo)
                }
                val downloadTrack = LocalDownloadTrack.current
                if (downloadTrack != null && (track.id.startsWith("ncm:") || track.id.startsWith("kw:"))) {
                    GlassMenuItem("下载", { close(); downloadTrack(track) }, icon = Icons.Rounded.FileDownload)
                }
                GlassMenuItem("匹配封面与信息", { close(); onMatchMetadata() }, icon = Icons.Rounded.Image)
                if (!track.isOnline) {
                    GlassMenuItem("从音乐库移除", { close(); onRemoveFromLibrary() }, icon = Icons.Rounded.DeleteOutline)
                }
            } else {
                GlassMenuItem("打开${listening.appName ?: "播放器"}", { close(); onOpenExternalApp() },
                    icon = Icons.AutoMirrored.Rounded.OpenInNew)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { shared.pageCoordinates = it }) {
        val shortLandscape = maxWidth > maxHeight && maxHeight < 500.dp
        val fullCover = wideCover || state.settings.fullScreenCover && maxHeight > maxWidth &&
            (listening == null || listening.access)
        val customPlayer = state.settings.playerDesignId.takeIf { it.isNotBlank() && track != null && listening == null }
        if (customPlayer != null && CustomPlayerPage(customPlayer, paused = !pageActive)) {
            // 自定义播放页：右上角留一个菜单入口，队列和歌词等功能仍可用
            // 设计画布自己画封面：展开 / 收起时飞行的封面只留在迷你条上淡出，不再按普通播放页的位置放大盖住歌名
            androidx.compose.runtime.DisposableEffect(Unit) {
                shared.fullCornerPx = 0f
                onDispose { shared.fullCornerPx = null }
            }
            Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) {
                if (state.settings.playerGlassButtons && LocalGlasmio.current) {
                    ButtonGroup(8.dp) {
                        GhostIconButton(Icons.Rounded.Lyrics, "歌词", onLyrics, size = 46.dp, tint = Color.White.copy(alpha = .85f), glass = true)
                        GhostIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "队列", onQueue, size = 46.dp, tint = Color.White.copy(alpha = .85f), glass = true)
                        if (track != null) playerMenu(track)
                    }
                } else {
                    GhostIconButton(Icons.Rounded.Lyrics, "歌词", onLyrics, size = 48.dp, iconSize = 24.dp, tint = Color.White.copy(alpha = .85f))
                    GhostIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "队列", onQueue, size = 48.dp, iconSize = 24.dp, tint = Color.White.copy(alpha = .85f))
                    if (track != null) playerMenu(track)
                }
            }
        } else if (fullCover && track != null) {
            FullCoverPlayerBody(
                state = state,
                track = track,
                lyrics = lyrics,
                listening = listening,
                shared = shared,
                pageActive = pageActive,
                topExtra = topExtra,
                onTogglePlay = onTogglePlay,
                onPrevious = onPrevious,
                onNext = onNext,
                onSeek = onSeek,
                onLyrics = onLyrics,
                onFavorite = onFavorite,
                onComposer = onComposer,
                onModeButton = openModeMenu,
                onRevealInLibrary = onRevealInLibrary,
                onQueue = onQueue,
                onListening = onListening,
                onOpenExternalApp = onOpenExternalApp,
                onTransition = onTransition,
                menu = { playerMenu(track) },
                onCoverLongPress = onCoverLongPress,
                wideCover = wideCover,
            )
        } else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if (shortLandscape) Spacer(Modifier.height(6.dp)) else PlayerTopBar(
                eyebrow = when {
                    listening != null -> "正在监听" + (listening.appName?.let { " · $it" } ?: "")
                    track != null -> "正在播放"
                    else -> "播放器"
                },
                title = track?.album?.takeIf(String::isNotBlank) ?: if (track != null && listening == null) "本地音乐" else "",
            )
            ListenTogetherPlayerStrip()
            if (topExtra != null) {
                Box(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp), contentAlignment = Alignment.Center) { topExtra() }
            }
            when {
                listening != null && !listening.access -> {
                    AccessCard(onGrantAccess, Modifier.weight(1f))
                    SourceRow(listening = true, onListening = onListening)
                }
                track == null -> {
                    if (listening != null) {
                        EmptyState(
                            icon = Icons.Rounded.Headphones,
                            title = "没有检测到正在播放的应用",
                            message = "在网易云音乐、Spotify、QQ 音乐等应用里开始播放，这里会同步显示封面、进度和逐字歌词",
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        EmptyState(
                            icon = Icons.Rounded.MusicNote,
                            title = "还没有在播放的歌曲",
                            message = "去音乐库挑一首，或切到“监听”看其他播放器的歌词",
                            modifier = Modifier.weight(1f),
                        ) {
                            PillButton("前往音乐库", onOpenLibrary, icon = Icons.Rounded.LibraryMusic)
                        }
                    }
                    if (showsSourceSwitch(state, listening != null)) SourceRow(listening = listening != null, onListening = onListening)
                }
                else -> PlayerBody(
                    state = state,
                    track = track,
                    lyrics = lyrics,
                    listening = listening,
                    modifier = Modifier.weight(1f),
                    shared = shared,
                    pageActive = pageActive,
                    onTogglePlay = onTogglePlay,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onSeek = onSeek,
                    onLyrics = onLyrics,
                    onFavorite = onFavorite,
                    onComposer = onComposer,
                    onModeButton = openModeMenu,
                    onOpenLibrary = onOpenLibrary,
                    onRevealInLibrary = onRevealInLibrary,
                    onQueue = onQueue,
                    onListening = onListening,
                    onOpenExternalApp = onOpenExternalApp,
                    onTransition = onTransition,
                    menu = { playerMenu(track) },
                    onCoverLongPress = onCoverLongPress,
                )
            }
        }
    }
    if (queueVisible) {
        QueueSheet(
            queue = state.queue,
            playback = state.playback,
            onDismiss = { queueVisible = false },
            onPlay = { index -> onPlayQueueIndex(index) },
            artworkColors = state.artworkColors,
        )
    }
}

@Composable
private fun PlayerBody(
    state: MainUiState,
    track: Track,
    lyrics: LyricsDocument,
    listening: ListeningInfo?,
    modifier: Modifier,
    shared: SharedArtworkState,
    pageActive: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLyrics: () -> Unit,
    onFavorite: () -> Unit,
    onComposer: (String?) -> Unit,
    onModeButton: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
    onOpenLibrary: () -> Unit,
    onRevealInLibrary: () -> Unit,
    onQueue: () -> Unit,
    onListening: (Boolean) -> Unit,
    onOpenExternalApp: () -> Unit,
    onTransition: (com.olbyine.music.data.TransitionMode) -> Unit,
    menu: @Composable () -> Unit,
    onCoverLongPress: ((CoverPreviewSource) -> Unit)? = null,
) {
    val showPreview = state.settings.showLyricPreview && !LocalAppLayout.current.splitPlayer
    val glass = state.settings.playerGlassButtons && LocalStyleSpec.current.style != com.olbyine.music.data.UiStyle.MATERIAL
    androidx.compose.runtime.CompositionLocalProvider(LocalPlayerPageActive provides pageActive) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (!LocalAppLayout.current.splitPlayer && maxWidth > maxHeight && maxHeight < 460.dp) {
            LandscapePlayerBody(
                state, track, listening, maxHeight, shared, glass, onTogglePlay, onPrevious, onNext, onSeek, onLyrics,
                onFavorite, onComposer, onModeButton, onOpenLibrary, onRevealInLibrary, onQueue, onListening, onOpenExternalApp, onTransition, menu,
                onCoverLongPress,
            )
            return@BoxWithConstraints
        }
        val reserved = 300.dp + if (showPreview) 62.dp else 0.dp
        val coverSize = minOf(maxWidth - 56.dp, maxHeight - reserved, 400.dp).coerceAtLeast(if (maxHeight < 560.dp) 56.dp else 150.dp)
        Column(
            Modifier.fillMaxSize().padding(horizontal = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            PlayerArtwork(
                track = track,
                size = coverSize,
                playing = state.playback.isPlaying,
                shared = shared,
                onTap = onLyrics,
                direction = rememberSkipDirection(state.playback.currentIndex, state.playback.mediaItemCount),
                onLongPress = onCoverLongPress,
            )
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(18.dp))
            TrackTitleRow(track, if (listening == null) onFavorite else null, if (listening == null) onComposer else null, state.lxFavorites)
            Spacer(Modifier.height(14.dp))
            SeekBar(
                playback = state.playback,
                fallbackDuration = track.durationMs,
                onSeek = onSeek,
            ) { PlaybackBadges(state, track, listening) }
            Spacer(Modifier.height(6.dp))
            TransportControls(
                playback = state.playback,
                glass = glass,
                onToggle = onTogglePlay,
                onPrevious = onPrevious,
                onNext = onNext,
                onModeButton = onModeButton,
                modeEnabled = listening == null,
                trailing = {
                        HeldSlot(playerButton(com.olbyine.music.data.PlayerButtons.FOLDER)) {
                            SideGlyph(
                                Icons.Rounded.FolderOpen,
                                "在文件夹中显示",
                                onRevealInLibrary,
                                glass,
                                enabled = listening == null,
                            )
                        }
                    },
            )
            AnimatedVisibility(
                visible = showPreview,
                enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                exit = fadeOut(tween(130)) + shrinkVertically(tween(180)),
            ) {
                if (listening != null && lyrics.lines.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(62.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (listening.searching) "正在匹配歌词…" else listening.message ?: "暂无歌词",
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = .55f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    PlayerLyricPreview(
                        document = lyrics,
                        trackId = track.id,
                        playback = state.playback,
                        offsetMs = state.settings.lyricOffsetMs,
                        active = pageActive,
                        onOpen = onLyrics,
                        showTranslation = state.settings.lyricTranslation,
                    )
                }
            }
            UtilityRow(
                listening = listening != null,
                queueSize = state.queue.size,
                onQueue = onQueue,
                onListening = onListening,
                onOpenExternalApp = onOpenExternalApp,
                transition = state.settings.transitionMode,
                transitionBlocked = state.settings.usbDirectDriver,
                onTransition = onTransition,
                menu = menu,
                showSource = showsSourceSwitch(state, listening != null),
                glass = glass,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
    }
}

@Composable
private fun PlaybackBadges(state: MainUiState, track: Track, listening: ListeningInfo?) {
    val shine = Modifier.shine(playerFx(com.olbyine.music.data.PlayerFx.BADGE_SHINE) && LocalPlayerPageActive.current)
    if (listening != null) {
        Badge(listening.appName ?: "外部播放器", color = MaterialTheme.colorScheme.primary, filled = true)
    } else {
        QualityBadge(
            track,
            shine,
            AudioInfoExtras(
                isPlaying = state.playback.isPlaying,
                speed = state.playback.playbackSpeed,
                transition = state.settings.transitionMode,
                crossfadeSeconds = state.settings.crossfadeSeconds,
                usbStatus = state.usbBitPerfectState.status,
            ),
        )
        val driver by com.olbyine.music.playback.usb.UsbAudioDriver.state.collectAsState()
        if (driver.status == com.olbyine.music.playback.usb.UsbDriverStatus.STREAMING) {
            Spacer(Modifier.width(6.dp))
            Badge(
                if (driver.bitPerfect) "USB 直连 · BIT-PERFECT" else "USB 直连",
                shine,
                color = MaterialTheme.colorScheme.primary,
                filled = true,
            )
        } else when (state.usbBitPerfectState.status) {
            UsbBitPerfectStatus.ACTIVE -> {
                Spacer(Modifier.width(6.dp))
                Badge("BIT-PERFECT", shine, color = MaterialTheme.colorScheme.primary, filled = true)
            }
            UsbBitPerfectStatus.NATIVE_RATE -> {
                Spacer(Modifier.width(6.dp))
                Badge("USB 原采样率", shine, color = MaterialTheme.colorScheme.primary, filled = true)
            }
            else -> Unit
        }
    }
}

@Composable
private fun LandscapePlayerBody(
    state: MainUiState,
    track: Track,
    listening: ListeningInfo?,
    height: Dp,
    shared: SharedArtworkState,
    glass: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLyrics: () -> Unit,
    onFavorite: () -> Unit,
    onComposer: (String?) -> Unit,
    onModeButton: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
    onOpenLibrary: () -> Unit,
    onRevealInLibrary: () -> Unit,
    onQueue: () -> Unit,
    onListening: (Boolean) -> Unit,
    onOpenExternalApp: () -> Unit,
    onTransition: (com.olbyine.music.data.TransitionMode) -> Unit,
    menu: @Composable () -> Unit,
    onCoverLongPress: ((CoverPreviewSource) -> Unit)? = null,
) {
    // 手机横屏：左边一张撑满高度的封面，右边一列信息与控件垂直居中。
    // 避开摄像头挖孔和侧边导航栏；播放键组始终居中，隐藏的按钮不再留空位。
    val roomy = height > 330.dp
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.displayCutout.union(WindowInsets.navigationBars)
                    .only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = 20.dp),
    ) {
        val cover = minOf(maxHeight - 28.dp, maxWidth * .42f).coerceIn(96.dp, 420.dp)
        val gap = if (maxWidth > 720.dp) 40.dp else 28.dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(cover + 8.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                PlayerArtwork(
                    track = track,
                    size = cover,
                    playing = state.playback.isPlaying,
                    shared = shared,
                    onTap = onLyrics,
                    direction = rememberSkipDirection(state.playback.currentIndex, state.playback.mediaItemCount),
                    onLongPress = onCoverLongPress,
                )
            }
            Spacer(Modifier.width(gap))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (roomy) {
                        Overline(
                            when {
                                listening != null -> "正在监听" + (listening.appName?.let { " · $it" } ?: "")
                                else -> track.album.takeIf(String::isNotBlank) ?: "正在播放"
                            },
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = .62f),
                            eyebrow = true,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    TrackTitleRow(track, if (listening == null) onFavorite else null, if (listening == null) onComposer else null, state.lxFavorites)
                    Spacer(Modifier.height(if (roomy) 12.dp else 6.dp))
                    SeekBar(playback = state.playback, fallbackDuration = track.durationMs, onSeek = onSeek) {
                        PlaybackBadges(state, track, listening)
                    }
                    LandscapeTransport(
                        playback = state.playback,
                        glass = glass,
                        onToggle = onTogglePlay,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onModeButton = onModeButton,
                        modeEnabled = listening == null,
                        playSize = if (roomy) 60.dp else 52.dp,
                        onRevealInLibrary = onRevealInLibrary,
                        folderEnabled = listening == null,
                    )
                    UtilityRow(
                        listening = listening != null,
                        queueSize = state.queue.size,
                        onQueue = onQueue,
                        onListening = onListening,
                        onOpenExternalApp = onOpenExternalApp,
                        transition = state.settings.transitionMode,
                        transitionBlocked = state.settings.usbDirectDriver,
                        onTransition = onTransition,
                        menu = menu,
                        showSource = showsSourceSwitch(state, listening != null),
                        glass = glass,
                    )
                }
            }
        }
    }
}

/** 横屏播控：上一首/播放/下一首固定居中，播放模式和文件夹贴两侧；被隐藏的按钮直接不画，不占位。 */
@Composable
private fun LandscapeTransport(
    playback: PlaybackState,
    glass: Boolean,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onModeButton: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
    modeEnabled: Boolean,
    playSize: Dp,
    onRevealInLibrary: () -> Unit,
    folderEnabled: Boolean,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val kind = LocalStyleSpec.current.transport
    val togetherState = LocalListenTogether.current?.state?.collectAsStateWithLifecycle()?.value
    val roomLocked = togetherState?.room != null
    val showPrev = !roomLocked && playerButton(com.olbyine.music.data.PlayerButtons.PREVIOUS)
    val showPlay = playerButton(com.olbyine.music.data.PlayerButtons.PLAY)
    val showNext = !roomLocked && playerButton(com.olbyine.music.data.PlayerButtons.NEXT)
    val showMode = modeEnabled && playerButton(com.olbyine.music.data.PlayerButtons.MODE)
    val showFolder = playerButton(com.olbyine.music.data.PlayerButtons.FOLDER)
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        if (showMode) {
            Box(Modifier.align(Alignment.CenterStart)) { ModeButton(playback.playMode(), glass, onModeButton) }
        }
        if (glass && kind == TransportKind.GLYPHS && showPrev && showPlay && showNext) {
            TransportCapsule(playback, onToggle, onPrevious, onNext, height = playSize * .92f)
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(playSize * .28f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showPrev) {
                    GlyphButton(Icons.Rounded.FastRewind, "上一首", onPrevious, size = playSize * .82f, iconSize = playSize * .52f, tint = ink)
                }
                if (showPlay) {
                    if (kind == TransportKind.GLYPHS) {
                        GlyphButton(
                            icon = null,
                            description = if (playback.isPlaying) "暂停" else "播放",
                            onClick = onToggle,
                            size = playSize,
                            iconSize = playSize * .66f,
                            tint = ink,
                        ) {
                            PlayPauseGlyph(playback, playSize * .7f, ink)
                        }
                    } else {
                        SolidPlayButton(kind, playback, onToggle, playSize)
                    }
                }
                if (showNext) {
                    GlyphButton(Icons.Rounded.FastForward, "下一首", onNext, size = playSize * .82f, iconSize = playSize * .52f, tint = ink)
                }
            }
        }
        if (showFolder) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                SideGlyph(Icons.Rounded.FolderOpen, "在文件夹中显示", onRevealInLibrary, glass, enabled = folderEnabled)
            }
        }
    }
}

@Composable
internal fun PlayerTopBar(eyebrow: String, title: String, modifier: Modifier = Modifier) {
    Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(width = 38.dp, height = 5.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = .32f)),
        )
    }
    Column(
        modifier.fillMaxWidth().height(52.dp).padding(horizontal = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Overline(eyebrow, color = MaterialTheme.colorScheme.onBackground.copy(alpha = .62f), eyebrow = true)
        if (title.isNotBlank()) {
            Text(
                title,
                Modifier.unlessReducedMotion { basicMarquee() },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PlayerMenu(
    enabled: Boolean,
    hasLyrics: Boolean,
    onSearchLyrics: (LyricsSearchSource) -> Unit,
    onImportLyrics: () -> Unit,
    onOpenLibrary: (() -> Unit)? = null,
    searching: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.onBackground,
    speed: Float? = null,
    onSpeed: (Float) -> Unit = {},
    showLyricTools: Boolean = true,
    lyricTrackId: String? = null,
    glass: Boolean = false,
    quickActions: (@Composable androidx.compose.foundation.layout.RowScope.(close: () -> Unit) -> Unit)? = null,
    extraItems: @Composable (close: () -> Unit) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        GhostIconButton(
            Icons.Rounded.MoreHoriz,
            "更多选项",
            { expanded = true },
            size = 46.dp,
            iconSize = 26.dp,
            tint = tint,
            glass = glass,
        )
        OlbyineDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            val close = { expanded = false }
            androidx.compose.runtime.CompositionLocalProvider(LocalMenuDense provides true) {
                if (quickActions != null) {
                    MenuQuickRow { quickActions(close) }
                    MenuDivider()
                }
                if (speed != null) {
                    SpeedRow(speed, onSpeed)
                    MenuDivider()
                }
                extraItems(close)
                if (showLyricTools) {
                    MenuDivider()
                    MenuSubmenu(if (searching) "正在搜索歌词…" else "歌词", Icons.Rounded.Lyrics) {
                        LyricChoiceItems(lyricTrackId, close)
                        GlassMenuItem(
                            if (hasLyrics) "替换本地歌词" else "导入本地歌词",
                            { close(); onImportLyrics() },
                            icon = Icons.Rounded.UploadFile,
                            enabled = enabled,
                        )
                        GlassMenuItem(
                            "在线匹配歌词",
                            { close(); onSearchLyrics(LyricsSearchSource.ALL) },
                            icon = Icons.Rounded.CloudDownload,
                            enabled = enabled && !searching,
                        )
                        GlassMenuItem(
                            "AMLL 逐字歌词库",
                            { close(); onSearchLyrics(LyricsSearchSource.AMLL) },
                            icon = Icons.Rounded.Lyrics,
                            enabled = enabled && !searching,
                        )
                        GlassMenuItem(
                            "UniLyric 多平台搜索",
                            { close(); onSearchLyrics(LyricsSearchSource.UNILYRIC) },
                            icon = Icons.Rounded.CloudDownload,
                            enabled = enabled && !searching,
                        )
                    }
                }
                if (onOpenLibrary != null) {
                    MenuDivider()
                    GlassMenuItem("打开音乐库", { close(); onOpenLibrary() }, icon = Icons.Rounded.LibraryMusic)
                }
            }
        }
    }
}

@Composable
internal fun MenuDivider() {
    if (miuixStyle() || couiStyle()) {
        Box(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { VendorDivider() }
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp)
            .height(0.5.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)),
    )
}

@Composable
private fun SpeedRow(speed: Float, onSpeed: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StyledIcon(Icons.Rounded.Speed, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text("播放速度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            SPEEDS.forEach { value ->
                val selected = abs(value - speed) < .001f
                val background by animateColorAsState(
                    if (selected) controlAccent() else MaterialTheme.colorScheme.onSurface.copy(alpha = .08f),
                    label = "speed-chip",
                )
                Box(
                    Modifier
                        .height(28.dp)
                        .glassPlate(background, shape = CircleShape, live = false)
                        .pressable(label = "${value.formatSpeed()} 倍速") { onSpeed(value) }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${value.formatSpeed()}×",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) onControlAccent() else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberPlayModeMenu(current: PlayMode, onPlayMode: (PlayMode) -> Unit): (androidx.compose.ui.layout.LayoutCoordinates) -> Unit {
    val host = LocalGlassPopupHost.current
    val key = remember { Any() }
    val currentMode by rememberUpdatedState(current)
    val select by rememberUpdatedState(onPlayMode)
    return remember(host) {
        { anchor ->
            host?.openAt(key, anchor, onDismiss = { host.close(key) }) {
                PlayMode.entries.forEach { mode ->
                    GlassMenuItem(
                        mode.label,
                        { host.close(key); select(mode) },
                        icon = mode.icon,
                        selected = mode == currentMode,
                    )
                }
            }
        }
    }
}

@Composable
internal fun playerButtonGlass(cornerRadius: Dp): GlassStyle =
    playerGlass(LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.IOS, cornerRadius)

@Composable
internal fun playerGlass(liquid: Boolean, cornerRadius: Dp): GlassStyle = if (liquid) {
    GlassStyle(
        cornerRadius = cornerRadius,
        blur = 8.dp,
        tint = Color.White.copy(alpha = .10f),
        saturation = 1.4f,
        contrast = 1.1f,
        lens = true,
        refractionHeight = 14.dp,
        refractionAmount = 18.dp,
        dispersion = true,
        depthEffect = true,
        highlight = Color.White.copy(alpha = .85f),
        highlightWidth = 0.9.dp,
        shadow = 12.dp,
        fallback = Color.White.copy(alpha = .14f),
        seeThrough = true,
    )
} else {
    GlassStyle(
        cornerRadius = cornerRadius,
        blur = 24.dp,
        tint = Color.Black.copy(alpha = .28f),
        saturation = 1.5f,
        highlight = Color.White.copy(alpha = .18f),
        shadow = 10.dp,
        fallback = Color.Black.copy(alpha = .5f),
        seeThrough = true,
    )
}

private val SOURCES = listOf(false to "本地", true to "监听")

internal fun sourceIcon(listening: Boolean) = if (listening) Icons.Rounded.Headphones else Icons.Rounded.PhoneAndroid

@Composable
internal fun SourceSwitch(listening: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    when (LocalStyleSpec.current.switch) {
        SwitchKind.LIQUID -> if (LocalGlasmio.current) GlasmioSourceSwitch(listening, onChange, modifier, LocalPlayerBackdrop.current)
            else LiquidSourceSwitch(listening, onChange, modifier)
        SwitchKind.MATERIAL -> MaterialSourceSwitch(listening, onChange, modifier)
        SwitchKind.COLOROS -> if (couiStyle()) CouiSourceSwitch(SOURCES.map { it.second }, if (listening) 1 else 0, { index -> if ((index == 1) != listening) onChange(index == 1) }, modifier)
            else FlatSourceSwitch(listening, onChange, modifier, segment = 68.dp, height = 36.dp, inset = 3.dp)
        SwitchKind.HYPEROS -> if (miuixStyle()) MiuixScope {
            top.yukonga.miuix.kmp.basic.TabRowWithContour(
                tabs = remember { SOURCES.map { it.second } },
                selectedTabIndex = if (listening) 1 else 0,
                onTabSelected = { if ((it == 1) != listening) onChange(it == 1) },
                modifier = modifier.width(156.dp), minWidth = 62.dp, height = 40.dp,
            )
        } else FlatSourceSwitch(listening, onChange, modifier, segment = 74.dp, height = 40.dp, inset = 4.dp)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MaterialSourceSwitch(listening: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val muted = remember(colors.primary) { mutedAccent(colors.primary) }
    val ink = colors.onBackground
    SingleChoiceSegmentedButtonRow(modifier) {
        SOURCES.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = value == listening,
                onClick = { if (value != listening) onChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index, SOURCES.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = muted.first,
                    activeContentColor = muted.second,
                    activeBorderColor = ink.copy(alpha = .32f),
                    inactiveContainerColor = Color.Transparent,
                    inactiveContentColor = ink.copy(alpha = .72f),
                    inactiveBorderColor = ink.copy(alpha = .32f),
                ),
                label = { Text(label, style = MaterialTheme.typography.labelLarge) },
            )
        }
    }
}

@Composable
private fun FlatSourceSwitch(
    listening: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier,
    segment: Dp,
    height: Dp,
    inset: Dp,
) {
    val density = LocalDensity.current
    val spec: androidx.compose.animation.core.AnimationSpec<Float> =
        if (LocalReduceMotion.current) androidx.compose.animation.core.snap() else spring(dampingRatio = .8f, stiffness = 520f)
    val position by animateFloatAsState(if (listening) 1f else 0f, spec, label = "source-flat")
    val ink = MaterialTheme.colorScheme.onBackground
    val onThumb = Color(0xFF1C1C1E)
    val miuix = miuixStyle()
    val trackShape = if (miuix) SquircleShape(13.dp) else CircleShape
    val thumbShape = if (miuix) SquircleShape(9.dp) else CircleShape
    Box(
        modifier
            .width(segment * 2 + inset * 2)
            .height(height)
            .clip(trackShape)
            .background(Color.White.copy(alpha = .12f))
            .padding(inset),
    ) {
        Box(
            Modifier
                .width(segment)
                .fillMaxHeight()
                .graphicsLayer { translationX = position * with(density) { segment.toPx() } }
                .shadow(2.dp, thumbShape, clip = false)
                .background(Color.White.copy(alpha = .94f), thumbShape),
        )
        SourceSegments(listening, onChange, segment) { value ->
            val on = if (value) position else 1f - position
            androidx.compose.ui.graphics.lerp(ink.copy(alpha = .62f), onThumb, on)
        }
    }
}

@Composable
private fun SourceSegments(listening: Boolean, onChange: (Boolean) -> Unit, segment: Dp, tint: (Boolean) -> Color) {
    Row(Modifier.fillMaxHeight()) {
        SOURCES.forEach { (value, label) ->
            val selected = value == listening
            val color = tint(value)
            Row(
                Modifier
                    .width(segment)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                        onClickLabel = label,
                    ) { if (!selected) onChange(value) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyledIcon(sourceIcon(value), null, Modifier.size(15.dp), tint = color)
                Spacer(Modifier.width(4.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun LiquidSourceSwitch(listening: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val source = LocalPlayerBackdrop.current
    val density = LocalDensity.current
    val segment = 72.dp
    val inset = 3.dp
    val position by animateFloatAsState(
        if (listening) 1f else 0f,
        spring(dampingRatio = .74f, stiffness = 420f),
        label = "source-switch",
    )
    val ink = MaterialTheme.colorScheme.onBackground
    val track = remember {
        GlassStyle(
            cornerRadius = 19.dp,
            blur = 10.dp,
            tint = Color.White.copy(alpha = .06f),
            saturation = 1.6f,
            highlight = Color.White.copy(alpha = .35f),
            fallback = Color.White.copy(alpha = .12f),
            seeThrough = true,
        )
    }
    val lens = remember {
        GlassStyle(
            cornerRadius = 16.dp,
            blur = 2.dp,
            tint = Color.White.copy(alpha = .16f),
            saturation = 1.9f,
            lens = true,
            refractionHeight = 10.dp,
            refractionAmount = 12.dp,
            dispersion = true,
            highlight = Color.White.copy(alpha = .9f),
            shadow = 6.dp,
            fallback = Color.White.copy(alpha = .22f),
            seeThrough = true,
        )
    }
    Box(
        modifier
            .width(segment * 2 + inset * 2)
            .height(38.dp)
            .glass(source, track)
            .padding(inset),
    ) {
        Box(
            Modifier
                .width(segment)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = position * with(density) { segment.toPx() }
                    val travel = 1f - abs(position - .5f) * 2f
                    scaleX = 1f + .12f * travel
                    scaleY = 1f - .06f * travel
                }
                .glass(source, lens),
        )
        SourceSegments(listening, onChange, segment) { value -> ink.copy(alpha = if (value == listening) 1f else .6f) }
    }
}

private fun showsSourceSwitch(state: MainUiState, listening: Boolean): Boolean =
    listening || (state.settings.showSourceSwitch && state.currentTrack?.isOnline != true)

@Composable
private fun SourceRow(listening: Boolean, onListening: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(bottom = 14.dp), contentAlignment = Alignment.Center) {
        SourceSwitch(listening, onListening)
    }
}

@Composable
private fun AccessCard(onGrant: () -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onBackground
    Column(
        modifier.fillMaxWidth().padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        StyledIcon(Icons.Rounded.NotificationsActive, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("需要“通知使用权”", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold), color = ink)
        Spacer(Modifier.height(10.dp))
        Text(
            "Android 只允许有通知使用权的应用读取其他播放器的歌名和进度。Olbyine 只用它同步歌词，不读取任何通知内容。\n在系统页面里打开 Olbyine 的开关，返回后自动生效。",
            style = MaterialTheme.typography.bodyMedium,
            color = ink.copy(alpha = .75f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        PillButton("前往系统设置", onGrant, icon = Icons.Rounded.NotificationsActive)
    }
}

@Composable
private fun PlayerArtwork(
    track: Track,
    size: Dp,
    playing: Boolean,
    shared: SharedArtworkState,
    onTap: () -> Unit,
    direction: Int = 1,
    onLongPress: ((CoverPreviewSource) -> Unit)? = null,
) {
    val reduce = LocalReduceMotion.current
    val scaleState = animateFloatAsState(
        targetValue = if (playing) 1f else .9f,
        animationSpec = spring(dampingRatio = .86f, stiffness = 260f),
        label = "cover-breath",
    )
    shared.scale = scaleState
    val shadowAlpha by animateFloatAsState(if (playing) .55f else .25f, tween(400), label = "cover-shadow")
    val glow = MaterialTheme.colorScheme.primary
    val currentTap by rememberUpdatedState(onTap)
    val currentLongPress by rememberUpdatedState(onLongPress)
    val previewCoordinates = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val previewView = androidx.compose.ui.platform.LocalView.current
    val tilt = rememberTiltGlare(playerFx(com.olbyine.music.data.PlayerFx.COVER_TILT))
    Box(
        Modifier.size(size).onGloballyPositioned { coordinates ->
            val page = shared.pageCoordinates
            if (page != null && page.isAttached && coordinates.isAttached) {
                shared.bounds = page.localBoundingBoxOf(coordinates, clipBounds = false)
            }
        },
    ) {
    AnimatedContent(
        targetState = track,
        contentKey = { it.coverPath ?: it.id },
        transitionSpec = {
            if (reduce) fadeIn(tween(OlbyineTokens.Motion.routeMs)) togetherWith fadeOut(tween(160))
            else (
                fadeIn(tween(OlbyineTokens.Motion.routeMs)) +
                    scaleIn(initialScale = .94f, animationSpec = tween(OlbyineTokens.Motion.routeMs, easing = OlbyineTokens.Motion.easeOut)) +
                    androidx.compose.animation.slideInHorizontally(tween(OlbyineTokens.Motion.routeMs + 60, easing = OlbyineTokens.Motion.easeOut)) { (it * .14f * direction).toInt() }
                ).togetherWith(
                fadeOut(tween(160)) +
                    androidx.compose.animation.slideOutHorizontally(tween(220, easing = OlbyineTokens.Motion.easeOut)) { -(it * .08f * direction).toInt() },
            )
        },
        label = "playing-artwork",
    ) { shown ->
        val motion = LocalMotionArtwork.current
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                    alpha = if (shared.transitioning()) 0f else 1f
                }
                .tiltLayer(tilt)
                .shadow(
                    elevation = 30.dp,
                    shape = RoundedCornerShape(OlbyineTokens.Corner.artwork),
                    ambientColor = glow.copy(alpha = shadowAlpha),
                    spotColor = Color.Black.copy(alpha = shadowAlpha),
                )
                .clip(RoundedCornerShape(OlbyineTokens.Corner.artwork))
                .tiltOverlay(tilt)
                .onGloballyPositioned { previewCoordinates[0] = it }
                .pointerInput(shown.id, onLongPress != null) {
                    detectTapGestures(
                        onTap = { currentTap() },
                        onLongPress = currentLongPress?.let { action ->
                            {
                                previewCoordinates[0]?.coverPreviewOrigin(previewView)?.let { initial ->
                                    action(CoverPreviewSource(initial) { previewCoordinates[0]?.coverPreviewOrigin(previewView) })
                                }
                            }
                        },
                    )
                },
        ) {
            val cover = motion?.cover
            var motionPainted by remember(cover) { mutableStateOf(false) }
            if (cover == null || !motionPainted) {
                TrackArtwork(shown, Modifier.fillMaxSize(), corner = 0.dp, decodeEdge = LARGE_COVER_EDGE)
            }
            if (cover != null) {
                MotionVideo(cover, playing = motion.playing, modifier = Modifier.fillMaxSize()) { painted ->
                    motionPainted = painted
                }
            }
        }
    }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun TrackTitleRow(track: Track, onFavorite: (() -> Unit)?, onComposer: ((String?) -> Unit)? = null, lxFavorites: Set<Long> = emptySet()) {
    var composerPick by remember(track.id) { mutableStateOf<List<String>?>(null) }
    var composerPickTitle by remember(track.id) { mutableStateOf("选择作曲人") }
    var copyMenu by remember(track.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            SongCopyMenu(
                expanded = copyMenu,
                onDismiss = { copyMenu = false },
                title = track.title,
                artist = track.artist,
                album = track.album,
            )
            RevealText(
                track.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxWidth().combinedClickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = { copyMenu = true },
                ),
                textModifier = Modifier.unlessReducedMotion { basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_800) },
            )
            Spacer(Modifier.height(2.dp))
            val artistName = track.artist
            RevealText(
                artistName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = .66f),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onComposer != null && artistName.isNotBlank()) {
                            Modifier.combinedClickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                                onLongClick = { copyMenu = true },
                                onClickLabel = "作曲人主页",
                            ) {
                                val composers = track.composerNames().filter { it.isNotBlank() }.distinct()
                                val artists = track.artist
                                    .split("/", "、", ";", "；", "&", ",", "，", "|", " feat. ", " featuring ")
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .distinct()
                                when {
                                    composers.size > 1 -> {
                                        composerPickTitle = "选择作曲人"
                                        composerPick = composers
                                    }
                                    composers.size == 1 -> onComposer(composers.first())
                                    artists.size > 1 -> {
                                        composerPickTitle = "选择艺术家"
                                        composerPick = artists
                                    }
                                    else -> onComposer(artists.firstOrNull())
                                }
                            }
                        } else Modifier.combinedClickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                            onLongClick = { copyMenu = true },
                        ),
                    ),
                delayMs = 90L,
                textModifier = Modifier.unlessReducedMotion { basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_800) },
            )
        }
        if (onFavorite != null) {
            HeldSlot(playerButton(com.olbyine.music.data.PlayerButtons.FAVORITE)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(10.dp))
                    val openNcm = LocalNeteaseComments.current
                    val openSc = LocalScComments.current
                    val comments: (() -> Unit)? = when {
                        track.id.startsWith("ncm:") -> track.id.removePrefix("ncm:").toLongOrNull()?.let { id -> openNcm?.let { { it(id, track.title) } } }
                        track.id.startsWith("sc:") -> track.id.removePrefix("sc:").toLongOrNull()?.let { id -> openSc?.let { { it(id, track.title) } } }
                        else -> null
                    }
                    if (comments != null) {
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).pressable(pressedScale = .8f, label = "评论", onClick = comments),
                            contentAlignment = Alignment.Center,
                        ) {
                            StyledIcon(Icons.Rounded.ChatBubbleOutline, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onBackground.copy(alpha = .72f))
                        }
                    }
                    val lookup = LocalStreamLikeCount.current
                    val base by androidx.compose.runtime.produceState<Long?>(null, track.id) {
                        value = if (lookup != null && track.isOnline) runCatching { lookup(track) }.getOrNull() else null
                    }
                    val likedAtLoad = remember(track.id, base) { track.favorite }
                    val count = base?.let { it + (if (track.favorite) 1 else 0) - (if (likedAtLoad) 1 else 0) }?.coerceAtLeast(0)
                    val tint = MaterialTheme.colorScheme.onBackground
                    val neteaseLike = LocalNeteaseLike.current
                    val neteaseLiked = track.neteaseSongId?.let { neteaseLike?.isLiked(it) } == true
                    val lxFavFlow = LocalLxFavorites.current
                    val lxFavLive = if (lxFavFlow != null) lxFavFlow.collectAsState().value else lxFavorites
                    val lxFavSet = lxFavLive
                    val lxFavoriteId = com.olbyine.music.data.LxTrackRouting.favoriteId(track.id, track.uri)
                    val lxFavorite = lxFavoriteId?.let { it in lxFavSet } == true
                    HeartWithMenu(
                        track = { track },
                        liked = if (lxFavoriteId != null) lxFavorite else track.favorite || neteaseLiked,
                        onToggle = onFavorite,
                        count = count,
                        likedColor = MaterialTheme.colorScheme.primary,
                        idleColor = tint.copy(alpha = .72f),
                        textColor = tint.copy(alpha = .72f),
                        iconSize = 26.dp,
                        minSize = 46.dp,
                        showQueueActions = false,
                    )
                }
            }
        }
    }

    composerPick?.let { picks ->
        if (onComposer != null) ArtistSelectionDialog(
            artists = picks.map { null to it },
            onDismissRequest = { composerPick = null },
            onSelect = { _, name -> onComposer(name) },
            title = composerPickTitle,
        )
    }
}

internal val LocalWatchMv = androidx.compose.runtime.staticCompositionLocalOf<((Track) -> Unit)?> { null }

internal val LocalStreamLikeCount = androidx.compose.runtime.staticCompositionLocalOf<(suspend (Track) -> Long?)?> { null }

@Composable
internal fun FavoriteButton(favorite: Boolean, onClick: () -> Unit, tint: Color, size: Dp = 46.dp, count: Long? = null, glass: Boolean = false) {
    if (glass && LocalGlasmio.current) {
        // 玻璃垫在下面，不剪掉爱心散开的动画
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().glassPlate(Color.White.copy(alpha = .14f)))
            FavoriteButton(favorite, onClick, tint, size, count)
        }
        return
    }
    PulseHeart(
        liked = favorite,
        onToggle = onClick,
        count = count,
        likedColor = MaterialTheme.colorScheme.primary,
        idleColor = tint.copy(alpha = .72f),
        textColor = tint.copy(alpha = .72f),
        iconSize = 26.dp,
        minSize = size,
    )
}

@Composable
internal fun SeekBar(
    playback: PlaybackState,
    fallbackDuration: Long,
    onSeek: (Long) -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    centerContent: @Composable RowScope.() -> Unit = {},
) {
    val togetherState = LocalListenTogether.current?.state?.collectAsStateWithLifecycle()?.value
    val seekEnabled = togetherState?.room == null
    val duration = playback.durationMs.takeIf { it > 0L } ?: fallbackDuration.coerceAtLeast(0L)
    var dragFraction by remember(playback.currentMediaId) { mutableStateOf<Float?>(null) }
    val clock = rememberPlaybackClock(playback, enabled = dragFraction == null)
    val pendingSeek = playback.pendingSeekMs
    val position: () -> Long = {
        dragFraction?.let { (it * duration).roundToLong() } ?: pendingSeek ?: clock.value
    }
    val shownSecond by remember(duration, pendingSeek, clock) { derivedStateOf { position() / 1_000L } }
    val dragging = dragFraction != null
    val thickness by animateDpAsState(if (dragging) 10.dp else 5.dp, spring(dampingRatio = .7f, stiffness = 700f), label = "seek-thickness")
    val currentSeek by rememberUpdatedState(onSeek)
    val currentDuration by rememberUpdatedState(duration)
    val shownMs = shownSecond * 1_000L
    val haptics = rememberHaptics()
    val elastic = playerFx(com.olbyine.music.data.PlayerFx.ELASTIC_SEEK)
    var stretch by remember { mutableFloatStateOf(0f) }
    var stretchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val taps = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(seekEnabled) {
        if (!seekEnabled) { dragFraction = null; stretchJob?.cancel(); stretch = 0f }
    }
    val stretchLimit = with(LocalDensity.current) { 34.dp.toPx() }
    val springBack: () -> Unit = {
        val from = stretch
        stretchJob?.cancel()
        stretchJob = if (from == 0f) null else scope.launch {
            androidx.compose.animation.core.animate(from, 0f, animationSpec = spring(dampingRatio = .42f, stiffness = 420f)) { value, _ ->
                stretch = value
            }
        }
    }
    fun pull(x: Float, width: Int) {
        if (!elastic) return
        val over = when {
            x < 0f -> x
            x > width -> x - width
            else -> 0f
        }
        stretchJob?.cancel()
        stretch = rubberband(over, stretchLimit)
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .excludeFromSheetGestures()
                .semantics {
                    contentDescription = "播放进度"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        if (duration > 0L) (shownMs.toFloat() / duration).coerceIn(0f, 1f) else 0f, 0f..1f,
                    )
                    if (seekEnabled) setProgress { value ->
                        currentSeek((value.coerceIn(0f, 1f) * currentDuration).roundToLong()); true
                    } else disabled()
                }
                .dpadAdjust(duration > 0L && seekEnabled) { step ->
                    currentSeek((shownMs + step * 10_000L).coerceIn(0L, currentDuration))
                }
                .pointerInput(duration > 0L, seekEnabled) {
                    if (duration <= 0L || !seekEnabled) return@pointerInput
                    detectTapGestures { offset ->
                        haptics.click(com.olbyine.music.data.HapticArea.SEEK)
                        taps.intValue++
                        currentSeek(((offset.x / size.width).coerceIn(0f, 1f) * currentDuration).roundToLong())
                    }
                }
                .pointerInput(duration > 0L, seekEnabled) {
                    if (duration <= 0L || !seekEnabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            haptics.light(com.olbyine.music.data.HapticArea.SEEK)
                            dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            pull(change.position.x, size.width)
                            val next = (change.position.x / size.width).coerceIn(0f, 1f)
                            val previous = dragFraction
                            if (previous != null && ((previous * 10).toInt() != (next * 10).toInt() || (next == 0f || next == 1f) && previous != next)) {
                                haptics.tick(com.olbyine.music.data.HapticArea.SEEK)
                            }
                            dragFraction = next
                        },
                        onDragEnd = {
                            haptics.click(com.olbyine.music.data.HapticArea.SEEK)
                            dragFraction?.let { currentSeek((it * currentDuration).roundToLong()) }
                            dragFraction = null
                            springBack()
                        },
                        onDragCancel = {
                            dragFraction = null
                            springBack()
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (miuixStyle() || (couiStyle() && android.os.Build.VERSION.SDK_INT >= 33)) {
                VendorSeekTrack(
                    position, duration, { stretch }, stretchLimit, thickness, dragging, contentColor,
                    playing = playback.isPlaying, pulse = playback.currentMediaId to taps.intValue,
                )
            } else Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val fraction = if (duration > 0L) (position().toFloat() / duration).coerceIn(0f, 1f) else 0f
                val pulled = stretch
                val thin = 1f - .35f * (abs(pulled) / stretchLimit).coerceIn(0f, 1f)
                val bar = (thickness.toPx() * thin).coerceIn(1f, size.height)
                val top = (size.height - bar) / 2f
                val radius = CornerRadius(bar / 2f)
                val left = minOf(pulled, 0f)
                val width = size.width + abs(pulled)
                drawRoundRect(color = contentColor.copy(alpha = .18f), topLeft = Offset(left, top), size = Size(width, bar), cornerRadius = radius)
                drawRoundRect(
                    color = contentColor.copy(alpha = if (dragging) 1f else .92f),
                    topLeft = Offset(left, top),
                    size = Size(width * fraction, bar),
                    cornerRadius = radius,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
            val timeColor = contentColor.copy(alpha = if (dragging) .95f else .6f)
            val remaining = (duration - shownMs).coerceAtLeast(0L)
            RollingTime(formatDuration(shownMs), shownMs, timeStyle, timeColor, Modifier.width(64.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                centerContent()
            }
            RollingTime("-" + formatDuration(remaining), remaining, timeStyle, timeColor, Modifier.width(64.dp), alignEnd = true)
        }
    }
}

/** 沿用外层的拖动、点按、弹性拉伸及一起听锁定，轨道只负责显示。 */
@Composable
private fun VendorSeekTrack(
    position: () -> Long, duration: Long, stretch: () -> Float, limit: Float,
    thickness: Dp, dragging: Boolean, ink: Color,
    playing: Boolean, pulse: Any?,
) {
    val now by rememberUpdatedState(position)
    // 半个子像素以内的进度变化无需让整条轨道每帧重组。
    val steps = remember { mutableIntStateOf(4096) }
    val fraction by remember(duration) {
        derivedStateOf {
            val n = steps.intValue
            if (duration <= 0L) 0f else (now().toDouble() / duration * n).roundToInt().coerceIn(0, n).toFloat() / n
        }
    }
    val rail = Modifier.fillMaxWidth().graphicsLayer {
        val pulled = stretch()
        transformOrigin = TransformOrigin(if (pulled < 0f) 1f else 0f, .5f)
        scaleX = 1f + abs(pulled) / size.width.coerceAtLeast(1f)
        scaleY = 1f - .35f * (abs(pulled) / limit).coerceIn(0f, 1f)
    }.onSizeChanged { steps.intValue = (it.width * 4).coerceAtLeast(1) }.clearAndSetSemantics { }
    val color = ink.copy(alpha = if (dragging) 1f else .92f)
    val trackColor = ink.copy(alpha = .18f)
    if (miuixStyle()) {
        top.yukonga.miuix.kmp.basic.LinearProgressIndicator(
            modifier = rail, progress = fraction, height = thickness,
            colors = top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults.progressIndicatorColors(
                foregroundColor = color, backgroundColor = trackColor,
            ),
        )
    } else if (android.os.Build.VERSION.SDK_INT >= 33) {
        // ColorOS 17 的脉冲光效：播放时进度头后面拖一道光，切歌或轻点时先收起再重新亮开；拖动时光跟着手指
        var resting by remember { mutableStateOf(false) }
        val first = remember { booleanArrayOf(true) }
        LaunchedEffect(pulse) {
            if (first[0]) { first[0] = false; return@LaunchedEffect }
            resting = true
            delay(160)
            resting = false
        }
        val follow = animateFloatAsState(if (dragging) 1f else 0f, spring(dampingRatio = 1f, stiffness = 300f), label = "seek-follow-light")
        com.itos.coui.progressbar.ProgressBar(
            modifier = rail.drawWithContent {
                drawContent()
                val strength = follow.value
                if (strength > .004f) {
                    val head = Offset(size.width * fraction, size.height / 2f)
                    val reach = 46.dp.toPx()
                    val halo = Brush.radialGradient(
                        0f to ink.copy(alpha = .34f * strength), .35f to ink.copy(alpha = .13f * strength), 1f to Color.Transparent,
                        center = head, radius = reach,
                    )
                    drawCircle(halo, reach, head)
                }
            },
            progress = fraction, playing = playing && !dragging && !resting, showConicLight = true, thickness = thickness,
            color = color, trackColor = trackColor,
        )
    }
}

@Composable
internal fun TransportControls(
    playback: PlaybackState,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onModeButton: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
    glass: Boolean = false,
    modeEnabled: Boolean = true,
    playSize: Dp = 76.dp,
    trailing: @Composable () -> Unit = { Spacer(Modifier.size(46.dp)) },
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val kind = LocalStyleSpec.current.transport
    val togetherState = LocalListenTogether.current?.state?.collectAsStateWithLifecycle()?.value
    val roomLocked = togetherState?.room != null
    val showPrev = !roomLocked && playerButton(com.olbyine.music.data.PlayerButtons.PREVIOUS)
    val showPlay = playerButton(com.olbyine.music.data.PlayerButtons.PLAY)
    val showNext = !roomLocked && playerButton(com.olbyine.music.data.PlayerButtons.NEXT)
    val showMode = modeEnabled && playerButton(com.olbyine.music.data.PlayerButtons.MODE)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeldSlot(showMode) { ModeButton(playback.playMode(), glass, onModeButton) }
        if (glass && kind == TransportKind.GLYPHS && showPrev && showPlay && showNext) {
            TransportCapsule(playback, onToggle, onPrevious, onNext, height = playSize * .92f)
        } else {
            HeldSlot(showPrev) {
                GlyphButton(Icons.Rounded.FastRewind, "上一首", onPrevious, size = playSize * .82f, iconSize = playSize * .52f, tint = ink)
            }
            HeldSlot(showPlay) {
                if (kind == TransportKind.GLYPHS) {
                    GlyphButton(
                        icon = null,
                        description = if (playback.isPlaying) "暂停" else "播放",
                        onClick = onToggle,
                        size = playSize,
                        iconSize = playSize * .66f,
                        tint = ink,
                    ) {
                        PlayPauseGlyph(playback, playSize * .7f, ink)
                    }
                } else {
                    SolidPlayButton(kind, playback, onToggle, playSize)
                }
            }
            HeldSlot(showNext) {
                GlyphButton(Icons.Rounded.FastForward, "下一首", onNext, size = playSize * .82f, iconSize = playSize * .52f, tint = ink)
            }
        }
        trailing()
    }
}

internal fun mutedAccent(accent: Color): Pair<Color, Color> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    val container = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], minOf(hsv[1] * .55f, .30f), .70f)))
    val content = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], minOf(hsv[1] * .25f, .14f), 1f)))
    return container.copy(alpha = .34f) to content
}

@Composable
private fun SolidPlayButton(kind: TransportKind, playback: PlaybackState, onToggle: () -> Unit, size: Dp) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val shape = if (kind == TransportKind.TONAL_SQUARE) RoundedCornerShape(size * .34f) else CircleShape
    val muted = remember(colors.primary) { mutedAccent(colors.primary) }
    // 浅色底（浅色模式的全屏封面页）上白色圆钮看不清，换成深色圆钮白色图标
    val lightPage = colors.background.luminance() > .5f
    val container = when (kind) {
        TransportKind.TONAL_SQUARE -> muted.first
        TransportKind.ACCENT_CIRCLE -> colors.primary
        else -> if (lightPage) colors.onBackground else Color.White
    }
    val content = when (kind) {
        TransportKind.TONAL_SQUARE -> muted.second
        TransportKind.ACCENT_CIRCLE -> colors.onPrimary
        else -> if (lightPage) Color.White else Color.Black
    }
    val description = if (playback.isPlaying) "暂停" else "播放"
    if (miuixStyle() || couiStyle()) {
        VendorPlayerButton(description, size * .96f, onToggle, Modifier.shadow(10.dp, CircleShape, clip = false), container) {
            PlayPauseGlyph(playback, size * .5f, content)
        }
        return
    }
    Box(
        Modifier
            .size(width = if (kind == TransportKind.TONAL_SQUARE) size * 1.18f else size * .96f, height = size * .96f)
            .graphicsLayer {
                val scale = 1f - .1f * press.value
                scaleX = scale
                scaleY = scale
            }
            .shadow(if (kind == TransportKind.TONAL_SQUARE) 0.dp else 12.dp, shape)
            .clip(shape)
            .background(container)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = description,
                role = Role.Button,
                onClick = onToggle,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PlayPauseGlyph(playback, size * .5f, content)
    }
}

@Composable
private fun PlayPauseGlyph(playback: PlaybackState, size: Dp, tint: Color) {
    if (playback.isBuffering) {
        OlbyineSpinner(Modifier.size(size * .5f), color = tint, strokeWidth = 2.5.dp)
    } else {
        AnimatedContent(
            targetState = playback.isPlaying,
            transitionSpec = {
                (fadeIn(tween(160, easing = OlbyineTokens.Motion.easeOut)) +
                    scaleIn(initialScale = .8f, animationSpec = appleSpring(response = .22f)))
                    .togetherWith(fadeOut(tween(90)) + scaleOut(targetScale = .6f, animationSpec = tween(120, easing = OlbyineTokens.Motion.easeOut)))
            },
            label = "play-state",
        ) { isPlaying ->
            StyledIcon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(size).then(morphBlur()), tint = tint)
        }
    }
}

@Composable
private fun TransportCapsule(
    playback: PlaybackState,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    height: Dp,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val source = LocalPlayerBackdrop.current
    val previous = remember { MutableInteractionSource() }
    val play = remember { MutableInteractionSource() }
    val next = remember { MutableInteractionSource() }
    val pressPrevious = rememberPressProgress(previous)
    val pressPlay = rememberPressProgress(play)
    val pressNext = rememberPressProgress(next)
    val lift = remember { derivedStateOf { maxOf(pressPrevious.value, pressPlay.value, pressNext.value) } }
    val style = playerButtonGlass(height / 2)
    val dynamics = remember { GlassDynamics(lensProgress = { 1f + .5f * lift.value }) }
    Row(
        Modifier
            .height(height)
            .graphicsLayer {
                val s = 1f + .035f * lift.value
                scaleX = s
                scaleY = s
            }
            .glass(source, style, dynamics = dynamics)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CapsuleGlyph(previous, "上一首", onPrevious, width = height * .78f, height = height) {
            StyledIcon(Icons.Rounded.FastRewind, null, Modifier.size(height * .42f), tint = ink)
        }
        CapsuleGlyph(play, if (playback.isPlaying) "暂停" else "播放", onToggle, width = height * .96f, height = height) {
            PlayPauseGlyph(playback, height * .56f, ink)
        }
        CapsuleGlyph(next, "下一首", onNext, width = height * .78f, height = height) {
            StyledIcon(Icons.Rounded.FastForward, null, Modifier.size(height * .42f), tint = ink)
        }
    }
}

@Composable
private fun CapsuleGlyph(
    interaction: MutableInteractionSource,
    description: String,
    onClick: () -> Unit,
    width: Dp,
    height: Dp,
    content: @Composable () -> Unit,
) {
    val press = rememberPressProgress(interaction)
    Box(
        Modifier
            .width(width)
            .height(height)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = description,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(minOf(width, height) * .82f)
                .graphicsLayer {
                    val glow = press.value.coerceIn(0f, 1f)
                    alpha = glow
                    val s = .7f + .3f * glow
                    scaleX = s
                    scaleY = s
                }
                .background(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(Color.White.copy(alpha = .22f), Color.White.copy(alpha = 0f)),
                    ),
                    CircleShape,
                ),
        )
        Box(
            Modifier.graphicsLayer {
                val scale = 1f - .14f * press.value
                scaleX = scale
                scaleY = scale
            },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
private fun ModeButton(
    mode: PlayMode,
    glass: Boolean,
    onOpen: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val accent = MaterialTheme.colorScheme.primary
    val active = mode != PlayMode.SEQUENTIAL
    val tint by animateColorAsState(if (active) accent else ink.copy(alpha = .62f), label = "mode-tint")
    var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val face: @Composable () -> Unit = {
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                (fadeIn(tween(160, easing = OlbyineTokens.Motion.easeOut)) +
                    scaleIn(initialScale = .8f, animationSpec = appleSpring(response = .22f)))
                    .togetherWith(fadeOut(tween(100)))
            },
            label = "mode-icon",
        ) { current ->
            StyledIcon(current.icon, null, Modifier.size(23.dp).then(morphBlur()), tint = tint)
        }
    }
    if (miuixStyle() || couiStyle()) {
        VendorPlayerButton("播放模式：${mode.label}", 46.dp, { coords?.let(onOpen) },
            Modifier.onGloballyPositioned { coords = it }, content = face)
        return
    }
    if (glass && LocalGlasmio.current) {
        GlasmioPressable(
            onClick = { coords?.let(onOpen) },
            modifier = Modifier.size(46.dp).onGloballyPositioned { coords = it },
            source = LocalPlayerBackdrop.current,
            label = "播放模式：${mode.label}",
            fill = Color.White.copy(alpha = .14f),
            circle = true,
        ) { face() }
        return
    }
    Box(
        Modifier
            .size(46.dp)
            .onGloballyPositioned { coords = it }
            .then(if (glass) Modifier.glass(LocalPlayerBackdrop.current, playerButtonGlass(23.dp)) else Modifier)
            .clip(CircleShape)
            .pressable(label = "播放模式：${mode.label}") { coords?.let(onOpen) },
        contentAlignment = Alignment.Center,
    ) { face() }
}

@Composable
internal fun SideGlyph(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    glass: Boolean,
    enabled: Boolean = true,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    if (miuixStyle() || couiStyle()) {
        VendorPlayerButton(description, 46.dp, onClick, enabled = enabled) {
            StyledIcon(icon, null, Modifier.size(23.dp), tint = ink.copy(alpha = if (enabled) .62f else .3f))
        }
        return
    }
    if (glass && LocalGlasmio.current) {
        GlasmioPressable(
            onClick = onClick,
            modifier = Modifier.size(46.dp),
            source = LocalPlayerBackdrop.current,
            enabled = enabled,
            fill = Color.White.copy(alpha = .14f),
            circle = true,
        ) { StyledIcon(icon, description, Modifier.size(23.dp), tint = ink.copy(alpha = if (enabled) .62f else .3f)) }
        return
    }
    Box(
        Modifier
            .size(46.dp)
            .then(if (glass) Modifier.glass(LocalPlayerBackdrop.current, playerButtonGlass(23.dp)) else Modifier)
            .clip(CircleShape)
            .pressable(label = description, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        StyledIcon(icon, description, Modifier.size(23.dp), tint = ink.copy(alpha = if (enabled) .62f else .3f))
    }
}

@Composable
private fun GlyphButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    description: String,
    onClick: () -> Unit,
    size: Dp,
    iconSize: Dp,
    tint: Color,
    content: (@Composable () -> Unit)? = null,
) {
    if (miuixStyle() || couiStyle()) {
        VendorPlayerButton(description, size, onClick) {
            if (content != null) content()
            else if (icon != null) StyledIcon(icon, null, Modifier.size(iconSize), tint = tint)
        }
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    Box(
        Modifier
            .size(size)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = description,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val halo = press.value.coerceIn(0f, 1f)
                    alpha = halo
                    scaleX = .72f + .28f * halo
                    scaleY = .72f + .28f * halo
                }
                .clip(CircleShape)
                .background(tint.copy(alpha = .14f)),
        )
        Box(
            Modifier.graphicsLayer {
                val scale = 1f - .16f * press.value
                scaleX = scale
                scaleY = scale
            },
            contentAlignment = Alignment.Center,
        ) {
            if (content != null) content()
            else if (icon != null) StyledIcon(icon, null, Modifier.size(iconSize), tint = tint)
        }
    }
}

@Composable
private fun HeldSlot(visible: Boolean, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content = { Row { content() } }) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(placeable.width, placeable.height) {
            if (visible) placeable.place(0, 0)
        }
    }
}

@Composable
private fun UtilityRow(
    listening: Boolean,
    queueSize: Int,
    onQueue: () -> Unit,
    onListening: (Boolean) -> Unit,
    onOpenExternalApp: () -> Unit,
    transition: com.olbyine.music.data.TransitionMode,
    transitionBlocked: Boolean,
    onTransition: (com.olbyine.music.data.TransitionMode) -> Unit,
    menu: @Composable () -> Unit,
    showSource: Boolean = true,
    glass: Boolean = false,
) {
    val togetherState = LocalListenTogether.current?.state?.collectAsStateWithLifecycle()?.value
    val togetherRoom = togetherState?.room
    val ink = MaterialTheme.colorScheme.onBackground.copy(alpha = .72f)
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeldSlot(playerButton(com.olbyine.music.data.PlayerButtons.MENU)) { menu() }
        HeldSlot(!listening && playerButton(com.olbyine.music.data.PlayerButtons.TRANSITION)) {
            TransitionButton(transition, transitionBlocked, onTransition, ink, glass)
        }
        if (showSource) {
            HeldSlot(true) { SourceSwitch(listening, onListening) }
        }
        if (listening) {
            GhostIconButton(Icons.AutoMirrored.Rounded.OpenInNew, "打开播放器", onOpenExternalApp, size = 46.dp, iconSize = 22.dp, tint = ink, glass = glass)
        } else {
            HeldSlot(playerButton(com.olbyine.music.data.PlayerButtons.QUEUE)) {
                GhostIconButton(Icons.AutoMirrored.Rounded.QueueMusic, if (togetherRoom != null) "一起听待播队列，${togetherRoom.playback?.waitSongCount ?: 0} 首" else "播放队列，$queueSize 首", onQueue, size = 46.dp, iconSize = 24.dp, tint = ink, enabled = togetherRoom != null || queueSize > 0, glass = glass)
            }
        }
    }
}

@Composable
private fun TransitionButton(
    mode: com.olbyine.music.data.TransitionMode,
    blocked: Boolean,
    onSelect: (com.olbyine.music.data.TransitionMode) -> Unit,
    ink: Color,
    glass: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val active = mode != com.olbyine.music.data.TransitionMode.OFF && !blocked
    Box {
        if (miuixStyle() || couiStyle()) {
            VendorPlayerButton("歌曲过渡：${mode.label}", 46.dp, { open = true }) {
                StyledIcon(Icons.Rounded.AllInclusive, null, Modifier.size(24.dp), tint = if (active) MaterialTheme.colorScheme.primary else ink)
            }
        } else if (glass && LocalGlasmio.current) GlasmioPressable(
            onClick = { open = true },
            modifier = Modifier.size(46.dp),
            source = LocalPlayerBackdrop.current,
            fill = Color.White.copy(alpha = .14f),
            circle = true,
        ) {
            StyledIcon(
                Icons.Rounded.AllInclusive,
                "歌曲过渡：${mode.label}",
                Modifier.size(24.dp),
                tint = if (active) MaterialTheme.colorScheme.primary else ink,
            )
        } else Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(if (active) MaterialTheme.colorScheme.onBackground.copy(alpha = .14f) else Color.Transparent)
                .pressable(label = "歌曲过渡") { open = true },
            contentAlignment = Alignment.Center,
        ) {
            StyledIcon(
                Icons.Rounded.AllInclusive,
                "歌曲过渡：${mode.label}",
                Modifier.size(24.dp),
                tint = if (active) MaterialTheme.colorScheme.onBackground else ink,
            )
        }
        OlbyineDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            com.olbyine.music.data.TransitionMode.entries.forEach { option ->
                GlassMenuItem(
                    option.label,
                    {
                        open = false
                        haptics.tick(com.olbyine.music.data.HapticArea.MENUS)
                        onSelect(option)
                    },
                    icon = when (option) {
                        com.olbyine.music.data.TransitionMode.OFF -> Icons.Rounded.Block
                        com.olbyine.music.data.TransitionMode.CROSSFADE -> Icons.Rounded.SwapHoriz
                        com.olbyine.music.data.TransitionMode.AUTOMIX -> Icons.Rounded.AllInclusive
                    },
                    selected = option == mode,
                )
            }
            if (blocked) {
                Text(
                    "USB 独占驱动开启时不能过渡",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(
    queue: List<Track>,
    playback: PlaybackState,
    onDismiss: () -> Unit,
    onPlay: (Int) -> Unit,
    artworkColors: List<Int> = emptyList(),
) {
    val coverInk = coverSecondaryInk(artworkColors) ?: MaterialTheme.colorScheme.primary
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val currentIndex = playback.currentIndex
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("播放队列", style = MaterialTheme.typography.headlineSmall)
                Text(
                    buildString {
                        append("${queue.size} 首 · ${formatTotalDuration(queue.sumOf { it.durationMs })}")
                        if (playback.shuffleEnabled) append(" · 随机")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = coverInk,
                )
            }
        }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0))
        LocatableList(listState, if (currentIndex in queue.indices) currentIndex else -1, 0.dp, Modifier.fillMaxWidth()) {
        LazyColumn(
            overscrollEffect = pageOverscroll(),
            state = listState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 600.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        ) {
            itemsIndexed(queue, key = { index, track -> "${track.id}-$index" }) { index, track ->
                val current = index == currentIndex
                LibraryListRow(Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (current) MaterialTheme.colorScheme.primary.copy(alpha = .1f) else Color.Transparent)
                        .clickable { onPlay(index) }, PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                        if (current) {
                            EqualizerBars(playback.isPlaying, MaterialTheme.colorScheme.primary, Modifier.size(14.dp))
                        } else {
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (index < currentIndex) .5f else 1f),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    TrackArtwork(track, Modifier.size(44.dp), OlbyineTokens.Corner.thumb)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = libraryTitleStyle(),
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            track.artist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = librarySummaryStyle(),
                            color = coverInk,
                        )
                    }
                    Text(
                        formatDuration(track.durationMs),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = coverInk,
                    )
                }
            }
        }
        }
    }
}

internal fun coverSecondaryInk(colors: List<Int>): androidx.compose.ui.graphics.Color? {
    if (colors.isEmpty()) return null
    var sumR = 0f
    var sumG = 0f
    var sumB = 0f
    colors.forEach { argb ->
        sumR += android.graphics.Color.red(argb) / 255f
        sumG += android.graphics.Color.green(argb) / 255f
        sumB += android.graphics.Color.blue(argb) / 255f
    }
    val count = colors.size.toFloat()
    val luminance = 0.299f * (sumR / count) + 0.587f * (sumG / count) + 0.114f * (sumB / count)
    return if (luminance > 0.5f) {
        androidx.compose.ui.graphics.Color(0f, 0f, 0f, 0.92f)
    } else {
        androidx.compose.ui.graphics.Color(1f, 1f, 1f, 0.96f)
    }
}

/**
 * 全屏封面播放页：封面铺满上半屏（延伸到状态栏下方），底部用 alpha 渐变融进播放页原有的流光背景，
 * 标题、进度条、播放按钮和工具栏沿用播放器自己的组件，所以按钮风格、玻璃效果、特效开关都保持不变。
 */
@Composable
private fun FullCoverPlayerBody(
    state: MainUiState,
    track: Track,
    lyrics: LyricsDocument,
    listening: ListeningInfo?,
    shared: SharedArtworkState,
    pageActive: Boolean,
    topExtra: (@Composable () -> Unit)?,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLyrics: () -> Unit,
    onFavorite: () -> Unit,
    onComposer: (String?) -> Unit,
    onModeButton: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit,
    onRevealInLibrary: () -> Unit,
    onQueue: () -> Unit,
    onListening: (Boolean) -> Unit,
    onOpenExternalApp: () -> Unit,
    onTransition: (com.olbyine.music.data.TransitionMode) -> Unit,
    menu: @Composable () -> Unit,
    onCoverLongPress: ((CoverPreviewSource) -> Unit)? = null,
    wideCover: Boolean = false,
) {
    val showPreview = state.settings.showLyricPreview && !LocalAppLayout.current.splitPlayer
    val glass = state.settings.playerGlassButtons && LocalStyleSpec.current.style != com.olbyine.music.data.UiStyle.MATERIAL
    androidx.compose.runtime.DisposableEffect(shared) {
        // 展开/收起动画里，封面从迷你条的圆角过渡到直角
        shared.fullCornerPx = 0f
        onDispose { shared.fullCornerPx = null }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPlayerPageActive provides pageActive) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val coverGlass = rememberGlassLayer()
        val sampled by androidx.compose.runtime.produceState(cachedCoverEdges(track), track.coverPath, track.artworkUrl, track.id) {
            value = runCatching { coverEdges(context, track) }.getOrNull()
        }
        val motion = LocalMotionArtwork.current
        // 优先用竖版动态封面（完整显示），其次方形动态封面，最后静态封面
        val video = motion?.tall ?: motion?.cover
        val tallVideo = motion?.tall != null
        // 深浅色模式都用同一套：封面底边取色压成的深色底（保留封面的色相，不是纯黑），白色文字
        // 动态封面播放时跟着画面变色
        var live by remember(video) { mutableStateOf<CoverEdges?>(null) }
        val tones = rememberCoverTones(live ?: sampled, live != null)
        val blurredBack = android.os.Build.VERSION.SDK_INT >= 31
        BoxWithConstraints(
            if (wideCover) Modifier.fillMaxSize()
            else Modifier.fillMaxSize().drawBehind { drawRect(tones.base.value) }.then(if (blurredBack) Modifier else Modifier.coverAmbience(tones, live != null)),
        ) {
            // 页面背景：同一张封面放大、重度模糊后压暗（像网易云那样），封面边缘渐隐后直接融进它，
            // 没有纯色色块和硬边；Android 12 以下不支持模糊，只有从封面取的颜色和柔光
            if (!wideCover && blurredBack) Box(Modifier.fillMaxSize().glassLayer(coverGlass).sharedRaster(coverGlass).drawBehind { drawRect(tones.base.value) }) {
                TrackArtwork(
                    track,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { scaleX = 1.35f; scaleY = 1.35f }
                        .blur(80.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Rectangle),
                    corner = 0.dp,
                    decodeEdge = LARGE_COVER_EDGE,
                )
                // 有动态封面时底层的静态封面已经和画面对不上，颜色盖厚一点，主要看跟着画面变的颜色
                Box(Modifier.fillMaxSize().coverAmbience(tones, live != null))
            }
            // 静态封面：铺满上方约 60%（比例不够时向两侧裁切），底部渐变成从封面底边取色的纯色底
            // 动态封面：按视频比例铺满屏幕宽度、从屏幕最顶上（状态栏后面）开始，不缩小也不裁两边；
            // 下缘从标题上方一段开始柔和地渐变到底色（先量出下方标题+控件的实际高度来算）
            var videoAspect by remember(video) { mutableStateOf<Float?>(null) }
            var controlsPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
            val controlsHeight = with(LocalDensity.current) { controlsPx.toDp() }
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val aspect = videoAspect ?: if (tallVideo) .75f else 1f
            // 标题区顶边（按实际量出的高度，单位 dp，不同分辨率、DPI 的屏幕自动适配）
            val controlsTop = if (controlsPx > 0) maxHeight - navBottom - controlsHeight else maxHeight * .55f
            if (wideCover && controlsPx > 0) {
                val topPx = with(LocalDensity.current) { controlsTop.toPx() }
                androidx.compose.runtime.SideEffect { shared.wideControlsTop = topPx }
            }
            val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            // 静态封面按原比例（正方形）铺满宽度、完整显示不裁切：底边尽量落在标题下方 72dp，
            // 屏幕高时整体往下放（最多放到顶栏下方），上方露出的部分是底色，封面上缘柔和地融进去
            val coverHeight = if (video != null) (maxWidth / aspect).coerceAtMost(maxHeight) else maxWidth
            val coverTop = if (video != null) 0.dp else (controlsTop + 72.dp - coverHeight).coerceIn(0.dp, statusTop + 72.dp)
            // 下缘渐隐（含渐进模糊）带的高度：按设置里的比例，平滑曲线渐隐，两头都没有起止线
            val coverFade = coverHeight * state.settings.fullCoverBottomFade
            if (!wideCover) FullBleedArtwork(
                video = video,
                bottomFade = coverFade,
                top = coverTop,
                topFade = state.settings.fullCoverTopFadeDp.dp,
                onVideoAspect = { videoAspect = it },
                onFrameEdges = { live = it },
                videoPlaying = motion?.playing == true,
                track = track,
                height = coverHeight,
                playing = state.playback.isPlaying,
                shared = shared,
                onTap = onLyrics,
                direction = rememberSkipDirection(state.playback.currentIndex, state.playback.mediaItemCount),
                onLongPress = onCoverLongPress,
            )
            androidx.compose.runtime.CompositionLocalProvider(
                LocalPlayerBackdrop provides (coverGlass.takeIf { !wideCover } ?: LocalPlayerBackdrop.current),
                LocalGlassSource provides (coverGlass.takeIf { !wideCover } ?: LocalGlassSource.current),
            ) {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                PlayerTopBar(
                    eyebrow = when {
                        listening != null -> "正在监听" + (listening.appName?.let { " · $it" } ?: "")
                        else -> "正在播放"
                    },
                    title = track.album.takeIf(String::isNotBlank) ?: if (listening == null) "本地音乐" else "",
                )
                ListenTogetherPlayerStrip()
                if (topExtra != null) {
                    Box(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp), contentAlignment = Alignment.Center) { topExtra() }
                }
            }
            Column(
                Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(1f))
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { controlsPx = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrackTitleRow(track, if (listening == null) onFavorite else null, if (listening == null) onComposer else null, state.lxFavorites)
                    Spacer(Modifier.height(14.dp))
                    SeekBar(
                        playback = state.playback,
                        fallbackDuration = track.durationMs,
                        onSeek = onSeek,
                    ) { PlaybackBadges(state, track, listening) }
                    Spacer(Modifier.height(6.dp))
                    TransportControls(
                        playback = state.playback,
                        glass = glass,
                        onToggle = onTogglePlay,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onModeButton = onModeButton,
                        modeEnabled = listening == null,
                        trailing = {
                            HeldSlot(playerButton(com.olbyine.music.data.PlayerButtons.FOLDER)) {
                                SideGlyph(Icons.Rounded.FolderOpen, "在文件夹中显示", onRevealInLibrary, glass, enabled = listening == null)
                            }
                        },
                    )
                    AnimatedVisibility(
                        visible = showPreview,
                        enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                        exit = fadeOut(tween(130)) + shrinkVertically(tween(180)),
                    ) {
                        if (listening != null && lyrics.lines.isEmpty()) {
                            Box(Modifier.fillMaxWidth().height(62.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    if (listening.searching) "正在匹配歌词…" else listening.message ?: "暂无歌词",
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = .55f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            PlayerLyricPreview(
                                document = lyrics,
                                trackId = track.id,
                                playback = state.playback,
                                offsetMs = state.settings.lyricOffsetMs,
                                active = pageActive,
                                onOpen = onLyrics,
                                showTranslation = state.settings.lyricTranslation,
                            )
                        }
                    }
                    UtilityRow(
                        listening = listening != null,
                        queueSize = state.queue.size,
                        onQueue = onQueue,
                        onListening = onListening,
                        onOpenExternalApp = onOpenExternalApp,
                        transition = state.settings.transitionMode,
                        transitionBlocked = state.settings.usbDirectDriver,
                        onTransition = onTransition,
                        menu = menu,
                        showSource = showsSourceSwitch(state, listening != null),
                        glass = glass,
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
            }
        }
    }
}

private val FULL_COVER_BLUR = 28.dp

/** 封面边缘渐隐用的平滑曲线（smootherstep，位置 0..1 → 0..1）：起点和终点的变化率都是 0，看不出从哪开始、到哪结束。 */
internal val FULL_COVER_SMOOTH_CURVE = (0..10).map { i ->
    val t = i / 10f
    t to t * t * t * (t * (t * 6f - 15f) + 10f)
}

/** 渐进模糊的曲线，约为 t^1.6，比颜色稍早一点糊起来，让颜色盖上去时边缘已经是软的。 */
private val FULL_COVER_BLUR_CURVE = listOf(0f to 0f, .2f to .08f, .4f to .23f, .6f to .44f, .8f to .7f, 1f to 1f)

/** 封面底部渐变（以及渐进模糊）开始的位置，占封面高度的比例。 */
private fun fullCoverFadeStart(fadePx: Float?, height: Float): Float =
    fadePx?.let { (1f - it / height).coerceIn(.4f, .97f) } ?: .45f

/** 铺满宽度的封面：上缘压暗保证顶栏可读，下缘渐隐到透明，播放时画面轻微推近（保留原播放器“呼吸”的感觉）。 */
@Composable
private fun FullBleedArtwork(
    video: String?,
    /** 底部渐隐（和渐进模糊）带的高度；null 时从封面 45% 处开始 */
    bottomFade: Dp? = null,
    /** 封面离屏幕顶端的距离；大于 0 时上缘也渐隐进底色 */
    top: Dp = 0.dp,
    /** 上缘渐隐的高度 */
    topFade: Dp = 44.dp,
    onVideoAspect: (Float) -> Unit,
    onFrameEdges: (CoverEdges) -> Unit = {},
    videoPlaying: Boolean,
    track: Track,
    height: Dp,
    playing: Boolean,
    shared: SharedArtworkState,
    onTap: () -> Unit,
    direction: Int,
    onLongPress: ((CoverPreviewSource) -> Unit)? = null,
) {
    val reduce = LocalReduceMotion.current
    val fixedScale = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    shared.scale = fixedScale
    // 全屏封面不做播放时的推近缩放：推近会把封面边缘裁掉
    val dim by animateFloatAsState(if (playing) 0f else .18f, tween(400), label = "full-cover-dim")
    val currentTap by rememberUpdatedState(onTap)
    val currentLongPress by rememberUpdatedState(onLongPress)
    val previewCoordinates = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val previewView = androidx.compose.ui.platform.LocalView.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = top)
            .height(height)
            .onGloballyPositioned { coordinates ->
                val page = shared.pageCoordinates
                if (page != null && page.isAttached && coordinates.isAttached) {
                    shared.bounds = page.localBoundingBoxOf(coordinates, clipBounds = false)
                }
            }
            .graphicsLayer {
                clip = true
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                // 封面上下边缘用平滑曲线渐隐成透明，露出后面的模糊背景（没有模糊背景时就是底色）
                val fadeStart = fullCoverFadeStart(bottomFade?.toPx(), size.height)
                val fadeSpan = 1f - fadeStart
                val topEdge = if (top > 0.dp) (topFade.toPx() / size.height).coerceAtMost(.35f) else 0f
                val stops = buildList {
                    if (topEdge > 0f) FULL_COVER_SMOOTH_CURVE.forEach { (t, a) -> add(topEdge * t to Color.Black.copy(alpha = a)) }
                    else add(0f to Color.Black)
                    FULL_COVER_SMOOTH_CURVE.forEach { (t, a) -> add(fadeStart + fadeSpan * t to Color.Black.copy(alpha = 1f - a)) }
                }
                drawRect(
                    androidx.compose.ui.graphics.Brush.verticalGradient(*stops.toTypedArray()),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                )
                if (top <= 0.dp) {
                    // 贴顶时只加一层很淡的暗色，保证状态栏和顶栏文字看得清，不盖住画面
                    drawRect(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .22f),
                            .12f to Color.Transparent,
                        ),
                    )
                }
            }
            .onGloballyPositioned { previewCoordinates[0] = it }
            .pointerInput(track.id, onLongPress != null) {
                detectTapGestures(
                    onTap = { currentTap() },
                    onLongPress = currentLongPress?.let { action ->
                        {
                            // 屏幕上是裁切显示的方形封面：起点用“整张图”所在的方框（frame）加上可见区域（visible），
                            // 预览一开始和屏幕上完全重合，再展开成完整方图；直角、无阴影，与全屏封面一致。
                            // 屏幕上是动态视频时，静态图和画面对不上，改为原地淡入，避免闪一下。
                            fun origin(): CoverPreviewOrigin? = if (video != null) null else
                                previewCoordinates[0]?.coverPreviewOrigin(previewView)?.let { o ->
                                    val side = maxOf(o.frame.width, o.frame.height)
                                    val c = o.frame.center
                                    CoverPreviewOrigin(
                                        androidx.compose.ui.geometry.Rect(c.x - side / 2f, c.y - side / 2f, c.x + side / 2f, c.y + side / 2f),
                                        o.visible,
                                    )
                                }
                            action(CoverPreviewSource(origin(), corner = 0.dp, shadow = 0.dp) { origin() })
                        }
                    },
                )
            },
    ) {
        AnimatedContent(
            targetState = track,
            contentKey = { it.coverPath ?: it.id },
            transitionSpec = {
                if (reduce) fadeIn(tween(OlbyineTokens.Motion.routeMs)) togetherWith fadeOut(tween(160))
                else (
                    fadeIn(tween(OlbyineTokens.Motion.routeMs + 80)) +
                        androidx.compose.animation.slideInHorizontally(tween(OlbyineTokens.Motion.routeMs + 60, easing = OlbyineTokens.Motion.easeOut)) { (it * .08f * direction).toInt() }
                    ).togetherWith(fadeOut(tween(220)))
            },
            modifier = Modifier.fillMaxSize(),
            label = "full-cover-artwork",
        ) { shown ->
            // 静态、动态封面都按原比例完整显示，不做推近缩放
            Box(Modifier.fillMaxSize()) {
                var motionPainted by remember(video) { mutableStateOf(false) }
                if (video == null || !motionPainted) {
                    TrackArtwork(shown, Modifier.fillMaxSize(), corner = 0.dp, decodeEdge = LARGE_COVER_EDGE)
                }
                if (video != null) {
                    MotionVideo(video, playing = videoPlaying, modifier = Modifier.fillMaxSize(), onVideoAspect = onVideoAspect, onFrameEdges = onFrameEdges) { painted ->
                        motionPainted = painted
                    }
                }
                // 渐进模糊：叠一层模糊后的同一画面，用渐变遮罩只露出下缘标题区那一段，越往下越糊
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val start = fullCoverFadeStart(bottomFade?.toPx(), size.height)
                            drawRect(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    // 封面不贴顶时上缘也由清晰慢慢糊开，和上方的模糊背景接上，看不出一条边
                                    *(if (top > 0.dp) {
                                        val edge = (topFade.toPx() * 1.8f / size.height).coerceIn(.01f, .4f)
                                        FULL_COVER_SMOOTH_CURVE.map { (t, a) -> edge * t to Color.Black.copy(alpha = 1f - a) }.toTypedArray()
                                    } else arrayOf(0f to Color.Transparent)),
                                    *FULL_COVER_BLUR_CURVE.map { (t, a) -> (start + (1f - start) * t) to Color.Black.copy(alpha = a) }.toTypedArray(),
                                ),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                            )
                        },
                ) {
                    // 模糊的静态封面一直垫着，直到模糊视频自己出画面才撤掉，展开播放页时模糊不会晚出现；
                    // 用和清晰封面同一尺寸的图，切歌时已经预先解码好，直接命中缓存
                    var blurVideoPainted by remember(video) { mutableStateOf(false) }
                    if (video == null || !blurVideoPainted) {
                        TrackArtwork(
                            shown,
                            Modifier.fillMaxSize().blur(FULL_COVER_BLUR, androidx.compose.ui.draw.BlurredEdgeTreatment.Rectangle),
                            corner = 0.dp,
                            decodeEdge = LARGE_COVER_EDGE,
                        )
                    }
                    if (video != null) {
                        // 模糊层看不出细节，用低清晰度的一路，省流量和解码
                        MotionVideo(video, playing = videoPlaying, modifier = Modifier.fillMaxSize(), blurRadius = FULL_COVER_BLUR, lowQuality = true) { painted ->
                            blurVideoPainted = painted
                        }
                    }
                }
            }
        }
        if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    }
}
