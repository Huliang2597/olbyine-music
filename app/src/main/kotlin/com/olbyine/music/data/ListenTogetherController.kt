package com.olbyine.music.data

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.Player
import com.olbyine.music.diagnostics.VerboseLog
import com.olbyine.music.playback.PlaybackConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

data class ListenTogetherState(
    val room: MultiRoomSnapshot? = null,
    val busy: Boolean = false,
    val matching: Boolean = false,
    val status: String = "",
    val error: String? = null,
    val selectedSong: NeteaseSong? = null,
    val currentSongAvailable: Boolean = false,
    val searchResults: List<NeteaseSong> = emptyList(),
    val searching: Boolean = false,
    val preview: MultiRoomPreview? = null,
    val invitationError: String? = null,
    val messages: List<MultiRoomMessage> = emptyList(),
    val chatMore: Boolean = false,
    val chatLoading: Boolean = false,
    val chatSent: Int = 0,
    val friends: List<NeteaseFriend> = emptyList(),
    val friendsLoading: Boolean = false,
    val currentRoomTrack: Track? = null,
    val queueEntries: List<MultiRoomQueueEntry> = emptyList(),
    val queueHistory: List<MultiRoomQueueEntry> = emptyList(),
    val queueLoading: Boolean = false,
    val queueHistoryLoading: Boolean = false,
    val queueMore: Boolean = false,
    val queueHistoryMore: Boolean = false,
    val pendingTrack: Track? = null,
    val pendingNetease: Boolean = false,
    val panel: String? = null,
)

