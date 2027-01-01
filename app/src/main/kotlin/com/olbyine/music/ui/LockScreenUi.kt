package com.olbyine.music.ui

import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import android.graphics.RuntimeShader
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.requiredSize
import com.olbyine.music.data.LockScreenPrefs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.data.LyricsDocument
import com.olbyine.music.data.UserSettings
import com.olbyine.music.playback.AudioEnergy
import com.olbyine.music.playback.PlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 锁屏样式。参考 iOS 锁屏的正在播放、Apple Music 全屏歌词、Pixel / Nothing 的大时钟、
 * 网易云黑胶、Spotify 分屏、随身听卡带、Android 媒体卡片等设计。
 * 所有样式的歌词都由 LyricKt 渲染（逐字、对唱、和声、间奏圆点都保留）。
 */
internal enum class LockStyle(val id: String, val title: String, val description: String, val light: Boolean = false) {
    CLASSIC("classic", "经典歌词", "大时钟、整屏滚动歌词和完整控制"),
    COVER("cover", "大封面", "像 iOS 锁屏的正在播放：大封面加歌词"),
    IMMERSIVE("immersive", "沉浸歌词", "像 Apple Music 全屏歌词：歌词铺满，信息收在顶部"),
    SPLIT("split", "分屏", "上半屏是封面，往下渐变进歌词"),
    VINYL("vinyl", "彩胶唱片", "奶油色纸面上一张封面取色的半透明彩胶，从唱片封套里探出来", light = true),
    BIG_CLOCK("bigclock", "巨型时钟", "Pixel、Nothing 那样的两行大时钟"),
    POSTER("poster", "音乐月刊", "杂志封面：深红刊头、大字标题、黑色底栏"),
    CASSETTE("cassette", "磁带", "随身听卡带，磁带随进度从左卷到右"),
    RING("ring", "圆环", "慢慢转动的圆形封面，外圈是进度"),
    AFTERGLOW("afterglow", "余晖", "封面化成一片柔光，时间像一行舒展的字"),
    SPECTRUM("spectrum", "律动频谱", "Avee、Vizzy 式音乐可视化：环形、条形、波形，低音驱动震动和粒子"),
    NEON("neon", "霓虹", "封面取色的发光歌词和时钟"),
    MINIMAL("minimal", "极简", "纯黑底、细字体，OLED 屏幕更省电"),
    POLAROID("polaroid", "拍立得", "相纸边框的封面，播放时微微倾斜"),
    TERMINAL("terminal", "终端", "黑底绿字，像在命令行里看歌词"),
    CUSTOM("custom", "自定义", "用锁屏设计器自己做的样式"),
    ;

    companion object {
        fun of(id: String?): LockStyle = when (id) {
            "card" -> AFTERGLOW // 旧版“玻璃卡片”
            else -> entries.firstOrNull { it.id == id } ?: CLASSIC
        }
    }
}

private val LockFallbackColors = listOf(
    0xFF2A2340.toInt(), 0xFF3D2B52.toInt(), 0xFF1F2E48.toInt(),
    0xFF432A3E.toInt(), 0xFF22344A.toInt(), 0xFF30264A.toInt(),
)

private val Tabular = TextStyle(fontFeatureSettings = "tnum")
private val SideMargin = 28.dp
private val SoftShadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 2f), 12f)

/** 预览里渲染样式时为 true：不套系统栏内边距。 */
internal val LocalLockPreview = staticCompositionLocalOf { false }

/** 一个样式需要的全部数据和操作。 */
@Stable
internal class LockModel(
    val app: OlbyineApplication,
    val playback: PlaybackState,
    val settings: UserSettings,
    val lyrics: LyricsDocument,
    val lyricsReady: Boolean,
    val hasLyrics: Boolean,
    val cover: ImageBitmap?,
    val coverPath: String?,
    val mediaId: String?,
    val accent: Color,
) {
    val title: String get() = playback.currentTitle.orEmpty()
    val artist: String get() = playback.currentArtist.orEmpty()
    val album: String get() = playback.currentAlbum.orEmpty()
    val playing: Boolean get() = playback.playWhenReady
    fun toggle() = app.playback.togglePlayPause()
    fun next() = app.playback.skipNext()
    fun previous() = app.playback.skipPrevious()
    fun seek(ms: Long) = app.playback.seekTo(ms)
}

/** 当前播放的歌曲、歌词、封面和取色，锁屏、设置页预览和设计器共用。 */
@Composable
internal fun rememberLockModel(): LockModel {
    val app = LocalContext.current.applicationContext as OlbyineApplication
    val playback by app.playback.state.collectAsStateWithLifecycle()
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val lyrics by app.lyricsHub.document.collectAsStateWithLifecycle()
    val mediaId = playback.currentMediaId
    LaunchedEffect(mediaId) { if (mediaId != null) app.lyricsHub.setCurrent(mediaId) }

    val coverPath by produceState<String?>(null, mediaId, playback.currentArtwork) {
        value = lockCoverPath(app, mediaId, playback.currentArtwork)
    }
    val cover by produceState<ImageBitmap?>(null, coverPath) {
        value = coverPath?.let { path -> withContext(Dispatchers.IO) { decodeCover(path, 900)?.asImageBitmap() } }
    }
    val accent by produceState(Color(0xFFFF5FA2), cover) {
        cover?.let { bitmap -> value = withContext(Dispatchers.Default) { runCatching { vividAccent(bitmap) }.getOrDefault(value) } }
    }
    val ready = lyrics.trackId == mediaId
    return LockModel(app, playback, settings, lyrics, ready, ready && lyrics.lines.isNotEmpty(), cover, coverPath, mediaId, accent)
}

/** 按样式画出整屏内容。 */
@Composable
internal fun LockStyleContent(style: LockStyle, model: LockModel) {
    when (style) {
        LockStyle.CLASSIC -> ClassicStyle(model)
        LockStyle.COVER -> CoverStyle(model)
        LockStyle.IMMERSIVE -> ImmersiveStyle(model)
        LockStyle.SPLIT -> SplitStyle(model)
        LockStyle.VINYL -> VinylStyle(model)
        LockStyle.BIG_CLOCK -> BigClockStyle(model)
        LockStyle.POSTER -> PosterStyle(model)
        LockStyle.CASSETTE -> CassetteStyle(model)
        LockStyle.RING -> RingStyle(model)
        LockStyle.AFTERGLOW -> AfterglowStyle(model)
        LockStyle.SPECTRUM -> SpectrumStyle(model)
        LockStyle.NEON -> NeonStyle(model)
        LockStyle.MINIMAL -> MinimalStyle(model)
        LockStyle.POLAROID -> PolaroidStyle(model)
        LockStyle.TERMINAL -> TerminalStyle(model)
        LockStyle.CUSTOM -> CustomStyle(model)
    }
}

/**
 * 缩小的实时预览：按 390×844 的手机尺寸渲染，再整体缩放进 [modifier] 的大小。
 * 歌词、频谱、转盘都是真实在动的。
 */
@Composable
internal fun LockStylePreview(style: LockStyle, model: LockModel, modifier: Modifier) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth / PreviewWidth, maxHeight / PreviewHeight)
        Box(
            Modifier.requiredSize(PreviewWidth, PreviewHeight).graphicsLayer {
                scaleX = scale
                scaleY = scale
            }.background(Color.Black),
        ) {
            CompositionLocalProvider(LocalLockPreview provides true) { LockStyleContent(style, model) }
        }
    }
}

internal val PreviewWidth = 390.dp
internal val PreviewHeight = 844.dp

@Composable
private fun CustomStyle(m: LockModel) {
    val context = LocalContext.current
    val prefs = remember { LockScreenPrefs.get(context) }
    val id by prefs.customDesign.collectAsState()
    val revision by LockDesignStore.revision.collectAsState()
    val design by produceState<LockDesign?>(null, id, revision) {
        value = id?.let { withContext(Dispatchers.IO) { LockDesignStore.load(context, it) } }
    }
    val shown = design
    if (shown == null) {
        ClassicStyle(m)
        return
    }
    LockDesignCanvas(shown, m, Modifier.fillMaxSize(), interactive = !LocalLockPreview.current)
}

/**
 * 上滑离开时画面的位移。拖动直接改数值，动画同一时间只留最新的一个。
 * 以前每一小段拖动都另起协程去改，松手那一刻收尾动画先开始，排在后面的最后一小段又把它取消，画面就停在半路、越滑越黑。
 */
private class LockLift(private val scope: kotlinx.coroutines.CoroutineScope) {
    var offset by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    private var motion: kotlinx.coroutines.Job? = null

    fun drag(delta: Float, farthest: Float) {
        motion?.cancel()
        offset = (offset + delta).coerceIn(-farthest, 0f)
    }

