package com.olbyine.music

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.olbyine.music.data.tags.SourceEdit
import com.olbyine.music.data.AlbumInfo
import com.olbyine.music.data.AppleMusicSettings
import com.olbyine.music.data.MotionArtwork
import com.olbyine.music.data.MotionArtworkRepository
import com.olbyine.music.data.UiStyle
import com.olbyine.music.data.ArtistInfo
import com.olbyine.music.data.ArtworkPaletteRepository
import com.olbyine.music.data.MetadataCandidate
import com.olbyine.music.data.MetadataSource
import com.olbyine.music.data.OnlineMetadataRepository
import com.olbyine.music.data.RemotePlaylist
import com.olbyine.music.data.RemoteSong
import com.olbyine.music.data.SpotifyPlaylistSummary
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.LyricsCandidate
import com.olbyine.music.data.LyricsMatchStatus
import com.olbyine.music.data.LyricsMatcher
import com.olbyine.music.data.LyricsSearchSource
import com.olbyine.music.data.LyricsParser
import com.olbyine.music.data.Playlist
import com.olbyine.music.data.ThemeMode
import com.olbyine.music.data.Track
import com.olbyine.music.data.UserSettings
import com.olbyine.music.playback.ExternalMediaMonitor
import com.olbyine.music.playback.ExternalNowPlaying
import com.olbyine.music.playback.PlaybackState
import com.olbyine.music.playback.UsbBitPerfectState
import com.olbyine.music.playback.UsbBitPerfectStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.DataInputStream
import java.io.FileInputStream
import java.util.UUID
import kotlin.math.abs

enum class AppDestination { NOW_PLAYING, LIBRARY, ONLINE, SETTINGS }

enum class OutputMode(val label: String, val description: String) {
    STANDARD("标准", "16 位，经系统混音器输出，兼容性最好"),
    HI_RES("高解析", "32 位浮点输出，24 位音源不会被截成 16 位"),
    USB_DRIVER("USB 独占", "Olbyine 自带驱动直连 USB DAC，绕过系统音频"),
}

fun com.olbyine.music.data.UserSettings.outputMode(): OutputMode = when {
    usbDirectDriver -> OutputMode.USB_DRIVER
    floatOutput -> OutputMode.HI_RES
    else -> OutputMode.STANDARD
}
enum class LibraryFilter { ALL, FAVORITES }
enum class LibraryViewMode { LIST, GRID, TILES }
enum class LibrarySortMode(val label: String, val defaultDescending: Boolean = false) {
    TITLE("歌曲名"),
    ARTIST("艺术家"),
    ALBUM("专辑"),
    RECENT("最近导入", true),
    EDITED("修改时间", true),
    PLAYS("播放次数", true),
    TRACK_NUMBER("曲目编号"),
}

val AlbumOrder: Comparator<Track> = compareBy<Track> { if (it.discNumber > 0) it.discNumber else 1 }
    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
    .thenBy { it.displayName.lowercase() }

data class OnlineLyricsUiState(
    val trackId: String? = null,
    val visible: Boolean = false,
    val selectedSource: LyricsSearchSource = LyricsSearchSource.ALL,
    val queryTitle: String = "",
    val queryArtist: String = "",
    val searching: Boolean = false,
    val downloading: Boolean = false,
    val candidates: List<LyricsCandidate> = emptyList(),
    val message: String? = null,
)

enum class PlaylistSource(val label: String) { NETEASE("网易云"), SPOTIFY("Spotify") }

enum class StreamedSource(val label: String) { NETEASE("网易云"), LX("洛雪"), SOUNDCLOUD("SoundCloud") }

data class StreamedPlaylistItem(
    val key: String,
    val name: String,
    val count: Int,
    val cover: String?,
    val source: StreamedSource,
)

data class StreamedPlaylistUiState(
    val open: Boolean = false,
    val target: String? = null,
    val source: StreamedSource = StreamedSource.NETEASE,
    val loading: Boolean = false,
    val items: List<StreamedPlaylistItem> = emptyList(),
    val importing: String? = null,
    val message: String? = null,
)

data class PlaylistImportUiState(
    val visible: Boolean = false,
    val source: PlaylistSource = PlaylistSource.NETEASE,
    val spotifyConnected: Boolean = false,
    val spotifyClientId: String = "",
    val spotifyPlaylists: List<SpotifyPlaylistSummary> = emptyList(),
    val loading: Boolean = false,
    val playlist: RemotePlaylist? = null,
    val matches: Map<String, String> = emptyMap(),
    val message: String? = null,
)

data class ExternalLyricsUiState(
    val visible: Boolean = false,
    val access: Boolean = false,
    val nowPlaying: ExternalNowPlaying? = null,
    val document: LyricsDocument = LyricsDocument.Empty,
    val searching: Boolean = false,
    val message: String? = null,
    val fallbackArtworkPath: String? = null,
    val fallbackKey: String? = null,
) {
    val artworkPath: String?
        get() = nowPlaying?.artworkPath ?: fallbackArtworkPath?.takeIf { fallbackKey == nowPlaying?.key }
}

data class NeteaseLoginUiState(
    val qrContent: String? = null,
    val status: com.olbyine.music.data.QrLoginStatus? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

data class NeteaseUiState(
    val account: com.olbyine.music.data.NeteaseAccount? = null,
    val playlists: List<com.olbyine.music.data.NeteasePlaylistSummary> = emptyList(),
    val loading: Boolean = false,
    val message: String? = null,
    val openPlaylist: com.olbyine.music.data.NeteasePlaylistSummary? = null,
    val songs: List<com.olbyine.music.data.NeteaseSong> = emptyList(),
    val songsLoading: Boolean = false,
    val songsPartial: Boolean = false,
    val liked: Set<Long> = emptySet(),
    val localMatches: Map<Long, String> = emptyMap(),
    val login: NeteaseLoginUiState? = null,
)

data class MetadataMatchUiState(
    val visible: Boolean = false,
    val trackId: String? = null,
    val queryTitle: String = "",
    val queryArtist: String = "",
    val searching: Boolean = false,
    val applying: Boolean = false,
    val candidates: List<MetadataCandidate> = emptyList(),
    val message: String? = null,
)

data class MainUiState(
    val tracks: List<Track> = emptyList(),
    val streamedTracks: List<Track> = emptyList(),
    val visibleTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val currentTrack: Track? = null,
    val lxFavorites: Set<Long> = emptySet(),
    val queue: List<Track> = emptyList(),
    val playback: PlaybackState = PlaybackState(),
    val usbBitPerfectState: UsbBitPerfectState = UsbBitPerfectState(UsbBitPerfectStatus.NO_DEVICE),
    val settings: UserSettings = UserSettings(),
    val artworkColors: List<Int> = ArtworkPaletteRepository.DefaultColors,
    val destination: AppDestination = AppDestination.LIBRARY,
    val libraryFilter: LibraryFilter = LibraryFilter.ALL,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.LIST,
    val librarySortMode: LibrarySortMode = LibrarySortMode.TITLE,
    val librarySortDescending: Boolean = false,
    /** 全部歌曲 / 收藏按自定义顺序排列（长按菜单按钮拖动调整） */
    val libraryCustomOrder: Boolean = false,
    val libraryFolderId: String? = null,
    val activePlaylistId: String? = null,
    val search: String = "",
    val lyricsVisible: Boolean = false,
    val importing: Boolean = false,
    val onlineLyrics: OnlineLyricsUiState = OnlineLyricsUiState(),
    val message: String? = null,
    val trackKeys: Map<String, TrackSortKeys> = emptyMap(),
    val libraryLoaded: Boolean = false,
)

data class PlayOrigin(
    val kind: String,
    val id: String,
    val title: String = "",
    val cover: String? = null,
    val scPlaylist: com.olbyine.music.data.ScPlaylist? = null,
    val ndAlbum: com.olbyine.music.data.NdAlbum? = null,
    val ndPlaylist: com.olbyine.music.data.NdPlaylist? = null,
)

private fun PlayOrigin.scStubPlaylist(): com.olbyine.music.data.ScPlaylist? {
    if (kind != "sc:playlist") return null
    val playlistId = id.substringAfterLast(':').toLongOrNull() ?: return null
    return com.olbyine.music.data.ScPlaylist(
        id = playlistId,
        title = title.ifBlank { "歌单" },
        user = com.olbyine.music.data.ScUser(0, "", null),
        artworkUrl = cover,
        trackCount = 0,
        album = false,
    )
}

private fun PlayOrigin.ndStubAlbum(): com.olbyine.music.data.NdAlbum? {
    if (kind != "nd:album" || id.isBlank()) return null
    return com.olbyine.music.data.NdAlbum(
        id = id,
        name = title.ifBlank { "专辑" },
        artist = "",
        artistId = null,
        coverArt = cover,
        songCount = 0,
        year = 0,
        durationSec = 0L,
        starred = false,
    )
}

private fun PlayOrigin.ndStubPlaylist(): com.olbyine.music.data.NdPlaylist? {
    if (kind != "nd:playlist" || id.isBlank()) return null
    return com.olbyine.music.data.NdPlaylist(id = id, name = title.ifBlank { "歌单" }, songCount = 0, coverArt = cover, owner = "")
}

data class LibraryReveal(
    val trackId: String,
    val kind: String,
    val id: String,
)

data class OnlineReveal(
    val provider: String,
    val trackId: String,
    val title: String = "",
    val artist: String = "",
    val songId: Long = 0,
    val scTrackId: Long = 0,
    val scPlaylist: com.olbyine.music.data.ScPlaylist? = null,
    val ndAlbum: com.olbyine.music.data.NdAlbum? = null,
    val ndPlaylist: com.olbyine.music.data.NdPlaylist? = null,
)

data class KuwoUiState(
    val query: String = "",
    /** 搜索用哪个音乐源，见 LxSearchSource */
    val searchSource: String = com.olbyine.music.data.LxSearchSource.DEFAULT,
    val searching: Boolean = false,
    val hot: List<String> = emptyList(),
    val results: List<com.olbyine.music.data.KuwoSong> = emptyList(),
    val playlists: List<com.olbyine.music.data.KuwoPlaylist> = emptyList(),
    val searchingPlaylists: Boolean = false,
    val recommend: List<com.olbyine.music.data.KuwoPlaylist> = emptyList(),
    val recommendSort: String = "hot",
    val loadingRecommend: Boolean = false,
    val boards: List<com.olbyine.music.data.KuwoBoard> = emptyList(),
    val loadingBoards: Boolean = false,
    val mine: List<com.olbyine.music.data.LxPlaylist> = emptyList(),
    val mineOpen: Boolean = false,
    val importing: String? = null,
    val collection: com.olbyine.music.data.KuwoCollection? = null,
    val collectionId: String = "",
    val loadingCollection: Boolean = false,
    /** 打开的歌单没读出来时的原因 */
    val collectionMessage: String? = null,
    /** 打开的歌单里，本地曲库已有的歌：歌曲 mediaId → 本地歌曲 id */
    val localMatches: Map<String, String> = emptyMap(),
    val message: String? = null,
)

data class BackupUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val lastBackupAt: Long = 0L,
    val lastRestoreAt: Long = 0L,
)

data class NeteaseDownloadState(
    val songId: Long,
    val title: String,
    val level: String,
    val progress: Float = 0f,
    val done: Boolean = false,
    val failed: Boolean = false,
    val paused: Boolean = false,
    val fileName: String = "",
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    /** 还在排队，没轮到 */
    val waiting: Boolean = false,
)

/** 下载过的歌又要下载时，等用户决定跳过还是重新下载 */
data class DuplicateDownloadPrompt(
    val songs: List<com.olbyine.music.data.NeteaseSong>,
    val level: String,
)

data class CollectionResumePoint(
    val songId: Long,
    val title: String,
    val positionMs: Long,
    val at: Long,
)

data class TrackSortKeys(val title: String, val artist: String, val album: String) {
    fun forMode(mode: LibrarySortMode): String = when (mode) {
        LibrarySortMode.ARTIST -> artist
        LibrarySortMode.ALBUM -> album
        else -> title
    }
}

object SortKeys {
    private val memo = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val transliterator by lazy { android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII") }

    fun of(value: String): String = memo[value] ?: synchronized(this) {
        memo.getOrPut(value) { transliterator.transliterate(value.trim()).lowercase(java.util.Locale.ROOT) }
    }

    fun cachedOrPlain(value: String): String = memo[value] ?: value.trim().lowercase(java.util.Locale.ROOT)

    fun letter(key: String): String = key.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }?.toString() ?: "#"
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OlbyineApplication
    val listenTogether: com.olbyine.music.data.ListenTogetherController get() = app.listenTogether
    private val library = app.musicLibrary
    private val playback = app.playback
    private val settingsRepository = app.settings
    private val onlineLyricsRepository = app.onlineLyrics
    private val artworkPaletteRepository = ArtworkPaletteRepository(application.applicationContext)
    private val savedPlayback = application.getSharedPreferences("native_playback", Application.MODE_PRIVATE)
    private val libraryPreferences = application.getSharedPreferences("native_library_view", Application.MODE_PRIVATE)

    private val _trackReveal = MutableStateFlow<LibraryReveal?>(null)
    val trackReveal: StateFlow<LibraryReveal?> = _trackReveal
    private val _playOrigin = MutableStateFlow<PlayOrigin?>(null)
    val playOrigin: StateFlow<PlayOrigin?> = _playOrigin
    private val _downloadRecords = MutableStateFlow(app.downloadRecords.all())
    val downloadRecords: StateFlow<List<com.olbyine.music.data.DownloadRecord>> = _downloadRecords
    private val _neteaseDownloads = MutableStateFlow<Map<Long, NeteaseDownloadState>>(emptyMap())
    val neteaseDownloads: StateFlow<Map<Long, NeteaseDownloadState>> = _neteaseDownloads
    private val _duplicateDownloads = MutableStateFlow<List<DuplicateDownloadPrompt>>(emptyList())
    val duplicateDownloads: StateFlow<List<DuplicateDownloadPrompt>> = _duplicateDownloads
    private val _netease = MutableStateFlow(NeteaseUiState(account = app.netease.account.value))
    val neteaseState: StateFlow<NeteaseUiState> = _netease
    private val _kuwo = MutableStateFlow(KuwoUiState(searchSource = app.settings.settings.value.lxSearchSource))
    val kuwoState: StateFlow<KuwoUiState> = _kuwo
    private var kuwoJob: Job? = null
    private val _backupState = MutableStateFlow(BackupUiState())
    val backupState: StateFlow<BackupUiState> = _backupState
    private val _appUpdate = MutableStateFlow<com.olbyine.music.data.AppUpdate?>(null)
    val appUpdate: StateFlow<com.olbyine.music.data.AppUpdate?> = _appUpdate
    private val _updateChecking = MutableStateFlow(false)
    val updateChecking: StateFlow<Boolean> = _updateChecking
    /** 最近一次检查的结果，留在「检查更新」那一行里 */
    private val _updateStatus = MutableStateFlow<String?>(null)
    val updateStatus: StateFlow<String?> = _updateStatus
    private var updateAsked = false
    private val _onlineReveal = MutableStateFlow<OnlineReveal?>(null)
    val onlineReveal: StateFlow<OnlineReveal?> = _onlineReveal
    private val _collectionResume = MutableStateFlow<Map<String, CollectionResumePoint>>(emptyMap())
    val collectionResume: StateFlow<Map<String, CollectionResumePoint>> = _collectionResume
    private val _activeCollection = MutableStateFlow<String?>(null)
    val activeCollection: StateFlow<String?> = _activeCollection
    private var activeQueueIds: Set<String> = emptySet()
    private var activeSongByTrack: Map<String, Long> = emptyMap()
    private var activeCollectionAt = 0L
    private var resumeWriteAt = 0L

    private val destination = MutableStateFlow(startDestination())
    private var returnDestination = startDestination()

    private fun startDestination(): AppDestination =
        if (settingsRepository.settings.value.startPage == "streaming") AppDestination.ONLINE else AppDestination.LIBRARY
    private val filter = MutableStateFlow(LibraryFilter.ALL)
    private val search = MutableStateFlow("")
    private val viewMode = MutableStateFlow(enumPreference(KEY_VIEW_MODE, LibraryViewMode.LIST))
    private val sortMode = MutableStateFlow(enumPreference(KEY_SORT_MODE, LibrarySortMode.TITLE))
    private val sortDescending = MutableStateFlow(libraryPreferences.getBoolean(KEY_SORT_DESC, false))
    private val customOrder = MutableStateFlow(libraryPreferences.getBoolean(KEY_SORT_CUSTOM, false))
    // 曲库可能有几千首，顺序单独存成文件，不塞进偏好设置
    private val customOrderFile get() = java.io.File(app.filesDir, "library_custom_order.txt")
    private val customTrackOrder = MutableStateFlow(
        runCatching { customOrderFile.takeIf { it.exists() }?.readLines()?.filter(String::isNotBlank) }.getOrNull().orEmpty(),
    )
    private val folderId = MutableStateFlow<String?>(null)
    private val playlistId = MutableStateFlow<String?>(null)
    private val lyricsVisible = MutableStateFlow(false)
    private val importing = MutableStateFlow(false)
    private lateinit var queueRestore: Deferred<Boolean>
    private var launched = false
    private val onlineLyrics = MutableStateFlow(OnlineLyricsUiState())
    private val artworkColors = MutableStateFlow(ArtworkPaletteRepository.DefaultColors)
    private val message = MutableStateFlow<String?>(null)
    private val _externalLyrics = MutableStateFlow(ExternalLyricsUiState())
    val externalLyrics: StateFlow<ExternalLyricsUiState> = _externalLyrics
    private val automaticAttempts = mutableSetOf<String>()
    private val lyricsRepair = mutableSetOf<String>()
    private val automaticLyricsQueue = Channel<String>(Channel.BUFFERED)
    private var manualLyricsJob: Job? = null
    private var manualDownloadJob: Job? = null
    private var manualLyricsRequest = 0L
    private var fontImportJob: Job? = null
    private val onlineTracks = MutableStateFlow<Map<String, Track>>(emptyMap())

    private val _lxFavorites = MutableStateFlow(runCatching { app.lxPlaylists.favoriteIds() }.getOrDefault(emptySet()))

    val lxFavorites: StateFlow<Set<Long>> = _lxFavorites
    val lxPlaylists: com.olbyine.music.data.LxPlaylistStore get() = app.lxPlaylists

    /** 启用了洛雪自定义源且它没声明不支持网易云（wy）：网易云无版权/未开在线播放的歌可以交给洛雪取地址。 */
    fun lxCanPlayNetease(): Boolean = runCatching {
        settingsRepository.settings.value.lxPlaybackSource != com.olbyine.music.data.LxPlaybackSource.BUILTIN && app.lxScripts.enabled().any { script -> !script.initialized || script.sources.isEmpty() || script.sources.any { it.key == "wy" } }
    }.getOrDefault(false)

    private fun com.olbyine.music.data.NeteaseSong.lxTrack(): Track = toTrack().copy(uri = "ncm://song/$id?lx=1")

    private val indexedTracks = combine(library.tracks, library.loaded, library.streamedTracks, onlineTracks) { tracks, loaded, streamed, online ->
        val all = tracks + streamed
        IndexedTracks(
            tracks = tracks,
            streamed = streamed,
            byId = online + all.associateBy(Track::id),
            keys = all.associate { track ->
                track.id to TrackSortKeys(SortKeys.of(track.title), SortKeys.of(track.artist), SortKeys.of(track.album))
            },
            loaded = loaded,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), IndexedTracks(emptyList(), emptyList(), emptyMap(), emptyMap(), false))

    private val visibleTracks = combine(
        library.tracks,
        library.playlists,
        combine(filter, search) { selectedFilter, query -> selectedFilter to query.trim() },
        combine(sortMode, folderId, playlistId, sortDescending) { sort, folder, playlist, desc ->
            SortSelection(sort, folder, playlist, desc)
        },
        combine(customOrder, customTrackOrder) { custom, order -> if (custom) order else null },
    ) { tracks, playlists, query, selection, custom ->
        val (selectedFilter, normalizedQuery) = query
        val (sort, folder, playlist, desc) = selection
        val chosen = playlists.firstOrNull { it.id == playlist }
        val positions = chosen?.trackIds?.withIndex()?.associate { it.value to it.index }.orEmpty()
        tracks.filter { track ->
            (selectedFilter != LibraryFilter.FAVORITES || track.favorite) &&
                (folder == null || track.folderId == folder) &&
                (chosen == null || track.id in positions) &&
                (normalizedQuery.isEmpty() || listOf(track.title, track.artist, track.album)
                    .any { it.contains(normalizedQuery, ignoreCase = true) })
        }.let { filtered ->
            if (chosen != null) filtered.sortedBy { positions[it.id] ?: Int.MAX_VALUE }
            else if (custom != null && folder == null) customSorted(filtered, custom)
            else sortTracks(filtered, sort, desc)
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val albums: StateFlow<List<com.olbyine.music.data.Album>> = library.tracks
        .map { tracks -> buildAlbums(tracks) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val importProgress: StateFlow<com.olbyine.music.data.ImportProgress?> = library.importProgress

    val uiState: StateFlow<MainUiState> = combine(
        combine(indexedTracks, library.playlists, playback.state, playback.usbBitPerfectState, settingsRepository.settings) { tracks, playlists, player, usb, settings ->
            LibraryCore(tracks.tracks, tracks.streamed, tracks.byId, tracks.keys, tracks.loaded, playlists, player, usb, settings)
        },
        combine(destination, filter, search) { destination, filter, search ->
            Triple(destination, filter, search)
        },
        combine(viewMode, sortMode, folderId, playlistId, sortDescending) { view, sort, folder, playlist, desc ->
            LibrarySelection(view, sort, folder, playlist, desc)
        }.combine(customOrder) { selection, custom -> selection.copy(custom = custom) },
        combine(lyricsVisible, importing, onlineLyrics, message, artworkColors) { lyrics, importing, online, message, colors ->
            TransientState(lyrics, importing, online, message, colors)
        },
        visibleTracks,
    ) { core, navigation, selection, transient, visible ->
        val tracks = core.tracks
        val player = core.player
        val settings = core.settings
        val (currentDestination, currentFilter, query) = navigation
        val tracksById = core.tracksById
        MainUiState(
            tracks = tracks,
            streamedTracks = core.streamed,
            visibleTracks = visible,
            playlists = core.playlists,
            currentTrack = player.currentMediaId?.let { id ->
                val track = tracksById[id] ?: playerTrack(id, player)
                if (id.startsWith("ncm:") && !player.currentUri.isNullOrBlank()) track?.copy(uri = player.currentUri) else track
            },
            // 曲库里查不到的歌用播放器记的元数据补上，保证队列和播放器下标一一对应（拖动、移除、插播都按下标走）
            queue = player.queueIds.mapIndexed { i, id -> tracksById[id] ?: queueTrack(id, player.queueMeta.getOrNull(i)) },
            playback = player,
            usbBitPerfectState = core.usb,
            settings = settings,
            artworkColors = transient.artworkColors,
            destination = currentDestination,
            libraryFilter = currentFilter,
            libraryViewMode = selection.view,
            librarySortMode = selection.sort,
            librarySortDescending = selection.desc,
            libraryCustomOrder = selection.custom,
            libraryFolderId = selection.folder,
            activePlaylistId = selection.playlist,
            search = query,
            lyricsVisible = transient.lyricsVisible,
            importing = transient.importing,
            onlineLyrics = transient.onlineLyrics,
            message = transient.message,
            trackKeys = core.keys,
            libraryLoaded = core.loaded,
        )
    }.flowOn(Dispatchers.Default)
        .combine(_lxFavorites) { snapshot, favorites ->
            if (snapshot.lxFavorites == favorites) snapshot else snapshot.copy(lxFavorites = favorites)
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000L),
            MainUiState(
                settings = settingsRepository.settings.value,
                destination = destination.value,
                libraryViewMode = viewMode.value,
                librarySortMode = sortMode.value,
                librarySortDescending = sortDescending.value,
            ),
        )

    val parsedLyrics: StateFlow<LyricsDocument> = app.lyricsHub.document

    init {
        _collectionResume.value = readResumePoints()
        viewModelScope.launch { app.neteaseDownloader.clearPending() }
        readActiveCollection()
        if (settingsRepository.settings.value.autoUpdateCheck) checkForUpdates()
        queueRestore = restorePlaybackQueue()
        persistPlaybackPosition()
        if (settingsRepository.settings.value.autoScanFolders) importNewSongs()
        processAutomaticLyricsQueue()
        observeArtworkColors()
        viewModelScope.launch {
            playback.state.map { it.currentMediaId }.distinctUntilChanged().collect { mediaId ->
                app.lyricsHub.setCurrent(mediaId)
                val trackId = mediaId ?: return@collect
                val track = library.tracks.value.firstOrNull { it.id == trackId } ?: return@collect
                val repair = track.jsonOnlyLyrics()
                if (!repair && !settingsRepository.settings.value.automaticLyricsEnabled) return@collect
                if ((repair || needsAutomaticLyrics(track)) && automaticAttempts.add(track.id)) {
                    if (repair) lyricsRepair.add(track.id)
                    automaticLyricsQueue.send(track.id)
                }
            }
        }
        viewModelScope.launch {
            library.loaded.first { it }
            val broken = library.tracks.value.filter { track -> track.jsonOnlyLyrics() }
            broken.forEach { track ->
                if (automaticAttempts.add(track.id)) {
                    lyricsRepair.add(track.id)
                    automaticLyricsQueue.send(track.id)
                }
            }
        }
        viewModelScope.launch {
            playback.state.collect { state ->
                val key = _activeCollection.value ?: return@collect
                val ids = activeQueueIds
                if (ids.isNotEmpty() && state.queueIds.isNotEmpty() && ids.none { it in state.queueIds } &&
                    System.currentTimeMillis() - activeCollectionAt > 2_500L
                ) {
                    _activeCollection.value = null
                    activeQueueIds = emptySet()
                    activeSongByTrack = emptyMap()
                    persistActiveCollection()
                    return@collect
                }
                val mediaId = state.currentMediaId ?: return@collect
                val songId = activeSongByTrack[mediaId] ?: return@collect
                val previous = _collectionResume.value[key]
                val changed = previous?.songId != songId
                val now = System.currentTimeMillis()
                if (!changed && now - resumeWriteAt < 3_000L) return@collect
                resumeWriteAt = now
                _collectionResume.value = _collectionResume.value + (key to CollectionResumePoint(
                    songId = songId,
                    title = state.currentTitle ?: previous?.title.orEmpty(),
                    positionMs = state.positionMs.coerceAtLeast(0L),
                    at = now,
                ))
                persistResumePoints()
            }
        }
    }

    fun navigateTo(value: AppDestination) {
        if (value == AppDestination.NOW_PLAYING && destination.value != AppDestination.NOW_PLAYING) {
            returnDestination = destination.value
        } else if (value != AppDestination.NOW_PLAYING) {
            returnDestination = value
        }
        destination.value = value
        if (value != AppDestination.NOW_PLAYING) lyricsVisible.value = false
    }

    fun collapseNowPlaying() {
        val target = returnDestination.takeIf { it != AppDestination.NOW_PLAYING } ?: AppDestination.LIBRARY
        destination.value = target
        lyricsVisible.value = false
    }

    fun setSearch(value: String) {
        search.value = value
    }

    fun setLibraryFilter(value: LibraryFilter) {
        filter.value = value
    }

    fun setLibraryViewMode(value: LibraryViewMode) {
        viewMode.value = value
        libraryPreferences.edit().putString(KEY_VIEW_MODE, value.name).apply()
    }

    /** 自定义顺序：没排过的歌（新导入的）按导入时间接在最后。 */
    private fun customSorted(tracks: List<Track>, order: List<String>): List<Track> {
        val position = HashMap<String, Int>(order.size * 2)
        order.forEachIndexed { index, id -> position.putIfAbsent(id, index) }
        return tracks.sortedWith(compareBy<Track> { position[it.id] ?: Int.MAX_VALUE }.thenBy { it.addedAt }.thenBy { it.id })
    }

    fun setLibraryCustomOrder() {
        if (customOrder.value) return
        // 第一次切到自定义顺序时，以当前看到的排序作为起点
        if (customTrackOrder.value.isEmpty()) {
            saveCustomTrackOrder(sortTracks(library.tracks.value, sortMode.value, sortDescending.value).map(Track::id))
        }
        customOrder.value = true
        libraryPreferences.edit().putBoolean(KEY_SORT_CUSTOM, true).apply()
    }

    /**
     * 拖动后保存。moved 可能只是收藏或搜索结果里的那几首：只在它们原来占的位置之间重排，其他歌曲不动。
     */
    fun reorderLibraryTracks(moved: List<String>) {
        val full = customSorted(library.tracks.value, customTrackOrder.value).map(Track::id)
        val subset = moved.toHashSet()
        val next = moved.iterator()
        val merged = full.map { id -> if (id in subset && next.hasNext()) next.next() else id }
        saveCustomTrackOrder(merged)
    }

    private fun saveCustomTrackOrder(ids: List<String>) {
        customTrackOrder.value = ids
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val tmp = java.io.File(app.filesDir, "library_custom_order.txt.tmp")
                tmp.writeText(ids.joinToString("\n"))
                tmp.renameTo(customOrderFile)
            }
        }
    }