class ListenTogetherController(
    context: Context,
    private val netease: NeteaseClient,
    private val playback: PlaybackConnection,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("listen_together", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(ListenTogetherState())
    val state: StateFlow<ListenTogetherState> = _state.asStateFlow()
    private val commands = Mutex()
    private val chatCommands = Mutex()
    @Volatile private var epoch = 0L
    private var membershipUid: Long? = null
    private var accountUid = netease.account.value?.userId
    @Volatile private var accountEpoch = 0L
    @Volatile private var leavingRoom: LeavingRoom? = null
    private var commandRevision = 0L
    private var songSelectionRevision = 0L
    private var playbackSongRevision = 0L
    @Volatile private var invitationRevision = 0L
    private var matchRevision = 0L
    private var friendsRevision = 0L
    private var chatRevision = 0L
    @Volatile private var pendingRevision = 0L
    private var heartbeat: Job? = null
    private var statusJob: Job? = null
    private var chatJob: Job? = null
    private var applyJob: Job? = null
    private var searchJob: Job? = null
    private var matchJob: Job? = null
    private var notifications: ListenTogetherNotifications? = null
    private var pendingAction: (() -> Unit)? = null
    private var pendingRoom: String? = null
    private var chatCursor: String? = null
    private var queueCursor: String? = null
    private var queueHistoryCursor: String? = null
    private val queueCursors = mutableSetOf<String>()
    private val queueHistoryCursors = mutableSetOf<String>()
    private var queueRevision = 0L
    private var queueHistoryRevision = 0L
    private var queueLoadedPages = 0
    private var queueHistoryLoadedPages = 0
    private var desiredSong: String? = null
    private var paused = false
    private var localSeek = false
    private var lastAutoSyncAt = 0L
    private var chatSending = false
    private var previousMode: Pair<Boolean, Int>? = if (prefs.getString("room_id", null) != null && accountUid != null && prefs.getLong("user_id", -1L) == accountUid && prefs.contains("prev_shuffle") && prefs.contains("prev_repeat")) prefs.getBoolean("prev_shuffle", false) to prefs.getInt("prev_repeat", Player.REPEAT_MODE_OFF) else null

    init {
        playback.requestTrack = ::requestPlayback
        playback.requestNext = { state.value.room != null }
        playback.requestPrevious = { state.value.room != null }
        playback.requestToggle = {
            if (state.value.room == null) false else {
                paused = !paused
                if (paused) playback.pause() else { localSeek = false; sync() }
                _state.update { it.copy(status = if (paused) "本机已暂停" else "与房间同步") }
                true
            }
        }
        playback.requestSeek = { state.value.room != null }
        scope.launch {
            playback.state.map { it.currentMediaId to it.currentUri }.distinctUntilChanged().collectLatest { (id, uri) ->
                playbackSongRevision++
                _state.update { it.copy(currentSongAvailable = ListenTogetherProtocol.isNeteaseStream(id, uri)) }
            }
        }
        scope.launch {
            playback.state.collectLatest { current ->
                if (state.value.room != null && desiredSong != null && current.currentMediaId?.startsWith("ncm:") == true && current.playbackState == Player.STATE_READY && applyJob?.isActive != true) {
                    paused = !current.playWhenReady
                }
            }
        }
        scope.launch {
            netease.account.collectLatest { account ->
                if (account?.userId != accountUid) {
                    accountUid = account?.userId
                    accountEpoch++
                    commandRevision++
                    friendsRevision++
                    notifications?.close()
                    matchJob?.cancel()
                    searchJob?.cancel()
                    clearRoom()
                    _state.value = ListenTogetherState(currentSongAvailable = playback.state.value.let { ListenTogetherProtocol.isNeteaseStream(it.currentMediaId, it.currentUri) })
                }
            }
        }
        if (prefs.getString("room_id", null) != null && netease.signedIn) restore()
    }

    fun showPanel(panel: String?) {
        _state.update { it.copy(panel = panel, error = null) }
        chatJob?.cancel()
        chatJob = null
        if (panel == "chat") {
            refreshChat()
            chatJob = scope.launch {
                while (isActive && state.value.panel == "chat" && state.value.room != null) { delay(4000); refreshChat() }
            }
        }
        if (panel == "invite") loadFriends()
    }

    fun selectSong(song: NeteaseSong) { songSelectionRevision++; _state.update { it.copy(selectedSong = song, searchResults = emptyList(), error = null) } }

    fun selectCurrentSong() {
        if (state.value.busy || state.value.matching) return
        val current = playback.state.value
        val selection = ++songSelectionRevision
        val revision = playbackSongRevision
        val generation = epoch
        command {
            try {
                check(ListenTogetherProtocol.isNeteaseStream(current.currentMediaId, current.currentUri)) { "请先播放一首网易云在线歌曲" }
                val id = current.currentMediaId!!.removePrefix("ncm:").toLong()
                val song = netease.song(id)
                currentCoroutineContext().ensureActive()
                currentCoroutineContext()[AccountGuard]?.let(::verifyAccount)
                if (songSelectionRevision != selection || epoch != generation) return@command
                check(playbackSongRevision == revision && playback.state.value.currentMediaId == current.currentMediaId && playback.state.value.currentUri == current.currentUri) { "正在播放的歌曲已变化，请重新选择" }
                check(song != null && song.id == id) { "无法读取正在播放的网易云歌曲，请重试或搜索选择" }
                check(!song.unavailable) { "正在播放的歌曲暂不可用于一起听，请搜索选择其他歌曲" }
                selectSong(song)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (songSelectionRevision == selection && epoch == generation) throw error
            }
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) { _state.update { it.copy(searchResults = emptyList(), searching = false) }; return }
        searchJob = scope.launch {
            _state.update { it.copy(searching = true, error = null) }
            try {
                val songs = netease.search(query.trim(), 1).songs
                _state.update { it.copy(searchResults = songs, searching = false) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.update { it.copy(searching = false, error = error.message ?: "搜索失败") }
            }
        }
    }

    private fun command(block: suspend () -> Unit) {
        if (state.value.busy || state.value.matching) return
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val token = ++commandRevision
        _state.update { it.copy(busy = true, error = null) }
        scope.launch {
            commands.withLock {
                try { withContext(guard) { verifyAccount(guard); block() } } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    if (accountCurrent(guard) && token == commandRevision) _state.update { it.copy(error = error.message ?: "一起听操作失败") }
                } finally { if (accountCurrent(guard) && token == commandRevision) _state.update { it.copy(busy = false) } }
            }
        }
    }

    private class AccountGuard(val uid: Long?, val generation: Long) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<AccountGuard>
    }
    private class LeavingRoom(val guard: AccountGuard, val roomId: String, val generation: Long)
    private class RoomLeavingException : CancellationException()
    private fun roomLeaving(guard: AccountGuard, roomId: String, generation: Long): Boolean = leavingRoom?.let { it.guard.uid == guard.uid && it.guard.generation == guard.generation && it.roomId == roomId && it.generation == generation } == true
    private fun accountCurrent(guard: AccountGuard): Boolean = netease.account.value?.userId == guard.uid && accountEpoch == guard.generation
    private fun verifyAccount(guard: AccountGuard) { if (!accountCurrent(guard)) throw CancellationException("账号已变化") }
    private fun roomCurrent(guard: AccountGuard, roomId: String, generation: Long): Boolean = accountCurrent(guard) && epoch == generation && state.value.room?.roomId == roomId
    private fun pollCurrent(guard: AccountGuard, roomId: String, generation: Long): Boolean {
        if (!roomCurrent(guard, roomId, generation)) return false
        if (roomLeaving(guard, roomId, generation)) throw RoomLeavingException()
        return true
    }
    private fun verifyRoom(guard: AccountGuard, roomId: String, generation: Long) { if (!roomCurrent(guard, roomId, generation)) throw CancellationException("房间或账号已变化") }
    private suspend fun account(): Long {
        currentCoroutineContext().ensureActive()
        val guard = currentCoroutineContext()[AccountGuard]
        guard?.let(::verifyAccount)
        val uid = (netease.account.value ?: netease.refreshAccount())?.userId ?: error("请先登录网易云音乐")
        guard?.let(::verifyAccount)
        currentCoroutineContext().ensureActive()
        return uid
    }
    private suspend fun request(operation: String, params: JSONObject = JSONObject(), confirmation: Boolean = false, valid: () -> Boolean = { true }): JSONObject {
        val uid = account()
        val expectedAccountEpoch = accountEpoch
        val expectedRoomEpoch = epoch
        val result = netease.listenTogetherRequest(operation, params, uid) {
            if (!valid() || epoch != expectedRoomEpoch || accountEpoch != expectedAccountEpoch || netease.account.value?.userId != uid) throw CancellationException("房间或待确认操作已变化")
        }
        currentCoroutineContext().ensureActive()
        currentCoroutineContext()[AccountGuard]?.let(::verifyAccount)
        check(netease.account.value?.userId == uid && accountEpoch == expectedAccountEpoch && epoch == expectedRoomEpoch) { "房间或账号已变化，请重试" }
        if (operation == "heartbeat" && result.optInt("code") in listOf(488, 302)) return result
        ListenTogetherProtocol.requireMutation(result, confirmation)
        return result
    }

    fun preview(link: String) = command {
        val invite = resolveInvitation(link)
        val body = request("preview", JSONObject().put("roomId", invite.roomId).put("inviterUid", invite.inviterUid))
        val data = body.optJSONObject("data") ?: error("无法读取邀请信息")
        val inviter = data.optJSONObject("inviter")?.optString("nickname").orEmpty()
        val song = data.optJSONObject("songData")
        val roomStatus = data.optString("roomStatus")
        _state.update { it.copy(preview = MultiRoomPreview(invite.roomId, inviter, data.optInt("onlineNums", -1).takeIf { n -> n >= 0 }, roomStatus !in setOf("END", "CLOSED", "INVALID"), song?.optString("name").orEmpty()), status = "已读取邀请") }
    }

    fun dismissInvitationError() { _state.update { it.copy(invitationError = null) } }

    fun joinInvitation(link: String) {
        if (state.value.busy || state.value.matching) return
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val token = ++invitationRevision
        var generation = epoch
        fun current() = accountCurrent(guard) && epoch == generation && token == invitationRevision
        _state.update { it.copy(invitationError = null) }
        command {
            try {
                val invite = resolveInvitation(link)
                if (state.value.room?.roomId != invite.roomId) {
                    check(state.value.room == null) { "请先离开当前房间，再加入邀请中的房间" }
                    // 预览只用来提前发现「已结束」的房间；读不到或状态字段变了都直接尝试加入，由加入接口给出结果
                    val data = runCatching {
                        request("preview", JSONObject().put("roomId", invite.roomId).put("inviterUid", invite.inviterUid), valid = ::current).optJSONObject("data")
                    }.getOrNull()
                    if (data != null) {
                        val status = data.optString("roomStatus").uppercase()
                        check(status !in setOf("END", "ENDED", "CLOSED", "EXPIRED", "NOT_EXIST", "INVALID") && data.opt("expire")?.toString()?.toLongOrNull() != -2L) { "邀请已过期" }
                    }
                }
                if (!current()) return@command
                joinNow(invite, ::current) { generation = epoch }
            } catch (error: Throwable) {
                if (error is CancellationException) {
                    currentCoroutineContext().ensureActive()
                    verifyAccount(guard)
                    if (error !is TimeoutCancellationException) throw error
                }
                if (current()) {
                    val message = error.message.orEmpty()
                    val expired = Regex("(邀请|一起听).*(过期|失效)|房间.*(过期|已关闭|已结束|不存在)|invite.*expired|room.*(expired|closed|not.?exist)", RegexOption.IGNORE_CASE).containsMatchIn(message)
                    _state.update { it.copy(invitationError = if (expired) "邀请已过期" else if (error is TimeoutCancellationException) "请求超时，请稍后重试" else message.ifBlank { "暂时无法加入房间，请稍后重试" }) }
                }
            }
        }
    }

    fun join(link: String) = command { joinNow(resolveInvitation(link)) }

    /** 先直接解析；解析不出来又是分享短链接时，联网展开后再解析。 */
    private suspend fun resolveInvitation(link: String): MultiRoomInvitation {
        runCatching { ListenTogetherProtocol.parseInvitation(link) }.getOrNull()?.let { return it }
        val short = ListenTogetherProtocol.shortLink(link) ?: return ListenTogetherProtocol.parseInvitation(link)
        val expanded = runCatching { netease.expandShareLink(short) }.getOrElse { error("短链接展开失败：${it.message ?: "网络错误"}") }
        return runCatching { ListenTogetherProtocol.parseInvitation(expanded) }.getOrElse { error("这个链接不是一起听邀请，或邀请已失效") }
    }

    private suspend fun joinNow(invite: MultiRoomInvitation, valid: () -> Boolean = { true }, onAccepted: () -> Unit = {}) {
        if (state.value.room?.roomId == invite.roomId) { syncNow(); _state.update { it.copy(panel = null) }; return }
        check(state.value.room == null) { "请先离开当前房间" }
        val uid = account()
        val start = SystemClock.elapsedRealtime()
        val body = request("join", JSONObject().put("roomId", invite.roomId).put("inviterUid", invite.inviterUid).put("agree", true), false, valid)
        // 加入接口有时不带 success 字段、也不回快照，这时再查一次当前房间状态
        val raw = body.optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
            ?: request("status", valid = valid).optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
            ?: error(body.optJSONObject("data")?.optString("failedMessage")?.takeIf { it.isNotBlank() } ?: "加入房间失败，邀请可能已失效")
        check(raw.optString("roomId") == invite.roomId) { "加入返回了不同房间，请恢复当前房间" }
        acceptRoom(ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)), uid)
        onAccepted()
        val confirmed = request("status", valid = valid).optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
        check(confirmed?.optString("roomId") == invite.roomId) { "服务端尚未确认当前房间，请点击恢复当前房间" }
    }

    fun create(allowStrangerMatch: Boolean) = command {
        check(state.value.room == null) { "请先离开当前房间" }
        val song = state.value.selectedSong ?: error("请先选择一首匹配用歌曲")
        val uid = account()
        val start = SystemClock.elapsedRealtime()
        val body = request("create", JSONObject().put("type", if (allowStrangerMatch) 2 else 1).put("songId", song.id.toString()).put("groupIds", "[]").put("inviteUids", "[]"), true)
        val raw = body.optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
            ?: request("status").optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot") ?: error("创建未返回房间快照")
        acceptRoom(ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)), uid)
    }

    fun restore() = command {
        val uid = account()
        val start = SystemClock.elapsedRealtime()
        val body = request("status")
        val raw = body.optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
        if (raw == null) { clearRoom(); error("当前没有可恢复的一起听房间") }
        acceptRoom(ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)), uid)
    }

    private fun acceptRoom(room: MultiRoomSnapshot, uid: Long) {
        epoch++
        resetQueue()
        chatRevision++
        friendsRevision++
        pendingRevision++
        chatCursor = null
        chatSending = false
        pendingAction = null
        pendingRoom = null
        chatJob?.cancel(); chatJob = null
        membershipUid = uid
        heartbeat?.cancel()
        statusJob?.cancel()
        applyJob?.cancel()
        desiredSong = null
        paused = false
        localSeek = false
        if (previousMode == null) previousMode = playback.state.value.let { it.shuffleEnabled to it.repeatMode }
        playback.setPlayMode(false, Player.REPEAT_MODE_OFF)
        prefs.edit().putString("room_id", room.roomId).putLong("user_id", uid).putBoolean("prev_shuffle", previousMode!!.first).putInt("prev_repeat", previousMode!!.second).apply()
        _state.update { it.copy(room = room, panel = null, status = "与房间同步", error = null, messages = emptyList(), chatLoading = false, chatMore = false, friendsLoading = false, pendingTrack = null, pendingNetease = false) }
        apply(room.playback, true)
        val expectedEpoch = epoch
        val guard = AccountGuard(uid, accountEpoch)
        statusJob = scope.launch(guard) {
            while (isActive && roomCurrent(guard, room.roomId, expectedEpoch)) {
                delay(2000L)
                try {
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    if (roomLeaving(guard, room.roomId, expectedEpoch)) continue
                    val start = SystemClock.elapsedRealtime()
                    val raw = request("status", valid = { pollCurrent(guard, room.roomId, expectedEpoch) }).optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    if (roomLeaving(guard, room.roomId, expectedEpoch)) continue
                    if (raw?.optString("roomId") != room.roomId) {
                        clearRoom()
                        _state.update { it.copy(error = "账号已离开当前房间") }
                        break
                    }
                    updateRoom(ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)))
                } catch (error: Throwable) {
                    if (error is CancellationException) {
                        currentCoroutineContext().ensureActive()
                        verifyRoom(guard, room.roomId, expectedEpoch)
                        if (error !is RoomLeavingException) throw error
                    } else if (roomCurrent(guard, room.roomId, expectedEpoch) && !roomLeaving(guard, room.roomId, expectedEpoch)) _state.update { it.copy(status = "同步暂不可用", error = error.message ?: "房间同步失败") }
                }
            }
        }
        heartbeat = scope.launch(guard) {
            var interval = 5000L
            while (isActive && roomCurrent(guard, room.roomId, expectedEpoch)) {
                try {
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    val start = SystemClock.elapsedRealtime()
                    val body = request("heartbeat", JSONObject().put("roomId", room.roomId), valid = { roomCurrent(guard, room.roomId, expectedEpoch) })
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    if (roomLeaving(guard, room.roomId, expectedEpoch)) {
                        body.optJSONObject("data")?.let { interval = ListenTogetherProtocol.heartbeatInterval(it.optDouble("heartBeatDuration", 5.0)) }
                        delay(interval)
                        continue
                    }
                    if (body.optInt("code") in listOf(488, 302)) { clearRoom(); _state.update { it.copy(error = "一起听房间已失效，请重新加入") }; break }
                    ListenTogetherProtocol.requireMutation(body)
                    val data = body.optJSONObject("data") ?: error("心跳缺少房间数据")
                    interval = ListenTogetherProtocol.heartbeatInterval(data.optDouble("heartBeatDuration", 5.0))
                    val raw = data.optJSONObject("multiLtRoomSnapshot")
                    val updated = if (raw != null) ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)) else {
                        val current = state.value.room ?: break
                        val next = ListenTogetherProtocol.parsePlayback(data.optJSONObject("roomPlaySongInfo"), midpoint(start))
                        current.copy(playback = next ?: current.playback)
                    }
                    if (updated.roomId == room.roomId) updateRoom(updated)
                    if (raw == null) {
                        val statusStart = SystemClock.elapsedRealtime()
                        val status = request("status", valid = { pollCurrent(guard, room.roomId, expectedEpoch) }).optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
                        verifyRoom(guard, room.roomId, expectedEpoch)
                        if (roomLeaving(guard, room.roomId, expectedEpoch)) {
                            delay(interval)
                            continue
                        }
                        if (status?.optString("roomId") == room.roomId) updateRoom(ListenTogetherProtocol.parseSnapshot(status, midpoint(statusStart)))
                        else { clearRoom(); _state.update { it.copy(error = "账号已离开当前房间") }; break }
                    }
                } catch (error: Throwable) {
                    if (error is CancellationException) {
                        currentCoroutineContext().ensureActive()
                        verifyRoom(guard, room.roomId, expectedEpoch)
                        if (error !is RoomLeavingException) throw error
                    } else if (roomCurrent(guard, room.roomId, expectedEpoch) && !roomLeaving(guard, room.roomId, expectedEpoch)) _state.update { it.copy(status = "同步暂不可用", error = error.message ?: "房间同步失败") }
                }
                delay(interval)
            }
        }
    }

    private fun updateRoom(room: MultiRoomSnapshot, force: Boolean = false) {
        val previous = state.value.room ?: return
        if (previous.roomId != room.roomId) return
        val next = room.playback
        if (next != null && !ListenTogetherProtocol.acceptPlayback(previous.playback, next)) return
        _state.update { it.copy(room = room, status = if (paused) "本机已暂停" else if (localSeek) "本机进度 · 可立即同步" else "与房间同步") }
        apply(next, force)
    }

    private fun apply(timeline: MultiRoomPlayback?, force: Boolean) {
        timeline ?: return
        val song = timeline.song ?: run { applyJob?.cancel(); applyJob = null; desiredSong = null; playback.pause(); return }
        val key = "${song.songId}:${song.songBizId}"
        val current = playback.state.value
        if (desiredSong != key || current.currentMediaId != "ncm:${song.songId}" || current.playbackState == Player.STATE_IDLE || current.playbackState == Player.STATE_ENDED) {
            if (desiredSong == key && applyJob?.isActive == true) return
            desiredSong = key
            applyJob?.cancel()
            val expectedEpoch = epoch
            applyJob = scope.launch {
                try {
                    val track = netease.song(song.songId.toLong())?.toTrack() ?: error("无法读取房间歌曲")
                    currentCoroutineContext().ensureActive()
                    if (epoch != expectedEpoch || desiredSong != key || state.value.room?.playback?.song != song) return@launch
                    _state.update { it.copy(currentRoomTrack = track) }
                    playback.playQueueDirect(listOf(track), 0, state.value.room?.playback?.targetPosition(SystemClock.elapsedRealtime()) ?: 0)
                    withTimeout(25000) { playback.state.first { it.currentMediaId == track.id && it.playbackState == Player.STATE_READY } }
                    currentCoroutineContext().ensureActive()
                    if (epoch != expectedEpoch || desiredSong != key || state.value.room?.playback?.song != song) return@launch
                    val latest = state.value.room?.playback ?: return@launch
                    lastAutoSyncAt = SystemClock.elapsedRealtime()
                    playback.seekToDirect(latest.targetPosition(lastAutoSyncAt))
                    if (paused) playback.pause() else if (state.value.room?.playback?.song == song) playback.play()
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    if (epoch == expectedEpoch && desiredSong == key && state.value.room?.playback?.song == song) { desiredSong = null; _state.update { it.copy(error = error.message ?: "房间歌曲加载失败") } }
                }
            }
        } else if (!paused && current.playbackState == Player.STATE_READY) {
            val now = SystemClock.elapsedRealtime()
            if (force || now - lastAutoSyncAt >= 5000L) {
                lastAutoSyncAt = now
                if (force || timeline.forceSync || abs(current.estimatedPosition() - timeline.targetPosition(now)) > 1500L) playback.seekToDirect(timeline.targetPosition(now))
            }
        }
    }

    fun sync() = command { localSeek = false; paused = false; syncNow(); if (state.value.room?.playback?.song != null) playback.play() }
    private suspend fun syncNow() {
        val room = state.value.room ?: error("请先加入房间")
        val expectedEpoch = epoch
        val start = SystemClock.elapsedRealtime()
        val raw = request("status").optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot") ?: error("当前房间已失效")
        if (expectedEpoch == epoch) updateRoom(ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)), true)
    }

    fun like() = command {
        val room = state.value.room ?: error("请先加入房间")
        val song = room.playback?.song ?: error("房间没有正在播放的歌曲")
        operate(room.roomId, song.songId, song.songBizId, 3)
        val info = request("songInfo", JSONObject().put("roomId", room.roomId).put("songBizId", song.songBizId))
        val count = info.optJSONObject("data")?.let { it.optJSONObject("songInfo") ?: it }?.optInt("zanCnt", -1)
        if (state.value.room?.roomId == room.roomId && state.value.room?.playback?.song == song && count != null && count >= 0) {
            _state.update { it.copy(room = it.room?.copy(playback = it.room.playback?.copy(likeCount = count))) }
        }
    }

    fun next() = command {
        val room = state.value.room ?: error("请先加入房间")
        val song = room.playback?.song ?: error("房间没有正在播放的歌曲")
        operate(room.roomId, song.songId, song.songBizId, 4)
        syncNow()
    }

    private suspend fun operate(roomId: String, songId: String, bizId: String, operation: Int, valid: () -> Boolean = { true }) {
        val current = request("status").optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot") ?: error("当前房间已失效")
        check(current.optString("roomId") == roomId) { "账号已不在此房间" }
        if (operation in listOf(3, 4)) {
            val actual = current.optJSONObject("roomPlaySongInfo")?.optJSONObject("playSong")
            check(actual?.optString("songId") == songId && actual.optString("songBizId") == bizId) { "房间已切换歌曲，请刷新后重试" }
        }
        if (!valid()) throw CancellationException("待确认操作已变化")
        ListenTogetherProtocol.requireSongOperation(request("operate", JSONObject().put("roomId", roomId).put("songId", songId).put("bizId", bizId).put("operate", operation), valid = valid))
    }

    fun requestPlayback(track: Track, afterLeave: () -> Unit): Boolean {
        val room = state.value.room ?: return false
        pendingRevision++
        pendingAction = afterLeave
        pendingRoom = room.roomId
        _state.update { it.copy(pendingTrack = track, pendingNetease = ListenTogetherProtocol.isNeteaseStream(track.id, track.uri), error = null) }
        return true
    }

    fun dismissPending() { pendingRevision++; pendingAction = null; pendingRoom = null; _state.update { it.copy(pendingTrack = null, pendingNetease = false) } }
    fun confirmPending() {
        val revision = pendingRevision
        val track = state.value.pendingTrack ?: return
        val action = pendingAction
        val neteaseTrack = state.value.pendingNetease
        command {
            fun current(advance: Long = 0L) = pendingRevision == revision + advance && state.value.pendingTrack == track && pendingAction === action
            if (!current()) return@command
            val room = state.value.room ?: run { dismissPending(); return@command }
            check(room.roomId == pendingRoom) { "房间已变化，请重新选择歌曲" }
            if (neteaseTrack) {
                operate(room.roomId, track.id.removePrefix("ncm:"), "0", 1) { current() }
                if (!current()) return@command
                dismissPending()
                _state.update { it.copy(status = "已推送这首歌，等待房间播放") }
                refreshQueue()
            } else {
                leaveNow(preservePending = true)
                if (!current(1L)) return@command
                dismissPending()
                action?.invoke()
            }
        }
    }

    fun leave() = command { leaveNow() }
    private suspend fun leaveNow(changeRoom: Boolean = false, preservePending: Boolean = false) {
        val room = state.value.room ?: return
        val guard = currentCoroutineContext()[AccountGuard] ?: error("账号状态不可用")
        val transaction = LeavingRoom(guard, room.roomId, epoch)
        verifyRoom(guard, room.roomId, transaction.generation)
        leavingRoom = transaction
        try {
            request("leave", JSONObject().put("roomId", room.roomId).put("exitType", if (changeRoom) "CHANGE_ROOM" else "NORMAL_END"), true)
            val status = request("status").optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot")
            verifyRoom(guard, room.roomId, transaction.generation)
            check(status?.optString("roomId") != room.roomId) { "退出尚未确认，请重试" }
            clearRoom(preservePending)
        } finally { if (leavingRoom === transaction) leavingRoom = null }
    }

    private fun clearRoom(preservePending: Boolean = false) {
        epoch++
        resetQueue()
        chatRevision++
        friendsRevision++
        chatCursor = null
        chatSending = false
        heartbeat?.cancel(); heartbeat = null
        statusJob?.cancel(); statusJob = null
        applyJob?.cancel(); applyJob = null
        chatJob?.cancel(); chatJob = null
        membershipUid = null
        desiredSong = null
        pendingRevision++
        if (!preservePending) { pendingAction = null; pendingRoom = null }
        previousMode?.let { playback.setPlayMode(it.first, it.second) }
        previousMode = null
        prefs.edit().clear().apply()
        _state.update { it.copy(room = null, messages = emptyList(), chatLoading = false, chatMore = false, friendsLoading = false, pendingTrack = if (preservePending) it.pendingTrack else null, pendingNetease = preservePending && it.pendingNetease, status = "", panel = null) }
    }

    fun match() {
        if (state.value.busy || state.value.matching) return
        val selected = state.value.selectedSong
        if (selected == null) { _state.update { it.copy(error = "请先选择一首匹配用歌曲", panel = "setup") }; return }
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val token = ++matchRevision
        _state.update { it.copy(matching = true, error = null, status = "正在连接匹配服务") }
        matchJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var connection: ListenTogetherNotifications? = null
            try {
                commands.withLock {
                    withContext(guard) {
                        var started = false
                        var accepted = false
                        try {
                            verifyAccount(guard)
                            currentCoroutineContext().ensureActive()
                            val uid = account()
                            if (state.value.room != null) leaveNow(true)
                            verifyAccount(guard)
                            val credentials = request("imToken", JSONObject().put("bizTag", "platform")).optJSONObject("data") ?: error("未取得匹配通知凭据")
                            val localConnection = ListenTogetherNotifications().also { connection = it; notifications = it }
                            val roomId = localConnection.match(credentials.getString("accId"), credentials.getString("token")) {
                                currentCoroutineContext().ensureActive()
                                verifyAccount(guard)
                                _state.update { it.copy(status = "正在寻找房间") }
                                started = true
                                val body = request("match", JSONObject().put("songId", selected.id.toString()), true)
                                body.optJSONObject("data")?.optLong("startMatchTimeMills") ?: 0L
                            }
                            currentCoroutineContext().ensureActive()
                            verifyAccount(guard)
                            val start = SystemClock.elapsedRealtime()
                            val raw = request("join", JSONObject().put("roomId", roomId).put("inviterUid", "0").put("agree", true), true)
                                .optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot") ?: error("匹配确认未返回房间快照")
                            check(raw.optString("roomId") == roomId) { "匹配返回了不同房间" }
                            verifyAccount(guard)
                            acceptRoom(ListenTogetherProtocol.parseSnapshot(raw, midpoint(start)), uid)
                            accepted = true
                        } catch (error: Throwable) {
                            if (error is CancellationException) throw error
                            if (accountCurrent(guard) && token == matchRevision) _state.update { it.copy(error = error.message ?: "匹配失败", status = "") }
                        } finally {
                            connection?.close()
                            if (notifications === connection) notifications = null
                            if (started && !accepted && accountCurrent(guard)) withContext(NonCancellable) {
                                runCatching { withTimeout(10000) { verifyAccount(guard); request("cancelMatch") } }
                            }
                        }
                    }
                }
            } finally {
                connection?.close()
                if (notifications === connection) notifications = null
                if (token == matchRevision) {
                    matchJob = null
                    if (accountCurrent(guard)) _state.update { it.copy(matching = false, status = if (it.room == null) "" else it.status) }
                }
            }
        }
    }

    fun cancelMatch() {
        notifications?.close()
        matchJob?.cancel()
    }

    fun refreshChat() { loadChat(false) }
    fun loadMoreChat() { if (state.value.chatMore) loadChat(true) }
    private fun loadChat(older: Boolean) {
        val room = state.value.room ?: return
        if (state.value.chatLoading) return
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val expectedEpoch = epoch
        val cursor = chatCursor
        _state.update { it.copy(chatLoading = true) }
        scope.launch(guard) {
            try {
                verifyRoom(guard, room.roomId, expectedEpoch)
                val params = JSONObject().put("roomId", room.roomId).put("direction", 0)
                params.put("page", JSONObject().put("size", 50).apply { if (older) cursor?.let { put("cursor", it) } }.toString())
                val response = request("chatHistory", params)
                verifyRoom(guard, room.roomId, expectedEpoch)
                val page = ListenTogetherProtocol.parseChat(response, room.roomId, guard.uid.toString())
                if (older || state.value.messages.isEmpty()) chatCursor = page.cursor
                _state.update { it.copy(messages = mergeChat(it.messages + page.messages), chatMore = if (older || it.messages.isEmpty()) page.more else it.chatMore) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (roomCurrent(guard, room.roomId, expectedEpoch)) _state.update { it.copy(error = error.message ?: "聊天记录加载失败") }
            } finally { if (roomCurrent(guard, room.roomId, expectedEpoch)) _state.update { it.copy(chatLoading = false) } }
        }
    }

    private fun mergeChat(messages: List<MultiRoomMessage>): List<MultiRoomMessage> {
        val merged = mutableListOf<MultiRoomMessage>()
        for (message in messages.sortedBy { it.time }) {
            val duplicate = merged.any { it.uid == message.uid && it.text == message.text && kotlin.math.abs(it.time - message.time) < 120000L }
            if (!duplicate) merged += message
        }
        return merged.takeLast(500)
    }

    private suspend fun sendChatPayload(
        guard: AccountGuard,
        roomId: String,
        expectedEpoch: Long,
        historyParams: JSONObject,
        payload: JSONObject,
        uid: String,
        message: String,
    ): JSONObject {
        fun delivered(body: JSONObject): Boolean = runCatching {
            ListenTogetherProtocol.parseChat(body, roomId, uid).messages.any { it.uid == uid && it.text == message }
        }.getOrDefault(false)
        try {
            request("chatSend", payload)
            verifyRoom(guard, roomId, expectedEpoch)
            val body = request("chatHistory", historyParams)
            if (delivered(body)) return body
            delay(1200)
            verifyRoom(guard, roomId, expectedEpoch)
            return request("chatHistory", historyParams)
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            VerboseLog.d("Chat", "send failed, probing: ${error.message}")
            delay(1500)
            verifyRoom(guard, roomId, expectedEpoch)
            val probe = request("chatHistory", historyParams)
            if (delivered(probe)) return probe
            request("chatSend", payload)
            verifyRoom(guard, roomId, expectedEpoch)
            delay(1200)
            verifyRoom(guard, roomId, expectedEpoch)
            return request("chatHistory", historyParams)
        }
    }

    fun sendChat(text: String) {
        if (chatSending) return
        if (text.isBlank() || text.length > 100) { _state.update { it.copy(error = "请输入 1–100 字的消息") }; return }
        val room = state.value.room ?: return
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val expectedEpoch = epoch
        val token = ++chatRevision
        val message = text.trim()
        chatSending = true
        scope.launch(guard) {
            chatCommands.withLock {
                try {
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    val status = request("status").optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot") ?: error("房间已失效")
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    check(status.optString("roomId") == room.roomId) { "账号已离开此房间" }
                    val chatId = ListenTogetherProtocol.parseSnapshot(status, SystemClock.elapsedRealtime()).chatRoomId ?: error("房间聊天暂不可用")
                    val historyParams = JSONObject().put("roomId", room.roomId).put("direction", 0).put("page", JSONObject().put("size", 50).toString())
                    val before = request("chatHistory", historyParams)
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    val known = ListenTogetherProtocol.parseChat(before, room.roomId, guard.uid.toString()).messages.map(MultiRoomMessage::id).toSet() + state.value.messages.map(MultiRoomMessage::id)
                    val payload = JSONObject().put("chatroomId", chatId).put("msgType", 0)
                        .put("clientExt", JSONObject().put("bizType", "listenTogether").put("ltType", "MULTI_MATCH_SONG").put("roomId", room.roomId).toString())
                        .put("msgBody", JSONObject().put("msg", message).put("msgType", 0).toString())
                    val echoed = sendChatPayload(guard, room.roomId, expectedEpoch, historyParams, payload, guard.uid.toString(), message)
                    verifyRoom(guard, room.roomId, expectedEpoch)
                    val page = ListenTogetherProtocol.parseChat(echoed, room.roomId, guard.uid.toString())
                    val confirmed = page.messages.any { it.id !in known && it.uid == guard.uid.toString() && it.text == message }
                    val account = netease.account.value
                    val local = MultiRoomMessage("local:${System.currentTimeMillis()}", guard.uid.toString(), account?.nickname.orEmpty().ifBlank { "我" }, account?.avatarUrl.orEmpty(), System.currentTimeMillis(), message)
                    VerboseLog.d("Chat", "sent code=${echoed.optInt("code")} confirmed=$confirmed room=${room.roomId} chat=$chatId")
                    _state.update { it.copy(messages = mergeChat(it.messages + page.messages + if (confirmed) emptyList() else listOf(local)), status = "消息已发送", error = null, chatSent = it.chatSent + 1) }
                    refreshChat()
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    if (roomCurrent(guard, room.roomId, expectedEpoch) && token == chatRevision) _state.update { it.copy(error = error.message ?: "消息发送失败，草稿已保留") }
                } finally { if (token == chatRevision) chatSending = false }
            }
        }
    }

    fun loadFriends() {
        if (state.value.friendsLoading) return
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val expectedEpoch = epoch
        val roomId = state.value.room?.roomId
        val token = ++friendsRevision
        fun current() = accountCurrent(guard) && epoch == expectedEpoch && state.value.room?.roomId == roomId && token == friendsRevision
        _state.update { it.copy(friendsLoading = true) }
        scope.launch(guard) {
            try {
                verifyAccount(guard)
                if (!current()) return@launch
                val friends = netease.follows()
                currentCoroutineContext().ensureActive()
                if (current()) _state.update { it.copy(friends = friends) }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (current()) _state.update { it.copy(error = error.message ?: "好友加载失败") }
            } finally { if (current()) _state.update { it.copy(friendsLoading = false) } }
        }
    }

    fun invitation(): String? = state.value.room?.let { room -> membershipUid?.let { MultiRoomInvitation(room.roomId, it.toString()).link() } }
    fun inviteFriend(userId: Long) = command {
        val guard = currentCoroutineContext()[AccountGuard] ?: error("账号状态不可用")
        val room = state.value.room ?: error("请先加入房间")
        val expectedEpoch = epoch
        verifyRoom(guard, room.roomId, expectedEpoch)
        val link = invitation() ?: error("请先加入房间")
        request("invite", JSONObject().put("type", "text").put("msg", "我们一起听歌吧：$link").put("userIds", "[$userId]"), valid = { roomCurrent(guard, room.roomId, expectedEpoch) })
        currentCoroutineContext().ensureActive()
        verifyRoom(guard, room.roomId, expectedEpoch)
        val messages = netease.messageHistory(userId)
        currentCoroutineContext().ensureActive()
        verifyRoom(guard, room.roomId, expectedEpoch)
        check(messages.any { it.fromMe && it.text.contains(link) }) { "邀请发送后尚未读回确认，请查看私信" }
        _state.update { it.copy(status = "邀请已发送") }
    }

    private fun midpoint(start: Long): Long = start + (SystemClock.elapsedRealtime() - start) / 2

    private fun resetQueue() {
        queueRevision++; queueHistoryRevision++
        queueCursor = null; queueHistoryCursor = null
        queueLoadedPages = 0; queueHistoryLoadedPages = 0
        queueCursors.clear(); queueHistoryCursors.clear()
        _state.update { it.copy(currentRoomTrack = null, queueEntries = emptyList(), queueHistory = emptyList(), queueLoading = false, queueHistoryLoading = false, queueMore = false, queueHistoryMore = false) }
    }

    private suspend fun queuePage(roomId: String, history: Boolean, cursor: String?): MultiRoomQueuePage {
        val params = JSONObject().put("roomId", roomId).put("page", JSONObject().put("size", 50).apply { cursor?.let { put("cursor", it) } }.toString())
        if (history) params.put("sort", 1)
        return ListenTogetherProtocol.parseQueue(request(if (history) "played" else "queue", params))
    }

    fun refreshQueue(history: Boolean = false, older: Boolean = false) {
        val room = state.value.room ?: return
        if (if (history) state.value.queueHistoryLoading else state.value.queueLoading) return
        if (older && !(if (history) state.value.queueHistoryMore else state.value.queueMore)) return
        val guard = AccountGuard(netease.account.value?.userId, accountEpoch)
        val generation = epoch
        val previousPages = if (history) queueHistoryLoadedPages else queueLoadedPages
        val wantedPages = if (older) 1 else previousPages.coerceAtLeast(1)
        val cursor = if (older) (if (history) queueHistoryCursor else queueCursor) else null
        val token = if (history) ++queueHistoryRevision else ++queueRevision
        fun current() = roomCurrent(guard, room.roomId, generation) && token == (if (history) queueHistoryRevision else queueRevision)
        _state.update { if (history) it.copy(queueHistoryLoading = true) else it.copy(queueLoading = true) }
        scope.launch(guard) {
            try {
                verifyRoom(guard, room.roomId, generation)
                val seen = if (older) (if (history) queueHistoryCursors else queueCursors).toMutableSet() else mutableSetOf()
                val entries = mutableListOf<MultiRoomQueueEntry>()
                var nextCursor = cursor
                var more = true
                var loaded = 0
                while (loaded < wantedPages && more) {
                    val requested = nextCursor
                    val page = queuePage(room.roomId, history, requested)
                    verifyRoom(guard, room.roomId, generation)
                    if (!current()) return@launch
                    check(!page.more || page.cursor != null && page.cursor != requested && page.cursor !in seen) { "队列分页游标异常，请刷新重试" }
                    page.cursor?.let(seen::add)
                    entries += page.entries
                    nextCursor = page.cursor
                    more = page.more
                    loaded++
                }
                if (history) {
                    queueHistoryCursor = nextCursor
                    queueHistoryCursors.clear(); queueHistoryCursors.addAll(seen)
                    queueHistoryLoadedPages = if (older) previousPages + loaded else loaded
                } else {
                    queueCursor = nextCursor
                    queueCursors.clear(); queueCursors.addAll(seen)
                    queueLoadedPages = if (older) previousPages + loaded else loaded
                }
                _state.update {
                    val merged = ((if (older) (if (history) it.queueHistory else it.queueEntries) else emptyList()) + entries).distinctBy { entry -> entry.song.songBizId }
                    if (history) it.copy(queueHistory = merged, queueHistoryMore = more) else it.copy(queueEntries = ListenTogetherProtocol.waitingQueue(merged, it.room?.playback?.song?.songBizId), queueMore = more)
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (current()) _state.update { it.copy(error = error.message ?: "队列加载失败") }
            } finally { if (current()) _state.update { if (history) it.copy(queueHistoryLoading = false) else it.copy(queueLoading = false) } }
        }
    }

    private data class QueueRead(val entries: List<MultiRoomQueueEntry>, val pages: Int)

    private suspend fun fullQueue(guard: AccountGuard, roomId: String, generation: Long): QueueRead {
        val entries = mutableListOf<MultiRoomQueueEntry>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        repeat(100) {
            verifyRoom(guard, roomId, generation)
            val page = queuePage(roomId, false, cursor)
            verifyRoom(guard, roomId, generation)
            entries += page.entries
            if (!page.more) return QueueRead(entries.distinctBy { entry -> entry.song.songBizId }, it + 1)
            val next = page.cursor
            check(next != null && next != cursor && seen.add(next)) { "队列分页游标异常，请刷新重试" }
            cursor = next
        }
        error("队列分页过多，请重试")
    }

    fun upRecommendation(entry: MultiRoomQueueEntry) = command { changeRecommendation(entry, false) }
    fun removeRecommendation(entry: MultiRoomQueueEntry) = command { changeRecommendation(entry, true) }

    private suspend fun changeRecommendation(entry: MultiRoomQueueEntry, remove: Boolean) {
        val guard = currentCoroutineContext()[AccountGuard] ?: error("账号状态不可用")
        val room = state.value.room ?: error("请先加入房间")
        val generation = epoch
        if (remove) check(entry.selfRecommended && entry.song.songRcmdUid == membershipUid?.toString()) { "只能删除自己推荐的歌曲" }
        val token = ++queueRevision
        _state.update { it.copy(queueLoading = true) }
        try {
            val raw = request("status").optJSONObject("data")?.optJSONObject("multiLtRoomSnapshot") ?: error("当前房间已失效")
            verifyRoom(guard, room.roomId, generation)
            check(raw.optString("roomId") == room.roomId) { "账号已不在此房间" }
            val currentSong = ListenTogetherProtocol.parseSnapshot(raw, SystemClock.elapsedRealtime()).playback?.song?.songBizId
            val actual = fullQueue(guard, room.roomId, generation).entries.singleOrNull { it.song.songBizId == entry.song.songBizId && it.song.songId == entry.song.songId && it.song.songBizId != currentSong } ?: error("这首歌已不在待播列表，请刷新")
            if (remove) check(actual.selfRecommended && actual.song.songRcmdUid == membershipUid?.toString()) { "只能删除自己推荐的歌曲" }
            ListenTogetherProtocol.requireSongOperation(request("operate", JSONObject().put("roomId", room.roomId).put("songId", actual.song.songId).put("bizId", actual.song.songBizId).put("operate", if (remove) 7 else 2)))
            verifyRoom(guard, room.roomId, generation)
            val readback = fullQueue(guard, room.roomId, generation)
            val confirmed = readback.entries
            verifyRoom(guard, room.roomId, generation)
            if (remove) check(confirmed.none { it.song.songBizId == actual.song.songBizId }) { "删除尚未读回确认，请刷新列表" }
            else check(confirmed.any { it.song.songBizId == actual.song.songBizId && (it.uped || it.upCount != null && actual.upCount != null && it.upCount > actual.upCount) }) { "顶歌尚未读回确认，请刷新列表" }
            queueCursor = null; queueCursors.clear()
            queueLoadedPages = readback.pages
            _state.update { it.copy(queueEntries = ListenTogetherProtocol.waitingQueue(confirmed, it.room?.playback?.song?.songBizId), queueMore = false, status = if (remove) "已删除推荐" else "已顶歌，按房间优先级排序") }
        } finally { if (roomCurrent(guard, room.roomId, generation) && queueRevision == token) _state.update { it.copy(queueLoading = false) } }
    }
}
