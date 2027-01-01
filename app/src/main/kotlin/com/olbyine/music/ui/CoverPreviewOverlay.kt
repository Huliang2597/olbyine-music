package com.olbyine.music.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal data class CoverPreviewOrigin(val frame: Rect, val visible: Rect)

internal data class CoverPreviewSource(
    /** 起始位置；为 null 时预览图原地淡入、淡出（例如屏幕上显示的是动态视频而不是这张图）。 */
    val initial: CoverPreviewOrigin?,
    /** 起点处的圆角与阴影；为 null 时用播放页普通封面的默认值。 */
    val corner: Dp? = null,
    val shadow: Dp? = null,
    val current: () -> CoverPreviewOrigin?,
)

private fun android.view.View.coverPreviewScreenOffset(): Offset {
    val screen = IntArray(2)
    val window = IntArray(2)
    getLocationOnScreen(screen)
    getLocationInWindow(window)
    return Offset((screen[0] - window[0]).toFloat(), (screen[1] - window[1]).toFloat())
}

internal fun androidx.compose.ui.layout.LayoutCoordinates.coverPreviewOrigin(view: android.view.View): CoverPreviewOrigin? {
    if (!isAttached) return null
    val screenOffset = view.coverPreviewScreenOffset()
    val width = size.width.toFloat()
    val height = size.height.toFloat()
    val corners = listOf(
        localToWindow(Offset.Zero) + screenOffset,
        localToWindow(Offset(width, 0f)) + screenOffset,
        localToWindow(Offset(0f, height)) + screenOffset,
        localToWindow(Offset(width, height)) + screenOffset,
    )
    val frame = Rect(
        corners.minOf { it.x }, corners.minOf { it.y },
        corners.maxOf { it.x }, corners.maxOf { it.y },
    )
    if (frame.width <= 0f || frame.height <= 0f) return null
    return CoverPreviewOrigin(frame, boundsInWindow().translate(screenOffset))
}

internal data class CoverPreviewRequest(
    val path: String? = null,
    val url: String? = null,
    val title: String,
    val artist: String,
    val origin: CoverPreviewOrigin?,
    val originProvider: (() -> CoverPreviewOrigin?)? = null,
    val originShadow: Dp = 16.dp,
    val originCorner: Dp = OlbyineTokens.Corner.artwork,
)

@Composable
internal fun CoverPreviewOverlay(
    request: CoverPreviewRequest?,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    saveToGallery: (android.content.Context, Bitmap, String) -> Uri?,
) {
    if (request == null) return
    key(request) { CoverPreviewScene(request, onDismiss, onMessage, saveToGallery) }
}

