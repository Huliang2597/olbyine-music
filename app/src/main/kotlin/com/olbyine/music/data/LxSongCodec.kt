package com.olbyine.music.data

import java.security.MessageDigest
import org.json.JSONObject

fun LxEntry.asSong(id: Long): KuwoSong = KuwoSong(
    id = id,
    title = name.ifBlank { "未知歌曲" },
    artist = singer,
    album = albumName,
    durationMs = LxPlaylistParser.intervalToMs(interval),
    coverUrl = cover,
    albumId = albumId,
    original = this,
)

fun LxEntry.unmatched(reason: String): KuwoSong {
    val identity = listOf(source, songmid, name, singer, albumName, interval).joinToString("\u0000")
    val bytes = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
    var value = 0L
    for (index in 0 until 8) value = (value shl 8) or (bytes[index].toLong() and 255L)
    return asSong((value and Long.MAX_VALUE).inv()).copy(matchFailure = reason)
}

object LxSongCodec {
    fun encode(song: KuwoSong): JSONObject = JSONObject()
        .put("id", song.id)
        .put("title", song.title)
        .put("artist", song.artist)
        .put("album", song.album)
        .put("durationMs", song.durationMs)
        .put("coverUrl", song.coverUrl.orEmpty())
        .put("albumId", song.albumId)
        .put("matchFailure", song.matchFailure)
        .put("source", song.source)
        .also { row ->
            if (song.extra.isNotBlank()) row.put("extra", song.extra)
            song.original?.let { row.put("original", encodeEntry(it)) }
        }

    fun decode(row: JSONObject): KuwoSong? {
        val original = row.optJSONObject("original")?.let(::decodeEntry)
        val id = row.optLong("id", 0L)
        if (id == 0L || (id < 0L && original == null)) return null
        return KuwoSong(
            id = id,
            title = row.optString("title"),
            artist = row.optString("artist"),
            album = row.optString("album"),
            durationMs = row.optLong("durationMs", 0L),
            coverUrl = row.optString("coverUrl").takeIf(String::isNotBlank),
            albumId = row.optLong("albumId", 0L),
            original = original,
            matchFailure = row.optString("matchFailure"),
            source = row.optString("source").ifBlank { "kw" },
            extra = row.optString("extra"),
        )
    }

    fun encodeEntry(entry: LxEntry): JSONObject = JSONObject()
        .put("source", entry.source)
        .put("songmid", entry.songmid)
        .put("name", entry.name)
        .put("singer", entry.singer)
        .put("albumName", entry.albumName)
        .put("interval", entry.interval)
        .put("cover", entry.cover.orEmpty())
        .put("albumId", entry.albumId)

    fun decodeEntry(row: JSONObject): LxEntry = LxEntry(
        source = row.optString("source"),
        songmid = row.optString("songmid"),
        name = row.optString("name"),
        singer = row.optString("singer"),
        albumName = row.optString("albumName"),
        interval = row.optString("interval"),
        cover = row.optString("cover").takeIf(String::isNotBlank),
        albumId = row.optLong("albumId", 0L),
    )
}
