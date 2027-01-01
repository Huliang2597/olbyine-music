package com.olbyine.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.Track
import kotlin.math.abs

/** 左侧这块（封面 + 封面下方的底色）占窗口宽度的比例，比一半宽一点，右缘的渐隐正好越过中线 */
private const val PANEL_WIDTH = .58f

/** 跟随动态画面变色时每一段过渡的时长，比取帧间隔长一些，颜色一直在缓慢流动而不是一跳一跳 */
internal const val LIVE_COLOR_MS = 900

/** 右缘从这块宽度的哪里开始渐隐 */
private const val SIDE_FADE_START = .46f

/** 右边底色：竖着三段颜色；[fade] 时再乘上从左到右由透明变实的曲线，盖在封面右缘上 */
private class SideBrush(private val colors: List<Color>, private val fade: Boolean, private val fullHeight: Float) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val vertical = LinearGradientShader(Offset.Zero, Offset(0f, fullHeight), colors, listOf(.12f, .5f, .9f))
        if (!fade) return vertical
        val start = size.width * SIDE_FADE_START
        val mask = LinearGradientShader(
            Offset(start, 0f), Offset(size.width, 0f),
            FULL_COVER_SMOOTH_CURVE.map { (_, a) -> Color.Black.copy(alpha = a) }, FULL_COVER_SMOOTH_CURVE.map { it.first },
        )
        return android.graphics.ComposeShader(vertical, mask, android.graphics.PorterDuff.Mode.DST_IN)
    }
}