@Composable
private fun CoverPreviewScene(
    request: CoverPreviewRequest,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    saveToGallery: (android.content.Context, Bitmap, String) -> Uri?,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    val currentDismiss by rememberUpdatedState(onDismiss)
    var closing by remember { mutableStateOf(false) }
    var exitOrigin by remember { mutableStateOf<CoverPreviewOrigin?>(null) }
    var target by remember { mutableStateOf<Rect?>(null) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }
    var loadFailed by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val scrim = remember { Animatable(0f) }
    val motion = remember { Animatable(0f) }
    val imageHandoff = remember { Animatable(1f) }
    val bitmap by produceState<Bitmap?>(null, request.path, request.url) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = request.path ?: request.url?.let { remoteArtworkFile(it)?.absolutePath }
                file?.let { BitmapFactory.decodeFile(it) }
            }.getOrNull()
        }
        loadFailed = value == null
    }
    val dismiss: () -> Unit = {
        if (!closing) {
            exitOrigin = request.originProvider?.invoke()
            closing = true
        }
    }
    LaunchedEffect(closing) {
        if (closing) {
            coroutineScope {
                launch { scrim.animateTo(0f, tween(if (reduce) 0 else 300)) }
                launch {
                    motion.animateTo(0f, tween(if (reduce) 0 else 200, easing = OlbyineTokens.Motion.easeOut))
                    imageHandoff.animateTo(0f, tween(if (reduce) 0 else 100))
                }
            }
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            currentDismiss()
        } else {
            scrim.animateTo(1f, tween(if (reduce) 0 else 360))
        }
    }
    LaunchedEffect(bitmap, target, closing) {
        if (bitmap != null && target != null && !closing) {
            motion.animateTo(1f, tween(if (reduce) 0 else 400, easing = CubicBezierEasing(.2f, .8f, .2f, 1f)))
        }
    }
    val export: (Boolean) -> Unit = { share ->
        val image = bitmap
        if (image != null && !exporting && !closing) {
            exporting = true
            scope.launch {
                try {
                    val uri = savedUri ?: withContext(Dispatchers.IO) {
                        runCatching { saveToGallery(context, image, request.title) }.getOrNull()
                    }
                    if (uri == null) {
                        status = if (share) "分享失败" else "保存失败"
                        onMessage(status.orEmpty())
                    } else {
                        savedUri = uri
                        if (share) {
                            runCatching {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "分享封面"))
                            }.onFailure {
                                status = "无法打开分享面板"
                                onMessage(status.orEmpty())
                            }
                        } else {
                            status = "已保存到 相册/Olbyine"
                            onMessage(status.orEmpty())
                        }
                    }
                } finally {
                    exporting = false
                }
            }
        }
    }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        val configured = remember(window) { booleanArrayOf(false) }
        SideEffect {
            if (configured[0]) return@SideEffect
            window?.let {
                configured[0] = true
                it.setDimAmount(0f)
                it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                it.setWindowAnimations(0)
                it.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                it.decorView.setPadding(0, 0, 0, 0)
                it.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR)
                WindowCompat.setDecorFitsSystemWindows(it, false)
                it.statusBarColor = android.graphics.Color.TRANSPARENT
                it.navigationBarColor = android.graphics.Color.TRANSPARENT
                it.isStatusBarContrastEnforced = false
                it.isNavigationBarContrastEnforced = false
                it.attributes = it.attributes.apply {
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.MATCH_PARENT
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    if (android.os.Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
                }
                WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        MarkFrameScene("封面预览")
        GlasmioWindow { capture ->
        val coverGlass = rememberGlassLayer()
        Box(
            capture.fillMaxSize().onGloballyPositioned { screenOrigin = it.positionInWindow() + view.coverPreviewScreenOffset() }
                .semantics { paneTitle = "封面预览" }
                .pointerInput(Unit) { detectTapGestures(onTap = { dismiss() }) },
        ) {
            Box(Modifier.fillMaxSize().glassLayer(coverGlass).sharedRaster(coverGlass).graphicsLayer { alpha = scrim.value }.background(Color(0xFF08080B))) {
                val backdrop = bitmap
                if (backdrop != null) {
                    Image(
                        backdrop.asImageBitmap(),
                        null,
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = 1.18f
                            scaleY = 1.18f
                        }.blur(52.dp),
                        contentScale = ContentScale.Crop,
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = .34f), Color.Black.copy(alpha = .58f)),
                            ),
                        ),
                    )
                }
            }
            GlassFrom(coverGlass) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp, vertical = 16.dp)) {
                Row(Modifier.fillMaxWidth().graphicsLayer { alpha = scrim.value }, verticalAlignment = Alignment.CenterVertically) {
                    Text("封面预览", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = .78f))
                    if (LocalGlasmio.current) GhostIconButton(Icons.Rounded.Close, "关闭封面预览", dismiss, size = 46.dp, iconSize = 22.dp, tint = Color.White, glass = true)
                    else if (miuixStyle() || couiStyle()) OlbyineIconButton(Icons.Rounded.Close, "关闭封面预览", dismiss, size = 48.dp, iconSize = 22.dp, container = Color.White.copy(alpha = .10f), tint = Color.White)
                    else IconButton(onClick = dismiss, modifier = Modifier.size(48.dp).background(Color.White.copy(alpha = .10f), CircleShape)) {
                        StyledIcon(Icons.Rounded.Close, "关闭封面预览", Modifier.size(22.dp), tint = Color.White)
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val image = bitmap
                    val ratio = image?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: 1f
                    val details: @Composable (Modifier) -> Unit = { modifier ->
                        CoverPreviewDetails(
                            request, image, image != null && !closing && !exporting, savedUri != null, exporting, status,
                            { export(false) }, { export(true) },
                            modifier.graphicsLayer {
                                alpha = if (loadFailed) scrim.value else ((motion.value - .3f) / .7f).coerceIn(0f, 1f)
                                translationY = with(density) { 12.dp.toPx() } * (1f - motion.value)
                            },
                        )
                    }
                    val slot: @Composable (Dp, Dp) -> Unit = { width, height ->
                        Box(Modifier.size(width, height).onGloballyPositioned { target = it.boundsInRoot() }, contentAlignment = Alignment.Center) {
                            if (image == null) {
                                if (loadFailed) Text("封面加载失败，请稍后重试", color = Color.White.copy(alpha = .7f), textAlign = TextAlign.Center)
                                else OlbyineSpinner(Modifier.size(28.dp), color = Color.White.copy(alpha = .7f), strokeWidth = 2.dp)
                            }
                        }
                    }
                    if (maxWidth > maxHeight * 1.2f) {
                        Row(Modifier.fillMaxSize().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                val width = minOf(maxWidth, 460.dp, maxHeight * ratio)
                                slot(width, width / ratio)
                            }
                            details(Modifier.weight(1f).widthIn(max = 340.dp))
                        }
                    } else {
                        val reserved = 234.dp * density.fontScale.coerceAtLeast(1f)
                        val width = minOf(maxWidth, 460.dp, (maxHeight - reserved).coerceAtLeast(40.dp) * ratio)
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            slot(width, width / ratio)
                            Spacer(Modifier.height(24.dp))
                            details(Modifier.widthIn(max = 460.dp).fillMaxWidth())
                        }
                    }
                }
            }
            }
            val image = bitmap
            val destination = target
            if (image != null && destination != null && destination.width > 0f && destination.height > 0f) {
                val origin = if (closing) exitOrigin ?: request.origin else request.origin
                CoverPreviewImage(
                    image,
                    origin?.let {
                        CoverPreviewOrigin(it.frame.translate(-screenOrigin), it.visible.translate(-screenOrigin))
                    },
                    destination,
                    request.originShadow,
                    request.originCorner,
                    { motion.value },
                    { imageHandoff.value },
                    request.title,
                )
            }
        }
        }
    }
}

