package com.olbyine.music.tv

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.data.LyricsCandidate
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.LyricsMatchStatus
import com.olbyine.music.data.LyricsMatcher
import com.olbyine.music.data.LyricsSearchSource
import com.olbyine.music.data.NeteaseArtist
import com.olbyine.music.data.NeteaseArtistHome
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.NeteaseComment
import com.olbyine.music.data.NeteaseComments
import com.olbyine.music.data.neteaseSongIdOf
import com.olbyine.music.data.NeteaseAccount
import com.olbyine.music.data.NeteaseCollectionKind
import com.olbyine.music.data.NeteasePlaylistSummary
import com.olbyine.music.data.NeteaseSearchResult
import com.olbyine.music.data.NeteaseSong
import com.olbyine.music.data.Playlist
import com.olbyine.music.data.QrLoginState
import com.olbyine.music.data.Track
import com.olbyine.music.data.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 正在播放的歌（只含不常变的信息；播放进度由播放页自己逐帧读取）。 */
data class TvNow(
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artwork: String? = null,
    val fromPhone: Boolean = false,
    val phone: String? = null,
    val track: Track? = null,
) {
    val active: Boolean get() = mediaId != null && title.isNotBlank()
}

data class TvHome(
    val account: NeteaseAccount? = null,
    val daily: List<NeteaseSong> = emptyList(),
    val recommended: List<NeteasePlaylistSummary> = emptyList(),
    val mine: List<NeteasePlaylistSummary> = emptyList(),
    val charts: List<NeteasePlaylistSummary> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class TvSearch(
    val query: String = "",
    val hot: List<String> = emptyList(),
    val result: NeteaseSearchResult? = null,
    val artists: List<NeteaseArtist> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** 歌词匹配面板的状态，和手机端的流程一致：改搜索词、换来源、选一个结果应用。 */
data class TvLyricsMatch(
    val trackId: String,
    val title: String,
    val artist: String,
    val source: LyricsSearchSource = LyricsSearchSource.ALL,
    val searching: Boolean = false,
    val downloading: Boolean = false,
    val candidates: List<LyricsCandidate> = emptyList(),
    val message: String? = null,
)

data class TvLogin(val qr: String? = null, val state: QrLoginState? = null, val message: String? = null)

/**
 * 电视版自己的数据层。不经过手机界面的 MainViewModel：
 * 那边为手机界面做了大量合并计算，状态一变整屏都要重算，电视芯片扛不住。
 * 这里直接用播放服务、曲库、网易云接口，每个页面只订阅自己需要的那一小块。
 */
class TvStore(application: Application) : AndroidViewModel(application) {
    private val app = application as OlbyineApplication
    private val netease get() = app.netease
    val playback get() = app.playback
    val receiver get() = app.tvReceiver
    private val lyricsHub get() = app.lyricsHub

    val tracks: StateFlow<List<Track>> = app.musicLibrary.tracks
    val playlists: StateFlow<List<Playlist>> = app.musicLibrary.playlists
    val settings: StateFlow<UserSettings> = app.settings.settings
    private val prefsStore = TvPrefsStore.get(application)
    val prefs: StateFlow<TvPrefs> = prefsStore.state
    fun updatePrefs(change: (TvPrefs) -> TvPrefs) = prefsStore.update(change)

    /** 点播过的网易云歌曲原始信息（含歌手编号、专辑编号），评论和艺人页要用。 */
    private val neteaseSongs = HashMap<Long, NeteaseSong>()

    /** 电视上点播过的在线歌曲，用来把播放队列里的编号还原成歌名和封面。 */
    private val registry = MutableStateFlow<Map<String, Track>>(emptyMap())

    private val libraryIndex = tracks.map { list -> list.associateBy(Track::id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private data class Head(val id: String?, val title: String?, val artist: String?, val album: String?, val artwork: String?)

    val now: StateFlow<TvNow> = combine(
        playback.state.map { Head(it.currentMediaId, it.currentTitle, it.currentArtist, it.currentAlbum, it.currentArtwork) }.distinctUntilChanged(),
        receiver.state.map { Triple(it.key, it.phone, listOf(it.title, it.artist, it.album, it.artwork.orEmpty())) }.distinctUntilChanged(),
        libraryIndex,
        registry,
    ) { head, link, library, known ->
        val (key, phone, meta) = link
        val fromPhone = head.id != null && key != null && head.id == "tv:$key"
        if (fromPhone) {
            TvNow(head.id, meta[0], meta[1], meta[2], meta[3].ifBlank { null }, true, phone)
        } else {
            val track = head.id?.let { known[it] ?: library[it] }
            TvNow(
                mediaId = head.id,
                title = head.title.orEmpty().ifBlank { track?.title.orEmpty() },
                artist = head.artist.orEmpty().ifBlank { track?.artist.orEmpty() },
                album = head.album.orEmpty().ifBlank { track?.album.orEmpty() },
                artwork = head.artwork ?: track?.artworkUrl ?: track?.coverPath,
                fromPhone = false,
                phone = phone,
                track = track,
            )
        }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, TvNow())

    val queue: StateFlow<List<Track>> = combine(
        playback.state.map { it.queueIds }.distinctUntilChanged(),
        libraryIndex,
        registry,
    ) { ids, library, known -> ids.mapNotNull { known[it] ?: library[it] } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 当前歌的歌词：手机投过来的用手机发的，本机播放的走歌词中心。 */
    val lyrics: StateFlow<LyricsDocument> = combine(now, lyricsHub.document, receiver.state.map { it.lyrics }.distinctUntilChanged()) { current, hub, phone ->
        when {
            current.fromPhone -> phone
            hub.trackId == current.mediaId -> hub
            else -> LyricsDocument.Empty
        }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, LyricsDocument.Empty)

    private val _home = MutableStateFlow(TvHome(account = app.netease.account.value))
    val home: StateFlow<TvHome> = _home
    private val _search = MutableStateFlow(TvSearch())
    val search: StateFlow<TvSearch> = _search
    private var searchJob: Job? = null
    private val _login = MutableStateFlow<TvLogin?>(null)
    val login: StateFlow<TvLogin?> = _login
    private var loginJob: Job? = null
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast

    init {
        viewModelScope.launch {
            now.map { if (it.fromPhone) null else it.mediaId }.distinctUntilChanged().collect { lyricsHub.setCurrent(it) }
        }
        viewModelScope.launch {
            netease.account.distinctUntilChangedBy { it?.userId }.collectLatest { loadHome(it) }
        }
        viewModelScope.launch {
            val hot = runCatching { netease.hotSearches() }.getOrDefault(emptyList())
            _search.update { it.copy(hot = hot.take(16)) }
        }
        viewModelScope.launch {
            receiver.state.map { it.message }.distinctUntilChanged().collect { message -> if (message != null) _toast.value = message }
        }
    }

    fun consumeToast() { _toast.value = null }

    // ------------------------------------------------------------ 播放

    fun playTracks(list: List<Track>, index: Int, shuffle: Boolean = false) {
        if (list.isEmpty()) return
        val queue = if (shuffle) list.shuffled() else list
        val online = queue.filter(Track::isOnline)
        if (online.isNotEmpty()) registry.update { it + online.associateBy(Track::id) }
        playback.playQueue(queue, if (shuffle) 0 else index.coerceIn(0, queue.lastIndex))
    }

    fun playNetease(songs: List<NeteaseSong>, index: Int, shuffle: Boolean = false): Boolean {
        if (!settings.value.neteaseOnline) {
            _toast.value = "在线播放已关闭，可以在「设置」里打开"
            return false
        }
        val chosen = songs.getOrNull(index)
        val playable = songs.filterNot { it.unavailable }
        if (playable.isEmpty() || (chosen != null && chosen.unavailable && !shuffle)) {
            _toast.value = "这首歌曲暂时无法播放"
            return false
        }
        val start = chosen?.let { song -> playable.indexOfFirst { it.id == song.id } }?.takeIf { it >= 0 } ?: 0
        synchronized(neteaseSongs) { playable.forEach { neteaseSongs[it.id] = it } }
        playTracks(playable.map { it.toTrack() }, start, shuffle)
        return true
    }

    fun toggle() = receiver.remote("toggle")
    fun next() = receiver.remote("next")
    fun previous() = receiver.remote("previous")
    fun seekTo(position: Long) {
        if (now.value.fromPhone) receiver.remote("seekBy", position - playback.state.value.estimatedPosition())
        else playback.seekTo(position)
    }
    fun toggleShuffle() = playback.toggleShuffle()
    fun cycleRepeat() = playback.cycleRepeatMode()
    fun playQueueIndex(index: Int) = playback.playQueueIndex(index)

    // ------------------------------------------------------------ 设置

    fun setNeteaseOnline(value: Boolean) = app.settings.setNeteaseOnline(value)
    fun setLyricTranslation(value: Boolean) = app.settings.setLyricTranslation(value)
    fun setLyricRomanization(value: Boolean) = app.settings.setLyricRomanization(value)
    fun setNeteaseQuality(value: String) {
        app.settings.setNeteaseQualityWifi(value)
        app.settings.setNeteaseQualityMobile(value)
    }
    val neteaseQualities: List<Pair<String, String>> get() = NeteaseClient.QUALITIES

    private val artCache get() = File(app.cacheDir, "tv-art")
    suspend fun imageCacheBytes(): Long = withContext(Dispatchers.IO) { artCache.listFiles()?.sumOf { it.length() } ?: 0L }
    suspend fun clearImageCache() = withContext(Dispatchers.IO) { artCache.listFiles()?.forEach { it.delete() } }

    // ------------------------------------------------------------ 当前歌对应的网易云歌曲

    /**
     * 当前播放的歌在网易云上的那一首：网易云歌直接用编号，本地歌和手机投过来的按歌名、歌手搜一首。
     * 评论和艺人主页都靠它。
     */
    suspend fun currentNeteaseSong(): NeteaseSong? {
        val current = now.value
        val id = neteaseSongIdOf(current.mediaId, current.track?.uri)
        if (id != null) {
            synchronized(neteaseSongs) { neteaseSongs[id] }?.takeIf { it.artistIds.isNotEmpty() }?.let { return it }
            return runCatching { netease.song(id) }.getOrNull()
                ?: NeteaseSong(id, current.title, listOf(current.artist), current.album, 0L, null, false)
        }
        if (current.title.isBlank()) return null
        val firstArtist = current.artist.split(" / ", "/", "、", ";", "&", ",").first().trim()
        val query = listOf(current.title, firstArtist).filter { it.isNotBlank() && it != "未知艺术家" }.joinToString(" ")
        return runCatching { netease.search(query, 1).songs }.getOrDefault(emptyList()).let { songs ->
            songs.firstOrNull { it.title.equals(current.title, ignoreCase = true) } ?: songs.firstOrNull()
        }
    }

    suspend fun comments(songId: Long, offset: Int = 0, before: Long = 0): NeteaseComments = netease.comments(songId, offset, before)
    suspend fun replies(songId: Long, parentId: Long): List<NeteaseComment> = netease.commentReplies(songId, parentId).first

    suspend fun artistHome(id: Long): NeteaseArtistHome = netease.artistHome(id)
    suspend fun artistTopSongs(id: Long): List<NeteaseSong> = netease.artistTopSongs(id)
    suspend fun artistAlbums(id: Long): List<NeteasePlaylistSummary> = netease.artistAlbums(id)
    suspend fun findArtist(name: String): NeteaseArtist? = netease.findArtist(name)

    // ------------------------------------------------------------ 歌词匹配（照搬手机端流程）

    private val _lyricsMatch = MutableStateFlow<TvLyricsMatch?>(null)
    val lyricsMatch: StateFlow<TvLyricsMatch?> = _lyricsMatch
    private var matchJob: Job? = null
    private var matchTrack: Track? = null

    /** 打开歌词匹配；返回 false 表示这首歌不能在电视上匹配（比如手机投过来的）。 */
    fun openLyricsMatch(): Boolean {
        val current = now.value
        if (current.fromPhone) {
            _toast.value = "投屏的歌词由手机提供，请在手机上匹配歌词"
            return false
        }
        val track = current.track ?: run {
            _toast.value = "现在没有在播放的歌曲"
            return false
        }
        matchTrack = track
        val query = LyricsMatcher.prepare(track)
        searchLyrics(TvLyricsMatch(track.id, query.title, query.artist))
        return true
    }

    fun lyricsMatchSource(source: LyricsSearchSource) {
        val current = _lyricsMatch.value ?: return
        if (current.source != source) searchLyrics(current.copy(source = source))
    }

    fun lyricsMatchQuery(title: String, artist: String) {
        val current = _lyricsMatch.value ?: return
        searchLyrics(current.copy(title = title.trim(), artist = artist.trim()))
    }

    fun retryLyricsMatch() { _lyricsMatch.value?.let(::searchLyrics) }

    private fun searchLyrics(request: TvLyricsMatch) {
        val track = matchTrack ?: return
        matchJob?.cancel()
        if (request.title.isBlank()) {
            _lyricsMatch.value = request.copy(searching = false, downloading = false, candidates = emptyList(), message = "请输入歌曲名后搜索")
            return
        }
        _lyricsMatch.value = request.copy(searching = true, downloading = false, candidates = emptyList(), message = null)
        matchJob = viewModelScope.launch {
            try {
                val result = app.onlineLyrics.match(
                    track = track,
                    includeCandidates = true,
                    forceSearch = true,
                    source = request.source,
                    searchTitle = request.title,
                    searchArtist = request.artist,
                )
                val choices = (listOfNotNull(result.selected) + result.candidates).distinctBy(LyricsCandidate::id)
                val message = when {
                    choices.isNotEmpty() -> null
                    result.status == LyricsMatchStatus.UPSTREAM_ERROR -> "歌词服务暂时不可用，请检查网络后重试"
                    request.source == LyricsSearchSource.APPLE_MUSIC && !app.appleMusic.settings.value.hasUserToken ->
                        "Apple Music 需要先在手机上填写 media-user-token"
                    else -> "${lyricsSourceName(request.source)}没有找到结果，可以修改歌名或换一个来源"
                }
                _lyricsMatch.value = request.copy(searching = false, candidates = choices, message = message)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _lyricsMatch.value = request.copy(searching = false, message = "搜索失败：${error.message ?: "网络错误"}")
            }
        }
    }

    fun applyLyrics(candidate: LyricsCandidate) {
        val current = _lyricsMatch.value ?: return
        if (current.searching || current.downloading) return
        matchJob?.cancel()
        _lyricsMatch.value = current.copy(downloading = true, message = "正在下载歌词…")
        matchJob = viewModelScope.launch {
            try {
                val resolved = if (candidate.source == "amll-ttml" && candidate.wordLyrics.isBlank()) {
                    app.onlineLyrics.downloadAmllCandidate(candidate)
                } else candidate
                if (tracks.value.any { it.id == current.trackId }) app.musicLibrary.storeLyrics(current.trackId, resolved.toStoredLyrics())
                else lyricsHub.setOverride(current.trackId, resolved.toStoredLyrics())
                _lyricsMatch.value = null
                _toast.value = "已使用${lyricsProviderName(candidate.source)}的歌词"
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _lyricsMatch.value = current.copy(downloading = false, message = "歌词下载失败：${error.message ?: "网络错误"}，可以重试或选其他结果")
            }
        }
    }

    fun closeLyricsMatch() {
        matchJob?.cancel()
        _lyricsMatch.value = null
    }

    // ------------------------------------------------------------ 网易云

    fun refreshHome() {
        viewModelScope.launch { loadHome(netease.account.value) }
    }

    private suspend fun loadHome(account: NeteaseAccount?) {
        _home.update { it.copy(account = account, loading = true, error = null) }
        try {
            val charts = viewModelScope.async { runCatching { netease.charts() }.getOrDefault(emptyList()) }
            if (account == null) {
                _home.value = TvHome(charts = charts.await())
                return
            }
            val daily = viewModelScope.async { runCatching { netease.dailySongs() }.getOrDefault(emptyList()) }
            val recommended = viewModelScope.async { runCatching { netease.recommendedPlaylists() }.getOrDefault(emptyList()) }
            val mine = viewModelScope.async { runCatching { netease.userPlaylists(account.userId) }.getOrDefault(emptyList()) }
            _home.value = TvHome(account, daily.await(), recommended.await(), mine.await(), charts.await())
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            _home.update { it.copy(loading = false, error = error.message ?: "网络错误") }
        }
    }

    suspend fun songsOf(item: NeteasePlaylistSummary): List<NeteaseSong> = when (item.kind) {
        NeteaseCollectionKind.ALBUM -> netease.albumSongs(item.id)
        NeteaseCollectionKind.ARTIST -> netease.artistTopSongs(item.id)
        NeteaseCollectionKind.DAILY -> _home.value.daily.ifEmpty { netease.dailySongs() }
        else -> netease.playlistSongs(item.id)
    }

    fun search(query: String) {
        val text = query.trim()
        _search.update { it.copy(query = text, loading = text.isNotEmpty(), error = null, result = if (text.isEmpty()) null else it.result) }
        searchJob?.cancel()
        if (text.isEmpty()) return
        searchJob = viewModelScope.launch {
            try {
                val songs = async { netease.search(text, 1) }
                val playlists = async { runCatching { netease.search(text, 1000).playlists }.getOrDefault(emptyList()) }
                val albums = async { runCatching { netease.search(text, 10).albums }.getOrDefault(emptyList()) }
                val artists = async { runCatching { netease.search(text, 100).artists }.getOrDefault(emptyList()) }
                _search.update {
                    it.copy(
                        loading = false,
                        result = NeteaseSearchResult(songs = songs.await().songs, playlists = playlists.await(), albums = albums.await()),
                        artists = artists.await(),
                    )
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _search.update { it.copy(loading = false, error = error.message ?: "搜索失败") }
            }
        }
    }

    /** 扫码登录：电脑端身份申请二维码，每 2 秒查一次状态。 */
    fun startLogin() {
        loginJob?.cancel()
        _login.value = TvLogin()
        loginJob = viewModelScope.launch {
            try {
                val key = netease.qrKey()
                _login.value = TvLogin(qr = netease.qrContent(key), state = QrLoginState.WAITING)
                while (true) {
                    delay(2_000)
                    val status = netease.qrStatus(key)
                    _login.update { it?.copy(state = status.state, message = status.message) }
                    if (status.state == QrLoginState.CONFIRMED || status.state == QrLoginState.EXPIRED || status.state == QrLoginState.ERROR) break
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _login.value = TvLogin(state = QrLoginState.ERROR, message = error.message ?: "网络错误")
            }
        }
    }

    fun stopLogin() {
        loginJob?.cancel()
        loginJob = null
        _login.value = null
    }

    fun signOut() {
        netease.signOut()
    }
}

internal fun lyricsSourceName(source: LyricsSearchSource): String = when (source) {
    LyricsSearchSource.ALL -> "全部来源"
    LyricsSearchSource.QQ_MUSIC -> "QQ 音乐"
    LyricsSearchSource.NETEASE -> "网易云"
    LyricsSearchSource.KUGOU -> "酷狗"
    LyricsSearchSource.APPLE_MUSIC -> "Apple Music"
    LyricsSearchSource.AMLL -> "AMLL 歌词库"
    LyricsSearchSource.UNILYRIC -> "UniLyric"
}

internal fun lyricsProviderName(source: String): String = when (source) {
    "lrclib" -> "LRCLIB"
    "netease" -> "网易云"
    "qqmusic" -> "QQ 音乐"
    "kugou" -> "酷狗"
    "amll-ttml" -> "AMLL"
    "applemusic" -> "Apple Music"
    "meting" -> "Meting"
    "wwoyun" -> "Wwoyun"
    "lrcapi" -> "LrcApi"
    else -> source
}
