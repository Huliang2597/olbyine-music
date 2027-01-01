package com.olbyine.music.data

import android.net.Uri
import com.olbyine.music.OlbyineApplication
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** 自定义源给出的地址，以及它实际来自哪个平台、哪一档音质 */
class LxStream(val url: String, val level: String, val source: String)

/** 用启用的洛雪自定义源取歌曲地址，播放和下载共用。会阻塞，别在主线程调用。 */
class LxUrlResolver(private val app: OlbyineApplication) {
    private val probeClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** 自定义源给的地址能不能放；能放返回 null，不能放返回原因 */
    private fun urlProblem(url: String, durationMs: Long): String? {
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
        if (!url.startsWith("http")) return "返回的不是播放地址"
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        if (ENCRYPTED_SUFFIXES.any { path.endsWith(it) }) return "返回的是加密文件"
        return try {
            val request = okhttp3.Request.Builder()
                .url(url)
                .header("Range", "bytes=0-2047")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                .build()
            LocalNetwork.guard(request.url.host) { probeClient.newCall(request).execute() }.use { response ->
                if (!response.isSuccessful) return@use "$host 返回 HTTP ${response.code}"
                val type = response.header("Content-Type").orEmpty().lowercase()
                if (type.startsWith("text/") || type.contains("json") || type.contains("html") || type.contains("xml")) return@use "$host 返回的不是音频"
                val total = PromptAudio.totalBytes(response.code, response.header("Content-Range"), response.header("Content-Length"))
                if (PromptAudio.matches(total, durationMs)) return@use "返回的是提示音，不是这首歌"
                if (type.startsWith("audio/") || type.contains("octet-stream") || type.contains("flac")) return@use null
                val bytes = response.body?.let { body -> runCatching { body.source().readByteArray(2048) }.getOrNull() }
                if (bytes != null && audioMagic(bytes)) null else "$host 返回的不是音频"
            }
        } catch (_: java.net.UnknownHostException) {
            "找不到服务器 $host，可能已经停用"
        } catch (_: Exception) {
            "连不上服务器 $host"
        }
    }

    private fun audioMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val head = String(bytes, 0, 4, Charsets.ISO_8859_1)
        if (head.startsWith("ID3") || head == "fLaC" || head.startsWith("OggS") || head.startsWith("RIFF")) return true
        if (head.startsWith("#!AM")) return true
        if (bytes.size > 11 && String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp") return true
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0
    }

    fun candidate(
        source: String, songmid: Any, name: String, singer: String, album: String, albumId: Long, durationMs: Long, cover: String?,
    ): LxCandidate {
        val seconds = (durationMs / 1000).toInt()
        val types = listOf("128k", "320k", "flac", "flac24bit").map { it to org.json.JSONObject().put("size", org.json.JSONObject.NULL) }
        val info = LxOtherSources.musicInfo(
            source, songmid, name, singer, album, if (albumId > 0L) albumId.toString() else "", seconds, cover, types,
        )
        return LxCandidate(source, name, singer, album, seconds, info)
    }

    /** 交给脚本的下载对象。没匹配到酷我的歌只有原平台的资料，编号不够脚本直接用时平台留空，改为到各平台搜同一首 */
    fun candidate(song: KuwoSong): LxCandidate {
        LxSongRef.unpack(song)?.let { return LxCandidate(song.source, song.title, song.artist, song.album, (song.durationMs / 1000).toInt(), it) }
        val original = song.original?.takeIf { !song.isMatched }
        val source = scriptSource(song)
        val id: Any = when {
            original != null -> original.songmid
            song.source == "wy" -> song.id
            else -> song.id.toString()
        }
        return candidate(source, id, song.title, song.artist, song.album, song.albumId, song.durationMs, song.coverUrl)
    }

