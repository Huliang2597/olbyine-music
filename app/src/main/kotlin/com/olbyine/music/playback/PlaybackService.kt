package com.olbyine.music.playback

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.data.SettingsRepository
import com.olbyine.music.playback.usb.UsbAudioDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.nift4.alacdecoder.AlacRenderer
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import com.olbyine.music.diagnostics.VerboseLog

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var usbBitPerfectAudio: UsbBitPerfectAudio? = null
    private var exoPlayer: ExoPlayer? = null
    private var sessionPlayer: DacVolumePlayer? = null
    private var floatOutput = false
    private var audioFocusHandled = true
    private var usbMode = false
    private var builtUsbReady = false
    private var rebuildPending = false
    private var pendingSwitch = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var recovery: PlaybackRecovery? = null
    private val preferences: SharedPreferences by lazy { getSharedPreferences("native_settings", Context.MODE_PRIVATE) }
    private val app: OlbyineApplication get() = application as OlbyineApplication
    private lateinit var notificationProvider: LyricNotificationProvider

    /** 静音开关变了：播放器音量原样再设一遍，输出端那道闸才会按新状态生效。 */
    private val muteListener: () -> Unit = {
        handler.post {
            exoPlayer?.let { player ->
                val volume = player.volume
                player.volume = if (volume > .5f) volume - .01f else volume + .01f
                player.volume = volume
            }
        }
    }
    private var lyricOutputs: LyricOutputs? = null
    private var transitions: TransitionController? = null
    private var lockCard: LockCardLink? = null
    private var mediaForeground = false
    private val playCounter = PlayCounter()

    private val favoriteCommand = SessionCommand(ACTION_FAVORITE, Bundle.EMPTY)
    private val lyricCommand = SessionCommand(ACTION_DESKTOP_LYRIC, Bundle.EMPTY)
    private val shuffleOrderCommand = SessionCommand(ACTION_SHUFFLE_ORDER, Bundle.EMPTY)

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands())
                .setAvailablePlayerCommands(controllerCommands(session, controller))
                .build()
        }

        override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
            if (ListenTogetherSessionPolicy.blocksCommand(
                    app.listenTogether.state.value.room != null,
                    isInternalController(session, controller),
                    playerCommand,
                )) return SessionResult.RESULT_ERROR_NOT_SUPPORTED
            return SessionResult.RESULT_SUCCESS
        }

        /** 只接线控、蓝牙这些系统转来的中键；通知和本应用自己的按钮不走连击 */
        @OptIn(UnstableApi::class)
        override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: android.content.Intent): Boolean {
            val event = androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
                ?: return false
            if (controllerInfo.controllerVersion != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION) return false
            val down = event.action == android.view.KeyEvent.ACTION_DOWN
            if (event.keyCode != android.view.KeyEvent.KEYCODE_HEADSETHOOK && event.keyCode != android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                if (down) headsetClicks.flush()
                return false
            }
            if (down) if (event.repeatCount == 0) headsetClicks.press() else headsetClicks.flush()
            return true
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_FAVORITE -> {
                    toggleFavorite()
                }
                ACTION_DESKTOP_LYRIC -> app.settings.setFloatingLyrics(!app.settings.settings.value.floatingLyrics)
                ACTION_SHUFFLE_ORDER -> applyShuffleOrder(exoPlayer, args.getIntArray(EXTRA_SHUFFLE_ORDER))
                else -> return super.onCustomCommand(session, controller, customCommand, args)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun sessionCommands() = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
        .addSessionCommands(listOf(favoriteCommand, lyricCommand, shuffleOrderCommand))
        .build()

    /** 固定随机顺序：之后「下一首」严格按这份顺序走，不会每次临时随机。 */
    @OptIn(UnstableApi::class)
    private fun applyShuffleOrder(player: ExoPlayer?, order: IntArray?) {
        if (player == null || order == null || order.size != player.mediaItemCount || order.isEmpty()) return
        if (order.sorted() != order.indices.toList()) return
        player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
    }

    private fun isInternalController(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        ListenTogetherSessionPolicy.isInternalController(
            controller.packageName == packageName,
            controller.uid == android.os.Process.myUid(),
            controller.connectionHints.getBoolean(ListenTogetherSessionPolicy.INTERNAL_CONTROLLER_HINT, false),
            session.isMediaNotificationController(controller),
        )

    private fun controllerCommands(session: MediaSession, controller: MediaSession.ControllerInfo): Player.Commands =
        ListenTogetherSessionPolicy.availableCommands(
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            app.listenTogether.state.value.room != null,
            isInternalController(session, controller),
        ).let { commands ->
            // 系统看到的媒体信息跟着通知控制器走。歌词顶替歌名时不再附带整条播放列表：
            // 蓝牙发现列表里的歌名和正在显示的对不上，会把每一句都压两秒才发给车机
            if (session.isMediaNotificationController(controller) && lyricsReplaceMetadata(app.settings.settings.value)) {
                commands.buildUpon().remove(Player.COMMAND_GET_TIMELINE).build()
            } else commands
        }

    private fun lyricsReplaceMetadata(settings: com.olbyine.music.data.UserSettings): Boolean =
        settings.bluetoothLyrics || settings.notificationLyrics

    private fun refreshListenTogetherCommands() {
        val session = mediaSession ?: return
        session.connectedControllers.forEach { controller ->
            session.setAvailableCommands(controller, sessionCommands(), controllerCommands(session, controller))
        }
        FloatingLyrics.active?.refreshControls()
        triggerNotificationUpdate()
    }

    private fun isFavorite(): Boolean {
        val item = exoPlayer?.currentMediaItem
        val id = item?.mediaId
        val link = item?.localConfiguration?.uri?.toString()
        val neteaseId = com.olbyine.music.data.neteaseSongIdOf(id, link)
        val track = id?.let { tid ->
            app.musicLibrary.tracks.value.firstOrNull { it.id == tid }
                ?: app.musicLibrary.streamedTracks.value.firstOrNull { it.id == tid }
        }
        val lxFavoriteId = com.olbyine.music.data.LxTrackRouting.favoriteId(id, link)
        return when {
            lxFavoriteId != null -> lxFavoriteId in app.lxPlaylists.favoriteIds()
            neteaseId != null -> neteaseId in app.netease.likedNow()
            else -> track?.favorite == true
        }
    }

    private fun trackButtons(): List<CommandButton> {
        val favorite = isFavorite()
        val lyric = app.settings.settings.value.floatingLyrics
        return listOf(
            CommandButton.Builder()
                .setDisplayName("收藏")
                .setCustomIconResId(
                    if (favorite) com.olbyine.music.R.drawable.ic_notif_fav_on else com.olbyine.music.R.drawable.ic_notif_fav_off,
                )
                .setSessionCommand(favoriteCommand)
                .build(),
            CommandButton.Builder()
                .setDisplayName("桌面歌词")
                .setCustomIconResId(
                    if (lyric) com.olbyine.music.R.drawable.ic_notif_lyric_on else com.olbyine.music.R.drawable.ic_notif_lyric_off,
                )
                .setSessionCommand(lyricCommand)
                .build(),
        )
    }

    private fun refreshTrackButtons() {
        mediaSession?.setCustomLayout(trackButtons())
        lockCard?.refreshFavorite()
    }

    private fun toggleFavorite() {
        val item = exoPlayer?.currentMediaItem
        val id = item?.mediaId
        val link = item?.localConfiguration?.uri?.toString()
        val neteaseId = com.olbyine.music.data.neteaseSongIdOf(id, link)
        val track = id?.let { tid ->
            app.musicLibrary.tracks.value.firstOrNull { it.id == tid }
                ?: app.musicLibrary.streamedTracks.value.firstOrNull { it.id == tid }
        }
        val media = item?.mediaMetadata
        val lxFavoriteId = com.olbyine.music.data.LxTrackRouting.favoriteId(id, link)
        scope.launch {
            runCatching {
                when {
                    lxFavoriteId != null -> {
                        val songId = if (lxFavoriteId < 0L) -lxFavoriteId else lxFavoriteId
                        val source = if (lxFavoriteId < 0L) "wy" else com.olbyine.music.data.LxSongRef.sourceOf(songId)
                        val extras = media?.extras
                        val title = extras?.getString(com.olbyine.music.playback.LyricNotificationProvider.EXTRA_TITLE)
                            ?: media?.title?.toString().orEmpty()
                        val artist = extras?.getString(com.olbyine.music.playback.LyricNotificationProvider.EXTRA_ARTIST)
                            ?: media?.artist?.toString().orEmpty()
                        val existing = app.lxPlaylists.all().asSequence().flatMap { it.songs.asSequence() }.firstOrNull { it.mediaId == id }
                        val song = existing ?: com.olbyine.music.data.KuwoSong(
                            id = songId,
                            title = title.ifBlank { "未知歌曲" },
                            artist = artist,
                            album = "",
                            durationMs = media?.durationMs ?: 0L,
                            coverUrl = if (source == "kw") runCatching { app.kuwo.coverFor(songId, title, artist) }.getOrNull() else media?.artworkUri?.toString(),
                            source = source,
                            extra = com.olbyine.music.data.LxSongRef.extraOf(link),
                        )
                        app.lxPlaylists.toggleFavorite(song)
                    }
                    neteaseId != null -> app.netease.setLiked(neteaseId, neteaseId !in app.netease.likedNow())
                    id != null && id.startsWith("nd:") -> app.navidrome.setStarred(id.removePrefix("nd:"), !(track?.favorite ?: false))
                    id != null && track != null -> app.musicLibrary.setFavorite(id, !track.favorite)
                }
            }
            refreshTrackButtons()
        }
    }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == UsbAudioDriver.PREF_KEY || key == SettingsRepository.KEY_FLOAT_OUTPUT || key == SettingsRepository.KEY_MULTI_APP_PLAYBACK) scheduleRebuild()
    }

    private val driverListener: () -> Unit = {
        val player = exoPlayer
        if (player != null && player.mediaItemCount > 0) {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val fresh = runCatching { audioManager.generateAudioSessionId() }.getOrDefault(-1)
            if (fresh > 0) player.setAudioSessionId(fresh)
        }
        sessionPlayer?.notifyDeviceVolume()
        if (player?.playWhenReady == true) claimMediaKeys()
        if (UsbAudioDriver.enabled && UsbAudioDriver.isReady && !builtUsbReady) rebuildIfNeeded()
    }

    private fun claimMediaKeys() {
        if (UsbAudioDriver.enabled && UsbAudioDriver.isReady) com.olbyine.music.playback.usb.MediaKeyClaim.claim()
    }

    private val headsetClicks = HeadsetClicks({ task, delay -> handler.postDelayed(task, delay) }, { handler.removeCallbacks(it) }, ::onHeadsetClicks)

    @OptIn(UnstableApi::class)
    private fun onHeadsetClicks(clicks: Int) {
        val player = mediaSession?.player ?: return
        val inRoom = app.listenTogether.state.value.room != null
        when (clicks) {
            1 -> androidx.media3.common.util.Util.handlePlayPauseButtonAction(player)
            2 -> if (!ListenTogetherSessionPolicy.blocksCommand(inRoom, false, Player.COMMAND_SEEK_TO_NEXT)) {
                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                else if (player.repeatMode != Player.REPEAT_MODE_OFF) player.seekTo(0, 0L)
            }
            else -> if (!ListenTogetherSessionPolicy.blocksCommand(inRoom, false, Player.COMMAND_SEEK_TO_PREVIOUS)) {
                if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else player.seekTo(0L)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            focusResume.onPlayWhenReadyChanged(playWhenReady, reason)
            if (playWhenReady) claimMediaKeys()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            focusResume.onSuppressionChanged(playbackSuppressionReason)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED)) {
                app.lyricsHub.setCurrent(player.currentMediaItem?.mediaId)
            }
            if (events.containsAny(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                preferences.edit()
                    .putBoolean(SettingsRepository.KEY_PLAY_SHUFFLE, player.shuffleModeEnabled)
                    .putInt(SettingsRepository.KEY_PLAY_REPEAT, player.repeatMode)
                    .apply()
            }
            if (player.isPlaying && events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) lockCard?.onPlaying()
            lyricOutputs?.onPlayerChanged()
            transitions?.onPlayerChanged()
            playCounter.onPlayerChanged()
        }

        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            focusResume.onMediaItemChanged()
            // 换成另一首由 onEvents 里的 id 比较处理；id 没变（单曲循环/同一首又播一遍）在这里单独计一次
            if (mediaItem?.mediaId != null && mediaItem.mediaId == exoPlayer?.currentMediaItem?.mediaId &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            ) {
                playCounter.onPlaythroughEnded()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) playCounter.onPlaythroughEnded()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                transitions?.onDiscontinuity()
                playCounter.onSeek()
            }
            lyricOutputs?.onPlayerChanged()
        }

        override fun onPlayerError(error: PlaybackException) {
            // 只记异常类型链（不含地址和路径），下次诊断日志能看出是网络、解析还是文件问题
            VerboseLog.w("OlbyineRetry", "error ${error.errorCode} causes=" +
                generateSequence(error.cause) { it.cause }.take(5).joinToString(" <- ") { it.javaClass.simpleName })
        }
    }

    @OptIn(UnstableApi::class)
    private val focusResume = FocusResume()

    /**
     * 其他应用（看视频、听音频）抢走音频焦点后，等那边停下来自动继续播放。只在关闭「与其他应用同时播放」时生效。
     *
     * 两种被打断的方式都要管：
     * - 永久失去焦点：ExoPlayer 直接暂停（playWhenReady=false，原因是焦点丢失），系统不会把焦点“还回来”；
     * - 临时失去焦点：ExoPlayer 保持 playWhenReady=true 但静音挂起，正常情况下对方释放焦点会自动恢复，
     *   可有的视频应用关掉时不释放焦点，就会一直挂着不出声。
     * 所以每秒看一次是否还有别的应用在出声：先确认对方开始出声，再等它安静 2.5 秒就继续。
     * 对方 60 秒内一直没出声、已经过了 90 分钟、或者用户自己点了播放 / 暂停 / 切歌，就不再等。
     * 用户自己暂停的歌永远不会被这里拉起来：暂停会取消等待，而等待只在「正在播放时被打断」才开始。
     */
    private inner class FocusResume {
        private var watching = false
        /** true：临时失焦被静音挂起；false：永久失焦被暂停 */
        private var suppressed = false
        private var startedAt = 0L
        private var sawOther = false
        private var quietSince = 0L
        private val tick = Runnable { step() }

        /** 正在等待的这首，用户换歌了就不再自动续播。 */
        private var itemId: String? = null

        /** 是否由我们自己发起的暂停→播放（用来重新申请焦点），这期间的状态变化不当作用户操作 */
        private var resuming = false

        /** 上一次的 playWhenReady：区分“播放中被打断”和“本来就暂停着、又收到一次失焦” */
        private var lastPlayWhenReady = false

        fun sync(playWhenReady: Boolean) {
            lastPlayWhenReady = playWhenReady
        }

        fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val wasPlaying = lastPlayWhenReady
            lastPlayWhenReady = playWhenReady
            if (resuming) return
            // 只有“正在播放时被别的应用抢走焦点”才进入等待；用户自己暂停、点播放、切歌都会取消等待。
            // 注意：暂停后播放器仍握着音频焦点，别的应用抢走焦点时 ExoPlayer 会再报一次
            // (false, AUDIO_FOCUS_LOSS)——那是用户自己暂停的歌，不能当成被打断，否则对方放完会被自动拉起来
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && wasPlaying) {
                start(suppressed = false)
            } else {
                cancel()
            }
        }

        fun onSuppressionChanged(reason: Int) {
            if (resuming) return
            val player = exoPlayer ?: return
            if (reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS && player.playWhenReady) {
                if (!watching) start(suppressed = true)
            } else if (watching && suppressed) {
                // 焦点正常还回来了，ExoPlayer 已经自己恢复
                cancel()
            }
        }

        fun onMediaItemChanged() {
            if (watching && exoPlayer?.currentMediaItem?.mediaId != itemId) cancel()
        }

        /**
         * 除本应用外是否还有媒体声音在播放。
         * 不能只看 activePlaybackConfigurations 里有没有媒体用途的播放器：那个列表连已暂停的播放器
         * （包括我们自己暂停着的这个）都会列出来，会一直以为“对方还在放”而永远不续播。
         * 我们暂停或静音挂起时自己的音轨不在出声，isMusicActive 为真就说明是别人在放；
         * 系统允许时再用播放器的 isActive 补充识别用游戏 / 未知用途出声的应用。
         */
        private fun othersPlaying(audio: AudioManager?): Boolean {
            audio ?: return false
            if (audio.isMusicActive) return true
            val isActive = activeMethod ?: return false
            val configs = runCatching { audio.activePlaybackConfigurations }.getOrDefault(emptyList())
            return configs.any {
                val usage = it.audioAttributes.usage
                (usage == android.media.AudioAttributes.USAGE_MEDIA || usage == android.media.AudioAttributes.USAGE_GAME ||
                    usage == android.media.AudioAttributes.USAGE_UNKNOWN) &&
                    runCatching { isActive.invoke(it) as? Boolean }.getOrNull() == true
            }
        }

        private val activeMethod: java.lang.reflect.Method? by lazy {
            runCatching { android.media.AudioPlaybackConfiguration::class.java.getMethod("isActive") }.getOrNull()
        }

        private fun start(suppressed: Boolean) {
            if (!handlesAudioFocus() || !app.settings.settings.value.resumeAfterOtherApp) return
            itemId = exoPlayer?.currentMediaItem?.mediaId
            this.suppressed = suppressed
            watching = true
            startedAt = android.os.SystemClock.elapsedRealtime()
            sawOther = false
            quietSince = 0L
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, 1_000L)
        }

        fun cancel() {
            watching = false
            handler.removeCallbacks(tick)
        }

        private fun stillWaiting(player: ExoPlayer): Boolean {
            if (player.currentMediaItem == null || player.currentMediaItem?.mediaId != itemId) return false
            if (!handlesAudioFocus() || !app.settings.settings.value.resumeAfterOtherApp) return false
            return if (suppressed) {
                player.playWhenReady && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
            } else {
                !player.playWhenReady
            }
        }

        private fun resume(player: ExoPlayer) {
            cancel()
            resuming = true
            try {
                // 挂起状态下 playWhenReady 本来就是 true，先暂停再播放才会重新申请焦点
                if (suppressed) player.pause()
                player.play()
            } finally {
                resuming = false
            }
        }

        private fun step() {
            if (!watching) return
            val player = exoPlayer
            if (player == null || !stillWaiting(player)) {
                cancel()
                return
            }
            val now = android.os.SystemClock.elapsedRealtime()
            val othersPlaying = othersPlaying(getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            when {
                othersPlaying -> {
                    sawOther = true
                    quietSince = 0L
                }
                sawOther -> {
                    if (quietSince == 0L) quietSince = now
                    if (now - quietSince >= 2_500L) {
                        resume(player)
                        return
                    }
                }
                // 抢焦点的应用 60 秒内都没出声（比如只是打开了一下）：永久失焦就不再等；
                // 临时失焦交还给 ExoPlayer 自己处理（对方释放焦点时它会恢复）
                now - startedAt > 60_000L -> {
                    cancel()
                    return
                }
            }
            if (now - startedAt > 90 * 60_000L) {
                cancel()
                return
            }
            handler.postDelayed(tick, 1_000L)
        }
    }

    /** 熄屏时正在播放、并且打开了「锁屏播放界面」，就把锁屏界面拉起来，亮屏后显示在系统锁屏上面。 */
    private val screenOffReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent) {
            if (intent.action == android.content.Intent.ACTION_SCREEN_ON) {
                com.olbyine.music.AodActivity.screenTurnedOn()
                return
            }
            if (intent.action != android.content.Intent.ACTION_SCREEN_OFF) return
            val settings = app.settings.settings.value
            if (!settings.lockScreenPlayer && !settings.aodPlayer) return
            val player = exoPlayer ?: return
            if (!player.playWhenReady || player.currentMediaItem == null) return
            val television = (getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager)?.currentModeType ==
                android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
            if (television) return
            // 息屏显示：系统自带的息屏（ColorOS / 原生 AOD 等）开着时优先用系统的，不去盖掉它；
            // 系统息屏关着（熄屏后屏幕真的全黑）才由我们以黑底低亮度点亮。
            // 在我们的息屏显示里按电源键是想真正熄屏，这次就不再点亮
            if (settings.aodPlayer && com.olbyine.music.AodActivity.shouldShowOnScreenOff() &&
                (settings.aodOverSystem || !com.olbyine.music.AodActivity.systemAodEnabled(this@PlaybackService))
            ) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    val power = getSystemService(android.os.PowerManager::class.java)
                    val stillOff = power?.isInteractive == false
                    val stillPlaying = exoPlayer?.playWhenReady == true
                    when {
                        !stillOff || !stillPlaying -> Unit
                        // 屏幕进了低功耗显示状态 = 系统息屏正在显示，让给系统
                        !settings.aodOverSystem && com.olbyine.music.AodActivity.systemAodShowing(this@PlaybackService) ->
                            if (settings.lockScreenPlayer) runCatching { startActivity(com.olbyine.music.LockScreenActivity.intent(this@PlaybackService)) }
                        else -> runCatching { startActivity(com.olbyine.music.AodActivity.intent(this@PlaybackService)) }
                    }
                }, 700L)
                return
            }
            if (settings.lockScreenPlayer) runCatching { startActivity(com.olbyine.music.LockScreenActivity.intent(this@PlaybackService)) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        androidx.core.content.ContextCompat.registerReceiver(
            this, screenOffReceiver, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF).apply {
                addAction(android.content.Intent.ACTION_SCREEN_ON)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        UsbAudioDriver.init(applicationContext)
        notificationProvider = LyricNotificationProvider(this)
        setMediaNotificationProvider(object : MediaNotification.Provider by notificationProvider {
            override fun createNotification(
                mediaSession: MediaSession,
                mediaButtonPreferences: ImmutableList<CommandButton>,
                actionFactory: MediaNotification.ActionFactory,
                onNotificationChangedCallback: MediaNotification.Provider.Callback,
            ): MediaNotification {
                val player = sessionPlayer
                val previous = player?.restrictNotificationCommands ?: false
                player?.restrictNotificationCommands = app.listenTogether.state.value.room != null
                // 封面晚一步加载好时 media3 会自己再发一次；这时卡片可能已经交给助手了
                val guarded = MediaNotification.Provider.Callback { late ->
                    if (lockCard?.showing != true) onNotificationChangedCallback.onNotificationChanged(late)
                }
                return try {
                    notificationProvider.createNotification(mediaSession, mediaButtonPreferences, actionFactory, guarded)
                } finally {
                    player?.restrictNotificationCommands = previous
                }
            }
        })
        floatOutput = wantsFloatOutput()
        audioFocusHandled = handlesAudioFocus()
        usbMode = UsbAudioDriver.enabled
        LinkAudio.streamFactory = dataSourceFactory()
        LinkAudio.addListener(muteListener)
        val player = buildPlayer(floatOutput)
        val wrapped = DacVolumePlayer(player)
        exoPlayer = player
        sessionPlayer = wrapped
        val covers = EmbeddedBitmapLoader(this)
        mediaSession = MediaSession.Builder(this, wrapped)
            .setSessionActivity(com.olbyine.music.MainActivity.openPlayerIntent(this))
            .setBitmapLoader(covers)
            .setCallback(sessionCallback)
            .build()
        if (LyricOutputs.lockScreenLyricsSupported()) {
            lockCard = LockCardLink(
                this, mediaSession!!.platformToken,
                open = { com.olbyine.music.MainActivity.openPlayerIntent(this) },
                favorite = ::isFavorite,
                setFavorite = { if (it != isFavorite()) toggleFavorite() },
                onChanged = {
                    triggerNotificationUpdate()
                    // 切换的当口 media3 可能还有一次没发完的更新，稍后再补一次
                    handler.postDelayed({ if (mediaSession != null) triggerNotificationUpdate() }, 800L)
                },
            )
            scope.launch {
                app.settings.settings.map { it.lockScreenLyrics }.distinctUntilChanged().collect { lockCard?.setEnabled(it, exoPlayer?.isPlaying == true) }
            }
        }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                refreshTrackButtons()
            }
        })
        refreshTrackButtons()
        scope.launch {
            app.listenTogether.state.map { it.room != null }.distinctUntilChanged().collect {
                refreshListenTogetherCommands()
            }
        }
        scope.launch { app.netease.liked.collect { refreshTrackButtons() } }
        scope.launch { app.lxPlaylists.revision.drop(1).collect { refreshTrackButtons() } }
        scope.launch { runCatching { app.netease.likedIds() } }
        scope.launch {
            app.settings.settings.map { it.floatingLyrics }.distinctUntilChanged().collect { refreshTrackButtons() }
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        UsbAudioDriver.addReadyListener(driverListener)
        scope.launch {
            UsbAudioDriver.state.map { Triple(it.level, it.volumeSteps, UsbAudioDriver.isReady) }.distinctUntilChanged().drop(1).collect {
                sessionPlayer?.notifyDeviceVolume()
            }
        }
        scope.launch {
            app.settings.settings.map(::lyricsReplaceMetadata).distinctUntilChanged().drop(1).collect { refreshListenTogetherCommands() }
        }
        lyricOutputs = LyricOutputs(
            this, notificationProvider, ::triggerNotificationUpdate,
            showMetadata = { sessionPlayer?.showLyric(it) },
            showLockScreen = { sessionPlayer?.showLockScreen(it) },
            loadCover = covers::loadBitmap,
        ) { exoPlayer }.also { it.start(scope) }
        transitions = TransitionController(
            context = this,
            createTailPlayer = ::buildTailPlayer,
            mainPlayer = { exoPlayer },
            mode = { app.settings.settings.value.transitionMode },
            seconds = { app.settings.settings.value.crossfadeSeconds },
        )
    }

    private fun wantsFloatOutput(): Boolean =
        UsbAudioDriver.enabled || runCatching { preferences.getBoolean(SettingsRepository.KEY_FLOAT_OUTPUT, false) }.getOrDefault(false)

    private fun handlesAudioFocus(): Boolean =
        !runCatching { preferences.getBoolean(SettingsRepository.KEY_MULTI_APP_PLAYBACK, false) }.getOrDefault(false)

    @OptIn(UnstableApi::class)
    private fun dataSourceFactory(): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http)) { spec ->
            if (spec.uri.scheme == "http" || spec.uri.scheme == "https") {
                spec.uri.host?.let(com.olbyine.music.data.LocalNetwork::awaitFor)
                val headers = app.webDav.headersFor(spec.uri.toString())
                return@Factory if (headers.isEmpty()) spec else spec.withAdditionalHeaders(headers)
            }
            if (spec.uri.scheme == "sc") {
                val id = spec.uri.host?.removePrefix("t")?.toLongOrNull() ?: throw IOException("无效的 SoundCloud 曲目")
                val path = spec.uri.encodedPath.orEmpty().removePrefix("/")
                val url = try {
                    when {
                        path.isEmpty() -> app.soundCloud.streamUrl(id, hls = false)
                        path == "playlist.m3u8" -> app.soundCloud.streamUrl(id, hls = true)
                        else -> app.soundCloud.hlsSegment(id, path + (spec.uri.encodedQuery?.let { "?$it" } ?: ""))
                    }
                } catch (error: Exception) {
                    throw IOException(error.message ?: "SoundCloud 无法播放这首歌", error)
                }
                return@Factory spec.withUri(Uri.parse(url))
            }
            if (spec.uri.scheme == "kw") {
                val id = spec.uri.lastPathSegment?.toLongOrNull() ?: throw IOException("无效的歌曲 ID")
                val url = try {
                    resolveKuwoUrl(id, spec.uri.toString(), spec.uri.getQueryParameter("q"))
                } catch (error: Exception) {
                    throw IOException(error.message ?: "洛雪音乐无法播放这首歌", error)
                }
                return@Factory spec.withUri(Uri.parse(url))
            }
            if (spec.uri.scheme != "ncm") return@Factory spec
            val id = spec.uri.lastPathSegment?.toLongOrNull() ?: throw IOException("无效的网易云歌曲")
            val url = try {
                if (spec.uri.getQueryParameter("lx") == "1") {
                    resolveLxNeteaseUrl(id, spec.uri.getQueryParameter("q"))
                } else {
                    resolveNeteaseUrl(id, spec.uri.getQueryParameter("q"))
                }
            } catch (error: Exception) {
                throw IOException(error.message ?: "网易云无法播放这首歌", error)
            }
            spec.withUri(Uri.parse(url))
        }
        // TTA / TAK / WavPack / WMA / DTS 等安卓解不了的格式改由 FFmpeg 解码
        return FfmpegRoutingDataSource.Factory(this) {
            MusicStreamDataSource(resolving.createDataSource()) { song, url ->
                if (song.scheme == "ncm" && com.olbyine.music.data.NetworkState.online()) app.netease.streamFailed(url)
            }
        }
    }

    private fun neteaseStreamQuality(): String = app.settings.settings.value.let {
        if (com.olbyine.music.data.NetworkState.onCellular()) it.neteaseQualityMobile else it.neteaseQualityWifi
    }

    private fun kuwoStreamQuality(): String = app.settings.settings.value.let {
        if (com.olbyine.music.data.NetworkState.onCellular()) it.kuwoQualityMobile else it.kuwoQualityWifi
    }

    private fun queuedMetadata(mediaId: String): androidx.media3.common.MediaMetadata? = kotlinx.coroutines.runBlocking {
        kotlinx.coroutines.withTimeoutOrNull(500L) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                val player = exoPlayer ?: return@withContext null
                player.currentMediaItem?.takeIf { it.mediaId == mediaId }?.mediaMetadata
                    ?: (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == mediaId }
                        ?.let { player.getMediaItemAt(it).mediaMetadata }
            }
        }
    }

    private fun resolveKuwoUrl(id: Long, uri: String, requested: String?): String {
        val quality = requested?.takeIf { it.isNotBlank() } ?: kuwoStreamQuality()
        val song = app.kuwo.song(id)
        // 重启后续播时酷我那边没有缓存，用播放队列里带的歌曲信息
        val queued = if (song != null) null else queuedMetadata("kw:$id")
        // 开着车载歌词时标题会被换成歌词，原来的歌名另外存着
        val queuedTitle = queued?.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: queued?.title?.toString()
        val queuedArtist = queued?.extras?.getString(LyricNotificationProvider.EXTRA_ARTIST) ?: queued?.artist?.toString()
        val target = com.olbyine.music.data.KuwoSong(
            id = id,
            title = song?.title ?: queuedTitle.orEmpty(),
            artist = song?.artist ?: queuedArtist.orEmpty(),
            album = song?.album ?: queued?.albumTitle?.toString().orEmpty(),
            durationMs = song?.durationMs ?: queued?.durationMs ?: 0L,
            coverUrl = song?.coverUrl,
            albumId = song?.albumId ?: 0L,
            source = com.olbyine.music.data.LxSongRef.sourceOf(id),
            extra = com.olbyine.music.data.LxSongRef.extraOf(uri).ifBlank { song?.extra.orEmpty() },
        )
        val track = app.lxUrls.candidate(target)
        app.lxUrls.resolve(track, quality)?.let { return it.url }
        return app.lxUrls.builtinUrl(track, quality)
    }

    /** 网易云自己放不了的歌交给自定义源，不管是从哪个页面点进来的 */
    private fun resolveNeteaseUrl(id: Long, requested: String?): String {
        val quality = requested?.takeIf(String::isNotBlank) ?: neteaseStreamQuality()
        return com.olbyine.music.data.LxTrackRouting.officialFirst({ app.netease.playUrl(id, quality) }) { lxNeteaseUrl(id, quality) }
    }

    private fun resolveLxNeteaseUrl(id: Long, requested: String?): String {
        val quality = requested?.takeIf(String::isNotBlank) ?: neteaseStreamQuality()
        return lxNeteaseUrl(id, quality) ?: app.netease.playUrl(id, quality)
    }

    /** 自定义源给的网易云歌曲地址；没有启用自定义源或取不到时返回 null */
    private fun lxNeteaseUrl(id: Long, nativeQuality: String): String? {
        if (app.settings.settings.value.lxPlaybackSource == com.olbyine.music.data.LxPlaybackSource.BUILTIN) return null
        val quality = com.olbyine.music.data.LxUrlResolver.fromNeteaseLevel(nativeQuality)
        val entry = app.lxPlaylists.all().asSequence().flatMap { it.songs.asSequence() }
            .firstOrNull { it.source == "wy" && it.id == id }?.original
        // 不是从洛雪歌单来的就查一下歌曲信息：脚本按歌名歌手换源时要用
        val song = if (entry != null) null else runCatching {
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(SONG_INFO_BUDGET_MS) { app.netease.song(id) } }
        }.getOrNull()
        val album = entry?.albumName ?: song?.album.orEmpty()
        val track = app.lxUrls.candidate(
            "wy", id, entry?.name ?: song?.title.orEmpty(), entry?.singer ?: song?.artists.orEmpty().joinToString("、"), album,
            entry?.albumId ?: 0L, song?.durationMs ?: com.olbyine.music.data.LxOtherSources.seconds(entry?.interval) * 1000L, entry?.cover,
        )
        return app.lxUrls.resolve(track, quality)?.url
    }

    @OptIn(UnstableApi::class)
    private fun extractorsFactory() = object : androidx.media3.extractor.ExtractorsFactory {
        override fun createExtractors(): Array<androidx.media3.extractor.Extractor> = arrayOf(
            *androidx.media3.extractor.DefaultExtractorsFactory().createExtractors(),
            AiffExtractor(),
            ApeExtractor(),
            DsdExtractor(),
            SacdIsoExtractor(),
        )

        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<androidx.media3.extractor.Extractor> {
            // FFmpeg 数据源吐出来的是 WAV，只用 WAV 解析，别让按扩展名猜的提取器（AC3、ADTS…）先去试
            val ffmpeg = responseHeaders.entries.any { (key, values) ->
                key.equals("Content-Type", ignoreCase = true) && FfmpegAudio.WAV_MIME in values
            }
            return if (ffmpeg) arrayOf(androidx.media3.extractor.wav.WavExtractor()) else createExtractors()
        }
    }

    @OptIn(UnstableApi::class)
    private fun renderersFactory(float: Boolean, capRate: Int = 0, main: Boolean = true): DefaultRenderersFactory {
        val factory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val builder = androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                if (capRate > 0) {
                    builder.setAudioProcessorChain(
                        androidx.media3.exoplayer.audio.DefaultAudioSink.DefaultAudioProcessorChain(
                            androidx.media3.common.audio.SonicAudioProcessor().apply { setOutputSampleRateHz(capRate) },
                        ),
                    )
                }
                // 过渡用的副播放器只走系统输出，兼容重采样会改变帧数，这两种情况 DSD 只能转 PCM
                val dsdObstacle = when {
                    !main -> "没有开启 USB 独占"
                    capRate > 0 -> "正在兼容重采样"
                    else -> null
                }
                val dsd = DsdSink(builder.build(), dsdObstacle, onRoute = { format, route ->
                    if (main) AudioChainRuntime.dsd(
                        if (format == null || route == null) null else DsdChain(DsdFormat.dsdRate(format), route.direct, route.obstacle),
                    )
                })
                return MuteGateSink(dsd)
            }

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) {
                out.add(AlacRenderer(eventHandler, eventListener, audioSink))
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    audioSink,
                    eventHandler,
                    eventListener,
                    out,
                )
            }
        }
        factory.setEnableAudioFloatOutput(float)
        return factory
    }

    @OptIn(UnstableApi::class)
    private fun buildPlayer(float: Boolean, capRate: Int = 0): ExoPlayer {
        val usbAudio = UsbBitPerfectAudio(this)
        // 网络中断后多攒一点可播放时长，避免高码率音频刚恢复就再次耗尽缓冲。
        // 不改变本地策略、首播门槛、缓存上限和音频格式。
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMsForStreaming(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, STREAM_REBUFFER_MS,
            ).build()
        val player = ExoPlayer.Builder(this, renderersFactory(float, capRate))
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory(), extractorsFactory()))
            .setAudioOutputProvider(usbAudio.outputProvider)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                handlesAudioFocus(),
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.repeatMode = runCatching { preferences.getInt(SettingsRepository.KEY_PLAY_REPEAT, Player.REPEAT_MODE_OFF) }.getOrDefault(Player.REPEAT_MODE_OFF)
            .takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL } ?: Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = runCatching { preferences.getBoolean(SettingsRepository.KEY_PLAY_SHUFFLE, false) }.getOrDefault(false)
        player.addListener(playerListener)
        recovery?.release()
        recovery = PlaybackRecovery(player, handler) {
            if (exoPlayer === player) {
                app.playback.reportStalled(player.currentMediaItem?.mediaId, player.currentMediaItemIndex)
            }
        }.also { player.addListener(it) }
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) {
                val bits = when (format.pcmEncoding) {
                    C.ENCODING_PCM_8BIT -> 8
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                    else -> 0
                }
                if (DsdFormat.matches(format)) {
                    AudioChainRuntime.clearDecoder()
                    NowPlayingFormat.update(
                        AudioFormatInfo(
                            mediaId = player.currentMediaItem?.mediaId,
                            mime = format.sampleMimeType,
                            sampleRate = DsdFormat.dsdRate(format),
                            channels = format.channelCount,
                            bitsPerSample = 1,
                            bitrate = format.averageBitrate.coerceAtLeast(0),
                        ),
                    )
                    return
                }
                // 自带解码器（APE / 多声道 DSD / WAV）直接出 PCM，不经过 MediaCodec
                if (format.sampleMimeType == androidx.media3.common.MimeTypes.AUDIO_RAW) AudioChainRuntime.clearDecoder()
                NowPlayingFormat.update(
                    AudioFormatInfo(
                        mediaId = player.currentMediaItem?.mediaId,
                        mime = format.sampleMimeType,
                        sampleRate = format.sampleRate.takeIf { it > 0 } ?: 0,
                        channels = format.channelCount.takeIf { it > 0 } ?: 0,
                        bitsPerSample = bits,
                        bitrate = listOf(format.averageBitrate, format.bitrate, format.peakBitrate).firstOrNull { it > 0 } ?: 0,
                        container = format.containerMimeType,
                        codecs = format.codecs,
                        pcmBits = bits,
                        encoderDelay = format.encoderDelay.coerceAtLeast(0),
                        encoderPadding = format.encoderPadding.coerceAtLeast(0),
                    ),
                )
            }

            override fun onAudioDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                AudioChainRuntime.decoder(decoderName, initializationDurationMs)
            }

            override fun onAudioUnderrun(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                bufferSize: Int,
                bufferSizeMs: Long,
                elapsedSinceLastFeedMs: Long,
            ) {
                AudioChainRuntime.underrun()
            }
        })
        AudioChainRuntime.pipeline(float, capRate)
        usbBitPerfectAudio?.close()
        usbBitPerfectAudio = usbAudio
        usbAudio.start(player)
        return player
    }

    @OptIn(UnstableApi::class)
    private fun buildTailPlayer(): ExoPlayer {
        val provider = object : ForwardingAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(this).build()) {
            override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                val system = HiResOutput.systemConfig(config)
                return EffectsOutput(HiResOutput.wrap(super.getAudioOutput(system), config, system), config)
            }
        }
        return ExoPlayer.Builder(this, renderersFactory(floatOutput, main = false))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory(), extractorsFactory()))
            .setAudioOutputProvider(provider)
            .setAudioAttributes(
                AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(),
                false,
            )
            .build()
    }

    private fun scheduleRebuild() {
        if (rebuildPending) return
        rebuildPending = true
        handler.postDelayed({ rebuildPending = false; rebuildIfNeeded() }, 150L)
    }

    @OptIn(UnstableApi::class)
    private fun rebuildIfNeeded() {
        val want = wantsFloatOutput()
        val wantFocus = handlesAudioFocus()
        val wantUsb = UsbAudioDriver.enabled
        if (want == floatOutput && wantFocus == audioFocusHandled && wantUsb == usbMode) return
        val leavingUsb = usbMode && !wantUsb
        floatOutput = want
        audioFocusHandled = wantFocus
        usbMode = wantUsb
        if (leavingUsb) {
            if (pendingSwitch) return
            pendingSwitch = true
            val resume = exoPlayer?.playWhenReady ?: false
            exoPlayer?.pause()
            UsbAudioDriver.prepareDetach()
            Thread({ runCatching { UsbAudioDriver.release(publishOff = true) } }, "usb-mode-switch").start()
            awaitUsbRestored(want, resume, 0)
            return
        }
        rebuildPlayer(want, preferUsb = wantUsb)
    }

    private fun awaitUsbRestored(float: Boolean, resume: Boolean, attempt: Int) {
        val usb = findUsbOutputDevice()
        if (usb != null || attempt >= 24) {
            handler.postDelayed({
                pendingSwitch = false
                rebuildPlayer(float, preferUsb = false, resume = resume, capRate = 48_000)
            }, 300L)
            return
        }
        handler.postDelayed({ awaitUsbRestored(float, resume, attempt + 1) }, 150L)
    }

    private fun findUsbOutputDevice(): AudioDeviceInfo? {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        }
    }

    @OptIn(UnstableApi::class)
    private fun rebuildPlayer(float: Boolean, preferUsb: Boolean = false, resume: Boolean? = null, capRate: Int = 0) {
        val session = mediaSession ?: return
        val old = exoPlayer ?: return
        val items = (0 until old.mediaItemCount).map(old::getMediaItemAt)
        val index = old.currentMediaItemIndex
        val position = old.currentPosition
        val playWhenReady = resume ?: old.playWhenReady
        val repeat = old.repeatMode
        val shuffle = old.shuffleModeEnabled
        val shuffleOrder = old.playOrder()
        val parameters = old.playbackParameters
        recovery?.release()
        recovery = null
        old.pause()
        old.removeListener(playerListener)
        usbBitPerfectAudio?.close()
        usbBitPerfectAudio = null
        old.stop()
        handler.postDelayed({ runCatching { old.release() } }, 1_500L)
        val fresh = buildPlayer(float, capRate)
        if (preferUsb) findUsbOutputDevice()?.let { fresh.setPreferredAudioDevice(it) }
        if (items.isNotEmpty()) {
            fresh.setMediaItems(items, index.coerceIn(0, items.lastIndex), position)
            fresh.repeatMode = repeat
            fresh.shuffleModeEnabled = shuffle
            applyShuffleOrder(fresh, shuffleOrder)
            fresh.playbackParameters = parameters
            fresh.prepare()
            fresh.playWhenReady = playWhenReady
        }
        val wrapped = DacVolumePlayer(fresh)
        wrapped.showLyric(sessionPlayer?.lyric)
        exoPlayer = fresh
        focusResume.sync(fresh.playWhenReady)
        sessionPlayer = wrapped
        session.player = wrapped
        builtUsbReady = UsbAudioDriver.isReady
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /**
     * 锁屏歌词助手接手以后，这边只留一条普通通知（系统要求前台服务必须有通知），不再带媒体卡片，免得锁屏上出现两张。
     * 第一次播放仍由 media3 发，由它把服务转到前台。
     */
    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val player = session.player
        val handedOver = lockCard?.showing == true && player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE
        if (!handedOver || (startInForegroundRequired && !mediaForeground)) {
            if (startInForegroundRequired) mediaForeground = true
            super.onUpdateNotification(session, startInForegroundRequired)
            return
        }
        val id = androidx.media3.session.DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID
        val note = handedOverNotification()
        if (startInForegroundRequired) {
            startForeground(id, note, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            stopForeground(STOP_FOREGROUND_DETACH)
            getSystemService(android.app.NotificationManager::class.java).notify(id, note)
        }
    }

    private fun handedOverNotification(): android.app.Notification {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_HANDED_OVER) == null) {
            manager.createNotificationChannel(
                android.app.NotificationChannel(CHANNEL_HANDED_OVER, "后台播放", android.app.NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
                },
            )
        }
        return android.app.Notification.Builder(this, CHANNEL_HANDED_OVER)
            .setSmallIcon(com.olbyine.music.R.drawable.ic_stat_olbyine)
            .setContentTitle("Olbyine 正在后台播放")
            .setContentText("播放控件由锁屏歌词助手显示")
            .setContentIntent(com.olbyine.music.MainActivity.openPlayerIntent(this))
            .setVisibility(android.app.Notification.VISIBILITY_SECRET)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val player = mediaSession?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOffReceiver) }
        focusResume.cancel()
        recovery?.release()
        recovery = null
        headsetClicks.clear()
        LinkAudio.removeListener(muteListener)
        LinkAudio.streamFactory = null
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        lyricOutputs?.stop()
        lyricOutputs = null
        transitions?.release()
        transitions = null
        lockCard?.close()
        lockCard = null
        playCounter.report()
        playCounter.stop()
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        UsbAudioDriver.removeReadyListener(driverListener)
        usbBitPerfectAudio?.close()
        usbBitPerfectAudio = null
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        sessionPlayer = null
        super.onDestroy()
    }

    private inner class PlayCounter {
        private var mediaId: String? = null
        private var heardMs = 0L
        private var lastPosition = -1L
        private var counted = false
        private var running = false
        private var knownDurationMs = 0L

        private val tick = object : Runnable {
            override fun run() {
                val player = exoPlayer
                if (player == null || !player.isPlaying) {
                    running = false
                    return
                }
                val position = player.currentPosition
                val delta = position - lastPosition
                if (lastPosition >= 0 && delta in 1..3_000) heardMs += delta
                lastPosition = position
                if (player.duration > 0) knownDurationMs = player.duration
                val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                val needed = minOf(30_000L, duration / 2).coerceAtLeast(8_000L)
                val id = mediaId
                if (!counted && id != null && heardMs >= needed) {
                    counted = true
                    when {
                        id.startsWith("nd:") -> app.appScope.launch { runCatching { app.navidrome.scrobble(id.removePrefix("nd:")) } }
                        !id.startsWith("ncm:") && !id.startsWith("sc:") -> scope.launch { runCatching { app.musicLibrary.recordPlay(id) } }
                    }
                }
                handler.postDelayed(this, 1_000L)
            }
        }

        fun report() {
            val id = mediaId ?: return
            val seconds = (heardMs / 1000L).toInt()
            val songId = id.takeIf { it.startsWith("ncm:") }?.removePrefix("ncm:")?.toLongOrNull() ?: return
            if (seconds < 10) return
            // 切歌后 exoPlayer.duration 已经是下一首的时长，用上一首记下来的
            val total = knownDurationMs
            val finished = seconds >= 30 || (total > 0L && seconds * 1000L >= total * 9 / 10)
            val onWifi = runCatching {
                val manager = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                val caps = manager.getNetworkCapabilities(manager.activeNetwork)
                caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
            }.getOrDefault(false)
            heardMs = 0L
            app.appScope.launch {
                runCatching {
                    app.netease.scrobble(
                        songId, 0L, seconds, finished = finished, source = "list", onWifi = onWifi,
                        totalSeconds = (total / 1000L).toInt(),
                    )
                }
            }
        }

        fun onPlayerChanged() {
            val player = exoPlayer ?: return
            val id = player.currentMediaItem?.mediaId
            if (id != mediaId) {
                report()
                mediaId = id
                heardMs = 0L
                counted = false
                knownDurationMs = player.duration.coerceAtLeast(0L)
                lastPosition = player.currentPosition
            }
            if (player.isPlaying && !running) {
                running = true
                lastPosition = player.currentPosition
                handler.postDelayed(tick, 1_000L)
            }
        }

        fun onSeek() {
            lastPosition = exoPlayer?.currentPosition ?: -1L
        }

        /** 同一首重新开始（单曲循环、重复播放同一首）或整个队列播完：这一遍算一次，立即上报。 */
        fun onPlaythroughEnded() {
            report()
            heardMs = 0L
            counted = false
            lastPosition = exoPlayer?.currentPosition ?: -1L
        }

        fun stop() {
            handler.removeCallbacks(tick)
            running = false
        }
    }

    private companion object {
        const val ACTION_FAVORITE = "com.olbyine.music.FAVORITE"
        const val ACTION_DESKTOP_LYRIC = "com.olbyine.music.DESKTOP_LYRIC"
        private const val CHANNEL_HANDED_OVER = "lock_card"
        private const val SONG_INFO_BUDGET_MS = 3_000L
    }
}

