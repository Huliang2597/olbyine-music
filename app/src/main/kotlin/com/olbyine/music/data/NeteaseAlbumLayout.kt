package com.olbyine.music.data

import org.json.JSONObject

internal sealed interface NeteaseAlbumEntry {
    data class Header(val title: String) : NeteaseAlbumEntry
    data class Track(val song: NeteaseSong, val index: Int, val number: Int) : NeteaseAlbumEntry
}

internal data class NeteaseAlbumWork(val title: String, val number: Int, val name: String)

internal object NeteaseAlbumLayout {
    private val workPattern = Regex("^(.+?):(\\d+)\\.\\s+(.+)$")

    fun disc(row: JSONObject): String = row.optString("cd").trim().takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()

    fun work(title: String): NeteaseAlbumWork? {
        val match = workPattern.matchEntire(title.trim()) ?: return null
        val work = match.groupValues[1].trim()
        val number = match.groupValues[2].toIntOrNull() ?: return null
        val name = match.groupValues[3].trim()
        if (work.isEmpty() || name.isEmpty() || work.none(Char::isLetter)) return null
        return NeteaseAlbumWork(work, number, name)
    }

    fun entries(songs: List<NeteaseSong>): List<NeteaseAlbumEntry> {
        if (songs.isEmpty()) return emptyList()
        val discs = songs.map { it.disc }
        val named = discs.filter(String::isNotBlank).distinct()
        val works = songs.map { work(it.title) }
        if (named.size > 1) {
            var previous: String? = null
            var number = 0
            return songs.flatMapIndexed { index, song ->
                val disc = discs[index]
                val starts = index == 0 || disc != previous
                number = if (starts) 1 else number + 1
                previous = disc
                buildList {
                    if (starts && disc.isNotBlank()) add(NeteaseAlbumEntry.Header("Disc $disc"))
                    add(NeteaseAlbumEntry.Track(song, index, number))
                }
            }
        }
        if (works.count { it != null } >= 2 && works.filterNotNull().map { it.title }.distinct().size >= 2) {
            var previous: String? = null
            return songs.flatMapIndexed { index, song ->
                val work = works[index]
                val starts = work != null && work.title != previous
                previous = work?.title
                buildList {
                    if (starts) add(NeteaseAlbumEntry.Header(work!!.title))
                    add(NeteaseAlbumEntry.Track(song, index, index + 1))
                }
            }
        }
        return songs.mapIndexed { index, song -> NeteaseAlbumEntry.Track(song, index, index + 1) }
    }
}
