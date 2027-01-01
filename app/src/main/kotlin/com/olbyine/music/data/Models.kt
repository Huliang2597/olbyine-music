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
    /** 用户手动改过信息的时间，0 = 没改过 */
    val editedAt: Long = 0L,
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

/** 歌词菜单里可以切换的一份歌词。key：embedded = 音频内嵌，file:… = 同文件夹的歌词文件，other = 在线匹配或手动导入的 */
data class LyricChoice(val key: String, val label: String, val selected: Boolean)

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
    IOS("iOS"),
    COLOROS("ColorOS"),
    HYPEROS("澎湃 OS"),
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
    /** 把歌词交给词幕（Lyricon，LSPosed 模块）显示在状态栏 */
    val lyriconLyrics: Boolean = false,
    /** ColorOS 16、17 锁屏岛和锁屏歌词页：把整首歌词附在系统媒体信息上 */
    val lockScreenLyrics: Boolean = true,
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
    val liquidGlassEnabled: Boolean = false,
    /** 所有界面风格共用，切换渲染方式时保留各项玻璃效果设置。 */
    val legacyGlassRenderer: Boolean = false,
    /** 往下滑动时把悬浮底栏收成圆钮，只对悬浮胶囊底栏（iOS 风格）起作用 */
    val dockMinimize: Boolean = true,
    /** 顶栏后面用 iOS 27 的滚动边缘；关掉是原来的渐进模糊。只对 iOS 风格起作用 */
    val scrollEdgeBar: Boolean = true,
    /** 玻璃高光用 HDR 亮度显示，屏幕和系统支持才有效。更耗电，默认关 */
    val hdrHighlights: Boolean = false,
    val dynamicAccentEnabled: Boolean = true,
    val playerGlassButtons: Boolean = false,
    val glassPopups: Boolean = true,
    /** 只管菜单和弹窗；其他玻璃的模糊强度是 glassBlur */
    val popupBlur: Boolean = true,
    val glassHighlight: Float = 1f,
    val glassBlur: Float = 1f,
    val glassOpacity: Float = 1f,
    val glassRefraction: Float = 1f,
    val glassGyro: Boolean = true,
    val customBackgroundPath: String? = null,
    val customBackgroundBlur: Float = 0.35f,
    val customBackgroundDim: Float = 0.35f,
    val customBackgroundOnPlayer: Boolean = false,
    /** 二次元主题：""=关闭，sakura / starry / summer。 */
    val animeTheme: String = "",
    /** Material 3 Expressive 界面（Beta）。 */
    val expressiveBeta: Boolean = false,
    /** 自定义播放页设计 id，空 = 默认播放页。 */
    val playerDesignId: String = "",
    /** 自定义主题设计 id，空 = 不用。 */
    val themeDesignId: String = "",
    /** 主题设计带的强调色，0 = 跟随封面。 */
    val themeAccent: Long = 0L,
    val motionCover: Boolean = true,
    val motionBackground: Boolean = false,
    val beatPulse: Boolean = false,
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
    /** 专辑分类的排序：custom / title / artist / year / recent / plays / tracks */
    val albumSort: String = "title",
    val albumSortDescending: Boolean = false,
    /** 自定义顺序：专辑 key 依次排列，不在列表里的新专辑排在最后 */
    val albumOrder: List<String> = emptyList(),
    val uiStyle: UiStyle = UiStyle.IOS,
    val usbDirectDriver: Boolean = false,
    val importMinDurationSec: Int = 30,
    val importSkipDuplicates: Boolean = true,
    /** 启动软件时，自动导入扫描列表里那些文件夹新增的歌 */
    val autoScanFolders: Boolean = false,
    val autoCompleteMetadata: Boolean = true,
    val hapticAreas: Int = HapticArea.DEFAULT,
    val artworkBackdrop: Boolean = true,
    val playerFx: Int = PlayerFx.DEFAULT,
    val playerButtons: Int = PlayerButtons.DEFAULT,
    val notificationLyrics: Boolean = false,
    val bluetoothLyrics: Boolean = false,
    val floatingLyrics: Boolean = false,
    /** 熄屏时在锁屏上显示 Olbyine 自己的播放界面（逐字歌词 + 流动背景）。 */
    val lockScreenPlayer: Boolean = false,
    /** 息屏显示：播放时熄屏，黑底低亮度显示时间、歌曲和播放控制（类似 AOD）。 */
    val aodPlayer: Boolean = false,
    /** 系统自带息屏开着时，播放中也改用 Olbyine 的息屏（系统息屏不显示白名单外播放器的控件）。 */
    val aodOverSystem: Boolean = false,
    val lockScreenStyle: String = "classic",
    val floatingLyricsMode: String = "karaoke",
    val floatingLyricsLocked: Boolean = false,
    val floatingLyricsColor: Int = 0,
    val widgetStyle: Int = 0,
    val widgetFps: Float = 30f,
    val transitionMode: TransitionMode = TransitionMode.OFF,
    val crossfadeSeconds: Float = 6f,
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
    val usbVolumeSteps: Int = 100,
    val usbVolumeKeyStep: Int = 4,
    val usbDsdMode: com.olbyine.music.playback.usb.UsbDsdMode = com.olbyine.music.playback.usb.UsbDsdMode.AUTO,
    val neteaseOnline: Boolean = true,
    val neteaseDownloadQuality: String = "exhigh",
    val neteaseDownloadLyrics: Boolean = true,
    val neteaseDownloadCover: Boolean = false,
    /** 下载过的歌直接跳过，不再下载 */
    val downloadSkipDuplicates: Boolean = false,
    /** 不自动跳过时，遇到下载过的歌先问一句 */
    val downloadAskDuplicates: Boolean = true,
    /** 同时下载几首，0 = 无限制 */
    val downloadParallel: Int = DownloadGate.DEFAULT_LIMIT,
    /** 缓存总上限（MB），0 = 无限制 */
    val cacheLimitMb: Int = CacheLimit.DEFAULT_MB,
    val kuwoQualityWifi: String = "320k",
    val kuwoQualityMobile: String = "320k",
    /** 洛雪歌曲的取地址方式，见 [LxPlaybackSource] */
    val lxPlaybackSource: String = LxPlaybackSource.AUTO,
    val lxSearchSource: String = LxSearchSource.DEFAULT,
    val openPlayerOnPlay: Boolean = true,
    /** 启动软件时接着上次的歌继续播放 */
    val autoPlayOnLaunch: Boolean = false,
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