    /** 内置直链只认酷我的编号，别的平台的歌先到酷我找同一首 */
    fun builtinUrl(track: LxCandidate, quality: String): String {
        val own = if (track.source == "kw") track else runBlocking {
            withTimeoutOrNull(SCRIPT_SEARCH_BUDGET_MS) { app.lxOthers.find(track, setOf("kw")) }
        }?.firstOrNull()
        val id = own?.info?.optString("songmid")?.toLongOrNull()
            ?: error("内置音源里没有这首歌，请启用洛雪自定义源")
        return app.kuwo.playUrlBlocking(id, quality)
    }

    /** 切歌时播放器会打断取地址的线程，这时要马上停手，不能接着去试别的平台 */
    private fun stopIfInterrupted(error: Throwable) {
        if (error is InterruptedException || Thread.currentThread().isInterrupted) {
            throw java.io.InterruptedIOException("已取消").apply { initCause(error) }
        }
    }

    /** 按「播放音源」设置取地址：返回 null 表示该用内置源；设为仅自定义源又取不到时抛出说明 */
    fun resolve(track: LxCandidate, quality: String): LxStream? {
        val mode = app.settings.settings.value.lxPlaybackSource
        if (mode == LxPlaybackSource.BUILTIN) return null
        fromScript(track, quality)?.let { return it }
        val hasScript = runCatching { app.lxScripts.enabled().isNotEmpty() }.getOrDefault(false)
        LxPlaybackSource.failure(mode, hasScript)?.let(::error)
        return null
    }

    /** 和洛雪一样：先取原平台的，取不到就到脚本支持的其他平台找同一首歌，最后才降音质 */
    private fun fromScript(track: LxCandidate, quality: String): LxStream? {
        val script = runCatching { app.lxScripts.enabled() }.getOrNull()?.firstOrNull() ?: return null
        val sources = runCatching {
            runBlocking {
                withTimeoutOrNull(SCRIPT_PREPARE_BUDGET_MS) { app.lxRunner.prepare(script) }
            }
        }.onFailure { error ->
            stopIfInterrupted(error)
            app.lxScripts.markFailed(script.id, error.message ?: "初始化失败")
        }.getOrNull() ?: return null
        if (!script.initialized) app.lxScripts.markInitialized(script.id, sources)

        val started = android.os.SystemClock.elapsedRealtime()
        val resting = app.lxRunner.isResting(script.id)
        val budget = if (resting) SCRIPT_RESTING_BUDGET_MS else SCRIPT_TOTAL_BUDGET_MS
        fun left() = budget - (android.os.SystemClock.elapsedRealtime() - started)
        val names = LxOtherSources.NAMES
        val tried = HashSet<String>()
        val problems = LinkedHashMap<String, String>()
        var onlyTimeouts = true

        fun attempt(song: LxCandidate, level: String): LxStream? {
            if (left() < 1_000L) return null
            val name = names[song.source] ?: song.source
            var problem: String
            val url = try {
                problem = "超时"
                runBlocking {
                    withTimeoutOrNull(minOf(SCRIPT_URL_BUDGET_MS, left())) {
                        app.lxRunner.musicUrl(script, song.source, level, song.info)
                    }
                }
            } catch (error: Exception) {
                stopIfInterrupted(error)
                problem = error.message?.takeIf { it.isNotBlank() } ?: "脚本没有返回播放地址"
                null
            }
            if (url != null) {
                val failure = if (tried.add(url)) urlProblem(url, song.seconds.takeIf { it > 0 }?.times(1000L) ?: (track.seconds * 1000L)) else problems[name] ?: "地址不能播放"
                if (failure == null) {
                    val swapped = if (song.source == track.source || track.source.isBlank()) "" else "原平台没有，换到$name"
                    app.lxRunner.report(script.id, true, listOf(name, song.name, level, swapped).filter(String::isNotBlank).distinct().joinToString(" · "))
                    return LxStream(url, level, song.source)
                }
                problem = failure
            }
            if (!TIMEOUT_PROBLEM.containsMatchIn(problem)) onlyTimeouts = false
            problems.putIfAbsent(name, problem)
            return null
        }

        fun levelsOf(source: String): List<String> {
            val available = sources.firstOrNull { it.key == source }?.qualitys ?: return emptyList()
            val top = KuwoClient.resolveQuality(quality, available) ?: return emptyList()
            return (listOf(top) + LX_LEVELS.drop(LX_LEVELS.indexOf(top) + 1).filter { it in available }).distinct()
        }

        // 这几个平台的搜索结果写明了有哪些音质，没有的不去要
        val own = levelsOf(track.source).let { levels ->
            if (track.source in LxSongRef.SOURCES) levels.filter(track::has).ifEmpty { levels } else levels
        }
        val upper = if (own.firstOrNull() == "flac24bit") own.take(2) else own.take(1)
        upper.forEach { level -> attempt(track, level)?.let { return it } }

        if ((!resting || track.source.isBlank()) && left() > 0L) {
            val supported = sources.map { it.key }.toSet() - track.source
            val others = runCatching {
                runBlocking { withTimeoutOrNull(SCRIPT_SEARCH_BUDGET_MS) { app.lxOthers.find(track, supported) } }
            }.onFailure(::stopIfInterrupted).getOrNull().orEmpty()
            others.forEach { song ->
                val levels = levelsOf(song.source)
                val level = levels.firstOrNull(song::has) ?: levels.lastOrNull() ?: return@forEach
                attempt(song, level)?.let { return it }
            }
        }
        (own - upper.toSet()).forEach { level -> attempt(track, level)?.let { return it } }

        if (onlyTimeouts && problems.isNotEmpty()) app.lxRunner.rest(script.id)
        if (problems.isEmpty()) {
            if (track.source.isBlank()) problems["换源"] = "各平台都没找到「${track.name}」"
            else problems[names[track.source] ?: track.source] = "脚本不支持这个平台，其他平台也没找到同一首歌"
        }
        app.lxRunner.report(script.id, false, problems.entries.joinToString("；") { (name, problem) -> "$name：$problem" })
        return null
    }