@Composable
private fun CoverPreviewImage(
    bitmap: Bitmap,
    origin: CoverPreviewOrigin?,
    destination: Rect,
    originShadow: Dp,
    originCorner: Dp,
    progress: () -> Float,
    imageAlpha: () -> Float,
    title: String,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current
    val source = origin?.frame ?: Rect(
        destination.left + destination.width * .05f, destination.top + destination.height * .05f,
        destination.right - destination.width * .05f, destination.bottom - destination.height * .05f,
    )
    Layout(
        modifier = Modifier.fillMaxSize().drawWithContent {
            val clip = lerp(origin?.visible ?: source, destination, progress().coerceIn(0f, 1f))
            clipRect(clip.left, clip.top, clip.right, clip.bottom) { this@drawWithContent.drawContent() }
        },
        content = {
            Image(
                bitmap = image, contentDescription = title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val p = progress().coerceIn(0f, 1f)
                    shape = RoundedCornerShape(originCorner + (18.dp - originCorner) * p)
                    clip = true
                    shadowElevation = with(density) {
                        originShadow.toPx() + (24.dp.toPx() - originShadow.toPx()) * p
                    }
                    alpha = (if (origin == null) p else 1f) * imageAlpha().coerceIn(0f, 1f)
                }.pointerInput(Unit) { detectTapGestures(onTap = {}) },
            )
        },
    ) { measurables, constraints ->
        val rect = lerp(source, destination, progress().coerceIn(0f, 1f))
        val placeable = measurables.single().measure(Constraints.fixed(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(rect.left.roundToInt(), rect.top.roundToInt()) }
    }
}

