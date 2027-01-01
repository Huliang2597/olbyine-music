package com.olbyine.music.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.C
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.olbyine.music.data.Track
import com.olbyine.music.diagnostics.DiagnosticEvent
import com.olbyine.music.diagnostics.DiagnosticLogs
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.ArrayDeque
import kotlin.math.abs
import com.olbyine.music.diagnostics.VerboseLog

/** 让服务端播放器使用指定的随机顺序（int 数组 "order"，按播放先后列出队列下标）。 */
internal const val ACTION_SHUFFLE_ORDER = "com.olbyine.music.SHUFFLE_ORDER"
internal const val EXTRA_SHUFFLE_ORDER = "order"

/** 随机模式下实际的播放先后（队列下标），从时间线的 shuffle 顺序里读出来。 */
internal fun Player.playOrder(): IntArray? {
    val timeline = currentTimeline
    val count = timeline.windowCount
    if (count == 0) return null
    val out = IntArray(count)
    var index = timeline.getFirstWindowIndex(true)
    var n = 0
    while (index != C.INDEX_UNSET && n < count) {
        out[n++] = index
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
    }
    return if (n == count) out else null
}

data class PlaybackState(
    val connected: Boolean = false,
    val currentMediaId: String? = null,
    val currentIndex: Int = -1,
    val mediaItemCount: Int = 0,
    val queueIds: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val sampledAtElapsedMs: Long = SystemClock.elapsedRealtime(),
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = Player.STATE_IDLE,
    val playbackSpeed: Float = 1f,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffleEnabled: Boolean = false,
    /** 随机模式下的播放顺序（队列下标）；顺序播放时为空。 */
    val playOrder: List<Int> = emptyList(),
    val pendingSeekMs: Long? = null,
    val error: String? = null,
    val currentTitle: String? = null,
    val currentArtist: String? = null,
    val currentAlbum: String? = null,
    val currentArtwork: String? = null,
    val currentUri: String? = null,
    /** 队列里每一项播放器自己记的元数据，和 queueIds 一一对应；曲库里查不到的歌靠它在队列里显示。 */
    val queueMeta: List<QueueMeta> = emptyList(),
) {
    val isBuffering: Boolean get() = playWhenReady && playbackState == Player.STATE_BUFFERING

    fun estimatedPosition(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val base = pendingSeekMs ?: positionMs
        if (!isPlaying || pendingSeekMs != null) return base.coerceIn(0L, durationMs.coerceAtLeast(base))
        val advanced = base + ((nowElapsedMs - sampledAtElapsedMs).coerceAtLeast(0L) * playbackSpeed).toLong()
        return if (durationMs > 0L) advanced.coerceIn(0L, durationMs) else advanced.coerceAtLeast(0L)
    }
}

data class QueueMeta(
    val title: String?,
    val artist: String?,
    val album: String?,
    val artwork: String?,
    val uri: String?,
    val durationMs: Long,
)

class PlaybackConnection(context: Context) {
    private val appContext = context.applicationContext
    private val executor = ContextCompat.getMainExecutor(appContext)
    private val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
    private val controllerFuture: ListenableFuture<MediaController> =
        MediaController.Builder(appContext, token)
            .setConnectionHints(Bundle().apply { putBoolean(ListenTogetherSessionPolicy.INTERNAL_CONTROLLER_HINT, true) })
            .buildAsync()
    private var controller: MediaController? = null
    private val pendingActions = ArrayDeque<(MediaController) -> Unit>()
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()
    val usbBitPerfectState: StateFlow<UsbBitPerfectState> = UsbBitPerfectRuntime.state
    var requestTrack: ((Track, () -> Unit) -> Boolean)? = null
    var requestNext: (() -> Boolean)? = null
    var requestPrevious: (() -> Boolean)? = null
    var requestToggle: (() -> Boolean)? = null
    var requestSeek: (() -> Boolean)? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun positionUpdates(intervalMs: Long): Flow<Long> {
        require(intervalMs > 0L)
        return state.flatMapLatest { snapshot ->
            flow {
                emit(snapshot.estimatedPosition())
                while (snapshot.isPlaying) {
                    delay(intervalMs)
                    emit(state.value.estimatedPosition())
                }
            }
        }
    }