    /** 回到原位 */
    fun settle(velocity: Float = 0f) = play { moveTo(0f, spring(dampingRatio = .8f, stiffness = 400f), velocity) }

    /** 推走并请求解锁；解锁成功页面就关了，没成功（取消、没反应）过一会儿自己回到原位 */
    fun leave(target: Float, onGone: () -> Unit) = play {
        moveTo(target, tween(220))
        onGone()
        delay(400)
        moveTo(0f, spring(dampingRatio = .8f, stiffness = 380f))
    }

    private fun play(block: suspend () -> Unit) {
        motion?.cancel()
        motion = scope.launch { block() }
    }

    private suspend fun moveTo(target: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>, velocity: Float = 0f) {
        if (offset == target) return
        androidx.compose.animation.core.animate(offset, target, velocity, spec) { value, _ -> offset = value.coerceAtMost(0f) }
    }
}

@Composable
internal fun LockScreenPlayer(
    onDismiss: () -> Unit,
    onFinish: () -> Unit,
    resets: kotlinx.coroutines.flow.StateFlow<Int> = remember { kotlinx.coroutines.flow.MutableStateFlow(0) },
) {
    val model = rememberLockModel()
    val app = model.app
    val playback = model.playback
    val mediaId = model.mediaId
    // 队列被清空就没什么可显示的了
    LaunchedEffect(playback.connected, mediaId) {
        if (playback.connected && mediaId == null) {
            delay(1_500)
            if (app.playback.state.value.currentMediaId == null) onFinish()
        }
    }
    val prefs = remember { LockScreenPrefs.get(app) }
    val style = LockStyle.of(model.settings.lockScreenStyle)
    // 浅色样式用深色状态栏图标
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = style.light
        }
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val lift = remember(scope) { LockLift(scope) }
    val threshold = with(density) { 120.dp.toPx() }
    val dragState = rememberDraggableState { delta -> lift.drag(delta, farthest = threshold * 2.4f) }
    // 解锁被取消 / 重新回到前台 / 再次熄屏拉起：把上滑推走的画面放回原位。
    // 原来只靠上滑后固定等 400ms 再弹回，可页面在后台时动画时钟是停的，经常卡在推走（几乎全透明）的状态 = 黑屏
    LaunchedEffect(resets) {
        var first = true
        resets.collect {
            if (first) { first = false; return@collect }
            lift.settle()
        }
    }
    var toast by remember { mutableStateOf<String?>(style.title + " · 双击空白处换样式") }
    var toastText by remember { mutableStateOf(toast.orEmpty()) }
    if (toast != null) toastText = toast!!
    LaunchedEffect(toast) { if (toast != null) { delay(2_200); toast = null } }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            // 上滑离开：歌词区域自己处理触摸，其余地方都能上滑
            .draggable(
                dragState,
                Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (lift.offset < -threshold || velocity < -1_800f) lift.leave(-threshold * 2.4f, onDismiss)
                    else lift.settle(velocity)
                },
            )
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    val current = LockStyle.of(app.settings.settings.value.lockScreenStyle)
                    val choices = LockStyle.entries.filter { it != LockStyle.CUSTOM || prefs.customDesign.value != null }
                    val next = choices[(choices.indexOf(current) + 1) % choices.size]
                    app.settings.setLockScreenStyle(next.id)
                    toast = next.title
                })
            },
    ) {
        Crossfade(style, animationSpec = tween(420), label = "lock-style") { current ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    translationY = lift.offset
                    alpha = (1f + lift.offset / (threshold * 2.6f)).coerceIn(0f, 1f)
                },
            ) {
                LockStyleContent(current, model)
            }
        }
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(200)) + scaleIn(initialScale = .92f),
            exit = fadeOut(tween(300)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Text(
                toastText, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC1C1C1E))
                    .border(.5.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

// ================================================================ 样式

@Composable
private fun ClassicStyle(m: LockModel) {
    LockBackdrop(m, dim = .18f)
    LockColumn {
        LockClock(Modifier.fillMaxWidth().padding(top = 18.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (m.lyricsReady && !m.hasLyrics) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LockCover(m, Modifier.size(minOf(maxWidth - 72.dp, maxHeight - 32.dp).coerceIn(120.dp, 400.dp)), 20.dp, elevation = 24.dp)
                }
            } else {
                LockLyrics(m, Modifier.fillMaxSize(), align = .32f, fadeTop = 72.dp, fadeBottom = 96.dp)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = SideMargin)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (m.hasLyrics) {
                    LockCover(m, Modifier.size(52.dp), 10.dp)
                    Spacer(Modifier.width(14.dp))
                }
                LockTitle(m, Modifier.weight(1f))
            }
            Spacer(Modifier.height(18.dp))
            LockProgress(m)
            LockControls(m)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun CoverStyle(m: LockModel) {
    LockBackdrop(m, dim = .22f)
    LockColumn {
        LockClock(Modifier.fillMaxWidth().padding(top = 14.dp), size = 70.sp, weight = FontWeight.SemiBold)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 36.dp), contentAlignment = Alignment.Center) {
            val edge = minOf(maxWidth, maxHeight - 12.dp).coerceIn(140.dp, 400.dp)
            val scale by animateFloatAsState(if (m.playing) 1f else .88f, spring(dampingRatio = .72f, stiffness = 240f), label = "cover-scale")
            LockCover(m, Modifier.size(edge).graphicsLayer { scaleX = scale; scaleY = scale }, 16.dp, elevation = 30.dp)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = SideMargin)) {
            LockTitle(m, Modifier.fillMaxWidth(), titleSize = 21.sp)
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 22f)
            LockProgress(m)
            LockControls(m)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun ImmersiveStyle(m: LockModel) {
    LockBackdrop(m, dim = .26f)
    LockColumn {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LockCover(m, Modifier.size(46.dp), 9.dp)
            Spacer(Modifier.width(12.dp))
            LockTitle(m, Modifier.weight(1f), titleSize = 16.sp, subSize = 13.sp)
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(rememberClockText(), color = Color.White, style = Tabular.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
                Text(rememberDateText(short = true), color = Color.White.copy(alpha = .6f), fontSize = 11.sp)
            }
        }
        LockLyrics(m, Modifier.weight(1f).fillMaxWidth(), align = .38f, scale = 1.12f, fadeTop = 80.dp, fadeBottom = 110.dp)
        Column(Modifier.padding(horizontal = SideMargin)) {
            LockProgress(m)
            LockControls(m, compact = true)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun SplitStyle(m: LockModel) {
    LockBackdrop(m, dim = .35f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val coverHeight = maxHeight * .5f
        Box(Modifier.fillMaxWidth().height(coverHeight)) {
            if (m.cover != null) Image(m.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = .35f), .3f to Color.Transparent, .7f to Color.Transparent, 1f to Color(0xFF0B0B0F)),
                ),
            )
        }
        Box(Modifier.fillMaxSize().padding(top = coverHeight).background(Color(0xFF0B0B0F).copy(alpha = .55f)))
        LockColumn {
            Row(Modifier.fillMaxWidth().padding(horizontal = SideMargin, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                Text(rememberClockText(), color = Color.White, style = Tabular.copy(fontSize = 52.sp, fontWeight = FontWeight.Bold, shadow = SoftShadow))
                Spacer(Modifier.width(10.dp))
                Text(rememberDateText(), color = Color.White.copy(alpha = .85f), fontSize = 14.sp, modifier = Modifier.padding(bottom = 9.dp), style = TextStyle(shadow = SoftShadow))
            }
            Spacer(Modifier.weight(.62f))
            Column(Modifier.padding(horizontal = SideMargin)) {
                Text(m.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(shadow = SoftShadow))
                Text(m.artist, color = Color.White.copy(alpha = .72f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            LockLyrics(m, Modifier.weight(1f).fillMaxWidth(), align = .3f, scale = .82f, fadeTop = 36.dp, fadeBottom = 56.dp)
            Column(Modifier.padding(horizontal = SideMargin)) {
                LockProgress(m)
                LockControls(m, compact = true)
                UnlockHint(Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

// ---------------------------------------------------------------- 彩胶唱片（参考 Stringers · Tinted Pressing）

private val PaperCanvas = Color(0xFFF1E8D8)
private val Paper = Color(0xFFFBF5E9)
private val Ink = Color(0xFF2B1C12)
private val InkSecondary = Color(0xFF7D6A57)
private val MonoCaps = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)

/** 把封面强调色调成在奶油纸上好看的胶片色（tint）和描纹路用的深色（deep）。 */
private fun pressingTint(accent: Color): Pair<Color, Color> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    val tint = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1].coerceIn(.72f, .9f), .9f)))
    val deep = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], .92f, .62f)))
    return tint to deep
}

