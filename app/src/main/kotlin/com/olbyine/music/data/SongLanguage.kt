package com.olbyine.music.data

/**
 * 判断一首歌唱的是什么语言。最准的是网易云百科里标的语种（见 NeteaseClient.songLanguages），
 * 还没读到时按歌词、歌名和网易云给歌曲打的标记先猜。
 */
internal object SongLanguage {
    const val MANDARIN = "国语"
    const val CANTONESE = "粤语"
    const val ENGLISH = "英语"
    const val JAPANESE = "日语"
    const val KOREAN = "韩语"
    const val RUSSIAN = "俄语"
    const val INSTRUMENTAL = "纯音乐"
    const val OTHER = "其他"

    /** 网易云歌曲 mark 里的两位：纯音乐；带中文翻译，也就是唱的不是中文 */
    private const val MARK_INSTRUMENTAL = 1L shl 17
    private const val MARK_TRANSLATED = 1L shl 18

    /** 猜到什么程度：CERTAIN 不用再核对，CHINESE 只差分国语粤语，FOREIGN 肯定不是中文，OPEN 说不准 */
    enum class Sure { CERTAIN, CHINESE, FOREIGN, OPEN }

    data class Guess(val name: String, val sure: Sure) {
        /** 核对之后有没有可能变成这个语种 */
        fun couldBe(language: String): Boolean = when (sure) {
            Sure.CERTAIN -> name == language
            Sure.CHINESE -> language == MANDARIN || language == CANTONESE
            Sure.FOREIGN -> language != MANDARIN && language != CANTONESE
            Sure.OPEN -> true
        }
    }

    /** 百科里可能标了好几种（「韩语、英语」），夹几句英文的歌按另一种算 */
    fun pick(marked: List<String>): String? {
        val names = marked.mapNotNull(::normalize)
        return names.firstOrNull { it != ENGLISH } ?: names.firstOrNull()
    }

    private fun normalize(raw: String): String? = when (val name = raw.trim()) {
        "", "null", "未知" -> null
        "华语", "中文", "普通话", "汉语", "國語" -> MANDARIN
        "粵語", "广东话" -> CANTONESE
        "日文" -> JAPANESE
        "韩文", "朝鲜语" -> KOREAN
        "英文" -> ENGLISH
        "无语种", "器乐", "轻音乐" -> INSTRUMENTAL
        "其它", "小语种" -> OTHER
        else -> name
    }

    /** [mark] 是网易云的歌曲标记，不知道时传 0。 */
    fun guess(title: String, artists: List<String>, lyrics: String = "", mark: Long = 0L, instrumental: Boolean = false): Guess {
        if (instrumental || mark and MARK_INSTRUMENTAL != 0L) return Guess(INSTRUMENTAL, Sure.CERTAIN)
        version(title)?.let { return Guess(it, Sure.CERTAIN) }
        return fromLyrics(lyrics) ?: fromTitle(title, artists, mark)
    }

    private val brackets = Regex("""[(（\[【]([^)）\]】]*)[)）\]】]""")
    private val versions = listOf(
        CANTONESE to Regex("""粤语|粵語|广东话|cantonese""", RegexOption.IGNORE_CASE),
        MANDARIN to Regex("""国语|國語|普通话|中文版|华语版|mandarin|chinese ver""", RegexOption.IGNORE_CASE),
        JAPANESE to Regex("""日语|日文|japanese ver""", RegexOption.IGNORE_CASE),
        KOREAN to Regex("""韩语|韩文|korean ver""", RegexOption.IGNORE_CASE),
        ENGLISH to Regex("""英语|英文|english ver""", RegexOption.IGNORE_CASE),
        INSTRUMENTAL to Regex("""伴奏|纯音乐|instrumental|karaoke|off vocal""", RegexOption.IGNORE_CASE),
    )

    /** 歌名括号里写明了的：「(粤语版)」「(Japanese Ver.)」「(伴奏)」 */
    private fun version(title: String): String? = brackets.findAll(title).firstNotNullOfOrNull { match ->
        val note = match.groupValues[1]
        // 「(翻自日语版……)」说的是原曲
        if (note.startsWith("翻") || note.startsWith("原") || note.startsWith("cover", true)) null
        else versions.firstOrNull { it.second.containsMatchIn(note) }?.first
    }

