@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.olbyine.music.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olbyine.music.data.NeteaseClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NeteaseSheetScreen(
    client: NeteaseClient,
    sheetId: Long,
    songTitle: String,
    songId: Long,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val pagePadding = if (screenWidthDp >= 720) 56.dp else 16.dp
    val (info, retryInfo) = rememberLoad(sheetId) { client.sheetInfo(sheetId) }
    val (pages, retryPages) = rememberLoad(sheetId) { client.sheetPages(sheetId) }
    val (resolvedTitle, _) = rememberLoad(songId) {
        if (songTitle.isNotBlank() || songId <= 0L) null else runCatching { client.songDetails(listOf(songId)).firstOrNull()?.title }.getOrNull()
    }
    var downloading by remember { mutableStateOf(false) }
    var zoomPage by remember { mutableStateOf<Int?>(null) }
    val title = info.value?.name ?: "乐谱"
    val song = songTitle.ifBlank { resolvedTitle.value.orEmpty() }
    val pageList = pages.value.orEmpty()
    val ink = MaterialTheme.colorScheme.onBackground
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OlbyineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = titleWeight(FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (song.isNotBlank()) {
                    IconStat(androidx.compose.material.icons.Icons.Rounded.MusicNote, song, ink.copy(alpha = .6f), MaterialTheme.typography.bodySmall)
                }
            }
            if (info.value?.canView != false) GhostIconButton(Icons.Rounded.Download, "下载", {
                if (!downloading && info.value != null) {
                    downloading = true
                    scope.launch {
                        val saved = runCatching {
                            val bytes = client.sheetZip(sheetId)
                            saveSheetZip(context, bytes, "${title} - ${song.ifBlank { "乐谱" }}.zip")
                        }
                        downloading = false
                        notice(
                            context,
                            if (saved.isSuccess && saved.getOrNull() != null) "已保存到 下载/Olbyine" else "下载失败")
                    }
                }
            }, size = 40.dp, iconSize = 20.dp, glass = true)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (screenWidthDp >= 720) 62.dp else 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val meta = listOfNotNull(
                info.value?.instrument?.takeIf { it.isNotBlank() },
                info.value?.musicKey?.takeIf { it.isNotBlank() }?.let { "${it}调" },
                info.value?.playVersion?.takeIf { it.isNotBlank() },
            ).joinToString("｜")
            if (meta.isNotBlank()) {
                Text(meta, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = ink.copy(alpha = .7f))
            } else {
                Spacer(Modifier.weight(1f))
            }
            info.value?.userName?.takeIf { it.isNotBlank() }?.let {
                Text("$it 贡献", style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = .5f), maxLines = 1)
            }
        }
        Spacer(Modifier.height(if (screenWidthDp >= 720) 22.dp else 10.dp))
        if (info.value == null || (info.loading && pageList.isEmpty())) {
            LoadingOrError(
                loading = info.loading || pages.loading,
                error = info.error ?: pages.error,
                onRetry = { retryInfo(); retryPages() },
                modifier = Modifier.weight(1f),
            )
        } else if (pageList.isEmpty()) {
            val licensed = info.value?.canView == false
            Box(Modifier.fillMaxSize().weight(1f).padding(horizontal = 36.dp), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        licensed -> "这份乐谱由网易云官方授权（" + info.value?.sourceDesc.orEmpty().ifBlank { "正版乐谱" } + "），只能在网易云官方客户端内查看"
                        pages.error != null -> pages.error.orEmpty()
                        else -> "登录网易云后才能查看这份乐谱"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = ink.copy(alpha = .6f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                overscrollEffect = pageOverscroll(),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = pagePadding,
                    end = pagePadding,
                    top = 10.dp,
                    bottom = 28.dp + LocalOverlayMiniInset.current,
                ),
                verticalArrangement = Arrangement.spacedBy(if (pagePadding > 16.dp) 26.dp else 14.dp),
            ) {
                itemsIndexed(pageList, key = { index, url -> "$index:$url" }) { index, url ->
                    Box(
                        Modifier.fillMaxWidth().clip(softCorner(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .35f))
                            .clickable { zoomPage = index },
                    ) {
                        UrlImageFit(
                            url,
                            Modifier.fillMaxWidth(),
                            placeholder = {
                                Box(Modifier.fillMaxWidth().height(420.dp), contentAlignment = Alignment.Center) { OlbyineSpinner() }
                            },
                        )
                        Text(
                            "${index + 1}/${pageList.size}",
                            Modifier.align(Alignment.BottomEnd).padding(10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .5f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = androidx.compose.ui.graphics.Color.White,
                        )
                    }
                }
            }
        }
    }
    zoomPage?.let { index ->
        val visible = remember(index) { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
        androidx.compose.animation.AnimatedVisibility(
            visibleState = visible,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(240, easing = OlbyineTokens.Motion.easeOut),
            ) + androidx.compose.animation.scaleIn(
                initialScale = .92f,
                animationSpec = androidx.compose.animation.core.tween(240, easing = OlbyineTokens.Motion.easeOut),
            ),
            exit = androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(180, easing = OlbyineTokens.Motion.easeInOut),
            ) + androidx.compose.animation.scaleOut(
                targetScale = .94f,
                animationSpec = androidx.compose.animation.core.tween(180, easing = OlbyineTokens.Motion.easeInOut),
            ),
        ) {
            SheetZoomOverlay(pageList, index, title, song) { visible.targetState = false }
        }
        if (!visible.currentState && !visible.targetState) {
            LaunchedEffect(index) { zoomPage = null }
        }
    }
    }
}