@Composable
private fun VinylStyle(m: LockModel) {
    val (tint, deep) = remember(m.accent) { pressingTint(m.accent) }
    Box(Modifier.fillMaxSize().background(PaperCanvas))
    LockColumn {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text(rememberClockText(), color = Ink, fontFamily = FontFamily.Serif, style = Tabular.copy(fontSize = 58.sp, lineHeight = 60.sp, letterSpacing = (-1.5).sp))
            Spacer(Modifier.weight(1f))
            Text(rememberDateText(short = true), color = InkSecondary, style = MonoCaps, modifier = Modifier.padding(bottom = 12.dp))
        }
        // 封套在左，彩胶从封套后面往右探出，越过屏幕边缘
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val sleeve = minOf(maxWidth * .62f, maxHeight * .86f).coerceAtLeast(120.dp)
            val disc = sleeve * 1.02f
            TintedDisc(m, tint, deep, Modifier.size(disc).align(Alignment.CenterStart).offset(x = 24.dp + sleeve * .48f))
            Box(
                Modifier.align(Alignment.CenterStart).padding(start = 24.dp).size(sleeve)
                    .shadow(16.dp, RoundedCornerShape(2.dp), ambientColor = Ink, spotColor = Ink)
                    .clip(RoundedCornerShape(2.dp)).background(Color(0xFFF7EEDC)),
            ) {
                if (m.cover != null) {
                    Image(m.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.MusicNote, null, tint = InkSecondary, modifier = Modifier.align(Alignment.Center).fillMaxSize(.3f))
                }
            }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            if (m.album.isNotBlank()) {
                Text(m.album.uppercase(), color = deep, style = MonoCaps, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
            }
            Text(
                m.title, color = Ink, fontFamily = FontFamily.Serif, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-.6).sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(m.artist, color = InkSecondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(12.dp))
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 19f, tint = Ink)
            GrooveScrubber(m, deep, tint)
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PaperButton(Icons.Rounded.SkipPrevious, "上一首") { m.previous() }
                PressSurface(if (m.playing) "暂停" else "播放", Modifier.width(108.dp).height(54.dp), onClick = { m.toggle() }) {
                    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            m.playing,
                            transitionSpec = { (fadeIn(tween(160)) + scaleIn(initialScale = .6f)) togetherWith (fadeOut(tween(120)) + scaleOut(targetScale = .6f)) },
                            label = "pill-icon",
                        ) { playing ->
                            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Paper, modifier = Modifier.size(28.dp))
                        }
                    }
                }
                PaperButton(Icons.Rounded.SkipNext, "下一首") { m.next() }
            }
            UnlockHint(Modifier.align(Alignment.CenterHorizontally), tint = InkSecondary)
        }
    }
}

@Composable
private fun PaperButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    PressSurface(label, Modifier.size(50.dp), onClick) {
        Box(
            Modifier.fillMaxSize().background(Paper, CircleShape).border(.6.dp, Ink.copy(alpha = .12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = Ink, modifier = Modifier.size(24.dp)) }
    }
}

