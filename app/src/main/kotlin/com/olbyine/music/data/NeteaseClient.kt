package com.olbyine.music.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.awaitAll
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class NeteaseAccount(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String?,
    val vipType: Int,
)

data class NeteasePlaylistSummary(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val trackCount: Int,
    val creator: String,
    val liked: Boolean,
    val own: Boolean,
    val playCount: Long = 0,
    val kind: NeteaseCollectionKind = NeteaseCollectionKind.PLAYLIST,
    val note: String = "",
    val artists: List<Pair<Long, String>> = emptyList(),
)

enum class NeteaseCollectionKind { PLAYLIST, ALBUM, ARTIST, CHART, DAILY }

data class NeteaseAlbumDetail(
    val id: Long,
    val name: String,
    val artist: String,
    val coverUrl: String?,
    val publishTime: Long,
    val company: String,
    val kind: String,
    val description: String,
    val songs: List<NeteaseSong>,
)

data class NeteaseComment(
    val id: Long,
    val user: String,
    val userId: Long = 0,
    val replyCount: Int = 0,
    val avatarUrl: String?,
    val content: String,
    val time: Long,
    val likedCount: Int,
    val replyTo: String?,
    val liked: Boolean = false,
)

data class NeteaseComments(val hot: List<NeteaseComment>, val latest: List<NeteaseComment>, val total: Int, val more: Boolean)

data class NeteaseProfile(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String?,
    val backgroundUrl: String?,
    val signature: String,
    val followers: Int,
    val follows: Int,
    val level: Int,
    val listened: Int,
    val identity: String,
    val followed: Boolean = false,
    val gender: Int = 0,
    val birthday: Long = 0,
    val days: Int = 0,
    val artistId: Long = 0,
    val links: List<Pair<String, String>> = emptyList(),
    val eventCount: Int = 0,
)

data class NeteaseThread(val userId: Long, val nickname: String, val avatarUrl: String?, val lastMessage: String, val time: Long, val unread: Int)

data class NeteaseMessage(val fromMe: Boolean, val text: String, val time: Long, val card: NeteaseCard? = null, val raw: String = "", val picture: NeteasePicture? = null)

/** 私信里的图片 / 表情包。ratio 为宽高比，未知时为 0。 */
data class NeteasePicture(val url: String, val ratio: Float, val sticker: Boolean)

sealed interface NeteaseTarget {
    data class Song(val id: Long) : NeteaseTarget
    data class Playlist(val id: Long) : NeteaseTarget
    data class Album(val id: Long) : NeteaseTarget
    data class Artist(val id: Long, val name: String = "") : NeteaseTarget
    data class User(val id: Long) : NeteaseTarget
    data class Mv(val id: Long) : NeteaseTarget
    data class Sheet(val sheetId: Long, val songId: Long = 0L) : NeteaseTarget
    data class ListenTogether(val url: String) : NeteaseTarget
    data class Web(val url: String) : NeteaseTarget
}

data class NeteaseCard(val title: String, val subtitle: String, val imageUrl: String?, val target: NeteaseTarget?, val label: String)

data class NeteaseFriend(val userId: Long, val nickname: String, val avatarUrl: String?, val signature: String = "", val followed: Boolean = false, val artist: Boolean = false)

/** 网易云最近播放的一首歌，playedAt 为毫秒时间戳。 */
data class NeteaseRecentSong(val song: NeteaseSong, val playedAt: Long)

/** 好友动态。 */
data class NeteaseEvent(
    val id: Long,
    val user: NeteaseFriend,
    val time: Long,
    val action: String,
    val text: String,
    val pics: List<String>,
    val song: NeteaseSong?,
    val playlist: NeteasePlaylistSummary?,
    val likes: Int,
    val comments: Int,
    val shares: Int,
    /** 评论 / 点赞用的资源线程 id（A_EV_2_动态id_用户id）。 */
    val threadId: String = "",
    val liked: Boolean = false,
    /** 可见范围：0 所有人，1 我关注的人，2 仅自己，6 互相关注。 */
    val privacy: Int = 0,
)

/** 乐迷团。 */
data class NeteaseFansGroup(val id: Long, val name: String, val avatarUrl: String?, val level: String, val note: String)

/** 乐迷团笔记。 */
data class NeteaseFansNote(val id: String, val nickname: String, val avatarUrl: String?, val text: String, val pics: List<String>, val time: Long, val likes: Int)

data class NeteaseCollection(
    val summary: NeteasePlaylistSummary,
    val description: String,
    val songs: List<NeteaseSong>,
    val ownerId: Long = 0,
    val artistId: Long = 0,
    val tags: List<String> = emptyList(),
    val complete: Boolean = true,
    val saved: Boolean? = null,
)

data class NeteaseArtistHome(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
    val coverUrl: String?,
    val alias: String,
    val identity: String,
    val briefDesc: String,
    val sections: List<Pair<String, String>>,
    val songCount: Int,
    val albumCount: Int,
    val mvCount: Int,
    val accountUserId: Long = 0,
    val followed: Boolean = false,
)

data class NeteaseSheet(
    val id: Long,
    val songId: Long,
    val name: String,
    val instrument: String,
    val pageCount: Int,
    val musicKey: String,
    val playVersion: String,
    val difficulty: String,
    val coverUrl: String?,
    val userName: String,
    val sourceDesc: String = "",
    val canView: Boolean = true,
    val types: List<String> = emptyList(),
    val source: Int = 0,
)

data class NeteaseWikiSection(val title: String, val entries: List<NeteaseWikiEntry>)

data class NeteaseWikiEntry(val title: String, val text: String, val imageUrl: String?, val target: NeteaseTarget? = null)

data class NeteaseWikiContribution(val name: String, val artists: String, val time: Long, val status: Int, val type: Int)

data class NeteaseArtist(val id: Long, val name: String, val pictureUrl: String?, val albumCount: Int)

data class NeteaseSearchResult(
    val songs: List<NeteaseSong> = emptyList(),
    val playlists: List<NeteasePlaylistSummary> = emptyList(),
    val albums: List<NeteasePlaylistSummary> = emptyList(),
    val artists: List<NeteaseArtist> = emptyList(),
    val total: Int = 0,
)

data class NeteaseSong(
    val id: Long,
    val title: String,
    val artists: List<String>,
    val album: String,
    val durationMs: Long,
    val coverUrl: String?,
    val unavailable: Boolean,
    val albumId: Long = 0,
    val artistIds: List<Long> = emptyList(),
    val mvId: Long = 0,
    val disc: String = "",
    /** 网易云给歌曲打的一组标记，判断语种时用；0 是不知道 */
    val mark: Long = 0,
) {
    val artist: String get() = artists.joinToString(" / ").ifBlank { "未知艺术家" }

    fun toTrack(): Track = Track(
        id = trackId(id),
        uri = "ncm://song/$id",
        title = title.ifBlank { "未知歌曲" },
        artist = artist,
        album = album.ifBlank { "未知专辑" },
        durationMs = durationMs,
        displayName = title,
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
        artworkUrl = coverUrl,
    )

    companion object {
        /** 能不能放以 [details] 为准，没查到的保持原样 */
        internal fun withPlayability(rows: List<NeteaseRecentSong>, details: List<NeteaseSong>): List<NeteaseRecentSong> {
            val unavailable = details.associate { it.id to it.unavailable }
            return rows.map { row -> row.copy(song = row.song.copy(unavailable = unavailable[row.song.id] ?: row.song.unavailable)) }
        }

        fun trackId(songId: Long) = "ncm:$songId"
    }
}

enum class QrLoginState { WAITING, SCANNED, CONFIRMED, EXPIRED, ERROR }

data class QrLoginStatus(val state: QrLoginState, val nickname: String? = null, val message: String? = null)

class NeteaseClient(context: Context) {
    private val appContext: Context = context.applicationContext
    private val antiCheat by lazy { NeteaseAntiCheat(appContext) }

    init {
        ArtistAvatars.resolve = { names -> warmArtistAvatars(names) }
    }
    private var antiCheatToken: String? = null

