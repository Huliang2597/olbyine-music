package com.olbyine.music.playback

import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.olbyine.music.diagnostics.VerboseLog
import com.olbyine.music.playback.usb.UsbAudioDriver

internal const val STREAM_REBUFFER_MS = 3_500

/**
 * 只在播放器应用线程工作。READY 和 BUFFERING 之间抖动时，状态变化不代表扬声器有进度。
 * 同一播放器只挂一个任务，切歌、用户定位、失去播放意图或更换播放器时撤销。
 */
internal class PlaybackRecovery(
    private val player: Player,
    private val handler: Handler,
    private val onStalled: () -> Unit,
) : Player.Listener {
    private var index = -1
    private var mediaId: String? = null
    private var uri: Uri? = null
    private var pendingError: PlaybackException? = null
    private var checking = false
    private var errors = 0
    private var stalls = 0
    private var position = 0L
    private var buffered = 0L
    private var lastProgress = 0L
    private var lastLoad = 0L
    private var advancingSince = 0L
    private var wasReady = false
    private var rebuffers = 0
    private var released = false

    private val poll = Runnable { checkProgress() }
    private val retry = Runnable {
        val failure = pendingError
        pendingError = null
        // 不用旧位置 seek 或强行 play。若期间已手动恢复、暂停或切换音源，就让用户的操作优先。
        if (failure != null && wantsPlayback() && sameItem() && player.playbackState == Player.STATE_IDLE &&
            player.playerError === failure) player.prepare()
    }

    fun release() {
        released = true
        player.removeListener(this)
        reset()
    }

    private fun wantsPlayback() = !released && player.playWhenReady && player.currentMediaItem != null &&
        player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE

    private fun sameItem() = player.currentMediaItemIndex == index && player.currentMediaItem?.mediaId == mediaId &&
        player.currentMediaItem?.localConfiguration?.uri == uri

    private fun reset() {
        handler.removeCallbacks(poll)
        handler.removeCallbacks(retry)
        pendingError = null
        checking = false
        index = -1
        mediaId = null
        uri = null
        errors = 0
        stalls = 0
        wasReady = false
        rebuffers = 0
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) reset()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (!wantsPlayback() || player.playbackState == Player.STATE_ENDED) {
            reset()
            return
        }
        if (!sameItem() || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            reset()
            index = player.currentMediaItemIndex
            mediaId = player.currentMediaItem?.mediaId
            uri = player.currentMediaItem?.localConfiguration?.uri
        }
        if (player.playbackState == Player.STATE_IDLE) {
            handler.removeCallbacks(poll)
            checking = false
            val error = player.playerError
            if (error != null && events.contains(Player.EVENT_PLAYER_ERROR)) scheduleRetry(error)
            return
        }
        if (pendingError != null) {
            handler.removeCallbacks(retry)
            pendingError = null
        }
        if (player.playbackState == Player.STATE_READY) wasReady = true
        else if (wasReady && events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) rebuffers++
        if (!checking) {
            checking = true
            position = player.currentPosition
            buffered = player.bufferedPosition
            lastProgress = SystemClock.elapsedRealtime()
            lastLoad = lastProgress
            advancingSince = 0L
            handler.postDelayed(poll, POLL_MS)
        }
    }

    private fun scheduleRetry(error: PlaybackException) {
        handler.removeCallbacks(retry)
        pendingError = null
        val io = error.errorCode in 2000..2999
        val limit = if (io) IO_DELAYS.size else 3
        if (errors >= limit) {
            // 保留原位和已显示的「重试」入口。重复播放模式下自动下一首可能还是同一首。
            player.pause()
            return
        }
        val delay = if (io) IO_DELAYS[errors] else 800L
        errors++
        pendingError = error
        handler.postDelayed(retry, delay)
    }

    private fun checkProgress() {
        if (!checking || !wantsPlayback() || !sameItem() ||
            (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING)) {
            reset()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val current = player.currentPosition
        val loaded = player.bufferedPosition
        if (loaded > buffered) {
            buffered = loaded
            lastLoad = now
        }
        if (current - position >= 40L) {
            position = current
            lastProgress = now
            rebuffers = 0
            if (advancingSince == 0L) advancingSince = now
            if (now - advancingSince >= 5_000L) {
                errors = 0
                stalls = 0
            }
        } else {
            advancingSince = 0L
            val local = uri?.scheme.let { it == null || it == "file" || it == "content" || it == "android.resource" }
            val ahead = (loaded - current).coerceAtLeast(0L)
            val timeout = when {
                wasReady && (local || ahead >= STREAM_REBUFFER_MS) -> 4_000L
                rebuffers >= 2 -> 5_000L
                wasReady && player.playbackState == Player.STATE_READY -> 6_000L
                local -> 12_000L
                wasReady -> 20_000L
                else -> 40_000L
            }
            // 网络初次解析和真实的补缓冲允许更长等待，已缓存充足时不能靠后台下载掩盖输出卡死。
            val filling = ahead < STREAM_REBUFFER_MS && now - lastLoad < timeout &&
                (player.playbackState == Player.STATE_BUFFERING || player.isLoading)
            if (!filling && now - lastProgress >= timeout) {
                VerboseLog.w("OlbyineRetry", "no progress ms=${now - lastProgress} state=${player.playbackState}" +
                    " local=$local pos=$current ahead=$ahead loading=${player.isLoading} buffers=$rebuffers recoveries=$stalls")
                // 常规切歌仍复用同格式 USB 流；输出已停滞时，不能连同故障一起复用。
                if (wasReady && AudioChainRuntime.state.value.direct && (local || ahead >= 2_000L)) {
                    UsbAudioDriver.doNotReuseStalledStream()
                }
                checking = false
                wasReady = false
                rebuffers = 0
                if (stalls >= 2) {
                    player.pause()
                    player.stop()
                    onStalled()
                } else {
                    stalls++
                    // stop 保留当前时间线、位置、播放意图和随机顺序，并释放卡住的读取器、解码器及输出。
                    // prepare 在 READY / BUFFERING 下无效，必须先回到 IDLE。
                    player.stop()
                    if (wantsPlayback() && sameItem() && player.playbackState == Player.STATE_IDLE) player.prepare()
                }
                return
            }
        }
        handler.postDelayed(poll, POLL_MS)
    }

    private companion object {
        const val POLL_MS = 1_000L
        val IO_DELAYS = longArrayOf(800L, 1_500L, 3_000L, 5_000L, 8_000L, 12_000L)
    }
}