/** 半透明彩胶：纹路、留白的音轨间隔、纸标签，投影带着胶片自己的颜色。 */
@Composable
private fun TintedDisc(m: LockModel, tint: Color, deep: Color, modifier: Modifier) {
    val spin = rememberSpin(m.playback.isPlaying, 9f)
    val grooves = remember(m.mediaId) {
        val random = java.util.Random((m.mediaId ?: "lock").hashCode().toLong())
        FloatArray(56) { .1f + random.nextFloat() * .2f }
    }
    Canvas(modifier) {
        val r = size.minDimension / 2
        val shadowCenter = center + Offset(-.05f * r, .1f * r)
        drawCircle(
            Brush.radialGradient(0f to tint.copy(alpha = .42f), .8f to tint.copy(alpha = .22f), 1f to Color.Transparent, center = shadowCenter, radius = r * 1.1f),
            r * 1.1f, shadowCenter,
        )
        drawCircle(Brush.radialGradient(0f to tint.copy(alpha = .74f), .8f to tint.copy(alpha = .82f), 1f to deep.copy(alpha = .9f), radius = r), r)
        val inner = r * .37f
        val outer = r * .965f
        for (i in grooves.indices) {
            if (i % 11 == 10) continue // 音轨之间的空白
            val gr = inner + (outer - inner) * i / (grooves.size - 1)
            drawCircle(deep.copy(alpha = grooves[i]), gr, style = Stroke(.5.dp.toPx()))
        }
        rotate(spin.value) {
            // 纸标签：下三分之一染成胶片色，一道墨线
            val label = r * .3f
            drawCircle(Paper, label)
            clipPath(Path().apply { addOval(Rect(center, label)) }) {
                drawRect(tint, topLeft = Offset(center.x - label, center.y + label * .34f), size = Size(label * 2, label))
            }
            drawLine(Ink, Offset(center.x - label * .62f, center.y - label * .38f), Offset(center.x + label * .62f, center.y - label * .38f), 1.dp.toPx())
            drawLine(Ink.copy(alpha = .5f), Offset(center.x - label * .4f, center.y - label * .58f), Offset(center.x + label * .2f, center.y - label * .58f), 1.dp.toPx())
        }
        drawCircle(PaperCanvas, r * .028f)
        // 不随唱片转的两道光泽
        val band = outer - inner
        drawCircle(
            Brush.sweepGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = .34f), Color.Transparent, Color.Transparent, Color.Transparent, Color.White.copy(alpha = .22f), Color.Transparent, Color.Transparent),
            ),
            inner + band / 2, style = Stroke(band),
        )
        drawCircle(deep, r - .4.dp.toPx(), style = Stroke(.8.dp.toPx()))
        drawArc(Color.White.copy(alpha = .55f), -75f, 50f, false, Offset(center.x - r + 1.5.dp.toPx(), center.y - r + 1.5.dp.toPx()), Size(r * 2 - 3.dp.toPx(), r * 2 - 3.dp.toPx()), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** 一排竖线当进度条，像从侧面看唱片纹路；点按、拖动都能跳转。 */
@Composable
private fun GrooveScrubber(m: LockModel, played: Color, head: Color) {
    val duration = m.playback.durationMs
    val time = rememberPlayTime(m.playback)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val heights = remember(m.mediaId) {
        val random = java.util.Random((m.mediaId ?: "lock").hashCode().toLong() xor 0x5DEECE66DL)
        FloatArray(72) { i -> if (i % 18 == 0) 1f else .3f + random.nextFloat() * .55f }
    }
    var shown by remember { mutableLongStateOf(0L) }
    LaunchedEffect(m.playback) {
        while (true) {
            shown = m.playback.estimatedPosition()
            if (!m.playback.isPlaying) break
            delay(500)
        }
    }
    Column {
        Canvas(
            Modifier.fillMaxWidth().height(36.dp)
                .pointerInput(duration) {
                    detectTapGestures { offset -> if (duration > 0) m.seek((offset.x / size.width * duration).toLong().coerceIn(0L, duration)) }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dragging = (offset.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragging?.let { if (duration > 0) m.seek((it * duration).toLong()) }
                            dragging = null
                        },
                        onDragCancel = { dragging = null },
                    ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
                },
        ) {
            val fraction = dragging ?: if (duration > 0) (time.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val step = size.width / heights.size
            val stroke = 1.6.dp.toPx()
            for (i in heights.indices) {
                val x = step * i + step / 2
                val h = size.height * .62f * heights[i]
                val done = (i + .5f) / heights.size <= fraction
                drawLine(if (done) played else Ink.copy(alpha = .26f), Offset(x, center.y - h / 2), Offset(x, center.y + h / 2), stroke, StrokeCap.Round)
            }
            val px = (size.width * fraction).coerceIn(9.dp.toPx(), size.width - 9.dp.toPx())
            drawCircle(head.copy(alpha = .4f), 9.dp.toPx(), Offset(px, center.y))
            drawCircle(Paper, 3.5.dp.toPx(), Offset(px, center.y))
        }
        Row(Modifier.fillMaxWidth()) {
            val position = dragging?.let { (it * duration).toLong() } ?: shown
            val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
            Text(lockTime(position), style = mono)
            Spacer(Modifier.weight(1f))
            Text(if (duration > 0) lockTime(duration) else "--:--", style = mono)
        }
    }
}

@Composable
private fun BigClockStyle(m: LockModel) {
    LockBackdrop(m, dim = .3f)
    LockColumn {
        val now = rememberNow()
        val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
        val hour = remember(now, is24) { SimpleDateFormat(if (is24) "HH" else "hh", Locale.CHINA).format(Date(now)) }
        val minute = remember(now) { SimpleDateFormat("mm", Locale.CHINA).format(Date(now)) }
        Column(Modifier.fillMaxWidth().padding(start = 30.dp, top = 18.dp)) {
            val big = Tabular.copy(fontSize = 156.sp, lineHeight = 136.sp, fontWeight = FontWeight.Black, letterSpacing = (-8).sp)
            Text(hour, color = Color.White, style = big)
            Text(minute, color = m.accent, style = big)
            Text(rememberDateText(), color = Color.White.copy(alpha = .75f), fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
        }
        LockLyrics(m, Modifier.weight(1f).fillMaxWidth(), align = .5f, scale = .78f, fadeTop = 56.dp, fadeBottom = 56.dp)
        Row(Modifier.padding(horizontal = SideMargin), verticalAlignment = Alignment.CenterVertically) {
            LockCover(m, Modifier.size(46.dp), 10.dp)
            Spacer(Modifier.width(12.dp))
            LockTitle(m, Modifier.weight(1f), titleSize = 15.sp, subSize = 13.sp)
            PressIcon(Icons.Rounded.SkipPrevious, "上一首", 44.dp, 28.dp) { m.previous() }
            PlayButton(m, 50.dp)
            PressIcon(Icons.Rounded.SkipNext, "下一首", 44.dp, 28.dp) { m.next() }
        }
        UnlockHint(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
    }
}

// ---------------------------------------------------------------- 音乐月刊（参考 Stringers · Garnet Liner）

private val Garnet = Color(0xFFA3141A)
private val GarnetDeep = Color(0xFF5C070B)
private val Highlight = Color(0xFFF6E636)
private val Rail = Color(0xFF0A0A0A)

@Composable
private fun PosterStyle(m: LockModel) {
    Column(Modifier.fillMaxSize().background(Rail)) {
        // 深红刊头：时间和歌名都用海报式大字，封面方角斜放，一半压进下面的黑色底栏
        Box(Modifier.weight(1f).fillMaxWidth().zIndex(1f).background(Brush.verticalGradient(listOf(Garnet, GarnetDeep)))) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("OLBYINE MONTHLY", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                    Spacer(Modifier.weight(1f))
                    Text(rememberDateText(short = true), color = Color.White.copy(alpha = .85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .55f)))
                Text(
                    rememberClockText(), color = Color.White,
                    style = Tabular.copy(fontSize = 104.sp, lineHeight = 96.sp, fontWeight = FontWeight.Black, letterSpacing = (-3).sp),
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    m.title.uppercase(), color = Color.White, fontSize = 44.sp, lineHeight = 42.sp, fontWeight = FontWeight.Black,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    m.artist, color = Color.White.copy(alpha = .85f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, end = 140.dp),
                )
                Spacer(Modifier.height(64.dp))
            }
            LockCover(
                m,
                Modifier.align(Alignment.BottomEnd).padding(end = 24.dp).offset(y = 56.dp).size(116.dp).rotate(-3f),
                0.dp, elevation = 18.dp, border = false,
            )
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Row(Modifier.padding(top = 14.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                PressIcon(Icons.Rounded.SkipPrevious, "上一首", 48.dp, 28.dp) { m.previous() }
                Spacer(Modifier.width(6.dp))
                PlayButton(m, 58.dp, Highlight)
                Spacer(Modifier.width(6.dp))
                PressIcon(Icons.Rounded.SkipNext, "下一首", 48.dp, 28.dp) { m.next() }
            }
            Spacer(Modifier.height(10.dp))
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 20f)
            LockProgress(m, tint = Highlight)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun CassetteStyle(m: LockModel) {
    LockBackdrop(m, dim = .38f)
    LockColumn {
        LockClock(Modifier.fillMaxWidth().padding(top = 14.dp), size = 58.sp, family = FontFamily.Monospace, weight = FontWeight.Bold)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 26.dp), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, (maxHeight - 8.dp) * 1.58f).coerceAtMost(440.dp)
            Cassette(m, Modifier.width(width).aspectRatio(1.58f).shadow(24.dp, RoundedCornerShape(14.dp)))
        }
        Column(Modifier.padding(horizontal = SideMargin)) {
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 21f)
            LockProgress(m)
            LockControls(m)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun RingStyle(m: LockModel) {
    LockBackdrop(m, dim = .3f)
    LockColumn {
        LockClock(Modifier.fillMaxWidth().padding(top = 16.dp), size = 62.sp)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            ProgressRing(m, Modifier.size(minOf(maxWidth - 80.dp, maxHeight - 12.dp).coerceIn(160.dp, 360.dp)))
        }
        Column(Modifier.padding(horizontal = SideMargin)) {
            LockTitle(m, Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 21f)
            LockProgress(m)
            LockControls(m, compact = true)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

// ---------------------------------------------------------------- 余晖（参考 Stringers · Kiln Afterglow）

private val Coal = Color(0xFF0A0806)

@Composable
private fun AfterglowStyle(m: LockModel) {
    Box(Modifier.fillMaxSize().background(Coal))
    // 上半屏是一片光：封面重度模糊后放大，再加一团封面色的光晕，长长地渐变进黑底
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(maxHeight * .62f).clipToBounds()) {
            if (m.cover != null && Build.VERSION.SDK_INT >= 31) {
                Image(
                    m.cover, null,
                    Modifier.fillMaxSize().graphicsLayer { scaleX = 1.35f; scaleY = 1.35f }.blur(64.dp, BlurredEdgeTreatment.Unbounded),
                    contentScale = ContentScale.Crop, alpha = .92f,
                )
            }
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width * .5f, size.height * .42f)
                drawRect(Brush.radialGradient(listOf(m.accent.copy(alpha = if (m.cover != null) .32f else .6f), Color.Transparent), center = c, radius = size.width * .85f))
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to Coal.copy(alpha = .3f), .4f to Color.Transparent, .62f to Coal.copy(alpha = .3f), .86f to Coal.copy(alpha = .85f), 1f to Coal),
                ),
            )
        }
    }
    LockColumn {
        Spacer(Modifier.weight(1f))
        // 时间舒展成一行字，是这一屏唯一的“大字”
        Text(
            rememberClockText().toCharArray().joinToString(" "), color = Color.White,
            style = Tabular.copy(fontSize = 60.sp, fontWeight = FontWeight.ExtraLight, letterSpacing = 4.sp, shadow = Shadow(Color.Black.copy(alpha = .25f), Offset.Zero, 24f)),
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            rememberDateText(), color = Color.White.copy(alpha = .78f), fontSize = 12.sp, letterSpacing = 2.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp),
        )
        Spacer(Modifier.weight(.9f))
        LockLyrics(m, Modifier.weight(2.4f).fillMaxWidth(), align = .3f, scale = .86f, fadeTop = 44.dp, fadeBottom = 64.dp, inset = SideMargin.value)
        Column(Modifier.padding(horizontal = SideMargin)) {
            if (m.album.isNotBlank()) {
                Text(m.album, color = Color.White.copy(alpha = .5f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.title, color = Color.White, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.artist, color = Color.White.copy(alpha = .5f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PressIcon(Icons.Rounded.SkipPrevious, "上一首", 44.dp, 24.dp, Color.White.copy(alpha = .7f)) { m.previous() }
                PressSurface(if (m.playing) "暂停" else "播放", Modifier.size(54.dp), onClick = { m.toggle() }) {
                    Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = .75f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                }
                PressIcon(Icons.Rounded.SkipNext, "下一首", 44.dp, 24.dp, Color.White.copy(alpha = .7f)) { m.next() }
            }
            Spacer(Modifier.height(12.dp))
            GlowLine(m)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp), tint = Color.White.copy(alpha = .7f))
        }
    }
}

