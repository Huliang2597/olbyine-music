package com.olbyine.music.ui

import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.runtime.derivedStateOf
import com.itos.coui.backdrop.couiBackdrop
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.TabletAndroid
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileDownloadDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SettingsInputComponent
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.olbyine.music.BuildConfig
import com.olbyine.music.MainUiState
import com.olbyine.music.MainViewModel
import com.olbyine.music.OutputMode
import com.olbyine.music.R
import com.olbyine.music.data.AppleMusicSettings
import com.olbyine.music.data.EqBands
import com.olbyine.music.data.HapticArea
import com.olbyine.music.data.NeteaseClient
import com.olbyine.music.data.ThemeMode
import com.olbyine.music.data.TransitionMode
import com.olbyine.music.data.UiStyle
import com.olbyine.music.data.UsbVolumeMode
import com.olbyine.music.outputMode
import com.olbyine.music.playback.LyricsWidgetProvider
import com.olbyine.music.playback.UsbBitPerfectStatus
import com.olbyine.music.playback.usb.UsbDriverState
import com.olbyine.music.playback.usb.UsbDriverStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

private enum class SettingsPage(val title: String, val subtitle: String, val icon: ImageVector) {
    // 首页的大类，像手机设置一样按用途归类；点进去是这一类相关的全部设置
    DISPLAY("显示", "界面风格、布局、玻璃材质、播放页画面与特效、全屏", Icons.Rounded.Palette),
    PERSONAL("个性化", "锁屏播放、主题与强调色、主题设计、背景与二次元主题、播放页设计、应用图标", Icons.Rounded.Brush),
    PLAYBACK("播放", "默认启动页、播放页行为、定时关闭、多应用播放、歌曲过渡", Icons.Rounded.PlayCircle),
    LYRIC_HUB("歌词", "字号字重、时间偏移、在线歌词、通知栏 / 桌面 / 车载歌词", Icons.Rounded.Lyrics),
    SOUND("声音", "均衡器、输出模式、USB 独占驱动与位完美", Icons.Rounded.Equalizer),
    MUSIC("音乐与服务", "曲库与导入、网易云 / 洛雪 / Apple Music / WebDAV、下载管理", Icons.Rounded.LibraryMusic),
    SYSTEM("系统", "触感反馈、备份与恢复、诊断日志、关于", Icons.Rounded.Info),
    APPEARANCE("外观与风格", "界面风格、主题、玻璃材质、背景与应用图标", Icons.Rounded.Palette),
    GLASS(GlassPageTitle, GlassPageDescription, Icons.Rounded.BlurOn),
    PLAYER("播放页", "动态封面、律动背景、玻璃按钮", Icons.Rounded.PlayCircle),
    LOCKSCREEN("锁屏播放", "动态预览选样式、律动频谱调节、自己设计锁屏", Icons.Rounded.ScreenLockPortrait),
    PLAYER_DESIGN("播放页设计", "像设计锁屏一样拼出整页播放界面，支持导入导出", Icons.Rounded.Brush),
    THEME_DESIGN("主题设计", "自己做应用背景与强调色，可用二次元场景、图片和动效图层", Icons.Rounded.Palette),
    WORKSHOP("创意工坊", "浏览、下载、分享主题 / 播放页 / 锁屏设计", Icons.Rounded.Storefront),
    PLAYER_BUTTONS("自定义播放页", "逐个开关播放页上的按钮，关闭后该位置留空、其他按钮不挪动", Icons.Rounded.Tune),
    LYRICS("歌词", "字号字重、时间偏移、高亮位置、自动匹配", Icons.Rounded.Lyrics),
    LYRIC_OUTPUT("歌词外显", "通知栏、状态栏、桌面小组件与车载歌词", Icons.Rounded.Notifications),
    TRANSITION("歌曲过渡", "像 Apple Music 一样自动衔接下一首", Icons.Rounded.SwapHoriz),
    AUDIO("音频输出", "输出模式、USB 独占驱动与位完美", Icons.Rounded.Usb),
    EQUALIZER("均衡器", "10 段均衡、预设、声道平衡", Icons.Rounded.Equalizer),
    LIBRARY("曲库与导入", "过滤视频和短音频、去重、自动补全信息", Icons.Rounded.LibraryMusic),
    ONLINE("在线服务", "网易云账号、Apple Music、WebDAV、监听其他播放器", Icons.Rounded.Cloud),
    DOWNLOADS("下载管理", "已下载的歌曲、占用空间与删除", Icons.Rounded.FileDownloadDone),
    BACKUP("备份与恢复", "把配置和登录信息导出，或备份到 WebDAV", Icons.Rounded.Backup),
    HAPTICS("触感反馈", "选择哪些操作带震动", Icons.Rounded.Vibration),
    DIAGNOSTICS("诊断日志", "重现问题、保存日志以便排查", Icons.Rounded.BugReport),
    ABOUT("关于", "版本与开源许可", Icons.Rounded.Info),
}

private val SettingsSections = listOf(
    "" to listOf(SettingsPage.DISPLAY, SettingsPage.PERSONAL),
    "" to listOf(SettingsPage.PLAYBACK, SettingsPage.LYRIC_HUB, SettingsPage.SOUND),
    "" to listOf(SettingsPage.MUSIC),
    "" to listOf(SettingsPage.SYSTEM),
)

/** 大类页里只画这些分组（其余分组归到别的大类里）。为空表示不过滤。 */
private val LocalSettingsOnly = androidx.compose.runtime.staticCompositionLocalOf<Set<String>?> { null }

@Composable
private fun OnlyGroups(vararg titles: String, content: @Composable () -> Unit) {
    val only = remember(*titles) { titles.toSet() }
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsOnly provides only, content = content)
}

@Composable
internal fun SettingsScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    bottomContentPadding: Dp,
    onImportFont: () -> Unit,
    onPickBackground: () -> Unit,
    onExternalLyrics: () -> Unit,
    onNeteaseLogin: () -> Unit,
) {
    // 返回栈：首页 → 大类 → 具体页面 → 再下一级（如创意工坊）
    var route by rememberSaveable { mutableStateOf("") }
    val stack = remember(route) { route.split(',').filter(String::isNotEmpty).mapNotNull { name -> SettingsPage.entries.firstOrNull { it.name == name } } }
    val closePage = { route = stack.dropLast(1).joinToString(",") { it.name } }
    val homeScroll = rememberSaveable(saver = androidx.compose.foundation.ScrollState.Saver) { androidx.compose.foundation.ScrollState(0) }
    val haptics = rememberHaptics()
    // 搜索词放在这一层，点进结果再返回时还在
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var highlight by remember { mutableStateOf<SettingsHighlight?>(null) }
    LaunchedEffect(highlight) {
        if (highlight != null) {
            kotlinx.coroutines.delay(3_200)
            highlight = null
        }
    }
    val openResult: (List<SettingsPage>, SettingsSearchEntry?) -> Unit = { path, entry ->
        haptics.light(HapticArea.MENUS)
        highlight = entry?.let { SettingsHighlight(it.title, it.group, System.nanoTime()) }
        route = path.joinToString(",") { it.name }
    }
    androidx.compose.runtime.key(route) {
        BackHandler(enabled = stack.isNotEmpty() && state.destination == com.olbyine.music.AppDestination.SETTINGS) { closePage() }
    }
    val material = LocalStyleSpec.current.style == UiStyle.MATERIAL
    val axis = with(androidx.compose.ui.platform.LocalDensity.current) { 30.dp.roundToPx() }
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsHighlight provides highlight) {
    AnimatedContent(
        targetState = stack,
        transitionSpec = {
            val forward = targetState.size > initialState.size
            if (material) {
                (slideInHorizontally(tween(300, easing = OlbyineTokens.Motion.easeInOut)) { if (forward) axis else -axis } + fadeIn(tween(210, delayMillis = 90)))
                    .togetherWith(slideOutHorizontally(tween(300, easing = OlbyineTokens.Motion.easeInOut)) { if (forward) -axis else axis } + fadeOut(tween(90)))
            } else {
                (slideInHorizontally(tween(340, easing = OlbyineTokens.Motion.drawer)) { if (forward) it else -it / 4 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(340, easing = OlbyineTokens.Motion.drawer)) { if (forward) -it / 4 else it } + fadeOut(tween(220)))
            }
        },
        label = "settings-page",
    ) { shownStack ->
        val shown = shownStack.lastOrNull()
        val go: (SettingsPage) -> Unit = { next ->
            haptics.light(HapticArea.MENUS)
            route = (shownStack + next).joinToString(",") { it.name }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            LocalPageSettled provides (LocalPageSettled.current && shownStack == stack && settled()),
        ) {
        if (shown == null) {
            // 用这一层自己的栈去推，连点两下也只进一层
            SettingsHome(state, bottomContentPadding, homeScroll, go, searchQuery, { searchQuery = it }, openResult)
        } else {
            SettingsSubPage(shown.title, bottomContentPadding, onBack = closePage) {
                when (shown) {
                    SettingsPage.DISPLAY, SettingsPage.PERSONAL, SettingsPage.PLAYBACK, SettingsPage.LYRIC_HUB,
                    SettingsPage.SOUND, SettingsPage.MUSIC, SettingsPage.SYSTEM ->
                        CategoryPage(shown, state, viewModel, onPickBackground, onImportFont, go)
                    SettingsPage.APPEARANCE -> AppearancePage(state, viewModel, onPickBackground) { go(SettingsPage.GLASS) }
                    SettingsPage.GLASS -> GlassPage(state, viewModel)
                    SettingsPage.PLAYER -> PlayerSettingsPage(state, viewModel) { go(SettingsPage.PLAYER_BUTTONS) }
                    SettingsPage.PLAYER_BUTTONS -> PlayerButtonsPage(state, viewModel)
                    SettingsPage.LOCKSCREEN -> LockScreenSettingsPage(state, viewModel)
                    SettingsPage.PLAYER_DESIGN -> CustomDesignPage(state, viewModel, PURPOSE_PLAYER) { go(SettingsPage.WORKSHOP) }
                    SettingsPage.THEME_DESIGN -> CustomDesignPage(state, viewModel, PURPOSE_THEME) { go(SettingsPage.WORKSHOP) }
                    SettingsPage.WORKSHOP -> WorkshopPage(state, viewModel)
                    SettingsPage.LYRICS -> LyricsSettingsPage(state, viewModel, onImportFont)
                    SettingsPage.LYRIC_OUTPUT -> LyricOutputPage(state, viewModel)
                    SettingsPage.TRANSITION -> TransitionPage(state, viewModel)
                    SettingsPage.AUDIO -> AudioPage(state, viewModel)
                    SettingsPage.EQUALIZER -> EqualizerPage(state, viewModel)
                    SettingsPage.LIBRARY -> LibrarySettingsPage(state, viewModel)
                    SettingsPage.ONLINE -> OnlineSettingsPage(state, viewModel, onExternalLyrics, onNeteaseLogin)
                    SettingsPage.HAPTICS -> HapticsPage(state, viewModel)
                    SettingsPage.DOWNLOADS -> DownloadManagerPage(viewModel)
                    SettingsPage.BACKUP -> BackupPage(viewModel)
                    SettingsPage.DIAGNOSTICS -> DiagnosticPage(viewModel)
                    SettingsPage.ABOUT -> AboutPage(state, viewModel)
                }
            }
        }
        }
    }
    }
}

/** 搜索结果点进去时走的路径：首页大类 → 具体页面。旧的合并页（外观、播放页等）不单独列出。 */
private fun pagePath(page: SettingsPage): List<SettingsPage>? = when (page) {
    SettingsPage.DISPLAY, SettingsPage.PERSONAL, SettingsPage.PLAYBACK, SettingsPage.LYRIC_HUB,
    SettingsPage.SOUND, SettingsPage.MUSIC, SettingsPage.SYSTEM -> listOf(page)
    SettingsPage.LOCKSCREEN, SettingsPage.THEME_DESIGN, SettingsPage.PLAYER_DESIGN, SettingsPage.PLAYER_BUTTONS, SettingsPage.WORKSHOP ->
        listOf(SettingsPage.PERSONAL, page)
    SettingsPage.GLASS -> listOf(SettingsPage.DISPLAY, page)
    SettingsPage.EQUALIZER -> listOf(SettingsPage.SOUND, page)
    SettingsPage.ONLINE, SettingsPage.DOWNLOADS -> listOf(SettingsPage.MUSIC, page)
    SettingsPage.HAPTICS, SettingsPage.BACKUP, SettingsPage.DIAGNOSTICS, SettingsPage.ABOUT -> listOf(SettingsPage.SYSTEM, page)
    else -> null
}

private class SettingsResult(
    val title: String,
    val description: String,
    val trail: String,
    val icon: ImageVector,
    val path: List<SettingsPage>,
    val entry: SettingsSearchEntry?,
    val score: Int,
)

private fun searchSettings(query: String): List<SettingsResult> {
    if (query.isBlank()) return emptyList()
    val pages = SettingsPage.entries.mapNotNull { page ->
        val path = pagePath(page) ?: return@mapNotNull null
        val trail = path.dropLast(1).joinToString(" › ") { it.title }.ifEmpty { "设置" }
        val score = settingsMatchScore(query, page.title, page.subtitle, trail) ?: return@mapNotNull null
        SettingsResult(page.title, page.subtitle, trail, page.icon, path, null, score)
    }
    val items = SettingsSearchIndex.mapNotNull { entry ->
        val path = entry.path.mapNotNull { name -> SettingsPage.entries.firstOrNull { it.name == name } }
        if (path.size != entry.path.size) return@mapNotNull null
        val trail = (path.map { it.title } + listOfNotNull(entry.group?.takeIf(String::isNotBlank))).joinToString(" › ")
        val score = settingsMatchScore(query, entry.title, entry.description, trail) ?: return@mapNotNull null
        SettingsResult(entry.title, entry.description, trail, path.last().icon, path, entry, score)
    }
    // 页面排在同分的设置项前面
    return (pages + items).sortedBy { it.score }
}

/**
 * 搜索跳转过来时：滚动到这一项并闪两下底色。分组标题对不上时（同名设置在别的分组里）不处理。
 */
@Composable
private fun Modifier.settingsSearchTarget(title: String): Modifier {
    val target = LocalSettingsHighlight.current
    val group = LocalSettingsGroupTitle.current
    val hit = target != null && target.title == title && (target.group == null || target.group == group)
    if (!hit) return this
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val flash = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(target!!.token) {
        // 等页面切换动画走完再滚，不然会滚到动画中途的位置
        kotlinx.coroutines.delay(380)
        requester.bringIntoView()
        repeat(2) {
            flash.animateTo(1f, tween(260))
            flash.animateTo(0f, tween(520))
        }
    }
    val tint = MaterialTheme.colorScheme.primary
    return this
        .bringIntoViewRequester(requester)
        .drawBehind { drawRect(tint.copy(alpha = .16f * flash.value)) }
}

/**
 * 大类页：把相关设置从原来各页里按分组挑出来放在一起，
 * 内容多的（锁屏、设计、在线服务等）以入口形式放在这一类里，点进去是完整的原页面。
 */
@Composable
private fun CategoryPage(
    category: SettingsPage,
    state: MainUiState,
    viewModel: MainViewModel,
    onPickBackground: () -> Unit,
    onImportFont: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
) {
    val compact = LocalStyleSpec.current.style == UiStyle.IOS
    val links: @Composable (List<SettingsPage>) -> Unit = { pages ->
        SettingsGroup("") {
            pages.forEachIndexed { index, page ->
                if (index > 0) GroupDivider()
                NavRow(page.icon, page.title, page.subtitle, badge = badgeFor(page, state), compact = compact) { onOpen(page) }
            }
        }
    }
    when (category) {
        SettingsPage.DISPLAY -> {
            OnlyGroups("界面风格", "布局", "材质", "玻璃参数") { AppearancePage(state, viewModel, onPickBackground) { onOpen(SettingsPage.GLASS) } }
            OnlyGroups("封面与背景", "控件", "特效（来自 React Bits）", "全屏") { PlayerSettingsPage(state, viewModel) { onOpen(SettingsPage.PLAYER_BUTTONS) } }
            OnlyGroups("实验功能") { AppearancePage(state, viewModel, onPickBackground) { onOpen(SettingsPage.GLASS) } }
        }
        SettingsPage.PERSONAL -> {
            links(listOf(SettingsPage.LOCKSCREEN, SettingsPage.THEME_DESIGN, SettingsPage.PLAYER_DESIGN, SettingsPage.PLAYER_BUTTONS, SettingsPage.WORKSHOP))
            OnlyGroups("主题", "自定义背景", "二次元主题", "应用图标") { AppearancePage(state, viewModel, onPickBackground) { onOpen(SettingsPage.GLASS) } }
        }
        SettingsPage.PLAYBACK -> {
            OnlyGroups("启动") { AppearancePage(state, viewModel, onPickBackground) { onOpen(SettingsPage.GLASS) } }
            OnlyGroups("播放", "屏幕", "多应用播放") { PlayerSettingsPage(state, viewModel) { onOpen(SettingsPage.PLAYER_BUTTONS) } }
            TransitionPage(state, viewModel)
        }
        SettingsPage.LYRIC_HUB -> {
            LyricsSettingsPage(state, viewModel, onImportFont)
            LyricOutputPage(state, viewModel)
        }
        SettingsPage.SOUND -> {
            links(listOf(SettingsPage.EQUALIZER))
            AudioPage(state, viewModel)
        }
        SettingsPage.MUSIC -> {
            links(listOf(SettingsPage.ONLINE, SettingsPage.DOWNLOADS))
            LibrarySettingsPage(state, viewModel)
        }
        SettingsPage.SYSTEM -> links(listOf(SettingsPage.HAPTICS, SettingsPage.BACKUP, SettingsPage.DIAGNOSTICS, SettingsPage.ABOUT))
        else -> Unit
    }
}