    init {
        controllerFuture.addListener(
            {
                runCatching { controllerFuture.get() }
                    .onSuccess { connected ->
                        controller = connected
                        connected.addListener(listener)
                        while (pendingActions.isNotEmpty()) pendingActions.removeFirst()(connected)
                        publish(connected, clearError = true)
                    }
                    .onFailure { error ->
                        DiagnosticLogs.record(DiagnosticEvent.PLAYBACK_CONNECTED, 0)
                        VerboseLog.e(TAG, "Media session connection failed", error)
                        _state.value = _state.value.copy(
                            connected = false,
                            error = "播放器暂时不可用",
                        )
                    }
            },
            executor,
        )
    }

    fun playQueue(tracks: List<Track>, startIndex: Int, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        val selected = tracks[startIndex.coerceIn(tracks.indices)]
        if (requestTrack?.invoke(selected) { playQueueDirect(tracks, startIndex, startPositionMs) } == true) return
        playQueueDirect(tracks, startIndex, startPositionMs)
    }

    fun playQueueDirect(tracks: List<Track>, startIndex: Int, startPositionMs: Long = 0L) {
        if (tracks.isEmpty()) return
        runWhenReady { player ->
            val safeIndex = startIndex.coerceIn(tracks.indices)
            player.setMediaItems(tracks.map(::mediaItem), safeIndex, startPositionMs.coerceAtLeast(0L))
            // 随机播放：新队列一开始就定好一份随机顺序，从选中的歌开始，之后「下一首」严格按这份顺序走
            if (player.shuffleModeEnabled) reshuffleFromCurrent(player, safeIndex)
            player.prepare()
            player.play()
        }
    }

    fun restoreQueue(tracks: List<Track>, startIndex: Int, positionMs: Long) {
        if (tracks.isEmpty()) return
        runWhenReady { player ->
            if (player.mediaItemCount != 0) return@runWhenReady
            val safeIndex = startIndex.coerceIn(tracks.indices)
            player.setMediaItems(tracks.map(::mediaItem), safeIndex, positionMs.coerceAtLeast(0L))
            if (player.shuffleModeEnabled) reshuffleFromCurrent(player, safeIndex)
            player.prepare()
            player.pause()
        }
    }

    fun togglePlayPause() {
        if (requestToggle?.invoke() == true) return
        togglePlayPauseDirect()
    }