@Composable
private fun SheetZoomOverlay(
    pages: List<String>,
    initialIndex: Int,
    sheetTitle: String,
    songTitle: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(initialPage = initialIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))) { pages.size }
    val bitmaps = remember(pages) { mutableStateMapOf<Int, android.graphics.Bitmap>() }

    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val zoomed = scale > 1.01f
    val zoomSpec = androidx.compose.animation.core.spring<Float>(dampingRatio = .8f, stiffness = 210f)
    var actionsOpen by remember { mutableStateOf(false) }
    val actionVisibility = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    actionVisibility.targetState = actionsOpen
    var busy by remember { mutableStateOf(false) }
    var hintTick by remember { mutableIntStateOf(0) }
    var hintVisible by remember { mutableStateOf(true) }
    var viewW by remember { mutableFloatStateOf(0f) }
    var viewH by remember { mutableFloatStateOf(0f) }
    val haptics = rememberHaptics()
    val currentPage = pagerState.currentPage
    val pageCount = pages.size
    fun clampPan() {
        val bitmap = bitmaps[currentPage]
        if (bitmap == null || viewW <= 0f || viewH <= 0f) {
            panX = 0f
            panY = 0f
            return
        }
        val fit = minOf(viewW / bitmap.width.toFloat(), viewH / bitmap.height.toFloat())
        panX = clampPanOffset(panX, viewW, bitmap.width * fit, scale)
        panY = clampPanOffset(panY, viewH, bitmap.height * fit, scale)
    }
    fun animateZoom(target: Float) {
        val fromScale = scale
        val fromPanX = panX
        val fromPanY = panY
        scope.launch {
            launch {
                androidx.compose.animation.core.Animatable(fromScale).animateTo(target, zoomSpec) { scale = value }
            }
            if (target <= 1.01f) {
                launch {
                    androidx.compose.animation.core.Animatable(fromPanX).animateTo(0f, zoomSpec) { panX = value }
                }
                launch {
                    androidx.compose.animation.core.Animatable(fromPanY).animateTo(0f, zoomSpec) { panY = value }
                }
            } else {
                panX = 0f
                panY = 0f
            }
        }
    }
    LaunchedEffect(currentPage) {
        scale = 1f
        panX = 0f
        panY = 0f
        hintTick++
    }
    LaunchedEffect(hintTick, actionsOpen, zoomed) {
        hintVisible = true
        if (!actionsOpen) {
            kotlinx.coroutines.delay(2600)
            hintVisible = false
        }
    }
    val targetPage = pages.getOrNull(currentPage).orEmpty()
    val fileName = "$sheetTitle - ${songTitle.ifBlank { "乐谱" }} 第${currentPage + 1}页"
        androidx.activity.compose.BackHandler { onDismiss() }
        val hostView = LocalView.current
        DisposableEffect(hostView) {
            ImmersivePreview.active.value = true
            val window = findHostActivity(hostView)?.window
            val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, hostView) }
            controller?.apply {
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                ImmersivePreview.active.value = false
                controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged {
                    viewW = it.width.toFloat()
                    viewH = it.height.toFloat()
                }
                .pointerInput(pages) {
                    awaitEachGesture {
                        var event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        while (event.changes.any { it.pressed }) {
                            if (event.changes.count { it.pressed } >= 2) {
                                scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                                val pan = event.calculatePan()
                                panX += pan.x
                                panY += pan.y
                                if (scale <= 1.01f) {
                                    panX = 0f
                                    panY = 0f
                                }
                                clampPan()
                                event.changes.forEach { it.consume() }
                            }
                            event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        }
                    }
                }
                .pointerInput(zoomed, currentPage) {
                    if (zoomed) {
                        detectDragGestures { change, drag ->
                            panX += drag.x
                            panY += drag.y
                            clampPan()
                            change.consume()
                        }
                    }
                }
                .pointerInput(pages, currentPage) {
                    detectTapGestures(
                        onTap = { if (actionsOpen) actionsOpen = false else onDismiss() },
                        onDoubleTap = { animateZoom(if (scale > 1.01f) 1f else 2.6f) },
                        onLongPress = {
                            if (!busy) {
                                haptics.tick(com.olbyine.music.data.HapticArea.MENUS)
                                hintTick++
                                actionsOpen = true
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // 只录制乐谱本身，退场动画结束再释放采样层。
            val actionBackdrop = if (
                (actionsOpen || actionVisibility.currentState || !actionVisibility.isIdle) &&
                !LocalStyleSpec.current.legacy && popupBlurAvailable()
            ) rememberBackdropSource() else null
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize().glassLayer(actionBackdrop).sharedRaster(actionBackdrop).background(androidx.compose.ui.graphics.Color.Black),
                userScrollEnabled = !zoomed,
                beyondViewportPageCount = 1,
            ) { index ->
                val url = pages.getOrNull(index)
                val bitmap = bitmaps[index]
                LaunchedEffect(url) {
                    if (url != null && bitmaps[index] == null) {
                        val loaded = withContext(kotlinx.coroutines.Dispatchers.IO) { decodeRemote(url, 2_600) }
                        if (loaded != null) bitmaps[index] = loaded
                    }
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (bitmap == null) {
                        OlbyineSpinner(color = androidx.compose.ui.graphics.Color.White)
                    } else {
                        androidx.compose.foundation.Image(
                            bitmap.asImageBitmap(),
                            null,
                            Modifier.fillMaxSize()
                                .graphicsLayer {
                                    val applied = if (index == currentPage) scale else 1f
                                    scaleX = applied
                                    scaleY = applied
                                    translationX = if (index == currentPage) panX else 0f
                                    translationY = if (index == currentPage) panY else 0f
                                },
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        )
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = hintVisible,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(850)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Text(
                    if (zoomed) "${currentPage + 1}/$pageCount · 双击复位 · 长按更多 · 单击关闭" else "${currentPage + 1}/$pageCount · 左右滑动翻页 · 双击放大 · 长按更多",
                    Modifier.padding(
                        bottom = maxOf(
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                            18.dp,
                        ),
                    )
                        .clip(RoundedCornerShape(10.dp))
                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .45f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = .85f),
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visibleState = actionVisibility,
                enter = androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(340, easing = OlbyineTokens.Motion.easeOut),
                ),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(280)),
            ) {
                Box(
                    Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .45f))
                        .pointerInput(Unit) { detectTapGestures { actionsOpen = false } },
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = actionsOpen,
                        enter = androidx.compose.animation.scaleIn(
                            initialScale = .72f,
                            animationSpec = androidx.compose.animation.core.spring(dampingRatio = .78f, stiffness = 170f),
                        ) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(300)),
                        exit = androidx.compose.animation.scaleOut(
                            targetScale = .88f,
                            animationSpec = androidx.compose.animation.core.tween(260, easing = OlbyineTokens.Motion.easeOut),
                        ) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)),
                    ) {
                        val plate = if (actionBackdrop != null) {
                            Modifier.glass(actionBackdrop, popupGlassStyle(LocalGlasmioPopups.current).copy(cornerRadius = 20.dp))
                        } else {
                            Modifier.glassPlate(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .98f), shape = RoundedCornerShape(20.dp), corner = 20.dp, live = false)
                        }
                        Column(Modifier.width(268.dp).then(plate).padding(vertical = 8.dp)) {
                            Text(
                                fileName,
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            SheetActionRow(Icons.Rounded.SaveAlt, "保存到相册") {
                                val bitmap = bitmaps[currentPage] ?: return@SheetActionRow
                                busy = true
                                scope.launch {
                                    val uri = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        runCatching { ShareCard.save(context, bitmap, fileName) }.getOrNull()
                                    }
                                    busy = false
                                    actionsOpen = false
                                    onDismiss()
                                    notice(
                                        context,
                                        if (uri != null) "已保存到 相册/Olbyine" else "保存失败")
                                }
                            }
                            SheetActionRow(Icons.Rounded.Share, "分享") {
                                val bitmap = bitmaps[currentPage] ?: return@SheetActionRow
                                busy = true
                                scope.launch {
                                    val uri = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        runCatching { ShareCard.save(context, bitmap, fileName) }.getOrNull()
                                    }
                                    busy = false
                                    if (uri == null) {
                                        actionsOpen = false
                                        notice(context, "分享失败")
                                        return@launch
                                    }
                                    actionsOpen = false
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    val opened = runCatching { context.startActivity(android.content.Intent.createChooser(intent, "分享乐谱")) }.isSuccess
                                    if (opened) onDismiss() else notice(context, "没有可分享的应用")
                                }
                            }
                        }
                    }
                }
            }
        }
    LaunchedEffect(targetPage) { if (targetPage.isBlank()) onDismiss() }
}

