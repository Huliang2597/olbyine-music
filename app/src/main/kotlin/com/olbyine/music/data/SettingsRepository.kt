package com.olbyine.music.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {
    private val preferences = context.getSharedPreferences("native_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    fun reload() {
        _settings.value = read()
    }

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun setLyricFontSize(value: Float) = update {
        it.copy(lyricFontSize = value.coerceIn(20f, 48f))
    }

    fun setLyricLineGap(value: Float) = update {
        it.copy(lyricLineGap = value.coerceIn(1f, 2.4f))
    }

    fun setLyricInactiveOpacity(value: Float) = update {
        it.copy(lyricInactiveOpacity = value.coerceIn(0.2f, 1.2f))
    }

    fun setLyricOffsetMs(value: Long) = update {
        it.copy(lyricOffsetMs = value.coerceIn(-5_000L, 5_000L))
    }

    fun setLyricAlignPosition(value: Float) = update {
        it.copy(lyricAlignPosition = value.coerceIn(0.15f, 0.85f))
    }

    fun setHapticsEnabled(value: Boolean) = update { it.copy(hapticsEnabled = value) }

    fun setStatusBarLyricsEnabled(value: Boolean) = update { it.copy(statusBarLyricsEnabled = value) }

    fun setLyriconLyrics(value: Boolean) = update { it.copy(lyriconLyrics = value) }
    fun setLockScreenLyrics(value: Boolean) = update { it.copy(lockScreenLyrics = value) }

    fun setAutomaticLyricsEnabled(value: Boolean) = update { it.copy(automaticLyricsEnabled = value) }

    fun setLyricPreviewEnabled(value: Boolean) = update { it.copy(showLyricPreview = value) }

    fun setFullScreenCover(value: Boolean) = update { it.copy(fullScreenCover = value) }

    fun setFullCoverTopFade(value: Float) = update { it.copy(fullCoverTopFadeDp = value.coerceIn(0f, 160f)) }

    fun setFullCoverBottomFade(value: Float) = update { it.copy(fullCoverBottomFade = value.coerceIn(.04f, .6f)) }

    fun setLyricFontWeight(value: Int) = update {
        it.copy(lyricFontWeight = value.coerceIn(100, 900))
    }

    fun setLyricFontPath(value: String?) = update { it.copy(lyricFontPath = value) }

    fun setUsbBitPerfectEnabled(value: Boolean) = update { it.copy(usbBitPerfectEnabled = value) }

    fun setLiquidGlassEnabled(value: Boolean) = update { it.copy(liquidGlassEnabled = value) }

    fun setLegacyGlassRenderer(value: Boolean) = update { it.copy(legacyGlassRenderer = value) }

    fun setDockMinimize(value: Boolean) = update { it.copy(dockMinimize = value) }

    fun setScrollEdgeBar(value: Boolean) = update { it.copy(scrollEdgeBar = value) }

    fun setHdrHighlights(value: Boolean) = update { it.copy(hdrHighlights = value) }

    fun setDynamicAccentEnabled(value: Boolean) = update { it.copy(dynamicAccentEnabled = value) }

    fun setPlayerGlassButtons(value: Boolean) = update { it.copy(playerGlassButtons = value) }

    fun setGlassPopups(value: Boolean) = update { it.copy(glassPopups = value) }

    fun setPopupBlur(value: Boolean) = update { it.copy(popupBlur = value) }

    fun setGlassTuning(highlight: Float, blur: Float, opacity: Float, refraction: Float, gyro: Boolean) = update {
        it.copy(glassHighlight = highlight, glassBlur = blur, glassOpacity = opacity, glassRefraction = refraction, glassGyro = gyro)
    }

    fun setCustomBackground(path: String?) = update { it.copy(customBackgroundPath = path) }

    fun setCustomBackgroundBlur(value: Float) = update { it.copy(customBackgroundBlur = value.coerceIn(0f, 1f)) }

    fun setCustomBackgroundDim(value: Float) = update { it.copy(customBackgroundDim = value.coerceIn(0f, .8f)) }

    fun setCustomBackgroundOnPlayer(value: Boolean) = update { it.copy(customBackgroundOnPlayer = value) }
    fun setAnimeTheme(value: String) = update { it.copy(animeTheme = value) }
    fun setExpressiveBeta(value: Boolean) = update { it.copy(expressiveBeta = value) }
    fun setPlayerDesign(id: String) = update { it.copy(playerDesignId = id) }
    fun setThemeDesign(id: String, accent: Long) = update { it.copy(themeDesignId = id, themeAccent = accent) }

    fun setMotionCover(value: Boolean) = update { it.copy(motionCover = value) }

    fun setMotionBackground(value: Boolean) = update { it.copy(motionBackground = value) }

    fun setBeatPulse(value: Boolean) = update { it.copy(beatPulse = value) }

    fun setLyricBlur(value: Boolean) = update { it.copy(lyricBlur = value) }
    fun setLyricPlayedOpacity(value: Float) = update { it.copy(lyricPlayedOpacity = value.coerceIn(.2f, 1.2f)) }
    fun setLyricWordByWord(value: Boolean) = update { it.copy(lyricWordByWord = value) }

    fun setLyricTranslation(value: Boolean) = update { it.copy(lyricTranslation = value) }

    fun setLyricRomanization(value: Boolean) = update { it.copy(lyricRomanization = value) }

    fun setLyricSubScale(value: Float) = update { it.copy(lyricSubScale = value.coerceIn(.3f, 1f)) }

    fun setFloatingLyrics(value: Boolean) = update { it.copy(floatingLyrics = value) }
    fun setLockScreenPlayer(value: Boolean) = update { it.copy(lockScreenPlayer = value) }
    fun setAodPlayer(value: Boolean) = update { it.copy(aodPlayer = value) }
    fun setAodOverSystem(value: Boolean) = update { it.copy(aodOverSystem = value) }

    fun setFloatingLyricsMode(value: String) = update { it.copy(floatingLyricsMode = if (value == "scroll") "scroll" else "karaoke") }

    fun setFloatingLyricsLocked(value: Boolean) = update { it.copy(floatingLyricsLocked = value) }
    fun setFloatingLyricsColor(value: Int) = update { it.copy(floatingLyricsColor = value) }
    fun setWidgetStyle(value: Int) = update { it.copy(widgetStyle = value) }
    fun setWidgetFps(value: Float) = update { it.copy(widgetFps = value.coerceIn(2f, 240f)) }

    fun setLyricDoubleTapSeek(value: Boolean) = update { it.copy(lyricDoubleTapSeek = value) }
    fun setLyricMvStyle(value: String) = update { it.copy(lyricMvStyle = value) }

    fun setShowSourceSwitch(value: Boolean) = update { it.copy(showSourceSwitch = value) }


    fun setBackgroundStyle(value: String) = update { it.copy(backgroundStyle = when (value) { "amll", "aurora", "silk", "water", "stars", "bokeh", "still", "off" -> value; else -> "ios" }) }

    fun setUiStyle(value: UiStyle) = update { it.copy(uiStyle = value) }

    fun setLayoutMode(value: String) = update { it.copy(layoutMode = value.takeIf { v -> v in LAYOUT_MODES } ?: "auto") }

    fun setAlbumStyle(value: String) = update { it.copy(albumStyle = value.takeIf { v -> v in ALBUM_STYLES } ?: "grid") }

    fun setAlbumSort(value: String, descending: Boolean) = update {
        it.copy(albumSort = value.takeIf { v -> v in ALBUM_SORTS } ?: "title", albumSortDescending = descending)
    }

    fun setAlbumOrder(keys: List<String>) = update { it.copy(albumOrder = keys.distinct()) }

    fun setUsbDirectDriver(value: Boolean) = update { it.copy(usbDirectDriver = value) }

    fun setImportMinDuration(seconds: Int) = update { it.copy(importMinDurationSec = seconds.coerceIn(0, 600)) }
    fun setImportSkipDuplicates(value: Boolean) = update { it.copy(importSkipDuplicates = value) }
    fun setAutoScanFolders(value: Boolean) = update { it.copy(autoScanFolders = value) }
    fun setAutoCompleteMetadata(value: Boolean) = update { it.copy(autoCompleteMetadata = value) }
    fun setHapticArea(area: Int, enabled: Boolean) = update {
        it.copy(hapticAreas = if (enabled) it.hapticAreas or area else it.hapticAreas and area.inv())
    }
    fun setArtworkBackdrop(value: Boolean) = update { it.copy(artworkBackdrop = value) }
    fun setPlayerFx(bit: Int, enabled: Boolean) = update {
        it.copy(playerFx = if (enabled) it.playerFx or bit else it.playerFx and bit.inv())
    }
    fun setPlayerButton(bit: Int, enabled: Boolean) = update {
        it.copy(playerButtons = if (enabled) it.playerButtons or bit else it.playerButtons and bit.inv())
    }
    fun setNotificationLyrics(value: Boolean) = update { it.copy(notificationLyrics = value) }
    fun setBluetoothLyrics(value: Boolean) = update { it.copy(bluetoothLyrics = value) }
    fun setTransitionMode(value: TransitionMode) = update { it.copy(transitionMode = value) }
    fun setCrossfadeSeconds(value: Float) = update { it.copy(crossfadeSeconds = value.coerceIn(1f, 12f)) }
    fun setFloatOutput(value: Boolean) = update { it.copy(floatOutput = value) }
    fun setEqEnabled(value: Boolean) = update { it.copy(eqEnabled = value) }
    fun setEqPreset(name: String) = update { current ->
        val gains = EqBands.presets.firstOrNull { it.first == name }?.second
        if (name == "custom" || gains == null) current.copy(eqPreset = "custom") else current.copy(eqPreset = name, eqBands = gains)
    }
    fun setEqBand(index: Int, gainDb: Float) = update { current ->
        if (index !in current.eqBands.indices) return@update current
        current.copy(eqPreset = "custom", eqBands = current.eqBands.toMutableList().also { it[index] = gainDb.coerceIn(-12f, 12f) })
    }
    fun setEqPreamp(value: Float) = update { it.copy(eqPreamp = value.coerceIn(-12f, 6f)) }
    fun setBalance(value: Float) = update { it.copy(balance = value.coerceIn(-1f, 1f)) }
    fun setMonoAudio(value: Boolean) = update { it.copy(monoAudio = value) }
    fun setUsbBitDepth(value: Int) = update { it.copy(usbBitDepth = value.takeIf { v -> v in setOf(0, 16, 24, 32) } ?: 0) }
    fun setUsbDither(value: Boolean) = update { it.copy(usbDither = value) }
    fun setUsbBufferMs(value: Int) = update { it.copy(usbBufferMs = value.coerceIn(80, 1_000)) }
    fun setUsbVolumeMode(value: UsbVolumeMode) = update { it.copy(usbVolumeMode = value) }
    fun setUsbDsdMode(value: com.olbyine.music.playback.usb.UsbDsdMode) = update { it.copy(usbDsdMode = value) }
    fun setUsbVolumeSteps(value: Int) = update { it.copy(usbVolumeSteps = value) }

    fun setUsbVolumeKeyStep(value: Int) = update { it.copy(usbVolumeKeyStep = value) }

    fun setUsbMaxVolume(value: Int) = update { it.copy(usbMaxVolume = value.coerceIn(10, 100)) }
    fun setNeteaseOnline(value: Boolean) = update { it.copy(neteaseOnline = value) }

    fun setNeteaseDownloadQuality(value: String) = update { it.copy(neteaseDownloadQuality = value) }

    fun setNeteaseDownloadLyrics(value: Boolean) = update { it.copy(neteaseDownloadLyrics = value) }

    fun setNeteaseDownloadCover(value: Boolean) = update { it.copy(neteaseDownloadCover = value) }

    fun setDownloadSkipDuplicates(value: Boolean) = update { it.copy(downloadSkipDuplicates = value) }

    fun setDownloadAskDuplicates(value: Boolean) = update { it.copy(downloadAskDuplicates = value) }

    fun setDownloadParallel(value: Int) = update { it.copy(downloadParallel = value) }
    fun setCacheLimit(value: Int) = update { it.copy(cacheLimitMb = value) }

    fun setKuwoQualityWifi(value: String) = update { it.copy(kuwoQualityWifi = value) }

    fun setKuwoQualityMobile(value: String) = update { it.copy(kuwoQualityMobile = value) }

    fun setLxPlaybackSource(value: String) = update { it.copy(lxPlaybackSource = LxPlaybackSource.normalize(value)) }

    fun setLxSearchSource(value: String) = update { it.copy(lxSearchSource = LxSearchSource.normalize(value)) }

    fun setOpenPlayerOnPlay(value: Boolean) = update { it.copy(openPlayerOnPlay = value) }
    fun setAutoPlayOnLaunch(value: Boolean) = update { it.copy(autoPlayOnLaunch = value) }

    fun setAutoUpdateCheck(value: Boolean) = update { it.copy(autoUpdateCheck = value) }
    fun setNeteaseQualityWifi(value: String) = update { it.copy(neteaseQualityWifi = value) }

    fun setNeteaseQualityMobile(value: String) = update { it.copy(neteaseQualityMobile = value) }

    fun setPlayerFullscreen(value: String) = update { it.copy(playerFullscreen = value) }

    fun setKeepScreenOn(value: Boolean) = update { it.copy(keepScreenOn = value) }

    fun setMultiAppPlayback(value: Boolean) = update { it.copy(multiAppPlayback = value) }
    fun setResumeAfterOtherApp(value: Boolean) = update { it.copy(resumeAfterOtherApp = value) }
    fun setLockScreenStyle(value: String) = update { it.copy(lockScreenStyle = value) }

    fun setStartPage(value: String) = update { it.copy(startPage = value) }

    fun setStartLibrarySection(value: String) = update { it.copy(startLibrarySection = value) }

    fun setStartStreamingProvider(value: String) = update { it.copy(startStreamingProvider = value) }

    private fun update(transform: (UserSettings) -> UserSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
        preferences.edit()
            .putString(KEY_THEME, next.themeMode.name)
            .putFloat(KEY_LYRIC_SIZE, next.lyricFontSize)
            .putFloat(KEY_LYRIC_GAP, next.lyricLineGap)
            .putFloat(KEY_LYRIC_OPACITY, next.lyricInactiveOpacity)
            .putLong(KEY_LYRIC_OFFSET, next.lyricOffsetMs)
            .putFloat(KEY_LYRIC_ALIGN, next.lyricAlignPosition)
            .putBoolean(KEY_HAPTICS, next.hapticsEnabled)
            .putBoolean(KEY_STATUS_BAR_LYRICS, next.statusBarLyricsEnabled)
            .putBoolean(KEY_LYRICON_LYRICS, next.lyriconLyrics)
            .putBoolean(KEY_LOCK_SCREEN_LYRICS, next.lockScreenLyrics)
            .putBoolean(KEY_AUTOMATIC_LYRICS, next.automaticLyricsEnabled)
            .putBoolean(KEY_LYRIC_PREVIEW, next.showLyricPreview)
            .putBoolean(KEY_FULL_SCREEN_COVER, next.fullScreenCover)
            .putFloat(KEY_FULL_COVER_TOP_FADE, next.fullCoverTopFadeDp)
            .putFloat(KEY_FULL_COVER_BOTTOM_FADE, next.fullCoverBottomFade)
            .putInt(KEY_LYRIC_WEIGHT, next.lyricFontWeight)
            .putString(KEY_LYRIC_FONT_PATH, next.lyricFontPath)
            .putBoolean(KEY_USB_BIT_PERFECT, next.usbBitPerfectEnabled)
            .putBoolean(KEY_LIQUID_GLASS, next.liquidGlassEnabled)
            .putBoolean(KEY_LEGACY_GLASS_RENDERER, next.legacyGlassRenderer)
            .putBoolean(KEY_DOCK_MINIMIZE, next.dockMinimize)
            .putBoolean(KEY_SCROLL_EDGE_BAR, next.scrollEdgeBar)
            .putBoolean(KEY_HDR_HIGHLIGHTS, next.hdrHighlights)
            .putBoolean(KEY_DYNAMIC_ACCENT, next.dynamicAccentEnabled)
            .putBoolean(KEY_PLAYER_GLASS_BUTTONS, next.playerGlassButtons)
            .putBoolean(KEY_GLASS_POPUPS, next.glassPopups)
            .putBoolean(KEY_POPUP_BLUR, next.popupBlur)
            .putFloat("glass_highlight", next.glassHighlight)
            .putFloat("glass_blur", next.glassBlur)
            .putFloat("glass_opacity", next.glassOpacity)
            .putFloat("glass_refraction", next.glassRefraction)
            .putBoolean("glass_gyro", next.glassGyro)
            .putString(KEY_CUSTOM_BG, next.customBackgroundPath)
            .putFloat(KEY_CUSTOM_BG_BLUR, next.customBackgroundBlur)
            .putFloat(KEY_CUSTOM_BG_DIM, next.customBackgroundDim)
            .putBoolean(KEY_CUSTOM_BG_PLAYER, next.customBackgroundOnPlayer)
            .putString(KEY_ANIME_THEME, next.animeTheme)
            .putBoolean(KEY_EXPRESSIVE_BETA, next.expressiveBeta)
            .putString(KEY_PLAYER_DESIGN, next.playerDesignId)
            .putString(KEY_THEME_DESIGN, next.themeDesignId)
            .putLong(KEY_THEME_ACCENT, next.themeAccent)
            .putBoolean(KEY_MOTION_COVER, next.motionCover)
            .putBoolean(KEY_MOTION_BACKGROUND, next.motionBackground)
            .putBoolean(KEY_BEAT_PULSE, next.beatPulse)
            .putBoolean(KEY_LYRIC_BLUR, next.lyricBlur)
            .putFloat("lyric_played_opacity", next.lyricPlayedOpacity)
            .putBoolean("lyric_word_by_word", next.lyricWordByWord)
            .putBoolean(KEY_LYRIC_TRANSLATION, next.lyricTranslation)
            .putBoolean(KEY_LYRIC_ROMANIZATION, next.lyricRomanization)
            .putFloat(KEY_LYRIC_SUB_SCALE, next.lyricSubScale)
            .putBoolean(KEY_FLOATING_LYRICS, next.floatingLyrics)
            .putBoolean(KEY_LOCK_SCREEN_PLAYER, next.lockScreenPlayer)
            .putBoolean("aod_player", next.aodPlayer)
            .putBoolean("aod_over_system", next.aodOverSystem)
            .putString(KEY_FLOATING_LYRICS_MODE, next.floatingLyricsMode)
            .putBoolean(KEY_FLOATING_LYRICS_LOCKED, next.floatingLyricsLocked)
            .putInt(KEY_FLOATING_LYRICS_COLOR, next.floatingLyricsColor)
            .putInt(KEY_WIDGET_STYLE, next.widgetStyle)
            .putFloat(KEY_WIDGET_FPS, next.widgetFps)
            .putBoolean(KEY_LYRIC_DOUBLE_TAP_SEEK, next.lyricDoubleTapSeek)
            .putString(KEY_LYRIC_MV_STYLE, next.lyricMvStyle)
            .putBoolean(KEY_SOURCE_SWITCH, next.showSourceSwitch)
            .putString(KEY_BACKGROUND_STYLE, next.backgroundStyle)
            .putString(KEY_UI_STYLE, next.uiStyle.name)
            .putString(KEY_LAYOUT_MODE, next.layoutMode)
            .putString(KEY_ALBUM_STYLE, next.albumStyle)
            .putString(KEY_ALBUM_SORT, next.albumSort)
            .putBoolean(KEY_ALBUM_SORT_DESC, next.albumSortDescending)
            .putString(KEY_ALBUM_ORDER, next.albumOrder.joinToString("\n"))
            .putBoolean(KEY_USB_DIRECT, next.usbDirectDriver)
            .putInt(KEY_IMPORT_MIN, next.importMinDurationSec)
            .putBoolean(KEY_IMPORT_DUPLICATES, next.importSkipDuplicates)
            .putBoolean(KEY_AUTO_SCAN, next.autoScanFolders)
            .putBoolean(KEY_AUTO_METADATA, next.autoCompleteMetadata)
            .putInt(KEY_HAPTIC_AREAS, next.hapticAreas)
            .putBoolean(KEY_ARTWORK_BACKDROP, next.artworkBackdrop)
            .putInt(KEY_PLAYER_FX, next.playerFx)
            .putInt(KEY_PLAYER_BUTTONS, next.playerButtons)
            .putInt(KEY_PLAYER_FX_REV, PLAYER_FX_REV)
            .putBoolean(KEY_NOTIFICATION_LYRICS, next.notificationLyrics)
            .putBoolean(KEY_BLUETOOTH_LYRICS, next.bluetoothLyrics)
            .putString(KEY_TRANSITION, next.transitionMode.name)
            .putFloat(KEY_CROSSFADE, next.crossfadeSeconds)
            .putBoolean(KEY_FLOAT_OUTPUT, next.floatOutput)
            .putBoolean(KEY_EQ_ENABLED, next.eqEnabled)
            .putString(KEY_EQ_PRESET, next.eqPreset)
            .putString(KEY_EQ_BANDS, next.eqBands.joinToString(","))
            .putFloat(KEY_EQ_PREAMP, next.eqPreamp)
            .putFloat(KEY_BALANCE, next.balance)
            .putBoolean(KEY_MONO, next.monoAudio)
            .putInt(KEY_USB_BIT_DEPTH, next.usbBitDepth)
            .putBoolean(KEY_USB_DITHER, next.usbDither)
            .putInt(KEY_USB_BUFFER, next.usbBufferMs)
            .putString(KEY_USB_VOLUME_MODE, next.usbVolumeMode.name)
            .putInt(KEY_USB_MAX_VOLUME, next.usbMaxVolume)
            .putInt(KEY_USB_VOLUME_STEPS, next.usbVolumeSteps)
            .putInt(KEY_USB_VOLUME_KEY_STEP, next.usbVolumeKeyStep)
            .putString(KEY_USB_DSD_MODE, next.usbDsdMode.name)
            .putBoolean(KEY_NETEASE_ONLINE, next.neteaseOnline)
            .putString(KEY_NETEASE_DOWNLOAD_QUALITY, next.neteaseDownloadQuality)
            .putBoolean(KEY_NETEASE_DOWNLOAD_LYRICS, next.neteaseDownloadLyrics)
            .putBoolean(KEY_NETEASE_DOWNLOAD_COVER, next.neteaseDownloadCover)
            .putBoolean(KEY_DOWNLOAD_SKIP_DUPLICATES, next.downloadSkipDuplicates)
            .putBoolean(KEY_DOWNLOAD_ASK_DUPLICATES, next.downloadAskDuplicates)
            .putInt(KEY_DOWNLOAD_PARALLEL, next.downloadParallel)
            .putInt(KEY_CACHE_LIMIT, next.cacheLimitMb)
            .putString(KEY_KUWO_QUALITY_WIFI, next.kuwoQualityWifi)
            .putString(KEY_KUWO_QUALITY_MOBILE, next.kuwoQualityMobile)
            .putString(KEY_LX_PLAYBACK_SOURCE, next.lxPlaybackSource)
            .putString(KEY_LX_SEARCH_SOURCE, next.lxSearchSource)
            .putBoolean(KEY_OPEN_PLAYER_ON_PLAY, next.openPlayerOnPlay)
            .putBoolean(KEY_AUTO_PLAY, next.autoPlayOnLaunch)
            .putBoolean(KEY_AUTO_UPDATE, next.autoUpdateCheck)
            .putString(KEY_NETEASE_QUALITY_WIFI, next.neteaseQualityWifi)
            .putString(KEY_NETEASE_QUALITY_MOBILE, next.neteaseQualityMobile)
                .putString(KEY_PLAYER_FULLSCREEN, next.playerFullscreen)
                .putBoolean(KEY_KEEP_SCREEN_ON, next.keepScreenOn)
                .putBoolean(KEY_MULTI_APP_PLAYBACK, next.multiAppPlayback)
                .putBoolean(KEY_RESUME_AFTER_OTHER_APP, next.resumeAfterOtherApp)
                .putString(KEY_LOCK_SCREEN_STYLE, next.lockScreenStyle)
                .putString(KEY_START_PAGE, next.startPage)
                .putString(KEY_START_LIBRARY_SECTION, next.startLibrarySection)
                .putString(KEY_START_PROVIDER, next.startStreamingProvider)
            .apply()
        com.olbyine.music.playback.AudioEffects.update(next)
    }

    private fun f(key: String, fallback: Float): Float = runCatching { preferences.getFloat(key, fallback) }
        .getOrElse { runCatching { preferences.getInt(key, fallback.toInt()).toFloat() }.getOrDefault(fallback) }

    private fun i(key: String, fallback: Int): Int = runCatching { preferences.getInt(key, fallback) }
        .getOrElse { runCatching { preferences.getFloat(key, fallback.toFloat()).toInt() }.getOrDefault(fallback) }

    private fun l(key: String, fallback: Long): Long = runCatching { preferences.getLong(key, fallback) }
        .getOrElse { runCatching { preferences.getInt(key, fallback.toInt()).toLong() }.getOrDefault(fallback) }

    private fun b(key: String, fallback: Boolean): Boolean = runCatching { preferences.getBoolean(key, fallback) }
        .getOrElse { fallback }

    private fun s(key: String, fallback: String?): String? = runCatching { preferences.getString(key, fallback) }
        .getOrElse { fallback }

    private fun read(): UserSettings {
        // 背景随节奏律动改为默认关闭：老版本存下的“开”也一次性关掉，之后用户自己再打开就保持打开
        if (!preferences.contains(KEY_BEAT_PULSE_RESET)) {
            preferences.edit().putBoolean(KEY_BEAT_PULSE, false).putBoolean(KEY_BEAT_PULSE_RESET, true).apply()
        }
        val theme = runCatching {
            ThemeMode.valueOf(s(KEY_THEME, null) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        return UserSettings(
            themeMode = theme,
            lyricFontSize = f(KEY_LYRIC_SIZE, 30f),
            lyricLineGap = f(KEY_LYRIC_GAP, 1.2f).coerceIn(1f, 2.4f),
            lyricInactiveOpacity = f(KEY_LYRIC_OPACITY, 0.38f),
            lyricOffsetMs = l(KEY_LYRIC_OFFSET, 0L),
            lyricAlignPosition = f(KEY_LYRIC_ALIGN, .5f).coerceIn(.15f, .85f),
            hapticsEnabled = b(KEY_HAPTICS, true),
            statusBarLyricsEnabled = b(KEY_STATUS_BAR_LYRICS, false),
            lyriconLyrics = b(KEY_LYRICON_LYRICS, false),
            lockScreenLyrics = b(KEY_LOCK_SCREEN_LYRICS, true),
            automaticLyricsEnabled = b(KEY_AUTOMATIC_LYRICS, false),
            showLyricPreview = b(KEY_LYRIC_PREVIEW, true),
            fullScreenCover = b(KEY_FULL_SCREEN_COVER, false),
            fullCoverTopFadeDp = f(KEY_FULL_COVER_TOP_FADE, 44f).coerceIn(0f, 160f),
            fullCoverBottomFade = f(KEY_FULL_COVER_BOTTOM_FADE, .20f).coerceIn(.04f, .6f),
            lyricFontWeight = i(KEY_LYRIC_WEIGHT, 700).coerceIn(100, 900),
            lyricFontPath = s(KEY_LYRIC_FONT_PATH, null),
            usbBitPerfectEnabled = b(KEY_USB_BIT_PERFECT, true),
            liquidGlassEnabled = b(KEY_LIQUID_GLASS, false),
            legacyGlassRenderer = b(KEY_LEGACY_GLASS_RENDERER, false),
            dockMinimize = b(KEY_DOCK_MINIMIZE, true),
            scrollEdgeBar = b(KEY_SCROLL_EDGE_BAR, true),
            hdrHighlights = b(KEY_HDR_HIGHLIGHTS, false),
            dynamicAccentEnabled = b(KEY_DYNAMIC_ACCENT, true),
            playerGlassButtons = b(KEY_PLAYER_GLASS_BUTTONS, true),
            glassPopups = b(KEY_GLASS_POPUPS, true),
            // 以前关掉「弹窗背景模糊」存成整体模糊强度 0，把播放页按钮、底栏的玻璃也一起关了
            popupBlur = b(KEY_POPUP_BLUR, f("glass_blur", 1f) > 0f),
            glassHighlight = f("glass_highlight", 1f),
            glassBlur = f("glass_blur", 1f).takeIf { it > 0f } ?: 1f,
            glassOpacity = f("glass_opacity", 1f),
            glassRefraction = f("glass_refraction", 1f),
            glassGyro = b("glass_gyro", true),
            customBackgroundPath = s(KEY_CUSTOM_BG, null),
            customBackgroundBlur = f(KEY_CUSTOM_BG_BLUR, 0.35f),
            customBackgroundDim = f(KEY_CUSTOM_BG_DIM, 0.35f),
            customBackgroundOnPlayer = b(KEY_CUSTOM_BG_PLAYER, false),
            animeTheme = s(KEY_ANIME_THEME, null).orEmpty(),
            expressiveBeta = b(KEY_EXPRESSIVE_BETA, false),
            playerDesignId = s(KEY_PLAYER_DESIGN, null).orEmpty(),
            themeDesignId = s(KEY_THEME_DESIGN, null).orEmpty(),
            themeAccent = runCatching { preferences.getLong(KEY_THEME_ACCENT, 0L) }.getOrDefault(0L),
            motionCover = b(KEY_MOTION_COVER, true),
            motionBackground = b(KEY_MOTION_BACKGROUND, false),
            beatPulse = b(KEY_BEAT_PULSE, false),
            lyricBlur = b(KEY_LYRIC_BLUR, false),
            lyricPlayedOpacity = f("lyric_played_opacity", .85f),
            lyricWordByWord = b("lyric_word_by_word", true),
            lyricTranslation = b(KEY_LYRIC_TRANSLATION, true),
            lyricRomanization = b(KEY_LYRIC_ROMANIZATION, true),
            lyricSubScale = f(KEY_LYRIC_SUB_SCALE, .5f).coerceIn(.3f, 1f),
            floatingLyrics = b(KEY_FLOATING_LYRICS, false),
            lockScreenPlayer = b(KEY_LOCK_SCREEN_PLAYER, false),
            aodPlayer = b("aod_player", false),
            aodOverSystem = b("aod_over_system", false),
            floatingLyricsMode = s(KEY_FLOATING_LYRICS_MODE, null) ?: "karaoke",
            floatingLyricsLocked = b(KEY_FLOATING_LYRICS_LOCKED, false),
            floatingLyricsColor = i(KEY_FLOATING_LYRICS_COLOR, 0),
            widgetStyle = i(KEY_WIDGET_STYLE, 0),
            widgetFps = f(KEY_WIDGET_FPS, 30f).coerceIn(2f, 240f),
            lyricDoubleTapSeek = b(KEY_LYRIC_DOUBLE_TAP_SEEK, true),
            lyricMvStyle = s(KEY_LYRIC_MV_STYLE, null).orEmpty(),
            showSourceSwitch = b(KEY_SOURCE_SWITCH, true),
            backgroundStyle = s(KEY_BACKGROUND_STYLE, null) ?: "ios",
            usbDirectDriver = b(KEY_USB_DIRECT, false),
            uiStyle = runCatching { UiStyle.valueOf(s(KEY_UI_STYLE, null) ?: UiStyle.IOS.name) }.getOrDefault(UiStyle.IOS),
            layoutMode = s(KEY_LAYOUT_MODE, null)?.takeIf { it in LAYOUT_MODES } ?: "auto",
            albumStyle = s(KEY_ALBUM_STYLE, null)?.takeIf { it in ALBUM_STYLES } ?: "grid",
            albumSort = s(KEY_ALBUM_SORT, null)?.takeIf { it in ALBUM_SORTS } ?: "title",
            albumSortDescending = b(KEY_ALBUM_SORT_DESC, false),
            albumOrder = s(KEY_ALBUM_ORDER, null)?.split('\n')?.filter(String::isNotEmpty).orEmpty(),
            importMinDurationSec = i(KEY_IMPORT_MIN, 30),
            importSkipDuplicates = b(KEY_IMPORT_DUPLICATES, true),
            autoScanFolders = b(KEY_AUTO_SCAN, false),
            autoCompleteMetadata = b(KEY_AUTO_METADATA, true),
            hapticAreas = i(KEY_HAPTIC_AREAS, HapticArea.DEFAULT),
            artworkBackdrop = b(KEY_ARTWORK_BACKDROP, true),
            playerFx = i(KEY_PLAYER_FX, PlayerFx.DEFAULT).let { saved ->
                if (i(KEY_PLAYER_FX_REV, 1) < 2) saved or PlayerFx.GRADUAL_BLUR or PlayerFx.SHREDDER or PlayerFx.GLASS_ICONS or PlayerFx.BOUNCE_CARDS else saved
            },
            playerButtons = i(KEY_PLAYER_BUTTONS, PlayerButtons.DEFAULT),
            notificationLyrics = b(KEY_NOTIFICATION_LYRICS, false),
            bluetoothLyrics = b(KEY_BLUETOOTH_LYRICS, false),
            transitionMode = runCatching { TransitionMode.valueOf(s(KEY_TRANSITION, null) ?: "OFF") }.getOrDefault(TransitionMode.OFF),
            crossfadeSeconds = f(KEY_CROSSFADE, 6f),
            floatOutput = b(KEY_FLOAT_OUTPUT, false),
            eqEnabled = b(KEY_EQ_ENABLED, false),
            eqPreset = s(KEY_EQ_PRESET, null) ?: "flat",
            eqBands = s(KEY_EQ_BANDS, null)?.split(',')?.mapNotNull { it.toFloatOrNull() }
                ?.takeIf { it.size == EqBands.size } ?: List(EqBands.size) { 0f },
            eqPreamp = f(KEY_EQ_PREAMP, 0f),
            balance = f(KEY_BALANCE, 0f),
            monoAudio = b(KEY_MONO, false),
            usbBitDepth = i(KEY_USB_BIT_DEPTH, 0),
            usbDither = b(KEY_USB_DITHER, true),
            usbBufferMs = i(KEY_USB_BUFFER, 240),
            usbVolumeMode = runCatching { UsbVolumeMode.valueOf(s(KEY_USB_VOLUME_MODE, null) ?: "HARDWARE") }.getOrDefault(UsbVolumeMode.HARDWARE),
            usbMaxVolume = i(KEY_USB_MAX_VOLUME, 100),
            usbVolumeSteps = i(KEY_USB_VOLUME_STEPS, 100),
            usbVolumeKeyStep = i(KEY_USB_VOLUME_KEY_STEP, 4),
            usbDsdMode = runCatching { com.olbyine.music.playback.usb.UsbDsdMode.valueOf(s(KEY_USB_DSD_MODE, null) ?: "AUTO") }
                .getOrDefault(com.olbyine.music.playback.usb.UsbDsdMode.AUTO),
            neteaseOnline = b(KEY_NETEASE_ONLINE, true),
            neteaseDownloadQuality = s(KEY_NETEASE_DOWNLOAD_QUALITY, null) ?: "exhigh",
            neteaseDownloadLyrics = b(KEY_NETEASE_DOWNLOAD_LYRICS, true),
            neteaseDownloadCover = b(KEY_NETEASE_DOWNLOAD_COVER, false),
            downloadSkipDuplicates = b(KEY_DOWNLOAD_SKIP_DUPLICATES, false),
            downloadAskDuplicates = b(KEY_DOWNLOAD_ASK_DUPLICATES, true),
            downloadParallel = i(KEY_DOWNLOAD_PARALLEL, DownloadGate.DEFAULT_LIMIT).coerceAtLeast(0),
            cacheLimitMb = i(KEY_CACHE_LIMIT, CacheLimit.DEFAULT_MB).coerceAtLeast(0),
            kuwoQualityWifi = s(KEY_KUWO_QUALITY_WIFI, null) ?: s(KEY_KUWO_QUALITY, "320k") ?: "320k",
            kuwoQualityMobile = s(KEY_KUWO_QUALITY_MOBILE, null) ?: s(KEY_KUWO_QUALITY_WIFI, null) ?: "320k",
            lxPlaybackSource = LxPlaybackSource.normalize(s(KEY_LX_PLAYBACK_SOURCE, null)),
            lxSearchSource = LxSearchSource.normalize(s(KEY_LX_SEARCH_SOURCE, null)),
            openPlayerOnPlay = b(KEY_OPEN_PLAYER_ON_PLAY, true),
            autoPlayOnLaunch = b(KEY_AUTO_PLAY, false),
            autoUpdateCheck = b(KEY_AUTO_UPDATE, true),
            neteaseQualityWifi = s(KEY_NETEASE_QUALITY_WIFI, null) ?: s(KEY_NETEASE_QUALITY, null) ?: "exhigh",
            neteaseQualityMobile = s(KEY_NETEASE_QUALITY_MOBILE, null) ?: s(KEY_NETEASE_QUALITY_WIFI, null) ?: "exhigh",
            playerFullscreen = s(KEY_PLAYER_FULLSCREEN, null) ?: "off",
            keepScreenOn = b(KEY_KEEP_SCREEN_ON, false),
            multiAppPlayback = b(KEY_MULTI_APP_PLAYBACK, false),
            resumeAfterOtherApp = b(KEY_RESUME_AFTER_OTHER_APP, true),
            lockScreenStyle = runCatching { preferences.getString(KEY_LOCK_SCREEN_STYLE, null) }.getOrNull() ?: "classic",
            startPage = s(KEY_START_PAGE, null) ?: "library",
            startLibrarySection = s(KEY_START_LIBRARY_SECTION, null) ?: "ALL",
            startStreamingProvider = s(KEY_START_PROVIDER, null) ?: "netease",
        ).also { com.olbyine.music.playback.AudioEffects.update(it) }
    }

    companion object {
        const val KEY_IMPORT_MIN = "import_min_duration"
        const val KEY_IMPORT_DUPLICATES = "import_skip_duplicates"
        const val KEY_AUTO_SCAN = "auto_scan_folders"
        const val KEY_AUTO_METADATA = "auto_complete_metadata"
        const val KEY_HAPTIC_AREAS = "haptic_areas"
        const val KEY_ARTWORK_BACKDROP = "artwork_backdrop"
        const val KEY_PLAYER_FX = "player_fx"
        const val KEY_PLAYER_BUTTONS = "player_buttons"
        const val KEY_PLAYER_FX_REV = "player_fx_rev"
        const val PLAYER_FX_REV = 2
        const val KEY_NOTIFICATION_LYRICS = "notification_lyrics"
        const val KEY_BLUETOOTH_LYRICS = "bluetooth_lyrics"
        const val KEY_TRANSITION = "transition_mode"
        const val KEY_CROSSFADE = "crossfade_seconds"
        const val KEY_FLOAT_OUTPUT = "float_output"
        const val KEY_EQ_ENABLED = "eq_enabled"
        const val KEY_EQ_PRESET = "eq_preset"
        const val KEY_EQ_BANDS = "eq_bands"
        const val KEY_EQ_PREAMP = "eq_preamp"
        const val KEY_BALANCE = "balance"
        const val KEY_MONO = "mono_audio"
        const val KEY_USB_BIT_DEPTH = "usb_bit_depth"
        const val KEY_USB_DITHER = "usb_dither"
        const val KEY_USB_BUFFER = "usb_buffer_ms"
        const val KEY_USB_VOLUME_MODE = "usb_volume_mode"
        const val KEY_USB_MAX_VOLUME = "usb_max_volume"
        const val KEY_USB_VOLUME_STEPS = "usb_volume_steps"
        const val KEY_USB_VOLUME_KEY_STEP = "usb_volume_key_step"
        const val KEY_USB_DSD_MODE = "usb_dsd_mode"
        const val KEY_NETEASE_ONLINE = "netease_online"
        const val KEY_NETEASE_DOWNLOAD_QUALITY = "netease_download_quality"
        const val KEY_NETEASE_DOWNLOAD_LYRICS = "netease_download_lyrics"
        const val KEY_NETEASE_DOWNLOAD_COVER = "netease_download_cover"
        const val KEY_DOWNLOAD_SKIP_DUPLICATES = "download_skip_duplicates"
        const val KEY_DOWNLOAD_ASK_DUPLICATES = "download_ask_duplicates"
        const val KEY_DOWNLOAD_PARALLEL = "download_parallel"
        const val KEY_CACHE_LIMIT = "cache_limit_mb"
        const val KEY_KUWO_QUALITY = "kuwo_quality"
        const val KEY_KUWO_QUALITY_WIFI = "kuwo_quality_wifi"
        const val KEY_KUWO_QUALITY_MOBILE = "kuwo_quality_mobile"
        const val KEY_LX_PLAYBACK_SOURCE = "lx_playback_source"
        const val KEY_LX_SEARCH_SOURCE = "lx_search_source"
        const val KEY_OPEN_PLAYER_ON_PLAY = "open_player_on_play"
        const val KEY_AUTO_PLAY = "auto_play_on_launch"
        const val KEY_AUTO_UPDATE = "auto_update_check"
        const val KEY_NETEASE_QUALITY = "netease_quality"
        const val KEY_NETEASE_QUALITY_WIFI = "netease_quality_wifi"
        const val KEY_NETEASE_QUALITY_MOBILE = "netease_quality_mobile"
    const val KEY_PLAYER_FULLSCREEN = "player_fullscreen"
    const val KEY_KEEP_SCREEN_ON = "player_keep_screen_on"
    const val KEY_MULTI_APP_PLAYBACK = "multi_app_playback"
    const val KEY_RESUME_AFTER_OTHER_APP = "resume_after_other_app"
    const val KEY_LOCK_SCREEN_STYLE = "lock_screen_style"
    const val KEY_START_PAGE = "start_page"
    const val KEY_START_LIBRARY_SECTION = "start_library_section"
    const val KEY_START_PROVIDER = "start_streaming_provider"
        const val KEY_THEME = "theme"
        const val KEY_LYRIC_SIZE = "lyric_size"
        const val KEY_LYRIC_GAP = "lyric_gap"
        const val KEY_LYRIC_OPACITY = "lyric_opacity"
        const val KEY_LYRIC_OFFSET = "lyric_offset"
    const val KEY_LYRIC_ALIGN = "lyric_align"
        const val KEY_HAPTICS = "haptics"
        const val KEY_STATUS_BAR_LYRICS = "status_bar_lyrics"
        const val KEY_LYRICON_LYRICS = "lyricon_lyrics"
        const val KEY_LOCK_SCREEN_LYRICS = "lock_screen_island_lyrics"
        const val KEY_AUTOMATIC_LYRICS = "automatic_lyrics"
        const val KEY_LYRIC_PREVIEW = "lyric_preview"
        const val KEY_FULL_SCREEN_COVER = "full_screen_cover"
        const val KEY_FULL_COVER_TOP_FADE = "full_cover_top_fade"
        const val KEY_FULL_COVER_BOTTOM_FADE = "full_cover_bottom_fade"
        const val KEY_LYRIC_WEIGHT = "lyric_weight"
        const val KEY_LYRIC_FONT_PATH = "lyric_font_path"
        const val KEY_USB_BIT_PERFECT = "usb_bit_perfect_enabled"
        const val KEY_LIQUID_GLASS = "liquid_glass_enabled"
        const val KEY_LEGACY_GLASS_RENDERER = "legacy_glass_renderer"
        const val KEY_DOCK_MINIMIZE = "dock_minimize"
        const val KEY_SCROLL_EDGE_BAR = "scroll_edge_bar"
        const val KEY_HDR_HIGHLIGHTS = "hdr_highlights"
        const val KEY_DYNAMIC_ACCENT = "dynamic_accent_enabled"
        const val KEY_PLAYER_GLASS_BUTTONS = "player_glass_buttons_v2"
        const val KEY_GLASS_POPUPS = "glass_popups"
        const val KEY_POPUP_BLUR = "popup_blur"
        const val KEY_CUSTOM_BG = "custom_background"
        const val KEY_CUSTOM_BG_BLUR = "custom_background_blur"
        const val KEY_CUSTOM_BG_DIM = "custom_background_dim"
        const val KEY_CUSTOM_BG_PLAYER = "custom_background_player"
        const val KEY_ANIME_THEME = "anime_theme"
        const val KEY_EXPRESSIVE_BETA = "expressive_beta"
        const val KEY_PLAYER_DESIGN = "player_design"
        const val KEY_THEME_DESIGN = "theme_design"
        const val KEY_THEME_ACCENT = "theme_accent"
        const val KEY_MOTION_COVER = "motion_cover"
        const val KEY_MOTION_BACKGROUND = "motion_background"
        const val KEY_BEAT_PULSE = "beat_pulse"
        const val KEY_BEAT_PULSE_RESET = "beat_pulse_reset_v1"
        const val KEY_LYRIC_BLUR = "lyric_blur"
        const val KEY_LYRIC_TRANSLATION = "lyric_translation"
        const val KEY_LYRIC_ROMANIZATION = "lyric_romanization"
        const val KEY_LYRIC_SUB_SCALE = "lyric_sub_scale"
        const val KEY_FLOATING_LYRICS = "floating_lyrics"
        const val KEY_LOCK_SCREEN_PLAYER = "lock_screen_player"
        const val KEY_FLOATING_LYRICS_MODE = "floating_lyrics_mode"
        const val KEY_FLOATING_LYRICS_LOCKED = "floating_lyrics_locked"
        const val KEY_FLOATING_LYRICS_COLOR = "floating_lyrics_color"
        const val KEY_WIDGET_STYLE = "widget_style"
        const val KEY_WIDGET_FPS = "widget_fps"
        const val KEY_LYRIC_DOUBLE_TAP_SEEK = "lyric_double_tap_seek"
        const val KEY_LYRIC_MV_STYLE = "lyric_mv_style"
        const val KEY_SOURCE_SWITCH = "player_source_switch"
        const val KEY_PLAY_SHUFFLE = "play_shuffle"
        const val KEY_PLAY_REPEAT = "play_repeat"
        const val KEY_BACKGROUND_STYLE = "background_style"
        const val KEY_UI_STYLE = "ui_style"
        const val KEY_LAYOUT_MODE = "layout_mode"
        const val KEY_ALBUM_STYLE = "album_style"
        val LAYOUT_MODES = setOf("auto", "phone", "tablet")
        val ALBUM_STYLES = setOf("grid", "coverflow", "sphere")
        const val KEY_ALBUM_SORT = "album_sort"
        const val KEY_ALBUM_SORT_DESC = "album_sort_desc"
        const val KEY_ALBUM_ORDER = "album_order"
        val ALBUM_SORTS = setOf("custom", "title", "artist", "year", "recent", "plays", "tracks")
        const val KEY_USB_DIRECT = "usb_direct_driver"
    }
}