@Composable
private fun SettingsHome(
    state: MainUiState,
    bottomContentPadding: Dp,
    scroll: androidx.compose.foundation.ScrollState,
    onOpen: (SettingsPage) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onResult: (List<SettingsPage>, SettingsSearchEntry?) -> Unit,
) {
    val couiSource = rememberCouiPageSource()
    val source = if (couiSource == null) rememberBackdropSource() else null
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    // 底色也录进取景源里：顶栏、底栏直接读这一层，颜色和页面一致
    val ground = groupedPage()
    val inSource = source != null && LocalGlasmio.current
    OfferBarSource(source.takeIf { inSource }, depth = 1)
    BounceUnder(remember { io.github.neoruaa.glasmio.glass.GlasmioHeaderOverscroll() }) {
    Box(Modifier.fillMaxSize().then(if (inSource) Modifier else ground)) {
        // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
        Box(Modifier.fillMaxSize().then(when {
            couiSource != null -> Modifier.couiBackdrop(couiSource).sharedRaster(null, true)
            source != null -> Modifier.headerContentSource(source).then(if (inSource) ground else Modifier)
            else -> Modifier
        })) {
        Column(
            Modifier.fillMaxSize()
                .pageVerticalScroll(scroll)
                .padding(keyboardPadding(bottom = bottomContentPadding + 28.dp)),
        ) {
            if (couiSource != null) Spacer(Modifier.statusBarsPadding().height(couiSettingsHeight(home = true)))
            else ScreenHeader("设置", "Olbyine ${BuildConfig.VERSION_NAME}")
            val spec = LocalStyleSpec.current
            val focus = androidx.compose.ui.platform.LocalFocusManager.current
            Row(Modifier.fillMaxWidth().padding(horizontal = spec.cardMargin).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OlbyineSearchField(query, onQuery, "搜索设置", Modifier.weight(1f))
                AnimatedVisibility(
                    query.isNotEmpty(),
                    enter = fadeIn() + androidx.compose.animation.expandHorizontally(),
                    exit = fadeOut() + androidx.compose.animation.shrinkHorizontally(),
                ) {
                    if (vendorSettings()) {
                        VendorSearchCancel { onQuery(""); focus.clearFocus() }
                    } else Text(
                        "取消",
                        Modifier.padding(start = 12.dp).clip(RoundedCornerShape(8.dp)).clickable { onQuery(""); focus.clearFocus() }.padding(4.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = controlAccent(),
                    )
                }
            }
            val compact = spec.style == UiStyle.IOS
            val results = remember(query) { searchSettings(query) }
            androidx.compose.animation.AnimatedContent(
                targetState = query.isBlank(),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "settings-search",
            ) { browsing ->
                Column {
                    if (browsing) {
                        StyleCard(state) { onOpen(SettingsPage.DISPLAY) }
                        SettingsSections.forEach { (title, pages) ->
                            SettingsGroup(title) {
                                pages.forEachIndexed { index, page ->
                                    if (index > 0) GroupDivider()
                                    NavRow(page.icon, page.title, page.subtitle, badge = badgeFor(page, state), compact = compact) { onOpen(page) }
                                }
                            }
                        }
                    } else if (results.isEmpty()) {
                        Text(
                            "没有找到「${query.trim()}」相关的设置",
                            Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        SettingsGroup("${results.size} 项结果") {
                            results.forEachIndexed { index, result ->
                                if (index > 0) GroupDivider()
                                SearchResultRow(result) {
                                    focus.clearFocus()
                                    onResult(result.path, result.entry)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        if (vendorSettings()) VendorSettingsBar("设置", scroll, couiSource, source)
        else if (source != null) CompactTitleBar("设置", source, scroll, statusBarPx)
    }
    }
}

@Composable
private fun SearchResultRow(result: SettingsResult, onClick: () -> Unit) {
    if (vendorSettings()) return VendorSetting(
        result.title, listOf(result.trail, result.description).filter(String::isNotBlank).joinToString("\n"),
        onClick = onClick, icon = { IconTile(result.icon) }, end = { VendorNext() },
    )
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(result.icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(result.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(result.trail, style = MaterialTheme.typography.labelSmall, color = if (iosLook()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (result.description.isNotBlank()) {
                Text(result.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        StyledIcon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (iosLook()) .6f else 1f))
    }
}

private fun badgeFor(page: SettingsPage, state: MainUiState): String? {
    val settings = state.settings
    return when (page) {
        SettingsPage.EQUALIZER -> if (settings.eqEnabled) EqBands.label(settings.eqPreset) else "关"
        SettingsPage.TRANSITION -> settings.transitionMode.label
        SettingsPage.AUDIO -> settings.outputMode().label
        SettingsPage.APPEARANCE, SettingsPage.DISPLAY -> settings.uiStyle.label
        SettingsPage.SOUND -> settings.outputMode().label
        SettingsPage.LOCKSCREEN -> if (settings.lockScreenPlayer) LockStyle.of(settings.lockScreenStyle).title else "关"
        else -> null
    }
}

@Composable
private fun SettingsSubPage(title: String, bottomContentPadding: Dp, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val couiSource = rememberCouiPageSource()
    val source = if (couiSource == null) rememberBackdropSource() else null
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    // 底色也录进取景源里：顶栏、底栏直接读这一层，颜色和页面一致
    val ground = groupedPage()
    val inSource = source != null && LocalGlasmio.current
    OfferBarSource(source.takeIf { inSource }, depth = 1)
    BounceUnder(remember { io.github.neoruaa.glasmio.glass.GlasmioHeaderOverscroll() }) {
    Box(Modifier.fillMaxSize().then(if (inSource) Modifier else ground)) {
        // 取景源单独占一个节点：和滚动列表同一个节点时，每滚一帧系统都会当成取景源移动了，采样它的玻璃全部跟着重建
        Box(Modifier.fillMaxSize().then(when {
            couiSource != null -> Modifier.couiBackdrop(couiSource).sharedRaster(null, true)
            source != null -> Modifier.headerContentSource(source).then(if (inSource) ground else Modifier)
            else -> Modifier
        })) {
        Column(
            Modifier.fillMaxSize()
                .pageVerticalScroll(scroll)
                .padding(bottom = bottomContentPadding + 28.dp),
        ) {
            if (couiSource != null) {
                Spacer(Modifier.statusBarsPadding().height(couiSettingsHeight(home = false)))
            } else {
                Spacer(Modifier.statusBarsPadding().height(56.dp))
                if (miuixStyle()) VendorSettingsTitle(title) else Text(
                    title,
                    Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            content()
        }
        }
        if (vendorSettings()) VendorSettingsBar(title, scroll, couiSource, source, onBack)
        else if (source != null) CompactTitleBar(title, source, scroll, statusBarPx, onBack = onBack)
    }
    }
}

@Composable
private fun CompactTitleBar(
    title: String,
    source: BackdropSource,
    scroll: androidx.compose.foundation.ScrollState,
    statusBarPx: Int,
    onBack: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val threshold = with(density) { 56.dp.toPx() }
    val barAlpha by androidx.compose.runtime.rememberUpdatedState(rememberBarAlpha(28.dp) { scroll.value.toFloat() })
    val dynamics = remember(scroll) { GlassDynamics(materialAlpha = { barAlpha() }) }
    val statusBar = with(density) { statusBarPx.toDp() }
    val scrollEdge = scrollEdgeBar()
    if (scrollEdge) {
        val bounce = io.github.neoruaa.glasmio.glass.LocalGlasmioHeaderOverscroll.current
        val covered by remember(scroll, bounce) { derivedStateOf { scroll.value > 4 || bounce?.visible == true } }
        ScrollEdge(source, statusBar + 52.dp, statusBar, rememberHeaderReveal(covered))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(statusBar + 52.dp + BarEdge)
            .then(if (scrollEdge) Modifier else Modifier.glass(source, frostedBarStyle(), dynamics = dynamics)),
    ) {
        if (onBack != null) {
            GlassFrom(source) {
            GhostIconButton(
                Icons.AutoMirrored.Rounded.ArrowBack,
                "返回",
                onBack,
                Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 4.dp + BarEdge),
                glass = true,
            )
            }
        }
        Text(
            title,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp + BarEdge)
                .barTitle(soft = LocalGlasmio.current) { (scroll.value - threshold * .6f) / (threshold * .6f) },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun AppearancePage(state: MainUiState, viewModel: MainViewModel, onPickBackground: () -> Unit, onOpenGlass: () -> Unit) {
    val settings = state.settings
    SettingsGroup("实验功能") {
        SettingSwitch(
            Icons.Rounded.Science, "Material 3 Expressive（Beta）",
            "按 Android 17 的 Material 3 Expressive 规范重新绘制界面：分层的容器色、更粗的标题字重、更大的圆角、更舒展的动效，锁屏界面也可随屏幕旋转。仍在测试中，较低版本系统如出现显示异常，关掉即可恢复原样",
            settings.expressiveBeta, viewModel::setExpressiveBeta,
        )
    }
    SettingsGroup("界面风格") {
        StylePicker(settings.uiStyle, viewModel::setUiStyle)
        GroupDivider()
        SettingSwitch(
            Icons.Rounded.SwapHoriz, LegacyGlassTitle, LegacyGlassDescription,
            settings.legacyGlassRenderer, viewModel::setLegacyGlassRenderer,
        )
    }
    SettingsGroup("启动") {
        ChoiceRow(
            Icons.Rounded.Home, "默认启动页", "打开应用时先进入的页面",
            listOf("library" to "音乐库", "streaming" to "流媒体"), settings.startPage, viewModel::setStartPage,
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = settings.startPage == "library",
            enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)) + expandVertically(tween(240, easing = OlbyineTokens.Motion.easeOut)),
            exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + shrinkVertically(tween(200, easing = OlbyineTokens.Motion.easeOut)),
        ) {
            Column {
                GroupDivider()
                ChoiceRow(
                    Icons.Rounded.LibraryMusic, "默认分类", "进入音乐库时默认显示的分类",
                    listOf(
                        "ALL" to "全部歌曲",
                        "FAVORITES" to "收藏",
                        "ALBUMS" to "专辑",
                        "COMPOSERS" to "作曲人",
                        "FOLDERS" to "文件夹",
                        "PLAYLISTS" to "歌单",
                    ),
                    settings.startLibrarySection, viewModel::setStartLibrarySection,
                )
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = settings.startPage == "streaming",
            enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)) + expandVertically(tween(240, easing = OlbyineTokens.Motion.easeOut)),
            exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + shrinkVertically(tween(200, easing = OlbyineTokens.Motion.easeOut)),
        ) {
            Column {
                GroupDivider()
                ChoiceRow(
                    Icons.Rounded.Cloud, "默认流媒体", "启动时自动打开哪个流媒体来源",
                    listOf(
                        "netease" to "网易云",
                        "kuwo" to "洛雪",
                        "soundcloud" to "SoundCloud",
                        "navidrome" to "Navidrome",
                    ),
                    settings.startStreamingProvider, viewModel::setStartStreamingProvider,
                )
            }
        }
        GroupDivider()
        SettingSwitch(Icons.Rounded.PlayCircle, "启动软件时自动播放", "打开软件后，接着上次的歌和进度继续播放",
            settings.autoPlayOnLaunch, viewModel::setAutoPlayOnLaunch)
    }
    SettingsGroup("布局") {
        ChoiceRow(
            Icons.Rounded.TabletAndroid, "布局模式", "平板：iPad 式侧边栏导航，横屏时播放页左边控制、右边歌词；手机竖屏也可开启（侧边栏收为图标栏）。自动：窗口够宽（平板、手机横屏）时用平板布局",
            listOf("auto" to "自动", "phone" to "手机", "tablet" to "平板"), settings.layoutMode, viewModel::setLayoutMode,
        )
        GroupDivider()
        ChoiceRow(
            Icons.Rounded.ViewCarousel, "专辑样式", "网格；Cover Flow：封面叠成一摞放在毛玻璃上，滑动翻页；球形：专辑铺在一个可以拖着转的球面上，点正对你的封面打开。单曲列表的「磁贴墙」视图在音乐库右上角的分类与排序菜单里",
            listOf("grid" to "网格", "coverflow" to "Cover Flow", "sphere" to "球形"), settings.albumStyle, viewModel::setAlbumStyle,
        )
        GroupDivider()
        SettingSwitch(Icons.Rounded.UnfoldLess, DockMinimizeTitle, DockMinimizeDescription, settings.dockMinimize, viewModel::setDockMinimize)
        GroupDivider()
        ChoiceRow(
            Icons.Rounded.VerticalAlignTop, TopBarEffectTitle, TopBarEffectDescription,
            listOf("edge" to "滚动边缘", "blur" to "渐进模糊"), if (settings.scrollEdgeBar) "edge" else "blur",
        ) { viewModel.setScrollEdgeBar(it == "edge") }
    }
    SettingsGroup("主题") {
        ThemePicker(settings.themeMode, viewModel::setThemeMode)
        androidx.compose.animation.AnimatedVisibility(
            visible = settings.uiStyle == UiStyle.MATERIAL,
            enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)) + expandVertically(tween(240, easing = OlbyineTokens.Motion.easeOut)),
            exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + shrinkVertically(tween(200, easing = OlbyineTokens.Motion.easeOut)),
        ) {
            Column {
                GroupDivider()
                ColorSourcePicker(settings.dynamicAccentEnabled, viewModel::setDynamicAccentEnabled)
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = settings.uiStyle != UiStyle.MATERIAL,
            enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)) + expandVertically(tween(240, easing = OlbyineTokens.Motion.easeOut)),
            exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + shrinkVertically(tween(200, easing = OlbyineTokens.Motion.easeOut)),
        ) {
            Column {
                GroupDivider()
                Text(
                    "${settings.uiStyle.label} 风格使用该系统自己的配色；莫奈取色只在「原生 Android」风格下生效",
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    SettingsGroup("材质") {
        SettingSwitch(Icons.Rounded.BlurOn, "液态玻璃", "底栏与迷你播放器使用透镜折射、色散和高光；关闭时为毛玻璃",
            settings.liquidGlassEnabled, viewModel::setLiquidGlassEnabled)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Layers, "液态玻璃小弹窗", "菜单与小弹窗使用液态玻璃；关闭时为毛玻璃",
            settings.glassPopups, viewModel::setGlassPopups)
        GroupDivider()
        SettingSwitch(Icons.Rounded.BlurOff, "弹窗背景模糊",
            if (LocalStyleSpec.current.legacyMaterial) "老版原生 Android 使用实色弹窗，切回新版后沿用这里的设置"
            else "在 Android 12 及以上使用 GPU 虚化菜单、弹窗和底部面板背后的内容",
            settings.popupBlur, viewModel::setPopupBlur)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Wallpaper, "封面毛玻璃背景", "音乐库、网易云和设置的背景使用正在播放歌曲封面的高斯模糊，卡片半透明",
            settings.artworkBackdrop, viewModel::setArtworkBackdrop)
        GroupDivider()
        SettingSwitch(Icons.Rounded.LightMode, HdrHighlightsTitle, HdrHighlightsDescription, settings.hdrHighlights, viewModel::setHdrHighlights)
    }
    SettingsGroup("玻璃参数") {
        LinkRow(Icons.Rounded.BlurOn, GlassPageTitle, GlassPageDescription, onClick = onOpenGlass)
    }
    SettingsGroup("二次元主题") {
        AnimeThemePicker(settings.animeTheme, viewModel::setAnimeTheme)
        Text(
            if (settings.customBackgroundPath != null) "已设置自定义背景时，二次元主题只改配色，背景仍用你的图"
            else "背景插画全部由程序绘制，固定主题配色；选「关闭」恢复跟随封面取色",
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SettingsGroup("自定义背景") {
        BackgroundRow(settings.customBackgroundPath, onPickBackground, viewModel::clearCustomBackground)
        if (settings.customBackgroundPath != null) {
            SliderRow("模糊", { "${(it * 100).roundToInt()}%" }, settings.customBackgroundBlur, 0f..1f, onValue = viewModel::setCustomBackgroundBlur)
            SliderRow("压暗", { "${(it * 100).roundToInt()}%" }, settings.customBackgroundDim, 0f..0.8f, onValue = viewModel::setCustomBackgroundDim)
            Spacer(Modifier.height(6.dp))
            GroupDivider()
            SettingSwitch(Icons.Rounded.Wallpaper, "用于播放页", "以这张图代替播放页的流动封面背景",
                settings.customBackgroundOnPlayer, viewModel::setCustomBackgroundOnPlayer)
        }
    }
    SettingsGroup("应用图标") { AppIconPicker() }
}

@Composable
private fun PlayerSettingsPage(state: MainUiState, viewModel: MainViewModel, onOpenButtons: () -> Unit) {
    val settings = state.settings
    SettingsGroup("自定义") {
        LinkRow(
            Icons.Rounded.Tune, "自定义播放页", "逐个开关播放页上的按钮，关闭后位置保留、其他按钮不挪动",
            onClick = onOpenButtons,
        )
    }
    SettingsGroup("播放") {
        SettingSwitch(Icons.Rounded.PlayArrow, "播放单曲直接打开播放页", "点击单曲、搜索结果或歌单里的歌时自动跳到播放页；关闭后只播放，停留在当前页面",
            settings.openPlayerOnPlay, viewModel::setOpenPlayerOnPlay)
    }
    SettingsGroup("全屏") {
        ChoiceRow(
            Icons.Rounded.Fullscreen, "进入播放页时全屏", "隐藏状态栏和底部手势横条；仅在对应屏幕方向下生效",
            listOf("off" to "关闭", "portrait" to "仅竖屏", "landscape" to "仅横屏", "always" to "全局"),
            settings.playerFullscreen, viewModel::setPlayerFullscreen,
        )
    }
    SettingsGroup("屏幕") {
        SettingSwitch(Icons.Rounded.LightMode, "播放页常亮", "停留在播放页时不自动息屏；离开播放页或暂停播放后恢复正常息屏",
            settings.keepScreenOn, viewModel::setKeepScreenOn)
        GroupDivider()
        val sleep by viewModel.sleepTimer.collectAsState()
        LinkRow(
            Icons.Rounded.Bedtime, "定时关闭",
            when {
                sleep.endOfTrack -> "本曲结束后暂停播放"
                sleep.remainingMs > 0L -> "剩余 ${sleepText(sleep.remainingMs)}"
                else -> "未开启 · 到点自动暂停播放"
            },
            onClick = viewModel::openSleepTimer,
        )
    }
    SettingsGroup("多应用播放") {
        SettingSwitch(Icons.Rounded.GraphicEq, "与其他应用同时播放", "不再申请音频焦点：其他应用播放时本应用不暂停也不降低音量，多个应用的声音由系统混合输出",
            settings.multiAppPlayback, viewModel::setMultiAppPlayback)
        if (!settings.multiAppPlayback) {
            GroupDivider()
            SettingSwitch(Icons.Rounded.PlayArrow, "其他应用停止后自动继续", "听歌时切去别的应用看视频、听音频，这边会暂停；那边停止播放后自动接着放（90 分钟内有效）",
                settings.resumeAfterOtherApp, viewModel::setResumeAfterOtherApp)
        }
    }
    SettingsGroup("封面与背景") {
        ChoiceRow(
            Icons.Rounded.Wallpaper, "背景样式", BACKGROUND_STYLE_HINT,
            BACKGROUND_STYLES, settings.backgroundStyle, viewModel::setBackgroundStyle,
        )
        GroupDivider()
        SettingSwitch(Icons.Rounded.Animation, "动态封面", "有 Apple Music 动态封面的专辑，封面会动起来（需要联网，首次加载后缓存）",
            settings.motionCover, viewModel::setMotionCover)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Wallpaper, "动态背景", "用 Apple Music 的竖版动态封面铺满播放页背景（更耗电）",
            settings.motionBackground, viewModel::setMotionBackground)
        GroupDivider()
        SettingSwitch(Icons.Rounded.GraphicEq, "背景随节奏律动", "流动背景跟着低音轻微起伏、加速，像 Apple Music 一样",
            settings.beatPulse, viewModel::setBeatPulse)
    }
    SettingsGroup("控件") {
        SettingSwitch(Icons.Rounded.Fullscreen, "全屏封面", "封面铺满播放页上半部分并向下渐隐融入背景；平板横屏时封面铺满左侧，和右边的歌词融成一片",
            settings.fullScreenCover, viewModel::setFullScreenCover)
        AnimatedVisibility(settings.fullScreenCover, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                SliderRow("封面顶部渐隐", { "${it.roundToInt()} dp" }, settings.fullCoverTopFadeDp, 0f..160f,
                    onValue = viewModel::setFullCoverTopFade)
                SliderRow("封面底部渐隐", { "${(it * 100).roundToInt()}%" }, settings.fullCoverBottomFade, .04f..0.6f,
                    onValue = viewModel::setFullCoverBottomFade)
                Note("顶部：封面上缘融进背景的高度（封面贴顶时不生效）；底部：下缘渐隐和渐进模糊占封面高度的比例。", inset = true)
                Spacer(Modifier.height(8.dp))
            }
        }
        GroupDivider()
        SettingSwitch(Icons.AutoMirrored.Rounded.ShortText, "播放页歌词预览", "封面下方显示逐字滚动的当前歌词，点按进入全屏歌词",
            settings.showLyricPreview, viewModel::setLyricPreviewEnabled)
        GroupDivider()
        SettingSwitch(Icons.Rounded.RadioButtonChecked, "玻璃按钮", "播放、切歌与模式按钮下方加一层液态玻璃",
            settings.playerGlassButtons, viewModel::setPlayerGlassButtons)
    }
    SettingsGroup("特效（来自 React Bits）") {
        com.olbyine.music.data.PlayerFx.labels.forEachIndexed { index, (bit, title, description) ->
            if (index > 0) GroupDivider()
            val icon = when (bit) {
                com.olbyine.music.data.PlayerFx.TITLE_REVEAL -> Icons.Rounded.BlurOn
                com.olbyine.music.data.PlayerFx.HEART_BURST -> Icons.Rounded.AutoAwesome
                com.olbyine.music.data.PlayerFx.COVER_TILT -> Icons.Rounded.Image
                com.olbyine.music.data.PlayerFx.ELASTIC_SEEK -> Icons.Rounded.Tune
                com.olbyine.music.data.PlayerFx.ROLLING_TIME -> Icons.Rounded.Timer
                com.olbyine.music.data.PlayerFx.BADGE_SHINE -> Icons.Rounded.HighQuality
                else -> Icons.Rounded.Wallpaper
            }
            SettingSwitch(icon, title, description, settings.playerFx and bit != 0) { viewModel.setPlayerFx(bit, it) }
        }
    }
}

@Composable
private fun PlayerButtonsPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    SettingsGroup("播放页按钮") {
        com.olbyine.music.data.PlayerButtons.labels.forEachIndexed { index, (bit, title, description) ->
            if (index > 0) GroupDivider()
            val icon = when (bit) {
                com.olbyine.music.data.PlayerButtons.PREVIOUS -> Icons.Rounded.SkipPrevious
                com.olbyine.music.data.PlayerButtons.PLAY -> Icons.Rounded.PlayArrow
                com.olbyine.music.data.PlayerButtons.NEXT -> Icons.Rounded.SkipNext
                com.olbyine.music.data.PlayerButtons.MODE -> Icons.Rounded.Repeat
                com.olbyine.music.data.PlayerButtons.FAVORITE -> Icons.Rounded.FavoriteBorder
                com.olbyine.music.data.PlayerButtons.FOLDER -> Icons.Rounded.FolderOpen
                com.olbyine.music.data.PlayerButtons.QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
                com.olbyine.music.data.PlayerButtons.MENU -> Icons.Rounded.MoreVert
                else -> Icons.Rounded.SwapHoriz
            }
            SettingSwitch(icon, title, description, settings.playerButtons and bit != 0) { viewModel.setPlayerButton(bit, it) }
        }
        GroupDivider()
        SettingSwitch(Icons.Rounded.Headphones, "本地 / 监听切换", "播放页底部的切换；播放网易云 / SoundCloud 歌曲时会自动隐藏",
            settings.showSourceSwitch, viewModel::setShowSourceSwitch)
    }
    Note("关掉的按钮只是不绘制，位置仍然占着，所以其他按钮不会挪动；随时回来打开即可。")
}

@Composable
private fun LyricsSettingsPage(state: MainUiState, viewModel: MainViewModel, onImportFont: () -> Unit) {
    val settings = state.settings
    SettingsGroup("显示") {
        SliderRow("歌词字号", { "%.1f sp".format(it) }, settings.lyricFontSize, 20f..48f, onValue = viewModel::setLyricFontSize)
        SliderRow("歌词字重", { it.roundToInt().toString() }, settings.lyricFontWeight.toFloat(), 100f..900f) {
            viewModel.setLyricFontWeight(it.roundToInt())
        }
        SliderRow("歌词行距", { "%.2f×".format(it) }, settings.lyricLineGap, 1f..2.4f, onValue = viewModel::setLyricLineGap)
        SliderRow("未播放行透明度", { "${(it * 100).roundToInt()}%" }, settings.lyricInactiveOpacity, 0.2f..1.2f, onValue = viewModel::setLyricOpacity)
        SliderRow("已播放行透明度", { "${(it * 100).roundToInt()}%" }, settings.lyricPlayedOpacity, 0.2f..1.2f, onValue = viewModel::setLyricPlayedOpacity)
        OffsetRow(settings.lyricOffsetMs, viewModel::setLyricOffset)
        AlignRow(settings.lyricAlignPosition, viewModel::setLyricAlignPosition)
        GroupDivider()
        SettingSwitch(Icons.Rounded.BlurOn, "歌词景深模糊", "非当前行逐渐模糊，像 Apple Music 一样（更耗电，逐字歌词可能更卡）",
            settings.lyricBlur, viewModel::setLyricBlur)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Lyrics, "逐字歌词", "唱到哪个字就高亮到哪个字；关闭后整行渐变高亮，低性能设备更流畅",
            settings.lyricWordByWord, viewModel::setLyricWordByWord)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Translate, "显示翻译", "歌词带有翻译时，在每行下方显示",
            settings.lyricTranslation, viewModel::setLyricTranslation)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Abc, "显示罗马音", "歌词带有罗马音（读音）时，在每行下方显示",
            settings.lyricRomanization, viewModel::setLyricRomanization)
        SliderRow("翻译与罗马音字号", { "${(it * 100).roundToInt()}%" }, settings.lyricSubScale, .3f..1f,
            onValue = viewModel::setLyricSubScale)
        Spacer(Modifier.height(10.dp))
        GroupDivider()
        SettingSwitch(Icons.Rounded.TouchApp, "双击歌词跳转", "开启后需连续点按同一行两次才会跳到该行，避免滑动时误触；关闭则单击即跳转",
            settings.lyricDoubleTapSeek, viewModel::setLyricDoubleTapSeek)
        GroupDivider()
        FontRow(settings.lyricFontPath != null, onImportFont, viewModel::clearCustomFont)
    }
    SettingsGroup("在线歌词") {
        SettingSwitch(Icons.Rounded.CloudSync, "自动匹配在线歌词", "导入歌曲后在后台自动查找逐字歌词（QQ 音乐、网易云、酷狗、Apple Music、AMLL 等同时搜索）",
            settings.automaticLyricsEnabled, viewModel::setAutomaticLyricsEnabled)
    }
}

/** 有的系统按「音乐和音频」权限认音乐应用，没允许就不把播放放进控制中心和岛 */
@androidx.annotation.RequiresApi(33)
@Composable
private fun MusicAppPermissionRow() {
    val context = LocalContext.current
    fun allowed() = context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        granted = allowed()
        onPauseOrDispose { }
    }
    var askedAt by remember { mutableStateOf(0L) }
    val openDetails = {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        Unit
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        // 以前拒绝过两次，系统不再弹窗、立刻就回来了，只能去应用设置里开
        if (!ok && android.os.SystemClock.elapsedRealtime() - askedAt < 400) openDetails()
    }
    LinkRow(
        Icons.Rounded.LibraryMusic,
        "音乐和音频权限",
        if (granted) "已允许" else "红魔魔力岛、控制中心没有显示 Olbyine 的播放时，在这里允许，让系统把它认作音乐应用",
    ) {
        if (granted) openDetails()
        else {
            askedAt = android.os.SystemClock.elapsedRealtime()
            launcher.launch(android.Manifest.permission.READ_MEDIA_AUDIO)
        }
    }
}

@Composable
private fun LyricOutputPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    val context = LocalContext.current
    SettingsGroup("通知与状态栏") {
        SettingSwitch(Icons.Rounded.Notifications, "通知栏歌词", "媒体通知和锁屏卡片的副标题显示当前歌词",
            settings.notificationLyrics, viewModel::setNotificationLyrics)
        GroupDivider()
        SettingSwitch(Icons.Rounded.Lyrics, "状态栏歌词",
            StatusBarLyricsDescription,
            settings.statusBarLyricsEnabled, viewModel::setStatusBarLyricsEnabled)
        if (settings.statusBarLyricsEnabled && Build.VERSION.SDK_INT >= 36) {
            LinkRow(Icons.Rounded.Tune, "允许实况通知", "如果状态栏没有出现歌词胶囊，请在这里打开 Olbyine 的「实况通知」权限") {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
        if (remember { com.olbyine.music.playback.LyricOutputs.lockScreenLyricsSupported() }) {
            GroupDivider()
            SettingSwitch(Icons.Rounded.ScreenLockPortrait, LockIslandLyricsTitle, LockIslandLyricsDescription,
                settings.lockScreenLyrics, viewModel::setLockScreenLyrics)
            GroupDivider()
            LockCardRow(settings.lockScreenLyrics) { viewModel.setLockScreenLyrics(true) }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            GroupDivider()
            MusicAppPermissionRow()
        }
        GroupDivider()
        val lyricon by com.olbyine.music.playback.LyriconOutput.status.collectAsStateWithLifecycle()
        SettingSwitch(Icons.Rounded.Subtitles, "词幕（Lyricon）", if (settings.lyriconLyrics) lyriconStatus(lyricon) else
            "把整首歌词和进度交给 LSPosed 模块「词幕」，由它显示在系统状态栏，支持逐字、翻译和罗马音",
            settings.lyriconLyrics, viewModel::setLyriconLyrics)
        if (settings.lyriconLyrics && lyricon.link.failed) {
            LinkRow(Icons.Rounded.Refresh, "重新连接词幕", "播放时也会自动重试") { com.olbyine.music.playback.LyricOutputs.active?.reconnectLyricon() }
        }
        GroupDivider()
        SettingSwitch(Icons.Rounded.DirectionsCar, "车载 / 蓝牙歌词", "把当前歌词作为歌曲标题发送给车机和蓝牙设备（这些设备通常只显示标题）",
            settings.bluetoothLyrics, viewModel::setBluetoothLyrics)
    }
    SettingsGroup("桌面歌词") {
        SettingSwitch(Icons.Rounded.PictureInPicture, "桌面歌词", "在其他应用上方显示悬浮歌词：可拖动、双指缩放、拖角改宽度，点按显示播放控制；回到 Olbyine 时自动隐藏",
            settings.floatingLyrics) { on ->
            viewModel.setFloatingLyrics(on)
            if (on && !com.olbyine.music.playback.FloatingLyrics.canDraw(context)) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
        if (settings.floatingLyrics) {
            GroupDivider()
            RadioRow("逐字歌词", "只显示当前一句，随演唱逐字点亮；下方是翻译或下一句", settings.floatingLyricsMode != "scroll") {
                viewModel.setFloatingLyricsMode("karaoke")
            }
            RadioRow("滚动歌词", "上一句、当前句和下一句，换行时平滑滚动", settings.floatingLyricsMode == "scroll") {
                viewModel.setFloatingLyricsMode("scroll")
            }
            GroupDivider()
            FloatingColorRow(settings.floatingLyricsColor, viewModel::setFloatingLyricsColor)
            GroupDivider()
            SettingSwitch(Icons.Rounded.Lock, "锁定桌面歌词", "锁定后不响应触摸，点击会直接穿透到下面的应用；在这里关闭即可解锁",
                settings.floatingLyricsLocked, viewModel::setFloatingLyricsLocked)
        }
    }
    var widgetHelp by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    SettingsGroup("桌面小组件") {
        fun pin(provider: Class<*>, layout: Int) {
            val manager = AppWidgetManager.getInstance(context)
            val requested = manager.isRequestPinAppWidgetSupported && runCatching {
                manager.requestPinAppWidget(
                    ComponentName(context, provider),
                    android.os.Bundle().apply {
                        putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, android.widget.RemoteViews(context.packageName, layout))
                    },
                    com.olbyine.music.playback.WidgetActionReceiver.pinnedCallback(context),
                )
            }.getOrDefault(false)
            widgetHelp = if (requested) 1 else 2
        }
        LinkRow(Icons.Rounded.Widgets, "添加歌词小组件", "LyricKt 逐字歌词、翻译、上下句和播放控制；长按桌面空白处也能在小组件列表里找到「Olbyine 歌词」") {
            pin(LyricsWidgetProvider::class.java, com.olbyine.music.R.layout.widget_lyrics)
        }
        GroupDivider()
        LinkRow(androidx.compose.material.icons.Icons.Rounded.MusicNote, "添加播放中小组件", "4×1 横条：封面、当前歌词、进度条和播放控制") {
            pin(com.olbyine.music.playback.NowPlayingWidgetProvider::class.java, com.olbyine.music.R.layout.widget_now_playing)
        }
        GroupDivider()
        LinkRow(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.QueueMusic, "添加播放队列小组件", "当前歌曲和接下来要播放的歌，点一首直接播放；拉高能显示更多") {
            pin(com.olbyine.music.playback.QueueWidgetProvider::class.java, com.olbyine.music.R.layout.widget_queue)
        }
        GroupDivider()
        LinkRow(androidx.compose.material.icons.Icons.Rounded.LibraryMusic, "添加歌单小组件", "「我喜欢」和你的歌单封面墙，点一个直接播放；拉高能显示两排") {
            pin(com.olbyine.music.playback.PlaylistsWidgetProvider::class.java, com.olbyine.music.R.layout.widget_playlists)
        }
        GroupDivider()
        WidgetStyleRow(settings.widgetStyle, viewModel::setWidgetStyle)
        val widgetContext = LocalContext.current
        val maxHz = remember(widgetContext) { displayMaxRefreshRate(widgetContext) }
        SliderRow("歌词刷新帧率", { "%.0f 帧/秒".format(it) }, settings.widgetFps.coerceAtMost(maxHz), 2f..maxHz, onValue = viewModel::setWidgetFps)
        Note("上限是这块屏幕的最高刷新率（%.0f Hz）。帧率越高歌词滚动、逐字扫光和动态背景越顺滑，也越耗电；只在亮屏、正在播放且不在 Olbyine 里时刷新。实际帧率还受桌面限制，部分桌面会把小组件更新合并。四种小组件共用上面选的样式。".format(maxHz))
    }
    if (widgetHelp == 1) {
        LaunchedEffect(Unit) {
            var left = false
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) left = true
            }
            lifecycle.addObserver(observer)
            try {
                kotlinx.coroutines.delay(1800)
            } finally {
                lifecycle.removeObserver(observer)
            }
            widgetHelp = if (left || com.olbyine.music.playback.WidgetActionReceiver.pinnedRecently()) 0 else 2
        }
    }
    if (widgetHelp == 2) {
        OlbyineDialog(
            onDismissRequest = { widgetHelp = 0 },
            title = "手动添加歌词小组件",
            confirmButton = {
                GlassTextButton(onClick = {
                    widgetHelp = 0
                    openAppPermissions(context)
                }) { Text("打开权限设置") }
            },
            dismissButton = { GlassTextButton(onClick = { widgetHelp = 0 }) { Text("知道了") } },
        ) {
            Text(
                "系统没有弹出添加窗口。\n\n" +
                    "· ColorOS / 澎湃 OS：在「应用权限」里允许 Olbyine 的「桌面快捷方式」，再点一次「添加歌词小组件」。\n" +
                    "· 也可以回到桌面，长按空白处（或双指捏合）→ 小组件 / 卡片，搜索「Olbyine」，把「Olbyine 歌词」拖到桌面。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun openAppPermissions(context: android.content.Context) {
    val pkg = context.packageName
    val candidates = listOf(
        Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", pkg),
        Intent("android.settings.APPLICATION_DETAILS_SETTINGS").setData(android.net.Uri.fromParts("package", pkg, null))
            .setPackage("com.oplus.securitypermission"),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(android.net.Uri.fromParts("package", pkg, null)),
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

@Composable
private fun TransitionPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    SettingsGroup("过渡方式") {
        TransitionMode.entries.forEachIndexed { index, mode ->
            if (index > 0) GroupDivider()
            RadioRow(mode.label, mode.description, selected = settings.transitionMode == mode) { viewModel.setTransitionMode(mode) }
        }
    }
    AnimatedVisibility(settings.transitionMode == TransitionMode.CROSSFADE, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        SettingsGroup("淡入淡出") {
            SliderRow("过渡时长", { "%.1f 秒".format(it) }, settings.crossfadeSeconds, 1f..12f, onValue = viewModel::setCrossfadeSeconds)
            Spacer(Modifier.height(10.dp))
        }
    }
    Note(
        "过渡时界面会立即切到下一首（和 Apple Music 一样），上一首的结尾在后台淡出。" +
            "开启 USB 独占驱动时 DAC 只能接收一路音频，过渡会自动停用；单曲循环时也不会过渡。也可以在播放页底栏随时切换。",
    )
}

@Composable
private fun AudioPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    val usbDriver by viewModel.usbDriverState.collectAsState()
    val mode = settings.outputMode()
    SettingsGroup("输出模式") {
        OutputMode.entries.forEachIndexed { index, option ->
            if (index > 0) GroupDivider()
            RadioRow(option.label, option.description, selected = mode == option) { viewModel.setOutputMode(option) }
        }
    }
    AnimatedVisibility(mode == OutputMode.USB_DRIVER, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column {
            UsbExclusivePanel(usbDriver, settings, viewModel)
            SettingsGroup("高级") {
                ChoiceRow(
                    Icons.Rounded.HighQuality, "输出位深", "DAC 支持的位深中优先使用；自动 = 能用的最高位深",
                    listOf(0 to "自动", 16 to "16 位", 24 to "24 位", 32 to "32 位"), settings.usbBitDepth, viewModel::setUsbBitDepth,
                )
                GroupDivider()
                SettingSwitch(Icons.Rounded.GraphicEq, "降位深抖动", "需要把 24/32 位音源降到更低位深时加入 TPDF 抖动，避免细节失真",
                    settings.usbDither, viewModel::setUsbDither)
                GroupDivider()
                ChoiceRow(
                    Icons.Rounded.GraphicEq, "DSD 输出", "自动 = DAC 支持原生 DSD 就用原生，否则用 DoP；播 DSD 只有沙沙声时，说明 DAC 不认 DoP，改成转 PCM",
                    com.olbyine.music.playback.usb.UsbDsdMode.entries.map { it to it.label }, settings.usbDsdMode, viewModel::setUsbDsdMode,
                )
                GroupDivider()
                ChoiceRow(
                    Icons.Rounded.Speaker, "音量控制", "固定满音量时由耳放 / DAC 自身旋钮控制音量，数据完全位完美",
                    UsbVolumeMode.entries.map { it to it.label }, settings.usbVolumeMode, viewModel::setUsbVolumeMode,
                )
                ChoiceRow(
                    Icons.Rounded.Speaker, UsbVolumeStepsTitle, UsbVolumeStepsDescription,
                    com.olbyine.music.playback.usb.VOLUME_STEPS.map { it to "$it 级" }, settings.usbVolumeSteps, viewModel::setUsbVolumeSteps,
                )
                ChoiceRow(
                    Icons.Rounded.Speaker, UsbVolumeKeyStepTitle, UsbVolumeKeyStepDescription,
                    listOf(1, 2, 4, 8, 10).map { it to "$it 级" }, settings.usbVolumeKeyStep, viewModel::setUsbVolumeKeyStep,
                )
                SliderRow("音量上限", { "${it.roundToInt()}%" }, settings.usbMaxVolume.toFloat(), 10f..100f) {
                    viewModel.setUsbMaxVolume(it.roundToInt())
                }
                ChoiceRow(
                    Icons.Rounded.Speed, "缓冲预设", "越长越不容易断音，越短拖动和暂停越跟手",
                    listOf(120 to "低延迟", 240 to "均衡", 480 to "稳定", 800 to "超稳"), settings.usbBufferMs, viewModel::setUsbBufferMs,
                )
                SliderRow("缓冲长度", { "${it.roundToInt()} ms" }, settings.usbBufferMs.toFloat(), 80f..1000f) {
                    viewModel.setUsbBufferMs(it.roundToInt())
                }
                Note("缓冲越长越不容易断音；驱动会先攒够三分之一缓冲才出声，万一供不上会短暂停顿重新攒，而不是持续爆音。播放中修改会立刻生效（会有不到一个缓冲长度的短暂停顿）。", inset = true)
                Spacer(Modifier.height(10.dp))
            }
        }
    }
    SettingsGroup("系统 USB 输出") {
        SettingSwitch(Icons.Rounded.Usb, "USB 位完美（系统）", "Android 14+ 的系统级 USB 独占：插入 DAC 时按歌曲原始采样率与位深输出（不使用 Olbyine 驱动时）",
            settings.usbBitPerfectEnabled, viewModel::setUsbBitPerfectEnabled)
        GroupDivider()
        UsbStatusRow(state)
    }
    if (settings.eqEnabled || settings.balance != 0f || settings.monoAudio) {
        Note("均衡器、声道平衡或单声道开启时会改动音频数据，此时输出不再是位完美。")
    }
}

private val LocalSettingsSheet = androidx.compose.runtime.staticCompositionLocalOf { false }

/** 播放页菜单里打开的均衡器：和设置里的均衡器页是同一套内容，只是放在面板里，不用离开播放页 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun EqualizerSheet(state: MainUiState, viewModel: MainViewModel, onDismiss: () -> Unit) {
    GlassBottomSheet(onDismissRequest = onDismiss, protectContentScroll = true) {
        Text(
            "均衡器",
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).pageVerticalScroll(rememberScrollState())) {
            androidx.compose.runtime.CompositionLocalProvider(LocalSettingsSheet provides true) {
                EqualizerPage(state, viewModel)
            }
        }
        Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars).height(12.dp))
    }
}

@Composable
private fun EqualizerPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    SettingsGroup("") {
        SettingSwitch(Icons.Rounded.Equalizer, "均衡器", "对所有输出生效（不包括 USB 独占驱动）；关闭时完全不处理音频",
            settings.eqEnabled, viewModel::setEqEnabled)
    }
    SettingsGroup("预设") {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EqBands.presets.forEach { (name, _) ->
                SourceChip(EqBands.label(name), selected = settings.eqPreset == name) { viewModel.setEqPreset(name) }
            }
        }
    }
    SettingsGroup("频段") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp).graphicsLayer { alpha = if (settings.eqEnabled) 1f else .45f }) {
            EqResponse(settings.eqBands, settings.eqPreamp, Modifier.fillMaxWidth().height(86.dp))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                settings.eqBands.forEachIndexed { index, gain ->
                    EqBandSlider(EqBands.labels[index], gain, enabled = settings.eqEnabled) { viewModel.setEqBand(index, it) }
                }
            }
        }
        SliderRow("前级增益", { "${if (it > 0) "+" else ""}${"%.1f".format(it)} dB" }, settings.eqPreamp, -12f..6f, onValue = viewModel::setEqPreamp)
        Note("提升频段时会自动降低整体电平防止削波。", inset = true)
        Spacer(Modifier.height(8.dp))
    }
    SettingsGroup("声道") {
        SliderRow(
            "左右平衡",
            { value -> when { value < -.01f -> "左 ${(-value * 100).roundToInt()}%"; value > .01f -> "右 ${(value * 100).roundToInt()}%"; else -> "居中" } },
            settings.balance,
            -1f..1f,
            onValue = viewModel::setBalance,
        )
        Spacer(Modifier.height(4.dp))
        GroupDivider()
        SettingSwitch(Icons.Rounded.Headphones, "单声道", "左右声道混合为一路，适合单耳佩戴",
            settings.monoAudio, viewModel::setMonoAudio)
    }
}

@Composable
private fun LibrarySettingsPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    SettingsGroup("导入") {
        ChoiceRow(
            Icons.Rounded.Timer, "跳过短音频", "导入时不收录比这更短的音频（铃声、提示音、语音）。视频文件始终会被跳过",
            listOf(0 to "不跳过", 15 to "15 秒", 30 to "30 秒", 60 to "60 秒", 90 to "90 秒"),
            settings.importMinDurationSec, viewModel::setImportMinDuration,
        )
        GroupDivider()
        SettingSwitch(Icons.Rounded.ContentCopy, "跳过重复歌曲", "同一个文件，或歌名、歌手和时长都相同的歌曲只导入一次",
            settings.importSkipDuplicates, viewModel::setImportSkipDuplicates)
        GroupDivider()
        SettingSwitch(Icons.Rounded.AutoFixHigh, "自动补全封面与信息", "导入后为缺少封面、歌手或专辑信息的歌曲在线补全，并获取歌手照片与简介（优先网易云，其次 Apple Music）",
            settings.autoCompleteMetadata, viewModel::setAutoCompleteMetadata)
    }
    SettingsGroup("维护") {
        LinkRow(Icons.Rounded.Refresh, "重新扫描曲目信息", "重新读取曲目号、碟号、年份、专辑艺人、作曲人与音频格式，并补上缺少的内嵌歌词", viewModel::rescanLibraryTags)
        GroupDivider()
        LinkRow(Icons.Rounded.Image, "补全全部封面与信息", "为整个曲库中缺少封面或信息的歌曲在线补全", viewModel::completeLibraryMetadata)
    }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var coverBytes by remember { mutableStateOf<Long?>(null) }
    val cacheScope = rememberCoroutineScope()
    val coverContext = androidx.compose.ui.platform.LocalContext.current
    var cacheShares by remember { mutableStateOf<List<com.olbyine.music.data.CacheLimit.Share>>(emptyList()) }
    var cacheDetail by remember { mutableStateOf(false) }
    val measureCache: suspend () -> Unit = {
        cacheBytes = viewModel.cacheUsageBytes()
        cacheShares = viewModel.cacheShares()
    }
    LaunchedEffect(Unit) {
        measureCache()
        coverBytes = viewModel.storedCoverBytes()
    }
    SettingsGroup("存储") {
        ChoiceRow(
            Icons.Rounded.Storage, "缓存上限",
            "封面、歌单列表与动态封面加起来最多占用这么多，超出后自动删掉最久没用过的。下载的歌曲不受影响",
            com.olbyine.music.data.CacheLimit.OPTIONS,
            settings.cacheLimitMb,
        ) { value ->
            val trimming = viewModel.setCacheLimit(value)
            cacheScope.launch { trimming?.join(); measureCache() }
        }
        GroupDivider()
        CacheShareRow(cacheShares, cacheDetail) { cacheDetail = !cacheDetail }
        GroupDivider()
        LinkRow(
            Icons.Rounded.CleaningServices,
            "清理缓存",
            cacheBytes?.let { "封面缩略图、歌单列表、在线信息与视频律动缓存，当前占用 ${formatDownloadSize(it)}" }
                ?: "封面缩略图、歌单列表、在线信息与视频律动缓存",
            onClick = {
                val clearing = viewModel.clearCaches()
                cacheScope.launch { clearing.join(); measureCache() }
            },
        )
        GroupDivider()
        LinkRow(
            Icons.Rounded.Image,
            "清理已拷贝的封面",
            coverBytes?.let {
                if (it > 0) "旧版本把封面复制进了应用目录，占用 ${formatDownloadSize(it)}；清理后封面改为直接从音频文件读取"
                else "没有需要清理的封面副本"
            } ?: "旧版本把封面复制进了应用目录",
            onClick = {
                viewModel.clearCopiedCovers { freed ->
                    notice(
                        coverContext,
                        if (freed > 0) "已清理 ${formatDownloadSize(freed)}" else "没有需要清理的封面")
                    cacheScope.launch { coverBytes = viewModel.storedCoverBytes() }
                }
            },
        )
    }
}

/** 哪些内容会增加缓存：点开看每一类的来源和现在的大小 */
@Composable
private fun CacheShareRow(shares: List<com.olbyine.music.data.CacheLimit.Share>, expanded: Boolean, onToggle: () -> Unit) {
    val turn by androidx.compose.animation.core.animateFloatAsState(
        if (expanded) 180f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = .78f, stiffness = 420f),
        label = "cache-arrow",
    )
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().settingsSearchTarget("哪些内容会增加缓存")) {
        if (vendorSettings()) VendorSetting(
            "哪些内容会增加缓存", "主要是浏览时看到的封面和图片，以及动态封面视频。在线播放的音频不会存进缓存",
            onClick = onToggle, icon = { IconTile(Icons.Rounded.DataUsage) },
            end = {
                StyledIcon(
                    Icons.Rounded.KeyboardArrowDown, if (expanded) "收起" else "展开",
                    Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, tint = quiet,
                )
            },
        ) else Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.DataUsage)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("哪些内容会增加缓存", style = MaterialTheme.typography.titleSmall)
                Text(
                    "主要是浏览时看到的封面和图片，以及动态封面视频。在线播放的音频不会存进缓存",
                    style = MaterialTheme.typography.bodySmall,
                    color = quiet,
                )
            }
            Spacer(Modifier.width(8.dp))
            StyledIcon(
                Icons.Rounded.KeyboardArrowDown, if (expanded) "收起" else "展开",
                Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, tint = quiet,
            )
        }
        RevealIn(expanded) {
            Column(Modifier.padding(start = 66.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                shares.forEach { share ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(share.title, style = MaterialTheme.typography.labelLarge)
                            Text(share.reason, style = MaterialTheme.typography.bodySmall, color = quiet)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (share.bytes > 0L) formatDownloadSize(share.bytes) else "无",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (share.bytes > 0L) MaterialTheme.colorScheme.onSurface else quiet,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineSettingsPage(state: MainUiState, viewModel: MainViewModel, onExternalLyrics: () -> Unit, onNeteaseLogin: () -> Unit) {
    val settings = state.settings
    val netease by viewModel.neteaseState.collectAsState()
    val apple by viewModel.appleMusicSettings.collectAsState()
    var tokenDialog by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    SettingsGroup("网易云音乐") {
        val account = netease.account
        if (account == null) {
            LinkRow(Icons.Rounded.Cloud, "登录网易云音乐", "扫码、手机号或粘贴凭据登录，收听你的歌单、收藏和我喜欢的音乐", onNeteaseLogin)
        } else {
            if (vendorSettings()) VendorSetting(
                account.nickname, if (account.vipType > 0) "黑胶 VIP" else "普通账号", iconSize = 40.dp,
                icon = { UrlImage(account.avatarUrl, Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) },
                end = { PillButton("退出", viewModel::signOutNetease, style = PillStyle.OUTLINED, height = 34.dp) },
            ) else Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                UrlImage(account.avatarUrl, Modifier.size(40.dp).glassPlate(MaterialTheme.colorScheme.surfaceContainerHighest, shape = CircleShape, corner = 14.dp, live = false))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(account.nickname, style = MaterialTheme.typography.titleSmall)
                    Text(if (account.vipType > 0) "黑胶 VIP" else "普通账号", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PillButton("退出", viewModel::signOutNetease, style = PillStyle.OUTLINED, height = 34.dp)
            }
            GroupDivider()
            SettingSwitch(Icons.Rounded.Cloud, "在线播放", "曲库里没有的歌从网易云在线播放；关闭时只播放本地已有的歌曲",
                settings.neteaseOnline, viewModel::setNeteaseOnline)
            GroupDivider()
            ChoiceRow(
                Icons.Rounded.HighQuality, "Wi-Fi 音质", "连 Wi-Fi 在线播放时使用；高于账号权益会自动降级",
                NeteaseClient.QUALITIES, settings.neteaseQualityWifi, viewModel::setNeteaseQualityWifi,
            )
            GroupDivider()
            ChoiceRow(
                Icons.Rounded.HighQuality, "移动数据音质", "用移动数据在线播放时使用，可单独压低以省流量",
                NeteaseClient.QUALITIES, settings.neteaseQualityMobile, viewModel::setNeteaseQualityMobile,
            )
        }
    }
    SettingsGroup("网易云页面") {
        val prefsContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
        remember(prefsContext) { NeteaseTabPrefs.load(prefsContext) }
        ChoiceRow(
            Icons.Rounded.ViewCarousel, "首页顶栏", "始终显示；滑动时显示（停下约 1.5 秒后自动收起，回到顶部时一直显示）；上滑隐藏、下滑显示",
            NeteaseTabPrefs.HeaderModes, NeteaseTabPrefs.headerMode,
        ) { NeteaseTabPrefs.setHeaderMode(prefsContext, it) }
        GroupDivider()
        NeteaseTabSwitches()
    }
    SettingsGroup("洛雪音乐") {
        ChoiceRow(
            Icons.Rounded.HighQuality,
            "Wi-Fi 音质",
            "连 Wi-Fi 播放时使用；高于曲目可用码率会自动降级；无损与 Hi-Res 需要自定义源支持，内置直链最高 320k",
            com.olbyine.music.data.KuwoClient.QUALITIES,
            settings.kuwoQualityWifi,
            viewModel::setKuwoQualityWifi,
        )
        GroupDivider()
        ChoiceRow(
            Icons.Rounded.HighQuality,
            "移动数据音质",
            "用移动数据播放时使用，可单独压低以省流量；高于曲目可用码率会自动降级",
            com.olbyine.music.data.KuwoClient.QUALITIES,
            settings.kuwoQualityMobile,
            viewModel::setKuwoQualityMobile,
        )
        GroupDivider()
        ChoiceRow(
            Icons.Rounded.SwapHoriz,
            "播放音源",
            "自动：先用自定义源，取不到再用内置源。放出来是提示音或别的歌时，可以固定只用其中一种；播放和下载都按这里来",
            com.olbyine.music.data.LxPlaybackSource.OPTIONS,
            settings.lxPlaybackSource,
            viewModel::setLxPlaybackSource,
        )
        GroupDivider()
        LxCustomSourceSection { viewModel.showMessage(it) }
        GroupDivider()
        Text(
            "内置搜索、榜单与歌单走酷我接口；导入洛雪自定义源后，「播放音源」为自动时，地址会优先交给脚本获取，" +
                "原平台取不到时会自动换到脚本支持的其他平台找同一首歌，都不行才用内置直链。选无损 / Hi-Res 时只有脚本声明了对应档位才会真的取到 flac。",
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SettingsGroup("下载") {
        ChoiceRow(
            Icons.Rounded.FileDownload,
            "默认下载音质",
            "点下载时会在选择框里预先选中这一项，仍可临时改",
            NeteaseClient.QUALITIES,
            settings.neteaseDownloadQuality,
            viewModel::setNeteaseDownloadQuality,
        )
        GroupDivider()
        ChoiceRow(
            Icons.Rounded.Download,
            "同时下载数量",
            "超出的会排队，下完一首自动接着下一首。选择无限制可能会导致设备卡顿",
            com.olbyine.music.data.DownloadGate.OPTIONS,
            settings.downloadParallel,
            viewModel::setDownloadParallel,
        )
        GroupDivider()
        SettingSwitch(
            Icons.Rounded.Lyrics,
            "同时保存歌词",
            "下载时把 .lrc 歌词放在同一目录（有翻译时一并写入）",
            settings.neteaseDownloadLyrics,
            viewModel::setNeteaseDownloadLyrics,
        )
        GroupDivider()
        SettingSwitch(
            Icons.Rounded.Image,
            "同时保存封面",
            "下载时把专辑封面另存为 .jpg，和音频放在一起（封面本身也会内嵌到音频文件里）",
            settings.neteaseDownloadCover,
            viewModel::setNeteaseDownloadCover,
        )
        GroupDivider()
        SettingSwitch(
            Icons.Rounded.FileDownloadDone,
            "跳过重复下载",
            "下载过、文件还在的歌不再下载；删掉文件后可以重新下载",
            settings.downloadSkipDuplicates,
            viewModel::setDownloadSkipDuplicates,
        )
        AnimatedVisibility(
            visible = !settings.downloadSkipDuplicates,
            enter = fadeIn(tween(OlbyineTokens.Motion.standardMs)) + expandVertically(tween(240, easing = OlbyineTokens.Motion.easeOut)),
            exit = fadeOut(tween(OlbyineTokens.Motion.quickMs)) + shrinkVertically(tween(200, easing = OlbyineTokens.Motion.easeOut)),
        ) {
            Column {
                GroupDivider()
                SettingSwitch(
                    Icons.AutoMirrored.Rounded.HelpOutline,
                    "重复下载前询问",
                    "下载过的歌再次下载时弹窗询问是否跳过；关闭后直接重新下载",
                    settings.downloadAskDuplicates,
                    viewModel::setDownloadAskDuplicates,
                )
            }
        }
        GroupDivider()
        val folderContext = LocalContext.current
        var pathDialog by remember { mutableStateOf(false) }
        var folderPermission by remember { mutableStateOf(viewModel.hasFolderPermission()) }
        val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            folderPermission = viewModel.hasFolderPermission()
        }
        LinkRow(
            Icons.Rounded.FolderOpen,
            "文件夹删除权限",
            if (folderPermission) "已授权：删除下载时可一并移除空文件夹" else "未授权：删除后文件夹会留在 Download 里",
        ) {
            if (folderPermission) return@LinkRow
            runCatching {
                permissionLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:${folderContext.packageName}")),
                )
            }
        }
        GroupDivider()
        val location by viewModel.downloadFolder.collectAsState()
        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(viewModel::chooseDownloadFolder)
        }
        LinkRow(Icons.Rounded.FolderOpen, "下载位置", location.label) { pathDialog = true }
        if (pathDialog) {
            val haptics = rememberHaptics()
            OlbyineDialog(
                onDismissRequest = { pathDialog = false },
                title = "下载位置",
                confirmButton = {
                    GlassTextButton(onClick = {
                        pathDialog = false
                        runCatching { folderPicker.launch(location.treeUri?.let(android.net.Uri::parse)) }
                            .onFailure { viewModel.showMessage("系统没有可用的文件夹选择器") }
                    }) { Text("选择文件夹") }
                },
                dismissButton = { GlassTextButton(onClick = { pathDialog = false }) { Text("关闭") } },
            ) {
                Column {
                    Text(location.label, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("复制路径", {
                            val clipboard = folderContext.getSystemService(android.content.ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("下载位置", location.label))
                            haptics.light(com.olbyine.music.data.HapticArea.MENUS)
                            pathDialog = false
                        }, style = PillStyle.TONAL, height = 36.dp)
                        if (location.treeUri != null) PillButton("恢复默认", {
                            viewModel.resetDownloadFolder()
                            pathDialog = false
                        }, style = PillStyle.TONAL, height = 36.dp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "可以选内部存储或 SD 卡里的任意文件夹；Download 这类系统目录本身不让选，需要在里面新建一个。" +
                            "只影响之后的下载，已经下载的不会搬过去。\n\n" +
                            "只下载音频时，文件以「歌手 - 歌名」命名，直接放在这个位置；" +
                            "开启「同时保存歌词」或「同时保存封面」后，每首歌会单独放进一个同名子文件夹。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    SettingsGroup("Apple Music") {
        StorefrontRow(apple.storefront, viewModel::setAppleStorefront)
        GroupDivider()
        LinkRow(
            Icons.Rounded.Key,
            if (apple.hasUserToken) "订阅令牌：已填写" + (apple.accountStorefront?.let { " · 账号地区 ${it.uppercase()}" } ?: "") else "订阅令牌（用于逐字歌词）",
            if (apple.hasUserToken) "歌词会按你的账号地区从 Apple Music 获取" else "封面、艺人、专辑资料和动态封面无需令牌；歌词需要你的订阅令牌",
        ) { tokenDialog = true }
        if (apple.hasUserToken) {
            GroupDivider()
            LinkRow(Icons.Rounded.Refresh, "检查令牌", verifying ?: "向 Apple 验证令牌并读取账号地区") {
                verifying = "正在验证…"
                scope.launch {
                    verifying = viewModel.verifyAppleToken()
                }
            }
        }
    }
    LocalOpenWebDav.current?.let { openWebDav ->
        val servers by viewModel.webDav.servers.collectAsState()
        SettingsGroup("WebDAV") {
            LinkRow(
                Icons.Rounded.Dns,
                if (servers.isEmpty()) "WebDAV 网盘与 NAS" else "WebDAV · ${servers.size} 台服务器",
                if (servers.isEmpty()) "连接 Alist、群晖、Nextcloud、坚果云等，在线播放或导入音乐库"
                else servers.joinToString("、") { it.name },
                openWebDav,
            )
        }
    }
    SettingsGroup("其他播放器") {
        LinkRow(Icons.Rounded.Headphones, "监听模式", "网易云音乐、Spotify、QQ 音乐等播放时，在 Olbyine 里同步显示封面、进度与逐字歌词", onExternalLyrics)
    }
    if (tokenDialog) {
        AppleTokenDialog(
            hasToken = apple.hasUserToken,
            onDismiss = { tokenDialog = false },
            onSave = { value -> tokenDialog = false; viewModel.setAppleUserToken(value) },
        )
    }
}

@Composable
private fun HapticsPage(state: MainUiState, viewModel: MainViewModel) {
    val settings = state.settings
    SettingsGroup("") {
        SettingSwitch(Icons.Rounded.Vibration, "触感反馈", "使用手机马达的清脆短振（遵循系统的触摸振动强度）",
            settings.hapticsEnabled, viewModel::setHapticsEnabled)
    }
    AnimatedVisibility(settings.hapticsEnabled, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        SettingsGroup("在这些地方振动") {
            HapticArea.labels.forEachIndexed { index, (area, label) ->
                if (index > 0) GroupDivider()
                CheckRow(label, checked = settings.hapticAreas and area != 0) { viewModel.setHapticArea(area, it) }
            }
        }
    }
}

private class Credit(
    val name: String,
    val repo: String,
    val author: String,
    val license: String,
    val usage: String,
    val avatar: Int? = null,
)

private val Credits = listOf(
    Credit("洛雪音乐 LX Music", "lyswhut/lx-music-desktop", "lyswhut", "Apache-2.0", "自定义源协议、榜单与推荐歌单接口的参考实现"),
    Credit("LyricKt", "Zennmn/LyricKt", "Zennmn", "AGPL-3.0", "全屏歌词引擎：原生 Android 歌词视图与 TTML 解析（逐字扫光、弹簧滚动、对唱与和声），移植自 AMLL"),
    Credit("Apple Music-like Lyrics", "Steve-xmh/applemusic-like-lyrics", "Steve-xmh", "AGPL-3.0", "歌词动效的原始实现（经 LyricKt 移植）与流动背景算法", R.drawable.avatar_steve_xmh),
    Credit("AMLL DroidMate", "Zeehan2005/AMLL-DroidMate", "Zeehan2005", "AGPL-3.0", "歌词引擎的 Android 接入与歌词搜索", R.drawable.avatar_zeehan2005),
    Credit("AndroidLiquidGlass", "Kyant0/AndroidLiquidGlass", "Kyant0", "Apache-2.0", "液态玻璃透镜、折射与高光着色器", R.drawable.avatar_kyant0),
    Credit("Glasmio", "NEORUAA/Glasmio", "NEORUAA", "Apache-2.0", "iOS 风格的液态玻璃：底栏、按钮、开关、滑块、菜单、搜索分类、滚轮、加载圈、提示横幅、列表回弹与玻璃材质"),
    Credit("miuix", "compose-miuix-ui/miuix", "compose-miuix-ui", "Apache-2.0", "澎湃 OS 风格的控件和图标"),
    Credit("COUI-Kit", "ItosEO/COUI-Kit", "ItosEO", "MPL-2.0", "ColorOS 风格的开关、滑块、按钮、弹窗、底栏等控件"),
    Credit("Lyricify Lyrics Helper", "WXRIW/Lyricify-Lyrics-Helper", "WXRIW", "Apache-2.0", "歌词匹配算法与 Apple Music 歌词流程", R.drawable.avatar_wxriw),
    Credit("Lyricify Backgrounds", "WXRIW/Lyricify-Backgrounds", "WXRIW", "Apache-2.0", "Apple Music 风格的动态背景", R.drawable.avatar_wxriw),
    Credit("词幕 Lyricon", "tomakino/lyricon", "tomakino", "Apache-2.0", "状态栏歌词模块的接入 SDK"),
    Credit("ColorOS Live Lyrics Bridge", "Andrea-lyz/ColorOS-Live-Lyrics-Bridge", "Andrea-lyz", "Apache-2.0", "ColorOS 锁屏岛歌词的数据格式和接入说明"),
    Credit("coloros-lyrics-unlock", "fahmid1603/coloros-lyrics-unlock", "fahmid1603", "GPL-3.0", "ColorOS 锁屏歌词名单的接口参考"),
    Credit("LyricBridge", "ShadowBonn21/lyricbridge", "ShadowBonn21", "GPL-3.0", "ColorOS 免 Root 锁屏歌词的做法参考"),
    Credit("NeriPlayer", "cwuom/NeriPlayer", "cwuom", "GPL-3.0", "ColorOS 锁屏歌词名单的权限限制，和借用包名的验证（hapgam 的分支）"),
    Credit("rl-mobile", "meowarex/rl-mobile", "meowarex", "GPL-3.0", "ColorOS 锁屏爱心按钮的做法参考"),
    Credit("HuaweiPods for ColorOS", "ByteJuno/HuaweiPods-ColorOS", "ByteJuno", "GPL-3.0", "ColorOS 17 流体云胶囊和卡片的字段参考"),
    Credit("Status C17", "SANWU5/c17-statusbar", "SANWU5", "GPL-3.0", "ColorOS 17 流体云的字段参考"),
    Credit("FacePass", "axiom-fn/FacePass", "axiom-fn", "保留所有权利", "ColorOS 17 流体云的字段名参考，没有使用它的代码"),
    Credit("HyperIsland ToolKit", "D4vidDf/HyperIsland-ToolKit", "D4vidDf", "Apache-2.0", "澎湃 OS 超级岛的字段参考"),
    Credit("Capsulyric", "FrancoGiudans/Capsulyric", "FrancoGiudans", "GPL-3.0", "澎湃 OS 超级岛歌词的做法参考"),
    Credit("UniLyric", "apoint123/Unilyric", "apoint123", "MIT", "多平台歌词源（QQ 音乐、网易云、酷狗、AMLL 歌词库）", R.drawable.avatar_apoint123),
    Credit("LDDC", "chenmozhijin/LDDC", "chenmozhijin", "GPL-3.0", "QQ 音乐 QRC 逐字歌词解密", R.drawable.avatar_chenmozhijin),
    Credit("NeteaseCloudMusicApi", "Binaryify/NeteaseCloudMusicApi", "Binaryify", "MIT", "网易云音乐接口参考", R.drawable.avatar_binaryify),
    Credit("NeteaseCloudMusicApi Enhanced", "NeteaseCloudMusicApiEnhanced/api-enhanced", "NeteaseCloudMusicApiEnhanced", "MIT", "网易云音乐接口参考（听歌打卡、MV、播客等）", R.drawable.avatar_neteasecloudmusicapienhanced),
    Credit("Music Party", "tabidachinokaze/music-party", "tabidachinokaze", "AGPL-3.0", "网易云官方多人一起听的接入（邀请链接、心跳同步、推歌切歌）与一起听通知的编解码", R.drawable.avatar_tabidachinokaze),
    Credit("soundcloud.py", "7x11x13/soundcloud.py", "7x11x13", "MIT", "SoundCloud v2 接口参考", R.drawable.avatar_7x11x13),
    Credit("Navidrome", "navidrome/navidrome", "navidrome", "GPL-3.0", "Subsonic / OpenSubsonic 接口", R.drawable.avatar_navidrome),
    Credit("Folia", "chthollyphile/folia-major", "chthollyphile", "AGPL-3.0", "MV 歌词动画的设计参考", R.drawable.avatar_chthollyphile),
    Credit("React Bits", "DavidHDev/react-bits", "DavidHDev", "MIT + Commons Clause", "交互特效（移植为 Compose）", R.drawable.avatar_davidhdev),
    Credit("shadcn/ui", "shadcn-ui/ui", "shadcn", "MIT", "界面设计参考", R.drawable.avatar_shadcn),
    Credit("Framework7 Icons", "framework7io/framework7-icons", "framework7io", "MIT", "iOS 风格图标", R.drawable.avatar_framework7io),
    Credit("Lucide", "lucide-icons/lucide", "lucide-icons", "ISC", "ColorOS 风格图标，也补上澎湃 OS 图标库里没有的", R.drawable.avatar_lucide_icons),
    Credit("MingCute Icons", "mingcute-design/mingcute-icons", "mingcute-design", "Apache-2.0", "澎湃 OS 风格的播放控制图标和老版图标", R.drawable.avatar_mingcute_design),
    Credit("Gramophone", "FoedusProgramme/Gramophone", "nift4 / FoedusProgramme", "GPL-3.0", "ALAC 渲染器", R.drawable.avatar_foedusprogramme),
    Credit("Java Apple Lossless Decoder", "soiaf/Java-Apple-Lossless-decoder", "Peter McQuillan (soiaf)", "BSD", "ALAC 解码", R.drawable.avatar_soiaf),
    Credit("AndroidX Media3", "androidx/media", "Google", "Apache-2.0", "播放内核（ExoPlayer、媒体会话）", R.drawable.avatar_androidx),
    Credit("Jetpack Compose", "androidx/androidx", "Google", "Apache-2.0", "界面框架", R.drawable.avatar_androidx),
    Credit("OkHttp", "square/okhttp", "Square", "Apache-2.0", "网络请求", R.drawable.avatar_square),
    Credit("ZXing", "zxing/zxing", "ZXing", "Apache-2.0", "二维码生成", R.drawable.avatar_zxing),
    Credit("Kotlin", "JetBrains/kotlin", "JetBrains", "Apache-2.0", "开发语言与标准库"),
    Credit("Kotlin Coroutines", "Kotlin/kotlinx.coroutines", "JetBrains", "Apache-2.0", "协程与异步任务"),
    Credit("AndroidX", "androidx/androidx", "Google", "Apache-2.0", "Activity、Lifecycle、Core、DocumentFile 等基础库", R.drawable.avatar_androidx),
    Credit("Guava", "google/guava", "Google", "Apache-2.0", "集合与并发工具"),
)

@Composable
private fun AboutPage(state: MainUiState, viewModel: MainViewModel) {
    var licensesVisible by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val updateStatus by viewModel.updateStatus.collectAsState()
    val checking by viewModel.updateChecking.collectAsState()
    val haptics = rememberHaptics()
    SettingsGroup("") {
        AboutRow()
        GroupDivider()
        LinkRow(Icons.Rounded.Gavel, "开源许可", "歌词引擎来自 LyricKt（AMLL 的原生移植），整体以 AGPL-3.0 提供") { licensesVisible = true }
    }
    SettingsGroup("更新") {
        SettingSwitch(
            Icons.Rounded.Refresh,
            "自动检测更新",
            "每次启动时检查 GitHub Releases 是否有新版本",
            state.settings.autoUpdateCheck,
        ) { viewModel.setAutoUpdateCheck(it) }
        GroupDivider()
        LinkRow(
            Icons.Rounded.CloudSync,
            "检查更新",
            if (checking) "正在检查…" else updateStatus ?: "当前版本 ${BuildConfig.VERSION_NAME}",
        ) {
            haptics.light(HapticArea.MENUS)
            viewModel.checkForUpdates(manual = true)
        }
    }
    SettingsGroup("开源项目与致谢") {
        Credits.forEachIndexed { index, credit ->
            if (index > 0) GroupDivider()
            CreditRow(credit) {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/${credit.repo}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }
    Text(
        "感谢以上项目的作者与贡献者。图标、接口与算法均按各自的开源许可使用；音乐、歌词与封面的权利属于其权利人。",
        Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (licensesVisible) {
        val license = remember(context) {
            runCatching { context.assets.open("licenses/AGPL-3.0.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
        }
        OlbyineDialog(
            onDismissRequest = { licensesVisible = false },
            title = "开源许可",
            confirmButton = { GlassTextButton(onClick = { licensesVisible = false }) { Text("关闭") } },
        ) {
            Column(Modifier.heightIn(max = 440.dp).pageVerticalScroll(rememberScrollState())) {
                Text(
                    Credits.joinToString("\n") { "${it.name} — ${it.author} · ${it.license}\nhttps://github.com/${it.repo}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(12.dp))
                Text(license, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun CreditAvatar(credit: Credit) {
    if (credit.avatar != null) {
        Image(
            androidx.compose.ui.res.painterResource(credit.avatar),
            credit.author,
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    } else {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                credit.name.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CreditRow(credit: Credit, onClick: () -> Unit) {
    if (vendorSettings()) return VendorSetting(
        credit.name, "${credit.usage}\n${credit.author} · ${credit.license} · github.com/${credit.repo}",
        onClick = onClick, iconSize = 40.dp, icon = { CreditAvatar(credit) },
        end = { StyledIcon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CreditAvatar(credit)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(credit.name, style = MaterialTheme.typography.titleSmall)
            Text(credit.usage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "${credit.author} · ${credit.license} · github.com/${credit.repo}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .75f),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        StyledIcon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun glassColorsOf(page: SettingsPage): List<Color> = when (page) {
    SettingsPage.DISPLAY -> GlassIconColors.blue
    SettingsPage.PERSONAL -> GlassIconColors.purple
    SettingsPage.PLAYBACK -> GlassIconColors.pink
    SettingsPage.LYRIC_HUB -> GlassIconColors.indigo
    SettingsPage.SOUND -> GlassIconColors.green
    SettingsPage.MUSIC -> GlassIconColors.orange
    SettingsPage.SYSTEM -> GlassIconColors.graphite
    SettingsPage.APPEARANCE -> GlassIconColors.purple
    SettingsPage.GLASS -> GlassIconColors.blue
    SettingsPage.PLAYER -> GlassIconColors.pink
    SettingsPage.PLAYER_BUTTONS -> GlassIconColors.teal
    SettingsPage.PLAYER_DESIGN -> GlassIconColors.pink
    SettingsPage.THEME_DESIGN -> GlassIconColors.purple
    SettingsPage.WORKSHOP -> GlassIconColors.orange
    SettingsPage.LOCKSCREEN -> GlassIconColors.purple
    SettingsPage.LYRICS -> GlassIconColors.indigo
    SettingsPage.LYRIC_OUTPUT -> GlassIconColors.orange
    SettingsPage.TRANSITION -> GlassIconColors.teal
    SettingsPage.AUDIO -> GlassIconColors.blue
    SettingsPage.EQUALIZER -> GlassIconColors.green
    SettingsPage.LIBRARY -> GlassIconColors.orange
    SettingsPage.ONLINE -> GlassIconColors.blue
    SettingsPage.DOWNLOADS -> GlassIconColors.teal
    SettingsPage.BACKUP -> GlassIconColors.indigo
    SettingsPage.HAPTICS -> GlassIconColors.red
    SettingsPage.DIAGNOSTICS -> GlassIconColors.teal
    SettingsPage.ABOUT -> GlassIconColors.graphite
}

@Composable
private fun NavRow(
    icon: ImageVector,
    title: String,
    description: String,
    badge: String? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    if (vendorSettings()) return VendorSetting(
        title, description, onClick = onClick, icon = { IconTile(icon) }, end = { VendorNext(badge) },
    )
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (compact) 11.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        IconTile(icon)
        Spacer(Modifier.width(if (compact) 14.dp else 16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = if (compact) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleSmall)
            if (!compact && description.isNotBlank()) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (badge != null) {
            Text(badge, style = if (compact) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
        }
        StyledIcon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, Modifier.size(if (compact) 13.dp else 14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
    }
}

@Composable
private fun StyleCard(state: MainUiState, onClick: () -> Unit) {
    if (vendorSettings()) {
        val theme = when (state.settings.themeMode) {
            ThemeMode.DARK -> "深色"
            ThemeMode.LIGHT -> "浅色"
            else -> "跟随系统"
        }
        VendorGroup("") {
            VendorSetting(
                "Olbyine", "${state.settings.uiStyle.label} 风格 · $theme", onClick = onClick,
                iconSize = 52.dp, icon = { AppLogo() }, end = { VendorNext() },
            )
        }
        return
    }
    val spec = LocalStyleSpec.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spec.cardMargin).padding(top = 10.dp)
            .clip(cardShape()).background(cardColor())
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(54.dp).clip(RoundedCornerShape(if (spec.style == UiStyle.MATERIAL) 27.dp else 14.dp))
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        if (spec.style == UiStyle.IOS) listOf(if (dark) Color(0xFF3A3A3C) else Color(0xFF1C1C1E), if (dark) Color(0xFF1C1C1E) else Color(0xFF48484A))
                        else listOf(colors.primary, colors.primary.copy(alpha = .7f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) { StyledIcon(Icons.Rounded.MusicNote, null, Modifier.size(28.dp), tint = if (spec.style == UiStyle.IOS) Color.White else colors.onPrimary) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Olbyine", style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold))
            Text(
                "${state.settings.uiStyle.label} 风格 · " + when (state.settings.themeMode) {
                    com.olbyine.music.data.ThemeMode.DARK -> "深色"
                    com.olbyine.music.data.ThemeMode.LIGHT -> "浅色"
                    else -> "跟随系统"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        StyledIcon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, Modifier.size(13.dp), tint = colors.onSurfaceVariant.copy(alpha = .6f))
    }
}

@Composable
private fun groupedPage(): Modifier {
    val grouped = StylePalettes.groupedBackground(LocalStyleSpec.current.style, MaterialTheme.colorScheme.background.luminance() < .5f)
    return if (grouped != null && !LocalPageBackdrop.current) Modifier.background(grouped) else Modifier
}

@Composable
private fun RadioRow(title: String, description: String, selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    if (vendorSettings()) return VendorSetting(
        title, description, Modifier.settingsSearchTarget(title),
        onClick = {
            if (!selected) haptics.tick(HapticArea.SWITCHES)
            onClick()
        },
        role = Role.RadioButton, highlighted = selected,
        end = { if (miuixStyle()) MiuixRadioMark(selected) else CouiRadioMark(selected) },
    )
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.RadioButton) {
                if (!selected) haptics.tick(HapticArea.SWITCHES)
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (selected && !iosLook()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (iosLook()) {
            Spacer(Modifier.width(12.dp))
            IosCheckMark(selected)
            return@Row
        }
        val ring by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, label = "radio")
        Box(Modifier.size(22.dp).border(2.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(
                selected,
                enter = fadeIn(tween(OlbyineTokens.Motion.quickMs)) + androidx.compose.animation.scaleIn(appleSpring(response = .24f), initialScale = .5f),
                exit = fadeOut(tween(100)) + androidx.compose.animation.scaleOut(tween(100, easing = OlbyineTokens.Motion.easeOut), targetScale = .5f),
            ) {
                Box(Modifier.size(11.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
private fun CheckRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    if (vendorSettings()) return VendorSetting(
        title, modifier = Modifier.settingsSearchTarget(title), onClick = { onChange(!checked) },
        role = Role.Switch, end = { OlbyineSwitch(checked, onChange) },
    )
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        OlbyineSwitch(checked, onChange)
    }
}

@Composable
private fun <T> ChoiceRow(icon: ImageVector, title: String, description: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val haptics = rememberHaptics()
    val controls: @Composable () -> Unit = {
        Row(
            Modifier.padding(start = if (vendorSettings()) 0.dp else 50.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, label) ->
                SourceChip(label, selected = value == selected) {
                    if (value != selected) haptics.tick(HapticArea.SWITCHES)
                    onSelect(value)
                }
            }
        }
    }
    if (vendorSettings()) return VendorSetting(
        title, description, Modifier.settingsSearchTarget(title), icon = { IconTile(icon) }, below = controls,
    )
    if (iosLook()) return IosOptionRow(
        title, options, selected, {
            if (it != selected) haptics.tick(HapticArea.SWITCHES)
            onSelect(it)
        }, Modifier.settingsSearchTarget(title), description, icon = { IconTile(icon) },
    )
    Column(Modifier.fillMaxWidth().settingsSearchTarget(title).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(10.dp))
        controls()
    }
}

private fun lyriconStatus(status: com.olbyine.music.playback.LyriconStatus): String = when (status.link) {
    com.olbyine.music.playback.LyriconLink.CONNECTED -> "已连接，歌词由词幕显示；样式和位置在词幕里调整"
    com.olbyine.music.playback.LyriconLink.CONNECTING -> "正在连接词幕…"
    com.olbyine.music.playback.LyriconLink.NO_APP -> "没有连上，手机里也没有找到词幕应用，请先安装词幕"
    com.olbyine.music.playback.LyriconLink.NEEDS_CORE -> "你装的词幕 ${status.version} 还需要另外安装「核心服务」，建议直接换成更新的版本"
    com.olbyine.music.playback.LyriconLink.NO_REPLY ->
        "系统界面里没有词幕的服务（已装 ${status.version}）。请在 LSPosed 里给「词幕」勾选「系统界面」后重启手机，确认词幕首页显示「已激活」，并关掉词幕设置里的「禁用内置服务」"
    com.olbyine.music.playback.LyriconLink.REJECTED -> "词幕的服务在运行，但没有接受 Olbyine 的连接" + (status.version?.let { "（已装 $it）" }.orEmpty()) + "，请更新词幕后重试"
    com.olbyine.music.playback.LyriconLink.OFF -> "播放歌曲后会自动连接词幕"
}

@Composable
private fun Note(text: String, inset: Boolean = false) {
    if (couiStyle() && !inset) return CouiScope { com.itos.coui.layout.Footer(text = text) }
    if (miuixStyle() && !inset) return MiuixScope {
        top.yukonga.miuix.kmp.basic.SmallTitle(text = text, textColor = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        text,
        Modifier.padding(start = if (inset) 66.dp else LocalStyleSpec.current.cardMargin + 18.dp, end = 22.dp, top = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun EqBandSlider(label: String, gain: Float, enabled: Boolean, onGain: (Float) -> Unit) {
    val haptics = rememberHaptics()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: gain
    val accent = controlAccent()
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .10f)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when {
                shown == 0f -> "0"
                else -> "%+.1f".format(shown)
            },
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = if (shown != 0f && !iosLook()) accent else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Canvas(
            Modifier
                .width(26.dp)
                .height(150.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(onDoubleTap = { haptics.click(HapticArea.SWITCHES); onGain(0f) })
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun gainAt(y: Float) = (((1f - y / size.height) * 24f - 12f) * 10f).roundToInt() / 10f
                    detectVerticalDragGestures(
                        onDragStart = { dragging = gainAt(it.y).coerceIn(-12f, 12f) },
                        onDragEnd = { dragging?.let(onGain); dragging = null },
                        onDragCancel = { dragging = null },
                    ) { change, _ ->
                        val next = gainAt(change.position.y).coerceIn(-12f, 12f)
                        val previous = dragging
                        if (next != previous) {
                            // 无极调节：越过 0 dB 或每 3 dB 刻度时轻震一下
                            if (previous != null && kotlin.math.floor(previous / 3f) != kotlin.math.floor(next / 3f)) haptics.tick(HapticArea.SWITCHES)
                            dragging = next
                        }
                        change.consume()
                    }
                },
        ) {
            val x = size.width / 2
            val width = 5.dp.toPx()
            drawLine(trackColor, Offset(x, 0f), Offset(x, size.height), width, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val zero = size.height / 2
            val y = size.height * (1f - (shown + 12f) / 24f)
            drawLine(accent, Offset(x, zero), Offset(x, y), width, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(Color.White, 9.dp.toPx(), Offset(x, y))
            drawCircle(accent, 9.dp.toPx(), Offset(x, y), style = Stroke(2.dp.toPx()))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EqResponse(bands: List<Float>, preamp: Float, modifier: Modifier) {
    val accent = controlAccent()
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)
    Canvas(modifier) {
        val sampleRate = 48_000.0
        val points = 96
        val path = Path()
        val fill = Path()
        for (i in 0..points) {
            val frequency = 20.0 * 10.0.pow(i / points.toDouble() * log10(20_000.0 / 20.0))
            var db = preamp.toDouble()
            bands.forEachIndexed { index, gain ->
                if (gain != 0f) db += peakingResponseDb(sampleRate, EqBands.frequencies[index].toDouble(), 1.41, gain.toDouble(), frequency)
            }
            val x = size.width * i / points
            val y = (size.height / 2 - db / 15.0 * (size.height / 2)).toFloat().coerceIn(0f, size.height)
            if (i == 0) { path.moveTo(x, y); fill.moveTo(x, size.height / 2); fill.lineTo(x, y) } else { path.lineTo(x, y); fill.lineTo(x, y) }
        }
        fill.lineTo(size.width, size.height / 2)
        fill.close()
        drawLine(grid, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
        drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = .28f), accent.copy(alpha = .02f))))
        drawPath(path, accent, style = Stroke(2.dp.toPx()))
    }
}

private fun peakingResponseDb(sampleRate: Double, center: Double, q: Double, gainDb: Double, frequency: Double): Double {
    val a = 10.0.pow(gainDb / 40.0)
    val w0 = 2 * PI * center / sampleRate
    val alpha = sin(w0) / (2 * q)
    val b0 = 1 + alpha * a
    val b1 = -2 * cos(w0)
    val b2 = 1 - alpha * a
    val a0 = 1 + alpha / a
    val a1 = -2 * cos(w0)
    val a2 = 1 - alpha / a
    val w = 2 * PI * frequency / sampleRate
    fun magnitude(c0: Double, c1: Double, c2: Double): Double {
        val re = c0 + c1 * cos(w) + c2 * cos(2 * w)
        val im = -(c1 * sin(w) + c2 * sin(2 * w))
        return sqrt(re * re + im * im)
    }
    return 20 * log10(magnitude(b0, b1, b2) / magnitude(a0, a1, a2))
}

private data class IconOption(val alias: String, val label: String, val icon: Int)

private val IconOptions = listOf(
    IconOption(".IconAurora", "极光", R.mipmap.ic_launcher_aurora),
    IconOption(".IconMidnight", "午夜", R.mipmap.ic_launcher_midnight),
    IconOption(".IconPorcelain", "白瓷", R.mipmap.ic_launcher_porcelain),
    IconOption(".IconCoral", "珊瑚", R.mipmap.ic_launcher_coral),
    IconOption(".IconOcean", "深海", R.mipmap.ic_launcher_ocean),
    IconOption(".IconClassic", "经典", R.drawable.ic_launcher_native),
)

@Composable
private fun AppIconPicker() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(currentIcon(context)) }
    var pinMessage by remember { mutableStateOf<String?>(null) }
    var customIcon by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var canRepin by remember { mutableStateOf(false) }
    var needsPermission by remember { mutableStateOf(false) }
    var pinJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    fun pin(icon: android.graphics.Bitmap, again: Boolean) {
        pinJob?.cancel()
        pinJob = scope.launch {
            canRepin = false
            needsPermission = false
            // 从选图界面回来时本应用可能还没回到前台，系统不接受后台发起的请求
            lifecycle.currentStateFlow.first { it.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
            val (result, id) = runCatching { CustomIcon.apply(context, icon, again) }.getOrElse {
                pinMessage = "添加失败：${it.message ?: "桌面拒绝了请求"}"
                return@launch
            }
            when (result) {
                CustomIcon.Result.REPLACED -> {
                    pinMessage = "已换成新图片。桌面上找不到这个图标的话，点「重新添加」。"
                    canRepin = true
                }
                CustomIcon.Result.UNSUPPORTED -> pinMessage = "这个桌面不支持由应用添加图标"
                CustomIcon.Result.REQUESTED -> {
                    pinMessage = "正在请桌面添加，弹出确认框时点「添加」"
                    if (id != null && CustomIcon.awaitPinned(context, id, 3_000)) {
                        pinMessage = "已添加到桌面"
                        return@launch
                    }
                    needsPermission = true
                    pinMessage = "没看到确认框、桌面上也没有新图标？多半是系统没给 Olbyine「桌面快捷方式」权限（小米、vivo、OPPO、荣耀等默认关闭）。打开权限后点「重新添加」。"
                    canRepin = true
                    if (id != null && CustomIcon.awaitPinned(context, id, 60_000)) {
                        needsPermission = false
                        canRepin = false
                        pinMessage = "已添加到桌面"
                    }
                }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            pinMessage = "正在处理图片…"
            runCatching { withContext(Dispatchers.IO) { CustomIcon.render(context, uri) } }
                .onSuccess { customIcon = it; pin(it, again = false) }
                .onFailure { pinMessage = "这张图片用不了：${it.message ?: "读取失败"}" }
        }
    }
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconOptions.forEach { option ->
                val selected = option.alias == current
                val bitmap = remember(option.icon) {
                    runCatching {
                        androidx.core.content.res.ResourcesCompat.getDrawable(context.resources, option.icon, context.theme)
                            ?.toBitmap(144, 144)
                    }.getOrNull()
                }
                Column(
                    Modifier.clip(softCorner(16.dp)).settingsPreview(selected) {
                        if (!selected) {
                            selectIcon(context, option.alias)
                            current = option.alias
                        }
                    }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(60.dp).clip(softCorner(18.dp))
                            .border(if (selected) 2.5.dp else 0.dp, if (selected) controlAccent() else Color.Transparent, softCorner(18.dp))
                            .padding(if (selected) 4.dp else 0.dp),
                    ) {
                        bitmap?.let { Image(it.asImageBitmap(), option.label, Modifier.fillMaxSize().clip(softCorner(14.dp))) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(option.label, style = MaterialTheme.typography.labelMedium,
                        color = if (selected) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "切换后桌面图标会在几秒内更新；部分桌面会把图标移回应用列表，需要重新拖到桌面。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        PillButton("用自己的图片做桌面图标", {
            runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                .onFailure { pinMessage = "打不开系统的图片选择" }
        }, icon = Icons.Rounded.Apps, style = PillStyle.TONAL, height = 38.dp)
        Text(
            pinMessage ?: "会在桌面上另外放一个用你图片的 Olbyine 图标，应用列表里的图标不变（安卓系统的限制）。",
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val icon = customIcon
        if (icon != null && (canRepin || needsPermission)) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (needsPermission) PillButton("打开权限设置", { openAppPermissions(context) }, style = PillStyle.TONAL, height = 34.dp)
                if (canRepin) PillButton("重新添加", { pin(icon, again = true) }, style = PillStyle.TONAL, height = 34.dp)
            }
        }
    }
}

private fun currentIcon(context: android.content.Context): String {
    val pm = context.packageManager
    return IconOptions.firstOrNull { option ->
        val state = pm.getComponentEnabledSetting(ComponentName(context.packageName, context.packageName + option.alias))
        state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && option.alias == ".IconPorcelain")
    }?.alias ?: ".IconPorcelain"
}

private fun selectIcon(context: android.content.Context, alias: String) {
    val pm = context.packageManager
    val pkg = context.packageName
    pm.setComponentEnabledSetting(ComponentName(pkg, pkg + alias), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
    IconOptions.filter { it.alias != alias }.forEach {
        pm.setComponentEnabledSetting(ComponentName(pkg, pkg + it.alias), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val spec = LocalStyleSpec.current
    // 大类页里只画属于这一类的分组
    LocalSettingsOnly.current?.let { only -> if (title !in only) return }
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsGroupTitle provides title, LocalGlassSource provides null, LocalContentGlass provides null) {
        if (vendorSettings()) VendorGroup(title, content)
        else Column(Modifier.fillMaxWidth().padding(top = if (title.isBlank()) 14.dp else 20.dp)) {
            if (title.isNotBlank()) Overline(title, Modifier.padding(start = spec.cardMargin + 18.dp, bottom = 8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spec.cardMargin)
                    .clip(cardShape())
                    .background(cardColor()),
                content = content,
            )
        }
    }
}

@Composable
internal fun cardShape(): androidx.compose.ui.graphics.Shape {
    val corner = LocalStyleSpec.current.cardCorner
    return softCorner(corner)
}

@Composable
internal fun cardColor(): Color {
    val spec = LocalStyleSpec.current
    val colors = MaterialTheme.colorScheme
    // 面板自身已经铺了模糊材质，内侧只需淡色区分分组。
    if (LocalSettingsSheet.current && LocalOnGlass.current && LocalPopupBlur.current && spec.style != UiStyle.MATERIAL) {
        return colors.onSurface.copy(alpha = if (colors.background.luminance() < .5f) .10f else .055f)
    }
    if (vendorSettings() && !LocalPageBackdrop.current) {
        return if (couiStyle()) colors.surfaceContainerLow else colors.surfaceContainer
    }
    return when (spec.style) {
        UiStyle.MATERIAL -> colors.surfaceContainer
        UiStyle.IOS -> if (LocalPageBackdrop.current) colors.surfaceContainerLow.copy(alpha = .72f) else colors.surfaceContainerLow
        UiStyle.COLOROS -> colors.surfaceContainerLow.copy(alpha = .80f)
        UiStyle.HYPEROS -> colors.surfaceContainer.copy(alpha = .76f)
    }
}

@Composable
internal fun GroupDivider() {
    if (vendorSettings()) return VendorDivider()
    if (!LocalStyleSpec.current.dividers) return
    HorizontalDivider(
        Modifier.padding(start = 66.dp, end = if (iosLook()) 16.dp else 0.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** 删除、退出登录这类危险操作才用红色；其余图标统一中性灰（原来按图标名随机分 10 种高饱和色，同屏像彩虹）。 */
private val DangerIcon = Regex("Delete|Logout|ExitToApp|PersonRemove|NoAccounts|DeleteForever")

private fun isDangerIcon(icon: ImageVector): Boolean = DangerIcon.containsMatchIn(icon.name)

@Composable
private fun IconTile(icon: ImageVector) {
    if (vendorSettings()) return VendorSettingIcon(icon, isDangerIcon(icon))
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val danger = isDangerIcon(icon)
    // 中性灰底（和 iOS 风格的实心图标同一档灰）；危险操作用柔和的系统红
    val hue = if (danger) Color(0xFFE5484D) else if (dark) Color(0xFF636366) else Color(0xFF8E8E93)
    val ios = LocalStyleSpec.current.style == UiStyle.IOS
    val tileSlot = Modifier.size(34.dp)
    when (LocalStyleSpec.current.iconTile) {
        IconTileKind.FILLED -> Box(tileSlot) {
            Box(
                Modifier.align(Alignment.Center)
                    .size(if (ios) 28.dp else 29.dp)
                    .clip(RoundedCornerShape(if (ios) 8.dp else 7.dp))
                    .background(if (colors.background.luminance() < .5f) Color(0xFF636366) else Color(0xFF8E8E93)),
                contentAlignment = Alignment.Center,
            ) {
                StyledIcon(
                    icon,
                    null,
                    Modifier.align(Alignment.Center).size(if (ios) 17.dp else 18.dp),
                    tint = Color.White,
                )
            }
        }
        IconTileKind.TINTED -> Box(
            tileSlot.clip(RoundedCornerShape(if (ios) 10.dp else 11.dp)).background(colors.primary.copy(alpha = .14f)),
            contentAlignment = Alignment.Center,
        ) { StyledIcon(icon, null, Modifier.align(Alignment.Center).size(19.dp), tint = colors.primary) }
        IconTileKind.CIRCLE -> Box(
            tileSlot.clip(RoundedCornerShape(if (ios) 10.dp else 11.dp))
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(hue, lerpColor(hue, Color.Black, .12f)))),
            contentAlignment = Alignment.Center,
        ) { StyledIcon(icon, null, Modifier.align(Alignment.Center).size(if (ios) 18.dp else 19.dp), tint = Color.White) }
        IconTileKind.PLAIN -> Box(tileSlot, contentAlignment = Alignment.Center) {
            StyledIcon(
                icon,
                null,
                Modifier.align(Alignment.Center).size(24.dp),
                tint = if (danger) colors.error else colors.onSurfaceVariant,
            )
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

@Composable
internal fun SettingSwitch(icon: ImageVector, title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    if (vendorSettings()) return VendorSetting(
        title, description, Modifier.settingsSearchTarget(title), onClick = { onChange(!checked) }, role = Role.Switch,
        icon = { IconTile(icon) }, end = { OlbyineSwitch(checked, onChange) },
    )
    Row(
        Modifier.fillMaxWidth()
            .settingsSearchTarget(title)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        OlbyineSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun LinkRow(icon: ImageVector, title: String, description: String, onClick: () -> Unit) {
    if (vendorSettings()) return VendorSetting(
        title, description, Modifier.settingsSearchTarget(title), onClick = onClick,
        icon = { IconTile(icon) }, end = { VendorNext() },
    )
    Row(
        Modifier.fillMaxWidth().settingsSearchTarget(title).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StyledIcon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (iosLook()) .6f else 1f))
    }
}

@Composable
private fun SliderRow(
    title: String,
    valueText: (Float) -> String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    /** 手指还没松开时的值，给预览用 */
    onDrag: ((Float) -> Unit)? = null,
    onValue: (Float) -> Unit,
) {
    var sliderValue by remember(value) { mutableFloatStateOf(value) }
    val controls: @Composable () -> Unit = {
        OlbyineSlider(
            value = sliderValue,
            onValueChange = { sliderValue = it; onDrag?.invoke(it) },
            onValueChangeFinished = { onValue(sliderValue) },
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (vendorSettings()) return VendorSetting(
        title, modifier = Modifier.settingsSearchTarget(title), end = { ValuePill(valueText(sliderValue)) }, below = controls,
    )
    Column(Modifier.fillMaxWidth().settingsSearchTarget(title).padding(start = 66.dp, end = 18.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            ValuePill(valueText(sliderValue))
        }
        controls()
    }
}

@Composable
private fun OffsetRow(offsetMs: Long, onOffset: (Long) -> Unit) {
    var sliderValue by remember(offsetMs) { mutableFloatStateOf(offsetMs.toFloat()) }
    val snapped = sliderValue.roundToLong()
    Column(Modifier.fillMaxWidth().padding(start = if (vendorSettings()) 16.dp else 66.dp, end = 18.dp, top = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("歌词时间偏移", style = MaterialTheme.typography.titleSmall)
                Text("正值让歌词更早出现", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (snapped != 0L) {
                GlassTextButton(onClick = { sliderValue = 0f; onOffset(0L) }) { Text("重置") }
            }
            ValuePill((if (snapped > 0) "+" else "") + "$snapped ms")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OlbyineIconButton(Icons.Rounded.Remove, "提前 50 毫秒", {
                val next = (snapped - 50L).coerceAtLeast(-5_000L)
                sliderValue = next.toFloat(); onOffset(next)
            }, size = 32.dp, iconSize = 16.dp)
            OlbyineSlider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onOffset(sliderValue.roundToLong()) },
                valueRange = -5_000f..5_000f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            OlbyineIconButton(Icons.Rounded.Add, "推后 50 毫秒", {
                val next = (snapped + 50L).coerceAtMost(5_000L)
                sliderValue = next.toFloat(); onOffset(next)
            }, size = 32.dp, iconSize = 16.dp)
        }
    }
}

@Composable
private fun AlignRow(position: Float, onPosition: (Float) -> Unit) {
    var sliderValue by remember(position) { mutableFloatStateOf(position) }
    val snapped = sliderValue
    val delta = ((.5f - snapped) * 100f).roundToInt()
    Column(Modifier.fillMaxWidth().padding(start = if (vendorSettings()) 16.dp else 66.dp, end = 18.dp, top = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("歌词高亮位置", style = MaterialTheme.typography.titleSmall)
                Text(
                    "把高亮的歌词行整体上下移动：数值越大越靠上，越靠近封面；越小越靠下",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ValuePill(
                when {
                    delta == 0 -> "居中"
                    delta > 0 -> "偏上 $delta%"
                    else -> "偏下 ${-delta}%"
                },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OlbyineIconButton(Icons.Rounded.Remove, "下移 5%", {
                val next = (snapped - .05f).coerceAtLeast(.15f)
                sliderValue = next; onPosition(next)
            }, size = 32.dp, iconSize = 16.dp)
            OlbyineSlider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onPosition(sliderValue) },
                valueRange = .15f..0.85f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            OlbyineIconButton(Icons.Rounded.Add, "上移 5%", {
                val next = (snapped + .05f).coerceAtMost(.85f)
                sliderValue = next; onPosition(next)
            }, size = 32.dp, iconSize = 16.dp)
        }
    }
}

@Composable
private fun FontRow(hasCustomFont: Boolean, onImport: () -> Unit, onClear: () -> Unit) {
    val controls: @Composable () -> Unit = {
        Row(if (vendorSettings()) Modifier.horizontalScroll(rememberScrollState()) else Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(if (hasCustomFont) "更换字体" else "导入字体", onImport, style = PillStyle.TONAL, height = 36.dp)
            if (hasCustomFont) PillButton("恢复默认", onClear, style = PillStyle.OUTLINED, height = 36.dp)
        }
    }
    if (vendorSettings()) return VendorSetting(
        "自定义歌词字体", if (hasCustomFont) "已使用自定义字体；可变字体可用字重滑块调整" else "支持 TTF、OTF、TTC、WOFF/WOFF2 与可变字体",
        Modifier.settingsSearchTarget("自定义歌词字体"), icon = { IconTile(Icons.Rounded.FontDownload) }, below = controls,
    )
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Rounded.FontDownload)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("自定义歌词字体", style = MaterialTheme.typography.titleSmall)
            Text(
                if (hasCustomFont) "已使用自定义字体；可变字体可用字重滑块调整" else "支持 TTF、OTF、TTC、WOFF/WOFF2 与可变字体",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            controls()
        }
    }
}

@Composable
private fun UsbStatusRow(state: MainUiState) {
    val usb = state.usbBitPerfectState
    val (label, tone) = when (usb.status) {
        UsbBitPerfectStatus.OFF -> "已关闭" to StatusTone.IDLE
        UsbBitPerfectStatus.NO_DEVICE -> "等待 USB 音频设备" to StatusTone.IDLE
        UsbBitPerfectStatus.UNSUPPORTED_ANDROID -> "系统不支持无混音输出" to StatusTone.WARN
        UsbBitPerfectStatus.UNSUPPORTED_DEVICE -> "当前 USB 设备不支持" to StatusTone.WARN
        UsbBitPerfectStatus.WAITING_FOR_AUDIO -> "等待兼容音频格式" to StatusTone.IDLE
        UsbBitPerfectStatus.ACTIVE -> "USB bit-perfect 独占输出中" to StatusTone.ACTIVE
        UsbBitPerfectStatus.NATIVE_RATE -> "USB 原始采样率输出中" to StatusTone.ACTIVE
        UsbBitPerfectStatus.OUTPUT_MISMATCH -> "歌曲格式与 USB 输出不匹配" to StatusTone.WARN
        UsbBitPerfectStatus.FAILED -> "USB 输出未能启用" to StatusTone.ERROR
    }
    val dotColor by animateColorAsState(
        when (tone) {
            StatusTone.ACTIVE -> MaterialTheme.colorScheme.primary
            StatusTone.WARN -> Color(0xFFE0A33A)
            StatusTone.ERROR -> MaterialTheme.colorScheme.error
            StatusTone.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f)
        },
        label = "usb-dot",
    )
    if (vendorSettings()) return VendorSetting(
        label, listOfNotNull(usb.deviceName, usb.detail).joinToString("\n"),
        highlighted = tone == StatusTone.ACTIVE, icon = { Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor)) },
    )
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(top = 6.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall,
                color = if (tone == StatusTone.ACTIVE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            usb.deviceName?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            usb.detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private enum class StatusTone { IDLE, ACTIVE, WARN, ERROR }

@Composable
private fun BackgroundRow(path: String?, onPick: () -> Unit, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 54.dp, height = 84.dp).clip(softCorner(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .settingsPreview(onClick = onPick),
        ) {
            PathImage(path, Modifier.fillMaxSize(), maxEdge = 256, contentDescription = "当前背景") {
                StyledIcon(Icons.Rounded.Image, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("自定义背景", style = MaterialTheme.typography.titleSmall)
            Text(
                if (path != null) "显示在音乐库与设置下方，可调模糊与压暗" else "选一张图片作为音乐库与设置的背景",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(if (path != null) "更换图片" else "选择图片", onPick, style = PillStyle.TONAL, height = 36.dp)
                if (path != null) PillButton("移除", onClear, style = PillStyle.OUTLINED, height = 36.dp)
            }
        }
    }
}

@Composable
private fun ColorSourcePicker(fromCover: Boolean, onChange: (Boolean) -> Unit) {
    val controls: @Composable () -> Unit = {
        Row(if (vendorSettings()) Modifier.horizontalScroll(rememberScrollState()) else Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SourceChip("专辑封面", selected = fromCover) { onChange(true) }
            SourceChip("系统壁纸", selected = !fromCover) { onChange(false) }
        }
    }
    if (vendorSettings()) return VendorSetting(
        "莫奈取色", if (fromCover) "界面、弹窗与菜单随正在播放的专辑封面变色" else "跟随系统壁纸取色（Android 12 莫奈）",
        Modifier.settingsSearchTarget("莫奈取色"), icon = { IconTile(Icons.Rounded.Palette) }, below = controls,
    )
    if (iosLook()) return IosOptionRow(
        "莫奈取色", listOf(true to "专辑封面", false to "系统壁纸"), fromCover, onChange, Modifier.settingsSearchTarget("莫奈取色"),
        if (fromCover) "界面、弹窗与菜单随正在播放的专辑封面变色" else "跟随系统壁纸取色（Android 12 莫奈）", icon = { IconTile(Icons.Rounded.Palette) },
    )
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Rounded.Palette)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("莫奈取色", style = MaterialTheme.typography.titleSmall)
            Text(
                if (fromCover) "界面、弹窗与菜单随正在播放的专辑封面变色" else "跟随系统壁纸取色（Android 12 莫奈）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            controls()
        }
    }
}

@Composable
private fun FloatingColorRow(selected: Int, onSelect: (Int) -> Unit) {
    val palettes = com.olbyine.music.playback.FloatingLyrics.PALETTES
    val names = com.olbyine.music.playback.FloatingLyrics.PALETTE_NAMES
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("高亮颜色", style = MaterialTheme.typography.titleSmall)
        Text(names[selected.coerceIn(0, names.lastIndex)], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            palettes.forEachIndexed { index, pair ->
                val ring by animateColorAsState(
                    if (index == selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                    tween(160), label = "float-color",
                )
                Box(
                    Modifier.size(36.dp).border(2.dp, ring, CircleShape).padding(4.dp).clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(pair[0]), Color(pair[1]))))
                        .border(1.dp, Color.Black.copy(alpha = .12f), CircleShape)
                        .settingsPreview(index == selected) { onSelect(index) },
                )
            }
        }
    }
}

/** 桌面歌词小组件的样式选择：横向滑动的预览卡片，背景/封面用和小组件完全相同的绘制代码。 */
@Composable
private fun WidgetStyleRow(selected: Int, onSelect: (Int) -> Unit) {
    val context = LocalContext.current
    val styles = com.olbyine.music.playback.WIDGET_STYLES
    val current = com.olbyine.music.playback.widgetStyle(selected)
    val cardWidth = 172.dp
    val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { cardWidth.roundToPx() }
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        Text("小组件样式", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
        Text(
            "${current.name} · ${current.description}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(12.dp))
        // 静态、动态分开放：默认打开当前所选样式所在的一类
        var showAnimated by remember { mutableStateOf(current.animated) }
        val shown = remember(showAnimated) { styles.indices.filter { styles[it].animated == showAnimated } }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SourceChip("静态 ${styles.count { !it.animated }}", !showAnimated) { showAnimated = false }
            SourceChip("动态 ${styles.count { it.animated }}", showAnimated) { showAnimated = true }
        }
        Spacer(Modifier.height(12.dp))
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shown.size, key = { shown[it] }) { position ->
                val index = shown[position]
                val style = styles[index]
                val preview by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, style, widthPx) {
                    fun render(time: Float, state: com.olbyine.music.playback.MotionState) = runCatching {
                        com.olbyine.music.playback.LyricsWidgetRenderer.preview(context, style, widthPx, time, state).asImageBitmap()
                    }.getOrNull()
                    if (!style.animated) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { render(2.4f, com.olbyine.music.playback.MotionState()) }
                        return@produceState
                    }
                    // 动态样式在卡片里直接动起来（只有滑到可见的卡片会被组合，所以不会一次画全部）
                    val state = com.olbyine.music.playback.MotionState()
                    val start = android.os.SystemClock.uptimeMillis()
                    while (true) {
                        val time = 2.4f + (android.os.SystemClock.uptimeMillis() - start) / 1000f
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { render(time, state) } ?: value
                        kotlinx.coroutines.delay(50)
                    }
                }
                val active = index == selected
                val ring by animateColorAsState(
                    if (active) controlAccent() else Color.Transparent,
                    tween(160), label = "widget-style-ring",
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .width(cardWidth + 8.dp)
                            .border(2.dp, ring, softCorner(18.dp))
                            .padding(4.dp)
                            .clip(softCorner(14.dp))
                            // 模拟一张壁纸，半透明的「通透」样式也能看出效果
                            .background(Brush.linearGradient(listOf(Color(0xFF9CC3E4), Color(0xFFE9C9DA), Color(0xFFF3E3B5))))
                            .settingsPreview(active) { onSelect(index) },
                    ) {
                        Box(Modifier.width(cardWidth).height(cardWidth * (150f / 340f))) {
                            preview?.let {
                                androidx.compose.foundation.Image(it, contentDescription = style.name, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        style.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    if (vendorSettings()) return VendorChip(label, selected, onClick = onClick)
    val background by animateColorAsState(
        if (selected) controlAccent() else MaterialTheme.colorScheme.surfaceContainerHighest,
        label = "chip-bg",
    )
    val content by animateColorAsState(
        if (selected) onControlAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "chip-fg",
    )
    Box(
        Modifier.height(34.dp).glassPlate(background, shape = CircleShape, live = false)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

@Composable
private fun AppLogo() {
    Box(
        Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF5B47FF), Color(0xFFB04BEB), Color(0xFFFF5E8E)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_olbyine_glyph_light), null, Modifier.size(52.dp), tint = Color.White)
    }
}

@Composable
private fun AboutRow() {
    if (vendorSettings()) return VendorSetting(
        "Olbyine", "版本 ${BuildConfig.VERSION_NAME} 正式版 · R1230.1", iconSize = 52.dp, icon = { AppLogo() },
        end = { StyledIcon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) },
    )
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AppLogo()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("Olbyine", style = MaterialTheme.typography.titleLarge)
            Text(
                "版本 ${BuildConfig.VERSION_NAME} 正式版 · R1230.1",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StyledIcon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = .7f))
    }
}

@Composable
private fun ValuePill(text: String) {
    if (vendorSettings()) return VendorSettingValue(text)
    if (iosLook()) return Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
    Box(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .12f))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ThemePicker(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            val isSelected = mode == selected
            val borderWidth by animateDpAsState(if (isSelected) 2.dp else 1.dp, label = "theme-border")
            val borderColor by animateColorAsState(
                if (isSelected) controlAccent() else MaterialTheme.colorScheme.outlineVariant,
                label = "theme-border-color",
            )
            Column(
                Modifier.weight(1f)
                    .clip(softCorner(18.dp))
                    .settingsPreview(isSelected) { onSelect(mode) }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.fillMaxWidth().height(76.dp)
                        .clip(softCorner(14.dp))
                        .border(borderWidth, borderColor, softCorner(14.dp)),
                ) {
                    when (mode) {
                        ThemeMode.LIGHT -> ThemePreview(light = true, Modifier.fillMaxSize())
                        ThemeMode.DARK -> ThemePreview(light = false, Modifier.fillMaxSize())
                        ThemeMode.SYSTEM -> Row(Modifier.fillMaxSize()) {
                            ThemePreview(light = true, Modifier.weight(1f).fillMaxHeight())
                            ThemePreview(light = false, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    when (mode) {
                        ThemeMode.SYSTEM -> "跟随系统"
                        ThemeMode.LIGHT -> "浅色"
                        ThemeMode.DARK -> "深色"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ThemePreview(light: Boolean, modifier: Modifier) {
    val background = if (light) Color(0xFFF7F6F8) else Color(0xFF0B0B0E)
    val ink = if (light) Color(0xFF151419) else Color(0xFFF4F2F6)
    Column(modifier.background(background).padding(10.dp)) {
        Box(Modifier.fillMaxWidth(.7f).height(7.dp).clip(CircleShape).background(ink.copy(alpha = .85f)))
        Spacer(Modifier.height(5.dp))
        Box(Modifier.fillMaxWidth(.45f).height(5.dp).clip(CircleShape).background(ink.copy(alpha = .35f)))
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(5.dp))
            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(ink.copy(alpha = .25f)))
        }
    }
}

@Composable
private fun StylePicker(selected: UiStyle, onSelect: (UiStyle) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UiStyle.entries.forEach { style ->
            val isSelected = style == selected
            val border by animateColorAsState(
                if (isSelected) controlAccent() else MaterialTheme.colorScheme.outlineVariant,
                label = "style-border",
            )
            Column(
                Modifier
                    .weight(1f)
                    .clip(softCorner(16.dp))
                    .settingsPreview(isSelected) { onSelect(style) }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StylePreview(
                    style,
                    Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .clip(softCorner(14.dp))
                        .border(if (isSelected) 2.dp else 1.dp, border, softCorner(14.dp)),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    style.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StylePreview(style: UiStyle, modifier: Modifier) {
    // iOS 风格的控件是系统蓝，不管现在用的是哪种风格，小样都照实画
    val accent = if (style == UiStyle.IOS && !iosLook()) IosBlue else controlAccent()
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val paper = if (dark) Color(0xFF1B1B20) else Color(0xFFF2F2F6)
    val ink = if (dark) Color.White else Color.Black
    androidx.compose.foundation.Canvas(modifier.background(paper)) {
        val w = size.width
        val h = size.height
        val unit = w / 10f
        drawRoundRect(ink.copy(alpha = .07f), androidx.compose.ui.geometry.Offset(unit * .8f, unit * 1.2f),
            androidx.compose.ui.geometry.Size(w - unit * 1.6f, unit * 2.6f),
            androidx.compose.ui.geometry.CornerRadius(
                when (style) { UiStyle.IOS -> unit * .9f; UiStyle.HYPEROS -> unit * 1.1f; UiStyle.COLOROS -> unit * .7f; UiStyle.MATERIAL -> unit * .55f },
            ))
        drawRoundRect(ink.copy(alpha = .22f), androidx.compose.ui.geometry.Offset(unit * 1.5f, unit * 2.2f),
            androidx.compose.ui.geometry.Size(unit * 3.2f, unit * .55f), androidx.compose.ui.geometry.CornerRadius(unit * .3f))
        val trackW = unit * 2.4f
        val trackH = unit * 1.3f
        val trackX = w - unit * 1.5f - trackW
        val trackY = unit * 1.85f
        drawRoundRect(accent, androidx.compose.ui.geometry.Offset(trackX, trackY), androidx.compose.ui.geometry.Size(trackW, trackH),
            androidx.compose.ui.geometry.CornerRadius(trackH / 2))
        val thumbR = if (style == UiStyle.MATERIAL) trackH * .36f else trackH * .42f
        drawCircle(if (style == UiStyle.MATERIAL) Color.White.copy(alpha = .95f) else Color.White, thumbR,
            androidx.compose.ui.geometry.Offset(trackX + trackW - trackH / 2, trackY + trackH / 2))
        when (style) {
            UiStyle.IOS -> {
                val barW = w * .62f
                val barH = unit * 1.7f
                val x = (w - barW) / 2
                val y = h - barH - unit * .7f
                drawRoundRect(ink.copy(alpha = .10f), androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(barW, barH),
                    androidx.compose.ui.geometry.CornerRadius(barH / 2))
                drawRoundRect(Color.White.copy(alpha = if (dark) .35f else .9f), androidx.compose.ui.geometry.Offset(x, y),
                    androidx.compose.ui.geometry.Size(barW, barH), androidx.compose.ui.geometry.CornerRadius(barH / 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(unit * .08f))
                drawRoundRect(ink.copy(alpha = .14f), androidx.compose.ui.geometry.Offset(x + unit * .2f, y + unit * .2f),
                    androidx.compose.ui.geometry.Size(barW / 2 - unit * .2f, barH - unit * .4f), androidx.compose.ui.geometry.CornerRadius(barH / 2))
            }
            UiStyle.COLOROS -> {
                val barH = unit * 2f
                drawRect(ink.copy(alpha = .07f), androidx.compose.ui.geometry.Offset(0f, h - barH), androidx.compose.ui.geometry.Size(w, barH))
                drawCircle(accent, unit * .45f, androidx.compose.ui.geometry.Offset(w * .33f, h - barH / 2))
                drawCircle(ink.copy(alpha = .35f), unit * .45f, androidx.compose.ui.geometry.Offset(w * .67f, h - barH / 2))
            }
            UiStyle.HYPEROS -> {
                val barW = w - unit * 1.6f
                val barH = unit * 1.8f
                val y = h - barH - unit * .6f
                drawRoundRect(ink.copy(alpha = .10f), androidx.compose.ui.geometry.Offset(unit * .8f, y), androidx.compose.ui.geometry.Size(barW, barH),
                    androidx.compose.ui.geometry.CornerRadius(barH / 2))
                drawCircle(accent, unit * .42f, androidx.compose.ui.geometry.Offset(w * .35f, y + barH / 2))
                drawCircle(ink.copy(alpha = .35f), unit * .42f, androidx.compose.ui.geometry.Offset(w * .65f, y + barH / 2))
            }
            UiStyle.MATERIAL -> {
                val barH = unit * 2.4f
                drawRect(accent.copy(alpha = .08f), androidx.compose.ui.geometry.Offset(0f, h - barH), androidx.compose.ui.geometry.Size(w, barH))
                drawRoundRect(accent.copy(alpha = .30f), androidx.compose.ui.geometry.Offset(w * .33f - unit * .9f, h - barH + unit * .45f),
                    androidx.compose.ui.geometry.Size(unit * 1.8f, unit * .95f), androidx.compose.ui.geometry.CornerRadius(unit * .5f))
                drawCircle(ink.copy(alpha = .35f), unit * .3f, androidx.compose.ui.geometry.Offset(w * .67f, h - barH + unit * .92f))
            }
        }
    }
}

@Composable
private fun StorefrontRow(selected: String, onSelect: (String) -> Unit) {
    val regions = listOf("cn" to "中国大陆", "tw" to "台湾", "hk" to "香港", "us" to "美国", "jp" to "日本")
    val controls: @Composable () -> Unit = {
        Row(
            Modifier.padding(start = if (vendorSettings()) 0.dp else 50.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            regions.forEach { (code, label) ->
                SourceChip(label, selected = selected == code) { onSelect(code) }
            }
        }
    }
    if (vendorSettings()) return VendorSetting(
        "地区", "搜索封面、动态封面和歌词时优先使用的 Apple Music 地区，找不到时会自动换区",
        Modifier.settingsSearchTarget("地区"), icon = { IconTile(Icons.Rounded.Public) }, below = controls,
    )
    if (iosLook()) return IosOptionRow(
        "地区", regions, selected, onSelect, Modifier.settingsSearchTarget("地区"),
        "搜索封面、动态封面和歌词时优先使用的 Apple Music 地区，找不到时会自动换区", icon = { IconTile(Icons.Rounded.Public) },
    )
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Public)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("地区", style = MaterialTheme.typography.titleSmall)
                Text(
                    "搜索封面、动态封面和歌词时优先使用的 Apple Music 地区，找不到时会自动换区",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        controls()
    }
}

@Composable
private fun AppleTokenDialog(hasToken: Boolean, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var value by remember { mutableStateOf("") }
    OlbyineDialog(
        onDismissRequest = onDismiss,
        title = "Apple Music 订阅令牌",
        confirmButton = { GlassTextButton(onClick = { onSave(value) }, enabled = value.trim().length > 20) { Text("保存") } },
        dismissButton = {
            Row {
                if (hasToken) GlassTextButton(destructive = true, onClick = { onSave(null) }) { Text("清除") }
                GlassTextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    ) {
        Column(Modifier.heightIn(max = 340.dp).pageVerticalScroll(rememberScrollState())) {
            Text(
                "Apple Music 的歌词只提供给订阅用户，所以需要你自己的 media-user-token：\n" +
                    "1. 在电脑浏览器登录 music.apple.com（需要有效订阅）；\n" +
                    "2. 打开开发者工具 → 应用（Application）→ Cookie → music.apple.com；\n" +
                    "3. 复制 media-user-token 的值粘贴到下面。\n\n" +
                    "令牌只保存在本机，只会发送给 Apple 用来获取歌词。封面、艺人资料和动态封面不需要它。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OlbyineTextField(value, { value = it }, if (hasToken) "替换为新的令牌" else "media-user-token")
        }
    }
}

@Composable
private fun UsbDriverRow(state: UsbDriverState, onRetry: () -> Unit) {
    val (label, tone) = when (state.status) {
        UsbDriverStatus.OFF -> "已关闭" to StatusTone.IDLE
        UsbDriverStatus.NO_DEVICE -> "等待插入 USB DAC" to StatusTone.IDLE
        UsbDriverStatus.NEEDS_PERMISSION -> "需要 USB 访问权限" to StatusTone.WARN
        UsbDriverStatus.READY -> "已独占 DAC，等待播放" to StatusTone.ACTIVE
        UsbDriverStatus.STREAMING -> (if (state.bitPerfect) "直连输出中 · 比特精确" else "直连输出中") to StatusTone.ACTIVE
        UsbDriverStatus.UNSUPPORTED -> "这个设备不是标准 USB 音频设备" to StatusTone.WARN
        UsbDriverStatus.ERROR -> "驱动出错" to StatusTone.ERROR
    }
    val dotColor by animateColorAsState(
        when (tone) {
            StatusTone.ACTIVE -> MaterialTheme.colorScheme.primary
            StatusTone.WARN -> Color(0xFFE0A33A)
            StatusTone.ERROR -> MaterialTheme.colorScheme.error
            StatusTone.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f)
        },
        label = "usb-driver-dot",
    )
    val details = listOfNotNull(state.deviceName, state.format, state.detail, state.capabilities?.let { "支持：$it" })
    val canRetry = state.status == UsbDriverStatus.NEEDS_PERMISSION || state.status == UsbDriverStatus.ERROR ||
        state.status == UsbDriverStatus.NO_DEVICE
    if (vendorSettings()) return VendorSetting(
        label, details.joinToString("\n"), highlighted = tone == StatusTone.ACTIVE,
        icon = { Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor)) },
        below = if (!canRetry) null else { { PillButton("重新连接", onRetry, style = PillStyle.TONAL, height = 34.dp) } },
    )
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(top = 6.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = if (tone == StatusTone.ACTIVE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            details.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canRetry) {
                Spacer(Modifier.height(8.dp))
                PillButton("重新连接", onRetry, style = PillStyle.TONAL, height = 34.dp)
            }
        }
    }
}

@Composable
private fun GlassPage(state: MainUiState, viewModel: MainViewModel) {
    val saved = state.settings.glassTuning
    val save: (GlassTuning) -> Unit = { viewModel.setGlassTuning(it.highlight, it.blur, it.opacity, it.refraction, it.gyro) }
    var draft by remember(saved) { mutableStateOf(saved) }
    GlassPreview(
        tuning = draft,
        tracks = state.tracks,
        liquid = LocalGlasmio.current || state.settings.liquidGlassEnabled,
        modifier = Modifier.padding(horizontal = LocalStyleSpec.current.cardMargin).padding(top = 10.dp, bottom = 6.dp),
    )
    SettingsGroup("") { GlassTuningEditor(saved, onDraft = { draft = it }, onChange = save) }
}

@Composable
private fun GlassTuningEditor(tuning: GlassTuning, onDraft: (GlassTuning) -> Unit, onChange: (GlassTuning) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp)) {
        Text("预设", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTuning.PRESETS.forEach { (name, preset) ->
                val active = preset.copy(gyro = tuning.gyro) == tuning
                if (vendorSettings()) SourceChip(name, active) { onChange(preset.copy(gyro = tuning.gyro)) }
                else Text(
                    name,
                    Modifier.glassPlate(if (active) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surfaceContainerHigh, shape = CircleShape, live = false)
                        .clickable { onChange(preset.copy(gyro = tuning.gyro)) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Text(
            if (LocalStyleSpec.current.legacy) "老版玻璃沿用这里的参数。切回新版时，设置会保留。"
            else "iOS 风格下，导航栏、底栏、按钮、标签、搜索框、菜单和弹窗都用玻璃；玻璃面板里的按钮不再叠一层玻璃。安卓原生风格不使用玻璃。",
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val pct: (Float) -> String = { "${(it * 100).roundToInt()}%" }
    SliderRow("不透明度", { value ->
        when {
            kotlin.math.abs(value - 1f) < .05f -> "默认"
            value <= .3f -> "通透"
            value >= 1.7f -> "着色"
            else -> pct(value)
        }
    }, tuning.opacity, 0f..2f, onDrag = { onDraft(tuning.copy(opacity = it)) }) { onChange(tuning.copy(opacity = it)) }
    SliderRow("模糊", pct, tuning.blur, .3f..2f, onDrag = { onDraft(tuning.copy(blur = it)) }) { onChange(tuning.copy(blur = it)) }
    SliderRow("折射强度", pct, tuning.refraction, 0f..2.5f, onDrag = { onDraft(tuning.copy(refraction = it)) }) { onChange(tuning.copy(refraction = it)) }
    SliderRow("高光", pct, tuning.highlight, 0f..2f, onDrag = { onDraft(tuning.copy(highlight = it)) }) { onChange(tuning.copy(highlight = it)) }
    Spacer(Modifier.height(6.dp))
    GroupDivider()
    SettingSwitch(Icons.Rounded.BlurOn, "高光随手机倾斜移动", "边缘高光跟随陀螺仪（重力感应），像真实玻璃一样随角度流动",
        tuning.gyro) { onChange(tuning.copy(gyro = it)) }
}

/** 屏幕支持的最高刷新率，用作小组件帧率滑块的上限。 */
private fun displayMaxRefreshRate(context: android.content.Context): Float {
    val manager = context.getSystemService(android.hardware.display.DisplayManager::class.java)
    val display = manager?.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return 60f
    val best = display.supportedModes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
    return best.roundToIntCompat().toFloat().coerceIn(30f, 240f)
}

private fun Float.roundToIntCompat(): Int = kotlin.math.round(this).toInt()


@Composable
private fun AnimeThemePicker(selected: String, onSelect: (String) -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val options = listOf(null) + AnimeThemes.options
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val id = option?.id.orEmpty()
            val isSelected = if (option == null) !AnimeThemes.valid(selected) else id == selected
            val borderWidth by animateDpAsState(if (isSelected) 2.dp else 1.dp, label = "anime-border")
            val borderColor by animateColorAsState(
                if (isSelected) controlAccent() else MaterialTheme.colorScheme.outlineVariant,
                label = "anime-border-color",
            )
            Column(
                Modifier.weight(1f)
                    .clip(softCorner(16.dp))
                    .settingsPreview(isSelected) { onSelect(id) }
                    .padding(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.fillMaxWidth().height(96.dp)
                        .clip(softCorner(12.dp))
                        .border(borderWidth, borderColor, softCorner(12.dp)),
                ) {
                    if (option == null) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                            Text("Aa", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        AnimeBackdrop(option.id, dark, Modifier.fillMaxSize(), animated = isSelected)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    option?.label ?: "关闭",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) controlAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}


// ------------------------------------------------------------ USB 独占：重写后的面板

@Composable
private fun UsbExclusivePanel(state: UsbDriverState, settings: com.olbyine.music.data.UserSettings, viewModel: MainViewModel) {
    val ready = state.status == UsbDriverStatus.READY || state.status == UsbDriverStatus.STREAMING
    val plugged = androidx.compose.runtime.produceState<String?>(null, state.status) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.olbyine.music.playback.usb.UsbAudioDriver.pluggedDeviceName() }.getOrNull()
        }
    }.value
    val stats by androidx.compose.runtime.produceState<com.olbyine.music.playback.usb.UsbLiveStats?>(null, state.status) {
        while (state.status == UsbDriverStatus.STREAMING) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.olbyine.music.playback.usb.UsbAudioDriver.liveStats() }.getOrNull()
            }
            kotlinx.coroutines.delay(500)
        }
        value = null
    }
    val (label, tone) = when (state.status) {
        UsbDriverStatus.OFF -> "已关闭" to StatusTone.IDLE
        UsbDriverStatus.NO_DEVICE -> "等待插入 USB DAC" to StatusTone.IDLE
        UsbDriverStatus.NEEDS_PERMISSION -> "需要 USB 访问权限" to StatusTone.WARN
        UsbDriverStatus.READY -> "已独占，等待播放" to StatusTone.ACTIVE
        UsbDriverStatus.STREAMING -> "正在直连输出" to StatusTone.ACTIVE
        UsbDriverStatus.UNSUPPORTED -> "不是标准 USB 音频设备" to StatusTone.WARN
        UsbDriverStatus.ERROR -> "连接出错" to StatusTone.ERROR
    }
    val toneColor = when (tone) {
        StatusTone.ACTIVE -> MaterialTheme.colorScheme.primary
        StatusTone.WARN -> Color(0xFFE0A33A)
        StatusTone.ERROR -> MaterialTheme.colorScheme.error
        StatusTone.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val info = state.info
    val name = info?.product ?: state.deviceName ?: plugged ?: "未检测到 USB DAC"

    // ---------- 设备：和其他设置页一样的分组卡片
    SettingsGroup("设备") {
        val sub = listOfNotNull(info?.manufacturer, info?.chip?.takeIf { info.manufacturer == null }).joinToString(" · ")
        if (vendorSettings()) VendorSetting(
            name, sub, icon = { IconTile(Icons.Rounded.Usb) },
            below = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(toneColor))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = toneColor)
                }
            },
        ) else Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Usb)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(toneColor))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = toneColor)
                }
            }
        }
        state.format?.let { format ->
            GroupDivider()
            if (vendorSettings()) VendorSetting(format, end = { if (state.bitPerfect) ValuePill("比特精确") })
            else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(format, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (state.bitPerfect) ValuePill("比特精确")
            }
        }
        state.detail?.let {
            GroupDivider()
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        }
        if (state.status == UsbDriverStatus.NEEDS_PERMISSION || state.status == UsbDriverStatus.ERROR || state.status == UsbDriverStatus.NO_DEVICE) {
            Box(Modifier.padding(start = 66.dp, bottom = 14.dp)) {
                PillButton("重新连接", viewModel::retryUsbDriver, style = PillStyle.TONAL, height = 34.dp)
            }
        }
    }

    HeadphoneCard(dacName = info?.product)

    // ---------- 实时传输
    stats?.let { live ->
        SettingsGroup("实时传输") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row {
                    Text("缓冲", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text("${live.bufferedMs} / ${live.capacityMs} ms", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(8.dp))
                val fill = if (live.capacityMs > 0) (live.bufferedMs.toFloat() / live.capacityMs).coerceIn(0f, 1f) else 0f
                val barColor = when { fill < .15f -> MaterialTheme.colorScheme.error; fill < .3f -> Color(0xFFE0A33A); else -> MaterialTheme.colorScheme.primary }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxWidth(fill).height(8.dp).clip(CircleShape).background(barColor))
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UsbStat("断音次数", live.underruns.toString(), Modifier.weight(1f), warn = live.underruns > 0)
                    UsbStat("DAC 实测时钟", if (live.measuredRate > 0) "%.1f Hz".format(live.measuredRate) else "自适应", Modifier.weight(1f))
                    UsbStat("自动恢复", "${live.restarts} 次", Modifier.weight(1f), warn = live.restarts > 0)
                }
                if (live.underruns > 0) {
                    Spacer(Modifier.height(10.dp))
                    Text("出现过断音：可以在下面把缓冲调到“稳定”或更长", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    // ---------- 音量
    if (ready && settings.usbVolumeMode != UsbVolumeMode.FIXED) {
        SettingsGroup("音量") {
            SliderRow(
                if (state.hardwareVolume) "DAC 音量（硬件，不影响比特精确）" else "DAC 音量（软件）",
                { "${it.roundToInt()} / ${state.volumeSteps}" },
                state.volume.toFloat(),
                0f..settings.usbMaxVolume * state.volumeSteps / 100f,
                onValue = { viewModel.setUsbVolume(it.roundToInt()) },
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    // ---------- 设备详情
    if (info != null) {
        SettingsGroup("设备详情") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                UsbDetail("型号", info.product)
                info.manufacturer?.let { UsbDetail("厂商", it) }
                info.chip?.let { UsbDetail("方案", it) }
                UsbDetail("VID:PID", "%04X:%04X".format(info.vendorId, info.productId))
                UsbDetail("接口", listOfNotNull(info.usbVersion, info.speed, "UAC ${info.uac}.0").joinToString(" · "))
                UsbDetail("输出端", info.outputs.joinToString("、").ifBlank { "未报告" })
                info.serial?.let { UsbDetail("序列号", it) }
                state.capabilities?.takeIf { it.isNotBlank() }?.let { UsbDetail("支持格式", it) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "插在小尾巴上的有线耳机走的是模拟信号，USB 协议里没有耳机型号这项信息，所以只能显示 DAC 报告的输出端类型；USB-C 数字耳机则会直接显示为上面的型号。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UsbStat(title: String, value: String, modifier: Modifier, warn: Boolean = false) {
    Column(modifier.clip(softCorner(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.Bold),
            color = if (warn) Color(0xFFE0A33A) else MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun UsbDetail(title: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(88.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun UsbBufferPresets(current: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(120 to "低延迟", 240 to "均衡", 480 to "稳定", 800 to "超稳").forEach { (ms, label) ->
            val selected = current == ms
            if (vendorSettings()) SourceChip("$label · $ms ms", selected) { onSelect(ms) }
            else Column(
                Modifier.glassPlate(if (selected) controlAccent() else MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(14.dp), live = false)
                    .clickable { onSelect(ms) }.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) onControlAccent() else MaterialTheme.colorScheme.onSurface)
                Text("$ms ms", style = MaterialTheme.typography.labelSmall, color = if (selected) onControlAccent().copy(alpha = .8f) else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
