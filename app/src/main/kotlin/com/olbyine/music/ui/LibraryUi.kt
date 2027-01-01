@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.olbyine.music.ui

import androidx.compose.runtime.derivedStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.Stable
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import io.github.neoruaa.glasmio.ui.GlasmioSectionIndex
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.menu.CouiMenuItem
import com.olbyine.music.AlbumOrder
import com.olbyine.music.AppDestination
import com.olbyine.music.LibraryFilter
import com.olbyine.music.LibrarySortMode
import com.olbyine.music.LibraryViewMode
import com.olbyine.music.MainUiState
import com.olbyine.music.SortKeys
import com.olbyine.music.StreamedPlaylistItem
import com.olbyine.music.StreamedPlaylistUiState
import com.olbyine.music.StreamedSource
import com.olbyine.music.TrackSortKeys
import com.olbyine.music.data.Album
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.ImportProgress
import com.olbyine.music.data.Playlist
import com.olbyine.music.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class LibrarySection(val label: String) {
    ALL("全部歌曲"),
    FAVORITES("收藏"),
    ALBUMS("专辑"),
    COMPOSERS("作曲人"),
    FOLDERS("文件夹"),
    PLAYLISTS("歌单"),
}

@Stable
internal class LibraryNav(section: LibrarySection, albumKey: String?, composerKey: String? = null) {
    var section by mutableStateOf(section)
    var albumKey by mutableStateOf(albumKey)
    var composerKey by mutableStateOf(composerKey)
    var scrollLocked by mutableStateOf(false)

    companion object {
        val Saver = androidx.compose.runtime.saveable.listSaver<LibraryNav, String?>(
            save = { listOf(it.section.name, it.albumKey, it.composerKey) },
            restore = { LibraryNav(LibrarySection.valueOf(it[0] ?: LibrarySection.ALL.name), it.getOrNull(1), it.getOrNull(2)) },
        )
    }
}

@Composable
internal fun rememberLibraryNav(favorites: Boolean, preferred: String = "ALL"): LibraryNav = rememberSaveable(saver = LibraryNav.Saver) {
    val start = if (favorites) LibrarySection.FAVORITES
    else LibrarySection.values().firstOrNull { it.name == preferred } ?: LibrarySection.ALL
    LibraryNav(start, null)
}

private data class LibraryPage(
    val section: LibrarySection,
    val folderId: String?,
    val playlistId: String?,
    val albumKey: String?,
    val composerKey: String?,
) {
    val drilledIn: Boolean get() = depth > 0

    /** 打开了几层：作曲人里再打开一张专辑是两层 */
    val depth: Int get() = listOf(folderId, playlistId, albumKey, composerKey).count { it != null }
}

private fun pageTracks(page: LibraryPage, state: MainUiState, albums: List<Album>, query: String, playlistSort: LibrarySortMode?, playlistDesc: Boolean, playlistCustomDesc: Boolean, playlistFilter: String?, composer: ComposerGroup?, tracksById: Map<String, Track>): List<Track> {
    // 总览没有待播放的歌曲，避免为展示整个目录而过滤、排序整座曲库。
    if (!page.drilledIn && page.section != LibrarySection.ALL && page.section != LibrarySection.FAVORITES) return emptyList()
    val source = when (page.section) {
        LibrarySection.ALL, LibrarySection.FAVORITES -> state.visibleTracks
        LibrarySection.ALBUMS -> albums.firstOrNull { it.key == page.albumKey }?.tracks?.filter { it.matches(query) }.orEmpty()
        LibrarySection.COMPOSERS -> {
            if (page.albumKey != null) albums.firstOrNull { it.key == page.albumKey }?.tracks?.filter { it.matches(query) }.orEmpty()
            else composer?.tracks.orEmpty().let { if (query.isBlank()) it else it.filter { song -> song.matches(query) } }
        }
        LibrarySection.FOLDERS -> state.tracks.filter { track ->
            val matchesFolder = if (page.folderId == "") track.folderId.isNullOrBlank() else track.folderId == page.folderId
            matchesFolder && track.matches(query)
        }
        LibrarySection.PLAYLISTS -> {
            val playlist = state.playlists.firstOrNull { it.id == page.playlistId }
            playlist?.trackIds.orEmpty().asSequence().distinct().mapNotNull(tracksById::get).filter { it.matches(query) }.toList()
                .let { PlaylistFilter.apply(it, playlistFilter) }
        }
    }
    return when (page.section) {
        LibrarySection.ALL, LibrarySection.FAVORITES, LibrarySection.ALBUMS -> source
        LibrarySection.COMPOSERS -> if (page.albumKey != null) source
            else sortedForCollection(source, state.librarySortMode, state.trackKeys, state.librarySortDescending)
        LibrarySection.FOLDERS -> sortedForCollection(source, state.librarySortMode, state.trackKeys, state.librarySortDescending)
        LibrarySection.PLAYLISTS -> if (playlistFilter?.startsWith("recent:") == true) source
            else playlistSort?.let { sortedForCollection(source, it, state.trackKeys, playlistDesc) } ?: if (playlistCustomDesc) source.reversed() else source
    }
}

private fun sortedForCollection(source: List<Track>, mode: LibrarySortMode, keys: Map<String, TrackSortKeys>, descending: Boolean = mode.defaultDescending): List<Track> {
    fun title(track: Track) = keys[track.id]?.title ?: SortKeys.cachedOrPlain(track.title)
    fun artist(track: Track) = keys[track.id]?.artist ?: SortKeys.cachedOrPlain(track.artist)
    fun album(track: Track) = keys[track.id]?.album ?: SortKeys.cachedOrPlain(track.album)
    val comparator: Comparator<Track> = when (mode) {
        LibrarySortMode.TITLE -> compareBy<Track> { title(it) }.thenBy { it.id }
        LibrarySortMode.ARTIST -> compareBy<Track> { artist(it) }.thenBy { title(it) }
        LibrarySortMode.ALBUM -> compareBy<Track> { album(it) }.then(AlbumOrder)
        LibrarySortMode.RECENT -> compareBy<Track> { it.addedAt }.thenBy { it.id }
        LibrarySortMode.EDITED -> compareBy<Track> { it.editedAt }.thenBy { it.addedAt }.thenBy { it.id }
        LibrarySortMode.PLAYS -> compareBy<Track> { it.playCount }.thenBy { it.lastPlayedAt }.thenBy { title(it) }
        LibrarySortMode.TRACK_NUMBER -> AlbumOrder
    }
    return source.sortedWith(if (descending) comparator.reversed() else comparator)
}

private class TopInsetShape(private val insetPx: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline = androidx.compose.ui.graphics.Outline.Rectangle(
        androidx.compose.ui.geometry.Rect(0f, insetPx.coerceIn(0f, size.height), size.width, size.height),
    )
}

/**
 * 音乐库只看曲库和「在放哪首、有没有在放」。进度、缓冲、队列、提示、歌词这些变化不传给它，
 * 否则播放时每次变化都要把整个列表重组一遍。磁贴墙要画进度，照旧给全。
 */
internal fun MainUiState.forLibrary(): MainUiState = copy(
    playback = if (libraryViewMode == LibraryViewMode.TILES) playback
    else com.olbyine.music.playback.PlaybackState(isPlaying = playback.isPlaying, sampledAtElapsedMs = 0L),
    queue = emptyList(),
    lxFavorites = emptySet(),
    usbBitPerfectState = LibraryIdleUsb,
    artworkColors = emptyList(),
    lyricsVisible = false,
    onlineLyrics = com.olbyine.music.OnlineLyricsUiState(),
    message = null,
)

private val LibraryIdleUsb = com.olbyine.music.playback.UsbBitPerfectState(com.olbyine.music.playback.UsbBitPerfectStatus.NO_DEVICE)

private class TrackCallbacks(
    val playlists: List<Playlist>,
    val activePlaylist: Playlist?,
    val onFavorite: (Track) -> Unit,
    val onDelete: (Track) -> Unit,
    val editor: TrackEditor,
    val onImportLyrics: (String?) -> Unit,
    val onSearchLyrics: (Track) -> Unit,
    val onMatchMetadata: (Track) -> Unit,
    val onAddToPlaylist: (String, String) -> Unit,
    val onRemoveFromPlaylist: (String, String) -> Unit,
    val onReorderPlaylistTracks: (String, List<String>) -> Unit,
    val onPlayNext: (Track) -> Unit,
    val reorderable: Boolean = true,
    /** 歌单里长按改成打开菜单后，从菜单进入多选。 */
    val onStartSelect: ((Track) -> Unit)? = null,
    /** 歌单里混有流媒体歌曲时，在歌名旁标出来源。 */
    val showSourceBadges: Boolean = false,
)

/** 流媒体歌曲的来源标识（本地歌曲返回 null）。 */
private fun streamSourceLabel(track: Track): Pair<String, Color>? = when {
    track.id.startsWith("kw:") || com.olbyine.music.data.LxTrackRouting.isImportedNetease(track.id, track.uri) -> "洛雪" to Color(0xFF3FB27F)
    track.id.startsWith("ncm:") -> "网易云" to Color(0xFFE8473F)
    track.id.startsWith("sc:") -> "SoundCloud" to Color(0xFFFF7A1A)
    track.id.startsWith("nd:") -> "Navidrome" to Color(0xFF4A90E2)
    else -> null
}

private class Selection {
    var ids by mutableStateOf(emptySet<String>())
    val active: Boolean get() = ids.isNotEmpty()
    fun toggle(id: String) {
        ids = if (id in ids) ids - id else ids + id
    }
    fun clear() {
        ids = emptySet()
    }
}

// key() 放在独立的组合函数里：直接写在 LibraryScreen 中时，键值变化会让其后的 LaunchedEffect 重启，把刚开始的多选清空
@Composable
private fun LibraryBackHandlers(
    selecting: Boolean,
    searchOpen: Boolean,
    drilledIn: Boolean,
    underPlayer: Boolean,
    onClearSelection: () -> Unit,
    onCloseSearch: () -> Unit,
    onBack: () -> Unit,
) {
    androidx.compose.runtime.key(selecting, searchOpen, drilledIn, underPlayer) {
        BackHandler(enabled = selecting && !underPlayer, onBack = onClearSelection)
        BackHandler(enabled = !selecting && searchOpen && !underPlayer, onBack = onCloseSearch)
        BackHandler(enabled = !selecting && !searchOpen && drilledIn && !underPlayer, onBack = onBack)
    }
}