/** 一根发丝细的进度线，走到哪里亮一颗小光点。 */
@Composable
private fun GlowLine(m: LockModel) {
    val duration = m.playback.durationMs
    val time = rememberPlayTime(m.playback)
    Canvas(
        Modifier.fillMaxWidth().height(22.dp).pointerInput(duration) {
            detectTapGestures { offset -> if (duration > 0) m.seek((offset.x / size.width * duration).toLong().coerceIn(0L, duration)) }
        },
    ) {
        val fraction = if (duration > 0) (time.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
        val y = center.y
        val x = size.width * fraction
        drawLine(Color.White.copy(alpha = .16f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        drawLine(Color.White.copy(alpha = .85f), Offset(0f, y), Offset(x, y), 1.dp.toPx())
        drawCircle(Brush.radialGradient(listOf(m.accent.copy(alpha = .7f), Color.Transparent), center = Offset(x, y), radius = 10.dp.toPx()), 10.dp.toPx(), Offset(x, y))
        drawCircle(Color.White, 2.5.dp.toPx(), Offset(x, y))
    }
}

@Composable
private fun SpectrumStyle(m: LockModel) {
    val context = LocalContext.current
    val config by remember { LockScreenPrefs.get(context) }.spectrum.collectAsState()
    Box(Modifier.fillMaxSize().background(Color(0xFF07070B)))
    if (m.cover != null && Build.VERSION.SDK_INT >= 31) {
        Image(
            m.cover, null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }.blur(48.dp, BlurredEdgeTreatment.Rectangle),
            contentScale = ContentScale.Crop, alpha = .42f,
        )
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .55f), .45f to Color.Black.copy(alpha = .15f), 1f to Color.Black.copy(alpha = .85f))))
    LockColumn {
        Row(Modifier.fillMaxWidth().padding(horizontal = SideMargin, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(rememberClockText(), color = Color.White, style = Tabular.copy(fontSize = 48.sp, fontWeight = FontWeight.Bold, shadow = SoftShadow))
            Spacer(Modifier.width(10.dp))
            Text(rememberDateText(), color = Color.White.copy(alpha = .7f), fontSize = 13.sp, modifier = Modifier.padding(bottom = 9.dp))
        }
        val circle = config.shape == "circle"
        AveeSpectrum(
            config, m.accent, m.cover, m.playback.isPlaying,
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (circle) 0.dp else 18.dp, vertical = if (circle) 0.dp else 24.dp),
        )
        Column(Modifier.padding(horizontal = SideMargin)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!circle) {
                    LockCover(m, Modifier.size(48.dp), 10.dp)
                    Spacer(Modifier.width(12.dp))
                }
                LockTitle(m, Modifier.weight(1f), titleSize = 18.sp, subSize = 13.sp)
            }
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 20f)
            LockProgress(m, tint = Color.White)
            LockControls(m, compact = true)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun NeonStyle(m: LockModel) {
    Box(Modifier.fillMaxSize().background(Color(0xFF06050B)))
    LockBackdrop(m, dim = .8f)
    // 背后一团封面色的光晕
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width * .5f, size.height * .45f)
        drawCircle(Brush.radialGradient(listOf(m.accent.copy(alpha = .22f), Color.Transparent), center = c, radius = size.width * .9f), radius = size.width * .9f, center = c)
    }
    LockColumn {
        Text(
            rememberClockText(), color = Color.White,
            style = Tabular.copy(fontSize = 84.sp, fontWeight = FontWeight.ExtraLight, shadow = Shadow(m.accent, Offset.Zero, 40f)),
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 26.dp),
        )
        Text(rememberDateText(), color = m.accent, fontSize = 15.sp, style = TextStyle(shadow = Shadow(m.accent, Offset.Zero, 18f)), modifier = Modifier.align(Alignment.CenterHorizontally))
        LockLyrics(m, Modifier.weight(1f).fillMaxWidth(), align = .45f, scale = .95f, fadeTop = 64.dp, fadeBottom = 64.dp, tint = Color.White, glow = m.accent.copy(alpha = .85f))
        Column(Modifier.padding(horizontal = SideMargin)) {
            LockTitle(m, Modifier.fillMaxWidth(), titleSize = 17.sp, subSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            LockProgress(m, tint = m.accent)
            LockControls(m, compact = true)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally), tint = m.accent)
        }
    }
}

@Composable
private fun MinimalStyle(m: LockModel) {
    Box(Modifier.fillMaxSize().background(Color.Black))
    LockColumn {
        Column(Modifier.padding(start = 36.dp, top = 48.dp)) {
            Text(rememberClockText(), color = Color.White.copy(alpha = .86f), style = Tabular.copy(fontSize = 68.sp, lineHeight = 70.sp, fontWeight = FontWeight.Thin, letterSpacing = (-1).sp))
            Text(rememberDateText(), color = Color.White.copy(alpha = .42f), fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp))
        }
        LockLyrics(
            m, Modifier.weight(1f).fillMaxWidth(), align = .45f, scale = .62f, fadeTop = 90.dp, fadeBottom = 90.dp,
            tint = Color.White.copy(alpha = .85f), blur = false, inset = 36f,
        )
        Text(
            listOf(m.title, m.artist).filter { it.isNotBlank() }.joinToString("  ·  "),
            color = Color.White.copy(alpha = .4f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 36.dp),
        )
        Row(Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            PressIcon(Icons.Rounded.SkipPrevious, "上一首", 48.dp, 24.dp, Color.White.copy(alpha = .55f)) { m.previous() }
            Spacer(Modifier.width(18.dp))
            PressIcon(if (m.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "播放或暂停", 56.dp, 30.dp, Color.White.copy(alpha = .8f)) { m.toggle() }
            Spacer(Modifier.width(18.dp))
            PressIcon(Icons.Rounded.SkipNext, "下一首", 48.dp, 24.dp, Color.White.copy(alpha = .55f)) { m.next() }
        }
        UnlockHint(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp), tint = Color.White.copy(alpha = .5f))
    }
}

@Composable
private fun PolaroidStyle(m: LockModel) {
    LockBackdrop(m, dim = .24f)
    LockColumn {
        LockClock(Modifier.fillMaxWidth().padding(top = 14.dp), size = 62.sp, family = FontFamily.Serif, weight = FontWeight.Normal)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val edge = minOf(maxWidth - 120.dp, maxHeight - 100.dp).coerceIn(140.dp, 320.dp)
            val tilt by animateFloatAsState(if (m.playing) -3f else 1.5f, spring(dampingRatio = .55f, stiffness = 110f), label = "tilt")
            Column(
                Modifier.rotate(tilt).shadow(22.dp, RoundedCornerShape(2.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFFBF9F3), Color(0xFFF1EDE2))), RoundedCornerShape(2.dp))
                    .padding(start = 13.dp, end = 13.dp, top = 13.dp, bottom = 12.dp),
            ) {
                LockCover(m, Modifier.size(edge), 1.dp, border = false)
                Text(
                    m.title, color = Color(0xFF2B2A28), fontSize = 21.sp, fontFamily = FontFamily.Cursive, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = edge).padding(top = 14.dp, bottom = 2.dp),
                )
                Text(
                    m.artist, color = Color(0xFF7A766C), fontSize = 13.sp, fontFamily = FontFamily.Cursive,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = edge),
                )
            }
        }
        Column(Modifier.padding(horizontal = SideMargin)) {
            LyricWindow(m, Modifier.fillMaxWidth().height(LyricWindowHeight), fontSize = 21f)
            LockProgress(m)
            LockControls(m)
            UnlockHint(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun TerminalStyle(m: LockModel) {
    val green = Color(0xFF3CFF84)
    val dim = green.copy(alpha = .5f)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = green, fontFeatureSettings = "tnum")
    Box(Modifier.fillMaxSize().background(Color(0xFF040705)))
    // 扫描线
    Canvas(Modifier.fillMaxSize()) {
        var y = 0f
        val step = 3.dp.toPx()
        while (y < size.height) {
            drawLine(Color.Black.copy(alpha = .22f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
    }
    LockColumn(Modifier.padding(horizontal = 22.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("olbyine@lock:~\$ date", style = mono.copy(color = dim))
        Text(rememberClockText(), style = mono.copy(fontSize = 66.sp, fontWeight = FontWeight.Bold, shadow = Shadow(green.copy(alpha = .6f), Offset.Zero, 22f)))
        Text(rememberDateText(), style = mono.copy(color = dim))
        Spacer(Modifier.height(16.dp))
        Text("olbyine@lock:~\$ now-playing", style = mono.copy(color = dim))
        Text("> " + m.title, style = mono.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("  " + m.artist, style = mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
        AsciiProgress(m, mono)
        Spacer(Modifier.height(14.dp))
        Text("olbyine@lock:~\$ lyrics --follow", style = mono.copy(color = dim))
        LockLyrics(
            m, Modifier.weight(1f).fillMaxWidth(), align = .3f, scale = .72f, fadeTop = 28.dp, fadeBottom = 64.dp,
            tint = green, glow = green.copy(alpha = .55f), blur = false, inset = 0f,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TermButton("[ << ]", mono) { m.previous() }
            TermButton(if (m.playing) "[ || ]" else "[ |> ]", mono) { m.toggle() }
            TermButton("[ >> ]", mono) { m.next() }
        }
        Text("^ 上滑解锁", style = mono.copy(fontSize = 11.sp, color = dim), modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp))
    }
}

// ================================================================ 公共部件

@Composable
private fun LockColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val insets = if (LocalLockPreview.current) Modifier.padding(top = 34.dp, bottom = 18.dp) else Modifier.statusBarsPadding().navigationBarsPadding()
    Column(Modifier.fillMaxSize().then(insets).then(modifier), content = content)
}

/** 流动背景（和播放页同一套）+ 上下压暗 + 四角暗角。 */
@Composable
private fun LockBackdrop(m: LockModel, dim: Float) {
    FlowingBackground(
        coverPath = m.coverPath,
        seed = m.mediaId ?: "lock",
        fallbackColors = LockFallbackColors,
        modifier = Modifier.fillMaxSize(),
        beatReactive = m.settings.beatPulse,
        style = m.settings.backgroundStyle,
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = (.28f + dim).coerceAtMost(.92f)),
                .28f to Color.Black.copy(alpha = dim * .55f),
                .6f to Color.Black.copy(alpha = dim * .65f),
                1f to Color.Black.copy(alpha = (.55f + dim).coerceAtMost(.95f)),
            ),
        ),
    )
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            Brush.radialGradient(
                0f to Color.Transparent, .65f to Color.Transparent, 1f to Color.Black.copy(alpha = .38f),
                center = center, radius = size.maxDimension * .72f,
            ),
        )
    }
}