    private fun fromTitle(title: String, artists: List<String>, mark: Long): Guess {
        val name = title.replace(brackets, " ").ifBlank { title }
        val own = Letters(name)
        val singers = Letters(artists.joinToString(" "))
        val translated = mark and MARK_TRANSLATED != 0L
        val chinese = mark != 0L && !translated
        // 中文歌名里也爱用一个「の」
        val kana = own.kana - name.count { it == 'の' }
        return when {
            kana > 0 || own.kana > 0 && !chinese -> Guess(JAPANESE, if (chinese) Sure.OPEN else if (translated) Sure.CERTAIN else Sure.FOREIGN)
            own.hangul > 0 -> Guess(KOREAN, Sure.CERTAIN)
            own.cyrillic > 0 -> Guess(RUSSIAN, Sure.CERTAIN)
            translated -> when {
                singers.hangul > 0 -> Guess(KOREAN, Sure.FOREIGN)
                own.han > 0 || singers.kana > 0 -> Guess(JAPANESE, Sure.FOREIGN)
                own.latin > 0 -> Guess(ENGLISH, Sure.FOREIGN)
                else -> Guess(OTHER, Sure.FOREIGN)
            }
            !chinese && singers.kana > 0 -> Guess(JAPANESE, Sure.OPEN)
            !chinese && singers.hangul > 0 -> Guess(KOREAN, Sure.OPEN)
            name.any { it in JAPANESE_KANJI } -> Guess(JAPANESE, Sure.OPEN)
            own.han > 0 || singers.han > 0 -> Guess(MANDARIN, Sure.OPEN)
            own.latin > 0 || singers.latin > 0 -> Guess(ENGLISH, Sure.OPEN)
            else -> Guess(OTHER, Sure.OPEN)
        }
    }

    private val timeTag = Regex("""\[\d[^\]]*]""")
    private val markup = Regex("""\[[^\]]*]|<[^>]*>""")
    private val credit = Regex("""^[^:：]{1,24}[:：].*""")

    /** 按歌词判断；歌词太少看不出来时返回 null */
    fun fromLyrics(lyrics: String): Guess? {
        if (lyrics.isBlank()) return null
        if (lyrics.length < 400 && ("没有填词" in lyrics || "纯音乐" in lyrics && "欣赏" in lyrics)) return Guess(INSTRUMENTAL, Sure.CERTAIN)
        val seen = HashSet<String>()
        val sung = StringBuilder()
        for (line in lyrics.lineSequence()) {
            // 同一个时间的第二行是翻译
            val time = timeTag.find(line)?.value
            if (time != null && !seen.add(time)) continue
            val text = line.replace(markup, "").trim()
            if (text.isEmpty() || credit.matches(text)) continue
            sung.append(text).append('\n')
            if (sung.length > MAX_LYRICS) break
        }
        val text = sung.toString()
        val count = Letters(text)
        return when {
            count.kana >= 6 && count.kana * 3 >= count.han -> Guess(JAPANESE, Sure.CERTAIN)
            count.hangul >= 6 && count.hangul * 2 >= count.han && count.hangul * 6 >= count.latin -> Guess(KOREAN, Sure.CERTAIN)
            count.cyrillic >= 10 && count.cyrillic >= count.latin -> Guess(RUSSIAN, Sure.CERTAIN)
            count.han >= 6 && count.han * 3 >= count.latin ->
                // 只有一个口语字可能是语气词；全用书面语填词的粤语歌从字面上看不出来
                if (SPOKEN_CANTONESE.count { it in text } >= 2) Guess(CANTONESE, Sure.CERTAIN) else Guess(MANDARIN, Sure.CHINESE)
            count.latin >= 20 -> Guess(ENGLISH, Sure.FOREIGN)
            else -> null
        }
    }

    private class Letters(text: String) {
        var han = 0
        var kana = 0
        var hangul = 0
        var cyrillic = 0
        var latin = 0

        init {
            for (c in text) {
                when (c) {
                    in 'a'..'z', in 'A'..'Z', in '\u00C0'..'\u024F' -> latin++
                    in '\u4E00'..'\u9FFF', in '\u3400'..'\u4DBF' -> han++
                    // 中点「・」和长音符「ー」中文里也用来分隔，不算假名
                    in '\u3041'..'\u3096', in '\u30A1'..'\u30FA', in '\u31F0'..'\u31FF', in '\uFF66'..'\uFF9D' -> kana++
                    in '\uAC00'..'\uD7AF', in '\u1100'..'\u11FF', in '\u3130'..'\u318F' -> hangul++
                    in '\u0400'..'\u04FF' -> cyrillic++
                    else -> Unit
                }
            }
        }
    }

    private const val MAX_LYRICS = 4_000

    /** 粤语歌词里常见、普通话里很少用的字 */
    private const val SPOKEN_CANTONESE = "佢嘅咗唔冇喺嚟啲乜咁睇攰嗰哋咩嘢瞓揾咪"

    /** 只有日文这么写的汉字，简体繁体都不是这个字形 */
    private const val JAPANESE_KANJI = "気楽帰歩伝戦姫円黒絵図広発対栄実覚転軽焼続読鉄歴毎悪桜駅込働匂恵暁蛍黙聴亜滝竜変沢拝掲徳悩懐撃"
}
