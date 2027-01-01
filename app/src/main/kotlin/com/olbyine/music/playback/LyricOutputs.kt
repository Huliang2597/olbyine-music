package com.olbyine.music.playback

import com.olbyine.music.ui.notice
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.core.app.NotificationCompat
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.MainActivity
import com.olbyine.music.R
import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.UserSettings
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
internal class LyricNotificationProvider(context: Context) : DefaultMediaNotificationProvider(context) {
    @Volatile var lyric: String? = null

    init {
        setSmallIcon(R.drawable.ic_stat_olbyine)
    }

    override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? =
        metadata.extras?.getString(EXTRA_TITLE) ?: super.getNotificationContentTitle(metadata)

    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? =
        lyric?.takeIf(String::isNotBlank)
            ?: metadata.extras?.getString(EXTRA_ARTIST)
            ?: super.getNotificationContentText(metadata)

    /** media3 不给通知标类别；有的系统（红魔）要标成播放控制才当音乐放进控制中心和岛 */
    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory,
    ): IntArray {
        builder.setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        return super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
    }

    companion object {
        const val EXTRA_TITLE = "olbyine.title"
        const val EXTRA_ARTIST = "olbyine.artist"
    }
}

/** 车机、通知栏上用歌词顶替的歌名和歌手。只盖在对外的媒体信息上，播放列表里的歌不动 */
internal data class LyricMetadata(
    val mediaId: String,
    val title: String,
    val artist: String,
    val originalTitle: String,
    val originalArtist: String,
)