@OptIn(UnstableApi::class)
private class DacVolumePlayer(player: Player) : ForwardingPlayer(player) {
    private val listeners = CopyOnWriteArraySet<Player.Listener>()
    var restrictNotificationCommands = false

    var lyric: LyricMetadata? = null
        private set
    private var lockScreen: LockScreenLyricInfo? = null
    private var mergedFrom: MediaMetadata? = null
    private var merged: MediaMetadata? = null

    /** 换一句歌词只换对外显示的歌名和歌手。以前是替换播放列表里的歌，每句都要把整条列表重发一遍 */
    fun showLyric(value: LyricMetadata?) {
        if (value == lyric) return
        lyric = value
        metadataChanged()
    }

    /** 给系统锁屏岛的整首歌词，附在对外的媒体信息上 */
    fun showLockScreen(value: LockScreenLyricInfo?) {
        if (value?.stamp == lockScreen?.stamp && value?.mediaId == lockScreen?.mediaId) return
        lockScreen = value
        metadataChanged()
    }

    private fun metadataChanged() {
        merged = null
        val metadata = mediaMetadata
        listeners.forEach { it.onMediaMetadataChanged(metadata) }
    }

    override fun getMediaMetadata(): MediaMetadata {
        val own = super.getMediaMetadata()
        if (lyric == null && lockScreen == null) return own
        merged?.let { if (mergedFrom === own) return it }
        val id = currentMediaItem?.mediaId
        val line = lyric?.takeIf { it.mediaId == id }
        val whole = lockScreen?.takeIf { it.mediaId == id }
        if (line == null && whole == null) return own
        val extras = android.os.Bundle(own.extras ?: android.os.Bundle.EMPTY)
        val builder = own.buildUpon()
        if (line != null) {
            extras.putString(LyricNotificationProvider.EXTRA_TITLE, line.originalTitle)
            extras.putString(LyricNotificationProvider.EXTRA_ARTIST, line.originalArtist)
            builder.setTitle(line.title).setDisplayTitle(line.title).setArtist(line.artist)
        }
        if (whole != null) {
            extras.putString(LockScreenLyrics.KEY, whole.json)
            // 比较新旧媒体信息时不看附加字段的内容，只换歌词会被当成没变而不发给系统。
            // 「合辑」这一项不会传给系统，用它来区分
            builder.setCompilation("lyrics:${whole.stamp}")
        }
        return builder.setExtras(extras).build().also {
            mergedFrom = own
            merged = it
        }
    }

