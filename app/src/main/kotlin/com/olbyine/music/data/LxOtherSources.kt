package com.olbyine.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** 某个平台上的一首歌；info 是交给自定义源脚本的歌曲信息，字段和洛雪传给脚本的一致 */
data class LxCandidate(
    val source: String,
    val name: String,
    val singer: String,
    val album: String,
    val seconds: Int,
    val info: JSONObject,
) {
    /** 这首歌在该平台上有没有这个音质；平台没说的当作有 */
    fun has(quality: String): Boolean = info.optJSONObject("_types")?.let { it.length() == 0 || it.has(quality) } ?: true
}

/** 歌单里的一页歌；count 是平台给的条数，用来判断后面还有没有 */
class LxSourcePage(
    val songs: List<LxCandidate>,
    val count: Int,
    val title: String = "",
    val coverUrl: String? = null,
    val description: String = "",
)

/**
 * 自动换源：脚本取不到原平台的地址时，到其他平台搜同一首歌，再让脚本取那边的地址。
 * 各平台的搜索接口和挑歌规则参考 lx-music-mobile（Apache-2.0）。
 */
class LxOtherSources {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    private val kugouClient = client.newBuilder().connectTimeout(3, TimeUnit.SECONDS).callTimeout(4, TimeUnit.SECONDS).build()

