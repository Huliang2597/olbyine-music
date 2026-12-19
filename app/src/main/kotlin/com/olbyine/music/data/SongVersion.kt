package com.olbyine.music.data

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * 判断两个歌名说的是不是同一个录音。
 * 歌名括号里有的只是补充说明（feat.、主题曲、译名），有的说明是另一个版本（伴奏、现场、混音……），后者不能忽略。
 */
object SongVersion {
    private val brackets = Regex("[(（\\[【]([^)）\\]】]*)[)）\\]】]")
    private val featuring = Regex("^(feat|ft|featuring|with)\\b.*", RegexOption.IGNORE_CASE)

    private val kinds = listOf(
        "伴奏" to Regex("\\binst(rumental)?\\b|off ?vocal|karaoke|カラオケ|minus ?one|伴奏|纯音乐|純音樂|无人声|無人聲|インスト"),
        "现场" to Regex("\\blive\\b|现场|現場|演唱会|演唱會|音乐会|音樂會|ライブ"),
        "不插电" to Regex("\\bacoustic\\b|unplugged|不插电|不插電|アコースティック"),
        "试听" to Regex("\\bdemo\\b|小样|デモ"),
        "翻唱" to Regex("\\bcover(ed)?\\b|翻唱|翻自|カバー"),
        "加速" to Regex("sped ?up|speed ?up|nightcore|加速"),
        "慢速" to Regex("slowed|慢速|降速"),
        "短版" to Regex("\\bshort\\b|tv ?(size|edit|ver)|\\bradio edit\\b|片段|剪辑|短版"),
        "加长" to Regex("\\bextended\\b|加长"),
        "钢琴" to Regex("\\bpiano\\b|钢琴|鋼琴|ピアノ"),
        "清唱" to Regex("a ?cappella|acapella|清唱|无伴奏"),
    )

    // 这些写法指的就是原来那个版本
    private val plain = Regex(
        "\\b(album|original|single|standard|explicit|clean) ?(ver(sion)?|mix|edit)?\\b|\\b(explicit|clean)\\b|\\bremaster(ed)?\\b|原版|原唱|专辑版|專輯版|重制|重製|リマスター",
    )

    // 没列出来、但写明是某个版本的：按括号里的原文区分
    private val other = Regex("\\b(re)?mix(es)?\\b|\\bver(sion)?\\b|\\bedit\\b|\\bbootleg\\b|\\bflip\\b|\\bvip\\b|\\bdj\\b|版$|版本|リミックス|バージョン|混音")

    private fun fold(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT).trim()

    /** 去掉所有括号说明后的歌名 */
    fun bare(title: String): String = OnlineMetadataRepository.normalize(title.replace(brackets, "")).ifBlank { OnlineMetadataRepository.normalize(title) }

    fun of(title: String): Set<String> = brackets.findAll(title).flatMap { match ->
        val note = fold(match.groupValues[1])
        if (note.isBlank() || featuring.matches(note)) return@flatMap emptyList()
        val mix = Regex("\\b(re)?mix\\b|混音|リミックス").containsMatchIn(note) && !plain.containsMatchIn(note)
        val found = kinds.filter { (_, pattern) -> pattern.containsMatchIn(note) }.map { it.first }
        when {
            // 混音要连混音师一起比：A Remix 和 B Remix 不是同一首
            mix -> listOf(OnlineMetadataRepository.normalize(note))
            found.isNotEmpty() -> found
            plain.containsMatchIn(note) -> emptyList()
            other.containsMatchIn(note) -> listOf(OnlineMetadataRepository.normalize(note))
            else -> emptyList()
        }
    }.toSet()

    fun sameVersion(first: String, second: String): Boolean =
        OnlineMetadataRepository.normalize(first) == OnlineMetadataRepository.normalize(second) || of(first) == of(second)

    /** 歌名、版本都对得上，时长也接近（有一边不知道时长就不比） */
    fun sameRecording(firstTitle: String, firstMs: Long, secondTitle: String, secondMs: Long): Boolean {
        if (bare(firstTitle) != bare(secondTitle) || !sameVersion(firstTitle, secondTitle)) return false
        return firstMs <= 0L || secondMs <= 0L || abs(firstMs - secondMs) <= DURATION_TOLERANCE_MS
    }

    private const val DURATION_TOLERANCE_MS = 10_000L
}
