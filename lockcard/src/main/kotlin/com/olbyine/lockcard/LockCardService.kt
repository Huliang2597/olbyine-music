package com.olbyine.lockcard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.KeyEvent
import org.json.JSONObject

/**
 * 把 Olbyine 的播放会话原样转成自己的一份，再发一张媒体通知。
 * ColorOS 按会话和通知所属的包名查名单，助手的包名在名单里，锁屏上就会出现歌词按钮、歌词页和爱心。
 * 按钮、进度条、耳机按键都转回 Olbyine 去做，助手自己不播放任何声音内容。
 *
 * 消息编号和字段名要和 Olbyine 里的 playback/LockCard.kt 保持一致。
 */
class LockCardService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { receive(it); true })
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    private var client: Messenger? = null
    private var source: MediaController? = null
    private var session: MediaSession? = null
    private var open: PendingIntent? = null
    private var metadata: MediaMetadata? = null
    private var state: PlaybackState? = null
    private var favorite = false

    private var pushedMetadata: List<Any?>? = null
    private var pushedNote: List<Any?>? = null
    private var sequence = 0
    private var foreground = false

    private var silenceAllowed = false
    private var silence: AudioTrack? = null

    private val playing: Boolean
        get() = when (state?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING -> true
            else -> false
        }

    private val mirror = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            this@LockCardService.metadata = metadata?.let(::withRealNames)
            pushMetadata()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            this@LockCardService.state = state
            pushState()
        }

        override fun onSessionDestroyed() = hide()
    }

    private val controls = object : MediaSession.Callback() {
        override fun onPlay() { source?.transportControls?.play() }
        override fun onPause() { source?.transportControls?.pause() }
        override fun onStop() { source?.transportControls?.stop() }
        override fun onSkipToNext() { source?.transportControls?.skipToNext() }
        override fun onSkipToPrevious() { source?.transportControls?.skipToPrevious() }
        override fun onFastForward() { source?.transportControls?.fastForward() }
        override fun onRewind() { source?.transportControls?.rewind() }
        override fun onSeekTo(pos: Long) { source?.transportControls?.seekTo(pos) }
        override fun onSetPlaybackSpeed(speed: Float) { source?.transportControls?.setPlaybackSpeed(speed) }

        /** 系统卡片上的爱心就是给会话打「红心」分 */
        override fun onSetRating(rating: Rating) {
            val wanted = if (rating.ratingStyle == Rating.RATING_HEART && rating.isRated) rating.hasHeart() else !favorite
            // 系统可能已经先把爱心点亮了。没收藏成功时要改回来，所以收到答复时不管变没变都重发一次
            pushedMetadata = null
            tell(REPLY_FAVORITE, if (wanted) 1 else 0)
        }

        /** 线控、蓝牙的按键原样交给 Olbyine，连击这些规则由它自己判断 */
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event = mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            return source?.dispatchMediaButtonEvent(event) ?: false
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "锁屏播放卡片", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    override fun onBind(intent: Intent?): IBinder = inbox.binder

    /** Olbyine 退出或关掉了这项，就一起收掉 */
    override fun onUnbind(intent: Intent?): Boolean {
        hide()
        return false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PREVIOUS -> controls.onSkipToPrevious()
            ACTION_TOGGLE -> if (playing) controls.onPause() else controls.onPlay()
            ACTION_NEXT -> controls.onSkipToNext()
            else -> {
                // 用 startForegroundService 启动的，必须马上转到前台，哪怕随后就收掉
                promote()
                if (source == null) {
                    main.removeCallbacks(abandoned)
                    main.postDelayed(abandoned, WAIT_SOURCE_MS)
                } else applySilence()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        hide()
        super.onDestroy()
    }

    private fun receive(message: Message) {
        when (message.what) {
            SHOW -> {
                val data: Bundle = message.data
                val token = data.getParcelable(KEY_TOKEN, MediaSession.Token::class.java) ?: return
                client = message.replyTo
                open = data.getParcelable(KEY_OPEN, PendingIntent::class.java)
                favorite = data.getBoolean(KEY_FAVORITE)
                silenceAllowed = data.getBoolean(KEY_SILENCE)
                show(token)
            }
            FAVORITE -> {
                favorite = message.arg1 == 1
                pushMetadata()
            }
            SILENCE -> {
                silenceAllowed = message.arg1 == 1
                applySilence()
            }
        }
    }

    private fun show(token: MediaSession.Token) {
        if (source?.sessionToken != token) {
            source?.unregisterCallback(mirror)
            val next = MediaController(this, token)
            next.registerCallback(mirror, main)
            source = next
            metadata = next.metadata?.let(::withRealNames)
            state = next.playbackState
        }
        val card = session ?: MediaSession(this, "Olbyine").also {
            it.setCallback(controls, main)
            it.setRatingType(Rating.RATING_HEART)
            session = it
        }
        card.setSessionActivity(open)
        pushedMetadata = null
        pushedNote = null
        pushMetadata()
        pushState()
        card.isActive = true
        post()
        tell(REPLY_SHOWN, if (notifications.areNotificationsEnabled()) 1 else 0)
    }

    /** 启动了却一直没等到 Olbyine 的会话 */
    private val abandoned = Runnable { if (source == null) hide() }

    private fun hide() {
        main.removeCallbacks(rest)
        main.removeCallbacks(abandoned)
        source?.unregisterCallback(mirror)
        source = null
        metadata = null
        state = null
        pushedMetadata = null
        pushedNote = null
        stopSilence()
        session?.run { isActive = false; release() }
        session = null
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        notifications.cancel(NOTE)
        stopSelf()
    }

    private fun tell(what: Int, value: Int) {
        runCatching { client?.send(Message.obtain(null, what, value, 0)) }
    }

    // ---------------- 会话

    /**
     * 开着「蓝牙歌词」「通知栏歌词」时，Olbyine 把歌名或歌手换成了正在唱的那句，真名放在附加字段里。
     * 照搬过来的话，每唱一句系统就重读一遍整首歌词，歌词页会闪，所以这里换回真名。
     * 连着蓝牙时例外：车机读的可能就是助手这一份，换回去车上就没有歌词了。
     */
    private fun withRealNames(from: MediaMetadata): MediaMetadata {
        val title = from.getString(KEY_REAL_TITLE)
        val artist = from.getString(KEY_REAL_ARTIST)
        if ((title == null && artist == null) || onBluetooth()) return from
        val builder = MediaMetadata.Builder(from)
        if (title != null) {
            builder.putString(MediaMetadata.METADATA_KEY_TITLE, title)
            if (from.containsKey(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)) builder.putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
        }
        if (artist != null) builder.putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
        return builder.build()
    }

    private fun onBluetooth(): Boolean = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
    }

    private fun pushMetadata() {
        val from = metadata ?: return
        val card = session ?: return
        val art = artOf(from)
        val mark = listOf(
            from.getString(MediaMetadata.METADATA_KEY_TITLE), from.getString(MediaMetadata.METADATA_KEY_ARTIST),
            from.getString(MediaMetadata.METADATA_KEY_ALBUM), from.getLong(MediaMetadata.METADATA_KEY_DURATION),
            from.getString(KEY_LYRIC), art?.width, art?.height, favorite,
        )
        if (mark == pushedMetadata) return
        pushedMetadata = mark
        card.setMetadata(
            MediaMetadata.Builder(from)
                .putRating(MediaMetadata.METADATA_KEY_USER_RATING, Rating.newHeartRating(favorite))
                .putString(KEY_LYRIC, lyricOf(from))
                .build(),
        )
        post()
    }

    /**
     * 系统歌词页读的内容，字段和网易云、QQ 音乐发的一样。两条规矩来自 LyricBridge 在 ColorOS 17 上的实测：
     * 编号不变时系统不重新解析歌词，所以每次发都换一个；没有歌词也要给一行歌名，给空的会把歌词页关掉。
     */
    private fun lyricOf(from: MediaMetadata): String {
        val whole = from.getString(KEY_LYRIC)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val title = whole?.optString("songName")?.ifEmpty { null }
            ?: from.getString(KEY_REAL_TITLE) ?: from.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = whole?.optString("artist")?.ifEmpty { null }
            ?: from.getString(KEY_REAL_ARTIST) ?: from.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        sequence++
        return JSONObject()
            .put("songName", title)
            .put("artist", artist)
            .put("noLyric", false)
            .put("lyricType", 0)
            .put("lyric", whole?.optString("lyric")?.ifEmpty { null } ?: "[00:00.00]$title\n")
            .put("transLyric", "")
            .put("txtLyric", "")
            .put("id", 0)
            .put("songId", ((title + artist).hashCode() * 31 + sequence) and Int.MAX_VALUE)
            .toString()
    }

    private fun artOf(from: MediaMetadata): Bitmap? =
        from.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: from.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: from.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    private fun pushState() {
        val from = state ?: return
        val card = session ?: return
        // 进度连同它的计时起点一起照搬，系统自己往下推算，不用反复发。
        // Olbyine 的自定义按钮不带过来：图标编号是它自己的，在这里会指到别的图
        card.setPlaybackState(
            PlaybackState.Builder()
                .setState(from.state, from.position, from.playbackSpeed, from.lastPositionUpdateTime)
                .setBufferedPosition(from.bufferedPosition)
                .setActions(from.actions or PlaybackState.ACTION_SET_RATING)
                .build(),
        )
        main.removeCallbacks(rest)
        if (playing) {
            if (!foreground && source != null) promote()
        } else {
            main.postDelayed(rest, REST_AFTER_MS)
        }
        applySilence()
        post()
    }

    // ---------------- 通知

    /** 暂停久了就退出前台，卡片留着，可以划掉 */
    private val rest = Runnable {
        if (foreground && !playing) {
            stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
            pushedNote = null
            post()
        }
    }

    private fun promote() {
        foreground = runCatching {
            startForeground(NOTE, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }.isSuccess
    }

    private fun post() {
        if (session == null) return
        val from = metadata
        val art = from?.let(::artOf)
        val mark = listOf(
            from?.getString(MediaMetadata.METADATA_KEY_TITLE), from?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            art?.width, art?.height, playing, foreground,
        )
        if (mark == pushedNote) return
        pushedNote = mark
        runCatching { notifications.notify(NOTE, note()) }
    }

    private fun note(): Notification {
        val from = metadata
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_olbyine)
            .setContentTitle(from?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: getString(R.string.app_name))
            .setContentText(from?.getString(MediaMetadata.METADATA_KEY_ARTIST))
            .setLargeIcon(from?.let(::artOf))
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setOngoing(playing)
        val token = session?.sessionToken ?: return builder.build()
        return builder
            .addAction(button(android.R.drawable.ic_media_previous, "上一首", ACTION_PREVIOUS))
            .addAction(
                if (playing) button(android.R.drawable.ic_media_pause, "暂停", ACTION_TOGGLE)
                else button(android.R.drawable.ic_media_play, "播放", ACTION_TOGGLE),
            )
            .addAction(button(android.R.drawable.ic_media_next, "下一首", ACTION_NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(token).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun button(icon: Int, title: String, action: String): Notification.Action {
        val intent = Intent(this, LockCardService::class.java).setAction(action)
        val pending = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), title, pending).build()
    }

    // ---------------- 静音音轨

    /**
     * ColorOS 只把真的在出声的应用当成正在播放的播放器（LyricBridge 在 ColorOS 17 上的实测），
     * 真正出声的是 Olbyine，所以助手放一条全是零的音轨让系统认得它。一小段静音交给系统循环，不占处理器。
     * 接着 USB 解码器时不放：多一条音轨会破坏原样输出。
     */
    private fun applySilence() {
        if (!(silenceAllowed && foreground && playing)) return stopSilence()
        if (silence != null) return
        silence = runCatching {
            val bytes = SILENCE_FRAMES * 2
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48_000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(bytes)
                .build()
                .apply {
                    write(ByteArray(bytes), 0, bytes)
                    setLoopPoints(0, SILENCE_FRAMES, -1)
                    play()
                }
        }.getOrNull()
    }

    private fun stopSilence() {
        silence?.runCatching { stop(); release() }
        silence = null
    }

    private companion object {
        const val SHOW = 1
        const val FAVORITE = 2
        const val SILENCE = 3
        const val REPLY_SHOWN = 1
        const val REPLY_FAVORITE = 2
        const val KEY_TOKEN = "token"
        const val KEY_OPEN = "open"
        const val KEY_FAVORITE = "favorite"
        const val KEY_SILENCE = "silence"

        const val KEY_LYRIC = "lyricInfo"
        const val KEY_REAL_TITLE = "olbyine.title"
        const val KEY_REAL_ARTIST = "olbyine.artist"
        const val CHANNEL = "card"
        const val NOTE = 1
        const val WAIT_SOURCE_MS = 5_000L
        const val REST_AFTER_MS = 10 * 60_000L
        const val SILENCE_FRAMES = 48_000

        const val ACTION_PREVIOUS = "com.olbyine.lockcard.PREVIOUS"
        const val ACTION_TOGGLE = "com.olbyine.lockcard.TOGGLE"
        const val ACTION_NEXT = "com.olbyine.lockcard.NEXT"
    }
}
