package com.olbyine.music.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsHub(
    private val library: MusicLibraryRepository,
    private val netease: NeteaseClient,
    private val kuwo: KuwoClient,
    private val matcher: OnlineLyricsRepository,
    scope: CoroutineScope,
) {
    private val currentId = MutableStateFlow<String?>(null)
    private val overrides = MutableStateFlow<Map<String, StoredLyrics>>(emptyMap())

    fun setOverride(mediaId: String, lyrics: StoredLyrics) {
        onlineCache.remove(mediaId)
        overrides.value = overrides.value + (mediaId to lyrics)
    }
    private val onlineCache = android.util.LruCache<String, LyricsDocument>(40)

    fun setCurrent(mediaId: String?) {
        currentId.value = mediaId
    }

    val document: StateFlow<LyricsDocument> = combine(currentId, library.lyricsRevision, overrides) { id, revision, picked -> Triple(id, revision, picked[id]) }
        .distinctUntilChanged()
        .mapLatest { (id, _, picked) ->
            if (id != null && picked != null) {
                withContext(Dispatchers.Default) { parse(picked.lyrics, picked.wordLyrics, picked.translationLyrics, picked.romanLyrics, id) }
            } else load(id)
        }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, LyricsDocument.Empty)

    private suspend fun load(id: String?): LyricsDocument {
        if (id == null) return LyricsDocument.Empty
        if (id.startsWith("ncm:")) {
            onlineCache.get(id)?.let { return it }
            val songId = id.removePrefix("ncm:").toLongOrNull() ?: return LyricsDocument.Empty.copy(trackId = id)
            val document = runCatching { netease.lyrics(songId) }.getOrNull()?.let { stored ->
                withContext(Dispatchers.Default) {
                    parse(stored.lyrics, stored.wordLyrics, stored.translationLyrics, stored.romanLyrics, id)
                }
            } ?: LyricsDocument.Empty.copy(trackId = id)
            val resolved = if (document.lines.isEmpty()) {
                matchFallback(runCatching { netease.song(songId)?.toTrack() }.getOrNull(), id) ?: document
            } else {
                document
            }
            return resolved.also { onlineCache.put(id, it) }
        }
        if (id.startsWith("kw:")) {
            onlineCache.get(id)?.let { return it }
            val songId = id.removePrefix("kw:").toLongOrNull() ?: return LyricsDocument.Empty.copy(trackId = id)
            val document = runCatching { kuwo.lyrics(songId) }.getOrNull()?.let { stored ->
                withContext(Dispatchers.Default) {
                    parse(stored.lyrics, stored.wordLyrics, stored.translationLyrics, stored.romanLyrics, id)
                }
            } ?: LyricsDocument.Empty.copy(trackId = id)
            val resolved = if (document.lines.isEmpty()) {
                matchFallback(kuwo.song(songId)?.toTrack() ?: library.streamedTracks.value.firstOrNull { it.id == id }, id) ?: document
            } else {
                document
            }
            return resolved.also { onlineCache.put(id, it) }
        }
        val text = library.lyricsText(id) ?: return LyricsDocument.Empty.copy(trackId = id)
        return withContext(Dispatchers.Default) { parse(text.lines, text.words, text.translation, text.romanization, id) }
    }

    private suspend fun matchFallback(track: Track?, id: String): LyricsDocument? {
        if (track == null) return null
        val result = runCatching { matcher.match(track, includeCandidates = false) }.getOrNull() ?: return null
        val selected = result.selected ?: return null
        val stored = selected.toStoredLyrics()
        val document = withContext(Dispatchers.Default) {
            parse(stored.lyrics, stored.wordLyrics, stored.translationLyrics, stored.romanLyrics, id)
        }
        return document.takeIf { it.lines.isNotEmpty() }
    }

    private fun parse(lines: String?, words: String?, translation: String?, romanization: String?, id: String): LyricsDocument {
        val document = LyricsParser.parseBundle(lines, words, translation, romanization)
        val ttml = listOfNotNull(words, lines).firstOrNull { TTML_ROOT.containsMatchIn(it) }
        return document.copy(rawTtml = ttml, trackId = id)
    }

    companion object {
        private val TTML_ROOT = Regex("<(?:\\w+:)?tt(?:\\s|>)", RegexOption.IGNORE_CASE)
    }
}
