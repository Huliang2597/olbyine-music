package com.olbyine.music.playback

import com.olbyine.music.data.LyricLine
import com.olbyine.music.data.LyricsDocument
import org.json.JSONObject

/** 要附在系统媒体信息上的歌词。[mediaId] 用来保证不会挂到下一首歌上，[stamp] 每换一份就不同 */
internal class LockScreenLyricInfo(val mediaId: String, val json: String, val stamp: String)

/**
 * ColorOS 16、17 锁屏岛和锁屏歌词页读的内容：播放器自己的媒体会话里，媒体信息的 lyricInfo 字段，一段 JSON。
 * 系统按播放进度自己滚动，所以一首歌只发一次，不随进度重发。
 * 字段约定见 https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge 的 docs/PLAYER_INTEGRATION.zh-CN.md。
 */
internal object LockScreenLyrics {
    /** 系统媒体信息里的字段名 */
    const val KEY = "lyricInfo"

    /** 连同封面一起跨进程传，太大会整条发不出去。超了先去掉逐字，再去掉翻译 */
    private const val MAX_CHARS = 120_000

    class Song(val mediaId: String, val title: String, val artist: String, val album: String, val durationMs: Long)

    /**
     * 没有能用的歌词时返回空。[offsetMs] 是用户调的歌词提前量：系统只认播放进度，所以要直接算进时间里。
     */
    fun build(song: Song, document: LyricsDocument, offsetMs: Long, translation: Boolean, wordByWord: Boolean, generation: Int, packageName: String): LockScreenLyricInfo? {
        if (!document.isSynchronized) return null
        val plain = StringBuilder()
        val words = StringBuilder()
        val translated = StringBuilder()
        var timedWords = false
        var last = 0L
        for (line in document.lines) {
            val text = line.text.replace('\n', ' ')
            if (text.isBlank()) continue
            // 时间不能倒退，否则系统的列表会乱跳
            val start = (line.startMs - offsetMs).coerceAtLeast(last)
            last = start
            val stamp = "[${clock(start)}]"
            plain.append(stamp).append(text.trim()).append('\n')
            if (wordByWord) {
                words.append(stamp)
                if (line.words.isEmpty()) words.append("<${clock(start)}>").append(text.trim())
                else { timedWords = true; appendWords(words, line, text, start, offsetMs) }
                words.append('\n')
            }
            if (translation) line.translation?.replace('\n', ' ')?.trim()?.takeIf(String::isNotEmpty)?.let {
                translated.append(stamp).append(it).append('\n')
            }
        }
        if (plain.isEmpty()) return null
        var raw = words.takeIf { timedWords }?.toString()
        var other = translated.toString().ifEmpty { null }
        if (plain.length + (raw?.length ?: 0) + (other?.length ?: 0) > MAX_CHARS) raw = null
        if (plain.length + (other?.length ?: 0) > MAX_CHARS) other = null
        if (plain.length > MAX_CHARS) return null
        val json = JSONObject()
            .put("songName", song.title)
            .put("artist", song.artist)
            .put("album", song.album)
            .put("songId", song.mediaId)
            .put("lyricType", 0)
            .put("lyric", plain.toString())
            .putOpt("rawLyric", raw)
            .putOpt("translationLyric", other)
            .put("provider", packageName)
            .put("source", packageName)
            .put("trackKey", "${song.mediaId}|${song.title}|${song.artist}|${song.durationMs / 1000}")
            .put("sessionGeneration", generation)
            .put("noLyric", false)
            .toString()
        return LockScreenLyricInfo(song.mediaId, json, "$generation:${json.length}:${json.hashCode()}")
    }

    /** 每个字前写它开始的时间，最后写这一句唱完的时间。词里常常不带空格，所以空格从整句里补回来 */
    private fun appendWords(out: StringBuilder, line: LyricLine, text: String, lineStart: Long, offsetMs: Long) {
        val starts = ArrayList<Int>(line.words.size)
        val times = ArrayList<Long>(line.words.size)
        var cursor = 0
        var time = lineStart
        var end = lineStart
        for (word in line.words) {
            val token = word.text.replace('\n', ' ').trim()
            if (token.isEmpty()) continue
            val at = text.indexOf(token, cursor)
            if (at < 0) continue
            cursor = at + token.length
            time = (word.startMs - offsetMs).coerceAtLeast(time)
            end = maxOf(end, word.endMs - offsetMs)
            starts += if (starts.isEmpty()) 0 else at
            times += time
        }
        if (starts.isEmpty()) {
            out.append("<${clock(lineStart)}>").append(text.trim())
            return
        }
        for (i in starts.indices) {
            out.append('<').append(clock(times[i])).append('>')
            out.append(text, starts[i], if (i + 1 < starts.size) starts[i + 1] else text.length)
        }
        if (end > times.last()) out.append('<').append(clock(end)).append('>')
    }

    private fun clock(ms: Long): String {
        val value = ms.coerceAtLeast(0L)
        return "%02d:%02d.%03d".format(java.util.Locale.ROOT, value / 60_000, value / 1000 % 60, value % 1000)
    }
}
