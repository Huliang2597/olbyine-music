package com.olbyine.music.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class MotionArtwork(val square: String?, val tall: String?) {
    val isEmpty: Boolean get() = square == null && tall == null
}

class MotionArtworkRepository(context: Context, private val apple: AppleMusicClient) {
    private val preferences = context.getSharedPreferences("motion_artwork", Context.MODE_PRIVATE)
    private val memory = HashMap<String, MotionArtwork>()

    suspend fun forTrack(title: String, artist: String, album: String, durationMs: Long): MotionArtwork? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val key = OnlineMetadataRepository.hash("v3\u0000${artist.trim()}\u0000${album.ifBlank { title }.trim()}")
        memory[key]?.let { return@withContext it.takeUnless(MotionArtwork::isEmpty) }
        val cached = preferences.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (cached != null) {
            val result = MotionArtwork(
                cached.optString("square").takeIf(String::isNotBlank),
                cached.optString("tall").takeIf(String::isNotBlank),
            )
            val fresh = System.currentTimeMillis() - cached.optLong("at") < if (result.isEmpty) RETRY_EMPTY_MS else REFRESH_MS
            if (fresh) {
                memory[key] = result
                return@withContext result.takeUnless(MotionArtwork::isEmpty)
            }
        }
        val failuresBefore = apple.failures
        val result = try {
            lookup(title, artist, album, durationMs)
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            return@withContext null
        }
        // 查询途中有请求失败（断网、令牌过期）时，“没找到”不可信，不缓存，下次播放再查
        if (result.isEmpty && apple.failures != failuresBefore) return@withContext null
        memory[key] = result
        preferences.edit().putString(
            key,
            JSONObject()
                .put("square", result.square.orEmpty())
                .put("tall", result.tall.orEmpty())
                .put("at", System.currentTimeMillis())
                .toString(),
        ).apply()
        result.takeUnless(MotionArtwork::isEmpty)
    }

    private suspend fun lookup(title: String, artist: String, album: String, durationMs: Long): MotionArtwork {
        val song = apple.findSong(title, artist, album, durationMs)
        val albumId = song?.let { apple.songRelations(it).first }
        val details = if (song != null && albumId != null) apple.album(albumId, song.storefront) else null
        if (details != null && (details.motionSquare != null || details.motionTall != null)) {
            val albumArtist = details.artistName.ifBlank { song?.artistName.orEmpty() }
            if (artist.isBlank() || sameArtist(artist, albumArtist)) {
                return MotionArtwork(details.motionSquare, details.motionTall)
            }
        }
        val albumNames = listOf(album, appleCleanTitle(album), song?.albumName.orEmpty())
            .map(String::trim).filter(String::isNotBlank).distinct()
        val queries = buildList {
            val mainArtist = appleArtistParts(artist).firstOrNull()?.trim().orEmpty()
            albumNames.forEach { name -> if (artist.isNotBlank()) add("${artist.trim()} $name") }
            albumNames.forEach { name -> if (mainArtist.isNotBlank()) add("$mainArtist $name") }
            albumNames.forEach { add(it) }
        }.distinct()
        for (query in queries) {
            val candidates = apple.searchAlbums(query, 5)
            if (candidates.isEmpty()) continue
            val byName = candidates.filter { (_, candidate) ->
                sameAlbum(albumNames, candidate.name) && (artist.isBlank() || sameArtist(artist, candidate.artistName))
            }
            for ((storefront, candidate) in byName) {
                val full = apple.album(candidate.id, storefront) ?: continue
                if (full.motionSquare != null || full.motionTall != null) return MotionArtwork(full.motionSquare, full.motionTall)
            }
        }
        return MotionArtwork(null, null)
    }

    private fun sameAlbum(wanted: List<String>, candidate: String): Boolean {
        val name = OnlineMetadataRepository.normalize(candidate)
        if (name.isBlank()) return false
        return wanted.any { raw ->
            val key = OnlineMetadataRepository.normalize(raw)
            key.isNotBlank() && (name == key || name.startsWith(key) || key.startsWith(name))
        }
    }

    private fun sameArtist(artist: String, candidate: String): Boolean =
        appleArtistMatches(artist, candidate) ||
            OnlineMetadataRepository.normalize(candidate).let { it == "variousartists" || it == "群星" }

    private companion object {
        const val REFRESH_MS = 30L * 24 * 3_600_000
        const val RETRY_EMPTY_MS = 6L * 3_600_000
    }
}