/** 一层几乎看不见的细噪点，打散深色渐变里一道一道的色带 */
internal val ditherBrush by lazy {
    val edge = 128
    val random = java.util.Random(7)
    val pixels = IntArray(edge * edge) { android.graphics.Color.argb(random.nextInt(3) + random.nextInt(3), 255, 255, 255) }
    val tile = android.graphics.Bitmap.createBitmap(pixels, edge, edge, android.graphics.Bitmap.Config.ARGB_8888)
    ShaderBrush(ImageShader(tile.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
}

/**
 * 平板分屏的全屏封面：整个窗口共用一层底，而不是左右各画各的。
 * 封面贴着左上角，下缘融进从封面底边取的颜色，整块再从右缘融进从封面右边取的颜色，歌词就浮在同一片底上，中间没有分界线。
 *
 * @param away 左半边离开播放页的程度（0 = 播放页，1 = 歌曲信息页），封面跟着淡出，只剩底色
 */
@Composable
internal fun WideFullCoverBackdrop(
    track: Track,
    shared: SharedArtworkState,
    playing: Boolean,
    bottomFade: Float,
    direction: Int,
    away: () -> Float,
    onLongPress: ((CoverPreviewSource) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val reduce = LocalReduceMotion.current
    val still by produceState(cachedCoverEdges(track), track.coverPath, track.artworkUrl, track.id) {
        value = runCatching { coverEdges(context, track) }.getOrNull() ?: value
    }
    val motion = LocalMotionArtwork.current
    // 这里封面是方的，优先用方形动态封面
    val video = motion?.cover ?: motion?.tall
    // 有动态封面时用画面当前的颜色（暂停就停在那一帧），没有时用静态封面的
    var live by remember(video) { mutableStateOf<CoverEdges?>(null) }
    val edges = live ?: still
    // 底边颜色亮一点、右边深一点；右边三段颜色都掺一些底边的颜色，色相差得远时也像同一片底
    val fallback = Color(0xFF1A1820)
    val bottomTarget = edges?.let { Color(fullCoverBaseColor(it.wideBottom, gain = .5f, maxLight = .23f)) } ?: fallback
    val colorSpec = if (live != null) tween<Color>(LIVE_COLOR_MS, easing = LinearEasing) else tween(OlbyineTokens.Motion.routeMs + 200)
    val bottom by animateColorAsState(bottomTarget, colorSpec, label = "wide-cover-bottom")
    val sides = List(3) { part ->
        val target = edges?.let { lerp(Color(fullCoverBaseColor(it.sides[part])), Color(fullCoverBaseColor(it.wideBottom)), .35f) } ?: fallback
        animateColorAsState(target, colorSpec, label = "wide-cover-side").value
    }
    val tones = rememberCoverTones(edges, live != null)
    val dim by animateFloatAsState(if (playing) 0f else .18f, tween(400), label = "wide-cover-dim")
    val fixedScale = remember { mutableFloatStateOf(1f) }
    shared.scale = fixedScale
    val coverCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val currentLongPress by rememberUpdatedState(onLongPress)
    val currentVideo by rememberUpdatedState(video)

    // 封面边缘的渐隐都是直接往上盖底色，不用离屏图层再抠透明，大屏上省显存也省电
    BoxWithConstraints(
        modifier.fillMaxSize().drawWithCache {
            val base = SideBrush(sides, fade = false, fullHeight = size.height)
            onDrawWithContent {
                drawRect(base)
                // 右边歌词底下的柔光，和封面是同一组颜色
                glow(tones.accent.value, Offset(size.width * .96f, size.height * .92f), size.height * .95f, .40f)
                glow(tones.main.value, Offset(size.width * .86f, 0f), size.height * .80f, .26f)
                drawContent()
                drawRect(ditherBrush)
            }
        },
    ) {
        val panelWidth = maxWidth * PANEL_WIDTH
        // 封面保持正方形；屏幕特别宽时高度不够放，裁掉一点，下面始终留出一段底色
        val coverHeight = minOf(panelWidth, maxHeight * .94f)
        Box(
            Modifier
                .width(panelWidth)
                .fillMaxHeight()
                .drawWithCache {
                    val sideFade = SideBrush(sides, fade = true, fullHeight = size.height)
                    onDrawWithContent {
                        drawRect(bottom)
                        drawContent()
                        drawRect(sideFade)
                    }
                },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .onGloballyPositioned { coordinates ->
                        coverCoordinates[0] = coordinates
                        val page = shared.pageCoordinates
                        if (page != null && page.isAttached && coordinates.isAttached) {
                            shared.bounds = page.localBoundingBoxOf(coordinates, clipBounds = false)
                        }
                    }
                    .graphicsLayer { alpha = 1f - abs(away()).coerceIn(0f, 1f) }
                    .drawWithContent {
                        drawContent()
                        val titleTop = shared.wideControlsTop.takeIf { it > 0f } ?: (size.height * .65f)
                        // 标题区先蒙一层底色：浅色封面上白字也看得清，深色封面上几乎看不出来。位置跟着标题走，不同大小的平板都对得上
                        val veilStart = ((titleTop - 110.dp.toPx()) / size.height).coerceIn(.15f, .8f)
                        val veilEnd = ((titleTop + 70.dp.toPx()) / size.height).coerceIn(veilStart + .1f, .98f)
                        drawRect(
                            Brush.verticalGradient(
                                *FULL_COVER_SMOOTH_CURVE.map { (t, a) -> (veilStart + (veilEnd - veilStart) * t) to bottom.copy(alpha = a * .6f) }.toTypedArray(),
                            ),
                        )
                        // 下缘完全融进底色；进度条和按钮压在封面上，渐隐带比竖屏的长一些
                        val start = (1f - (bottomFade + .22f)).coerceIn(.3f, .8f).coerceAtMost(((titleTop + 30.dp.toPx()) / size.height).coerceAtLeast(.3f))
                        drawRect(
                            Brush.verticalGradient(
                                *FULL_COVER_SMOOTH_CURVE.map { (t, a) -> (start + (1f - start) * t) to bottom.copy(alpha = a) }.toTypedArray(),
                            ),
                        )
                        // 顶上一层很淡的暗色，保证状态栏和顶栏看得清
                        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = .42f), .07f to Color.Black.copy(alpha = .34f), .20f to Color.Transparent))
                    }
                    .pointerInput(track.id, onLongPress != null) {
                        detectTapGestures(
                            onLongPress = currentLongPress?.let {
                                { _ ->
                                    if (abs(away()) < .01f) {
                                        // 动态视频和静态图对不上画面，改为原地淡入
                                        fun origin(): CoverPreviewOrigin? = if (currentVideo != null) null else
                                            coverCoordinates[0]?.coverPreviewOrigin(view)?.let { o ->
                                                val edge = maxOf(o.frame.width, o.frame.height)
                                                val c = o.frame.center
                                                CoverPreviewOrigin(
                                                    androidx.compose.ui.geometry.Rect(c.x - edge / 2f, c.y - edge / 2f, c.x + edge / 2f, c.y + edge / 2f),
                                                    o.visible,
                                                )
                                            }
                                        currentLongPress?.invoke(CoverPreviewSource(origin(), corner = 0.dp, shadow = 0.dp) { origin() })
                                    }
                                }
                            },
                        )
                    },
            ) {
                AnimatedContent(
                    targetState = track,
                    contentKey = { it.coverPath ?: it.id },
                    transitionSpec = {
                        if (reduce) fadeIn(tween(OlbyineTokens.Motion.routeMs)) togetherWith fadeOut(tween(160))
                        else (
                            fadeIn(tween(OlbyineTokens.Motion.routeMs + 80)) +
                                slideInHorizontally(tween(OlbyineTokens.Motion.routeMs + 60, easing = OlbyineTokens.Motion.easeOut)) { (it * .08f * direction).toInt() }
                            ).togetherWith(fadeOut(tween(220)))
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "wide-cover-artwork",
                ) { shown ->
                    Box(Modifier.fillMaxSize()) {
                        var painted by remember(video) { mutableStateOf(false) }
                        if (video == null || !painted) {
                            TrackArtwork(shown, Modifier.fillMaxSize(), corner = 0.dp, decodeEdge = WIDE_COVER_EDGE)
                        }
                        if (video != null) {
                            MotionVideo(
                                video,
                                playing = motion?.playing == true,
                                modifier = Modifier.fillMaxSize(),
                                onFrameEdges = { live = it },
                            ) { painted = it }
                        }
                    }
                }
                if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
            }
        }
    }
}