@Composable
internal fun LibraryScreen(
    state: MainUiState,
    albums: List<Album>,
    importProgress: ImportProgress?,
    bottomContentPadding: Dp,
    onSearch: (String) -> Unit,
    onFilter: (LibraryFilter) -> Unit,
    onPlayTracks: (List<Track>, Int, com.olbyine.music.PlayOrigin?) -> Unit,
    onPlayNext: (Track) -> Unit,
    onPlayInOrder: (List<Track>) -> Unit,
    onShufflePlay: (List<Track>) -> Unit,
    onFavorite: (Track) -> Unit,
    onDelete: (Track) -> Unit,
    onDeleteTracks: (Collection<String>) -> Unit,
    onAddTracksToPlaylist: (String, List<String>) -> Unit,
    editor: TrackEditor,
    onImportAudio: () -> Unit,
    onImportFolder: () -> Unit,
    onImportLyrics: (String?) -> Unit,
    onSearchLyrics: (Track) -> Unit,
    onViewMode: (LibraryViewMode) -> Unit,
    onSortMode: (LibrarySortMode) -> Unit,
    onFolder: (String?) -> Unit,
    onPlaylist: (String?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAddToPlaylist: (String, String) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onReorderPlaylistTracks: (String, List<String>) -> Unit,
    onReorderPlaylists: (List<String>) -> Unit,
    onMatchMetadata: (Track) -> Unit,
    onImportNeteasePlaylist: () -> Unit,
    onAddStreamedPlaylist: (String) -> Unit,
    onExternalLyrics: () -> Unit,
    albumRequest: String? = null,
    onAlbumRequestHandled: () -> Unit = {},
    composerRequest: String? = null,
    onComposerRequestHandled: () -> Unit = {},
    revealTrackId: com.olbyine.music.LibraryReveal? = null,
    onRevealHandled: () -> Unit = {},
    onPlayOrigin: (com.olbyine.music.PlayOrigin) -> Unit = {},
    nav: LibraryNav = rememberLibraryNav(state.libraryFilter == LibraryFilter.FAVORITES),
    onAlbumStyle: (String) -> Unit = {},
    onAlbumSort: (String, Boolean) -> Unit = { _, _ -> },
    onAlbumOrder: (List<String>) -> Unit = {},
    onLibraryCustomOrder: () -> Unit = {},
    onReorderLibrary: (List<String>) -> Unit = {},
) {
    var section by nav::section
    var albumKey by nav::albumKey
    var composerKey by nav::composerKey
    // 作曲人页停在「单曲」还是「专辑」；每次重新打开作曲人都从单曲开始，从专辑返回时停在原来的位置
    var composerShowsAlbums by rememberSaveable { mutableStateOf(false) }
    val composerScroll = remember { HashMap<String, ScrollMemory>() }
    var previousAlbumKey by remember { mutableStateOf(albumKey) }
    LaunchedEffect(albumKey) {
        val previous = previousAlbumKey
        previousAlbumKey = albumKey
        if (previous != null && albumKey == null) {
            nav.scrollLocked = true
            kotlinx.coroutines.delay(720)
            nav.scrollLocked = false
        }
    }
    LaunchedEffect(albumRequest) {
        val request = albumRequest ?: return@LaunchedEffect
        section = LibrarySection.ALBUMS
        onFolder(null)
        onPlaylist(null)
        onFilter(LibraryFilter.ALL)
        albumKey = request
        onAlbumRequestHandled()
    }
    LaunchedEffect(composerRequest) {
        val request = composerRequest?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        section = LibrarySection.COMPOSERS
        albumKey = null
        onFolder(null)
        onPlaylist(null)
        onFilter(LibraryFilter.ALL)
        composerScroll.clear()
        composerShowsAlbums = false
        composerKey = request
        onComposerRequestHandled()
    }
    LaunchedEffect(revealTrackId, state.libraryLoaded) {
        val request = revealTrackId ?: return@LaunchedEffect
        val target = state.tracks.firstOrNull { it.id == request.trackId }
        if (target == null) {
            if (state.libraryLoaded) onRevealHandled()
            return@LaunchedEffect
        }
        albumKey = null
        composerKey = null
        onFolder(null)
        onPlaylist(null)
        onFilter(LibraryFilter.ALL)
        when (request.kind) {
            "playlist" -> {
                section = LibrarySection.PLAYLISTS
                onPlaylist(request.id.takeIf { it.isNotBlank() })
            }
            "album" -> {
                section = LibrarySection.ALBUMS
                albumKey = request.id.takeIf { it.isNotBlank() }
            }
            else -> {
                section = LibrarySection.FOLDERS
                onFolder(target.folderId ?: "")
            }
        }
    }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var playlistSort by rememberSaveable { mutableStateOf<LibrarySortMode?>(null) }
    var playlistDesc by rememberSaveable { mutableStateOf(false) }
    var playlistCustomDesc by rememberSaveable { mutableStateOf(false) }
    var playlistFilter by rememberSaveable(state.activePlaylistId) { mutableStateOf<String?>(null) }
    val filterRevision = rememberFilterRevision(playlistFilter)
    var filterSheet by remember { mutableStateOf(false) }
    var creatingPlaylist by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var deletingPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var addingSongs by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addSelectionToPlaylist by remember { mutableStateOf(false) }
    val selection = remember { Selection() }
    val haptics = rememberHaptics()
    val focusManager = LocalFocusManager.current

    val selectedPlaylist = state.playlists.firstOrNull { it.id == state.activePlaylistId }
    val query = state.search.trim()
    val openAlbum = remember(albums, albumKey) { albums.firstOrNull { it.key == albumKey } }
    val albumSortMode = AlbumSortMode.of(state.settings.albumSort)
    // 作曲人索引只在进入分类后构建。刷新标签时保留上一份索引，避免详情页跳回总览。
    val wantsComposers = section == LibrarySection.COMPOSERS
    var composerIndex by remember { mutableStateOf<List<ComposerGroup>?>(null, androidx.compose.runtime.referentialEqualityPolicy()) }
    var indexedTracks by remember { mutableStateOf<List<Track>?>(null, androidx.compose.runtime.referentialEqualityPolicy()) }
    LaunchedEffect(state.tracks, wantsComposers) {
        if (indexedTracks === state.tracks) return@LaunchedEffect
        if (wantsComposers) {
            composerIndex = withContext(Dispatchers.Default) { buildComposers(state.tracks) }
            indexedTracks = state.tracks
        } else {
            composerIndex = null
            indexedTracks = null
        }
    }
    val composers = composerIndex.orEmpty()
    val openComposer = remember(composers, composerKey) {
        val requested = composerKey
        val wanted = requested?.let { com.olbyine.music.data.ComposerTags.normalize(it) }
        composers.firstOrNull { it.name == requested }
            ?: composers.firstOrNull { wanted != null && wanted.isNotEmpty() && com.olbyine.music.data.ComposerTags.normalize(it.name) == wanted }
    }
    val currentPage = LibraryPage(
        section = section,
        folderId = state.libraryFolderId.takeIf { section == LibrarySection.FOLDERS },
        playlistId = state.activePlaylistId.takeIf { section == LibrarySection.PLAYLISTS },
        albumKey = albumKey.takeIf {
            openAlbum != null && (section == LibrarySection.ALBUMS || section == LibrarySection.COMPOSERS && openComposer != null)
        },
        composerKey = openComposer?.name.takeIf { section == LibrarySection.COMPOSERS },
    )
    val tracksById = if (section == LibrarySection.PLAYLISTS || filterSheet || addingSongs) remember(state.tracks, state.streamedTracks) {
        buildMap {
            state.tracks.associateByTo(this, Track::id)
            state.streamedTracks.associateByTo(this, Track::id)
        }
    } else emptyMap()
    val displayedTracks = remember(currentPage, state.tracks, state.visibleTracks, state.playlists, state.streamedTracks, albums, query, state.librarySortMode, state.librarySortDescending, state.trackKeys, playlistSort, playlistDesc, playlistCustomDesc, playlistFilter, filterRevision, openComposer) {
        pageTracks(currentPage, state, albums, query, playlistSort, playlistDesc, playlistCustomDesc, playlistFilter, openComposer, tracksById)
    }
    val albumGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val composerGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    var coverFlowIndex by rememberSaveable { mutableIntStateOf(0) }
    val albumGroups = rememberAlbumGroups()
    var albumGroupId by rememberSaveable { mutableStateOf(AlbumGroupStore.DEFAULT) }
    if (albumGroupId != AlbumGroupStore.DEFAULT && albumGroups.groups.none { it.id == albumGroupId }) albumGroupId = AlbumGroupStore.DEFAULT
    val groupDrag = remember { AlbumGroupDrag() }
    var creatingGroup by remember { mutableStateOf(false) }
    var managingGroup by remember { mutableStateOf<AlbumGroup?>(null) }
    var renamingGroup by remember { mutableStateOf<AlbumGroup?>(null) }
    val favoriteCount = remember(state.tracks) { state.tracks.count(Track::favorite) }

    val folderOpen = section == LibrarySection.FOLDERS && state.libraryFolderId != null
    val playlistOpen = section == LibrarySection.PLAYLISTS && selectedPlaylist != null
    val albumOpen = currentPage.albumKey != null
    val composerOpen = section == LibrarySection.COMPOSERS && openComposer != null
    // 全部歌曲 / 收藏可以切到自定义顺序（长按每行右边的菜单按钮拖动）
    val libraryCustomSection = section == LibrarySection.ALL || section == LibrarySection.FAVORITES
    val libraryCustom = libraryCustomSection && state.libraryCustomOrder
    val underPlayer = state.destination == AppDestination.NOW_PLAYING
    val currentOrigin: () -> com.olbyine.music.PlayOrigin = {
        when {
            playlistOpen && selectedPlaylist != null -> com.olbyine.music.PlayOrigin("playlist", selectedPlaylist.id, selectedPlaylist.name)
            albumOpen && openAlbum != null -> com.olbyine.music.PlayOrigin("album", openAlbum.key, openAlbum.title)
            composerOpen && openComposer != null -> com.olbyine.music.PlayOrigin("composer", openComposer.name, openComposer.name)
            else -> com.olbyine.music.PlayOrigin("folder", currentPage.folderId ?: "")
        }
    }
    val playFromList: (List<Track>, Int) -> Unit = { tracks, index ->
        onPlayTracks(tracks, index, currentOrigin())
    }
    val playAllFromList: (List<Track>) -> Unit = { tracks ->
        onPlayOrigin(currentOrigin())
        onPlayInOrder(tracks)
    }
    val shuffleList: (List<Track>) -> Unit = { tracks ->
        onPlayOrigin(currentOrigin())
        onShufflePlay(tracks)
    }
    if (filterSheet && selectedPlaylist != null) {
        val all = remember(selectedPlaylist.trackIds, state.tracks, state.streamedTracks) {
            selectedPlaylist.trackIds.distinct().mapNotNull(tracksById::get).map { it.filterSong() }
        }
        PlaylistFilterSheet(all, playlistFilter, onPick = { playlistFilter = it; filterSheet = false }, onDismiss = { filterSheet = false })
    }
    LibraryBackHandlers(
        selecting = selection.active,
        searchOpen = searchOpen,
        drilledIn = folderOpen || playlistOpen || albumOpen || composerOpen,
        underPlayer = underPlayer,
        onClearSelection = { selection.clear() },
        onCloseSearch = {
            searchOpen = false
            onSearch("")
            focusManager.clearFocus()
        },
        onBack = {
            when {
                folderOpen -> onFolder(null)
                playlistOpen -> onPlaylist(null)
                albumOpen -> albumKey = null
                else -> composerKey = null
            }
        },
    )
    LaunchedEffect(section, state.libraryFolderId, state.activePlaylistId, albumKey, composerKey) { selection.clear() }

    val playlistHasStreams = remember(selectedPlaylist?.trackIds, state.streamedTracks, playlistOpen) {
        val ids = selectedPlaylist?.trackIds
        if (!playlistOpen || ids.isNullOrEmpty()) false
        else {
            val streamed = state.streamedTracks.mapTo(HashSet(), Track::id)
            ids.any { it in streamed }
        }
    }
    val callbacks = remember(
        state.playlists, selectedPlaylist, onFavorite, onDelete, editor, onImportLyrics, onSearchLyrics, onMatchMetadata,
        onAddToPlaylist, onRemoveFromPlaylist, onReorderPlaylistTracks, onPlayNext, playlistSort, playlistCustomDesc, playlistHasStreams,
    ) { TrackCallbacks(
        playlists = state.playlists,
        activePlaylist = selectedPlaylist,
        onFavorite = onFavorite,
        onDelete = onDelete,
        editor = editor,
        onImportLyrics = onImportLyrics,
        onSearchLyrics = onSearchLyrics,
        onMatchMetadata = onMatchMetadata,
        onAddToPlaylist = onAddToPlaylist,
        onRemoveFromPlaylist = onRemoveFromPlaylist,
        onReorderPlaylistTracks = onReorderPlaylistTracks,
        onPlayNext = onPlayNext,
        reorderable = playlistSort == null && !playlistCustomDesc,
        onStartSelect = { track -> selection.toggle(track.id) },
        showSourceBadges = playlistHasStreams,
    ) }
    val showsTracks = section == LibrarySection.ALL || section == LibrarySection.FAVORITES || folderOpen || playlistOpen || albumOpen || composerOpen
    val selectSection: (LibrarySection) -> Unit = { item ->
        if (item != section) haptics.tick(HapticArea.MENUS)
        section = item
        albumKey = null
        composerKey = null
        onFolder(null)
        onPlaylist(null)
        onFilter(if (item == LibrarySection.FAVORITES) LibraryFilter.FAVORITES else LibraryFilter.ALL)
    }

    val density = LocalDensity.current
    val couiHeader = rememberCouiPageSource()
    val headerSource = if (couiHeader == null) rememberBackdropSource() else null
    OfferBarSource(headerSource, depth = 1)
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    var headerContentPx by remember { mutableIntStateOf(0) }
    var collapsiblePx by remember { mutableIntStateOf(0) }
    // 跟列表的滚动位置一样跨旋转 / 换布局保存：否则转成横屏后列表还停在下面，标题栏却以为在顶部，变透明压在歌曲上
    val headerOffset = androidx.compose.runtime.saveable.rememberSaveable { mutableFloatStateOf(0f) }
    val scrolled = androidx.compose.runtime.saveable.rememberSaveable { mutableFloatStateOf(0f) }
    val collapse = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                headerOffset.floatValue = (headerOffset.floatValue + consumed.y).coerceIn(-collapsiblePx.toFloat(), 0f)
                scrolled.floatValue = (scrolled.floatValue - consumed.y).coerceAtLeast(0f)
                if (available.y > 0f) {
                    scrolled.floatValue = 0f
                    headerOffset.floatValue = 0f
                }
                return Offset.Zero
            }
        }
    }
    // 每一层离开时顶栏收起了多少，返回那一层时恢复（总览、作曲人页）
    val overviewHeader = remember { Array(3) { floatArrayOf(0f, 0f) } }
    val lastPage = remember { arrayOf(currentPage) }
    LaunchedEffect(currentPage, state.librarySortMode, state.libraryViewMode) {
        val before = lastPage[0]
        val sameSection = before.section == currentPage.section
        when {
            sameSection && currentPage.depth > before.depth -> {
                overviewHeader[before.depth.coerceIn(overviewHeader.indices)].let {
                    it[0] = headerOffset.floatValue
                    it[1] = scrolled.floatValue
                }
                scrolled.floatValue = 0f
                headerOffset.floatValue = 0f
            }
            sameSection && currentPage.depth < before.depth -> {
                overviewHeader[currentPage.depth.coerceIn(overviewHeader.indices)].let {
                    headerOffset.floatValue = it[0]
                    scrolled.floatValue = it[1]
                }
            }
            else -> {
                scrolled.floatValue = 0f
                headerOffset.floatValue = 0f
            }
        }
        lastPage[0] = currentPage
    }
    val topPadding = (with(density) { (statusBarPx + headerContentPx).toDp() } - BarEdge).coerceAtLeast(0.dp)
    val frosted = frostedBarStyle()
    val bounce = remember { io.github.neoruaa.glasmio.glass.GlasmioHeaderOverscroll() }

    Box(Modifier.fillMaxSize()) {
        BounceUnder(bounce) {
        Box(
            Modifier
                .fillMaxSize()
                .nestedScroll(collapse)
                .then(if (headerSource == null) Modifier.couiDockSource(couiHeader).sharedRaster(null, couiHeader != null) else Modifier.headerContentSource(headerSource)),
        ) {
            @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
            androidx.compose.animation.SharedTransitionLayout(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = currentPage,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val sameSection = initialState.section == targetState.section
                    when {
                        sameSection && targetState.depth > initialState.depth ->
                            (fadeIn(tween(220, delayMillis = 40, easing = OlbyineTokens.Motion.easeOut)) +
                                slideInVertically(tween(300, easing = OlbyineTokens.Motion.easeOut)) { it / 14 })
                                .togetherWith(fadeOut(tween(160)))
                        sameSection && targetState.depth < initialState.depth ->
                            fadeIn(tween(200, delayMillis = 30, easing = OlbyineTokens.Motion.easeOut))
                                .togetherWith(fadeOut(tween(140)) + slideOutVertically(tween(220, easing = OlbyineTokens.Motion.easeOut)) { it / 14 })
                        else -> fadeIn(tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut))
                            .togetherWith(fadeOut(tween(OlbyineTokens.Motion.quickMs)))
                    }
                },
                label = "library-section",
            ) { page ->
                val section = page.section
                val openAlbum = remember(albums, page.albumKey) { albums.firstOrNull { it.key == page.albumKey } }
                val albumOpen = openAlbum != null
                val openComposer = remember(composers, page.composerKey) { composers.firstOrNull { it.name == page.composerKey } }
                val composerOpen = section == LibrarySection.COMPOSERS && openComposer != null
                val libraryFolderId = page.folderId
                val folderOpen = section == LibrarySection.FOLDERS && libraryFolderId != null
                val selectedPlaylist = state.playlists.firstOrNull { it.id == page.playlistId }
                val playlistOpen = section == LibrarySection.PLAYLISTS && selectedPlaylist != null
                // AnimatedContent 的退出页沿用离开前的快照，标题栏和内容共享当前页的排序结果。
                val lastTracks = remember(page) { arrayOf(emptyList<Track>()) }
                val lastIndex = remember(page) { arrayOf(emptyMap<String, Track>()) }
                if (page == currentPage) {
                    lastTracks[0] = displayedTracks
                    lastIndex[0] = tracksById
                }
                val displayedTracks = lastTracks[0]
                val tracksById = lastIndex[0]
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalSharedAlbum provides remember(this@SharedTransitionLayout, this@AnimatedContent) {
                        SharedAlbumScope(this@SharedTransitionLayout, this@AnimatedContent)
                    },
                ) {
                when {
                    !state.libraryLoaded && state.tracks.isEmpty() -> LibraryLoading(Modifier.fillMaxSize().padding(top = topPadding))
                    section == LibrarySection.ALBUMS && openAlbum == null -> {
                        val allSorted = remember(albums, albumSortMode, state.settings.albumSortDescending, state.settings.albumOrder) {
                            sortAlbums(albums, albumSortMode, state.settings.albumSortDescending, state.settings.albumOrder)
                        }
                        // 只显示当前分组里的专辑；没分过组的都在默认分组
                        val groupAssign = albumGroups.assignment
                        val sortedAlbums = remember(allSorted, groupAssign, albumGroupId) {
                            allSorted.filter { (groupAssign[it.key] ?: AlbumGroupStore.DEFAULT) == albumGroupId }
                        }
                        val visibleAlbums = remember(sortedAlbums, query) {
                            if (query.isBlank()) sortedAlbums else sortedAlbums.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
                        }
                        when (state.settings.albumStyle) {
                            "sphere" -> AlbumSphere(
                                albums = visibleAlbums,
                                currentTrackId = state.currentTrack?.id?.takeIf { state.playback.isPlaying },
                                onAlbum = { albumKey = it.key },
                                onPlay = { onPlayInOrder(it.tracks) },
                                topContentPadding = topPadding,
                                bottomContentPadding = bottomContentPadding,
                                onShuffle = { onShufflePlay(it.tracks) },
                            )
                            "coverflow" -> CoverFlow(
                                albums = visibleAlbums,
                                currentTrackId = state.currentTrack?.id?.takeIf { state.playback.isPlaying },
                                index = coverFlowIndex,
                                onIndex = { coverFlowIndex = it },
                                onAlbum = { albumKey = it.key },
                                onPlay = { onPlayInOrder(it.tracks) },
                                topContentPadding = topPadding,
                                bottomContentPadding = bottomContentPadding,
                            )
                            else -> AlbumGrid(
                                filtered = visibleAlbums,
                                query = query,
                                reorderable = albumSortMode == AlbumSortMode.CUSTOM && query.isBlank(),
                                sortKey = albumSortMode to state.settings.albumSortDescending,
                                onReorder = { keys ->
                                    // 分组里只排了一部分专辑：按新顺序依次填回它们在全部专辑里原来占的位置，其他分组的顺序不动
                                    val moved = keys.toSet()
                                    val next = keys.iterator()
                                    val merged = allSorted.map { if (it.key in moved && next.hasNext()) next.next() else it.key }
                                    onAlbumOrder(merged + keys.filterNot(merged.toSet()::contains))
                                },
                                groupDrag = groupDrag,
                                currentGroup = albumGroupId,
                                groupsEnabled = albumGroups.groups.isNotEmpty(),
                                onMoveToGroup = { key, group -> AlbumGroupStore.move(key, group) },
                                emptyInGroup = albumGroupId != AlbumGroupStore.DEFAULT,
                                currentTrackId = state.currentTrack?.id?.takeIf { state.playback.isPlaying },
                                gridState = albumGridState,
                                userScrollEnabled = !nav.scrollLocked,
                                onAlbum = { albumKey = it.key },
                                topContentPadding = topPadding,
                                bottomContentPadding = bottomContentPadding,
                            )
                        }
                    }
                    section == LibrarySection.COMPOSERS && composerIndex == null -> LibraryLoading(Modifier.fillMaxSize().padding(top = topPadding))
                    section == LibrarySection.COMPOSERS && openComposer == null -> ComposerGrid(
                        composers = composers,
                        query = query,
                        gridState = composerGridState,
                        onComposer = {
                            composerScroll.clear()
                            composerShowsAlbums = false
                            composerKey = it.name
                        },
                        topContentPadding = topPadding,
                        bottomContentPadding = bottomContentPadding,
                    )
                    section == LibrarySection.FOLDERS && libraryFolderId == null -> FolderBrowser(
                        tracks = state.tracks,
                        query = query,
                        onFolder = onFolder,
                        onScan = onImportFolder,
                        topContentPadding = topPadding,
                        bottomContentPadding = bottomContentPadding,
                    )
                    section == LibrarySection.PLAYLISTS && selectedPlaylist == null -> PlaylistBrowser(
                        playlists = state.playlists,
                        tracksById = tracksById,
                        query = query,
                        onPlaylist = onPlaylist,
                        onReorder = onReorderPlaylists,
                        onCreate = { creatingPlaylist = true },
                        onEdit = { editingPlaylist = it },
                        onDelete = { deletingPlaylist = it },
                        topContentPadding = topPadding,
                        bottomContentPadding = bottomContentPadding,
                    )
                    else -> {
                        val composerPage = openComposer.takeIf { composerOpen && !albumOpen }
                        val composerAlbums = remember(composerPage, albums) { composerPage?.let { composerAlbumsOf(it, albums) }.orEmpty() }
                        val shownAlbums = remember(composerAlbums, query) {
                            if (query.isBlank()) composerAlbums else composerAlbums.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
                        }
                        val showsAlbums = composerPage != null && composerShowsAlbums
                        val header: @Composable () -> Unit = when {
                            albumOpen && openAlbum != null -> {
                                {
                                    CollectionHeader(
                                        title = openAlbum.title,
                                        subtitle = listOfNotNull(
                                            openAlbum.artist,
                                            openAlbum.year.takeIf { it > 0 }?.toString(),
                                            "${openAlbum.tracks.size} 首",
                                            formatTotalDuration(openAlbum.durationMs),
                                        ).joinToString(" · "),
                                        cover = { TrackArtwork(openAlbum.cover, Modifier.size(128.dp).sharedAlbumCover(openAlbum.key), 18.dp, decodeEdge = 512) },
                                        onBack = { albumKey = null },
                                        tracks = displayedTracks,
                                        onPlay = { playAllFromList(displayedTracks) },
                                        onShuffle = { shuffleList(displayedTracks) },
                                        sortMode = null,
                                        onSortMode = onSortMode,
                                    )
                                }
                            }
                            composerOpen && openComposer != null -> {
                                {
                                    CollectionHeader(
                                        title = openComposer.name,
                                        subtitle = openComposer.credit?.let { "${openComposer.tracks.size} 首 · 作曲 $it" } ?: "${openComposer.tracks.size} 首 · 作曲",
                                        cover = { CoverMosaic(openComposer.tracks.take(4), Modifier.size(112.dp), 18.dp, openComposer.name) },
                                        onBack = { composerKey = null },
                                        tracks = displayedTracks,
                                        onFanCard = { track -> playFromList(displayedTracks, displayedTracks.indexOf(track).coerceAtLeast(0)) },
                                        onPlay = { playAllFromList(displayedTracks) },
                                        onShuffle = { shuffleList(displayedTracks) },
                                        sortMode = state.librarySortMode.takeIf { !showsAlbums },
                                        sortDescending = state.librarySortDescending,
                                        onSortMode = onSortMode,
                                        tabs = {
                                            PillTabs(
                                                listOf(false to "单曲 ${openComposer.tracks.size}", true to "专辑 ${composerAlbums.size}"),
                                                composerShowsAlbums,
                                                { composerShowsAlbums = it; selection.clear() },
                                                contentPadding = PaddingValues(0.dp),
                                            )
                                        },
                                    )
                                }
                            }
                            folderOpen -> {
                                {
                                    val folderTracks = remember(state.tracks, libraryFolderId) {
                                        state.tracks.filter {
                                            if (libraryFolderId == "") it.folderId.isNullOrBlank() else it.folderId == libraryFolderId
                                        }
                                    }
                                    val path = folderTracks.firstOrNull()?.folderPath?.ifBlank { null } ?: "未分类文件"
                                    CollectionHeader(
                                        title = folderName(path),
                                        subtitle = "${folderTracks.size} 首 · $path",
                                        cover = { CoverMosaic(folderTracks.take(4), Modifier.size(112.dp), 18.dp, path) },
                                        onBack = { onFolder(null) },
                                        tracks = displayedTracks,
                                        onFanCard = { track -> playFromList(displayedTracks, displayedTracks.indexOf(track).coerceAtLeast(0)) },
                                        onPlay = { playAllFromList(displayedTracks) },
                                        onShuffle = { shuffleList(displayedTracks) },
                                        sortMode = state.librarySortMode,
                                        onSortMode = onSortMode,
                                    )
                                }
                            }
                            selectedPlaylist != null && playlistOpen -> {
                                {
                                    val playlistTracks = remember(selectedPlaylist.trackIds, tracksById) { selectedPlaylist.trackIds.distinct().mapNotNull(tracksById::get) }
                                    CollectionHeader(
                                        title = selectedPlaylist.name,
                                        subtitle = playlistFilter?.let { "筛选：${PlaylistFilter.label(it)} · ${displayedTracks.size} / ${playlistTracks.size} 首" }
                                            ?: "${playlistTracks.size} 首 · ${formatTotalDuration(playlistTracks.sumOf { it.durationMs })}",
                                        cover = { CoverMosaic(playlistTracks.take(4), Modifier.size(112.dp), 18.dp, selectedPlaylist.id) },
                                        onBack = { onPlaylist(null) },
                                        tracks = displayedTracks,
                                        onFanCard = { track -> playFromList(displayedTracks, displayedTracks.indexOf(track).coerceAtLeast(0)) },
                                        onPlay = { playAllFromList(displayedTracks) },
                                        onShuffle = { shuffleList(displayedTracks) },
                                        sortMode = playlistSort,
                                        sortDescending = playlistDesc,
                                        customDescending = playlistCustomDesc,
                                        onSortMode = { mode ->
                                            if (playlistSort == mode) playlistDesc = !playlistDesc
                                            else { playlistSort = mode; playlistDesc = mode.defaultDescending }
                                        },
                                        onCustomOrder = {
                                            if (playlistSort == null) playlistCustomDesc = !playlistCustomDesc
                                            else { playlistSort = null; playlistCustomDesc = false }
                                        },
                                        extraAction = {
                                            OlbyineIconButton(Icons.Rounded.FilterList, if (playlistFilter != null) "筛选中：${PlaylistFilter.label(playlistFilter!!)}" else "筛选歌曲", { filterSheet = true })
                                            OlbyineIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "添加整个流媒体歌单", { onAddStreamedPlaylist(selectedPlaylist.id) })
                                            OlbyineIconButton(Icons.Rounded.Add, "管理歌单歌曲", { addingSongs = true })
                                        },
                                    )
                                }
                            }
                            else -> {
                                {
                                    CollectionActions(
                                        count = displayedTracks.size,
                                        totalMs = remember(displayedTracks) { displayedTracks.sumOf { it.durationMs } },
                                        enabled = displayedTracks.isNotEmpty(),
                                        onPlay = { playAllFromList(displayedTracks) },
                                        onShuffle = { shuffleList(displayedTracks) },
                                    )
                                }
                            }
                        }
                        val empty: (@Composable () -> Unit)? = if (if (showsAlbums) shownAlbums.isNotEmpty() else displayedTracks.isNotEmpty()) null else {
                            {
                                when {
                                    showsAlbums && query.isEmpty() -> EmptyState(Icons.Rounded.Album, "没有专辑", message = "这位作曲人的歌都没有写专辑名")
                                    query.isNotEmpty() -> EmptyState(Icons.Rounded.Search, "没有找到「$query」", message = "换个关键词试试")
                                    section == LibrarySection.ALL -> EmptyState(
                                        Icons.Rounded.LibraryMusic,
                                        "音乐库还是空的",
                                        message = "导入本地音频文件，或扫描整个文件夹",
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            PillButton("选择文件", onImportAudio, icon = Icons.Rounded.AudioFile)
                                            PillButton("扫描文件夹", onImportFolder, icon = Icons.Rounded.FolderOpen, style = PillStyle.TONAL)
                                        }
                                    }
                                    section == LibrarySection.FAVORITES -> EmptyState(
                                        Icons.Rounded.FavoriteBorder,
                                        "还没有收藏",
                                        message = "在播放页点亮爱心，喜欢的歌会出现在这里",
                                    )
                                    playlistOpen -> EmptyState(
                                        Icons.AutoMirrored.Rounded.QueueMusic,
                                        "歌单还是空的",
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            PillButton("添加歌曲", { addingSongs = true }, icon = Icons.Rounded.Add)
                                            PillButton(
                                                "整个歌单",
                                                { selectedPlaylist?.let { onAddStreamedPlaylist(it.id) } },
                                                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                                style = PillStyle.TONAL,
                                            )
                                        }
                                    }
                                    else -> EmptyState(Icons.Rounded.FolderOpen, "这里还没有歌曲")
                                }
                            }
                        }
                        if (state.libraryViewMode == LibraryViewMode.TILES && !albumOpen && !composerOpen && displayedTracks.isNotEmpty() && !selection.active) {
                            val currentId = state.currentTrack?.id
                            val wallItems = remember(displayedTracks, currentId) {
                                displayedTracks.map { WallItem(it.id, it.title, it.artist, it, it.id == currentId) }
                            }
                            TileWall(
                                newItems = wallItems,
                                playback = state.playback,
                                onClick = { index -> playFromList(displayedTracks, index) },
                                topContentPadding = topPadding,
                                bottomContentPadding = bottomContentPadding,
                                header = header,
                                revealIndex = revealTrackId?.let { request -> displayedTracks.indexOfFirst { it.id == request.trackId } }?.takeIf { it >= 0 },
                                onRevealed = onRevealHandled,
                            )
                        } else WithAlbumColumns(composerPage != null) { columns -> TrackCollection(
                            tracks = displayedTracks,
                            keys = state.trackKeys,
                            viewMode = if (albumOpen || composerOpen || state.libraryViewMode == LibraryViewMode.TILES) LibraryViewMode.LIST else state.libraryViewMode,
                            sortMode = if (playlistOpen) playlistSort
                                else if (state.libraryCustomOrder && (section == LibrarySection.ALL || section == LibrarySection.FAVORITES)) null
                                else state.librarySortMode,
                            libraryReorder = if (state.libraryCustomOrder && (section == LibrarySection.ALL || section == LibrarySection.FAVORITES)) onReorderLibrary else null,
                            indexEnabled = section == LibrarySection.ALL || section == LibrarySection.FAVORITES,
                            albumStyle = albumOpen,
                            currentTrackId = state.currentTrack?.id,
                            isPlaying = state.playback.isPlaying,
                            callbacks = callbacks,
                            selection = selection,
                            onPlayTracks = playFromList,
                            header = header,
                            empty = empty,
                            revealId = revealTrackId,
                            onRevealed = onRevealHandled,
                            topContentPadding = topPadding,
                            bottomContentPadding = bottomContentPadding,
                            scrollMemory = composerPage?.let { composerScroll.getOrPut(it.name) { ScrollMemory() } },
                            albumCards = if (!showsAlbums) null else AlbumCards(
                                albums = shownAlbums,
                                playingTrackId = state.currentTrack?.id?.takeIf { state.playback.isPlaying },
                                columns = columns,
                                onAlbum = { albumKey = it.key },
                            ),
                        ) }
                    }
                }
                }
            }
            }
        }
        }

        val barAlpha by rememberUpdatedState(rememberBarAlpha(24.dp) { scrolled.floatValue })
        val headerDynamics = remember(statusBarPx) {
            GlassDynamics(
                visibleHeight = { statusBarPx + headerContentPx + headerOffset.floatValue },
                materialAlpha = { barAlpha() },
            )
        }
        val material = LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL
        val scrollEdge = headerSource != null && scrollEdgeBar()
        val headerPlate = when {
            headerSource == null || scrollEdge -> Modifier
            miuixStyle() -> Modifier.hyperTopFrost(headerSource, headerDynamics)
            else -> Modifier.glass(headerSource, frosted, dynamics = headerDynamics)
        }
        Box(Modifier.fillMaxWidth().then(headerPlate)) {
        // 只裁滚走的标题。渐变始终从屏幕顶部取景，折叠到底仍覆盖状态栏和过渡带。
        if (couiHeader != null) CouiTopFrost(
            source = couiHeader,
            modifier = Modifier.matchParentSize().layout { measurable, constraints ->
                val shift = headerOffset.floatValue.coerceIn(-collapsiblePx.toFloat(), 0f).toInt()
                val height = (constraints.maxHeight + shift).coerceAtLeast(0)
                val plate = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                layout(constraints.maxWidth, constraints.maxHeight) { plate.place(0, 0) }
            },
            reveal = { barAlpha() },
        )
        if (headerSource != null && scrollEdge) {
            val covered by remember { derivedStateOf { scrolled.floatValue > 4f || bounce.visible } }
            ScrollEdge(
                headerSource, topPadding, with(density) { statusBarPx.toDp() },
                progress = rememberHeaderReveal(covered),
                shift = { headerOffset.floatValue.coerceIn(-collapsiblePx.toFloat(), 0f) },
            )
        }
        headerSource?.fallThrough(LocalContentGlass.current)
        androidx.compose.runtime.CompositionLocalProvider(LocalGlassSource provides headerSource) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = with(density) { statusBarPx.toDp() })
                    .onSizeChanged { headerContentPx = it.height }
                    .graphicsLayer {
                        val offset = headerOffset.floatValue.coerceIn(-collapsiblePx.toFloat(), 0f)
                        translationY = offset
                        clip = true
                        shape = TopInsetShape(-offset)
                        if (material && collapsiblePx > 0) {
                            alpha = (1f + headerOffset.floatValue / collapsiblePx * 1.4f).coerceIn(0f, 1f)
                        }
                    },
            ) {
                Column(Modifier.fillMaxWidth().onSizeChanged { collapsiblePx = it.height }) {
                    AnimatedContent(
                        targetState = when {
                            selection.active -> HeaderMode.SELECTING
                            searchOpen -> HeaderMode.SEARCHING
                            else -> HeaderMode.TITLE
                        },
                        transitionSpec = {
                            (fadeIn(tween(200)) + scaleIn(initialScale = .97f, animationSpec = tween(220, easing = OlbyineTokens.Motion.easeOut)))
                                .togetherWith(fadeOut(tween(120)))
                                .using(SizeTransform(clip = false))
                        },
                        label = "library-header",
                    ) { mode ->
                        when (mode) {
                            HeaderMode.SELECTING -> SelectionBar(
                                count = selection.ids.size,
                                total = displayedTracks.size,
                                onClose = { selection.clear() },
                                onSelectAll = {
                                    haptics.tick(HapticArea.SCRUB)
                                    selection.ids = if (selection.ids.size == displayedTracks.size) emptySet() else displayedTracks.mapTo(HashSet()) { it.id }
                                },
                                onAddToPlaylist = { addSelectionToPlaylist = true },
                                onDelete = { confirmDelete = true },
                            )
                            HeaderMode.SEARCHING -> SearchHeader(
                                value = state.search,
                                onValueChange = onSearch,
                                scope = when {
                                    section == LibrarySection.ALL -> null
                                    albumOpen && openAlbum != null -> openAlbum.title
                                    composerOpen && openComposer != null -> openComposer.name
                                    playlistOpen && selectedPlaylist != null -> selectedPlaylist.name
                                    folderOpen -> remember(state.tracks, state.libraryFolderId) {
                                        val id = state.libraryFolderId
                                        val path = state.tracks.firstOrNull { if (id == "") it.folderId.isNullOrBlank() else it.folderId == id }?.folderPath
                                        path?.ifBlank { null }?.let(::folderName) ?: "未分类文件"
                                    }
                                    else -> section.label
                                },
                                onScopeClear = { selectSection(LibrarySection.ALL) },
                                onClose = {
                                    searchOpen = false
                                    onSearch("")
                                    focusManager.clearFocus()
                                },
                            )
                            HeaderMode.TITLE -> TitleHeader(
                                section = section,
                                count = when {
                                    section == LibrarySection.ALBUMS && !albumOpen -> remember(albums, albumGroups.assignment, albumGroupId) {
                                        albums.count { (albumGroups.assignment[it.key] ?: AlbumGroupStore.DEFAULT) == albumGroupId }
                                    }
                                    section == LibrarySection.COMPOSERS && !composerOpen -> composers.size
                                    section == LibrarySection.FOLDERS && !folderOpen -> remember(state.tracks) {
                                        state.tracks.mapTo(HashSet()) { it.folderId.orEmpty() }.size
                                    }
                                    section == LibrarySection.PLAYLISTS && !playlistOpen -> state.playlists.size
                                    else -> displayedTracks.size
                                },
                                favoriteCount = favoriteCount,
                                showsTracks = showsTracks,
                                viewMode = state.libraryViewMode,
                                sortMode = if (playlistOpen) playlistSort else if (libraryCustom) null else state.librarySortMode,
                                sortDescending = if (playlistOpen) playlistDesc else state.librarySortDescending,
                                canSelect = showsTracks && displayedTracks.isNotEmpty() && !(composerOpen && !albumOpen && composerShowsAlbums),
                                onSection = selectSection,
                                onSortMode = { mode ->
                                    haptics.tick(HapticArea.MENUS)
                                    if (playlistOpen) {
                                        if (playlistSort == mode) playlistDesc = !playlistDesc
                                        else { playlistSort = mode; playlistDesc = mode.defaultDescending }
                                    } else onSortMode(mode)
                                },
                                customDescending = if (playlistOpen) playlistCustomDesc else null,
                                onCustomOrder = if (playlistOpen) {
                                    {
                                        haptics.tick(HapticArea.MENUS)
                                        if (playlistSort == null) playlistCustomDesc = !playlistCustomDesc
                                        else { playlistSort = null; playlistCustomDesc = false }
                                    }
                                } else if (libraryCustomSection) {
                                    { haptics.tick(HapticArea.MENUS); onLibraryCustomOrder() }
                                } else null,
                                onViewMode = onViewMode,
                                albumStyle = if (section == LibrarySection.ALBUMS && !albumOpen) state.settings.albumStyle else null,
                                onAlbumStyle = { style -> haptics.tick(HapticArea.MENUS); onAlbumStyle(style) },
                                albumSort = if (section == LibrarySection.ALBUMS && !albumOpen) albumSortMode else null,
                                albumSortDescending = state.settings.albumSortDescending,
                                onAlbumSort = { mode ->
                                    haptics.tick(HapticArea.MENUS)
                                    val desc = when {
                                        mode == AlbumSortMode.CUSTOM -> false
                                        mode == albumSortMode -> !state.settings.albumSortDescending
                                        else -> mode.defaultDescending
                                    }
                                    onAlbumSort(mode.key, desc)
                                },
                                onSearch = { searchOpen = true },
                                onStartSelection = { displayedTracks.firstOrNull()?.let { selection.ids = setOf(it.id) } },
                                onImportAudio = onImportAudio,
                                onImportFolder = onImportFolder,
                                onImportLyrics = { onImportLyrics(null) },
                                onCreatePlaylist = { creatingPlaylist = true },
                                onImportNetease = onImportNeteasePlaylist,
                                onExternalLyrics = onExternalLyrics,
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    section == LibrarySection.ALBUMS && !albumOpen && !selection.active,
                    enter = expandVertically(tween(260, easing = OlbyineTokens.Motion.easeOut)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(220, easing = OlbyineTokens.Motion.easeOut)) + fadeOut(tween(140)),
                ) {
                    AlbumGroupTabs(
                        groups = albumGroups.groups,
                        selected = albumGroupId,
                        drag = groupDrag,
                        onSelect = { id -> albumGroupId = id },
                        onAdd = { creatingGroup = true },
                        onManage = { managingGroup = it },
                        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                    )
                }
                AnimatedVisibility(
                    importProgress != null || state.importing,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    ImportProgressBar(importProgress)
                }
                Spacer(Modifier.height(6.dp + BarEdge))
            }
        }
        }
        // 拖动中的专辑画在顶栏之上，才能拖到分组按钮那里
        AlbumDragGhost(groupDrag)
    }
    // 开始拖专辑时把收起的顶栏放出来，分组按钮才看得见
    LaunchedEffect(groupDrag.album?.key) {
        if (groupDrag.album == null || headerOffset.floatValue >= 0f) return@LaunchedEffect
        androidx.compose.animation.core.animate(headerOffset.floatValue, 0f, animationSpec = tween(260, easing = OlbyineTokens.Motion.easeOut)) { value, _ ->
            headerOffset.floatValue = value
        }
    }

    if (creatingGroup) AlbumGroupNameDialog("新建分组", "", { creatingGroup = false }) { name ->
        AlbumGroupStore.create(name)
        creatingGroup = false
    }
    managingGroup?.let { group ->
        AlbumGroupManageDialog(
            group = group,
            albumCount = albumGroups.assignment.count { it.value == group.id },
            onDismiss = { managingGroup = null },
            onRename = { managingGroup = null; renamingGroup = group },
            onDelete = {
                managingGroup = null
                if (albumGroupId == group.id) albumGroupId = AlbumGroupStore.DEFAULT
                AlbumGroupStore.delete(group.id)
            },
        )
    }
    renamingGroup?.let { group ->
        AlbumGroupNameDialog("重命名分组", group.name, { renamingGroup = null }) { name ->
            AlbumGroupStore.rename(group.id, name)
            renamingGroup = null
        }
    }

    if (creatingPlaylist) PlaylistNameDialog("新建歌单", "", { creatingPlaylist = false }) { name ->
        section = LibrarySection.PLAYLISTS
        onFilter(LibraryFilter.ALL)
        onCreatePlaylist(name); creatingPlaylist = false
    }
    editingPlaylist?.let { playlist ->
        PlaylistNameDialog("重命名歌单", playlist.name, { editingPlaylist = null }) { name ->
            onRenamePlaylist(playlist.id, name); editingPlaylist = null
        }
    }
    deletingPlaylist?.let { playlist ->
        OlbyineDialog(
            onDismissRequest = { deletingPlaylist = null },
            title = "删除歌单？",
            confirmButton = {
                GlassTextButton(destructive = true, onClick = { onDeletePlaylist(playlist.id); deletingPlaylist = null }) {
                    Text("删除")
                }
            },
            dismissButton = {
            val close = LocalGlassDialogDismiss.current ?: { deletingPlaylist = null }
            GlassTextButton(onClick = close) { Text("取消") }
        },
        ) { Text("删除「${playlist.name}」只会移除歌单，歌曲仍保留在音乐库。") }
    }
    if (addingSongs && selectedPlaylist != null) {
        PlaylistSongsDialog(selectedPlaylist, remember(tracksById) { tracksById.values.toList() },
            onDismiss = { addingSongs = false }, onAdd = onAddToPlaylist, onRemove = onRemoveFromPlaylist,
            onAddStreamed = { onAddStreamedPlaylist(selectedPlaylist.id) })
    }
    if (confirmDelete) {
        val count = selection.ids.size
        OlbyineDialog(
            onDismissRequest = { confirmDelete = false },
            title = "移除 $count 首歌曲？",
            confirmButton = {
                GlassTextButton(destructive = true, onClick = {
                    haptics.heavy(HapticArea.MENUS)
                    onDeleteTracks(selection.ids)
                    selection.clear()
                    confirmDelete = false
                }) { Text("移除") }
            },
            dismissButton = {
                val close = LocalGlassDialogDismiss.current ?: { confirmDelete = false }
                GlassTextButton(onClick = close) { Text("取消") }
            },
        ) { Text("这些歌曲会从音乐库和歌单中移除，原音频文件不会被删除。") }
    }
    if (addSelectionToPlaylist) {
        OlbyineDialog(
            onDismissRequest = { addSelectionToPlaylist = false },
            title = "加入歌单",
            confirmButton = {
                val close = LocalGlassDialogDismiss.current ?: { addSelectionToPlaylist = false }
                GlassTextButton(onClick = close) { Text("取消") }
            },
        ) {
            if (state.playlists.isEmpty()) Text("还没有歌单。点击右上角的 + 新建一个。")
            else LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.heightIn(max = 340.dp)) {
                items(state.playlists, key = Playlist::id) { playlist ->
                    LibraryListRow(
                        itemMotion().fillMaxWidth().clip(softCorner(12.dp)).clickable {
                            onAddTracksToPlaylist(playlist.id, displayedTracks.filter { it.id in selection.ids }.map { it.id })
                            selection.clear()
                            addSelectionToPlaylist = false
                        },
                        padding = PaddingValues(horizontal = 6.dp, vertical = 12.dp),
                    ) {
                        StyledIcon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${playlist.trackIds.size} 首", style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private enum class HeaderMode { TITLE, SEARCHING, SELECTING }

/** 排序菜单里的一项；descending 为 null 时不显示升降序箭头（专辑的自定义顺序）。 */
private class SortChoice(val label: String, val active: Boolean, val descending: Boolean?, val onClick: () -> Unit)

internal enum class AlbumSortMode(val key: String, val label: String, val defaultDescending: Boolean = false) {
    CUSTOM("custom", "自定义顺序"),
    TITLE("title", "专辑名"),
    ARTIST("artist", "艺术家"),
    YEAR("year", "发行年份", true),
    RECENT("recent", "最近导入", true),
    PLAYS("plays", "播放次数", true),
    TRACKS("tracks", "歌曲数", true),
    ;

    companion object {
        fun of(key: String): AlbumSortMode = entries.firstOrNull { it.key == key } ?: TITLE
    }
}

/** 专辑排序；未知专辑始终排在最后，自定义顺序里没排过的新专辑接在后面（按专辑名）。 */
internal fun sortAlbums(albums: List<Album>, mode: AlbumSortMode, descending: Boolean, order: List<String>): List<Album> {
    if (mode == AlbumSortMode.CUSTOM) {
        val position = order.withIndex().associate { (index, key) -> key to index }
        return albums.sortedWith(compareBy<Album> { position[it.key] ?: Int.MAX_VALUE }.thenBy { it.title == "未知专辑" }.thenBy { SortKeys.of(it.title) })
    }
    val comparator: Comparator<Album> = when (mode) {
        AlbumSortMode.ARTIST -> compareBy<Album> { SortKeys.of(it.artist) }.thenBy { SortKeys.of(it.title) }
        AlbumSortMode.YEAR -> compareBy<Album> { it.year }.thenBy { SortKeys.of(it.title) }
        AlbumSortMode.RECENT -> compareBy<Album> { album -> album.tracks.maxOf { it.addedAt } }.thenBy { SortKeys.of(it.title) }
        AlbumSortMode.PLAYS -> compareBy<Album> { album -> album.tracks.sumOf { it.playCount } }.thenBy { SortKeys.of(it.title) }
        AlbumSortMode.TRACKS -> compareBy<Album> { it.tracks.size }.thenBy { SortKeys.of(it.title) }
        else -> compareBy<Album> { SortKeys.of(it.title) }.thenBy { SortKeys.of(it.artist) }
    }
    val unknownLast = compareBy<Album> { it.title == "未知专辑" }
    return albums.sortedWith(unknownLast.then(if (descending) comparator.reversed() else comparator))
}

private class LibraryOption(val label: String, val icon: ImageVector, val selected: Boolean, val invoke: () -> Unit)

/** 业务回调不放进 items，避免播放信息刷新时 COUI 误以为列表变了，收起正在滑选的子菜单。 */
@Composable
private fun CouiLibraryMenu(
    expanded: Boolean,
    dismiss: () -> Unit,
    categories: List<LibraryOption>,
    sorts: List<SortChoice>?,
    views: List<LibraryOption>,
    canSelect: Boolean,
    select: (() -> Unit)?,
) {
    val actions = ArrayList<() -> Unit>()
    fun action(block: () -> Unit): Int {
        actions.add(block)
        return actions.lastIndex
    }
    val primary = MaterialTheme.colorScheme.primary
    fun LibraryOption.item(divider: Boolean = false) = CouiMenuItem(
        action(invoke), label, icon, selected, dividerBefore = divider, iconTint = primary.takeIf { selected },
    )
    val items = buildList {
        categories.forEach { add(it.item()) }
        if (!sorts.isNullOrEmpty()) {
            val current = sorts.firstOrNull { it.active }
            val direction = current?.descending?.let { if (it) " ↓" else " ↑" }.orEmpty()
            add(CouiMenuItem(
                -1, listOfNotNull("排序", current?.label).joinToString(" · ") + direction,
                Icons.AutoMirrored.Rounded.Sort, dividerBefore = true,
                children = sorts.map { choice ->
                    val icon = choice.descending?.let { if (it) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward }
                    CouiMenuItem(action(choice.onClick), choice.label, icon, choice.active,
                        iconTint = primary.takeIf { choice.active })
                },
            ))
        }
        views.forEachIndexed { index, option -> add(option.item(divider = index == 0)) }
        if (select != null) add(CouiMenuItem(action(select), "多选", Icons.Rounded.DoneAll, enabled = canSelect, dividerBefore = true))
    }
    val haptics = rememberHaptics()
    LaunchedEffect(expanded) { if (expanded) haptics.light(HapticArea.MENUS) }
    val latestActions by rememberUpdatedState(actions)
    com.itos.coui.menu.Menu(
        modifier = Modifier.couiPanelMask(com.itos.coui.menu.CouiMenuDefaults.shape, outerClip = true),
        expanded = expanded, onDismissRequest = dismiss, items = items,
        headerText = "分类", headerTextAlign = androidx.compose.ui.text.style.TextAlign.Start,
        showSelectionCheckmark = true,
        onItemClick = { item ->
            if (expanded && item.enabled) latestActions.getOrNull(item.value)?.let { runAction ->
                haptics.click(HapticArea.MENUS)
                dismiss()
                runAction()
            }
        },
    )
}

@Composable
private fun TitleHeader(
    section: LibrarySection,
    count: Int,
    favoriteCount: Int,
    showsTracks: Boolean,
    viewMode: LibraryViewMode,
    sortMode: LibrarySortMode?,
    sortDescending: Boolean,
    /** null：自定义顺序不分升降序（全部歌曲） */
    customDescending: Boolean?,
    canSelect: Boolean,
    onSection: (LibrarySection) -> Unit,
    onSortMode: (LibrarySortMode) -> Unit,
    onCustomOrder: (() -> Unit)?,
    onViewMode: (LibraryViewMode) -> Unit,
    albumStyle: String?,
    onAlbumStyle: (String) -> Unit,
    albumSort: AlbumSortMode? = null,
    albumSortDescending: Boolean = false,
    onAlbumSort: (AlbumSortMode) -> Unit = {},
    onSearch: () -> Unit,
    onStartSelection: () -> Unit,
    onImportAudio: () -> Unit,
    onImportFolder: () -> Unit,
    onImportLyrics: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportNetease: () -> Unit,
    onExternalLyrics: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var sortExpanded by remember(menu) { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val openMenu = { menu = true }
    val unit = when (section) {
        LibrarySection.ALBUMS -> "张"
        LibrarySection.COMPOSERS, LibrarySection.PLAYLISTS -> "个"
        LibrarySection.FOLDERS -> if (showsTracks) "首" else "个"
        else -> "首"
    }
    // 歌曲列表用曲目排序；专辑网格用专辑排序。两者共用同一块可展开的「排序」
    val sortChoices: List<SortChoice>? = when {
        albumSort != null -> AlbumSortMode.entries.map { mode ->
            val active = mode == albumSort
            SortChoice(
                mode.label,
                active,
                if (mode == AlbumSortMode.CUSTOM) null else if (active) albumSortDescending else mode.defaultDescending,
            ) { onAlbumSort(mode) }
        }
        showsTracks -> buildList {
            if (onCustomOrder != null) {
                val active = sortMode == null
                add(SortChoice("自定义顺序", active, customDescending?.let { if (active) it else false }) { onCustomOrder() })
            }
            LibrarySortMode.entries.forEach { mode ->
                val active = mode == sortMode
                add(SortChoice(mode.label, active, if (active) sortDescending else mode.defaultDescending) { onSortMode(mode) })
            }
        }
        else -> null
    }
    val categories = LibrarySection.entries.map { item ->
        val icon = when (item) {
            LibrarySection.ALL -> Icons.Rounded.MusicNote
            LibrarySection.FAVORITES -> Icons.Rounded.Favorite
            LibrarySection.ALBUMS -> Icons.Rounded.Album
            LibrarySection.COMPOSERS -> Icons.Rounded.EditNote
            LibrarySection.FOLDERS -> Icons.Rounded.FolderOpen
            LibrarySection.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
        }
        val label = if (item == LibrarySection.FAVORITES && favoriteCount > 0) "收藏 · $favoriteCount" else item.label
        LibraryOption(label, icon, item == section) { onSection(item) }
    }
    val views = buildList {
        if (albumStyle != null) {
            add(LibraryOption("网格", Icons.Rounded.GridView, albumStyle == "grid") { onAlbumStyle("grid") })
            add(LibraryOption("Cover Flow（iPod）", Icons.Rounded.ViewCarousel, albumStyle == "coverflow") { onAlbumStyle("coverflow") })
            add(LibraryOption("球形（可旋转）", Icons.Rounded.Public, albumStyle == "sphere") { onAlbumStyle("sphere") })
        }
        if (showsTracks) {
            add(LibraryOption("列表", Icons.AutoMirrored.Rounded.ViewList, viewMode == LibraryViewMode.LIST) { onViewMode(LibraryViewMode.LIST) })
            add(LibraryOption("网格", Icons.Rounded.GridView, viewMode == LibraryViewMode.GRID) { onViewMode(LibraryViewMode.GRID) })
            add(LibraryOption("磁贴墙", Icons.Rounded.Dashboard, viewMode == LibraryViewMode.TILES) { onViewMode(LibraryViewMode.TILES) })
        }
    }
    LibraryTitleBar("${section.label} · $count $unit", openMenu) {
        ButtonGroup(8.dp) {
            OlbyineIconButton(Icons.Rounded.Search, "搜索", {
                haptics.light(HapticArea.MENUS)
                onSearch()
            })
            Box {
                OlbyineIconButton(Icons.Rounded.Tune, "分类与排序", openMenu)
                if (couiStockMenuAvailable()) {
                    CouiLibraryMenu(menu, { menu = false }, categories, sortChoices, views, canSelect,
                        if (showsTracks) onStartSelection else null)
                } else OlbyineDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalMenuChecks provides true) {
                    MenuLabel("分类")
                    categories.forEach { option ->
                        GlassMenuItem(option.label, { menu = false; option.invoke() },
                            icon = option.icon, selected = option.selected)
                    }
                    if (sortChoices != null) {
                        val current = sortChoices.firstOrNull { it.active }?.takeIf { albumSort != null || sortMode != null }
                        MenuDivider()
                        if (miuixStyle() || couiStyle()) {
                            GlassMenuItem(
                                listOfNotNull("排序", current?.label).joinToString(" · "),
                                { sortExpanded = !sortExpanded },
                                icon = Icons.AutoMirrored.Rounded.Sort,
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        current?.descending?.let { desc ->
                                            StyledIcon(if (desc) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                                                if (desc) "降序" else "升序", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        StyledIcon(if (sortExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                            if (sortExpanded) "收起排序" else "展开排序", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                            )
                        } else Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp)
                                .clip(softCorner(12.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = if (sortExpanded) "收起排序" else "展开排序",
                                ) {
                                    haptics.click(HapticArea.MENUS)
                                    sortExpanded = !sortExpanded
                                }
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "排序",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (current != null) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    current.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                current.descending?.let { desc ->
                                    Spacer(Modifier.width(2.dp))
                                    StyledIcon(
                                        if (desc) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                                        if (desc) "降序" else "升序",
                                        Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            StyledIcon(
                                if (sortExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                if (sortExpanded) "收起排序" else "展开排序",
                                Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AnimatedVisibility(
                            visible = sortExpanded,
                            enter = expandVertically(spring(dampingRatio = 1f, stiffness = 600f)) +
                                fadeIn(tween(160, delayMillis = 40)),
                            exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 700f)),
                        ) {
                            Column {
                                sortChoices.forEach { choice ->
                                    GlassMenuItem(
                                        choice.label,
                                        choice.onClick,
                                        selected = choice.active,
                                        trailing = choice.descending?.let { desc ->
                                            {
                                                StyledIcon(
                                                    if (desc) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                                                    if (desc) "降序" else "升序",
                                                    Modifier.size(18.dp),
                                                    tint = if (choice.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (views.isNotEmpty()) {
                        MenuDivider()
                        MenuLabel(if (albumStyle != null) "专辑样式" else "视图")
                        views.forEach { option ->
                            GlassMenuItem(option.label, { menu = false; option.invoke() },
                                icon = option.icon, selected = option.selected)
                        }
                    }
                    if (showsTracks) {
                        MenuDivider()
                        GlassMenuItem("多选", { menu = false; onStartSelection() }, icon = Icons.Rounded.DoneAll, enabled = canSelect)
                    }
                    }
                }
            }
            AddMenu(onImportAudio, onImportFolder, onImportLyrics, onCreatePlaylist, onImportNetease, onExternalLyrics)
        }
    }
}

@Composable
private fun MenuLabel(text: String) {
    val margin = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)
    if (miuixStyle()) {
        top.yukonga.miuix.kmp.basic.SmallTitle(text, insideMargin = margin)
        return
    }
    if (couiStyle()) {
        com.itos.coui.text.Text(Modifier.padding(margin), text, com.itos.coui.text.CouiTextKind.GroupTitle, MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text(
        text,
        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SearchHeader(
    value: String,
    onValueChange: (String) -> Unit,
    /** 现在只在哪一块里搜，搜全部时是 null */
    scope: String?,
    onScopeClear: () -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val lastScope = remember { arrayOf("") }
    if (scope != null) lastScope[0] = scope
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OlbyineSearchField(
            value = value,
            onValueChange = onValueChange,
            placeholder = "搜索歌曲、艺术家或专辑",
            modifier = Modifier.weight(1f).focusRequester(focus),
            token = if (!LocalGlasmio.current) null else ({
                AnimatedVisibility(scope != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                    Box(Modifier.padding(end = 8.dp)) { SearchToken(lastScope[0], onScopeClear) }
                }
            }),
        )
        GlassTextButton(onClick = onClose) { Text("取消") }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    total: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDelete: () -> Unit,
) {
    LibrarySelectionBar {
        GhostIconButton(Icons.Rounded.Close, "退出多选", onClose, glass = true)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text("已选择 $count 首", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            Text(
                if (count == total) "取消全选" else "全选（$total）",
                Modifier.clip(CircleShape).clickable(onClick = onSelectAll).padding(vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = controlAccent(),
            )
        }
        OlbyineIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "加入歌单", onAddToPlaylist)
        Spacer(Modifier.width(8.dp))
        OlbyineIconButton(
            Icons.Rounded.DeleteOutline,
            "从音乐库移除",
            onDelete,
            container = destructiveColor().copy(alpha = .14f),
            tint = destructiveColor(),
        )
    }
}

@Composable
private fun ImportProgressBar(progress: ImportProgress?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = OlbyineTokens.Spacing.page, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(progress?.phase ?: "正在导入…", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (progress != null && progress.total > 0) {
                Text(
                    "${progress.done} / ${progress.total}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (progress != null && progress.total > 0) {
            OlbyineProgressBar(
                progress = { progress.done.toFloat() / progress.total },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .14f),
            )
        } else {
            OlbyineProgressBar(
                null,
                Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .14f),
            )
        }
    }
}

@Composable
private fun AddMenu(
    onImportAudio: () -> Unit,
    onImportFolder: () -> Unit,
    onImportLyrics: () -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportNetease: () -> Unit,
    onExternalLyrics: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    Box {
        OlbyineIconButton(
            Icons.Rounded.Add,
            "添加",
            { expanded = true },
            container = MaterialTheme.colorScheme.primary.takeIf { LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL },
            tint = if (LocalStyleSpec.current.style == com.olbyine.music.data.UiStyle.MATERIAL) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            iconSize = 22.dp,
        )
        OlbyineDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            GlassMenuItem("选择音频文件", { expanded = false; onImportAudio() }, icon = Icons.Rounded.AudioFile)
            GlassMenuItem("扫描文件夹", { expanded = false; onImportFolder() }, icon = Icons.Rounded.FolderOpen)
            LocalOpenWebDav.current?.let { openWebDav ->
                GlassMenuItem("WebDAV / NAS", { expanded = false; openWebDav() }, icon = Icons.Rounded.Dns)
            }
            GlassMenuItem("导入同名歌词", { expanded = false; onImportLyrics() }, icon = Icons.Rounded.Lyrics)
            MenuDivider()
            GlassMenuItem("新建歌单", { expanded = false; onCreatePlaylist() }, icon = Icons.AutoMirrored.Rounded.PlaylistAdd)
            GlassMenuItem("导入网易云 / Spotify 歌单", { expanded = false; onImportNetease() }, icon = Icons.Rounded.CloudDownload)
            MenuDivider()
            GlassMenuItem("监听其他播放器", { expanded = false; onExternalLyrics() }, icon = Icons.Rounded.Headphones)
        }
    }
}

internal data class ComposerGroup(val name: String, val tracks: List<Track>, val credit: String? = null)

/**
 * 作曲人别名：网易云把「主名字」和「作曲署名」分开给（如 Nhato / Tatsuya Fukumuro），
 * 只有一个主名字配一个署名时，就把署名当成这个主名字的别名。
 * 这样文件标签里直接写本名的歌也会归到主名字下，不再单独成一个作曲人。
 */
internal object ComposerAliases {
    private class Snapshot(val tracks: List<Track>, val names: Map<String, String>)
    private var snapshot by mutableStateOf<Snapshot?>(null)
    val map: Map<String, String> get() = snapshot?.names.orEmpty()

    suspend fun prepare(tracks: List<Track>) {
        if (tracks.isEmpty() || snapshot?.tracks === tracks) return
        val names = withContext(Dispatchers.Default) { build(tracks) }
        // 取消的请求不再发布，曲目和别名在主线程一次替换。
        snapshot = Snapshot(tracks, names)
    }

    fun build(tracks: List<Track>): Map<String, String> {
        snapshot?.let { if (it.tracks === tracks) return it.names }
        val votes = HashMap<String, MutableMap<String, Int>>()
        tracks.forEach { track ->
            val primary = track.composer?.trim()?.takeIf { it.isNotEmpty() && it != "?" } ?: return@forEach
            val credit = track.composerCredit?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
            val names = com.olbyine.music.data.ComposerTags.split(primary)
            val credits = com.olbyine.music.data.ComposerTags.split(credit)
            if (names.size != 1 || credits.size != 1) return@forEach
            val alias = com.olbyine.music.data.ComposerTags.normalize(credits[0])
            if (alias.isEmpty() || alias == com.olbyine.music.data.ComposerTags.normalize(names[0])) return@forEach
            val counts = votes.getOrPut(alias) { HashMap() }
            counts[names[0]] = (counts[names[0]] ?: 0) + 1
        }
        return votes.mapValues { (_, counts) -> counts.maxBy { it.value }.key }
    }
}

@Composable
internal fun PrepareComposerAliases(tracks: List<Track>) {
    LaunchedEffect(tracks) { ComposerAliases.prepare(tracks) }
}

internal fun Track.composerNames(): List<String> = composerNames(ComposerAliases.map)

internal fun Track.composerNames(aliases: Map<String, String>): List<String> {
    // 只用艺人主名字（如 Nhato）；网易云补来的作曲署名（如本名 Tatsuya Fukumuro）只在没有主名字时兜底，
    // 署名本身仍会显示在作曲人详情页的副标题里；已知是某个主名字的本名时换成主名字
    val primary = composer?.trim()?.takeIf { it.isNotEmpty() && it != "?" }
    val source = primary ?: composerCredit?.trim()?.takeIf(String::isNotEmpty) ?: return emptyList()
    return com.olbyine.music.data.ComposerTags.split(source)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { aliases[com.olbyine.music.data.ComposerTags.normalize(it)] ?: it }
        .distinctBy { com.olbyine.music.data.ComposerTags.normalize(it) }
}

internal fun buildComposers(tracks: List<Track>): List<ComposerGroup> {
    val aliases = ComposerAliases.build(tracks)
    val spellings = LinkedHashMap<String, MutableMap<String, Int>>()
    val members = LinkedHashMap<String, LinkedHashMap<String, Track>>()
    tracks.forEach { track ->
        track.composerNames(aliases).forEach { name ->
            val key = com.olbyine.music.data.ComposerTags.normalize(name)
            if (key.isEmpty()) return@forEach
            val counts = spellings.getOrPut(key) { LinkedHashMap() }
            counts[name] = (counts[name] ?: 0) + 1
            members.getOrPut(key) { LinkedHashMap() }.putIfAbsent(track.id, track)
        }
    }
    return members.map { (key, songs) ->
        val list = songs.values
        val display = spellings[key].orEmpty().maxByOrNull { it.value }?.key.orEmpty()
        val credit = list.asSequence()
            .mapNotNull { it.composerCredit?.trim()?.takeIf(String::isNotEmpty) }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.takeIf { !it.equals(display, ignoreCase = true) }
        ComposerGroup(display, list.sortedWith(AlbumOrder), credit)
    }.filter { it.name.isNotBlank() && it.tracks.isNotEmpty() }
        .sortedBy { it.name.lowercase() }
}

@Composable
private fun ComposerGrid(
    composers: List<ComposerGroup>,
    query: String,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    onComposer: (ComposerGroup) -> Unit,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
) {
    val visible = remember(composers, query) {
        if (query.isBlank()) composers
        else composers.filter { it.name.contains(query, true) || it.tracks.any { track -> track.title.contains(query, true) } }
    }
    if (visible.isEmpty()) {
        EmptyState(
            Icons.Rounded.EditNote,
            if (query.isBlank()) "还没有作曲人信息" else "没有匹配的作曲人",
            modifier = Modifier.fillMaxSize().padding(top = topContentPadding, bottom = bottomContentPadding),
            message = if (query.isBlank()) "会先读歌曲文件里的作曲人标签，没有的再由网易云逐步补全" else null,
        )
        return
    }
    LazyVerticalGrid(
        overscrollEffect = pageOverscroll(),
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
        contentPadding = keyboardPadding(start = 14.dp, end = 14.dp, top = topContentPadding + 4.dp, bottom = bottomContentPadding + 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        gridItems(visible, key = { it.name }) { composer ->
            LibraryCard(
                Modifier.fillMaxWidth().clip(softCorner(20.dp)).clickable { onComposer(composer) },
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    CoverMosaic(composer.tracks.take(4), Modifier.fillMaxSize(), 16.dp, composer.name)
                }
                Text(
                    composer.name,
                    Modifier.padding(start = 2.dp, top = 8.dp),
                    style = libraryTitleStyle(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${composer.tracks.size} 首",
                    Modifier.padding(start = 2.dp),
                    style = librarySummaryStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    filtered: List<Album>,
    query: String,
    currentTrackId: String?,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    userScrollEnabled: Boolean = true,
    onAlbum: (Album) -> Unit,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    reorderable: Boolean = false,
    onReorder: (List<String>) -> Unit = {},
    sortKey: Any? = null,
    groupDrag: AlbumGroupDrag? = null,
    currentGroup: String = AlbumGroupStore.DEFAULT,
    groupsEnabled: Boolean = false,
    onMoveToGroup: (String, String) -> Unit = { _, _ -> },
    emptyInGroup: Boolean = false,
) {
    // 换排序后停在顶部：网格默认盯住原来排第一的那张专辑，换了排序它跑到后面，整页会被带着往下移。
    // 在这次测量前把位置定在第 0 项（不再跟随旧 key），专辑随后从旧格子滑到新格子
    val lastSort = remember { arrayOf(sortKey) }
    if (lastSort[0] != sortKey) {
        lastSort[0] = sortKey
        gridState.requestScrollToItem(0)
    }
    val drag = rememberGridDragReorder(gridState)
    // 保存后排好序的数据回来，再丢掉拖动时的临时顺序，避免松手瞬间跳回旧位置
    LaunchedEffect(filtered) { drag.settle() }
    val visible = drag.arrange(filtered, Album::key)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dragging = drag.draggingKey
    val canReorder by androidx.compose.runtime.rememberUpdatedState(reorderable)
    LaunchedEffect(dragging) {
        if (dragging == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        val step = with(density) { 6.dp.toPx() }
        while (drag.draggingKey != null) {
            androidx.compose.runtime.withFrameNanos { }
            // 只拖进分组时格子不换位，滚动会把原来的格子滚出屏幕、打断拖动，所以不自动滚
            if (canReorder) drag.autoScroll(edge, step)
        }
    }
    val currentReorder by androidx.compose.runtime.rememberUpdatedState(onReorder)
    val currentVisible by androidx.compose.runtime.rememberUpdatedState(visible)
    // 切到别的分组时，刚丢过去的专辑要能正常显示
    LaunchedEffect(currentGroup) { groupDrag?.gone?.clear() }
    // 丢走的专辑从网格里消失（连同移除动画）之后再忘掉它
    LaunchedEffect(visible, groupDrag?.gone?.size) {
        val g = groupDrag ?: return@LaunchedEffect
        if (g.gone.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(800)
        val present = visible.mapTo(HashSet()) { it.key }
        g.gone.removeAll { it !in present }
    }
    val currentGroupId by androidx.compose.runtime.rememberUpdatedState(currentGroup)
    val moveToGroup by androidx.compose.runtime.rememberUpdatedState(onMoveToGroup)
    val dragScope = androidx.compose.runtime.rememberCoroutineScope()
    val hoverSlop = with(density) { 6.dp.toPx() }
    val draggable = reorderable || (groupsEnabled && groupDrag != null)
    fun releaseCard(album: Album) {
        val g = groupDrag
        val target = g?.hover
        val button = target?.let { g.buttons[it] }
        if (g != null && target != null && button != null && drag.draggingKey == album.key) {
            // 松手在分组按钮上：专辑划一道弧线、边转边缩，落进按钮
            g.dropDelta = button.center - g.finger()
            dragScope.launch {
                g.drop.snapTo(0f)
                g.drop.animateTo(1f, tween(460, easing = androidx.compose.animation.core.LinearEasing))
                g.landedGroup = target
                g.landedCount++
                // 先记成「已丢走」再结束拖动：网格要到下一帧才把它去掉，这期间格子里那份不能露出来
                g.gone += album.key
                drag.abandon()
                moveToGroup(album.key, target)
                g.album = null
                g.hover = null
                g.drop.snapTo(0f)
            }
            return
        }
        if (g != null) {
            g.album = null
            g.hover = null
        }
        drag.end()?.let(currentReorder)
    }
    if (visible.isEmpty()) {
        EmptyState(
            Icons.Rounded.Album,
            when {
                query.isNotBlank() -> "没有匹配的专辑"
                emptyInGroup -> "这个分组还没有专辑"
                else -> "还没有专辑"
            },
            modifier = Modifier.fillMaxSize().padding(top = topContentPadding, bottom = bottomContentPadding),
            message = when {
                query.isNotBlank() -> null
                emptyInGroup -> "在其他分组里长按专辑，拖到上面的分组按钮就能放进来"
                else -> "导入歌曲后会按专辑自动归类"
            },
        )
        return
    }
    LazyVerticalGrid(
        overscrollEffect = pageOverscroll(),
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
        userScrollEnabled = userScrollEnabled,
        contentPadding = keyboardPadding(start = 14.dp, end = 14.dp, top = topContentPadding + 4.dp, bottom = bottomContentPadding + 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        gridItems(visible, key = Album::key) { album ->
            val playing = currentTrackId != null && album.tracks.any { it.id == currentTrackId }
            val held = drag.draggingKey == album.key
            val floating = held || drag.settlingKey == album.key
            // 长按后微微抬起：放大一点、投出阴影；松手后落回
            val lift by animateFloatAsState(
                if (held) 1f else 0f,
                spring(dampingRatio = .78f, stiffness = if (held) 520f else 380f),
                label = "album-lift",
            )
            // 格子在屏幕上的位置：拖动开始时以它为起点换算浮层的位置，不依赖网格内部坐标（那套坐标不含顶部留白）
            val slotRoot = remember { floatArrayOf(0f, 0f) }
            LibraryCard(
                // 和歌曲列表一样：换排序时每张专辑滑到新位置；被拖着的那张自己跟手，不参与位移动画
                Modifier.onGloballyPositioned {
                    if (drag.draggingKey != album.key) {
                        val p = it.positionInRoot()
                        slotRoot[0] = p.x
                        slotRoot[1] = p.y
                    }
                }.then(itemMotion(placement = !floating))
                    .zIndex(if (floating || lift > .01f) 1f else 0f)
                    .graphicsLayer {
                        val t = drag.translation(album.key)
                        translationX = t.x
                        translationY = t.y
                        val scale = 1f + .06f * lift
                        scaleX = scale
                        scaleY = scale
                        // 拖动时由最上层的浮层来画这张卡片（盖得住顶栏），格子里这份先藏起来
                        if (groupDrag != null && (groupDrag.album?.key == album.key || album.key in groupDrag.gone)) alpha = 0f
                    }
                    .fillMaxWidth()
                    .clip(softCorner(20.dp))
                    .clickable { onAlbum(album) }
                    .then(
                        if (!draggable) Modifier else Modifier.pointerInput(album.key) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { grab ->
                                    if (groupDrag?.album != null) return@detectDragGesturesAfterLongPress
                                    if (drag.start(album.key, currentVisible.map(Album::key), reorder = canReorder) && groupDrag != null) {
                                        groupDrag.cardSize = drag.gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == album.key }?.size
                                            ?.let { androidx.compose.ui.unit.IntSize(it.width, it.height) } ?: androidx.compose.ui.unit.IntSize.Zero
                                        groupDrag.grab = grab
                                        val startRoot = Offset(slotRoot[0], slotRoot[1])
                                        val startDrag = drag.dragPosition
                                        groupDrag.topLeft = { startRoot + (drag.dragPosition - startDrag) }
                                        groupDrag.hover = null
                                        groupDrag.currentGroup = currentGroupId
                                        groupDrag.slop = hoverSlop
                                        groupDrag.onOverTabs = { drag.paused = it }
                                        groupDrag.album = album
                                    }
                                },
                                onDrag = { change, amount ->
                                    if (drag.draggingKey == album.key) {
                                        change.consume()
                                        drag.drag(amount)
                                        groupDrag?.refreshHover()
                                    }
                                },
                                onDragEnd = { releaseCard(album) },
                                onDragCancel = { releaseCard(album) },
                            )
                        },
                    ),
            ) {
                AlbumCardBody(album, playing)
            }
        }
    }
}

/** 专辑卡片：封面（正在放的带律动标记）、专辑名、艺人和年份 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AlbumCardBody(album: Album, playing: Boolean) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
        TrackArtwork(album.cover, Modifier.fillMaxSize().sharedAlbumCover(album.key), 16.dp, decodeEdge = 512)
        if (playing) {
            Box(
                Modifier.align(Alignment.BottomStart).padding(8.dp).size(30.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { EqualizerBars(true, MaterialTheme.colorScheme.onPrimary, Modifier.size(13.dp)) }
        }
    }
    Text(album.title, Modifier.padding(start = 2.dp, top = 8.dp), style = libraryTitleStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(
        listOfNotNull(album.artist, album.year.takeIf { it > 0 }?.toString()).joinToString(" · "),
        Modifier.padding(start = 2.dp),
        style = librarySummaryStyle(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TrackCollection(
    tracks: List<Track>,
    keys: Map<String, TrackSortKeys>,
    viewMode: LibraryViewMode,
    sortMode: LibrarySortMode?,
    indexEnabled: Boolean,
    albumStyle: Boolean,
    currentTrackId: String?,
    isPlaying: Boolean,
    callbacks: TrackCallbacks,
    selection: Selection,
    onPlayTracks: (List<Track>, Int) -> Unit,
    header: @Composable () -> Unit,
    empty: (@Composable () -> Unit)?,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
    revealId: com.olbyine.music.LibraryReveal? = null,
    onRevealed: () -> Unit = {},
    libraryReorder: ((List<String>) -> Unit)? = null,
    /** 记住滚动位置：从里面的专辑返回时停在原处 */
    scrollMemory: ScrollMemory? = null,
    /** 不为空时，页头下面放专辑卡片，不放歌曲 */
    albumCards: AlbumCards? = null,
) {
    val bottom = bottomContentPadding + 20.dp
    val haptics = rememberHaptics()
    val onClick: (Int, Track) -> Unit = { index, track ->
        if (selection.active) {
            haptics.tick(HapticArea.SCRUB)
            selection.toggle(track.id)
        } else {
            onPlayTracks(tracks, index)
        }
    }
    val onLongClick: (Track) -> Unit = { track ->
        haptics.heavy(HapticArea.SCRUB)
        selection.toggle(track.id)
    }
    val revealOffset = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.roundToPx() }
    if (viewMode == LibraryViewMode.GRID && empty == null) {
        val gridState = rememberLazyGridState()
        LaunchedEffect(sortMode, tracks.firstOrNull()?.id) {
            if (revealId == null) gridState.scrollToItem(0)
        }
        LaunchedEffect(revealId, tracks) {
            val id = revealId?.trackId ?: return@LaunchedEffect
            val index = tracks.indexOfFirst { it.id == id }
            if (index < 0) {
                if (tracks.isNotEmpty()) onRevealed()
                return@LaunchedEffect
            }
            gridState.scrollToItem(index + 1)
            gridState.scrollBy(-revealOffset.toFloat())
            onRevealed()
        }
        val currentAt = remember(tracks, currentTrackId) { tracks.indexOfFirst { it.id == currentTrackId }.let { if (it < 0) -1 else it + 1 } }
        Box(Modifier.fillMaxSize()) {
        val listGlass = rememberGlassLayer()
        val fabSource = if (currentAt >= 0 && couiGlassDock()) rememberCouiPageSource() else null
        // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
        Box(Modifier.fillMaxSize().glassLayer(listGlass).couiDockSource(fabSource).sharedRaster(listGlass)) {
        LazyVerticalGrid(
            overscrollEffect = pageOverscroll(),
            columns = GridCells.Adaptive(150.dp),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = keyboardPadding(start = 14.dp, end = 14.dp, top = topContentPadding, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header", contentType = "header") { header() }
            gridItemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
                TrackCard(
                    track = track,
                    current = track.id == currentTrackId,
                    isPlaying = isPlaying && track.id == currentTrackId,
                    callbacks = callbacks,
                    selecting = selection.active,
                    selected = track.id in selection.ids,
                    onClick = { onClick(index, track) },
                    onLongClick = { onLongClick(track) },
                    modifier = itemMotion(),
                )
            }
        }
        }
        GlassFrom(listGlass) {
        LocateCurrentButton(gridState, currentAt, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = bottomContentPadding + 14.dp), enabled = !selection.active, fabSource = fabSource)
        }
        }
        return
    }

    val listState = rememberLazyListState(scrollMemory?.index ?: 0, scrollMemory?.offset ?: 0)
    if (scrollMemory != null) androidx.compose.runtime.DisposableEffect(listState, scrollMemory) {
        onDispose {
            scrollMemory.index = listState.firstVisibleItemIndex
            scrollMemory.offset = listState.firstVisibleItemScrollOffset
        }
    }
    val scope = rememberCoroutineScope()
    // 歌单里：长按歌曲打开菜单，长按行尾三条杠拖动排序
    val playlist = callbacks.activePlaylist
    val reorder = rememberDragReorder(listState)
    val canDrag = !albumStyle && empty == null && !selection.active && (
        (playlist != null && callbacks.reorderable && tracks.size == playlist.trackIds.size) || libraryReorder != null
        )
    LaunchedEffect(tracks) { reorder.settle() }
    val shownTracks = if (canDrag) reorder.arrange(tracks, Track::id) else tracks
    val menuFor = remember { mutableStateOf<String?>(null) }
    val rowLongClick: (Track) -> Unit = { track ->
        // 长按的是三条杠时只拖动，不弹菜单
        if (!reorder.guard.held) {
            if (playlist != null && !selection.active) menuFor.value = track.id else onLongClick(track)
        }
    }
    val drag: DragReorderHooks? = remember(canDrag, reorder, tracks, playlist, libraryReorder, callbacks) { when {
        !canDrag -> null
        playlist != null -> DragReorderHooks(reorder, { reorder.arrange(tracks, Track::id).map(Track::id) }) { ids ->
            callbacks.onReorderPlaylistTracks(playlist.id, ids)
        }
        // 全部歌曲的自定义顺序：没有三条杠，长按行尾的菜单按钮拖动
        libraryReorder != null -> DragReorderHooks(reorder, { reorder.arrange(tracks, Track::id).map(Track::id) }, onMenuButton = true) { ids ->
            libraryReorder(ids)
        }
        else -> null
    } }
    val restoring = remember { booleanArrayOf(scrollMemory != null) }
    LaunchedEffect(callbacks.activePlaylist?.id, tracks.firstOrNull()?.id, sortMode) {
        if (restoring[0]) restoring[0] = false
        else if (revealId == null) listState.scrollToItem(0)
    }
    var handledReveal by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revealId, tracks) {
        val id = revealId?.trackId ?: return@LaunchedEffect
        if (handledReveal == id) return@LaunchedEffect
        val index = tracks.indexOfFirst { it.id == id }
        if (index < 0) {
            if (tracks.isNotEmpty()) onRevealed()
            return@LaunchedEffect
        }
        handledReveal = id
        listState.scrollToItem(index + 1)
        listState.scrollBy(-revealOffset.toFloat())
        onRevealed()
    }
    val alphabetical = sortMode == LibrarySortMode.TITLE || sortMode == LibrarySortMode.ARTIST || sortMode == LibrarySortMode.ALBUM
    val letters = remember(tracks, sortMode, keys, indexEnabled) {
        if (!indexEnabled || !alphabetical || sortMode == null) emptyMap() else buildMap<String, Int> {
            for ((index, track) in tracks.withIndex()) {
                val key = keys[track.id]?.forMode(sortMode) ?: SortKeys.cachedOrPlain(track.title)
                putIfAbsent(SortKeys.letter(key), index)
                if (size == 27) break
            }
        }
    }
    var activeLetter by remember { mutableStateOf<String?>(null) }
    val lastLetter = remember { arrayOf("") }
    activeLetter?.let { lastLetter[0] = it }
    val showIndex = indexEnabled && alphabetical && letters.size > 4 && empty == null && !selection.active
    val discs = remember(albumStyle, tracks) {
        albumStyle && tracks.any { it.discNumber.coerceAtLeast(1) != tracks.first().discNumber.coerceAtLeast(1) }
    }
    // 当前歌曲在列表里是第几项：前面有页头，专辑页里还夹着“碟 1 / 碟 2”小标题
    val currentAt = remember(shownTracks, currentTrackId, discs, empty == null, albumCards == null) {
        val index = shownTracks.indexOfFirst { it.id == currentTrackId }
        if (index < 0 || empty != null || albumCards != null) -1
        else if (!discs) 1 + index else 2 + index + (1..index).count {
            shownTracks[it - 1].discNumber.coerceAtLeast(1) != shownTracks[it].discNumber.coerceAtLeast(1)
        }
    }
    Box(Modifier.fillMaxSize()) {
        val listGlass = rememberGlassLayer()
        val fabSource = if (currentAt >= 0 && couiGlassDock()) rememberCouiPageSource() else null
        // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
        Box(Modifier.fillMaxSize().glassLayer(listGlass).couiDockSource(fabSource).sharedRaster(listGlass)) {
        LazyColumn(
            overscrollEffect = pageOverscroll(),
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = keyboardPadding(start = 12.dp, end = if (showIndex) 26.dp else 12.dp, top = topContentPadding, bottom = bottom),
        ) {
            item(key = "header", contentType = "header") { header() }
            if (empty != null) {
                item(key = "empty") { Box(Modifier.fillMaxWidth().padding(top = 36.dp)) { empty() } }
            } else if (albumCards != null) {
                albumCardItems(albumCards)
            } else if (albumStyle) {
                albumItems(tracks, discs, currentTrackId, isPlaying, callbacks, selection, onClick, onLongClick)
            } else {
                trackItems(shownTracks, currentTrackId, isPlaying, callbacks, selection, onClick, rowLongClick, menuFor, drag)
            }
        }
        }
        GlassFrom(listGlass) {
        LocateCurrentButton(
            listState, currentAt,
            Modifier.align(Alignment.BottomEnd).padding(end = if (showIndex) 34.dp else 20.dp, bottom = bottomContentPadding + 14.dp),
            enabled = !selection.active && reorder.draggingKey == null,
            fabSource = fabSource,
        )
        }
        if (showIndex) {
            val sortedLetters = remember(letters) { letters.keys.sortedWith(compareBy { if (it == "#") "~" else it }) }
            Box(Modifier.fillMaxSize().padding(top = topContentPadding + 8.dp, bottom = bottomContentPadding + 8.dp)) {
                AlphabetIndex(
                    letters = sortedLetters,
                    active = activeLetter,
                    onActive = { letter ->
                        activeLetter = letter
                        if (letter != null) scope.launch { listState.scrollToItem(letters.getValue(letter) + 1) }
                    },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
                )
            }
            AnimatedVisibility(
                visible = activeLetter != null,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(tween(90)) + scaleIn(initialScale = .94f, animationSpec = appleSpring(response = .2f)),
                exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + scaleOut(tween(OlbyineTokens.Motion.quickMs, easing = OlbyineTokens.Motion.easeOut), targetScale = .94f),
            ) {
                Box(
                    Modifier.size(84.dp).clip(softCorner(20.dp))
                        .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = .86f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(activeLetter ?: lastLetter[0], fontSize = 40.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.inverseOnSurface)
                }
            }
        }
    }
}

private class ScrollMemory(var index: Int = 0, var offset: Int = 0)

private class AlbumCards(val albums: List<Album>, val playingTrackId: String?, val columns: Int, val onAlbum: (Album) -> Unit)

/** 专辑卡片一行放几张：和专辑分类的网格一样，每张至少 150dp 宽。其他列表不量宽度 */
@Composable
private fun WithAlbumColumns(enabled: Boolean, content: @Composable (Int) -> Unit) {
    if (!enabled) return content(1)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        content(((maxWidth - 20.dp) / 154.dp).toInt().coerceAtLeast(1))
    }
}

/** 作曲人写过歌的专辑，新的在前；没写专辑名的歌不算专辑 */
internal fun composerAlbumsOf(composer: ComposerGroup, albums: List<Album>): List<Album> {
    val ids = composer.tracks.mapTo(HashSet()) { it.id }
    return albums
        .filter { album -> album.title.isNotBlank() && album.title != "未知专辑" && album.tracks.any { it.id in ids } }
        .sortedWith(compareByDescending<Album> { it.year }.thenBy { SortKeys.cachedOrPlain(it.title) })
}

private fun LazyListScope.albumCardItems(cards: AlbumCards) {
    items(cards.albums.chunked(cards.columns), key = { row -> "albums-" + row.first().key }) { row ->
        Row(itemMotion().fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEach { album ->
                LibraryCard(Modifier.weight(1f).clip(softCorner(20.dp)).clickable { cards.onAlbum(album) }) {
                    AlbumCardBody(album, cards.playingTrackId != null && album.tracks.any { it.id == cards.playingTrackId })
                }
            }
            repeat(cards.columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private fun LazyListScope.trackItems(
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    callbacks: TrackCallbacks,
    selection: Selection,
    onClick: (Int, Track) -> Unit,
    onLongClick: (Track) -> Unit,
    menuFor: androidx.compose.runtime.MutableState<String?>? = null,
    drag: DragReorderHooks? = null,
) {
    itemsIndexed(tracks, key = { _, track -> track.id }, contentType = { _, _ -> "track" }) { index, track ->
        // 修饰和回调都记住，别的行变化时这一行才能跳过
        val motion = itemMotion()
        val rowModifier = if (drag == null) motion else remember(drag, track.id, motion) { Modifier.dragReorderItem(drag.state, track.id, motion) }
        val handle = if (drag == null) null else remember(drag, track.id) { Modifier.dragReorderHandle(drag.state, track.id, drag.keys, drag.onMoved) }
        val swallow: () -> Boolean = if (drag == null) NeverSwallow else remember(drag) { { drag.state.swallowClick() } }
        TrackRow(
            track = track,
            current = track.id == currentTrackId,
            isPlaying = isPlaying && track.id == currentTrackId,
            callbacks = callbacks,
            selecting = selection.active,
            selected = track.id in selection.ids,
            onClick = { onClick(index, track) },
            onLongClick = { onLongClick(track) },
            modifier = rowModifier,
            openMenu = menuFor?.value == track.id,
            onMenuOpened = { menuFor?.value = null },
            dragHandle = handle,
            dragOnMenuButton = drag?.onMenuButton == true,
            swallowMenuClick = swallow,
            dragging = drag?.state?.draggingKey == track.id,
        )
    }
}

private val NeverSwallow: () -> Boolean = { false }

internal class DragReorderHooks(
    val state: DragReorderState,
    val keys: () -> List<String>,
    /** true：拖动挂在菜单按钮上（点一下仍打开菜单），不显示三条杠 */
    val onMenuButton: Boolean = false,
    val onMoved: (List<String>) -> Unit,
)

private fun LazyListScope.albumItems(
    tracks: List<Track>,
    discs: Boolean,
    currentTrackId: String?,
    isPlaying: Boolean,
    callbacks: TrackCallbacks,
    selection: Selection,
    onClick: (Int, Track) -> Unit,
    onLongClick: (Track) -> Unit,
) {
    var lastDisc = -1
    tracks.forEachIndexed { index, track ->
        val disc = if (track.discNumber > 0) track.discNumber else 1
        if (discs && disc != lastDisc) {
            lastDisc = disc
            item(key = "disc-$disc-$index") {
                Overline("碟 $disc", itemMotion().padding(start = 12.dp, top = 14.dp, bottom = 4.dp))
            }
        }
        item(key = track.id, contentType = "track") {
            AlbumTrackRow(
                track = track,
                number = if (track.trackNumber > 0) track.trackNumber else index + 1,
                current = track.id == currentTrackId,
                isPlaying = isPlaying && track.id == currentTrackId,
                callbacks = callbacks,
                selecting = selection.active,
                selected = track.id in selection.ids,
                onClick = { onClick(index, track) },
                onLongClick = { onLongClick(track) },
                modifier = itemMotion(),
            )
        }
    }
}

@Composable
private fun AlbumTrackRow(
    track: Track,
    number: Int,
    current: Boolean,
    isPlaying: Boolean,
    callbacks: TrackCallbacks,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LibraryListRow(
        modifier
            .fillMaxWidth()
            .clip(softCorner(14.dp))
            .background(rowFill(selected, current))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        padding = PaddingValues(start = 6.dp, top = 11.dp, bottom = 11.dp),
    ) {
        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
            SwapContent(if (selecting) 0 else if (current) 1 else 2, contentAlignment = Alignment.Center) { slot ->
                when (slot) {
                    0 -> SelectionMark(selected)
                    1 -> EqualizerBars(isPlaying, MaterialTheme.colorScheme.primary, Modifier.size(15.dp))
                    else -> Text(
                        "$number",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                Modifier.then(if (current && !LocalReduceMotion.current) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_800) else Modifier),
                maxLines = 1,
                overflow = if (current && !LocalReduceMotion.current) TextOverflow.Clip else TextOverflow.Ellipsis,
                style = libraryTitleStyle(),
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                color = rowInk(current),
            )
            if (track.artist != track.albumOwner && track.artist.isNotBlank()) {
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = librarySummaryStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            formatDuration(track.durationMs),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
        )
        SelectingSwap(selecting, 0.dp) {
            HeartWithMenu(
                track = { track },
                liked = track.favorite,
                onToggle = { callbacks.onFavorite(track) },
                iconSize = 20.dp,
                minSize = 38.dp,
            )
        }
        SelectingSwap(selecting, 12.dp) { TrackActions(track, callbacks) }
    }
}

@Composable
private fun SelectionMark(selected: Boolean) {
    val miuix = miuixStyle()
    if (miuix || couiStyle()) {
        val look = Modifier.semantics { contentDescription = if (selected) "已选择" else "未选择" }
        if (miuix) MiuixCheckMark(selected, look) else CouiCheckMark(selected, look)
        return
    }
    AnimatedContent(
        targetState = selected,
        transitionSpec = { (fadeIn(tween(120)) + scaleIn(initialScale = .86f, animationSpec = appleSpring(response = .22f))).togetherWith(fadeOut(tween(80))) },
        label = "select-mark",
    ) { on ->
        StyledIcon(
            if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            if (on) "已选择" else "未选择",
            Modifier.size(24.dp).then(morphBlur(2.dp)),
            tint = if (on) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f),
        )
    }
}

@Composable
private fun SelectingSwap(selecting: Boolean, gap: Dp, actions: @Composable () -> Unit) {
    val swap = rememberSwap(selecting)
    if (swap == null) {
        Box(contentAlignment = Alignment.CenterEnd) { if (selecting) Spacer(Modifier.width(gap)) else actions() }
        return
    }
    rememberTransition(swap, label = "row-actions").AnimatedContent(
        transitionSpec = {
            (fadeIn(tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut)) + scaleIn(initialScale = .85f, animationSpec = tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut)))
                .togetherWith(fadeOut(tween(OlbyineTokens.Motion.quickMs)))
                .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> OlbyineMotion.resize })
        },
        contentAlignment = Alignment.CenterEnd,
    ) { on -> if (on) Spacer(Modifier.width(gap)) else actions() }
}

@Composable
private fun CollectionActions(
    count: Int,
    totalMs: Long,
    enabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton("播放", onPlay, icon = Icons.Rounded.PlayArrow, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        PillButton("随机", onShuffle, icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL, enabled = enabled)
        Spacer(Modifier.weight(1f))
        if (count > 0) {
            Text(
                formatTotalDuration(totalMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CollectionHeader(
    title: String,
    subtitle: String,
    cover: @Composable () -> Unit,
    onBack: () -> Unit,
    tracks: List<Track>,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    sortMode: LibrarySortMode?,
    sortDescending: Boolean = false,
    customDescending: Boolean = false,
    onSortMode: (LibrarySortMode) -> Unit,
    onCustomOrder: (() -> Unit)? = null,
    extraAction: (@Composable () -> Unit)? = null,
    onFanCard: ((Track) -> Unit)? = null,
    tabs: (@Composable () -> Unit)? = null,
) {
    val fan = remember(tracks) { tracks.asSequence().distinctBy { it.coverPath ?: it.artworkUrl ?: it.id }.take(5).toList() }
    val showFan = onFanCard != null && fan.size >= 3 && playerFx(com.olbyine.music.data.PlayerFx.BOUNCE_CARDS)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 38.dp, iconSize = 19.dp)
            Spacer(Modifier.weight(1f))
            extraAction?.let { ButtonGroup(0.dp, content = it) }
        }
        if (showFan) {
            BounceCards(fan, Modifier.padding(top = 4.dp), onCardClick = { index -> onFanCard?.invoke(fan[index]) })
        } else {
            Spacer(Modifier.height(14.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!showFan) {
                cover()
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton("播放", onPlay, icon = Icons.Rounded.PlayArrow, enabled = tracks.isNotEmpty())
            Spacer(Modifier.width(8.dp))
            PillButton("随机", onShuffle, icon = Icons.Rounded.Shuffle, style = PillStyle.TONAL, enabled = tracks.isNotEmpty())
            Spacer(Modifier.weight(1f))
            // 切到「专辑」时排序按钮淡出，期间还显示原来的排序方式
            val sortable = sortMode != null || onCustomOrder != null
            val lastSort = remember { arrayOf(sortMode) }
            if (sortable) lastSort[0] = sortMode
            AnimatedVisibility(sortable, enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)), exit = fadeOut(tween(OlbyineTokens.Motion.quickMs))) {
                SortButton(lastSort[0], sortDescending, customDescending, onSortMode, onCustomOrder)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (tabs != null) {
            tabs()
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SortButton(sortMode: LibrarySortMode?, sortDescending: Boolean, customDescending: Boolean, onSortMode: (LibrarySortMode) -> Unit, onCustomOrder: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (miuixStyle() || couiStyle()) {
            val down = if (sortMode == null) customDescending else sortDescending
            VendorChip((sortMode?.let(::sortLabel) ?: "自定义顺序") + if (down) " ↓" else " ↑",
                selected = false, icon = Icons.AutoMirrored.Rounded.Sort) { expanded = true }
        } else Row(
            Modifier.height(36.dp).clip(CircleShape).clickable(onClickLabel = "排序方式") { expanded = true }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StyledIcon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(sortMode?.let(::sortLabel) ?: "自定义顺序", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(2.dp))
            StyledIcon(
                if (if (sortMode == null) customDescending else sortDescending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                if (if (sortMode == null) customDescending else sortDescending) "降序" else "升序",
                Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OlbyineDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (onCustomOrder != null) {
                val customActive = sortMode == null
                GlassMenuItem(
                    "自定义顺序",
                    { onCustomOrder() },
                    selected = customActive,
                    trailing = {
                        StyledIcon(
                            if (customDescending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                            if (customDescending) "降序" else "升序",
                            Modifier.size(18.dp),
                            tint = if (customActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f),
                        )
                    },
                )
            }
            LibrarySortMode.entries.forEach { mode ->
                val active = mode == sortMode
                val desc = if (active) sortDescending else mode.defaultDescending
                GlassMenuItem(
                    sortLabel(mode),
                    { onSortMode(mode) },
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

@Composable
private fun AlphabetIndex(
    letters: List<String>,
    active: String?,
    onActive: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val currentOnActive by rememberUpdatedState(onActive)
    var heightPx by remember { mutableIntStateOf(1) }
    if (LocalGlasmio.current) {
        // 外观用系统的索引条：字母挤在中间，放不下时隔几个换成圆点。手势还是这里处理，松手时要收起中间的大字母
        Box(
            modifier.width(26.dp).fillMaxHeight().pointerInput(letters) {
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial)
                    val top = (size.height - heightPx) / 2f
                    val slack = 14.dp.toPx()
                    if (down.position.y < top - slack || down.position.y > top + heightPx + slack) return@awaitEachGesture
                    var last = -1
                    fun pick(y: Float) {
                        val index = ((y - top) / heightPx.coerceAtLeast(1) * letters.size).toInt().coerceIn(0, letters.lastIndex)
                        if (index != last) {
                            last = index
                            haptics.tick(HapticArea.SCRUB)
                            currentOnActive(letters[index])
                        }
                    }
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        pick(change.position.y)
                    }
                    currentOnActive(null)
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            GlasmioScope {
                // 这里的回调只有读屏会走到
                GlasmioSectionIndex(letters, { currentOnActive(letters[it]); currentOnActive(null) }, Modifier.onSizeChanged { heightPx = it.height })
            }
        }
        return
    }
    Column(
        modifier
            .width(26.dp)
            .fillMaxHeight()
            .onSizeChanged { heightPx = it.height }
            .pointerInput(letters) {
                awaitEachGesture {
                    var last: String? = null
                    fun pick(y: Float) {
                        val index = ((y / heightPx.coerceAtLeast(1)) * letters.size).toInt().coerceIn(0, letters.lastIndex)
                        val letter = letters[index]
                        if (letter != last) {
                            last = letter
                            haptics.tick(HapticArea.SCRUB)
                            currentOnActive(letter)
                        }
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        pick(change.position.y)
                    }
                    currentOnActive(null)
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        letters.forEach { letter ->
            val isActive = letter == active
            Text(
                letter,
                Modifier.graphicsLayer {
                    val s = if (isActive) 1.35f else 1f
                    scaleX = s
                    scaleY = s
                },
                fontSize = 10.5.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
            )
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    current: Boolean,
    isPlaying: Boolean,
    callbacks: TrackCallbacks,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    openMenu: Boolean = false,
    onMenuOpened: () -> Unit = {},
    dragHandle: Modifier? = null,
    dragOnMenuButton: Boolean = false,
    swallowMenuClick: () -> Boolean = { false },
    dragging: Boolean = false,
) {
    val menuDrag = dragHandle != null && dragOnMenuButton
    val rowInteraction = if (menuDrag) remember { androidx.compose.foundation.interaction.MutableInteractionSource() } else null
    var rowSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    if (rowInteraction != null) {
        // 歌单里按住的三条杠是整行的一部分，整行会从把手处亮起按压高亮、一直亮到松手；
        // 菜单按钮会自己吃掉按压，这里在拖动开始时替整行补上同样的高亮
        val density = LocalDensity.current
        LaunchedEffect(dragging) {
            if (!dragging) return@LaunchedEffect
            val origin = androidx.compose.ui.geometry.Offset(
                rowSize.width - with(density) { 34.dp.toPx() },
                rowSize.height / 2f,
            )
            val press = androidx.compose.foundation.interaction.PressInteraction.Press(origin)
            rowInteraction.emit(press)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                rowInteraction.tryEmit(androidx.compose.foundation.interaction.PressInteraction.Release(press))
            }
        }
    }
    LibraryListRow(
        modifier
            .fillMaxWidth()
            .then(if (menuDrag) Modifier.onSizeChanged { rowSize = it } else Modifier)
            .clip(softCorner(16.dp))
            .background(rowFill(selected, current))
            .combinedClickable(
                interactionSource = rowInteraction,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        padding = PaddingValues(start = 8.dp, top = 7.dp, bottom = 7.dp),
    ) {
        RevealOnce(
            selecting,
            enter = fadeIn() + androidx.compose.animation.expandHorizontally(),
            exit = fadeOut() + androidx.compose.animation.shrinkHorizontally(),
        ) {
            Box(Modifier.padding(end = 10.dp)) { SelectionMark(selected) }
        }
        Box(Modifier.size(52.dp)) {
            TrackArtwork(track, Modifier.fillMaxSize(), OlbyineTokens.Corner.thumb)
            RevealOnce(
                visible = current,
                enter = fadeIn(tween(OlbyineTokens.Motion.standardMs, easing = OlbyineTokens.Motion.easeOut)),
                exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)),
            ) {
                Box(
                    Modifier.fillMaxSize().clip(softCorner(OlbyineTokens.Corner.thumb)).background(Color.Black.copy(alpha = .42f)),
                    contentAlignment = Alignment.Center,
                ) { EqualizerBars(isPlaying, Color.White, Modifier.size(18.dp)) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val source = if (callbacks.showSourceBadges) streamSourceLabel(track) else null
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 歌名占满整行，来源标识固定贴在这一行最右边，不随歌名长短左右跳
                Text(
                    track.title,
                    Modifier.weight(1f)
                        .then(if (current && !LocalReduceMotion.current) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_800) else Modifier),
                    maxLines = 1,
                    overflow = if (current && !LocalReduceMotion.current) TextOverflow.Clip else TextOverflow.Ellipsis,
                    style = libraryTitleStyle(),
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                    color = rowInk(current),
                )
                if (source != null) {
                    Spacer(Modifier.width(6.dp))
                    Badge(source.first, color = source.second)
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.favorite) {
                    StyledIcon(Icons.Rounded.Favorite, "已收藏", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    remember(track.artist, track.album) { listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · ") },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = librarySummaryStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            formatDuration(track.durationMs),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
        )
        SelectingSwap(selecting, 0.dp) {
            GhostIconButton(
                Icons.AutoMirrored.Rounded.PlaylistPlay,
                "下一首播放",
                { callbacks.onPlayNext(track) },
                size = 36.dp,
                iconSize = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SelectingSwap(selecting, if (dragHandle != null && !menuDrag) 0.dp else 14.dp) {
            TrackActions(
                track, callbacks, openMenu, onMenuOpened,
                menuButtonModifier = if (menuDrag) dragHandle!! else Modifier,
                swallowClick = swallowMenuClick,
            )
        }
        if (dragHandle != null && !menuDrag && !selecting) {
            // 长按三条杠后上下拖动调整歌单顺序
            Box(dragHandle.size(width = 36.dp, height = 44.dp).padding(end = 4.dp), contentAlignment = Alignment.Center) {
                StyledIcon(
                    Icons.Rounded.DragHandle,
                    contentDescription = "长按拖动调整顺序",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TrackCard(
    track: Track,
    current: Boolean,
    isPlaying: Boolean,
    callbacks: TrackCallbacks,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LibraryCard(
        modifier.fillMaxWidth().clip(softCorner(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        fill = rowFill(selected, current = false),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            TrackArtwork(track, Modifier.fillMaxSize(), 16.dp, decodeEdge = 512)
            PopIn(selecting, Modifier.align(Alignment.TopStart)) {
                Box(Modifier.padding(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = .8f))) {
                    SelectionMark(selected)
                }
            }
            PopIn(current, Modifier.align(Alignment.BottomStart)) {
                Box(
                    Modifier.padding(8.dp).size(32.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { EqualizerBars(isPlaying, MaterialTheme.colorScheme.onPrimary, Modifier.size(14.dp)) }
            }
            if (track.favorite) {
                StyledIcon(
                    Icons.Rounded.Favorite, "已收藏",
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp),
                    tint = Color.White,
                )
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(start = 2.dp)) {
                Text(
                    track.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = libraryTitleStyle(),
                    color = rowInk(current),
                )
                Text(
                    track.artist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = librarySummaryStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SelectingSwap(selecting, 0.dp) { Box(Modifier.offset(x = 8.dp, y = (-6).dp)) { TrackActions(track, callbacks) } }
        }
    }
}

@Composable
private fun TrackActions(
    track: Track,
    callbacks: TrackCallbacks,
    openRequest: Boolean = false,
    onOpenHandled: () -> Unit = {},
    menuButtonModifier: Modifier = Modifier,
    swallowClick: () -> Boolean = { false },
) {
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(openRequest) {
        if (openRequest) {
            menu = true
            onOpenHandled()
        }
    }
    var editDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var removeFavoriteDialog by remember { mutableStateOf(false) }
    var removeFromPlaylistDialog by remember { mutableStateOf(false) }
    var playlistDialog by remember { mutableStateOf(false) }
    val activePlaylist = callbacks.activePlaylist
    Box {
        // 长按拖动排序后松手不要顺带把菜单打开
        GhostIconButton(Icons.Rounded.MoreVert, "更多操作", { if (!swallowClick()) menu = true }, modifier = menuButtonModifier, size = 40.dp, iconSize = 20.dp,
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        OlbyineDropdownMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
                ) {
            GlassMenuItem(if (track.favorite) "取消收藏" else "收藏", {
                menu = false
                if (track.favorite) removeFavoriteDialog = true else callbacks.onFavorite(track)
            },
                icon = if (track.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder)
            GlassMenuItem("添加到歌单", { menu = false; playlistDialog = true }, icon = Icons.AutoMirrored.Rounded.PlaylistAdd)
            MenuDivider()
            GlassMenuItem("编辑歌曲信息", { menu = false; editDialog = true }, icon = Icons.Rounded.Edit)
            GlassMenuItem(if (track.hasLyrics) "替换本地歌词" else "导入本地歌词", { menu = false; callbacks.onImportLyrics(track.id) }, icon = Icons.Rounded.Lyrics)
            GlassMenuItem("在线匹配歌词", { menu = false; callbacks.onSearchLyrics(track) }, icon = Icons.Rounded.CloudDownload)
            GlassMenuItem("匹配封面与信息", { menu = false; callbacks.onMatchMetadata(track) }, icon = Icons.Rounded.Image)
            if (activePlaylist != null) {
                val position = activePlaylist.trackIds.indexOf(track.id)
                MenuDivider()
                if (callbacks.reorderable) {
                    GlassMenuItem("在歌单中上移", {
                        menu = false
                        callbacks.onReorderPlaylistTracks(activePlaylist.id, moved(activePlaylist.trackIds, position, position - 1))
                    }, icon = Icons.Rounded.ArrowUpward, enabled = position > 0)
                    GlassMenuItem("在歌单中下移", {
                        menu = false
                        callbacks.onReorderPlaylistTracks(activePlaylist.id, moved(activePlaylist.trackIds, position, position + 1))
                    }, icon = Icons.Rounded.ArrowDownward, enabled = position >= 0 && position < activePlaylist.trackIds.lastIndex)
                }
                GlassMenuItem("移出当前歌单", { menu = false; removeFromPlaylistDialog = true }, icon = Icons.Rounded.PlaylistRemove)
                callbacks.onStartSelect?.let { select ->
                    GlassMenuItem("多选", { menu = false; select(track) }, icon = Icons.Rounded.Check)
                }
            }
            MenuDivider()
            GlassMenuItem("从音乐库移除", { menu = false; deleteDialog = true }, icon = Icons.Rounded.DeleteOutline, destructive = true)
        }
    }
    if (playlistDialog) {
        OlbyineDialog(
            onDismissRequest = { playlistDialog = false },
            title = "添加到歌单",
            confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: { playlistDialog = false }
            GlassTextButton(onClick = close) { Text("完成") }
        },
        ) {
            if (callbacks.playlists.isEmpty()) Text("还没有歌单。点击音乐库右上角的 + 新建一个。")
            else LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.heightIn(max = 340.dp)) {
                items(callbacks.playlists, key = Playlist::id) { playlist ->
                    val included = track.id in playlist.trackIds
                    LibraryListRow(
                        itemMotion().fillMaxWidth().clip(softCorner(12.dp)).clickable {
                            if (included) callbacks.onRemoveFromPlaylist(playlist.id, track.id)
                            else callbacks.onAddToPlaylist(playlist.id, track.id)
                        },
                        padding = PaddingValues(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    ) {
                        Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface)
                        GlassCheck(included, onCheckedChange = { checked ->
                            if (checked) callbacks.onAddToPlaylist(playlist.id, track.id)
                            else callbacks.onRemoveFromPlaylist(playlist.id, track.id)
                        })
                    }
                }
            }
        }
    }
    if (editDialog) {
        TrackEditDialog(track, callbacks.editor, onDismiss = { editDialog = false })
    }
    if (deleteDialog) {
        OlbyineDialog(
            onDismissRequest = { deleteDialog = false },
            title = "移除歌曲？",
            confirmButton = {
                GlassTextButton(destructive = true, onClick = { deleteDialog = false; callbacks.onDelete(track) }) {
                    Text("移除")
                }
            },
            dismissButton = {
                val close = LocalGlassDialogDismiss.current ?: { deleteDialog = false }
                GlassTextButton(onClick = close) { Text("取消") }
            },
        ) { Text("将从音乐库移除「${track.title}」，原音频文件不会被删除。") }
    }
    if (removeFavoriteDialog) {
        ConfirmDialog(
            title = "取消收藏？",
            message = "「${track.title}」会从收藏里移除，之后可以重新收藏。",
            confirmLabel = "取消收藏",
            onConfirm = { callbacks.onFavorite(track) },
            onDismiss = { removeFavoriteDialog = false },
        )
    }
    if (removeFromPlaylistDialog) {
        ConfirmDialog(
            title = "移出歌单？",
            message = "「${track.title}」会从「${activePlaylist?.name.orEmpty()}」里移出，歌曲仍保留在音乐库。",
            confirmLabel = "移出",
            onConfirm = { activePlaylist?.let { callbacks.onRemoveFromPlaylist(it.id, track.id) } },
            onDismiss = { removeFromPlaylistDialog = false },
        )
    }
}

@Composable
private fun FolderBrowser(
    tracks: List<Track>,
    query: String,
    onFolder: (String?) -> Unit,
    onScan: () -> Unit,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
) {
    val allFolders = remember(tracks) {
        tracks.groupBy { it.folderId ?: "" }.map { (id, songs) ->
            Triple(id, songs.first().folderPath?.ifBlank { null } ?: "未分类文件", songs)
        }.sortedBy { SortKeys.cachedOrPlain(folderName(it.second)) }
    }
    val folders = remember(allFolders, query) {
        if (query.isBlank()) allFolders else allFolders.filter { (_, path, _) -> path.contains(query, ignoreCase = true) }
    }
    if (folders.isEmpty()) {
        EmptyState(
            Icons.Rounded.FolderOpen,
            if (query.isBlank()) "还没有文件夹" else "没有匹配的文件夹",
            modifier = Modifier.fillMaxSize().padding(top = topContentPadding, bottom = bottomContentPadding),
            message = if (query.isBlank()) "扫描一个文件夹，歌曲会按目录自动归类" else null,
        ) { if (query.isBlank()) PillButton("扫描文件夹", onScan, icon = Icons.Rounded.FolderOpen) }
        return
    }
    LazyColumn(
        overscrollEffect = pageOverscroll(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = keyboardPadding(start = 12.dp, end = 12.dp, top = topContentPadding + 4.dp, bottom = bottomContentPadding + 20.dp),
    ) {
        items(folders, key = { it.first }) { (id, path, songs) ->
            LibraryListRow(
                itemMotion().fillMaxWidth().clip(softCorner(18.dp)).clickable { onFolder(id) },
                padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                CoverMosaic(songs.take(4), Modifier.size(56.dp), 14.dp, path)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(folderName(path), maxLines = 1, overflow = TextOverflow.Ellipsis, style = libraryTitleStyle())
                    Text(
                        "${songs.size} 首 · $path",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = librarySummaryStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StyledIcon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
            }
        }
    }
}

@Composable
private fun PlaylistBrowser(
    playlists: List<Playlist>,
    tracksById: Map<String, Track>,
    query: String,
    onPlaylist: (String?) -> Unit,
    onReorder: (List<String>) -> Unit,
    onCreate: () -> Unit,
    onEdit: (Playlist) -> Unit,
    onDelete: (Playlist) -> Unit,
    topContentPadding: Dp,
    bottomContentPadding: Dp,
) {
    val visible = remember(playlists, query) { if (query.isBlank()) playlists else playlists.filter { it.name.contains(query, ignoreCase = true) } }
    val positions = remember(playlists) { playlists.mapIndexed { index, item -> item.id to index }.toMap() }
    LazyVerticalGrid(
        overscrollEffect = pageOverscroll(),
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = keyboardPadding(start = 14.dp, end = 14.dp, top = topContentPadding + 4.dp, bottom = bottomContentPadding + 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (query.isBlank()) item(key = "create") {
            LibraryCard(itemMotion().fillMaxWidth().clip(softCorner(20.dp)).clickable(onClick = onCreate)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(softCorner(16.dp))
                        .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, softCorner(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)),
                        contentAlignment = Alignment.Center,
                    ) { StyledIcon(Icons.Rounded.Add, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary) }
                }
                Text("新建歌单", Modifier.padding(start = 2.dp, top = 8.dp), style = libraryTitleStyle())
                Text("收藏一组喜欢的歌", Modifier.padding(start = 2.dp), style = librarySummaryStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        gridItems(visible, key = Playlist::id) { playlist ->
            var menu by remember { mutableStateOf(false) }
            val position = positions.getValue(playlist.id)
            val covers = remember(playlist.trackIds, tracksById) { playlist.trackIds.asSequence().mapNotNull(tracksById::get).take(4).toList() }
            LibraryCard(itemMotion().fillMaxWidth().clip(softCorner(20.dp)).clickable { onPlaylist(playlist.id) }) {
                CoverMosaic(covers, Modifier.fillMaxWidth().aspectRatio(1f), 16.dp, playlist.id)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(start = 2.dp)) {
                        Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = libraryTitleStyle())
                        Text("${playlist.trackIds.size} 首", style = librarySummaryStyle(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.offset(x = 8.dp, y = (-6).dp)) {
                        GhostIconButton(Icons.Rounded.MoreVert, "歌单操作", { menu = true }, size = 40.dp, iconSize = 20.dp,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        OlbyineDropdownMenu(
                            expanded = menu,
                            onDismissRequest = { menu = false },
                                                ) {
                            GlassMenuItem("重命名", { menu = false; onEdit(playlist) }, icon = Icons.Rounded.Edit)
                            GlassMenuItem("前移", {
                                menu = false; onReorder(moved(playlists.map(Playlist::id), position, position - 1))
                            }, icon = Icons.Rounded.ArrowUpward, enabled = position > 0)
                            GlassMenuItem("后移", {
                                menu = false; onReorder(moved(playlists.map(Playlist::id), position, position + 1))
                            }, icon = Icons.Rounded.ArrowDownward, enabled = position < playlists.lastIndex)
                            MenuDivider()
                            GlassMenuItem("删除", { menu = false; onDelete(playlist) }, icon = Icons.Rounded.DeleteOutline, destructive = true)
                        }
                    }
                }
            }
        }
        if (visible.isEmpty() && query.isNotBlank()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "no-match") {
                EmptyState(Icons.Rounded.Search, "没有匹配的歌单", modifier = itemMotion().padding(top = 24.dp))
            }
        }
    }
}

@Composable
internal fun PlaylistNameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmButton = { GlassTextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("保存") } },
        dismissButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = close) { Text("取消") }
        },
    ) { OlbyineTextField(name, { name = it }, "歌单名称") }
}

@Composable
internal fun StreamedPlaylistDialog(
    state: StreamedPlaylistUiState,
    onSource: (StreamedSource) -> Unit,
    onPick: (StreamedPlaylistItem) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!state.open) return
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "添加整个歌单",
        confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = close) { Text("完成") }
        },
    ) {
        Column {
            if (miuixStyle() || couiStyle()) {
                PillTabs(StreamedSource.entries.map { it to it.label }, state.source, onSource, contentPadding = PaddingValues(0.dp))
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StreamedSource.entries.forEach { source ->
                    PillButton(
                        source.label,
                        { onSource(source) },
                        style = if (state.source == source) PillStyle.FILLED else PillStyle.TONAL,
                        height = 34.dp,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(34.dp), contentAlignment = Alignment.CenterStart) {
                state.message?.let { notice ->
                    Text(notice, maxLines = 2, overflow = TextOverflow.Ellipsis, style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))
            when {
                state.loading -> Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                    OlbyineSpinner(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
                state.items.isEmpty() -> Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                    Text(
                        when (state.source) {
                            StreamedSource.NETEASE -> "登录网易云音乐后可读取你的歌单"
                            StreamedSource.LX -> "洛雪歌单里还没有内容"
                            StreamedSource.SOUNDCLOUD -> "登录 SoundCloud 后可读取你的歌单"
                        },
                        style = librarySummaryStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.height(320.dp)) {
                    items(state.items, key = { it.key }) { item ->
                        val busy = state.importing == item.key
                        LibraryListRow(
                            Modifier.fillMaxWidth()
                                .clip(softCorner(12.dp))
                                .clickable(enabled = state.importing == null) { onPick(item) },
                            padding = PaddingValues(vertical = 6.dp),
                        ) {
                            Box(Modifier.size(44.dp).clip(softCorner(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                                UrlImage(item.cover, Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = libraryTitleStyle())
                                Text(
                                    "${item.source.label} · ${item.count} 首",
                                    style = librarySummaryStyle(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (busy) {
                                OlbyineSpinner(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                StyledIcon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistSongsDialog(playlist: Playlist, tracks: List<Track>, onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit, onRemove: (String, String) -> Unit, onAddStreamed: () -> Unit) {
    var search by remember { mutableStateOf("") }
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "管理「${playlist.name}」",
        confirmButton = {
            val close = LocalGlassDialogDismiss.current ?: onDismiss
            GlassTextButton(onClick = close) { Text("完成") }
        },
    ) {
        Column {
            PillButton("添加整个歌单", onAddStreamed, icon = Icons.AutoMirrored.Rounded.PlaylistAdd, style = PillStyle.TONAL, height = 38.dp)
            Spacer(Modifier.height(8.dp))
            OlbyineSearchField(search, { search = it }, "搜索音乐库", Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            val includedIds = remember(playlist.trackIds) { playlist.trackIds.toHashSet() }
            val matches = remember(tracks, search) {
                val query = search.trim()
                if (query.isBlank()) tracks else tracks.filter { it.matches(query) }
            }
            LazyColumn(overscrollEffect = pageOverscroll(), modifier = Modifier.height(380.dp)) {
                items(matches, key = Track::id) { track ->
                    val included = track.id in includedIds
                    LibraryListRow(
                        itemMotion().fillMaxWidth().clip(softCorner(12.dp)).clickable {
                            if (included) onRemove(playlist.id, track.id) else onAdd(playlist.id, track.id)
                        },
                        padding = PaddingValues(vertical = 5.dp),
                    ) {
                        TrackArtwork(track, Modifier.size(40.dp), 8.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = libraryTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
                            Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = librarySummaryStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        GlassCheck(included, onCheckedChange = { checked ->
                            if (checked) onAdd(playlist.id, track.id) else onRemove(playlist.id, track.id)
                        })
                    }
                }
            }
        }
    }
}

private fun Track.matches(query: String): Boolean = query.isBlank() ||
    title.contains(query, ignoreCase = true) || artist.contains(query, ignoreCase = true) ||
    album.contains(query, ignoreCase = true) || displayName.contains(query, ignoreCase = true)

private fun folderName(path: String): String =
    path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').substringAfterLast(':').ifBlank { path }

private fun sortLabel(mode: LibrarySortMode): String = mode.label
private fun <T> moved(items: List<T>, from: Int, to: Int): List<T> {
    if (from !in items.indices || to !in items.indices) return items
    return items.toMutableList().apply { add(to, removeAt(from)) }
}