@OptIn(UnstableApi::class)
internal class LyricOutputs(
    private val context: Context,
    private val notificationProvider: LyricNotificationProvider,
    private val refreshNotification: () -> Unit,
    private val showMetadata: (LyricMetadata?) -> Unit,
    private val showLockScreen: (LockScreenLyricInfo?) -> Unit,
    private val loadCover: (Uri) -> ListenableFuture<Bitmap>,
    private val player: () -> Player?,
) {
    private val app = context.applicationContext as OlbyineApplication
    private val handler = Handler(Looper.getMainLooper())
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private var document = LyricsDocument.Empty
    private var settings = UserSettings()
    private var lineIndex = Int.MIN_VALUE
    private var lineKey: String? = null
    private var widgetUpdatedAt = 0L
    @Volatile private var widgetPlaylists: List<WidgetPlaylistEntry> = emptyList()
    private val widgets = LyricsWidgetRenderer(context)
    private var scope: CoroutineScope? = null
    private var live: Live? = null
    private var liveShown = false
    private var livePostedAt = 0L
    private var island: LyricIsland? = null
    private var islandAsked = false
    private var coverKey: String? = null
    private var cover: Bitmap? = null
    private val lockScreenSupported by lazy { lockScreenLyricsSupported() }
    private var lockKey: LockKey? = null
    private var lockTrack: String? = null
    private var lockGeneration = 0
    private var lockJob: Job? = null
    private var running = false
    private val floating = FloatingLyrics(context, player)
    private val lyricon = LyriconOutput(context)

    private val tick = object : Runnable {
        override fun run() {
            update(force = false)
            if (player()?.isPlaying == true) handler.postDelayed(this, TICK_MS)
            else running = false
        }
    }

    fun start(scope: CoroutineScope) {
        active = this
        this.scope = scope
        FloatingLyrics.active = floating
        floating.onModeChanged = { app.settings.setFloatingLyricsMode(it) }
        floating.onLockChanged = { app.settings.setFloatingLyricsLocked(it) }
        floating.onClosed = { app.settings.setFloatingLyrics(false) }
        ensureChannel()
        scope.launch { app.listenTogether.state.map { it.room != null }.distinctUntilChanged().collect { update(force = true) } }
        scope.launch {
            kotlinx.coroutines.flow.combine(app.musicLibrary.playlists, app.musicLibrary.tracks) { playlists, tracks ->
                widgetPlaylistEntries(playlists, tracks, context.packageName)
            }.flowOn(kotlinx.coroutines.Dispatchers.Default).distinctUntilChanged().collect {
                widgetPlaylists = it
                player()?.let { p -> renderWidget(p, full = true) }
            }
        }
        scope.launch {
            app.lyricsHub.document.collect {
                document = it
                floating.document = it
                widgets.setDocument(it, settings.lyricWordByWord)
                floating.refresh()
                update(force = true)
            }
        }
        scope.launch {
            app.settings.settings.collect {
                val before = settings
                settings = it
                if (before.lyricWordByWord != it.lyricWordByWord) widgets.setDocument(document, it.lyricWordByWord)
                if (before.statusBarLyricsEnabled && !it.statusBarLyricsEnabled) cancelLive()
                floating.apply(it.floatingLyrics, it.floatingLyricsMode, it.floatingLyricsLocked, it.lyricOffsetMs, it.lyricTranslation, it.floatingLyricsColor)
                update(force = true)
            }
        }
    }

    fun onPlayerChanged() {
        update(force = true)
        floating.refresh()
        if (player()?.isPlaying == true && !running) {
            running = true
            handler.postDelayed(tick, TICK_MS)
        }
    }

    /** 从头再连一次词幕 */
    fun reconnectLyricon() {
        lyricon.stop()
        update(force = true)
    }

    fun stop() {
        if (active === this) active = null
        if (FloatingLyrics.active === floating) FloatingLyrics.active = null
        floating.release()
        lyricon.stop()
        widgets.release()
        handler.removeCallbacks(tick)
        running = false
        cancelLive()
    }

    private fun update(force: Boolean) {
        val player = player() ?: return
        lyricon.sync(player, document, settings)
        if (force) syncLockScreen(player)
        val item = player.currentMediaItem
        val id = item?.mediaId
        val playing = player.isPlaying
        val synced = id != null && document.trackId == id && document.isSynchronized && document.lines.isNotEmpty()
        val position = player.currentPosition + settings.lyricOffsetMs
        val index = if (synced) document.lineIndexAt(position) else -1
        val line = document.lines.getOrNull(index)?.takeIf { it.text.isNotBlank() }
        var next: LyricLine? = null
        if (synced) {
            for (k in index + 1 until document.lines.size) if (document.lines[k].text.isNotBlank()) { next = document.lines[k]; break }
        }
        val key = "$id|$index"
        if (force || key != lineKey) {
            lineKey = key
            lineIndex = index
            val text = line?.text
            val wanted = if (settings.notificationLyrics && playing) text else null
            if (wanted != notificationProvider.lyric) {
                notificationProvider.lyric = wanted
                refreshNotification()
            }
            if (settings.statusBarLyricsEnabled && playing && line != null) {
                val liveKey = "$key|${settings.lyricTranslation}|${line.text}"
                if (live?.key != liveKey) live = liveFor(liveKey, line, next?.text, item)
                postLive(position)
            } else cancelLive()
            showMetadata(
                when {
                    settings.bluetoothLyrics -> lyricMetadata(item, text, line?.translation?.takeIf { settings.lyricTranslation }, asTitle = true)
                    settings.notificationLyrics -> lyricMetadata(item, if (playing) text else null, null, asTitle = false)
                    else -> null
                },
            )
            renderWidget(player, full = true)
            return
        }
        if (playing) postLive(position)
        // 小组件的逐帧刷新由渲染线程自己驱动；这里每秒补一次播放位置采样，顺便在亮屏后把循环唤醒
        if (playing && hasWidgets && SystemClock.uptimeMillis() - widgetUpdatedAt >= WIDGET_SAMPLE_MS) {
            renderWidget(player, full = false)
        }
    }

    private fun ensureChannel() {
        if (notifications.getNotificationChannel(CHANNEL) != null) return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.notification_lyrics_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.notification_lyrics_channel_description)
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            },
        )
    }

    /** 状态栏胶囊、流体云、超级岛正在显示的这一句 */
    private class Live(val key: String, val line: LyricLine, val text: String, val lyric: IslandLyric, val artwork: Uri?) {
        var island: LyricIsland? = null
        var pieces: List<IslandPiece> = emptyList()
        var shown = -1
    }

    private fun liveFor(key: String, line: LyricLine, next: String?, item: MediaItem?): Live {
        // 前面的空白去掉，唱到第几个字才对得上
        val text = line.text.replace('\n', ' ').trim()
        val metadata = item?.mediaMetadata
        val translation = line.translation?.takeIf { settings.lyricTranslation && it.isNotBlank() }
        return Live(
            key, line, text,
            IslandLyric(
                line = text,
                below = (translation ?: next)?.replace('\n', ' ')?.trim(),
                title = metadata?.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: metadata?.title?.toString().orEmpty(),
                artist = metadata?.extras?.getString(LyricNotificationProvider.EXTRA_ARTIST) ?: metadata?.artist?.toString().orEmpty(),
            ),
            metadata?.artworkUri,
        )
    }

    /** 长句放不下时按唱到的位置一段一段换。只有换段、换句、封面到了才发通知 */
    private fun postLive(position: Long, force: Boolean = false) {
        val current = live ?: return
        val kind = island ?: return resolveIsland()
        if (current.island != kind) {
            current.island = kind
            current.pieces = IslandText.pieces(current.text, kind.left, kind.right)
            current.shown = -1
        }
        if (current.pieces.isEmpty()) return
        val sung = IslandText.sungCharacters(current.line, current.text, position)
        val index = current.pieces.indexOfLast { it.start <= sung }.coerceAtLeast(0)
        if (!force && index == current.shown) return
        // 同一句里换段不要太密，系统会丢掉发得太快的通知
        if (!force && current.shown >= 0 && SystemClock.uptimeMillis() - livePostedAt < LIVE_MIN_INTERVAL_MS) return
        current.shown = index
        livePostedAt = SystemClock.uptimeMillis()
        ensureCover(current.artwork)
        showLive(current, kind, current.pieces[index], sung)
    }

    private fun showLive(live: Live, kind: LyricIsland, piece: IslandPiece, sung: Int) {
        val lyric = live.lyric
        val art = cover
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(if (Build.VERSION.SDK_INT >= 36) R.drawable.ic_stat_olbyine_live else R.drawable.ic_stat_olbyine)
            .setContentTitle(lyric.line)
            .setContentText(lyric.below ?: lyric.song)
            .setSubText(lyric.song.takeIf { lyric.below != null && it.isNotBlank() })
            .setTicker(lyric.line)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(openApp())
        if (Build.VERSION.SDK_INT >= 36) {
            // 标准胶囊只有右侧能放字；两侧都能放的系统认不出模板时也会退回到这里
            val chip = if (kind == LyricIsland.STANDARD) piece else {
                IslandText.pieces(live.text, 0, LyricIsland.STANDARD.right).let { all -> all.lastOrNull { it.start <= sung } ?: all.first() }
            }
            builder.setShortCriticalText(chip.right)
            builder.extras.putBoolean("android.requestPromotedOngoing", true)
            if (art != null) builder.setLargeIcon(art)
        }
        when (kind) {
            LyricIsland.STANDARD -> Unit
            LyricIsland.FLUID_CLOUD -> FluidCloudTemplate.attach(
                builder, lyric, piece,
                if (art != null) Icon.createWithBitmap(art) else Icon.createWithResource(context, R.drawable.ic_stat_olbyine_live),
            )
            LyricIsland.SUPER_ISLAND -> SuperIslandTemplate.attach(builder, lyric, piece, art)
        }
        val notification = builder.build()
        notification.flags = notification.flags or FLYME_ALWAYS_SHOW_TICKER or FLYME_ONLY_UPDATE_TICKER
        runCatching { notifications.notify(LIVE_ID, notification) }
        liveShown = true
    }

    /** 这台手机用哪种岛。要跨进程问系统，放后台；每次重新开始显示时再问一次，用户可能刚改过权限 */
    private fun resolveIsland() {
        if (islandAsked) return
        islandAsked = true
        scope?.launch {
            val kind = withContext(Dispatchers.Default) { LyricIsland.current(context) }
            island = kind
            player()?.let { postLive(it.currentPosition + settings.lyricOffsetMs) }
        }
    }

    private fun ensureCover(uri: Uri?) {
        val key = uri?.toString()
        if (key == coverKey) return
        coverKey = key
        cover = null
        uri ?: return
        scope?.launch {
            val small = withContext(Dispatchers.IO) { runCatching { roundedCover(loadCover(uri).get()) }.getOrNull() } ?: return@launch
            if (coverKey != key) return@launch
            cover = small
            if (liveShown) player()?.let { postLive(it.currentPosition + settings.lyricOffsetMs, force = true) }
        }
    }

    private fun cancelLive() {
        live = null
        if (!liveShown) return
        notifications.cancel(LIVE_ID)
        liveShown = false
        island = null
        islandAsked = false
    }

    private class LockKey(val item: MediaItem, val document: LyricsDocument, val offset: Long, val translation: Boolean, val words: Boolean) {
        fun same(other: LockKey?): Boolean = other != null && other.item.mediaId == item.mediaId && other.document === document &&
            other.item.mediaMetadata == item.mediaMetadata && other.offset == offset && other.translation == translation && other.words == words
    }

    /** ColorOS 的锁屏岛和锁屏歌词页。换歌、歌词到了、相关设置变了才重新发，整首歌一次发完 */
    private fun syncLockScreen(player: Player) {
        val item = player.currentMediaItem
        if (item?.mediaId != lockTrack) {
            lockTrack = item?.mediaId
            lockGeneration++
        }
        val key = item?.takeIf { settings.lockScreenLyrics && lockScreenSupported && document.trackId == it.mediaId && document.lines.isNotEmpty() }
            ?.let { LockKey(it, document, settings.lyricOffsetMs, settings.lyricTranslation, settings.lyricWordByWord) }
        if (key == null) {
            if (lockKey != null) showLockScreen(null)
            lockKey = null
            lockJob?.cancel()
            return
        }
        if (key.same(lockKey)) return
        lockKey = key
        lockJob?.cancel()
        val metadata = key.item.mediaMetadata
        val song = LockScreenLyrics.Song(
            key.item.mediaId,
            metadata.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: metadata.title?.toString().orEmpty(),
            metadata.extras?.getString(LyricNotificationProvider.EXTRA_ARTIST) ?: metadata.artist?.toString().orEmpty(),
            metadata.albumTitle?.toString().orEmpty(),
            player.duration.takeIf { it > 0 } ?: metadata.durationMs ?: 0L,
        )
        val generation = lockGeneration
        lockJob = scope?.launch {
            val info = withContext(Dispatchers.Default) {
                LockScreenLyrics.build(song, key.document, key.offset, key.translation, key.words, generation, context.packageName)
            }
            showLockScreen(info)
        }
    }

    /** 这一句该顶替成什么；没有歌词时为空，显示原来的歌名和歌手 */
    private fun lyricMetadata(item: MediaItem?, lyric: String?, translation: String?, asTitle: Boolean): LyricMetadata? {
        if (item == null || lyric.isNullOrBlank()) return null
        val metadata = item.mediaMetadata
        val title = metadata.title?.toString().orEmpty()
        val artist = metadata.artist?.toString().orEmpty()
        return LyricMetadata(
            mediaId = item.mediaId,
            title = if (asTitle) lyric else title,
            artist = if (asTitle) translation?.takeIf(String::isNotBlank) ?: "$title · $artist" else lyric,
            originalTitle = title,
            originalArtist = artist,
        )
    }

    private var hasWidgets = true

    private fun renderWidget(player: Player, full: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = WidgetKind.entries.associateWith { kind ->
            runCatching { manager.getAppWidgetIds(ComponentName(context, kind.provider)) }.getOrDefault(IntArray(0))
        }
        hasWidgets = ids.values.any { it.isNotEmpty() }
        if (!hasWidgets) return
        if (!full && power?.isInteractive == false) return
        widgetUpdatedAt = SystemClock.uptimeMillis()
        val item = player.currentMediaItem
        val metadata = item?.mediaMetadata
        val title = metadata?.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: metadata?.title?.toString()
        val artist = metadata?.extras?.getString(LyricNotificationProvider.EXTRA_ARTIST) ?: metadata?.artist?.toString()
        val position = player.currentPosition + settings.lyricOffsetMs
        val synced = item?.mediaId != null && document.trackId == item.mediaId && document.isSynchronized
        val lyricLine = if (synced) document.lines.getOrNull(document.lineIndexAt(position))?.text else null
        widgets.submit(
            WidgetSnapshot(
                ids = ids,
                style = settings.widgetStyle,
                fps = settings.widgetFps,
                title = title ?: context.getString(R.string.widget_idle_title),
                artist = artist ?: context.getString(R.string.widget_idle_subtitle),
                artwork = metadata?.artworkUri,
                track = item?.mediaId,
                playing = player.isPlaying,
                positionMs = position,
                sampledAt = SystemClock.uptimeMillis(),
                durationMs = player.duration.takeIf { it > 0 } ?: metadata?.durationMs ?: 0L,
                translation = settings.lyricTranslation,
                lyricLine = lyricLine,
                queue = if (ids[WidgetKind.QUEUE]?.isNotEmpty() == true) widgetQueue(player) else emptyList(),
                playlists = widgetPlaylists,
            ),
            full,
        )
    }

    /** 播放顺序里排在当前歌后面的歌（随机播放时按随机顺序，列表循环时绕回开头）。 */
    private fun widgetQueue(player: Player): List<WidgetQueueEntry> {
        val count = player.mediaItemCount
        if (count <= 1) return emptyList()
        val order = player.playOrder() ?: IntArray(count) { it }
        val at = order.indexOf(player.currentMediaItemIndex)
        if (at < 0) return emptyList()
        val wrap = player.repeatMode == Player.REPEAT_MODE_ALL
        val out = ArrayList<WidgetQueueEntry>(6)
        var step = 1
        while (out.size < 6 && step < count) {
            val k = at + step
            if (k >= count && !wrap) break
            val index = order[k % count]
            val meta = player.getMediaItemAt(index).mediaMetadata
            out += WidgetQueueEntry(
                index = index,
                title = meta.extras?.getString(LyricNotificationProvider.EXTRA_TITLE) ?: meta.title?.toString().orEmpty(),
                artist = meta.extras?.getString(LyricNotificationProvider.EXTRA_ARTIST) ?: meta.artist?.toString().orEmpty(),
                artwork = meta.artworkUri,
            )
            step++
        }
        return out
    }

    fun refreshWidgets() {
        handler.post {
            widgets.invalidate()
            update(force = true)
        }
    }

    private fun roundedCover(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888)
        val scale = COVER_PX.toFloat() / minOf(source.width, source.height)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply {
                setScale(scale, scale)
                postTranslate((COVER_PX - source.width * scale) / 2f, (COVER_PX - source.height * scale) / 2f)
            })
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        Canvas(output).drawRoundRect(RectF(0f, 0f, COVER_PX.toFloat(), COVER_PX.toFloat()), COVER_PX * .2f, COVER_PX * .2f, paint)
        return output
    }

    private fun openApp(): PendingIntent = MainActivity.openPlayerIntent(context)

    companion object {
        @Volatile internal var active: LyricOutputs? = null
        private const val CHANNEL = "lyrics_status"
        private const val LIVE_ID = 0x4C59
        private const val TICK_MS = 120L
        private const val WIDGET_SAMPLE_MS = 1_000L
        private const val LIVE_MIN_INTERVAL_MS = 450L
        private const val COVER_PX = 160

        /** 锁屏岛、锁屏歌词页从 ColorOS 16 开始有 */
        internal fun lockScreenLyricsSupported(): Boolean = Build.VERSION.SDK_INT >= 36 && ColorOsMediaWhitelist.isColorOs()

        private const val FLYME_ALWAYS_SHOW_TICKER = 0x1000000
        private const val FLYME_ONLY_UPDATE_TICKER = 0x2000000
    }
}

