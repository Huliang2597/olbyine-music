package com.olbyine.music.data

object LxPlaylistUpdates {
    fun applyMatches(current: List<KuwoSong>, pending: List<KuwoSong>, results: List<KuwoSong>): List<KuwoSong> {
        val replacements = HashMap<LxEntry, ArrayDeque<KuwoSong>>()
        pending.zip(results).forEach { (old, fresh) ->
            old.original?.let { replacements.getOrPut(it) { ArrayDeque() }.addLast(fresh) }
        }
        return current.map { song ->
            if (!song.isMatched) replacements[song.original]?.removeFirstOrNull() ?: song else song
        }
    }
}