    private val cache: MutableMap<String, List<LxCandidate>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<LxCandidate>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<LxCandidate>>): Boolean = size > 40
        },
    )

    /** 在 sources 里找和 target 是同一个录音的歌，最像的排前面 */
    suspend fun find(target: LxCandidate, sources: Set<String>): List<LxCandidate> {
        val wanted = ORDER.filter { it in sources && it != target.source }
        if (target.name.isBlank() || wanted.isEmpty()) return emptyList()
        val key = listOf(target.source, target.name, target.singer, target.album, target.seconds, wanted).joinToString("\u0000")
        cache[key]?.let { return it }
        val query = "${target.name} ${target.singer}".trim()
        var failed = false
        val lists = coroutineScope {
            wanted.map { source ->
                async {
                    runCatching { runInterruptible(Dispatchers.IO) { search(source, query, LIMIT) } }
                        .getOrElse { error ->
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            failed = true
                            emptyList()
                        }
                }
            }.awaitAll()
        }
        val found = rank(target, lists.mapNotNull { pick(target, it) })
        if (!failed) cache[key] = found
        return found
    }

    /** 在一个平台搜歌。会阻塞，别在主线程调用 */
    internal fun search(source: String, query: String, limit: Int): List<LxCandidate> = when (source) {
        "kw" -> parseKuwo(
            get(
                "http://search.kuwo.cn/r.s?client=kt&all=${encode(query)}&pn=0&rn=$limit&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1" +
                    "&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1",
            ),
        )
        "kg" -> searchKugou(query, limit)
        "tx" -> parseQq(
            fetch(
                Request.Builder().url("https://u.y.qq.com/cgi-bin/musicu.fcg").post(
                    JSONObject()
                        .put("comm", JSONObject().put("ct", "19").put("cv", "1859").put("uin", "0"))
                        .put(
                            "req",
                            JSONObject().put("module", "music.search.SearchCgiService").put("method", "DoSearchForQQMusicDesktop").put(
                                "param",
                                JSONObject().put("grp", 1).put("num_per_page", limit).put("page_num", 1).put("query", query).put("search_type", 0),
                            ),
                        ).toString().toByteArray().toRequestBody(),
                ),
            ),
        )
        "wy" -> parseNetease(
            fetch(
                Request.Builder().url("https://music.163.com/api/cloudsearch/pc?s=${encode(query)}&type=1&limit=$limit&offset=0")
                    .header("Referer", "https://music.163.com/"),
            ),
        )
        "mg" -> parseMigu(migu(query, limit, "song", "tagSong", "bestShow"))
        else -> emptyList()
    }

    @Volatile private var kugouDownUntil = System.nanoTime()

    /** 酷狗的网页搜索在有些网络下连不上，这时改用手机接口，过几分钟再回来试 */
    private fun searchKugou(query: String, limit: Int): List<LxCandidate> {
        if (System.nanoTime() - kugouDownUntil >= 0L) {
            try {
                val request = Request.Builder().url(
                    "https://songsearch.kugou.com/song_search_v2?keyword=${encode(query)}&page=1&pagesize=$limit&userid=0&clientver=" +
                        "&platform=WebFilter&filter=2&iscorrection=1&privilege_filter=0&area_code=1",
                )
                parseKugou(fetch(request, kugouClient)).takeIf { it.isNotEmpty() }?.let { return it }
            } catch (error: Exception) {
                if (error is InterruptedException || Thread.currentThread().isInterrupted) throw error
                kugouDownUntil = System.nanoTime() + KUGOU_REST_NANOS
            }
        }
        return kugouDetails(
            parseKugouMobile(get("http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${encode(query)}&page=1&pagesize=$limit&showtype=1")),
        )
    }

    /** 手机接口不给 Hi-Res 的哈希，按哈希再查一次补上；查不到就用原来的 */
    private fun kugouDetails(songs: List<LxCandidate>): List<LxCandidate> = songs.chunked(KUGOU_DETAIL_LIMIT).flatMap { part ->
        val body = JSONObject()
            .put("area_code", "1").put("show_privilege", 1).put("show_album_info", "1").put("is_publish", "")
            .put("appid", 1005).put("clientver", 11451).put("mid", "1").put("dfid", "-")
            .put("clienttime", System.currentTimeMillis()).put("key", "OIlwieks28dk2k092lksi2UIkp")
            .put("fields", "album_info,author_name,audio_info,ori_audio_name,base,songname")
            .put("data", JSONArray().also { rows -> part.forEach { rows.put(JSONObject().put("hash", it.info.optString("hash"))) } })
        try {
            withKugouDetails(
                part,
                fetch(
                    Request.Builder().url("http://gateway.kugou.com/v2/album_audio/audio").post(body.toString().toByteArray().toRequestBody())
                        .header("KG-THash", "13a3164").header("KG-RC", "1").header("KG-Fake", "0").header("KG-RF", "00869891")
                        .header("User-Agent", "Android712-AndroidPhone-11451-376-0-FeeCacheUpdate-wifi")
                        .header("x-router", "kmr.service.kugou.com"),
                ),
            )
        } catch (error: Exception) {
            if (error is InterruptedException || Thread.currentThread().isInterrupted) throw error
            part
        }
    }

    /** 咪咕的搜索，kinds 是要搜的种类 */
    private fun migu(query: String, limit: Int, vararg kinds: String): String {
        val time = System.currentTimeMillis().toString()
        val switches = listOf("song", "album", "singer", "tagSong", "mvSong", "bestShow", "songlist", "lyricSong")
            .joinToString(",", "{", "}") { "\"$it\":${if (it in kinds) 1 else 0}" }
        return fetch(
            Request.Builder().url(
                "https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0&isCopyright=1&searchSwitch=${encode(switches)}" +
                    "&pageSize=$limit&text=${encode(query)}&pageNo=1&sort=0&sid=USS",
            )
                .header("uiVersion", "A_music_3.6.1")
                .header("deviceId", MIGU_DEVICE)
                .header("timestamp", time)
                .header("sign", md5("$query${MIGU_SALT}yyapp2d16148780a1dcc7408e06336b98cfd50$MIGU_DEVICE$time"))
                .header("channel", "0146921"),
        )
    }

    /** 在一个平台搜歌单，酷我的在 KuwoClient 里。会阻塞，别在主线程调用 */
    internal fun searchPlaylists(source: String, query: String, limit: Int): List<KuwoPlaylist> = when (source) {
        "kg" -> parseKugouPlaylists(
            get("http://msearchretry.kugou.com/api/v3/search/special?keyword=${encode(query)}&page=1&pagesize=$limit&showtype=10&filter=0&version=7910&sver=2"),
        )
        "tx" -> parseQqPlaylists(
            fetch(
                Request.Builder().url(
                    "http://c.y.qq.com/soso/fcgi-bin/client_music_search_songlist?page_no=0&num_per_page=$limit&format=json&query=${encode(query)}" +
                        "&remoteplace=txt.yqq.playlist&inCharset=utf8&outCharset=utf-8",
                ).header("Referer", "http://y.qq.com/portal/search.html"),
            ),
        )
        "wy" -> parseNeteasePlaylists(
            fetch(
                Request.Builder().url("https://music.163.com/api/cloudsearch/pc?s=${encode(query)}&type=1000&limit=$limit&offset=0")
                    .header("Referer", "https://music.163.com/"),
            ),
        )
        "mg" -> parseMiguPlaylists(migu(query, limit, "songlist"))
        else -> emptyList()
    }

    /** 读歌单里的一页，page 从 1 开始；QQ 音乐一次给全部。会阻塞，别在主线程调用 */
    internal fun playlistPage(source: String, id: Long, page: Int): LxSourcePage = when (source) {
        "kg" -> {
            val body = get("http://mobilecdn.kugou.com/api/v3/special/song?specialid=$id&page=$page&pagesize=${playlistPageSize(source)}&plat=2&version=8000")
            LxSourcePage(kugouDetails(parseKugouMobile(body)), JSONObject(body).optJSONObject("data")?.optJSONArray("info")?.length() ?: 0)
        }
        "tx" -> parseQqPlaylist(
            fetch(
                Request.Builder().url(
                    "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$id" +
                        "&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0",
                ).header("Origin", "https://y.qq.com").header("Referer", "https://y.qq.com/n/yqq/playsquare/$id.html"),
            ),
        )
        "mg" -> {
            val body = fetch(
                Request.Builder().url("https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?pageNo=$page&pageSize=${playlistPageSize(source)}&playlistId=$id")
                    .header("User-Agent", MIGU_UA).header("Referer", "https://m.music.migu.cn/"),
            )
            val rows = JSONObject(body).optJSONObject("data")?.optJSONArray("songList")
            LxSourcePage(miguSongs(rows.rows()), rows?.length() ?: 0)
        }
        else -> LxSourcePage(emptyList(), 0)
    }

    private fun get(url: String): String = fetch(Request.Builder().url(url))

    private fun fetch(request: Request.Builder, http: OkHttpClient = client): String =
        http.newCall(request.build().let { if (it.header("User-Agent") == null) request.header("User-Agent", UA).build() else it }).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.body?.string().orEmpty()
        }

    companion object {
        val ORDER = listOf("kw", "kg", "tx", "wy", "mg")
        val NAMES = mapOf("kw" to "酷我", "kg" to "酷狗", "tx" to "QQ 音乐", "wy" to "网易云", "mg" to "咪咕")
        /** 歌单一页读多少首，咪咕最多给 50 */
        fun playlistPageSize(source: String): Int = if (source == "mg") 50 else 100
        private const val LIMIT = 25
        private const val KUGOU_DETAIL_LIMIT = 100
        private const val KUGOU_REST_NANOS = 300_000_000_000L
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"
        private const val MIGU_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0.3 Mobile/15E148 Safari/604.1"
        private const val MIGU_IMAGES = "https://d.musicapp.migu.cn"
        private const val MIGU_DEVICE = "963B7AA0D21511ED807EE5846EC87D20"
        private const val MIGU_SALT = "6cdc72a439cef99a3418d2a78aa28c73"
        private const val MAX_GAP_SECONDS = 5
        private val singers = Regex("、|&|;|；|/|,|，|\\|")
        private val numericEntity = Regex("&#(\\d{1,7});")
        private val kuwoFormat = Regex("level:(\\w+),bitrate:(\\d+),format:(\\w+),size:([\\w.]+)")

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private fun md5(value: String): String =
            MessageDigest.getInstance("MD5").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

        fun interval(seconds: Int): String? =
            if (seconds <= 0) null else "%02d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)

        fun seconds(interval: String?): Int =
            interval.orEmpty().split(':').fold(0) { total, part -> total * 60 + (part.trim().toIntOrNull() ?: return 0) }

        /** 拼出洛雪传给脚本的歌曲信息 */
        fun musicInfo(
            source: String,
            songmid: Any,
            name: String,
            singer: String,
            album: String,
            albumId: Any,
            seconds: Int,
            image: String?,
            types: List<Pair<String, JSONObject>>,
        ): JSONObject = JSONObject()
            .put("name", name)
            .put("singer", singer)
            .put("source", source)
            .put("songmid", songmid)
            .put("interval", interval(seconds) ?: JSONObject.NULL)
            .put("albumName", album)
            .put("img", image.orEmpty())
            .put("typeUrl", JSONObject())
            .put("albumId", albumId)
            .put("types", JSONArray().also { rows -> types.forEach { (type, extra) -> rows.put(JSONObject(extra.toString()).put("type", type)) } })
            .put("_types", JSONObject().also { map -> types.forEach { (type, extra) -> map.put(type, extra) } })

        private fun candidate(info: JSONObject, seconds: Int) = LxCandidate(
            info.optString("source"), info.optString("name"), info.optString("singer"), info.optString("albumName"), seconds, info,
        )

        private fun size(bytes: Long): JSONObject = JSONObject().put("size", "%.2fM".format(java.util.Locale.ROOT, bytes / 1_048_576.0))

        private fun JSONArray?.rows(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

        private fun names(array: JSONArray?): String = array.rows().map { it.optString("name") }.filter(String::isNotBlank).joinToString("、")

        private fun clean(value: String): String = value
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
            .replace(numericEntity) { match -> match.groupValues[1].toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: match.value }
            .trim()

        internal fun parseKuwo(body: String): List<LxCandidate> = JSONObject(body).optJSONArray("abslist").rows().map { row ->
            val types = row.optString("N_MINFO").split(';').mapNotNull { part ->
                val match = kuwoFormat.find(part) ?: return@mapNotNull null
                val type = when (match.groupValues[2]) {
                    "4000" -> "flac24bit"
                    "2000" -> "flac"
                    "320" -> "320k"
                    "128" -> "128k"
                    else -> return@mapNotNull null
                }
                type to JSONObject().put("size", match.groupValues[4].uppercase())
            }.distinctBy { it.first }.reversed()
            val seconds = row.optString("DURATION").toIntOrNull() ?: 0
            candidate(
                musicInfo(
                    "kw", row.optString("MUSICRID").removePrefix("MUSIC_"), clean(row.optString("SONGNAME")),
                    clean(row.optString("ARTIST")).replace("&", "、"), clean(row.optString("ALBUM")), row.optString("ALBUMID"), seconds, null, types,
                ),
                seconds,
            )
        }

        internal fun parseKugou(body: String): List<LxCandidate> =
            JSONObject(body).optJSONObject("data")?.optJSONArray("lists").rows()
                .flatMap { row -> listOf(row) + row.optJSONArray("Grp").rows() }
                .filter { it.optString("FileHash").isNotBlank() }
                .distinctBy { it.optString("Audioid") + it.optString("FileHash") }
                .map { row ->
                    val types = listOf("128k" to "", "320k" to "HQ", "flac" to "SQ", "flac24bit" to "Res").mapNotNull { (type, prefix) ->
                        val bytes = row.optLong("${prefix}FileSize")
                        if (bytes <= 0L) null else type to size(bytes).put("hash", row.optString("${prefix}FileHash"))
                    }
                    val seconds = row.optInt("Duration")
                    val suffix = row.optString("Suffix").let { if (it.isBlank()) "" else " $it" }
                    candidate(
                        musicInfo(
                            "kg", row.opt("Audioid") ?: "", clean(row.optString("OriSongName") + suffix), clean(names(row.optJSONArray("Singers"))),
                            clean(row.optString("AlbumName")), row.optString("AlbumID"), seconds, kugouImage(row.optString("Image")), types,
                        ).put("hash", row.optString("FileHash")),
                        seconds,
                    )
                }

        private fun kugouImage(template: String?): String? =
            template?.takeIf { it.startsWith("http") }?.replace("{size}", "480")?.replaceFirst("http://", "https://")

        /** 酷狗手机接口的搜索结果和歌单内容，两边字段基本一样 */
        internal fun parseKugouMobile(body: String): List<LxCandidate> =
            JSONObject(body).optJSONObject("data")?.optJSONArray("info").rows()
                .flatMap { row -> listOf(row) + row.optJSONArray("group").rows() }
                .filter { it.optString("hash").isNotBlank() }
                .distinctBy { it.optString("hash").uppercase() }
                .map { row ->
                    val types = listOf("128k" to "", "320k" to "320", "flac" to "sq").mapNotNull { (type, prefix) ->
                        val bytes = row.optLong("${prefix}filesize")
                        if (bytes <= 0L) null else type to size(bytes).put("hash", row.optString("${prefix}hash").uppercase())
                    }
                    val file = clean(row.optString("filename"))
                    val seconds = row.optInt("duration")
                    candidate(
                        musicInfo(
                            "kg", row.opt("audio_id") ?: "", clean(row.optString("songname")).ifBlank { file.substringAfter(" - ") },
                            clean(row.optString("singername")).ifBlank { file.substringBefore(" - ", "") },
                            clean(row.optString("album_name").ifBlank { row.optString("remark") }), row.optString("album_id"), seconds,
                            kugouImage(row.optJSONObject("trans_param")?.optString("union_cover")), types,
                        ).put("hash", row.optString("hash").uppercase()),
                        seconds,
                    )
                }

        /** 用按哈希查到的资料补上各音质的哈希和封面 */
        internal fun withKugouDetails(songs: List<LxCandidate>, body: String): List<LxCandidate> {
            val groups = JSONObject(body).optJSONArray("data") ?: return songs
            val details = (0 until groups.length()).mapNotNull { groups.optJSONArray(it)?.optJSONObject(0) }
                .associateBy { it.optJSONObject("audio_info")?.optString("hash").orEmpty().uppercase() }
            return songs.map { song ->
                val row = details[song.info.optString("hash")] ?: return@map song
                val audio = row.optJSONObject("audio_info") ?: return@map song
                val types = listOf("128k" to "", "320k" to "_320", "flac" to "_flac", "flac24bit" to "_high").mapNotNull { (type, suffix) ->
                    val bytes = audio.optString("filesize$suffix").toLongOrNull() ?: 0L
                    if (bytes <= 0L) null else type to size(bytes).put("hash", audio.optString("hash$suffix").uppercase())
                }
                val info = song.info
                candidate(
                    musicInfo(
                        "kg", info.opt("songmid") ?: "", song.name, song.singer, song.album, info.optString("albumId"), song.seconds,
                        info.optString("img").ifBlank { kugouImage(row.optJSONObject("album_info")?.optString("sizable_cover")).orEmpty() }, types,
                    ).put("hash", info.optString("hash")),
                    song.seconds,
                )
            }
        }

        internal fun parseQq(body: String): List<LxCandidate> =
            qqSongs(JSONObject(body).optJSONObject("req")?.optJSONObject("data")?.optJSONObject("body")?.optJSONObject("song")?.optJSONArray("list").rows())

        internal fun parseQqPlaylist(body: String): LxSourcePage {
            val list = JSONObject(body).optJSONArray("cdlist")?.optJSONObject(0) ?: error("歌单不可用")
            return LxSourcePage(
                songs = qqSongs(list.optJSONArray("songlist").rows()),
                count = 0,
                title = clean(list.optString("dissname")),
                coverUrl = list.optString("logo").takeIf { it.startsWith("http") },
                description = clean(list.optString("desc").replace("<br>", " ")),
            )
        }

        private fun qqSongs(rows: List<JSONObject>): List<LxCandidate> =
            rows.filter { it.optJSONObject("file")?.optString("media_mid").orEmpty().isNotBlank() }
                .map { row ->
                    val file = row.getJSONObject("file")
                    val types = listOf("128k" to "size_128mp3", "320k" to "size_320mp3", "flac" to "size_flac", "flac24bit" to "size_hires")
                        .mapNotNull { (type, key) -> file.optLong(key).takeIf { it > 0L }?.let { type to size(it) } }
                    val album = row.optJSONObject("album") ?: JSONObject()
                    val mid = album.optString("mid")
                    val seconds = row.optInt("interval")
                    candidate(
                        musicInfo(
                            "tx", row.optString("mid"), clean(row.optString("title")), clean(names(row.optJSONArray("singer"))), clean(album.optString("name")),
                            mid, seconds, if (mid.isBlank()) null else "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg", types,
                        ).put("strMediaMid", file.optString("media_mid")).put("albumMid", mid).put("songId", row.optLong("id")),
                        seconds,
                    )
                }

        internal fun parseNetease(body: String): List<LxCandidate> =
            JSONObject(body).optJSONObject("result")?.optJSONArray("songs").rows().map { row ->
                val types = listOf("128k" to "l", "320k" to "h", "flac" to "sq", "flac24bit" to "hr")
                    .mapNotNull { (type, key) -> row.optJSONObject(key)?.optLong("size")?.takeIf { it > 0L }?.let { type to size(it) } }
                val album = row.optJSONObject("al") ?: JSONObject()
                val seconds = (row.optLong("dt") / 1000).toInt()
                candidate(
                    musicInfo(
                        "wy", row.optLong("id"), row.optString("name"), names(row.optJSONArray("ar")), album.optString("name"),
                        album.optLong("id"), seconds,
                        album.optString("picUrl").takeIf { it.startsWith("http") }?.replaceFirst("http://", "https://"), types,
                    ),
                    seconds,
                )
            }

        internal fun parseMigu(body: String): List<LxCandidate> {
            val groups = JSONObject(body).optJSONObject("songResultData")?.optJSONArray("resultList") ?: return emptyList()
            return miguSongs((0 until groups.length()).flatMap { groups.optJSONArray(it).rows() })
        }

        private fun miguSongs(rows: List<JSONObject>): List<LxCandidate> =
            rows.filter { it.optString("songId").isNotBlank() && it.optString("copyrightId").isNotBlank() }
                .distinctBy { it.optString("copyrightId") }
                .map { row ->
                    val types = row.optJSONArray("audioFormats").rows().mapNotNull { format ->
                        val type = when (format.optString("formatType")) {
                            "PQ" -> "128k"
                            "HQ" -> "320k"
                            "SQ" -> "flac"
                            "ZQ24", "ZQ" -> "flac24bit"
                            else -> return@mapNotNull null
                        }
                        type to size(format.optString("asize").ifBlank { format.optString("isize") }.toLongOrNull() ?: 0L)
                    }.distinctBy { it.first }
                    val seconds = row.optInt("duration")
                    candidate(
                        musicInfo(
                            "mg", row.optString("songId"), row.optString("name").ifBlank { row.optString("songName") }, names(row.optJSONArray("singerList")), row.optString("album"),
                            row.optString("albumId"), seconds, miguImage(row), types,
                        )
                            .put("copyrightId", row.optString("copyrightId"))
                            .put("lrcUrl", row.optString("lrcUrl"))
                            .put("mrcUrl", row.optString("mrcurl"))
                            .put("trcUrl", row.optString("trcUrl")),
                        seconds,
                    )
                }

        private fun miguImage(row: JSONObject): String? = listOf("img3", "img2", "img1").map(row::optString).firstOrNull(String::isNotBlank)
            ?.let { if (it.startsWith("/")) MIGU_IMAGES + it else it }?.takeIf { it.startsWith("http") }

        internal fun parseKugouPlaylists(body: String): List<KuwoPlaylist> =
            JSONObject(body).optJSONObject("data")?.optJSONArray("info").rows().mapNotNull { row ->
                playlist(
                    "kg", row.optString("specialid"), row.optString("specialname"), kugouImage(row.optString("imgurl")),
                    row.optInt("songcount"), row.optLong("playcount"), row.optString("nickname"), row.optString("intro"),
                )
            }

        internal fun parseQqPlaylists(body: String): List<KuwoPlaylist> =
            JSONObject(body).optJSONObject("data")?.optJSONArray("list").rows().mapNotNull { row ->
                playlist(
                    "tx", row.optString("dissid"), row.optString("dissname"), row.optString("imgurl"),
                    row.optInt("song_count"), row.optLong("listennum"), row.optJSONObject("creator")?.optString("name").orEmpty(), row.optString("introduction"),
                )
            }

        internal fun parseNeteasePlaylists(body: String): List<KuwoPlaylist> =
            JSONObject(body).optJSONObject("result")?.optJSONArray("playlists").rows().mapNotNull { row ->
                playlist(
                    "wy", row.optString("id"), row.optString("name"), row.optString("coverImgUrl").let { if (it.startsWith("http")) "$it?param=300y300" else it },
                    row.optInt("trackCount"), row.optLong("playCount"), row.optJSONObject("creator")?.optString("nickname").orEmpty(),
                    if (row.isNull("description")) "" else row.optString("description"),
                )
            }

        internal fun parseMiguPlaylists(body: String): List<KuwoPlaylist> =
            JSONObject(body).optJSONObject("songListResultData")?.optJSONArray("result").rows().mapNotNull { row ->
                playlist(
                    "mg", row.optString("id"), row.optString("name"), row.optString("musicListPicUrl"),
                    row.optString("musicNum").toIntOrNull() ?: 0, row.optString("playNum").toLongOrNull() ?: 0L, row.optString("userName"), row.optString("intro"),
                )
            }

        private fun playlist(
            source: String, id: String, name: String, cover: String?, songs: Int, plays: Long, creator: String, description: String,
        ): KuwoPlaylist? = id.toLongOrNull()?.takeIf { it > 0L }?.let {
            KuwoPlaylist(
                id = it,
                name = clean(name).ifBlank { "未命名歌单" },
                coverUrl = cover?.takeIf { url -> url.startsWith("http") }?.replaceFirst("http://", "https://"),
                songCount = songs,
                playCount = plays,
                creator = clean(creator),
                tags = "",
                description = clean(clean(description)).replace(Regex("<br>|\\s+"), " ").take(120),
                source = source,
            )
        }

        private fun fold(value: String) = OnlineMetadataRepository.normalize(value)

        private fun artists(value: String): Set<String> = value.split(singers).map(::fold).filter(String::isNotBlank).toSet()

        private fun sameSingers(first: String, second: String) = artists(first) == artists(second)

        private fun sharesSinger(first: String, second: String): Boolean {
            val a = artists(first)
            val b = artists(second)
            if (a.isEmpty() || a.any { it in b }) return true
            val joined = b.joinToString("")
            return joined.isNotEmpty() && a.any { it in joined || joined in it }
        }

        private fun closeLength(a: Int, b: Int) = a <= 0 || b <= 0 || abs(a - b) <= MAX_GAP_SECONDS

        /** 一个平台的搜索结果里挑一首；宁可不换也不要换成别的版本 */
        internal fun pick(target: LxCandidate, list: List<LxCandidate>): LxCandidate? {
            val near = list.filter { closeLength(target.seconds, it.seconds) && SongVersion.sameVersion(target.name, it.name) }
            val title = fold(target.name)
            val bare = SongVersion.bare(target.name)
            return near.firstOrNull { fold(it.name) == title && sharesSinger(target.singer, it.singer) }
                ?: near.firstOrNull { SongVersion.bare(it.name) == bare && sharesSinger(target.singer, it.singer) }
        }

        internal fun rank(target: LxCandidate, found: List<LxCandidate>): List<LxCandidate> = found.sortedByDescending { item ->
            (if (fold(item.name) == fold(target.name)) 8 else 0) +
                (if (sameSingers(item.singer, target.singer)) 4 else 0) +
                (if (item.seconds > 0 && abs(item.seconds - target.seconds) <= 1) 2 else 0) +
                (if (fold(item.album).isNotBlank() && fold(item.album) == fold(target.album)) 1 else 0)
        }
    }
}