@Composable
private fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000L - value % 60_000L + 50L)
        }
    }
    return now
}

@Composable
private fun rememberClockText(): String {
    val now = rememberNow()
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    return remember(now, is24) { SimpleDateFormat(if (is24) "HH:mm" else "h:mm", Locale.CHINA).format(Date(now)) }
}

@Composable
private fun rememberDateText(short: Boolean = false): String {
    val now = rememberNow()
    return remember(now, short) { SimpleDateFormat(if (short) "M月d日 E" else "M月d日 EEEE", Locale.CHINA).format(Date(now)) }
}

@Composable
private fun LockClock(
    modifier: Modifier,
    size: TextUnit = 82.sp,
    weight: FontWeight = FontWeight.SemiBold,
    family: FontFamily? = null,
    tint: Color = Color.White,
    showLock: Boolean = true,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (showLock) Icon(Icons.Rounded.Lock, null, tint = tint.copy(alpha = tint.alpha * .8f), modifier = Modifier.size(15.dp))
        Text(rememberDateText(), color = tint.copy(alpha = tint.alpha * .85f), fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFamily = family, modifier = Modifier.padding(top = 6.dp))
        Text(
            rememberClockText(), color = tint, fontFamily = family,
            style = Tabular.copy(fontSize = size, lineHeight = size * 1.02f, fontWeight = weight, letterSpacing = (-2).sp, shadow = SoftShadow),
        )
    }
}

@Composable
private fun LockTitle(
    m: LockModel,
    modifier: Modifier,
    center: Boolean = false,
    titleSize: TextUnit = 19.sp,
    subSize: TextUnit = 14.sp,
) {
    Column(modifier, horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Text(m.title, color = Color.White, fontSize = titleSize, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(m.artist, m.album).filter { it.isNotBlank() }.joinToString(" — "),
            color = Color.White.copy(alpha = .62f), fontSize = subSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun LockControls(m: LockModel, compact: Boolean = false, tint: Color = Color.White) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PressIcon(Icons.Rounded.SkipPrevious, "上一首", if (compact) 52.dp else 60.dp, if (compact) 30.dp else 36.dp, tint) { m.previous() }
        PlayButton(m, if (compact) 60.dp else 70.dp, tint)
        PressIcon(Icons.Rounded.SkipNext, "下一首", if (compact) 52.dp else 60.dp, if (compact) 30.dp else 36.dp, tint) { m.next() }
    }
}

/** 主按钮：实心圆，播放 / 暂停图标切换时缩放过渡。 */
@Composable
private fun PlayButton(m: LockModel, size: Dp, tint: Color = Color.White) {
    PressSurface(if (m.playing) "暂停" else "播放", Modifier.size(size), onClick = { m.toggle() }) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(tint.copy(alpha = .95f)), contentAlignment = Alignment.Center) {
            AnimatedContent(
                m.playing,
                transitionSpec = { (fadeIn(tween(160)) + scaleIn(initialScale = .6f)) togetherWith (fadeOut(tween(120)) + scaleOut(targetScale = .6f)) },
                label = "play-icon",
            ) { playing ->
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color(0xFF111114), modifier = Modifier.size(size * .52f))
            }
        }
    }
}

@Composable
private fun PressIcon(icon: ImageVector, label: String, box: Dp, glyph: Dp, tint: Color = Color.White, onClick: () -> Unit) {
    PressSurface(label, Modifier.size(box), onClick) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(glyph))
    }
}

/** 按下时缩小、松开弹回，不用水波纹。 */
@Composable
private fun PressSurface(label: String, modifier: Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .84f else 1f, spring(dampingRatio = .55f, stiffness = 700f), label = "press")
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (pressed) .8f else 1f }
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = null, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun TermButton(text: String, style: TextStyle, onClick: () -> Unit) {
    Text(
        text, style = style.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold),
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 12.dp),
    )
}

@Composable
private fun LockCover(m: LockModel, modifier: Modifier, corner: Dp, elevation: Dp = 0.dp, border: Boolean = true) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .then(if (elevation > 0.dp) Modifier.shadow(elevation, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
            .clip(shape)
            .background(Color.White.copy(alpha = .1f))
            .then(if (border) Modifier.border(.5.dp, Color.White.copy(alpha = .14f), shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (m.cover != null) {
            Image(m.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = .45f), modifier = Modifier.fillMaxSize(.38f))
        }
    }
}

/** 播放中每帧更新的时间（只在绘制阶段读取，不会每帧重组整页）。 */
@Composable
private fun rememberPlayTime(playback: PlaybackState): State<Long> {
    val time = remember { mutableLongStateOf(playback.estimatedPosition()) }
    LaunchedEffect(playback) {
        time.longValue = playback.estimatedPosition()
        if (!playback.isPlaying) return@LaunchedEffect
        while (true) {
            withFrameMillis { }
            time.longValue = playback.estimatedPosition()
        }
    }
    return time
}

/** 细进度条：点按或左右拖动跳转，拖动时变粗并出现圆点。 */
@Composable
private fun LockProgress(m: LockModel, tint: Color = Color.White) {
    val duration = m.playback.durationMs
    val time = rememberPlayTime(m.playback)
    var dragging by remember { mutableStateOf<Float?>(null) }
    var shown by remember { mutableLongStateOf(0L) }
    LaunchedEffect(m.playback) {
        while (true) {
            shown = m.playback.estimatedPosition()
            if (!m.playback.isPlaying) break
            delay(500)
        }
    }
    val thickness by animateFloatAsState(if (dragging != null) 1f else 0f, spring(stiffness = 600f), label = "thick")
    Column {
        Box(
            Modifier.fillMaxWidth().height(24.dp)
                .pointerInput(duration) {
                    detectTapGestures { offset -> if (duration > 0) m.seek((offset.x / size.width * duration).toLong().coerceIn(0L, duration)) }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> dragging = (offset.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragging?.let { if (duration > 0) m.seek((it * duration).toLong()) }
                            dragging = null
                        },
                        onDragCancel = { dragging = null },
                    ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val fraction = dragging ?: if (duration > 0) (time.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
                val h = (3.dp + 4.dp * thickness).toPx()
                val top = (size.height - h) / 2
                val r = CornerRadius(h / 2, h / 2)
                drawRoundRect(tint.copy(alpha = .22f), topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = r)
                drawRoundRect(tint.copy(alpha = .95f), topLeft = Offset(0f, top), size = Size(size.width * fraction, h), cornerRadius = r)
                if (thickness > 0f) drawCircle(tint, 6.dp.toPx() * thickness, Offset(size.width * fraction, size.height / 2))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val position = dragging?.let { (it * duration).toLong() } ?: shown
            val small = Tabular.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = tint.copy(alpha = .55f))
            Text(lockTime(position), style = small)
            Spacer(Modifier.weight(1f))
            Text(if (duration > 0) "-" + lockTime(duration - position) else "--:--", style = small)
        }
    }
}

@Composable
private fun AsciiProgress(m: LockModel, style: TextStyle) {
    var line by remember { mutableStateOf("") }
    LaunchedEffect(m.playback) {
        while (true) {
            val duration = m.playback.durationMs
            val position = m.playback.estimatedPosition()
            val cells = 20
            val filled = if (duration > 0) (position * cells / duration).toInt().coerceIn(0, cells) else 0
            line = "  [" + "#".repeat(filled) + ".".repeat(cells - filled) + "] " + lockTime(position) + "/" + lockTime(duration)
            if (!m.playback.isPlaying) break
            delay(500)
        }
    }
    Text(line, style = style, maxLines = 1)
}

@Composable
private fun UnlockHint(modifier: Modifier, tint: Color = Color.White) {
    val transition = rememberInfiniteTransition(label = "unlock-hint")
    val bob by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1_500), RepeatMode.Reverse), label = "bob")
    Column(
        modifier.padding(top = 2.dp, bottom = 8.dp).graphicsLayer {
            translationY = -5.dp.toPx() * bob
            alpha = .4f + .35f * bob
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.KeyboardArrowUp, null, tint = tint, modifier = Modifier.size(20.dp))
        Text("上滑解锁", color = tint, fontSize = 12.sp, letterSpacing = 1.sp)
    }
}