/** 所有 Olbyine 小组件的公共行为：添加、调整尺寸时让渲染器按当前样式重画。 */
open class OlbyineWidgetProvider(private val initialLayout: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, initialLayout)
        LyricsWidgetProvider.bindActions(context, views)
        manager.updateAppWidget(appWidgetIds, views)
        LyricOutputs.active?.refreshWidgets()
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        LyricOutputs.active?.refreshWidgets()
    }
}

class NowPlayingWidgetProvider : OlbyineWidgetProvider(R.layout.widget_now_playing)

class QueueWidgetProvider : OlbyineWidgetProvider(R.layout.widget_queue)

class PlaylistsWidgetProvider : OlbyineWidgetProvider(R.layout.widget_playlists)

class LyricsWidgetProvider : OlbyineWidgetProvider(R.layout.widget_lyrics) {
    companion object {
        internal fun bindActions(context: Context, views: RemoteViews) {
            fun action(name: String, code: Int) = PendingIntent.getBroadcast(
                context,
                code,
                Intent(context, WidgetActionReceiver::class.java).setAction(name),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val locked = (context.applicationContext as? OlbyineApplication)?.listenTogether?.state?.value?.room != null
            views.setViewVisibility(R.id.widget_previous, if (locked) android.view.View.INVISIBLE else android.view.View.VISIBLE)
            views.setViewVisibility(R.id.widget_next, if (locked) android.view.View.INVISIBLE else android.view.View.VISIBLE)
            views.setOnClickPendingIntent(R.id.widget_previous, action(WidgetActionReceiver.PREVIOUS, 1))
            views.setOnClickPendingIntent(R.id.widget_toggle, action(WidgetActionReceiver.TOGGLE, 2))
            views.setOnClickPendingIntent(R.id.widget_next, action(WidgetActionReceiver.NEXT, 3))
            views.setOnClickPendingIntent(
                android.R.id.background,
                MainActivity.openPlayerIntent(context),
            )
        }
    }
}

class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PINNED) {
            pinnedAt = SystemClock.uptimeMillis()
            notice(context, "已添加歌词小组件")
            LyricOutputs.active?.refreshWidgets()
            return
        }
        val playback = (context.applicationContext as? OlbyineApplication)?.playback ?: return
        val pending = goAsync()
        when (intent.action) {
            TOGGLE -> playback.togglePlayPause()
            PLAY_INDEX -> intent.getIntExtra(EXTRA_INDEX, -1).takeIf { it >= 0 }?.let(playback::playQueueIndex)
            PLAY_PLAYLIST -> {
                val app = context.applicationContext as OlbyineApplication
                val id = intent.getStringExtra(EXTRA_PLAYLIST)
                val library = app.musicLibrary.tracks.value
                val tracks = if (id == FAVORITES_ID) library.filter { it.favorite } else {
                    val byId = library.associateBy { it.id }
                    app.musicLibrary.playlists.value.firstOrNull { it.id == id }?.trackIds?.mapNotNull(byId::get).orEmpty()
                }
                if (tracks.isNotEmpty()) playback.playQueue(tracks, 0)
            }
            NEXT -> playback.skipNext()
            PREVIOUS -> playback.skipPrevious()
        }
        Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 1_500)
    }

    companion object {
        const val TOGGLE = "com.olbyine.music.widget.TOGGLE"
        const val NEXT = "com.olbyine.music.widget.NEXT"
        const val PREVIOUS = "com.olbyine.music.widget.PREVIOUS"
        const val PINNED = "com.olbyine.music.widget.PINNED"
        const val PLAY_INDEX = "com.olbyine.music.widget.PLAY_INDEX"
        const val PLAY_PLAYLIST = "com.olbyine.music.widget.PLAY_PLAYLIST"
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_PLAYLIST = "playlist"
        internal const val FAVORITES_ID = "__favorites__"

        internal fun playIndexIntent(context: Context, slot: Int, index: Int): PendingIntent = PendingIntent.getBroadcast(
            context,
            100 + slot,
            Intent(context, WidgetActionReceiver::class.java).setAction(PLAY_INDEX).putExtra(EXTRA_INDEX, index),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        internal fun playPlaylistIntent(context: Context, slot: Int, id: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            200 + slot,
            Intent(context, WidgetActionReceiver::class.java).setAction(PLAY_PLAYLIST).putExtra(EXTRA_PLAYLIST, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        @Volatile private var pinnedAt = 0L

        fun pinnedRecently(): Boolean = pinnedAt != 0L && SystemClock.uptimeMillis() - pinnedAt < 10_000

        fun pinnedCallback(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            9,
            Intent(context, WidgetActionReceiver::class.java).setAction(PINNED),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
        )
    }
}

/** 歌单小组件的数据：「我喜欢」排第一，然后是用户歌单；封面取前几首歌各自的封面。 */
private fun widgetPlaylistEntries(
    playlists: List<com.olbyine.music.data.Playlist>,
    tracks: List<com.olbyine.music.data.Track>,
    packageName: String,
): List<WidgetPlaylistEntry> {
    val byId = tracks.associateBy { it.id }
    fun artworks(list: List<com.olbyine.music.data.Track>) =
        list.asSequence().mapNotNull { trackArtworkUri(it, packageName) }.distinct().take(4).toList()
    val out = ArrayList<WidgetPlaylistEntry>()
    val favorites = tracks.filter { it.favorite }
    if (favorites.isNotEmpty()) {
        out += WidgetPlaylistEntry(WidgetActionReceiver.FAVORITES_ID, "我喜欢", favorites.size, artworks(favorites.take(24)))
    }
    for (playlist in playlists) {
        val items = playlist.trackIds.asSequence().take(24).mapNotNull(byId::get).toList()
        out += WidgetPlaylistEntry(playlist.id, playlist.name, playlist.trackIds.size, artworks(items))
        if (out.size >= 8) break
    }
    return out
}

/** 和 PlaybackConnection 给 MediaItem 设封面的规则一致：本地封面文件 → 在线封面 → 内嵌封面。 */
private fun trackArtworkUri(track: com.olbyine.music.data.Track, packageName: String): android.net.Uri? {
    track.coverPath?.let { return android.net.Uri.fromFile(File(it)) }
    track.artworkUrl?.let { return android.net.Uri.parse(it) }
    val media = track.uri.substringBefore("#cue=")
    return if (media.startsWith("content://") || media.startsWith("file://") || com.olbyine.music.data.RemoteCovers.handles(media)) EmbeddedArtworkProvider.uriFor(packageName, media) else null
}
