package com.olbyine.music.data

data class Track(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val coverPath: String?,
    val lyrics: String?,
    val wordLyrics: String?,
    val translationLyrics: String?,
    val romanLyrics: String?,
    val lyricsSource: String?,
    val lyricsFormat: String?,
    val lyricsConfidence: Double?,
    val lyricsInstrumental: Boolean,
    val lyricsLookupAt: Long,
    val lyricsLookupStatus: String?,
    val favorite: Boolean,
    val addedAt: Long,
    val folderId: String? = null,
    val folderPath: String? = null,
    val storedLyrics: Boolean = false,
    val trackNumber: Int = 0,
    val discNumber: Int = 0,
    val year: Int = 0,
    val albumArtist: String? = null,
    val composer: String? = null,
    val composerCredit: String? = null,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val sampleRate: Int = 0,
    val bitsPerSample: Int = 0,
    val bitrate: Int = 0,
    val artworkUrl: String? = null,
    val cueStartMs: Long = 0L,
    val cueEndMs: Long = 0L,
) {
    val hasLyrics: Boolean
        get() = lyricsInstrumental || hasLyricContent(lyrics) || hasLyricContent(wordLyrics)

    private fun hasLyricContent(text: String?): Boolean {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return when (raw.first()) {
            '{' -> LyricsParser.sanitize(raw).isNotBlank()
            '[' -> {
                val next = raw.drop(1).trimStart().firstOrNull() ?: return false
                if (next != '{' && next != '"') true else LyricsParser.sanitize(raw).isNotBlank()
            }
            else -> true
        }
    }

    val isOnline: Boolean get() = uri.startsWith("ncm://") || uri.startsWith("sc://") || uri.startsWith("kw://") || id.startsWith("nd:")

    val neteaseSongId: Long? get() = com.olbyine.music.data.neteaseSongIdOf(id, uri)

    val albumOwner: String
        get() = albumArtist?.takeIf(String::isNotBlank)
            ?: artist.split(" / ", "/", "、", ";", " & ", ",").firstOrNull()?.trim()?.takeIf(String::isNotBlank)
            ?: artist
}

data class Album(
    val key: String,
    val title: String,
    val artist: String,
    val year: Int,
    val tracks: List<Track>,
) {
    val cover: Track get() = tracks.firstOrNull { it.coverPath != null } ?: tracks.first()
    val durationMs: Long get() = tracks.sumOf { it.durationMs }
}

data class ImportProgress(val done: Int, val total: Int, val phase: String)

data class StoredLyricsText(
    val lines: String?,
    val words: String?,
    val translation: String?,
    val romanization: String?,
)

data class ImportReport(
    val imported: Int,
    val skipped: Int,
    val errors: List<String>,
    val filtered: Int = 0,
    val importedIds: List<String> = emptyList(),
) {
    val message: String
        get() = buildString {
            if (imported > 0) append("已导入 $imported 首")
            if (skipped > 0) {
                if (isNotEmpty()) append("，")
                append("跳过 $skipped 首重复歌曲")
            }
            if (filtered > 0) {
                if (isNotEmpty()) append("，")
                append("忽略 $filtered 个视频或短音频")
            }
            if (errors.isNotEmpty()) {
                if (isNotEmpty()) append("，")
                append("${errors.size} 个文件失败")
            }
            if (isEmpty()) append("没有找到可导入的音频")
        }
}

data class ImportOptions(
    val minDurationMs: Long = 30_000L,
    val skipDuplicates: Boolean = true,
)

data class Playlist(
    val id: String,
    val name: String,
    val trackIds: List<String>,
    val createdAt: Long,
    val updatedAt: Long,
)

enum class ThemeMode { SYSTEM, DARK, LIGHT }