// ================================================================ 歌词（全部由 LyricKt 渲染）

/**
 * LyricKt 滚动逐字歌词。上下边缘越靠边越模糊、越透明；
 * 不给 LyricKt 设底部遮挡（它会把遮挡区直接裁掉，之前歌词被切一半就是这个原因），
 * 渐隐全部交给边缘效果。
 */
@Composable
private fun LockLyrics(
    m: LockModel,
    modifier: Modifier,
    align: Float,
    scale: Float = .9f,
    fadeTop: Dp = 64.dp,
    fadeBottom: Dp = 72.dp,
    tint: Color? = null,
    glow: Color? = null,
    blur: Boolean = true,
    fontPath: String? = null,
    inset: Float? = 24f,
    fontSize: Float? = null,
) {
    BoxWithConstraints(modifier) {
        if (m.lyricsReady && !m.hasLyrics) {
            Text(
                "暂无歌词", color = (tint ?: Color.White).copy(alpha = .4f), fontSize = 15.sp, letterSpacing = 1.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            return@BoxWithConstraints
        }
        if (!m.hasLyrics) return@BoxWithConstraints
        // 当前句放大、字形左侧出血都会越过视图左边被裁掉，所以视图两边各多留 LyricBleed
        val bleed = LyricBleed
        val s = m.settings
        LyricKtLyricsView(
            document = m.lyrics,
            rawTtml = m.lyrics.rawTtml,
            playback = m.playback,
            fontSize = fontSize ?: (s.lyricFontSize * scale),
            lineGap = s.lyricLineGap,
            fontWeight = s.lyricFontWeight,
            fontPath = fontPath ?: s.lyricFontPath,
            inactiveOpacity = s.lyricInactiveOpacity,
            offsetMs = s.lyricOffsetMs,
            onLineTap = { position -> if (position != null) m.seek(position) },
            onTouching = {},
            modifier = Modifier.requiredWidth(maxWidth + bleed * 2).fillMaxHeight().then(edgeEffect(fadeTop, fadeBottom, glow)),
            fadeBottomDp = 0f,
            lineBlur = blur && s.lyricBlur,
            playedOpacity = s.lyricPlayedOpacity,
            wordByWord = s.lyricWordByWord,
            showTranslation = s.lyricTranslation,
            showRoman = s.lyricRomanization,
            subScale = s.lyricSubScale,
            doubleTapSeek = false,
            alignPosition = align,
            tintColor = tint,
            sideInsetDp = (inset ?: 24f) + bleed.value,
        )
    }
}

private val LyricBleed = 20.dp

/** 设计器的歌词图层用：同一套 LyricKt 歌词。 */
@Composable
internal fun LockLyricsPublic(
    m: LockModel,
    modifier: Modifier,
    align: Float,
    fadeTop: Dp,
    fadeBottom: Dp,
    tint: Color?,
    glow: Color?,
    fontSize: Float,
    inset: Float,
) = LockLyrics(m, modifier, align = align, fadeTop = fadeTop, fadeBottom = fadeBottom, tint = tint, glow = glow, fontSize = fontSize, inset = inset)

private val LyricWindowHeight = 128.dp

/**
 * 小歌词窗：当前句（连同翻译）居中，上一句和下一句在上下边缘模糊淡出。
 * LyricKt 的定位点是当前句整块的中心，不是顶部；之前把中心放在 15% 处，
 * 主句有一半跑到窗口外面，看起来像错位、被切掉。
 */
@Composable
private fun LyricWindow(m: LockModel, modifier: Modifier, fontSize: Float, tint: Color? = null) {
    LockLyrics(m, modifier, align = .5f, fadeTop = 34.dp, fadeBottom = 34.dp, tint = tint, fontSize = fontSize, inset = 0f)
}

private const val EDGE_SHADER = """
uniform shader content;
uniform float2 size;
uniform float top;
uniform float bottom;
uniform float radius;

half4 main(float2 coord) {
    float t = 0.0;
    if (top > 0.0 && coord.y < top) {
        t = 1.0 - coord.y / top;
    } else if (bottom > 0.0 && coord.y > size.y - bottom) {
        t = (coord.y - (size.y - bottom)) / bottom;
    }
    t = clamp(t, 0.0, 1.0);
    if (t < 0.02) {
        return content.eval(coord);
    }
    // 越靠边越模糊：两圈各 8 个采样点，半径随 t 增大
    float r = radius * t;
    float4 sum = float4(content.eval(coord)) * 2.0;
    float weight = 2.0;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398;
        float2 dir = float2(cos(a), sin(a));
        sum += float4(content.eval(coord + dir * r * 0.5)) * 1.5;
        sum += float4(content.eval(coord + float2(cos(a + 0.3927), sin(a + 0.3927)) * r));
        weight += 2.5;
    }
    float keep = 1.0 - t * t * (3.0 - 2.0 * t);
    return half4(sum / weight * keep);
}
"""

/**
 * 歌词上下边缘渐进模糊 + 淡出（Android 13 起用着色器，更早只做透明渐变）。
 * [glow] 给文字加一圈真正高斯模糊出来的光晕（Android 12 起），霓虹、终端样式用；
 * 之前用少量采样点拼光晕，会叠出好几层错位的重影。
 */
@Composable
private fun edgeEffect(top: Dp, bottom: Dp, glow: Color? = null, radius: Dp = 16.dp): Modifier {
    if (Build.VERSION.SDK_INT >= 33) {
        val shader = remember { runCatching { ShaderPrograms.create(EDGE_SHADER) }.getOrNull() }
        if (shader != null) return shaderEdge(shader, top, bottom, radius, glow)
    }
    val halo = if (glow != null && Build.VERSION.SDK_INT >= 31) {
        Modifier.graphicsLayer { renderEffect = glowEffect(glow, 9.dp.toPx(), null).asComposeRenderEffect() }
    } else {
        Modifier
    }
    return halo
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val h = size.height.coerceAtLeast(1f)
            val a = (top.toPx() / h).coerceIn(0f, .45f)
            val b = (1f - bottom.toPx() / h).coerceIn(.55f, 1f)
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, a to Color.Black, b to Color.Black, 1f to Color.Transparent),
                blendMode = BlendMode.DstIn,
            )
        }
}

/** 原内容叠在它自己染色、模糊后的影子上。 */
@RequiresApi(31)
private fun glowEffect(glow: Color, blur: Float, input: android.graphics.RenderEffect?): android.graphics.RenderEffect {
    val source = input ?: android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
    val blurred = if (input == null) {
        android.graphics.RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL)
    } else {
        android.graphics.RenderEffect.createBlurEffect(blur, blur, input, Shader.TileMode.DECAL)
    }
    val tinted = android.graphics.RenderEffect.createColorFilterEffect(PorterDuffColorFilter(glow.toArgb(), PorterDuff.Mode.SRC_IN), blurred)
    return android.graphics.RenderEffect.createBlendModeEffect(tinted, source, android.graphics.BlendMode.SRC_OVER)
}

@RequiresApi(33)
private fun shaderEdge(shader: RuntimeShader, top: Dp, bottom: Dp, radius: Dp, glow: Color?): Modifier =
    Modifier.graphicsLayer {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("top", top.toPx())
        shader.setFloatUniform("bottom", bottom.toPx())
        shader.setFloatUniform("radius", radius.toPx())
        val edge = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
        renderEffect = (if (glow == null) edge else android.graphics.RenderEffect.createChainEffect(edge, glowEffect(glow, 9.dp.toPx(), null)))
            .asComposeRenderEffect()
    }

// ================================================================ 图形部件

/** 播放中持续转动的角度（度），暂停时停在原位。 */
@Composable
private fun rememberSpin(playing: Boolean, secondsPerTurn: Float): State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) angle.floatValue = (angle.floatValue + (now - last) / 1e9f * 360f / secondsPerTurn) % 360f
                last = now
            }
        }
    }
    return angle
}