    private fun trace(action: String) {
        val stack = Throwable().stackTrace.drop(2).take(6).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        VerboseLog.w("OlbyinePlayCmd", "$action thread=${Thread.currentThread().name} $stack")
    }

    override fun play() {
        trace("play")
        super.play()
    }

    override fun pause() {
        trace("pause")
        super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        trace("setPlayWhenReady($playWhenReady)")
        super.setPlayWhenReady(playWhenReady)
    }

    override fun seekTo(positionMs: Long) {
        trace("seekTo($positionMs)")
        super.seekTo(positionMs)
    }

    private val remote: Boolean get() = UsbAudioDriver.isReady

    private var remoteInfo = remoteInfoOf(100)

    private fun remoteInfoOf(steps: Int) = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(steps).build()

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        listeners += listener
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        listeners -= listener
    }

    override fun getDeviceInfo(): DeviceInfo {
        if (!remote) return super.getDeviceInfo()
        val steps = UsbAudioDriver.state.value.volumeSteps
        if (remoteInfo.maxVolume != steps) remoteInfo = remoteInfoOf(steps)
        return remoteInfo
    }

    override fun getDeviceVolume(): Int = if (remote) UsbAudioDriver.state.value.volume else super.getDeviceVolume()

    override fun isDeviceMuted(): Boolean = if (remote) UsbAudioDriver.state.value.level == 0 else super.isDeviceMuted()

    @Deprecated("Deprecated in Java")
    override fun setDeviceVolume(volume: Int) {
        if (remote) UsbAudioDriver.setVolume(volume) else @Suppress("DEPRECATION") super.setDeviceVolume(volume)
    }

    override fun setDeviceVolume(volume: Int, flags: Int) {
        if (remote) UsbAudioDriver.setVolume(volume) else super.setDeviceVolume(volume, flags)
    }

    @Deprecated("Deprecated in Java")
    override fun increaseDeviceVolume() {
        if (remote) UsbAudioDriver.nudgeVolume(1) else @Suppress("DEPRECATION") super.increaseDeviceVolume()
    }

    override fun increaseDeviceVolume(flags: Int) {
        if (remote) UsbAudioDriver.nudgeVolume(1) else super.increaseDeviceVolume(flags)
    }

    @Deprecated("Deprecated in Java")
    override fun decreaseDeviceVolume() {
        if (remote) UsbAudioDriver.nudgeVolume(-1) else @Suppress("DEPRECATION") super.decreaseDeviceVolume()
    }

    override fun decreaseDeviceVolume(flags: Int) {
        if (remote) UsbAudioDriver.nudgeVolume(-1) else super.decreaseDeviceVolume(flags)
    }

    override fun getAvailableCommands(): Player.Commands {
        val base = ListenTogetherSessionPolicy.availableCommands(super.getAvailableCommands(), restrictNotificationCommands, false)
        if (!remote) return base
        return base.buildUpon()
            .addAll(
                Player.COMMAND_GET_DEVICE_VOLUME,
                Player.COMMAND_SET_DEVICE_VOLUME,
                Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
                Player.COMMAND_ADJUST_DEVICE_VOLUME,
                Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
            )
            .build()
    }

    override fun isCommandAvailable(command: Int): Boolean =
        !ListenTogetherSessionPolicy.blocksCommand(restrictNotificationCommands, false, command) && when (command) {
        Player.COMMAND_GET_DEVICE_VOLUME,
        Player.COMMAND_SET_DEVICE_VOLUME,
        Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
        Player.COMMAND_ADJUST_DEVICE_VOLUME,
        Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS -> remote || super.isCommandAvailable(command)
        else -> super.isCommandAvailable(command)
    }

    fun notifyDeviceVolume() {
        val info = deviceInfo
        val volume = deviceVolume
        val muted = isDeviceMuted
        listeners.forEach { listener ->
            listener.onDeviceInfoChanged(info)
            listener.onDeviceVolumeChanged(volume, muted)
            listener.onAvailableCommandsChanged(availableCommands)
        }
    }
}
