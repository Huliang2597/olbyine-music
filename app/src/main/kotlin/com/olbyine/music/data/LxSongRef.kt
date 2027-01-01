package com.olbyine.music.data

import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

/** 洛雪搜索里的音乐源，名字和洛雪原版一致 */
object LxSearchSource {
    const val ALL = "all"
    const val DEFAULT = "kw"
    val NAMES: Map<String, String> = linkedMapOf(
        "kw" to "小蜗音乐",
        "kg" to "小枸音乐",
        "tx" to "小秋音乐",
        "wy" to "小芸音乐",
        "mg" to "小蜜音乐",
        ALL to "聚合大会",
    )

    fun normalize(value: String?): String = value?.takeIf(NAMES::containsKey) ?: DEFAULT

    fun shortName(source: String): String = NAMES[source].orEmpty().removeSuffix("音乐")
}

/**
 * 酷狗、QQ 音乐、咪咕的歌在应用里怎么编号。
 * 这几个平台的编号不是整数，脚本取地址时还要哈希、版权号这些字段。编号取自平台编号的摘要，前两位标出平台，
 * 比酷我的编号大得多，不会撞号；其余字段跟着歌曲和播放地址一起存，重启、导入音乐库后照样能放。
 */
object LxSongRef {
    val SOURCES = listOf("kg", "tx", "mg")
    private const val SHIFT = 50
    private const val PREFIX = "kw://song/"
    private val LEVELS = listOf("128k", "320k", "flac", "flac24bit")
    private val FIELDS = listOf("hash", "strMediaMid", "albumMid", "songId", "copyrightId")

    fun id(source: String, key: String): Long {
        val tag = SOURCES.indexOf(source) + 1L
        require(tag > 0L && key.isNotBlank()) { "没有歌曲编号" }
        val digest = MessageDigest.getInstance("MD5").digest("$source:$key".toByteArray())
        var value = 0L
        for (index in 0 until 8) value = (value shl 8) or (digest[index].toLong() and 255L)
        return (tag shl SHIFT) or (value and ((1L shl SHIFT) - 1L))
    }

    /** 这个编号属于哪个平台 */
    fun sourceOf(id: Long): String = SOURCES.getOrNull((id ushr SHIFT).toInt() - 1) ?: "kw"

    fun isForeign(id: Long): Boolean = id > 0L && sourceOf(id) != "kw"

    fun uri(id: Long, extra: String): String = when {
        !isForeign(id) || extra.isBlank() -> "$PREFIX$id"
        else -> "$PREFIX${sourceOf(id)}/${Base64.getUrlEncoder().withoutPadding().encodeToString(extra.toByteArray())}/$id"
    }

    fun extraOf(uri: String?): String {
        val parts = uri?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.substringBefore('?')?.split('/').orEmpty()
        if (parts.size != 3) return ""
        return runCatching { String(Base64.getUrlDecoder().decode(parts[1])) }.getOrDefault("")
    }

    /** 从脚本用的歌曲信息里挑出歌名、歌手以外的字段 */
    fun pack(info: JSONObject): String {
        val levels = info.optJSONObject("_types")
        val hashes = JSONObject()
        LEVELS.filter { levels?.has(it) == true }.forEach { hashes.put(it, levels?.optJSONObject(it)?.optString("hash").orEmpty()) }
        val row = JSONObject().put("songmid", info.opt("songmid")).put("albumId", info.opt("albumId")).put("types", hashes)
        FIELDS.forEach { key -> info.opt(key)?.takeIf { it.toString().isNotBlank() }?.let { row.put(key, it) } }
        return row.toString()
    }

    /** 还原成脚本用的歌曲信息；没有存下字段时返回 null */
    fun unpack(song: KuwoSong): JSONObject? {
        val row = runCatching { JSONObject(song.extra) }.getOrNull()?.takeIf { it.has("songmid") } ?: return null
        val hashes = row.optJSONObject("types")
        val types = LEVELS.filter { hashes?.has(it) == true }.map { level ->
            val extra = JSONObject().put("size", JSONObject.NULL)
            hashes?.optString(level)?.takeIf(String::isNotBlank)?.let { extra.put("hash", it) }
            level to extra
        }
        val info = LxOtherSources.musicInfo(
            song.source, row.get("songmid"), song.title, song.artist, song.album, row.opt("albumId") ?: "",
            (song.durationMs / 1000).toInt(), song.coverUrl, types,
        )
        FIELDS.forEach { key -> row.opt(key)?.let { info.put(key, it) } }
        return info
    }

    /** 搜索、歌单里读到的歌转成应用里的歌；缺编号的返回 null */
    fun song(item: LxCandidate): KuwoSong? {
        val info = item.info
        val id = when (item.source) {
            "kg" -> info.optString("hash")
            "tx" -> info.optString("songmid")
            "mg" -> info.optString("copyrightId")
            else -> return info.optString("songmid").toLongOrNull()?.takeIf { it > 0L }?.let { plain(item, it) }
        }.takeIf(String::isNotBlank)?.let { id(item.source, it) } ?: return null
        return plain(item, id).copy(extra = pack(info))
    }

    private fun plain(item: LxCandidate, id: Long) = KuwoSong(
        id = id,
        title = item.name,
        artist = item.singer,
        album = item.album,
        durationMs = item.seconds * 1000L,
        coverUrl = item.info.optString("img").takeIf { it.startsWith("http") },
        source = item.source,
    )

    /** 播放列表里的洛雪歌曲还原成歌单、收藏、下载用的样子；不是洛雪的歌返回 null */
    fun songOf(track: Track): KuwoSong? {
        val identity = LxTrackRouting.favoriteId(track.id, track.uri) ?: return null
        val id = kotlin.math.abs(identity)
        return KuwoSong(
            id = id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            coverUrl = track.artworkUrl,
            source = if (identity < 0L) "wy" else sourceOf(id),
            extra = extraOf(track.uri),
        )
    }
}
