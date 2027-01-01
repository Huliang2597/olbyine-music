package com.olbyine.music.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val translation: String? = null,
    val romanization: String? = null,
    val words: List<LyricWord> = emptyList(),
)

fun mergeSimultaneousLines(lines: List<LyricLine>, toleranceMs: Long = 80L): List<LyricLine> {
    if (lines.size < 2) return lines
    val out = ArrayList<LyricLine>(lines.size)
    var index = 0
    while (index < lines.size) {
        val first = lines[index]
        var merged = first
        var cursor = index + 1
        while (cursor < lines.size) {
            val next = lines[cursor]
            if (next.startMs - first.startMs > toleranceMs) break
            merged = LyricLine(
                startMs = minOf(merged.startMs, next.startMs),
                endMs = maxOf(merged.endMs, next.endMs),
                text = merged.text + "\n" + next.text,
                translation = listOfNotNull(merged.translation, next.translation).joinToString("\n").ifBlank { null },
                romanization = listOfNotNull(merged.romanization, next.romanization).joinToString(" ").ifBlank { null },
                words = merged.words + next.words,
            )
            cursor++
        }
        out += merged
        index = cursor
    }
    return out
}

data class LyricsDocument(
    val lines: List<LyricLine>,
    val isSynchronized: Boolean = true,
    val rawTtml: String? = null,
    val trackId: String? = null,
) {
    fun lineIndexAt(positionMs: Long): Int {
        if (!isSynchronized || lines.isEmpty() || positionMs < lines.first().startMs) return -1
        var low = 0
        var high = lines.lastIndex
        var answer = 0
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (lines[middle].startMs <= positionMs) {
                answer = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return answer
    }

    companion object {
        val Empty = LyricsDocument(emptyList(), isSynchronized = false)
    }
}

object LyricsParser {
    private val lrcTimestamp = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]" )
    private val inlineTimestamp = Regex("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>")
    private val yrcLine = Regex("^\\[(\\d+),(\\d+)](.*)$")
    private val yrcWord = Regex("\\((\\d+),(\\d+)(?:,\\d+)?\\)((?:(?!\\(\\d+,\\d+(?:,\\d+)?\\)).)*)")
    /** QQ 音乐 QRC：文字在前、时间在后，例如 Riding (13540,2900)high(16440,1230) */
    private val qrcWord = Regex("((?:(?!\\(\\d+,\\d+\\)).)*)\\((\\d+),(\\d+)\\)")
    /** 酷狗 KRC：<相对行首的偏移,时长,0>文字 */
    private val krcWord = Regex("<(\\d+),(\\d+),\\d+>((?:(?!<\\d+,\\d+,\\d+>).)*)")
    private val krcLead = Regex("^<\\d+,\\d+,\\d+>")
    private val yrcLead = Regex("^\\(\\d+,\\d+(?:,\\d+)?\\)")
    private val strayWordTag = Regex("<-?\\d+,-?\\d+(?:,-?\\d+)?>")
    private val strayStamp = Regex("[\\[<]\\d{1,3}:\\d{1,2}(?:[.:,]\\d{1,6})?(?:[.:,]\\d{1,6})?[\\]>]")
    private val longStamp = Regex("([\\[<])\\s*(?:(\\d{1,2}):)?(\\d{1,3}):(\\d{1,2})([.,])(\\d{1,9})\\s*([\\]>])")
    private val qrcContent = Regex("<Lyric_1\\b[^>]*\\bLyricContent=([\"'])([\\s\\S]*?)\\1\\s*/?\\s*>", RegexOption.IGNORE_CASE)
    private const val REPEAT_MERGE_WINDOW_MS = 6_000L
    private val htmlTag = Regex("<[^>]+>")

    private val TIMESTAMP_TAG = Regex("""\[\d{1,3}:\d{1,2}""")
    private val QUOTED_TEXT = Regex(""""((?:[^"\\]|\\.)*)"""")

    private val CREDIT_WORDS = listOf(
        "作词", "作曲", "编曲", "制作人", "混音", "母带", "词：", "曲：", "词:", "曲:",
        "Lyricist", "Composer", "Arranger", "Producer",
    )

    fun sanitize(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return raw
        if (!looksJsonText(text)) {
            if (!text.contains('{')) return raw
            val stripped = stripJsonBlobs(text)
            if (stripped != text) {
                if (stripped.isNotBlank()) return stripped
                return salvageTimed(text)
            }
            return raw
        }
        val stripped = stripJsonBlobs(text)
        if (stripped != text && stripped.isNotBlank() && !looksJsonText(stripped)) return stripped
        val quoted = QUOTED_TEXT.findAll(text).map { unescapeJson(it.groupValues[1]) }.toList()
        val lyricsOnly = quoted.filterNot(::isCreditLine)
        val withTime = lyricsOnly.filter { TIMESTAMP_TAG.containsMatchIn(it) }
        if (withTime.isNotEmpty()) return withTime.joinToString("\n")
        val payload = lyricsOnly.firstOrNull { it.length > 20 && !it.startsWith("http") && !TIMESTAMP_TAG.containsMatchIn(it) }
        return payload ?: salvageTimed(text)
    }

    private fun salvageTimed(text: String): String {
        if (!TIMESTAMP_TAG.containsMatchIn(text)) return ""
        return text.lineSequence()
            .filter { TIMESTAMP_TAG.containsMatchIn(it) }
            .joinToString("\n")
    }

    private fun looksJsonText(text: String): Boolean {
        val head = text.first()
        if (head == '{') return true
        if (head != '[') return false
        val next = text.drop(1).trimStart().firstOrNull() ?: return false
        return next == '{' || next == '"'
    }

    private fun isCreditLine(value: String): Boolean =
        CREDIT_WORDS.any { word -> value.contains(word, ignoreCase = true) }

    private fun unescapeJson(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val current = value[index]
            if (current != '\\' || index == value.length - 1) {
                out.append(current)
                index += 1
                continue
            }
            when (val next = value[index + 1]) {
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'u' -> {
                    val hex = value.substring(index + 2, minOf(index + 6, value.length))
                    val code = hex.toIntOrNull(16)
                    if (code != null && hex.length == 4) {
                        out.append(code.toChar())
                        index += 6
                        continue
                    }
                    out.append(next)
                }
                else -> out.append(next)
            }
            index += 2
        }
        return out.toString()
    }

    private fun stripJsonBlobs(text: String): String {
        val out = StringBuilder()
        var index = 0
        while (index < text.length) {
            val current = text[index]
            if (current == '{' || current == '[') {
                val end = matchingBracket(text, index)
                if (end > index) {
                    val slice = text.substring(index, end + 1)
                    val closing = if (current == '{') '}' else ']'
                    val structured = slice.length > 2 && slice.last() == closing && slice.contains('"')
                    if (structured) {
                        index = end + 1
                        continue
                    }
                }
            }
            out.append(current)
            index += 1
        }
        return out.toString().lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString("\n")
    }

    private fun matchingBracket(text: String, start: Int): Int {
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until text.length) {
            val current = text[index]
            if (quoted) {
                when {
                    escaped -> escaped = false
                    current == '\\' -> escaped = true
                    current == '"' -> quoted = false
                }
                continue
            }
            when (current) {
                '"' -> quoted = true
                '{', '[' -> depth += 1
                '}', ']' -> {
                    depth -= 1
                    if (depth == 0) return index
                }
            }
        }
        return -1
    }

    fun parse(raw: String): LyricsDocument {
        if (raw.isBlank()) return LyricsDocument.Empty
        val cleaned = sanitize(raw)
        if (cleaned.isBlank()) return LyricsDocument.Empty
        val normalized = normalizeTimedSource(cleaned)
        val parsed = if (normalized.contains("<tt", ignoreCase = true) ||
            normalized.contains("<p ", ignoreCase = true)
        ) {
            parseTtml(normalized)
        } else {
            parseTimedText(normalized)
        }
        if (parsed.isNotEmpty()) return LyricsDocument(finalizeLines(parsed))
        if (normalized.contains("<tt", ignoreCase = true)) return LyricsDocument.Empty
        val plainLines = normalized.lineSequence()
            .map { it.trim() }
            .filter(String::isNotEmpty)
            .filterNot { it.matches(Regex("^\\[[a-z][a-z0-9_-]*:.*]$", RegexOption.IGNORE_CASE)) }
            .map { decodeEntities(it.replace(strayStamp, "").replace(htmlTag, "")).trim() }
            .filter(String::isNotEmpty)
            .map { LyricLine(startMs = 0L, endMs = 0L, text = it) }
            .toList()
        return if (plainLines.isEmpty()) LyricsDocument.Empty
        else LyricsDocument(plainLines, isSynchronized = false)
    }

    fun parseBundle(
        lineLyrics: String?,
        wordLyrics: String?,
        translationLyrics: String?,
        romanLyrics: String?,
    ): LyricsDocument {
        val wordDocument = wordLyrics?.takeIf(String::isNotBlank)?.let(::parse)
        val lineDocument = lineLyrics?.takeIf(String::isNotBlank)?.let(::parse)
        val primary = wordDocument?.takeIf { it.isSynchronized && it.lines.any { line -> line.words.isNotEmpty() } }
            ?: lineDocument?.takeIf { it.lines.isNotEmpty() }
            ?: wordDocument?.takeIf { it.lines.isNotEmpty() }
            ?: return LyricsDocument.Empty
        if (!primary.isSynchronized) return primary

        val translations = translationLyrics?.takeIf(String::isNotBlank)?.let(::parse)
        val romanizations = romanLyrics?.takeIf(String::isNotBlank)?.let(::parse)
        val merged = primary.lines.map { line ->
            line.copy(
                translation = line.translation
                    ?: translations?.nearestText(line.startMs),
                romanization = line.romanization
                    ?: romanizations?.nearestText(line.startMs),
            )
        }
        return LyricsDocument(merged, isSynchronized = true)
    }

    private fun LyricsDocument.nearestText(positionMs: Long): String? {
        if (!isSynchronized || lines.isEmpty()) return null
        var low = 0
        var high = lines.lastIndex
        while (low <= high) {
            val middle = (low + high) ushr 1
            when {
                lines[middle].startMs < positionMs -> low = middle + 1
                lines[middle].startMs > positionMs -> high = middle - 1
                else -> return lines[middle].text
            }
        }
        return listOfNotNull(lines.getOrNull(high), lines.getOrNull(low))
            .minByOrNull { kotlin.math.abs(it.startMs - positionMs) }
            ?.takeIf { kotlin.math.abs(it.startMs - positionMs) <= AUXILIARY_TIME_TOLERANCE_MS }
            ?.text
    }

    /**
     * 把各家写法统一成解析器认识的样子：取出 QRC 外面那层 XML；整份歌词只有一行、换行写成了字面 \n 的还原成换行；
     * 带小时（[00:00:13.54]）、小数点写成逗号、小数超过三位的时间标签改成 [mm:ss.xxx]。
     */
    private fun normalizeTimedSource(raw: String): String {
        val content = qrcContent.find(raw)?.let { decodeEntities(it.groupValues[2]) } ?: raw
        var text = content.replace("\r\n", "\n").replace('\r', '\n').replace('\u2028', '\n').replace("\u0000", "")
        if (text.contains("<tt", ignoreCase = true)) return text.trim()
        if ('\n' !in text.trim() && text.contains("\\n")) text = text.replace("\\r", "").replace("\\n", "\n")
        return longStamp.replace(text) { match ->
            val (open, hours, minutes, seconds, separator, fraction, close) = match.destructured
            if (hours.isEmpty() && separator == "." && fraction.length <= 3 && ' ' !in match.value) match.value
            else open + ((hours.toIntOrNull() ?: 0) * 60 + minutes.toInt()).toString().padStart(2, '0') +
                ":" + seconds + "." + fraction.take(3) + close
        }.trim()
    }

    /** 行内的 QRC / KRC / YRC 逐字时间；认不出来时返回空列表 */
    private fun nativeWords(body: String, lineStart: Long, offset: Long): List<LyricWord> {
        fun word(text: String, start: Long, duration: String) =
            LyricWord(decodeEntities(text), start, start + duration.toLong().coerceAtLeast(1L))
        val words = when {
            krcLead.containsMatchIn(body) -> krcWord.findAll(body).map {
                word(it.groupValues[3], lineStart + it.groupValues[1].toLong(), it.groupValues[2])
            }
            yrcLead.containsMatchIn(body) -> yrcWord.findAll(body).map {
                word(it.groupValues[3], it.groupValues[1].toLong() + offset, it.groupValues[2])
            }
            else -> qrcWord.findAll(body).map {
                word(it.groupValues[1], it.groupValues[2].toLong() + offset, it.groupValues[3])
            }
        }
        return words.filter { it.text.isNotEmpty() }.toList()
    }

    private fun parseTimedText(raw: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        val globalOffset = Regex("(?im)^\\[offset:([+-]?\\d+)]\\s*$")
            .find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        raw.lineSequence().forEach { original ->
            val line = original.trim()
            if (line.isEmpty()) return@forEach
            Regex("^\\[offset:([+-]?\\d+)]$", RegexOption.IGNORE_CASE).matchEntire(line)?.let {
                return@forEach
            }
            yrcLine.matchEntire(line)?.let { match ->
                val start = match.groupValues[1].toLong() + globalOffset
                val duration = match.groupValues[2].toLong().coerceAtLeast(1L)
                val body = match.groupValues[3]
                val words = nativeWords(body, start, globalOffset)
                val text = if (words.isNotEmpty()) words.joinToString("") { it.text }
                    else decodeEntities(body.replace(yrcWord, "").replace(strayWordTag, ""))
                if (text.isNotBlank()) result += LyricLine(start, start + duration, text, words = words)
                return@forEach
            }

            // 只有行首连着的时间标签才是行时间（[00:01][00:05]歌词 这种一行多用）；
            // 夹在歌词中间的 [mm:ss.xx] 是逐字时间（[00:13.86]If [00:14.37]I …），按 <mm:ss.xx> 一样处理
            val stamps = mutableListOf<MatchResult>()
            var cursor = 0
            while (true) {
                while (cursor < line.length && line[cursor].isWhitespace()) cursor++
                val stamp = lrcTimestamp.matchAt(line, cursor) ?: break
                stamps += stamp
                cursor = stamp.range.last + 1
            }
            if (stamps.isEmpty()) return@forEach
            var body = line.substring(cursor).trim()
            if (stamps.size == 1 && lrcTimestamp.containsMatchIn(body)) {
                val lead = stamps.first().value.removeSurrounding("[", "]")
                body = "<$lead>" + body.replace(lrcTimestamp) { "<" + it.value.removeSurrounding("[", "]") + ">" }
            }
            // 行时间是 [mm:ss.xx]、逐字时间却还是 QRC / KRC 原样写法的混合歌词
            if (!inlineTimestamp.containsMatchIn(body) && (qrcWord.containsMatchIn(body) || krcLead.containsMatchIn(body) || yrcLead.containsMatchIn(body))) {
                val stamp = stamps.first()
                val start = timestamp(stamp.groupValues[1], stamp.groupValues[2], stamp.groupValues[3]) + globalOffset
                var words = nativeWords(body, start, globalOffset)
                // 逐字时间比行时间早出一大截，说明记的是相对行首的偏移
                val first = words.firstOrNull()?.startMs ?: 0L
                if (!krcLead.containsMatchIn(body) && first < start - 1_000L) {
                    words = words.map { it.copy(startMs = it.startMs + start, endMs = it.endMs + start) }
                }
                if (words.any { it.text.isNotBlank() }) {
                    result += LyricLine(start, words.last().endMs, words.joinToString("") { it.text }, words = words)
                    return@forEach
                }
            }
            body = body.replace(strayWordTag, "")
            val inlineMatches = inlineTimestamp.findAll(body).toList()
            stamps.forEach { stamp ->
                val start = timestamp(stamp.groupValues[1], stamp.groupValues[2], stamp.groupValues[3]) + globalOffset
                val words = if (inlineMatches.isEmpty()) emptyList() else {
                    inlineMatches.mapIndexedNotNull { index, wordStamp ->
                        val wordStart = timestamp(
                            wordStamp.groupValues[1],
                            wordStamp.groupValues[2],
                            wordStamp.groupValues[3],
                        ) + globalOffset
                        val textStart = wordStamp.range.last + 1
                        val textEnd = inlineMatches.getOrNull(index + 1)?.range?.first ?: body.length
                        val wordText = decodeEntities(body.substring(textStart, textEnd))
                        val nextTimestamp = inlineMatches.getOrNull(index + 1)?.let { next ->
                            timestamp(next.groupValues[1], next.groupValues[2], next.groupValues[3]) + globalOffset
                        }
                        val wordEnd = nextTimestamp?.takeIf { it > wordStart } ?: (wordStart + 1L)
                        if (wordText.isEmpty()) null else LyricWord(wordText, wordStart, wordEnd)
                    }
                }
                val text = if (words.isNotEmpty()) words.joinToString("") { it.text }
                    else decodeEntities(body.replace(inlineTimestamp, "")).trim()
                if (text.isNotEmpty()) result += LyricLine(start, start + 1L, text, words = words)
            }
        }
        return normalizeLines(result)
    }

    private fun normalizeLines(lines: List<LyricLine>): List<LyricLine> =
        clampLineWindows(mergeRepeatedLines(lines))

    private fun mergeRepeatedLines(lines: List<LyricLine>): List<LyricLine> {
        if (lines.size < 2) return lines
        val out = ArrayList<LyricLine>(lines.size)
        lines.sortedBy { it.startMs }.forEach { line ->
            val last = out.lastOrNull()
            val repeated = last != null &&
                last.text == line.text &&
                line.startMs - last.startMs <= REPEAT_MERGE_WINDOW_MS
            if (repeated) out[out.lastIndex] = last.copy(endMs = maxOf(last.endMs, line.endMs)) else out += line
        }
        return out
    }

    private fun clampLineWindows(lines: List<LyricLine>): List<LyricLine> {
        val out = lines.toMutableList()
        for (index in out.indices) {
            val line = out[index]
            // 同一时刻的下一行通常是翻译（原文、翻译分两段写的 LRC），要跳过去找真正的下一行
            val next = (index + 1 until out.size).firstOrNull { out[it].startMs > line.startMs }?.let { out[it].startMs }
                // 最后一句后面没有行可参照，收在最后一个字唱完的时候，否则整句会被压成 1 毫秒
                ?: line.words.lastOrNull()?.let { last -> maxOf(line.endMs, if (last.endMs > last.startMs + 1L) last.endMs else last.startMs + 1_500L) }
                ?: continue
            out[index] = line.copy(endMs = next)
        }
        for (index in out.indices) {
            val line = out[index]
            if (line.words.isEmpty()) continue
            val clipped = line.words.map { word ->
                val start = word.startMs.coerceIn(line.startMs, maxOf(line.startMs, line.endMs - 1L))
                val end = word.endMs.coerceIn(start + 1L, maxOf(start + 1L, line.endMs))
                if (start != word.startMs || end != word.endMs) word.copy(startMs = start, endMs = end) else word
            }
            if (clipped != line.words) out[index] = line.copy(words = clipped)
        }
        return out
    }

    private fun parseTtml(raw: String): List<LyricLine> {
        if (raw.contains("<!DOCTYPE", ignoreCase = true) || raw.contains("<!ENTITY", ignoreCase = true)) {
            return emptyList()
        }
        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                runCatching { isXIncludeAware = false }
                listOf(
                    "http://apache.org/xml/features/disallow-doctype-decl" to true,
                    "http://xml.org/sax/features/external-general-entities" to false,
                    "http://xml.org/sax/features/external-parameter-entities" to false,
                    "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
                ).forEach { (feature, enabled) -> runCatching { setFeature(feature, enabled) } }
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(raw)))
        }.getOrNull() ?: return emptyList()

        val root = document.documentElement ?: return emptyList()
        if (root.localTag() != "tt") return emptyList()
        val mode = root.attributeLocal("timing")?.lowercase(Locale.ROOT)
        val auxiliary = parseTtmlAuxiliary(root)
        val lines = mutableListOf<LyricLine>()

        fun visit(element: Element, inheritedStart: Long?, inheritedEnd: Long?, instrumental: Boolean) {
            val local = element.localTag()
            val start = element.timeAttribute("begin") ?: element.timeAttribute("start") ?: inheritedStart
            val end = element.timeAttribute("end")
                ?: element.timeAttribute("dur")?.let { duration -> (start ?: 0L) + duration }
                ?: inheritedEnd
            val part = element.attributeLocal("song-part")?.lowercase(Locale.ROOT)
            val scopedInstrumental = instrumental || part == "instrumental"

            if (local == "p") {
                if (!scopedInstrumental) {
                    parseTtmlParagraph(element, start, end, mode, auxiliary)?.let(lines::add)
                }
                return
            }
            element.childElements().forEach { child ->
                visit(child, start, end, scopedInstrumental)
            }
        }

        root.childElements().firstOrNull { it.localTag() == "body" }?.let { body ->
            visit(body, body.timeAttribute("begin"), body.timeAttribute("end"), false)
        }
        return lines
    }

    private fun parseTtmlParagraph(
        paragraph: Element,
        inheritedStart: Long?,
        inheritedEnd: Long?,
        rootMode: String?,
        auxiliary: TtmlAuxiliary,
    ): LyricLine? {
        val explicitStart = paragraph.timeAttribute("begin") ?: paragraph.timeAttribute("start") ?: inheritedStart
        val explicitEnd = paragraph.timeAttribute("end")
            ?: paragraph.timeAttribute("dur")?.let { (explicitStart ?: 0L) + it }
            ?: inheritedEnd
        val wordMode = rootMode == "word" || (rootMode != "line" && paragraph.hasTimedSpan())
        val content = parseTtmlContent(paragraph, wordMode, explicitStart, explicitEnd)
        val words = content.words
            .filter { it.text.isNotEmpty() }
            .sortedBy(LyricWord::startMs)
        val text = normalizeTtmlText(content.text.toString())
            .ifBlank { normalizeTtmlText(words.joinToString("") { it.text }) }
        if (text.isBlank()) return null

        val firstWordStart = words.firstOrNull()?.startMs
        val start = when {
            explicitStart != null && (explicitEnd == null || firstWordStart == null || explicitEnd >= firstWordStart) -> explicitStart
            firstWordStart != null -> firstWordStart
            else -> return null
        }
        val end = (explicitEnd ?: words.lastOrNull()?.endMs ?: (start + 5_000L))
            .coerceAtLeast(start + 1L)
        val key = paragraph.attributeLocal("key")
        val inlineTranslation = content.translations.map(::normalizeTtmlText).filter(String::isNotBlank)
            .distinct().joinToString("\n").ifBlank { null }
        val inlineRomanization = content.romanizations.map(::normalizeTtmlText).filter(String::isNotBlank)
            .distinct().joinToString(" ").ifBlank { null }
        return LyricLine(
            startMs = start,
            endMs = end,
            text = text,
            translation = inlineTranslation ?: key?.let(auxiliary.translations::get),
            romanization = inlineRomanization ?: key?.let(auxiliary.romanizations::get),
            words = if (wordMode) words else emptyList(),
        )
    }

    private fun parseTtmlContent(
        parent: Element,
        wordMode: Boolean,
        inheritedStart: Long?,
        inheritedEnd: Long?,
    ): TtmlContent {
        val output = TtmlContent()
        val nodes = parent.childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            when (node.nodeType) {
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                    val text = normalizeTtmlNodeText(node.nodeValue.orEmpty())
                    output.text.append(text)
                    if (wordMode && text.isNotEmpty() && text.isBlank() && output.words.isNotEmpty()) {
                        val last = output.words.last()
                        if (!last.text.endsWith(" ")) output.words[output.words.lastIndex] = last.copy(text = last.text + " ")
                    }
                }
                Node.ELEMENT_NODE -> {
                    val element = node as Element
                    val role = element.attributeLocal("role")?.lowercase(Locale.ROOT).orEmpty()
                    when {
                        role.contains("translation") -> {
                            normalizeTtmlText(element.textContent.orEmpty()).takeIf(String::isNotBlank)
                                ?.let(output.translations::add)
                        }
                        role.contains("roman") || role.contains("transliteration") -> {
                            normalizeTtmlText(element.textContent.orEmpty()).takeIf(String::isNotBlank)
                                ?.let(output.romanizations::add)
                        }
                        role == "x-bg" || role.endsWith(":x-bg") -> Unit
                        else -> {
                            val start = element.timeAttribute("begin") ?: inheritedStart
                            val ownEnd = element.timeAttribute("end")
                                ?: element.timeAttribute("dur")?.let { (start ?: 0L) + it }
                            val end = ownEnd ?: inheritedEnd
                            val nested = parseTtmlContent(element, wordMode, start, end)
                            output.text.append(nested.text)
                            output.translations += nested.translations
                            output.romanizations += nested.romanizations
                            val hasOwnTiming = element.hasAttributeLocal("begin") ||
                                element.hasAttributeLocal("end") || element.hasAttributeLocal("dur")
                            val nestedText = normalizeTtmlText(nested.text.toString())
                            if (wordMode && element.localTag() == "span" && hasOwnTiming &&
                                start != null && nestedText.isNotBlank()
                            ) {
                                output.words += LyricWord(nestedText, start, ownEnd?.coerceAtLeast(start + 1L) ?: start + 1L)
                            } else {
                                output.words += nested.words
                            }
                        }
                    }
                }
            }
        }
        return output
    }

    private fun parseTtmlAuxiliary(root: Element): TtmlAuxiliary {
        val translations = mutableMapOf<String, RankedText>()
        val romanizations = mutableMapOf<String, RankedText>()
        root.descendantElements().forEach { track ->
            val kind = track.localTag()
            if (kind != "translation" && kind != "transliteration") return@forEach
            val languageRank = if (kind == "translation") translationRank(track.attributeLocal("lang")) else 0
            track.descendantElements().filter { it.localTag() == "text" }.forEach textLoop@ { textElement ->
                val key = textElement.attributeLocal("for") ?: return@textLoop
                val value = normalizeTtmlText(textElement.textContent.orEmpty())
                if (value.isBlank()) return@textLoop
                val target = if (kind == "translation") translations else romanizations
                val current = target[key]
                if (current == null || languageRank < current.rank) target[key] = RankedText(languageRank, value)
            }
        }
        return TtmlAuxiliary(
            translations = translations.mapValues { it.value.text },
            romanizations = romanizations.mapValues { it.value.text },
        )
    }

    private fun translationRank(language: String?): Int = when {
        language == null -> 3
        language.lowercase(Locale.ROOT).matches(Regex("zh-(?:hans|cn|sg).*")) -> 0
        language.lowercase(Locale.ROOT) == "zh" -> 1
        language.lowercase(Locale.ROOT).startsWith("zh-") -> 2
        else -> 4
    }

    private fun Element.hasTimedSpan(): Boolean = descendantElements().any { element ->
        element.localTag() == "span" &&
            element.attributeLocal("role")?.lowercase(Locale.ROOT).orEmpty().let { role ->
                !role.contains("translation") && !role.contains("roman") && role != "x-bg"
            } && (element.hasAttributeLocal("begin") || element.hasAttributeLocal("end") ||
                element.hasAttributeLocal("dur"))
    }

    private fun Element.timeAttribute(name: String): Long? = attributeLocal(name)?.let(::parseTtmlTimeOrNull)

    private fun Element.hasAttributeLocal(name: String): Boolean = attributeLocal(name) != null

    private fun Element.attributeLocal(name: String): String? {
        val attributes = attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            val local = (attribute.localName ?: attribute.nodeName.substringAfter(':')).lowercase(Locale.ROOT)
            if (local == name.lowercase(Locale.ROOT)) return attribute.nodeValue
        }
        return null
    }

    private fun Element.localTag(): String = (localName ?: tagName.substringAfter(':')).lowercase(Locale.ROOT)

    private fun Element.childElements(): List<Element> = buildList {
        val nodes = childNodes
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            if (node.nodeType == Node.ELEMENT_NODE) add(node as Element)
        }
    }

    private fun Element.descendantElements(): List<Element> = buildList {
        childElements().forEach { child ->
            add(child)
            addAll(child.descendantElements())
        }
    }

    private fun normalizeTtmlNodeText(value: String): String = when {
        value.isEmpty() -> ""
        value.isBlank() -> if (value.any { it == '\n' || it == '\r' || it == '\t' }) "" else " "
        else -> value.replace(Regex("\\s+"), " ")
    }

    private fun normalizeTtmlText(value: String): String = value.replace(Regex("\\s+"), " ").trim()

    private fun finalizeLines(input: List<LyricLine>): List<LyricLine> {
        if (input.isEmpty()) return emptyList()
        val grouped = input.sortedBy(LyricLine::startMs).groupBy(LyricLine::startMs)
        val merged = grouped.entries.sortedBy { it.key }.map { (_, sameTime) ->
            val primary = sameTime.firstOrNull { it.words.isNotEmpty() } ?: sameTime.first()
            val translation = primary.translation
                ?: sameTime.firstOrNull { it !== primary && it.text != primary.text }?.text
            primary.copy(translation = translation)
        }
        return merged.mapIndexed { index, line ->
            val nextStart = merged.getOrNull(index + 1)?.startMs
            val end = when {
                line.endMs > line.startMs + 1L -> line.endMs
                    .let { explicit -> if (nextStart == null) explicit else minOf(explicit, nextStart) }
                    .coerceAtLeast(line.startMs + 1L)
                nextStart != null -> maxOf(line.startMs + 1L, nextStart)
                else -> line.startMs + 5_000L
            }
            val finalizedWords = line.words.mapIndexed { wordIndex, word ->
                val wordEnd = when {
                    word.endMs > word.startMs + 1L -> word.endMs
                    line.words.getOrNull(wordIndex + 1) != null -> line.words[wordIndex + 1].startMs
                    else -> end
                }
                word.copy(endMs = wordEnd.coerceIn(word.startMs + 1L, maxOf(word.startMs + 1L, end)))
            }
            line.copy(endMs = end, words = finalizedWords)
        }
    }

    private fun timestamp(minutes: String, seconds: String, fraction: String): Long {
        val fractionMs = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100L
            2 -> fraction.toLong() * 10L
            else -> fraction.take(3).padEnd(3, '0').toLong()
        }
        return minutes.toLong() * 60_000L + seconds.toLong() * 1_000L + fractionMs
    }

    private fun parseTtmlTimeOrNull(value: String): Long? {
        val text = value.trim()
        if (text.isEmpty()) return null
        if (text.endsWith("ms", ignoreCase = true)) {
            return text.dropLast(2).toDoubleOrNull()?.takeIf(Double::isFinite)?.coerceAtLeast(0.0)?.toLong()
        }
        if (text.endsWith("s", ignoreCase = true)) {
            return text.dropLast(1).toDoubleOrNull()?.takeIf(Double::isFinite)
                ?.let { (it.coerceAtLeast(0.0) * 1_000.0).toLong() }
        }
        if (text.endsWith("m", ignoreCase = true)) {
            return text.dropLast(1).toDoubleOrNull()?.takeIf(Double::isFinite)
                ?.let { (it.coerceAtLeast(0.0) * 60_000.0).toLong() }
        }
        if (text.endsWith("h", ignoreCase = true)) {
            return text.dropLast(1).toDoubleOrNull()?.takeIf(Double::isFinite)
                ?.let { (it.coerceAtLeast(0.0) * 3_600_000.0).toLong() }
        }
        val parts = text.split(':')
        return when (parts.size) {
            3 -> {
                val hours = parts[0].toDoubleOrNull() ?: return null
                val minutes = parts[1].toDoubleOrNull() ?: return null
                val seconds = parts[2].toDoubleOrNull() ?: return null
                ((hours * 3_600_000.0) + (minutes * 60_000.0) + (seconds * 1_000.0))
                    .takeIf(Double::isFinite)?.coerceAtLeast(0.0)?.toLong()
            }
            2 -> {
                val minutes = parts[0].toDoubleOrNull() ?: return null
                val seconds = parts[1].toDoubleOrNull() ?: return null
                ((minutes * 60_000.0) + (seconds * 1_000.0))
                    .takeIf(Double::isFinite)?.coerceAtLeast(0.0)?.toLong()
            }
            1 -> text.toDoubleOrNull()?.takeIf(Double::isFinite)
                ?.let { (it.coerceAtLeast(0.0) * 1_000.0).toLong() }
            else -> null
        }
    }

    private fun decodeEntities(value: String): String = value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")

    private data class TtmlContent(
        val text: StringBuilder = StringBuilder(),
        val words: MutableList<LyricWord> = mutableListOf(),
        val translations: MutableList<String> = mutableListOf(),
        val romanizations: MutableList<String> = mutableListOf(),
    )

    private data class TtmlAuxiliary(
        val translations: Map<String, String>,
        val romanizations: Map<String, String>,
    )

    private data class RankedText(val rank: Int, val text: String)

    private const val AUXILIARY_TIME_TOLERANCE_MS = 750L
}