@Composable
private fun CoverPreviewDetails(
    request: CoverPreviewRequest, bitmap: Bitmap?, enabled: Boolean, saved: Boolean, exporting: Boolean,
    status: String?, onSave: () -> Unit, onShare: () -> Unit, modifier: Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(request.title, style = MaterialTheme.typography.titleLarge, fontWeight = titleWeight(FontWeight.SemiBold), color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (request.artist.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(request.artist, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .68f), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (bitmap != null) Text("${bitmap.width} × ${bitmap.height}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = .42f))
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (LocalGlasmio.current) {
                val source = controlGlassSource()
                val look = Modifier.weight(1f).height(52.dp).graphicsLayer { alpha = if (enabled) 1f else .5f }
                GlasmioPressable(onSave, look, source, enabled = enabled, accent = Color.White, fill = Color.White) {
                    BusyLabel(exporting, Color(0xFF151518), "处理中") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StyledIcon(if (saved) Icons.Rounded.Done else Icons.Rounded.FileDownload, null, Modifier.size(19.dp), tint = Color(0xFF151518))
                            Spacer(Modifier.width(8.dp))
                            Text(if (saved) "已保存" else "保存到相册", color = Color(0xFF151518), maxLines = 1)
                        }
                    }
                }
                GlasmioPressable(onShare, look, source, enabled = enabled, fill = Color.White.copy(alpha = .14f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StyledIcon(Icons.Rounded.Share, null, Modifier.size(19.dp), tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("分享", color = Color.White, maxLines = 1)
                    }
                }
                return@Row
            }
            if (miuixStyle()) {
                MiuixPressable(onSave, Modifier.weight(1f).graphicsLayer { alpha = if (enabled) 1f else .45f }, 52.dp, Color.White, enabled, 12.dp) {
                    StyledIcon(if (saved) Icons.Rounded.Done else Icons.Rounded.FileDownload, null, Modifier.size(19.dp), tint = Color(0xFF151518))
                    Spacer(Modifier.width(8.dp))
                    Text(if (exporting) "处理中…" else if (saved) "已保存" else "保存到相册", color = Color(0xFF151518), maxLines = 1)
                }
                MiuixPressable(onShare, Modifier.weight(1f).graphicsLayer { alpha = if (enabled) 1f else .45f }, 52.dp, Color.White.copy(alpha = .14f), enabled, 12.dp) {
                    StyledIcon(Icons.Rounded.Share, null, Modifier.size(19.dp), tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("分享", color = Color.White, maxLines = 1)
                }
                return@Row
            }
            if (couiStyle()) {
                CouiPressable(onSave, Modifier.weight(1f).graphicsLayer { alpha = if (enabled) 1f else .45f }, 52.dp, Color.White, Color(0xFF151518), enabled, 12.dp, primary = true) {
                    StyledIcon(if (saved) Icons.Rounded.Done else Icons.Rounded.FileDownload, null, Modifier.size(19.dp), tint = Color(0xFF151518))
                    Spacer(Modifier.width(8.dp))
                    Text(if (exporting) "处理中…" else if (saved) "已保存" else "保存到相册", color = Color(0xFF151518), maxLines = 1)
                }
                CouiPressable(onShare, Modifier.weight(1f).graphicsLayer { alpha = if (enabled) 1f else .45f }, 52.dp, Color.White.copy(alpha = .14f), Color.White, enabled, 12.dp) {
                    StyledIcon(Icons.Rounded.Share, null, Modifier.size(19.dp), tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("分享", color = Color.White, maxLines = 1)
                }
                return@Row
            }
            Button(
                onClick = onSave, enabled = enabled, modifier = Modifier.weight(1f).height(52.dp), shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF151518), disabledContainerColor = Color.White.copy(alpha = .2f), disabledContentColor = Color.White.copy(alpha = .5f)),
            ) {
                StyledIcon(if (saved) Icons.Rounded.Done else Icons.Rounded.FileDownload, null, Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (exporting) "处理中…" else if (saved) "已保存" else "保存到相册", maxLines = 1)
            }
            OutlinedButton(
                onClick = onShare, enabled = enabled, modifier = Modifier.weight(1f).height(52.dp), shape = CircleShape,
                border = BorderStroke(1.dp, Color.White.copy(alpha = .18f)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White.copy(alpha = .06f), contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = .4f)),
            ) {
                StyledIcon(Icons.Rounded.Share, null, Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("分享", maxLines = 1)
            }
        }
        Text(status ?: "轻点空白处或右上角关闭", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = .58f), textAlign = TextAlign.Center, maxLines = 2)
    }
}