    companion object {
        /** 这首歌能直接用哪个平台的编号取地址；空表示没有可用的编号。QQ 音乐只要 songmid，酷狗、咪咕还缺别的字段 */
        internal fun scriptSource(song: KuwoSong): String = when {
            song.isMatched -> song.source.takeUnless { it in LxSongRef.SOURCES && song.extra.isBlank() }.orEmpty()
            song.original?.source == "tx" && song.original.songmid.isNotBlank() -> "tx"
            else -> ""
        }

        /** 网易云的音质名换成洛雪的 */
        fun fromNeteaseLevel(level: String): String = when (level) {
            "standard" -> "128k"
            "higher" -> "192k"
            "exhigh" -> "320k"
            "lossless" -> "flac"
            "hires", "jyeffect", "sky", "jymaster" -> "flac24bit"
            else -> level
        }

        /** 洛雪的音质名换回网易云的，下载记录统一用后者显示 */
        fun toNeteaseLevel(level: String): String = when (level) {
            "128k" -> "standard"
            "192k" -> "higher"
            "320k" -> "exhigh"
            "flac" -> "lossless"
            "flac24bit" -> "hires"
            else -> level
        }

        private val ENCRYPTED_SUFFIXES = listOf(".mgg", ".mflac", ".mfla", ".mmp4", ".m4a.lz", ".qmc0", ".qmc2", ".qmc3", ".qmcflac", ".qmcogg", ".tm0", ".tm2", ".tm3")
        private const val SCRIPT_PREPARE_BUDGET_MS = 12_000L
        private const val SCRIPT_URL_BUDGET_MS = 20_000L
        private const val SCRIPT_TOTAL_BUDGET_MS = 45_000L
        private const val SCRIPT_RESTING_BUDGET_MS = 6_000L
        private const val SCRIPT_SEARCH_BUDGET_MS = 10_000L
        private val TIMEOUT_PROBLEM = Regex("超时|HTTP 5\\d\\d|连不上|找不到服务器|timed? ?out|timeout|aborted|canceled|failed to connect|unable to resolve", RegexOption.IGNORE_CASE)
        private val LX_LEVELS = listOf("flac24bit", "flac", "320k", "192k", "128k")
    }
}