enum class UiStyle(val label: String) {
    MATERIAL("原生 Android"),
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val lyricFontSize: Float = 30f,
    val lyricLineGap: Float = 1.2f,
    val lyricInactiveOpacity: Float = 0.38f,
    val lyricOffsetMs: Long = 0L,
    val lyricAlignPosition: Float = 0.5f,
    val hapticsEnabled: Boolean = true,
    val statusBarLyricsEnabled: Boolean = false,
    val automaticLyricsEnabled: Boolean = false,
    val showLyricPreview: Boolean = true,
    val fullScreenCover: Boolean = false,
    /** 全屏封面上缘渐隐的高度（dp），封面不贴顶时生效 */
    val fullCoverTopFadeDp: Float = 44f,
    /** 全屏封面下缘渐隐（含渐进模糊）占封面高度的比例 */
    val fullCoverBottomFade: Float = .20f,
    val lyricFontWeight: Int = 700,
    val lyricFontPath: String? = null,
    val usbBitPerfectEnabled: Boolean = true,
    val dynamicAccentEnabled: Boolean = true,
    val customBackgroundPath: String? = null,
    val customBackgroundBlur: Float = 0.35f,
    val customBackgroundDim: Float = 0.35f,
    val customBackgroundOnPlayer: Boolean = false,
    val lyricBlur: Boolean = false,
    val lyricPlayedOpacity: Float = .85f,
    val lyricWordByWord: Boolean = true,

    val lyricTranslation: Boolean = true,
    val lyricRomanization: Boolean = true,
    val lyricSubScale: Float = .5f,
    val lyricDoubleTapSeek: Boolean = true,
    val lyricMvStyle: String = "",
    val showSourceSwitch: Boolean = true,
    val backgroundStyle: String = "ios",
    val layoutMode: String = "auto",
    val albumStyle: String = "grid",
    val uiStyle: UiStyle = UiStyle.MATERIAL,
    val usbDirectDriver: Boolean = false,
    val importMinDurationSec: Int = 30,
    val importSkipDuplicates: Boolean = true,
    val autoCompleteMetadata: Boolean = true,
    val hapticAreas: Int = HapticArea.DEFAULT,
    val playerButtons: Int = PlayerButtons.DEFAULT,
    val notificationLyrics: Boolean = false,
    val bluetoothLyrics: Boolean = false,
    val floatingLyrics: Boolean = false,
    val floatingLyricsMode: String = "karaoke",
    val floatingLyricsLocked: Boolean = false,
    val floatingLyricsColor: Int = 0,
    val floatOutput: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPreset: String = "flat",
    val eqBands: List<Float> = List(EqBands.size) { 0f },
    val eqPreamp: Float = 0f,
    val balance: Float = 0f,
    val monoAudio: Boolean = false,
    val usbBitDepth: Int = 0,
    val usbDither: Boolean = true,
    val usbBufferMs: Int = 240,
    val usbVolumeMode: UsbVolumeMode = UsbVolumeMode.HARDWARE,
    val usbMaxVolume: Int = 100,
    val neteaseOnline: Boolean = true,
    val neteaseDownloadQuality: String = "exhigh",
    val neteaseDownloadLyrics: Boolean = true,
    val neteaseDownloadCover: Boolean = false,
    val kuwoQualityWifi: String = "320k",
    val kuwoQualityMobile: String = "320k",
    val openPlayerOnPlay: Boolean = true,
    val autoUpdateCheck: Boolean = true,
    val neteaseQualityWifi: String = "exhigh",
    val neteaseQualityMobile: String = "exhigh",
    val playerFullscreen: String = "off",
    val keepScreenOn: Boolean = false,
    val multiAppPlayback: Boolean = false,
    /** 被其他应用打断后，等那边停止播放自动继续。 */
    val resumeAfterOtherApp: Boolean = true,
    val startPage: String = "library",
    val startLibrarySection: String = "ALL",
    val startStreamingProvider: String = "netease",
)

object HapticArea {
    const val PLAYBACK = 1
    const val SEEK = 2
    const val SCRUB = 4
    const val SWITCHES = 8
    const val MENUS = 16
    const val GESTURES = 32
    const val LYRICS = 64
    const val DEFAULT = PLAYBACK or SEEK or SCRUB or SWITCHES or MENUS or GESTURES or LYRICS

