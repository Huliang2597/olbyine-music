package com.olbyine.music.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.olbyine.music.OlbyineApplication

internal data class MotionPresentation(
    val cover: String?,
    val background: String?,
    val playing: Boolean,
    /** 竖版动态封面（3:4），全屏封面模式下优先使用，完整显示不裁切。 */
    val tall: String? = null,
)

internal val LocalMotionArtwork = compositionLocalOf<MotionPresentation?> { null }

@OptIn(UnstableApi::class)
@Composable
internal fun MotionVideo(
    url: String,
    playing: Boolean,
    modifier: Modifier = Modifier,
    blurRadius: androidx.compose.ui.unit.Dp = 0.dp,
    /** 视频真实宽高比（宽 / 高），拿到视频尺寸后回调，用于按比例完整显示。 */
    onVideoAspect: ((Float) -> Unit)? = null,
    /** 只作模糊背景用时选低清晰度的一档，省流量和解码 */
    lowQuality: Boolean = false,
    /** 播放时每隔一小会儿取一帧的边缘颜色，让页面底色跟着画面变 */
    onFrameEdges: ((CoverEdges) -> Unit)? = null,
    onReady: (Boolean) -> Unit = {},
) {
    if (LocalReduceMotion.current) return
    val context = LocalContext.current
    val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { blurRadius.toPx() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember { createMotionPlayer(context, lowQuality) }
    var ready by remember(url) { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val alpha by animateFloatAsState(if (ready) 1f else 0f, tween(700), label = "motion-fade")
    val viewRef = remember { arrayOfNulls<CropTextureView>(1) }
    val latestAspect = androidx.compose.runtime.rememberUpdatedState(onVideoAspect)

    LaunchedEffect(ready) { onReady(ready) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                ready = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                viewRef[0]?.setVideoSize(videoSize.width, videoSize.height)
                if (videoSize.width > 0 && videoSize.height > 0) {
                    latestAspect.value?.invoke(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    DisposableEffect(url) {
        val app = context.applicationContext as OlbyineApplication
        val upstream = DefaultHttpDataSource.Factory()
            .setUserAgent(MOTION_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        val dataSource = CacheDataSource.Factory()
            .setCache(app.motionCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        player.setMediaSource(HlsMediaSource.Factory(dataSource).createMediaSource(MediaItem.fromUri(url)))
        player.prepare()
        onDispose { player.stop() }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(playing, resumed) { player.playWhenReady = playing && resumed }
    val latestEdges by androidx.compose.runtime.rememberUpdatedState(onFrameEdges)
    LaunchedEffect(ready, playing, resumed, onFrameEdges != null) {
        if (!ready || !playing || !resumed || onFrameEdges == null) return@LaunchedEffect
        // 只要一张 32×32 的小图，读回很快；颜色在后台算
        val frame = android.graphics.Bitmap.createBitmap(FRAME_EDGE, FRAME_EDGE, android.graphics.Bitmap.Config.ARGB_8888)
        while (true) {
            val view = viewRef[0]
            if (view != null && view.isAvailable && runCatching { view.getBitmap(frame) }.isSuccess) {
                val edges = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { coverEdgesOf(frame) }.getOrNull() }
                edges?.let { latestEdges?.invoke(it) }
            }
            kotlinx.coroutines.delay(FRAME_SAMPLE_MS)
        }
    }

    AndroidView(
        factory = { viewContext ->
            CropTextureView(viewContext).also { view ->
                viewRef[0] = view
                view.setBackgroundBlur(blurPx)
                player.setVideoTextureView(view)
            }
        },
        update = { view -> view.setBackgroundBlur(blurPx) },
        onRelease = { view ->
            player.clearVideoTextureView(view)
            if (viewRef[0] === view) viewRef[0] = null
        },
        modifier = modifier.graphicsLayer { this.alpha = alpha },
    )
}

@OptIn(UnstableApi::class)
private fun createMotionPlayer(context: Context, lowQuality: Boolean = false): ExoPlayer {
    val selector = DefaultTrackSelector(context).apply {
        setParameters(
            buildUponParameters()
                // 动态封面是几秒的循环短片，而且会缓存：直接选上限内最清晰的一档（方形 1080p、竖版 1080×1440），
                // 不走自适应，否则开头带宽估计偏低会一直停在 360～486p
                .apply {
                    if (lowQuality) {
                        setMaxVideoSize(500, 700)
                        setMaxVideoBitrate(1_000_000)
                    } else {
                        setMaxVideoSize(1440, 1920)
                        setMaxVideoBitrate(8_000_000)
                    }
                }
                .setForceHighestSupportedBitrate(true)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true),
        )
    }
    return ExoPlayer.Builder(context)
        .setTrackSelector(selector)
        .build()
        .apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ALL
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
        }
}

private class CropTextureView(context: Context) : TextureView(context) {
    private var videoWidth = 0
    private var videoHeight = 0
    private var blurPx = 0f
    private val cropMatrix = Matrix()

    init {
        isOpaque = false
        surfaceTextureListener = object : SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = applyCrop()
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = applyCrop()
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
    }

    fun setBackgroundBlur(radius: Float) {
        if (blurPx == radius) return
        blurPx = radius
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val effect = if (radius > 0f) {
            android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
        } else {
            null
        }
        setRenderEffect(effect)
    }

    fun setVideoSize(width: Int, height: Int) {
        videoWidth = width
        videoHeight = height
        applyCrop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyCrop()
    }

    private fun applyCrop() {
        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0 || videoHeight <= 0) return
        val scale = maxOf(viewWidth / videoWidth, viewHeight / videoHeight)
        cropMatrix.reset()
        cropMatrix.setScale(videoWidth * scale / viewWidth, videoHeight * scale / viewHeight, viewWidth / 2f, viewHeight / 2f)
        setTransform(cropMatrix)
    }
}

private const val FRAME_EDGE = 32
private const val FRAME_SAMPLE_MS = 450L

private const val MOTION_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Mobile Safari/537.36"
