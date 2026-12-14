package com.olbyine.music.data

import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LxPlaylistMatcher(
    private val search: suspend (String, Int) -> List<KuwoSong>,
    private val parallelism: Int = 10,
    private val cachedMatches: Map<LxEntry, KuwoSong> = emptyMap(),
) {
    suspend fun match(
        entries: List<LxEntry>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): List<KuwoSong> = coroutineScope {
        val results = arrayOfNulls<KuwoSong>(entries.size)
        val queries = HashMap<String, Deferred<QueryResult>>()
        val gate = Mutex()
        var next = 0
        var completed = 0
        suspend fun query(text: String): QueryResult {
            val key = text.lowercase(Locale.ROOT).trim()
            val pending = gate.withLock {
                queries.getOrPut(key) {
                    async {
                        repeat(2) { attempt ->
                            try {
                                val songs = search(text, 12)
                                if (songs.isNotEmpty() || attempt == 1) return@async QueryResult(songs, false)
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                if (attempt == 1) return@async QueryResult(emptyList(), true)
                            }
                            delay(150L)
                        }
                        QueryResult(emptyList(), true)
                    }
                }
            }
            return pending.await()
        }
        val workers = List(minOf(parallelism.coerceIn(1, 16), entries.size)) {
            async {
                while (true) {
                    val index = gate.withLock { if (next < entries.size) next++ else -1 }
                    if (index < 0) break
                    val entry = entries[index]
                    val nativeSource = entry.source.lowercase(Locale.ROOT)
                    val direct = entry.songmid.toLongOrNull()?.takeIf { nativeSource in setOf("kw", "wy") && it > 0L }
                    var chosen: KuwoSong? = direct?.let { entry.asSong(it).copy(source = nativeSource) }
                        ?: cachedMatches[entry]?.takeIf { it.isMatched }
                    var successfulSearch = false
                    if (chosen == null) {
                        for (text in queriesFor(entry)) {
                            val response = query(text)
                            successfulSearch = successfulSearch || !response.failed
                            chosen = bestMatch(entry, response.songs)
                            if (chosen != null) break
                        }
                    }
                    results[index] = chosen?.copy(original = entry, matchFailure = "")
                        ?: entry.unmatched(if (successfulSearch) "no_match" else "request_failed")
                    gate.withLock {
                        completed++
                        onProgress(completed, entries.size)
                    }
                }
            }
        }
        workers.awaitAll()
        results.mapIndexed { index, song -> song ?: entries[index].unmatched("no_match") }
    }

    private data class QueryResult(val songs: List<KuwoSong>, val failed: Boolean)

    companion object {
        private val brackets = Regex("[（(\\[].*?[）)\\]]")
        private val separators = Regex("\\s*(?:、|/|&|;|；|,|，|(?i:\\bfeat\\.?\\b)|(?i:\\bft\\.?\\b))\\s*")
        private val nonWords = Regex("[^\\p{L}\\p{N}]")
        private val spaces = Regex("\\s+")
        private val versions = listOf(
            Regex("(?i)\\blive\\b|现场|演唱会"),
            Regex("(?i)instrumental|karaoke|伴奏|纯音乐"),
            Regex("(?i)\\bremix\\b|\\bdj\\b|混音"),
            Regex("(?i)\\bcover\\b|翻唱"),
            Regex("(?i)sped.?up|slowed|加速|慢速"),
        )

        private fun normalize(text: String): String = nonWords.replace(
            Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT), "",
        )

        private fun artists(text: String): List<String> = text.split(separators).map(::normalize).filter(String::isNotBlank)

        fun queriesFor(entry: LxEntry): List<String> {
            val title = entry.name.trim()
            if (title.isBlank()) return emptyList()
            val lead = entry.singer.split(separators).firstOrNull().orEmpty().trim()
            val clean = brackets.replace(title, "").trim()
            return listOf(
                listOf(title, entry.singer.trim()).filter(String::isNotBlank).joinToString(" "),
                listOf(title, lead).filter(String::isNotBlank).joinToString(" "),
                listOf(clean, lead).filter(String::isNotBlank).joinToString(" "),
                title,
            ).map { spaces.replace(it, " ").trim() }.filter(String::isNotBlank).distinctBy { it.lowercase(Locale.ROOT) }
        }

        fun bestMatch(entry: LxEntry, candidates: List<KuwoSong>): KuwoSong? {
            val title = normalize(entry.name)
            if (title.isBlank()) return null
            val clean = normalize(brackets.replace(entry.name, ""))
            val sourceArtists = artists(entry.singer)
            val duration = LxPlaylistParser.intervalToMs(entry.interval)
            return candidates.mapNotNull { song ->
                if (!song.isMatched) return@mapNotNull null
                if (versions.any { it.containsMatchIn(entry.name) != it.containsMatchIn(song.title) }) return@mapNotNull null
                val exact = normalize(song.title) == title
                if (!exact && (clean.isBlank() || normalize(brackets.replace(song.title, "")) != clean)) return@mapNotNull null
                val targetArtists = artists(song.artist)
                val artistMatch = sourceArtists.isEmpty() || sourceArtists.any { a -> targetArtists.any { b -> a == b } }
                if (!artistMatch) return@mapNotNull null
                val gap = if (duration > 0L && song.durationMs > 0L) kotlin.math.abs(song.durationMs - duration) else Long.MAX_VALUE
                if (gap != Long.MAX_VALUE && gap > maxOf(20_000L, duration / 6L)) return@mapNotNull null
                val score = (if (exact) 60 else 40) +
                    (if (normalize(entry.singer) == normalize(song.artist)) 25 else 15) +
                    (if (normalize(entry.albumName).isNotBlank() && normalize(entry.albumName) == normalize(song.album)) 15 else 0) +
                    (if (gap <= 3_000L) 12 else if (gap <= 10_000L) 6 else 0)
                song to score
            }.maxByOrNull { it.second }?.first
        }
    }
}
