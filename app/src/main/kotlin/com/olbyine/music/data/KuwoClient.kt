package com.olbyine.music.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater

data class KuwoSong(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val coverUrl: String?,
    val albumId: Long = 0L,
    val original: LxEntry? = null,
    val matchFailure: String = "",
    val source: String = "kw",
    /** 酷狗、QQ 音乐、咪咕的歌交给脚本时要用的其他编号，见 [LxSongRef] */
    val extra: String = "",
) {
    val isMatched: Boolean get() = id > 0L
    val mediaId: String get() = if (source == "wy") "ncm:$id" else trackId(id)
    val storageId: Long get() = if (source == "wy") -id else id
    /** 下载记录用的编号：网易云的歌用正数、和网易云页面里下载的是同一条，酷我的用负数，两边不会撞号 */
    val downloadId: Long get() = -storageId

    fun toTrack(): Track = Track(
        id = mediaId,
        uri = if (source == "wy") "ncm://song/$id?lx=1" else LxSongRef.uri(id, extra),
        title = title.ifBlank { "未知歌曲" },
        artist = artist.ifBlank { "未知艺术家" },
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
        fun trackId(songId: Long) = "kw:$songId"
    }
}

data class KuwoBoard(
    val id: String,
    val name: String,
    val coverUrl: String? = null,
    val info: String = "",
)

data class KuwoPlaylist(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val songCount: Int,
    val playCount: Long,
    val creator: String,
    val tags: String,
    val description: String = "",
    val source: String = "kw",
) {
    /** 各平台的歌单编号会重复，合在一起显示时要带上平台 */
    val key: String get() = "$source:$id"
}

data class KuwoCollection(
    val title: String,
    val coverUrl: String?,
    val songs: List<KuwoSong>,
    val description: String = "",
)