    private val preferences = context.getSharedPreferences("netease_account", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    private val deviceId: String = preferences.getString(KEY_DEVICE, null)
        ?: java.util.UUID.randomUUID().toString().replace("-", "").take(32).uppercase(Locale.ROOT)
            .also { preferences.edit().putString(KEY_DEVICE, it).apply() }
    private val _account = MutableStateFlow(readAccount())
    val account: StateFlow<NeteaseAccount?> = _account.asStateFlow()

    private val _liked = MutableStateFlow<Set<Long>>(emptySet())
    val liked: StateFlow<Set<Long>> = _liked.asStateFlow()

    fun likedNow(): Set<Long> = _liked.value

    val signedIn: Boolean get() = cookie != null

    val musicUCookie: String? get() = cookie

    private val cookie: String? get() = preferences.getString(KEY_MUSIC_U, null)

    /**
     * 扫码登录用「电脑客户端」身份（和 NeteaseCloudMusicApi 的扫码模块一致）：
     * - 设备号持久保存，每次扫码都是同一台“电脑”，不再每次随机一个新设备；
     * - Cookie 只放客户端会带的字段，同一组字段也放进 eapi 明文 header；
     * - NMTID 只用服务端下发的，不自己伪造；
     * - 能拿到游客身份 MUSIC_A 就带上（官方客户端未登录时都会带）。
     * 手机和电视用的是同一套持久身份，两边同时开着登录页也不会互相覆盖。
     */
    suspend fun qrKey(): String = withContext(Dispatchers.IO) {
        anonymousToken()
        fun requestKey(): JSONObject = client.newCall(pcEapiRequest("/api/login/qrcode/unikey", JSONObject().put("type", 3))).execute().use { response ->
            require(response.isSuccessful) { "网易云请求失败（HTTP ${response.code}）" }
            rememberNmtId(response)
            JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
        }
        val result = requestKey()
        result.optString("unikey").takeIf(String::isNotBlank)
            ?: error(result.optString("message").ifBlank { "无法获取登录二维码（${result.optInt("code")}）" })
    }

    fun qrContent(key: String) = "https://music.163.com/login?codekey=$key"

    suspend fun qrStatus(key: String): QrLoginStatus = withContext(Dispatchers.IO) {
        client.newCall(pcEapiRequest("/api/login/qrcode/client/login", JSONObject().put("key", key).put("type", 3))).execute().use { response ->
            rememberNmtId(response)
            val body = JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
            when (val code = body.optInt("code")) {
                801 -> QrLoginStatus(QrLoginState.WAITING)
                802 -> QrLoginStatus(QrLoginState.SCANNED, body.optString("nickname").takeIf(String::isNotBlank))
                800 -> QrLoginStatus(QrLoginState.EXPIRED, message = "二维码已过期")
                803 -> {
                    val musicU = setCookieValue(response, "MUSIC_U")
                        ?: Regex("MUSIC_U=([^;]+)").find(body.optString("cookie"))?.groupValues?.get(1)
                    if (musicU.isNullOrBlank()) {
                        QrLoginStatus(QrLoginState.ERROR, message = "登录成功但没有拿到账号凭据，请改用 Cookie 登录")
                    } else {
                        saveCookie(musicU, setCookieValue(response, "__csrf"))
                        // 换了账号，按新的 MUSIC_U 重新生成 weapi 用的 Cookie
                        cookieJar.clear()
                        refreshAccount()
                        QrLoginStatus(QrLoginState.CONFIRMED)
                    }
                }
                8821, 8820 -> QrLoginStatus(
                    QrLoginState.ERROR,
                    message = body.optString("message").ifBlank { "网易云要求安全验证" } + "（$code），请稍后刷新二维码或改用 Cookie 登录",
                )
                else -> QrLoginStatus(QrLoginState.ERROR, message = body.optString("message").ifBlank { "登录状态未知" } + "（$code）")
            }
        }
    }

    /** 游客登录用的设备号：52 位大写十六进制，装好后一直不变。 */
    private val anonDeviceId: String by lazy {
        preferences.getString(KEY_ANON_DEVICE, null)
            ?: (1..52).map { "0123456789ABCDEF".random() }.joinToString("")
                .also { preferences.edit().putString(KEY_ANON_DEVICE, it).apply() }
    }

    @Volatile private var anonTriedAt = 0L

    /**
     * 游客身份 MUSIC_A：先用缓存；没有就向 register/anonimous 申请一次。
     * 网易云 2026 年起要求这个接口走新的 xeapi 加密，旧 weapi 可能拿不到；
     * 拿不到就不带，十分钟内不再重复申请，不影响扫码继续进行。
     */
    private fun anonymousToken(): String? {
        preferences.getString(KEY_MUSIC_A, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val now = System.currentTimeMillis()
        if (now - anonTriedAt < 10 * 60_000L) return null
        anonTriedAt = now
        val key = ANON_XOR_KEY.toByteArray(Charsets.US_ASCII)
        val xored = anonDeviceId.toByteArray(Charsets.US_ASCII).mapIndexed { i, b -> (b.toInt() xor key[i % key.size].toInt()).toByte() }.toByteArray()
        val digest = android.util.Base64.encodeToString(MessageDigest.getInstance("MD5").digest(xored), android.util.Base64.NO_WRAP)
        val username = android.util.Base64.encodeToString("$anonDeviceId $digest".toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
        val token = runCatching {
            val text = JSONObject().put("username", username).put("csrf_token", "").toString()
            val secret = String(CharArray(16) { WEAPI_CHARS.random() })
            val request = Request.Builder()
                .url("https://music.163.com/weapi/register/anonimous")
                .post(
                    FormBody.Builder()
                        .add("params", weapiAes(weapiAes(text, WEAPI_PRESET_KEY), secret))
                        .add("encSecKey", weapiRsa(secret.reversed()))
                        .build(),
                )
                .header("User-Agent", OSX_UA)
                .header("Referer", "https://music.163.com")
                .header("Cookie", "os=pc; appver=$PC_APPVER; deviceId=$anonDeviceId")
                .build()
            client.newCall(request).execute().use { setCookieValue(it, "MUSIC_A") }
        }.getOrNull()
        token?.let { preferences.edit().putString(KEY_MUSIC_A, it).apply() }
        return token
    }

    private fun setCookieValue(response: okhttp3.Response, name: String): String? =
        response.headers("Set-Cookie").firstNotNullOfOrNull { header ->
            Regex("(?:^|;\\s*)$name=([^;]+)").find(header)?.groupValues?.get(1)?.takeIf { it.isNotBlank() && it != "deleted" }
        }

    private fun rememberNmtId(response: okhttp3.Response) {
        setCookieValue(response, "NMTID")?.let { preferences.edit().putString(KEY_NMTID, it).apply() }
    }

    private fun clientHeader(os: String, appver: String, osver: String, extra: Map<String, String>): LinkedHashMap<String, String> {
        val now = System.currentTimeMillis()
        val header = linkedMapOf(
            "osver" to osver,
            "deviceId" to anonDeviceId,
            "os" to os,
            "appver" to appver,
            "versioncode" to "140",
            "mobilename" to "",
            "buildver" to (now / 1000).toString(),
            "resolution" to "1920x1080",
            "__csrf" to "",
            "channel" to "netease",
            "requestId" to "${now}_${(0..999).random().toString().padStart(4, '0')}",
        )
        header.putAll(extra)
        preferences.getString(KEY_NMTID, null)?.takeIf { it.isNotBlank() }?.let { header["NMTID"] = it }
        return header
    }

    private fun cookieLine(header: Map<String, String>): String = header.entries.joinToString("; ") {
        java.net.URLEncoder.encode(it.key, "UTF-8") + "=" + java.net.URLEncoder.encode(it.value, "UTF-8")
    }

    /** 未登录状态下以电脑客户端身份发 eapi 请求（扫码登录用）。 */
    private fun pcEapiRequest(path: String, params: JSONObject): Request {
        val extra = preferences.getString(KEY_MUSIC_A, null)?.takeIf { it.isNotBlank() }?.let { mapOf("MUSIC_A" to it) }.orEmpty()
        val header = clientHeader("pc", PC_APPVER, PC_OSVER, extra)
        params.put("header", JSONObject(header as Map<*, *>)).put("e_r", false)
        return Request.Builder()
            .url("$PC_EAPI_HOST/e" + path.removePrefix("/"))
            .post(FormBody.Builder().add("params", eapiCipher(path, params)).build())
            .header("User-Agent", IPHONE_UA)
            .header("Cookie", cookieLine(header))
            .build()
    }

    suspend fun signInWithCookie(raw: String): NeteaseAccount = withContext(Dispatchers.IO) {
        val value = Regex("MUSIC_U=([^;\\s]+)").find(raw)?.groupValues?.get(1) ?: raw.trim().trim('"', ';')
        require(value.length > 40 && !value.contains(' ')) { "没有识别到 MUSIC_U" }
        saveCookie(value)
        refreshAccount() ?: run {
            signOut()
            error("这个凭据无效或已过期")
        }
    }

    fun signOut() {
        csrfToken = null
        preferences.edit().remove(KEY_MUSIC_U).remove(KEY_ACCOUNT).remove(KEY_CSRF).apply()
        _account.value = null
    }

    private fun saveCookie(musicU: String, csrfValue: String? = null) {
        preferences.edit().putString(KEY_MUSIC_U, musicU).apply()
        if (!csrfValue.isNullOrBlank()) {
            csrfToken = csrfValue
            preferences.edit().putString(KEY_CSRF, csrfValue).apply()
        }
    }

    suspend fun refreshAccount(): NeteaseAccount? = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext null
        val result = runCatching { eapi("/api/nuser/account/get", JSONObject()) }.getOrNull() ?: return@withContext _account.value
        val profile = result.optJSONObject("profile")
        if (profile == null) {
            if (result.optInt("code") == 200 || result.optInt("code") == 301) signOut()
            return@withContext null
        }
        val account = NeteaseAccount(
            userId = profile.optLong("userId"),
            nickname = profile.optString("nickname"),
            avatarUrl = profile.optString("avatarUrl").https(),
            vipType = profile.optInt("vipType"),
        )
        preferences.edit().putString(
            KEY_ACCOUNT,
            JSONObject().put("id", account.userId).put("name", account.nickname).put("avatar", account.avatarUrl).put("vip", account.vipType).toString(),
        ).apply()
        _account.value = account
        account
    }

    private fun readAccount(): NeteaseAccount? = preferences.getString(KEY_ACCOUNT, null)?.let { raw ->
        runCatching {
            val row = JSONObject(raw)
            NeteaseAccount(row.getLong("id"), row.optString("name"), row.optString("avatar").takeIf(String::isNotBlank), row.optInt("vip"))
        }.getOrNull()
    }

    suspend fun playlists(): List<NeteasePlaylistSummary> = withContext(Dispatchers.IO) {
        val account = _account.value ?: refreshAccount() ?: error("请先登录网易云音乐")
        val result = eapi(
            "/api/user/playlist",
            JSONObject().put("uid", account.userId.toString()).put("limit", "1000").put("offset", "0").put("includeVideo", "true"),
        )
        result.optJSONArray("playlist").objects().map { row ->
            val creator = row.optJSONObject("creator")
            NeteasePlaylistSummary(
                id = row.optLong("id"),
                name = row.optString("name"),
                coverUrl = row.optString("coverImgUrl").https(),
                trackCount = row.optInt("trackCount"),
                creator = creator?.optString("nickname").orEmpty(),
                liked = row.optInt("specialType") == 5,
                own = creator?.optLong("userId") == account.userId,
            )
        }
    }

    suspend fun playlistSongs(id: Long): List<NeteaseSong> = withContext(Dispatchers.IO) {
        val detail = eapi("/api/v6/playlist/detail", JSONObject().put("id", id.toString()).put("n", "100000").put("s", "8"))
        val playlist = detail.optJSONObject("playlist") ?: error(detail.optString("message").ifBlank { "歌单不可用" })
        val ids = playlist.optJSONArray("trackIds").objects().map { it.optLong("id") }.filter { it > 0 }
        val privileges = HashMap<Long, JSONObject>()
        detail.optJSONArray("privileges").objects().forEach { privileges[it.optLong("id")] = it }
        val songs = java.util.concurrent.ConcurrentHashMap<Long, NeteaseSong>()
        playlist.optJSONArray("tracks").objects().forEach { row -> song(row, privileges[row.optLong("id")])?.let { songs[it.id] = it } }
        val missing = ids.filter { !songs.containsKey(it) }.chunked(500)
        kotlinx.coroutines.coroutineScope {
            val gate = kotlinx.coroutines.sync.Semaphore(4)
            missing.map { chunk ->
                async { gate.withPermit { songDetails(chunk).forEach { songs[it.id] = it } } }
            }.forEach { it.await() }
        }
        ids.mapNotNull(songs::get).also { runCatching { writeCache(id, it) } }
    }

    private val listCache = java.io.File(context.cacheDir, "ncm-lists").apply { mkdirs() }

    suspend fun cachedSongs(playlistId: Long): List<NeteaseSong>? = withContext(Dispatchers.IO) {
        val file = java.io.File(listCache, "$playlistId.json")
        if (!file.isFile) return@withContext null
        CacheLimit.used(file)
        runCatching {
            JSONArray(file.readText()).objects().map { row ->
                NeteaseSong(
                    id = row.optLong("i"),
                    title = row.optString("t"),
                    artists = row.optJSONArray("a").let { a -> (0 until (a?.length() ?: 0)).map { a!!.optString(it) } },
                    album = row.optString("al"),
                    durationMs = row.optLong("d"),
                    coverUrl = row.optString("c").takeIf(String::isNotBlank),
                    unavailable = row.optBoolean("u"),
                    albumId = row.optLong("ai"),
                    artistIds = row.optJSONArray("ar").let { a -> (0 until (a?.length() ?: 0)).map { a!!.optLong(it) } },
                    mvId = row.optLong("mv"),
                    mark = row.optLong("mk"),
                )
            }
        }.getOrNull()
    }

    private fun writeCache(playlistId: Long, songs: List<NeteaseSong>) {
        val rows = JSONArray()
        songs.forEach { s ->
            rows.put(
                JSONObject().put("i", s.id).put("t", s.title).put("a", JSONArray(s.artists)).put("al", s.album)
                    .put("d", s.durationMs).put("c", s.coverUrl.orEmpty()).put("u", s.unavailable)
                    .put("ai", s.albumId).put("ar", JSONArray(s.artistIds)).put("mv", s.mvId).put("mk", s.mark),
            )
        }
        val file = java.io.File(listCache, "$playlistId.json")
        val temp = java.io.File(listCache, "$playlistId.json.tmp")
        listCache.mkdirs()
        temp.writeText(rows.toString())
        temp.renameTo(file)
        CacheLimit.wrote(file.length())
    }

    suspend fun songDetails(ids: List<Long>): List<NeteaseSong> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val c = JSONArray().apply { ids.forEach { put(JSONObject().put("id", it)) } }
        val result = eapi("/api/v3/song/detail", JSONObject().put("c", c.toString()))
        val privileges = HashMap<Long, JSONObject>()
        result.optJSONArray("privileges").objects().forEach { privileges[it.optLong("id")] = it }
        result.optJSONArray("songs").objects().mapNotNull { song(it, privileges[it.optLong("id")]) }
    }

    suspend fun likedIds(): Set<Long> = withContext(Dispatchers.IO) {
        val account = _account.value ?: return@withContext emptySet()
        val result = eapi("/api/song/like/get", JSONObject().put("uid", account.userId.toString()))
        val ids = result.optJSONArray("ids") ?: return@withContext emptySet()
        (0 until ids.length()).mapTo(HashSet()) { ids.optLong(it) }.also { _liked.value = it }
    }

    suspend fun setLiked(id: Long, liked: Boolean) = withContext(Dispatchers.IO) {
        val result = eapi("/api/radio/like", JSONObject().put("alg", "itembased").put("trackId", id.toString()).put("like", liked.toString()).put("time", "3"))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "操作失败" } }
        _liked.value = if (liked) _liked.value + id else _liked.value - id
    }

    suspend fun userStatus(uid: Long): String? = withContext(Dispatchers.IO) {
        runCatching {
            val result = api("/api/social/user/status", JSONObject().put("visitorId", uid.toString()))
            fun find(node: Any?, depth: Int): String? {
                if (depth > 4) return null
                when (node) {
                    is JSONObject -> {
                        for (key in listOf("content", "statusText", "text", "title", "desc")) {
                            val value = node.opt(key)
                            if (value is String && value.isNotBlank() && value != "null") return value
                        }
                        node.keys().forEach { key -> find(node.opt(key), depth + 1)?.let { return it } }
                    }
                    is JSONArray -> for (i in 0 until node.length()) find(node.opt(i), depth + 1)?.let { return it }
                }
                return null
            }
            find(result.opt("data"), 0)
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 }
    }

    suspend fun song(id: Long): NeteaseSong? = songDetails(listOf(id)).firstOrNull()

    suspend fun addToPlaylist(playlistId: Long, songIds: List<Long>): Boolean = withContext(Dispatchers.IO) {
        val result = eapi(
            "/api/playlist/manipulate/tracks",
            JSONObject().put("op", "add").put("pid", playlistId.toString())
                .put("trackIds", JSONArray(songIds).toString()).put("imme", "true"),
        )
        when (val code = result.optInt("code")) {
            200 -> true
            502 -> false
            else -> error(result.optString("message").ifBlank { "收藏失败（$code）" })
        }
    }

    suspend fun removeFromPlaylist(playlistId: Long, songIds: List<Long>) = withContext(Dispatchers.IO) {
        val result = eapi(
            "/api/playlist/manipulate/tracks",
            JSONObject().put("op", "del").put("pid", playlistId.toString())
                .put("trackIds", JSONArray(songIds).toString()).put("imme", "true"),
        )
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "移除失败" } }
    }

    suspend fun redCount(songId: Long): Long? = withContext(Dispatchers.IO) {
        runCatching {
            api("/api/song/red/count", JSONObject().put("songId", songId.toString()))
                .optJSONObject("data")?.optLong("count", -1)?.takeIf { it >= 0 }
        }.getOrNull()
    }

    suspend fun savedAlbums(offset: Int = 0): Pair<List<NeteasePlaylistSummary>, Boolean> = withContext(Dispatchers.IO) {
        val result = eapi("/api/album/sublist", JSONObject().put("limit", "50").put("offset", offset.toString()).put("total", "true"))
        val rows = result.optJSONArray("data").objects().map { row ->
            NeteasePlaylistSummary(
                id = row.optLong("id"),
                name = row.optString("name"),
                coverUrl = row.optString("picUrl").https(),
                trackCount = row.optInt("size"),
                creator = row.optJSONArray("artists").objects().joinToString(" / ") { it.optString("name") },
                artists = NeteaseAlbumArtists.parse(row),
                liked = false,
                own = false,
                kind = NeteaseCollectionKind.ALBUM,
            )
        }
        rows to result.optBoolean("hasMore")
    }

    suspend fun albumSaved(albumId: Long): Boolean? = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext null
        runCatching {
            val result = api("/api/album/detail/dynamic", JSONObject().put("id", albumId.toString()))
            if (result.optInt("code") == 200 && result.has("isSub")) result.optBoolean("isSub") else null
        }.getOrNull() ?: runCatching {
            var offset = 0
            repeat(10) {
                val (rows, more) = savedAlbums(offset)
                if (rows.any { it.id == albumId }) return@runCatching true
                if (!more || rows.isEmpty()) return@runCatching false
                offset += rows.size
            }
            null
        }.getOrNull()
    }

    suspend fun setAlbumSaved(albumId: Long, saved: Boolean) = withContext(Dispatchers.IO) {
        val result = eapi(if (saved) "/api/album/sub" else "/api/album/unsub", JSONObject().put("id", albumId.toString()))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "操作失败" } }
    }

    suspend fun setPlaylistSaved(playlistId: Long, saved: Boolean) = withContext(Dispatchers.IO) {
        val result = eapi(if (saved) "/api/playlist/subscribe" else "/api/playlist/unsubscribe", JSONObject().put("id", playlistId.toString()))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "操作失败" } }
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        val result = eapi("/api/playlist/remove", JSONObject().put("ids", "[$playlistId]"))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "删除失败" } }
    }

    suspend fun updatePlaylistTags(playlistId: Long, tags: List<String>) = withContext(Dispatchers.IO) {
        val result = eapi("/api/playlist/tags/update", JSONObject().put("id", playlistId.toString()).put("tags", tags.take(3).joinToString(";")))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "修改分类失败" } }
    }

    data class PlaylistMeta(val name: String, val desc: String, val tags: List<String>, val coverUrl: String?)

    suspend fun playlistMeta(playlistId: Long): PlaylistMeta = withContext(Dispatchers.IO) {
        val detail = eapi("/api/v6/playlist/detail", JSONObject().put("id", playlistId.toString()).put("n", "0").put("s", "0"))
        val row = detail.optJSONObject("playlist") ?: error(detail.optString("message").ifBlank { "读取歌单信息失败" })
        PlaylistMeta(
            name = row.optString("name"),
            desc = row.optString("description").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            tags = row.optJSONArray("tags")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { tag -> tag.isNotBlank() } } }.orEmpty(),
            coverUrl = row.optString("coverImgUrl").https(),
        )
    }

    suspend fun updatePlaylist(playlistId: Long, name: String, desc: String, tags: List<String>) = withContext(Dispatchers.IO) {
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString(";")
        val nameResult = eapi("/api/playlist/update/name", JSONObject().put("id", playlistId.toString()).put("name", name))
        require(nameResult.optInt("code", 200) == 200) { nameResult.optString("message").ifBlank { "修改名称失败" } }
        val descResult = eapi("/api/playlist/desc/update", JSONObject().put("id", playlistId.toString()).put("desc", desc))
        require(descResult.optInt("code", 200) == 200) { descResult.optString("message").ifBlank { "修改简介失败" } }
        if (cleanTags.isNotEmpty()) {
            val tagResult = eapi("/api/playlist/tags/update", JSONObject().put("id", playlistId.toString()).put("tags", cleanTags))
            require(tagResult.optInt("code", 200) == 200) { tagResult.optString("message").ifBlank { "修改标签失败" } }
        }
    }

    suspend fun uploadPlaylistCover(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val token = weapiBlockingAt(
            "https://music.163.com/weapi/nos/token/alloc",
            JSONObject()
                .put("bucket", "yyimgs")
                .put("ext", "jpg")
                .put("filename", "cover.jpg")
                .put("local", false)
                .put("nos_product", 0)
                .put("return_body", "{'code':200,'size':'\$(ObjectSize)'}")
                .put("type", "other"),
        )
        val result = token.optJSONObject("result") ?: error(token.optString("message").ifBlank { "申请上传凭证失败" })
        val objectKey = result.optString("objectKey")
        val nosToken = result.optString("token")
        val docId = result.optString("docId")
        require(objectKey.isNotBlank() && nosToken.isNotBlank()) { "申请上传凭证失败" }
        val uploadUrl = "https://nosup-hz1.127.net/yyimgs/" + objectKey + "?offset=0&complete=true&version=1.0"
        val request = Request.Builder()
            .url(uploadUrl)
            .post(bytes.toRequestBody("image/jpeg".toMediaType()))
            .header("x-nos-token", nosToken)
            .header("User-Agent", "NeteaseMusic/9.1.0 (Android)")
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            require(response.isSuccessful) { "上传封面失败（HTTP ${response.code}）" }
        }
        val crop = weapiBlockingAt("https://music.163.com/upload/img/op?id=" + docId + "&op=0y0y300y300")
        crop.optString("id").takeIf { it.isNotBlank() } ?: error(crop.optString("message").ifBlank { "上传封面失败" })
    }

    suspend fun setPlaylistCover(playlistId: Long, coverImgId: String) = withContext(Dispatchers.IO) {
        val result = weapiBlockingAt("https://music.163.com/weapi/playlist/cover/update", JSONObject().put("id", playlistId.toString()).put("coverImgId", coverImgId))
        require(result.optInt("code", 200) == 200) { result.optString("message").ifBlank { "更换封面失败" } }
    }

    suspend fun reorderPlaylists(ids: List<Long>) = withContext(Dispatchers.IO) {
        val result = eapi("/api/playlist/order/update", JSONObject().put("ids", JSONArray(ids).toString()))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "保存排序失败" } }
    }

    suspend fun createPlaylist(name: String, private: Boolean = false): Long = withContext(Dispatchers.IO) {
        val result = eapi("/api/playlist/create", JSONObject().put("name", name).put("privacy", if (private) "10" else "0").put("type", "NORMAL"))
        result.optJSONObject("playlist")?.optLong("id")?.takeIf { it > 0 } ?: error(result.optString("message").ifBlank { "创建失败" })
    }

    suspend fun playRanking(allTime: Boolean, userId: Long? = null): List<Pair<NeteaseSong, Int>> = withContext(Dispatchers.IO) {
        val uid = userId ?: _account.value?.userId ?: error("请先登录网易云音乐")
        val result = eapi("/api/v1/play/record", JSONObject().put("uid", uid.toString()).put("type", if (allTime) "0" else "1"))
        if (result.optInt("code") != 200) error(result.optString("message").ifBlank { "听歌排行不可见" })
        result.optJSONArray(if (allTime) "allData" else "weekData").objects().mapNotNull { row ->
            val song = row.optJSONObject("song")?.let { song(it, it.optJSONObject("privilege")) } ?: return@mapNotNull null
            song to row.optInt("playCount")
        }
    }

    /** 最近播放的歌曲（账号里的播放记录，和网易云 App「最近播放」一致）。 */
    suspend fun recentSongs(limit: Int = 300): List<NeteaseRecentSong> = withContext(Dispatchers.IO) {
        if (cookie == null) error("请先登录网易云音乐")
        val result = api("/api/play-record/song/list", JSONObject().put("limit", limit.toString()))
        if (result.optInt("code", 200) != 200) error(result.optString("message").ifBlank { "最近播放加载失败" })
        val rows = result.optJSONObject("data")?.optJSONArray("list").objects().mapNotNull { row ->
            val data = row.optJSONObject("data") ?: return@mapNotNull null
            val song = song(data, data.optJSONObject("privilege")) ?: return@mapNotNull null
            NeteaseRecentSong(song, row.optLong("playTime"))
        }
        // 播放记录里没有播放权限，会员歌和下架的歌看起来都能放；补查一次，和搜索结果用同样的判断
        val details = try {
            rows.map { it.song.id }.distinct().chunked(500).flatMap { songDetails(it) }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            emptyList()
        }
        NeteaseSong.withPlayability(rows, details)
    }

    /** 好友动态（关注的人发的动态），lastTime 传上一页返回的游标，首页传 -1。 */
    suspend fun friendEvents(lastTime: Long = -1): Triple<List<NeteaseEvent>, Long, Boolean> = withContext(Dispatchers.IO) {
        if (cookie == null) error("请先登录网易云音乐")
        val result = api("/api/v1/event/get", JSONObject().put("pagesize", "20").put("lasttime", lastTime.toString()).put("getcounts", "true"))
        if (result.optInt("code", 200) != 200) error(result.optString("message").ifBlank { "动态加载失败" })
        val events = result.optJSONArray("event").objects().mapNotNull(::event)
        Triple(events, result.optLong("lasttime", -1), result.optBoolean("more"))
    }

    private fun event(row: JSONObject): NeteaseEvent? {
        val user = row.optJSONObject("user")?.let(::friend) ?: return null
        val body = runCatching { JSONObject(row.optString("json")) }.getOrNull() ?: JSONObject()
        val song = body.optJSONObject("song")?.let { song(it, null) }
        val playlist = body.optJSONObject("playlist")?.let { pl ->
            NeteasePlaylistSummary(
                id = pl.optLong("id"),
                name = pl.optString("name"),
                coverUrl = pl.optString("coverImgUrl").https()?.let { "$it?param=300y300" },
                trackCount = pl.optInt("trackCount"),
                creator = pl.optJSONObject("creator")?.optString("nickname").orEmpty(),
                liked = false,
                own = false,
            )
        }?.takeIf { it.id > 0 }
        val album = body.optJSONObject("album")?.let { al ->
            NeteasePlaylistSummary(
                id = al.optLong("id"),
                name = al.optString("name"),
                coverUrl = al.optString("picUrl").https()?.let { "$it?param=300y300" },
                trackCount = al.optInt("size"),
                creator = al.optJSONObject("artist")?.optString("name").orEmpty(),
                liked = false,
                own = false,
                kind = NeteaseCollectionKind.ALBUM,
            )
        }?.takeIf { it.id > 0 }
        val action = when (row.optInt("type")) {
            18 -> "分享单曲"
            19 -> "分享专辑"
            13 -> "分享歌单"
            17, 28 -> "分享电台"
            21, 41 -> "分享视频"
            22 -> "转发"
            24 -> "分享专栏文章"
            35 -> "分享歌单"
            39 -> "发布视频"
            else -> "发布动态"
        }
        val pics = row.optJSONArray("pics").objects().mapNotNull { pic ->
            (pic.optString("originUrl").https() ?: pic.optString("rectangleUrl").https() ?: pic.optString("squareUrl").https())
        }
        val info = row.optJSONObject("info")
        return NeteaseEvent(
            id = row.optLong("id"),
            user = user,
            time = row.optLong("eventTime"),
            action = action,
            text = body.optString("msg").takeIf { it != "null" }.orEmpty(),
            pics = pics,
            song = song,
            playlist = playlist ?: album,
            likes = info?.optInt("likedCount") ?: 0,
            comments = info?.optInt("commentCount") ?: 0,
            shares = info?.optInt("shareCount") ?: 0,
            threadId = info?.optString("threadId")?.takeIf { it.isNotBlank() && it != "null" }
                ?: "A_EV_2_${row.optLong("id")}_${user.userId}",
            liked = info?.optBoolean("liked") ?: false,
            privacy = row.optInt("privacySetting", 0),
        )
    }

    fun eventLink(event: NeteaseEvent) = "https://music.163.com/event?id=${event.id}&uid=${event.user.userId}"

    /** 删除自己的动态。 */
    suspend fun deleteEvent(id: Long) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val params = JSONObject().put("id", id.toString())
        val result = runCatching { weapiBlocking("/api/event/delete", params) }.getOrNull()?.takeIf { it.optInt("code") == 200 }
            ?: eapi("/api/event/delete", params)
        require(result.optInt("code") == 200) { result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "删除失败（${result.optInt("code")}）" }
    }

    /** 修改自己动态的可见范围。 */
    suspend fun setEventPrivacy(id: Long, privacy: Int) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val params = JSONObject().put("eventId", id.toString()).put("privacy", privacy)
        val result = runCatching { eapi("/api/event/privacy/op", params) }.getOrNull()?.takeIf { it.optInt("code") == 200 }
            ?: weapiBlocking("/api/event/privacy/op", params)
        require(result.optInt("code") == 200) { result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "修改失败（${result.optInt("code")}）" }
    }

    /** 转发别人的动态到自己的动态。 */
    suspend fun forwardEvent(event: NeteaseEvent, text: String) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val params = JSONObject().put("forwards", text.take(140)).put("id", event.id.toString()).put("eventUserId", event.user.userId.toString())
        val result = runCatching { eapi("/api/event/forward", params) }.getOrNull()?.takeIf { it.optInt("code") == 200 }
            ?: weapiBlocking("/api/event/forward", params)
        require(result.optInt("code") == 200) { result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "转发失败（${result.optInt("code")}）" }
    }

    /** 自己最新一条动态的 id（发布接口没返回 id 时用来补设可见范围）。 */
    private fun myLatestEventId(): Long? = runCatching {
        val uid = account.value?.userId ?: return null
        eapiBlocking("/api/event/get/$uid", JSONObject().put("getcounts", "true").put("time", "-1").put("limit", "1").put("total", "false"))
            .optJSONArray("events").objects().firstOrNull()?.optLong("id")?.takeIf { it > 0 }
    }.getOrNull()

    /**
     * 动态页顶栏的好友：最近私信的人（带最后聊天时间）+ 我关注的人。
     * 网易云没有公开的「在线好友」列表，状态再由界面逐个用 [userStatus] 补上。
     */
    suspend fun onlineFriends(): List<Pair<NeteaseFriend, Long>> = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext emptyList()
        val (threads, followed) = kotlinx.coroutines.coroutineScope {
            val a = async { runCatching { messageThreads() }.getOrDefault(emptyList()) }
            val b = async { runCatching { follows() }.getOrDefault(emptyList()) }
            a.await() to b.await()
        }
        val recent = threads.map { NeteaseFriend(it.userId, it.nickname, it.avatarUrl) to it.time }
        (recent + followed.map { it to 0L }).filter { it.first.userId > 0 }.distinctBy { it.first.userId }.take(40)
    }

    /** 我加入的乐迷团。 */
    suspend fun fansGroups(): List<NeteaseFansGroup> = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val result = eapi("/api/social/fansgroup/bff/user/groups/get", JSONObject())
        if (result.optInt("code", 200) != 200) error(result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "乐迷团加载失败")
        firstObjectArray(result.opt("data") ?: result, 0).mapNotNull { row ->
            val id = deepLong(row, listOf("groupId", "fansGroupId", "id")) ?: return@mapNotNull null
            NeteaseFansGroup(
                id = id,
                name = deepString(row, listOf("groupName", "fansGroupName", "name", "artistName", "title")).orEmpty(),
                avatarUrl = deepString(row, listOf("avatarUrl", "artistAvatar", "artistAvatarUrl", "groupAvatar", "coverUrl", "imgUrl", "picUrl", "avatar"))?.https(),
                level = deepString(row, listOf("levelName", "nameplateName", "gradeName", "levelDesc")) ?: deepLong(row, listOf("level", "fansLevel", "nameplateLevel", "grade"))?.let { "Lv.$it" }.orEmpty(),
                note = deepString(row, listOf("memberCountDesc", "memberDesc", "subTitle", "desc", "description")).orEmpty(),
            )
        }.distinctBy { it.id }
    }

    /** 乐迷团推荐笔记。 */
    suspend fun fansGroupNotes(groupId: Long): List<NeteaseFansNote> = withContext(Dispatchers.IO) {
        val result = eapi(
            "/api/fans/group/feed/recommend/get",
            JSONObject().put("artistSelf", "0").put("fansGroupId", groupId.toString()).put("cursor", "0").put("size", "20"),
        )
        if (result.optInt("code", 200) != 200) error(result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "笔记加载失败")
        firstObjectArray(result.opt("data") ?: result, 0).mapIndexedNotNull { index, row ->
            val text = deepString(row, listOf("content", "text", "msg", "title", "summary")).orEmpty()
            val pics = buildList {
                fun collect(node: Any?, depth: Int) {
                    if (depth > 4 || size >= 9) return
                    when (node) {
                        is JSONObject -> node.keys().forEach { key ->
                            val value = node.opt(key)
                            if (value is String && (key.contains("url", true) || key.contains("pic", true) || key.contains("img", true)) &&
                                value.startsWith("http") && !key.contains("avatar", true) &&
                                Regex("\\.(jpg|jpeg|png|gif|webp)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(value)) add(value.https() ?: value)
                            else collect(value, depth + 1)
                        }
                        is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), depth + 1)
                    }
                }
                (row.optJSONArray("pics") ?: row.optJSONArray("images") ?: row.optJSONArray("imgList") ?: row.optJSONArray("picList"))?.let { collect(it, 0) }
            }.distinct()
            if (text.isBlank() && pics.isEmpty()) return@mapIndexedNotNull null
            NeteaseFansNote(
                id = deepString(row, listOf("id", "noteId", "resourceId", "threadId")) ?: "n$index",
                nickname = deepString(row, listOf("nickname", "nickName", "userName")).orEmpty(),
                avatarUrl = deepString(row, listOf("avatarUrl", "avatar"))?.https(),
                text = text,
                pics = pics,
                time = deepLong(row, listOf("publishTime", "createTime", "eventTime", "time")) ?: 0L,
                likes = deepLong(row, listOf("likedCount", "likeCount", "praiseCount"))?.toInt() ?: 0,
            )
        }
    }

    private fun firstObjectArray(node: Any?, depth: Int): List<JSONObject> {
        if (depth > 4) return emptyList()
        when (node) {
            is JSONArray -> {
                val objects = node.objects()
                if (objects.isNotEmpty()) return objects
            }
            is JSONObject -> {
                for (key in listOf("list", "records", "groups", "fansGroups", "feeds", "notes", "items", "data")) {
                    firstObjectArray(node.opt(key), depth + 1).takeIf { it.isNotEmpty() }?.let { return it }
                }
                node.keys().forEach { key -> firstObjectArray(node.opt(key), depth + 1).takeIf { it.isNotEmpty() }?.let { return it } }
            }
        }
        return emptyList()
    }

    private fun deepString(node: JSONObject, keys: List<String>): String? {
        var level = listOf(node)
        repeat(3) {
            for (key in keys) for (item in level) {
                val value = item.opt(key)
                if (value is String && value.isNotBlank() && value != "null") return value.trim()
            }
            level = level.flatMap { item -> item.keys().asSequence().mapNotNull { item.opt(it) as? JSONObject }.toList() }
            if (level.isEmpty()) return null
        }
        return null
    }

    private fun deepLong(node: JSONObject, keys: List<String>): Long? {
        var level = listOf(node)
        repeat(3) {
            for (key in keys) for (item in level) {
                when (val value = item.opt(key)) {
                    is Number -> value.toLong().takeIf { it > 0 }?.let { return it }
                    is String -> value.toLongOrNull()?.takeIf { it > 0 }?.let { return it }
                }
            }
            level = level.flatMap { item -> item.keys().asSequence().mapNotNull { item.opt(it) as? JSONObject }.toList() }
            if (level.isEmpty()) return null
        }
        return null
    }

    /** 给动态点赞 / 取消点赞。 */
    suspend fun likeEvent(threadId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val path = if (liked) "/api/resource/like" else "/api/resource/unlike"
        val result = runCatching { eapi(path, JSONObject().put("threadId", threadId)) }
            .getOrElse { weapiBlocking(path, JSONObject().put("threadId", threadId)) }
        val code = result.optInt("code")
        require(code == 200) { result.optString("message").ifBlank { "点赞失败（$code）" } }
    }

    data class Podcast(val id: Long, val name: String, val coverUrl: String?, val host: String, val programCount: Int, val note: String = "")

    data class PodcastEpisode(val id: Long, val name: String, val coverUrl: String?, val durationMs: Long, val time: Long, val listeners: Long, val song: NeteaseSong?)

    private fun podcast(row: JSONObject) = Podcast(
        id = row.optLong("id"),
        name = row.optString("name"),
        coverUrl = (row.optString("picUrl").https() ?: row.optString("intervenePicUrl").https())?.let { "$it?param=300y300" },
        host = row.optJSONObject("dj")?.optString("nickname").orEmpty(),
        programCount = row.optInt("programCount"),
        note = row.optString("rcmdtext").takeIf { it.isNotBlank() && it != "null" } ?: row.optString("desc").takeIf { it != "null" }.orEmpty(),
    )

    suspend fun subscribedPodcasts(): List<Podcast> = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext emptyList()
        eapi("/api/djradio/get/subed", JSONObject().put("limit", "100").put("offset", "0").put("total", "true"))
            .optJSONArray("djRadios").objects().map(::podcast)
    }

    /** 自己创建的播客（电台 / 声音专辑）。两个接口都试，合并去重。 */
    suspend fun myPodcasts(): List<Podcast> = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext emptyList()
        val uid = account.value?.userId ?: return@withContext emptyList()
        val found = LinkedHashMap<Long, Podcast>()
        runCatching {
            api("/api/djradio/get/byuser", JSONObject().put("userId", uid.toString()).put("limit", "100").put("offset", "0"))
                .optJSONArray("djRadios").objects().map(::podcast)
        }.getOrNull().orEmpty().forEach { found[it.id] = it }
        runCatching {
            eapi(
                "/api/voice/workbench/voicelist/search",
                JSONObject().put("fee", "-1").put("limit", "200").put("offset", "0").put("podcastName", ""),
            ).let { result ->
                val data = result.optJSONObject("data") ?: result
                (data.optJSONArray("list") ?: data.optJSONArray("voiceLists") ?: data.optJSONArray("records")).objects()
            }.map { row ->
                Podcast(
                    id = row.optLong("voiceListId").takeIf { it > 0 } ?: row.optLong("id"),
                    name = row.optString("voiceListName").takeIf { it.isNotBlank() && it != "null" } ?: row.optString("name"),
                    coverUrl = (row.optString("coverUrl").https() ?: row.optString("picUrl").https())?.let { "$it?param=300y300" },
                    host = account.value?.nickname.orEmpty(),
                    programCount = row.optInt("voiceCount").takeIf { it > 0 } ?: row.optInt("programCount"),
                )
            }
        }.getOrNull().orEmpty().filter { it.id > 0 && it.name.isNotBlank() }.forEach { found.putIfAbsent(it.id, it) }
        found.values.toList()
    }

    suspend fun hotPodcasts(offset: Int = 0): List<Podcast> = withContext(Dispatchers.IO) {
        api("/api/djradio/hot/v1", JSONObject().put("limit", "30").put("offset", offset.toString()))
            .optJSONArray("djRadios").objects().map(::podcast)
    }

    suspend fun podcastEpisodes(radioId: Long, offset: Int = 0): List<PodcastEpisode> = withContext(Dispatchers.IO) {
        val programs = runCatching {
            api("/api/dj/program/byradio", JSONObject().put("radioId", radioId.toString()).put("limit", "50").put("offset", offset.toString()).put("asc", "false"))
                .optJSONArray("programs").objects()
        }
        // 自己在创作者中心传的「声音」不一定挂在电台节目下，换声音专辑接口再取
        if (programs.getOrNull().isNullOrEmpty() && cookie != null) {
            val voices = runCatching { myVoices(radioId, offset) }.getOrNull()
            if (!voices.isNullOrEmpty()) return@withContext voices
        }
        programs.getOrThrow().map { row ->
                PodcastEpisode(
                    id = row.optLong("id"),
                    name = row.optString("name"),
                    coverUrl = row.optString("coverUrl").https()?.let { "$it?param=300y300" },
                    durationMs = row.optLong("duration"),
                    time = row.optLong("createTime"),
                    listeners = row.optLong("listenerCount"),
                    song = row.optJSONObject("mainSong")?.let { main ->
                        song(main, null)?.copy(coverUrl = row.optString("coverUrl").https()?.let { "$it?param=600y600" })
                    },
                )
            }
    }

    private suspend fun myVoices(voiceListId: Long, offset: Int): List<PodcastEpisode> {
        val result = eapi(
            "/api/voice/workbench/voices/by/voicelist",
            JSONObject().put("voiceListId", voiceListId.toString()).put("limit", "50").put("offset", offset.toString()),
        )
        val data = result.optJSONObject("data") ?: result
        return (data.optJSONArray("list") ?: data.optJSONArray("voices") ?: data.optJSONArray("records")).objects().mapNotNull { row ->
            val trackId = row.optLong("trackId").takeIf { it > 0 } ?: row.optLong("songId").takeIf { it > 0 } ?: return@mapNotNull null
            val name = row.optString("voiceName").takeIf { it.isNotBlank() && it != "null" } ?: row.optString("name")
            val cover = (row.optString("coverUrl").https() ?: row.optString("picUrl").https())
            val duration = row.optLong("duration").let { if (it in 1 until 100_000) it * 1000 else it }
            PodcastEpisode(
                id = row.optLong("voiceId").takeIf { it > 0 } ?: row.optLong("id"),
                name = name,
                coverUrl = cover?.let { "$it?param=300y300" },
                durationMs = duration,
                time = row.optLong("createTime").takeIf { it > 0 } ?: row.optLong("publishTime"),
                listeners = row.optLong("listenCount").takeIf { it > 0 } ?: row.optLong("playCount"),
                song = NeteaseSong(
                    id = trackId,
                    title = name,
                    artists = listOfNotNull(account.value?.nickname?.takeIf { it.isNotBlank() }),
                    album = "",
                    durationMs = duration,
                    coverUrl = cover?.let { "$it?param=600y600" },
                    unavailable = false,
                ),
            )
        }
    }

    suspend fun setPodcastSubscribed(radioId: Long, subscribed: Boolean) = withContext(Dispatchers.IO) {
        val result = eapi(if (subscribed) "/api/djradio/sub" else "/api/djradio/unsub", JSONObject().put("id", radioId.toString()))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "操作失败" } }
    }

    suspend fun mvUrl(mvId: Long, resolution: Int = 1080): String = withContext(Dispatchers.IO) {
        val data = api("/api/song/enhance/play/mv/url", JSONObject().put("id", mvId.toString()).put("r", resolution.toString())).optJSONObject("data")
        data?.optString("url")?.takeIf { it.startsWith("http") }?.replaceFirst("http://", "https://")
            ?: error(data?.optString("msg")?.takeIf(String::isNotBlank) ?: "这个 MV 暂时无法播放")
    }

    suspend fun mvDetail(mvId: Long): Triple<String, String, String?> = withContext(Dispatchers.IO) {
        val data = api("/api/v1/mv/detail", JSONObject().put("id", mvId.toString())).optJSONObject("data") ?: error("MV 不存在")
        Triple(data.optString("name"), data.optString("artistName"), data.optString("cover").https())
    }

    suspend fun search(keyword: String, type: Int, offset: Int = 0): NeteaseSearchResult = withContext(Dispatchers.IO) {
        val result = api(
            "/api/cloudsearch/pc",
            JSONObject().put("s", keyword).put("type", type.toString()).put("limit", "30").put("offset", offset.toString()).put("total", "true"),
        ).optJSONObject("result") ?: return@withContext NeteaseSearchResult()
        when (type) {
            10 -> NeteaseSearchResult(albums = result.optJSONArray("albums").objects().map(::albumSummary), total = result.optInt("albumCount"))
            100 -> NeteaseSearchResult(
                artists = result.optJSONArray("artists").objects().map { row ->
                    NeteaseArtist(row.optLong("id"), row.optString("name"), (row.optString("picUrl").https() ?: row.optString("img1v1Url").https())?.let { "$it?param=300y300" }, row.optInt("albumSize"))
                },
                total = result.optInt("artistCount"),
            )
            1000 -> NeteaseSearchResult(playlists = result.optJSONArray("playlists").objects().map(::playlistSummary), total = result.optInt("playlistCount"))
            else -> NeteaseSearchResult(
                songs = result.optJSONArray("songs").objects().mapNotNull { song(it, it.optJSONObject("privilege")) },
                total = result.optInt("songCount"),
            )
        }
    }

    suspend fun searchSuggestions(keyword: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            api("/api/search/suggest/keyword", JSONObject().put("s", keyword))
                .optJSONObject("result")
                ?.optJSONArray("allMatch")
                .objects()
                .map { it.optString("keyword") }
                .filter(String::isNotBlank)
                .distinct()
                .take(10)
        }.getOrNull().orEmpty()
    }

    suspend fun hotSearches(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            api("/api/search/hot", JSONObject().put("type", "1111")).optJSONObject("result")
                ?.optJSONArray("hots").objects().map { it.optString("first") }.filter(String::isNotBlank)
        }.getOrNull().orEmpty()
    }

    suspend fun playlistCategories(): List<Pair<String, List<String>>> = withContext(Dispatchers.IO) {
        val result = api("/api/playlist/catalogue", JSONObject())
        val groups = result.optJSONObject("categories")
        val sub = result.optJSONArray("sub").objects()
        (0 until 10).mapNotNull { index ->
            val name = groups?.optString(index.toString())?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            name to sub.filter { it.optInt("category") == index }.map { it.optString("name") }
        }
    }

    suspend fun categoryPlaylists(category: String, offset: Int = 0): List<NeteasePlaylistSummary> = withContext(Dispatchers.IO) {
        api(
            "/api/playlist/list",
            JSONObject().put("cat", category).put("order", "hot").put("limit", "36").put("offset", offset.toString()).put("total", "true"),
        ).optJSONArray("playlists").objects().map(::playlistSummary)
    }

    suspend fun charts(): List<NeteasePlaylistSummary> = withContext(Dispatchers.IO) {
        api("/api/toplist", JSONObject()).optJSONArray("list").objects().map { row ->
            NeteasePlaylistSummary(
                id = row.optLong("id"),
                name = row.optString("name"),
                coverUrl = row.optString("coverImgUrl").https(),
                trackCount = row.optInt("trackCount"),
                creator = "",
                liked = false,
                own = false,
                playCount = row.optLong("playCount"),
                kind = NeteaseCollectionKind.CHART,
                note = row.optString("updateFrequency").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            )
        }
    }

    suspend fun recommendedPlaylists(): List<NeteasePlaylistSummary> = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext emptyList()
        eapi("/api/v1/discovery/recommend/resource", JSONObject()).optJSONArray("recommend").objects().map { row ->
            NeteasePlaylistSummary(
                id = row.optLong("id"),
                name = row.optString("name"),
                coverUrl = row.optString("picUrl").https(),
                trackCount = row.optInt("trackCount"),
                creator = row.optJSONObject("creator")?.optString("nickname").orEmpty(),
                liked = false,
                own = false,
                playCount = row.optLong("playcount"),
                note = row.optString("copywriter").takeIf { it != "null" }.orEmpty(),
            )
        }
    }

    suspend fun dailySongs(): List<NeteaseSong> = withContext(Dispatchers.IO) {
        val data = eapi("/api/v3/discovery/recommend/songs", JSONObject()).optJSONObject("data") ?: error("请先登录网易云音乐")
        val privileges = HashMap<Long, JSONObject>()
        data.optJSONArray("privileges").objects().forEach { privileges[it.optLong("id")] = it }
        data.optJSONArray("dailySongs").objects().mapNotNull { row -> song(row, row.optJSONObject("privilege") ?: privileges[row.optLong("id")]) }
    }

    suspend fun albumSongs(id: Long): List<NeteaseSong> = withContext(Dispatchers.IO) {
        val result = api("/api/v1/album/$id", JSONObject())
        result.optJSONArray("songs").objects().mapNotNull { song(it, it.optJSONObject("privilege")) }
    }

    suspend fun albumDetail(id: Long): NeteaseAlbumDetail = withContext(Dispatchers.IO) {
        val result = api("/api/v1/album/$id", JSONObject())
        val album = result.optJSONObject("album") ?: JSONObject()
        val artists = album.optJSONArray("artists").objects().map { it.optString("name") }.filter { it.isNotBlank() }
        NeteaseAlbumDetail(
            id = id,
            name = album.optString("name"),
            artist = artists.joinToString(" / ").ifBlank { album.optJSONObject("artist")?.optString("name").orEmpty() },
            coverUrl = album.optString("picUrl").https(),
            publishTime = album.optLong("publishTime"),
            company = album.optString("company").takeIf { it != "null" }.orEmpty(),
            kind = album.optString("subType").takeIf { it != "null" }.orEmpty(),
            description = album.optString("description").takeIf { it != "null" }.orEmpty(),
            songs = result.optJSONArray("songs").objects().mapNotNull { song(it, it.optJSONObject("privilege")) },
        )
    }

    suspend fun artistTopSongs(id: Long): List<NeteaseSong> = withContext(Dispatchers.IO) {
        api("/api/artist/top/song", JSONObject().put("id", id.toString())).optJSONArray("songs").objects()
            .mapNotNull { song(it, it.optJSONObject("privilege")) }
    }

    private fun playlistSummary(row: JSONObject) = NeteasePlaylistSummary(
        id = row.optLong("id"),
        name = row.optString("name"),
        coverUrl = row.optString("coverImgUrl").https(),
        trackCount = row.optInt("trackCount"),
        creator = row.optJSONObject("creator")?.optString("nickname").orEmpty(),
        liked = false,
        own = false,
        playCount = row.optLong("playCount"),
    )

    private fun albumSummary(row: JSONObject) = NeteasePlaylistSummary(
        id = row.optLong("id"),
        name = row.optString("name"),
        coverUrl = row.optString("picUrl").https(),
        trackCount = row.optInt("size"),
        creator = NeteaseAlbumArtists.parse(row).joinToString(" / ") { it.second },
        artists = NeteaseAlbumArtists.parse(row),
        liked = false,
        own = false,
        kind = NeteaseCollectionKind.ALBUM,
        note = row.optLong("publishTime").takeIf { it > 0 }?.let {
            java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(java.util.Date(it))
        }.orEmpty(),
    )

    suspend fun comments(thread: String, offset: Int = 0, before: Long = 0): NeteaseComments = withContext(Dispatchers.IO) {
        val params = JSONObject().put("rid", thread).put("limit", "30").put("offset", offset.toString())
        if (before > 0) params.put("beforeTime", before.toString())
        val result = api("/api/v1/resource/comments/$thread", params)
        NeteaseComments(
            hot = result.optJSONArray("hotComments").objects().map(::comment),
            latest = result.optJSONArray("comments").objects().map(::comment),
            total = result.optInt("total"),
            more = result.optBoolean("more"),
        )
    }

    suspend fun postComment(thread: String, content: String) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val result = eapi("/api/resource/comments/add", JSONObject().put("threadId", thread).put("content", content))
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "评论发送失败" } }
    }

    suspend fun likeComment(thread: String, commentId: Long, liked: Boolean) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val result = eapi(
            "/api/v1/comment/like",
            JSONObject()
                .put("threadId", thread)
                .put("commentId", commentId.toString())
                .put("type", "0")
                .put("t", if (liked) "1" else "0"),
        )
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "操作失败" } }
    }

    suspend fun commentReplies(thread: String, parentId: Long, cursor: Long = -1): Pair<List<NeteaseComment>, Long?> = withContext(Dispatchers.IO) {
        val data = api(
            "/api/resource/comment/floor/get",
            JSONObject().put("parentCommentId", parentId.toString()).put("threadId", thread).put("time", cursor.toString()).put("limit", "20"),
        ).optJSONObject("data") ?: return@withContext emptyList<NeteaseComment>() to null
        val next = data.optLong("time").takeIf { data.optBoolean("hasMore") && it > 0 }
        data.optJSONArray("comments").objects().map(::comment) to next
    }

    suspend fun replyComment(thread: String, commentId: Long, content: String) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val result = eapi(
            "/api/resource/comments/reply",
            JSONObject().put("threadId", thread).put("commentId", commentId.toString()).put("content", content),
        )
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "回复发送失败" } }
    }

    suspend fun comments(songId: Long, offset: Int = 0, before: Long = 0) = comments(songThread(songId), offset, before)

    suspend fun postComment(songId: Long, content: String) = postComment(songThread(songId), content)

    suspend fun likeComment(songId: Long, commentId: Long, liked: Boolean) = likeComment(songThread(songId), commentId, liked)

    suspend fun commentReplies(songId: Long, parentId: Long, cursor: Long = -1) = commentReplies(songThread(songId), parentId, cursor)

    suspend fun replyComment(songId: Long, commentId: Long, content: String) = replyComment(songThread(songId), commentId, content)

    fun songThread(songId: Long) = "R_SO_4_" + songId

    fun albumThread(albumId: Long) = "R_AL_3_" + albumId

    suspend fun userProfile(userId: Long): NeteaseProfile = withContext(Dispatchers.IO) {
        val result = api("/api/v1/user/detail/$userId", JSONObject())
        val profile = result.optJSONObject("profile") ?: error(result.optString("message").ifBlank { "找不到这个用户" })
        // 主页背景：客户端接口有时不带 backgroundUrl，换网页接口再取一次；都没有时用背景图 id 拼出地址
        val background = profileBackground(profile)
            ?: runCatching { weapiBlocking("/api/v1/user/detail/$userId", JSONObject()).optJSONObject("profile")?.let(::profileBackground) }.getOrNull()
        NeteaseProfile(
            userId = profile.optLong("userId"),
            nickname = profile.optString("nickname"),
            avatarUrl = profile.optString("avatarUrl").https()?.let { "$it?param=300y300" },
            backgroundUrl = background?.let { if (it.substringBefore('?').endsWith(".gif", ignoreCase = true)) it.substringBefore('?') else it.substringBefore('?') + "?param=1080y600" },
            signature = profile.optString("signature").takeIf { it != "null" }.orEmpty(),
            followers = profile.optInt("followeds"),
            follows = profile.optInt("follows"),
            level = result.optInt("level"),
            listened = result.optInt("listenSongs"),
            identity = result.optJSONObject("identify")?.optString("imageDesc")?.takeIf { it != "null" }.orEmpty(),
            followed = profile.optBoolean("followed"),
            gender = profile.optInt("gender"),
            birthday = profile.optLong("birthday").takeIf { it > 0 } ?: 0L,
            days = result.optInt("createDays").takeIf { it > 0 }
                ?: profile.optLong("createTime").takeIf { it > 0 }?.let { ((System.currentTimeMillis() - it) / 86_400_000L).toInt() } ?: 0,
            artistId = profile.optLong("artistId"),
            links = result.optJSONArray("bindings").objects().mapNotNull { binding ->
                val url = binding.optString("url").takeIf { it.startsWith("http") } ?: return@mapNotNull null
                if (binding.optBoolean("expired")) return@mapNotNull null
                linkLabel(url, binding.optInt("type")) to url
            }.distinctBy { it.second },
            eventCount = profile.optInt("eventCount"),
        )
    }

    private fun profileBackground(profile: JSONObject): String? {
        listOf("backgroundUrl", "bgUrl", "backgroundImgUrl", "coverUrl").forEach { key ->
            profile.optString(key).https()?.takeIf { it.startsWith("http") }?.let { return it }
        }
        val id = profile.optString("backgroundImgIdStr").takeIf { it.isNotBlank() && it != "null" && it != "0" }
            ?: profile.optLong("backgroundImgId").takeIf { it > 0 }?.toString()
            ?: return null
        return pictureFromId(JSONObject().put("pic_str", id))
    }

    private fun linkLabel(url: String, type: Int): String {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        return when {
            host.contains("weibo") -> "微博"
            host.contains("douyin") -> "抖音"
            host.contains("bilibili") || host.contains("b23.tv") -> "哔哩哔哩"
            host.contains("xiaohongshu") -> "小红书"
            host.contains("douban") -> "豆瓣"
            host.contains("qq.com") -> "QQ"
            host.contains("instagram") -> "Instagram"
            host.contains("twitter") || host.contains("x.com") -> "X"
            host.contains("youtube") -> "YouTube"
            type == 2 -> "微博"
            else -> host.removePrefix("www.").ifBlank { "链接" }
        }
    }

    suspend fun userFollows(uid: Long, offset: Int = 0): Pair<List<NeteaseFriend>, Boolean> = withContext(Dispatchers.IO) {
        val result = api("/api/user/getfollows/$uid", JSONObject().put("offset", offset.toString()).put("limit", "30").put("order", "true"))
        result.optJSONArray("follow").objects().map(::friend) to result.optBoolean("more")
    }

    suspend fun userFollowers(uid: Long, offset: Int = 0): Pair<List<NeteaseFriend>, Boolean> = withContext(Dispatchers.IO) {
        val result = api(
            "/api/user/getfolloweds/$uid",
            JSONObject().put("userId", uid.toString()).put("time", "0").put("limit", "30").put("offset", offset.toString()).put("getcounts", "true"),
        )
        result.optJSONArray("followeds").objects().map(::friend) to result.optBoolean("more")
    }

    private fun followAttempts(attempts: List<() -> JSONObject>, fallback: String) {
        val report = ArrayList<String>()
        attempts.forEachIndexed { index, attempt ->
            val result = runCatching { attempt() }
            val body = result.getOrNull()
            if (body == null) {
                report += "#$index ${result.exceptionOrNull()?.message}"
            } else {
                val code = body.optInt("code", -1)
                if (code == 200 || code == 201) return
                report += code.toString()
            }
        }
        error("$fallback（${report.take(6).joinToString("/")}）")
    }

    suspend fun warmArtistAvatars(names: List<String>) = withContext(Dispatchers.IO) {
        names.map { it.trim() }.filter { it.isNotBlank() }.distinct().forEach { name ->
            if (ArtistAvatars.map[name] != null) return@forEach
            val url = runCatching { findArtist(name)?.pictureUrl }.getOrNull()
            if (!url.isNullOrBlank()) {
                ArtistAvatars.map[name] = url.substringBefore("?param=")
                return@forEach
            }
            val home = runCatching { findArtist(name)?.id?.let { artistHome(it).avatarUrl } }.getOrNull()
            if (!home.isNullOrBlank()) ArtistAvatars.map[name] = home.substringBefore("?param=")
        }
    }

    suspend fun followingArtistIds(): Set<Long> = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext emptySet()
        val ids = LinkedHashSet<Long>()
        var offset = 0
        var page = 0
        while (page < 12) {
            val body = runCatching {
                weapiBlocking("/api/artist/sublist", JSONObject().put("limit", "100").put("offset", offset.toString()).put("total", "true"))
            }.getOrNull() ?: break
            val data = body.optJSONObject("data") ?: body
            val array = data.optJSONArray("artists") ?: data.optJSONArray("data") ?: break
            var added = 0
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                val id = row.optLong("id").takeIf { it > 0 } ?: continue
                if (ids.add(id)) added++
            }
            offset += array.length()
            page++
            if (array.length() < 100 || added == 0) break
        }
        ids
    }

    suspend fun setFollowArtist(artistId: Long, follow: Boolean) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val action = if (follow) "sub" else "unsub"
        val body = JSONObject().put("artistId", artistId.toString()).put("artistIds", "[$artistId]")
        followAttempts(
            listOf(
                { weapiBlocking("/api/artist/$action", JSONObject(body.toString())) },
                { eapiBlocking("/api/artist/$action", JSONObject(body.toString())) },
                { eapiBlocking("/api/artist/$action", JSONObject().put("id", artistId.toString())) },
            ),
            if (follow) "关注失败" else "取消关注失败",
        )
    }

    suspend fun setFollowUser(uid: Long, follow: Boolean) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val action = if (follow) "follow" else "delfollow"
        val token = runCatching { antiCheat.token() }.getOrNull()?.takeIf { it.isNotBlank() }
        antiCheatToken = token
        val guard = if (token != null) mapOf("X-antiCheatToken" to token) else emptyMap()
        val batch = JSONObject().put("ids", "[$uid]")
        followAttempts(
            listOf(
                { weapiRaw("/api/user/$action/$uid", JSONObject().put("id", uid.toString()).put("csrf_token", csrf()), guard) },
                { weapiRaw("/api/user/$action/batch", JSONObject(batch.toString()).put("csrf_token", csrf()), guard) },
                { plainBlocking("/api/user/$action/batch", JSONObject(batch.toString())) },
                { linuxBlocking("/api/user/$action/$uid", JSONObject()) },
                { weapiRaw("/api/user/$action/$uid", JSONObject().put("csrf_token", csrf()), guard) },
                { plainBlocking("/api/user/$action/$uid", JSONObject(), guard) },
                { weapiBlocking("/api/user/$action/$uid", JSONObject()) },
                { eapiBlocking("/api/user/$action/$uid", JSONObject()) },
                { eapiBlocking("/api/user/$action", JSONObject().put("id", uid.toString())) },
            ),
            if (follow) "关注失败" else "取消关注失败",
        )
    }

    private fun friend(row: JSONObject) = NeteaseFriend(
        userId = row.optLong("userId"),
        nickname = row.optString("nickname"),
        avatarUrl = row.optString("avatarUrl").https()?.let { "$it?param=100y100" },
        signature = row.optString("signature").takeIf { it != "null" }.orEmpty(),
        followed = row.optBoolean("followed"),
        artist = row.optInt("userType") == 4 || row.optLong("artistId") > 0 || row.optInt("accountType") == 4,
    )

    suspend fun collection(target: NeteasePlaylistSummary): NeteaseCollection = withContext(Dispatchers.IO) {
        when (target.kind) {
            NeteaseCollectionKind.ALBUM -> {
                val result = api("/api/v1/album/${target.id}", JSONObject())
                val album = result.optJSONObject("album") ?: error(result.optString("message").ifBlank { "专辑不可用" })
                val artist = album.optJSONObject("artist")
                NeteaseCollection(
                    summary = albumSummary(album).copy(trackCount = album.optInt("size")),
                    description = album.optString("description").takeIf { it != "null" }.orEmpty().trim(),
                    songs = result.optJSONArray("songs").objects().mapNotNull { song(it, it.optJSONObject("privilege")) },
                    artistId = artist?.optLong("id") ?: 0L,
                    tags = listOfNotNull(album.optString("company").takeIf { it.isNotBlank() && it != "null" }, album.optString("subType").takeIf { it.isNotBlank() && it != "null" }),
                )
            }
            NeteaseCollectionKind.ARTIST -> NeteaseCollection(target, "", artistTopSongs(target.id), artistId = target.id)
            NeteaseCollectionKind.DAILY -> NeteaseCollection(target, "根据你的音乐口味生成，每天 6:00 更新", dailySongs())
            else -> {
                val detail = eapi("/api/v6/playlist/detail", JSONObject().put("id", target.id.toString()).put("n", "100000").put("s", "8"))
                val playlist = detail.optJSONObject("playlist") ?: error(detail.optString("message").ifBlank { "歌单不可用" })
                val creator = playlist.optJSONObject("creator")
                NeteaseCollection(
                    summary = playlistSummary(playlist).copy(kind = target.kind, liked = playlist.optInt("specialType") == 5),
                    description = playlist.optString("description").takeIf { it != "null" }.orEmpty().trim(),
                    songs = playlistSongs(target.id),
                    ownerId = creator?.optLong("userId") ?: 0L,
                    tags = playlist.optJSONArray("tags")?.let { tags -> (0 until tags.length()).map { tags.optString(it) } }.orEmpty(),
                    saved = playlist.optBoolean("subscribed"),
                )
            }
        }
    }

    fun collectionStream(target: NeteasePlaylistSummary): Flow<NeteaseCollection> = flow {
        when (target.kind) {
            NeteaseCollectionKind.PLAYLIST, NeteaseCollectionKind.CHART -> {
                val detail = eapi("/api/v6/playlist/detail", JSONObject().put("id", target.id.toString()).put("n", "0").put("s", "8"))
                val playlist = detail.optJSONObject("playlist") ?: error(detail.optString("message").ifBlank { "歌单不可用" })
                val creator = playlist.optJSONObject("creator")
                val summary = playlistSummary(playlist).copy(kind = target.kind, liked = playlist.optInt("specialType") == 5)
                val description = playlist.optString("description").takeIf { it != "null" }.orEmpty().trim()
                val tags = playlist.optJSONArray("tags")?.let { rows -> (0 until rows.length()).map { rows.optString(it) } }.orEmpty()
                val ownerId = creator?.optLong("userId") ?: 0L
                val saved = playlist.optBoolean("subscribed")
                val ids = playlist.optJSONArray("trackIds").objects().map { it.optLong("id") }.filter { it > 0 }
                val privileges = HashMap<Long, JSONObject>()
                detail.optJSONArray("privileges").objects().forEach { privileges[it.optLong("id")] = it }
                val songs = java.util.concurrent.ConcurrentHashMap<Long, NeteaseSong>()
                playlist.optJSONArray("tracks").objects().forEach { row -> song(row, privileges[row.optLong("id")])?.let { songs[it.id] = it } }
                val firstIds = ids.take(FIRST_BATCH)
                val missingFirst = firstIds.filter { !songs.containsKey(it) }
                if (missingFirst.isNotEmpty()) songDetails(missingFirst).forEach { songs[it.id] = it }
                fun snapshot() = ids.mapNotNull(songs::get)
                emit(NeteaseCollection(summary, description, snapshot(), ownerId = ownerId, tags = tags, complete = false, saved = saved))
                val restIds = ids.drop(FIRST_BATCH).filter { !songs.containsKey(it) }
                val chunks = restIds.chunked(REST_CHUNK)
                chunks.forEachIndexed { index, chunk ->
                    songDetails(chunk).forEach { songs[it.id] = it }
                    emit(NeteaseCollection(summary, description, snapshot(), ownerId = ownerId, tags = tags, complete = index == chunks.lastIndex, saved = saved))
                }
                if (chunks.isEmpty()) emit(NeteaseCollection(summary, description, snapshot(), ownerId = ownerId, tags = tags, saved = saved))
                runCatching { writeCache(target.id, snapshot()) }
            }
            else -> emit(collection(target))
        }
    }.flowOn(Dispatchers.IO)

    suspend fun userPlaylists(userId: Long): List<NeteasePlaylistSummary> = withContext(Dispatchers.IO) {
        api("/api/user/playlist", JSONObject().put("uid", userId.toString()).put("limit", "100").put("offset", "0").put("includeVideo", "true"))
            .optJSONArray("playlist").objects().map { row ->
                playlistSummary(row).copy(
                    liked = row.optInt("specialType") == 5,
                    own = row.optJSONObject("creator")?.optLong("userId") == userId,
                )
            }
    }
    private fun comment(row: JSONObject): NeteaseComment {
        val user = row.optJSONObject("user")
        val replied = row.optJSONArray("beReplied").objects().firstOrNull()
        return NeteaseComment(
            id = row.optLong("commentId"),
            user = user?.optString("nickname").orEmpty(),
            userId = user?.optLong("userId") ?: 0L,
            replyCount = row.optJSONObject("showFloorComment")?.optInt("replyCount") ?: 0,
            avatarUrl = user?.optString("avatarUrl")?.https()?.let { "$it?param=100y100" },
            content = row.optString("content"),
            time = row.optLong("time"),
            likedCount = row.optInt("likedCount"),
            liked = row.optBoolean("liked"),
            replyTo = replied?.let { "@${it.optJSONObject("user")?.optString("nickname").orEmpty()}：${it.optString("content")}" },
        )
    }

    suspend fun messageThreads(): List<NeteaseThread> = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        eapi("/api/msg/private/users", JSONObject().put("limit", "50").put("offset", "0")).optJSONArray("msgs").objects().map { row ->
            val user = row.optJSONObject("fromUser")
            NeteaseThread(
                userId = user?.optLong("userId") ?: 0L,
                nickname = user?.optString("nickname").orEmpty(),
                avatarUrl = user?.optString("avatarUrl")?.https()?.let { "$it?param=100y100" },
                lastMessage = messageText(row.optString("lastMsg")),
                time = row.optLong("lastMsgTime"),
                unread = row.optInt("newMsgCount").takeIf { row.optLong("lastMsgTime") > readUntil(user?.optLong("userId") ?: 0L) } ?: 0,
            )
        }
    }

    /**
     * 听歌上报，和官方客户端同一条路：以 Windows 桌面客户端身份把 PLV（开始播放，进「最近播放」）
     * 和 PLD（播放结束，计入听歌排行、累计听歌数）写成 NCBL 加密日志，分两次传到
     * clientlog3.music.163.com/api/clientlog/encrypt/upload（参考 NeteaseCloudMusicApi Enhanced 的 /scrobble/v1）。
     * 加密日志没传成功时，退回旧的 eapi feedback/weblog（startplay + play）。
     * 之后再提交一次播放状态（/relay/play/state/submit），官方客户端里能看到在哪台设备听到哪。
     */
    suspend fun scrobble(
        songId: Long,
        sourceId: Long,
        seconds: Int,
        finished: Boolean = true,
        source: String = "list",
        onWifi: Boolean = true,
        totalSeconds: Int = 0,
    ): JSONObject? = withContext(Dispatchers.IO) {
        val musicU = cookie
        if (musicU == null || songId <= 0) return@withContext null
        val desktop = runCatching { scrobbleDesktop(musicU, songId, sourceId, seconds, totalSeconds, source) }
            .onFailure { android.util.Log.w("NcmScrobble", "ncbl song=$songId failed", it) }
            .getOrNull()
        runCatching { submitPlayState(songId, seconds) }
        if (desktop != null) return@withContext desktop
        scrobbleWeblog(musicU, songId, sourceId, seconds, finished, source, onWifi)
    }

    private fun scrobbleDesktop(musicU: String, songId: Long, sourceId: Long, seconds: Int, totalSeconds: Int, source: String): JSONObject? {
        val total = totalSeconds.takeIf { it > 0 } ?: seconds
        val played = seconds.coerceIn(1, total.coerceAtLeast(1))
        val song = NcblLog.Song(songId, if (sourceId > 0) sourceId.toString() else songId.toString(), source, total)
        val ctx = NcblLog.Context(DESKTOP_VERSION, DESKTOP_VERSION_CODE, "netease", (_account.value?.vipType ?: 0).toString())
        val csrf = csrfToken ?: preferences.getString(KEY_CSRF, null).orEmpty()
        val nmtid = preferences.getString(KEY_NMTID, null).orEmpty()
        val wnmcid = preferences.getString(KEY_WNMCID, null) ?: run {
            val hex = (1..6).map { "0123456789abcdef".random() }.joinToString("")
            "$hex.${System.currentTimeMillis()}.01.0".also { preferences.edit().putString(KEY_WNMCID, it).apply() }
        }
        // meta 和 Cookie 用同一组字段（客户端就是这么发的）
        val fields = linkedMapOf(
            "JSESSIONID-WYYY" to "",
            "MUSIC_U" to musicU,
            "NMTID" to nmtid,
            "WEVNSM" to "1.0.0",
            "WNMCID" to wnmcid,
            "__csrf" to csrf,
            "_iuqxldmzr_" to "33",
            "_ntes_nnid" to ",",
            "_ntes_nuid" to "",
            "appver" to "$DESKTOP_VERSION.$DESKTOP_VERSION_CODE",
            "channel" to "netease",
            "clientSign" to "",
            "deviceId" to anonDeviceId,
            "mode" to "",
            "ntes_kaola_ad" to "1",
            "os" to "pc",
            "osver" to DESKTOP_OSVER,
        )
        val meta = JSONObject(fields as Map<*, *>).toString()
        val cookieText = (fields.entries.filter { it.key != "_iuqxldmzr_" && it.key != "ntes_kaola_ad" } +
            listOf(java.util.AbstractMap.SimpleEntry("__remember_me", "true"), java.util.AbstractMap.SimpleEntry("_iuqxldmzr_", "33"), java.util.AbstractMap.SimpleEntry("ntes_kaola_ad", "1")))
            .joinToString("; ") { "${it.key}=${it.value}" }
        val now = System.currentTimeMillis() / 1000
        val plv = uploadNcbl(meta, cookieText, NcblLog.records(Triple(now, "_plv", NcblLog.plv(song, ctx))))
        android.util.Log.i("NcmScrobble", "PLV song=$songId -> $plv")
        if (!plv.optBoolean("_ok")) return null
        val pld = uploadNcbl(meta, cookieText, NcblLog.records(Triple(now, "_pld", NcblLog.pld(song, ctx, played))))
        android.util.Log.i("NcmScrobble", "PLD song=$songId time=$played/$total -> $pld")
        if (!pld.optBoolean("_ok")) return null
        return JSONObject().put("code", 200).put("plv", plv).put("pld", pld)
    }

    private fun uploadNcbl(meta: String, cookieText: String, body: String): JSONObject {
        val payload = NcblLog.encrypt(meta, body)
        val fileName = "op_${(10000..99999).random()}_0_${(1L..4294967295L).random()}"
        val multipart = okhttp3.MultipartBody.Builder(java.util.UUID.randomUUID().toString().replace("-", ""))
            .setType(okhttp3.MultipartBody.FORM)
            .addPart(
                okhttp3.Headers.headersOf("Content-Disposition", "form-data; name=\"file\"; filename=\"$fileName\""),
                payload.toRequestBody("multipart/form-data".toMediaType()),
            )
            .build()
        val request = Request.Builder()
            .url("https://clientlog3.music.163.com/api/clientlog/encrypt/upload?multiupload=true")
            .post(multipart)
            .header("Referer", "https://music.163.com/di")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/$DESKTOP_VERSION")
            .header("Accept-Language", "zh-CN,zh;q=0.8")
            .header("Cookie", cookieText)
            .build()
        client.newCall(request).execute().use { response ->
            val result = runCatching { JSONObject(response.body?.string().orEmpty().ifBlank { "{}" }) }.getOrDefault(JSONObject())
            val files = result.optJSONObject("data")?.optJSONArray("successfiles")
            val ok = result.optInt("code") == 200 && files != null && (0 until files.length()).any { files.optString(it) == fileName }
            return result.put("_ok", ok)
        }
    }

    /** 提交当前歌曲的播放状态（官方客户端用来显示“在其他设备继续播放”）。 */
    private fun submitPlayState(songId: Long, progressSeconds: Int) {
        val session = preferences.getString(KEY_PLAY_SESSION, null) ?: (1..12).map { "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".random() }.joinToString("")
            .also { preferences.edit().putString(KEY_PLAY_SESSION, it).apply() }
        val req = JSONObject()
            .put("resource", JSONObject().put("id", songId.toString()).put("type", "song"))
            .put("progress", progressSeconds.coerceAtLeast(0))
            .put("sessionId", session)
            .put("playMode", "list_loop")
        val result = weapiBlocking("/api/relay/play/state/submit", JSONObject().put("playStateSubmitReq", req.toString()))
        android.util.Log.i("NcmScrobble", "play state song=$songId -> $result")
    }

    /** 旧路：eapi feedback/weblog（startplay + play），加密日志传不上去时用。 */
    private fun scrobbleWeblog(
        musicU: String,
        songId: Long,
        sourceId: Long,
        seconds: Int,
        finished: Boolean,
        source: String,
        onWifi: Boolean,
    ): JSONObject? {
        val src = if (sourceId > 0) sourceId.toString() else ""
        val start = JSONObject()
            .put("id", songId).put("type", "song")
            .put("mainsite", "1").put("mainsiteWeb", "1").put("content", "id=$src")
        val play = JSONObject()
            .put("download", 0)
            .put("end", if (finished) "playend" else "ui")
            .put("id", songId)
            .put("sourceId", src)
            .put("time", seconds.coerceAtLeast(1))
            .put("type", "song")
            .put("wifi", if (onWifi) 1 else 0)
            .put("source", source)
            .put("mainsite", "1").put("mainsiteWeb", "1")
            .put("content", "id=$src")
        val logs = JSONArray()
            .put(JSONObject().put("action", "startplay").put("json", start))
            .put(JSONObject().put("action", "play").put("json", play))
        val header = clientHeader(
            "osx", OSX_APPVER, OSX_OSVER,
            mapOf("__csrf" to (csrfToken ?: preferences.getString(KEY_CSRF, null).orEmpty()), "MUSIC_U" to musicU),
        )
        val params = JSONObject().put("logs", logs.toString()).put("header", JSONObject(header as Map<*, *>)).put("e_r", false)
        val request = Request.Builder()
            .url("https://clientlog.music.163.com/eapi/feedback/weblog")
            .post(FormBody.Builder().add("params", eapiCipher("/api/feedback/weblog", params)).build())
            .header("User-Agent", OSX_UA)
            .header("Cookie", cookieLine(header))
            .build()
        val result = runCatching {
            client.newCall(request).execute().use { response ->
                rememberNmtId(response)
                JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
            }
        }
        android.util.Log.i("NcmScrobble", "weblog song=$songId time=$seconds end=${play.optString("end")} -> " + (result.getOrNull()?.toString() ?: result.exceptionOrNull().toString()))
        return result.getOrNull()
    }

    private fun readUntil(userId: Long): Long = runCatching { preferences.getLong("read_$userId", 0L) }.getOrDefault(0L)

    fun markThreadRead(userId: Long, time: Long = System.currentTimeMillis()) {
        if (userId > 0) preferences.edit().putLong("read_$userId", maxOf(time, readUntil(userId))).apply()
    }

    private val statusCache = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, String?>>()

    suspend fun cachedUserStatus(uid: Long): String? {
        statusCache[uid]?.takeIf { System.currentTimeMillis() - it.first < 300_000 }?.let { return it.second }
        val value = userStatus(uid)
        statusCache[uid] = System.currentTimeMillis() to value
        return value
    }

    suspend fun messageHistory(userId: Long): List<NeteaseMessage> = withContext(Dispatchers.IO) {
        val me = _account.value?.userId ?: refreshAccount()?.userId ?: error("请先登录网易云音乐")
        markThreadRead(userId)
        eapi("/api/msg/private/history", JSONObject().put("userId", userId.toString()).put("limit", "50").put("time", "-1"))
            .optJSONArray("msgs").objects()
            .map { row ->
                val raw = row.optString("msg")
                val picture = runCatching { NeteaseLinks.picture(JSONObject(raw)) }.getOrNull()
                val card = if (picture != null) null else messageCard(raw)
                val text = if (picture != null) runCatching { JSONObject(raw).optString("msg").takeIf { it != "null" && !(it.startsWith("[") && it.endsWith("]") && it.length <= 6 && it.trim('[', ']') !in NeteaseEmojiNames) } .orEmpty() }.getOrDefault("")
                    else if (card != null) runCatching { JSONObject(raw).optString("msg").takeIf { it != "null" }.orEmpty() }.getOrDefault("") else messageText(raw)
                NeteaseMessage(fromMe = row.optJSONObject("fromUser")?.optLong("userId") == me, text = text, time = row.optLong("time"), card = card, raw = raw, picture = picture)
            }
            .sortedBy { it.time }
    }

    suspend fun sendMessage(userId: Long, text: String) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val result = eapi("/api/msg/private/send", JSONObject().put("type", "text").put("msg", text).put("userIds", "[$userId]"))
        require(result.optInt("code") == 200) { privateSendError(result) }
    }

    suspend fun shareSongToFriends(songId: Long, userIds: List<Long>, note: String) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        require(userIds.isNotEmpty()) { "请选择好友" }
        val result = eapi(
            "/api/msg/private/send",
            JSONObject().put("id", songId.toString()).put("msg", note).put("type", "song").put("userIds", userIds.joinToString(",", "[", "]")),
        )
        require(result.optInt("code") == 200) { result.optString("message").ifBlank { "分享失败" } }
    }

    /** 私信发官方卡片：type 为 song / playlist / album。 */
    suspend fun sendResource(userId: Long, type: String, id: Long, note: String = "") = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val result = eapi(
            "/api/msg/private/send",
            JSONObject().put("id", id.toString()).put("msg", note).put("type", type).put("userIds", "[$userId]"),
        )
        require(result.optInt("code") == 200) { privateSendError(result) }
    }

    private fun privateSendError(result: JSONObject): String = when (result.optInt("code")) {
        315 -> "根据对方设置，你没有该操作权限"
        405, 406 -> "发送太频繁，请稍后再试"
        408 -> "请不要重复发送"
        else -> result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: result.optString("msg").takeIf { it.isNotBlank() && it != "null" } ?: "发送失败"
    }

    /** 删除和某人的整段私信（官方网页版「删除会话」，只删自己这边）。 */
    suspend fun deleteConversation(userId: Long) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val params = JSONObject().put("userId", userId.toString())
        val result = runCatching { eapiBlocking("/api/msg/private/delete", JSONObject(params.toString())) }.getOrNull()?.takeIf { it.optInt("code") == 200 }
            ?: weapiBlocking("/api/msg/private/delete", JSONObject(params.toString()))
        require(result.optInt("code") == 200) { result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "删除失败" }
    }

    /**
     * 拉黑 / 移出黑名单。接口路径 /api/blacklist/add|delete 已确认存在，
     * 但参数名没有公开资料，这里按常见写法依次尝试，任一返回 200 即算成功。
     */
    suspend fun setBlocked(userId: Long, blocked: Boolean) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val path = if (blocked) "/api/blacklist/add" else "/api/blacklist/delete"
        val attempts = listOf(
            JSONObject().put("userId", userId.toString()),
            JSONObject().put("id", userId.toString()),
            JSONObject().put("ids", "[$userId]"),
            JSONObject().put("userIds", "[$userId]"),
            JSONObject().put("blackUserId", userId.toString()),
            JSONObject().put("targetUserId", userId.toString()),
        )
        var last: String? = null
        for (params in attempts) {
            val result = runCatching { eapiBlocking(path, params) }.getOrElse { last = it.message; null } ?: continue
            if (result.optInt("code") == 200) return@withContext
            last = result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: result.optString("msg").takeIf { it.isNotBlank() && it != "null" }
            if (result.optInt("code") == 301) break
        }
        error(last?.takeIf { !it.startsWith("网易云请求失败") } ?: if (blocked) "拉黑失败：网易云没有接受这次请求" else "移出黑名单失败")
    }

    /** 举报用户。同 [setBlocked]，参数按常见写法依次尝试。 */
    suspend fun reportUser(userId: Long, reason: String) = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val attempts = listOf(
            JSONObject().put("userId", userId.toString()).put("reason", reason),
            JSONObject().put("id", userId.toString()).put("reason", reason),
            JSONObject().put("userId", userId.toString()).put("reason", reason).put("type", "0"),
            JSONObject().put("targetUserId", userId.toString()).put("reason", reason),
            JSONObject().put("userId", userId.toString()).put("content", reason),
        )
        var last: String? = null
        for (params in attempts) {
            val result = runCatching { eapiBlocking("/api/report/reportuser", params) }.getOrElse { last = it.message; null } ?: continue
            if (result.optInt("code") == 200) return@withContext
            last = result.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: result.optString("msg").takeIf { it.isNotBlank() && it != "null" }
            if (result.optInt("code") == 301) break
        }
        error(last?.takeIf { !it.startsWith("网易云请求失败") } ?: "举报失败：网易云没有接受这次请求")
    }

    /** 以官方歌曲卡片发到动态；pics 为 uploadEventPicture 返回的图片信息。 */
    suspend fun shareSongToFeed(songId: Long, text: String, pics: List<JSONObject> = emptyList()) = publishEvent(text, songId, pics, 0)

    /**
     * 发动态：带歌曲时是官方歌曲卡片，不带就是纯文字 / 图片动态。
     * privacy 不是「所有人」时，发完再单独改可见范围（发布接口本身不收这个参数）。
     */
    suspend fun publishEvent(text: String, songId: Long?, pics: List<JSONObject>, privacy: Int): Long? = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        require(songId != null || pics.isNotEmpty() || text.isNotBlank()) { "写点什么再发布吧" }
        val params = JSONObject()
            .put("type", if (songId != null) "song" else "noresource")
            .put("msg", text.take(140))
            .put("uuid", "publish-${System.currentTimeMillis()}" + (1..5).map { "0123456789abcdefghijklmnopqrstuvwxyz".random() }.joinToString(""))
        if (songId != null) params.put("id", songId.toString())
        if (pics.isNotEmpty()) params.put("pics", JSONArray(pics).toString())
        // 网页版带图发动态走 weapi；不带图时沿用 eapi，失败再互相兜底
        val webFirst = pics.isNotEmpty() || songId == null
        val first = runCatching { if (webFirst) weapiBlocking("/api/share/friends/resource", params) else eapi("/api/share/friends/resource", params) }.getOrNull()
        val result = if (first?.optInt("code") == 200) first
            else runCatching { if (webFirst) eapi("/api/share/friends/resource", params) else weapiBlocking("/api/share/friends/resource", params) }.getOrNull() ?: first
        require(result?.optInt("code") == 200) { result?.optString("message")?.takeIf { it.isNotBlank() && it != "null" } ?: "发布失败（${result?.optInt("code")}）" }
        val id = result?.optJSONObject("event")?.optLong("id")?.takeIf { it > 0 } ?: result?.optLong("id")?.takeIf { it > 0 }
        if (privacy != 0) {
            val target = id ?: run { Thread.sleep(800); myLatestEventId() }
            require(target != null) { "已发布，但没能设置可见范围，请在动态菜单里再设一次" }
            runCatching { setEventPrivacy(target, privacy) }.onFailure { error("已发布，但可见范围设置失败：${it.message}") }
        }
        id
    }

    /** 上传一张动态配图（与网页版相同：申请 NOS 凭证 → 上传 → 登记为动态图片），返回 picInfo。 */
    suspend fun uploadEventPicture(bytes: ByteArray): JSONObject = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val alloc = weapiBlocking(
            "/api/nos/token/alloc",
            JSONObject()
                .put("bucket", "yyimgs")
                .put("ext", "jpg")
                .put("filename", "olbyine_${System.currentTimeMillis()}.jpg")
                .put("local", "false")
                .put("nos_product", "0")
                .put("return_body", "{\"code\":200,\"size\":\"\$(ObjectSize)\"}")
                .put("type", "other"),
        )
        val token = alloc.optJSONObject("result") ?: error(alloc.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "图片上传失败：拿不到上传凭证")
        val key = token.optString("objectKey")
        val docId = token.optString("docId")
        require(key.isNotBlank() && token.optString("token").isNotBlank()) { "图片上传失败：上传凭证无效" }
        val upload = Request.Builder()
            .url("https://nosup-hz1.127.net/yyimgs/$key?offset=0&complete=true&version=1.0")
            .header("x-nos-token", token.optString("token"))
            .post(bytes.toRequestBody("image/jpeg".toMediaType()))
            .build()
        client.newCall(upload).execute().use { response -> require(response.isSuccessful) { "图片上传失败（HTTP ${response.code}）" } }
        val registered = weapiBlocking("/api/upload/event/img/v1", JSONObject().put("imgid", docId).put("format", "jpg"))
        val info = registered.optJSONObject("picInfo")
            ?: error(registered.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: "图片登记失败（${registered.optInt("code")}）")
        listOf(
            "originId" to "originIdStr", "squareId" to "squareIdStr", "rectangleId" to "rectangleIdStr",
            "pcSquareId" to "pcSquareIdStr", "pcRectangleId" to "pcRectangleIdStr", "originJpgId" to "originJpgIdStr",
        ).forEach { (field, text) -> info.optString(text).takeIf { it.isNotBlank() && it != "null" }?.let { info.put(field, it) } }
        info
    }

    suspend fun follows(offset: Int = 0): List<NeteaseFriend> = withContext(Dispatchers.IO) {
        val me = _account.value?.userId ?: refreshAccount()?.userId ?: error("请先登录网易云音乐")
        eapi("/api/user/getfollows/$me", JSONObject().put("offset", offset.toString()).put("limit", "100").put("order", "true"))
            .optJSONArray("follow").objects().map { row ->
                NeteaseFriend(row.optLong("userId"), row.optString("nickname"), row.optString("avatarUrl").https()?.let { "$it?param=100y100" }, row.optString("signature").takeIf { it != "null" }.orEmpty())
            }
    }

    fun songLink(songId: Long) = "https://music.163.com/song?id=$songId"

    fun target(url: String): NeteaseTarget? = NeteaseLinks.resolve(url)

    private fun messageCard(raw: String): NeteaseCard? = runCatching { NeteaseLinks.card(JSONObject(raw)) }.getOrNull()

    private fun messageText(raw: String): String = runCatching {
        val body = JSONObject(raw)
        body.optString("msg").takeIf { it.isNotBlank() }
            ?: body.optJSONObject("song")?.let { "[分享歌曲] " + it.optString("name") }
            ?: body.optJSONObject("playlist")?.let { "[分享歌单] " + it.optString("name") }
            ?: body.optJSONObject("album")?.let { "[分享专辑] " + it.optString("name") }
            ?: body.optString("title").takeIf { it.isNotBlank() }
            ?: "[消息]"
    }.getOrDefault(raw)

    suspend fun findArtist(name: String): NeteaseArtist? = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext null
        val artists = search(clean, 100).artists
        artists.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: artists.firstOrNull()
    }

    suspend fun artistHome(id: Long): NeteaseArtistHome = withContext(Dispatchers.IO) {
        val head = runCatching { api("/api/artist/head/info/get", JSONObject().put("id", id.toString())).optJSONObject("data") }.getOrNull()
        val legacy = if (head?.optJSONObject("artist") == null) api("/api/v1/artist/$id", JSONObject()).optJSONObject("artist") else null
        val artist = head?.optJSONObject("artist") ?: legacy ?: error("找不到这位歌手")
        val intro = runCatching { api("/api/artist/introduction", JSONObject().put("id", id.toString())) }.getOrNull()
        NeteaseArtistHome(
            id = id,
            name = artist.optString("name"),
            avatarUrl = (artist.optString("avatar").https() ?: artist.optString("picUrl").https() ?: artist.optString("img1v1Url").https())?.let { "$it?param=400y400" },
            coverUrl = (artist.optString("cover").https() ?: artist.optString("picUrl").https())?.let { "$it?param=1600y1080" },
            alias = (artist.optJSONArray("alias") ?: artist.optJSONArray("transNames")).strings().joinToString(" / "),
            identity = head?.optJSONObject("identify")?.optString("imageDesc")?.takeIf { it != "null" }
                ?: artist.optJSONArray("identities").strings().joinToString("、"),
            briefDesc = (intro?.optString("briefDesc")?.takeIf { it.isNotBlank() && it != "null" } ?: artist.optString("briefDesc")).takeIf { it != "null" }.orEmpty().trim(),
            sections = intro?.optJSONArray("introduction").objects().mapNotNull { row ->
                val text = row.optString("txt").trim()
                if (text.isBlank() || text == "null") null else row.optString("ti").trim() to text
            },
            songCount = artist.optInt("musicSize"),
            albumCount = artist.optInt("albumSize"),
            mvCount = artist.optInt("mvSize"),
            accountUserId = head?.optJSONObject("user")?.optLong("userId") ?: artist.optLong("accountId"),
            followed = head?.optBoolean("followed") == true || artist.optBoolean("followed"),
        ).also { if (it.name.isBlank()) error("找不到这位歌手") }
    }

    suspend fun artistAlbums(id: Long, offset: Int = 0): List<NeteasePlaylistSummary> = withContext(Dispatchers.IO) {
        api("/api/artist/albums/$id", JSONObject().put("limit", "60").put("offset", offset.toString()).put("total", "true"))
            .optJSONArray("hotAlbums").objects().map(::albumSummary)
    }

    data class MusicMemory(val firstListen: String?, val playCount: String?, val debug: String? = null)

    suspend fun songMemory(songId: Long): MusicMemory? = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext null
        val response = runCatching {
            api("/api/content/activity/music/first/listen/info", JSONObject().put("songId", songId.toString()))
        }.getOrNull() ?: return@withContext MusicMemory(null, null, "请求失败")
        val code = response.optInt("code", -1)
        val data = response.opt("data")
        if (data == null || data == JSONObject.NULL) {
            return@withContext MusicMemory(null, null, "code=$code ${response.optString("message")}")
        }
        val leaves = LinkedHashMap<String, Any>()
        fun collect(node: Any?, depth: Int) {
            if (depth > 8) return
            when (node) {
                is JSONObject -> node.keys().forEach { key ->
                    val value = node.opt(key)
                    if (value is JSONObject || value is JSONArray) collect(value, depth + 1) else leaves[key] = value
                }
                is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), depth + 1)
                else -> Unit
            }
        }
        collect(data, 0)
        fun pick(needles: List<String>): Any? = needles.firstNotNullOfOrNull { needle ->
            leaves.entries.firstOrNull { (key, value) ->
                value != null && value != JSONObject.NULL && value.toString().isNotBlank() &&
                    key.contains(needle, ignoreCase = true)
            }?.value
        }
        fun asDate(value: Any?): String? {
            if (value == null) return null
            val raw = value.toString().trim()
            if (raw.isBlank() || raw == "0") return null
            val digits = raw.toLongOrNull()
            if (digits != null) {
                if (digits < 100000000L) return null
                val millis = if (digits > 100000000000L) digits else digits * 1000
                return java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(java.util.Date(millis))
            }
            return Regex("""\d{4}-\d{2}-\d{2}""").find(raw)?.value
        }
        fun asCount(value: Any?): String? {
            if (value == null) return null
            val raw = value.toString().trim()
            val number = raw.toLongOrNull() ?: Regex("""\d+""").find(raw)?.value?.toLongOrNull()
            if (number == null || number <= 0) return null
            return "$number 次"
        }
        val firstListen = asDate(pick(listOf("firstlisten", "firstplay", "first_time", "firstdate", "first_listen")))
            ?: asDate(pick(listOf("first", "listentime", "listen_time", "date")))
        val playCount = asCount(pick(listOf("playcount", "playcnt", "listencount", "playtimes", "playnum", "totalplay", "listenplay")))
            ?: asCount(pick(listOf("count", "cnt", "times", "num")))
        val debug = buildString {
            append("code=").append(code).append("; ")
            leaves.entries.take(12).forEach { (key, value) ->
                append(key).append('=').append(value.toString().take(24)).append(" | ")
            }
        }
        MusicMemory(firstListen, playCount, debug)
    }

    suspend fun songWiki(songId: Long): List<NeteaseWikiSection> = withContext(Dispatchers.IO) {
        val summary = runCatching {
            api("/api/song/play/about/block/page", JSONObject().put("songId", songId.toString())).optJSONObject("data")
        }.getOrNull()
        val full = runCatching {
            val ext = JSONObject().put("states", JSONObject().put("playingResource", JSONObject().put("current", songId.toString()).put("scene", "songWiki")))
            eapi("/api/link/page/parent/relation/construct/info", JSONObject().put("extJson", ext.toString()).put("positionCode", "songWikiMainPosition")).optJSONObject("data")
        }.getOrNull()
        val sections = ArrayList<NeteaseWikiSection>()
        listOfNotNull(summary, full).forEach { root -> collectBlocks(root, 0) { block -> wikiSection(block)?.let(sections::add) } }
        sections.filter { it.entries.isNotEmpty() }
            .groupBy { it.title.ifBlank { it.entries.firstOrNull()?.title.orEmpty() } }
            .map { (_, same) -> same.maxBy { it.entries.size } }
    }

    /** 从网易云音乐百科里取曲风，比如「流行」「华语流行」「摇滚」。百科里没有时返回空列表。 */
    suspend fun songGenres(songId: Long): List<String> {
        val sections = songWiki(songId)
        val split = Regex("\\s*[/、,，·|]\\s*|\\s+-\\s+")
        val found = LinkedHashSet<String>()
        fun add(raw: String) {
            raw.split(split).map { it.trim().trim('#') }
                .filter { it.isNotBlank() && it.length <= 16 && !it.contains("曲风") && it != "null" }
                .forEach(found::add)
        }
        sections.forEach { section ->
            val genreSection = section.title.contains("曲风") || section.title.contains("风格")
            section.entries.forEach { entry ->
                when {
                    entry.title.contains("曲风") || entry.title.contains("风格") -> add(entry.text)
                    genreSection -> add(entry.title)
                }
            }
        }
        return found.take(6)
    }

    /** 百科里标的语种，可能不止一个，没标时返回空列表。没连上时抛出，别当成没标记下来。 */
    suspend fun songLanguages(songId: Long): List<String> = withContext(Dispatchers.IO) {
        val reply = api("/api/song/play/about/block/page", JSONObject().put("songId", songId.toString()))
        check(reply.optInt("code") == 200) { "网易云请求失败（${reply.optInt("code")}）" }
        NeteaseWikiParser.languages(reply.opt("data"))
    }

    private fun collectBlocks(node: Any?, depth: Int, found: (JSONObject) -> Unit) {
        if (depth > 8) return
        when (node) {
            is JSONObject -> {
                if (node.has("creatives")) {
                    found(node)
                    return
                }
                node.keys().forEach { key -> collectBlocks(node.opt(key), depth + 1, found) }
            }
            is JSONArray -> for (i in 0 until node.length()) collectBlocks(node.opt(i), depth + 1, found)
        }
    }

    private fun wikiSection(block: JSONObject): NeteaseWikiSection? = NeteaseWikiParser.section(block)

    suspend fun songSheets(songId: Long): List<NeteaseSheet> = withContext(Dispatchers.IO) {
        val data = runCatching {
            api("/api/music/sheet/list/v1", JSONObject().put("id", songId.toString()).put("abTest", "b"))
        }.getOrNull()?.optJSONObject("data") ?: return@withContext emptyList()
        data.optJSONArray("musicSheetSimpleInfoVOS").objects().mapNotNull { item ->
            val id = item.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null
            val types = item.optJSONArray("type").objects().map { it.optString("name") }.filter { it.isNotBlank() }
            NeteaseSheet(
                id = id,
                songId = songId,
                name = item.optString("name").ifBlank { "乐谱" },
                instrument = types.firstOrNull().orEmpty(),
                pageCount = item.optInt("totalPageSize"),
                musicKey = item.optString("musicKey"),
                playVersion = item.optString("playVersion"),
                difficulty = item.optString("difficulty"),
                coverUrl = item.optString("coverImageUrl").https(),
                userName = "",
                sourceDesc = item.optString("sourceDesc").takeIf { it != "null" }.orEmpty(),
                types = types,
                source = item.optInt("source"),
            )
        }
    }

    suspend fun sheetInfo(sheetId: Long): NeteaseSheet? = withContext(Dispatchers.IO) {
        val data = runCatching {
            api(
                "/api/music/sheet/info",
                JSONObject().put("id", sheetId.toString()).put("musicSheetId", sheetId.toString()),
            )
        }.getOrNull()?.optJSONObject("data") ?: return@withContext null
        val id = data.optLong("id").takeIf { it > 0 } ?: sheetId
        val types = data.optJSONArray("type").objects().map { it.optString("name") }.filter { it.isNotBlank() }
        NeteaseSheet(
            id = id,
            songId = data.optLong("songId"),
            name = data.optString("name").ifBlank { "乐谱" },
            instrument = data.optString("typeDesc").takeIf { it != "null" }.orEmpty(),
            pageCount = data.optInt("totalPageSize"),
            musicKey = data.optString("musicKey"),
            playVersion = data.optString("playVersion"),
            difficulty = data.optString("difficulty"),
            coverUrl = data.optString("coverImageUrl").https(),
            userName = data.optString("userName").takeIf { it != "null" }.orEmpty(),
            sourceDesc = data.optString("sourceDesc").takeIf { it != "null" }.orEmpty(),
            canView = data.optBoolean("canView", true),
            types = types,
            source = data.optInt("source"),
        )
    }

    suspend fun sheetPages(sheetId: Long): List<String> = withContext(Dispatchers.IO) {
        val data = runCatching {
            api("/api/music/sheet/preview/info", JSONObject().put("id", sheetId.toString()))
        }.getOrNull()?.optJSONArray("data") ?: return@withContext emptyList()
        data.objects()
            .sortedBy { it.optInt("pageNumber") }
            .mapNotNull { it.optString("url").https() }
    }

    suspend fun sheetZip(sheetId: Long): ByteArray = withContext(Dispatchers.IO) {
        val url = sheetDownloadUrl(sheetId) ?: error("乐谱暂时无法下载")
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0")
            .build()
        client.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "下载乐谱失败（HTTP ${response.code}）" }
            response.body?.bytes() ?: error("下载乐谱失败")
        }
    }

    suspend fun sheetDownloadUrl(sheetId: Long): String? = withContext(Dispatchers.IO) {
        val data = runCatching {
            api("/api/music/sheet/download/info", JSONObject().put("id", sheetId.toString()))
        }.getOrNull()?.optJSONObject("data") ?: return@withContext null
        data.optString("url").https()
    }

    suspend fun songFacts(songId: Long): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext emptyList()
        val data = runCatching { eapi("/api/rep/ugc/song/get", JSONObject().put("songId", songId.toString())).optJSONObject("data") }.getOrNull()
            ?: return@withContext emptyList()
        fun names(key: String) = data.optJSONArray(key).objects().map { it.optString("artistName").ifBlank { it.optString("name") } }
            .filter { it.isNotBlank() && it != "null" }.joinToString(" / ")
        listOfNotNull(
            data.optJSONObject("albumRepVo")?.optString("albumName")?.takeIf { it.isNotBlank() && it != "null" }?.let { "专辑" to it },
            names("artistRepVos").takeIf(String::isNotBlank)?.let { "歌手" to it },
            names("lyricArtists").takeIf(String::isNotBlank)?.let { "作词" to it },
            names("composeArtists").takeIf(String::isNotBlank)?.let { "作曲" to it },
            names("arrangeArtists").takeIf(String::isNotBlank)?.let { "编曲" to it },
            data.optLong("publishTime").takeIf { it > 0 }?.let { "发行时间" to java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(java.util.Date(it)) },
            data.optString("language").takeIf { it.isNotBlank() && it != "null" }?.let { "语种" to it },
            data.optString("company").takeIf { it.isNotBlank() && it != "null" }?.let { "发行公司" to it },
            when (data.optInt("originalCover")) { 1 -> "版本" to "原唱"; 2 -> "版本" to "翻唱"; else -> null },
            data.optString("transName").takeIf { it.isNotBlank() && it != "null" }?.let { "译名" to it },
        )
    }

    suspend fun wikiDevote(): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        if (cookie == null) return@withContext null
        val data = runCatching { api("/api/rep/ugc/user/devote", JSONObject()).optJSONObject("data") }.getOrNull() ?: return@withContext null
        data.optInt("ugcCount") to data.optInt("cloudShell")
    }

    suspend fun wikiContributions(type: Int, offset: Int = 0): Pair<List<NeteaseWikiContribution>, Int> = withContext(Dispatchers.IO) {
        require(cookie != null) { "请先登录网易云音乐" }
        val data = api(
            "/api/rep/ugc/detail",
            JSONObject().put("auditStatus", "").put("limit", "20").put("offset", offset.toString()).put("order", "desc").put("sortBy", "createTime").put("type", type.toString()),
        ).optJSONObject("data") ?: return@withContext emptyList<NeteaseWikiContribution>() to 0
        val rows = data.optJSONArray("wikiDetailResultVoList") ?: data.optJSONArray("records") ?: data.optJSONArray("list")
        rows.objects().map { row ->
            val artists = (row.optJSONArray("artists") ?: row.optJSONArray("artistSimpleVos")).objects()
                .map { it.optString("artistName").ifBlank { it.optString("name") } }.filter { it.isNotBlank() && it != "null" }
            NeteaseWikiContribution(
                name = row.optString("name").ifBlank { row.optString("bizName") },
                artists = artists.joinToString(" / "),
                time = row.optLong("createTime"),
                status = row.optInt("status", row.optInt("auditStatus")),
                type = type,
            )
        } to data.optInt("total")
    }

    fun wikiEditorUrl(songId: Long) = "https://music.163.com/#/wiki/song?songId=$songId"

    internal fun webCookie(): String? = cookie

    private fun JSONArray?.strings(): List<String> = this?.let { array -> (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() && s != "null" } } }.orEmpty()

    /**
     * 歌曲的播放地址。网易云偶尔会拒一次请求，或者分到一个连不上的下载节点，只问一次的话这首歌就放不出来（#50），
     * 所以依次换接口、换音质再试；明确需要会员的才直接放弃。
     */
    fun playUrl(id: Long, level: String): String {
        val asked = "$id|$level"
        refusals[asked]?.let { (at, reason) -> if (android.os.SystemClock.elapsedRealtime() - at < REFUSAL_MS) throw IllegalStateException(reason) }
        var refusal: RuntimeException? = null
        var offline: java.io.IOException? = null
        var spare: String? = null
        for ((index, route) in playRoutes(level).withIndex()) {
            val row = try {
                playRow(id, route)
            } catch (error: java.io.IOException) {
                if (offline != null) throw error
                offline = error
                continue
            } catch (error: Exception) {
                refusal = refusal ?: IllegalStateException("网易云没有返回播放地址", error)
                continue
            }
            val url = row?.optString("url")?.takeIf { it.isNotBlank() && it != "null" }
            val trial = row?.optJSONObject("freeTrialInfo") != null
            if (row == null || url == null || trial) {
                refusal = refusal ?: IllegalStateException(
                    when {
                        trial -> "这首歌只能试听（需要会员）"
                        row == null -> "网易云没有返回播放地址"
                        row.optInt("fee") == 1 || row.optInt("fee") == 4 -> "这首歌需要网易云会员或单独购买"
                        cookie == null -> "需要登录网易云才能播放"
                        else -> "网易云暂时无法播放这首歌（版权限制）"
                    },
                )
                // 会员歌换一个接口再确认一次就够了，不用把所有音质都问一遍
                if (row != null && (trial || row.optInt("fee") == 1 || row.optInt("fee") == 4) && index >= 1) break
                continue
            }
            val usable = reachable(url)
            if (usable == null) { spare = spare ?: url; continue }
            serve(id, level, row)
            return usable
        }
        // 每个节点刚才都失败过：还是给最早那个，让播放器按自己的间隔再试
        spare?.let { return it }
        offline?.let { throw it }
        val reason = refusal?.message ?: "网易云没有返回播放地址"
        refusals[asked] = android.os.SystemClock.elapsedRealtime() to reason
        throw IllegalStateException(reason, refusal)
    }

    /** 刚问过、所有接口都说放不了的歌，和当时的原因 */
    private val refusals = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    private class PlayRoute(val level: String, val host: String?, val legacy: Boolean = false)

    private fun playRoutes(level: String): List<PlayRoute> {
        val lower = when (level) {
            "standard" -> emptyList()
            "higher", "exhigh" -> listOf("standard")
            else -> listOf("exhigh", "standard")
        }
        return listOf(PlayRoute(level, "https://interface3.music.163.com"), PlayRoute(level, "https://interface.music.163.com"), PlayRoute(level, null)) +
            lower.map { PlayRoute(it, "https://interface3.music.163.com") } + PlayRoute(lower.firstOrNull() ?: level, null, legacy = true)
    }

    private fun playRow(id: Long, route: PlayRoute): JSONObject? {
        val params = JSONObject().put("ids", "[$id]")
        if (route.legacy) params.put("br", legacyBitrate(route.level)) else params.put("level", route.level).put("encodeType", "flac")
        val path = if (route.legacy) "/api/song/enhance/player/url" else "/api/song/enhance/player/url/v1"
        return firstDataRow(if (route.host != null) eapiBlocking(path, params, route.host) else weapiBlocking(path, params))
    }

    private fun serve(id: Long, level: String, row: JSONObject) = com.olbyine.music.playback.NowPlayingFormat.served(
        id,
        com.olbyine.music.playback.StreamQuality(
            level = row.optString("level").takeIf { it.isNotBlank() && it != "null" } ?: level,
            bitrate = row.optInt("br"),
            type = row.optString("type").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            sizeBytes = row.optLong("size"),
        ),
    )

    /** 刚连不上的下载节点（协议 + 主机名）和时间 */
    private val badNodes = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** 播放器连不上这个地址时调用，接下来几分钟里先用别的节点 */
    fun streamFailed(url: String) {
        nodeOf(url)?.takeIf { "126.net" in it || "163.com" in it }?.let { badNodes[it] = android.os.SystemClock.elapsedRealtime() }
    }

    private fun nodeOf(url: String): String? = Regex("^https?://[^/:]+", RegexOption.IGNORE_CASE).find(url)?.value?.lowercase()

    /** 先用加密地址，那个节点刚失败过就用明文的，两个都不行返回 null */
    private fun reachable(url: String): String? = listOfNotNull(url.https(), url.replace(Regex("^https://", RegexOption.IGNORE_CASE), "http://"))
        .distinct().firstOrNull { candidate ->
            val node = nodeOf(candidate) ?: return@firstOrNull true
            badNodes[node]?.let { android.os.SystemClock.elapsedRealtime() - it < BAD_NODE_MS } != true
        }

    suspend fun downloadInfo(id: Long, level: String): NeteaseDownloadInfo = withContext(Dispatchers.IO) {
        val params = JSONObject()
            .put("ids", "[$id]")
            .put("level", level)
            .put("encodeType", "flac")
            .put("immerseType", "c51")
            .put("trialMode", "-1")
        var result = runCatching { api("/api/song/enhance/player/url/v1", JSONObject(params.toString())) }
            .getOrElse { error("获取下载地址失败：${it.message ?: "网络不可用"}") }
        var row = firstDataRow(result)
        if (row == null) {
            val legacy = runCatching {
                api(
                    "/api/song/enhance/player/url",
                    JSONObject().put("ids", "[$id]").put("br", legacyBitrate(level).toString()),
                )
            }.getOrNull()
            if (legacy != null) {
                result = legacy
                row = firstDataRow(legacy)
            }
        }
        val data = row ?: error(
            when (result.optInt("code", 200)) {
                200 -> "网易云没有返回下载地址"
                -460 -> "网易云拒绝了请求（风控），请稍后再试或重新登录"
                else -> result.optString("message").ifBlank { "网易云没有返回下载地址（code ${result.optInt("code")}）" }
            },
        )
        val url = data.optString("url").takeIf { it.isNotBlank() && it != "null" }
        if (url == null) {
            error(
                when {
                    data.optInt("fee") == 1 || data.optInt("fee") == 4 -> "这首歌需要网易云会员或单独购买"
                    cookie == null -> "需要登录网易云才能下载"
                    else -> "网易云暂时无法下载这首歌（版权限制）"
                },
            )
        }
        if (data.optJSONObject("freeTrialInfo") != null) error("这首歌只能试听（需要会员），无法完整下载")
        NeteaseDownloadInfo(
            url = url.https() ?: url,
            type = data.optString("type").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            sizeBytes = data.optLong("size"),
            bitrate = data.optInt("br"),
            level = data.optString("level").ifBlank { level },
            coverUrl = (runCatching { song(id) }.getOrNull()?.coverUrl ?: "").let { if (it.startsWith("http")) "$it?param=500y500" else it },
        )
    }

    private fun legacyBitrate(level: String): Int = when (level) {
        "standard" -> 128_000
        "higher" -> 192_000
        "exhigh" -> 320_000
        "lossless" -> 999_000
        "hires", "jymaster" -> 1_900_000
        else -> 320_000
    }

    private fun firstDataRow(result: JSONObject): JSONObject? {
        val data = result.opt("data")
        return when (data) {
            is JSONObject -> data
            is JSONArray -> (0 until data.length()).mapNotNull { data.optJSONObject(it) }.firstOrNull()
            is String -> runCatching {
                val text = data.trim()
                if (text.startsWith("[")) JSONArray(text).optJSONObject(0) else JSONObject(text)
            }.getOrNull()
            else -> result.optJSONArray("songs")?.optJSONObject(0)
        }
    }

    suspend fun lyrics(id: Long): StoredLyrics? = withContext(Dispatchers.IO) {
        val result = eapi(
            "/api/song/lyric/v1",
            JSONObject().put("id", id.toString()).put("cp", "false").put("lv", "0").put("kv", "0").put("tv", "0")
                .put("rv", "0").put("yv", "0").put("ytv", "0").put("yrv", "0"),
        )
        val lines = result.optJSONObject("lrc")?.optString("lyric").orEmpty()
        val words = result.optJSONObject("yrc")?.optString("lyric").orEmpty()
        if (lines.isBlank() && words.isBlank()) {
            return@withContext if (result.optBoolean("pureMusic") || result.optBoolean("nolyric")) {
                StoredLyrics(source = "netease", format = "plain", instrumental = true)
            } else null
        }
        StoredLyrics(
            lyrics = lines,
            wordLyrics = words,
            translationLyrics = result.optJSONObject("tlyric")?.optString("lyric").orEmpty(),
            romanLyrics = result.optJSONObject("romalrc")?.optString("lyric").orEmpty(),
            source = "netease",
            format = if (words.isNotBlank()) "yrc" else "lrc-line",
            confidence = 1.0,
        )
    }

    private fun song(row: JSONObject, privilege: JSONObject?): NeteaseSong? {
        val id = row.optLong("id").takeIf { it > 0 } ?: return null
        val album = row.optJSONObject("al") ?: row.optJSONObject("album")
        val artistRows = (row.optJSONArray("ar") ?: row.optJSONArray("artists")).objects()
        val artists = artistRows.map { it.optString("name") }.filter(String::isNotBlank)
        val unavailable = (privilege?.optInt("st", 0) ?: 0) < 0 || privilege?.optInt("pl", 1) == 0
        return NeteaseSong(
            id = id,
            title = row.optString("name"),
            artists = artists,
            album = album?.optString("name").orEmpty(),
            durationMs = row.optLong("dt").takeIf { it > 0 } ?: row.optLong("duration"),
            coverUrl = (album?.optString("picUrl")?.https() ?: album?.let(::pictureFromId))?.let { "$it?param=600y600" },
            unavailable = unavailable,
            albumId = album?.optLong("id")?.takeIf { it > 0 } ?: 0,
            artistIds = artistRows.map { it.optLong("id") }.filter { it > 0 },
            mvId = row.optLong("mv").takeIf { it > 0 } ?: row.optLong("mvid").takeIf { it > 0 } ?: 0,
            disc = NeteaseAlbumLayout.disc(row),
            mark = row.optLong("mark"),
        )
    }

    suspend fun listenTogetherRequest(operation: String, params: JSONObject = JSONObject(), expectedUid: Long? = account.value?.userId, beforeSend: () -> Unit = {}): JSONObject {
        require(signedIn && expectedUid != null && account.value?.userId == expectedUid) { "请先登录网易云音乐" }
        val sessionCookie = cookie
        val sessionCsrf = csrfToken ?: cookieJar["__csrf"].orEmpty()
        val sessionNmtId = cookieJar["NMTID"]
        val paths = mapOf(
            "preview" to "/api/listen/together/multi/landing/info/get",
            "create" to "/api/listen/together/multi/room/create",
            "join" to "/api/listen/together/multi/match/ack",
            "status" to "/api/listen/together/multi/match/status/get",
            "heartbeat" to "/api/listen/together/multi/match/heartbeat",
            "operate" to "/api/listen/together/multi/match/song/operate",
            "leave" to "/api/listen/together/multi/match/exit",
            "match" to "/api/listen/together/multi/match",
            "cancelMatch" to "/api/listen/together/multi/match/cancel",
            "chatHistory" to "/api/listen/together/multi/match/msg/history",
            "chatSend" to "/api/middle/im/chatroom/send",
            "invite" to "/api/msg/private/send",
            "imToken" to "/api/middle/im/token/get",
            "songInfo" to "/api/listen/together/multi/played/song/info",
            "queue" to "/api/listen/together/multi/match/wait/song/list",
            "played" to "/api/listen/together/multi/match/played/song/list",
        )
        val path = paths[operation] ?: error("不支持的一起听操作")
        if (operation in setOf("create", "join", "match", "operate")) {
            // 校验令牌拿不到时照样发请求，交给服务端判断，避免整条加入流程被这一步卡死
            val token = runCatching { withContext(Dispatchers.IO) {
                val tokenRequest = Request.Builder().url("https://ac.dun.163yun.com/v3/b?pn=YD00000558929251").get().build()
                client.newCall(tokenRequest).execute().use { response ->
                    require(response.isSuccessful) { "网易云请求校验暂不可用" }
                    val body = response.body?.string().orEmpty()
                    val values = runCatching { JSONArray(body.substringAfter("null(").substringBeforeLast(')')) }.getOrNull()
                    require(values?.optInt(0) == 200) { "未取得网易云请求校验令牌" }
                    values.optString(2).takeIf { it.isNotBlank() } ?: error("请求校验令牌为空")
                }
            } }.getOrNull()
            if (token != null) params.put("checkToken", token)
        }
        return withContext(Dispatchers.IO) {
            check(account.value?.userId == expectedUid && cookie == sessionCookie) { "网易云账号已变化，请重试" }
            beforeSend()
            val request = eapiRequest(path, params, sessionCookie = sessionCookie, sessionCsrf = sessionCsrf, sessionNmtId = sessionNmtId)
            beforeSend()
            check(account.value?.userId == expectedUid && cookie == sessionCookie) { "网易云账号已变化，请重试" }
            client.newBuilder().retryOnConnectionFailure(false).build().newCall(request).execute().use { response ->
                require(response.isSuccessful) { "一起听请求失败（HTTP ${response.code}）" }
                val result = JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
                check(account.value?.userId == expectedUid && cookie == sessionCookie) { "网易云账号已变化，请重试" }
                result
            }
        }
    }

    /**
     * 展开网易云分享短链接（163cn.tv 等）：逐跳跟随跳转，拿到带房间号的完整链接；
     * 跳转里没有时再读落地页，从页面里找房间号。
     */
    suspend fun expandShareLink(url: String): String = withContext(Dispatchers.IO) {
        val noRedirect = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36 NeteaseMusic/9.1.0"
        var current = url
        val seen = StringBuilder(url)
        repeat(6) {
            val request = Request.Builder().url(current).header("User-Agent", ua).get().build()
            val next = noRedirect.newCall(request).execute().use { response ->
                val location = response.header("Location")
                if (location == null) {
                    val body = response.body?.source()?.let { source -> source.request(256 * 1024); source.buffer.clone().readUtf8() }.orEmpty()
                    seen.append('\n').append(body)
                }
                location?.let { response.request.url.resolve(it)?.toString() ?: it }
            } ?: return@withContext seen.toString()
            seen.append('\n').append(next)
            if (next.startsWith("orpheus://", true) || runCatching { ListenTogetherProtocol.parseInvitation(next) }.isSuccess) return@withContext seen.toString()
            current = next
        }
        seen.toString()
    }

    private suspend fun eapi(path: String, params: JSONObject): JSONObject = withContext(Dispatchers.IO) { eapiBlocking(path, params) }

    private suspend fun api(path: String, params: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val viaApp = runCatching { eapiBlocking(path, JSONObject(params.toString())) }.getOrNull()
        if (viaApp != null && viaApp.optInt("code", 200) == 200 && viaApp.length() > 1) return@withContext viaApp
        val form = FormBody.Builder()
        params.keys().forEach { key -> form.add(key, params.optString(key)) }
        val request = Request.Builder()
            .url("https://music.163.com$path")
            .post(form.build())
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36")
            .header("Referer", "https://music.163.com/")
            .header("Cookie", "os=pc" + (cookie?.let { "; MUSIC_U=$it" } ?: ""))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull()
            json ?: viaApp ?: error("网易云请求失败（HTTP ${response.code}）")
        }
    }

    private val cookieJar = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun seedJar() {
        if (cookieJar.isNotEmpty()) return
        val musicU = cookie ?: return
        val stamp = System.currentTimeMillis().toString()
        val nnid = (1..32).map { "0123456789abcdef".random() }.joinToString("")
        cookieJar["MUSIC_U"] = musicU
        cookieJar["os"] = "pc"
        cookieJar["appver"] = "2.10.13"
        cookieJar["channel"] = "netease"
        cookieJar["osver"] = "Microsoft-Windows-10-Professional-build-19045-64bit"
        cookieJar["_ntes_nuid"] = nnid
        cookieJar["_ntes_nnid"] = "$nnid,$stamp"
        cookieJar["WNMCID"] = "%.6s.%s.01.0".format((1..6).map { "abcdefghijklmnopqrstuvwxyz".random() }.joinToString(""), stamp)
        cookieJar["WEVNSM"] = "1.0.0"
        cookieJar["NMTID"] = "00O" + (1..19).map { "0123456789abcdefghijklmnop".random() }.joinToString("")
    }

    private fun rememberCookies(response: okhttp3.Response) {
        seedJar()
        response.headers("Set-Cookie").forEach { header ->
            val pair = header.substringBefore(';')
            val name = pair.substringBefore('=', "").trim()
            val value = pair.substringAfter('=', "").trim()
            if (name.isNotEmpty() && value.isNotEmpty()) cookieJar[name] = value
        }
        cookieJar["__csrf"]?.takeIf { it.isNotBlank() }?.let { csrfToken = it }
    }

    private fun cookieHeader(): String {
        seedJar()
        return cookieJar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private var csrfToken: String? = null

    private fun csrf(): String {
        csrfToken?.let { return it }
        preferences.getString(KEY_CSRF, null)?.takeIf { it.isNotBlank() }?.let { stored ->
            csrfToken = stored
            return stored
        }
        val musicU = cookie ?: return ""
        val request = Request.Builder()
            .url("https://music.163.com/")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36")
            .header("Cookie", "os=pc; appver=2.10.13; MUSIC_U=$musicU")
            .build()
        val token = runCatching {
            client.newCall(request).execute().use { response ->
                response.headers("Set-Cookie").mapNotNull { header ->
                    Regex("__csrf=([^;]+)").find(header)?.groupValues?.getOrNull(1)
                }.firstOrNull { it.isNotBlank() }
            }
        }.getOrNull().orEmpty()
        if (token.isNotBlank()) {
            csrfToken = token
            cookieJar["__csrf"] = token
            return token
        }
        runCatching { weapiRaw("/api/login/token/refresh", JSONObject().put("csrf_token", "")) }
        val refreshed = cookieJar["__csrf"].orEmpty()
        if (refreshed.isNotBlank()) csrfToken = refreshed
        return refreshed
    }

    private fun weapiRaw(path: String, params: JSONObject, extraHeaders: Map<String, String> = emptyMap()): JSONObject {
        val text = params.toString()
        val secret = String(CharArray(16) { WEAPI_CHARS.random() })
        val form = FormBody.Builder()
            .add("params", weapiAes(weapiAes(text, WEAPI_PRESET_KEY), secret))
            .add("encSecKey", weapiRsa(secret.reversed()))
            .build()
        val request = Request.Builder()
            .url("https://music.163.com/weapi" + path.removePrefix("/api"))
            .post(form)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36")
            .header("Referer", "https://music.163.com/")
            .header("Cookie", cookieHeader())
            .apply { extraHeaders.forEach { (name, value) -> header(name, value) } }
            .build()
        client.newCall(request).execute().use { response ->
            rememberCookies(response)
            require(response.isSuccessful) { "网易云请求失败（HTTP ${response.code}）" }
            return JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
        }
    }

    private fun weapiBlocking(path: String, params: JSONObject): JSONObject {
        val token = csrf()
        return weapiRaw(path, JSONObject(params.toString()).put("csrf_token", token))
    }

    private fun weapiBlockingAt(url: String, params: JSONObject = JSONObject()): JSONObject {
        val text = JSONObject(params.toString()).put("csrf_token", csrf()).toString()
        val secret = String(CharArray(16) { WEAPI_CHARS.random() })
        val form = FormBody.Builder()
            .add("params", weapiAes(weapiAes(text, WEAPI_PRESET_KEY), secret))
            .add("encSecKey", weapiRsa(secret.reversed()))
            .build()
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36")
            .header("Referer", "https://music.163.com/")
            .header("Cookie", cookieHeader())
            .build()
        client.newCall(request).execute().use { response ->
            rememberCookies(response)
            require(response.isSuccessful) { "网易云请求失败（HTTP ${response.code}）" }
            return JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
        }
    }

    private fun linuxBlocking(path: String, params: JSONObject): JSONObject {
        val payload = JSONObject()
            .put("method", "POST")
            .put("url", "https://music.163.com$path")
            .put("params", params)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("rFgB&h#%2?^eDg:Q".toByteArray(Charsets.US_ASCII), "AES"))
        val eparams = cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
        val form = FormBody.Builder().add("eparams", eparams).build()
        val request = Request.Builder()
            .url("https://music.163.com/api/linux/forward")
            .post(form)
            .header("User-Agent", "linuxapi")
            .header("Cookie", "os=linux; appver=1.2.1.0428; osver=Deepin 20.9; channel=netease" + (cookie?.let { "; MUSIC_U=$it" } ?: ""))
            .build()
        client.newCall(request).execute().use { response ->
            rememberCookies(response)
            require(response.isSuccessful) { "网易云请求失败（HTTP ${response.code}）" }
            return JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
        }
    }

    private fun plainBlocking(path: String, params: JSONObject, extraHeaders: Map<String, String> = emptyMap()): JSONObject {
        val form = FormBody.Builder().apply { params.keys().forEach { add(it, params.optString(it)) } }.build()
        val request = Request.Builder()
            .url("https://music.163.com$path")
            .post(form)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36")
            .header("Referer", "https://music.163.com/")
            .header("Cookie", cookieHeader())
            .apply { extraHeaders.forEach { (name, value) -> header(name, value) } }
            .build()
        client.newCall(request).execute().use { response ->
            rememberCookies(response)
            require(response.isSuccessful) { "网易云请求失败（HTTP ${response.code}）" }
            return JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
        }
    }

    private fun weapiAes(text: String, key: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "AES"), IvParameterSpec(WEAPI_IV))
        return android.util.Base64.encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
    }

    private fun weapiRsa(text: String): String {
        val value = BigInteger(1, text.toByteArray(Charsets.US_ASCII))
        return value.modPow(BigInteger(WEAPI_PUBLIC_EXPONENT, 16), BigInteger(WEAPI_MODULUS, 16)).toString(16).padStart(256, '0')
    }

    private fun eapiBlocking(path: String, params: JSONObject, host: String = "https://interface3.music.163.com"): JSONObject {
        seedJar()
        client.newCall(eapiRequest(path, params, host)).execute().use { response ->
            rememberCookies(response)
            require(response.isSuccessful) { "网易云请求失败（HTTP ${response.code}）" }
            return JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
        }
    }

    private fun eapiRequest(path: String, params: JSONObject, host: String = "https://interface3.music.163.com", sessionCookie: String? = cookie, sessionCsrf: String = csrfToken ?: cookieJar["__csrf"].orEmpty(), sessionNmtId: String? = cookieJar["NMTID"]): Request {
        val now = System.currentTimeMillis()
        val header = JSONObject()
            .put("os", "android")
            .put("appver", APP_VERSION)
            .put("osver", "14")
            .put("deviceId", deviceId)
            .put("versioncode", "8200")
            .put("buildver", (now / 1000).toString())
            .put("resolution", "1080x2400")
            .put("requestId", "${now}_${(now % 1000).toString().padStart(4, '0')}")
            .put("channel", "xiaomi")
            .put("__csrf", sessionCsrf)
            .apply { sessionCookie?.let { put("MUSIC_U", it) } }
        params.put("header", header.toString())
        val encrypted = eapiCipher(path, params)
        val requestCookies = buildString {
            append("os=android; appver=$APP_VERSION; deviceId=$deviceId; channel=xiaomi")
            sessionCookie?.let { append("; MUSIC_U=").append(it) }
            sessionNmtId?.let { append("; NMTID=").append(it) }
        }
        return Request.Builder()
            .url("$host/e" + path.removePrefix("/"))
            .post(FormBody.Builder().add("params", encrypted).build())
            .header("User-Agent", "NeteaseMusic/$APP_VERSION.240716 (Linux; Android 14)")
            .header("Referer", "https://music.163.com/")
            .header("Cookie", requestCookies)
            .build()
    }

    private fun eapiCipher(path: String, params: JSONObject): String {
        val text = params.toString()
        val digest = md5Hex("nobody${path}use${text}md5forencrypt")
        val payload = "$path-36cd479b6b5-$text-36cd479b6b5-$digest"
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(EAPI_KEY, "AES"))
        return cipher.doFinal(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it) }
    }

    private fun pictureFromId(album: JSONObject): String? {
        val id = album.optString("pic_str").takeIf { it.isNotBlank() && it != "null" }
            ?: album.optLong("pic").takeIf { it > 0 }?.toString() ?: return null
        val key = "3go8&\$8*3*3h0k(2)2".toByteArray()
        val bytes = id.toByteArray().mapIndexed { index, b -> (b.toInt() xor key[index % key.size].toInt()).toByte() }.toByteArray()
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        val encoded = android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP).replace('/', '_').replace('+', '-')
        return "https://p1.music.126.net/$encoded/$id.jpg"
    }

    private fun md5Hex(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun JSONArray?.objects(): List<JSONObject> = this?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } }.orEmpty()

    private fun String.https(): String? = takeIf { it.isNotBlank() && it != "null" }?.replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")

    companion object {
        private const val BAD_NODE_MS = 5 * 60_000L
        private const val REFUSAL_MS = 15_000L
        private const val FIRST_BATCH = 60
        private const val REST_CHUNK = 200
        private const val KEY_MUSIC_U = "music_u"
    private const val KEY_CSRF = "music_csrf"
        private const val KEY_WNMCID = "desktop_wnmcid"
        private const val KEY_PLAY_SESSION = "play_state_session"
        private const val DESKTOP_VERSION = "3.1.35"
        private const val DESKTOP_VERSION_CODE = "205293"
        private const val DESKTOP_OSVER = "Microsoft-Windows-10-Professional-build-19045-64bit"
        private const val KEY_ACCOUNT = "account"
        private const val KEY_DEVICE = "device_id"
        private const val APP_VERSION = "8.20.20"
        private const val PC_APPVER = "3.1.17.204416"
        private const val PC_OSVER = "Microsoft-Windows-10-Professional-build-19045-64bit"
        private const val PC_EAPI_HOST = "https://interfacepc.music.163.com"
        private const val IPHONE_UA = "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)"
        private const val OSX_APPVER = "3.1.10.5100"
        private const val OSX_OSVER = "15.5"
        private const val OSX_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private const val ANON_XOR_KEY = "3go8&\$8*3*3h0k(2)2"
        private const val KEY_ANON_DEVICE = "anon_device_id"
        private const val KEY_MUSIC_A = "music_a"
        private const val KEY_NMTID = "nmtid"
        private val EAPI_KEY = "e82ckenh8dichen8".toByteArray(Charsets.US_ASCII)
        private const val WEAPI_PRESET_KEY = "0CoJUm6Qyw8W8jud"
        private val WEAPI_IV = "0102030405060708".toByteArray(Charsets.US_ASCII)
        private const val WEAPI_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private const val WEAPI_PUBLIC_EXPONENT = "010001"
        private const val WEAPI_MODULUS =
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7"

        val QUALITIES = listOf(
            "standard" to "标准（128k）",
            "higher" to "较高（192k）",
            "exhigh" to "极高（320k）",
            "lossless" to "无损（FLAC）",
            "hires" to "高解析度无损",
            "jyeffect" to "高清臻音",
            "sky" to "沉浸环绕声",
            "jymaster" to "超清母带",
        )

        fun qualityBadge(level: String): String = when (level) {
            "standard" -> "标准"
            "higher" -> "较高"
            "exhigh" -> "极高"
            "lossless" -> "无损"
            "hires" -> "Hi-Res"
            "jyeffect" -> "臻音"
            "sky" -> "沉浸声"
            "jymaster" -> "母带"
            else -> level.uppercase()
        }
    }
}

/** 官方小表情的名字，用来判断「[大笑]」这类消息是不是纯表情。 */
internal val NeteaseEmojiNames = setOf(
    "大笑", "可爱", "憨笑", "色", "亲亲", "惊恐", "流泪", "亲", "呆", "哀伤", "呲牙", "吐舌", "撇嘴", "怒", "奸笑", "汗", "痛苦", "惶恐", "生病", "口罩",
    "大哭", "晕", "发怒", "开心", "鬼脸", "皱眉", "流感", "爱心", "心碎", "钟情", "星星", "生气", "便便", "强", "弱", "拜", "牵手", "跳舞", "禁止", "这边",
    "爱意", "示爱", "嘴唇", "狗", "猫", "猪", "兔子", "小鸡", "公鸡", "幽灵", "圣诞", "外星", "钻石", "礼物", "男孩", "女孩", "蛋糕", "18", "圈", "叉",
)