    fun setLibrarySortMode(value: LibrarySortMode) {
        if (customOrder.value) {
            customOrder.value = false
            libraryPreferences.edit().putBoolean(KEY_SORT_CUSTOM, false).apply()
            if (sortMode.value == value) return
        }
        if (sortMode.value == value) {
            setLibrarySortDescending(!sortDescending.value)
            return
        }
        sortMode.value = value
        libraryPreferences.edit().putString(KEY_SORT_MODE, value.name).apply()
        setLibrarySortDescending(value.defaultDescending)
    }

    fun setLibrarySortDescending(value: Boolean) {
        sortDescending.value = value
        libraryPreferences.edit().putBoolean(KEY_SORT_DESC, value).apply()
    }

    fun setPlayOrigin(origin: PlayOrigin?) {
        _playOrigin.value = origin
        persistPlayOrigin(origin)
    }

    private fun persistPlayOrigin(origin: PlayOrigin?) {
        val editor = savedPlayback.edit()
        if (origin == null) {
            editor.remove(KEY_ORIGIN_KIND).remove(KEY_ORIGIN_ID).remove(KEY_ORIGIN_TITLE).remove(KEY_ORIGIN_COVER).apply()
            return
        }
        editor.putString(KEY_ORIGIN_KIND, origin.kind)
            .putString(KEY_ORIGIN_ID, origin.id)
            .putString(KEY_ORIGIN_TITLE, origin.title)
            .putString(KEY_ORIGIN_COVER, origin.cover)
            .apply()
    }

    private fun readPersistedOrigin(): PlayOrigin? {
        val kind = savedPlayback.getString(KEY_ORIGIN_KIND, null)?.takeIf(String::isNotBlank) ?: return null
        val id = savedPlayback.getString(KEY_ORIGIN_ID, null).orEmpty()
        return PlayOrigin(
            kind = kind,
            id = id,
            title = savedPlayback.getString(KEY_ORIGIN_TITLE, null).orEmpty(),
            cover = savedPlayback.getString(KEY_ORIGIN_COVER, null),
        )
    }

    fun revealInLibrary(track: Track) {
        val origin = _playOrigin.value
        if (!track.isOnline) {
            val kind = origin?.kind?.takeIf { it == "folder" || it == "playlist" || it == "album" }
            val id = origin?.id.orEmpty()
            _trackReveal.value = LibraryReveal(track.id, kind ?: "folder", if (kind == null) "" else id)
            navigateTo(AppDestination.LIBRARY)
            return
        }
        when {
            // 从洛雪歌单里播放的：回到那个歌单，包括里面来自网易云的歌
            track.id.startsWith("kw:") || origin?.kind?.startsWith("kw:") == true -> {
                _onlineReveal.value = OnlineReveal(
                    provider = "kuwo",
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                )
                when (origin?.kind) {
                    "kw:BOARD" -> openKuwoBoard(origin.id)
                    "kw:PLAYLIST" -> origin.id.toLongOrNull()?.let { openKuwoPlaylist(it) }
                    "kw:LX" -> openLxPlaylist(origin.id)
                    else -> {
                        val source = origin?.kind.orEmpty().substringAfter("kw:PLAYLIST@", "")
                        val id = origin?.id?.toLongOrNull()
                        if (source.isNotEmpty() && id != null) openLxRemotePlaylist(source, id, origin.title, origin.cover)
                    }
                }
            }
            track.id.startsWith("ncm:") -> {
                val songId = track.id.removePrefix("ncm:").toLongOrNull() ?: return
                _onlineReveal.value = OnlineReveal(provider = "netease", trackId = track.id, songId = songId, title = track.title)
                val originKind = origin?.kind
                val originId = origin?.id?.toLongOrNull()
                if ((originKind == "ncm:PLAYLIST" || originKind == "ncm:ALBUM" || originKind == "ncm:CHART" || originKind == "ncm:DAILY") && originId != null) {
                    openNeteasePlaylist(
                        com.olbyine.music.data.NeteasePlaylistSummary(
                            originId,
                            origin?.title.orEmpty(),
                            origin?.cover,
                            0,
                            "",
                            liked = false,
                            own = false,
                            kind = runCatching { com.olbyine.music.data.NeteaseCollectionKind.valueOf(originKind.removePrefix("ncm:")) }
                                .getOrDefault(com.olbyine.music.data.NeteaseCollectionKind.PLAYLIST),
                        ),
                    )
                    return
                }
                viewModelScope.launch {
                    val albumId = runCatching { netease.song(songId)?.albumId?.takeIf { it > 0 } }.getOrNull()
                    if (albumId == null) {
                        _onlineReveal.value = null
                        message.value = "这首歌没有可打开的专辑页"
                    }
                    if (albumId != null) {
                        openNeteasePlaylist(
                            com.olbyine.music.data.NeteasePlaylistSummary(
                                albumId,
                                "专辑",
                                null,
                                0,
                                "",
                                liked = false,
                                own = false,
                                kind = com.olbyine.music.data.NeteaseCollectionKind.ALBUM,
                            ),
                        )
                    }
                }
            }
            track.id.startsWith("sc:") -> {
                val scId = track.id.removePrefix("sc:").toLongOrNull() ?: return
                _onlineReveal.value = OnlineReveal(
                    provider = "soundcloud",
                    trackId = track.id,
                    scTrackId = scId,
                    title = track.title,
                    scPlaylist = origin?.scPlaylist ?: origin?.scStubPlaylist(),
                )
            }
            else -> _onlineReveal.value = OnlineReveal(
                provider = "navidrome",
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                ndAlbum = origin?.ndAlbum ?: origin?.ndStubAlbum(),
                ndPlaylist = origin?.ndPlaylist ?: origin?.ndStubPlaylist(),
            )
        }
    }

    fun clearOnlineReveal() {
        _onlineReveal.value = null
    }

    fun clearTrackReveal() {
        _trackReveal.value = null
    }

    fun setLibraryFolderId(value: String?) {
        folderId.value = value
        if (value != null) playlistId.value = null
    }

    fun setActivePlaylistId(value: String?) {
        playlistId.value = value
        if (value != null) folderId.value = null
    }

    fun createPlaylist(name: String) = libraryAction {
        playlistId.value = library.createPlaylist(name).id
        folderId.value = null
    }

    fun renamePlaylist(id: String, name: String) = libraryAction { library.renamePlaylist(id, name) }

    fun deletePlaylist(id: String) = libraryAction {
        library.deletePlaylist(id)
        if (playlistId.value == id) playlistId.value = null
    }

    fun addToPlaylist(id: String, trackId: String) = libraryAction {
        library.addToPlaylist(id, trackId)
    }

    fun removeFromPlaylist(id: String, trackId: String) = libraryAction {
        library.removeFromPlaylist(id, trackId)
    }

    fun reorderPlaylistTracks(id: String, orderedTrackIds: List<String>) = libraryAction {
        library.reorderPlaylistTracks(id, orderedTrackIds)
    }

    private val _streamedPicker = MutableStateFlow(StreamedPlaylistUiState())
    val streamedPicker: StateFlow<StreamedPlaylistUiState> = _streamedPicker
    private var streamedPickerJob: Job? = null

    fun openStreamedPlaylistPicker(playlistId: String) {
        _streamedPicker.value = StreamedPlaylistUiState(open = true, target = playlistId)
        loadStreamedPlaylists(StreamedSource.NETEASE)
    }

    fun dismissStreamedPlaylistPicker() {
        streamedPickerJob?.cancel()
        streamedPickerJob = null
        _streamedPicker.value = StreamedPlaylistUiState()
    }

    fun selectStreamedSource(source: StreamedSource) {
        if (_streamedPicker.value.source == source && _streamedPicker.value.items.isNotEmpty()) return
        loadStreamedPlaylists(source)
    }