    val labels = listOf(
        PLAYBACK to "播放控制",
        SEEK to "拖动进度条",
        SCRUB to "字母索引与列表",
        SWITCHES to "开关与选项",
        MENUS to "菜单与弹窗",
        GESTURES to "手势与页面切换",
        LYRICS to "点按歌词跳转",
    )
}

object PlayerButtons {
    const val PREVIOUS = 1
    const val PLAY = 2
    const val NEXT = 4
    const val MODE = 8
    const val FAVORITE = 16
    const val FOLDER = 32
    const val QUEUE = 64
    const val SOURCE = 256
    const val MENU = 512
    const val DEFAULT = PREVIOUS or PLAY or NEXT or MODE or FAVORITE or FOLDER or QUEUE or SOURCE or MENU

    val labels = listOf(
        Triple(PREVIOUS, "上一首", "播放控件左侧的上一首按钮"),
        Triple(PLAY, "播放 / 暂停", "中间的主按钮"),
        Triple(NEXT, "下一首", "播放控件右侧的下一首按钮"),
        Triple(MODE, "播放模式", "随机、列表循环、单曲循环的入口"),
        Triple(FAVORITE, "收藏", "歌名右侧的红心"),
        Triple(FOLDER, "在文件夹中显示", "播放控件最右侧的文件夹按钮"),
        Triple(QUEUE, "播放队列", "底栏打开播放队列的按钮"),
        Triple(MENU, "更多菜单", "底栏最左侧的菜单按钮"),
    )
}

enum class UsbVolumeMode(val label: String) {
    HARDWARE("DAC 硬件音量"),
    SOFTWARE("软件音量（32 位）"),
    FIXED("固定满音量（位完美）"),
}

object EqBands {
    val frequencies = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f)
    val size: Int get() = frequencies.size
    val labels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    val presets: List<Pair<String, List<Float>>> = listOf(
        "flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        "bass" to listOf(6f, 5f, 4f, 2f, 0.5f, 0f, 0f, 0f, 0f, 0f),
        "treble" to listOf(0f, 0f, 0f, 0f, 0f, 0.5f, 2f, 3.5f, 4.5f, 5f),
        "vocal" to listOf(-2f, -1.5f, -0.5f, 1f, 2.5f, 3f, 2.5f, 1.5f, 0.5f, 0f),
        "pop" to listOf(-1f, 1f, 2.5f, 3f, 2f, 0f, -0.5f, -0.5f, 0.5f, 1f),
        "rock" to listOf(4f, 3f, 1.5f, -0.5f, -1f, 0f, 1.5f, 3f, 3.5f, 3.5f),
        "electronic" to listOf(4.5f, 4f, 1.5f, 0f, -1.5f, 1f, 0.5f, 1.5f, 3.5f, 4.5f),
        "classical" to listOf(3f, 2f, 1.5f, 0.5f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3f),
        "acoustic" to listOf(3f, 2.5f, 2f, 1f, 1f, 1f, 2f, 2.5f, 2f, 1.5f),
        "loudness" to listOf(5f, 3.5f, 1f, 0f, -1f, -1f, 0f, 1f, 3f, 4f),
        "custom" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    )

    fun label(preset: String): String = when (preset) {
        "flat" -> "平直"
        "bass" -> "低音增强"
        "treble" -> "高音增强"
        "vocal" -> "人声"
        "pop" -> "流行"
        "rock" -> "摇滚"
        "electronic" -> "电子"
        "classical" -> "古典"
        "acoustic" -> "原声"
        "loudness" -> "响度"
        else -> "自定义"
    }
}

data class StoredLyrics(
    val lyrics: String = "",
    val wordLyrics: String = "",
    val translationLyrics: String = "",
    val romanLyrics: String = "",
    val source: String,
    val format: String,
    val confidence: Double? = null,
    val instrumental: Boolean = false,
)

fun neteaseSongIdOf(id: String?, uri: String?): Long? {
    if (id != null && id.startsWith("ncm:")) return id.removePrefix("ncm:").toLongOrNull()
    val link = uri ?: return null
    if (!link.startsWith("ncm://song/")) return null
    return link.removePrefix("ncm://song/").substringBefore('?').substringBefore('#').toLongOrNull()
}
