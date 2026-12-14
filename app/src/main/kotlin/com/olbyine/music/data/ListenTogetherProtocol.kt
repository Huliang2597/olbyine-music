package com.olbyine.music.data

import java.net.URI
import java.net.URLDecoder
import org.json.JSONArray
import org.json.JSONObject

data class MultiRoomInvitation(val roomId: String, val inviterUid: String) {
    fun link() = "https://st.music.163.com/listen-together/multishare/index.html?roomId=$roomId&inviterUid=$inviterUid&isFLT=false"
}

data class MultiRoomSong(val songId: String, val songBizId: String, val songRcmdUid: String = "0")
data class MultiRoomMember(val uid: String, val nickname: String, val avatar: String)
data class MultiRoomPlayback(val song: MultiRoomSong?, val version: Long, val playedTime: Long, val duration: Long, val sampledAt: Long, val forceSync: Boolean, val likeCount: Int, val nextSongs: List<MultiRoomSong>, val waitSongCount: Int) {
    fun targetPosition(now: Long): Long {
        val target = playedTime + (now - sampledAt).coerceAtLeast(0L)
        return if (duration > 0) target.coerceAtMost((duration - 100L).coerceAtLeast(0L)) else target
    }
}
data class MultiRoomSnapshot(val roomId: String, val playback: MultiRoomPlayback?, val members: List<MultiRoomMember>, val onlineCount: Int?, val chatRoomId: String?, val roomType: Int?) {
    val roomTypeLabel: String get() = when (roomType) { 1 -> "私密好友房"; 2 -> "公开好友房"; 3 -> "公开匹配房"; else -> "多人房间" }
}
data class MultiRoomPreview(val roomId: String, val inviter: String, val onlineCount: Int?, val active: Boolean, val songTitle: String)
data class MultiRoomMessage(val id: String, val uid: String, val nickname: String, val avatar: String, val time: Long, val text: String, val imageUrl: String? = null)
data class MultiRoomChatPage(val messages: List<MultiRoomMessage>, val more: Boolean, val cursor: String?)
data class MultiRoomQueueEntry(val song: MultiRoomSong, val title: String, val artist: String, val cover: String, val recommender: String, val selfRecommended: Boolean, val uped: Boolean, val upCount: Int?)
data class MultiRoomQueuePage(val entries: List<MultiRoomQueueEntry>, val more: Boolean, val cursor: String?)

object ListenTogetherProtocol {
    fun parseQueue(body: JSONObject): MultiRoomQueuePage {
        val data = body.optJSONObject("data") ?: error("待播列表响应异常，请重试")
        val rows = data.optJSONArray("songLists") ?: error("待播列表响应异常，请重试")
        val entries = rows.objects().map { item ->
            val raw = item.optJSONObject("songInfo") ?: error("待播歌曲条目异常")
            val artists = raw.optJSONArray("artistName")
            val count = raw.opt("upCnt")?.toString()?.toIntOrNull()?.takeIf { it >= 0 }
            MultiRoomQueueEntry(
                MultiRoomSong(id(raw.opt("resourceId")), id(raw.opt("bizId")), id(item.opt("rcmdUid") ?: "0")),
                raw.optString("title").ifBlank { "未知歌曲" },
                artists?.let { (0 until it.length()).map(it::optString).filter(String::isNotBlank).joinToString(" / ") }.orEmpty(),
                raw.optString("coverUrl"), item.optString("nickname"), item.optBoolean("selfRcmd"),
                raw.optBoolean("uped") || item.optBoolean("uped"), count,
            )
        }.distinctBy { it.song.songBizId }
        val page = data.optJSONObject("page")
        return MultiRoomQueuePage(entries, page?.optBoolean("more") == true, page?.optString("cursor")?.takeIf(String::isNotBlank))
    }

    fun waitingQueue(entries: List<MultiRoomQueueEntry>, currentBizId: String?): List<MultiRoomQueueEntry> =
        entries.filter { it.song.songBizId != currentBizId }.distinctBy { it.song.songBizId }
    private val numericId = Regex("[0-9]{1,24}")
    private val roomId = Regex("[A-Za-z0-9_-]{1,128}")