    fun togglePlayPauseDirect() = runWhenReady { player ->
        if (player.playWhenReady && (player.playbackState == Player.STATE_READY ||
                player.playbackState == Player.STATE_BUFFERING)) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            player.prepare()
            player.play()
        }
    }

    fun play() = runWhenReady { it.play() }

    /** 队列里有歌又没在放时接着放；已经在放（包括正在缓冲）就不动它 */
    fun resumeIfPaused() = runWhenReady { player ->
        if (player.mediaItemCount == 0) return@runWhenReady
        val stopped = player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED
        if (player.playWhenReady && !stopped) return@runWhenReady
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        player.prepare()
        player.play()
    }

    fun pause() = runWhenReady { it.pause() }

    // 服务与应用内控制器共享主线程，避免错误事件先于 pause/stop 到达时漏掉提示。
    internal fun reportStalled(mediaId: String?, index: Int) {
        val snapshot = _state.value
        if (mediaId != null && snapshot.currentMediaId == mediaId && snapshot.currentIndex == index) {
            _state.value = snapshot.copy(error = "播放进度停滞，已保留当前位置", pendingSeekMs = null)
        }
    }

    fun retryCurrent() = runWhenReady { player ->
        val index = player.currentMediaItemIndex
        if (index in 0 until player.mediaItemCount) {
            player.seekTo(index, player.currentPosition.coerceAtLeast(0L))
            player.prepare()
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        if (requestSeek?.invoke() == true) return
        seekToDirect(positionMs)
    }

    fun seekToDirect(positionMs: Long) = runWhenReady { player ->
        val target = if (player.duration > 0L) positionMs.coerceIn(0L, player.duration) else positionMs.coerceAtLeast(0L)
        _state.value = _state.value.copy(pendingSeekMs = target, positionMs = target)
        player.seekTo(target)
    }

    fun skipNext() {
        if (requestNext?.invoke() == true) return
        runWhenReady { player ->
            if (player.hasNextMediaItem()) player.seekToNextMediaItem()
            else if (player.repeatMode != Player.REPEAT_MODE_OFF) player.seekTo(0, 0L)
        }
    }

    fun skipPrevious() {
        if (requestPrevious?.invoke() == true) return
        runWhenReady { player ->
            if (player.currentPosition > 3_000L) player.seekTo(0L)
            else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
            else player.seekTo(0L)
        }
    }

    fun playQueueIndex(index: Int) = runWhenReady { player ->
        if (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            val track = com.olbyine.music.data.Track(
                id = item.mediaId, uri = item.localConfiguration?.uri?.toString().orEmpty(),
                title = item.mediaMetadata.title?.toString().orEmpty(), artist = item.mediaMetadata.artist?.toString().orEmpty(), album = item.mediaMetadata.albumTitle?.toString().orEmpty(),
                durationMs = 0, displayName = item.mediaMetadata.title?.toString().orEmpty(), mimeType = null, sizeBytes = 0, coverPath = null,
                lyrics = null, wordLyrics = null, translationLyrics = null, romanLyrics = null, lyricsSource = null, lyricsFormat = null,
                lyricsConfidence = null, lyricsInstrumental = false, lyricsLookupAt = 0, lyricsLookupStatus = null, favorite = false, addedAt = 0,
            )
            val snapshot = (0 until player.mediaItemCount).map(player::getMediaItemAt)
            val action = {
                player.setMediaItems(snapshot, index, 0L)
                player.prepare()
                player.play()
            }
            if (requestTrack?.invoke(track, action) != true) {
                player.seekToDefaultPosition(index)
                player.prepare()
                player.play()
            }
        }
    }

    fun cycleRepeatMode() = runWhenReady { player ->
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() = runWhenReady { player ->
        val enable = !player.shuffleModeEnabled
        player.shuffleModeEnabled = enable
        if (enable) reshuffleFromCurrent(player)
    }

    fun setPlayMode(shuffle: Boolean, repeatMode: Int) = runWhenReady { player ->
        val turnOn = shuffle && !player.shuffleModeEnabled
        player.shuffleModeEnabled = shuffle
        player.repeatMode = repeatMode
        if (turnOn) reshuffleFromCurrent(player)
    }

    /** 打开随机时洗一次牌：当前这首排第一，其余随机，之后一直沿用这份顺序。 */
    private fun reshuffleFromCurrent(player: MediaController, current: Int = player.currentMediaItemIndex) {
        val count = player.mediaItemCount
        if (count < 2) return
        val first = current.coerceIn(0, count - 1)
        sendShuffleOrder(player, (listOf(first) + (0 until count).filter { it != first }.shuffled()).toIntArray())
    }

    private fun sendShuffleOrder(player: MediaController, order: IntArray) {
        if (order.size != player.mediaItemCount) return
        player.sendCustomCommand(
            SessionCommand(ACTION_SHUFFLE_ORDER, Bundle.EMPTY),
            Bundle().apply { putIntArray(EXTRA_SHUFFLE_ORDER, order) },
        )
    }

    /** 按 mediaId 的先后重建随机顺序（同一首歌出现多次时按出现次序对应）。 */
    private fun sendOrderByIds(player: MediaController, ids: List<String>) {
        val count = player.mediaItemCount
        val slots = HashMap<String, ArrayDeque<Int>>()
        for (i in 0 until count) slots.getOrPut(player.getMediaItemAt(i).mediaId) { ArrayDeque() }.addLast(i)
        val order = ArrayList<Int>(count)
        ids.forEach { id -> slots[id]?.pollFirst()?.let(order::add) }
        slots.values.forEach { rest -> order.addAll(rest) }
        sendShuffleOrder(player, order.toIntArray())
    }

    /**
     * 在「播放顺序」里把第 from 位挪到第 to 位：顺序播放时就是移动队列，
     * 随机播放时只改随机顺序，队列本身不动。
     */
    fun moveInPlayOrder(from: Int, to: Int) = runWhenReady { player ->
        val count = player.mediaItemCount
        if (from !in 0 until count || to !in 0 until count || from == to) return@runWhenReady
        if (!player.shuffleModeEnabled) {
            player.moveMediaItem(from, to)
            return@runWhenReady
        }
        val order = player.playOrder()?.toMutableList() ?: return@runWhenReady
        order.add(to, order.removeAt(from))
        sendShuffleOrder(player, order.toIntArray())
    }

    fun setPlaybackSpeed(speed: Float) = runWhenReady { player ->
        player.setPlaybackSpeed(speed.coerceIn(0.5f, 2f))
    }

    fun insertNext(tracks: List<Track>) = runWhenReady { player ->
        if (tracks.isEmpty()) return@runWhenReady
        val empty = player.mediaItemCount == 0
        val currentId = player.currentMediaItem?.mediaId
        // 随机模式下 ExoPlayer 会把新加的歌随机插进顺序里；记下原顺序，加完后把它们排到当前这首后面
        val beforeIds = if (!empty && player.shuffleModeEnabled) {
            player.playOrder()?.map { player.getMediaItemAt(it).mediaId }
        } else null
        val existing = (0 until player.mediaItemCount).filter { i -> i != player.currentMediaItemIndex && tracks.any { it.id == player.getMediaItemAt(i).mediaId } }
        existing.sortedDescending().forEach { player.removeMediaItem(it) }
        val at = if (empty) 0 else player.currentMediaItemIndex + 1
        val added = tracks.filter { empty || it.id != currentId }
        player.addMediaItems(at, added.map(::mediaItem))
        if (beforeIds != null && added.isNotEmpty()) {
            val addedIds = added.map(Track::id)
            val moved = addedIds.toSet()
            val desired = beforeIds.filterNot { it in moved && it != currentId }.toMutableList()
            desired.addAll((desired.indexOf(currentId) + 1).coerceAtLeast(0), addedIds)
            sendOrderByIds(player, desired)
        }
        if (empty) {
            player.prepare()
            player.play()
        }
    }

    fun enqueue(tracks: List<Track>) = runWhenReady { player ->
        if (tracks.isEmpty()) return@runWhenReady
        val empty = player.mediaItemCount == 0
        player.addMediaItems(tracks.map(::mediaItem))
        if (empty) {
            player.prepare()
            player.play()
        }
    }

    fun moveQueueItem(from: Int, to: Int) = runWhenReady { player ->
        if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount && from != to) player.moveMediaItem(from, to)
    }

    fun removeQueueIndex(index: Int) = runWhenReady { player ->
        if (index in 0 until player.mediaItemCount && index != player.currentMediaItemIndex) player.removeMediaItem(index)
    }

    fun reloadCurrent(quality: String? = null) = runWhenReady { player ->
        val index = player.currentMediaItemIndex
        val item = player.currentMediaItem ?: return@runWhenReady
        val uri = item.localConfiguration?.uri ?: return@runWhenReady
        val position = player.currentPosition
        val playing = player.playWhenReady
        val fresh = uri.buildUpon().clearQuery()
            .apply {
                if (uri.getQueryParameter("lx") == "1") appendQueryParameter("lx", "1")
                if (quality != null) appendQueryParameter("q", quality)
            }
            .appendQueryParameter("r", System.currentTimeMillis().toString()).build()
        player.replaceMediaItem(index, item.buildUpon().setUri(fresh).build())
        player.seekTo(index, position)
        player.prepare()
        player.playWhenReady = playing
    }

    /**
     * 要改 [track] 的源文件时用：正在放它、或前后就是它（已经提前打开了），先让播放器松开文件再执行 [block]，
     * 完事从原来的位置接着放。
     */
    suspend fun releasing(track: Track, block: suspend () -> Unit) {
        val held = withContext(Dispatchers.Main) {
            controller?.takeIf { player ->
                player.playbackState != Player.STATE_IDLE &&
                    listOf(player.previousMediaItemIndex, player.currentMediaItemIndex, player.nextMediaItemIndex).any { index ->
                        index in 0 until player.mediaItemCount && player.getMediaItemAt(index).let { item ->
                            item.mediaId == track.id || item.localConfiguration?.uri?.toString() == track.uri
                        }
                    }
            }?.also { it.stop() }
        }
        if (held == null) return block()
        delay(RELEASE_MS)
        try {
            block()
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { held.prepare() }
        }
    }

    /** 歌曲信息改过之后，队列里这首歌的歌名、封面一起换掉，不打断播放 */
    fun refreshTrack(track: Track) = runWhenReady { player ->
        val fresh = mediaItem(track).mediaMetadata
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            if (item.mediaId == track.id && item.localConfiguration != null && item.mediaMetadata != fresh) {
                player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(fresh).build())
            }
        }
        metaIds = emptyList()
    }

    fun removeTrack(mediaId: String) = runWhenReady { player ->
        val index = (0 until player.mediaItemCount).firstOrNull {
            player.getMediaItemAt(it).mediaId == mediaId
        } ?: return@runWhenReady
        player.removeMediaItem(index)
    }

    private fun runWhenReady(action: (MediaController) -> Unit) {
        val active = controller
        if (active != null) action(active) else pendingActions.addLast(action)
    }

    private fun publish(player: MediaController, clearError: Boolean = false) {
        val duration = player.duration.takeIf { it > 0L } ?: 0L
        val ids = queueIdsOf(player)
        _state.value = PlaybackState(
            connected = true,
            currentMediaId = player.currentMediaItem?.mediaId,
            currentIndex = player.currentMediaItemIndex,
            mediaItemCount = player.mediaItemCount,
            queueIds = ids,
            durationMs = duration,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            bufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L),
            sampledAtElapsedMs = SystemClock.elapsedRealtime(),
            isPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady,
            playbackState = player.playbackState,
            playbackSpeed = player.playbackParameters.speed,
            repeatMode = player.repeatMode,
            shuffleEnabled = player.shuffleModeEnabled,
            playOrder = if (player.shuffleModeEnabled) player.playOrder()?.toList().orEmpty() else emptyList(),
            pendingSeekMs = _state.value.pendingSeekMs?.takeUnless {
                player.playbackState != Player.STATE_BUFFERING || player.playerError != null ||
                    player.currentMediaItemIndex != _state.value.currentIndex ||
                    player.currentMediaItem?.mediaId != _state.value.currentMediaId ||
                    abs(player.currentPosition.coerceAtLeast(0L) - it) <= SEEK_SETTLED_TOLERANCE_MS
            },
            error = if (clearError) null else _state.value.error,
            currentTitle = player.currentMediaItem?.mediaMetadata?.let { it.extras?.getString("olbyine.title") ?: it.title?.toString() },
            currentArtist = player.currentMediaItem?.mediaMetadata?.let { it.extras?.getString("olbyine.artist") ?: it.artist?.toString() },
            currentAlbum = player.currentMediaItem?.mediaMetadata?.albumTitle?.toString(),
            currentArtwork = player.currentMediaItem?.mediaMetadata?.artworkUri?.toString(),
            currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString(),
            queueMeta = queueMetaOf(player, ids),
        )
    }

    private var idsFrom: androidx.media3.common.Timeline? = null
    private var idsCache: List<String> = emptyList()

    /** 播放列表没换过就沿用上一次的编号，暂停、缓冲、换句这些事件不用再把整条队列读一遍 */
    private fun queueIdsOf(player: MediaController): List<String> {
        val timeline = player.currentTimeline
        if (timeline === idsFrom && idsCache.size == player.mediaItemCount) return idsCache
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        idsFrom = timeline
        if (ids != idsCache) idsCache = ids
        return idsCache
    }

    private var metaIds: List<String> = emptyList()
    private var metaCache: List<QueueMeta> = emptyList()

    /** 队列没变时沿用上一次的结果，免得每个播放事件都把整条队列的元数据重读一遍。 */
    private fun queueMetaOf(player: MediaController, ids: List<String>): List<QueueMeta> {
        if (ids == metaIds && metaCache.size == ids.size) return metaCache
        val out = ids.indices.map { i ->
            val item = player.getMediaItemAt(i)
            val md = item.mediaMetadata
            QueueMeta(
                title = md.extras?.getString("olbyine.title") ?: md.title?.toString(),
                artist = md.extras?.getString("olbyine.artist") ?: md.artist?.toString(),
                album = md.albumTitle?.toString(),
                artwork = md.artworkUri?.toString(),
                uri = item.localConfiguration?.uri?.toString(),
                durationMs = md.durationMs ?: 0L,
            )
        }
        metaIds = ids
        metaCache = out
        return out
    }

    private fun mediaItem(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .apply {
                if (track.durationMs > 0) setDurationMs(track.durationMs)
                val media = track.uri.substringBefore("#cue=")
                val artwork = track.coverPath?.let { Uri.fromFile(File(it)) }
                    ?: track.artworkUrl?.let(Uri::parse)
                    ?: if (media.startsWith("content://") || media.startsWith("file://") || com.olbyine.music.data.RemoteCovers.handles(media)) {
                        EmbeddedArtworkProvider.uriFor(appContext.packageName, media)
                    } else null
                artwork?.let(::setArtworkUri)
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.uri.substringBefore("#cue="))
            .apply {
                if (track.mimeType == androidx.media3.common.MimeTypes.APPLICATION_M3U8) setMimeType(track.mimeType)
                if (track.cueEndMs > track.cueStartMs) {
                    setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(track.cueStartMs)
                            .setEndPositionMs(track.cueEndMs)
                            .build(),
                    )
                }
            }
            .setMediaMetadata(metadata)
            .build()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val active = controller ?: return
            // 只换了对外显示的歌名（车机、通知栏歌词每句一次），界面用不到，不用刷新
            if (events.size() == 1 && events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) return
            publish(active, clearError = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                active.isPlaying || (active.playerError == null && active.playWhenReady &&
                    active.playbackState == Player.STATE_BUFFERING))
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                _state.value = _state.value.copy(pendingSeekMs = null)
                DiagnosticLogs.record(DiagnosticEvent.PLAYBACK_SEEK)
            }
            controller?.let(::publish)
        }

        override fun onPlayerError(error: PlaybackException) {
            DiagnosticLogs.record(DiagnosticEvent.PLAYBACK_ERROR, error.errorCode)
            VerboseLog.e(TAG, "Playback failed: ${error.errorCodeName} (${error.errorCode})", error)
            _state.value = _state.value.copy(error = reasonOf(error))
        }
    }

    /** 取地址时给出的中文原因原样告诉用户（会员、版权、没权限…），别都说成「无法播放」 */
    private fun reasonOf(error: PlaybackException): String {
        val told = generateSequence<Throwable>(error.cause) { it.cause }.take(6).mapNotNull { it.message }
            .firstOrNull { text -> text.length <= 80 && text.any { it in '\u4e00'..'\u9fff' } }
        return when {
            told != null -> told
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连不上，这首歌暂时放不了"
            else -> "无法播放此歌曲"
        }
    }

    private companion object {
        /** 播放器停下后，读文件的线程还要一小会儿才关掉文件 */
        const val RELEASE_MS = 250L
        const val TAG = "OlbyinePlayback"
        const val SEEK_SETTLED_TOLERANCE_MS = 350L
    }
}
