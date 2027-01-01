package com.olbyine.music

import android.app.Application
import com.olbyine.music.data.AppleMusicClient
import com.olbyine.music.data.MusicLibraryRepository
import com.olbyine.music.data.OnlineLyricsRepository
import com.olbyine.music.data.OnlineMetadataRepository
import com.olbyine.music.data.SettingsRepository
import com.olbyine.music.data.SpotifyRepository
import com.olbyine.music.playback.PlaybackConnection
import com.olbyine.music.diagnostics.DiagnosticEvent
import com.olbyine.music.diagnostics.DiagnosticLogs
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class OlbyineApplication : Application() {
    companion object {
        var artworkCacheDir: java.io.File? = null
            private set
        @Volatile
        var instance: OlbyineApplication? = null
            private set
    }

    lateinit var musicLibrary: MusicLibraryRepository
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var appleMusic: AppleMusicClient
        private set
    /** 艺人 logo（Apple Music / TheAudioDB），艺人主页用。 */
    val artistBrands by lazy { com.olbyine.music.data.ArtistBrandRepository(this, appleMusic) }
    lateinit var onlineLyrics: OnlineLyricsRepository
        private set
    lateinit var playback: PlaybackConnection
        private set
    lateinit var onlineMetadata: OnlineMetadataRepository
        private set
    lateinit var netease: com.olbyine.music.data.NeteaseClient
        private set
    lateinit var lyricsHub: com.olbyine.music.data.LyricsHub
        private set
    val soundCloud: com.olbyine.music.data.SoundCloudClient by lazy { com.olbyine.music.data.SoundCloudClient(this) }
    val navidrome: com.olbyine.music.data.NavidromeClient by lazy { com.olbyine.music.data.NavidromeClient(this) }
    lateinit var webDav: com.olbyine.music.data.WebDavRepository
        private set
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    val spotify: SpotifyRepository by lazy { SpotifyRepository(this) }
    val updateChecker by lazy { com.olbyine.music.data.UpdateChecker() }
    val neteaseDownloader by lazy { com.olbyine.music.data.NeteaseDownloader(this, downloadLocation) }
    val downloadLocation by lazy { com.olbyine.music.data.DownloadLocation(this) }
    val downloadRecords by lazy { com.olbyine.music.data.DownloadRecords(this) }
    val downloadNotifier by lazy { com.olbyine.music.data.DownloadNotifier(this) }
    val backup by lazy { com.olbyine.music.data.BackupRepository(this) }
    val kuwo: com.olbyine.music.data.KuwoClient by lazy { com.olbyine.music.data.KuwoClient(this) }
    val listenTogether: com.olbyine.music.data.ListenTogetherController by lazy { com.olbyine.music.data.ListenTogetherController(this, netease, playback, appScope) }
    val tvLink: com.olbyine.music.link.TvLinkController by lazy { com.olbyine.music.link.TvLinkController(this, playback, musicLibrary, lyricsHub, appScope) }
    val tvReceiver: com.olbyine.music.link.TvReceiver by lazy { com.olbyine.music.link.TvReceiver(this, playback, appScope) }
    val lxScripts by lazy { com.olbyine.music.data.LxScriptStore(this) }
    val lxPlaylists by lazy { com.olbyine.music.data.LxPlaylistStore(this) }
    val lxHttp by lazy { com.olbyine.music.data.LxHttp(this) }
    val lxRunner by lazy { com.olbyine.music.data.LxScriptRunner(this) }
    val lxUrls by lazy { com.olbyine.music.data.LxUrlResolver(this) }
    val lxOthers by lazy { com.olbyine.music.data.LxOtherSources() }
    val lxSearch by lazy { com.olbyine.music.data.LxSourceSearch(kuwo, netease, lxOthers) }

    @get:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val motionCache: androidx.media3.datasource.cache.SimpleCache by lazy {
        androidx.media3.datasource.cache.SimpleCache(
            java.io.File(cacheDir, "motion"),
            com.olbyine.music.data.CacheLimit.motionEvictor,
            androidx.media3.database.StandaloneDatabaseProvider(this),
        )
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.olbyine.music.data.LocalNetwork.attach(this)
        artworkCacheDir = java.io.File(cacheDir, "remote-art").apply { mkdirs() }
        if (Application.getProcessName() != packageName) return
        musicLibrary = MusicLibraryRepository(this)
        settings = SettingsRepository(this)
        com.olbyine.music.data.NetworkState.start(this)
        appleMusic = AppleMusicClient(this)
        onlineLyrics = OnlineLyricsRepository(appleMusic)
        playback = PlaybackConnection(this)
        onlineMetadata = OnlineMetadataRepository(this, appleMusic)
        netease = com.olbyine.music.data.NeteaseClient(this)
        lyricsHub = com.olbyine.music.data.LyricsHub(musicLibrary, netease, kuwo, onlineLyrics, appScope)
        webDav = com.olbyine.music.data.WebDavRepository(this)
        com.olbyine.music.data.RemoteCovers.attach(this, webDav)
        com.olbyine.music.data.CacheLimit.attach(cacheDir, settings.settings.value.cacheLimitMb, appScope) { motionCache.cacheSpace }
        listenTogether
        musicLibrary.remoteHeaders = webDav::headersFor
        appScope.launch { runCatching { musicLibrary.dropStoredCovers() } }
        appScope.launch { runCatching { musicLibrary.recoverSourceEdits() } }
        // Root 加过 ColorOS 媒体白名单的：云控覆盖掉了就补回去
        appScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.olbyine.music.playback.ColorOsMediaWhitelist.keepAlive(this@OlbyineApplication) } }
        com.olbyine.music.playback.usb.UsbAudioDriver.init(this)
        DiagnosticLogs.initialize(this)
        appScope.launch {
            playback.state.map { it.connected }.distinctUntilChanged().collect {
                DiagnosticLogs.record(DiagnosticEvent.PLAYBACK_CONNECTED, if (it) 1 else 0)
            }
        }
        appScope.launch {
            playback.state.map { it.playbackState to it.isPlaying }.distinctUntilChanged().collect { (state, playing) ->
                DiagnosticLogs.record(DiagnosticEvent.PLAYBACK_STATE, state, if (playing) 1 else 0)
            }
        }
        appScope.launch {
            com.olbyine.music.playback.usb.UsbAudioDriver.state.map { it.status }.distinctUntilChanged().collect {
                DiagnosticLogs.record(DiagnosticEvent.USB_DRIVER_STATE, it.ordinal)
            }
        }
        appScope.launch {
            playback.usbBitPerfectState.map { it.status }.distinctUntilChanged().collect {
                DiagnosticLogs.record(DiagnosticEvent.USB_SYSTEM_STATE, it.ordinal)
            }
        }
    }
}