internal fun clampPanOffset(pan: Float, view: Float, fitted: Float, scale: Float): Float {
    if (view <= 0f || fitted <= 0f) return 0f
    val limit = ((fitted * scale - view) / 2f).coerceAtLeast(0f)
    return pan.coerceIn(-limit, limit)
}

@Composable
private fun SheetActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    LibraryListRow(Modifier.fillMaxWidth().clickable(onClick = onClick), PaddingValues(horizontal = 18.dp, vertical = 13.dp)) {
        StyledIcon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(14.dp))
        Text(label, style = libraryTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun saveSheetZip(context: android.content.Context, bytes: ByteArray, name: String): android.net.Uri? {
    val resolver = context.contentResolver
    val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "乐谱.zip" }
    val values = android.content.ContentValues().apply {
        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, safe)
        put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip")
        put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Olbyine")
        put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
    }
    val target = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
    val written = runCatching {
        resolver.openOutputStream(target)?.use { it.write(bytes) }
    }.isSuccess
    values.clear()
    values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
    resolver.update(target, values, null, null)
    if (!written) {
        runCatching { resolver.delete(target, null, null) }
        return null
    }
    return target
}


private fun findHostActivity(view: android.view.View): android.app.Activity? {
    var context: android.content.Context? = view.context
    while (context is android.content.ContextWrapper) {
        if (context is android.app.Activity) return context
        context = context.baseContext
    }
    return null
}
