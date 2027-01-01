package com.olbyine.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.util.Locale

/** 洛雪搜索：按选的音乐源搜歌、搜歌单，聚合大会同时搜全部平台 */
class LxSourceSearch(
    private val kuwo: KuwoClient,
    private val netease: NeteaseClient,
    private val sources: LxOtherSources,
) {
    fun songs(source: String, query: String): Flow<List<KuwoSong>> =
        if (source == LxSearchSource.ALL) {
            gather(LxOtherSources.ORDER, { "${it.title} ${it.artist}" }, KuwoSong::mediaId, query) { songsFrom(it, query, GATHER_LIMIT) }
        } else {
            flow { emit(songsFrom(source, query, LIMIT)) }
        }

    fun playlists(source: String, query: String): Flow<List<KuwoPlaylist>> =
        if (source == LxSearchSource.ALL) {
            gather(LxOtherSources.ORDER, KuwoPlaylist::name, KuwoPlaylist::key, query) { playlistsFrom(it, query, GATHER_LIMIT) }
        } else {
            flow { emit(playlistsFrom(source, query, LIMIT)) }
        }

    private suspend fun songsFrom(source: String, query: String, limit: Int): List<KuwoSong> =
        if (source == "kw") {
            kuwo.search(query, limit = limit)
        } else {
            runInterruptible(Dispatchers.IO) { sources.search(source, query, limit) }.mapNotNull(LxSongRef::song)
        }.distinctBy(KuwoSong::mediaId).also(kuwo::remember)

    private suspend fun playlistsFrom(source: String, query: String, limit: Int): List<KuwoPlaylist> =
        if (source == "kw") kuwo.searchPlaylists(query, limit = limit)
        else runInterruptible(Dispatchers.IO) { sources.searchPlaylists(source, query, limit) }

    /** 除酷我以外各平台的歌单，读到多少先给多少 */
    fun playlistPages(source: String, id: Long): Flow<KuwoCollection> = when (source) {
        "wy" -> netease.collectionStream(NeteasePlaylistSummary(id, "", null, 0, "", liked = false, own = false)).map { page ->
            KuwoCollection(
                title = page.summary.name,
                coverUrl = page.summary.coverUrl,
                songs = page.songs.map(::fromNetease),
                description = page.description.take(DESCRIPTION),
            )
        }
        else -> kuwo.pages(LxOtherSources.playlistPageSize(source)) { page ->
            val found = sources.playlistPage(source, id, page + 1)
            KuwoCollection(
                title = found.title,
                coverUrl = found.coverUrl,
                songs = found.songs.mapNotNull(LxSongRef::song).distinctBy(KuwoSong::mediaId).also(kuwo::remember),
                description = found.description.take(DESCRIPTION),
            ) to found.count
        }
    }

    companion object {
        private const val LIMIT = 40
        private const val GATHER_LIMIT = 20
        private const val DESCRIPTION = 80
        /** 聚合时等这么久就先把到了的排好显示，迟到的平台接在后面，不打乱已经看到的顺序 */
        private const val FIRST_WAVE_MS = 2_500L

        internal fun fromNetease(song: NeteaseSong) = KuwoSong(
            id = song.id,
            title = song.title,
            artist = song.artists.joinToString("、"),
            album = song.album,
            durationMs = song.durationMs,
            coverUrl = song.coverUrl,
            source = "wy",
        )

        /** 各平台同时搜；个别平台连不上不影响其他的，全都连不上才算失败 */
        internal fun <T> gather(
            sources: List<String>,
            text: (T) -> String,
            key: (T) -> String,
            query: String,
            firstWaveMs: Long = FIRST_WAVE_MS,
            load: suspend (String) -> List<T>,
        ): Flow<List<T>> = channelFlow {
            // 空值是到点的信号
            val arrived = Channel<Result<List<T>>?>(sources.size + 1)
            sources.forEach { source ->
                launch {
                    arrived.send(
                        try {
                            Result.success(load(source))
                        } catch (error: Exception) {
                            currentCoroutineContext().ensureActive()
                            Result.failure(error)
                        },
                    )
                }
            }
            val timer = launch {
                delay(firstWaveMs)
                arrived.send(null)
            }
            var waiting = sources.size
            var failures = 0
            var due = false
            val first = ArrayList<T>()
            var shown: List<T>? = null
            while (waiting > 0) {
                val result = arrived.receive()
                if (result == null) {
                    due = true
                } else {
                    waiting--
                    result.exceptionOrNull()?.let { if (++failures == sources.size) throw it }
                }
                val rows = result?.getOrNull().orEmpty()
                val before = shown
                if (before != null) {
                    if (rows.isEmpty()) continue
                    shown = (before + order(rows, query, text)).distinctBy(key).also { send(it) }
                } else {
                    first += rows
                    if (waiting == 0 || (due && first.isNotEmpty())) shown = order(first, query, text).distinctBy(key).also { send(it) }
                }
            }
            timer.cancel()
        }

        private fun <T> order(rows: List<T>, query: String, text: (T) -> String): List<T> {
            val wanted = query.trim().lowercase(Locale.ROOT)
            return rows.map { it to similarity(wanted, text(it).lowercase(Locale.ROOT)) }.sortedByDescending { it.second }.map { it.first }
        }

        /** 两段文字有多像，0 到 1；算法和洛雪聚合搜索排序用的一样（编辑距离） */
        internal fun similarity(first: String, second: String): Double {
            if (first.isEmpty() || second.isEmpty()) return 0.0
            val (short, long) = if (first.length <= second.length) first to second else second to first
            val row = IntArray(long.length + 1) { it }
            for (i in 1..short.length) {
                var corner = row[0]
                row[0]++
                for (j in 1..long.length) {
                    val next = minOf(row[j] + 1, row[j - 1] + 1, corner + if (short[i - 1] == long[j - 1]) 0 else 1)
                    corner = row[j]
                    row[j] = next
                }
            }
            return 1.0 - row[long.length].toDouble() / long.length
        }
    }
}