object PlayerFx {
    const val TITLE_REVEAL = 1
    const val HEART_BURST = 2
    const val COVER_TILT = 4
    const val ELASTIC_SEEK = 8
    const val ROLLING_TIME = 16
    const val BADGE_SHINE = 32
    const val FILM_GRAIN = 64
    const val GRADUAL_BLUR = 128
    const val SHREDDER = 256
    const val GLASS_ICONS = 512
    const val BOUNCE_CARDS = 1024
    const val DEFAULT = TITLE_REVEAL or HEART_BURST or COVER_TILT or ELASTIC_SEEK or ROLLING_TIME or BADGE_SHINE or
        GRADUAL_BLUR or SHREDDER or GLASS_ICONS or BOUNCE_CARDS

    val labels = listOf(
        Triple(TITLE_REVEAL, "标题模糊显现", "切歌时歌名和歌手从模糊中逐字变清晰（BlurText）"),
        Triple(HEART_BURST, "收藏脉冲", "点红心时（播放页和各个列表里）先收成一个点，再弹回并迸出光环与火花（PulseHeart + ClickSpark）"),
        Triple(COVER_TILT, "封面倾斜反光", "按住封面时封面朝手指方向倾斜，手指处出现一道高光（TiltedCard + GlareHover）"),
        Triple(ELASTIC_SEEK, "弹性进度条", "拖进度条超过两端时像橡皮筋一样被拉长，松手后弹回（ElasticSlider）"),
        Triple(ROLLING_TIME, "时间数字滚动", "进度时间像里程表一样逐位滚动（Counter）"),
        Triple(BADGE_SHINE, "音质标签流光", "格式与 BIT-PERFECT 标签上不时扫过一道光（ShinyText）"),
        Triple(FILM_GRAIN, "胶片颗粒", "播放页背景叠一层细微的胶片噪点，也能减轻渐变色带（Noise）"),
        Triple(GRADUAL_BLUR, "底部渐进模糊", "页面滚到底栏下面时逐渐失焦，越靠近底边越模糊（GradualBlur）"),
        Triple(SHREDDER, "队列碎纸机", "播放队列里长按一首歌拖进底部的缝里，它会被切成纸条卷着落下并移出队列（Shredder）"),
        Triple(BOUNCE_CARDS, "弹跳封面", "歌单和文件夹页顶部的封面像一叠照片弹出、展开，按住一张会摆正抬起（BounceCards）"),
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
    const val TRANSITION = 128
    const val SOURCE = 256
    const val MENU = 512
    const val DEFAULT = PREVIOUS or PLAY or NEXT or MODE or FAVORITE or FOLDER or QUEUE or TRANSITION or SOURCE or MENU

    val labels = listOf(
        Triple(PREVIOUS, "上一首", "播放控件左侧的上一首按钮"),
        Triple(PLAY, "播放 / 暂停", "中间的主按钮"),
        Triple(NEXT, "下一首", "播放控件右侧的下一首按钮"),
        Triple(MODE, "播放模式", "随机、列表循环、单曲循环的入口"),
        Triple(FAVORITE, "收藏", "歌名右侧的红心"),
        Triple(FOLDER, "在文件夹中显示", "播放控件最右侧的文件夹按钮"),
        Triple(QUEUE, "播放队列", "底栏打开播放队列的按钮"),
        Triple(TRANSITION, "歌曲过渡", "底栏切换过渡方式的按钮"),
        Triple(MENU, "更多菜单", "底栏最左侧的菜单按钮"),
    )
}

enum class TransitionMode(val label: String, val description: String) {
    OFF("关闭", "歌曲之间无缝衔接"),
    CROSSFADE("淡入淡出", "上一首淡出的同时下一首淡入"),
    AUTOMIX("自动过渡", "分析结尾与开头，跳过静音，按歌曲自动决定过渡长度"),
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