    private fun loadStreamedPlaylists(source: StreamedSource) {
        streamedPickerJob?.cancel()
        _streamedPicker.value = _streamedPicker.value.copy(source = source, loading = true, items = emptyList(), message = null)
        streamedPickerJob = viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    when (source) {
                        StreamedSource.NETEASE -> app.netease.playlists().map { playlist ->
                            StreamedPlaylistItem(
                                key = "ncm:${playlist.id}",
                                name = playlist.name,
                                count = playlist.trackCount,
                                cover = playlist.coverUrl,
                                source = source,
                            )
                        }
                        StreamedSource.LX -> app.lxPlaylists.all().map { playlist ->
                            StreamedPlaylistItem(
                                key = "lx:${playlist.id}",
                                name = playlist.name.ifBlank { "未命名歌单" },
                                count = playlist.songs.size,
                                cover = playlist.songs.firstOrNull()?.coverUrl,
                                source = source,
                            )
                        }
                        StreamedSource.SOUNDCLOUD -> app.soundCloud.myPlaylists().map { playlist ->
                            StreamedPlaylistItem(
                                key = "sc:${playlist.id}",
                                name = playlist.title,
                                count = playlist.trackCount,
                                cover = playlist.artworkUrl,
                                source = source,
                            )
                        }
                    }
                }
            }
            _streamedPicker.value = result.fold(
                onSuccess = { items ->
                    _streamedPicker.value.copy(
                        loading = false,
                        items = items,
                        message = if (items.isEmpty()) "${source.label}没有可用的歌单" else null,
                    )
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    _streamedPicker.value.copy(
                        loading = false,
                        items = emptyList(),
                        message = error.message?.takeIf { it.isNotBlank() && !it.startsWith("HTTP") } ?: "读取${source.label}歌单失败",
                    )
                },
            )
        }
    }

    fun importStreamedPlaylist(item: StreamedPlaylistItem) {
        val target = _streamedPicker.value.target ?: return
        if (_streamedPicker.value.importing != null) return
        _streamedPicker.value = _streamedPicker.value.copy(importing = item.key, message = null)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val tracks = when (item.source) {
                        StreamedSource.NETEASE -> app.netease.playlistSongs(item.key.removePrefix("ncm:").toLong())
                            .map { it.toTrack() }
                        StreamedSource.LX -> app.lxPlaylists.find(item.key.removePrefix("lx:"))
                            ?.songs?.filter { it.isMatched }?.map { it.toTrack() }.orEmpty()
                        StreamedSource.SOUNDCLOUD -> {
                            val id = item.key.removePrefix("sc:").toLong()
                            app.soundCloud.playlist(
                                com.olbyine.music.data.ScPlaylist(
                                    id = id,
                                    title = item.name,
                                    user = com.olbyine.music.data.ScUser(0, "", null),
                                    artworkUrl = item.cover,
                                    trackCount = item.count,
                                    album = false,
                                ),
                            ).tracks.map { it.toTrack() }
                        }
                    }
                    library.addStreamedToPlaylist(target, tracks)
                }
            }
            _streamedPicker.value = result.fold(
                onSuccess = { added ->
                    _streamedPicker.value.copy(
                        importing = null,
                        message = if (added > 0) "已加入 $added 首到「${library.playlists.value.firstOrNull { it.id == target }?.name ?: "歌单"}」" else "这些歌曲已经在歌单里了",
                    )
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    _streamedPicker.value.copy(
                        importing = null,
                        message = error.message?.takeIf { it.isNotBlank() && !it.startsWith("HTTP") } ?: "加入歌单失败",
                    )
                },
            )
        }
    }

    fun reorderPlaylists(orderedIds: List<String>) = libraryAction {
        library.reorderPlaylists(orderedIds)
    }

    fun addStreamedTrackToLibraryPlaylist(playlistId: String, track: Track) {
        viewModelScope.launch {
            runCatching { library.addStreamedToPlaylist(playlistId, listOf(track)) }
                .onSuccess { message.value = "已加入音乐库歌单" }
                .onFailure { message.value = "加入歌单失败：${it.message ?: "未知错误"}" }
        }
    }

    fun createLibraryPlaylistWithStreamedTrack(name: String, track: Track) {
        viewModelScope.launch {
            runCatching {
                val playlist = library.createPlaylist(name)
                library.addStreamedToPlaylist(playlist.id, listOf(track))
            }.onSuccess { message.value = "已新建歌单「$name」" }
                .onFailure { message.value = "新建歌单失败：${it.message ?: "未知错误"}" }
        }
    }

    private fun libraryAction(action: suspend () -> Unit) {
        viewModelScope.launch {
            try { action() }
            catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = "歌单操作失败：${error.message ?: "请重试"}"
            }
        }
    }

    private inline fun <reified T : Enum<T>> enumPreference(key: String, default: T): T =
        runCatching { enumValueOf<T>(libraryPreferences.getString(key, null) ?: default.name) }
            .getOrDefault(default)

    fun setLyricPreviewEnabled(value: Boolean) = settingsRepository.setLyricPreviewEnabled(value)
    fun setFullScreenCover(value: Boolean) = settingsRepository.setFullScreenCover(value)
    fun setFullCoverTopFade(value: Float) = settingsRepository.setFullCoverTopFade(value)
    fun setFullCoverBottomFade(value: Float) = settingsRepository.setFullCoverBottomFade(value)

    fun setLyricFontWeight(value: Int) = settingsRepository.setLyricFontWeight(value)

    fun setLiquidGlassEnabled(value: Boolean) = settingsRepository.setLiquidGlassEnabled(value)

    fun setLegacyGlassRenderer(value: Boolean) = settingsRepository.setLegacyGlassRenderer(value)

    fun setDockMinimize(value: Boolean) = settingsRepository.setDockMinimize(value)
    fun setScrollEdgeBar(value: Boolean) = settingsRepository.setScrollEdgeBar(value)
    fun setHdrHighlights(value: Boolean) = settingsRepository.setHdrHighlights(value)

    fun setDynamicAccentEnabled(value: Boolean) = settingsRepository.setDynamicAccentEnabled(value)

    fun setUsbBitPerfectEnabled(value: Boolean) = settingsRepository.setUsbBitPerfectEnabled(value)

    fun setPlayerGlassButtons(value: Boolean) = settingsRepository.setPlayerGlassButtons(value)

    fun setGlassPopups(value: Boolean) = settingsRepository.setGlassPopups(value)

    fun setGlassTuning(highlight: Float, blur: Float, opacity: Float, refraction: Float, gyro: Boolean) =
        settingsRepository.setGlassTuning(highlight, blur, opacity, refraction, gyro)

    fun setPopupBlur(value: Boolean) = settingsRepository.setPopupBlur(value)

    fun setCustomBackgroundBlur(value: Float) = settingsRepository.setCustomBackgroundBlur(value)

    fun setCustomBackgroundDim(value: Float) = settingsRepository.setCustomBackgroundDim(value)
    fun setAnimeTheme(value: String) = settingsRepository.setAnimeTheme(value)
    fun setExpressiveBeta(value: Boolean) = settingsRepository.setExpressiveBeta(value)
    fun setPlayerDesign(id: String) = settingsRepository.setPlayerDesign(id)
    fun setThemeDesign(id: String, accent: Long) = settingsRepository.setThemeDesign(id, accent)

    fun setCustomBackgroundOnPlayer(value: Boolean) = settingsRepository.setCustomBackgroundOnPlayer(value)

    fun importCustomBackground(uri: Uri) {
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { copyBackground(uri) }
                val previous = settingsRepository.settings.value.customBackgroundPath
                settingsRepository.setCustomBackground(file.absolutePath)
                if (previous != null && previous != file.absolutePath) {
                    withContext(Dispatchers.IO) { privateBackground(previous)?.delete() }
                }
                message.value = "已设置自定义背景"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = "背景导入失败：图片无效或无法读取"
            }
        }
    }

    fun clearCustomBackground() {
        val previous = settingsRepository.settings.value.customBackgroundPath ?: return
        settingsRepository.setCustomBackground(null)
        viewModelScope.launch(Dispatchers.IO) { privateBackground(previous)?.delete() }
    }

    private fun privateBackground(path: String): File? {
        val directory = File(getApplication<Application>().filesDir, "backgrounds").canonicalFile
        return File(path).canonicalFile.takeIf { it.parentFile == directory }
    }

    private fun copyBackground(uri: Uri): File {
        val resolver = getApplication<Application>().contentResolver
        val source = android.graphics.ImageDecoder.createSource(resolver, uri)
        val bitmap = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
            val scale = (2160f / longest).coerceAtMost(1f)
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val directory = File(getApplication<Application>().filesDir, "backgrounds").apply { mkdirs() }
        val file = File(directory, "bg-${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        return file
    }

    fun setPlayMode(shuffle: Boolean, repeatMode: Int) = playback.setPlayMode(shuffle, repeatMode)

    fun setMotionCover(value: Boolean) = settingsRepository.setMotionCover(value)
    fun setMotionBackground(value: Boolean) = settingsRepository.setMotionBackground(value)
    fun setBeatPulse(value: Boolean) = settingsRepository.setBeatPulse(value)

    fun setLyricBlur(value: Boolean) = settingsRepository.setLyricBlur(value)
    fun setLyricPlayedOpacity(value: Float) = settingsRepository.setLyricPlayedOpacity(value)
    fun setLyricWordByWord(value: Boolean) = settingsRepository.setLyricWordByWord(value)
    fun setLyricTranslation(value: Boolean) = settingsRepository.setLyricTranslation(value)
    fun setLyricRomanization(value: Boolean) = settingsRepository.setLyricRomanization(value)
    fun setLyricSubScale(value: Float) = settingsRepository.setLyricSubScale(value)
    fun setFloatingLyrics(value: Boolean) = settingsRepository.setFloatingLyrics(value)
    fun setLockScreenPlayer(value: Boolean) = settingsRepository.setLockScreenPlayer(value)
    fun setAodPlayer(value: Boolean) = settingsRepository.setAodPlayer(value)
    fun setAodOverSystem(value: Boolean) = settingsRepository.setAodOverSystem(value)
    fun setLockScreenStyle(value: String) = settingsRepository.setLockScreenStyle(value)
    fun setResumeAfterOtherApp(value: Boolean) = settingsRepository.setResumeAfterOtherApp(value)
    fun setFloatingLyricsMode(value: String) = settingsRepository.setFloatingLyricsMode(value)
    fun setFloatingLyricsLocked(value: Boolean) = settingsRepository.setFloatingLyricsLocked(value)
    fun setFloatingLyricsColor(value: Int) = settingsRepository.setFloatingLyricsColor(value)
    fun setWidgetStyle(value: Int) = settingsRepository.setWidgetStyle(value)
    fun setWidgetFps(value: Float) = settingsRepository.setWidgetFps(value)
    fun setLyricDoubleTapSeek(value: Boolean) = settingsRepository.setLyricDoubleTapSeek(value)
    fun setLyricMvStyle(value: String) = settingsRepository.setLyricMvStyle(value)
    fun setShowSourceSwitch(value: Boolean) = settingsRepository.setShowSourceSwitch(value)


    fun setBackgroundStyle(value: String) = settingsRepository.setBackgroundStyle(value)
    fun setLayoutMode(value: String) = settingsRepository.setLayoutMode(value)
    fun setAlbumStyle(value: String) = settingsRepository.setAlbumStyle(value)
    fun setAlbumSort(value: String, descending: Boolean) = settingsRepository.setAlbumSort(value, descending)
    fun setAlbumOrder(keys: List<String>) = settingsRepository.setAlbumOrder(keys)
    fun setUiStyle(value: UiStyle) = settingsRepository.setUiStyle(value)

    val usbDriverState: StateFlow<com.olbyine.music.playback.usb.UsbDriverState> =
        com.olbyine.music.playback.usb.UsbAudioDriver.state

    fun setUsbDirectDriver(value: Boolean) = settingsRepository.setUsbDirectDriver(value)
    fun setImportMinDuration(seconds: Int) = settingsRepository.setImportMinDuration(seconds)
    fun setImportSkipDuplicates(value: Boolean) = settingsRepository.setImportSkipDuplicates(value)
    fun setAutoScanFolders(value: Boolean) = settingsRepository.setAutoScanFolders(value)
    fun setAutoCompleteMetadata(value: Boolean) = settingsRepository.setAutoCompleteMetadata(value)
    fun setHapticArea(area: Int, enabled: Boolean) = settingsRepository.setHapticArea(area, enabled)
    fun setArtworkBackdrop(value: Boolean) = settingsRepository.setArtworkBackdrop(value)
    fun setPlayerFx(bit: Int, enabled: Boolean) = settingsRepository.setPlayerFx(bit, enabled)
    fun setNotificationLyrics(value: Boolean) = settingsRepository.setNotificationLyrics(value)
    fun setBluetoothLyrics(value: Boolean) = settingsRepository.setBluetoothLyrics(value)
    fun setTransitionMode(value: com.olbyine.music.data.TransitionMode) = settingsRepository.setTransitionMode(value)
    fun setCrossfadeSeconds(value: Float) = settingsRepository.setCrossfadeSeconds(value)
    fun setFloatOutput(value: Boolean) = settingsRepository.setFloatOutput(value)
    fun setEqEnabled(value: Boolean) = settingsRepository.setEqEnabled(value)
    fun setEqPreset(value: String) = settingsRepository.setEqPreset(value)
    fun setEqBand(index: Int, gain: Float) = settingsRepository.setEqBand(index, gain)
    fun setEqPreamp(value: Float) = settingsRepository.setEqPreamp(value)
    fun setBalance(value: Float) = settingsRepository.setBalance(value)
    fun setMonoAudio(value: Boolean) = settingsRepository.setMonoAudio(value)
    fun setUsbBitDepth(value: Int) = settingsRepository.setUsbBitDepth(value)
    fun setUsbDither(value: Boolean) = settingsRepository.setUsbDither(value)
    fun setUsbBufferMs(value: Int) = settingsRepository.setUsbBufferMs(value)
    fun setUsbVolumeSteps(value: Int) = settingsRepository.setUsbVolumeSteps(value)
    fun setUsbVolumeKeyStep(value: Int) = settingsRepository.setUsbVolumeKeyStep(value)
    fun setUsbVolumeMode(value: com.olbyine.music.data.UsbVolumeMode) = settingsRepository.setUsbVolumeMode(value)
    fun setUsbDsdMode(value: com.olbyine.music.playback.usb.UsbDsdMode) = settingsRepository.setUsbDsdMode(value)
    fun setUsbMaxVolume(value: Int) = settingsRepository.setUsbMaxVolume(value)
    fun setNeteaseOnline(value: Boolean) = settingsRepository.setNeteaseOnline(value)
    fun setNeteaseQualityWifi(value: String) = settingsRepository.setNeteaseQualityWifi(value)

    fun setNeteaseQualityMobile(value: String) = settingsRepository.setNeteaseQualityMobile(value)

    fun setPlayerFullscreen(value: String) = settingsRepository.setPlayerFullscreen(value)

    fun setKeepScreenOn(value: Boolean) = settingsRepository.setKeepScreenOn(value)

    fun setMultiAppPlayback(value: Boolean) = settingsRepository.setMultiAppPlayback(value)

    fun setPlayerButton(bit: Int, enabled: Boolean) = settingsRepository.setPlayerButton(bit, enabled)

    fun setStartPage(value: String) = settingsRepository.setStartPage(value)

    fun setStartLibrarySection(value: String) = settingsRepository.setStartLibrarySection(value)

    fun setStartStreamingProvider(value: String) = settingsRepository.setStartStreamingProvider(value)

    fun setNeteaseDownloadQuality(value: String) = settingsRepository.setNeteaseDownloadQuality(value)
    fun setNeteaseDownloadLyrics(value: Boolean) = settingsRepository.setNeteaseDownloadLyrics(value)

    fun setNeteaseDownloadCover(value: Boolean) = settingsRepository.setNeteaseDownloadCover(value)

    fun setDownloadSkipDuplicates(value: Boolean) = settingsRepository.setDownloadSkipDuplicates(value)

    fun setDownloadAskDuplicates(value: Boolean) = settingsRepository.setDownloadAskDuplicates(value)

    fun setCacheLimit(value: Int): kotlinx.coroutines.Job? {
        settingsRepository.setCacheLimit(value)
        return com.olbyine.music.data.CacheLimit.setLimit(value)
    }

    fun setDownloadParallel(value: Int) {
        settingsRepository.setDownloadParallel(value)
        downloadGate.setLimit(value)
    }

    fun backupJson(): String = app.backup.exportJson()

    fun summaryOf(json: String): com.olbyine.music.data.BackupSummary? = app.backup.summarize(json)

    fun uploadBackup(server: com.olbyine.music.data.WebDavServer, password: String) {
        if (_backupState.value.busy) return
        _backupState.value = _backupState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val url = app.backup.upload(server, password)
                _backupState.value = BackupUiState(
                    busy = false,
                    message = "已备份到 $url",
                    lastBackupAt = System.currentTimeMillis(),
                )
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _backupState.value = _backupState.value.copy(busy = false, message = error.message ?: "备份失败")
            }
        }
    }

    fun restoreBackup(json: String, reload: () -> Unit) {
        if (_backupState.value.busy) return
        _backupState.value = _backupState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val summary = app.backup.restore(json)
                _backupState.value = BackupUiState(
                    busy = false,
                    message = "已恢复 ${summary.entries} 项（${summary.keys.size} 组）",
                    lastRestoreAt = System.currentTimeMillis(),
                )
                reload()
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _backupState.value = _backupState.value.copy(busy = false, message = error.message ?: "恢复失败")
            }
        }
    }

    fun restoreBackupFromCloud(server: com.olbyine.music.data.WebDavServer, password: String, reload: () -> Unit) {
        if (_backupState.value.busy) return
        _backupState.value = _backupState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val json = app.backup.download(server, password)
                val summary = app.backup.restore(json)
                _backupState.value = BackupUiState(
                    busy = false,
                    message = "已从云端恢复 ${summary.entries} 项（${summary.keys.size} 组）",
                    lastRestoreAt = System.currentTimeMillis(),
                )
                reload()
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _backupState.value = _backupState.value.copy(busy = false, message = error.message ?: "恢复失败")
            }
        }
    }

    fun clearBackupMessage() {
        _backupState.value = _backupState.value.copy(message = null)
    }

    fun reloadSettings() {
        settingsRepository.reload()
    }

    fun deleteDownload(record: com.olbyine.music.data.DownloadRecord, removeFile: Boolean) {
        if (!removeFile) {
            app.downloadRecords.remove(record.songId)
            _downloadRecords.value = app.downloadRecords.all()
            _neteaseDownloads.value = _neteaseDownloads.value - record.songId
            message.value = "已移除「${record.title}」的下载记录"
            return
        }
        viewModelScope.launch {
            val folderGone = app.neteaseDownloader.deleteFiles(record)
            app.downloadRecords.remove(record.songId)
            _downloadRecords.value = app.downloadRecords.all()
            _neteaseDownloads.value = _neteaseDownloads.value - record.songId
            message.value = if (folderGone) {
                "已删除「${record.title}」"
            } else {
                "已删除文件，但文件夹需要「所有文件访问权限」才能移除，可在设置 → 下载里授权"
            }
        }
    }

    fun clearDownloadRecords(removeFiles: Boolean) {
        val records = app.downloadRecords.all()
        viewModelScope.launch {
            var foldersLeft = 0
            if (removeFiles) {
                records.forEach { record -> if (!app.neteaseDownloader.deleteFiles(record)) foldersLeft++ }
            }
            app.downloadRecords.clear()
            _downloadRecords.value = emptyList()
            _neteaseDownloads.value = emptyMap()
            message.value = when {
                !removeFiles -> "已清空下载记录（文件保留）"
                foldersLeft > 0 -> "已删除 ${records.size} 个文件，$foldersLeft 个空文件夹需要「所有文件访问权限」才能移除"
                else -> "已清空下载记录并删除 ${records.size} 个文件"
            }
        }
    }

    fun refreshDownloadRecords() {
        _downloadRecords.value = app.downloadRecords.all()
    }

    val downloadFolder: StateFlow<com.olbyine.music.data.DownloadFolder> get() = app.downloadLocation.folder

    fun chooseDownloadFolder(uri: Uri) {
        viewModelScope.launch {
            // 已经在扫描列表里的照样显示，不是的就别因为选作下载位置冒出来
            val scanned = library.isGranted(uri)
            runCatching { withContext(Dispatchers.IO) { app.downloadLocation.choose(uri) } }
                .onSuccess {
                    if (!scanned) library.hideFolder(uri)
                    message.value = "之后的下载会保存到 ${downloadFolder.value.label}"
                }
                .onFailure { message.value = "这个文件夹不能用来保存下载，请换一个" }
        }
    }

    fun resetDownloadFolder() {
        app.downloadLocation.reset()
        message.value = "已恢复默认下载位置 ${downloadFolder.value.label}"
    }

    fun canManageAllFiles(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return true
        return android.os.Environment.isExternalStorageManager()
    }

    fun hasFolderPermission(): Boolean = canManageAllFiles()

    private val downloadJobs = java.util.concurrent.ConcurrentHashMap<Long, kotlinx.coroutines.Job>()
    private val downloadGate = com.olbyine.music.data.DownloadGate(settingsRepository.settings.value.downloadParallel)
    private val downloadSongs = java.util.concurrent.ConcurrentHashMap<Long, com.olbyine.music.data.NeteaseSong>()

    fun pauseDownload(songId: Long) {
        val queued = _neteaseDownloads.value[songId]?.waiting == true
        downloadJobs.remove(songId)?.cancel()
        _neteaseDownloads.update { map ->
            val current = map[songId] ?: return@update map
            if (current.done || current.failed) return@update map
            map + (songId to current.copy(paused = true, waiting = false))
        }
        val state = _neteaseDownloads.value[songId] ?: return
        // 还没轮到的本来就没有通知，暂停时也不用发
        if (!queued) app.downloadNotifier.paused(songId, state.title, state.bytes)
        message.value = "已暂停「${state.title}」"
    }

    fun resumeDownload(songId: Long) {
        val state = _neteaseDownloads.value[songId] ?: return
        if (state.done || state.failed || !state.paused) return
        val song = downloadSongs[songId] ?: return
        startNeteaseDownload(song, state.level)
        message.value = "继续下载「${state.title}」"
    }

    fun cancelDownload(songId: Long) {
        val job = downloadJobs.remove(songId)
        downloadSongs.remove(songId)
        lxDownloads.remove(songId)
        lxDownloadInfos.remove(songId)
        val state = _neteaseDownloads.value[songId]
        _neteaseDownloads.update { it - songId }
        app.downloadNotifier.cancel(songId)
        viewModelScope.launch {
            runCatching { job?.cancelAndJoin() }
            app.neteaseDownloader.discard(songId)
        }
        if (state != null) message.value = "已取消「${state.title}」"
    }

    fun pauseAllDownloads() {
        val running = _neteaseDownloads.value.values.filter { !it.done && !it.failed && !it.paused }
        // 先停排队的，免得正在下的一停，它们又顶上来
        running.sortedByDescending { it.waiting }.forEach { pauseDownload(it.songId) }
        if (running.isNotEmpty()) message.value = "已暂停 ${running.size} 个下载"
    }

    fun resumeAllDownloads() {
        val paused = _neteaseDownloads.value.values.filter { it.paused && !it.done && !it.failed }
        paused.forEach { resumeDownload(it.songId) }
        if (paused.isNotEmpty()) message.value = "继续 ${paused.size} 个下载"
    }

    fun downloadNeteaseSong(song: com.olbyine.music.data.NeteaseSong, level: String) = downloadNeteaseSongs(listOf(song), level)

    private fun isDownloading(songId: Long): Boolean =
        _neteaseDownloads.value[songId]?.let { !it.done && !it.failed && !it.paused } == true

    fun downloadNeteaseSongs(songs: List<com.olbyine.music.data.NeteaseSong>, level: String) {
        // 同一首之前从洛雪歌单里下过的话，这次改回走网易云
        songs.filterNot { isDownloading(it.id) || _neteaseDownloads.value[it.id]?.paused == true }.forEach { lxDownloads.remove(it.id) }
        queueDownloads(songs, level)
    }

    private fun queueDownloads(songs: List<com.olbyine.music.data.NeteaseSong>, level: String) {
        val wanted = songs.distinctBy { it.id }.filterNot { isDownloading(it.id) }
        if (wanted.isEmpty()) return
        val settings = settingsRepository.settings.value
        if (!settings.downloadSkipDuplicates && !settings.downloadAskDuplicates) {
            wanted.forEach { startNeteaseDownload(it, level) }
            return
        }
        viewModelScope.launch {
            // 暂停着的是还没下完的，接着下就行，不算重复
            val paused = _neteaseDownloads.value.filterValues { it.paused }.keys
            val existing = app.neteaseDownloader.alreadyDownloaded(wanted.filter { it.id !in paused }, app.downloadRecords.all())
            val (duplicates, fresh) = wanted.partition { it.id in existing }
            fresh.filterNot { isDownloading(it.id) }.forEach { startNeteaseDownload(it, level) }
            if (duplicates.isEmpty()) return@launch
            if (settings.downloadSkipDuplicates) {
                recoverDownloadRecords(duplicates)
                message.value = when {
                    wanted.size == 1 -> "「${duplicates.first().title}」已经下载过，已跳过"
                    fresh.isEmpty() -> "这 ${duplicates.size} 首都已经下载过，已跳过"
                    else -> "已跳过 ${duplicates.size} 首下载过的歌曲，开始下载 ${fresh.size} 首"
                }
                return@launch
            }
            _duplicateDownloads.update { waiting ->
                val asked = waiting.flatMap { it.songs }.mapTo(HashSet()) { it.id }
                val asking = duplicates.filter { it.id !in asked }
                if (asking.isEmpty()) waiting else waiting + DuplicateDownloadPrompt(asking, level)
            }
        }
    }

    fun resolveDuplicateDownload(prompt: DuplicateDownloadPrompt, downloadAgain: Boolean) {
        if (prompt !in _duplicateDownloads.value) return
        _duplicateDownloads.update { it - prompt }
        if (downloadAgain) prompt.songs.filterNot { isDownloading(it.id) }.forEach { startNeteaseDownload(it, prompt.level) }
        else recoverDownloadRecords(prompt.songs)
    }

    /** 跳过不下的歌，如果下载管理里没有它，就按已有的文件补回去 */
    private fun recoverDownloadRecords(songs: List<com.olbyine.music.data.NeteaseSong>) {
        viewModelScope.launch {
            val before = app.downloadRecords.all()
            val found = app.neteaseDownloader.recoverRecords(songs, before)
            // 查文件的时候可能刚好下完了同一首，以新下的为准
            val fresh = (app.downloadRecords.all() - before.toSet()).mapTo(HashSet()) { it.songId }
            val missing = found.filter { it.songId !in fresh }
            if (missing.isEmpty()) return@launch
            app.downloadRecords.addAll(missing)
            _downloadRecords.value = app.downloadRecords.all()
        }
    }

    private fun startNeteaseDownload(song: com.olbyine.music.data.NeteaseSong, level: String) {
        downloadSongs[song.id] = song
        val settings = settingsRepository.settings.value
        val saveLyrics = settings.neteaseDownloadLyrics
        val saveCover = settings.neteaseDownloadCover
        downloadGate.setLimit(settings.downloadParallel)
        val existing = _neteaseDownloads.value[song.id]
        val resumeBytes = if (existing?.paused == true) existing.bytes else 0L
        _neteaseDownloads.update {
            it + (song.id to NeteaseDownloadState(
                songId = song.id,
                title = song.title,
                level = level,
                bytes = resumeBytes,
                waiting = true,
            ))
        }
        if (existing?.paused == true) app.downloadNotifier.cancel(song.id)
        val job = viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                downloadGate.withSlot {
                    _neteaseDownloads.update { map ->
                        val current = map[song.id] ?: return@update map
                        map + (song.id to current.copy(waiting = false))
                    }
                    app.downloadNotifier.progress(song.id, song.title, resumeBytes, 0L)
                    val lx = lxDownloads[song.id]
                    val lyrics = when {
                        !saveLyrics -> null
                        lx != null && (!lx.isMatched || lx.source in com.olbyine.music.data.LxSongRef.SOURCES) -> runCatching { neteaseSongFor(lx)?.let { netease.lyrics(it.id) } }.getOrNull()
                        lx != null && lx.source != "wy" -> runCatching { app.kuwo.lyrics(lx.id) }.getOrNull()
                        else -> runCatching { netease.lyrics(song.id) }.getOrNull()
                    }
                    var lastReport = 0L
                    suspend fun fetch(info: com.olbyine.music.data.NeteaseDownloadInfo) =
                        app.neteaseDownloader.download(song, info, lyrics, saveLyrics, saveCover) { written, total ->
                        val now = System.currentTimeMillis()
                        if (now - lastReport < 350L && (total <= 0L || written < total)) return@download
                        lastReport = now
                        val fraction = if (total > 0L) (written.toFloat() / total).coerceIn(0f, 1f) else 0f
                        _neteaseDownloads.update { map ->
                            val current = map[song.id] ?: return@update map
                            map + (song.id to current.copy(progress = fraction, bytes = written, totalBytes = total, paused = false))
                        }
                        app.downloadNotifier.progress(song.id, song.title, written, total)
                    }
                    suspend fun fetchLx(target: com.olbyine.music.data.KuwoSong): com.olbyine.music.data.DownloadedSong {
                        val info = lxDownloadInfo(target, level)
                        app.neteaseDownloader.discard(song.id)
                        lxDownloadInfos[song.id] = info
                        return fetch(info)
                    }
                    val resumed = lxDownloadInfos[song.id]?.takeIf { lx != null && resumeBytes > 0L }
                    val result = when {
                        lx == null -> fetch(netease.downloadInfo(song.id, level))
                        resumed != null -> try {
                            fetch(resumed)
                        } catch (error: Exception) {
                            // 暂停太久地址会过期，重新取一个从头下
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            fetchLx(lx)
                        }
                        else -> fetchLx(lx)
                    }.let { done ->
                        // 音源有时说是无损，给的却是 mp3，按实际文件标音质
                        if (lx != null && done.fileName.endsWith(".mp3", true) && done.level in setOf("lossless", "hires")) done.copy(level = "exhigh") else done
                    }
                    lxDownloadInfos.remove(song.id)
                    app.downloadRecords.add(
                        com.olbyine.music.data.DownloadRecord(
                            songId = song.id,
                            title = song.title,
                            artist = song.artist,
                            album = song.album,
                            fileName = result.fileName,
                            folder = result.folder,
                            bytes = result.bytes,
                            level = result.level,
                            audioUri = result.audioUri,
                            lyricsUri = result.lyricsUri,
                            coverUri = result.coverUri,
                            at = System.currentTimeMillis(),
                            tagged = result.tagged,
                            coverEmbedded = result.coverEmbedded,
                        folderUri = result.folderUri,
                        ),
                    )
                    _downloadRecords.value = app.downloadRecords.all()
                    _neteaseDownloads.update { map ->
                        val current = map[song.id] ?: NeteaseDownloadState(song.id, song.title, level)
                        map + (song.id to current.copy(progress = 1f, done = true, fileName = result.fileName, bytes = result.bytes))
                    }
                    val summary = buildString {
                        append(com.olbyine.music.data.NeteaseClient.qualityBadge(result.level))
                        if (result.tagged) append(" · 已写入标签")
                        if (result.coverEmbedded) append("和封面")
                        if (result.coverUri != null) append(" · 封面已单独保存")
                        if (result.lyricsSaved) append(" · 含歌词")
                    }
                    app.downloadNotifier.done(song.id, song.title, summary)
                    message.value = "已下载「${song.title}」· $summary · ${result.folder}"
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _neteaseDownloads.update { map ->
                    val current = map[song.id] ?: NeteaseDownloadState(song.id, song.title, level)
                    map + (song.id to current.copy(failed = true))
                }
                val reason = error.message ?: "下载失败"
                app.downloadNotifier.failed(song.id, song.title, reason)
                message.value = reason
            } finally {
                // 暂停后马上继续时，这里已经是新任务了，不能把它删掉
                coroutineContext[kotlinx.coroutines.Job]?.let { downloadJobs.remove(song.id, it) }
            }
        }
        downloadJobs[song.id] = job
        job.start()
    }

    /** 换音乐源：旧结果是别的平台的，先清掉 */
    fun setLxSearchSource(source: String) {
        val value = com.olbyine.music.data.LxSearchSource.normalize(source)
        if (value == _kuwo.value.searchSource) return
        settingsRepository.setLxSearchSource(value)
        kuwoJob?.cancel()
        _kuwo.update {
            it.copy(searchSource = value, results = emptyList(), playlists = emptyList(), searching = false, searchingPlaylists = false, message = null)
        }
    }

    fun searchKuwo(query: String) {
        kuwoJob?.cancel()
        _kuwo.update { it.copy(query = query, searching = query.isNotBlank(), searchingPlaylists = false, message = null) }
        if (query.isBlank()) {
            _kuwo.update { it.copy(results = emptyList()) }
            return
        }
        val source = _kuwo.value.searchSource
        kuwoJob = viewModelScope.launch {
            delay(LX_SEARCH_DEBOUNCE_MS)
            try {
                app.lxSearch.songs(source, query.trim()).collect { results -> _kuwo.update { it.copy(searching = false, results = results) } }
                if (_kuwo.value.results.isEmpty()) _kuwo.update { it.copy(message = "没有找到相关歌曲") }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _kuwo.update { it.copy(searching = false, message = lxSearchFailure(source, error)) }
            }
        }
    }

    private fun lxSearchFailure(source: String, error: Throwable): String {
        val name = com.olbyine.music.data.LxSearchSource.NAMES[source].orEmpty()
        return if (error is java.io.IOException) "${name}连不上，检查网络或换一个音乐源" else "${name}搜索失败：${error.message ?: "未知错误"}"
    }

    fun loadKuwoHot() {
        if (_kuwo.value.hot.isNotEmpty()) return
        viewModelScope.launch {
            val hot = runCatching { app.kuwo.hotSearch() }.getOrDefault(emptyList())
            _kuwo.value = _kuwo.value.copy(hot = hot)
        }
    }

    fun openKuwoBoard(id: String) {
        val known = _kuwo.value.boards.firstOrNull { it.id == id }
            ?: com.olbyine.music.data.KuwoClient.BOARDS.firstOrNull { it.id == id }
        openKuwoRemote(
            "kw:BOARD:$id",
            com.olbyine.music.data.KuwoCollection(known?.name.orEmpty(), known?.coverUrl, emptyList()),
            app.kuwo.boardPages(id),
            "读取榜单失败",
        )
    }

    fun openKuwoPlaylist(id: Long) {
        val known = (_kuwo.value.recommend + _kuwo.value.playlists).firstOrNull { it.id == id }
        openKuwoRemote(
            "kw:PLAYLIST:$id",
            com.olbyine.music.data.KuwoCollection(known?.name.orEmpty(), known?.coverUrl, emptyList()),
            app.kuwo.playlistPages(id),
            "读取歌单失败",
        )
    }

    /** 搜索结果里的歌单，可能来自任何一个音乐源 */
    fun openLxSearchPlaylist(playlist: com.olbyine.music.data.KuwoPlaylist) {
        if (playlist.source == "kw") openKuwoPlaylist(playlist.id)
        else openLxRemotePlaylist(playlist.source, playlist.id, playlist.name, playlist.coverUrl, playlist.description)
    }

    private fun openLxRemotePlaylist(source: String, id: Long, title: String, cover: String?, description: String = "") = openKuwoRemote(
        "kw:PLAYLIST@$source:$id",
        com.olbyine.music.data.KuwoCollection(title, cover, emptyList(), description),
        app.lxSearch.playlistPages(source, id),
        "读取歌单失败",
    )

    /** 点开就先进页面（用已知的名字和封面占位），歌曲读到多少显示多少 */
    private fun openKuwoRemote(
        key: String,
        stub: com.olbyine.music.data.KuwoCollection,
        pages: kotlinx.coroutines.flow.Flow<com.olbyine.music.data.KuwoCollection>,
        failure: String,
    ) {
        kuwoJob?.cancel()
        _kuwo.update {
            it.copy(
                collection = stub, collectionId = key, loadingCollection = true, collectionMessage = null,
                localMatches = emptyMap(), searching = false, searchingPlaylists = false, message = null,
            )
        }
        // 页面已经关掉或换成别的歌单时，晚到的内容不能再写进去
        fun change(block: (KuwoUiState) -> KuwoUiState) = _kuwo.update { if (it.collectionId == key) block(it) else it }
        kuwoJob = viewModelScope.launch {
            try {
                pages.collect { page ->
                    change {
                        it.copy(
                            collection = page.copy(
                                title = page.title.ifBlank { stub.title },
                                coverUrl = page.coverUrl ?: stub.coverUrl,
                                description = page.description.ifBlank { stub.description },
                            ),
                        )
                    }
                }
                change { it.copy(loadingCollection = false, collectionMessage = if (it.collection?.songs.isNullOrEmpty()) "这里没有歌曲" else null) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                change { it.copy(loadingCollection = false, collectionMessage = error.message ?: failure) }
            }
        }
    }

    fun closeKuwoCollection() {
        if (_kuwo.value.loadingCollection) kuwoJob?.cancel()
        _kuwo.value = _kuwo.value.copy(collection = null, collectionId = "", loadingCollection = false, collectionMessage = null, localMatches = emptyMap())
    }

    /** 打开的洛雪歌单里有哪些歌本地曲库已经有了，规则和网易云歌单一样 */
    private suspend fun matchLxLocally(songs: List<com.olbyine.music.data.KuwoSong>): Map<String, String> = withContext(Dispatchers.Default) {
        matchSongs(
            songs.map {
                RemoteSong(it.mediaId, it.title, com.olbyine.music.ui.PlaylistFilter.splitArtists(it.artist), it.album, it.durationMs, it.coverUrl)
            },
            library.tracks.value,
        )
    }

    init {
        viewModelScope.launch {
            _kuwo.map { it.collectionId to it.collection?.songs.orEmpty() }
                .distinctUntilChanged { a, b -> a.first == b.first && a.second === b.second }
                .collectLatest { (key, songs) ->
                    if (key.isEmpty() || songs.isEmpty()) return@collectLatest
                    library.loaded.first { it }
                    val found = matchLxLocally(songs)
                    _kuwo.update { if (it.collectionId == key) it.copy(localMatches = found) else it }
                }
        }
    }

    fun saveLxCollectionLocally() {
        val state = _kuwo.value
        val collection = state.collection ?: return
        val ids = collection.songs.mapNotNull { state.localMatches[it.mediaId] }.distinct()
        if (ids.isEmpty()) {
            message.value = "本地曲库里没有这个歌单的歌曲"
            return
        }
        viewModelScope.launch {
            runCatching { library.createPlaylistWithTracks("洛雪 · ${collection.title}".take(80), ids) }
                .onSuccess { message.value = "已创建本地歌单（${ids.size}/${collection.songs.size} 首）" }
                .onFailure { message.value = "创建歌单失败：${it.message ?: "未知错误"}" }
        }
    }

    /** 洛雪歌曲在网易云上对应的那一首：评论、歌手页、专辑页和下载的备用音源都用它；没有对应的返回 null */
    suspend fun neteaseSongFor(song: com.olbyine.music.data.KuwoSong): com.olbyine.music.data.NeteaseSong? {
        val id = (if (song.source == "wy" && song.isMatched) song.id else neteaseSongIdOf(song.toTrack())) ?: return null
        return runCatching { netease.song(id) }.getOrElse { if (it is CancellationException) throw it else null }
    }

    suspend fun lxCover(song: com.olbyine.music.data.KuwoSong): String? = app.kuwo.rowCover(song.id)

    /** 洛雪歌曲按下载编号记着：下载时靠它知道该走洛雪音源 */
    private val lxDownloads = java.util.concurrent.ConcurrentHashMap<Long, com.olbyine.music.data.KuwoSong>()
    /** 暂停后接着下要用同一个文件，换了地址就接不上了 */
    private val lxDownloadInfos = java.util.concurrent.ConcurrentHashMap<Long, com.olbyine.music.data.NeteaseDownloadInfo>()

    fun downloadLxSongs(songs: List<com.olbyine.music.data.KuwoSong>, level: String) {
        val ready = songs.distinctBy { it.downloadId }
        if (ready.isEmpty()) return
        if (ready.size > 1) message.value = "开始下载 ${ready.size} 首"
        val targets = ready.map { song ->
            com.olbyine.music.data.NeteaseSong(
                id = song.downloadId,
                title = song.title,
                artists = song.artist.split('、').map(String::trim).filter(String::isNotBlank),
                album = song.album,
                durationMs = song.durationMs,
                coverUrl = song.coverUrl,
                unavailable = false,
            )
        }
        ready.filterNot { isDownloading(it.downloadId) }.forEach { lxDownloads[it.downloadId] = it }
        queueDownloads(targets, level)
    }

    /** 先用自定义源，再试网易云里的同一首，酷我的歌最后退回内置直链（只有 mp3）；「播放音源」限定了哪种就只用哪种 */
    private suspend fun lxDownloadInfo(song: com.olbyine.music.data.KuwoSong, level: String): com.olbyine.music.data.NeteaseDownloadInfo {
        val resolver = com.olbyine.music.data.LxUrlResolver
        val quality = resolver.fromNeteaseLevel(level)
        val cover = song.coverUrl?.takeIf(String::isNotBlank)
            ?: when {
                !song.isMatched -> neteaseSongFor(song)?.coverUrl
                song.source == "wy" -> null
                else -> runCatching { app.kuwo.rowCover(song.id) }.getOrNull()
            }.orEmpty()
        fun info(url: String, lxLevel: String) = com.olbyine.music.data.NeteaseDownloadInfo(
            url = url, type = "", sizeBytes = 0L, bitrate = 0, level = resolver.toNeteaseLevel(lxLevel), coverUrl = cover,
        )
        val stream = try {
            kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                app.lxUrls.resolve(app.lxUrls.candidate(song), quality)
            }
        } catch (error: Exception) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (settingsRepository.settings.value.lxPlaybackSource == com.olbyine.music.data.LxPlaybackSource.CUSTOM) throw error
            null
        }
        if (stream != null) return info(stream.url, stream.level)
        val reasons = ArrayList<String>()
        suspend fun <T> attempt(block: suspend () -> T?): T? = try {
            block()
        } catch (error: Exception) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            error.message?.let(reasons::add)
            null
        }
        attempt {
            val id = if (song.source == "wy" && song.isMatched) song.id else neteaseSongFor(song)?.id
            id?.let { netease.downloadInfo(it, level) }
        }?.let { return if (it.coverUrl.isBlank()) it.copy(coverUrl = cover) else it }
        if (song.source != "wy" && song.isMatched) attempt {
            kotlinx.coroutines.runInterruptible(Dispatchers.IO) { app.lxUrls.builtinUrl(app.lxUrls.candidate(song), quality) }
        }
            ?.let { return info(it, com.olbyine.music.data.KuwoClient.builtinQuality(quality)) }
        error("没有拿到「${song.title}」的下载地址" + reasons.lastOrNull()?.let { "：$it" }.orEmpty())
    }

    fun searchKuwoPlaylists(query: String) {
        kuwoJob?.cancel()
        _kuwo.update { it.copy(query = query, searchingPlaylists = query.isNotBlank(), searching = false, message = null) }
        if (query.isBlank()) {
            _kuwo.update { it.copy(playlists = emptyList()) }
            return
        }
        val source = _kuwo.value.searchSource
        kuwoJob = viewModelScope.launch {
            delay(LX_SEARCH_DEBOUNCE_MS)
            try {
                app.lxSearch.playlists(source, query.trim()).collect { playlists -> _kuwo.update { it.copy(searchingPlaylists = false, playlists = playlists) } }
                if (_kuwo.value.playlists.isEmpty()) _kuwo.update { it.copy(message = "没有找到相关歌单") }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _kuwo.update { it.copy(searchingPlaylists = false, message = lxSearchFailure(source, error)) }
            }
        }
    }

    fun loadKuwoExplore() {
        if (_kuwo.value.loadingRecommend || _kuwo.value.loadingBoards) return
        if (_kuwo.value.recommend.isEmpty()) loadKuwoRecommend(_kuwo.value.recommendSort)
        if (_kuwo.value.boards.isEmpty()) loadKuwoBoards()
    }

    fun setKuwoRecommendSort(sort: String) {
        if (_kuwo.value.recommendSort == sort && _kuwo.value.recommend.isNotEmpty()) return
        _kuwo.value = _kuwo.value.copy(recommendSort = sort)
        loadKuwoRecommend(sort)
    }

    private fun loadKuwoRecommend(sort: String) {
        _kuwo.value = _kuwo.value.copy(loadingRecommend = true)
        viewModelScope.launch {
            val list = runCatching { app.kuwo.recommendPlaylists(sort) }.getOrDefault(emptyList())
            if (_kuwo.value.recommendSort != sort) return@launch
            _kuwo.value = _kuwo.value.copy(recommend = list, loadingRecommend = false)
        }
    }

    private fun loadKuwoBoards() {
        _kuwo.value = _kuwo.value.copy(loadingBoards = true)
        viewModelScope.launch {
            val list = runCatching { app.kuwo.leaderboards() }.getOrDefault(com.olbyine.music.data.KuwoClient.BOARDS)
            _kuwo.value = _kuwo.value.copy(boards = list, loadingBoards = false)
        }
    }

    private fun refreshLxFavorites() {
        _lxFavorites.value = runCatching { app.lxPlaylists.favoriteIds() }.getOrDefault(emptySet())
    }

    private val kuwoCoverCache = HashMap<Long, String?>()

    init {
        viewModelScope.launch {
            app.lxPlaylists.revision.drop(1).collect {                refreshLxFavorites()
                loadLxPlaylists()
            }
        }
    }

    suspend fun kuwoCover(songId: Long, title: String, artist: String): String? {
        if (songId <= 0L) return null
        kuwoCoverCache[songId]?.let { return it.ifBlank { null } }
        val url = runCatching { app.kuwo.coverFor(songId, title, artist) }.getOrNull()
        kuwoCoverCache[songId] = url.orEmpty()
        return url
    }

    fun toggleLxFavorite(song: com.olbyine.music.data.KuwoSong) {
        if (song.id <= 0L) return
        viewModelScope.launch {
            val enriched = if (song.source == "kw" && song.coverUrl.isNullOrBlank()) {
                val url = kuwoCover(song.id, song.title, song.artist)
                if (url.isNullOrBlank()) song else song.copy(coverUrl = url)
            } else {
                song
            }
            val added = runCatching { app.lxPlaylists.toggleFavorite(enriched) }.getOrNull() ?: return@launch
            message.value = if (added) "已加入「我的收藏」" else "已从「我的收藏」移除"
        }
    }

    fun loadLxPlaylists() {
        runCatching { app.lxPlaylists.ensureFavorites() }
        val playlists = app.lxPlaylists.all().sortedWith(
            compareByDescending<com.olbyine.music.data.LxPlaylist> { it.id == com.olbyine.music.data.LxPlaylistStore.FAVORITES_ID }
                .thenByDescending { it.createdAt },
        )
        _kuwo.value = _kuwo.value.copy(mine = playlists)
        refreshLxFavorites()
    }

    fun openLxMinePage() {
        _kuwo.value = _kuwo.value.copy(mineOpen = true)
        loadLxPlaylists()
    }

    fun closeLxMinePage() {
        _kuwo.value = _kuwo.value.copy(mineOpen = false)
    }

    fun openLxPlaylist(id: String) {
        val playlist = app.lxPlaylists.find(id) ?: return
        if (_kuwo.value.loadingCollection) kuwoJob?.cancel()
        _kuwo.value = _kuwo.value.copy(
            collection = playlist.toCollection(), collectionId = "lx:$id",
            loadingCollection = false, collectionMessage = null, localMatches = emptyMap(),
        )
        backfillLxCovers(id)
    }

    private fun backfillLxCovers(id: String) {
        val playlist = app.lxPlaylists.find(id) ?: return
        val missing = playlist.songs.count { it.coverUrl.isNullOrBlank() }
        if (missing == 0 || missing > 40) return
        viewModelScope.launch {
            var changed = false
            val patched = playlist.songs.map { song ->
                if (!song.isMatched || song.source != "kw" || !song.coverUrl.isNullOrBlank()) return@map song
                kotlinx.coroutines.delay(120L)
                val url = kuwoCover(song.id, song.title, song.artist)
                if (url.isNullOrBlank()) song else {
                    changed = true
                    song.copy(coverUrl = url)
                }
            }
            if (!changed) return@launch
            val covers = patched.filter { it.isMatched && !it.coverUrl.isNullOrBlank() }.associate { it.mediaId to it.coverUrl }
            val current = app.lxPlaylists.find(id) ?: return@launch
            app.lxPlaylists.add(current.copy(songs = current.songs.map { song ->
                if (song.coverUrl.isNullOrBlank()) song.copy(coverUrl = covers[song.mediaId]) else song
            }))
            loadLxPlaylists()
            if (_kuwo.value.collectionId == "lx:$id") {
                app.lxPlaylists.find(id)?.let { fresh -> _kuwo.value = _kuwo.value.copy(collection = fresh.toCollection()) }
            }
        }
    }

    fun deleteLxPlaylist(id: String) {
        if (id == com.olbyine.music.data.LxPlaylistStore.FAVORITES_ID) {
            message.value = "「我的收藏」不能删除"
            return
        }
        app.lxPlaylists.remove(id)
        loadLxPlaylists()
        if (_kuwo.value.collectionId == "lx:$id") {
            _kuwo.value = _kuwo.value.copy(collection = null, collectionId = "")
        }
        message.value = "已删除歌单"
    }

    /** 导入 .lxmc / .json 歌单文件；非酷我曲目按「歌名 + 歌手」在酷我匹配。 */
    fun importLxPlaylistFile(bytes: ByteArray, fallbackName: String = "导入的歌单") {
        val text = runCatching { com.olbyine.music.data.LxCodec.decode(bytes) }.getOrElse {
            message.value = "导入失败：${it.message ?: "文件无法读取"}"
            return
        }
        importLxPlaylist(text, fallbackName)
    }

    fun createLxPlaylist(name: String) {
        val playlist = app.lxPlaylists.create(name)
        loadLxPlaylists()
        message.value = "已新建歌单「${playlist.name}」"
    }

    fun renameLxPlaylist(id: String, name: String) {
        app.lxPlaylists.rename(id, name)
        loadLxPlaylists()
    }

    fun createLxPlaylistWithSongs(name: String, songs: List<com.olbyine.music.data.KuwoSong>) {
        val playlist = app.lxPlaylists.create(name)
        val added = app.lxPlaylists.addSongs(playlist.id, songs)
        loadLxPlaylists()
        message.value = if (added == 0) "已新建「${playlist.name}」" else "已新建「${playlist.name}」并添加 $added 首"
    }

    /** 播放页「加入歌单」对洛雪曲目走这里：把 Track 还原成 KuwoSong 再入库。 */
    fun addTrackToLxPlaylist(playlistId: String, track: Track) {
        val restored = com.olbyine.music.data.LxSongRef.songOf(track) ?: return
        val song = app.lxPlaylists.all().asSequence().flatMap { it.songs.asSequence() }.firstOrNull { it.mediaId == track.id }
            ?: (if (restored.source != "wy") app.kuwo.song(restored.id) else null) ?: restored
        addSongsToLxPlaylist(playlistId, listOf(song))
    }

    fun createLxPlaylistWithTrack(name: String, track: Track) {
        val restored = com.olbyine.music.data.LxSongRef.songOf(track) ?: return
        val song = app.lxPlaylists.all().asSequence().flatMap { it.songs.asSequence() }.firstOrNull { it.mediaId == track.id }
            ?: (if (restored.source != "wy") app.kuwo.song(restored.id) else null) ?: restored
        createLxPlaylistWithSongs(name, listOf(song))
    }

    fun addSongsToLxPlaylist(id: String, songs: List<com.olbyine.music.data.KuwoSong>) {
        if (songs.isEmpty()) return
        val added = app.lxPlaylists.addSongs(id, songs)
        loadLxPlaylists()
        val name = app.lxPlaylists.find(id)?.name.orEmpty()
        message.value = if (added == 0) "这些歌已经在「$name」里了" else "已添加 $added 首到「$name」"
    }

    fun removeSongFromLxPlaylistAt(id: String, index: Int) {
        val removed = app.lxPlaylists.removeSongAt(id, index)
        val playlist = app.lxPlaylists.find(id)
        loadLxPlaylists()
        if (playlist != null && _kuwo.value.collectionId == "lx:$id") {
            _kuwo.value = _kuwo.value.copy(collection = playlist.toCollection())
        }
        message.value = if (removed != null) "已从歌单移除「${removed.title}」" else "移除失败"
    }

    fun removeSongsFromLxPlaylistAt(id: String, indices: Collection<Int>) {
        val removed = app.lxPlaylists.removeSongsAt(id, indices)
        val playlist = app.lxPlaylists.find(id)
        loadLxPlaylists()
        if (playlist != null && _kuwo.value.collectionId == "lx:$id") {
            _kuwo.value = _kuwo.value.copy(collection = playlist.toCollection())
        }
        message.value = if (removed > 0) "已从歌单移除 $removed 首" else "移除失败"
    }

    fun removeSongFromLxPlaylist(id: String, songId: Long) {
        val title = app.lxPlaylists.find(id)?.songs?.firstOrNull { it.id == songId }?.title
        app.lxPlaylists.removeSong(id, songId)
        val playlist = app.lxPlaylists.find(id)
        loadLxPlaylists()
        if (playlist != null && _kuwo.value.collectionId == "lx:$id") {
            _kuwo.value = _kuwo.value.copy(collection = playlist.toCollection())
        }
        message.value = if (title != null) "已从歌单移除「$title」" else "已从歌单移除"
    }

    /** 导出成洛雪音乐可直接导入的 .lxmc 字节。 */
    fun exportLxPlaylist(id: String): ByteArray? {
        val playlist = app.lxPlaylists.find(id) ?: return null
        return runCatching { com.olbyine.music.data.LxCodec.encode(playlist) }.getOrElse {
            message.value = "导出失败：${it.message ?: "无法生成文件"}"
            null
        }
    }

    fun importLxPlaylist(text: String, fallbackName: String = "导入的歌单") {
        if (_kuwo.value.importing != null) return
        viewModelScope.launch {
            _kuwo.value = _kuwo.value.copy(importing = "正在解析…", message = null)
            try {
                val parsed = com.olbyine.music.data.LxPlaylistParser.parse(text, fallbackName)
                var total = 0
                var imported = 0
                var matched = 0
                parsed.forEach { playlist ->
                    val entries = playlist.entries
                    val songs = app.kuwo.matchEntries(entries) { completed, count ->
                        _kuwo.update { it.copy(importing = "正在匹配曲目 $completed/$count") }
                    }
                    if (songs.isNotEmpty()) {
                        app.lxPlaylists.add(
                            com.olbyine.music.data.LxPlaylist(
                                id = com.olbyine.music.data.LxPlaylistStore.newId(),
                                name = playlist.name,
                                songs = songs,
                                createdAt = System.currentTimeMillis(),
                                origin = "洛雪 lxmc",
                                rawName = playlist.rawName,
                                locationUpdateTime = playlist.locationUpdateTime,
                            ),
                        )
                        imported++
                    }
                    total += songs.size
                    matched += songs.count { it.isMatched }
                }
                loadLxPlaylists()
                _kuwo.value = _kuwo.value.copy(importing = null)
                message.value = if (imported == 0) {
                    "没有可播放的曲目（非酷我音源需要在酷我搜到同名歌曲）"
                } else {
                    "已导入 $imported 个歌单，共 $total 首 · 已匹配 $matched 首 · 待匹配 ${total - matched} 首"
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _kuwo.value = _kuwo.value.copy(importing = null)
                message.value = "导入失败：${error.message ?: "JSON 格式不正确"}"
            }
        }
    }

    fun retryLxMatches(id: String) {
        if (_kuwo.value.importing != null) return
        val playlist = app.lxPlaylists.find(id) ?: return
        val pending = playlist.songs.filter { !it.isMatched && it.original != null }
        if (pending.isEmpty()) return
        _kuwo.update { it.copy(importing = "正在重新匹配 0/${pending.size}") }
        viewModelScope.launch {
            try {
                val results = app.kuwo.matchEntries(pending.mapNotNull { it.original }) { completed, count ->
                    _kuwo.update { it.copy(importing = "正在重新匹配 $completed/$count") }
                }
                val current = app.lxPlaylists.find(id) ?: return@launch
                app.lxPlaylists.add(current.copy(songs = com.olbyine.music.data.LxPlaylistUpdates.applyMatches(current.songs, pending, results)))
                loadLxPlaylists()
                if (_kuwo.value.collectionId == "lx:$id") {
                    app.lxPlaylists.find(id)?.let { fresh -> _kuwo.update { it.copy(collection = fresh.toCollection()) } }
                }
                val matched = results.count { it.isMatched }
                message.value = "本次匹配 $matched 首 · 仍待匹配 ${results.size - matched} 首"
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                message.value = "重新匹配失败，原曲目已保留"
            } finally {
                _kuwo.update { it.copy(importing = null) }
            }
        }
    }

    fun playKuwo(songs: List<com.olbyine.music.data.KuwoSong>, index: Int, shuffle: Boolean = false, startMs: Long = 0L) {
        if (songs.isEmpty()) return
        val state = _kuwo.value
        val key = state.collectionId
        val selected = index.coerceIn(0, songs.lastIndex)
        // 本地曲库里有的直接放本地文件，和网易云歌单一样
        val local = if (state.localMatches.isEmpty()) emptyMap() else library.tracks.value.associateBy(Track::id)
        val routed = songs.map { song ->
            (if (key.isBlank()) null else state.localMatches[song.mediaId]?.let(local::get)) ?: song.takeIf { it.isMatched }?.toTrack()
        }
        if (!shuffle && routed[selected] == null) {
            message.value = "这首歌尚未匹配，点击「重新匹配」重试"
            return
        }
        val queue = routed.filterNotNull()
        if (queue.isEmpty()) {
            message.value = "暂无已匹配曲目，请先重新匹配"
            return
        }
        onlineTracks.value = onlineTracks.value + queue.filter(Track::isOnline).associateBy(Track::id)
        val start = routed.take(selected).count { it != null }.coerceIn(0, queue.lastIndex)
        if (!shuffle && openPlayerIfCurrent(queue[start])) return
        if (shuffle && !uiState.value.playback.shuffleEnabled) playback.toggleShuffle()
        _activeCollection.value = key.ifBlank { null }
        activeQueueIds = if (key.isBlank()) emptySet() else queue.mapTo(HashSet(), Track::id)
        activeSongByTrack = if (key.isBlank()) emptyMap() else songs.indices.mapNotNull { i -> routed[i]?.let { it.id to songs[i].storageId } }.toMap()
        activeCollectionAt = System.currentTimeMillis()
        persistActiveCollection()
        setPlayOrigin(
            if (key.isBlank()) {
                null
            } else {
                val mine = key.startsWith("lx:")
                PlayOrigin(
                    kind = if (mine) "kw:LX" else key.substringBeforeLast(':'),
                    id = if (mine) key.removePrefix("lx:") else key.substringAfterLast(':'),
                    title = state.collection?.title.orEmpty(),
                    cover = state.collection?.coverUrl,
                )
            },
        )
        playback.playQueue(queue, if (shuffle) queue.indices.random() else start)
        if (startMs > 1_000L) viewModelScope.launch {
            delay(700)
            playback.seekTo(startMs)
        }
        openPlayerForPlayback()
    }

    /** 接着上次在这个歌单里听到的位置播放；那首歌已经不在了就从头开始 */
    fun resumeLxCollection() {
        val state = _kuwo.value
        val songs = state.collection?.songs.orEmpty()
        val point = _collectionResume.value[state.collectionId] ?: return
        if (songs.isEmpty()) return
        val index = songs.indexOfFirst { it.storageId == point.songId && (it.isMatched || it.mediaId in state.localMatches) }
        if (index >= 0) playKuwo(songs, index, startMs = point.positionMs)
        else playKuwo(songs, songs.indexOfFirst { it.isMatched || it.mediaId in state.localMatches }.coerceAtLeast(0))
    }

    fun setKuwoQualityWifi(value: String) = settingsRepository.setKuwoQualityWifi(value)

    fun setKuwoQualityMobile(value: String) = settingsRepository.setKuwoQualityMobile(value)

    fun setLxPlaybackSource(value: String) {
        if (value == settingsRepository.settings.value.lxPlaybackSource) return
        settingsRepository.setLxPlaybackSource(value)
        // 暂停中的下载记着旧音源的地址，继续时要重新取
        lxDownloadInfos.clear()
        val track = uiState.value.currentTrack ?: return
        if (track.id.startsWith("kw:") || com.olbyine.music.data.LxTrackRouting.isImportedNetease(track.id, track.uri)) playback.reloadCurrent()
    }

    fun setAutoUpdateCheck(value: Boolean) {
        settingsRepository.setAutoUpdateCheck(value)
        if (value) checkForUpdates()
    }

    fun dismissAppUpdate() {
        _appUpdate.value = null
    }

    fun checkForUpdates(manual: Boolean = false) {
        // 启动时的自动检查还没回来就点了手动：等那一次的结果，出来后照样要给回应
        if (manual) updateAsked = true
        if (_updateChecking.value) return
        _updateChecking.value = true
        viewModelScope.launch {
            val result = runCatching { app.updateChecker.check() }
            _updateChecking.value = false
            val asked = updateAsked
            updateAsked = false
            result.onSuccess { update ->
                _appUpdate.value = update
                _updateStatus.value = if (update == null) "已是最新版本 ${com.olbyine.music.BuildConfig.VERSION_NAME}" else "发现新版本 ${update.version}"
                if (asked && update == null) message.value = "已是最新版本"
            }.onFailure { error ->
                if (error is CancellationException) throw error
                val reason = "检查失败：${error.message ?: "网络不可用"}"
                if (asked) {
                    _updateStatus.value = reason
                    message.value = reason
                }
            }
        }
    }

    fun switchNeteaseQuality(value: String) {
        if (com.olbyine.music.data.NetworkState.onCellular()) settingsRepository.setNeteaseQualityMobile(value)
        else settingsRepository.setNeteaseQualityWifi(value)
        if (uiState.value.currentTrack?.id?.startsWith("ncm:") == true) playback.reloadCurrent(value)
        message.value = "已切换为${com.olbyine.music.data.NeteaseClient.QUALITIES.firstOrNull { it.first == value }?.second ?: value}"
    }

    fun switchKuwoQuality(value: String) {
        if (com.olbyine.music.data.NetworkState.onCellular()) settingsRepository.setKuwoQualityMobile(value)
        else settingsRepository.setKuwoQualityWifi(value)
        if (uiState.value.currentTrack?.id?.startsWith("kw:") == true) playback.reloadCurrent(value)
        message.value = "洛雪音质已切换为" + (com.olbyine.music.data.KuwoClient.QUALITIES.firstOrNull { it.first == value }?.second ?: value)
    }

    fun setOutputMode(mode: OutputMode) {
        settingsRepository.setUsbDirectDriver(mode == OutputMode.USB_DRIVER)
        settingsRepository.setFloatOutput(mode == OutputMode.HI_RES)
    }

    fun setUsbVolume(value: Int) = com.olbyine.music.playback.usb.UsbAudioDriver.setVolume(value)

    fun retryUsbDriver() = com.olbyine.music.playback.usb.UsbAudioDriver.retry()

    val appleMusicSettings: StateFlow<AppleMusicSettings> = app.appleMusic.settings

    fun setAppleStorefront(value: String) = app.appleMusic.setStorefront(value)

    suspend fun verifyAppleToken(): String = app.appleMusic.verifyToken().fold(
        onSuccess = { "令牌有效 · 账号地区 ${it.storefront.uppercase()} · 语言 ${it.language}" },
        onFailure = { it.message ?: "验证失败" },
    )

    fun setAppleUserToken(value: String?) {
        app.appleMusic.setUserToken(value)
        message.value = if (value.isNullOrBlank()) "已移除 Apple Music 令牌" else "已保存 Apple Music 令牌"
    }

    private val motionRepository by lazy { MotionArtworkRepository(getApplication(), app.appleMusic) }

    private data class MotionQuery(val title: String, val artist: String, val album: String, val durationMs: Long)

    private data class MotionNow(val mediaId: String?, val title: String, val artist: String, val album: String, val durationMs: Long)

    @OptIn(ExperimentalCoroutinesApi::class)
    val motionArtwork: StateFlow<MotionArtwork?> = combine(
        library.tracks,
        playback.state
            .map { state ->
                // 切歌瞬间播放器里的时长可能还是上一首的，拿去匹配会把对的结果筛掉，所以这里不用（曲库里的歌仍用曲库时长）
                MotionNow(state.currentMediaId, state.currentTitle.orEmpty(), state.currentArtist.orEmpty(), state.currentAlbum.orEmpty(), 0L)
            }
            .distinctUntilChanged(),
        _externalLyrics,
        settingsRepository.settings,
    ) { tracks, now, external, settings ->
        if (!settings.motionCover && !settings.motionBackground) return@combine null
        if (external.visible) {
            external.nowPlaying?.let { MotionQuery(it.title, it.artist, it.album, it.durationMs) }
        } else {
            val fromLibrary = tracks.firstOrNull { it.id == now.mediaId }
            when {
                fromLibrary != null -> MotionQuery(
                    fromLibrary.title,
                    fromLibrary.artist.takeUnless { a -> a == "未知艺术家" }.orEmpty(),
                    fromLibrary.album.takeUnless { a -> a == "未知专辑" }.orEmpty(),
                    fromLibrary.durationMs,
                )
                now.title.isNotBlank() -> MotionQuery(
                    now.title,
                    now.artist.takeUnless { a -> a == "未知艺术家" }.orEmpty(),
                    now.album.takeUnless { a -> a == "未知专辑" }.orEmpty(),
                    now.durationMs,
                )
                else -> null
            }
        }
    }
        .distinctUntilChanged()
        .transformLatest { query ->
            emit(null)
            if (query != null) emit(runCatching { motionRepository.forTrack(query.title, query.artist, query.album, query.durationMs) }.getOrNull())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    private val _playlistImport = MutableStateFlow(PlaylistImportUiState())
    val playlistImport: StateFlow<PlaylistImportUiState> = _playlistImport
    private var playlistImportJob: Job? = null

    private val spotify get() = app.spotify

    fun openPlaylistImport(source: PlaylistSource = PlaylistSource.NETEASE) {
        _playlistImport.value = PlaylistImportUiState(
            visible = true,
            source = source,
            spotifyConnected = spotify.connected.value,
            spotifyClientId = spotify.clientId,
        )
        if (source == PlaylistSource.SPOTIFY && spotify.connected.value) loadSpotifyPlaylists()
    }

    fun selectPlaylistSource(source: PlaylistSource) {
        playlistImportJob?.cancel()
        _playlistImport.value = _playlistImport.value.copy(source = source, playlist = null, matches = emptyMap(), message = null, loading = false)
        if (source == PlaylistSource.SPOTIFY && spotify.connected.value && _playlistImport.value.spotifyPlaylists.isEmpty()) loadSpotifyPlaylists()
    }

    fun spotifyLoginUrl(clientId: String): Uri? = try {
        spotify.authorizeUrl(clientId).also { _playlistImport.value = _playlistImport.value.copy(spotifyClientId = clientId.trim(), message = null) }
    } catch (error: IllegalArgumentException) {
        _playlistImport.value = _playlistImport.value.copy(message = error.message)
        null
    }

    fun completeSpotifyLogin(redirect: Uri) {
        viewModelScope.launch {
            try {
                spotify.completeLogin(redirect)
                message.value = "已连接 Spotify"
                openPlaylistImport(PlaylistSource.SPOTIFY)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = error.message ?: "Spotify 连接失败"
            }
        }
    }

    fun logoutSpotify() {
        spotify.logout()
        _playlistImport.value = _playlistImport.value.copy(spotifyConnected = false, spotifyPlaylists = emptyList(), playlist = null, matches = emptyMap())
    }

    private fun loadSpotifyPlaylists() {
        playlistImportJob?.cancel()
        _playlistImport.value = _playlistImport.value.copy(loading = true, message = null)
        playlistImportJob = viewModelScope.launch {
            try {
                val lists = spotify.myPlaylists()
                _playlistImport.value = _playlistImport.value.copy(loading = false, spotifyPlaylists = lists, spotifyConnected = true)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _playlistImport.value = _playlistImport.value.copy(
                    loading = false,
                    spotifyConnected = spotify.connected.value,
                    message = error.message ?: "读取 Spotify 歌单失败",
                )
            }
        }
    }

    fun fetchNeteasePlaylist(input: String) {
        playlistImportJob?.cancel()
        _playlistImport.value = _playlistImport.value.copy(loading = true, message = null, playlist = null, matches = emptyMap())
        playlistImportJob = viewModelScope.launch {
            try {
                val playlist = when (_playlistImport.value.source) {
                    PlaylistSource.NETEASE -> metadataRepository.neteasePlaylist(input)
                    PlaylistSource.SPOTIFY -> spotify.playlist(input)
                }
                val matches = withContext(Dispatchers.Default) { matchSongs(playlist.songs, uiState.value.tracks) }
                _playlistImport.value = _playlistImport.value.copy(loading = false, playlist = playlist, matches = matches)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _playlistImport.value = _playlistImport.value.copy(
                    loading = false,
                    message = error.message?.takeIf { it.isNotBlank() && !it.startsWith("HTTP") } ?: "获取歌单失败，请检查链接与网络",
                )
            }
        }
    }

    fun confirmPlaylistImport() {
        val current = _playlistImport.value
        val playlist = current.playlist ?: return
        val ids = playlist.songs.mapNotNull { current.matches[it.id] }
        if (ids.isEmpty()) {
            _playlistImport.value = current.copy(message = "本地曲库里没有这个歌单的歌曲")
            return
        }
        viewModelScope.launch {
            try {
                library.createPlaylistWithTracks("${current.source.label} · ${playlist.name}".take(80), ids)
                _playlistImport.value = PlaylistImportUiState()
                message.value = "已导入歌单：${ids.distinct().size}/${playlist.songs.size} 首在本地找到"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _playlistImport.value = current.copy(message = "创建歌单失败：${error.message ?: "未知错误"}")
            }
        }
    }

    fun dismissPlaylistImport() {
        playlistImportJob?.cancel()
        _playlistImport.value = PlaylistImportUiState()
    }

    private fun matchSongs(songs: List<RemoteSong>, tracks: List<Track>): Map<String, String> {
        fun key(value: String) = OnlineMetadataRepository.normalize(value)
        val version = com.olbyine.music.data.SongVersion
        val byTitle = tracks.groupBy { version.bare(it.title) }
        val result = HashMap<String, String>()
        for (song in songs) {
            val artists = song.artists.map(::key).filter(String::isNotBlank)
            fun artistMatches(track: Track): Boolean {
                val local = key(track.artist)
                return local.isNotBlank() && artists.any { local.contains(it) || it.contains(local) }
            }
            // 先排除不是同一首的（版本不同、时长差太多、歌手不对），再从剩下的里挑最像的
            val best = byTitle[version.bare(song.title)].orEmpty()
                .filter { track ->
                    version.sameRecording(song.title, song.durationMs, track.title, track.durationMs) &&
                        (artists.isEmpty() || track.artist.isBlank() || track.artist == "未知艺术家" || artistMatches(track))
                }
                .maxByOrNull { track ->
                    var score = 0
                    if (key(track.title) == key(song.title)) score += 2
                    if (artistMatches(track)) score += 4
                    if (song.durationMs > 0 && abs(track.durationMs - song.durationMs) < 4_000) score += 1
                    score
                } ?: continue
            result[song.id] = best.id
        }
        return result
    }

    private val externalMonitor by lazy { ExternalMediaMonitor(getApplication()) }
    private var externalJob: Job? = null
    private var externalLyricsJob: Job? = null

    fun openExternalLyrics() {
        val access = externalMonitor.hasAccess()
        _externalLyrics.value = _externalLyrics.value.copy(visible = true, access = access)
        if (!access || externalJob?.isActive == true) return
        if (!externalMonitor.start()) {
            _externalLyrics.value = _externalLyrics.value.copy(access = false)
            return
        }
        externalJob = viewModelScope.launch {
            var lastKey: String? = null
            externalMonitor.state.collect { playing ->
                _externalLyrics.value = _externalLyrics.value.copy(nowPlaying = playing)
                val key = playing?.key
                if (key != lastKey) {
                    lastKey = key
                    loadExternalLyrics(playing)
                    findExternalCover(playing)
                }
            }
        }
    }

    fun refreshExternalAccess() {
        if (!_externalLyrics.value.visible) return
        if (externalMonitor.hasAccess() && externalJob?.isActive != true) openExternalLyrics()
        else _externalLyrics.value = _externalLyrics.value.copy(access = externalMonitor.hasAccess())
    }

    private var externalCoverJob: Job? = null

    private fun findExternalCover(playing: ExternalNowPlaying?) {
        externalCoverJob?.cancel()
        if (playing == null || playing.title.isBlank()) return
        externalCoverJob = viewModelScope.launch {
            delay(1_500)
            val current = _externalLyrics.value
            if (current.nowPlaying?.key != playing.key || current.artworkPath != null) return@launch
            val path = runCatching {
                withContext(Dispatchers.IO) {
                    val candidates = metadataRepository.search(playing.title, playing.artist, playing.album)
                    val best = candidates.firstOrNull { candidate ->
                        candidate.coverUrl != null &&
                            OnlineMetadataRepository.normalize(candidate.title) == OnlineMetadataRepository.normalize(playing.title)
                    } ?: candidates.firstOrNull { it.coverUrl != null } ?: return@withContext null
                    val bytes = metadataRepository.downloadCover(best)
                    val directory = File(getApplication<Application>().cacheDir, "external-covers").apply { mkdirs() }
                    directory.listFiles()?.sortedBy { it.lastModified() }?.dropLast(20)?.forEach { it.delete() }
                    File(directory, "cover-${OnlineMetadataRepository.hash(playing.key)}.jpg").apply { writeBytes(bytes) }.absolutePath
                }
            }.getOrNull() ?: return@launch
            if (_externalLyrics.value.nowPlaying?.key == playing.key) {
                _externalLyrics.value = _externalLyrics.value.copy(fallbackArtworkPath = path, fallbackKey = playing.key)
            }
        }
    }

    fun closeExternalLyrics() {
        externalJob?.cancel()
        externalLyricsJob?.cancel()
        externalCoverJob?.cancel()
        externalMonitor.stop()
        _externalLyrics.value = ExternalLyricsUiState()
    }

    override fun onCleared() {
        if (externalJob != null) externalMonitor.stop()
        // 倒计时跑在这个 ViewModel 里，它没了倒计时也就停了，通知不能留着
        sleepNotifier.release()
        super.onCleared()
    }

    fun externalTogglePlay() = externalMonitor.togglePlay()
    fun externalNext() { externalMonitor.next() }
    fun externalPrevious() { externalMonitor.previous() }
    fun externalSeek(positionMs: Long) { externalMonitor.seekTo(positionMs) }

    private fun loadExternalLyrics(playing: ExternalNowPlaying?) {
        externalLyricsJob?.cancel()
        if (playing == null || playing.title.isBlank()) {
            _externalLyrics.value = _externalLyrics.value.copy(document = LyricsDocument.Empty, searching = false, message = null)
            return
        }
        _externalLyrics.value = _externalLyrics.value.copy(document = LyricsDocument.Empty, searching = true, message = null)
        externalLyricsJob = viewModelScope.launch {
            try {
                val local = uiState.value.tracks.firstOrNull {
                    it.hasLyrics && it.title.equals(playing.title, ignoreCase = true) &&
                        (playing.artist.isBlank() || it.artist.contains(playing.artist.substringBefore('/').trim(), ignoreCase = true))
                }
                val document = if (local != null) {
                    val text = library.lyricsText(local.id)
                    text?.let {
                        withContext(Dispatchers.Default) {
                            LyricsParser.parseBundle(it.lines, it.words, it.translation, it.romanization)
                                .copy(rawTtml = listOfNotNull(it.words, it.lines).firstOrNull { raw -> TTML_ROOT.containsMatchIn(raw) })
                        }
                    }
                } else null
                val resolved = document ?: run {
                    val probe = externalProbeTrack(playing)
                    val candidate = onlineLyricsRepository.quickMatch(probe) ?: return@run null
                    val full = if (candidate.source == "amll-ttml" && candidate.wordLyrics.isBlank()) {
                        onlineLyricsRepository.downloadAmllCandidate(candidate)
                    } else candidate
                    withContext(Dispatchers.Default) {
                        LyricsParser.parseBundle(full.lyrics, full.wordLyrics, full.translationLyrics, full.romanLyrics)
                            .copy(rawTtml = listOf(full.wordLyrics, full.lyrics).firstOrNull { raw -> TTML_ROOT.containsMatchIn(raw) })
                    }
                }
                _externalLyrics.value = _externalLyrics.value.copy(
                    document = resolved?.copy(trackId = playing.key) ?: LyricsDocument.Empty,
                    searching = false,
                    message = if (resolved == null || resolved.lines.isEmpty()) "没有找到这首歌的歌词" else null,
                )
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _externalLyrics.value = _externalLyrics.value.copy(searching = false, message = "歌词获取失败，请检查网络")
            }
        }
    }

    private fun externalProbeTrack(playing: ExternalNowPlaying) = Track(
        id = "external:${playing.key.hashCode()}",
        uri = "",
        title = playing.title,
        artist = playing.artist,
        album = playing.album,
        durationMs = playing.durationMs,
        displayName = playing.title,
        mimeType = null,
        sizeBytes = 0L,
        coverPath = null,
        lyrics = null,
        wordLyrics = null,
        translationLyrics = null,
        romanLyrics = null,
        lyricsSource = null,
        lyricsFormat = null,
        lyricsConfidence = null,
        lyricsInstrumental = false,
        lyricsLookupAt = 0L,
        lyricsLookupStatus = null,
        favorite = false,
        addedAt = 0L,
    )

    private val metadataRepository = app.onlineMetadata
    private val _metadataMatch = MutableStateFlow(MetadataMatchUiState())
    val metadataMatch: StateFlow<MetadataMatchUiState> = _metadataMatch
    val metadataRevision: StateFlow<Int> = metadataRepository.revision
    private var metadataJob: Job? = null

    private var metadataTarget: Track? = null

    fun matchMetadata(track: Track?, title: String? = null, artist: String? = null) {
        track ?: return
        metadataTarget = track
        metadataJob?.cancel()
        val queryTitle = title ?: track.title
        val queryArtist = artist ?: track.artist.takeUnless { it == "未知艺术家" }.orEmpty()
        _metadataMatch.value = MetadataMatchUiState(
            visible = true,
            trackId = track.id,
            queryTitle = queryTitle,
            queryArtist = queryArtist,
            searching = true,
        )
        metadataJob = viewModelScope.launch {
            val results = runCatching { metadataRepository.search(queryTitle, queryArtist, track.album) }
            _metadataMatch.value = _metadataMatch.value.copy(
                searching = false,
                candidates = results.getOrDefault(emptyList()),
                message = when {
                    results.isFailure -> "网络不可用，请稍后重试"
                    results.getOrThrow().isEmpty() -> "三个平台都没有找到匹配结果，试试修改关键词"
                    else -> null
                },
            )
        }
    }

    fun applyMetadata(candidate: MetadataCandidate, cover: Boolean, text: Boolean, details: Boolean) {
        val state = _metadataMatch.value
        val libraryTrack = uiState.value.tracks.firstOrNull { it.id == state.trackId }
        val track = libraryTrack ?: metadataTarget?.takeIf { it.id == state.trackId } ?: return
        @Suppress("NAME_SHADOWING") val text = text && libraryTrack != null
        @Suppress("NAME_SHADOWING") val cover = cover && libraryTrack != null
        metadataJob?.cancel()
        _metadataMatch.value = state.copy(applying = true, message = null)
        metadataJob = viewModelScope.launch {
            val errors = mutableListOf<String>()
            if (text) {
                runCatching { library.updateMetadata(track.id, candidate.title, candidate.artist, candidate.album, edited = true) }
                    .onFailure { errors += "信息" }
            }
            if (cover) {
                try {
                    library.setCover(track.id, metadataRepository.downloadCover(candidate), edited = true)
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    errors += "封面"
                }
            }
            if (details) {
                try {
                    metadataRepository.applyDetails(
                        candidate,
                        localArtist = if (text) candidate.artist else track.artist,
                        localAlbum = if (text) candidate.album else track.album,
                    )
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    errors += "歌手/专辑资料"
                }
            }
            _metadataMatch.value = MetadataMatchUiState()
            message.value = if (errors.isEmpty()) "已从${candidate.source.label}更新" else "部分内容更新失败：${errors.joinToString("、")}"
        }
    }

    fun dismissMetadataMatch() {
        metadataJob?.cancel()
        _metadataMatch.value = MetadataMatchUiState()
    }

    suspend fun artistInfo(name: String): ArtistInfo? = withContext(Dispatchers.IO) { metadataRepository.artist(name) }

    suspend fun ensureArtistInfo(name: String): ArtistInfo? = withContext(Dispatchers.IO) { metadataRepository.ensureArtist(name) }

    suspend fun neteaseArtistIdFor(track: Track, name: String): Long? {
        val songId = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") } ?: return null
        val song = runCatching { netease.song(songId) }.getOrNull() ?: return null
        val index = song.artists.indexOfFirst { it.trim().equals(name.trim(), ignoreCase = true) }
        return if (index >= 0) song.artistIds.getOrNull(index) else song.artistIds.firstOrNull()
    }

    suspend fun albumInfo(title: String, artist: String): AlbumInfo? =
        withContext(Dispatchers.IO) { metadataRepository.album(title, artist) }

    fun saveArtistInfo(name: String, bio: String, image: Uri?) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val current = metadataRepository.artist(name)
                    val path = image?.let { metadataRepository.saveImage("artist", name, readImage(it)) } ?: current?.imagePath
                    metadataRepository.saveArtist(ArtistInfo(name, path, bio.trim(), MetadataSource.LOCAL, edited = true))
                }
                message.value = "已保存歌手资料"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = "保存失败：图片无效或无法读取"
            }
        }
    }

    fun saveAlbumInfo(title: String, artist: String, description: String, releaseDate: String, image: Uri?) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val current = metadataRepository.album(title, artist)
                    val path = image?.let { metadataRepository.saveImage("album", "$artist\u0000$title", readImage(it)) } ?: current?.coverPath
                    metadataRepository.saveAlbum(
                        AlbumInfo(
                            title = title,
                            artist = artist,
                            coverPath = path,
                            description = description.trim(),
                            releaseDate = releaseDate.trim(),
                            genre = current?.genre.orEmpty(),
                            source = MetadataSource.LOCAL,
                            edited = true,
                        ),
                    )
                }
                message.value = "已保存专辑资料"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = "保存失败：图片无效或无法读取"
            }
        }
    }

    private fun readImage(uri: Uri): ByteArray {
        val resolver = getApplication<Application>().contentResolver
        val source = android.graphics.ImageDecoder.createSource(resolver, uri)
        val bitmap = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
            val scale = (1400f / longest).coerceAtMost(1f)
            decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    fun retryPlayback() = playback.retryCurrent()

    fun importCustomFont(uri: Uri) {
        if (fontImportJob?.isActive == true) return
        fontImportJob = viewModelScope.launch {
            try {
                val font = withContext(Dispatchers.IO) { copyFont(uri) }
                val previous = settingsRepository.settings.value.lyricFontPath
                settingsRepository.setLyricFontPath(font.absolutePath)
                if (previous != null && previous != font.absolutePath) {
                    withContext(Dispatchers.IO) { privateFont(previous)?.delete() }
                }
                message.value = "已导入字体"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = when {
                    error.message?.contains("256 MB", ignoreCase = true) == true -> "字体文件超过 256 MB"
                    error.message?.contains("Android 版本", ignoreCase = true) == true -> "当前系统不支持该字体格式"
                    else -> "字体导入失败：字体文件无效或无法读取"
                }
            }
        }
    }

    fun clearCustomFont() {
        val previous = settingsRepository.settings.value.lyricFontPath ?: return
        settingsRepository.setLyricFontPath(null)
        viewModelScope.launch(Dispatchers.IO) { privateFont(previous)?.delete() }
        message.value = "已恢复默认字体"
    }

    private fun privateFont(path: String): File? {
        val directory = File(getApplication<Application>().filesDir, "fonts").canonicalFile
        return File(path).canonicalFile.takeIf { it.parentFile == directory }
    }

    private fun copyFont(uri: Uri): File {
        val context = getApplication<Application>()
        val directory = File(context.filesDir, "fonts").apply { mkdirs() }
        val temporary = File.createTempFile("import-", ".tmp", directory)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("无法打开字体文件")
            input.use { source -> temporary.outputStream().use { target ->
                val buffer = ByteArray(8 * 1024)
                var count = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    count += read
                    require(count <= MAX_FONT_BYTES) { "字体文件超过 256 MB" }
                    target.write(buffer, 0, read)
                }
                require(count >= 4) { "字体文件为空" }
            } }
            val header = ByteArray(4)
            DataInputStream(FileInputStream(temporary)).use { it.readFully(header) }
            val type = when {
                header.contentEquals(byteArrayOf(0, 1, 0, 0)) -> "ttf"
                header.decodeToString() == "OTTO" -> "otf"
                header.decodeToString() == "wOFF" -> "woff"
                header.decodeToString() == "wOF2" -> "woff2"
                header.decodeToString() == "ttcf" -> "ttc"
                else -> error("字体文件无效")
            }
            if (type == "ttc" && android.os.Build.VERSION.SDK_INT < 26) {
                error("当前 Android 版本无法读取 TTC 字体")
            }
            if (type in setOf("ttf", "otf", "ttc")) {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    android.graphics.Typeface.Builder(temporary)
                        .setTtcIndex(0)
                        .build()
                } else {
                    android.graphics.Typeface.createFromFile(temporary)
                }
            }
            val destination = File(directory, "custom-${UUID.randomUUID()}.$type")
            check(temporary.renameTo(destination)) { "无法保存字体文件" }
            return destination
        } finally {
            temporary.delete()
        }
    }

    fun showLyrics(show: Boolean) {
        lyricsVisible.value = show
        if (show && destination.value != AppDestination.NOW_PLAYING) navigateTo(AppDestination.NOW_PLAYING)
    }


    private fun openPlayerIfCurrent(track: Track): Boolean {
        if (listenTogether.state.value.room != null) return false
        val current = playback.state.value
        if (!com.olbyine.music.data.LxTrackRouting.sameRoute(track.id, track.uri, current.currentMediaId, current.currentUri)) return false
        // 刚才没放出来的歌再点一次就是要重试，只打开播放页等于没反应
        if (current.error != null && !current.isPlaying) return false
        if (settingsRepository.settings.value.openPlayerOnPlay) navigateTo(AppDestination.NOW_PLAYING)
        return true
    }

    private fun openPlayerForPlayback() {
        if (settingsRepository.settings.value.openPlayerOnPlay) navigateTo(AppDestination.NOW_PLAYING)
    }

    fun setOpenPlayerOnPlay(value: Boolean) = settingsRepository.setOpenPlayerOnPlay(value)
    fun setAutoPlayOnLaunch(value: Boolean) = settingsRepository.setAutoPlayOnLaunch(value)

    fun playTrack(track: Track) {
        if (listenTogether.state.value.room != null) {
            val visible = uiState.value.visibleTracks.ifEmpty { uiState.value.tracks }.toList()
            val queue = visible.takeIf { items -> items.any { it.id == track.id && it.uri == track.uri } } ?: listOf(track)
            val index = queue.indexOfFirst { it.id == track.id && it.uri == track.uri }
            val origin = _playOrigin.value
            if (listenTogether.requestPlayback(track) { playTracksUnchecked(queue, index, origin) }) return
        }
        if (openPlayerIfCurrent(track)) return
        playTrackUnchecked(track)
    }

    private fun playTrackUnchecked(track: Track) {
        val queue = uiState.value.visibleTracks.ifEmpty { uiState.value.tracks }
        val index = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        playback.playQueue(queue, index)
        openPlayerForPlayback()
    }

    fun playTracks(tracks: List<Track>, index: Int, origin: PlayOrigin? = null) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        val snapshot = tracks.toList()
        if (listenTogether.requestPlayback(snapshot[index]) { playTracksUnchecked(snapshot, index, origin) }) return
        if (openPlayerIfCurrent(tracks[index])) return
        playTracksUnchecked(tracks, index, origin)
    }

    private fun playTracksUnchecked(tracks: List<Track>, index: Int, origin: PlayOrigin?) {
        val currentKind = _playOrigin.value?.kind
        if (origin != null || currentKind == "folder" || currentKind == "playlist" || currentKind == "album") {
            setPlayOrigin(origin)
        }
        playback.playQueue(tracks, index)
        openPlayerForPlayback()
    }

    fun togglePlayPause() = playback.togglePlayPause()
    fun skipNext() = playback.skipNext()
    fun skipPrevious() = playback.skipPrevious()
    fun playQueueIndex(index: Int) = playback.playQueueIndex(index)
    fun removeQueueIndex(index: Int) = playback.removeQueueIndex(index)
    fun moveQueueItem(from: Int, to: Int) = playback.moveQueueItem(from, to)

    /** 队列面板拖动排序：位置按「播放顺序」计（随机模式下只改随机顺序）。 */
    fun moveQueueInPlayOrder(from: Int, to: Int) = playback.moveInPlayOrder(from, to)

    fun playNext(tracks: List<Track>) {
        if (listenTogether.state.value.room != null && tracks.firstOrNull()?.let { selected -> listenTogether.requestPlayback(selected) { playNext(tracks) } } == true) return
        onlineTracks.value = onlineTracks.value + tracks.filter(Track::isOnline).associateBy(Track::id)
        playback.insertNext(tracks)
        showMessage(if (tracks.size == 1) "将在下一首播放" else "${tracks.size} 首将在接下来播放")
    }

    fun enqueue(tracks: List<Track>) {
        if (listenTogether.state.value.room != null && tracks.firstOrNull()?.let { selected -> listenTogether.requestPlayback(selected) { enqueue(tracks) } } == true) return
        onlineTracks.value = onlineTracks.value + tracks.filter(Track::isOnline).associateBy(Track::id)
        playback.enqueue(tracks)
        showMessage(if (tracks.size == 1) "已加入播放列表" else "已加入 ${tracks.size} 首")
    }
    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)
    fun cycleRepeatMode() = playback.cycleRepeatMode()
    fun toggleShuffle() = playback.toggleShuffle()
    fun setPlaybackSpeed(speed: Float) = playback.setPlaybackSpeed(speed)

    private fun importOptions(): com.olbyine.music.data.ImportOptions {
        val settings = settingsRepository.settings.value
        return com.olbyine.music.data.ImportOptions(
            minDurationMs = settings.importMinDurationSec * 1_000L,
            skipDuplicates = settings.importSkipDuplicates,
        )
    }

    fun importAudio(uris: List<Uri>) {
        if (uris.isEmpty() || importing.value) return
        viewModelScope.launch {
            importing.value = true
            library.loaded.first { it }
            val existingTrackIds = library.tracks.value.mapTo(mutableSetOf()) { it.id }
            val app = getApplication<Application>()
            val names = uris.associateWith { displayNameOf(it) }
            val ncm = uris.filter { names[it].orEmpty().endsWith(".ncm", ignoreCase = true) }
            val plain = uris.filterNot { names[it].orEmpty().endsWith(".ncm", ignoreCase = true) }
            val converted = mutableListOf<Uri>()
            var failed = 0
            ncm.forEachIndexed { index, uri ->
                message.value = "正在转换 NCM ${index + 1}/${ncm.size}"
                val produced = withContext(Dispatchers.IO) { convertNcm(app, uri) }
                if (produced == null) failed += 1 else converted += produced
            }
            val report = library.importAudio(plain + converted, importOptions())
            importing.value = false
            message.value = when {
                ncm.isEmpty() -> report.message + report.errors.firstOrNull()?.let { "：$it" }.orEmpty()
                failed > 0 -> "已转换 ${converted.size} 首 NCM（$failed 首失败）· ${report.message}"
                else -> "已转换 ${converted.size} 首 NCM 到 Download/Olbyine · ${report.message}"
            }
            viewModelScope.launch { enqueueAutomaticLyrics(existingTrackIds) }
            completeMetadata(report.importedIds)
        }
    }

    private fun displayNameOf(uri: Uri): String = runCatching {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull().orEmpty()

    fun importFolder(uri: Uri?) {
        if (uri == null || importing.value) return
        viewModelScope.launch {
            importing.value = true
            library.loaded.first { it }
            val existingTrackIds = library.tracks.value.mapTo(mutableSetOf()) { it.id }
            val report = library.importFolder(uri, importOptions())
            importing.value = false
            message.value = report.message + report.errors.firstOrNull()?.let { "：$it" }.orEmpty()
            viewModelScope.launch { enqueueAutomaticLyrics(existingTrackIds) }
            completeMetadata(report.importedIds)
        }
    }

    private val _scanFolders = MutableStateFlow<List<com.olbyine.music.data.MusicLibraryRepository.ScanFolder>>(emptyList())

    val scanFolders: StateFlow<List<com.olbyine.music.data.MusicLibraryRepository.ScanFolder>> = _scanFolders

    fun refreshScanFolders() {
        viewModelScope.launch(Dispatchers.IO) { _scanFolders.value = library.grantedFolders() }
    }

    fun addScanFolder(uri: Uri?) {
        uri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            library.grantFolder(uri)
            _scanFolders.value = library.grantedFolders()
        }
    }

    fun removeScanFolder(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            library.removeFolder(uri)
            _scanFolders.value = library.grantedFolders()
        }
    }

    suspend fun subfolders(treeUri: Uri, documentId: String?) = library.subfolders(treeUri, documentId)

    fun importFolders(targets: List<com.olbyine.music.data.MusicLibraryRepository.ScanTarget>) {
        if (targets.isEmpty() || importing.value) return
        viewModelScope.launch {
            importing.value = true
            library.loaded.first { it }
            val existingTrackIds = library.tracks.value.mapTo(mutableSetOf()) { it.id }
            val report = library.importFolders(targets, importOptions())
            importing.value = false
            message.value = report.message.ifBlank { "没有导入新歌曲" } + report.errors.firstOrNull()?.let { "：$it" }.orEmpty()
            viewModelScope.launch { enqueueAutomaticLyrics(existingTrackIds) }
            completeMetadata(report.importedIds)
        }
    }

    /** 启动软件时自动扫描：没有新歌就不出声，也不占用导入进度条 */
    private fun importNewSongs() {
        viewModelScope.launch {
            library.loaded.first { it }
            // 让界面先出来，再去翻文件夹
            delay(AUTO_SCAN_DELAY_MS)
            var started = false
            try {
                val existingTrackIds = library.tracks.value.mapTo(mutableSetOf()) { it.id }
                val report = library.importNewSongs(importOptions()) {
                    while (!importing.compareAndSet(expect = false, update = true)) importing.first { !it }
                    started = true
                }
                if (report.imported == 0) return@launch
                message.value = "自动扫描到 ${report.imported} 首新歌，已加入音乐库"
                viewModelScope.launch { enqueueAutomaticLyrics(existingTrackIds) }
                completeMetadata(report.importedIds)
            } finally {
                if (started) importing.value = false
            }
        }
    }

    val webDav: com.olbyine.music.data.WebDavRepository get() = app.webDav

    fun importWebDav(server: com.olbyine.music.data.WebDavServer, folderUrl: String) {
        if (importing.value) return
        viewModelScope.launch {
            importing.value = true
            library.loaded.first { it }
            val existingTrackIds = library.tracks.value.mapTo(mutableSetOf()) { it.id }
            val report = library.importWebDav({ onFound -> app.webDav.collectAudio(server, folderUrl, onFound = onFound) }, importOptions())
            importing.value = false
            message.value = report.message.ifBlank { "没有导入新歌曲" } + report.errors.firstOrNull()?.let { "：$it" }.orEmpty()
            viewModelScope.launch { enqueueAutomaticLyrics(existingTrackIds) }
            completeMetadata(report.importedIds)
        }
    }

    fun playWebDav(server: com.olbyine.music.data.WebDavServer, entries: List<com.olbyine.music.data.WebDavEntry>, index: Int) {
        val known = library.tracks.value.associateBy(Track::uri)
        val tracks = entries.map { entry ->
            known[entry.url] ?: run {
                val base = entry.name.substringBeforeLast('.')
                val parts = base.split(Regex("\\s+[-–—]\\s+"), limit = 2)
                Track(
                    id = "dav:" + entry.url.hashCode().toUInt().toString(16) + entry.size.toString(16),
                    uri = entry.url,
                    title = if (parts.size == 2) parts[1].trim() else base,
                    artist = if (parts.size == 2) parts[0].trim() else server.name,
                    album = "WebDAV",
                    durationMs = 0L,
                    displayName = entry.name,
                    mimeType = entry.contentType,
                    sizeBytes = entry.size,
                    coverPath = null,
                    lyrics = null,
                    wordLyrics = null,
                    translationLyrics = null,
                    romanLyrics = null,
                    lyricsSource = null,
                    lyricsFormat = null,
                    lyricsConfidence = null,
                    lyricsInstrumental = false,
                    lyricsLookupAt = 0L,
                    lyricsLookupStatus = null,
                    favorite = false,
                    addedAt = 0L,
                )
            }
        }
        onlineTracks.value = onlineTracks.value + tracks.filter { it.id.startsWith("dav:") }.associateBy(Track::id)
        playTracks(tracks, index)
    }

    private fun cacheDirectories(): List<File> {
        val app = getApplication<Application>()
        return com.olbyine.music.data.CacheLimit.folders(app.cacheDir) + File(app.filesDir, "nim")
    }

    private fun readableSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB")
        var value = bytes / 1024.0
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return "%.1f %s".format(value, units[index])
    }

    suspend fun storedCoverBytes(): Long = withContext(Dispatchers.IO) {
        (getApplication<Application>() as OlbyineApplication).musicLibrary.storedCoverBytes()
    }

    fun clearCopiedCovers(onFreed: (Long) -> Unit) {
        viewModelScope.launch {
            val freed = (getApplication<Application>() as OlbyineApplication).musicLibrary.dropStoredCovers()
            onFreed(freed)
        }
    }

    suspend fun cacheShares(): List<com.olbyine.music.data.CacheLimit.Share> = withContext(Dispatchers.IO) {
        com.olbyine.music.data.CacheLimit.shares(getApplication<Application>().cacheDir, metadataRepository.cacheBytes())
    }

    suspend fun cacheUsageBytes(): Long = withContext(Dispatchers.IO) {
        val motion = runCatching { (getApplication<Application>() as OlbyineApplication).motionCache.cacheSpace }.getOrDefault(0L)
        motion + metadataRepository.cacheBytes() + cacheDirectories().sumOf { dir -> dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
    }

    fun clearCaches(): kotlinx.coroutines.Job {
        return viewModelScope.launch(Dispatchers.IO) {
            val motionFreed = runCatching {
                val cache = (getApplication<Application>() as OlbyineApplication).motionCache
                val before = cache.cacheSpace
                cache.keys.toList().forEach { key -> runCatching { cache.removeResource(key) } }
                (before - cache.cacheSpace).coerceAtLeast(0L)
            }.getOrDefault(0L)
            var freed = motionFreed + runCatching { metadataRepository.clearCache() }.getOrDefault(0L)
            cacheDirectories().forEach { dir ->
                // 只删文件、留着文件夹：清理后新的缓存还要往里写
                dir.walkTopDown().filter { it.isFile }.toList().forEach { file ->
                    val size = file.length()
                    if (file.delete()) freed += size
                }
            }
            val text = if (freed > 0L) "已清理 ${readableSize(freed)} 缓存" else "没有需要清理的缓存"
            withContext(Dispatchers.Main) { message.value = text }
        }
    }

    fun rescanLibraryTags() {
        if (importing.value) return
        viewModelScope.launch {
            importing.value = true
            val count = runCatching { library.rescanTags(onlyMissing = false) }.getOrDefault(0)
            runCatching { library.repairMisreadTags() }
            importing.value = false
            message.value = "已重新扫描 $count 首歌曲的曲目信息"
        }
    }

    private var completionJob: Job? = null
    private val completionQueue = java.util.concurrent.ConcurrentLinkedDeque<String>()

    private fun completeMetadata(ids: List<String>, force: Boolean = false) {
        if (ids.isEmpty() || (!force && !settingsRepository.settings.value.autoCompleteMetadata)) return
        completionQueue.addAll(ids)
        if (completionJob?.isActive == true) return
        completionJob = viewModelScope.launch(Dispatchers.IO) {
            val seenArtists = HashSet<String>()
            while (true) {
                val id = completionQueue.pollFirst() ?: break
                val track = library.tracks.value.firstOrNull { it.id == id } ?: continue
                runCatching { completeOne(track, seenArtists) }
                delay(600)
            }
        }
    }

    private suspend fun completeOne(track: Track, seenArtists: MutableSet<String>) {
        val unknownArtist = track.artist.isBlank() || track.artist == "未知艺术家"
        val unknownAlbum = track.album.isBlank() || track.album == "未知专辑"
        val artistKey = track.artist.split(" / ", "/", "、", ";", "&").first().trim()
        val needsArtistInfo = !unknownArtist && artistKey !in seenArtists && metadataRepository.artist(artistKey) == null
        // 音频里自带封面的不再联网匹配封面
        val needCover = track.coverPath == null && !library.hasOwnCover(track)
        if (!needCover && !unknownArtist && !unknownAlbum && !needsArtistInfo) return
        val candidates = metadataRepository.search(track.title, track.artist.takeUnless { unknownArtist }.orEmpty(), track.album.takeUnless { unknownAlbum }.orEmpty())
        fun agrees(candidate: MetadataCandidate) = candidateAgrees(track, candidate)
        val best = listOf(MetadataSource.NETEASE, MetadataSource.APPLE, MetadataSource.QQ)
            .firstNotNullOfOrNull { source -> candidates.firstOrNull { it.source == source && agrees(it) } } ?: return
        if (needCover && best.coverUrl != null) {
            runCatching { library.setCover(track.id, metadataRepository.downloadCover(best)) }
        }
        if (unknownArtist || unknownAlbum) {
            library.updateMetadata(
                track.id,
                track.title,
                if (unknownArtist) best.artist.ifBlank { track.artist } else track.artist,
                if (unknownAlbum) best.album.ifBlank { track.album } else track.album,
            )
        }
        if (needsArtistInfo || unknownArtist) {
            seenArtists += artistKey
            runCatching {
                metadataRepository.applyDetails(
                    best,
                    localArtist = if (unknownArtist) best.artist else track.artist,
                    localAlbum = if (unknownAlbum) best.album else track.album,
                )
            }
        }
    }

    private fun candidateAgrees(track: Track, candidate: MetadataCandidate): Boolean {
        val n = OnlineMetadataRepository::normalize
        val unknownArtist = track.artist.isBlank() || track.artist == "未知艺术家"
        if (n(candidate.title) != n(track.title) &&
            n(candidate.title.replace(Regex("[(（\\[【].*?[)）\\]】]"), "")) != n(track.title.replace(Regex("[(（\\[【].*?[)）\\]】]"), ""))
        ) return false
        if (!unknownArtist) {
            val local = n(track.artist)
            val remote = n(candidate.artist)
            if (local.isNotBlank() && remote.isNotBlank() && !local.contains(remote) && !remote.contains(local) &&
                candidate.artist.split(" / ", "/", "、", ",").none { local.contains(n(it)) && n(it).length >= 2 }
            ) return false
        }
        val duration = candidate.durationMs
        return duration == null || track.durationMs <= 0 || abs(duration - track.durationMs) <= 8_000
    }

    private val autoDetailsTried = HashSet<String>()

    fun autoDetails(track: Track) {
        if (!autoDetailsTried.add(track.id)) return
        viewModelScope.launch(Dispatchers.IO) {
            val songId = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") }
            if (songId != null) {
                runCatching {
                    val song = netease.song(songId) ?: return@runCatching
                    val candidate = MetadataCandidate(
                        source = MetadataSource.NETEASE,
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        coverUrl = song.coverUrl,
                        artistId = song.artistIds.firstOrNull()?.toString(),
                        albumId = song.albumId.takeIf { it > 0 }?.toString(),
                        durationMs = song.durationMs,
                    )
                    metadataRepository.applyDetails(candidate, localArtist = track.artist, localAlbum = track.album)
                }
                return@launch
            }
            runCatching {
                val unknownArtist = track.artist.isBlank() || track.artist == "未知艺术家"
                val unknownAlbum = track.album.isBlank() || track.album == "未知专辑"
                val artistKey = track.artist.split(" / ", "/", "、", ";", "&").first().trim()
                val needArtist = !unknownArtist && metadataRepository.artist(artistKey) == null
                val needAlbum = !unknownAlbum && metadataRepository.album(track.album, track.artist).let { it == null || (it.coverPath == null && it.description.isBlank()) }
                val needCover = !track.isOnline && track.uri.isNotBlank() && track.coverPath == null && !library.hasOwnCover(track)
                if (!needArtist && !needAlbum && !needCover) return@runCatching
                val candidates = metadataRepository.search(track.title, track.artist.takeUnless { unknownArtist }.orEmpty(), track.album.takeUnless { unknownAlbum }.orEmpty())
                val best = listOf(MetadataSource.NETEASE, MetadataSource.APPLE, MetadataSource.QQ)
                    .firstNotNullOfOrNull { source -> candidates.firstOrNull { it.source == source && candidateAgrees(track, it) } } ?: return@runCatching
                if (needCover && best.coverUrl != null) runCatching { library.setCover(track.id, metadataRepository.downloadCover(best)) }
                if (needArtist || needAlbum) metadataRepository.applyDetails(best, localArtist = track.artist, localAlbum = track.album)
            }
        }
    }
    fun completeLibraryMetadata() {
        val ids = library.tracks.value.filter {
            it.coverPath == null || it.artist == "未知艺术家" || it.album == "未知专辑"
        }.map { it.id }
        if (ids.isEmpty()) {
            message.value = "所有歌曲都有封面和信息"
            return
        }
        message.value = "正在为 ${ids.size} 首歌曲补全封面与信息…"
        completeMetadata(ids, force = true)
    }

    private val _albumRequest = MutableStateFlow<String?>(null)
    val albumRequest: StateFlow<String?> = _albumRequest

    fun openAlbumOf(track: Track) {
        // 专辑会按专辑名合并，key 不一定等于这首歌自己的「专辑名 + 专辑艺术家」，直接找它所在的那张
        _albumRequest.value = buildAlbums(library.tracks.value).firstOrNull { album -> album.tracks.any { it.id == track.id } }?.key
            ?: (OnlineMetadataRepository.normalize(track.album) + "\u0000" + OnlineMetadataRepository.normalize(track.albumOwner))
        collapseNowPlaying()
        navigateTo(AppDestination.LIBRARY)
    }

    fun consumeAlbumRequest() {
        _albumRequest.value = null
    }

    private val _composerRequest = MutableStateFlow<String?>(null)
    val composerRequest: StateFlow<String?> = _composerRequest

    fun openComposerOf(track: Track) {
        openComposerNamed(com.olbyine.music.data.ComposerTags.split(track.composer).firstOrNull().orEmpty())
    }

    fun openComposerNamed(name: String) {
        val composer = name.trim()
        if (composer.isEmpty()) {
            message.value = "这首歌没有作曲人信息"
            return
        }
        _composerRequest.value = composer
        collapseNowPlaying()
        navigateTo(AppDestination.LIBRARY)
    }

    fun consumeComposerRequest() {
        _composerRequest.value = null
    }

    fun deleteTracks(ids: Collection<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { playback.removeTrack(it) }
            library.deleteMany(ids)
            message.value = "已从音乐库移除 ${ids.size} 首歌曲"
        }
    }

    fun addTracksToPlaylist(playlistId: String, ids: List<String>) = libraryAction {
        ids.forEach { library.addToPlaylist(playlistId, it) }
        message.value = "已加入歌单（${ids.size} 首）"
    }

    fun importLyrics(uris: List<Uri>, trackId: String? = null) {
        if (uris.isEmpty() || importing.value) return
        viewModelScope.launch {
            importing.value = true
            val report = library.importLyrics(uris, trackId)
            importing.value = false
            message.value = report.message + report.errors.firstOrNull()?.let { "：$it" }.orEmpty()
        }
    }

    fun searchOnlineLyrics(track: Track?) = searchOnlineLyrics(track, LyricsSearchSource.ALL)

    fun searchOnlineLyrics(track: Track?, source: LyricsSearchSource) {
        if (track == null) return
        val query = LyricsMatcher.prepare(track)
        startManualLyricsSearch(track, source, query.title, query.artist)
    }

    fun updateOnlineLyricsQuery(title: String, artist: String) {
        val current = onlineLyrics.value
        if (!current.visible) return
        cancelManualLyricsSearch()
        onlineLyrics.value = current.copy(
            queryTitle = title,
            queryArtist = artist,
            searching = false,
            downloading = false,
            candidates = emptyList(),
            message = null,
        )
    }

    private var lyricsSearchTrack: Track? = null

    private fun lyricsTrack(id: String?): Track? =
        library.tracks.value.firstOrNull { it.id == id } ?: lyricsSearchTrack?.takeIf { it.id == id }

    private fun startManualLyricsSearch(track: Track, source: LyricsSearchSource, title: String, artist: String) {
        cancelManualLyricsSearch()
        lyricsSearchTrack = track
        val request = manualLyricsRequest
        onlineLyrics.value = OnlineLyricsUiState(
            trackId = track.id,
            visible = true,
            selectedSource = source,
            queryTitle = title,
            queryArtist = artist,
            searching = title.trim().isNotBlank(),
            message = if (title.trim().isBlank()) "请输入歌曲名后搜索" else null,
        )
        if (title.trim().isBlank()) return
        manualLyricsJob = viewModelScope.launch {
            try {
                val result = onlineLyricsRepository.match(
                    track = track,
                    includeCandidates = true,
                    forceSearch = true,
                    source = source,
                    searchTitle = title,
                    searchArtist = artist,
                )
                if (!isCurrentManualLyricsRequest(request, track.id, source)) return@launch
                if (source == LyricsSearchSource.ALL && library.tracks.value.any { it.id == track.id }) {
                    library.markLyricsLookup(track.id, result.status.storageValue)
                    if (!isCurrentManualLyricsRequest(request, track.id, source)) return@launch
                }
                val choices = (listOfNotNull(result.selected) + result.candidates)
                    .distinctBy(LyricsCandidate::id)
                val statusMessage = when {
                    choices.isNotEmpty() -> null
                    result.status == LyricsMatchStatus.UPSTREAM_ERROR && source == LyricsSearchSource.AMLL ->
                        "AMLL 歌词库暂时不可用，请稍后重试"
                    result.status == LyricsMatchStatus.UPSTREAM_ERROR && source == LyricsSearchSource.UNILYRIC ->
                        "UniLyric 歌词源暂时不可用，请检查网络后重试"
                    result.status == LyricsMatchStatus.UPSTREAM_ERROR ->
                        "歌词服务暂时不可用，请检查网络后重试"
                    source == LyricsSearchSource.AMLL -> "AMLL 歌词库没有找到结果，可修改歌曲名重试"
                    source == LyricsSearchSource.UNILYRIC -> "UniLyric 支持的歌词源没有找到结果，可修改歌曲名重试"
                    source == LyricsSearchSource.APPLE_MUSIC && !app.appleMusic.settings.value.hasUserToken ->
                        "需要先在 设置 → Apple Music 里填写 media-user-token（需要有效订阅）"
                    source == LyricsSearchSource.APPLE_MUSIC -> "Apple Music 没有这首歌的歌词"
                    source == LyricsSearchSource.QQ_MUSIC -> "QQ 音乐没有找到这首歌的歌词，可修改歌曲名重试"
                    source == LyricsSearchSource.NETEASE -> "网易云没有找到这首歌的歌词，可修改歌曲名重试"
                    source == LyricsSearchSource.KUGOU -> "酷狗没有找到这首歌的歌词，可修改歌曲名重试"
                    else -> "没有找到匹配度足够的歌词"
                }
                onlineLyrics.value = onlineLyrics.value.copy(
                    searching = false,
                    candidates = choices,
                    message = statusMessage,
                )
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (!isCurrentManualLyricsRequest(request, track.id, source)) return@launch
                onlineLyrics.value = onlineLyrics.value.copy(
                    searching = false,
                    candidates = emptyList(),
                    message = when (source) {
                        LyricsSearchSource.AMLL -> "AMLL 歌词库搜索失败：${error.message ?: "网络错误"}"
                        LyricsSearchSource.UNILYRIC -> "UniLyric 搜索失败：${error.message ?: "网络错误"}"
                        LyricsSearchSource.ALL -> "在线歌词搜索失败：${error.message ?: "网络错误"}"
                        LyricsSearchSource.APPLE_MUSIC -> "Apple Music 歌词获取失败：${error.message ?: "网络错误"}"
                        LyricsSearchSource.QQ_MUSIC -> "QQ 音乐搜索失败：${error.message ?: "网络错误"}"
                        LyricsSearchSource.NETEASE -> "网易云搜索失败：${error.message ?: "网络错误"}"
                        LyricsSearchSource.KUGOU -> "酷狗搜索失败：${error.message ?: "网络错误"}"
                    },
                )
            }
        }
    }

    fun selectOnlineLyricsSource(source: LyricsSearchSource) {
        val current = onlineLyrics.value
        if (!current.visible || current.selectedSource == source) return
        val track = lyricsTrack(current.trackId)
        if (track != null) startManualLyricsSearch(track, source, current.queryTitle, current.queryArtist)
        else {
            cancelManualLyricsSearch()
            onlineLyrics.value = current.copy(
                selectedSource = source,
                searching = false,
                candidates = emptyList(),
                message = "歌曲已从音乐库移除",
            )
        }
    }

    fun retryOnlineLyrics() {
        val current = onlineLyrics.value
        val track = lyricsTrack(current.trackId)
        if (track != null) startManualLyricsSearch(track, current.selectedSource, current.queryTitle, current.queryArtist)
        else if (current.visible) onlineLyrics.value = current.copy(
            searching = false,
            candidates = emptyList(),
            message = "歌曲已从音乐库移除",
        )
    }

    fun applyOnlineLyrics(candidate: LyricsCandidate) {
        val current = onlineLyrics.value
        val trackId = current.trackId ?: return
        if (!current.visible || current.searching || current.downloading ||
            current.candidates.none { it.id == candidate.id }
        ) return
        cancelManualLyricsSearch()
        val request = manualLyricsRequest
        onlineLyrics.value = current.copy(downloading = true, message = "正在下载歌词…")
        manualDownloadJob = viewModelScope.launch {
            try {
                val resolved = if (candidate.source == "amll-ttml" && candidate.wordLyrics.isBlank()) {
                    onlineLyricsRepository.downloadAmllCandidate(candidate)
                } else candidate
                if (!isCurrentManualLyricsRequest(request, trackId, current.selectedSource)) return@launch
                if (library.tracks.value.any { it.id == trackId }) {
                    library.storeLyrics(trackId, resolved.toStoredLyrics())
                } else if (_externalLyrics.value.nowPlaying?.key == trackId) {
                    val document = withContext(Dispatchers.Default) {
                        LyricsParser.parseBundle(resolved.lyrics, resolved.wordLyrics, resolved.translationLyrics, resolved.romanLyrics)
                            .copy(rawTtml = listOf(resolved.wordLyrics, resolved.lyrics).firstOrNull { TTML_ROOT.containsMatchIn(it) }, trackId = trackId)
                    }
                    _externalLyrics.value = _externalLyrics.value.copy(document = document, searching = false, message = null)
                } else {
                    app.lyricsHub.setOverride(trackId, resolved.toStoredLyrics())
                }
                if (!isCurrentManualLyricsRequest(request, trackId, current.selectedSource)) return@launch
                onlineLyrics.value = OnlineLyricsUiState()
                message.value = "已使用${candidate.source.displaySource()}歌词"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (!isCurrentManualLyricsRequest(request, trackId, current.selectedSource)) return@launch
                onlineLyrics.value = onlineLyrics.value.copy(
                    downloading = false,
                    message = "歌词下载或保存失败：${error.message ?: "网络错误"}，可重试或选择其他结果",
                )
            }
        }
    }

    fun dismissOnlineLyricsCandidates() {
        cancelManualLyricsSearch()
        onlineLyrics.value = OnlineLyricsUiState()
    }

    private fun cancelManualLyricsSearch() {
        manualLyricsRequest++
        manualLyricsJob?.cancel()
        manualLyricsJob = null
        manualDownloadJob?.cancel()
        manualDownloadJob = null
    }

    private fun isCurrentManualLyricsRequest(request: Long, trackId: String, source: LyricsSearchSource): Boolean {
        val current = onlineLyrics.value
        return request == manualLyricsRequest && current.visible && current.trackId == trackId &&
            current.selectedSource == source
    }

    val navidrome: com.olbyine.music.data.NavidromeClient get() = app.navidrome

    fun playNavidrome(
        songs: List<com.olbyine.music.data.NdSong>,
        index: Int,
        shuffle: Boolean,
        origin: PlayOrigin? = null,
    ) {
        if (songs.isEmpty()) return
        setPlayOrigin(origin)
        val tracks = runCatching { songs.map(app.navidrome::toTrack) }.getOrElse {
            showMessage(it.message ?: "无法播放")
            return
        }
        onlineTracks.value = onlineTracks.value + tracks.associateBy(Track::id)
        if (!shuffle && tracks.getOrNull(index)?.let { openPlayerIfCurrent(it) } == true) return
        if (shuffle) playback.setPlayMode(true, playback.state.value.repeatMode)
        playback.playQueue(tracks, if (shuffle) tracks.indices.random() else index)
    }

    fun toggleFavorite(track: Track) {
        val lxSong = com.olbyine.music.data.LxSongRef.songOf(track)
        if (lxSong != null) {
            val known = _kuwo.value.results.firstOrNull { it.mediaId == track.id }
                ?: _kuwo.value.collection?.songs?.firstOrNull { it.mediaId == track.id }
                ?: _kuwo.value.mine.asSequence().flatMap { it.songs.asSequence() }.firstOrNull { it.mediaId == track.id }
            toggleLxFavorite(known ?: lxSong.copy(coverUrl = track.artworkUrl ?: track.coverPath))
            return
        }
        if (track.id.startsWith("nd:")) {
            val flipped = track.copy(favorite = !track.favorite)
            onlineTracks.value = onlineTracks.value + (track.id to flipped)
            viewModelScope.launch {
                runCatching { app.navidrome.setStarred(track.id.removePrefix("nd:"), flipped.favorite) }.onFailure {
                    onlineTracks.value = onlineTracks.value + (track.id to track)
                    showMessage(it.message ?: "收藏失败")
                }
            }
            return
        }
        if (track.id.startsWith("sc:")) {
            track.id.removePrefix("sc:").toLongOrNull()?.let { id -> toggleSoundCloudLike(id) }
            return
        }
        if (track.isOnline) {
            track.id.removePrefix("ncm:").toLongOrNull()?.let { id -> toggleNeteaseLike(id) }
            return
        }
        viewModelScope.launch { library.setFavorite(track.id, !track.favorite) }
    }

    private val netease get() = app.netease
    private var neteaseJob: Job? = null
    private var loginJob: Job? = null

    init {
        viewModelScope.launch {
            netease.account.collect { account -> _netease.value = _netease.value.copy(account = account) }
        }
        viewModelScope.launch {
            netease.liked.collect { liked -> _netease.value = _netease.value.copy(liked = liked) }
        }
        if (netease.signedIn) viewModelScope.launch {
            runCatching { netease.refreshAccount() }
            loadNeteasePlaylists()
        }
    }

    fun loadNeteasePlaylists() {
        if (!netease.signedIn) return
        neteaseJob?.cancel()
        _netease.value = _netease.value.copy(loading = true, message = null)
        neteaseJob = viewModelScope.launch {
            try {
                val lists = netease.playlists()
                val liked = runCatching { netease.likedIds() }.getOrDefault(_netease.value.liked)
                _netease.value = _netease.value.copy(loading = false, playlists = lists, liked = liked)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _netease.value = _netease.value.copy(loading = false, message = error.message ?: "读取歌单失败，请检查网络")
            }
        }
    }

    val soundCloud: com.olbyine.music.data.SoundCloudClient get() = app.soundCloud

    fun playSoundCloud(
        tracks: List<com.olbyine.music.data.ScTrack>,
        index: Int,
        shuffle: Boolean = false,
        origin: PlayOrigin? = null,
    ) {
        setPlayOrigin(origin)
        val chosen = tracks.getOrNull(index)
        val playable = tracks.filter { it.streamable }
        if (playable.isEmpty()) {
            message.value = "这些曲目在 SoundCloud 上不能播放"
            return
        }
        val ordered = if (shuffle) playable.shuffled() else playable
        val queue = ordered.map { it.toTrack() }
        onlineTracks.value = onlineTracks.value + queue.associateBy(Track::id)
        val start = if (shuffle) 0 else chosen?.let { pick -> ordered.indexOfFirst { it.id == pick.id } }?.coerceAtLeast(0) ?: 0
        playTracks(queue, start)
    }
    val neteaseClient: com.olbyine.music.data.NeteaseClient get() = app.netease

    fun openNeteasePlaylist(playlist: com.olbyine.music.data.NeteasePlaylistSummary) {
        val cached = playlist.kind == com.olbyine.music.data.NeteaseCollectionKind.PLAYLIST ||
            playlist.kind == com.olbyine.music.data.NeteaseCollectionKind.CHART
        openNeteaseCollection(playlist, cached)
    }

    fun openNeteaseCollection(
        playlist: com.olbyine.music.data.NeteasePlaylistSummary,
        cached: Boolean = false,
    ) {
        _netease.value = _netease.value.copy(openPlaylist = playlist, songs = emptyList(), songsLoading = true, songsPartial = false, message = null, localMatches = emptyMap())
        neteaseJob?.cancel()
        neteaseJob = viewModelScope.launch {
            neteasePlaylistPage(playlist, cached).collect { page ->
                val now = _netease.value
                if (now.openPlaylist?.id != playlist.id) return@collect
                _netease.value = now.copy(
                    openPlaylist = page.openPlaylist,
                    songs = page.songs,
                    songsLoading = page.songsLoading,
                    songsPartial = page.songsPartial,
                    localMatches = page.localMatches,
                    message = page.message ?: now.message,
                )
            }
        }
    }

    /** 歌单内容：先出缓存，再逐批读在线的，同时匹配本地已有的歌。流媒体主页和「歌单管理」打开的歌单共用这一份 */
    fun neteasePlaylistPage(
        playlist: com.olbyine.music.data.NeteasePlaylistSummary,
        cached: Boolean = true,
    ): kotlinx.coroutines.flow.Flow<NeteaseUiState> {
        var page = NeteaseUiState(openPlaylist = playlist, songsLoading = true)
        return kotlinx.coroutines.flow.flow {
            page = NeteaseUiState(openPlaylist = playlist, songsLoading = true)
            emit(page)
            val matched = HashMap<Long, String>()
            suspend fun match(songs: List<com.olbyine.music.data.NeteaseSong>): Map<Long, String> {
                val fresh = songs.filter { it.id !in matched }
                if (fresh.isNotEmpty()) {
                    val more = withContext(Dispatchers.Default) {
                        matchSongs(fresh.map { RemoteSong(it.id.toString(), it.title, it.artists, it.album, it.durationMs, it.coverUrl) }, library.tracks.value)
                            .mapKeys { it.key.toLong() }
                    }
                    matched.putAll(more)
                }
                return songs.mapNotNull { song -> matched[song.id]?.let { song.id to it } }.toMap()
            }
            val saved = if (cached) netease.cachedSongs(playlist.id) else null
            if (!saved.isNullOrEmpty()) {
                page = page.copy(songs = saved, songsLoading = false, localMatches = match(saved))
                emit(page)
            }
            var best = saved.orEmpty()
            netease.collectionStream(playlist).collect { batch ->
                if (!batch.complete && batch.songs.size < best.size) return@collect
                best = batch.songs
                val summary = batch.summary.copy(
                    kind = playlist.kind,
                    liked = playlist.liked || batch.summary.liked,
                    own = playlist.own,
                    name = batch.summary.name.ifBlank { playlist.name },
                    coverUrl = batch.summary.coverUrl ?: playlist.coverUrl,
                )
                page = page.copy(
                    openPlaylist = summary,
                    songs = batch.songs,
                    songsLoading = false,
                    songsPartial = batch.songs.size < summary.trackCount,
                    localMatches = match(batch.songs),
                )
                emit(page)
            }
            page = page.copy(songsPartial = false)
            emit(page)
        }.catch { error ->
            emit(page.copy(songsLoading = false, songsPartial = false, message = error.message ?: "读取歌单失败"))
        }
    }

    /** 从歌单移出后，当前打开的列表里也跟着去掉 */
    fun dropNeteaseSongs(ids: List<Long>) {
        val gone = ids.toHashSet()
        _netease.value = _netease.value.let { now -> now.copy(songs = now.songs.filter { it.id !in gone }) }
    }

    fun pausePlayback() = playback.pause()

    private fun convertNcm(app: Application, source: Uri): Uri? {
        val resolver = app.contentResolver
        val temp = File(app.cacheDir, "ncm-${UUID.randomUUID()}.tmp")
        val display = runCatching {
            resolver.query(source, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        return try {
            val result = temp.outputStream().use { out ->
                resolver.openInputStream(source)?.use { input -> com.olbyine.music.data.NcmDecoder.decode(input, out) }
                    ?: return null
            }
            val extension = if (result.format == "mp3") "mp3" else "flac"
            val mime = if (extension == "mp3") "audio/mpeg" else "audio/flac"
            com.olbyine.music.data.AudioTagWriter.write(
                temp,
                extension,
                com.olbyine.music.data.AudioTags(
                    title = result.title,
                    artist = result.artist,
                    album = result.album,
                    albumArtist = result.albumArtist,
                    trackNumber = result.trackNumber,
                    year = result.year,
                    cover = result.cover,
                ),
            )
            val baseName = buildString {
                val title = result.title.trim()
                val artist = result.artist.trim()
                if (title.isNotEmpty()) {
                    append(title)
                    if (artist.isNotEmpty()) append(" - ").append(artist)
                } else {
                    append(display.removeSuffix(".ncm").ifBlank { "Olbyine" })
                }
            }.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "Olbyine" }
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "$baseName.$extension")
                put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Olbyine")
                put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
            }
            val expectedBytes = temp.length()
            val target = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            val written = runCatching {
                resolver.openOutputStream(target)?.use { out -> temp.inputStream().use { it.copyTo(out, 128 * 1024) } } ?: 0L
            }.getOrDefault(0L)
            values.clear()
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(target, values, null, null)
            if (written <= 0L || written != expectedBytes) {
                runCatching { resolver.delete(target, null, null) }
                null
            } else {
                target
            }
        } catch (error: Throwable) {
            null
        } finally {
            temp.delete()
        }
    }

    data class SleepTimerUiState(
        val open: Boolean = false,
        val remainingMs: Long = 0L,
        val minutes: Int = 0,
        val customSeconds: Long = 0L,
        val endOfTrack: Boolean = false,
    ) {
        val active: Boolean get() = remainingMs > 0L || endOfTrack
    }

    private val _sleepTimer = MutableStateFlow(SleepTimerUiState())
    val sleepTimer: StateFlow<SleepTimerUiState> = _sleepTimer
    private var sleepJob: Job? = null
    private val sleepNotifier = com.olbyine.music.playback.SleepTimerNotifier(application.applicationContext).also {
        it.onCancel { if (_sleepTimer.value.active) clearSleepTimer() }
    }

    fun openSleepTimer() {
        _sleepTimer.value = _sleepTimer.value.copy(open = true)
    }

    fun closeSleepTimer() {
        _sleepTimer.value = _sleepTimer.value.copy(open = false)
    }

    fun setSleepTimer(minutes: Int) = setSleepTimer(minutes * 60L)

    fun setSleepTimer(totalSeconds: Long) {
        val seconds = totalSeconds.coerceAtLeast(1L)
        sleepJob?.cancel()
        val total = seconds * 1000L
        val endsAt = System.currentTimeMillis() + total
        val preset = if (seconds % 60L == 0L) (seconds / 60L).toInt() else 0
        _sleepTimer.value = SleepTimerUiState(
            open = true,
            remainingMs = total,
            minutes = preset.takeIf { it in listOf(15, 30, 45, 60, 90) } ?: 0,
            customSeconds = if (preset == 0) seconds else 0L,
        )
        sleepJob = viewModelScope.launch {
            while (true) {
                val left = endsAt - System.currentTimeMillis()
                if (left <= 0L) break
                _sleepTimer.value = _sleepTimer.value.copy(remainingMs = left)
                delay(1000L)
            }
            _sleepTimer.value = SleepTimerUiState()
            sleepNotifier.hide()
            playback.pause()
            message.value = "定时关闭：已暂停播放"
        }
        sleepNotifier.showCountdown(endsAt)
        message.value = "将在 ${sleepLabel(seconds)} 后暂停播放"
    }

    private fun sleepLabel(seconds: Long): String {
        val h = seconds / 3600L
        val m = seconds % 3600L / 60L
        val s = seconds % 60L
        return buildList {
            if (h > 0L) add("$h 小时")
            if (m > 0L) add("$m 分钟")
            if (s > 0L) add("$s 秒")
        }.joinToString(" ")
    }

    fun setSleepTimerEndOfTrack() {
        sleepJob?.cancel()
        val startId = uiState.value.currentTrack?.id
        _sleepTimer.value = SleepTimerUiState(open = true, endOfTrack = true)
        sleepNotifier.showEndOfTrack(uiState.value.currentTrack?.title)
        message.value = "本曲结束后暂停播放"
        sleepJob = viewModelScope.launch {
            playback.state.map { it.currentMediaId }.distinctUntilChanged().collect { mediaId ->
                if (mediaId != null && mediaId != startId) {
                    playback.pause()
                    _sleepTimer.value = SleepTimerUiState()
                    sleepNotifier.hide()
                    message.value = "定时关闭：本曲已结束，已暂停播放"
                    sleepJob?.cancel()
                }
            }
        }
    }

    fun clearSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        _sleepTimer.value = SleepTimerUiState()
        sleepNotifier.hide()
        message.value = "已关闭定时关闭"
    }

    fun addNeteaseSongToPlaylist(playlist: com.olbyine.music.data.NeteasePlaylistSummary, songId: Long) {
        viewModelScope.launch {
            try {
                val added = netease.addToPlaylist(playlist.id, listOf(songId))
                message.value = if (added) "已收藏到「${playlist.name}」" else "这首歌已经在「${playlist.name}」里了"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = error.message ?: "收藏失败"
            }
        }
    }

    private val likeCounts = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun streamLikeCount(track: Track): Long? {
        likeCounts[track.id]?.let { return it }
        val count = when {
            track.id.startsWith("ncm:") -> track.id.removePrefix("ncm:").toLongOrNull()?.let { netease.redCount(it) }
            track.id.startsWith("sc:") -> track.id.removePrefix("sc:").toLongOrNull()?.let { id ->
                runCatching { app.soundCloud.trackInfo(id).first.track.likeCount }.getOrNull()
            }
            else -> null
        } ?: return null
        likeCounts[track.id] = count
        return count
    }

    suspend fun neteaseAlbumIdOf(track: Track): Long? {
        val songId = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") } ?: return null
        return runCatching { netease.song(songId)?.albumId?.takeIf { it > 0 } }.getOrNull()
    }

    suspend fun neteaseMvOf(track: Track): Long {
        val songId = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") } ?: return 0
        return runCatching { netease.song(songId)?.mvId ?: 0 }.getOrDefault(0)
    }

    suspend fun neteaseArtistIdsOf(track: Track): List<Long> {
        val songId = track.id.removePrefix("ncm:").toLongOrNull()?.takeIf { track.id.startsWith("ncm:") } ?: return emptyList()
        return runCatching { netease.song(songId)?.artistIds.orEmpty() }.getOrDefault(emptyList())
    }

    fun closeNeteasePlaylist() {
        neteaseJob?.cancel()
        _netease.value = _netease.value.copy(openPlaylist = null, songs = emptyList(), songsLoading = false)
    }

    fun playNeteaseSongs(
        songs: List<com.olbyine.music.data.NeteaseSong>,
        index: Int,
        shuffle: Boolean = false,
        source: String? = null,
        startMs: Long = 0L,
        page: NeteaseUiState = _netease.value,
    ) = playNeteaseQueue(songs, index, shuffle, source, startMs, openPlayer = true, guardCurrent = true, page = page)


    private fun playNeteaseQueue(
        songs: List<com.olbyine.music.data.NeteaseSong>,
        index: Int,
        shuffle: Boolean,
        source: String?,
        startMs: Long,
        openPlayer: Boolean,
        guardCurrent: Boolean,
        page: NeteaseUiState = _netease.value,
    ) {

        val state = page
        val online = settingsRepository.settings.value.neteaseOnline
        val local = library.tracks.value.associateBy(Track::id)
        val chosen = songs.getOrNull(index) ?: return
        val lx = lxCanPlayNetease()
        fun route(song: com.olbyine.music.data.NeteaseSong): Track? =
            state.localMatches[song.id]?.let(local::get)
                ?: song.takeIf { online && !it.unavailable }?.toTrack()
                ?: song.takeIf { lx }?.lxTrack()
        val selectedRoute = route(chosen)
        if (selectedRoute == null) {
            message.value = "这首歌曲暂时无法播放"
            return
        }
        val queue = songs.mapNotNull(::route)
        if (queue.isEmpty()) {
            message.value = if (online) "这些歌曲都无法播放" else "在线播放已关闭，本地曲库里也没有这些歌曲"
            return
        }
        val start = queue.indexOfFirst { it.id == selectedRoute.id }.takeIf { it >= 0 } ?: return
        fun playResolved() {
            onlineTracks.value = onlineTracks.value + queue.filter(Track::isOnline).associateBy(Track::id)
            if (guardCurrent && !shuffle && openPlayerIfCurrent(queue[start])) return
            if (shuffle && !uiState.value.playback.shuffleEnabled) playback.toggleShuffle()
            _activeCollection.value = source
            setPlayOrigin(
                source?.let { key ->
                    val parts = key.split(":")
                    if (parts.size >= 3) {
                        val open = state.openPlaylist
                        PlayOrigin(
                            kind = parts[0] + ":" + parts[1],
                            id = parts[2],
                            title = open?.name.orEmpty(),
                            cover = open?.coverUrl,
                        )
                    } else null
                },
            )
            activeQueueIds = if (source == null) emptySet() else queue.map(Track::id).toSet()
            activeSongByTrack = if (source == null) emptyMap() else songs.mapNotNull { song ->
                (state.localMatches[song.id] ?: com.olbyine.music.data.NeteaseSong.trackId(song.id)).let { it to song.id }
            }.toMap()
            activeCollectionAt = System.currentTimeMillis()
            persistActiveCollection()
            playback.playQueue(queue, if (shuffle) queue.indices.random() else start)
            if (startMs > 1_000L) viewModelScope.launch {
                delay(700)
                playback.seekTo(startMs)
            }
            if (openPlayer) openPlayerForPlayback()
        }
        val push = queue[start].takeIf { com.olbyine.music.data.ListenTogetherProtocol.isNeteaseStream(it.id, it.uri) }
            ?: chosen.takeIf { !it.unavailable }?.toTrack()
        if (listenTogether.requestPlayback(push ?: queue[start], ::playResolved)) return
        playResolved()
    }

    fun resumeNeteaseCollection(
        key: String,
        songs: List<com.olbyine.music.data.NeteaseSong>,
        page: NeteaseUiState = _netease.value,
    ) {
        val point = _collectionResume.value[key] ?: return
        if (songs.isEmpty()) return
        val index = songs.indexOfFirst { it.id == point.songId }
        if (index < 0) playNeteaseSongs(songs, 0, source = key, page = page)
        else playNeteaseSongs(songs, index, source = key, startMs = point.positionMs, page = page)
    }

    fun toggleNeteaseLike(id: Long) {
        val liked = id in _netease.value.liked
        _netease.value = _netease.value.copy(liked = if (liked) _netease.value.liked - id else _netease.value.liked + id)
        viewModelScope.launch {
            try {
                netease.setLiked(id, !liked)
                message.value = if (liked) "已从「我喜欢的音乐」移除" else "已添加到「我喜欢的音乐」"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _netease.value = _netease.value.copy(liked = if (liked) _netease.value.liked + id else _netease.value.liked - id)
                message.value = error.message ?: "操作失败"
            }
        }
    }

    private val _soundCloudLiked = MutableStateFlow<Set<Long>>(emptySet())
    val soundCloudLiked: StateFlow<Set<Long>> = _soundCloudLiked
    private var soundCloudLikedLoaded = false

    fun loadSoundCloudLiked() {
        if (soundCloudLikedLoaded || !app.soundCloud.signedIn) return
        soundCloudLikedLoaded = true
        viewModelScope.launch {
            runCatching { app.soundCloud.likedIds() }
                .onSuccess { _soundCloudLiked.value = it }
                .onFailure { soundCloudLikedLoaded = false }
        }
    }

    fun toggleSoundCloudLike(id: Long) {
        if (!app.soundCloud.signedIn) {
            message.value = "请先登录 SoundCloud"
            return
        }
        val liked = id in _soundCloudLiked.value
        _soundCloudLiked.value = if (liked) _soundCloudLiked.value - id else _soundCloudLiked.value + id
        viewModelScope.launch {
            try {
                app.soundCloud.setLiked(id, !liked)
                message.value = if (liked) "已取消 SoundCloud 喜欢" else "已添加到 SoundCloud 喜欢"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _soundCloudLiked.value = if (liked) _soundCloudLiked.value + id else _soundCloudLiked.value - id
                message.value = error.message ?: "操作失败"
            }
        }
    }

    fun playNeteaseSong(id: Long, startMs: Long = 0L) {
        viewModelScope.launch {
            try {
                val songs = netease.songDetails(listOf(id))
                if (songs.isEmpty()) error("找不到这首歌")
                playNeteaseSongs(songs, 0)
                if (startMs > 1_000 && listenTogether.state.value.room == null) {
                    delay(600)
                    playback.seekTo(startMs)
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                message.value = error.message ?: "无法播放"
            }
        }
    }

    fun openNeteaseTarget(target: com.olbyine.music.data.NeteaseTarget) {
        when (target) {
            is com.olbyine.music.data.NeteaseTarget.Song -> playNeteaseSong(target.id)
            is com.olbyine.music.data.NeteaseTarget.Playlist -> openNeteasePlaylist(
                com.olbyine.music.data.NeteasePlaylistSummary(target.id, "歌单", null, 0, "", liked = false, own = false),
            )
            is com.olbyine.music.data.NeteaseTarget.Album -> openNeteasePlaylist(
                com.olbyine.music.data.NeteasePlaylistSummary(target.id, "专辑", null, 0, "", liked = false, own = false, kind = com.olbyine.music.data.NeteaseCollectionKind.ALBUM),
            )
            else -> Unit
        }
    }

    suspend fun neteaseSongIdOf(track: Track): Long? {
        if (track.id.startsWith("ncm:")) return track.id.removePrefix("ncm:").toLongOrNull()
        neteaseIdCache[track.id]?.let { return it.takeIf { id -> id > 0 } }
        val found = runCatching {
            val n = OnlineMetadataRepository::normalize
            fun bare(value: String) = n(value.replace(Regex("[(（\\[【].*?[)）\\]】]"), ""))
            val unknownArtist = track.artist.isBlank() || track.artist == "未知艺术家"
            val firstArtist = track.artist.split(" / ", "/", "、", ";", "&", ",").first().trim()
            val queries = listOfNotNull(if (unknownArtist) null else "${track.title} $firstArtist", track.title, track.album.takeIf { it.isNotBlank() && it != "未知专辑" }?.let { "${track.title} $it" })
            for (query in queries) {
                val songs = runCatching { netease.search(query, 1).songs }.getOrDefault(emptyList())
                val match = songs.firstOrNull { song ->
                    if (bare(song.title) != bare(track.title) && n(song.title) != n(track.title)) return@firstOrNull false
                    if (!com.olbyine.music.data.SongVersion.sameVersion(song.title, track.title)) return@firstOrNull false
                    val artistOk = unknownArtist || song.artists.any { a -> n(a).isNotBlank() && (n(track.artist).contains(n(a)) || n(a).contains(n(firstArtist))) }
                    val durationOk = track.durationMs > 0 && song.durationMs > 0 && kotlin.math.abs(song.durationMs - track.durationMs) <= 3_000
                    val albumOk = track.album.isNotBlank() && n(song.album) == n(track.album)
                    artistOk || durationOk || albumOk
                }
                if (match != null) return@runCatching match.id
            }
            null
        }.getOrNull()
        neteaseIdCache[track.id] = found ?: 0L
        return found
    }

    private val neteaseIdCache = java.util.concurrent.ConcurrentHashMap<String, Long>()


    fun saveNeteasePlaylistLocally(state: NeteaseUiState = _netease.value) {
        val playlist = state.openPlaylist ?: return
        val ids = state.songs.mapNotNull { state.localMatches[it.id] }.distinct()
        if (ids.isEmpty()) {
            message.value = "本地曲库里没有这个歌单的歌曲"
            return
        }
        viewModelScope.launch {
            runCatching { library.createPlaylistWithTracks("网易云 · ${playlist.name}".take(80), ids) }
                .onSuccess { message.value = "已创建本地歌单（${ids.size}/${state.songs.size} 首）" }
                .onFailure { message.value = "创建歌单失败：${it.message ?: "未知错误"}" }
        }
    }

    fun openNeteaseLogin() {
        _netease.value = _netease.value.copy(login = NeteaseLoginUiState(busy = true))
        startQrLogin()
    }

    fun refreshNeteaseQr() = startQrLogin()

    private fun startQrLogin() {
        loginJob?.cancel()
        loginJob = viewModelScope.launch {
            try {
                val key = netease.qrKey()
                updateLogin { NeteaseLoginUiState(qrContent = netease.qrContent(key), status = com.olbyine.music.data.QrLoginStatus(com.olbyine.music.data.QrLoginState.WAITING)) }
                while (true) {
                    delay(2_000)
                    val status = netease.qrStatus(key)
                    updateLogin { it.copy(status = status) }
                    when (status.state) {
                        com.olbyine.music.data.QrLoginState.CONFIRMED -> {
                            finishLogin()
                            return@launch
                        }
                        com.olbyine.music.data.QrLoginState.EXPIRED, com.olbyine.music.data.QrLoginState.ERROR -> return@launch
                        else -> Unit
                    }
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                updateLogin { it.copy(busy = false, error = error.message ?: "网络错误") }
            }
        }
    }

    private fun updateLogin(transform: (NeteaseLoginUiState) -> NeteaseLoginUiState) {
        val current = _netease.value.login ?: return
        _netease.value = _netease.value.copy(login = transform(current))
    }

    fun signInNeteaseWithCookie(raw: String) {
        loginJob?.cancel()
        updateLogin { it.copy(busy = true, error = null) }
        loginJob = viewModelScope.launch {
            try {
                netease.signInWithCookie(raw)
                finishLogin()
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                updateLogin { it.copy(busy = false, error = error.message ?: "登录失败") }
            }
        }
    }

    private fun finishLogin() {
        _netease.value = _netease.value.copy(login = null)
        message.value = "已登录网易云音乐" + (netease.account.value?.nickname?.let { "：$it" } ?: "")
        loadNeteasePlaylists()
    }

    fun closeNeteaseLogin() {
        loginJob?.cancel()
        _netease.value = _netease.value.copy(login = null)
    }

    fun signOutNetease() {
        netease.signOut()
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        _netease.value = NeteaseUiState()
        message.value = "已退出网易云音乐"
    }

    internal val trackEditor = com.olbyine.music.ui.TrackEditor(
        loadCover = { uri -> withContext(Dispatchers.IO) { com.olbyine.music.data.CoverPicture.load(app, uri) } },
        save = { track, title, artist, album, cover ->
            viewModelScope.launch {
                runCatching { library.saveEdit(track.id, title, artist, album, cover) }
                    .onSuccess { refreshPlaying(track.id) }
                    .onFailure { message.value = "保存失败：${it.message ?: "未知错误"}" }
            }
        },
        writeSource = ::writeSource,
        allowFolder = library::allowEditing,
    )

    private suspend fun writeSource(track: Track, title: String, artist: String, album: String, cover: ByteArray?): SourceEdit {
        val work = viewModelScope.async {
            val result = library.writeSource(track.id, title, artist, album, cover) { block -> playback.releasing(track, block) }
            when (result) {
                SourceEdit.Done -> message.value = "已写入源文件"
                SourceEdit.Unchanged -> message.value = "源文件里已经是这些内容"
                else -> Unit
            }
            if (result == SourceEdit.Done || result == SourceEdit.Unchanged) refreshPlaying(track.id)
            result
        }
        try {
            return work.await()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            // 弹窗已经关了，写入照样做完，失败的话用提示条告诉用户
            viewModelScope.launch { (runCatching { work.await() }.getOrNull() as? SourceEdit.Failed)?.let { message.value = it.reason } }
            throw cancelled
        }
    }

    /** 正在放的就是这首时，通知栏、锁屏上的歌名和封面也跟着换 */
    private fun refreshPlaying(id: String) {
        library.tracks.value.firstOrNull { it.id == id }?.let(playback::refreshTrack)
    }

    private var composerJob: Job? = null

    fun startComposerEnrichment() {
        if (composerJob?.isActive == true) return
        composerJob = viewModelScope.launch {
            library.composerScanDone.first { it }
            val buffer = LinkedHashMap<String, Pair<String, String?>>()
            val deferred = HashSet<String>()
            while (isActive) {
                if (!netease.signedIn) {
                    delay(20_000)
                    continue
                }
                val pending = library.tracks.value.filter { track -> track.composer == null && !track.isOnline }
                if (pending.isEmpty()) {
                    if (buffer.isNotEmpty()) {
                        library.setComposers(buffer.toMap())
                        buffer.clear()
                    }
                    delay(20_000)
                    continue
                }
                var looked = 0
                for (track in pending) {
                    if (!netease.signedIn || !isActive) break
                    if (track.id in deferred) continue
                    val songId = runCatching { neteaseSongIdOf(track) }.getOrNull()
                    val facts = if (songId != null && songId > 0) {
                        withContext(Dispatchers.IO) { runCatching { netease.songFacts(songId) }.getOrNull() }.orEmpty()
                    } else emptyList()
                    if (songId != null && songId > 0 && facts.isEmpty()) {
                        deferred += track.id
                        continue
                    }
                    val credit = facts.firstOrNull { it.first == "作曲" }?.second?.takeIf(String::isNotBlank)?.trim().orEmpty()
                    val label = facts.firstOrNull { it.first == "歌手" }?.second?.takeIf(String::isNotBlank)
                        ?.substringBefore(" / ")?.trim()?.takeIf(String::isNotEmpty)
                        ?: track.artist
                    buffer[track.id] = label to credit
                    looked++
                    if (buffer.size >= 12) {
                        library.setComposers(buffer.toMap())
                        buffer.clear()
                        delay(240)
                    } else {
                        delay(140)
                    }
                    if (looked % 60 == 0) delay(1_200)
                }
                if (buffer.isNotEmpty()) {
                    library.setComposers(buffer.toMap())
                    buffer.clear()
                }
                delay(5_000)
            }
        }
    }

    fun deleteTrack(track: Track) {
        viewModelScope.launch {
            playback.removeTrack(track.id)
            library.delete(track.id)
            message.value = "已从音乐库移除「${track.title}」"
        }
    }

    fun setThemeMode(mode: ThemeMode) = settingsRepository.setThemeMode(mode)
    fun setLyricFontSize(value: Float) = settingsRepository.setLyricFontSize(value)
    fun setLyricLineGap(value: Float) = settingsRepository.setLyricLineGap(value)
    fun setLyricOpacity(value: Float) = settingsRepository.setLyricInactiveOpacity(value)
    fun setLyricOffset(value: Long) = settingsRepository.setLyricOffsetMs(value)

    fun setLyricAlignPosition(value: Float) = settingsRepository.setLyricAlignPosition(value)
    fun setHapticsEnabled(value: Boolean) = settingsRepository.setHapticsEnabled(value)
    fun setStatusBarLyricsEnabled(value: Boolean) = settingsRepository.setStatusBarLyricsEnabled(value)

    fun setLyriconLyrics(value: Boolean) = settingsRepository.setLyriconLyrics(value)
    fun setLockScreenLyrics(value: Boolean) = settingsRepository.setLockScreenLyrics(value)
    fun setAutomaticLyricsEnabled(value: Boolean) = settingsRepository.setAutomaticLyricsEnabled(value)

    fun showMessage(text: String) {
        message.value = text
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun persistResumePoints() {
        val rows = org.json.JSONObject()
        _collectionResume.value.forEach { (key, point) ->
            rows.put(
                key,
                org.json.JSONObject()
                    .put("songId", point.songId)
                    .put("title", point.title)
                    .put("positionMs", point.positionMs)
                    .put("at", point.at),
            )
        }
        savedPlayback.edit().putString(KEY_RESUME_POINTS, rows.toString()).apply()
    }

    private fun readResumePoints(): Map<String, CollectionResumePoint> {
        val raw = savedPlayback.getString(KEY_RESUME_POINTS, null)?.takeIf(String::isNotBlank) ?: return emptyMap()
        return runCatching {
            val rows = org.json.JSONObject(raw)
            rows.keys().asSequence().mapNotNull { key ->
                val row = rows.optJSONObject(key) ?: return@mapNotNull null
                val songId = row.optLong("songId", 0L)
                // 洛雪歌单里来自网易云的歌用负数编号
                if (songId == 0L) return@mapNotNull null
                key to CollectionResumePoint(
                    songId = songId,
                    title = row.optString("title"),
                    positionMs = row.optLong("positionMs", 0L),
                    at = row.optLong("at", 0L),
                )
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun persistActiveCollection() {
        val key = _activeCollection.value
        val editor = savedPlayback.edit()
        if (key == null) {
            editor.remove(KEY_ACTIVE_COLLECTION).remove(KEY_ACTIVE_QUEUE).remove(KEY_ACTIVE_SONG_MAP).apply()
            return
        }
        val map = org.json.JSONObject()
        activeSongByTrack.forEach { (track, song) -> map.put(track, song) }
        editor.putString(KEY_ACTIVE_COLLECTION, key)
            .putString(KEY_ACTIVE_QUEUE, activeQueueIds.joinToString(","))
            .putString(KEY_ACTIVE_SONG_MAP, map.toString())
            .apply()
    }

    private fun readActiveCollection() {
        val key = savedPlayback.getString(KEY_ACTIVE_COLLECTION, null)?.takeIf(String::isNotBlank) ?: return
        _activeCollection.value = key
        activeQueueIds = savedPlayback.getString(KEY_ACTIVE_QUEUE, null)
            ?.split(',')
            ?.filter(String::isNotBlank)
            ?.toSet()
            .orEmpty()
        activeSongByTrack = runCatching {
            val raw = savedPlayback.getString(KEY_ACTIVE_SONG_MAP, null)?.takeIf(String::isNotBlank) ?: return@runCatching emptyMap()
            val rows = org.json.JSONObject(raw)
            rows.keys().asSequence().mapNotNull { track -> rows.optLong(track, 0L).takeIf { it != 0L }?.let { track to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    /** 结果为 true 表示播放器里本来就有歌（软件界面关了，播放服务还在），不用恢复 */
    private fun restorePlaybackQueue(): Deferred<Boolean> {
        _playOrigin.value = readPersistedOrigin()
        return viewModelScope.async {
            playback.state.filter { it.connected }.first()
            if (playback.state.value.mediaItemCount != 0) return@async true
            val savedId = savedPlayback.getString(KEY_MEDIA_ID, null) ?: return@async false
            val stored = decodeQueue(savedPlayback.getString(KEY_QUEUE_JSON, null))
            val byId = library.tracks.value.associateBy(Track::id)
            val restored = stored.map { byId[it.id] ?: it }
            if (restored.isEmpty()) return@async false
            onlineTracks.value = onlineTracks.value + restored.filter(Track::isOnline).associateBy(Track::id)
            app.kuwo.remember(restored.mapNotNull(com.olbyine.music.data.LxSongRef::songOf).filter { com.olbyine.music.data.LxSongRef.isForeign(it.id) })
            val index = restored.indexOfFirst { it.id == savedId }
            if (index < 0) return@async false
            playback.restoreQueue(restored, index, savedPlayback.getLong(KEY_POSITION, 0L))
            false
        }
    }

    /**
     * 软件界面打开时调一次。[returning]：是从后台恢复，或是点播放通知、小组件进来的，
     * 这时播放器里已经有歌的话，软件其实一直开着，暂停着的就让它继续暂停。
     */
    fun onLaunched(returning: Boolean) {
        if (launched) return
        launched = true
        if (!settingsRepository.settings.value.autoPlayOnLaunch) return
        viewModelScope.launch {
            val alreadyLoaded = queueRestore.await()
            if (returning && alreadyLoaded) return@launch
            // 一起听的进度由房间决定
            if (listenTogether.state.value.room != null) return@launch
            playback.resumeIfPaused()
        }
    }

    private fun persistPlaybackPosition() {
        viewModelScope.launch {
            var lastQueueSignature = ""
            playback.state.collect { state ->
                val id = state.currentMediaId ?: return@collect
                val editor = savedPlayback.edit().putString(KEY_MEDIA_ID, id)
                val signature = state.queueIds.joinToString(",")
                if (signature != lastQueueSignature) {
                    // 加进音乐库歌单的在线歌曲不在 tracks 里，漏掉的话重启后队列就少了这些歌
                    val known = onlineTracks.value + (library.streamedTracks.value + library.tracks.value).associateBy(Track::id)
                    val queue = state.queueIds.mapNotNull(known::get)
                    if (queue.isNotEmpty()) {
                        editor.putString(KEY_QUEUE_JSON, encodeQueue(queue))
                        lastQueueSignature = signature
                    }
                }
                if (state.positionMs > 0L) editor.putLong(KEY_POSITION, state.positionMs)
                editor.apply()
            }
        }
        viewModelScope.launch {
            playback.positionUpdates(2_000L).collect { position ->
                savedPlayback.edit().putLong(KEY_POSITION, position).apply()
            }
        }
    }

    private fun encodeQueue(tracks: List<Track>): String {
        val rows = org.json.JSONArray()
        tracks.forEach { track ->
            rows.put(
                org.json.JSONObject()
                    .put("id", track.id)
                    .put("uri", track.uri)
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("album", track.album)
                    .put("durationMs", track.durationMs)
                    .put("displayName", track.displayName)
                    .put("mimeType", track.mimeType)
                    .put("sizeBytes", track.sizeBytes)
                    .put("coverPath", track.coverPath)
                    .put("favorite", track.favorite)
                    .put("addedAt", track.addedAt)
                    .put("folderId", track.folderId)
                    .put("folderPath", track.folderPath)
                    .put("trackNumber", track.trackNumber)
                    .put("discNumber", track.discNumber)
                    .put("year", track.year)
                    .put("albumArtist", track.albumArtist)
                    .put("sampleRate", track.sampleRate)
                    .put("bitsPerSample", track.bitsPerSample)
                    .put("bitrate", track.bitrate)
                    .put("artworkUrl", track.artworkUrl),
            )
        }
        return rows.toString()
    }

    private fun decodeQueue(raw: String?): List<Track> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val rows = org.json.JSONArray(raw)
            (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val uri = row.optString("uri").takeIf(String::isNotBlank) ?: return@mapNotNull null
                Track(
                    id = id,
                    uri = uri,
                    title = row.optString("title"),
                    artist = row.optString("artist"),
                    album = row.optString("album"),
                    durationMs = row.optLong("durationMs"),
                    displayName = row.optString("displayName"),
                    mimeType = row.optString("mimeType").takeIf(String::isNotBlank),
                    sizeBytes = row.optLong("sizeBytes"),
                    coverPath = row.optString("coverPath").takeIf(String::isNotBlank),
                    lyrics = null,
                    wordLyrics = null,
                    translationLyrics = null,
                    romanLyrics = null,
                    lyricsSource = null,
                    lyricsFormat = null,
                    lyricsConfidence = null,
                    lyricsInstrumental = false,
                    lyricsLookupAt = 0L,
                    lyricsLookupStatus = null,
                    favorite = row.optBoolean("favorite"),
                    addedAt = row.optLong("addedAt"),
                    folderId = row.optString("folderId").takeIf(String::isNotBlank),
                    folderPath = row.optString("folderPath").takeIf(String::isNotBlank),
                    trackNumber = row.optInt("trackNumber"),
                    discNumber = row.optInt("discNumber"),
                    year = row.optInt("year"),
                    albumArtist = row.optString("albumArtist").takeIf(String::isNotBlank),
                    sampleRate = row.optInt("sampleRate"),
                    bitsPerSample = row.optInt("bitsPerSample"),
                    bitrate = row.optInt("bitrate"),
                    artworkUrl = row.optString("artworkUrl").takeIf(String::isNotBlank),
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun enqueueAutomaticLyrics(existingTrackIds: Set<String>) {
        if (!settingsRepository.settings.value.automaticLyricsEnabled) return
        val newTracks = library.tracks.value.filter { it.id !in existingTrackIds && needsAutomaticLyrics(it) }
        newTracks.forEach { track ->
            if (automaticAttempts.add(track.id)) automaticLyricsQueue.send(track.id)
        }
    }

    private fun processAutomaticLyricsQueue() {
        viewModelScope.launch {
            for (trackId in automaticLyricsQueue) {
                val repair = trackId in lyricsRepair
                if (repair) {
                    delay(AUTOMATIC_LYRICS_START_DELAY_MS)
                } else {
                    settingsRepository.settings.first { it.automaticLyricsEnabled }
                    delay(AUTOMATIC_LYRICS_START_DELAY_MS)
                    if (!settingsRepository.settings.value.automaticLyricsEnabled) {
                        automaticAttempts.remove(trackId)
                        continue
                    }
                }
                val track = library.tracks.value.firstOrNull { it.id == trackId } ?: continue
                if (track.id in lyricsRepair || needsAutomaticLyrics(track, ignoreQueued = true)) {
                    lyricsRepair.remove(trackId)
                    automaticMatch(track)
                }
                delay(AUTOMATIC_LYRICS_INTERVAL_MS)
            }
        }
    }

    private fun observeArtworkColors() {
        viewModelScope.launch {
            combine(library.tracks, playback.state, _externalLyrics, onlineTracks) { tracks, player, external, online ->
                val listening = external.visible && external.nowPlaying != null
                if (listening) {
                    external.nowPlaying?.let { ArtworkRequest(it.key, external.artworkPath) }
                } else {
                    val mediaId = player.currentMediaId ?: return@combine null
                    val local = tracks.firstOrNull { it.id == mediaId }
                    val onlineTrack = online[mediaId]
                    val fullCover = player.currentArtwork?.takeIf { it.startsWith("file://") }?.let { Uri.parse(it).path }
                    val embedded = local?.uri?.substringBefore("#cue=")?.let {
                        if (it.startsWith("content://") || it.startsWith("file://") || com.olbyine.music.data.RemoteCovers.handles(it)) "embedded:$it" else null
                    }
                    val path = local?.coverPath ?: onlineTrack?.coverPath?.takeIf(String::isNotBlank) ?: fullCover ?: embedded
                    val url = path?.takeIf { it.startsWith("http", true) } ?: currentOnlineCoverUrl(mediaId)
                    ArtworkRequest(mediaId, path ?: url)
                }
            }.distinctUntilChanged().collectLatest { artwork ->
                artworkColors.value = artworkPaletteRepository.colorsFor(
                    seed = artwork?.trackId,
                    coverPath = artwork?.coverPath,
                )
            }
        }
    }

    private fun currentOnlineCoverUrl(mediaId: String): String? {
        val id = mediaId.substringAfter(':', "")
        if (id.isBlank()) return null
        return when {
            mediaId.startsWith("ncm:") -> _netease.value.songs.firstOrNull { it.id.toString() == id }?.coverUrl
            mediaId.startsWith("kw:") -> _kuwo.value.results.firstOrNull { it.id.toString() == id }?.coverUrl
            else -> onlineTracks.value[mediaId]?.coverPath
        }
    }

    private fun Track.jsonOnlyLyrics(): Boolean {
        if (hasLyrics) return false
        return listOfNotNull(lyrics, wordLyrics).any { text ->
            val raw = text.trim()
            raw.isNotEmpty() && (raw.first() == '{' || raw.first() == '[')
        }
    }

    private fun needsAutomaticLyrics(track: Track, ignoreQueued: Boolean = false): Boolean {
        if (track.hasLyrics) return false
        if (!ignoreQueued && track.id in automaticAttempts) return false
        if (track.lyricsLookupAt == 0L) return true
        val retryAfter = when (track.lyricsLookupStatus) {
            LyricsMatchStatus.NOT_FOUND.storageValue -> NOT_FOUND_RETRY_MS
            LyricsMatchStatus.UPSTREAM_ERROR.storageValue -> UPSTREAM_RETRY_MS
            else -> Long.MAX_VALUE
        }
        return System.currentTimeMillis() - track.lyricsLookupAt >= retryAfter
    }

    private suspend fun automaticMatch(track: Track) {
        try {
            if (library.adoptLocalLyrics(track)) return
            val result = onlineLyricsRepository.match(track, includeCandidates = false)
            val selected = result.selected
            if (result.status == LyricsMatchStatus.MATCHED && selected != null) {
                library.storeLyrics(track.id, selected.toStoredLyrics())
            } else {
                library.markLyricsLookup(track.id, result.status.storageValue)
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            library.markLyricsLookup(track.id, LyricsMatchStatus.UPSTREAM_ERROR.storageValue)
        }
    }

    private fun queueTrack(id: String, meta: com.olbyine.music.playback.QueueMeta?): Track {
        val title = meta?.title?.takeIf(String::isNotBlank) ?: id.substringAfterLast(':')
        val artwork = meta?.artwork
        return Track(
            id = id,
            uri = meta?.uri.orEmpty(),
            title = title,
            artist = meta?.artist?.takeIf(String::isNotBlank) ?: "未知艺术家",
            album = meta?.album?.takeIf(String::isNotBlank) ?: "未知专辑",
            durationMs = meta?.durationMs ?: 0L,
            displayName = title,
            mimeType = null,
            sizeBytes = 0L,
            coverPath = artwork?.takeIf { it.startsWith("file://") }?.let { Uri.parse(it).path },
            lyrics = null,
            wordLyrics = null,
            translationLyrics = null,
            romanLyrics = null,
            lyricsSource = null,
            lyricsFormat = null,
            lyricsConfidence = null,
            lyricsInstrumental = false,
            lyricsLookupAt = 0L,
            lyricsLookupStatus = null,
            favorite = false,
            addedAt = 0L,
            artworkUrl = artwork?.takeIf { it.startsWith("http") },
        )
    }

    private fun playerTrack(id: String, player: PlaybackState): Track? {
        val title = player.currentTitle?.takeIf(String::isNotBlank) ?: return null
        val artwork = player.currentArtwork
        return Track(
            id = id,
            uri = player.currentUri.orEmpty(),
            title = title,
            artist = player.currentArtist?.takeIf(String::isNotBlank) ?: "未知艺术家",
            album = player.currentAlbum?.takeIf(String::isNotBlank) ?: "未知专辑",
            durationMs = player.durationMs,
            displayName = title,
            mimeType = null,
            sizeBytes = 0L,
            coverPath = artwork?.takeIf { it.startsWith("file://") }?.let { Uri.parse(it).path },
            lyrics = null,
            wordLyrics = null,
            translationLyrics = null,
            romanLyrics = null,
            lyricsSource = null,
            lyricsFormat = null,
            lyricsConfidence = null,
            lyricsInstrumental = false,
            lyricsLookupAt = 0L,
            lyricsLookupStatus = null,
            favorite = false,
            addedAt = 0L,
            artworkUrl = artwork?.takeIf { it.startsWith("http") },
        )
    }

    private fun sortTracks(tracks: List<Track>, sort: LibrarySortMode, descending: Boolean = sort.defaultDescending): List<Track> {
        val comparator: Comparator<Track> = when (sort) {
            LibrarySortMode.TITLE -> compareBy<Track> { SortKeys.of(it.title) }.thenBy { it.id }
            LibrarySortMode.ARTIST -> compareBy<Track> { SortKeys.of(it.artist) }.thenBy { SortKeys.of(it.title) }
            LibrarySortMode.ALBUM -> compareBy<Track> { SortKeys.of(it.album) }.then(AlbumOrder)
            LibrarySortMode.RECENT -> compareBy<Track> { it.addedAt }.thenBy { it.id }
            // 改过信息的排前面（越近改的越靠前），没改过的按导入时间
            LibrarySortMode.EDITED -> compareBy<Track> { it.editedAt }.thenBy { it.addedAt }.thenBy { it.id }
            LibrarySortMode.PLAYS -> compareBy<Track> { it.playCount }.thenBy { it.lastPlayedAt }.thenBy { SortKeys.of(it.title) }
            LibrarySortMode.TRACK_NUMBER -> compareBy<Track> { SortKeys.of(it.albumOwner) }.thenBy { SortKeys.of(it.album) }.then(AlbumOrder)
        }
        return tracks.sortedWith(if (descending) comparator.reversed() else comparator)
    }

    private fun buildAlbums(tracks: List<Track>): List<com.olbyine.music.data.Album> =
        tracks.filterNot { it.isOnline }
            .groupBy { OnlineMetadataRepository.normalize(it.album) }
            .flatMap { (title, songs) ->
                val unknown = title.isEmpty() || songs.first().album == "未知专辑"
                // 没有专辑名的歌仍按歌手分开，免得所有「未知专辑」挤成一张
                if (unknown) songs.groupBy { OnlineMetadataRepository.normalize(it.albumOwner) }.values.toList()
                else splitSameTitle(songs)
            }
            .map { songs ->
                val ordered = songs.sortedWith(AlbumOrder)
                val head = ordered.first()
                val owners = ordered.map { it.albumOwner }.filter(String::isNotBlank)
                val explicit = ordered.mapNotNull { it.albumArtist?.takeIf(String::isNotBlank) }
                val artist = when {
                    owners.distinctBy(OnlineMetadataRepository::normalize).size <= 1 -> owners.firstOrNull() ?: head.albumOwner
                    explicit.isNotEmpty() -> explicit.groupingBy { it }.eachCount().maxBy { it.value }.key
                    else -> owners.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.let { counts ->
                        if (counts.size > 1 && counts[0].value == counts[1].value) "群星" else counts[0].key
                    }
                }
                com.olbyine.music.data.Album(
                    key = OnlineMetadataRepository.normalize(head.album) + "\u0000" + OnlineMetadataRepository.normalize(artist),
                    title = head.album,
                    artist = artist,
                    year = ordered.firstNotNullOfOrNull { it.year.takeIf { year -> year > 0 } } ?: 0,
                    tracks = ordered,
                )
            }
            .groupBy { it.key }.map { (_, same) ->
                if (same.size == 1) same[0] else same[0].copy(tracks = same.flatMap { it.tracks }.sortedWith(AlbumOrder))
            }
            .sortedWith(compareBy<com.olbyine.music.data.Album> { it.title == "未知专辑" }.thenBy { SortKeys.of(it.title) })

    /**
     * 同名专辑的歌默认合并成一张；只有每首歌都明确写了专辑艺术家、且彼此既不同名又没有共同歌手时才分开
     * （例如两张不同歌手的《Greatest Hits》）。合辑、feat. 歌曲、没填专辑艺术家的歌都会并到一起。
     */
    private fun splitSameTitle(songs: List<Track>): List<List<Track>> {
        if (songs.size <= 1) return listOf(songs)
        val norm = OnlineMetadataRepository::normalize
        fun artists(track: Track) = track.artist.split(" / ", "/", "、", ";", " & ", ",", " feat. ", " ft. ").map { norm(it) }.filter(String::isNotEmpty).toSet()
        val explicit = songs.map { it.albumArtist?.takeIf(String::isNotBlank)?.let(norm) }
        if (explicit.any { it == null } || explicit.distinct().size <= 1) return listOf(songs)
        val parent = IntArray(songs.size) { it }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        val names = songs.map(::artists)
        for (i in songs.indices) for (j in i + 1 until songs.size) {
            if (explicit[i] == explicit[j] || names[i].any(names[j]::contains)) parent[find(i)] = find(j)
        }
        return songs.indices.groupBy(::find).values.map { group -> group.map(songs::get) }
    }

    private data class TransientState(
        val lyricsVisible: Boolean,
        val importing: Boolean,
        val onlineLyrics: OnlineLyricsUiState,
        val message: String?,
        val artworkColors: List<Int>,
    )

    private data class LibraryCore(
        val tracks: List<Track>,
        val streamed: List<Track>,
        val tracksById: Map<String, Track>,
        val keys: Map<String, TrackSortKeys>,
        val loaded: Boolean,
        val playlists: List<Playlist>,
        val player: PlaybackState,
        val usb: UsbBitPerfectState,
        val settings: UserSettings,
    )

    private data class IndexedTracks(
        val tracks: List<Track>,
        val streamed: List<Track>,
        val byId: Map<String, Track>,
        val keys: Map<String, TrackSortKeys>,
        val loaded: Boolean,
    )

    private data class LibrarySelection(
        val view: LibraryViewMode,
        val sort: LibrarySortMode,
        val folder: String?,
        val playlist: String?,
        val desc: Boolean,
        val custom: Boolean = false,
    )

    private data class SortSelection(
        val sort: LibrarySortMode,
        val folder: String?,
        val playlist: String?,
        val desc: Boolean,
    )

    private data class ArtworkRequest(
        val trackId: String,
        val coverPath: String?,
    )

    private fun String.displaySource(): String = when (this) {
        "lrclib" -> "LRCLIB"
        "netease" -> "网易云"
        "qqmusic" -> "QQ 音乐"
        "kugou" -> "酷狗"
        "amll-ttml" -> "AMLL"
        "applemusic" -> "Apple Music"
        "meting" -> "Meting"
        "wwoyun" -> "Wwoyun"
        "lrcapi" -> "LrcApi"
        else -> this
    }

    private companion object {
        /** 打字时等停一下再搜，不用每个字都去问一遍各个平台 */
        const val LX_SEARCH_DEBOUNCE_MS = 250L
        const val KEY_MEDIA_ID = "media_id"
        const val KEY_POSITION = "position"
        const val AUTO_SCAN_DELAY_MS = 1_500L
        const val KEY_QUEUE = "queue"
    const val KEY_QUEUE_JSON = "queue_json"
    const val KEY_ORIGIN_KIND = "origin_kind"
    const val KEY_ORIGIN_ID = "origin_id"
    const val KEY_ORIGIN_TITLE = "origin_title"
    const val KEY_ORIGIN_COVER = "origin_cover"
    const val KEY_RESUME_POINTS = "resume_points"
    const val KEY_ACTIVE_COLLECTION = "active_collection"
    const val KEY_ACTIVE_QUEUE = "active_queue_ids"
    const val KEY_ACTIVE_SONG_MAP = "active_song_map"
        const val KEY_VIEW_MODE = "view_mode"
        const val KEY_SORT_MODE = "sort_mode"
        const val KEY_SORT_DESC = "sort_desc"
        const val KEY_SORT_CUSTOM = "sort_custom"
        const val NOT_FOUND_RETRY_MS = 6 * 60 * 60_000L
        const val UPSTREAM_RETRY_MS = 30 * 60_000L
        const val AUTOMATIC_LYRICS_START_DELAY_MS = 2_000L
        const val AUTOMATIC_LYRICS_INTERVAL_MS = 1_500L
        const val MAX_FONT_BYTES = 256L * 1024 * 1024
        val TTML_ROOT = Regex("<(?:\\w+:)?tt(?:\\s|>)", RegexOption.IGNORE_CASE)
    }
}