    /**
     * 从邀请链接、分享文案或私信卡片里找出房间号和邀请人。
     * 网易云的邀请有多种写法（网页链接、orpheus:// 跳转、嵌套 url1、私信卡片 JSON、inviterId / inviterUid），
     * 逐层解码后按参数名找，不再只认一种固定格式。
     */
    fun parseInvitation(input: String): MultiRoomInvitation {
        require(input.length <= 200_000) { "邀请链接过长" }
        var text = input.trim()
            .replace("\\\"", "\"")
            .replace("\\/", "/")
            .replace("\\&", "&")
            .replace(Regex("&amp;|&#0*38;|&#x0*26;", RegexOption.IGNORE_CASE), "&")
        repeat(6) {
            findInvitation(text)?.let { return it }
            val decoded = runCatching { URLDecoder.decode(text.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25").replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
            if (decoded == text) return@repeat
            text = decoded
        }
        findInvitation(text)?.let { return it }
        error("没有在链接里找到一起听房间，请粘贴网易云一起听的邀请链接")
    }

    private val roomParam = Regex("""["']?\broomId["']?\s*[=:]\s*["']?([A-Za-z0-9_-]{1,128})""")
    private val inviterParam = Regex("""["']?\b(?:inviterUid|inviterId|inviteUid|inviterUserId|fromUserId|creatorId)["']?\s*[=:]\s*["']?([0-9]{1,24})""")

    private fun findInvitation(text: String): MultiRoomInvitation? {
        val room = roomParam.find(text)?.groupValues?.get(1)?.takeIf { it.isNotBlank() && it != "null" && it != "0" } ?: return null
        val inviter = inviterParam.find(text)?.groupValues?.get(1)?.takeIf { it != "0" } ?: return null
        return MultiRoomInvitation(room, inviter)
    }

    /** 分享文案里的网易云短链接（163cn.tv 等），需要联网展开后才能拿到房间号。 */
    fun shortLink(input: String): String? =
        Regex("""https?://(?:163cn\.(?:tv|link)|y\.music\.163\.com|music\.163\.com/m|st\.music\.163\.com)/[^\s<>"“”'，。]+""").find(input)?.value

    private fun invitationUrl(input: String): String? {
        if (input.startsWith("orpheus://", true) || input.startsWith("https://", true) || input.startsWith("http://", true)) return input
        return Regex("""(?:https?://|orpheus://)[^\s<>"“”\]`)]+""").find(input)?.value
    }

    fun isInvitationLink(input: String): Boolean {
        if (runCatching { parseInvitation(input) }.isSuccess) return true
        var current = invitationUrl(input.trim().take(16001)) ?: return false
        fun decodeForRouting(value: String): String = runCatching {
            URLDecoder.decode(value.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25"), "UTF-8")
        }.getOrDefault(value)
        repeat(5) {
            val route = decodeForRouting(current.substringBefore('?').substringBefore('#')).lowercase()
            if (route.contains("/multilistentogether") || route.contains("/listen-together/multishare")) return true
            val uri = runCatching { URI(current) }.getOrNull()
            if (uri?.host.equals("open", true) && uri?.scheme.equals("orpheus", true) || route.startsWith("orpheus://open")) {
                val part = current.substringAfter('?', "").split('&').firstOrNull { decodeForRouting(it.substringBefore('=')) == "url1" } ?: return false
                current = decodeForRouting(part.substringAfter('=', ""))
            } else return false
        }
        return true
    }

    private fun query(raw: String?): Map<String, List<String>> = raw.orEmpty().split('&').filter(String::isNotEmpty).map { part ->
        val pair = part.split('=', limit = 2)
        URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
    }.groupBy({ it.first }, { it.second })

    fun requireMutation(body: JSONObject, confirmation: Boolean = false) {
        val data = body.optJSONObject("data")
        val code = body.optInt("code", 0)
        require(code == 200 && data?.optBoolean("success", true) != false && body.opt("data") != false) {
            data?.optString("failedMessage")?.takeIf { it.isNotBlank() }
                ?: body.optString("message").ifBlank { body.optString("msg").ifBlank { "一起听请求失败（$code）" } }
        }
        if (confirmation) require(data?.optBoolean("success") == true) { "房间操作尚未得到成功确认" }
    }

    fun requireSongOperation(body: JSONObject) {
        requireMutation(body)
        val data = body.optJSONObject("data") ?: error("房间操作缺少确认")
        require(data.opt("result") != false && (if (data.has("failedCode")) data.optInt("failedCode", -1) == 0 else data.opt("result") == true)) {
            data.optString("failedMsg").ifBlank { "房间未接受这次歌曲操作" }
        }
    }

    private fun id(value: Any?): String = value?.toString().orEmpty().also { require(numericId.matches(it)) { "房间中的歌曲或用户标识无效" } }
    private fun song(raw: JSONObject): MultiRoomSong = MultiRoomSong(id(raw.opt("songId")), id(raw.opt("songBizId")), id(raw.opt("songRcmdUid") ?: "0"))

    fun parsePlayback(raw: JSONObject?, sampledAt: Long): MultiRoomPlayback? {
        if (raw == null || !raw.has("playSong")) return null
        val version = raw.optLong("version", -1)
        val played = raw.optLong("playedTime", -1)
        require(version >= 0 && played >= 0) { "房间播放时间或版本无效" }
        val next = raw.optJSONArray("nextSongs").objects().map(::song)
        return MultiRoomPlayback(raw.optJSONObject("playSong")?.let(::song), version, played, raw.optLong("songDuration").coerceAtLeast(0), sampledAt,
            raw.optBoolean("forceSync"), raw.optInt("playingSongZanCnt").coerceAtLeast(0), next, raw.optInt("waitSongCount", next.size).coerceAtLeast(0))
    }

    fun parseSnapshot(raw: JSONObject, sampledAt: Long): MultiRoomSnapshot {
        val room = raw.optString("roomId")
        require(roomId.matches(room)) { "响应缺少有效的多人房间快照" }
        val users = raw.optJSONObject("multiLtRoomUserAgg") ?: raw.optJSONObject("roomUserList")
        val info = raw.optJSONObject("multiRoomInfoDTO") ?: raw.optJSONObject("roomInfo")
        val members = (users?.optJSONArray("onlineUserInfos") ?: info?.optJSONArray("roomUsers")).objects().mapNotNull { user ->
            runCatching { MultiRoomMember(id(user.opt("uid") ?: user.opt("userId")), user.optString("nickname").ifBlank { "听友" }, user.optString("avatar").ifBlank { user.optString("avatarUrl") }) }.getOrNull()
        }.distinctBy { it.uid }
        val count = users?.takeIf { it.has("onlineNums") }?.optInt("onlineNums")?.takeIf { it >= 0 } ?: members.size.takeIf { members.isNotEmpty() }
        val chat = info?.optString("chatRoomId")?.takeIf { numericId.matches(it) && it != "0" }
        return MultiRoomSnapshot(room, parsePlayback(raw.optJSONObject("roomPlaySongInfo"), sampledAt), members, count, chat, info?.optInt("roomBizType")?.takeIf { it in 1..3 })
    }

    fun acceptPlayback(previous: MultiRoomPlayback?, next: MultiRoomPlayback): Boolean = previous == null || next.version >= previous.version && next.sampledAt >= previous.sampledAt
    fun heartbeatInterval(seconds: Double): Long = if (seconds.isFinite() && seconds > 0) (seconds * 1000).toLong().coerceIn(1000, 60000) else 5000

    fun parseChat(body: JSONObject, roomId: String, viewerUid: String): MultiRoomChatPage {
        val data = body.optJSONObject("data") ?: error("聊天记录响应格式异常")
        val rows = data.optJSONArray("records") ?: error("聊天记录响应格式异常")
        val messages = rows.objects().mapNotNull { raw ->
            val room = raw.optString("roomId")
            if (room.isNotBlank() && room != roomId) return@mapNotNull null
            val recipients = raw.optJSONArray("onlyCanSeeUserIds")
            if (recipients != null && recipients.length() > 0 && (0 until recipients.length()).none { recipients.optString(it) == viewerUid }) return@mapNotNull null
            val uid = raw.optString("sendUid").ifBlank { raw.optString("fromUid").ifBlank { raw.optString("userId") } }.ifBlank { "0" }
            val time = raw.optLong("sendTime", -1)
            if (time < 0) return@mapNotNull null
            val msg = raw.optJSONObject("imChatRoomMsgBody") ?: runCatching { JSONObject(raw.optString("imChatRoomMsgBody")) }.getOrDefault(JSONObject())
            val rich = msg.optJSONObject("msgRichText")?.optJSONArray("contentTextList").objects().joinToString("") { it.optString("text") }
            val text = msg.optString("text").ifBlank { msg.optString("msg").ifBlank { msg.optString("mainStateText").ifBlank { rich.ifBlank { when (raw.optInt("msgType")) { 1 -> "房间互动"; 2 -> "推荐了一首歌"; 3 -> "房间通知"; else -> "收到一条消息" } } } } }
            val image = raw.optJSONObject("emoji")?.optString("emojiImgUrl")?.takeIf { it.startsWith("https://") }
            MultiRoomMessage("$uid:$time", uid, raw.optString("nickname").ifBlank { "听友" }, raw.optString("avatarUrl"), time, text.take(10000), image)
        }.distinctBy { it.id }.sortedBy { it.time }
        val page = data.optJSONObject("page")
        return MultiRoomChatPage(messages, page?.optBoolean("more") == true, page?.optString("cursor")?.takeIf { it.isNotBlank() })
    }

    fun isNeteaseStream(mediaId: String?, uri: String?): Boolean {
        if (mediaId == null || !mediaId.startsWith("ncm:") || mediaId.removePrefix("ncm:").toLongOrNull()?.let { it > 0 } != true) return false
        val parsed = runCatching { URI(uri.orEmpty()) }.getOrNull() ?: return false
        return parsed.scheme == "ncm" && parsed.host == "song" && parsed.path == "/${mediaId.removePrefix("ncm:")}" && query(parsed.rawQuery)["lx"]?.contains("1") != true
    }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } }.orEmpty()
}