class KuwoClient(private val context: Context) {
    private val known = java.util.concurrent.ConcurrentHashMap<Long, KuwoSong>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val importClient = client.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 10 })
        .build()

    suspend fun search(query: String, page: Int = 0, limit: Int = 40): List<KuwoSong> = withContext(Dispatchers.IO) {
        val url = "http://search.kuwo.cn/r.s?client=kt&all=${encode(query)}&pn=$page&rn=$limit" +
            "&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music" +
            "&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1"
        val body = get(url)
        parseSearch(body)
    }

    private fun parseSearch(body: String): List<KuwoSong> {
        val rows = JSONObject(body).optJSONArray("abslist") ?: return emptyList()
        return rows.songs()
    }

    private suspend fun searchForImport(query: String, limit: Int): List<KuwoSong> {
        val encoded = encode(query)
        val url = "http://search.kuwo.cn/r.s?client=kt&all=$encoded&pn=0&rn=$limit" +
            "&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music" +
            "&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1"
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val call = importClient.newCall(Request.Builder().url(url).header("User-Agent", UA).header("Referer", "http://www.kuwo.cn/").build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, error: java.io.IOException) {
                    continuation.resumeWith(Result.failure(error))
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val result = runCatching {
                        response.use {
                            check(it.isSuccessful) { "HTTP ${it.code}" }
                            parseSearch(it.body?.string().orEmpty())
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
    }

    private val rowCovers = java.util.concurrent.ConcurrentHashMap<Long, String>()

    /** 榜单和部分歌单的接口不带单曲封面，按歌曲 id 补查；查到的记住 */
    suspend fun rowCover(id: Long): String? = if (LxSongRef.isForeign(id)) known[id]?.coverUrl else rowCovers[id] ?: withContext(Dispatchers.IO) {
        runCatching { get("http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=$id").trim() }
            .getOrNull()?.takeIf { it.startsWith("http") }?.also { rowCovers[id] = it }
    }

    suspend fun coverFor(id: Long, title: String, artist: String): String? = withContext(Dispatchers.IO) {
        known[id]?.coverUrl?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        runCatching {
            val results = search(listOf(title, artist).filter(String::isNotBlank).joinToString(" "), 0, 10)
            if (LxSongRef.isForeign(id)) {
                // 酷我没有别的平台的编号，只认同名的歌
                val wanted = OnlineMetadataRepository.normalize(title)
                return@runCatching results.firstOrNull { OnlineMetadataRepository.normalize(it.title) == wanted }?.coverUrl
            }
            results.firstOrNull { it.id == id }?.coverUrl ?: results.firstOrNull()?.coverUrl
        }.getOrNull()
    }

    suspend fun hotSearch(): List<String> = withContext(Dispatchers.IO) {
        // 这个接口的 Content-Type 标的是 gbk，但字节实际是 UTF-8，必须按字节自己解，否则全是乱码
        val body = runCatching {
            getBytesAs(
                "http://hotword.kuwo.cn/hotword.s?prod=kwplayer_ar_9.2.2.1&corp=kuwo&pcmp4=1&kwname=popup_mobile" +
                    "&ver=kwplayer_ar_9.2.2.1&vipver=1&mode=manifests&uid=794762570&mobi=1&issubtitle=1" +
                    "&show_copyright_off=1&newver=1",
                Charsets.UTF_8,
            )
        }.getOrDefault("")
        if (!body.startsWith("TEXT=")) return@withContext emptyList()
        body.removePrefix("TEXT=").lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "TEXT" }
            .take(24)
            .toList()
    }

    suspend fun searchPlaylists(query: String, page: Int = 0, limit: Int = 30): List<KuwoPlaylist> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val url = "http://search.kuwo.cn/r.s?client=kt&all=${encode(query)}&pn=$page&rn=$limit" +
                "&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=playlist" +
                "&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1"
            val rows = runCatching { JSONObject(get(url)).optJSONArray("abslist") }.getOrNull()
                ?: return@withContext emptyList()
            (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("playlistid").ifBlank { row.optString("DC_TARGETID") }.toLongOrNull()
                    ?: return@mapNotNull null
                KuwoPlaylist(
                    id = id,
                    name = row.optString("name").ifBlank { "未命名歌单" },
                    coverUrl = row.optString("pic").takeIf { it.startsWith("http") }
                        ?: row.optString("hts_pic").takeIf { it.startsWith("http") },
                    songCount = row.optString("songnum").toIntOrNull() ?: 0,
                    playCount = row.optString("playcnt").toLongOrNull() ?: 0L,
                    creator = row.optString("nickname"),
                    tags = row.optString("tags"),
                    description = row.optString("intro").replace("\\n", " ").take(120),
                )
            }
        }

    /** 把导入歌单里的一条曲目映射成可播放的酷我曲目：能直连就直连，否则按歌名+歌手搜索兜底。 */
    suspend fun resolveEntry(entry: LxEntry): KuwoSong? =
        matchEntries(listOf(entry)).singleOrNull()?.takeIf { it.isMatched }

    suspend fun matchEntries(
        entries: List<LxEntry>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): List<KuwoSong> = withContext(Dispatchers.IO) {
        val cached = LxPlaylistStore(context).all().flatMap { it.songs }.mapNotNull { song ->
            song.original?.takeIf { song.isMatched }?.let { it to song }
        }.toMap()
        LxPlaylistMatcher(::searchForImport, cachedMatches = cached).match(entries, onProgress).also { songs ->
            songs.filter { it.isMatched && it.source == "kw" }.forEach { known[it.id] = it }
        }
    }

    suspend fun boards(): List<KuwoBoard> = BOARDS

    /** 洛雪原版的排行榜列表：qukudata 的榜单树，带封面与更新时间。 */
    suspend fun leaderboards(): List<KuwoBoard> = withContext(Dispatchers.IO) {
        val body = runCatching {
            get("http://qukudata.kuwo.cn/q.k?op=query&cont=tree&node=2&pn=0&rn=1000&fmt=json&level=2")
        }.getOrNull() ?: return@withContext BOARDS
        val rows = runCatching { JSONObject(body).optJSONArray("child") }.getOrNull()
            ?: return@withContext BOARDS
        val list = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            // source 为 1 才是榜单；部分节点（如「由你音乐榜」）的 sourceid 是外链，要跳过
            if (row.optString("source") != "1") return@mapNotNull null
            val id = row.optString("sourceid").takeIf { it.toLongOrNull() != null } ?: return@mapNotNull null
            KuwoBoard(
                id = id,
                name = row.optString("name").ifBlank { row.optString("disname") },
                coverUrl = row.optString("pic").takeIf { it.startsWith("http") },
                info = row.optString("info"),
            )
        }
        list.ifEmpty { BOARDS }
    }

    /** 洛雪原版的推荐歌单：getRcmPlayList，order 为 hot / new。 */
    suspend fun recommendPlaylists(sort: String = "hot", page: Int = 1, limit: Int = 36): List<KuwoPlaylist> =
        withContext(Dispatchers.IO) {
            val body = runCatching {
                get(
                    "http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0" +
                        "&appUid=76039576&pn=$page&rn=$limit&order=${encode(sort)}",
                )
            }.getOrNull() ?: return@withContext emptyList()
            val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull()
                ?: return@withContext emptyList()
            val rows = data.optJSONArray("data") ?: return@withContext emptyList()
            (0 until rows.length()).mapNotNull { index ->
                val row = rows.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id").toLongOrNull() ?: return@mapNotNull null
                KuwoPlaylist(
                    id = id,
                    name = row.optString("name").ifBlank { "推荐歌单" },
                    coverUrl = row.optString("img").takeIf { it.startsWith("http") },
                    songCount = row.optString("total").toIntOrNull() ?: 0,
                    playCount = row.optString("listencnt").toLongOrNull() ?: 0L,
                    creator = row.optString("uname"),
                    tags = "",
                    description = row.optString("desc").take(120),
                )
            }
        }

    /** 榜单 / 歌单一页一页读，读到多少先给多少，直到读完 */
    fun boardPages(bandId: String): kotlinx.coroutines.flow.Flow<KuwoCollection> = pages(BOARD_PAGE) { boardPage(bandId, it) }

    fun playlistPages(id: Long): kotlinx.coroutines.flow.Flow<KuwoCollection> = pages(PLAYLIST_PAGE) { playlistPage(id, it) }

    internal fun pages(limit: Int, load: (Int) -> Pair<KuwoCollection, Int>): kotlinx.coroutines.flow.Flow<KuwoCollection> = kotlinx.coroutines.flow.flow {
        var (all, count) = load(0)
        emit(all)
        var page = 1
        while (count >= limit && page < MAX_PAGES) {
            // 后面的页读失败就停在已经读到的地方，不影响前面的
            val (part, size) = runCatching { load(page) }.getOrNull() ?: break
            val known = all.songs.mapTo(HashSet()) { it.id }
            val fresh = part.songs.filter { known.add(it.id) }
            if (fresh.isEmpty()) break
            all = all.copy(songs = all.songs + fresh)
            emit(all)
            count = size
            page++
        }
    }.flowOn(Dispatchers.IO)

    private fun boardPage(bandId: String, page: Int): Pair<KuwoCollection, Int> {
        val body = get("http://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=$page&rn=$BOARD_PAGE&type=bang&data=content&id=$bandId&show_copyright_off=0&pcmp4=1&isbang=1")
        val root = JSONObject(body)
        val songs = root.optJSONArray("musiclist").songs()
        return KuwoCollection(
            title = root.firstText("name", "leader").ifBlank { BOARDS.firstOrNull { it.id == bandId }?.name.orEmpty() },
            // v9_pic2 是 120px 缩略图，换成 500px 免得详情页封面发虚
            coverUrl = root.firstText("v9_pic2", "pic").takeIf { it.startsWith("http") }?.replace("/120/", "/500/"),
            songs = songs,
            description = root.firstText("info"),
        ) to (root.optJSONArray("musiclist")?.length() ?: 0)
    }

    private fun playlistPage(id: Long, page: Int): Pair<KuwoCollection, Int> {
        val body = get(
            "http://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=$id&pn=$page&rn=$PLAYLIST_PAGE&encode=utf8" +
                "&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1",
        )
        val root = JSONObject(body)
        val songs = root.optJSONArray("musiclist").songs()
        return KuwoCollection(
            title = root.firstText("title", "name").ifBlank { "歌单 $id" },
            coverUrl = root.firstText("pic").takeIf { it.startsWith("http") },
            songs = songs,
            description = listOfNotNull(
                root.firstText("uname").takeIf { it.isNotBlank() }?.let { "by $it" },
                root.firstText("tag").takeIf { it.isNotBlank() },
                root.firstText("info").takeIf { it.isNotBlank() }?.take(80),
            ).joinToString(" · "),
        ) to (root.optJSONArray("musiclist")?.length() ?: 0)
    }

    suspend fun playUrl(id: Long, quality: String = "320k"): String = withContext(Dispatchers.IO) { playUrlBlocking(id, quality) }

    fun playUrlBlocking(id: Long, quality: String = "320k"): String {
        val br = builtinQuality(quality)
        val url = "http://antiserver.kuwo.cn/anti.s?type=convert_url&br=${encode(br)}&format=mp3&response=url&rid=MUSIC_$id"
        val body = get(url).trim()
        if (!body.startsWith("http")) {
            error(
                when {
                    body.contains("refuse", ignoreCase = true) -> "这首歌需要音源会员或版权受限"
                    body.isBlank() -> "音源没有返回播放地址"
                    else -> "音源无法播放这首歌（$body）"
                },
            )
        }
        if (isPromptAudio(body, known[id]?.durationMs ?: 0L)) error("酷我内置直链目前只返回提示音，取不到这首歌。请启用洛雪自定义源")
        return body
    }

    private fun isPromptAudio(url: String, durationMs: Long): Boolean = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", UA).header("Range", "bytes=0-1").build()).execute().use { response ->
            response.isSuccessful && PromptAudio.matches(
                PromptAudio.totalBytes(response.code, response.header("Content-Range"), response.header("Content-Length")), durationMs,
            )
        }
    }.getOrDefault(false)

    suspend fun lyrics(id: Long): StoredLyrics? = withContext(Dispatchers.IO) {
        if (LxSongRef.isForeign(id)) return@withContext null
        val raw = getBytes("http://mlyric.kuwo.cn/mobi.s?f=web&type=lyric&lrcx=1&rid=$id&encode=utf8")
            ?: return@withContext null
        val text = decodeLyric(raw) ?: return@withContext null
        val split = KuwoLyrics.split(text)
        val word = convertToYrc(split.lyrics)
        val lines = stripWordTags(split.lyrics)
        if (lines.isBlank()) return@withContext null
        StoredLyrics(
            lyrics = lines,
            wordLyrics = word,
            translationLyrics = stripWordTags(split.translation),
            romanLyrics = "",
            source = "kuwo",
            format = if (word.isNotBlank()) "yrc" else "lrc-line",
            confidence = 1.0,
        )
    }

    private fun decodeLyric(raw: ByteArray): String? {
        val head = String(raw, 0, minOf(raw.size, 16), Charsets.ISO_8859_1).lowercase()
        if (!head.startsWith("tp=content")) return null
        val marker = byteArrayOf(13, 10, 13, 10)
        val index = indexOf(raw, marker)
        if (index < 0) return null
        val payload = raw.copyOfRange(index + 4, raw.size)
        val inflated = runCatching { inflate(payload) }.getOrNull() ?: return null
        val base64 = String(inflated, Charsets.ISO_8859_1)
        val decoded = runCatching { android.util.Base64.decode(base64, android.util.Base64.DEFAULT) }.getOrNull() ?: return null
        val key = "yeelion".toByteArray(Charsets.US_ASCII)
        val out = ByteArray(decoded.size)
        for (i in decoded.indices) out[i] = (decoded[i].toInt() xor key[i % key.size].toInt()).toByte()
        return String(out, Charsets.UTF_8)
    }

    private fun indexOf(data: ByteArray, pattern: ByteArray): Int {
        outer@ for (i in 0..(data.size - pattern.size)) {
            for (j in pattern.indices) if (data[i + j] != pattern[j]) continue@outer
            return i
        }
        return -1
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val buffer = ByteArray(64 * 1024)
        val out = java.io.ByteArrayOutputStream()
        while (!inflater.finished()) {
            val read = inflater.inflate(buffer)
            if (read == 0) {
                if (inflater.needsInput() || inflater.needsDictionary()) break
            } else {
                out.write(buffer, 0, read)
            }
        }
        inflater.end()
        return out.toByteArray()
    }

    private fun stripWordTags(text: String): String = text.lineSequence()
        .filter { it.isNotBlank() }
        .map { WORD_TAG.replace(it, "").trim() }
        .filter { it.isNotBlank() && !it.startsWith("[ver:") && !it.startsWith("[kuwo:") }
        .joinToString("\n")

    private fun convertToYrc(text: String): String {
        val tagValue = text.lineSequence()
            .firstNotNullOfOrNull { KUWO_TAG.matchEntire(it.trim())?.groupValues?.get(1)?.toIntOrNull() }
            ?: 0
        val tagDivisor = maxOf(1L, tagValue / 10L)
        val parsed = ArrayList<Triple<Long, String, List<MatchResult>>>()
        text.lineSequence().forEach { line ->
            val trimmed = line.trim()
            val stamp = LINE_STAMP.find(trimmed) ?: return@forEach
            val lineStart = stampMs(stamp.groupValues[1], stamp.groupValues[2], stamp.groupValues[3])
            val body = trimmed.substring(stamp.range.last + 1)
            val words = WORD_TAG.findAll(body).toList()
            if (words.isEmpty()) return@forEach
            parsed += Triple(lineStart, body, words)
        }
        if (parsed.isEmpty()) return ""
        val out = StringBuilder()
        text.lineSequence().firstOrNull { it.trim().matches(Regex("\\[offset:[+-]?\\d+]", RegexOption.IGNORE_CASE)) }
            ?.let { out.append(it.trim()).append('\n') }
        parsed.forEachIndexed { index, (lineStart, body, words) ->
            val nextStart = parsed.getOrNull(index + 1)?.first
            val span = ((nextStart ?: (lineStart + 8_000L)) - lineStart).coerceAtLeast(400L)
            val offsets = words.map { kotlin.math.abs(it.groupValues[1].toLongOrNull() ?: 0L) }
            var divisor = tagDivisor
            while (divisor < 1_000L && offsets.max() / divisor > span * 2) divisor *= 10L
            val raw = offsets.map { it.toDouble() / divisor }
            val widest = raw.maxOrNull() ?: 0.0
            val scale = if (widest > 0.0) span.toDouble() / widest else 1.0
            var previous = -1L
            val starts = raw.map { value ->
                val at = lineStart + (value * scale).toLong()
                val fixed = if (at <= previous) previous + 1L else at
                previous = fixed
                fixed.coerceAtMost(lineStart + span - 1L)
            }
            val builder = StringBuilder()
            words.forEachIndexed { wordIndex, word ->
                val start = starts[wordIndex].coerceAtMost(lineStart + span - 1L)
                val stop = starts.getOrNull(wordIndex + 1)
                    ?.coerceAtMost(lineStart + span)
                    ?: (lineStart + span)
                val textStart = word.range.last + 1
                val textEnd = words.getOrNull(wordIndex + 1)?.range?.first ?: body.length
                val content = body.substring(textStart, textEnd)
                if (content.isEmpty()) return@forEachIndexed
                builder.append('(').append(start).append(',')
                    .append((stop - start).coerceAtLeast(1L)).append(')').append(content)
            }
            if (builder.isEmpty()) return@forEachIndexed
            out.append('[').append(lineStart).append(',').append(span).append(']').append(builder).append('\n')
        }
        return out.toString().trim()
    }

    private fun stampMs(minute: String, second: String, fraction: String): Long {
        val m = minute.toLongOrNull() ?: 0L
        val s = second.toLongOrNull() ?: 0L
        val f = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100
            2 -> fraction.toLong() * 10
            else -> fraction.take(3).toLong()
        }
        return m * 60_000 + s * 1_000 + f
    }

    fun song(id: Long): KuwoSong? = known[id]

    /** 记住别处读到的洛雪歌曲，播放和找歌词时能查到歌名、歌手 */
    fun remember(songs: List<KuwoSong>) {
        songs.forEach { if (it.isMatched && it.source != "wy") known[it.id] = it }
    }

    /**
     * 酷我三个接口的字段名不一致：搜索返回大写（SONGNAME/DURATION），榜单和歌单返回小写（name/song_duration），
     * 所以这里按优先级逐个取，避免某一类列表整体解析成空。
     */
    private fun JSONObject.firstText(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            optString(key).takeIf { it.isNotBlank() && it != "null" && it != "0" }
        }.orEmpty()

    private fun JSONObject.firstNumber(vararg keys: String): Long =
        keys.firstNotNullOfOrNull { key -> optString(key).toLongOrNull()?.takeIf { it > 0L } } ?: 0L

    private fun JSONArray?.songs(): List<KuwoSong> {
        val array = this ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val id = row.firstText("MUSICRID", "DC_TARGETID", "rid", "id").removePrefix("MUSIC_").toLongOrNull()
                ?: return@mapNotNull null
            if (id <= 0L) return@mapNotNull null
            val title = row.firstText("SONGNAME", "NAME", "name", "FSONGNAME", "displaysongname")
            val artist = row.firstText("ARTIST", "FARTIST", "artist", "AARTIST", "aartist").replace("&", "、")
            val album = row.firstText("ALBUM", "FALBUM", "album", "displayalbumname")
            // 榜单里的 duration 是假的（6/10/13），真实时长在 song_duration；歌单接口只有 duration
            val seconds = row.firstNumber("song_duration", "DURATION", "duration")
            val rawCover = row.firstText("web_albumpic_short", "albumpic", "musicPic", "img")
            val song = KuwoSong(
                id = id,
                title = title,
                artist = artist,
                album = album,
                durationMs = seconds * 1000L,
                coverUrl = if (rawCover.startsWith("http")) rawCover else coverOf(rawCover),
                albumId = row.firstNumber("ALBUMID", "albumid"),
            )
            known[song.id] = song
            song
        }
    }

    fun coverOf(short: String): String? {
        if (short.isBlank()) return null
        val tail = short.substringAfter('/', short)
        return "https://img1.kuwo.cn/star/albumcover/500/$tail"
    }

    private fun get(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "http://www.kuwo.cn/")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("音源请求失败（HTTP ${response.code}）")
            return response.body?.string().orEmpty()
        }
    }

    private fun getBytesAs(url: String, charset: java.nio.charset.Charset): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "http://www.kuwo.cn/")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("音源请求失败（HTTP ${response.code}）")
            val bytes = response.body?.bytes() ?: return ""
            return String(bytes, charset)
        }
    }

    private fun getBytes(url: String): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", "http://www.kuwo.cn/")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.bytes()
            }
        }.getOrNull()
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        private const val BOARD_PAGE = 100
        private const val PLAYLIST_PAGE = 200
        private const val MAX_PAGES = 30
        private val LINE_STAMP = Regex("^\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        private val WORD_TAG = Regex("<(-?\\d+),(-?\\d+)(?:,-?\\d+)?>")
        private val KUWO_TAG = Regex("^\\[kuwo:(\\d+)]$")

        val BOARDS = listOf(
            KuwoBoard("93", "飙升榜"),
            KuwoBoard("17", "新歌榜"),
            KuwoBoard("16", "热歌榜"),
            KuwoBoard("158", "抖音热歌榜"),
            KuwoBoard("242", "电音榜"),
            KuwoBoard("187", "流行趋势榜"),
            KuwoBoard("186", "ACG神曲榜"),
            KuwoBoard("185", "最强翻唱榜"),
            KuwoBoard("278", "古风音乐榜"),
            KuwoBoard("264", "Vlog音乐榜"),
            KuwoBoard("284", "热评榜"),
            KuwoBoard("279", "冬日暖心榜"),
        )

        val QUALITIES = listOf(
            "128k" to "标准（128k）",
            "192k" to "较高（192k）",
            "320k" to "极高（320k）",
            "flac" to "无损（flac）",
            "flac24bit" to "Hi-Res（flac24bit）",
        )

        /** 内置直链只提供 mp3，无损必须走自定义源；这里把高音质映射回可用的 mp3 档位。 */
        fun builtinQuality(quality: String): String = when (quality) {
            "flac", "flac24bit" -> "320k"
            else -> quality
        }

        /** 自定义源声明音质后的降级链：请求档 → 更低档，避免脚本只支持部分档位时报错。 */
        fun resolveQuality(requested: String, available: List<String>): String? {
            val order = listOf("flac24bit", "flac", "320k", "192k", "128k")
            val start = order.indexOf(requested).let { if (it < 0) order.lastIndex else it }
            return order.drop(start).firstOrNull { available.contains(it) }
                ?: order.firstOrNull { available.contains(it) }
        }
    }
}