@Composable
private fun Cassette(m: LockModel, modifier: Modifier) {
    val spin = rememberSpin(m.playback.isPlaying, 3.2f)
    val time = rememberPlayTime(m.playback)
    val duration = m.playback.durationMs
    Box(modifier.clip(RoundedCornerShape(14.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF3C3C45), Color(0xFF1E1E24))))
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .1f), Color.Transparent)), size = Size(w, h * .08f))
            for (corner in listOf(Offset(w * .045f, h * .075f), Offset(w * .955f, h * .075f), Offset(w * .045f, h * .925f), Offset(w * .955f, h * .925f))) {
                drawCircle(Color(0xFF121216), w * .013f, corner)
                drawLine(Color(0xFF55555E), Offset(corner.x - w * .008f, corner.y), Offset(corner.x + w * .008f, corner.y), 2f)
            }
            // 标签
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFF6EFD9), Color(0xFFE9DFC4))), topLeft = Offset(w * .075f, h * .085f), size = Size(w * .85f, h * .6f), cornerRadius = CornerRadius(w * .018f, w * .018f))
            drawRect(m.accent.copy(alpha = .9f), topLeft = Offset(w * .075f, h * .53f), size = Size(w * .85f, h * .035f))
            drawRect(m.accent.copy(alpha = .45f), topLeft = Offset(w * .075f, h * .575f), size = Size(w * .85f, h * .015f))
            // 窗口
            drawRoundRect(Color(0xFF141418), topLeft = Offset(w * .25f, h * .27f), size = Size(w * .5f, h * .2f), cornerRadius = CornerRadius(h * .1f, h * .1f))
            val progress = if (duration > 0) (time.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val leftCenter = Offset(w * .355f, h * .37f)
            val rightCenter = Offset(w * .645f, h * .37f)
            val minTape = h * .08f
            val maxTape = h * .145f
            drawCircle(Color(0xFF3E2A1F), minTape + (maxTape - minTape) * (1f - progress), leftCenter)
            drawCircle(Color(0xFF3E2A1F), minTape + (maxTape - minTape) * progress, rightCenter)
            for (center in listOf(leftCenter, rightCenter)) {
                drawCircle(Color(0xFFF0F0F0), h * .062f, center)
                rotate(spin.value, center) {
                    for (k in 0 until 6) {
                        val a = Math.toRadians(k * 60.0)
                        drawLine(
                            Color(0xFF2A2A2A),
                            Offset(center.x + cos(a).toFloat() * h * .022f, center.y + sin(a).toFloat() * h * .022f),
                            Offset(center.x + cos(a).toFloat() * h * .05f, center.y + sin(a).toFloat() * h * .05f),
                            strokeWidth = h * .012f, cap = StrokeCap.Round,
                        )
                    }
                }
            }
            val path = Path().apply {
                moveTo(w * .2f, h); lineTo(w * .255f, h * .78f); lineTo(w * .745f, h * .78f); lineTo(w * .8f, h); close()
            }
            drawPath(path, Color(0xFF2A2A31))
            for (x in listOf(.36f, .64f)) drawCircle(Color(0xFF111114), h * .025f, Offset(w * x, h * .9f))
        }
        Column(Modifier.fillMaxWidth().padding(start = 34.dp, end = 34.dp, top = 18.dp)) {
            Text(m.title, color = Color(0xFF26241F), fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.artist, color = Color(0xFF6A6558), fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("A", color = Color(0xFF26241F), fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.CenterStart).padding(start = 32.dp).offset(y = 2.dp))
        Text("C-90", color = Color(0xFF6A6558), fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 32.dp).offset(y = 2.dp))
    }
}

@Composable
private fun ProgressRing(m: LockModel, modifier: Modifier) {
    val time = rememberPlayTime(m.playback)
    val duration = m.playback.durationMs
    val spin = rememberSpin(m.playback.isPlaying, 40f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2 + 6.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            drawArc(Color.White.copy(alpha = .14f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            val fraction = if (duration > 0) (time.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
            drawArc(
                Brush.sweepGradient(listOf(m.accent.copy(alpha = .35f), m.accent, Color.White)),
                -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
            val angle = Math.toRadians((-90f + 360f * fraction).toDouble())
            val r = arcSize.width / 2
            val dot = Offset(center.x + cos(angle).toFloat() * r, center.y + sin(angle).toFloat() * r)
            drawCircle(m.accent.copy(alpha = .35f), stroke * 2f, dot)
            drawCircle(Color.White, stroke, dot)
        }
        LockCover(
            m,
            Modifier.fillMaxSize(.82f).shadow(24.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black).graphicsLayer { rotationZ = spin.value },
            400.dp,
        )
    }
}

/** 能量条：带倒影，有实时音频能量时跟着节拍跳，没有时用平滑的波动代替。 */
@Composable
private fun Spectrum(playing: Boolean, color: Color, modifier: Modifier) {
    val bars = 40
    val values = remember { FloatArray(bars) }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing) {
        while (true) {
            withFrameNanos { frame.longValue = it }
            if (!playing && values.all { it < .02f }) break
        }
    }
    Canvas(modifier) {
        val now = frame.longValue
        val fresh = System.nanoTime() - AudioEnergy.stamp < 500_000_000L && AudioEnergy.level > .001f
        val t = now / 1e9f
        val gap = size.width / bars
        val barWidth = gap * .5f
        val mid = size.height * .62f
        for (i in 0 until bars) {
            val pos = i / (bars - 1f)
            val fromCenter = abs(pos * 2f - 1f)
            val target = when {
                !playing -> .02f
                fresh -> {
                    val band = AudioEnergy.bands[min(AudioEnergy.BANDS - 1, (fromCenter * AudioEnergy.BANDS).toInt())]
                    (band * .9f + AudioEnergy.beat * .35f * (1f - fromCenter) + .05f).coerceIn(0f, 1f)
                }
                else -> ((.38f + .3f * sin(t * 3.1f + i * .55f) * sin(t * 1.7f + i * .21f)) * (.45f + .55f * (1f - fromCenter))).coerceIn(.04f, 1f)
            }
            values[i] += (target - values[i]) * .22f
            val h = max(values[i] * mid, 3.dp.toPx())
            val x = gap * i + (gap - barWidth) / 2
            val r = CornerRadius(barWidth / 2, barWidth / 2)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.White, color), startY = mid - h, endY = mid),
                topLeft = Offset(x, mid - h), size = Size(barWidth, h), cornerRadius = r,
            )
            drawRoundRect(
                Brush.verticalGradient(listOf(color.copy(alpha = .35f), Color.Transparent), startY = mid + 3f, endY = mid + 3f + h * .45f),
                topLeft = Offset(x, mid + 3f), size = Size(barWidth, h * .45f), cornerRadius = r,
            )
        }
    }
}

// ================================================================ 工具

private fun lockTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

/** 从封面里挑最鲜艳的颜色，提亮后当强调色（霓虹、进度环、大时钟用）。 */
private fun vividAccent(bitmap: ImageBitmap): Color {
    val source = bitmap.asAndroidBitmap()
    val readable = if (source.config == android.graphics.Bitmap.Config.HARDWARE) source.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else source
    val tiny = android.graphics.Bitmap.createScaledBitmap(readable, 8, 8, true)
    val hsv = FloatArray(3)
    var best = -1f
    var pick = 0xFFFF5FA2.toInt()
    for (x in 0 until 8) for (y in 0 until 8) {
        val c = tiny.getPixel(x, y)
        android.graphics.Color.colorToHSV(c, hsv)
        val score = hsv[1] * (.35f + hsv[2])
        if (score > best) { best = score; pick = c }
    }
    android.graphics.Color.colorToHSV(pick, hsv)
    hsv[1] = hsv[1].coerceIn(.5f, .85f)
    hsv[2] = hsv[2].coerceAtLeast(.95f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** 找一张本地封面文件：曲库里的封面 → 播放项的封面地址（网络图下载缓存、content:// 复制到缓存）。 */
private suspend fun lockCoverPath(app: OlbyineApplication, mediaId: String?, artwork: String?): String? = withContext(Dispatchers.IO) {
    val track = mediaId?.let { id -> app.musicLibrary.tracks.value.firstOrNull { it.id == id } }
    track?.coverPath?.takeIf { File(it).let { f -> f.exists() && f.length() > 0 } }?.let { return@withContext it }
    val source = artwork ?: track?.artworkUrl ?: return@withContext null
    when {
        source.startsWith("http", ignoreCase = true) -> remoteArtworkPath(source)
        source.startsWith("content:") -> runCatching {
            val file = File(app.cacheDir, "lock-cover/${abs(source.hashCode())}-${source.length}.jpg")
            if (file.exists() && file.length() > 0) {
                com.olbyine.music.data.CacheLimit.used(file)
            } else {
                file.parentFile?.mkdirs()
                app.contentResolver.openInputStream(Uri.parse(source))?.use { input -> file.outputStream().use { input.copyTo(it) } }
                com.olbyine.music.data.CacheLimit.wrote(file.length())
            }
            file.absolutePath.takeIf { file.length() > 0 }
        }.getOrNull()
        source.startsWith("file:") -> Uri.parse(source).path
        else -> source.takeIf { File(it).exists() }
    }
}

private fun decodeCover(path: String, maxEdge: Int): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = coverSampleSize(bounds.outWidth, bounds.outHeight, maxEdge) })
}
