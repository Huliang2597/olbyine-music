package com.olbyine.music.data

import org.json.JSONObject
import java.util.Locale

internal object NeteaseAlbumArtists {
    fun parse(album: JSONObject): List<Pair<Long, String>> {
        val rows = album.optJSONArray("artists")
        val artists = buildList {
            for (index in 0 until (rows?.length() ?: 0)) {
                rows?.optJSONObject(index)?.let { artist ->
                    val name = artist.optString("name").trim()
                    if (name.isNotBlank() && name != "null") add(artist.optLong("id").coerceAtLeast(0L) to name)
                }
            }
            if (isEmpty()) {
                album.optJSONObject("artist")?.let { artist ->
                    val name = artist.optString("name").trim()
                    if (name.isNotBlank() && name != "null") add(artist.optLong("id").coerceAtLeast(0L) to name)
                }
            }
        }
        return artists.distinctBy { (id, name) -> if (id > 0L) "id:$id" else "name:${name.lowercase(Locale.ROOT)}" }
    }
}
